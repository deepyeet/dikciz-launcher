package org.fossify.home.dikciz

/**
 * One drag at a time (P2.3-T3a, DR-3).
 *
 * Three components own drag state today (activity widget
 * move, categories tile, group member; P2.3-D0) and T4
 * adds external sources. They keep their own drawing and
 * rules, but each must ask this session before its drag
 * really starts (after hold and movement, not on touch).
 * The session is pure and main-thread only: no Android
 * types, no clock, no layout. A refused [tryBegin]
 * changes nothing. [cancelAll] calls the active owner's
 * cancel callback exactly once, so a cancelled drag
 * leaves the layout byte-identical (DR-1).
 */
internal enum class DragOwner {
    HOME_ITEM,
    WIDGET_RESIZE,
    CATEGORY_TILE,
    GROUP_MEMBER,
    EXTERNAL_APP,
    LIST_ITEM,
}

/** Why a drag session was cancelled from outside. */
internal enum class DragCancelReason {
    PageChanged,
    HomePressed,
    ScreenOff,
    ActivityStopped,
    Rotation,
    BlockedEngaged,
    TargetUninstalled,
    SystemCancel,
    SecondFinger,
}

internal class DikcizDragSession {

    /** Proof of ownership; an old ticket does nothing. */
    internal class Ticket internal constructor(
        val owner: DragOwner,
        val itemId: String,
        internal val generation: Long,
    )

    private var current: Ticket? = null
    private var onCancel: ((DragCancelReason) -> Unit)? = null
    private var committing: Boolean = false
    private var nextGeneration: Long = 0L

    /** The owner currently dragging, or null. */
    val active: DragOwner?
        get() = current?.owner

    /** True while a drop is being saved; no new drag. */
    val isCommitting: Boolean
        get() = committing

    /**
     * Begins a drag for [owner] over [itemId], or returns
     * null when somebody else drags or a drop is being
     * saved. [onCancel] runs exactly once if [cancelAll]
     * ends this drag; it must restore the item and save
     * nothing.
     */
    fun tryBegin(
        owner: DragOwner,
        itemId: String,
        onCancel: (DragCancelReason) -> Unit,
    ): Ticket? {
        if (current != null || committing) {
            return null
        }
        val ticket = Ticket(owner, itemId, ++nextGeneration)
        current = ticket
        this.onCancel = onCancel
        return ticket
    }

    /**
     * Hands the drag from [ticket]'s owner to a new owner
     * without ever freeing the session (P2.3 review B2:
     * category tile lift to Home). The old ticket goes
     * stale, the old cancel callback is discarded without
     * running, and exactly one drag exists throughout.
     * Returns the new ticket, or null — changing nothing —
     * when [ticket] is not current or a drop is committing.
     */
    fun transfer(
        ticket: Ticket,
        owner: DragOwner,
        itemId: String,
        onCancel: (DragCancelReason) -> Unit,
    ): Ticket? {
        if (current !== ticket || committing) {
            return null
        }
        val next = Ticket(owner, itemId, ++nextGeneration)
        current = next
        this.onCancel = onCancel
        return next
    }

    /**
     * The drop is being saved; no new drag until [end].
     * Only the current ticket may commit.
     */
    fun commitStarted(ticket: Ticket) {
        if (current === ticket) {
            committing = true
        }
    }

    /** Ends the drag. An old ticket does nothing. */
    fun end(ticket: Ticket) {
        if (current !== ticket) {
            return
        }
        current = null
        onCancel = null
        committing = false
    }

    /**
     * Cancels the active drag, if any: [onCancel] runs
     * exactly once and the session is empty afterwards,
     * even if the callback itself touches the session.
     * A committing drop is not cancelled: its save is
     * already the one undo step (DR-2) and must finish.
     */
    fun cancelAll(reason: DragCancelReason) {
        val callback = onCancel
        if (current == null || committing) {
            return
        }
        current = null
        onCancel = null
        committing = false
        callback?.invoke(reason)
    }
}
