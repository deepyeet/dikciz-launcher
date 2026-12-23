package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * FQ1: Frequent widget label/search overlap. The cell
 * reserves icon + gap + label (+ metadata) exactly, the
 * search row is reserved above the grid, and no label
 * rect intersects the search row or another cell's icon
 * at fontScale 1.0/1.3 and widths 360/412/480dp.
 */
class DikcizAppCellGeometryTest {

    private fun geometry(
        fontScale: Float,
        widthDp: Int,
        showMetadata: Boolean = false,
    ): DikcizAppCellGeometry.Geometry {
        val density = 2.625f
        return DikcizAppCellGeometry.compute(
            tokens = LauncherDesignTokens.metrics(
                LauncherSurface.FrequentWidget,
            ),
            fontScale = fontScale,
            density = density,
            columns = 4,
            widthPx = (widthDp * density).toInt(),
            showMetadata = showMetadata,
        )
    }

    @Test
    fun searchAndLabelsNeverOverlap() {
        for (fontScale in listOf(1.0f, 1.3f)) {
            for (widthDp in listOf(360, 412, 480)) {
                val density = 2.625f
                val widthPx = (widthDp * density).toInt()
                val geo = geometry(fontScale, widthDp)
                val search = geo.searchRect(widthPx)
                for (row in 0..2) {
                    for (column in 0..3) {
                        val icon = geo.iconRect(row, column)
                        val label = geo.labelRect(row, column)
                        assertFalse(
                            "search overlaps label " +
                                "$fontScale/$widthDp",
                            search.intersects(label),
                        )
                        assertFalse(
                            "search overlaps icon " +
                                "$fontScale/$widthDp",
                            search.intersects(icon),
                        )
                        assertTrue(
                            "label below icon",
                            label.top >= icon.bottom,
                        )
                        // Label stays inside its own cell:
                        // it cannot reach the next row's icon.
                        val cellBottom = geo.searchRowHeightPx +
                            (row + 1) * geo.cellHeightPx
                        assertTrue(label.bottom <= cellBottom)
                        if (row < 2) {
                            assertFalse(
                                label.intersects(
                                    geo.iconRect(row + 1, column),
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun cellHeightIsSumOfParts() {
        val geo = geometry(1.3f, 412, showMetadata = true)
        assertEquals(
            geo.iconPx + geo.gapPx + geo.labelHeightPx +
                geo.metadataHeightPx,
            geo.cellHeightPx,
        )
        assertTrue(geo.gapPx > 0)
        assertTrue(geo.labelHeightPx > 0)
        assertTrue(geo.metadataHeightPx > 0)
        // Font scale grows the reserved label line.
        assertTrue(
            geometry(1.3f, 412).labelHeightPx >
                geometry(1.0f, 412).labelHeightPx,
        )
    }

    @Test
    fun iconNeverExceedsTokenOrCell() {
        val density = 2.625f
        val tokens = LauncherDesignTokens.metrics(
            LauncherSurface.FrequentWidget,
        )
        val geo = geometry(1.0f, 360)
        assertTrue(
            geo.iconPx <= LauncherDesignTokens.dpToPx(
                tokens.iconDp, density,
            ),
        )
        assertTrue(geo.iconPx <= geo.cellWidthPx)
        // A narrow cell shrinks the icon, never the label.
        val narrow = DikcizAppCellGeometry.compute(
            tokens = tokens,
            fontScale = 1.0f,
            density = density,
            columns = 8,
            widthPx = (360 * density).toInt(),
        )
        assertTrue(narrow.iconPx <= narrow.cellWidthPx)
        assertEquals(geo.labelHeightPx, narrow.labelHeightPx)
    }

    @Test
    fun hiddenLabelsReserveNoLabelLine() {
        val density = 2.625f
        val geo = DikcizAppCellGeometry.compute(
            tokens = LauncherDesignTokens.metrics(
                LauncherSurface.FrequentWidget,
            ),
            fontScale = 1.3f,
            density = density,
            columns = 4,
            widthPx = (412 * density).toInt(),
            showLabels = false,
        )
        assertEquals(0, geo.labelHeightPx)
        assertEquals(0, geo.gapPx)
        assertEquals(geo.iconPx, geo.cellHeightPx)
    }
}
