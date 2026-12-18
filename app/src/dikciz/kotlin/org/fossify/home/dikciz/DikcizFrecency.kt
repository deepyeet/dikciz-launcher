package org.fossify.home.dikciz

import android.content.Context
import java.io.File
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import org.json.JSONArray
import org.json.JSONObject

/**
 * Frecency model (design §5, T3): tunable decay scoring over launch,
 * foreground, recency, launcher-search-selection and (where the build
 * declares the notification listener) notification signals, plus the
 * hide list. Configuration is convenience state under
 * `launcher.frecency` in the public config: older builds preserve it
 * verbatim as an unknown launcher namespace and ignore it. Nothing
 * here is security policy — hide is presentation, not access control:
 * a hidden app stays launchable by explicit component and visible to
 * anyone holding the phone with another launcher. What hide does
 * gate is disclosure through this launcher's own surfaces (drawer,
 * search, dock, group previews, catalogue, snapshot) to actors
 * without frecency authority.
 *
 * Score (deterministic, documented, unit-tested):
 *   decayedLaunches = sum over launch days of count * 0.5^(ageDays/halfLife)
 *   freqScore       = log1p(decayedLaunches)
 *   recencyScore    = 0.5^(daysSinceLastUsed/halfLife), 0 if never used
 *   fgScore         = log1p(foregroundMinutes in window)
 *   searchScore     = log1p(decayed search selections)
 *   notifScore      = log1p(decayed notifications)
 *   score = (wF*freq + wR*recency + wT*fg + wS*search + wN*notif) * boost
 * Pins rank first in config order, then score descending, then label,
 * then component. Exclusions and hidden packages leave the frequent
 * surface; hidden additionally leaves drawer/search/dock/previews.
 */
internal data class DikcizFrecencyWeights(
    val frequency: Double = 1.0,
    val recency: Double = 1.0,
    val foreground: Double = 0.5,
    val search: Double = 0.5,
    val notification: Double = 0.0,
)

internal data class DikcizFrecencyConfiguration(
    val weights: DikcizFrecencyWeights = DikcizFrecencyWeights(),
    val halfLifeDays: Double = DEFAULT_HALF_LIFE_DAYS,
    val windowDays: Int = DEFAULT_WINDOW_DAYS,
    /** Flattened components, always first in this order. */
    val pins: List<String> = emptyList(),
    /** Package -> multiplier 0..10. */
    val boosts: Map<String, Double> = emptyMap(),
    /** Packages never shown on the frequent surface (dock/explain rank). */
    val exclusions: List<String> = emptyList(),
    /** Packages hidden from drawer/search/dock/group previews/catalogue. */
    val hidden: List<String> = emptyList(),
) {
    val hiddenPackages: Set<String> get() = hidden.toSet()
    val excludedPackages: Set<String> get() = exclusions.toSet()

    companion object {
        const val DEFAULT_HALF_LIFE_DAYS = 7.0
        const val DEFAULT_WINDOW_DAYS = 28
        const val MINIMUM_HALF_LIFE_DAYS = 0.25
        const val MAXIMUM_HALF_LIFE_DAYS = 90.0
        const val MINIMUM_WINDOW_DAYS = 1
        const val MAXIMUM_WINDOW_DAYS = 90
        const val MAXIMUM_WEIGHT = 10.0
        const val MAXIMUM_BOOST = 10.0
        const val MAXIMUM_PINS = 64
        const val MAXIMUM_BOOSTS = 256
        const val MAXIMUM_EXCLUSIONS = 512
        const val MAXIMUM_HIDDEN = 512
    }
}

/** Per-package aggregate signals. Aggregates only: no raw event times. */
internal data class DikcizAppSignals(
    val packageName: String,
    /** Launch (activity-resumed) counts keyed by epoch day. */
    val launchesByDay: Map<Long, Int> = emptyMap(),
    val foregroundMilliseconds: Long = 0,
    val lastUsedMilliseconds: Long = 0,
    val searchSelectionsByDay: Map<Long, Int> = emptyMap(),
    val notificationsByDay: Map<Long, Int> = emptyMap(),
) {
    val launches: Int get() = launchesByDay.values.sum()
    val searchSelections: Int get() = searchSelectionsByDay.values.sum()
    val notifications: Int get() = notificationsByDay.values.sum()
    val activeDays: Int get() = launchesByDay.count { it.value > 0 }
}

internal data class DikcizFrecencyBreakdown(
    val packageName: String,
    val label: String,
    val component: String,
    val score: Double,
    val launches: Int,
    val decayedLaunches: Double,
    val daysSinceLastUsed: Double?,
    val foregroundMinutes: Double,
    val searchSelections: Int,
    val notifications: Int,
    val freqScore: Double,
    val recencyScore: Double,
    val fgScore: Double,
    val searchScore: Double,
    val notificationScore: Double,
    val boost: Double,
    val pinned: Boolean,
    val pinIndex: Int?,
    val excluded: Boolean,
    val hidden: Boolean,
) {
    /**
     * [coarsen] is the non-owner privacy projection: exact
     * daysSinceLastUsed is a last-used timestamp in disguise, and
     * full-precision scores/decayed counts let a scoped caller
     * invert the decay to recover event timing. Non-owners get
     * whole days, whole foreground minutes, and scores rounded to
     * two decimals; the owner keeps exact values. Counts
     * (launches/search/notifications) are already aggregates.
     */
    fun toJson(rank: Int, coarsen: Boolean = false): JSONObject = JSONObject()
        .put("packageName", packageName)
        .put("label", label)
        .put("component", component)
        .put("rank", rank)
        .put("score", if (coarsen) DikcizFrecencyScoring.coarsenScore(score) else score)
        .put("components", JSONObject()
            .put("launches", launches)
            .put("decayedLaunches",
                if (coarsen) DikcizFrecencyScoring.coarsenScore(decayedLaunches) else decayedLaunches)
            .put("daysSinceLastUsed", when {
                daysSinceLastUsed == null -> JSONObject.NULL
                coarsen -> kotlin.math.floor(daysSinceLastUsed)
                else -> daysSinceLastUsed
            })
            .put("foregroundMinutes",
                if (coarsen) kotlin.math.floor(foregroundMinutes)
                else foregroundMinutes)
            .put("searchSelections", searchSelections)
            .put("notifications", notifications)
            .put("freqScore", if (coarsen) DikcizFrecencyScoring.coarsenScore(freqScore) else freqScore)
            .put("recencyScore",
                if (coarsen) DikcizFrecencyScoring.coarsenScore(recencyScore) else recencyScore)
            .put("fgScore", if (coarsen) DikcizFrecencyScoring.coarsenScore(fgScore) else fgScore)
            .put("searchScore",
                if (coarsen) DikcizFrecencyScoring.coarsenScore(searchScore) else searchScore)
            .put("notificationScore",
                if (coarsen) DikcizFrecencyScoring.coarsenScore(notificationScore) else notificationScore)
            .put("boost", boost)
            .put("pinned", pinned)
            .put("pinIndex", pinIndex ?: JSONObject.NULL)
            .put("excluded", excluded)
            .put("hidden", hidden))
}

internal object DikcizFrecencyScoring {
    const val DAY_MILLISECONDS = 24L * 60 * 60 * 1000

    fun decay(ageDays: Double, halfLifeDays: Double): Double {
        if (ageDays <= 0.0) return 1.0
        val halfLife = halfLifeDays.coerceIn(
            DikcizFrecencyConfiguration.MINIMUM_HALF_LIFE_DAYS,
            DikcizFrecencyConfiguration.MAXIMUM_HALF_LIFE_DAYS,
        )
        return exp(-ln(2.0) * ageDays / halfLife)
    }

    private fun decayedCount(
        byDay: Map<Long, Int>,
        nowMilliseconds: Long,
        halfLifeDays: Double,
    ): Double {
        var total = 0.0
        for ((day, count) in byDay) {
            if (count <= 0) continue
            // A day bucket is aged from its midpoint so today's launches
            // are not all treated as either brand new or a day old.
            val bucketMidpoint = day * DAY_MILLISECONDS + DAY_MILLISECONDS / 2
            val ageDays = max(0.0, (nowMilliseconds - bucketMidpoint).toDouble() / DAY_MILLISECONDS)
            total += count * decay(ageDays, halfLifeDays)
        }
        return total
    }

    fun breakdown(
        application: DikcizLaunchableApp,
        signals: DikcizAppSignals?,
        configuration: DikcizFrecencyConfiguration,
        nowMilliseconds: Long,
    ): DikcizFrecencyBreakdown = breakdown(
        label = application.label,
        packageName = application.component.packageName,
        component = application.component.flattenToString(),
        signals = signals,
        configuration = configuration,
        nowMilliseconds = nowMilliseconds,
    )

    fun breakdown(
        label: String,
        packageName: String,
        component: String,
        signals: DikcizAppSignals?,
        configuration: DikcizFrecencyConfiguration,
        nowMilliseconds: Long,
    ): DikcizFrecencyBreakdown {
        val halfLife = configuration.halfLifeDays
        val decayedLaunches = signals?.let {
            decayedCount(it.launchesByDay, nowMilliseconds, halfLife)
        } ?: 0.0
        val decayedSearch = signals?.let {
            decayedCount(it.searchSelectionsByDay, nowMilliseconds, halfLife)
        } ?: 0.0
        val decayedNotifications = signals?.let {
            decayedCount(it.notificationsByDay, nowMilliseconds, halfLife)
        } ?: 0.0
        val lastUsed = signals?.lastUsedMilliseconds ?: 0L
        val daysSince = if (lastUsed > 0L) {
            max(0.0, (nowMilliseconds - lastUsed).toDouble() / DAY_MILLISECONDS)
        } else {
            null
        }
        val foregroundMinutes = (signals?.foregroundMilliseconds ?: 0L)
            .coerceAtLeast(0) / 60_000.0
        val freqScore = ln(1.0 + decayedLaunches)
        val recencyScore = daysSince?.let { decay(it, halfLife) } ?: 0.0
        val fgScore = ln(1.0 + foregroundMinutes)
        val searchScore = ln(1.0 + decayedSearch)
        val notificationScore = ln(1.0 + decayedNotifications)
        val boost = configuration.boosts[packageName] ?: 1.0
        val weights = configuration.weights
        val score = (weights.frequency * freqScore +
            weights.recency * recencyScore +
            weights.foreground * fgScore +
            weights.search * searchScore +
            weights.notification * notificationScore) * boost
        val pinIndex = configuration.pins.indexOfFirst { pin ->
            pin == component || pin == packageName
        }.takeIf { it >= 0 }
        return DikcizFrecencyBreakdown(
            packageName = packageName,
            label = label,
            component = component,
            score = score,
            launches = signals?.launches ?: 0,
            decayedLaunches = decayedLaunches,
            daysSinceLastUsed = daysSince,
            foregroundMinutes = foregroundMinutes,
            searchSelections = signals?.searchSelections ?: 0,
            notifications = signals?.notifications ?: 0,
            freqScore = freqScore,
            recencyScore = recencyScore,
            fgScore = fgScore,
            searchScore = searchScore,
            notificationScore = notificationScore,
            boost = boost,
            pinned = pinIndex != null,
            pinIndex = pinIndex,
            excluded = packageName in configuration.excludedPackages,
            hidden = packageName in configuration.hiddenPackages,
        )
    }

    /**
     * Frequent-surface order: pins first (config order), then score,
     * label, component. Excluded/hidden removal is the caller's choice
     * (explain shows them flagged; dock/search remove them).
     */
    fun rank(
        breakdowns: List<DikcizFrecencyBreakdown>,
    ): List<DikcizFrecencyBreakdown> = breakdowns.sortedWith(
        compareBy<DikcizFrecencyBreakdown> { it.pinIndex ?: Int.MAX_VALUE }
            .thenByDescending { it.score }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.label }
            .thenBy { it.component },
    )

    /** Two-decimal rounding for the non-owner explain projection. */
    fun coarsenScore(value: Double): Double =
        kotlin.math.round(value * 100.0) / 100.0

    /**
     * Explain order: eligible apps first (pins, then score), then
     * excluded apps in score order, flagged. Excluded apps are
     * shown so the owner can tune the model, but they never occupy
     * a frequent-surface rank ahead of an eligible app; a pin on an
     * excluded package does not resurrect it.
     */
    fun rankExplain(
        breakdowns: List<DikcizFrecencyBreakdown>,
    ): List<DikcizFrecencyBreakdown> =
        rank(breakdowns.filter { !it.excluded }) +
            breakdowns.filter { it.excluded }.sortedWith(
                compareByDescending<DikcizFrecencyBreakdown> { it.score }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.label }
                    .thenBy { it.component },
            )

    /**
     * Frecency dock packages: pins first in config order (even with
     * no usage access and a zero score — a pin is an explicit owner
     * choice, not a usage inference), then positive-score packages
     * only. The score floor keeps never-used apps from filling the
     * dock alphabetically; without usage access only pins render.
     * Hidden/excluded never render, pinned or not. One entry per
     * package (best-ranked component).
     */
    fun dockPackages(
        breakdowns: List<DikcizFrecencyBreakdown>,
        usageAvailable: Boolean,
    ): List<String> = rank(breakdowns)
        .filter { !it.hidden && !it.excluded }
        .filter { it.pinned || (usageAvailable && it.score > 0.0) }
        .distinctBy { it.packageName }
        .map { it.packageName }

    /**
     * Search order: fzf-style fuzzy score first (see
     * [DikcizFuzzySearch]), so an exact/prefix/consecutive label
     * match is never buried under a frequent scattered match;
     * pins, then frecency score, then label break score ties.
     * A non-match scores [Int.MIN_VALUE] and sorts last; callers
     * filter non-matches out before ranking. An empty query
     * scores 0 for everything, leaving pin/frecency order.
     */
    fun searchScore(query: String, label: String, packageName: String): Int =
        DikcizFuzzySearch.appScore(query, label, packageName) ?: Int.MIN_VALUE

    fun rankSearch(
        applications: List<DikcizLaunchableApp>,
        query: String,
        scoresByPackage: Map<String, Double>,
        pinIndexByPackage: Map<String, Int> = emptyMap(),
    ): List<DikcizLaunchableApp> = rankSearchBy(
        applications, query,
        label = { it.label },
        packageName = { it.component.packageName },
        component = { it.component.flattenToString() },
        score = { scoresByPackage[it.component.packageName] ?: 0.0 },
        pinIndex = { pinIndexByPackage[it.component.packageName] },
    )

    fun <T> rankSearchBy(
        items: List<T>,
        query: String,
        label: (T) -> String,
        packageName: (T) -> String,
        component: (T) -> String,
        score: (T) -> Double,
        pinIndex: (T) -> Int? = { null },
    ): List<T> = decoratedSort(
        items.map { item ->
            item to searchScore(query, label(item), packageName(item))
        },
        label, component, score, pinIndex,
    )

    /**
     * Single-pass drawer search: score each application once,
     * drop non-matches, decorated-sort the survivors. Ranking is
     * identical to filtering with `DikcizFuzzySearch.matches`
     * then [rankSearch] — a match is exactly a non-null app
     * score — without re-scoring inside every comparison.
     */
    fun rankSearchMatching(
        applications: List<DikcizLaunchableApp>,
        query: String,
        scoresByPackage: Map<String, Double>,
        pinIndexByPackage: Map<String, Int> = emptyMap(),
    ): List<DikcizLaunchableApp> = rankSearchMatchingBy(
        applications, query,
        label = { it.label },
        packageName = { it.component.packageName },
        component = { it.component.flattenToString() },
        score = { scoresByPackage[it.component.packageName] ?: 0.0 },
        pinIndex = { pinIndexByPackage[it.component.packageName] },
    )

    fun <T> rankSearchMatchingBy(
        items: List<T>,
        query: String,
        label: (T) -> String,
        packageName: (T) -> String,
        component: (T) -> String,
        score: (T) -> Double,
        pinIndex: (T) -> Int? = { null },
    ): List<T> = decoratedSort(
        items.mapNotNull { item ->
            DikcizFuzzySearch.appScore(
                query, label(item), packageName(item),
            )?.let { item to it }
        },
        label, component, score, pinIndex,
    )

    /**
     * Decorated sort: every ranking key is computed once per
     * item instead of inside the comparator, where the fuzzy
     * score (a DP over label and package) ran O(n log n) times
     * per keystroke. Key order is the ranking contract: fuzzy
     * score, pin index, frecency, label, component.
     */
    private fun <T> decoratedSort(
        scored: List<Pair<T, Int>>,
        label: (T) -> String,
        component: (T) -> String,
        score: (T) -> Double,
        pinIndex: (T) -> Int?,
    ): List<T> {
        class Decorated(
            val item: T,
            val searchScore: Int,
            val pin: Int,
            val frecency: Double,
            val label: String,
            val component: String,
        )
        return scored.map { (item, searchScore) ->
            Decorated(
                item = item,
                searchScore = searchScore,
                pin = pinIndex(item) ?: Int.MAX_VALUE,
                frecency = score(item),
                label = label(item),
                component = component(item),
            )
        }.sortedWith(
            compareByDescending<Decorated> { it.searchScore }
                .thenBy { it.pin }
                .thenByDescending { it.frecency }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.label }
                .thenBy { it.component },
        ).map { it.item }
    }
}

/**
 * Strict JSON boundary for `launcher.frecency`, mirroring
 * [DikcizChromeCodec]: unknown keys, out-of-range numbers and malformed
 * package/component strings reject the whole document (or the patch)
 * instead of being silently dropped.
 */
internal object DikcizFrecencyCodec {
    const val FRECENCY_KEY = "frecency"
    private const val VERSION_KEY = "version"
    private const val WEIGHTS_KEY = "weights"
    private const val HALF_LIFE_KEY = "halfLifeDays"
    private const val WINDOW_KEY = "windowDays"
    private const val PINS_KEY = "pins"
    private const val BOOSTS_KEY = "boosts"
    private const val EXCLUSIONS_KEY = "exclusions"
    private const val HIDDEN_KEY = "hidden"
    private const val VERSION = 1
    private const val MAXIMUM_PACKAGE_CHARACTERS = 256
    private const val MAXIMUM_COMPONENT_CHARACTERS = 512
    private val KEYS = setOf(
        VERSION_KEY, WEIGHTS_KEY, HALF_LIFE_KEY, WINDOW_KEY,
        PINS_KEY, BOOSTS_KEY, EXCLUSIONS_KEY, HIDDEN_KEY,
    )
    private val WEIGHT_KEYS = setOf(
        "frequency", "recency", "foreground", "search", "notification",
    )

    fun parseOptional(launcher: JSONObject, context: String): DikcizFrecencyConfiguration {
        if (!launcher.has(FRECENCY_KEY)) return DikcizFrecencyConfiguration()
        val frecencyContext = "$context.$FRECENCY_KEY"
        val document = launcher.opt(FRECENCY_KEY) as? JSONObject
            ?: throw HomeConfigException("$frecencyContext must be an object")
        return parse(document, frecencyContext)
    }

    fun parse(document: JSONObject, context: String): DikcizFrecencyConfiguration {
        requireOnlyKeys(document, KEYS, context)
        if (document.has(VERSION_KEY)) {
            val version = document.opt(VERSION_KEY)
            if (version !is Number || version.toDouble() != VERSION.toDouble()) {
                throw HomeConfigException("$context.$VERSION_KEY must be $VERSION")
            }
        }
        val defaults = DikcizFrecencyConfiguration()
        val configuration = DikcizFrecencyConfiguration(
            weights = if (document.has(WEIGHTS_KEY)) {
                parseWeights(
                    document.opt(WEIGHTS_KEY) as? JSONObject
                        ?: throw HomeConfigException("$context.$WEIGHTS_KEY must be an object"),
                    "$context.$WEIGHTS_KEY",
                    defaults.weights,
                )
            } else {
                defaults.weights
            },
            halfLifeDays = optionalNumber(
                document, HALF_LIFE_KEY, context, defaults.halfLifeDays,
            ),
            windowDays = optionalInt(document, WINDOW_KEY, context, defaults.windowDays),
            pins = optionalStringList(
                document, PINS_KEY, context, DikcizFrecencyConfiguration.MAXIMUM_PINS,
            ) { isValidPin(it) },
            boosts = if (document.has(BOOSTS_KEY)) {
                parseBoosts(
                    document.opt(BOOSTS_KEY) as? JSONObject
                        ?: throw HomeConfigException("$context.$BOOSTS_KEY must be an object"),
                    "$context.$BOOSTS_KEY",
                )
            } else {
                defaults.boosts
            },
            exclusions = optionalStringList(
                document, EXCLUSIONS_KEY, context,
                DikcizFrecencyConfiguration.MAXIMUM_EXCLUSIONS,
            ) { isValidPackage(it) },
            hidden = optionalStringList(
                document, HIDDEN_KEY, context,
                DikcizFrecencyConfiguration.MAXIMUM_HIDDEN,
            ) { isValidPackage(it) },
        )
        validate(configuration, context)
        return configuration
    }

    /**
     * Validated partial update for `frecencyUpdate`: fields present in
     * [patch] replace, absent fields keep, weights merge per-key.
     * Unknown packages are allowed (apps get installed later) and are
     * reported by the caller, never rejected here.
     */
    fun applyPatch(
        current: DikcizFrecencyConfiguration,
        patch: JSONObject,
        context: String,
    ): DikcizFrecencyConfiguration {
        requireOnlyKeys(patch, KEYS - VERSION_KEY, context)
        if (patch.length() == 0) {
            throw HomeConfigException("$context must change at least one field")
        }
        val updated = current.copy(
            weights = if (patch.has(WEIGHTS_KEY)) {
                parseWeights(
                    patch.opt(WEIGHTS_KEY) as? JSONObject
                        ?: throw HomeConfigException("$context.$WEIGHTS_KEY must be an object"),
                    "$context.$WEIGHTS_KEY",
                    current.weights,
                )
            } else {
                current.weights
            },
            halfLifeDays = optionalNumber(
                patch, HALF_LIFE_KEY, context, current.halfLifeDays,
            ),
            windowDays = optionalInt(patch, WINDOW_KEY, context, current.windowDays),
            pins = if (patch.has(PINS_KEY)) {
                optionalStringList(
                    patch, PINS_KEY, context, DikcizFrecencyConfiguration.MAXIMUM_PINS,
                ) { isValidPin(it) }
            } else {
                current.pins
            },
            boosts = if (patch.has(BOOSTS_KEY)) {
                parseBoosts(
                    patch.opt(BOOSTS_KEY) as? JSONObject
                        ?: throw HomeConfigException("$context.$BOOSTS_KEY must be an object"),
                    "$context.$BOOSTS_KEY",
                )
            } else {
                current.boosts
            },
            exclusions = if (patch.has(EXCLUSIONS_KEY)) {
                optionalStringList(
                    patch, EXCLUSIONS_KEY, context,
                    DikcizFrecencyConfiguration.MAXIMUM_EXCLUSIONS,
                ) { isValidPackage(it) }
            } else {
                current.exclusions
            },
            hidden = if (patch.has(HIDDEN_KEY)) {
                optionalStringList(
                    patch, HIDDEN_KEY, context,
                    DikcizFrecencyConfiguration.MAXIMUM_HIDDEN,
                ) { isValidPackage(it) }
            } else {
                current.hidden
            },
        )
        validate(updated, context)
        return updated
    }

    fun validate(configuration: DikcizFrecencyConfiguration, context: String) {
        val weights = configuration.weights
        for ((name, value) in listOf(
            "frequency" to weights.frequency,
            "recency" to weights.recency,
            "foreground" to weights.foreground,
            "search" to weights.search,
            "notification" to weights.notification,
        )) {
            if (!value.isFinite() || value < 0.0 ||
                value > DikcizFrecencyConfiguration.MAXIMUM_WEIGHT
            ) {
                throw HomeConfigException(
                    "$context.$WEIGHTS_KEY.$name must be 0 to " +
                        "${DikcizFrecencyConfiguration.MAXIMUM_WEIGHT}",
                )
            }
        }
        if (!configuration.halfLifeDays.isFinite() ||
            configuration.halfLifeDays < DikcizFrecencyConfiguration.MINIMUM_HALF_LIFE_DAYS ||
            configuration.halfLifeDays > DikcizFrecencyConfiguration.MAXIMUM_HALF_LIFE_DAYS
        ) {
            throw HomeConfigException(
                "$context.$HALF_LIFE_KEY must be " +
                    "${DikcizFrecencyConfiguration.MINIMUM_HALF_LIFE_DAYS} to " +
                    "${DikcizFrecencyConfiguration.MAXIMUM_HALF_LIFE_DAYS}",
            )
        }
        if (configuration.windowDays !in
            DikcizFrecencyConfiguration.MINIMUM_WINDOW_DAYS..
            DikcizFrecencyConfiguration.MAXIMUM_WINDOW_DAYS
        ) {
            throw HomeConfigException(
                "$context.$WINDOW_KEY must be " +
                    "${DikcizFrecencyConfiguration.MINIMUM_WINDOW_DAYS} to " +
                    "${DikcizFrecencyConfiguration.MAXIMUM_WINDOW_DAYS}",
            )
        }
        validateList(configuration.pins, "$context.$PINS_KEY",
            DikcizFrecencyConfiguration.MAXIMUM_PINS) { isValidPin(it) }
        validateList(configuration.exclusions, "$context.$EXCLUSIONS_KEY",
            DikcizFrecencyConfiguration.MAXIMUM_EXCLUSIONS) { isValidPackage(it) }
        validateList(configuration.hidden, "$context.$HIDDEN_KEY",
            DikcizFrecencyConfiguration.MAXIMUM_HIDDEN) { isValidPackage(it) }
        if (configuration.boosts.size > DikcizFrecencyConfiguration.MAXIMUM_BOOSTS) {
            throw HomeConfigException(
                "$context.$BOOSTS_KEY must contain at most " +
                    "${DikcizFrecencyConfiguration.MAXIMUM_BOOSTS} entries",
            )
        }
        for ((packageName, boost) in configuration.boosts) {
            if (!isValidPackage(packageName) || !boost.isFinite() ||
                boost < 0.0 || boost > DikcizFrecencyConfiguration.MAXIMUM_BOOST
            ) {
                throw HomeConfigException(
                    "$context.$BOOSTS_KEY entries must map a package to 0 to " +
                        "${DikcizFrecencyConfiguration.MAXIMUM_BOOST}",
                )
            }
        }
    }

    fun DikcizFrecencyConfiguration.toJson(): JSONObject = JSONObject()
        .put(VERSION_KEY, VERSION)
        .put(WEIGHTS_KEY, JSONObject()
            .put("frequency", weights.frequency)
            .put("recency", weights.recency)
            .put("foreground", weights.foreground)
            .put("search", weights.search)
            .put("notification", weights.notification))
        .put(HALF_LIFE_KEY, halfLifeDays)
        .put(WINDOW_KEY, windowDays)
        .put(PINS_KEY, JSONArray(pins))
        .put(BOOSTS_KEY, JSONObject().apply {
            boosts.entries.sortedBy { it.key }.forEach { put(it.key, it.value) }
        })
        .put(EXCLUSIONS_KEY, JSONArray(exclusions))
        .put(HIDDEN_KEY, JSONArray(hidden))

    private fun parseWeights(
        document: JSONObject,
        context: String,
        base: DikcizFrecencyWeights,
    ): DikcizFrecencyWeights {
        requireOnlyKeys(document, WEIGHT_KEYS, context)
        return DikcizFrecencyWeights(
            frequency = optionalNumber(document, "frequency", context, base.frequency),
            recency = optionalNumber(document, "recency", context, base.recency),
            foreground = optionalNumber(document, "foreground", context, base.foreground),
            search = optionalNumber(document, "search", context, base.search),
            notification = optionalNumber(document, "notification", context, base.notification),
        )
    }

    private fun parseBoosts(document: JSONObject, context: String): Map<String, Double> {
        if (document.length() > DikcizFrecencyConfiguration.MAXIMUM_BOOSTS) {
            throw HomeConfigException(
                "$context must contain at most " +
                    "${DikcizFrecencyConfiguration.MAXIMUM_BOOSTS} entries",
            )
        }
        val boosts = linkedMapOf<String, Double>()
        val iterator = document.keys()
        while (iterator.hasNext()) {
            val packageName = iterator.next()
            val value = document.opt(packageName)
            if (value !is Number) {
                throw HomeConfigException("$context.$packageName must be a number")
            }
            boosts[packageName] = value.toDouble()
        }
        return boosts
    }

    private fun optionalNumber(
        document: JSONObject,
        key: String,
        context: String,
        defaultValue: Double,
    ): Double {
        if (!document.has(key)) return defaultValue
        val value = document.opt(key)
        if (value !is Number || !value.toDouble().isFinite()) {
            throw HomeConfigException("$context.$key must be a finite number")
        }
        return value.toDouble()
    }

    private fun optionalInt(
        document: JSONObject,
        key: String,
        context: String,
        defaultValue: Int,
    ): Int {
        if (!document.has(key)) return defaultValue
        val value = document.opt(key)
        if (value !is Number || value.toDouble() != value.toInt().toDouble()) {
            throw HomeConfigException("$context.$key must be an integer")
        }
        return value.toInt()
    }

    private fun optionalStringList(
        document: JSONObject,
        key: String,
        context: String,
        maximum: Int,
        valid: (String) -> Boolean,
    ): List<String> {
        if (!document.has(key)) return emptyList()
        val array = document.opt(key) as? JSONArray
            ?: throw HomeConfigException("$context.$key must be an array")
        if (array.length() > maximum) {
            throw HomeConfigException("$context.$key must contain at most $maximum entries")
        }
        val values = List(array.length()) { index ->
            array.opt(index) as? String
                ?: throw HomeConfigException("$context.$key[$index] must be a string")
        }
        validateList(values, "$context.$key", maximum, valid)
        return values
    }

    private fun validateList(
        values: List<String>,
        context: String,
        maximum: Int,
        valid: (String) -> Boolean,
    ) {
        if (values.size > maximum) {
            throw HomeConfigException("$context must contain at most $maximum entries")
        }
        if (values.distinct().size != values.size) {
            throw HomeConfigException("$context must not contain duplicates")
        }
        for (value in values) {
            if (!valid(value)) {
                throw HomeConfigException("$context contains an invalid entry: $value")
            }
        }
    }

    private fun requireOnlyKeys(document: JSONObject, allowed: Set<String>, context: String) {
        val iterator = document.keys()
        while (iterator.hasNext()) {
            val key = iterator.next()
            if (key !in allowed) {
                throw HomeConfigException("$context has an unknown key: $key")
            }
        }
    }

    /** Package shape without Android classes, so the codec stays unit-testable. */
    fun isValidPackage(packageName: String): Boolean =
        packageName.length in 1..MAXIMUM_PACKAGE_CHARACTERS &&
            packageName.all { it.isLetterOrDigit() || it == '_' || it == '.' } &&
            !packageName.startsWith('.') && !packageName.endsWith('.') &&
            !packageName.contains("..") &&
            packageName.any { it.isLetter() || it == '_' }

    /** A pin is a flattened component or a bare package. */
    fun isValidPin(value: String): Boolean {
        if (value.length > MAXIMUM_COMPONENT_CHARACTERS) return false
        val separator = value.indexOf('/')
        if (separator < 0) return isValidPackage(value)
        if (separator == 0 || separator == value.lastIndex) return false
        val className = value.substring(separator + 1)
        return isValidPackage(value.substring(0, separator)) &&
            !className.contains('/') &&
            className.all { it.isLetterOrDigit() || it == '_' || it == '.' || it == '$' } &&
            className.any { it.isLetter() || it == '_' }
    }
}

/**
 * Private per-day signal counters the launcher itself observes:
 * search selections (app launched from a non-empty drawer search) and
 * notifications posted (only where the notification listener is
 * declared and enabled; the hardened build does not declare it, so
 * that signal stays empty there and explain reports it unavailable).
 * Metadata only — package + day + count, never query text or
 * notification content. Derived data: deletable, never backed up or
 * synced, pruned to the maximum window.
 */
internal object DikcizFrecencySignals {
    private const val FILE_NAME = "frecency-signals.json"
    private const val MAXIMUM_FILE_BYTES = 512 * 1024
    private const val MAXIMUM_PACKAGES = 1024
    private val lock = Any()

    fun recordSearchSelection(context: Context, packageName: String) =
        record(context, "search", packageName)

    fun recordNotification(context: Context, packageName: String) =
        record(context, "notifications", packageName)

    private fun record(context: Context, kind: String, packageName: String) {
        if (!DikcizFrecencyCodec.isValidPackage(packageName)) return
        synchronized(lock) {
            runCatching {
                val document = readDocument(context)
                val byPackage = document.optJSONObject(kind) ?: JSONObject()
                val byDay = byPackage.optJSONObject(packageName) ?: JSONObject()
                val day = (System.currentTimeMillis() /
                    DikcizFrecencyScoring.DAY_MILLISECONDS).toString()
                byDay.put(day, byDay.optInt(day, 0) + 1)
                byPackage.put(packageName, byDay)
                document.put(kind, prune(byPackage))
                writeDocument(context, document)
            }
        }
    }

    /** kind -> package -> epochDay -> count, pruned to [windowDays]. */
    fun read(
        context: Context,
        windowDays: Int,
        nowMilliseconds: Long = System.currentTimeMillis(),
    ): Map<String, Map<String, Map<Long, Int>>> = synchronized(lock) {
        val document = runCatching { readDocument(context) }.getOrElse { JSONObject() }
        val earliestDay = nowMilliseconds / DikcizFrecencyScoring.DAY_MILLISECONDS -
            windowDays
        listOf("search", "notifications").associateWith { kind ->
            val byPackage = document.optJSONObject(kind) ?: JSONObject()
            val packages = mutableMapOf<String, Map<Long, Int>>()
            val iterator = byPackage.keys()
            while (iterator.hasNext()) {
                val packageName = iterator.next()
                val byDay = byPackage.optJSONObject(packageName) ?: continue
                val days = mutableMapOf<Long, Int>()
                val dayIterator = byDay.keys()
                while (dayIterator.hasNext()) {
                    val day = dayIterator.next().toLongOrNull() ?: continue
                    val count = byDay.optInt(day.toString(), 0)
                    if (day >= earliestDay && count > 0) days[day] = count
                }
                if (days.isNotEmpty()) packages[packageName] = days
            }
            packages
        }
    }

    private fun prune(byPackage: JSONObject): JSONObject {
        val earliestDay = System.currentTimeMillis() /
            DikcizFrecencyScoring.DAY_MILLISECONDS -
            DikcizFrecencyConfiguration.MAXIMUM_WINDOW_DAYS
        val pruned = JSONObject()
        val iterator = byPackage.keys()
        var kept = 0
        while (iterator.hasNext() && kept < MAXIMUM_PACKAGES) {
            val packageName = iterator.next()
            val byDay = byPackage.optJSONObject(packageName) ?: continue
            val days = JSONObject()
            val dayIterator = byDay.keys()
            while (dayIterator.hasNext()) {
                val day = dayIterator.next()
                if ((day.toLongOrNull() ?: Long.MIN_VALUE) >= earliestDay) {
                    days.put(day, byDay.optInt(day, 0))
                }
            }
            if (days.length() > 0) {
                pruned.put(packageName, days)
                kept += 1
            }
        }
        return pruned
    }

    private fun readDocument(context: Context): JSONObject {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.isFile || file.length() > MAXIMUM_FILE_BYTES) return JSONObject()
        return runCatching { JSONObject(file.readText()) }.getOrElse { JSONObject() }
    }

    private fun writeDocument(context: Context, document: JSONObject) {
        val file = File(context.filesDir, FILE_NAME)
        val temporary = File(context.filesDir, "$FILE_NAME.tmp")
        temporary.writeText(document.toString())
        if (!temporary.renameTo(file)) {
            file.writeText(document.toString())
            temporary.delete()
        }
    }
}

/**
 * Pure usage-analytics arithmetic (T3 review), separated from the
 * activity so the correctness rules are unit-testable: per-package
 * deduplication, totals over the caller-visible set BEFORE the
 * unusedSince filter, the unused lookback, and day coarsening.
 */
internal object DikcizUsageAnalytics {
    /**
     * Largest accepted unusedSinceDays. The last-used lookback
     * scan is bounded to a year; accepting more (the schema once
     * allowed 3650) silently truncated the lookback to 365 days
     * and reported apps used 400 days ago as never-used for
     * unusedSinceDays above the cap. Validation and the MCP
     * schema cap at this value instead.
     */
    const val MAXIMUM_UNUSED_SINCE_DAYS = 365

    /** How far back last-used must be known to answer unusedSince. */
    fun lookbackDays(windowDays: Int, unusedSinceDays: Int?): Int =
        maxOf(windowDays, unusedSinceDays ?: windowDays)

    /** Day-coarsened timestamp for non-owner projections. */
    fun coarsenToDay(milliseconds: Long): Long =
        milliseconds - milliseconds % DikcizFrecencyScoring.DAY_MILLISECONDS

    /**
     * One row per package. Launchable components of the same
     * package share one usage aggregate; keeping every component
     * double-counted launches/foreground in totals and repeated
     * the same numbers per row. First component (label order)
     * represents the package.
     */
    fun <T> dedupeByPackage(
        items: List<T>,
        packageName: (T) -> String,
    ): List<T> = items.distinctBy(packageName)

    data class Totals(val launches: Int, val foregroundMilliseconds: Long, val appCount: Int)

    /**
     * Totals over [rows] as given. Callers pass the caller-visible
     * (hidden-filtered, package-deduped) set BEFORE any
     * unusedSince/query narrowing, so totals describe the visible
     * universe, not the filtered page; entryCount describes the
     * filtered rows.
     */
    fun <T> totals(
        rows: List<T>,
        launches: (T) -> Int,
        foregroundMilliseconds: (T) -> Long,
    ): Totals = Totals(
        launches = rows.sumOf(launches),
        foregroundMilliseconds = rows.sumOf(foregroundMilliseconds),
        appCount = rows.size,
    )

    /**
     * Unused = never used within the lookback, or last used at
     * least [unusedSinceDays] ago. [lastUsedMilliseconds] must come
     * from a lookback of at least max(window, unusedSinceDays);
     * a window-only last-used makes an app used just outside the
     * window look never-used.
     */
    fun isUnused(
        lastUsedMilliseconds: Long,
        unusedSinceDays: Int,
        nowMilliseconds: Long,
    ): Boolean = lastUsedMilliseconds <= 0L ||
        nowMilliseconds - lastUsedMilliseconds >=
        unusedSinceDays * DikcizFrecencyScoring.DAY_MILLISECONDS

    /**
     * Launch day-buckets attributed by EVENT time, not bucket
     * start: an event after [fromMilliseconds] on the boundary day
     * belongs to this window even though its day bucket starts
     * before it, and an event before the boundary never leaks in
     * from the previous window. Events are (package, timestamp).
     */
    fun launchesByDay(
        events: List<Pair<String, Long>>,
        fromMilliseconds: Long,
        untilMilliseconds: Long,
    ): Map<String, Map<Long, Int>> {
        val result = mutableMapOf<String, MutableMap<Long, Int>>()
        for ((packageName, timestamp) in events) {
            if (timestamp < fromMilliseconds || timestamp >= untilMilliseconds) {
                continue
            }
            val day = timestamp / DikcizFrecencyScoring.DAY_MILLISECONDS
            val days = result.getOrPut(packageName) { mutableMapOf() }
            days[day] = (days[day] ?: 0) + 1
        }
        return result
    }
}

/**
 * Whether any rendered text names a hidden app (package, label or
 * custom placed-widget title needle). Dialog screenshot masking
 * uses this over the dialog view tree: a dialog naming a hidden
 * app is masked whole for actors without hidden authority.
 */
internal fun dikcizTextReferencesHidden(
    texts: List<String>,
    needles: List<String>,
): Boolean = texts.any { text ->
    needles.any { needle -> needle.isNotBlank() && text.contains(needle) }
}

/** Package part of a flattened component, without Android classes. */
internal fun dikcizPackageOfComponent(component: String): String? {
    val separator = component.indexOf('/')
    if (separator <= 0) return null
    return component.substring(0, separator)
}

/**
 * The configured hide list, readable outside the home activity
 * (intent catalogue, state snapshot, notifications). Fail-closed:
 * a failed/unavailable config load returns the last-known list
 * cached from a successful load or published by the home
 * activity, never an empty list that would un-hide everything
 * because storage hiccuped. Only a process that has never seen a
 * config returns empty (no hide list could have been set through
 * this launcher yet in that state).
 */
internal object DikcizHiddenApps {
    @Volatile
    private var lastKnown: Set<String>? = null

    /** Publish the authoritative list whenever config loads/saves. */
    fun remember(hidden: Set<String>) {
        lastKnown = hidden.toSet()
    }

    internal fun lastKnownForTest(): Set<String>? = lastKnown

    internal fun resetForTest() {
        lastKnown = null
    }

    /**
     * Load with an injectable reader so the fail-closed cache rule
     * is unit-testable: success replaces the cache, failure (null)
     * returns the cache.
     */
    internal fun loadWith(reader: () -> Set<String>?): Set<String> {
        val loaded = runCatching(reader).getOrNull()
        if (loaded != null) {
            lastKnown = loaded
            return loaded
        }
        return lastKnown ?: emptySet()
    }

    fun load(context: Context): Set<String> = loadWith {
        val store = HomeConfigStore(context)
        if (!store.hasSharedStorageAccess()) {
            null
        } else {
            store.loadOrCreate().frecency.hiddenPackages
        }
    }

    fun visibleTo(context: Context, actor: DikcizActor?): Set<String> =
        if (DikcizActorPipeline.maySeeHidden(actor)) {
            emptySet()
        } else {
            load(context)
        }
}
