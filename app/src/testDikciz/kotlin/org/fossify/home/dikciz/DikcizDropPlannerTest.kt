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
    fun twoByTwoLandsInFreeTwoByThreeHoleAtOddOffset() {
        // The only free space is columns 1-2, rows 0-2 (2x3)
        // plus the dragged widget's own cell. Aiming the 2x2
        // widget at that hole snaps its anchor to column 0,
        // onto the left neighbour; the planner must still
        // offer the hole itself instead of refusing.
        val holePage = page(
            listOf(
                item("left", 0, 0, columnSpan = 1, rowSpan = 3),
                item("right", 3, 0, columnSpan = 5, rowSpan = 3),
                item("bottom", 0, 3, columnSpan = 6, rowSpan = 3),
                item("dragged", 6, 4),
            ),
        )
        val result = plan(
            DropRequest(
                dragged = dragged(
                    sourceCell = DikcizGridRectangle(6, 4, 2, 2),
                ),
                page = holePage,
                pointerColumn = 2,
                pointerRow = 1,
                grabColumnOffset = 1,
                grabRowOffset = 1,
            ),
        )
        assertEquals(
            DropPlan.MoveToCell(
                pageIndex = 0,
                cell = DikcizGridRectangle(1, 0, 2, 2),
                userSerial = 0L,
            ),
            result,
        )
        // Aiming one row lower lands one row lower in the
        // same hole, not back on the lattice.
        val lower = plan(
            DropRequest(
                dragged = dragged(
                    sourceCell = DikcizGridRectangle(6, 4, 2, 2),
                ),
                page = holePage,
                pointerColumn = 2,
                pointerRow = 2,
                grabColumnOffset = 1,
                grabRowOffset = 1,
            ),
        )
        assertEquals(
            DropPlan.MoveToCell(
                pageIndex = 0,
                cell = DikcizGridRectangle(1, 1, 2, 2),
                userSerial = 0L,
            ),
            lower,
        )
    }

    @Test
    fun fallbackNeverTeleportsToAHoleBesideTheAim() {
        // Same 2x3 hole at columns 1-2, but the finger aims
        // at the occupied right block: no fitting anchor sits
        // under the finger, so the drop is still refused
        // rather than jumping into the hole.
        val holePage = page(
            listOf(
                item("left", 0, 0, columnSpan = 1, rowSpan = 3),
                item("right", 3, 0, columnSpan = 5, rowSpan = 3),
                item("bottom", 0, 3, columnSpan = 6, rowSpan = 3),
                item("dragged", 6, 4),
            ),
        )
        val result = plan(
            DropRequest(
                dragged = dragged(
                    sourceCell = DikcizGridRectangle(6, 4, 2, 2),
                ),
                page = holePage,
                pointerColumn = 5,
                pointerRow = 1,
                grabColumnOffset = 1,
                grabRowOffset = 1,
            ),
        )
        assertEquals(
            DropPlan.Rejected(
                DropRejection.Collision,
                gridFailure = DikcizGridFailure.GridCollision,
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

    @Test
    fun planDetailedReportsCandidateAndConflictingSpan() {
        val occupied = page(
            listOf(
                item("dragged", 0, 0, columnSpan = 2, rowSpan = 2),
                item("wide", 4, 0, columnSpan = 4, rowSpan = 2, canSwap = false),
            ),
        )
        val details = DikcizDropPlanner.planDetailed(
            DropRequest(
                dragged = dragged(),
                page = occupied,
                pointerColumn = 4,
                pointerRow = 0,
            ),
            tuning,
        )
        assertEquals(DropRejection.Collision, (details.plan as DropPlan.Rejected).reason)
        assertEquals(DikcizGridRectangle(4, 0, 2, 2), details.candidateCell)
        assertEquals(DikcizGridSpan(2, 2), details.requiredSpan)
        assertEquals(DikcizGridSpan(4, 2), details.conflictingSpan)
    }

    @Test
    fun grabGeometryPreservesExactFingerOffsetWithZeroCentreJump() {
        // Same-size source: held near top-left corner keeps exact offset.
        val same = DragGrabGeometry.compute(
            fingerRawX = 112f,
            fingerRawY = 208f,
            sourceLeftPx = 100f,
            sourceTopPx = 200f,
            sourceWidthPx = 80f,
            sourceHeightPx = 80f,
            previewWidthPx = 80f,
            previewHeightPx = 80f,
        )
        assertEquals(12f, same.xPx, 0.01f)
        assertEquals(8f, same.yPx, 0.01f)
        // Preview left = fingerRawX - offset = 100f (zero jump!).
        assertEquals(100f, 112f - same.xPx, 0.01f)
        assertEquals(200f, 208f - same.yPx, 0.01f)

        // HTML cell held near right edge maps proportionally without jumping to centre.
        val html = DragGrabGeometry.compute(
            fingerRawX = 190f,
            fingerRawY = 110f,
            sourceLeftPx = 100f,
            sourceTopPx = 100f,
            sourceWidthPx = 100f,
            sourceHeightPx = 100f,
            previewWidthPx = 56f,
            previewHeightPx = 56f,
        )
        assertEquals(50.4f, html.xPx, 0.05f)
        assertEquals(5.6f, html.yPx, 0.05f)
    }

    @Test
    fun fourDirectionEdgeClockTurnsWithoutFingerMovement() {
        val tracker = DikcizEdgeHoverTracker(tuning)
        val all = EdgeAvailability(left = true, right = true, up = true, down = true)
        // Enter right edge at t=0: glow starts, no immediate turn, next tick in 450ms.
        val enter = tracker.updateFourWay(400f, 400f, 412f, 915f, 0L, all)
        assertEquals(DragEdgeDirection.Right, enter.activeEdge)
        assertNull(enter.turnNow)
        assertEquals(450L, enter.nextTickInMs)

        // Finger stays completely still: clock tick at 449ms does not turn yet.
        val early = tracker.onClockTick(449L, all)
        assertEquals(DragEdgeDirection.Right, early.activeEdge)
        assertNull(early.turnNow)
        assertEquals(1L, early.nextTickInMs)

        // Clock tick at 450ms turns Right and schedules repeat in 900ms.
        val first = tracker.onClockTick(450L, all)
        assertEquals(DragEdgeDirection.Right, first.turnNow)
        assertEquals(900L, first.nextTickInMs)

        // Clock tick at 1350ms turns Right again (without any finger move!).
        val second = tracker.onClockTick(1350L, all)
        assertEquals(DragEdgeDirection.Right, second.turnNow)
        assertEquals(900L, second.nextTickInMs)

        // Top edge suppressed while hovering top drop targets.
        val suppressedTop = tracker.updateFourWay(
            200f, 10f, 412f, 915f, 1400L, all, suppressTopEdge = true,
        )
        assertNull(suppressedTop.activeEdge)
        assertNull(suppressedTop.nextTickInMs)

        // Top edge allowed when not over top targets; turns Up after 450ms.
        val enterTop = tracker.updateFourWay(
            200f, 10f, 412f, 915f, 1500L, all, suppressTopEdge = false,
        )
        assertEquals(DragEdgeDirection.Up, enterTop.activeEdge)
        assertEquals(DragEdgeDirection.Up, tracker.onClockTick(1950L, all).turnNow)

        // Bottom edge turns Down after 450ms.
        val enterBottom = tracker.updateFourWay(200f, 905f, 412f, 915f, 2000L, all)
        assertEquals(DragEdgeDirection.Down, enterBottom.activeEdge)
        assertEquals(DragEdgeDirection.Down, tracker.onClockTick(2450L, all).turnNow)

        // Left edge turns Left after 450ms.
        val enterLeft = tracker.updateFourWay(8f, 400f, 412f, 915f, 3000L, all)
        assertEquals(DragEdgeDirection.Left, enterLeft.activeEdge)
        assertEquals(DragEdgeDirection.Left, tracker.onClockTick(3450L, all).turnNow)
    }

    @Test
    fun dragPageNavigationOffersEmptyPageBehindLastOnlyAndRespectsCap() {
        val limits = DikcizLimits(
            maxConfigBytes = 1_048_576,
            maxComponentCharacters = 512,
            maxHtmlWidgetDocumentBytes = 196_608,
            maxHtmlWidgetsPerPage = 8,
            maxIdentifierCharacters = 80,
            maxPages = 24,
            maxTextCharacters = 65_536,
            maxTitleCharacters = 120,
            maxWidgetsPerPage = 128,
        )
        fun configOf(pages: List<HomePage>) = HomeConfiguration(
            version = 4,
            limits = limits,
            logging = DikcizLoggingConfiguration(
                DikcizLogLevel.Info,
                DikcizLoggingConfiguration.DEFAULT_RETENTION_DAYS,
                DikcizLoggingConfiguration.DEFAULT_MAXIMUM_TOTAL_BYTES,
            ),
            rootNamespaces = org.json.JSONObject(),
            launcherNamespaces = org.json.JSONObject(),
            homePageID = pages.first().id,
            selectedPageID = pages.first().id,
            nativeGrid = grid,
            pages = pages,
        )
        val base = configOf(
            listOf(
                HomePage("p0", "Home", PagePosition(0, 0), emptyList()),
                HomePage("p1", "Second", PagePosition(1, 0), emptyList()),
            ),
        )
        // From p0 going right: existing page p1.
        assertEquals(
            DragPageTurnTarget.ExistingPage(base.pages[1]),
            DragPageNavigation.resolveTarget(base, base.pages[0], null, null, DragEdgeDirection.Right),
        )
        // From last page p1 going right: offers transient empty page at (2, 0).
        val offered = DragPageNavigation.resolveTarget(
            base, base.pages[1], null, null, DragEdgeDirection.Right,
        )
        assertEquals(
            DragPageTurnTarget.OfferedEmptyPage(PagePosition(2, 0), "p1"),
            offered,
        )
        // While ALREADY on offered empty page at (2, 0): going right offers nothing (no chaining),
        // going left returns to real page p1 (discarding empty page).
        assertEquals(
            DragPageTurnTarget.None,
            DragPageNavigation.resolveTarget(
                base, base.pages[1], PagePosition(2, 0), "p1", DragEdgeDirection.Right,
            ),
        )
        assertEquals(
            DragPageTurnTarget.ExistingPage(base.pages[1]),
            DragPageNavigation.resolveTarget(
                base, base.pages[1], PagePosition(2, 0), "p1", DragEdgeDirection.Left,
            ),
        )
        // At page cap: never offers an empty page.
        val cappedPages = (0 until base.limits.maxPages).map { idx ->
            HomePage("p$idx", "P$idx", PagePosition(idx, 0), emptyList())
        }
        val capped = configOf(cappedPages)
        assertEquals(
            DragPageTurnTarget.None,
            DragPageNavigation.resolveTarget(
                capped, cappedPages.last(), null, null, DragEdgeDirection.Right,
            ),
        )
    }

    @Test
    fun listEdgeScrollClockTicksWithoutFingerMovement() {
        val scroll = DragListEdgeScrollState(edgeZoneDp = 48f, initialDelayMs = 180L, repeatTickMs = 32L)
        val enter = scroll.update(
            xDp = 100f, yDp = 380f, widthDp = 300f, heightDp = 400f,
            atMs = 0L, canScrollDown = true,
        )
        assertEquals(DragEdgeDirection.Down, enter.activeEdge)
        assertNull(enter.scrollNow)
        assertEquals(180L, enter.nextTickInMs)

        // Clock ticks drive steady scrolling while finger stays still.
        assertEquals(DragEdgeDirection.Down, scroll.onClockTick(180L, true).scrollNow)
        assertEquals(DragEdgeDirection.Down, scroll.onClockTick(212L, true).scrollNow)

        // Reaching scroll end stops and clears active edge glow.
        val end = scroll.onClockTick(244L, false)
        assertNull(end.activeEdge)
        assertNull(end.scrollNow)
        assertNull(end.nextTickInMs)
    }
}
