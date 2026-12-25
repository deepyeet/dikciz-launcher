package org.fossify.home.dikciz.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

/**
 * The five fixed right ends of a row (plan 1.7): arrow opens
 * a screen in Frecency, switch toggles, value opens a
 * choice, outside arrow leaves Frecency, nothing acts at
 * once.
 */
internal enum class UiRowTrailing {
    Arrow,
    Switch,
    Value,
    OutsideArrow,
    Nothing,
}

/**
 * The kit row, replacing 8+ row types. Text wraps, nothing
 * is cut; height follows the text with a 48dp floor. The
 * whole row is one TalkBack stop with a composed
 * description (P-6).
 */
internal class UiRow(context: Context) : LinearLayout(context) {
    private val titleView = TextView(context)
    private val subtitleView = TextView(context)
    private val valueView = TextView(context)
    private val switchView = Switch(context)

    var trailing: UiRowTrailing = UiRowTrailing.Nothing
        private set
    var switchChecked: Boolean
        get() = switchView.isChecked
        set(value) {
            switchView.isChecked = value
        }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = uiDp(UiSize.TOUCH_TARGET_DP)
        val horizontal = uiDp(UiSize.SCREEN_MARGIN_DP)
        val vertical = uiDp(UiSize.spacingDp[2])
        setPadding(horizontal, vertical, horizontal, vertical)
        isClickable = true
        isFocusable = true
    }

    fun configure(
        title: CharSequence,
        subtitle: CharSequence? = null,
        icon: UiIcon? = null,
        trailing: UiRowTrailing = UiRowTrailing.Nothing,
        value: CharSequence? = null,
        switchChecked: Boolean = false,
        destructive: Boolean = false,
        onClick: (() -> Unit)? = null,
        onSwitchChanged: ((Boolean) -> Unit)? = null,
    ): UiRow {
        removeAllViews()
        this.trailing = trailing
        val palette = UiTheme.current
        background = uiSurfaceDrawable(
            fill = Color.TRANSPARENT,
            cornerDp = UiSize.CORNER_CARD_DP,
            ripple = uiRippleColor(palette.accent),
        )
        if (icon != null) {
            val iconView = icon.imageView(
                context,
                tint = if (destructive) {
                    palette.error
                } else {
                    palette.onSurface
                },
            )
            iconView.layoutParams = LayoutParams(
                uiDp(UiSize.LINE_ICON_DP),
                uiDp(UiSize.LINE_ICON_DP),
            ).apply { marginEnd = uiDp(UiSize.spacingDp[3]) }
            addView(iconView)
        }
        val texts = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }
        titleView.apply {
            text = title
            applyUiType(
                UiTypeRole.Row,
                color = if (destructive) {
                    palette.error
                } else {
                    palette.onSurface
                },
            )
            // Wraps, never cut.
            maxLines = Int.MAX_VALUE
            ellipsize = null
        }
        texts.addView(titleView)
        if (subtitle != null) {
            subtitleView.apply {
                text = subtitle
                applyUiType(
                    UiTypeRole.Body,
                    color = palette.onSurfaceMuted,
                )
                maxLines = Int.MAX_VALUE
                ellipsize = null
            }
            texts.addView(subtitleView)
        }
        addView(texts)
        when (trailing) {
            UiRowTrailing.Arrow -> addView(
                UiIcon.ChevronRight.imageView(
                    context,
                    tint = palette.onSurfaceMuted,
                ),
            )
            UiRowTrailing.OutsideArrow -> addView(
                UiIcon.OpenInNew.imageView(
                    context,
                    tint = palette.onSurfaceMuted,
                ),
            )
            UiRowTrailing.Value -> {
                valueView.apply {
                    text = value
                    applyUiType(
                        UiTypeRole.Body,
                        color = palette.onSurfaceMuted,
                    )
                    maxLines = Int.MAX_VALUE
                    ellipsize = null
                }
                addView(valueView)
                addView(
                    UiIcon.ChevronRight.imageView(
                        context,
                        tint = palette.onSurfaceMuted,
                    ),
                )
            }
            UiRowTrailing.Switch -> {
                switchView.apply {
                    isChecked = switchChecked
                    // The row owns the click and the TalkBack
                    // stop; the switch is the drawing.
                    isClickable = false
                    isFocusable = false
                    importantForAccessibility =
                        IMPORTANT_FOR_ACCESSIBILITY_NO
                    thumbTintList = ColorStateList(
                        arrayOf(
                            intArrayOf(android.R.attr.state_checked),
                            intArrayOf(),
                        ),
                        intArrayOf(palette.onAccent, palette.outline),
                    )
                    trackTintList = ColorStateList(
                        arrayOf(
                            intArrayOf(android.R.attr.state_checked),
                            intArrayOf(),
                        ),
                        intArrayOf(
                            palette.accent,
                            palette.surfaceStrong,
                        ),
                    )
                    ensureTouchTarget()
                }
                addView(switchView)
            }
            UiRowTrailing.Nothing -> Unit
        }
        contentDescription = listOfNotNull(
            title,
            subtitle,
            value,
            if (trailing == UiRowTrailing.Switch) {
                if (switchChecked) "on" else "off"
            } else {
                null
            },
        ).joinToString(", ")
        setOnClickListener {
            if (trailing == UiRowTrailing.Switch) {
                val next = !switchView.isChecked
                switchView.isChecked = next
                UiHaptics.perform(
                    this,
                    if (next) UiHaptic.SwitchOn else UiHaptic.SwitchOff,
                )
                onSwitchChanged?.invoke(next)
            }
            onClick?.invoke()
        }
        return this
    }
}
