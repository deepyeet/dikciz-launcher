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

/** Pickup lift scale while a tile/widget is held or dragged (PL-6.2). */
internal const val WIDGET_PICKUP_SCALE = HomeInteractionController.LIFT_SCALE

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

    /** Drag in from the PL-6.6 full-screen widget picker, if any. */
    var widgetPickerDrag: org.fossify.home.dikciz.widgets.WidgetPickerDrag? = null

    /** Queue for PL-6.7 restore widget reconnection ("Connect again" / "Connect all"). */
    val providerReconnectQueue = ProviderReconnectQueue()

    /** Top drop-target bar while dragging, if shown. */
    var dragTopTargetsBar: android.view.View? = null

    /** Top target currently under the finger. */
    var dragTopTarget: DropTopTarget? = null

    /** Edge-hover tracker for the active home move. */
    var homeMoveEdgeTracker: DikcizEdgeHoverTracker? = null

    /** Clock runnable driving 450ms/900ms edge turns while finger is still (PL-6.3). */
    var edgeTurnRunnable: Runnable? = null

    /** Overlay view glowing along the active edge while the turn clock runs (PL-6.3). */
    var edgeGlowView: DragEdgeGlowView? = null

    /**
     * Transient empty page offered behind the last page during a drag (PL-6.3).
     * Never saved until a drop lands on it (DR-1/DR-2).
     */
    var pendingEmptyPage: PendingDragPage? = null

    /** Page the active home move started on. */
    var homeMoveSourcePageID: String? = null

    /** Whole-widget hold candidate (P2.3-T3b), if any. */
    var wholeWidgetHold: WholeWidgetHold? = null

    /** Resize frame overlay view (PL-6.4: single moving frame + outside fill buttons), if shown. */
    var resizeFrameView: ResizeFrameOverlayView? = null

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

    /** Exact raw screen coordinates of the active finger touch. */
    var lastActivityRawX: Float = 0f
    var lastActivityRawY: Float = 0f
    var hasActivityPointerPos: Boolean = false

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
    /** Folder member drag (PL-6.1): removes from source group on drop. */
    val sourceGroupPageId: String? = null,
    val sourceGroupId: String? = null,
) {
    var preview: android.widget.ImageView? = null
    var lastRawX: Float = 0f
    var lastRawY: Float = 0f
    var originRawX: Float = 0f
    var originRawY: Float = 0f
    var grabOffsetX: Float = 0f
    var grabOffsetY: Float = 0f
    var hasCustomGrabOffset: Boolean = false
    var combineTargetID: String? = null
    var combineHoverSinceMs: Long = 0L
    var combineHoverRunnable: Runnable? = null
    var combineArmedTargetID: String? = null
    var combineRingAnimator: android.animation.ValueAnimator? = null
    var lastPlanDetails: DropPlanDetails? = null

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
 * Transient empty page offered behind the last page while dragging (PL-6.3).
 * Exists only in the view hierarchy during the drag; persisted only on drop.
 */
internal class PendingDragPage(
    val id: String,
    val position: PagePosition,
    val anchorPageId: String,
    val canvas: DikcizPageGridLayout,
)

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
