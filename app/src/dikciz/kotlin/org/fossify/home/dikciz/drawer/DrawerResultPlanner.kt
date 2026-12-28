package org.fossify.home.dikciz.drawer

import java.util.Locale
import org.fossify.home.dikciz.AppTargetKey
import org.fossify.home.dikciz.DikcizAliasCatalog
import org.fossify.home.dikciz.DikcizCatalogAliasEntry
import org.fossify.home.dikciz.DikcizFrecencyScoring
import org.fossify.home.dikciz.DikcizFuzzySearch
import org.fossify.home.dikciz.DikcizLaunchableApp
import org.fossify.home.dikciz.DikcizParsedQuery
import org.fossify.home.dikciz.DikcizSearchGrammar
import org.fossify.home.dikciz.DikcizSearchProviderKind
import org.fossify.home.dikciz.DikcizSearchResult
import org.fossify.home.dikciz.DikcizSearchScope
import org.fossify.home.dikciz.DrawerAppSortMode
import org.fossify.home.dikciz.SearchPriorSnapshot

/**
 * Pure presentation items rendered by the drawer RecyclerView.
 * Stable IDs derive deterministically from type + item identity.
 */
internal sealed interface DrawerItem {
    val stableId: Long
    val actionable: Boolean

    data class SectionHeader(
        val letter: String,
        override val stableId: Long = stableHash("sec:$letter"),
    ) : DrawerItem {
        override val actionable: Boolean = false
    }

    /** NS-3 grouped browse: one folding header per section. */
    data class CategorySectionHeader(
        /** The section key (`category.<id>`, `work`, `ungrouped`). */
        val sectionKey: String,
        val title: String,
        val count: Int,
        val collapsed: Boolean,
        /** Null for Work and Ungrouped: they have no category menu. */
        val categoryId: String?,
        /** NS-4: Ungrouped header carries a Suggest pill. */
        val showSuggest: Boolean = false,
        /**
         * DW-10 quick-look: up to four top sorted members,
         * shown as 18dp mini icons while the section is
         * folded (or peeking one row). Empty when expanded:
         * the apps themselves are the preview then.
         */
        val previewApps: List<DikcizLaunchableApp> = emptyList(),
        /** DW-10 one-row peek: apps hidden below the peek row. */
        val peekMoreCount: Int = 0,
        override val stableId: Long = stableHash("cat:$sectionKey"),
    ) : DrawerItem {
        // A fold switch, not a result: Enter never toggles it.
        override val actionable: Boolean = false
    }

    /** DW-10 one-row peek: the `+N` expand affordance. */
    data class SectionMoreRow(
        val sectionKey: String,
        val moreCount: Int,
        override val stableId: Long = stableHash("cat-more:$sectionKey"),
    ) : DrawerItem {
        override val actionable: Boolean = false
    }

    /**
     * DW-10 Category Items: one card per category (plus
     * Work and Ungrouped), 2x2 mini-icon preview, title
     * and count. Tap opens the category inline; hold opens
     * the category menu for real categories.
     */
    data class CategoryCardEntry(
        val sectionKey: String,
        val title: String,
        val count: Int,
        val categoryId: String?,
        val previewApps: List<DikcizLaunchableApp>,
        /** TalkBack: title, count and first preview names. */
        val contentDescription: String,
        override val stableId: Long = stableHash("card:$sectionKey"),
    ) : DrawerItem {
        override val actionable: Boolean = true
    }

    /**
     * DW-10 Category Items detail: `Back Title - N` over
     * the opened category's apps. Back (system or the
     * chevron) returns to the card grid.
     */
    data class CategoryDetailHeader(
        val sectionKey: String,
        val title: String,
        val count: Int,
        val categoryId: String?,
        val showSuggest: Boolean = false,
        override val stableId: Long =
            stableHash("card-detail:$sectionKey"),
    ) : DrawerItem {
        override val actionable: Boolean = false
    }

    data class AppEntry(
        val app: DikcizLaunchableApp,
        val grid: Boolean,
        val subtitle: String?,
        val contentDescription: String,
        val matchedIndices: Set<Int> = emptySet(),
        val isNew: Boolean = false,
        val isHidden: Boolean = false,
        val isWork: Boolean = app.userSerialNumber != AppTargetKey.PERSONAL_USER_SERIAL,
        override val stableId: Long = stableHash(
            "app:${if (grid) "g" else "l"}:${app.serializedTargetKey}",
        ),
    ) : DrawerItem {
        override val actionable: Boolean = true
    }

    data class ShowAllRow(
        val totalCount: Int,
        override val stableId: Long = stableHash("show_all"),
    ) : DrawerItem {
        override val actionable: Boolean = true
    }

    data class ProviderEntry(
        val result: DikcizSearchResult,
        val isSearchIn: Boolean,
        override val stableId: Long = stableHash(
            "prov:${result.providerId}:${result.kind.persistedValue}:${result.actionId}",
        ),
    ) : DrawerItem {
        override val actionable: Boolean = true
    }

    data class EmptyStateRow(
        val query: String,
        val showClear: Boolean,
        /** Replaces the default sentence (chip-specific empties). */
        val message: String? = null,
        override val stableId: Long = stableHash("empty"),
    ) : DrawerItem {
        override val actionable: Boolean = false
    }

    /** No app matched and the other sources have not answered yet. */
    data class SearchingRow(
        override val stableId: Long = stableHash("searching"),
    ) : DrawerItem {
        override val actionable: Boolean = false
    }

    /**
     * DW-3: the opt-in Suggested strip as the scrollable first
     * browse row (never pinned above the list). [hasEntries]
     * false is the reserved-height slot async suggestions fill
     * without shifting the rows below.
     */
    data class SuggestionsStripRow(
        val hasEntries: Boolean,
        val reservedHeightPx: Int,
        override val stableId: Long = stableHash("suggestions_strip"),
    ) : DrawerItem {
        override val actionable: Boolean = false
    }

    data class WorkPauseRow(
        val paused: Boolean,
        val hasHomeRole: Boolean,
        override val stableId: Long = stableHash("work_pause"),
    ) : DrawerItem {
        // A switch, not a result: Enter never flips it.
        override val actionable: Boolean = false
    }

    companion object {
        private const val FNV_OFFSET = -3750763034362895579L
        private const val FNV_PRIME = 1099511628211L

        fun stableHash(key: String): Long {
            var hash = FNV_OFFSET
            for (ch in key) {
                hash = (hash xor ch.code.toLong()) * FNV_PRIME
            }
            return hash
        }
    }
}

/**
 * Snapshot of search-ranking inputs available at query time.
 * Passed to the untouched P-2 ranker on each NEW query text;
 * late updates NEVER re-rank an already-displayed query.
 */
internal data class DrawerSearchInputs(
    val frecencyScores: Map<String, Double> = emptyMap(),
    val frecencyPins: Map<String, Int> = emptyMap(),
    val contextByPackage: Map<String, Double> = emptyMap(),
    val searchAliases: Map<String, String> = emptyMap(),
    val groupMembersByPackage: Map<String, Set<String>> = emptyMap(),
    val extraTextByPackage: Map<String, String> = emptyMap(),
    val catalogAliasesByPackage: Map<String, List<DikcizCatalogAliasEntry>> = emptyMap(),
    val newInstallDecayByPackage: Map<String, Double> = emptyMap(),
    val searchPriorSnapshot: SearchPriorSnapshot = SearchPriorSnapshot.EMPTY,
    val newAppPackages: Set<String> = emptySet(),
    val providerNamesById: Map<String, String> = emptyMap(),
)

/** Localized strings needed to build meaningful subtitles & TalkBack text (no package name). */
internal data class DrawerCopy(
    val work: String = "Work",
    val hidden: String = "Hidden",
    val newMark: String = "New",
    val categoryFormat: (String) -> String = { "Category: $it" },
    val yourNameForFormat: (String) -> String = { "Your name for $it" },
    val alsoCalledFormat: (String) -> String = { "Also called $it" },
)

/**
 * PL-4.4 search-query order-stability state machine and result planner.
 *
 * Hard invariants:
 * - P-2: app ranking delegates untouched to [DikcizFrecencyScoring.rankSearchMatchingBy].
 * - Order rule: for one typed query text, visible rows are frozen on first
 *   display. Late arrivals (frecency scores, catalog aliases, new-install
 *   decay, prior snapshot, late async provider rows) NEVER move an already-
 *   visible row. Late providers fill only below already-displayed rows;
 *   late scoring signals apply from the next typed letter.
 * - Order: apps (capped at [APP_CAP] + "Show all <n>" expanding in place),
 *   shortcuts/local results, then "Search in ..." providers.
 * - Exact provider name match (e.g. "youtube") places that provider second
 *   (index 1, NEVER index 0) when apps are present and the provider is known
 *   on first display.
 * - Hidden apps appear ONLY when supplied (under searchHidden=true) and ONLY
 *   on an exact full-name match, marked Hidden.
 * - Second line & TalkBack description NEVER contain the package name.
 */
internal class DrawerQuerySession {
    var activeQuery: String? = null
        private set
    var expanded: Boolean = false
        private set

    private var frozenParsed: DikcizParsedQuery? = null
    private var frozenApps: List<DikcizLaunchableApp> = emptyList()
    private var frozenHiddenKeys: Set<String> = emptySet()
    private var frozenAliasMatchByKey: Map<String, String> = emptyMap()
    private var frozenExactProvider: DikcizSearchResult? = null
    private var frozenBelowProviders: List<DikcizSearchResult> = emptyList()
    private var hasRenderedAppsForQuery: Boolean = false

    val visibleApps: List<DikcizLaunchableApp>
        get() = frozenApps

    val displayedProviders: List<DikcizSearchResult>
        get() = listOfNotNull(frozenExactProvider) + frozenBelowProviders

    fun reset() {
        activeQuery = null
        expanded = false
        frozenParsed = null
        frozenApps = emptyList()
        frozenHiddenKeys = emptySet()
        frozenAliasMatchByKey = emptyMap()
        frozenExactProvider = null
        frozenBelowProviders = emptyList()
        hasRenderedAppsForQuery = false
    }

    /**
     * Evaluate a query. If [query] equals [activeQuery], returns false
     * (no scroll reset, frozen app order untouched!). Returns true when
     * [query] is a new typed text (caller should scroll to top).
     */
    fun onQuery(
        query: String,
        applications: List<DikcizLaunchableApp>,
        hiddenApplications: List<DikcizLaunchableApp>,
        inputs: DrawerSearchInputs,
        initialProviders: List<DikcizSearchResult> = emptyList(),
    ): Boolean {
        if (query == activeQuery) {
            return false
        }
        activeQuery = query
        expanded = false
        frozenBelowProviders = emptyList()
        frozenExactProvider = null
        if (query.isBlank()) {
            frozenParsed = null
            frozenApps = applications
            frozenHiddenKeys = emptySet()
            frozenAliasMatchByKey = emptyMap()
            hasRenderedAppsForQuery = false
            return true
        }
        val rawParsed = DikcizSearchGrammar.parse(query)
        val parsed = if (
            rawParsed.scope == DikcizSearchScope.Groups &&
            rawParsed.groupFilter == null &&
            rawParsed.text.isNotBlank()
        ) {
            rawParsed.copy(groupFilter = rawParsed.text, text = "")
        } else {
            rawParsed
        }
        frozenParsed = parsed
        val aliasPackages = parsed.aliasPackages(inputs.searchAliases)
        val rankedVisible = if (
            parsed.scope != null &&
            parsed.scope != DikcizSearchScope.Apps &&
            parsed.scope != DikcizSearchScope.Groups
        ) {
            emptyList()
        } else {
            val queryAffinities = inputs.searchPriorSnapshot
                .queryAffinities(parsed.text)
            DikcizFrecencyScoring.rankSearchMatchingBy(
                applications.filter { application ->
                    parsed.matchesGroup(
                        application.component.packageName,
                        inputs.groupMembersByPackage,
                    ) && !parsed.isExcluded(
                        application.label,
                        application.component.packageName,
                    ) && parsed.matchesExact(
                        application.label,
                        application.component.packageName,
                    )
                },
                parsed.text,
                label = { it.label },
                packageName = { it.component.packageName },
                component = { it.component.flattenToString() },
                score = { inputs.frecencyScores[it.component.packageName] ?: 0.0 },
                pinIndex = { inputs.frecencyPins[it.component.packageName] },
                contextMultiplier = {
                    inputs.contextByPackage[it.component.packageName] ?: 1.0
                },
                aliasMatch = { it.component.packageName in aliasPackages },
                extraText = {
                    inputs.extraTextByPackage[it.component.packageName].orEmpty()
                },
                catalogAliases = {
                    inputs.catalogAliasesByPackage[
                        DikcizAliasCatalog.basePackageName(it.component.packageName),
                    ].orEmpty()
                },
                newInstallDecay = {
                    inputs.newInstallDecayByPackage[it.component.packageName] ?: 0.0
                },
                graphAffinity = if (inputs.searchPriorSnapshot.hasGraph) {
                    { app: DikcizLaunchableApp ->
                        inputs.searchPriorSnapshot.graphByKey[app.serializedTargetKey] ?: 0.0
                    }
                } else {
                    { 0.0 }
                },
                queryAffinity = if (queryAffinities.isNotEmpty()) {
                    { app: DikcizLaunchableApp ->
                        queryAffinities[app.serializedTargetKey] ?: 0.0
                    }
                } else {
                    { 0.0 }
                },
            )
        }
        val matchedHidden = if (
            hiddenApplications.isNotEmpty() &&
            (parsed.scope == null || parsed.scope == DikcizSearchScope.Apps)
        ) {
            findExactHiddenMatches(hiddenApplications, parsed)
        } else {
            emptyList()
        }
        val seenKeys = rankedVisible.mapTo(mutableSetOf()) { it.serializedTargetKey }
        val uniqueHidden = matchedHidden.filter { it.serializedTargetKey !in seenKeys }
        frozenApps = rankedVisible + uniqueHidden
        frozenHiddenKeys = uniqueHidden.mapTo(mutableSetOf()) { it.serializedTargetKey }
        frozenAliasMatchByKey = computeAliasHints(
            frozenApps,
            parsed.text,
            inputs.searchAliases,
            inputs.catalogAliasesByPackage,
        )
        hasRenderedAppsForQuery = true
        if (initialProviders.isNotEmpty()) {
            val (exact, below) = splitInitialProviders(
                parsed.text,
                frozenApps.isNotEmpty(),
                initialProviders,
                inputs.providerNamesById,
            )
            frozenExactProvider = exact
            frozenBelowProviders = below
        }
        return true
    }

    /**
     * Late async provider results for [query]. Never moves already-visible
     * rows: keeps [frozenApps], [frozenExactProvider], and any already-shown
     * [frozenBelowProviders] in their exact positions, appending only new
     * provider rows below them (shortcuts before "Search in ..." providers).
     */
    fun onLateProviders(
        query: String,
        results: List<DikcizSearchResult>,
        providerNamesById: Map<String, String> = emptyMap(),
    ): Boolean {
        if (query != activeQuery || query.isBlank()) return false
        val orderedIncoming = orderNonAppResults(results)
        val exactKey = frozenExactProvider?.let(::providerResultKey)
        if (frozenBelowProviders.isEmpty() && exactKey == null) {
            if (!hasRenderedAppsForQuery || frozenApps.isEmpty()) {
                val (exact, below) = splitInitialProviders(
                    frozenParsed?.text.orEmpty(),
                    frozenApps.isNotEmpty(),
                    orderedIncoming,
                    providerNamesById,
                )
                frozenExactProvider = exact
                frozenBelowProviders = below
            } else {
                // Apps are already displayed on screen: NEVER insert at index 1
                // and shift visible apps under the finger; place below apps.
                frozenBelowProviders = orderedIncoming
            }
            return true
        }
        val existingKeys = buildSet {
            exactKey?.let(::add)
            frozenBelowProviders.forEach { add(providerResultKey(it)) }
        }
        val additions = orderedIncoming.filter { providerResultKey(it) !in existingKeys }
        if (additions.isEmpty()) return false
        frozenBelowProviders = frozenBelowProviders + additions
        return true
    }

    fun expandAll(): Boolean {
        if (expanded) return false
        expanded = true
        return true
    }

    fun removePackage(packageName: String, userSerialNumber: Long) {
        val beforeSize = frozenApps.size
        frozenApps = frozenApps.filterNot {
            it.packageName == packageName && it.userSerialNumber == userSerialNumber
        }
        if (frozenApps.size != beforeSize) {
            frozenHiddenKeys = frozenHiddenKeys.filterTo(mutableSetOf()) { key ->
                frozenApps.any { it.serializedTargetKey == key }
            }
        }
    }

    fun hideProvider(providerId: String): Boolean {
        var changed = false
        if (frozenExactProvider?.providerId == providerId) {
            frozenExactProvider = null
            changed = true
        }
        val kept = frozenBelowProviders.filterNot { it.providerId == providerId }
        if (kept.size != frozenBelowProviders.size) {
            frozenBelowProviders = kept
            changed = true
        }
        return changed
    }

    /**
     * Build the flat list of [DrawerItem]s for the current search query.
     * In search mode every app row is a list item (`grid = false`).
     */
    fun buildSearchItems(
        inputs: DrawerSearchInputs,
        copy: DrawerCopy = DrawerCopy(),
        providersLoading: Boolean = false,
        noAppMessage: String? = null,
    ): List<DrawerItem> {
        val query = activeQuery.orEmpty()
        val queryText = frozenParsed?.text.orEmpty()
        val items = mutableListOf<DrawerItem>()

        if (frozenApps.isEmpty()) {
            items += DrawerItem.EmptyStateRow(
                query = query.trim(),
                showClear = query.isNotEmpty(),
                message = noAppMessage,
            )
            if (providersLoading && frozenBelowProviders.isEmpty() &&
                frozenExactProvider == null
            ) {
                items += DrawerItem.SearchingRow()
            }
        } else {
            val capped = if (!expanded && frozenApps.size > APP_CAP) {
                frozenApps.take(APP_CAP)
            } else {
                frozenApps
            }
            val exact = frozenExactProvider
            capped.forEachIndexed { index, app ->
                items += toSearchAppItem(app, queryText, inputs, copy)
                if (index == 0 && exact != null) {
                    items += DrawerItem.ProviderEntry(
                        result = exact,
                        isSearchIn = isSearchInProvider(exact),
                    )
                }
            }
            if (!expanded && frozenApps.size > APP_CAP) {
                items += DrawerItem.ShowAllRow(totalCount = frozenApps.size)
            }
        }

        if (frozenApps.isEmpty() && frozenExactProvider != null) {
            val exact = frozenExactProvider!!
            items += DrawerItem.ProviderEntry(
                result = exact,
                isSearchIn = isSearchInProvider(exact),
            )
        }
        for (result in frozenBelowProviders) {
            items += DrawerItem.ProviderEntry(
                result = result,
                isSearchIn = isSearchInProvider(result),
            )
        }
        return items
    }

    private fun toSearchAppItem(
        app: DikcizLaunchableApp,
        queryText: String,
        inputs: DrawerSearchInputs,
        copy: DrawerCopy,
    ): DrawerItem.AppEntry {
        val isHidden = app.serializedTargetKey in frozenHiddenKeys
        val isWork = app.userSerialNumber != AppTargetKey.PERSONAL_USER_SERIAL
        val isNew = !isHidden && app.packageName in inputs.newAppPackages
        val matchedIndices = DrawerMatchHighlight.matchedIndices(app.label, queryText)
        val matchedAlias = frozenAliasMatchByKey[app.serializedTargetKey]
        val subtitle = buildMeaningfulSubtitle(
            app = app,
            isWork = isWork,
            isHidden = isHidden,
            isNew = isNew,
            category = null,
            matchedAlias = matchedAlias,
            isSearch = true,
            copy = copy,
        )
        val description = buildContentDescription(
            label = app.label,
            isWork = isWork,
            isHidden = isHidden,
            isNew = isNew,
            extraQualifier = subtitle,
            copy = copy,
        )
        return DrawerItem.AppEntry(
            app = app,
            grid = false,
            subtitle = subtitle,
            contentDescription = description,
            matchedIndices = matchedIndices,
            isNew = isNew,
            isHidden = isHidden,
            isWork = isWork,
        )
    }

    companion object {
        const val APP_CAP = 8

        /**
         * Build browse-mode [DrawerItem]s with locale sections & headers.
         * Hidden/archived apps must already be excluded by the caller.
         */
        fun buildBrowseItems(
            applications: List<DikcizLaunchableApp>,
            isGrid: Boolean,
            locale: Locale,
            inputs: DrawerSearchInputs,
            copy: DrawerCopy = DrawerCopy(),
            workPauseRow: DrawerItem.WorkPauseRow? = null,
            emptyMessage: String? = null,
            /** DW-9: flat browse follows the within-category sort. */
            appSort: DrawerAppSortMode = DrawerAppSortMode.Alphabetical,
            sortInputs: DrawerSortInputs = DrawerSortInputs.EMPTY,
        ): Pair<List<DrawerItem>, Map<String, Int>> {
            val items = mutableListOf<DrawerItem>()
            if (workPauseRow != null) {
                items += workPauseRow
            }
            if (applications.isEmpty()) {
                items += DrawerItem.EmptyStateRow(
                    query = "",
                    showClear = false,
                    message = emptyMessage,
                )
                return items to emptyMap()
            }
            fun entry(app: DikcizLaunchableApp): DrawerItem.AppEntry {
                val isWork = app.userSerialNumber !=
                    AppTargetKey.PERSONAL_USER_SERIAL
                val isNew = app.packageName in inputs.newAppPackages
                val category = inputs.groupMembersByPackage[app.packageName]
                    ?.firstOrNull()
                val subtitle = if (isGrid) {
                    null
                } else {
                    buildMeaningfulSubtitle(
                        app = app,
                        isWork = isWork,
                        isHidden = false,
                        isNew = isNew,
                        category = category,
                        matchedAlias = null,
                        isSearch = false,
                        copy = copy,
                    )
                }
                val description = buildContentDescription(
                    label = app.label,
                    isWork = isWork,
                    isHidden = false,
                    isNew = isNew,
                    extraQualifier = if (isGrid) null else subtitle,
                    copy = copy,
                )
                return DrawerItem.AppEntry(
                    app = app,
                    grid = isGrid,
                    subtitle = subtitle,
                    contentDescription = description,
                    matchedIndices = emptySet(),
                    isNew = isNew,
                    isHidden = false,
                    isWork = isWork,
                )
            }
            if (appSort != DrawerAppSortMode.Alphabetical) {
                // No letter sections to rail through: one frozen
                // sorted list, and the view hides the letter bar.
                DrawerSort.sortApps(
                    applications, appSort, sortInputs, locale,
                ).forEach { items += entry(it) }
                return items to emptyMap()
            }
            val sections = DrawerAlphabet.buildSections(applications, locale)
            val sectionPositions = linkedMapOf<String, Int>()
            for (section in sections) {
                sectionPositions[section.letter] = items.size
                items += DrawerItem.SectionHeader(section.letter)
                for (app in section.apps) {
                    items += entry(app)
                }
            }
            return items to sectionPositions
        }

        /**
         * Meaningful second line: NEVER the package name.
         * Returns null when no meaningful qualifier applies.
         */
        fun buildMeaningfulSubtitle(
            app: DikcizLaunchableApp,
            isWork: Boolean,
            isHidden: Boolean,
            isNew: Boolean,
            category: String?,
            matchedAlias: String?,
            isSearch: Boolean,
            copy: DrawerCopy = DrawerCopy(),
        ): String? {
            val parts = mutableListOf<String>()
            if (isHidden) parts += copy.hidden
            if (isWork) parts += copy.work
            if (app.originalLabel != null && app.originalLabel != app.label) {
                parts += copy.yourNameForFormat(app.originalLabel)
            } else if (isSearch && !matchedAlias.isNullOrBlank()) {
                parts += copy.alsoCalledFormat(matchedAlias)
            }
            if (!isSearch && !category.isNullOrBlank()) {
                parts += copy.categoryFormat(category)
            }
            if (isNew && !isSearch) {
                parts += copy.newMark
            }
            return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
        }

        /**
         * Spoken label for TalkBack: app name + meaningful qualifier(s),
         * NEVER the package name. Guarantees personal and work copies have
         * distinct descriptions.
         */
        fun buildContentDescription(
            label: String,
            isWork: Boolean,
            isHidden: Boolean,
            isNew: Boolean,
            extraQualifier: String?,
            copy: DrawerCopy = DrawerCopy(),
        ): String {
            if (!extraQualifier.isNullOrBlank()) {
                return "$label, $extraQualifier"
            }
            val qualifiers = mutableListOf<String>()
            if (isHidden) qualifiers += copy.hidden
            if (isWork) qualifiers += copy.work
            if (isNew) qualifiers += copy.newMark
            return if (qualifiers.isEmpty()) {
                label
            } else {
                "$label, ${qualifiers.joinToString(", ")}"
            }
        }

        /** Hidden apps match ONLY on exact full-name match (case-insensitive). */
        fun findExactHiddenMatches(
            hiddenApplications: List<DikcizLaunchableApp>,
            parsed: DikcizParsedQuery,
        ): List<DikcizLaunchableApp> {
            val needle = parsed.text.trim()
            if (needle.isEmpty()) return emptyList()
            return hiddenApplications.filter { app ->
                !parsed.isExcluded(app.label, app.packageName) &&
                    (app.label.equals(needle, ignoreCase = true) ||
                        app.originalLabel?.equals(needle, ignoreCase = true) == true)
            }
        }

        fun isSearchInProvider(result: DikcizSearchResult): Boolean =
            result.kind == DikcizSearchProviderKind.Web ||
                result.kind == DikcizSearchProviderKind.Muse

        fun orderNonAppResults(
            results: List<DikcizSearchResult>,
        ): List<DikcizSearchResult> {
            val shortcutsAndLocal = mutableListOf<DikcizSearchResult>()
            val searchIn = mutableListOf<DikcizSearchResult>()
            for (result in results) {
                if (isSearchInProvider(result)) {
                    searchIn += result
                } else {
                    shortcutsAndLocal += result
                }
            }
            return shortcutsAndLocal + searchIn
        }

        fun isExactProviderMatch(
            queryText: String,
            result: DikcizSearchResult,
            providerNamesById: Map<String, String>,
        ): Boolean {
            val q = queryText.trim().lowercase(Locale.ROOT)
            if (q.isEmpty()) return false
            val configuredName = providerNamesById[result.providerId]
                ?.trim()?.lowercase(Locale.ROOT)
            val titleLower = result.title.trim().lowercase(Locale.ROOT)
            return result.providerId.equals(q, ignoreCase = true) ||
                configuredName == q ||
                titleLower == q ||
                titleLower == "search in $q" ||
                titleLower == "search $q" ||
                (result.kind == DikcizSearchProviderKind.Web && q == "web") ||
                (result.kind == DikcizSearchProviderKind.Muse && q == "muse")
        }

        private fun splitInitialProviders(
            queryText: String,
            hasApps: Boolean,
            results: List<DikcizSearchResult>,
            providerNamesById: Map<String, String>,
        ): Pair<DikcizSearchResult?, List<DikcizSearchResult>> {
            val ordered = orderNonAppResults(results)
            if (!hasApps || queryText.isBlank()) {
                return null to ordered
            }
            val exactIndex = ordered.indexOfFirst {
                isExactProviderMatch(queryText, it, providerNamesById)
            }
            if (exactIndex < 0) return null to ordered
            val exact = ordered[exactIndex]
            val remaining = ordered.filterIndexed { index, _ -> index != exactIndex }
            return exact to remaining
        }

        private fun computeAliasHints(
            apps: List<DikcizLaunchableApp>,
            queryText: String,
            searchAliases: Map<String, String>,
            catalogAliasesByPackage: Map<String, List<DikcizCatalogAliasEntry>>,
        ): Map<String, String> {
            val needle = queryText.trim()
            if (needle.isEmpty()) return emptyMap()
            val prepared = DikcizFuzzySearch.PreparedQuery(needle)
            val aliasesByPkg = mutableMapOf<String, MutableList<String>>()
            for ((token, pkg) in searchAliases) {
                aliasesByPkg.getOrPut(pkg) { mutableListOf() } += token
            }
            val hints = mutableMapOf<String, String>()
            for (app in apps) {
                if (app.originalLabel != null && app.originalLabel != app.label) {
                    continue
                }
                val directMatch = DrawerMatchHighlight.matchedIndices(app.label, needle)
                if (directMatch.isNotEmpty()) continue
                val ownerHit = aliasesByPkg[app.packageName]
                    ?.firstOrNull { token ->
                        token.equals(needle, ignoreCase = true) ||
                            prepared.score(token) != null
                    }
                if (ownerHit != null) {
                    hints[app.serializedTargetKey] = ownerHit
                    continue
                }
                val catalogEntries = catalogAliasesByPackage[
                    DikcizAliasCatalog.basePackageName(app.packageName),
                ].orEmpty()
                val catalogHit = prepared.catalogAliasScore(catalogEntries)?.term
                if (!catalogHit.isNullOrBlank()) {
                    hints[app.serializedTargetKey] = catalogHit
                }
            }
            return hints
        }

        private fun providerResultKey(result: DikcizSearchResult): String =
            "${result.providerId}|${result.kind.persistedValue}|${result.actionId}"
    }
}
