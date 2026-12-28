package org.fossify.home.dikciz.drawer

import java.util.Locale
import org.fossify.home.dikciz.AppTargetKey
import org.fossify.home.dikciz.DikcizCategoryPreview
import org.fossify.home.dikciz.DikcizLaunchableApp
import org.fossify.home.dikciz.DrawerAppSortMode
import org.fossify.home.dikciz.DrawerBrowseMode
import org.fossify.home.dikciz.DrawerCategoryOrderMode
import org.fossify.home.dikciz.DrawerSectionCollapseMode

/** Localized titles of the two sections that are not categories. */
internal data class DrawerSectionTitles(
    val work: String = "Work",
    val ungrouped: String = "Ungrouped",
)

internal data class DrawerGroupedPlan(
    val items: List<DrawerItem>,
    /** Section key to header/card position, in list order. */
    val sectionPositions: Map<String, Int>,
)

/**
 * Grouped browse planning: category sections (NS-3,
 * DW-10 quick-look) and Category Items cards (DW-10).
 * Pure.
 *
 * Section keys are the filter keys (`category.<id>`,
 * `work`, `ungrouped`). Order: categories as [DrawerSort]
 * orders them (configured order for existing installs),
 * then Work (work copies in no category, under the pause
 * switch), then Ungrouped, always last. Inside a section
 * the apps keep the chosen sort (A-Z for existing
 * installs). An app in several categories appears in
 * each, with its own stable id, and is spoken with its
 * category so the two rows do not sound alike. Hidden
 * and archived apps never reach here: the host filters
 * the catalogue, so previews cannot leak them (I-11).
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

    /** Below two categories, under a filter or while searching: flat. */
    fun isGrouped(
        mode: DrawerBrowseMode,
        applications: List<DikcizLaunchableApp>,
        categories: List<DrawerCategory>,
        filter: DrawerChip,
        query: String,
    ): Boolean = mode == DrawerBrowseMode.Grouped &&
        filter == DrawerChip.All &&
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

    private data class SectionData(
        val key: String,
        val title: String,
        val categoryId: String?,
        val apps: List<DikcizLaunchableApp>,
        val leading: DrawerItem? = null,
    )

    private class Assembled(
        val sections: List<SectionData>,
        val repeated: Set<String>,
    )

    private fun assemble(
        applications: List<DikcizLaunchableApp>,
        categories: List<DrawerCategory>,
        locale: Locale,
        titles: DrawerSectionTitles,
        workPauseRow: DrawerItem.WorkPauseRow?,
        appSort: DrawerAppSortMode,
        categoryOrder: DrawerCategoryOrderMode,
        sortInputs: DrawerSortInputs,
    ): Assembled {
        val ordered = DrawerSort.sortApps(
            applications, appSort, sortInputs, locale,
        )
        val grouped = HashSet<String>()
        val repeated = HashSet<String>()
        categories.forEach { category ->
            category.memberKeys.forEach { if (!grouped.add(it)) repeated += it }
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
        val sections = mutableListOf<SectionData>()
        orderedCategories.forEach { category ->
            sections += SectionData(
                key = DrawerChip.Category(category).key,
                title = category.title,
                categoryId = category.id,
                apps = membersByCategoryId.getValue(category.id),
            )
        }
        val loose = ordered.filter { it.serializedTargetKey !in grouped }
        val (work, personal) = loose.partition(::isWork)
        if (work.isNotEmpty() || workPauseRow != null) {
            sections += SectionData(
                DrawerChip.Work.key, titles.work, null, work,
                leading = workPauseRow,
            )
        }
        if (personal.isNotEmpty()) {
            sections += SectionData(
                DrawerChip.Ungrouped.key, titles.ungrouped, null, personal,
            )
        }
        return Assembled(sections, repeated)
    }

    /**
     * Top sorted members as the quick-look preview, through
     * [DikcizCategoryPreview.compute] so its hidden/archived
     * exclusion and copy dedupe hold here too. Rank stands
     * in for frecency: the preview is the section's own
     * sorted head, whatever sort the owner chose.
     */
    private fun previewApps(
        apps: List<DikcizLaunchableApp>,
        previewExcludedKeys: Set<String> = emptySet(),
    ): List<DikcizLaunchableApp> {
        // B3 (I-11): don't-learn copies never appear in
        // quick-look or card previews, icon or spoken.
        val visible = apps.filter {
            it.serializedTargetKey !in previewExcludedKeys
        }
        if (visible.isEmpty()) return emptyList()
        val apps = visible
        val byComponent = apps.associateBy { it.serializedTargetKey }
        return DikcizCategoryPreview.compute(
            apps.mapIndexed { index, app ->
                DikcizCategoryPreview.Member(
                    label = app.label,
                    component = app.serializedTargetKey,
                    frecency = (apps.size - index).toDouble(),
                )
            },
        ).mapNotNull { byComponent[it.component] }
    }

    /**
     * Category Sections. [collapseMode] decides what a
     * section shows before the owner touches it:
     * Remember folds [collapsed] (persisted), Collapsed
     * folds everything not in [expanded] (this opening
     * only), OneRow peeks the first [columns] apps of
     * everything not in [expanded] with a `+N` row.
     * Folded and peeking headers carry the 4-icon
     * quick-look preview.
     */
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
        hasCategorySuggestions: Boolean = false,
        appSort: DrawerAppSortMode = DrawerAppSortMode.Alphabetical,
        categoryOrder: DrawerCategoryOrderMode =
            DrawerCategoryOrderMode.Custom,
        sortInputs: DrawerSortInputs = DrawerSortInputs.EMPTY,
        collapseMode: DrawerSectionCollapseMode =
            DrawerSectionCollapseMode.Remember,
        expanded: Set<String> = emptySet(),
        columns: Int = 4,
        previewExcludedKeys: Set<String> = emptySet(),
    ): DrawerGroupedPlan {
        val assembled = assemble(
            applications, categories, locale, titles, workPauseRow,
            appSort, categoryOrder, sortInputs,
        )
        val items = mutableListOf<DrawerItem>()
        val positions = linkedMapOf<String, Int>()
        assembled.sections.forEach { section ->
            val peek = collapseMode == DrawerSectionCollapseMode.OneRow &&
                section.key !in expanded
            val folded = when (collapseMode) {
                DrawerSectionCollapseMode.Remember ->
                    section.key in collapsed
                DrawerSectionCollapseMode.Collapsed ->
                    section.key !in expanded
                DrawerSectionCollapseMode.OneRow -> false
            }
            val shown = when {
                folded -> emptyList()
                peek -> section.apps.take(columns.coerceAtLeast(1))
                else -> section.apps
            }
            val more = if (peek) {
                (section.apps.size - shown.size).coerceAtLeast(0)
            } else {
                0
            }
            positions[section.key] = items.size
            items += DrawerItem.CategorySectionHeader(
                sectionKey = section.key,
                title = section.title,
                count = section.apps.size,
                collapsed = folded,
                categoryId = section.categoryId,
                showSuggest = hasCategorySuggestions &&
                    section.key == DrawerChip.Ungrouped.key,
                previewApps = if (folded || peek) {
                    previewApps(section.apps, previewExcludedKeys)
                } else {
                    emptyList()
                },
                peekMoreCount = more,
            )
            if (folded) return@forEach
            section.leading?.let { items += it }
            shown.forEach { app ->
                val spokenSection = section.title.takeIf {
                    app.serializedTargetKey in assembled.repeated
                }
                items += appEntry(
                    app, section.key, spokenSection, isGrid, inputs, copy,
                )
            }
            if (more > 0) {
                items += DrawerItem.SectionMoreRow(section.key, more)
            }
        }
        return DrawerGroupedPlan(items, positions)
    }

    /**
     * Category Items: a card grid, or one opened category
     * inline under its detail header. An [openedSectionKey]
     * that no longer exists falls back to the grid, so a
     * category deleted under the open drawer never strands
     * the owner on an empty detail.
     */
    fun buildCategoryItems(
        applications: List<DikcizLaunchableApp>,
        categories: List<DrawerCategory>,
        isGrid: Boolean,
        locale: Locale,
        inputs: DrawerSearchInputs,
        copy: DrawerCopy = DrawerCopy(),
        titles: DrawerSectionTitles = DrawerSectionTitles(),
        workPauseRow: DrawerItem.WorkPauseRow? = null,
        hasCategorySuggestions: Boolean = false,
        appSort: DrawerAppSortMode = DrawerAppSortMode.Alphabetical,
        categoryOrder: DrawerCategoryOrderMode =
            DrawerCategoryOrderMode.Custom,
        sortInputs: DrawerSortInputs = DrawerSortInputs.EMPTY,
        openedSectionKey: String? = null,
        previewExcludedKeys: Set<String> = emptySet(),
    ): DrawerGroupedPlan {
        val assembled = assemble(
            applications, categories, locale, titles, workPauseRow,
            appSort, categoryOrder, sortInputs,
        )
        val opened = assembled.sections
            .firstOrNull { it.key == openedSectionKey }
        val items = mutableListOf<DrawerItem>()
        val positions = linkedMapOf<String, Int>()
        if (opened == null) {
            assembled.sections.forEach { section ->
                val preview = previewApps(
                    section.apps, previewExcludedKeys,
                )
                positions[section.key] = items.size
                items += DrawerItem.CategoryCardEntry(
                    sectionKey = section.key,
                    title = section.title,
                    count = section.apps.size,
                    categoryId = section.categoryId,
                    previewApps = preview,
                    contentDescription = DikcizCategoryPreview.talkBackLabel(
                        section.title,
                        section.apps.size,
                        preview.map { it.label },
                    ),
                )
            }
            return DrawerGroupedPlan(items, positions)
        }
        positions[opened.key] = 0
        items += DrawerItem.CategoryDetailHeader(
            sectionKey = opened.key,
            title = opened.title,
            count = opened.apps.size,
            categoryId = opened.categoryId,
            showSuggest = hasCategorySuggestions &&
                opened.key == DrawerChip.Ungrouped.key,
        )
        opened.leading?.let { items += it }
        opened.apps.forEach { app ->
            val spokenSection = opened.title.takeIf {
                app.serializedTargetKey in assembled.repeated
            }
            items += appEntry(
                app, opened.key, spokenSection, isGrid, inputs, copy,
            )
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
