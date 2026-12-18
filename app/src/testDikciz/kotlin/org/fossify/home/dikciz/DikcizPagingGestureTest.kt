package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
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
    fun noNeighbourNoPagingAndExplicitMappingWins() {
        assertTrue(
            resolve(DikcizGesture.SwipeLeft, DikcizGestureContext())
                is DikcizGestureDecision.Ignore,
        )
        // A default (edgeOnly) explicit mapping still yields to
        // canvas paging when a neighbour exists; edgeOnly = false
        // is the deliberate takeover that fires instead.
        val explicit = DikcizGesturesConfiguration(
            mapOf(
                DikcizGesture.SwipeDown to DikcizGestureMapping(
                    DikcizGestureAction(DikcizGestureActionKind.OpenSearch),
                ),
            ),
        )
        assertEquals(
            DikcizGestureDecision.Paging(PageMoveDirection.Up),
            resolve(
                DikcizGesture.SwipeDown,
                DikcizGestureContext(hasPageAbove = true),
                explicit,
            ),
        )
        val takeover = DikcizGesturesConfiguration(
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
                takeover,
            ) is DikcizGestureDecision.Fire,
        )
    }
}
