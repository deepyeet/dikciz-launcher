package org.fossify.home.dikciz

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P2.2-T4 wiring pins: every surface routes to the unified popup,
 * the retired dialogs stay retired, and the quarantined card never
 * gets an app menu. Source-scan style, matching existing drift
 * guards in this suite.
 */
class AppSurfacePopupWiringTest {
    private fun source(name: String): String {
        val direct = File(
            "src/dikciz/kotlin/org/fossify/home/dikciz/$name",
        )
        val fromRoot = File(
            "app/src/dikciz/kotlin/org/fossify/home/dikciz/$name",
        )
        return (direct.takeIf { it.exists() } ?: fromRoot).readText()
    }

    @Test
    fun allSurfacesRouteToUnifiedPopup() {
        val activity = source("DikcizHomeActivity.kt")
        val drawerHost = source("drawer/DrawerHost.kt")
        // PL-4.1 extracted drawer wiring from DikcizHomeActivity to DrawerHost;
        // PL-6.1 extracted createAppGroupMember to DikcizSettingsDialogs.
        assertTrue("AppSurface.DRAWER_ROW", drawerHost.contains("AppSurface.DRAWER_ROW"))
        for (surface in listOf(
            "AppSurface.FRECENT_DOCK",
            "AppSurface.SUGGESTIONS_OR_FREQUENT",
            "AppSurface.CATEGORIES_TILE",
        )) {
            assertTrue(surface, activity.contains(surface))
        }
        val host = source("AppMenuHost.kt")
        assertTrue(host.contains("AppSurface.HOME_TILE"))
        assertTrue(host.contains("AppSurface.HTML_WIDGET_CELL"))
        val dialogs = source("DikcizSettingsDialogs.kt")
        assertTrue(dialogs.contains("AppSurface.DRAWER_ROW"))
        assertTrue(dialogs.contains("AppSurface.GROUP_MEMBER"))
    }

    @Test
    fun retiredDialogsStayRetired() {
        val dialogs = source("DikcizSettingsDialogs.kt")
        assertFalse(dialogs.contains("showLaunchableAppActions"))
        assertFalse(dialogs.contains("showAppDrawerActions"))
        assertFalse(dialogs.contains("showShortcutTilePicker"))
        // No 13-row action list construction.
        assertFalse(dialogs.contains("DikcizAppActionType.entries.forEach"))
    }

    @Test
    fun quarantinedWidgetNeverGetsAppMenu() {
        val activity = source("DikcizHomeActivity.kt")
        val frameLongClick = activity.substringAfter(
            "resizeTouchCapture = { event ->",
        ).substringBefore("configureWidgetTapAction")
        assertTrue(frameLongClick.contains("QuarantinedHomeWidget"))
        assertTrue(
            frameLongClick.indexOf("QuarantinedHomeWidget") <
                frameLongClick.indexOf("showHomeTileAppMenu"),
        )
    }

    @Test
    fun talkBackActionsMatchTouchPopupRouting() {
        // P2.1 a11y actions composed with P2.2 popup: every
        // surface's App actions opens the same popup touch
        // long-press opens, locked/safe included (A-14).
        val categories = source("DikcizCategoriesWidgetView.kt")
        assertTrue(categories.contains("onTileMenu(entry, tile)"))
        assertFalse(categories.contains("onTileMenu(entry)"))
        val activity = source("DikcizHomeActivity.kt")
        val dialogs = source("DikcizSettingsDialogs.kt")
        // PL-6.1 extracted createAppGroupMember to DikcizSettingsDialogs.
        assertTrue(dialogs.contains("openMemberMenu()"))
        assertFalse(
            activity.contains(
                "showAppGroupMemberMenu(pageID, widget, application)",
            ),
        )
        assertTrue(activity.contains("showHomeTileAppMenu("))
        assertFalse(activity.contains("label = \"Widget actions\""))
    }

    @Test
    fun commandSheetPopupAnchorsToCapturedBoundsNotDeadDialog() {
        val dialogs = source("DikcizSettingsDialogs.kt")
        assertTrue(dialogs.contains("anchorBounds = bounds"))
        assertFalse(dialogs.contains("anchorView = this,"))
    }

    @Test
    fun categoriesWorkTileLaunchesWorkCopy() {
        val activity = source("DikcizHomeActivity.kt")
        val launch = activity.substringAfter("onLaunch = { entry ->")
            .substringBefore("onTileMenu = { entry, tile ->")
        assertTrue(launch.contains("entry.userSerialNumber"))
        assertTrue(launch.contains("launchWorkAppFromUI"))
    }

    @Test
    fun disabledRowsAndDismissFocusAreGuarded() {
        val controller = source("AppActionSheetController.kt")
        assertTrue(controller.contains("if (item.enabled)"))
        assertTrue(controller.contains("model.shortcutPinEnabled"))
        assertTrue(controller.contains("currentRequest === request"))
        assertTrue(controller.contains("inertWhileFingerDown"))
        val view = source("AppHoldMenuView.kt")
        assertTrue(view.contains("if (!item.enabled)"))
        assertTrue(view.contains("inertWhileFingerDown"))
    }

    @Test
    fun workProfileKeysAndBridgeContractPresent() {
        val bridge = source("DikcizBridgeCommands.kt")
        assertTrue(bridge.contains("\"userSerial\""))
        assertTrue(bridge.contains("shortcutUserHandle"))
        val catalogue = source("DikcizAppCatalogue.kt")
        assertTrue(catalogue.contains("loadAllProfiles"))
        assertTrue(catalogue.contains("getActivityList"))
    }

    @Test
    fun addToHomeHostGuardAndTargetLockWiring() {
        // P2.2-F1/DR-1: showAppMenu keeps the axes separate —
        // target-page lock alone reaches the model's page axis,
        // caller widget-lock only the widget axis; host add/pin
        // entrypoints fail closed before any config mutation.
        val host = source("AppMenuHost.kt")
        assertTrue(
            host.contains(
                "val targetPageLocked = isTargetPageLocked(pageId)",
            ),
        )
        assertTrue(host.contains("isPageLocked = targetPageLocked"))
        assertTrue(host.contains("isWidgetLocked = isWidgetLocked"))
        assertFalse(host.contains("effectiveIsPageLocked"))
        val activityForLocks = source("DikcizHomeActivity.kt")
        // SURF-F extracted the suggestions bind (and its
        // widget-lock wiring) to the surface coordinator
        // for the activity line ceiling; same assertion,
        // new home.
        assertTrue(
            source("DikcizSurfaceCoordinator.kt").contains(
                "isWidgetLocked = selectedPageOrWidgetIsLocked(widget.id)",
            ),
        )
        assertTrue(
            activityForLocks.contains(
                "isWidgetLocked = isEditingLocked",
            ),
        )
        // PL-6.5a hosts folder members in FolderPanelView inside UiOverlayHost
        // (no AlertDialog window); lock state still threads through !canEdit.
        assertTrue(
            source("DikcizSettingsDialogs.kt")
                .contains("isWidgetLocked = !canEdit"),
        )
        assertTrue(
            host.contains(
                "isWidgetLocked = selectedPageOrWidgetIsLocked(widget.id)",
            ),
        )
        assertTrue(host.contains("isWidgetLocked = widget.locked"))
        assertFalse(
            source("DikcizSettingsDialogs.kt")
                .contains("fun DikcizHomeActivity.showAppGroupMemberMenu"),
        )
        val activity = source("DikcizHomeActivity.kt")
        assertTrue(host.contains("fun DikcizHomeActivity.layoutMutationBlocked"))
        val add = activity.substringAfter(
            "internal fun addAppShortcut(\n        target:",
        ).substringBefore("internal fun appShortcutComponent")
        assertTrue(
            add.indexOf("layoutMutationBlocked(target.pageID)") in
                0 until add.indexOf("insertWidget"),
        )
        val pin = activity.substringAfter(
            "internal fun addShortcutTile(",
        ).substringBefore("internal fun isForceStopAvailable")
        assertTrue(
            pin.indexOf("layoutMutationBlocked(page.id)") in
                0 until pin.indexOf("insertWidget"),
        )
        // A-14 feedback strings, never silent.
        assertTrue(
            host.contains("frecency_app_menu_page_locked"),
        )
        assertTrue(host.contains("frecency_app_menu_safe_mode"))
    }

    @Test
    fun workLaunchLearningAndFailClosedSerialWiring() {
        // P2.2-F2 (N4/N6/N7): Drawer, Command Sheet and
        // Categories all route work launches through the shared
        // result-checked helper; the helper records frecency
        // only on success and toasts on failure.
        val activity = source("DikcizHomeActivity.kt")
        val helper = source("AppMenuHost.kt").substringAfter(
            "internal fun DikcizHomeActivity.launchWorkAppFromUI(",
        )
        assertTrue(helper.contains("AppShortcutFetcher.launchApp"))
        assertTrue(
            helper.indexOf("if (launched)") <
                helper.indexOf("recordLaunchEvent"),
        )
        assertTrue(
            helper.contains(
                "dikciz_app_action_outcome_target_unavailable",
            ),
        )
        // PL-4.1 moved Drawer launch wiring to DrawerHost;
        // Categories remains in activity, Command Sheet in dialogs;
        // no direct launchApp bypass remains.
        val drawerHost = source("drawer/DrawerHost.kt")
        assertTrue(drawerHost.contains("launchWorkAppFromUI("))
        assertFalse(drawerHost.contains("AppShortcutFetcher.launchApp"))
        assertTrue(
            activity.split("launchWorkAppFromUI(").size >= 2,
        )
        val dialogs = source("DikcizSettingsDialogs.kt")
        assertTrue(dialogs.contains("launchWorkAppFromUI("))
        assertFalse(dialogs.contains("AppShortcutFetcher.launchApp"))
        val fetcher = source("AppShortcutFetcher.kt")
        // N6 fail-closed + fast path, N7 serial-only helper,
        // no fabricated pkg/.Main anywhere in the fetcher.
        assertTrue(fetcher.contains("fun canonicalSerialFor"))
        assertTrue(fetcher.contains("): Long?"))
        assertTrue(
            fetcher.contains("handle == Process.myUserHandle()"),
        )
        assertTrue(fetcher.contains("canonicalSerialOrNull"))
        assertTrue(fetcher.contains("fun resolveUserHandle("))
        assertFalse(fetcher.contains("/.Main"))
        val catalogue = source("DikcizAppCatalogue.kt")
        assertTrue(
            catalogue.contains("?: return@flatMap emptyList()"),
        )
        val bridge = source("HtmlWidgetAppMenuBridge.kt")
        assertTrue(bridge.contains("componentName.contains(\"#u\")"))
    }

    @Test
    fun htmlAppMenuClaimAndSingleOverlayWiring() {
        // P2.2-F3 (N5): claim synchronously before UI post;
        // native long-press checks claim; host dismisses
        // widget-edit only after validation, before popup.
        val view = source("DikcizHtmlWidgetView.kt")
        val consume = view.substringAfter(
            "private fun consumeAppMenu(",
        ).substringBefore("private fun consumeContentHeight(")
        assertTrue(
            consume.indexOf("claimCurrentGesture()") in
                0 until consume.indexOf("post {"),
        )
        assertTrue(view.contains("suppressNativeLongPress"))
        assertTrue(view.contains("recordNativeLongPress"))
        assertTrue(view.contains("appMenuGestureClaim.onTouchDown()"))
        assertTrue(consume.contains("clearClaimIf(gestureSeq)"))
        val host = source("AppMenuHost.kt")
        val show = host.substringAfter(
            "internal fun DikcizHomeActivity.showHtmlAppMenu(",
        ).substringBefore("private const val HEADER_ICON_DP")
        assertTrue(
            show.indexOf("matchesCatalogue") <
                show.indexOf("dismissWidgetEditActions()"),
        )
        assertTrue(
            show.indexOf("dismissWidgetEditActions()") <
                show.indexOf("showAppMenu("),
        )
        assertTrue(show.contains("if (supersedesWidgetEdit)"))
    }
}
