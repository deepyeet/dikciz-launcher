package org.fossify.home.dikciz.eval

import java.io.File
import org.fossify.home.dikciz.DikcizAliasCatalog
import org.fossify.home.dikciz.DikcizAppGraphEngine
import org.fossify.home.dikciz.DikcizCatalogAliasEntry
import org.fossify.home.dikciz.DikcizFrecencyScoring
import org.fossify.home.dikciz.DikcizFuzzySearch
import org.fossify.home.dikciz.DikcizNewInstallTracker
import org.fossify.home.dikciz.DikcizSearchScoreBreakdown
import org.json.JSONObject

/**
 * P5a-E3 harness engine + shipped-production adapter.
 *
 * Ranking order and breakdowns come from production
 * [DikcizFrecencyScoring.explainSearchMatchingBy] (the
 * generic twin of the drawer path), including Tier 2.5
 * catalog aliases loaded from the real production asset
 * and the unified 2-slope prior. Every case cross-checks
 * that sorting by the breakdown keys reproduces the
 * production order exactly.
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
     * AN-F1 B3 anti-hiding ranking: catalogAliasesEnabled
     * = false (empty catalog for every candidate, including
     * pool-override aliases). A CATALOG_ALIAS_KOTLIN_ONLY
     * exclusion is valid only if this top-1 equals the JS
     * top-1, proving no pure-text divergence hides behind
     * the catalog.
     */
    fun rankAppsWithoutCatalog(
        candidates: List<EvalCandidate>,
        query: String,
    ): List<Pair<EvalCandidate, DikcizSearchScoreBreakdown>>

    /**
     * Replay query hook. AG-W1: the graph prior is real —
     * launches feed [DikcizAppGraphEngine] as own starts,
     * anchor is the last start within 15 min, co-open the
     * last 5 different apps within 30 min. JS parity does
     * not know the graph; replay cases carry
     * jsParityRequired=false by name in the corpus.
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
    ): List<Pair<EvalCandidate, DikcizSearchScoreBreakdown>> =
        rankApps(candidates, query, catalogEnabled = true)

    override fun rankAppsWithoutCatalog(
        candidates: List<EvalCandidate>,
        query: String,
    ): List<Pair<EvalCandidate, DikcizSearchScoreBreakdown>> =
        rankApps(candidates, query, catalogEnabled = false)

    private fun rankApps(
        candidates: List<EvalCandidate>,
        query: String,
        catalogEnabled: Boolean,
    ): List<Pair<EvalCandidate, DikcizSearchScoreBreakdown>> =
        DikcizFrecencyScoring.explainSearchMatchingBy(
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
            catalogAliases = { candidate ->
                if (!catalogEnabled) {
                    emptyList()
                } else if (candidate.catalogAliases.isNotEmpty()) {
                    candidate.catalogAliases.map { term ->
                        DikcizCatalogAliasEntry(term)
                    }
                } else {
                    catalogByPackage[
                        DikcizAliasCatalog.basePackageName(
                            candidate.packageName,
                        )
                    ].orEmpty()
                }
            },
            newInstallDecay = { it.newInstallPrior },
            graphAffinity = { it.graphPrior },
            queryAffinity = { it.queryLearningPrior },
        )

    override fun rankAppsWithContext(
        context: ReplayContext,
        query: String,
    ): List<Pair<EvalCandidate, DikcizSearchScoreBreakdown>> =
        rankApps(contextCandidates(context), query)

    override fun rankBarSnapshot(
        context: ReplayContext,
        barSize: Int,
    ): List<EvalCandidate> {
        val ranked = context.appStates.values
            .sortedWith(
                compareBy<ReplayAppState> { it.pinIndex ?: Int.MAX_VALUE }
                    .thenByDescending { it.frecencyScore }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) {
                        it.candidate.label
                    }
                    .thenBy { it.candidate.component },
            )
        val bar = ranked.take(barSize).toMutableList()
        // Add 4 tail slot: a qualifying fresh install occupies
        // only slot K-1, displacing its previous occupant;
        // slots 0..K-2 never move.
        if (barSize >= 2) {
            val visibleHead = bar.dropLast(1)
                .map { it.candidate.packageName }
                .toSet()
            val tail = DikcizNewInstallTracker.tailSlotCandidate(
                ranked.map { state ->
                    DikcizNewInstallTracker.TailCandidate(
                        packageName = state.candidate.packageName,
                        decay = newInstallDecay(context, state),
                        ageMinutes = (
                            context.nowMin - state.installedAtMin
                            ).toDouble(),
                        launchesSinceInstall =
                            state.launchMinutes.size,
                    )
                },
                alreadyVisible = visibleHead,
            )
            if (tail != null &&
                bar.lastOrNull()?.candidate?.packageName !=
                tail.packageName
            ) {
                val state = ranked.first {
                    it.candidate.packageName == tail.packageName
                }
                if (bar.size == barSize) bar.removeAt(bar.lastIndex)
                bar.add(state)
            }
        }
        return bar.map { state ->
            state.candidate.copy(
                frecency = state.frecencyScore,
                pinIndex = state.pinIndex,
                contextMultiplier = state.contextMultiplier,
            )
        }
    }

    private fun newInstallDecay(
        context: ReplayContext,
        state: ReplayAppState,
    ): Double = DikcizNewInstallTracker.decayFromTimestamps(
        // Replay epoch shifted +43200 min so t=0 installs are
        // not the tracker's unknown-install sentinel (0 ms):
        // pre-existing apps (-43200) land exactly on the
        // launcher first run and never boost; installs at or
        // after t=0 are fresh.
        firstInstallMs = (state.installedAtMin + 43_200L) * 60_000L,
        launcherFirstRunMs = 0L,
        nowMs = (context.nowMin + 43_200L) * 60_000L,
        launchesSinceInstall = state.launchMinutes.size,
    )

    private fun contextCandidates(
        context: ReplayContext,
    ): List<EvalCandidate> {
        val graph = graphAffinities(context)
        return context.appStates.values.map { state ->
            state.candidate.copy(
                frecency = state.frecencyScore,
                pinIndex = state.pinIndex,
                contextMultiplier = state.contextMultiplier,
                newInstallPrior = newInstallDecay(context, state),
                graphPrior = graph[state.candidate.packageName]
                    ?: 0.0,
            )
        }
    }

    /**
     * AG-W1 graph affinity per package for one query,
     * under production rules (review B3): the anchor is
     * the owner's last launcher start at most 15 min
     * old, never the foreground app — an app started
     * outside the launcher is exactly what §3.10/§12
     * decided not to use, so `setForeground` in the
     * corpus does not create an anchor. Co-open is the
     * last 5 distinct apps started within 30 min.
     * Replay launches carry no source, so weight 1.0
     * (deliberate pick) is the adapter's stated
     * assumption.
     */
    private fun graphAffinities(
        context: ReplayContext,
    ): Map<String, Double> {
        if (context.launchHistory.isEmpty()) return emptyMap()
        val baseMs = 1_700_000_000_000L
        val engine = DikcizAppGraphEngine()
        for ((pkg, atMin) in context.launchHistory) {
            engine.recordLaunch(
                "$pkg/.Main", baseMs + atMin * 60_000L, 1.0,
            )
        }
        val nowMs = baseMs + context.nowMin * 60_000L
        val last = context.launchHistory.last()
        val anchor = if (context.nowMin - last.second in 0..15) {
            "${last.first}/.Main"
        } else {
            null
        }
        val coOpen = context.launchHistory.asReversed()
            .filter { context.nowMin - it.second in 0..30 }
            .map { "${it.first}/.Main" }
            .distinct()
            .filter { it != anchor }
            .take(5)
        return context.appStates.keys.associateWith { pkg ->
            if ("$pkg/.Main" == anchor) {
                0.0
            } else {
                engine.graphAffinity(
                    "$pkg/.Main", anchor, coOpen, nowMs,
                )
            }
        }
    }

    /**
     * The real production catalog asset, parsed by the
     * production parser. The garbage gate therefore measures
     * the full loaded catalog over core-512, not a mock.
     */
    internal val catalogByPackage:
        Map<String, List<DikcizCatalogAliasEntry>> by lazy {
            val candidates = listOf(
                "src/dikciz/assets/search/app-aliases.json",
                "app/src/dikciz/assets/search/app-aliases.json",
            )
            val file = candidates.map { File(it) }
                .firstOrNull { it.isFile }
                ?: throw IllegalStateException(
                    "app-aliases.json not found",
                )
            val result = DikcizAliasCatalog.parse(file.readText())
            check(result.rejection == null) {
                "production catalog rejected: ${result.rejection}"
            }
            result.byPackage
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
            catalogExclusion = case.jsParityExclusionClass
                ?.let { exclusionClass ->
                    val top = ranked.firstOrNull()
                    CatalogExclusionEvidence(
                        id = case.id,
                        exclusionClass = exclusionClass,
                        kotlinTop1 = top?.first?.packageName,
                        kotlinTop1Channel =
                            top?.second?.channel?.name,
                        kotlinTop1Tier =
                            top?.second?.ranking?.tier,
                        kotlinCatalogDisabledTop1 = adapter
                            .rankAppsWithoutCatalog(
                                candidates,
                                query,
                            )
                            .firstOrNull()?.first?.packageName,
                        kotlinDesiredMet = failures.isEmpty(),
                    )
                },
        )
    }

    private val replicaComparator =
        compareBy<Pair<EvalCandidate, DikcizSearchScoreBreakdown>> {
            // Production order class: exact 0, prefix/user
            // alias 1, strong literal 2, catalog Tier 2.5 3,
            // weak literal 4 (empty query stays class 2).
            val breakdown = it.second
            when {
                breakdown.ranking.tier == 0 -> 0
                breakdown.ranking.tier == 1 -> 1
                breakdown.channel ==
                    org.fossify.home.dikciz.DikcizMatchChannel
                        .CATALOG_ALIAS -> 3
                breakdown.text.textScore == 0 -> 2
                breakdown.text.textScore >= 64 -> 2
                breakdown.channel ==
                    org.fossify.home.dikciz.DikcizMatchChannel
                        .LABEL_WINDOW &&
                    breakdown.text.textScore >= 52 -> 2
                else -> 4
            }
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
            if (desired.expectedCatalogTierLabel != null) {
                val row = ranked.firstOrNull {
                    it.first.packageName == catalog
                }
                if (row != null &&
                    row.second.ranking.tier >= 3 &&
                    row.second.ranking.tierLabel !=
                    desired.expectedCatalogTierLabel
                ) {
                    failures.add(
                        "catalog tier ${row.second.ranking.tierLabel} " +
                            "want ${desired.expectedCatalogTierLabel} " +
                            "for $catalog",
                    )
                }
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
     * B3 loud failure, now fully wired: graph/newInstall/
     * queryLearning priors, catalogAliases and
     * expectedCatalogTierLabel are all consumed by the
     * shipped adapter (Add 6 + Add 4 + unified prior), so
     * no input is inert. A stale acknowledgment in the
     * corpus fails loudly instead of silently persisting.
     */
    internal fun unacknowledgedInertInputs(
        case: EvalCase,
    ): List<String> = case.acknowledgedInertInputs.map {
        "stale inert-input acknowledgment $it: the shipped " +
            "adapter consumes it now; remove the acknowledgment"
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
