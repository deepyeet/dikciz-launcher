package org.fossify.home.dikciz

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.95.0 tranche regressions: Shizuku timed wait, clock alarm
 * tap intent cell, chrome defaults without page search, search
 * clear affordances, Getting started removal.
 */
class DikcizTranche095Test {

    private fun source(relative: String): String {
        val candidates = listOf(
            File("src/dikciz/$relative"),
            File("app/src/dikciz/$relative"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("$relative not found from ${File(".").absolutePath}")
        return file.readText()
    }

    @Test
    fun shizukuShellUsesWaitForTimeoutNotTimedWaitFor() {
        // ShizukuRemoteProcess does not implement the timed
        // Process.waitFor contract; calling it threw
        // "process hasn't exited" for every backend=shizuku
        // command on device (0.93.0) while the bridge reported
        // ready and rish worked.
        val client = source(
            "kotlin/org/fossify/home/dikciz/DikcizShizukuClient.kt",
        )
        assertTrue(client.contains("waitForTimeout(timeout"))
        assertFalse(
            "timed Process.waitFor must not return",
            client.contains("process.waitFor("),
        )
        assertTrue(client.contains("Shizuku process wait failed"))
    }

    @Test
    fun showAlarmsCellIsWidgetAllowedOnlyAsActivity() {
        val activity = DikcizCommandRegistry.cellFor(
            "intent",
            DikcizCommandRegistry.selectors(
                "intent",
                JSONObject()
                    .put("intentType", "activity")
                    .put(
                        "action",
                        "android.intent.action.SHOW_ALARMS",
                    ),
            ),
        )
        assertNotNull(activity)
        assertTrue(activity!!.widgetAllowed)
        val broadcast = DikcizCommandRegistry.cellFor(
            "intent",
            DikcizCommandRegistry.selectors(
                "intent",
                JSONObject()
                    .put("intentType", "broadcast")
                    .put(
                        "action",
                        "android.intent.action.SHOW_ALARMS",
                    ),
            ),
        )
        assertNotNull(broadcast)
        assertFalse(broadcast!!.widgetAllowed)
        // Every other action still partitions to <other>, denied
        // for placed content.
        val other = DikcizCommandRegistry.cellFor(
            "intent",
            DikcizCommandRegistry.selectors(
                "intent",
                JSONObject()
                    .put("intentType", "activity")
                    .put(
                        "action",
                        "android.settings.SETTINGS",
                    ),
            ),
        )
        assertNotNull(other)
        assertFalse(other!!.widgetAllowed)
    }

    @Test
    fun placedShowAlarmsRequiresNoData() {
        val pipeline = source(
            "kotlin/org/fossify/home/dikciz/DikcizActorPipeline.kt",
        )
        assertTrue(
            pipeline.contains("INTENT_ACTION_SHOW_ALARMS"),
        )
        assertTrue(pipeline.contains("return data.isEmpty()"))
    }

    @Test
    fun clockAlarmTapOpensAlarmsWithClockAppFallback() {
        val script = source(
            "assets/widget-library/clock-alarm/script.js",
        )
        assertTrue(
            script.contains("android.intent.action.SHOW_ALARMS"),
        )
        assertTrue(
            script.contains("com.google.android.deskclock"),
        )
        assertTrue(script.contains("openAlarms"))
        val html = source(
            "assets/widget-library/clock-alarm/index.html",
        )
        assertTrue(html.contains("<button id=\"alarm\""))
    }

    @Test
    fun chromeDefaultsHaveNoPageSearch() {
        assertFalse(
            DikcizChromeConfiguration.DEFAULT_SHORTCUTS
                .any { it.action == DikcizChromeAction.PageSearch },
        )
        assertEquals(
            listOf(
                DikcizChromeAction.AppDrawer,
                DikcizChromeAction.Assistant,
                DikcizChromeAction.LauncherControl,
            ),
            DikcizChromeConfiguration.DEFAULT_SHORTCUTS
                .mapNotNull { it.action },
        )
    }

    @Test
    fun searchClearAffordancesExist() {
        val frequent = source(
            "assets/widget-library/frecency-apps/script.js",
        )
        assertTrue(frequent.contains("clear-search"))
        assertTrue(frequent.contains("event.key === \"Enter\""))
        val categories = source(
            "kotlin/org/fossify/home/dikciz/" +
                "DikcizCategoriesWidgetView.kt",
        )
        assertTrue(categories.contains("clearSearchButton"))
        assertTrue(categories.contains("clearSearchText()"))
        assertTrue(categories.contains("IME_ACTION_SEARCH"))
        // Drawer keeps Enter-launches-first and its own ×.
        val drawer = source(
            "kotlin/org/fossify/home/dikciz/DikcizAppDrawerView.kt",
        )
        assertTrue(drawer.contains("launchFirstResult()"))
        assertTrue(drawer.contains("clearSearchButton"))
    }

    @Test
    fun gettingStartedSurfaceIsGone() {
        val home = source(
            "kotlin/org/fossify/home/dikciz/DikcizHomeActivity.kt",
        )
        assertFalse(home.contains("showGettingStarted"))
        assertFalse(home.contains("settings:getting-started"))
        assertFalse(home.contains("getting-started:step:"))
        val strings = source("res/values/strings.xml")
        assertFalse(strings.contains("dikciz_settings_getting_started"))
    }
}
