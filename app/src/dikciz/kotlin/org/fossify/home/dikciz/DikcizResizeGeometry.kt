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
    ): DikcizGridRectangle = when (axis) {
        DikcizResizeFillAxis.Width -> current.copy(
            column = 0,
            columnSpan = grid.columns,
        )
        DikcizResizeFillAxis.Height -> current.copy(
            row = 0,
            rowSpan = grid.rows,
        )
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
}
