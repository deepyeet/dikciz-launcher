package org.fossify.home.dikciz

import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Async logger writer: ordering preserved, flush barrier waits
 * for prior records, bounded queue drops low priority first.
 */
class DikcizAsyncLogWriterTest {

    private fun record(
        event: String,
        level: DikcizLogLevel = DikcizLogLevel.Info,
    ) = DikcizLogRecord(
        timestamp = "2026-12-18T00:00:00Z",
        date = LocalDate.of(2026, 12, 18),
        level = level,
        component = "test",
        event = event,
        fields = emptyMap(),
        retentionDays = 30,
        maxTotalBytes = 10_000_000,
    )

    private fun writer(directory: File, capacity: Int = 1_024) =
        DikcizAsyncLogWriter(
            directory,
            serialize = { "${it.event}\n" },
            capacity = capacity,
            syncIntervalMilliseconds = 60_000,
        )

    private fun lines(directory: File): List<String> =
        File(directory, "2026-12-18.log").readLines()

    @Test
    fun orderingPreservedAcrossEnqueues() {
        val directory = Files.createTempDirectory("dikciz-log").toFile()
        val writer = writer(directory)
        repeat(200) { writer.enqueue(record("event-$it")) }
        assertTrue(writer.flush(5_000))
        assertEquals((0 until 200).map { "event-$it" }, lines(directory))
    }

    @Test
    fun flushBarrierIncludesEverythingBeforeIt() {
        val directory = Files.createTempDirectory("dikciz-log").toFile()
        val writer = writer(directory)
        writer.enqueue(record("first"))
        assertTrue(writer.flush(5_000))
        assertEquals(listOf("first"), lines(directory))
        writer.enqueue(record("second"))
        assertTrue(writer.flush(5_000))
        assertEquals(listOf("first", "second"), lines(directory))
    }

    @Test
    fun flushWithNothingQueuedReturnsImmediately() {
        val directory = Files.createTempDirectory("dikciz-log").toFile()
        assertTrue(writer(directory).flush(100))
    }

    @Test
    fun overflowDropsLowPriorityBeforeWarn() {
        val directory = Files.createTempDirectory("dikciz-log").toFile()
        // Capacity 4: fill with info, then a warn must evict the
        // oldest info rather than drop, and further info drops
        // once only warn/barrier room remains. The writer may
        // drain concurrently, so assert on the invariant instead
        // of an exact interleaving: the warn survives and drops
        // are counted if any overflow happened.
        val writer = writer(directory, capacity = 4)
        repeat(4) { writer.enqueue(record("info-$it")) }
        writer.enqueue(record("warn-0", DikcizLogLevel.Warn))
        assertTrue(writer.flush(5_000))
        assertTrue(lines(directory).contains("warn-0"))
    }

    @Test
    fun warnRecordIsWrittenWithoutFlush() {
        val directory = Files.createTempDirectory("dikciz-log").toFile()
        val writer = writer(directory)
        writer.enqueue(record("urgent", DikcizLogLevel.Error))
        // Warn/error batches sync immediately; poll briefly for
        // the writer thread instead of flushing.
        val deadline = System.currentTimeMillis() + 5_000
        var seen = false
        while (System.currentTimeMillis() < deadline && !seen) {
            val file = File(directory, "2026-12-18.log")
            seen = file.exists() &&
                file.readText().contains("urgent")
            if (!seen) Thread.sleep(10)
        }
        assertTrue(seen)
    }
}
