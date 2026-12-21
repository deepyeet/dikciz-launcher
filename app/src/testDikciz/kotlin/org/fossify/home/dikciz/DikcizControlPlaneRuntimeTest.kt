package org.fossify.home.dikciz

import java.io.File
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * T3-1 (PLAN-REMAINDER v4 B12): process-scoped runtime core —
 * headless allowlist, identity-guarded UI delegate, 7-case
 * stop-rule table, fail-closed safe mode/storage, runtime vs UI
 * instance identity. Android lifecycle wiring (recreation, sticky
 * FGS, notification Stop, handoff) is device-owed; the wiring is
 * pinned structurally over source here, same precedent as
 * DikcizColdReachabilityIntegrationTest.
 */
class DikcizControlPlaneRuntimeTest {

    private class FakeDelegate(
        override val uiInstanceId: String,
    ) : DikcizControlPlaneRuntime.UiDelegate {
        var executed = mutableListOf<String>()
        override fun snapshot(): JSONObject =
            JSONObject().put("ui", uiInstanceId)
        override fun executeCommand(
            command: DikcizAutomationCommand,
        ): JSONObject {
            executed += command.type
            return JSONObject().put("ok", true)
        }
        override fun responseSentUi(
            commandType: String,
            result: JSONObject,
        ) = Unit
        override fun configurationAvailable(): Boolean = true
        override fun isActivityStartedUi(): Boolean = true
        override fun onKeepaliveDisabledUi() = Unit
        override fun onControlPlaneServiceStartedUi() = Unit
        override fun onNetworkChangedUi() = Unit
        override fun scheduleControlConfigurationRefreshUi() = Unit
        override fun healControlPlanesUi(reason: String) = Unit
        override fun startControlPlanesUi() = Unit
        override fun restartControlPlanesUi() = Unit
    }

    @Before
    fun setUp() {
        DikcizControlPlaneRuntime.resetCoreForTest()
        DikcizRuntimeState.safeMode = null
        DikcizRuntimeState.instanceId = null
    }

    @After
    fun tearDown() {
        DikcizControlPlaneRuntime.resetCoreForTest()
        DikcizRuntimeState.safeMode = null
        DikcizRuntimeState.instanceId = null
    }

    private fun command(type: String): DikcizAutomationCommand =
        DikcizAutomationCommand(type, JSONObject())

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir"))
        while (dir != null) {
            val candidate = listOf(
                File(dir, relative),
                File(dir, "app/$relative"),
            ).firstOrNull { it.isFile }
            if (candidate != null) return candidate.readText()
            dir = dir.parentFile
        }
        fail("source not found: $relative")
        return ""
    }

    @Test
    fun headlessAllowlistIsExactlyTheEnumeratedSet() {
        val expected = setOf(
            "controlStatus", "tsnetStatus", "listenerStatus",
            "listenerHeal", "listenerKeepaliveGet",
            "listenerKeepaliveSet", "launcherLogsTail", "crashLogs",
            "diagnosticsBundle", "lifecycleStatus", "deviceInfo",
            "deviceState", "resourceUsage", "remoteAuthStatus",
            "remoteAuthEnable", "remoteAuthDisable", "remoteTokens",
            "tokenLifecycle", "fileList", "fileRead", "fileWrite",
            "fileMkdir", "shell", "shellSessionStart",
            "shellSessionRead", "shellSessionStop",
            "shellSessionForget", "shellSessionsList", "shellStream",
            "shellStreamStop", "termuxStatus", "termuxRun",
            "taskerStatus", "taskerRun", "taskerList", "taskerGet",
            "taskerExport", "taskerPut", "taskerDelete",
            "taskerImport", "jobStart", "jobStatus", "jobsList",
            "jobCancel", "activityRead", "activityConfigure",
            "activityCancel", "eventJournalStatus",
            "eventJournalRead", "eventJournalConfigure",
            "eventConsumerRead", "eventConsumerAck",
            "eventConsumerForget", "eventConsumersList",
            "capabilities", "batch",
        )
        assertEquals(
            expected,
            DikcizControlPlaneRuntime.HEADLESS_COMMAND_TYPES,
        )
        // UI/layout/config/phone-only surfaces are not headless.
        for (ui in listOf(
            "snapshot", "tap", "configReplace", "restart",
            "launcherHandoff", "accessibilitySnapshot",
            "notificationsList", "dndSet", "tsnetSet",
            "controlPortsSet", "policyConfirm", "sequence",
            "verifiedAction", "waitFor", "screenshot",
            "displayScreenshot", "intent", "launchApp",
        )) {
            assertFalse(
                "$ui must not be headless",
                ui in DikcizControlPlaneRuntime.HEADLESS_COMMAND_TYPES,
            )
        }
    }

    @Test
    fun detachedUiCommandFailsFastHeadlessPassesGate() {
        DikcizControlPlaneRuntime.publishSafeMode(false)
        assertFalse(DikcizControlPlaneRuntime.uiAttached)
        val started = System.nanoTime()
        try {
            DikcizControlPlaneRuntime.requireExecutable(
                command("snapshot"), storageAvailable = true,
            )
            fail("snapshot must fail detached")
        } catch (exception: DikcizAutomationRequestException) {
            assertEquals(
                "launcher_ui_unavailable", exception.code,
            )
            assertEquals(
                DikcizControlPlaneRuntime.ERROR_UI_UNAVAILABLE,
                exception.code,
            )
        }
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertTrue("fail fast, was ${elapsedMs}ms", elapsedMs < 100)
        // Headless commands pass the gate detached.
        for (type in listOf(
            "controlStatus", "deviceInfo", "shell", "fileRead",
            "taskerRun", "jobStatus", "capabilities", "batch",
        )) {
            DikcizControlPlaneRuntime.requireExecutable(
                command(type), storageAvailable = true,
            )
        }
        // Snapshot with no delegate is the same typed failure.
        try {
            DikcizControlPlaneRuntime.snapshot()
            fail("snapshot() must fail detached")
        } catch (exception: DikcizAutomationRequestException) {
            assertEquals("launcher_ui_unavailable", exception.code)
        }
        // Detached UI commands do not hop to the main thread.
        assertFalse(
            DikcizControlPlaneRuntime.requiresMainThread(
                command("snapshot"),
            ),
        )
    }

    @Test
    fun attachBThenDetachAKeepsBAttached() {
        val a = FakeDelegate("ui-a")
        val b = FakeDelegate("ui-b")
        DikcizControlPlaneRuntime.attachUiDelegate(a)
        assertEquals("ui-a", DikcizControlPlaneRuntime.uiInstanceId)
        DikcizControlPlaneRuntime.attachUiDelegate(b)
        assertFalse(DikcizControlPlaneRuntime.detachUiDelegate("ui-a"))
        assertTrue(DikcizControlPlaneRuntime.uiAttached)
        assertEquals("ui-b", DikcizControlPlaneRuntime.uiInstanceId)
        assertTrue(
            DikcizControlPlaneRuntime.isCurrentDelegate("ui-b"),
        )
        assertTrue(DikcizControlPlaneRuntime.detachUiDelegate("ui-b"))
        assertFalse(DikcizControlPlaneRuntime.uiAttached)
        assertEquals(null, DikcizControlPlaneRuntime.uiInstanceId)
    }

    @Test
    fun attachedDelegateExecutesAndSnapshots() {
        DikcizControlPlaneRuntime.publishSafeMode(false)
        val delegate = FakeDelegate("ui-a")
        DikcizControlPlaneRuntime.attachUiDelegate(delegate)
        val result = DikcizControlPlaneRuntime.execute(
            command("snapshot"),
        )
        assertTrue(result.optBoolean("ok"))
        assertEquals(listOf("snapshot"), delegate.executed)
        assertEquals(
            "ui-a",
            DikcizControlPlaneRuntime.snapshot().optString("ui"),
        )
    }

    @Test
    fun safeModeFailsClosedUntilPublished() {
        // Default before any activity publishes its intent.
        assertTrue(DikcizControlPlaneRuntime.safeMode)
        // Non-recovery headless command refused in safe mode.
        try {
            DikcizControlPlaneRuntime.requireExecutable(
                command("shell"), storageAvailable = true,
            )
            fail("shell must be refused in safe mode")
        } catch (exception: DikcizAutomationRequestException) {
            assertTrue(
                exception.message.orEmpty().contains("safe mode"),
            )
        }
        // Recovery reads still pass detached in safe mode.
        DikcizControlPlaneRuntime.requireExecutable(
            command("controlStatus"), storageAvailable = true,
        )
        DikcizControlPlaneRuntime.requireExecutable(
            command("deviceInfo"), storageAvailable = true,
        )
        // Publishing normal mode mirrors to RuntimeState and
        // opens the gate.
        DikcizControlPlaneRuntime.publishSafeMode(false)
        assertFalse(DikcizControlPlaneRuntime.safeMode)
        assertEquals(false, DikcizRuntimeState.safeMode)
        DikcizControlPlaneRuntime.requireExecutable(
            command("shell"), storageAvailable = true,
        )
        // Restart into safe mode closes it again.
        DikcizControlPlaneRuntime.publishSafeMode(true)
        assertEquals(true, DikcizRuntimeState.safeMode)
        try {
            DikcizControlPlaneRuntime.requireExecutable(
                command("fileWrite"), storageAvailable = true,
            )
            fail("fileWrite must be refused in safe mode")
        } catch (exception: DikcizAutomationRequestException) {
            assertTrue(
                exception.message.orEmpty().contains("safe mode"),
            )
        }
    }

    /**
     * Review B1: while the last-good fallback is active the
     * automation gate admits reads and benign navigation only;
     * config/file/settings/backup mutations and shell refuse,
     * even attached and in normal (non-safe) mode.
     */
    @Test
    fun lastGoodFallbackGateAdmitsReadsAndNavigationOnly() {
        DikcizControlPlaneRuntime.publishSafeMode(false)
        DikcizControlPlaneRuntime.attachUiDelegate(FakeDelegate("ui"))
        DikcizLastGoodGuard.setActive(true)
        try {
            for (type in listOf(
                "configReplace", "configSeed", "reset", "fileWrite",
                "shell", "backupRestore", "chromeSet", "longPress",
                "setText", "widgetManage",
            )) {
                try {
                    DikcizControlPlaneRuntime.requireExecutable(
                        command(type), storageAvailable = true,
                    )
                    fail("$type must be refused on the last-good home")
                } catch (
                    exception: DikcizAutomationRequestException
                ) {
                    assertTrue(
                        exception.message.orEmpty()
                            .contains("read-only"),
                    )
                }
            }
            // Reads and benign navigation/launch/restart pass.
            for (type in listOf(
                "configGet", "controlStatus", "tap", "selectPage",
                "scrollBy", "launchApp", "restart",
            )) {
                DikcizControlPlaneRuntime.requireExecutable(
                    command(type), storageAvailable = true,
                )
            }
        } finally {
            DikcizLastGoodGuard.setActive(false)
        }
        // Clearing the guard reopens mutations.
        DikcizControlPlaneRuntime.requireExecutable(
            command("configReplace"), storageAvailable = true,
        )
    }

    @Test
    fun storageGateFailsClosed() {
        DikcizControlPlaneRuntime.publishSafeMode(false)
        // Storage-access types pass without storage; config
        // mutation does not, even attached.
        DikcizControlPlaneRuntime.attachUiDelegate(FakeDelegate("ui"))
        DikcizControlPlaneRuntime.requireExecutable(
            command("deviceInfo"), storageAvailable = false,
        )
        try {
            DikcizControlPlaneRuntime.requireExecutable(
                command("configReplace"), storageAvailable = false,
            )
            fail("configReplace must fail without storage")
        } catch (exception: DikcizAutomationRequestException) {
            assertTrue(
                exception.message.orEmpty()
                    .contains("configuration is unavailable"),
            )
        }
        DikcizControlPlaneRuntime.requireExecutable(
            command("configReplace"), storageAvailable = true,
        )
    }

    @Test
    fun stopRuleTableAllSevenCases() {
        val runtime = DikcizControlPlaneRuntime
        // 1. UI destroyed: keep when keepalive + default Home,
        //    detach only; recreation keeps regardless; permanent
        //    destroy with keepalive off stops cleanly.
        assertTrue(
            runtime.stopDecision(
                DikcizControlPlaneRuntime.StopEvent.UiDestroyed,
                uiAttached = false, keepaliveEnabled = true,
                stopOptOutLatched = false, isDefaultHome = true,
            ).keepRunning,
        )
        assertTrue(
            runtime.stopDecision(
                DikcizControlPlaneRuntime.StopEvent.UiDestroyed,
                uiAttached = false, keepaliveEnabled = false,
                stopOptOutLatched = false, isDefaultHome = true,
                recreating = true,
            ).keepRunning,
        )
        assertTrue(
            runtime.stopDecision(
                DikcizControlPlaneRuntime.StopEvent.UiDestroyed,
                uiAttached = true, keepaliveEnabled = false,
                stopOptOutLatched = true, isDefaultHome = false,
            ).keepRunning,
        )
        val permanent = runtime.stopDecision(
            DikcizControlPlaneRuntime.StopEvent.UiDestroyed,
            uiAttached = false, keepaliveEnabled = false,
            stopOptOutLatched = false, isDefaultHome = true,
        )
        assertTrue(permanent.stopListeners)
        assertTrue(permanent.stopTsnet)
        assertTrue(permanent.stopFgs)
        val latched = runtime.stopDecision(
            DikcizControlPlaneRuntime.StopEvent.UiDestroyed,
            uiAttached = false, keepaliveEnabled = true,
            stopOptOutLatched = true, isDefaultHome = true,
        )
        assertTrue(latched.stopListeners)
        val notDefault = runtime.stopDecision(
            DikcizControlPlaneRuntime.StopEvent.UiDestroyed,
            uiAttached = false, keepaliveEnabled = true,
            stopOptOutLatched = false, isDefaultHome = false,
        )
        assertTrue(notDefault.stopListeners)

        // 2. Notification Stop / keepalive off: FGS + latch;
        //    listeners stop only when detached.
        val stopAttached = runtime.stopDecision(
            DikcizControlPlaneRuntime.StopEvent.KeepaliveDisabled,
            uiAttached = true, keepaliveEnabled = false,
            stopOptOutLatched = true, isDefaultHome = true,
        )
        assertFalse(stopAttached.stopListeners)
        assertFalse(stopAttached.stopTsnet)
        assertTrue(stopAttached.stopFgs)
        assertTrue(stopAttached.latchStopOptOut)
        val stopDetached = runtime.stopDecision(
            DikcizControlPlaneRuntime.StopEvent.KeepaliveDisabled,
            uiAttached = false, keepaliveEnabled = false,
            stopOptOutLatched = true, isDefaultHome = true,
        )
        assertTrue(stopDetached.stopListeners)
        assertTrue(stopDetached.stopTsnet)
        assertTrue(stopDetached.stopFgs)
        assertTrue(stopDetached.latchStopOptOut)

        // 3. Default-home loss while backgrounded/detached.
        val homeLost = runtime.stopDecision(
            DikcizControlPlaneRuntime.StopEvent
                .DefaultHomeLostBackgrounded,
            uiAttached = false, keepaliveEnabled = true,
            stopOptOutLatched = false, isDefaultHome = false,
        )
        assertTrue(homeLost.stopListeners)
        assertTrue(homeLost.stopTsnet)
        assertTrue(homeLost.stopFgs)

        // 4. Launcher handoff stops everything atomically.
        val handoff = runtime.stopDecision(
            DikcizControlPlaneRuntime.StopEvent.LauncherHandoff,
            uiAttached = true, keepaliveEnabled = true,
            stopOptOutLatched = false, isDefaultHome = true,
        )
        assertTrue(handoff.stopListeners)
        assertTrue(handoff.stopTsnet)
        assertTrue(handoff.stopFgs)
        assertTrue(handoff.stopAutomationService)

        // 5. Remote auth paused: tsnet stops, loopback restarts,
        //    FGS unchanged.
        val paused = runtime.stopDecision(
            DikcizControlPlaneRuntime.StopEvent.RemoteAuthPaused,
            uiAttached = false, keepaliveEnabled = true,
            stopOptOutLatched = false, isDefaultHome = true,
        )
        assertTrue(paused.stopTsnet)
        assertTrue(paused.restartListeners)
        assertFalse(paused.stopFgs)
        assertFalse(paused.stopListeners)

        // 6. FGS timeout: FGS stops; listeners stop only detached.
        val timeoutAttached = runtime.stopDecision(
            DikcizControlPlaneRuntime.StopEvent.FgsTimeout,
            uiAttached = true, keepaliveEnabled = true,
            stopOptOutLatched = false, isDefaultHome = true,
        )
        assertTrue(timeoutAttached.stopFgs)
        assertFalse(timeoutAttached.stopListeners)
        val timeoutDetached = runtime.stopDecision(
            DikcizControlPlaneRuntime.StopEvent.FgsTimeout,
            uiAttached = false, keepaliveEnabled = true,
            stopOptOutLatched = false, isDefaultHome = true,
        )
        assertTrue(timeoutDetached.stopFgs)
        assertTrue(timeoutDetached.stopListeners)
        assertTrue(timeoutDetached.stopTsnet)

        // 7. Restart: bump identity, recreate UI, keep FGS.
        val restart = runtime.stopDecision(
            DikcizControlPlaneRuntime.StopEvent.Restart,
            uiAttached = true, keepaliveEnabled = true,
            stopOptOutLatched = false, isDefaultHome = true,
        )
        assertTrue(restart.bumpRuntimeInstanceId)
        assertTrue(restart.recreateUi)
        assertTrue(restart.keepRunning)
    }

    @Test
    fun serviceStartRechecksKeepaliveLatchAndDefaultHome() {
        assertTrue(
            DikcizControlPlaneRuntime.serviceStartAllowed(
                keepaliveEnabled = true,
                stopOptOutLatched = false, isDefaultHome = true,
            ),
        )
        assertFalse(
            DikcizControlPlaneRuntime.serviceStartAllowed(
                keepaliveEnabled = false,
                stopOptOutLatched = false, isDefaultHome = true,
            ),
        )
        assertFalse(
            DikcizControlPlaneRuntime.serviceStartAllowed(
                keepaliveEnabled = true,
                stopOptOutLatched = true, isDefaultHome = true,
            ),
        )
        assertFalse(
            DikcizControlPlaneRuntime.serviceStartAllowed(
                keepaliveEnabled = true,
                stopOptOutLatched = false, isDefaultHome = false,
            ),
        )
    }

    @Test
    fun runtimeInstanceIdSeparateFromUiAndBumpsOnRestart() {
        val delegate = FakeDelegate("ui-a")
        DikcizControlPlaneRuntime.attachUiDelegate(delegate)
        val before = DikcizControlPlaneRuntime.runtimeInstanceId
        assertNotEquals(before, delegate.uiInstanceId)
        // Activity recreation (new delegate) keeps the runtime id.
        DikcizControlPlaneRuntime.attachUiDelegate(FakeDelegate("ui-b"))
        assertEquals(
            before, DikcizControlPlaneRuntime.runtimeInstanceId,
        )
        // Restart bumps it and mirrors to RuntimeState.
        val after = DikcizControlPlaneRuntime.bumpRuntimeInstanceId()
        assertNotEquals(before, after)
        assertEquals(after, DikcizRuntimeState.instanceId)
        assertEquals(
            "ui-b", DikcizControlPlaneRuntime.uiInstanceId,
        )
    }

    @Test
    fun applicationInitIsLazyAndServiceRoutesToRuntime() {
        val application = source(
            "src/dikciz/kotlin/org/fossify/home/dikciz/" +
                "DikcizApplication.kt",
        )
        assertTrue(
            "DikcizControlPlaneRuntime.init(this)" in application,
        )
        val runtime = source(
            "src/dikciz/kotlin/org/fossify/home/dikciz/" +
                "DikcizControlPlaneRuntime.kt",
        )
        // init constructs state only: no listener/tsnet/FGS start
        // inside the init body.
        val initBody = runtime
            .substringAfter("fun init(context: Context) {")
            .substringBefore("private fun attachLocalCommands()")
        for (forbidden in listOf(
            ".start(", "startAsync", "ensureStarted",
            "startForegroundService", "registerNetworkCallback",
        )) {
            assertFalse(
                "init must not contain $forbidden",
                forbidden in initBody,
            )
        }
        val service = source(
            "src/dikciz/kotlin/org/fossify/home/dikciz/" +
                "DikcizControlPlaneService.kt",
        )
        assertTrue("onKeepaliveDisabledFromService" in service)
        assertTrue("onFgsTimeout" in service)
        assertTrue("onControlPlaneServiceStarted" in service)
        assertTrue(
            "dikciz_control_service_text_detached" in service,
        )
        val activity = source(
            "src/dikciz/kotlin/org/fossify/home/dikciz/" +
                "DikcizHomeActivity.kt",
        )
        assertTrue("onUiDestroyed(" in activity)
        assertTrue("onUiAttached(" in activity)
        assertTrue(
            "DikcizControlPlaneRuntime.runtimeInstanceId" in activity,
        )
        // The activity no longer stops the planes unconditionally
        // in onDestroy.
        val onDestroy = activity
            .substringAfter("override fun onDestroy() {")
            .substringBefore("override fun onRequestPermissionsResult(")
        assertFalse("mcpControlPlane.stop()" in onDestroy)
        assertFalse("automationControlPlane.stop()" in onDestroy)
        assertTrue("decision.keepRunning" in onDestroy)
    }

    // ---- B-1/B-2 regression: destroy -> recreate transitions ----

    /** Simulates the dying activity's identity-guarded clears. */
    private fun clearProcessCallbacks() {
        DikcizRemoteAccessAuth.restartCallback = null
        DikcizLifecycle.healCallback = null
        DikcizAccessibilityDemandCoordinator.remoteDemandProvider =
            null
    }

    private fun assertProcessCallbacksInstalled() {
        assertSame(
            DikcizControlPlaneRuntime.authRestartCallback,
            DikcizRemoteAccessAuth.restartCallback,
        )
        assertSame(
            DikcizControlPlaneRuntime.healCallback,
            DikcizLifecycle.healCallback,
        )
        assertSame(
            DikcizControlPlaneRuntime.remoteDemandProvider,
            DikcizAccessibilityDemandCoordinator
                .remoteDemandProvider,
        )
    }

    private fun assertProcessCallbacksCleared() {
        assertNull(DikcizRemoteAccessAuth.restartCallback)
        assertNull(DikcizLifecycle.healCallback)
        assertNull(
            DikcizAccessibilityDemandCoordinator
                .remoteDemandProvider,
        )
    }

    @Test
    fun stopDecisionDestroyThenRecreateRestoresProcessCallbacks() {
        val runtime = DikcizControlPlaneRuntime
        // First Home in the process: attach installs callbacks.
        assertEquals(
            DikcizControlPlaneRuntime.StartDrive.NONE,
            runtime.onUiAttachedCore(FakeDelegate("ui-a")),
        )
        assertProcessCallbacksInstalled()
        // Keepalive off, permanent destroy: the activity
        // identity-clears all three callbacks and the stop-rule
        // table stops everything. Nothing re-registers them
        // while stopped/detached.
        clearProcessCallbacks()
        val destroyed = runtime.onUiDestroyedCore(
            uiInstanceId = "ui-a",
            recreating = false,
            keepaliveEnabled = false,
            stopOptOutLatched = false,
            isDefaultHome = true,
        )
        assertTrue(destroyed.decision.stopListeners)
        assertTrue(destroyed.decision.stopTsnet)
        assertEquals(
            DikcizControlPlaneRuntime.StartDrive.NONE,
            destroyed.startDrive,
        )
        assertFalse(runtime.uiAttached)
        assertProcessCallbacksCleared()
        // Reopen Home in the same process (init early-returns):
        // attach must restore auth-pause restart, listenerHeal
        // and accessibility remote demand.
        assertEquals(
            DikcizControlPlaneRuntime.StartDrive.NONE,
            runtime.onUiAttachedCore(FakeDelegate("ui-b")),
        )
        assertEquals("ui-b", runtime.uiInstanceId)
        assertProcessCallbacksInstalled()
    }

    @Test
    fun detachedRetryPendingThenAttachDrivesAttachedStart() {
        val runtime = DikcizControlPlaneRuntime
        // Detached bind failure scheduled the runtime retry;
        // the user opens Home before it fires. Attach consumes
        // the retry and drives the attached start path instead
        // of the activity start path returning on the flag and
        // the retry later no-oping because UI is attached.
        runtime.isControlPlaneStartRetryScheduled = true
        val drive = runtime.onUiAttachedCore(FakeDelegate("ui-a"))
        assertEquals(
            DikcizControlPlaneRuntime.StartDrive.ATTACHED,
            drive,
        )
        assertFalse(runtime.isControlPlaneStartRetryScheduled)
        assertProcessCallbacksInstalled()
    }

    @Test
    fun attachedRetryPendingThenKeepRunningDestroyDrivesDetached() {
        val runtime = DikcizControlPlaneRuntime
        runtime.onUiAttachedCore(FakeDelegate("ui-a"))
        // Attached bind failure scheduled the (now runtime-owned)
        // retry; Home is permanently destroyed with keepalive on
        // before it fires. The destroy transition consumes the
        // retry, restores the callbacks the dying activity
        // cleared, and drives the detached start — the headless
        // listeners must come up.
        runtime.isControlPlaneStartRetryScheduled = true
        clearProcessCallbacks()
        val destroyed = runtime.onUiDestroyedCore(
            uiInstanceId = "ui-a",
            recreating = false,
            keepaliveEnabled = true,
            stopOptOutLatched = false,
            isDefaultHome = true,
        )
        assertTrue(destroyed.decision.keepRunning)
        assertEquals(
            DikcizControlPlaneRuntime.StartDrive.DETACHED,
            destroyed.startDrive,
        )
        assertTrue(destroyed.retryConsumed)
        assertFalse(runtime.isControlPlaneStartRetryScheduled)
        assertFalse(runtime.uiAttached)
        assertProcessCallbacksInstalled()
    }

    @Test
    fun stopAndRecreatingDestroysConsumeRetryDriveNothing() {
        val runtime = DikcizControlPlaneRuntime
        // Stop-decision destroy with a retry pending: consumed,
        // nothing driven (the retry must not resurrect listeners
        // after the stop).
        runtime.onUiAttachedCore(FakeDelegate("ui-a"))
        runtime.isControlPlaneStartRetryScheduled = true
        clearProcessCallbacks()
        val stopped = runtime.onUiDestroyedCore(
            uiInstanceId = "ui-a",
            recreating = false,
            keepaliveEnabled = true,
            stopOptOutLatched = true,
            isDefaultHome = true,
        )
        assertTrue(stopped.decision.stopListeners)
        assertEquals(
            DikcizControlPlaneRuntime.StartDrive.NONE,
            stopped.startDrive,
        )
        assertTrue(stopped.retryConsumed)
        assertFalse(runtime.isControlPlaneStartRetryScheduled)

        // Recreating destroy with keepalive off: keep-running
        // only because a replacement is imminent, so no detached
        // start is driven against the opt-out; the replacement
        // attach restores callbacks and its own start path runs
        // (no retry left to consume).
        runtime.onUiAttachedCore(FakeDelegate("ui-b"))
        runtime.isControlPlaneStartRetryScheduled = true
        clearProcessCallbacks()
        val recreating = runtime.onUiDestroyedCore(
            uiInstanceId = "ui-b",
            recreating = true,
            keepaliveEnabled = false,
            stopOptOutLatched = false,
            isDefaultHome = true,
        )
        assertTrue(recreating.decision.keepRunning)
        assertEquals(
            DikcizControlPlaneRuntime.StartDrive.NONE,
            recreating.startDrive,
        )
        assertTrue(recreating.retryConsumed)
        assertFalse(runtime.isControlPlaneStartRetryScheduled)
        assertEquals(
            DikcizControlPlaneRuntime.StartDrive.NONE,
            runtime.onUiAttachedCore(FakeDelegate("ui-c")),
        )
        assertProcessCallbacksInstalled()
    }

    @Test
    fun staleDestroyDoesNotConsumeReplacementRetry() {
        val runtime = DikcizControlPlaneRuntime
        runtime.onUiAttachedCore(FakeDelegate("ui-a"))
        // Replacement attaches first; its era schedules a retry.
        // The stale instance's destroy must neither detach the
        // replacement nor consume its retry.
        runtime.onUiAttachedCore(FakeDelegate("ui-b"))
        runtime.isControlPlaneStartRetryScheduled = true
        val stale = runtime.onUiDestroyedCore(
            uiInstanceId = "ui-a",
            recreating = true,
            keepaliveEnabled = false,
            stopOptOutLatched = false,
            isDefaultHome = true,
        )
        assertTrue(stale.decision.keepRunning)
        assertEquals(
            DikcizControlPlaneRuntime.StartDrive.NONE,
            stale.startDrive,
        )
        assertFalse(stale.retryConsumed)
        assertTrue(runtime.isControlPlaneStartRetryScheduled)
        assertEquals("ui-b", runtime.uiInstanceId)
        assertProcessCallbacksInstalled()
    }

    @Test
    fun singleRuntimeRetryRunnableWiring() {
        val runtime = source(
            "src/dikciz/kotlin/org/fossify/home/dikciz/" +
                "DikcizControlPlaneRuntime.kt",
        )
        // Attach restores callbacks via the core transition and
        // drives the attached start when a retry was pending.
        val onUiAttached = runtime
            .substringAfter(
                "fun onUiAttached(delegate: UiDelegate",
            )
            .substringBefore("fun onUiDestroyed(")
        assertTrue("onUiAttachedCore(delegate)" in onUiAttached)
        assertTrue("StartDrive.ATTACHED" in onUiAttached)
        assertTrue("delegate.startControlPlanesUi()" in onUiAttached)
        // Destroy goes through the core transition and re-drives
        // the detached start behind the stop-rule guard.
        val onUiDestroyed = runtime
            .substringAfter("fun onUiDestroyed(")
            .substringBefore("private fun registerProcessCallbacks()")
        assertTrue("onUiDestroyedCore(" in onUiDestroyed)
        assertTrue("StartDrive.DETACHED" in onUiDestroyed)
        assertTrue("detachedStartAllowed()" in onUiDestroyed)
        // One retry runnable routes by attach state at fire time.
        val retry = runtime
            .substringAfter("private val retryStartRunnable")
            .substringBefore("fun scheduleControlPlaneStartRetry()")
        assertTrue("delegate.startControlPlanesUi()" in retry)
        assertTrue("detachedStartAllowed()" in retry)
        assertTrue("startControlPlanes()" in retry)
        // The activity has no second retry runnable/flag writer:
        // it schedules/cancels through the runtime only, and
        // onDestroy no longer removes a retry runnable.
        val activity = source(
            "src/dikciz/kotlin/org/fossify/home/dikciz/" +
                "DikcizHomeActivity.kt",
        )
        assertFalse("retryControlPlaneStartRunnable" in activity)
        assertTrue(
            "DikcizControlPlaneRuntime" +
                ".scheduleControlPlaneStartRetry()" in activity,
        )
        assertTrue(
            "DikcizControlPlaneRuntime" +
                ".cancelControlPlaneStartRetry()" in activity,
        )
        val onDestroy = activity
            .substringAfter("override fun onDestroy() {")
            .substringBefore("override fun onRequestPermissionsResult(")
        assertFalse("removeCallbacks(retry" in onDestroy)
    }
}
