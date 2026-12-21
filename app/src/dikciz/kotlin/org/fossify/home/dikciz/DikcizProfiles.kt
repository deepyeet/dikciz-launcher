package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject

/**
 * Layout profiles (design §6.3, T4). A profile is a view over the
 * single page set — visible pages plus home/selected page, theme,
 * dock override and gesture-mapping override — never a copy of
 * pages, so widget IDs, undo, diff and sync keep one meaning.
 * Pages outside the active profile are hidden from paging and the
 * page indicators but still exist and stay editable through MCP;
 * selecting one explicitly still renders it.
 *
 * Configuration is convenience state under `launcher.profiles`.
 * Absent namespace means one implicit profile containing every page
 * (pre-T4 behaviour, zero migration); the first `profilesUpdate`
 * materialises it. Older builds preserve the namespace verbatim
 * and show every page.
 */
internal data class DikcizLayoutProfile(
    val id: String,
    val title: String,
    val pageIds: List<String>,
    val homePageId: String,
    val selectedPageId: String,
    val themeId: String? = null,
    val dockMode: DikcizDockMode? = null,
    val dockCount: Int? = null,
    val gestureMappings: Map<DikcizGesture, DikcizGestureMapping>? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("title", title)
        .put("pageIds", JSONArray(pageIds))
        .put("homePageId", homePageId)
        .put("selectedPageId", selectedPageId)
        .apply {
            themeId?.let { put("themeId", it) }
            dockMode?.let { put("dockMode", it.persistedValue) }
            dockCount?.let { put("dockCount", it) }
            gestureMappings?.let { mappings ->
                put("gestureMappings", JSONObject().apply {
                    for (gesture in DikcizGesture.entries) {
                        mappings[gesture]?.let {
                            put(gesture.persistedValue, it.toJson())
                        }
                    }
                })
            }
        }
}

internal data class DikcizProfilesConfiguration(
    val activeProfileId: String? = null,
    val profiles: List<DikcizLayoutProfile> = emptyList(),
) {
    /** True once a real profile list exists in config. */
    val materialized: Boolean get() = profiles.isNotEmpty()

    fun profile(id: String): DikcizLayoutProfile? =
        profiles.firstOrNull { it.id == id }

    companion object {
        const val IMPLICIT_PROFILE_ID = "default"
        const val MAXIMUM_PROFILES = 32
        const val MAXIMUM_PROFILE_PAGES = 128
    }
}

internal object DikcizProfiles {
    /**
     * The profile in effect: the configured active profile, or the
     * implicit all-pages profile when nothing is materialised (or
     * the active ID no longer resolves, which validation prevents
     * on save but a hand-edited file could still produce after a
     * page deletion — fall back rather than strand the owner).
     */
    fun activeProfile(configuration: HomeConfiguration): DikcizLayoutProfile {
        val profiles = configuration.profiles
        val active = profiles.activeProfileId?.let(profiles::profile)
            ?: profiles.profiles.firstOrNull()
        if (active != null) return active
        val pageIds = configuration.pages.map(HomePage::id)
        return DikcizLayoutProfile(
            id = DikcizProfilesConfiguration.IMPLICIT_PROFILE_ID,
            title = "Default",
            pageIds = pageIds,
            homePageId = configuration.homePageID,
            selectedPageId = configuration.selectedPageID,
            themeId = configuration.selectedThemeID,
        )
    }

    /** Effective dock: profile override over chrome. */
    fun effectiveChrome(configuration: HomeConfiguration): DikcizChromeConfiguration {
        val profile = activeProfile(configuration)
        return configuration.chrome.copy(
            dockMode = profile.dockMode ?: configuration.chrome.dockMode,
            dockCount = profile.dockCount ?: configuration.chrome.dockCount,
        )
    }

    /**
     * The active profile when it overrides the dock mode, else
     * null. Settings surfaces use this to label the override
     * instead of silently editing the shadowed base value.
     */
    fun activeDockModeOverride(
        configuration: HomeConfiguration,
    ): DikcizLayoutProfile? {
        if (!configuration.profiles.materialized) return null
        return activeProfile(configuration)
            .takeIf { it.dockMode != null }
    }

    /**
     * Write a dock-mode choice where it takes effect: through to
     * the active profile when that profile overrides the mode
     * (editing base chrome there is a visible no-op — the
     * override keeps winning at render), otherwise to base
     * chrome. The shadowed value is left untouched either way,
     * so other profiles keep their mode. Pure: the caller saves
     * the returned configuration as one revision.
     */
    fun withEffectiveDockMode(
        configuration: HomeConfiguration,
        mode: DikcizDockMode,
    ): HomeConfiguration {
        val override = activeDockModeOverride(configuration)
            ?: return configuration.copy(
                chrome = configuration.chrome.copy(dockMode = mode),
            )
        return configuration.copy(
            profiles = configuration.profiles.copy(
                profiles = configuration.profiles.profiles.map { profile ->
                    if (profile.id == override.id) {
                        profile.copy(dockMode = mode)
                    } else {
                        profile
                    }
                },
            ),
        )
    }

    /** Effective gestures: profile override over base. */
    fun effectiveGestures(
        configuration: HomeConfiguration,
    ): DikcizGesturesConfiguration {
        val profileOverride = activeProfile(configuration).gestureMappings
            ?: return configuration.gestures
        return DikcizGesturesConfiguration(
            configuration.gestures.mappings + profileOverride,
        )
    }

    fun effectiveProfiles(
        configuration: HomeConfiguration,
    ): List<DikcizLayoutProfile> =
        configuration.profiles.profiles.ifEmpty {
            listOf(activeProfile(configuration))
        }

    /** Pages the active profile shows in paging/indicators. */
    fun visiblePages(configuration: HomeConfiguration): List<HomePage> {
        if (!configuration.profiles.materialized) return configuration.pages
        val visibleIds = activeProfile(configuration).pageIds.toSet()
        val visible = configuration.pages.filter { it.id in visibleIds }
        // Never render an empty home because a profile's pages were
        // all deleted underneath it.
        return visible.ifEmpty { configuration.pages }
    }

    fun visiblePageIds(configuration: HomeConfiguration): Set<String> =
        visiblePages(configuration).map(HomePage::id).toSet()

    /** Pages in no profile: MCP/settings only, reported, not hidden silently. */
    fun unassignedPageIds(configuration: HomeConfiguration): List<String> {
        if (!configuration.profiles.materialized) return emptyList()
        val assigned = configuration.profiles.profiles
            .flatMap(DikcizLayoutProfile::pageIds).toSet()
        return configuration.pages.map(HomePage::id).filter { it !in assigned }
    }

    /**
     * Pure profile switch: active profile, selected/home page and
     * theme change together in one configuration value, so the
     * caller saves (and journals) exactly one revision. Returns
     * null when the profile does not exist.
     */
    fun applySwitch(
        configuration: HomeConfiguration,
        profileId: String,
    ): HomeConfiguration? {
        val profile = effectiveProfiles(configuration)
            .firstOrNull { it.id == profileId } ?: return null
        val existingPageIds = configuration.pages.map(HomePage::id).toSet()
        val selected = profile.selectedPageId.takeIf { it in existingPageIds }
            ?: profile.pageIds.firstOrNull { it in existingPageIds }
            ?: configuration.selectedPageID
        val home = profile.homePageId.takeIf { it in existingPageIds }
            ?: selected
        val materialized = if (configuration.profiles.materialized) {
            configuration.profiles
        } else {
            DikcizProfilesConfiguration(
                activeProfileId = profile.id,
                profiles = listOf(profile),
            )
        }
        return configuration.copy(
            profiles = materialized.copy(activeProfileId = profile.id),
            selectedPageID = selected,
            homePageID = home,
            selectedThemeID = profile.themeId ?: configuration.selectedThemeID,
        )
    }

    /** What a switch would change, for dry-run and result reporting. */
    fun switchDiff(
        configuration: HomeConfiguration,
        profileId: String,
    ): JSONObject? {
        val switched = applySwitch(configuration, profileId) ?: return null
        return JSONObject()
            .put("fromProfileId", activeProfile(configuration).id)
            .put("toProfileId", profileId)
            .put("fromSelectedPageId", configuration.selectedPageID)
            .put("toSelectedPageId", switched.selectedPageID)
            .put("fromHomePageId", configuration.homePageID)
            .put("toHomePageId", switched.homePageID)
            .put(
                "fromThemeId",
                configuration.selectedThemeID ?: JSONObject.NULL,
            )
            .put("toThemeId", switched.selectedThemeID ?: JSONObject.NULL)
            .put(
                "visiblePageIds",
                JSONArray(visiblePages(switched).map(HomePage::id)),
            )
    }

    /** Capture the current layout as a named profile (`saveCurrentAs`). */
    fun captureCurrent(
        configuration: HomeConfiguration,
        id: String,
        title: String,
    ): DikcizLayoutProfile = DikcizLayoutProfile(
        id = id,
        title = title,
        pageIds = visiblePages(configuration).map(HomePage::id),
        homePageId = configuration.homePageID,
        selectedPageId = configuration.selectedPageID,
        themeId = configuration.selectedThemeID,
        dockMode = configuration.chrome.dockMode,
        dockCount = configuration.chrome.dockCount,
    )

    /**
     * Keep a newly created page reachable: it joins the active
     * profile instead of silently becoming unassigned/hidden.
     * No-op before profiles are materialised.
     */
    fun withPageAddedToActiveProfile(
        configuration: HomeConfiguration,
        pageId: String,
    ): HomeConfiguration {
        if (!configuration.profiles.materialized) return configuration
        val activeId = activeProfile(configuration).id
        return configuration.copy(
            profiles = configuration.profiles.copy(
                profiles = configuration.profiles.profiles.map { profile ->
                    if (profile.id == activeId && pageId !in profile.pageIds) {
                        profile.copy(pageIds = profile.pageIds + pageId)
                    } else {
                        profile
                    }
                },
            ),
        )
    }

    /**
     * Drop references to a deleted page from every profile,
     * repairing home/selected to a surviving member. A profile
     * left with no pages is removed unless it is the only one, in
     * which case it keeps the remaining pages of the home.
     */
    fun withPageRemoved(
        configuration: HomeConfiguration,
        pageId: String,
    ): HomeConfiguration {
        if (!configuration.profiles.materialized) return configuration
        val remainingPageIds = configuration.pages
            .map(HomePage::id).filter { it != pageId }
        val repaired = configuration.profiles.profiles.mapNotNull { profile ->
            val pageIds = profile.pageIds.filter { it != pageId }
            when {
                pageIds.isNotEmpty() -> profile.copy(
                    pageIds = pageIds,
                    homePageId = profile.homePageId
                        .takeIf { it in pageIds } ?: pageIds.first(),
                    selectedPageId = profile.selectedPageId
                        .takeIf { it in pageIds } ?: pageIds.first(),
                )
                configuration.profiles.profiles.size == 1 &&
                    remainingPageIds.isNotEmpty() -> profile.copy(
                    pageIds = remainingPageIds,
                    homePageId = remainingPageIds.first(),
                    selectedPageId = remainingPageIds.first(),
                )
                else -> null
            }
        }
        val activeId = configuration.profiles.activeProfileId
            ?.takeIf { id -> repaired.any { it.id == id } }
            ?: repaired.firstOrNull()?.id
        return repairSelection(
            configuration.copy(
                profiles = DikcizProfilesConfiguration(
                    activeProfileId = activeId,
                    profiles = repaired,
                ),
            ),
        )
    }

    /**
     * Repair a top-level selection/home that the active profile
     * hides (page deletion fell back to a hidden page, or a profile
     * upsert removed the selected page from the active profile):
     * selection/home move to the active profile's own
     * selected/home page. Explicit selectPage to a hidden page
     * remains possible afterwards; this only runs on repair paths.
     */
    fun repairSelection(
        configuration: HomeConfiguration,
    ): HomeConfiguration {
        if (!configuration.profiles.materialized) return configuration
        val active = activeProfile(configuration)
        // P1.5: repair never lands selection/home on a quarantined
        // page even when the profile still references it.
        val healthy = configuration.pages.map(HomePage::id).toSet()
        val visible = active.pageIds.toSet() intersect healthy
        val selected = configuration.selectedPageID
            .takeIf { it in visible }
            ?: active.selectedPageId.takeIf { it in healthy }
            ?: configuration.selectedPageID
        val home = configuration.homePageID
            .takeIf { it in visible }
            ?: active.homePageId.takeIf { it in healthy }
            ?: configuration.homePageID
        if (selected == configuration.selectedPageID &&
            home == configuration.homePageID
        ) {
            return configuration
        }
        return configuration.copy(
            selectedPageID = selected,
            homePageID = home,
        )
    }
}

internal object DikcizProfilesCodec {
    const val PROFILES_KEY = "profiles"
    private const val VERSION = 1
    private val KEYS = setOf("version", "activeProfileId", "profiles")
    private val PROFILE_KEYS = setOf(
        "id", "title", "pageIds", "homePageId", "selectedPageId",
        "themeId", "dockMode", "dockCount", "gestureMappings",
    )
    private val PATCH_KEYS = setOf(
        "upsert", "delete", "activeProfileId", "saveCurrentAs",
    )

    fun parseOptional(
        launcher: JSONObject,
        context: String,
    ): DikcizProfilesConfiguration {
        if (!launcher.has(PROFILES_KEY)) return DikcizProfilesConfiguration()
        val profilesContext = "$context.$PROFILES_KEY"
        val document = launcher.opt(PROFILES_KEY) as? JSONObject
            ?: throw HomeConfigException("$profilesContext must be an object")
        return parse(document, profilesContext)
    }

    fun parse(
        document: JSONObject,
        context: String,
    ): DikcizProfilesConfiguration {
        DikcizStrictJson.requireOnlyKeys(document, KEYS, context)
        DikcizStrictJson.requireVersion(document, context, VERSION)
        val profiles = DikcizStrictJson.objectList(
            document, "profiles", context,
            DikcizProfilesConfiguration.MAXIMUM_PROFILES,
        ).mapIndexed { index, profile ->
            parseProfile(profile, "$context.profiles[$index]")
        }
        val configuration = DikcizProfilesConfiguration(
            activeProfileId = DikcizStrictJson.optionalString(
                document, "activeProfileId", context, 80,
                DikcizStrictJson.ID_PATTERN,
            ),
            profiles = profiles,
        )
        validate(configuration, context)
        return configuration
    }

    fun parseProfile(document: JSONObject, context: String): DikcizLayoutProfile {
        DikcizStrictJson.requireOnlyKeys(document, PROFILE_KEYS, context)
        val dockMode = DikcizStrictJson.optionalString(
            document, "dockMode", context, 32,
        )?.let { value ->
            DikcizDockMode.fromPersistedValue(value)
                ?: throw HomeConfigException("$context.dockMode is invalid")
        }
        val profile = DikcizLayoutProfile(
            id = DikcizStrictJson.requireString(
                document, "id", context, 80, DikcizStrictJson.ID_PATTERN,
            ),
            title = DikcizStrictJson.requireString(document, "title", context, 120),
            pageIds = DikcizStrictJson.stringList(
                document, "pageIds", context,
                DikcizProfilesConfiguration.MAXIMUM_PROFILE_PAGES, 80,
                DikcizStrictJson.ID_PATTERN,
            ),
            homePageId = DikcizStrictJson.requireString(
                document, "homePageId", context, 80,
                DikcizStrictJson.ID_PATTERN,
            ),
            selectedPageId = DikcizStrictJson.requireString(
                document, "selectedPageId", context, 80,
                DikcizStrictJson.ID_PATTERN,
            ),
            themeId = DikcizStrictJson.optionalString(
                document, "themeId", context, 80, DikcizStrictJson.ID_PATTERN,
            ),
            dockMode = dockMode,
            dockCount = if (document.has("dockCount")) {
                DikcizStrictJson.optionalInt(
                    document, "dockCount", context,
                    DikcizChromeConfiguration.DEFAULT_DOCK_COUNT,
                    DikcizChromeConfiguration.MINIMUM_DOCK_COUNT..
                        DikcizChromeConfiguration.MAXIMUM_DOCK_COUNT,
                )
            } else {
                null
            },
            gestureMappings = if (document.has("gestureMappings")) {
                DikcizGesturesCodec.parseMappings(
                    document.opt("gestureMappings") as? JSONObject
                        ?: throw HomeConfigException(
                            "$context.gestureMappings must be an object",
                        ),
                    "$context.gestureMappings",
                )
            } else {
                null
            },
        )
        validateProfile(profile, context)
        return profile
    }

    fun validateProfile(profile: DikcizLayoutProfile, context: String) {
        DikcizStrictJson.validateText(
            profile.id, "$context.id", 80, DikcizStrictJson.ID_PATTERN,
        )
        DikcizStrictJson.validateText(profile.title, "$context.title", 120)
        if (profile.pageIds.isEmpty() ||
            profile.pageIds.size >
            DikcizProfilesConfiguration.MAXIMUM_PROFILE_PAGES ||
            profile.pageIds.distinct().size != profile.pageIds.size
        ) {
            throw HomeConfigException(
                "$context.pageIds must contain 1 to " +
                    "${DikcizProfilesConfiguration.MAXIMUM_PROFILE_PAGES} unique page IDs",
            )
        }
        if (profile.homePageId !in profile.pageIds) {
            throw HomeConfigException("$context.homePageId must be in pageIds")
        }
        if (profile.selectedPageId !in profile.pageIds) {
            throw HomeConfigException("$context.selectedPageId must be in pageIds")
        }
        profile.dockCount?.let { count ->
            if (count !in DikcizChromeConfiguration.MINIMUM_DOCK_COUNT..
                DikcizChromeConfiguration.MAXIMUM_DOCK_COUNT
            ) {
                throw HomeConfigException("$context.dockCount is out of range")
            }
        }
        profile.gestureMappings?.values?.forEach { mapping ->
            DikcizGesturesCodec.validateAction(
                mapping.action, "$context.gestureMappings",
            )
        }
    }

    fun validate(configuration: DikcizProfilesConfiguration, context: String) {
        if (configuration.profiles.size >
            DikcizProfilesConfiguration.MAXIMUM_PROFILES
        ) {
            throw HomeConfigException(
                "$context.profiles must contain at most " +
                    "${DikcizProfilesConfiguration.MAXIMUM_PROFILES} profiles",
            )
        }
        val ids = configuration.profiles.map { it.id.lowercase() }
        if (ids.distinct().size != ids.size) {
            throw HomeConfigException("$context.profiles has duplicate profile IDs")
        }
        configuration.profiles.forEachIndexed { index, profile ->
            validateProfile(profile, "$context.profiles[$index]")
        }
        val active = configuration.activeProfileId
        if (active != null && configuration.profiles.none { it.id == active }) {
            throw HomeConfigException(
                "$context.activeProfileId does not identify a profile",
            )
        }
        if (configuration.profiles.isNotEmpty() && active == null) {
            throw HomeConfigException(
                "$context.activeProfileId is required once profiles exist",
            )
        }
    }

    /**
     * Cross-check against the real page set. Called from config
     * validation so a profile naming a deleted page rejects the
     * document instead of silently shrinking.
     */
    fun validateAgainstPages(
        configuration: DikcizProfilesConfiguration,
        pageIds: Set<String>,
        context: String,
    ) {
        for (profile in configuration.profiles) {
            val missing = profile.pageIds.filter { it !in pageIds }
            if (missing.isNotEmpty()) {
                throw HomeConfigException(
                    "$context profile ${profile.id} references missing page(s): " +
                        missing.joinToString(),
                )
            }
        }
    }

    /**
     * `profilesUpdate` patch: upsert/delete profiles, set the
     * active profile, or save the current layout as a profile.
     * Deleting the active profile is rejected; the first update on
     * an implicit configuration materialises the default profile
     * first so nothing is lost.
     */
    fun applyPatch(
        configuration: HomeConfiguration,
        patch: JSONObject,
        context: String,
    ): DikcizProfilesConfiguration {
        DikcizStrictJson.requireOnlyKeys(patch, PATCH_KEYS, context)
        if (patch.length() == 0) {
            throw HomeConfigException("$context must change at least one field")
        }
        var profiles = DikcizProfiles.effectiveProfiles(configuration)
        if (patch.has("saveCurrentAs")) {
            val save = patch.opt("saveCurrentAs") as? JSONObject
                ?: throw HomeConfigException("$context.saveCurrentAs must be an object")
            DikcizStrictJson.requireOnlyKeys(
                save, setOf("id", "title"), "$context.saveCurrentAs",
            )
            val captured = DikcizProfiles.captureCurrent(
                configuration,
                DikcizStrictJson.requireString(
                    save, "id", "$context.saveCurrentAs", 80,
                    DikcizStrictJson.ID_PATTERN,
                ),
                DikcizStrictJson.requireString(
                    save, "title", "$context.saveCurrentAs", 120,
                ),
            )
            profiles = profiles.filterNot { it.id == captured.id } + captured
        }
        if (patch.has("upsert")) {
            val upserts = DikcizStrictJson.objectList(
                patch, "upsert", context,
                DikcizProfilesConfiguration.MAXIMUM_PROFILES,
            ).mapIndexed { index, profile ->
                parseProfile(profile, "$context.upsert[$index]")
            }
            for (upsert in upserts) {
                profiles = profiles.filterNot { it.id == upsert.id } + upsert
            }
        }
        var activeProfileId = DikcizProfiles.activeProfile(configuration).id
        if (patch.has("delete")) {
            val deletions = DikcizStrictJson.stringList(
                patch, "delete", context,
                DikcizProfilesConfiguration.MAXIMUM_PROFILES, 80,
                DikcizStrictJson.ID_PATTERN,
            )
            for (id in deletions) {
                if (profiles.none { it.id == id }) {
                    throw HomeConfigException("$context.delete names unknown profile $id")
                }
                if (id == activeProfileId &&
                    !patch.has("activeProfileId")
                ) {
                    throw HomeConfigException(
                        "$context.delete cannot delete the active profile $id; " +
                            "switch first or set activeProfileId in the same patch",
                    )
                }
            }
            profiles = profiles.filterNot { it.id in deletions }
            if (profiles.isEmpty()) {
                throw HomeConfigException("$context.delete cannot delete every profile")
            }
        }
        if (patch.has("activeProfileId")) {
            activeProfileId = DikcizStrictJson.requireString(
                patch, "activeProfileId", context, 80,
                DikcizStrictJson.ID_PATTERN,
            )
            if (profiles.none { it.id == activeProfileId }) {
                throw HomeConfigException(
                    "$context.activeProfileId does not identify a profile",
                )
            }
        }
        if (profiles.none { it.id == activeProfileId }) {
            activeProfileId = profiles.first().id
        }
        val updated = DikcizProfilesConfiguration(
            activeProfileId = activeProfileId,
            profiles = profiles,
        )
        validate(updated, context)
        // P1.5 RB2: quarantined page refs are exempt here exactly
        // as in validateConfiguration; they stay in the profile
        // until the page heals or is removed.
        validateAgainstPages(
            updated,
            configuration.pages.map(HomePage::id).toSet() +
                configuration.quarantinedPages.map { it.pageId },
            context,
        )
        return updated
    }

    fun DikcizProfilesConfiguration.toJson(): JSONObject = JSONObject()
        .put("version", VERSION)
        .apply {
            activeProfileId?.let { put("activeProfileId", it) }
            put("profiles", JSONArray(profiles.map(DikcizLayoutProfile::toJson)))
        }

    fun resultJson(configuration: HomeConfiguration): JSONObject {
        val active = DikcizProfiles.activeProfile(configuration)
        return JSONObject()
            .put("version", VERSION)
            .put("materialized", configuration.profiles.materialized)
            .put("activeProfileId", active.id)
            .put(
                "profiles",
                JSONArray(
                    DikcizProfiles.effectiveProfiles(configuration).map { profile ->
                        profile.toJson().put("active", profile.id == active.id)
                    },
                ),
            )
            .put(
                "visiblePageIds",
                JSONArray(DikcizProfiles.visiblePages(configuration).map(HomePage::id)),
            )
            .put(
                "unassignedPageIds",
                JSONArray(DikcizProfiles.unassignedPageIds(configuration)),
            )
    }
}
