package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CF1: category preview is up to four tiny icons,
 * frecency first, start-aligned (thumb covers the
 * right), hidden/archived never previewed, TalkBack
 * names the category, count and first members.
 */
class DikcizCategoryPreviewTest {

    private fun member(
        label: String,
        frecency: Double,
        hidden: Boolean = false,
        archived: Boolean = false,
        component: String = "com.example.$label/.Main",
    ) = DikcizCategoryPreview.Member(
        label = label,
        component = component,
        frecency = frecency,
        hidden = hidden,
        archived = archived,
    )

    @Test
    fun computeOrdersFrecencyThenLabelAndCapsAtFour() {
        val preview = DikcizCategoryPreview.compute(
            listOf(
                member("beta", 5.0),
                member("Alpha", 5.0),
                member("Top", 9.0),
                member("Low", 1.0),
                member("Mid", 3.0),
                member("Extra", 0.5),
            ),
        )
        assertEquals(
            listOf("Top", "Alpha", "beta", "Mid"),
            preview.map { it.label },
        )
    }

    @Test
    fun computeExcludesHiddenAndArchived() {
        val preview = DikcizCategoryPreview.compute(
            listOf(
                member("Secret", 100.0, hidden = true),
                member("Old", 90.0, archived = true),
                member("Shown", 1.0),
            ),
        )
        assertEquals(
            listOf("Shown"),
            preview.map { it.label },
        )
    }

    @Test
    fun computeDedupesComponentsAndHonoursMax() {
        val preview = DikcizCategoryPreview.compute(
            listOf(
                member("One", 3.0, component = "a/.Main"),
                member("One Again", 2.0, component = "a/.Main"),
                member("Two", 1.0),
            ),
            max = 2,
        )
        assertEquals(
            listOf("One", "Two"),
            preview.map { it.label },
        )
        assertTrue(
            DikcizCategoryPreview.compute(
                listOf(member("One", 1.0)),
                max = 0,
            ).isEmpty(),
        )
    }

    @Test
    fun firstIconStartEdgeEqualsRowStartPadding() {
        // 18dp icons, 4dp gap at density 2: 36px + 8px.
        val edges = DikcizCategoryPreview.iconLeftEdgesPx(
            iconCount = 4,
            iconPx = 36,
            gapPx = 8,
            startPaddingPx = 16,
            rowWidthPx = 248,
            rtl = false,
        )
        assertEquals(listOf(16, 60, 104, 148), edges)
    }

    @Test
    fun rtlMirrorsPreviewToTheStartEdge() {
        val edges = DikcizCategoryPreview.iconLeftEdgesPx(
            iconCount = 4,
            iconPx = 36,
            gapPx = 8,
            startPaddingPx = 16,
            rowWidthPx = 248,
            rtl = true,
        )
        // First icon's right edge is one start-padding
        // from the row's right edge; order runs right to
        // left.
        assertEquals(listOf(196, 152, 108, 64), edges)
        assertEquals(248 - 16, edges.first() + 36)
    }

    @Test
    fun talkBackLabelWithPluralsAndIncluding() {
        assertEquals(
            "Finance, 5 apps, including Bank, Cards, Tax",
            DikcizCategoryPreview.talkBackLabel(
                "Finance",
                totalApps = 5,
                previewLabels = listOf(
                    "Bank", "Cards", "Tax", "Loans",
                ),
            ),
        )
        assertEquals(
            "Travel, 1 app, including Maps",
            DikcizCategoryPreview.talkBackLabel(
                "Travel",
                totalApps = 1,
                previewLabels = listOf("Maps"),
            ),
        )
        assertEquals(
            "Empty, 0 apps",
            DikcizCategoryPreview.talkBackLabel(
                "Empty",
                totalApps = 0,
                previewLabels = emptyList(),
            ),
        )
    }

    @Test
    fun previewTokensMatchSpec() {
        assertEquals(4, DikcizCategoryPreview.MAX_ICONS)
        assertEquals(4, DikcizCategoryPreview.GAP_DP)
        assertEquals(
            48,
            DikcizCategoryPreview.MIN_ROW_HEIGHT_DP,
        )
        // The 18dp group-mini token the preview renders at.
        assertEquals(
            18,
            LauncherDesignTokens.metrics(
                LauncherSurface.GroupMini,
            ).iconDp,
        )
    }
}
