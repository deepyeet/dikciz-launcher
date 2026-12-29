package org.fossify.home.dikciz

import android.app.Application
import android.content.ComponentName
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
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
 * D29-9 (4.7.1, 4.7.2, 4.7.5, I-10): Root gate phases, write-before-probe,
 * recording ProcessStarter proving zero `su` while off (including force-stop,
 * app menu, availability checks), probe classification, dormant lineage
 * suspension, destructive-command floor + caps, killOwnRootGroup, downgrade /
 * backup / share / config exclusion, and the two-ProcessBuilder source ratchet.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class RootGateTest {
    private val context: Application
        get() = ApplicationProvider.getApplicationContext()

    private lateinit var tempFilesDir: File
    private lateinit var logger: DikcizLogger
    private val recordedCommands = CopyOnWriteArrayList<List<String>>()

    @Before
    fun setUp() {
        tempFilesDir = Files.createTempDirectory("root-gate-test").toFile()
        logger = DikcizLogger("RootGateTest", File(tempFilesDir, "logs"))
        recordedCommands.clear()
        DikcizRuntimeState.safeMode = false
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizPrivileged.attach(context)
        DikcizPrivileged.resetForTest()
        DikcizRootGate.resetForTest()
        DikcizRootGate.attachFilesDirForTest(tempFilesDir)
        DikcizDormancy.ancestryForTest = null
        DikcizPrivilegedShell.clearOwnRootGroupsForTest()
        DikcizShellSessions.resetForTest()
        DikcizCommandJobs.resetForTest()
    }

    @After
    fun tearDown() {
        DikcizDormancy.ancestryForTest = null
        DikcizPrivilegedShell.clearOwnRootGroupsForTest()
        DikcizShellSessions.resetForTest()
        DikcizCommandJobs.resetForTest()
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

    private fun scoped(
        id: String = "aaaaaaaaaaaaaaaa",
        permissions: Set<String> = setOf("command.shell", "command.shellStream", "command.shellSessionStart"),
        createdAt: Long = 2_000_000_000_000L,
    ) = DikcizActor.token(
        DikcizRemoteAccess(id, "scoped", permissions, createdAt = createdAt) { true },
    )

    private fun recordingStarter(
        responder: (List<String>) -> Process = { fakeProcess(exitCode = 0, stdout = "uid=0(root) gid=0(root)\n") },
    ): ProcessStarter = ProcessStarter { argv ->
        recordedCommands.add(argv)
        responder(argv)
    }

    private fun suCalls(): List<List<String>> =
        recordedCommands.filter { argv ->
            argv.firstOrNull()?.let { it == "su" || it.endsWith("/su") } == true
        }

    private fun assertCode(expectedCode: String, block: () -> Unit) {
        try {
            block()
            fail("expected $expectedCode")
        } catch (failure: DikcizAutomationRequestException) {
            assertEquals(expectedCode, failure.code)
        }
    }

    @Test
    fun gateOffStartsZeroSuAcrossEveryShellForceStopMenuAndAvailabilityPath() {
        val starter = recordingStarter()
        val shell = DikcizPrivilegedShell(
            rootAllowed = DikcizRootGate::isGateOn,
            starter = starter,
        )
        DikcizShellSessions.streamStarterForTest = starter
        DikcizShellSessions.killStarterForTest = starter
        val runner = DikcizAppActionRunner(
            context = context,
            packageManager = context.packageManager,
            logger = logger,
            privilegedShell = shell,
            launchComponent = { false },
            addShortcut = { false },
        )
        val app = DikcizLaunchableApp(
            component = ComponentName("com.example.target", "com.example.target.MainActivity"),
            label = "Target",
            packageName = "com.example.target",
        )

        // Availability checks & app menu open (4.7.2, I-10).
        assertFalse(shell.isRootAvailable())
        assertFalse(runner.isRootAvailable())
        assertNull(runner.forceStopBackend())
        assertFalse(runner.isForceStopAvailable())

        // Direct process-start sites (including default constructor: no default allows root).
        assertCode(DikcizRootGate.ERROR_DISABLED) {
            shell.run("id", useRoot = true)
        }
        assertCode(DikcizRootGate.ERROR_DISABLED) {
            shell.run("id", useRoot = false, shellPathOverride = "/system/bin/su")
        }
        assertCode(DikcizRootGate.ERROR_DISABLED) {
            DikcizPrivilegedShell(starter = starter).run("id", useRoot = true)
        }

        // Headless runtime shell (root=true and backend=root with root absent).
        for (req in listOf(
            JSONObject().put("command", "id").put("root", true),
            JSONObject().put("command", "id").put("backend", "root"),
        )) {
            assertCode(DikcizRootGate.ERROR_DISABLED) {
                DikcizControlPlaneRuntime.runShell(
                    DikcizAutomationCommand("shell", req, actor = ownerToken()),
                    shell = shell,
                    contextOverride = context,
                )
            }
        }

        // Streams and sessions.
        val streams = DikcizShellStreams(
            logger,
            rootAllowed = DikcizRootGate::isGateOn,
            starter = starter,
            killStarter = starter,
        )
        assertCode(DikcizRootGate.ERROR_DISABLED) {
            streams.open(
                "client",
                JSONObject().put("command", "id").put("root", true),
                actor = ownerToken(),
            )
        }
        assertCode(DikcizRootGate.ERROR_DISABLED) {
            DikcizShellSessions.execute(
                logger,
                DikcizShellSessions.TYPE_START,
                JSONObject().put("command", "id").put("root", true),
                actor = ownerToken(),
            )
        }

        // Force-stop (V-20: fails on base).
        assertCode(DikcizRootGate.ERROR_DISABLED) {
            runner.run(DikcizAppActionType.ForceStop, app, actor = scoped())
        }
        assertCode(DikcizRootGate.ERROR_DISABLED) {
            runner.run(DikcizAppActionType.ForceStop, app, actor = ownerUi())
        }

        assertTrue(
            "expected zero su starts while Root is off, saw: ${suCalls()}",
            suCalls().isEmpty(),
        )
    }

    @Test
    fun appMenuUsesCachedProbeOnceWhenRootIsOn() {
        val starter = recordingStarter {
            fakeProcess(exitCode = 0, stdout = "0\n")
        }
        DikcizRootGate.probeStarter = starter
        DikcizRootGate.clock = { 1_750_000_000_000L }
        val onState = DikcizRootGate.turnOn(ownerUi())
        assertEquals(DikcizRootGate.Phase.On, onState.phase)
        assertEquals(1, suCalls().size) // single turnOn probe

        val shell = DikcizPrivilegedShell(
            rootAllowed = DikcizRootGate::isGateOn,
            starter = starter,
        )
        val runner = DikcizAppActionRunner(
            context = context,
            packageManager = context.packageManager,
            logger = logger,
            privilegedShell = shell,
            launchComponent = { false },
            addShortcut = { false },
        )
        // After turnOn, cachedRootProbe is already populated -> 0 extra su calls!
        repeat(5) {
            assertEquals(DikcizAppActionRunner.BACKEND_ROOT, runner.forceStopBackend())
            assertTrue(runner.isForceStopAvailable())
        }
        assertEquals(1, suCalls().size)

        // Simulate fresh process restart with persisted On state -> probes ONCE then caches!
        DikcizRootGate.attachFilesDirForTest(tempFilesDir)
        assertEquals(DikcizRootGate.Phase.On, DikcizRootGate.state().phase)
        recordedCommands.clear()
        repeat(5) {
            assertEquals(DikcizAppActionRunner.BACKEND_ROOT, runner.forceStopBackend())
        }
        assertEquals("expected exactly one cached probe per process", 1, suCalls().size)
    }

    @Test
    fun turnOnWriteBeforeProbeSurvivesMidProbeCrashAsOffUnchecked() {
        val gateFile = File(tempFilesDir, "control/root-gate.json")
        var phaseOnDiskDuringProbe: String? = null
        DikcizRootGate.probeStarter = recordingStarter { argv ->
            assertEquals(listOf("su", "-c", "id"), argv)
            // Disk MUST already hold OffUnchecked before su returns!
            assertTrue("root-gate.json must be written before probing", gateFile.isFile)
            phaseOnDiskDuringProbe = JSONObject(gateFile.readText()).getString("phase")
            throw IllegalStateException("simulated process death during probe")
        }
        val afterCrash = DikcizRootGate.turnOn(ownerUi())
        assertEquals("off_unchecked", phaseOnDiskDuringProbe)
        assertEquals(DikcizRootGate.Phase.OffUnchecked, afterCrash.phase)
        // Fresh load from disk also sees OffUnchecked, never NeverOn.
        DikcizRootGate.attachFilesDirForTest(tempFilesDir)
        assertEquals(DikcizRootGate.Phase.OffUnchecked, DikcizRootGate.state().phase)
    }

    @Test
    fun turnOnClassifiesRefusalMissingSuTimeoutAndUnclear() {
        // 1. Clean Magisk refusal (exit 13 Permission denied) -> NeverOn
        DikcizRootGate.probeStarter = recordingStarter {
            fakeProcess(exitCode = 13, stdout = "Permission denied\n")
        }
        assertEquals(DikcizRootGate.Phase.NeverOn, DikcizRootGate.turnOn(ownerUi()).phase)

        // 2. No su binary (ENOENT IOException) -> NeverOn
        DikcizRootGate.probeStarter = recordingStarter {
            throw IOException("Cannot run program \"su\": error=2, No such file or directory")
        }
        assertEquals(DikcizRootGate.Phase.NeverOn, DikcizRootGate.turnOn(ownerUi()).phase)

        // 3. Timeout -> stays OffUnchecked
        DikcizRootGate.probeTimeoutMilliseconds = 50L
        DikcizRootGate.probeStarter = recordingStarter { hangingProcess() }
        assertEquals(DikcizRootGate.Phase.OffUnchecked, DikcizRootGate.turnOn(ownerUi()).phase)

        // 4. Signal crash (exit 139) -> Unclear -> OffUnchecked
        DikcizRootGate.probeTimeoutMilliseconds = 1_000L
        DikcizRootGate.probeStarter = recordingStarter {
            fakeProcess(exitCode = 139, stdout = "")
        }
        assertEquals(DikcizRootGate.Phase.OffUnchecked, DikcizRootGate.turnOn(ownerUi()).phase)

        // 5. Transient IO error (ENOMEM) -> Unclear -> OffUnchecked
        DikcizRootGate.probeStarter = recordingStarter {
            throw IOException("Cannot allocate memory (error=12)")
        }
        assertEquals(DikcizRootGate.Phase.OffUnchecked, DikcizRootGate.turnOn(ownerUi()).phase)

        // 6. Exit 0 without uid=0 -> Unclear -> OffUnchecked
        DikcizRootGate.probeStarter = recordingStarter {
            fakeProcess(exitCode = 0, stdout = "uid=10234(u0_a234)\n")
        }
        assertEquals(DikcizRootGate.Phase.OffUnchecked, DikcizRootGate.turnOn(ownerUi()).phase)

        // 7. Exit 1 with daemon/timeout hint -> Unclear -> OffUnchecked
        DikcizRootGate.probeStarter = recordingStarter {
            fakeProcess(exitCode = 1, stdout = "su daemon connection timed out\n")
        }
        assertEquals(DikcizRootGate.Phase.OffUnchecked, DikcizRootGate.turnOn(ownerUi()).phase)

        // 8. Clean uid=0 -> On
        DikcizRootGate.clock = { 1_760_000_000_000L }
        DikcizRootGate.probeStarter = recordingStarter {
            fakeProcess(exitCode = 0, stdout = "uid=0(root) gid=0(root) context=u:r:su:s0\n")
        }
        val on = DikcizRootGate.turnOn(ownerUi())
        assertEquals(DikcizRootGate.Phase.On, on.phase)
        assertEquals(1_760_000_000_000L, on.epoch)
    }

    @Test
    fun offAndResetKeepScopedAppShellRefusedUntilCheckReportsNoRoot() {
        DikcizRootGate.clock = { 1_760_000_000_000L }
        DikcizRootGate.probeStarter = recordingStarter {
            fakeProcess(exitCode = 0, stdout = "uid=0(root)\n")
        }
        DikcizRootGate.turnOn(ownerUi())
        assertEquals(DikcizRootGate.Phase.OffUnchecked, DikcizRootGate.turnOff(ownerUi()).phase)

        val scopedActor = scoped(createdAt = 1_760_000_000_001L)
        assertCode(DikcizRootGate.ERROR_APP_SHELL_REFUSED) {
            DikcizRootGate.requireAppShell(scopedActor, holdsRootGrant = true)
        }
        // Reset always writes OffUnchecked, never NeverOn.
        assertEquals(DikcizRootGate.Phase.OffUnchecked, DikcizRootGate.reset(ownerUi()).phase)
        assertCode(DikcizRootGate.ERROR_APP_SHELL_REFUSED) {
            DikcizRootGate.requireAppShell(scopedActor, holdsRootGrant = true)
        }
        // Check while Magisk still grants root -> changes nothing (stays OffUnchecked).
        assertEquals(DikcizRootGate.Phase.OffUnchecked, DikcizRootGate.check(ownerUi()).phase)
        assertCode(DikcizRootGate.ERROR_APP_SHELL_REFUSED) {
            DikcizRootGate.requireAppShell(scopedActor, holdsRootGrant = true)
        }
        // Owner token is still allowed on App route while OffUnchecked (still refused on Root).
        DikcizRootGate.requireAppShell(ownerToken(), holdsRootGrant = true)
        assertCode(DikcizRootGate.ERROR_DISABLED) {
            DikcizRootGate.requireRoot(ownerToken())
        }
        // After owner removes Frecency in Magisk, Check returns clean no-root -> NeverOn.
        DikcizRootGate.probeStarter = recordingStarter {
            fakeProcess(exitCode = 13, stdout = "Permission denied\n")
        }
        assertEquals(DikcizRootGate.Phase.NeverOn, DikcizRootGate.check(ownerUi()).phase)
        DikcizRootGate.requireAppShell(scopedActor, holdsRootGrant = true)

        // Check from NeverOn discovering a pre-existing Magisk grant -> moves to OffUnchecked!
        DikcizRootGate.probeStarter = recordingStarter {
            fakeProcess(exitCode = 0, stdout = "uid=0(root)\n")
        }
        assertEquals(DikcizRootGate.Phase.OffUnchecked, DikcizRootGate.check(ownerUi()).phase)
        assertCode(DikcizRootGate.ERROR_APP_SHELL_REFUSED) {
            DikcizRootGate.requireAppShell(scopedActor, holdsRootGrant = true)
        }
    }

    @Test
    fun damagedFileRefusesEverythingUntilDirectOwnerResetToOffUnchecked() {
        val gateFile = File(tempFilesDir, "control/root-gate.json")
        gateFile.parentFile?.mkdirs()
        for (bad in listOf(
            "{not json",
            """{"version":2,"phase":"on","epoch":1000,"reaffirmedHolders":[]}""",
            """{"version":1,"phase":"on","epoch":0,"reaffirmedHolders":[]}""",
            """{"version":1,"phase":"on","epoch":1000,"extra":true}""",
            """{"version":1,"phase":"damaged","epoch":0,"reaffirmedHolders":[]}""",
        )) {
            gateFile.writeText(bad)
            DikcizRootGate.attachFilesDirForTest(tempFilesDir)
            assertEquals("bad=$bad", DikcizRootGate.Phase.Damaged, DikcizRootGate.state().phase)
            assertCode(DikcizRootGate.ERROR_CORRUPT) { DikcizRootGate.requireRoot(ownerUi()) }
            assertCode(DikcizRootGate.ERROR_CORRUPT) {
                DikcizRootGate.requireAppShell(scoped(), holdsRootGrant = true)
            }
            assertCode(DikcizRootGate.ERROR_CORRUPT) { DikcizRootGate.turnOn(ownerUi()) }
            assertCode(DikcizRootGate.ERROR_CORRUPT) { DikcizRootGate.turnOff(ownerUi()) }
            assertCode(DikcizRootGate.ERROR_CORRUPT) { DikcizRootGate.check(ownerUi()) }
            assertCode(DikcizRootGate.ERROR_CORRUPT) {
                DikcizRootGate.reaffirm(ownerUi(), "aaaaaaaaaaaaaaaa")
            }
        }
        // Reset repairs Damaged -> OffUnchecked (never NeverOn).
        assertEquals(DikcizRootGate.Phase.OffUnchecked, DikcizRootGate.reset(ownerUi()).phase)
        DikcizRootGate.attachFilesDirForTest(tempFilesDir)
        assertEquals(DikcizRootGate.Phase.OffUnchecked, DikcizRootGate.state().phase)
    }

    @Test
    fun stateTransitionsAreStrictlyDirectOwnerUiOnly() {
        val nonDirectActors = listOf(
            ownerToken(),
            scoped(),
            DikcizActor.job("job-1", ownerUi()),
            DikcizActor(DikcizActorKind.OwnerUi, "agentCard", origin = scoped()),
            DikcizActor.htmlWidget("page1:w1"),
            DikcizActor.system("sync"),
        )
        for (actor in nonDirectActors) {
            assertCode(DikcizActorPipeline.ERROR_DENIED) { DikcizRootGate.turnOn(actor) }
            assertCode(DikcizActorPipeline.ERROR_DENIED) { DikcizRootGate.turnOff(actor) }
            assertCode(DikcizActorPipeline.ERROR_DENIED) { DikcizRootGate.check(actor) }
            assertCode(DikcizActorPipeline.ERROR_DENIED) {
                DikcizRootGate.reaffirm(actor, "aaaaaaaaaaaaaaaa")
            }
            assertCode(DikcizActorPipeline.ERROR_DENIED) { DikcizRootGate.reset(actor) }
        }
    }

    @Test
    fun preEpochHolderAndPostEpochChildAreSuspendedUntilReaffirmed() {
        val epoch = 1_760_000_000_000L
        DikcizRootGate.clock = { epoch }
        DikcizRootGate.probeStarter = recordingStarter {
            fakeProcess(exitCode = 0, stdout = "uid=0(root)\n")
        }
        DikcizRootGate.turnOn(ownerUi())

        val parentId = "1111111111111111"
        val childId = "2222222222222222"
        val grandchildId = "3333333333333333"
        val ownerMintedId = "4444444444444444"
        DikcizDormancy.ancestryForTest = { tokenId ->
            when (tokenId) {
                parentId -> emptyList()
                childId -> listOf(parentId to (epoch - 1_000L))
                grandchildId -> listOf(
                    childId to (epoch + 1_000L),
                    parentId to (epoch - 1_000L),
                )
                ownerMintedId -> emptyList()
                "5555555555555555" -> null // unreadable lineage -> fail closed
                else -> listOf("deadbeefdeadbeef" to 0L) // revoked parent -> fail closed
            }
        }

        val preEpochParent = scoped(id = parentId, createdAt = epoch - 1_000L)
        val postEpochChild = scoped(id = childId, createdAt = epoch + 1_000L)
        val postEpochGrandchild = scoped(id = grandchildId, createdAt = epoch + 2_000L)
        val ownerMinted = scoped(id = ownerMintedId, createdAt = epoch + 1_000L)
        val unreadable = scoped(id = "5555555555555555", createdAt = epoch + 1_000L)
        val revokedParent = scoped(id = "6666666666666666", createdAt = epoch + 1_000L)

        // All pre-epoch/descendant/unreadable/revoked-parent tokens suspend on Root AND App shell.
        for (suspended in listOf(preEpochParent, postEpochChild, postEpochGrandchild, unreadable, revokedParent)) {
            assertCode(DikcizRootGate.ERROR_SUSPENDED) { DikcizRootGate.requireRoot(suspended) }
            assertCode(DikcizRootGate.ERROR_SUSPENDED) {
                DikcizRootGate.requireAppShell(suspended, holdsRootGrant = true)
            }
        }
        // Owner-minted post-epoch token passes.
        DikcizRootGate.requireRoot(ownerMinted)
        DikcizRootGate.requireAppShell(ownerMinted, holdsRootGrant = true)

        // Reaffirming the child lifts suspension for the child (not the parent).
        DikcizRootGate.reaffirm(ownerUi(), childId)
        DikcizRootGate.requireRoot(postEpochChild)
        assertCode(DikcizRootGate.ERROR_SUSPENDED) { DikcizRootGate.requireRoot(preEpochParent) }
        assertCode(DikcizRootGate.ERROR_SUSPENDED) { DikcizRootGate.requireRoot(postEpochGrandchild) }

        // Reaffirming the pre-epoch parent lifts suspension for parent and grandchild.
        DikcizRootGate.reaffirm(ownerUi(), "token:$parentId")
        DikcizRootGate.requireRoot(preEpochParent)
        DikcizRootGate.requireRoot(postEpochGrandchild)
    }

    @Test
    fun destructiveCommandsRefusedAndCapsAppliedOnRootRoute() {
        DikcizRootGate.clock = { 1_760_000_000_000L }
        DikcizRootGate.probeStarter = recordingStarter {
            fakeProcess(exitCode = 0, stdout = "uid=0(root)\n")
        }
        DikcizRootGate.turnOn(ownerUi())
        val shell = DikcizPrivilegedShell(
            rootAllowed = DikcizRootGate::isGateOn,
            starter = recordingStarter { fakeProcess(exitCode = 0, stdout = "0\n") },
        )
        for (bad in listOf(
            "pm uninstall com.example.app",
            "pm clear com.example.app",
            "reboot",
            "rm -rf /",
            "mkfs.ext4 /dev/block/sda",
            "dd if=/dev/zero of=/dev/block/sda",
        )) {
            assertCode(DikcizRootGate.ERROR_COMMAND_REFUSED) {
                DikcizControlPlaneRuntime.runShell(
                    DikcizAutomationCommand(
                        "shell",
                        JSONObject().put("command", bad).put("root", true),
                        actor = ownerToken(),
                    ),
                    shell = shell,
                    contextOverride = context,
                )
            }
        }
        // Output cap 256 KiB enforced on Root route even if caller asks for 1 MiB.
        val bigPayload = "A".repeat(DikcizRootGate.MAXIMUM_OUTPUT_BYTES + 4096)
        val bigShell = DikcizPrivilegedShell(
            rootAllowed = DikcizRootGate::isGateOn,
            starter = recordingStarter { argv ->
                if (argv.last() == DikcizPrivilegedShell.ROOT_SHELL_PROBE_COMMAND) {
                    fakeProcess(exitCode = 0, stdout = "0\n")
                } else {
                    fakeProcess(exitCode = 0, stdout = bigPayload)
                }
            },
        )
        val result = DikcizControlPlaneRuntime.runShell(
            DikcizAutomationCommand(
                "shell",
                JSONObject()
                    .put("command", "cat big")
                    .put("root", true)
                    .put(DikcizPrivilegedShell.KEY_MAX_OUTPUT_BYTES, DikcizPrivilegedShell.MAXIMUM_SHELL_OUTPUT_BYTES),
                actor = ownerToken(),
            ),
            shell = bigShell,
            contextOverride = context,
        )
        assertEquals(DikcizRootGate.MAXIMUM_OUTPUT_BYTES, result.getString("output").length)
        assertTrue(result.getBoolean("outputTruncated"))
    }

    @Test
    fun killOwnRootGroupRunsFixedCommandOnlyForRegisteredGroupsEvenWhenOff() {
        val starter = recordingStarter { fakeProcess(exitCode = 0, stdout = "") }
        // Unregistered group or invalid id -> starts zero su.
        DikcizPrivilegedShell.killOwnRootGroup(0, starter)
        DikcizPrivilegedShell.killOwnRootGroup(1, starter)
        DikcizPrivilegedShell.killOwnRootGroup(9999, starter)
        assertTrue(suCalls().isEmpty())

        // Registered own root group -> fixed command runs ONCE even while gate is OffUnchecked.
        DikcizRootGate.reset(ownerUi())
        assertEquals(DikcizRootGate.Phase.OffUnchecked, DikcizRootGate.state().phase)
        DikcizPrivilegedShell.registerOwnRootGroup(4242)
        DikcizPrivilegedShell.killOwnRootGroup(4242, starter)
        assertEquals(listOf(listOf("su", "-c", "kill -KILL -- -4242")), suCalls())

        // Second call for the same group starts nothing (removed atomically).
        DikcizPrivilegedShell.killOwnRootGroup(4242, starter)
        assertEquals(1, suCalls().size)
    }

    @Test
    fun gateFileSurvives0117PrivilegedWriteAndIsExcludedFromBackupShareAndConfig() {
        DikcizRootGate.clock = { 1_760_000_000_000L }
        DikcizRootGate.probeStarter = recordingStarter {
            fakeProcess(exitCode = 0, stdout = "uid=0(root)\n")
        }
        DikcizRootGate.turnOn(ownerUi())
        val gateFile = File(tempFilesDir, "control/root-gate.json")
        assertTrue(gateFile.isFile)
        val beforeBytes = gateFile.readBytes()

        // 0.117 strict privileged.json parser & write only touch privileged.json,
        // leaving root-gate.json untouched and byte-identical.
        val privilegedFile = File(tempFilesDir, "control/privileged.json")
        val privilegedDoc = DikcizPrivileged.toDocument(
            DikcizPrivileged.State(
                accessibility = DikcizPrivileged.GateState(enabled = true, epoch = 1_760_000_000_000L),
            ),
        )
        assertFalse(privilegedDoc.has("root"))
        assertFalse(privilegedDoc.has("rootGate"))
        privilegedFile.writeText(privilegedDoc.toString())
        val reparsed = DikcizPrivileged.parse(JSONObject(privilegedFile.readText()))
        assertTrue(reparsed.accessibility.enabled)
        assertEquals(beforeBytes.toList(), gateFile.readBytes().toList())

        // Excluded from Backup V3 manifest (OUT class, not NAME/IN/FULL).
        val manifest = DikcizBackupManifest.collect(tempFilesDir)
        assertTrue(
            "root-gate.json must not appear in backup manifest",
            manifest.none { it.id.contains("root", ignoreCase = true) },
        )

        // Excluded from config document and share presets.
        val sharedRoot = File(tempFilesDir, "shared-storage").apply { mkdirs() }
        val store = HomeConfigStore(
            HomeStorageEnvironment(
                sharedStorageRoot = sharedRoot,
                appPrivateFilesDir = tempFilesDir,
                hasSharedStorageAccess = { true },
                openAsset = { name -> context.assets.open(name) },
            ),
        )
        val configDoc = store.configurationDocument(store.loadOrCreate()).toString()
        assertFalse(configDoc.contains("root-gate"))
        assertFalse(configDoc.contains("rootGate"))

        // Registered in private-store-fates-v1.json as OUT.
        val fatesStream = javaClass.getResourceAsStream("/private-store-fates-v1.json")
            ?: error("private-store-fates-v1.json missing")
        val stores = JSONObject(fatesStream.bufferedReader().use { it.readText() })
            .getJSONArray("stores")
        val rootGateEntry = (0 until stores.length())
            .map { stores.getJSONObject(it) }
            .firstOrNull {
                it.getString("location") == "filesDir/control" &&
                    it.getString("name") == "root-gate.json"
            }
        assertEquals("OUT", rootGateEntry?.getString("class"))
    }

    @Test
    fun sourceRatchetExactlyTwoProcessBuilderSitesAndZeroRuntimeExec() {
        val candidates = listOf(
            File("src/dikciz/kotlin"),
            File("app/src/dikciz/kotlin"),
        )
        val root = candidates.firstOrNull { it.isDirectory }
            ?: error("app/src/dikciz/kotlin not found from ${File(".").absolutePath}")
        val processBuilderHits = mutableListOf<String>()
        val runtimeExecHits = mutableListOf<String>()
        root.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            file.readLines().forEachIndexed { index, rawLine ->
                val line = rawLine.substringBefore("//")
                if (line.contains("ProcessBuilder(")) {
                    processBuilderHits += "${file.name}:${index + 1}"
                }
                if (Regex("""Runtime\.getRuntime\(\)\.exec\s*\(""").containsMatchIn(line) ||
                    Regex("""\bgetRuntime\(\)\.exec\s*\(""").containsMatchIn(line)
                ) {
                    runtimeExecHits += "${file.name}:${index + 1}"
                }
            }
        }
        assertEquals(
            "expected exactly two ProcessBuilder( sites in app/src/dikciz",
            2,
            processBuilderHits.size,
        )
        assertEquals(
            setOf("DikcizPrivilegedShell.kt", "DikcizShellStreams.kt"),
            processBuilderHits.map { it.substringBefore(":") }.toSet(),
        )
        assertTrue(
            "Runtime.exec is forbidden in app/src/dikciz: $runtimeExecHits",
            runtimeExecHits.isEmpty(),
        )
    }

    @Test
    fun suspendedHoldersEnumeratesRootAndForceStopHoldersAndDescendants() {
        val grants = DikcizRootGate.rootRelevantGrants()
        assertTrue("command.shell" in grants)
        assertTrue("command.shellStream" in grants)
        assertTrue("command.shellSessionStart" in grants)
        assertTrue("command.appAction" in grants)
        assertTrue("command.appAction.action.forceStop" in grants)
        assertFalse("command.appAction.action.launch" in grants)

        val authDir = File(tempFilesDir, "auth").apply { mkdirs() }
        val legacyDir = File(tempFilesDir, "legacy").apply { mkdirs() }
        val auth = DikcizRemoteAccessAuth(authDir, legacyDir, logger)
        auth.setPasswordFromPhone("owner-passphrase-123456".toCharArray())

        // Pre-epoch tokens: shell holder, forceStop holder, and launch-only holder (unrelated).
        val shellCreated = auth.tokenCommandFromPhone(
            JSONObject()
                .put("action", "create")
                .put("name", "shell-holder")
                .put("permissions", org.json.JSONArray().put("command.shell").put("command.remoteTokens")),
        )
        val shellId = shellCreated.getJSONObject("item").getString("id")
        val shellSecret = shellCreated.getString("token")
        val forceStopId = auth.tokenCommandFromPhone(
            JSONObject()
                .put("action", "create")
                .put("name", "forcestop-holder")
                .put("permissions", org.json.JSONArray().put("command.appAction.action.forceStop")),
        ).getJSONObject("item").getString("id")
        val launchOnlyId = auth.tokenCommandFromPhone(
            JSONObject()
                .put("action", "create")
                .put("name", "launch-only")
                .put("permissions", org.json.JSONArray().put("command.appAction.action.launch")),
        ).getJSONObject("item").getString("id")

        Thread.sleep(5)
        val enableEpoch = System.currentTimeMillis()
        DikcizRootGate.clock = { enableEpoch }
        DikcizRootGate.probeStarter = recordingStarter {
            fakeProcess(exitCode = 0, stdout = "uid=0(root)\n")
        }
        DikcizRootGate.turnOn(ownerUi())
        Thread.sleep(5)

        // Pre-epoch shell holder mints a POST-epoch child token; child must also appear suspended!
        val parentAccess = requireNotNull(auth.resolve("Bearer $shellSecret"))
        val childId = auth.executeRemoteCommand(
            commandType = DikcizRemotePolicy.TYPE_TOKENS,
            authorization = "Bearer $shellSecret",
            request = JSONObject()
                .put("action", "create")
                .put("name", "shell-child")
                .put("permissions", org.json.JSONArray().put("command.shell")),
            verifiedAccess = parentAccess,
        ).getJSONObject("item").getString("id")

        val holders = auth.holdersOf(grants)
        val suspended = DikcizRootGate.suspendedHoldersFrom(holders)
        assertTrue("token:$shellId" in suspended)
        assertTrue("token:$forceStopId" in suspended)
        assertTrue("token:$childId" in suspended)
        assertFalse("token:$launchOnlyId" in suspended)

        // Reaffirming the pre-epoch shell parent lifts both parent and child; forceStop stays suspended.
        DikcizRootGate.reaffirm(ownerUi(), shellId)
        val afterParentReaffirm = DikcizRootGate.suspendedHoldersFrom(holders)
        assertFalse("token:$shellId" in afterParentReaffirm)
        assertFalse("token:$childId" in afterParentReaffirm)
        assertTrue("token:$forceStopId" in afterParentReaffirm)
    }

    private fun fakeProcess(exitCode: Int, stdout: String): Process = object : Process() {
        private val input = ByteArrayInputStream(stdout.toByteArray(Charsets.UTF_8))
        private val output = ByteArrayOutputStream()
        private val err = ByteArrayInputStream(ByteArray(0))
        @Volatile private var alive = false
        override fun getOutputStream(): OutputStream = output
        override fun getInputStream(): InputStream = input
        override fun getErrorStream(): InputStream = err
        override fun waitFor(): Int = exitCode
        override fun waitFor(timeout: Long, unit: TimeUnit): Boolean = true
        override fun exitValue(): Int = exitCode
        override fun destroy() { alive = false }
        override fun isAlive(): Boolean = alive
    }

    private fun hangingProcess(): Process = object : Process() {
        private val destroyed = CountDownLatch(1)
        private val output = ByteArrayOutputStream()
        private val err = ByteArrayInputStream(ByteArray(0))
        private val input = object : InputStream() {
            override fun read(): Int {
                destroyed.await(5, TimeUnit.SECONDS)
                return -1
            }
        }
        override fun getOutputStream(): OutputStream = output
        override fun getInputStream(): InputStream = input
        override fun getErrorStream(): InputStream = err
        override fun waitFor(): Int {
            destroyed.await()
            return 137
        }
        override fun waitFor(timeout: Long, unit: TimeUnit): Boolean =
            destroyed.await(timeout, unit)
        override fun exitValue(): Int = 137
        override fun destroy() { destroyed.countDown() }
        override fun destroyForcibly(): Process {
            destroyed.countDown()
            return this
        }
        override fun isAlive(): Boolean = destroyed.count > 0
    }
}
