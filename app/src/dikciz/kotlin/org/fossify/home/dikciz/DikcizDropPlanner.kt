package org.fossify.home.dikciz

import kotlin.math.abs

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
 * the dragged item's anchor snapped to the span lattice
 * (falling back to the nearest fitting anchor around the
 * aim when the lattice spot is taken, so a 2x2 widget can
 * still land in a free 2x3 hole at an odd offset),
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
    /** Caller-computed: why combine was refused (PL-6.5a, P-7). */
    val combineRefusal: CombineRefusal? = null,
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

internal data class DropPlanDetails(
    val plan: DropPlan,
    /** Snapped candidate rectangle for Fits / NoFit preview drawing. */
    val candidateCell: DikcizGridRectangle? = null,
    /** Dragged item span, for "Needs W × H free cells" messages. */
    val requiredSpan: DikcizGridSpan,
    /** Span of an occupied item under the pointer when sizes differ. */
    val conflictingSpan: DikcizGridSpan? = null,
    /** Explicit reason when combining into a folder/app was refused (PL-6.5a). */
    val combineRefusal: CombineRefusal? = null,
)

internal object DikcizDropPlanner {

    fun plan(request: DropRequest, tuning: GestureTuning): DropPlan =
        planDetailed(request, tuning).plan

    fun planDetailed(request: DropRequest, tuning: GestureTuning): DropPlanDetails {
        val span = request.dragged.span
        request.blocked?.let { blocked ->
            return DropPlanDetails(
                plan = DropPlan.Rejected(
                    reason = DropRejection.Blocked,
                    blocked = blocked,
                ),
                requiredSpan = span,
            )
        }
        request.topTarget?.let { target ->
            return DropPlanDetails(
                plan = DropPlan.TopTarget(target),
                requiredSpan = span,
            )
        }
        val page = request.page
        if (page.locked) {
            return DropPlanDetails(
                plan = DropPlan.Rejected(DropRejection.PageLocked),
                candidateCell = candidateRectangleOrNull(request),
                requiredSpan = span,
            )
        }
        val grid = page.grid
        if (request.pointerColumn !in 0 until grid.columns ||
            request.pointerRow !in 0 until grid.rows
        ) {
            return DropPlanDetails(
                plan = DropPlan.Rejected(
                    reason = DropRejection.OutOfBounds,
                    gridFailure = DikcizGridFailure.GridBounds,
                ),
                requiredSpan = span,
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
            combinePlan(request, tuning, pointerItem)?.let { plan ->
                return DropPlanDetails(
                    plan = plan,
                    candidateCell = pointerItem.cell,
                    requiredSpan = span,
                )
            }
            swapPlan(request, pointerItem)?.let { plan ->
                return DropPlanDetails(
                    plan = plan,
                    candidateCell = pointerItem.cell,
                    requiredSpan = span,
                )
            }
        }
        return placementPlanDetailed(request, pointerItem)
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

    private fun candidateRectangleOrNull(request: DropRequest): DikcizGridRectangle? {
        val grid = request.page.grid
        val span = request.dragged.span
        if (span.columnSpan > grid.columns ||
            span.rowSpan > grid.rows ||
            span.columnSpan < DikcizGridRectangle.MINIMUM_SPAN ||
            span.rowSpan < DikcizGridRectangle.MINIMUM_SPAN
        ) {
            return null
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
        return candidate.takeIf { DikcizGridLayoutEngine.isWithinBounds(grid, it) }
    }

    /**
     * The fitting anchor nearest the finger's aim (pointer
     * minus grab offset, before lattice snapping), searching
     * one cell around the aim. Null when nothing there fits
     * under the finger.
     */
    private fun nearestFittingAnchor(
        request: DropRequest,
        occupied: List<DikcizGridRectangle>,
    ): DikcizGridRectangle? {
        val grid = request.page.grid
        val span = request.dragged.span
        val aimColumn = (request.pointerColumn - request.grabColumnOffset)
            .coerceIn(0, grid.columns - span.columnSpan)
        val aimRow = (request.pointerRow - request.grabRowOffset)
            .coerceIn(0, grid.rows - span.rowSpan)
        val anchors = mutableListOf<DikcizGridRectangle>()
        for (row in aimRow - 1..aimRow + 1) {
            for (column in aimColumn - 1..aimColumn + 1) {
                anchors += DikcizGridRectangle(
                    column = column,
                    row = row,
                    columnSpan = span.columnSpan,
                    rowSpan = span.rowSpan,
                )
            }
        }
        return anchors
            .filter { cell ->
                DikcizGridLayoutEngine.isWithinBounds(grid, cell) &&
                    cell.containsCell(
                        request.pointerColumn,
                        request.pointerRow,
                    ) &&
                    !DikcizGridLayoutEngine.collides(cell, occupied)
            }
            .minWithOrNull(
                compareBy(
                    { cell ->
                        abs(cell.column - aimColumn) +
                            abs(cell.row - aimRow)
                    },
                    { cell -> abs(cell.column - aimColumn) },
                    { cell -> cell.row },
                    { cell -> cell.column },
                ),
            )
    }

    private fun placementPlanDetailed(
        request: DropRequest,
        pointerItem: DropPageItem?,
    ): DropPlanDetails {
        val page = request.page
        val grid = page.grid
        val dragged = request.dragged
        val span = dragged.span
        val candidate = candidateRectangleOrNull(request)
            ?: return DropPlanDetails(
                plan = DropPlan.Rejected(
                    reason = DropRejection.OutOfBounds,
                    gridFailure = DikcizGridFailure.GridBounds,
                ),
                requiredSpan = span,
            )
        if (dragged.sourcePageIndex == page.index &&
            candidate == dragged.sourceCell
        ) {
            return DropPlanDetails(
                plan = DropPlan.NoOpOrigin,
                candidateCell = candidate,
                requiredSpan = span,
            )
        }
        val occupied = page.items
            .filter { item -> item.id != dragged.id }
            .map { item -> item.cell }
        if (!DikcizGridLayoutEngine.collides(candidate, occupied)) {
            return DropPlanDetails(
                plan = DropPlan.MoveToCell(
                    pageIndex = page.index,
                    cell = candidate,
                    userSerial = dragged.userSerial,
                ),
                candidateCell = candidate,
                requiredSpan = span,
            )
        }
        // The lattice spot is taken, but the space the finger
        // is actually aiming at may still fit: a 2x2 widget
        // over a free 2x3 hole at an odd column snaps onto a
        // neighbour and would be refused with nowhere to land.
        // Offer the nearest fitting anchor around the aim
        // instead. It must sit under the finger, so the drop
        // never teleports to a hole beside the aim.
        nearestFittingAnchor(request, occupied)?.let { cell ->
            val plan = if (dragged.sourcePageIndex == page.index &&
                cell == dragged.sourceCell
            ) {
                DropPlan.NoOpOrigin
            } else {
                DropPlan.MoveToCell(
                    pageIndex = page.index,
                    cell = cell,
                    userSerial = dragged.userSerial,
                )
            }
            return DropPlanDetails(
                plan = plan,
                candidateCell = cell,
                requiredSpan = span,
            )
        }
        val conflictingSpan = pointerItem?.cell?.let { cell ->
            if (cell.columnSpan != span.columnSpan || cell.rowSpan != span.rowSpan) {
                DikcizGridSpan(cell.columnSpan, cell.rowSpan)
            } else {
                null
            }
        }
        val fitsNowhere = DikcizGridLayoutEngine.findFirstFree(
            grid,
            occupied,
            candidate,
        ) == null
        val plan = if (fitsNowhere && dragged.sourceCell == null) {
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
        return DropPlanDetails(
            plan = plan,
            candidateCell = candidate,
            requiredSpan = span,
            conflictingSpan = conflictingSpan,
            combineRefusal = pointerItem?.takeIf { !it.locked }?.combineRefusal,
        )
    }
}

/** Which neighbouring page an edge hover turns to (1D compatibility). */
internal enum class EdgePageTurn {
    Previous,
    Next,
}

/** Four-direction drag edge zone (PL-6.3). */
internal enum class DragEdgeDirection {
    Left,
    Right,
    Up,
    Down,
    ;

    fun toPageMoveDirection(): PageMoveDirection = when (this) {
        Left -> PageMoveDirection.Left
        Right -> PageMoveDirection.Right
        Up -> PageMoveDirection.Up
        Down -> PageMoveDirection.Down
    }

    fun opposite(): DragEdgeDirection = when (this) {
        Left -> Right
        Right -> Left
        Up -> Down
        Down -> Up
    }
}

/** Whether a page turn or empty page is available in each direction. */
internal data class EdgeAvailability(
    val left: Boolean = false,
    val right: Boolean = false,
    val up: Boolean = false,
    val down: Boolean = false,
) {
    fun isAvailable(direction: DragEdgeDirection): Boolean = when (direction) {
        DragEdgeDirection.Left -> left
        DragEdgeDirection.Right -> right
        DragEdgeDirection.Up -> up
        DragEdgeDirection.Down -> down
    }
}

/**
 * Clock-driven edge hover step (PL-6.3): [activeEdge] drives the edge glow
 * while the clock runs; [turnNow] fires after 450ms then every 900ms;
 * [nextTickInMs] tells the caller when to schedule the next clock callback
 * so holding the finger still turns pages without requiring movement.
 */
internal data class EdgeClockStep(
    val activeEdge: DragEdgeDirection?,
    val turnNow: DragEdgeDirection?,
    val nextTickInMs: Long?,
)

/**
 * Edge-hover page turning while dragging (1D + 4-direction clock-driven, PL-6.3):
 * hovering in an available edge zone turns the page after [edgeFirstTurnMs] (450ms),
 * then again after [edgeRepeatTurnMs] (900ms) on the clock for as long as the finger
 * stays. Leaving the zone, switching sides, or an unavailable side resets the timer.
 * Times are carried by the caller; no clock inside.
 */
internal class DikcizEdgeHoverTracker(
    private val tuning: GestureTuning,
) {
    private var side: EdgePageTurn? = null
    private var direction: DragEdgeDirection? = null
    private var enteredAtMs: Long = 0L
    private var turnsFired: Int = 0

    /** Edge currently running the turn clock (for edge glow), or null. */
    val activeEdge: DragEdgeDirection?
        get() = direction

    /**
     * 1D compatibility entry point (existing P2.3 tests).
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
            direction = if (currentSide == EdgePageTurn.Previous) {
                DragEdgeDirection.Left
            } else {
                DragEdgeDirection.Right
            }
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

    /**
     * PL-6.3 four-direction edge update: picks the closest available edge
     * within [GestureTuning.edgeZoneDp], starts/advances the 450ms/900ms clock,
     * and returns the active glow edge plus next clock delay.
     */
    fun updateFourWay(
        xDp: Float,
        yDp: Float,
        widthDp: Float,
        heightDp: Float,
        atMs: Long,
        available: EdgeAvailability,
        suppressTopEdge: Boolean = false,
    ): EdgeClockStep {
        val zone = tuning.edgeZoneDp
        val candidates = mutableListOf<Pair<DragEdgeDirection, Float>>()
        if (available.left && xDp < zone) {
            candidates += DragEdgeDirection.Left to xDp.coerceAtLeast(0f)
        }
        if (available.right && xDp > widthDp - zone) {
            candidates += DragEdgeDirection.Right to (widthDp - xDp).coerceAtLeast(0f)
        }
        if (!suppressTopEdge && available.up && yDp < zone) {
            candidates += DragEdgeDirection.Up to yDp.coerceAtLeast(0f)
        }
        if (available.down && yDp > heightDp - zone) {
            candidates += DragEdgeDirection.Down to (heightDp - yDp).coerceAtLeast(0f)
        }
        val current = candidates.minByOrNull { it.second }?.first
        if (current == null) {
            reset()
            return EdgeClockStep(activeEdge = null, turnNow = null, nextTickInMs = null)
        }
        if (current != direction) {
            direction = current
            side = when (current) {
                DragEdgeDirection.Left -> EdgePageTurn.Previous
                DragEdgeDirection.Right -> EdgePageTurn.Next
                else -> null
            }
            enteredAtMs = atMs
            turnsFired = 0
            return EdgeClockStep(
                activeEdge = current,
                turnNow = null,
                nextTickInMs = tuning.edgeFirstTurnMs,
            )
        }
        val dueAtMs = enteredAtMs + tuning.edgeFirstTurnMs +
            turnsFired * tuning.edgeRepeatTurnMs
        return if (atMs >= dueAtMs) {
            turnsFired++
            EdgeClockStep(
                activeEdge = current,
                turnNow = current,
                nextTickInMs = tuning.edgeRepeatTurnMs,
            )
        } else {
            EdgeClockStep(
                activeEdge = current,
                turnNow = null,
                nextTickInMs = (dueAtMs - atMs).coerceAtLeast(1L),
            )
        }
    }

    /** Clock callback with no finger movement (PL-6.3). */
    fun onClockTick(
        atMs: Long,
        available: EdgeAvailability,
    ): EdgeClockStep {
        val current = direction ?: return EdgeClockStep(null, null, null)
        if (!available.isAvailable(current)) {
            reset()
            return EdgeClockStep(null, null, null)
        }
        val dueAtMs = enteredAtMs + tuning.edgeFirstTurnMs +
            turnsFired * tuning.edgeRepeatTurnMs
        return if (atMs >= dueAtMs) {
            turnsFired++
            EdgeClockStep(
                activeEdge = current,
                turnNow = current,
                nextTickInMs = tuning.edgeRepeatTurnMs,
            )
        } else {
            EdgeClockStep(
                activeEdge = current,
                turnNow = null,
                nextTickInMs = (dueAtMs - atMs).coerceAtLeast(1L),
            )
        }
    }

    fun reset() {
        side = null
        direction = null
        turnsFired = 0
    }
}

/** Destination of a 4-direction drag edge turn (PL-6.3). */
internal sealed interface DragPageTurnTarget {
    /** Turn to an existing page in the configuration. */
    data class ExistingPage(val page: HomePage) : DragPageTurnTarget

    /**
     * Offer a transient empty page behind the last page at [position].
     * Never persisted until a drop lands on it (DR-1/DR-2).
     */
    data class OfferedEmptyPage(
        val position: PagePosition,
        val anchorPageId: String,
    ) : DragPageTurnTarget

    /** No neighbour and no empty page offered in this direction. */
    data object None : DragPageTurnTarget
}

/**
 * Pure 4-direction page-turn resolution for dragging (PL-6.3):
 * resolves exact 2D neighbours, offers one empty page behind the last
 * page when under the page cap (created only on drop), and lets the
 * user turn back from an offered empty page to its real neighbour.
 */
internal object DragPageNavigation {
    fun resolveTarget(
        configuration: HomeConfiguration,
        currentPage: HomePage,
        pendingEmptyPosition: PagePosition?,
        pendingAnchorPageId: String?,
        direction: DragEdgeDirection,
    ): DragPageTurnTarget {
        if (pendingEmptyPosition != null) {
            val targetPos = PagePosition(
                column = pendingEmptyPosition.column + direction.toPageMoveDirection().columnOffset,
                row = pendingEmptyPosition.row + direction.toPageMoveDirection().rowOffset,
            )
            val existing = configuration.pages.firstOrNull { it.position == targetPos }
                ?: if (pendingAnchorPageId != null) {
                    val anchor = configuration.pages.firstOrNull { it.id == pendingAnchorPageId }
                    if (anchor != null &&
                        isDirectionToward(pendingEmptyPosition, anchor.position, direction)
                    ) {
                        anchor
                    } else {
                        null
                    }
                } else {
                    null
                }
            return if (existing != null) {
                DragPageTurnTarget.ExistingPage(existing)
            } else {
                DragPageTurnTarget.None
            }
        }
        val exact = configuration.adjacentPage(currentPage, direction.toPageMoveDirection())
        if (exact != null) {
            return DragPageTurnTarget.ExistingPage(exact)
        }
        // Horizontal column fallback matching PageHost.neighbors (nearest row in adjacent column).
        if (direction == DragEdgeDirection.Left || direction == DragEdgeDirection.Right) {
            val columns = configuration.pagesByColumn()
            val colIndex = configuration.columnIndex(currentPage)
            val delta = if (direction == DragEdgeDirection.Right) 1 else -1
            val neighbor = columns.getOrNull(colIndex + delta)
                ?.minByOrNull { kotlin.math.abs(it.position.row - currentPage.position.row) }
            if (neighbor != null) {
                return DragPageTurnTarget.ExistingPage(neighbor)
            }
        }
        // Behind last page: offer one transient empty page (created only on drop).
        if (canOfferEmptyPage(configuration, currentPage, direction)) {
            val nextPos = PagePosition(
                column = currentPage.position.column + direction.toPageMoveDirection().columnOffset,
                row = currentPage.position.row + direction.toPageMoveDirection().rowOffset,
            )
            if (org.fossify.home.dikciz.home.PageOverviewModel.canPlaceAt(
                    configuration, nextPos.column, nextPos.row,
                )
            ) {
                return DragPageTurnTarget.OfferedEmptyPage(
                    position = nextPos,
                    anchorPageId = currentPage.id,
                )
            }
        }
        return DragPageTurnTarget.None
    }

    fun availability(
        configuration: HomeConfiguration,
        currentPage: HomePage,
        pendingEmptyPosition: PagePosition?,
        pendingAnchorPageId: String?,
    ): EdgeAvailability = EdgeAvailability(
        left = resolveTarget(
            configuration, currentPage, pendingEmptyPosition, pendingAnchorPageId,
            DragEdgeDirection.Left,
        ) !is DragPageTurnTarget.None,
        right = resolveTarget(
            configuration, currentPage, pendingEmptyPosition, pendingAnchorPageId,
            DragEdgeDirection.Right,
        ) !is DragPageTurnTarget.None,
        up = resolveTarget(
            configuration, currentPage, pendingEmptyPosition, pendingAnchorPageId,
            DragEdgeDirection.Up,
        ) !is DragPageTurnTarget.None,
        down = resolveTarget(
            configuration, currentPage, pendingEmptyPosition, pendingAnchorPageId,
            DragEdgeDirection.Down,
        ) !is DragPageTurnTarget.None,
    )

    private fun canOfferEmptyPage(
        configuration: HomeConfiguration,
        currentPage: HomePage,
        direction: DragEdgeDirection,
    ): Boolean {
        if (configuration.pages.size >= configuration.limits.maxPages) return false
        return when (direction) {
            DragEdgeDirection.Right -> {
                val maxCol = configuration.pages.maxOf { it.position.column }
                currentPage.position.column == maxCol
            }
            DragEdgeDirection.Down -> {
                val colRows = configuration.pagesInColumn(currentPage.position.column)
                colRows.size > 1 &&
                    currentPage.position.row == colRows.maxOf { it.position.row }
            }
            else -> false
        }
    }

    private fun isDirectionToward(
        from: PagePosition,
        to: PagePosition,
        direction: DragEdgeDirection,
    ): Boolean = when (direction) {
        DragEdgeDirection.Left -> to.column < from.column
        DragEdgeDirection.Right -> to.column > from.column
        DragEdgeDirection.Up -> to.row < from.row
        DragEdgeDirection.Down -> to.row > from.row
    }
}

/**
 * Pure clock-driven edge scroll state for scrollable lists during drag (PL-6.3):
 * holding the finger still in the edge band scrolls on the clock (not movement)
 * and reports [activeEdge] so the edge glows while scrolling.
 */
internal class DragListEdgeScrollState(
    private val edgeZoneDp: Float = HomeInteractionController.EDGE_ZONE_DP,
    private val initialDelayMs: Long = LIST_EDGE_INITIAL_DELAY_MS,
    private val repeatTickMs: Long = LIST_EDGE_REPEAT_TICK_MS,
) {
    var activeEdge: DragEdgeDirection? = null
        private set
    private var enteredAtMs: Long = 0L
    private var ticksFired: Int = 0

    data class Step(
        val activeEdge: DragEdgeDirection?,
        val scrollNow: DragEdgeDirection?,
        val nextTickInMs: Long?,
    )

    fun update(
        xDp: Float,
        yDp: Float,
        widthDp: Float,
        heightDp: Float,
        atMs: Long,
        canScrollLeft: Boolean = false,
        canScrollRight: Boolean = false,
        canScrollUp: Boolean = false,
        canScrollDown: Boolean = false,
    ): Step {
        val candidates = mutableListOf<Pair<DragEdgeDirection, Float>>()
        if (canScrollUp && yDp in 0f..edgeZoneDp) {
            candidates += DragEdgeDirection.Up to yDp
        }
        if (canScrollDown && yDp in (heightDp - edgeZoneDp)..heightDp) {
            candidates += DragEdgeDirection.Down to (heightDp - yDp)
        }
        if (canScrollLeft && xDp in 0f..edgeZoneDp) {
            candidates += DragEdgeDirection.Left to xDp
        }
        if (canScrollRight && xDp in (widthDp - edgeZoneDp)..widthDp) {
            candidates += DragEdgeDirection.Right to (widthDp - xDp)
        }
        val current = candidates.minByOrNull { it.second }?.first
        if (current == null) {
            reset()
            return Step(null, null, null)
        }
        if (current != activeEdge) {
            activeEdge = current
            enteredAtMs = atMs
            ticksFired = 0
            return Step(current, null, initialDelayMs)
        }
        val dueAtMs = enteredAtMs + initialDelayMs + ticksFired * repeatTickMs
        return if (atMs >= dueAtMs) {
            ticksFired++
            Step(current, current, repeatTickMs)
        } else {
            Step(current, null, (dueAtMs - atMs).coerceAtLeast(1L))
        }
    }

    fun onClockTick(
        atMs: Long,
        canScrollInActive: Boolean,
    ): Step {
        val current = activeEdge ?: return Step(null, null, null)
        if (!canScrollInActive) {
            reset()
            return Step(null, null, null)
        }
        val dueAtMs = enteredAtMs + initialDelayMs + ticksFired * repeatTickMs
        return if (atMs >= dueAtMs) {
            ticksFired++
            Step(current, current, repeatTickMs)
        } else {
            Step(current, null, (dueAtMs - atMs).coerceAtLeast(1L))
        }
    }

    fun reset() {
        activeEdge = null
        ticksFired = 0
    }

    companion object {
        const val LIST_EDGE_INITIAL_DELAY_MS = 180L
        const val LIST_EDGE_REPEAT_TICK_MS = 32L
    }
}

/**
 * Exact grab offset inside a dragged preview (PL-6.2):
 * preserves where the finger held the item so pickup never
 * jumps the item's centre to the finger (HTML cells included).
 */
internal data class DragGrabOffset(
    val xPx: Float,
    val yPx: Float,
)

internal object DragGrabGeometry {
    fun compute(
        fingerRawX: Float,
        fingerRawY: Float,
        sourceLeftPx: Float,
        sourceTopPx: Float,
        sourceWidthPx: Float,
        sourceHeightPx: Float,
        previewWidthPx: Float,
        previewHeightPx: Float,
    ): DragGrabOffset {
        val safePreviewW = previewWidthPx.takeIf { it.isFinite() && it > 0f } ?: 1f
        val safePreviewH = previewHeightPx.takeIf { it.isFinite() && it > 0f } ?: 1f
        if (!fingerRawX.isFinite() || !fingerRawY.isFinite() ||
            !sourceLeftPx.isFinite() || !sourceTopPx.isFinite() ||
            !sourceWidthPx.isFinite() || !sourceHeightPx.isFinite() ||
            sourceWidthPx <= 0f || sourceHeightPx <= 0f
        ) {
            return DragGrabOffset(safePreviewW / 2f, safePreviewH / 2f)
        }
        val localX = (fingerRawX - sourceLeftPx).coerceIn(0f, sourceWidthPx)
        val localY = (fingerRawY - sourceTopPx).coerceIn(0f, sourceHeightPx)
        val mappedX = if (kotlin.math.abs(sourceWidthPx - safePreviewW) <= 1f) {
            localX
        } else {
            (localX / sourceWidthPx) * safePreviewW
        }
        val mappedY = if (kotlin.math.abs(sourceHeightPx - safePreviewH) <= 1f) {
            localY
        } else {
            (localY / sourceHeightPx) * safePreviewH
        }
        return DragGrabOffset(
            xPx = mappedX.coerceIn(0f, safePreviewW),
            yPx = mappedY.coerceIn(0f, safePreviewH),
        )
    }
}
