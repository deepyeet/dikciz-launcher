package org.fossify.home.dikciz.drawer

import org.fossify.home.dikciz.AppTargetKey
import org.fossify.home.dikciz.DikcizFuzzySearch
import org.fossify.home.dikciz.DikcizLaunchableApp
import org.fossify.home.dikciz.DikcizParsedQuery
import org.fossify.home.dikciz.DikcizSearchGrammar
import org.fossify.home.dikciz.DikcizSearchScope

/** One category as the drawer shows it. */
internal data class DrawerCategory(
    val id: String,
    val title: String,
    /** Serialized target keys, work copies included. */
    val memberKeys: Set<String>,
)

/**
 * PL-4.5 filter chips. A chip filters the list in place; it
 * never writes into the search field.
 */
internal sealed interface DrawerChip {
    data object All : DrawerChip
    data object Work : DrawerChip
    data class Category(val category: DrawerCategory) : DrawerChip
    data object Ungrouped : DrawerChip
    data object Contacts : DrawerChip

    /** DW-11 gesture sector: apps used at least once, newest first. */
    data object Recent : DrawerChip

    /**
     * DW-11 merged tail sector: several categories (and, at
     * the cap, Work/Recent/Ungrouped) behind one swipe row.
     * The union filters exactly like its parts would.
     */
    data class More(
        val categories: List<DrawerCategory>,
        val includeWork: Boolean = false,
        val includeRecent: Boolean = false,
        val includeUngrouped: Boolean = false,
    ) : DrawerChip

    /** Stable identity across category renames. */
    val key: String
        get() = when (this) {
            All -> "all"
            Work -> "work"
            is Category -> "category.${category.id}"
            Ungrouped -> "ungrouped"
            Contacts -> "contacts"
            Recent -> "recent"
            is More -> "more"
        }
}

internal object DrawerChips {
    /** Chips in display order for the apps on screen. */
    fun chips(
        applications: List<DikcizLaunchableApp>,
        categories: List<DrawerCategory>,
        contactsAvailable: Boolean,
    ): List<DrawerChip> = buildList {
        add(DrawerChip.All)
        if (applications.any(::isWork)) add(DrawerChip.Work)
        categories.forEach { add(DrawerChip.Category(it)) }
        if (categories.isNotEmpty() &&
            filter(applications, DrawerChip.Ungrouped, categories).isNotEmpty()
        ) {
            add(DrawerChip.Ungrouped)
        }
        if (contactsAvailable) add(DrawerChip.Contacts)
    }

    fun filter(
        applications: List<DikcizLaunchableApp>,
        chip: DrawerChip,
        categories: List<DrawerCategory>,
        lastUsedMsByPackage: Map<String, Long> = emptyMap(),
    ): List<DikcizLaunchableApp> = when (chip) {
        DrawerChip.All -> applications
        DrawerChip.Work -> applications.filter(::isWork)
        is DrawerChip.Category -> applications.filter {
            it.serializedTargetKey in chip.category.memberKeys
        }
        DrawerChip.Ungrouped -> {
            val grouped = categories.flatMapTo(mutableSetOf()) { it.memberKeys }
            applications.filter { it.serializedTargetKey !in grouped }
        }
        // Contacts are not apps.
        DrawerChip.Contacts -> emptyList()
        DrawerChip.Recent -> applications
            .filter { (lastUsedMsByPackage[it.packageName] ?: 0L) > 0L }
            .sortedWith(
                compareByDescending<DikcizLaunchableApp> {
                    lastUsedMsByPackage[it.packageName] ?: 0L
                }.thenBy { it.label.lowercase() }
                    .thenBy { it.serializedTargetKey },
            )
        is DrawerChip.More -> {
            val memberKeys = chip.categories
                .flatMapTo(mutableSetOf()) { it.memberKeys }
            val grouped = categories
                .flatMapTo(mutableSetOf()) { it.memberKeys }
            applications.filter { app ->
                app.serializedTargetKey in memberKeys ||
                    (chip.includeWork && isWork(app)) ||
                    (chip.includeRecent &&
                        (lastUsedMsByPackage[app.packageName] ?: 0L) > 0L) ||
                    (chip.includeUngrouped &&
                        app.serializedTargetKey !in grouped)
            }
        }
    }

    /**
     * The category chip a typed `g:name` / `in:name` / `tag:name`
     * names, with the same strict matcher the search uses.
     */
    fun typedCategory(
        query: String,
        categories: List<DrawerCategory>,
    ): DrawerCategory? {
        if (query.isBlank()) return null
        val filter = groupText(DikcizSearchGrammar.parse(query)) ?: return null
        val exact = categories.firstOrNull {
            it.title.equals(filter, ignoreCase = true)
        }
        if (exact != null) return exact
        val prepared = DikcizFuzzySearch.PreparedQuery(filter)
        return categories.firstOrNull { prepared.scoreStrict(it.title) != null }
    }

    private fun groupText(parsed: DikcizParsedQuery): String? =
        parsed.groupFilter?.takeIf { it.isNotBlank() }
            ?: parsed.text.takeIf {
                parsed.scope == DikcizSearchScope.Groups && it.isNotBlank()
            }

    /**
     * The query the Contacts chip actually runs: plain text is
     * scoped to contacts without touching the field.
     */
    fun effectiveQuery(query: String, chip: DrawerChip): String {
        if (chip != DrawerChip.Contacts || query.isBlank()) return query
        val parsed = DikcizSearchGrammar.parse(query)
        return if (parsed.scope == null) {
            DikcizSearchScope.Contacts.prefix + query.trim()
        } else {
            query
        }
    }

    private fun isWork(application: DikcizLaunchableApp): Boolean =
        application.userSerialNumber != AppTargetKey.PERSONAL_USER_SERIAL
}
