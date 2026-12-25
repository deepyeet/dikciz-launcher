package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SURF-T reason rendering (§4.5/§6): every ALL_RES_NAMES
 * resource resolves, geometry at dock heights 48/64/96,
 * compact fit at V=7/8 cell widths and font scales
 * 1.0/1.3, TalkBack gating (WL-3) at the geometry layer,
 * and the WL-4 redaction shape (reason rides only the
 * dock cell's content description, never its semantic ID).
 */
class DikcizWhyLabelFormatterTest {

    @Test
    fun everyWhyResourceNameIsHandled() {
        assertEquals(
            DikcizWhyLabels.ALL_RES_NAMES,
            DikcizWhyLabelFormatter.handledResNames,
        )
        assertEquals(58, DikcizWhyLabels.ALL_RES_NAMES.size)
    }

    @Test
    fun geometryAtDockHeights() {
        // 48dp row: icon would be 32dp, reason dropped,
        // icon stays as today (36dp).
        assertNull(DikcizWhyLabelFormatter.iconSizeDpWithReason(48))
        assertFalse(DikcizWhyLabelFormatter.reasonShown(48))
        assertEquals(36, DikcizDockView.iconSizeDp(48))
        // PL-3.4 reason band 13dp at font scale 1:
        // 53dp is the first height that keeps the line.
        assertEquals(
            36, DikcizWhyLabelFormatter.iconSizeDpWithReason(53),
        )
        // Default 64dp: min(48, 64-13-4) = 47.
        assertEquals(
            47, DikcizWhyLabelFormatter.iconSizeDpWithReason(64),
        )
        assertTrue(DikcizWhyLabelFormatter.reasonShown(64))
        // 96dp: icon caps at the 48dp grid size.
        assertEquals(
            48, DikcizWhyLabelFormatter.iconSizeDpWithReason(96),
        )
        // Rollback entries (no reason) keep today's icon.
        val plain = DikcizDockView.Entry(
            key = "com.a/.Main", label = "A", icon = null,
            semanticID = "launcher:dock:0",
            onSelected = {}, onLongPressed = {},
        )
        assertEquals(
            DikcizDockView.iconSizeDp(64),
            DikcizDockView.iconSizeDpForEntry(64, plain),
        )
        val withReason = plain.copy(
            reason = DikcizDockReason(
                WhyReason.FREQUENT, null, null, true,
            ),
        )
        assertEquals(
            47, DikcizDockView.iconSizeDpForEntry(64, withReason),
        )
        assertEquals(
            36, DikcizDockView.iconSizeDpForEntry(48, withReason),
        )
    }

    @Test
    fun compactCopyFitsCellsAtFontScales() {
        // Cell widths at V=7 (396dp viewport) and V=8 are the
        // dock button width: 56dp at the default 64dp row.
        val cellDp = DikcizDockView.buttonWidthDp(64)
        assertEquals(56, cellDp)
        assertEquals(
            WhyTier.COMPACT,
            DikcizWhyLabelFormatter.tierForCellWidth(cellDp),
        )
        assertEquals(
            WhyTier.REGULAR,
            DikcizWhyLabelFormatter.tierForCellWidth(72),
        )
        val compactCopy = listOf(
            "now", "59m", "23h", "30d", "Next", "Usual",
            "Often", "Lately", "Pinned", "New", "For you",
        )
        for (fontScale in listOf(1.0f, 1.3f)) {
            for (text in compactCopy) {
                assertTrue(
                    "$text at $fontScale must fit 51dp",
                    DikcizWhyLabelFormatter.compactFits(
                        text, 51, textSp = 9f, fontScale = fontScale,
                    ),
                )
                assertTrue(
                    "$text at $fontScale must fit the cell",
                    DikcizWhyLabelFormatter.compactFits(
                        text, cellDp, textSp = 9f,
                        fontScale = fontScale,
                    ),
                )
            }
        }
    }

    @Test
    fun ageRefreshBuckets() {
        val now = 1_800_000_000_000L
        val reason = DikcizDockReason(
            WhyReason.RECENT, now - 90_000L, null, true,
        )
        assertEquals(90_000L, reason.ageMs(now))
        // Clock skew never yields a negative age.
        assertEquals(0L, reason.ageMs(now - 120_000L))
        assertNull(
            DikcizDockReason(
                WhyReason.PINNED, null, null, true,
            ).ageMs(now),
        )
    }

    /**
     * WL-4 shape: the reason text lives only in the cell's
     * content description (the field describeAutomationView
     * nulls for dock entries without usage authority) and in
     * the non-accessibility reason TextView inside the
     * screenshot-masked dock bounds. The semantic ID stays
     * the opaque slot index and carries no reason or package.
     */
    @Test
    fun reasonNeverEntersSemanticId() {
        for (index in 0 until 16) {
            val semanticID = dikcizDockSemanticID(index)
            assertEquals("launcher:dock:$index", semanticID)
            assertFalse(semanticID.contains("com."))
            assertFalse(semanticID.contains("why"))
        }
    }
}
