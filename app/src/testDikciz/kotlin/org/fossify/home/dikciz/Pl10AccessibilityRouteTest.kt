package org.fossify.home.dikciz

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import java.io.File
import java.time.Duration
import org.fossify.home.R
import org.fossify.home.dikciz.home.showPageOverview
import org.fossify.home.dikciz.ui.A11yRoute
import org.fossify.home.dikciz.ui.UiFixtures
import org.fossify.home.dikciz.ui.UiMode
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.scenes.UiHomeScene
import org.fossify.home.dikciz.ui.scenes.UiHomeScenes
import org.fossify.home.dikciz.ui.scenes.UiScenes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowEnvironment

/**
 * PL-10.2: the TalkBack route through every surface, walked on
 * the product's own views. Every actionable stop has a name and
 * is at least 48 dp, and every hold has a named action.
 *
 * The routes are written to `build/pl10b-a11y/` for the report
 * and for the second checker (10.7).
 */
@RunWith(RobolectricTestRunner::class)
class Pl10AccessibilityRouteTest : UiStageTest() {

    @Before
    fun fresh() {
        ShadowEnvironment.addExternalDir("shared")
    }

    @After
    fun restore() {
        UiHomeScenes.reset()
        applyFontScale(1.0f)
    }

    private fun idle() = Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))

    private val gaps = mutableListOf<String>()

    private fun walk(surface: String, root: View) {
        idle()
        val stops = A11yRoute.stops(root)
        check(stops.isNotEmpty()) { "$surface: nothing for TalkBack" }
        // A screen or sheet with a title can be found by it (Android's own dialogs announce theirs).
        if (surface.startsWithAny(TITLED) && stops.none { it.heading }) gaps += "$surface|noHeading"
        val directory = File("build/pl10b-a11y").apply { mkdirs() }
        File(directory, "$surface.txt").writeText(A11yRoute.describe(stops) + "\n")
        gaps += A11yRoute.gaps(surface, stops)
        // The suggestion strip's own name is what its widget's stop is called.
        A11yRoute.unheardWords(root).filterNot { it.first is DikcizSuggestionsWidgetView }.forEach { (view, words) ->
            gaps += "$surface|unheard|${view.javaClass.simpleName}|${words.take(60)}"
        }
        A11yRoute.unreachableHolds(root).filterNot(::holdOfferedElsewhere).forEach { view ->
            gaps += "$surface|holdUnreachable|${view.javaClass.simpleName}"
        }
    }

    /**
     * A hold on a container's empty space is fine when the stop
     * around it, or the empty state inside it, offers the same.
     */
    private fun holdOfferedElsewhere(view: View): Boolean {
        fun offers(candidate: View): Boolean {
            val node = AccessibilityNodeInfo.obtain()
            candidate.onInitializeAccessibilityNodeInfo(node)
            return node.actionList.any { it.id > FRAMEWORK_ACTIONS && !it.label.isNullOrBlank() }
        }
        fun below(candidate: View): Boolean = offers(candidate) ||
            (candidate is ViewGroup && (0 until candidate.childCount).any { below(candidate.getChildAt(it)) })
        if (generateSequence(view.parent as? View) { it.parent as? View }.any(::offers)) return true
        return view is DikcizPageGridLayout && view.childCount == 1 && below(view.getChildAt(0))
    }

    private fun String.startsWithAny(prefixes: List<String>) = prefixes.any { startsWith(it) }

    private fun assertNoGaps() = assertEquals("", gaps.joinToString("\n"))

    /** Home as the activity builds it, with [show] applied on top. */
    private fun home(surface: String, scene: UiHomeScene = UiHomeScenes.packed(), show: DikcizHomeActivity.() -> Unit = {}) {
        val root = UiHomeScenes.build(
            context,
            scene.copy(
                after = { activity ->
                    scene.after(activity)
                    idle()
                    activity.show()
                    idle()
                },
            ),
        )
        attach(root, WIDTH_DP, HEIGHT_DP)
        walk(surface, root)
        UiHomeScenes.reset()
    }

    /** A surface that opens in a window of its own. */
    private fun window(surface: String, show: DikcizHomeActivity.() -> Unit) {
        var shown: DikcizHomeActivity? = null
        UiHomeScenes.build(
            context,
            UiHomeScene(
                after = { activity ->
                    shown = activity
                    activity.show()
                    idle()
                },
            ),
        )
        val activity = checkNotNull(shown)
        val dialog = checkNotNull(activity.activeDialog) { "$surface: no window" }
        walk(surface, checkNotNull(dialog.window).decorView)
        dialog.dismiss()
        UiHomeScenes.reset()
    }

    private val folderScene: UiHomeScene
        get() = UiHomeScene(widgets = UiHomeScenes.tiles(ROW) + UiHomeScenes.folder(0, 1) + UiHomeScenes.frequent(3, 3))

    private fun DikcizHomeActivity.widget(id: String): HomeWidget =
        checkNotNull(checkNotNull(homeConfiguration).selectedPage()?.findWidget(id))

    private fun DikcizHomeActivity.anchor(): View = findViewById(R.id.dikciz_home_root)

    private fun app(index: Int): DikcizLaunchableApp = UiFixtures.app(index)

    @Test
    fun homeSurfaces() {
        home("home-fresh", UiHomeScenes.fresh())
        home("home-packed")
        home("home-folder-and-frequent", folderScene)
        home("home-empty", UiHomeScenes.empty())
        home("home-locked", UiHomeScenes.lockedHold())
        home("home-broken", UiHomeScenes.broken())
        home("home-shortcut-row", UiHomeScenes.shortcutRow())
        assertNoGaps()
    }

    @Test
    fun holdMenusAndFolder() {
        home("menu-app") { showHomeTileAppMenu(widget("tile0") as AppHomeWidget, anchor()) }
        home("menu-free-space") { showFreeSpaceMenu(checkNotNull(homeConfiguration?.selectedPage()), anchor()) }
        home("menu-folder", folderScene) { showFolderMenu(widget("travel") as AppGroupHomeWidget, anchor()) }
        home("folder-open", folderScene) { showAppGroupContents(widget("travel") as AppGroupHomeWidget) }
        home("page-overview") { showPageOverview() }
        assertNoGaps()
    }

    @Test
    fun widgetSurfaces() {
        home("widget-picker") {
            showWidgetPicker(checkNotNull(homeConfiguration?.selectedPage()), 0)
        }
        home("widget-resize", folderScene) {
            val view = checkNotNull(automationViews[widgetSemanticID("frequent")])
            beginWidgetResize(widget("frequent"), view)
        }
        assertNoGaps()
    }

    /** Widgets the named scenes do not carry, and the picker with room on the page. */
    @Test
    fun otherWidgets() {
        home("widget-picker-open", folderScene) {
            showWidgetPicker(checkNotNull(homeConfiguration?.selectedPage()), 0)
        }
        home("home-html", UiHomeScene(widgets = listOf(html()) + UiHomeScenes.tiles(ROW, firstRow = 4)))
        assertNoGaps()
    }

    private fun html() = HtmlHomeWidget(
        id = "board",
        title = "Board",
        html = "<div>Invented</div>",
        enabled = true,
        cell = DikcizGridRectangle(0, 0, 8, 3),
    )

    /** A package event rebuilds the tile in place: still one stop, with its tap and actions. */
    @Test
    fun rebuiltTileKeepsOneStop() {
        var before: List<String> = emptyList()
        var after: List<String> = emptyList()
        fun DikcizHomeActivity.tileStops(): List<String> =
            A11yRoute.stops(findViewById(R.id.dikciz_home_root))
                .filter { it.name.startsWith(UiFixtures.labels[0]) }
                .map(A11yRoute.Stop::line)
        home("home-rebuilt-tile") {
            before = tileStops()
            refreshHomeAppTiles(app(0).component.packageName)
            idle()
            after = tileStops()
            val frame = A11yRoute.stops(findViewById(R.id.dikciz_home_root))
                .first { it.name == UiFixtures.labels[0] }.view
            assertTrue(frame.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
        }
        assertEquals(1, before.size)
        assertEquals(before, after)
        assertNoGaps()
    }

    /** Paused and dotted are heard on the Home tile; automation is never told of the dot (P-12). */
    @Test
    fun pausedAndDottedAreSpokenOnTheTile() {
        val component = app(0).component
        var heard = ""
        var automation: String? = null
        try {
            home("home-paused-dotted") {
                val launcherApps = getSystemService(LauncherApps::class.java)
                Shadows.shadowOf(launcherApps).addApplicationInfo(
                    android.os.Process.myUserHandle(),
                    component.packageName,
                    android.content.pm.ApplicationInfo().apply {
                        packageName = component.packageName
                        flags = android.content.pm.ApplicationInfo.FLAG_SUSPENDED
                    },
                )
                DikcizAppState.forget(component.packageName)
                DikcizDots.connect { setOf(DikcizDotApp(component.packageName, 0L)) }
                DikcizDots.setEnabled(true)
                refreshHomeAppTiles(component.packageName)
                idle()
                val frame = A11yRoute.stops(findViewById(R.id.dikciz_home_root))
                    .first { it.name.startsWith(UiFixtures.labels[0]) }
                heard = frame.name
                automation = DikcizDots.automationDescription(frame.view)
            }
        } finally {
            DikcizDots.resetForTest()
            DikcizAppState.forget(component.packageName)
        }
        assertEquals("Aurora Notes, paused, has notifications", heard)
        assertEquals("Aurora Notes, paused", automation)
        assertNoGaps()
    }

    @Test
    fun appList() {
        home("drawer") { openAppDrawer("test") }
        home("drawer-results") { openAppDrawer("test", initialQuery = "a") }
        home("drawer-nothing") { openAppDrawer("test", initialQuery = "zzzz") }
        home("drawer-menu") {
            openAppDrawer("test")
            idle()
            showAppMenu(app(0), AppSurface.DRAWER_ROW, anchorView = anchor())
        }
        assertNoGaps()
    }

    @Test
    fun settings() {
        SettingsScreenId.entries.forEach { screen ->
            val view = UiScenes.settings(context = context, screen = screen, mode = UiMode.Dark)
            attach(view, WIDTH_DP, HEIGHT_DP)
            walk("settings-${screen.name.lowercase()}", view)
            UiHomeScenes.reset()
        }
        val search = UiScenes.settings(context, SettingsScreenId.ROOT, searchQuery = "dock")
        attach(search, WIDTH_DP, HEIGHT_DP)
        walk("settings-search", search)
        assertNoGaps()
    }

    /** The pages and dialogs behind settings rows and behind "Move widget…" / "Resize widget…". */
    @Test
    fun powerPagesAndDragDialogs() {
        val pages: Map<String, DikcizHomeActivity.() -> Unit> = mapOf(
            "power-bridges" to { showBridgesSettings() },
            "power-policy" to { showPolicySettings() },
            "power-access" to { showAutomationSettings() },
            "power-remote-auth" to { showRemoteAccessAuthSettings() },
            "power-tsnet" to { showTsnetSettings() },
            "power-ports" to { showControlPortsSettings() },
            "power-lifecycle" to { showLifecycleSettings() },
            "power-diagnostics" to { showDiagnosticsSettings() },
            "power-logging" to { showLoggingSettings() },
            "power-privileged" to { showPrivilegedSettings() },
            "power-root-access" to { showRootAccessSettings() },
            "power-termux" to { showTermuxSettings() },
            "power-data-surface" to { showDataSurfaceSettings() },
            "drag-move" to { showTalkBackMoveDialog("tile0") },
            "drag-resize" to { showTalkBackResizeDialog("tile0") },
        )
        pages.forEach { (surface, show) -> page(surface, show) }
        assertNoGaps()
    }

    /** A page or dialog, in its own window or in Home's. */
    private fun page(surface: String, show: DikcizHomeActivity.() -> Unit) {
        UiHomeScenes.build(
            context,
            UiHomeScene(
                widgets = UiHomeScenes.tiles(ROW),
                after = { activity ->
                    activity.show()
                    idle()
                    val dialog = (activity.activeDialog ?: ShadowDialog.getLatestDialog())?.takeIf { it.isShowing }
                    check(!surface.startsWith("drag-") || dialog != null) { "$surface: no dialog" }
                    walk(surface, dialog?.window?.decorView ?: activity.findViewById(R.id.dikciz_home_root))
                    dialog?.dismiss()
                },
            ),
        )
        UiHomeScenes.reset()
    }

    @Test
    fun introductionAndBackup() {
        DikcizInstallState.preferences(context).edit()
            .putString("storagePlace", DikcizStoragePlace.Private.key)
            .commit()
        listOf(
            WalkthroughState.Welcome,
            WalkthroughState.Adopt,
            WalkthroughState.Restore,
            WalkthroughState.HomeApp,
            WalkthroughState.Style,
            WalkthroughState.Taxonomy,
            WalkthroughState.Checklist,
        ).forEach { state -> window("intro-${state.name.lowercase()}") { renderWalkthrough(state) } }
        window("backup-list") { showBackupPage() }
        window("backup-create") { showBackupCreatePage() }
        assertNoGaps()
    }

    @Test
    fun accessAndPin() {
        UiHomeScenes.build(context, UiHomeScene())
        val access = Robolectric.buildActivity(DikcizDeviceAccessActivity::class.java).setup().visible().get()
        walkActivity("access", access)
        UiHomeScenes.reset()

        DikcizPinRequests.resetForTest()
        val provider = ComponentName("example.invented.app2", "example.invented.app2.Main")
        Shadows.shadowOf(context.packageManager)
            .setApplicationIcon(provider.packageName, UiFixtures.icon(2))
        val info = android.content.pm.ShortcutInfo.Builder(context, "inbox")
            .setShortLabel("Unread mail")
            .setActivity(provider)
            .setIntent(Intent(Intent.ACTION_VIEW))
            .build()
        org.robolectric.util.ReflectionHelpers.setField(info, "mPackageName", provider.packageName)
        DikcizPinRequests.reader = { _, _ ->
            object : DikcizPinRequest {
                override val shortcut = info
                override val widget: android.appwidget.AppWidgetProviderInfo? = null
                override fun isValid(): Boolean = true
                override fun accept(options: android.os.Bundle?): Boolean = false
            }
        }
        val pin = Robolectric.buildActivity(
            DikcizPinRequestActivity::class.java,
            Intent(LauncherApps.ACTION_CONFIRM_PIN_SHORTCUT),
        ).create().start().resume().visible().get()
        walkActivity("pin-sheet", pin)
        DikcizPinRequests.resetForTest()
        assertNoGaps()
    }

    private fun walkActivity(surface: String, activity: Activity) {
        idle()
        val content = activity.findViewById<ViewGroup>(android.R.id.content)
        walk(surface, content)
    }

    private companion object {
        const val WIDTH_DP = 412
        const val HEIGHT_DP = 915
        const val ROW = 4
        // DW-10: the app list top bar is search + overflow +
        // close with no visual title; the labelled search
        // field is its first stop, so "drawer" is not titled.
        val TITLED = listOf(
            "settings-", "intro-", "backup-", "access", "pin-sheet", "page-overview", "folder-open",
            "widget-picker", "menu-", "power-",
        )
        const val FRAMEWORK_ACTIONS = 0x01FF_FFFF
    }
}
