package org.fossify.home.dikciz

import kotlin.math.abs
import kotlin.random.Random
import org.fossify.home.dikciz.home.PageDotRules
import org.fossify.home.dikciz.home.PageDotsChoice
import org.fossify.home.dikciz.home.PageMotionRules
import org.fossify.home.dikciz.home.PageMovement
import org.fossify.home.dikciz.home.PageStrip
import org.fossify.home.dikciz.home.neighborPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** PL-5.2/5.3 pure rules: pages under a finger and the page dots. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
class Pl5PageMotionTest {
    private val limit = 0.12f

    private fun row(count: Int, start: Int = 0) = PageStrip("p$start") { id, step ->
        val next = id.removePrefix("p").toInt() + step
        if (next in 0 until count) "p$next" else null
    }

    @Test
    fun letGoTurnsAtFortyPercentOrFiveHundred() {
        fun target(position: Float, velocity: Float) =
            PageMotionRules.target(position, caughtAt = 0f, heading = 0, velocity)
        assertEquals(0, target(0.39f, 0f))
        assertEquals(1, target(0.40f, 0f))
        assertEquals(0, target(-0.39f, 0f))
        assertEquals(-1, target(-0.40f, 0f))
        assertEquals(1, target(0.05f, 500f))
        assertEquals(0, target(0.05f, 499f))
        assertEquals(-1, target(-0.05f, -500f))
        // A fling back returns, however far it had come.
        assertEquals(0, target(0.9f, -500f))
        assertEquals(0, target(-0.9f, 500f))
    }

    @Test
    fun aCaughtMovementGoesOnUnlessTheFingerSaysOtherwise() {
        // Heading to page 1, caught 40 percent of the way.
        fun target(position: Float, velocity: Float = 0f) =
            PageMotionRules.target(position, caughtAt = 0.4f, heading = 1, velocity)
        assertEquals(1, target(0.4f))
        assertEquals(1, target(0.45f))
        assertEquals(0, target(0.35f))
        assertEquals(1, target(1.1f))
        assertEquals(2, target(1.4f))
        assertEquals(2, target(1.05f, 600f))
    }

    @Test
    fun theEndOfARowGivesWayAtMostTheLimit() {
        val strip = row(count = 3)
        assertEquals(1.5f, strip.resisted(1.5f, limit), 0f)
        for (raw in listOf(2.01f, 2.5f, 9f, 400f)) {
            val shown = strip.resisted(raw, limit)
            assertTrue("$raw -> $shown", shown > 2f && shown < 2f + limit)
        }
        val before = strip.resisted(-3f, limit)
        assertTrue("$before", before < 0f && before > -limit)
        val movement = PageMovement(row(count = 3, start = 2))
        movement.drag(-4f, limit)
        assertTrue(movement.resisting)
        assertEquals(0, movement.release(-2000f))
    }

    @Test
    fun aSecondSwipeTakesOverWhereThePagesAre() {
        val movement = PageMovement(row(count = 4))
        movement.drag(-0.5f, limit)
        assertEquals(1, movement.release(0f))
        movement.settleAt(0.7f)
        movement.catchNow()
        // No jump: the finger holds the pages where they were.
        movement.drag(0f, limit)
        assertEquals(0.7f, movement.position, 0.0001f)
        movement.drag(-0.8f, limit)
        assertEquals(listOf(1 to "p1", 2 to "p2"), movement.visiblePages())
        assertEquals(2, movement.release(-900f))
        // A released movement ignores late moves.
        movement.drag(1f, limit)
        assertEquals(1.5f, movement.position, 0.0001f)
    }

    private class Grid(random: Random) {
        val positions = (0 until 16).shuffled(random).take(1 + random.nextInt(9))
            .map { PagePosition(it % 4, it / 4) }
        val configuration = HomeConfiguration(
            version = 1,
            limits = DikcizLimits(
                maxConfigBytes = 1_000_000,
                maxComponentCharacters = 512,
                maxHtmlWidgetDocumentBytes = 262_144,
                maxHtmlWidgetsPerPage = 8,
                maxIdentifierCharacters = 64,
                maxPages = 16,
                maxTextCharacters = 4096,
                maxTitleCharacters = 128,
                maxWidgetsPerPage = 64,
            ),
            logging = DikcizLoggingConfiguration(DikcizLogLevel.Info, 7, 16 * 1024 * 1024),
            rootNamespaces = org.json.JSONObject(),
            launcherNamespaces = org.json.JSONObject(),
            homePageID = "p0",
            selectedPageID = "p${random.nextInt(positions.size)}",
            pages = positions.mapIndexed { index, position ->
                HomePage("p$index", "Page $index", position, emptyList())
            },
        )

        fun context(selected: String, random: Random): DikcizGestureContext {
            val here = fun(direction: PageMoveDirection) =
                configuration.neighborPage(selected, direction) != null
            fun rare() = random.nextInt(12) == 0
            return DikcizGestureContext(
                drawerOpen = rare(),
                dialogOpen = rare(),
                editing = rare(),
                startOnDock = rare(),
                startOnCards = rare(),
                startOnChrome = rare(),
                startOnWidget = random.nextBoolean(),
                startOnScrollableWidget = rare(),
                widgetCanScrollUp = random.nextBoolean(),
                widgetCanScrollDown = random.nextBoolean(),
                startOnWidgetGestureRegion = rare(),
                startInBottomZone = rare(),
                hasPageToLeft = here(PageMoveDirection.Left),
                hasPageToRight = here(PageMoveDirection.Right),
                hasPageAbove = here(PageMoveDirection.Up),
                hasPageBelow = here(PageMoveDirection.Down),
            )
        }
    }

    private fun gestures(random: Random) = DikcizGesturesConfiguration(
        listOf(
            DikcizGesture.SwipeUp,
            DikcizGesture.SwipeDown,
            DikcizGesture.SwipeLeft,
            DikcizGesture.SwipeRight,
        ).filter { random.nextInt(5) == 0 }.associateWith {
            DikcizGestureMapping(
                if (random.nextBoolean()) {
                    DikcizGestureAction.OPEN_DRAWER
                } else {
                    DikcizGestureAction(DikcizGestureActionKind.None)
                },
                edgeOnly = random.nextBoolean(),
            )
        },
    )

    @Test
    fun twoThousandRandomSwipeSequencesKeepTheRules() {
        var started = 0
        var caught = 0
        var turned = 0
        for (seed in 0 until 2000) {
            val random = Random(seed)
            val grid = Grid(random)
            val gestures = gestures(random)
            var selected = grid.configuration.selectedPageID
            var movement: PageMovement? = null
            var axis = PageNavigationAxis.Horizontal
            repeat(1 + random.nextInt(6)) {
                val context = grid.context(selected, random)
                var current = movement
                if (current != null &&
                    abs(current.heading - current.position) >= PageMotionRules.ARRIVED_FRACTION
                ) {
                    val before = current.position
                    current.catchNow()
                    current.drag(0f, limit)
                    if (abs(before - current.position) > 0.02f) {
                        // Only a row end may move under a still finger.
                        assertTrue("seed $seed jumped", current.resisting)
                    }
                    caught++
                } else {
                    movement = null
                    val direction = PageMoveDirection.entries.random(random)
                    if (!PageMotionRules.follows(direction, gestures, context)) return@repeat
                    assertFollowAllowed(seed, direction, gestures, context)
                    axis = if (direction.columnOffset != 0) {
                        PageNavigationAxis.Horizontal
                    } else {
                        PageNavigationAxis.Vertical
                    }
                    val along = axis
                    current = PageMovement(
                        PageStrip(selected) { id, step ->
                            val toward = PageMotionRules.direction(along, step)
                            if (PageMotionRules.pagingAllowed(toward, gestures)) {
                                grid.configuration.neighborPage(id, toward)?.id
                            } else {
                                null
                            }
                        },
                    )
                    movement = current
                    started++
                }
                val fresh = current.position == 0f && current.heading == 0
                var travel = 0f
                repeat(1 + random.nextInt(5)) {
                    travel = random.nextFloat() * 2.4f - 1.2f
                    current.drag(travel, limit)
                    assertOnPages(seed, current, grid)
                }
                val velocity = random.nextFloat() * 3000f - 1500f
                val heading = if (random.nextInt(8) == 0) {
                    current.cancel()
                } else {
                    current.release(velocity)
                }
                val target = current.pageAt(heading)
                assertNotNull("seed $seed heads nowhere", target)
                assertTrue(
                    "seed $seed: ${current.position} to $heading",
                    abs(heading - current.position) <= 1f + limit,
                )
                if (fresh && !current.resisting && current.heading != 0) {
                    assertTrue(
                        "seed $seed turned without distance or speed",
                        abs(current.position) >= PageMotionRules.COMMIT_FRACTION - 0.001f ||
                            abs(velocity) >= PageMotionRules.COMMIT_VELOCITY_DP,
                    )
                }
                if (target != selected) turned++
                selected = target!!
                // Settle some of the way, or all of it.
                val step = if (random.nextBoolean()) 1f else random.nextFloat()
                current.settleAt(current.position + (heading - current.position) * step)
                assertOnPages(seed, current, grid)
                if (step == 1f) {
                    assertEquals("seed $seed", listOf(selected), current.visiblePages().map { it.second })
                    movement = null
                }
            }
            assertNotNull(grid.configuration.pages.firstOrNull { it.id == selected })
        }
        assertTrue("started $started", started > 1000)
        assertTrue("caught $caught", caught > 200)
        assertTrue("turned $turned", turned > 500)
    }

    private fun assertOnPages(seed: Int, movement: PageMovement, grid: Grid) {
        val shown = movement.visiblePages()
        assertTrue("seed $seed shows $shown", shown.size in 1..2)
        shown.forEach { (index, id) ->
            assertTrue("seed $seed", abs(index - movement.position) < 1f)
            assertNotNull("seed $seed", grid.configuration.pages.firstOrNull { it.id == id })
        }
        if (shown.size == 1) {
            // Alone on screen: at rest on it, or a row end giving way.
            assertTrue(
                "seed $seed ${movement.position} $shown",
                abs(movement.position - shown[0].first) <= limit,
            )
        }
    }

    private fun assertFollowAllowed(
        seed: Int,
        direction: PageMoveDirection,
        gestures: DikcizGesturesConfiguration,
        context: DikcizGestureContext,
    ) {
        assertTrue(
            "seed $seed",
            !context.drawerOpen && !context.dialogOpen && !context.editing,
        )
        val decision = DikcizGesturePrecedence.resolve(
            PageMotionRules.gestureFor(direction), gestures, context,
        )
        assertTrue(
            "seed $seed follows $decision",
            decision == DikcizGestureDecision.Paging(direction) ||
                decision == DikcizGestureDecision.Ignore("unmapped") ||
                decision == DikcizGestureDecision.Ignore("widget"),
        )
    }

    @Test
    fun endsGiveWayOnlyWhereNothingElseOwnsTheSwipe() {
        val none = DikcizGesturesConfiguration()
        val atRightEnd = DikcizGestureContext(hasPageToLeft = true)
        fun follows(
            direction: PageMoveDirection,
            context: DikcizGestureContext,
            gestures: DikcizGesturesConfiguration = none,
        ) = PageMotionRules.follows(direction, gestures, context)
        assertTrue(follows(PageMoveDirection.Right, atRightEnd))
        // A widget at the end gives way too, HTML included:
        // paging toward a neighbour already claims its swipes.
        assertTrue(
            follows(
                PageMoveDirection.Right,
                atRightEnd.copy(startOnWidget = true),
            ),
        )
        // A mapped swipe blocked from firing over a widget
        // gives way instead of going dead; it never fires.
        val mappedLeft = DikcizGesturesConfiguration(
            mapOf(
                DikcizGesture.SwipeLeft to DikcizGestureMapping(
                    DikcizGestureAction.OPEN_DRAWER,
                ),
            ),
        )
        assertTrue(
            follows(
                PageMoveDirection.Right,
                atRightEnd.copy(startOnWidget = true),
                mappedLeft,
            ),
        )
        // On empty space the same mapping fires, so no drag.
        assertTrue(!follows(PageMoveDirection.Right, atRightEnd, mappedLeft))
        // An explicit takeover keeps its swipe where a
        // neighbour exists, widget or not: that is not an end.
        val takeoverLeft = DikcizGesturesConfiguration(
            mapOf(
                DikcizGesture.SwipeLeft to DikcizGestureMapping(
                    DikcizGestureAction.OPEN_DRAWER,
                    edgeOnly = false,
                ),
            ),
        )
        assertTrue(
            !follows(
                PageMoveDirection.Right,
                DikcizGestureContext(
                    startOnWidget = true,
                    hasPageToRight = true,
                ),
                takeoverLeft,
            ),
        )
        // A declared gesture region and content that can
        // still scroll that way keep the swipe outright.
        assertTrue(
            !follows(
                PageMoveDirection.Right,
                atRightEnd.copy(
                    startOnWidget = true,
                    startOnWidgetGestureRegion = true,
                ),
            ),
        )
        assertTrue(
            !follows(
                PageMoveDirection.Up,
                DikcizGestureContext(
                    startOnWidget = true,
                    startOnScrollableWidget = true,
                    widgetCanScrollUp = true,
                    hasPageBelow = true,
                ),
            ),
        )
        // At its scroll edge the same widget gives way.
        assertTrue(
            follows(
                PageMoveDirection.Up,
                DikcizGestureContext(
                    startOnWidget = true,
                    startOnScrollableWidget = true,
                    widgetCanScrollUp = false,
                    hasPageBelow = true,
                ),
            ),
        )
        assertTrue(!follows(PageMoveDirection.Right, atRightEnd.copy(startOnDock = true)))
        // One page only: nothing to be at the end of.
        assertTrue(!follows(PageMoveDirection.Right, DikcizGestureContext()))
        // Swipe-up set to nothing stays nothing at the bottom.
        val upNone = DikcizGesturesConfiguration(
            mapOf(
                DikcizGesture.SwipeUp to DikcizGestureMapping(
                    DikcizGestureAction(DikcizGestureActionKind.None),
                ),
            ),
        )
        assertTrue(
            !follows(
                PageMoveDirection.Down,
                DikcizGestureContext(hasPageAbove = true, startInBottomZone = true),
                upNone,
            ),
        )
        // The app list keeps the last row's swipe-up.
        assertTrue(!follows(PageMoveDirection.Down, DikcizGestureContext(hasPageAbove = true)))
    }

    @Test
    fun dotsWindowShrinksTheOuterOnesAndNeverTheSelected() {
        assertEquals(listOf(0, 1, 2), PageDotRules.window(3, 0, 20).map { it.page })
        assertTrue(PageDotRules.window(3, 0, 20).all { it.scale == 1f })
        for (total in 1..24) {
            for (selected in 0 until total) {
                for (capacity in 1..12) {
                    val dots = PageDotRules.window(total, selected, capacity)
                    val count = minOf(total, capacity, PageDotRules.MAXIMUM_DOTS)
                    assertEquals(count, dots.size)
                    assertTrue("$total $selected $capacity", dots.any { it.page == selected })
                    assertEquals(1f, dots.first { it.page == selected }.scale, 0f)
                    if (count >= 3) {
                        val firstSmall = dots.first().scale < 1f
                        val lastSmall = dots.last().scale < 1f
                        assertEquals(dots.first().page > 0 && dots.first().page != selected, firstSmall)
                        assertEquals(
                            dots.last().page < total - 1 && dots.last().page != selected,
                            lastSmall,
                        )
                    }
                    assertTrue(dots.drop(1).dropLast(1).all { it.scale == 1f })
                }
            }
        }
    }

    @Test
    fun scrubMovesOnePagePerStepAndStopsAtTheEnds() {
        assertEquals(2, PageDotRules.scrub(2, 9f, 20f, 8))
        assertEquals(3, PageDotRules.scrub(2, 11f, 20f, 8))
        assertEquals(1, PageDotRules.scrub(2, -20f, 20f, 8))
        assertEquals(0, PageDotRules.scrub(2, -900f, 20f, 8))
        assertEquals(7, PageDotRules.scrub(2, 900f, 20f, 8))
    }

    @Test
    fun theThreeDotAnswersKeepTheFinerStoredMode() {
        for (mode in DikcizPageIndicatorMode.entries) {
            val choice = PageDotsChoice.of(mode)
            assertEquals(mode, choice.modeFrom(mode))
            for (other in PageDotsChoice.entries) {
                assertEquals(other, PageDotsChoice.of(other.modeFrom(mode)))
            }
        }
        assertEquals(
            DikcizPageIndicatorMode.Overlay,
            PageDotsChoice.Always.modeFrom(DikcizPageIndicatorMode.AutoHide),
        )
        assertNull(DikcizPageIndicatorMode.fromPersistedValue("always"))
    }
}
