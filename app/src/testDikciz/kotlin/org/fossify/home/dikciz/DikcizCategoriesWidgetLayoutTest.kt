package org.fossify.home.dikciz

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.84.0 categories page: search bar at the top, a huge
 * empty gap, the top row mid-screen, the first section
 * header at the bottom and the rest below the fold. Three
 * layout defects compounded: the tile view claimed the
 * full AT_MOST height in the ScrollView, the widget
 * content wrapped instead of filling its cell, and the
 * widget drew no panel surface over the wallpaper.
 */
class DikcizCategoriesWidgetLayoutTest {

    private fun source(name: String): String {
        val candidates = listOf(
            File("app/src/dikciz/kotlin/org/fossify/home/dikciz/$name"),
            File("src/dikciz/kotlin/org/fossify/home/dikciz/$name"),
            File("../app/src/dikciz/kotlin/org/fossify/home/dikciz/$name"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("source not found: $name")
        return file.readText()
    }

    @Test
    fun tileMeasureRespectsSpecMode() {
        val tile = source("DikcizAppShortcutTileView.kt")
        assertFalse(
            tile.contains(
                "setMeasuredDimension(availableWidth, availableHeight)",
            ),
        )
        assertTrue(tile.contains("resolveSize(desiredHeight, heightMeasureSpec)"))
        assertTrue(tile.contains("MeasureSpec.UNSPECIFIED"))
    }

    @Test
    fun categoriesContentFillsCell() {
        val activity = source("DikcizHomeActivity.kt")
        assertTrue(activity.contains("widget is CategoriesHomeWidget ||"))
        assertTrue(activity.contains("val fillsCell"))
    }

    @Test
    fun categoriesWidgetDrawsPanel() {
        val view = source("DikcizCategoriesWidgetView.kt")
        assertTrue(
            view.contains(
                "setBackgroundResource(R.drawable.dikciz_panel_background)",
            ),
        )
    }
}
