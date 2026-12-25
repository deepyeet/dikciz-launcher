package org.fossify.home.dikciz

import android.app.Activity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.fossify.home.R
import org.fossify.home.dikciz.home.GridPreviewModel
import org.fossify.home.dikciz.home.HomeStates
import org.fossify.home.dikciz.home.PageOverviewModel
import org.fossify.home.dikciz.home.WidgetLoadingShapeView
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** PL-5.4, PL-5.8, and PL-5.10 unit tests. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class Pl5OverviewStatesGridTest {

    private fun testLimits(maxPages: Int = 24) = DikcizLimits(
        maxConfigBytes = 1_048_576,
        maxComponentCharacters = 512,
        maxHtmlWidgetDocumentBytes = 196_608,
        maxHtmlWidgetsPerPage = 8,
        maxIdentifierCharacters = 80,
        maxPages = maxPages,
        maxTextCharacters = 65_536,
        maxTitleCharacters = 120,
        maxWidgetsPerPage = 128,
    )

    private fun testConfig(
        pages: List<HomePage>,
        homePageId: String = pages.first().id,
        selectedPageId: String = pages.first().id,
        grid: DikcizNativeGrid = DikcizNativeGrid.BUNDLED_DEFAULT,
        maxPages: Int = 24,
    ) = HomeConfiguration(
        version = 4,
        limits = testLimits(maxPages),
        logging = DikcizLoggingConfiguration(
            DikcizLogLevel.Info,
            DikcizLoggingConfiguration.DEFAULT_RETENTION_DAYS,
            DikcizLoggingConfiguration.DEFAULT_MAXIMUM_TOTAL_BYTES,
        ),
        rootNamespaces = JSONObject(),
        launcherNamespaces = JSONObject(),
        homePageID = homePageId,
        selectedPageID = selectedPageId,
        nativeGrid = grid,
        pages = pages,
    )

    private fun page(
        id: String,
        col: Int,
        row: Int,
        title: String = id,
        locked: Boolean = false,
        widgets: List<HomeWidget> = emptyList(),
    ) = HomePage(
        id = id,
        title = title,
        position = PagePosition(col, row),
        widgets = widgets,
        locked = locked,
    )

    private fun appWidget(id: String, title: String, col: Int, row: Int) = AppHomeWidget(
        id = id,
        title = title,
        component = "example.invalid/$id",
        enabled = true,
        cell = DikcizGridRectangle(col, row, 2, 1),
    )

    // --- 5.4 PageOverviewModel ---

    @Test
    fun overviewPlacesFreeEdgePlusAtEveryAdjacentEdge() {
        val config = testConfig(listOf(page("home", 0, 0, "Home")))
        val layout = PageOverviewModel.layout(config)
        assertFalse(layout.atPageCap)
        val coords = layout.edgeSlots.map { it.column to it.row }.toSet()
        assertEquals(setOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1), coords)
        assertTrue(layout.edgeSlots.all { it.enabled })
    }

    @Test
    fun createPageAtNegativeEdgeShiftsExistingPagesNonNegative() {
        val config = testConfig(
            listOf(
                page("home", 0, 0, "Home"),
                page("work", 1, 0, "Work"),
            ),
        )
        val next = PageOverviewModel.createPageAt(config, -1, 0, "left", "New page")
        assertNotNull(next)
        val positions = next!!.pages.associate { it.id to it.position }
        assertEquals(PagePosition(0, 0), positions["left"])
        assertEquals(PagePosition(1, 0), positions["home"])
        assertEquals(PagePosition(2, 0), positions["work"])
        assertEquals("left", next.selectedPageID)
    }

    @Test
    fun twentyFourPageCapDisablesPlusSlotsAndRefusesCreate() {
        val pages = List(24) { i -> page("p$i", i % 6, i / 6, "Page ${i + 1}") }
        val config = testConfig(pages, maxPages = 24)
        val layout = PageOverviewModel.layout(config)
        assertTrue(layout.atPageCap)
        assertTrue(layout.edgeSlots.isNotEmpty())
        assertTrue(layout.edgeSlots.none { it.enabled })
        assertNull(PageOverviewModel.createPageAt(config, 6, 0, "p24", "Extra"))
    }

    @Test
    fun deleteHomePageMovesHomeToNearestSurvivingPage() {
        val far = page("far", 0, 0, "Far")
        val home = page(
            "home",
            2,
            0,
            "Home",
            widgets = listOf(appWidget("w1", "Notes", 0, 0)),
        )
        val near = page("near", 3, 0, "Near")
        val config = testConfig(
            pages = listOf(far, home, near),
            homePageId = "home",
            selectedPageId = "home",
        )
        val after = PageOverviewModel.deletePage(config, home)
        assertNotNull(after)
        assertEquals("near", after!!.homePageID)
        assertEquals("near", after.selectedPageID)
        assertEquals(2, after.pages.size)
        // Deleting locked page or last page is refused.
        assertNull(PageOverviewModel.deletePage(config, home.copy(locked = true)))
        assertNull(PageOverviewModel.deletePage(testConfig(listOf(far)), far))
    }

    @Test
    fun swapAndMoveToEdgeReorderPagesAndRefuseLocked() {
        val a = page("a", 0, 0, "A")
        val b = page("b", 1, 0, "B")
        val locked = page("c", 2, 0, "C", locked = true)
        val config = testConfig(listOf(a, b, locked))

        val swapped = PageOverviewModel.swapPages(config, "a", "b")!!
        assertEquals(PagePosition(1, 0), swapped.pages.first { it.id == "a" }.position)
        assertEquals(PagePosition(0, 0), swapped.pages.first { it.id == "b" }.position)
        assertNull(PageOverviewModel.swapPages(config, "c", "a"))

        val moved = PageOverviewModel.movePageToSlot(config, "a", 1, 1)!!
        assertEquals(PagePosition(0, 1), moved.pages.first { it.id == "a" }.position)
        assertNull(PageOverviewModel.movePageToSlot(config, "c", 1, 1))
    }

    @Test
    fun tappingDotsOpensOverviewWhenWired() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        var opened = 0
        val view = DikcizPageIndicatorView(activity).apply {
            setPages(listOf("Home", "Work", "Media"))
            setSelectedPageIndex(0)
            onOverviewRequested = { opened += 1 }
        }
        activity.setContentView(view)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(824, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(96, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 824, 96)
        val down = MotionEvent.obtain(1_000, 1_000, MotionEvent.ACTION_DOWN, 412f, 48f, 0)
        val up = MotionEvent.obtain(1_000, 1_040, MotionEvent.ACTION_UP, 412f, 48f, 0)
        view.onTouchEvent(down)
        view.onTouchEvent(up)
        down.recycle()
        up.recycle()
        assertEquals(1, opened)
    }

    // --- 5.8 Empty / locked / broken / loading states ---

    @Test
    fun homeStatesExposeActionsAndDescriptions() {
        val context = RuntimeEnvironment.getApplication()
        var added = 0
        val empty = HomeStates.emptyPageView(
            context = context,
            pageLocked = false,
            canEdit = true,
            onAddClick = { added += 1 },
            onUnlockClick = {},
            onLongPress = { true },
        )
        val addButton = findTextView(empty, context.getString(R.string.dikciz_empty_page_add_action))
        assertNotNull(addButton)
        addButton!!.performClick()
        assertEquals(1, added)

        var removed = 0
        val missing = HomeStates.missingAppTileView(context, "Old Chat") { removed += 1 }
        assertNotNull(findTextView(missing, context.getString(R.string.dikciz_missing_app_status)))
        assertNotNull(findTextView(missing, context.getString(R.string.dikciz_dialog_remove)))
        missing.performClick()
        assertEquals(1, removed)

        var retried = 0
        val broken = HomeStates.brokenWidgetView(context, "Weather") { retried += 1 }
        val retryBtn = findTextView(broken, context.getString(R.string.dikciz_widget_try_again))
        assertNotNull(retryBtn)
        retryBtn!!.performClick()
        assertEquals(1, retried)

        val loading = WidgetLoadingShapeView(context, "Calendar")
        assertTrue(loading.contentDescription.toString().contains("Calendar"))
        assertNull(loading.animation)

        val lockBadge = HomeStates.createLockedCornerBadge(context)
        assertEquals(View.GONE, lockBadge.visibility)
    }

    // --- 5.10 One start Home + bottom fill + grid preview ---

    @Test
    fun starterFillsFromBottomAndMatchesResetDefinition() {
        val base = testConfig(listOf(page("home", 0, 0, "Home")))
        val starter = DikcizStarter.applyFreshStarter(base)
        val frequent = starter.pages.single().widgets.single() as SuggestionsHomeWidget
        assertEquals(base.nativeGrid.rows - frequent.cell.rowSpan, frequent.cell.row)
        assertEquals(3, frequent.cell.row)
    }

    @Test
    fun gridPreviewNamesItemsDroppingOut() {
        val widgets = listOf(
            appWidget("w1", "Notes", 0, 0),
            appWidget("w2", "Clock", 2, 0),
            appWidget("w3", "Weather", 4, 0),
            appWidget("w4", "Files", 6, 0),
            appWidget("w5", "Mail", 0, 1),
        )
        val before = testConfig(
            pages = listOf(page("home", 0, 0, "Home", widgets = widgets)),
            grid = DikcizNativeGrid(columns = 8, rows = 6, gapDP = 8, outerPaddingDP = 12),
        )
        val tiny = DikcizNativeGrid(columns = 2, rows = 1, gapDP = 8, outerPaddingDP = 12)
        val cells = DikcizGridLayoutEngine.reflow(
            previous = before.nativeGrid,
            grid = tiny,
            items = widgets.map { DikcizGridItem(it.id, it.cell, resizeWithGrid = false) },
        ).associate { it.id to it.cell }
        val reflowed = before.copy(
            nativeGrid = tiny,
            pages = listOf(
                before.pages.single().copy(
                    widgets = widgets.mapNotNull { w -> cells[w.id]?.let { w.withCell(it) } },
                ),
            ),
        )
        val preview = GridPreviewModel.compute(before, tiny, reflowed)
        assertTrue(preview.allDropped.isNotEmpty())
        val droppedNames = preview.allDropped.map { it.widgetTitle }
        assertTrue(droppedNames.contains("Mail"))
        assertEquals(widgets.size - preview.keptOnPage.size, preview.droppedOnPage.size)
    }

    private fun findTextView(root: View, text: String): TextView? {
        if (root is TextView && root.text.toString() == text) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findTextView(root.getChildAt(i), text)?.let { return it }
            }
        }
        return null
    }
}
