package org.fossify.home.dikciz.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import org.fossify.home.dikciz.DikcizGridRectangle
import org.fossify.home.dikciz.DikcizNativeGrid
import org.fossify.home.dikciz.HomeConfiguration
import org.fossify.home.dikciz.HomeWidget
import org.fossify.home.dikciz.selectedPage
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.uiDp

/**
 * PL-5.10 pure grid-change preview model: calculates kept cells,
 * moved count, and items dropping out (with their names) for live
 * preview before applying a grid change.
 */
internal object GridPreviewModel {
    data class DroppedItem(
        val pageId: String,
        val pageTitle: String,
        val widgetId: String,
        val widgetTitle: String,
        val originalCell: DikcizGridRectangle,
    )

    data class Preview(
        val previous: DikcizNativeGrid,
        val candidate: DikcizNativeGrid,
        val previewPageId: String,
        val previewPageTitle: String,
        val keptOnPage: List<Pair<HomeWidget, DikcizGridRectangle>>,
        val droppedOnPage: List<DroppedItem>,
        val allDropped: List<DroppedItem>,
        val movedCount: Int,
    )

    fun compute(
        configuration: HomeConfiguration,
        candidate: DikcizNativeGrid,
        reflowed: HomeConfiguration,
    ): Preview {
        val beforeById = configuration.pages.flatMap { page ->
            page.widgets.map { widget -> widget.id to (page to widget) }
        }.toMap()
        val afterById = reflowed.pages.flatMap { page ->
            page.widgets.map { widget -> widget.id to (page to widget) }
        }.toMap()

        var movedCount = 0
        afterById.forEach { (id, afterPair) ->
            val beforePair = beforeById[id]
            if (beforePair == null ||
                beforePair.first.id != afterPair.first.id ||
                beforePair.second.cell != afterPair.second.cell
            ) {
                movedCount += 1
            }
        }

        val allDropped = configuration.pages.flatMap { page ->
            page.widgets
                .filter { widget -> widget.id !in afterById }
                .map { widget ->
                    DroppedItem(
                        pageId = page.id,
                        pageTitle = page.title,
                        widgetId = widget.id,
                        widgetTitle = widget.title,
                        originalCell = widget.cell,
                    )
                }
        }

        val previewPage = configuration.selectedPage()
            ?: configuration.pages.first()
        val reflowedPage = reflowed.pages.firstOrNull { it.id == previewPage.id }
        val keptOnPage = reflowedPage?.widgets?.map { it to it.cell }.orEmpty()
        val droppedOnPage = allDropped.filter { it.pageId == previewPage.id }

        return Preview(
            previous = configuration.nativeGrid,
            candidate = candidate,
            previewPageId = previewPage.id,
            previewPageTitle = previewPage.title,
            keptOnPage = keptOnPage,
            droppedOnPage = droppedOnPage,
            allDropped = allDropped,
            movedCount = movedCount,
        )
    }
}

/**
 * PL-5.10 live small preview of a candidate Home grid.
 * Kept widgets draw in accent-container; items dropping out draw in
 * error red (and are named in the text row beneath).
 */
internal class GridPreviewView(
    context: Context,
) : View(context) {
    private var preview: GridPreviewModel.Preview? = null
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val keptFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keptStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val dropFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dropStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val rect = RectF()

    fun bind(model: GridPreviewModel.Preview?) {
        preview = model
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredHeight = uiDp(PREVIEW_HEIGHT_DP)
        val width = resolveSize(uiDp(PREVIEW_MIN_WIDTH_DP), widthMeasureSpec)
        val height = resolveSize(desiredHeight, heightMeasureSpec)
        setMeasuredDimension(width, height)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val model = preview ?: return
        val palette = UiTheme.current
        val corner = uiDp(UiSize.CORNER_CARD_DP).toFloat()
        val pad = uiDp(UiSize.spacingDp[2]).toFloat()
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        bgPaint.color = palette.surface
        canvas.drawRoundRect(rect, corner, corner, bgPaint)

        linePaint.color = palette.outline
        linePaint.strokeWidth = uiDp(1).toFloat()
        val inset = linePaint.strokeWidth / 2f
        rect.set(inset, inset, width - inset, height - inset)
        canvas.drawRoundRect(rect, corner, corner, linePaint)

        val grid = model.candidate
        val cols = grid.columns.coerceAtLeast(1)
        val rows = grid.rows.coerceAtLeast(1)
        val hasDroppedStrip = model.droppedOnPage.isNotEmpty()
        val stripReserve = if (hasDroppedStrip) uiDp(DROP_STRIP_HEIGHT_DP).toFloat() else 0f
        val areaW = (width - pad * 2f).coerceAtLeast(1f)
        val areaH = (height - pad * 2f - stripReserve).coerceAtLeast(1f)
        val cellW = areaW / cols
        val cellH = areaH / rows

        // Subtle grid lines.
        linePaint.color = palette.divider
        linePaint.strokeWidth = uiDp(1).toFloat()
        for (c in 1 until cols) {
            val x = pad + c * cellW
            canvas.drawLine(x, pad, x, pad + areaH, linePaint)
        }
        for (r in 1 until rows) {
            val y = pad + r * cellH
            canvas.drawLine(pad, y, pad + areaW, y, linePaint)
        }

        val cellGap = uiDp(2).toFloat()
        val cellRadius = uiDp(4).toFloat()

        // Kept items.
        keptFillPaint.color = palette.accentContainer
        keptStrokePaint.color = palette.accent
        keptStrokePaint.strokeWidth = uiDp(1).toFloat()
        model.keptOnPage.forEach { (_, cell) ->
            val left = pad + cell.column * cellW + cellGap
            val top = pad + cell.row * cellH + cellGap
            val right = pad + cell.endColumn * cellW - cellGap
            val bottom = pad + cell.endRow * cellH - cellGap
            if (right > left && bottom > top) {
                rect.set(left, top, right, bottom)
                canvas.drawRoundRect(rect, cellRadius, cellRadius, keptFillPaint)
                canvas.drawRoundRect(rect, cellRadius, cellRadius, keptStrokePaint)
            }
        }

        // Dropped items marked red in a dedicated overflow strip at bottom.
        if (hasDroppedStrip) {
            dropFillPaint.color = palette.errorContainer
            dropStrokePaint.color = palette.error
            dropStrokePaint.strokeWidth = uiDp(2).toFloat()
            val stripTop = pad + areaH + uiDp(4).toFloat()
            val stripBottom = height - pad
            val count = model.droppedOnPage.size.coerceAtMost(MAX_DROP_CHIPS)
            val chipGap = uiDp(4).toFloat()
            val chipW = ((areaW - chipGap * (count - 1)) / count).coerceAtLeast(uiDp(12).toFloat())
            for (i in 0 until count) {
                val left = pad + i * (chipW + chipGap)
                val right = (left + chipW).coerceAtMost(pad + areaW)
                rect.set(left, stripTop, right, stripBottom)
                canvas.drawRoundRect(rect, cellRadius, cellRadius, dropFillPaint)
                canvas.drawRoundRect(rect, cellRadius, cellRadius, dropStrokePaint)
            }
        }
    }

    private companion object {
        const val PREVIEW_HEIGHT_DP = 132
        const val PREVIEW_MIN_WIDTH_DP = 180
        const val DROP_STRIP_HEIGHT_DP = 22
        const val MAX_DROP_CHIPS = 6
    }
}
