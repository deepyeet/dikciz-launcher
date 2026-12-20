package org.fossify.home.dikciz

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Bundled widgets carry no title chrome by default (the
 * command-deck clock is content, not a title), and the
 * frequent-apps widget is a tappable icon grid rather than a
 * package-name list.
 */
class DikcizBundledWidgetChromeTest {

    private fun library(): File =
        File("src/dikciz/assets/widget-library")
            .takeIf { it.isDirectory }
            ?: File("app/src/dikciz/assets/widget-library")

    private fun source(packageId: String, name: String): String =
        File(File(library(), packageId), name).readText()

    @Test
    fun bundledWidgetsHaveNoTitleChrome() {
        val packages = library().listFiles().orEmpty()
            .filter { it.isDirectory }
            .map { it.name }
            .filter { it !in setOf("command-deck", "home-dashboard") }
            .filter { !it.startsWith("_") }
        assertTrue(packages.isNotEmpty())
        for (packageId in packages) {
            val html = source(packageId, "index.html")
            assertFalse(
                "$packageId must not render an eyebrow title",
                html.contains("class=\"eyebrow\""),
            )
            assertFalse(
                "$packageId must not render a heading title",
                html.contains("<h1") || html.contains("<h2"),
            )
        }
    }

    @Test
    fun frequentAppsIsAnIconGridThatLaunches() {
        val html = source("frecency-apps", "index.html")
        val script = source("frecency-apps", "script.js")
        val css = source("frecency-apps", "style.css")
        assertTrue(html.contains("app-grid"))
        // Fit-to-cell: the column count is computed in script
        // from the measured cell, icons are the 48dp grid size,
        // and the grid never scrolls.
        assertTrue(script.contains("repeat("))
        assertTrue(css.contains("--icon:48px"))
        assertTrue(css.contains("overflow:hidden"))
        assertTrue(script.contains("\"appIcon\""))
        assertTrue(script.contains("\"appAction\""))
        assertTrue(script.contains("action: \"launch\""))
        assertFalse(
            "package names must not render as row detail",
            script.contains("detail.textContent = item.packageName"),
        )
    }

    @Test
    fun frequentAppsHasSearchAndLinearSemanticPreFilter() {
        val html = source("frecency-apps", "index.html")
        val script = source("frecency-apps", "script.js")
        val css = source("frecency-apps", "style.css")
        // Typed search, clear, and the hold-and-swipe pad.
        assertTrue(html.contains("id=\"search\""))
        assertTrue(html.contains("id=\"clear\""))
        assertTrue(html.contains("id=\"gesture\""))
        assertTrue(html.contains("id=\"letter-pad\""))
        assertTrue(html.contains("id=\"gesture-query\""))
        // Unified keyboard-aware scorer port over the whole
        // pool (SEARCH-RANKING-PLAN.md sections 3-4.6, parity
        // corpus search-ranking-parity-corpus.json), one
        // frecency projection (fields v2: category/dock).
        assertTrue(script.contains("search-ranking scorer begin"))
        assertTrue(script.contains("SearchScorer.rankEntries"))
        assertTrue(script.contains("search-ranking scorer end"))
        assertTrue(script.contains("kind: \"frecency\", limit: 512"))
        assertTrue(script.contains("weaklyGrouped"))
        assertTrue(script.contains("computeGroups"))
        // Gesture: linear semantic pre-filter anchored by
        // representative apps, not text input. Pointer
        // capture, release keeps the filter, cancel
        // restores the previous filter.
        // Nothing registers on pointerdown; vertical
        // displacement from the hold point steps through
        // the left-side list rows (0.94.0; the angular fan
        // mapping onto a list display is gone).
        assertTrue(script.contains("setPointerCapture"))
        assertTrue(script.contains("gestureEnd(true)"))
        assertTrue(script.contains("gestureEnd(false)"))
        assertFalse(script.contains("A-D"))
        assertTrue(script.contains("indexForDisplacement"))
        assertTrue(script.contains("FILTER_HYSTERESIS"))
        assertFalse(
            "angular fan mapping must not return",
            script.contains("atan2"),
        )
        assertTrue(script.contains("inGroup"))
        assertTrue(script.contains("representative"))
        assertTrue(html.contains(">Filter</button>"))
        val pointerDown = script
            .substringAfter("addEventListener(\"pointerdown\"")
            .substringBefore("addEventListener(\"pointermove\"")
        assertFalse(
            "pointerdown must not register the starting cell",
            pointerDown.contains("gestureTrack(event);"),
        )
        // Bridge-ready safety: the inline script runs before
        // the host injects window.frecency, so host calls go
        // through the guarded helper, loading paints first,
        // and frecency-ready triggers the load. (0.72 threw
        // at init and the grid never loaded.)
        assertTrue(script.contains("hostCommand"))
        assertTrue(script.contains("\"not_ready\""))
        assertTrue(script.contains("frecency-ready"))
        assertTrue(html.contains("Loading apps"))
        assertTrue(css.contains(".app-grid[hidden]{display:none}"))
        assertTrue(css.contains(".group-chip"))
        assertTrue(css.contains(".filter-thumb"))
        // Fit-to-cell accounts for the search row height.
        assertTrue(script.contains("SEARCH_ROW_HEIGHT"))
        assertTrue(css.contains(".search-row"))
        assertTrue(css.contains(".letter-pad"))
        assertTrue(css.contains("touch-action:none"))
    }

    @Test
    fun showTitleDefaultsOff() {
        val widget = HtmlHomeWidget(
            id = "w1",
            title = "Widget",
            html = "<p>x</p>",
            enabled = true,
            cell = DikcizGridRectangle(0, 0, 1, 1),
        )
        assertFalse(widget.showTitle)
    }
}
