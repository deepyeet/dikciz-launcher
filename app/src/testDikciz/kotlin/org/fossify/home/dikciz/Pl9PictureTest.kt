package org.fossify.home.dikciz

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import java.time.Duration
import org.fossify.home.R
import org.fossify.home.dikciz.drawer.DikcizDrawerConfiguration
import org.fossify.home.dikciz.drawer.DrawerLayoutMode
import org.fossify.home.dikciz.folders.FolderPanelView
import org.fossify.home.dikciz.ui.UiAudit
import org.fossify.home.dikciz.ui.UiFixtures
import org.fossify.home.dikciz.ui.UiMode
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.scenes.UiHomeScene
import org.fossify.home.dikciz.ui.scenes.UiHomeScenes
import org.fossify.home.dikciz.ui.scenes.UiHomeWallpaper
import org.fossify.home.dikciz.ui.scenes.UiKitScenes
import org.fossify.home.dikciz.ui.uiDp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowEnvironment

private const val SUFFIX = ", has notifications"

/**
 * PL-9.1 pictures: the dot on Home, taskbar, Frequent, the app list, folders and categories, the question asked
 * before dots turn on, and the settings row at large type. Invented apps only (P-11).
 */
@RunWith(RobolectricTestRunner::class)
class Pl9PictureTest : UiStageTest() {

    @Before
    fun fresh() {
        ShadowEnvironment.addExternalDir("shared")
        DikcizDots.resetForTest()
    }

    @After
    fun restore() {
        DikcizDots.resetForTest()
        UiHomeScenes.reset()
        applyFontScale(1.0f)
    }

    private fun idle() = Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))

    private fun app(index: Int, work: Boolean = false) = DikcizDotApp(
        "example.invented.app$index",
        if (work) 10L else 0L,
    )

    /** A connected listener that reports these apps. */
    private fun notified(vararg apps: DikcizDotApp) = DikcizDots.connect { apps.toSet() }

    // --- Home, taskbar, Frequent, folder ------------------------------

    @Test
    fun homeDotsLight() = homeDots("146-dots-home-light", UiMode.Light, UiHomeWallpaper.Pale)

    @Test
    fun homeDotsDark() = homeDots("147-dots-home-dark", UiMode.Dark, UiHomeWallpaper.Night)

    private fun homeDots(name: String, mode: UiMode, wallpaper: UiHomeWallpaper) {
        // Tile 0 (Aurora Notes), app 9 (folder member, also in Frequent), Frequent cell for app 4, taskbar app 13.
        notified(app(0), app(9), app(4), app(13))
        var spoken = emptyList<String>()
        val root = UiHomeScenes.build(
            context,
            UiHomeScene(
                mode = mode,
                wallpaper = wallpaper,
                widgets = UiHomeScenes.tiles(4) + UiHomeScenes.folder(0, 1) + UiHomeScenes.frequent(3, 3),
                configure = { it.copy(chrome = it.chrome.copy(notificationDots = true)) },
                after = { activity ->
                    nameDockAndFrequentApps(activity)
                    idle()
                    spoken = descriptions(activity.findViewById(R.id.dikciz_home_root))
                        .filter { it.endsWith(SUFFIX) }
                },
            ),
        )
        capture(name, root)
        assertEquals("$spoken", 5, spoken.size)
        assertTrue("$spoken", spoken.any { it.startsWith("Travel") })
    }

    /** The scene's taskbar and Frequent rows come without their apps; give them what the host gives. */
    private fun nameDockAndFrequentApps(activity: DikcizHomeActivity) {
        val dock = activity.findViewById<DikcizDockView>(R.id.dikciz_dock)
        dock.setEntries(emptyList())
        dock.setEntries(
            (0 until 7).map { index ->
                val application = UiFixtures.app(12 + index)
                DikcizDockView.Entry(
                    key = application.componentString,
                    label = application.label,
                    icon = UiFixtures.icon(12 + index),
                    semanticID = "dock:$index",
                    onSelected = {},
                    onLongPressed = {},
                    application = application,
                )
            },
        )
        val frequent = activity.suggestionsWidgetViews.getValue("frequent")
        frequent.setEntries(emptyList(), 4, "Empty")
        frequent.setEntries(
            (0 until 8).map { index ->
                val application = UiFixtures.app(index + 4)
                DikcizSuggestionStripView.Entry(
                    key = application.componentString,
                    label = application.label,
                    why = if (index % 2 == 0) "Often" else "Recent",
                    icon = UiFixtures.icon(index + 4),
                    semanticID = "f:$index",
                    onSelected = {},
                    onLongPressed = {},
                    application = application,
                )
            },
            4,
            "Empty",
        )
    }

    // --- app list: the work copy apart, work mark and dot together ----

    @Test
    fun appListDotsLight() = appList("148-dots-app-list-light", dark = false)

    @Test
    fun appListDotsDark() = appList("149-dots-app-list-dark", dark = true)

    private fun appList(name: String, dark: Boolean) {
        UiKitScenes.installPalette(dark = dark)
        // Only the work copy of app 0, only the personal copy of app 2.
        notified(app(0, work = true), app(2))
        DikcizDots.setEnabled(true)
        val drawer = DikcizAppDrawerView(context)
        drawer.iconProvider = { launchable, _ ->
            val index = launchable.packageName.removePrefix("example.invented.app").toInt()
            val icon = UiFixtures.icon(index)
            if (launchable.userSerialNumber == 0L) icon else MarkedIconDrawable(base = icon, workMark = true)
        }
        drawer.applyDrawerConfiguration(DikcizDrawerConfiguration(layout = DrawerLayoutMode.Grid))
        drawer.open(UiFixtures.apps(8) + listOf(UiFixtures.app(0, work = true), UiFixtures.app(2, work = true)))
        drawer.applyPalette()
        idle()
        capture(name, drawer)
        val spoken = descriptions(drawer).filter { it.endsWith(SUFFIX) }
        assertEquals("$spoken", 2, spoken.size)
    }

    // --- folder panel and category bubble -----------------------------

    @Test
    fun folderAndCategoryDotsDark() {
        UiKitScenes.installPalette(dark = true)
        notified(app(1), app(5))
        DikcizDots.setEnabled(true)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(UiTheme.current.background)
            val pad = context.uiDp(UiSize.SCREEN_MARGIN_DP)
            setPadding(pad, pad, pad, pad)
        }
        val panel = FolderPanelView(
            context = context,
            title = "Travel",
            initialByUse = false,
            canEdit = true,
            startRenaming = false,
            onRename = {},
            onToggleOrder = {},
            onClose = {},
        )
        panel.bindMembers(
            (0 until 4).map { index ->
                val application = UiFixtures.app(index)
                FolderPanelView.MemberEntry(
                    app = application,
                    component = application.component.flattenToShortString(),
                    icon = UiFixtures.icon(index),
                    showLabel = true,
                )
            },
            onTap = {},
        )
        root.addView(
            panel,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        val categories = DikcizCategoriesWidgetView(context)
        categories.setSections(
            sections = listOf("reading" to 4, "music" to 8).map { (id, first) ->
                DikcizCategorySection(
                    categoryId = id,
                    title = id.replaceFirstChar(Char::uppercaseChar),
                    entries = (first until first + 4).map { index ->
                        DikcizCategoryTileEntry(
                            label = UiFixtures.labels[index],
                            component = "example.invented.app$index/.Main",
                            packageName = "example.invented.app$index",
                            icon = UiFixtures.icon(index),
                            sourceCategoryId = id,
                        )
                    },
                )
            },
            columns = 2,
            iconSizeDp = 48,
            showLabels = true,
            showSearch = false,
        )
        root.addView(
            categories,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.uiDp(308)),
        )
        idle()
        capture("150-dots-folder-and-category-dark", root)
        val spoken = descriptions(root).filter { it.endsWith(SUFFIX) }
        // Member app 1 in the folder, and the Reading category holding app 5.
        assertEquals("$spoken", 2, spoken.size)
        assertFalse("$spoken", spoken.any { it.startsWith("Music") })
    }

    // --- the dot is not in automation's picture -----------------------

    @Test
    fun aWithheldDrawingCarriesNoDot() {
        notified(app(0))
        DikcizDots.setEnabled(true)
        val icon = UiFixtures.icon(0)
        val marked = DikcizDots.mark(UiFixtures.icon(0), listOf(app(0)))
        fun pixels(drawable: android.graphics.drawable.Drawable): Bitmap {
            val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
            drawable.setBounds(0, 0, 96, 96)
            drawable.draw(Canvas(bitmap))
            return bitmap
        }
        assertFalse(pixels(marked).sameAs(pixels(icon)))
        DikcizDots.withheld { assertTrue(pixels(marked).sameAs(pixels(icon))) }
        assertFalse(pixels(marked).sameAs(pixels(icon)))
    }

    // --- the question --------------------------------------------------

    @Test
    fun turnOnSheetLight() = sheet("151-dots-turn-on-light", UiMode.Light, granted = false)

    @Test
    fun turnOnSheetDark() = sheet("152-dots-turn-on-granted-dark", UiMode.Dark, granted = true)

    @Test
    fun turnOnSheetFont13() = sheet("153-dots-turn-on-font-1-3", UiMode.Light, granted = false, fontScale = 1.3f)

    @Test
    fun turnOnSheetFont20() = sheet("154-dots-turn-on-font-2-0", UiMode.Dark, granted = false, fontScale = 2.0f)

    private fun grantAccess() = android.provider.Settings.Secure.putString(
        context.contentResolver,
        "enabled_notification_listeners",
        android.content.ComponentName(context, DikcizNotificationListenerService::class.java).flattenToString(),
    )

    private fun sheet(name: String, mode: UiMode, granted: Boolean, fontScale: Float = 1.0f) {
        if (granted) grantAccess()
        applyFontScale(fontScale)
        var dialog: AlertDialog? = null
        UiHomeScenes.build(
            context,
            UiHomeScene(
                mode = mode,
                after = { activity ->
                    activity.settingsHost().open(SettingsScreenId.HOME_GRID)
                    idle()
                    checkNotNull(activity.automationViews[NOTIFICATION_DOTS_ROW]).performClick()
                    idle()
                    dialog = activity.activeDialog as AlertDialog
                },
            ),
        )
        val shown = checkNotNull(dialog)
        val content = checkNotNull(shown.window).findViewById<ViewGroup>(android.R.id.content)
        val panel = content.getChildAt(0)
        content.removeView(panel)
        val frame = FrameLayout(context).apply {
            setBackgroundColor(UiTheme.current.surface)
            addView(
                panel,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER_VERTICAL,
                ),
            )
        }
        capture(name, frame, fontScale = fontScale)
        audit(frame)
        shown.dismiss()
    }

    // --- the settings row ------------------------------------------------

    @Test
    fun settingsRowOffDark() = settingsRow("155-dots-setting-off-dark", UiMode.Dark, on = false, fontScale = 1.0f)

    @Test
    fun settingsRowNoAccessFont13() =
        settingsRow("156-dots-setting-no-access-font-1-3", UiMode.Light, on = true, fontScale = 1.3f)

    @Test
    fun settingsRowOnFont20() {
        grantAccess()
        settingsRow("157-dots-setting-on-font-2-0", UiMode.Dark, on = true, fontScale = 2.0f)
    }

    private fun settingsRow(name: String, mode: UiMode, on: Boolean, fontScale: Float) {
        applyFontScale(fontScale)
        var hostView: View? = null
        var row: View? = null
        UiHomeScenes.build(
            context,
            UiHomeScene(
                mode = mode,
                configure = { it.copy(chrome = it.chrome.copy(notificationDots = on)) },
                after = { activity ->
                    val host = activity.settingsHost()
                    host.open(SettingsScreenId.HOME_GRID)
                    idle()
                    hostView = host.hostView
                    row = activity.automationViews[NOTIFICATION_DOTS_ROW]
                },
            ),
        )
        val view = checkNotNull(hostView)
        (view.parent as? ViewGroup)?.removeView(view)
        val density = context.resources.displayMetrics.density
        fun lay() {
            view.measure(
                View.MeasureSpec.makeMeasureSpec((412 * density).toInt(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec((915 * density).toInt(), View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        }
        lay()
        // Bring the row to the middle: at large type it starts below the fold.
        val target = checkNotNull(row)
        var scroller = target.parent
        while (scroller != null && scroller !is ScrollView) scroller = scroller.parent
        (scroller as? ScrollView)?.let { scroll ->
            val bounds = android.graphics.Rect(0, 0, target.width, target.height)
            scroll.offsetDescendantRectToMyCoords(target, bounds)
            scroll.scrollTo(0, (bounds.centerY() - scroll.height / 2).coerceAtLeast(0))
        }
        capture(name, view, fontScale = fontScale)
        audit(view)
    }

    private fun descriptions(view: View): List<String> =
        listOfNotNull(view.contentDescription?.toString()) +
            ((view as? ViewGroup)?.let { group ->
                (0 until group.childCount).flatMap { descriptions(group.getChildAt(it)) }
            } ?: emptyList())

    private fun audit(view: View) = assertEquals(
        "",
        UiAudit.audit(view)
            .map { it.key() }
            // Scrolling content extends past the viewport bottom.
            .filterNot { it.startsWith("r7|") && "ScrollView" in it }
            .joinToString("\n"),
    )
}
