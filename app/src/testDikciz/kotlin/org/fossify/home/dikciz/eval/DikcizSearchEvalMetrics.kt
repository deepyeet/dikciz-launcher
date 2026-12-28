package org.fossify.home.dikciz.eval

import java.security.MessageDigest
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.round

/**
 * P5a-E2 metric calculators + baseline snapshot serializer.
 * Pure functions over [CaseOutcome]s produced by the harness;
 * denominators per expansion spec sections 1 and 3.3:
 * C1 24x512=12288 pairs, C2 20x512=10240, C1+C2 22528,
 * C3 >=48 explicit forbidden pairs.
 */

internal data class ChurnStats(
    val avgSlotChurn: Double,
    val peakSlotChurn: Double,
    val top1AnchorChurn: Double,
    val snapshots: Int,
)

internal data class JsOutcome(
    val top1Package: String?,
    val anyMatch: Boolean,
    val targetMatched: Boolean?,
    val forbiddenPresent: Boolean?,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("top1", top1Package ?: JSONObject.NULL)
        .put("anyMatch", anyMatch)
        .put("targetMatched", targetMatched ?: JSONObject.NULL)
        .put("forbiddenPresent", forbiddenPresent ?: JSONObject.NULL)

    companion object {
        fun fromJson(obj: JSONObject): JsOutcome = JsOutcome(
            top1Package = obj.optStringOrNull("top1"),
            anyMatch = obj.getBoolean("anyMatch"),
            targetMatched = if (obj.isNull("targetMatched")) {
                null
            } else {
                obj.getBoolean("targetMatched")
            },
            forbiddenPresent = if (obj.isNull("forbiddenPresent")) {
                null
            } else {
                obj.getBoolean("forbiddenPresent")
            },
        )
    }
}

internal data class CaseOutcome(
    val case: EvalCase,
    val desiredMet: Boolean,
    val failures: List<String>,
    val rankedPackages: List<String> = emptyList(),
    val matchCount: Int = 0,
    val capViolations: Int = 0,
    val forbiddenPresentCount: Int = 0,
    val churn: ChurnStats? = null,
    val jsOutcome: JsOutcome? = null,
    val catalogExclusion: CatalogExclusionEvidence? = null,
) {
    val top1Package: String? get() = rankedPackages.firstOrNull()

    /** 1-based rank of the primary target, null when absent. */
    val targetRank: Int?
        get() {
            val target = case.targetPackage ?: return null
            val index = rankedPackages.indexOf(target)
            return if (index < 0) null else index + 1
        }
}

internal data class GarbageStats(
    val c1CleanCases: Int,
    val c1Cases: Int,
    val c1FalsePositivePairs: Int,
    val c2CleanCases: Int,
    val c2Cases: Int,
    val c2FalsePositivePairs: Int,
    val c3CleanCases: Int,
    val c3Cases: Int,
    val c3Violations: Int,
    val c3ForbiddenPairs: Int,
) {
    val c1Pairs: Int get() = c1Cases * 512
    val c2Pairs: Int get() = c2Cases * 512
    val c1PairRejection: Double
        get() = rate(c1Pairs - c1FalsePositivePairs, c1Pairs)
    val c2PairRejection: Double
        get() = rate(c2Pairs - c2FalsePositivePairs, c2Pairs)
    val c1c2FalsePositivePairs: Int
        get() = c1FalsePositivePairs + c2FalsePositivePairs
    val c1c2PairRejection: Double
        get() = rate(
            c1Pairs + c2Pairs - c1c2FalsePositivePairs,
            c1Pairs + c2Pairs,
        )
}

internal data class EvalSummary(
    val totalCases: Int,
    val devCases: Int,
    val heldOutCases: Int,
    val desiredPassCount: Int,
    val knownFailCount: Int,
    val knownFailByTargetAdd: Map<String, Int>,
    val top1Overall: Double,
    val top1ByCategory: Map<String, Double>,
    val devWindowTop1: Double,
    val heldOutWindowTop1: Double,
    val devMinusHeldOutGap: Double,
    val mrrOverall: Double,
    val recallAt5: Double,
    val garbage: GarbageStats,
    val capViolations: Int,
    val steadyStateChurn: ChurnStats?,
    val latency512MedianUs: Long,
    val latency512P95Us: Long,
)

internal data class LedgerEntry(
    val id: String,
    val targetAdd: String?,
    val reason: String,
)

internal data class JsDivergence(
    val id: String,
    val kotlin: JsOutcome,
    val js: JsOutcome?,
    val targetFixUnit: String,
)

/**
 * AN-F1 B3 evidence for one CATALOG_ALIAS_KOTLIN_ONLY
 * exclusion, exported in the baseline so
 * the former JS parity checker (removed in D29-5 with the widget scorer) can verify all 4
 * conditions mechanically: (1) Kotlin top-1 channel is
 * CATALOG_ALIAS at tier 3, (2) catalog-disabled Kotlin
 * top-1 equals the JS top-1 the script measures itself,
 * (3) desired passes on Kotlin (here) and JS (script),
 * (4) total exclusions <= 3. Dev cases only (firewall).
 */
internal data class CatalogExclusionEvidence(
    val id: String,
    val exclusionClass: String,
    val kotlinTop1: String?,
    val kotlinTop1Channel: String?,
    val kotlinTop1Tier: Int?,
    val kotlinCatalogDisabledTop1: String?,
    val kotlinDesiredMet: Boolean,
)

internal data class BaselineSnapshot(
    val corpusVersion: String,
    val recordedAtCommit: String,
    val summary: EvalSummary,
    val devKnownFailLedger: List<LedgerEntry>,
    val heldOutExpectedFailCount: Int,
    val heldOutLedgerSha256: String,
    val jsParityDivergenceLedger: List<JsDivergence>,
    /**
     * Dev cases only (B2 firewall): held-out per-case outcomes
     * never enter this file. Held-out JS parity is locked by
     * [jsParityHeldOutKotlinOutcomeSha256] instead.
     */
    val jsParityKotlinOutcomes: Map<String, JsOutcome>,
    val jsParityHeldOutCaseCount: Int,
    val jsParityHeldOutKotlinOutcomeSha256: String,
    val jsParityCatalogExclusions:
        List<CatalogExclusionEvidence> = emptyList(),
)

internal fun rate(numerator: Int, denominator: Int): Double =
    if (denominator == 0) 0.0 else numerator.toDouble() / denominator

internal fun round4(value: Double): Double =
    round(value * 10000.0) / 10000.0

internal object DikcizSearchEvalMetrics {

    fun summarize(
        devOutcomes: List<CaseOutcome>,
        heldOutOutcomes: List<CaseOutcome>,
        latency512MedianUs: Long,
        latency512P95Us: Long,
    ): EvalSummary {
        val all = devOutcomes + heldOutOutcomes
        val failing = all.filter { !it.desiredMet }
        val top1Categories = listOf(
            "acceptance",
            "window-typo",
            "window-typo-heldout",
            "synthetic-typo",
            "synthetic-typo-heldout",
            "cap-invariant",
        )
        val devWindow = devOutcomes.filter {
            it.case.category in setOf("window-typo", "synthetic-typo")
        }
        val heldWindow = heldOutOutcomes.filter {
            it.case.category in setOf(
                "window-typo-heldout",
                "synthetic-typo-heldout",
            )
        }
        val devWindowTop1 = top1Rate(devWindow)
        val heldWindowTop1 = top1Rate(heldWindow)
        val targeted = all.filter { it.case.targetPackage != null }
        return EvalSummary(
            totalCases = all.size,
            devCases = devOutcomes.size,
            heldOutCases = heldOutOutcomes.size,
            desiredPassCount = all.count { it.desiredMet },
            knownFailCount = failing.size,
            knownFailByTargetAdd = failing
                .groupingBy { it.case.targetAdd ?: "none" }
                .eachCount()
                .toSortedMap(),
            top1Overall = round4(top1Rate(all)),
            top1ByCategory = top1Categories.associateWith { category ->
                round4(
                    top1Rate(all.filter { it.case.category == category }),
                )
            },
            devWindowTop1 = round4(devWindowTop1),
            heldOutWindowTop1 = round4(heldWindowTop1),
            devMinusHeldOutGap = round4(devWindowTop1 - heldWindowTop1),
            mrrOverall = round4(mrr(targeted)),
            recallAt5 = round4(recallAt5(targeted)),
            garbage = garbageStats(devOutcomes),
            capViolations = all.sumOf { it.capViolations },
            steadyStateChurn = all
                .firstOrNull { it.case.id == "rep-05-centerpiece-steady-churn" }
                ?.churn,
            latency512MedianUs = latency512MedianUs,
            latency512P95Us = latency512P95Us,
        )
    }

    fun top1Rate(outcomes: List<CaseOutcome>): Double {
        val withTop1 = outcomes.filter { it.case.desired.top1 != null }
        return rate(
            withTop1.count {
                it.top1Package == it.case.desired.top1
            },
            withTop1.size,
        )
    }

    fun mrr(outcomes: List<CaseOutcome>): Double {
        if (outcomes.isEmpty()) return 0.0
        return outcomes.sumOf { outcome ->
            outcome.targetRank?.let { 1.0 / it } ?: 0.0
        } / outcomes.size
    }

    fun recallAt5(outcomes: List<CaseOutcome>): Double = rate(
        outcomes.count { (it.targetRank ?: Int.MAX_VALUE) <= 5 },
        outcomes.size,
    )

    fun garbageStats(devOutcomes: List<CaseOutcome>): GarbageStats {
        fun bucket(category: String) =
            devOutcomes.filter { it.case.category == category }
        val c1 = bucket("garbage-c1")
        val c2 = bucket("garbage-c2")
        val c3 = bucket("garbage-c3")
        return GarbageStats(
            c1CleanCases = c1.count { it.desiredMet },
            c1Cases = c1.size,
            c1FalsePositivePairs = c1.sumOf { it.matchCount },
            c2CleanCases = c2.count { it.desiredMet },
            c2Cases = c2.size,
            c2FalsePositivePairs = c2.sumOf { it.matchCount },
            c3CleanCases = c3.count { it.desiredMet },
            c3Cases = c3.size,
            c3Violations = c3.sumOf { it.forbiddenPresentCount },
            c3ForbiddenPairs = c3.sumOf {
                it.case.desired.mustNotAppear.size
            },
        )
    }

    fun slotChurn(previous: List<String>, current: List<String>): Double {
        if (current.isEmpty()) return 0.0
        val changed = current.indices.count { index ->
            previous.getOrNull(index) != current[index]
        }
        return changed.toDouble() / current.size
    }

    fun churnStats(frames: List<List<String>>): ChurnStats {
        if (frames.size < 2) {
            return ChurnStats(0.0, 0.0, 0.0, frames.size)
        }
        val churns = frames.zipWithNext { prev, cur ->
            slotChurn(prev, cur)
        }
        val anchorFlips = frames.zipWithNext { prev, cur ->
            if (prev.firstOrNull() != cur.firstOrNull()) 1 else 0
        }.sum()
        return ChurnStats(
            avgSlotChurn = round4(churns.average()),
            peakSlotChurn = round4(churns.max()),
            top1AnchorChurn = round4(
                anchorFlips.toDouble() / churns.size,
            ),
            snapshots = frames.size,
        )
    }

    fun sha256Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte ->
            String.format(Locale.ROOT, "%02x", byte)
        }
    }

    fun heldOutLedgerSha256(failingIds: List<String>): String =
        sha256Hex(failingIds.sorted().joinToString("\n"))

    /**
     * Canonical JS-parity outcome tuple, byte-identical in
     * the former JS parity checker (removed in D29-5 with the widget scorer). Hashing the sorted
     * held-out tuples locks held-out Kotlin outcomes (and lets
     * the JS script prove parity by hashing its own tuples)
     * without printing any held-out id/top1/targetMatched.
     */
    fun jsOutcomeCanonical(id: String, outcome: JsOutcome): String =
        listOf(
            id,
            outcome.top1Package ?: "",
            outcome.anyMatch.toString(),
            outcome.targetMatched?.toString() ?: "",
            outcome.forbiddenPresent?.toString() ?: "",
        ).joinToString("|")

    fun jsOutcomesSha256(
        outcomes: Map<String, JsOutcome>,
    ): String = sha256Hex(
        outcomes.entries.sortedBy { it.key }
            .joinToString("\n") { (id, outcome) ->
                jsOutcomeCanonical(id, outcome)
            },
    )

    fun buildSnapshot(
        corpusVersion: String,
        recordedAtCommit: String,
        summary: EvalSummary,
        devOutcomes: List<CaseOutcome>,
        heldOutOutcomes: List<CaseOutcome>,
        jsDivergences: List<JsDivergence>,
    ): BaselineSnapshot {
        val devFailing = devOutcomes.filter { !it.desiredMet }
        val heldFailing = heldOutOutcomes.filter { !it.desiredMet }
        // B2 firewall: dev outcomes in plaintext, held-out
        // outcomes only as a tuple hash (zero held-out ids,
        // queries, top1s or targetMatched in the baseline file).
        val jsOutcomes = devOutcomes
            .filter { it.case.jsParityRequired && it.jsOutcome != null }
            .associate { it.case.id to it.jsOutcome!! }
        val heldJsOutcomes = heldOutOutcomes
            .filter { it.case.jsParityRequired && it.jsOutcome != null }
            .associate { it.case.id to it.jsOutcome!! }
        return BaselineSnapshot(
            corpusVersion = corpusVersion,
            recordedAtCommit = recordedAtCommit,
            summary = summary,
            devKnownFailLedger = devFailing
                .map {
                    LedgerEntry(
                        it.case.id,
                        it.case.targetAdd,
                        it.case.baselineReason,
                    )
                }
                .sortedBy { it.id },
            heldOutExpectedFailCount = heldFailing.size,
            heldOutLedgerSha256 = heldOutLedgerSha256(
                heldFailing.map { it.case.id },
            ),
            jsParityDivergenceLedger = jsDivergences.sortedBy { it.id },
            jsParityKotlinOutcomes = jsOutcomes.toSortedMap(),
            jsParityHeldOutCaseCount = heldJsOutcomes.size,
            jsParityHeldOutKotlinOutcomeSha256 =
                jsOutcomesSha256(heldJsOutcomes),
            jsParityCatalogExclusions = devOutcomes
                .mapNotNull { it.catalogExclusion }
                .sortedBy { it.id },
        )
    }

    fun snapshotToJson(snapshot: BaselineSnapshot): JSONObject {
        val s = snapshot.summary
        val g = s.garbage
        val summary = JSONObject()
            .put("totalCases", s.totalCases)
            .put("devCases", s.devCases)
            .put("heldOutCases", s.heldOutCases)
            .put("desiredPassCount", s.desiredPassCount)
            .put("knownFailCount", s.knownFailCount)
            .put(
                "knownFailByTargetAdd",
                JSONObject(s.knownFailByTargetAdd),
            )
            .put("top1Overall", s.top1Overall)
            .put("top1ByCategory", JSONObject(s.top1ByCategory))
            .put("devWindowTop1", s.devWindowTop1)
            .put("heldOutWindowTop1", s.heldOutWindowTop1)
            .put("devMinusHeldOutGap", s.devMinusHeldOutGap)
            .put("mrrOverall", s.mrrOverall)
            .put("recallAt5", s.recallAt5)
            .put(
                "garbage",
                JSONObject()
                    .put("c1CleanCases", g.c1CleanCases)
                    .put("c1Cases", g.c1Cases)
                    .put("c1FalsePositivePairs", g.c1FalsePositivePairs)
                    .put("c1Pairs", g.c1Pairs)
                    .put("c1PairRejection", round4(g.c1PairRejection))
                    .put("c2CleanCases", g.c2CleanCases)
                    .put("c2Cases", g.c2Cases)
                    .put("c2FalsePositivePairs", g.c2FalsePositivePairs)
                    .put("c2Pairs", g.c2Pairs)
                    .put("c2PairRejection", round4(g.c2PairRejection))
                    .put(
                        "c1c2FalsePositivePairs",
                        g.c1c2FalsePositivePairs,
                    )
                    .put(
                        "c1c2PairRejection",
                        round4(g.c1c2PairRejection),
                    )
                    .put("c3CleanCases", g.c3CleanCases)
                    .put("c3Cases", g.c3Cases)
                    .put("c3Violations", g.c3Violations)
                    .put("c3ForbiddenPairs", g.c3ForbiddenPairs),
            )
            .put("capViolations", s.capViolations)
            .put(
                "steadyStateChurn",
                s.steadyStateChurn?.let { churn ->
                    JSONObject()
                        .put("avgSlotChurn", churn.avgSlotChurn)
                        .put("peakSlotChurn", churn.peakSlotChurn)
                        .put("top1AnchorChurn", churn.top1AnchorChurn)
                        .put("snapshots", churn.snapshots)
                } ?: JSONObject.NULL,
            )
            .put("latency512MedianUs", s.latency512MedianUs)
            .put("latency512P95Us", s.latency512P95Us)
        val ledger = JSONArray()
        for (entry in snapshot.devKnownFailLedger) {
            ledger.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("targetAdd", entry.targetAdd ?: JSONObject.NULL)
                    .put("reason", entry.reason),
            )
        }
        val divergences = JSONArray()
        for (div in snapshot.jsParityDivergenceLedger) {
            divergences.put(
                JSONObject()
                    .put("id", div.id)
                    .put("kotlin", div.kotlin.toJson())
                    .put("js", div.js?.toJson() ?: JSONObject.NULL)
                    .put("targetFixUnit", div.targetFixUnit),
            )
        }
        val exclusions = JSONArray()
        for (exclusion in snapshot.jsParityCatalogExclusions) {
            exclusions.put(
                JSONObject()
                    .put("id", exclusion.id)
                    .put(
                        "exclusionClass",
                        exclusion.exclusionClass,
                    )
                    .put(
                        "kotlinTop1",
                        exclusion.kotlinTop1 ?: JSONObject.NULL,
                    )
                    .put(
                        "kotlinTop1Channel",
                        exclusion.kotlinTop1Channel
                            ?: JSONObject.NULL,
                    )
                    .put(
                        "kotlinTop1Tier",
                        exclusion.kotlinTop1Tier
                            ?: JSONObject.NULL,
                    )
                    .put(
                        "kotlinCatalogDisabledTop1",
                        exclusion.kotlinCatalogDisabledTop1
                            ?: JSONObject.NULL,
                    )
                    .put(
                        "kotlinDesiredMet",
                        exclusion.kotlinDesiredMet,
                    ),
            )
        }
        val outcomes = JSONObject()
        for ((id, outcome) in snapshot.jsParityKotlinOutcomes) {
            outcomes.put(id, outcome.toJson())
        }
        return JSONObject()
            .put("schemaVersion", 1)
            .put("corpusVersion", snapshot.corpusVersion)
            .put("recordedAtCommit", snapshot.recordedAtCommit)
            .put("summary", summary)
            .put("devKnownFailLedger", ledger)
            .put(
                "heldOutKnownFailSummary",
                JSONObject()
                    .put(
                        "expectedFailCount",
                        snapshot.heldOutExpectedFailCount,
                    )
                    .put("ledgerSha256", snapshot.heldOutLedgerSha256),
            )
            .put("jsParityDivergenceLedger", divergences)
            .put("jsParityCatalogExclusions", exclusions)
            .put("jsParityKotlinOutcomes", outcomes)
            .put(
                "jsParityHeldOutSummary",
                JSONObject()
                    .put(
                        "caseCount",
                        snapshot.jsParityHeldOutCaseCount,
                    )
                    .put(
                        "kotlinOutcomeSha256",
                        snapshot.jsParityHeldOutKotlinOutcomeSha256,
                    ),
            )
    }

    fun snapshotFromJson(root: JSONObject): BaselineSnapshot {
        val s = root.getJSONObject("summary")
        val g = s.getJSONObject("garbage")
        val churnObj = if (s.isNull("steadyStateChurn")) {
            null
        } else {
            s.getJSONObject("steadyStateChurn")
        }
        val summary = EvalSummary(
            totalCases = s.getInt("totalCases"),
            devCases = s.getInt("devCases"),
            heldOutCases = s.getInt("heldOutCases"),
            desiredPassCount = s.getInt("desiredPassCount"),
            knownFailCount = s.getInt("knownFailCount"),
            knownFailByTargetAdd = intMap(
                s.getJSONObject("knownFailByTargetAdd"),
            ),
            top1Overall = s.getDouble("top1Overall"),
            top1ByCategory = doubleMap(
                s.getJSONObject("top1ByCategory"),
            ),
            devWindowTop1 = s.getDouble("devWindowTop1"),
            heldOutWindowTop1 = s.getDouble("heldOutWindowTop1"),
            devMinusHeldOutGap = s.getDouble("devMinusHeldOutGap"),
            mrrOverall = s.getDouble("mrrOverall"),
            recallAt5 = s.getDouble("recallAt5"),
            garbage = GarbageStats(
                c1CleanCases = g.getInt("c1CleanCases"),
                c1Cases = g.getInt("c1Cases"),
                c1FalsePositivePairs = g.getInt("c1FalsePositivePairs"),
                c2CleanCases = g.getInt("c2CleanCases"),
                c2Cases = g.getInt("c2Cases"),
                c2FalsePositivePairs = g.getInt("c2FalsePositivePairs"),
                c3CleanCases = g.getInt("c3CleanCases"),
                c3Cases = g.getInt("c3Cases"),
                c3Violations = g.getInt("c3Violations"),
                c3ForbiddenPairs = g.getInt("c3ForbiddenPairs"),
            ),
            capViolations = s.getInt("capViolations"),
            steadyStateChurn = churnObj?.let {
                ChurnStats(
                    avgSlotChurn = it.getDouble("avgSlotChurn"),
                    peakSlotChurn = it.getDouble("peakSlotChurn"),
                    top1AnchorChurn = it.getDouble("top1AnchorChurn"),
                    snapshots = it.getInt("snapshots"),
                )
            },
            latency512MedianUs = s.getLong("latency512MedianUs"),
            latency512P95Us = s.getLong("latency512P95Us"),
        )
        val ledgerArray = root.getJSONArray("devKnownFailLedger")
        val ledger = (0 until ledgerArray.length()).map { i ->
            val entry = ledgerArray.getJSONObject(i)
            LedgerEntry(
                entry.getString("id"),
                entry.optStringOrNull("targetAdd"),
                entry.optString("reason"),
            )
        }
        val held = root.getJSONObject("heldOutKnownFailSummary")
        val divArray = root.getJSONArray("jsParityDivergenceLedger")
        val divergences = (0 until divArray.length()).map { i ->
            val div = divArray.getJSONObject(i)
            JsDivergence(
                id = div.getString("id"),
                kotlin = JsOutcome.fromJson(div.getJSONObject("kotlin")),
                js = if (div.isNull("js")) {
                    null
                } else {
                    JsOutcome.fromJson(div.getJSONObject("js"))
                },
                targetFixUnit = div.getString("targetFixUnit"),
            )
        }
        val exclusionArray = root.optJSONArray(
            "jsParityCatalogExclusions",
        )
        val exclusions = if (exclusionArray == null) {
            emptyList()
        } else {
            (0 until exclusionArray.length()).map { i ->
                val entry = exclusionArray.getJSONObject(i)
                CatalogExclusionEvidence(
                    id = entry.getString("id"),
                    exclusionClass = entry.getString(
                        "exclusionClass",
                    ),
                    kotlinTop1 = entry.optStringOrNull(
                        "kotlinTop1",
                    ),
                    kotlinTop1Channel = entry.optStringOrNull(
                        "kotlinTop1Channel",
                    ),
                    kotlinTop1Tier = if (
                        entry.isNull("kotlinTop1Tier")
                    ) {
                        null
                    } else {
                        entry.getInt("kotlinTop1Tier")
                    },
                    kotlinCatalogDisabledTop1 =
                        entry.optStringOrNull(
                            "kotlinCatalogDisabledTop1",
                        ),
                    kotlinDesiredMet = entry.getBoolean(
                        "kotlinDesiredMet",
                    ),
                )
            }
        }
        val outcomesObj = root.getJSONObject("jsParityKotlinOutcomes")
        val outcomes = outcomesObj.keys().asSequence().associateWith {
            JsOutcome.fromJson(outcomesObj.getJSONObject(it))
        }
        // Additive-schema tolerance: a pre-B2 baseline has no
        // held-out JS summary; parse it (count 0 / empty hash,
        // which locked mode then rejects) instead of throwing,
        // so writeSnapshot never silently drops the preserved
        // divergence ledger on upgrade.
        val heldJs = root.optJSONObject("jsParityHeldOutSummary")
        return BaselineSnapshot(
            corpusVersion = root.getString("corpusVersion"),
            recordedAtCommit = root.optString("recordedAtCommit"),
            summary = summary,
            devKnownFailLedger = ledger,
            heldOutExpectedFailCount = held.getInt("expectedFailCount"),
            heldOutLedgerSha256 = held.getString("ledgerSha256"),
            jsParityDivergenceLedger = divergences,
            jsParityKotlinOutcomes = outcomes,
            jsParityHeldOutCaseCount =
                heldJs?.optInt("caseCount", 0) ?: 0,
            jsParityHeldOutKotlinOutcomeSha256 =
                heldJs?.optString("kotlinOutcomeSha256") ?: "",
            jsParityCatalogExclusions = exclusions,
        )
    }

    private fun intMap(obj: JSONObject): Map<String, Int> =
        obj.keys().asSequence().associateWith { obj.getInt(it) }
            .toSortedMap()

    private fun doubleMap(obj: JSONObject): Map<String, Double> =
        obj.keys().asSequence().associateWith { obj.getDouble(it) }

    /** Aggregate-only markdown (held-out ids never printed). */
    fun summaryMarkdown(summary: EvalSummary): String {
        val g = summary.garbage
        val churn = summary.steadyStateChurn
        return buildString {
            appendLine(
                "| total | dev | held-out | desired PASS | KNOWN_FAIL |",
            )
            appendLine("|---:|---:|---:|---:|---:|")
            appendLine(
                "| ${summary.totalCases} | ${summary.devCases} | " +
                    "${summary.heldOutCases} | " +
                    "${summary.desiredPassCount} | " +
                    "${summary.knownFailCount} |",
            )
            appendLine()
            appendLine(
                "top1Overall=${summary.top1Overall} " +
                    "byCategory=${summary.top1ByCategory} " +
                    "devWindowTop1=${summary.devWindowTop1} " +
                    "heldOutWindowTop1=${summary.heldOutWindowTop1} " +
                    "gap=${summary.devMinusHeldOutGap}",
            )
            appendLine(
                "mrr=${summary.mrrOverall} " +
                    "recallAt5=${summary.recallAt5} " +
                    "capViolations=${summary.capViolations}",
            )
            appendLine(
                "garbage C1 clean ${g.c1CleanCases}/${g.c1Cases} " +
                    "FP ${g.c1FalsePositivePairs}/${g.c1Pairs} " +
                    "rejection ${round4(g.c1PairRejection)}; " +
                    "C2 clean ${g.c2CleanCases}/${g.c2Cases} " +
                    "FP ${g.c2FalsePositivePairs}/${g.c2Pairs} " +
                    "rejection ${round4(g.c2PairRejection)}; " +
                    "C1+C2 FP ${g.c1c2FalsePositivePairs} " +
                    "rejection ${round4(g.c1c2PairRejection)}; " +
                    "C3 clean ${g.c3CleanCases}/${g.c3Cases} " +
                    "violations ${g.c3Violations}/" +
                    "${g.c3ForbiddenPairs}",
            )
            if (churn != null) {
                appendLine(
                    "rep-05 churn avg=${churn.avgSlotChurn} " +
                        "peak=${churn.peakSlotChurn} " +
                        "top1Anchor=${churn.top1AnchorChurn} " +
                        "snapshots=${churn.snapshots}",
                )
            }
            appendLine(
                "latency512 medianUs=${summary.latency512MedianUs} " +
                    "p95Us=${summary.latency512P95Us}",
            )
        }
    }
}
