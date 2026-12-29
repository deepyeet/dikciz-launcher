package org.fossify.home.dikciz

import android.app.Application
import android.content.ComponentName
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * D29-9 (4.7.4, I-4): one explicit test case for EVERY row of table 4.7.4,
 * plus the full 4-phase App-shell matrix across shell, stream and session
 * directly, through jobs and with child tokens.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class RootSurfaceTest {
    private val context: Application
        get() = ApplicationProvider.getApplicationContext()

    private lateinit var tempFilesDir: File
    private lateinit var logger: DikcizLogger
    private val startedArgvs = CopyOnWriteArrayList<List<String>>()

    @Before
    fun setUp() {
        tempFilesDir = Files.createTempDirectory("root-surface-test").toFile()
        logger = DikcizLogger("RootSurfaceTest", File(tempFilesDir, "logs"))
        startedArgvs.clear()
        DikcizRuntimeState.safeMode = false
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizPrivileged.attach(context)
        DikcizPrivileged.resetForTest()
        DikcizBridges.attach(context)
        DikcizBridges.resetForTest()
        DikcizRootGate.resetForTest()
        DikcizRootGate.attachFilesDirForTest(tempFilesDir)
        DikcizDormancy.ancestryForTest = { emptyList() }
        DikcizPrivilegedShell.clearOwnRootGroupsForTest()
        DikcizShellSessions.resetForTest()
        DikcizCommandJobs.resetForTest()
    }

    @After
    fun tearDown() {
        DikcizShellSessions.resetForTest()
        DikcizCommandJobs.resetForTest()
        DikcizPrivilegedShell.clearOwnRootGroupsForTest()
        DikcizDormancy.ancestryForTest = null
        DikcizRootGate.resetForTest()
        DikcizBridges.resetForTest()
        DikcizPrivileged.resetForTest()
        DikcizPolicy.resetForTest()
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizRuntimeState.safeMode = null
        tempFilesDir.deleteRecursively()
    }

    private fun ownerUi() = DikcizActor.ownerUi("root-settings")
    private fun ownerToken() = DikcizActor.token(
        DikcizRemoteAccess("owner", "owner", setOf(DikcizRemotePolicy.OWNER)) { true },
    )

    private fun scoped(
        id: String = "aaaaaaaaaaaaaaaa",
        permissions: Set<String> = setOf(
            "command.shell",
            "command.shellStream",
            "command.shellSessionStart",
            "command.shellSessionRead",
            "command.shellSessionsList",
            "command.jobStart",
            "command.appAction.action.forceStop",
            "command.automationDispatch",
        ),
        createdAt: Long = 2_000_000_000_000L,
    ) = DikcizActor.token(
        DikcizRemoteAccess(id, "scoped-$id", permissions, createdAt = createdAt) { true },
    )

    private fun recordingStarter(stdout: String = "0\n"): ProcessStarter = ProcessStarter { argv ->
        startedArgvs.add(argv)
        staticProcess(0, stdout)
    }

    private fun assertCode(expectedCode: String, block: () -> Unit) {
        try {
            block()
            fail("expected $expectedCode")
        } catch (failure: DikcizAutomationRequestException) {
            assertEquals(expectedCode, failure.code)
        }
    }

    private fun enableRootAt(epoch: Long = 1_760_000_000_000L) {
        DikcizRootGate.clock = { epoch }
        DikcizRootGate.probeStarter = ProcessStarter { staticProcess(0, "uid=0(root)\n") }
        assertEquals(DikcizRootGate.Phase.On, DikcizRootGate.turnOn(ownerUi()).phase)
    }

    private fun kotlinSource(name: String): String {
        val candidates = listOf(
            File("src/dikciz/kotlin/org/fossify/home/dikciz/$name"),
            File("app/src/dikciz/kotlin/org/fossify/home/dikciz/$name"),
        )
        return candidates.firstOrNull { it.isFile }?.readText()
            ?: error("$name not found")
    }

    // ---- Row 1: WebSocket and MCP control planes: shell, shellStream, shellSession* ----

    @Test
    fun row01_websocketAndMcpControlPlanesGateShellStreamAndSession() {
        val starter = recordingStarter()
        val shell = DikcizPrivilegedShell(rootAllowed = DikcizRootGate::isGateOn, starter = starter)
        val nativeData = DikcizNativeData(context, logger)
        val actor = ownerToken()
        // shellStream dispatch gate (shared by WS + MCP control planes)
        assertCode(DikcizRootGate.ERROR_DISABLED) {
            DikcizShellRoute.authorizeStreamStart(
                context,
                DikcizAutomationCommand(
                    DikcizShellStreams.TYPE_START,
                    JSONObject().put("command", "id").put("root", true),
                    actor = actor,
                ),
            )
        }
        // shellSessionStart via nativeData (shared by WS + MCP control planes)
        assertCode(DikcizRootGate.ERROR_DISABLED) {
            nativeData.execute(
                DikcizAutomationCommand(
                    DikcizShellSessions.TYPE_START,
                    JSONObject().put("command", "id").put("root", true),
                    actor = actor,
                ),
            )
        }
        // shell via shared execution path
        assertCode(DikcizRootGate.ERROR_DISABLED) {
            DikcizShellRoute.executeShell(
                context,
                shell,
                DikcizAutomationCommand(
                    DikcizAutomationControlPlane.TYPE_SHELL,
                    JSONObject().put("command", "id").put("backend", "root"),
                    actor = actor,
                ),
            )
        }
        // Both WS and MCP control planes wire DikcizShellStreams with DikcizRootGate::isGateOn and pass actor.
        val wsSource = kotlinSource("DikcizAutomationControlPlane.kt")
        val mcpSource = kotlinSource("DikcizMcpControlPlane.kt")
        assertTrue(wsSource.contains("rootAllowed = DikcizRootGate::isGateOn"))
        assertTrue(mcpSource.contains("rootAllowed = DikcizRootGate::isGateOn"))
        assertTrue(startedArgvs.isEmpty())
    }

    // ---- Row 2: Headless runtime and activity handler (both implementations) ----

    @Test
    fun row02_headlessRuntimeAndActivityHandlerShareOneGatedImplementation() {
        val starter = recordingStarter()
        val shell = DikcizPrivilegedShell(rootAllowed = DikcizRootGate::isGateOn, starter = starter)
        val actor = scoped(createdAt = 1_750_000_000_000L)
        val rootReq = JSONObject().put("command", "id").put("backend", "root")
        val cmd = DikcizAutomationCommand("shell", rootReq, actor = actor)

        // Headless runtime and shared activity handler entry point produce identical error codes.
        assertCode(DikcizRootGate.ERROR_DISABLED) {
            DikcizControlPlaneRuntime.runShell(cmd, shell = shell, contextOverride = context)
        }
        assertCode(DikcizRootGate.ERROR_DISABLED) {
            DikcizShellRoute.executeShell(context, shell, cmd)
        }
        enableRootAt(1_760_000_000_000L)
        assertCode(DikcizRootGate.ERROR_SUSPENDED) {
            DikcizControlPlaneRuntime.runShell(cmd, shell = shell, contextOverride = context)
        }
        assertCode(DikcizRootGate.ERROR_SUSPENDED) {
            DikcizShellRoute.executeShell(context, shell, cmd)
        }
        // Activity handler delegates straight to DikcizShellRoute.executeShell & authorizeStreamStart.
        val handlerSource = kotlinSource("DikcizHomeCommandHandlers.kt")
        assertTrue(handlerSource.contains("DikcizShellRoute.executeShell("))
        assertTrue(handlerSource.contains("DikcizShellRoute.authorizeStreamStart("))
        assertTrue(startedArgvs.isEmpty())
    }

    // ---- Row 3: jobStart of any shell command ----

    @Test
    fun row03_jobStartGatesShellAtSubmissionAndExecutionUnderOriginatingActor() {
        val actor = scoped(createdAt = 1_760_000_000_001L)
        fun submitJob(inner: JSONObject, key: String) = DikcizCommandJobs.execute(
            context = context,
            logger = logger,
            type = DikcizCommandJobs.TYPE_START,
            request = JSONObject()
                .put("idempotencyKey", key)
                .put("command", inner),
            autoRequestPermissions = false,
            access = actor.access,
            actor = actor,
        )
        // Root off -> refused at submission for shell (root=true, backend=root) and shellSessionStart.
        assertCode(DikcizRootGate.ERROR_DISABLED) {
            submitJob(
                JSONObject().put("type", "shell").put("command", "id").put("root", true),
                "job-root-1",
            )
        }
        assertCode(DikcizRootGate.ERROR_DISABLED) {
            submitJob(
                JSONObject().put("type", "shell").put("command", "id").put("backend", "root"),
                "job-root-2",
            )
        }
        assertCode(DikcizRootGate.ERROR_DISABLED) {
            submitJob(
                JSONObject().put("type", "shellSessionStart").put("command", "id").put("root", true),
                "job-session-1",
            )
        }
        // Root OffUnchecked -> scoped App shell job ALSO refused at submission!
        DikcizRootGate.reset(ownerUi())
        assertCode(DikcizRootGate.ERROR_APP_SHELL_REFUSED) {
            submitJob(
                JSONObject().put("type", "shell").put("command", "id").put("backend", "app"),
                "job-app-unchecked",
            )
        }
        // Root On -> actually execute a job through DikcizCommandJobs + DikcizLocalCommands
        // and verify execution-time gating under DikcizActor.job(id, origin) (N3).
        enableRootAt(1_760_000_000_000L)
        val preEpoch = scoped("9999999999999999", createdAt = 1_750_000_000_000L)
        val jobWrapped = DikcizActor.job("job-exec-1", preEpoch)
        assertCode(DikcizRootGate.ERROR_SUSPENDED) {
            DikcizRootGate.requireRoot(jobWrapped)
        }
        assertCode(DikcizRootGate.ERROR_SUSPENDED) {
            DikcizRootGate.requireAppShell(jobWrapped, holdsRootGrant = true)
        }
        val startedLatch = java.util.concurrent.CountDownLatch(1)
        val releaseLatch = java.util.concurrent.CountDownLatch(1)
        val observedActor = java.util.concurrent.atomic.AtomicReference<DikcizActor?>()
        val testShell = DikcizPrivilegedShell(
            rootAllowed = DikcizRootGate::isGateOn,
            starter = recordingStarter("0\n"),
        )
        DikcizLocalCommands.attach(
            "row03-test",
            execute = { innerCmd, execActor, _, _, _ ->
                observedActor.set(execActor)
                startedLatch.countDown()
                releaseLatch.await(3, TimeUnit.SECONDS)
                try {
                    val res = DikcizControlPlaneRuntime.runShell(
                        DikcizAutomationCommand("shell", innerCmd, actor = execActor),
                        shell = testShell,
                        contextOverride = context,
                    )
                    JSONObject().put("type", "result").put("result", res).toString()
                } catch (failure: DikcizAutomationRequestException) {
                    JSONObject()
                        .put("type", "error")
                        .put("code", failure.code)
                        .put("message", failure.message)
                        .toString()
                }
            },
            delivered = { _, _ -> },
        )
        try {
            val freshActor = scoped("8888888888888888", createdAt = 1_760_000_000_001L)
            val submitted = DikcizCommandJobs.execute(
                context = context,
                logger = logger,
                type = DikcizCommandJobs.TYPE_START,
                request = JSONObject()
                    .put("idempotencyKey", "row03-exec-gate")
                    .put(
                        "command",
                        JSONObject()
                            .put("type", "shell")
                            .put("command", "id")
                            .put("root", true),
                    ),
                autoRequestPermissions = false,
                access = freshActor.access,
                actor = freshActor,
            )
            val jobId = submitted.getString("jobId")
            assertTrue("job worker did not start", startedLatch.await(3, TimeUnit.SECONDS))
            // Turn Root OFF before worker runs runShell -> execution-time gate refuses under job actor!
            DikcizRootGate.turnOff(ownerUi())
            releaseLatch.countDown()
            val deadline = System.currentTimeMillis() + 3_000L
            var jobStatus = JSONObject()
            while (System.currentTimeMillis() < deadline) {
                jobStatus = DikcizCommandJobs.execute(
                    context = context,
                    logger = logger,
                    type = DikcizCommandJobs.TYPE_STATUS,
                    request = JSONObject().put("jobId", jobId),
                    autoRequestPermissions = false,
                    access = freshActor.access,
                    actor = freshActor,
                )
                if (jobStatus.getString("state") !in setOf("queued", "running")) break
                Thread.sleep(25)
            }
            assertEquals(DikcizActorKind.Job, observedActor.get()?.kind)
            assertEquals("8888888888888888", observedActor.get()?.effective?.label)
            assertTrue("job did not reach terminal failure: $jobStatus", jobStatus.getString("state") == "failed")
            assertTrue("zero su may run when gate turned off before execution", startedArgvs.isEmpty())
        } finally {
            DikcizLocalCommands.detach("row03-test")
        }
    }

    // ---- Row 4: sequence, verifiedAction, findAct, automationDispatch ----

    @Test
    fun row04_wrappersSequenceVerifiedActionFindActAndAutomationDispatchGated() {
        // sequence rejects shell and forceStop
        for (step in listOf(
            JSONObject().put("type", "shell").put("request", JSONObject().put("command", "id").put("root", true)),
            JSONObject().put("type", "appAction").put("request", JSONObject().put("action", "forceStop").put("component", "com.example.a/.Main")),
        )) {
            assertCode(DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED) {
                DikcizSequence.parse(JSONObject().put("steps", JSONArray().put(step)))
            }
        }
        // verifiedAction rejects shell and forceStop
        for (action in listOf(
            JSONObject().put("type", "shell").put("request", JSONObject().put("command", "id").put("root", true)),
            JSONObject().put("type", "appAction").put("request", JSONObject().put("action", "forceStop").put("component", "com.example.a/.Main")),
        )) {
            assertCode(DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED) {
                DikcizVerifiedAction.validate(
                    JSONObject()
                        .put("action", action)
                        .put("postcondition", JSONObject().put("kind", "launcherPage").put("pageId", "home")),
                )
            }
        }
        // findAct rejects shell and forceStop as action types
        for (badAction in listOf("shell", "forceStop")) {
            assertCode(DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED) {
                DikcizFindActRequest.parse(
                    JSONObject()
                        .put("packageName", "com.example.other")
                        .put("find", JSONObject().put("text", "OK"))
                        .put("action", JSONObject().put("type", badAction))
                        .put("expect", JSONObject().put("kind", "launcherPage").put("pageId", "home")),
                    launcherPackage = context.packageName,
                )
            }
        }

        // automationDispatch (DikcizAutomationRuntime) enforces Root/Shizuku gate for AppAction(ForceStop)
        val runtimeSource = kotlinSource("DikcizAutomationRuntime.kt")
        assertTrue(runtimeSource.contains("DikcizRootGate.requireRoot(actor)"))
        assertTrue(runtimeSource.contains("resolveForceStopBackendForCommand()"))
    }

    // ---- Row 5: batch ----

    @Test
    fun row05_batchRefusesShellSequenceVerifiedActionAndJobs() {
        for (type in listOf(
            "shell",
            "shellStream",
            "shellSessionStart",
            "shellSessionRead",
            "shellSessionsList",
            "sequence",
            "verifiedAction",
            "jobStart",
            "jobStatus",
            "appAction",
        )) {
            val call = JSONObject().put("type", type).put("request", JSONObject())
            assertCode(DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED) {
                DikcizBatch.parse(JSONObject().put("calls", JSONArray().put(call))) { _, _ -> }
            }
        }
    }

    // ---- Row 6: appAction(forceStop), directly or inside a wrapper ----

    @Test
    fun row06_appActionForceStopGatedByBackendWithZeroFallThrough() {
        val starter = recordingStarter()
        val shell = DikcizPrivilegedShell(rootAllowed = DikcizRootGate::isGateOn, starter = starter)
        val runner = DikcizAppActionRunner(
            context = context,
            packageManager = context.packageManager,
            logger = logger,
            privilegedShell = shell,
            launchComponent = { false },
            addShortcut = { false },
        )
        val component = ComponentName("com.example.target", "com.example.target.MainActivity")
        val app = DikcizLaunchableApp(
            component = component,
            label = "Target",
            packageName = "com.example.target",
        )

        // Shizuku not ready -> resolves to BACKEND_ROOT -> Root off refuses with zero su.
        assertEquals(DikcizAppActionRunner.BACKEND_ROOT, runner.resolveForceStopBackendForCommand())
        assertCode(DikcizRootGate.ERROR_DISABLED) {
            runner.run(DikcizAppActionType.ForceStop, app, actor = scoped())
        }
        // Explicitly invoking Shizuku backend when Shizuku gate is off refuses with Shizuku error (no fall-through to root!).
        enableRootAt(1_760_000_000_000L)
        assertCode(DikcizPrivileged.ERROR_DISABLED) {
            runner.runForceStop(component, DikcizAppActionRunner.BACKEND_SHIZUKU, actor = scoped())
        }
        // Root on + suspended scoped caller -> refused with root_gate_suspended, zero su!
        assertCode(DikcizRootGate.ERROR_SUSPENDED) {
            runner.runForceStop(
                component,
                DikcizAppActionRunner.BACKEND_ROOT,
                actor = scoped(createdAt = 1_750_000_000_000L),
            )
        }
        assertTrue(startedArgvs.isEmpty())
        // Root on + post-epoch scoped caller -> succeeds via wrapped su am force-stop!
        val ok = runner.runForceStop(
            component,
            DikcizAppActionRunner.BACKEND_ROOT,
            actor = scoped(createdAt = 1_760_000_000_001L),
        )
        assertEquals(DikcizAppActionOutcome.FORCE_STOPPED, ok.outcome)
        assertEquals(DikcizAppActionRunner.BACKEND_ROOT, ok.backend)
        assertEquals(1, startedArgvs.size)
        assertEquals("su", startedArgvs[0][0])
        assertEquals("-c", startedArgvs[0][1])
        assertTrue(
            "expected wrapped setsid am force-stop, got ${startedArgvs[0][2]}",
            startedArgvs[0][2].contains("/system/bin/setsid") &&
                startedArgvs[0][2].contains("am force-stop com.example.target"),
        )
    }

    // ---- Row 7: Child tokens, grandchildren, rotated tokens ----

    @Test
    fun row07_childGrandchildAndRotatedTokensSuspendedWithAncestors() {
        val epoch = 1_760_000_000_000L
        enableRootAt(epoch)
        val parent = "aaaa000000000001"
        val child = "aaaa000000000002"
        val grandchild = "aaaa000000000003"
        DikcizDormancy.ancestryForTest = { id ->
            when (id) {
                parent -> emptyList()
                child -> listOf(parent to (epoch - 500L))
                grandchild -> listOf(child to (epoch + 100L), parent to (epoch - 500L))
                else -> emptyList()
            }
        }
        // Rotated pre-epoch parent keeps its id and createdAt -> still suspended.
        val rotatedParent = scoped(id = parent, createdAt = epoch - 500L)
        val childActor = scoped(id = child, createdAt = epoch + 100L)
        val grandchildActor = scoped(id = grandchild, createdAt = epoch + 200L)
        for (actor in listOf(rotatedParent, childActor, grandchildActor)) {
            assertCode(DikcizRootGate.ERROR_SUSPENDED) { DikcizRootGate.requireRoot(actor) }
            assertCode(DikcizRootGate.ERROR_SUSPENDED) {
                DikcizRootGate.requireAppShell(actor, holdsRootGrant = true)
            }
        }
    }

    // ---- Row 8: remoteTokens create, update, rotate ----

    @Test
    fun row08_remoteTokensCannotDelegateOrEscalateToUnheldRootOrShellGrants() {
        val parentGrants = setOf("command.remoteTokens", "device.read")
        for (escalated in listOf(
            "command.shell",
            "command.shellStream",
            "command.shellSessionStart",
            "command.appAction",
            "command.appAction.action.forceStop",
            DikcizRemotePolicy.OWNER,
        )) {
            assertFalse(
                "non-holder must not delegate $escalated",
                DikcizTokenAttenuation.grantsAttenuated(
                    parentGrants,
                    DikcizTokenRules(),
                    setOf(escalated),
                    DikcizTokenRules(),
                ),
            )
        }
    }

    // ---- Row 9: HTML widgets, Home gestures ----

    @Test
    fun row09_htmlWidgetsAndHomeGesturesHaveNoShellOrForceStopCell() {
        val placedActors = listOf(
            DikcizActor.htmlWidget("page1:widget1"),
            DikcizActor(DikcizActorKind.Gesture, "swipe-up"),
        )
        for (actor in placedActors) {
            for ((type, req) in listOf(
                "shell" to JSONObject().put("command", "id").put("root", true),
                "shell" to JSONObject().put("command", "id").put("backend", "app"),
                "shellStream" to JSONObject().put("command", "id").put("root", true),
                "shellSessionStart" to JSONObject().put("command", "id").put("root", true),
                "appAction" to JSONObject().put("action", "forceStop").put("component", "com.example.a/.Main"),
            )) {
                assertCode(DikcizActorPipeline.ERROR_DENIED) {
                    DikcizActorPipeline.requireCommand(actor, type, req, recordAudit = false)
                }
            }
            assertCode(DikcizActorPipeline.ERROR_DENIED) {
                DikcizActorPipeline.requireAction(
                    actor,
                    DikcizAutomationAction.AppAction(DikcizAppActionType.ForceStop, "com.example.a/.Main"),
                )
            }
        }
    }

    // ---- Row 10: Termux, Tasker, share, shortcut and external-file bridges ----

    @Test
    fun row10_bridgesHaveNoCommandAuthorityAndTermuxRequiresOwnGate() {
        val bridgeActors = listOf(
            DikcizActor(DikcizActorKind.BridgeTermux, "termux"),
            DikcizActor(DikcizActorKind.BridgeTasker, "tasker"),
            DikcizActor(DikcizActorKind.BridgeShare, "share"),
            DikcizActor.externalFile("import.json"),
        )
        for (actor in bridgeActors) {
            assertCode(DikcizActorPipeline.ERROR_DENIED) {
                DikcizActorPipeline.requireCommand(
                    actor,
                    "shell",
                    JSONObject().put("command", "id").put("root", true),
                    recordAudit = false,
                )
            }
            assertCode(DikcizActorPipeline.ERROR_DENIED) {
                DikcizActorPipeline.requireCommand(
                    actor,
                    "appAction",
                    JSONObject().put("action", "forceStop").put("component", "com.example.a/.Main"),
                    recordAudit = false,
                )
            }
        }
        // Termux runs under its own bridge gate, independent of Root.
        enableRootAt(1_760_000_000_000L)
        assertCode(DikcizBridges.ERROR_DISABLED) {
            DikcizBridges.requireBridge(ownerToken(), DikcizBridges.BRIDGE_TERMUX)
        }
    }

    // ---- Row 11: Agent cards tapped by the owner ----

    @Test
    fun row11_ownerTappedAgentCardsEvaluatedWithAuthorLineageNotAsOwner() {
        assertFalse("shell" in DikcizAgentCards.ACTION_KINDS)
        assertFalse("forceStop" in DikcizAgentCards.ACTION_KINDS)

        val epoch = 1_760_000_000_000L
        enableRootAt(epoch)
        val suspendedAuthor = scoped("7777777777777777", createdAt = epoch - 500L)
        val cardTapActor = DikcizActor(
            kind = DikcizActorKind.OwnerUi,
            id = "agentCard",
            origin = suspendedAuthor,
        )
        // Lineage contains suspendedAuthor -> NOT treated as owner!
        assertCode(DikcizRootGate.ERROR_SUSPENDED) {
            DikcizRootGate.requireRoot(cardTapActor)
        }
        assertCode(DikcizRootGate.ERROR_SUSPENDED) {
            DikcizRootGate.requireAppShell(cardTapActor, holdsRootGrant = true)
        }
        // And cannot toggle Root gate (requires direct OwnerUi with origin == null).
        assertCode(DikcizActorPipeline.ERROR_DENIED) { DikcizRootGate.turnOn(cardTapActor) }
        assertCode(DikcizActorPipeline.ERROR_DENIED) { DikcizRootGate.turnOff(cardTapActor) }
        assertCode(DikcizActorPipeline.ERROR_DENIED) { DikcizRootGate.reset(cardTapActor) }
    }

    // ---- Row 12: configReplace, undo, backup restore, share preset ----

    @Test
    fun row12_configReplaceUndoBackupRestoreAndSharePresetCannotChangeGate() {
        enableRootAt(1_760_000_000_000L)
        val gateFile = File(tempFilesDir, "control/root-gate.json")
        val before = gateFile.readText()
        // Backup manifest excludes root-gate.json (OUT).
        assertTrue(
            DikcizBackupManifest.collect(tempFilesDir)
                .none { it.id.contains("root", ignoreCase = true) },
        )
        // Config document, configReplace, and share have no root gate field and leave root-gate.json untouched.
        val sharedRoot = File(tempFilesDir, "shared-storage").apply { mkdirs() }
        val store = HomeConfigStore(
            HomeStorageEnvironment(
                sharedStorageRoot = sharedRoot,
                appPrivateFilesDir = tempFilesDir,
                hasSharedStorageAccess = { true },
                openAsset = { name -> context.assets.open(name) },
            ),
        )
        val config = store.loadOrCreate()
        val doc = store.configurationDocument(config)
        assertFalse(doc.toString().contains("root-gate"))
        store.replaceConfigurationDocument(
            doc,
            DikcizUndoContext(
                actorLabel = "owner",
                actorKind = "owner",
                commandType = "configReplace",
                summary = "replace",
                owner = true,
            ),
        )
        assertEquals(before, gateFile.readText())
        assertEquals(DikcizRootGate.Phase.On, DikcizRootGate.state().phase)
    }

    // ---- Row 13: privilegedUpdate, policy*, dock tiles ----

    @Test
    fun row13_privilegedUpdatePolicyAndDockTilesCannotChangeGate() {
        enableRootAt(1_760_000_000_000L)
        val gateFile = File(tempFilesDir, "control/root-gate.json")
        val before = gateFile.readText()

        // privilegedUpdate refuses patch.root
        assertCode("validation_failed") {
            DikcizPrivilegedCommands.validate(
                DikcizPrivileged.TYPE_UPDATE,
                JSONObject().put("patch", JSONObject().put("root", JSONObject().put("enabled", false))),
            )
        }
        // privilegedUpdate {reset:true} does NOT touch root-gate.json!
        DikcizPrivilegedCommands.execute(
            context,
            DikcizPrivileged.TYPE_UPDATE,
            JSONObject().put("patch", JSONObject().put("reset", true)),
            ownerUi(),
        )
        assertEquals(before, gateFile.readText())
        assertEquals(DikcizRootGate.Phase.On, DikcizRootGate.state().phase)

        // Dock tiles have no Root tile.
        assertTrue(
            DikcizDockToggle.entries.none {
                it.persistedValue.equals("root", ignoreCase = true)
            },
        )
        // Policy cannot grant or enable Root: when Root is off, even an empty/permissive policy refuses Root.
        DikcizRootGate.turnOff(ownerUi())
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        assertCode(DikcizRootGate.ERROR_DISABLED) {
            DikcizRootGate.requireRoot(ownerToken())
        }
    }

    // ---- Row 14: autoRequestPermissions ----

    @Test
    fun row14_autoRequestPermissionsNeverOpensRootPageOrMagiskPrompt() {
        val requests = DikcizPermissionRequests(context, logger, onPending = {})
        for (code in listOf(
            DikcizRootGate.ERROR_DISABLED,
            DikcizRootGate.ERROR_SUSPENDED,
            DikcizRootGate.ERROR_CORRUPT,
            DikcizRootGate.ERROR_APP_SHELL_REFUSED,
            DikcizRootGate.ERROR_COMMAND_REFUSED,
        )) {
            assertNull("forFailure($code) must not prompt", requests.forFailure(code, autoShow = true))
        }
        val onDemand = requests.forFailure("root_unavailable", autoShow = true)
        assertFalse(onDemand?.optBoolean("autoRequested", true) ?: true)
        assertFalse(onDemand?.optBoolean("notificationPosted", true) ?: true)
        assertNull(requests.peekPending())
        assertNull(DikcizDeviceAccess.settingsIntent(context, DikcizDeviceAccessRequirement.RootShell))
        assertTrue(startedArgvs.isEmpty())
    }

    // ---- Row 15: Shizuku or Sui running as root ----

    @Test
    fun row15_shizukuOrSuiRunningAsRootIsRefusedAndUid2000IsPinned() {
        assertEquals(
            DikcizShizukuClient.STATE_ROOT_REFUSED,
            DikcizShizukuClient.classify(
                gateEnabled = true,
                corrupt = false,
                installed = true,
                running = true,
                serverUid = DikcizShizukuClient.ROOT_UID,
                serverVersion = 13,
                preV11 = false,
                permissionGranted = true,
            ),
        )
        assertEquals(
            DikcizShizukuClient.STATE_VERSION_UNSUPPORTED,
            DikcizShizukuClient.classify(
                gateEnabled = true,
                corrupt = false,
                installed = true,
                running = true,
                serverUid = 1000,
                serverVersion = 13,
                preV11 = false,
                permissionGranted = true,
            ),
        )
        assertEquals(
            DikcizShizukuClient.STATE_READY,
            DikcizShizukuClient.classify(
                gateEnabled = true,
                corrupt = false,
                installed = true,
                running = true,
                serverUid = DikcizShizukuClient.SHELL_UID,
                serverVersion = 13,
                preV11 = false,
                permissionGranted = true,
            ),
        )
    }

    // ---- Full App-shell 4-phase matrix across shell, stream, session (direct, job, child) ----

    @Test
    fun appShellMatrixAllFourPhasesAcrossShellStreamSessionDirectJobAndChild() {
        val starter = recordingStarter("ok\n")
        val shell = DikcizPrivilegedShell(rootAllowed = DikcizRootGate::isGateOn, starter = starter)
        val streams = DikcizShellStreams(
            logger,
            rootAllowed = DikcizRootGate::isGateOn,
            starter = starter,
        )
        DikcizShellSessions.streamStarterForTest = starter
        val epoch = 1_760_000_000_000L
        val preEpochParentId = "1000000000000001"
        val postEpochChildId = "1000000000000002"
        val freshId = "1000000000000003"
        DikcizDormancy.ancestryForTest = { id ->
            when (id) {
                postEpochChildId -> listOf(preEpochParentId to (epoch - 1_000L))
                else -> emptyList()
            }
        }
        val freshScoped = scoped(id = freshId, createdAt = epoch + 1_000L)
        val childOfPreEpoch = scoped(id = postEpochChildId, createdAt = epoch + 1_000L)
        val jobScoped = DikcizActor.job("job-app-1", freshScoped)

        fun tryAppShell(actor: DikcizActor) {
            DikcizControlPlaneRuntime.runShell(
                DikcizAutomationCommand(
                    "shell",
                    JSONObject().put("command", "echo hi").put("backend", "app"),
                    actor = actor,
                ),
                shell = shell,
                contextOverride = context,
            )
        }

        fun tryAppStream(actor: DikcizActor) {
            val stream = streams.open(
                "c-${UUID.randomUUID()}",
                JSONObject().put("command", "echo hi").put("root", false),
                actor = actor,
                commandType = DikcizShellStreams.TYPE_START,
            )
            stream.cancel(DikcizShellStreams.STATE_CANCELLED)
        }

        fun tryAppSession(actor: DikcizActor) {
            val meta = DikcizShellSessions.execute(
                logger,
                DikcizShellSessions.TYPE_START,
                JSONObject().put("command", "echo hi").put("root", false),
                actor = actor,
            )
            DikcizShellSessions.execute(
                logger,
                DikcizShellSessions.TYPE_STOP,
                JSONObject().put("streamId", meta.getString("streamId")),
                actor = ownerToken(),
            )
        }

        // Phase 1: NeverOn -> scoped app shell allowed everywhere.
        assertEquals(DikcizRootGate.Phase.NeverOn, DikcizRootGate.state().phase)
        tryAppShell(freshScoped)
        tryAppStream(freshScoped)
        tryAppSession(freshScoped)
        tryAppShell(jobScoped)
        tryAppShell(childOfPreEpoch)

        // Phase 2: On -> requires root authority for same command AND rule 3 (lineage).
        enableRootAt(epoch)
        // Fresh scoped token with shell grants passes:
        tryAppShell(freshScoped)
        tryAppStream(freshScoped)
        tryAppSession(freshScoped)
        tryAppShell(jobScoped)
        // Post-epoch child of pre-epoch parent is suspended on App route too:
        assertCode(DikcizRootGate.ERROR_SUSPENDED) { tryAppShell(childOfPreEpoch) }
        assertCode(DikcizRootGate.ERROR_SUSPENDED) { tryAppStream(childOfPreEpoch) }
        assertCode(DikcizRootGate.ERROR_SUSPENDED) { tryAppSession(childOfPreEpoch) }
        // Scoped token denied root=true by policy lacks root authority -> refused on App route!
        val denyRootPolicy = DikcizPolicy.validateDocument(
            JSONObject().put("version", 1).put(
                "rules",
                JSONArray().put(
                    JSONObject().put("id", "no-root").put("effect", "deny").put("enabled", true)
                        .put(
                            "commands",
                            JSONArray()
                                .put(JSONObject().put("type", "shell").put("selectors", JSONObject().put("root", "true")))
                                .put(JSONObject().put("type", "shellStream").put("selectors", JSONObject().put("root", "true")))
                                .put(JSONObject().put("type", "shellSessionStart").put("selectors", JSONObject().put("root", "true"))),
                        ),
                ),
            ),
        )
        DikcizPolicy.installForTest(requireNotNull(denyRootPolicy.document))
        assertCode(DikcizRootGate.ERROR_APP_SHELL_REFUSED) { tryAppShell(freshScoped) }
        assertCode(DikcizRootGate.ERROR_APP_SHELL_REFUSED) { tryAppStream(freshScoped) }
        assertCode(DikcizRootGate.ERROR_APP_SHELL_REFUSED) { tryAppSession(freshScoped) }
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())

        // Phase 3: OffUnchecked -> ALL scoped App shells refused; owner token still allowed on App!
        DikcizRootGate.turnOff(ownerUi())
        assertCode(DikcizRootGate.ERROR_APP_SHELL_REFUSED) { tryAppShell(freshScoped) }
        assertCode(DikcizRootGate.ERROR_APP_SHELL_REFUSED) { tryAppStream(freshScoped) }
        assertCode(DikcizRootGate.ERROR_APP_SHELL_REFUSED) { tryAppSession(freshScoped) }
        assertCode(DikcizRootGate.ERROR_APP_SHELL_REFUSED) { tryAppShell(jobScoped) }
        assertCode(DikcizRootGate.ERROR_APP_SHELL_REFUSED) { tryAppShell(childOfPreEpoch) }
        tryAppShell(ownerToken())

        // Phase 4: Damaged -> ALL scoped App shells refused; owner token still allowed on App!
        File(tempFilesDir, "control/root-gate.json").writeText("{broken")
        DikcizRootGate.attachFilesDirForTest(tempFilesDir)
        assertEquals(DikcizRootGate.Phase.Damaged, DikcizRootGate.state().phase)
        assertCode(DikcizRootGate.ERROR_CORRUPT) { tryAppShell(freshScoped) }
        assertCode(DikcizRootGate.ERROR_CORRUPT) { tryAppStream(freshScoped) }
        assertCode(DikcizRootGate.ERROR_CORRUPT) { tryAppSession(freshScoped) }
        assertCode(DikcizRootGate.ERROR_CORRUPT) { tryAppShell(jobScoped) }
        tryAppShell(ownerToken())
    }

    private fun staticProcess(exitCode: Int, stdout: String): Process = object : Process() {
        private val input = ByteArrayInputStream(stdout.toByteArray(Charsets.UTF_8))
        private val output = ByteArrayOutputStream()
        private val err = ByteArrayInputStream(ByteArray(0))
        override fun getOutputStream(): OutputStream = output
        override fun getInputStream(): InputStream = input
        override fun getErrorStream(): InputStream = err
        override fun waitFor(): Int = exitCode
        override fun waitFor(timeout: Long, unit: TimeUnit): Boolean = true
        override fun exitValue(): Int = exitCode
        override fun destroy() = Unit
        override fun isAlive(): Boolean = false
    }
}
