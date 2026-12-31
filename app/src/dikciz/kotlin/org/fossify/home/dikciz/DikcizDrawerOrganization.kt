package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject

/**
 * `launcher.drawerOrganization` (DW-5, plan section 4.2):
 * the drawer-organisation settings that postdate 0.116.0,
 * in a new sibling namespace. `launcher.categoryOrganization`
 * (v1) is frozen exactly as 0.116.0 wrote it, because that
 * build rejects unknown keys inside it and would quarantine
 * the namespace on downgrade; both 0.115.0 and 0.116.0 copy
 * an unknown sibling under `launcher` verbatim, so this
 * namespace round-trips through a downgrade untouched and
 * unquarantined. The namespace is omitted entirely when
 * nothing is set (P-3): untouched configs stay
 * byte-identical.
 *
 * Absent fields mean the existing-install behaviour, never
 * a silent reshuffle (plan invariant I-5): alphabetical
 * within categories, custom category order, no taxonomy
 * chosen, no auto-categorising. Fresh installs and Reset
 * opt into the smart defaults explicitly (DW-8); nothing
 * here turns them on by absence.
 */
internal enum class DrawerCategoryPresentation(
    val persistedValue: String,
) {
    Sections("sections"),
    Items("items"),
    ;

    companion object {
        fun fromPersistedValue(
            value: String,
        ): DrawerCategoryPresentation? =
            entries.firstOrNull { it.persistedValue == value }
    }
}

internal enum class DrawerSectionCollapseMode(
    val persistedValue: String,
) {
    Remember("remember"),
    OneRow("one_row"),
    Collapsed("collapsed"),
    ;

    companion object {
        fun fromPersistedValue(
            value: String,
        ): DrawerSectionCollapseMode? =
            entries.firstOrNull { it.persistedValue == value }
    }
}

internal enum class DrawerAppSortMode(val persistedValue: String) {
    Smart("smart"),
    Alphabetical("alphabetical"),
    Recent("recent"),
    Installed("installed"),
    ;

    companion object {
        fun fromPersistedValue(value: String): DrawerAppSortMode? =
            entries.firstOrNull { it.persistedValue == value }
    }
}

internal enum class DrawerCategoryOrderMode(
    val persistedValue: String,
) {
    Smart("smart"),
    Custom("custom"),
    Alphabetical("alphabetical"),
    Count("count"),
    ;

    companion object {
        fun fromPersistedValue(
            value: String,
        ): DrawerCategoryOrderMode? =
            entries.firstOrNull { it.persistedValue == value }
    }
}

internal enum class DrawerGestureFilterMode(
    val persistedValue: String,
) {
    Filter("filter"),
    Jump("jump"),
    ;

    companion object {
        fun fromPersistedValue(
            value: String,
        ): DrawerGestureFilterMode? =
            entries.firstOrNull { it.persistedValue == value }
    }
}

internal data class DikcizDrawerOrganization(
    val categoryPresentation: DrawerCategoryPresentation? = null,
    /** Null = no taxonomy chosen (manual/legacy categories). */
    val taxonomyAxis: DikcizTaxonomyAxis? = null,
    val autoCategorizeNewApps: Boolean? = null,
    /**
     * File known-apps table answers automatically. Null
     * is on: the smart default for this switch, written
     * only when the owner changes it.
     */
    val knownAppsAutoFile: Boolean? = null,
    val sectionCollapseMode: DrawerSectionCollapseMode? = null,
    val withinCategorySort: DrawerAppSortMode? = null,
    val categoryOrder: DrawerCategoryOrderMode? = null,
    val gestureFilterMode: DrawerGestureFilterMode? = null,
    /**
     * Negative pins: (category, app copy) pairs the owner
     * removed by hand. Auto-organisation and taxonomy
     * switches never re-add them; a manual assign clears
     * the pair. Copy-level via [dikcizCopyKey], cap 512.
     */
    val excludedMemberships: List<DikcizCategoryMembership> =
        emptyList(),
) {
    val isDefault: Boolean
        get() = this == DikcizDrawerOrganization()

    val effectiveCategoryPresentation: DrawerCategoryPresentation
        get() = categoryPresentation
            ?: DrawerCategoryPresentation.Sections

    val effectiveAutoCategorizeNewApps: Boolean
        get() = autoCategorizeNewApps ?: false

    /** Absent is on (smart default); off is suggest-only. */
    val effectiveKnownAppsAutoFile: Boolean
        get() = knownAppsAutoFile ?: true

    val effectiveSectionCollapseMode: DrawerSectionCollapseMode
        get() = sectionCollapseMode
            ?: DrawerSectionCollapseMode.Remember

    /** Absent is alphabetical: existing drawers never reshuffle. */
    val effectiveWithinCategorySort: DrawerAppSortMode
        get() = withinCategorySort ?: DrawerAppSortMode.Alphabetical

    /** Absent is custom: the owner's category order stands. */
    val effectiveCategoryOrder: DrawerCategoryOrderMode
        get() = categoryOrder ?: DrawerCategoryOrderMode.Custom

    val effectiveGestureFilterMode: DrawerGestureFilterMode
        get() = gestureFilterMode ?: DrawerGestureFilterMode.Filter

    fun isExcluded(categoryId: String, component: String): Boolean =
        excludedMemberships.any { pair ->
            pair.categoryId == categoryId &&
                dikcizCopyKey(pair.component) ==
                dikcizCopyKey(component)
        }

    /**
     * Record a negative pin, copy-deduped (a same-copy entry
     * under a stale activity is replaced by the live
     * component); capped, oldest kept.
     */
    fun withExcluded(
        categoryId: String,
        component: String,
    ): DikcizDrawerOrganization {
        val copy = dikcizCopyKey(component)
        val existing = excludedMemberships.indexOfFirst { pair ->
            pair.categoryId == categoryId &&
                dikcizCopyKey(pair.component) == copy
        }
        if (existing >= 0) {
            if (excludedMemberships[existing].component ==
                component
            ) {
                return this
            }
            return copy(
                excludedMemberships = excludedMemberships
                    .mapIndexed { index, pair ->
                        if (index == existing) {
                            DikcizCategoryMembership(
                                categoryId, component,
                            )
                        } else {
                            pair
                        }
                    },
            )
        }
        if (excludedMemberships.size >= MAXIMUM_EXCLUDED) {
            return this
        }
        return copy(
            excludedMemberships = excludedMemberships +
                DikcizCategoryMembership(categoryId, component),
        )
    }

    /** Clear one negative pin (manual assign), copy-level. */
    fun withoutExcluded(
        categoryId: String,
        component: String,
    ): DikcizDrawerOrganization = copy(
        excludedMemberships = excludedMemberships.filterNot { pair ->
            pair.categoryId == categoryId &&
                dikcizCopyKey(pair.component) ==
                dikcizCopyKey(component)
        },
    )

    /**
     * Drop negative pins for a deleted category, mirroring
     * positive pins: a category later recreated with the
     * same id must not inherit stale exclusions.
     */
    fun withoutCategoryExclusions(
        categoryId: String,
    ): DikcizDrawerOrganization = copy(
        excludedMemberships = excludedMemberships.filterNot {
            it.categoryId == categoryId
        },
    )

    companion object {
        const val MAXIMUM_EXCLUDED = 512
    }
}

internal object DikcizDrawerOrganizationCodec {
    const val DRAWER_ORGANIZATION_KEY = "drawerOrganization"
    const val VERSION_KEY = "version"
    const val CATEGORY_PRESENTATION_KEY = "categoryPresentation"
    const val TAXONOMY_AXIS_KEY = "taxonomyAxis"
    const val AUTO_CATEGORIZE_KEY = "autoCategorizeNewApps"
    const val KNOWN_APPS_AUTO_FILE_KEY = "knownAppsAutoFile"
    const val SECTION_COLLAPSE_MODE_KEY = "sectionCollapseMode"
    const val WITHIN_CATEGORY_SORT_KEY = "withinCategorySort"
    const val CATEGORY_ORDER_KEY = "categoryOrder"
    const val GESTURE_FILTER_MODE_KEY = "gestureFilterMode"
    const val EXCLUDED_KEY = "excludedMemberships"
    private const val CATEGORY_ID_KEY = "categoryId"
    private const val COMPONENT_KEY = "component"
    const val VERSION = 1
    private val KEYS = setOf(
        VERSION_KEY, CATEGORY_PRESENTATION_KEY, TAXONOMY_AXIS_KEY,
        AUTO_CATEGORIZE_KEY, KNOWN_APPS_AUTO_FILE_KEY,
        SECTION_COLLAPSE_MODE_KEY,
        WITHIN_CATEGORY_SORT_KEY, CATEGORY_ORDER_KEY,
        GESTURE_FILTER_MODE_KEY, EXCLUDED_KEY,
    )
    private val MEMBERSHIP_KEYS = setOf(CATEGORY_ID_KEY, COMPONENT_KEY)

    /** Structural keys a shared layout may carry (never app pairs). */
    val SHARE_KEYS: Set<String> = setOf(
        VERSION_KEY, CATEGORY_PRESENTATION_KEY, TAXONOMY_AXIS_KEY,
        SECTION_COLLAPSE_MODE_KEY, WITHIN_CATEGORY_SORT_KEY,
        CATEGORY_ORDER_KEY, GESTURE_FILTER_MODE_KEY,
    )

    fun parseOptional(
        launcher: JSONObject,
        context: String,
    ): DikcizDrawerOrganization {
        if (!launcher.has(DRAWER_ORGANIZATION_KEY) ||
            launcher.isNull(DRAWER_ORGANIZATION_KEY)
        ) {
            return DikcizDrawerOrganization()
        }
        val here = "$context.$DRAWER_ORGANIZATION_KEY"
        val document = launcher.get(DRAWER_ORGANIZATION_KEY)
            as? JSONObject
            ?: throw HomeConfigException("$here must be an object")
        DikcizStrictJson.requireOnlyKeys(document, KEYS, here)
        DikcizStrictJson.requireVersion(document, here, VERSION)
        return DikcizDrawerOrganization(
            categoryPresentation = enumValue(
                document, CATEGORY_PRESENTATION_KEY, here,
                DrawerCategoryPresentation::fromPersistedValue,
            ),
            taxonomyAxis = enumValue(
                document, TAXONOMY_AXIS_KEY, here,
                DikcizTaxonomyAxis::fromPersistedValue,
            ),
            autoCategorizeNewApps = if (
                document.has(AUTO_CATEGORIZE_KEY)
            ) {
                DikcizStrictJson.optionalBoolean(
                    document, AUTO_CATEGORIZE_KEY, here, false,
                )
            } else {
                null
            },
            knownAppsAutoFile = if (
                document.has(KNOWN_APPS_AUTO_FILE_KEY)
            ) {
                DikcizStrictJson.optionalBoolean(
                    document, KNOWN_APPS_AUTO_FILE_KEY, here, true,
                )
            } else {
                null
            },
            sectionCollapseMode = enumValue(
                document, SECTION_COLLAPSE_MODE_KEY, here,
                DrawerSectionCollapseMode::fromPersistedValue,
            ),
            withinCategorySort = enumValue(
                document, WITHIN_CATEGORY_SORT_KEY, here,
                DrawerAppSortMode::fromPersistedValue,
            ),
            categoryOrder = enumValue(
                document, CATEGORY_ORDER_KEY, here,
                DrawerCategoryOrderMode::fromPersistedValue,
            ),
            gestureFilterMode = enumValue(
                document, GESTURE_FILTER_MODE_KEY, here,
                DrawerGestureFilterMode::fromPersistedValue,
            ),
            excludedMemberships = parseExcluded(document, here),
        )
    }

    fun validate(
        organization: DikcizDrawerOrganization,
        context: String,
    ) {
        validateExcluded(
            organization.excludedMemberships, "$context.$EXCLUDED_KEY",
        )
    }

    /** Only what is set is written (P-3). */
    fun DikcizDrawerOrganization.toJson(): JSONObject {
        val document = JSONObject().put(VERSION_KEY, VERSION)
        categoryPresentation?.let {
            document.put(CATEGORY_PRESENTATION_KEY, it.persistedValue)
        }
        taxonomyAxis?.let {
            document.put(TAXONOMY_AXIS_KEY, it.persistedValue)
        }
        autoCategorizeNewApps?.let {
            document.put(AUTO_CATEGORIZE_KEY, it)
        }
        knownAppsAutoFile?.let {
            document.put(KNOWN_APPS_AUTO_FILE_KEY, it)
        }
        sectionCollapseMode?.let {
            document.put(SECTION_COLLAPSE_MODE_KEY, it.persistedValue)
        }
        withinCategorySort?.let {
            document.put(WITHIN_CATEGORY_SORT_KEY, it.persistedValue)
        }
        categoryOrder?.let {
            document.put(CATEGORY_ORDER_KEY, it.persistedValue)
        }
        gestureFilterMode?.let {
            document.put(GESTURE_FILTER_MODE_KEY, it.persistedValue)
        }
        if (excludedMemberships.isNotEmpty()) {
            document.put(
                EXCLUDED_KEY,
                JSONArray().apply {
                    excludedMemberships.forEach { pair ->
                        put(
                            JSONObject()
                                .put(CATEGORY_ID_KEY, pair.categoryId)
                                .put(COMPONENT_KEY, pair.component),
                        )
                    }
                },
            )
        }
        return document
    }

    private fun <T> enumValue(
        document: JSONObject,
        key: String,
        context: String,
        fromPersistedValue: (String) -> T?,
    ): T? {
        val value = DikcizStrictJson.optionalString(
            document, key, context, MAXIMUM_VALUE_CHARACTERS,
        ) ?: return null
        return fromPersistedValue(value)
            ?: throw HomeConfigException(
                "$context.$key is not a known value: $value",
            )
    }

    private fun parseExcluded(
        document: JSONObject,
        context: String,
    ): List<DikcizCategoryMembership> {
        val values = DikcizStrictJson.objectList(
            document, EXCLUDED_KEY, context,
            DikcizDrawerOrganization.MAXIMUM_EXCLUDED,
        ).mapIndexed { index, entry ->
            val here = "$context.$EXCLUDED_KEY[$index]"
            DikcizStrictJson.requireOnlyKeys(
                entry, MEMBERSHIP_KEYS, here,
            )
            DikcizCategoryMembership(
                categoryId = DikcizStrictJson.requireString(
                    entry, CATEGORY_ID_KEY, here,
                    DikcizCategoriesConfiguration
                        .MAXIMUM_ID_CHARACTERS,
                ),
                component = DikcizStrictJson.requireString(
                    entry, COMPONENT_KEY, here,
                    DikcizCategoriesConfiguration
                        .MAXIMUM_COMPONENT_CHARACTERS,
                ),
            )
        }
        // Copy-level dedupe, keep-last, like category members:
        // a stale-activity twin must not quarantine the
        // namespace or spend the cap twice.
        val lastIndex = values.withIndex().associate { (index, pair) ->
            (pair.categoryId to dikcizCopyKey(pair.component)) to index
        }
        val deduped = values.filterIndexed { index, pair ->
            lastIndex[pair.categoryId to dikcizCopyKey(pair.component)] ==
                index
        }
        validateExcluded(deduped, "$context.$EXCLUDED_KEY")
        return deduped
    }

    private fun validateExcluded(
        values: List<DikcizCategoryMembership>,
        context: String,
    ) {
        if (values.size > DikcizDrawerOrganization.MAXIMUM_EXCLUDED) {
            throw HomeConfigException(
                "$context must contain at most " +
                    "${DikcizDrawerOrganization.MAXIMUM_EXCLUDED} entries",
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
                DikcizCategoriesConfiguration
                    .MAXIMUM_COMPONENT_CHARACTERS,
                DikcizStrictJson.COMPONENT_PATTERN,
            )
        }
        val copies = values.map {
            it.categoryId to dikcizCopyKey(it.component)
        }
        if (copies.distinct().size != copies.size) {
            throw HomeConfigException(
                "$context must not contain duplicate copies",
            )
        }
    }

    private const val MAXIMUM_VALUE_CHARACTERS = 32
}

/**
 * The drawer layout keys `appearanceGet` and `appearanceSet`
 * expose as `document.organization` with `scope=drawer`
 * (D29-12): how the drawer is laid out, and nothing that files,
 * moves, creates or deletes. They live in two config objects, so
 * one write edits both at once. `taxonomyAxis`,
 * `autoCategorizeNewApps` and `knownAppsAutoFile` are
 * deliberately not here (they refile
 * apps), and no count, name, pin or exclusion is ever read.
 */
internal object DikcizDrawerLayoutKeys {
    const val ORGANIZATION_KEY = "organization"

    private class LayoutKey<T : Any>(
        val name: String,
        private val values: List<T>,
        private val persisted: (T) -> String,
        private val stored: (HomeConfiguration) -> T?,
        private val effective: (HomeConfiguration) -> T,
        private val write: (HomeConfiguration, T?) -> HomeConfiguration,
    ) {
        fun storedValue(configuration: HomeConfiguration): Any =
            stored(configuration)?.let(persisted) ?: JSONObject.NULL

        fun effectiveValue(configuration: HomeConfiguration): String =
            persisted(effective(configuration))

        /** Parses first and returns the edit, so nothing changes on a bad value. */
        fun edit(value: Any): (HomeConfiguration) -> HomeConfiguration {
            if (value == JSONObject.NULL) return { write(it, null) }
            val chosen = values.firstOrNull { persisted(it) == value }
                ?: throw HomeConfigException(
                    "document.$ORGANIZATION_KEY.$name must be null or one of " +
                        values.joinToString("|", transform = persisted),
                )
            return { write(it, chosen) }
        }
    }

    private fun HomeConfiguration.withDrawer(
        change: DikcizDrawerOrganization.() -> DikcizDrawerOrganization,
    ): HomeConfiguration = copy(drawerOrganization = drawerOrganization.change())

    private val LAYOUT_KEYS: List<LayoutKey<*>> = listOf(
        LayoutKey(
            "browseMode",
            DrawerBrowseMode.entries,
            { it.persistedValue },
            { it.categoryOrganization.drawerBrowseMode },
            { it.categoryOrganization.effectiveDrawerBrowseMode },
            { configuration, value ->
                configuration.copy(
                    categoryOrganization = configuration.categoryOrganization.copy(drawerBrowseMode = value),
                )
            },
        ),
        LayoutKey(
            DikcizDrawerOrganizationCodec.CATEGORY_PRESENTATION_KEY,
            DrawerCategoryPresentation.entries,
            { it.persistedValue },
            { it.drawerOrganization.categoryPresentation },
            { it.drawerOrganization.effectiveCategoryPresentation },
            { configuration, value -> configuration.withDrawer { copy(categoryPresentation = value) } },
        ),
        LayoutKey(
            DikcizDrawerOrganizationCodec.SECTION_COLLAPSE_MODE_KEY,
            DrawerSectionCollapseMode.entries,
            { it.persistedValue },
            { it.drawerOrganization.sectionCollapseMode },
            { it.drawerOrganization.effectiveSectionCollapseMode },
            { configuration, value -> configuration.withDrawer { copy(sectionCollapseMode = value) } },
        ),
        LayoutKey(
            DikcizDrawerOrganizationCodec.WITHIN_CATEGORY_SORT_KEY,
            DrawerAppSortMode.entries,
            { it.persistedValue },
            { it.drawerOrganization.withinCategorySort },
            { it.drawerOrganization.effectiveWithinCategorySort },
            { configuration, value -> configuration.withDrawer { copy(withinCategorySort = value) } },
        ),
        LayoutKey(
            DikcizDrawerOrganizationCodec.CATEGORY_ORDER_KEY,
            DrawerCategoryOrderMode.entries,
            { it.persistedValue },
            { it.drawerOrganization.categoryOrder },
            { it.drawerOrganization.effectiveCategoryOrder },
            { configuration, value -> configuration.withDrawer { copy(categoryOrder = value) } },
        ),
        LayoutKey(
            DikcizDrawerOrganizationCodec.GESTURE_FILTER_MODE_KEY,
            DrawerGestureFilterMode.entries,
            { it.persistedValue },
            { it.drawerOrganization.gestureFilterMode },
            { it.drawerOrganization.effectiveGestureFilterMode },
            { configuration, value -> configuration.withDrawer { copy(gestureFilterMode = value) } },
        ),
    )

    val KEYS: List<String> = LAYOUT_KEYS.map { it.name }

    /** Stored choices; JSON null means never chosen. */
    fun storedJson(configuration: HomeConfiguration): JSONObject = JSONObject().apply {
        LAYOUT_KEYS.forEach { put(it.name, it.storedValue(configuration)) }
    }

    fun effectiveJson(configuration: HomeConfiguration): JSONObject = JSONObject().apply {
        LAYOUT_KEYS.forEach { put(it.name, it.effectiveValue(configuration)) }
    }

    /**
     * Validate the whole `organization` object and return the
     * single edit it asks for. A missing key is unchanged, null
     * is never chosen, and anything else unknown refuses it all.
     */
    fun parsePatch(value: Any?): (HomeConfiguration) -> HomeConfiguration {
        val patch = value as? JSONObject
            ?: throw HomeConfigException("document.$ORGANIZATION_KEY must be an object")
        val byName = LAYOUT_KEYS.associateBy { it.name }
        val edits = patch.keys().asSequence().toList().map { name ->
            val key = byName[name] ?: throw HomeConfigException(unknownKeyMessage(name))
            key.edit(patch.get(name))
        }
        return { configuration -> edits.fold(configuration) { next, edit -> edit(next) } }
    }

    private fun unknownKeyMessage(name: String): String {
        val message = "document.$ORGANIZATION_KEY has an unknown key: $name (allowed: " +
            "${KEYS.joinToString(", ")})"
        val refiles = name == DikcizDrawerOrganizationCodec.TAXONOMY_AXIS_KEY ||
            name == DikcizDrawerOrganizationCodec.AUTO_CATEGORIZE_KEY ||
            name == DikcizDrawerOrganizationCodec.KNOWN_APPS_AUTO_FILE_KEY
        return if (refiles) {
            "$message. It files apps, so it is not a layout key; change it on the phone in $APPS_PAGE"
        } else {
            message
        }
    }

    private const val APPS_PAGE = "Frecency Settings, Apps"
}

/**
 * Positive/negative pin parity for manual category edits
 * (DW-5, invariant I-6), shared by the UI menus and MCP
 * `categoryManage` so the two surfaces cannot drift:
 * assign pins and clears any negative pin, unassign
 * unpins and records a negative pin, delete prunes both.
 * Pure: callers own the membership edit itself.
 */
internal object DikcizCategoryPinParity {
    fun assigned(
        organization: DikcizCategoryOrganization,
        drawerOrganization: DikcizDrawerOrganization,
        pairs: List<Pair<String, String>>,
    ): Pair<DikcizCategoryOrganization, DikcizDrawerOrganization> {
        var nextOrganization = organization
        var nextDrawerOrganization = drawerOrganization
        pairs.forEach { (categoryId, component) ->
            nextOrganization = nextOrganization.withPin(
                categoryId, component,
            )
            nextDrawerOrganization = nextDrawerOrganization
                .withoutExcluded(categoryId, component)
        }
        return nextOrganization to nextDrawerOrganization
    }

    fun unassigned(
        organization: DikcizCategoryOrganization,
        drawerOrganization: DikcizDrawerOrganization,
        pairs: List<Pair<String, String>>,
    ): Pair<DikcizCategoryOrganization, DikcizDrawerOrganization> {
        var nextOrganization = organization
        var nextDrawerOrganization = drawerOrganization
        pairs.forEach { (categoryId, component) ->
            nextOrganization = nextOrganization.withoutPin(
                categoryId, component,
            )
            nextDrawerOrganization = nextDrawerOrganization
                .withExcluded(categoryId, component)
        }
        return nextOrganization to nextDrawerOrganization
    }

    fun categoryDeleted(
        organization: DikcizCategoryOrganization,
        drawerOrganization: DikcizDrawerOrganization,
        categoryId: String,
    ): Pair<DikcizCategoryOrganization, DikcizDrawerOrganization> =
        organization.withoutCategoryPins(categoryId) to
            drawerOrganization.withoutCategoryExclusions(categoryId)
}
