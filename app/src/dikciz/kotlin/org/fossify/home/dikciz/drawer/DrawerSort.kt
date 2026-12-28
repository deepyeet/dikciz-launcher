package org.fossify.home.dikciz.drawer

import java.util.Locale
import org.fossify.home.dikciz.DikcizLaunchableApp
import org.fossify.home.dikciz.DrawerAppSortMode
import org.fossify.home.dikciz.DrawerCategoryOrderMode

/**
 * DW-9: the frozen-per-open sort inputs. Every map is a
 * snapshot taken when the drawer opens (or when the owner
 * explicitly changes a sort in the overflow); late async
 * refreshes stash for the next opening and never move a
 * row under the finger (plan I-12 / PL-4.4).
 *
 * Scores, pins, context and decay are by package, exactly
 * as drawer search already receives them; graph affinity
 * is by serialized target key, so a work copy and its
 * personal twin keep separate predictive lift. Last-used
 * and first-install are by package (the launch log and
 * PackageManager know no profile copy for either).
 */
internal data class DrawerSortInputs(
    val frecencyScores: Map<String, Double> = emptyMap(),
    val frecencyPins: Map<String, Int> = emptyMap(),
    val contextByPackage: Map<String, Double> = emptyMap(),
    /** Consent-gated graph affinity by serialized target key. */
    val graphByKey: Map<String, Double> = emptyMap(),
    val newInstallDecayByPackage: Map<String, Double> = emptyMap(),
    val lastUsedMsByPackage: Map<String, Long> = emptyMap(),
    val firstInstallMsByPackage: Map<String, Long> = emptyMap(),
) {
    companion object {
        val EMPTY = DrawerSortInputs()
    }
}

/**
 * DW-9 within-category sorting and category ordering
 * (plan section 4.3). Pure: no Android, no clock, no I/O.
 *
 * Existing installs keep [DrawerAppSortMode.Alphabetical]
 * and [DrawerCategoryOrderMode.Custom] by absence (I-5),
 * so the alphabetical path is byte-for-byte the order
 * [DrawerAlphabet] already produced and custom is the
 * configured list order. Fresh installs opt into smart
 * explicitly (DW-8). A smart sort with no signal at all
 * (cold start) falls back cleanly to A-Z through the
 * tiebreak, never to catalogue order.
 */
internal object DrawerSort {
    const val CONTEXT_WEIGHT = 0.35
    const val GRAPH_WEIGHT = 0.40
    const val NEW_INSTALL_WEIGHT = 0.25

    /**
     * `frecency * (1 + 0.35*(context-1) + 0.40*graph)
     * + 0.25*newInstallDecay`. Context is a multiplier
     * around 1.0 (absent = neutral); graph affinity is
     * already consent-gated by its producer and is zero
     * whenever graph surfaces are off.
     */
    fun smartScore(
        app: DikcizLaunchableApp,
        inputs: DrawerSortInputs,
    ): Double {
        val frecency = inputs.frecencyScores[app.packageName] ?: 0.0
        val context = inputs.contextByPackage[app.packageName] ?: 1.0
        val graph = inputs.graphByKey[app.serializedTargetKey] ?: 0.0
        val decay = inputs.newInstallDecayByPackage[app.packageName] ?: 0.0
        return frecency * (
            1.0 + CONTEXT_WEIGHT * (context - 1.0) +
                GRAPH_WEIGHT * graph
            ) + NEW_INSTALL_WEIGHT * decay
    }

    /**
     * The predictive part of [smartScore]: what context
     * and graph add on top of plain frecency, in score
     * units. Category ordering lifts by the best member.
     */
    fun predictiveLift(
        app: DikcizLaunchableApp,
        inputs: DrawerSortInputs,
    ): Double {
        val frecency = inputs.frecencyScores[app.packageName] ?: 0.0
        val context = inputs.contextByPackage[app.packageName] ?: 1.0
        val graph = inputs.graphByKey[app.serializedTargetKey] ?: 0.0
        return frecency * (
            CONTEXT_WEIGHT * (context - 1.0) + GRAPH_WEIGHT * graph
            )
    }

    /** The one A-Z order every other mode tie-breaks by. */
    fun alphabetical(
        apps: List<DikcizLaunchableApp>,
        locale: Locale,
    ): List<DikcizLaunchableApp> =
        DrawerAlphabet.buildSections(apps, locale).flatMap { it.apps }

    fun sortApps(
        apps: List<DikcizLaunchableApp>,
        mode: DrawerAppSortMode,
        inputs: DrawerSortInputs,
        locale: Locale,
    ): List<DikcizLaunchableApp> {
        if (apps.size < 2) return apps
        val alpha = alphabetical(apps, locale)
        if (mode == DrawerAppSortMode.Alphabetical) return alpha
        val alphaIndex = alpha.withIndex()
            .associate { (index, app) -> app.serializedTargetKey to index }
        fun tiebreak(app: DikcizLaunchableApp): Int =
            alphaIndex[app.serializedTargetKey] ?: Int.MAX_VALUE
        return when (mode) {
            DrawerAppSortMode.Alphabetical -> alpha
            DrawerAppSortMode.Smart -> alpha.sortedWith(
                compareBy<DikcizLaunchableApp> {
                    inputs.frecencyPins[it.packageName] ?: Int.MAX_VALUE
                }.thenByDescending { smartScore(it, inputs) }
                    .thenBy { tiebreak(it) }
                    .thenBy { it.serializedTargetKey },
            )
            DrawerAppSortMode.Recent -> alpha.sortedWith(
                compareByDescending<DikcizLaunchableApp> {
                    inputs.lastUsedMsByPackage[it.packageName] ?: 0L
                }.thenBy { tiebreak(it) }
                    .thenBy { it.serializedTargetKey },
            )
            DrawerAppSortMode.Installed -> alpha.sortedWith(
                compareByDescending<DikcizLaunchableApp> {
                    inputs.firstInstallMsByPackage[it.packageName] ?: 0L
                }.thenBy { tiebreak(it) }
                    .thenBy { it.serializedTargetKey },
            )
        }
    }

    /**
     * Order the real categories. Work and Ungrouped are
     * not categories: the planner anchors them after this
     * list, Ungrouped always last, in every mode.
     *
     * Smart: sum of the top-3 member smart scores plus
     * half the best member's predictive lift. Custom is
     * the configured order untouched. Alphabetical and
     * Count tie-break by title, then id, so the order is
     * total and stable across openings.
     */
    fun sortCategories(
        categories: List<DrawerCategory>,
        membersByCategoryId: Map<String, List<DikcizLaunchableApp>>,
        mode: DrawerCategoryOrderMode,
        inputs: DrawerSortInputs,
        locale: Locale,
    ): List<DrawerCategory> {
        if (categories.size < 2 ||
            mode == DrawerCategoryOrderMode.Custom
        ) {
            return categories
        }
        val titleOrder = categories.sortedWith(
            compareBy<DrawerCategory> { it.title.lowercase(locale) }
                .thenBy { it.id },
        )
        val titleIndex = titleOrder.withIndex()
            .associate { (index, category) -> category.id to index }
        fun tiebreak(category: DrawerCategory): Int =
            titleIndex[category.id] ?: Int.MAX_VALUE
        fun members(category: DrawerCategory) =
            membersByCategoryId[category.id].orEmpty()
        return when (mode) {
            DrawerCategoryOrderMode.Custom -> categories
            DrawerCategoryOrderMode.Alphabetical -> titleOrder
            DrawerCategoryOrderMode.Count -> categories.sortedWith(
                compareByDescending<DrawerCategory> { members(it).size }
                    .thenBy { tiebreak(it) },
            )
            DrawerCategoryOrderMode.Smart -> categories.sortedWith(
                compareByDescending<DrawerCategory> { category ->
                    val memberApps = members(category)
                    val top = memberApps
                        .map { smartScore(it, inputs) }
                        .sortedDescending()
                        .take(TOP_MEMBERS)
                        .sum()
                    val lift = memberApps
                        .maxOfOrNull { predictiveLift(it, inputs) }
                        ?: 0.0
                    top + PREDICTIVE_LIFT_WEIGHT * lift
                }.thenBy { tiebreak(it) },
            )
        }
    }

    private const val TOP_MEMBERS = 3
    private const val PREDICTIVE_LIFT_WEIGHT = 0.5
}
