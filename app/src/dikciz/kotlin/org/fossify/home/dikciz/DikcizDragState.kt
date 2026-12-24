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

    /** Drag in from another surface (P2.3-T4), if any. */
    var externalDrag: ExternalDrag? = null

    /** Top drop-target bar while dragging, if shown. */
    var dragTopTargetsBar: android.view.View? = null

    /** Top target currently under the finger. */
    var dragTopTarget: DropTopTarget? = null

    /** Edge-hover tracker for the active home move. */
    var homeMoveEdgeTracker: DikcizEdgeHoverTracker? = null

    /** Page the active home move started on. */
    var homeMoveSourcePageID: String? = null

    /** Whole-widget hold candidate (P2.3-T3b), if any. */
    var wholeWidgetHold: WholeWidgetHold? = null

    /** Resize frame overlay view (P2.3-T3b), if shown. */
    var resizeFrameView: android.view.View? = null

    /**
     * Widget the resize frame belongs to, recorded when
     * shown: hide must unregister its semantic IDs even
     * after edit/resize state has moved on (P2.3 review).
     */
    var resizeFrameWidgetID: String? = null

    /**
     * Pointers currently down in the activity window,
     * tracked in dispatchTouchEvent. Synthetic cancels
     * dispatched straight to a widget view bypass activity
     * dispatch and do not clear this, which is what makes
     * it finger-down proof for HTML startAppDrag
     * (P2.3 review B3).
     */
    var activityPointerCount: Int = 0

    /**
     * Views that own their own hold gestures (drawer/dock/
     * Frequent/popup drag sources, P2.3 review B4). A
     * whole-widget hold candidate must never be created
     * for a content widget underneath one of these: its
     * hold+release popup would be hijacked by the resize
     * frame. Weak keys: recycled cells drop out.
     */
    val externalDragSourceViews: MutableSet<android.view.View> =
        java.util.Collections.newSetFromMap(
            java.util.WeakHashMap(),
        )
}

/** An app/shortcut being dragged in from another surface. */
internal class ExternalDrag(
    val application: DikcizLaunchableApp,
    val shortcutId: String?,
    val shortcutLabel: String?,
    val surface: InteractionSurface,
    val edgeTracker: DikcizEdgeHoverTracker,
) {
    var preview: android.widget.ImageView? = null
    var lastRawX: Float = 0f
    var lastRawY: Float = 0f
    var combineTargetID: String? = null
    var combineHoverSinceMs: Long = 0L

    /**
     * Popup shortcut drag (P2.3 review B3): the touch
     * stream belongs to the popup window, not the
     * activity, so the source row's listener owns
     * MOVE/UP/CANCEL and activity dispatch must never
     * consume them (a later unrelated tap's UP would
     * otherwise commit a stale drag).
     */
    var sourceOwnsTouch: Boolean = false

    /**
     * Source-surface drag-ended callback (popup shortcut
     * rows). clearExternalDrag invokes it with `false`
     * on every clear — drop, touch cancel, session
     * cancelAll (Home/screen-off/page change) and detach —
     * so a popup hidden for the drag is never left at
     * alpha 0 intercepting touches (P2.3 re-review).
     * Restore is idempotent; the drop dismissal stays
     * with the source listener's own `true` call after UP.
     */
    var onDragEnded: (Boolean) -> Unit = {}
}

/** Press on a content widget that may become a hold-drag. */
internal class WholeWidgetHold(
    val widget: HomeWidget,
    val widgetView: android.view.View,
    val downRawX: Float,
    val downRawY: Float,
    val downAtMs: Long,
) {
    var held: Boolean = false
    var noticeShown: Boolean = false
    var runnable: Runnable? = null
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

/**
 * Transfers the session held in the external slot (e.g. a
 * category tile drag) to a new owner in the same slot
 * (P2.3 review B2). False changes nothing: the current
 * owner keeps dragging.
 */
internal fun DikcizHomeActivity.transferDragSession(
    owner: DragOwner,
    itemId: String,
    onCancel: (DragCancelReason) -> Unit = {},
): Boolean {
    val current = dragState.externalTicket ?: return false
    val next = dragState.session.transfer(
        current, owner, itemId, onCancel,
    ) ?: return false
    dragState.externalTicket = next
    return true
}
