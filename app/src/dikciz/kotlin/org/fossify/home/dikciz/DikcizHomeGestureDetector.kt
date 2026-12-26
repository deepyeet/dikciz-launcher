package org.fossify.home.dikciz

import kotlin.math.roundToInt
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import kotlin.math.abs
import org.fossify.home.dikciz.home.PageMotionRules

/**
 * The app list under a finger (PL-4.3). A swipe-up that resolves
 * to the app list is handed over at touch slop and followed
 * from there; [end] carries the upward release speed.
 */
internal interface DikcizDrawerDrag {
    fun begin()
    fun move(travelPixels: Float)
    fun end(travelPixels: Float, velocityPixelsPerSecond: Float)
    fun cancel()
}

/**
 * The pages under a finger (PL-5.2). A swipe that pages is
 * handed over once it passes the paging touch tolerance and
 * followed from there; it keeps the axis it started on.
 * [travelPixels] and the release speed are the finger's along
 * that axis, right/down positive.
 */
internal interface DikcizPageDrag {
    /** A finger on still-moving pages: the axis it now holds, or null. */
    fun catchMovement(): PageNavigationAxis?

    /** Start following toward [direction]; false when it cannot. */
    fun begin(direction: PageMoveDirection): Boolean
    fun move(travelPixels: Float)
    fun end(travelPixels: Float, velocityPixelsPerSecond: Float)
    fun cancel()
}

/**
 * Recognises configurable home gestures (design §6.1, T4):
 * one-finger swipes, double-tap and long-press on empty space, and
 * two-finger vertical swipes.
 *
 * It watches raw activity touches rather than a child listener
 * because the starter pages can be covered edge to edge by one HTML
 * widget, which would otherwise swallow the drag. A gesture is only
 * claimed once it clears its distance/direction thresholds AND
 * [DikcizGesturePrecedence] resolves it to an action for where the
 * touch started, so taps, widget drags and card touches still
 * reach the page exactly as before; a claimed gesture cancels the
 * pending child touch, so a dock swipe-up never also launches the
 * dock app under the finger. The gesture map: canvas swipes page
 * (horizontal = column, vertical = row); swipe-up follows
 * the precedence table in [DikcizGesturePrecedence], and the app
 * list it opens follows the finger, as the pages do. A touch starting in a bundled widget's declared gesture region
 * (letter pad) is never tracked at all.
 *
 * Presence safety: the context supplier reports keyguard/drawer/
 * dialog/safe-mode/editing state and the resolver refuses every
 * gesture in those states; the detector itself only runs inside the
 * foreground home activity's touch dispatch.
 */
internal class DikcizHomeGestureDetector(
    context: Context,
    private val configuration: () -> DikcizGesturesConfiguration,
    private val gestureContext: (rawX: Float, rawY: Float) -> DikcizGestureContext,
    private val onGesture: (DikcizGesture, DikcizGestureAction) -> Unit,
    private val onPaging: (PageMoveDirection) -> Unit = {},
    private val drawerDrag: DikcizDrawerDrag? = null,
    private val pageDrag: DikcizPageDrag? = null,
    /**
     * A mapped hold fired under a still finger. No further event
     * may come, so the child under it must be cancelled now or its
     * own long press (the Home menu) runs as well.
     */
    private val onHoldClaimed: () -> Unit = {},
) {
    // Android's own hold time (an accessibility setting) and
    // double-tap distance (given in dp), read per device.
    private val longPressMilliseconds = ViewConfiguration.getLongPressTimeout().toLong()
    private val doubleTapMilliseconds = ViewConfiguration.getDoubleTapTimeout().toLong()
    private val doubleTapSlopPixels = ViewConfiguration.get(context).scaledDoubleTapSlop
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val pagingSlop = ViewConfiguration.get(context).scaledPagingTouchSlop
    private val triggerDistancePixels = densityPixels(context, TRIGGER_DISTANCE_DP)
    private val handler = Handler(Looper.getMainLooper())

    private var initialX = NO_COORDINATE
    private var initialY = NO_COORDINATE
    private var downTimeMilliseconds = 0L
    private var isTrackingCandidate = false
    private var hasClaimedGesture = false
    private var sawSecondPointer = false
    private var startContext: DikcizGestureContext? = null
    // Yielded to a scrollable widget at touch slop; paging may
    // still claim the drag once the widget reaches its scroll
    // edge and the finger travels a further trigger distance.
    private var yieldedToWidgetScroll = false
    private var scrollEdgeAnchorY: Float? = null
    private var draggingDrawer = false
    private var drawerDragChecked = false
    private var draggingPage = false
    private var pageDragChecked = false
    private var pageAxis = PageNavigationAxis.Horizontal
    private var pageAnchor = NO_COORDINATE
    private var pagePointer = 0
    private var velocityTracker: VelocityTracker? = null

    private var lastTapUpTimeMilliseconds = 0L
    private var lastTapX = NO_COORDINATE
    private var lastTapY = NO_COORDINATE

    private val longPressRunnable = Runnable {
        if (!isTrackingCandidate || hasClaimedGesture || sawSecondPointer) {
            return@Runnable
        }
        if (fireIfAllowed(DikcizGesture.LongPressEmpty)) onHoldClaimed()
    }

    fun onTouchEvent(event: MotionEvent): Boolean {
        track(event)
        if (draggingDrawer) return followDrawer(event)
        if (draggingPage) return followPage(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                beginCandidate(event)
                return catchPages(event)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                sawSecondPointer = true
                handler.removeCallbacks(longPressRunnable)
            }
            MotionEvent.ACTION_MOVE -> return continueCandidate(event)
            MotionEvent.ACTION_UP -> {
                val wasClaimed = hasClaimedGesture
                if (!wasClaimed) noteTapForDoubleTap(event)
                reset()
                return wasClaimed
            }
            MotionEvent.ACTION_CANCEL -> {
                val wasClaimed = hasClaimedGesture
                reset()
                return wasClaimed
            }
        }
        return hasClaimedGesture
    }

    private fun beginCandidate(event: MotionEvent) {
        reset()
        initialX = event.rawX
        initialY = event.rawY
        downTimeMilliseconds = event.eventTime
        startContext = gestureContext(event.rawX, event.rawY)
        // Gesture-region start (letter pad): never track the
        // touch, so no threshold crossing can claim it for
        // paging/a mapping and no long-press timer is armed.
        // The child widget receives the whole swipe untouched;
        // precedence resolves the same start to Ignore for any
        // path that still asks (double-tap bookkeeping).
        if (startContext?.startOnWidgetGestureRegion == true) {
            isTrackingCandidate = false
            return
        }
        isTrackingCandidate = true
        // Long-press is empty-space only; the resolver enforces it,
        // but only arm the timer when it could possibly fire so a
        // widget long-press is never delayed or claimed.
        val context = startContext
        if (context != null && !context.startOnWidget &&
            !context.startOnDock && !context.startOnCards &&
            !context.startOnChrome
        ) {
            handler.postDelayed(longPressRunnable, longPressMilliseconds)
        }
    }

    private fun track(event: MotionEvent) {
        if (drawerDrag == null && pageDrag == null) return
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            velocityTracker?.recycle()
            velocityTracker = VelocityTracker.obtain()
        }
        // Raw coordinates: the window never moves mid-gesture,
        // but the offset keeps the tracker in screen space.
        val screen = MotionEvent.obtain(event)
        screen.offsetLocation(event.rawX - event.x, event.rawY - event.y)
        velocityTracker?.addMovement(screen)
        screen.recycle()
    }

    private fun upwardVelocity(): Float {
        val tracker = velocityTracker ?: return 0f
        tracker.computeCurrentVelocity(VELOCITY_UNITS_PER_SECOND)
        return -tracker.yVelocity
    }

    /** Distance travelled past the slop the finger had to clear. */
    private fun drawerTravel(event: MotionEvent): Float =
        (initialY - event.rawY - touchSlop).coerceAtLeast(0f)

    /**
     * Claim the drag for the app list the first time it is
     * clearly an upward swipe, at touch slop instead of at the
     * trigger distance, when precedence says app list.
     */
    private fun claimDrawerDrag(
        event: MotionEvent,
        horizontalDistance: Float,
        verticalDistance: Float,
    ): Boolean {
        val drag = drawerDrag ?: return false
        if (drawerDragChecked || sawSecondPointer ||
            -verticalDistance <= touchSlop ||
            -verticalDistance < abs(horizontalDistance) * DRAWER_DRAG_STEEPNESS
        ) {
            return false
        }
        drawerDragChecked = true
        // Live context: scrollability may have been reported
        // since the finger came down.
        val live = gestureContext(initialX, initialY)
        startContext = live
        if (!opensDrawer(
                DikcizGesturePrecedence.resolve(
                    DikcizGesture.SwipeUp,
                    configuration(),
                    live,
                ),
            )
        ) {
            return false
        }
        isTrackingCandidate = false
        hasClaimedGesture = true
        draggingDrawer = true
        yieldedToWidgetScroll = false
        handler.removeCallbacks(longPressRunnable)
        drag.begin()
        drag.move(drawerTravel(event))
        return true
    }

    private fun opensDrawer(decision: DikcizGestureDecision): Boolean =
        decision is DikcizGestureDecision.Fire &&
            decision.action.kind == DikcizGestureActionKind.OpenDrawer

    private fun followDrawer(event: MotionEvent): Boolean {
        val drag = drawerDrag ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // A lost UP: put the list back and start over.
                drag.cancel()
                beginCandidate(event)
                return false
            }
            MotionEvent.ACTION_MOVE -> drag.move(drawerTravel(event))
            MotionEvent.ACTION_UP -> {
                val travel = drawerTravel(event)
                val velocity = upwardVelocity()
                reset()
                drag.end(travel, velocity)
            }
            MotionEvent.ACTION_CANCEL -> {
                reset()
                drag.cancel()
            }
        }
        return true
    }

    /**
     * A finger on pages that are still moving takes them over
     * where they are. Chrome, the dock and cards keep their own
     * touches, and the movement finishes by itself.
     */
    private fun catchPages(event: MotionEvent): Boolean {
        val drag = pageDrag ?: return false
        val start = startContext ?: return false
        if (start.drawerOpen || start.dialogOpen || start.safeMode ||
            start.editing || start.keyguardLocked || start.startOnDock ||
            start.startOnCards || start.startOnChrome ||
            start.startOnWidgetGestureRegion
        ) {
            return false
        }
        val axis = drag.catchMovement() ?: return false
        claimPage(event, axis, anchorOffset = 0f)
        return true
    }

    private fun claimPage(
        event: MotionEvent,
        axis: PageNavigationAxis,
        anchorOffset: Float,
    ) {
        isTrackingCandidate = false
        hasClaimedGesture = true
        draggingPage = true
        pageAxis = axis
        pagePointer = event.getPointerId(0)
        pageAnchor = anchorOffset + when (axis) {
            PageNavigationAxis.Horizontal -> initialX
            PageNavigationAxis.Vertical -> initialY
        }
        yieldedToWidgetScroll = false
        handler.removeCallbacks(longPressRunnable)
    }

    /**
     * Claim a paging swipe at the paging touch tolerance. A
     * diagonal takes its longer side and keeps it; while neither
     * side leads, wait.
     */
    private fun claimPageDrag(
        event: MotionEvent,
        horizontalDistance: Float,
        verticalDistance: Float,
    ): Boolean {
        val drag = pageDrag ?: return false
        val across = abs(horizontalDistance)
        val down = abs(verticalDistance)
        if (pageDragChecked || sawSecondPointer ||
            maxOf(across, down) <= pagingSlop ||
            maxOf(across, down) < minOf(across, down) * PAGE_DRAG_STEEPNESS
        ) {
            return false
        }
        pageDragChecked = true
        val horizontal = across > down
        val distance = if (horizontal) horizontalDistance else verticalDistance
        val axis = if (horizontal) {
            PageNavigationAxis.Horizontal
        } else {
            PageNavigationAxis.Vertical
        }
        // A finger moving left or up asks for the next page.
        val direction = PageMotionRules.direction(axis, if (distance < 0) 1 else -1)
        val live = gestureContext(initialX, initialY)
        startContext = live
        // An HTML widget that has not said whether it scrolls
        // gets until the trigger distance to say so.
        if (!horizontal && live.widgetScrollUnknown) return false
        if (!PageMotionRules.follows(direction, configuration(), live) ||
            !drag.begin(direction)
        ) {
            return false
        }
        claimPage(event, axis, if (distance < 0) -pagingSlop.toFloat() else pagingSlop.toFloat())
        drag.move(pageTravel(event))
        return true
    }

    /** The claiming finger's way along the page axis. */
    private fun pageTravel(event: MotionEvent): Float {
        val index = event.findPointerIndex(pagePointer).coerceAtLeast(0)
        return when (pageAxis) {
            PageNavigationAxis.Horizontal ->
                event.getX(index) + (event.rawX - event.x) - pageAnchor
            PageNavigationAxis.Vertical ->
                event.getY(index) + (event.rawY - event.y) - pageAnchor
        }
    }

    private fun pageVelocity(): Float {
        val tracker = velocityTracker ?: return 0f
        tracker.computeCurrentVelocity(VELOCITY_UNITS_PER_SECOND)
        return when (pageAxis) {
            PageNavigationAxis.Horizontal -> tracker.getXVelocity(pagePointer)
            PageNavigationAxis.Vertical -> tracker.getYVelocity(pagePointer)
        }
    }

    private fun followPage(event: MotionEvent): Boolean {
        val drag = pageDrag ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // A lost UP: let the pages go and start over.
                drag.cancel()
                beginCandidate(event)
                return catchPages(event)
            }
            MotionEvent.ACTION_MOVE -> drag.move(pageTravel(event))
            MotionEvent.ACTION_UP -> releasePage(drag, event)
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(event.actionIndex) == pagePointer) {
                    releasePage(drag, event)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                reset()
                drag.cancel()
            }
        }
        return true
    }

    private fun releasePage(drag: DikcizPageDrag, event: MotionEvent) {
        val travel = pageTravel(event)
        val velocity = pageVelocity()
        reset()
        drag.end(travel, velocity)
    }

    private fun continueCandidate(event: MotionEvent): Boolean {
        if (hasClaimedGesture) {
            return true
        }
        if (!isTrackingCandidate) {
            return false
        }
        val horizontalDistance = event.rawX - initialX
        val verticalDistance = event.rawY - initialY
        if (maxOf(abs(horizontalDistance), abs(verticalDistance)) > touchSlop) {
            handler.removeCallbacks(longPressRunnable)
            // Axis-dominant vertical drag on a scrollable widget:
            // yield at slop, not at the 64dp trigger, so the
            // widget scroll is never fought or cancelled late.
            val context = startContext
            if (!sawSecondPointer && context != null &&
                context.startOnScrollableWidget &&
                !context.startInWidgetEdgeStrip &&
                abs(verticalDistance) > abs(horizontalDistance) &&
                ((verticalDistance < 0 && context.widgetCanScrollDown &&
                    !context.startInBottomZone && !context.startOnDock) ||
                    (verticalDistance > 0 && context.widgetCanScrollUp))
            ) {
                yieldedToWidgetScroll = true
            }
        }
        if (yieldedToWidgetScroll) {
            return continueWidgetScrollHandoff(event, verticalDistance)
        }
        if (claimDrawerDrag(event, horizontalDistance, verticalDistance)) {
            return true
        }
        if (claimPageDrag(event, horizontalDistance, verticalDistance)) {
            return true
        }
        if (abs(horizontalDistance) < triggerDistancePixels &&
            abs(verticalDistance) < triggerDistancePixels
        ) {
            return false
        }
        val gesture = if (sawSecondPointer) {
            if (abs(verticalDistance) <= abs(horizontalDistance)) {
                isTrackingCandidate = false
                return false
            }
            if (verticalDistance < 0) {
                DikcizGesture.TwoFingerSwipeUp
            } else {
                DikcizGesture.TwoFingerSwipeDown
            }
        } else if (abs(verticalDistance) >= abs(horizontalDistance)) {
            if (verticalDistance < 0) DikcizGesture.SwipeUp else DikcizGesture.SwipeDown
        } else {
            if (horizontalDistance < 0) DikcizGesture.SwipeLeft else DikcizGesture.SwipeRight
        }
        return fireIfAllowed(gesture)
    }

    /**
     * After yielding to a widget scroll, watch for the nested-
     * scroll handoff: once the widget reports it cannot scroll
     * further in the drag direction, a further trigger distance
     * pages. The declaration is re-read from the live context;
     * direction reversal back into scrollable range re-yields.
     */
    private fun continueWidgetScrollHandoff(
        event: MotionEvent,
        verticalDistance: Float,
    ): Boolean {
        val live = gestureContext(initialX, initialY)
        startContext = live
        val canStillScroll = when {
            verticalDistance < 0 -> live.widgetCanScrollDown
            verticalDistance > 0 -> live.widgetCanScrollUp
            else -> true
        }
        if (canStillScroll) {
            scrollEdgeAnchorY = null
            return false
        }
        val anchor = scrollEdgeAnchorY ?: event.rawY.also {
            scrollEdgeAnchorY = it
        }
        if (abs(event.rawY - anchor) < triggerDistancePixels) {
            return false
        }
        val gesture = if (verticalDistance < 0) {
            DikcizGesture.SwipeUp
        } else {
            DikcizGesture.SwipeDown
        }
        yieldedToWidgetScroll = false
        // Running a list to its end pages, as before, but never
        // throws the app list over it: that takes a new swipe.
        if (opensDrawer(
                DikcizGesturePrecedence.resolve(gesture, configuration(), live),
            )
        ) {
            isTrackingCandidate = false
            return false
        }
        return fireIfAllowed(gesture)
    }

    private fun noteTapForDoubleTap(event: MotionEvent) {
        val moved = maxOf(
            abs(event.rawX - initialX),
            abs(event.rawY - initialY),
        ) > touchSlop
        val held = event.eventTime - downTimeMilliseconds
        if (moved || held >= longPressMilliseconds || sawSecondPointer) {
            lastTapUpTimeMilliseconds = 0L
            return
        }
        // Android counts from the first lift to the second touch.
        val sinceLastTap = downTimeMilliseconds - lastTapUpTimeMilliseconds
        val nearLastTap = abs(event.rawX - lastTapX) <= doubleTapSlopPixels &&
            abs(event.rawY - lastTapY) <= doubleTapSlopPixels
        if (lastTapUpTimeMilliseconds > 0 && sinceLastTap <= doubleTapMilliseconds &&
            nearLastTap
        ) {
            lastTapUpTimeMilliseconds = 0L
            // The first tap already reached the page (empty space, so
            // harmless); the action fires on the second tap's release.
            fireIfAllowed(DikcizGesture.DoubleTapEmpty)
            return
        }
        lastTapUpTimeMilliseconds = event.eventTime
        lastTapX = event.rawX
        lastTapY = event.rawY
    }

    private fun fireIfAllowed(gesture: DikcizGesture): Boolean {
        val context = startContext ?: return false
        val decision = DikcizGesturePrecedence.resolve(
            gesture,
            configuration(),
            context,
        )
        if (decision is DikcizGestureDecision.Ignore) {
            // Widget/dock precedence: stop tracking this touch so a
            // later threshold crossing cannot claim it either.
            isTrackingCandidate = false
            handler.removeCallbacks(longPressRunnable)
            return false
        }
        isTrackingCandidate = false
        hasClaimedGesture = true
        handler.removeCallbacks(longPressRunnable)
        when (decision) {
            is DikcizGestureDecision.Fire -> onGesture(gesture, decision.action)
            is DikcizGestureDecision.Paging -> onPaging(decision.direction)
            is DikcizGestureDecision.Ignore -> Unit
        }
        return true
    }

    private fun reset() {
        handler.removeCallbacks(longPressRunnable)
        initialX = NO_COORDINATE
        initialY = NO_COORDINATE
        isTrackingCandidate = false
        hasClaimedGesture = false
        sawSecondPointer = false
        startContext = null
        yieldedToWidgetScroll = false
        scrollEdgeAnchorY = null
        draggingDrawer = false
        drawerDragChecked = false
        draggingPage = false
        pageDragChecked = false
    }

    private fun densityPixels(context: Context, valueDP: Int): Int {
        return (valueDP * context.resources.displayMetrics.density).roundToInt()
    }

    internal companion object {
        const val ACTIVATION_HEIGHT_DP = 140
        private const val NO_COORDINATE = 0F
        private const val TRIGGER_DISTANCE_DP = 64
        private const val DRAWER_DRAG_STEEPNESS = 1.5F
        private const val PAGE_DRAG_STEEPNESS = 1.2F
        private const val VELOCITY_UNITS_PER_SECOND = 1000
    }
}
