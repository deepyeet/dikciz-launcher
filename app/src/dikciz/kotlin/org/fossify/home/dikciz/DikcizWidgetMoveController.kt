package org.fossify.home.dikciz

// Widget move/drag code extracted from DikcizHomeActivity (P2.3-T2).
// Mechanical move: bodies verbatim, receiver is the Activity; no behavior change.
// Drag state lives in DikcizDragState (activity.dragState).

import android.annotation.SuppressLint
import android.content.ComponentName
import android.graphics.Rect
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.view.doOnLayout
import kotlin.math.roundToInt
import org.fossify.home.R
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_APP_GROUP_CREATED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_APP_GROUP_MEMBER_ADDED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_APP_GROUP_MEMBER_MOVED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_CONFIGURATION_SAVE_FAILED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_CELLS_SWAPPED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_MOVED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_MOVE_CANCELLED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_MOVE_REJECTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_MOVE_STARTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_APP_GROUP_MEMBER_COUNT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_COLUMN
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_ERROR_CLASS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_ERROR_SUMMARY
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_REASON
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_ROW
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_TARGET_WIDGET_ID
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_WIDGET_ID
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIRST_CELL_INDEX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.NO_ELEVATION
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.NO_PADDING
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.NO_SCALE_CHANGE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.NO_TRANSLATION_X
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.NO_TRANSLATION_Y
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.REASON_MOVE_TARGET_UNAVAILABLE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.REASON_WIDGET_NOT_TOP_LEVEL
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SCREEN_LOCATION_VALUES
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SCREEN_LOCATION_X
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SCREEN_LOCATION_Y
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.WIDGET_COMBINE_TARGET_SCALE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.WIDGET_FEEDBACK_DURATION_MILLISECONDS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.WIDGET_MOVE_ELEVATION_DP
import org.fossify.home.dikciz.ui.uiRowFeedbackDrawable

// Tap/long-press stay native (performClick via the click
// listeners); the touch listener only adds drag pickup.
@SuppressLint("ClickableViewAccessibility")
internal fun DikcizHomeActivity.createWidgetMoveGestureZone(
    widget: HomeWidget,
    widgetView: View,
    isFullTile: Boolean,
    onTap: (() -> Unit)?,
): View {
    // The top-edge zone overlays content-owned widgets, so it
    // can cover the top sliver of a bundled widget's declared
    // gesture region (the letter-pad Aa button sits 16px
    // from the card top). A touch starting in that region is
    // the widget's: neither the touch listener nor
    // onTouchEvent may consume it, or the hold becomes a
    // pending move / long-press edit instead of letter input
    // and the swipe never reaches the widget.
    fun startsInGestureRegion(event: MotionEvent): Boolean =
        event.actionMasked == MotionEvent.ACTION_DOWN &&
            widgetView.findHtmlWidgetView()
                ?.isGestureRegionStart(event.rawX, event.rawY) == true
    return object : View(this) {
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (startsInGestureRegion(event)) return false
            return super.onTouchEvent(event)
        }
    }.apply {
        layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            if (isFullTile) {
                FrameLayout.LayoutParams.MATCH_PARENT
            } else {
                densityPixels(WIDGET_TOP_EDGE_MOVE_GESTURE_HEIGHT_DP)
            },
            Gravity.TOP or Gravity.START,
        )
        contentDescription = getString(
            R.string.dikciz_widget_move_handle_description,
            widget.title,
        )
        isClickable = true
        isLongClickable = true
        background = uiRowFeedbackDrawable()
        setOnLongClickListener {
            when (widget) {
                is AppHomeWidget ->
                    showHomeTileAppMenu(widget, widgetView)
                is AppGroupHomeWidget ->
                    showFolderMenu(widget, widgetView)
                else -> showWidgetEditActions(widget, widgetView)
            }
            true
        }
        if (onTap != null) {
            setOnClickListener { onTap() }
        }
        setOnTouchListener { view, event ->
            if (startsInGestureRegion(event)) {
                false
            } else {
                handleWidgetMoveTouch(
                    widget,
                    widgetView,
                    event,
                    isTopLevel = true,
                    pressTarget = view,
                    onTap = { view.performClick() },
                )
            }
        }
        registerAutomationView(moveHandleSemanticID(widget.id), this)
    }
}

internal fun DikcizHomeActivity.requiresHoldToMove(widget: HomeWidget): Boolean =
    widget is AppHomeWidget || widget is AppGroupHomeWidget

internal fun DikcizHomeActivity.handleWidgetMoveTouch(
    widget: HomeWidget,
    widgetView: View,
    event: MotionEvent,
    isTopLevel: Boolean,
    pressTarget: View = widgetView,
    onTap: (() -> Unit)? = null,
): Boolean {
    if (!isTopLevel || dragState.activeWidgetEdit != null || dragState.activeWidgetResize != null) {
        return false
    }
    when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
            setWidgetTouchInterceptionBlocked(widgetView, !requiresHoldToMove(widget))
            beginPendingWidgetMove(widget, widgetView, pressTarget, event, onTap)
            return true
        }

        MotionEvent.ACTION_MOVE -> {
            dragState.activeWidgetMove?.let { activeMove ->
                if (activeMove.widgetView === widgetView) {
                    updateWidgetMove(activeMove, event)
                    return true
                }
            }
            val pendingMove = dragState.pendingWidgetMove ?: return false
            if (pendingMove.widgetView !== widgetView) {
                return false
            }
            val deltaX = event.rawX - pendingMove.initialRawX
            val deltaY = event.rawY - pendingMove.initialRawY
            val touchSlop = ViewConfiguration.get(this).scaledTouchSlop.toFloat()
            if ((deltaX * deltaX) + (deltaY * deltaY) < touchSlop * touchSlop) {
                return true
            }
            if (requiresHoldToMove(widget) && !pendingMove.isMoveReady) {
                // Drifting past slop is not a cancelled tap: keep
                // the pending press so a release inside the tile
                // still launches/opens, and unblock interception
                // so a real page swipe can still steal the touch
                // (which arrives here as ACTION_CANCEL).
                pendingMove.hasMovedBeyondSlop = true
                setWidgetTouchInterceptionBlocked(widgetView, false)
                return false
            }
            val initialRawX = pendingMove.initialRawX
            val initialRawY = pendingMove.initialRawY
            // Hold+move: menu closes, drag begins (PL-2.2).
            dismissHoldMenu()
            appActionSheetController
                ?.dismissAll(restoreFocus = false)
            clearPendingWidgetMove(widgetView)
            widgetView.cancelLongPress()
            setWidgetTouchInterceptionBlocked(widgetView, true)
            if (!startWidgetMove(widget, widgetView, initialRawX, initialRawY)) {
                setWidgetTouchInterceptionBlocked(widgetView, false)
                return false
            }
            dragState.activeWidgetMove?.let { updateWidgetMove(it, event) }
            return true
        }

        MotionEvent.ACTION_UP -> {
            setWidgetTouchInterceptionBlocked(widgetView, false)
            dragState.activeWidgetMove?.let { activeMove ->
                if (activeMove.widgetView === widgetView) {
                    updateWidgetMove(activeMove, event)
                    finishWidgetMove(activeMove)
                    return true
                }
            }
            val pendingTap = dragState.pendingWidgetMove
            if (pendingTap?.widgetView === widgetView) {
                clearPendingWidgetMove(widgetView)
                if (pendingTap.isMoveReady) {
                    // Menu opened at hold time; lift arms it.
                    setHoldMenuFingerDown(false)
                } else if (
                    DikcizTapGesture.resolvesAsTap(
                        isMoveReady = pendingTap.isMoveReady,
                        isTapExpired = pendingTap.isTapExpired,
                        releasedInsideTile = releaseInsideWidget(
                            widgetView,
                            event,
                        ),
                    )
                ) {
                    pendingTap.onTap?.invoke()
                }
                return true
            }
        }

        MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
            setWidgetTouchInterceptionBlocked(widgetView, false)
            dragState.activeWidgetMove?.let { activeMove ->
                if (activeMove.widgetView === widgetView) {
                    cancelWidgetMove(activeMove)
                    return true
                }
            }
            if (dragState.pendingWidgetMove?.widgetView === widgetView) {
                if (dragState.pendingWidgetMove?.isMoveReady == true) {
                    dismissHoldMenu()
                    appActionSheetController
                        ?.dismissAll(restoreFocus = false)
                }
                clearPendingWidgetMove(widgetView)
                return true
            }
        }
    }
    return false
}

internal fun DikcizHomeActivity.routeWidgetMoveTouch(event: MotionEvent): Boolean {
    val activeMove = dragState.activeWidgetMove
    val pendingMove = dragState.pendingWidgetMove
    if (activeMove == null && pendingMove == null) {
        return false
    }
    val widgetID = activeMove?.widgetID ?: pendingMove?.widget?.id ?: return false
    // Cross-page drag (P2.3 review B1): after an edge page
    // turn the selected page is the target and the dragged
    // widget is not on it. Resolve the source from the page
    // the move started on, or MOVE/UP/CANCEL stop routing
    // to the move and the drop can never run.
    val configuration = homeConfiguration ?: return false
    val widget = configuration.pages
        .firstOrNull { it.id == dragState.homeMoveSourcePageID }
        ?.findWidget(widgetID)
        ?: configuration.selectedPage()?.findWidget(widgetID)
        ?: return false
    val widgetView = activeMove?.widgetView ?: pendingMove?.widgetView ?: return false
    return handleWidgetMoveTouch(widget, widgetView, event, true)
}

internal fun DikcizHomeActivity.beginPendingWidgetMove(
    widget: HomeWidget,
    widgetView: View,
    pressTarget: View,
    event: MotionEvent,
    onTap: (() -> Unit)?,
) {
    clearPendingWidgetMove()
    pressTarget.isPressed = true
    val longPressRunnable = Runnable {
        val pendingMove = dragState.pendingWidgetMove ?: return@Runnable
        if (pendingMove.widgetView !== widgetView) {
            return@Runnable
        }
        if (requiresHoldToMove(widget)) {
            if (pendingMove.hasMovedBeyondSlop) {
                // Held after drifting: neither a tap nor a pickup.
                pendingMove.isTapExpired = true
                pendingMove.pressTarget.isPressed = false
                return@Runnable
            }
            pendingMove.isMoveReady = true
            setWidgetTouchInterceptionBlocked(widgetView, true)
            widgetView.scaleX = WIDGET_PICKUP_SCALE
            widgetView.scaleY = WIDGET_PICKUP_SCALE
            widgetView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            // PL-2.2: menu opens at hold time, inert
            // until the lift; move closes it and drags.
            when (widget) {
                is AppHomeWidget -> showHomeTileAppMenu(
                    widget, widgetView, fingerDown = true,
                )
                is AppGroupHomeWidget -> showFolderMenu(
                    widget, widgetView, fingerDown = true,
                )
                else -> Unit
            }
            return@Runnable
        }
        clearPendingWidgetMove(widgetView)
        setWidgetTouchInterceptionBlocked(widgetView, false)
        showWidgetEditActions(widget, widgetView)
    }
    dragState.pendingWidgetMove = PendingWidgetMove(
        widget = widget,
        widgetView = widgetView,
        pressTarget = pressTarget,
        initialRawX = event.rawX,
        initialRawY = event.rawY,
        longPressRunnable = longPressRunnable,
        onTap = onTap,
    )
    mainHandler.postDelayed(longPressRunnable, ViewConfiguration.getLongPressTimeout().toLong())
}

internal fun DikcizHomeActivity.clearPendingWidgetMove(widgetView: View? = null) {
    val pendingMove = dragState.pendingWidgetMove ?: return
    if (widgetView != null && pendingMove.widgetView !== widgetView) {
        return
    }
    mainHandler.removeCallbacks(pendingMove.longPressRunnable)
    pendingMove.pressTarget.isPressed = false
    if (pendingMove.isMoveReady) {
        pendingMove.widgetView.scaleX = 1f
        pendingMove.widgetView.scaleY = 1f
    }
    dragState.pendingWidgetMove = null
}

internal fun DikcizHomeActivity.releaseInsideWidget(widgetView: View, event: MotionEvent): Boolean {
    val location = IntArray(2)
    widgetView.getLocationOnScreen(location)
    return DikcizTapGesture.releaseInsideTile(
        rawX = event.rawX,
        rawY = event.rawY,
        tileLeft = location[0],
        tileTop = location[1],
        tileWidth = widgetView.width,
        tileHeight = widgetView.height,
    )
}

internal fun DikcizHomeActivity.setWidgetTouchInterceptionBlocked(widgetView: View, isBlocked: Boolean) {
    widgetView.parent?.requestDisallowInterceptTouchEvent(isBlocked)
}

internal fun DikcizHomeActivity.startWidgetMove(
    requestedWidget: HomeWidget,
    view: View,
    initialRawX: Float,
    initialRawY: Float,
): Boolean {
    if (dragState.isWidgetDropPending) return false
    val page = homeConfiguration?.selectedPage() ?: return false
    val widget = page.findWidget(requestedWidget.id)
    if (widget == null) {
        dikcizLogger.warn(
            EVENT_WIDGET_MOVE_REJECTED,
            mapOf(
                FIELD_REASON to REASON_WIDGET_NOT_TOP_LEVEL,
                FIELD_WIDGET_ID to requestedWidget.id,
            ),
        )
        return false
    }
    if (view.width <= NO_PADDING || view.height <= NO_PADDING) {
        dikcizLogger.warn(
            EVENT_WIDGET_MOVE_REJECTED,
            mapOf(
                FIELD_REASON to REASON_MOVE_TARGET_UNAVAILABLE,
                FIELD_WIDGET_ID to widget.id,
            ),
        )
        return false
    }
    val ticket = dragState.session.tryBegin(DragOwner.HOME_ITEM, widget.id) {
        dragState.activeWidgetMove?.let(::cancelWidgetMove)
    } ?: return false
    dragState.homeMoveTicket = ticket
    view.animate().cancel()
    val bounds = widgetContainer.cellBounds(widget.cell)
    val viewLocation = IntArray(2)
    view.getLocationOnScreen(viewLocation)
    dragState.activeWidgetMove = ActiveWidgetMove(
        widgetID = widget.id,
        widgetView = view,
        initialCell = widget.cell,
        initialBounds = GridWidgetBounds(
            x = bounds.left,
            y = bounds.top,
            width = bounds.width,
            height = bounds.height,
        ),
        initialRawX = initialRawX,
        initialRawY = initialRawY,
        initialTranslationX = view.translationX,
        initialTranslationY = view.translationY,
        lastRawX = initialRawX,
        lastRawY = initialRawY,
        targetCell = widget.cell,
        grabOffsetX = initialRawX - viewLocation[0],
        grabOffsetY = initialRawY - viewLocation[1],
        previewPageID = page.id,
    )
    view.bringToFront()
    view.elevation = densityPixels(WIDGET_MOVE_ELEVATION_DP).toFloat()
    view.scaleX = dragLiftScale()
    view.scaleY = dragLiftScale()
    widgetContainer.isGridGuideVisible = true
    widgetContainer.dropPreviewCell = widget.cell
    dragState.homeMoveSourcePageID = page.id
    dragState.homeMoveEdgeTracker = DikcizEdgeHoverTracker(dragTuning())
    showDragTopTargets(
        if (widget is AppHomeWidget) {
            val application = launchableAppForTile(widget)
            if (application != null) {
                dragTopTargetsFor(
                    application, includeRemove = true,
                )
            } else {
                listOf(DropTopTarget.Remove)
            }
        } else {
            listOf(DropTopTarget.Remove)
        },
    )
    dikcizLogger.info(
        EVENT_WIDGET_MOVE_STARTED,
        mapOf(FIELD_WIDGET_ID to widget.id),
    )
    return true
}

internal fun DikcizHomeActivity.updateWidgetMove(activeMove: ActiveWidgetMove, event: MotionEvent) {
    updateWidgetMove(activeMove, event.rawX, event.rawY)
}

internal fun DikcizHomeActivity.updateWidgetMove(
    activeMove: ActiveWidgetMove,
    rawX: Float,
    rawY: Float,
) {
    activeMove.lastRawX = rawX
    activeMove.lastRawY = rawY
    if (activeMove.inOverlay) {
        // Overlay copy (cross-page): position by raw finger
        // coordinates against the home root, keeping the
        // pickup grab offset inside the view.
        val root = findViewById<FrameLayout>(R.id.dikciz_home_root)
        if (root != null) {
            val location = IntArray(2)
            root.getLocationOnScreen(location)
            activeMove.widgetView.translationX =
                rawX - location[0] - activeMove.grabOffsetX -
                activeMove.widgetView.left
            activeMove.widgetView.translationY =
                rawY - location[1] - activeMove.grabOffsetY -
                activeMove.widgetView.top
        }
    } else {
        activeMove.widgetView.translationX = activeMove.initialTranslationX + rawX - activeMove.initialRawX
        activeMove.widgetView.translationY = activeMove.initialTranslationY + rawY - activeMove.initialRawY
    }
    updateDragTopTarget(rawX, rawY)
    dragState.homeMoveEdgeTracker?.let { tracker ->
        dragEdgePageTurn(
            tracker, rawX,
            android.os.SystemClock.elapsedRealtime(),
        )
    }
    updateWidgetMove(activeMove)
}

/**
 * Updates the landing cell while the dragged view follows the pointer independently.
 * A collision preserves the last legal placement.
 */

internal fun DikcizHomeActivity.updateWidgetMove(activeMove: ActiveWidgetMove) {
    val page = homeConfiguration?.selectedPage() ?: return
    // A merge or a trade is aimed with the finger, so the tile under the
    // pointer decides them. Plain placement still follows the widget's own
    // top left, which is what positions a large widget predictably.
    val pointer = pointerCell(activeMove)
    if (showWidgetCombinePreview(activeMove, page, pointer)) {
        return
    }
    clearWidgetCombinePreview(activeMove)
    if (showWidgetSwapPreview(activeMove, page, pointer)) {
        return
    }
    clearWidgetSwapPreview(activeMove)
    val candidate = moveCandidateCell(activeMove)
    // A page turn re-evaluates even when the candidate cell
    // is unchanged: the same cell may be free on the source
    // page and occupied on the target (P2.3 review B1).
    if (candidate == activeMove.targetCell &&
        activeMove.targetFailure == null &&
        activeMove.previewPageID == page.id
    ) {
        return
    }
    activeMove.previewPageID = page.id
    val samePage = page.id == dragState.homeMoveSourcePageID
    val placement = if (samePage) {
        DikcizGridLayoutEngine.moveCandidate(
            grid = nativeGrid(),
            occupied = page.occupiedCells(),
            current = activeMove.initialCell,
            target = candidate,
        )
    } else {
        // Cross-page: every widget on the target page is an
        // obstacle, including one sitting exactly on the
        // source cell rectangle (moveCandidate would filter
        // it out as "itself").
        DikcizGridLayoutEngine.place(
            grid = nativeGrid(),
            occupied = page.occupiedCells(),
            requested = candidate,
        )
    }
    if (placement is DikcizGridPlacement.Rejected) {
        activeMove.targetFailure = placement.failure
        setWidgetMoveRejected(activeMove, true)
        return
    }
    activeMove.targetFailure = null
    setWidgetMoveRejected(activeMove, false)
    activeMove.targetCell = candidate
    applyWidgetMovePreview(activeMove)
}

/**
 * Shows the target swelling while the pointer sits on a tile it would join.
 *
 * A merge lands on an occupied cell, which the grid otherwise refuses, so
 * without this the tile would wear the refusal styling right up until the
 * drop quietly made a group instead.
 */

/** Returns a merge target to its own size once the pointer leaves it. */
internal fun DikcizHomeActivity.clearWidgetCombinePreview(activeMove: ActiveWidgetMove) {
    restoreWidgetCombineScale(activeMove)
    activeMove.combineHoverTargetID = null
    activeMove.combineTargetID = null
    activeMove.combineTargetView = null
}

/** The dragged widget, resolved from its source page. */
internal fun DikcizHomeActivity.homeMoveSourceWidget(
    activeMove: ActiveWidgetMove,
): HomeWidget? {
    val configuration = homeConfiguration ?: return null
    return configuration.pages
        .firstOrNull { it.id == dragState.homeMoveSourcePageID }
        ?.findWidget(activeMove.widgetID)
        ?: configuration.selectedPage()?.findWidget(activeMove.widgetID)
}

/**
 * Shrinks the merge target back without forgetting it.
 *
 * The drop reads the target the drag was previewing, so ending the gesture
 * has to undo the swelling while the offer itself survives long enough to
 * be saved.
 */

internal fun DikcizHomeActivity.restoreWidgetCombineScale(activeMove: ActiveWidgetMove) {
    activeMove.combineHoverRunnable?.let(mainHandler::removeCallbacks)
    activeMove.combineHoverRunnable = null
    val targetID = activeMove.combineHoverTargetID ?: return
    // Identity first: after a page turn the target's
    // semantic ID may not resolve on the selected page.
    val targetView = activeMove.combineTargetView
        ?: automationViews[widgetSemanticID(targetID)]
    targetView?.apply {
        animate().cancel()
        scaleX = NO_SCALE_CHANGE
        scaleY = NO_SCALE_CHANGE
    }
}

/**
 * Offers a cell trade while the pointer sits on a widget this one can swap with.
 *
 * Both tiles move immediately so the trade is visible before the finger
 * lifts. Returns true while the offer stands, which keeps the ordinary
 * collision refusal from firing on a cell that is deliberately occupied.
 */

/** Sends a swap partner back to its own cell once the pointer leaves it. */
internal fun DikcizHomeActivity.clearWidgetSwapPreview(activeMove: ActiveWidgetMove) {
    val partnerID = activeMove.swapPartnerID ?: return
    activeMove.swapPartnerID = null
    val partnerView = activeMove.swapPartnerView
        ?: automationViews[widgetSemanticID(partnerID)]
    activeMove.swapPartnerView = null
    partnerView?.animate()
        ?.translationX(NO_TRANSLATION_X)?.translationY(NO_TRANSLATION_Y)
        ?.setDuration(WIDGET_FEEDBACK_DURATION_MILLISECONDS)?.start()
}

internal fun DikcizHomeActivity.translateWidgetToCell(
    widgetID: String,
    fromCell: DikcizGridRectangle,
    toCell: DikcizGridRectangle,
) {
    val view = automationViews[widgetSemanticID(widgetID)] ?: return
    val from = widgetContainer.cellBounds(fromCell)
    val to = widgetContainer.cellBounds(toCell)
    view.animate()
        .translationX((to.left - from.left).toFloat())
        .translationY((to.top - from.top).toFloat())
        .setDuration(WIDGET_FEEDBACK_DURATION_MILLISECONDS)
        .setInterpolator(DecelerateInterpolator())
        .start()
}

/** The grid cell the dragging finger is currently over. */
internal fun DikcizHomeActivity.pointerCell(activeMove: ActiveWidgetMove): Pair<Int, Int> {
    val location = IntArray(SCREEN_LOCATION_VALUES)
    widgetContainer.getLocationOnScreen(location)
    return widgetContainer.cellAt(
        activeMove.lastRawX.roundToInt() - location[SCREEN_LOCATION_X],
        activeMove.lastRawY.roundToInt() - location[SCREEN_LOCATION_Y],
    )
}

internal fun DikcizHomeActivity.moveCandidateCell(activeMove: ActiveWidgetMove): DikcizGridRectangle {
    val grid = nativeGrid()
    val draggedX = activeMove.initialBounds.x +
        (activeMove.lastRawX - activeMove.initialRawX).roundToInt()
    val draggedY = activeMove.initialBounds.y +
        (activeMove.lastRawY - activeMove.initialRawY).roundToInt()
    val (column, row) = widgetContainer.cellAt(
        draggedX + widgetContainer.paddingLeft + activeMove.initialBounds.width / (2 * activeMove.initialCell.columnSpan),
        draggedY + widgetContainer.paddingTop + activeMove.initialBounds.height / (2 * activeMove.initialCell.rowSpan),
    )
    val cell = activeMove.initialCell
    return cell.copy(
        column = DikcizGridLayoutEngine.snapAnchor(
            column, cell.columnSpan, grid.columns,
        ),
        row = DikcizGridLayoutEngine.snapAnchor(
            row, cell.rowSpan, grid.rows,
        ),
    )
}

internal fun DikcizHomeActivity.setWidgetMoveRejected(activeMove: ActiveWidgetMove, isRejected: Boolean) {
    val overlay = (activeMove.widgetView as? DikcizWidgetFrameLayout)?.resizeOverlay
    (overlay as? WidgetResizeSelectionDrawable)?.isRejected = isRejected
}

internal fun DikcizHomeActivity.applyWidgetMovePreview(activeMove: ActiveWidgetMove) {
    widgetContainer.dropPreviewCell = activeMove.targetCell
}

internal fun DikcizHomeActivity.finishWidgetMove(activeMove: ActiveWidgetMove) {
    if (dragState.activeWidgetMove !== activeMove) return
    val releaseX = activeMove.widgetView.left + activeMove.widgetView.translationX
    val releaseY = activeMove.widgetView.top + activeMove.widgetView.translationY
    val configuration = homeConfiguration
    val page = configuration?.selectedPage()
    val sourcePage = configuration?.pages?.firstOrNull {
        it.id == dragState.homeMoveSourcePageID
    } ?: page
    val source = sourcePage?.findWidget(activeMove.widgetID)
    if (configuration == null || page == null ||
        sourcePage == null || source == null
    ) {
        cancelWidgetMove(activeMove)
        return
    }
    // Top targets and cross-page drops (P2.3-T3c) are
    // decided before the same-page save below.
    val topTarget = dragState.dragTopTarget
    if (topTarget != null || page.id != sourcePage.id) {
        finishWidgetMoveAcrossPages(
            activeMove, sourcePage, page, source,
            topTarget,
        )
        return
    }
    val swapID = activeMove.swapPartnerID
    val combineTarget = activeMove.combineTargetID?.let(page::findWidget)
    val components = combineTarget?.let { groupedComponents(source, it) }
    val groupTitle = getString(R.string.dikciz_app_group_default_title)
    val groupID = if (combineTarget is AppGroupHomeWidget) combineTarget.id else {
        if (components != null) newWidgetID(groupTitle) else null
    }
    resetWidgetMovePreview(activeMove)
    dragState.activeWidgetMove = null
    activeMove.targetFailure?.let { showGridFailureMessage(it) }
    if (isSafeMode || lastGoodFallbackActive || page.locked ||
        source.locked || dragState.isWidgetDropPending
    ) {
        if (lastGoodFallbackActive) {
            DikcizMessages.show(this, R.string.dikciz_last_good_read_only, long = true)
        }
        endHomeMoveSession()
        return
    }
    if (components != null && groupID == null) {
        endHomeMoveSession()
        return
    }
    if (swapID == null && components == null && activeMove.targetCell == activeMove.initialCell) {
        settleDroppedWidget(activeMove.widgetID, releaseX, releaseY)
        endHomeMoveSession()
        return
    }
    dragState.isWidgetDropPending = true
    dragState.homeMoveTicket?.let(dragState.session::commitStarted)
    // Keep the dropped item under the finger until the durable write completes.
    activeMove.widgetView.translationX = releaseX - activeMove.widgetView.left
    activeMove.widgetView.translationY = releaseY - activeMove.widgetView.top
    configurationPollExecutor.execute {
        val result = runCatching {
            homeConfigStore.withConfigurationLock {
                val current = homeConfigStore.loadOrCreate()
                val currentPage = current.pages.firstOrNull { it.id == page.id }
                    ?: throw HomeConfigException("The moved item's page no longer exists")
                val currentSource = currentPage.findWidget(source.id)
                    ?: throw HomeConfigException("The moved item no longer exists")
                if (currentPage.locked || currentSource.locked || currentSource.cell != activeMove.initialCell) {
                    throw HomeConfigException("The moved item changed while it was being dragged")
                }
                val updatedPage = when {
                    swapID != null -> {
                        val partner = currentPage.findWidget(swapID)
                            ?: throw HomeConfigException("The swap target no longer exists")
                        if (partner.locked || partner.cell != page.findWidget(swapID)?.cell) {
                            throw HomeConfigException("The swap target changed while dragging")
                        }
                        currentPage.withSwappedWidgetCells(source.id, swapID)
                    }
                    combineTarget != null && components != null && groupID != null -> {
                        val target = currentPage.findWidget(combineTarget.id)
                            ?: throw HomeConfigException("The group target no longer exists")
                        if (target.locked || target != combineTarget || currentSource != source) {
                            throw HomeConfigException("The group target changed while dragging")
                        }
                        currentPage.withCombinedAppGroup(
                            source.id, target.id, groupID, groupTitle, components,
                        )
                    }
                    else -> currentPage.moveWidget(source.id, activeMove.targetCell)
                }
                val updated = current.replacePage(page.id) { updatedPage }
                homeConfigStore.save(
                    updated,
                    DikcizUndoContext.fromActor(
                        DikcizActor.ownerUi("widgetMove"), "widgetMove",
                    ),
                    knownBefore = current,
                )
                val event = when {
                    swapID != null -> EVENT_WIDGET_CELLS_SWAPPED
                    components != null && combineTarget is AppGroupHomeWidget -> EVENT_APP_GROUP_MEMBER_ADDED
                    components != null -> EVENT_APP_GROUP_CREATED
                    else -> EVENT_WIDGET_MOVED
                }
                val fields: Map<String, Any> = when {
                    swapID != null -> mapOf(
                        FIELD_WIDGET_ID to source.id,
                        FIELD_TARGET_WIDGET_ID to swapID,
                    )
                    components != null -> mapOf(
                        FIELD_WIDGET_ID to checkNotNull(groupID),
                        FIELD_APP_GROUP_MEMBER_COUNT to components.size,
                    )
                    else -> mapOf(
                        FIELD_WIDGET_ID to source.id,
                        FIELD_COLUMN to activeMove.targetCell.column,
                        FIELD_ROW to activeMove.targetCell.row,
                    )
                }
                dikcizLogger.info(event, fields)
                updated
            }
        }
        result.exceptionOrNull()?.let { exception ->
            dikcizLogger.error(EVENT_CONFIGURATION_SAVE_FAILED, mapOf(
                FIELD_ERROR_CLASS to exception::class.java.simpleName,
                FIELD_ERROR_SUMMARY to exception.message.orEmpty(),
            ))
        }
        mainHandler.post {
            dragState.isWidgetDropPending = false
            endHomeMoveSession()
            if (isDestroyed || isFinishing) return@post
            result.fold(
                onSuccess = { updated ->
                    if (homeConfiguration !== configuration) {
                        reloadConfiguration(false)
                        return@fold
                    }
                    cleanupRemovedProviderWidgets(configuration, updated)
                    homeConfiguration = updated
                    syncAutomationService(updated)
                    if (configurationFileObservers.isNotEmpty()) replaceConfigurationObservers(updated)
                    renderConfiguration()
                    if (components == null) settleDroppedWidget(source.id, releaseX, releaseY)
                },
                onFailure = { exception ->
                    activeMove.widgetView.animate()
                        .translationX(activeMove.initialTranslationX)
                        .translationY(activeMove.initialTranslationY)
                        .setDuration(WIDGET_FEEDBACK_DURATION_MILLISECONDS).start()
                    DikcizMessages.show(this, DikcizUserErrors.message(exception, "Moving the widget failed"), long = true)
                },
            )
        }
    }
}

internal fun DikcizHomeActivity.settleDroppedWidget(widgetID: String, releaseX: Float, releaseY: Float) {
    val view = automationViews[widgetSemanticID(widgetID)] ?: return
    view.doOnLayout {
        if (!view.isAttachedToWindow || dragState.activeWidgetMove?.widgetView === view) return@doOnLayout
        view.translationX = releaseX - view.left
        view.translationY = releaseY - view.top
        view.animate()
            .translationX(0f).translationY(0f)
            .setDuration(WIDGET_FEEDBACK_DURATION_MILLISECONDS)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }
}

internal fun DikcizHomeActivity.endHomeMoveSession() {
    dragState.homeMoveTicket?.let(dragState.session::end)
    dragState.homeMoveTicket = null
}

internal fun DikcizHomeActivity.cancelWidgetMove(activeMove: ActiveWidgetMove) {
    if (dragState.activeWidgetMove !== activeMove) {
        return
    }
    resetWidgetMovePreview(activeMove)
    dragState.activeWidgetMove = null
    endHomeMoveSession()
    dikcizLogger.debug(
        EVENT_WIDGET_MOVE_CANCELLED,
        mapOf(FIELD_WIDGET_ID to activeMove.widgetID),
    )
}

internal fun DikcizHomeActivity.resetWidgetMovePreview(activeMove: ActiveWidgetMove) {
    hideDragTopTargets()
    dragState.homeMoveEdgeTracker = null
    val sourcePageID = dragState.homeMoveSourcePageID
    dragState.homeMoveSourcePageID = null
    widgetContainer.isGridGuideVisible = false
    widgetContainer.dropPreviewCell = null
    restoreWidgetCombineScale(activeMove)
    clearWidgetSwapPreview(activeMove)
    // The dragged view itself always resets, wherever it
    // currently lives: after a page turn it is not among
    // the selected page's widgets, and leaving its
    // translation/scale behind would strand the tile
    // displaced on its home page (P2.3 review B1).
    restoreDraggedViewHome(activeMove)
    activeMove.widgetView.animate().cancel()
    activeMove.widgetView.translationX = activeMove.initialTranslationX
    activeMove.widgetView.translationY = activeMove.initialTranslationY
    activeMove.widgetView.scaleX = NO_SCALE_CHANGE
    activeMove.widgetView.scaleY = NO_SCALE_CHANGE
    activeMove.widgetView.elevation = NO_ELEVATION
    setWidgetMoveRejected(activeMove, false)
    if (homeConfiguration?.selectedPage()?.id != sourcePageID) {
        // Drag ended on another page: the source widget's
        // semantic ID must not keep pointing at a hidden
        // canvas view until the next render.
        automationViews.remove(widgetSemanticID(activeMove.widgetID))
    }
    homeConfiguration?.selectedPage()?.widgets?.forEach { widget ->
        if (widget.id == activeMove.widgetID) return@forEach
        automationViews[widgetSemanticID(widget.id)]?.apply {
            animate().cancel()
            translationX = NO_TRANSLATION_X
            translationY = NO_TRANSLATION_Y
        }
    }
}

/**
 * Cross-page drag (P2.3 review B1): move the dragged view
 * into the home root overlay so it stays visible and
 * follows the finger over the target page. The source
 * canvas is hidden after the turn; without this the
 * preview is invisible even though routing works.
 * Idempotent; [restoreDraggedViewHome] undoes it exactly.
 */
internal fun DikcizHomeActivity.liftDraggedViewToOverlay(
    activeMove: ActiveWidgetMove,
) {
    if (activeMove.inOverlay) return
    val view = activeMove.widgetView
    val parent = view.parent as? android.view.ViewGroup ?: return
    val root = findViewById<FrameLayout>(R.id.dikciz_home_root)
        ?: return
    activeMove.homeParent = parent
    activeMove.homeIndex = parent.indexOfChild(view)
    activeMove.homeLayoutParams = view.layoutParams
    val width = view.width
    val height = view.height
    parent.removeView(view)
    root.addView(
        view,
        FrameLayout.LayoutParams(width, height),
    )
    activeMove.inOverlay = true
    view.elevation = densityPixels(WIDGET_MOVE_ELEVATION_DP).toFloat()
    // Position under the finger at the last known point;
    // the next MOVE keeps it there via the overlay branch
    // of updateWidgetMove.
    val location = IntArray(2)
    root.getLocationOnScreen(location)
    view.translationX = activeMove.lastRawX - location[0] -
        activeMove.grabOffsetX - view.left
    view.translationY = activeMove.lastRawY - location[1] -
        activeMove.grabOffsetY - view.top
    // Top targets stay above the dragged view.
    dragState.dragTopTargetsBar?.bringToFront()
    registerAutomationView(widgetSemanticID(activeMove.widgetID), view)
}

/** Undo [liftDraggedViewToOverlay] exactly, if lifted. */
internal fun DikcizHomeActivity.restoreDraggedViewHome(
    activeMove: ActiveWidgetMove,
) {
    if (!activeMove.inOverlay) return
    activeMove.inOverlay = false
    val view = activeMove.widgetView
    (view.parent as? android.view.ViewGroup)?.removeView(view)
    val parent = activeMove.homeParent ?: return
    val index = activeMove.homeIndex
        .coerceIn(0, parent.childCount)
    parent.addView(view, index, activeMove.homeLayoutParams)
    activeMove.homeParent = null
    activeMove.homeIndex = -1
    activeMove.homeLayoutParams = null
}

internal fun DikcizHomeActivity.appGroupDropCell(pageID: String, x: Float, y: Float): DikcizGridRectangle? {
    val configuration = homeConfiguration ?: return null
    val page = configuration.selectedPage()?.takeIf { it.id == pageID && !it.locked } ?: return null
    if (page.widgets.size >= configuration.limits.maxWidgetsPerPage) return null

    val viewport = Rect()
    if (!pageScrollView.getGlobalVisibleRect(viewport) || !viewport.contains(x.toInt(), y.toInt())) return null
    val location = IntArray(SCREEN_LOCATION_VALUES)
    widgetContainer.getLocationOnScreen(location)
    val gridX = x.roundToInt() - location[SCREEN_LOCATION_X]
    val gridY = y.roundToInt() - location[SCREEN_LOCATION_Y]
    if (gridX !in widgetContainer.paddingLeft until widgetContainer.width - widgetContainer.paddingRight ||
        gridY !in widgetContainer.paddingTop until widgetContainer.height - widgetContainer.paddingBottom
    ) {
        return null
    }
    val (column, row) = widgetContainer.cellAt(gridX, gridY)
    val grid = nativeGrid()
    val span = DikcizWidgetSpans.app(grid)
    val cell = span.atOrigin().copy(
        column = DikcizGridLayoutEngine.snapAnchor(
            column, span.columnSpan, grid.columns,
        ),
        row = row.coerceIn(FIRST_CELL_INDEX, grid.rows - span.rowSpan),
    )
    return cell.takeIf { page.occupiedCells().none(it::overlaps) }
}

internal fun DikcizHomeActivity.moveAppGroupMemberToPage(
    pageID: String,
    groupID: String,
    application: DikcizLaunchableApp,
    cell: DikcizGridRectangle?,
) {
    val saved = updateConfiguration { configuration ->
        val page = configuration.selectedPage()?.takeIf { it.id == pageID && !it.locked }
        val group = page?.findWidget(groupID) as? AppGroupHomeWidget
        val component = group?.components?.firstOrNull {
            ComponentName.unflattenFromString(it) == application.component
        }
        if (page == null || group == null || group.locked || component == null) {
            throw HomeConfigException(getString(R.string.dikciz_app_group_move_unavailable))
        }
        // No drop cell: the extracted tile takes a full
        // lattice slot like any new app tile. place()
        // with no rectangle used to hand it a single
        // cell, misaligned beside four-across neighbours.
        val placement = if (cell != null) {
            DikcizGridLayoutEngine.place(
                configuration.nativeGrid, page.occupiedCells(), cell,
            )
        } else {
            DikcizGridLayoutEngine.placePreferredSpan(
                grid = configuration.nativeGrid,
                occupied = page.occupiedCells(),
                preferred = DikcizWidgetSpans.app(
                    configuration.nativeGrid,
                ),
                requireLatticeSpan = true,
            )
        }
        if (page.widgets.size >= configuration.limits.maxWidgetsPerPage || placement !is DikcizGridPlacement.Placed) {
            throw HomeConfigException(getString(R.string.dikciz_grid_page_full))
        }
        val title = application.label.take(configuration.limits.maxTitleCharacters).trim()
        val shortcutID = newWidgetID(title, configuration)
            ?: throw HomeConfigException(getString(R.string.dikciz_widget_id_unavailable))
        val shortcut = AppHomeWidget(
            id = shortcutID,
            title = title,
            component = component,
            displayStyle = AppWidgetDisplayStyle.IconWithLabel,
            enabled = true,
            cell = placement.rectangle,
        )
        val remaining = page.withoutAppGroupMember(
            groupID,
            component,
            appGroupSurvivorTitle(group, component, configuration.limits.maxTitleCharacters),
        )
        configuration.replacePage(pageID) { remaining.copy(widgets = remaining.widgets + shortcut) }
    }
    if (saved) dikcizLogger.info(EVENT_APP_GROUP_MEMBER_MOVED, mapOf(FIELD_WIDGET_ID to groupID))
}

internal fun DikcizHomeActivity.setWidgetMoveGestureZoneInteractive(widgetID: String, isInteractive: Boolean) {
    automationViews[moveHandleSemanticID(widgetID)]?.apply {
        isEnabled = isInteractive
        isClickable = isInteractive
        isLongClickable = isInteractive
    }
}

internal fun DikcizHomeActivity.showWidgetCombinePreview(
    activeMove: ActiveWidgetMove,
    page: HomePage,
    pointer: Pair<Int, Int>,
): Boolean {
    // Source resolves from its own page: cross-page
    // combine arms against a target on the selected page
    // while the source lives elsewhere (P2.3 review B1).
    val source = homeMoveSourceWidget(activeMove) ?: return false
    val target = page.widgetAtCell(pointer.first, pointer.second, activeMove.widgetID)
        ?: return false
    if (page.locked || source.locked || target.locked) {
        return false
    }
    if (groupedComponents(source, target) == null) {
        return false
    }
    if (activeMove.combineHoverTargetID != target.id) {
        clearWidgetCombinePreview(activeMove)
        activeMove.combineHoverTargetID = target.id
        activeMove.combineTargetView =
            automationViews[widgetSemanticID(target.id)]
        val armMerge = Runnable {
            if (dragState.activeWidgetMove === activeMove && activeMove.combineHoverTargetID == target.id) {
                activeMove.combineTargetID = target.id
                activeMove.widgetView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                activeMove.combineTargetView?.animate()
                    ?.scaleX(WIDGET_COMBINE_TARGET_SCALE)?.scaleY(WIDGET_COMBINE_TARGET_SCALE)
                    ?.setDuration(WIDGET_FEEDBACK_DURATION_MILLISECONDS)?.start()
            }
        }
        activeMove.combineHoverRunnable = armMerge
        mainHandler.postDelayed(armMerge, WIDGET_COMBINE_HOVER_MILLISECONDS)
    }
    clearWidgetSwapPreview(activeMove)
    activeMove.targetCell = activeMove.initialCell
    widgetContainer.dropPreviewCell = target.cell
    activeMove.targetFailure = null
    setWidgetMoveRejected(activeMove, false)
    return true
}

internal fun DikcizHomeActivity.showWidgetSwapPreview(
    activeMove: ActiveWidgetMove,
    page: HomePage,
    pointer: Pair<Int, Int>,
): Boolean {
    // Swap is same-page only: across pages it is refused
    // at drop, so it must never arm (or translate the
    // partner) during a cross-page drag (P2.3 review B1).
    if (page.id != dragState.homeMoveSourcePageID) {
        return false
    }
    val source = homeMoveSourceWidget(activeMove) ?: return false
    val target = page.widgetAtCell(pointer.first, pointer.second, activeMove.widgetID)
        ?: return false
    if (page.locked || source.locked || target.locked) {
        return false
    }
    if (!canSwapWidgetCells(source, target)) {
        return false
    }
    if (activeMove.swapPartnerID != target.id) {
        clearWidgetSwapPreview(activeMove)
        activeMove.swapPartnerID = target.id
        activeMove.swapPartnerView =
            automationViews[widgetSemanticID(target.id)]
        translateWidgetToCell(target.id, target.cell, activeMove.initialCell)
    }
    activeMove.targetFailure = null
    setWidgetMoveRejected(activeMove, false)
    activeMove.targetCell = target.cell
    applyWidgetMovePreview(activeMove)
    return true
}
