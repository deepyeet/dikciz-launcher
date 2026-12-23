package org.fossify.home.dikciz

import kotlin.math.roundToInt
import org.json.JSONObject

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
 *
 * Theme documents are read through the production codecs
 * ([themePairs]): colours are the production `#RRGGBB` /
 * `#RRGGBBAA` spelling (alpha last, as
 * [DikcizStyleCodec] validates and the style renderer
 * renders), required theme fields are required, opacity
 * multiplies the colour's own alpha as the renderer does,
 * and an unknown field anywhere fails instead of being
 * silently unchecked — a new theme token must add its
 * pairs here in the same change that adds the field.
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
     * Parses the production theme spelling `#RRGGBB` or
     * `#RRGGBBAA` (alpha LAST, matching [DikcizStyleCodec]
     * validation and the style renderer's CSS-colour
     * parsing) into an ARGB int. Anything else throws: a
     * theme colour the checker cannot read must fail
     * loudly, never default. Reading the 8-digit form as
     * `#AARRGGBB` would silently swap red and alpha.
     */
    fun parseHexColor(value: String): Int {
        val hex = value.removePrefix("#")
        require(value.startsWith("#") && (hex.length == 6 || hex.length == 8)) {
            "theme colour is not #RRGGBB or #RRGGBBAA: $value"
        }
        val parsed = hex.toLongOrNull(16)
            ?: throw IllegalArgumentException(
                "theme colour is not hexadecimal: $value",
            )
        return if (hex.length == 6) {
            (parsed or OPAQUE_MASK.toLong()).toInt()
        } else {
            val rgb = (parsed ushr RGBA_ALPHA_SHIFT).toInt()
            val alpha = (parsed and CHANNEL_MASK.toLong()).toInt()
            (alpha shl ALPHA_SHIFT) or rgb
        }
    }

    /**
     * Multiplies a colour's own alpha by [opacity], as
     * the style renderer does when rendering a widget
     * background (`alpha * opacity`, truncated): a
     * `#RRGGBBAA` surface at opacity 0.5 renders at half
     * its stated alpha, not at alpha 0.5. Replacing the
     * alpha instead would overstate the surface's
     * opacity and the contrast measured over it.
     */
    fun applyOpacity(argb: Int, opacity: Double): Int {
        require(opacity.isFinite() && opacity in 0.0..1.0) {
            "opacity must be 0 through 1: $opacity"
        }
        val alpha = (alphaOf(argb) * opacity).toInt()
            .coerceIn(0, OPAQUE_ALPHA)
        return (alpha shl ALPHA_SHIFT) or (argb and RGB_MASK)
    }

    /**
     * The colour pairs a theme document renders, read
     * through the production codecs so the checker sees
     * exactly what the launcher renders: required fields
     * are required (no defaults invented here), unknown
     * fields at any level throw [HomeConfigException]
     * (a new token cannot slip in unchecked), the widget
     * surface alpha is its colour alpha multiplied by
     * its opacity, and a wallpaper backdrop — whose
     * pixels the checker cannot know — fails as
     * unprovable instead of being measured against the
     * background colour alone.
     */
    fun themePairs(themeID: String, document: JSONObject): List<ThemeColorPair> {
        requireOnlyThemeKeys(themeID, document)
        val launcher = DikcizLauncherBackgroundCodec.parseRequired(
            document,
            "theme.$themeID",
        )
        if (launcher.wallpaper != null) {
            throw HomeConfigException(
                "theme.$themeID.background.wallpaper makes " +
                    "contrast unprovable against a known backdrop",
            )
        }
        val style = DikcizStyleCodec.parseRequiredThemeWidgetStyle(
            document,
            "theme.$themeID",
        )
        val launcherBackground = parseHexColor(launcher.color)
        // The production codec requires every field read
        // below in a theme; requireNotNull keeps that a
        // loud failure here if the codec ever loosens,
        // instead of a defaulted colour passing unchecked.
        val widgetBackground = applyOpacity(
            parseHexColor(
                requireNotNull(style.background?.color) {
                    "theme.$themeID.widgetStyle.background.color is required"
                },
            ),
            requireNotNull(style.background?.opacity) {
                "theme.$themeID.widgetStyle.background.opacity is required"
            },
        )
        val border = parseHexColor(
            requireNotNull(style.border?.color) {
                "theme.$themeID.widgetStyle.border.color is required"
            },
        )
        val text = parseHexColor(
            requireNotNull(style.text?.color) {
                "theme.$themeID.widgetStyle.text.color is required"
            },
        )
        val textSizeSp = requireNotNull(style.text?.sizeSP) {
            "theme.$themeID.widgetStyle.text.sizeSp is required"
        }.toFloat()
        fun pair(
            name: String,
            foreground: Int,
            background: Int,
            kind: ThemePairKind,
            sizeSp: Float = ThemeColorPair.DEFAULT_TEXT_SP,
            backdrop: Int? = null,
        ) = ThemeColorPair(
            name = name,
            foregroundArgb = foreground,
            backgroundArgb = background,
            kind = kind,
            sizeSp = sizeSp,
            backdropArgb = backdrop,
        )
        return listOf(
            pair(
                "textOnWidget", text, widgetBackground,
                ThemePairKind.Text, textSizeSp, launcherBackground,
            ),
            pair(
                "textOnLauncherBackground", text, launcherBackground,
                ThemePairKind.Text, textSizeSp,
            ),
            pair(
                "reasonLineOnWidget", text, widgetBackground,
                ThemePairKind.ReasonLine,
                ThemeColorPair.REASON_LINE_SP, launcherBackground,
            ),
            pair(
                "reasonLineOnLauncherBackground", text,
                launcherBackground, ThemePairKind.ReasonLine,
                ThemeColorPair.REASON_LINE_SP,
            ),
            pair(
                "borderOnWidget", border, widgetBackground,
                ThemePairKind.Icon,
                backdrop = launcherBackground,
            ),
            pair(
                "borderOnLauncherBackground", border,
                launcherBackground, ThemePairKind.Icon,
            ),
        )
    }

    /**
     * Top-level theme fields the checker knows how to
     * prove. Anything else — a new token section added
     * by T5b — fails here until its pairs are enumerated
     * in [themePairs]; missing required fields fail in
     * the production codecs below.
     */
    private fun requireOnlyThemeKeys(themeID: String, document: JSONObject) {
        val iterator = document.keys()
        while (iterator.hasNext()) {
            val key = iterator.next()
            if (key !in THEME_KEYS) {
                throw HomeConfigException(
                    "theme.$themeID has an unknown field: $key " +
                        "(enumerate its contrast pairs)",
                )
            }
        }
        for (key in THEME_KEYS) {
            if (!document.has(key) || document.isNull(key)) {
                throw HomeConfigException(
                    "theme.$themeID.$key is required",
                )
            }
        }
    }

    private fun alphaOf(argb: Int): Int =
        (argb ushr ALPHA_SHIFT) and CHANNEL_MASK

    private const val ALPHA_SHIFT = 24
    private const val RED_SHIFT = 16
    private const val GREEN_SHIFT = 8
    private const val BLUE_SHIFT = 0
    /** Bits below RGB in the `#RRGGBBAA` spelling. */
    private const val RGBA_ALPHA_SHIFT = 8
    private const val CHANNEL_MASK = 0xFF
    private const val RGB_MASK = 0x00FFFFFF
    private const val OPAQUE_ALPHA = 0xFF
    private const val OPAQUE_MASK = 0xFF000000.toInt()
    private val THEME_KEYS = setOf(
        "version",
        "title",
        DikcizLauncherBackgroundCodec.BACKGROUND_KEY,
        DikcizStyleCodec.THEME_WIDGET_STYLE_KEY,
    )
}
