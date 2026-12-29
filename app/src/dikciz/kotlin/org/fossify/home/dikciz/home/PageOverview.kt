package org.fossify.home.dikciz.home

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import kotlin.math.abs
import org.fossify.home.R
import org.fossify.home.dikciz.AppGroupHomeWidget
import org.fossify.home.dikciz.AppHomeWidget
import org.fossify.home.dikciz.DikcizHomeActivity
import org.fossify.home.dikciz.DragCancelReason
import org.fossify.home.dikciz.DragEdgeDirection
import org.fossify.home.dikciz.DragEdgeGlowView
import org.fossify.home.dikciz.DragListEdgeDriver
import org.fossify.home.dikciz.DragOwner
import org.fossify.home.dikciz.beginDragSession
import org.fossify.home.dikciz.endDragSession
import org.fossify.home.dikciz.DikcizMessages
import org.fossify.home.dikciz.DikcizNativeGrid
import org.fossify.home.dikciz.DikcizProfiles
import org.fossify.home.dikciz.HomeConfiguration
import org.fossify.home.dikciz.HomePage
import org.fossify.home.dikciz.HomeWidget
import org.fossify.home.dikciz.HtmlHomeWidget
import org.fossify.home.dikciz.PageMoveDirection
import org.fossify.home.dikciz.PagePosition
import org.fossify.home.dikciz.SuggestionsHomeWidget
import org.fossify.home.dikciz.adjacentPage
import org.fossify.home.dikciz.compactPageCoordinatesAfterDeletion
import org.fossify.home.dikciz.overlayHostOrNull
import org.fossify.home.dikciz.pageDeletionAxis
import org.fossify.home.dikciz.showCommandSheet
import org.fossify.home.dikciz.showHtmlWidgetManager
import org.fossify.home.dikciz.showSettingsDialog
import org.fossify.home.dikciz.showWidgetLocksDialog
import org.fossify.home.dikciz.showWidgetPicker
import org.fossify.home.dikciz.ui.UiButton
import org.fossify.home.dikciz.ui.UiButtonKind
import org.fossify.home.dikciz.ui.UiField
import org.fossify.home.dikciz.ui.UiHaptic
import org.fossify.home.dikciz.ui.UiHaptics
import org.fossify.home.dikciz.ui.UiIcon
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.overlay.CappedScrollView
import org.fossify.home.dikciz.ui.overlay.UiDialog
import org.fossify.home.dikciz.ui.overlay.UiDialogAction
import org.fossify.home.dikciz.ui.overlay.UiOverlayHost
import org.fossify.home.dikciz.ui.overlay.UiSheet
import org.fossify.home.dikciz.ui.uiDp
import org.fossify.home.dikciz.ui.uiRippleColor
import org.fossify.home.dikciz.ui.uiSurfaceDrawable
import org.fossify.home.dikciz.withExchangedPagePositions

/**
 * PL-5.4 pure model for the 2D page overview: real column/row layout,
 * free-edge "+" slots at every adjacent edge, 24-page cap enforcement,
 * nearest-page fallback on delete, and drag reorder/move.
 */
internal object PageOverviewModel {
    data class EdgeSlot(
        val column: Int,
        val row: Int,
        val enabled: Boolean,
    )

    data class Layout(
        val minColumn: Int,
        val maxColumn: Int,
        val minRow: Int,
        val maxRow: Int,
        val pages: List<HomePage>,
        val edgeSlots: List<EdgeSlot>,
        val atPageCap: Boolean,
    ) {
        val columnCount: Int
            get() = maxColumn - minColumn + 1
        val rowCount: Int
            get() = maxRow - minRow + 1
    }

    fun layout(configuration: HomeConfiguration): Layout {
        val visible = DikcizProfiles.visiblePages(configuration)
            .ifEmpty { configuration.pages }
        val occupied = visible.map { it.position }.toSet()
        val atCap = configuration.pages.size >= configuration.limits.maxPages
        val edgeCoords = linkedSetOf<Pair<Int, Int>>()
        for (page in visible) {
            val c = page.position.column
            val r = page.position.row
            val candidates = listOf(
                c - 1 to r,
                c + 1 to r,
                c to r - 1,
                c to r + 1,
            )
            for ((nc, nr) in candidates) {
                if (PagePosition(nc, nr) !in occupied) {
                    edgeCoords.add(nc to nr)
                }
            }
        }
        val slots = edgeCoords
            .sortedWith(compareBy<Pair<Int, Int>>({ it.second }, { it.first }))
            .map { (col, row) ->
                val enabled = !atCap && canPlaceAt(configuration, col, row)
                EdgeSlot(column = col, row = row, enabled = enabled)
            }
        val allCols = visible.map { it.position.column } + slots.map { it.column }
        val allRows = visible.map { it.position.row } + slots.map { it.row }
        return Layout(
            minColumn = allCols.minOrNull() ?: 0,
            maxColumn = allCols.maxOrNull() ?: 0,
            minRow = allRows.minOrNull() ?: 0,
            maxRow = allRows.maxOrNull() ?: 0,
            pages = visible.sortedWith(
                compareBy<HomePage>({ it.position.row }, { it.position.column }),
            ),
            edgeSlots = slots,
            atPageCap = atCap,
        )
    }

    /** Whether placing a new page at ([column], [row]) keeps all coordinates in bounds. */
    fun canPlaceAt(
        configuration: HomeConfiguration,
        column: Int,
        row: Int,
    ): Boolean {
        val maxPages = configuration.limits.maxPages
        if (configuration.pages.size >= maxPages) return false
        if (configuration.pages.any {
                it.position.column == column && it.position.row == row
            }
        ) {
            return false
        }
        val shiftCol = if (column < 0) -column else 0
        val shiftRow = if (row < 0) -row else 0
        val targetCol = column + shiftCol
        val targetRow = row + shiftRow
        if (targetCol !in 0 until maxPages || targetRow !in 0 until maxPages) {
            return false
        }
        return configuration.pages.all { page ->
            (page.position.column + shiftCol) in 0 until maxPages &&
                (page.position.row + shiftRow) in 0 until maxPages
        }
    }

    /** Creates one empty page at any free adjacent edge, shifting non-negative if needed. */
    fun createPageAt(
        configuration: HomeConfiguration,
        column: Int,
        row: Int,
        id: String,
        title: String,
    ): HomeConfiguration? {
        if (!canPlaceAt(configuration, column, row)) return null
        val shiftCol = if (column < 0) -column else 0
        val shiftRow = if (row < 0) -row else 0
        val shifted = configuration.pages.map { page ->
            if (shiftCol == 0 && shiftRow == 0) {
                page
            } else {
                page.copy(
                    position = PagePosition(
                        column = page.position.column + shiftCol,
                        row = page.position.row + shiftRow,
                    ),
                )
            }
        }
        val created = HomePage(
            id = id,
            title = title,
            position = PagePosition(column + shiftCol, row + shiftRow),
            widgets = emptyList(),
        )
        return DikcizProfiles.withPageAddedToActiveProfile(
            configuration.copy(
                selectedPageID = created.id,
                pages = shifted + created,
            ),
            created.id,
        )
    }

    /** Nearest surviving page by grid distance (Manhattan, tie-break same row then col/row). */
    fun nearestPage(
        deleted: HomePage,
        remaining: List<HomePage>,
    ): HomePage? = remaining.minWithOrNull(
        compareBy<HomePage>(
            {
                abs(it.position.column - deleted.position.column) +
                    abs(it.position.row - deleted.position.row)
            },
            { abs(it.position.row - deleted.position.row) },
            { it.position.column },
            { it.position.row },
            { it.id },
        ),
    )

    /**
     * Deletes [page] (empty or non-empty when allowed); deleting the home or
     * selected page moves that pointer to the nearest remaining page.
     */
    fun deletePage(
        configuration: HomeConfiguration,
        page: HomePage,
    ): HomeConfiguration? {
        if (page.locked) return null
        if (configuration.pages.size <= 1) return null
        val remainingRaw = configuration.pages.filterNot { it.id == page.id }
        val nearest = nearestPage(page, remainingRaw) ?: return null
        val deletionAxis = configuration.pages.pageDeletionAxis(page)
        val compacted = remainingRaw.compactPageCoordinatesAfterDeletion(
            page,
            deletionAxis,
        )
        val homePageID = if (configuration.homePageID == page.id) {
            nearest.id
        } else {
            configuration.homePageID
        }
        val selectedPageID = if (configuration.selectedPageID == page.id) {
            nearest.id
        } else {
            configuration.selectedPageID
        }
        return DikcizProfiles.withPageRemoved(
            configuration.copy(
                homePageID = homePageID,
                selectedPageID = selectedPageID,
                pages = compacted,
            ),
            page.id,
        )
    }

    /** Swaps two pages' coordinates; refuses if the dragged page is locked. */
    fun swapPages(
        configuration: HomeConfiguration,
        sourcePageId: String,
        targetPageId: String,
    ): HomeConfiguration? {
        if (sourcePageId == targetPageId) return null
        val source = configuration.pages.firstOrNull { it.id == sourcePageId }
            ?: return null
        if (source.locked) return null
        val target = configuration.pages.firstOrNull { it.id == targetPageId }
            ?: return null
        return configuration.withExchangedPagePositions(source, target)
    }

    /** Moves one unlocked page to an unoccupied coordinate and normalizes origin to >= 0. */
    fun movePageToSlot(
        configuration: HomeConfiguration,
        sourcePageId: String,
        targetColumn: Int,
        targetRow: Int,
    ): HomeConfiguration? {
        val source = configuration.pages.firstOrNull { it.id == sourcePageId }
            ?: return null
        if (source.locked) return null
        if (configuration.pages.any {
                it.id != sourcePageId &&
                    it.position.column == targetColumn &&
                    it.position.row == targetRow
            }
        ) {
            return null
        }
        val moved = configuration.pages.map { page ->
            if (page.id == sourcePageId) {
                page.copy(position = PagePosition(targetColumn, targetRow))
            } else {
                page
            }
        }
        val minCol = moved.minOf { it.position.column }
        val minRow = moved.minOf { it.position.row }
        val normalized = moved.map { page ->
            page.copy(
                position = PagePosition(
                    column = page.position.column - minCol,
                    row = page.position.row - minRow,
                ),
            )
        }
        val maxPages = configuration.limits.maxPages
        if (normalized.any {
                it.position.column !in 0 until maxPages ||
                    it.position.row !in 0 until maxPages
            }
        ) {
            return null
        }
        return configuration.copy(pages = normalized)
    }
}

private const val LOCK_MARK_DP = 12

/**
 * Miniature drawing of one HomePage from its model (grid + widget cells).
 * Invented-safe: draws geometric cells from the page model, never real user icons.
 */
internal class PageMiniPreviewView(
    context: Context,
) : View(context) {
    private var page: HomePage? = null
    private var grid: DikcizNativeGrid = DikcizNativeGrid.BUNDLED_DEFAULT
    private var isChosen: Boolean = false
    private var isHome: Boolean = false
    private var isDropTarget: Boolean = false

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val detailPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val diamondPath = Path()
    private val lockMark by lazy {
        androidx.appcompat.content.res.AppCompatResources
            .getDrawable(context, UiIcon.Lock.drawableRes)?.mutate()
    }
    private val rect = RectF()
    private val emptyDash by lazy {
        DashPathEffect(
            floatArrayOf(uiDp(4).toFloat(), uiDp(4).toFloat()),
            0f,
        )
    }

    fun bind(
        page: HomePage,
        grid: DikcizNativeGrid,
        chosen: Boolean,
        home: Boolean,
        dropTarget: Boolean = false,
    ) {
        this.page = page
        this.grid = grid
        this.isChosen = chosen
        this.isHome = home
        this.isDropTarget = dropTarget
        invalidate()
    }

    fun setDropTarget(highlighted: Boolean) {
        if (isDropTarget == highlighted) return
        isDropTarget = highlighted
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val model = page ?: return
        val palette = UiTheme.current
        val corner = uiDp(UiSize.CORNER_CARD_DP).toFloat()
        val strokeWidth = uiDp(if (isChosen || isDropTarget) 2 else 1).toFloat()
        val inset = strokeWidth / 2f
        rect.set(inset, inset, width - inset, height - inset)

        fillPaint.color = if (isDropTarget) {
            palette.accentContainer
        } else {
            palette.surface
        }
        canvas.drawRoundRect(rect, corner, corner, fillPaint)

        strokePaint.pathEffect = null
        strokePaint.strokeWidth = strokeWidth
        strokePaint.color = if (isChosen || isDropTarget) {
            palette.accent
        } else {
            palette.outline
        }
        canvas.drawRoundRect(rect, corner, corner, strokePaint)

        val pad = uiDp(8).toFloat()
        val topReserve = uiDp(14).toFloat()
        val areaLeft = pad
        val areaTop = topReserve
        val areaWidth = (width - pad * 2f).coerceAtLeast(1f)
        val areaHeight = (height - topReserve - pad).coerceAtLeast(1f)

        if (model.widgets.isEmpty()) {
            strokePaint.strokeWidth = uiDp(1).toFloat()
            strokePaint.color = palette.divider
            strokePaint.pathEffect = emptyDash
            rect.set(
                areaLeft + uiDp(2),
                areaTop + uiDp(2),
                areaLeft + areaWidth - uiDp(2),
                areaTop + areaHeight - uiDp(2),
            )
            canvas.drawRoundRect(rect, uiDp(6).toFloat(), uiDp(6).toFloat(), strokePaint)
            strokePaint.pathEffect = null
        } else {
            val cols = grid.columns.coerceAtLeast(1).toFloat()
            val rows = grid.rows.coerceAtLeast(1).toFloat()
            val gap = uiDp(2).toFloat()
            model.widgets.forEach { widget ->
                drawWidgetCell(
                    canvas = canvas,
                    widget = widget,
                    areaLeft = areaLeft,
                    areaTop = areaTop,
                    areaWidth = areaWidth,
                    areaHeight = areaHeight,
                    cols = cols,
                    rows = rows,
                    gap = gap,
                )
            }
        }

        // Home diamond marker at top-start.
        if (isHome) {
            val cx = uiDp(10).toFloat()
            val cy = uiDp(9).toFloat()
            val reach = uiDp(4).toFloat()
            diamondPath.rewind()
            diamondPath.moveTo(cx, cy - reach)
            diamondPath.lineTo(cx + reach, cy)
            diamondPath.lineTo(cx, cy + reach)
            diamondPath.lineTo(cx - reach, cy)
            diamondPath.close()
            detailPaint.color = palette.accent
            canvas.drawPath(diamondPath, detailPaint)
        }

        // Small lock at top-end when page is locked (N4).
        if (model.locked) {
            val size = uiDp(LOCK_MARK_DP)
            val left = width - uiDp(16)
            val top = uiDp(3)
            lockMark?.apply {
                setTint(palette.onSurfaceMuted)
                setBounds(left, top, left + size, top + size)
                draw(canvas)
            }
        }
    }

    private fun drawWidgetCell(
        canvas: Canvas,
        widget: HomeWidget,
        areaLeft: Float,
        areaTop: Float,
        areaWidth: Float,
        areaHeight: Float,
        cols: Float,
        rows: Float,
        gap: Float,
    ) {
        val palette = UiTheme.current
        val cell = widget.cell
        val left = areaLeft + (cell.column / cols) * areaWidth + gap * 0.5f
        val top = areaTop + (cell.row / rows) * areaHeight + gap * 0.5f
        val right = areaLeft + (cell.endColumn / cols) * areaWidth - gap * 0.5f
        val bottom = areaTop + (cell.endRow / rows) * areaHeight - gap * 0.5f
        if (right <= left || bottom <= top) return
        rect.set(left, top, right, bottom)
        val radius = uiDp(4).toFloat()
        when (widget) {
            is AppHomeWidget, is AppGroupHomeWidget -> {
                val cx = rect.centerX()
                val cy = rect.centerY()
                val r = (minOf(rect.width(), rect.height()) * 0.34f).coerceAtLeast(uiDp(2).toFloat())
                cellPaint.color = palette.onSurfaceMuted
                canvas.drawCircle(cx, cy, r, cellPaint)
            }
            is SuggestionsHomeWidget -> {
                cellPaint.color = palette.surfaceRaised
                canvas.drawRoundRect(rect, radius, radius, cellPaint)
                detailPaint.color = palette.onSurfaceMuted
                val dotCols = 4
                val dotRows = if (rect.height() > uiDp(22)) 2 else 1
                val stepX = rect.width() / (dotCols + 1)
                val stepY = rect.height() / (dotRows + 1)
                val dotR = (minOf(stepX, stepY) * 0.28f).coerceAtLeast(uiDp(1).toFloat())
                for (rIdx in 1..dotRows) {
                    for (cIdx in 1..dotCols) {
                        canvas.drawCircle(
                            rect.left + stepX * cIdx,
                            rect.top + stepY * rIdx,
                            dotR,
                            detailPaint,
                        )
                    }
                }
            }
            is HtmlHomeWidget -> {
                cellPaint.color = palette.surfaceRaised
                canvas.drawRoundRect(rect, radius, radius, cellPaint)
                detailPaint.color = palette.outline
                val lineTop = rect.top + rect.height() * 0.35f
                canvas.drawRect(
                    rect.left + uiDp(3),
                    lineTop,
                    rect.right - uiDp(3),
                    (lineTop + uiDp(2)).coerceAtMost(rect.bottom - uiDp(1)),
                    detailPaint,
                )
            }
            else -> {
                cellPaint.color = palette.surfaceRaised
                canvas.drawRoundRect(rect, radius, radius, cellPaint)
            }
        }
    }
}

/**
 * Free-edge "+" tile view: dashed outline with centered add glyph.
 * Disabled at the 24-page cap, still tappable to explain why (P-7).
 */
internal class PageEdgeAddView(
    context: Context,
) : FrameLayout(context) {
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val rect = RectF()
    private val dash by lazy {
        DashPathEffect(
            floatArrayOf(uiDp(5).toFloat(), uiDp(4).toFloat()),
            0f,
        )
    }
    private var dropHighlighted: Boolean = false
    private val iconView = UiIcon.Add.imageView(
        context,
        tint = UiTheme.current.onSurfaceMuted,
        sizeDp = UiSize.LINE_ICON_DP,
        description = null,
    )

    init {
        setWillNotDraw(false)
        isClickable = true
        isFocusable = true
        minimumWidth = uiDp(UiSize.TOUCH_TARGET_DP)
        minimumHeight = uiDp(UiSize.TOUCH_TARGET_DP)
        addView(
            iconView,
            LayoutParams(
                uiDp(UiSize.LINE_ICON_DP),
                uiDp(UiSize.LINE_ICON_DP),
                Gravity.CENTER,
            ),
        )
    }

    fun bind(
        enabled: Boolean,
        contentDesc: CharSequence,
        onClick: () -> Unit,
    ) {
        val palette = UiTheme.current
        iconView.imageTintList = android.content.res.ColorStateList.valueOf(
            palette.onSurfaceMuted,
        )
        alpha = if (enabled) 1f else DISABLED_ALPHA
        contentDescription = contentDesc
        background = uiSurfaceDrawable(
            fill = android.graphics.Color.TRANSPARENT,
            cornerDp = UiSize.CORNER_CARD_DP,
            ripple = uiRippleColor(palette.accent),
        )
        setOnClickListener { onClick() }
        invalidate()
    }

    fun setDropHighlighted(highlighted: Boolean) {
        if (dropHighlighted == highlighted) return
        dropHighlighted = highlighted
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val palette = UiTheme.current
        val stroke = uiDp(if (dropHighlighted) 2 else 1).toFloat()
        val inset = stroke / 2f
        rect.set(inset, inset, width - inset, height - inset)
        borderPaint.strokeWidth = stroke
        // N4: the free slots are quieter than the pages.
        borderPaint.color =
            if (dropHighlighted) palette.accent else palette.divider
        borderPaint.pathEffect = if (dropHighlighted) null else dash
        canvas.drawRoundRect(
            rect,
            uiDp(UiSize.CORNER_CARD_DP).toFloat(),
            uiDp(UiSize.CORNER_CARD_DP).toFloat(),
            borderPaint,
        )
    }

    private companion object {
        const val DISABLED_ALPHA = 0.42f
    }
}

internal interface PageOverviewCallbacks {
    fun onGoToPage(page: HomePage)
    fun onAddPageAt(column: Int, row: Int)
    fun onAddCapReached(maxPages: Int)
    fun onSwapPages(sourcePage: HomePage, targetPage: HomePage)
    fun onMovePageToSlot(sourcePage: HomePage, column: Int, row: Int)
    fun onMovePageDirection(page: HomePage, direction: PageMoveDirection)
    fun onRenamePage(page: HomePage)
    fun onSetHomePage(page: HomePage)
    fun onToggleLock(page: HomePage)
    fun onDeletePage(page: HomePage)
    fun onMoreActions(page: HomePage)
}

/**
 * PL-5.4 interactive 2D page overview view.
 * Can be mounted inside a kit sheet or rendered directly in tests/pictures.
 */
internal class PageOverviewView(
    context: Context,
    private var configuration: HomeConfiguration,
    initialChosenPageId: String = configuration.selectedPageID,
    private val callbacks: PageOverviewCallbacks,
    private val onDragSessionBegin: ((String, (DragCancelReason) -> Unit) -> Boolean)? = null,
    private val onDragSessionEnd: (() -> Unit)? = null,
    private val onLockedPageDrag: ((HomePage) -> Unit)? = null,
) : LinearLayout(context) {

    var chosenPageId: String = initialChosenPageId
        private set

    private val mapVerticalScroll = CappedScrollView(context, uiDp(MAP_MAX_HEIGHT_DP)).apply {
        isVerticalScrollBarEnabled = false
    }
    private val mapScroll = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        clipToPadding = false
        val pad = uiDp(UiSize.SCREEN_MARGIN_DP)
        setPadding(pad, uiDp(UiSize.spacingDp[2]), pad, uiDp(UiSize.spacingDp[2]))
    }
    private val mapCanvas = FrameLayout(context).apply {
        clipChildren = false
        clipToPadding = false
    }
    private val footer = LinearLayout(context).apply {
        orientation = VERTICAL
        val pad = uiDp(UiSize.SCREEN_MARGIN_DP)
        setPadding(pad, uiDp(UiSize.spacingDp[2]), pad, uiDp(UiSize.spacingDp[2]))
    }
    private val pageSlots = mutableMapOf<String, Pair<HomePage, View>>()
    private val previewByPageId = mutableMapOf<String, PageMiniPreviewView>()
    private val edgeViews = mutableMapOf<Pair<Int, Int>, PageEdgeAddView>()

    private val mapViewport = FrameLayout(context)
    private val mapEdgeGlow = DragEdgeGlowView(context)
    private val mapEdgeDriver: DragListEdgeDriver

    // Active drag state (P-10: one drag at a time).
    private var draggingPage: HomePage? = null
    private var draggingView: View? = null
    private var dragStartRawX = 0f
    private var dragStartRawY = 0f
    private var highlightedPageId: String? = null
    private var highlightedSlot: Pair<Int, Int>? = null
    private var dragSessionHeld = false

    init {
        orientation = VERTICAL
        mapScroll.addView(
            mapCanvas,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        mapVerticalScroll.addView(
            mapScroll,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        mapViewport.addView(
            mapVerticalScroll,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        mapViewport.addView(
            mapEdgeGlow,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        mapEdgeDriver = DragListEdgeDriver(
            viewport = mapViewport,
            canScroll = { direction ->
                when (direction) {
                    DragEdgeDirection.Left -> mapScroll.canScrollHorizontally(-1)
                    DragEdgeDirection.Right -> mapScroll.canScrollHorizontally(1)
                    DragEdgeDirection.Up -> mapVerticalScroll.canScrollVertically(-1)
                    DragEdgeDirection.Down -> mapVerticalScroll.canScrollVertically(1)
                }
            },
            performScroll = { direction, stepPx ->
                when (direction) {
                    DragEdgeDirection.Left -> mapScroll.smoothScrollBy(-stepPx, 0)
                    DragEdgeDirection.Right -> mapScroll.smoothScrollBy(stepPx, 0)
                    DragEdgeDirection.Up -> mapVerticalScroll.smoothScrollBy(0, -stepPx)
                    DragEdgeDirection.Down -> mapVerticalScroll.smoothScrollBy(0, stepPx)
                }
            },
            glowView = mapEdgeGlow,
        )
        addView(
            mapViewport,
            LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        addView(
            View(context).apply {
                setBackgroundColor(UiTheme.current.divider)
                layoutParams = LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    uiDp(1),
                )
            },
        )
        addView(
            footer,
            LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        render()
    }

    fun update(
        newConfiguration: HomeConfiguration,
        preferredChosenPageId: String? = null,
    ) {
        configuration = newConfiguration
        val candidateId = preferredChosenPageId ?: chosenPageId
        chosenPageId = if (configuration.pages.any { it.id == candidateId }) {
            candidateId
        } else {
            configuration.selectedPageID
        }
        render()
    }

    fun choosePage(pageId: String) {
        if (configuration.pages.none { it.id == pageId }) return
        chosenPageId = pageId
        render()
    }

    @SuppressLint("RtlHardcoded")
    private fun render() {
        val layout = PageOverviewModel.layout(configuration)
        if (layout.pages.none { it.id == chosenPageId }) {
            chosenPageId = layout.pages.firstOrNull()?.id ?: configuration.selectedPageID
        }
        mapCanvas.removeAllViews()
        pageSlots.clear()
        previewByPageId.clear()
        edgeViews.clear()

        val cellWidth = uiDp(CELL_WIDTH_DP)
        val cellHeight = uiDp(CELL_HEIGHT_DP)
        val previewHeight = uiDp(PREVIEW_HEIGHT_DP)
        val edgeTrack = uiDp(EDGE_TRACK_DP)
        val gap = uiDp(CELL_GAP_DP)

        val pageColumns = layout.pages.map { it.position.column }.toSet()
        val pageRows = layout.pages.map { it.position.row }.toSet()
        val colOffsets = mutableMapOf<Int, Int>()
        val colWidths = mutableMapOf<Int, Int>()
        var cursorX = 0
        for (col in layout.minColumn..layout.maxColumn) {
            val w = if (col in pageColumns) cellWidth else edgeTrack
            colOffsets[col] = cursorX
            colWidths[col] = w
            cursorX += w + gap
        }
        val rowOffsets = mutableMapOf<Int, Int>()
        val rowHeights = mutableMapOf<Int, Int>()
        var cursorY = 0
        for (row in layout.minRow..layout.maxRow) {
            val h = if (row in pageRows) cellHeight else edgeTrack
            rowOffsets[row] = cursorY
            rowHeights[row] = h
            cursorY += h + gap
        }
        mapCanvas.minimumWidth = (cursorX - gap).coerceAtLeast(0)
        mapCanvas.minimumHeight = (cursorY - gap).coerceAtLeast(0)

        layout.edgeSlots.forEach { slot ->
            val trackW = colWidths.getValue(slot.column)
            val trackH = rowHeights.getValue(slot.row)
            val slotW = trackW
            val slotH = if (slot.row in pageRows) previewHeight else trackH
            val left = colOffsets.getValue(slot.column)
            val top = rowOffsets.getValue(slot.row)
            val edgeView = PageEdgeAddView(context).apply {
                val description = if (slot.enabled) {
                    context.getString(
                        R.string.dikciz_page_overview_add_at,
                        slot.column - layout.minColumn + 1,
                        slot.row - layout.minRow + 1,
                    )
                } else {
                    context.getString(
                        R.string.dikciz_page_overview_add_disabled,
                        configuration.limits.maxPages,
                    )
                }
                bind(
                    enabled = slot.enabled,
                    contentDesc = description,
                ) {
                    if (slot.enabled) {
                        callbacks.onAddPageAt(slot.column, slot.row)
                    } else {
                        callbacks.onAddCapReached(configuration.limits.maxPages)
                    }
                }
            }
            val lp = FrameLayout.LayoutParams(slotW, slotH, Gravity.TOP or Gravity.LEFT).apply {
                leftMargin = left
                topMargin = top
            }
            mapCanvas.addView(edgeView, lp)
            edgeViews[slot.column to slot.row] = edgeView
        }

        layout.pages.forEach { page ->
            val left = colOffsets.getValue(page.position.column)
            val top = rowOffsets.getValue(page.position.row)
            val card = buildPageCell(page)
            val lp = FrameLayout.LayoutParams(cellWidth, cellHeight, Gravity.TOP or Gravity.LEFT).apply {
                leftMargin = left
                topMargin = top
            }
            mapCanvas.addView(card, lp)
            pageSlots[page.id] = page to card
        }

        renderFooter()
    }

    private fun buildPageCell(page: HomePage): View {
        val palette = UiTheme.current
        val isChosen = page.id == chosenPageId
        val isHome = page.id == configuration.homePageID
        val itemCountLabel = itemCountText(page)

        val container = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
        }

        val preview = PageMiniPreviewView(context).apply {
            isClickable = true
            isFocusable = true
            bind(
                page = page,
                grid = configuration.nativeGrid,
                chosen = isChosen,
                home = isHome,
            )
            contentDescription = buildCardDescription(page, isHome, itemCountLabel)
            setOnClickListener { callbacks.onGoToPage(page) }
            installDragTouch(this, page, container)
            installCardAccessibilityActions(this, page, isHome)
        }
        previewByPageId[page.id] = preview
        container.addView(
            preview,
            LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                uiDp(PREVIEW_HEIGHT_DP),
            ),
        )

        val titleButton = TextView(context).apply {
            text = page.title
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            applyUiType(
                UiTypeRole.Label,
                color = if (isChosen) palette.onAccentContainer else palette.onSurface,
            )
            isClickable = true
            isFocusable = true
            minHeight = uiDp(UiSize.TOUCH_TARGET_DP)
            val padH = uiDp(UiSize.spacingDp[1])
            setPadding(padH, uiDp(UiSize.spacingDp[0]), padH, uiDp(UiSize.spacingDp[0]))
            background = uiSurfaceDrawable(
                fill = if (isChosen) {
                    palette.accentContainer
                } else {
                    android.graphics.Color.TRANSPARENT
                },
                cornerDp = UiSize.CORNER_SMALL_DP,
                ripple = uiRippleColor(palette.accent),
            )
            contentDescription = context.getString(
                R.string.dikciz_page_overview_choose,
                page.title,
            )
            setOnClickListener { choosePage(page.id) }
            installDragTouch(this, page, container)
        }
        container.addView(
            titleButton,
            LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = uiDp(UiSize.spacingDp[0])
            },
        )
        return container
    }

    // Tap falls through (listener returns false) to the
    // target's OnClickListener, which performClick would
    // double-fire; this listener only arms the long-press
    // drag, and card accessibility actions cover TalkBack.
    @SuppressLint("ClickableViewAccessibility")
    private fun installDragTouch(
        target: View,
        page: HomePage,
        cardContainer: View,
    ) {
        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        val longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong()
        var downRawX = 0f
        var downRawY = 0f
        var armed = false
        var cancelled = false
        val armDrag = Runnable {
            if (cancelled) return@Runnable
            if (page.locked) {
                // E6 check-2 P1 (P-7): never refuse a locked-page drag silently.
                UiHaptics.perform(cardContainer, UiHaptic.Refused)
                DikcizMessages.show(context, R.string.dikciz_drag_blocked_page_locked)
                onLockedPageDrag?.invoke(page)
                return@Runnable
            }
            if (onDragSessionBegin?.invoke(page.id) {
                    armed = false
                    cancelled = true
                    clearDragState(endSession = false)
                } == false
            ) {
                return@Runnable
            }
            dragSessionHeld = onDragSessionBegin != null
            armed = true
            draggingPage = page
            draggingView = cardContainer
            dragStartRawX = downRawX
            dragStartRawY = downRawY
            cardContainer.elevation = uiDp(UiSize.ELEVATION_DRAGGED_DP).toFloat()
            val reduced = org.fossify.home.dikciz.ui.UiMotion.reducedMotion(context)
            val targetScale = if (reduced) 1f else DRAG_SCALE
            if (reduced) {
                cardContainer.scaleX = targetScale
                cardContainer.scaleY = targetScale
            } else {
                cardContainer.animate()
                    .scaleX(targetScale)
                    .scaleY(targetScale)
                    .setDuration(org.fossify.home.dikciz.ui.UiMotion.QUICK_MS)
                    .setInterpolator(org.fossify.home.dikciz.ui.UiMotion.inInterpolator)
                    .start()
            }
            cardContainer.alpha = DRAG_ALPHA
            UiHaptics.perform(cardContainer, UiHaptic.DragBegins)
            parent?.requestDisallowInterceptTouchEvent(true)
            mapScroll.requestDisallowInterceptTouchEvent(true)
        }
        target.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    armed = false
                    cancelled = false
                    v.postDelayed(armDrag, longPressTimeout)
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (cancelled) return@setOnTouchListener false
                    if (!armed) {
                        if (abs(event.rawX - downRawX) > touchSlop ||
                            abs(event.rawY - downRawY) > touchSlop
                        ) {
                            v.removeCallbacks(armDrag)
                        }
                        false
                    } else {
                        cardContainer.translationX = event.rawX - dragStartRawX
                        cardContainer.translationY = event.rawY - dragStartRawY
                        updateDragHighlight(event.rawX, event.rawY, page.id)
                        mapEdgeDriver.update(event.rawX, event.rawY)
                        true
                    }
                }
                MotionEvent.ACTION_UP -> {
                    v.removeCallbacks(armDrag)
                    if (armed && !cancelled) {
                        val droppedPage = draggingPage
                        val targetId = highlightedPageId
                        val targetSlot = highlightedSlot
                        armed = false
                        clearDragState(endSession = true)
                        if (droppedPage != null) {
                            when {
                                targetId != null && targetId != droppedPage.id -> {
                                    pageSlots[targetId]?.first?.let { swapTarget ->
                                        callbacks.onSwapPages(droppedPage, swapTarget)
                                    }
                                }
                                targetSlot != null -> {
                                    callbacks.onMovePageToSlot(
                                        droppedPage,
                                        targetSlot.first,
                                        targetSlot.second,
                                    )
                                }
                            }
                        }
                        true
                    } else {
                        armed = false
                        false
                    }
                }
                MotionEvent.ACTION_CANCEL,
                MotionEvent.ACTION_POINTER_DOWN,
                -> {
                    v.removeCallbacks(armDrag)
                    cancelled = true
                    if (armed) {
                        armed = false
                        clearDragState(endSession = true)
                        true
                    } else {
                        false
                    }
                }
                else -> false
            }
        }
    }

    private fun updateDragHighlight(rawX: Float, rawY: Float, sourceId: String) {
        val loc = IntArray(2)
        var newPageId: String? = null
        for ((id, pair) in pageSlots) {
            if (id == sourceId) continue
            val view = pair.second
            view.getLocationOnScreen(loc)
            if (rawX >= loc[0] && rawX <= loc[0] + view.width &&
                rawY >= loc[1] && rawY <= loc[1] + view.height
            ) {
                newPageId = id
                break
            }
        }
        var newSlot: Pair<Int, Int>? = null
        if (newPageId == null) {
            for ((coord, edgeView) in edgeViews) {
                edgeView.getLocationOnScreen(loc)
                if (rawX >= loc[0] && rawX <= loc[0] + edgeView.width &&
                    rawY >= loc[1] && rawY <= loc[1] + edgeView.height
                ) {
                    newSlot = coord
                    break
                }
            }
        }
        if (highlightedPageId != newPageId) {
            highlightedPageId?.let { previewByPageId[it]?.setDropTarget(false) }
            newPageId?.let { previewByPageId[it]?.setDropTarget(true) }
            highlightedPageId = newPageId
        }
        if (highlightedSlot != newSlot) {
            highlightedSlot?.let { edgeViews[it]?.setDropHighlighted(false) }
            newSlot?.let { edgeViews[it]?.setDropHighlighted(true) }
            highlightedSlot = newSlot
        }
    }

    private fun clearDragState(endSession: Boolean = true) {
        mapEdgeDriver.stop()
        draggingView?.apply {
            translationX = 0f
            translationY = 0f
            scaleX = 1f
            scaleY = 1f
            alpha = 1f
            elevation = 0f
        }
        highlightedPageId?.let { previewByPageId[it]?.setDropTarget(false) }
        highlightedSlot?.let { edgeViews[it]?.setDropHighlighted(false) }
        highlightedPageId = null
        highlightedSlot = null
        draggingPage = null
        draggingView = null
        if (dragSessionHeld) {
            dragSessionHeld = false
            if (endSession) {
                onDragSessionEnd?.invoke()
            }
        }
        parent?.requestDisallowInterceptTouchEvent(false)
        mapScroll.requestDisallowInterceptTouchEvent(false)
    }

    private fun installCardAccessibilityActions(
        view: View,
        page: HomePage,
        isHome: Boolean,
    ) {
        ViewCompat.addAccessibilityAction(
            view,
            context.getString(R.string.dikciz_page_overview_open, page.title),
        ) { _, _ ->
            callbacks.onGoToPage(page)
            true
        }
        ViewCompat.addAccessibilityAction(
            view,
            context.getString(R.string.dikciz_page_overview_choose, page.title),
        ) { _, _ ->
            choosePage(page.id)
            true
        }
        if (!page.locked) {
            val moveActions = listOf(
                PageMoveDirection.Left to R.string.dikciz_page_menu_move_left_verb,
                PageMoveDirection.Right to R.string.dikciz_page_menu_move_right_verb,
                PageMoveDirection.Up to R.string.dikciz_page_menu_move_up_verb,
                PageMoveDirection.Down to R.string.dikciz_page_menu_move_down_verb,
            )
            moveActions.forEach { (direction, labelRes) ->
                if (configuration.adjacentPage(page, direction) != null) {
                    ViewCompat.addAccessibilityAction(
                        view,
                        context.getString(labelRes),
                    ) { _, _ ->
                        callbacks.onMovePageDirection(page, direction)
                        true
                    }
                }
            }
        }
        if (!isHome) {
            ViewCompat.addAccessibilityAction(
                view,
                context.getString(R.string.dikciz_page_overview_home),
            ) { _, _ ->
                callbacks.onSetHomePage(page)
                true
            }
        }
        ViewCompat.addAccessibilityAction(
            view,
            context.getString(
                if (page.locked) R.string.frecency_hold_unlock else R.string.frecency_hold_lock,
            ),
        ) { _, _ ->
            callbacks.onToggleLock(page)
            true
        }
        if (!page.locked) {
            ViewCompat.addAccessibilityAction(
                view,
                context.getString(R.string.dikciz_page_overview_name),
            ) { _, _ ->
                callbacks.onRenamePage(page)
                true
            }
            if (configuration.pages.size > 1) {
                ViewCompat.addAccessibilityAction(
                    view,
                    context.getString(R.string.dikciz_page_overview_delete),
                ) { _, _ ->
                    callbacks.onDeletePage(page)
                    true
                }
            }
        }
    }

    private fun renderFooter() {
        footer.removeAllViews()
        val chosen = configuration.pages.firstOrNull { it.id == chosenPageId } ?: return
        val palette = UiTheme.current
        val isHome = chosen.id == configuration.homePageID

        val subtitleParts = buildList {
            add(itemCountText(chosen))
            if (isHome) add(context.getString(R.string.dikciz_page_overview_home_tag))
            if (chosen.locked) add(context.getString(R.string.dikciz_page_overview_locked_tag))
        }
        footer.addView(
            TextView(context).apply {
                text = chosen.title
                applyUiType(UiTypeRole.Row, color = palette.onSurface)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            },
        )
        footer.addView(
            TextView(context).apply {
                text = subtitleParts.joinToString(" · ")
                applyUiType(UiTypeRole.Body, color = palette.onSurfaceMuted)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    bottomMargin = uiDp(UiSize.spacingDp[2])
                }
            },
        )

        val rowOne = actionFlowRow(
            UiButton.create(
                context,
                context.getString(R.string.dikciz_page_overview_name),
                UiButtonKind.Quiet,
                enabled = !chosen.locked,
            ) {
                callbacks.onRenamePage(chosen)
            },
            UiButton.create(
                context,
                context.getString(R.string.dikciz_page_overview_home),
                if (isHome) UiButtonKind.Text else UiButtonKind.Quiet,
                enabled = !isHome,
            ) {
                callbacks.onSetHomePage(chosen)
            },
            UiButton.create(
                context,
                context.getString(
                    if (chosen.locked) {
                        R.string.frecency_hold_unlock
                    } else {
                        R.string.frecency_hold_lock
                    },
                ),
                UiButtonKind.Quiet,
            ) {
                callbacks.onToggleLock(chosen)
            },
        )
        footer.addView(rowOne)

        val rowTwo = actionFlowRow(
            UiButton.create(
                context,
                context.getString(R.string.dikciz_page_overview_delete),
                UiButtonKind.Delete,
            ) {
                callbacks.onDeletePage(chosen)
            },
            UiButton.create(
                context,
                context.getString(R.string.dikciz_page_overview_more),
                UiButtonKind.Text,
            ) {
                callbacks.onMoreActions(chosen)
            },
        ).apply {
            (layoutParams as? MarginLayoutParams)?.topMargin = uiDp(UiSize.spacingDp[1])
        }
        footer.addView(rowTwo)
    }

    private fun actionFlowRow(vararg buttons: View): HorizontalScrollView {
        val strip = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            buttons.forEachIndexed { index, button ->
                addView(
                    button,
                    LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        if (index > 0) marginStart = uiDp(UiSize.spacingDp[2])
                    },
                )
            }
        }
        return HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            addView(strip)
        }
    }

    private fun itemCountText(page: HomePage): String = when (page.widgets.size) {
        0 -> context.getString(R.string.dikciz_page_overview_item_count_empty)
        1 -> context.getString(R.string.dikciz_page_overview_item_count_one)
        else -> context.getString(R.string.dikciz_page_overview_item_count_many, page.widgets.size)
    }

    private fun buildCardDescription(
        page: HomePage,
        isHome: Boolean,
        itemCountLabel: String,
    ): String {
        val base = context.getString(
            R.string.dikciz_page_overview_card_description,
            page.title,
            page.position.column + 1,
            page.position.row + 1,
            itemCountLabel,
        )
        return buildList {
            add(base)
            if (isHome) add(context.getString(R.string.dikciz_page_overview_home_tag))
            if (page.locked) add(context.getString(R.string.dikciz_page_overview_locked_tag))
        }.joinToString(", ")
    }

    private companion object {
        const val CELL_WIDTH_DP = 96
        const val PREVIEW_HEIGHT_DP = 96
        const val CELL_HEIGHT_DP = 150
        const val EDGE_TRACK_DP = 52
        const val MAP_MAX_HEIGHT_DP = 390
        const val CELL_GAP_DP = 10
        const val DRAG_SCALE = org.fossify.home.dikciz.HomeInteractionController.LIFT_SCALE
        const val DRAG_ALPHA = 0.9f
    }
}

/**
 * Opens the PL-5.4 2D page overview in the Home overlay host.
 * Covers all 13 page actions (Name, Home page, Lock/Unlock, Delete,
 * drag/TalkBack Move, Add at any free edge, plus More for Widgets,
 * HTML widgets, Widget locks, Commands, and Home settings).
 */
internal fun DikcizHomeActivity.showPageOverview(
    initialPageId: String? = null,
    onDismiss: () -> Unit = {},
) {
    val configuration = homeConfiguration ?: return
    val host = overlayHostOrNull() ?: return
    val startId = initialPageId ?: configuration.selectedPageID
    var sheetEntry: UiOverlayHost.Entry? = null
    lateinit var overviewView: PageOverviewView

    fun refreshView(preferredId: String? = null) {
        val latest = homeConfiguration ?: return
        overviewView.update(latest, preferredId)
    }

    val callbacks = object : PageOverviewCallbacks {
        override fun onGoToPage(page: HomePage) {
            sheetEntry?.let { host.dismiss(it) }
            selectPage(page.id)
        }

        override fun onAddPageAt(column: Int, row: Int) {
            val before = homeConfiguration ?: return
            val createdId = newPageID()
            val title = getString(R.string.dikciz_new_page)
            val next = PageOverviewModel.createPageAt(
                configuration = before,
                column = column,
                row = row,
                id = createdId,
                title = title,
            )
            if (next == null) {
                DikcizMessages.show(
                    this@showPageOverview,
                    getString(R.string.dikciz_page_overview_cap_reason, before.limits.maxPages),
                )
                return
            }
            if (updateConfiguration { next }) {
                refreshView(createdId)
                DikcizMessages.showUndo(
                    this@showPageOverview,
                    getString(R.string.dikciz_page_overview_created, title),
                ) {
                    if (updateConfiguration { before }) {
                        refreshView(before.selectedPageID)
                    }
                }
            }
        }

        override fun onAddCapReached(maxPages: Int) {
            DikcizMessages.show(
                this@showPageOverview,
                getString(R.string.dikciz_page_overview_cap_reason, maxPages),
            )
        }

        override fun onSwapPages(sourcePage: HomePage, targetPage: HomePage) {
            val before = homeConfiguration ?: return
            val next = PageOverviewModel.swapPages(before, sourcePage.id, targetPage.id)
                ?: return
            if (updateConfiguration { next }) {
                refreshView(sourcePage.id)
                DikcizMessages.showUndo(
                    this@showPageOverview,
                    getString(R.string.dikciz_page_overview_moved, sourcePage.title),
                ) {
                    if (updateConfiguration { before }) {
                        refreshView(sourcePage.id)
                    }
                }
            }
        }

        override fun onMovePageToSlot(sourcePage: HomePage, column: Int, row: Int) {
            val before = homeConfiguration ?: return
            val next = PageOverviewModel.movePageToSlot(before, sourcePage.id, column, row)
                ?: return
            if (updateConfiguration { next }) {
                refreshView(sourcePage.id)
                DikcizMessages.showUndo(
                    this@showPageOverview,
                    getString(R.string.dikciz_page_overview_moved, sourcePage.title),
                ) {
                    if (updateConfiguration { before }) {
                        refreshView(sourcePage.id)
                    }
                }
            }
        }

        override fun onMovePageDirection(page: HomePage, direction: PageMoveDirection) {
            val before = homeConfiguration ?: return
            val neighbour = before.adjacentPage(page, direction) ?: return
            onSwapPages(page, neighbour)
        }

        override fun onRenamePage(page: HomePage) {
            if (page.locked) {
                DikcizMessages.show(
                    this@showPageOverview,
                    R.string.dikciz_drag_blocked_page_locked,
                )
                return
            }
            val field = UiField(this@showPageOverview).configure(
                label = getString(R.string.dikciz_settings_page_name),
                value = page.title,
            )
            UiDialog.show(
                host = host,
                title = getString(R.string.dikciz_page_overview_rename_title),
                content = field,
                actions = listOf(
                    UiDialogAction(
                        label = getString(R.string.dikciz_page_overview_cancel),
                        dismisses = true,
                    ),
                    UiDialogAction(
                        label = getString(R.string.dikciz_page_overview_rename_save),
                        kind = UiButtonKind.Filled,
                    ) {
                        val nextTitle = field.input.text.toString().trim()
                        if (nextTitle.isEmpty()) {
                            DikcizMessages.show(
                                this@showPageOverview,
                                R.string.dikciz_page_title_blank,
                            )
                            return@UiDialogAction
                        }
                        if (updateConfiguration { current ->
                                current.copy(
                                    pages = current.pages.map { candidate ->
                                        if (candidate.id == page.id) {
                                            candidate.copy(title = nextTitle)
                                        } else {
                                            candidate
                                        }
                                    },
                                )
                            }
                        ) {
                            refreshView(page.id)
                        }
                    },
                ),
            )
        }

        override fun onSetHomePage(page: HomePage) {
            if (homeConfiguration?.homePageID == page.id) {
                DikcizMessages.show(
                    this@showPageOverview,
                    R.string.dikciz_page_overview_already_home,
                )
                return
            }
            setHomePage(page.id)
            refreshView(page.id)
            DikcizMessages.show(
                this@showPageOverview,
                getString(R.string.dikciz_page_overview_home_set, page.title),
            )
        }

        override fun onToggleLock(page: HomePage) {
            setPageLocked(page.id, !page.locked)
            refreshView(page.id)
        }

        override fun onDeletePage(page: HomePage) {
            deletePageWithOverviewUndo(page) {
                refreshView()
            }
        }

        override fun onMoreActions(page: HomePage) {
            showOverviewMoreActions(host, page, onDismissOverview = {
                sheetEntry?.let { host.dismiss(it) }
            })
        }
    }

    overviewView = PageOverviewView(
        context = this,
        configuration = configuration,
        initialChosenPageId = startId,
        callbacks = callbacks,
        onDragSessionBegin = { pageId, onCancel ->
            beginDragSession(DragOwner.LIST_ITEM, pageId, onCancel)
        },
        onDragSessionEnd = { endDragSession() },
    )
    sheetEntry = UiSheet.show(
        host = host,
        title = getString(R.string.dikciz_page_overview_title),
        content = overviewView,
        onDismiss = onDismiss,
    )
}

/**
 * Deletes a page (empty immediately with Undo; non-empty after naming item count
 * + Undo restoring page, items, home and selected pointers). Nearest page becomes
 * home when deleting the home page (PL-5.4).
 */
internal fun DikcizHomeActivity.deletePageWithOverviewUndo(
    page: HomePage,
    onDeleted: () -> Unit = {},
) {
    if (page.locked) {
        DikcizMessages.show(this, R.string.dikciz_drag_blocked_page_locked)
        return
    }
    val before = homeConfiguration ?: return
    if (before.pages.size <= 1) {
        DikcizMessages.show(this, R.string.dikciz_last_page)
        return
    }
    val unplacedCount = page.quarantinedUnplacedWidgets.size
    val itemCount = page.widgets.size + unplacedCount

    fun commitDelete() {
        val current = homeConfiguration ?: return
        val next = PageOverviewModel.deletePage(current, page) ?: return
        if (updateConfiguration(discardQuarantined = unplacedCount > 0) { next }) {
            onDeleted()
            DikcizMessages.showUndo(
                this,
                getString(R.string.dikciz_page_overview_deleted, page.title),
            ) {
                if (updateConfiguration { current }) {
                    onDeleted()
                }
            }
        }
    }

    if (itemCount == 0) {
        commitDelete()
        return
    }
    val host = overlayHostOrNull() ?: return
    val message = if (itemCount == 1) {
        getString(R.string.dikciz_page_overview_delete_non_empty_one, page.title)
    } else {
        getString(R.string.dikciz_page_overview_delete_non_empty_many, page.title, itemCount)
    }
    UiDialog.confirm(
        host = host,
        title = getString(R.string.dikciz_page_overview_delete_non_empty_title, page.title),
        message = message,
        confirmLabel = getString(R.string.dikciz_page_overview_delete),
        destructive = true,
    ) {
        commitDelete()
    }
}

private fun DikcizHomeActivity.showOverviewMoreActions(
    host: UiOverlayHost,
    page: HomePage,
    onDismissOverview: () -> Unit,
) {
    val actions = buildList<Pair<String, () -> Unit>> {
        if (!page.locked) {
            add(
                getString(R.string.dikciz_page_menu_widgets_verb) to {
                    onDismissOverview()
                    showWidgetPicker(page, page.widgets.size)
                },
            )
            if (page.widgets.any { it is HtmlHomeWidget }) {
                add(
                    getString(R.string.dikciz_page_menu_html_widgets_verb) to {
                        onDismissOverview()
                        showHtmlWidgetManager(page)
                    },
                )
            }
        }
        add(
            getString(R.string.dikciz_page_menu_widget_locks_verb) to {
                onDismissOverview()
                showWidgetLocksDialog(page)
            },
        )
        add(
            getString(R.string.dikciz_page_menu_commands_verb) to {
                onDismissOverview()
                showCommandSheet(page)
            },
        )
        if (!page.locked) {
            add(
                getString(R.string.dikciz_page_menu_settings_verb) to {
                    onDismissOverview()
                    showSettingsDialog()
                },
            )
        }
    }
    val list = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val pad = uiDp(UiSize.SCREEN_MARGIN_DP)
        setPadding(pad, uiDp(UiSize.spacingDp[1]), pad, uiDp(UiSize.spacingDp[1]))
    }
    var moreEntry: UiOverlayHost.Entry? = null
    actions.forEach { (label, run) ->
        list.addView(
            UiButton.create(this, label, UiButtonKind.Text) {
                moreEntry?.let { host.dismiss(it) }
                run()
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }
    moreEntry = UiSheet.show(
        host = host,
        title = page.title,
        content = list,
    )
}
