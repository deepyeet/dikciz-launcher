package org.fossify.home.dikciz.eval

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P5a-E4 full gate suite (557 cases: 345 dev + 212 held-out).
 * AN-F1 B2: the 8 non-independent alias synonyms are Dev
 * Cat D-ext cases, never held-out evidence; held-out is the
 * pure 212 window set (12 B + 200 H) under strict
 * 0-mismatch aggregate locking (expectedFailCount +
 * ledgerSha256, no curated-mismatch allowance).
 * Held-out firewall: aggregate metrics only; individual held-out
 * failures print only with -Ddikciz.eval.verboseHeldOut=true
 * (E6-only; opening them forces seed/case rotation per spec).
 *
 * Baseline protocol (spec 3.2): run once with
 * -Ddikciz.eval.writeSnapshot=true to measure and lock
 * search-eval-baseline-v1.json, triage, then locked runs compare
 * bidirectionally. Latency is recorded, not equality-locked
 * (guard: median < 15000us; P5b budget <= 2x recorded median).
 */
class DikcizSearchEvalGateTest {

    companion object {
        internal val dev: EvalCorpus by lazy {
            DikcizSearchEvalCorpusLoader.loadDev()
        }
        internal val heldOut: EvalCorpus by lazy {
            DikcizSearchEvalCorpusLoader.loadHeldOut(dev)
        }
        internal val harness = DikcizSearchEvalHarness()
        internal val devOutcomes: List<CaseOutcome> by lazy {
            harness.evaluateDev(dev)
        }
        internal val heldOutOutcomes: List<CaseOutcome> by lazy {
            harness.evaluateHeldOut(dev, heldOut)
        }
        internal val latency: Pair<Long, Long> by lazy {
            harness.measureLatency512(dev)
        }
        internal val summary: EvalSummary by lazy {
            DikcizSearchEvalMetrics.summarize(
                devOutcomes,
                heldOutOutcomes,
                latency.first,
                latency.second,
            )
        }
    }

    private fun writeSnapshotMode(): Boolean =
        System.getProperty("dikciz.eval.writeSnapshot") == "true"

    @Test
    fun fullCorpusIs557CasesWithLockedBaseline() {
        assertEquals(345, devOutcomes.size)
        assertEquals(212, heldOutOutcomes.size)
        assertEquals(557, summary.totalCases)
        assertEquals(0, summary.capViolations)
        println(DikcizSearchEvalMetrics.summaryMarkdown(summary))
        println(
            "knownFailByTargetAdd=${summary.knownFailByTargetAdd}",
        )
        if (System.getProperty("dikciz.eval.verboseHeldOut") ==
            "true"
        ) {
            for (outcome in heldOutOutcomes.filter { !it.desiredMet }) {
                println(
                    "HELDOUT FAIL ${outcome.case.id} " +
                        outcome.failures,
                )
            }
        }
        if (writeSnapshotMode()) {
            // AN-F1 B3: jsParityDivergenceLedger is strictly
            // empty; catalog-only divergences go through the
            // CATALOG_ALIAS_KOTLIN_ONLY exclusion verifier.
            val snapshot = DikcizSearchEvalMetrics.buildSnapshot(
                corpusVersion = dev.corpusVersion,
                recordedAtCommit = System.getProperty(
                    "dikciz.eval.recordedAtCommit",
                ) ?: "unrecorded",
                summary = summary,
                devOutcomes = devOutcomes,
                heldOutOutcomes = heldOutOutcomes,
                jsDivergences = emptyList(),
            )
            DikcizSearchEvalHarness.writeSnapshot(snapshot)
            println(
                "P5A_SNAPSHOT_WRITTEN devFail=" +
                    "${snapshot.devKnownFailLedger.size} " +
                    "heldOutFail=" +
                    "${snapshot.heldOutExpectedFailCount} " +
                    "heldOutSha=${snapshot.heldOutLedgerSha256}",
            )
            // Aggregate-only held-out (B2): dev mismatches print,
            // held-out mismatches are a count, never ids/failures.
            val devCurated = DikcizSearchEvalHarness
                .curatedLedgerFailures(devOutcomes)
            val heldCuratedCount = DikcizSearchEvalHarness
                .curatedLedgerFailures(heldOutOutcomes).size
            println(
                "P5A_CURATED_LEDGER_MISMATCHES dev=" +
                    "${devCurated.size} heldOut=$heldCuratedCount",
            )
            devCurated.forEach { println("P5A_MISMATCH $it") }
            return
        }
        val snapshot = DikcizSearchEvalHarness.loadSnapshot()
        assertEquals(dev.corpusVersion, snapshot.corpusVersion)
        assertEquals(dev.corpusVersion, heldOut.corpusVersion)
        val diffs = summaryDiffs(snapshot.summary, summary)
        assertTrue(
            "baseline summary drift:\n" + diffs.joinToString("\n"),
            diffs.isEmpty(),
        )
        val measuredDevFailing = devOutcomes
            .filter { !it.desiredMet }
            .map { it.case.id to it.case.targetAdd }
            .sortedBy { it.first }
        assertEquals(
            "devKnownFailLedger drift",
            snapshot.devKnownFailLedger
                .map { it.id to it.targetAdd }
                .sortedBy { it.first },
            measuredDevFailing,
        )
        val heldFailing = heldOutOutcomes.filter { !it.desiredMet }
        assertEquals(
            "heldOut expectedFailCount drift",
            snapshot.heldOutExpectedFailCount,
            heldFailing.size,
        )
        assertEquals(
            "heldOut ledger hash drift (aggregate only; " +
                "do not inspect individual held-out failures)",
            snapshot.heldOutLedgerSha256,
            DikcizSearchEvalMetrics.heldOutLedgerSha256(
                heldFailing.map { it.case.id },
            ),
        )
        // Strict 0-mismatch locking (AN-F1 B2): dev curated
        // ledger exact; held-out locked aggregate-only by
        // expectedFailCount + ledgerSha256 above (any change
        // to the failing set breaks the hash). No runtime
        // curated-mismatch allowance remains, and held-out
        // cases are never identified individually.
        val devCurated = DikcizSearchEvalHarness
            .curatedLedgerFailures(devOutcomes)
        assertTrue(
            "curated ledger drift (dev):\n" +
                devCurated.joinToString("\n"),
            devCurated.isEmpty(),
        )
        // AN-F1 B3: divergence ledger strictly empty, and
        // every CATALOG_ALIAS_KOTLIN_ONLY exclusion carries
        // measured evidence matching the locked snapshot.
        // Conditions (2) disabled-Kotlin == JS top-1 and
        // (3) JS desired are verified by
        // the former JS parity checker (removed in D29-5 with the widget scorer); (1) channel/tier,
        // (3) Kotlin desired, and (4) count <= 3 here.
        assertTrue(
            "jsParityDivergenceLedger must be [] (AN-F1 B3)",
            snapshot.jsParityDivergenceLedger.isEmpty(),
        )
        val measuredExclusions = devOutcomes
            .mapNotNull { it.catalogExclusion }
            .sortedBy { it.id }
        assertEquals(
            "jsParityCatalogExclusions drift",
            snapshot.jsParityCatalogExclusions
                .sortedBy { it.id },
            measuredExclusions,
        )
        assertTrue(
            "CATALOG_ALIAS_KOTLIN_ONLY exclusions " +
                "${measuredExclusions.size} > 3 (E6 sign-off)",
            measuredExclusions.size <= 3,
        )
        for (exclusion in measuredExclusions) {
            assertEquals(
                "exclusion class ${exclusion.id}",
                "CATALOG_ALIAS_KOTLIN_ONLY",
                exclusion.exclusionClass,
            )
            assertEquals(
                "exclusion top1 channel ${exclusion.id}",
                "CATALOG_ALIAS",
                exclusion.kotlinTop1Channel,
            )
            assertEquals(
                "exclusion top1 tier ${exclusion.id}",
                3,
                exclusion.kotlinTop1Tier,
            )
            assertTrue(
                "exclusion desired ${exclusion.id}",
                exclusion.kotlinDesiredMet,
            )
        }
        // JS divergence ledger Kotlin side must match measured
        // Kotlin outcomes; JS side is verified by
        // the former JS parity checker (removed in D29-5 with the widget scorer). Ledger entries are
        // dev-only (B2: no held-out ids in the baseline file);
        // held-out parity is locked by outcome-tuple hash.
        val devIds = devOutcomes.map { it.case.id }.toSet()
        for (divergence in snapshot.jsParityDivergenceLedger) {
            assertTrue(
                "js ledger entry is not a dev case (firewall)",
                divergence.id in devIds,
            )
            assertEquals(
                "js ledger kotlin outcome drift ${divergence.id}",
                snapshot.jsParityKotlinOutcomes[divergence.id],
                divergence.kotlin,
            )
        }
        // Measured-vs-map stale guard, dev exactly; held-out by
        // count + tuple hash only.
        val measuredDevJs = devOutcomes
            .filter { it.case.jsParityRequired }
            .associate { it.case.id to it.jsOutcome }
        assertEquals(
            measuredDevJs.keys,
            snapshot.jsParityKotlinOutcomes.keys,
        )
        for ((id, outcome) in measuredDevJs) {
            assertEquals(
                "stale jsParityKotlinOutcomes entry $id",
                outcome,
                snapshot.jsParityKotlinOutcomes[id],
            )
        }
        val measuredHeldJs = heldOutOutcomes
            .filter { it.case.jsParityRequired && it.jsOutcome != null }
            .associate { it.case.id to it.jsOutcome!! }
        assertEquals(
            snapshot.jsParityHeldOutCaseCount,
            measuredHeldJs.size,
        )
        assertEquals(
            "held-out JS-parity outcome hash drift " +
                "(aggregate only)",
            snapshot.jsParityHeldOutKotlinOutcomeSha256,
            DikcizSearchEvalMetrics.jsOutcomesSha256(measuredHeldJs),
        )
    }

    @Test
    fun latencyGuard() {
        println(
            "P5A_LATENCY medianUs=${latency.first} " +
                "p95Us=${latency.second}",
        )
        assertTrue(
            "latency512MedianUs=${latency.first} >= 15000",
            latency.first < 15000,
        )
        assertTrue(latency.first > 0)
    }

    private fun summaryDiffs(
        locked: EvalSummary,
        measured: EvalSummary,
    ): List<String> {
        val diffs = mutableListOf<String>()
        fun check(name: String, a: Any?, b: Any?) {
            if (a != b) diffs.add("$name locked=$a measured=$b")
        }
        check("totalCases", locked.totalCases, measured.totalCases)
        check("devCases", locked.devCases, measured.devCases)
        check(
            "heldOutCases",
            locked.heldOutCases,
            measured.heldOutCases,
        )
        check(
            "desiredPassCount",
            locked.desiredPassCount,
            measured.desiredPassCount,
        )
        check(
            "knownFailCount",
            locked.knownFailCount,
            measured.knownFailCount,
        )
        check(
            "knownFailByTargetAdd",
            locked.knownFailByTargetAdd,
            measured.knownFailByTargetAdd,
        )
        check("top1Overall", locked.top1Overall, measured.top1Overall)
        check(
            "top1ByCategory",
            locked.top1ByCategory,
            measured.top1ByCategory,
        )
        check(
            "devWindowTop1",
            locked.devWindowTop1,
            measured.devWindowTop1,
        )
        check(
            "heldOutWindowTop1",
            locked.heldOutWindowTop1,
            measured.heldOutWindowTop1,
        )
        check(
            "devMinusHeldOutGap",
            locked.devMinusHeldOutGap,
            measured.devMinusHeldOutGap,
        )
        check("mrrOverall", locked.mrrOverall, measured.mrrOverall)
        check("recallAt5", locked.recallAt5, measured.recallAt5)
        check("garbage", locked.garbage, measured.garbage)
        check(
            "capViolations",
            locked.capViolations,
            measured.capViolations,
        )
        check(
            "steadyStateChurn",
            locked.steadyStateChurn,
            measured.steadyStateChurn,
        )
        return diffs
    }
}
