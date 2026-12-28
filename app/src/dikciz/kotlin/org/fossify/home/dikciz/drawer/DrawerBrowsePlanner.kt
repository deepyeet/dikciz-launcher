package org.fossify.home.dikciz.drawer

import java.util.Locale
import org.fossify.home.dikciz.AppTargetKey
import org.fossify.home.dikciz.DikcizLaunchableApp
import org.fossify.home.dikciz.DrawerAppSortMode
import org.fossify.home.dikciz.DrawerBrowseMode
import org.fossify.home.dikciz.DrawerCategoryOrderMode

/** Localized titles of the two sections that are not categories. */
internal data class DrawerSectionTitles(
    val work: String = "Work",
    val ungrouped: String = "Ungrouped",
)

internal data class DrawerGroupedPlan(
    val items: List<DrawerItem>,
    /** Section key to header position, in list order. */
    val sectionPositions: Map<String, Int>,
)

/**
 * NS-3: the app list as icon sections, one per category. Pure.
 *
 * Section keys are the chip keys (`category.<id>`, `work`,
 * `ungrouped`), so a jump chip and its header share one name.
 * Order: categories as [DrawerSort] orders them (configured
 * order for existing installs), then Work (work copies in no
 * category, under the pause switch), then Ungrouped, always
 * last. Inside a section the apps keep the chosen sort
 * (A-Z for existing installs). An app in several
 * categories appears in each, with its own stable id, and is
 * spoken with its category so the two rows do not sound alike.
 */
internal object DrawerBrowsePlanner {
    const val MINIMUM_CATEGORIES = 2

    /** Grouping needs at least two categories that hold a listed app. */
    fun groupingAvailable(
        applications: List<DikcizLaunchableApp>,
        categories: List<DrawerCategory>,
    ): Boolean {
        if (categories.size < MINIMUM_CATEGORIES) return false
        val listed = applications.mapTo(HashSet()) { it.serializedTargetKey }
        return categories.asSequence()
            .filter { category -> category.memberKeys.any { it in listed } }
            .take(MINIMUM_CATEGORIES)
            .count() == MINIMUM_CATEGORIES
    }

    /** Below two categories, under a filter chip or while searching: A–Z. */
    fun isGrouped(
        mode: DrawerBrowseMode,
        applications: List<DikcizLaunchableApp>,
        categories: List<DrawerCategory>,
        chip: DrawerChip,
        query: String,
    ): Boolean = mode == DrawerBrowseMode.Grouped &&
        chip == DrawerChip.All &&
        query.isBlank() &&
        groupingAvailable(applications, categories)

    /** The sections [build] would emit, without building the rows. */
    fun sectionKeys(
        applications: List<DikcizLaunchableApp>,
        categories: List<DrawerCategory>,
        hasWorkRow: Boolean,
    ): Set<String> {
        val listed = applications.mapTo(HashSet()) { it.serializedTargetKey }
        val grouped = categories.flatMapTo(HashSet()) { it.memberKeys }
        val keys = linkedSetOf<String>()
        categories.forEach { category ->
            if (category.memberKeys.any { it in listed }) {
                keys += DrawerChip.Category(category).key
            }
        }
        val loose = applications.filter { it.serializedTargetKey !in grouped }
        if (hasWorkRow || loose.any(::isWork)) keys += DrawerChip.Work.key
        if (loose.any { !isWork(it) }) keys += DrawerChip.Ungrouped.key
        return keys
    }

    fun build(
        applications: List<DikcizLaunchableApp>,
        categories: List<DrawerCategory>,
        isGrid: Boolean,
        locale: Locale,
        inputs: DrawerSearchInputs,
        copy: DrawerCopy = DrawerCopy(),
        titles: DrawerSectionTitles = DrawerSectionTitles(),
        collapsed: Set<String> = emptySet(),
        workPauseRow: DrawerItem.WorkPauseRow? = null,
        /** NS-4: classifier suggestions exist for Ungrouped. */
        hasCategorySuggestions: Boolean = false,
        /** DW-9: absent organisation is alphabetical + custom. */
        appSort: DrawerAppSortMode = DrawerAppSortMode.Alphabetical,
        categoryOrder: DrawerCategoryOrderMode =
            DrawerCategoryOrderMode.Custom,
        sortInputs: DrawerSortInputs = DrawerSortInputs.EMPTY,
    ): DrawerGroupedPlan {
        // One sorted order; every section filters it, so a
        // repeated app holds the same relative place in each
        // of its sections and the plan is frozen by inputs.
        val ordered = DrawerSort.sortApps(
            applications, appSort, sortInputs, locale,
        )
        val grouped = HashSet<String>()
        val repeated = HashSet<String>()
        categories.forEach { category ->
            category.memberKeys.forEach { if (!grouped.add(it)) repeated += it }
        }
        val items = mutableListOf<DrawerItem>()
        val positions = linkedMapOf<String, Int>()

        fun section(
            key: String,
            title: String,
            categoryId: String?,
            apps: List<DikcizLaunchableApp>,
            leading: DrawerItem? = null,
        ) {
            val folded = key in collapsed
            positions[key] = items.size
            items += DrawerItem.CategorySectionHeader(
                sectionKey = key,
                title = title,
                count = apps.size,
                collapsed = folded,
                categoryId = categoryId,
                showSuggest = hasCategorySuggestions &&
                    key == DrawerChip.Ungrouped.key,
            )
            if (folded) return
            leading?.let { items += it }
            apps.forEach { app ->
                val spokenSection = title.takeIf { app.serializedTargetKey in repeated }
                items += appEntry(app, key, spokenSection, isGrid, inputs, copy)
            }
        }

        val membersByCategoryId = categories.associate { category ->
            category.id to ordered.filter {
                it.serializedTargetKey in category.memberKeys
            }
        }
        val orderedCategories = DrawerSort.sortCategories(
            categories.filter {
                membersByCategoryId[it.id].orEmpty().isNotEmpty()
            },
            membersByCategoryId,
            categoryOrder,
            sortInputs,
            locale,
        )
        orderedCategories.forEach { category ->
            section(
                DrawerChip.Category(category).key,
                category.title,
                category.id,
                membersByCategoryId.getValue(category.id),
            )
        }
        val loose = ordered.filter { it.serializedTargetKey !in grouped }
        val (work, personal) = loose.partition(::isWork)
        if (work.isNotEmpty() || workPauseRow != null) {
            section(DrawerChip.Work.key, titles.work, null, work, leading = workPauseRow)
        }
        if (personal.isNotEmpty()) {
            section(DrawerChip.Ungrouped.key, titles.ungrouped, null, personal)
        }
        return DrawerGroupedPlan(items, positions)
    }

    /** The section a list position belongs to; the first one above it all. */
    fun sectionAt(sectionPositions: Map<String, Int>, position: Int): String? {
        var found: String? = sectionPositions.keys.firstOrNull()
        for ((key, start) in sectionPositions) {
            if (start > position) break
            found = key
        }
        return found
    }

    private fun appEntry(
        app: DikcizLaunchableApp,
        sectionKey: String,
        spokenSection: String?,
        isGrid: Boolean,
        inputs: DrawerSearchInputs,
        copy: DrawerCopy,
    ): DrawerItem.AppEntry {
        val work = isWork(app)
        val isNew = app.packageName in inputs.newAppPackages
        // The header names the category; a row never repeats it.
        val subtitle = if (isGrid) {
            null
        } else {
            DrawerQuerySession.buildMeaningfulSubtitle(
                app = app,
                isWork = work,
                isHidden = false,
                isNew = isNew,
                category = null,
                matchedAlias = null,
                isSearch = false,
                copy = copy,
            )
        }
        val spoken = DrawerQuerySession.buildContentDescription(
            label = app.label,
            isWork = work,
            isHidden = false,
            isNew = isNew,
            extraQualifier = subtitle,
            copy = copy,
        )
        return DrawerItem.AppEntry(
            app = app,
            grid = isGrid,
            subtitle = subtitle,
            contentDescription = spokenSection
                ?.let { "$spoken, ${copy.categoryFormat(it)}" }
                ?: spoken,
            isNew = isNew,
            isWork = work,
            stableId = DrawerItem.stableHash(
                "app:${if (isGrid) "g" else "l"}:$sectionKey:${app.serializedTargetKey}",
            ),
        )
    }

    private fun isWork(app: DikcizLaunchableApp): Boolean =
        app.userSerialNumber != AppTargetKey.PERSONAL_USER_SERIAL
}
