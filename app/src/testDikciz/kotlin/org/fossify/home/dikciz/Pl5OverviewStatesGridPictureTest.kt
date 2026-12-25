package org.fossify.home.dikciz

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.fossify.home.R
import org.fossify.home.dikciz.home.GridPreviewModel
import org.fossify.home.dikciz.home.GridPreviewView
import org.fossify.home.dikciz.home.HomeStates
import org.fossify.home.dikciz.home.PageOverviewCallbacks
import org.fossify.home.dikciz.home.PageOverviewView
import org.fossify.home.dikciz.home.WidgetLoadingShapeView
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.scenes.UiKitScenes
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.uiDp
import org.json.JSONObject
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * PL-5.4 / 5.8 / 5.10 pictures (invented-safe, P-11).
 */
@RunWith(RobolectricTestRunner::class)
class Pl5OverviewStatesGridPictureTest : UiStageTest() {

    private fun sampleConfig(): HomeConfiguration {
        val limits = DikcizLimits(
            maxConfigBytes = 1_048_576,
            maxComponentCharacters = 512,
            maxHtmlWidgetDocumentBytes = 196_608,
            maxHtmlWidgetsPerPage = 8,
            maxIdentifierCharacters = 80,
            maxPages = 24,
            maxTextCharacters = 65_536,
            maxTitleCharacters = 120,
            maxWidgetsPerPage = 128,
        )
        val home = HomePage(
            id = "home",
            title = "Home",
            position = PagePosition(0, 0),
            widgets = listOf(
                SuggestionsHomeWidget(
                    id = "frequent",
                    title = "Frequent",
                    enabled = true,
                    cell = DikcizGridRectangle(0, 3, 8, 3),
                    columns = 4,
                    layoutMode = DikcizSuggestionsLayoutMode.Grid,
                ),
            ),
        )
        val desk = HomePage(
            id = "desk",
            title = "Desk",
            position = PagePosition(1, 0),
            locked = true,
            widgets = listOf(
                AppHomeWidget(
                    id = "app1",
                    title = "Notes",
                    component = "example.invalid/.Notes",
                    enabled = true,
                    cell = DikcizGridRectangle(0, 0, 2, 1),
                ),
                AppHomeWidget(
                    id = "app2",
                    title = "Clock",
                    component = "example.invalid/.Clock",
                    enabled = true,
                    cell = DikcizGridRectangle(2, 0, 2, 1),
                ),
            ),
        )
        val blank = HomePage(
            id = "blank",
            title = "Reading",
            position = PagePosition(0, 1),
            widgets = emptyList(),
        )
        return HomeConfiguration(
            version = 4,
            limits = limits,
            logging = DikcizLoggingConfiguration(
                DikcizLogLevel.Info,
                DikcizLoggingConfiguration.DEFAULT_RETENTION_DAYS,
                DikcizLoggingConfiguration.DEFAULT_MAXIMUM_TOTAL_BYTES,
            ),
            rootNamespaces = JSONObject(),
            launcherNamespaces = JSONObject(),
            homePageID = "home",
            selectedPageID = "home",
            nativeGrid = DikcizNativeGrid.BUNDLED_DEFAULT,
            pages = listOf(home, desk, blank),
        )
    }

    /** The palette is a global: leave it dark for other tests. */
    @After
    fun restoreDefault() = UiKitScenes.restorePalette()

    @Test
    fun pageOverviewPicture() = pageOverview("63-page-overview")

    @Test
    fun pageOverviewLightPicture() {
        UiKitScenes.installPalette(dark = false)
        pageOverview("63-page-overview-light")
    }

    @Test
    fun homeStatesPicture() = homeStates("64-home-states")

    @Test
    fun homeStatesLightPicture() {
        UiKitScenes.installPalette(dark = false)
        homeStates("64-home-states-light")
    }

    private fun pageOverview(golden: String) {
        val noop = object : PageOverviewCallbacks {
            override fun onGoToPage(page: HomePage) = Unit
            override fun onAddPageAt(column: Int, row: Int) = Unit
            override fun onAddCapReached(maxPages: Int) = Unit
            override fun onSwapPages(sourcePage: HomePage, targetPage: HomePage) = Unit
            override fun onMovePageToSlot(sourcePage: HomePage, column: Int, row: Int) = Unit
            override fun onMovePageDirection(page: HomePage, direction: PageMoveDirection) = Unit
            override fun onRenamePage(page: HomePage) = Unit
            override fun onSetHomePage(page: HomePage) = Unit
            override fun onToggleLock(page: HomePage) = Unit
            override fun onDeletePage(page: HomePage) = Unit
            override fun onMoreActions(page: HomePage) = Unit
        }
        val view = PageOverviewView(
            context = context,
            configuration = sampleConfig(),
            initialChosenPageId = "home",
            callbacks = noop,
        ).apply {
            setBackgroundColor(UiTheme.current.surfaceRaised)
        }
        capture(golden, view, widthDp = 412, heightDp = 620)
    }

    private fun homeStates(golden: String) {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(UiTheme.current.background)
            val pad = uiDp(UiSize.SCREEN_MARGIN_DP)
            setPadding(pad, pad, pad, pad)
        }
        val lockFrame = FrameLayout(context).apply {
            addView(
                HomeStates.emptyPageView(
                    context = context,
                    pageLocked = false,
                    canEdit = true,
                    onAddClick = {},
                    onUnlockClick = {},
                    onLongPress = { true },
                ),
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            addView(
                HomeStates.createLockedCornerBadge(context).apply {
                    visibility = View.VISIBLE
                },
            )
        }
        root.addView(lockFrame)

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                uiDp(130),
            ).apply { topMargin = uiDp(12) }
        }
        row.addView(
            HomeStates.missingAppTileView(context, "Beacon") {},
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                marginEnd = context.uiDp(8)
            },
        )
        row.addView(
            HomeStates.brokenWidgetView(context, "Forecast") {},
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f),
        )
        root.addView(row)

        root.addView(
            WidgetLoadingShapeView(context, "Agenda"),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                context.uiDp(92),
            ).apply { topMargin = context.uiDp(12) },
        )
        capture(golden, root, widthDp = 412, heightDp = 520)
    }

    @Test
    fun gridPreviewPicture() {
        val widgets = listOf(
            AppHomeWidget("w1", "Notes", "example.invalid/.Notes", enabled = true, cell = DikcizGridRectangle(0, 0, 2, 1)),
            AppHomeWidget("w2", "Clock", "example.invalid/.Clock", enabled = true, cell = DikcizGridRectangle(2, 0, 2, 1)),
            AppHomeWidget("w3", "Forecast", "example.invalid/.Forecast", enabled = true, cell = DikcizGridRectangle(4, 0, 2, 1)),
            AppHomeWidget("w4", "Files", "example.invalid/.Files", enabled = true, cell = DikcizGridRectangle(6, 0, 2, 1)),
            AppHomeWidget("w5", "Mail", "example.invalid/.Mail", enabled = true, cell = DikcizGridRectangle(0, 1, 2, 1)),
        )
        val before = sampleConfig().copy(
            pages = listOf(HomePage("home", "Home", PagePosition(0, 0), widgets)),
        )
        val smaller = DikcizNativeGrid(columns = 2, rows = 2, gapDP = 8, outerPaddingDP = 12)
        val cells = DikcizGridLayoutEngine.reflow(
            previous = before.nativeGrid,
            grid = smaller,
            items = widgets.map { DikcizGridItem(it.id, it.cell, resizeWithGrid = false) },
        ).associate { it.id to it.cell }
        val reflowed = before.copy(
            nativeGrid = smaller,
            pages = listOf(
                before.pages.single().copy(
                    widgets = widgets.mapNotNull { w -> cells[w.id]?.let { w.withCell(it) } },
                ),
            ),
        )
        val model = GridPreviewModel.compute(before, smaller, reflowed)
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(UiTheme.current.surfaceRaised)
            val pad = uiDp(UiSize.SCREEN_MARGIN_DP)
            setPadding(pad, pad, pad, pad)
        }
        column.addView(
            GridPreviewView(context).apply { bind(model) },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        val names = model.allDropped.joinToString(", ") { it.widgetTitle }
        column.addView(
            TextView(context).apply {
                text = context.getString(R.string.dikciz_settings_grid_dropping_named, names)
                applyUiType(UiTypeRole.Body, color = UiTheme.current.error)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = uiDp(8) }
            },
        )
        capture("65-grid-preview", column, widthDp = 360, heightDp = 240)
    }
}
