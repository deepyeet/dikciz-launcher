package org.fossify.home.dikciz

/**
 * Reason labels (TB1, DESIGN-AMENDMENT-TASKBAR-FREQUENT v2 §6).
 * Pure Kotlin: no Android types, no clock, no I/O, and nothing
 * calls this yet. This is the only source for dock labels,
 * dynamic-Frequent labels, TalkBack text and sheet text once
 * SURF-T/SURF-F wire it; the string resources themselves arrive
 * with SURF-T (`strings_surfaces.xml`), named by [WhyCopy].
 *
 * Truth rule (§6.1): a label states something true when it is
 * computed. A signal may be named only by the removal test —
 * without that signal's contribution the app would not have
 * made either surface — so hysteresis survivors never claim a
 * reason that stopped being true. Reference: `smart_label` in
 * `sim/golden.py`.
 */

/** Why an app is shown. [NEW_INSTALL] and [HEAVY_USE] are Frequent-only. */
internal enum class WhyReason {
    RECENT,
    AFTER_APP,
    USUAL_TIME,
    HEAVY_USE,
    FREQUENT,
    SUGGESTED,
    PINNED,
    NEW_INSTALL,
}

/** Where the app sits, which decides which reasons can apply. */
internal enum class WhyPlace {
    RECENCY,
    SMART,
    ANCHOR,
    FREQUENT,
    FREQUENT_PIN,
    FREQUENT_NEW,
}

/** Copy length: dock/Frequent cell, TalkBack, or long-press sheet. */
internal enum class WhyTier {
    COMPACT,
    REGULAR,
    SPOKEN,
    SHEET,
}

/**
 * Inputs for one label. [bestOffSurface] is the highest utility
 * among eligible apps shown on neither surface (`cut`, 0 when
 * none). [anchorNameable] is false when the anchor app may not
 * be named (hidden, `dontLearn`, the launcher itself — WL-2);
 * follow then counts as 0 for the label.
 */
// detekt: card interface (§11.2) is one flat input record; splitting it would diverge from the spec
@Suppress("LongParameterList")
internal data class WhyInput(
    val place: WhyPlace,
    val ageMs: Long?,
    val utility: Double,
    val signal: SurfaceSignal,
    val weights: SurfaceWeights,
    val demotion: Double,
    val bestOffSurface: Double,
    val frecencyRank: Int?,
    val anchorNameable: Boolean,
    val rankLimit: Int = 16,
    /**
     * AG-W2: false when the graph follow signal rests
     * on fewer than three direct starts (evidence
     * below 2.0); "After {App}" then cannot be named
     * even when the removal test picks follow.
     */
    val followLabelAllowed: Boolean = true,
)

/**
 * One piece of copy as a string-resource name. [quantity] feeds
 * a plurals resource (minutes/hours/days, install age);
 * [needsAnchorName] means the resource takes the anchor app's
 * label as its format argument. The caller must never supply a
 * hidden or `dontLearn` name (WL-2).
 */
internal data class WhyCopy(
    val resName: String,
    val quantity: Int? = null,
    val needsAnchorName: Boolean = false,
)

internal object DikcizWhyLabels {

    private const val RECENT_WINDOW_MS = 60L * 60_000L
    private const val MINUTE_MS = 60_000L
    private const val HOUR_MS = 60L * MINUTE_MS
    private const val DAY_MS = 24L * HOUR_MS

    /** §6.1 reason, in rule order. */
    fun reason(input: WhyInput): WhyReason {
        when (input.place) {
            WhyPlace.RECENCY -> return WhyReason.RECENT
            WhyPlace.FREQUENT_NEW -> return WhyReason.NEW_INSTALL
            WhyPlace.FREQUENT_PIN -> return WhyReason.PINNED
            WhyPlace.ANCHOR ->
                return if (isRecent(input.ageMs)) WhyReason.RECENT else WhyReason.PINNED
            WhyPlace.SMART ->
                if (isRecent(input.ageMs)) return WhyReason.RECENT
            WhyPlace.FREQUENT -> Unit
        }
        return removalTest(input) ?: fallback(input)
    }

    /**
     * §6.2 copy for [reason] at [tier], or `null` when that
     * copy is never shown there: an age-based reason without an
     * age has no truthful text. Without usage access, spoken
     * and sheet copy that would say "used" says "opened from
     * here" instead (the `_opened` resources).
     */
    fun copy(
        reason: WhyReason,
        ageMs: Long?,
        tier: WhyTier,
        usageAccess: Boolean,
    ): WhyCopy? = when (reason) {
        WhyReason.RECENT -> recentCopy(ageMs, tier, usageAccess)
        WhyReason.AFTER_APP -> WhyCopy(
            resName = "why_after_app_${tier.suffix()}",
            needsAnchorName = tier != WhyTier.COMPACT,
        )
        WhyReason.USUAL_TIME -> usedCopy("why_usual_time", tier, usageAccess)
        WhyReason.HEAVY_USE -> usedCopy("why_heavy_use", tier, usageAccess)
        WhyReason.FREQUENT -> usedCopy("why_frequent", tier, usageAccess)
        WhyReason.SUGGESTED -> WhyCopy("why_suggested_${tier.suffix()}")
        WhyReason.PINNED -> WhyCopy("why_pinned_${tier.suffix()}")
        WhyReason.NEW_INSTALL -> newInstallCopy(ageMs, tier)
    }

    /**
     * Every resource name [copy] can return. SURF-T must define
     * all of them in `strings_surfaces.xml`; a test there proves
     * it. Age resources are plurals except the `now` forms.
     */
    val ALL_RES_NAMES: Set<String> = buildSet {
        for (tier in WhyTier.entries) {
            val suffix = tier.suffix()
            for (step in listOf("now", "minutes", "hours", "days")) {
                add("why_recent_${step}_$suffix")
                if (tier == WhyTier.SPOKEN || tier == WhyTier.SHEET) {
                    add("why_recent_${step}_${suffix}_opened")
                }
            }
            for (base in listOf("why_usual_time", "why_heavy_use", "why_frequent")) {
                add("${base}_$suffix")
                if (tier == WhyTier.SPOKEN || tier == WhyTier.SHEET) {
                    add("${base}_${suffix}_opened")
                }
            }
            add("why_after_app_$suffix")
            add("why_suggested_$suffix")
            add("why_pinned_$suffix")
            add("why_new_install_$suffix")
        }
    }

    private fun isRecent(ageMs: Long?): Boolean =
        ageMs != null && ageMs <= RECENT_WINDOW_MS

    /**
     * §6.1 rule 4: signal k may be named only if
     * `U ≥ cut` and `U − w_k·s_k·demotion < cut`. The largest
     * such contribution wins; ties go follow, time, burst.
     * Burst is Frequent-only (§6.2), and follow counts as 0
     * when the anchor may not be named (WL-2).
     */
    private fun removalTest(input: WhyInput): WhyReason? {
        val cut = input.bestOffSurface
        if (input.utility < cut) return null
        val candidates = listOf(
            WhyReason.AFTER_APP to contribution(
                input.weights.follow,
                if (input.anchorNameable &&
                    input.followLabelAllowed
                ) {
                    input.signal.follow
                } else {
                    0.0
                },
                input.demotion,
            ),
            WhyReason.USUAL_TIME to contribution(
                input.weights.time,
                input.signal.time,
                input.demotion,
            ),
            WhyReason.HEAVY_USE to contribution(
                input.weights.burst,
                if (input.place == WhyPlace.FREQUENT) input.signal.burst else 0.0,
                input.demotion,
            ),
        )
        return candidates
            .filter { (_, value) -> value > 0.0 && input.utility - value < cut }
            .maxByOrNull { (_, value) -> value }
            ?.first
    }

    private fun contribution(weight: Double, signal: Double, demotion: Double): Double {
        if (weight.isNaN() || signal.isNaN() || demotion.isNaN()) return 0.0
        return weight * signal * demotion
    }

    /** §6.1 rule 5: top-[WhyInput.rankLimit] by base frecency. */
    private fun fallback(input: WhyInput): WhyReason {
        val rank = input.frecencyRank
        return if (rank != null && rank < input.rankLimit) {
            WhyReason.FREQUENT
        } else {
            WhyReason.SUGGESTED
        }
    }

    /**
     * Age steps (§6.2): under 2 minutes "now", under 60 minutes
     * in minutes, under 24 hours in hours, then days. There is
     * no "Yesterday".
     */
    private fun recentCopy(ageMs: Long?, tier: WhyTier, usageAccess: Boolean): WhyCopy? {
        if (ageMs == null) return null
        val age = maxOf(0L, ageMs)
        val (step, quantity) = when {
            age < 2 * MINUTE_MS -> "now" to null
            age < HOUR_MS -> "minutes" to (age / MINUTE_MS).toInt()
            age < DAY_MS -> "hours" to (age / HOUR_MS).toInt()
            else -> "days" to (age / DAY_MS).toInt()
        }
        val opened = !usageAccess && (tier == WhyTier.SPOKEN || tier == WhyTier.SHEET)
        return WhyCopy(
            resName = "why_recent_${step}_${tier.suffix()}" + if (opened) "_opened" else "",
            quantity = quantity,
        )
    }

    private fun newInstallCopy(ageMs: Long?, tier: WhyTier): WhyCopy? {
        if (tier != WhyTier.SHEET) return WhyCopy("why_new_install_${tier.suffix()}")
        if (ageMs == null) return null
        return WhyCopy(
            resName = "why_new_install_sheet",
            quantity = (maxOf(0L, ageMs) / MINUTE_MS).toInt(),
        )
    }

    /** Copy whose spoken/sheet form says "used" (§6.2 note). */
    private fun usedCopy(base: String, tier: WhyTier, usageAccess: Boolean): WhyCopy {
        val opened = !usageAccess && (tier == WhyTier.SPOKEN || tier == WhyTier.SHEET)
        return WhyCopy("${base}_${tier.suffix()}" + if (opened) "_opened" else "")
    }

    private fun WhyTier.suffix(): String = name.lowercase()
}
