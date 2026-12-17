package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression test for the restart command shape: safeMode must be allowed
 * but not required. When required contained safeMode while allowed did not,
 * every restart request failed validation (missing or unexpected field).
 */
class DikcizRestartCommandKeysTest {
    @Test
    fun requiredKeysAreRequestIdAndTypeOnly() {
        assertEquals(setOf("requestId", "type"), DikcizRestartCommandKeys.REQUIRED)
    }

    @Test
    fun allowedKeysAddOptionalSafeMode() {
        assertEquals(
            setOf("requestId", "type", "safeMode"),
            DikcizRestartCommandKeys.ALLOWED,
        )
        assertTrue(DikcizRestartCommandKeys.ALLOWED.containsAll(DikcizRestartCommandKeys.REQUIRED))
        assertFalse("safeMode" in DikcizRestartCommandKeys.REQUIRED)
    }

    @Test
    fun plainAndSafeModeRestartShapesValidate() {
        // Same predicate requireAllowedKeys applies in the control plane.
        fun validates(keys: Set<String>): Boolean =
            keys.all { it in DikcizRestartCommandKeys.ALLOWED } &&
                DikcizRestartCommandKeys.REQUIRED.all { it in keys }

        assertTrue(validates(setOf("requestId", "type")))
        assertTrue(validates(setOf("requestId", "type", "safeMode")))
        assertFalse(validates(setOf("requestId")))
        assertFalse(validates(setOf("requestId", "type", "safeMode", "unexpected")))
    }
}
