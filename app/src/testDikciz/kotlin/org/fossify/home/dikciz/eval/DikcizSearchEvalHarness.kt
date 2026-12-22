package org.fossify.home.dikciz.eval

import java.io.File
import org.fossify.home.dikciz.DikcizFrecencyMath
import org.fossify.home.dikciz.DikcizFrecencyScoring
import org.fossify.home.dikciz.DikcizFuzzySearch
import org.fossify.home.dikciz.DikcizRankingComponents
import org.fossify.home.dikciz.DikcizSearchScoreBreakdown
import org.json.JSONObject
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * P5a-E3 harness engine + shipped-production adapter.
 *
 * Zero production edits: ranking order comes from production
 * [DikcizFrecencyScoring.rankSearchMatchingBy] and text
 * breakdowns from production [DikcizFuzzySearch.explainApp].
 * `explainSearchMatching` itself cannot run on the JVM unit-test
 * classpath (it dereferences Android ComponentName packageName /
 * flattenToString, which the mockable android.jar stubs to null),
 * so ranking prior components are recomputed here from the
 * documented decoratedSort formula using production constants,
 * and every case cross-checks that sorting by the recomputed
 * keys reproduces the production order exactly. Any drift
 * between this replica and production fails the case loudly
 * instead of silently measuring a replica.
 */
internal interface DikcizSearchEvalAdapter {
    fun scoreApp(query: String, label: String, packageName: String): Int?
    fun explainApp(
        query: String,
        label: String,
        packageName: String,
        extraText: String = "",
        aliasMatch: Boolean = false,
    ): DikcizSearchScoreBreakdown

    fun rankApps(
        candidates: List<EvalCandidate>,
        query: String,
    ): List<Pair<EvalCandidate, DikcizSearchScoreBreakdown>>

    /**
     * Replay query hook. P5a baseline delegates to [rankApps]
     * with frecency/pins from context state, ignoring
     * installedAtMin, foreground and transitions (the exact
     * signals P5b Adds 3/4/6 inject inside the unified cap).
     */
    fun rankAppsWithContext(
        context: ReplayContext,
        query: String,
    ): List<Pair<EvalCandidate, DikcizSearchScoreBreakdown>>

    /**
     * Replay bar hook. P5a baseline sorts pin -> frecency ->
     * label and takes [barSize]; P5b Adds 2b/3/4 plug centerpiece
     * stability and tail-slot boost in here.
     */
    fun rankBarSnapshot(
        context: ReplayContext,
        barSize: Int,
    ): List<EvalCandidate>
}

internal object ShippedProductionEvalAdapter : DikcizSearchEvalAdapter {

    override fun scoreApp(
        query: String,
        label: String,
        packageName: String,
    ): Int? = DikcizFuzzySearch.appScore(query, label, packageName)

    override fun explainApp(
        query: String,
        label: String,
        packageName: String,
        extraText: String,
        aliasMatch: Boolean,
    ): DikcizSearchScoreBreakdown = DikcizFuzzySearch.explainApp(
        query,
        label,
        packageName,
        extraText,
        aliasMatch,
    )

    override fun rankApps(
        candidates: List<EvalCandidate>,
        query: String,
    ): List<Pair<EvalCandidate, DikcizSearchScoreBreakdown>> {
        val ordered = DikcizFrecencyScoring.rankSearchMatchingBy(
            candidates,
            query,
            label = { it.label },
            packageName = { it.packageName },
            component = { it.component },
            score = { it.frecency },
            pinIndex = { it.pinIndex },
            contextMultiplier = { it.contextMultiplier },
            aliasMatch = { it.userAlias },
            extraText = { it.extraText },
        )
        return ordered.map { candidate ->
            val text = explainApp(
                query,
                candidate.label,
                candidate.packageName,
                candidate.extraText,
                candidate.userAlias,
            )
            val ranking = rankingComponents(candidate, query, text)
            candidate to text.copy(
                ranking = ranking,
                effectiveSearchScore = text.text.textScore +
                    ranking.priorBonus,
            )
        }
    }

    override fun rankAppsWithContext(
        context: ReplayContext,
        query: String,
    ): List<Pair<EvalCandidate, DikcizSearchScoreBreakdown>> =
        rankApps(contextCandidates(context), query)

    override fun rankBarSnapshot(
        context: ReplayContext,
        barSize: Int,
    ): List<EvalCandidate> = context.appStates.values
        .sortedWith(
            compareBy<ReplayAppState> { it.pinIndex ?: Int.MAX_VALUE }
                .thenByDescending { it.frecencyScore }
                .thenBy(String.CASE_INSENSITIVE_ORDER) {
                    it.candidate.label
                }
                .thenBy { it.candidate.component },
        )
        .take(barSize)
        .map { state ->
            state.candidate.copy(
                frecency = state.frecencyScore,
                pinIndex = state.pinIndex,
                contextMultiplier = state.contextMultiplier,
            )
        }

    private fun contextCandidates(
        context: ReplayContext,
    ): List<EvalCandidate> = context.appStates.values.map { state ->
        state.candidate.copy(
            frecency = state.frecencyScore,
            pinIndex = state.pinIndex,
            contextMultiplier = state.contextMultiplier,
        )
    }

    /**
     * Replica of production decoratedSort prior math, using
     * production constants. Cross-checked against production
     * order on every case by the harness.
     */
    internal fun rankingComponents(
        candidate: EvalCandidate,
        query: String,
        text: DikcizSearchScoreBreakdown,
    ): DikcizRankingComponents {
        val tier = text.ranking.tier
        val context = candidate.contextMultiplier.coerceIn(
            1.0,
            DikcizFrecencyMath.MAXIMUM_CONTEXT_MULTIPLIER,
        )
        val priorApplies = tier == 2 && query.trim().isNotEmpty()
        val frecencyBonus = if (priorApplies) {
            min(
                DikcizFrecencyScoring.MAX_FRECENCY_BONUS,
                (2.0 * ln(1.0 + max(0.0, candidate.frecency)))
                    .roundToInt(),
            )
        } else {
            0
        }
        val contextBonus = if (priorApplies) {
            (10.0 * ln(context)).roundToInt()
        } else {
            0
        }
        return DikcizRankingComponents(
            tier = tier,
            frecencyBonus = frecencyBonus,
            contextBonus = contextBonus,
            priorBonus = min(
                DikcizFrecencyScoring.MAX_PRIOR_BONUS,
                frecencyBonus + contextBonus,
            ),
            pinIndex = candidate.pinIndex,
            effectiveFrecency = candidate.frecency * context,
        )
    }
}

internal class DikcizSearchEvalHarness(
    private val adapter: DikcizSearchEvalAdapter =
        ShippedProductionEvalAdapter,
) {
    fun candidatesFor(
        case: EvalCase,
        corpus: EvalCorpus,
    ): List<EvalCandidate> {
        val pool = corpus.pool(case.poolRef)
            .filter { it.packageName !in case.poolExcludePackages }
            .toMutableList()
        for (override in case.poolOverrides) {
            val index = pool.indexOfFirst {
                it.packageName == override.packageName
            }
            if (index >= 0) {
                val base = pool[index]
                pool[index] = base.copy(
                    label = override.label ?: base.label,
                    component = override.component ?: base.component,
                    frecency = override.frecency ?: base.frecency,
                    pinIndex = override.pinIndex ?: base.pinIndex,
                    contextMultiplier = override.contextMultiplier
                        ?: base.contextMultiplier,
                    extraText = override.extraText ?: base.extraText,
                    userAlias = override.userAlias ?: base.userAlias,
                    catalogAliases = override.catalogAliases
                        .ifEmpty { base.catalogAliases },
                    graphPrior = override.graphPrior ?: base.graphPrior,
                    newInstallPrior = override.newInstallPrior
                        ?: base.newInstallPrior,
                    queryLearningPrior = override.queryLearningPrior
                        ?: base.queryLearningPrior,
                )
            } else {
                pool.add(
                    EvalCandidate(
                        label = override.label
                            ?: throw IllegalStateException(
                                "${case.id} override " +
                                    "${override.packageName} " +
                                    "not in pool and has no label",
                            ),
                        packageName = override.packageName,
                        component = override.component
                            ?: "${override.packageName}/.Main",
                        frecency = override.frecency ?: 0.0,
                        pinIndex = override.pinIndex,
                        contextMultiplier =
                            override.contextMultiplier ?: 1.0,
                        extraText = override.extraText ?: "",
                        userAlias = override.userAlias ?: false,
                        catalogAliases = override.catalogAliases,
                        graphPrior = override.graphPrior ?: 0.0,
                        newInstallPrior =
                            override.newInstallPrior ?: 0.0,
                        queryLearningPrior =
                            override.queryLearningPrior ?: 0.0,
                    ),
                )
            }
        }
        return pool
    }

    fun evaluateCase(case: EvalCase, corpus: EvalCorpus): CaseOutcome {
        if (case.kind == "replay") {
            val labels = corpus.core124.associate {
                it.packageName to it.label
            }
            val result = DikcizSearchEvalReplay(adapter, labels)
                .run(case)
            val churn = DikcizSearchEvalMetrics.churnStats(result.frames)
            val failures = result.failures.toMutableList()
            val desired = case.desired
            if (desired.maxAvgSlotChurn != null &&
                churn.avgSlotChurn > desired.maxAvgSlotChurn
            ) {
                failures.add(
                    "avgSlotChurn=${churn.avgSlotChurn} > " +
                        desired.maxAvgSlotChurn,
                )
            }
            if (desired.maxPeakSlotChurn != null &&
                churn.peakSlotChurn > desired.maxPeakSlotChurn
            ) {
                failures.add(
                    "peakSlotChurn=${churn.peakSlotChurn} > " +
                        desired.maxPeakSlotChurn,
                )
            }
            if (desired.maxTop1AnchorChurn != null &&
                churn.top1AnchorChurn > desired.maxTop1AnchorChurn
            ) {
                failures.add(
                    "top1AnchorChurn=${churn.top1AnchorChurn} > " +
                        desired.maxTop1AnchorChurn,
                )
            }
            return CaseOutcome(
                case = case,
                desiredMet = failures.isEmpty(),
                failures = failures,
                capViolations = result.capViolations,
                churn = churn,
            )
        }
        val query = case.query
            ?: throw IllegalStateException("${case.id} has no query")
        val candidates = candidatesFor(case, corpus)
        val ranked = adapter.rankApps(candidates, query)
        val failures = desiredFailures(case, ranked).toMutableList()
        // Replica drift guard: sorting by recomputed keys must
        // reproduce the production ranking order exactly.
        val replicaOrder = ranked.sortedWith(replicaComparator)
            .map { it.first.packageName }
        val productionOrder = ranked.map { it.first.packageName }
        if (replicaOrder != productionOrder) {
            failures.add(
                "adapter replica order drift: replica=$replicaOrder " +
                    "production=$productionOrder",
            )
        }
        val packages = productionOrder
        return CaseOutcome(
            case = case,
            desiredMet = failures.isEmpty(),
            failures = failures,
            rankedPackages = packages,
            matchCount = packages.size,
            capViolations = ranked.count { (_, breakdown) ->
                breakdown.ranking.priorBonus >
                    DikcizFrecencyScoring.MAX_PRIOR_BONUS ||
                    (breakdown.ranking.tier in 0..1 &&
                        breakdown.ranking.priorBonus != 0)
            },
            forbiddenPresentCount = case.desired.mustNotAppear
                .count { it in packages },
            jsOutcome = if (case.jsParityRequired) {
                JsOutcome(
                    top1Package = packages.firstOrNull(),
                    anyMatch = packages.isNotEmpty(),
                    targetMatched = case.targetPackage?.let {
                        it in packages
                    },
                    forbiddenPresent =
                        if (case.desired.mustNotAppear.isEmpty()) {
                            null
                        } else {
                            case.desired.mustNotAppear
                                .any { it in packages }
                        },
                )
            } else {
                null
            },
        )
    }

    private val replicaComparator =
        compareBy<Pair<EvalCandidate, DikcizSearchScoreBreakdown>> {
            it.second.ranking.tier
        }.thenByDescending { it.second.effectiveSearchScore }
            .thenBy { it.second.ranking.pinIndex ?: Int.MAX_VALUE }
            .thenByDescending { it.second.ranking.effectiveFrecency }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.first.label }
            .thenBy { it.first.component }

    private fun desiredFailures(
        case: EvalCase,
        ranked: List<Pair<EvalCandidate, DikcizSearchScoreBreakdown>>,
    ): List<String> {
        val desired = case.desired
        val packages = ranked.map { it.first.packageName }
        fun rankOf(pkg: String): Int = packages.indexOf(pkg)
        val failures = mutableListOf<String>()
        failures.addAll(unacknowledgedInertInputs(case))
        if (desired.top1 != null && packages.firstOrNull() != desired.top1) {
            failures.add(
                "top1=${packages.firstOrNull()} want ${desired.top1}",
            )
        }
        for (pkg in desired.topKPackages) {
            if (rankOf(pkg) < 0 || rankOf(pkg) >= desired.topK) {
                failures.add("topK miss $pkg")
            }
        }
        for ((above, below) in desired.mustRankAbove) {
            if (rankOf(above) < 0 ||
                (rankOf(below) >= 0 && rankOf(above) > rankOf(below))
            ) {
                failures.add("$above not above $below")
            }
        }
        for (pkg in desired.mustNotAppear) {
            if (rankOf(pkg) >= 0) failures.add("forbidden present $pkg")
        }
        if (desired.maxAllowedMatches != null &&
            packages.size > desired.maxAllowedMatches
        ) {
            failures.add(
                "matches=${packages.size} > " +
                    "${desired.maxAllowedMatches} " +
                    "top=${packages.take(6)}",
            )
        }
        for (literal in desired.literals) {
            if (rankOf(literal) < 0) {
                failures.add("literal absent $literal")
            }
            for (catalog in desired.catalogTargets) {
                if (rankOf(catalog) >= 0 &&
                    rankOf(literal) > rankOf(catalog)
                ) {
                    failures.add(
                        "literal $literal below catalog $catalog",
                    )
                }
            }
        }
        for (catalog in desired.catalogTargets) {
            if (rankOf(catalog) < 0 ||
                rankOf(catalog) >= desired.catalogTopK
            ) {
                failures.add("catalog miss $catalog")
            }
        }
        if (desired.maxPriorBonus != null) {
            for ((candidate, breakdown) in ranked) {
                if (breakdown.ranking.priorBonus >
                    desired.maxPriorBonus
                ) {
                    failures.add(
                        "priorBonus ${breakdown.ranking.priorBonus} " +
                            "> ${desired.maxPriorBonus} for " +
                            candidate.packageName,
                    )
                }
                if (desired.tier01PriorBonusMustBeZero &&
                    breakdown.ranking.tier in 0..1 &&
                    breakdown.ranking.priorBonus != 0
                ) {
                    failures.add(
                        "tier01 prior nonzero for " +
                            candidate.packageName,
                    )
                }
            }
        }
        for ((pkg, expected) in desired.exactPriorBonus) {
            val row = ranked.firstOrNull { it.first.packageName == pkg }
            if (row == null ||
                row.second.ranking.priorBonus != expected
            ) {
                failures.add(
                    "exactPriorBonus $pkg=" +
                        "${row?.second?.ranking?.priorBonus} " +
                        "want $expected",
                )
            }
        }
        return failures
    }

    /**
     * B3 loud failure: fields the shipped adapter does not
     * consume (graph/newInstall/queryLearning priors,
     * catalogAliases, expectedCatalogTierLabel) must be listed
     * in the case's acknowledgedInertInputs. An unacknowledged
     * inert field fails the case instead of letting its PASS be
     * read as evidence about a mechanism that never ran. P5b
     * adapter wiring (Add3/Add4/Add6) removes the acknowledgment
     * and re-baselines in the same PR.
     */
    internal fun unacknowledgedInertInputs(
        case: EvalCase,
    ): List<String> {
        val inert = mutableSetOf<String>()
        for (override in case.poolOverrides) {
            if (override.graphPrior != null) inert.add("graphPrior")
            if (override.newInstallPrior != null) {
                inert.add("newInstallPrior")
            }
            if (override.queryLearningPrior != null) {
                inert.add("queryLearningPrior")
            }
            if (override.catalogAliases.isNotEmpty()) {
                inert.add("catalogAliases")
            }
        }
        if (case.desired.expectedCatalogTierLabel != null) {
            inert.add("expectedCatalogTierLabel")
        }
        return (inert - case.acknowledgedInertInputs.toSet()).map {
            "unacknowledged inert input $it: shipped adapter " +
                "does not consume it; acknowledge explicitly in " +
                "acknowledgedInertInputs or wire the P5b adapter"
        }
    }

    fun evaluateDev(corpus: EvalCorpus): List<CaseOutcome> {
        val synth = DikcizSearchSynthGenerator.generate(
            corpus.core124,
            corpus.syntheticSeed,
            heldOut = false,
        )
        return (corpus.cases + synth).map { evaluateCase(it, corpus) }
    }

    fun evaluateHeldOut(
        dev: EvalCorpus,
        heldOut: EvalCorpus,
    ): List<CaseOutcome> {
        val synth = DikcizSearchSynthGenerator.generate(
            dev.core124,
            heldOut.syntheticSeed,
            heldOut = true,
        )
        return (heldOut.cases + synth).map {
            evaluateCase(it, heldOut)
        }
    }

    /**
     * 512-pool latency: 14 review queries, 200 warmup + 100
     * measured iterations (one iteration ranks all 14 queries;
     * reported per-query median/p95 in microseconds).
     */
    fun measureLatency512(corpus: EvalCorpus): Pair<Long, Long> {
        val pool = corpus.pool("core-512")
        val queries = listOf(
            "s", "sg", "sgv", "2", "2p", "2pa", "2pas", "2pass",
            "Nuse", "Rddt", "AGV", "fen", "fenimi", "goo maps",
        )
        var sink = 0
        fun iteration(): Long {
            val start = System.nanoTime()
            for (query in queries) {
                sink += adapter.rankApps(pool, query).size
            }
            return System.nanoTime() - start
        }
        repeat(200) { iteration() }
        val samplesUs = (1..100).map {
            iteration() / 1000 / queries.size
        }.sorted()
        check(sink > 0) { "latency sink empty" }
        return samplesUs[samplesUs.size / 2] to
            samplesUs[(samplesUs.size * 95) / 100]
    }

    companion object {
        fun baselineFile(): File {
            val candidates = listOf(
                "src/testDikcizDebug/resources/" +
                    "search-eval-baseline-v1.json",
                "app/src/testDikcizDebug/resources/" +
                    "search-eval-baseline-v1.json",
            )
            for (path in candidates) {
                val file = File(path)
                if (file.parentFile?.isDirectory == true) return file
            }
            throw IllegalStateException(
                "baseline resource directory not found",
            )
        }

        fun loadSnapshot(): BaselineSnapshot {
            val text = DikcizSearchEvalCorpusLoader.resourceText(
                "search-eval-baseline-v1.json",
            )
            return DikcizSearchEvalMetrics.snapshotFromJson(
                JSONObject(text),
            )
        }

        fun writeSnapshot(snapshot: BaselineSnapshot) {
            val json = DikcizSearchEvalMetrics
                .snapshotToJson(snapshot)
            baselineFile().writeText(json.toString(1) + "\n")
        }

        /**
         * Bidirectional curated ledger check: PASS cases must
         * meet desired, KNOWN_FAIL cases must not (unexpected
         * pass flips the ledger explicitly, never silently).
         * Generated Cat H cases carry SNAPSHOT status and are
         * locked by the snapshot ledger instead.
         */
        fun curatedLedgerFailures(
            outcomes: List<CaseOutcome>,
        ): List<String> = outcomes
            .filter { it.case.baselineStatus != "SNAPSHOT" }
            .mapNotNull { outcome ->
                val expectedPass =
                    outcome.case.baselineStatus == "PASS"
                if (expectedPass == outcome.desiredMet) {
                    null
                } else {
                    "${outcome.case.id}: baselineExpectation=" +
                        "${outcome.case.baselineStatus} but desired " +
                        (if (outcome.desiredMet) {
                            "MET (unexpected pass, flip ledger)"
                        } else {
                            "FAILED ${outcome.failures}"
                        })
                }
            }
    }
}
