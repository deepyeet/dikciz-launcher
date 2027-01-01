package org.fossify.home.dikciz

import android.content.Context
import java.io.File
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import org.json.JSONArray
import org.json.JSONObject

/**
 * Frecency-everywhere engine (0.54.0, backlog top-5 items 1-3 + 5):
 * the pure ranking mathematics behind day-saturation, session
 * dedupe, source-weighted training, the two-timescale burst model,
 * stability hysteresis with a churn budget, context boosts, why
 * labels, and the shadow-evaluation / walk-forward replay harness.
 *
 * Principles (owner-set): prediction is additive, never
 * substitutive; pinned/spatial order is stable; nothing
 * auto-launches; hysteresis and cooldowns gate visible change;
 * learning stays on-device and only aggregates leave via MCP;
 * every rank is explainable and correctable; instrument before
 * tuning (the shadow harness measures the model that ships, it
 * does not silently replace it).
 *
 * Everything here is pure and deterministic given its inputs so
 * the DEPSTECH acceptance shape (rises during a project burst,
 * out of the top-8 ~3 idle days, out of the top-16 ~7 idle days,
 * fast return on reuse) is a unit test, not a hope.
 */

/** Where a launch came from. Training weight differs by source. */
internal enum class DikcizLaunchSource(val persistedValue: String, val trainingWeight: Double) {
    // Typed a query and picked it: strongest intent signal.
    Search("search", 1.0),
    // Picked from the alphabetical drawer: deliberate.
    Drawer("drawer", 0.9),
    // Tapped a home tile / group / chrome shortcut: deliberate
    // but spatially habitual, so slightly less informative.
    Home("home", 0.8),
    // Tapped the frecency dock: the model suggested it, so
    // training on it at full weight is a feedback loop.
    Dock("dock", 0.5),
    // Tapped a next-app suggestion (0.55.0): same feedback-loop
    // guard as the dock. Older builds skip these log rows.
    Suggestion("suggestion", 0.5),
    // Deep link / shortcut / provider result.
    Shortcut("shortcut", 0.7),
    // Notification tap: the app summoned the user, not the
    // reverse. Near-zero training weight.
    Notification("notification", 0.05),
    // Anything else the launcher merely observed.
    External("external", 0.3),
    ;

    /**
     * C6 evidence split. With the graph on it chooses what
     * Frequent shows, so launches from surfaces it influences
     * (dock, suggestion, search, app list) favour it in the
     * paired report. Home tile, shortcut and external launches
     * are less influenced; a notification tap is the app
     * summoning the user, so it belongs with them. The two
     * groups partition every trial, so their counts add up to
     * the report totals. Less influenced is not unbiased:
     * what Frequent showed earlier still shapes habits.
     */
    val lessInfluenced: Boolean
        get() = this in LESS_INFLUENCED

    companion object {
        val LESS_INFLUENCED: Set<DikcizLaunchSource> = setOf(
            Home, Shortcut, External, Notification,
        )
        val INFLUENCED: Set<DikcizLaunchSource> = setOf(
            Dock, Suggestion, Search, Drawer,
        )

        fun fromPersistedValue(value: String): DikcizLaunchSource? =
            entries.firstOrNull { it.persistedValue == value }
    }
}

/**
 * One launcher-observed launch. Metadata only: package, time,
 * source, query-length bucket (never query text), the rank the
 * chosen app held on the surface it was picked from (-1 unknown),
 * and the previously launched package (transition learning).
 * Private derived data: deletable, never backed up or synced,
 * and only aggregates leave the device (shadow metrics).
 */
internal data class DikcizLaunchEvent(
    val packageName: String,
    val timestampMilliseconds: Long,
    val source: DikcizLaunchSource,
    val queryLength: Int = 0,
    val rankShown: Int = -1,
    val previousPackage: String? = null,
    // Tranche D context, recorded only when the owner opted in.
    val charging: Boolean? = null,
    val bluetoothBucket: String? = null,
)

internal object DikcizFrecencyMath {
    /** Launches within this gap for one package are one session. */
    const val SESSION_GAP_MILLISECONDS = 30L * 60 * 1000

    /** Burst (short) timescale half-life: 18 hours. */
    const val BURST_HALF_LIFE_DAYS = 0.75

    /** Hard cap on the burst contribution before its weight. */
    const val DEFAULT_BURST_CAP = 1.1

    /** Context multiplier ceiling: context never dominates text. */
    const val MAXIMUM_CONTEXT_MULTIPLIER = 2.0

    /**
     * Day saturation: the effective launch count for one day.
     * sat(c) = 3 * (1 - exp(-c/3)): 1 -> 0.85, 3 -> 1.90,
     * 10 -> 2.89, 30 -> 3.00. Active days beat raw taps, so a
     * notification storm or a project binge cannot buy the
     * long-term rank in one afternoon.
     */
    fun saturatedDayCount(count: Double): Double {
        if (count <= 0.0) return 0.0
        return 3.0 * (1.0 - exp(-count / 3.0))
    }

    /**
     * Session dedupe + source weighting over raw events:
     * events for one package sorted by time, a new session
     * starts after [SESSION_GAP_MILLISECONDS] idle, and each
     * session contributes the maximum source weight inside it
     * (a search pick followed by dock taps is still one
     * deliberate session). Returns epoch-day -> effective count.
     */
    fun effectiveCountsByDay(
        events: List<DikcizLaunchEvent>,
    ): Map<Long, Double> {
        if (events.isEmpty()) return emptyMap()
        val sorted = events.sortedBy { it.timestampMilliseconds }
        val byDay = mutableMapOf<Long, Double>()
        var sessionStartDay = -1L
        var sessionWeight = 0.0
        var lastTimestamp = Long.MIN_VALUE
        fun flush() {
            if (sessionStartDay >= 0L && sessionWeight > 0.0) {
                byDay[sessionStartDay] =
                    (byDay[sessionStartDay] ?: 0.0) + sessionWeight
            }
        }
        for (event in sorted) {
            val day = event.timestampMilliseconds /
                DikcizFrecencyScoring.DAY_MILLISECONDS
            if (lastTimestamp == Long.MIN_VALUE ||
                event.timestampMilliseconds - lastTimestamp >
                SESSION_GAP_MILLISECONDS
            ) {
                flush()
                sessionStartDay = day
                sessionWeight = event.source.trainingWeight
            } else {
                sessionWeight = max(sessionWeight, event.source.trainingWeight)
            }
            lastTimestamp = event.timestampMilliseconds
        }
        flush()
        return byDay
    }

    /** Decayed saturated sum over day buckets (Double counts). */
    fun decayedSaturated(
        byDay: Map<Long, Double>,
        nowMilliseconds: Long,
        halfLifeDays: Double,
    ): Double {
        var total = 0.0
        for ((day, count) in byDay) {
            if (count <= 0.0) continue
            val bucketMidpoint = day * DikcizFrecencyScoring.DAY_MILLISECONDS +
                DikcizFrecencyScoring.DAY_MILLISECONDS / 2
            val ageDays = max(
                0.0,
                (nowMilliseconds - bucketMidpoint).toDouble() /
                    DikcizFrecencyScoring.DAY_MILLISECONDS,
            )
            total += saturatedDayCount(count) *
                DikcizFrecencyScoring.decay(ageDays, halfLifeDays)
        }
        return total
    }

    /**
     * Two-timescale burst term: saturated recent activity at an
     * 18h half-life, log-compressed and hard-capped. The cap is
     * what makes the burst temporary by construction: no amount
     * of project-day tapping can store more than [cap] of score,
     * and at 18h half-life ~3 idle days erase ~94% of it.
     */
    fun burstScore(
        byDay: Map<Long, Double>,
        nowMilliseconds: Long,
        cap: Double = DEFAULT_BURST_CAP,
    ): Double = min(
        cap.coerceAtLeast(0.0),
        burstScoreUncapped(byDay, nowMilliseconds),
    )

    /**
     * The burst term before its cap. Callers that need both
     * the capped score and whether the cap bound compute this
     * once and take `min(cap.coerceAtLeast(0.0), uncapped)`
     * themselves — identical to [burstScore] by construction,
     * without a second decayed-saturated pass.
     */
    fun burstScoreUncapped(
        byDay: Map<Long, Double>,
        nowMilliseconds: Long,
    ): Double {
        val decayed = decayedSaturated(
            byDay, nowMilliseconds, BURST_HALF_LIFE_DAYS,
        )
        return ln(1.0 + decayed)
    }
}

/**
 * Stability engine: hysteresis margin + churn budget over an
 * ordered surface (dock / frequent row). An incumbent keeps its
 * slot unless a challenger beats it by [margin]; at most
 * [churnBudget] of the first [protectedSlots] positions may
 * change identity per call (the caller persists a per-day
 * budget). Pins are exempt: explicit owner order always wins.
 * This is spatial stability, not score denial: the underlying
 * scores still move, the visible order just refuses to jitter.
 */
internal object DikcizStability {
    data class Result(
        val order: List<String>,
        /** Positions in the protected window whose identity changed. */
        val churn: Int,
        /**
         * Refusals this call: newcomer admissions the margin
         * held back, plus each adjacent pair whose swap the
         * margin refused, counted once per pair no matter how
         * many swap passes re-examine it.
         */
        val heldSwaps: Int,
    )

    fun stabilize(
        previousOrder: List<String>,
        ranked: List<String>,
        scores: Map<String, Double>,
        pinned: Set<String> = emptySet(),
        margin: Double = 0.15,
        churnBudget: Int = 4,
        protectedSlots: Int = 8,
    ): Result {
        if (previousOrder.isEmpty() || ranked.isEmpty()) {
            return Result(ranked, 0, 0)
        }
        val rankedSet = ranked.toSet()
        // First-occurrence rank per key, exactly what
        // ranked.indexOf returned, precomputed once: the
        // admission loop and every swap pass below used to
        // rescan ranked (and order) linearly, which is cubic
        // when hysteresisOrder protects the whole list.
        val rankedIndex = HashMap<String, Int>(ranked.size)
        ranked.forEachIndexed { index, key ->
            if (key !in rankedIndex) rankedIndex[key] = index
        }
        // Start from the previous order (survivors only), then
        // admit newcomers at their ranked position only when
        // they clear the margin against the incumbent they
        // would displace from the protected window. orderSet
        // mirrors order membership (kept in step on every
        // admission) so the already-present check is O(1);
        // swaps below only reorder, never change membership.
        val order = previousOrder.filter { it in rankedSet }.toMutableList()
        val orderSet = order.toMutableSet()
        var held = 0
        for (candidate in ranked) {
            if (candidate in orderSet) continue
            val candidateRankedIndex = rankedIndex.getValue(candidate)
            orderSet.add(candidate)
            if (candidate in pinned || candidateRankedIndex >= protectedSlots) {
                order.add(min(candidateRankedIndex, order.size), candidate)
                continue
            }
            val incumbent = order.getOrNull(protectedSlots - 1)
            val candidateScore = scores[candidate] ?: 0.0
            val incumbentScore = incumbent?.let { scores[it] ?: 0.0 } ?: 0.0
            if (incumbent == null || incumbent in pinned ||
                candidateScore > incumbentScore + margin
            ) {
                order.add(min(candidateRankedIndex, order.size), candidate)
            } else {
                held += 1
                order.add(candidate)
            }
        }
        // Adjacent-swap hysteresis inside the protected window:
        // a challenger directly below an incumbent swaps only
        // when it beats it by the margin (or is pinned).
        var swapped = true
        var guard = 0
        // A refused pair stays refused (scores, margin and
        // pins are fixed for the call) but is re-examined on
        // every pass other swaps keep alive; count it once.
        val heldPairs = mutableSetOf<Pair<String, String>>()
        while (swapped && guard < order.size * 2) {
            swapped = false
            guard += 1
            for (index in 0 until min(protectedSlots, order.size - 1)) {
                val incumbent = order[index]
                val challenger = order[index + 1]
                if (incumbent in pinned) continue
                val challengerScore = scores[challenger] ?: 0.0
                val incumbentScore = scores[incumbent] ?: 0.0
                // Both keys are in ranked by construction:
                // order holds only previous survivors of ranked
                // plus admitted ranked candidates.
                val rankedAhead = rankedIndex.getValue(challenger) <
                    rankedIndex.getValue(incumbent)
                if (rankedAhead &&
                    (challenger in pinned ||
                        challengerScore > incumbentScore + margin)
                ) {
                    order[index] = challenger
                    order[index + 1] = incumbent
                    swapped = true
                } else if (rankedAhead && heldPairs.add(incumbent to challenger)) {
                    held += 1
                }
            }
        }
        // Churn budget: if too many protected positions changed
        // identity, restore incumbents from the bottom of the
        // window up (least visible first) until within budget.
        fun churnOf(candidateOrder: List<String>): Int {
            val window = min(protectedSlots, previousOrder.size)
            var churn = 0
            for (index in 0 until window) {
                val current = candidateOrder.getOrNull(index)
                // Pin arrivals/departures are explicit owner
                // order, not churn.
                if (current != previousOrder[index] &&
                    current !in pinned &&
                    previousOrder[index] !in pinned
                ) {
                    churn += 1
                }
            }
            return churn
        }
        var churn = churnOf(order)
        if (churn > churnBudget) {
            val restored = order.toMutableList()
            var index = min(protectedSlots, previousOrder.size) - 1
            while (churn > churnBudget && index >= 0) {
                val incumbent = previousOrder[index]
                if (incumbent in rankedSet && incumbent !in pinned &&
                    restored.getOrNull(index) != incumbent &&
                    restored.getOrNull(index) !in pinned
                ) {
                    restored.remove(incumbent)
                    restored.add(min(index, restored.size), incumbent)
                    churn = churnOf(restored)
                }
                index -= 1
            }
            return Result(restored, churn, held)
        }
        return Result(order, churn, held)
    }
}

/**
 * Context for search ranking: hour bucket, charging, and the
 * previously launched package (transition affinity). Learned
 * from the on-device event log as counts; the multiplier is
 * capped at [DikcizFrecencyMath.MAXIMUM_CONTEXT_MULTIPLIER] and
 * exact/prefix text matches always outrank it (enforced by the
 * search ranker tier, not here).
 */
internal data class DikcizSearchContext(
    val hourOfDay: Int,
    val charging: Boolean = false,
    val previousPackage: String? = null,
    val bluetoothBucket: String? = null,
    val useCharging: Boolean = false,
    val useBluetooth: Boolean = false,
    /**
     * Transition (follow) lift switch (0.116.0, NS-5).
     * False when graph search owns transition affinity,
     * so search never counts followLift + graphBonus for
     * the same transition twice; hour/charging/Bluetooth
     * lifts are unaffected. Default true: every existing
     * caller and default-off config is byte-identical.
     */
    val useFollow: Boolean = true,
)

/**
 * Whether search context keeps its follow lift on one
 * surface (0.116.0, NS-5 review B3). The drawer receives
 * graph affinities, so when graph search is on and has
 * data the graph owns transition affinity there and
 * context follow would double-count it. The categories
 * widget search receives no graph inputs, so it keeps a
 * separate context with follow on; sharing the drawer's
 * graph-owned context would silently drop the widget's
 * transition signal instead of moving it to the graph.
 */
internal fun dikcizSearchUseFollow(
    graphSearchEnabled: Boolean,
    hasGraphData: Boolean,
    surfaceHasGraphInputs: Boolean,
): Boolean = !(surfaceHasGraphInputs &&
    graphSearchEnabled && hasGraphData)

/**
 * The live transition anchor (0.116.0, NS-5): the last
 * launched package, but only while it is fresh (at most
 * [DikcizGraphFollow.MAX_ANCHOR_AGE_MS] old, never from
 * the future) and not hidden/dont-learn. A stale or
 * private last launch yields no anchor at all rather
 * than bridging over it to an older app, matching the
 * graph engine's session-tail rule. [events] is the
 * launch log in append (chronological) order.
 */
internal fun dikcizFreshAnchorPackage(
    events: List<DikcizLaunchEvent>,
    nowMilliseconds: Long,
    blockedPackages: Set<String>,
): String? {
    val last = events.lastOrNull() ?: return null
    if (last.packageName in blockedPackages) return null
    val ageMs = nowMilliseconds - last.timestampMilliseconds
    return last.packageName.takeIf {
        ageMs in 0..DikcizGraphFollow.MAX_ANCHOR_AGE_MS
    }
}

/**
 * The separate additive lifts behind [DikcizContextBoost]'s
 * multiplier (SG0): each term is >= 0, 0 below the evidence
 * gate (fewer than 4 own events), and the multiplier is
 * exactly `min(2.0, 1.0 + hour + charging + bluetooth +
 * follow)` with the terms summed in that order. Surface
 * signals read [hour] and [follow] alone; charging and
 * Bluetooth stay search-only.
 */
internal data class DikcizContextBoostLifts(
    val hour: Double = 0.0,
    val charging: Double = 0.0,
    val bluetooth: Double = 0.0,
    val follow: Double = 0.0,
)

internal object DikcizContextBoost {
    /**
     * Supremum of the hour lift: bucket share approaches 1,
     * so `(1 - 1/6) * 1.5 = 1.25`. Finite evidence stays
     * strictly below it; it is the normalization cap.
     */
    const val MAXIMUM_HOUR_LIFT = 1.25

    /** Hard cap on the follow (transition) lift. */
    const val MAXIMUM_FOLLOW_LIFT = 0.6

    /** Hard cap on the charging lift: `(1 - 0.5) * 0.8`. */
    const val MAXIMUM_CHARGING_LIFT = 0.4

    /** Hard cap on the Bluetooth lift. */
    const val MAXIMUM_BLUETOOTH_LIFT = 0.5

    /** Own events needed before any lift speaks. */
    const val MINIMUM_OWN_EVENTS = 4

    /** 4-hour buckets: night/morning/midday/afternoon/evening/late. */
    fun hourBucket(hourOfDay: Int): Int =
        (hourOfDay.coerceIn(0, 23)) / 4

    /** Per-package aggregates for [multipliers]; one pass. */
    private class Aggregate {
        var ownCount = 0
        var inBucket = 0
        var chargingKnown = 0
        var chargingMatching = 0
        var bluetoothKnown = 0
        var bluetoothMatching = 0
        var followed = 0
    }

    /**
     * Multiplier in [1.0, 2.0] from how often [packageName] was
     * launched in this hour bucket / while charging / right
     * after [DikcizSearchContext.previousPackage], relative to
     * its overall rate. Laplace-smoothed; no history means 1.0
     * (confidence-gated: context only speaks with evidence).
     */
    fun multiplier(
        packageName: String,
        events: List<DikcizLaunchEvent>,
        context: DikcizSearchContext,
        hourOf: (Long) -> Int,
    ): Double = multipliers(
        listOf(packageName), events, context, hourOf,
    ).getValue(packageName)

    /**
     * Batch form of [multiplier]: every requested package
     * from one aggregate pass over [events] (plus a second
     * pass for hour buckets), instead of re-filtering the
     * whole log per package. Results are identical to
     * calling [multiplier] per package — same counts, same
     * lift arithmetic in the same order; the transition
     * denominator is the one global count the single form
     * recomputed per package. [hourOf] is only consulted for
     * events of packages with at least 4 own events (the
     * single form's evidence gate), and at most once per
     * distinct timestamp, so a Calendar-backed [hourOf] is
     * not rebuilt per event. Returns one entry per distinct
     * requested package, in first-request order, including
     * 1.0 for packages without enough evidence.
     */
    fun multipliers(
        packageNames: Collection<String>,
        events: List<DikcizLaunchEvent>,
        context: DikcizSearchContext,
        hourOf: (Long) -> Int,
    ): Map<String, Double> =
        lifts(packageNames, events, context, hourOf).mapValues {
            (_, lift) ->
            // Same summation order the single lift accumulator
            // used before SG0 split the terms: hour, charging,
            // Bluetooth, follow. Bit-identical results.
            min(
                DikcizFrecencyMath.MAXIMUM_CONTEXT_MULTIPLIER,
                1.0 + (lift.hour + lift.charging +
                    lift.bluetooth + lift.follow),
            )
        }

    /**
     * Batch form of the separate lifts behind [multipliers]
     * (SG0): same aggregate pass, same evidence gate, same
     * [hourOf] budget. Returns one entry per distinct
     * requested package, in first-request order, all-zero
     * below the gate. [multipliers] is defined from this, so
     * the split cannot drift from the shipped multiplier.
     */
    fun lifts(
        packageNames: Collection<String>,
        events: List<DikcizLaunchEvent>,
        context: DikcizSearchContext,
        hourOf: (Long) -> Int,
    ): Map<String, DikcizContextBoostLifts> {
        val aggregates = LinkedHashMap<String, Aggregate>()
        for (packageName in packageNames) {
            aggregates.putIfAbsent(packageName, Aggregate())
        }
        val previous = if (context.useFollow) {
            context.previousPackage
        } else {
            null
        }
        var transitions = 0
        for (event in events) {
            if (previous != null &&
                event.previousPackage == previous
            ) {
                transitions += 1
            }
            val aggregate = aggregates[event.packageName] ?: continue
            aggregate.ownCount += 1
            if (context.useCharging && event.charging != null) {
                aggregate.chargingKnown += 1
                if (event.charging == context.charging) {
                    aggregate.chargingMatching += 1
                }
            }
            if (context.useBluetooth &&
                context.bluetoothBucket != null &&
                event.bluetoothBucket != null
            ) {
                aggregate.bluetoothKnown += 1
                if (event.bluetoothBucket == context.bluetoothBucket) {
                    aggregate.bluetoothMatching += 1
                }
            }
            if (previous != null &&
                event.previousPackage == previous
            ) {
                aggregate.followed += 1
            }
        }
        // Hour buckets second, only for evidence-gated
        // packages, memoised per distinct timestamp.
        val bucket = hourBucket(context.hourOfDay)
        val bucketByTimestamp = HashMap<Long, Int>()
        for (event in events) {
            val aggregate = aggregates[event.packageName] ?: continue
            if (aggregate.ownCount < 4) continue
            val eventBucket = bucketByTimestamp.getOrPut(
                event.timestampMilliseconds,
            ) {
                hourBucket(hourOf(event.timestampMilliseconds))
            }
            if (eventBucket == bucket) aggregate.inBucket += 1
        }
        val result = LinkedHashMap<String, DikcizContextBoostLifts>(
            aggregates.size,
        )
        for ((packageName, aggregate) in aggregates) {
            result[packageName] = liftsFor(
                packageName, aggregate, transitions, context,
            )
        }
        return result
    }

    private fun liftsFor(
        packageName: String,
        aggregate: Aggregate,
        transitions: Int,
        context: DikcizSearchContext,
    ): DikcizContextBoostLifts {
        if (aggregate.ownCount < MINIMUM_OWN_EVENTS) {
            return DikcizContextBoostLifts()
        }
        // Expected share if uniform over 6 buckets.
        val bucketShare = (aggregate.inBucket + 1.0) /
            (aggregate.ownCount + 6.0)
        val hour = max(0.0, bucketShare - 1.0 / 6.0) * 1.5
        var charging = 0.0
        if (context.useCharging && aggregate.chargingKnown >= 4) {
            val share = (aggregate.chargingMatching + 1.0) /
                (aggregate.chargingKnown + 2.0)
            charging = max(0.0, share - 0.5) * 0.8
        }
        var bluetooth = 0.0
        if (context.useBluetooth && context.bluetoothBucket != null &&
            aggregate.bluetoothKnown >= 3 &&
            aggregate.bluetoothMatching > 0
        ) {
            bluetooth = min(
                MAXIMUM_BLUETOOTH_LIFT,
                aggregate.bluetoothMatching.toDouble() /
                    aggregate.bluetoothKnown * 0.6,
            )
        }
        var follow = 0.0
        val previous = context.previousPackage
        if (context.useFollow && previous != null &&
            previous != packageName &&
            transitions >= 3 && aggregate.followed > 0
        ) {
            follow = min(
                MAXIMUM_FOLLOW_LIFT,
                aggregate.followed.toDouble() / transitions,
            )
        }
        return DikcizContextBoostLifts(
            hour = hour,
            charging = charging,
            bluetooth = bluetooth,
            follow = follow,
        )
    }
}

/**
 * Shadow evaluation + walk-forward replay (item 1). Replays the
 * event log in time order; at each event the model ranks all
 * packages seen so far using ONLY earlier events (no leakage),
 * then scores where the actually-chosen package landed.
 * Metrics: Hit@4/8/16, MRR, mean regret rank, search-fallback
 * rate (chosen via search while outside the predicted top-8:
 * the surface failed and typing rescued it), and top-8 churn
 * between successive predictions. Aggregates only; per-event
 * detail never leaves the device.
 */
internal object DikcizShadowEval {
    data class Metrics(
        val events: Int,
        val evaluated: Int,
        val hitAt4: Double,
        val hitAt8: Double,
        val hitAt16: Double,
        val meanReciprocalRank: Double,
        val meanRegretRank: Double,
        val searchFallbackRate: Double,
        val meanTop8Churn: Double,
        val bySource: Map<String, Int>,
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("events", events)
            .put("evaluated", evaluated)
            .put("hitAt4", hitAt4)
            .put("hitAt8", hitAt8)
            .put("hitAt16", hitAt16)
            .put("meanReciprocalRank", meanReciprocalRank)
            .put("meanRegretRank", meanRegretRank)
            .put("searchFallbackRate", searchFallbackRate)
            .put("meanTop8Churn", meanTop8Churn)
            .put("bySource", JSONObject(bySource))
    }

    /**
     * One metric's per-trial paired comparison
     * (0.116.0, NS-5): for each evaluated trial i both
     * arms score the identical prior history, and the
     * statistic is over the exact differences
     * d_i = candidate(i) - baseline(i), never over
     * per-arm totals. [stdDev] is the sample standard
     * deviation of d_i; the 95% interval is
     * meanDelta +/- t(0.975, n-1) * stdDev / sqrt(n).
     * [insufficientSamples] (n < 30) means the interval
     * is reported for honesty but must not gate a
     * default flip; the flip gate additionally needs
     * n >= [FLIP_GATE_MINIMUM_TRIALS] real owner trials,
     * ci95Low > 0 and top-8 churn within budget. Only an
     * arm labelled flip-gate eligible in the output may
     * gate a flip (see [PairedComparison.toJson]).
     * For top-8 churn a positive delta is worse (more
     * churn), unlike the hit/MRR metrics.
     */
    data class PairedMetric(
        val n: Int,
        val baselineMean: Double,
        val candidateMean: Double,
        val meanDelta: Double,
        val stdDev: Double,
        val ci95Low: Double,
        val ci95High: Double,
        val insufficientSamples: Boolean,
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("n", n)
            .put("baselineMean", baselineMean)
            .put("candidateMean", candidateMean)
            .put("meanDelta", meanDelta)
            .put("stdDev", stdDev)
            .put("ci95Low", ci95Low)
            .put("ci95High", ci95High)
            .put("insufficientSamples", insufficientSamples)
    }

    /**
     * One launch-source group of a paired comparison (C6):
     * the same metrics over only the trials in that group.
     * The less-influenced and influenced groups partition
     * the trials, so evaluated and every metric n add up to
     * the totals. Top-8 churn at a trial is attributed to
     * the group of that trial and measured against the
     * previous measured launch overall, which keeps the
     * churn counts partitioning too.
     */
    data class PairedGroup(
        val evaluated: Int,
        val hitAt4: PairedMetric,
        val hitAt8: PairedMetric,
        val mrr: PairedMetric,
        val top8Churn: PairedMetric,
        val sources: List<String>,
    ) {
        val insufficientSamples: Boolean
            get() = evaluated < MINIMUM_PAIRED_SAMPLES

        fun toJson(): JSONObject = JSONObject()
            .put("evaluated", evaluated)
            .put("insufficientSamples", insufficientSamples)
            .put("sources", JSONArray(sources))
            .put("hitAt4", hitAt4.toJson())
            .put("hitAt8", hitAt8.toJson())
            .put("mrr", mrr.toJson())
            .put(
                "top8Churn",
                top8Churn.toJson().put("lowerIsBetter", true),
            )
    }

    /** Paired candidate-vs-baseline result, all metrics. */
    data class PairedComparison(
        val evaluated: Int,
        val hitAt4: PairedMetric,
        val hitAt8: PairedMetric,
        val mrr: PairedMetric,
        val top8Churn: PairedMetric,
        val lessInfluenced: PairedGroup,
        val influenced: PairedGroup,
    ) {
        val insufficientSamples: Boolean
            get() = evaluated < MINIMUM_PAIRED_SAMPLES

        /**
         * [flipGateEligible] is false for an arm whose
         * inputs leak future information into historical
         * trials (the category-semantic arm: today's
         * category labels replayed over past launches).
         * Such an arm is exploratory only and is labelled
         * excluded from the flip gate in the output
         * itself, not just in prose, so no consumer can
         * gate a default flip on it by reading the
         * numbers alone (NS-5 review B2).
         */
        fun toJson(
            flipGateEligible: Boolean = true,
            flipGateExclusion: String? = null,
        ): JSONObject = JSONObject()
            .put("evaluated", evaluated)
            .put("insufficientSamples", insufficientSamples)
            .put("flipGateEligible", flipGateEligible)
            .put(
                "flipGate",
                JSONObject()
                    .put(
                        "minimumTrials",
                        FLIP_GATE_MINIMUM_TRIALS,
                    )
                    .put("requiresCi95LowAboveZero", true)
                    .put("requiresChurnWithinBudget", true),
            )
            .apply {
                if (!flipGateEligible) {
                    put(
                        "flipGateExclusion",
                        flipGateExclusion
                            ?: "excluded from the flip gate",
                    )
                }
            }
            .put("hitAt4", hitAt4.toJson())
            .put("hitAt8", hitAt8.toJson())
            .put("mrr", mrr.toJson())
            .put(
                "top8Churn",
                top8Churn.toJson().put("lowerIsBetter", true),
            )
            .put("lessInfluenced", lessInfluenced.toJson())
            .put("influenced", influenced.toJson())
    }

    /** Below this many paired trials, no flip may gate. */
    const val MINIMUM_PAIRED_SAMPLES = 30

    /** Real owner trials a flip-gate arm must reach. */
    const val FLIP_GATE_MINIMUM_TRIALS = 200

    /**
     * Why the category-semantic arm may not gate a flip:
     * its links come from the owner's current category
     * labels, applied retrospectively to historical
     * trials, so label information from after a trial
     * leaks into that trial's ranking.
     */
    const val SEMANTIC_FLIP_GATE_EXCLUSION =
        "current category labels applied to historical " +
            "trials leak label information; exploratory " +
            "only, excluded from the flip gate"

    /**
     * Exact per-trial paired replay: the same stride
     * sample and minimum history as [replay], so the
     * paired trials are the shadow trials, and both
     * rankers see the identical [prior] list object at
     * each trial (no leakage, no arm gets a different
     * history). Top-8 churn is paired per trial from
     * the second evaluated trial on (the first has no
     * predecessor), so its n is evaluated - 1.
     * Aggregates only; zero new stores or config keys.
     *
     * [events] is the raw log (NS-5 review B1): a
     * [blockedPackages] launch stays in the sequence as
     * a tail-clear marker only. It is never a trial
     * target, never counts toward the stride sample or
     * [minimumHistory], and rankers must never return
     * it; but it remains in [prior] so the anchor, the
     * graph session tail and the co-open background
     * clear at it instead of bridging over a hidden or
     * dont-learn launch to the app before it. Filtering
     * blocked launches out before replay (the old
     * shape) fabricated direct transitions across them.
     */
    fun comparePaired(
        events: List<DikcizLaunchEvent>,
        baselineRankAt: (List<DikcizLaunchEvent>, Long) ->
            List<String> = ::defaultRank,
        candidateRankAt: (List<DikcizLaunchEvent>, Long) ->
            List<String>,
        minimumHistory: Int = 20,
        blockedPackages: Set<String> = emptySet(),
    ): PairedComparison {
        val sorted = events.sortedBy { it.timestampMilliseconds }
        val learnable = sorted.count {
            it.packageName !in blockedPackages
        }
        val stride = maxOf(1, learnable / 300)
        // C6: every trial also lands in exactly one
        // launch-source group, so group counts sum to totals.
        class TrialPairs {
            val hit4 = mutableListOf<Pair<Double, Double>>()
            val hit8 = mutableListOf<Pair<Double, Double>>()
            val mrr = mutableListOf<Pair<Double, Double>>()
            val churn = mutableListOf<Pair<Double, Double>>()
            var evaluated = 0
        }
        val total = TrialPairs()
        val lessInfluencedPairs = TrialPairs()
        val influencedPairs = TrialPairs()
        var previousBaselineTop8: List<String>? = null
        var previousCandidateTop8: List<String>? = null
        var evaluated = 0
        val prior = mutableListOf<DikcizLaunchEvent>()
        var priorLearnable = 0
        var index = 0
        for (event in sorted) {
            val blocked = event.packageName in blockedPackages
            if (!blocked) index += 1
            if (!blocked && priorLearnable >= minimumHistory &&
                index % stride == 0
            ) {
                val now = event.timestampMilliseconds
                val baseline = baselineRankAt(prior, now)
                val candidate = candidateRankAt(prior, now)
                evaluated += 1
                val group = if (event.source.lessInfluenced) {
                    lessInfluencedPairs
                } else {
                    influencedPairs
                }
                for (pairs in listOf(total, group)) {
                    pairs.evaluated += 1
                    pairs.hit4 +=
                        hit(baseline, event.packageName, 4) to
                        hit(candidate, event.packageName, 4)
                    pairs.hit8 +=
                        hit(baseline, event.packageName, 8) to
                        hit(candidate, event.packageName, 8)
                    pairs.mrr +=
                        reciprocalRank(baseline, event.packageName) to
                        reciprocalRank(candidate, event.packageName)
                }
                val prevBase = previousBaselineTop8
                val prevCand = previousCandidateTop8
                if (prevBase != null && prevCand != null) {
                    val churnPair =
                        churnOf(prevBase, baseline) to
                        churnOf(prevCand, candidate)
                    total.churn += churnPair
                    group.churn += churnPair
                }
                previousBaselineTop8 = baseline.take(8)
                previousCandidateTop8 = candidate.take(8)
            }
            prior += event
            if (!blocked) priorLearnable += 1
        }
        fun groupOf(
            pairs: TrialPairs,
            sources: Set<DikcizLaunchSource>,
        ): PairedGroup = PairedGroup(
            evaluated = pairs.evaluated,
            hitAt4 = pairedMetric(pairs.hit4),
            hitAt8 = pairedMetric(pairs.hit8),
            mrr = pairedMetric(pairs.mrr),
            top8Churn = pairedMetric(pairs.churn),
            sources = sources.map { it.persistedValue }.sorted(),
        )
        return PairedComparison(
            evaluated = evaluated,
            hitAt4 = pairedMetric(total.hit4),
            hitAt8 = pairedMetric(total.hit8),
            mrr = pairedMetric(total.mrr),
            top8Churn = pairedMetric(total.churn),
            lessInfluenced = groupOf(
                lessInfluencedPairs,
                DikcizLaunchSource.LESS_INFLUENCED,
            ),
            influenced = groupOf(
                influencedPairs,
                DikcizLaunchSource.INFLUENCED,
            ),
        )
    }

    private fun hit(
        ranked: List<String>,
        packageName: String,
        k: Int,
    ): Double =
        if (ranked.indexOf(packageName) in 0 until k) 1.0 else 0.0

    private fun reciprocalRank(
        ranked: List<String>,
        packageName: String,
    ): Double {
        val rank = ranked.indexOf(packageName)
        return if (rank >= 0) 1.0 / (rank + 1) else 0.0
    }

    private fun churnOf(
        previousTop8: List<String>,
        ranked: List<String>,
    ): Double =
        ranked.take(8).count { it !in previousTop8 }.toDouble()

    private fun pairedMetric(
        pairs: List<Pair<Double, Double>>,
    ): PairedMetric {
        val n = pairs.size
        if (n == 0) {
            return PairedMetric(
                n = 0,
                baselineMean = 0.0,
                candidateMean = 0.0,
                meanDelta = 0.0,
                stdDev = 0.0,
                ci95Low = 0.0,
                ci95High = 0.0,
                insufficientSamples = true,
            )
        }
        val baselineMean = pairs.sumOf { it.first } / n
        val candidateMean = pairs.sumOf { it.second } / n
        val differences = pairs.map { it.second - it.first }
        val meanDelta = differences.sum() / n
        val stdDev = if (n < 2) {
            0.0
        } else {
            sqrt(
                differences.sumOf { delta ->
                    val deviation = delta - meanDelta
                    deviation * deviation
                } / (n - 1),
            )
        }
        val halfWidth = if (n < 2) {
            0.0
        } else {
            tCritical95(n - 1) * stdDev / sqrt(n.toDouble())
        }
        return PairedMetric(
            n = n,
            baselineMean = baselineMean,
            candidateMean = candidateMean,
            meanDelta = meanDelta,
            stdDev = stdDev,
            ci95Low = meanDelta - halfWidth,
            ci95High = meanDelta + halfWidth,
            insufficientSamples = n < MINIMUM_PAIRED_SAMPLES,
        )
    }

    /**
     * Two-sided 95% Student t critical value. Exact
     * table for df 1..4, Cornish-Fisher expansion
     * around z = 1.959964 beyond that (error < 0.01
     * for df >= 5, approaching 1.96 as df grows).
     */
    fun tCritical95(degreesOfFreedom: Int): Double {
        require(degreesOfFreedom >= 1)
        when (degreesOfFreedom) {
            1 -> return 12.706
            2 -> return 4.303
            3 -> return 3.182
            4 -> return 2.776
        }
        val z = 1.959963984540054
        val df = degreesOfFreedom.toDouble()
        val z2 = z * z
        val g1 = (z2 * z + z) / 4.0
        val g2 = (5.0 * z2 * z2 * z + 16.0 * z2 * z + 3.0 * z) /
            96.0
        val g3 = (3.0 * z2 * z2 * z2 * z +
            19.0 * z2 * z2 * z + 17.0 * z2 * z - 15.0 * z) /
            384.0
        return z + g1 / df + g2 / (df * df) +
            g3 / (df * df * df)
    }

    /** Shadow graph bonus weight on the base score. */
    const val GRAPH_SHADOW_WEIGHT = 1.0

    /** Cold-start replay bound; see [coldStart]. */
    const val MAX_COLD_START_EVENTS = 600

    private const val SHADOW_CO_OPEN_WINDOW_MS = 30 * 60_000L
    private const val SHADOW_MAX_CO_OPEN = 5

    /**
     * Graph candidate ranker for paired shadow replay
     * (0.116.0, NS-5): shipped base score plus
     * [GRAPH_SHADOW_WEIGHT] * graph affinity from a
     * [DikcizAppGraphEngine] trained walk-forward on
     * the prior events only, with the live graph's
     * launch weights, 15-minute anchor freshness and
     * 30-minute co-open background. The event log is
     * package-level, so nodes use a synthetic
     * `pkg/.Shadow` component key; profile copies are
     * one node, exactly as the baseline treats them.
     * Blocked packages in the raw prior are tail-clear
     * markers only (NS-5 review B1): never ranked, and
     * recording one ends the graph session while the
     * anchor and co-open background clear at it, exactly
     * as the live graph treats a hidden/dont-learn
     * launch. Shadow-only: constructing this never
     * touches the live graph, its store, or any default.
     *
     * Incremental: [comparePaired] calls with a growing
     * prior, so only the delta is recorded per trial.
     * The recorded prefix is fingerprinted and verified
     * on every call; a prior that is not an extension
     * of it (different sequence) resets and rebuilds.
     * Not thread-safe; one replay at a time.
     */
    internal class GraphRanker(
        private val semanticProvider: DikcizSemanticLinkProvider =
            DikcizSemanticLinkProvider.NONE,
        private val blockedPackages: Set<String> = emptySet(),
        private val configuration: DikcizFrecencyConfiguration =
            DikcizFrecencyConfiguration(),
    ) {
        private var engine = newEngine()
        private var recordedCount = 0
        private var recordedFingerprint = FINGERPRINT_SEED

        private fun newEngine() = DikcizAppGraphEngine(
            blockedKeys = blockedPackages,
            semanticProvider = semanticProvider,
        )

        fun rank(
            prior: List<DikcizLaunchEvent>,
            nowMilliseconds: Long,
        ): List<String> {
            sync(prior)
            val base = defaultScores(
                prior, nowMilliseconds, configuration,
                blockedPackages = blockedPackages,
            )
            val affinities = affinities(
                prior, nowMilliseconds, base.keys)
            return base.entries.map { (packageName, score) ->
                packageName to score + GRAPH_SHADOW_WEIGHT *
                    (affinities[packageName] ?: 0.0)
            }.sortedWith(
                compareByDescending<Pair<String, Double>> { it.second }
                    .thenBy { it.first },
            ).map { it.first }
        }

        /**
         * Graph affinity per candidate package for this
         * prior (D29-16 cold harness). Blocked candidates
         * read 0 and are never lifted.
         */
        fun affinities(
            prior: List<DikcizLaunchEvent>,
            nowMilliseconds: Long,
            candidates: Collection<String>,
        ): Map<String, Double> {
            sync(prior)
            val anchor = dikcizFreshAnchorPackage(
                prior, nowMilliseconds, blockedPackages,
            )
            val background = coOpenPackages(
                prior, nowMilliseconds, anchor,
            )
            return candidates.associateWith { packageName ->
                if (packageName in blockedPackages) {
                    0.0
                } else {
                    engine.graphAffinity(
                        candidate = shadowKey(packageName),
                        anchor = anchor?.let { shadowKey(it) },
                        background =
                            background.map { shadowKey(it) },
                        nowMs = nowMilliseconds,
                    )
                }
            }
        }

        private fun sync(prior: List<DikcizLaunchEvent>) {
            val canExtend = recordedCount <= prior.size &&
                fingerprint(prior, recordedCount) ==
                recordedFingerprint
            if (!canExtend) {
                engine = newEngine()
                recordedCount = 0
                recordedFingerprint = FINGERPRINT_SEED
            }
            while (recordedCount < prior.size) {
                val event = prior[recordedCount]
                val weight = DikcizGraphLaunchPolicy.weight(
                    event.source, LaunchOrigin.OWNER,
                )
                if (event.packageName in blockedPackages ||
                    weight == null
                ) {
                    // Tail-clear marker: a blocked launch
                    // (or a start the policy refuses to
                    // learn) ends the session, so no edge
                    // bridges over it to the next launch.
                    engine.endSession()
                } else {
                    engine.recordLaunch(
                        shadowKey(event.packageName),
                        event.timestampMilliseconds,
                        weight,
                    )
                }
                recordedFingerprint = mix(
                    recordedFingerprint, event,
                )
                recordedCount += 1
            }
        }

        private fun fingerprint(
            prior: List<DikcizLaunchEvent>,
            count: Int,
        ): Long {
            var hash = FINGERPRINT_SEED
            for (index in 0 until count) {
                hash = mix(hash, prior[index])
            }
            return hash
        }

        private fun mix(
            hash: Long,
            event: DikcizLaunchEvent,
        ): Long {
            var result = hash
            result = (result xor
                event.packageName.hashCode().toLong()) *
                FINGERPRINT_PRIME
            result = (result xor event.timestampMilliseconds) *
                FINGERPRINT_PRIME
            result = (result xor event.source.ordinal.toLong()) *
                FINGERPRINT_PRIME
            return result
        }

        private fun coOpenPackages(
            prior: List<DikcizLaunchEvent>,
            nowMilliseconds: Long,
            anchor: String?,
        ): List<String> {
            val seen = mutableSetOf<String>()
            val result = mutableListOf<String>()
            for (event in prior.asReversed()) {
                val ageMs = nowMilliseconds -
                    event.timestampMilliseconds
                if (ageMs !in 0..SHADOW_CO_OPEN_WINDOW_MS) continue
                val packageName = event.packageName
                if (packageName in blockedPackages) {
                    // Tail-clear marker: background launched
                    // before a blocked app does not bridge
                    // over it into this trial's context.
                    break
                }
                if (packageName == anchor) {
                    continue
                }
                if (seen.add(packageName)) {
                    result += packageName
                    if (result.size >= SHADOW_MAX_CO_OPEN) break
                }
            }
            return result
        }

        private fun shadowKey(packageName: String): String =
            "$packageName/.Shadow"

        private companion object {
            const val FINGERPRINT_SEED = -3750763034362895579L
            const val FINGERPRINT_PRIME = 1099511628211L
        }
    }

    /** One visible catalogue app for the cold harness. */
    data class ColdApp(val packageName: String, val label: String)

    /** Totals for one slice/arm/candidate-kind cell. */
    data class ColdTotals(
        val n: Int = 0,
        val covered: Int = 0,
        val hitAt1: Int = 0,
        val hitAt3: Int = 0,
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("n", n)
            .put("covered", covered)
            .put("coverage", if (n == 0) 0.0 else covered.toDouble() / n)
            .put("hitAt1", if (n == 0) 0.0 else hitAt1.toDouble() / n)
            .put("hitAt3", if (n == 0) 0.0 else hitAt3.toDouble() / n)
            .put("hitAt1Count", hitAt1)
            .put("hitAt3Count", hitAt3)
    }

    /**
     * Cold-start shadow harness (D29-16): replay from
     * event 0, slices by earlier learnable events
     * (0, 1-4, 5-19, 20+), three arms (noGraph,
     * learnedOnly, learnedPlusPrior) and production
     * candidate lists only: the real local matcher for
     * the first one/two letters of the started app's
     * label, and a 16-app surface list. An app the
     * matcher would not return cannot be a hit.
     * Blocked (hidden/don't-learn) apps are never
     * candidates, targets or counted; their launches
     * stay tail-clear markers. Totals only, no app
     * names. Synthetic fixture numbers prove the tool
     * works, not that the prior helps.
     *
     * Bounded to the first [MAX_COLD_START_EVENTS] log
     * events: frecencyExplain runs this on every call,
     * and the uncapped replay at the 4,000-event log cap
     * measured ~15 s on the build host (whole-stack
     * review). The 0/1-4/5-19 slices stay exact; only
     * the 20+ control slice is truncated, and the JSON
     * basis says so.
     */
    fun coldStart(
        events: List<DikcizLaunchEvent>,
        catalogue: List<ColdApp>,
        priorProvider: DikcizSemanticLinkProvider,
        blockedPackages: Set<String> = emptySet(),
        configuration: DikcizFrecencyConfiguration =
            DikcizFrecencyConfiguration(),
    ): Map<String, Map<String, Map<String, ColdTotals>>> {
        val visible = catalogue
            .filter { it.packageName !in blockedPackages }
            .distinctBy { it.packageName }
        val labelOf = visible.associate {
            it.packageName to it.label
        }
        val learned = GraphRanker(
            blockedPackages = blockedPackages,
            configuration = configuration,
        )
        val withPrior = GraphRanker(
            semanticProvider = priorProvider,
            blockedPackages = blockedPackages,
            configuration = configuration,
        )
        val slices = listOf("0", "1-4", "5-19", "20+")
        val arms = listOf("noGraph", "learnedOnly", "learnedPlusPrior")
        val kinds = listOf("search1", "search2", "surface")
        val totals = slices.associateWith {
            arms.associateWith {
                kinds.associateWith { ColdTotals() }.toMutableMap()
            }
        }
        val searchCache = mutableMapOf<String, List<ColdApp>>()
        fun searchCandidates(prefix: String): List<ColdApp> =
            searchCache.getOrPut(prefix) {
                val prepared =
                    DikcizFuzzySearch.PreparedQuery(prefix)
                visible.filter {
                    prepared.appScore(it.label, it.packageName) != null
                }
            }
        val sorted = events
            .sortedBy { it.timestampMilliseconds }
            .take(MAX_COLD_START_EVENTS)
        val prior = mutableListOf<DikcizLaunchEvent>()
        var priorLearnable = 0
        for (event in sorted) {
            val blocked = event.packageName in blockedPackages
            if (!blocked) {
                val slice = when {
                    priorLearnable == 0 -> "0"
                    priorLearnable < 5 -> "1-4"
                    priorLearnable < 20 -> "5-19"
                    else -> "20+"
                }
                val now = event.timestampMilliseconds
                val base = defaultScores(
                    prior, now, configuration,
                    blockedPackages = blockedPackages,
                )
                val candidatePackages = visible.map { it.packageName }
                val learnedAffinity = learned.affinities(
                    prior, now, candidatePackages)
                val priorAffinity = withPrior.affinities(
                    prior, now, candidatePackages)
                fun armScore(arm: String, packageName: String): Double {
                    val affinity = when (arm) {
                        "learnedOnly" ->
                            learnedAffinity[packageName] ?: 0.0
                        "learnedPlusPrior" ->
                            priorAffinity[packageName] ?: 0.0
                        else -> 0.0
                    }
                    return (base[packageName] ?: 0.0) +
                        GRAPH_SHADOW_WEIGHT * affinity
                }
                val label = labelOf[event.packageName] ?: ""
                val letters = label.filter { it.isLetterOrDigit() }
                val candidateLists = mapOf(
                    "search1" to if (letters.isEmpty()) {
                        emptyList()
                    } else {
                        searchCandidates(letters.take(1).lowercase())
                    },
                    "search2" to if (letters.length < 2) {
                        emptyList()
                    } else {
                        searchCandidates(letters.take(2).lowercase())
                    },
                    "surface" to visible,
                )
                for (arm in arms) {
                    for (kind in kinds) {
                        val ranked = candidateLists.getValue(kind)
                            .map { it.packageName }
                            .sortedWith(
                                compareByDescending<String> {
                                    armScore(arm, it)
                                }.thenBy { it },
                            )
                            .let {
                                if (kind == "surface") it.take(16)
                                else it
                            }
                        val rank = ranked.indexOf(event.packageName)
                        val cell = totals.getValue(slice)
                            .getValue(arm).getValue(kind)
                        totals.getValue(slice).getValue(arm)[kind] =
                            ColdTotals(
                                n = cell.n + 1,
                                covered = cell.covered +
                                    if (rank >= 0) 1 else 0,
                                hitAt1 = cell.hitAt1 +
                                    if (rank == 0) 1 else 0,
                                hitAt3 = cell.hitAt3 +
                                    if (rank in 0 until 3) 1 else 0,
                            )
                    }
                }
            }
            prior += event
            if (!blocked) priorLearnable += 1
        }
        return totals
    }

    fun coldStartJson(
        result: Map<String, Map<String, Map<String, ColdTotals>>>,
    ): JSONObject {
        val slicesJson = JSONObject()
        for ((slice, arms) in result) {
            val armsJson = JSONObject()
            for ((arm, kinds) in arms) {
                val kindsJson = JSONObject()
                for ((kind, cell) in kinds) {
                    kindsJson.put(kind, cell.toJson())
                }
                armsJson.put(arm, kindsJson)
            }
            slicesJson.put(slice, armsJson)
        }
        return JSONObject()
            .put(
                "basis",
                "hand-written prior, shadow only, " +
                    "first $MAX_COLD_START_EVENTS log events",
            )
            .put("slices", slicesJson)
    }

    /**
     * [rankAt] receives the prior events and the event time and
     * returns predicted package order (best first). The default
     * ranker is the shipped model over event-derived signals, so
     * the harness measures production, and a candidate model can
     * be shadow-compared by passing a different ranker.
     *
     * Walk-forward replay over the raw log. As in
     * [comparePaired], [blockedPackages] launches are
     * tail-clear markers only: kept in the prior the
     * ranker sees so context clears at them, but never
     * trial targets and never counted in [Metrics.events]
     * or [Metrics.bySource], so hidden/dont-learn usage
     * volume does not leak into the aggregates.
     */
    fun replay(
        events: List<DikcizLaunchEvent>,
        minimumHistory: Int = 20,
        rankAt: (List<DikcizLaunchEvent>, Long) -> List<String> =
            ::defaultRank,
        blockedPackages: Set<String> = emptySet(),
    ): Metrics {
        val sorted = events.sortedBy { it.timestampMilliseconds }
        val learnableEvents = sorted.filter {
            it.packageName !in blockedPackages
        }
        val bySource = learnableEvents
            .groupingBy { it.source.persistedValue }
            .eachCount()
        var evaluated = 0
        var hit4 = 0
        var hit8 = 0
        var hit16 = 0
        var reciprocalRankSum = 0.0
        var regretSum = 0.0
        var searchFallbacks = 0
        var searchEvents = 0
        var churnSum = 0.0
        var churnSamples = 0
        var previousTop8: List<String> = emptyList()
        val prior = mutableListOf<DikcizLaunchEvent>()
        // Bound replay cost on a full 4000-event log: evaluate
        // a stride sample (metrics are rates; sampling is
        // uniform over time, prior history is never sampled).
        // The stride and history count learnable launches
        // only, so the trial set is the one the filtered
        // log produced; markers only clear context.
        val stride = maxOf(1, learnableEvents.size / 300)
        var index = 0
        var priorLearnable = 0
        for (event in sorted) {
            val blocked = event.packageName in blockedPackages
            if (!blocked) index += 1
            if (!blocked && priorLearnable >= minimumHistory &&
                index % stride == 0
            ) {
                val predicted = rankAt(prior, event.timestampMilliseconds)
                val rank = predicted.indexOf(event.packageName)
                evaluated += 1
                if (rank in 0 until 4) hit4 += 1
                if (rank in 0 until 8) hit8 += 1
                if (rank in 0 until 16) hit16 += 1
                if (rank >= 0) {
                    reciprocalRankSum += 1.0 / (rank + 1)
                    regretSum += rank
                } else {
                    // Unseen package: regret is the full list.
                    regretSum += predicted.size
                }
                if (event.source == DikcizLaunchSource.Search) {
                    searchEvents += 1
                    if (rank !in 0 until 8) searchFallbacks += 1
                }
                val top8 = predicted.take(8)
                if (previousTop8.isNotEmpty()) {
                    churnSum += top8.count { it !in previousTop8 }
                    churnSamples += 1
                }
                previousTop8 = top8
            }
            prior += event
            if (!blocked) priorLearnable += 1
        }
        fun rate(numerator: Int): Double =
            if (evaluated == 0) 0.0 else numerator.toDouble() / evaluated
        return Metrics(
            events = learnableEvents.size,
            evaluated = evaluated,
            hitAt4 = rate(hit4),
            hitAt8 = rate(hit8),
            hitAt16 = rate(hit16),
            meanReciprocalRank = rate(0) +
                if (evaluated == 0) 0.0 else reciprocalRankSum / evaluated,
            meanRegretRank =
                if (evaluated == 0) 0.0 else regretSum / evaluated,
            searchFallbackRate =
                if (searchEvents == 0) 0.0
                else searchFallbacks.toDouble() / searchEvents,
            meanTop8Churn =
                if (churnSamples == 0) 0.0 else churnSum / churnSamples,
            bySource = bySource,
        )
    }

    /**
     * Shipped-model ranker over event-derived signals
     * only. [blockedPackages] markers in the raw prior
     * are never ranked.
     */
    fun defaultRank(
        prior: List<DikcizLaunchEvent>,
        nowMilliseconds: Long,
        configuration: DikcizFrecencyConfiguration =
            DikcizFrecencyConfiguration(),
        blockedPackages: Set<String> = emptySet(),
    ): List<String> = defaultScores(
        prior, nowMilliseconds, configuration,
        blockedPackages = blockedPackages,
    ).entries.sortedWith(
        compareByDescending<Map.Entry<String, Double>> { it.value }
            .thenBy { it.key },
    ).map { it.key }

    /**
     * Shipped-model base scores by package: the exact
     * arithmetic [defaultRank] sorts, exposed so shadow
     * candidates add their bonus to the same base the
     * baseline ranks by (paired arms differ only in the
     * candidate term).
     */
    fun defaultScores(
        prior: List<DikcizLaunchEvent>,
        nowMilliseconds: Long,
        configuration: DikcizFrecencyConfiguration =
            DikcizFrecencyConfiguration(),
        blockedPackages: Set<String> = emptySet(),
    ): Map<String, Double> {
        val byPackage = prior
            .filter { it.packageName !in blockedPackages }
            .groupBy { it.packageName }
        return byPackage.entries.associate { (packageName, packageEvents) ->
            val effective = DikcizFrecencyMath.effectiveCountsByDay(
                packageEvents,
            )
            val longScore = ln(
                1.0 + DikcizFrecencyMath.decayedSaturated(
                    effective, nowMilliseconds, configuration.halfLifeDays,
                ),
            )
            val lastUsed = packageEvents.maxOf { it.timestampMilliseconds }
            val recency = DikcizFrecencyScoring.decay(
                max(
                    0.0,
                    (nowMilliseconds - lastUsed).toDouble() /
                        DikcizFrecencyScoring.DAY_MILLISECONDS,
                ),
                configuration.halfLifeDays,
            )
            val burst = DikcizFrecencyMath.burstScore(
                effective, nowMilliseconds, configuration.burstCap(),
            )
            val weights = configuration.weights
            packageName to (
                weights.frequency * longScore +
                    weights.recency * recency +
                    weights.burst * burst
                )
        }
    }
}

/**
 * Private launch-event log store. Bounded ring: at most
 * [MAXIMUM_EVENTS] events and [RETENTION_DAYS] days, whichever
 * prunes first. Dont-learn packages are never recorded (the
 * caller checks config; the store also refuses invalid
 * packages). Writes are best-effort: a failed log write must
 * never break a launch.
 */
internal object DikcizLaunchEventLog {
    private const val FILE_NAME = "frecency-events.json"
    private const val MAXIMUM_FILE_BYTES = 2 * 1024 * 1024
    const val MAXIMUM_EVENTS = 4000
    const val RETENTION_DAYS = 90L
    private val lock = Any()

    fun record(
        context: Context,
        packageName: String,
        source: DikcizLaunchSource,
        queryLength: Int = 0,
        rankShown: Int = -1,
        dontLearn: Set<String> = emptySet(),
        nowMilliseconds: Long = System.currentTimeMillis(),
        charging: Boolean? = null,
        bluetoothBucket: String? = null,
    ) {
        if (packageName in dontLearn) return
        if (!DikcizFrecencyCodec.isValidPackage(packageName)) return
        DikcizLearnedEpoch.withLock { synchronized(lock) {
            runCatching {
                val events = readLocked(context).toMutableList()
                val previous = events.lastOrNull()?.packageName
                events += DikcizLaunchEvent(
                    packageName = packageName,
                    timestampMilliseconds = nowMilliseconds,
                    source = source,
                    queryLength = queryLength.coerceIn(0, 64),
                    rankShown = rankShown,
                    previousPackage =
                        previous?.takeIf { it != packageName },
                    charging = charging,
                    bluetoothBucket = bluetoothBucket,
                )
                writeLocked(context, prune(events, nowMilliseconds))
            }
        } }
    }

    fun read(context: Context): List<DikcizLaunchEvent> =
        synchronized(lock) {
            runCatching { readLocked(context) }.getOrElse { emptyList() }
        }

    fun clear(context: Context) {
        synchronized(lock) {
            runCatching { File(context.filesDir, FILE_NAME).delete() }
        }
    }

    internal fun prune(
        events: List<DikcizLaunchEvent>,
        nowMilliseconds: Long,
    ): List<DikcizLaunchEvent> {
        val earliest = nowMilliseconds -
            RETENTION_DAYS * DikcizFrecencyScoring.DAY_MILLISECONDS
        return events
            .filter { it.timestampMilliseconds >= earliest }
            .sortedBy { it.timestampMilliseconds }
            .takeLast(MAXIMUM_EVENTS)
    }

    internal fun encode(events: List<DikcizLaunchEvent>): String {
        val array = JSONArray()
        for (event in events) {
            array.put(JSONObject()
                .put("p", event.packageName)
                .put("t", event.timestampMilliseconds)
                .put("s", event.source.persistedValue)
                .put("q", event.queryLength)
                .put("r", event.rankShown)
                .apply {
                    event.previousPackage?.let { put("v", it) }
                    event.charging?.let { put("c", it) }
                    event.bluetoothBucket?.let { put("b", it) }
                })
        }
        return JSONObject().put("version", 1).put("events", array).toString()
    }

    internal fun decode(text: String): List<DikcizLaunchEvent> {
        val document = runCatching { JSONObject(text) }.getOrNull()
            ?: return emptyList()
        val array = document.optJSONArray("events") ?: return emptyList()
        val events = mutableListOf<DikcizLaunchEvent>()
        for (index in 0 until array.length()) {
            val row = array.optJSONObject(index) ?: continue
            val packageName = row.optString("p")
            if (!DikcizFrecencyCodec.isValidPackage(packageName)) continue
            val source = DikcizLaunchSource.fromPersistedValue(
                row.optString("s"),
            ) ?: continue
            events += DikcizLaunchEvent(
                packageName = packageName,
                timestampMilliseconds = row.optLong("t"),
                source = source,
                queryLength = row.optInt("q", 0).coerceIn(0, 64),
                rankShown = row.optInt("r", -1),
                previousPackage = row.optString("v")
                    .takeIf { it.isNotEmpty() },
                charging = if (row.has("c")) row.optBoolean("c") else null,
                bluetoothBucket = row.optString("b")
                    .takeIf { it.isNotEmpty() },
            )
        }
        return events
    }

    private fun readLocked(context: Context): List<DikcizLaunchEvent> {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.isFile || file.length() > MAXIMUM_FILE_BYTES) {
            return emptyList()
        }
        return decode(file.readText())
    }

    private fun writeLocked(context: Context, events: List<DikcizLaunchEvent>) {
        val file = File(context.filesDir, FILE_NAME)
        val temporary = File(context.filesDir, "$FILE_NAME.tmp")
        temporary.writeText(encode(events))
        if (!temporary.renameTo(file)) {
            file.writeText(encode(events))
            temporary.delete()
        }
    }
}

/**
 * Persisted dock stability state: previous visible order plus
 * today's spent churn. Private derived data, same rules as the
 * event log.
 */
internal object DikcizDockStabilityState {
    private const val FILE_NAME = "frecency-dock-stability.json"
    private val lock = Any()

    data class State(
        val order: List<String> = emptyList(),
        val epochDay: Long = -1,
        val churnSpent: Int = 0,
        /** Incumbent dock variable-slot package (0.55.0). */
        val variablePackage: String? = null,
    )

    fun read(context: Context): State = synchronized(lock) {
        runCatching {
            val file = File(context.filesDir, FILE_NAME)
            if (!file.isFile) return@runCatching State()
            val document = JSONObject(file.readText())
            val array = document.optJSONArray("order") ?: JSONArray()
            State(
                order = List(array.length()) { array.optString(it) }
                    .filter { DikcizFrecencyCodec.isValidPackage(it) },
                epochDay = document.optLong("epochDay", -1),
                churnSpent = document.optInt("churnSpent", 0),
                variablePackage = document
                    .optString("variablePackage")
                    .takeIf {
                        DikcizFrecencyCodec.isValidPackage(it)
                    },
            )
        }.getOrElse { State() }
    }

    /**
     * Write unless [capturedEpoch] predates a learned
     * reset (P3a re-review B1): this write is queued on
     * the dock executor at adoption, and a reset landing
     * before it runs must not see the pre-reset order
     * recreated after its delete. The check and write
     * run under the epoch lock, serialized against the
     * reset's bump + delete.
     */
    fun write(context: Context, state: State, capturedEpoch: Long) {
        writeTo(context.filesDir, state, capturedEpoch)
    }

    internal fun writeTo(
        filesDir: File,
        state: State,
        capturedEpoch: Long,
    ): Boolean = DikcizLearnedEpoch.withLock {
        if (!DikcizLearnedEpoch.isCurrent(capturedEpoch)) {
            return@withLock false
        }
        synchronized(lock) {
            runCatching {
                val file = File(filesDir, FILE_NAME)
                val temporary = File(filesDir, "$FILE_NAME.tmp")
                val text = JSONObject()
                    .put("order", JSONArray(state.order))
                    .put("epochDay", state.epochDay)
                    .put("churnSpent", state.churnSpent)
                    .apply {
                        state.variablePackage?.let {
                            put("variablePackage", it)
                        }
                    }
                    .toString()
                temporary.writeText(text)
                if (!temporary.renameTo(file)) {
                    file.writeText(text)
                    temporary.delete()
                }
            }
        }
        true
    }
}
