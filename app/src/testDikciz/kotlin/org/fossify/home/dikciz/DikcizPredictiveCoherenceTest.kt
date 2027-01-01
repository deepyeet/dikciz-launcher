package org.fossify.home.dikciz

import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * NS-5 predictive coherence: search never double-counts
 * follow + graph, stale/private anchors produce no
 * follow lift, new-install constants keep rep-03/rep-17
 * values, and paired shadow statistics are exact
 * per-trial differences with a sound 95% interval.
 */
class DikcizPredictiveCoherenceTest {
    private val day = DikcizFrecencyScoring.DAY_MILLISECONDS
    private val now = 400L * day

    private fun event(
        packageName: String,
        atMs: Long,
        previousPackage: String? = null,
        source: DikcizLaunchSource = DikcizLaunchSource.Drawer,
        charging: Boolean? = null,
        bluetoothBucket: String? = null,
    ) = DikcizLaunchEvent(
        packageName = packageName,
        timestampMilliseconds = atMs,
        source = source,
        previousPackage = previousPackage,
        charging = charging,
        bluetoothBucket = bluetoothBucket,
    )

    @Test
    fun useFollowFalseZeroesOnlyFollowLift() {
        val events = (0 until 20).map { index ->
            event(
                "com.target",
                now - index * day + 8 * 3_600_000L,
                previousPackage = "com.anchor",
                charging = true,
                bluetoothBucket = "car",
            )
        }
        fun context(useFollow: Boolean) = DikcizSearchContext(
            hourOfDay = 8,
            charging = true,
            previousPackage = "com.anchor",
            bluetoothBucket = "car",
            useCharging = true,
            useBluetooth = true,
            useFollow = useFollow,
        )
        val hourOf: (Long) -> Int = { 8 }
        val withFollow = DikcizContextBoost.lifts(
            listOf("com.target"), events, context(true), hourOf,
        ).getValue("com.target")
        val withoutFollow = DikcizContextBoost.lifts(
            listOf("com.target"), events, context(false), hourOf,
        ).getValue("com.target")
        assertEquals(0.6, withFollow.follow, 0.0)
        assertEquals(0.0, withoutFollow.follow, 0.0)
        // Hour/charging/Bluetooth lifts are untouched.
        assertEquals(withFollow.hour, withoutFollow.hour, 0.0)
        assertEquals(withFollow.charging, withoutFollow.charging, 0.0)
        assertEquals(
            withFollow.bluetooth, withoutFollow.bluetooth, 0.0,
        )
        assertTrue(withFollow.hour > 0.0)
        assertTrue(withFollow.charging > 0.0)
        assertTrue(withFollow.bluetooth > 0.0)
        // Default context is the old behaviour, byte-identical.
        val defaultMultiplier = DikcizContextBoost.multiplier(
            "com.target", events,
            DikcizSearchContext(
                hourOfDay = 8,
                charging = true,
                previousPackage = "com.anchor",
                bluetoothBucket = "car",
                useCharging = true,
                useBluetooth = true,
            ),
            hourOf,
        )
        val explicitMultiplier = DikcizContextBoost.multiplier(
            "com.target", events, context(true), hourOf,
        )
        assertEquals(explicitMultiplier, defaultMultiplier, 0.0)
        val graphOwned = DikcizContextBoost.multiplier(
            "com.target", events, context(false), hourOf,
        )
        assertEquals(
            minOf(
                2.0,
                1.0 + (withoutFollow.hour + withoutFollow.charging +
                    withoutFollow.bluetooth),
            ),
            graphOwned,
            0.0,
        )
        // Below the 2.0 cap the follow term is visible in
        // the multiplier itself: 6 events, half in-bucket.
        val smallEvents = (0 until 6).map { index ->
            event(
                "com.target",
                now - index * day +
                    (if (index < 3) 8 else 20) * 3_600_000L,
                previousPackage = "com.anchor",
            )
        }
        val smallHourOf: (Long) -> Int = { timestamp ->
            ((timestamp % day) / 3_600_000L).toInt()
        }
        fun smallMultiplier(useFollow: Boolean) =
            DikcizContextBoost.multiplier(
                "com.target", smallEvents,
                DikcizSearchContext(
                    hourOfDay = 8,
                    previousPackage = "com.anchor",
                    useFollow = useFollow,
                ),
                smallHourOf,
            )
        assertTrue(smallMultiplier(false) < smallMultiplier(true))
        assertEquals(1.25, smallMultiplier(false), 1e-9)
        assertEquals(1.85, smallMultiplier(true), 1e-9)
    }

    @Test
    fun freshAnchorDropsStalePrivateAndFuture() {
        val fresh = listOf(
            event("com.a", now - 5 * 60_000L),
            event("com.b", now - 60_000L),
        )
        assertEquals(
            "com.b",
            dikcizFreshAnchorPackage(fresh, now, emptySet()),
        )
        // Exactly 15 minutes is still fresh; 1 ms more is not.
        assertEquals(
            "com.b",
            dikcizFreshAnchorPackage(
                listOf(event("com.b", now - 15 * 60_000L)),
                now, emptySet(),
            ),
        )
        assertNull(
            dikcizFreshAnchorPackage(
                listOf(event("com.b", now - 15 * 60_000L - 1)),
                now, emptySet(),
            ),
        )
        // Stale last launch: no bridging to the older app.
        assertNull(
            dikcizFreshAnchorPackage(
                listOf(
                    event("com.a", now - 20 * 60_000L),
                    event("com.b", now - 16 * 60_000L),
                ),
                now, emptySet(),
            ),
        )
        // Hidden/dont-learn last launch: no anchor, even
        // though the app before it is fresh.
        assertNull(
            dikcizFreshAnchorPackage(
                fresh, now, setOf("com.b"),
            ),
        )
        // Future timestamp (clock skew) and empty log.
        assertNull(
            dikcizFreshAnchorPackage(
                listOf(event("com.b", now + 60_000L)),
                now, emptySet(),
            ),
        )
        assertNull(
            dikcizFreshAnchorPackage(emptyList(), now, emptySet()),
        )
    }

    @Test
    fun staleOrPrivateAnchorYieldsNoSuggestionTransition() {
        val events = mutableListOf<DikcizLaunchEvent>()
        for (index in 0 until 12) {
            events += event(
                "com.anchor", now - (12 - index) * day,
            )
            events += event(
                "com.target",
                now - (12 - index) * day + 60_000L,
                previousPackage = "com.anchor",
            )
        }
        events += event("com.anchor", now - 60_000L)
        val scores = mapOf(
            "com.target" to 0.9,
            "com.other" to 0.8,
            "com.anchor" to 0.7,
        )
        val labels = mapOf(
            "com.target" to "Target",
            "com.other" to "Other",
            "com.anchor" to "Anchor",
        )
        fun suggestions(anchor: String?) = DikcizSuggestions.rank(
            events = events,
            scores = scores,
            labels = labels,
            previousPackage = anchor,
            blocked = emptySet(),
            nowMilliseconds = now,
        )
        val freshAnchor = dikcizFreshAnchorPackage(
            events, now, emptySet(),
        )
        assertEquals("com.anchor", freshAnchor)
        assertTrue(
            suggestions(freshAnchor).any {
                it.why.startsWith("After")
            },
        )
        // Six hours later the same log has no live anchor.
        val staleAnchor = dikcizFreshAnchorPackage(
            events, now + 6 * 3_600_000L, emptySet(),
        )
        assertNull(staleAnchor)
        assertFalse(
            suggestions(staleAnchor).any {
                it.why.startsWith("After")
            },
        )
        // Hidden anchor: also no transition suggestion.
        val privateAnchor = dikcizFreshAnchorPackage(
            events, now, setOf("com.anchor"),
        )
        assertNull(privateAnchor)
        assertFalse(
            suggestions(privateAnchor).any {
                it.why.startsWith("After")
            },
        )
    }

    @Test
    fun newInstallPolicyKeepsRep03AndRep17Values() {
        assertEquals(
            180.0, DikcizNewInstallPolicy.SEARCH_WINDOW_MINUTES, 0.0,
        )
        assertEquals(
            120.0, DikcizNewInstallPolicy.TAIL_WINDOW_MINUTES, 0.0,
        )
        assertEquals(
            114.0, DikcizNewInstallPolicy.FREQUENT_WINDOW_MINUTES,
            0.0,
        )
        assertEquals(3, DikcizNewInstallPolicy.MAX_BOOSTED_LAUNCHES)
        assertEquals(
            0.15, DikcizNewInstallPolicy.MIN_TAIL_DECAY, 0.0,
        )
        // Tracker aliases are the same values (rep-03).
        assertEquals(
            DikcizNewInstallPolicy.SEARCH_WINDOW_MINUTES,
            DikcizNewInstallTracker.SEARCH_WINDOW_MINUTES, 0.0,
        )
        assertEquals(
            DikcizNewInstallPolicy.MAX_BOOSTED_LAUNCHES,
            DikcizNewInstallTracker.MAX_BOOSTED_LAUNCHES,
        )
        assertTrue(DikcizNewInstallTracker.decay(180.0, 0) > 0.0)
        assertEquals(
            0.0, DikcizNewInstallTracker.decay(180.001, 0), 0.0,
        )
        assertEquals(
            0.25, DikcizNewInstallTracker.decay(0.0, 3), 0.0,
        )
        assertEquals(
            0.0, DikcizNewInstallTracker.decay(0.0, 4), 0.0,
        )
        // Frequent cell boundary (rep-17): under 114
        // minutes and fewer than 4 launches, exactly.
        fun pick(ageMs: Long, launches: Int) =
            DikcizFrequentRanker.pickNewInstall(
                listOf(
                    NewInstall("com.new", now - ageMs, launches),
                ),
                now,
                emptySet(),
            )
        assertEquals("com.new", pick(114 * 60_000L - 1, 0))
        assertNull(pick(114 * 60_000L, 0))
        assertEquals("com.new", pick(60_000L, 3))
        assertNull(pick(60_000L, 4))
    }

    @Test
    fun pairedIdenticalArmsHaveZeroDelta() {
        val events = (0 until 60).map { index ->
            event(
                "com.app${index % 6}",
                now - (60 - index) * day,
            )
        }
        val paired = DikcizShadowEval.comparePaired(
            events = events,
            candidateRankAt = DikcizShadowEval::defaultRank,
        )
        val replay = DikcizShadowEval.replay(events)
        // Same trials as the shipped shadow replay.
        assertEquals(replay.evaluated, paired.evaluated)
        assertEquals(40, paired.evaluated)
        assertFalse(paired.insufficientSamples)
        for (metric in listOf(
            paired.hitAt4, paired.hitAt8, paired.mrr,
            paired.top8Churn,
        )) {
            assertEquals(0.0, metric.meanDelta, 0.0)
            assertEquals(0.0, metric.stdDev, 0.0)
            assertEquals(0.0, metric.ci95Low, 0.0)
            assertEquals(0.0, metric.ci95High, 0.0)
            assertEquals(
                metric.baselineMean, metric.candidateMean, 0.0,
            )
        }
        assertEquals(replay.hitAt4, paired.hitAt4.baselineMean, 0.0)
        assertEquals(
            replay.meanReciprocalRank, paired.mrr.baselineMean, 0.0,
        )
        assertEquals(
            replay.meanTop8Churn,
            paired.top8Churn.baselineMean, 0.0,
        )
        assertEquals(paired.evaluated - 1, paired.top8Churn.n)
    }

    @Test
    fun pairedCiMatchesHandComputedVector() {
        // 40 trials; candidate wins Hit@4 on the first
        // 30, ties the baseline on the last 10.
        val events = (0 until 40).map { index ->
            event("com.win", now + index * 60_000L)
        }
        val baseline: (List<DikcizLaunchEvent>, Long) ->
            List<String> = { _, _ ->
            listOf("com.a", "com.b", "com.c", "com.d", "com.win")
        }
        val candidate: (List<DikcizLaunchEvent>, Long) ->
            List<String> = { prior, _ ->
            if (prior.size < 30) {
                listOf("com.win", "com.a", "com.b", "com.c", "com.d")
            } else {
                listOf("com.a", "com.b", "com.c", "com.d", "com.win")
            }
        }
        val paired = DikcizShadowEval.comparePaired(
            events = events,
            baselineRankAt = baseline,
            candidateRankAt = candidate,
            minimumHistory = 0,
        )
        assertEquals(40, paired.evaluated)
        assertFalse(paired.hitAt4.insufficientSamples)
        assertEquals(0.0, paired.hitAt4.baselineMean, 0.0)
        assertEquals(0.75, paired.hitAt4.candidateMean, 0.0)
        assertEquals(0.75, paired.hitAt4.meanDelta, 0.0)
        val expectedSd = sqrt(7.5 / 39.0)
        assertEquals(expectedSd, paired.hitAt4.stdDev, 1e-12)
        val halfWidth = DikcizShadowEval.tCritical95(39) *
            expectedSd / sqrt(40.0)
        assertEquals(
            0.75 - halfWidth, paired.hitAt4.ci95Low, 1e-12,
        )
        assertEquals(
            0.75 + halfWidth, paired.hitAt4.ci95High, 1e-12,
        )
        assertTrue(paired.hitAt4.ci95Low > 0.0)
        // MRR delta: 30 trials of +0.8, 10 of 0.
        assertEquals(0.6, paired.mrr.meanDelta, 1e-12)
        // Same top-8 set in both arms: no churn delta.
        assertEquals(0.0, paired.top8Churn.meanDelta, 0.0)
        assertEquals(39, paired.top8Churn.n)
    }

    @Test
    fun pairedDeterministicShiftAndInsufficientSamples() {
        val baseline: (List<DikcizLaunchEvent>, Long) ->
            List<String> = { _, _ ->
            listOf("com.a", "com.b", "com.c", "com.d", "com.win")
        }
        val candidate: (List<DikcizLaunchEvent>, Long) ->
            List<String> = { _, _ ->
            listOf("com.win", "com.a", "com.b", "com.c", "com.d")
        }
        val forty = (0 until 40).map { index ->
            event("com.win", now + index * 60_000L)
        }
        val shifted = DikcizShadowEval.comparePaired(
            events = forty,
            baselineRankAt = baseline,
            candidateRankAt = candidate,
            minimumHistory = 0,
        )
        assertEquals(1.0, shifted.hitAt4.meanDelta, 0.0)
        assertEquals(0.0, shifted.hitAt4.stdDev, 0.0)
        assertEquals(1.0, shifted.hitAt4.ci95Low, 0.0)
        assertTrue(shifted.hitAt4.ci95Low > 0.0)
        val ten = forty.take(10)
        val small = DikcizShadowEval.comparePaired(
            events = ten,
            baselineRankAt = baseline,
            candidateRankAt = candidate,
            minimumHistory = 0,
        )
        assertEquals(10, small.evaluated)
        assertTrue(small.insufficientSamples)
        assertTrue(small.hitAt4.insufficientSamples)
        val empty = DikcizShadowEval.comparePaired(
            events = emptyList(),
            baselineRankAt = baseline,
            candidateRankAt = candidate,
            minimumHistory = 0,
        )
        assertEquals(0, empty.evaluated)
        assertEquals(0, empty.hitAt4.n)
        assertTrue(empty.insufficientSamples)
        assertEquals(0.0, empty.hitAt4.ci95Low, 0.0)
    }

    /**
     * C6: the paired report split by launch source. The two
     * groups partition every trial, so evaluated, every
     * metric n and the weighted means add up to the totals;
     * churn is attributed to the group of the trial at which
     * it is measured.
     */
    @Test
    fun pairedGroupsSplitByLaunchSourceAndSumToTotals() {
        // Every source is classified exactly once.
        assertEquals(
            DikcizLaunchSource.entries.toSet(),
            DikcizLaunchSource.LESS_INFLUENCED +
                DikcizLaunchSource.INFLUENCED,
        )
        assertTrue(
            DikcizLaunchSource.LESS_INFLUENCED.intersect(
                DikcizLaunchSource.INFLUENCED,
            ).isEmpty(),
        )
        for (source in listOf(
            DikcizLaunchSource.Home,
            DikcizLaunchSource.Shortcut,
            DikcizLaunchSource.External,
            DikcizLaunchSource.Notification,
        )) {
            assertTrue(source.name, source.lessInfluenced)
        }
        for (source in listOf(
            DikcizLaunchSource.Dock,
            DikcizLaunchSource.Suggestion,
            DikcizLaunchSource.Search,
            DikcizLaunchSource.Drawer,
        )) {
            assertFalse(source.name, source.lessInfluenced)
        }

        val sources = DikcizLaunchSource.entries
        val events = (0 until 80).map { index ->
            event(
                "com.win",
                now + index * 60_000L,
                source = sources[index % sources.size],
            )
        }
        val baseline: (List<DikcizLaunchEvent>, Long) ->
            List<String> = { _, _ ->
            listOf("com.a", "com.b", "com.c", "com.d", "com.win")
        }
        val candidate: (List<DikcizLaunchEvent>, Long) ->
            List<String> = { prior, _ ->
            if (prior.size % 3 == 0) {
                listOf("com.win", "com.a", "com.b", "com.c", "com.x")
            } else {
                listOf("com.a", "com.b", "com.c", "com.d", "com.win")
            }
        }
        val paired = DikcizShadowEval.comparePaired(
            events = events,
            baselineRankAt = baseline,
            candidateRankAt = candidate,
            minimumHistory = 0,
        )
        assertEquals(80, paired.evaluated)
        assertEquals(40, paired.lessInfluenced.evaluated)
        assertEquals(40, paired.influenced.evaluated)
        assertEquals(
            paired.evaluated,
            paired.lessInfluenced.evaluated +
                paired.influenced.evaluated,
        )
        val totals = listOf(
            paired.hitAt4, paired.hitAt8, paired.mrr,
            paired.top8Churn,
        )
        val less = listOf(
            paired.lessInfluenced.hitAt4,
            paired.lessInfluenced.hitAt8,
            paired.lessInfluenced.mrr,
            paired.lessInfluenced.top8Churn,
        )
        val influenced = listOf(
            paired.influenced.hitAt4,
            paired.influenced.hitAt8,
            paired.influenced.mrr,
            paired.influenced.top8Churn,
        )
        for (index in totals.indices) {
            val total = totals[index]
            assertEquals(
                total.n,
                less[index].n + influenced[index].n,
            )
            // Weighted group means reproduce the total mean.
            fun weighted(
                pick: (DikcizShadowEval.PairedMetric) -> Double,
            ): Double = (
                pick(less[index]) * less[index].n +
                    pick(influenced[index]) * influenced[index].n
                ) / total.n
            assertEquals(
                total.baselineMean, weighted { it.baselineMean }, 1e-12,
            )
            assertEquals(
                total.candidateMean,
                weighted { it.candidateMean },
                1e-12,
            )
            assertEquals(
                total.meanDelta, weighted { it.meanDelta }, 1e-12,
            )
        }
        // Churn: first trial has no predecessor, the rest
        // partition by the group of the measured trial.
        assertEquals(79, paired.top8Churn.n)
        val json = paired.toJson()
        assertEquals(
            40,
            json.getJSONObject("lessInfluenced")
                .getInt("evaluated"),
        )
        assertEquals(
            40,
            json.getJSONObject("influenced").getInt("evaluated"),
        )
        assertTrue(
            json.getJSONObject("lessInfluenced")
                .getJSONArray("sources").toString()
                .contains("home"),
        )
    }

    @Test
    fun tCritical95MatchesReferenceValues() {
        assertEquals(12.706, DikcizShadowEval.tCritical95(1), 0.0)
        assertEquals(4.303, DikcizShadowEval.tCritical95(2), 0.0)
        assertTrue(DikcizShadowEval.tCritical95(9) in 2.25..2.27)
        assertTrue(DikcizShadowEval.tCritical95(29) in 2.04..2.05)
        assertTrue(DikcizShadowEval.tCritical95(199) in 1.96..1.98)
        assertTrue(DikcizShadowEval.tCritical95(1000) in 1.96..1.97)
    }

    @Test
    fun categorySemanticLinksCapAndExcludeGeneric() {
        val links = DikcizCategorySemanticLinks(
            mapOf(
                "com.a" to setOf("Travel"),
                "com.b" to setOf(" travel "),
                "com.c" to setOf("System"),
                "com.d" to setOf("System", "Ungrouped"),
                "com.e" to setOf("Finance"),
            ),
        )
        assertEquals(
            1.0,
            links.semanticAffinity(
                listOf("com.a/.Main"), "com.b/.Main",
            ),
            0.0,
        )
        // Work copy of the same app links by package.
        assertEquals(
            1.0,
            links.semanticAffinity(
                listOf("com.a/.Main"), "com.b/.Main#u10",
            ),
            0.0,
        )
        assertEquals(
            0.0,
            links.semanticAffinity(
                listOf("com.c/.Main"), "com.d/.Main",
            ),
            0.0,
        )
        assertEquals(
            0.0,
            links.semanticAffinity(
                listOf("com.a/.Main"), "com.e/.Main",
            ),
            0.0,
        )
        assertEquals(
            0.0,
            links.semanticAffinity(
                listOf("com.a/.Main"), "com.unknown/.Main",
            ),
            0.0,
        )
        // Same app in another profile: no self-link.
        assertEquals(
            0.0,
            links.semanticAffinity(
                listOf("com.b/.Main#u10"), "com.b/.Main",
            ),
            0.0,
        )
        // Engine blend caps the contribution at 0.15.
        val engine = DikcizAppGraphEngine(
            semanticProvider = links,
        )
        assertEquals(
            DikcizCategorySemanticLinks.MAX_CONTRIBUTION,
            engine.graphAffinity(
                candidate = "com.b/.Main",
                anchor = "com.a/.Main",
                background = emptyList(),
                nowMs = now,
            ),
            0.0,
        )
        // Blocked packages are stripped from categories.
        val fromCategories =
            DikcizCategorySemanticLinks.fromCategories(
                categories = listOf(
                    DikcizAppCategory(
                        id = "travel",
                        title = "Travel",
                        components = listOf(
                            "com.a/.Main", "com.b/.Main",
                        ),
                    ),
                    DikcizAppCategory(
                        id = "system",
                        title = "System",
                        components = listOf(
                            "com.c/.Main", "com.d/.Main",
                        ),
                    ),
                ),
                blockedPackages = setOf("com.b"),
            )
        assertEquals(
            0.0,
            fromCategories.semanticAffinity(
                listOf("com.a/.Main"), "com.b/.Main",
            ),
            0.0,
        )
        assertEquals(
            0.0,
            fromCategories.semanticAffinity(
                listOf("com.c/.Main"), "com.d/.Main",
            ),
            0.0,
        )
    }

    private fun graphPrior(): List<DikcizLaunchEvent> {
        val events = mutableListOf<DikcizLaunchEvent>()
        // Eight habitual apps with long histories.
        for (app in 0 until 8) {
            for (index in 0 until 20) {
                events += event(
                    "com.habit$app",
                    now - (30 - index) * day + app * 3_600_000L,
                )
            }
        }
        // Anchor -> target, five recent transitions.
        for (index in 0 until 5) {
            val at = now - (5 - index) * day
            events += event("com.anchor", at)
            events += event(
                "com.target", at + 5 * 60_000L,
                previousPackage = "com.anchor",
            )
        }
        events += event("com.anchor", now - 60_000L)
        return events.sortedBy { it.timestampMilliseconds }
    }

    @Test
    fun graphRankerLiftsTransitionTarget() {
        val prior = graphPrior()
        val baseline = DikcizShadowEval.defaultRank(prior, now)
        val candidate = DikcizShadowEval.GraphRanker()
            .rank(prior, now)
        assertEquals(baseline.toSet(), candidate.toSet())
        assertTrue(
            candidate.indexOf("com.target") <
                baseline.indexOf("com.target"),
        )
        // Stale anchor and no co-open background: the
        // graph term is exactly zero, candidate == shipped.
        val staleNow = now + 31 * 60_000L
        assertEquals(
            DikcizShadowEval.defaultRank(prior, staleNow),
            DikcizShadowEval.GraphRanker().rank(prior, staleNow),
        )
    }

    @Test
    fun graphRankerIncrementalMatchesRebuild() {
        val prior = graphPrior()
        val half = prior.take(prior.size / 2)
        val incremental = DikcizShadowEval.GraphRanker()
        incremental.rank(half, half.last().timestampMilliseconds)
        val extended = incremental.rank(prior, now)
        val rebuilt = DikcizShadowEval.GraphRanker().rank(prior, now)
        assertEquals(rebuilt, extended)
        // A different sequence resets instead of extending.
        val other = listOf(
            event("com.x", now - day),
            event("com.y", now - 60_000L),
        )
        assertEquals(
            DikcizShadowEval.GraphRanker().rank(other, now),
            incremental.rank(other, now),
        )
    }

    @Test
    fun searchUseFollowDependsOnSurfaceGraphInputs() {
        // Drawer (graph inputs): graph search with data
        // owns follow, context follow off (no double
        // count). Categories widget (no graph inputs):
        // follow stays on, or its transition signal would
        // silently vanish (NS-5 review B3).
        assertFalse(
            dikcizSearchUseFollow(
                graphSearchEnabled = true,
                hasGraphData = true,
                surfaceHasGraphInputs = true,
            ),
        )
        assertTrue(
            dikcizSearchUseFollow(
                graphSearchEnabled = true,
                hasGraphData = true,
                surfaceHasGraphInputs = false,
            ),
        )
        // Graph off or empty: follow on everywhere,
        // byte-identical to the pre-NS-5 context.
        for (surfaceHasGraphInputs in listOf(true, false)) {
            assertTrue(
                dikcizSearchUseFollow(
                    graphSearchEnabled = false,
                    hasGraphData = true,
                    surfaceHasGraphInputs =
                        surfaceHasGraphInputs,
                ),
            )
            assertTrue(
                dikcizSearchUseFollow(
                    graphSearchEnabled = true,
                    hasGraphData = false,
                    surfaceHasGraphInputs =
                        surfaceHasGraphInputs,
                ),
            )
        }
    }

    @Test
    fun shadowBlockedLaunchesAreTailClearMarkersOnly() {
        val blocked = setOf("com.hidden")
        // Trial set and counts are the filtered log's:
        // blocked launches are never targets and never
        // counted, but they stay in the prior the rankers
        // see so context can clear at them (B1).
        val learnable = (0 until 60).map { index ->
            event(
                "com.app${index % 6}",
                now - (60 - index) * day,
            )
        }
        val raw = learnable.flatMap { entry ->
            listOf(
                entry,
                event(
                    "com.hidden",
                    entry.timestampMilliseconds + 60_000L,
                ),
            )
        }
        val priors = mutableListOf<List<DikcizLaunchEvent>>()
        val recording: (List<DikcizLaunchEvent>, Long) ->
            List<String> = { prior, at ->
            priors += prior.toList()
            DikcizShadowEval.defaultRank(
                prior, at, blockedPackages = blocked,
            )
        }
        val replay = DikcizShadowEval.replay(
            raw, rankAt = recording,
            blockedPackages = blocked,
        )
        val filtered = DikcizShadowEval.replay(learnable)
        assertEquals(60, replay.events)
        assertEquals(filtered.evaluated, replay.evaluated)
        assertEquals(60, replay.bySource.values.sum())
        assertTrue(priors.isNotEmpty())
        assertTrue(
            priors.all { prior ->
                prior.any { it.packageName == "com.hidden" }
            },
        )
        val paired = DikcizShadowEval.comparePaired(
            events = raw,
            baselineRankAt = recording,
            candidateRankAt = recording,
            blockedPackages = blocked,
        )
        assertEquals(filtered.evaluated, paired.evaluated)
        assertEquals(0.0, paired.hitAt4.meanDelta, 0.0)
    }

    @Test
    fun graphRankerDoesNotBridgeOverBlockedMarker() {
        val blocked = setOf("com.hidden")
        // Anchor -> target habit, then anchor again with a
        // blocked launch after it: the marker clears the
        // anchor, the session tail and the background, so
        // the candidate is exactly the shipped baseline
        // and the blocked app is never ranked.
        val prior = graphPrior() + listOf(
            event("com.hidden", now - 30_000L),
        )
        val baseline = DikcizShadowEval.defaultRank(
            prior, now, blockedPackages = blocked,
        )
        val candidate = DikcizShadowEval.GraphRanker(
            blockedPackages = blocked,
        ).rank(prior, now)
        assertEquals(baseline, candidate)
        assertFalse("com.hidden" in candidate)
        // Without the marker the same prior lifts target
        // (graphRankerLiftsTransitionTarget), so equality
        // here is the marker clearing, not a dead graph.
        // Background before a marker does not bridge into
        // co-open either: background, marker, anchor.
        val habits = (0 until 8).flatMap { app ->
            (0 until 20).map { index ->
                event(
                    "com.habit$app",
                    now - (30 - index) * day +
                        app * 3_600_000L,
                )
            }
        }
        val bridged = habits + listOf(
            event("com.habit7", now - 10 * 60_000L),
            event("com.hidden", now - 5 * 60_000L),
            event("com.anchor", now - 60_000L),
        )
        assertEquals(
            DikcizShadowEval.defaultRank(
                bridged, now, blockedPackages = blocked,
            ),
            DikcizShadowEval.GraphRanker(
                blockedPackages = blocked,
            ).rank(bridged, now),
        )
    }

    @Test
    fun semanticArmIsLabelledExcludedFromFlipGate() {
        val events = (0 until 40).map { index ->
            event("com.win", now + index * 60_000L)
        }
        val paired = DikcizShadowEval.comparePaired(
            events = events,
            candidateRankAt = DikcizShadowEval::defaultRank,
            minimumHistory = 0,
        )
        // Graph arm: gate-eligible, gate stated in output.
        val graphJson = paired.toJson()
        assertTrue(graphJson.getBoolean("flipGateEligible"))
        assertFalse(graphJson.has("flipGateExclusion"))
        assertEquals(
            200,
            graphJson.getJSONObject("flipGate")
                .getInt("minimumTrials"),
        )
        assertEquals(
            DikcizShadowEval.FLIP_GATE_MINIMUM_TRIALS,
            graphJson.getJSONObject("flipGate")
                .getInt("minimumTrials"),
        )
        // Semantic arm: labelled excluded in the output
        // itself, with the label-leakage reason (B2).
        val semanticJson = paired.toJson(
            flipGateEligible = false,
            flipGateExclusion =
                DikcizShadowEval.SEMANTIC_FLIP_GATE_EXCLUSION,
        )
        assertFalse(
            semanticJson.getBoolean("flipGateEligible"),
        )
        assertTrue(
            semanticJson.getString("flipGateExclusion")
                .contains("leak label information"),
        )
    }

    @Test
    fun semanticRankerLiftsCoCategoryApp() {
        val prior = graphPrior()
        val graphOnly = DikcizShadowEval.GraphRanker()
            .rank(prior, now)
        val semantic = DikcizShadowEval.GraphRanker(
            semanticProvider = DikcizCategorySemanticLinks(
                mapOf(
                    "com.anchor" to setOf("Travel"),
                    "com.habit7" to setOf("Travel"),
                ),
            ),
        ).rank(prior, now)
        assertTrue(
            semantic.indexOf("com.habit7") <=
                graphOnly.indexOf("com.habit7"),
        )
    }
}
