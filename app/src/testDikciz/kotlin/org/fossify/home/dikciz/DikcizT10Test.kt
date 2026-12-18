package org.fossify.home.dikciz

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * T10 lifecycle: self-healing guard, update awareness parsing,
 * token lifecycle classification and dormant grants.
 * Pure logic; transport and Keystore paths share these units.
 */
class DikcizT10Test {
    @Before
    fun installEmptyPolicy() {
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizLifecycle.resetForTest()
        DikcizLifecycleHealth.resetForTest()
    }




    @Test
    fun tokenLifecycleClassification() {
        val now = 1_800_000_000_000L
        val day = 86_400_000L
        val policy = DikcizLifecycle.TokenPolicy(
            expiryWarningDays = 14, rotationAgeDays = 90,
        )
        fun view(
            createdAt: Long = now - day,
            rotatedAt: Long = 0,
            expiresAt: Long = 0,
            enabled: Boolean = true,
            effective: Boolean = true,
            lineageMissing: Boolean = false,
        ) = DikcizLifecycle.tokenLifecycleView(
            createdAt, rotatedAt, expiresAt, enabled, effective,
            lineageMissing, now, policy,
        )
        assertEquals("active", view().state)
        assertEquals(
            "expired",
            view(expiresAt = now - day).state,
        )
        assertEquals(
            "expiring_soon",
            view(expiresAt = now + 3 * day).state,
        )
        assertEquals(3L, view(expiresAt = now + 3 * day).expiresInDays)
        assertEquals(
            "rotation_due",
            view(createdAt = now - 100 * day).state,
        )
        // A recent rotation resets credential age.
        assertEquals(
            "active",
            view(
                createdAt = now - 100 * day,
                rotatedAt = now - day,
            ).state,
        )
        assertEquals("disabled", view(enabled = false).state)
        assertEquals(
            "effectively_disabled",
            view(effective = false).state,
        )
        assertEquals(
            "lineage_missing",
            view(lineageMissing = true).state,
        )
    }

    @Test
    fun crashLoopGuardDegradesAfterBoundedHeals() {
        val now = 1_000_000L
        assertFalse(
            DikcizLifecycle.degradedAfterHeals(
                listOf(now - 1000, now - 2000), now,
            ),
        )
        assertTrue(
            DikcizLifecycle.degradedAfterHeals(
                (1..5).map { now - it * 1000L }, now,
            ),
        )
        // Old heals outside the window do not degrade.
        assertFalse(
            DikcizLifecycle.degradedAfterHeals(
                (1..5).map { now - 700_000L - it }, now,
            ),
        )
    }

    @Test
    fun dormantGateSuspendsPreEpochHoldersOnly() {
        DikcizLifecycle.resetForTest(
            DikcizLifecycle.State(epoch = 1_000),
        )
        val oldToken = DikcizActor.token(
            DikcizRemoteAccess(
                "0123456789abcdef", "old",
                setOf("command.nasBackupRun"),
                createdAt = 500,
            ) { true },
        )
        try {
            DikcizLifecycle.requireNotDormant(oldToken)
            fail("pre-epoch holder must suspend")
        } catch (exception: DikcizAutomationRequestException) {
            assertEquals(
                DikcizLifecycle.ERROR_SUSPENDED, exception.code,
            )
        }
        val newToken = DikcizActor.token(
            DikcizRemoteAccess(
                "0123456789abcdef", "new",
                setOf("command.nasBackupRun"),
                createdAt = 1_500,
            ) { true },
        )
        DikcizLifecycle.requireNotDormant(newToken)
        // Scripts always suspend until reaffirmed (no creation time).
        try {
            DikcizLifecycle.requireNotDormant(
                DikcizActor.script(
                    "backup-script",
                    setOf("commandLifecycle.run"),
                ),
            )
            fail("script holder must suspend")
        } catch (exception: DikcizAutomationRequestException) {
            assertEquals(
                DikcizLifecycle.ERROR_SUSPENDED, exception.code,
            )
        }
        DikcizLifecycle.resetForTest(
            DikcizLifecycle.State(
                epoch = 1_000,
                reaffirmedHolders = setOf(
                    "token:0123456789abcdef", "script:backup-script",
                ),
            ),
        )
        DikcizLifecycle.requireNotDormant(oldToken)
        DikcizLifecycle.requireNotDormant(
            DikcizActor.script(
                "backup-script", setOf("commandLifecycle.run"),
            ),
        )
        // Owner is never suspended.
        DikcizLifecycle.requireNotDormant(
            DikcizActor.ownerUi("lifecycle"),
        )
    }
}
