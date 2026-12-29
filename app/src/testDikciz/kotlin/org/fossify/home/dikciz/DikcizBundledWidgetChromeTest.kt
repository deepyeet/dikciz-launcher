package org.fossify.home.dikciz

import java.io.File
import org.junit.Assert.assertEquals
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
    fun frequentAppsHasFilterTileAndLinearSemanticPreFilter() {
        val html = source("frecency-apps", "index.html")
        val script = source("frecency-apps", "script.js")
        val css = source("frecency-apps", "style.css")
        // D29-5: no search bar; the Filter tile and the
        // hold-and-swipe pad.
        assertFalse(html.contains("<input"))
        assertTrue(html.contains("id=\"gesture\""))
        assertTrue(html.contains("filter-tile"))
        assertTrue(html.contains("id=\"letter-pad\""))
        assertTrue(html.contains("id=\"gesture-query\""))
        // No JS scorer (D29-5); one frecency projection
        // (fields v2: category/dock) over the whole pool.
        assertFalse(script.contains("SearchScorer"))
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
        assertTrue(html.contains(">Filter</span>"))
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
        // D29-5: no search bar; Filter is the last tile
        // and label height follows the font scale.
        assertFalse(html.contains("<input"))
        assertFalse(script.contains("SEARCH_ROW_HEIGHT"))
        assertTrue(script.contains("labelBlockHeight"))
        assertTrue(css.contains("--label-block"))
        assertTrue(css.contains(".letter-pad"))
        assertTrue(css.contains("touch-action:none"))
    }

    /** Ship the shared core; scripts/sync-widget-css.py lists the same eight. */
    private val singleFrame = listOf(
        "agenda", "clock-alarm", "frecency-apps", "device-status",
        "contacts-quick", "notifications-important", "weather", "muse-status",
    )

    /** Hand-written stacked cards: deliberately keep their own inner card. */
    private val innerCard = listOf("command-deck", "home-dashboard", "quick-apps", "quick-note")

    private fun withoutComments(css: String): String = css.replace(Regex("(?s)/\\*.*?\\*/"), "")

    /** Declaration blocks of rules whose selector ends on the card itself. */
    private fun cardRules(css: String): List<String> =
        Regex("([^{}]+)\\{([^{}]*)\\}").findAll(withoutComments(css))
            .filter { rule ->
                rule.groupValues[1].split(',').any { it.trim().matches(Regex("(\\.[\\w-]+)*\\.card(\\.[\\w-]+)*")) }
            }
            .map { it.groupValues[2] }
            .toList()

    @Test
    fun sharedCoreWidgetsLeaveTheFrameToTheLauncher() {
        for (packageId in singleFrame) {
            val rules = cardRules(source(packageId, "style.css"))
            assertTrue(packageId, rules.any { "background:transparent" in it })
            val painted = rules.flatMap { it.split(';') }.map { it.trim() }.filter {
                it.startsWith("background") || it.startsWith("border") || it.startsWith("box-shadow")
            }
            assertEquals(
                packageId,
                listOf("border:0", "border-radius:0", "background:transparent"),
                painted,
            )
        }
    }

    @Test
    fun stackedCardWidgetsKeepTheirInnerCard() {
        val packages = library().listFiles().orEmpty()
            .filter { it.isDirectory && !it.name.startsWith("_") }
            .map { it.name }
        assertEquals(innerCard.sorted(), (packages - singleFrame.toSet()).sorted())
        for (packageId in innerCard) {
            val rule = cardRules(source(packageId, "style.css")).first()
            assertTrue(packageId, "border:1px solid var(--fr-outline" in rule)
            assertTrue(packageId, "background:var(--fr-surface" in rule)
        }
    }

    /**
     * Shared widget colours come from the theme: raw colours are only
     * var() fallbacks, shadows, masks, or the neutral scrim an older
     * WebView without color-mix gets.
     */
    @Test
    fun sharedCssColoursFollowTheTheme() {
        val variable = Regex("var\\([^()]*(\\([^()]*\\))?[^()]*\\)")
        val literal = Regex("#[0-9a-fA-F]{3,8}\\b(?![\\w-])|rgba?\\(")
        val found = mutableListOf<String>()
        for (file in File(library(), "_shared").listFiles().orEmpty()) {
            var css = withoutComments(file.readText())
            while (variable.containsMatchIn(css)) css = variable.replace(css, "V")
            css.split(';', '{', '}')
                .filter { literal.containsMatchIn(it) }
                .filterNot { declaration ->
                    val property = declaration.substringBefore(':').trim()
                    "shadow" in property || "mask" in property || "drop-shadow(" in declaration
                }
                .forEach { found += "${file.name} ${it.trim()}" }
        }
        assertEquals(listOf("frecency-apps.css background:rgba(128,128,128,.35)"), found)
    }

    @Test
    fun colorMixComesAfterAnRgbaFallback() {
        var mixes = 0
        for (file in File(library(), "_shared").listFiles().orEmpty()) {
            for (rule in Regex("\\{([^{}]*)\\}").findAll(withoutComments(file.readText()))) {
                val declarations = rule.groupValues[1].split(';')
                declarations.forEachIndexed { index, declaration ->
                    if ("color-mix(" !in declaration) return@forEachIndexed
                    mixes++
                    val property = declaration.substringBefore(':')
                    val earlier = declarations.take(index)
                    assertTrue(
                        "${file.name} $property",
                        earlier.any { it.startsWith("$property:rgba(") },
                    )
                }
            }
        }
        assertEquals(1, mixes)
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
