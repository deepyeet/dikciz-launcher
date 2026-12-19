package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DikcizPagingGestureTest {
    private fun resolve(
        gesture: DikcizGesture,
        context: DikcizGestureContext,
        configuration: DikcizGesturesConfiguration = DikcizGesturesConfiguration(),
    ) = DikcizGesturePrecedence.resolve(gesture, configuration, context)

    @Test
    fun swipeTowardNeighbourPagesEvenFromWidget() {
        assertEquals(
            DikcizGestureDecision.Paging(PageMoveDirection.Right),
            resolve(
                DikcizGesture.SwipeLeft,
                DikcizGestureContext(startOnWidget = true, hasPageToRight = true),
            ),
        )
        assertEquals(
            DikcizGestureDecision.Paging(PageMoveDirection.Down),
            resolve(
                DikcizGesture.SwipeUp,
                DikcizGestureContext(startOnWidget = true, hasPageBelow = true),
            ),
        )
        assertEquals(
            DikcizGestureDecision.Paging(PageMoveDirection.Up),
            resolve(
                DikcizGesture.SwipeDown,
                DikcizGestureContext(startOnWidget = true, hasPageAbove = true),
            ),
        )
    }

    @Test
    fun bottomZoneSwipeUpStillOpensDrawer() {
        val decision = resolve(
            DikcizGesture.SwipeUp,
            DikcizGestureContext(
                startOnWidget = true,
                startInBottomZone = true,
                hasPageBelow = true,
            ),
        )
        assertTrue(decision is DikcizGestureDecision.Fire)
        assertEquals(
            DikcizGestureActionKind.OpenDrawer,
            (decision as DikcizGestureDecision.Fire).action.kind,
        )
    }

    @Test
    fun gestureRegionStartNeverPagesOrFires() {
        // Letter-pad swipe: every direction has a neighbour, the
        // start is in the widget edge strip and the bottom zone —
        // all of which would otherwise page or open the drawer.
        val context = DikcizGestureContext(
            startOnWidget = true,
            startOnWidgetGestureRegion = true,
            startInWidgetEdgeStrip = true,
            startInBottomZone = true,
            hasPageToLeft = true,
            hasPageToRight = true,
            hasPageAbove = true,
            hasPageBelow = true,
        )
        for (gesture in DikcizGesture.entries) {
            assertEquals(
                "$gesture from gesture region",
                DikcizGestureDecision.Ignore("widget_gesture_region"),
                resolve(gesture, context),
            )
        }
        // Even an explicit edgeOnly=false takeover mapping yields:
        // the region is the widget's control, not canvas.
        val explicit = DikcizGesturesConfiguration(
            mapOf(
                DikcizGesture.SwipeLeft to DikcizGestureMapping(
                    DikcizGestureAction(DikcizGestureActionKind.OpenSearch),
                    edgeOnly = false,
                ),
            ),
        )
        assertEquals(
            DikcizGestureDecision.Ignore("widget_gesture_region"),
            resolve(DikcizGesture.SwipeLeft, context, explicit),
        )
        // Outside the region the same swipe still pages.
        assertEquals(
            DikcizGestureDecision.Paging(PageMoveDirection.Right),
            resolve(
                DikcizGesture.SwipeLeft,
                context.copy(startOnWidgetGestureRegion = false),
            ),
        )
    }

    @Test
    fun gestureRegionDeclarationValidationAndLongPress() {
        val region = DikcizWidgetGestureRegion.validated(
            left = 200.0, top = 16.0, right = 244.0, bottom = 52.0,
            active = false,
        )!!
        assertTrue(region.contains(200f, 16f))
        assertTrue(region.contains(243.9f, 51.9f))
        assertFalse(region.contains(244f, 30f))
        assertFalse(region.contains(100f, 30f))
        // Long-press edit suppressed in-region, kept outside it,
        // suppressed everywhere on the widget while active.
        assertTrue(region.suppressesLongPress(220f, 30f))
        assertFalse(region.suppressesLongPress(100f, 100f))
        assertTrue(
            region.copy(active = true).suppressesLongPress(100f, 100f),
        )
        // Malformed or card-sized declarations are refused, so a
        // declaration cannot carve out the whole widget.
        assertNull(
            DikcizWidgetGestureRegion.validated(
                10.0, 10.0, 10.0, 50.0, false,
            ),
        )
        assertNull(
            DikcizWidgetGestureRegion.validated(
                -1.0, 10.0, 50.0, 50.0, false,
            ),
        )
        assertNull(
            DikcizWidgetGestureRegion.validated(
                0.0, 0.0, 800.0, 600.0, false,
            ),
        )
        assertNull(
            DikcizWidgetGestureRegion.validated(
                Double.NaN, 0.0, 50.0, 50.0, false,
            ),
        )
    }

    @Test
    fun noNeighbourNoPagingAndExplicitMappingWins() {
        assertTrue(
            resolve(DikcizGesture.SwipeLeft, DikcizGestureContext())
                is DikcizGestureDecision.Ignore,
        )
        val explicit = DikcizGesturesConfiguration(
            mapOf(
                DikcizGesture.SwipeDown to DikcizGestureMapping(
                    DikcizGestureAction(DikcizGestureActionKind.OpenSearch),
                    edgeOnly = false,
                ),
            ),
        )
        assertTrue(
            resolve(
                DikcizGesture.SwipeDown,
                DikcizGestureContext(hasPageAbove = true),
                explicit,
            ) is DikcizGestureDecision.Fire,
        )
    }
}
