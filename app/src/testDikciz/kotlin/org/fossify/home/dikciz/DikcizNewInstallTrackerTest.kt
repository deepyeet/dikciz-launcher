package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** P5b-NI1: decay, pre-install guard, tail-slot selection. */
class DikcizNewInstallTrackerTest {

    @Test
    fun decayShapeAndExpiry() {
        assertEquals(1.0, DikcizNewInstallTracker.decay(0.0, 0), 1e-9)
        assertEquals(
            0.3679,
            DikcizNewInstallTracker.decay(60.0, 0),
            1e-3,
        )
        // Monotonic in age and launches.
        assertTrue(
            DikcizNewInstallTracker.decay(5.0, 0) >
                DikcizNewInstallTracker.decay(30.0, 0),
        )
        assertTrue(
            DikcizNewInstallTracker.decay(5.0, 0) >
                DikcizNewInstallTracker.decay(5.0, 1),
        )
        // Active through launch 3 (rep-03), zeroed on launch 4.
        assertTrue(DikcizNewInstallTracker.decay(7.0, 3) >= 0.15)
        assertEquals(0.0, DikcizNewInstallTracker.decay(9.0, 4), 0.0)
        // Hard time expiry.
        assertEquals(0.0, DikcizNewInstallTracker.decay(181.0, 0), 0.0)
        assertEquals(0.0, DikcizNewInstallTracker.decay(-1.0, 0), 0.0)
    }

    @Test
    fun searchBonusWorkedExamples() {
        // Carbon worked examples (launch factor per rep-03).
        assertEquals(
            4,
            DikcizNewInstallTracker.searchBonus(
                DikcizNewInstallTracker.decay(5.0, 0),
            ),
        )
        assertEquals(
            2,
            DikcizNewInstallTracker.searchBonus(
                DikcizNewInstallTracker.decay(30.0, 1),
            ),
        )
        assertEquals(
            1,
            DikcizNewInstallTracker.searchBonus(
                DikcizNewInstallTracker.decay(65.0, 0),
            ),
        )
        assertEquals(0, DikcizNewInstallTracker.searchBonus(0.0))
        assertEquals(4, DikcizNewInstallTracker.searchBonus(10.0))
    }

    @Test
    fun preInstallGuardPreventsBulkBoost() {
        val firstRun = 1_000_000L
        // Installed before the launcher first ran: never boosts.
        assertEquals(
            0.0,
            DikcizNewInstallTracker.decayFromTimestamps(
                firstInstallMs = firstRun - 1,
                launcherFirstRunMs = firstRun,
                nowMs = firstRun + 60_000L,
                launchesSinceInstall = 0,
            ),
            0.0,
        )
        assertEquals(
            0.0,
            DikcizNewInstallTracker.decayFromTimestamps(
                firstInstallMs = 0L,
                launcherFirstRunMs = firstRun,
                nowMs = firstRun,
                launchesSinceInstall = 0,
            ),
            0.0,
        )
        assertTrue(
            DikcizNewInstallTracker.decayFromTimestamps(
                firstInstallMs = firstRun + 60_000L,
                launcherFirstRunMs = firstRun,
                nowMs = firstRun + 120_000L,
                launchesSinceInstall = 0,
            ) > 0.9,
        )
    }

    @Test
    fun tailSlotSelectionRules() {
        fun candidate(
            pkg: String,
            age: Double,
            launches: Int,
            hidden: Boolean = false,
            demoted: Boolean = false,
        ) = DikcizNewInstallTracker.TailCandidate(
            packageName = pkg,
            decay = DikcizNewInstallTracker.decay(age, launches),
            ageMinutes = age,
            launchesSinceInstall = launches,
            hidden = hidden,
            demoted = demoted,
        )
        val fresh = candidate("md.obsidian", 5.0, 0)
        assertEquals(
            fresh,
            DikcizNewInstallTracker.tailSlotCandidate(
                listOf(fresh), alreadyVisible = emptySet(),
            ),
        )
        // Already in slots 0..K-2: never duplicated into tail.
        assertNull(
            DikcizNewInstallTracker.tailSlotCandidate(
                listOf(fresh),
                alreadyVisible = setOf("md.obsidian"),
            ),
        )
        // Expired by age (tail window 120) / launches / flags.
        assertNull(
            DikcizNewInstallTracker.tailSlotCandidate(
                listOf(candidate("md.obsidian", 125.0, 0)),
                alreadyVisible = emptySet(),
            ),
        )
        assertNull(
            DikcizNewInstallTracker.tailSlotCandidate(
                listOf(candidate("md.obsidian", 9.0, 4)),
                alreadyVisible = emptySet(),
            ),
        )
        assertNull(
            DikcizNewInstallTracker.tailSlotCandidate(
                listOf(candidate("md.obsidian", 5.0, 0, hidden = true)),
                alreadyVisible = emptySet(),
            ),
        )
        assertNull(
            DikcizNewInstallTracker.tailSlotCandidate(
                listOf(candidate("md.obsidian", 5.0, 0, demoted = true)),
                alreadyVisible = emptySet(),
            ),
        )
        // Strongest decay wins; deterministic tie-break.
        val weaker = candidate("com.example.weak", 60.0, 0)
        assertEquals(
            fresh,
            DikcizNewInstallTracker.tailSlotCandidate(
                listOf(weaker, fresh), alreadyVisible = emptySet(),
            ),
        )
        assertEquals(
            "Installed 5m ago",
            DikcizNewInstallTracker.whyLabel(5.9),
        )
    }

    @Test
    fun priorCombinerTwoSlopeSaturation() {
        // Bit-identical at R <= 8, compression above, cap 12.
        assertEquals(8, DikcizFrecencyScoring.priorBonusFor(2, 8))
        assertEquals(9, DikcizFrecencyScoring.priorBonusFor(2, 12))
        assertEquals(12, DikcizFrecencyScoring.priorBonusFor(2, 22))
        assertEquals(12, DikcizFrecencyScoring.priorBonusFor(3, 30))
        // Tiers 0/1 never get a prior (cap-08).
        assertEquals(0, DikcizFrecencyScoring.priorBonusFor(0, 30))
        assertEquals(0, DikcizFrecencyScoring.priorBonusFor(1, 30))
    }
}
