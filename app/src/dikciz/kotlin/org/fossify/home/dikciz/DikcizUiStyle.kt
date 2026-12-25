package org.fossify.home.dikciz

import kotlin.math.roundToInt
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.TextView

/**
 * Paints Dikciz surfaces from the one palette in
 * [DikcizDialogPalette]. Buttons are styled by semantic
 * [DikcizButtonRole]; tree styling preserves deliberate caller
 * colours (muted/destructive/error/accent) instead of flattening
 * every label to plain foreground.
 */
internal object DikcizUiStyle {
    const val BACKGROUND = DikcizDialogPalette.BACKGROUND
    const val SURFACE = DikcizDialogPalette.SURFACE
    const val FOREGROUND = DikcizDialogPalette.FOREGROUND
    const val MUTED = DikcizDialogPalette.MUTED
    const val ACCENT = DikcizDialogPalette.ACCENT
    const val ERROR = DikcizDialogPalette.ERROR
    const val DESTRUCTIVE = DikcizDialogPalette.DESTRUCTIVE
    private const val EDGE = 0xFF3C4336.toInt()
    private const val RIPPLE = 0x44F6C85F
    private const val DESTRUCTIVE_RIPPLE = 0x44FF8A80
    private const val PRIMARY_RIPPLE = 0x33000000

    fun button(view: Button, primary: Boolean = false) {
        button(
            view,
            if (primary) DikcizButtonRole.Primary else DikcizButtonRole.Neutral,
        )
    }

    /**
     * Styles [view] for [role]. In-form buttons align their label
     * to the start (they read as list rows); dialog action-row
     * buttons pass [alignStart] = false and centre.
     */
    fun button(
        view: Button,
        role: DikcizButtonRole,
        alignStart: Boolean = role != DikcizButtonRole.Primary,
    ) {
        val density = view.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).roundToInt()
        view.backgroundTintList = null
        val roundedSurface = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(
                if (role == DikcizButtonRole.Primary) {
                    ACCENT
                } else {
                    Color.TRANSPARENT
                },
            )
            if (role == DikcizButtonRole.Destructive) {
                setStroke(dp(1).coerceAtLeast(1), DESTRUCTIVE)
            }
        }
        val rippleMask = GradientDrawable().apply {
            cornerRadius = roundedSurface.cornerRadius
            setColor(Color.WHITE)
        }
        val rippleColor = when (role) {
            DikcizButtonRole.Primary -> PRIMARY_RIPPLE
            DikcizButtonRole.Destructive -> DESTRUCTIVE_RIPPLE
            DikcizButtonRole.Neutral -> RIPPLE
        }
        view.background = RippleDrawable(ColorStateList.valueOf(rippleColor), roundedSurface, rippleMask)
        view.isAllCaps = false
        view.textSize = 16f
        view.gravity = if (alignStart) {
            Gravity.START or Gravity.CENTER_VERTICAL
        } else {
            Gravity.CENTER
        }
        view.minHeight = dp(48)
        view.minimumHeight = dp(48)
        view.minWidth = dp(48)
        view.minimumWidth = dp(48)
        view.setPadding(dp(12), dp(8), dp(12), dp(8))
        (view.layoutParams as? android.widget.LinearLayout.LayoutParams)?.let { layout ->
            layout.topMargin = maxOf(layout.topMargin, dp(3))
            layout.bottomMargin = maxOf(layout.bottomMargin, dp(3))
            if (layout.width in 1 until dp(48)) layout.width = dp(48)
            view.layoutParams = layout
        }
        view.setTextColor(
            ColorStateList(
                arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
                intArrayOf(MUTED, DikcizDialogPalette.textColor(role)),
            ),
        )
    }

    /**
     * Styles a shown dialog. The positive slot defaults to
     * [DikcizButtonRole.Primary]; destructive confirmations pass
     * [DikcizButtonRole.Destructive] so they are never
     * accent-filled. A role marked via [DikcizDialogs.markRole]
     * on an individual button wins over these slot defaults.
     */
    fun dialog(
        dialog: AlertDialog,
        positiveRole: DikcizButtonRole = DikcizButtonRole.Primary,
        neutralRole: DikcizButtonRole = DikcizButtonRole.Neutral,
    ) {
        val root = dialog.window?.decorView ?: return
        val density = root.resources.displayMetrics.density
        dialog.window?.setBackgroundDrawable(GradientDrawable().apply {
            cornerRadius = 24 * density
            setColor(BACKGROUND)
        })
        styleTree(root)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.let { positive ->
            button(
                positive,
                DikcizDialogs.roleOf(positive) ?: positiveRole,
                alignStart = false,
            )
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.let { neutral ->
            button(
                neutral,
                DikcizDialogs.roleOf(neutral) ?: neutralRole,
                alignStart = false,
            )
        }
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.let { negative ->
            button(
                negative,
                DikcizDialogs.roleOf(negative) ?: DikcizButtonRole.Neutral,
                alignStart = false,
            )
        }
    }

    private fun styleTree(view: View) {
        when (view) {
            is android.widget.Spinner -> {
                view.minimumHeight = (48 * view.resources.displayMetrics.density).roundToInt()
                view.minimumWidth = (48 * view.resources.displayMetrics.density).roundToInt()
            }
            is CompoundButton -> {
                val callerColor = view.currentTextColor
                view.buttonTintList = ColorStateList.valueOf(ACCENT)
                view.setTextColor(
                    if (DikcizDialogPalette.preservesCallerColor(callerColor)) {
                        callerColor
                    } else {
                        FOREGROUND
                    },
                )
                view.minHeight = (48 * view.resources.displayMetrics.density).roundToInt()
                view.isAllCaps = false
            }
            is Button -> {
                if (view.getTag(org.fossify.home.R.id.dikciz_preserve_background) == true) {
                    // Panel-route / nav-row buttons carry their own
                    // surface, chevron and label colours; tree
                    // styling only guarantees the touch target.
                    val minimum = (48 * view.resources.displayMetrics.density).roundToInt()
                    if (view.minHeight < minimum) view.minHeight = minimum
                    if (view.minimumHeight < minimum) {
                        view.minimumHeight = minimum
                    }
                } else {
                val callerColor = view.currentTextColor
                val markedRole = DikcizDialogs.roleOf(view)
                button(view, markedRole ?: DikcizButtonRole.Neutral)
                // An unmarked button whose caller painted it
                // destructive/muted keeps that label colour; only
                // the surface, ripple and metrics are unified.
                if (markedRole == null &&
                    DikcizDialogPalette.preservesCallerColor(callerColor)
                ) {
                    view.setTextColor(
                        ColorStateList(
                            arrayOf(
                                intArrayOf(-android.R.attr.state_enabled),
                                intArrayOf(),
                            ),
                            intArrayOf(MUTED, callerColor),
                        ),
                    )
                }
                }
            }
            is EditText -> {
                val padding = (12 * view.resources.displayMetrics.density).roundToInt()
                view.setTextColor(FOREGROUND); view.setHintTextColor(MUTED)
                view.textSize = 16f
                view.setPadding(padding, padding, padding, padding)
                view.backgroundTintList = null
                view.background = GradientDrawable().apply {
                    cornerRadius = padding.toFloat(); setColor(SURFACE)
                    setStroke((view.resources.displayMetrics.density).roundToInt().coerceAtLeast(1), EDGE)
                }
                view.minHeight = (48 * view.resources.displayMetrics.density).roundToInt()
            }
            is TextView -> {
                val callerColor = view.currentTextColor
                if (!DikcizDialogPalette.preservesCallerColor(callerColor)) {
                    view.setTextColor(FOREGROUND)
                }
            }
        }
        if (view is ViewGroup) for (index in 0 until view.childCount) styleTree(view.getChildAt(index))
    }
}
