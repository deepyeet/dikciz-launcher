package org.fossify.home.dikciz

import android.graphics.Color
import android.graphics.Insets
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.time.Duration
import org.fossify.home.dikciz.folders.FolderPanelView
import org.fossify.home.dikciz.ui.UiFixtures
import org.fossify.home.dikciz.ui.UiLabel
import org.fossify.home.dikciz.ui.UiMode
import org.fossify.home.dikciz.ui.UiPalette
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.overlay.UiDialog
import org.fossify.home.dikciz.ui.overlay.UiDialogAction
import org.fossify.home.dikciz.ui.overlay.UiOverlayHost
import org.fossify.home.dikciz.ui.overlay.UiSheet
import org.fossify.home.dikciz.ui.scenes.UiHomeScene
import org.fossify.home.dikciz.ui.scenes.UiHomeScenes
import org.fossify.home.dikciz.ui.scenes.UiHomeWallpaper
import org.fossify.home.dikciz.ui.uiDp
import org.fossify.home.dikciz.widgets.WidgetPickerCallbacks
import org.fossify.home.dikciz.widgets.WidgetPickerView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment

/**
 * PL-10.5 light + dark goldens for changed small/landscape/wide surfaces (invented apps only, P-11):
 * - 174/175: Home landscape 640x320dp with starter Frequent/Suggested widget + taskbar (S3 fix)
 * - 176/177: FolderPanel in 640x320dp landscape (fits cleanly without bottom overflow)
 * - 178/179: WidgetPicker at 800x600dp wide with status/cutout insets (640dp centered column cap)
 * - 180/181: Free-space Home menu in 640x320dp landscape (all 4 rows visible)
 * - 182/183: Narrow 320x640dp overlay dialog + sheet geometry
 * - 206-211: NS-1 Frequent cutoff — real Home, top search bar,
 *   12-entry Frequent at fontScale 1.0/1.3/2.0 (412x915,
 *   360x640, 640x320) with visible-count floors, zero clipped
 *   labels, and no search/page/dock overlap asserted per picture
 */
@RunWith(RobolectricTestRunner::class)
class Pl10SmallWidePictureTest : UiStageTest() {

    @Before
    fun fresh() {
        ShadowEnvironment.addExternalDir("shared")
        DikcizAppState.forgetAll()
    }

    @After
    fun restore() {
        DikcizAppState.forgetAll()
        UiHomeScenes.reset()
        applyFontScale(1.0f)
        UiTheme.install(UiPalette.default(dark = true), UiMode.Dark, reduceMotion = false, hapticsEnabled = true)
    }

    private fun idle() = Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))

    private fun theme(dark: Boolean) {
        UiTheme.install(
            UiPalette.default(dark),
            if (dark) UiMode.Dark else UiMode.Light,
            reduceMotion = false,
            hapticsEnabled = true,
        )
    }

    // --- 174/175: Home landscape 640x320dp (S3 Suggested-row fix) ------

    @Test
    @Config(qualifiers = "w640dp-h320dp-xhdpi")
    fun homeLandscape320dpDark() = homeLandscape("174-home-landscape-320dp-dark", UiMode.Dark, UiHomeWallpaper.Dark)

    @Test
    @Config(qualifiers = "w640dp-h320dp-xhdpi")
    fun homeLandscape320dpLight() = homeLandscape("175-home-landscape-320dp-light", UiMode.Light, UiHomeWallpaper.Pale)

    private fun homeLandscape(name: String, mode: UiMode, wallpaper: UiHomeWallpaper) {
        val frequent = SuggestionsHomeWidget(
            id = DikcizStarter.FREQUENT_WIDGET_ID,
            title = "Frequent",
            enabled = true,
            cell = DikcizGridRectangle(column = 0, row = 3, columnSpan = 8, rowSpan = 3),
            showWhyLabels = true,
            columns = 4,
            layoutMode = DikcizSuggestionsLayoutMode.Grid,
        )
        var homeRoot: View? = null
        UiHomeScenes.build(
            context,
            UiHomeScene(
                mode = mode,
                wallpaper = wallpaper,
                widgets = listOf(frequent),
                configure = { it.copy(chrome = it.chrome.copy(topSearchBar = true)) },
                after = { activity ->
                    activity.renderConfiguration()
                    idle()
                    val density = activity.resources.displayMetrics.density
                    val wPx = (640 * density).toInt()
                    val hPx = (320 * density).toInt()
                    val decor = activity.findViewById<View>(org.fossify.home.R.id.dikciz_home_root)
                    val entries = (0 until 4).map { idx ->
                        DikcizSuggestionStripView.Entry(
                            key = "example.invented.app$idx",
                            label = UiFixtures.labels[idx],
                            why = "Often used",
                            icon = UiFixtures.icon(idx),
                            semanticID = "launcher:suggestion:frequent:$idx",
                            onSelected = {},
                            onLongPressed = {},
                        )
                    }
                    activity.suggestionsWidgetViews[DikcizStarter.FREQUENT_WIDGET_ID]?.setEntries(
                        entries,
                        columns = 4,
                        emptyText = "",
                    )
                    decor.measure(
                        View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(hPx, View.MeasureSpec.EXACTLY),
                    )
                    decor.layout(0, 0, wPx, hPx)
                    idle()
                    // Re-measure after onSizeChanged posted cellFit rebind.
                    decor.measure(
                        View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(hPx, View.MeasureSpec.EXACTLY),
                    )
                    decor.layout(0, 0, wPx, hPx)
                    idle()
                    homeRoot = decor
                },
            ),
        )
        val view = checkNotNull(homeRoot)
        (view.parent as? ViewGroup)?.removeView(view)
        view.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        capture(name, view, widthDp = 640, heightDp = 320)
    }

    // --- 176/177: FolderPanel landscape 640x320dp ----------------------

    @Test
    fun folderLandscape320dpDark() = folderLandscape("176-folder-landscape-320dp-dark", dark = true)

    @Test
    fun folderLandscape320dpLight() = folderLandscape("177-folder-landscape-320dp-light", dark = false)

    private fun folderLandscape(name: String, dark: Boolean) {
        theme(dark)
        val frame = FrameLayout(context).apply {
            setBackgroundColor(if (dark) Color.parseColor("#162230") else Color.parseColor("#DCE6F2"))
        }
        val host = UiOverlayHost(context)
        frame.addView(host, FrameLayout.LayoutParams(-1, -1))
        val panel = FolderPanelView(
            context = context,
            title = "Travel",
            initialByUse = false,
            canEdit = true,
            onRename = {},
            onToggleOrder = {},
            onClose = {},
        )
        val entries = (0 until 12).map { idx ->
            val app = UiFixtures.app(idx % UiFixtures.labels.size)
            FolderPanelView.MemberEntry(app, "${app.component.flattenToShortString()}#$idx", UiFixtures.icon(idx), true)
        }
        panel.bindMembers(entries, onTap = {})
        host.showDialog(panel, "Travel")
        capture(name, frame, widthDp = 640, heightDp = 320)
    }

    // --- 178/179: WidgetPicker 800x600dp wide (640dp cap + insets) -----

    @Test
    fun widgetPickerWide800dpDark() = widgetPickerWide("178-widget-picker-wide-800dp-dark", dark = true)

    @Test
    fun widgetPickerWide800dpLight() = widgetPickerWide("179-widget-picker-wide-800dp-light", dark = false)

    private fun widgetPickerWide(name: String, dark: Boolean) {
        theme(dark)
        val picker = WidgetPickerView(
            context = context,
            categories = emptyList(),
            grid = DikcizNativeGrid.BUNDLED_DEFAULT,
            isPageFull = false,
            callbacks = WidgetPickerCallbacks(
                onClose = {},
                onSelectEntry = {},
                onBeginDragEntry = { _, _, _, _ -> false },
            ),
        )
        val insets = WindowInsetsCompat.Builder()
            .setInsets(
                WindowInsetsCompat.Type.systemBars(),
                androidx.core.graphics.Insets.toCompatInsets(Insets.of(0, context.uiDp(28), 0, context.uiDp(20))),
            )
            .setInsets(
                WindowInsetsCompat.Type.displayCutout(),
                androidx.core.graphics.Insets.toCompatInsets(Insets.of(context.uiDp(24), 0, 0, 0)),
            )
            .build()
        ViewCompat.dispatchApplyWindowInsets(picker, insets)
        capture(name, picker, widthDp = 800, heightDp = 600)
    }

    // --- 180/181: Home free-space menu in 640x320dp landscape ----------

    @Test
    fun homeMenuLandscape320dpDark() = homeMenuLandscape("180-home-menu-landscape-320dp-dark", dark = true)

    @Test
    fun homeMenuLandscape320dpLight() = homeMenuLandscape("181-home-menu-landscape-320dp-light", dark = false)

    private fun homeMenuLandscape(name: String, dark: Boolean) {
        theme(dark)
        val frame = FrameLayout(context).apply {
            setBackgroundColor(if (dark) Color.parseColor("#162230") else Color.parseColor("#DCE6F2"))
        }
        val host = UiOverlayHost(context)
        frame.addView(host, FrameLayout.LayoutParams(-1, -1))
        val wPx = context.uiDp(640)
        val hPx = context.uiDp(320)
        frame.measure(
            View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(hPx, View.MeasureSpec.EXACTLY),
        )
        frame.layout(0, 0, wPx, hPx)
        host.applyWindowInsets(
            WindowInsetsCompat.Builder()
                .setInsets(
                    WindowInsetsCompat.Type.systemBars(),
                    androidx.core.graphics.Insets.toCompatInsets(Insets.of(0, context.uiDp(24), 0, context.uiDp(16))),
                )
                .build(),
        )
        val model = HoldMenuBuilder.build(
            kind = HoldMenuKind.FreeSpace,
            title = "Home",
            pageLocked = false,
            safeMode = false,
        )
        val menu = HoldMenuView(context, model, register = { _, _ -> }, onAction = {})
        host.showMenu(menu, model.title, anchor = Rect(0, 0, wPx, hPx))
        idle()
        capture(name, frame, widthDp = 640, heightDp = 320)
    }

    // --- 182/183: Narrow 320x640dp overlays ----------------------------

    @Test
    fun overlays320dpDark() = overlays320dp("182-overlays-320dp-dark", dark = true)

    @Test
    fun overlays320dpLight() = overlays320dp("183-overlays-320dp-light", dark = false)

    private fun overlays320dp(name: String, dark: Boolean) {
        theme(dark)
        val frame = FrameLayout(context).apply {
            setBackgroundColor(if (dark) Color.parseColor("#162230") else Color.parseColor("#DCE6F2"))
        }
        val host = UiOverlayHost(context)
        frame.addView(host, FrameLayout.LayoutParams(-1, -1))
        UiSheet.show(
            host,
            "Choose a page",
            TextView(context).apply {
                text = "Sheet stays capped and clear on a 320dp screen."
                setPadding(context.uiDp(16), context.uiDp(8), context.uiDp(16), context.uiDp(16))
                setTextColor(UiTheme.current.onSurface)
            },
        )
        UiDialog.show(
            host,
            "Remove widget?",
            message = "You can add it again from the widget picker.",
            actions = listOf(
                UiDialogAction("Close"),
                UiDialogAction("Remove", org.fossify.home.dikciz.ui.UiButtonKind.Delete),
            ),
        )
        capture(name, frame, widthDp = 320, heightDp = 640)
    }

    // --- 206-211: NS-1 Frequent cutoff, real Home ----------------------

    @Test
    fun frequent12TopSearchFont10() = frequent12(
        "206-home-topsearch-frequent12-f10",
        widthDp = 412, heightDp = 915, fontScale = 1.0f,
        mode = UiMode.Dark, exactVisible = 12,
    )

    @Test
    fun frequent12TopSearchFont13() = frequent12(
        "207-home-topsearch-frequent12-f13",
        widthDp = 412, heightDp = 915, fontScale = 1.3f,
        mode = UiMode.Dark, exactVisible = null, minVisible = 8,
    )

    @Test
    fun frequent12TopSearchFont20() = frequent12(
        "208-home-topsearch-frequent12-f20",
        widthDp = 412, heightDp = 915, fontScale = 2.0f,
        mode = UiMode.Dark, exactVisible = null, minVisible = 4,
    )

    @Test
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun frequent12ShortFont10() = frequent12(
        "209-home-topsearch-frequent12-short-f10",
        widthDp = 360, heightDp = 640, fontScale = 1.0f,
        mode = UiMode.Light, exactVisible = null, minVisible = 8,
    )

    @Test
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun frequent12ShortFont20() = frequent12(
        "210-home-topsearch-frequent12-short-f20",
        widthDp = 360, heightDp = 640, fontScale = 2.0f,
        mode = UiMode.Dark, exactVisible = null, minVisible = 4,
    )

    @Test
    @Config(qualifiers = "w640dp-h320dp-xhdpi")
    fun frequent12LandscapeFont10() = frequent12(
        "211-home-topsearch-frequent12-landscape-f10",
        widthDp = 640, heightDp = 320, fontScale = 1.0f,
        // Icon-only regime: exactly one row of 4 columns.
        mode = UiMode.Light, exactVisible = 4, minVisible = 4,
    )

    /**
     * NS-1 review: deleting a suggestions widget prunes
     * its measured Frequent capacity with its view (and a
     * capacity whose view is already gone), so no stale
     * fitted count survives into a later spec.
     */
    @Test
    fun deletingFrequentWidgetPrunesMeasuredCapacity() {
        theme(dark = true)
        var homeActivity: DikcizHomeActivity? = null
        UiHomeScenes.build(
            context,
            UiHomeScene(
                mode = UiMode.Dark,
                wallpaper = UiHomeWallpaper.Night,
                widgets = listOf(
                    UiHomeScenes.frequent(row = 3, rowSpan = 3),
                ),
                after = { activity -> homeActivity = activity },
            ),
        )
        val activity = checkNotNull(homeActivity)
        val widgetId = DikcizStarter.FREQUENT_WIDGET_ID
        assertTrue(
            activity.suggestionsWidgetViews.containsKey(widgetId),
        )
        activity.measuredFrequentCapacity[widgetId] = 4
        activity.measuredFrequentCapacity["already-gone"] = 8

        // Delete the widget from the configuration, then
        // prune as the page host does after a render.
        val configuration = checkNotNull(activity.homeConfiguration)
        activity.homeConfiguration = configuration.copy(
            pages = configuration.pages.map { page ->
                page.copy(
                    widgets = page.widgets.filterNot {
                        it.id == widgetId
                    },
                )
            },
        )
        activity.pruneSuggestionsWidgetViews()

        assertFalse(
            activity.suggestionsWidgetViews.containsKey(widgetId),
        )
        assertFalse(
            activity.measuredFrequentCapacity.containsKey(widgetId),
        )
        assertFalse(
            activity.measuredFrequentCapacity
                .containsKey("already-gone"),
        )
    }

    private fun frequent12(
        name: String,
        widthDp: Int,
        heightDp: Int,
        fontScale: Float,
        mode: UiMode,
        exactVisible: Int?,
        minVisible: Int = 0,
    ) {
        applyFontScale(fontScale)
        var homeActivity: DikcizHomeActivity? = null
        val root = UiHomeScenes.build(
            context,
            UiHomeScene(
                mode = mode,
                wallpaper = if (mode == UiMode.Light) {
                    UiHomeWallpaper.Pale
                } else {
                    UiHomeWallpaper.Night
                },
                widgets = listOf(UiHomeScenes.frequent(row = 3, rowSpan = 3)),
                configure = {
                    it.copy(chrome = it.chrome.copy(topSearchBar = true))
                },
                after = { activity ->
                    homeActivity = activity
                    val entries = (0 until 12).map { index ->
                        DikcizSuggestionStripView.Entry(
                            key = "example.invented.app$index",
                            label = UiFixtures.labels[index],
                            why = "Often used",
                            icon = UiFixtures.icon(index),
                            semanticID = "launcher:suggestion:frequent:$index",
                            onSelected = {},
                            onLongPressed = {},
                        )
                    }
                    activity.suggestionsWidgetViews[
                        DikcizStarter.FREQUENT_WIDGET_ID
                    ]?.setEntries(entries, columns = 4, emptyText = "")
                    val decor = activity.findViewById<View>(
                        org.fossify.home.R.id.dikciz_home_root,
                    )
                    val density = activity.resources.displayMetrics.density
                    val widthPx = (widthDp * density).toInt()
                    val heightPx = (heightDp * density).toInt()
                    // Settle the onSizeChanged fit rebind at the
                    // exact viewport before asserting/capturing.
                    repeat(2) {
                        decor.measure(
                            View.MeasureSpec.makeMeasureSpec(
                                widthPx, View.MeasureSpec.EXACTLY,
                            ),
                            View.MeasureSpec.makeMeasureSpec(
                                heightPx, View.MeasureSpec.EXACTLY,
                            ),
                        )
                        decor.layout(0, 0, widthPx, heightPx)
                        idle()
                    }
                },
            ),
        )
        val activity = checkNotNull(homeActivity)
        val frequent = checkNotNull(
            activity.suggestionsWidgetViews[DikcizStarter.FREQUENT_WIDGET_ID],
        )
        val visible = frequent.buttons.size
        if (exactVisible != null) {
            assertEquals("$name visible", exactVisible, visible)
        }
        assertTrue("$name visible $visible < $minVisible", visible >= minVisible)
        // NS-1 review: the measured fitted capacity never
        // undercuts the cells shown, and when the height
        // truncates the 12 bound entries it equals them
        // exactly — in the landscape icon-only regime that
        // is one row of 4, never 0. (A taller widget can
        // report more than 12; the span cap in the spec
        // builder is what bounds the commit.)
        val capacity = checkNotNull(frequent.measuredFittedCapacity)
        assertTrue(
            "$name capacity $capacity < visible $visible",
            capacity >= visible,
        )
        if (visible < 12) {
            assertEquals("$name measured capacity", visible, capacity)
        }
        assertFrequentNoClipping(name, frequent)
        assertChromeNoOverlap(name, activity)
        (root.parent as? ViewGroup)?.removeView(root)
        root.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        capture(name, root, widthDp = widthDp, heightDp = heightDp, fontScale = fontScale)
    }

    private fun screenRect(view: View): Rect {
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        return Rect(
            location[0], location[1],
            location[0] + view.width, location[1] + view.height,
        )
    }

    private fun assertFrequentNoClipping(
        name: String,
        frequent: DikcizSuggestionsWidgetView,
    ) {
        val frame = screenRect(frequent)
        frequent.buttons.forEach { cell ->
            val cellRect = screenRect(cell)
            assertTrue(
                "$name cell $cellRect outside widget $frame",
                cellRect.top >= frame.top + frequent.paddingTop &&
                    cellRect.bottom <= frame.bottom - frequent.paddingBottom,
            )
            if (cell is ViewGroup) {
                (0 until cell.childCount).forEach { index ->
                    val child = cell.getChildAt(index)
                    if (child is TextView) {
                        assertTrue(
                            "$name text clipped in cell",
                            child.bottom <= cell.height - cell.paddingBottom,
                        )
                    }
                    if (child is UiLabel) {
                        assertTrue(
                            "$name label box below reserve",
                            child.height >= child.reserveHeightPx(),
                        )
                    }
                }
            }
        }
    }

    private fun assertChromeNoOverlap(
        name: String,
        activity: DikcizHomeActivity,
    ) {
        val rects = listOf(
            org.fossify.home.R.id.dikciz_top_search_bar,
            org.fossify.home.R.id.dikciz_page_area_row,
            org.fossify.home.R.id.dikciz_dock,
        ).mapNotNull { id ->
            activity.findViewById<View>(id)
                ?.takeIf { it.visibility == View.VISIBLE && it.height > 0 }
                ?.let { id to screenRect(it) }
        }
        for (i in rects.indices) {
            for (j in i + 1 until rects.size) {
                assertTrue(
                    "$name chrome overlap ${rects[i]} ${rects[j]}",
                    !Rect.intersects(rects[i].second, rects[j].second),
                )
            }
        }
    }
}
