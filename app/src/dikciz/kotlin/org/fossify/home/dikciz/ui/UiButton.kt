package org.fossify.home.dikciz.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.view.Gravity
import android.widget.Button

/** Button kinds (plan 1.7): filled, quiet, text, delete. */
internal enum class UiButtonKind {
    Filled,
    Quiet,
    Text,
    Delete,
}

/**
 * The kit button, replacing 383 bare Button( constructions
 * as surfaces migrate. A dialog has at most one filled
 * button; its text is the verb ("Uninstall"), never
 * "Continue". Height follows the text with a 48dp floor.
 */
internal class UiButton(context: Context) : Button(context) {
    var kind: UiButtonKind = UiButtonKind.Quiet
        private set

    init {
        isAllCaps = false
        gravity = Gravity.CENTER
        ensureTouchTarget()
    }

    fun configure(
        label: CharSequence,
        kind: UiButtonKind = UiButtonKind.Quiet,
        enabled: Boolean = true,
        onClick: (() -> Unit)? = null,
    ): UiButton {
        text = label
        contentDescription = label
        this.kind = kind
        isEnabled = enabled
        val palette = UiTheme.current
        applyUiType(
            UiTypeRole.Button,
            color = when (kind) {
                UiButtonKind.Filled -> palette.onAccent
                UiButtonKind.Delete -> palette.error
                UiButtonKind.Quiet, UiButtonKind.Text ->
                    palette.onSurface
            },
        )
        background = when {
            !enabled && kind == UiButtonKind.Filled ->
                uiSurfaceDrawable(
                    fill = palette.surfaceStrong,
                    cornerDp = UiSize.CORNER_DIALOG_DP,
                )
            !enabled && kind == UiButtonKind.Delete ->
                uiSurfaceDrawable(
                    fill = Color.TRANSPARENT,
                    cornerDp = UiSize.CORNER_DIALOG_DP,
                    stroke = palette.outline,
                )
            kind == UiButtonKind.Filled -> uiSurfaceDrawable(
                fill = palette.accent,
                cornerDp = UiSize.CORNER_DIALOG_DP,
                ripple = uiRippleColor(palette.onAccent),
            )
            kind == UiButtonKind.Quiet -> uiSurfaceDrawable(
                fill = palette.surfaceStrong,
                cornerDp = UiSize.CORNER_DIALOG_DP,
                ripple = uiRippleColor(palette.accent),
            )
            kind == UiButtonKind.Delete -> uiSurfaceDrawable(
                fill = Color.TRANSPARENT,
                cornerDp = UiSize.CORNER_DIALOG_DP,
                stroke = palette.error,
                ripple = uiRippleColor(palette.error),
            )
            else -> uiSurfaceDrawable(
                fill = Color.TRANSPARENT,
                cornerDp = UiSize.CORNER_DIALOG_DP,
                ripple = uiRippleColor(palette.accent),
            )
        }
        setTextColor(
            ColorStateList(
                arrayOf(
                    intArrayOf(-android.R.attr.state_enabled),
                    intArrayOf(),
                ),
                intArrayOf(palette.onSurfaceMuted, currentTextColor),
            ),
        )
        val horizontal = uiDp(UiSize.spacingDp[4])
        val vertical = uiDp(UiSize.spacingDp[2])
        setPadding(horizontal, vertical, horizontal, vertical)
        minHeight = uiDp(UiSize.TOUCH_TARGET_DP)
        if (onClick != null) {
            setOnClickListener { onClick() }
        }
        return this
    }

    companion object {
        fun create(
            context: Context,
            label: CharSequence,
            kind: UiButtonKind = UiButtonKind.Quiet,
            enabled: Boolean = true,
            onClick: (() -> Unit)? = null,
        ): UiButton = UiButton(context).configure(
            label,
            kind,
            enabled,
            onClick,
        )
    }
}
