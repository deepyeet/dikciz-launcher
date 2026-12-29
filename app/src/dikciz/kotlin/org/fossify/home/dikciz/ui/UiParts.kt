package org.fossify.home.dikciz.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.AppCompatTextView
import org.fossify.home.R

/**
 * PL-1.5 remaining parts: chip, section, badge, state,
 * choice, field. Each has a picture per state in the kit
 * sheet (43-kit-parts).
 */

/** Selected chip uses accentContainer; quiet otherwise. */
internal class UiChip(context: Context) : AppCompatTextView(context) {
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
        // Drawn 32dp high inside the 48dp touch target.
        val inset = uiDp(UiSize.spacingDp[1])
        background = InsetDrawable(
            uiSurfaceDrawable(
                fill = if (selected) {
                    palette.accentContainer
                } else {
                    palette.surface
                },
                cornerDp = UiSize.CORNER_SMALL_DP,
                stroke = if (selected) null else palette.outline,
                ripple = uiRippleColor(palette.accent),
            ),
            0,
            inset,
            0,
            inset,
        )
        // After the background: an InsetDrawable sets padding.
        val padding = uiDp(UiSize.spacingDp[3])
        setPadding(padding, padding, padding, padding)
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
internal class UiBadge(context: Context) : AppCompatTextView(context) {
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

    var sentenceText: CharSequence? = null
        private set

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
        onWallpaper: Boolean = false,
    ): UiState {
        removeAllViews()
        sentenceText = sentence
        val palette = UiTheme.current
        // A1: with no card behind it, the wallpaper pair.
        val ink =
            if (onWallpaper) palette.onWallpaper else palette.onSurfaceMuted
        if (icon != null) {
            addView(
                icon.imageView(
                    context,
                    tint = ink,
                    sizeDp = UiSize.ICON_SMALL_DP,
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
            applyUiType(UiTypeRole.Body, color = ink)
            uiWallpaperShadow(onWallpaper)
            maxLines = Int.MAX_VALUE
            ellipsize = null
            layoutParams = LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT,
            ).apply {
                if (icon != null) {
                    topMargin = uiDp(UiSize.spacingDp[2])
                }
            }
        })
        if (buttonLabel != null) {
            addView(
                UiButton.create(
                    context,
                    buttonLabel,
                    UiButtonKind.Filled,
                    onClick = onButton,
                ),
                LayoutParams(
                    LayoutParams.WRAP_CONTENT,
                    LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = uiDp(UiSize.spacingDp[3]) },
            )
        }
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
    private var options: List<CharSequence> = emptyList()
    private var multiple = false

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
        this.options = options
        this.multiple = multiple
        val palette = UiTheme.current
        options.forEachIndexed { index, option ->
            val isSelected = index in selected
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = uiDp(UiSize.TOUCH_TARGET_DP)
                val horizontal = uiDp(UiSize.SCREEN_MARGIN_DP)
                // A two-part option needs air between it and its neighbours.
                val vertical = if ('\n' in option) uiDp(UiSize.spacingDp[2]) else 0
                setPadding(horizontal, vertical, horizontal, vertical)
                isClickable = true
                isFocusable = true
                background = uiSurfaceDrawable(
                    fill = Color.TRANSPARENT,
                    cornerDp = UiSize.CORNER_CARD_DP,
                    ripple = uiRippleColor(palette.accent),
                )
                contentDescription = describe(option, isSelected)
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
            addView(row)
        }
        return this
    }

    /** Moves the marks without rebuilding the rows, so focus and scrolling stay put. */
    fun select(selected: Set<Int>) {
        options.forEachIndexed { index, option ->
            val row = getChildAt(index) as ViewGroup
            val isSelected = index in selected
            (row.getChildAt(0) as UiMark).configure(isSelected, multiple)
            row.contentDescription = describe(option, isSelected)
        }
    }

    private fun describe(option: CharSequence, selected: Boolean): CharSequence =
        if (selected) context.getString(R.string.dikciz_picker_option_selected, option) else option
}

/** Round (single) or square (multiple) choice mark. */
internal class UiMark(context: Context) : View(context) {
    private var selected: Boolean = false
    private var square: Boolean = false
    private var palette: UiPalette = UiTheme.current
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun configure(selected: Boolean, square: Boolean): UiMark {
        this.selected = selected
        this.square = square
        palette = UiTheme.current
        val size = uiDp(UiSize.spacingDp[4])
        layoutParams = LinearLayout.LayoutParams(size, size)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        invalidate()
        return this
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (square && selected) drawCheckedBox(canvas)
        else drawRing(canvas)
    }

    /** 2dp ring or frame; a selected radio adds its dot. */
    private fun drawRing(canvas: Canvas) {
        val stroke = uiDp(RING_DP).toFloat()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke
        paint.color = if (selected) palette.accent else palette.outline
        val half = stroke / 2f
        if (square) {
            val corner = uiDp(UiSize.CORNER_SMALL_DP) - half
            canvas.drawRoundRect(
                half,
                half,
                width - half,
                height - half,
                corner,
                corner,
                paint,
            )
            return
        }
        canvas.drawCircle(width / 2f, height / 2f, width / 2f - half, paint)
        if (!selected) return
        paint.style = Paint.Style.FILL
        canvas.drawCircle(width / 2f, height / 2f, uiDp(DOT_DP) / 2f, paint)
    }

    private fun drawCheckedBox(canvas: Canvas) {
        paint.style = Paint.Style.FILL
        paint.color = palette.accent
        val corner = uiDp(UiSize.CORNER_SMALL_DP).toFloat()
        canvas.drawRoundRect(
            0f,
            0f,
            width.toFloat(),
            height.toFloat(),
            corner,
            corner,
            paint,
        )
        val check = AppCompatResources.getDrawable(context, UiIcon.Check.drawableRes)
            ?.mutate() ?: return
        val size = uiDp(CHECK_DP)
        val left = (width - size) / 2
        val top = (height - size) / 2
        check.setTint(palette.onAccent)
        check.setBounds(left, top, left + size, top + size)
        check.draw(canvas)
    }

    private companion object {
        const val RING_DP = 2
        const val DOT_DP = 12
        const val CHECK_DP = 16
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
    private var palette: UiPalette = UiTheme.current
    private var hasError = false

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
        palette = UiTheme.current
        hasError = error != null
        labelView.apply {
            text = label
            applyUiType(
                UiTypeRole.Body,
                color = palette.onSurfaceMuted,
            )
            maxLines = Int.MAX_VALUE
            ellipsize = null
            layoutParams = LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = uiDp(UiSize.spacingDp[0]) }
        }
        addView(labelView)
        input.apply {
            setText(value)
            this.hint = hint
            // Order matters: setSingleLine replaces the
            // transformation method, so it must run before
            // inputType or a password shows in clear text.
            isSingleLine = singleLine
            this.inputType = inputType
            contentDescription = label
            applyUiType(UiTypeRole.Row, color = palette.onSurface)
            setHintTextColor(palette.onSurfaceMuted)
            background = strokeBackground()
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
            layoutParams = LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = uiDp(UiSize.spacingDp[0]) }
        }
        addView(errorView)
        return this
    }

    fun setError(error: CharSequence?) {
        errorView.text = error
        errorView.visibility = if (error == null) GONE else VISIBLE
        hasError = error != null
        restroke()
        if (error != null) {
            announceForAccessibility(error)
        }
    }

    private fun restroke() {
        val left = input.paddingLeft
        val top = input.paddingTop
        val right = input.paddingRight
        val bottom = input.paddingBottom
        input.background = strokeBackground()
        input.setPadding(left, top, right, bottom)
    }

    /** Error 2dp wins; else focused 2dp accent, else 1dp. */
    private fun strokeBackground(): Drawable {
        fun box(stroke: Int, strokeDp: Int): Drawable = uiSurfaceDrawable(
            fill = palette.surface,
            cornerDp = UiSize.CORNER_CARD_DP,
            stroke = stroke,
            strokeDp = strokeDp,
        )
        if (hasError) return box(palette.error, EMPHASIS_STROKE_DP)
        return StateListDrawable().apply {
            addState(
                intArrayOf(android.R.attr.state_focused),
                box(palette.accent, EMPHASIS_STROKE_DP),
            )
            addState(intArrayOf(), box(palette.outline, 1))
        }
    }

    private companion object {
        const val EMPHASIS_STROKE_DP = 2
    }
}

/**
 * Kit number stepper (plan 7.3): label + unit + limits + +/−,
 * never a bare number field. Supports an optional live helper note
 * (e.g. "<n> fit on this screen" for dockCount).
 */
internal class UiNumberStepper(context: Context) : LinearLayout(context) {
    private val labelView = TextView(context)
    private val limitsView = TextView(context)
    private val noteView = TextView(context)
    private val valueView = TextView(context)
    internal val minusButton = android.widget.FrameLayout(context)
    internal val plusButton = android.widget.FrameLayout(context)
    private var currentValue: Int = 0
    private var minValue: Int = 0
    private var maxValue: Int = 100
    private var stepSize: Int = 1
    private var unitLabel: String = ""
    private var labelText: CharSequence = ""
    private var noteProvider: ((Int) -> CharSequence?)? = null
    private var onChanged: ((Int) -> Unit)? = null

    val value: Int
        get() = currentValue

    init {
        orientation = VERTICAL
        val hPad = uiDp(UiSize.SCREEN_MARGIN_DP)
        val vPad = uiDp(UiSize.spacingDp[2])
        setPadding(hPad, vPad, hPad, vPad)
    }

    fun configure(
        label: CharSequence,
        value: Int,
        min: Int,
        max: Int,
        step: Int = 1,
        unit: String = "",
        limitsText: CharSequence? = null,
        noteProvider: ((Int) -> CharSequence?)? = null,
        onValueChanged: (Int) -> Unit = {},
    ): UiNumberStepper {
        removeAllViews()
        this.labelText = label
        this.minValue = min
        this.maxValue = max
        this.stepSize = step.coerceAtLeast(1)
        this.unitLabel = unit
        this.currentValue = value.coerceIn(min, max)
        this.noteProvider = noteProvider
        this.onChanged = onValueChanged

        val palette = UiTheme.current
        val headerRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val textCol = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }
        labelView.apply {
            text = label
            applyUiType(UiTypeRole.Row, color = palette.onSurface)
            maxLines = Int.MAX_VALUE
            ellipsize = null
        }
        textCol.addView(labelView)
        val resolvedLimits = limitsText ?: buildString {
            append(min)
            append("–")
            append(max)
            if (unit.isNotEmpty()) {
                append(' ')
                append(unit)
            }
        }
        limitsView.apply {
            text = resolvedLimits
            applyUiType(UiTypeRole.Body, color = palette.onSurfaceMuted)
            maxLines = Int.MAX_VALUE
            ellipsize = null
        }
        textCol.addView(limitsView)
        headerRow.addView(textCol)

        val touchPx = uiDp(UiSize.TOUCH_TARGET_DP)
        minusButton.apply {
            removeAllViews()
            isClickable = true
            isFocusable = true
            ensureTouchTarget()
            background = uiIconButtonDrawable()
            contentDescription = context.getString(R.string.dikciz_kit_decrease, label)
            addView(
                UiIcon.Remove.imageView(context, tint = palette.onSurface),
                android.widget.FrameLayout.LayoutParams(
                    uiDp(UiSize.LINE_ICON_DP),
                    uiDp(UiSize.LINE_ICON_DP),
                    Gravity.CENTER,
                ),
            )
            setOnClickListener { stepBy(-stepSize) }
        }
        plusButton.apply {
            removeAllViews()
            isClickable = true
            isFocusable = true
            ensureTouchTarget()
            background = uiIconButtonDrawable()
            contentDescription = context.getString(R.string.dikciz_kit_increase, label)
            addView(
                UiIcon.Add.imageView(context, tint = palette.onSurface),
                android.widget.FrameLayout.LayoutParams(
                    uiDp(UiSize.LINE_ICON_DP),
                    uiDp(UiSize.LINE_ICON_DP),
                    Gravity.CENTER,
                ),
            )
            setOnClickListener { stepBy(stepSize) }
        }
        valueView.apply {
            applyUiType(UiTypeRole.Row, color = palette.onSurface)
            gravity = Gravity.CENTER
            minWidth = uiDp(64)
            setPadding(uiDp(UiSize.spacingDp[1]), 0, uiDp(UiSize.spacingDp[1]), 0)
        }
        headerRow.addView(minusButton, LayoutParams(touchPx, touchPx))
        headerRow.addView(
            valueView,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT),
        )
        headerRow.addView(plusButton, LayoutParams(touchPx, touchPx))
        addView(
            headerRow,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT),
        )

        noteView.apply {
            applyUiType(UiTypeRole.Body, color = palette.accent)
            maxLines = Int.MAX_VALUE
            ellipsize = null
            layoutParams = LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = uiDp(UiSize.spacingDp[0]) }
        }
        addView(noteView)
        refreshState()
        return this
    }

    fun setValue(next: Int) {
        val clamped = next.coerceIn(minValue, maxValue)
        if (clamped == currentValue) return
        currentValue = clamped
        refreshState()
        onChanged?.invoke(currentValue)
    }

    private fun stepBy(delta: Int) {
        val next = (currentValue + delta).coerceIn(minValue, maxValue)
        if (next == currentValue) return
        currentValue = next
        UiHaptics.perform(this, UiHaptic.Step)
        refreshState()
        onChanged?.invoke(currentValue)
    }

    private fun refreshState() {
        val formatted = if (unitLabel.isNotEmpty()) {
            "$currentValue $unitLabel"
        } else {
            currentValue.toString()
        }
        valueView.text = formatted
        valueView.contentDescription = "$labelText: $formatted"
        val canDec = currentValue > minValue
        val canInc = currentValue < maxValue
        minusButton.isEnabled = canDec
        minusButton.alpha = if (canDec) 1f else DISABLED_ALPHA
        plusButton.isEnabled = canInc
        plusButton.alpha = if (canInc) 1f else DISABLED_ALPHA
        val note = noteProvider?.invoke(currentValue)
        if (note.isNullOrBlank()) {
            noteView.text = ""
            noteView.visibility = GONE
        } else {
            noteView.text = note
            noteView.contentDescription = note
            noteView.visibility = VISIBLE
        }
    }

    private companion object {
        const val DISABLED_ALPHA = 0.38f
    }
}
