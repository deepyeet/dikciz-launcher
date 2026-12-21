package org.fossify.home.dikciz

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * P1-T4/NB3 crash-loop guard: >=3 uncaught crashes in 10 minutes
 * arms one-shot Safe Mode; version/install change and intentional
 * restart reset the ring.
 */
class DikcizCrashLoopGuardTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private var now = 1_000_000L

    private fun guard(): DikcizCrashLoopGuard = DikcizCrashLoopGuard(
        File(temporary.root, DikcizCrashLoopGuard.STATE_FILE_NAME),
    ) { now }

    @Test
    fun twoCrashesInTenMinutesBootNormally() {
        val guard = guard()
        assertFalse(guard.recordCrash(10601L, 100L))
        now += 60_000L
        assertFalse(guard.recordCrash(10601L, 100L))
        assertFalse(guard.consumeAutoSafeMode(10601L, 100L))
    }

    @Test
    fun threeCrashesInTenMinutesArmOneShotSafeMode() {
        val guard = guard()
        guard.recordCrash(10601L, 100L)
        now += 120_000L
        guard.recordCrash(10601L, 100L)
        now += 120_000L
        assertTrue(guard.recordCrash(10601L, 100L))
        assertTrue(guard.consumeAutoSafeMode(10601L, 100L))
        // One-shot: Safe Mode boot does not re-arm itself.
        assertFalse(guard.consumeAutoSafeMode(10601L, 100L))
    }

    @Test
    fun threeCrashesSpreadOverFifteenMinutesBootNormally() {
        val guard = guard()
        guard.recordCrash(10601L, 100L)
        now += 450_000L
        guard.recordCrash(10601L, 100L)
        now += 450_000L
        assertFalse(guard.recordCrash(10601L, 100L))
        assertFalse(guard.consumeAutoSafeMode(10601L, 100L))
    }

    @Test
    fun versionBumpAndIntentionalRestartResetTheRing() {
        val guard = guard()
        guard.recordCrash(10601L, 100L)
        now += 60_000L
        guard.recordCrash(10601L, 100L)
        // Update: old build's ring must not carry over.
        now += 60_000L
        assertFalse(guard.recordCrash(10700L, 200L))
        assertFalse(guard.consumeAutoSafeMode(10700L, 200L))

        // Arm, then an update disarms before next boot.
        now += 60_000L
        guard.recordCrash(10700L, 200L)
        now += 60_000L
        assertTrue(guard.recordCrash(10700L, 200L))
        assertFalse(guard.consumeAutoSafeMode(10800L, 300L))

        // Intentional frecency_restart resets.
        guard.recordCrash(10800L, 300L)
        now += 60_000L
        guard.recordCrash(10800L, 300L)
        guard.reset(10800L, 300L)
        now += 60_000L
        assertFalse(guard.recordCrash(10800L, 300L))
        assertFalse(guard.consumeAutoSafeMode(10800L, 300L))
    }
}
