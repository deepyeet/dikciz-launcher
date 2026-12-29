package org.fossify.home.dikciz.drawer

import java.util.Locale
import org.fossify.home.dikciz.DikcizCategoryOrganization
import org.fossify.home.dikciz.DikcizDrawerOrganization
import org.fossify.home.dikciz.DikcizLaunchableApp
import org.fossify.home.dikciz.DrawerAppSortMode
import org.fossify.home.dikciz.DrawerBrowseMode
import org.fossify.home.dikciz.DrawerCategoryPresentation
import org.fossify.home.dikciz.DrawerWorkState

/**
 * DW-12: every input the browse plan reads, in one
 * immutable key. A prepared plan is only ever reused
 * when the whole key matches, so a stale plan cannot
 * paint: any catalogue, category, organisation,
 * configuration, fold, profile, hidden-set, frecency,
 * badge, suggestion, filter, opened-category, geometry,
 * font, direction, locale, label, icon or palette change
 * is a different key and rebuilds. The frecency epoch is
 * bumped by the host only when a sort/search input
 * actually changes value, never per opening.
 */
internal data class DrawerPlanKey(
    val appCatalogueGeneration: Int,
    val categories: List<DrawerCategory>,
    val categoryOrganization: DikcizCategoryOrganization,
    val drawerOrganization: DikcizDrawerOrganization,
    val drawerConfig: DikcizDrawerConfiguration,
    val collapsedSections: Set<String>,
    val workState: DrawerWorkState?,
    val hiddenPackagesHash: Int,
    val frecencyEpoch: Long,
    val newAppPackages: Set<String>,
    val hasCategorySuggestions: Boolean,
    val activeFilterKey: String,
    val openedCategoryId: String?,
    val widthPx: Int,
    val fontScale: Float,
    val layoutDirection: Int,
    val locale: Locale,
    val labelLines: Int,
    val iconSize: Int,
    val paletteId: Int,
    // B3: don't-learn copies excluded from previews.
    val previewExcludedKeys: Set<String> = emptySet(),
)

/**
 * Host-owned key inputs the view cannot see itself:
 * catalogue generation, the hidden-set hash and the
 * frecency epoch. The host republishes them whenever
 * one changes; the view folds them into [DrawerPlanKey].
 */
internal data class DrawerWarmKeyInputs(
    val appCatalogueGeneration: Int = 0,
    val hiddenPackagesHash: Int = 0,
    val frecencyEpoch: Long = 0L,
)

/**
 * One immutable browse plan: everything
 * [DikcizAppDrawerView] needs to paint the zero-query
 * list without planning, collating or notifying.
 * The suggestions strip row is deliberately not part of
 * the plan; the view prepends it, so suggestion churn
 * never invalidates the browse plan.
 */
internal data class DrawerPreparedPlan(
    val key: DrawerPlanKey,
    val items: List<DrawerItem>,
    val sectionPositions: Map<String, Int>,
    val browseSectionPositions: Map<String, Int>,
    val letters: List<String>,
    val isGrouped: Boolean,
    val layout: DrawerEffectiveLayout,
    val spanCount: Int,
    val appCount: Int,
    // B1: the exact list and sort inputs this plan was
    // built from. A key hit is only trusted when both
    // still equal the opening's, so a plan prewarmed
    // from a stale list can never paint.
    val sourceApplications: List<DikcizLaunchableApp> =
        emptyList(),
    val sortInputs: DrawerSortInputs = DrawerSortInputs.EMPTY,
    /** D29-11: the Filter map, when built off main with the plan. */
    val minimap: DrawerMinimap? = null,
)

/**
 * The single retained prepared plan. Written off-main by
 * the host prewarm, read on main at open; key equality
 * is the only invalidation, plus explicit eviction on
 * trim. One plan is enough: the next opening is the
 * only one worth warming.
 */
internal class DrawerWarmCache {
    @Volatile
    private var plan: DrawerPreparedPlan? = null

    fun get(key: DrawerPlanKey): DrawerPreparedPlan? =
        plan?.takeIf { it.key == key }

    /**
     * D29-11: the map of the retained plan, only when it was
     * built from exactly these inputs; the active filter and
     * opened category do not change the map.
     */
    fun minimapFor(
        applications: List<DikcizLaunchableApp>,
        categories: List<DrawerCategory>,
        sortInputs: DrawerSortInputs,
        excludedKeys: Set<String>,
    ): DrawerMinimap? = plan?.takeIf {
        it.sourceApplications == applications &&
            it.key.categories == categories &&
            it.sortInputs == sortInputs &&
            it.key.previewExcludedKeys == excludedKeys
    }?.minimap

    /** B1: key hit plus exact source list and sort inputs. */
    fun get(
        key: DrawerPlanKey,
        applications: List<DikcizLaunchableApp>,
        sortInputs: DrawerSortInputs,
    ): DrawerPreparedPlan? = plan?.takeIf {
        it.key == key &&
            it.sourceApplications == applications &&
            it.sortInputs == sortInputs
    }

    fun store(prepared: DrawerPreparedPlan) {
        plan = prepared
    }

    fun evict() {
        plan = null
    }

    /** TRIM_MEMORY_UI_HIDDEN and worse: drop the plan. */
    fun trimMemory() = evict()

    internal val retainedKey: DrawerPlanKey?
        get() = plan?.key
}

/**
 * Everything [DrawerBrowsePlanBuilder] reads, captured
 * on the main thread as immutable snapshots so the
 * build itself can run on the catalogue executor.
 */
internal data class DrawerBrowseInputs(
    val key: DrawerPlanKey,
    val applications: List<DikcizLaunchableApp>,
    val filteredApplications: List<DikcizLaunchableApp>,
    val categories: List<DrawerCategory>,
    val browseMode: DrawerBrowseMode,
    val activeFilter: DrawerChip,
    val openedCategoryKey: String?,
    val collapsedSections: Set<String>,
    val expandedSections: Set<String>,
    val workState: DrawerWorkState?,
    val hasCategorySuggestions: Boolean,
    val organization: DikcizDrawerOrganization,
    val sortInputs: DrawerSortInputs,
    val searchInputs: DrawerSearchInputs,
    val copy: DrawerCopy,
    val titles: DrawerSectionTitles,
    val emptyMessage: String?,
    val layout: DrawerEffectiveLayout,
    val cardColumns: Int,
    val locale: Locale,
    val previewExcludedKeys: Set<String> = emptySet(),
    /** D29-11: set off main only, so opening never pays for the map. */
    val gestureSpec: DrawerGestureSpec? = null,
)

/**
 * Pure zero-query browse planning: the grouped and flat
 * branches the drawer view used to run on the main
 * thread at every opening, extracted so the host can
 * precompute them off-main. Searching never goes
 * through here; a typed query plans per keystroke as
 * before.
 */
internal object DrawerBrowsePlanBuilder {
    fun build(inputs: DrawerBrowseInputs): DrawerPreparedPlan {
        val prepared = buildPlan(inputs)
        return prepared.copy(minimap = minimap(inputs, prepared))
    }

    /** D29-11: the gesture's own sectors over [prepared], or null without a spec. */
    fun minimap(
        inputs: DrawerBrowseInputs,
        prepared: DrawerPreparedPlan,
    ): DrawerMinimap? {
        val spec = inputs.gestureSpec ?: return null
        val sectors = DrawerGestureFilterModel.buildSectors(
            applications = inputs.applications,
            categories = inputs.categories,
            sortInputs = inputs.sortInputs,
            maxSectors = spec.maxSectors,
            titles = spec.titles,
            excludedKeys = inputs.previewExcludedKeys,
            locale = inputs.locale,
        )
        return DrawerMinimapModel.build(sectors, prepared)
    }

    private fun buildPlan(inputs: DrawerBrowseInputs): DrawerPreparedPlan {
        val grouped = DrawerBrowsePlanner.isGrouped(
            inputs.browseMode,
            inputs.applications,
            inputs.categories,
            inputs.activeFilter,
            "",
        )
        return if (grouped) {
            buildGrouped(inputs)
        } else {
            buildFlat(inputs)
        }
    }

    private fun buildGrouped(
        inputs: DrawerBrowseInputs,
    ): DrawerPreparedPlan {
        val organization = inputs.organization
        val pauseRow = inputs.workState?.let {
            DrawerItem.WorkPauseRow(it.paused, it.hasHomeRole)
        }
        val itemsPresentation =
            organization.effectiveCategoryPresentation ==
                DrawerCategoryPresentation.Items
        val plan = if (itemsPresentation) {
            DrawerBrowsePlanner.buildCategoryItems(
                applications = inputs.applications,
                categories = inputs.categories,
                isGrid = inputs.layout.isGrid,
                locale = inputs.locale,
                inputs = inputs.searchInputs,
                copy = inputs.copy,
                titles = inputs.titles,
                workPauseRow = pauseRow,
                hasCategorySuggestions =
                    inputs.hasCategorySuggestions,
                appSort =
                    organization.effectiveWithinCategorySort,
                categoryOrder =
                    organization.effectiveCategoryOrder,
                sortInputs = inputs.sortInputs,
                previewExcludedKeys = inputs.previewExcludedKeys,
                openedSectionKey = inputs.openedCategoryKey,
            )
        } else {
            DrawerBrowsePlanner.build(
                applications = inputs.applications,
                categories = inputs.categories,
                isGrid = inputs.layout.isGrid,
                locale = inputs.locale,
                inputs = inputs.searchInputs,
                copy = inputs.copy,
                titles = inputs.titles,
                collapsed = inputs.collapsedSections,
                workPauseRow = pauseRow,
                hasCategorySuggestions =
                    inputs.hasCategorySuggestions,
                appSort =
                    organization.effectiveWithinCategorySort,
                categoryOrder =
                    organization.effectiveCategoryOrder,
                sortInputs = inputs.sortInputs,
                collapseMode =
                    organization.effectiveSectionCollapseMode,
                expanded = inputs.expandedSections,
                columns = inputs.layout.columns,
                previewExcludedKeys = inputs.previewExcludedKeys,
            )
        }
        // A vanished opened category falls back to the
        // card grid, under the key that names no opened
        // category, so the fallback itself stays warm.
        if (inputs.openedCategoryKey != null &&
            plan.items.none {
                it is DrawerItem.CategoryDetailHeader
            }
        ) {
            return buildGrouped(
                inputs.copy(
                    key = inputs.key.copy(openedCategoryId = null),
                    openedCategoryKey = null,
                ),
            )
        }
        val spanCount = if (
            itemsPresentation && inputs.openedCategoryKey == null
        ) {
            inputs.cardColumns
        } else {
            inputs.layout.columns
        }
        return DrawerPreparedPlan(
            key = inputs.key,
            items = plan.items,
            sectionPositions = plan.sectionPositions,
            browseSectionPositions = emptyMap(),
            letters = emptyList(),
            isGrouped = true,
            layout = inputs.layout,
            spanCount = spanCount,
            appCount = inputs.filteredApplications.size,
            sourceApplications = inputs.applications,
            sortInputs = inputs.sortInputs,
        )
    }

    private fun buildFlat(
        inputs: DrawerBrowseInputs,
    ): DrawerPreparedPlan {
        val (items, sections) =
            DrawerQuerySession.buildBrowseItems(
                applications = inputs.filteredApplications,
                isGrid = inputs.layout.isGrid,
                locale = inputs.locale,
                inputs = inputs.searchInputs,
                copy = inputs.copy,
                workPauseRow = inputs.workState
                    ?.takeIf {
                        inputs.activeFilter == DrawerChip.Work
                    }
                    ?.let {
                        DrawerItem.WorkPauseRow(
                            it.paused, it.hasHomeRole,
                        )
                    },
                // DW-11 Recent reads newest-first, never A-Z.
                appSort = if (
                    inputs.activeFilter == DrawerChip.Recent
                ) {
                    DrawerAppSortMode.Recent
                } else {
                    inputs.organization
                        .effectiveWithinCategorySort
                },
                sortInputs = inputs.sortInputs,
                emptyMessage = inputs.emptyMessage,
            )
        return DrawerPreparedPlan(
            key = inputs.key,
            items = items,
            sectionPositions = emptyMap(),
            browseSectionPositions = sections,
            letters = sections.keys.toList(),
            isGrouped = false,
            layout = inputs.layout,
            spanCount = inputs.layout.columns,
            appCount = inputs.filteredApplications.size,
            sourceApplications = inputs.applications,
            sortInputs = inputs.sortInputs,
        )
    }
}
