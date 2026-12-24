package org.fossify.home.dikciz

/**
 * Pure hold-gesture classification seam (P2.1 extraction
 * boundary, plan section 4.1 item 3), extended by P2.3-T1
 * with the tuning values and blocked states the drag
 * machine consumes. The controller owns classification
 * only: no Android types, no effects, no clock. Views and
 * the activity own haptics, popup/drag/resize execution,
 * config mutation, and semantic registration. P2.2 (popup)
 * and P2.3 (drag/resize) consume [HoldOutcome] and
 * [GestureTuning] and must not re-derive thresholds.
 * Not yet wired into the live gesture detector: that swap
 * needs device feel verification (P2.3).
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

/**
 * Why a hold may not turn into an edit, in priority order:
 * the first matching state in declaration order wins when
 * several apply (E6 window adjudication section 3.4).
 * [DropSaving] is the only silent one: a drop write is
 * still in flight, so a new drag simply does not start,
 * as today. The others each get a notice in P2.3-T5.
 */
internal enum class BlockedState {
    /** Working from the last-good copy; read only. */
    LastGoodCopy,

    SafeMode,

    PageLocked,

    WidgetLocked,

    /** Previous drop still being saved; no notice. */
    DropSaving,
}

/** The individual blocked flags a caller can observe. */
internal data class BlockedFlags(
    val lastGoodCopy: Boolean = false,
    val safeMode: Boolean = false,
    val pageLocked: Boolean = false,
    val widgetLocked: Boolean = false,
    val dropSaving: Boolean = false,
)

/**
 * Every threshold the gesture machine, resize geometry
 * and drop planner use, supplied by the caller. Nothing
 * here reads a clock or the system: [holdTimeoutMs] is
 * the phone's own hold time
 * (`ViewConfiguration.getLongPressTimeout()`, which reads
 * the accessibility touch-and-hold setting), passed in so
 * a fixed value can never silently override it. The
 * remaining defaults are the shipped or adjudicated
 * values; new ones (edge zone, page-turn timing) are
 * checked for feel at Gate 0.
 */
internal data class GestureTuning(
    /** System long-press timeout, from the caller. */
    val holdTimeoutMs: Long,
    /** Pickup lift; 1.08 as shipped. None under reduced motion. */
    val liftScale: Float = HomeInteractionController.LIFT_SCALE,
    /** System touch slop in pixels, from the caller. */
    val touchSlopPx: Float = 0f,
    /** Page-edge hover zone width while dragging. */
    val edgeZoneDp: Float = HomeInteractionController.EDGE_ZONE_DP,
    /** Hover time before the first edge page turn. */
    val edgeFirstTurnMs: Long =
        HomeInteractionController.EDGE_FIRST_TURN_MS,
    /** Hover time between further edge page turns. */
    val edgeRepeatTurnMs: Long =
        HomeInteractionController.EDGE_REPEAT_TURN_MS,
    /** Hover time that arms merging two icons, as shipped. */
    val combineHoverMs: Long =
        HomeInteractionController.COMBINE_HOVER_MS,
    /** Resize handle touch target size. */
    val handleTargetDp: Float =
        HomeInteractionController.HANDLE_TARGET_DP,
)

internal enum class HoldOutcome {
    /** Released before the hold threshold: ordinary tap. */
    Tap,

    /** Hold + release still on an app surface: anchored popup. */
    AppPopup,

    /** Hold + move past touch slop: drag pickup. */
    DragPickup,

    /** Hold + release still on a resizable widget. */
    ResizeFrame,

    /** Last-good copy: explicit feedback, never silent. */
    BlockedLastGoodCopy,

    /** Safe mode: explicit feedback, never silent. */
    BlockedSafeMode,

    /** Locked page: explicit feedback, never silent. */
    BlockedPageLocked,

    /** Locked widget: explicit feedback, never silent. */
    BlockedWidgetLocked,

    /** Drop still saving: no drag, and no notice either. */
    BlockedDropSaving,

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
    val blocked: BlockedState? = null,
    val inDeclaredGestureZone: Boolean = false,
)

internal object HomeInteractionController {
    /** Shipped pickup lift (two of three live sites). */
    const val LIFT_SCALE = 1.08f
    const val REDUCED_MOTION_LIFT_SCALE = 1.0f

    /** New in P2.3; feel-checked at Gate 0. */
    const val EDGE_ZONE_DP = 32f
    const val EDGE_FIRST_TURN_MS = 450L
    const val EDGE_REPEAT_TURN_MS = 900L

    /** Shipped merge-arm hover time. */
    const val COMBINE_HOVER_MS = 350L

    /** Resize handle touch target; eight need 144dp a side. */
    const val HANDLE_TARGET_DP = 48f

    /**
     * The blocked state that applies, by the adjudicated
     * priority: last-good copy, safe mode, page locked,
     * widget locked, drop still being saved.
     */
    fun blockedState(flags: BlockedFlags): BlockedState? = when {
        flags.lastGoodCopy -> BlockedState.LastGoodCopy
        flags.safeMode -> BlockedState.SafeMode
        flags.pageLocked -> BlockedState.PageLocked
        flags.widgetLocked -> BlockedState.WidgetLocked
        flags.dropSaving -> BlockedState.DropSaving
        else -> null
    }

    fun classify(
        gesture: HoldGesture,
        tuning: GestureTuning,
    ): HoldOutcome {
        if (gesture.inDeclaredGestureZone) {
            return HoldOutcome.DeferredToGestureZone
        }
        if (gesture.holdMs < tuning.holdTimeoutMs) {
            return HoldOutcome.Tap
        }
        gesture.blocked?.let { blocked ->
            return when (blocked) {
                BlockedState.LastGoodCopy ->
                    HoldOutcome.BlockedLastGoodCopy
                BlockedState.SafeMode -> HoldOutcome.BlockedSafeMode
                BlockedState.PageLocked -> HoldOutcome.BlockedPageLocked
                BlockedState.WidgetLocked ->
                    HoldOutcome.BlockedWidgetLocked
                BlockedState.DropSaving -> HoldOutcome.BlockedDropSaving
            }
        }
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
    fun liftScale(
        reducedMotion: Boolean,
        tuning: GestureTuning,
    ): Float = if (reducedMotion) {
        REDUCED_MOTION_LIFT_SCALE
    } else {
        tuning.liftScale
    }
}
