package org.fossify.home.dikciz

// Drag/resize state extracted from DikcizHomeActivity (P2.3-T2).
// Mechanical move: same variables, same defaults, no behavior change.
// The activity owns one instance (dragState); the move/resize/edit
// extension controllers in DikcizWidgetMoveController.kt,
// DikcizWidgetResizeController.kt and DikcizWidgetEditActions.kt
// read and write it. P2.3-T3 adds the single-session gate
// (DikcizDragSession) beside this state.

/** Hover time before a combine (merge into group) arms during a drag. */
internal const val WIDGET_COMBINE_HOVER_MILLISECONDS = 350L

/** Pickup lift scale while a tile/widget is held or dragged. */
internal const val WIDGET_PICKUP_SCALE = 1.08f

/** Height of the top-edge move strip on content widgets. */
internal const val WIDGET_TOP_EDGE_MOVE_GESTURE_HEIGHT_DP = 24

/** Touch radius around a resize handle centre. */
internal const val WIDGET_RESIZE_TOUCH_RADIUS_DP = 24

/**
 * Every piece of mutable drag/resize state for owner A (home tiles
 * and widgets). Categories-tile drag (owner B) and group-member
 * drag (owner C) keep their own state until P2.3-T3a/T4 unify the
 * session gate; see P2.3-D0.md.
 */
internal class DikcizDragState {
    /** Open widget edit-actions popup, if any. */
    var activeWidgetEdit: ActiveWidgetEdit? = null

    /** Open resize session, if any. */
    var activeWidgetResize: ActiveWidgetResize? = null

    /** Handle currently grabbed inside the resize session. */
    var activeWidgetResizeGesture: WidgetResizeGesture? = null

    /** Widget/tile currently being dragged, if any. */
    var activeWidgetMove: ActiveWidgetMove? = null

    /** Press that may become a move (before pickup). */
    var pendingWidgetMove: PendingWidgetMove? = null

    /** True while a drop's durable config write is in flight. */
    var isWidgetDropPending = false

    /** Widget armed for two-step Move from the edit sheet. */
    var armedWidgetMoveID: String? = null

    /** One drag at a time across every owner (P2.3-T3a). */
    val session = DikcizDragSession()

    /** Session ticket for the active home move, if any. */
    var homeMoveTicket: DikcizDragSession.Ticket? = null

    /** Session ticket for the active resize grab, if any. */
    var resizeTicket: DikcizDragSession.Ticket? = null

    /** Session ticket for an external drag, if any. */
    var externalTicket: DikcizDragSession.Ticket? = null

    /**
     * True while an edge-hover page turn during a drag is
     * switching pages: that switch must not cancel the
     * drag it belongs to (P2.3-T3c).
     */
    var dragPageTurnInProgress = false
}

/**
 * Session gate for owners B/C/external (P2.3-T3a): the
 * ticket is held in [DikcizDragState.externalTicket] for
 * external drags; categories/group drags use a plain
 * begin/end pair through the same slot, since only one
 * drag can hold it at a time.
 */
internal fun DikcizHomeActivity.beginDragSession(
    owner: DragOwner,
    itemId: String,
    onCancel: (DragCancelReason) -> Unit = {},
): Boolean {
    val ticket = dragState.session.tryBegin(owner, itemId, onCancel)
        ?: return false
    dragState.externalTicket = ticket
    return true
}

internal fun DikcizHomeActivity.endDragSession() {
    dragState.externalTicket?.let(dragState.session::end)
    dragState.externalTicket = null
}
