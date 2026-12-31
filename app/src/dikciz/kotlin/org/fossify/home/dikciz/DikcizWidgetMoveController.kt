package org.fossify.home.dikciz

// Widget move/drag code extracted from DikcizHomeActivity (P2.3-T2).
// Mechanical move: bodies verbatim, receiver is the Activity; no behavior change.
// Drag state lives in DikcizDragState (activity.dragState).

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.view.doOnLayout
import kotlin.math.roundToInt
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiHaptic
import org.fossify.home.dikciz.ui.UiHaptics
import org.fossify.home.dikciz.ui.UiMotion
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.uiDp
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

/**
 * PL-10.7 F2: where the move zone is left out (locked page or widget, safe mode,
 * last-good copy) an app tile or folder had only a click listener, so a hold did
 * nothing and the lift launched or opened it. The tile's own views now answer a
 * hold with the same menu the frame offers anywhere else, and consume the
 * gesture so the lift does not click.
 */
internal fun DikcizHomeActivity.routeHoldToWidgetMenu(frame: ViewGroup, widget: HomeWidget) {
    if (widget !is AppHomeWidget && widget !is AppGroupHomeWidget) return
    if (frame is DikcizWidgetFrameLayout) frame.routesHoldToWidgetMenu = true
    fun route(parent: ViewGroup) {
        for (index in 0 until parent.childCount) {
            val child = parent.getChildAt(index)
            if (child.isClickable) child.setOnLongClickListener { frame.performLongClick() }
            if (child is ViewGroup) route(child)
        }
    }
    route(frame)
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
            animateDragLift(widgetView, lifted = true)
            UiHaptics.perform(widgetView, UiHaptic.MenuOpens)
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

@SuppressLint("RtlHardcoded")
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
    val grabOffsetX = (initialRawX - viewLocation[0]).coerceIn(0f, view.width.toFloat())
    val grabOffsetY = (initialRawY - viewLocation[1]).coerceIn(0f, view.height.toFloat())

    // PL-6.2: HTML widgets drag as a still picture in the overlay layer
    // while leaving a pale outline at their old place.
    var dragView: View = view
    var stillGhost: ImageView? = null
    var hiddenOriginal: View? = null
    var startedInOverlay = false
    val root = findViewById<FrameLayout>(R.id.dikciz_home_root)
    if (root != null && (widget is HtmlHomeWidget || view.findHtmlWidgetView() != null)) {
        val snapshot = captureWidgetStillPicture(view)
        if (snapshot != null) {
            val rootLocation = IntArray(2)
            root.getLocationOnScreen(rootLocation)
            val ghost = ImageView(this).apply {
                setImageBitmap(snapshot)
                scaleType = ImageView.ScaleType.FIT_XY
                contentDescription = widget.title
                translationX = (viewLocation[0] - rootLocation[0]).toFloat()
                translationY = (viewLocation[1] - rootLocation[1]).toFloat()
            }
            root.addView(
                ghost,
                FrameLayout.LayoutParams(
                    view.width,
                    view.height,
                    Gravity.TOP or Gravity.LEFT,
                ),
            )
            view.alpha = 0f
            dragView = ghost
            stillGhost = ghost
            hiddenOriginal = view
            startedInOverlay = true
        }
    }

    dragState.activeWidgetMove = ActiveWidgetMove(
        widgetID = widget.id,
        widgetView = dragView,
        initialCell = widget.cell,
        initialBounds = GridWidgetBounds(
            x = bounds.left,
            y = bounds.top,
            width = bounds.width,
            height = bounds.height,
        ),
        initialRawX = initialRawX,
        initialRawY = initialRawY,
        initialTranslationX = dragView.translationX,
        initialTranslationY = dragView.translationY,
        lastRawX = initialRawX,
        lastRawY = initialRawY,
        targetCell = widget.cell,
        grabOffsetX = grabOffsetX,
        grabOffsetY = grabOffsetY,
        inOverlay = startedInOverlay,
        previewPageID = page.id,
        stillPictureGhost = stillGhost,
        hiddenOriginalView = hiddenOriginal,
    )
    dragView.bringToFront()
    animateDragLift(dragView, lifted = true)
    UiHaptics.perform(dragView, UiHaptic.DragBegins)
    widgetContainer.isGridGuideVisible = true
    widgetContainer.originPlaceholderCell = widget.cell
    widgetContainer.dropPreview = GridDropPreview.Fits(widget.cell)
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

/** Captures a still bitmap picture of a widget view for jank-free HTML dragging (PL-6.2). */
internal fun captureWidgetStillPicture(view: View): Bitmap? {
    val width = view.width
    val height = view.height
    if (width <= 0 || height <= 0) return null
    return runCatching {
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap ->
            val canvas = Canvas(bitmap)
            view.draw(canvas)
        }
    }.getOrNull()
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
    val topTarget = updateDragTopTarget(rawX, rawY)
    dragState.homeMoveEdgeTracker?.let { tracker ->
        updateDragEdgeHover(
            tracker = tracker,
            rawX = rawX,
            rawY = rawY,
            suppressTopEdge = topTarget != null,
        )
    }
    updateWidgetMove(activeMove)
}

/**
 * Updates the landing cell while the dragged view follows the pointer independently.
 * A collision preserves the last legal placement.
 */

internal fun DikcizHomeActivity.updateWidgetMove(activeMove: ActiveWidgetMove) {
    val configuration = homeConfiguration ?: return
    val page = configuration.selectedPage() ?: return
    val source = homeMoveSourceWidget(activeMove) ?: return
    val pendingEmpty = dragState.pendingEmptyPage
    val pointer = pointerCell(activeMove)
    val pageIndex = if (pendingEmpty != null) {
        VIRTUAL_EMPTY_PAGE_INDEX
    } else {
        configuration.pages.indexOf(page)
    }
    val sourcePageIndex = configuration.pages.indexOfFirst {
        it.id == dragState.homeMoveSourcePageID
    }.takeIf { it >= 0 } ?: configuration.pages.indexOf(page)
    val rawCandidate = moveCandidateCell(activeMove)
    val grabColumnOffset = pointer.first - rawCandidate.column
    val grabRowOffset = pointer.second - rawCandidate.row
    val now = android.os.SystemClock.elapsedRealtime()
    val pointerWidget = if (pendingEmpty != null) {
        null
    } else {
        page.widgetAtCell(pointer.first, pointer.second, activeMove.widgetID)
    }
    val combineHoverMs = if (pointerWidget != null &&
        pointerWidget.id == activeMove.combineHoverTargetID
    ) {
        now - activeMove.combineHoverSinceMs
    } else {
        0L
    }
    val dropPage = if (pendingEmpty != null) {
        DropPage(
            index = VIRTUAL_EMPTY_PAGE_INDEX,
            grid = nativeGrid(),
            items = emptyList(),
            locked = false,
        )
    } else {
        dragDropPage(page, pageIndex, source)
    }
    val details = DikcizDropPlanner.planDetailed(
        DropRequest(
            dragged = DraggedDropItem(
                id = source.id,
                span = DikcizGridSpan(
                    activeMove.initialCell.columnSpan,
                    activeMove.initialCell.rowSpan,
                ),
                sourcePageIndex = sourcePageIndex,
                sourceCell = activeMove.initialCell,
            ),
            page = dropPage,
            pointerColumn = pointer.first,
            pointerRow = pointer.second,
            grabColumnOffset = grabColumnOffset,
            grabRowOffset = grabRowOffset,
            topTarget = dragState.dragTopTarget,
            blocked = dragBlockedState(source)
                ?.takeIf { it != BlockedState.PageLocked },
            combineHoverMs = combineHoverMs,
            committing = false,
        ),
        dragTuning(),
    )
    activeMove.previewPageID = pendingEmpty?.id ?: page.id
    activeMove.lastPlanDetails = details
    when (val plan = details.plan) {
        is DropPlan.CombinePending, is DropPlan.CombineWith -> {
            showWidgetCombinePreview(activeMove, page, pointer)
        }
        is DropPlan.SwapWith -> {
            clearWidgetCombinePreview(activeMove)
            showWidgetSwapPreview(activeMove, page, pointer)
        }
        is DropPlan.MoveToCell -> {
            clearWidgetCombinePreview(activeMove)
            clearWidgetSwapPreview(activeMove)
            activeMove.targetFailure = null
            setWidgetMoveRejected(activeMove, false)
            activeMove.targetCell = plan.cell
            applyWidgetMovePreview(activeMove)
        }
        is DropPlan.NoOpOrigin -> {
            clearWidgetCombinePreview(activeMove)
            clearWidgetSwapPreview(activeMove)
            activeMove.targetFailure = null
            setWidgetMoveRejected(activeMove, false)
            activeMove.targetCell = activeMove.initialCell
            applyWidgetMovePreview(activeMove)
        }
        is DropPlan.TopTarget -> {
            clearWidgetCombinePreview(activeMove)
            clearWidgetSwapPreview(activeMove)
            activeMove.targetFailure = null
            setWidgetMoveRejected(activeMove, false)
            widgetContainer.dropPreview = null
        }
        is DropPlan.Rejected -> {
            clearWidgetCombinePreview(activeMove)
            clearWidgetSwapPreview(activeMove)
            activeMove.targetFailure = plan.gridFailure
                ?: when (plan.reason) {
                    DropRejection.PageFull -> DikcizGridFailure.PageFull
                    DropRejection.OutOfBounds -> DikcizGridFailure.GridBounds
                    else -> DikcizGridFailure.GridCollision
                }
            setWidgetMoveRejected(activeMove, true)
            widgetContainer.dropPreview = details.candidateCell?.let(GridDropPreview::NoFit)
        }
    }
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
    activeMove.combineRingAnimator?.cancel()
    activeMove.combineRingAnimator = null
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
    if (UiMotion.reducedMotion(this)) {
        partnerView?.animate()?.cancel()
        partnerView?.translationX = NO_TRANSLATION_X
        partnerView?.translationY = NO_TRANSLATION_Y
    } else {
        partnerView?.animate()
            ?.translationX(NO_TRANSLATION_X)?.translationY(NO_TRANSLATION_Y)
            ?.setDuration(UiMotion.MOVE_MS)
            ?.setInterpolator(UiMotion.moveInterpolator)
            ?.start()
    }
}

internal fun DikcizHomeActivity.translateWidgetToCell(
    widgetID: String,
    fromCell: DikcizGridRectangle,
    toCell: DikcizGridRectangle,
) {
    val view = automationViews[widgetSemanticID(widgetID)] ?: return
    val from = widgetContainer.cellBounds(fromCell)
    val to = widgetContainer.cellBounds(toCell)
    val dx = (to.left - from.left).toFloat()
    val dy = (to.top - from.top).toFloat()
    if (UiMotion.reducedMotion(this)) {
        view.animate().cancel()
        view.translationX = dx
        view.translationY = dy
    } else {
        view.animate()
            .translationX(dx)
            .translationY(dy)
            .setDuration(UiMotion.MOVE_MS)
            .setInterpolator(UiMotion.moveInterpolator)
            .start()
    }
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

/**
 * Where the dragged widget's anchor is being aimed, before
 * any lattice snapping. Only the grab offset is derived
 * from this, so the drop planner sees the true aim: it
 * snaps to the span lattice itself, and can still fall
 * back to a fitting odd-offset hole (a free 2x3 space for
 * a 2x2 widget) when the lattice spot is taken. Snapping
 * here as well would erase that aim.
 */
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
        column = column.coerceIn(0, grid.columns - cell.columnSpan),
        row = row.coerceIn(0, grid.rows - cell.rowSpan),
    )
}

internal fun DikcizHomeActivity.setWidgetMoveRejected(activeMove: ActiveWidgetMove, isRejected: Boolean) {
    val overlay = (activeMove.widgetView as? DikcizWidgetFrameLayout)?.resizeOverlay
    (overlay as? WidgetResizeSelectionDrawable)?.isRejected = isRejected
}

internal fun DikcizHomeActivity.applyWidgetMovePreview(activeMove: ActiveWidgetMove) {
    widgetContainer.dropPreview = GridDropPreview.Fits(activeMove.targetCell)
}

internal fun DikcizHomeActivity.finishWidgetMove(activeMove: ActiveWidgetMove) {
    if (dragState.activeWidgetMove !== activeMove) return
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
    // Top targets, offered empty page, and cross-page drops are
    // decided before the same-page save below.
    val topTarget = dragState.dragTopTarget
    val pendingEmpty = dragState.pendingEmptyPage
    if (pendingEmpty != null) {
        finishWidgetMoveToPendingEmptyPage(
            activeMove, sourcePage, source, pendingEmpty, topTarget,
        )
        return
    }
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
    val createdNewFolder = combineTarget != null &&
        combineTarget !is AppGroupHomeWidget && components != null
    val groupTitle = if (combineTarget is AppGroupHomeWidget) {
        combineTarget.title
    } else if (components != null) {
        defaultNewFolderTitle(components)
    } else {
        getString(R.string.dikciz_folder_default_title)
    }
    val groupID = if (combineTarget is AppGroupHomeWidget) combineTarget.id else {
        if (components != null) newWidgetID(groupTitle) else null
    }
    val rejectedDetails = if (activeMove.targetFailure != null &&
        swapID == null && components == null
    ) {
        activeMove.lastPlanDetails
    } else {
        null
    }
    if (rejectedDetails != null || activeMove.targetFailure != null) {
        if (rejectedDetails != null) {
            showDropRejection(rejectedDetails)
        } else {
            activeMove.targetFailure?.let { showGridFailureMessage(it) }
        }
        cancelWidgetMove(activeMove)
        return
    }
    if (isSafeMode || lastGoodFallbackActive || page.locked ||
        source.locked || dragState.isWidgetDropPending
    ) {
        resetWidgetMovePreview(activeMove)
        dragState.activeWidgetMove = null
        if (lastGoodFallbackActive) {
            DikcizMessages.show(this, R.string.dikciz_last_good_read_only, long = true)
        }
        endHomeMoveSession()
        return
    }
    if (components != null && groupID == null) {
        resetWidgetMovePreview(activeMove)
        dragState.activeWidgetMove = null
        endHomeMoveSession()
        return
    }
    if (swapID == null && components == null && activeMove.targetCell == activeMove.initialCell) {
        cancelWidgetMove(activeMove)
        return
    }
    val landingCell = when {
        combineTarget != null -> combineTarget.cell
        swapID != null -> page.findWidget(swapID)?.cell ?: activeMove.targetCell
        else -> activeMove.targetCell
    }
    // PL-6.2: settle dragged icon/widget to its landing place AT ONCE,
    // then run the durable save behind; on save failure, return + say so.
    val stillGhost = activeMove.stillPictureGhost
    val hiddenOriginal = activeMove.hiddenOriginalView
    dragState.activeWidgetMove = null
    clearDragEdgeHover()
    hideDragTopTargets()
    dragState.homeMoveEdgeTracker = null
    dragState.homeMoveSourcePageID = null
    widgetContainer.isGridGuideVisible = false
    widgetContainer.dropPreview = null
    widgetContainer.originPlaceholderCell = null
    restoreWidgetCombineScale(activeMove)
    setWidgetMoveRejected(activeMove, false)
    val targetBounds = widgetContainer.cellBounds(landingCell)
    val settleView = activeMove.widgetView
    val settleDx: Float
    val settleDy: Float
    if (activeMove.inOverlay) {
        val containerLoc = IntArray(2)
        val rootLoc = IntArray(2)
        widgetContainer.getLocationOnScreen(containerLoc)
        findViewById<FrameLayout>(R.id.dikciz_home_root)?.getLocationOnScreen(rootLoc)
        settleDx = (containerLoc[0] - rootLoc[0] + widgetContainer.paddingLeft + targetBounds.left - settleView.left).toFloat()
        settleDy = (containerLoc[1] - rootLoc[1] + widgetContainer.paddingTop + targetBounds.top - settleView.top).toFloat()
    } else {
        settleDx = (widgetContainer.paddingLeft + targetBounds.left - settleView.left).toFloat()
        settleDy = (widgetContainer.paddingTop + targetBounds.top - settleView.top).toFloat()
    }
    val reduced = UiMotion.reducedMotion(this)
    settleView.elevation = NO_ELEVATION
    if (reduced) {
        settleView.animate().cancel()
        settleView.translationX = settleDx
        settleView.translationY = settleDy
        settleView.scaleX = NO_SCALE_CHANGE
        settleView.scaleY = NO_SCALE_CHANGE
    } else {
        settleView.animate()
            .translationX(settleDx)
            .translationY(settleDy)
            .scaleX(NO_SCALE_CHANGE)
            .scaleY(NO_SCALE_CHANGE)
            .setDuration(UiMotion.OUT_MS)
            .setInterpolator(UiMotion.moveInterpolator)
            .start()
    }
    UiHaptics.perform(window.decorView, UiHaptic.Done)
    dragState.isWidgetDropPending = true
    dragState.homeMoveTicket?.let(dragState.session::commitStarted)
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
                    stillGhost?.let { (it.parent as? ViewGroup)?.removeView(it) }
                    hiddenOriginal?.alpha = 1f
                    restoreDraggedViewHome(activeMove)
                    // PL-10.7 F1: the 150 ms settle (and a swap partner's slide)
                    // may still be running; the saved cell is the truth now.
                    stopMoveAnimationsAtRest(settleView, activeMove.swapPartnerView)
                    if (homeConfiguration !== configuration) {
                        reloadConfiguration(false)
                        return@fold
                    }
                    cleanupRemovedProviderWidgets(configuration, updated)
                    homeConfiguration = updated
                    syncAutomationService(updated)
                    if (configurationFileObservers.isNotEmpty()) replaceConfigurationObservers(updated)
                    renderConfiguration()
                    if (createdNewFolder && groupID != null) {
                        val created = updated.pages.firstOrNull { it.id == page.id }
                            ?.findWidget(groupID) as? AppGroupHomeWidget
                        if (created != null) {
                            showAppGroupContents(created, startRenaming = true)
                        }
                    }
                },
                onFailure = { exception ->
                    // Save failed: play item and any swap partner back to original place + say so.
                    clearWidgetSwapPreview(activeMove)
                    if (stillGhost != null) {
                        if (UiMotion.reducedMotion(this)) {
                            (stillGhost.parent as? ViewGroup)?.removeView(stillGhost)
                            hiddenOriginal?.alpha = 1f
                        } else {
                            stillGhost.animate()
                                .translationX(activeMove.initialTranslationX)
                                .translationY(activeMove.initialTranslationY)
                                .setDuration(UiMotion.OUT_MS)
                                .setInterpolator(UiMotion.moveInterpolator)
                                .withEndAction {
                                    (stillGhost.parent as? ViewGroup)?.removeView(stillGhost)
                                    hiddenOriginal?.alpha = 1f
                                }
                                .start()
                        }
                    } else {
                        restoreDraggedViewHome(activeMove)
                        if (UiMotion.reducedMotion(this)) {
                            activeMove.widgetView.translationX = activeMove.initialTranslationX
                            activeMove.widgetView.translationY = activeMove.initialTranslationY
                        } else {
                            activeMove.widgetView.animate()
                                .translationX(activeMove.initialTranslationX)
                                .translationY(activeMove.initialTranslationY)
                                .setDuration(UiMotion.OUT_MS)
                                .setInterpolator(UiMotion.moveInterpolator)
                                .start()
                        }
                    }
                    UiHaptics.perform(window.decorView, UiHaptic.Refused)
                    DikcizMessages.show(
                        this,
                        DikcizUserErrors.message(resources, exception, resources.getString(R.string.dikciz_move_widget_failed)),
                        long = true,
                    )
                },
            )
        }
    }
}

/**
 * PL-10.7 F1: cancels any running settle/slide animator and zeroes the offset,
 * so a save that returns before the animation ends cannot leave the view at
 * its new cell plus the old drag delta. Callers lay the view out at its saved
 * cell right after (same main-thread turn, before the next frame).
 */
internal fun stopMoveAnimationsAtRest(vararg views: View?) {
    views.forEach { view ->
        view ?: return@forEach
        view.animate().cancel()
        view.translationX = NO_TRANSLATION_X
        view.translationY = NO_TRANSLATION_Y
        view.scaleX = NO_SCALE_CHANGE
        view.scaleY = NO_SCALE_CHANGE
    }
}

internal fun DikcizHomeActivity.endHomeMoveSession() {
    dragState.homeMoveTicket?.let(dragState.session::end)
    dragState.homeMoveTicket = null
}

internal fun DikcizHomeActivity.cancelWidgetMove(
    activeMove: ActiveWidgetMove,
    animateReturn: Boolean = true,
) {
    if (dragState.activeWidgetMove !== activeMove) {
        return
    }
    val stillGhost = activeMove.stillPictureGhost
    val hiddenOriginal = activeMove.hiddenOriginalView
    val dragView = activeMove.widgetView
    val samePage = dragState.pendingEmptyPage == null &&
        homeConfiguration?.selectedPage()?.id == dragState.homeMoveSourcePageID
    val shouldAnimate = animateReturn &&
        samePage &&
        !UiMotion.reducedMotion(this) &&
        !isDestroyed && !isFinishing &&
        dragView.isAttachedToWindow
    dragState.activeWidgetMove = null
    clearDragEdgeHover()
    discardPendingEmptyPage(restoreRealCanvas = true)
    endHomeMoveSession()
    if (shouldAnimate) {
        hideDragTopTargets()
        dragState.homeMoveEdgeTracker = null
        dragState.homeMoveSourcePageID = null
        widgetContainer.isGridGuideVisible = false
        widgetContainer.dropPreview = null
        widgetContainer.originPlaceholderCell = null
        restoreWidgetCombineScale(activeMove)
        clearWidgetSwapPreview(activeMove)
        setWidgetMoveRejected(activeMove, false)
        dragView.animate().cancel()
        dragView.animate()
            .translationX(activeMove.initialTranslationX)
            .translationY(activeMove.initialTranslationY)
            .scaleX(NO_SCALE_CHANGE)
            .scaleY(NO_SCALE_CHANGE)
            .setDuration(UiMotion.OUT_MS)
            .setInterpolator(UiMotion.moveInterpolator)
            .withEndAction {
                dragView.elevation = NO_ELEVATION
                stillGhost?.let { (it.parent as? ViewGroup)?.removeView(it) }
                hiddenOriginal?.alpha = 1f
                restoreDraggedViewHome(activeMove)
            }
            .start()
    } else {
        resetWidgetMovePreview(activeMove)
    }
    dikcizLogger.debug(
        EVENT_WIDGET_MOVE_CANCELLED,
        mapOf(FIELD_WIDGET_ID to activeMove.widgetID),
    )
}

internal fun DikcizHomeActivity.resetWidgetMovePreview(activeMove: ActiveWidgetMove) {
    clearDragEdgeHover()
    discardPendingEmptyPage(restoreRealCanvas = true)
    hideDragTopTargets()
    dragState.homeMoveEdgeTracker = null
    val sourcePageID = dragState.homeMoveSourcePageID
    dragState.homeMoveSourcePageID = null
    widgetContainer.isGridGuideVisible = false
    widgetContainer.dropPreview = null
    widgetContainer.originPlaceholderCell = null
    restoreWidgetCombineScale(activeMove)
    clearWidgetSwapPreview(activeMove)
    // Remove any HTML still-picture ghost and restore original view.
    activeMove.stillPictureGhost?.let { ghost ->
        ghost.animate().cancel()
        (ghost.parent as? ViewGroup)?.removeView(ghost)
        activeMove.stillPictureGhost = null
    }
    activeMove.hiddenOriginalView?.let { original ->
        original.alpha = 1f
        activeMove.hiddenOriginalView = null
    }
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
@SuppressLint("RtlHardcoded")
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
        FrameLayout.LayoutParams(width, height, Gravity.TOP or Gravity.LEFT),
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
    if (!activeMove.inOverlay || activeMove.stillPictureGhost != null) return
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

internal fun DikcizHomeActivity.moveAppGroupMemberToPage(
    pageID: String,
    groupID: String,
    application: DikcizLaunchableApp,
    cell: DikcizGridRectangle?,
    targetPageID: String = pageID,
): Boolean {
    val before = homeConfiguration
    val previousGroup = before?.pages?.firstOrNull { it.id == pageID }
        ?.findWidget(groupID) as? AppGroupHomeWidget
    val saved = updateConfiguration { configuration ->
        val sourcePage = configuration.pages.firstOrNull { it.id == pageID && !it.locked }
        val destinationPage = configuration.pages.firstOrNull { it.id == targetPageID && !it.locked }
        val group = sourcePage?.findWidget(groupID) as? AppGroupHomeWidget
        val component = group?.components?.firstOrNull {
            ComponentName.unflattenFromString(it) == application.component
        }
        if (sourcePage == null || destinationPage == null ||
            group == null || group.locked || component == null
        ) {
            throw HomeConfigException(getString(R.string.dikciz_app_group_move_unavailable))
        }
        val placement = if (cell != null) {
            DikcizGridLayoutEngine.place(
                configuration.nativeGrid, destinationPage.occupiedCells(), cell,
            )
        } else {
            DikcizGridLayoutEngine.placePreferredSpan(
                grid = configuration.nativeGrid,
                occupied = destinationPage.occupiedCells(),
                preferred = DikcizWidgetSpans.app(
                    configuration.nativeGrid,
                ),
                requireLatticeSpan = true,
            )
        }
        if (destinationPage.widgets.size >= configuration.limits.maxWidgetsPerPage ||
            placement !is DikcizGridPlacement.Placed
        ) {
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
        val remainingSource = sourcePage.withoutAppGroupMember(
            groupID,
            component,
            appGroupSurvivorTitle(group, component, configuration.limits.maxTitleCharacters),
        )
        if (pageID == targetPageID) {
            configuration.replacePage(pageID) {
                remainingSource.copy(widgets = remainingSource.widgets + shortcut)
            }
        } else {
            configuration
                .replacePage(pageID) { remainingSource }
                .replacePage(targetPageID) { dest ->
                    dest.copy(widgets = dest.widgets + shortcut)
                }
                .copy(selectedPageID = targetPageID)
        }
    }
    if (saved) {
        if (before != null && previousGroup != null) {
            notifyFolderDissolvedIfNeeded(previousGroup, before)
        }
        dikcizLogger.info(EVENT_APP_GROUP_MEMBER_MOVED, mapOf(FIELD_WIDGET_ID to groupID))
    }
    return saved
}

internal fun DikcizHomeActivity.combineAppGroupMember(
    sourcePageID: String,
    groupID: String,
    application: DikcizLaunchableApp,
    targetPageID: String,
    targetWidgetID: String,
): Boolean {
    if (sourcePageID == targetPageID && groupID == targetWidgetID) return false
    val before = homeConfiguration
    val previousGroup = before?.pages?.firstOrNull { it.id == sourcePageID }
        ?.findWidget(groupID) as? AppGroupHomeWidget
    var createdNewFolder = false
    var createdFolderID: String? = null
    var applied = false
    val saved = updateConfiguration { configuration ->
        val sourcePage = configuration.pages.firstOrNull { it.id == sourcePageID && !it.locked }
        val destinationPage = configuration.pages.firstOrNull { it.id == targetPageID && !it.locked }
        val group = sourcePage?.findWidget(groupID) as? AppGroupHomeWidget
        val target = destinationPage?.findWidget(targetWidgetID)
        val component = group?.components?.firstOrNull {
            ComponentName.unflattenFromString(it) == application.component
        }
        if (sourcePage == null || destinationPage == null ||
            group == null || group.locked ||
            target == null || target.locked || component == null
        ) {
            configuration
        } else {
            val sourceTile = AppHomeWidget(
                id = newWidgetID(application.label, configuration) ?: "temp-group-member",
                title = application.label.take(configuration.limits.maxTitleCharacters).trim()
                    .ifEmpty { application.label },
                component = component,
                displayStyle = AppWidgetDisplayStyle.IconWithLabel,
                enabled = true,
                cell = target.cell,
            )
            val components = groupedComponents(sourceTile, target)
            val groupTitle = if (target is AppGroupHomeWidget) {
                target.title
            } else if (components != null) {
                defaultNewFolderTitle(components)
            } else {
                getString(R.string.dikciz_folder_default_title)
            }
            val destGroupID = if (target is AppGroupHomeWidget) {
                target.id
            } else {
                newWidgetID(groupTitle, configuration)
            }
            if (components == null || destGroupID == null) {
                configuration
            } else {
                applied = true
                createdNewFolder = target !is AppGroupHomeWidget
                createdFolderID = destGroupID
                val remainingSource = sourcePage.withoutAppGroupMember(
                    groupID,
                    component,
                    appGroupSurvivorTitle(group, component, configuration.limits.maxTitleCharacters),
                )
                if (sourcePageID == targetPageID) {
                    configuration.replacePage(sourcePageID) {
                        remainingSource.copy(widgets = remainingSource.widgets + sourceTile)
                            .withCombinedAppGroup(
                                sourceTile.id, target.id, destGroupID, groupTitle, components,
                            )
                    }
                } else {
                    configuration
                        .replacePage(sourcePageID) { remainingSource }
                        .replacePage(targetPageID) { dest ->
                            dest.copy(widgets = dest.widgets + sourceTile)
                                .withCombinedAppGroup(
                                    sourceTile.id, target.id, destGroupID, groupTitle, components,
                                )
                        }
                        .copy(selectedPageID = targetPageID)
                }
            }
        }
    }
    if (saved && applied) {
        if (before != null && previousGroup != null) {
            notifyFolderDissolvedIfNeeded(previousGroup, before)
        }
        if (createdNewFolder && createdFolderID != null) {
            val created = homeConfiguration?.pages?.firstOrNull { it.id == targetPageID }
                ?.findWidget(createdFolderID!!) as? AppGroupHomeWidget
            if (created != null) {
                showAppGroupContents(created, startRenaming = true)
            }
        }
        dikcizLogger.info(EVENT_APP_GROUP_MEMBER_MOVED, mapOf(FIELD_WIDGET_ID to groupID))
    }
    return saved && applied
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
        activeMove.combineHoverSinceMs = android.os.SystemClock.elapsedRealtime()
        activeMove.combineTargetView =
            automationViews[widgetSemanticID(target.id)]
        val reduced = UiMotion.reducedMotion(this)
        if (reduced) {
            widgetContainer.dropPreview = GridDropPreview.FolderRing(
                cell = target.cell,
                progress = 0.5f,
                armed = false,
            )
        } else {
            val ringAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = WIDGET_COMBINE_HOVER_MILLISECONDS
                addUpdateListener { anim ->
                    if (dragState.activeWidgetMove === activeMove &&
                        activeMove.combineHoverTargetID == target.id &&
                        activeMove.combineTargetID != target.id
                    ) {
                        widgetContainer.dropPreview = GridDropPreview.FolderRing(
                            cell = target.cell,
                            progress = anim.animatedValue as Float,
                            armed = false,
                        )
                    }
                }
                start()
            }
            activeMove.combineRingAnimator = ringAnimator
        }
        val armMerge = Runnable {
            if (dragState.activeWidgetMove === activeMove && activeMove.combineHoverTargetID == target.id) {
                activeMove.combineTargetID = target.id
                UiHaptics.perform(activeMove.widgetView, UiHaptic.Step)
                widgetContainer.dropPreview = GridDropPreview.FolderRing(
                    cell = target.cell,
                    progress = 1f,
                    armed = true,
                    label = combineRingLabelFor(target),
                )
                if (!UiMotion.reducedMotion(this)) {
                    activeMove.combineTargetView?.animate()
                        ?.scaleX(WIDGET_COMBINE_TARGET_SCALE)?.scaleY(WIDGET_COMBINE_TARGET_SCALE)
                        ?.setDuration(UiMotion.QUICK_MS)
                        ?.setInterpolator(UiMotion.inInterpolator)
                        ?.start()
                }
            }
        }
        activeMove.combineHoverRunnable = armMerge
        mainHandler.postDelayed(armMerge, WIDGET_COMBINE_HOVER_MILLISECONDS)
    } else if (activeMove.combineTargetID == target.id) {
        widgetContainer.dropPreview = GridDropPreview.FolderRing(
            cell = target.cell,
            progress = 1f,
            armed = true,
            label = combineRingLabelFor(target),
        )
    }
    clearWidgetSwapPreview(activeMove)
    activeMove.targetCell = activeMove.initialCell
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
