package org.fossify.home.dikciz.ui.scenes

import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import java.io.File
import java.time.Duration
import java.util.concurrent.TimeUnit
import org.fossify.home.R
import org.fossify.home.dikciz.AppGroupHomeWidget
import org.fossify.home.dikciz.AppHomeWidget
import org.fossify.home.dikciz.AppTargetKey
import org.fossify.home.dikciz.DikcizAppIconCache
import org.fossify.home.dikciz.DikcizAppearanceConfiguration
import org.fossify.home.dikciz.DikcizChromeAction
import org.fossify.home.dikciz.DikcizChromeShortcut
import org.fossify.home.dikciz.DikcizDockReason
import org.fossify.home.dikciz.DikcizDockToggle
import org.fossify.home.dikciz.DikcizDockView
import org.fossify.home.dikciz.DikcizGridRectangle
import org.fossify.home.dikciz.DikcizHomeActivity
import org.fossify.home.dikciz.DikcizLauncherBackground
import org.fossify.home.dikciz.DikcizSuggestionStripView
import org.fossify.home.dikciz.HomeConfiguration
import org.fossify.home.dikciz.HomePage
import org.fossify.home.dikciz.HomeWidget
import org.fossify.home.dikciz.PagePosition
import org.fossify.home.dikciz.ProviderHomeWidget
import org.fossify.home.dikciz.SuggestionsHomeWidget
import org.fossify.home.dikciz.WhyReason
import org.fossify.home.dikciz.dikcizSuggestionWidgetColumns
import org.fossify.home.dikciz.IconSource
import org.fossify.home.dikciz.showHomeTileAppMenu
import org.fossify.home.dikciz.ui.UiFixtures
import org.fossify.home.dikciz.ui.UiMode
import org.fossify.home.dikciz.ui.UiStageTest
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows

/** What sits behind Home in a picture (invented gradients). */
internal enum class UiHomeWallpaper(val top: Int, val bottom: Int) {
    /** The catalogue's usual backdrop. */
    Night(0xFF1D2B3A.toInt(), 0xFF0E151D.toInt()),

    /** The two sample wallpapers of the E6 check. */
    Pale(0xFFC8D0DC.toInt(), 0xFFC8D0DC.toInt()),
    Dark(0xFF1C2A3A.toInt(), 0xFF1C2A3A.toInt()),
}

internal data class UiHomeScene(
    val widgets: List<HomeWidget>? = null,
    val mode: UiMode? = null,
    val wallpaper: UiHomeWallpaper = UiHomeWallpaper.Night,
    val locked: Boolean = false,
    /** Null leaves the taskbar as the host built it. */
    val dockCount: Int? = 7,
    /** Android's usage access: without it the taskbar asks for it. */
    val usageAccess: Boolean = true,
    val configure: (HomeConfiguration) -> HomeConfiguration = { it },
    val after: (DikcizHomeActivity) -> Unit = {},
)

/**
 * Real Home pictures (E6 A10): the production activity renders
 * the fresh-install configuration with invented apps, so the
 * page grid, tiles, folder, shortcut row, search bar, taskbar
 * and states are the product's own views. Only what a test
 * phone does not have is filled in: the installed apps, their
 * icons, the wallpaper, and the usage-based rows.
 */
internal object UiHomeScenes {

    fun component(index: Int): String =
        "example.invented.app$index/example.invented.app$index.Main"

    fun appTile(
        index: Int,
        column: Int,
        row: Int,
        span: Int = 2,
    ): AppHomeWidget = AppHomeWidget(
        id = "tile$index",
        title = UiFixtures.labels[index],
        component = component(index),
        enabled = true,
        cell = DikcizGridRectangle(column, row, span, 1),
    )

    /** [count] app tiles four across, from [firstRow] down. */
    fun tiles(count: Int, firstRow: Int = 0): List<HomeWidget> =
        (0 until count).map { appTile(it, (it % 4) * 2, firstRow + it / 4) }

    fun folder(column: Int, row: Int): AppGroupHomeWidget = AppGroupHomeWidget(
        id = "travel",
        title = "Travel",
        components = (8 until 12).map(::component),
        enabled = true,
        cell = DikcizGridRectangle(column, row, 2, 1),
    )

    fun frequent(row: Int, rowSpan: Int): SuggestionsHomeWidget =
        SuggestionsHomeWidget(
            id = "frequent",
            title = "Frequent",
            enabled = true,
            cell = DikcizGridRectangle(0, row, 8, rowSpan),
            showWhyLabels = true,
            columns = 4,
            layoutMode = org.fossify.home.dikciz.DikcizSuggestionsLayoutMode.Grid,
        )

    // --- the named pictures --------------------------------------

    /** The fresh-install Home: search bar, Frequent, taskbar. */
    fun fresh(mode: UiMode? = null): UiHomeScene =
        UiHomeScene(mode = mode, wallpaper = wallpaperFor(mode))

    fun packed(): UiHomeScene = UiHomeScene(widgets = tiles(PACKED_TILES))

    fun empty(): UiHomeScene = UiHomeScene(
        widgets = emptyList(),
        dockCount = null,
        usageAccess = false,
    )

    fun lockedHold(): UiHomeScene = UiHomeScene(
        widgets = tiles(TWO_ROWS),
        locked = true,
        after = ::holdLockedPage,
    )

    /** An uninstalled app and a widget whose provider is gone. */
    fun broken(): UiHomeScene = UiHomeScene(
        widgets = tiles(ONE_ROW) + AppHomeWidget(
            id = "gone",
            title = "Beacon Chat",
            component = "example.gone/example.gone.Main",
            enabled = true,
            cell = DikcizGridRectangle(0, 1, 2, 1),
        ) + ProviderHomeWidget(
            id = "forecast",
            title = "Forecast",
            provider = "example.gone/example.gone.Widget",
            appWidgetID = GONE_WIDGET_ID,
            enabled = true,
            cell = DikcizGridRectangle(2, 1, 4, 2),
        ),
    )

    /** Plain actions, toggles and an app, names shown (A5). */
    fun shortcutRow(): UiHomeScene = UiHomeScene(
        widgets = tiles(TWO_ROWS),
        configure = { configuration ->
            configuration.copy(
                chrome = configuration.chrome.copy(
                    dockShowLabels = true,
                    chromeShortcuts = listOf(
                        DikcizChromeShortcut.action(DikcizChromeAction.AppDrawer),
                        DikcizChromeShortcut.action(DikcizChromeAction.Assistant),
                        DikcizChromeShortcut.toggle(DikcizDockToggle.SafeMode),
                        DikcizChromeShortcut.toggle(DikcizDockToggle.NotificationGate),
                        DikcizChromeShortcut.app(component(20)),
                    ),
                ),
            )
        },
    )

    /** The hold menu over Home. */
    fun tileMenu(mode: UiMode): UiHomeScene = UiHomeScene(
        mode = mode,
        wallpaper = wallpaperFor(mode),
        widgets = tiles(TWO_ROWS),
        after = { activity -> openTileMenu(activity, appTile(0, 0, 0)) },
    )

    /** App tiles, a folder and Frequent on a sample wallpaper. */
    fun onWallpaper(mode: UiMode, wallpaper: UiHomeWallpaper): UiHomeScene =
        UiHomeScene(
            mode = mode,
            wallpaper = wallpaper,
            widgets = tiles(ONE_ROW) + folder(0, 1) + frequent(row = 3, rowSpan = 3),
        )

    fun frequentOneRow(): UiHomeScene = UiHomeScene(
        widgets = tiles(ONE_ROW) + frequent(row = 5, rowSpan = 1),
    )

    private fun wallpaperFor(mode: UiMode?): UiHomeWallpaper =
        if (mode == UiMode.Light) UiHomeWallpaper.Pale else UiHomeWallpaper.Night

    // --- the host ------------------------------------------------

    fun build(context: Context, scene: UiHomeScene): View {
        registerInventedApps()
        setUsageAccess(scene.usageAccess)
        installInventedIcons(context)
        val activity = Robolectric.buildActivity(DikcizHomeActivity::class.java)
            .create().visible().get()
        settle(activity)
        val wallpaper = writeWallpaper(activity, scene.wallpaper)
        val fresh = activity.homeConfigStore.loadFreshStarterConfiguration()
        val widgets = scene.widgets
        val pages = if (widgets == null) {
            fresh.pages
        } else {
            listOf(
                HomePage(
                    id = fresh.homePageID,
                    title = "Home",
                    position = PagePosition(0, 0),
                    widgets = widgets,
                    locked = scene.locked,
                ),
            )
        }
        activity.homeConfiguration = scene.configure(
            fresh.copy(
                pages = pages,
                selectedPageID = fresh.homePageID,
                launcherBackground = DikcizLauncherBackground(wallpaper = wallpaper),
                appearance = DikcizAppearanceConfiguration(mode = scene.mode),
            ),
        )
        activity.renderConfiguration()
        settle(activity)
        layout(activity)
        scene.dockCount?.let { fillDock(activity, it) }
        fillFrequent(activity)
        layout(activity)
        scene.after(activity)
        layout(activity)
        val root = activity.findViewById<FrameLayout>(R.id.dikciz_home_root)
        (root.parent as? ViewGroup)?.removeView(root)
        return root
    }

    /** Finger down on a locked page until the lock badge shows. */
    fun holdLockedPage(activity: DikcizHomeActivity) {
        val area = IntArray(2)
        activity.pageArea.getLocationOnScreen(area)
        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(
            now,
            now,
            MotionEvent.ACTION_DOWN,
            area[0] + activity.pageArea.width / 2f,
            area[1] + activity.pageArea.height / 2f,
            0,
        )
        activity.pageHost.lockedCorner.onTouch(down)
        down.recycle()
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(HOLD_MS))
        check(activity.pageHost.lockedCorner.isShown) { "lock badge did not show" }
    }

    /** The real hold menu over the first tile. */
    fun openTileMenu(activity: DikcizHomeActivity, widget: AppHomeWidget) {
        activity.showHomeTileAppMenu(
            widget,
            activity.findViewById(R.id.dikciz_home_root),
        )
        settle(activity)
    }

    /** Put the shared icon cache back for the next test. */
    fun reset() {
        sharedIcons(null)
        UiKitScenes.restorePalette()
    }

    private fun setUsageAccess(granted: Boolean) {
        val application = RuntimeEnvironment.getApplication()
        Shadows.shadowOf(application.getSystemService(AppOpsManager::class.java))
            .setMode(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                application.packageName,
                if (granted) AppOpsManager.MODE_ALLOWED else AppOpsManager.MODE_IGNORED,
            )
    }

    internal fun registerInventedApps() {
        val packages = Shadows.shadowOf(
            RuntimeEnvironment.getApplication().packageManager,
        )
        UiFixtures.labels.forEachIndexed { index, label ->
            val name = "example.invented.app$index"
            val main = ComponentName(name, "$name.Main")
            packages.addOrUpdateActivity(
                ActivityInfo().apply {
                    packageName = name
                    this.name = main.className
                    nonLocalizedLabel = label
                    exported = true
                    applicationInfo = ApplicationInfo().apply {
                        packageName = name
                        nonLocalizedLabel = label
                    }
                },
            )
            packages.addIntentFilterForActivity(
                main,
                IntentFilter(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                },
            )
        }
    }

    private fun installInventedIcons(context: Context) {
        val source = object : IconSource {
            override fun load(context: Context, target: AppTargetKey): Drawable =
                UiFixtures.icon(indexOf(target.packageName))

            override fun loadPackage(context: Context, packageName: String): Drawable =
                UiFixtures.icon(indexOf(packageName))

            private fun indexOf(packageName: String): Int =
                packageName.removePrefix("example.invented.app").toIntOrNull() ?: 0
        }
        sharedIcons(DikcizAppIconCache(context, source, executor = { it.run() }))
    }

    private fun sharedIcons(cache: DikcizAppIconCache?) {
        DikcizAppIconCache::class.java.getDeclaredField("sharedInstance")
            .apply { isAccessible = true }
            .set(null, cache)
    }

    private fun writeWallpaper(
        activity: DikcizHomeActivity,
        wallpaper: UiHomeWallpaper,
    ): String {
        val bitmap = Bitmap.createBitmap(WIDTH_PX, HEIGHT_PX, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, HEIGHT_PX.toFloat(),
                wallpaper.top, wallpaper.bottom, Shader.TileMode.CLAMP,
            )
        }
        Canvas(bitmap).drawPaint(paint)
        val directory = activity.homeConfigStore.wallpaperDirectory
        check(directory.isDirectory || directory.mkdirs())
        val name = "invented-${wallpaper.name.lowercase()}.png"
        File(directory, name).outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        return name
    }

    /** Let the usage scan finish and apply what it posted. */
    private fun settle(activity: DikcizHomeActivity) {
        repeat(SETTLE_PASSES) {
            activity.dockExecutor.submit {}.get(10, TimeUnit.SECONDS)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun layout(activity: DikcizHomeActivity) {
        val root = activity.findViewById<FrameLayout>(R.id.dikciz_home_root)
        repeat(2) {
            root.measure(
                View.MeasureSpec.makeMeasureSpec(WIDTH_PX, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(HEIGHT_PX, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, WIDTH_PX, HEIGHT_PX)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    /** Usage history a test phone does not have. */
    private fun fillDock(activity: DikcizHomeActivity, count: Int) {
        val dock = activity.findViewById<DikcizDockView>(R.id.dikciz_dock)
        dock.setEntries(
            (0 until count).map { index ->
                DikcizDockView.Entry(
                    key = "${component(12 + index)}",
                    label = UiFixtures.labels[12 + index],
                    icon = UiFixtures.icon(12 + index),
                    semanticID = "dock:$index",
                    onSelected = {},
                    onLongPressed = {},
                    reason = DikcizDockReason(
                        reason = DOCK_REASONS[index % DOCK_REASONS.size],
                        lastUsedMs = UiStageTest.FIXED_NOW_MS - 600_000,
                        anchorLabel = UiFixtures.labels[index],
                        usageAccess = true,
                    ),
                )
            },
        )
    }

    private fun fillFrequent(activity: DikcizHomeActivity) {
        val page = activity.homeConfiguration?.pages?.firstOrNull() ?: return
        page.widgets.filterIsInstance<SuggestionsHomeWidget>().forEach { widget ->
            val view = activity.suggestionsWidgetViews.getValue(widget.id)
            val columns = dikcizSuggestionWidgetColumns(
                widget.cell.columnSpan,
                widget.columns,
            )
            view.setEntries(
                (0 until 8).map { index ->
                    DikcizSuggestionStripView.Entry(
                        key = component(index + 4),
                        label = UiFixtures.labels[index + 4],
                        why = if (index % 2 == 0) "Often" else "Recent",
                        icon = UiFixtures.icon(index + 4),
                        semanticID = "f:$index",
                        onSelected = {},
                        onLongPressed = {},
                    )
                },
                columns,
                "Empty",
            )
        }
    }

    private val DOCK_REASONS =
        listOf(WhyReason.FREQUENT, WhyReason.USUAL_TIME, WhyReason.PINNED)
    private const val WIDTH_PX = 824
    private const val HEIGHT_PX = 1830
    private const val HOLD_MS = 500L
    private const val SETTLE_PASSES = 3
    private const val ONE_ROW = 4
    private const val TWO_ROWS = 8
    private const val PACKED_TILES = 24
    private const val GONE_WIDGET_ID = 99
}
