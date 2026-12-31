package org.fossify.home.dikciz

/**
 * Applies sure classifications to the owner's categories
 * (DW-7, plan section 4.2): the one-time organisation of a
 * fresh install, an explicit taxonomy switch, and a single
 * newly installed app.
 *
 * All three obey the same rules. Only
 * [DikcizCategoryTierV2.autoAssignEligible] verdicts move
 * anything, and known-apps verdicts only while
 * `launcher.knownApps.autoFile` is on (the
 * default); off, they are suggestions only. Manual pins are never moved or removed. A
 * hand-removed or dismissed (category, copy) pair is never
 * re-added. A category holds at most
 * [DikcizCategoriesConfiguration.MAXIMUM_COMPONENTS]
 * members (the rest stay ungrouped) and there are never
 * more than [DikcizCategoriesConfiguration.MAXIMUM_CATEGORIES]
 * categories. Hidden, archived and don't-learn apps are
 * left exactly where they are.
 *
 * Pure: callers pass a configuration and get one back, so
 * one journaled save makes the whole change one undo step.
 */
internal data class DikcizOrganizeApp(
    /** Serialized target key: work copies stay distinct. */
    val component: String,
    val packageName: String,
    val label: String,
    /** The app-only verdict ([DikcizCategoryClassifierV2.appVerdict]). */
    val verdict: DikcizCategoryVerdict,
    val frecency: Double = 0.0,
)

internal data class DikcizTaxonomySwitchPreview(
    /** Apps that had no category and get one. */
    val assignedCount: Int,
    /** Apps that had categories and end in different ones. */
    val movedCount: Int,
    /** Pinned memberships carried over unchanged. */
    val pinnedKeptCount: Int,
    /** Apps in no category afterwards. */
    val ungroupedCount: Int,
    /** Apps left out because a category or the list was full. */
    val cappedOverflowCount: Int,
)

internal data class DikcizTaxonomySwitchPlan(
    val configuration: HomeConfiguration,
    val preview: DikcizTaxonomySwitchPreview,
)

internal object DikcizCategoryAutoOrganizer {
    private class Placement(
        val categories: List<DikcizAppCategory>,
        val cappedOverflow: Int,
    )

    /**
     * Fresh install: file every still-ungrouped app the
     * classifier is sure about under the chosen axis.
     * Returns [configuration] itself when there is nothing
     * to add.
     */
    fun organizeFresh(
        configuration: HomeConfiguration,
        apps: List<DikcizOrganizeApp>,
    ): HomeConfiguration {
        val axis = configuration.drawerOrganization.taxonomyAxis
        if (axis == null || axis == DikcizTaxonomyAxis.None) {
            return configuration
        }
        return addUngrouped(configuration, apps, axis, createMissing = true)
            ?: configuration
    }

    /**
     * One newly installed app. Null when it must not be
     * filed: auto-categorising off, axis `none`, not a sure
     * verdict, already placed, excluded or full. With no
     * axis chosen it only joins an existing category and
     * never creates one.
     */
    fun classifyNewApp(
        configuration: HomeConfiguration,
        apps: List<DikcizOrganizeApp>,
    ): HomeConfiguration? {
        val organization = configuration.drawerOrganization
        if (!organization.effectiveAutoCategorizeNewApps ||
            organization.taxonomyAxis == DikcizTaxonomyAxis.None
        ) {
            return null
        }
        return addUngrouped(
            configuration,
            apps,
            organization.taxonomyAxis ?: DikcizTaxonomyAxis.Purpose,
            createMissing = organization.taxonomyAxis != null,
        )
    }

    /**
     * The explicit switch to [targetAxis]: keep every pin,
     * refile the other apps, drop categories left empty.
     * The returned configuration is what Apply saves; the
     * preview counts describe exactly that configuration.
     */
    fun planSwitch(
        configuration: HomeConfiguration,
        targetAxis: DikcizTaxonomyAxis,
        apps: List<DikcizOrganizeApp>,
    ): DikcizTaxonomySwitchPlan {
        // 1. Materialise and dedupe (app groups untouched).
        val before = DikcizCategories.effective(configuration)
        val visible = visible(configuration, apps)
        val refiled = visible.mapTo(mutableSetOf()) {
            dikcizCopyKey(it.component)
        }
        val pins = configuration.categoryOrganization
        // 2. Pins stay; so do members that are not being
        // refiled (hidden or not installed).
        val stripped = before.map { category ->
            category.copy(
                components = category.components.filter {
                    pins.isPinned(category.id, it) ||
                        dikcizCopyKey(it) !in refiled
                },
            )
        }
        // 3-5. Refile the unpinned apps under the caps.
        val unpinned = visible.filterNot { isPinnedAnywhere(pins, it) }
        val placement = place(
            configuration, stripped, unpinned, targetAxis,
            createMissing = true,
        )
        // 6. Unpinned categories left with no member go.
        val categories = placement.categories.filter { category ->
            category.components.isNotEmpty() ||
                pins.pinnedMemberships.any { it.categoryId == category.id }
        }
        val next = DikcizCategories
            .withCategories(configuration, categories)
            .copy(
                categoryOrganization = pins.copy(
                    drawerBrowseMode = browseMode(configuration, targetAxis),
                ),
                drawerOrganization = configuration.drawerOrganization
                    .copy(taxonomyAxis = targetAxis),
            )
        // 7. The caller previews, then saves `next` once.
        return DikcizTaxonomySwitchPlan(
            next,
            preview(before, categories, pins, visible, placement),
        )
    }

    private fun browseMode(
        configuration: HomeConfiguration,
        targetAxis: DikcizTaxonomyAxis,
    ): DrawerBrowseMode? {
        val current = configuration.categoryOrganization.drawerBrowseMode
        val previousAxis = configuration.drawerOrganization.taxonomyAxis
        return when {
            targetAxis == DikcizTaxonomyAxis.None ->
                DrawerBrowseMode.Alphabetical
            // Leaving `none` or never chosen: show the groups.
            current == null || previousAxis == DikcizTaxonomyAxis.None ->
                DrawerBrowseMode.Grouped
            else -> current
        }
    }

    private fun preview(
        before: List<DikcizAppCategory>,
        after: List<DikcizAppCategory>,
        pins: DikcizCategoryOrganization,
        visible: List<DikcizOrganizeApp>,
        placement: Placement,
    ): DikcizTaxonomySwitchPreview {
        val previous = membershipByCopy(before)
        val current = membershipByCopy(after)
        val copies = visible.map { dikcizCopyKey(it.component) }
        return DikcizTaxonomySwitchPreview(
            assignedCount = copies.count {
                it !in previous && it in current
            },
            movedCount = copies.count {
                it in previous && it in current && previous[it] != current[it]
            },
            pinnedKeptCount = after.sumOf { category ->
                category.components.count {
                    pins.isPinned(category.id, it)
                }
            },
            ungroupedCount = copies.count { it !in current },
            cappedOverflowCount = placement.cappedOverflow,
        )
    }

    private fun membershipByCopy(
        categories: List<DikcizAppCategory>,
    ): Map<String, Set<String>> = categories
        .flatMap { category ->
            category.components.map { dikcizCopyKey(it) to category.id }
        }
        .groupBy({ it.first }, { it.second })
        .mapValues { it.value.toSet() }

    /** Additive filing of apps that are in no category yet. */
    private fun addUngrouped(
        configuration: HomeConfiguration,
        apps: List<DikcizOrganizeApp>,
        axis: DikcizTaxonomyAxis,
        createMissing: Boolean,
    ): HomeConfiguration? {
        val before = DikcizCategories.effective(configuration)
        val grouped = DikcizCategories.groupedCopyKeys(before)
        val pins = configuration.categoryOrganization
        val ungrouped = visible(configuration, apps).filterNot {
            dikcizCopyKey(it.component) in grouped ||
                isPinnedAnywhere(pins, it)
        }
        val after = place(
            configuration, before, ungrouped, axis, createMissing,
        ).categories
        return if (after == before) {
            null
        } else {
            DikcizCategories.withCategories(configuration, after)
        }
    }

    private fun visible(
        configuration: HomeConfiguration,
        apps: List<DikcizOrganizeApp>,
    ): List<DikcizOrganizeApp> {
        val blocked = configuration.frecency.hiddenPackages +
            configuration.frecency.dontLearnPackages
        return apps.filter { it.packageName !in blocked }
            .distinctBy { dikcizCopyKey(it.component) }
    }

    private fun isPinnedAnywhere(
        pins: DikcizCategoryOrganization,
        app: DikcizOrganizeApp,
    ): Boolean {
        val copy = dikcizCopyKey(app.component)
        return pins.pinnedMemberships.any {
            dikcizCopyKey(it.component) == copy
        }
    }

    /**
     * Adds each sure app of [apps] to the category for its
     * bucket, most used first then A-Z, creating
     * categories in the axis' own order when allowed,
     * except buckets only known-apps answers want, which
     * open last so they never take a stronger tier's slot.
     */
    private fun place(
        configuration: HomeConfiguration,
        categories: List<DikcizAppCategory>,
        apps: List<DikcizOrganizeApp>,
        axis: DikcizTaxonomyAxis,
        createMissing: Boolean,
    ): Placement {
        val byBucket = apps
            .filter { app ->
                app.verdict.tier.autoAssignEligible &&
                    (app.verdict.tier !=
                        DikcizCategoryTierV2.KNOWN_APP ||
                        configuration.knownApps
                            .effectiveAutoFile)
            }
            .groupBy { app ->
                app.verdict.domain?.let { DikcizTaxonomy.project(it, axis) }
            }
        val result = categories.toMutableList()
        var overflow = 0
        // Stronger evidence first at both caps: a bucket
        // only known-apps answers want opens after every
        // bucket a stronger tier wants, and inside a
        // bucket known answers sort after stronger ones,
        // so the table can never displace them.
        val orderedBuckets = DikcizTaxonomy.buckets(axis)
            .sortedBy { bucket ->
                val id = DikcizCategories.covering(result, bucket)
                    ?.id
                    ?: DikcizCategories.newCategoryId(bucket, result)
                val wanted = byBucket[bucket].orEmpty()
                    .filterNot { isDeclined(configuration, id, it) }
                wanted.isNotEmpty() && wanted.all {
                    it.verdict.tier ==
                        DikcizCategoryTierV2.KNOWN_APP
                }
            }
        for (bucket in orderedBuckets) {
            val wanted = byBucket[bucket] ?: continue
            val existing = DikcizCategories.covering(result, bucket)
            if (existing == null && !createMissing) continue
            val id = existing?.id
                ?: DikcizCategories.newCategoryId(bucket, result)
            val allowed = wanted
                .filterNot { isDeclined(configuration, id, it) }
                .sortedWith(
                    compareBy<DikcizOrganizeApp> {
                        it.verdict.tier ==
                            DikcizCategoryTierV2.KNOWN_APP
                    }
                        .thenByDescending { it.frecency }
                        .thenBy { it.label.lowercase() }
                        .thenBy { it.component },
                )
            if (allowed.isEmpty()) continue
            // A category about to be dropped as empty does
            // not count against the list cap.
            val occupied = result.count { it.components.isNotEmpty() }
            val opensSlot = existing == null || existing.components.isEmpty()
            val room = if (opensSlot &&
                occupied >= DikcizCategoriesConfiguration.MAXIMUM_CATEGORIES
            ) {
                0
            } else {
                DikcizCategoriesConfiguration.MAXIMUM_COMPONENTS -
                    (existing?.components?.size ?: 0)
            }
            val added = allowed.take(room.coerceAtLeast(0))
                .map { it.component }
            overflow += allowed.size - added.size
            if (added.isEmpty()) continue
            if (existing == null) {
                result += DikcizAppCategory(id, bucket, added)
            } else {
                result[result.indexOf(existing)] = existing.copy(
                    components = existing.components + added,
                )
            }
        }
        return Placement(capped(result), overflow)
    }

    /** Empty categories give way first if the list is full. */
    private fun capped(
        categories: List<DikcizAppCategory>,
    ): List<DikcizAppCategory> {
        var excess = categories.size -
            DikcizCategoriesConfiguration.MAXIMUM_CATEGORIES
        if (excess <= 0) return categories
        return categories.filterNot { category ->
            val drop = excess > 0 && category.components.isEmpty()
            if (drop) excess -= 1
            drop
        }
    }

    private fun isDeclined(
        configuration: HomeConfiguration,
        categoryId: String,
        app: DikcizOrganizeApp,
    ): Boolean =
        configuration.drawerOrganization.isExcluded(
            categoryId, app.component,
        ) || configuration.categoryOrganization.isDismissed(
            categoryId, app.component,
        )
}
