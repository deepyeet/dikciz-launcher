package org.fossify.home.dikciz.eval

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P5a-E4 dev-only suite (208 cases: 128 curated + 80 H-dev).
 * This is Carbon's iteration command during P5b constant tuning;
 * it never touches the held-out split. Locked mode compares
 * against search-eval-baseline-v1.json bidirectionally.
 */
class DikcizSearchEvalDevTest {

    companion object {
        internal val dev: EvalCorpus by lazy {
            DikcizSearchEvalCorpusLoader.loadDev()
        }
        internal val outcomes: List<CaseOutcome> by lazy {
            DikcizSearchEvalHarness().evaluateDev(dev)
        }
    }

    @Test
    fun devCorpusIs208Cases() {
        assertEquals(208, outcomes.size)
        assertEquals(
            80,
            outcomes.count { it.case.category == "synthetic-typo" },
        )
    }

    @Test
    fun curatedBaselineLedgerIsBidirectionallyLocked() {
        val failures = DikcizSearchEvalHarness
            .curatedLedgerFailures(outcomes)
        assertTrue(
            "curated ledger drift:\n" + failures.joinToString("\n"),
            failures.isEmpty(),
        )
    }

    @Test
    fun snapshotDevLedgerMatchesMeasuredFailures() {
        val snapshot = DikcizSearchEvalHarness.loadSnapshot()
        val measured = outcomes.filter { !it.desiredMet }
            .map { it.case.id to it.case.targetAdd }
            .sortedBy { it.first }
        val locked = snapshot.devKnownFailLedger
            .map { it.id to it.targetAdd }
            .sortedBy { it.first }
        assertEquals(
            "devKnownFailLedger drift (flip explicitly via " +
                "-Ddikciz.eval.writeSnapshot=true after triage)",
            locked,
            measured,
        )
        assertEquals(208, snapshot.summary.devCases)
    }

    @Test
    fun acceptanceFloorAndCapInvariantHold() {
        val acceptance = outcomes.filter {
            it.case.category == "acceptance"
        }
        assertEquals(8, acceptance.size)
        assertTrue(
            "acceptance failures: " +
                acceptance.filter { !it.desiredMet }
                    .map { it.case.id to it.failures },
            acceptance.all { it.desiredMet },
        )
        assertEquals(0, outcomes.sumOf { it.capViolations })
        val cap = outcomes.filter {
            it.case.category == "cap-invariant"
        }
        assertTrue(
            "cap failures: " +
                cap.filter { !it.desiredMet }
                    .map { it.case.id to it.failures },
            cap.all { it.desiredMet },
        )
    }

    @Test
    fun garbageDenominatorsAreSpecExact() {
        val garbage = DikcizSearchEvalMetrics.garbageStats(outcomes)
        assertEquals(24, garbage.c1Cases)
        assertEquals(12288, garbage.c1Pairs)
        assertEquals(20, garbage.c2Cases)
        assertEquals(10240, garbage.c2Pairs)
        assertEquals(16, garbage.c3Cases)
        assertTrue(garbage.c3ForbiddenPairs >= 48)
    }
}
