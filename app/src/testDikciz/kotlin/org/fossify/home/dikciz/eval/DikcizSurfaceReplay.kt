package org.fossify.home.dikciz.eval

import kotlin.math.ln
import kotlin.math.max
import kotlin.math.round
import kotlin.math.sqrt
import org.fossify.home.dikciz.DikcizAppSignals
import org.fossify.home.dikciz.DikcizContextBoost
import org.fossify.home.dikciz.DikcizDockMode
import org.fossify.home.dikciz.DikcizAppGraphEngine
import org.fossify.home.dikciz.DikcizDockRanking
import org.fossify.home.dikciz.DikcizGraphFollow
import org.fossify.home.dikciz.DikcizGraphLaunchPolicy
import org.fossify.home.dikciz.LaunchOrigin
import org.fossify.home.dikciz.DikcizDockUsageSample
import org.fossify.home.dikciz.DikcizFrecencyConfiguration
import org.fossify.home.dikciz.DikcizFrecencyScoring
import org.fossify.home.dikciz.DikcizFrequentRanker
import org.fossify.home.dikciz.DikcizLaunchEvent
import org.fossify.home.dikciz.DikcizLaunchSource
import org.fossify.home.dikciz.DikcizSuggestions
import org.fossify.home.dikciz.DikcizSurfaceComponents
import org.fossify.home.dikciz.DikcizSurfaceSignalAccessor
import org.fossify.home.dikciz.DikcizSurfaceSignals
import org.fossify.home.dikciz.DikcizTaskbarRanker
import org.fossify.home.dikciz.DikcizWhyLabels
import org.fossify.home.dikciz.FrequentState
import org.fossify.home.dikciz.NewInstall
import org.fossify.home.dikciz.SurfaceSignal
import org.fossify.home.dikciz.SurfaceWeights
import org.fossify.home.dikciz.TaskbarInput
import org.fossify.home.dikciz.TaskbarState
import org.fossify.home.dikciz.FrequentInput
import org.fossify.home.dikciz.WhyInput
import org.fossify.home.dikciz.WhyPlace
import org.fossify.home.dikciz.WhyReason
import org.fossify.home.dikciz.WhyTier
import org.json.JSONObject

/**
 * RP1 replay harness (DESIGN-AMENDMENT-TASKBAR-FREQUENT v2
 * §10, §11.4). Drives the production taskbar/Frequent rankers
 * (TB1/FB1), the production engine through the SG0 accessor,
 * and the production shipped-recents path, over the synthetic
 * traces from [DikcizSurfaceTraceGenerator]. The Python
 * simulation is evidence only; nothing here reads it.
 *
 * Commit points follow §8 as the simulation modelled them:
 * one commit on each return home, immediately before the own
 * launch that ends the return. `fresh` is a new use or a new
 * install/uninstall since the last commit. Surfaces are scored
 * on where the launched app sat at that commit.
 *
 * Signal construction mirrors production:
 * - With usage access, per-day launch counts are every
 *   foreground resume (own, external and brief transient
 *   chains), as `DikcizAppUsage.detailed` builds them from
 *   UsageStats; `lastUsedMs` is the later of the launcher
 *   launch and the last non-brief foreground session, capped
 *   to a 24 h lookback (§4.2). Brief (< 5 s) transient apps
 *   never set `lastUsedMs`.
 * - Without usage access, counts and last-used come from the
 *   launcher's own launches only (§4.2, risk K6). Production
 *   breakdown signals are empty without usage access today;
 *   feeding the event log instead is the assumption SURF-T
 *   must confirm, recorded here so the no-usage numbers are
 *   read with it.
 * - Follow/hour lifts come from the own-launch event log
 *   through SG0, exactly as shipped. The anchor is the last
 *   used eligible app (§3.2).
 * - Foreground minutes are not modelled (the trace has no
 *   durations), so breakdown scores carry no foreground term.
 *
 * Compared designs (§10.2):
 * - DESIGN: TB1 taskbar + FB1 dynamic Frequent, §3.3 weights.
 * - NAIVE: most-recently-used bar, Frequent re-sorted by
 *   utility every return, dedupe against the bar.
 * - SHIPPED: production recents dock
 *   ([DikcizDockRanking.rank], callable without Android, so
 *   §10.2's production path is used, not the sim's
 *   approximation) plus the production Suggestions model
 *   ([DikcizSuggestions.rank]) at the same cell count. Without
 *   usage access the shipped dock is hidden, as today.
 * - FRECENCY_ONLY: DESIGN with weights (1, 0, 0, 0).
 *
 * The trace is open-loop (launch choices do not depend on the
 * surfaces, as in the simulation); only training feedback
 * differs per design, through the launch source recorded for
 * each own launch (dock / suggestion / search, §7.1).
 */
internal enum class SurfaceDesign {
    DESIGN,
    NAIVE,
    SHIPPED,
    FRECENCY_ONLY,

    /** AG-W2: DESIGN with graph follow replacing today's. */
    GRAPH,
}

internal data class SurfaceReplayOptions(
    val visibleSlots: Int = 8,
    val frequentCells: Int = 8,
    val pins: List<String> = emptyList(),
    val usageAccess: Boolean = true,
    val taskbarWeights: SurfaceWeights = SurfaceWeights.TASKBAR,
    val frequentWeights: SurfaceWeights = SurfaceWeights.FREQUENT,
    val labelAudit: Boolean = true,
)

/** Engine snapshot at one commit, shared by every design. */
internal data class SurfaceSnapshot(
    val timeMs: Long,
    val eligible: Set<String>,
    /** §4.2 last-used, 24 h lookback, eligible apps only. */
    val lastUsedMs: Map<String, Long>,
    /** Last non-brief use, no lookback cap (naive/shipped). */
    val lastUsedAllMs: Map<String, Long>,
    val anchor: String?,
    val signals: Map<String, SurfaceSignal>,
    val components: Map<String, DikcizSurfaceComponents>,
    /** 0 = best by base frecency; absent = no evidence. */
    val frecencyRank: Map<String, Int>,
    val breakdownScores: Map<String, Double>,
    val dockSamples: List<DikcizDockUsageSample>,
    val newInstallCandidates: List<NewInstall>,
    /** Launch counts of install-schedule apps, for G-10. */
    val installLaunches: Map<String, Int>,
) {
    fun utility(
        weights: SurfaceWeights,
        signalsOverride: Map<String, SurfaceSignal>? = null,
    ): Map<String, Double> =
        (signalsOverride ?: signals).mapValues { (pkg, signal) ->
            DikcizSurfaceSignals.utility(
                signal,
                weights,
                components[pkg]?.demotion ?: 1.0,
            )
        }
}

/** One return home: a snapshot plus the launch that ends it. */
internal data class SurfaceFrame(
    val snapshot: SurfaceSnapshot,
    val launchedPackage: String,
    val home: Boolean,
    val fresh: Boolean,
)

/**
 * Mutable engine state fed by trace events (or by a scenario
 * test). Builds production-shaped signals and snapshots them
 * through the SG0 accessor.
 */
internal class SurfaceEngineState(
    private val usageAccess: Boolean = true,
    private val configuration: DikcizFrecencyConfiguration =
        DikcizFrecencyConfiguration(),
) {
    private val launchesByDay =
        mutableMapOf<String, MutableMap<Long, Int>>()
    private val lastUsedAll = mutableMapOf<String, Long>()
    private val lastResume = mutableMapOf<String, Long>()
    private val resumeCounts = mutableMapOf<String, Int>()
    private val launchCounts = mutableMapOf<String, Int>()
    private val ownEvents = mutableListOf<DikcizLaunchEvent>()
    private var lastOwnPackage: String? = null

    fun recordOwn(packageName: String, timeMs: Long) {
        countResume(packageName, timeMs)
        lastUsedAll[packageName] = timeMs
        launchCounts[packageName] = (launchCounts[packageName] ?: 0) + 1
        ownEvents += DikcizLaunchEvent(
            packageName = packageName,
            timestampMilliseconds = timeMs,
            // Source is per-design feedback; lifts ignore it, so
            // the shared snapshot log carries a placeholder.
            source = DikcizLaunchSource.Search,
            previousPackage = lastOwnPackage?.takeIf { it != packageName },
        )
        lastOwnPackage = packageName
    }

    fun recordExternal(packageName: String, timeMs: Long) {
        if (usageAccess) {
            countResume(packageName, timeMs)
            lastUsedAll[packageName] = timeMs
        }
        launchCounts[packageName] = (launchCounts[packageName] ?: 0) + 1
    }

    /** Brief chain app: a resume for usage counts, never last-used. */
    fun recordTransient(packageName: String, timeMs: Long) {
        if (usageAccess) countResume(packageName, timeMs)
    }

    private fun countResume(packageName: String, timeMs: Long) {
        val day = timeMs / DikcizFrecencyScoring.DAY_MILLISECONDS
        val byDay = launchesByDay.getOrPut(packageName) { mutableMapOf() }
        byDay[day] = (byDay[day] ?: 0) + 1
        lastResume[packageName] = timeMs
        resumeCounts[packageName] = (resumeCounts[packageName] ?: 0) + 1
    }

    fun launchCount(packageName: String): Int =
        launchCounts[packageName] ?: 0

    fun ownEventCount(): Int = ownEvents.size

    fun snapshot(
        timeMs: Long,
        eligible: Set<String>,
        newInstallCandidates: List<NewInstall> = emptyList(),
        installLaunches: Map<String, Int> = emptyMap(),
    ): SurfaceSnapshot {
        val signalsByPackage = eligible.associateWith { pkg ->
            DikcizAppSignals(
                packageName = pkg,
                launchesByDay = launchesByDay[pkg]?.toMap() ?: emptyMap(),
                lastUsedMilliseconds = lastUsedAll[pkg] ?: 0L,
            )
        }
        val anchor = lastUsedAll.entries
            .filter { it.key in eligible }
            .maxWithOrNull(
                compareBy<Map.Entry<String, Long>> { it.value }
                    .thenBy { it.key },
            )?.key
        val components = DikcizSurfaceSignalAccessor.surfaceComponents(
            packages = eligible,
            anchorPackage = anchor,
            nowMs = timeMs,
            signalsByPackage = signalsByPackage,
            configuration = configuration,
            events = ownEvents,
            hourOfDay = hourOfDay(timeMs),
            hourOf = ::hourOfDay,
        )
        val caps = DikcizSurfaceSignalAccessor.surfaceComponentCaps
        val normalizedFrecency = DikcizSurfaceSignals.normalizeFrecency(
            components.mapValues { it.value.baseFrecency },
        )
        val signals = components.mapValues { (pkg, component) ->
            SurfaceSignal(
                frecency = normalizedFrecency[pkg] ?: 0.0,
                follow = DikcizSurfaceSignals.normalizeLift(
                    component.followLift,
                    caps.followLift,
                ),
                time = DikcizSurfaceSignals.normalizeLift(
                    component.hourLift,
                    caps.hourLift,
                ),
                burst = DikcizSurfaceSignals.normalizeLift(
                    component.burst,
                    caps.burst,
                ),
            )
        }
        val frecencyRank = components.entries
            .filter { it.value.baseFrecency > 0.0 }
            .sortedWith(
                compareByDescending<Map.Entry<String, DikcizSurfaceComponents>> {
                    it.value.baseFrecency
                }.thenBy { it.key },
            )
            .mapIndexed { index, entry -> entry.key to index }
            .toMap()
        val breakdownScores = eligible.associateWith { pkg ->
            DikcizFrecencyScoring.breakdown(
                label = pkg,
                packageName = pkg,
                component = "$pkg/.Main",
                signals = signalsByPackage[pkg],
                configuration = configuration,
                nowMilliseconds = timeMs,
            ).score
        }
        val dockSamples = if (!usageAccess) {
            emptyList()
        } else {
            eligible.mapNotNull { pkg ->
                val last = lastResume[pkg] ?: return@mapNotNull null
                DikcizDockUsageSample(
                    packageName = pkg,
                    lastResumedMilliseconds = last,
                    resumeCount = resumeCounts[pkg] ?: 0,
                    foregroundMilliseconds = 0L,
                )
            }
        }
        val lookbackStart = timeMs - LAST_USED_LOOKBACK_MS
        return SurfaceSnapshot(
            timeMs = timeMs,
            eligible = eligible,
            lastUsedMs = lastUsedAll.filter {
                it.key in eligible && it.value >= lookbackStart
            },
            lastUsedAllMs = lastUsedAll.filter { it.key in eligible },
            anchor = anchor,
            signals = signals,
            components = components,
            frecencyRank = frecencyRank,
            breakdownScores = breakdownScores,
            dockSamples = dockSamples,
            newInstallCandidates = newInstallCandidates,
            installLaunches = installLaunches,
        )
    }

    companion object {
        const val LAST_USED_LOOKBACK_MS = 24L * 60L * 60L * 1000L

        fun hourOfDay(timeMs: Long): Int =
            ((timeMs / 3_600_000L) % 24L).toInt()
    }
}

/** Builds the commit frames for one trace. */
internal fun surfaceFrames(
    trace: SurfaceTrace,
    usageAccess: Boolean = true,
): List<SurfaceFrame> {
    val engine = SurfaceEngineState(usageAccess = usageAccess)
    val frames = mutableListOf<SurfaceFrame>()
    var fresh = false
    var lastFrameMs = Long.MIN_VALUE
    val installPackages = trace.installTimeMs.keys
        .map { surfacePackageName(it) }
    for (event in trace.events) {
        when (event.kind) {
            SurfaceTraceKind.OWN -> {
                val catalogueChanged = trace.installTimeMs.values.any {
                    it in (lastFrameMs + 1)..event.timeMs
                } || trace.uninstallTimeMs in (lastFrameMs + 1)..event.timeMs
                val eligible = trace.eligiblePackages(event.timeMs)
                val candidates = trace.installTimeMs.entries
                    .filter { (app, installedAt) ->
                        installedAt <= event.timeMs &&
                            surfacePackageName(app) in eligible
                    }
                    .map { (app, installedAt) ->
                        val pkg = surfacePackageName(app)
                        NewInstall(pkg, installedAt, engine.launchCount(pkg))
                    }
                frames += SurfaceFrame(
                    snapshot = engine.snapshot(
                        timeMs = event.timeMs,
                        eligible = eligible,
                        newInstallCandidates = candidates,
                        installLaunches = installPackages.associateWith {
                            engine.launchCount(it)
                        },
                    ),
                    launchedPackage = event.packageName,
                    home = event.home,
                    fresh = fresh || catalogueChanged,
                )
                lastFrameMs = event.timeMs
                fresh = false
                engine.recordOwn(event.packageName, event.timeMs)
                fresh = true
            }
            SurfaceTraceKind.EXTERNAL -> {
                engine.recordExternal(event.packageName, event.timeMs)
                if (usageAccess) fresh = true
            }
            SurfaceTraceKind.TRANSIENT -> {
                engine.recordTransient(event.packageName, event.timeMs)
            }
        }
    }
    return frames
}

/** Raw counts for one design on one trace; rates derive. */
internal data class SurfaceTraceMetrics(
    val launches: Int,
    val commits: Int,
    val oneTap: Int,
    val samePlace: Int,
    val barMoves: Int,
    val frequentMoves: Int,
    val barReturns: Int,
    val barReturnsSame: Int,
    val frequentReturns: Int,
    val frequentReturnsSame: Int,
    val duplicates: Int,
    val maxCountedChanges: Int,
    val maxVisibleCountedChanges: Int,
    val protectedCommits: Int,
    val protectedCovered: Int,
    val newInstallsSeen: Int,
    val newInstallsTotal: Int,
    val labelsChecked: Int,
    val labelsWrong: Int,
    /** §13.5: one-tap per surface (a launch on both counts for both). */
    val barOneTap: Int = 0,
    val frequentOneTap: Int = 0,
    /** "After {App}" labels shown, per surface (§13.5 report). */
    val afterLabelsBar: Int = 0,
    val afterLabelsFrequent: Int = 0,
) {
    val oneTapRate: Double get() = ratio(oneTap, launches)
    val barOneTapRate: Double get() = ratio(barOneTap, launches)
    val frequentOneTapRate: Double
        get() = ratio(frequentOneTap, launches)
    val afterLabels: Int get() = afterLabelsBar + afterLabelsFrequent
    /** Moves per return, reported without limit (§13.5). */
    val changesPerReturn: Double
        get() = ratio(barMoves + frequentMoves, commits)
    val samePlaceRate: Double get() = ratio(samePlace, launches)
    val duplicatesPerReturn: Double get() = ratio(duplicates, commits)
    val newInstallRate: Double
        get() = ratio(newInstallsSeen, newInstallsTotal)

    private fun ratio(numerator: Int, denominator: Int): Double =
        if (denominator == 0) 0.0 else numerator.toDouble() / denominator
}

/** One commit's surfaces, for metrics and the label audit. */
private data class SurfaceCommitResult(
    val bar: List<String?>,
    val frequent: List<String?>,
    val anchors: List<String> = emptyList(),
    val recencyCount: Int = 0,
    val frequentPins: List<String> = emptyList(),
    val newInstall: String? = null,
    val countedChanges: Int = 0,
    val protectedApps: List<String> = emptyList(),
    val taskbarWeights: SurfaceWeights = SurfaceWeights.TASKBAR,
    val frequentWeights: SurfaceWeights = SurfaceWeights.FREQUENT,
    /** AG-W2 graph signals/evidence for the label audit. */
    val graphSignals: Map<String, SurfaceSignal>? = null,
    val graphEvidence: Map<String, Double> = emptyMap(),
)

/** One recorded graph start, for evidence recomputation. */
private data class GraphStart(
    val pkg: String,
    val weight: Double,
    val atMs: Long,
)

private data class LabelAudit(
    val checked: Int,
    val wrong: Int,
    val afterBar: Int,
    val afterFrequent: Int,
)

internal object DikcizSurfaceReplay {

    fun runTrace(
        trace: SurfaceTrace,
        design: SurfaceDesign,
        options: SurfaceReplayOptions = SurfaceReplayOptions(),
    ): SurfaceTraceMetrics {
        val frames = surfaceFrames(trace, options.usageAccess)
        return runFrames(frames, design, options, trace.installTimeMs.size)
    }

    fun runFrames(
        frames: List<SurfaceFrame>,
        design: SurfaceDesign,
        options: SurfaceReplayOptions,
        newInstallsTotal: Int,
    ): SurfaceTraceMetrics {
        var taskbarState: TaskbarState? = null
        var frequentState: FrequentState? = null
        val graphEngine = DikcizAppGraphEngine()
        val ownHistory = mutableListOf<DikcizLaunchEvent>()
        var lastOwnPackage: String? = null

        var oneTap = 0
        var samePlace = 0
        var barMoves = 0
        var frequentMoves = 0
        var duplicates = 0
        var maxCounted = 0
        var maxVisibleCounted = 0
        var protectedCommits = 0
        var protectedCovered = 0
        var labelsChecked = 0
        var labelsWrong = 0
        var barOneTap = 0
        var frequentOneTap = 0
        var afterLabelsBar = 0
        var afterLabelsFrequent = 0
        // Graph starts in order, for the independent
        // evidence recomputation in the label audit (B2).
        val graphStarts = mutableListOf<GraphStart>()
        val newSeen = mutableSetOf<String>()
        var previousBar: List<String?>? = null
        var previousFrequent: List<String?>? = null
        val tapPosition = mutableMapOf<String, Pair<String, Int>>()
        val barPosition = mutableMapOf<String, Pair<Int, Int>>()
        val frequentPosition = mutableMapOf<String, Pair<Int, Int>>()
        var barReturns = 0
        var barReturnsSame = 0
        var frequentReturns = 0
        var frequentReturnsSame = 0

        frames.forEachIndexed { commitIndex, frame ->
            val snapshot = frame.snapshot
            val result = when (design) {
                SurfaceDesign.DESIGN, SurfaceDesign.FRECENCY_ONLY,
                SurfaceDesign.GRAPH -> {
                    val weights = if (design != SurfaceDesign.FRECENCY_ONLY) {
                        options.taskbarWeights to options.frequentWeights
                    } else {
                        FRECENCY_ONLY_WEIGHTS to FRECENCY_ONLY_WEIGHTS
                    }
                    val graphSignals = if (
                        design == SurfaceDesign.GRAPH
                    ) {
                        graphSignalsFor(frame, graphEngine)
                    } else {
                        null
                    }
                    val committed = commitDesign(
                        frame,
                        options,
                        weights.first,
                        weights.second,
                        taskbarState,
                        frequentState,
                        graphSignals?.first,
                        graphSignals?.second ?: emptyMap(),
                    )
                    taskbarState = committed.first
                    frequentState = committed.second
                    committed.third
                }
                SurfaceDesign.NAIVE -> commitNaive(frame, options)
                SurfaceDesign.SHIPPED ->
                    commitShipped(frame, options, ownHistory, lastOwnPackage)
            }
            val bar = result.bar
            val frequent = result.frequent

            // Moves while staying (G-4) and counted changes (G-5).
            previousBar?.let { previous ->
                barMoves += countMoves(previous, bar)
            }
            previousFrequent?.let { previous ->
                frequentMoves += countMoves(previous, frequent)
                maxVisibleCounted = max(
                    maxVisibleCounted,
                    visibleCountedChanges(previous, frequent, snapshot.eligible),
                )
            }
            maxCounted = max(maxCounted, result.countedChanges)
            if (design == SurfaceDesign.DESIGN ||
                design == SurfaceDesign.FRECENCY_ONLY ||
                design == SurfaceDesign.GRAPH
            ) {
                protectedCommits += 1
                if (bar.filterNotNull().containsAll(result.protectedApps)) {
                    protectedCovered += 1
                }
            }

            // Slot consistency: returns after a whole commit away.
            for ((index, pkg) in bar.withIndex()) {
                if (pkg == null) continue
                val seen = barPosition[pkg]
                if (seen != null && seen.second < commitIndex - 1) {
                    barReturns += 1
                    if (seen.first == index) barReturnsSame += 1
                }
                barPosition[pkg] = index to commitIndex
            }
            for ((index, pkg) in frequent.withIndex()) {
                if (pkg == null) continue
                val seen = frequentPosition[pkg]
                if (seen != null && seen.second < commitIndex - 1) {
                    frequentReturns += 1
                    if (seen.first == index) frequentReturnsSame += 1
                }
                frequentPosition[pkg] = index to commitIndex
            }

            val barSet = bar.filterNotNull().toSet()
            val frequentSet = frequent.filterNotNull().toSet()
            duplicates += (barSet intersect frequentSet)
                .count { it !in options.pins }
            for ((pkg, launches) in snapshot.installLaunches) {
                if (launches == 0 && pkg in frequentSet) newSeen += pkg
            }

            if (options.labelAudit &&
                (design == SurfaceDesign.DESIGN ||
                    design == SurfaceDesign.FRECENCY_ONLY ||
                    design == SurfaceDesign.GRAPH)
            ) {
                val audit = auditLabels(
                    frame, options, result, graphStarts,
                )
                labelsChecked += audit.checked
                labelsWrong += audit.wrong
                afterLabelsBar += audit.afterBar
                afterLabelsFrequent += audit.afterFrequent
            }

            // The launch itself: one tap away, and same place as
            // its previous one-tap launch (§10.3).
            val launched = frame.launchedPackage
            val onBar = launched in barSet
            val onFrequent = frame.home && launched in frequentSet
            if (onBar) barOneTap += 1
            if (onFrequent) frequentOneTap += 1
            if (onBar || onFrequent) {
                oneTap += 1
                val position = if (onBar) {
                    "bar" to bar.indexOf(launched)
                } else {
                    "frequent" to frequent.indexOf(launched)
                }
                if (tapPosition[launched] == position) samePlace += 1
                tapPosition[launched] = position
            }
            val source = when {
                onBar -> DikcizLaunchSource.Dock
                onFrequent -> DikcizLaunchSource.Suggestion
                else -> DikcizLaunchSource.Search
            }
            if (design == SurfaceDesign.GRAPH) {
                val weight = DikcizGraphLaunchPolicy.weight(
                    source, LaunchOrigin.OWNER,
                )
                if (weight != null) {
                    graphEngine.recordLaunch(
                        "$launched/.Main",
                        snapshot.timeMs,
                        weight,
                    )
                    graphStarts += GraphStart(
                        launched, weight, snapshot.timeMs,
                    )
                }
            }
            ownHistory += DikcizLaunchEvent(
                packageName = launched,
                timestampMilliseconds = snapshot.timeMs,
                source = source,
                previousPackage = lastOwnPackage?.takeIf { it != launched },
            )
            lastOwnPackage = launched
            previousBar = bar
            previousFrequent = frequent
        }

        return SurfaceTraceMetrics(
            launches = frames.size,
            commits = frames.size,
            oneTap = oneTap,
            samePlace = samePlace,
            barMoves = barMoves,
            frequentMoves = frequentMoves,
            barReturns = barReturns,
            barReturnsSame = barReturnsSame,
            frequentReturns = frequentReturns,
            frequentReturnsSame = frequentReturnsSame,
            duplicates = duplicates,
            maxCountedChanges = maxCounted,
            maxVisibleCountedChanges = maxVisibleCounted,
            protectedCommits = protectedCommits,
            protectedCovered = protectedCovered,
            newInstallsSeen = newSeen.size,
            newInstallsTotal = newInstallsTotal,
            labelsChecked = labelsChecked,
            labelsWrong = labelsWrong,
            barOneTap = barOneTap,
            frequentOneTap = frequentOneTap,
            afterLabelsBar = afterLabelsBar,
            afterLabelsFrequent = afterLabelsFrequent,
        )
    }

    private val FRECENCY_ONLY_WEIGHTS = SurfaceWeights(1.0, 0.0, 0.0, 0.0)

    /**
     * AG-W2 signals for one frame: graph follow replaces
     * today's follow for every eligible app, no co-open.
     */
    private fun graphSignalsFor(
        frame: SurfaceFrame,
        engine: DikcizAppGraphEngine,
    ): Pair<Map<String, SurfaceSignal>, Map<String, Double>> {
        val snapshot = frame.snapshot
        val anchor = snapshot.anchor
        val anchorAge = anchor?.let {
            snapshot.timeMs - (snapshot.lastUsedAllMs[it]
                ?: snapshot.timeMs)
        } ?: Long.MAX_VALUE
        val evidence = mutableMapOf<String, Double>()
        val signals = snapshot.signals.mapValues { (pkg, signal) ->
            var follow = 0.0
            var direct = 0.0
            if (anchor != null && pkg != anchor) {
                direct = engine.nextEvidence(
                    "$pkg/.Main", "$anchor/.Main",
                    snapshot.timeMs,
                )
                val affinity = engine.graphAffinity(
                    "$pkg/.Main", "$anchor/.Main",
                    emptyList(), snapshot.timeMs,
                )
                follow = DikcizGraphFollow.signal(
                    affinity, direct, anchorAge,
                )
            }
            evidence[pkg] = direct
            signal.copy(follow = follow)
        }
        return signals to evidence
    }

    private fun commitDesign(
        frame: SurfaceFrame,
        options: SurfaceReplayOptions,
        taskbarWeights: SurfaceWeights,
        frequentWeights: SurfaceWeights,
        taskbarState: TaskbarState?,
        frequentState: FrequentState?,
        graphSignals: Map<String, SurfaceSignal>? = null,
        graphEvidence: Map<String, Double> = emptyMap(),
    ): Triple<TaskbarState, FrequentState, SurfaceCommitResult> {
        val snapshot = frame.snapshot
        val taskbar = DikcizTaskbarRanker.commit(
            taskbarState,
            TaskbarInput(
                visibleSlots = options.visibleSlots,
                pins = options.pins,
                eligible = snapshot.eligible,
                lastUsedMs = snapshot.lastUsedMs,
                utility = snapshot.utility(
                    taskbarWeights, graphSignals,
                ),
                frecencyRank = snapshot.frecencyRank,
                fresh = frame.fresh,
            ),
        )
        val bar = taskbar.anchors +
            taskbar.state.recency +
            taskbar.state.smart
        val barVisible = bar.filterNotNull().toSet()
        val frequentPins = options.pins
            .filter { it in snapshot.eligible }
            .drop(taskbar.anchors.size)
        val newInstall = DikcizFrequentRanker.pickNewInstall(
            snapshot.newInstallCandidates,
            snapshot.timeMs,
            barVisible,
        )
        val frequent = DikcizFrequentRanker.commit(
            frequentState,
            FrequentInput(
                cells = options.frequentCells,
                pins = frequentPins,
                eligible = snapshot.eligible,
                taskbarVisible = barVisible,
                utility = snapshot.utility(
                    frequentWeights, graphSignals,
                ),
                frecencyRank = snapshot.frecencyRank,
                lastUsedMs = snapshot.lastUsedAllMs,
                newInstall = newInstall,
                nowMs = snapshot.timeMs,
                fresh = frame.fresh,
            ),
        )
        return Triple(
            taskbar.state,
            frequent.state,
            SurfaceCommitResult(
                bar = bar,
                frequent = frequent.state.cells,
                anchors = taskbar.anchors,
                recencyCount = taskbar.state.recency.size,
                frequentPins = frequentPins.take(
                    max(0, options.frequentCells - 3),
                ),
                newInstall = newInstall,
                countedChanges = frequent.countedChanges,
                protectedApps = taskbar.protectedApps,
                taskbarWeights = taskbarWeights,
                frequentWeights = frequentWeights,
                graphSignals = graphSignals,
                graphEvidence = graphEvidence,
            ),
        )
    }

    private fun commitNaive(
        frame: SurfaceFrame,
        options: SurfaceReplayOptions,
    ): SurfaceCommitResult {
        val snapshot = frame.snapshot
        val bar = snapshot.lastUsedAllMs.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, Long>> { it.value }
                    .thenBy { it.key },
            )
            .take(options.visibleSlots)
            .map { it.key }
        val utility = snapshot.utility(options.frequentWeights)
        val frequent = snapshot.eligible
            .filter { it !in bar }
            .sortedWith(
                compareByDescending<String> { utility[it] ?: 0.0 }
                    .thenBy { snapshot.frecencyRank[it] ?: ABSENT_RANK }
                    .thenBy { it },
            )
            .take(options.frequentCells)
        return SurfaceCommitResult(
            bar = pad(bar, options.visibleSlots),
            frequent = pad(frequent, options.frequentCells),
        )
    }

    private fun commitShipped(
        frame: SurfaceFrame,
        options: SurfaceReplayOptions,
        ownHistory: List<DikcizLaunchEvent>,
        lastOwnPackage: String?,
    ): SurfaceCommitResult {
        val snapshot = frame.snapshot
        val bar = if (!options.usageAccess) {
            emptyList()
        } else {
            DikcizDockRanking.rank(
                samples = snapshot.dockSamples,
                mode = DikcizDockMode.Recents,
                count = options.visibleSlots,
                nowMilliseconds = snapshot.timeMs,
                excludedPackages = emptySet(),
            ).map { it.packageName }
        }
        val explorationCandidates = snapshot.breakdownScores.entries
            .filter { (_, score) -> score > 0.0 && score < 1.0 }
            .map { it.key }
        val frequent = DikcizSuggestions.rank(
            events = ownHistory,
            scores = snapshot.breakdownScores,
            labels = snapshot.eligible.associateWith { it },
            previousPackage = lastOwnPackage,
            blocked = emptySet(),
            nowMilliseconds = snapshot.timeMs,
            limit = options.frequentCells,
            explorationCandidates = explorationCandidates,
        ).map { it.packageName }
            // Production drops suggestions whose component no
            // longer resolves (uninstalled); no backfill.
            .filter { it in snapshot.eligible }
        return SurfaceCommitResult(
            bar = pad(bar, options.visibleSlots),
            frequent = pad(frequent, options.frequentCells),
        )
    }

    private const val ABSENT_RANK = 999

    private fun pad(list: List<String>, size: Int): List<String?> =
        list + List(max(0, size - list.size)) { null }

    private fun countMoves(
        previous: List<String?>,
        current: List<String?>,
    ): Int {
        var moves = 0
        for ((index, pkg) in current.withIndex()) {
            if (pkg != null && pkg in previous &&
                previous.indexOf(pkg) != index
            ) {
                moves += 1
            }
        }
        return moves
    }

    /**
     * §10.3 counted changes from the visible cells alone:
     * differing cells minus §5.3 exceptions (previous occupant
     * no longer eligible, first fill of an empty cell). Pin
     * edits and cell-count changes do not occur in replay.
     */
    private fun visibleCountedChanges(
        previous: List<String?>,
        current: List<String?>,
        eligible: Set<String>,
    ): Int {
        var counted = 0
        for (index in current.indices) {
            val before = previous.getOrNull(index)
            val after = current[index]
            if (before == after) continue
            if (before == null) continue
            if (before !in eligible) continue
            counted += 1
        }
        return counted
    }

    /**
     * G-13/GS-3: every shown label recomputed independently
     * from §6.1 and compared with [DikcizWhyLabels]; for
     * the graph design the direct evidence is also
     * recomputed from the list of starts (§13.4.6), not
     * read from the production evidence map, so a wrong
     * evidence computation cannot pass both sides (B2).
     */
    private fun auditLabels(
        frame: SurfaceFrame,
        options: SurfaceReplayOptions,
        result: SurfaceCommitResult,
        graphStarts: List<GraphStart>,
    ): LabelAudit {
        val snapshot = frame.snapshot
        val shown = (result.bar + result.frequent)
            .filterNotNull().toSet()
        val auditSignals = result.graphSignals ?: snapshot.signals
        val taskbarUtility = snapshot.utility(
            result.taskbarWeights, result.graphSignals,
        )
        val frequentUtility = snapshot.utility(
            result.frequentWeights, result.graphSignals,
        )
        val cutTaskbar = snapshot.eligible
            .filter { it !in shown }
            .maxOfOrNull { taskbarUtility[it] ?: 0.0 } ?: 0.0
        val cutFrequent = snapshot.eligible
            .filter { it !in shown }
            .maxOfOrNull { frequentUtility[it] ?: 0.0 } ?: 0.0
        var checked = 0
        var wrong = 0
        var afterBar = 0
        var afterFrequent = 0
        val independentEvidence = if (
            result.graphSignals != null
        ) {
            recomputeEvidence(
                graphStarts, snapshot.anchor, snapshot.timeMs,
            )
        } else {
            emptyMap()
        }

        fun check(
            pkg: String,
            place: WhyPlace,
            weights: SurfaceWeights,
            utility: Double,
            cut: Double,
        ): WhyReason {
            val ageMs = snapshot.lastUsedAllMs[pkg]
                ?.let { snapshot.timeMs - it }
            val input = WhyInput(
                place = place,
                ageMs = ageMs,
                utility = utility,
                signal = auditSignals[pkg]
                    ?: SurfaceSignal(0.0, 0.0, 0.0, 0.0),
                weights = weights,
                demotion = snapshot.components[pkg]?.demotion ?: 1.0,
                bestOffSurface = cut,
                frecencyRank = snapshot.frecencyRank[pkg],
                anchorNameable = snapshot.anchor != null,
                followLabelAllowed =
                    result.graphSignals == null ||
                        DikcizGraphFollow.mayNameAnchor(
                            independentEvidence[pkg] ?: 0.0,
                        ),
            )
            val actual = DikcizWhyLabels.reason(input)
            val expected = expectedReason(input)
            checked += 1
            if (actual != expected) wrong += 1
            if (result.graphSignals != null) {
                // Production evidence must agree with the
                // recomputation where it can name the
                // anchor; below that, cap eviction of weak
                // edges is legitimate and cannot flip the
                // label gate.
                val produced = result.graphEvidence[pkg] ?: 0.0
                val recomputed = independentEvidence[pkg] ?: 0.0
                val gateDiffers =
                    DikcizGraphFollow.mayNameAnchor(produced) !=
                        DikcizGraphFollow.mayNameAnchor(recomputed)
                val valueDiffers = recomputed >=
                    DikcizGraphFollow.MIN_LABEL_EVIDENCE &&
                    kotlin.math.abs(produced - recomputed) > 1e-6
                if (gateDiffers || valueDiffers) wrong += 1
            }
            // A shown label must have copy at the compact tier.
            val copyAge = if (place == WhyPlace.FREQUENT_NEW) {
                snapshot.newInstallCandidates
                    .firstOrNull { it.packageName == pkg }
                    ?.let { snapshot.timeMs - it.installedAtMs }
            } else {
                ageMs
            }
            if (DikcizWhyLabels.copy(
                    actual,
                    copyAge,
                    WhyTier.COMPACT,
                    options.usageAccess,
                ) == null
            ) {
                wrong += 1
            }
            return actual
        }

        result.bar.forEachIndexed { index, pkg ->
            if (pkg == null) return@forEachIndexed
            val place = when {
                index < result.anchors.size -> WhyPlace.ANCHOR
                index < result.anchors.size + result.recencyCount ->
                    WhyPlace.RECENCY
                else -> WhyPlace.SMART
            }
            if (check(
                    pkg,
                    place,
                    result.taskbarWeights,
                    taskbarUtility[pkg] ?: 0.0,
                    cutTaskbar,
                ) == WhyReason.AFTER_APP
            ) {
                afterBar += 1
            }
        }
        result.frequent.forEachIndexed { index, pkg ->
            if (pkg == null) return@forEachIndexed
            val place = when {
                index < result.frequentPins.size &&
                    result.frequentPins[index] == pkg ->
                    WhyPlace.FREQUENT_PIN
                pkg == result.newInstall -> WhyPlace.FREQUENT_NEW
                else -> WhyPlace.FREQUENT
            }
            if (check(
                    pkg,
                    place,
                    result.frequentWeights,
                    frequentUtility[pkg] ?: 0.0,
                    cutFrequent,
                ) == WhyReason.AFTER_APP
            ) {
                afterFrequent += 1
            }
        }
        return LabelAudit(checked, wrong, afterBar, afterFrequent)
    }

    /**
     * Direct next-evidence anchor->candidate recomputed
     * from the starts alone: session tail (self-launch
     * refreshes, gap 1..15 min links, after2 from the
     * second tail), decayed edge weights capped at the
     * engine maximum, the 12-out-edge cap with weakest
     * eviction, half-life decay to [nowMs]. Written from
     * §12/§13, not by calling the engine. Only the
     * anchor's out-edges are modelled; node-cap eviction
     * cannot fire in these traces (< 128 apps).
     */
    private fun recomputeEvidence(
        starts: List<GraphStart>,
        anchor: String?,
        nowMs: Long,
    ): Map<String, Double> {
        if (anchor == null) return emptyMap()
        class Edge(
            var next: Double,
            var after2: Double,
            var lastUpdatedMs: Long,
        )
        val edges = mutableMapOf<String, Edge>()
        fun decayed(edge: Edge, atMs: Long): Pair<Double, Double> {
            val factor = decayFactor(atMs - edge.lastUpdatedMs)
            return edge.next * factor to edge.after2 * factor
        }
        fun addEdge(
            target: String,
            nextDelta: Double,
            after2Delta: Double,
            atMs: Long,
        ) {
            val edge = edges.getOrPut(target) {
                Edge(0.0, 0.0, atMs)
            }
            val (next, after2) = decayed(edge, atMs)
            edge.next = minOf(
                DikcizAppGraphEngine.MAX_EDGE_WEIGHT,
                next + nextDelta,
            )
            edge.after2 = minOf(
                DikcizAppGraphEngine.MAX_EDGE_WEIGHT,
                after2 + after2Delta,
            )
            edge.lastUpdatedMs = maxOf(edge.lastUpdatedMs, atMs)
            while (edges.size >
                DikcizAppGraphEngine.MAX_OUT_EDGES_PER_SOURCE
            ) {
                val victim = edges.entries
                    .filter { it.key != target }
                    .minWithOrNull(
                        compareBy<Map.Entry<String, Edge>> { entry ->
                            val (n, a2) = decayed(entry.value, atMs)
                            n + a2
                        }.thenBy { it.value.lastUpdatedMs }
                            .thenByDescending { it.key },
                    ) ?: break
                edges.remove(victim.key)
            }
        }
        var prev1: GraphStart? = null
        var prev2: GraphStart? = null
        for (start in starts) {
            val tail1 = prev1
            if (tail1 != null && start.atMs < tail1.atMs) continue
            if (tail1 != null && tail1.pkg == start.pkg) {
                prev1 = start
                continue
            }
            if (tail1 != null &&
                start.atMs - tail1.atMs in
                1..DikcizAppGraphEngine.SESSION_GAP_MS
            ) {
                if (tail1.pkg == anchor) {
                    addEdge(start.pkg, start.weight, 0.0, start.atMs)
                }
                val tail2 = prev2
                if (tail2 != null && tail2.pkg == anchor &&
                    tail2.pkg != start.pkg &&
                    tail2.pkg != tail1.pkg &&
                    start.atMs - tail2.atMs in
                    1..DikcizAppGraphEngine.SESSION_GAP_MS
                ) {
                    addEdge(
                        start.pkg, 0.0,
                        DikcizAppGraphEngine.AFTER2_FACTOR *
                            start.weight,
                        start.atMs,
                    )
                }
            }
            prev2 = tail1
            prev1 = start
        }
        return edges.mapValues { (_, edge) ->
            decayed(edge, nowMs).first
        }
    }

    private fun decayFactor(elapsedMs: Long): Double =
        if (elapsedMs <= 0L) {
            1.0
        } else {
            Math.pow(
                0.5,
                elapsedMs.toDouble() /
                    DikcizAppGraphEngine.HALF_LIFE_MS.toDouble(),
            )
        }

    /** §6.1, restated: place rules, removal test, fallback. */
    private fun expectedReason(input: WhyInput): WhyReason {
        val recent = input.ageMs != null && input.ageMs <= 60L * 60_000L
        when (input.place) {
            WhyPlace.RECENCY -> return WhyReason.RECENT
            WhyPlace.FREQUENT_NEW -> return WhyReason.NEW_INSTALL
            WhyPlace.FREQUENT_PIN -> return WhyReason.PINNED
            WhyPlace.ANCHOR ->
                return if (recent) WhyReason.RECENT else WhyReason.PINNED
            WhyPlace.SMART -> if (recent) return WhyReason.RECENT
            WhyPlace.FREQUENT -> Unit
        }
        val cut = input.bestOffSurface
        if (input.utility >= cut) {
            val contributions = listOf(
                WhyReason.AFTER_APP to
                    input.weights.follow *
                    (if (input.anchorNameable &&
                        input.followLabelAllowed
                    ) {
                        input.signal.follow
                    } else {
                        0.0
                    }) *
                    input.demotion,
                WhyReason.USUAL_TIME to
                    input.weights.time * input.signal.time * input.demotion,
                WhyReason.HEAVY_USE to
                    input.weights.burst *
                    (if (input.place == WhyPlace.FREQUENT) {
                        input.signal.burst
                    } else {
                        0.0
                    }) * input.demotion,
            ).filter { (_, value) ->
                value > 0.0 && input.utility - value < cut
            }
            // Largest contribution; ties follow, time, burst —
            // list order plus strict-greater replacement.
            var best: Pair<WhyReason, Double>? = null
            for (candidate in contributions) {
                if (best == null || candidate.second > best.second) {
                    best = candidate
                }
            }
            if (best != null) return best.first
        }
        val rank = input.frecencyRank
        return if (rank != null && rank < input.rankLimit) {
            WhyReason.FREQUENT
        } else {
            WhyReason.SUGGESTED
        }
    }
}

/** Aggregated results for one split (30 traces). */
internal data class SurfaceSplitResult(
    val split: String,
    val traces: Int,
    val launches: Int,
    val commits: Int,
    val byDesign: Map<SurfaceDesign, List<SurfaceTraceMetrics>>,
    val variants: Map<String, List<SurfaceTraceMetrics>>,
) {
    fun meanRate(
        design: SurfaceDesign,
        pick: (SurfaceTraceMetrics) -> Double,
    ): Double = byDesign.getValue(design).map(pick).average()

    /** Paired per-trace difference with 95% interval (§10.4). */
    fun paired(
        design: SurfaceDesign,
        against: SurfaceDesign,
        pick: (SurfaceTraceMetrics) -> Double,
    ): PairedDifference {
        val left = byDesign.getValue(design)
        val right = byDesign.getValue(against)
        val differences = left.indices.map { pick(left[it]) - pick(right[it]) }
        return pairedDifference(differences)
    }

    fun pooled(
        design: SurfaceDesign,
        numerator: (SurfaceTraceMetrics) -> Int,
        denominator: (SurfaceTraceMetrics) -> Int,
    ): Pair<Double, Int> {
        val metrics = byDesign.getValue(design)
        val total = metrics.sumOf(denominator)
        val hits = metrics.sumOf(numerator)
        return (if (total == 0) 0.0 else hits.toDouble() / total) to total
    }
}

internal data class PairedDifference(
    val mean: Double,
    val halfWidth: Double,
) {
    val lower: Double get() = mean - halfWidth
    override fun toString(): String =
        "%+.4f ± %.4f (lower %+.4f)".format(mean, halfWidth, lower)
}

internal fun pairedDifference(differences: List<Double>): PairedDifference {
    val n = differences.size
    val mean = differences.average()
    if (n < 2) return PairedDifference(mean, 0.0)
    val variance = differences.sumOf { (it - mean) * (it - mean) } / (n - 1)
    // t(0.975) for the split sizes used here (30 traces).
    val t = when (n - 1) {
        9 -> 2.262
        29 -> 2.045
        else -> 1.96
    }
    return PairedDifference(mean, t * sqrt(variance) / sqrt(n.toDouble()))
}

/** Variant geometries of §10.4's last paragraph. */
internal val SURFACE_VARIANTS: Map<String, SurfaceReplayOptions> = mapOf(
    "v7" to SurfaceReplayOptions(visibleSlots = 7),
    "n4" to SurfaceReplayOptions(frequentCells = 4),
    "twoPins" to SurfaceReplayOptions(
        pins = listOf(surfacePackageName(2), surfacePackageName(9)),
    ),
    "noUsage" to SurfaceReplayOptions(usageAccess = false),
)

internal object DikcizSurfaceSplits {

    /**
     * P4-T1a seeds (NEXT-QUEUE-V3 §9.3): the 12-cell
     * evidence split. 83001–83010 stay reserved for the
     * next ranker change and are not generated here.
     */
    val SHAPE_A_SEEDS: IntRange = 84001..84010

    fun runSplit(
        split: String,
        seeds: IntRange,
        options: SurfaceReplayOptions = SurfaceReplayOptions(),
        variantOptions: Map<String, SurfaceReplayOptions> =
            SURFACE_VARIANTS,
    ): SurfaceSplitResult {
        val traces = SurfaceTraceFamily.entries.flatMap { family ->
            seeds.map { seed ->
                DikcizSurfaceTraceGenerator.generate(seed, family)
            }
        }
        // Per trace, frames discarded before the next: holding
        // all 30 traces' snapshots at once OOMs the full unit
        // suite's heap even though the standalone gate fits.
        val byDesign = SurfaceDesign.entries.associateWith {
            mutableListOf<SurfaceTraceMetrics>()
        }
        val variants = variantOptions.keys.associateWith {
            mutableListOf<SurfaceTraceMetrics>()
        }
        for (trace in traces) {
            val frames = surfaceFrames(trace)
            for (design in SurfaceDesign.entries) {
                byDesign.getValue(design) += DikcizSurfaceReplay.runFrames(
                    frames,
                    design,
                    options,
                    trace.installTimeMs.size,
                )
            }
            for ((name, variantOption) in variantOptions) {
                val variantFrames = if (variantOption.usageAccess) {
                    frames
                } else {
                    surfaceFrames(trace, usageAccess = false)
                }
                variants.getValue(name) += DikcizSurfaceReplay.runFrames(
                    variantFrames,
                    SurfaceDesign.DESIGN,
                    variantOption,
                    trace.installTimeMs.size,
                )
            }
        }
        val designMetrics = byDesign.getValue(SurfaceDesign.DESIGN)
        return SurfaceSplitResult(
            split = split,
            traces = traces.size,
            launches = designMetrics.sumOf { it.launches },
            commits = designMetrics.sumOf { it.commits },
            byDesign = byDesign,
            variants = variants,
        )
    }

    fun runDev(): SurfaceSplitResult =
        runSplit("dev", DikcizSurfaceTraceGenerator.DEV_SEEDS)

    fun runHeldOut(): SurfaceSplitResult =
        runSplit("heldOut", DikcizSurfaceTraceGenerator.HELD_OUT_SEEDS)

    /**
     * P4-T1a (§9.3): the RP1 harness at N = 12 cells
     * (4 × 3 Shape A), everything else at the RP1
     * defaults. No variant geometries: §10.4's variants
     * are defined around the 8-cell design, and §9.3
     * gates this split on G-1 to G-9 (G-10/G-13 are
     * evaluated and reported by the same gate code).
     */
    fun runDevTwelveCells(): SurfaceSplitResult = runSplit(
        "dev12",
        DikcizSurfaceTraceGenerator.DEV_SEEDS,
        options = SurfaceReplayOptions(frequentCells = 12),
        variantOptions = emptyMap(),
    )

    fun runShapeATwelveCells(): SurfaceSplitResult = runSplit(
        "shapeA12",
        SHAPE_A_SEEDS,
        options = SurfaceReplayOptions(frequentCells = 12),
        variantOptions = emptyMap(),
    )
}

/** One §10.4 gate outcome on one split. */
internal data class SurfaceGateResult(
    val id: String,
    val description: String,
    val value: String,
    val pass: Boolean,
    /** True when failure blocks only SURF-F (§10.5). */
    val frequentOnly: Boolean = false,
)

internal object DikcizSurfaceGates {

    fun evaluate(result: SurfaceSplitResult): List<SurfaceGateResult> =
        evaluateFor(result, SurfaceDesign.DESIGN)

    /**
     * §13.5.3: the same G-1..G-10/G-13 gate set for any
     * design, so the GRAPH design is evaluated against
     * the whole gate, not only G-14 (review B2). Variant
     * invariants stay DESIGN-only: variants are not run
     * for other designs.
     */
    fun evaluateFor(
        result: SurfaceSplitResult,
        design: SurfaceDesign,
    ): List<SurfaceGateResult> {
        val gates = mutableListOf<SurfaceGateResult>()
        fun pairedGate(
            id: String,
            description: String,
            against: SurfaceDesign,
            pick: (SurfaceTraceMetrics) -> Double,
            threshold: Double,
            frequentOnly: Boolean = false,
        ) {
            val difference = result.paired(
                design,
                against,
                pick,
            )
            gates += SurfaceGateResult(
                id = id,
                description = description,
                value = difference.toString(),
                pass = difference.lower >= threshold,
                frequentOnly = frequentOnly,
            )
        }
        pairedGate(
            "G-1",
            "one-tap vs naive, lower >= -0.01",
            SurfaceDesign.NAIVE,
            { it.oneTapRate },
            -0.01,
        )
        pairedGate(
            "G-2",
            "same place vs naive, lower >= +0.15",
            SurfaceDesign.NAIVE,
            { it.samePlaceRate },
            0.15,
        )
        pairedGate(
            "G-3",
            "one-tap vs shipped recents, lower >= +0.03",
            SurfaceDesign.SHIPPED,
            { it.oneTapRate },
            0.03,
        )
        val designMetrics = result.byDesign.getValue(design)
        val barMoves = designMetrics.sumOf { it.barMoves }
        val frequentMoves = designMetrics.sumOf { it.frequentMoves }
        gates += SurfaceGateResult(
            id = "G-4",
            description = "apps that move while staying = 0",
            value = "taskbar $barMoves, frequent $frequentMoves",
            pass = barMoves == 0 && frequentMoves == 0,
        )
        val maxCounted = designMetrics.maxOf { it.maxCountedChanges }
        val maxVisible = designMetrics.maxOf { it.maxVisibleCountedChanges }
        gates += SurfaceGateResult(
            id = "G-5",
            description = "counted Frequent changes <= 2 every return",
            value = "max counted $maxCounted, max visible $maxVisible",
            pass = maxCounted <= 2 && maxVisible <= 2,
            frequentOnly = true,
        )
        val protectedTotal = designMetrics.sumOf { it.protectedCommits }
        val protectedCovered = designMetrics.sumOf { it.protectedCovered }
        gates += SurfaceGateResult(
            id = "G-6",
            description = "protected recent apps on the bar, 100%",
            value = "$protectedCovered/$protectedTotal commits",
            pass = protectedCovered == protectedTotal,
        )
        pairedGate(
            "G-7",
            "one-tap vs frecency only, lower >= -0.01",
            SurfaceDesign.FRECENCY_ONLY,
            { it.oneTapRate },
            -0.01,
            frequentOnly = true,
        )
        val (barConsistency, barReturns) = result.pooled(
            design,
            { it.barReturnsSame },
            { it.barReturns },
        )
        val (frequentConsistency, frequentReturns) = result.pooled(
            design,
            { it.frequentReturnsSame },
            { it.frequentReturns },
        )
        gates += SurfaceGateResult(
            id = "G-8",
            description = "slot consistency taskbar >= 0.40, " +
                "Frequent >= 0.30 (>= 200 returns)",
            value = "taskbar %.4f (%d returns), frequent %.4f (%d returns)"
                .format(
                    barConsistency,
                    barReturns,
                    frequentConsistency,
                    frequentReturns,
                ),
            pass = barReturns >= 200 && frequentReturns >= 200 &&
                barConsistency >= 0.40 && frequentConsistency >= 0.30,
        )
        val duplicates = result.meanRate(design) {
            it.duplicatesPerReturn
        }
        gates += SurfaceGateResult(
            id = "G-9",
            description = "duplicates per return <= 0.05",
            value = "%.4f".format(duplicates),
            pass = duplicates <= 0.05,
            frequentOnly = true,
        )
        val (newRate, newTotal) = result.pooled(
            design,
            { it.newInstallsSeen },
            { it.newInstallsTotal },
        )
        gates += SurfaceGateResult(
            id = "G-10",
            description = "new installs visible before first " +
                "opening >= 60%",
            value = "%.4f of %d installs".format(newRate, newTotal),
            pass = newRate >= 0.60,
            frequentOnly = true,
        )
        // G-11 (benchmark) and G-12 (locked search metrics) are
        // asserted in their own tests; G-13 is the label audit.
        val labelsChecked = designMetrics.sumOf { it.labelsChecked }
        val labelsWrong = designMetrics.sumOf { it.labelsWrong }
        gates += SurfaceGateResult(
            id = "G-13",
            description = "label truth, 0 wrong on recomputation",
            value = "$labelsWrong wrong of $labelsChecked labels",
            pass = labelsWrong == 0 && labelsChecked > 0,
        )
        // Variants: G-4/G-5/G-6/G-13 also hold (§10.4).
        val variants = if (design == SurfaceDesign.DESIGN) {
            result.variants
        } else {
            emptyMap()
        }
        for ((name, metrics) in variants) {
            val variantBarMoves = metrics.sumOf { it.barMoves }
            val variantFrequentMoves = metrics.sumOf { it.frequentMoves }
            val variantMax = max(
                metrics.maxOf { it.maxCountedChanges },
                metrics.maxOf { it.maxVisibleCountedChanges },
            )
            val variantProtected = metrics.sumOf { it.protectedCovered }
            val variantProtectedTotal = metrics.sumOf { it.protectedCommits }
            val variantWrong = metrics.sumOf { it.labelsWrong }
            gates += SurfaceGateResult(
                id = "G-4/5/6/13-$name",
                description = "variant $name invariants",
                value = "moves $variantBarMoves/$variantFrequentMoves, " +
                    "max counted $variantMax, protected " +
                    "$variantProtected/$variantProtectedTotal, " +
                    "labels wrong $variantWrong",
                pass = variantBarMoves == 0 &&
                    variantFrequentMoves == 0 &&
                    variantMax <= 2 &&
                    variantProtected == variantProtectedTotal &&
                    variantWrong == 0,
            )
        }
        return gates
    }

    fun report(result: SurfaceSplitResult): String {
        val lines = mutableListOf<String>()
        lines += "=== ${result.split}: ${result.traces} traces, " +
            "${result.launches} own launches, ${result.commits} commits ==="
        for (design in SurfaceDesign.entries) {
            val metrics = result.byDesign.getValue(design)
            lines += "%-14s oneTap %.4f samePlace %.4f dup %.4f ".format(
                design.name,
                metrics.map { it.oneTapRate }.average(),
                metrics.map { it.samePlaceRate }.average(),
                metrics.map { it.duplicatesPerReturn }.average(),
            ) + "barMoves ${metrics.sumOf { it.barMoves }} " +
                "fqMoves ${metrics.sumOf { it.frequentMoves }} " +
                "newSeen %.3f".format(
                    metrics.map { it.newInstallRate }.average(),
                )
        }
        for ((name, metrics) in result.variants) {
            lines += "variant %-8s oneTap %.4f samePlace %.4f dup %.4f"
                .format(
                    name,
                    metrics.map { it.oneTapRate }.average(),
                    metrics.map { it.samePlaceRate }.average(),
                    metrics.map { it.duplicatesPerReturn }.average(),
                )
        }
        for (gate in evaluate(result)) {
            lines += "${gate.id} ${if (gate.pass) "PASS" else "FAIL"} " +
                "${gate.description}: ${gate.value}"
        }
        return lines.joinToString("\n")
    }
}

/**
 * Baseline file (§10.5): exact metric values per split, so any
 * later change needs an old → new table with a reason. Doubles
 * compare within [BASELINE_TOLERANCE] for platform math
 * (exp/ln ulps); counts compare exactly through the rates'
 * numerators being integers in the stored aggregates.
 */
internal object DikcizSurfaceBaseline {

    const val RESOURCE = "surface-replay-baseline-v1.json"
    const val TOLERANCE = 1e-6

    fun build(results: List<SurfaceSplitResult>): JSONObject {
        val root = JSONObject()
        root.put("schema", 1)
        root.put(
            "note",
            "RP1 replay baseline (amendment v2 §10.5). Exact " +
                "values; a change needs an old -> new table " +
                "with a reason in the unit report.",
        )
        for (result in results) {
            root.put(result.split, splitJson(result))
        }
        return root
    }

    private fun splitJson(result: SurfaceSplitResult): JSONObject {
        val split = JSONObject()
        split.put("traces", result.traces)
        split.put("launches", result.launches)
        split.put("commits", result.commits)
        val designs = JSONObject()
        // AG-W2 GRAPH is gated separately (§13.5); the
        // RP1 baseline stays byte-identical (GS-1).
        for (design in SurfaceDesign.entries.filter {
            it != SurfaceDesign.GRAPH
        }) {
            designs.put(
                design.name.lowercase(),
                metricsJson(result.byDesign.getValue(design)),
            )
        }
        split.put("designs", designs)
        val variants = JSONObject()
        for ((name, metrics) in result.variants) {
            variants.put(name, metricsJson(metrics))
        }
        split.put("variants", variants)
        val paired = JSONObject()
        paired.put(
            "oneTapVsNaive",
            pairedJson(
                result.paired(SurfaceDesign.DESIGN, SurfaceDesign.NAIVE) {
                    it.oneTapRate
                },
            ),
        )
        paired.put(
            "samePlaceVsNaive",
            pairedJson(
                result.paired(SurfaceDesign.DESIGN, SurfaceDesign.NAIVE) {
                    it.samePlaceRate
                },
            ),
        )
        paired.put(
            "oneTapVsShipped",
            pairedJson(
                result.paired(SurfaceDesign.DESIGN, SurfaceDesign.SHIPPED) {
                    it.oneTapRate
                },
            ),
        )
        paired.put(
            "oneTapVsFrecencyOnly",
            pairedJson(
                result.paired(
                    SurfaceDesign.DESIGN,
                    SurfaceDesign.FRECENCY_ONLY,
                ) { it.oneTapRate },
            ),
        )
        split.put("paired", paired)
        val gates = JSONObject()
        for (gate in DikcizSurfaceGates.evaluate(result)) {
            gates.put(gate.id, gate.pass)
        }
        split.put("gates", gates)
        return split
    }

    private fun metricsJson(metrics: List<SurfaceTraceMetrics>): JSONObject {
        val json = JSONObject()
        json.put("oneTapRate", metrics.map { it.oneTapRate }.average())
        json.put("samePlaceRate", metrics.map { it.samePlaceRate }.average())
        json.put(
            "duplicatesPerReturn",
            metrics.map { it.duplicatesPerReturn }.average(),
        )
        json.put("barMoves", metrics.sumOf { it.barMoves })
        json.put("frequentMoves", metrics.sumOf { it.frequentMoves })
        json.put("barReturns", metrics.sumOf { it.barReturns })
        json.put("barReturnsSame", metrics.sumOf { it.barReturnsSame })
        json.put("frequentReturns", metrics.sumOf { it.frequentReturns })
        json.put(
            "frequentReturnsSame",
            metrics.sumOf { it.frequentReturnsSame },
        )
        json.put(
            "maxCountedChanges",
            metrics.maxOf { it.maxCountedChanges },
        )
        json.put(
            "maxVisibleCountedChanges",
            metrics.maxOf { it.maxVisibleCountedChanges },
        )
        json.put("protectedCommits", metrics.sumOf { it.protectedCommits })
        json.put("protectedCovered", metrics.sumOf { it.protectedCovered })
        json.put("newInstallsSeen", metrics.sumOf { it.newInstallsSeen })
        json.put("newInstallsTotal", metrics.sumOf { it.newInstallsTotal })
        json.put("labelsChecked", metrics.sumOf { it.labelsChecked })
        json.put("labelsWrong", metrics.sumOf { it.labelsWrong })
        return json
    }

    private fun pairedJson(difference: PairedDifference): JSONObject =
        JSONObject()
            .put("mean", difference.mean)
            .put("halfWidth", difference.halfWidth)
            .put("lower", difference.lower)

    /**
     * Differences between a stored baseline and fresh results,
     * as `path: old -> new` lines. Empty means identical
     * within tolerance.
     */
    fun differences(
        stored: JSONObject,
        results: List<SurfaceSplitResult>,
    ): List<String> {
        val fresh = build(results)
        val lines = mutableListOf<String>()
        compareInto("", stored, fresh, lines)
        return lines
    }

    private fun compareInto(
        path: String,
        stored: Any?,
        fresh: Any?,
        lines: MutableList<String>,
    ) {
        when {
            stored is JSONObject && fresh is JSONObject -> {
                val keys = (stored.keys().asSequence().toSet() +
                    fresh.keys().asSequence().toSet()).sorted()
                for (key in keys) {
                    compareInto(
                        if (path.isEmpty()) key else "$path.$key",
                        if (stored.has(key)) stored.get(key) else null,
                        if (fresh.has(key)) fresh.get(key) else null,
                        lines,
                    )
                }
            }
            stored is Number && fresh is Number -> {
                val old = stored.toDouble()
                val new = fresh.toDouble()
                if (kotlin.math.abs(old - new) > TOLERANCE) {
                    lines += "$path: $old -> $new"
                }
            }
            stored != fresh -> lines += "$path: $stored -> $fresh"
        }
    }
}

/** Search-prior arithmetic shared by G-12 and rep-20. */
internal object DikcizSurfaceSearchPrior {

    /**
     * Raw prior sum for one app as `decoratedSort` computes it
     * (frecency + context sub-scores; graph/query/new-install
     * are zero in RP1), then the capped bonus via production
     * [DikcizFrecencyScoring.priorBonusFor] at a fuzzy tier.
     */
    fun rawPriorSum(breakdownScore: Double, contextMultiplier: Double): Int {
        val frecencyBonus = minOf(
            DikcizFrecencyScoring.MAX_FRECENCY_BONUS,
            round(2.0 * ln(1.0 + max(0.0, breakdownScore))).toInt(),
        )
        val context = contextMultiplier.coerceIn(
            1.0,
            org.fossify.home.dikciz.DikcizFrecencyMath
                .MAXIMUM_CONTEXT_MULTIPLIER,
        )
        val contextBonus = round(10.0 * ln(context)).toInt()
        return frecencyBonus + contextBonus
    }

    fun priorBonus(breakdownScore: Double, contextMultiplier: Double): Int =
        DikcizFrecencyScoring.priorBonusFor(
            2,
            rawPriorSum(breakdownScore, contextMultiplier),
        )

    /** Context multiplier for one app through production lifts. */
    fun contextMultiplier(
        packageName: String,
        events: List<DikcizLaunchEvent>,
        anchor: String?,
        hourOfDay: Int,
    ): Double = DikcizContextBoost.multiplier(
        packageName,
        events,
        org.fossify.home.dikciz.DikcizSearchContext(
            hourOfDay = hourOfDay,
            previousPackage = anchor,
        ),
        SurfaceEngineState::hourOfDay,
    )
}
