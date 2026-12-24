package org.fossify.home.dikciz.eval

import org.fossify.home.dikciz.DikcizFrecencyConfiguration
import kotlin.math.pow

/**
 * P5a-E3 pure-JVM replay state machine (expansion spec section
 * 5). Deterministic logical clock in minutes; never wall time.
 * Frecency decay uses the shipped half-life constant
 * [DikcizFrecencyConfiguration.DEFAULT_HALF_LIFE_DAYS] (7.0 days
 * = 10080 minutes), read from production, not copied as a magic
 * number: score(now) = base * 0.5^(now/halfLife) +
 * sum over launches of 0.5^((now-launch)/halfLife).
 */

internal data class ReplayAppState(
    val candidate: EvalCandidate,
    val installedAtMin: Int,
    val launchMinutes: List<Int> = emptyList(),
    val baseScore: Double = 0.0,
    val frecencyScore: Double = 0.0,
    val pinIndex: Int? = null,
    val contextMultiplier: Double = 1.0,
)

internal data class ReplayTransitionEdge(
    val fromPackage: String,
    val toPackage: String,
    val atMin: Int,
)

internal data class ReplayContext(
    val nowMin: Int,
    val foregroundPackage: String?,
    val recentTransitions: List<ReplayTransitionEdge>,
    val appStates: Map<String, ReplayAppState>,
    /** AG-W1: every launch (package, atMin), in order. */
    val launchHistory: List<Pair<String, Int>> = emptyList(),
)

internal data class ReplayResult(
    val failures: List<String>,
    val frames: List<List<String>>,
    val capViolations: Int,
    val transitions: List<ReplayTransitionEdge>,
)

internal class DikcizSearchEvalReplay(
    private val adapter: DikcizSearchEvalAdapter,
    private val labelsByPackage: Map<String, String>,
) {
    fun run(case: EvalCase): ReplayResult {
        val spec = case.replay
            ?: throw IllegalStateException("${case.id} has no replay spec")
        val states = linkedMapOf<String, ReplayAppState>()
        for (initial in spec.initialApps) {
            val label = labelsByPackage[initial.packageName]
                ?: throw IllegalStateException(
                    "${case.id} unknown initial app " +
                        initial.packageName,
                )
            states[initial.packageName] = ReplayAppState(
                candidate = EvalCandidate(
                    label = label,
                    packageName = initial.packageName,
                    component = "${initial.packageName}/.Main",
                ),
                installedAtMin = initial.installedAtMin,
                baseScore = initial.frecencyScore,
                frecencyScore = initial.frecencyScore,
                pinIndex = initial.pinIndex,
                contextMultiplier = initial.contextMultiplier,
            )
        }
        val failures = mutableListOf<String>()
        val frames = mutableListOf<List<String>>()
        val transitions = mutableListOf<ReplayTransitionEdge>()
        var capViolations = 0
        var lastEventMin = Int.MIN_VALUE
        var lastLaunched: String? = null
        var foreground: String? = null
        val launchHistory = mutableListOf<Pair<String, Int>>()

        fun refreshScores(nowMin: Int) {
            for ((pkg, state) in states) {
                states[pkg] = state.copy(
                    frecencyScore = scoreAt(state, nowMin),
                )
            }
        }

        for (event in spec.events) {
            check(event.atMin >= lastEventMin) {
                "${case.id} replay clock not monotonic: " +
                    "${event.atMin} < $lastEventMin"
            }
            lastEventMin = event.atMin
            refreshScores(event.atMin)
            when (event.op) {
                "install" -> {
                    val pkg = requireNotNull(event.packageName) {
                        "${case.id} install without packageName"
                    }
                    check(pkg !in states) {
                        "${case.id} install of existing $pkg"
                    }
                    states[pkg] = ReplayAppState(
                        candidate = EvalCandidate(
                            label = event.label
                                ?: labelsByPackage[pkg]
                                ?: throw IllegalStateException(
                                    "${case.id} install $pkg no label",
                                ),
                            packageName = pkg,
                            component = "$pkg/.Main",
                        ),
                        installedAtMin = event.atMin,
                    )
                }
                "launch" -> {
                    val pkg = requireNotNull(event.packageName) {
                        "${case.id} launch without packageName"
                    }
                    val state = states[pkg]
                        ?: throw IllegalStateException(
                            "${case.id} launch of unknown $pkg",
                        )
                    if (lastLaunched != null && lastLaunched != pkg) {
                        transitions.add(
                            ReplayTransitionEdge(
                                lastLaunched!!,
                                pkg,
                                event.atMin,
                            ),
                        )
                    }
                    states[pkg] = state.copy(
                        launchMinutes = state.launchMinutes +
                            event.atMin,
                    )
                    lastLaunched = pkg
                    foreground = pkg
                    launchHistory.add(pkg to event.atMin)
                    refreshScores(event.atMin)
                }
                "setForeground" -> foreground = event.packageName
                "query" -> {
                    val query = requireNotNull(event.query) {
                        "${case.id} query event without query"
                    }
                    val context = ReplayContext(
                        nowMin = event.atMin,
                        foregroundPackage = foreground,
                        recentTransitions = transitions.toList(),
                        appStates = states.toMap(),
                        launchHistory = launchHistory.toList(),
                    )
                    val ranked = adapter.rankAppsWithContext(
                        context,
                        query,
                    )
                    capViolations += ranked.count { (_, breakdown) ->
                        breakdown.ranking.priorBonus > 12 ||
                            (breakdown.ranking.tier in 0..1 &&
                                breakdown.ranking.priorBonus != 0)
                    }
                    val packages = ranked.map { it.first.packageName }
                    if (event.assertTop1 != null &&
                        packages.firstOrNull() != event.assertTop1
                    ) {
                        failures.add(
                            "query '$query' top1=" +
                                "${packages.firstOrNull()} want " +
                                event.assertTop1,
                        )
                    }
                    for ((above, below) in event.assertRankAbove) {
                        val aboveRank = packages.indexOf(above)
                        val belowRank = packages.indexOf(below)
                        if (aboveRank < 0 ||
                            (belowRank >= 0 && aboveRank > belowRank)
                        ) {
                            failures.add(
                                "query '$query' $above not above " +
                                    "$below (ranked=$packages)",
                            )
                        }
                    }
                }
                "barSnapshot" -> {
                    val context = ReplayContext(
                        nowMin = event.atMin,
                        foregroundPackage = foreground,
                        recentTransitions = transitions.toList(),
                        appStates = states.toMap(),
                        launchHistory = launchHistory.toList(),
                    )
                    val bar = adapter.rankBarSnapshot(
                        context,
                        spec.barSize,
                    )
                    val packages = bar.map { it.packageName }
                    frames.add(packages)
                    if (event.assertTailSlot != null &&
                        packages.getOrNull(spec.barSize - 1) !=
                        event.assertTailSlot
                    ) {
                        failures.add(
                            "tail slot=${packages.lastOrNull()} " +
                                "want ${event.assertTailSlot} " +
                                "(bar=$packages)",
                        )
                    }
                    if (event.assertInBar != null &&
                        event.assertInBar !in packages
                    ) {
                        failures.add(
                            "${event.assertInBar} not in bar " +
                                "$packages",
                        )
                    }
                    if (event.assertNotInBar != null &&
                        event.assertNotInBar in packages
                    ) {
                        failures.add(
                            "${event.assertNotInBar} unexpectedly " +
                                "in bar $packages",
                        )
                    }
                    if (event.assertBarTop1 != null &&
                        packages.firstOrNull() != event.assertBarTop1
                    ) {
                        failures.add(
                            "bar top1=${packages.firstOrNull()} " +
                                "want ${event.assertBarTop1}",
                        )
                    }
                    val bannedPkg = event.assertNotInSlotsPackage
                    if (bannedPkg != null) {
                        for (slot in event.assertNotInSlots) {
                            if (packages.getOrNull(slot) == bannedPkg) {
                                failures.add(
                                    "$bannedPkg in banned slot $slot",
                                )
                            }
                        }
                    }
                }
                else -> throw IllegalStateException(
                    "${case.id} unknown replay op ${event.op}",
                )
            }
        }
        return ReplayResult(
            failures = failures,
            frames = frames,
            capViolations = capViolations,
            transitions = transitions,
        )
    }

    companion object {
        /** Shipped half-life: 7.0 days in minutes. */
        val HALF_LIFE_MINUTES: Double =
            DikcizFrecencyConfiguration.DEFAULT_HALF_LIFE_DAYS *
                24.0 * 60.0

        fun scoreAt(state: ReplayAppState, nowMin: Int): Double {
            val base = state.baseScore *
                0.5.pow(nowMin / HALF_LIFE_MINUTES)
            val launches = state.launchMinutes.sumOf { launch ->
                0.5.pow((nowMin - launch) / HALF_LIFE_MINUTES)
            }
            return base + launches
        }
    }
}
