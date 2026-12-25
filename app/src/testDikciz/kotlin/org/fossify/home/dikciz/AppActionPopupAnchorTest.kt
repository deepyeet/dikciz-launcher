package org.fossify.home.dikciz

import android.graphics.Rect
import org.fossify.home.dikciz.ui.overlay.UiMenuPlacement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** PL-2.3 menu placement: never covers the anchor. */
@RunWith(RobolectricTestRunner::class)
class AppActionPopupAnchorTest {
    private fun place(
        anchor: Rect,
        width: Int = 600,
        height: Int = 500,
        hostWidth: Int = 1080,
        hostHeight: Int = 2400,
    ) = UiMenuPlacement.place(
        hostWidth, hostHeight, anchor, width, height, margin = 32,
    )

    @Test
    fun placesBelowWhenRoomFits() {
        val placement = place(Rect(400, 200, 680, 400))
        assertEquals(432, placement.top)
        assertEquals(500, placement.height)
    }

    @Test
    fun bottomAnchorFlipsAbove() {
        val placement = place(Rect(400, 2000, 680, 2200))
        assertEquals(2000 - 32 - 500, placement.top)
    }

    @Test
    fun leftAndRightAnchorsClampInsideMargins() {
        assertEquals(32, place(Rect(0, 200, 120, 400)).left)
        assertEquals(
            1080 - 32 - 600,
            place(Rect(960, 200, 1080, 400)).left,
        )
    }

    @Test
    fun tallMenuBesideOrCappedNeverCoversAnchor() {
        val anchor = Rect(400, 1000, 680, 1200)
        val placement = place(anchor, height = 2200)
        val covers = placement.top < anchor.bottom &&
            placement.top + placement.height > anchor.top &&
            placement.left < anchor.right &&
            placement.left + 600 > anchor.left
        assertTrue(!covers)
        assertTrue(placement.height <= 2400 - 64)
    }

    @Test
    fun pageSizedAnchorCentresMenu() {
        val placement = place(Rect(0, 0, 1080, 2400))
        assertEquals((1080 - 600) / 2, placement.left)
        assertEquals((2400 - 500) / 2, placement.top)
        assertEquals(500, placement.height)
    }

    @Test
    fun smallWindowCapsHeightToLargerSide() {
        val placement = place(
            Rect(100, 500, 300, 700),
            width = 560, height = 900,
            hostWidth = 720, hostHeight = 1280,
        )
        assertTrue(placement.height <= 516)
        assertTrue(
            placement.top + placement.height <= 516 ||
                placement.top >= 700,
        )
    }
}
