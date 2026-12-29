package org.fossify.home.dikciz.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.fossify.home.R

/** Where the introduction stands: one dot per step, the current one in accent. Spoken as "Step 2 of 4". */
internal class UiStepDots(context: Context) : View(context) {
    private var current = 0
    private var total = 0
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun configure(current: Int, total: Int, description: CharSequence): UiStepDots {
        this.current = current
        this.total = total
        contentDescription = description
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        minimumHeight = uiDp(UiSize.TOUCH_TARGET_DP)
        invalidate()
        return this
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = uiDp(DOT_DP).toFloat()
        val gap = uiDp(UiSize.spacingDp[1]).toFloat()
        var left = (width - (total * size + (total - 1) * gap)) / 2f
        val palette = UiTheme.current
        repeat(total) { index ->
            paint.color = if (index == current) palette.accent else palette.outline
            canvas.drawCircle(left + size / 2f, height / 2f, size / 2f, paint)
            left += size + gap
        }
    }

    private companion object {
        const val DOT_DP = 8
    }
}

/**
 * The Look step's three choices side by side: a small screen drawn in that mode's own colours (System shows half of
 * each) over its name. The chosen one has an accent frame and says so to TalkBack.
 */
internal class UiModeTiles(context: Context) : LinearLayout(context) {
    init {
        orientation = HORIZONTAL
    }

    fun configure(
        options: List<Pair<UiMode, CharSequence>>,
        selected: UiMode,
        onChosen: (UiMode) -> Unit,
    ): UiModeTiles {
        removeAllViews()
        val palette = UiTheme.current
        options.forEachIndexed { index, (mode, label) ->
            val isSelected = mode == selected
            val tile = LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                minimumHeight = uiDp(UiSize.TOUCH_TARGET_DP)
                val padding = uiDp(UiSize.spacingDp[1])
                setPadding(padding, padding, padding, padding)
                isClickable = true
                isFocusable = true
                background = uiSurfaceDrawable(
                    fill = Color.TRANSPARENT,
                    cornerDp = UiSize.CORNER_CARD_DP,
                    stroke = if (isSelected) palette.accent else palette.divider,
                    strokeDp = if (isSelected) 2 else 1,
                    ripple = uiRippleColor(palette.accent),
                )
                contentDescription = if (isSelected) {
                    context.getString(R.string.dikciz_picker_option_selected, label)
                } else {
                    label
                }
                setOnClickListener { onChosen(mode) }
            }
            tile.addView(
                Sample(context, mode),
                LayoutParams(LayoutParams.MATCH_PARENT, uiDp(SAMPLE_HEIGHT_DP)),
            )
            tile.addView(
                TextView(context).apply {
                    text = label
                    gravity = Gravity.CENTER
                    applyUiType(UiTypeRole.Row, color = palette.onSurface)
                    maxLines = Int.MAX_VALUE
                    ellipsize = null
                    importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                },
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = uiDp(UiSize.spacingDp[1]) },
            )
            addView(
                tile,
                LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
                    .apply { if (index > 0) marginStart = uiDp(UiSize.spacingDp[1]) },
            )
        }
        return this
    }

    private class Sample(context: Context, private val mode: UiMode) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val whole = RectF()

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            whole.set(0f, 0f, width.toFloat(), height.toFloat())
            drawScreen(canvas, whole, UiPalette.default(mode == UiMode.Dark))
            if (mode == UiMode.System) {
                canvas.save()
                canvas.clipRect(width / 2f, 0f, width.toFloat(), height.toFloat())
                drawScreen(canvas, whole, UiPalette.default(true))
                canvas.restore()
            }
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = uiDp(1).toFloat()
            paint.color = UiTheme.current.outline
            val corner = uiDp(UiSize.CORNER_SMALL_DP).toFloat()
            canvas.drawRoundRect(whole, corner, corner, paint)
        }

        private fun drawScreen(canvas: Canvas, whole: RectF, colors: UiPalette) {
            val corner = uiDp(UiSize.CORNER_SMALL_DP).toFloat()
            paint.style = Paint.Style.FILL
            paint.color = colors.background
            canvas.drawRoundRect(whole, corner, corner, paint)
            val inset = uiDp(UiSize.spacingDp[1]).toFloat()
            val line = uiDp(UiSize.spacingDp[1]).toFloat()
            val bars = listOf(colors.accent, colors.onSurface, colors.outline)
            bars.forEachIndexed { index, color ->
                paint.color = color
                val top = inset + index * line * 2f
                val right = whole.right - inset * (index + 1)
                canvas.drawRoundRect(inset, top, right, top + line, line / 2f, line / 2f, paint)
            }
        }
    }

    private companion object {
        const val SAMPLE_HEIGHT_DP = 64
    }
}
