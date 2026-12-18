package org.fossify.home.dikciz

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.ViewConfiguration
import kotlin.math.abs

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
 * (horizontal = column, vertical = row); swipe-up opens the
 * drawer only from the dock/recents row or the bottom-edge zone.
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
) {
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val triggerDistancePixels = densityPixels(context, TRIGGER_DISTANCE_DP)
    private val handler = Handler(Looper.getMainLooper())

    private var initialX = NO_COORDINATE
    private var initialY = NO_COORDINATE
    private var downTimeMilliseconds = 0L
    private var isTrackingCandidate = false
    private var hasClaimedGesture = false
    private var sawSecondPointer = false
    private var startContext: DikcizGestureContext? = null

    private var lastTapUpTimeMilliseconds = 0L
    private var lastTapX = NO_COORDINATE
    private var lastTapY = NO_COORDINATE

    private val longPressRunnable = Runnable {
        if (!isTrackingCandidate || hasClaimedGesture || sawSecondPointer) {
            return@Runnable
        }
        fireIfAllowed(DikcizGesture.LongPressEmpty)
    }

    fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> beginCandidate(event)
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
        isTrackingCandidate = true
        // Long-press is empty-space only; the resolver enforces it,
        // but only arm the timer when it could possibly fire so a
        // widget long-press is never delayed or claimed.
        val context = startContext
        if (context != null && !context.startOnWidget &&
            !context.startOnDock && !context.startOnCards &&
            !context.startOnChrome
        ) {
            handler.postDelayed(longPressRunnable, LONG_PRESS_MILLISECONDS)
        }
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

    private fun noteTapForDoubleTap(event: MotionEvent) {
        val moved = maxOf(
            abs(event.rawX - initialX),
            abs(event.rawY - initialY),
        ) > touchSlop
        val held = event.eventTime - downTimeMilliseconds
        if (moved || held > TAP_MAXIMUM_MILLISECONDS || sawSecondPointer) {
            lastTapUpTimeMilliseconds = 0L
            return
        }
        val sinceLastTap = event.eventTime - lastTapUpTimeMilliseconds
        val nearLastTap = abs(event.rawX - lastTapX) <= DOUBLE_TAP_SLOP_PIXELS &&
            abs(event.rawY - lastTapY) <= DOUBLE_TAP_SLOP_PIXELS
        if (lastTapUpTimeMilliseconds > 0 && sinceLastTap <= DOUBLE_TAP_MILLISECONDS &&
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
    }

    private fun densityPixels(context: Context, valueDP: Int): Int {
        return (valueDP * context.resources.displayMetrics.density).toInt()
    }

    internal companion object {
        const val ACTIVATION_HEIGHT_DP = 140
        private const val NO_COORDINATE = 0F
        private const val TRIGGER_DISTANCE_DP = 64
        private const val LONG_PRESS_MILLISECONDS = 500L
        private const val TAP_MAXIMUM_MILLISECONDS = 300L
        private const val DOUBLE_TAP_MILLISECONDS = 350L
        private const val DOUBLE_TAP_SLOP_PIXELS = 120F
    }
}
