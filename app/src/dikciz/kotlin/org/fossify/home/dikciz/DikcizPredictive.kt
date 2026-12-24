package org.fossify.home.dikciz

import android.content.Context
import java.io.File
import kotlin.math.ln
import kotlin.math.max
import org.json.JSONArray
import org.json.JSONObject

/**
 * Predictive surfaces (0.55.0, backlog tranche A): next-app
 * suggestion strip / zero-query surface, drawer + group
 * ordering, dock pinned anchors with one variable slot, and
 * share pair ranking.
 *
 * Principles carried from the frecency-everywhere brainstorm:
 * prediction is additive, never substitutive (the alphabetical
 * drawer, page grid and stable dock slots stay exactly where
 * they were); nothing auto-launches and share ranking never
 * auto-forwards; every suggestion carries a why-label and is
 * confidence-gated (cold start shows nothing, not noise);
 * hidden / excluded / dont-learn packages never appear and
 * never train; learning stays on-device in private derived
 * stores, only aggregates leave via MCP.
 *
 * Everything ranking-shaped here is pure and deterministic
 * given its inputs, so gates, hysteresis and the mis-tap guard
 * are unit tests, not hopes.
 */

internal enum class DikcizSuggestionKind {
    /** Learned app-pair transition after the previous app. */
    Transition,

    /** Plain frecency fallback when transitions are thin. */
    Frequent,

    /** Anti-ossification slot: rarely opened, labelled as such. */
    Exploration,
}

internal data class DikcizSuggestion(
    val packageName: String,
    val score: Double,
    /** 0..1 evidence strength; the strip gate reads this. */
    val confidence: Double,
    val why: String,
    val kind: DikcizSuggestionKind,
)

internal object DikcizSuggestions {
    const val MAXIMUM_SUGGESTIONS = 4

    /** Widget capacity cap: past 8 the fallback dilutes prediction. */
    const val MAXIMUM_WIDGET_SUGGESTIONS = 8

    /**
     * Shape A grid cap (P4-T1b): 4 x 3, confirmed by the
     * T1a production-code evidence at N = 12.
     */
    const val MAXIMUM_GRID_WIDGET_SUGGESTIONS = 12

    /** Raw transition observations needed before one may speak. */
    const val MINIMUM_TRANSITION_OBSERVATIONS = 3

    /** Smoothed transition probability floor. */
    const val MINIMUM_TRANSITION_PROBABILITY = 0.12

    /** Transition evidence half-life: habits drift in weeks. */
    const val TRANSITION_HALF_LIFE_DAYS = 21.0

    /** Frecency score floor for a fallback suggestion. */
    const val MINIMUM_FREQUENT_SCORE = 0.5

    /** Total log events before frecency fallback may speak. */
    const val MINIMUM_EVENTS_FOR_FALLBACK = 20

    /**
     * Rank next-app suggestions. [scores] is the shipped
     * frecency score by package, [labels] display names for
     * why-labels, [blocked] hidden+excluded+dont-learn+self.
     * [explorationCandidates] are eligible rarely-opened
     * packages (caller filters blocked/pinned/dock); exactly
     * one deterministic-per-day pick may take the last slot.
     *
     * Gate: the strip renders only with at least two confident
     * suggestions, or one transition at confidence >= 0.6.
     * Otherwise this returns empty and the surface hides —
     * confidence-gated, never padded with guesses. The
     * exploration slot never opens the gate by itself.
     */
    fun rank(
        events: List<DikcizLaunchEvent>,
        scores: Map<String, Double>,
        labels: Map<String, String>,
        previousPackage: String?,
        blocked: Set<String>,
        nowMilliseconds: Long,
        limit: Int = MAXIMUM_SUGGESTIONS,
        explorationCandidates: List<String> = emptyList(),
    ): List<DikcizSuggestion> {
        if (limit <= 0) return emptyList()
        val confident = mutableListOf<DikcizSuggestion>()
        val seen = mutableSetOf<String>()
        if (previousPackage != null) {
            seen += previousPackage
        }
        // App-pair transitions: decayed counts out of the
        // previous package, Laplace-smoothed probability.
        if (previousPackage != null &&
            previousPackage !in blocked
        ) {
            var totalWeight = 0.0
            val weightByTarget = mutableMapOf<String, Double>()
            val rawByTarget = mutableMapOf<String, Int>()
            for (event in events) {
                if (event.previousPackage != previousPackage) continue
                if (event.packageName == previousPackage) continue
                if (event.packageName in blocked) continue
                val ageDays = max(
                    0.0,
                    (nowMilliseconds - event.timestampMilliseconds)
                        .toDouble() /
                        DikcizFrecencyScoring.DAY_MILLISECONDS,
                )
                val weight = DikcizFrecencyScoring.decay(
                    ageDays, TRANSITION_HALF_LIFE_DAYS,
                ) * event.source.trainingWeight
                    .coerceAtLeast(0.3)
                totalWeight += weight
                weightByTarget[event.packageName] =
                    (weightByTarget[event.packageName] ?: 0.0) + weight
                rawByTarget[event.packageName] =
                    (rawByTarget[event.packageName] ?: 0) + 1
            }
            val previousLabel = labels[previousPackage]
                ?: previousPackage
            val transitions = weightByTarget.entries
                .mapNotNull { (packageName, weight) ->
                    val raw = rawByTarget[packageName] ?: 0
                    val probability =
                        weight / (totalWeight + 2.0)
                    if (raw < MINIMUM_TRANSITION_OBSERVATIONS ||
                        probability <
                        MINIMUM_TRANSITION_PROBABILITY
                    ) {
                        null
                    } else {
                        val confidence = weight / (weight + 2.0)
                        DikcizSuggestion(
                            packageName = packageName,
                            score = 2.0 * probability * confidence +
                                0.1 * ln(
                                    1.0 + max(
                                        0.0,
                                        scores[packageName] ?: 0.0,
                                    ),
                                ),
                            confidence = confidence,
                            why = "After $previousLabel",
                            kind = DikcizSuggestionKind.Transition,
                        )
                    }
                }
                .sortedWith(
                    compareByDescending<DikcizSuggestion> { it.score }
                        .thenBy { it.packageName },
                )
            for (suggestion in transitions) {
                if (suggestion.packageName in seen) continue
                seen += suggestion.packageName
                confident += suggestion
            }
        }
        // Frecency fallback fills remaining confident slots.
        if (events.size >= MINIMUM_EVENTS_FOR_FALLBACK) {
            val frequent = scores.entries
                .filter { (packageName, score) ->
                    packageName !in blocked &&
                        packageName !in seen &&
                        score >= MINIMUM_FREQUENT_SCORE
                }
                .sortedWith(
                    compareByDescending<Map.Entry<String, Double>> {
                        it.value
                    }.thenBy { it.key },
                )
            for ((packageName, score) in frequent) {
                if (confident.size >= limit) break
                seen += packageName
                confident += DikcizSuggestion(
                    packageName = packageName,
                    score = 0.1 * ln(1.0 + score),
                    confidence = (score / (score + 2.0))
                        .coerceAtMost(0.9),
                    why = "Often used",
                    kind = DikcizSuggestionKind.Frequent,
                )
            }
        }
        val gateOpen = confident.size >= 2 ||
            confident.any {
                it.kind == DikcizSuggestionKind.Transition &&
                    it.confidence >= 0.6
            }
        if (!gateOpen) return emptyList()
        // Exploration takes the last slot only; confident
        // suggestions keep the rest, in rank order.
        val exploration = explorationPick(
            explorationCandidates.filter {
                it !in blocked && it !in seen
            },
            nowMilliseconds,
        )
        val confidentLimit = if (exploration != null) {
            limit - 1
        } else {
            limit
        }
        val result = confident.take(confidentLimit).toMutableList()
        if (exploration != null && result.isNotEmpty()) {
            result += DikcizSuggestion(
                packageName = exploration,
                score = 0.0,
                confidence = 0.0,
                why = "Rarely used",
                kind = DikcizSuggestionKind.Exploration,
            )
        }
        return result
    }

    /**
     * Deterministic daily rotation over sorted candidates:
     * stable within a day (no reshuffle under the finger),
     * different tomorrow. No randomness, no stored state.
     */
    fun explorationPick(
        candidates: List<String>,
        nowMilliseconds: Long,
    ): String? {
        if (candidates.isEmpty()) return null
        val sorted = candidates.distinct().sorted()
        val epochDay = nowMilliseconds /
            DikcizFrecencyScoring.DAY_MILLISECONDS
        val index = ((epochDay % sorted.size) + sorted.size) %
            sorted.size
        return sorted[index.toInt()]
    }
}

/**
 * Drawer zero-query + group ordering. The alphabetical drawer
 * list itself never reorders (spatial stability, and its order
 * must not leak a usage ranking to snapshot holders); the
 * predictive row above it is the frecency surface. Inside an
 * app group the owner already chose the member set, so members
 * order by pin, then frecency, then label. Groups order by
 * aggregate member frecency for explain/search surfaces; page
 * placement of group tiles never moves.
 */
internal object DikcizGroupOrdering {
    fun <T> orderMembers(
        members: List<T>,
        packageName: (T) -> String,
        label: (T) -> String,
        scores: Map<String, Double>,
        pinIndexByPackage: Map<String, Int> = emptyMap(),
    ): List<T> = members.sortedWith(
        compareBy<T> {
            pinIndexByPackage[packageName(it)] ?: Int.MAX_VALUE
        }.thenByDescending { scores[packageName(it)] ?: 0.0 }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { label(it) }
            .thenBy { packageName(it) },
    )

    /**
     * Effective member score: frecency plus a bounded
     * prediction boost. A member in the current next-app
     * prediction (rank 0 = most likely next) gains up to
     * half the group's best frecency score, decaying by
     * rank, so prediction reorders near peers but never
     * lifts a rarely-used app over a heavily-used one on
     * prediction alone. Pins are handled by ordering, not
     * score.
     */
    fun effectiveMemberScore(
        score: Double,
        predictionRank: Int?,
        groupBestScore: Double,
    ): Double {
        if (predictionRank == null || predictionRank < 0) return score
        val boost = max(0.0, groupBestScore) * 0.5 /
            (predictionRank + 1)
        return score + boost
    }

    /**
     * Auto-sort group members (0.71.0): pins first in pin
     * order, then effective frecency+prediction score, then
     * label. The ranked order then passes the stability
     * engine against the previously shown order, so a
     * challenger swaps past an incumbent only by beating it
     * past [margin] (hysteresis) and at most [churnBudget]
     * protected-window positions change per call. Keys are
     * member identities (components), scores/pins/prediction
     * are per package.
     */
    fun <T> orderMembersAuto(
        members: List<T>,
        key: (T) -> String,
        packageName: (T) -> String,
        label: (T) -> String,
        scores: Map<String, Double>,
        pinIndexByPackage: Map<String, Int> = emptyMap(),
        predictionRankByPackage: Map<String, Int> = emptyMap(),
        previousOrder: List<String> = emptyList(),
        margin: Double = 0.15,
        churnBudget: Int = 2,
    ): List<T> {
        if (members.size < 2) return members
        val groupBest = members.maxOf { scores[packageName(it)] ?: 0.0 }
        val effective = members.associate { member ->
            key(member) to effectiveMemberScore(
                scores[packageName(member)] ?: 0.0,
                predictionRankByPackage[packageName(member)],
                groupBest,
            )
        }
        val ranked = orderMembers(
            members,
            packageName = packageName,
            label = label,
            scores = members.associate {
                packageName(it) to (effective[key(it)] ?: 0.0)
            },
            pinIndexByPackage = pinIndexByPackage,
        )
        if (previousOrder.isEmpty()) return ranked
        val pinnedKeys = members
            .filter { packageName(it) in pinIndexByPackage }
            .map { key(it) }.toSet()
        val stabilized = DikcizStability.stabilize(
            previousOrder = previousOrder,
            ranked = ranked.map { key(it) },
            scores = effective,
            pinned = pinnedKeys,
            margin = margin,
            churnBudget = churnBudget,
            protectedSlots = minOf(8, members.size),
        )
        val byKey = members.associateBy { key(it) }
        val ordered = stabilized.order.mapNotNull { byKey[it] }
        // Pins hold the front in pin order even if stability
        // kept a stale position for one.
        val pins = ordered
            .filter { packageName(it) in pinIndexByPackage }
            .sortedBy { pinIndexByPackage[packageName(it)] }
        val rest = ordered.filter { packageName(it) !in pinIndexByPackage }
        return pins + rest
    }

    data class GroupRank(
        val title: String,
        val memberCount: Int,
        val aggregateScore: Double,
        val topPackage: String?,
    )

    /** Aggregate: best member dominates, rest add a little. */
    fun aggregateScore(memberScores: List<Double>): Double {
        if (memberScores.isEmpty()) return 0.0
        val sorted = memberScores.sortedDescending()
        return sorted.first() +
            0.1 * sorted.drop(1).sumOf { max(0.0, it) }
    }

    fun rankGroups(
        groups: List<Pair<String, List<String>>>,
        scores: Map<String, Double>,
    ): List<GroupRank> = groups.map { (title, packages) ->
        val distinct = packages.distinct()
        GroupRank(
            title = title,
            memberCount = distinct.size,
            aggregateScore = aggregateScore(
                distinct.map { scores[it] ?: 0.0 },
            ),
            topPackage = distinct.maxWithOrNull(
                compareBy<String> { scores[it] ?: 0.0 }
                    .thenBy { it },
            ),
        )
    }.sortedWith(
        compareByDescending<GroupRank> { it.aggregateScore }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title },
    )
}

/**
 * Dock pinned anchors + one variable slot. Anchors (owner
 * pins, config order) hold fixed leading positions and are
 * never displaced. Stable frecency fills the middle under the
 * existing stability engine. Exactly the last slot may vary
 * with prediction; it changes only on a dock refresh (home
 * return), only past a hysteresis margin, and taps on it are
 * ignored for a short cooldown after its identity changes so
 * a finger already moving toward the old icon cannot launch
 * the new one (mis-tap guard). With no eligible variable
 * candidate the slot is ordinary stable frecency — the dock
 * never shows an empty or guessed slot.
 */
internal object DikcizDockVariableSlot {
    const val MIS_TAP_COOLDOWN_MILLISECONDS = 700L

    data class Plan(
        val order: List<String>,
        /** Package in the variable slot, null when none varies. */
        val variablePackage: String?,
        val anchors: List<String>,
    )

    fun plan(
        rankedStable: List<String>,
        anchors: List<String>,
        dockCount: Int,
        variableCandidate: String?,
        incumbentVariable: String?,
        scores: Map<String, Double>,
        margin: Double,
        variableEnabled: Boolean = true,
    ): Plan {
        if (dockCount <= 0 || rankedStable.isEmpty()) {
            return Plan(emptyList(), null, emptyList())
        }
        val rankedSet = rankedStable.toSet()
        val presentAnchors = anchors
            .filter { it in rankedSet }
            .distinct()
        val stableOrder = (presentAnchors +
            rankedStable.filter { it !in presentAnchors })
            .distinct()
        if (!variableEnabled || dockCount < 2 ||
            presentAnchors.size >= dockCount
        ) {
            return Plan(
                stableOrder.take(dockCount), null,
                presentAnchors.take(dockCount),
            )
        }
        val stableSlots = dockCount - 1
        if (presentAnchors.size > stableSlots) {
            // Anchors alone fill the dock; nothing may vary.
            return Plan(
                stableOrder.take(dockCount), null,
                presentAnchors.take(dockCount),
            )
        }
        val stable = stableOrder.take(stableSlots)
        val eligible = rankedStable.filter { it !in stable }
        if (eligible.isEmpty()) {
            return Plan(stable, null, presentAnchors)
        }
        val challenger = variableCandidate
            ?.takeIf { it in eligible }
            ?: eligible.first()
        val incumbent = incumbentVariable
            ?.takeIf { it in eligible }
        val variable = when {
            incumbent == null -> challenger
            challenger == incumbent -> incumbent
            shouldReplaceVariable(
                scores[incumbent] ?: 0.0,
                scores[challenger] ?: 0.0,
                margin,
            ) -> challenger
            else -> incumbent
        }
        return Plan(stable + variable, variable, presentAnchors)
    }

    fun shouldReplaceVariable(
        incumbentScore: Double,
        challengerScore: Double,
        margin: Double,
    ): Boolean =
        challengerScore > incumbentScore + margin.coerceAtLeast(0.0)

    /**
     * Mis-tap guard: a tap landing within the cooldown after
     * the variable slot changed identity is ignored. The owner
     * aimed at the previous icon; launching the new one would
     * be the launcher's error, not theirs.
     */
    fun variableTapAccepted(
        changedAtMilliseconds: Long,
        nowMilliseconds: Long,
        cooldownMilliseconds: Long = MIS_TAP_COOLDOWN_MILLISECONDS,
    ): Boolean = changedAtMilliseconds <= 0L ||
        nowMilliseconds - changedAtMilliseconds >=
        cooldownMilliseconds
}

/**
 * Share pair ranking: source x content x target, learned only
 * from the owner's own destination tap in the share sheet.
 * Auto-forward and MCP/agent forwards never train (feedback
 * loop / not owner choice). Ranking only orders the buttons
 * and names a suggestion; it never forwards by itself.
 * Content is a coarse class (url/text/image/...), never the
 * shared text, subject, file name or recipient.
 */
internal object DikcizShareRanking {
    val CONTENT_CLASSES = setOf(
        "url", "text", "image", "video", "audio", "pdf", "file",
    )

    /** Pair evidence half-life: share habits drift slowly. */
    const val PAIR_HALF_LIFE_DAYS = 60.0

    /** Decayed pair count needed for a why-label. */
    const val MINIMUM_WHY_EVIDENCE = 3.0

    data class Pair(
        /** Sender package, or "share"/"processText" bucket. */
        val source: String,
        val contentClass: String,
        val targetId: String,
        val count: Int,
        val lastUsedMilliseconds: Long,
    )

    data class RankedDestination(
        val targetId: String,
        val score: Double,
        /** Decayed source+content evidence for this target. */
        val evidence: Double,
        val why: String?,
    )

    /**
     * Coarse content class from MIME + text shape. A single
     * http(s) token is a link; anything else textual is text.
     * The text itself is inspected in memory only, never stored.
     */
    fun contentClass(
        mimeType: String,
        text: String?,
        hasStreams: Boolean,
    ): String {
        val mime = mimeType.lowercase().substringBefore(';').trim()
        return when {
            mime.startsWith("image/") -> "image"
            mime.startsWith("video/") -> "video"
            mime.startsWith("audio/") -> "audio"
            mime == "application/pdf" -> "pdf"
            hasStreams -> "file"
            text != null && isSingleUrl(text) -> "url"
            else -> "text"
        }
    }

    private fun isSingleUrl(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) {
            return false
        }
        val lower = trimmed.lowercase()
        return (lower.startsWith("https://") ||
            lower.startsWith("http://")) && trimmed.length > 10
    }

    fun contentLabel(contentClass: String): String =
        when (contentClass) {
            "url" -> "links"
            "image" -> "images"
            "video" -> "videos"
            "audio" -> "audio"
            "pdf" -> "PDFs"
            "file" -> "files"
            else -> "text"
        }

    private fun decayedCount(
        pair: Pair,
        nowMilliseconds: Long,
    ): Double {
        val ageDays = max(
            0.0,
            (nowMilliseconds - pair.lastUsedMilliseconds)
                .toDouble() / DikcizFrecencyScoring.DAY_MILLISECONDS,
        )
        return pair.count * DikcizFrecencyScoring.decay(
            ageDays, PAIR_HALF_LIFE_DAYS,
        )
    }

    /**
     * Order [destinationIds] (already eligibility-filtered by
     * the caller) for one share. Specific evidence outweighs
     * general: source+content > content > source > target.
     * Ties keep the caller's configured order (stable sort).
     */
    fun rankDestinations(
        destinationIds: List<String>,
        pairs: List<Pair>,
        source: String,
        contentClass: String,
        nowMilliseconds: Long,
    ): List<RankedDestination> {
        val ranked = destinationIds.map { targetId ->
            var specific = 0.0
            var byContent = 0.0
            var bySource = 0.0
            var byTarget = 0.0
            for (pair in pairs) {
                if (pair.targetId != targetId) continue
                val decayed = decayedCount(pair, nowMilliseconds)
                byTarget += decayed
                if (pair.contentClass == contentClass) {
                    byContent += decayed
                    if (pair.source == source) specific += decayed
                }
                if (pair.source == source) bySource += decayed
            }
            val score = 3.0 * ln(1.0 + specific) +
                2.0 * ln(1.0 + byContent) +
                1.5 * ln(1.0 + bySource) +
                ln(1.0 + byTarget)
            RankedDestination(
                targetId = targetId,
                score = score,
                evidence = specific,
                why = if (specific >= MINIMUM_WHY_EVIDENCE) {
                    "Usually sent here for " +
                        contentLabel(contentClass)
                } else {
                    null
                },
            )
        }
        // Stable: equal scores keep configured order.
        return ranked.sortedByDescending { it.score }
    }
}

/**
 * Private share-pair store. Bounded, in `filesDir/control/`
 * (outside the FileProvider root, like the inbox index),
 * never backed up or synced. Dont-learn / hidden sources and
 * targets are refused by the caller checking config; the
 * store additionally validates shapes and bounds.
 */
internal object DikcizSharePairStore {
    private const val FILE_NAME = "share-pair-ranking.json"
    private const val MAXIMUM_FILE_BYTES = 512 * 1024
    const val MAXIMUM_PAIRS = 512
    const val MAXIMUM_COUNT = 10_000
    private val lock = Any()

    fun record(
        context: Context,
        source: String,
        contentClass: String,
        targetId: String,
        nowMilliseconds: Long = System.currentTimeMillis(),
    ) {
        if (!isValidSource(source) ||
            contentClass !in DikcizShareRanking.CONTENT_CLASSES ||
            targetId.isEmpty() || targetId.length > 128
        ) {
            return
        }
        DikcizLearnedEpoch.withLock { synchronized(lock) {
            runCatching {
                val pairs = readLocked(context).toMutableList()
                val index = pairs.indexOfFirst {
                    it.source == source &&
                        it.contentClass == contentClass &&
                        it.targetId == targetId
                }
                if (index >= 0) {
                    val existing = pairs[index]
                    pairs[index] = existing.copy(
                        count = (existing.count + 1)
                            .coerceAtMost(MAXIMUM_COUNT),
                        lastUsedMilliseconds = nowMilliseconds,
                    )
                } else {
                    pairs += DikcizShareRanking.Pair(
                        source, contentClass, targetId, 1,
                        nowMilliseconds,
                    )
                }
                writeLocked(context, prune(pairs))
            }
        } }
    }

    fun read(context: Context): List<DikcizShareRanking.Pair> =
        synchronized(lock) {
            runCatching { readLocked(context) }
                .getOrElse { emptyList() }
        }

    internal fun isValidSource(source: String): Boolean =
        source == "share" || source == "processText" ||
            DikcizFrecencyCodec.isValidPackage(source)

    internal fun prune(
        pairs: List<DikcizShareRanking.Pair>,
    ): List<DikcizShareRanking.Pair> = pairs
        .filter {
            isValidSource(it.source) &&
                it.contentClass in
                DikcizShareRanking.CONTENT_CLASSES &&
                it.targetId.isNotEmpty() &&
                it.targetId.length <= 128 && it.count > 0
        }
        .sortedByDescending { it.lastUsedMilliseconds }
        .take(MAXIMUM_PAIRS)

    internal fun encode(
        pairs: List<DikcizShareRanking.Pair>,
    ): String {
        val array = JSONArray()
        for (pair in pairs) {
            array.put(JSONObject()
                .put("s", pair.source)
                .put("c", pair.contentClass)
                .put("t", pair.targetId)
                .put("n", pair.count)
                .put("u", pair.lastUsedMilliseconds))
        }
        return JSONObject().put("version", 1)
            .put("pairs", array).toString()
    }

    internal fun decode(
        text: String,
    ): List<DikcizShareRanking.Pair> {
        val document = runCatching { JSONObject(text) }
            .getOrNull() ?: return emptyList()
        val array = document.optJSONArray("pairs")
            ?: return emptyList()
        val pairs = mutableListOf<DikcizShareRanking.Pair>()
        for (index in 0 until array.length()) {
            val row = array.optJSONObject(index) ?: continue
            pairs += DikcizShareRanking.Pair(
                source = row.optString("s"),
                contentClass = row.optString("c"),
                targetId = row.optString("t"),
                count = row.optInt("n", 0)
                    .coerceIn(0, MAXIMUM_COUNT),
                lastUsedMilliseconds = row.optLong("u"),
            )
        }
        return prune(pairs)
    }

    private fun file(context: Context): File =
        File(context.filesDir, "control/$FILE_NAME").apply {
            parentFile?.mkdirs()
        }

    private fun readLocked(
        context: Context,
    ): List<DikcizShareRanking.Pair> {
        val file = file(context)
        if (!file.isFile || file.length() > MAXIMUM_FILE_BYTES) {
            return emptyList()
        }
        return decode(file.readText())
    }

    private fun writeLocked(
        context: Context,
        pairs: List<DikcizShareRanking.Pair>,
    ) {
        val file = file(context)
        val temporary = File(file.parentFile, "$FILE_NAME.tmp")
        temporary.writeText(encode(pairs))
        if (!temporary.renameTo(file)) {
            file.writeText(encode(pairs))
            temporary.delete()
        }
    }
}


/**
 * Span-aware capacity for the suggestions widget: one
 * suggestion per 2 grid columns (app-tile width on the
 * 8-column grid), one row of suggestions per grid row,
 * capped. Pure so resize behaviour is a unit test.
 */
internal fun dikcizSuggestionWidgetCapacity(
    columnSpan: Int,
    rowSpan: Int,
    columns: Int? = null,
    layoutMode: DikcizSuggestionsLayoutMode? = null,
): Int {
    // Unified options.columns (0.75.0) overrides the
    // span-derived per-row count; the total cap still holds.
    val perRow = columns?.coerceIn(
        DikcizWidgetOptionsCodec.MINIMUM_COLUMNS,
        DikcizWidgetOptionsCodec.MAXIMUM_COLUMNS,
    ) ?: (columnSpan / 2).coerceIn(1, 6)
    // Shape A grid (P4-T1b) is three rows deep; the shipped
    // layout stays two, so existing widgets never grow.
    val grid = layoutMode == DikcizSuggestionsLayoutMode.Grid
    val rows = rowSpan.coerceIn(1, if (grid) 3 else 2)
    return (perRow * rows).coerceAtMost(
        if (grid) {
            DikcizSuggestions.MAXIMUM_GRID_WIDGET_SUGGESTIONS
        } else {
            DikcizSuggestions.MAXIMUM_WIDGET_SUGGESTIONS
        },
    )
}

/** Owner-cap ceiling for a layout: 12 grid, 8 shipped. */
internal fun dikcizSuggestionMaxCountCap(
    layoutMode: DikcizSuggestionsLayoutMode?,
): Int = if (layoutMode == DikcizSuggestionsLayoutMode.Grid) {
    DikcizSuggestions.MAXIMUM_GRID_WIDGET_SUGGESTIONS
} else {
    DikcizSuggestions.MAXIMUM_WIDGET_SUGGESTIONS
}

internal fun dikcizSuggestionWidgetColumns(
    columnSpan: Int,
    columns: Int? = null,
): Int = columns?.coerceIn(
    DikcizWidgetOptionsCodec.MINIMUM_COLUMNS,
    DikcizWidgetOptionsCodec.MAXIMUM_COLUMNS,
) ?: (columnSpan / 2).coerceIn(1, 6)

/**
 * Effective suggestions shown: the owner cap when set,
 * never past the span-derived [capacity]. Pure so the
 * clamp is a unit test.
 */
internal fun dikcizSuggestionWidgetEffectiveCount(
    capacity: Int,
    maxCount: Int?,
): Int = minOf(capacity, maxCount ?: capacity).coerceAtLeast(0)

/** A why-label renders only when enabled and non-blank. */
internal fun dikcizSuggestionWhyLabelVisible(
    showWhyLabels: Boolean,
    why: String,
): Boolean = showWhyLabels && why.isNotBlank()

/**
 * Persisted suggestions-widget options (0.69.0). Absent
 * fields are the pre-0.69.0 defaults (why-labels on, Auto
 * count), so old configurations load unchanged; an
 * explicit null maxCount also means Auto. `ranking`
 * (SURF-CFG) is absent or null for today's ranking and
 * written only as "dynamic"; any other value is refused
 * by the strict codec, never silently downgraded.
 */
internal object DikcizSuggestionsWidgetCodec {
    const val SHOW_WHY_LABELS_KEY = "showWhyLabels"
    const val MAX_COUNT_KEY = "maxCount"
    const val RANKING_KEY = "ranking"
    const val LAYOUT_MODE_KEY = "layoutMode"
    const val MINIMUM_MAX_COUNT = 1

    fun parseShowWhyLabels(json: JSONObject, context: String): Boolean {
        if (!json.has(SHOW_WHY_LABELS_KEY)) return true
        val value = json.opt(SHOW_WHY_LABELS_KEY)
        if (value !is Boolean) {
            throw HomeConfigException(
                "$context.$SHOW_WHY_LABELS_KEY must be a boolean",
            )
        }
        return value
    }

    fun parseMaxCount(
        json: JSONObject,
        context: String,
        layoutMode: DikcizSuggestionsLayoutMode? = null,
    ): Int? {
        if (!json.has(MAX_COUNT_KEY) || json.isNull(MAX_COUNT_KEY)) {
            return null
        }
        val value = json.opt(MAX_COUNT_KEY)
        if (value !is Number ||
            value.toLong().toDouble() != value.toDouble()
        ) {
            throw HomeConfigException(
                "$context.$MAX_COUNT_KEY must be an integer or null",
            )
        }
        val count = value.toLong()
        val cap = dikcizSuggestionMaxCountCap(layoutMode)
        if (count !in MINIMUM_MAX_COUNT.toLong()..cap.toLong()) {
            throw HomeConfigException(
                "$context.$MAX_COUNT_KEY must be " +
                    "$MINIMUM_MAX_COUNT through $cap",
            )
        }
        return count.toInt()
    }

    fun parseRanking(
        json: JSONObject,
        context: String,
    ): DikcizSuggestionsRanking? {
        if (!json.has(RANKING_KEY) || json.isNull(RANKING_KEY)) {
            return null
        }
        val value = json.opt(RANKING_KEY) as? String
            ?: throw HomeConfigException(
                "$context.$RANKING_KEY must be \"dynamic\" or null",
            )
        return DikcizSuggestionsRanking.fromPersistedValue(value)
            ?: throw HomeConfigException(
                "$context.$RANKING_KEY must be \"dynamic\" or null",
            )
    }

    fun parseLayoutMode(
        json: JSONObject,
        context: String,
    ): DikcizSuggestionsLayoutMode? {
        if (!json.has(LAYOUT_MODE_KEY) ||
            json.isNull(LAYOUT_MODE_KEY)
        ) {
            return null
        }
        val value = json.opt(LAYOUT_MODE_KEY) as? String
            ?: throw HomeConfigException(
                "$context.$LAYOUT_MODE_KEY must be \"grid\" or null",
            )
        return DikcizSuggestionsLayoutMode
            .fromPersistedValue(value)
            ?: throw HomeConfigException(
                "$context.$LAYOUT_MODE_KEY must be \"grid\" or null",
            )
    }

    fun validate(widget: SuggestionsHomeWidget, context: String) {
        val maxCount = widget.maxCount ?: return
        val cap = dikcizSuggestionMaxCountCap(widget.layoutMode)
        if (maxCount !in MINIMUM_MAX_COUNT..cap) {
            throw HomeConfigException(
                "$context.$MAX_COUNT_KEY must be " +
                    "$MINIMUM_MAX_COUNT through $cap",
            )
        }
    }

    fun write(json: JSONObject, widget: SuggestionsHomeWidget) {
        json.put(SHOW_WHY_LABELS_KEY, widget.showWhyLabels)
        widget.maxCount?.let { json.put(MAX_COUNT_KEY, it) }
        // Default (today's ranking) is never written, so
        // existing configs stay byte-identical and readable
        // by older builds.
        widget.ranking?.let {
            json.put(RANKING_KEY, it.persistedValue)
        }
        // Same default-never-written rule for Shape A.
        widget.layoutMode?.let {
            json.put(LAYOUT_MODE_KEY, it.persistedValue)
        }
    }
}
