package org.fossify.home.dikciz

import kotlin.math.ln
import kotlin.math.max

/**
 * Surface signal contract (TB1, DESIGN-AMENDMENT-TASKBAR-FREQUENT
 * v2 §3). Pure Kotlin: no Android types, no clock, no I/O, and
 * nothing calls this yet — SURF-T wires it to the dock.
 *
 * Every signal is a non-null number in `[0, 1]`; `0.0` means "no
 * evidence for this app". Whether a provider is on is a property
 * of the whole snapshot, never of one app: with a provider off
 * its signal is `0.0` for everyone, so order is unaffected.
 * Weights are fixed, sum to 1, and are never renormalized.
 */

/** One app's normalized surface signals, each in `[0, 1]`. */
internal data class SurfaceSignal(
    val frecency: Double,
    val follow: Double,
    val time: Double,
    val burst: Double,
)

/** Fixed signal weights for one surface; never renormalized. */
internal data class SurfaceWeights(
    val frecency: Double,
    val follow: Double,
    val time: Double,
    val burst: Double,
) {
    companion object {
        /** Taskbar smart slots (§3.3): follow-heavy, no burst. */
        val TASKBAR = SurfaceWeights(0.25, 0.60, 0.15, 0.0)

        /** Dynamic Frequent (§3.3). */
        val FREQUENT = SurfaceWeights(0.30, 0.50, 0.15, 0.05)
    }
}

internal object DikcizSurfaceSignals {

    /**
     * `ln(1 + F) / ln(1 + max(1, Fmax))` over the eligible apps
     * in [base] (base frecency before burst, context boost,
     * demotion and pins). Negative or NaN inputs read as `0.0`
     * (no evidence) so the result stays in `[0, 1]`.
     */
    fun normalizeFrecency(base: Map<String, Double>): Map<String, Double> {
        val clean = base.mapValues { (_, value) -> sane(value) }
        val fMax = clean.values.maxOrNull() ?: 0.0
        val denominator = ln(1.0 + max(1.0, fMax))
        return clean.mapValues { (_, value) -> ln(1.0 + value) / denominator }
    }

    /**
     * A context lift (follow or hour) over the engine maximum
     * for that component, clamped to `[0, 1]`; `0.0` when the
     * cap is not positive or either input is NaN.
     */
    fun normalizeLift(lift: Double, cap: Double): Double {
        if (cap.isNaN() || cap <= 0.0 || lift.isNaN()) return 0.0
        return (lift / cap).coerceIn(0.0, 1.0)
    }

    /**
     * `U = (w · s) × demotion` (§3.3). Demotion is the engine's
     * continuous factor in `[0, 1]`, multiplied once at the end;
     * it is clamped here so a bad caller cannot invert order.
     */
    fun utility(
        signal: SurfaceSignal,
        weights: SurfaceWeights,
        demotion: Double = 1.0,
    ): Double {
        val weighted = weights.frecency * sane(signal.frecency) +
            weights.follow * sane(signal.follow) +
            weights.time * sane(signal.time) +
            weights.burst * sane(signal.burst)
        val factor = if (demotion.isNaN()) 0.0 else demotion.coerceIn(0.0, 1.0)
        return weighted * factor
    }

    /** No-evidence floor: negative and NaN read as `0.0`. */
    private fun sane(value: Double): Double =
        if (value.isNaN() || value < 0.0) 0.0 else value
}
