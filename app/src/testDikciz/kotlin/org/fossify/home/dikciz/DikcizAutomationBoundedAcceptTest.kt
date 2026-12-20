package org.fossify.home.dikciz

import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * OD-10 wave B2: automation-plane accept bound + waitFor poll
 * backoff. The plane itself cannot be constructed on the JVM
 * (Handler is stubbed off-device), so the bound lives in pure
 * components ([DikcizAutomationClientSlots],
 * [DikcizAutomationWorkerPool], [DikcizWaitPollSchedule]) tested
 * behaviorally here, plus source-shape pins for the wiring.
 */
class DikcizAutomationBoundedAcceptTest {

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
    fun clientSlotsCountInFlightReservationsAgainstCap() {
        val slots = DikcizAutomationClientSlots(
            DikcizAutomationControlPlane.MAXIMUM_CLIENT_COUNT,
        )
        repeat(DikcizAutomationControlPlane.MAXIMUM_CLIENT_COUNT) {
            assertTrue(slots.tryReserve())
        }
        // In-flight handshakes hold slots: the next connection is
        // rejected at accept time, before any handshake work.
        assertFalse(slots.tryReserve())
        assertEquals(
            DikcizAutomationControlPlane.MAXIMUM_CLIENT_COUNT,
            slots.reservedCount(),
        )
        // Handshake failure / disconnect releases the slot.
        slots.release()
        assertTrue(slots.tryReserve())
        assertFalse(slots.tryReserve())
    }

    @Test
    fun clientSlotsReleaseNeverWidensCap() {
        val slots = DikcizAutomationClientSlots(1)
        slots.release()
        slots.release()
        assertEquals(0, slots.reservedCount())
        assertTrue(slots.tryReserve())
        assertFalse(slots.tryReserve())
    }

    @Test
    fun clientSlotsConcurrentReserveNeverExceedsCapacity() {
        val capacity = DikcizAutomationControlPlane.MAXIMUM_CLIENT_COUNT
        val slots = DikcizAutomationClientSlots(capacity)
        val contenders = 32
        val gate = CountDownLatch(1)
        val done = CountDownLatch(contenders)
        val succeeded = AtomicInteger()
        val racers = Executors.newFixedThreadPool(contenders)
        try {
            repeat(contenders) {
                racers.execute {
                    gate.await(5, TimeUnit.SECONDS)
                    if (slots.tryReserve()) {
                        succeeded.incrementAndGet()
                    }
                    done.countDown()
                }
            }
            gate.countDown()
            assertTrue(done.await(5, TimeUnit.SECONDS))
            assertEquals(capacity, succeeded.get())
            assertEquals(capacity, slots.reservedCount())
        } finally {
            racers.shutdownNow()
        }
    }

    @Test
    fun workerPoolSizingCoversLegitimateLoad() {
        // One reader + one writer per client slot, plus every
        // shell stream: legitimate work never needs the queue.
        assertEquals(
            DikcizAutomationControlPlane.MAXIMUM_CLIENT_COUNT * 2 +
                DikcizShellStreams.MAXIMUM_STREAM_COUNT,
            DikcizAutomationWorkerPool.MAXIMUM_THREAD_COUNT,
        )
        assertEquals(
            DikcizAutomationControlPlane.MAXIMUM_CLIENT_COUNT * 2,
            DikcizAutomationWorkerPool.QUEUE_CAPACITY,
        )
    }

    @Test
    fun workerPoolIsBoundedAndRejectsOverflow() {
        val logger = DikcizLogger(
            "automation-bounded-accept-test",
            Files.createTempDirectory("automation-bounded-log").toFile(),
        )
        val pool = DikcizAutomationWorkerPool.create(logger)
        val threads = DikcizAutomationWorkerPool.MAXIMUM_THREAD_COUNT
        val queue = DikcizAutomationWorkerPool.QUEUE_CAPACITY
        val entered = CountDownLatch(threads)
        val release = CountDownLatch(1)
        val queuedRan = CountDownLatch(queue)
        val workerName = AtomicReference<String>()
        val workerDaemon = AtomicReference<Boolean>()
        try {
            assertEquals(threads, pool.corePoolSize)
            assertEquals(threads, pool.maximumPoolSize)
            assertEquals(queue, pool.queue.remainingCapacity())

            repeat(threads) {
                pool.execute {
                    workerName.compareAndSet(
                        null, Thread.currentThread().name,
                    )
                    workerDaemon.compareAndSet(
                        null, Thread.currentThread().isDaemon,
                    )
                    entered.countDown()
                    release.await(10, TimeUnit.SECONDS)
                }
            }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            assertTrue(
                workerName.get().startsWith(
                    DikcizAutomationControlPlane.THREAD_NAME_PREFIX,
                ),
            )
            assertEquals(true, workerDaemon.get())

            // Bounded queue absorbs transient overlap only.
            repeat(queue) {
                pool.execute { queuedRan.countDown() }
            }
            assertEquals(0, pool.queue.remainingCapacity())

            // Overflow rejects; the accept path closes that socket
            // instead of spawning another pre-auth thread.
            try {
                pool.execute { fail("overflow task must not run") }
                fail("expected RejectedExecutionException")
            } catch (expected: RejectedExecutionException) {
                assertTrue(expected.message.orEmpty().isNotEmpty())
            }

            release.countDown()
            assertTrue(queuedRan.await(5, TimeUnit.SECONDS))
        } finally {
            release.countDown()
            pool.shutdownNow()
        }
    }

    @Test
    fun waitPollScheduleDoublesFromFiftyToCap() {
        var interval = DikcizWaitPollSchedule.INITIAL_INTERVAL_MILLISECONDS
        assertEquals(50L, interval)
        val sequence = mutableListOf<Long>()
        repeat(6) {
            interval = DikcizWaitPollSchedule.nextIntervalMilliseconds(interval)
            sequence += interval
        }
        assertEquals(listOf(100L, 200L, 400L, 500L, 500L, 500L), sequence)
        assertEquals(
            DikcizAutomationControlPlane.WAIT_POLL_MAXIMUM_INTERVAL_MILLISECONDS,
            DikcizWaitPollSchedule.MAXIMUM_INTERVAL_MILLISECONDS,
        )
    }

    @Test
    fun waitPollCountForMaximumTimeoutDropsFromHundredToFourteen() {
        // Mirror the waitFor loop timeline: immediate first poll,
        // sleep min(interval, remaining), final poll at deadline.
        val timeout =
            DikcizAutomationControlPlane.MAXIMUM_WAIT_TIMEOUT_MILLISECONDS.toLong()
        var elapsed = 0L
        var polls = 0
        var interval = DikcizWaitPollSchedule.INITIAL_INTERVAL_MILLISECONDS
        while (true) {
            polls++
            val remaining = timeout - elapsed
            if (remaining <= 0) break
            elapsed += minOf(interval, remaining)
            interval = DikcizWaitPollSchedule.nextIntervalMilliseconds(interval)
        }
        assertEquals(timeout, elapsed)
        assertEquals(14, polls)
        // The fixed 50 ms schedule this replaced.
        assertTrue(polls < timeout / 50 + 1)
    }

    @Test
    fun acceptPathReservesBeforeDispatchAndReleasesInFinally() {
        val plane = source(
            "kotlin/org/fossify/home/dikciz/" +
                "DikcizAutomationControlPlane.kt",
        )
        assertFalse(
            "unbounded cached pool must not return",
            plane.contains("newCachedThreadPool"),
        )
        assertFalse(
            "cap must not be checked against established clients only",
            plane.contains("clients.size >= MAXIMUM_CLIENT_COUNT"),
        )
        val reserve = plane.indexOf("slots.tryReserve()")
        val dispatch = plane.indexOf("handleClient(socket, pool, slots)")
        assertTrue(reserve >= 0 && dispatch > reserve)
        // Handler releases its slot in finally, covering handshake
        // failure and disconnect; dispatch rejection releases too.
        assertTrue(plane.contains("handleReservedClient(socket, pool)"))
        assertTrue(plane.split("slots.release()").size - 1 >= 3)
        // waitFor still re-checks access on every poll.
        val waitFor = plane.substringAfter("private fun waitForAutomationView")
        assertTrue(waitFor.contains("command.access?.requireCurrent()"))
        assertTrue(
            waitFor.contains(
                "DikcizWaitPollSchedule.nextIntervalMilliseconds",
            ),
        )
    }
}
