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
}
