package org.fossify.home.dikciz.ui

import android.graphics.Typeface
import android.util.TypedValue
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * PL-1.2 type roles (plan 1.3). All sizes are sp and follow
 * the system font size without a cap; heights follow the
 * text, never the other way round. Settings and menus use
 * the system font; a theme font applies to app names and
 * widget text only, and a missing bold cut is drawn
 * artificially (fake bold).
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
    val base = typeface ?: Typeface.DEFAULT
    this.typeface = if (role.weight >= 600) {
        Typeface.create(base, Typeface.BOLD)
    } else {
        base
    }
    paint.isFakeBoldText = role.weight >= 500 &&
        this.typeface?.isBold != true
    includeFontPadding = false
}

/** Reserved height in px for [lines] of [role] at [fontScale]. */
internal fun uiTypeReservePx(
    role: UiTypeRole,
    lines: Int,
    density: Float,
    fontScale: Float,
): Int = (role.lineHeightSp * lines * density * fontScale)
    .roundToInt()
