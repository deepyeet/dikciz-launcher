package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DikcizTapGestureTest {
    @Test
    fun driftingTapReleasedInsideTileStillResolves() {
        // Regression: move past touch slop used to clear the pending
        // tap, so release inside the group/app tile did nothing.
        assertTrue(
            DikcizTapGesture.resolvesAsTap(
                isMoveReady = false,
                isTapExpired = false,
                releasedInsideTile = true,
            ),
        )
    }

    @Test
    fun longPressAndExpiredPressDoNotResolveAsTap() {
        assertFalse(
            DikcizTapGesture.resolvesAsTap(
                isMoveReady = true,
                isTapExpired = false,
                releasedInsideTile = true,
            ),
        )
        assertFalse(
            DikcizTapGesture.resolvesAsTap(
                isMoveReady = false,
                isTapExpired = true,
                releasedInsideTile = true,
            ),
        )
        assertFalse(
            DikcizTapGesture.resolvesAsTap(
                isMoveReady = false,
                isTapExpired = false,
                releasedInsideTile = false,
            ),
        )
    }

    @Test
    fun releaseBoundsAreTileLocal() {
        assertTrue(
            DikcizTapGesture.releaseInsideTile(150f, 260f, 100, 200, 120, 120),
        )
        assertFalse(
            DikcizTapGesture.releaseInsideTile(220f, 260f, 100, 200, 120, 120),
        )
        assertFalse(
            DikcizTapGesture.releaseInsideTile(150f, 199f, 100, 200, 120, 120),
        )
    }

    @Test
    fun groupPanelOnlyInterceptsDeliberateVerticalDrags() {
        val slop = DikcizTapGesture.panelInterceptSlopPixels(
            touchSlopPixels = 24,
            density = 3f,
        )
        assertEquals(72f, slop, 0.001f)
        // Tap drift inside the old stock slop and beyond it.
        assertFalse(DikcizTapGesture.panelShouldIntercept(10f, 30f, slop))
        assertFalse(DikcizTapGesture.panelShouldIntercept(60f, 70f, slop))
        // Horizontal-dominant movement is not a panel scroll.
        assertFalse(DikcizTapGesture.panelShouldIntercept(120f, 80f, slop))
        // Deliberate vertical drag scrolls.
        assertTrue(DikcizTapGesture.panelShouldIntercept(10f, 90f, slop))
        assertTrue(DikcizTapGesture.panelShouldIntercept(-5f, -90f, slop))
    }
}
