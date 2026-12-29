package org.fossify.home.dikciz

import android.content.Context
import java.io.File
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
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
    /** Two-timescale burst term weight (0.54.0). */
    val burst: Double = DEFAULT_BURST_WEIGHT,
) {
    companion object {
        const val DEFAULT_BURST_WEIGHT = 0.8
    }
}

/**
 * Tuning presets (0.54.0): derive burst cap, hysteresis margin
 * and daily churn budget. A preset never rewrites stored
 * weights/half-life; it is a named stability posture the owner
 * picks explicitly (preview-diff tuning UI / frecencyUpdate).
 */
internal enum class DikcizFrecencyPreset(
    val persistedValue: String,
    val burstCap: Double,
    val hysteresisMargin: Double,
    val churnBudgetPerDay: Int,
) {
    Stable("stable", 0.6, 0.30, 2),
    Balanced("balanced", 1.1, 0.15, 4),
    Reactive("reactive", 1.4, 0.05, 8),
    Project("project", 1.6, 0.10, 6),
    ;

    companion object {
        fun fromPersistedValue(value: String): DikcizFrecencyPreset? =
            entries.firstOrNull { it.persistedValue == value }
    }
}

/**
 * Temporary pin / project-tray entry (0.54.0): ranks after
 * permanent pins until [expiresAtEpochMilliseconds], then is
 * inert (pruned on next config write). [tray] names a project
 * tray grouping several temp pins; it is a label, not a
 * separate surface. Expiry is the point: project apps rise for
 * the project and leave on their own.
 */
/**
 * Launcher-archived app (0.57.0): first-class freeze/archive state
 * beyond the hide list. Archive does not stop or disable
 * another app, so it is honest launcher state:
 * the package leaves every Frecency surface (drawer, search,
 * dock, groups, catalogue, snapshot, notifications, shortcuts)
 * exactly like a hidden app, plus frecency ranking/training, and
 * stays restorable from Settings / appArchive. It does NOT stop
 * the app running, receiving notifications in other launchers, or
 * being launched by explicit component from outside Frecency.
 * [androidArchiveRequested] records that Android's own archive
 * API (API 35+, installer-of-record only) was asked; requested
 * is never presented as verified.
 */
internal data class DikcizArchivedApp(
    val packageName: String,
    val archivedAtEpochMilliseconds: Long,
    val androidArchiveRequested: Boolean = false,
)

internal data class DikcizTempPin(
    val pin: String,
    val expiresAtEpochMilliseconds: Long,
    val tray: String? = null,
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
    /** Launcher-archived apps (0.57.0); see [DikcizArchivedApp]. */
    val archived: List<DikcizArchivedApp> = emptyList(),
    /** Stability posture; Balanced is the shipped default. */
    val preset: DikcizFrecencyPreset = DikcizFrecencyPreset.Balanced,
    /** Temporary pins / project tray, expiry-ordered by config order. */
    val tempPins: List<DikcizTempPin> = emptyList(),
    /** Package -> score multiplier 0..1 (correct-everywhere demote). */
    val demotions: Map<String, Double> = emptyMap(),
    /** Packages never learned from: no event log, no training signals. */
    val dontLearn: List<String> = emptyList(),
    /** Search alias token (lowercase) -> package. */
    val aliases: Map<String, String> = emptyMap(),
    /** Explicit hysteresis margin; null derives from [preset]. */
    val hysteresisMargin: Double? = null,
    /** Explicit daily churn budget; null derives from [preset]. */
    val churnBudgetPerDay: Int? = null,
    /**
     * Next-app suggestion strip (home + drawer zero-query,
     * 0.55.0). Additive and confidence-gated; never auto-launch.
     */
    val suggestionsEnabled: Boolean = true,
    /**
     * Dock pinned anchors + one variable prediction slot with
     * mis-tap guard (0.55.0, frecency dock mode only).
     */
    val dockVariableSlotEnabled: Boolean = true,
    // Tranche D (0.58.0), all opt-in/default-off or empty.
    /** Learn/use charging state as a search context signal. */
    val chargingContext: Boolean = false,
    /** Learn/use connected-Bluetooth bucket as context. */
    val bluetoothContext: Boolean = false,
    /** Show the calendar next-event chip (enrolment-gated). */
    val calendarChip: Boolean = false,
    /** Auto-select a home page on unlock per [unlockPageRules]. */
    val unlockPageAutoSelect: Boolean = false,
    val unlockPageRules: List<DikcizUnlockPageRule> = emptyList(),
    /** Correction/bypass/dwell penalties (default on: pure model). */
    val negativeSignals: Boolean = true,
    val coldStartGrace: Boolean = true,
    val seasonalReactivation: Boolean = true,
    /** Travel/project freeze window; null = not frozen. */
    val freezeStartedAtEpochMilliseconds: Long? = null,
    val freezeUntilEpochMilliseconds: Long? = null,
    val freezeLabel: String? = null,
    /** Package -> owner tags (searchable, tag: filter). */
    val tags: Map<String, List<String>> = emptyMap(),
    /** Package -> owner note (searchable). */
    val notes: Map<String, String> = emptyMap(),
    val smartGroups: List<DikcizSmartGroup> = emptyList(),
    val savedSearches: List<DikcizSavedSearch> = emptyList(),
    /** Query-class provider promotion (tier still dominates). */
    val providerConditionalRanking: Boolean = true,
    /**
     * Static catalog aliases (Tier 2.5, P5b Add 6). Additive
     * and default-on; omitted from serialization when true so
     * downgrade ignores nothing it cannot read. The catalog
     * asset itself is never backed up, only this boolean.
     */
    val catalogAliasesEnabled: Boolean = true,
    /**
     * New-install boost (SURF-CFG): the search sub-score
     * for a freshly installed app and the dynamic
     * Frequent new-install cell. Default on; omitted
     * from serialization when true, so only opting out
     * makes an older strict codec refuse the document.
     */
    val newInstallBoostEnabled: Boolean = true,
    /**
     * App graph in search (AG-W1): learn which apps follow
     * each other from the launcher's own starts. Default
     * off, omitted from serialization while off; turning
     * it on is saved and older strict codecs refuse that
     * config. Turning both graph switches off deletes
     * what was learned.
     */
    val graphSearchEnabled: Boolean = false,
    /**
     * Query memory (AG-W1): remember search picks per
     * typed prefix, hashed under a Keystore-wrapped key.
     * Default off, omitted while off; turning it off
     * deletes the memory and its key. Never backed up.
     */
    val queryPriorEnabled: Boolean = false,
    /**
     * App graph on taskbar/Frequent (AG-W2): graph follow
     * signal replaces today's pair-follow lift on both
     * surfaces. Default off, omitted while off.
     */
    val graphSurfacesEnabled: Boolean = false,
) {
    // Package sets are built once per configuration instance
    // (lazy), not rebuilt on every access: breakdown scoring
    // and the surface gates read them per app per refresh. A
    // configuration is an immutable snapshot — updates go
    // through copy(), which builds fresh sets — so the cached
    // sets are the same values the getters used to rebuild.
    /** Hide list only, without archived apps. */
    val explicitHiddenPackages: Set<String> by lazy {
        hidden.map { frecencyEntryPackage(it) }.toSet()
    }
    val archivedPackages: Set<String> by lazy {
        archived.map { frecencyEntryPackage(it.packageName) }.toSet()
    }
    /**
     * Every package that must leave Frecency surfaces: the hide
     * list plus archived apps. All existing hidden-surface gates
     * therefore cover archive with no per-surface change.
     */
    val hiddenPackages: Set<String> by lazy {
        explicitHiddenPackages + archivedPackages
    }
    val excludedPackages: Set<String> by lazy { exclusions.toSet() }
    val dontLearnPackages: Set<String> by lazy {
        dontLearn.map { frecencyEntryPackage(it) }.toSet()
    }

    // PL-2.6 work copies: a new entry names one copy
    // (serialized target key for work, pkg#u0 for
    // personal). An old bare-package entry still
    // applies to both copies, so nothing appears
    // unasked. Package-level sets above stay package
    // level for redaction/automation privacy.
    fun isHidden(target: AppTargetKey): Boolean =
        hidden.any { frecencyEntryMatches(it, target) } ||
            archived.any {
                frecencyEntryMatches(it.packageName, target)
            }

    fun isExplicitlyHidden(target: AppTargetKey): Boolean =
        hidden.any { frecencyEntryMatches(it, target) }

    fun isArchived(target: AppTargetKey): Boolean =
        archived.any { frecencyEntryMatches(it.packageName, target) }

    fun isDontLearn(target: AppTargetKey): Boolean =
        dontLearn.any { frecencyEntryMatches(it, target) }

    fun demotionFor(target: AppTargetKey): Double =
        demotions[frecencyKeyFor(target)]
            ?: demotions[target.packageName]
            ?: 1.0

    fun burstCap(): Double = preset.burstCap
    fun effectiveHysteresisMargin(): Double =
        hysteresisMargin ?: preset.hysteresisMargin
    fun effectiveChurnBudgetPerDay(): Int =
        churnBudgetPerDay ?: preset.churnBudgetPerDay

    /** Unexpired temp pins in config order at [nowMilliseconds]. */
    fun activeTempPins(nowMilliseconds: Long): List<DikcizTempPin> =
        tempPins.filter { it.expiresAtEpochMilliseconds > nowMilliseconds }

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
        const val MAXIMUM_ARCHIVED = 512
        const val MAXIMUM_TEMP_PINS = 32
        const val MAXIMUM_DEMOTIONS = 256
        const val MAXIMUM_DONT_LEARN = 512
        const val MAXIMUM_ALIASES = 256
        const val MAXIMUM_HYSTERESIS_MARGIN = 2.0
        const val MAXIMUM_CHURN_BUDGET = 32
        const val MAXIMUM_UNLOCK_RULES = 16
        const val MAXIMUM_TAGGED_PACKAGES = 512
        const val MAXIMUM_TAGS_PER_PACKAGE = 16
        const val MAXIMUM_NOTES = 512
        const val MAXIMUM_SMART_GROUPS = 64
        const val MAXIMUM_SAVED_SEARCHES = 64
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
    val burstScore: Double = 0.0,
    val burstCapped: Boolean = false,
    val activeDays: Int = 0,
    val tempPinned: Boolean = false,
    val tempPinIndex: Int? = null,
    val tempPinExpiresAtEpochMilliseconds: Long? = null,
    val demotion: Double = 1.0,
    val dontLearn: Boolean = false,
    val archived: Boolean = false,
    /** Tranche D adjustment multiplier + its why-labels. */
    val adjustment: Double = 1.0,
    val adjustmentLabels: List<String> = emptyList(),
) {
    /**
     * Why-labels (item 5): short human reasons for this rank,
     * strongest first. Explainable everywhere the breakdown is
     * shown; the sheet and MCP share this exact list.
     */
    fun whyLabels(nowMilliseconds: Long): List<String> {
        val labels = mutableListOf<String>()
        if (pinned) labels += "Pinned by you"
        if (tempPinned) {
            val daysLeft = tempPinExpiresAtEpochMilliseconds?.let {
                maxOf(
                    0L,
                    (it - nowMilliseconds) /
                        DikcizFrecencyScoring.DAY_MILLISECONDS,
                )
            }
            labels += if (daysLeft != null) {
                "Project tray, expires in ${daysLeft}d"
            } else {
                "Project tray"
            }
        }
        labels += adjustmentLabels
        if (dontLearn) labels += "Not learned from (your setting)"
        if (demotion < 1.0) labels += "Demoted by you"
        if (boost > 1.0) labels += "Boosted by you"
        if (burstScore > 0.25) labels += "In a recent burst"
        daysSinceLastUsed?.let { days ->
            labels += when {
                days < 1.0 -> "Used today"
                days < 2.0 -> "Used yesterday"
                days < 14.0 -> "Used ${days.toInt()}d ago"
                else -> "Not used in ${days.toInt()}d"
            }
        }
        if (activeDays >= 7) labels += "Active $activeDays days"
        if (searchSelections > 0) labels += "Picked from search"
        if (excluded) labels += "Excluded from frequent surface"
        if (archived) labels += "Archived in Frecency"
        else if (hidden) labels += "Hidden"
        if (labels.isEmpty()) labels += "No usage signal yet"
        return labels
    }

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
            .put("hidden", hidden)
            .put("burstScore",
                if (coarsen) DikcizFrecencyScoring.coarsenScore(burstScore)
                else burstScore)
            .put("burstCapped", burstCapped)
            .put("activeDays", activeDays)
            .put("tempPinned", tempPinned)
            .put("tempPinIndex", tempPinIndex ?: JSONObject.NULL)
            .put("demotion", demotion)
            .put("adjustment",
                if (coarsen) DikcizFrecencyScoring.coarsenScore(adjustment)
                else adjustment)
            .put("archived", archived))
}

/**
 * Value-equal snapshot of per-package search ranking inputs
 * (no lambdas), so a host can push fresh inputs to a search
 * surface and the surface can skip re-rendering when nothing
 * changed. [aliasesByToken] maps a normalized (trimmed,
 * lowercase) owner alias token to the packages it points at.
 * Empty maps leak no usage, alias, or note signal: that is
 * the shape unauthorized / label-only callers must pass.
 */
internal data class DikcizAppSearchInputs(
    val scoresByPackage: Map<String, Double> = emptyMap(),
    val pinIndexByPackage: Map<String, Int> = emptyMap(),
    val contextByPackage: Map<String, Double> = emptyMap(),
    val extraTextByPackage: Map<String, String> = emptyMap(),
    val aliasesByToken: Map<String, Set<String>> = emptyMap(),
    /**
     * Static catalog aliases by base package (Tier 2.5).
     * Public APK constants, not personal data; empty when
     * `catalogAliasesEnabled` is off or the catalog has not
     * loaded yet. Work-profile packages resolve through
     * [catalogAliasesFor] base-package stripping.
     */
    val catalogAliasesByPackage:
        Map<String, List<DikcizCatalogAliasEntry>> = emptyMap(),
    /** New-install decay `[0, 1]` by package (Add 4). */
    val newInstallDecayByPackage: Map<String, Double> = emptyMap(),
    /** App-graph affinity `[0, 1]` by package (Add 3 input). */
    val graphAffinityByPackage: Map<String, Double> = emptyMap(),
    /** Per-query affinity `[0, 1]` by package (Add 3 input). */
    val queryAffinityByPackage: Map<String, Double> = emptyMap(),
) {
    fun aliasPackagesFor(query: String): Set<String> =
        aliasesByToken[query.trim().lowercase()].orEmpty()

    fun catalogAliasesFor(
        packageName: String,
    ): List<DikcizCatalogAliasEntry> =
        catalogAliasesByPackage[
            DikcizAliasCatalog.basePackageName(packageName)
        ].orEmpty()

    companion object {
        val EMPTY = DikcizAppSearchInputs()
    }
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
        adjustment: DikcizSignalAdjustments.Adjustment =
            DikcizSignalAdjustments.Adjustment(),
    ): DikcizFrecencyBreakdown = breakdown(
        label = application.label,
        packageName = application.component.packageName,
        component = application.component.flattenToString(),
        signals = signals,
        configuration = configuration,
        nowMilliseconds = nowMilliseconds,
        adjustment = adjustment,
    )

    fun breakdown(
        label: String,
        packageName: String,
        component: String,
        signals: DikcizAppSignals?,
        configuration: DikcizFrecencyConfiguration,
        nowMilliseconds: Long,
        adjustment: DikcizSignalAdjustments.Adjustment =
            DikcizSignalAdjustments.Adjustment(),
    ): DikcizFrecencyBreakdown {
        val halfLife = configuration.halfLifeDays
        val dontLearn = packageName in configuration.dontLearnPackages
        // Dont-learn zeroes every training signal; pins/boosts
        // (explicit owner choices) still rank the app.
        val effectiveSignals = if (dontLearn) null else signals
        // Day-saturation (item 2): active days, not raw taps.
        // decayedLaunches stays the raw decayed count for
        // explain continuity; freqScore uses the saturated sum.
        val decayedLaunches = effectiveSignals?.let {
            decayedCount(it.launchesByDay, nowMilliseconds, halfLife)
        } ?: 0.0
        // One Double view of the day buckets feeds the
        // saturated sum and the burst term (previously the
        // map was rebuilt three times per app).
        val launchesByDay = effectiveSignals?.launchesByDay
            ?.mapValues { it.value.toDouble() }
        val saturatedLaunches = launchesByDay?.let {
            DikcizFrecencyMath.decayedSaturated(
                it, nowMilliseconds, halfLife,
            )
        } ?: 0.0
        // One burst computation: the capped score is
        // min(cap, uncapped), exactly burstScore's definition,
        // so burstCapped below needs no second decayed pass.
        val burstUncapped = launchesByDay?.let {
            DikcizFrecencyMath.burstScoreUncapped(it, nowMilliseconds)
        } ?: 0.0
        val burst = min(
            configuration.burstCap().coerceAtLeast(0.0), burstUncapped,
        )
        val decayedSearch = effectiveSignals?.let {
            DikcizFrecencyMath.decayedSaturated(
                it.searchSelectionsByDay.mapValues { entry ->
                    entry.value.toDouble()
                },
                nowMilliseconds, halfLife,
            )
        } ?: 0.0
        val decayedNotifications = effectiveSignals?.let {
            decayedCount(it.notificationsByDay, nowMilliseconds, halfLife)
        } ?: 0.0
        val lastUsed = effectiveSignals?.lastUsedMilliseconds ?: 0L
        val daysSince = if (lastUsed > 0L) {
            max(0.0, (nowMilliseconds - lastUsed).toDouble() / DAY_MILLISECONDS)
        } else {
            null
        }
        val foregroundMinutes = (effectiveSignals?.foregroundMilliseconds ?: 0L)
            .coerceAtLeast(0) / 60_000.0
        val freqScore = ln(1.0 + saturatedLaunches)
        val recencyScore = daysSince?.let { decay(it, halfLife) } ?: 0.0
        val fgScore = ln(1.0 + foregroundMinutes)
        val searchScore = ln(1.0 + decayedSearch)
        val notificationScore = ln(1.0 + decayedNotifications)
        val boost = configuration.boosts[packageName] ?: 1.0
        val demotion = configuration.demotions[packageName] ?: 1.0
        val weights = configuration.weights
        val score = (weights.frequency * freqScore +
            weights.recency * recencyScore +
            weights.foreground * fgScore +
            weights.search * searchScore +
            weights.notification * notificationScore +
            weights.burst * burst) * boost * demotion *
            adjustment.multiplier
        val pinIndex = configuration.pins.indexOfFirst { pin ->
            pin == component || pin == packageName
        }.takeIf { it >= 0 }
        val activeTempPins = configuration.activeTempPins(nowMilliseconds)
        val tempPinIndex = activeTempPins.indexOfFirst { tempPin ->
            tempPin.pin == component || tempPin.pin == packageName
        }.takeIf { it >= 0 }
        return DikcizFrecencyBreakdown(
            packageName = packageName,
            label = label,
            component = component,
            score = score,
            launches = effectiveSignals?.launches ?: 0,
            decayedLaunches = decayedLaunches,
            daysSinceLastUsed = daysSince,
            foregroundMinutes = foregroundMinutes,
            searchSelections = effectiveSignals?.searchSelections ?: 0,
            notifications = effectiveSignals?.notifications ?: 0,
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
            burstScore = burst,
            burstCapped = burstUncapped > burst + 1e-9,
            activeDays = effectiveSignals?.activeDays ?: 0,
            tempPinned = tempPinIndex != null,
            tempPinIndex = tempPinIndex,
            tempPinExpiresAtEpochMilliseconds = tempPinIndex?.let {
                activeTempPins[it].expiresAtEpochMilliseconds
            },
            demotion = demotion,
            dontLearn = dontLearn,
            archived = packageName in configuration.archivedPackages,
            adjustment = adjustment.multiplier,
            adjustmentLabels = adjustment.labels,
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
            .thenBy { it.tempPinIndex ?: Int.MAX_VALUE }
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
        .filter {
            it.pinned || it.tempPinned ||
                (usageAvailable && it.score > 0.0)
        }
        .distinctBy { it.packageName }
        .map { it.packageName }

    /**
     * Pure text score for one app (see [DikcizFuzzySearch]):
     * keyboard-aware label/package score with no frecency,
     * context, alias, or extraText input. A non-match scores
     * [Int.MIN_VALUE]; an empty query scores 0 for everything.
     * Ranking (tiers, bounded Tier-2 prior, pin/frecency
     * tiebreaks) lives in [rankSearchBy] / [rankSearchMatchingBy].
     */
    fun searchScore(query: String, label: String, packageName: String): Int =
        DikcizFuzzySearch.appScore(query, label, packageName) ?: Int.MIN_VALUE

    fun rankSearch(
        applications: List<DikcizLaunchableApp>,
        query: String,
        scoresByPackage: Map<String, Double>,
        pinIndexByPackage: Map<String, Int> = emptyMap(),
        contextByPackage: Map<String, Double> = emptyMap(),
        aliasPackages: Set<String> = emptySet(),
    ): List<DikcizLaunchableApp> = rankSearchBy(
        applications, query,
        label = { it.label },
        packageName = { it.component.packageName },
        component = { it.component.flattenToString() },
        score = { scoresByPackage[it.component.packageName] ?: 0.0 },
        pinIndex = { pinIndexByPackage[it.component.packageName] },
        contextMultiplier = {
            contextByPackage[it.component.packageName] ?: 1.0
        },
        aliasMatch = { it.component.packageName in aliasPackages },
    )

    fun <T> rankSearchBy(
        items: List<T>,
        query: String,
        label: (T) -> String,
        packageName: (T) -> String,
        component: (T) -> String,
        score: (T) -> Double,
        pinIndex: (T) -> Int? = { null },
        contextMultiplier: (T) -> Double = { 1.0 },
        aliasMatch: (T) -> Boolean = { false },
        catalogAliases: (T) -> List<DikcizCatalogAliasEntry> =
            { emptyList() },
        newInstallDecay: (T) -> Double = { 0.0 },
        graphAffinity: (T) -> Double = { 0.0 },
        queryAffinity: (T) -> Double = { 0.0 },
    ): List<T> {
        // One prepared query for the whole pass: terms are
        // split once and the DP scratch is reused per item.
        // The alias floor applies here as well as in
        // rankSearchMatchingBy (plan section 6.1D names the
        // latter): rankSearch passes real aliasPackages into
        // this non-filtering ranker, so an alias hit whose
        // label does not fuzzy-match must still sort at
        // Tier 1 / ALIAS_MATCH_SCORE instead of Int.MIN_VALUE
        // last. Callers passing no alias input are unaffected.
        val prepared = DikcizFuzzySearch.PreparedQuery(query)
        val catalogOnly = mutableSetOf<T>()
        val strongLiteral = mutableSetOf<T>()
        return decoratedSort(
            items.map { item ->
                val fuzzy = prepared.appScore(
                    label(item), packageName(item),
                )
                val textScore = catalogAdmittedScore(
                    prepared, item, fuzzy,
                    aliasMatch(item),
                    CatalogCandidateText(
                        label(item), packageName(item), "",
                    ),
                    catalogAliases(item), catalogOnly,
                    strongLiteral,
                ) ?: Int.MIN_VALUE
                item to textScore
            },
            query, label, component, score, pinIndex,
            contextMultiplier, aliasMatch,
            catalogOnlyMatch = { it in catalogOnly },
            strongLiteralMatch = { it in strongLiteral },
            newInstallDecay = newInstallDecay,
            graphAffinity = graphAffinity,
            queryAffinity = queryAffinity,
        ).map { it.item }
    }

    /**
     * Single-pass drawer search: score each application once,
     * drop non-matches, decorated-sort the survivors. A match
     * is exactly a non-null app score, a gated owner
     * tags/notes ([extraTextByPackage]) score, or an owner
     * alias hit, without re-scoring inside every comparison.
     */
    fun rankSearchMatching(
        applications: List<DikcizLaunchableApp>,
        query: String,
        scoresByPackage: Map<String, Double>,
        pinIndexByPackage: Map<String, Int> = emptyMap(),
        contextByPackage: Map<String, Double> = emptyMap(),
        aliasPackages: Set<String> = emptySet(),
        extraTextByPackage: Map<String, String> = emptyMap(),
    ): List<DikcizLaunchableApp> = rankSearchMatchingBy(
        applications, query,
        label = { it.label },
        packageName = { it.component.packageName },
        component = { it.component.flattenToString() },
        score = { scoresByPackage[it.component.packageName] ?: 0.0 },
        pinIndex = { pinIndexByPackage[it.component.packageName] },
        contextMultiplier = {
            contextByPackage[it.component.packageName] ?: 1.0
        },
        aliasMatch = { it.component.packageName in aliasPackages },
        extraText = {
            extraTextByPackage[it.component.packageName].orEmpty()
        },
    )

    /** [rankSearchMatching] over a [DikcizAppSearchInputs] snapshot. */
    fun rankSearchMatching(
        applications: List<DikcizLaunchableApp>,
        query: String,
        inputs: DikcizAppSearchInputs,
    ): List<DikcizLaunchableApp> {
        val aliasPackages = inputs.aliasPackagesFor(query)
        return rankSearchMatchingBy(
            applications, query,
            label = { it.label },
            packageName = { it.component.packageName },
            component = { it.component.flattenToString() },
            score = {
                inputs.scoresByPackage[it.component.packageName] ?: 0.0
            },
            pinIndex = {
                inputs.pinIndexByPackage[it.component.packageName]
            },
            contextMultiplier = {
                inputs.contextByPackage[it.component.packageName] ?: 1.0
            },
            aliasMatch = { it.component.packageName in aliasPackages },
            extraText = {
                inputs.extraTextByPackage[it.component.packageName]
                    .orEmpty()
            },
            catalogAliases = {
                inputs.catalogAliasesFor(it.component.packageName)
            },
            newInstallDecay = {
                inputs.newInstallDecayByPackage[
                    it.component.packageName
                ] ?: 0.0
            },
            graphAffinity = {
                inputs.graphAffinityByPackage[
                    it.component.packageName
                ] ?: 0.0
            },
            queryAffinity = {
                inputs.queryAffinityByPackage[
                    it.component.packageName
                ] ?: 0.0
            },
        )
    }

    fun <T> rankSearchMatchingBy(
        items: List<T>,
        query: String,
        label: (T) -> String,
        packageName: (T) -> String,
        component: (T) -> String,
        score: (T) -> Double,
        pinIndex: (T) -> Int? = { null },
        contextMultiplier: (T) -> Double = { 1.0 },
        aliasMatch: (T) -> Boolean = { false },
        extraText: (T) -> String = { "" },
        catalogAliases: (T) -> List<DikcizCatalogAliasEntry> =
            { emptyList() },
        newInstallDecay: (T) -> Double = { 0.0 },
        graphAffinity: (T) -> Double = { 0.0 },
        queryAffinity: (T) -> Double = { 0.0 },
    ): List<T> {
        // One prepared query for the whole pass: terms are
        // split once and the DP scratch is reused per item.
        val prepared = DikcizFuzzySearch.PreparedQuery(query)
        val catalogOnly = mutableSetOf<T>()
        val strongLiteral = mutableSetOf<T>()
        return decoratedSort(
            items.mapNotNull { item ->
                // Owner tags/notes compete with the label/package
                // score at their handicap, gated by the query's
                // minimum score, instead of only filling in when
                // the label does not match at all. Alias matches
                // are admitted even when nothing fuzzy-matches
                // the alias token, and floor whichever score won.
                // Catalog aliases (Tier 2.5) are consulted when
                // no strong literal channel and no owner alias
                // matched; see catalogAdmittedScore.
                val fuzzy = maxOfNullable(
                    prepared.appScore(label(item), packageName(item)),
                    extraText(item).takeIf { it.isNotBlank() }
                        ?.let { text -> prepared.extraTextScore(text) },
                )
                val textScore = catalogAdmittedScore(
                    prepared, item, fuzzy,
                    aliasMatch(item),
                    CatalogCandidateText(
                        label(item), packageName(item),
                        extraText(item),
                    ),
                    catalogAliases(item), catalogOnly,
                    strongLiteral,
                )
                textScore?.let { item to it }
            },
            query, label, component, score, pinIndex,
            contextMultiplier, aliasMatch,
            catalogOnlyMatch = { it in catalogOnly },
            strongLiteralMatch = { it in strongLiteral },
            newInstallDecay = newInstallDecay,
            graphAffinity = graphAffinity,
            queryAffinity = queryAffinity,
        ).map { it.item }
    }

    /**
     * Diagnostic counterpart of the [DikcizAppSearchInputs]
     * [rankSearchMatching] overload: the matched applications
     * in exactly that ranking order, each with its score
     * breakdown (text components from
     * [DikcizFuzzySearch.explainApp], ranking priors filled in
     * here). Invariant per row:
     * `text.textScore + ranking.priorBonus ==
     * effectiveSearchScore`. An empty query matches everything
     * at text score 0 with no prior, preserving pure
     * pin/frecency order. Cold path; the hot path returns
     * primitive scores.
     */
    fun explainSearchMatching(
        applications: List<DikcizLaunchableApp>,
        query: String,
        inputs: DikcizAppSearchInputs = DikcizAppSearchInputs.EMPTY,
    ): List<Pair<DikcizLaunchableApp, DikcizSearchScoreBreakdown>> {
        val aliasPackages = inputs.aliasPackagesFor(query)
        return explainSearchMatchingBy(
            applications, query,
            label = { it.label },
            packageName = { it.component.packageName },
            component = { it.component.flattenToString() },
            score = {
                inputs.scoresByPackage[it.component.packageName]
                    ?: 0.0
            },
            pinIndex = {
                inputs.pinIndexByPackage[it.component.packageName]
            },
            contextMultiplier = {
                inputs.contextByPackage[it.component.packageName]
                    ?: 1.0
            },
            aliasMatch = {
                it.component.packageName in aliasPackages
            },
            extraText = {
                inputs.extraTextByPackage[it.component.packageName]
                    .orEmpty()
            },
            catalogAliases = {
                inputs.catalogAliasesFor(it.component.packageName)
            },
            newInstallDecay = {
                inputs.newInstallDecayByPackage[
                    it.component.packageName
                ] ?: 0.0
            },
            graphAffinity = {
                inputs.graphAffinityByPackage[
                    it.component.packageName
                ] ?: 0.0
            },
            queryAffinity = {
                inputs.queryAffinityByPackage[
                    it.component.packageName
                ] ?: 0.0
            },
        )
    }

    /**
     * Generic [explainSearchMatching]: matched items in
     * exactly [rankSearchMatchingBy] order with breakdowns.
     * The eval harness ranks through this so its measured
     * order and priors are production values, not a replica.
     */
    fun <T> explainSearchMatchingBy(
        items: List<T>,
        query: String,
        label: (T) -> String,
        packageName: (T) -> String,
        component: (T) -> String,
        score: (T) -> Double,
        pinIndex: (T) -> Int? = { null },
        contextMultiplier: (T) -> Double = { 1.0 },
        aliasMatch: (T) -> Boolean = { false },
        extraText: (T) -> String = { "" },
        catalogAliases: (T) -> List<DikcizCatalogAliasEntry> =
            { emptyList() },
        newInstallDecay: (T) -> Double = { 0.0 },
        graphAffinity: (T) -> Double = { 0.0 },
        queryAffinity: (T) -> Double = { 0.0 },
    ): List<Pair<T, DikcizSearchScoreBreakdown>> {
        val prepared = DikcizFuzzySearch.PreparedQuery(query)
        val explained = items.mapNotNull { item ->
            val breakdown = prepared.explainApp(
                label(item),
                packageName(item),
                extraText(item),
                aliasMatch(item),
                catalogAliases(item),
            )
            if (breakdown.matched) item to breakdown else null
        }
        return decoratedSort(
            explained.map { (item, breakdown) ->
                (item to breakdown) to breakdown.text.textScore
            },
            query,
            label = { label(it.first) },
            component = { component(it.first) },
            score = { score(it.first) },
            pinIndex = { pinIndex(it.first) },
            contextMultiplier = { contextMultiplier(it.first) },
            aliasMatch = { aliasMatch(it.first) },
            catalogOnlyMatch = {
                it.second.channel ==
                    DikcizMatchChannel.CATALOG_ALIAS
            },
            strongLiteralMatch = {
                prepared.isStrongLiteral(
                    it.second.channel,
                    it.second.text.textScore,
                )
            },
            newInstallDecay = { newInstallDecay(it.first) },
            graphAffinity = { graphAffinity(it.first) },
            queryAffinity = { queryAffinity(it.first) },
        ).map { decorated ->
            val (item, breakdown) = decorated.item
            item to breakdown.copy(
                ranking = decorated.ranking,
                effectiveSearchScore = decorated.effectiveSearchScore,
            )
        }
    }

    /** Fuzzy score granted to an alias-only match. */
    const val ALIAS_MATCH_SCORE = 48

    /** Cap on the Tier-2 frecency prior (raw frecency, log-scaled). */
    const val MAX_FRECENCY_BONUS = 8

    /**
     * Cap on the combined Tier-2/2.5 prior (frecency +
     * context + graph + per-query + new-install, 2-slope
     * saturated). Bounded below one matched character (16)
     * and below a keyboard substitution penalty (14+), so
     * usage can only resolve close races, never bury a
     * better match: `min(12, ...) < 14` is invariant.
     */
    const val MAX_PRIOR_BONUS = 12

    /** Sub-score caps: graph 6, per-query 5, new-install 4. */
    const val MAX_GRAPH_BONUS = 6
    const val MAX_QUERY_BONUS = 5

    /**
     * Unified prior combiner (E6 G-2): piecewise-linear
     * 2-slope saturation over the raw sub-score sum `R`.
     * Bit-identical to the shipped frecency+context prior
     * for `R <= 8`; `9 <= R <= 15` compresses by 1..3 points
     * to reserve headroom so a live graph/per-query signal
     * still discriminates between two heavy apps
     * (`R=12 -> 9` vs `R=22 -> 12`); maxed priors (`R=30`)
     * saturate at exactly [MAX_PRIOR_BONUS]. Tiers 0 and 1
     * always get 0.
     */
    fun priorBonusFor(tier: Int, rawPriorSum: Int): Int = when {
        tier !in 2..DikcizRankingComponents.TIER_CATALOG_ALIAS -> 0
        rawPriorSum <= 8 -> max(0, rawPriorSum)
        else -> min(
            MAX_PRIOR_BONUS,
            8 + (rawPriorSum - 8) / 3,
        )
    }

    /**
     * Tier 2.5 admission shared by the hot rankers, mirroring
     * [DikcizFuzzySearch.PreparedQuery.explainApp]: owner
     * alias and strong literal matches keep their literal
     * score; a weak literal (or a miss) with a catalog hit
     * is admitted via the catalog at Tier 3. Records the
     * catalog/strong classification for [decoratedSort]'s
     * order class. The channel-detail strength recompute
     * runs only in the ambiguous score band.
     */
    private data class CatalogCandidateText(
        val label: String,
        val packageName: String,
        val extraText: String,
    )

    private fun <T> catalogAdmittedScore(
        prepared: DikcizFuzzySearch.PreparedQuery,
        item: T,
        fuzzy: Int?,
        aliasMatched: Boolean,
        text: CatalogCandidateText,
        aliases: List<DikcizCatalogAliasEntry>,
        catalogOnly: MutableSet<T>,
        strongLiteral: MutableSet<T>,
    ): Int? {
        val floored = aliasFlooredScore(
            fuzzy, aliasMatched, prepared.isEmpty,
        )
        if (prepared.isEmpty || aliasMatched) return floored
        val strong = fuzzy != null && (
            fuzzy >= DikcizFuzzySearch.STRONG_LITERAL_MIN_SCORE ||
                (fuzzy >= DikcizFuzzySearch.WINDOW_STRONG_MIN_SCORE &&
                    prepared.isStrongLiteral(
                        text.label, text.packageName,
                        text.extraText,
                    ))
            )
        if (strong) {
            strongLiteral += item
            return floored
        }
        val catalog = prepared.catalogAliasScore(aliases)
        if (catalog != null) {
            catalogOnly += item
            return catalog.score
        }
        return floored
    }

    /**
     * Alias monotonicity: an owner alias hit floors whichever
     * text score won (label, package, or extraText) at
     * [ALIAS_MATCH_SCORE], and admits the item when nothing
     * fuzzy-matched. An empty query is untouched (text score
     * 0, pure pin/frecency order).
     */
    private fun aliasFlooredScore(
        fuzzy: Int?,
        aliasMatch: Boolean,
        queryIsEmpty: Boolean,
    ): Int? = when {
        queryIsEmpty -> fuzzy
        aliasMatch -> maxOf(fuzzy ?: ALIAS_MATCH_SCORE, ALIAS_MATCH_SCORE)
        else -> fuzzy
    }

    private fun maxOfNullable(first: Int?, second: Int?): Int? = when {
        first == null -> second
        second == null -> first
        else -> maxOf(first, second)
    }

    /** One item with every ranking key computed exactly once. */
    private class Decorated<T>(
        val orderClass: Int,
        val item: T,
        val effectiveSearchScore: Int,
        val label: String,
        val component: String,
        val ranking: DikcizRankingComponents,
    )

    /**
     * Decorated sort: every ranking key is computed once per
     * item instead of inside the comparator, where the fuzzy
     * score (a DP over label and package) ran O(n log n) times
     * per keystroke. Key order is the ranking contract: tier
     * (0 exact label, 1 label prefix or owner alias, 2 literal
     * fuzzy, 3 catalog alias / Tier 2.5), effective search
     * score (text score plus the bounded prior), pin index,
     * effective frecency, label, component. Order class
     * compares strictly before score: exact (0), prefix or
     * user alias (1), strong literal fuzzy (2), catalog
     * alias Tier 2.5 (3), weak literal fuzzy (4) — so a
     * catalog alias with maxed priors can never outrank a
     * strong literal match (cap-10) or a user alias, while
     * weak subsequence crowding cannot bury it either.
     *
     * The prior is additive and single-counted across five
     * sub-scores (frecency on raw frecency, context on the
     * clamped multiplier, graph/per-query/new-install on
     * `[0, 1]` affinities), combined by [priorBonusFor].
     * Tiers 0 and 1 get no prior, so exact and prefix matches
     * are never reordered by usage; an empty query (Tier 2,
     * text score 0) also gets no prior, preserving pure
     * pin/frecency order on unfiltered views.
     */
    private fun <T> decoratedSort(
        scored: List<Pair<T, Int>>,
        query: String,
        label: (T) -> String,
        component: (T) -> String,
        score: (T) -> Double,
        pinIndex: (T) -> Int?,
        contextMultiplier: (T) -> Double,
        aliasMatch: (T) -> Boolean,
        catalogOnlyMatch: (T) -> Boolean = { false },
        strongLiteralMatch: (T) -> Boolean = { false },
        newInstallDecay: (T) -> Double = { 0.0 },
        graphAffinity: (T) -> Double = { 0.0 },
        queryAffinity: (T) -> Double = { 0.0 },
    ): List<Decorated<T>> {
        val normalizedQuery = query.trim().lowercase()
        return scored.map { (item, textScore) ->
            val itemLabel = label(item)
            val tier = when {
                normalizedQuery.isEmpty() -> 2
                itemLabel.equals(normalizedQuery, ignoreCase = true) -> 0
                itemLabel.startsWith(normalizedQuery, ignoreCase = true) -> 1
                aliasMatch(item) -> 1
                catalogOnlyMatch(item) ->
                    DikcizRankingComponents.TIER_CATALOG_ALIAS
                else -> 2
            }
            val rawFrecency = score(item)
            val context = contextMultiplier(item).coerceIn(
                1.0, DikcizFrecencyMath.MAXIMUM_CONTEXT_MULTIPLIER,
            )
            val graph = graphAffinity(item).coerceIn(0.0, 1.0)
            val queryAff = queryAffinity(item).coerceIn(0.0, 1.0)
            val newDecay = newInstallDecay(item).coerceIn(0.0, 1.0)
            val priorApplies = tier in
                2..DikcizRankingComponents.TIER_CATALOG_ALIAS &&
                normalizedQuery.isNotEmpty()
            val frecencyBonus = if (priorApplies) {
                min(
                    MAX_FRECENCY_BONUS,
                    kotlin.math.round(
                        2.0 * ln(1.0 + max(0.0, rawFrecency)),
                    ).toInt(),
                )
            } else {
                0
            }
            // Applies even at zero frecency: context prediction
            // is a prior in its own right, not a multiplier on
            // the frecency bonus.
            val contextBonus = if (priorApplies) {
                kotlin.math.round(10.0 * ln(context)).toInt()
            } else {
                0
            }
            val graphBonus = if (priorApplies) {
                min(
                    MAX_GRAPH_BONUS,
                    kotlin.math.round(MAX_GRAPH_BONUS * graph)
                        .toInt(),
                )
            } else {
                0
            }
            val queryBonus = if (priorApplies) {
                min(
                    MAX_QUERY_BONUS,
                    kotlin.math.round(MAX_QUERY_BONUS * queryAff)
                        .toInt(),
                )
            } else {
                0
            }
            val newInstallBonus = if (priorApplies) {
                DikcizNewInstallTracker.searchBonus(newDecay)
            } else {
                0
            }
            val rawPriorSum = frecencyBonus + contextBonus +
                graphBonus + queryBonus + newInstallBonus
            val priorBonus = if (priorApplies) {
                priorBonusFor(tier, rawPriorSum)
            } else {
                0
            }
            Decorated(
                orderClass = when {
                    normalizedQuery.isEmpty() -> 2
                    tier == 0 -> 0
                    tier == 1 -> 1
                    tier == DikcizRankingComponents
                        .TIER_CATALOG_ALIAS -> 3
                    strongLiteralMatch(item) -> 2
                    else -> 4
                },
                item = item,
                effectiveSearchScore = textScore + priorBonus,
                label = itemLabel,
                component = component(item),
                ranking = DikcizRankingComponents(
                    tier = tier,
                    frecencyBonus = frecencyBonus,
                    contextBonus = contextBonus,
                    priorBonus = priorBonus,
                    pinIndex = pinIndex(item),
                    // Saturation tiebreak: live signals keep
                    // discriminating when both apps cap at 12.
                    effectiveFrecency = rawFrecency * context *
                        (1.0 + 0.25 * graph + 0.20 * queryAff +
                            0.10 * newDecay),
                    graphBonus = graphBonus,
                    queryBonus = queryBonus,
                    newInstallBonus = newInstallBonus,
                    rawPriorSum = rawPriorSum,
                ),
            )
        }.sortedWith(
            compareBy<Decorated<T>> { it.orderClass }
                .thenByDescending { it.effectiveSearchScore }
                .thenBy { it.ranking.pinIndex ?: Int.MAX_VALUE }
                .thenByDescending { it.ranking.effectiveFrecency }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.label }
                .thenBy { it.component },
        )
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
    private const val ARCHIVED_KEY = "archived"
    private const val PRESET_KEY = "preset"
    private const val TEMP_PINS_KEY = "tempPins"
    private const val DEMOTIONS_KEY = "demotions"
    private const val DONT_LEARN_KEY = "dontLearn"
    private const val ALIASES_KEY = "aliases"
    private const val HYSTERESIS_KEY = "hysteresisMargin"
    private const val CHURN_KEY = "churnBudgetPerDay"
    private const val SUGGESTIONS_KEY = "suggestionsEnabled"
    private const val DOCK_VARIABLE_SLOT_KEY = "dockVariableSlotEnabled"
    // Tranche D keys, omitted when default/empty (downgrade rule).
    private const val CHARGING_CONTEXT_KEY = "chargingContext"
    private const val BLUETOOTH_CONTEXT_KEY = "bluetoothContext"
    private const val CALENDAR_CHIP_KEY = "calendarChip"
    private const val UNLOCK_AUTO_KEY = "unlockPageAutoSelect"
    private const val UNLOCK_RULES_KEY = "unlockPageRules"
    private const val NEGATIVE_SIGNALS_KEY = "negativeSignals"
    private const val COLD_START_KEY = "coldStartGrace"
    private const val SEASONAL_KEY = "seasonalReactivation"
    private const val FREEZE_START_KEY = "freezeStartedAtEpochMilliseconds"
    private const val FREEZE_UNTIL_KEY = "freezeUntilEpochMilliseconds"
    private const val FREEZE_LABEL_KEY = "freezeLabel"
    private const val TAGS_KEY = "tags"
    private const val NOTES_KEY = "notes"
    private const val SMART_GROUPS_KEY = "smartGroups"
    private const val SAVED_SEARCHES_KEY = "savedSearches"
    private const val PROVIDER_RANKING_KEY = "providerConditionalRanking"
    private const val CATALOG_ALIASES_KEY = "catalogAliasesEnabled"
    private const val NEW_INSTALL_BOOST_KEY =
        "newInstallBoostEnabled"
    private const val GRAPH_SEARCH_KEY = "graphSearchEnabled"
    private const val QUERY_PRIOR_KEY = "queryPriorEnabled"
    private const val GRAPH_SURFACES_KEY =
        "graphSurfacesEnabled"
    private const val VERSION = 1
    private const val MAXIMUM_PACKAGE_CHARACTERS = 256
    private const val MAXIMUM_COMPONENT_CHARACTERS = 512
    private val KEYS = setOf(
        VERSION_KEY, WEIGHTS_KEY, HALF_LIFE_KEY, WINDOW_KEY,
        PINS_KEY, BOOSTS_KEY, EXCLUSIONS_KEY, HIDDEN_KEY, ARCHIVED_KEY,
        PRESET_KEY, TEMP_PINS_KEY, DEMOTIONS_KEY, DONT_LEARN_KEY,
        ALIASES_KEY, HYSTERESIS_KEY, CHURN_KEY,
        SUGGESTIONS_KEY, DOCK_VARIABLE_SLOT_KEY,
        CHARGING_CONTEXT_KEY, BLUETOOTH_CONTEXT_KEY,
        CALENDAR_CHIP_KEY, UNLOCK_AUTO_KEY, UNLOCK_RULES_KEY,
        NEGATIVE_SIGNALS_KEY, COLD_START_KEY, SEASONAL_KEY,
        FREEZE_START_KEY, FREEZE_UNTIL_KEY, FREEZE_LABEL_KEY,
        TAGS_KEY, NOTES_KEY, SMART_GROUPS_KEY, SAVED_SEARCHES_KEY,
        PROVIDER_RANKING_KEY, CATALOG_ALIASES_KEY,
        NEW_INSTALL_BOOST_KEY, GRAPH_SEARCH_KEY,
        QUERY_PRIOR_KEY, GRAPH_SURFACES_KEY,
    )
    /** The keys `frecencyUpdate` can patch (D29-12 parity table). */
    val PATCH_KEYS: Set<String> = KEYS - VERSION_KEY
    // Internal so RankingSettingsTest can pin 6/6 parity (D30-5).
    val WEIGHT_KEYS = setOf(
        "frequency", "recency", "foreground", "search", "notification",
        "burst",
    )

    fun parseOptional(launcher: JSONObject, context: String): DikcizFrecencyConfiguration {
        if (!launcher.has(FRECENCY_KEY)) return DikcizFrecencyConfiguration()
        val frecencyContext = "$context.$FRECENCY_KEY"
        val document = launcher.opt(FRECENCY_KEY) as? JSONObject
            ?: throw HomeConfigException("$frecencyContext must be an object")
        return parse(document, frecencyContext)
    }

    /**
     * Privacy-safe fallback for a corrupt `launcher.frecency`
     * namespace (P1.5 RB1). Real serialized keys are `hidden`
     * (string list) and `archived` (object list); the derived
     * `hiddenPackages`/`archivedPackages` properties are never
     * persisted. Corrupt `hidden` OR corrupt `archived` fails
     * closed (null -> last-good) so hidden/archived apps never
     * silently resurface. Everything else fails open, carrying
     * best-effort valid `exclusions`/`dontLearn`. Duplicates are
     * deduplicated rather than failing closed.
     */
    fun extractPrivacyPreservingFallback(
        rawJson: JSONObject,
    ): DikcizFrecencyConfiguration? {
        val context = "launcher.frecency"
        fun packageList(key: String, maximum: Int): List<String>? {
            if (!rawJson.has(key)) return emptyList()
            val array = rawJson.opt(key) as? JSONArray ?: return null
            if (array.length() > maximum) return null
            val values = mutableListOf<String>()
            for (index in 0 until array.length()) {
                val value = array.opt(index) as? String ?: return null
                if (!isValidPin(value)) return null
                if (value !in values) values += value
            }
            return values
        }
        val hidden = packageList(
            HIDDEN_KEY,
            DikcizFrecencyConfiguration.MAXIMUM_HIDDEN,
        ) ?: return null
        val archived = try {
            parseArchived(rawJson, context)
        // detekt: corrupt archived fails closed via null fallback
        } catch (_: HomeConfigException) {
            return null
        }
        if (archived.any { !isValidPin(it.packageName) }) return null
        val fallback = DikcizFrecencyConfiguration(
            hidden = hidden,
            archived = archived.distinctBy { it.packageName },
            exclusions = packageList(
                EXCLUSIONS_KEY,
                DikcizFrecencyConfiguration.MAXIMUM_EXCLUSIONS,
            ).orEmpty(),
            dontLearn = packageList(
                DONT_LEARN_KEY,
                DikcizFrecencyConfiguration.MAXIMUM_DONT_LEARN,
            ).orEmpty(),
        )
        return try {
            validate(fallback, context)
            fallback
        // detekt: invalid privacy fallback fails closed via null
        } catch (_: HomeConfigException) {
            null
        }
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
            archived = parseArchived(document, context),
            preset = parsePreset(document, context, defaults.preset),
            tempPins = parseTempPins(document, context),
            demotions = parseDemotions(document, context),
            dontLearn = optionalStringList(
                document, DONT_LEARN_KEY, context,
                DikcizFrecencyConfiguration.MAXIMUM_DONT_LEARN,
            ) { isValidPackage(it) },
            aliases = parseAliases(document, context),
            hysteresisMargin = optionalNullableNumber(
                document, HYSTERESIS_KEY, context,
            ),
            churnBudgetPerDay = optionalNullableInt(
                document, CHURN_KEY, context,
            ),
            suggestionsEnabled = optionalBoolean(
                document, SUGGESTIONS_KEY, context,
                defaults.suggestionsEnabled,
            ),
            dockVariableSlotEnabled = optionalBoolean(
                document, DOCK_VARIABLE_SLOT_KEY, context,
                defaults.dockVariableSlotEnabled,
            ),
            chargingContext = optionalBoolean(
                document, CHARGING_CONTEXT_KEY, context, false,
            ),
            bluetoothContext = optionalBoolean(
                document, BLUETOOTH_CONTEXT_KEY, context, false,
            ),
            calendarChip = optionalBoolean(
                document, CALENDAR_CHIP_KEY, context, false,
            ),
            unlockPageAutoSelect = optionalBoolean(
                document, UNLOCK_AUTO_KEY, context, false,
            ),
            unlockPageRules = parseUnlockRules(document, context),
            negativeSignals = optionalBoolean(
                document, NEGATIVE_SIGNALS_KEY, context, true,
            ),
            coldStartGrace = optionalBoolean(
                document, COLD_START_KEY, context, true,
            ),
            seasonalReactivation = optionalBoolean(
                document, SEASONAL_KEY, context, true,
            ),
            freezeStartedAtEpochMilliseconds = optionalNullableLong(
                document, FREEZE_START_KEY, context,
            ),
            freezeUntilEpochMilliseconds = optionalNullableLong(
                document, FREEZE_UNTIL_KEY, context,
            ),
            freezeLabel = optionalNullableString(
                document, FREEZE_LABEL_KEY, context,
            ),
            tags = parseTags(document, context),
            notes = parseNotes(document, context),
            smartGroups = parseNamedQueries(
                document, SMART_GROUPS_KEY, context,
                DikcizFrecencyConfiguration.MAXIMUM_SMART_GROUPS,
            ).map { DikcizSmartGroup(it.first, it.second) },
            savedSearches = parseNamedQueries(
                document, SAVED_SEARCHES_KEY, context,
                DikcizFrecencyConfiguration.MAXIMUM_SAVED_SEARCHES,
            ).map { DikcizSavedSearch(it.first, it.second) },
            providerConditionalRanking = optionalBoolean(
                document, PROVIDER_RANKING_KEY, context, true,
            ),
            catalogAliasesEnabled = optionalBoolean(
                document, CATALOG_ALIASES_KEY, context, true,
            ),
            newInstallBoostEnabled = optionalBoolean(
                document, NEW_INSTALL_BOOST_KEY, context, true,
            ),
            graphSearchEnabled = optionalBoolean(
                document, GRAPH_SEARCH_KEY, context, false,
            ),
            queryPriorEnabled = optionalBoolean(
                document, QUERY_PRIOR_KEY, context, false,
            ),
            graphSurfacesEnabled = optionalBoolean(
                document, GRAPH_SURFACES_KEY, context, false,
            ),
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
        requireOnlyKeys(patch, PATCH_KEYS, context)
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
            archived = if (patch.has(ARCHIVED_KEY)) {
                parseArchived(patch, context)
            } else {
                current.archived
            },
            preset = parsePreset(patch, context, current.preset),
            tempPins = if (patch.has(TEMP_PINS_KEY)) {
                parseTempPins(patch, context)
            } else {
                current.tempPins
            },
            demotions = if (patch.has(DEMOTIONS_KEY)) {
                parseDemotions(patch, context)
            } else {
                current.demotions
            },
            dontLearn = if (patch.has(DONT_LEARN_KEY)) {
                optionalStringList(
                    patch, DONT_LEARN_KEY, context,
                    DikcizFrecencyConfiguration.MAXIMUM_DONT_LEARN,
                ) { isValidPackage(it) }
            } else {
                current.dontLearn
            },
            aliases = if (patch.has(ALIASES_KEY)) {
                parseAliases(patch, context)
            } else {
                current.aliases
            },
            hysteresisMargin = if (patch.has(HYSTERESIS_KEY)) {
                optionalNullableNumber(patch, HYSTERESIS_KEY, context)
            } else {
                current.hysteresisMargin
            },
            churnBudgetPerDay = if (patch.has(CHURN_KEY)) {
                optionalNullableInt(patch, CHURN_KEY, context)
            } else {
                current.churnBudgetPerDay
            },
            suggestionsEnabled = optionalBoolean(
                patch, SUGGESTIONS_KEY, context,
                current.suggestionsEnabled,
            ),
            dockVariableSlotEnabled = optionalBoolean(
                patch, DOCK_VARIABLE_SLOT_KEY, context,
                current.dockVariableSlotEnabled,
            ),
            chargingContext = optionalBoolean(
                patch, CHARGING_CONTEXT_KEY, context,
                current.chargingContext,
            ),
            bluetoothContext = optionalBoolean(
                patch, BLUETOOTH_CONTEXT_KEY, context,
                current.bluetoothContext,
            ),
            calendarChip = optionalBoolean(
                patch, CALENDAR_CHIP_KEY, context, current.calendarChip,
            ),
            unlockPageAutoSelect = optionalBoolean(
                patch, UNLOCK_AUTO_KEY, context,
                current.unlockPageAutoSelect,
            ),
            unlockPageRules = if (patch.has(UNLOCK_RULES_KEY)) {
                parseUnlockRules(patch, context)
            } else {
                current.unlockPageRules
            },
            negativeSignals = optionalBoolean(
                patch, NEGATIVE_SIGNALS_KEY, context,
                current.negativeSignals,
            ),
            coldStartGrace = optionalBoolean(
                patch, COLD_START_KEY, context, current.coldStartGrace,
            ),
            seasonalReactivation = optionalBoolean(
                patch, SEASONAL_KEY, context,
                current.seasonalReactivation,
            ),
            freezeStartedAtEpochMilliseconds =
                if (patch.has(FREEZE_START_KEY)) {
                    optionalNullableLong(patch, FREEZE_START_KEY, context)
                } else {
                    current.freezeStartedAtEpochMilliseconds
                },
            freezeUntilEpochMilliseconds =
                if (patch.has(FREEZE_UNTIL_KEY)) {
                    optionalNullableLong(patch, FREEZE_UNTIL_KEY, context)
                } else {
                    current.freezeUntilEpochMilliseconds
                },
            freezeLabel = if (patch.has(FREEZE_LABEL_KEY)) {
                optionalNullableString(patch, FREEZE_LABEL_KEY, context)
            } else {
                current.freezeLabel
            },
            tags = if (patch.has(TAGS_KEY)) {
                parseTags(patch, context)
            } else {
                current.tags
            },
            notes = if (patch.has(NOTES_KEY)) {
                parseNotes(patch, context)
            } else {
                current.notes
            },
            smartGroups = if (patch.has(SMART_GROUPS_KEY)) {
                parseNamedQueries(
                    patch, SMART_GROUPS_KEY, context,
                    DikcizFrecencyConfiguration.MAXIMUM_SMART_GROUPS,
                ).map { DikcizSmartGroup(it.first, it.second) }
            } else {
                current.smartGroups
            },
            savedSearches = if (patch.has(SAVED_SEARCHES_KEY)) {
                parseNamedQueries(
                    patch, SAVED_SEARCHES_KEY, context,
                    DikcizFrecencyConfiguration.MAXIMUM_SAVED_SEARCHES,
                ).map { DikcizSavedSearch(it.first, it.second) }
            } else {
                current.savedSearches
            },
            providerConditionalRanking = optionalBoolean(
                patch, PROVIDER_RANKING_KEY, context,
                current.providerConditionalRanking,
            ),
            catalogAliasesEnabled = optionalBoolean(
                patch, CATALOG_ALIASES_KEY, context,
                current.catalogAliasesEnabled,
            ),
            newInstallBoostEnabled = optionalBoolean(
                patch, NEW_INSTALL_BOOST_KEY, context,
                current.newInstallBoostEnabled,
            ),
            graphSearchEnabled = optionalBoolean(
                patch, GRAPH_SEARCH_KEY, context,
                current.graphSearchEnabled,
            ),
            queryPriorEnabled = optionalBoolean(
                patch, QUERY_PRIOR_KEY, context,
                current.queryPriorEnabled,
            ),
            graphSurfacesEnabled = optionalBoolean(
                patch, GRAPH_SURFACES_KEY, context,
                current.graphSurfacesEnabled,
            ),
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
            "burst" to weights.burst,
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
            DikcizFrecencyConfiguration.MAXIMUM_HIDDEN) { isValidPin(it) }
        if (configuration.archived.size >
            DikcizFrecencyConfiguration.MAXIMUM_ARCHIVED
        ) {
            throw HomeConfigException(
                "$context.$ARCHIVED_KEY must contain at most " +
                    "${DikcizFrecencyConfiguration.MAXIMUM_ARCHIVED} entries",
            )
        }
        for (entry in configuration.archived) {
            if (!isValidPin(entry.packageName) ||
                entry.archivedAtEpochMilliseconds <= 0L
            ) {
                throw HomeConfigException(
                    "$context.$ARCHIVED_KEY entries must be " +
                        "{packageName, archivedAtEpochMilliseconds, " +
                        "androidArchiveRequested?}",
                )
            }
        }
        if (configuration.archived.map { it.packageName }.distinct().size !=
            configuration.archived.size
        ) {
            throw HomeConfigException(
                "$context.$ARCHIVED_KEY must not contain duplicates",
            )
        }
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
        if (configuration.tempPins.size >
            DikcizFrecencyConfiguration.MAXIMUM_TEMP_PINS
        ) {
            throw HomeConfigException(
                "$context.$TEMP_PINS_KEY must contain at most " +
                    "${DikcizFrecencyConfiguration.MAXIMUM_TEMP_PINS} entries",
            )
        }
        for (tempPin in configuration.tempPins) {
            if (!isValidPin(tempPin.pin) ||
                tempPin.expiresAtEpochMilliseconds <= 0L ||
                (tempPin.tray != null &&
                    (tempPin.tray.isBlank() || tempPin.tray.length > 64))
            ) {
                throw HomeConfigException(
                    "$context.$TEMP_PINS_KEY entries must be " +
                        "{pin, expiresAtEpochMilliseconds, tray?}",
                )
            }
        }
        if (configuration.tempPins.map { it.pin }.distinct().size !=
            configuration.tempPins.size
        ) {
            throw HomeConfigException(
                "$context.$TEMP_PINS_KEY must not contain duplicates",
            )
        }
        if (configuration.demotions.size >
            DikcizFrecencyConfiguration.MAXIMUM_DEMOTIONS
        ) {
            throw HomeConfigException(
                "$context.$DEMOTIONS_KEY must contain at most " +
                    "${DikcizFrecencyConfiguration.MAXIMUM_DEMOTIONS} entries",
            )
        }
        for ((packageName, demotion) in configuration.demotions) {
            if (!isValidPin(packageName) || !demotion.isFinite() ||
                demotion < 0.0 || demotion > 1.0
            ) {
                throw HomeConfigException(
                    "$context.$DEMOTIONS_KEY entries must map a package to 0 to 1",
                )
            }
        }
        validateList(configuration.dontLearn, "$context.$DONT_LEARN_KEY",
            DikcizFrecencyConfiguration.MAXIMUM_DONT_LEARN) {
            isValidPin(it)
        }
        if (configuration.aliases.size >
            DikcizFrecencyConfiguration.MAXIMUM_ALIASES
        ) {
            throw HomeConfigException(
                "$context.$ALIASES_KEY must contain at most " +
                    "${DikcizFrecencyConfiguration.MAXIMUM_ALIASES} entries",
            )
        }
        for ((alias, packageName) in configuration.aliases) {
            if (!isValidAlias(alias) || !isValidPackage(packageName)) {
                throw HomeConfigException(
                    "$context.$ALIASES_KEY entries must map a lowercase " +
                        "alias token to a package",
                )
            }
        }
        configuration.hysteresisMargin?.let { margin ->
            if (!margin.isFinite() || margin < 0.0 ||
                margin > DikcizFrecencyConfiguration.MAXIMUM_HYSTERESIS_MARGIN
            ) {
                throw HomeConfigException(
                    "$context.$HYSTERESIS_KEY must be 0 to " +
                        "${DikcizFrecencyConfiguration.MAXIMUM_HYSTERESIS_MARGIN}",
                )
            }
        }
        configuration.churnBudgetPerDay?.let { budget ->
            if (budget !in 0..DikcizFrecencyConfiguration.MAXIMUM_CHURN_BUDGET) {
                throw HomeConfigException(
                    "$context.$CHURN_KEY must be 0 to " +
                        "${DikcizFrecencyConfiguration.MAXIMUM_CHURN_BUDGET}",
                )
            }
        }
        validateTrancheD(configuration, context)
    }

    private fun validateTrancheD(
        configuration: DikcizFrecencyConfiguration,
        context: String,
    ) {
        if (configuration.unlockPageRules.size >
            DikcizFrecencyConfiguration.MAXIMUM_UNLOCK_RULES
        ) {
            throw HomeConfigException(
                "$context.$UNLOCK_RULES_KEY has too many entries",
            )
        }
        for (rule in configuration.unlockPageRules) {
            if (rule.pageId.isBlank() || rule.pageId.length > 128 ||
                rule.hourStart !in 0..23 || rule.hourEnd !in 0..23 ||
                rule.priority !in -100..100
            ) {
                throw HomeConfigException(
                    "$context.$UNLOCK_RULES_KEY entries must be " +
                        "{pageId, hourStart 0..23, hourEnd 0..23, " +
                        "charging?, priority?}",
                )
            }
        }
        val freezeStart = configuration.freezeStartedAtEpochMilliseconds
        val freezeUntil = configuration.freezeUntilEpochMilliseconds
        if ((freezeStart == null) != (freezeUntil == null) ||
            (freezeStart != null && freezeUntil != null &&
                freezeUntil <= freezeStart)
        ) {
            throw HomeConfigException(
                "$context freeze needs start < until, or neither",
            )
        }
        if (configuration.freezeLabel != null &&
            (configuration.freezeLabel.isBlank() ||
                configuration.freezeLabel.length > 64)
        ) {
            throw HomeConfigException(
                "$context.$FREEZE_LABEL_KEY must be 1..64 characters",
            )
        }
        if (configuration.tags.size >
            DikcizFrecencyConfiguration.MAXIMUM_TAGGED_PACKAGES
        ) {
            throw HomeConfigException("$context.$TAGS_KEY has too many entries")
        }
        for ((packageName, tags) in configuration.tags) {
            if (!isValidPackage(packageName) ||
                tags.size > DikcizFrecencyConfiguration
                    .MAXIMUM_TAGS_PER_PACKAGE ||
                tags.any {
                    it.isBlank() || it.length > 32 ||
                        it.any { character -> character.isWhitespace() }
                } ||
                tags.distinct().size != tags.size
            ) {
                throw HomeConfigException(
                    "$context.$TAGS_KEY entries must map a package " +
                        "to at most 16 single-word tags",
                )
            }
        }
        if (configuration.notes.size >
            DikcizFrecencyConfiguration.MAXIMUM_NOTES
        ) {
            throw HomeConfigException("$context.$NOTES_KEY has too many entries")
        }
        for ((packageName, note) in configuration.notes) {
            if (!isValidPackage(packageName) || note.length > 512) {
                throw HomeConfigException(
                    "$context.$NOTES_KEY entries must map a package " +
                        "to a note of at most 512 characters",
                )
            }
        }
        fun validateNamed(
            entries: List<Pair<String, String>>, key: String, maximum: Int,
        ) {
            if (entries.size > maximum ||
                entries.map { it.first.lowercase() }.distinct().size !=
                entries.size ||
                entries.any {
                    it.first.isBlank() || it.first.length > 64 ||
                        it.second.isBlank() || it.second.length > 256
                }
            ) {
                throw HomeConfigException(
                    "$context.$key entries must be unique " +
                        "{name, query} pairs",
                )
            }
        }
        validateNamed(
            configuration.smartGroups.map { it.name to it.query },
            SMART_GROUPS_KEY,
            DikcizFrecencyConfiguration.MAXIMUM_SMART_GROUPS,
        )
        validateNamed(
            configuration.savedSearches.map { it.name to it.query },
            SAVED_SEARCHES_KEY,
            DikcizFrecencyConfiguration.MAXIMUM_SAVED_SEARCHES,
        )
    }

    /** Alias token: one lowercase word, no scope/operator chars. */
    fun isValidAlias(alias: String): Boolean =
        alias.length in 1..32 &&
            alias == alias.lowercase() &&
            alias.all { it.isLetterOrDigit() || it == '-' || it == '_' }

    /**
     * Serializes with 0.54 keys omitted when default/empty, so a
     * config that never used the new fields round-trips byte-
     * compatibly and stays loadable by 0.43-0.53 builds (their
     * strict codec rejects unknown keys). Using a new field is
     * the explicit downgrade break, named in frecencyUpdate's
     * downgrade warning.
     */
    fun DikcizFrecencyConfiguration.toJson(): JSONObject = JSONObject()
        .put(VERSION_KEY, VERSION)
        .put(WEIGHTS_KEY, JSONObject()
            .put("frequency", weights.frequency)
            .put("recency", weights.recency)
            .put("foreground", weights.foreground)
            .put("search", weights.search)
            .put("notification", weights.notification)
            .apply {
                if (weights.burst !=
                    DikcizFrecencyWeights.DEFAULT_BURST_WEIGHT
                ) {
                    put("burst", weights.burst)
                }
            })
        .put(HALF_LIFE_KEY, halfLifeDays)
        .put(WINDOW_KEY, windowDays)
        .put(PINS_KEY, JSONArray(pins))
        .put(BOOSTS_KEY, JSONObject().apply {
            boosts.entries.sortedBy { it.key }.forEach { put(it.key, it.value) }
        })
        .put(EXCLUSIONS_KEY, JSONArray(exclusions))
        .put(HIDDEN_KEY, JSONArray(hidden))
        .apply {
            if (preset != DikcizFrecencyPreset.Balanced) {
                put(PRESET_KEY, preset.persistedValue)
            }
            if (tempPins.isNotEmpty()) {
                put(TEMP_PINS_KEY, JSONArray().apply {
                    tempPins.forEach { tempPin ->
                        put(JSONObject()
                            .put("pin", tempPin.pin)
                            .put(
                                "expiresAtEpochMilliseconds",
                                tempPin.expiresAtEpochMilliseconds,
                            )
                            .apply {
                                tempPin.tray?.let { put("tray", it) }
                            })
                    }
                })
            }
            if (demotions.isNotEmpty()) {
                put(DEMOTIONS_KEY, JSONObject().apply {
                    demotions.entries.sortedBy { it.key }
                        .forEach { put(it.key, it.value) }
                })
            }
            if (dontLearn.isNotEmpty()) {
                put(DONT_LEARN_KEY, JSONArray(dontLearn))
            }
            if (aliases.isNotEmpty()) {
                put(ALIASES_KEY, JSONObject().apply {
                    aliases.entries.sortedBy { it.key }
                        .forEach { put(it.key, it.value) }
                })
            }
            if (archived.isNotEmpty()) {
                put(ARCHIVED_KEY, JSONArray().apply {
                    archived.forEach { entry ->
                        put(JSONObject()
                            .put("packageName", entry.packageName)
                            .put(
                                "archivedAtEpochMilliseconds",
                                entry.archivedAtEpochMilliseconds,
                            )
                            .apply {
                                if (entry.androidArchiveRequested) {
                                    put("androidArchiveRequested", true)
                                }
                            })
                    }
                })
            }
            hysteresisMargin?.let { put(HYSTERESIS_KEY, it) }
            churnBudgetPerDay?.let { put(CHURN_KEY, it) }
            if (!suggestionsEnabled) {
                put(SUGGESTIONS_KEY, false)
            }
            if (!dockVariableSlotEnabled) {
                put(DOCK_VARIABLE_SLOT_KEY, false)
            }
            if (chargingContext) put(CHARGING_CONTEXT_KEY, true)
            if (bluetoothContext) put(BLUETOOTH_CONTEXT_KEY, true)
            if (calendarChip) put(CALENDAR_CHIP_KEY, true)
            if (unlockPageAutoSelect) put(UNLOCK_AUTO_KEY, true)
            if (unlockPageRules.isNotEmpty()) {
                put(UNLOCK_RULES_KEY, JSONArray().apply {
                    unlockPageRules.forEach { rule ->
                        put(JSONObject()
                            .put("pageId", rule.pageId)
                            .put("hourStart", rule.hourStart)
                            .put("hourEnd", rule.hourEnd)
                            .apply {
                                rule.charging?.let { put("charging", it) }
                                if (rule.priority != 0) {
                                    put("priority", rule.priority)
                                }
                            })
                    }
                })
            }
            if (!negativeSignals) put(NEGATIVE_SIGNALS_KEY, false)
            if (!coldStartGrace) put(COLD_START_KEY, false)
            if (!seasonalReactivation) put(SEASONAL_KEY, false)
            freezeStartedAtEpochMilliseconds?.let {
                put(FREEZE_START_KEY, it)
            }
            freezeUntilEpochMilliseconds?.let { put(FREEZE_UNTIL_KEY, it) }
            freezeLabel?.let { put(FREEZE_LABEL_KEY, it) }
            if (tags.isNotEmpty()) {
                put(TAGS_KEY, JSONObject().apply {
                    tags.entries.sortedBy { it.key }.forEach { entry ->
                        put(entry.key, JSONArray(entry.value))
                    }
                })
            }
            if (notes.isNotEmpty()) {
                put(NOTES_KEY, JSONObject().apply {
                    notes.entries.sortedBy { it.key }.forEach { entry ->
                        put(entry.key, entry.value)
                    }
                })
            }
            if (smartGroups.isNotEmpty()) {
                put(SMART_GROUPS_KEY, JSONArray().apply {
                    smartGroups.forEach { group ->
                        put(JSONObject().put("name", group.name)
                            .put("query", group.query))
                    }
                })
            }
            if (savedSearches.isNotEmpty()) {
                put(SAVED_SEARCHES_KEY, JSONArray().apply {
                    savedSearches.forEach { saved ->
                        put(JSONObject().put("name", saved.name)
                            .put("query", saved.query))
                    }
                })
            }
            if (!providerConditionalRanking) {
                put(PROVIDER_RANKING_KEY, false)
            }
            if (!catalogAliasesEnabled) {
                put(CATALOG_ALIASES_KEY, false)
            }
            if (!newInstallBoostEnabled) {
                put(NEW_INSTALL_BOOST_KEY, false)
            }
            // AG-W switches: omitted while off (default),
            // so a config that never turned one on is
            // byte-identical for older builds.
            if (graphSearchEnabled) put(GRAPH_SEARCH_KEY, true)
            if (queryPriorEnabled) put(QUERY_PRIOR_KEY, true)
            if (graphSurfacesEnabled) {
                put(GRAPH_SURFACES_KEY, true)
            }
        }


    private fun optionalNullableLong(
        document: JSONObject,
        key: String,
        context: String,
    ): Long? {
        if (!document.has(key) || document.isNull(key)) return null
        val value = document.opt(key) as? Number
            ?: throw HomeConfigException("$context.$key must be a number")
        return value.toLong()
    }

    private fun optionalNullableString(
        document: JSONObject,
        key: String,
        context: String,
    ): String? {
        if (!document.has(key) || document.isNull(key)) return null
        return document.opt(key) as? String
            ?: throw HomeConfigException("$context.$key must be a string")
    }

    private fun parseUnlockRules(
        document: JSONObject,
        context: String,
    ): List<DikcizUnlockPageRule> {
        if (!document.has(UNLOCK_RULES_KEY)) return emptyList()
        val array = document.opt(UNLOCK_RULES_KEY) as? JSONArray
            ?: throw HomeConfigException(
                "$context.$UNLOCK_RULES_KEY must be an array",
            )
        return List(array.length()) { index ->
            val row = array.opt(index) as? JSONObject
                ?: throw HomeConfigException(
                    "$context.$UNLOCK_RULES_KEY[$index] must be an object",
                )
            requireOnlyKeys(
                row,
                setOf("pageId", "hourStart", "hourEnd", "charging",
                    "priority"),
                "$context.$UNLOCK_RULES_KEY[$index]",
            )
            DikcizUnlockPageRule(
                pageId = row.opt("pageId") as? String
                    ?: throw HomeConfigException(
                        "$context.$UNLOCK_RULES_KEY[$index].pageId " +
                            "must be a string",
                    ),
                hourStart = (row.opt("hourStart") as? Number)?.toInt()
                    ?: throw HomeConfigException(
                        "$context.$UNLOCK_RULES_KEY[$index].hourStart " +
                            "must be a number",
                    ),
                hourEnd = (row.opt("hourEnd") as? Number)?.toInt()
                    ?: throw HomeConfigException(
                        "$context.$UNLOCK_RULES_KEY[$index].hourEnd " +
                            "must be a number",
                    ),
                charging = if (row.has("charging") &&
                    !row.isNull("charging")
                ) {
                    row.opt("charging") as? Boolean
                        ?: throw HomeConfigException(
                            "$context.$UNLOCK_RULES_KEY[$index]" +
                                ".charging must be a boolean",
                        )
                } else {
                    null
                },
                priority = (row.opt("priority") as? Number)?.toInt() ?: 0,
            )
        }
    }

    private fun parseTags(
        document: JSONObject,
        context: String,
    ): Map<String, List<String>> {
        if (!document.has(TAGS_KEY)) return emptyMap()
        val map = document.opt(TAGS_KEY) as? JSONObject
            ?: throw HomeConfigException("$context.$TAGS_KEY must be an object")
        val result = linkedMapOf<String, List<String>>()
        val iterator = map.keys()
        while (iterator.hasNext()) {
            val packageName = iterator.next()
            val array = map.opt(packageName) as? JSONArray
                ?: throw HomeConfigException(
                    "$context.$TAGS_KEY.$packageName must be an array",
                )
            result[packageName] = List(array.length()) { index ->
                array.opt(index) as? String
                    ?: throw HomeConfigException(
                        "$context.$TAGS_KEY.$packageName[$index] " +
                            "must be a string",
                    )
            }
        }
        return result
    }

    private fun parseNotes(
        document: JSONObject,
        context: String,
    ): Map<String, String> {
        if (!document.has(NOTES_KEY)) return emptyMap()
        val map = document.opt(NOTES_KEY) as? JSONObject
            ?: throw HomeConfigException(
                "$context.$NOTES_KEY must be an object",
            )
        val result = linkedMapOf<String, String>()
        val iterator = map.keys()
        while (iterator.hasNext()) {
            val packageName = iterator.next()
            result[packageName] = map.opt(packageName) as? String
                ?: throw HomeConfigException(
                    "$context.$NOTES_KEY.$packageName must be a string",
                )
        }
        return result
    }

    private fun parseArchived(
        document: JSONObject,
        context: String,
    ): List<DikcizArchivedApp> {
        if (!document.has(ARCHIVED_KEY)) return emptyList()
        val array = document.opt(ARCHIVED_KEY) as? JSONArray
            ?: throw HomeConfigException("$context.$ARCHIVED_KEY must be an array")
        if (array.length() >
            DikcizFrecencyConfiguration.MAXIMUM_ARCHIVED
        ) {
            throw HomeConfigException(
                "$context.$ARCHIVED_KEY must contain at most " +
                    "${DikcizFrecencyConfiguration.MAXIMUM_ARCHIVED} entries",
            )
        }
        return List(array.length()) { index ->
            val row = array.opt(index) as? JSONObject
                ?: throw HomeConfigException(
                    "$context.$ARCHIVED_KEY[$index] must be an object",
                )
            requireOnlyKeys(
                row,
                setOf(
                    "packageName", "archivedAtEpochMilliseconds",
                    "androidArchiveRequested",
                ),
                "$context.$ARCHIVED_KEY[$index]",
            )
            val packageName = row.opt("packageName") as? String
                ?: throw HomeConfigException(
                    "$context.$ARCHIVED_KEY[$index].packageName " +
                        "must be a string",
                )
            val archivedAt = row.opt("archivedAtEpochMilliseconds")
                as? Number
                ?: throw HomeConfigException(
                    "$context.$ARCHIVED_KEY[$index]" +
                        ".archivedAtEpochMilliseconds must be a number",
                )
            val requested = if (row.has("androidArchiveRequested")) {
                row.opt("androidArchiveRequested") as? Boolean
                    ?: throw HomeConfigException(
                        "$context.$ARCHIVED_KEY[$index]" +
                            ".androidArchiveRequested must be boolean",
                    )
            } else {
                false
            }
            DikcizArchivedApp(packageName, archivedAt.toLong(), requested)
        }
    }
    private fun parseNamedQueries(
        document: JSONObject,
        key: String,
        context: String,
        maximum: Int,
    ): List<Pair<String, String>> {
        if (!document.has(key)) return emptyList()
        val array = document.opt(key) as? JSONArray
            ?: throw HomeConfigException("$context.$key must be an array")
        if (array.length() > maximum) {
            throw HomeConfigException(
                "$context.$key must contain at most $maximum entries",
            )
        }
        return List(array.length()) { index ->
            val row = array.opt(index) as? JSONObject
                ?: throw HomeConfigException(
                    "$context.$key[$index] must be an object",
                )
            requireOnlyKeys(row, setOf("name", "query"),
                "$context.$key[$index]")
            val name = row.opt("name") as? String
                ?: throw HomeConfigException(
                    "$context.$key[$index].name must be a string",
                )
            val query = row.opt("query") as? String
                ?: throw HomeConfigException(
                    "$context.$key[$index].query must be a string",
                )
            name to query
        }
    }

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
            burst = optionalNumber(document, "burst", context, base.burst),
        )
    }

    private fun parsePreset(
        document: JSONObject,
        context: String,
        base: DikcizFrecencyPreset,
    ): DikcizFrecencyPreset {
        if (!document.has(PRESET_KEY)) return base
        val value = document.opt(PRESET_KEY) as? String
            ?: throw HomeConfigException("$context.$PRESET_KEY must be a string")
        return DikcizFrecencyPreset.fromPersistedValue(value)
            ?: throw HomeConfigException(
                "$context.$PRESET_KEY must be stable|balanced|reactive|project",
            )
    }

    private fun parseTempPins(
        document: JSONObject,
        context: String,
    ): List<DikcizTempPin> {
        if (!document.has(TEMP_PINS_KEY)) return emptyList()
        val array = document.opt(TEMP_PINS_KEY) as? JSONArray
            ?: throw HomeConfigException("$context.$TEMP_PINS_KEY must be an array")
        if (array.length() > DikcizFrecencyConfiguration.MAXIMUM_TEMP_PINS) {
            throw HomeConfigException(
                "$context.$TEMP_PINS_KEY must contain at most " +
                    "${DikcizFrecencyConfiguration.MAXIMUM_TEMP_PINS} entries",
            )
        }
        return List(array.length()) { index ->
            val row = array.opt(index) as? JSONObject
                ?: throw HomeConfigException(
                    "$context.$TEMP_PINS_KEY[$index] must be an object",
                )
            requireOnlyKeys(
                row,
                setOf("pin", "expiresAtEpochMilliseconds", "tray"),
                "$context.$TEMP_PINS_KEY[$index]",
            )
            val pin = row.opt("pin") as? String
                ?: throw HomeConfigException(
                    "$context.$TEMP_PINS_KEY[$index].pin must be a string",
                )
            val expires = row.opt("expiresAtEpochMilliseconds") as? Number
                ?: throw HomeConfigException(
                    "$context.$TEMP_PINS_KEY[$index]" +
                        ".expiresAtEpochMilliseconds must be a number",
                )
            val tray = if (row.has("tray")) {
                row.opt("tray") as? String
                    ?: throw HomeConfigException(
                        "$context.$TEMP_PINS_KEY[$index].tray must be a string",
                    )
            } else {
                null
            }
            DikcizTempPin(pin, expires.toLong(), tray)
        }
    }

    private fun parseDemotions(
        document: JSONObject,
        context: String,
    ): Map<String, Double> {
        if (!document.has(DEMOTIONS_KEY)) return emptyMap()
        val map = document.opt(DEMOTIONS_KEY) as? JSONObject
            ?: throw HomeConfigException("$context.$DEMOTIONS_KEY must be an object")
        if (map.length() > DikcizFrecencyConfiguration.MAXIMUM_DEMOTIONS) {
            throw HomeConfigException(
                "$context.$DEMOTIONS_KEY must contain at most " +
                    "${DikcizFrecencyConfiguration.MAXIMUM_DEMOTIONS} entries",
            )
        }
        val demotions = linkedMapOf<String, Double>()
        val iterator = map.keys()
        while (iterator.hasNext()) {
            val packageName = iterator.next()
            val value = map.opt(packageName)
            if (value !is Number) {
                throw HomeConfigException(
                    "$context.$DEMOTIONS_KEY.$packageName must be a number",
                )
            }
            demotions[packageName] = value.toDouble()
        }
        return demotions
    }

    private fun parseAliases(
        document: JSONObject,
        context: String,
    ): Map<String, String> {
        if (!document.has(ALIASES_KEY)) return emptyMap()
        val map = document.opt(ALIASES_KEY) as? JSONObject
            ?: throw HomeConfigException("$context.$ALIASES_KEY must be an object")
        if (map.length() > DikcizFrecencyConfiguration.MAXIMUM_ALIASES) {
            throw HomeConfigException(
                "$context.$ALIASES_KEY must contain at most " +
                    "${DikcizFrecencyConfiguration.MAXIMUM_ALIASES} entries",
            )
        }
        val aliases = linkedMapOf<String, String>()
        val iterator = map.keys()
        while (iterator.hasNext()) {
            val alias = iterator.next()
            val value = map.opt(alias) as? String
                ?: throw HomeConfigException(
                    "$context.$ALIASES_KEY.$alias must be a package string",
                )
            aliases[alias] = value
        }
        return aliases
    }

    private fun optionalBoolean(
        document: JSONObject,
        key: String,
        context: String,
        defaultValue: Boolean,
    ): Boolean {
        if (!document.has(key)) return defaultValue
        return document.opt(key) as? Boolean
            ?: throw HomeConfigException("$context.$key must be a boolean")
    }

    private fun optionalNullableNumber(
        document: JSONObject,
        key: String,
        context: String,
    ): Double? {
        if (!document.has(key) || document.isNull(key)) return null
        val value = document.opt(key)
        if (value !is Number || !value.toDouble().isFinite()) {
            throw HomeConfigException("$context.$key must be a finite number")
        }
        return value.toDouble()
    }

    private fun optionalNullableInt(
        document: JSONObject,
        key: String,
        context: String,
    ): Int? {
        if (!document.has(key) || document.isNull(key)) return null
        val value = document.opt(key)
        if (value !is Number || value.toDouble() != value.toInt().toDouble()) {
            throw HomeConfigException("$context.$key must be an integer")
        }
        return value.toInt()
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

    /**
     * A pin/target key is a flattened component or a bare
     * package, optionally with a `#u<serial>` work-profile
     * suffix (PL-2.6 serialized target key).
     */
    fun isValidPin(value: String): Boolean {
        if (value.length > MAXIMUM_COMPONENT_CHARACTERS) return false
        val hash = value.indexOf('#')
        val base = if (hash < 0) {
            value
        } else {
            val suffix = value.substring(hash + 1)
            if (!suffix.startsWith("u") ||
                suffix.length < 2 ||
                !suffix.substring(1).all { it.isDigit() }
            ) {
                return false
            }
            value.substring(0, hash)
        }
        val separator = base.indexOf('/')
        if (separator < 0) return isValidPackage(base)
        if (separator == 0 || separator == base.lastIndex) return false
        val className = base.substring(separator + 1)
        return isValidPackage(base.substring(0, separator)) &&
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
        DikcizLearnedEpoch.withLock { synchronized(lock) {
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
        } }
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
 *
 * A full config load parses the whole home tree (every page and
 * widget document), and publish/snapshot paths ask for the hide
 * list several times per cycle, so [load] first stats the root
 * manifest — the one file carrying `launcher.frecency`, hence
 * the hide list — and serves the cached list while its
 * (length, mtime) fingerprint is unchanged. Any save that
 * changes the hide list rewrites that manifest, so the next
 * load re-parses; [remember] with a different list also drops
 * the fingerprint, covering an in-process save landing in the
 * same mtime tick at the same byte length. The bounded stale
 * risk that remains: an external edit (or a save path that
 * never calls [remember]) that changes the hide list while
 * preserving both the manifest's byte length and its mtime
 * tick is served stale until the fingerprint next changes or
 * a differing list is remembered. That is the same
 * name:length:mtime fingerprint shape the config-watch polls
 * already trust for reload detection.
 */
internal object DikcizHiddenApps {
    /** Identity of the root manifest a cached list was parsed from. */
    internal data class ConfigFingerprint(
        val length: Long,
        val lastModified: Long,
    )

    @Volatile
    private var lastKnown: Set<String>? = null

    /**
     * Fingerprint of the manifest [lastKnown] was parsed from;
     * null when the list came from [remember] or a load whose
     * manifest identity is unknown, so the next load re-parses
     * once to establish it.
     */
    @Volatile
    private var cachedFingerprint: ConfigFingerprint? = null

    /** Publish the authoritative list whenever config loads/saves. */
    fun remember(hidden: Set<String>) {
        val next = hidden.toSet()
        if (next != lastKnown) {
            // A changed list may not have moved the manifest
            // fingerprint (same length, same mtime tick); force
            // the next load to re-parse and re-establish it.
            // Remembering the same list — the per-publish hot
            // path — keeps the fingerprint cache valid.
            cachedFingerprint = null
        }
        lastKnown = next
    }

    internal fun lastKnownForTest(): Set<String>? = lastKnown

    internal fun resetForTest() {
        lastKnown = null
        cachedFingerprint = null
    }

    /**
     * Load with an injectable reader so the fail-closed cache rule
     * is unit-testable: success replaces the cache, failure (null)
     * returns the cache.
     */
    internal fun loadWith(reader: () -> Set<String>?): Set<String> =
        loadWithFingerprint(fingerprint = { null }, reader = reader)

    /**
     * Fingerprint-cached load, injectable for tests: an unchanged
     * fingerprint serves the cached list without running
     * [reader]; a changed or unknown fingerprint runs it. Success
     * caches the list under the fingerprint taken *before* the
     * parse, so a manifest rewritten during (or by) the parse —
     * seeding, bundled-widget refresh — mismatches on the next
     * load and re-parses once instead of pinning a stale list.
     * Failure returns the last-known list and leaves the
     * fingerprint untouched, so the next call retries the parse
     * exactly as the uncached load did.
     */
    internal fun loadWithFingerprint(
        fingerprint: () -> ConfigFingerprint?,
        reader: () -> Set<String>?,
    ): Set<String> {
        val current = runCatching(fingerprint).getOrNull()
        val cached = lastKnown
        if (current != null && cached != null &&
            current == cachedFingerprint
        ) {
            return cached
        }
        val loaded = runCatching(reader).getOrNull()
        if (loaded != null) {
            lastKnown = loaded
            cachedFingerprint = current
            return loaded
        }
        return lastKnown ?: emptySet()
    }

    fun load(context: Context): Set<String> {
        // Store construction and the access check stay inside
        // the fail-closed lambdas, as they were inside the
        // uncached reader: any failure there returns the
        // last-known list instead of escaping.
        val store by lazy { HomeConfigStore(context) }
        return loadWithFingerprint(
            fingerprint = {
                val file = store.configurationFile
                if (store.hasSharedStorageAccess() && file.isFile) {
                    ConfigFingerprint(file.length(), file.lastModified())
                } else {
                    null
                }
            },
            reader = {
                if (store.hasSharedStorageAccess()) {
                    store.loadOrCreate().frecency.hiddenPackages
                } else {
                    null
                }
            },
        )
    }

    fun visibleTo(context: Context, actor: DikcizActor?): Set<String> =
        if (DikcizActorPipeline.maySeeHidden(actor)) {
            emptySet()
        } else {
            load(context)
        }
}
