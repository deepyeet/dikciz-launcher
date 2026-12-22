package org.fossify.home.dikciz

/**
 * Pure hold-gesture classification seam (P2.1 extraction
 * boundary, plan section 4.1 item 3). The controller owns
 * classification only: no Android types, no effects. Views
 * and the activity own haptics, popup/drag/resize execution,
 * config mutation, and semantic registration. P2.2 (popup)
 * and P2.3 (drag/resize) consume [HoldOutcome] and must not
 * re-derive thresholds. Not yet wired into the live gesture
 * detector: that swap needs device feel verification (P2.3).
 */
internal enum class InteractionSurface {
    HomeAppTile,
    GroupMember,
    DrawerCell,
    DockCell,
    FrequentCell,
    CategoryTile,
    PopupShortcut,
    ResizableWidget,
    HtmlAppCell,
    EmptyHome,
}

internal enum class HoldOutcome {
    /** Released before the hold threshold: ordinary tap. */
    Tap,

    /** Hold + release still on an app surface: anchored popup. */
    AppPopup,

    /** Hold + move past touch slop: drag pickup. */
    DragPickup,

    /** Hold + release still on a resizable widget. */
    ResizeFrame,

    /** Locked page/widget: explicit feedback, never silent. */
    BlockedLocked,

    /** Safe mode: explicit feedback, never silent. */
    BlockedSafeMode,

    /** Inside a declared HTML gesture zone: widget owns it. */
    DeferredToGestureZone,

    /** Hold + release on empty home: empty-space menu strip. */
    EmptySpaceMenu,

    /**
     * Hold + move on empty home: nothing to pick up, and the
     * move belongs to page swipe/scroll. Never DragPickup.
     */
    Cancelled,
}

internal data class HoldGesture(
    val surface: InteractionSurface,
    val holdMs: Long,
    val movementPx: Float,
    val touchSlopPx: Float,
    val locked: Boolean = false,
    val safeMode: Boolean = false,
    val inDeclaredGestureZone: Boolean = false,
)

internal object HomeInteractionController {
    const val HOLD_THRESHOLD_MS = 350L
    const val LIFT_SCALE = 1.06f
    const val REDUCED_MOTION_LIFT_SCALE = 1.0f
    const val EDGE_HOVER_FLIP_MS = 450L

    fun classify(gesture: HoldGesture): HoldOutcome {
        if (gesture.inDeclaredGestureZone) {
            return HoldOutcome.DeferredToGestureZone
        }
        if (gesture.holdMs < HOLD_THRESHOLD_MS) {
            return HoldOutcome.Tap
        }
        if (gesture.safeMode) return HoldOutcome.BlockedSafeMode
        if (gesture.locked) return HoldOutcome.BlockedLocked
        // NaN movement/slop (synthetic events) counts as
        // still, never as a drag.
        val movement = gesture.movementPx.takeIf { it.isFinite() } ?: 0f
        val slop = gesture.touchSlopPx.takeIf { it.isFinite() }
            ?.coerceAtLeast(0f) ?: 0f
        if (movement > slop) {
            return if (gesture.surface == InteractionSurface.EmptyHome) {
                HoldOutcome.Cancelled
            } else {
                HoldOutcome.DragPickup
            }
        }
        return when (gesture.surface) {
            InteractionSurface.ResizableWidget -> HoldOutcome.ResizeFrame
            InteractionSurface.EmptyHome -> HoldOutcome.EmptySpaceMenu
            // Shortcut row: tap launches; hold-still is not a
            // second popup (hold+move already returned drag).
            InteractionSurface.PopupShortcut -> HoldOutcome.Tap
            else -> HoldOutcome.AppPopup
        }
    }

    /** Uniform lift on hold; none under reduced motion. */
    fun liftScale(reducedMotion: Boolean): Float =
        if (reducedMotion) REDUCED_MOTION_LIFT_SCALE else LIFT_SCALE
}
