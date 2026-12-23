package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * P2.3-T1 drop planner table: move/swap/combine/top
 * targets, every rejection with its reason, cross-page
 * and external drags, work-profile serial preserved
 * (DR-6), and edge-hover page turning.
 */
class DikcizDropPlannerTest {

    private val tuning = GestureTuning(holdTimeoutMs = 500)
    private val grid = DikcizNativeGrid(
        columns = 8,
        rows = 6,
        gapDP = 8,
        outerPaddingDP = 12,
    )

    private fun item(
        id: String,
        column: Int,
        row: Int,
        columnSpan: Int = 2,
        rowSpan: Int = 2,
        locked: Boolean = false,
        canSwap: Boolean = false,
        canCombine: Boolean = false,
    ) = DropPageItem(
        id = id,
        cell = DikcizGridRectangle(
            column,
            row,
            columnSpan,
            rowSpan,
        ),
        locked = locked,
        canSwap = canSwap,
        canCombine = canCombine,
    )

    private fun page(
        items: List<DropPageItem> = emptyList(),
        index: Int = 0,
        locked: Boolean = false,
    ) = DropPage(
        index = index,
        grid = grid,
        items = items,
        locked = locked,
    )

    private fun dragged(
        sourcePageIndex: Int? = 0,
        sourceCell: DikcizGridRectangle? =
            DikcizGridRectangle(0, 0, 2, 2),
        userSerial: Long = 0L,
    ) = DraggedDropItem(
        id = "dragged",
        span = DikcizGridSpan(2, 2),
        sourcePageIndex = sourcePageIndex,
        sourceCell = sourceCell,
        userSerial = userSerial,
    )

    private fun plan(request: DropRequest) =
        DikcizDropPlanner.plan(request, tuning)

    @Test
    fun moveToFreeCellSnapsToSpanLattice() {
        // Pointer in column 3 with a 2-wide span on an
        // 8-column grid lands at column 4 (lattice), as
        // shipped.
        val result = plan(
            DropRequest(
                dragged = dragged(),
                page = page(
                    listOf(item("dragged", 0, 0)),
                ),
                pointerColumn = 3,
                pointerRow = 2,
            ),
        )
        assertEquals(
            DropPlan.MoveToCell(
                pageIndex = 0,
                cell = DikcizGridRectangle(4, 2, 2, 2),
                userSerial = 0L,
            ),
            result,
        )
    }

    @Test
    fun grabOffsetShiftsAnchor() {
        val result = plan(
            DropRequest(
                dragged = dragged(),
                page = page(listOf(item("dragged", 0, 0))),
                pointerColumn = 5,
                pointerRow = 3,
                grabColumnOffset = 1,
                grabRowOffset = 1,
            ),
        )
        assertEquals(
            DropPlan.MoveToCell(
                0,
                DikcizGridRectangle(4, 2, 2, 2),
                0L,
            ),
            result,
        )
    }

    @Test
    fun originCellIsNoOp() {
        val result = plan(
            DropRequest(
                dragged = dragged(),
                page = page(listOf(item("dragged", 0, 0))),
                pointerColumn = 0,
                pointerRow = 0,
            ),
        )
        assertEquals(DropPlan.NoOpOrigin, result)
    }

    @Test
    fun collisionAndOutOfBoundsSayWhy() {
        val occupied = page(
            listOf(
                item("dragged", 0, 0),
                item("other", 4, 2),
            ),
        )
        assertEquals(
            DropPlan.Rejected(
                DropRejection.Collision,
                gridFailure = DikcizGridFailure.GridCollision,
            ),
            plan(
                DropRequest(
                    dragged = dragged(),
                    page = occupied,
                    pointerColumn = 4,
                    pointerRow = 2,
                ),
            ),
        )
        assertEquals(
            DropPlan.Rejected(
                DropRejection.OutOfBounds,
                gridFailure = DikcizGridFailure.GridBounds,
            ),
            plan(
                DropRequest(
                    dragged = dragged(),
                    page = occupied,
                    pointerColumn = 8,
                    pointerRow = 2,
                ),
            ),
        )
        // Span larger than the grid never throws.
        assertEquals(
            DropRejection.OutOfBounds,
            (
                plan(
                    DropRequest(
                        dragged = DraggedDropItem(
                            id = "big",
                            span = DikcizGridSpan(9, 2),
                        ),
                        page = page(),
                        pointerColumn = 0,
                        pointerRow = 0,
                    ),
                ) as DropPlan.Rejected
                ).reason,
        )
    }

    @Test
    fun externalDragOnFullPageIsPageFull() {
        val full = page(
            listOf(
                item("a", 0, 0, 8, 3),
                item("b", 0, 3, 8, 3),
            ),
        )
        assertEquals(
            DropPlan.Rejected(
                DropRejection.PageFull,
                gridFailure = DikcizGridFailure.PageFull,
            ),
            plan(
                DropRequest(
                    dragged = dragged(
                        sourcePageIndex = null,
                        sourceCell = null,
                    ),
                    page = full,
                    pointerColumn = 0,
                    pointerRow = 0,
                ),
            ),
        )
    }

    @Test
    fun swapSamePageOnlyWithEqualSpan() {
        val partner = item("partner", 4, 0, canSwap = true)
        val samePage = plan(
            DropRequest(
                dragged = dragged(),
                page = page(
                    listOf(item("dragged", 0, 0), partner),
                ),
                pointerColumn = 4,
                pointerRow = 0,
            ),
        )
        assertEquals(
            DropPlan.SwapWith(
                partnerId = "partner",
                cell = DikcizGridRectangle(4, 0, 2, 2),
                partnerCell = DikcizGridRectangle(0, 0, 2, 2),
            ),
            samePage,
        )
        // Cross-page: no swap (the partner would have to
        // change pages); collision instead.
        val crossPage = plan(
            DropRequest(
                dragged = dragged(),
                page = page(listOf(partner), index = 1),
                pointerColumn = 4,
                pointerRow = 0,
            ),
        )
        assertEquals(
            DropRejection.Collision,
            (crossPage as DropPlan.Rejected).reason,
        )
        // External drag has no cell to trade.
        val external = plan(
            DropRequest(
                dragged = dragged(
                    sourcePageIndex = null,
                    sourceCell = null,
                ),
                page = page(listOf(partner)),
                pointerColumn = 4,
                pointerRow = 0,
            ),
        )
        assertEquals(
            DropRejection.Collision,
            (external as DropPlan.Rejected).reason,
        )
        // Span mismatch refuses even if the flag lies.
        val mismatched = plan(
            DropRequest(
                dragged = dragged(),
                page = page(
                    listOf(
                        item("dragged", 0, 0),
                        item(
                            "wide",
                            4,
                            0,
                            columnSpan = 4,
                            canSwap = true,
                        ),
                    ),
                ),
                pointerColumn = 4,
                pointerRow = 0,
            ),
        )
        assertEquals(
            DropRejection.Collision,
            (mismatched as DropPlan.Rejected).reason,
        )
    }

    @Test
    fun combineArmsAfterHover() {
        val target = item("target", 4, 0, canCombine = true)
        val targetPage = page(
            listOf(item("dragged", 0, 0), target),
        )
        fun request(hoverMs: Long, committing: Boolean) =
            DropRequest(
                dragged = dragged(userSerial = 10L),
                page = targetPage,
                pointerColumn = 4,
                pointerRow = 0,
                combineHoverMs = hoverMs,
                committing = committing,
            )
        // Preview before the hover arms.
        assertEquals(
            DropPlan.CombinePending("target", 350L),
            plan(request(0L, committing = false)),
        )
        assertEquals(
            DropPlan.CombinePending("target", 1L),
            plan(request(349L, committing = false)),
        )
        // Armed at exactly the hover time; serial preserved.
        assertEquals(
            DropPlan.CombineWith("target", userSerial = 10L),
            plan(request(350L, committing = false)),
        )
        assertEquals(
            DropPlan.CombineWith("target", userSerial = 10L),
            plan(request(900L, committing = true)),
        )
        // Committing before arming does not combine.
        assertEquals(
            DropRejection.Collision,
            (
                plan(request(100L, committing = true))
                    as DropPlan.Rejected
                ).reason,
        )
    }

    @Test
    fun lockedTargetIsNeverSwapOrCombinePartner() {
        val lockedTarget = item(
            "locked",
            4,
            0,
            locked = true,
            canSwap = true,
            canCombine = true,
        )
        val result = plan(
            DropRequest(
                dragged = dragged(),
                page = page(
                    listOf(item("dragged", 0, 0), lockedTarget),
                ),
                pointerColumn = 4,
                pointerRow = 0,
                combineHoverMs = 1000L,
            ),
        )
        assertEquals(
            DropRejection.Collision,
            (result as DropPlan.Rejected).reason,
        )
    }

    @Test
    fun lockedPageRefusesDropButNotTopTarget() {
        val lockedPage = page(index = 1, locked = true)
        assertEquals(
            DropPlan.Rejected(DropRejection.PageLocked),
            plan(
                DropRequest(
                    dragged = dragged(),
                    page = lockedPage,
                    pointerColumn = 0,
                    pointerRow = 0,
                ),
            ),
        )
        // Turning to a locked page then dropping on Remove
        // is still the user's explicit choice.
        assertEquals(
            DropPlan.TopTarget(DropTopTarget.Remove),
            plan(
                DropRequest(
                    dragged = dragged(),
                    page = lockedPage,
                    pointerColumn = 0,
                    pointerRow = 0,
                    topTarget = DropTopTarget.Remove,
                ),
            ),
        )
    }

    @Test
    fun blockedRefusesEverything() {
        for (blocked in BlockedState.entries) {
            assertEquals(
                DropPlan.Rejected(
                    DropRejection.Blocked,
                    blocked = blocked,
                ),
                plan(
                    DropRequest(
                        dragged = dragged(),
                        page = page(),
                        pointerColumn = 0,
                        pointerRow = 0,
                        topTarget = DropTopTarget.Uninstall,
                        blocked = blocked,
                    ),
                ),
            )
        }
    }

    @Test
    fun topTargetsWinOverCells() {
        for (target in DropTopTarget.entries) {
            assertEquals(
                DropPlan.TopTarget(target),
                plan(
                    DropRequest(
                        dragged = dragged(),
                        page = page(
                            listOf(item("other", 0, 0)),
                        ),
                        pointerColumn = 0,
                        pointerRow = 0,
                        topTarget = target,
                    ),
                ),
            )
        }
    }

    @Test
    fun crossPageMoveAndExternalMovePreserveSerial() {
        // Dropping on another page is one MoveToCell plan
        // naming that page (one save, T3c).
        assertEquals(
            DropPlan.MoveToCell(
                pageIndex = 2,
                cell = DikcizGridRectangle(2, 2, 2, 2),
                userSerial = 10L,
            ),
            plan(
                DropRequest(
                    dragged = dragged(userSerial = 10L),
                    page = page(index = 2),
                    pointerColumn = 2,
                    pointerRow = 2,
                ),
            ),
        )
        // Drawer/dock/Frequent/shortcut/HTML/group-member
        // drag: no source cell, work profile preserved.
        assertEquals(
            DropPlan.MoveToCell(
                pageIndex = 0,
                cell = DikcizGridRectangle(2, 2, 2, 2),
                userSerial = 10L,
            ),
            plan(
                DropRequest(
                    dragged = dragged(
                        sourcePageIndex = null,
                        sourceCell = null,
                        userSerial = 10L,
                    ),
                    page = page(),
                    pointerColumn = 2,
                    pointerRow = 2,
                ),
            ),
        )
        // External combine preserves the serial too.
        assertEquals(
            DropPlan.CombineWith("target", userSerial = 10L),
            plan(
                DropRequest(
                    dragged = dragged(
                        sourcePageIndex = null,
                        sourceCell = null,
                        userSerial = 10L,
                    ),
                    page = page(
                        listOf(
                            item("target", 4, 0, canCombine = true),
                        ),
                    ),
                    pointerColumn = 4,
                    pointerRow = 0,
                    combineHoverMs = 350L,
                ),
            ),
        )
    }

    @Test
    fun edgeHoverTurnsFirstThenRepeats() {
        val tracker = DikcizEdgeHoverTracker(tuning)
        fun update(
            xDp: Float,
            atMs: Long,
            prev: Boolean = true,
            next: Boolean = true,
        ) = tracker.update(xDp, 412f, atMs, prev, next)

        // Enter the right edge zone (32dp): no instant turn.
        assertNull(update(400f, 0))
        assertNull(update(400f, 449))
        assertEquals(EdgePageTurn.Next, update(400f, 450))
        // Repeat after another 900ms, not before.
        assertNull(update(400f, 1349))
        assertEquals(EdgePageTurn.Next, update(400f, 1350))
        // Leaving the zone resets the timer.
        assertNull(update(200f, 1400))
        assertNull(update(400f, 1500))
        assertNull(update(400f, 1949))
        assertEquals(EdgePageTurn.Next, update(400f, 1950))
        // Switching sides resets and turns the other way.
        assertNull(update(10f, 2000))
        assertEquals(EdgePageTurn.Previous, update(10f, 2450))
    }

    @Test
    fun edgeHoverAtLastPageNeverTurns() {
        val tracker = DikcizEdgeHoverTracker(tuning)
        assertNull(tracker.update(400f, 412f, 0L, true, false))
        assertNull(tracker.update(400f, 412f, 5000L, true, false))
        assertNull(tracker.update(10f, 412f, 6000L, false, true))
        assertNull(tracker.update(10f, 412f, 11000L, false, true))
        // A neighbour appearing starts a fresh hover.
        assertNull(tracker.update(400f, 412f, 12000L, true, true))
        assertEquals(
            EdgePageTurn.Next,
            tracker.update(400f, 412f, 12450L, true, true),
        )
    }
}
