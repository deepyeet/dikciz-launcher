package org.fossify.home.dikciz

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * New-install boost (P5b Add 4): a freshly installed app is
 * easy to find for its first hour / first three launches,
 * then the boost is gone and normal frecency governs.
 *
 * Two consumers, both bounded so muscle memory never moves:
 * - search: a [MAX_NEW_INSTALL_BONUS]-point sub-score inside
 *   the unified prior cap (`min(12, ...) < 14`), Tier 2/2.5
 *   only, so it can only break close text-score ties;
 * - the frecent bar: the rightmost tail slot only
 *   ([tailSlotCandidate]), never displacing slots `0..K-2`.
 *
 * Zero new permissions: `firstInstallTime` is on the standard
 * `PackageInfo` of already-queryable launchable apps. The
 * [launcherFirstRunMs] guard prevents bulk-boosting every
 * pre-installed app the first time Frecency itself runs.
 * Stateful and Kotlin-only: install/launch state never
 * crosses to the HTML widget (`jsParityRequired = false`).
 *
 * Launch-count semantics follow the locked corpus
 * (`rep-03`): the boost is active through the third launch
 * and zeroed on the fourth, i.e. the launch factor is
 * `(4 - launches) / 4`. (Carbon's draft formula
 * `1 - launches / 3` zeroed on the third launch and cannot
 * satisfy `rep-03`; see the P5b alias/new-install gate
 * record for the deviation note.)
 */
internal object DikcizNewInstallTracker {
    // Verified constants live in DikcizNewInstallPolicy
    // (NS-5); these aliases keep existing callers and
    // the locked rep-03 corpus values byte-identical.
    const val MAX_NEW_INSTALL_BONUS =
        DikcizNewInstallPolicy.MAX_NEW_INSTALL_BONUS
    const val DECAY_TAU_MINUTES =
        DikcizNewInstallPolicy.DECAY_TAU_MINUTES
    const val SEARCH_WINDOW_MINUTES =
        DikcizNewInstallPolicy.SEARCH_WINDOW_MINUTES
    const val TAIL_WINDOW_MINUTES =
        DikcizNewInstallPolicy.TAIL_WINDOW_MINUTES
    const val TAIL_MIN_DECAY =
        DikcizNewInstallPolicy.MIN_TAIL_DECAY
    const val MAX_BOOSTED_LAUNCHES =
        DikcizNewInstallPolicy.MAX_BOOSTED_LAUNCHES

    /**
     * Decay in `[0, 1]`: 1.0 at install, `exp(-1) = 0.368`
     * at 60 minutes with no launches, 0 after
     * [SEARCH_WINDOW_MINUTES] or once launches exceed
     * [MAX_BOOSTED_LAUNCHES].
     */
    fun decay(ageMinutes: Double, launchesSinceInstall: Int): Double {
        if (!ageMinutes.isFinite() || ageMinutes < 0.0 ||
            ageMinutes > SEARCH_WINDOW_MINUTES ||
            launchesSinceInstall > MAX_BOOSTED_LAUNCHES
        ) {
            return 0.0
        }
        val launchFactor = max(
            0.0,
            (MAX_BOOSTED_LAUNCHES + 1 - launchesSinceInstall)
                .toDouble() / (MAX_BOOSTED_LAUNCHES + 1),
        )
        return exp(-ageMinutes / DECAY_TAU_MINUTES) * launchFactor
    }

    /**
     * Decay from wall-clock timestamps with the pre-install
     * guard: an app installed at or before the launcher's own
     * first run (or with an unknown install time) never
     * boosts.
     */
    fun decayFromTimestamps(
        firstInstallMs: Long,
        launcherFirstRunMs: Long,
        nowMs: Long,
        launchesSinceInstall: Int,
    ): Double {
        if (firstInstallMs <= 0L ||
            firstInstallMs <= launcherFirstRunMs ||
            nowMs < firstInstallMs
        ) {
            return 0.0
        }
        return decay(
            (nowMs - firstInstallMs) / 60_000.0,
            launchesSinceInstall,
        )
    }

    /** Integer search sub-score `round(4 * decay)` in `[0, 4]`. */
    fun searchBonus(decay: Double): Int =
        (MAX_NEW_INSTALL_BONUS * decay.coerceIn(0.0, 1.0))
            .roundToInt()
            .coerceIn(0, MAX_NEW_INSTALL_BONUS)

    /** One candidate app for tail-slot selection. */
    internal data class TailCandidate(
        val packageName: String,
        val decay: Double,
        val ageMinutes: Double,
        val launchesSinceInstall: Int,
        val hidden: Boolean = false,
        val demoted: Boolean = false,
    )

    fun isTailEligible(candidate: TailCandidate): Boolean =
        !candidate.hidden && !candidate.demoted &&
            candidate.ageMinutes in 0.0..TAIL_WINDOW_MINUTES &&
            candidate.launchesSinceInstall <= MAX_BOOSTED_LAUNCHES &&
            candidate.decay >= TAIL_MIN_DECAY

    /**
     * The single app allowed into the tail slot: the eligible
     * candidate with the strongest decay that is not already
     * occupying slots `0..K-2` ([alreadyVisible] must exclude
     * the current tail occupant slot `K-1` itself, which the
     * new install displaces into overflow). Null when no
     * fresh install qualifies; ties break by package name so
     * selection is deterministic.
     */
    fun tailSlotCandidate(
        candidates: List<TailCandidate>,
        alreadyVisible: Set<String>,
    ): TailCandidate? = candidates
        .filter { isTailEligible(it) && it.packageName !in alreadyVisible }
        .sortedWith(
            compareByDescending<TailCandidate> { it.decay }
                .thenBy { it.packageName },
        )
        .firstOrNull()

    /** One fresh install's raw facts (AN-W1a wiring). */
    internal data class Fact(
        val packageName: String,
        val firstInstallMs: Long,
        val launchesSinceInstall: Int,
    )

    /**
     * Launch count since install from the owner launch
     * log. Only owner-UI launches are recorded there, so
     * launches from other launchers do not shorten the
     * boost; the time window still bounds it.
     */
    fun launchesSinceInstall(
        events: List<DikcizLaunchEvent>,
        packageName: String,
        firstInstallMs: Long,
    ): Int = events.count { event ->
        event.packageName == packageName &&
            event.timestampMilliseconds >= firstInstallMs
    }

    /**
     * Decay map for search inputs at [nowMs], from facts
     * captured earlier: decay is recomputed at read time
     * so it ages correctly between catalogue refreshes,
     * and expired/exhausted installs drop out. The
     * `newInstallBoostEnabled` switch (SURF-CFG) gates
     * the caller, not this pure decay.
     */
    fun decayByPackage(
        facts: List<Fact>,
        launcherFirstRunMs: Long,
        nowMs: Long,
    ): Map<String, Double> = facts.mapNotNull { fact ->
        val decay = decayFromTimestamps(
            fact.firstInstallMs, launcherFirstRunMs, nowMs,
            fact.launchesSinceInstall,
        )
        if (decay > 0.0) fact.packageName to decay else null
    }.toMap()

    /** Explainability label, e.g. `Installed 5m ago`. */
    fun whyLabel(ageMinutes: Double): String =
        "Installed ${max(0, ageMinutes.toInt())}m ago"
}
