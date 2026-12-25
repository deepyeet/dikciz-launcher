package org.fossify.home.dikciz.ui

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.view.View

/** Rounded surface drawable from role colours (kit only). */
internal fun View.uiSurfaceDrawable(
    fill: Int,
    cornerDp: Int = UiSize.CORNER_CARD_DP,
    stroke: Int? = null,
    ripple: Int? = null,
    strokeDp: Int = 1,
): android.graphics.drawable.Drawable {
    val shape = GradientDrawable().apply {
        cornerRadius = uiDp(cornerDp).toFloat()
        setColor(fill)
        if (stroke != null) {
            setStroke(uiDp(strokeDp).coerceAtLeast(1), stroke)
        }
    }
    if (ripple == null) return shape
    val mask = GradientDrawable().apply {
        cornerRadius = shape.cornerRadius
        setColor(Color.WHITE)
    }
    return RippleDrawable(ColorStateList.valueOf(ripple), shape, mask)
}

/** Ripple colour: accent at low alpha over the current role. */
internal fun uiRippleColor(base: Int): Int =
    (0x33 shl 24) or (base and 0x00FFFFFF)


/**
 * Role-coloured replacements for the old resource drawables
 * (panel/search/empty/control/route/row/icon-button). The
 * XML versions resolved @color/dikciz_* from values or
 * values-night, so an explicit appearance.mode opposite to
 * the system night setting drew light surfaces under dark
 * text (kit pictures 19/20/25). These read UiTheme.current,
 * the same palette as the text drawn on them.
 */
private fun View.roleShape(
    fill: Int,
    cornerDp: Int,
    stroke: Int? = null,
    strokeDp: Int = 1,
    dashed: Boolean = false,
    oval: Boolean = false,
): GradientDrawable = GradientDrawable().apply {
    shape = if (oval) {
        GradientDrawable.OVAL
    } else {
        GradientDrawable.RECTANGLE
    }
    cornerRadius = uiDp(cornerDp).toFloat()
    setColor(fill)
    if (stroke != null) {
        if (dashed) {
            setStroke(
                uiDp(strokeDp).coerceAtLeast(1),
                stroke,
                uiDp(6).toFloat(),
                uiDp(4).toFloat(),
            )
        } else {
            setStroke(uiDp(strokeDp).coerceAtLeast(1), stroke)
        }
    }
}

private fun pressedOverlay(palette: UiPalette): Int =
    (0x44 shl 24) or (palette.accent and 0x00FFFFFF)

internal fun View.uiPanelBackgroundDrawable(): Drawable {
    val palette = UiTheme.current
    val inset = uiDp(12)
    return InsetDrawable(
        roleShape(palette.surface, 20, palette.outline),
        inset,
        inset,
        inset,
        inset,
    )
}

internal fun View.uiSearchFieldDrawable(): Drawable {
    val palette = UiTheme.current
    return roleShape(palette.surface, 14, palette.outline)
}

internal fun View.uiEmptyStateDrawable(): Drawable {
    val palette = UiTheme.current
    return roleShape(
        palette.surface,
        16,
        palette.outline,
        dashed = true,
    )
}

internal fun View.uiControlPillDrawable(): Drawable {
    val palette = UiTheme.current
    return StateListDrawable().apply {
        addState(
            intArrayOf(android.R.attr.state_focused),
            roleShape(palette.surface, 20, palette.accent, 2),
        )
        addState(
            intArrayOf(),
            roleShape(palette.surface, 20, palette.outline),
        )
    }
}

internal fun View.uiPanelRouteDrawable(): Drawable {
    val palette = UiTheme.current
    return StateListDrawable().apply {
        addState(
            intArrayOf(android.R.attr.state_pressed),
            roleShape(pressedOverlay(palette), 14, palette.accent),
        )
        addState(
            intArrayOf(android.R.attr.state_focused),
            roleShape(palette.surface, 14, palette.accent, 2),
        )
        addState(
            intArrayOf(),
            roleShape(palette.surface, 14, palette.outline),
        )
    }
}

internal fun View.uiRowFeedbackDrawable(): Drawable {
    val palette = UiTheme.current
    return StateListDrawable().apply {
        addState(
            intArrayOf(android.R.attr.state_pressed),
            roleShape(pressedOverlay(palette), 14),
        )
        addState(
            intArrayOf(android.R.attr.state_focused),
            roleShape(Color.TRANSPARENT, 14, palette.accent, 2),
        )
        addState(intArrayOf(), roleShape(Color.TRANSPARENT, 14))
    }
}

internal fun View.uiIconButtonDrawable(): Drawable {
    val palette = UiTheme.current
    return StateListDrawable().apply {
        addState(
            intArrayOf(android.R.attr.state_pressed),
            roleShape(pressedOverlay(palette), 0, oval = true),
        )
        addState(
            intArrayOf(android.R.attr.state_focused),
            roleShape(
                Color.TRANSPARENT,
                0,
                palette.accent,
                2,
                oval = true,
            ),
        )
        addState(
            intArrayOf(),
            roleShape(Color.TRANSPARENT, 0, oval = true),
        )
    }
}
