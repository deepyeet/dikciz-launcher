package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppActionPopupAnchorTest {
    private fun place(
        anchor: AppAnchorBounds,
        width: Int = 600,
        height: Int = 500,
    ) = AppActionPopupAnchorCalculator.place(
        anchor = anchor,
        popupWidthPx = width,
        popupHeightPx = height,
        safeLeftPx = 0,
        safeTopPx = 0,
        safeRightPx = 1080,
        safeBottomPx = 2400,
        insetPx = 32,
        gapPx = 16,
    )

    @Test
    fun placesAboveAnchorWhenRoomFits() {
        val placement = place(AppAnchorBounds(400f, 1200f, 680f, 1400f))
        assertTrue(placement.aboveAnchor)
        assertEquals(1200 - 16 - 500, placement.topPx)
        assertEquals(540 - 300, placement.leftPx)
    }

    @Test
    fun topEdgeAnchorFlipsBelow() {
        val placement = place(AppAnchorBounds(400f, 60f, 680f, 260f))
        assertFalse(placement.aboveAnchor)
        assertEquals(260 + 16, placement.topPx)
    }

    @Test
    fun leftAndRightAnchorsClampInsideInsets() {
        val left = place(AppAnchorBounds(0f, 1200f, 120f, 1400f))
        assertEquals(32, left.leftPx)
        val right = place(AppAnchorBounds(960f, 1200f, 1080f, 1400f))
        assertEquals(1080 - 32 - 600, right.leftPx)
    }

    @Test
    fun oversizedPopupClampsInsideSafeArea() {
        // 1.3x font scale: taller popup than either side allows.
        val placement = place(
            AppAnchorBounds(400f, 1000f, 680f, 1200f),
            height = 2200,
        )
        assertTrue(placement.topPx >= 32)
        // Bottom edge lands exactly on the safe inset.
        assertEquals(2400 - 32, placement.topPx + 2200)
    }

    @Test
    fun safeAreaInsetsAreRespected() {
        val placement = AppActionPopupAnchorCalculator.place(
            anchor = AppAnchorBounds(400f, 300f, 680f, 500f),
            popupWidthPx = 600,
            popupHeightPx = 500,
            safeLeftPx = 0,
            safeTopPx = 100,
            safeRightPx = 1080,
            safeBottomPx = 2200,
            insetPx = 32,
            gapPx = 16,
        )
        assertFalse(placement.aboveAnchor)
        assertEquals(516, placement.topPx)
    }
}
