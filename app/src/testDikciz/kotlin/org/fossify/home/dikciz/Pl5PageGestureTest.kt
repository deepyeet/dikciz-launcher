package org.fossify.home.dikciz

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.core.view.ViewCompat
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/** PL-5.2/5.3 with real touch events: detector and dot rail. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class Pl5PageGestureTest {
    private val context: Context
        get() = RuntimeEnvironment.getApplication()

    private val pagingSlop: Int
        get() = ViewConfiguration.get(context).scaledPagingTouchSlop

    private class Pages : DikcizPageDrag {
        val events = mutableListOf<String>()
        var travel = 0f
        var velocity = 0f
        var movingAxis: PageNavigationAxis? = null

        override fun catchMovement(): PageNavigationAxis? =
            movingAxis?.also { events.add("catch") }

        override fun begin(direction: PageMoveDirection): Boolean {
            events.add("begin $direction")
            return true
        }

        override fun move(travelPixels: Float) {
            travel = travelPixels
        }

        override fun end(travelPixels: Float, velocityPixelsPerSecond: Float) {
            events.add("end")
            travel = travelPixels
            velocity = velocityPixelsPerSecond
        }

        override fun cancel() {
            events.add("cancel")
        }
    }

    private val fired = mutableListOf<String>()

    private fun detector(
        pages: Pages,
        gestureContext: DikcizGestureContext,
        configuration: DikcizGesturesConfiguration = DikcizGesturesConfiguration(),
    ) = DikcizHomeGestureDetector(
        context = context,
        configuration = { configuration },
        gestureContext = { _, _ -> gestureContext },
        onGesture = { _, action -> fired.add("fired ${action.kind}") },
        onPaging = { fired.add("paged $it") },
        pageDrag = pages,
    )

    private var clock = 0L

    private fun DikcizHomeGestureDetector.touch(action: Int, x: Float, y: Float): Boolean {
        clock += 16
        val event = MotionEvent.obtain(1_000, 1_000 + clock, action, x, y, 0)
        val claimed = onTouchEvent(event)
        event.recycle()
        return claimed
    }

    @Test
    fun aPagingSwipeIsFollowedFromThePagingTolerance() {
        val pages = Pages()
        val detector = detector(pages, DikcizGestureContext(hasPageToRight = true))
        detector.touch(MotionEvent.ACTION_DOWN, 700f, 900f)
        assertFalse(detector.touch(MotionEvent.ACTION_MOVE, 700f - pagingSlop, 900f))
        assertTrue(detector.touch(MotionEvent.ACTION_MOVE, 700f - pagingSlop - 1, 900f))
        assertEquals(listOf("begin Right"), pages.events)
        assertEquals(-1f, pages.travel, 0f)
        // Turning downward later does not change the axis.
        assertTrue(detector.touch(MotionEvent.ACTION_MOVE, 500f, 1500f))
        assertEquals(-(200f - pagingSlop), pages.travel, 0f)
        detector.touch(MotionEvent.ACTION_MOVE, 300f, 1500f)
        assertTrue(detector.touch(MotionEvent.ACTION_UP, 100f, 1500f))
        assertEquals("end", pages.events.last())
        assertTrue("leftward speed is negative: ${pages.velocity}", pages.velocity < 0f)
        assertTrue(fired.isEmpty())
    }

    @Test
    fun anEdgeSwipeOnAWidgetGivesWayInsteadOfGoingDead() {
        // Rightmost page, finger starts on a widget and swipes
        // toward the page that does not exist: the page drag
        // is claimed so the row end can give way and settle
        // back, exactly as on empty space.
        val pages = Pages()
        val detector = detector(
            pages,
            DikcizGestureContext(startOnWidget = true, hasPageToLeft = true),
        )
        detector.touch(MotionEvent.ACTION_DOWN, 300f, 900f)
        assertFalse(detector.touch(MotionEvent.ACTION_MOVE, 300f - pagingSlop, 900f))
        assertTrue(detector.touch(MotionEvent.ACTION_MOVE, 300f - pagingSlop - 1, 900f))
        assertEquals(listOf("begin Right"), pages.events)
        assertTrue(detector.touch(MotionEvent.ACTION_MOVE, 100f, 900f))
        assertTrue(detector.touch(MotionEvent.ACTION_UP, 100f, 900f))
        assertEquals("end", pages.events.last())
        assertTrue(fired.isEmpty())

        // A mapped swipe still never fires over a widget; at
        // the end it gives way instead.
        fired.clear()
        val mappedPages = Pages()
        val mapped = detector(
            mappedPages,
            DikcizGestureContext(startOnWidget = true, hasPageToLeft = true),
            DikcizGesturesConfiguration(
                mapOf(
                    DikcizGesture.SwipeLeft to DikcizGestureMapping(
                        DikcizGestureAction.OPEN_DRAWER,
                    ),
                ),
            ),
        )
        mapped.touch(MotionEvent.ACTION_DOWN, 300f, 900f)
        assertTrue(mapped.touch(MotionEvent.ACTION_MOVE, 100f, 900f))
        mapped.touch(MotionEvent.ACTION_UP, 100f, 900f)
        assertEquals(listOf("begin Right", "end"), mappedPages.events)
        assertTrue(fired.isEmpty())

        // A declared gesture region keeps the whole touch.
        val regionPages = Pages()
        val region = detector(
            regionPages,
            DikcizGestureContext(
                startOnWidget = true,
                startOnWidgetGestureRegion = true,
                hasPageToLeft = true,
            ),
        )
        region.touch(MotionEvent.ACTION_DOWN, 300f, 900f)
        assertFalse(region.touch(MotionEvent.ACTION_MOVE, 100f, 900f))
        region.touch(MotionEvent.ACTION_UP, 100f, 900f)
        assertTrue(regionPages.events.isEmpty())
        assertTrue(fired.isEmpty())
    }

    @Test
    fun aSwipeDownOnAScrolledWidgetScrollsItBack() {
        // A native list (Google Calendar) scrolled down from
        // its top: a swipe-down is the list scrolling back,
        // never paging or the row-end give-way, even with a
        // page below and none above.
        val pages = Pages()
        val scrolling = detector(
            pages,
            DikcizGestureContext(
                startOnWidget = true,
                startOnScrollableWidget = true,
                widgetCanScrollUp = true,
                widgetCanScrollDown = true,
                hasPageBelow = true,
            ),
        )
        scrolling.touch(MotionEvent.ACTION_DOWN, 300f, 500f)
        assertFalse(scrolling.touch(MotionEvent.ACTION_MOVE, 300f, 900f))
        scrolling.touch(MotionEvent.ACTION_UP, 300f, 900f)
        assertTrue(pages.events.isEmpty())
        assertTrue(fired.isEmpty())

        // At the list's top edge the same swipe-down gives
        // way instead: the edge answers, the middle scrolls.
        val edgePages = Pages()
        val atEdge = detector(
            edgePages,
            DikcizGestureContext(
                startOnWidget = true,
                startOnScrollableWidget = true,
                widgetCanScrollUp = false,
                widgetCanScrollDown = true,
                hasPageBelow = true,
            ),
        )
        atEdge.touch(MotionEvent.ACTION_DOWN, 300f, 500f)
        assertTrue(atEdge.touch(MotionEvent.ACTION_MOVE, 300f, 900f))
        assertEquals(listOf("begin Up"), edgePages.events)
        atEdge.touch(MotionEvent.ACTION_UP, 300f, 900f)
        assertEquals("end", edgePages.events.last())
        assertTrue(fired.isEmpty())
    }

    @Test
    fun aDiagonalWaitsForALongerSide() {
        val pages = Pages()
        val detector = detector(
            pages,
            DikcizGestureContext(hasPageToRight = true, hasPageAbove = true),
        )
        detector.touch(MotionEvent.ACTION_DOWN, 700f, 900f)
        assertFalse(detector.touch(MotionEvent.ACTION_MOVE, 660f, 940f))
        assertTrue(pages.events.isEmpty())
        assertTrue(detector.touch(MotionEvent.ACTION_MOVE, 640f, 1020f))
        assertEquals(listOf("begin Up"), pages.events)
    }

    @Test
    fun mappedSwipesTheAppListAndScrollingKeepTheirTouch() {
        val pages = Pages()
        val takenOver = DikcizGesturesConfiguration(
            mapOf(
                DikcizGesture.SwipeLeft to DikcizGestureMapping(
                    DikcizGestureAction.OPEN_DRAWER,
                    edgeOnly = false,
                ),
            ),
        )
        val mapped = detector(pages, DikcizGestureContext(hasPageToRight = true), takenOver)
        mapped.touch(MotionEvent.ACTION_DOWN, 700f, 900f)
        assertFalse(mapped.touch(MotionEvent.ACTION_MOVE, 650f, 900f))
        assertTrue(mapped.touch(MotionEvent.ACTION_MOVE, 500f, 900f))
        mapped.touch(MotionEvent.ACTION_UP, 500f, 900f)
        assertEquals(listOf("fired OpenDrawer"), fired)

        // Bottom edge: the app list, never the page below.
        fired.clear()
        val bottom = detector(
            pages,
            DikcizGestureContext(startInBottomZone = true, hasPageBelow = true),
        )
        bottom.touch(MotionEvent.ACTION_DOWN, 300f, 1700f)
        bottom.touch(MotionEvent.ACTION_MOVE, 300f, 1500f)
        bottom.touch(MotionEvent.ACTION_UP, 300f, 1500f)
        assertEquals(listOf("fired OpenDrawer"), fired)

        val scrolling = detector(
            pages,
            DikcizGestureContext(
                startOnWidget = true,
                startOnScrollableWidget = true,
                widgetCanScrollDown = true,
                hasPageBelow = true,
            ),
        )
        scrolling.touch(MotionEvent.ACTION_DOWN, 300f, 900f)
        assertFalse(scrolling.touch(MotionEvent.ACTION_MOVE, 300f, 500f))
        assertTrue(pages.events.isEmpty())
    }

    @Test
    fun aFingerOnMovingPagesTakesThemOver() {
        val pages = Pages().apply { movingAxis = PageNavigationAxis.Horizontal }
        val detector = detector(pages, DikcizGestureContext())
        assertTrue(detector.touch(MotionEvent.ACTION_DOWN, 500f, 900f))
        detector.touch(MotionEvent.ACTION_MOVE, 450f, 700f)
        assertEquals(-50f, pages.travel, 0f)
        detector.touch(MotionEvent.ACTION_CANCEL, 450f, 700f)
        assertEquals(listOf("catch", "cancel"), pages.events)

        // The dock keeps its own touch.
        pages.events.clear()
        val dock = detector(pages, DikcizGestureContext(startOnDock = true))
        assertFalse(dock.touch(MotionEvent.ACTION_DOWN, 500f, 1800f))
        assertTrue(pages.events.isEmpty())
    }

    private fun rail(pages: Int, selected: Int, requested: MutableList<Int>): DikcizPageIndicatorView {
        val activity = org.robolectric.Robolectric
            .buildActivity(android.app.Activity::class.java).setup().get()
        val view = DikcizPageIndicatorView(activity)
        view.setPages(List(pages) { "Page ${it + 1}" })
        view.setSelectedPageIndex(selected)
        view.onPageSelectionRequested = { index ->
            requested.add(index)
            view.setSelectedPageIndex(index)
        }
        activity.setContentView(view)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(824, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(96, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 824, 96)
        return view
    }

    private fun View.send(action: Int, x: Float) {
        val event = MotionEvent.obtain(1_000, 1_016, action, x, 48f, 0)
        onTouchEvent(event)
        event.recycle()
    }

    @Test
    fun holdingTheDotsAndSlidingRunsThroughThePages() {
        val requested = mutableListOf<Int>()
        val view = rail(pages = 5, selected = 0, requested)
        // Five dots, 28px apart, centred on 412px.
        view.send(MotionEvent.ACTION_DOWN, 356f)
        Shadows.shadowOf(android.os.Looper.getMainLooper())
            .idleFor(Duration.ofMillis(ViewConfiguration.getLongPressTimeout() + 10L))
        assertTrue(view.isHeld)
        for (x in listOf(376f, 396f, 436f, 476f, 900f, 356f)) {
            view.send(MotionEvent.ACTION_MOVE, x)
        }
        view.send(MotionEvent.ACTION_UP, 356f)
        assertEquals(listOf(1, 2, 3, 4, 0), requested)
        assertFalse(view.isHeld)
    }

    @Test
    fun theHomeDotIsSpoken() {
        val view = rail(pages = 3, selected = 0, mutableListOf())
        view.setHomePageIndex(1)
        assertEquals(null, ViewCompat.getStateDescription(view))
        view.setSelectedPageIndex(1)
        assertEquals("Home page", ViewCompat.getStateDescription(view).toString())
    }
}
