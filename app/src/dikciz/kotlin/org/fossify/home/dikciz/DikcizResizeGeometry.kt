package org.fossify.home.dikciz

/**
 * Pure resize-frame geometry (P2.3-T1). All values are
 * dp; the caller converts to pixels once, at the view
 * boundary. No Android types.
 *
 * The frame rule (E6 window adjudication section 3.4):
 * eight handle targets of 48dp need at least 144x144dp,
 * so the frame is the widget's rectangle enlarged to at
 * least that per side, then moved (not shrunk) until it
 * lies on the screen. Handles sit in the frame's corners
 * and edge centres, so their targets are pairwise
 * disjoint and the frame's middle stays free for
 * dragging. On a screen narrower than 144dp the frame
 * cannot keep both promises; it stays on screen and the
 * targets shrink evenly rather than overlap.
 */
internal data class DpRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    /** Inclusive containment; shared edges belong to both. */
    fun contains(xDp: Float, yDp: Float): Boolean =
        xDp >= left && xDp <= right && yDp >= top && yDp <= bottom

    /** True when the interiors intersect; touching is fine. */
    fun overlapsInterior(other: DpRect): Boolean =
        left < other.right && other.left < right &&
            top < other.bottom && other.top < bottom

    fun containsRect(other: DpRect): Boolean =
        other.left >= left && other.right <= right &&
            other.top >= top && other.bottom <= bottom
}

internal enum class DikcizResizeFillAxis {
    Width,
    Height,
}

/**
 * Pure resize rules for one widget (PL-6.4): min/max spans, allowed
 * resize axes, and placement lattice steps (for app icons & folders so
 * columns stay in line). No Android types.
 */
internal data class WidgetResizeConstraints(
    val minColumnSpan: Int = DikcizGridRectangle.MINIMUM_SPAN,
    val minRowSpan: Int = DikcizGridRectangle.MINIMUM_SPAN,
    val maxColumnSpan: Int = Int.MAX_VALUE,
    val maxRowSpan: Int = Int.MAX_VALUE,
    val allowHorizontal: Boolean = true,
    val allowVertical: Boolean = true,
    val columnStep: Int = 1,
    val rowStep: Int = 1,
) {
    val isResizable: Boolean get() = allowHorizontal || allowVertical
}

/** Outside placement for the width and height fill buttons (PL-6.4). */
internal data class ResizeFillButtonRects(
    val widthButton: DpRect,
    val heightButton: DpRect,
)

internal object DikcizResizeGeometry {

    /**
     * The frame rectangle for [widget] on [screen]: the
     * widget rect enlarged about its centre to at least
     * three handle targets per side, then shifted the
     * minimum distance to lie inside the screen.
     */
    fun frameRect(
        widget: DpRect,
        screen: DpRect,
        tuning: GestureTuning,
    ): DpRect {
        val minimum = tuning.handleTargetDp * HANDLES_PER_SIDE
        val width = minOf(
            maxOf(widget.width, minimum),
            screen.width,
        ).coerceAtLeast(0f)
        val height = minOf(
            maxOf(widget.height, minimum),
            screen.height,
        ).coerceAtLeast(0f)
        val left = (widget.centerX - width / 2f).coerceIn(
            screen.left,
            maxOf(screen.left, screen.right - width),
        )
        val top = (widget.centerY - height / 2f).coerceIn(
            screen.top,
            maxOf(screen.top, screen.bottom - height),
        )
        return DpRect(left, top, left + width, top + height)
    }

    /**
     * The eight handle touch targets inside [frame].
     * Corners occupy the frame corners; edge handles are
     * centred on their edge. Pairwise disjoint (touching
     * at exactly 144dp) whenever the frame is at least
     * three targets per side.
     */
    fun handleTargets(
        frame: DpRect,
        tuning: GestureTuning,
    ): Map<WidgetResizeHandle, DpRect> {
        val size = targetSize(frame, tuning)
        val left = frame.left
        val top = frame.top
        val right = frame.right - size
        val bottom = frame.bottom - size
        val centerX = frame.centerX - size / 2f
        val centerY = frame.centerY - size / 2f
        fun rect(x: Float, y: Float) =
            DpRect(x, y, x + size, y + size)
        return mapOf(
            WidgetResizeHandle.TopLeft to rect(left, top),
            WidgetResizeHandle.Top to rect(centerX, top),
            WidgetResizeHandle.TopRight to rect(right, top),
            WidgetResizeHandle.Left to rect(left, centerY),
            WidgetResizeHandle.Right to rect(right, centerY),
            WidgetResizeHandle.BottomLeft to rect(left, bottom),
            WidgetResizeHandle.Bottom to rect(centerX, bottom),
            WidgetResizeHandle.BottomRight to rect(right, bottom),
        )
    }

    /**
     * The handle whose target contains the point, or null
     * in the frame's free middle (the drag area) and
     * outside the frame. Targets are disjoint, so at most
     * one matches; a point exactly on a shared edge at
     * 144dp resolves to the corner, deterministically.
     */
    fun handleAt(
        frame: DpRect,
        xDp: Float,
        yDp: Float,
        tuning: GestureTuning,
    ): WidgetResizeHandle? {
        val targets = handleTargets(frame, tuning)
        // Corners first so shared-edge points are stable.
        val order = listOf(
            WidgetResizeHandle.TopLeft,
            WidgetResizeHandle.TopRight,
            WidgetResizeHandle.BottomLeft,
            WidgetResizeHandle.BottomRight,
            WidgetResizeHandle.Top,
            WidgetResizeHandle.Bottom,
            WidgetResizeHandle.Left,
            WidgetResizeHandle.Right,
        )
        return order.firstOrNull { handle ->
            targets.getValue(handle).contains(xDp, yDp)
        }
    }

    /**
     * Toolbar placement for the resize frame: above the
     * frame, or below it when there is no room above. It
     * never covers a handle. When neither side fits (frame
     * fills the screen height), it sits in the frame's
     * free middle band, between the top and bottom handle
     * rows, shrunk to that band if needed.
     */
    fun toolbarRect(
        frame: DpRect,
        screen: DpRect,
        toolbarWidthDp: Float,
        toolbarHeightDp: Float,
        tuning: GestureTuning,
    ): DpRect {
        val width = minOf(toolbarWidthDp, screen.width)
            .coerceAtLeast(0f)
        val left = (frame.centerX - width / 2f).coerceIn(
            screen.left,
            maxOf(screen.left, screen.right - width),
        )
        val spaceAbove = frame.top - screen.top
        val spaceBelow = screen.bottom - frame.bottom
        val top = when {
            toolbarHeightDp <= spaceAbove ->
                frame.top - toolbarHeightDp
            toolbarHeightDp <= spaceBelow -> frame.bottom
            else -> {
                // Free middle band only: between the top
                // and bottom handle rows, and between the
                // left and right handle columns, so no
                // handle is covered on any side.
                val target = targetSize(frame, tuning)
                val bandHeight = frame.height - target * 2f
                val height = minOf(toolbarHeightDp, bandHeight)
                    .coerceAtLeast(0f)
                val bandWidth = minOf(
                    width,
                    frame.width - target * 2f,
                ).coerceAtLeast(0f)
                val bandLeft = frame.centerX - bandWidth / 2f
                return DpRect(
                    bandLeft,
                    frame.centerY - height / 2f,
                    bandLeft + bandWidth,
                    frame.centerY + height / 2f,
                )
            }
        }
        return DpRect(
            left,
            top,
            left + width,
            top + toolbarHeightDp,
        )
    }

    /**
     * The cell a handle drag asks for: only the grabbed
     * edge(s) move, spans stay at least one cell, and the
     * result stays inside [grid]. Legality against other
     * widgets is the grid engine's call
     * (`resizeCandidate`), as today.
     */
    fun resizedCell(
        initial: DikcizGridRectangle,
        handle: WidgetResizeHandle,
        deltaColumns: Int,
        deltaRows: Int,
        grid: DikcizNativeGrid,
    ): DikcizGridRectangle {
        var column = initial.column
        var row = initial.row
        var endColumn = initial.endColumn
        var endRow = initial.endRow
        when (handle.horizontalDirection) {
            ResizeDirection.Negative -> column += deltaColumns
            ResizeDirection.Positive -> endColumn += deltaColumns
            ResizeDirection.None -> Unit
        }
        when (handle.verticalDirection) {
            ResizeDirection.Negative -> row += deltaRows
            ResizeDirection.Positive -> endRow += deltaRows
            ResizeDirection.None -> Unit
        }
        // Keep the fixed edge fixed: a span below one cell
        // stops at one cell instead of flipping the rect.
        if (handle.horizontalDirection == ResizeDirection.Negative) {
            column = minOf(column, endColumn - MINIMUM_SPAN)
        } else {
            endColumn = maxOf(endColumn, column + MINIMUM_SPAN)
        }
        if (handle.verticalDirection == ResizeDirection.Negative) {
            row = minOf(row, endRow - MINIMUM_SPAN)
        } else {
            endRow = maxOf(endRow, row + MINIMUM_SPAN)
        }
        column = column.coerceIn(0, grid.columns - MINIMUM_SPAN)
        row = row.coerceIn(0, grid.rows - MINIMUM_SPAN)
        endColumn = endColumn.coerceIn(
            column + MINIMUM_SPAN,
            grid.columns,
        )
        endRow = endRow.coerceIn(row + MINIMUM_SPAN, grid.rows)
        return DikcizGridRectangle(
            column = column,
            row = row,
            columnSpan = endColumn - column,
            rowSpan = endRow - row,
        )
    }

    /**
     * Fill width/height, as shipped: the span becomes the
     * whole grid extent on that axis from the first cell.
     * Collision legality is the grid engine's call.
     */
    fun filledCell(
        current: DikcizGridRectangle,
        axis: DikcizResizeFillAxis,
        grid: DikcizNativeGrid,
    ): DikcizGridRectangle = filledCell(current, axis, grid, WidgetResizeConstraints())

    /**
     * Fill width/height honouring [constraints] (PL-6.4): respects allowed
     * axes, max span, and app/folder lattice column steps.
     */
    fun filledCell(
        current: DikcizGridRectangle,
        axis: DikcizResizeFillAxis,
        grid: DikcizNativeGrid,
        constraints: WidgetResizeConstraints,
    ): DikcizGridRectangle = when (axis) {
        DikcizResizeFillAxis.Width -> {
            if (!constraints.allowHorizontal) {
                current
            } else {
                val step = constraints.columnStep.coerceAtLeast(1)
                val maxSpan = minOf(grid.columns, constraints.maxColumnSpan)
                    .let { (it / step) * step }
                    .coerceAtLeast(constraints.minColumnSpan.coerceAtMost(grid.columns))
                val column = if (maxSpan >= grid.columns) {
                    0
                } else {
                    current.column.coerceIn(0, grid.columns - maxSpan)
                        .let { (it / step) * step }
                }
                current.copy(column = column, columnSpan = maxSpan)
            }
        }
        DikcizResizeFillAxis.Height -> {
            if (!constraints.allowVertical) {
                current
            } else {
                val step = constraints.rowStep.coerceAtLeast(1)
                val maxSpan = minOf(grid.rows, constraints.maxRowSpan)
                    .let { (it / step) * step }
                    .coerceAtLeast(constraints.minRowSpan.coerceAtMost(grid.rows))
                val row = if (maxSpan >= grid.rows) {
                    0
                } else {
                    current.row.coerceIn(0, grid.rows - maxSpan)
                        .let { (it / step) * step }
                }
                current.copy(row = row, rowSpan = maxSpan)
            }
        }
    }

    /**
     * Constraints for an app tile or folder (PL-6.4): resizes ONLY in
     * placement column steps so columns stay in line (e.g. step 2 on an
     * 8-column grid -> spans 2, 4, 6, 8 at even columns).
     */
    fun constraintsForAppOrFolder(
        grid: DikcizNativeGrid,
    ): WidgetResizeConstraints {
        val appSpan = DikcizWidgetSpans.app(grid)
        val colStep = appSpan.columnSpan.coerceAtLeast(1)
        val rowStep = appSpan.rowSpan.coerceAtLeast(1)
        return WidgetResizeConstraints(
            minColumnSpan = colStep.coerceAtMost(grid.columns),
            minRowSpan = rowStep.coerceAtMost(grid.rows),
            maxColumnSpan = (grid.columns / colStep) * colStep,
            maxRowSpan = (grid.rows / rowStep) * rowStep,
            allowHorizontal = true,
            allowVertical = true,
            columnStep = colStep,
            rowStep = rowStep,
        )
    }

    /**
     * Constraints from Android AppWidgetProviderInfo resize metadata (PL-6.4):
     * [resizeMode] uses Android bit flags (1 = horizontal, 2 = vertical, 3 = both, 0 = none).
     */
    fun constraintsForProviderWidget(
        resizeMode: Int,
        minResizeWidthDp: Int,
        minResizeHeightDp: Int,
        maxResizeWidthDp: Int,
        maxResizeHeightDp: Int,
        cellWidthDp: Float,
        cellHeightDp: Float,
        grid: DikcizNativeGrid,
    ): WidgetResizeConstraints {
        val allowH = (resizeMode and RESIZE_MODE_HORIZONTAL) != 0
        val allowV = (resizeMode and RESIZE_MODE_VERTICAL) != 0
        val safeCellW = cellWidthDp.takeIf { it.isFinite() && it > 0f } ?: 48f
        val safeCellH = cellHeightDp.takeIf { it.isFinite() && it > 0f } ?: 48f
        val minCols = if (minResizeWidthDp > 0) {
            kotlin.math.ceil(minResizeWidthDp / safeCellW).toInt()
                .coerceIn(MINIMUM_SPAN, grid.columns)
        } else {
            MINIMUM_SPAN
        }
        val minRows = if (minResizeHeightDp > 0) {
            kotlin.math.ceil(minResizeHeightDp / safeCellH).toInt()
                .coerceIn(MINIMUM_SPAN, grid.rows)
        } else {
            MINIMUM_SPAN
        }
        val maxCols = if (maxResizeWidthDp > 0) {
            kotlin.math.floor(maxResizeWidthDp / safeCellW).toInt()
                .coerceIn(minCols, grid.columns)
        } else {
            grid.columns
        }
        val maxRows = if (maxResizeHeightDp > 0) {
            kotlin.math.floor(maxResizeHeightDp / safeCellH).toInt()
                .coerceIn(minRows, grid.rows)
        } else {
            grid.rows
        }
        return WidgetResizeConstraints(
            minColumnSpan = minCols,
            minRowSpan = minRows,
            maxColumnSpan = maxCols,
            maxRowSpan = maxRows,
            allowHorizontal = allowH,
            allowVertical = allowV,
        )
    }

    /** Which resize handles are active for [constraints]. */
    fun allowedHandles(
        constraints: WidgetResizeConstraints,
    ): Set<WidgetResizeHandle> = when {
        constraints.allowHorizontal && constraints.allowVertical ->
            WidgetResizeHandle.entries.toSet()
        constraints.allowHorizontal ->
            setOf(WidgetResizeHandle.Left, WidgetResizeHandle.Right)
        constraints.allowVertical ->
            setOf(WidgetResizeHandle.Top, WidgetResizeHandle.Bottom)
        else -> emptySet()
    }

    /** Handles filtered by [allowedHandles], for hit-testing only active handles. */
    fun handleAt(
        frame: DpRect,
        xDp: Float,
        yDp: Float,
        tuning: GestureTuning,
        allowed: Set<WidgetResizeHandle>,
    ): WidgetResizeHandle? = handleAt(frame, xDp, yDp, tuning)?.takeIf { it in allowed }

    /** Exact `"3 × 2"` size badge text (PL-6.4). */
    fun sizeLabel(cell: DikcizGridRectangle): String =
        "${cell.columnSpan} × ${cell.rowSpan}"

    /**
     * Resizes [initial] by ([deltaColumns], [deltaRows]) while enforcing
     * [constraints] (allowed directions, min/max spans, and placement steps).
     */
    fun resizedCell(
        initial: DikcizGridRectangle,
        handle: WidgetResizeHandle,
        deltaColumns: Int,
        deltaRows: Int,
        grid: DikcizNativeGrid,
        constraints: WidgetResizeConstraints,
    ): DikcizGridRectangle {
        val colStep = constraints.columnStep.coerceAtLeast(1)
        val rowStep = constraints.rowStep.coerceAtLeast(1)
        val minCols = constraints.minColumnSpan.coerceIn(MINIMUM_SPAN, grid.columns)
        val maxCols = constraints.maxColumnSpan.coerceIn(minCols, grid.columns)
        val minRows = constraints.minRowSpan.coerceIn(MINIMUM_SPAN, grid.rows)
        val maxRows = constraints.maxRowSpan.coerceIn(minRows, grid.rows)

        var column = initial.column
        var endColumn = initial.endColumn
        if (constraints.allowHorizontal) {
            val snappedDeltaX = roundToStep(deltaColumns, colStep)
            when (handle.horizontalDirection) {
                ResizeDirection.Negative -> {
                    column = (initial.column + snappedDeltaX)
                        .coerceIn(0, (endColumn - minCols).coerceAtLeast(0))
                    column = snapDownToStep(column, colStep)
                    val span = (endColumn - column).coerceIn(minCols, maxCols)
                    column = (endColumn - snapToStepSpan(span, colStep, minCols, maxCols))
                        .coerceIn(0, grid.columns - minCols)
                }
                ResizeDirection.Positive -> {
                    endColumn = (initial.endColumn + snappedDeltaX)
                        .coerceIn(column + minCols, grid.columns)
                    val span = (endColumn - column).coerceIn(minCols, maxCols)
                    endColumn = (column + snapToStepSpan(span, colStep, minCols, maxCols))
                        .coerceIn(column + minCols, grid.columns)
                }
                ResizeDirection.None -> Unit
            }
        }

        var row = initial.row
        var endRow = initial.endRow
        if (constraints.allowVertical) {
            val snappedDeltaY = roundToStep(deltaRows, rowStep)
            when (handle.verticalDirection) {
                ResizeDirection.Negative -> {
                    row = (initial.row + snappedDeltaY)
                        .coerceIn(0, (endRow - minRows).coerceAtLeast(0))
                    row = snapDownToStep(row, rowStep)
                    val span = (endRow - row).coerceIn(minRows, maxRows)
                    row = (endRow - snapToStepSpan(span, rowStep, minRows, maxRows))
                        .coerceIn(0, grid.rows - minRows)
                }
                ResizeDirection.Positive -> {
                    endRow = (initial.endRow + snappedDeltaY)
                        .coerceIn(row + minRows, grid.rows)
                    val span = (endRow - row).coerceIn(minRows, maxRows)
                    endRow = (row + snapToStepSpan(span, rowStep, minRows, maxRows))
                        .coerceIn(row + minRows, grid.rows)
                }
                ResizeDirection.None -> Unit
            }
        }

        return DikcizGridRectangle(
            column = column,
            row = row,
            columnSpan = (endColumn - column).coerceIn(MINIMUM_SPAN, grid.columns - column),
            rowSpan = (endRow - row).coerceIn(MINIMUM_SPAN, grid.rows - row),
        )
    }

    /**
     * Computes the next candidate rectangle from a live pointer cell during a
     * handle drag, honouring [constraints] (PL-6.4).
     */
    fun resizedCellFromPointer(
        current: DikcizGridRectangle,
        handle: WidgetResizeHandle,
        pointerColumn: Int,
        pointerRow: Int,
        grid: DikcizNativeGrid,
        constraints: WidgetResizeConstraints,
    ): DikcizGridRectangle {
        val deltaCols = when (handle.horizontalDirection) {
            ResizeDirection.Negative -> pointerColumn - current.column
            ResizeDirection.Positive -> (pointerColumn + 1) - current.endColumn
            ResizeDirection.None -> 0
        }
        val deltaRows = when (handle.verticalDirection) {
            ResizeDirection.Negative -> pointerRow - current.row
            ResizeDirection.Positive -> (pointerRow + 1) - current.endRow
            ResizeDirection.None -> 0
        }
        return resizedCell(current, handle, deltaCols, deltaRows, grid, constraints)
    }

    /**
     * Places the two fill buttons (Width, Height) OUTSIDE [frame] so they
     * never cover widget content or handles (PL-6.4). Prefers the side with
     * space outside the frame (below or above for side-by-side pair), staying
     * strictly inside [screen].
     */
    fun fillButtonRects(
        frame: DpRect,
        screen: DpRect,
        buttonSizeDp: Float = HANDLE_TARGET_DP,
        gapDp: Float = FILL_BUTTON_GAP_DP,
    ): ResizeFillButtonRects {
        val pairWidth = buttonSizeDp * 2f + gapDp
        val left = (frame.centerX - pairWidth / 2f).coerceIn(
            screen.left + gapDp,
            maxOf(screen.left + gapDp, screen.right - pairWidth - gapDp),
        )
        val belowTop = frame.bottom + gapDp
        val aboveTop = frame.top - gapDp - buttonSizeDp
        val top = when {
            belowTop + buttonSizeDp <= screen.bottom -> belowTop
            aboveTop >= screen.top -> aboveTop
            else -> (screen.bottom - buttonSizeDp - gapDp).coerceAtLeast(screen.top)
        }
        val widthRect = DpRect(left, top, left + buttonSizeDp, top + buttonSizeDp)
        val heightRect = DpRect(
            left + buttonSizeDp + gapDp,
            top,
            left + pairWidth,
            top + buttonSizeDp,
        )
        return ResizeFillButtonRects(widthRect, heightRect)
    }

    private fun roundToStep(delta: Int, step: Int): Int {
        if (step <= 1) return delta
        return kotlin.math.round(delta.toDouble() / step).toInt() * step
    }

    private fun snapDownToStep(value: Int, step: Int): Int =
        if (step <= 1) value else (value / step) * step

    private fun snapToStepSpan(span: Int, step: Int, minSpan: Int, maxSpan: Int): Int {
        if (step <= 1) return span.coerceIn(minSpan, maxSpan)
        val snapped = ((span + step / 2) / step) * step
        return snapped.coerceIn(minSpan, maxSpan)
    }

    private fun targetSize(
        frame: DpRect,
        tuning: GestureTuning,
    ): Float = minOf(
        tuning.handleTargetDp,
        frame.width / HANDLES_PER_SIDE,
        frame.height / HANDLES_PER_SIDE,
    ).coerceAtLeast(0f)

    private const val HANDLES_PER_SIDE = 3f
    private const val MINIMUM_SPAN = DikcizGridRectangle.MINIMUM_SPAN
    private const val HANDLE_TARGET_DP = HomeInteractionController.HANDLE_TARGET_DP
    private const val FILL_BUTTON_GAP_DP = 8f
    private const val RESIZE_MODE_HORIZONTAL = 1
    private const val RESIZE_MODE_VERTICAL = 2
}
