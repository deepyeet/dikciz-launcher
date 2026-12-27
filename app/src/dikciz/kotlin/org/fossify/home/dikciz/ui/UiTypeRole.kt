package org.fossify.home.dikciz.ui

import android.content.res.Configuration
import android.graphics.Typeface
import android.os.Build
import android.util.TypedValue
import android.widget.EditText
import android.widget.TextView
import androidx.core.view.ViewCompat
import kotlin.math.roundToInt

/**
 * PL-1.2 type roles (plan 1.3). All sizes are sp and follow
 * the system font size without a cap; heights follow the
 * text, never the other way round. Settings and menus use
 * the system font; a theme font applies to app names and
 * widget text only. Weights use real font cuts; bold is
 * drawn artificially only for a theme font that has none.
 */
internal enum class UiTypeRole(
    val sizeSp: Float,
    val lineHeightSp: Float,
    val weight: Int,
) {
    Title(28f, 36f, 400),
    DialogTitle(22f, 28f, 500),
    Row(16f, 24f, 400),
    Body(14f, 20f, 400),
    Button(14f, 20f, 500),
    Section(14f, 20f, 600),
    Label(12f, 16f, 500),
    Reason(10f, 13f, 400),
}

/** Apply a type role to a text view, in the current palette. */
private val HEADING_ROLES = setOf(UiTypeRole.Title, UiTypeRole.DialogTitle, UiTypeRole.Section)

internal fun TextView.applyUiType(
    role: UiTypeRole,
    color: Int = UiTheme.current.onSurface,
    typeface: Typeface? = null,
) {
    setTextSize(TypedValue.COMPLEX_UNIT_SP, role.sizeSp)
    // Line height follows the font's own measurements scaled
    // by the role ratio, so a band can never cut the text.
    val fontMetrics = paint.fontMetrics
    val naturalLinePx = fontMetrics.descent - fontMetrics.ascent
    val targetLinePx = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP,
        role.lineHeightSp,
        resources.displayMetrics,
    )
    if (naturalLinePx > 0f) {
        setLineSpacing(0f, targetLinePx / naturalLinePx)
    }
    setTextColor(color)
    // PL-10.2: what is written as a title is a heading TalkBack can jump between.
    if (this !is EditText && role in HEADING_ROLES) ViewCompat.setAccessibilityHeading(this, true)
    applyUiWeight(role.weight, typeface)
    includeFontPadding = false
}

/** A face for one weight, plus whether bold must be drawn. */
internal data class UiTypeface(
    val typeface: Typeface,
    val fakeBold: Boolean,
)

private const val MAX_FONT_WEIGHT = 1000
private const val WEIGHT_MEDIUM = 500
private const val WEIGHT_SEMI_BOLD = 600
private const val SYSTEM_MEDIUM_FAMILY = "sans-serif-medium"

/** Set [weight] on the view, from [themeFont] if there is one. */
internal fun TextView.applyUiWeight(
    weight: Int,
    themeFont: Typeface? = null,
) {
    val resolved = uiTypeface(weight, themeFont)
    typeface = resolved.typeface
    paint.isFakeBoldText = resolved.fakeBold
}

/**
 * API 28+ asks for the exact weight, so 500 is the real
 * Medium cut. Null [themeFont] is the system font.
 */
internal fun uiTypeface(
    weight: Int,
    themeFont: Typeface? = null,
): UiTypeface {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
        return uiTypefaceBeforeApi28(weight, themeFont)
    }
    val custom = themeFont?.takeIf { it != Typeface.DEFAULT }
    return UiTypeface(
        typeface = Typeface.create(
            custom ?: Typeface.DEFAULT,
            weight,
            false,
        ),
        fakeBold = custom != null && weight >= WEIGHT_MEDIUM &&
            !Typeface.create(custom, WEIGHT_SEMI_BOLD, false).isBold,
    )
}

/** API 26/27 cannot ask for a number: named cuts only. */
internal fun uiTypefaceBeforeApi28(
    weight: Int,
    themeFont: Typeface? = null,
): UiTypeface {
    val custom = themeFont?.takeIf { it != Typeface.DEFAULT }
    if (custom == null) {
        val face = when {
            weight >= WEIGHT_SEMI_BOLD ->
                Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            weight >= WEIGHT_MEDIUM -> Typeface.create(
                SYSTEM_MEDIUM_FAMILY,
                Typeface.NORMAL,
            )
            else -> Typeface.DEFAULT
        }
        return UiTypeface(face, fakeBold = false)
    }
    val bold = Typeface.create(custom, Typeface.BOLD)
    return UiTypeface(
        typeface = if (weight >= WEIGHT_SEMI_BOLD) bold else custom,
        fakeBold = weight >= WEIGHT_MEDIUM && !bold.isBold,
    )
}

/** Reserved height in px for [lines] of [role] at [fontScale]. */
internal fun uiTypeReservePx(
    role: UiTypeRole,
    lines: Int,
    density: Float,
    fontScale: Float,
): Int = (role.lineHeightSp * lines * density * fontScale)
    .roundToInt()

/** Kit paint sized from [role] for custom canvas views (e.g. letter rail). */
internal fun android.view.View.uiApplyPaintRole(
    paint: android.graphics.Paint,
    role: UiTypeRole,
    color: Int = UiTheme.current.onSurface,
    maxHeightPx: Float = Float.MAX_VALUE,
) {
    val basePx = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP,
        role.sizeSp,
        resources.displayMetrics,
    )
    paint.textSize = minOf(basePx, maxHeightPx).coerceAtLeast(1f)
    paint.color = color
    paint.typeface = boldTextFace(role)
}

/** PL-10.2: Android's "bold text" reaches TextViews by itself, drawn words only if asked. */
private fun android.view.View.boldTextFace(role: UiTypeRole): Typeface? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val adjustment = resources.configuration.fontWeightAdjustment
    if (adjustment == 0 || adjustment == Configuration.FONT_WEIGHT_ADJUSTMENT_UNDEFINED) return null
    val weight = (role.weight + adjustment).coerceIn(1, MAX_FONT_WEIGHT)
    return Typeface.create(Typeface.DEFAULT, weight, false)
}
