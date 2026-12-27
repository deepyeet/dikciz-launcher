package org.fossify.home.dikciz

// PL-6.4 widget resize controller:
// - ONE frame moves with every step (ResizeFrameOverlayView)
// - Live "3 × 2" cell size label
// - One step = one UiHaptic.Step buzz (kit haptics)
// - Each lift saved = one Undo step (DR-2); cancel reverts unchanged (DR-1)
// - Widget min/max/allowed directions honoured (AppWidgetProviderInfo + lattice)
// - Two fill buttons OUTSIDE widget content
// - App icons and folders resize only in placement steps (columns stay in line)

import android.graphics.Rect
import android.os.Build
import android.view.MotionEvent
import android.view.View
import kotlin.math.roundToInt
import org.fossify.home.R
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_RESIZED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_RESIZE_CANCELLED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_RESIZE_FILLED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_RESIZE_HANDLE_SELECTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_RESIZE_POINTER_UPDATED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_RESIZE_REJECTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_RESIZE_SAVE_REJECTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_RESIZE_STARTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_COLUMN_SPAN
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_REASON
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_RESIZE_FILL_AXIS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_RESIZE_HANDLE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_ROW_SPAN
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_WIDGET_ID
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.NO_ELEVATION
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.WIDGET_RESIZE_ELEVATION_DP
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.WIDGET_RESIZE_POINT_RADIUS_DP
import org.fossify.home.dikciz.DikcizHomeActivity.WidgetResizeFillAxis
import org.fossify.home.dikciz.ui.UiHaptic
import org.fossify.home.dikciz.ui.UiHaptics

/** Resolves PL-6.4 resize constraints (min/max/axes/lattice steps) for [widget]. */
internal fun DikcizHomeActivity.resizeConstraintsFor(
    widget: HomeWidget,
): WidgetResizeConstraints {
    val grid = nativeGrid()
    return when (widget) {
        is AppHomeWidget, is AppGroupHomeWidget ->
            DikcizResizeGeometry.constraintsForAppOrFolder(grid)
        is ProviderHomeWidget -> {
            val info = providerInfoFor(widget)
            if (info == null) {
                WidgetResizeConstraints(
                    maxColumnSpan = grid.columns,
                    maxRowSpan = grid.rows,
                )
            } else {
                val density = resources.displayMetrics.density
                val oneCell = widgetContainer.cellBounds(
                    DikcizGridRectangle(0, 0, 1, 1),
                )
                val cellWidthDp = (oneCell.width / density).takeIf { it > 0f } ?: 48f
                val cellHeightDp = (oneCell.height / density).takeIf { it > 0f } ?: 48f
                val minW = (info.minResizeWidth / density).roundToInt()
                val minH = (info.minResizeHeight / density).roundToInt()
                val maxW = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    (info.maxResizeWidth / density).roundToInt()
                } else {
                    0
                }
                val maxH = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    (info.maxResizeHeight / density).roundToInt()
                } else {
                    0
                }
                DikcizResizeGeometry.constraintsForProviderWidget(
                    resizeMode = info.resizeMode,
                    minResizeWidthDp = minW,
                    minResizeHeightDp = minH,
                    maxResizeWidthDp = maxW,
                    maxResizeHeightDp = maxH,
                    cellWidthDp = cellWidthDp,
                    cellHeightDp = cellHeightDp,
                    grid = grid,
                )
            }
        }
        else -> WidgetResizeConstraints(
            maxColumnSpan = grid.columns,
            maxRowSpan = grid.rows,
        )
    }
}

internal fun DikcizHomeActivity.beginWidgetResize(
    widget: HomeWidget,
    widgetView: View,
    resizeHandles: Set<WidgetResizeHandle>? = null,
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
    val constraints = resizeConstraintsFor(widget)
    val allowedHandles = resizeHandles ?: DikcizResizeGeometry.allowedHandles(constraints)
    if (allowedHandles.isEmpty()) {
        UiHaptics.perform(widgetView, UiHaptic.Refused)
        DikcizMessages.show(this, R.string.dikciz_resize_cannot_resize)
    }
    dragState.activeWidgetResize = ActiveWidgetResize(
        widgetID = widget.id,
        widgetView = widgetView,
        initialBackground = widgetView.background,
        isWidgetEnabled = widget.enabled,
        resizeHandles = allowedHandles,
        constraints = constraints,
        initialCell = widget.cell,
        targetCell = widget.cell,
    )
    widgetView.elevation = densityPixels(WIDGET_RESIZE_ELEVATION_DP).toFloat()
    widgetContainer.isGridGuideVisible = true
    setWidgetMoveGestureZoneInteractive(widget.id, false)
    widgetView.background = createWidgetBackground(
        isEnabled = widget.enabled,
        style = selectedWidgetStyle(widget),
    )
    // PL-6.4: single moving frame in overlay (no duplicate WidgetResizeSelectionDrawable).
    (widgetView as? DikcizWidgetFrameLayout)?.resizeOverlay = null
    showResizeFrameOverlay(widget, widgetView, constraints)
    dikcizLogger.debug(
        EVENT_WIDGET_RESIZE_STARTED,
        mapOf(FIELD_WIDGET_ID to widget.id),
    )
    refreshSystemBackCallback()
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
            // Cancelled grab reverts to its start cell; nothing is saved (DR-1).
            val hadActiveGesture = dragState.activeWidgetResizeGesture != null
            cancelWidgetResizeGesture()
            setWidgetTouchInterceptionBlocked(widgetView, false)
            return hadActiveGesture
        }

        MotionEvent.ACTION_UP -> {
            val gesture = dragState.activeWidgetResizeGesture
            val hadActiveGesture = gesture != null
            dragState.activeWidgetResizeGesture = null
            endResizeSession()
            setWidgetTouchInterceptionBlocked(widgetView, false)
            // PL-6.4: each lift saves as one Undo step (DR-2) while keeping frame open.
            if (gesture != null && activeResize.targetCell != gesture.startCell) {
                commitWidgetResizeStep(activeResize)
            } else {
                setWidgetResizeRejected(activeResize, false)
            }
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
    if (dragState.resizeFrameView?.isTouchOnFillButton(event.rawX, event.rawY) == true) {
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
    if (dragState.resizeFrameView?.isTouchOnFillButton(event.rawX, event.rawY) == true) {
        return false
    }
    if (!isTouchInsideView(event, activeResize.widgetView)) {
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
    if (handle !in activeResize.resizeHandles) return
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
    UiHaptics.perform(activeResize.widgetView, UiHaptic.DragBegins)
    dikcizLogger.debug(
        EVENT_WIDGET_RESIZE_HANDLE_SELECTED,
        mapOf(
            FIELD_RESIZE_HANDLE to handle.semanticSuffix,
            FIELD_WIDGET_ID to activeResize.widgetID,
        ),
    )
}

/**
 * Ends the current resize grab as a cancel: preview and single frame
 * revert to the grab's start cell and nothing from this grab is saved (DR-1).
 */
internal fun DikcizHomeActivity.cancelWidgetResizeGesture() {
    val gesture = dragState.activeWidgetResizeGesture
    dragState.activeWidgetResizeGesture = null
    endResizeSession()
    val activeResize = dragState.activeWidgetResize ?: return
    val startCell = gesture?.startCell ?: return
    if (activeResize.targetCell != startCell) {
        activeResize.targetCell = startCell
        activeResize.hasChanged = startCell != activeResize.initialCell
        applyWidgetCell(activeResize.widgetView, startCell)
    }
    setWidgetResizeRejected(activeResize, false)
    updateResizeFrameOverlay(activeResize.targetCell, activeResize.widgetView, rejected = false)
}

/**
 * Snaps the resize to whole cells (or placement steps for apps/folders),
 * moves the ONE frame + "3 × 2" badge on every step, and buzzes once per step.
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
        val wasRejected = activeResize.isRejected
        setWidgetResizeRejected(activeResize, true)
        if (!wasRejected) {
            UiHaptics.perform(activeResize.widgetView, UiHaptic.LimitReached)
        }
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
    updateResizeFrameOverlay(candidate, activeResize.widgetView, rejected = false)
    // PL-6.4: one step = one buzz (kit haptics).
    UiHaptics.perform(activeResize.widgetView, UiHaptic.Step)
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
    return DikcizResizeGeometry.resizedCellFromPointer(
        current = activeResize.targetCell,
        handle = gesture.handle,
        pointerColumn = pointerColumn,
        pointerRow = pointerRow,
        grid = nativeGrid(),
        constraints = activeResize.constraints,
    )
}

internal fun DikcizHomeActivity.setWidgetResizeRejected(activeResize: ActiveWidgetResize, isRejected: Boolean) {
    activeResize.isRejected = isRejected
    dragState.resizeFrameView?.isRejected = isRejected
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

/**
 * PL-6.4: persists one resize lift (or fill tap) as exactly ONE Undo step (DR-2),
 * keeping the resize frame open at the newly saved cell for further adjustments.
 */
internal fun DikcizHomeActivity.commitWidgetResizeStep(
    activeResize: ActiveWidgetResize,
): Boolean {
    val resizedCell = activeResize.targetCell
    if (resizedCell == activeResize.initialCell) {
        activeResize.hasChanged = false
        return true
    }
    val saved = updateSelectedPage { page ->
        page.replaceWidget(activeResize.widgetID) { currentWidget ->
            currentWidget.withCell(resizedCell)
        }
    }
    if (!saved) {
        activeResize.targetCell = activeResize.initialCell
        activeResize.hasChanged = false
        applyWidgetCell(activeResize.widgetView, activeResize.initialCell)
        updateResizeFrameOverlay(activeResize.initialCell, activeResize.widgetView, rejected = false)
        UiHaptics.perform(activeResize.widgetView, UiHaptic.Refused)
        dikcizLogger.warn(
            EVENT_WIDGET_RESIZE_SAVE_REJECTED,
            mapOf(FIELD_WIDGET_ID to activeResize.widgetID),
        )
        return false
    }
    activeResize.initialCell = resizedCell
    activeResize.hasChanged = false
    setWidgetResizeRejected(activeResize, false)
    updateResizeFrameOverlay(resizedCell, activeResize.widgetView, rejected = false)
    UiHaptics.perform(activeResize.widgetView, UiHaptic.Done)
    dikcizLogger.info(
        EVENT_WIDGET_RESIZED,
        mapOf(
            FIELD_COLUMN_SPAN to resizedCell.columnSpan,
            FIELD_ROW_SPAN to resizedCell.rowSpan,
            FIELD_WIDGET_ID to activeResize.widgetID,
        ),
    )
    publishAutomationUIRendered()
    return true
}

internal fun DikcizHomeActivity.finishWidgetResizeWhenTouchedOutside(event: MotionEvent): Boolean {
    val activeResize = dragState.activeWidgetResize ?: return false
    if (dragState.resizeFrameView?.isTouchOnFillButton(event.rawX, event.rawY) == true) {
        return false
    }
    val frame = dragState.resizeFrameView?.frameOutlineView
    if (frame != null && rawPointInsideView(frame, event.rawX, event.rawY)) {
        return false
    }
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
    hideResizeFrameOverlay()
    val activeResize = dragState.activeWidgetResize ?: return
    setWidgetTouchInterceptionBlocked(activeResize.widgetView, false)
    activeResize.widgetView.elevation = NO_ELEVATION
    (activeResize.widgetView as? DikcizWidgetFrameLayout)?.resizeOverlay = null
    dragState.activeWidgetResize = null
    dragState.activeWidgetResizeGesture = null
    widgetContainer.isGridGuideVisible = false
    setWidgetMoveGestureZoneInteractive(activeResize.widgetID, true)
    activeResize.widgetView.background = activeResize.initialBackground
    val widget = homeConfiguration?.pages?.asSequence()
        ?.flatMap { it.widgets.asSequence() }?.firstOrNull { it.id == activeResize.widgetID }
    if (widget != null) {
        (activeResize.widgetView.layoutParams as DikcizPageGridLayout.LayoutParams).cell = widget.cell
        activeResize.widgetView.requestLayout()
    }
    refreshSystemBackCallback()
}

internal fun DikcizHomeActivity.finishWidgetResize(activeResize: ActiveWidgetResize) {
    if (dragState.activeWidgetResize?.widgetID != activeResize.widgetID) {
        return
    }
    val hasUncommitted = activeResize.hasChanged && activeResize.targetCell != activeResize.initialCell
    val resizedCell = activeResize.targetCell
    clearWidgetResizeState()
    if (!hasUncommitted) {
        dikcizLogger.debug(
            EVENT_WIDGET_RESIZE_CANCELLED,
            mapOf(FIELD_WIDGET_ID to activeResize.widgetID),
        )
        publishAutomationUIRendered()
        return
    }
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

/** Grows the widget to the full allowed grid extent on one axis; saves as one Undo step. */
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
    val fillAxis = when (axis) {
        WidgetResizeFillAxis.Width -> DikcizResizeFillAxis.Width
        WidgetResizeFillAxis.Height -> DikcizResizeFillAxis.Height
    }
    val filled = DikcizResizeGeometry.filledCell(
        current = current,
        axis = fillAxis,
        grid = grid,
        constraints = activeResize.constraints,
    )
    val page = homeConfiguration?.selectedPage() ?: return
    val placement = DikcizGridLayoutEngine.resizeCandidate(
        grid = grid,
        occupied = page.occupiedCells(),
        current = activeResize.initialCell,
        target = filled,
    )
    if (placement is DikcizGridPlacement.Rejected) {
        setWidgetResizeRejected(activeResize, true)
        UiHaptics.perform(widgetView, UiHaptic.Refused)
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
    activeResize.hasChanged = filled != activeResize.initialCell
    applyWidgetCell(widgetView, filled)
    updateResizeFrameOverlay(filled, widgetView, rejected = false)
    commitWidgetResizeStep(activeResize)
    dikcizLogger.info(
        EVENT_WIDGET_RESIZE_FILLED,
        mapOf(
            FIELD_RESIZE_FILL_AXIS to axis.persistedValue,
            FIELD_WIDGET_ID to widgetID,
        ),
    )
}
