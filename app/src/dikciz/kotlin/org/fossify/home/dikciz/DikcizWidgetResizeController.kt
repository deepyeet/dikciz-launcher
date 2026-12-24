package org.fossify.home.dikciz

// Widget resize code extracted from DikcizHomeActivity (P2.3-T2).
// Mechanical move: bodies verbatim, receiver is the Activity; no behavior change.
// Drag state lives in DikcizDragState (activity.dragState).

import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import kotlin.math.roundToInt
import org.fossify.home.R
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_REASON
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_WIDGET_ID
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.NO_PADDING
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.WIDGET_RESIZE_WIDTH_FILL_TAG
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.WIDGET_RESIZE_POINT_RADIUS_DP
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.WIDGET_RESIZE_OUTLINE_WIDTH_DP
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.WIDGET_RESIZE_HEIGHT_FILL_TAG
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.WIDGET_RESIZE_HEIGHT_FILL_CONTROL_MARGIN_DP
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.WIDGET_RESIZE_FILL_CONTROL_SIZE_DP
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.WIDGET_RESIZE_FILL_CONTROL_MARGIN_DP
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.WIDGET_RESIZE_ELEVATION_DP
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.WIDGET_CORNER_RADIUS_DP
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.NO_ELEVATION
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.NEXT_CELL_EDGE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIRST_CELL_INDEX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_ROW_SPAN
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_RESIZE_HANDLE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_RESIZE_FILL_AXIS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_COLUMN_SPAN
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_RESIZE_STARTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_RESIZE_SAVE_REJECTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_RESIZE_REJECTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_RESIZE_POINTER_UPDATED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_RESIZE_HANDLE_SELECTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_RESIZE_FILLED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_RESIZE_CANCELLED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_RESIZED
import org.fossify.home.dikciz.DikcizHomeActivity.WidgetResizeFillAxis

internal fun DikcizHomeActivity.createWidgetWidthFillButton(widget: HomeWidget, widgetView: View): Button {
    return Button(this).apply {
        layoutParams = FrameLayout.LayoutParams(
            densityPixels(WIDGET_RESIZE_FILL_CONTROL_SIZE_DP),
            densityPixels(WIDGET_RESIZE_FILL_CONTROL_SIZE_DP),
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
        ).apply {
            bottomMargin = densityPixels(WIDGET_RESIZE_FILL_CONTROL_MARGIN_DP)
        }
        contentDescription = getString(R.string.dikciz_widget_resize_fill_width, widget.title)
        minHeight = NO_PADDING
        minWidth = NO_PADDING
        setPadding(NO_PADDING, NO_PADDING, NO_PADDING, NO_PADDING)
        tag = WIDGET_RESIZE_WIDTH_FILL_TAG
        text = getString(R.string.dikciz_widget_resize_fill_width_symbol)
        visibility = View.GONE
        setOnClickListener { fillWidgetResize(widget.id, widgetView, WidgetResizeFillAxis.Width) }
    }
}

internal fun DikcizHomeActivity.createWidgetHeightFillButton(widget: HomeWidget, widgetView: View): Button {
    return Button(this).apply {
        layoutParams = FrameLayout.LayoutParams(
            densityPixels(WIDGET_RESIZE_FILL_CONTROL_SIZE_DP),
            densityPixels(WIDGET_RESIZE_FILL_CONTROL_SIZE_DP),
            Gravity.CENTER_VERTICAL or Gravity.END,
        ).apply {
            rightMargin = densityPixels(WIDGET_RESIZE_HEIGHT_FILL_CONTROL_MARGIN_DP)
        }
        contentDescription = getString(R.string.dikciz_widget_resize_fill_height, widget.title)
        minHeight = NO_PADDING
        minWidth = NO_PADDING
        setPadding(NO_PADDING, NO_PADDING, NO_PADDING, NO_PADDING)
        tag = WIDGET_RESIZE_HEIGHT_FILL_TAG
        text = getString(R.string.dikciz_widget_resize_fill_height_symbol)
        visibility = View.GONE
        setOnClickListener { fillWidgetResize(widget.id, widgetView, WidgetResizeFillAxis.Height) }
    }
}

internal fun DikcizHomeActivity.beginWidgetResize(
    widget: HomeWidget,
    widgetView: View,
    resizeHandles: Set<WidgetResizeHandle> = WidgetResizeHandle.entries.toSet(),
) {
    if (selectedPageOrWidgetIsLocked(widget.id)) {
        return
    }
    dragState.activeWidgetResize?.let { activeResize ->
        if (activeResize.widgetID != widget.id) {
            finishWidgetResize(activeResize)
        }
    }
    if (dragState.activeWidgetResize?.widgetID == widget.id) {
        return
    }
    dismissWidgetEditActions()
    dragState.activeWidgetResize = ActiveWidgetResize(
        widgetID = widget.id,
        widgetView = widgetView,
        initialBackground = widgetView.background,
        isWidgetEnabled = widget.enabled,
        resizeHandles = resizeHandles,
        initialCell = widget.cell,
        targetCell = widget.cell,
    )
    widgetView.elevation = densityPixels(WIDGET_RESIZE_ELEVATION_DP).toFloat()
    widgetContainer.isGridGuideVisible = true
    setWidgetMoveGestureZoneInteractive(widget.id, false)
    setWidgetResizeFillControlsVisible(widget.id, widgetView, true)
    widgetView.background = createWidgetBackground(
        isEnabled = widget.enabled,
        style = selectedWidgetStyle(widget),
    )
    (widgetView as? DikcizWidgetFrameLayout)?.resizeOverlay = createWidgetResizeOverlay(
        widget = widget,
        resizeHandles = resizeHandles,
    )
    dikcizLogger.debug(
        EVENT_WIDGET_RESIZE_STARTED,
        mapOf(FIELD_WIDGET_ID to widget.id),
    )
    publishAutomationUIRendered()
}

internal fun DikcizHomeActivity.handleWidgetResizeTouch(widgetView: View, event: MotionEvent): Boolean {
    val activeResize = dragState.activeWidgetResize ?: return false
    if (activeResize.widgetView !== widgetView) {
        return false
    }
    when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
            val handle = resizeHandleAt(
                widgetView,
                event.x,
                event.y,
                activeResize.resizeHandles,
            ) ?: return false
            setWidgetTouchInterceptionBlocked(widgetView, true)
            beginWidgetResizeGesture(handle, event)
            return true
        }

        MotionEvent.ACTION_MOVE -> {
            if (dragState.activeWidgetResizeGesture == null) {
                return false
            }
            updateWidgetResize(event)
            return true
        }

        MotionEvent.ACTION_CANCEL,
        MotionEvent.ACTION_POINTER_DOWN,
        -> {
            // Cancelled grab reverts to its start cell; it
            // must not be saved when the frame later closes
            // (P2.3 review). UP keeps the preview.
            val hadActiveGesture = dragState.activeWidgetResizeGesture != null
            cancelWidgetResizeGesture()
            setWidgetTouchInterceptionBlocked(widgetView, false)
            return hadActiveGesture
        }

        MotionEvent.ACTION_UP -> {
            val hadActiveGesture = dragState.activeWidgetResizeGesture != null
            dragState.activeWidgetResizeGesture = null
            endResizeSession()
            setWidgetTouchInterceptionBlocked(widgetView, false)
            return hadActiveGesture
        }
    }
    return false
}

internal fun DikcizHomeActivity.shouldCaptureWidgetResizeTouch(widgetView: View, event: MotionEvent): Boolean {
    val activeResize = dragState.activeWidgetResize ?: return false
    if (activeResize.widgetView !== widgetView) {
        return false
    }
    if (dragState.activeWidgetResizeGesture != null) {
        return true
    }
    if (isTouchInsideWidgetResizeFillControl(widgetView, event)) {
        return false
    }
    return event.actionMasked == MotionEvent.ACTION_DOWN &&
        resizeHandleAt(widgetView, event.x, event.y, activeResize.resizeHandles) != null
}

internal fun DikcizHomeActivity.routeWidgetResizeTouch(event: MotionEvent): Boolean {
    val activeResize = dragState.activeWidgetResize ?: return false
    if (dragState.activeWidgetResizeGesture != null) {
        return handleWidgetResizeTouch(activeResize.widgetView, event)
    }
    if (event.actionMasked != MotionEvent.ACTION_DOWN) {
        return false
    }
    if (!isTouchInsideView(event, activeResize.widgetView)) {
        return false
    }
    if (isTouchInsideWidgetResizeFillControl(event, activeResize.widgetView)) {
        return false
    }
    val handle = resizeHandleAtScreen(
        activeResize.widgetView,
        event,
        activeResize.resizeHandles,
    ) ?: return false
    setWidgetTouchInterceptionBlocked(activeResize.widgetView, true)
    beginWidgetResizeGesture(handle, event)
    return true
}

internal fun DikcizHomeActivity.isTouchInsideWidgetResizeFillControl(event: MotionEvent, widgetView: View): Boolean {
    return WidgetResizeFillAxis.entries.any { axis ->
        val control = widgetView.findViewWithTag<Button>(axis.viewTag) ?: return@any false
        control.visibility == View.VISIBLE && isTouchInsideView(event, control)
    }
}

internal fun DikcizHomeActivity.isTouchInsideWidgetResizeFillControl(widgetView: View, event: MotionEvent): Boolean {
    return WidgetResizeFillAxis.entries.any { axis ->
        val control = widgetView.findViewWithTag<Button>(axis.viewTag) ?: return@any false
        control.visibility == View.VISIBLE &&
            event.x >= control.left && event.x <= control.right &&
            event.y >= control.top && event.y <= control.bottom
    }
}

internal fun DikcizHomeActivity.resizeHandleAtScreen(
    widgetView: View,
    event: MotionEvent,
    resizeHandles: Set<WidgetResizeHandle>,
): WidgetResizeHandle? {
    val viewLocation = IntArray(2)
    widgetView.getLocationOnScreen(viewLocation)
    return resizeHandleAt(
        widgetView,
        event.rawX - viewLocation[0],
        event.rawY - viewLocation[1],
        resizeHandles,
    )
}

internal fun DikcizHomeActivity.resizeHandleAt(
    widgetView: View,
    x: Float,
    y: Float,
    resizeHandles: Set<WidgetResizeHandle>,
): WidgetResizeHandle? {
    val touchRadius = densityPixels(WIDGET_RESIZE_TOUCH_RADIUS_DP).toFloat()
    val pointRadius = densityPixels(WIDGET_RESIZE_POINT_RADIUS_DP).toFloat()
    return resizeHandles.minByOrNull { handle ->
        val horizontalDistance = x - handle.horizontalPosition.coordinate(
            widgetView.width,
            pointRadius,
        )
        val verticalDistance = y - handle.verticalPosition.coordinate(
            widgetView.height,
            pointRadius,
        )
        (horizontalDistance * horizontalDistance) + (verticalDistance * verticalDistance)
    }?.takeIf { handle ->
        val horizontalDistance = x - handle.horizontalPosition.coordinate(
            widgetView.width,
            pointRadius,
        )
        val verticalDistance = y - handle.verticalPosition.coordinate(
            widgetView.height,
            pointRadius,
        )
        (horizontalDistance * horizontalDistance) + (verticalDistance * verticalDistance) <= touchRadius * touchRadius
    }
}

internal fun DikcizHomeActivity.beginWidgetResizeGesture(handle: WidgetResizeHandle, event: MotionEvent) {
    val activeResize = dragState.activeWidgetResize ?: return
    if (dragState.activeWidgetResizeGesture == null) {
        // One drag at a time (P2.3-T3a): a refused grab
        // starts no gesture and changes nothing.
        dragState.resizeTicket = dragState.session.tryBegin(
            DragOwner.WIDGET_RESIZE, activeResize.widgetID,
        ) {
            // Session cancel (Home/screen-off/page change)
            // reverts the grab like a touch cancel.
            cancelWidgetResizeGesture()
        } ?: return
    }
    dragState.activeWidgetResizeGesture = WidgetResizeGesture(
        handle = handle,
        initialRawX = event.rawX,
        initialRawY = event.rawY,
        startCell = activeResize.targetCell,
    )
    dikcizLogger.debug(
        EVENT_WIDGET_RESIZE_HANDLE_SELECTED,
        mapOf(
            FIELD_RESIZE_HANDLE to handle.semanticSuffix,
            FIELD_WIDGET_ID to activeResize.widgetID,
        ),
    )
}

/**
 * Ends the current resize grab as a cancel: preview
 * reverts to the grab's start cell and nothing from this
 * grab is saved when the frame closes (P2.3 review).
 */
internal fun DikcizHomeActivity.cancelWidgetResizeGesture() {
    val gesture = dragState.activeWidgetResizeGesture
    dragState.activeWidgetResizeGesture = null
    endResizeSession()
    val activeResize = dragState.activeWidgetResize ?: return
    val startCell = gesture?.startCell ?: return
    if (activeResize.targetCell != startCell) {
        activeResize.targetCell = startCell
        activeResize.hasChanged =
            startCell != activeResize.initialCell
        applyWidgetCell(activeResize.widgetView, startCell)
    }
    setWidgetResizeRejected(activeResize, false)
}

/**
 * Snaps the resize to whole cells. The pointer chooses a cell edge, the candidate is
 * validated against the page, and an illegal candidate leaves the widget where it is
 * and turns the outline to the rejection colour.
 */

internal fun DikcizHomeActivity.updateWidgetResize(event: MotionEvent) {
    val activeResize = dragState.activeWidgetResize ?: return
    val gesture = dragState.activeWidgetResizeGesture ?: return
    val candidate = resizeCandidateCell(activeResize, gesture, event) ?: return
    if (candidate == activeResize.targetCell) {
        return
    }
    val page = homeConfiguration?.selectedPage() ?: return
    val placement = DikcizGridLayoutEngine.resizeCandidate(
        grid = nativeGrid(),
        occupied = page.occupiedCells(),
        current = activeResize.initialCell,
        target = candidate,
    )
    if (placement is DikcizGridPlacement.Rejected) {
        setWidgetResizeRejected(activeResize, true)
        dikcizLogger.debug(
            EVENT_WIDGET_RESIZE_REJECTED,
            mapOf(
                FIELD_REASON to placement.failure.persistedValue,
                FIELD_WIDGET_ID to activeResize.widgetID,
            ),
        )
        return
    }
    setWidgetResizeRejected(activeResize, false)
    activeResize.targetCell = candidate
    activeResize.hasChanged = candidate != activeResize.initialCell
    applyWidgetCell(activeResize.widgetView, candidate)
    dikcizLogger.debug(
        EVENT_WIDGET_RESIZE_POINTER_UPDATED,
        mapOf(
            FIELD_COLUMN_SPAN to candidate.columnSpan,
            FIELD_RESIZE_HANDLE to gesture.handle.semanticSuffix,
            FIELD_ROW_SPAN to candidate.rowSpan,
            FIELD_WIDGET_ID to activeResize.widgetID,
        ),
    )
}

internal fun DikcizHomeActivity.resizeCandidateCell(
    activeResize: ActiveWidgetResize,
    gesture: WidgetResizeGesture,
    event: MotionEvent,
): DikcizGridRectangle? {
    val containerBounds = Rect()
    if (!widgetContainer.getGlobalVisibleRect(containerBounds)) {
        return null
    }
    val (pointerColumn, pointerRow) = widgetContainer.cellAt(
        (event.rawX - containerBounds.left).roundToInt(),
        (event.rawY - containerBounds.top).roundToInt(),
    )
    val current = activeResize.targetCell
    var column = current.column
    var endColumn = current.endColumn
    when (gesture.handle.horizontalDirection) {
        ResizeDirection.Negative -> column = pointerColumn.coerceIn(
            FIRST_CELL_INDEX,
            endColumn - DikcizGridRectangle.MINIMUM_SPAN,
        )

        ResizeDirection.Positive -> endColumn = (pointerColumn + NEXT_CELL_EDGE).coerceIn(
            column + DikcizGridRectangle.MINIMUM_SPAN,
            nativeGrid().columns,
        )

        ResizeDirection.None -> Unit
    }
    var row = current.row
    var endRow = current.endRow
    when (gesture.handle.verticalDirection) {
        ResizeDirection.Negative -> row = pointerRow.coerceIn(
            FIRST_CELL_INDEX,
            endRow - DikcizGridRectangle.MINIMUM_SPAN,
        )

        ResizeDirection.Positive -> endRow = (pointerRow + NEXT_CELL_EDGE).coerceIn(
            row + DikcizGridRectangle.MINIMUM_SPAN,
            nativeGrid().rows,
        )

        ResizeDirection.None -> Unit
    }
    return DikcizGridRectangle(
        column = column,
        row = row,
        columnSpan = endColumn - column,
        rowSpan = endRow - row,
    )
}

internal fun DikcizHomeActivity.setWidgetResizeRejected(activeResize: ActiveWidgetResize, isRejected: Boolean) {
    val overlay = (activeResize.widgetView as? DikcizWidgetFrameLayout)?.resizeOverlay
    (overlay as? WidgetResizeSelectionDrawable)?.isRejected = isRejected
}

/** Re-lays the widget onto a cell without persisting anything. */
internal fun DikcizHomeActivity.applyWidgetCell(widgetView: View, cell: DikcizGridRectangle) {
    val layoutParams = widgetView.layoutParams as? DikcizPageGridLayout.LayoutParams ?: return
    layoutParams.cell = cell
    widgetView.layoutParams = layoutParams
    updateProviderWidgetHostHeight(
        widgetView = widgetView,
        heightPixels = widgetContainer.cellBounds(cell).height,
    )
}

internal fun DikcizHomeActivity.finishWidgetResizeWhenTouchedOutside(event: MotionEvent): Boolean {
    val activeResize = dragState.activeWidgetResize ?: return false
    if (isTouchInsideView(event, activeResize.widgetView)) {
        return false
    }
    finishWidgetResize(activeResize)
    return true
}

internal fun DikcizHomeActivity.isTouchInsideView(event: MotionEvent, view: View): Boolean {
    val bounds = Rect()
    if (!view.getGlobalVisibleRect(bounds)) {
        return false
    }
    return event.rawX >= bounds.left && event.rawX < bounds.right &&
        event.rawY >= bounds.top && event.rawY < bounds.bottom
}

internal fun DikcizHomeActivity.endResizeSession() {
    dragState.resizeTicket?.let(dragState.session::end)
    dragState.resizeTicket = null
}

internal fun DikcizHomeActivity.clearWidgetResizeState() {
    endResizeSession()
    val activeResize = dragState.activeWidgetResize ?: return
    setWidgetTouchInterceptionBlocked(activeResize.widgetView, false)
    activeResize.widgetView.elevation = NO_ELEVATION
    (activeResize.widgetView as? DikcizWidgetFrameLayout)?.resizeOverlay = null
    dragState.activeWidgetResize = null
    dragState.activeWidgetResizeGesture = null
    widgetContainer.isGridGuideVisible = false
    setWidgetMoveGestureZoneInteractive(activeResize.widgetID, true)
    setWidgetResizeFillControlsVisible(activeResize.widgetID, activeResize.widgetView, false)
    activeResize.widgetView.background = activeResize.initialBackground
    val widget = homeConfiguration?.pages?.asSequence()
        ?.flatMap { it.widgets.asSequence() }?.firstOrNull { it.id == activeResize.widgetID }
    if (widget != null) {
        (activeResize.widgetView.layoutParams as DikcizPageGridLayout.LayoutParams).cell = widget.cell
        activeResize.widgetView.requestLayout()
    }
}

internal fun DikcizHomeActivity.finishWidgetResize(activeResize: ActiveWidgetResize) {
    if (dragState.activeWidgetResize?.widgetID != activeResize.widgetID) {
        return
    }
    clearWidgetResizeState()
    if (!activeResize.hasChanged) {
        dikcizLogger.debug(
            EVENT_WIDGET_RESIZE_CANCELLED,
            mapOf(FIELD_WIDGET_ID to activeResize.widgetID),
        )
        publishAutomationUIRendered()
        return
    }
    val resizedCell = activeResize.targetCell
    if (!updateSelectedPage { page ->
            page.replaceWidget(activeResize.widgetID) { currentWidget ->
                currentWidget.withCell(resizedCell)
            }
        }
    ) {
        dikcizLogger.warn(
            EVENT_WIDGET_RESIZE_SAVE_REJECTED,
            mapOf(FIELD_WIDGET_ID to activeResize.widgetID),
        )
        publishAutomationUIRendered()
        return
    }
    dikcizLogger.info(
        EVENT_WIDGET_RESIZED,
        mapOf(
            FIELD_COLUMN_SPAN to resizedCell.columnSpan,
            FIELD_ROW_SPAN to resizedCell.rowSpan,
            FIELD_WIDGET_ID to activeResize.widgetID,
        ),
    )
    publishAutomationUIRendered()
}

internal fun DikcizHomeActivity.setWidgetResizeFillControlsVisible(
    widgetID: String,
    widgetView: View,
    isVisible: Boolean,
) {
    WidgetResizeFillAxis.entries.forEach { axis ->
        val control = widgetView.findViewWithTag<Button>(axis.viewTag) ?: return@forEach
        control.visibility = if (isVisible) View.VISIBLE else View.GONE
        val semanticID = resizeFillSemanticID(widgetID, axis)
        if (isVisible) {
            registerAutomationView(semanticID, control)
        } else {
            automationViews.remove(semanticID)
        }
    }
}

/** Grows the widget to the full grid extent on one axis, when that stays legal. */
internal fun DikcizHomeActivity.fillWidgetResize(
    widgetID: String,
    widgetView: View,
    axis: WidgetResizeFillAxis,
) {
    val activeResize = dragState.activeWidgetResize
    if (
        activeResize?.widgetID != widgetID ||
        activeResize.widgetView !== widgetView
    ) {
        return
    }
    val grid = nativeGrid()
    val current = activeResize.targetCell
    val filled = when (axis) {
        WidgetResizeFillAxis.Width -> current.copy(
            column = FIRST_CELL_INDEX,
            columnSpan = grid.columns,
        )

        WidgetResizeFillAxis.Height -> current.copy(
            row = FIRST_CELL_INDEX,
            rowSpan = grid.rows,
        )
    }
    val page = homeConfiguration?.selectedPage() ?: return
    val placement = DikcizGridLayoutEngine.resizeCandidate(
        grid = grid,
        occupied = page.occupiedCells(),
        current = activeResize.initialCell,
        target = filled,
    )
    if (placement is DikcizGridPlacement.Rejected) {
        setWidgetResizeRejected(activeResize, true)
        dikcizLogger.warn(
            EVENT_WIDGET_RESIZE_REJECTED,
            mapOf(
                FIELD_REASON to placement.failure.persistedValue,
                FIELD_RESIZE_FILL_AXIS to axis.persistedValue,
                FIELD_WIDGET_ID to widgetID,
            ),
        )
        showGridFailureMessage(placement.failure)
        return
    }
    setWidgetResizeRejected(activeResize, false)
    activeResize.targetCell = filled
    activeResize.hasChanged = true
    applyWidgetCell(widgetView, filled)
    dikcizLogger.info(
        EVENT_WIDGET_RESIZE_FILLED,
        mapOf(
            FIELD_RESIZE_FILL_AXIS to axis.persistedValue,
            FIELD_WIDGET_ID to widgetID,
        ),
    )
}

/**
 * The span a new item asks for, bounded by the current grid. Insertion resolves the
 * real anchor, so the returned column and row are placeholders only.
 */

internal fun DikcizHomeActivity.createWidgetResizeOverlay(
    widget: HomeWidget,
    resizeHandles: Set<WidgetResizeHandle>,
): Drawable {
    val frameStyle = dikcizStyleRenderer.resolveWidgetFrameStyle(
        style = selectedWidgetStyle(widget),
        isEnabled = widget.enabled,
        defaultCornerRadiusPixels = densityPixels(WIDGET_CORNER_RADIUS_DP).toFloat(),
    )
    return WidgetResizeSelectionDrawable(
        cornerRadiusPixels = frameStyle.cornerRadiusPixels,
        outlineWidthPixels = densityPixels(WIDGET_RESIZE_OUTLINE_WIDTH_DP).toFloat(),
        pointRadiusPixels = densityPixels(WIDGET_RESIZE_POINT_RADIUS_DP).toFloat(),
        pointColor = getColor(R.color.dikciz_resize_point),
        rejectedColor = getColor(R.color.dikciz_resize_rejected),
        resizeHandles = resizeHandles,
    )
}
