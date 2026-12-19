package org.fossify.home.dikciz

import java.io.BufferedOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Before

/**
 * 0.41.2 crash fix + T1b review blockers: broken-pipe worker
 * survival, known-before disk preservation, scoped-undo write
 * authority, audit probe attribution, crash-handler bounds.
 */
class DikcizCrashFixTest {
    @Before
    fun installEmptyPolicy() {
        // Policy fails closed unattached; production attaches in
        // Application.onCreate, tests install the empty document.
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
    }


    private fun logger(): DikcizLogger =
        DikcizLogger("test", Files.createTempDirectory("crash-fix-log").toFile())

    /**
     * Regression: client disconnects (RST) mid-response; the
     * handler's write/flush throws broken pipe, its error-response
     * write throws again, and neither escapes the worker. The
     * listener then serves the next client normally. This is the
     * exact shape that killed the launcher on dikciz-mcp threads.
     */
    @Test
    fun clientDisconnectMidResponseDoesNotEscapeWorker() {
        val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        val pool = Executors.newFixedThreadPool(
            2,
            DikcizWorkerGuard.threadFactory("dikciz-mcp-test-", logger(), "test_worker_failed"),
        )
        try {
            // First connection: client vanishes mid-response.
            val first = pool.submit {
                val socket = server.accept()
                DikcizWorkerGuard.runGuarded(logger(), "test_worker_failed") {
                    socket.use { connection ->
                        val output = BufferedOutputStream(connection.getOutputStream())
                        try {
                            val chunk = ByteArray(64 * 1024) { 'x'.code.toByte() }
                            repeat(200) {
                                output.write(chunk)
                                output.flush()
                            }
                        } catch (exception: java.io.IOException) {
                            // Error response to a dead client: also
                            // throws; must be swallowed, not escape.
                            try {
                                output.write("error".toByteArray())
                                output.flush()
                            } catch (_: java.io.IOException) {
                                // Expected: client already gone.
                            }
                            throw exception
                        }
                    }
                }
            }
            Socket(InetAddress.getLoopbackAddress(), server.localPort).use { client ->
                client.setSoLinger(true, 0)
            }
            // Worker task completes (does not throw / hang).
            first.get(10, TimeUnit.SECONDS)

            // Listener still serves: second client gets its response.
            val second = pool.submit {
                val socket = server.accept()
                DikcizWorkerGuard.runGuarded(logger(), "test_worker_failed") {
                    socket.use { connection ->
                        val output = BufferedOutputStream(connection.getOutputStream())
                        output.write("ok".toByteArray())
                        output.flush()
                    }
                }
            }
            Socket(InetAddress.getLoopbackAddress(), server.localPort).use { client ->
                client.soTimeout = 5000
                val received = client.getInputStream().readBytes().decodeToString()
                assertEquals("ok", received)
            }
            second.get(10, TimeUnit.SECONDS)
        } finally {
            pool.shutdownNow()
            server.close()
        }
    }

    @Test
    fun workerThreadFactoryInstallsBackstopHandler() {
        val thread = DikcizWorkerGuard.threadFactory(
            "dikciz-mcp-", logger(), "test_worker_failed",
        ).newThread { throw IllegalStateException("boom") }
        assertTrue(thread.name.startsWith("dikciz-mcp-"))
        assertTrue(thread.isDaemon)
        assertNotNull(thread.uncaughtExceptionHandler)
        thread.start()
        thread.join(5000)
        assertFalse(thread.isAlive)
    }

    @Test
    fun knownBeforeOverwriteJournalsDiskDocumentAsPreimage() {
        // Decision: any divergence from the overwriting revision
        // must be preserved, suppression branch included; identical
        // revisions destroy nothing.
        assertTrue(
            DikcizUndo.shouldJournalDiskBeforeOverwrite("sha256:disk", "sha256:after"),
        )
        assertFalse(
            DikcizUndo.shouldJournalDiskBeforeOverwrite("sha256:same", "sha256:same"),
        )
        // Integration shape: the journaled pre-image is the disk
        // document itself, so undo restores the external edit —
        // not the stale knownBefore model.
        val dir = Files.createTempDirectory("known-before-test").toFile()
        val journal = DikcizUndoJournal(File(dir, "journal"))
        val diskDocument = JSONObject()
            .put("launcher", JSONObject().put("home", JSONObject().put("selectedPageId", "p1")))
            .put("externalEdit", "must-survive")
        val entry = journal.appendCommitted(
            DikcizUndoContext(
                actorLabel = "externalFile:config",
                actorKind = "externalFile",
                commandType = "externalEdit",
                summary = "External configuration edit overwritten by a stale-model save",
            ),
            diskDocument,
            "sha256:after",
        )
        assertNotNull(entry)
        assertEquals("must-survive", journal.preimage(entry!!).optString("externalEdit"))
        assertEquals("sha256:after", entry.afterRevision)
    }

    @Test
    fun scopedUndoAuthorityRequiresConfigWriteGrant() {
        // command.undoApply alone: no config authority, diverged and
        // hard-privilege restores denied.
        val undoOnly = DikcizActor.token(
            DikcizRemoteAccess(
                "undoonlyundoonly", "undo-only",
                setOf("command.undoApply"),
            ) { true },
        )
        assertFalse(DikcizUndoCommands.hasConfigWriteAuthority(undoOnly))
        assertFalse(
            DikcizUndoCommands.mayApplyUndo(
                owner = false,
                configAuthority = DikcizUndoCommands.hasConfigWriteAuthority(undoOnly),
                diverged = true,
                hardPrivilege = false,
            ),
        )
        assertFalse(
            DikcizUndoCommands.mayApplyUndo(
                owner = false,
                configAuthority = DikcizUndoCommands.hasConfigWriteAuthority(undoOnly),
                diverged = false,
                hardPrivilege = true,
            ),
        )
        // Own non-diverged, non-hard entry still applies.
        assertTrue(
            DikcizUndoCommands.mayApplyUndo(
                owner = false, configAuthority = false,
                diverged = false, hardPrivilege = false,
            ),
        )
        // Config write-class grant (explicit command.configReplace)
        // is authority; owner always is.
        val configWriter = DikcizActor.token(
            DikcizRemoteAccess(
                "configwriter0000", "config-writer",
                setOf("command.configReplace"),
            ) { true },
        )
        assertTrue(DikcizUndoCommands.hasConfigWriteAuthority(configWriter))
        assertTrue(
            DikcizUndoCommands.hasConfigWriteAuthority(DikcizActor.ownerUi("test")),
        )
        assertFalse(DikcizUndoCommands.hasConfigWriteAuthority(null))
    }

    @Test
    fun allowsCommandProbeDoesNotRecordAuthorizedBy() {
        val actor = DikcizActor.token(
            DikcizRemoteAccess(
                "probeactorprobe0", "probe",
                setOf("command.undoApply", "command.configReplace"),
            ) { true },
        )
        val frame = DikcizAuditContext.Frame("activity", "undoApply")
        DikcizAuditContext.withFrame(frame) {
            // Probe inside the handler (authority check) must not
            // attribute the undoApply row to the probed grant.
            assertTrue(DikcizActorPipeline.allowsCommand(actor, "configReplace", null))
            assertNull(frame.authorizedBy)
            // Probing the traced type itself must not record either.
            assertTrue(DikcizActorPipeline.allowsCommand(actor, "undoApply", null))
            assertNull(frame.authorizedBy)
            // The execution-time check records.
            DikcizActorPipeline.requireCommand(actor, "undoApply", null)
            assertEquals("command.undoApply", frame.authorizedBy)
            // A later probe cannot overwrite it.
            assertTrue(DikcizActorPipeline.allowsCommand(actor, "configReplace", null))
            assertEquals("command.undoApply", frame.authorizedBy)
        }
    }

    @Test
    fun crashStackIsBoundedAndMessagesRedacted() {
        var deep: Throwable = IllegalStateException(
            "token=supersecretvalue1234567890 Bearer abcdefghijklmnopqrstuvwxyz0123456789",
        )
        repeat(50) { deep = RuntimeException("wrap $it", deep) }
        val stack = DikcizCrashHandler.boundedStackTrace(deep, 4000)
        assertTrue(stack.length <= 4000)
        assertFalse(stack.contains("supersecretvalue"))
        assertFalse(stack.contains("abcdefghijklmnopqrstuvwxyz0123456789"))
        assertEquals(
            "plain failure",
            DikcizCrashHandler.redactMessage("plain failure"),
        )
        assertTrue(
            DikcizCrashHandler.redactMessage("x".repeat(1000)).length <= 300,
        )
    }
}
