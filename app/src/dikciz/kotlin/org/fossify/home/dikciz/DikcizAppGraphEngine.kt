package org.fossify.home.dikciz

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * App-graph engine, phase 1 (AG1; FRECENT §4, NEXT-UNITS
 * §4.6), wired into search and surfaces by AG-W
 * (DikcizGraphWiring owns it; off by default). Pure
 * Kotlin, no Android imports, zero permissions.
 *
 * Model: directed transition weights between serialized
 * [AppTargetKey]s (bare `pkg/cls` personal, `pkg/cls#u<serial>`
 * work profile, so profiles never bleed into each other).
 * Each ordered pair carries a 1-hop `next` weight and a
 * 2-hop `after2` weight; `before` is read as the reverse
 * transpose of `next`, never stored twice. Live multi-open
 * context enters only through the `background` argument of
 * [graphAffinity] (`coOpen`), so the engine itself needs no
 * usage-stats access and degrades to history-only when the
 * caller has no background list.
 *
 * Bounds (all enforced on write, compaction and load):
 * at most [MAX_NODES] distinct keys, at most
 * [MAX_OUT_EDGES_PER_SOURCE] ordered pairs per source
 * (next+after2 share the pair budget, so at most
 * 128 * 12 = 1536 pairs), each weight capped at
 * [MAX_EDGE_WEIGHT], serialized form strictly under
 * [MAX_SERIALIZED_BYTES]. The node cap covers targets as
 * well as sources: that is what makes the serialized bound
 * hold for arbitrary key lengths, with a serialize-time
 * eviction backstop for pathological keys.
 *
 * Privacy, fail-closed: hidden / dontLearn keys (the blocked
 * set, matched with [AppTargetKey.isHiddenBy] semantics, so
 * a bare package blocks every profile) are never recorded,
 * never returned with affinity, and are pruned with all
 * incident edges the moment they become blocked. Malformed
 * and non-canonical keys are rejected everywhere. Nothing
 * here leaves Kotlin: no JS-widget, MCP or backup surface
 * reads this state in AG1, and persistence (file location,
 * backup inclusion) is an AG-W wiring decision.
 *
 * Determinism: same call sequence, same state and same
 * serialized bytes. Eviction ties break on weight, then age,
 * then key text; serialization is sorted.
 *
 * Not thread-safe: the wiring layer owns confinement (the
 * frecency engine's lock / main-thread launch path).
 */
internal class DikcizAppGraphEngine(
    blockedKeys: Set<String> = emptySet(),
    private val semanticProvider: DikcizSemanticLinkProvider =
        DikcizSemanticLinkProvider.NONE,
) {
    /** One ordered pair: 1-hop and 2-hop decayed weights. */
    private class Edge(
        var nextWeight: Double,
        var after2Weight: Double,
        var lastUpdatedMs: Long,
    )

    private data class TailEntry(val key: String, val atMs: Long)

    /** source key -> target key -> pair weights. */
    private val outEdges =
        mutableMapOf<String, MutableMap<String, Edge>>()

    /** Every admitted key (source or target) -> last seen ms. */
    private val nodeLastSeenMs = mutableMapOf<String, Long>()

    private var blocked: Set<String> = blockedKeys.toSet()
    private var prev1: TailEntry? = null
    private var prev2: TailEntry? = null

    val nodeCount: Int get() = nodeLastSeenMs.size
    val sourceCount: Int get() = outEdges.size
    val edgeCount: Int get() = outEdges.values.sumOf { it.size }

    // -----------------------------------------------------
    // Recording
    // -----------------------------------------------------

    /**
     * Record one launch of [key] at [nowMs].
     *
     * [sourceWeight] is supplied per launch by the wiring
     * layer (amendment §7: predicted-surface launches 0.5,
     * genuine switches 1.0); the engine hard-codes no surface
     * mapping. Weights outside `(0, 1]` are clamped to 1.0
     * from above and ignored when non-positive or non-finite,
     * so a buggy caller can never amplify feedback.
     *
     * Session rule: a `next` edge `prev1 -> key` is counted
     * only when `0 < nowMs - prev1.atMs <= 15 min`; an
     * `after2` edge `prev2 -> key` at 0.35x additionally
     * requires prev2 distinct from both and inside the same
     * window. A blocked, malformed or non-canonical launch
     * records nothing and clears the session tail, so
     * transitions never bridge over a hidden/dontLearn app;
     * that check runs before weight/time validation, so a
     * blocked launch with an invalid weight or time still
     * clears the tail. A launch older than the tail (clock
     * skew) is ignored entirely.
     */
    fun recordLaunch(
        key: String,
        nowMs: Long,
        sourceWeight: Double = 1.0,
    ) {
        if (!isLearnable(key)) {
            prev1 = null
            prev2 = null
            return
        }
        if (!sourceWeight.isFinite() || sourceWeight <= 0.0) return
        if (nowMs < 0L) return
        val weight = min(1.0, sourceWeight)
        val tail1 = prev1
        if (tail1 != null && nowMs < tail1.atMs) return
        if (tail1 != null && tail1.key == key) {
            // Self-launch: no self-loop, just refresh the tail.
            prev1 = TailEntry(key, nowMs)
            touchNode(key, nowMs, protected = setOf(key))
            return
        }
        if (tail1 != null && isLearnable(tail1.key) &&
            nowMs - tail1.atMs in 1..SESSION_GAP_MS
        ) {
            addEdge(
                tail1.key, key, nextDelta = weight, nowMs = nowMs,
            )
            val tail2 = prev2
            if (tail2 != null && tail2.key != key &&
                tail2.key != tail1.key && isLearnable(tail2.key) &&
                nowMs - tail2.atMs in 1..SESSION_GAP_MS
            ) {
                addEdge(
                    tail2.key,
                    key,
                    after2Delta = AFTER2_FACTOR * weight,
                    nowMs = nowMs,
                )
            }
        } else {
            touchNode(key, nowMs, protected = setOf(key))
        }
        prev2 = tail1
        prev1 = TailEntry(key, nowMs)
    }

    /**
     * End the session without recording (AG-W1): an
     * automation start came in between, so the next owner
     * start must not link across it. Edges are untouched.
     */
    fun endSession() {
        prev1 = null
        prev2 = null
    }

    /** Every admitted node key (snapshot construction). */
    fun nodeKeys(): Set<String> = nodeLastSeenMs.keys.toSet()

    private fun addEdge(
        source: String,
        target: String,
        nextDelta: Double = 0.0,
        after2Delta: Double = 0.0,
        nowMs: Long,
    ) {
        val protected = setOf(source, target)
        if (!touchNode(source, nowMs, protected)) return
        if (!touchNode(target, nowMs, protected)) return
        val targets = outEdges.getOrPut(source) { mutableMapOf() }
        val edge = targets.getOrPut(target) {
            Edge(0.0, 0.0, nowMs)
        }
        decayEdge(edge, nowMs)
        edge.nextWeight = min(
            MAX_EDGE_WEIGHT, edge.nextWeight + nextDelta,
        )
        edge.after2Weight = min(
            MAX_EDGE_WEIGHT, edge.after2Weight + after2Delta,
        )
        edge.lastUpdatedMs = max(edge.lastUpdatedMs, nowMs)
        enforceOutEdgeCap(source, nowMs, protectedTarget = target)
    }

    /**
     * Admit [key] under the node cap, evicting the weakest
     * unprotected node when full. Returns false when no node
     * can be evicted (every node protected), in which case
     * the caller must not record against [key].
     */
    private fun touchNode(
        key: String,
        nowMs: Long,
        protected: Set<String>,
    ): Boolean {
        val existing = nodeLastSeenMs[key]
        if (existing != null) {
            nodeLastSeenMs[key] = max(existing, nowMs)
            return true
        }
        if (nodeLastSeenMs.size >= MAX_NODES) {
            val victim = weakestNode(nowMs, protected) ?: return false
            removeNode(victim)
        }
        nodeLastSeenMs[key] = nowMs
        return true
    }

    private fun weakestNode(
        nowMs: Long,
        protected: Set<String>,
    ): String? = nodeLastSeenMs.keys
        .filter { it !in protected }
        .minWithOrNull(
            compareBy<String> { incidentWeight(it, nowMs) }
                .thenBy { nodeLastSeenMs[it] ?: 0L }
                .thenByDescending { it },
        )

    private fun incidentWeight(key: String, nowMs: Long): Double {
        var total = 0.0
        outEdges[key]?.values?.forEach { edge ->
            total += decayed(edge.nextWeight, edge, nowMs) +
                decayed(edge.after2Weight, edge, nowMs)
        }
        outEdges.values.forEach { targets ->
            targets[key]?.let { edge ->
                total += decayed(edge.nextWeight, edge, nowMs) +
                    decayed(edge.after2Weight, edge, nowMs)
            }
        }
        return total
    }

    private fun removeNode(key: String) {
        nodeLastSeenMs.remove(key)
        outEdges.remove(key)
        outEdges.values.forEach { it.remove(key) }
        outEdges.entries.removeAll { it.value.isEmpty() }
        if (prev1?.key == key) prev1 = null
        if (prev2?.key == key) prev2 = null
    }

    private fun enforceOutEdgeCap(
        source: String,
        nowMs: Long,
        protectedTarget: String? = null,
    ) {
        val targets = outEdges[source] ?: return
        while (targets.size > MAX_OUT_EDGES_PER_SOURCE) {
            // The just-recorded pair is protected for the
            // same incumbency reason as the query store:
            // evicting it at first weight resets it forever.
            val victim = targets.entries
                .filter { it.key != protectedTarget }
                .minWithOrNull(
                compareBy<Map.Entry<String, Edge>> { entry ->
                    decayed(entry.value.nextWeight, entry.value, nowMs) +
                        decayed(
                            entry.value.after2Weight,
                            entry.value,
                            nowMs,
                        )
                }.thenBy { it.value.lastUpdatedMs }
                    .thenByDescending { it.key },
            ) ?: break
            targets.remove(victim.key)
        }
        if (targets.isEmpty()) outEdges.remove(source)
    }

    // -----------------------------------------------------
    // Affinity
    // -----------------------------------------------------

    private data class Parts(
        val next: Double,
        val after2: Double,
        val before: Double,
        val coOpen: Double,
    ) {
        val total: Double
            get() = min(
                1.0,
                WEIGHT_NEXT * next + WEIGHT_AFTER2 * after2 +
                    WEIGHT_BEFORE * before + WEIGHT_CO_OPEN * coOpen,
            )
    }

    /**
     * Graph affinity of [candidate] given the live [anchor]
     * (foreground app) and [background] (recently open apps,
     * most recent first; only the first [MAX_BACKGROUND]
     * distinct entries count), in `[0.0, 1.0]`:
     * `min(1, 0.55*P_next + 0.15*P_after2 + 0.15*P_before +
     * 0.15*s_coOpen)` with Laplace-damped probabilities
     * `w / max(MIN_SUPPORT, sum + 1)`. A 1-off transition
     * therefore contributes at most `0.55 / 2.5 = 0.22`, and
     * cold start (no history, empty background) is exactly
     * `0.0`. Blocked, malformed, non-canonical or self
     * candidates, a blocked/malformed/non-canonical anchor,
     * candidate == anchor and negative time all return
     * `0.0` before any semantic blend, and the provider is
     * not consulted at all in those cases.
     *
     * With a non-[DikcizSemanticLinkProvider.NONE] provider
     * the result blends `0.85 * phase1 + 0.15 * semantic`;
     * with NONE (v1.0) it is the phase-1 value unchanged.
     * The context handed to the provider (anchor first, then
     * background) is filtered to learnable keys, so blocked
     * or malformed context never reaches a semantic pack.
     */
    fun graphAffinity(
        candidate: String,
        anchor: String?,
        background: List<String> = emptyList(),
        nowMs: Long,
    ): Double {
        if (nowMs < 0L || !isLearnable(candidate)) return 0.0
        if (anchor != null &&
            (candidate == anchor || !isLearnable(anchor))
        ) {
            return 0.0
        }
        val phase1 = parts(candidate, anchor, background, nowMs).total
        if (semanticProvider === DikcizSemanticLinkProvider.NONE) {
            return phase1
        }
        if (semanticProvider is DikcizPriorBlendProvider &&
            anchor == null
        ) {
            // D29-16 blend is anchor-based: a co-open
            // background app never becomes the prior anchor.
            return phase1
        }
        val context = (listOfNotNull(anchor) + background)
            .filter { isLearnable(it) }
        val semantic = try {
            semanticProvider.semanticAffinity(context, candidate)
        }
        // detekt: fail-closed, a broken semantic pack must
        // never lift (or crash) ranking; failure reads as 0.
        catch (ignored: RuntimeException) {
            0.0
        }
        val safeSemantic = if (semantic.isFinite()) {
            semantic.coerceIn(0.0, 1.0)
        } else {
            0.0
        }
        val provider = semanticProvider
        if (provider is DikcizPriorBlendProvider) {
            // D29-16 prior blend: never below learned.
            val blended = try {
                provider.blendedAffinity(
                    context, candidate, phase1,
                    anchor?.let { outgoingEvidence(it, nowMs) }
                        ?: 0.0,
                )
                // detekt: fail-closed, a broken prior must
                // never lift (or crash) ranking
            } catch (ignored: RuntimeException) {
                phase1
            }
            return if (blended.isFinite()) {
                blended.coerceIn(phase1, 1.0)
            } else {
                phase1
            }
        }
        return (SEMANTIC_PHASE1_SHARE * phase1 +
            SEMANTIC_SHARE * safeSemantic).coerceIn(0.0, 1.0)
    }

    /**
     * Share of [graphAffinity] attributable to the live
     * co-open term, in `[0.0, 1.0]` (0 when affinity is 0).
     * Feeds the WITH_APP why-label: co-open is the larger
     * part exactly when this exceeds 0.5. Phase-1 only; a
     * semantic blend does not change the share.
     */
    fun coOpenShare(
        candidate: String,
        anchor: String?,
        background: List<String> = emptyList(),
        nowMs: Long,
    ): Double {
        val parts = parts(candidate, anchor, background, nowMs)
        val total = parts.total
        if (total <= 0.0) return 0.0
        return (WEIGHT_CO_OPEN * parts.coOpen / total)
            .coerceIn(0.0, 1.0)
    }

    private fun parts(
        candidate: String,
        anchor: String?,
        background: List<String>,
        nowMs: Long,
    ): Parts {
        val zero = Parts(0.0, 0.0, 0.0, 0.0)
        if (nowMs < 0L || !isLearnable(candidate)) return zero
        if (anchor != null && !isLearnable(anchor)) return zero
        if (candidate == anchor) return zero
        val coOpen = if (background
                .asSequence()
                .filter { it != anchor && isLearnable(it) }
                .distinct()
                .take(MAX_BACKGROUND)
                .contains(candidate)
        ) {
            1.0
        } else {
            0.0
        }
        if (anchor == null) return Parts(0.0, 0.0, 0.0, coOpen)
        return Parts(
            next = probability(anchor, candidate, nowMs) { it.nextWeight },
            after2 = probability(anchor, candidate, nowMs) {
                it.after2Weight
            },
            before = probability(candidate, anchor, nowMs) {
                it.nextWeight
            },
            coOpen = coOpen,
        )
    }

    private fun probability(
        source: String,
        target: String,
        nowMs: Long,
        weightOf: (Edge) -> Double,
    ): Double {
        val targets = outEdges[source] ?: return 0.0
        val edge = targets[target] ?: return 0.0
        val weight = decayed(weightOf(edge), edge, nowMs)
        if (weight <= 0.0) return 0.0
        val sum = targets.values.sumOf {
            decayed(weightOf(it), it, nowMs)
        }
        return (weight / max(MIN_SUPPORT, sum + 1.0))
            .coerceIn(0.0, 1.0)
    }

    /** Decayed 1-hop weight `source -> target` (explain/tests). */
    fun decayedNextWeight(
        source: String,
        target: String,
        nowMs: Long,
    ): Double {
        if (!isLearnable(source) || !isLearnable(target)) return 0.0
        val edge = outEdges[source]?.get(target) ?: return 0.0
        return decayed(edge.nextWeight, edge, nowMs)
    }

    /**
     * Decayed weight of the direct link anchor ->
     * candidate (AG-W2 evidence). No damping, reading
     * only. Two starts at full weight decay below 2.0
     * at once, so an evidence gate of 2.0 always rests
     * on at least three starts.
     */
    fun nextEvidence(
        candidate: String,
        anchor: String,
        nowMs: Long,
    ): Double = decayedNextWeight(anchor, candidate, nowMs)

    /**
     * Decayed outgoing 1-hop evidence of [source]
     * (D29-16 prior share input). Reading only.
     */
    fun outgoingEvidence(source: String, nowMs: Long): Double {
        if (!isLearnable(source)) return 0.0
        val targets = outEdges[source] ?: return 0.0
        return targets.values.sumOf {
            decayed(it.nextWeight, it, nowMs)
        }
    }

    /** Decayed 2-hop weight `source -> target` (explain/tests). */
    fun decayedAfter2Weight(
        source: String,
        target: String,
        nowMs: Long,
    ): Double {
        if (!isLearnable(source) || !isLearnable(target)) return 0.0
        val edge = outEdges[source]?.get(target) ?: return 0.0
        return decayed(edge.after2Weight, edge, nowMs)
    }

    /**
     * Strongest linked keys of [key] (DW-7), read only:
     * decayed 1-hop and 2-hop weight in either direction,
     * heaviest first, ties by key. Blocked, malformed and
     * non-canonical keys have no neighbours and are never
     * returned as one.
     */
    fun topLearnNeighbors(
        key: String,
        limit: Int,
        nowMs: Long,
    ): List<Pair<String, Double>> {
        if (limit <= 0 || nowMs < 0L || !isLearnable(key)) {
            return emptyList()
        }
        val weights = mutableMapOf<String, Double>()
        fun add(neighbor: String, edge: Edge) {
            if (neighbor == key || !isLearnable(neighbor)) return
            val weight = decayed(
                edge.nextWeight + edge.after2Weight, edge, nowMs,
            )
            if (weight > 0.0) weights.merge(neighbor, weight, Double::plus)
        }
        outEdges[key]?.forEach { (target, edge) -> add(target, edge) }
        outEdges.forEach { (source, targets) ->
            targets[key]?.let { add(source, it) }
        }
        return weights.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, Double>> { it.value }
                    .thenBy { it.key },
            )
            .take(limit)
            .map { it.key to it.value }
    }

    // -----------------------------------------------------
    // Privacy / lifecycle
    // -----------------------------------------------------

    /**
     * Replace the blocked (hidden + dontLearn) set. Newly
     * blocked keys are pruned with all incident edges
     * immediately; unblocking never resurrects pruned edges.
     */
    fun updateBlockedKeys(keys: Set<String>) {
        blocked = keys.toSet()
        val doomed = nodeLastSeenMs.keys.filter { !isLearnable(it) }
        doomed.forEach { removeNode(it) }
        if (prev1 != null && !isLearnable(prev1!!.key)) prev1 = null
        if (prev2 != null && !isLearnable(prev2!!.key)) prev2 = null
    }

    /**
     * Prune [keys] (uninstalled / archived) with all incident
     * edges, without blocking future re-learning if the app
     * is reinstalled. Entries use the same matching as the
     * blocked set: a bare package prunes every profile.
     */
    fun prune(keys: Set<String>) {
        if (keys.isEmpty()) return
        val doomed = nodeLastSeenMs.keys.filter { key ->
            val parsed = AppTargetKey.parse(key)
            parsed == null || parsed.isHiddenBy(keys)
        }
        doomed.forEach { removeNode(it) }
    }

    fun clear() {
        outEdges.clear()
        nodeLastSeenMs.clear()
        prev1 = null
        prev2 = null
    }

    /**
     * Decay every edge to [nowMs], drop pairs whose weights
     * both fall under [PRUNE_WEIGHT], drop orphan nodes and
     * re-enforce caps. Idempotent at a fixed [nowMs].
     */
    fun compact(nowMs: Long) {
        if (nowMs < 0L) return
        // A tail older than the session gap can never form
        // another edge; expire it so its nodes can prune.
        if (prev1 != null && nowMs - prev1!!.atMs > SESSION_GAP_MS) {
            prev1 = null
            prev2 = null
        } else if (prev2 != null &&
            nowMs - prev2!!.atMs > SESSION_GAP_MS
        ) {
            prev2 = null
        }
        val sources = outEdges.keys.toList()
        for (source in sources) {
            val targets = outEdges[source] ?: continue
            val iterator = targets.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                decayEdge(entry.value, nowMs)
                if (entry.value.nextWeight < PRUNE_WEIGHT &&
                    entry.value.after2Weight < PRUNE_WEIGHT
                ) {
                    iterator.remove()
                }
            }
            if (targets.isEmpty()) {
                outEdges.remove(source)
            } else {
                enforceOutEdgeCap(source, nowMs)
            }
        }
        val referenced = mutableSetOf<String>()
        outEdges.forEach { (source, targets) ->
            referenced += source
            referenced += targets.keys
        }
        // The session tail keeps its nodes referenced so a
        // compact between launches cannot lose the anchor.
        prev1?.let { referenced += it.key }
        prev2?.let { referenced += it.key }
        nodeLastSeenMs.keys.retainAll(referenced)
    }

    private fun isLearnable(key: String): Boolean {
        val parsed = AppTargetKey.parse(key) ?: return false
        // Canonical form only: parse() trims and accepts
        // leading-zero serials (" pkg/cls ", "pkg/cls#u010"),
        // and storing those verbatim would split one app
        // into two nodes and miss the canonical affinity.
        if (key != parsed.serializedKey()) return false
        return !parsed.isHiddenBy(blocked)
    }

    // -----------------------------------------------------
    // Decay
    // -----------------------------------------------------

    private fun decayFactor(lastUpdatedMs: Long, nowMs: Long): Double {
        val elapsed = nowMs - lastUpdatedMs
        if (elapsed <= 0L) return 1.0
        return 0.5.pow(elapsed.toDouble() / HALF_LIFE_MS.toDouble())
    }

    private fun decayed(
        weight: Double,
        edge: Edge,
        nowMs: Long,
    ): Double = weight * decayFactor(edge.lastUpdatedMs, nowMs)

    private fun decayEdge(edge: Edge, nowMs: Long) {
        val factor = decayFactor(edge.lastUpdatedMs, nowMs)
        if (factor < 1.0) {
            edge.nextWeight *= factor
            edge.after2Weight *= factor
            edge.lastUpdatedMs = nowMs
        }
    }

    // -----------------------------------------------------
    // Serialization (compact JSON, dictionary-encoded keys)
    // -----------------------------------------------------

    /**
     * Serialize after compacting at [nowMs]. Format v1:
     * `{"v":1,"t":<epochHour>,"k":[keys...],
     * "e":[[src,tgt,nextMilli,after2Milli,ageHours],...]}`
     * with keys sorted and edges sorted by (src, tgt).
     * Weights quantize to milli-units and timestamps to
     * hours (immaterial against a 14-day half-life). The
     * result is strictly under [MAX_SERIALIZED_BYTES] UTF-8
     * bytes: if pathological key lengths would break the
     * bound, weakest edges are evicted until it fits.
     * Negative time is a caller bug: it returns the empty
     * format (loadable, within the bound) without mutating
     * state, rather than emitting a negative `t` the parser
     * would reject or orphan keys past the bound.
     */
    fun serialize(nowMs: Long): String {
        if (nowMs < 0L) return EMPTY_SERIALIZED
        compact(nowMs)
        var text = render(nowMs)
        while (text.toByteArray(Charsets.UTF_8).size >=
            MAX_SERIALIZED_BYTES && edgeCount > 0
        ) {
            evictWeakestEdge(nowMs)
            compact(nowMs)
            text = render(nowMs)
        }
        return text
    }

    private fun evictWeakestEdge(nowMs: Long) {
        var victimSource: String? = null
        var victimTarget: String? = null
        var victimScore = Double.POSITIVE_INFINITY
        var victimAge = Long.MIN_VALUE
        for ((source, targets) in outEdges) {
            for ((target, edge) in targets) {
                val score = decayed(edge.nextWeight, edge, nowMs) +
                    decayed(edge.after2Weight, edge, nowMs)
                val weaker = score < victimScore ||
                    (score == victimScore &&
                        (edge.lastUpdatedMs < victimAge ||
                            (edge.lastUpdatedMs == victimAge &&
                                (victimTarget == null ||
                                    target > victimTarget!!))))
                if (weaker) {
                    victimSource = source
                    victimTarget = target
                    victimScore = score
                    victimAge = edge.lastUpdatedMs
                }
            }
        }
        val source = victimSource ?: return
        val target = victimTarget ?: return
        outEdges[source]?.remove(target)
        if (outEdges[source]?.isEmpty() == true) {
            outEdges.remove(source)
        }
    }

    private fun render(nowMs: Long): String {
        val keys = nodeLastSeenMs.keys.sorted()
        val index = keys.withIndex().associate { it.value to it.index }
        val epochHour = nowMs / HOUR_MS
        val builder = StringBuilder()
        builder.append("{\"v\":1,\"t\":").append(epochHour)
        builder.append(",\"k\":[")
        keys.forEachIndexed { i, key ->
            if (i > 0) builder.append(',')
            builder.append('"').append(key).append('"')
        }
        builder.append("],\"e\":[")
        val rows = mutableListOf<String>()
        for ((source, targets) in outEdges) {
            for ((target, edge) in targets) {
                val ageHours = max(
                    0L, epochHour - edge.lastUpdatedMs / HOUR_MS,
                )
                rows += "[${index[source]},${index[target]}," +
                    "${(edge.nextWeight * MILLI).roundToLong()}," +
                    "${(edge.after2Weight * MILLI).roundToLong()}," +
                    "$ageHours]"
            }
        }
        rows.sort()
        builder.append(rows.joinToString(","))
        builder.append("]}")
        return builder.toString()
    }

    companion object {
        /** Session gap: transitions count within 15 minutes. */
        const val SESSION_GAP_MS: Long = 15L * 60L * 1000L

        /** Edge-weight half-life: 14 days. */
        const val HALF_LIFE_MS: Long =
            14L * 24L * 60L * 60L * 1000L

        /** Laplace support floor (NEXT §4.6; FRECENT §4.2). */
        const val MIN_SUPPORT: Double = 2.5

        const val MAX_NODES: Int = 128
        const val MAX_OUT_EDGES_PER_SOURCE: Int = 12
        const val MAX_BACKGROUND: Int = 5
        const val MAX_EDGE_WEIGHT: Double = 64.0
        const val PRUNE_WEIGHT: Double = 0.05
        const val MAX_SERIALIZED_BYTES: Int = 48 * 1024

        const val WEIGHT_NEXT: Double = 0.55
        const val WEIGHT_AFTER2: Double = 0.15
        const val WEIGHT_BEFORE: Double = 0.15
        const val WEIGHT_CO_OPEN: Double = 0.15
        const val AFTER2_FACTOR: Double = 0.35
        const val SEMANTIC_PHASE1_SHARE: Double = 0.85
        const val SEMANTIC_SHARE: Double = 0.15

        private const val HOUR_MS: Long = 60L * 60L * 1000L
        private const val MILLI: Double = 1000.0
        private const val MAX_AGE_HOURS: Long = 24L * 366L
        private const val EMPTY_SERIALIZED =
            "{\"v\":1,\"t\":0,\"k\":[],\"e\":[]}"

        /**
         * How far a file's `t` may sit ahead of the load
         * clock. Beyond this the file is corrupt (or the
         * clock moved backwards): future-dated edges would
         * otherwise never decay. 48 h tolerates clock
         * corrections while bounding any pin to 2 days,
         * immaterial against the 14-day half-life.
         */
        private const val MAX_CLOCK_SKEW_HOURS: Long = 48L

        /**
         * Load a serialized graph as of [nowMs]. Any
         * corruption (bad structure, out-of-bound
         * counts/weights, malformed, non-canonical or
         * duplicate keys/pairs, blocked keys present, a
         * `t` beyond [nowMs] + clock skew, or negative
         * [nowMs]) yields an empty engine: fail-closed,
         * never throws, never partially trusts the file.
         * The `t` bound also keeps `epochHour * HOUR_MS`
         * from overflowing. Session tail is not persisted.
         */
        fun fromSerialized(
            text: String,
            nowMs: Long,
            blockedKeys: Set<String> = emptySet(),
            semanticProvider: DikcizSemanticLinkProvider =
                DikcizSemanticLinkProvider.NONE,
        ): DikcizAppGraphEngine {
            val engine = DikcizAppGraphEngine(
                blockedKeys, semanticProvider,
            )
            if (nowMs < 0L) return engine
            val parsed = GraphJsonParser(text).parse()
                ?: return engine
            val (epochHour, keys, rows) = parsed
            if (epochHour > Long.MAX_VALUE / HOUR_MS ||
                epochHour > nowMs / HOUR_MS + MAX_CLOCK_SKEW_HOURS
            ) {
                return engine
            }
            if (keys.size > MAX_NODES) return engine
            if (keys.toSet().size != keys.size) return engine
            if (rows.size > MAX_NODES * MAX_OUT_EDGES_PER_SOURCE) {
                return engine
            }
            val seenPairs = mutableSetOf<Pair<Int, Int>>()
            val perSource = mutableMapOf<Int, Int>()
            for (row in rows) {
                if (row.src !in keys.indices ||
                    row.tgt !in keys.indices ||
                    row.src == row.tgt || row.nextMilli < 0L ||
                    row.after2Milli < 0L ||
                    row.nextMilli >
                    (MAX_EDGE_WEIGHT * MILLI).toLong() ||
                    row.after2Milli >
                    (MAX_EDGE_WEIGHT * MILLI).toLong() ||
                    (row.nextMilli == 0L && row.after2Milli == 0L) ||
                    row.ageHours < 0L || row.ageHours > MAX_AGE_HOURS
                ) {
                    return DikcizAppGraphEngine(
                        blockedKeys, semanticProvider,
                    )
                }
                if (!seenPairs.add(row.src to row.tgt)) {
                    return DikcizAppGraphEngine(
                        blockedKeys, semanticProvider,
                    )
                }
                val count = (perSource[row.src] ?: 0) + 1
                if (count > MAX_OUT_EDGES_PER_SOURCE) {
                    return DikcizAppGraphEngine(
                        blockedKeys, semanticProvider,
                    )
                }
                perSource[row.src] = count
            }
            for (key in keys) {
                if (!engine.isLearnable(key)) {
                    return DikcizAppGraphEngine(
                        blockedKeys, semanticProvider,
                    )
                }
            }
            val baseMs = epochHour * HOUR_MS
            if (baseMs < 0L) {
                return DikcizAppGraphEngine(
                    blockedKeys, semanticProvider,
                )
            }
            for (key in keys) engine.nodeLastSeenMs[key] = baseMs
            for (row in rows) {
                val edge = Edge(
                    row.nextMilli / MILLI,
                    row.after2Milli / MILLI,
                    max(0L, baseMs - row.ageHours * HOUR_MS),
                )
                engine.outEdges
                    .getOrPut(keys[row.src]) { mutableMapOf() }[
                    keys[row.tgt],
                ] = edge
                engine.nodeLastSeenMs[keys[row.src]] = max(
                    engine.nodeLastSeenMs[keys[row.src]] ?: 0L,
                    edge.lastUpdatedMs,
                )
                engine.nodeLastSeenMs[keys[row.tgt]] = max(
                    engine.nodeLastSeenMs[keys[row.tgt]] ?: 0L,
                    edge.lastUpdatedMs,
                )
            }
            return engine
        }
    }

    /** Strict parser for the v1 format; null on any deviation. */
    private class GraphJsonParser(private val text: String) {
        private var pos = 0

        data class Row(
            val src: Int,
            val tgt: Int,
            val nextMilli: Long,
            val after2Milli: Long,
            val ageHours: Long,
        )

        fun parse(): Triple<Long, List<String>, List<Row>>? {
            if (text.length > MAX_SERIALIZED_BYTES) return null
            if (!expect("{\"v\":1,\"t\":")) return null
            val epochHour = parseLong() ?: return null
            if (epochHour < 0L) return null
            if (!expect(",\"k\":[")) return null
            val keys = mutableListOf<String>()
            if (!consume(']')) {
                while (true) {
                    keys += parseKey() ?: return null
                    if (keys.size > MAX_NODES) return null
                    if (consume(']')) break
                    if (!consume(',')) return null
                }
            }
            if (!expect(",\"e\":[")) return null
            val rows = mutableListOf<Row>()
            if (!consume(']')) {
                while (true) {
                    rows += parseRow() ?: return null
                    if (rows.size >
                        MAX_NODES * MAX_OUT_EDGES_PER_SOURCE
                    ) {
                        return null
                    }
                    if (consume(']')) break
                    if (!consume(',')) return null
                }
            }
            if (!expect("}")) return null
            if (pos != text.length) return null
            return Triple(epochHour, keys, rows)
        }

        private fun parseRow(): Row? {
            if (!consume('[')) return null
            val src = parseLong() ?: return null
            if (!consume(',')) return null
            val tgt = parseLong() ?: return null
            if (!consume(',')) return null
            val nextMilli = parseLong() ?: return null
            if (!consume(',')) return null
            val after2Milli = parseLong() ?: return null
            if (!consume(',')) return null
            val age = parseLong() ?: return null
            if (!consume(']')) return null
            if (src < 0L || src > Int.MAX_VALUE ||
                tgt < 0L || tgt > Int.MAX_VALUE
            ) {
                return null
            }
            return Row(
                src.toInt(), tgt.toInt(), nextMilli, after2Milli, age,
            )
        }

        private fun parseKey(): String? {
            if (!consume('"')) return null
            val start = pos
            while (pos < text.length && text[pos] != '"') {
                val c = text[pos]
                // Serialized keys never need escaping; any
                // escape/control char is corruption.
                if (c == '\\' || c < ' ') return null
                pos++
            }
            if (pos >= text.length) return null
            val key = text.substring(start, pos)
            pos++
            return key
        }

        private fun parseLong(): Long? {
            val start = pos
            if (pos < text.length && text[pos] == '-') pos++
            var digits = 0
            while (pos < text.length && text[pos].isDigit()) {
                pos++
                digits++
            }
            if (digits == 0 || digits > 18) return null
            return text.substring(start, pos).toLongOrNull()
        }

        private fun expect(literal: String): Boolean {
            if (!text.startsWith(literal, pos)) return false
            pos += literal.length
            return true
        }

        private fun consume(c: Char): Boolean {
            if (pos >= text.length || text[pos] != c) return false
            pos++
            return true
        }
    }
}
