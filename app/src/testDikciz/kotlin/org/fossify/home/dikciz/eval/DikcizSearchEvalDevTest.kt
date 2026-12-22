package org.fossify.home.dikciz.eval

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P5a-E4 dev-only suite (345 cases: 145 curated + 200 H-dev;
 * curated includes the 8 Cat D-ext Dev synonym cases).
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
    fun devCorpusIs345Cases() {
        assertEquals(345, outcomes.size)
        assertEquals(
            200,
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
        assertEquals(345, snapshot.summary.devCases)
        assertEquals(dev.corpusVersion, snapshot.corpusVersion)
        // Measured-vs-map (stale-map guard): the baseline Kotlin
        // outcomes the JS script compares against must equal the
        // outcomes measured right now, dev cases exactly.
        val measuredJs = outcomes
            .filter { it.case.jsParityRequired }
            .associate { it.case.id to it.jsOutcome }
        assertEquals(
            "jsParityKotlinOutcomes must be exactly the dev " +
                "jsParityRequired cases (held-out firewall)",
            measuredJs.keys,
            snapshot.jsParityKotlinOutcomes.keys,
        )
        for ((id, outcome) in measuredJs) {
            assertEquals(
                "stale jsParityKotlinOutcomes entry $id",
                outcome,
                snapshot.jsParityKotlinOutcomes[id],
            )
        }
    }

    /**
     * P5a-F1 diagnostics (E6 adjudication): explainApp channel +
     * score for the xyz package mechanism, the feni FairEmail vs
     * Gemini breakdown, and the gemqini channel (W-3). Printed
     * values are transcribed into P5A-BASELINE-REPORT.md; the xyz
     * PACKAGE_SEQUENCE assertion encodes E6's stop condition.
     */
    @Test
    fun explainAppDiagnosticsXyzFeniGemqini() {
        val adapter = ShippedProductionEvalAdapter
        fun log(query: String, label: String, pkg: String) =
            adapter.explainApp(query, label, pkg).also { b ->
                println(
                    "P5A_EXPLAIN query=$query label=$label pkg=$pkg " +
                        "matched=${b.matched} channel=${b.channel} " +
                        "textScore=${b.text.textScore} " +
                        "base=${b.text.baseMatchScore} " +
                        "edits=${b.text.editCount} " +
                        "editPenalty=${b.text.editPenalty} " +
                        "caseAdj=${b.text.caseAdjustment} " +
                        "exactBonus=${b.text.exactBonus} " +
                        "sourcePenalty=${b.text.sourcePenalty} " +
                        "tier=${b.ranking.tier} " +
                        "effective=${b.effectiveSearchScore}",
                )
            }
        val mpv = log("xyz", "mpv", "is.xyz.mpv")
        val bluesky = log("xyz", "Bluesky", "xyz.blueskyweb.app")
        assertEquals(
            "xyz->mpv must be literal package matching",
            "PACKAGE_SEQUENCE",
            mpv.channel.name,
        )
        assertEquals(
            "xyz->Bluesky must be literal package matching",
            "PACKAGE_SEQUENCE",
            bluesky.channel.name,
        )
        log("feni", "FairEmail", "eu.faircode.email")
        log("feni", "Gemini", "com.google.android.apps.bard")
        log("fen", "FairEmail", "eu.faircode.email")
        log("fen", "Gemini", "com.google.android.apps.bard")
        log("gemqini", "Gemini", "com.google.android.apps.bard")
        log("qxzj", "mpv", "is.xyz.mpv")
        log("qxzj", "Bluesky", "xyz.blueskyweb.app")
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
