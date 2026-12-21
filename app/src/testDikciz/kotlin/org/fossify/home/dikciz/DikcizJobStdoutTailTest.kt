package org.fossify.home.dikciz

import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * T3-3 live job stdout tail (B14): 8 KiB redacted tail with
 * boundary-safe redaction, multi-thread streaming, jobCancel
 * destroying the child process, terminal retention and actor
 * scoping. Records are seeded directly because JVM unit tests
 * have no Android Context or AtomicFile; the shell path runs a
 * real local process through [DikcizPrivilegedShell].
 */
class DikcizJobStdoutTailTest {
    @After
    fun tearDown() {
        DikcizCommandJobs.resetForTest()
    }

    private fun record(
        state: String = "running",
        actorId: String = "scopedscoped0001",
    ): JSONObject = JSONObject()
        .put("jobId", UUID.randomUUID().toString())
        .put("idempotencyKey", "tail-test")
        .put("fingerprint", "0".repeat(64))
        .put("state", state)
        .put("createdAtMilliseconds", System.currentTimeMillis())
        .put(
            "expiresAtMilliseconds",
            System.currentTimeMillis() + 3_600_000,
        )
        .put("actorId", actorId)
        .put("cancellationRequested", false)
        .put("commandType", "shell")
        .put("outcomeKnown", false)

    private fun scoped(id: String) = DikcizRemoteAccess(
        id, "scoped", setOf("command.jobStatus"),
    ) { true }

    @Test
    fun multiThreadStreamingReturnsNewest8KiBWhileRunning() {
        val buffer = LiveTailBuffer()
        val writers = (0 until 4).map { writer ->
            Thread {
                repeat(64) { index ->
                    val line = "writer$writer-line$index-" +
                        "x".repeat(80) + "\n"
                    val bytes = line.toByteArray(Charsets.UTF_8)
                    buffer.append(bytes, bytes.size)
                }
            }
        }
        writers.forEach(Thread::start)
        writers.forEach(Thread::join)
        buffer.appendText("final-marker-line\n")
        assertTrue(buffer.totalBytes > 20 * 1024)
        assertTrue(buffer.truncated())
        val tail = buffer.snapshotRedactedTail()
        assertTrue(
            tail.toByteArray(Charsets.UTF_8).size <=
                LiveTailBuffer.TAIL_BYTES,
        )
        // Newest content survives in the trailing window.
        assertTrue(tail.contains("final-marker-line"))

        val job = record()
        DikcizCommandJobs.seedForTest(job, buffer)
        val status = DikcizCommandJobs.status(job)
        assertEquals(tail, status.getString("stdoutTail"))
        assertTrue(status.getBoolean("stdoutTailTruncated"))
        assertEquals(
            buffer.totalBytes, status.getLong("stdoutTotalBytes"),
        )
        assertTrue(status.getLong("lastOutputAtMs") > 0)
    }

    @Test
    fun secretStraddling8KiBBoundaryIsFullyRedacted() {
        val buffer = LiveTailBuffer()
        // Place a credential assignment so the secret value
        // straddles the trailing-8KiB slice point of the final
        // window: without the 2 KiB lookbehind redaction window,
        // the tail would start mid-secret and leak its remainder.
        val secret = "s3cr3t.value.that.must.not.leak.0123456789"
        val prefix = "a".repeat(4_000) + "\n"
        val assignment = "token=$secret\n"
        val suffixLength = LiveTailBuffer.TAIL_BYTES -
            (assignment.length - 10)
        val suffix = "b".repeat(suffixLength) + "\n"
        buffer.appendText(prefix)
        buffer.appendText(assignment)
        buffer.appendText(suffix)
        val tail = buffer.snapshotRedactedTail()
        assertFalse(tail, tail.contains(secret))
        assertFalse(tail, tail.contains("must.not.leak"))
        assertFalse(tail, tail.contains("0123456789"))
        assertTrue(
            tail.toByteArray(Charsets.UTF_8).size <=
                LiveTailBuffer.TAIL_BYTES,
        )
    }

    @Test
    fun redactionCoversBearerAndTskeyAndKeepsNewlines() {
        val buffer = LiveTailBuffer()
        buffer.appendText("first line\n")
        buffer.appendText("Authorization: Bearer abcdefghijklmnop\n")
        buffer.appendText("key tskey-api-1234567890abcdef\n")
        buffer.appendText("last line\n")
        val tail = buffer.snapshotRedactedTail()
        assertFalse(tail.contains("abcdefghijklmnop"))
        assertFalse(tail.contains("tskey-api"))
        assertTrue(tail.contains("first line\n"))
        assertTrue(tail.contains("last line"))
        assertFalse(buffer.truncated())
    }

    // detekt: worker thread captures any shell failure into shellFailure so the test thread can assert on it instead of losing it
    @Suppress("TooGenericExceptionCaught")
    @Test
    fun shellOutputStreamsIntoJobTailAndCancelDestroysChild() {
        val job = record()
        val jobId = job.getString("jobId")
        val buffer = LiveTailBuffer()
        DikcizCommandJobs.seedForTest(job, buffer)
        val actor = DikcizActor.job(
            jobId,
            DikcizActor.token(scoped("scopedscoped0001")),
        )
        val finished = CountDownLatch(1)
        var shellResult: DikcizShellResult? = null
        var shellFailure: Exception? = null
        val worker = Thread {
            try {
                shellResult = DikcizActorContext.withActor(actor) {
                    DikcizPrivilegedShell().run(
                        command = "printf 'streamed-line\\n'; " +
                            "sleep 60",
                        useRoot = false,
                        timeoutMilliseconds = 90_000,
                        shellPathOverride = "/bin/sh",
                    )
                }
            } catch (exception: Exception) {
                shellFailure = exception
            } finally {
                finished.countDown()
            }
        }
        worker.isDaemon = true
        worker.start()

        // Output is visible live, while the child still runs.
        val deadline = System.currentTimeMillis() + 10_000
        var liveTail = ""
        while (System.currentTimeMillis() < deadline) {
            liveTail = DikcizCommandJobs.status(job)
                .optString("stdoutTail")
            if (liveTail.contains("streamed-line")) break
            Thread.sleep(50)
        }
        assertTrue(liveTail, liveTail.contains("streamed-line"))
        assertEquals(1L, finished.count)

        DikcizCommandJobs.cancel(job)
        assertTrue(
            "child process was not destroyed by jobCancel",
            finished.await(10, TimeUnit.SECONDS),
        )
        worker.join(10_000)
        assertFalse(worker.isAlive)
        // Destroyed child: shell returns (non-zero) or the wait
        // fails; either way it did not sleep the full minute.
        assertTrue(
            shellResult == null || shellResult!!.exitCode != 0,
        )
        assertTrue(job.getBoolean("cancellationRequested"))
    }

    @Test
    fun terminalRecordRetainsFinalTailAndFreesBuffer() {
        val job = record()
        val buffer = LiveTailBuffer()
        buffer.appendText("final output line\n")
        DikcizCommandJobs.seedForTest(job, buffer)
        job.put("state", "completed").put("outcomeKnown", true)
        DikcizCommandJobs.finish(job)
        assertEquals(
            "final output line\n", job.getString("stdoutTail"),
        )
        assertFalse(job.getBoolean("stdoutTailTruncated"))
        assertEquals(
            "final output line\n".length.toLong(),
            job.getLong("stdoutTotalBytes"),
        )
        // Live buffer freed: a later status read serves the
        // persisted tail, and new output has nowhere to land.
        val status = DikcizCommandJobs.status(job)
        assertEquals(
            "final output line\n", status.getString("stdoutTail"),
        )
        val actor = DikcizActor.job(
            job.getString("jobId"),
            DikcizActor.token(scoped("scopedscoped0001")),
        )
        DikcizActorContext.withActor(actor) {
            DikcizCommandJobs.forwardOutputText("late output\n")
        }
        assertEquals(
            "final output line\n",
            DikcizCommandJobs.status(job).getString("stdoutTail"),
        )
    }

    @Test
    fun otherActorJobStatusRefused() {
        val job = record(actorId = "scopedscoped0001")
        val buffer = LiveTailBuffer()
        buffer.appendText("owner-only output\n")
        DikcizCommandJobs.seedForTest(job, buffer)
        val request = JSONObject()
            .put("jobId", job.getString("jobId"))
        // The owning actor reads it, tail included.
        val own = DikcizCommandJobs.record(
            request, scoped("scopedscoped0001"), null,
        )
        assertTrue(
            DikcizCommandJobs.status(own)
                .getString("stdoutTail")
                .contains("owner-only output"),
        )
        // Another scoped actor is refused before any tail read.
        try {
            DikcizCommandJobs.record(
                request, scoped("scopedscoped0002"), null,
            )
            fail("expected other-actor refusal")
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals(
                DikcizRemotePolicy.ERROR_DENIED, expected.code,
            )
        }
    }

    @Test
    fun playTermuxTailUnsupportedFlagSurfaces() {
        val job = record()
        DikcizCommandJobs.seedForTest(
            job, LiveTailBuffer(), tailUnsupported = true,
        )
        val running = DikcizCommandJobs.status(job)
        assertTrue(
            running.getBoolean("tailUnsupportedOnPlayTermux"),
        )
        job.put("state", "failed")
        DikcizCommandJobs.finish(job)
        assertTrue(job.getBoolean("tailUnsupportedOnPlayTermux"))
    }

    @Test
    fun termuxCompletionOutputForwardsToJobTail() {
        val job = record()
        val buffer = LiveTailBuffer()
        DikcizCommandJobs.seedForTest(job, buffer)
        val actor = DikcizActor.job(
            job.getString("jobId"),
            DikcizActor.token(scoped("scopedscoped0001")),
        )
        DikcizActorContext.withActor(actor) {
            DikcizCommandJobs.forwardOutputText("termux stdout\n")
        }
        assertTrue(
            DikcizCommandJobs.status(job)
                .getString("stdoutTail")
                .contains("termux stdout"),
        )
        // Outside a job, forwarding is a no-op.
        DikcizCommandJobs.forwardOutputText("nobody\n")
        assertFalse(
            DikcizCommandJobs.status(job)
                .getString("stdoutTail").contains("nobody"),
        )
    }
}
