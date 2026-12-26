package org.fossify.home.dikciz

import java.io.File
import org.fossify.home.BuildConfig
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * FT-5 (PLAN.md v2 B1/B4/B6/B8b): cold-reachability wiring in
 * DikcizHomeActivity. The activity needs Android, so lifecycle
 * wiring is pinned structurally over its source (same precedent
 * as DikcizSettingsDiagnosticsTest.settingsCallSites...), while
 * diagnostics descriptions/projection and BuildConfig are
 * asserted behaviorally on the real objects.
 */
class DikcizColdReachabilityIntegrationTest {

    private fun activitySource(name: String = "DikcizHomeActivity.kt"): String {
        val relative = "src/dikciz/kotlin/org/fossify/home/dikciz/" + name
        var dir: File? = File(System.getProperty("user.dir"))
        var source: File? = null
        while (dir != null && source == null) {
            source = listOf(
                File(dir, relative),
                File(dir, "app/$relative"),
            ).firstOrNull { it.isFile }
            dir = dir.parentFile
        }
        assertTrue("$name not found", source != null)
        return source!!.readText()
    }

    private fun occurrences(text: String, needle: String): Int =
        text.split(needle).size - 1

    @Test
    fun diagnosticsDescriptionsNameNewFields() {
        val definitions = DikcizDiagnosticsCommands.DEFINITIONS
            .associateBy { it.type }
        val tsnet = definitions
            .getValue(DikcizDiagnosticsCommands.TYPE_TSNET_STATUS)
            .description
        for (field in listOf(
            "runtimeState",
            "consecutiveStartFailures",
            "nextRetryAtElapsedMs",
            "retryBlocked",
        )) {
            assertTrue("tsnetStatus description missing $field", field in tsnet)
        }
        val listener = definitions
            .getValue(DikcizDiagnosticsCommands.TYPE_LISTENER_STATUS)
            .description
        assertTrue(
            "listenerStatus description missing tsnetSplitBrain",
            "tsnetSplitBrain" in listener,
        )
    }

    @Test
    fun tsnetProjectionCarriesSupervisorFields() {
        val projection = DikcizDiagnosticsCommands.tsnetProjection(
            enabled = true, hostname = "frecency", tags = "tag:frecency",
            enrolled = true, compiledIn = true, supportedAbi = true,
            goStatus = JSONObject().put("running", false),
            lastStartError = "boom", lastStartErrorAt = 1L,
            includeLogs = false,
            runtimeState = "FAILED",
            consecutiveStartFailures = 3,
            nextRetryAtElapsedMs = 123_456L,
            retryBlocked = true,
        )
        assertEquals("FAILED", projection.optString("runtimeState"))
        assertEquals(3, projection.optInt("consecutiveStartFailures"))
        assertEquals(123_456L, projection.optLong("nextRetryAtElapsedMs"))
        assertTrue(projection.optBoolean("retryBlocked"))
        // Defaults keep pre-FT-5 callers additive-safe.
        val defaulted = DikcizDiagnosticsCommands.tsnetProjection(
            true, "frecency", "tag:frecency", true, true, true,
            null, null, null, includeLogs = false,
        )
        assertEquals("IDLE", defaulted.optString("runtimeState"))
        assertEquals(0, defaulted.optInt("consecutiveStartFailures"))
        assertTrue(defaulted.isNull("nextRetryAtElapsedMs"))
        assertFalse(defaulted.optBoolean("retryBlocked"))
    }

    @Test
    fun buildConfigVersionNameIsRealReleaseVersion() {
        // dikciz flavor versionName comes from the repo VERSION
        // file; it must never be blank or the MCP "1.0.0"
        // fallback the control plane used before FT-5.
        assertTrue(
            "VERSION_NAME=${BuildConfig.VERSION_NAME}",
            BuildConfig.VERSION_NAME.matches(Regex("""\d+\.\d+\.\d+""")),
        )
        assertFalse(BuildConfig.VERSION_NAME == "1.0.0")
        val text = activitySource()
        assertTrue(
            "serverVersion = BuildConfig.VERSION_NAME" in text,
        )
    }

    @Test
    fun onDestroyIdentityGuardsCallbackAndTsnetStop() {
        val text = activitySource()
        assertTrue(
            "DikcizRemoteAccessAuth.restartCallback ===" in text,
        )
        assertTrue("authRestartCallback = null" in text)
        assertEquals(
            1,
            occurrences(
                text,
                "DikcizTsnetNode.stopAsync(" +
                    "ownerToken = automationInstanceID)",
            ),
        )
        assertTrue("controlConfigurationPollScheduled = false" in text)
    }

    @Test
    fun allTsnetStartsGoThroughManagedHelperWithAppliedPorts() {
        val text = activitySource()
        // Exactly one direct startAsync in the activity: inside
        // startTsnetManaged. Every other caller (control-plane
        // start, dock/tsnetSet via startTsnetNode, enrollment,
        // supervisor retry) goes through it.
        assertEquals(1, occurrences(text, "DikcizTsnetNode.startAsync("))
        assertTrue(
            "val ports = appliedControlPorts ?: controlPorts.status()" in
                text,
        )
        assertTrue("ownerToken = automationInstanceID" in text)
        // Explicit-enable wrapper resets the block, then delegates.
        val wrapper = text.substringAfter(
            "fun startTsnetNode() {",
        ).take(200)
        assertTrue("resetNonTransientBlock()" in wrapper)
        assertTrue("startTsnetManaged()" in wrapper)
    }

    @Test
    fun cancelledStartIsSupersededNotFailure() {
        val text = activitySource()
        // FT-2 fix loop: "cancelled" must not feed onStartFailed
        // (transient backoff) or the failure log.
        assertTrue("error == \"cancelled\" -> Unit" in text)
        assertTrue("tsnetSupervisor.onStartSucceeded()" in text)
        assertTrue("tsnetSupervisor.onStartFailed(" in text)
    }

    @Test
    fun pollGuardFingerprintSkipAndFreshWatchdogReads() {
        val text = activitySource()
        assertTrue("if (!controlConfigurationPollScheduled)" in text)
        assertTrue("controlConfigurationPollScheduled = true" in text)
        // Fingerprint skipped without shared-storage access.
        assertTrue(
            "!homeConfigStore.hasSharedStorageAccess()" in text,
        )
        // Watchdog re-reads fresh state every tick.
        val watchdog = text.substringAfter(
            "private fun evaluateTsnetWatchdog()",
        ).take(3_000)
        for (fresh in listOf(
            "DikcizTsnetNode.config(this)",
            "DikcizTsnetNode.isEnrolled(this)",
            "remoteAccessAuth.status()",
            "DikcizTsnetNode.runtimeStateSnapshot()",
            "mcpControlPlane.isListening()",
            "automationControlPlane.isListening()",
            "DikcizLifecycleHealth.degraded",
            "splitBrainDetected",
            "REASON_TSNET_MCP_BACKEND_DEAD",
            "startTsnetManaged()",
        )) {
            assertTrue("evaluateTsnetWatchdog missing $fresh", fresh in watchdog)
        }
        // Network-change re-arm runs before the loopback return.
        val network = text.substringAfter(
            "private fun onLifecycleNetworkChanged()",
        ).take(1_500)
        assertTrue(
            network.indexOf("onNetworkChanged(") in
                0 until network.indexOf("isLoopback("),
        )
    }

    @Test
    fun mcpRecoveryDialogIsThreeChoiceAndHealthyPauseUnchanged() {
        val text = activitySource()
        assertTrue("DikcizToggleLogic.mcpNeedsRecovery(" in text)
        assertTrue(".setTitle(R.string.dikciz_mcp_issue_title)" in text)
        assertTrue(
            ".setPositiveButton(R.string.dikciz_mcp_restart)" in text,
        )
        assertTrue("controller.restartMcpListeners()" in text)
        assertTrue(".setNeutralButton(R.string.dikciz_mcp_pause)" in text)
        assertTrue(".setNegativeButton(R.string.dikciz_dialog_cancel, null)" in text)
        // Healthy enabled MCP keeps the exact pause confirm.
        assertTrue("R.string.dikciz_mcp_pause_title" in text)
    }

    @Test
    fun diagnosticsDocumentsAndOverviewCarryNewFields() {
        val text = activitySource("DiagnosticsScreens.kt")
        for (field in listOf(
            "\"runtimeState\"",
            "\"consecutiveStartFailures\"",
            "\"nextRetryAtElapsedMs\"",
            "\"retryBlocked\"",
            "\"tsnetSplitBrain\"",
        )) {
            assertTrue("activity missing diagnostic $field", field in text)
        }
        assertTrue("tsnet split-brain: " in text)
        assertTrue("runtime state: " in text)
    }

    @Test
    fun deadPlaybooksSemanticIsAbsent() {
        assertFalse("SEMANTIC_SETTINGS_PLAYBOOKS" in activitySource())
        assertFalse("settings:playbooks" in activitySource())
    }
}
