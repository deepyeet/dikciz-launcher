package org.fossify.home.dikciz.ui

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.View

/** Rounded surface drawable from role colours (kit only). */
internal fun View.uiSurfaceDrawable(
    fill: Int,
    cornerDp: Int = UiSize.CORNER_CARD_DP,
    stroke: Int? = null,
    ripple: Int? = null,
): android.graphics.drawable.Drawable {
    val shape = GradientDrawable().apply {
        cornerRadius = uiDp(cornerDp).toFloat()
        setColor(fill)
        if (stroke != null) {
            setStroke(uiDp(1).coerceAtLeast(1), stroke)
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
