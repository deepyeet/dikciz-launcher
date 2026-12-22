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
        for (surface in listOf(
            "AppSurface.DRAWER_ROW",
            "AppSurface.FRECENT_DOCK",
            "AppSurface.SUGGESTIONS_OR_FREQUENT",
            "AppSurface.CATEGORIES_TILE",
            "AppSurface.GROUP_MEMBER",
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
        // Delegator only: no 13-row action list construction.
        assertFalse(dialogs.contains("DikcizAppActionType.entries.forEach"))
        assertTrue(dialogs.contains("Retired 13-row dialog"))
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
    fun workProfileKeysAndBridgeContractPresent() {
        val bridge = source("DikcizBridgeCommands.kt")
        assertTrue(bridge.contains("\"userSerial\""))
        assertTrue(bridge.contains("shortcutUserHandle"))
        val catalogue = source("DikcizAppCatalogue.kt")
        assertTrue(catalogue.contains("loadAllProfiles"))
        assertTrue(catalogue.contains("getActivityList"))
    }
}
