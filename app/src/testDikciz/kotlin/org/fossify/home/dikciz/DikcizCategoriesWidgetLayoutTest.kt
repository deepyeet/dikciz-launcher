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
    fun categoriesAreCompactBubblesNotSections() {
        val view = source("DikcizCategoriesWidgetView.kt")
        // Original native group bubble geometry.
        assertTrue(view.contains("BUBBLE_PREVIEW_DP = 50"))
        // CF1 review fix: no margins between the 18dp
        // minis — margined, the 44dp block spills
        // outside the 50dp oval. The 4dp gap token is
        // the HTML filter row's, not the bubble's.
        assertFalse(view.contains("miniGap"))
        assertTrue(view.contains("GradientDrawable.OVAL"))
        assertTrue(view.contains("renderBubbles()"))
        assertTrue(view.contains("renderExpandedOverlay()"))
        // No full member section per category on the
        // bubble page: members render only expanded.
        assertFalse(view.contains("sectionHolders"))
    }

    @Test
    fun nativeWidgetScrollDeclaredToGestureDetector() {
        val activity = source("DikcizHomeActivity.kt")
        assertTrue(activity.contains("findCategoriesWidgetView()"))
        assertTrue(activity.contains("nativeScrollable = true"))
        assertTrue(
            activity.contains(
                "scrollDeclaration != null || nativeScrollable",
            ),
        )
        val view = source("DikcizCategoriesWidgetView.kt")
        assertTrue(view.contains("fun canScrollDown()"))
    }

    @Test
    fun expandedGroupIsOverlayPopupWithOutsideDismiss() {
        val view = source("DikcizCategoriesWidgetView.kt")
        // Bubble grid renders behind; popup is an inset
        // panel over a dimmed scrim, not a full-widget
        // replacement.
        assertTrue(view.contains("renderBubbles()"))
        assertTrue(view.contains("expandedOverlay"))
        assertTrue(view.contains("Color.argb(140, 0, 0, 0)"))
        assertTrue(view.contains("setMargins(dp(28), dp(48), dp(28), dp(48))"))
        assertTrue(view.contains("setOnClickListener { collapseExpanded() }"))
        assertTrue(view.contains("fun collapseExpanded(): Boolean"))
        val activity = source("DikcizHomeActivity.kt")
        // System Back and tap outside the widget dismiss.
        assertTrue(activity.contains("it.collapseExpanded()"))
        assertTrue(
            activity.contains("dismissExpandedCategoryOnOutsideTouch"),
        )
        assertTrue(activity.contains("onExpandedChanged"))
    }

    @Test
    fun searchNeverAutofocusesOnPageSwitch() {
        val view = source("DikcizCategoriesWidgetView.kt")
        // Resting state is non-focusable: Android must not
        // hand the first focusable view focus (and raise
        // the keyboard) when the page becomes visible.
        assertTrue(view.contains("isFocusable = false"))
        assertTrue(view.contains("isFocusableInTouchMode = false"))
        // Keyboard only from an explicit tap.
        assertTrue(view.contains("setOnClickListener { armSearchFocus() }"))
        assertTrue(view.contains("showSoftInput("))
        // Leaving the page / losing focus disarms, so the
        // next visit cannot restore focus unasked.
        assertTrue(view.contains("if (!isShown) disarmSearchFocus()"))
        assertTrue(view.contains("hideSoftInputFromWindow(token, 0)"))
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

    @Test
    fun topRowHasNoLabel() {
        val view = source("DikcizCategoriesWidgetView.kt")
        // Row stays, "Top apps" header does not render.
        assertTrue(view.contains("addTileGrid(top.entries)"))
        assertFalse(view.contains("sectionHeader(top.title)"))
        assertFalse(view.contains("fun sectionHeader"))
    }

    @Test
    fun sectionSemanticEqualityForRenderShortCircuit() {
        fun entry(
            label: String = "Alpha",
            component: String = "com.alpha/com.alpha.Main",
            packageName: String = "com.alpha",
            sourceCategoryId: String? = "tools",
            ungrouped: Boolean = false,
        ) = DikcizCategoryTileEntry(
            label = label,
            component = component,
            packageName = packageName,
            icon = null,
            sourceCategoryId = sourceCategoryId,
            ungrouped = ungrouped,
        )
        fun section(
            title: String = "Tools",
            entries: List<DikcizCategoryTileEntry> = listOf(entry()),
        ) = DikcizCategorySection(
            categoryId = "tools",
            title = title,
            entries = entries,
        )
        // Fresh instances with identical fields: equal, so
        // setSections can skip the rebuild.
        assertTrue(
            dikcizCategorySectionsSemanticallyEqual(
                listOf(section()), listOf(section()),
            ),
        )
        assertTrue(
            dikcizCategorySectionsSemanticallyEqual(
                emptyList(), emptyList(),
            ),
        )
        // Every rendered field breaks equality.
        assertFalse(
            dikcizCategorySectionsSemanticallyEqual(
                listOf(section()), listOf(section(title = "Games")),
            ),
        )
        assertFalse(
            dikcizCategorySectionsSemanticallyEqual(
                listOf(section()),
                listOf(section(entries = listOf(entry(label = "Beta")))),
            ),
        )
        assertFalse(
            dikcizCategorySectionsSemanticallyEqual(
                listOf(section()),
                listOf(section(entries = listOf(
                    entry(sourceCategoryId = null, ungrouped = true),
                ))),
            ),
        )
        // Order and count matter.
        val two = section(
            entries = listOf(
                entry(),
                entry(
                    label = "Beta",
                    component = "com.beta/com.beta.Main",
                    packageName = "com.beta",
                ),
            ),
        )
        assertFalse(
            dikcizCategorySectionsSemanticallyEqual(
                listOf(two),
                listOf(section(entries = two.entries.reversed())),
            ),
        )
        assertFalse(
            dikcizCategorySectionsSemanticallyEqual(
                listOf(two), listOf(section()),
            ),
        )
        assertFalse(
            dikcizCategorySectionsSemanticallyEqual(
                listOf(section()), emptyList(),
            ),
        )
    }

    @Test
    fun bridgePermissionPermanentDenialIsExplicit() {
        val activity = source("DikcizHomeActivity.kt")
        assertTrue(activity.contains("GrantState.PermanentlyDenied"))
        assertTrue(activity.contains("openAutomationAppSettings()"))
        assertTrue(
            activity.contains(
                "BRIDGE_TERMUX_PERMISSION_REQUEST_CODE",
            ),
        )
    }
}
