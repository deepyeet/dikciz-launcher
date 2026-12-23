package org.fossify.home.dikciz.eval

import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * Synthetic launch traces for the RP1 replay gates
 * (DESIGN-AMENDMENT-TASKBAR-FREQUENT v2 §10.1). This is a port
 * of `gen_trace` in `sim/surfaces_v2_sim.py` — same traffic
 * model, same event mix — with a self-contained deterministic
 * RNG so the traces are identical on every JVM. The Python
 * code is evidence and a source of vectors, never a gate; the
 * gates run this generator against the production rankers and
 * engine (see [DikcizSurfaceReplay]).
 *
 * Trace content (§10.1): 90 apps, 10% of launches from outside
 * the launcher, 40% away from the home page, chains of brief
 * (under 5 s) transient apps after some external launches, one
 * uninstall (app 6 on day 10), four single installs (days 2, 5,
 * 9, 12) and one burst of three installs (day 8). Fourteen
 * days. Families: structured (time bands + follow chains),
 * flat (neither), drift (popularity permutes at day 7).
 *
 * Seeds are the amendment's: DEV 81001–81010, HELD-OUT
 * 82001–82010, three families each, 30 traces per split. The
 * held-out seeds must not be run before tuning is frozen
 * (§10.5); the gate test keeps the splits in separate test
 * methods so a DEV-only run never touches them.
 */
internal enum class SurfaceTraceFamily(val seedOffset: Long) {
    STRUCTURED(0L),
    FLAT(1L),
    DRIFT(2L),
}

/** How a trace event reached the foreground. */
internal enum class SurfaceTraceKind {
    /** Launched from this launcher; a commit precedes it. */
    OWN,

    /** Launched from outside (notification, other app, …). */
    EXTERNAL,

    /** Brief (< 5 s) app in a chain after an external launch. */
    TRANSIENT,
}

/**
 * One foregrounding in a trace. [home] is whether the launch
 * started from the page holding the Frequent widget (the
 * taskbar is on every page); meaningless for non-own kinds.
 */
internal data class SurfaceTraceEvent(
    val timeMs: Long,
    val appIndex: Int,
    val kind: SurfaceTraceKind,
    val home: Boolean,
) {
    val packageName: String get() = surfacePackageName(appIndex)
}

/**
 * A generated trace: time-ordered events plus the install
 * schedule. Apps not in [installTimeMs] were installed before
 * the trace starts; [uninstallAppIndex] leaves the catalogue
 * at [uninstallTimeMs].
 */
internal data class SurfaceTrace(
    val seed: Int,
    val family: SurfaceTraceFamily,
    val events: List<SurfaceTraceEvent>,
    val installTimeMs: Map<Int, Long>,
    val uninstallAppIndex: Int,
    val uninstallTimeMs: Long,
) {
    /** Catalogue membership at [timeMs] (installed, not removed). */
    fun isAlive(appIndex: Int, timeMs: Long): Boolean {
        val installedAt = installTimeMs[appIndex]
        if (installedAt != null && timeMs < installedAt) return false
        if (appIndex == uninstallAppIndex && timeMs >= uninstallTimeMs) {
            return false
        }
        return true
    }

    fun eligiblePackages(timeMs: Long): Set<String> =
        (0 until DikcizSurfaceTraceGenerator.APP_COUNT)
            .filter { isAlive(it, timeMs) }
            .mapTo(LinkedHashSet()) { surfacePackageName(it) }
}

/** Zero-padded so lexicographic order is numeric order. */
internal fun surfacePackageName(appIndex: Int): String =
    "app" + appIndex.toString().padStart(2, '0')

internal object DikcizSurfaceTraceGenerator {

    const val APP_COUNT = 90
    const val DAYS = 14

    /** Trace epoch: a UTC midnight, so hour-of-day is arithmetic. */
    const val START_MS = 20_000L * 24L * 60L * 60L * 1000L

    private const val MINUTE_MS = 60_000L
    private const val DAY_MINUTES = 1440.0

    private val TRANSIENT_APPS = 70..79
    private val SINGLE_INSTALLS = listOf(80, 81, 82, 83)
    private val SINGLE_INSTALL_DAYS = listOf(2, 5, 9, 12)
    private val BURST_INSTALLS = listOf(84, 85, 86)
    private const val UNINSTALL_APP = 6
    private const val UNINSTALL_DAY = 10

    val DEV_SEEDS: IntRange = 81001..81010
    val HELD_OUT_SEEDS: IntRange = 82001..82010

    fun generate(seed: Int, family: SurfaceTraceFamily): SurfaceTrace {
        val rng = SplitMix64(seed * 7L + family.seedOffset)
        val base = DoubleArray(APP_COUNT) {
            1.0 / (it + 1).toDouble().pow(1.1)
        }
        val perm = (0 until APP_COUNT).toMutableList()
        if (family == SurfaceTraceFamily.DRIFT) {
            val head = perm.subList(0, 30).toMutableList()
            shuffle(head, rng)
            for (index in head.indices) perm[index] = head[index]
        }
        val bands = List(APP_COUNT) {
            if (family == SurfaceTraceFamily.FLAT || rng.nextDouble() < 0.45) {
                null
            } else {
                TIME_BANDS[rng.nextInt(TIME_BANDS.size)]
            }
        }
        val chains = mutableMapOf<Int, MutableList<Int>>()
        if (family != SurfaceTraceFamily.FLAT) {
            repeat(10) {
                val pair = sampleWithoutReplacement(30, 2, rng)
                chains.getOrPut(pair[0]) { mutableListOf() } += pair[1]
            }
        }
        val installMinutes = mutableMapOf<Int, Double>()
        SINGLE_INSTALLS.forEachIndexed { index, app ->
            installMinutes[app] =
                SINGLE_INSTALL_DAYS[index] * DAY_MINUTES + 600.0 + 100.0 * index
        }
        BURST_INSTALLS.forEachIndexed { index, app ->
            installMinutes[app] = 8 * DAY_MINUTES + 900.0 + 4.0 * index
        }
        val uninstallMinutes = UNINSTALL_DAY * DAY_MINUTES

        fun alive(app: Int, t: Double): Boolean {
            val installedAt = installMinutes[app]
            if (installedAt != null && t < installedAt) return false
            return !(app == UNINSTALL_APP && t >= uninstallMinutes)
        }

        fun sample(t: Double, exclude: Int?): Int {
            val hour = ((t % DAY_MINUTES) / 60.0).toInt()
            val weights = DoubleArray(APP_COUNT)
            for (app in 0 until APP_COUNT) {
                if (app in TRANSIENT_APPS || app == exclude || !alive(app, t)) {
                    continue
                }
                val popularity =
                    if (family == SurfaceTraceFamily.DRIFT &&
                        t >= 7 * DAY_MINUTES
                    ) {
                        base[perm[app]]
                    } else {
                        base[app]
                    }
                val band = bands[app]
                val bandFactor = when {
                    band == null -> 1.0
                    inBand(band, hour) -> 3.0
                    else -> 0.5
                }
                weights[app] = popularity * bandFactor
            }
            return weightedChoice(weights, rng)
        }

        // Sessions: a first launch, then a chain of follow-ups
        // (follow habits, switch-backs, fresh samples).
        val raw = mutableListOf<Pair<Double, Int>>()
        for (day in 0 until DAYS) {
            val sessions = maxOf(4, rng.nextGaussian(14.0, 3.0).toInt())
            repeat(sessions) {
                var t = day * DAY_MINUTES +
                    weightedChoice(HOUR_WEIGHTS, rng) * 60.0 +
                    rng.nextDouble() * 60.0
                val sequence = mutableListOf(sample(t, null))
                raw += t to sequence[0]
                while (sequence.size < 10 && rng.nextDouble() < 0.6) {
                    t += rng.nextExponential(3.0)
                    val last = sequence.last()
                    val roll = rng.nextDouble()
                    var next: Int? = null
                    val followers = chains[last]
                    if (followers != null && roll < 0.5) {
                        val candidate = followers[rng.nextInt(followers.size)]
                        if (alive(candidate, t)) next = candidate
                    }
                    if (next == null && roll < 0.8) {
                        val previous = sequence.dropLast(1).asReversed()
                            .distinct().filter { it != last }.take(4)
                        if (previous.isNotEmpty()) {
                            val weights = doubleArrayOf(8.0, 4.0, 2.0, 1.0)
                                .copyOf(previous.size)
                            next = previous[weightedChoice(weights, rng)]
                        }
                    }
                    val chosen = next ?: sample(t, last)
                    if (chosen != last) {
                        sequence += chosen
                        raw += t to chosen
                    }
                }
            }
        }
        // Most installs get opened soon after, a few times.
        for ((app, installedAt) in installMinutes) {
            if (rng.nextDouble() < 0.85) {
                var t = installedAt + rng.nextUniform(5.0, 30.0)
                repeat(rng.nextInt(3) + 1) {
                    raw += t to app
                    t += rng.nextUniform(5.0, 25.0)
                }
            }
        }
        raw.sortWith(compareBy({ it.first }, { it.second }))

        val events = mutableListOf<SurfaceTraceEvent>()
        var previousApp: Int? = null
        for ((t, app) in raw) {
            if (app == previousApp || !alive(app, t)) continue
            previousApp = app
            val external = rng.nextDouble() < 0.10
            events += SurfaceTraceEvent(
                timeMs = toMs(t),
                appIndex = app,
                kind = if (external) {
                    SurfaceTraceKind.EXTERNAL
                } else {
                    SurfaceTraceKind.OWN
                },
                home = rng.nextDouble() >= 0.40,
            )
            if (external && rng.nextDouble() < 0.3) {
                val chain = sampleWithoutReplacement(
                    TRANSIENT_APPS.count(),
                    rng.nextInt(5) + 1,
                    rng,
                )
                var chainT = t
                for (offset in chain) {
                    chainT += 0.05
                    events += SurfaceTraceEvent(
                        timeMs = toMs(chainT),
                        appIndex = TRANSIENT_APPS.first + offset,
                        kind = SurfaceTraceKind.TRANSIENT,
                        home = false,
                    )
                }
            }
        }
        return SurfaceTrace(
            seed = seed,
            family = family,
            events = events,
            installTimeMs = installMinutes.mapValues { toMs(it.value) },
            uninstallAppIndex = UNINSTALL_APP,
            uninstallTimeMs = toMs(uninstallMinutes),
        )
    }

    private fun toMs(minutes: Double): Long =
        START_MS + (minutes * MINUTE_MS).roundToLong()

    private fun inBand(band: Pair<Int, Int>, hour: Int): Boolean {
        val (low, high) = band
        return if (high > 24) {
            hour >= low || hour < high - 24
        } else {
            hour in low until high
        }
    }

    private val TIME_BANDS = listOf(6 to 10, 10 to 17, 17 to 22, 22 to 26)

    private val HOUR_WEIGHTS = doubleArrayOf(
        0.2, 0.1, 0.1, 0.1, 0.1, 0.3, 0.8, 1.2, 1.5, 1.3, 1.2, 1.2,
        1.4, 1.2, 1.1, 1.1, 1.2, 1.3, 1.4, 1.5, 1.5, 1.3, 1.0, 0.6,
    )

    private fun shuffle(list: MutableList<Int>, rng: SplitMix64) {
        for (index in list.size - 1 downTo 1) {
            val swap = rng.nextInt(index + 1)
            val held = list[index]
            list[index] = list[swap]
            list[swap] = held
        }
    }

    private fun sampleWithoutReplacement(
        population: Int,
        count: Int,
        rng: SplitMix64,
    ): List<Int> {
        val pool = (0 until population).toMutableList()
        shuffle(pool, rng)
        return pool.take(count)
    }

    private fun weightedChoice(weights: DoubleArray, rng: SplitMix64): Int {
        val total = weights.sum()
        var roll = rng.nextDouble() * total
        for (index in weights.indices) {
            roll -= weights[index]
            if (roll < 0.0) return index
        }
        return weights.size - 1
    }
}

/**
 * SplitMix64: small, fully specified, identical everywhere.
 * The replay baseline locks exact metrics, so the trace RNG
 * must never depend on a stdlib implementation detail.
 */
internal class SplitMix64(seed: Long) {
    private var state: Long = seed
    private var spareGaussian: Double? = null

    fun nextLong(): Long {
        state += GOLDEN_GAMMA
        var z = state
        z = (z xor (z ushr 30)) * MIX_A
        z = (z xor (z ushr 27)) * MIX_B
        return z xor (z ushr 31)
    }

    /** Uniform in [0, 1). */
    fun nextDouble(): Double =
        (nextLong() ushr 11).toDouble() / (1L shl 53).toDouble()

    /** Uniform in [0, bound). */
    fun nextInt(bound: Int): Int {
        require(bound > 0)
        return (nextDouble() * bound).toInt().coerceAtMost(bound - 1)
    }

    fun nextUniform(low: Double, high: Double): Double =
        low + nextDouble() * (high - low)

    fun nextExponential(mean: Double): Double =
        -ln(1.0 - nextDouble()) * mean

    fun nextGaussian(mean: Double, deviation: Double): Double {
        spareGaussian?.let {
            spareGaussian = null
            return mean + deviation * it
        }
        var u: Double
        var v: Double
        var radius: Double
        do {
            u = nextDouble() * 2.0 - 1.0
            v = nextDouble() * 2.0 - 1.0
            radius = u * u + v * v
        } while (radius >= 1.0 || radius == 0.0)
        val scale = sqrt(-2.0 * ln(radius) / radius)
        spareGaussian = v * scale
        return mean + deviation * (u * scale)
    }

    private companion object {
        // SplitMix64 constants (Steele, Lea & Flood 2014).
        val GOLDEN_GAMMA: Long = 0x9E3779B97F4A7C15uL.toLong()
        val MIX_A: Long = 0xBF58476D1CE4E5B9uL.toLong()
        val MIX_B: Long = 0x94D049BB133111EBuL.toLong()
    }
}

