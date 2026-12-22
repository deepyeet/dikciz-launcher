package org.fossify.home.dikciz.eval

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** P5a-E2 pure metric unit tests (no production scorer). */
class DikcizSearchEvalMetricsTest {

    private fun outcome(
        id: String,
        category: String,
        met: Boolean,
        ranked: List<String> = emptyList(),
        target: String? = null,
        top1: String? = null,
        matchCount: Int = 0,
        forbidden: Int = 0,
        mustNotAppear: List<String> = emptyList(),
    ): CaseOutcome = CaseOutcome(
        case = EvalCase(
            id = id,
            kind = "ranking",
            category = category,
            query = "q",
            poolRef = "core-124",
            targetPackage = target,
            desired = EvalDesired(
                top1 = top1,
                mustNotAppear = mustNotAppear,
            ),
            baselineStatus = if (met) "PASS" else "KNOWN_FAIL",
            baselineReason = "test",
            targetAdd = if (met) null else "P5b-Add5",
            gateClass = if (met) "BLOCKING_NOW" else "P5B_GATE",
            jsParityRequired = false,
        ),
        desiredMet = met,
        failures = if (met) emptyList() else listOf("x"),
        rankedPackages = ranked,
        matchCount = matchCount,
        forbiddenPresentCount = forbidden,
    )

    @Test
    fun top1MrrRecallMath() {
        val outcomes = listOf(
            outcome(
                "a", "acceptance", true,
                ranked = listOf("p1", "p2"), target = "p1", top1 = "p1",
            ),
            outcome(
                "b", "acceptance", false,
                ranked = listOf("p2", "p1"), target = "p1", top1 = "p1",
            ),
            outcome(
                "c", "acceptance", false,
                ranked = listOf("p2"), target = "p1", top1 = "p1",
            ),
        )
        assertEquals(
            1.0 / 3.0,
            DikcizSearchEvalMetrics.top1Rate(outcomes),
            1e-9,
        )
        assertEquals(
            (1.0 + 0.5 + 0.0) / 3.0,
            DikcizSearchEvalMetrics.mrr(outcomes),
            1e-9,
        )
        assertEquals(
            2.0 / 3.0,
            DikcizSearchEvalMetrics.recallAt5(outcomes),
            1e-9,
        )
    }

    @Test
    fun garbageDenominators() {
        val dev = listOf(
            outcome("c1a", "garbage-c1", true, matchCount = 0),
            outcome("c1b", "garbage-c1", false, matchCount = 2),
            outcome("c2a", "garbage-c2", false, matchCount = 9),
            outcome(
                "c3a", "garbage-c3", false,
                forbidden = 1,
                mustNotAppear = listOf("x", "y", "z"),
            ),
        )
        val stats = DikcizSearchEvalMetrics.garbageStats(dev)
        assertEquals(1024, stats.c1Pairs)
        assertEquals(512, stats.c2Pairs)
        assertEquals(11, stats.c1c2FalsePositivePairs)
        assertEquals(
            1.0 - 11.0 / 1536.0,
            stats.c1c2PairRejection,
            1e-9,
        )
        assertEquals(1, stats.c3Violations)
        assertEquals(3, stats.c3ForbiddenPairs)
    }

    @Test
    fun churnMath() {
        val frames = listOf(
            listOf("a", "b", "c", "d", "e"),
            listOf("a", "b", "c", "d", "f"),
            listOf("b", "a", "c", "d", "f"),
        )
        val churn = DikcizSearchEvalMetrics.churnStats(frames)
        assertEquals(0.4, churn.peakSlotChurn, 1e-9)
        assertEquals(0.3, churn.avgSlotChurn, 1e-9)
        assertEquals(0.5, churn.top1AnchorChurn, 1e-9)
        assertEquals(3, churn.snapshots)
    }

    @Test
    fun heldOutHashIsOrderIndependentAndIdFree() {
        val a = DikcizSearchEvalMetrics.heldOutLedgerSha256(
            listOf("bho-02", "synth-heldout-b0-01"),
        )
        val b = DikcizSearchEvalMetrics.heldOutLedgerSha256(
            listOf("synth-heldout-b0-01", "bho-02"),
        )
        assertEquals(a, b)
        assertEquals(64, a.length)
        assertTrue(a.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test
    fun snapshotJsonRoundTrips() {
        val js = JsOutcome(
            top1Package = "p2",
            anyMatch = true,
            targetMatched = false,
            forbiddenPresent = null,
        )
        fun withJs(o: CaseOutcome): CaseOutcome = o.copy(
            case = o.case.copy(jsParityRequired = true),
            jsOutcome = js,
        )
        val dev = listOf(
            withJs(
                outcome(
                    "win-01-fen", "window-typo", false,
                    ranked = listOf("p2"), target = "p1", top1 = "p1",
                ),
            ),
            outcome("garb-c1-01-qxzj", "garbage-c1", true),
        )
        val held = listOf(
            withJs(
                outcome(
                    "bho-01", "window-typo-heldout", false,
                    target = "p1", top1 = "p1",
                ),
            ),
        )
        val summary = DikcizSearchEvalMetrics.summarize(
            dev, held, latency512MedianUs = 700, latency512P95Us = 900,
        )
        val snapshot = DikcizSearchEvalMetrics.buildSnapshot(
            corpusVersion = "1.0.0",
            recordedAtCommit = "test",
            summary = summary,
            devOutcomes = dev,
            heldOutOutcomes = held,
            jsDivergences = emptyList(),
        )
        val json = DikcizSearchEvalMetrics.snapshotToJson(snapshot)
        val parsed = DikcizSearchEvalMetrics.snapshotFromJson(
            JSONObject(json.toString()),
        )
        assertEquals(snapshot.summary.totalCases, parsed.summary.totalCases)
        assertEquals(
            snapshot.devKnownFailLedger.map { it.id },
            parsed.devKnownFailLedger.map { it.id },
        )
        assertEquals(
            snapshot.heldOutLedgerSha256,
            parsed.heldOutLedgerSha256,
        )
        assertEquals(1, parsed.heldOutExpectedFailCount)
        assertEquals(
            summary.garbage.c1FalsePositivePairs,
            parsed.summary.garbage.c1FalsePositivePairs,
        )
        // B2 firewall: dev JS outcomes in the map, held-out only
        // as count + tuple hash; no held-out id in the JSON.
        assertEquals(
            setOf("win-01-fen"),
            parsed.jsParityKotlinOutcomes.keys,
        )
        assertEquals(1, parsed.jsParityHeldOutCaseCount)
        assertEquals(
            DikcizSearchEvalMetrics.jsOutcomesSha256(
                mapOf("bho-01" to js),
            ),
            parsed.jsParityHeldOutKotlinOutcomeSha256,
        )
        assertTrue(!json.toString().contains("bho-01"))
    }

    @Test
    fun catalogExclusionEvidenceRoundTrips() {
        // AN-F1 B3: exclusion evidence survives the baseline
        // JSON round-trip and the divergence ledger stays [].
        val evidence = CatalogExclusionEvidence(
            id = "garb-c3-09-cmr",
            exclusionClass = "CATALOG_ALIAS_KOTLIN_ONLY",
            kotlinTop1 = "com.google.android.GoogleCamera",
            kotlinTop1Channel = "CATALOG_ALIAS",
            kotlinTop1Tier = 3,
            kotlinCatalogDisabledTop1 =
                "com.synth100.cloud.manager",
            kotlinDesiredMet = true,
        )
        val dev = listOf(
            outcome(
                "garb-c3-09-cmr", "garbage-c3", true,
                mustNotAppear = listOf("com.android.browser"),
            ).copy(catalogExclusion = evidence),
        )
        val summary = DikcizSearchEvalMetrics.summarize(
            dev, emptyList(),
            latency512MedianUs = 700, latency512P95Us = 900,
        )
        val snapshot = DikcizSearchEvalMetrics.buildSnapshot(
            corpusVersion = "1.0.0",
            recordedAtCommit = "test",
            summary = summary,
            devOutcomes = dev,
            heldOutOutcomes = emptyList(),
            jsDivergences = emptyList(),
        )
        val parsed = DikcizSearchEvalMetrics.snapshotFromJson(
            JSONObject(
                DikcizSearchEvalMetrics
                    .snapshotToJson(snapshot).toString(),
            ),
        )
        assertEquals(
            listOf(evidence),
            parsed.jsParityCatalogExclusions,
        )
        assertTrue(parsed.jsParityDivergenceLedger.isEmpty())
    }
}
