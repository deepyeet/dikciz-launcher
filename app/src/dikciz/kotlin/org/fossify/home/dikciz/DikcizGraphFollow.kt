package org.fossify.home.dikciz

/**
 * AG-W2 graph follow signal (E6 adjudication §13.2):
 * on the taskbar and in dynamic Frequent the graph
 * takes the place of today's pair-follow lift, never
 * added to it. Pure Kotlin.
 *
 * The documented 0.35 affinity threshold is dropped
 * (§3.12): simulation showed it removes nearly all
 * benefit. Instead the signal needs decayed direct
 * evidence of at least [MIN_EVIDENCE] and an anchor
 * started at most 15 minutes ago, and an "After {App}"
 * label needs [MIN_LABEL_EVIDENCE] — never fewer than
 * three starts of the app directly after the anchor
 * (two full-weight starts decay below 2.0 at once;
 * four dock starts at 0.5 do the same).
 */
internal object DikcizGraphFollow {
    const val MIN_EVIDENCE = 1.5
    const val MIN_LABEL_EVIDENCE = 2.0
    const val MAX_ANCHOR_AGE_MS = 15 * 60_000L

    fun signal(
        affinity: Double,
        evidence: Double,
        anchorAgeMs: Long,
    ): Double =
        if (
            evidence < MIN_EVIDENCE ||
            anchorAgeMs !in 0..MAX_ANCHOR_AGE_MS ||
            affinity.isNaN()
        ) {
            0.0
        } else {
            minOf(1.0, affinity / 0.55).coerceAtLeast(0.0)
        }

    fun mayNameAnchor(evidence: Double): Boolean =
        evidence >= MIN_LABEL_EVIDENCE
}
