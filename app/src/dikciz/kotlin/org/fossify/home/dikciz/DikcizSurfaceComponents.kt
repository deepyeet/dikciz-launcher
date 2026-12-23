package org.fossify.home.dikciz

import kotlin.math.min

/**
 * Surface signal components (SG0, taskbar/Frequent amendment
 * §3.2 + §11.1): the named engine quantities the taskbar and
 * dynamic Frequent rankers normalize into [0, 1] signals.
 * Read-only and inert: nothing calls this yet, and no shipped
 * score changes. Every value is non-null; 0.0 means "no
 * evidence for this app".
 *
 * The engine is stateless objects, not an instance holding a
 * log, so the accessor takes its inputs explicitly (signals,
 * configuration, event log, local hour) instead of the
 * amendment's shorthand `surfaceComponents(packages, anchor,
 * nowMs)` on a presumed engine object. Callers pass the same
 * inputs the shipped paths use: usage signals as merged for
 * `DikcizFrecencyScoring.breakdown`, the frecency
 * configuration, the launch-event log, and the effective
 * `nowMs` (freeze-adjusted where the caller freezes).
 */
internal data class DikcizSurfaceComponents(
    /**
     * Decayed, day-saturated launch sum at the configured
     * half-life: the `F` in `freqScore = ln(1 + F)`, before
     * burst, context, demotion, pins, boosts and adjustments.
     * 0 for dont-learn packages and packages without signals.
     */
    val baseFrecency: Double,
    /**
     * Pair-follow lift for (anchor, package) from
     * [DikcizContextBoost]: >= 0, 0 below the evidence gate
     * (>= 4 own events, >= 3 transitions from the anchor),
     * 0 for the anchor itself and without an anchor.
     */
    val followLift: Double,
    /**
     * Hour-bucket lift only from [DikcizContextBoost]: >= 0,
     * 0 below the evidence gate. Charging and Bluetooth
     * lifts never enter this value.
     */
    val hourLift: Double,
    /**
     * Engine burst, `ln(1 + decayed)` at the 18h half-life,
     * capped at [DikcizSurfaceBurstCap] (1.1) per the signal
     * contract. Note the breakdown score caps burst at the
     * preset cap (0.6/1.1/1.4/1.6); the surface quantity is
     * fixed at 1.1 so its normalization denominator never
     * moves with the preset. Under the Balanced default the
     * two are the same value.
     */
    val burst: Double,
    /** Continuous demotion factor 0..1 from configuration. */
    val demotion: Double,
)

/** Fixed normalization caps for the surface lifts/burst. */
internal data class DikcizSurfaceComponentCaps(
    val followLift: Double,
    val hourLift: Double,
    val burst: Double,
)

/** Surface burst cap (amendment §3.2): fixed, preset-free. */
internal const val DikcizSurfaceBurstCap =
    DikcizFrecencyMath.DEFAULT_BURST_CAP

internal object DikcizSurfaceSignalAccessor {
    val surfaceComponentCaps = DikcizSurfaceComponentCaps(
        followLift = DikcizContextBoost.MAXIMUM_FOLLOW_LIFT,
        hourLift = DikcizContextBoost.MAXIMUM_HOUR_LIFT,
        burst = DikcizSurfaceBurstCap,
    )

    /**
     * Components for every package in [packages] (one entry
     * each, in set iteration order, zeros without evidence).
     *
     * [anchorPackage] is the last used eligible package, or
     * null. A hidden or dont-learn anchor yields follow 0 for
     * everyone, and events of hidden/dont-learn packages are
     * filtered out before the lift pass (the same filter the
     * breakdown path applies), so those packages never enter
     * the inputs. Eligibility itself is the caller's filter:
     * rankers receive only eligible packages (amendment
     * §3.4). [hourOfDay] is the local hour at [nowMs];
     * [hourOf] maps an event timestamp to its local hour.
     */
    fun surfaceComponents(
        packages: Set<String>,
        anchorPackage: String?,
        nowMs: Long,
        signalsByPackage: Map<String, DikcizAppSignals>,
        configuration: DikcizFrecencyConfiguration,
        events: List<DikcizLaunchEvent>,
        hourOfDay: Int,
        hourOf: (Long) -> Int,
    ): Map<String, DikcizSurfaceComponents> {
        val anchor = anchorPackage?.takeIf {
            it !in configuration.dontLearnPackages &&
                it !in configuration.hiddenPackages
        }
        val lifts = DikcizContextBoost.lifts(
            packages,
            events.filter {
                it.packageName !in configuration.dontLearnPackages &&
                    it.packageName !in configuration.hiddenPackages
            },
            DikcizSearchContext(
                hourOfDay = hourOfDay,
                previousPackage = anchor,
                // Charging/Bluetooth are not surface signals.
                useCharging = false,
                useBluetooth = false,
            ),
            hourOf,
        )
        val result = LinkedHashMap<String, DikcizSurfaceComponents>(
            packages.size,
        )
        for (packageName in packages) {
            // Dont-learn zeroes every training signal, exactly
            // as in breakdown(); demotion (an explicit owner
            // choice) still applies.
            val signals = if (
                packageName in configuration.dontLearnPackages
            ) {
                null
            } else {
                signalsByPackage[packageName]
            }
            val launchesByDay = signals?.launchesByDay
                ?.mapValues { it.value.toDouble() }
            val baseFrecency = launchesByDay?.let {
                DikcizFrecencyMath.decayedSaturated(
                    it, nowMs, configuration.halfLifeDays,
                )
            } ?: 0.0
            val burstUncapped = launchesByDay?.let {
                DikcizFrecencyMath.burstScoreUncapped(it, nowMs)
            } ?: 0.0
            val lift = lifts.getValue(packageName)
            result[packageName] = DikcizSurfaceComponents(
                baseFrecency = baseFrecency,
                followLift = lift.follow,
                hourLift = lift.hour,
                burst = min(DikcizSurfaceBurstCap, burstUncapped),
                demotion = configuration.demotions[packageName]
                    ?: 1.0,
            )
        }
        return result
    }
}
