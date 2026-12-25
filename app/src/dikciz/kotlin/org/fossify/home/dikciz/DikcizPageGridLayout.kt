package org.fossify.home.dikciz

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.ColorUtils
import kotlin.math.min
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.uiApplyPaintRole

/**
 * Unified drop preview drawn on [DikcizPageGridLayout] (PL-6.2):
 * same visual language for same-page, cross-page, and external drags.
 */
internal sealed interface GridDropPreview {
    /** Valid landing cell: filled accent 24% + crisp outline. */
    data class Fits(val cell: DikcizGridRectangle) : GridDropPreview

    /** Refused landing cell: error outline. */
    data class NoFit(val cell: DikcizGridRectangle) : GridDropPreview

    /**
     * App-on-app / app-on-folder combine hover: circular ring fills over
     * 350ms, then shows [label] (e.g. "New folder") once [armed] is true.
     */
    data class FolderRing(
        val cell: DikcizGridRectangle,
        val progress: Float,
        val armed: Boolean,
        val label: String? = null,
    ) : GridDropPreview
}

/**
 * The fixed native page canvas.
 *
 * Children are positioned from their logical [DikcizGridRectangle], never from stored
 * pixels, and the canvas is always exactly the viewport it was measured against. There is
 * no vertical growth, so a native page can never hide content below its visible bounds.
 */
internal class DikcizPageGridLayout @JvmOverloads constructor(
    context: Context,
    attributes: AttributeSet? = null,
    defaultStyleAttribute: Int = 0,
) : ViewGroup(context, attributes, defaultStyleAttribute) {

    var grid: DikcizNativeGrid = DikcizNativeGrid.BUNDLED_DEFAULT
        set(value) {
            if (field == value) {
                return
            }
            field = value
            requestLayout()
        }

    /**
     * Draws every cell of the grid behind the page content.
     *
     * Placement snaps to whole cells, so a move or a resize is guesswork until the cells
     * are visible. The launcher turns the guides on for the length of that gesture and
     * off again afterwards.
     */
    var isGridGuideVisible: Boolean = false
        set(value) {
            if (field == value) {
                return
            }
            field = value
            invalidate()
        }

    /**
     * Whether the right-hand page rail is taking layout space. When it is
     * collapsed (fewer than two columns) the grid gets the full width and no
     * outer-padding credit, so cells centre symmetrically.
     */
    var isVerticalRailVisible: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    /** Same as [isVerticalRailVisible] for the bottom rail and height. */
    var isHorizontalRailVisible: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    var dropPreview: GridDropPreview? = null
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    var dropPreviewCell: DikcizGridRectangle?
        get() = when (val preview = dropPreview) {
            is GridDropPreview.Fits -> preview.cell
            is GridDropPreview.NoFit -> preview.cell
            is GridDropPreview.FolderRing -> preview.cell
            null -> null
        }
        set(value) {
            dropPreview = value?.let(GridDropPreview::Fits)
        }

    /** Pale outline drawn at the dragged item's old place (PL-6.2). */
    var originPlaceholderCell: DikcizGridRectangle? = null
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val previewFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val previewStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val guideRectangle = RectF()
    private val ringRect = RectF()
    private val pillRect = RectF()
    private val guidePath = Path()

    init {
        // A ViewGroup skips onDraw until it is told it has something of its own to paint.
        setWillNotDraw(false)
    }

    override fun generateDefaultLayoutParams(): LayoutParams = LayoutParams()

    override fun generateLayoutParams(attributes: AttributeSet): LayoutParams =
        LayoutParams(context, attributes)

    override fun generateLayoutParams(parameters: ViewGroup.LayoutParams): LayoutParams =
        LayoutParams(parameters)

    override fun checkLayoutParams(parameters: ViewGroup.LayoutParams): Boolean =
        parameters is LayoutParams

    /** The pixel rectangle a cell occupies on the current canvas. */
    fun cellBounds(cell: DikcizGridRectangle): DikcizGridPixelBounds {
        return DikcizGridLayoutEngine.pixelBounds(
            grid = grid,
            rectangle = cell,
            viewportWidthPixels = contentWidth(width),
            viewportHeightPixels = contentHeight(height),
            densityScale = resources.displayMetrics.density,
        )
    }

    /** The cell under a canvas pixel, clamped into the grid. */
    fun cellAt(xPixels: Int, yPixels: Int): Pair<Int, Int> {
        return DikcizGridLayoutEngine.cellAtPixel(
            grid = grid,
            viewportWidthPixels = contentWidth(width),
            viewportHeightPixels = contentHeight(height),
            densityScale = resources.displayMetrics.density,
            xPixels = xPixels - paddingLeft,
            yPixels = yPixels - paddingTop,
        )
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val viewportWidth = MeasureSpec.getSize(widthMeasureSpec)
        val viewportHeight = MeasureSpec.getSize(heightMeasureSpec)
        val availableWidth = contentWidth(viewportWidth)
        val availableHeight = contentHeight(viewportHeight)
        val densityScale = resources.displayMetrics.density
        forEachVisibleChild { child, layoutParams ->
            val bounds = DikcizGridLayoutEngine.pixelBounds(
                grid = grid,
                rectangle = layoutParams.cell,
                viewportWidthPixels = availableWidth,
                viewportHeightPixels = availableHeight,
                densityScale = densityScale,
            )
            val childWidth = (bounds.width - layoutParams.leftMargin - layoutParams.rightMargin)
                .coerceAtLeast(NO_SIZE)
            val childHeight = (bounds.height - layoutParams.topMargin - layoutParams.bottomMargin)
                .coerceAtLeast(NO_SIZE)
            child.measure(
                MeasureSpec.makeMeasureSpec(childWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(childHeight, MeasureSpec.EXACTLY),
            )
            layoutParams.resolvedLeft = paddingLeft + bounds.left + layoutParams.leftMargin
            layoutParams.resolvedTop = paddingTop + bounds.top + layoutParams.topMargin
        }
        // Measuring to the deepest child is what used to grow the page. A fixed screen
        // reports the viewport it was given and nothing else.
        setMeasuredDimension(
            resolveSize(viewportWidth, widthMeasureSpec),
            resolveSize(viewportHeight, heightMeasureSpec),
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!isGridGuideVisible && dropPreview == null && originPlaceholderCell == null) {
            return
        }
        val palette = UiTheme.current
        val densityScale = resources.displayMetrics.density
        val cornerRadius = UiSize.dp(UiSize.CORNER_CARD_DP, densityScale).toFloat()

        if (isGridGuideVisible) {
            guidePaint.color = ColorUtils.setAlphaComponent(palette.outline, GUIDE_DOT_ALPHA)
            guidePaint.style = Paint.Style.FILL
            canvas.drawPath(guidePath, guidePaint)
        }

        originPlaceholderCell?.let { origin ->
            setRectForCell(origin, guideRectangle)
            previewFillPaint.color = ColorUtils.setAlphaComponent(
                palette.outline, ORIGIN_FILL_ALPHA,
            )
            canvas.drawRoundRect(guideRectangle, cornerRadius, cornerRadius, previewFillPaint)
            previewStrokePaint.color = ColorUtils.setAlphaComponent(
                palette.outline, ORIGIN_OUTLINE_ALPHA,
            )
            previewStrokePaint.strokeWidth = ORIGIN_STROKE_WIDTH_DP * densityScale
            canvas.drawRoundRect(guideRectangle, cornerRadius, cornerRadius, previewStrokePaint)
        }

        when (val preview = dropPreview) {
            is GridDropPreview.Fits -> {
                setRectForCell(preview.cell, guideRectangle)
                // PL-6.2: landing place filled accent 24% + crisp outline.
                previewFillPaint.color = ColorUtils.setAlphaComponent(
                    palette.accent, ACCENT_FILL_ALPHA,
                )
                canvas.drawRoundRect(guideRectangle, cornerRadius, cornerRadius, previewFillPaint)
                previewStrokePaint.color = palette.accent
                previewStrokePaint.strokeWidth = PREVIEW_STROKE_WIDTH_DP * densityScale
                canvas.drawRoundRect(guideRectangle, cornerRadius, cornerRadius, previewStrokePaint)
            }
            is GridDropPreview.NoFit -> {
                setRectForCell(preview.cell, guideRectangle)
                // PL-6.2: no-fit = error outline.
                previewStrokePaint.color = palette.error
                previewStrokePaint.strokeWidth = NOFIT_STROKE_WIDTH_DP * densityScale
                canvas.drawRoundRect(guideRectangle, cornerRadius, cornerRadius, previewStrokePaint)
            }
            is GridDropPreview.FolderRing, null -> Unit
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val ring = dropPreview as? GridDropPreview.FolderRing ?: return
        drawFolderRing(canvas, ring, UiTheme.current, resources.displayMetrics.density)
    }

    private fun setRectForCell(cell: DikcizGridRectangle, out: RectF) {
        val bounds = cellBounds(cell)
        out.set(
            (paddingLeft + bounds.left).toFloat(),
            (paddingTop + bounds.top).toFloat(),
            (paddingLeft + bounds.left + bounds.width).toFloat(),
            (paddingTop + bounds.top + bounds.height).toFloat(),
        )
    }

    private fun drawFolderRing(
        canvas: Canvas,
        preview: GridDropPreview.FolderRing,
        palette: org.fossify.home.dikciz.ui.UiPalette,
        densityScale: Float,
    ) {
        setRectForCell(preview.cell, guideRectangle)
        val cx = guideRectangle.centerX()
        val radius = (min(guideRectangle.width(), guideRectangle.height()) * 0.36f)
            .coerceAtLeast(RING_MIN_RADIUS_DP * densityScale)
        val cy = (guideRectangle.top + radius + RING_TOP_INSET_DP * densityScale)
            .coerceAtMost(guideRectangle.centerY())
        ringRect.set(cx - radius, cy - radius, cx + radius, cy + radius)

        if (preview.armed) {
            previewFillPaint.color = ColorUtils.setAlphaComponent(
                palette.accent, ACCENT_FILL_ALPHA,
            )
            canvas.drawCircle(cx, cy, radius, previewFillPaint)
        }
        ringPaint.color = ColorUtils.setAlphaComponent(palette.outline, RING_TRACK_ALPHA)
        ringPaint.strokeWidth = RING_STROKE_WIDTH_DP * densityScale
        canvas.drawOval(ringRect, ringPaint)

        val sweep = 360f * preview.progress.coerceIn(0f, 1f)
        if (sweep > 0f) {
            ringPaint.color = palette.accent
            ringPaint.strokeWidth = RING_STROKE_WIDTH_DP * densityScale
            canvas.drawArc(ringRect, -90f, sweep, false, ringPaint)
        }

        val caption = preview.label?.takeIf { preview.armed && it.isNotBlank() } ?: return
        uiApplyPaintRole(labelPaint, UiTypeRole.Label, palette.onSurface)
        val fm = labelPaint.fontMetrics
        val textWidth = labelPaint.measureText(caption)
        val textHeight = fm.descent - fm.ascent
        val padH = PILL_PAD_H_DP * densityScale
        val padV = PILL_PAD_V_DP * densityScale
        val pillW = textWidth + padH * 2f
        val pillH = textHeight + padV * 2f
        val gap = PILL_GAP_DP * densityScale
        val preferredTop = ringRect.top - gap - pillH
        val pillTop = if (preferredTop >= paddingTop) {
            preferredTop
        } else {
            (ringRect.bottom + gap).coerceAtMost(height - paddingBottom - pillH)
        }.coerceAtLeast(0f)
        val pillLeft = (cx - pillW / 2f).coerceIn(
            paddingLeft.toFloat(),
            (width - paddingRight - pillW).coerceAtLeast(paddingLeft.toFloat()),
        )
        pillRect.set(pillLeft, pillTop, pillLeft + pillW, pillTop + pillH)
        val pillCorner = pillH / 2f
        previewFillPaint.color = palette.surfaceRaised
        canvas.drawRoundRect(pillRect, pillCorner, pillCorner, previewFillPaint)
        previewStrokePaint.color = palette.accent
        previewStrokePaint.strokeWidth = PILL_STROKE_DP * densityScale
        canvas.drawRoundRect(pillRect, pillCorner, pillCorner, previewStrokePaint)
        val textBaseline = pillRect.centerY() - (fm.ascent + fm.descent) / 2f
        canvas.drawText(caption, pillRect.centerX(), textBaseline, labelPaint)
    }

    override fun onLayout(isChanged: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        guidePath.rewind()
        val densityScale = resources.displayMetrics.density
        for (column in 0 until grid.columns) {
            for (row in 0 until grid.rows) {
                val bounds = DikcizGridLayoutEngine.pixelBounds(
                    grid = grid,
                    rectangle = DikcizGridRectangle(
                        column = column,
                        row = row,
                        columnSpan = DikcizGridRectangle.MINIMUM_SPAN,
                        rowSpan = DikcizGridRectangle.MINIMUM_SPAN,
                    ),
                    viewportWidthPixels = contentWidth(width),
                    viewportHeightPixels = contentHeight(height),
                    densityScale = densityScale,
                )
                guideRectangle.set(
                    (paddingLeft + bounds.left).toFloat(),
                    (paddingTop + bounds.top).toFloat(),
                    (paddingLeft + bounds.left + bounds.width).toFloat(),
                    (paddingTop + bounds.top + bounds.height).toFloat(),
                )
                guidePath.addCircle(
                    guideRectangle.centerX(),
                    guideRectangle.centerY(),
                    GUIDE_DOT_RADIUS_DP * densityScale,
                    Path.Direction.CW,
                )
            }
        }
        forEachVisibleChild { child, layoutParams ->
            child.layout(
                layoutParams.resolvedLeft,
                layoutParams.resolvedTop,
                layoutParams.resolvedLeft + child.measuredWidth,
                layoutParams.resolvedTop + child.measuredHeight,
            )
        }
    }

    private fun contentWidth(size: Int): Int {
        val credit = if (isVerticalRailVisible) pagerOuterPaddingPixels() else NO_SIZE
        return (size - paddingLeft - paddingRight).coerceAtLeast(NO_SIZE) + credit
    }

    private fun contentHeight(size: Int): Int {
        val credit = if (isHorizontalRailVisible) pagerOuterPaddingPixels() else NO_SIZE
        return (size - paddingTop - paddingBottom).coerceAtLeast(NO_SIZE) + credit
    }

    // A visible right/bottom rail already supplies outer spacing on that side.
    // Credit its inset to the engine's symmetric viewport so cells and hit
    // testing share one geometry. A collapsed rail supplies nothing, so no
    // credit is taken and the engine's symmetric outer padding centres the
    // grid in the full extent instead of leaving it flush to one edge.
    private fun pagerOuterPaddingPixels(): Int =
        LauncherDesignTokens.dpToPx(
            grid.outerPaddingDP, resources.displayMetrics.density,
        )

    private inline fun forEachVisibleChild(action: (View, LayoutParams) -> Unit) {
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            if (child.visibility == GONE) {
                continue
            }
            action(child, child.layoutParams as LayoutParams)
        }
    }

    internal class LayoutParams : MarginLayoutParams {
        var cell: DikcizGridRectangle = SINGLE_CELL
        var resolvedLeft = 0
        var resolvedTop = 0

        constructor() : super(MATCH_PARENT, MATCH_PARENT)

        constructor(cell: DikcizGridRectangle) : super(MATCH_PARENT, MATCH_PARENT) {
            this.cell = cell
        }

        constructor(context: Context, attributes: AttributeSet) : super(context, attributes)

        constructor(source: ViewGroup.LayoutParams) : super(source)

        private companion object {
            val SINGLE_CELL = DikcizGridRectangle(
                column = 0,
                row = 0,
                columnSpan = DikcizGridRectangle.MINIMUM_SPAN,
                rowSpan = DikcizGridRectangle.MINIMUM_SPAN,
            )
        }
    }

    private companion object {
        const val NO_SIZE = 0
        const val GUIDE_DOT_RADIUS_DP = 1.5F
        const val GUIDE_DOT_ALPHA = 110
        const val ACCENT_FILL_ALPHA = 61 // 24% of 255 (PL-6.2)
        const val ORIGIN_FILL_ALPHA = 20
        const val ORIGIN_OUTLINE_ALPHA = 96
        const val ORIGIN_STROKE_WIDTH_DP = 1.5F
        const val PREVIEW_STROKE_WIDTH_DP = 2F
        const val NOFIT_STROKE_WIDTH_DP = 2.5F
        const val RING_TRACK_ALPHA = 90
        const val RING_STROKE_WIDTH_DP = 3F
        const val RING_MIN_RADIUS_DP = 28F
        const val RING_TOP_INSET_DP = 4F
        const val PILL_PAD_H_DP = 10F
        const val PILL_PAD_V_DP = 4F
        const val PILL_GAP_DP = 6F
        const val PILL_STROKE_DP = 1F
    }
}
