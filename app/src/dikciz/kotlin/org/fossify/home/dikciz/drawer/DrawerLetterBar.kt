package org.fossify.home.dikciz.drawer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.widget.AppCompatTextView
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiHaptic
import org.fossify.home.dikciz.ui.UiHaptics
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.uiApplyPaintRole
import org.fossify.home.dikciz.ui.uiDp
import org.fossify.home.dikciz.ui.uiSurfaceDrawable

/**
 * PL-4.2 fast-scrubbing alphabet rail: 48dp touch width along the end edge,
 * compact drawn letters, and a floating letter bubble while scrubbing.
 * Single View (passes UiAudit 48dp touch-target rule without 26 tiny children).
 */
internal class DrawerLetterBar(context: Context) : View(context) {
    var onLetterSelected: ((letter: String, centerY: Float) -> Unit)? = null
    var onScrubFinished: (() -> Unit)? = null

    private var letters: List<String> = emptyList()
    private var activeIndex: Int = -1
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }

    init {
        isClickable = true
        isFocusable = true
        contentDescription = context.getString(R.string.dikciz_drawer_letter_bar)
        applyPalette()
    }

    fun setLetters(newLetters: List<String>) {
        if (letters == newLetters) return
        letters = newLetters
        activeIndex = -1
        visibility = if (newLetters.size >= 2) VISIBLE else GONE
        invalidate()
    }

    fun applyPalette() {
        val palette = UiTheme.current
        uiApplyPaintRole(textPaint, UiTypeRole.Reason, palette.onSurfaceMuted)
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredWidth = uiDp(UiSize.TOUCH_TARGET_DP)
        setMeasuredDimension(
            resolveSize(desiredWidth, widthMeasureSpec),
            getDefaultSize(suggestedMinimumHeight, heightMeasureSpec),
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (letters.isEmpty()) return
        val minDrawHeightPx = uiDp(MIN_DRAW_HEIGHT_DP)
        if (height < minDrawHeightPx) return
        val palette = UiTheme.current
        val topPad = uiDp(VERTICAL_PADDING_DP).toFloat()
        val bottomPad = uiDp(VERTICAL_PADDING_DP).toFloat()
        val usableHeight = (height - topPad - bottomPad).coerceAtLeast(1f)
        val slotHeight = usableHeight / letters.size
        val minSlotPx = uiDp(MIN_LETTER_SLOT_DP).toFloat()
        val stride = if (slotHeight < minSlotPx) {
            kotlin.math.ceil(minSlotPx / slotHeight).toInt().coerceAtLeast(1)
        } else {
            1
        }
        // Fit font size gently if many letters appear on a short screen.
        uiApplyPaintRole(
            textPaint,
            UiTypeRole.Reason,
            palette.onSurfaceMuted,
            maxHeightPx = ((slotHeight * stride) * 0.78f).coerceAtLeast(1f),
        )
        val metrics = textPaint.fontMetrics
        val textCenterOffset = -(metrics.ascent + metrics.descent) / 2f
        // Draw near the end edge inside the 48dp touch strip so the grid stays uncluttered.
        val centerX = width - uiDp(VISUAL_CENTER_INSET_DP).toFloat()
        letters.forEachIndexed { index, letter ->
            val drawThis = stride == 1 ||
                index == 0 ||
                index == letters.lastIndex ||
                index == activeIndex ||
                // N3: a stride letter too near the last is left out.
                (index % stride == 0 && letters.lastIndex - index >= stride)
            if (!drawThis) return@forEachIndexed
            val centerY = topPad + slotHeight * (index + 0.5f)
            textPaint.color = if (index == activeIndex) {
                palette.accent
            } else {
                palette.onSurfaceMuted
            }
            textPaint.isFakeBoldText = index == activeIndex
            canvas.drawText(letter, centerX, centerY + textCenterOffset, textPaint)
        }
    }

    override fun performClick(): Boolean {
        return super.performClick()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (letters.isEmpty()) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                selectAt(event.y)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                selectAt(event.y)
                return true
            }
            MotionEvent.ACTION_UP -> {
                performClick()
                clearScrub()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                clearScrub()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun selectAt(y: Float) {
        val topPad = uiDp(VERTICAL_PADDING_DP).toFloat()
        val bottomPad = uiDp(VERTICAL_PADDING_DP).toFloat()
        val usableHeight = (height - topPad - bottomPad).coerceAtLeast(1f)
        val fraction = ((y - topPad) / usableHeight).coerceIn(0f, 0.9999f)
        val index = (fraction * letters.size).toInt().coerceIn(0, letters.lastIndex)
        val centerY = topPad + (usableHeight / letters.size) * (index + 0.5f)
        if (index != activeIndex) {
            activeIndex = index
            UiHaptics.perform(this, UiHaptic.Step)
            invalidate()
        }
        onLetterSelected?.invoke(letters[index], centerY)
    }

    private fun clearScrub() {
        if (activeIndex != -1) {
            activeIndex = -1
            invalidate()
        }
        onScrubFinished?.invoke()
    }

    private companion object {
        const val VERTICAL_PADDING_DP = 8
        const val VISUAL_CENTER_INSET_DP = 14
        const val MIN_DRAW_HEIGHT_DP = 96
        const val MIN_LETTER_SLOT_DP = 12
    }
}

/** Floating letter bubble shown while scrubbing [DrawerLetterBar]. */
internal class DrawerLetterBubble(context: Context) : AppCompatTextView(context) {
    init {
        gravity = Gravity.CENTER
        visibility = GONE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        applyPalette()
    }

    fun applyPalette() {
        val palette = UiTheme.current
        applyUiType(UiTypeRole.Title, color = palette.onAccentContainer)
        background = uiSurfaceDrawable(
            fill = palette.accentContainer,
            cornerDp = UiSize.CORNER_DIALOG_DP,
        )
        elevation = uiDp(UiSize.ELEVATION_MENU_DP).toFloat()
    }

    fun showLetter(letter: String, centerY: Float, containerHeight: Int) {
        text = letter
        visibility = VISIBLE
        val size = uiDp(BUBBLE_SIZE_DP)
        val lp = layoutParams as? FrameLayout.LayoutParams
        if (lp != null) {
            val maxTop = (containerHeight - size).coerceAtLeast(0)
            lp.topMargin = (centerY - size / 2f).toInt().coerceIn(0, maxTop)
            layoutParams = lp
        }
    }

    fun hideBubble() {
        visibility = GONE
    }

    companion object {
        const val BUBBLE_SIZE_DP = 56
    }
}
