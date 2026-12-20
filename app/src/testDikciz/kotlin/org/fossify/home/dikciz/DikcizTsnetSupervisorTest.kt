package org.fossify.home.dikciz

import org.fossify.home.dikciz.DikcizTsnetNode.RuntimeState
import org.fossify.home.dikciz.DikcizTsnetSupervisor.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Deterministic unit tests for [DikcizTsnetSupervisor] (PLAN.md v2 FT-2 / B1).
 */
class DikcizTsnetSupervisorTest {

    @Test
    fun transientBackoffStartsAtFiveSecondsAndCapsAtFiveMinutes() {
        val supervisor = DikcizTsnetSupervisor()
        val expected = listOf(5_000L, 15_000L, 45_000L, 120_000L, 300_000L, 300_000L, 300_000L)
        var now = 1_000L
        expected.forEachIndexed { idx, expectedDelay ->
            val actual = supervisor.onStartFailed("tsnet.Up deadline exceeded", now)
            assertEquals("failure #${idx + 1}", expectedDelay, actual)
            val snap = supervisor.snapshot()
            assertEquals(idx + 1, snap.consecutiveFailures)
            assertEquals(now + expectedDelay, snap.nextRetryAtElapsedMs)
            assertEquals("tsnet.Up deadline exceeded", snap.lastFailureError)
            assertFalse(snap.retryBlocked)
            now += expectedDelay
        }
    }

    @Test
    fun onStartSucceededClearsFailuresBackoffAndBlock() {
        val supervisor = DikcizTsnetSupervisor()
        supervisor.onStartFailed("transient_error", 10_000L)
        supervisor.onStartFailed("not_enrolled", 20_000L)
        assertTrue(supervisor.snapshot().retryBlocked)

        supervisor.onStartSucceeded()
        val snap = supervisor.snapshot()
        assertEquals(0, snap.consecutiveFailures)
        assertNull(snap.nextRetryAtElapsedMs)
        assertNull(snap.lastFailureError)
        assertFalse(snap.retryBlocked)
    }

    @Test
    fun nonTransientErrorBlocksWatchdogForeverUntilExplicitReset() {
        for (error in DikcizTsnetSupervisor.NON_TRANSIENT_ERRORS) {
            val supervisor = DikcizTsnetSupervisor()
            val delay = supervisor.onStartFailed(error, 1_000L)
            assertNull(error, delay)
            val blocked = supervisor.snapshot()
            assertTrue(error, blocked.retryBlocked)
            assertNull(error, blocked.nextRetryAtElapsedMs)
            assertEquals(error, error, blocked.lastFailureError)

            // Even far in the future with healthy listeners and FAILED/IDLE state,
            // watchdog must never spin in a retry loop while retryBlocked is true.
            for (state in listOf(RuntimeState.IDLE, RuntimeState.FAILED)) {
                assertEquals(
                    "$error/$state",
                    Action.NONE,
                    supervisor.evaluateWatchdog(
                        nowElapsedMs = 999_999_999L,
                        tsnetEnabled = true,
                        tsnetEnrolled = true,
                        remoteAuthValid = true,
                        tsnetState = state,
                        mcpListening = true,
                        wsListening = true,
                    ),
                )
            }

            // Network change must NOT bypass non-transient block.
            assertFalse(error, supervisor.onNetworkChanged(1_000_000L))
            assertTrue(error, supervisor.snapshot().retryBlocked)

            // Explicit reset unblocks watchdog.
            supervisor.resetNonTransientBlock()
            assertFalse(error, supervisor.snapshot().retryBlocked)
            assertEquals(
                "$error after reset",
                Action.START_TSNET,
                supervisor.evaluateWatchdog(
                    nowElapsedMs = 1_000_001L,
                    tsnetEnabled = true,
                    tsnetEnrolled = true,
                    remoteAuthValid = true,
                    tsnetState = RuntimeState.FAILED,
                    mcpListening = true,
                    wsListening = true,
                ),
            )
        }
    }

    @Test
    fun onNetworkChangedOnlyArmsRetryAfterTransientFailure() {
        val supervisor = DikcizTsnetSupervisor()
        // No prior failure -> no-op, must not arm spurious retry.
        assertFalse(supervisor.onNetworkChanged(5_000L))
        assertNull(supervisor.snapshot().nextRetryAtElapsedMs)

        // After transient failure, backoff delays next retry until 15_000L.
        assertEquals(5_000L, supervisor.onStartFailed("network_unreachable", 10_000L))
        assertEquals(
            Action.NONE,
            supervisor.evaluateWatchdog(
                nowElapsedMs = 12_000L,
                tsnetEnabled = true,
                tsnetEnrolled = true,
                remoteAuthValid = true,
                tsnetState = RuntimeState.FAILED,
                mcpListening = true,
                wsListening = true,
            ),
        )

        // Network change resets backoff and arms immediate retry at 12_500L.
        assertTrue(supervisor.onNetworkChanged(12_500L))
        assertEquals(0, supervisor.snapshot().consecutiveFailures)
        assertEquals(12_500L, supervisor.snapshot().nextRetryAtElapsedMs)
        assertEquals(
            Action.START_TSNET,
            supervisor.evaluateWatchdog(
                nowElapsedMs = 12_500L,
                tsnetEnabled = true,
                tsnetEnrolled = true,
                remoteAuthValid = true,
                tsnetState = RuntimeState.FAILED,
                mcpListening = true,
                wsListening = true,
            ),
        )

        // After success, network change is again a no-op.
        supervisor.onStartSucceeded()
        assertFalse(supervisor.onNetworkChanged(20_000L))
    }

    @Test
    fun deadLoopbackHealsFromIdleFailedAndRunningUnlessDegraded() {
        val supervisor = DikcizTsnetSupervisor()
        for (state in listOf(RuntimeState.IDLE, RuntimeState.FAILED, RuntimeState.RUNNING)) {
            assertEquals(
                "mcp dead in $state",
                Action.HEAL_LOOPBACK_LISTENERS,
                supervisor.evaluateWatchdog(
                    nowElapsedMs = 1_000L,
                    tsnetEnabled = false,
                    tsnetEnrolled = false,
                    remoteAuthValid = false,
                    tsnetState = state,
                    mcpListening = false,
                    wsListening = true,
                    listenersDegraded = false,
                ),
            )
            assertEquals(
                "ws dead in $state",
                Action.HEAL_LOOPBACK_LISTENERS,
                supervisor.evaluateWatchdog(
                    nowElapsedMs = 2_000L,
                    tsnetEnabled = true,
                    tsnetEnrolled = true,
                    remoteAuthValid = true,
                    tsnetState = state,
                    mcpListening = true,
                    wsListening = false,
                    listenersDegraded = false,
                ),
            )
            // Crash-loop guard: listenersDegraded suppresses heal.
            assertEquals(
                "degraded in $state",
                Action.NONE,
                supervisor.evaluateWatchdog(
                    nowElapsedMs = 3_000L,
                    tsnetEnabled = true,
                    tsnetEnrolled = true,
                    remoteAuthValid = true,
                    tsnetState = state,
                    mcpListening = false,
                    wsListening = false,
                    listenersDegraded = true,
                ),
            )
        }
    }

    @Test
    fun splitBrainDetectedSetsOnRunningWithDeadListenerAndClearsOnRecovery() {
        val supervisor = DikcizTsnetSupervisor()

        // IDLE + dead listener is NOT split-brain (tsnet is not up).
        assertEquals(
            Action.HEAL_LOOPBACK_LISTENERS,
            supervisor.evaluateWatchdog(
                nowElapsedMs = 1_000L,
                tsnetEnabled = true,
                tsnetEnrolled = true,
                remoteAuthValid = true,
                tsnetState = RuntimeState.IDLE,
                mcpListening = false,
                wsListening = true,
            ),
        )
        assertFalse(supervisor.snapshot().splitBrainDetected)

        // RUNNING + dead MCP listener -> split-brain detected.
        assertEquals(
            Action.HEAL_LOOPBACK_LISTENERS,
            supervisor.evaluateWatchdog(
                nowElapsedMs = 2_000L,
                tsnetEnabled = true,
                tsnetEnrolled = true,
                remoteAuthValid = true,
                tsnetState = RuntimeState.RUNNING,
                mcpListening = false,
                wsListening = true,
            ),
        )
        assertTrue(supervisor.snapshot().splitBrainDetected)

        // Once listeners recover, split-brain clears automatically.
        assertEquals(
            Action.NONE,
            supervisor.evaluateWatchdog(
                nowElapsedMs = 3_000L,
                tsnetEnabled = true,
                tsnetEnrolled = true,
                remoteAuthValid = true,
                tsnetState = RuntimeState.RUNNING,
                mcpListening = true,
                wsListening = true,
            ),
        )
        assertFalse(supervisor.snapshot().splitBrainDetected)

        // Also clears if tsnet stops while listener is still down.
        supervisor.evaluateWatchdog(
            nowElapsedMs = 4_000L,
            tsnetEnabled = true,
            tsnetEnrolled = true,
            remoteAuthValid = true,
            tsnetState = RuntimeState.RUNNING,
            mcpListening = false,
            wsListening = true,
        )
        assertTrue(supervisor.snapshot().splitBrainDetected)
        supervisor.evaluateWatchdog(
            nowElapsedMs = 5_000L,
            tsnetEnabled = true,
            tsnetEnrolled = true,
            remoteAuthValid = true,
            tsnetState = RuntimeState.IDLE,
            mcpListening = false,
            wsListening = true,
        )
        assertFalse(supervisor.snapshot().splitBrainDetected)
    }

    @Test
    fun onStartSucceededClearsStaleSplitBrainUntilNextWatchdogTick() {
        val supervisor = DikcizTsnetSupervisor()
        supervisor.evaluateWatchdog(
            nowElapsedMs = 1_000L,
            tsnetEnabled = true,
            tsnetEnrolled = true,
            remoteAuthValid = true,
            tsnetState = RuntimeState.RUNNING,
            mcpListening = false,
            wsListening = true,
        )
        assertTrue(supervisor.snapshot().splitBrainDetected)

        // A successful (re)start clears the stale flag at once;
        // snapshot readers must not see split-brain from before
        // the restart while waiting for the next watchdog tick.
        supervisor.onStartSucceeded()
        assertFalse(supervisor.snapshot().splitBrainDetected)

        // The next tick recomputes from live signals: a listener
        // that is still dead under RUNNING re-raises it.
        supervisor.evaluateWatchdog(
            nowElapsedMs = 2_000L,
            tsnetEnabled = true,
            tsnetEnrolled = true,
            remoteAuthValid = true,
            tsnetState = RuntimeState.RUNNING,
            mcpListening = false,
            wsListening = true,
        )
        assertTrue(supervisor.snapshot().splitBrainDetected)
    }

    @Test
    fun watchdogRespectsPrerequisitesAndStartingState() {
        val supervisor = DikcizTsnetSupervisor()
        assertEquals(
            Action.NONE,
            supervisor.evaluateWatchdog(
                nowElapsedMs = 1_000L,
                tsnetEnabled = true,
                tsnetEnrolled = true,
                remoteAuthValid = true,
                tsnetState = RuntimeState.STARTING,
                mcpListening = true,
                wsListening = true,
            ),
        )
        assertEquals(
            Action.NONE,
            supervisor.evaluateWatchdog(
                nowElapsedMs = 1_000L,
                tsnetEnabled = true,
                tsnetEnrolled = true,
                remoteAuthValid = false,
                tsnetState = RuntimeState.IDLE,
                mcpListening = true,
                wsListening = true,
            ),
        )
        assertEquals(
            Action.NONE,
            supervisor.evaluateWatchdog(
                nowElapsedMs = 1_000L,
                tsnetEnabled = true,
                tsnetEnrolled = false,
                remoteAuthValid = true,
                tsnetState = RuntimeState.IDLE,
                mcpListening = true,
                wsListening = true,
            ),
        )
        assertEquals(
            Action.START_TSNET,
            supervisor.evaluateWatchdog(
                nowElapsedMs = 1_000L,
                tsnetEnabled = true,
                tsnetEnrolled = true,
                remoteAuthValid = true,
                tsnetState = RuntimeState.IDLE,
                mcpListening = true,
                wsListening = true,
            ),
        )
    }
}
