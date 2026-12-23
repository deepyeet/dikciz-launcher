package org.fossify.home.dikciz

import kotlin.math.roundToInt

/**
 * P4-T5a: WCAG AA contrast checker for theme tokens
 * (NEXT-QUEUE-V3 §9.5). Pure Kotlin, no Android types.
 *
 * The checker is deliberately schema-agnostic: theme
 * colours are not decided yet (T5b, design turn), so a
 * theme is checked as the explicit list of foreground /
 * background pairs it actually renders. [checkTheme]
 * refuses a pair list that cannot prove §9.5 — empty,
 * duplicate names, or missing a text, icon, or 10 sp
 * reason-line pair — so T5b cannot pass by enumerating
 * only the pairs that happen to look good. When T5b adds
 * a token, it adds the pairs that token renders in; the
 * thresholds and the alpha handling live here, once.
 *
 * Thresholds (WCAG 2.x AA): normal text 4.5:1, large
 * text 3:1, icons / non-text 3:1. "Large" is at least
 * 24 sp, or at least 18.66 sp bold (18 pt / 14 pt bold).
 * The 10 sp reason line is normal text and always needs
 * 4.5:1, whatever size a caller claims for it.
 *
 * Alpha: a translucent foreground is composited over its
 * background before measuring (the raw ratio overstates).
 * A translucent background needs the opaque backdrop it
 * renders over; without one the pair fails as unprovable
 * instead of being measured against an invented colour.
 */
internal enum class ThemePairKind {
    Text,
    Icon,
    ReasonLine,
}

internal data class ThemeColorPair(
    val name: String,
    val foregroundArgb: Int,
    val backgroundArgb: Int,
    val kind: ThemePairKind,
    /** Text size for [ThemePairKind.Text]; ignored otherwise. */
    val sizeSp: Float = DEFAULT_TEXT_SP,
    val bold: Boolean = false,
    /** Opaque colour under a translucent background. */
    val backdropArgb: Int? = null,
) {
    companion object {
        const val DEFAULT_TEXT_SP = 14f
        const val REASON_LINE_SP = 10f
    }
}

internal data class ThemeContrastFailure(
    val themeID: String,
    val pairName: String,
    /** Measured ratio, or 0.0 when the pair is unprovable. */
    val ratio: Double,
    val requiredRatio: Double,
    val problem: String,
) {
    override fun toString(): String =
        "$themeID/$pairName: $problem " +
            "(ratio %.2f, required %.2f)".format(ratio, requiredRatio)
}

internal object DikcizThemeContrast {

    const val NORMAL_TEXT_RATIO = 4.5
    const val LARGE_TEXT_RATIO = 3.0
    const val ICON_RATIO = 3.0
    const val LARGE_TEXT_MIN_SP = 24f
    const val LARGE_BOLD_TEXT_MIN_SP = 18.66f

    fun requiredRatio(pair: ThemeColorPair): Double =
        when (pair.kind) {
            ThemePairKind.Icon -> ICON_RATIO
            ThemePairKind.ReasonLine -> NORMAL_TEXT_RATIO
            ThemePairKind.Text -> if (isLargeText(pair)) {
                LARGE_TEXT_RATIO
            } else {
                NORMAL_TEXT_RATIO
            }
        }

    fun isLargeText(pair: ThemeColorPair): Boolean =
        pair.sizeSp >= LARGE_TEXT_MIN_SP ||
            (pair.bold && pair.sizeSp >= LARGE_BOLD_TEXT_MIN_SP)

    /**
     * Every failure in [pairs] for one theme, in pair
     * order; empty means the theme passes §9.5. Structural
     * problems (no pairs, a duplicated name, a missing
     * kind) are failures too, reported before pair ratios.
     */
    fun checkTheme(
        themeID: String,
        pairs: List<ThemeColorPair>,
    ): List<ThemeContrastFailure> {
        val failures = mutableListOf<ThemeContrastFailure>()
        fun structural(problem: String) {
            failures += ThemeContrastFailure(
                themeID = themeID,
                pairName = "<structure>",
                ratio = 0.0,
                requiredRatio = NORMAL_TEXT_RATIO,
                problem = problem,
            )
        }
        if (pairs.isEmpty()) {
            structural("theme enumerates no colour pairs")
            return failures
        }
        val duplicateNames = pairs.groupBy { it.name }
            .filterValues { it.size > 1 }
            .keys
        for (name in duplicateNames.sorted()) {
            structural("duplicate pair name '$name'")
        }
        for (kind in ThemePairKind.entries) {
            if (pairs.none { it.kind == kind }) {
                structural("no $kind pair enumerated")
            }
        }
        for (pair in pairs) {
            checkPair(themeID, pair)?.let { failures += it }
        }
        return failures
    }

    /** One pair's failure, or null when it passes. */
    fun checkPair(
        themeID: String,
        pair: ThemeColorPair,
    ): ThemeContrastFailure? {
        val required = requiredRatio(pair)
        val background = effectiveBackground(pair)
            ?: return ThemeContrastFailure(
                themeID = themeID,
                pairName = pair.name,
                ratio = 0.0,
                requiredRatio = required,
                problem = "translucent background without an " +
                    "opaque backdrop is unprovable",
            )
        val foreground = compositeOver(pair.foregroundArgb, background)
        val ratio = LauncherDesignTokens.contrastRatio(
            foreground,
            background,
        )
        if (ratio >= required) return null
        return ThemeContrastFailure(
            themeID = themeID,
            pairName = pair.name,
            ratio = ratio,
            requiredRatio = required,
            problem = "contrast below WCAG AA for ${pair.kind}",
        )
    }

    private fun effectiveBackground(pair: ThemeColorPair): Int? {
        if (alphaOf(pair.backgroundArgb) == OPAQUE_ALPHA) {
            return pair.backgroundArgb
        }
        val backdrop = pair.backdropArgb ?: return null
        if (alphaOf(backdrop) != OPAQUE_ALPHA) return null
        return compositeOver(pair.backgroundArgb, backdrop)
    }

    /**
     * Source-over composite of [foregroundArgb] over an
     * opaque [backgroundArgb]; result is opaque. Channel
     * rounding is to nearest, matching how the composited
     * colour renders.
     */
    fun compositeOver(foregroundArgb: Int, backgroundArgb: Int): Int {
        val alpha = alphaOf(foregroundArgb)
        if (alpha == OPAQUE_ALPHA) return foregroundArgb
        if (alpha == 0) return backgroundArgb or OPAQUE_MASK
        fun channel(shift: Int): Int {
            val foreground = (foregroundArgb shr shift) and CHANNEL_MASK
            val background = (backgroundArgb shr shift) and CHANNEL_MASK
            return (
                foreground * alpha +
                    background * (OPAQUE_ALPHA - alpha)
                ).toDouble().div(OPAQUE_ALPHA).roundToInt()
        }
        return OPAQUE_MASK or
            (channel(RED_SHIFT) shl RED_SHIFT) or
            (channel(GREEN_SHIFT) shl GREEN_SHIFT) or
            channel(BLUE_SHIFT)
    }

    /**
     * Parses `#RRGGBB` or `#AARRGGBB` (theme JSON spelling).
     * Anything else throws: a theme colour the checker
     * cannot read must fail loudly, never default.
     */
    fun parseHexColor(value: String): Int {
        val hex = value.removePrefix("#")
        require(value.startsWith("#") && (hex.length == 6 || hex.length == 8)) {
            "theme colour is not #RRGGBB or #AARRGGBB: $value"
        }
        val parsed = hex.toLongOrNull(16)
            ?: throw IllegalArgumentException(
                "theme colour is not hexadecimal: $value",
            )
        return if (hex.length == 6) {
            (parsed or OPAQUE_MASK.toLong()).toInt()
        } else {
            parsed.toInt()
        }
    }

    private fun alphaOf(argb: Int): Int =
        (argb ushr ALPHA_SHIFT) and CHANNEL_MASK

    private const val ALPHA_SHIFT = 24
    private const val RED_SHIFT = 16
    private const val GREEN_SHIFT = 8
    private const val BLUE_SHIFT = 0
    private const val CHANNEL_MASK = 0xFF
    private const val OPAQUE_ALPHA = 0xFF
    private const val OPAQUE_MASK = 0xFF000000.toInt()
}
