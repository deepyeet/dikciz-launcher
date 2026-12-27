package org.fossify.home.dikciz

/**
 * Verified new-install constants (0.116.0, NS-5), in one
 * place. These are the exact values the locked corpus
 * (`rep-03` search boost, `rep-17` Frequent cell) was
 * recorded against; centralizing them changes no value,
 * no formula and no surface. Consumers:
 * [DikcizNewInstallTracker] (search decay + tail slot),
 * [DikcizFrequentRanker] (dynamic Frequent new-install
 * cell) and the search-wiring fact refresh. The drawer
 * "new" badge window (3 days, `DrawerHost`) is a
 * different, presentation-only policy and deliberately
 * does not live here.
 */
internal object DikcizNewInstallPolicy {
    /** Search prior sub-score cap for this signal. */
    const val MAX_NEW_INSTALL_BONUS = 4

    /** Exponential time constant, minutes. */
    const val DECAY_TAU_MINUTES = 60.0

    /** Search boost hard expiry, minutes since install. */
    const val SEARCH_WINDOW_MINUTES = 180.0

    /** Tail-slot eligibility window, minutes since install. */
    const val TAIL_WINDOW_MINUTES = 120.0

    /** Dynamic Frequent cell window, minutes (`rep-17`). */
    const val FREQUENT_WINDOW_MINUTES = 114.0

    /** Tail-slot minimum decay. */
    const val MIN_TAIL_DECAY = 0.15

    /** Boost survives this many launches; the next zeroes it. */
    const val MAX_BOOSTED_LAUNCHES = 3
}
