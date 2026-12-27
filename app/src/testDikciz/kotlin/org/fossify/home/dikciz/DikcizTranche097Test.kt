package org.fossify.home.dikciz

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 0.97.0 tranche regressions: the built-in Scripts runtime
 * (Lua/JavaScript background automation) is removed whole —
 * editor/manager, import/export, script logs, Script dashboard
 * widget, seeded examples, event handlers, automation policies,
 * script-returned action execution and the script MCP tools.
 * HTML widgets keep the shared event bus, custom events, typed
 * action dispatch and automation history; simulate (script
 * source only) is gone. Legacy config sections, placed Script
 * dashboard widgets, runScript gestures and script/rule card
 * authors load inert or fail closed; on-disk scripts/automation
 * directories are never deleted by migration.
 */
class DikcizTranche097Test {

    private fun source(relative: String): String {
        val candidates = listOf(
            File("src/dikciz/$relative"),
            File("app/src/dikciz/$relative"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("$relative not found from ${File(".").absolutePath}")
        return file.readText()
    }

    private fun kotlin(name: String): String =
        source("kotlin/org/fossify/home/dikciz/$name")

    private fun exists(relative: String): Boolean =
        File("src/dikciz/$relative").exists() ||
            File("app/src/dikciz/$relative").exists()

    @Test
    fun scriptToolsAndCommandsAreGone() {
        val catalogue = DikcizMcpControlPlane.toolCatalogue()
        val tools = catalogue.getJSONArray("tools")
        assertEquals(196, tools.length()) // PA4: +frecency_find_act (196)
        val names = (0 until tools.length())
            .map { tools.getJSONObject(it).getString("name") }.toSet()
        for (tool in listOf(
            "frecency_script_manage",
            "frecency_script_authority",
            "frecency_script_logs",
            "frecency_automation_trigger",
            "frecency_automation_simulate",
        )) {
            assertFalse(tool, tool in names)
        }
        // History/event stay: they also record commands and
        // HTML-widget event dispatch.
        assertTrue("frecency_automation_history" in names)
        assertTrue("frecency_automation_history_event" in names)
        val cellTypes = DikcizCommandRegistry.CELLS.map { it.type }.toSet()
        for (type in listOf(
            "scriptManage", "scriptAuthorityManage", "scriptLogs",
            "automationTrigger", "automationSimulate",
        )) {
            assertFalse(type, type in cellTypes)
        }
    }

    @Test
    fun runtimeFilesAndSurfacesAreGone() {
        for (name in listOf(
            "DikcizLuaRuntime.kt",
            "DikcizJavaScriptRuntime.kt",
            "DikcizLuaScriptRunStatus.kt",
            "DikcizScriptFailureNotifier.kt",
        )) {
            assertFalse(name, exists("kotlin/org/fossify/home/dikciz/$name"))
        }
        val home = kotlin("DikcizHomeActivity.kt")
        assertFalse(home.contains("scriptDashboard"))
        assertFalse(home.contains("showScriptManager"))
        assertFalse(home.contains("script-logs"))
        val strings = source("res/values/strings.xml")
        assertFalse(strings.contains("dikciz_script_dashboard"))
        assertFalse(strings.contains("dikciz_settings_scripts"))
        val picker = kotlin("DikcizWidgetPickerCatalogue.kt")
        assertFalse(picker.contains("ScriptDashboard"))
        // NS-2 slim grandfather: Categories leaves the
        // picker catalogue (placed widgets keep working).
        assertFalse(picker.contains("NativeWidgetType.Categories"))
        // No script event handlers register at startup: the
        // foreground service derives sources from HTML widget
        // subscriptions only.
        val service = kotlin("DikcizAutomationService.kt")
        assertFalse(service.contains("configuration.scripts"))
        assertFalse(service.contains("configuration.automation"))
    }

    @Test
    fun bundledStarterSeedsNoScripts() {
        val bundled = JSONObject(source("assets/config.json"))
        assertFalse(bundled.has("scripts"))
        assertFalse(bundled.has("automation"))
    }

    @Test
    fun legacyConfigSectionsAreDroppedNotPreserved() {
        // parseConfiguration excludes the legacy namespaces from
        // rootNamespaces, so the next save drops them; the
        // expanded-tree directories are neither read nor deleted.
        val store = kotlin("HomeConfigStore.kt")
        assertTrue(store.contains("AUTOMATION_NAMESPACE_KEY,"))
        assertTrue(store.contains("SCRIPTS_NAMESPACE_KEY,"))
        // P3b: legacy-root exclusion lives in
        // DikcizBackupV3.isLegacyIgnoredPath.
        assertTrue(
            DikcizBackupV3.isLegacyIgnoredPath("scripts/x.json"),
        )
        assertTrue(
            DikcizBackupV3.isLegacyIgnoredPath(
                "automation/x.json",
            ),
        )
    }

    @Test
    fun legacyGestureRunScriptLoadsInertAndPatchRejects() {
        val document = JSONObject(
            """{"version":1,"mappings":{"swipeDown":""" +
                """{"kind":"runScript","scriptId":"low-battery"}}}""",
        )
        val parsed = DikcizGesturesCodec.parse(document, "gestures")
        val mapping = parsed.mappings.getValue(DikcizGesture.SwipeDown)
        assertEquals(DikcizGestureActionKind.None, mapping.action.kind)
        try {
            DikcizGesturesCodec.applyPatch(
                DikcizGesturesConfiguration(),
                JSONObject(
                    """{"mappings":{"swipeDown":""" +
                        """{"kind":"runScript","scriptId":"x"}}}""",
                ),
                "gestures",
            )
            fail("runScript patch must be rejected")
        } catch (exception: HomeConfigException) {
            assertTrue(
                exception.message.orEmpty().contains("runScript"),
            )
        }
    }

    @Test
    fun scriptOnlyEventTypesAreGone() {
        assertNull(
            DikcizAutomationEventType.fromPersistedValue("manual"),
        )
        assertNull(
            DikcizAutomationEventType.fromPersistedValue("widgetChanged"),
        )
        // Widget custom events stay.
        assertEquals(
            DikcizAutomationEventType.Custom,
            DikcizAutomationEventType.fromPersistedValue("custom"),
        )
    }

    @Test
    fun legacyCardAuthorsFailClosed() {
        for (label in listOf("script:s1", "rule:s1")) {
            val author = DikcizBridges.cardAuthorActor(label, null)
            assertFalse(label, author.effective.isOwner)
            assertFalse(
                label, DikcizActorPipeline.mayOpenMuse(author),
            )
        }
    }
}
