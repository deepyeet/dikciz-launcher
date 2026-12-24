package org.fossify.home.dikciz

/**
 * Pure drag/resize gesture state machine (P2.3-T1).
 *
 * One machine tracks one finger on one surface:
 * IDLE -> PRESSED -> HELD -> DRAGGING -> DROPPED or
 * CANCELLED, and HELD -> RESIZING for widgets (a handle
 * grab on an already-open frame also enters RESIZING
 * directly from IDLE). Nothing here touches Android, a
 * clock, or the layout: every event carries its time and
 * position, thresholds come from [GestureTuning], and the
 * caller executes the returned effects (haptics, lift,
 * popup, frame, drop save, cleanup). Whether a drop is
 * legal is the drop planner's decision, not this
 * machine's; [GestureEffect.DropCommitted] only says the
 * finger lifted while dragging.
 *
 * Invariants the table tests pin:
 * - DR-1: cancel (system, second finger, or external)
 *   from every state ends in CANCELLED and never emits a
 *   commit effect. A cancel after DROPPED changes the
 *   state label only; the committed drop stands.
 * - DR-3: a second Down while a gesture is tracked is
 *   ignored, so one machine can never hold two drags.
 *   One drag across surfaces is the session's job (T3a).
 * - Blocked holds never drag and never stay silent,
 *   except [BlockedState.DropSaving], which has no
 *   notice by design.
 * - Hold is judged by event time as well as by the
 *   caller's hold timer, so a release exactly at the
 *   threshold is a held release even if the timer event
 *   has not been delivered yet.
 *
 * After DROPPED or CANCELLED the caller handles the
 * terminal effect, then sends [GestureEvent.Reset] (or
 * the next Down starts a fresh gesture). Reset during a
 * live gesture is a cancel plus a return to IDLE.
 */
internal enum class GestureState {
    IDLE,
    PRESSED,
    HELD,
    DRAGGING,
    RESIZING,
    DROPPED,
    CANCELLED,
}

internal enum class GestureCancelReason {
    /** ACTION_CANCEL from the system. */
    SystemCancel,

    /** A second finger landed. */
    SecondFinger,

    /** Finger moved past slop before the hold elapsed. */
    MovedBeforeHold,

    /** Hold + move on empty home: the move is a page swipe. */
    EmptyHomeSwipe,

    PageChanged,
    HomePressed,
    ScreenOff,
    ActivityStopped,
    Rotation,
    TargetUninstalled,

    /** Safe mode or a lock engaged mid-gesture. */
    BlockedEngaged,
}

internal sealed interface GestureEvent {
    val atMs: Long

    /**
     * Finger down on [surface]. [blocked] is the resolved
     * blocked state at down time (see
     * [HomeInteractionController.blockedState]).
     * [resizeHandle] is set when the touch lands on a
     * handle of an already-open resize frame.
     * [inDeclaredGestureZone] marks a declared HTML
     * gesture zone, which owns the gesture outright.
     */
    data class Down(
        override val atMs: Long,
        val xPx: Float,
        val yPx: Float,
        val surface: InteractionSurface,
        val blocked: BlockedState? = null,
        val resizeHandle: WidgetResizeHandle? = null,
        val inDeclaredGestureZone: Boolean = false,
    ) : GestureEvent

    data class Move(
        override val atMs: Long,
        val xPx: Float,
        val yPx: Float,
    ) : GestureEvent

    /** The caller's hold timer fired. */
    data class HoldElapsed(override val atMs: Long) : GestureEvent

    data class Up(
        override val atMs: Long,
        val xPx: Float,
        val yPx: Float,
    ) : GestureEvent

    /** ACTION_CANCEL. */
    data class Cancel(override val atMs: Long) : GestureEvent

    /** ACTION_POINTER_DOWN: a second finger landed. */
    data class SecondFinger(override val atMs: Long) : GestureEvent

    /** The world changed under the gesture; abort it. */
    data class ExternalCancel(
        override val atMs: Long,
        val reason: GestureCancelReason,
    ) : GestureEvent

    /**
     * A resize handle was grabbed while HELD (frame shown
     * under the still-down finger). Handle touches on an
     * open frame arrive as [Down] with a handle instead.
     */
    data class ResizeHandleGrabbed(
        override val atMs: Long,
        val handle: WidgetResizeHandle,
    ) : GestureEvent

    /** Caller finished with a terminal state; back to IDLE. */
    data class Reset(override val atMs: Long) : GestureEvent
}

internal sealed interface GestureEffect {
    /** Released before the hold: ordinary tap. */
    data class Tap(val surface: InteractionSurface) : GestureEffect

    /** Hold + release still: anchored app popup. */
    data class ShowAppPopup(
        val surface: InteractionSurface,
    ) : GestureEffect

    /** Hold + release still on a widget: resize frame. */
    data object ShowResizeFrame : GestureEffect

    /** Hold + release on empty home: menu strip. */
    data object ShowEmptySpaceMenu : GestureEffect

    /**
     * Hold reached while blocked: show the notice for
     * [blocked] (T5 owns the text). Never emitted for
     * [BlockedState.DropSaving].
     */
    data class ShowBlockedNotice(
        val blocked: BlockedState,
    ) : GestureEffect

    /** Hold elapsed: lift and haptic tick. */
    data class Held(val surface: InteractionSurface) : GestureEffect

    /** Movement past slop while held: pickup. */
    data class DragStarted(
        val surface: InteractionSurface,
    ) : GestureEffect

    data class DragMoved(val xPx: Float, val yPx: Float) : GestureEffect

    /**
     * Finger lifted while dragging. The drop planner
     * decides what, if anything, this commits; a rejected
     * or no-op plan changes nothing (DR-1/DR-2).
     */
    data class DropCommitted(
        val surface: InteractionSurface,
        val xPx: Float,
        val yPx: Float,
    ) : GestureEffect

    data class ResizeStarted(
        val handle: WidgetResizeHandle,
    ) : GestureEffect

    data class ResizeMoved(
        val handle: WidgetResizeHandle,
        val xPx: Float,
        val yPx: Float,
    ) : GestureEffect

    /**
     * Finger lifted off a handle. The frame stays open;
     * persisting the size is the caller's one save.
     */
    data class ResizeFinished(
        val handle: WidgetResizeHandle,
        val xPx: Float,
        val yPx: Float,
    ) : GestureEffect

    /** Declared gesture zone owns this gesture. */
    data object DeferredToGestureZone : GestureEffect

    /**
     * Gesture aborted: restore the tile, clear previews,
     * save nothing.
     */
    data class Cancelled(
        val reason: GestureCancelReason,
    ) : GestureEffect
}

internal data class GestureTransition(
    val state: GestureState,
    val effects: List<GestureEffect>,
)

internal class DikcizGestureMachine(
    private val tuning: GestureTuning,
) {
    var state: GestureState = GestureState.IDLE
        private set

    private var surface: InteractionSurface =
        InteractionSurface.EmptyHome
    private var blocked: BlockedState? = null
    private var downAtMs: Long = 0L
    private var downXPx: Float = 0f
    private var downYPx: Float = 0f
    private var activeHandle: WidgetResizeHandle? = null
    private var blockedNoticeShown: Boolean = false

    fun onEvent(event: GestureEvent): GestureTransition {
        val effects = when (event) {
            is GestureEvent.Down -> onDown(event)
            is GestureEvent.Move -> onMove(event)
            is GestureEvent.HoldElapsed -> onHoldElapsed(event.atMs)
            is GestureEvent.Up -> onUp(event)
            is GestureEvent.Cancel ->
                onCancel(GestureCancelReason.SystemCancel)
            is GestureEvent.SecondFinger ->
                onCancel(GestureCancelReason.SecondFinger)
            is GestureEvent.ExternalCancel -> onCancel(event.reason)
            is GestureEvent.ResizeHandleGrabbed ->
                onResizeHandleGrabbed(event)
            is GestureEvent.Reset -> onReset()
        }
        return GestureTransition(state, effects)
    }

    private fun onDown(event: GestureEvent.Down): List<GestureEffect> {
        if (state != GestureState.IDLE &&
            state != GestureState.DROPPED &&
            state != GestureState.CANCELLED
        ) {
            // Already tracking a finger (DR-3). A genuine
            // second finger arrives as SecondFinger.
            return emptyList()
        }
        surface = event.surface
        blocked = event.blocked
        downAtMs = event.atMs
        downXPx = finiteOrZero(event.xPx)
        downYPx = finiteOrZero(event.yPx)
        activeHandle = null
        blockedNoticeShown = false
        if (event.inDeclaredGestureZone) {
            state = GestureState.CANCELLED
            return listOf(GestureEffect.DeferredToGestureZone)
        }
        val handle = event.resizeHandle
        if (handle != null &&
            event.surface == InteractionSurface.ResizableWidget
        ) {
            if (blocked != null) {
                state = GestureState.PRESSED
                return emptyList()
            }
            activeHandle = handle
            state = GestureState.RESIZING
            return listOf(GestureEffect.ResizeStarted(handle))
        }
        state = GestureState.PRESSED
        return emptyList()
    }

    private fun onMove(event: GestureEvent.Move): List<GestureEffect> {
        val x = finiteOrZero(event.xPx)
        val y = finiteOrZero(event.yPx)
        return when (state) {
            GestureState.PRESSED -> {
                val effects = mutableListOf<GestureEffect>()
                if (holdReached(event.atMs)) {
                    effects += enterHeld()
                }
                if (state == GestureState.HELD) {
                    effects += moveWhileHeld(x, y)
                } else if (pastSlop(x, y)) {
                    // Drift before the hold: the move belongs
                    // to scrolling or paging, and the tap
                    // dies with it.
                    state = GestureState.CANCELLED
                    effects += GestureEffect.Cancelled(
                        GestureCancelReason.MovedBeforeHold,
                    )
                }
                effects
            }
            GestureState.HELD -> moveWhileHeld(x, y)
            GestureState.DRAGGING ->
                listOf(GestureEffect.DragMoved(x, y))
            GestureState.RESIZING -> {
                val handle = activeHandle
                if (handle == null) {
                    emptyList()
                } else {
                    listOf(GestureEffect.ResizeMoved(handle, x, y))
                }
            }
            else -> emptyList()
        }
    }

    private fun onHoldElapsed(atMs: Long): List<GestureEffect> {
        if (state != GestureState.PRESSED) {
            return emptyList()
        }
        // A timer that fires early (stale callback from a
        // previous gesture) must not arm this one.
        if (!holdReached(atMs)) {
            return emptyList()
        }
        return enterHeld()
    }

    private fun onUp(event: GestureEvent.Up): List<GestureEffect> {
        val x = finiteOrZero(event.xPx)
        val y = finiteOrZero(event.yPx)
        return when (state) {
            GestureState.PRESSED -> {
                if (!holdReached(event.atMs)) {
                    state = GestureState.IDLE
                    listOf(GestureEffect.Tap(surface))
                } else {
                    // Held release whose timer event had not
                    // been delivered yet.
                    val effects = enterHeld().toMutableList()
                    effects += releaseWhileHeld()
                    effects
                }
            }
            GestureState.HELD -> releaseWhileHeld()
            GestureState.DRAGGING -> {
                state = GestureState.DROPPED
                listOf(GestureEffect.DropCommitted(surface, x, y))
            }
            GestureState.RESIZING -> {
                val handle = activeHandle
                activeHandle = null
                state = GestureState.IDLE
                if (handle == null) {
                    emptyList()
                } else {
                    listOf(GestureEffect.ResizeFinished(handle, x, y))
                }
            }
            else -> emptyList()
        }
    }

    private fun onCancel(
        reason: GestureCancelReason,
    ): List<GestureEffect> {
        val needsCleanup = state == GestureState.PRESSED ||
            state == GestureState.HELD ||
            state == GestureState.DRAGGING ||
            state == GestureState.RESIZING
        activeHandle = null
        state = GestureState.CANCELLED
        return if (needsCleanup) {
            listOf(GestureEffect.Cancelled(reason))
        } else {
            // IDLE, DROPPED or already CANCELLED: nothing to
            // clean up, and a committed drop stands.
            emptyList()
        }
    }

    private fun onResizeHandleGrabbed(
        event: GestureEvent.ResizeHandleGrabbed,
    ): List<GestureEffect> {
        if (state != GestureState.HELD ||
            surface != InteractionSurface.ResizableWidget ||
            blocked != null
        ) {
            return emptyList()
        }
        activeHandle = event.handle
        state = GestureState.RESIZING
        return listOf(GestureEffect.ResizeStarted(event.handle))
    }

    private fun onReset(): List<GestureEffect> {
        val needsCleanup = state == GestureState.PRESSED ||
            state == GestureState.HELD ||
            state == GestureState.DRAGGING ||
            state == GestureState.RESIZING
        activeHandle = null
        state = GestureState.IDLE
        return if (needsCleanup) {
            listOf(
                GestureEffect.Cancelled(
                    GestureCancelReason.SystemCancel,
                ),
            )
        } else {
            emptyList()
        }
    }

    /** PRESSED -> HELD, emitting lift or blocked notice. */
    private fun enterHeld(): List<GestureEffect> {
        state = GestureState.HELD
        val currentBlocked = blocked
        if (currentBlocked != null) {
            if (currentBlocked == BlockedState.DropSaving ||
                blockedNoticeShown
            ) {
                return emptyList()
            }
            blockedNoticeShown = true
            return listOf(
                GestureEffect.ShowBlockedNotice(currentBlocked),
            )
        }
        return listOf(GestureEffect.Held(surface))
    }

    private fun moveWhileHeld(
        xPx: Float,
        yPx: Float,
    ): List<GestureEffect> {
        if (blocked != null || !pastSlop(xPx, yPx)) {
            return emptyList()
        }
        if (surface == InteractionSurface.EmptyHome) {
            state = GestureState.CANCELLED
            return listOf(
                GestureEffect.Cancelled(
                    GestureCancelReason.EmptyHomeSwipe,
                ),
            )
        }
        state = GestureState.DRAGGING
        return listOf(
            GestureEffect.DragStarted(surface),
            GestureEffect.DragMoved(xPx, yPx),
        )
    }

    /** HELD + Up: popup, frame, menu, or blocked silence. */
    private fun releaseWhileHeld(): List<GestureEffect> {
        state = GestureState.IDLE
        if (blocked != null) {
            // The notice already showed at hold time (or,
            // for DropSaving, deliberately never shows).
            return emptyList()
        }
        return listOf(
            when (surface) {
                InteractionSurface.ResizableWidget ->
                    GestureEffect.ShowResizeFrame
                InteractionSurface.EmptyHome ->
                    GestureEffect.ShowEmptySpaceMenu
                InteractionSurface.PopupShortcut ->
                    // Tap launches; hold-still is not a
                    // second popup (classify parity).
                    GestureEffect.Tap(surface)
                else -> GestureEffect.ShowAppPopup(surface)
            },
        )
    }

    private fun holdReached(atMs: Long): Boolean =
        atMs - downAtMs >= tuning.holdTimeoutMs

    private fun pastSlop(xPx: Float, yPx: Float): Boolean {
        val slop = tuning.touchSlopPx
            .takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
        val dx = xPx - downXPx
        val dy = yPx - downYPx
        return dx * dx + dy * dy > slop * slop
    }

    private fun finiteOrZero(value: Float): Float =
        if (value.isFinite()) value else 0f
}
