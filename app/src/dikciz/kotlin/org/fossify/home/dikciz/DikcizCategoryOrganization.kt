package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject

/**
 * `launcher.categoryOrganization` (0.116.0, NS-3): how categories
 * are organised, kept beside `launcher.categories` and
 * `launcher.drawer` rather than inside them. 0.115.0 rejects
 * unknown keys inside those two objects but copies an unknown
 * sibling namespace verbatim, so a downgrade or restore keeps
 * loading. The namespace is omitted entirely when nothing is set
 * (P-3): untouched configs stay byte-identical.
 */
internal enum class DrawerBrowseMode(val persistedValue: String) {
    Grouped("grouped"),
    Alphabetical("alphabetical"),
    ;

    companion object {
        fun fromPersistedValue(value: String): DrawerBrowseMode? =
            entries.firstOrNull { it.persistedValue == value }
    }
}

/** One (category, app copy) pair; an app may be in several categories. */
internal data class DikcizCategoryMembership(
    val categoryId: String,
    /** Serialized target key: a work copy is `pkg/cls#u<serial>`. */
    val component: String,
)

internal data class DikcizCategoryOrganization(
    /** Null on installs from before grouped browsing: they stay A–Z. */
    val drawerBrowseMode: DrawerBrowseMode? = null,
    val pinnedMemberships: List<DikcizCategoryMembership> = emptyList(),
    val dismissedSuggestions: List<DikcizCategoryMembership> = emptyList(),
) {
    val isDefault: Boolean
        get() = this == DikcizCategoryOrganization()

    /** Absent means A–Z: an existing drawer never reorders by itself. */
    val effectiveDrawerBrowseMode: DrawerBrowseMode
        get() = drawerBrowseMode ?: DrawerBrowseMode.Alphabetical

    /**
     * Copy-level: a pin recorded under a stale activity of
     * the same app copy (package + profile serial) still
     * pins that copy (DW-5, invariant I-6).
     */
    fun isPinned(categoryId: String, component: String): Boolean =
        pinnedMemberships.any { pair ->
            pair.categoryId == categoryId &&
                dikcizCopyKey(pair.component) ==
                dikcizCopyKey(component)
        }

    /** Copy-level, like [isPinned]. */
    fun isDismissed(categoryId: String, component: String): Boolean =
        dismissedSuggestions.any { pair ->
            pair.categoryId == categoryId &&
                dikcizCopyKey(pair.component) ==
                dikcizCopyKey(component)
        }

    /**
     * Pin one membership decision, copy-deduped (a same-copy
     * entry under a stale activity is replaced by the live
     * component); capped, oldest kept.
     */
    fun withPin(
        categoryId: String,
        component: String,
    ): DikcizCategoryOrganization {
        val copyKey = dikcizCopyKey(component)
        val existing = pinnedMemberships.indexOfFirst { pair ->
            pair.categoryId == categoryId &&
                dikcizCopyKey(pair.component) == copyKey
        }
        if (existing >= 0) {
            if (pinnedMemberships[existing].component == component) {
                return this
            }
            return copy(
                pinnedMemberships = pinnedMemberships.mapIndexed {
                        index, pair ->
                    if (index == existing) {
                        DikcizCategoryMembership(categoryId, component)
                    } else {
                        pair
                    }
                },
            )
        }
        if (pinnedMemberships.size >= MAXIMUM_MEMBERSHIPS) {
            return this
        }
        return copy(
            pinnedMemberships = pinnedMemberships +
                DikcizCategoryMembership(categoryId, component),
        )
    }

    /** Unpin (copy-level): suggestions may propose it again. */
    fun withoutPin(
        categoryId: String,
        component: String,
    ): DikcizCategoryOrganization = copy(
        pinnedMemberships = pinnedMemberships.filterNot { pair ->
            pair.categoryId == categoryId &&
                dikcizCopyKey(pair.component) ==
                dikcizCopyKey(component)
        },
    )

    /**
     * Drop pins for a deleted category: the memberships
     * they protected no longer exist, and a category later
     * recreated with the same id must not inherit stale
     * suppressions (or spend the pin cap on orphans).
     * Dismissed pairs stay: a dismissed proposed category
     * is keyed by its prospective slug before it exists,
     * so an absent category is not proof of staleness.
     */
    fun withoutCategoryPins(
        categoryId: String,
    ): DikcizCategoryOrganization = copy(
        pinnedMemberships = pinnedMemberships.filterNot {
            it.categoryId == categoryId
        },
    )

    fun withDismissed(
        pairs: List<DikcizCategoryMembership>,
    ): DikcizCategoryOrganization {
        val next = (dismissedSuggestions + pairs).distinct()
            .take(MAXIMUM_MEMBERSHIPS)
        return if (next == dismissedSuggestions) {
            this
        } else {
            copy(dismissedSuggestions = next)
        }
    }

    fun withoutDismissed(): DikcizCategoryOrganization =
        copy(dismissedSuggestions = emptyList())

    companion object {
        const val MAXIMUM_MEMBERSHIPS = 512
    }
}

internal object DikcizCategoryOrganizationCodec {
    const val CATEGORY_ORGANIZATION_KEY = "categoryOrganization"
    const val VERSION_KEY = "version"
    const val DRAWER_BROWSE_MODE_KEY = "drawerBrowseMode"
    private const val PINNED_KEY = "pinnedMemberships"
    private const val DISMISSED_KEY = "dismissedSuggestions"
    private const val CATEGORY_ID_KEY = "categoryId"
    private const val COMPONENT_KEY = "component"
    private const val VERSION = 1
    private val KEYS = setOf(VERSION_KEY, DRAWER_BROWSE_MODE_KEY, PINNED_KEY, DISMISSED_KEY)
    private val MEMBERSHIP_KEYS = setOf(CATEGORY_ID_KEY, COMPONENT_KEY)

    fun parseOptional(
        launcher: JSONObject,
        context: String,
    ): DikcizCategoryOrganization {
        if (!launcher.has(CATEGORY_ORGANIZATION_KEY) ||
            launcher.isNull(CATEGORY_ORGANIZATION_KEY)
        ) {
            return DikcizCategoryOrganization()
        }
        val here = "$context.$CATEGORY_ORGANIZATION_KEY"
        val document = launcher.get(CATEGORY_ORGANIZATION_KEY) as? JSONObject
            ?: throw HomeConfigException("$here must be an object")
        DikcizStrictJson.requireOnlyKeys(document, KEYS, here)
        DikcizStrictJson.requireVersion(document, here, VERSION)
        val mode = DikcizStrictJson.optionalString(
            document,
            DRAWER_BROWSE_MODE_KEY,
            here,
            MAXIMUM_MODE_CHARACTERS,
        )?.let { value ->
            DrawerBrowseMode.fromPersistedValue(value)
                ?: throw HomeConfigException(
                    "$here.$DRAWER_BROWSE_MODE_KEY is not grouped or alphabetical",
                )
        }
        return DikcizCategoryOrganization(
            drawerBrowseMode = mode,
            pinnedMemberships = parseMemberships(document, PINNED_KEY, here),
            dismissedSuggestions = parseMemberships(document, DISMISSED_KEY, here),
        )
    }

    fun validate(
        organization: DikcizCategoryOrganization,
        context: String,
    ) {
        validateMemberships(organization.pinnedMemberships, "$context.$PINNED_KEY")
        validateMemberships(organization.dismissedSuggestions, "$context.$DISMISSED_KEY")
    }

    /** Only what is set is written (P-3). */
    fun DikcizCategoryOrganization.toJson(): JSONObject {
        val document = JSONObject().put(VERSION_KEY, VERSION)
        drawerBrowseMode?.let { document.put(DRAWER_BROWSE_MODE_KEY, it.persistedValue) }
        if (pinnedMemberships.isNotEmpty()) {
            document.put(PINNED_KEY, membershipsJson(pinnedMemberships))
        }
        if (dismissedSuggestions.isNotEmpty()) {
            document.put(DISMISSED_KEY, membershipsJson(dismissedSuggestions))
        }
        return document
    }

    private fun membershipsJson(values: List<DikcizCategoryMembership>): JSONArray =
        JSONArray().apply {
            values.forEach {
                put(
                    JSONObject()
                        .put(CATEGORY_ID_KEY, it.categoryId)
                        .put(COMPONENT_KEY, it.component),
                )
            }
        }

    private fun parseMemberships(
        document: JSONObject,
        key: String,
        context: String,
    ): List<DikcizCategoryMembership> {
        val values = DikcizStrictJson.objectList(
            document,
            key,
            context,
            DikcizCategoryOrganization.MAXIMUM_MEMBERSHIPS,
        ).mapIndexed { index, entry ->
            val here = "$context.$key[$index]"
            DikcizStrictJson.requireOnlyKeys(entry, MEMBERSHIP_KEYS, here)
            DikcizCategoryMembership(
                categoryId = DikcizStrictJson.requireString(
                    entry,
                    CATEGORY_ID_KEY,
                    here,
                    DikcizCategoriesConfiguration.MAXIMUM_ID_CHARACTERS,
                ),
                component = DikcizStrictJson.requireString(
                    entry,
                    COMPONENT_KEY,
                    here,
                    DikcizCategoriesConfiguration.MAXIMUM_COMPONENT_CHARACTERS,
                ),
            )
        }
        validateMemberships(values, "$context.$key")
        return values
    }

    private fun validateMemberships(
        values: List<DikcizCategoryMembership>,
        context: String,
    ) {
        if (values.size > DikcizCategoryOrganization.MAXIMUM_MEMBERSHIPS) {
            throw HomeConfigException(
                "$context must contain at most " +
                    "${DikcizCategoryOrganization.MAXIMUM_MEMBERSHIPS} entries",
            )
        }
        values.forEachIndexed { index, value ->
            DikcizStrictJson.validateText(
                value.categoryId,
                "$context[$index].$CATEGORY_ID_KEY",
                DikcizCategoriesConfiguration.MAXIMUM_ID_CHARACTERS,
                DikcizStrictJson.ID_PATTERN,
            )
            DikcizStrictJson.validateText(
                value.component,
                "$context[$index].$COMPONENT_KEY",
                DikcizCategoriesConfiguration.MAXIMUM_COMPONENT_CHARACTERS,
                DikcizStrictJson.COMPONENT_PATTERN,
            )
        }
        if (values.distinct().size != values.size) {
            throw HomeConfigException("$context must not contain duplicates")
        }
    }

    private const val MAXIMUM_MODE_CHARACTERS = 16
}
