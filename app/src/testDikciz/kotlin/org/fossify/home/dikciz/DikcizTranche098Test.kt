package org.fossify.home.dikciz

import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 0.98.0 tranche T-A regressions: Tasker becomes a general
 * bridge like Shizuku. The per-task allowlist, HMAC secret and
 * rotation, replay nonces, Locale plugin mappings and inbound
 * Tasker-to-Frecency events are removed; the phone-only gate
 * (Bridges settings or the Tasker chrome tile) is the control.
 * taskerRun runs any named task with typed variables and an
 * honest submitted outcome; taskerStatus is new and read-only.
 * Old bridges documents load with facade fields dropped and
 * secrets never re-saved; previously allowlisted names surface
 * once as a migration notice. Audit carries task and variable
 * names, never values.
 */
class DikcizTranche098Test {

    @After
    fun tearDown() {
        DikcizBridges.resetForTest()
        DikcizBridgeCommands.resetTaskerRunForTest()
    }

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
    fun catalogueGainsTaskerStatusOnly() {
        val tools = DikcizMcpControlPlane.toolCatalogue()
            .getJSONArray("tools")
        assertEquals(196, tools.length()) // PA4: +frecency_find_act (196)
        val names = (0 until tools.length())
            .map { tools.getJSONObject(it).getString("name") }.toSet()
        assertTrue("frecency_tasker_run" in names)
        assertTrue("frecency_tasker_status" in names)
        val cell = DikcizCommandRegistry.CELLS
            .single { it.type == "taskerStatus" }
        assertEquals("BRIDGE.tasker", cell.bucket)
        assertTrue(cell.readOnly)
        assertFalse(cell.widgetAllowed)
    }

    @Test
    fun migrationDropsSecretsAndSurfacesLegacyNames() {
        val old = JSONObject(
            """
            {
              "version": 1,
              "tasker": {"enabled": true, "epoch": 42,
                         "reaffirmedHolders": []},
              "taskerInboundEnabled": true,
              "taskerTasks": ["Doorbell", "Lights"],
              "taskerSecret": "deadbeefsecret",
              "taskerSecretRotatedAt": 123,
              "taskerPreviousSecret": "oldsecret",
              "taskerPreviousSecretUntil": 456,
              "pluginMappings": [{"id": "plugin-x",
                "eventName": "tasker.door",
                "variables": {}, "secretDigest": "abc",
                "createdAt": 1}],
              "replayNonces": [{"nonce": "n1234567890123456",
                                "seenAt": 1}]
            }
            """.trimIndent(),
        )
        val parsed = DikcizBridges.parse(old)
        assertTrue(parsed.tasker.enabled)
        assertEquals(
            listOf("Doorbell", "Lights"),
            parsed.legacyTaskerAllowedTasks,
        )
        assertTrue(parsed.legacyTaskerInboundEnabled)
        // Next save writes the new shape: no facade fields, no
        // secrets, no migration notice.
        val saved = DikcizBridges.toDocument(parsed)
        for (key in listOf(
            "taskerInboundEnabled", "taskerTasks", "taskerSecret",
            "taskerSecretRotatedAt", "taskerPreviousSecret",
            "taskerPreviousSecretUntil", "pluginMappings",
            "replayNonces",
        )) {
            assertFalse(key, saved.has(key))
        }
        assertFalse(saved.toString().contains("deadbeefsecret"))
        assertFalse(saved.toString().contains("oldsecret"))
        // Re-parsing the saved document has no legacy notice.
        val reparsed = DikcizBridges.parse(saved)
        assertTrue(reparsed.legacyTaskerAllowedTasks.isEmpty())
        assertFalse(reparsed.legacyTaskerInboundEnabled)
    }

    @Test
    fun bridgesUpdateTaskerSectionIsEnabledOnly() {
        val snapshot = DikcizSettingsPolicy.StateSnapshot(
            bridgeEnabled = mapOf("tasker" to true),
        )
        fun classify(patch: JSONObject) =
            DikcizSettingsPolicy.classify(
                DikcizBridges.TYPE_UPDATE,
                JSONObject().put("patch", patch),
                snapshot,
            )
        // No-op enable is admin; a flip is enrolment (phone-only).
        assertEquals(
            DikcizSettingsPolicy.FieldClass.Admin,
            classify(
                JSONObject().put(
                    "tasker",
                    JSONObject().put("enabled", true),
                ),
            ),
        )
        assertEquals(
            DikcizSettingsPolicy.FieldClass.Enrolment,
            classify(
                JSONObject().put(
                    "tasker",
                    JSONObject().put("enabled", false),
                ),
            ),
        )
        // Removed facade fields are unknown, for every actor.
        for (field in listOf(
            "inboundEnabled", "allowedTasks", "rotateSecret",
            "revokePluginMappings",
        )) {
            assertEquals(
                field,
                DikcizSettingsPolicy.FieldClass.Unknown,
                classify(
                    JSONObject().put(
                        "tasker",
                        JSONObject().put(field, true),
                    ),
                ),
            )
        }
    }

    @Test
    fun gateOffRefusesTaskerRun() {
        DikcizBridges.resetForTest(DikcizBridges.State())
        try {
            DikcizBridges.requireBridge(
                DikcizActor.ownerUi("test"),
                DikcizBridges.BRIDGE_TASKER,
            )
            fail("gate-off bridge must refuse")
        } catch (exception: DikcizAutomationRequestException) {
            assertEquals(
                DikcizBridges.ERROR_DISABLED, exception.code,
            )
        }
    }

    @Test
    fun variablesMapTypedValuesAndParameters() {
        val request = JSONObject()
            .put("taskName", "Any Task At All")
            .put(
                "parameters",
                JSONArray(listOf("first", "second")),
            )
            .put(
                "variables",
                JSONObject()
                    .put("count", 3)
                    .put("ratio", 1.5)
                    .put("flag", true)
                    .put("label", "hello"),
            )
        DikcizBridgeCommands.validateTaskerRun(request)
        val (names, values, bare) =
            DikcizBridgeCommands.taskerVariableEntries(request)
        assertEquals(
            listOf(
                "%par1", "%par2", "%count", "%flag",
                "%label", "%ratio",
            ),
            names,
        )
        assertEquals(
            listOf("first", "second", "3", "true", "hello", "1.5"),
            values,
        )
        assertEquals(
            listOf("count", "flag", "label", "ratio"), bare,
        )
        // Non-scalar variable values are rejected.
        try {
            DikcizBridgeCommands.validateTaskerRun(
                JSONObject()
                    .put("taskName", "X")
                    .put(
                        "variables",
                        JSONObject().put(
                            "nested", JSONObject(),
                        ),
                    ),
            )
            fail("nested variable value must be rejected")
        } catch (expected: Exception) {
            // validation failure, any shape
        }
    }

    @Test
    fun statusIsHonestAboutExternalAccessAndProxy() {
        val status = DikcizBridgeCommands.taskerStatusJson(
            installedPackage = "net.dinglisch.android.tasker",
            versionName = "6.3.13",
            permissionGranted = true,
            gateEnabled = false,
            corrupt = false,
            lastRun = JSONObject.NULL,
        )
        assertTrue(status.getBoolean("installed"))
        assertEquals(
            "net.dinglisch.android.tasker",
            status.getString("package"),
        )
        assertEquals("6.3.13", status.getString("version"))
        assertTrue(status.getBoolean("runTasksPermission"))
        assertEquals("unknown", status.getString("externalAccess"))
        assertFalse(
            status.getString("externalAccessDetail")
                .contains("usually means"),
        )
        assertFalse(status.getBoolean("gateEnabled"))
        assertEquals(
            "not_configured",
            status.getJSONObject("proxy").getString("state"),
        )
        assertEquals(
            1821, status.getJSONObject("proxy").getInt("port"),
        )
        assertEquals("removed", status.getString("inbound"))
        val absent = DikcizBridgeCommands.taskerStatusJson(
            installedPackage = null,
            versionName = null,
            permissionGranted = false,
            gateEnabled = true,
            corrupt = false,
            lastRun = JSONObject.NULL,
        )
        assertFalse(absent.getBoolean("installed"))
        assertTrue(absent.isNull("package"))
    }

    @Test
    fun toggleStateMatrix() {
        fun on(
            enabled: Boolean,
            corrupt: Boolean = false,
            installed: Boolean = true,
            permission: Boolean = true,
        ) = DikcizToggleLogic.taskerState(
            enabled, corrupt, installed, permission,
        )
        assertEquals(true, on(true).on)
        assertEquals(false, on(false).on)
        assertEquals(false, on(true, corrupt = true).on)
        assertEquals(false, on(true, installed = false).on)
        assertEquals(false, on(true, permission = false).on)
        assertTrue(
            on(true, installed = false).detail
                .contains("not installed"),
        )
        assertTrue(
            on(false).detail.contains("disabled"),
        )
        assertTrue(
            on(true, permission = false).detail
                .contains("permission not"),
        )
        assertTrue(
            on(true).detail.contains("unverifiable"),
        )
        // Picker-only: not seeded into existing layouts, not a
        // fresh default.
        assertFalse(
            DikcizDockToggle.Tasker in
                DikcizChromeConfiguration.BRIDGE_TOGGLES,
        )
        assertFalse(
            DikcizChromeConfiguration.DEFAULT_SHORTCUTS
                .any { it.toggle == DikcizDockToggle.Tasker },
        )
        assertEquals(
            DikcizDockToggle.Tasker,
            DikcizDockToggle.fromPersistedValue("tasker"),
        )
    }

    @Test
    fun auditProjectionHasNamesNotValues() {
        val request = JSONObject()
            .put("taskName", "Doorbell")
            .put(
                "variables",
                JSONObject().put("token_value", "s3cr3t-value"),
            )
            .put("parameters", JSONArray(listOf("param-secret")))
        val projection = DikcizAuditProjection.projection(
            "taskerRun", request,
        )
        val text = projection.toString()
        assertTrue(text.contains("Doorbell"))
        assertTrue(text.contains("token_value"))
        assertFalse(text.contains("s3cr3t-value"))
        assertFalse(text.contains("param-secret"))
    }

    @Test
    fun manifestHasNoTaskerInboundComponents() {
        val manifest = source("AndroidManifest.xml")
        assertFalse(manifest.contains("DikcizTaskerInboundReceiver"))
        assertFalse(manifest.contains("DikcizTaskerPluginEditActivity"))
        assertFalse(manifest.contains("DikcizTaskerPluginFireReceiver"))
        assertFalse(manifest.contains("TASKER_EVENT"))
        assertFalse(manifest.contains("twofortyfouram"))
        // Outbound permission and package visibility stay.
        assertTrue(
            manifest.contains(
                "net.dinglisch.android.tasker.PERMISSION_RUN_TASKS",
            ),
        )
        val components = source(
            "kotlin/org/fossify/home/dikciz/" +
                "DikcizBridgeComponents.kt",
        )
        assertFalse(components.contains("DikcizTaskerInboundReceiver"))
        assertFalse(components.contains("PluginFire"))
        // Other bridges' components are preserved.
        assertTrue(components.contains("DikcizShareActivity"))
        assertTrue(components.contains("DikcizTermuxResultReceiver"))
    }
}
