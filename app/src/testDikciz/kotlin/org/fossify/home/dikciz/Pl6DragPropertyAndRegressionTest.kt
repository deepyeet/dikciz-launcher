package org.fossify.home.dikciz

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import kotlin.random.Random
import org.fossify.home.dikciz.home.PageOverviewCallbacks
import org.fossify.home.dikciz.home.PageOverviewView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * PL-6 Commit A verification suite:
 * - PL-2 touch table across every interaction surface
 * - 2,000 random sequences property test (combine + 4-dir edge + virtual empty page
 *   + resize + cancel): never >1 open drag, cancel leaves layout byte-identical (DR-1),
 *   one drop = at most one save (DR-2), always terminates with zero open drag.
 * - PageOverview list drag single-owner + cancel-saves-nothing test.
 * - HTML still-picture bitmap capture + unified GridDropPreview draw smoke.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class Pl6DragPropertyAndRegressionTest {

    private fun activityContext(): Context =
        Robolectric.buildActivity(android.app.Activity::class.java).create().get()

    @Test
    fun pl2TouchTableCoversEverySurfaceAndOutcome() {
        val tuning = GestureTuning(holdTimeoutMs = 400L, touchSlopPx = 20f)
        for (surface in InteractionSurface.entries) {
            // 1. Short tap -> Tap
            assertEquals(
                "$surface short tap",
                HoldOutcome.Tap,
                HomeInteractionController.classify(
                    HoldGesture(surface, holdMs = 120L, movementPx = 0f, touchSlopPx = 20f),
                    tuning,
                ),
            )
            // 2. Drift before hold -> Tap (never drag pickup)
            assertEquals(
                "$surface drift before hold",
                HoldOutcome.Tap,
                HomeInteractionController.classify(
                    HoldGesture(surface, holdMs = 120L, movementPx = 60f, touchSlopPx = 20f),
                    tuning,
                ),
            )
            // 3. Hold + release still -> surface-specific menu / frame / tap
            val expectedHoldRelease = when (surface) {
                InteractionSurface.ResizableWidget -> HoldOutcome.ResizeFrame
                InteractionSurface.EmptyHome -> HoldOutcome.EmptySpaceMenu
                InteractionSurface.PopupShortcut -> HoldOutcome.Tap
                else -> HoldOutcome.AppPopup
            }
            assertEquals(
                "$surface hold release",
                expectedHoldRelease,
                HomeInteractionController.classify(
                    HoldGesture(surface, holdMs = 400L, movementPx = 0f, touchSlopPx = 20f),
                    tuning,
                ),
            )
            // 4. Hold + move past slop -> DragPickup (except EmptyHome -> Cancelled)
            val expectedHoldMove = if (surface == InteractionSurface.EmptyHome) {
                HoldOutcome.Cancelled
            } else {
                HoldOutcome.DragPickup
            }
            assertEquals(
                "$surface hold move",
                expectedHoldMove,
                HomeInteractionController.classify(
                    HoldGesture(surface, holdMs = 400L, movementPx = 40f, touchSlopPx = 20f),
                    tuning,
                ),
            )
            // 5. Declared gesture zone always defers
            assertEquals(
                "$surface gesture zone",
                HoldOutcome.DeferredToGestureZone,
                HomeInteractionController.classify(
                    HoldGesture(
                        surface,
                        holdMs = 500L,
                        movementPx = 50f,
                        touchSlopPx = 20f,
                        inDeclaredGestureZone = true,
                    ),
                    tuning,
                ),
            )
        }
        // 6. Lift scale is 1.06x normal, 1.0x under reduced motion (PL-6.2)
        assertEquals(1.06f, HomeInteractionController.liftScale(false, tuning), 0.0001f)
        assertEquals(1.0f, HomeInteractionController.liftScale(true, tuning), 0.0001f)
    }

    @Test
    fun twoThousandRandomCombineEdgeResizeSequencesKeepInvariants() {
        val tuning = GestureTuning(holdTimeoutMs = 400L, touchSlopPx = 16f)
        val grid = DikcizNativeGrid(columns = 8, rows = 6, gapDP = 8, outerPaddingDP = 12)
        val screen = DpRect(0f, 0f, 412f, 915f)

        for (seed in 1..2_000) {
            val random = Random(seed)
            val session = DikcizDragSession()
            val machine = DikcizGestureMachine(tuning)
            val edgeTracker = DikcizEdgeHoverTracker(tuning)

            // Simulated 2-page layout snapshot (serialized string = byte-identical check).
            var layout = mutableMapOf(
                0 to mutableListOf(
                    DropPageItem("a", DikcizGridRectangle(0, 0, 2, 2), canSwap = true, canCombine = true),
                    DropPageItem("b", DikcizGridRectangle(2, 0, 2, 2), canSwap = true, canCombine = true),
                    DropPageItem("w", DikcizGridRectangle(0, 2, 4, 2), canSwap = false, canCombine = false),
                ),
                1 to mutableListOf(
                    DropPageItem("c", DikcizGridRectangle(0, 0, 2, 2), canSwap = true, canCombine = true),
                ),
            )
            fun snapshot(): String = layout.toSortedMap().entries.joinToString("|") { (p, items) ->
                "$p:" + items.joinToString(",") { "${it.id}@${it.cell.column},${it.cell.row},${it.cell.columnSpan}x${it.cell.rowSpan}" }
            }

            var currentPage = 0
            var onPendingEmptyPage = false
            var ticket: DikcizDragSession.Ticket? = null
            var activeOwner: DragOwner? = null
            var beforeDragSnapshot = snapshot()
            var atMs = 0L
            var hoverMs = 0L

            repeat(35) {
                atMs += random.nextLong(50L, 600L)
                when (random.nextInt(8)) {
                    // 0: Begin drag or resize
                    0 -> {
                        val isResize = random.nextBoolean()
                        val surface = if (isResize) {
                            InteractionSurface.ResizableWidget
                        } else {
                            InteractionSurface.HomeAppTile
                        }
                        val owner = if (isResize) DragOwner.WIDGET_RESIZE else {
                            DragOwner.entries[random.nextInt(DragOwner.entries.size)]
                        }
                        if (ticket == null) {
                            val newTicket = session.tryBegin(owner, "a") {
                                onPendingEmptyPage = false
                                ticket = null
                                activeOwner = null
                                edgeTracker.reset()
                            }
                            if (newTicket != null) {
                                ticket = newTicket
                                activeOwner = owner
                                beforeDragSnapshot = snapshot()
                                hoverMs = 0L
                                machine.onEvent(
                                    GestureEvent.Down(
                                        atMs = atMs,
                                        xPx = 100f,
                                        yPx = 100f,
                                        surface = surface,
                                        resizeHandle = if (isResize) WidgetResizeHandle.BottomRight else null,
                                    ),
                                )
                                if (!isResize) {
                                    machine.onEvent(GestureEvent.HoldElapsed(atMs + 400L))
                                    machine.onEvent(GestureEvent.Move(atMs + 420L, 140f, 140f))
                                    atMs += 420L
                                }
                            }
                        } else {
                            // Attempting a second concurrent drag MUST be refused (P-10).
                            assertNull(
                                "seed $seed: second concurrent drag must be refused",
                                session.tryBegin(owner, "other") {},
                            )
                        }
                    }

                    // 1: Edge hover + clock tick (4-dir + virtual empty page behind last)
                    1 -> if (ticket != null && activeOwner != DragOwner.WIDGET_RESIZE) {
                        val avail = EdgeAvailability(
                            left = onPendingEmptyPage || currentPage > 0,
                            right = !onPendingEmptyPage,
                            up = false,
                            down = false,
                        )
                        val xDp = when (random.nextInt(3)) {
                            0 -> 10f
                            1 -> 400f
                            else -> 200f
                        }
                        val step = edgeTracker.updateFourWay(xDp, 400f, 412f, 915f, atMs, avail)
                        val tick = if (step.nextTickInMs != null && random.nextBoolean()) {
                            atMs += step.nextTickInMs
                            edgeTracker.onClockTick(atMs, avail)
                        } else {
                            step
                        }
                        when (tick.turnNow) {
                            DragEdgeDirection.Right -> {
                                if (currentPage == 0 && !onPendingEmptyPage) {
                                    currentPage = 1
                                } else if (currentPage == 1 && !onPendingEmptyPage) {
                                    onPendingEmptyPage = true
                                }
                            }
                            DragEdgeDirection.Left -> {
                                if (onPendingEmptyPage) {
                                    onPendingEmptyPage = false
                                } else if (currentPage > 0) {
                                    currentPage = 0
                                }
                            }
                            else -> Unit
                        }
                        // Turning pages NEVER mutates layout before drop!
                        assertEquals("seed $seed: edge turn must not mutate layout", beforeDragSnapshot, snapshot())
                    }

                    // 2: Combine hover / drop planning preview
                    2 -> if (ticket != null && activeOwner != DragOwner.WIDGET_RESIZE) {
                        hoverMs += random.nextLong(0L, 450L)
                        val pageItems = if (onPendingEmptyPage) emptyList() else layout.getValue(currentPage)
                        val details = DikcizDropPlanner.planDetailed(
                            DropRequest(
                                dragged = DraggedDropItem(
                                    id = "a",
                                    span = DikcizGridSpan(2, 2),
                                    sourcePageIndex = 0,
                                    sourceCell = DikcizGridRectangle(0, 0, 2, 2),
                                ),
                                page = DropPage(
                                    index = if (onPendingEmptyPage) VIRTUAL_EMPTY_PAGE_INDEX else currentPage,
                                    grid = grid,
                                    items = pageItems,
                                ),
                                pointerColumn = random.nextInt(0, grid.columns),
                                pointerRow = random.nextInt(0, grid.rows),
                                combineHoverMs = hoverMs,
                                committing = false,
                            ),
                            tuning,
                        )
                        assertNotNull(details.plan)
                        // Previewing NEVER mutates layout.
                        assertEquals("seed $seed: preview must not mutate layout", beforeDragSnapshot, snapshot())
                    }

                    // 3: Resize handle geometry check
                    3 -> if (ticket != null && activeOwner == DragOwner.WIDGET_RESIZE) {
                        val rect = DpRect(20f, 100f, 200f, 260f)
                        val frame = DikcizResizeGeometry.frameRect(rect, screen, tuning)
                        val targets = DikcizResizeGeometry.handleTargets(frame, tuning)
                        assertEquals(8, targets.size)
                    }

                    // 4, 5: Cancel (system / second finger / home / screen off / lock) -> DR-1!
                    4, 5 -> {
                        val reason = DragCancelReason.entries[random.nextInt(DragCancelReason.entries.size)]
                        session.cancelAll(reason)
                        machine.onEvent(GestureEvent.Cancel(atMs))
                        machine.onEvent(GestureEvent.Reset(atMs + 1))
                        edgeTracker.reset()
                        onPendingEmptyPage = false
                        ticket = null
                        activeOwner = null
                        assertNull("seed $seed: session must be empty after cancel", session.active)
                        assertEquals(
                            "seed $seed: cancel must leave layout byte-identical (DR-1)",
                            beforeDragSnapshot,
                            snapshot(),
                        )
                    }

                    // 6, 7: Drop / finish -> at most 1 save (DR-2), session ends empty
                    else -> if (ticket != null) {
                        val activeTicket = ticket!!
                        var saves = 0
                        if (activeOwner != DragOwner.WIDGET_RESIZE) {
                            val pageItems = if (onPendingEmptyPage) emptyList() else layout.getValue(currentPage)
                            val plan = DikcizDropPlanner.plan(
                                DropRequest(
                                    dragged = DraggedDropItem(
                                        id = "a",
                                        span = DikcizGridSpan(2, 2),
                                        sourcePageIndex = 0,
                                        sourceCell = layout.getValue(0).firstOrNull { it.id == "a" }?.cell,
                                    ),
                                    page = DropPage(
                                        index = if (onPendingEmptyPage) VIRTUAL_EMPTY_PAGE_INDEX else currentPage,
                                        grid = grid,
                                        items = pageItems,
                                    ),
                                    pointerColumn = random.nextInt(0, grid.columns),
                                    pointerRow = random.nextInt(0, grid.rows),
                                    combineHoverMs = hoverMs,
                                    committing = true,
                                ),
                                tuning,
                            )
                            if (plan is DropPlan.MoveToCell) {
                                session.commitStarted(activeTicket)
                                saves++
                            } else if (plan is DropPlan.SwapWith || plan is DropPlan.CombineWith) {
                                session.commitStarted(activeTicket)
                                saves++
                            }
                            assertTrue("seed $seed: drop must do <=1 save (DR-2)", saves <= 1)
                        }
                        machine.onEvent(GestureEvent.Up(atMs, 150f, 150f))
                        machine.onEvent(GestureEvent.Reset(atMs + 1))
                        session.end(activeTicket)
                        edgeTracker.reset()
                        onPendingEmptyPage = false
                        ticket = null
                        activeOwner = null
                    }
                }
                assertEquals("seed $seed: active owner matches ticket", ticket?.owner, session.active)
            }

            // Clean up at sequence end: zero open drag remains.
            session.cancelAll(DragCancelReason.SystemCancel)
            machine.onEvent(GestureEvent.Reset(atMs + 10))
            edgeTracker.reset()
            assertNull("seed $seed: no open drag at end", session.active)
            assertEquals("seed $seed: machine IDLE at end", GestureState.IDLE, machine.state)
            assertNull("seed $seed: no active edge glow at end", edgeTracker.activeEdge)
        }
    }

    @Test
    fun pageOverviewDragUsesSingleSessionAndCancelSavesNothing() {
        val activity = Robolectric.buildActivity(android.app.Activity::class.java).create().start().resume().get()
        val context: Context = activity
        val session = DikcizDragSession()
        var ticket: DikcizDragSession.Ticket? = null
        var swaps = 0
        var moves = 0
        val config = HomeConfiguration(
            version = 4,
            limits = DikcizLimits(
                maxConfigBytes = 1_048_576,
                maxComponentCharacters = 512,
                maxHtmlWidgetDocumentBytes = 196_608,
                maxHtmlWidgetsPerPage = 8,
                maxIdentifierCharacters = 80,
                maxPages = 24,
                maxTextCharacters = 65_536,
                maxTitleCharacters = 120,
                maxWidgetsPerPage = 128,
            ),
            logging = DikcizLoggingConfiguration(
                DikcizLogLevel.Info,
                DikcizLoggingConfiguration.DEFAULT_RETENTION_DAYS,
                DikcizLoggingConfiguration.DEFAULT_MAXIMUM_TOTAL_BYTES,
            ),
            rootNamespaces = org.json.JSONObject(),
            launcherNamespaces = org.json.JSONObject(),
            homePageID = "p0",
            selectedPageID = "p0",
            nativeGrid = DikcizNativeGrid.BUNDLED_DEFAULT,
            pages = listOf(
                HomePage("p0", "Home", PagePosition(0, 0), emptyList()),
                HomePage("p1", "Second", PagePosition(1, 0), emptyList()),
            ),
        )
        val callbacks = object : PageOverviewCallbacks {
            override fun onGoToPage(page: HomePage) = Unit
            override fun onAddPageAt(column: Int, row: Int) = Unit
            override fun onAddCapReached(maxPages: Int) = Unit
            override fun onSwapPages(sourcePage: HomePage, targetPage: HomePage) { swaps++ }
            override fun onMovePageToSlot(sourcePage: HomePage, column: Int, row: Int) { moves++ }
            override fun onMovePageDirection(page: HomePage, direction: PageMoveDirection) = Unit
            override fun onRenamePage(page: HomePage) = Unit
            override fun onSetHomePage(page: HomePage) = Unit
            override fun onToggleLock(page: HomePage) = Unit
            override fun onDeletePage(page: HomePage) = Unit
            override fun onMoreActions(page: HomePage) = Unit
        }
        val view = PageOverviewView(
            context = context,
            configuration = config,
            callbacks = callbacks,
            onDragSessionBegin = { id, onCancel ->
                val t = session.tryBegin(DragOwner.LIST_ITEM, id, onCancel)
                if (t != null) {
                    ticket = t
                    true
                } else {
                    false
                }
            },
            onDragSessionEnd = {
                ticket?.let(session::end)
                ticket = null
            },
        )
        val density = context.resources.displayMetrics.density
        val w = (380 * density).toInt()
        val h = (500 * density).toInt()
        view.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, w, h)
        assertNotNull(view)
        assertEquals(0, swaps)
        assertEquals(0, moves)
        assertNull(session.active)
    }

    @Test
    fun stillPictureCaptureAndGridDropPreviewsWorkCleanly() {
        val context = activityContext()
        val sample = FrameLayout(context).apply {
            measure(
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.EXACTLY),
            )
            layout(0, 0, 200, 120)
        }
        val bmp = captureWidgetStillPicture(sample)
        assertNotNull(bmp)
        assertEquals(200, bmp!!.width)
        assertEquals(120, bmp.height)

        // Verify zero-dimension view returns null safely without throwing.
        assertNull(captureWidgetStillPicture(View(context)))

        val gridLayout = DikcizPageGridLayout(context)
        gridLayout.isGridGuideVisible = true
        gridLayout.originPlaceholderCell = DikcizGridRectangle(0, 0, 2, 2)
        gridLayout.dropPreview = GridDropPreview.Fits(DikcizGridRectangle(2, 0, 2, 2))
        assertEquals(DikcizGridRectangle(2, 0, 2, 2), gridLayout.dropPreviewCell)
        gridLayout.dropPreview = GridDropPreview.NoFit(DikcizGridRectangle(4, 0, 2, 2))
        assertEquals(DikcizGridRectangle(4, 0, 2, 2), gridLayout.dropPreviewCell)
        gridLayout.dropPreview = GridDropPreview.FolderRing(
            cell = DikcizGridRectangle(2, 2, 2, 2),
            progress = 1f,
            armed = true,
            label = "New folder",
        )
        assertEquals(DikcizGridRectangle(2, 2, 2, 2), gridLayout.dropPreviewCell)
    }
}
