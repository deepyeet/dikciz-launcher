package org.fossify.home.dikciz

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * D29-9 (4.7.3): shell session ownership, cross-caller isolation,
 * turn-off stop + output dropping (sessions AND finished root jobs),
 * watchdog stop when Root turns on, owner App-session survival, and
 * ordinary NeverOn session cross-connection readability.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class RootSessionTest {
    private val context: Application
        get() = ApplicationProvider.getApplicationContext()

    private lateinit var tempFilesDir: File
    private lateinit var logger: DikcizLogger
    private val killCommands = CopyOnWriteArrayList<List<String>>()

    @Before
    fun setUp() {
        tempFilesDir = Files.createTempDirectory("root-session-test").toFile()
        logger = DikcizLogger("RootSessionTest", File(tempFilesDir, "logs"))
        killCommands.clear()
        DikcizRuntimeState.safeMode = false
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizPrivileged.attach(context)
        DikcizPrivileged.resetForTest()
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

    private fun scoped(id: String, createdAt: Long = 2_000_000_000_000L): DikcizActor =
        DikcizActor.token(
            DikcizRemoteAccess(
                id,
                "scoped-$id",
                setOf(
                    "command.shellSessionStart",
                    "command.shellSessionRead",
                    "command.shellSessionsList",
                    "command.shellSessionStop",
                    "command.shellSessionForget",
                    "command.shellStream",
                    "command.shell",
                ),
                createdAt = createdAt,
            ) { true },
        )

    private fun enableRootAt(epoch: Long = 1_760_000_000_000L) {
        DikcizRootGate.clock = { epoch }
        DikcizRootGate.probeStarter = ProcessStarter {
            staticProcess(0, "uid=0(root)\n")
        }
        assertEquals(DikcizRootGate.Phase.On, DikcizRootGate.turnOn(ownerUi()).phase)
    }

    private fun assertCode(expectedCode: String, block: () -> Unit) {
        try {
            block()
            fail("expected $expectedCode")
        } catch (failure: DikcizAutomationRequestException) {
            assertEquals(expectedCode, failure.code)
        }
    }

    private fun awaitOutput(streamId: String, actor: DikcizActor, needle: String): JSONObject {
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            val page = DikcizShellSessions.execute(
                logger,
                DikcizShellSessions.TYPE_READ,
                JSONObject().put("streamId", streamId).put("cursor", 0),
                actor = actor,
            )
            val events = page.getJSONArray("events")
            for (i in 0 until events.length()) {
                val ev = events.getJSONObject(i)
                if (ev.optString("event") == "output") {
                    val decoded = String(
                        java.util.Base64.getDecoder().decode(ev.getString("outputBase64")),
                        Charsets.UTF_8,
                    )
                    if (decoded.contains(needle)) return page
                }
            }
            Thread.sleep(25)
        }
        fail("timed out waiting for output containing '$needle'")
        error("unreachable")
    }

    @Test
    fun anotherTokenCannotReadListStopOrForgetRootSessionAndTurningOffDropsOutput() {
        enableRootAt(1_760_000_000_000L)
        val rootProcess = ControlledPipeProcess(pid = 4242, initialOutput = "root-secret-line\n")
        val ownerAppProcess = ControlledPipeProcess(pid = 4343, initialOutput = "owner-app-line\n")
        val scopedAppProcess = ControlledPipeProcess(pid = 4444, initialOutput = "scoped-app-line\n")
        DikcizShellSessions.streamStarterForTest = ProcessStarter { argv ->
            val joined = argv.joinToString(" ")
            when {
                argv.first() == "su" -> rootProcess
                joined.contains("owner-app-cmd") -> ownerAppProcess
                else -> scopedAppProcess
            }
        }
        DikcizShellSessions.killStarterForTest = ProcessStarter { argv ->
            killCommands.add(argv)
            if (argv.last() == DikcizPrivilegedShell.ROOT_SHELL_PROBE_COMMAND) {
                staticProcess(0, "0\n")
            } else {
                rootProcess.closeFromKill()
                staticProcess(0, "")
            }
        }

        val starter = scoped("1111111111111111", createdAt = 1_760_000_000_001L)
        val other = scoped("2222222222222222", createdAt = 1_760_000_000_001L)

        // Start a Root session (by starter), an owner App session, and a scoped App session.
        val rootSessionId = DikcizShellSessions.execute(
            logger,
            DikcizShellSessions.TYPE_START,
            JSONObject().put("command", "echo root-secret").put("root", true),
            actor = starter,
        ).getString("streamId")
        val ownerAppId = DikcizShellSessions.execute(
            logger,
            DikcizShellSessions.TYPE_START,
            JSONObject().put("command", "owner-app-cmd").put("root", false),
            actor = ownerToken(),
        ).getString("streamId")
        val scopedAppId = DikcizShellSessions.execute(
            logger,
            DikcizShellSessions.TYPE_START,
            JSONObject().put("command", "scoped-app-cmd").put("root", false),
            actor = starter,
        ).getString("streamId")

        awaitOutput(rootSessionId, starter, "root-secret-line")
        awaitOutput(ownerAppId, ownerToken(), "owner-app-line")
        awaitOutput(scopedAppId, starter, "scoped-app-line")

        // Another token cannot see ANY of these sessions (not even in total count!).
        val otherList = DikcizShellSessions.execute(
            logger,
            DikcizShellSessions.TYPE_LIST,
            JSONObject(),
            actor = other,
        )
        assertEquals(0, otherList.getInt("total"))
        assertEquals(0, otherList.getJSONArray("items").length())
        for (id in listOf(rootSessionId, ownerAppId, scopedAppId)) {
            for (op in listOf(
                DikcizShellSessions.TYPE_READ,
                DikcizShellSessions.TYPE_STOP,
                DikcizShellSessions.TYPE_FORGET,
            )) {
                assertCode("shell_session_not_found") {
                    DikcizShellSessions.execute(
                        logger,
                        op,
                        JSONObject().put("streamId", id),
                        actor = other,
                    )
                }
            }
        }

        // Seed a finished Root-route command job (with output + stdoutTail) to verify job result dropping.
        val jobId = UUID.randomUUID().toString()
        val jobRecord = JSONObject()
            .put("jobId", jobId)
            .put("idempotencyKey", "root-job-1")
            .put("fingerprint", "0".repeat(64))
            .put("state", "completed")
            .put("createdAtMilliseconds", 1_760_000_000_500L)
            .put("expiresAtMilliseconds", 1_760_003_600_500L)
            .put("actorId", "1111111111111111")
            .put("cancellationRequested", false)
            .put("commandType", "shell")
            .put("outcomeKnown", true)
            .put(DikcizCommandJobs.KEY_SHELL_ROUTE, "root")
            .put(DikcizCommandJobs.KEY_STARTED_BY_SCOPED, true)
            .put(DikcizCommandJobs.KEY_STDOUT_TAIL, "secret-job-tail")
            .put(
                "response",
                JSONObject()
                    .put("type", "result")
                    .put(
                        "result",
                        JSONObject()
                            .put("executionScope", "root")
                            .put("backend", "root")
                            .put("exitCode", 0)
                            .put("output", "secret-root-job-output"),
                    ),
            )
        DikcizCommandJobs.seedForTest(jobRecord)

        // Turn Root OFF -> stops Root session (using fixed killOwnRootGroup), stops scoped App session,
        // drops both outputs and drops finished Root job output, while leaving owner's App session alive!
        DikcizRootGate.turnOff(ownerUi())
        assertTrue(
            "expected fixed killOwnRootGroup for pid 4242, saw: $killCommands",
            killCommands.any { it == listOf("su", "-c", "kill -KILL -- -4242") },
        )

        // While Root is off, Root session read/list is refused (requireRoot fails).
        assertCode(DikcizRootGate.ERROR_DISABLED) {
            DikcizShellSessions.execute(
                logger,
                DikcizShellSessions.TYPE_READ,
                JSONObject().put("streamId", rootSessionId),
                actor = ownerToken(),
            )
        }

        // Finished Root job result text and stdoutTail are GONE!
        val jobStatus = DikcizCommandJobs.status(jobRecord)
        assertFalse(jobStatus.has(DikcizCommandJobs.KEY_STDOUT_TAIL))
        assertTrue(jobStatus.getBoolean(DikcizCommandJobs.KEY_OUTPUT_DROPPED))
        val jobResult = jobStatus.getJSONObject("response").getJSONObject("result")
        assertFalse(jobResult.has("output"))
        assertTrue(jobResult.getBoolean(DikcizCommandJobs.KEY_OUTPUT_DROPPED))
        assertFalse(jobStatus.toString().contains("secret-root-job-output"))
        assertFalse(jobStatus.toString().contains("secret-job-tail"))

        // Owner's own App session SURVIVES and retains its output!
        val ownerAppRead = DikcizShellSessions.execute(
            logger,
            DikcizShellSessions.TYPE_READ,
            JSONObject().put("streamId", ownerAppId).put("cursor", 0),
            actor = ownerToken(),
        )
        assertTrue(ownerAppRead.getBoolean("active"))
        assertFalse(ownerAppRead.optBoolean(DikcizShellSessions.KEY_OUTPUT_DROPPED, false))
        assertTrue(ownerAppRead.getJSONArray("events").length() >= 2)

        // Re-enable Root later: the previously stopped Root session's output is STILL GONE!
        enableRootAt(1_760_000_010_000L)
        val afterReEnable = DikcizShellSessions.execute(
            logger,
            DikcizShellSessions.TYPE_READ,
            JSONObject().put("streamId", rootSessionId).put("cursor", 0),
            actor = ownerToken(),
        )
        assertFalse(afterReEnable.getBoolean("active"))
        assertTrue(afterReEnable.getBoolean(DikcizShellSessions.KEY_OUTPUT_DROPPED))
        assertEquals(0, afterReEnable.getJSONArray("events").length())
        assertFalse(afterReEnable.toString().contains("root-secret-line"))

        // Same for the stopped scoped App session: output is gone!
        val scopedAfterReEnable = DikcizShellSessions.execute(
            logger,
            DikcizShellSessions.TYPE_READ,
            JSONObject().put("streamId", scopedAppId).put("cursor", 0),
            actor = ownerToken(),
        )
        assertFalse(scopedAfterReEnable.getBoolean("active"))
        assertTrue(scopedAfterReEnable.getBoolean(DikcizShellSessions.KEY_OUTPUT_DROPPED))
        assertEquals(0, scopedAfterReEnable.getJSONArray("events").length())
        assertFalse(scopedAfterReEnable.toString().contains("scoped-app-line"))

        ownerAppProcess.closeFromKill()
    }

    @Test
    fun ordinaryNeverOnAppSessionRemainsReadableAcrossConnections() {
        assertEquals(DikcizRootGate.Phase.NeverOn, DikcizRootGate.state().phase)
        val process = ControlledPipeProcess(pid = 4545, initialOutput = "ordinary-output\n")
        DikcizShellSessions.streamStarterForTest = ProcessStarter { process }

        val starter = scoped("aaaaaaaaaaaaaaaa", createdAt = 1_700_000_000_000L)
        val reader = scoped("bbbbbbbbbbbbbbbb", createdAt = 1_700_000_000_000L)

        val id = DikcizShellSessions.execute(
            logger,
            DikcizShellSessions.TYPE_START,
            JSONObject().put("command", "echo ordinary").put("root", false),
            actor = starter,
        ).getString("streamId")
        awaitOutput(id, starter, "ordinary-output")

        // Another token with the read cell can list, read, stop and forget it!
        val list = DikcizShellSessions.execute(
            logger,
            DikcizShellSessions.TYPE_LIST,
            JSONObject(),
            actor = reader,
        )
        assertEquals(1, list.getInt("total"))
        val read = awaitOutput(id, reader, "ordinary-output")
        assertTrue(read.getJSONArray("events").length() >= 2)
        DikcizShellSessions.execute(
            logger,
            DikcizShellSessions.TYPE_STOP,
            JSONObject().put("streamId", id),
            actor = reader,
        )
        process.closeFromKill()
    }

    @Test
    fun turningRootOnStopsRunningScopedAppStreamViaWatchdog() {
        assertEquals(DikcizRootGate.Phase.NeverOn, DikcizRootGate.state().phase)
        val process = ControlledPipeProcess(pid = 4646, initialOutput = "before-root-on\n")
        val streams = DikcizShellStreams(
            logger,
            rootAllowed = DikcizRootGate::isGateOn,
            starter = ProcessStarter { process },
        )
        val preEpochScoped = scoped("cccccccccccccccc", createdAt = 1_700_000_000_000L)
        val stream = streams.open(
            "conn-1",
            JSONObject().put("command", "sleep 60").put("root", false),
            actor = preEpochScoped,
            commandType = DikcizShellStreams.TYPE_START,
        )
        val sawOutput = CountDownLatch(1)
        val finished = CountDownLatch(1)
        var completion: JSONObject? = null
        val worker = Thread {
            completion = stream.consume(isAllowed = { true }, abortConnection = {}) { ev ->
                if (ev.optString("event") == "output") sawOutput.countDown()
            }
            finished.countDown()
        }.apply { isDaemon = true }
        worker.start()

        assertTrue("stream did not emit initial output", sawOutput.await(5, TimeUnit.SECONDS))
        // Turn Root ON at epoch > preEpochScoped.createdAt -> watchdog sees requireAppShell fail!
        enableRootAt(1_760_000_000_000L)
        assertTrue(
            "watchdog did not cancel pre-epoch scoped App stream when Root turned on",
            finished.await(5, TimeUnit.SECONDS),
        )
        assertEquals(DikcizShellStreams.STATE_CANCELLED, completion?.getString("state"))
    }

    @Test
    fun turnOffScrubsDiskPersistedRootJobBeforeJobsInitialize() {
        DikcizRootGate.attach(context)
        enableRootAt(1_760_000_000_000L)

        // Simulate a Root job and a non-Root job already persisted on disk from before process restart
        // (DikcizCommandJobs.initialize() has NOT been called).
        val jobsDir = File(context.filesDir, "command-jobs").apply { mkdirs() }
        val rootJobId = UUID.randomUUID().toString()
        val appJobId = UUID.randomUUID().toString()
        val rootJobFile = File(jobsDir, "$rootJobId.json")
        val appJobFile = File(jobsDir, "$appJobId.json")
        try {
            rootJobFile.writeText(
                JSONObject()
                    .put("jobId", rootJobId)
                    .put("idempotencyKey", "disk-root-job")
                    .put("fingerprint", "1".repeat(64))
                    .put("state", "completed")
                    .put("createdAtMilliseconds", 1_760_000_000_500L)
                    .put("expiresAtMilliseconds", 1_760_003_600_500L)
                    .put("actorId", "owner")
                    .put("cancellationRequested", false)
                    .put("commandType", "shell")
                    .put("outcomeKnown", true)
                    .put(DikcizCommandJobs.KEY_SHELL_ROUTE, "root")
                    .put(DikcizCommandJobs.KEY_STDOUT_TAIL, "persisted-root-tail")
                    .put(
                        "response",
                        JSONObject()
                            .put("type", "result")
                            .put(
                                "result",
                                JSONObject()
                                    .put("executionScope", "root")
                                    .put("backend", "root")
                                    .put("output", "persisted-root-secret"),
                            ),
                    ).toString(),
            )
            appJobFile.writeText(
                JSONObject()
                    .put("jobId", appJobId)
                    .put("idempotencyKey", "disk-app-job")
                    .put("fingerprint", "2".repeat(64))
                    .put("state", "completed")
                    .put("createdAtMilliseconds", 1_760_000_000_500L)
                    .put("expiresAtMilliseconds", 1_760_003_600_500L)
                    .put("actorId", "owner")
                    .put("cancellationRequested", false)
                    .put("commandType", "shell")
                    .put("outcomeKnown", true)
                    .put(DikcizCommandJobs.KEY_SHELL_ROUTE, "app")
                    .put(DikcizCommandJobs.KEY_STARTED_BY_SCOPED, false)
                    .put(DikcizCommandJobs.KEY_STDOUT_TAIL, "owner-app-tail")
                    .put(
                        "response",
                        JSONObject()
                            .put("type", "result")
                            .put(
                                "result",
                                JSONObject()
                                    .put("executionScope", "app")
                                    .put("output", "owner-app-output"),
                            ),
                    ).toString(),
            )

            DikcizRootGate.turnOff(ownerUi())

            val scrubbedRoot = rootJobFile.readText()
            assertFalse("root output must be scrubbed on disk", scrubbedRoot.contains("persisted-root-secret"))
            assertFalse("root stdoutTail must be scrubbed on disk", scrubbedRoot.contains("persisted-root-tail"))
            assertTrue(JSONObject(scrubbedRoot).getBoolean(DikcizCommandJobs.KEY_OUTPUT_DROPPED))

            val untouchedApp = appJobFile.readText()
            assertTrue("owner app job output must remain intact", untouchedApp.contains("owner-app-output"))
        } finally {
            rootJobFile.delete()
            appJobFile.delete()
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

    private class ControlledPipeProcess(pid: Int, initialOutput: String) : Process() {
        private val pipeIn = PipedInputStream(16_384)
        private val pipeOut = PipedOutputStream(pipeIn)
        private val stdin = ByteArrayOutputStream()
        private val err = ByteArrayInputStream(ByteArray(0))
        private val closed = CountDownLatch(1)

        init {
            pipeOut.write("DIKCIZ_STREAM_PID:$pid\n$initialOutput".toByteArray(Charsets.UTF_8))
            pipeOut.flush()
        }

        fun closeFromKill() {
            runCatching { pipeOut.close() }
            closed.countDown()
        }

        override fun getOutputStream(): OutputStream = stdin
        override fun getInputStream(): InputStream = pipeIn
        override fun getErrorStream(): InputStream = err
        override fun waitFor(): Int {
            closed.await()
            return 137
        }
        override fun waitFor(timeout: Long, unit: TimeUnit): Boolean =
            closed.await(timeout, unit)
        override fun exitValue(): Int = 137
        override fun destroy() { closeFromKill() }
        override fun destroyForcibly(): Process {
            closeFromKill()
            return this
        }
        override fun isAlive(): Boolean = closed.count > 0
    }
}
