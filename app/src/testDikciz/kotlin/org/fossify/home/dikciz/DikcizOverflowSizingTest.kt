package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DikcizOverflowSizingTest {
    @Test
    fun preferredWidthWhenEverythingFits() {
        // Default dock: 6 entries at 56dp in 360dp.
        assertEquals(56, DikcizOverflowSizing.fitButtonWidthDp(360, 6, 56))
        assertTrue(DikcizOverflowSizing.fits(360, 6, 56))
    }

    @Test
    fun maximumDockCountShrinksToFit360() {
        // 8 x 56dp = 448dp does not fit 360dp (344dp inside the
        // dock's 8dp side margins): buttons shrink evenly.
        assertFalse(DikcizOverflowSizing.fits(344, 8, 56))
        val width = DikcizOverflowSizing.fitButtonWidthDp(344, 8, 56)
        assertEquals(43, width)
        assertTrue(width * 8 <= 344)
    }

    @Test
    fun maximumChromeShortcutsShrinkAndReserveIndicatorSpace() {
        // 8 x 48dp = 384dp in a 344dp row, with 48dp reserved
        // for the page indicator sharing the row.
        val width = DikcizOverflowSizing.fitButtonWidthDpWithReserve(
            availableDp = 344,
            count = 8,
            preferredDp = 48,
            reserveDp = 48,
            minimumDp = 36,
        )
        assertEquals(37, width)
        assertTrue(width * 8 + 48 <= 344)
    }

    @Test
    fun reserveIsDroppedWhenItWouldCrushButtons() {
        // Narrow row: keeping the reserve would go below the
        // minimum, so the full width is shared instead.
        val width = DikcizOverflowSizing.fitButtonWidthDpWithReserve(
            availableDp = 320,
            count = 8,
            preferredDp = 48,
            reserveDp = 48,
            minimumDp = 36,
        )
        assertEquals(40, width)
    }

    @Test
    fun degenerateInputsKeepPreferredWidth() {
        assertEquals(48, DikcizOverflowSizing.fitButtonWidthDp(360, 0, 48))
        assertEquals(48, DikcizOverflowSizing.fitButtonWidthDp(0, 8, 48))
        assertEquals(1, DikcizOverflowSizing.fitButtonWidthDp(4, 8, 48))
    }
}
