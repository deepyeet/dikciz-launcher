package org.fossify.home.dikciz

/**
 * Pure release decision for a categories-widget tile touch
 * (P2.3-X1). The view owns translation, highlight and
 * auto-scroll; this function owns what the end of the
 * gesture means, so the cancel rule is table-testable
 * without Android types.
 *
 * The rule that matters: a cancelled gesture commits
 * nothing. Android's ACTION_CANCEL contract is that the
 * receiver should not perform any action it normally
 * would on release, yet the tile touch handler used to
 * fold cancel into the release branch, so a system-aborted
 * drag over a category chip moved the app there, and a
 * cancelled hold opened the app popup. A second finger
 * landing mid-gesture is a cancel for the same reason:
 * the gesture the user started is no longer the gesture
 * being tracked.
 */
internal enum class CategoryTileReleaseEvent {
    /** Finger lifted normally (ACTION_UP). */
    Up,

    /** System aborted the gesture (ACTION_CANCEL). */
    Cancel,

    /** A second finger landed (ACTION_POINTER_DOWN). */
    SecondFinger,
}

internal enum class CategoryTileReleaseOutcome {
    /** Move the entry to the category under the finger. */
    MoveToCategory,

    /** Held still, then released: open the app popup. */
    OpenAppPopup,

    /** Plain tap: launch the app. */
    Launch,

    /** Dragged to nowhere, or any cancel: change nothing. */
    Nothing,
}

/**
 * Decides the outcome of ending a category-tile touch.
 *
 * @param event how the gesture ended.
 * @param dragging the tile had been picked up and moved
 *   past touch slop.
 * @param held the long-press had armed the tile but it had
 *   not been dragged. Ignored while [dragging], which
 *   implies the tile was armed first.
 * @param overCategory a category chip is under the finger.
 * @param editingEnabled category membership may change
 *   right now (not locked, not safe mode). Read at release
 *   time, so a lock engaging mid-drag still blocks the
 *   move. It does not block the popup: a held release on a
 *   locked page opens the popup editing-disabled, as
 *   before.
 */
internal fun categoryTileReleaseOutcome(
    event: CategoryTileReleaseEvent,
    dragging: Boolean,
    held: Boolean,
    overCategory: Boolean,
    editingEnabled: Boolean,
): CategoryTileReleaseOutcome {
    if (event != CategoryTileReleaseEvent.Up) {
        return CategoryTileReleaseOutcome.Nothing
    }
    return when {
        dragging && overCategory && editingEnabled ->
            CategoryTileReleaseOutcome.MoveToCategory
        dragging -> CategoryTileReleaseOutcome.Nothing
        held -> CategoryTileReleaseOutcome.OpenAppPopup
        else -> CategoryTileReleaseOutcome.Launch
    }
}
