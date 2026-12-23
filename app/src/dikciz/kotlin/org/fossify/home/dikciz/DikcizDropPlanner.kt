package org.fossify.home.dikciz

/**
 * Pure drop planning (P2.3-T1): given what is being
 * dragged, the page under the finger, and where the
 * finger is, decide what a drop would do. No Android
 * types, no clock, no config mutation. The caller
 * executes a plan as exactly one save (DR-2); a rejected
 * or no-op plan changes nothing and says why (DR-1).
 *
 * Rules mirror the shipped drag where one exists:
 * combine is aimed with the finger and arms after the
 * hover time, swap trades cells with an equal-span
 * neighbour on the same page, plain placement follows
 * the dragged item's anchor snapped to the span lattice,
 * and a locked target widget is never a combine or swap
 * partner. New surfaces (drawer, dock, Frequent,
 * shortcut rows, HTML cells, group members) drag an item
 * with no source cell: it can combine or land on a free
 * cell, never swap, and its work-profile user serial
 * rides through the plan unchanged (DR-6).
 *
 * Eligibility flags are the caller's, computed from the
 * model (`canSwapWidgetCells`, `groupedComponents`), so
 * quarantine and grouping rules stay in one place.
 */

/** A drop target pinned at the top of the screen. */
internal enum class DropTopTarget {
    Remove,
    Uninstall,
    AppInfo,
}

/** One item already on the target page. */
internal data class DropPageItem(
    val id: String,
    val cell: DikcizGridRectangle,
    val locked: Boolean = false,
    /** Caller-computed: equal span, not quarantined, etc. */
    val canSwap: Boolean = false,
    /** Caller-computed: grouping this pair is legal. */
    val canCombine: Boolean = false,
)

/** The page under the finger. */
internal data class DropPage(
    val index: Int,
    val grid: DikcizNativeGrid,
    val items: List<DropPageItem>,
    val locked: Boolean = false,
)

/**
 * What is being dragged. [sourceCell] and
 * [sourcePageIndex] are null for items dragged in from
 * another surface, which have no cell to trade or return
 * to. [userSerial] preserves the work profile (DR-6);
 * personal is the caller's default serial value.
 */
internal data class DraggedDropItem(
    val id: String?,
    val span: DikcizGridSpan,
    val sourcePageIndex: Int? = null,
    val sourceCell: DikcizGridRectangle? = null,
    val userSerial: Long = 0L,
)

internal enum class DropRejection {
    /** Source-side blocked state; see the plan's blocked. */
    Blocked,

    /** Dropping on this page is refused; it is locked. */
    PageLocked,

    /** Finger is outside the grid and off every target. */
    OutOfBounds,

    /** Candidate cell collides and no swap/combine applies. */
    Collision,

    /** No free rectangle of this span anywhere on the page. */
    PageFull,
}

internal sealed interface DropPlan {
    /** Land on [cell] of [pageIndex]; one save. */
    data class MoveToCell(
        val pageIndex: Int,
        val cell: DikcizGridRectangle,
        val userSerial: Long,
    ) : DropPlan

    /** Trade cells with [partnerId] on the same page. */
    data class SwapWith(
        val partnerId: String,
        val cell: DikcizGridRectangle,
        val partnerCell: DikcizGridRectangle,
    ) : DropPlan

    /** Merge into [targetId]; the target keeps its cell. */
    data class CombineWith(
        val targetId: String,
        val userSerial: Long,
    ) : DropPlan

    /**
     * Preview only: hovering a combine target that has
     * not armed yet. Committing now would not combine.
     */
    data class CombinePending(
        val targetId: String,
        val remainingMs: Long,
    ) : DropPlan

    /** Dropped on a top target. */
    data class TopTarget(val target: DropTopTarget) : DropPlan

    /** Dropped back on the origin cell: no save, no undo. */
    data object NoOpOrigin : DropPlan

    /** Refused; layout unchanged, [reason] is user-facing. */
    data class Rejected(
        val reason: DropRejection,
        val blocked: BlockedState? = null,
        val gridFailure: DikcizGridFailure? = null,
    ) : DropPlan
}

internal data class DropRequest(
    val dragged: DraggedDropItem,
    val page: DropPage,
    /** Grid cell under the finger; may be outside the grid. */
    val pointerColumn: Int,
    val pointerRow: Int,
    /** Grab point inside the dragged span, in cells. */
    val grabColumnOffset: Int = 0,
    val grabRowOffset: Int = 0,
    /** Top target under the finger, if any. Wins over cells. */
    val topTarget: DropTopTarget? = null,
    /** Source-side blocked state, resolved by priority. */
    val blocked: BlockedState? = null,
    /** How long the finger has hovered the pointer item. */
    val combineHoverMs: Long = 0L,
    /** True at finger-up; false while previewing the drag. */
    val committing: Boolean = true,
)

internal object DikcizDropPlanner {

    fun plan(request: DropRequest, tuning: GestureTuning): DropPlan {
        request.blocked?.let { blocked ->
            return DropPlan.Rejected(
                reason = DropRejection.Blocked,
                blocked = blocked,
            )
        }
        request.topTarget?.let { target ->
            return DropPlan.TopTarget(target)
        }
        val page = request.page
        if (page.locked) {
            return DropPlan.Rejected(DropRejection.PageLocked)
        }
        val grid = page.grid
        if (request.pointerColumn !in 0 until grid.columns ||
            request.pointerRow !in 0 until grid.rows
        ) {
            return DropPlan.Rejected(
                reason = DropRejection.OutOfBounds,
                gridFailure = DikcizGridFailure.GridBounds,
            )
        }
        val dragged = request.dragged
        val pointerItem = page.items.firstOrNull { item ->
            item.id != dragged.id &&
                item.cell.containsCell(
                    request.pointerColumn,
                    request.pointerRow,
                )
        }
        if (pointerItem != null && !pointerItem.locked) {
            combinePlan(request, tuning, pointerItem)?.let {
                return it
            }
            swapPlan(request, pointerItem)?.let { return it }
        }
        return placementPlan(request)
    }

    private fun combinePlan(
        request: DropRequest,
        tuning: GestureTuning,
        target: DropPageItem,
    ): DropPlan? {
        if (!target.canCombine) {
            return null
        }
        if (request.combineHoverMs >= tuning.combineHoverMs) {
            return DropPlan.CombineWith(
                targetId = target.id,
                userSerial = request.dragged.userSerial,
            )
        }
        if (!request.committing) {
            return DropPlan.CombinePending(
                targetId = target.id,
                remainingMs =
                    tuning.combineHoverMs - request.combineHoverMs,
            )
        }
        // Committing before the hover armed: no combine.
        // Fall through; swap is normally ineligible for a
        // combine pair, so this lands as a collision.
        return null
    }

    private fun swapPlan(
        request: DropRequest,
        target: DropPageItem,
    ): DropPlan? {
        val dragged = request.dragged
        val sourceCell = dragged.sourceCell ?: return null
        if (!target.canSwap ||
            dragged.sourcePageIndex != request.page.index
        ) {
            return null
        }
        // The trade is only sound when both spans match;
        // the caller's flag should already say so, and the
        // planner does not trust it blindly.
        if (target.cell.columnSpan != sourceCell.columnSpan ||
            target.cell.rowSpan != sourceCell.rowSpan
        ) {
            return null
        }
        return DropPlan.SwapWith(
            partnerId = target.id,
            cell = target.cell,
            partnerCell = sourceCell,
        )
    }

    private fun placementPlan(request: DropRequest): DropPlan {
        val page = request.page
        val grid = page.grid
        val dragged = request.dragged
        val span = dragged.span
        if (span.columnSpan > grid.columns ||
            span.rowSpan > grid.rows ||
            span.columnSpan < DikcizGridRectangle.MINIMUM_SPAN ||
            span.rowSpan < DikcizGridRectangle.MINIMUM_SPAN
        ) {
            return DropPlan.Rejected(
                reason = DropRejection.OutOfBounds,
                gridFailure = DikcizGridFailure.GridBounds,
            )
        }
        val anchorColumn = DikcizGridLayoutEngine.snapAnchor(
            request.pointerColumn - request.grabColumnOffset,
            span.columnSpan,
            grid.columns,
        )
        val anchorRow = DikcizGridLayoutEngine.snapAnchor(
            request.pointerRow - request.grabRowOffset,
            span.rowSpan,
            grid.rows,
        )
        val candidate = DikcizGridRectangle(
            column = anchorColumn,
            row = anchorRow,
            columnSpan = span.columnSpan,
            rowSpan = span.rowSpan,
        )
        if (!DikcizGridLayoutEngine.isWithinBounds(grid, candidate)) {
            return DropPlan.Rejected(
                reason = DropRejection.OutOfBounds,
                gridFailure = DikcizGridFailure.GridBounds,
            )
        }
        if (dragged.sourcePageIndex == page.index &&
            candidate == dragged.sourceCell
        ) {
            return DropPlan.NoOpOrigin
        }
        val occupied = page.items
            .filter { item -> item.id != dragged.id }
            .map { item -> item.cell }
        if (!DikcizGridLayoutEngine.collides(candidate, occupied)) {
            return DropPlan.MoveToCell(
                pageIndex = page.index,
                cell = candidate,
                userSerial = dragged.userSerial,
            )
        }
        val fitsNowhere = DikcizGridLayoutEngine.findFirstFree(
            grid,
            occupied,
            candidate,
        ) == null
        return if (fitsNowhere && dragged.sourceCell == null) {
            DropPlan.Rejected(
                reason = DropRejection.PageFull,
                gridFailure = DikcizGridFailure.PageFull,
            )
        } else {
            DropPlan.Rejected(
                reason = DropRejection.Collision,
                gridFailure = DikcizGridFailure.GridCollision,
            )
        }
    }
}

/** Which neighbouring page an edge hover turns to. */
internal enum class EdgePageTurn {
    Previous,
    Next,
}

/**
 * Edge-hover page turning while dragging: hovering in
 * the edge zone turns the page after the first-turn
 * delay, then again after the repeat delay for as long
 * as the finger stays. Leaving the zone, switching
 * sides, or a side with no neighbour resets the timer.
 * Times are carried by the caller; no clock inside.
 */
internal class DikcizEdgeHoverTracker(
    private val tuning: GestureTuning,
) {
    private var side: EdgePageTurn? = null
    private var enteredAtMs: Long = 0L
    private var turnsFired: Int = 0

    /**
     * Feeds the finger position. Returns the turn to make
     * now, or null. [canTurnPrevious]/[canTurnNext] say
     * whether a neighbouring page exists; at the last
     * page there is no turn and no new page.
     */
    fun update(
        xDp: Float,
        screenWidthDp: Float,
        atMs: Long,
        canTurnPrevious: Boolean,
        canTurnNext: Boolean,
    ): EdgePageTurn? {
        val currentSide = when {
            xDp < tuning.edgeZoneDp && canTurnPrevious ->
                EdgePageTurn.Previous
            xDp > screenWidthDp - tuning.edgeZoneDp &&
                canTurnNext -> EdgePageTurn.Next
            else -> null
        }
        if (currentSide == null) {
            reset()
            return null
        }
        if (currentSide != side) {
            side = currentSide
            enteredAtMs = atMs
            turnsFired = 0
            return null
        }
        val dueAtMs = enteredAtMs + tuning.edgeFirstTurnMs +
            turnsFired * tuning.edgeRepeatTurnMs
        if (atMs < dueAtMs) {
            return null
        }
        turnsFired++
        return currentSide
    }

    fun reset() {
        side = null
        turnsFired = 0
    }
}
