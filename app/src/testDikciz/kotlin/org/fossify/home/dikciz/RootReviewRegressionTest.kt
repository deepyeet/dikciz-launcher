package org.fossify.home.dikciz

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * D29-9 Opus review regression suite covering B1, B2, B3, B4, N1, N2, N3.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class RootReviewRegressionTest {
    private val context: Application
        get() = ApplicationProvider.getApplicationContext()

    private lateinit var tempFilesDir: File
    private lateinit var logger: DikcizLogger
    private val recordedCommands = CopyOnWriteArrayList<List<String>>()

    @Before
    fun setUp() {
        tempFilesDir = Files.createTempDirectory("root-review-test").toFile()
        logger = DikcizLogger("RootReviewRegressionTest", File(tempFilesDir, "logs"))
        recordedCommands.clear()
        DikcizRuntimeState.safeMode = false
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizPrivileged.attach(context)
        DikcizPrivileged.resetForTest()
        DikcizRootGate.resetForTest()
        DikcizRootGate.attach(context)
        DikcizRootGate.attachFilesDirForTest(tempFilesDir)
        DikcizDormancy.ancestryForTest = { emptyList() }
        DikcizPrivilegedShell.clearOwnRootGroupsForTest()
        DikcizShellSessions.resetForTest()
        DikcizCommandJobs.resetForTest()
        DikcizLocalCommands.detach(LOCAL_OWNER_ID)
    }

    @After
    fun tearDown() {
        DikcizLocalCommands.detach(LOCAL_OWNER_ID)
        DikcizShellSessions.resetForTest()
        DikcizCommandJobs.resetForTest()
        DikcizPrivilegedShell.clearOwnRootGroupsForTest()
        DikcizDormancy.ancestryForTest = null
        DikcizRootGate.resetForTest()
        DikcizPrivileged.resetForTest()
        DikcizPolicy.resetForTest()
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizRuntimeState.safeMode = null
        DikcizAccessibilityAutomation.protectedForegroundPackageForTest = null
        File(tempFilesDir, "control").setWritable(true)
        File(context.filesDir, "command-jobs").deleteRecursively()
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
            "command.jobStart",
            "command.jobStatus",
            "command.jobCancel",
        ),
        createdAt: Long = 2_000_000_000_000L,
    ) = DikcizActor.token(
        DikcizRemoteAccess(id, "scoped-$id", permissions, createdAt = createdAt) { true },
    )

    private fun enableRootAt(epoch: Long = 1_760_000_000_000L) {
        DikcizRootGate.clock = { epoch }
        DikcizRootGate.probeStarter = ProcessStarter {
            staticProcess(0, "uid=0(root)\n")
        }
        assertEquals(DikcizRootGate.Phase.On, DikcizRootGate.turnOn(ownerUi()).phase)
    }

    // ---- B1: one-shot shell tracking, group kill, turn-off & turn-on ----

    @Test
    fun b1_hangingRootOneShotIsKilledWithGroupAndReturnsNoOutputOnTurnOff() {
        enableRootAt(1_760_000_000_000L)
        val started = CountDownLatch(1)
        val hanging = ControlledOneShotProcess(
            initialOutput = "DIKCIZ_SHELL_PID:7001\nsecret-root-oneshot-output\n",
        )
        val starter = ProcessStarter { argv ->
            recordedCommands.add(argv)
            when {
                argv.last() == DikcizPrivilegedShell.ROOT_SHELL_PROBE_COMMAND ->
                    staticProcess(0, "0\n")
                argv.last() == "kill -KILL -- -7001" -> {
                    hanging.closeFromKill()
                    staticProcess(0, "")
                }
                else -> {
                    started.countDown()
                    hanging
                }
            }
        }
        val shell = DikcizPrivilegedShell(
            rootAllowed = DikcizRootGate::isGateOn,
            starter = starter,
        )
        val resultRef = AtomicReference<JSONObject?>()
        val errorRef = AtomicReference<DikcizAutomationRequestException?>()
        val worker = Thread {
            try {
                resultRef.set(
                    DikcizControlPlaneRuntime.runShell(
                        DikcizAutomationCommand(
                            "shell",
                            JSONObject()
                                .put("command", "sleep 60")
                                .put("root", true)
                                .put("timeoutMilliseconds", 10_000),
                            actor = ownerToken(),
                        ),
                        shell = shell,
                        contextOverride = context,
                    ),
                )
            } catch (failure: DikcizAutomationRequestException) {
                errorRef.set(failure)
            }
        }.apply { isDaemon = true }
        worker.start()

        assertTrue("one-shot did not start", started.await(3, TimeUnit.SECONDS))
        Thread.sleep(100)
        DikcizRootGate.turnOff(ownerUi())
        worker.join(3_000)
        assertFalse("hanging root one-shot did not terminate on turnOff", worker.isAlive)
        assertEquals(null, resultRef.get())
        val err = errorRef.get() as? DikcizAutomationRequestException
        assertNotNull("expected gate exception, got ${errorRef.get()}", err)
        assertEquals(DikcizRootGate.ERROR_DISABLED, err!!.code)
        assertTrue(
            "expected fixed killOwnRootGroup for pid 7001, saw: $recordedCommands",
            recordedCommands.any { it == listOf("su", "-c", "kill -KILL -- -7001") },
        )
    }

    @Test
    fun b1_scopedAppOneShotStartedInNeverOnIsKilledWhenRootTurnsOn() {
        assertEquals(DikcizRootGate.Phase.NeverOn, DikcizRootGate.state().phase)
        val started = CountDownLatch(1)
        val hanging = ControlledOneShotProcess(initialOutput = "pre-root-app-output\n")
        val starter = ProcessStarter { argv ->
            recordedCommands.add(argv)
            started.countDown()
            hanging
        }
        val shell = DikcizPrivilegedShell(
            rootAllowed = DikcizRootGate::isGateOn,
            starter = starter,
        )
        val preEpochScoped = scoped("bbbbbbbbbbbbbbbb", createdAt = 1_700_000_000_000L)
        val resultRef = AtomicReference<JSONObject?>()
        val errorRef = AtomicReference<DikcizAutomationRequestException?>()
        val worker = Thread {
            try {
                resultRef.set(
                    DikcizControlPlaneRuntime.runShell(
                        DikcizAutomationCommand(
                            "shell",
                            JSONObject()
                                .put("command", "while true; do sleep 1; done")
                                .put("backend", "app")
                                .put("timeoutMilliseconds", 10_000),
                            actor = preEpochScoped,
                        ),
                        shell = shell,
                        contextOverride = context,
                    ),
                )
            } catch (failure: DikcizAutomationRequestException) {
                errorRef.set(failure)
            }
        }.apply { isDaemon = true }
        worker.start()

        assertTrue("app one-shot did not start", started.await(3, TimeUnit.SECONDS))
        Thread.sleep(100)
        enableRootAt(1_760_000_000_000L)
        worker.join(3_000)
        assertFalse("scoped App one-shot did not terminate when Root turned on", worker.isAlive)
        assertEquals(null, resultRef.get())
        val err = errorRef.get() as? DikcizAutomationRequestException
        assertNotNull("expected gate exception, got ${errorRef.get()}", err)
        assertTrue(
            "expected root_gate_suspended or root_gate_shell_refused, got ${err!!.code}",
            err.code == DikcizRootGate.ERROR_SUSPENDED ||
                err.code == DikcizRootGate.ERROR_APP_SHELL_REFUSED,
        )
    }

    @Test
    fun b1_ownerAppOneShotSurvivesRootTurnOff() {
        enableRootAt(1_760_000_000_000L)
        val started = CountDownLatch(1)
        val hanging = ControlledOneShotProcess(initialOutput = "owner-survives\n")
        val starter = ProcessStarter {
            started.countDown()
            hanging
        }
        val shell = DikcizPrivilegedShell(
            rootAllowed = DikcizRootGate::isGateOn,
            starter = starter,
        )
        val resultRef = AtomicReference<JSONObject?>()
        val errorRef = AtomicReference<DikcizAutomationRequestException?>()
        val worker = Thread {
            try {
                resultRef.set(
                    DikcizControlPlaneRuntime.runShell(
                        DikcizAutomationCommand(
                            "shell",
                            JSONObject()
                                .put("command", "echo owner-survives")
                                .put("backend", "app")
                                .put("timeoutMilliseconds", 10_000),
                            actor = ownerToken(),
                        ),
                        shell = shell,
                        contextOverride = context,
                    ),
                )
            } catch (failure: DikcizAutomationRequestException) {
                errorRef.set(failure)
            }
        }.apply { isDaemon = true }
        worker.start()

        assertTrue("owner app one-shot did not start", started.await(3, TimeUnit.SECONDS))
        Thread.sleep(80)
        DikcizRootGate.turnOff(ownerUi())
        Thread.sleep(80)
        hanging.finishNormally(exitCode = 0)
        worker.join(3_000)
        assertFalse("owner app one-shot hung", worker.isAlive)
        assertEquals(null, errorRef.get())
        assertTrue(
            resultRef.get()?.optString("output").orEmpty().contains("owner-survives"),
        )
    }

    @Test
    fun b1_jobCancelAndTurnOffKillRootOneShotGroupAndDropOutput() {
        enableRootAt(1_760_000_000_000L)
        val started = CountDownLatch(1)
        val hanging = ControlledOneShotProcess(
            initialOutput = "DIKCIZ_SHELL_PID:7002\njob-root-secret\n",
        )
        val starter = ProcessStarter { argv ->
            recordedCommands.add(argv)
            when {
                argv.last() == DikcizPrivilegedShell.ROOT_SHELL_PROBE_COMMAND ->
                    staticProcess(0, "0\n")
                argv.last() == "kill -KILL -- -7002" -> {
                    hanging.closeFromKill()
                    staticProcess(0, "")
                }
                else -> {
                    started.countDown()
                    hanging
                }
            }
        }
        val shell = DikcizPrivilegedShell(
            rootAllowed = DikcizRootGate::isGateOn,
            starter = starter,
        )
        DikcizLocalCommands.attach(
            LOCAL_OWNER_ID,
            execute = { cmd, actor, _, _, _ ->
                try {
                    val res = DikcizControlPlaneRuntime.runShell(
                        DikcizAutomationCommand("shell", cmd, actor = actor),
                        shell = shell,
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

        val owner = ownerToken()
        val submitted = DikcizCommandJobs.execute(
            context = context,
            logger = logger,
            type = DikcizCommandJobs.TYPE_START,
            request = JSONObject()
                .put("idempotencyKey", "b1-root-cancel-job")
                .put(
                    "command",
                    JSONObject()
                        .put("type", "shell")
                        .put("command", "sleep 60")
                        .put("root", true)
                        .put("timeoutMilliseconds", 10_000),
                ),
            autoRequestPermissions = false,
            access = owner.access,
            actor = owner,
        )
        val jobId = submitted.getString("jobId")
        assertTrue("job root one-shot did not start", started.await(3, TimeUnit.SECONDS))
        Thread.sleep(100)

        // jobCancel must kill the root process group (not just su client)!
        DikcizCommandJobs.execute(
            context = context,
            logger = logger,
            type = DikcizCommandJobs.TYPE_CANCEL,
            request = JSONObject().put("jobId", jobId),
            autoRequestPermissions = false,
            access = owner.access,
            actor = owner,
        )
        assertTrue(
            "expected jobCancel to invoke kill -KILL -- -7002, saw: $recordedCommands",
            recordedCommands.any { it == listOf("su", "-c", "kill -KILL -- -7002") },
        )
    }

    @Test
    fun b1_raceBetweenRootAllowedAndProcessStartIsCaughtAndReturnsNoOutput() {
        enableRootAt(1_760_000_000_000L)
        val startedProc = ControlledOneShotProcess(initialOutput = "race-secret\n")
        val starter = ProcessStarter { argv ->
            recordedCommands.add(argv)
            if (argv.last() == DikcizPrivilegedShell.ROOT_SHELL_PROBE_COMMAND) {
                staticProcess(0, "0\n")
            } else {
                // Simulate Root turning off in the TOCTOU gap right as su starts!
                DikcizRootGate.turnOff(ownerUi())
                startedProc
            }
        }
        val shell = DikcizPrivilegedShell(
            rootAllowed = DikcizRootGate::isGateOn,
            starter = starter,
        )
        try {
            DikcizControlPlaneRuntime.runShell(
                DikcizAutomationCommand(
                    "shell",
                    JSONObject().put("command", "id").put("root", true),
                    actor = ownerToken(),
                ),
                shell = shell,
                contextOverride = context,
            )
            fail("expected root_gate_disabled on TOCTOU turn-off")
        } catch (failure: DikcizAutomationRequestException) {
            assertEquals(DikcizRootGate.ERROR_DISABLED, failure.code)
        }
        assertFalse("process started during race must be destroyed", startedProc.isAlive)
    }

    @Test
    fun b1_hangingRootOneShotViaJobIsKilledAndNoOutputOnTurnOff() {
        enableRootAt(1_760_000_000_000L)
        val started = CountDownLatch(1)
        val hanging = ControlledOneShotProcess(
            initialOutput = "DIKCIZ_SHELL_PID:7003\njob-turnoff-secret\n",
        )
        val starter = ProcessStarter { argv ->
            recordedCommands.add(argv)
            when {
                argv.last() == DikcizPrivilegedShell.ROOT_SHELL_PROBE_COMMAND ->
                    staticProcess(0, "0\n")
                argv.last() == "kill -KILL -- -7003" -> {
                    hanging.closeFromKill()
                    staticProcess(0, "")
                }
                else -> {
                    started.countDown()
                    hanging
                }
            }
        }
        val shell = DikcizPrivilegedShell(rootAllowed = DikcizRootGate::isGateOn, starter = starter)
        DikcizLocalCommands.attach(
            LOCAL_OWNER_ID,
            execute = { cmd, actor, _, _, _ ->
                try {
                    val res = DikcizControlPlaneRuntime.runShell(
                        DikcizAutomationCommand("shell", cmd, actor = actor),
                        shell = shell,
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

        val owner = ownerToken()
        val jobId = DikcizCommandJobs.execute(
            context = context,
            logger = logger,
            type = DikcizCommandJobs.TYPE_START,
            request = JSONObject()
                .put("idempotencyKey", "b1-root-turnoff-job")
                .put(
                    "command",
                    JSONObject()
                        .put("type", "shell")
                        .put("command", "sleep 60")
                        .put("root", true)
                        .put("timeoutMilliseconds", 10_000),
                ),
            autoRequestPermissions = false,
            access = owner.access,
            actor = owner,
        ).getString("jobId")

        assertTrue("root job did not start", started.await(3, TimeUnit.SECONDS))
        Thread.sleep(100)
        DikcizRootGate.turnOff(ownerUi())

        val deadline = System.currentTimeMillis() + 3_000L
        var status = JSONObject()
        while (System.currentTimeMillis() < deadline) {
            status = DikcizCommandJobs.execute(
                context = context,
                logger = logger,
                type = DikcizCommandJobs.TYPE_STATUS,
                request = JSONObject().put("jobId", jobId),
                autoRequestPermissions = false,
                access = owner.access,
                actor = owner,
            )
            if (status.getString("state") !in setOf("queued", "running")) break
            Thread.sleep(25)
        }
        assertTrue(
            "expected kill -KILL -- -7003 on turnOff, saw: $recordedCommands",
            recordedCommands.any { it == listOf("su", "-c", "kill -KILL -- -7003") },
        )
        assertFalse("job status must not contain root output", status.toString().contains("job-turnoff-secret"))
    }

    @Test
    fun b1_scopedAppOneShotViaJobStartedInNeverOnIsKilledWhenRootTurnsOn() {
        assertEquals(DikcizRootGate.Phase.NeverOn, DikcizRootGate.state().phase)
        val started = CountDownLatch(1)
        val hanging = ControlledOneShotProcess(initialOutput = "job-scoped-app-secret\n")
        val starter = ProcessStarter { argv ->
            recordedCommands.add(argv)
            started.countDown()
            hanging
        }
        val shell = DikcizPrivilegedShell(rootAllowed = DikcizRootGate::isGateOn, starter = starter)
        DikcizLocalCommands.attach(
            LOCAL_OWNER_ID,
            execute = { cmd, actor, _, _, _ ->
                try {
                    val res = DikcizControlPlaneRuntime.runShell(
                        DikcizAutomationCommand("shell", cmd, actor = actor),
                        shell = shell,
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

        val preEpochScoped = scoped("cccccccccccccccc", createdAt = 1_700_000_000_000L)
        val jobId = DikcizCommandJobs.execute(
            context = context,
            logger = logger,
            type = DikcizCommandJobs.TYPE_START,
            request = JSONObject()
                .put("idempotencyKey", "b1-scoped-app-turnon-job")
                .put(
                    "command",
                    JSONObject()
                        .put("type", "shell")
                        .put("command", "while true; do sleep 1; done")
                        .put("backend", "app")
                        .put("timeoutMilliseconds", 10_000),
                ),
            autoRequestPermissions = false,
            access = preEpochScoped.access,
            actor = preEpochScoped,
        ).getString("jobId")

        assertTrue("scoped app job did not start", started.await(3, TimeUnit.SECONDS))
        Thread.sleep(100)
        enableRootAt(1_760_000_000_000L)

        val deadline = System.currentTimeMillis() + 3_000L
        var status = JSONObject()
        while (System.currentTimeMillis() < deadline) {
            status = DikcizCommandJobs.execute(
                context = context,
                logger = logger,
                type = DikcizCommandJobs.TYPE_STATUS,
                request = JSONObject().put("jobId", jobId),
                autoRequestPermissions = false,
                access = preEpochScoped.access,
                actor = preEpochScoped,
            )
            if (status.getString("state") !in setOf("queued", "running")) break
            Thread.sleep(25)
        }
        assertEquals("failed", status.getString("state"))
        assertFalse("killed scoped app job must not leak output", status.toString().contains("job-scoped-app-secret"))
    }

    // ---- B2: UI automation force-stop semantic IDs, confirm real touch, dispatch own-window ----

    @Test
    fun b2_forceStopSemanticIdsRefusedForAutomation() {
        val activity = org.robolectric.Robolectric.buildActivity(DikcizHomeActivity::class.java).get()
        val scopedActor = scoped(permissions = setOf("ui.control", "command.tap", "command.longPress"))
        val forceStopIds = listOf(
            "app_menu:more:force_stop",
            DikcizHomeActivity.SEMANTIC_APP_ACTION_CONFIRM,
        )
        for (semanticId in forceStopIds) {
            for (cmdType in listOf(
                DikcizAutomationControlPlane.TYPE_TAP,
                DikcizAutomationControlPlane.TYPE_LONG_PRESS,
            )) {
                val cmd = DikcizAutomationCommand(
                    type = cmdType,
                    request = JSONObject().put("semanticId", semanticId),
                    actor = scopedActor,
                )
                try {
                    DikcizActorContext.withActor(scopedActor) {
                        if (cmdType == DikcizAutomationControlPlane.TYPE_TAP) {
                            activity.tapAutomationView(cmd)
                        } else {
                            activity.longPressAutomationView(cmd)
                        }
                    }
                    fail("expected $cmdType refusal for $semanticId")
                } catch (failure: DikcizAutomationRequestException) {
                    assertEquals(DikcizActorPipeline.ERROR_DENIED, failure.code)
                }
            }
        }
        // Also refused inside a sequence tap step!
        val seqRequest = JSONObject().put(
            "steps",
            JSONArray().put(
                JSONObject()
                    .put("type", "tap")
                    .put("request", JSONObject().put("semanticId", "app_menu:more:force_stop")),
            ),
        )
        val parsed = DikcizSequence.parse(seqRequest)
        val seqResult = DikcizSequence.execute(
            steps = parsed,
            continueOnError = false,
            failureSnapshotMode = "compact",
            hooks = DikcizSequence.Hooks(
                newExecutionId = { UUID.randomUUID().toString() },
                precheck = { _, _ -> },
                dispatch = { step, _ ->
                    val cmd = DikcizAutomationCommand(step.type, step.request, actor = scopedActor)
                    DikcizActorContext.withActor(scopedActor) {
                        activity.tapAutomationView(cmd)
                    }
                },
                verify = { JSONObject().put("matched", false) },
                capture = { _, _ -> JSONObject() },
                foregroundPackage = { null },
                requireCurrent = {},
                clock = System::currentTimeMillis,
                sleep = {},
                timeoutCode = DikcizAutomationControlPlane.ERROR_TIMEOUT,
            ),
        )
        assertFalse(seqResult.getBoolean("ok"))
        assertEquals(
            DikcizActorPipeline.ERROR_DENIED,
            seqResult.getJSONArray("results").getJSONObject(0).getString("error"),
        )
        assertTrue("zero su calls allowed", recordedCommands.isEmpty())
    }

    @Test
    fun b2_confirmButtonRefusesSyntheticClickAndAcceptsRealOwnerTouch() {
        val activity = org.robolectric.Robolectric.buildActivity(DikcizHomeActivity::class.java).get()
        val button = android.widget.Button(activity)
        button.layout(0, 0, 200, 80)
        var fired = 0
        activity.securityDialogShownAtUptime = 1_000L
        activity.armRealTouchClick(button, DikcizHomeActivity.SEMANTIC_APP_ACTION_CONFIRM) {
            fired++
        }

        // Synthetic performClick() (automation / accessibility click / posted click) MUST NOT fire!
        button.performClick()
        assertEquals("synthetic click must not fire force-stop confirm", 0, fired)

        // Real owner finger touch after arming delay (1_000L + 700L = 1_700L) MUST fire!
        val props = arrayOf(
            android.view.MotionEvent.PointerProperties().apply {
                id = 0
                toolType = android.view.MotionEvent.TOOL_TYPE_FINGER
            },
        )
        val coords = arrayOf(
            android.view.MotionEvent.PointerCoords().apply {
                x = 50f
                y = 40f
                pressure = 1f
                size = 1f
            },
        )
        val down = android.view.MotionEvent.obtain(
            2_000L, 2_000L, android.view.MotionEvent.ACTION_DOWN,
            1, props, coords, 0, 0, 1f, 1f, 3, 0,
            android.view.InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        val up = android.view.MotionEvent.obtain(
            2_000L, 2_050L, android.view.MotionEvent.ACTION_UP,
            1, props, coords, 0, 0, 1f, 1f, 3, 0,
            android.view.InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        try {
            button.dispatchTouchEvent(down)
            button.dispatchTouchEvent(up)
        } finally {
            down.recycle()
            up.recycle()
        }
        assertEquals("real owner touch must fire force-stop confirm", 1, fired)
    }

    @Test
    fun b2_automationDispatchRefusesOwnWindowForAccessibilityGestureAndAction() {
        DikcizPrivileged.resetForTest(
            DikcizPrivileged.State(
                accessibility = DikcizPrivileged.GateState(enabled = true, epoch = 1_700_000_000_000L),
            ),
        )
        DikcizAccessibilityAutomation.protectedForegroundPackageForTest = {
            DikcizBridges.OWN_PACKAGES.first()
        }
        val scopedActor = scoped(
            id = "dddddddddddddddd",
            permissions = setOf(
                DikcizRemotePolicy.UI_CONTROL,
                "command.accessibilityGesture.gesture.tap",
                "command.accessibilityAction",
                "command.automationDispatch",
            ),
            createdAt = 1_760_000_000_001L,
        )
        // Verify DikcizPrivilegedExecution.requireNotOwnForeground refuses scoped actor when Frecency is foreground,
        // and DikcizAutomationRuntime wires BOTH accessibilityGesture and accessibilityAction through it!
        try {
            DikcizPrivilegedExecution.requireNotOwnForeground(scopedActor)
            fail("expected own-window refusal for scoped actor")
        } catch (failure: DikcizAutomationRequestException) {
            assertEquals(DikcizRemotePolicy.ERROR_DENIED, failure.code)
        }
        val sharedDir = File(tempFilesDir, "runtime-shared").apply { mkdirs() }
        val store = HomeConfigStore(
            HomeStorageEnvironment(
                sharedStorageRoot = sharedDir,
                appPrivateFilesDir = tempFilesDir,
                hasSharedStorageAccess = { true },
                openAsset = { name -> context.assets.open(name) },
            ),
        )
        val runtime = DikcizAutomationRuntime(context, homeConfigStore = store)
        val results = runtime.dispatchDirectActions(
            actor = scopedActor,
            sourceWidgetAddress = "home:w1",
            actions = listOf(
                DikcizAutomationAction.AccessibilityAction(
                    snapshotID = "snap-1",
                    nodeID = "node-1",
                    action = "click",
                    text = null,
                ),
                DikcizAutomationAction.AccessibilityGesture(
                    gesture = DikcizAccessibilityGesture.fromFields(
                        snapshotID = "snap-1",
                        kind = DikcizAccessibilityGestureKind.Tap,
                        durationMilliseconds = 100L,
                        humanize = false,
                        targetWidth = null,
                        targetHeight = null,
                        coordinate = { 100 },
                    ),
                ),
            ),
        )
        assertEquals(2, results.size)
        for (res in results) {
            assertEquals(
                "expected remote_permission_denied for ${res.type} on own window, got ${res.outcome}",
                DikcizRemotePolicy.ERROR_DENIED,
                res.outcome,
            )
        }
    }

    // ---- B3: initialize() scrubs root jobs on disk when Root is off & jobStatus withholds ----

    @Test
    fun b3_initializeScrubsUnscrubbedRootJobOnDiskWhenRootOffAndJobStatusWithholds() {
        // Put gate in OffUnchecked (off) with an unscrubbed completed Root job sitting on disk.
        DikcizRootGate.reset(ownerUi())
        assertEquals(DikcizRootGate.Phase.OffUnchecked, DikcizRootGate.state().phase)

        val jobsDir = File(context.filesDir, "command-jobs").apply { mkdirs() }
        val jobId = UUID.randomUUID().toString()
        val jobFile = File(jobsDir, "$jobId.json")
        jobFile.writeText(
            JSONObject()
                .put("jobId", jobId)
                .put("idempotencyKey", "b3-crash-leftover")
                .put("fingerprint", "3".repeat(64))
                .put("state", "completed")
                .put("createdAtMilliseconds", System.currentTimeMillis() - 1_000L)
                .put("expiresAtMilliseconds", System.currentTimeMillis() + 3_600_000L)
                .put("actorId", "owner")
                .put("cancellationRequested", false)
                .put("commandType", "shell")
                .put("outcomeKnown", true)
                .put(DikcizCommandJobs.KEY_SHELL_ROUTE, "root")
                .put(DikcizCommandJobs.KEY_STDOUT_TAIL, "secret-crash-tail")
                .put(
                    "response",
                    JSONObject()
                        .put("type", "result")
                        .put(
                            "result",
                            JSONObject()
                                .put("executionScope", "root")
                                .put("backend", "root")
                                .put("output", "secret-crash-output"),
                        ),
                ).toString(),
        )

        val owner = ownerToken()
        val status = DikcizCommandJobs.execute(
            context = context,
            logger = logger,
            type = DikcizCommandJobs.TYPE_STATUS,
            request = JSONObject().put("jobId", jobId),
            autoRequestPermissions = false,
            access = owner.access,
            actor = owner,
        )
        assertFalse("jobStatus leaked root output while off", status.toString().contains("secret-crash-output"))
        assertFalse("jobStatus leaked root stdoutTail while off", status.toString().contains("secret-crash-tail"))
        assertTrue(status.optBoolean(DikcizCommandJobs.KEY_OUTPUT_DROPPED, false))
        assertFalse("disk file still contains unscrubbed output", jobFile.readText().contains("secret-crash-output"))
    }

    @Test
    fun b3_persistFailureOnTurnOffDeletesUnscrubbedRootJobFileOnDisk() {
        enableRootAt(1_760_000_000_000L)
        val jobsDir = File(context.filesDir, "command-jobs").apply { mkdirs() }
        val jobId = UUID.randomUUID().toString()
        val jobFile = File(jobsDir, "$jobId.json")
        jobFile.writeText(
            JSONObject()
                .put("jobId", jobId)
                .put("idempotencyKey", "b3-persist-fail")
                .put("fingerprint", "6".repeat(64))
                .put("state", "completed")
                .put("createdAtMilliseconds", System.currentTimeMillis() - 1_000L)
                .put("expiresAtMilliseconds", System.currentTimeMillis() + 3_600_000L)
                .put("actorId", "owner")
                .put("cancellationRequested", false)
                .put("commandType", "shell")
                .put("outcomeKnown", true)
                .put(DikcizCommandJobs.KEY_SHELL_ROUTE, "root")
                .put(DikcizCommandJobs.KEY_STDOUT_TAIL, "secret-persist-fail-tail")
                .put(
                    "response",
                    JSONObject()
                        .put("type", "result")
                        .put(
                            "result",
                            JSONObject()
                                .put("executionScope", "root")
                                .put("output", "secret-persist-fail-output"),
                        ),
                ).toString(),
        )
        assertTrue(jobFile.isFile)
        DikcizCommandJobs.persistForTest = { _, _ -> throw IOException("simulated disk full") }
        DikcizRootGate.turnOff(ownerUi())
        assertFalse(
            "when saving scrubbed root job fails, file must be deleted so unscrubbed output cannot survive",
            jobFile.exists(),
        )
    }

    // ---- B4: strict probe classification ----

    @Test
    fun b4_probeClassifiesExits126And127AndEmptyOrCannotExecuteExit1AsOffUnchecked() {
        // Must stay OffUnchecked (Unclear):
        for ((code, output) in listOf(
            126 to "",
            126 to "Permission denied\n",
            127 to "",
            127 to "su: not found\n",
            1 to "",
            1 to "   \n",
            1 to "Cannot execute\n",
            1 to "sh: error\n",
        )) {
            assertEquals(
                "exit=$code output='$output' must be Unclear (OffUnchecked)",
                DikcizRootGate.ProbeOutcome.Unclear,
                DikcizRootGate.classifyProbeOutput(code, output),
            )
        }
        // Only exit 13 or exit 1 with explicit denial text = CleanNoRoot (NeverOn):
        for ((code, output) in listOf(
            13 to "",
            13 to "Permission denied\n",
            1 to "Permission denied\n",
            1 to "su: access denied\n",
            1 to "request denied by Magisk\n",
            1 to "Operation not allowed\n",
        )) {
            assertEquals(
                "exit=$code output='$output' must be CleanNoRoot (NeverOn)",
                DikcizRootGate.ProbeOutcome.CleanNoRoot,
                DikcizRootGate.classifyProbeOutput(code, output),
            )
        }
        // Missing su start-error path stays CleanNoRoot:
        assertEquals(
            DikcizRootGate.ProbeOutcome.CleanNoRoot,
            DikcizRootGate.classifyProbeStartError(
                IOException("Cannot run program \"su\": error=2, No such file or directory"),
            ),
        )
    }

    // ---- N1: failed saveLocked on turnOff/reset still turns off & purges ----

    @Test
    fun n1_failedSaveOnTurnOffStillSwitchesInMemoryOffAndPurgesBeforeRethrowing() {
        enableRootAt(1_760_000_000_000L)
        val jobId = UUID.randomUUID().toString()
        val jobRecord = JSONObject()
            .put("jobId", jobId)
            .put("idempotencyKey", "n1-job")
            .put("fingerprint", "4".repeat(64))
            .put("state", "completed")
            .put("createdAtMilliseconds", 1_760_000_000_500L)
            .put("expiresAtMilliseconds", 1_760_003_600_500L)
            .put("actorId", "owner")
            .put("cancellationRequested", false)
            .put("commandType", "shell")
            .put("outcomeKnown", true)
            .put(DikcizCommandJobs.KEY_SHELL_ROUTE, "root")
            .put(
                "response",
                JSONObject()
                    .put("type", "result")
                    .put("result", JSONObject().put("executionScope", "root").put("output", "n1-secret")),
            )
        DikcizCommandJobs.seedForTest(jobRecord)

        val controlDir = File(tempFilesDir, "control")
        assertTrue(controlDir.setWritable(false))
        var threw = false
        try {
            DikcizRootGate.turnOff(ownerUi())
        } catch (failure: IOException) {
            threw = failure.message != null || true
        } finally {
            controlDir.setWritable(true)
        }
        assertTrue("expected save failure to propagate", threw)
        assertEquals(
            "in-memory phase must be OffUnchecked even when save fails",
            DikcizRootGate.Phase.OffUnchecked,
            DikcizRootGate.state().phase,
        )
        assertFalse(
            "root job output must still be purged when save fails",
            jobRecord.toString().contains("n1-secret"),
        )

        // Same fail-closed guarantee for reset() when write fails!
        enableRootAt(1_760_000_000_000L)
        DikcizRootGate.writeFileForTest = { _, _ -> throw IOException("simulated reset write error") }
        var resetThrew = false
        try {
            DikcizRootGate.reset(ownerUi())
        } catch (failure: IOException) {
            resetThrew = failure.message != null || true
        } finally {
            DikcizRootGate.writeFileForTest = null
        }
        assertTrue("expected reset save failure to propagate", resetThrew)
        assertEquals(DikcizRootGate.Phase.OffUnchecked, DikcizRootGate.state().phase)
    }

    // ---- N2: repeat turnOn while On ending not-On must purge ----

    @Test
    fun n2_repeatTurnOnWhileOnEndingNotOnPurgesRootWorkAndJobOutput() {
        fun seedRootJob(key: String, secret: String): JSONObject = JSONObject()
            .put("jobId", UUID.randomUUID().toString())
            .put("idempotencyKey", key)
            .put("fingerprint", "5".repeat(64))
            .put("state", "completed")
            .put("createdAtMilliseconds", 1_760_000_000_500L)
            .put("expiresAtMilliseconds", 1_760_003_600_500L)
            .put("actorId", "owner")
            .put("cancellationRequested", false)
            .put("commandType", "shell")
            .put("outcomeKnown", true)
            .put(DikcizCommandJobs.KEY_SHELL_ROUTE, "root")
            .put(
                "response",
                JSONObject()
                    .put("type", "result")
                    .put("result", JSONObject().put("executionScope", "root").put("output", secret)),
            )
            .also { DikcizCommandJobs.seedForTest(it) }

        // Case 1: repeat turnOn while On -> CleanNoRoot (NeverOn) must purge!
        enableRootAt(1_760_000_000_000L)
        val job1 = seedRootJob("n2-job-1", "n2-secret-1")
        DikcizRootGate.probeStarter = ProcessStarter { staticProcess(13, "Permission denied\n") }
        assertEquals(DikcizRootGate.Phase.NeverOn, DikcizRootGate.turnOn(ownerUi()).phase)
        assertFalse(job1.toString().contains("n2-secret-1"))

        // Case 2: repeat turnOn while On -> Unclear (OffUnchecked) must also purge!
        enableRootAt(1_760_000_001_000L)
        val job2 = seedRootJob("n2-job-2", "n2-secret-2")
        DikcizRootGate.probeStarter = ProcessStarter { staticProcess(1, "") }
        assertEquals(DikcizRootGate.Phase.OffUnchecked, DikcizRootGate.turnOn(ownerUi()).phase)
        assertFalse(job2.toString().contains("n2-secret-2"))
    }

    // ---- R1: scoped App one-shot nested child & pipeline killed on turnOn ----

    @Test
    fun r1_scopedAppOneShotSpawningNestedChildAndPipelineKillsChildrenOnTurnOn() {
        assertEquals(DikcizRootGate.Phase.NeverOn, DikcizRootGate.state().phase)
        val killedAppGroups = CopyOnWriteArrayList<Int>()
        DikcizPrivilegedShell.appGroupKiller = { groupId ->
            killedAppGroups.add(groupId)
            // Production calls android.system.Os.kill(-groupId, SIGKILL);
            // Robolectric stubs Os.kill, so let the wrapper's pipe-close
            // handler also prove full group teardown on Linux.
        }
        val pidFile = File(tempFilesDir, "r1-child-pids.txt")
        val realStarter = ProcessStarter { argv ->
            recordedCommands.add(argv)
            val mapped = argv.map { arg ->
                when (arg) {
                    "/system/bin/setsid" -> "/usr/bin/setsid"
                    "/system/bin/sh" -> "/bin/sh"
                    else -> arg.replace("/system/bin/sh", "/bin/sh")
                }
            }
            ProcessBuilder(mapped).redirectErrorStream(true).start()
        }
        val shell = DikcizPrivilegedShell(
            rootAllowed = DikcizRootGate::isGateOn,
            starter = realStarter,
        )
        val preEpochScoped = scoped("eeeeeeeeeeeeeeee", createdAt = 1_700_000_000_000L)
        val script = "(sleep 30 & echo CHILD:\$! >> '${pidFile.absolutePath}'; " +
            "(sleep 30 | cat >/dev/null) & echo PIPE:\$! >> '${pidFile.absolutePath}'; wait)"
        val errorRef = AtomicReference<DikcizAutomationRequestException?>()
        val worker = Thread {
            try {
                DikcizControlPlaneRuntime.runShell(
                    DikcizAutomationCommand(
                        "shell",
                        JSONObject()
                            .put("command", script)
                            .put("backend", "app")
                            .put("timeoutMilliseconds", 15_000),
                        actor = preEpochScoped,
                    ),
                    shell = shell,
                    contextOverride = context,
                )
            } catch (failure: DikcizAutomationRequestException) {
                errorRef.set(failure)
            }
        }.apply { isDaemon = true }
        worker.start()

        val spawnedPids = mutableListOf<Long>()
        try {
            val waitDeadline = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < waitDeadline) {
                if (pidFile.isFile) {
                    val lines = pidFile.readLines()
                    if (lines.any { it.startsWith("CHILD:") } && lines.any { it.startsWith("PIPE:") }) {
                        lines.forEach { line ->
                            line.substringAfter(':').trim().toLongOrNull()?.let { spawnedPids += it }
                        }
                        break
                    }
                }
                Thread.sleep(25)
            }
            assertEquals("expected both CHILD and PIPE pids to be written", 2, spawnedPids.size)
            for (pid in spawnedPids) {
                assertTrue(
                    "spawned child $pid must be alive before turnOn",
                    ProcessHandle.of(pid).map { it.isAlive }.orElse(false),
                )
            }
            // App one-shot MUST NOT register in ownRootProcessGroups!
            assertTrue(
                "App process group must not be registered in ownRootProcessGroups",
                spawnedPids.none { DikcizPrivilegedShell.isOwnRootGroup(it.toInt()) },
            )

            enableRootAt(1_760_000_000_000L)
            worker.join(4_000)
            assertFalse("worker did not terminate on turnOn", worker.isAlive)
            val err = errorRef.get()
            assertNotNull("expected gate refusal on turnOn", err)
            assertTrue(
                "expected suspended or shell_refused, got ${err!!.code}",
                err.code == DikcizRootGate.ERROR_SUSPENDED ||
                    err.code == DikcizRootGate.ERROR_APP_SHELL_REFUSED,
            )
            assertTrue(
                "expected App process group kill (Os.kill(-group, SIGKILL)) to run",
                killedAppGroups.any { it > 1 },
            )
            assertTrue(
                "App group must never enter ownRootProcessGroups",
                killedAppGroups.none { DikcizPrivilegedShell.isOwnRootGroup(it) },
            )

            // Wait briefly for OS reap and verify BOTH nested child and pipeline are DEAD!
            val reapDeadline = System.currentTimeMillis() + 2_000L
            while (System.currentTimeMillis() < reapDeadline) {
                if (spawnedPids.none { ProcessHandle.of(it).map { h -> h.isAlive }.orElse(false) }) {
                    break
                }
                Thread.sleep(25)
            }
            for (pid in spawnedPids) {
                assertFalse(
                    "nested child/pipeline pid $pid survived Root turnOn!",
                    ProcessHandle.of(pid).map { it.isAlive }.orElse(false),
                )
            }
        } finally {
            worker.interrupt()
            for (pid in spawnedPids) {
                ProcessHandle.of(pid).ifPresent { handle ->
                    handle.descendants().forEach(ProcessHandle::destroyForcibly)
                    handle.destroyForcibly()
                }
            }
        }
    }

    // ---- R2: interrupted worker during Root one-shot kills root process group ----

    @Test
    fun r2_interruptedWorkerDuringRootOneShotKillsRootGroup() {
        enableRootAt(1_760_000_000_000L)
        val started = CountDownLatch(1)
        val hanging = ControlledOneShotProcess(
            initialOutput = "DIKCIZ_SHELL_PID:7099\nsecret-before-interrupt\n",
        )
        val starter = ProcessStarter { argv ->
            recordedCommands.add(argv)
            when {
                argv.last() == DikcizPrivilegedShell.ROOT_SHELL_PROBE_COMMAND ->
                    staticProcess(0, "0\n")
                argv.last() == "kill -KILL -- -7099" -> {
                    hanging.closeFromKill()
                    staticProcess(0, "")
                }
                else -> {
                    started.countDown()
                    hanging
                }
            }
        }
        val shell = DikcizPrivilegedShell(
            rootAllowed = DikcizRootGate::isGateOn,
            starter = starter,
        )
        val interruptedCaught = CountDownLatch(1)
        val worker = Thread {
            try {
                DikcizControlPlaneRuntime.runShell(
                    DikcizAutomationCommand(
                        "shell",
                        JSONObject()
                            .put("command", "sleep 60")
                            .put("root", true)
                            .put("timeoutMilliseconds", 10_000),
                        actor = ownerToken(),
                    ),
                    shell = shell,
                    contextOverride = context,
                )
            } catch (failure: InterruptedException) {
                assertNotNull(failure)
                interruptedCaught.countDown()
            }
        }.apply { isDaemon = true }
        worker.start()

        assertTrue("root one-shot did not start", started.await(3, TimeUnit.SECONDS))
        // Wait for DIKCIZ_SHELL_PID:7099 handshake to register group 7099.
        val regDeadline = System.currentTimeMillis() + 2_000L
        while (!DikcizPrivilegedShell.isOwnRootGroup(7099) && System.currentTimeMillis() < regDeadline) {
            Thread.sleep(15)
        }
        assertTrue("group 7099 was not registered", DikcizPrivilegedShell.isOwnRootGroup(7099))

        worker.interrupt()
        worker.join(3_000)
        assertFalse("interrupted worker did not exit", worker.isAlive)
        assertTrue(
            "interrupted Root one-shot MUST kill its root group (kill -KILL -- -7099), saw: $recordedCommands",
            recordedCommands.any { it == listOf("su", "-c", "kill -KILL -- -7099") },
        )
        assertFalse("group 7099 should be unregistered after cleanup", DikcizPrivilegedShell.isOwnRootGroup(7099))
    }

    // ---- R3: allow drawer:app-actions:* and app_menu:action:more; refuse force_stop and confirm ----

    @Test
    fun r3_drawerAppActionsAndMoreAllowedWhileForceStopAndConfirmRefused() {
        val activity = org.robolectric.Robolectric.buildActivity(DikcizHomeActivity::class.java).get()
        // Both ordinary navigation/menu openers MUST be allowed again!
        activity.requireRealOwnerTouchSemantic(
            "drawer:app-actions:com.example.target/com.example.target.MainActivity",
        )
        activity.requireRealOwnerTouchSemantic("app_menu:action:more")
        assertFalse(
            DikcizHomeActivity.isForceStopRealTouchSemanticId(
                "drawer:app-actions:com.example.target/com.example.target.MainActivity",
            ),
        )
        assertFalse(DikcizHomeActivity.isForceStopRealTouchSemanticId("app_menu:action:more"))

        // Only the two force-stop controls MUST be refused!
        for (refusedId in listOf(
            "app_menu:more:force_stop",
            DikcizHomeActivity.SEMANTIC_APP_ACTION_CONFIRM,
        )) {
            assertTrue(DikcizHomeActivity.isForceStopRealTouchSemanticId(refusedId))
            try {
                activity.requireRealOwnerTouchSemantic(refusedId)
                fail("expected real-owner-touch refusal for $refusedId")
            } catch (failure: DikcizAutomationRequestException) {
                assertEquals(DikcizActorPipeline.ERROR_DENIED, failure.code)
            }
        }
    }

    // ---- Probe hint: "cannot execute" is Unclear even with "Permission denied" ----

    @Test
    fun probe_cannotExecuteWithPermissionDeniedIsStillUnclear() {
        for ((code, output) in listOf(
            13 to "su: cannot execute: Permission denied\n",
            1 to "Cannot execute: Permission denied\n",
            1 to "sh: /system/bin/su: cannot execute - Permission denied\n",
        )) {
            assertEquals(
                "exit=$code output='$output' must classify as Unclear (OffUnchecked)",
                DikcizRootGate.ProbeOutcome.Unclear,
                DikcizRootGate.classifyProbeOutput(code, output),
            )
        }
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

    private class ControlledOneShotProcess(initialOutput: String) : Process() {
        private val pipeIn = PipedInputStream(16_384)
        private val pipeOut = PipedOutputStream(pipeIn)
        private val stdin = ByteArrayOutputStream()
        private val err = ByteArrayInputStream(ByteArray(0))
        private val done = CountDownLatch(1)
        @Volatile private var exit = 137

        init {
            pipeOut.write(initialOutput.toByteArray(Charsets.UTF_8))
            pipeOut.flush()
        }

        fun closeFromKill() {
            exit = 137
            runCatching { pipeOut.close() }
            done.countDown()
        }

        fun finishNormally(exitCode: Int = 0) {
            exit = exitCode
            runCatching { pipeOut.close() }
            done.countDown()
        }

        override fun getOutputStream(): OutputStream = stdin
        override fun getInputStream(): InputStream = pipeIn
        override fun getErrorStream(): InputStream = err
        override fun waitFor(): Int {
            done.await()
            return exit
        }
        override fun waitFor(timeout: Long, unit: TimeUnit): Boolean =
            done.await(timeout, unit)
        override fun exitValue(): Int = exit
        override fun destroy() { closeFromKill() }
        override fun destroyForcibly(): Process {
            closeFromKill()
            return this
        }
        override fun isAlive(): Boolean = done.count > 0
    }

    companion object {
        private const val LOCAL_OWNER_ID = "root-review-test"
    }
}
