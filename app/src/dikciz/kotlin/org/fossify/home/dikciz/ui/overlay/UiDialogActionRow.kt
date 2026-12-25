package org.fossify.home.dikciz.ui.overlay

import android.content.Context
import android.view.View
import android.view.ViewGroup
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.uiDp

/**
 * Dialog actions: one line at the end edge, 8dp apart. If
 * they do not fit in one line they stack at full width,
 * 8dp apart, verb first and Close/Cancel last. Child order
 * stays as given, so the safe action keeps initial focus;
 * TalkBack orders by position.
 */
internal class UiDialogActionRow(context: Context) : ViewGroup(context) {
    private val gap = uiDp(UiSize.spacingDp[1])
    private val dismissing = mutableSetOf<View>()
    private var stacked = false

    fun addAction(button: View, dismisses: Boolean) {
        if (dismisses) dismissing += button
        addView(button)
    }

    private fun shownActions(): List<View> = (0 until childCount)
        .map { getChildAt(it) }
        .filter { it.visibility != GONE }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val horizontalPadding = paddingLeft + paddingRight
        val available = if (
            MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED
        ) {
            Int.MAX_VALUE
        } else {
            (MeasureSpec.getSize(widthMeasureSpec) - horizontalPadding)
                .coerceAtLeast(0)
        }
        val actions = shownActions()
        val gaps = gap * (actions.size - 1).coerceAtLeast(0)
        val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        actions.forEach { it.measure(free, free) }
        val line = actions.sumOf { it.measuredWidth } + gaps
        stacked = line > available
        val height = if (stacked) {
            val full = MeasureSpec.makeMeasureSpec(
                available,
                MeasureSpec.EXACTLY,
            )
            actions.forEach { it.measure(full, free) }
            actions.sumOf { it.measuredHeight } + gaps
        } else {
            actions.maxOfOrNull { it.measuredHeight } ?: 0
        }
        val width = if (stacked) available else line
        setMeasuredDimension(
            resolveSize(width + horizontalPadding, widthMeasureSpec),
            resolveSize(
                height + paddingTop + paddingBottom,
                heightMeasureSpec,
            ),
        )
    }

    override fun onLayout(
        changed: Boolean,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
    ) {
        val actions = shownActions()
        if (stacked) {
            val (close, verbs) = actions.partition { it in dismissing }
            var y = paddingTop
            (verbs.asReversed() + close).forEach { button ->
                button.layout(
                    paddingLeft,
                    y,
                    paddingLeft + button.measuredWidth,
                    y + button.measuredHeight,
                )
                y += button.measuredHeight + gap
            }
            return
        }
        val rowHeight = bottom - top - paddingTop - paddingBottom
        val mirrored = layoutDirection == LAYOUT_DIRECTION_RTL
        val rowWidth = right - left
        var end = rowWidth - paddingRight
        actions.asReversed().forEach { button ->
            val start = end - button.measuredWidth
            val x = if (mirrored) rowWidth - end else start
            val y = paddingTop + (rowHeight - button.measuredHeight) / 2
            button.layout(
                x,
                y,
                x + button.measuredWidth,
                y + button.measuredHeight,
            )
            end = start - gap
        }
    }
}
