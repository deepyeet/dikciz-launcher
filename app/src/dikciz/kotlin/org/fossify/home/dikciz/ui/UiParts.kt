package org.fossify.home.dikciz.ui

import android.content.Context
import android.graphics.Color
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/**
 * PL-1.5 remaining parts: chip, section, badge, state,
 * choice, field. Each has a picture per state in the kit
 * sheet (43-kit-parts).
 */

/** Selected chip uses accentContainer; quiet otherwise. */
internal class UiChip(context: Context) : TextView(context) {
    var selected: Boolean = false
        private set

    init {
        gravity = Gravity.CENTER
        ensureTouchTarget()
        isClickable = true
        isFocusable = true
    }

    fun configure(
        label: CharSequence,
        selected: Boolean = false,
        onClick: (() -> Unit)? = null,
    ): UiChip {
        text = label
        contentDescription = label
        this.selected = selected
        val palette = UiTheme.current
        applyUiType(
            UiTypeRole.Button,
            color = if (selected) {
                palette.onAccentContainer
            } else {
                palette.onSurface
            },
        )
        background = uiSurfaceDrawable(
            fill = if (selected) {
                palette.accentContainer
            } else {
                palette.surface
            },
            cornerDp = UiSize.CORNER_DIALOG_DP,
            stroke = if (selected) null else palette.outline,
            ripple = uiRippleColor(palette.accent),
        )
        val horizontal = uiDp(UiSize.spacingDp[3])
        val vertical = uiDp(UiSize.spacingDp[1])
        setPadding(horizontal, vertical, horizontal, vertical)
        minHeight = uiDp(UiSize.TOUCH_TARGET_DP)
        if (onClick != null) setOnClickListener { onClick() }
        return this
    }
}

/** Section heading: 14/20 weight 600 in accent (plan 1.3). */
internal fun uiSectionHeading(
    context: Context,
    title: CharSequence,
): TextView = TextView(context).apply {
    text = title
    applyUiType(UiTypeRole.Section, color = UiTheme.current.accent)
    val horizontal = uiDp(UiSize.SCREEN_MARGIN_DP)
    val top = uiDp(UiSize.spacingDp[4])
    val bottom = uiDp(UiSize.spacingDp[1])
    setPadding(horizontal, top, horizontal, bottom)
    maxLines = Int.MAX_VALUE
    ellipsize = null
}

/** Small count badge; a dot when count is null. */
internal class UiBadge(context: Context) : TextView(context) {
    init {
        gravity = Gravity.CENTER
    }

    fun configure(count: Int?): UiBadge {
        val palette = UiTheme.current
        text = count?.toString().orEmpty()
        contentDescription = count?.toString()
        applyUiType(UiTypeRole.Label, color = palette.onAccent)
        background = uiSurfaceDrawable(
            fill = palette.accent,
            cornerDp = UiSize.CORNER_DIALOG_DP,
        )
        val size = uiDp(if (count == null) 8 else 20)
        minWidth = size
        minHeight = size
        val horizontal = uiDp(UiSize.spacingDp[1])
        setPadding(horizontal, 0, horizontal, 0)
        return this
    }
}

/**
 * Empty / loading / error state: one icon, one sentence,
 * one button. The waiting circle appears after 300ms; its
 * space is reserved from the start, so nothing jumps.
 */
internal class UiState(context: Context) : LinearLayout(context) {
    private val spinner = ProgressBar(context)
    private val spinnerSlot = LinearLayout(context)

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        val padding = uiDp(UiSize.spacingDp[5])
        setPadding(padding, padding, padding, padding)
    }

    fun configure(
        icon: UiIcon?,
        sentence: CharSequence,
        buttonLabel: CharSequence? = null,
        loading: Boolean = false,
        onButton: (() -> Unit)? = null,
    ): UiState {
        removeAllViews()
        val palette = UiTheme.current
        if (icon != null) {
            addView(
                icon.imageView(
                    context,
                    tint = palette.onSurfaceMuted,
                    sizeDp = UiSize.ICON_LARGE_DP,
                ),
            )
        }
        // Reserved spinner space from the start of a loading
        // state, so the sentence does not jump when the
        // circle appears after 300ms. An empty/error state
        // has no spinner and no reserved gap.
        spinnerSlot.removeAllViews()
        if (loading) {
            spinnerSlot.gravity = Gravity.CENTER
            spinnerSlot.minimumHeight = uiDp(UiSize.TOUCH_TARGET_DP)
            spinner.visibility = INVISIBLE
            spinnerSlot.addView(spinner)
            addView(spinnerSlot)
            spinner.postDelayed(
                { spinner.visibility = VISIBLE },
                LOADING_DELAY_MS,
            )
        }
        addView(TextView(context).apply {
            text = sentence
            gravity = Gravity.CENTER
            applyUiType(UiTypeRole.Body, color = palette.onSurfaceMuted)
            maxLines = Int.MAX_VALUE
            ellipsize = null
        })
        if (buttonLabel != null) {
            addView(
                UiButton.create(
                    context,
                    buttonLabel,
                    UiButtonKind.Filled,
                    onClick = onButton,
                ),
            )
        }
        contentDescription = sentence
        return this
    }

    private companion object {
        const val LOADING_DELAY_MS = 300L
    }
}

/**
 * One choice = round mark, several = square mark. The
 * current one is always marked (plan 1.7). Replaces
 * spinners and check marks typed into text.
 */
internal class UiChoice(context: Context) : LinearLayout(context) {
    init {
        orientation = VERTICAL
    }

    fun configure(
        options: List<CharSequence>,
        selected: Set<Int>,
        multiple: Boolean,
        onChosen: (Int) -> Unit,
    ): UiChoice {
        removeAllViews()
        val palette = UiTheme.current
        options.forEachIndexed { index, option ->
            val isSelected = index in selected
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = uiDp(UiSize.TOUCH_TARGET_DP)
                val horizontal = uiDp(UiSize.SCREEN_MARGIN_DP)
                setPadding(horizontal, 0, horizontal, 0)
                isClickable = true
                isFocusable = true
                background = uiSurfaceDrawable(
                    fill = Color.TRANSPARENT,
                    cornerDp = UiSize.CORNER_CARD_DP,
                    ripple = uiRippleColor(palette.accent),
                )
                contentDescription = option.toString() +
                    if (isSelected) ", selected" else ""
                setOnClickListener { onChosen(index) }
            }
            row.addView(UiMark(context).configure(isSelected, multiple))
            row.addView(TextView(context).apply {
                text = option
                applyUiType(UiTypeRole.Row, color = palette.onSurface)
                maxLines = Int.MAX_VALUE
                ellipsize = null
                layoutParams = LayoutParams(
                    0,
                    LayoutParams.WRAP_CONTENT,
                    1f,
                ).apply { marginStart = uiDp(UiSize.spacingDp[3]) }
            })
            if (isSelected) {
                row.addView(
                    UiIcon.Check.imageView(
                        context,
                        tint = palette.accent,
                    ),
                )
            }
            addView(row)
        }
        return this
    }
}

/** Round (single) or square (multiple) choice mark. */
internal class UiMark(context: Context) : android.view.View(context) {
    private var selected: Boolean = false
    private var square: Boolean = false

    fun configure(selected: Boolean, square: Boolean): UiMark {
        this.selected = selected
        this.square = square
        val size = uiDp(UiSize.spacingDp[4])
        layoutParams = LinearLayout.LayoutParams(size, size)
        val palette = UiTheme.current
        background = uiSurfaceDrawable(
            fill = if (selected) palette.accent else Color.TRANSPARENT,
            cornerDp = if (square) {
                UiSize.CORNER_SMALL_DP
            } else {
                UiSize.CORNER_DIALOG_DP
            },
            stroke = if (selected) null else palette.outline,
        )
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        return this
    }
}

/**
 * Text field: the label stays visible above the text (a
 * hint is never the label), the error sits directly below.
 */
internal class UiField(context: Context) : LinearLayout(context) {
    val input: EditText = EditText(context)
    private val labelView = TextView(context)
    private val errorView = TextView(context)

    init {
        orientation = VERTICAL
    }

    fun configure(
        label: CharSequence,
        value: CharSequence = "",
        hint: CharSequence? = null,
        error: CharSequence? = null,
        inputType: Int = InputType.TYPE_CLASS_TEXT,
        singleLine: Boolean = true,
    ): UiField {
        removeAllViews()
        val palette = UiTheme.current
        labelView.apply {
            text = label
            applyUiType(
                UiTypeRole.Body,
                color = palette.onSurfaceMuted,
            )
            maxLines = Int.MAX_VALUE
            ellipsize = null
        }
        addView(labelView)
        input.apply {
            setText(value)
            this.hint = hint
            this.inputType = inputType
            isSingleLine = singleLine
            contentDescription = label
            applyUiType(UiTypeRole.Row, color = palette.onSurface)
            setHintTextColor(palette.onSurfaceMuted)
            background = uiSurfaceDrawable(
                fill = palette.surface,
                cornerDp = UiSize.CORNER_CARD_DP,
                stroke = if (error != null) {
                    palette.error
                } else {
                    palette.outline
                },
            )
            val padding = uiDp(UiSize.spacingDp[3])
            setPadding(padding, padding, padding, padding)
            minHeight = uiDp(UiSize.TOUCH_TARGET_DP)
        }
        addView(input)
        errorView.apply {
            text = error
            visibility = if (error == null) GONE else VISIBLE
            applyUiType(UiTypeRole.Body, color = palette.error)
            maxLines = Int.MAX_VALUE
            ellipsize = null
        }
        addView(errorView)
        return this
    }

    fun setError(error: CharSequence?) {
        errorView.text = error
        errorView.visibility = if (error == null) GONE else VISIBLE
        if (error != null) {
            announceForAccessibility(error)
        }
    }
}
