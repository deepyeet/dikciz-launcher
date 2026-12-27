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
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType

/**
 * Paints Dikciz surfaces from the one palette in
 * [DikcizDialogPalette]. Buttons are styled by semantic
 * [DikcizButtonRole]; tree styling preserves deliberate caller
 * colours (muted/destructive/error/accent) instead of flattening
 * every label to plain foreground.
 */
internal object DikcizUiStyle {
    val BACKGROUND: Int get() = DikcizDialogPalette.BACKGROUND
    val SURFACE: Int get() = DikcizDialogPalette.SURFACE
    val FOREGROUND: Int get() = DikcizDialogPalette.FOREGROUND
    val MUTED: Int get() = DikcizDialogPalette.MUTED
    val ACCENT: Int get() = DikcizDialogPalette.ACCENT
    val ERROR: Int get() = DikcizDialogPalette.ERROR
    val DESTRUCTIVE: Int get() = DikcizDialogPalette.DESTRUCTIVE
    private val EDGE: Int
        get() = org.fossify.home.dikciz.ui.UiTheme.current.outline
    private val RIPPLE: Int
        get() = org.fossify.home.dikciz.ui.uiRippleColor(ACCENT)
    private val DESTRUCTIVE_RIPPLE: Int
        get() = org.fossify.home.dikciz.ui.uiRippleColor(DESTRUCTIVE)
    private val PRIMARY_RIPPLE: Int
        get() = org.fossify.home.dikciz.ui.uiRippleColor(
            org.fossify.home.dikciz.ui.UiTheme.current.onAccent,
        )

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
            cornerRadius = dp(28).toFloat()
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
        view.applyUiType(UiTypeRole.Button)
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
     * Styles an armed page button (e.g. [policyDialogButton]) with
     * the kit pill look matching [UiButton] and marks it so
     * [styleTree] leaves its fill and centre alignment intact.
     */
    fun pageButton(view: Button, role: DikcizButtonRole) {
        val palette = org.fossify.home.dikciz.ui.UiTheme.current
        button(view, role, alignStart = false)
        val density = view.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).roundToInt()
        val fill = when (role) {
            DikcizButtonRole.Primary -> palette.accent
            DikcizButtonRole.Neutral -> palette.surfaceStrong
            DikcizButtonRole.Destructive -> Color.TRANSPARENT
        }
        val roundedSurface = GradientDrawable().apply {
            cornerRadius = dp(UiSize.CORNER_DIALOG_DP).toFloat()
            setColor(fill)
            if (role == DikcizButtonRole.Destructive) {
                setStroke(dp(1).coerceAtLeast(1), palette.error)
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
        view.background = RippleDrawable(
            ColorStateList.valueOf(rippleColor),
            roundedSurface,
            rippleMask,
        )
        view.setPadding(
            dp(UiSize.spacingDp[4]),
            dp(UiSize.spacingDp[2]),
            dp(UiSize.spacingDp[4]),
            dp(UiSize.spacingDp[2]),
        )
        view.setTag(org.fossify.home.R.id.dikciz_preserve_background, true)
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
        val metrics = root.resources.displayMetrics
        val density = metrics.density
        dialog.window?.setBackgroundDrawable(GradientDrawable().apply {
            cornerRadius = 28 * density
            setColor(BACKGROUND)
        })
        // PL-10.5: honor §1.4 560dp dialog width cap on 600dp+ windows.
        val maxDialogWidth = UiSize.dp(UiSize.DIALOG_MAX_WIDTH_DP, density)
        val availableWidth = metrics.widthPixels - 2 * UiSize.dp(UiSize.SCREEN_MARGIN_DP, density)
        if (availableWidth > maxDialogWidth) {
            dialog.window?.setLayout(maxDialogWidth, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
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

    /** Kit look for the plain form controls of a settings page. */
    fun tree(view: View) = styleTree(view)

    private fun styleTree(view: View) {
        // Kit rows and buttons already draw their own roles.
        if (view is org.fossify.home.dikciz.ui.UiRow ||
            view is org.fossify.home.dikciz.ui.UiButton
        ) {
            return
        }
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
                view.applyUiType(UiTypeRole.Row, color = FOREGROUND)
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
