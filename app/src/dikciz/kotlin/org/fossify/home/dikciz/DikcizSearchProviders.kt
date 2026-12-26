package org.fossify.home.dikciz

import org.fossify.home.R
import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.util.AtomicFile
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

/**
 * Search providers as data (design §6.2, T4): an ordered registry
 * of provider kinds for the launcher search surface (drawer search
 * plus the `searchProvidersQuery` command). Kinds are a closed set
 * implemented in code; config supplies enable/order only.
 *
 * Privacy per provider is explicit and enforced, not just labelled:
 * - apps/settings/actions: matched locally, nothing leaves the
 *   device; hidden apps never appear.
 * - contacts/files: disabled by default. Contacts needs a contacts
 *   permission the hardened build does not declare, so it reports
 *   unavailable; files searches only owner-configured roots, and
 *   the roots are private state (below), never config.
 * - web: the query leaves the device only when the owner taps /
 *   executes the web result; matching itself is local. The search
 *   URL template is private state so a config writer cannot point
 *   the owner's queries at another host.
 * - custom actions are executable intents, so their definitions
 *   are security-policy state in private storage (design §2.1 P1):
 *   config and search results carry only IDs/titles, execution
 *   resolves the ID against private storage and re-validates the
 *   intent at fire time. A config writer cannot plant an intent
 *   for the owner to tap.
 */
internal enum class DikcizSearchProviderKind(val persistedValue: String) {
    Apps("apps"),
    Contacts("contacts"),
    Files("files"),
    Web("web"),
    Settings("settings"),
    Actions("actions"),
    // T6: Ask Muse. The query is shared to the Muse app only
    // when the owner executes the row; matching is local. The
    // provider is disabled by default and additionally requires
    // the Muse bridge enabled on the phone.
    Muse("muse"),
    // Tranche D: calendar event search. Not in DEFAULT_PROVIDERS:
    // older builds reject unknown kinds, so the owner adds it
    // explicitly via searchProvidersUpdate (default-off), and it
    // additionally needs calendar enrolment + READ_CALENDAR.
    Calendar("calendar"),
    ;

    val privacyClass: String
        get() = when (this) {
            Apps, Settings, Actions -> "localOnly"
            Contacts, Files, Calendar -> "localOnlySensitive"
            Web, Muse -> "queryLeavesDeviceOnExecute"
        }

    val dataLeavesDevice: String
        get() = when (this) {
            Web, Muse -> "onExecuteOnly"
            else -> "never"
        }

    companion object {
        fun fromPersistedValue(value: String): DikcizSearchProviderKind? =
            entries.firstOrNull { it.persistedValue == value }
    }
}

internal data class DikcizSearchProvider(
    val id: String,
    val kind: DikcizSearchProviderKind,
    val enabled: Boolean = true,
    val title: String? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("kind", kind.persistedValue)
        .put("enabled", enabled)
        .apply { title?.let { put("title", it) } }
}

internal data class DikcizSearchProvidersConfiguration(
    val providers: List<DikcizSearchProvider> = DEFAULT_PROVIDERS,
) {
    fun provider(id: String): DikcizSearchProvider? =
        providers.firstOrNull { it.id == id }

    companion object {
        const val MAXIMUM_PROVIDERS = 16
        val DEFAULT_PROVIDERS = listOf(
            DikcizSearchProvider("apps", DikcizSearchProviderKind.Apps, true),
            DikcizSearchProvider("settings", DikcizSearchProviderKind.Settings, true),
            DikcizSearchProvider("actions", DikcizSearchProviderKind.Actions, true),
            DikcizSearchProvider("web", DikcizSearchProviderKind.Web, true),
            DikcizSearchProvider("contacts", DikcizSearchProviderKind.Contacts, false),
            DikcizSearchProvider("files", DikcizSearchProviderKind.Files, false),
            DikcizSearchProvider("muse", DikcizSearchProviderKind.Muse, false),
        )
    }
}

internal data class DikcizCustomSearchAction(
    val id: String,
    val title: String,
    val aliases: List<String> = emptyList(),
    val intentAction: String,
    val data: String? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("title", title)
        .put("aliases", JSONArray(aliases))
        .put("intentAction", intentAction)
        .apply { data?.let { put("data", it) } }

    /**
     * Title/alias projection: never the intent payload. The
     * destination kind/label are anti-spoof metadata (a custom
     * action cannot present as an app or Android Settings row);
     * they carry the scheme class only, never the destination.
     */
    fun toPublicJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("title", title)
        .put("aliases", JSONArray(aliases))
        .put("kind", "customAction")
        .put(
            "destinationKind",
            data?.substringBefore(':', "")?.lowercase() ?: JSONObject.NULL,
        )
        .put(
            "destinationLabel",
            DikcizSearchProviders.customDestinationLabel(
                this, includeDestination = false,
            ),
        )
}

/** Private search-provider state: custom actions, file roots, web template. */
internal data class DikcizSearchProviderPrivateState(
    val customActions: List<DikcizCustomSearchAction> = emptyList(),
    val fileRoots: List<String> = emptyList(),
    val webSearchUrlTemplate: String = DEFAULT_WEB_TEMPLATE,
) {
    companion object {
        const val DEFAULT_WEB_TEMPLATE = "https://duckduckgo.com/?q={query}"
        const val MAXIMUM_CUSTOM_ACTIONS = 64
        const val MAXIMUM_FILE_ROOTS = 8
    }
}

internal object DikcizSearchProviderStore {
    private const val FILE_NAME = "search-providers.json"
    private const val VERSION = 1

    private fun storeFile(context: Context) =
        File(context.filesDir, "control/$FILE_NAME")

    // Read cache: every drawer keystroke and provider query used
    // to re-read and re-parse this file. The fingerprint covers
    // the store file and its AtomicFile backup (path, length,
    // mtime); any external write invalidates. write() refreshes
    // the cache with the state it just wrote, so mtime
    // granularity cannot serve the previous state after our own
    // write. Corrupt state still fails closed (and is cached as
    // the fail-closed state until the file changes).
    private var cachedFingerprint: String? = null
    private var cachedState: DikcizSearchProviderPrivateState? = null

    internal fun fingerprintOf(file: File): String {
        fun part(candidate: File): String =
            if (candidate.exists()) {
                "${candidate.length()}:${candidate.lastModified()}"
            } else {
                "absent"
            }
        return "${file.absolutePath}|${part(file)}|" +
            part(File(file.path + ".bak"))
    }

    @Synchronized
    fun read(context: Context): DikcizSearchProviderPrivateState {
        val file = storeFile(context)
        val fingerprint = fingerprintOf(file)
        cachedState?.let { state ->
            if (fingerprint == cachedFingerprint) return state
        }
        val state = readUncached(file)
        cachedFingerprint = fingerprint
        cachedState = state
        return state
    }

    private fun readUncached(
        file: File,
    ): DikcizSearchProviderPrivateState {
        if (!file.exists() && !File(file.path + ".bak").exists()) {
            return DikcizSearchProviderPrivateState()
        }
        return try {
            val document = JSONObject(
                AtomicFile(file).openRead().use {
                    it.readBytes().toString(StandardCharsets.UTF_8)
                },
            )
            if (document.optInt("version") != VERSION) {
                return DikcizSearchProviderPrivateState()
            }
            // Per-entry filtering: an action/root/template that no
            // longer passes validation (e.g. a pre-0.44.1 custom
            // action outside the closed allowlist) is dropped
            // alone, never nuking the rest of the private state.
            DikcizSearchProviderPrivateState(
                customActions = DikcizStrictJson.objectList(
                    document, "customActions", "searchProviders.private",
                    DikcizSearchProviderPrivateState.MAXIMUM_CUSTOM_ACTIONS,
                ).mapIndexedNotNull { index, action ->
                    runCatching {
                        DikcizSearchProvidersCodec.parseCustomAction(
                            action,
                            "searchProviders.private.customActions[$index]",
                        )
                    }.getOrNull()
                },
                fileRoots = DikcizStrictJson.stringList(
                    document, "fileRoots", "searchProviders.private",
                    DikcizSearchProviderPrivateState.MAXIMUM_FILE_ROOTS, 512,
                ).mapNotNull { root ->
                    DikcizSearchProviders.canonicalFileRoot(root)
                }.distinct(),
                webSearchUrlTemplate = document.optString(
                    "webSearchUrlTemplate",
                    DikcizSearchProviderPrivateState.DEFAULT_WEB_TEMPLATE,
                ).takeIf { template ->
                    runCatching {
                        DikcizSearchProviders.validateWebTemplate(
                            template, "searchProviders.private.webSearchUrlTemplate",
                        )
                    }.isSuccess
                } ?: DikcizSearchProviderPrivateState.DEFAULT_WEB_TEMPLATE,
            )
        } catch (_: Exception) {
            // Corrupt private state fails closed: no custom actions,
            // no file roots, default web template.
            DikcizSearchProviderPrivateState()
        }
    }

    @Synchronized
    fun write(context: Context, state: DikcizSearchProviderPrivateState): Boolean {
        val file = storeFile(context)
        val parent = file.parentFile ?: return false
        if (!parent.exists() && !parent.mkdirs()) return false
        val document = JSONObject()
            .put("version", VERSION)
            .put(
                "customActions",
                JSONArray(state.customActions.map(DikcizCustomSearchAction::toJson)),
            )
            .put("fileRoots", JSONArray(state.fileRoots))
            .put("webSearchUrlTemplate", state.webSearchUrlTemplate)
        val atomicFile = AtomicFile(file)
        var output: FileOutputStream? = null
        return try {
            output = atomicFile.startWrite()
            output.write(document.toString(2).toByteArray(StandardCharsets.UTF_8))
            output.fd.sync()
            atomicFile.finishWrite(output)
            cachedFingerprint = fingerprintOf(file)
            cachedState = state
            true
        } catch (_: Exception) {
            output?.let(atomicFile::failWrite)
            false
        }
    }
}

internal data class DikcizSearchResult(
    val providerId: String,
    val kind: DikcizSearchProviderKind,
    val actionId: String,
    val title: String,
    val subtitle: String? = null,
    val tier: Int,
    val score: Double = 0.0,
    val providerOrder: Int,
    /** fzf-style fuzzy score for app results; 0 for other kinds. */
    val fuzzyScore: Int = 0,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("providerId", providerId)
        .put("kind", kind.persistedValue)
        .put("actionId", actionId)
        .put("title", title)
        .put("subtitle", subtitle ?: JSONObject.NULL)
        .put("tier", tier)
        .put("score", score)
}

internal object DikcizSearchRanking {
    /**
     * Ranking contract (documented, unit-tested): text-match tier
     * first — 0 exact title, 1 title prefix, 2 alias exact/prefix,
     * 3 title substring, 4 subtitle/package/path substring,
     * 5 fuzzy-only app match (subsequence, no substring),
     * 6 catalog-alias-only app match (Tier 2.5; strictly
     * below every literal fuzzy match) — then
     * fuzzy score, frecency score (apps), provider order, then
     * title. An exact match in a later provider beats a substring
     * match in an earlier one; provider order only breaks ties.
     */
    fun tier(
        query: String,
        title: String,
        aliases: List<String> = emptyList(),
        subtitle: String? = null,
    ): Int? {
        val normalized = query.trim().lowercase()
        if (normalized.isEmpty()) return null
        val lowerTitle = title.lowercase()
        return when {
            lowerTitle == normalized -> 0
            lowerTitle.startsWith(normalized) -> 1
            aliases.any {
                val alias = it.lowercase()
                alias == normalized || alias.startsWith(normalized)
            } -> 2
            lowerTitle.contains(normalized) -> 3
            aliases.any { it.lowercase().contains(normalized) } -> 3
            subtitle?.lowercase()?.contains(normalized) == true -> 4
            else -> null
        }
    }

    fun rank(results: List<DikcizSearchResult>): List<DikcizSearchResult> =
        results.sortedWith(
            compareBy<DikcizSearchResult> { it.tier }
                .thenByDescending { it.fuzzyScore }
                .thenByDescending { it.score }
                .thenBy { it.providerOrder }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
                .thenBy { it.actionId },
        )
}

/** Curated settings deep links: no permission, closed list. */
internal data class DikcizSettingsDeepLink(
    val id: String,
    val title: String,
    val action: String,
    val aliases: List<String>,
)

internal object DikcizSearchProviders {
    val SETTINGS_DEEP_LINKS = listOf(
        DikcizSettingsDeepLink(
            "wifi", "Wi-Fi settings", Settings.ACTION_WIFI_SETTINGS,
            listOf("wifi", "wi-fi", "network", "internet", "hotspot", "vpn"),
        ),
        DikcizSettingsDeepLink(
            "bluetooth", "Bluetooth settings", Settings.ACTION_BLUETOOTH_SETTINGS,
            listOf("bluetooth", "pairing"),
        ),
        DikcizSettingsDeepLink(
            "apps", "App settings", Settings.ACTION_APPLICATION_SETTINGS,
            listOf("apps", "applications"),
        ),
        DikcizSettingsDeepLink(
            "display", "Display settings", Settings.ACTION_DISPLAY_SETTINGS,
            listOf(
                "display", "brightness", "screen", "font", "wallpaper",
                "dark mode", "theme", "refresh rate",
            ),
        ),
        DikcizSettingsDeepLink(
            "sound", "Sound settings", Settings.ACTION_SOUND_SETTINGS,
            listOf("sound", "volume", "ringer", "vibrate", "silent"),
        ),
        DikcizSettingsDeepLink(
            "battery", "Battery settings",
            Settings.ACTION_BATTERY_SAVER_SETTINGS,
            listOf("battery", "power", "charging", "battery saver"),
        ),
        DikcizSettingsDeepLink(
            "notifications", "Notification settings",
            Settings.ACTION_APP_NOTIFICATION_SETTINGS,
            listOf("notifications", "dnd", "do not disturb"),
        ),
        DikcizSettingsDeepLink(
            "dnd-access", "Do Not Disturb access",
            DikcizDnd.SETTINGS_ACTION,
            listOf("dnd", "do not disturb", "notification policy"),
        ),
        DikcizSettingsDeepLink(
            "accessibility", "Accessibility settings",
            Settings.ACTION_ACCESSIBILITY_SETTINGS,
            listOf("accessibility"),
        ),
        DikcizSettingsDeepLink(
            "security", "Security settings", Settings.ACTION_SECURITY_SETTINGS,
            listOf(
                "security", "lock screen", "fingerprint", "face unlock",
                "pin", "password", "privacy",
            ),
        ),
        DikcizSettingsDeepLink(
            "date-time", "Date and time settings", Settings.ACTION_DATE_SETTINGS,
            listOf("date", "time", "clock"),
        ),
        DikcizSettingsDeepLink(
            "storage", "Storage settings",
            Settings.ACTION_INTERNAL_STORAGE_SETTINGS,
            listOf("storage", "space", "disk", "free space"),
        ),
        DikcizSettingsDeepLink(
            "home-app", "Default home app", Settings.ACTION_HOME_SETTINGS,
            listOf("launcher", "home app", "default home"),
        ),
        DikcizSettingsDeepLink(
            "usage-access", "Usage access",
            Settings.ACTION_USAGE_ACCESS_SETTINGS,
            listOf("usage access", "frecency"),
        ),
        DikcizSettingsDeepLink(
            "language", "Language and input",
            Settings.ACTION_LOCALE_SETTINGS,
            listOf("language", "locale", "keyboard", "input method"),
        ),
        DikcizSettingsDeepLink(
            "about", "About phone",
            Settings.ACTION_DEVICE_INFO_SETTINGS,
            listOf("about", "device info", "android version", "build"),
        ),
        DikcizSettingsDeepLink(
            "privacy", "Privacy settings",
            Settings.ACTION_PRIVACY_SETTINGS,
            listOf("privacy", "permissions", "tracking"),
        ),
    )

    /** Tier for an app that fuzzy-matches without a substring. */
    const val FUZZY_ONLY_TIER = 5

    /**
     * Cross-provider tier for a catalog-alias-only app match
     * (P5b Add 6): strictly below Tier 5 literal fuzzy, so a
     * catalog alias never outranks a literal App/Settings hit
     * in universal search either.
     */
    const val CATALOG_ALIAS_TIER = 6

    data class AppCandidate(
        val label: String,
        val component: String,
        val packageName: String,
        val score: Double = 0.0,
        val pinned: Boolean = false,
    )

    data class QueryOutcome(
        val results: List<DikcizSearchResult>,
        val providerStatus: JSONArray,
    )

    /**
     * Run one query over enabled providers. [apps] must already
     * exclude hidden apps; [includeKinds] narrows kinds for scoped
     * callers (privacy: a caller without contacts/files authority
     * gets those providers skipped with a reason, never searched).
     */
    fun query(
        context: Context,
        configuration: DikcizSearchProvidersConfiguration,
        privateState: DikcizSearchProviderPrivateState,
        query: String,
        apps: List<AppCandidate>,
        limit: Int,
        includeKinds: Set<DikcizSearchProviderKind>? = null,
        // Grammar group filter + hidden set for shortcut rows.
        groupMembersByPackage: Map<String, Set<String>> = emptyMap(),
        hiddenPackages: Set<String> = emptySet(),
        // Owner drawer only: custom-action rows name their exact
        // destination (anti-spoof). Command query results carry
        // the scheme class only, never the private destination.
        includePrivateDestinations: Boolean = false,
        // Tranche D: conditional ranking + owner tags/notes,
        // smart groups and saved searches from frecency config.
        conditionalRanking: Boolean = false,
        catalogAliasesByPackage:
            Map<String, List<DikcizCatalogAliasEntry>> = emptyMap(),
        tagsByPackage: Map<String, List<String>> = emptyMap(),
        notesByPackage: Map<String, String> = emptyMap(),
        smartGroups: List<DikcizSmartGroup> = emptyList(),
        savedSearches: List<DikcizSavedSearch> = emptyList(),
    ): QueryOutcome {
        // Search grammar (item 4): scope prefixes restrict
        // kinds, operators filter; matching runs on the
        // remaining text. Scope can only narrow includeKinds,
        // never widen a scoped caller's authority.
        val parsed = DikcizSearchGrammar.parse(query)
        val scopeKinds = parsed.allowedKinds()
        val effectiveKinds = when {
            scopeKinds == null -> includeKinds
            includeKinds == null -> scopeKinds
            else -> includeKinds intersect scopeKinds
        }
        // g: scope: the text names a group, not an app label.
        val effectiveParsed = if (
            parsed.scope == DikcizSearchScope.Groups &&
            parsed.groupFilter == null && parsed.text.isNotBlank()
        ) {
            parsed.copy(groupFilter = parsed.text, text = "")
        } else {
            parsed
        }
        val text = effectiveParsed.text
        val results = mutableListOf<DikcizSearchResult>()
        val status = JSONArray()
        if (parsed.scope == DikcizSearchScope.Help) {
            results += DikcizSearchResult(
                providerId = "grammar",
                kind = DikcizSearchProviderKind.Actions,
                actionId = "grammar-help",
                title = DikcizSearchGrammar.HELP_TEXT,
                subtitle = context.getString(R.string.dikciz_search_grammar),
                tier = 0, score = 0.0, providerOrder = -1,
            )
        }
        if (parsed.scope == DikcizSearchScope.Notifications) {
            status.put(JSONObject()
                .put("providerId", "notifications")
                .put("kind", "notifications")
                .put("enabled", false)
                .put("state", "unavailable")
                .put("reason", "notification_search_deferred_privacy"))
        }
        val queryClass = if (conditionalRanking) {
            DikcizProviderRanking.classify(text)
        } else {
            DikcizProviderRanking.QueryClass.General
        }
        configuration.providers.forEachIndexed { rawOrder, provider ->
            val order = rawOrder + DikcizProviderRanking.orderOffset(
                queryClass, provider.kind,
            )
            val providerStatus = JSONObject()
                .put("providerId", provider.id)
                .put("kind", provider.kind.persistedValue)
                .put("enabled", provider.enabled)
                .put("privacyClass", provider.kind.privacyClass)
                .put("dataLeavesDevice", provider.kind.dataLeavesDevice)
            status.put(providerStatus)
            if (!provider.enabled) {
                providerStatus.put("state", "disabled")
                return@forEachIndexed
            }
            if (effectiveKinds != null && provider.kind !in effectiveKinds) {
                providerStatus.put("state", "skipped")
                    .put("reason", "grant_required")
                return@forEachIndexed
            }
            when (provider.kind) {
                DikcizSearchProviderKind.Apps -> {
                    providerStatus.put("state", "available")
                    val prepared =
                        DikcizFuzzySearch.PreparedQuery(text)
                    for (app in apps) {
                        if (effectiveParsed.isExcluded(app.label, app.packageName) ||
                            !effectiveParsed.matchesExact(app.label, app.packageName) ||
                            !effectiveParsed.matchesGroup(
                                app.packageName, groupMembersByPackage,
                            )
                        ) {
                            continue
                        }
                        // Apps fuzzy-match (keyboard-aware
                        // sequence + initialism); a match with no
                        // substring tier ranks after every
                        // substring match. Owner tags/notes
                        // compete via extraTextScore (-16 handicap,
                        // gated at the query minimum score): the
                        // stronger of label/package and tags/notes
                        // wins, matching rankSearchMatchingBy, so a
                        // strong owner tag can outrank a weak label
                        // score inside tier 5 instead of only
                        // filling in when the label misses.
                        val appScore = prepared.appScore(
                            app.label, app.packageName,
                        )
                        val tags =
                            tagsByPackage[app.packageName].orEmpty()
                        val notes =
                            notesByPackage[app.packageName].orEmpty()
                        val extraScore = if (
                            tags.isEmpty() && notes.isEmpty()
                        ) {
                            null
                        } else {
                            prepared.extraTextScore(
                                (tags.joinToString(" ") + " " + notes)
                                    .trim(),
                            )
                        }
                        val literalScore = when {
                            appScore == null -> extraScore
                            extraScore == null -> appScore
                            else -> maxOf(appScore, extraScore)
                        }
                        // Catalog aliases admit only when every
                        // literal channel missed (Tier 6 below).
                        val catalogScore = if (literalScore == null) {
                            prepared.catalogAliasScore(
                                catalogAliasesByPackage[
                                    DikcizAliasCatalog
                                        .basePackageName(
                                            app.packageName,
                                        )
                                ].orEmpty(),
                            )?.score
                        } else {
                            null
                        }
                        val fuzzyScore = literalScore
                            ?: catalogScore ?: continue
                        // Package name is display-only here: a
                        // package substring must not claim tier 4
                        // and leapfrog tier-5 label matches (e.g.
                        // "AGV" -> AdGuard VPN vs com.agv.foo).
                        val tier = if (literalScore == null) {
                            CATALOG_ALIAS_TIER
                        } else {
                            DikcizSearchRanking.tier(
                                text, app.label, subtitle = null,
                            ) ?: FUZZY_ONLY_TIER
                        }
                        results += DikcizSearchResult(
                            providerId = provider.id,
                            kind = provider.kind,
                            actionId = app.component,
                            title = app.label,
                            subtitle = app.packageName,
                            tier = tier,
                            // Pins outrank score within a tier.
                            score = app.score + if (app.pinned) 1000.0 else 0.0,
                            providerOrder = order,
                            fuzzyScore = fuzzyScore,
                        )
                    }
                }
                DikcizSearchProviderKind.Settings -> {
                    providerStatus.put("state", "available")
                    // One prepared query for every title/alias
                    // tier-5 score below (hoisting discipline,
                    // plan section 7.3).
                    val prepared =
                        DikcizFuzzySearch.PreparedQuery(text)
                    for (link in SETTINGS_DEEP_LINKS) {
                        if (effectiveParsed.isExcluded(link.title, link.id)) {
                            continue
                        }
                        // Settings fuzzy index: substring tiers
                        // first, keyboard-aware fuzzy as tier 5,
                        // so "bt" finds Bluetooth and synonyms
                        // ("hotspot", "font") match by alias.
                        // Tier-5 rows carry the real fuzzy score
                        // (best of title/aliases) so they compete
                        // inside tier 5 instead of tying at 0.
                        val substringTier = DikcizSearchRanking.tier(
                            text, link.title, link.aliases,
                        )
                        val fuzzyScore = if (
                            substringTier == null && text.isNotBlank()
                        ) {
                            (listOf(link.title) + link.aliases)
                                .mapNotNull { prepared.score(it) }
                                .maxOrNull()
                        } else {
                            null
                        }
                        val tier = substringTier
                            ?: if (fuzzyScore != null) {
                                FUZZY_ONLY_TIER
                            } else {
                                continue
                            }
                        results += DikcizSearchResult(
                            provider.id, provider.kind, link.id, link.title,
                            "Android Settings", tier, 0.0, order,
                            fuzzyScore = fuzzyScore ?: 0,
                        )
                    }
                }
                DikcizSearchProviderKind.Actions -> {
                    providerStatus.put("state", "available")
                    for (action in privateState.customActions) {
                        val tier = DikcizSearchRanking.tier(
                            text, action.title, action.aliases,
                        ) ?: continue
                        results += DikcizSearchResult(
                            provider.id, provider.kind, action.id,
                            action.title,
                            customDestinationLabel(
                                action, includePrivateDestinations,
                            ),
                            tier, 0.0, order,
                        )
                    }
                    // Saved searches + smart groups (tranche D):
                    // rows re-run the stored query / list members
                    // in the drawer; execution is owner-UI only.
                    for (saved in DikcizSmartGroups.savedSearchMatches(
                        savedSearches, text,
                    )) {
                        results += DikcizSearchResult(
                            provider.id, provider.kind,
                            SAVED_SEARCH_PREFIX + saved.query,
                            saved.name,
                            context.getString(R.string.dikciz_search_saved, saved.query),
                            tier = 2, score = 0.0, providerOrder = order,
                        )
                    }
                    for (group in smartGroups) {
                        if (text.isBlank() ||
                            DikcizFuzzySearch.matches(text, group.name)
                        ) {
                            val members = DikcizSmartGroups.members(
                                group, apps, tagsByPackage,
                            )
                            results += DikcizSearchResult(
                                provider.id, provider.kind,
                                SMART_GROUP_PREFIX + group.query,
                                group.name,
                                context.getString(R.string.dikciz_search_smart_group, members.size),
                                tier = 2, score = 0.0,
                                providerOrder = order,
                            )
                        }
                    }
                    // App shortcuts/deep links as first-class
                    // fzf results (item 4): own rows under
                    // Actions, ranked by fuzzy score plus the
                    // owning app's frecency. Hidden apps'
                    // shortcuts never appear. Execution
                    // re-validates via LauncherApps and the
                    // drawer confirms before firing.
                    if (text.isNotBlank()) {
                        val appScores = apps.associate {
                            it.packageName to it.score
                        }
                        val prepared =
                            DikcizFuzzySearch.PreparedQuery(text)
                        for (shortcut in appShortcuts(
                            context, hiddenPackages,
                        )) {
                            if (effectiveParsed.isExcluded(
                                    shortcut.label, shortcut.packageName,
                                )
                            ) {
                                continue
                            }
                            val fuzzy = prepared.appScore(
                                shortcut.label,
                                shortcut.packageName,
                            ) ?: continue
                            val tier = DikcizSearchRanking.tier(
                                text, shortcut.label,
                                subtitle = shortcut.appLabel,
                            ) ?: FUZZY_ONLY_TIER
                            results += DikcizSearchResult(
                                providerId = provider.id,
                                kind = provider.kind,
                                actionId = shortcut.actionId,
                                title = shortcut.label,
                                subtitle = context.getString(
                                    R.string.dikciz_search_shortcut,
                                    shortcut.appLabel,
                                ),
                                tier = tier,
                                score = appScores[shortcut.packageName]
                                    ?: 0.0,
                                providerOrder = order,
                                fuzzyScore = fuzzy,
                            )
                        }
                    }
                }
                DikcizSearchProviderKind.Web -> {
                    providerStatus.put("state", "available")
                    if (text.isNotBlank()) {
                        results += webResult(context.resources, provider, text, order)
                    }
                }
                DikcizSearchProviderKind.Contacts -> {
                    if (!contactsPermissionGranted(context)) {
                        providerStatus.put("state", "unavailable")
                            .put(
                                "reason",
                                "contacts_permission_not_declared_or_denied",
                            )
                    } else {
                        providerStatus.put("state", "available")
                        results += contactResults(context, provider, text, order)
                    }
                }
                DikcizSearchProviderKind.Muse -> {
                    val reason = museUnavailableReason(context)
                    if (reason != null) {
                        providerStatus.put("state", "unavailable")
                            .put("reason", reason)
                    } else {
                        providerStatus.put("state", "available")
                        if (text.isNotBlank()) {
                            results += museResult(context.resources, provider, text, order)
                        }
                    }
                }
                DikcizSearchProviderKind.Calendar -> {
                    if (!calendarPermissionGranted(context)) {
                        providerStatus.put("state", "unavailable")
                            .put(
                                "reason",
                                "calendar_permission_or_enrolment_missing",
                            )
                    } else {
                        providerStatus.put("state", "available")
                        results += calendarResults(
                            context, provider, text, order,
                        )
                    }
                }
                DikcizSearchProviderKind.Files -> {
                    if (privateState.fileRoots.isEmpty()) {
                        providerStatus.put("state", "unavailable")
                            .put("reason", "no_file_roots_configured")
                    } else {
                        providerStatus.put("state", "available")
                        results += fileResults(
                            privateState.fileRoots, provider, text, order,
                        )
                        results += mediaStoreResults(
                            context, privateState.fileRoots,
                            provider, text, order,
                        )
                    }
                }
            }
        }
        return QueryOutcome(
            DikcizSearchRanking.rank(results).take(limit),
            status,
        )
    }

    /** The single "search in" row for the web. */
    fun webResult(
        resources: android.content.res.Resources,
        provider: DikcizSearchProvider,
        text: String,
        order: Int,
    ): DikcizSearchResult = DikcizSearchResult(
        provider.id, provider.kind, "web",
        resources.getString(R.string.dikciz_search_web, text.trim()),
        resources.getString(R.string.dikciz_search_web_detail),
        tier = 5, score = 0.0, providerOrder = order,
    )

    /** The single "search in" row for Muse. */
    fun museResult(
        resources: android.content.res.Resources,
        provider: DikcizSearchProvider,
        text: String,
        order: Int,
    ): DikcizSearchResult = DikcizSearchResult(
        provider.id, provider.kind, "muse",
        resources.getString(R.string.dikciz_search_muse, text.trim()),
        resources.getString(R.string.dikciz_search_muse_detail),
        tier = 5, score = 0.0, providerOrder = order,
    )

    /** Why Muse cannot be offered right now, or null when it can. */
    fun museUnavailableReason(context: Context): String? {
        DikcizBridges.attach(context)
        return when {
            DikcizBridges.isCorrupt() || !DikcizBridges.state().muse.enabled ->
                "muse_bridge_disabled"
            DikcizBridgeCommands.packageInfo(
                context, DikcizBridges.MUSE_PACKAGE,
            ) == null -> "muse_not_installed"
            else -> null
        }
    }

    // T8 second gate: contacts search needs the Android
    // permission AND phone enrolment; neither alone enables it.
    fun contactsPermissionGranted(context: Context): Boolean {
        DikcizDataSurface.attach(context)
        return context.checkSelfPermission(
            Manifest.permission.READ_CONTACTS,
        ) == PackageManager.PERMISSION_GRANTED &&
            DikcizDataSurface.enrolled("contacts", write = false)
    }

    private fun contactResults(
        context: Context,
        provider: DikcizSearchProvider,
        query: String,
        order: Int,
    ): List<DikcizSearchResult> {
        val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
        )
        val results = mutableListOf<DikcizSearchResult>()
        runCatching {
            context.contentResolver.query(
                uri, projection,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
                arrayOf("%${query.trim()}%"),
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC",
            )?.use { cursor ->
                while (cursor.moveToNext() && results.size < MAXIMUM_CONTACT_RESULTS) {
                    val contactId = cursor.getLong(0)
                    val name = cursor.getString(1) ?: continue
                    val number = cursor.getString(2)
                    val tier = DikcizSearchRanking.tier(query, name, subtitle = number)
                        ?: continue
                    // Contact actions (tranche D): view, call
                    // (dialer, never direct CALL), message.
                    // Numbers resolve again at execute time.
                    results += DikcizSearchResult(
                        provider.id, provider.kind,
                        "contact:$contactId", name, number, tier, 0.0, order,
                    )
                    if (!number.isNullOrBlank()) {
                        results += DikcizSearchResult(
                            provider.id, provider.kind,
                            "contact:$contactId:call",
                            "Call $name", number, tier + 1, 0.0, order,
                        )
                        results += DikcizSearchResult(
                            provider.id, provider.kind,
                            "contact:$contactId:message",
                            "Message $name", number, tier + 1, 0.0, order,
                        )
                    }
                }
            }
        }
        return results
    }

    private fun fileResults(
        roots: List<String>,
        provider: DikcizSearchProvider,
        query: String,
        order: Int,
    ): List<DikcizSearchResult> {
        val results = mutableListOf<DikcizSearchResult>()
        var visited = 0
        val needle = query.trim().lowercase()
        for (rootPath in roots) {
            // Re-canonicalize at search time: a root that has
            // become a symlink into private storage since it was
            // configured is skipped, and children escaping the
            // canonical root through symlinks are never listed.
            val canonicalRoot = canonicalFileRoot(rootPath) ?: continue
            val root = File(canonicalRoot)
            if (!root.isDirectory) continue
            val stack = ArrayDeque<Pair<File, Int>>()
            stack.add(root to 0)
            while (stack.isNotEmpty() && visited < MAXIMUM_FILE_ENTRIES &&
                results.size < MAXIMUM_FILE_RESULTS
            ) {
                val (directory, depth) = stack.removeLast()
                val children = runCatching { directory.listFiles() }
                    .getOrNull() ?: continue
                for (child in children) {
                    visited++
                    if (visited >= MAXIMUM_FILE_ENTRIES) break
                    val canonicalChild = runCatching {
                        child.canonicalPath
                    }.getOrNull() ?: continue
                    if (canonicalChild != canonicalRoot &&
                        !canonicalChild.startsWith("$canonicalRoot/")
                    ) {
                        continue
                    }
                    if (isCredentialPath(File(canonicalChild)) ||
                        DikcizFileCommands.isProtectedPath(
                            File(canonicalChild),
                        )
                    ) {
                        continue
                    }
                    if (child.name.lowercase().contains(needle)) {
                        val tier = DikcizSearchRanking.tier(
                            query, child.name, subtitle = canonicalChild,
                        )
                        if (tier != null) {
                            results += DikcizSearchResult(
                                provider.id, provider.kind,
                                canonicalChild, child.name,
                                canonicalChild, tier, 0.0, order,
                            )
                        }
                    }
                    if (child.isDirectory && depth < MAXIMUM_FILE_DEPTH &&
                        !child.name.startsWith(".")
                    ) {
                        stack.add(File(canonicalChild) to depth + 1)
                    }
                }
            }
        }
        return results
    }

    private fun isCredentialPath(file: File): Boolean {
        val path = file.absolutePath.lowercase()
        val name = file.name.lowercase()
        return name in setOf(".env", "id_rsa", "id_ed25519") ||
            name.endsWith(".jks") || name.endsWith(".keystore") ||
            name.endsWith(".pem") || name.endsWith(".key") ||
            "/.ssh/" in path || "/.aws/" in path || "/.gnupg/" in path ||
            "credential" in name || "secret" in name
    }


    const val SAVED_SEARCH_PREFIX = "saved:"
    const val SMART_GROUP_PREFIX = "smart:"
    const val MEDIASTORE_PREFIX = "mediastore:"

    fun calendarPermissionGranted(context: Context): Boolean {
        DikcizDataSurface.attach(context)
        return context.checkSelfPermission(
            Manifest.permission.READ_CALENDAR,
        ) == PackageManager.PERMISSION_GRANTED &&
            DikcizDataSurface.enrolled("calendar", write = false)
    }

    private fun contactNumber(context: Context, contactId: Long): String? =
        runCatching {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID + " = ?",
                arrayOf(contactId.toString()), null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrElse { null }

    /**
     * Calendar event search over Instances in a bounded window
     * (past 30d, next 180d), title match only. Enrolment +
     * permission gated by the caller.
     */
    private fun calendarResults(
        context: Context,
        provider: DikcizSearchProvider,
        query: String,
        order: Int,
    ): List<DikcizSearchResult> {
        if (query.isBlank()) return emptyList()
        val now = System.currentTimeMillis()
        val day = 24L * 60 * 60 * 1000
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
            .appendPath((now - 30 * day).toString())
            .appendPath((now + 180 * day).toString()).build()
        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.EVENT_LOCATION,
        )
        val results = mutableListOf<DikcizSearchResult>()
        runCatching {
            context.contentResolver.query(
                uri, projection,
                CalendarContract.Instances.TITLE + " LIKE ?",
                arrayOf("%${query.trim()}%"),
                CalendarContract.Instances.BEGIN + " ASC",
            )?.use { cursor ->
                while (cursor.moveToNext() &&
                    results.size < MAXIMUM_CALENDAR_RESULTS
                ) {
                    val title = cursor.getString(1) ?: continue
                    val tier = DikcizSearchRanking.tier(
                        query, title, subtitle = cursor.getString(3),
                    ) ?: continue
                    val begin = cursor.getLong(2)
                    results += DikcizSearchResult(
                        provider.id, provider.kind,
                        "event:" + cursor.getLong(0), title,
                        java.text.DateFormat.getDateTimeInstance(
                            java.text.DateFormat.MEDIUM,
                            java.text.DateFormat.SHORT,
                        ).format(java.util.Date(begin)),
                        tier, 0.0, order,
                    )
                }
            }
        }
        return results
    }

    /**
     * MediaStore search, only under explicit owner roots: a row
     * surfaces only when its relative path sits under one of the
     * configured roots (or the root is the shared-storage root
     * itself). Without media permission the provider returns
     * only this app's own media — empty is honest, no new
     * permission is declared for this.
     */
    private fun mediaStoreResults(
        context: Context,
        roots: List<String>,
        provider: DikcizSearchProvider,
        query: String,
        order: Int,
    ): List<DikcizSearchResult> {
        if (query.isBlank() ||
            android.os.Build.VERSION.SDK_INT < 29
        ) {
            // RELATIVE_PATH needs API 29; older devices keep
            // plain explicit-root file search only.
            return emptyList()
        }
        val canonicalRoots = roots.mapNotNull { canonicalFileRoot(it) }
        if (canonicalRoots.isEmpty()) return emptyList()
        val collection = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.RELATIVE_PATH,
            MediaStore.Files.FileColumns.MIME_TYPE,
        )
        val results = mutableListOf<DikcizSearchResult>()
        runCatching {
            context.contentResolver.query(
                collection, projection,
                MediaStore.Files.FileColumns.DISPLAY_NAME + " LIKE ?",
                arrayOf("%${query.trim()}%"), null,
            )?.use { cursor ->
                while (cursor.moveToNext() &&
                    results.size < MAXIMUM_FILE_RESULTS
                ) {
                    val name = cursor.getString(1) ?: continue
                    val relative = cursor.getString(2).orEmpty()
                    val underRoot = canonicalRoots.any { root ->
                        root == "/storage/emulated/0" ||
                            root == "/sdcard" ||
                            ("/storage/emulated/0/" + relative)
                                .startsWith(root.trimEnd('/') + "/") ||
                            ("/sdcard/" + relative)
                                .startsWith(root.trimEnd('/') + "/")
                    }
                    if (!underRoot) continue
                    if (isCredentialPath(File(name))) continue
                    val tier = DikcizSearchRanking.tier(
                        query, name, subtitle = relative,
                    ) ?: continue
                    val uri = android.content.ContentUris
                        .withAppendedId(collection, cursor.getLong(0))
                    results += DikcizSearchResult(
                        provider.id, provider.kind,
                        MEDIASTORE_PREFIX + uri.toString(),
                        name, relative, tier, 0.0, order,
                    )
                }
            }
        }
        return results
    }

    /**
     * Execute one result by ID, re-validating at fire time. Custom
     * actions resolve against private state; the caller never
     * supplies an intent. Returns an honest outcome document.
     */
    fun execute(
        context: Context,
        provider: DikcizSearchProvider,
        privateState: DikcizSearchProviderPrivateState,
        actionId: String,
        query: String?,
        actor: DikcizActor? = null,
        launchComponent: (ComponentName) -> Boolean,
    ): JSONObject {
        fun outcome(state: String, reason: String? = null) = JSONObject()
            .put("providerId", provider.id)
            .put("kind", provider.kind.persistedValue)
            .put("actionId", actionId)
            .put("outcome", state)
            .apply { reason?.let { put("reason", it) } }
        if (!provider.enabled) return outcome("provider_disabled")
        return when (provider.kind) {
            DikcizSearchProviderKind.Apps -> {
                val component = ComponentName.unflattenFromString(actionId)
                    ?: return outcome("invalid_action")
                if (launchComponent(component)) {
                    outcome("launched")
                } else {
                    outcome("target_unavailable")
                }
            }
            DikcizSearchProviderKind.Settings -> {
                val link = SETTINGS_DEEP_LINKS.firstOrNull { it.id == actionId }
                    ?: return outcome("invalid_action")
                startActivity(context, Intent(link.action), outcome("launched"))
                    ?: outcome("target_unavailable")
            }
            DikcizSearchProviderKind.Web -> {
                val text = query?.trim().orEmpty()
                if (text.isEmpty()) return outcome("query_required")
                val url = privateState.webSearchUrlTemplate.replace(
                    "{query}",
                    URLEncoder.encode(text, StandardCharsets.UTF_8.name()),
                )
                val uri = Uri.parse(url)
                if (uri.scheme != "https" ||
                    runCatching {
                        validateWebTemplate(
                            privateState.webSearchUrlTemplate, "template",
                        )
                    }.isFailure
                ) {
                    return outcome("invalid_template")
                }
                startActivity(
                    context,
                    Intent(Intent.ACTION_VIEW, uri),
                    outcome("launched").put("dataLeavesDevice", true),
                ) ?: outcome("target_unavailable")
            }
            DikcizSearchProviderKind.Actions -> {
                if (actionId.startsWith(SAVED_SEARCH_PREFIX) ||
                    actionId.startsWith(SMART_GROUP_PREFIX)
                ) {
                    // Re-running a query is a drawer action; the
                    // command surface gets the query back, it
                    // does not execute anything itself.
                    return outcome("rerun_query").put(
                        "query",
                        actionId.substringAfter(':'),
                    )
                }
                if (actionId == "grammar-help") {
                    return outcome("unsupported", "grammar_help")
                }
                if (actionId.startsWith(SHORTCUT_ACTION_PREFIX)) {
                    return executeShortcut(context, actionId) { state, reason ->
                        outcome(state, reason)
                    }
                }
                val action = privateState.customActions
                    .firstOrNull { it.id == actionId }
                    ?: return outcome("invalid_action")
                val intent = validatedCustomIntent(action)
                    ?: return outcome("invalid_action")
                startActivity(context, intent, outcome("launched"))
                    ?: outcome("target_unavailable")
            }
            DikcizSearchProviderKind.Contacts -> {
                if (!contactsPermissionGranted(context)) {
                    return outcome("permission_required")
                }
                val parts = actionId.removePrefix("contact:")
                    .split(":")
                val contactId = parts.firstOrNull()?.toLongOrNull()
                    ?: return outcome("invalid_action")
                when (parts.getOrNull(1)) {
                    null, "view" -> {
                        val uri = Uri.withAppendedPath(
                            ContactsContract.Contacts.CONTENT_URI,
                            contactId.toString(),
                        )
                        startActivity(
                            context,
                            Intent(Intent.ACTION_VIEW, uri),
                            outcome("launched"),
                        ) ?: outcome("target_unavailable")
                    }
                    "call", "message" -> {
                        // Resolve the number fresh; the actionId
                        // never carries it.
                        val number = contactNumber(context, contactId)
                            ?: return outcome("target_unavailable")
                        val intent = if (parts[1] == "call") {
                            Intent(
                                Intent.ACTION_DIAL,
                                Uri.parse("tel:$number"),
                            )
                        } else {
                            Intent(
                                Intent.ACTION_SENDTO,
                                Uri.parse("smsto:$number"),
                            )
                        }
                        startActivity(context, intent, outcome("launched"))
                            ?: outcome("target_unavailable")
                    }
                    else -> outcome("invalid_action")
                }
            }
            DikcizSearchProviderKind.Calendar -> {
                if (!calendarPermissionGranted(context)) {
                    return outcome("permission_required")
                }
                val eventId = actionId.removePrefix("event:")
                    .toLongOrNull() ?: return outcome("invalid_action")
                val uri = CalendarContract.Events.CONTENT_URI
                    .buildUpon().appendPath(eventId.toString()).build()
                startActivity(
                    context, Intent(Intent.ACTION_VIEW, uri),
                    outcome("launched"),
                ) ?: outcome("target_unavailable")
            }
            DikcizSearchProviderKind.Muse -> {
                if (actionId != "muse") return outcome("invalid_action")
                val text = query?.trim().orEmpty()
                if (text.isEmpty()) return outcome("query_required")
                val opened = runCatching {
                    DikcizBridgeCommands.openMuse(
                        context, "shareText", text.take(8192),
                        requireBridge = true,
                        actor = actor
                            ?: DikcizActor.ownerUi("searchProvider"),
                    )
                }
                if (opened.isSuccess) {
                    outcome("launched")
                        .put("dataLeavesDevice", true)
                        .put(
                            "fallback",
                            opened.getOrNull()
                                ?.optBoolean("fallback") ?: false,
                        )
                } else {
                    outcome(
                        "target_unavailable",
                        (opened.exceptionOrNull()
                            as? DikcizAutomationRequestException)?.code,
                    )
                }
            }
            DikcizSearchProviderKind.Files -> {
                // MediaStore rows open via their content URI
                // (grant flag, no path disclosure); plain file
                // rows stay informational — opening arbitrary
                // paths needs a grant this surface does not mint.
                if (actionId.startsWith(MEDIASTORE_PREFIX)) {
                    val uri = Uri.parse(
                        actionId.removePrefix(MEDIASTORE_PREFIX),
                    )
                    if (uri.scheme != "content" ||
                        uri.authority != MediaStore.AUTHORITY
                    ) {
                        outcome("invalid_action")
                    } else {
                        startActivity(
                            context,
                            Intent(Intent.ACTION_VIEW, uri)
                                .addFlags(
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                                ),
                            outcome("launched"),
                        ) ?: outcome("target_unavailable")
                    }
                } else {
                    outcome("unsupported", "file_results_are_informational")
                }
            }
        }
    }

    const val SHORTCUT_ACTION_PREFIX = "shortcut:"

    internal data class AppShortcutRow(
        val actionId: String,
        val packageName: String,
        val label: String,
        val appLabel: String,
    )

    /**
     * Launcher shortcuts (manifest/dynamic/pinned) for the
     * current user. Requires the home role; any failure
     * (no role, binder error) yields no rows, never a crash.
     * Bounded: at most 4 per package, 200 total.
     */
    @Volatile
    private var shortcutCache: Pair<Long, List<AppShortcutRow>>? = null

    /** An app changed its shortcuts: the next search asks Android again. */
    internal fun forgetShortcuts() {
        shortcutCache = null
    }

    internal fun appShortcuts(
        context: Context,
        hiddenPackages: Set<String>,
    ): List<AppShortcutRow> {
        // Binder enumeration per keystroke is waste; 60s cache.
        // Hidden filtering applies after the cache so a hide
        // takes effect immediately.
        val cached = shortcutCache
        val now = System.currentTimeMillis()
        val rows = if (cached != null && now - cached.first < 60_000) {
            cached.second
        } else {
            val fresh = enumerateShortcuts(context)
            shortcutCache = now to fresh
            fresh
        }
        return rows.filter { it.packageName !in hiddenPackages }
    }

    private fun enumerateShortcuts(
        context: Context,
    ): List<AppShortcutRow> = runCatching {
        val launcherApps = context.getSystemService(
            android.content.pm.LauncherApps::class.java,
        ) ?: return@runCatching emptyList()
        if (!launcherApps.hasShortcutHostPermission()) {
            return@runCatching emptyList()
        }
        val query = android.content.pm.LauncherApps.ShortcutQuery()
            .setQueryFlags(
                android.content.pm.LauncherApps.ShortcutQuery
                    .FLAG_MATCH_DYNAMIC or
                    android.content.pm.LauncherApps.ShortcutQuery
                        .FLAG_MATCH_MANIFEST or
                    android.content.pm.LauncherApps.ShortcutQuery
                        .FLAG_MATCH_PINNED,
            )
        val shortcuts = launcherApps.getShortcuts(
            query, android.os.Process.myUserHandle(),
        ).orEmpty()
        val packageManager = context.packageManager
        shortcuts
            .filter { it.isEnabled }
            .groupBy { it.`package` }
            .values.flatMap { it.take(4) }
            .take(200)
            .map { shortcut ->
                val appLabel = runCatching {
                    packageManager.getApplicationLabel(
                        packageManager.getApplicationInfo(
                            shortcut.`package`, 0,
                        ),
                    ).toString()
                }.getOrElse { shortcut.`package` }
                AppShortcutRow(
                    actionId = SHORTCUT_ACTION_PREFIX +
                        shortcut.`package` + "/" + shortcut.id,
                    packageName = shortcut.`package`,
                    label = (shortcut.longLabel
                        ?: shortcut.shortLabel)?.toString()
                        ?: shortcut.id,
                    appLabel = appLabel,
                )
            }
    }.getOrElse { emptyList() }

    private fun executeShortcut(
        context: Context,
        actionId: String,
        outcome: (String, String?) -> JSONObject,
    ): JSONObject {
        val rest = actionId.removePrefix(SHORTCUT_ACTION_PREFIX)
        val separator = rest.indexOf('/')
        if (separator <= 0 || separator == rest.lastIndex) {
            return outcome("invalid_action", null)
        }
        val packageName = rest.substring(0, separator)
        val shortcutId = rest.substring(separator + 1)
        if (!DikcizFrecencyCodec.isValidPackage(packageName)) {
            return outcome("invalid_action", null)
        }
        // Hidden apps' shortcuts never execute through search,
        // whoever asks (hide gates this launcher's surfaces).
        if (packageName in DikcizHiddenApps.load(context)) {
            return outcome("target_unavailable", null)
        }
        return runCatching {
            val launcherApps = context.getSystemService(
                android.content.pm.LauncherApps::class.java,
            ) ?: return outcome("target_unavailable", null)
            launcherApps.startShortcut(
                packageName, shortcutId, DikcizOpeningOrigin.bounds, DikcizOpeningOrigin.options,
                android.os.Process.myUserHandle(),
            )
            DikcizGraphSessionHooks.notifyUnknownStart()
            outcome("launched", null)
        }.getOrElse { outcome("target_unavailable", null) }
    }

    private fun startActivity(
        context: Context,
        intent: Intent,
        success: JSONObject,
    ): JSONObject? = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), DikcizOpeningOrigin.options)
        // A-2: provider starts bypass recordLaunchEvent;
        // end the graph session so nothing links across.
        DikcizGraphSessionHooks.notifyUnknownStart()
        success
    } catch (_: RuntimeException) {
        null
    }

    /**
     * Closed custom-action allowlist (T4 review B2): exactly three
     * intent actions, each bound to its data schemes. No CALL
     * (direct dial), no settings actions, no SEND/share, no
     * arbitrary dotted action into an exported component. Data is
     * required and shape-checked per scheme; there is no
     * component and there are no extras.
     */
    val ALLOWED_CUSTOM_ACTIONS: Map<String, Set<String>> = mapOf(
        Intent.ACTION_VIEW to setOf("https", "http", "geo", "market"),
        Intent.ACTION_DIAL to setOf("tel"),
        Intent.ACTION_SENDTO to setOf("mailto", "sms", "smsto"),
    )

    private val PHONE_PATTERN = Regex("""\+?[0-9*#][0-9*#,.()\-]{2,31}""")
    private val MAILTO_PATTERN = Regex(
        """[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9-]+(\.[A-Za-z0-9-]+)+""" +
            """(\?(subject|body|cc|bcc)=[^&\s]*""" +
            """(&(subject|body|cc|bcc)=[^&\s]*)*)?""",
    )
    private val GEO_PATTERN = Regex(
        """-?\d{1,3}(\.\d+)?,-?\d{1,3}(\.\d+)?""" +
            """(;u=\d+(\.\d+)?)?(\?q=[^\s]+)?|\?q=[^\s]+""",
    )
    private val MARKET_PATTERN = Regex(
        """//details\?id=[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+""" +
            """(&[^\s]*)?|//search\?q=[^\s]+""",
    )
    private val HOST_PATTERN = Regex(
        """[A-Za-z0-9-]+(\.[A-Za-z0-9-]+)*(:\d{1,5})?""",
    )

    /** Pure scheme check (unit-testable; no Android Uri). */
    fun customDataSchemeAllowed(data: String): Boolean {
        val scheme = data.substringBefore(':', "").lowercase()
        return ALLOWED_CUSTOM_ACTIONS.values.any { scheme in it } &&
            customDataShapeAllowed(scheme, data)
    }

    /** Per-scheme data shape: the part after `scheme:`. */
    fun customDataShapeAllowed(scheme: String, data: String): Boolean {
        if (data.length > 1024 ||
            data.any { it.isISOControl() || it.isWhitespace() || it == '\\' }
        ) {
            return false
        }
        val rest = data.substringAfter(':', "")
        if (rest.isEmpty()) return false
        return when (scheme) {
            "tel" -> PHONE_PATTERN.matches(rest)
            "sms", "smsto" -> {
                val number = rest.substringBefore('?')
                val query = rest.substringAfter('?', "")
                PHONE_PATTERN.matches(number) &&
                    (query.isEmpty() || query.startsWith("body="))
            }
            "mailto" -> MAILTO_PATTERN.matches(rest) &&
                "%0a" !in rest.lowercase() && "%0d" !in rest.lowercase()
            "geo" -> GEO_PATTERN.matches(rest)
            "market" -> MARKET_PATTERN.matches(rest)
            "https", "http" -> {
                if (!rest.startsWith("//")) {
                    false
                } else {
                    val authority = rest.removePrefix("//")
                        .substringBefore('/').substringBefore('?')
                        .substringBefore('#')
                    // No userinfo: https://trusted@evil must not
                    // read as a trusted host.
                    '@' !in authority && HOST_PATTERN.matches(authority)
                }
            }
            else -> false
        }
    }

    /** Closed-set verdict for one custom action (pure). */
    fun customActionAllowed(action: DikcizCustomSearchAction): Boolean {
        val schemes = ALLOWED_CUSTOM_ACTIONS[action.intentAction]
            ?: return false
        val data = action.data ?: return false
        val scheme = data.substringBefore(':', "").lowercase()
        return scheme in schemes && customDataShapeAllowed(scheme, data)
    }

    /**
     * Anti-spoof row label: a custom action always names itself
     * and its destination class, so it cannot present as an app
     * or Android Settings result. [includeDestination] (owner
     * drawer only) names the exact destination; command results
     * get the scheme class only.
     */
    fun customDestinationLabel(
        action: DikcizCustomSearchAction,
        includeDestination: Boolean,
    ): String {
        val data = action.data.orEmpty()
        val scheme = data.substringBefore(':', "").lowercase()
        val verb = when {
            action.intentAction == Intent.ACTION_DIAL ->
                "opens dialer"
            action.intentAction == Intent.ACTION_SENDTO &&
                scheme == "mailto" -> "composes email"
            action.intentAction == Intent.ACTION_SENDTO ->
                "composes message"
            scheme == "geo" -> "opens map"
            scheme == "market" -> "opens app store"
            scheme == "https" || scheme == "http" -> "opens web link"
            else -> "opens link"
        }
        if (!includeDestination) {
            return "Custom action · $verb ($scheme)"
        }
        val destination = when (scheme) {
            "https", "http" -> data.substringAfter("://", data)
                .substringBefore('/').substringBefore('?')
            else -> data.substringAfter(':', data)
                .substringBefore('?')
        }
        return "Custom action · $verb: $destination"
    }

    fun validatedCustomIntent(action: DikcizCustomSearchAction): Intent? {
        if (!customActionAllowed(action)) return null
        return Intent(action.intentAction, Uri.parse(action.data))
    }

    fun validateCustomAction(action: DikcizCustomSearchAction, context: String) {
        DikcizStrictJson.validateText(
            action.id, "$context.id", 80, DikcizStrictJson.ID_PATTERN,
        )
        DikcizStrictJson.validateText(action.title, "$context.title", 120)
        if (action.aliases.size > 8) {
            throw HomeConfigException("$context.aliases must contain at most 8 aliases")
        }
        action.aliases.forEach { alias ->
            DikcizStrictJson.validateText(alias, "$context.aliases", 64)
        }
        if (!customActionAllowed(action)) {
            throw HomeConfigException(
                "$context intent is not in the closed custom-action " +
                    "allowlist: VIEW with https/http/geo/market data, " +
                    "DIAL with tel data, or SENDTO with " +
                    "mailto/sms/smsto data; data is required and " +
                    "shape-checked, no component or extras",
            )
        }
    }

    fun validateWebTemplate(template: String, context: String) {
        val authority = template.removePrefix("https://")
            .substringBefore('/').substringBefore('?')
            .substringBefore('#')
        if (template.length > 512 || "{query}" !in template ||
            template.any { it.isISOControl() || it.isWhitespace() || it == '\\' } ||
            !template.startsWith("https://") ||
            '@' in authority || !HOST_PATTERN.matches(authority)
        ) {
            throw HomeConfigException(
                "$context must be an https URL template containing " +
                    "{query} with a plain host (no userinfo)",
            )
        }
    }

    /**
     * Canonical file-search root, or null when the root is not an
     * absolute, non-private path. Canonicalization resolves `..`
     * and symlinks before the private-storage check, so
     * `/sdcard/../../data/data/...` and a symlinked root into app
     * storage are both refused.
     */
    fun canonicalFileRoot(root: String): String? {
        if (!root.startsWith("/") || root.length > 512 ||
            root.any { it.isISOControl() }
        ) {
            return null
        }
        // Lexical normalization first and last: canonicalPath on a
        // path whose intermediates do not exist can keep a leading
        // `/..` segment, which must never reach the prefix check
        // (or storage) uncollapsed.
        fun normalize(path: String): String {
            val segments = mutableListOf<String>()
            for (segment in path.split('/')) {
                when (segment) {
                    "", "." -> Unit
                    ".." -> if (segments.isNotEmpty()) {
                        segments.removeAt(segments.lastIndex)
                    }
                    else -> segments += segment
                }
            }
            return "/" + segments.joinToString("/")
        }
        val canonical = normalize(
            runCatching { File(normalize(root)).canonicalPath }
                .getOrNull() ?: return null,
        )
        val blockedPrefixes = listOf(
            "/proc", "/sys", "/dev", "/data/data", "/data/user",
            "/data/user_de", "/data/misc", "/data/system",
            "/data/app", "/data/local/tmp/.ssh",
        )
        if (canonical in setOf("/", "/data", "/data/local") ||
            blockedPrefixes.any {
                canonical == it || canonical.startsWith("$it/")
            }
        ) {
            return null
        }
        return canonical
    }

    fun validateFileRoot(root: String, context: String) {
        DikcizStrictJson.validateText(root, context, 512)
        if (canonicalFileRoot(root) == null) {
            throw HomeConfigException(
                "$context must be an absolute path outside " +
                    "app-private and system storage",
            )
        }
    }

    private const val MAXIMUM_CONTACT_RESULTS = 20
    private const val MAXIMUM_CALENDAR_RESULTS = 20
    private const val MAXIMUM_FILE_RESULTS = 50
    private const val MAXIMUM_FILE_ENTRIES = 2000
    private const val MAXIMUM_FILE_DEPTH = 6
}

internal object DikcizSearchProvidersCodec {
    const val SEARCH_PROVIDERS_KEY = "searchProviders"
    private const val VERSION = 1
    private val KEYS = setOf("version", "providers")
    private val PROVIDER_KEYS = setOf("id", "kind", "enabled", "title")
    private val PATCH_KEYS = setOf(
        "providers", "customActions", "fileRoots", "webSearchUrlTemplate",
    )
    private val CUSTOM_ACTION_KEYS = setOf(
        "id", "title", "aliases", "intentAction", "data",
    )

    fun parseOptional(
        launcher: JSONObject,
        context: String,
    ): DikcizSearchProvidersConfiguration {
        if (!launcher.has(SEARCH_PROVIDERS_KEY)) {
            return DikcizSearchProvidersConfiguration()
        }
        val providersContext = "$context.$SEARCH_PROVIDERS_KEY"
        val document = launcher.opt(SEARCH_PROVIDERS_KEY) as? JSONObject
            ?: throw HomeConfigException("$providersContext must be an object")
        return parse(document, providersContext)
    }

    fun parse(
        document: JSONObject,
        context: String,
    ): DikcizSearchProvidersConfiguration {
        DikcizStrictJson.requireOnlyKeys(document, KEYS, context)
        DikcizStrictJson.requireVersion(document, context, VERSION)
        val providers = if (document.has("providers")) {
            parseProviders(document, context)
        } else {
            DikcizSearchProvidersConfiguration.DEFAULT_PROVIDERS
        }
        val configuration = DikcizSearchProvidersConfiguration(providers)
        validate(configuration, context)
        return configuration
    }

    private fun parseProviders(
        document: JSONObject,
        context: String,
    ): List<DikcizSearchProvider> =
        DikcizStrictJson.objectList(
            document, "providers", context,
            DikcizSearchProvidersConfiguration.MAXIMUM_PROVIDERS,
        ).mapIndexed { index, provider ->
            parseProvider(provider, "$context.providers[$index]")
        }

    fun parseProvider(document: JSONObject, context: String): DikcizSearchProvider {
        DikcizStrictJson.requireOnlyKeys(document, PROVIDER_KEYS, context)
        val kindValue = DikcizStrictJson.requireString(
            document, "kind", context, 32,
        )
        val kind = DikcizSearchProviderKind.fromPersistedValue(kindValue)
            ?: throw HomeConfigException("$context.kind is not a provider kind")
        return DikcizSearchProvider(
            id = DikcizStrictJson.requireString(
                document, "id", context, 80, DikcizStrictJson.ID_PATTERN,
            ),
            kind = kind,
            enabled = DikcizStrictJson.optionalBoolean(
                document, "enabled", context, true,
            ),
            title = DikcizStrictJson.optionalString(document, "title", context, 120),
        )
    }

    fun parseCustomAction(
        document: JSONObject,
        context: String,
    ): DikcizCustomSearchAction {
        DikcizStrictJson.requireOnlyKeys(document, CUSTOM_ACTION_KEYS, context)
        val action = DikcizCustomSearchAction(
            id = DikcizStrictJson.requireString(
                document, "id", context, 80, DikcizStrictJson.ID_PATTERN,
            ),
            title = DikcizStrictJson.requireString(document, "title", context, 120),
            aliases = DikcizStrictJson.stringList(
                document, "aliases", context, 8, 64,
            ),
            intentAction = DikcizStrictJson.requireString(
                document, "intentAction", context, 128,
            ),
            data = DikcizStrictJson.optionalString(document, "data", context, 1024),
        )
        DikcizSearchProviders.validateCustomAction(action, context)
        return action
    }

    fun validate(
        configuration: DikcizSearchProvidersConfiguration,
        context: String,
    ) {
        if (configuration.providers.isEmpty() ||
            configuration.providers.size >
            DikcizSearchProvidersConfiguration.MAXIMUM_PROVIDERS
        ) {
            throw HomeConfigException(
                "$context.providers must contain 1 to " +
                    "${DikcizSearchProvidersConfiguration.MAXIMUM_PROVIDERS} providers",
            )
        }
        val ids = configuration.providers.map { it.id.lowercase() }
        if (ids.distinct().size != ids.size) {
            throw HomeConfigException("$context.providers has duplicate provider IDs")
        }
        for (provider in configuration.providers) {
            DikcizStrictJson.validateText(
                provider.id, "$context.providers.id", 80,
                DikcizStrictJson.ID_PATTERN,
            )
            provider.title?.let {
                DikcizStrictJson.validateText(it, "$context.providers.title", 120)
            }
        }
    }

    data class PatchResult(
        val configuration: DikcizSearchProvidersConfiguration,
        val privateState: DikcizSearchProviderPrivateState?,
    )

    /**
     * `searchProvidersUpdate` patch. Provider enable/order is
     * config; custom actions, file roots and the web template are
     * private state returned for the caller to persist after the
     * config save commits.
     */
    fun applyPatch(
        current: DikcizSearchProvidersConfiguration,
        currentPrivate: DikcizSearchProviderPrivateState,
        patch: JSONObject,
        context: String,
    ): PatchResult {
        DikcizStrictJson.requireOnlyKeys(patch, PATCH_KEYS, context)
        if (patch.length() == 0) {
            throw HomeConfigException("$context must change at least one field")
        }
        val configuration = if (patch.has("providers")) {
            DikcizSearchProvidersConfiguration(parseProviders(patch, context))
        } else {
            current
        }
        validate(configuration, context)
        var privateState: DikcizSearchProviderPrivateState? = null
        if (patch.has("customActions") || patch.has("fileRoots") ||
            patch.has("webSearchUrlTemplate")
        ) {
            val customActions = if (patch.has("customActions")) {
                DikcizStrictJson.objectList(
                    patch, "customActions", context,
                    DikcizSearchProviderPrivateState.MAXIMUM_CUSTOM_ACTIONS,
                ).mapIndexed { index, action ->
                    parseCustomAction(action, "$context.customActions[$index]")
                }.also { actions ->
                    val ids = actions.map { it.id.lowercase() }
                    if (ids.distinct().size != ids.size) {
                        throw HomeConfigException(
                            "$context.customActions has duplicate action IDs",
                        )
                    }
                }
            } else {
                currentPrivate.customActions
            }
            val fileRoots = if (patch.has("fileRoots")) {
                // Stored canonical: what was validated is what is
                // searched, with no `..`/symlink aliasing.
                DikcizStrictJson.stringList(
                    patch, "fileRoots", context,
                    DikcizSearchProviderPrivateState.MAXIMUM_FILE_ROOTS, 512,
                ).map { root ->
                    DikcizSearchProviders.validateFileRoot(
                        root, "$context.fileRoots",
                    )
                    checkNotNull(
                        DikcizSearchProviders.canonicalFileRoot(root),
                    )
                }.distinct()
            } else {
                currentPrivate.fileRoots
            }
            val template = if (patch.has("webSearchUrlTemplate")) {
                DikcizStrictJson.requireString(
                    patch, "webSearchUrlTemplate", context, 512,
                ).also {
                    DikcizSearchProviders.validateWebTemplate(
                        it, "$context.webSearchUrlTemplate",
                    )
                }
            } else {
                currentPrivate.webSearchUrlTemplate
            }
            privateState = DikcizSearchProviderPrivateState(
                customActions, fileRoots, template,
            )
        }
        return PatchResult(configuration, privateState)
    }

    fun DikcizSearchProvidersConfiguration.toJson(): JSONObject = JSONObject()
        .put("version", VERSION)
        .put("providers", JSONArray(providers.map(DikcizSearchProvider::toJson)))

    /**
     * `searchProvidersGet` result. [includePrivateDetails] gates
     * file roots and the web template host; custom actions are
     * always title/alias projections, never intent payloads.
     */
    fun resultJson(
        context: Context,
        configuration: DikcizSearchProvidersConfiguration,
        privateState: DikcizSearchProviderPrivateState,
        includePrivateDetails: Boolean,
    ): JSONObject = JSONObject()
        .put("version", VERSION)
        .put(
            "providers",
            JSONArray(configuration.providers.map { provider ->
                provider.toJson()
                    .put("privacyClass", provider.kind.privacyClass)
                    .put("dataLeavesDevice", provider.kind.dataLeavesDevice)
                    .put(
                        "state",
                        when {
                            !provider.enabled -> "disabled"
                            provider.kind ==
                                DikcizSearchProviderKind.Contacts &&
                                !DikcizSearchProviders
                                    .contactsPermissionGranted(context) ->
                                "unavailable"
                            provider.kind == DikcizSearchProviderKind.Files &&
                                privateState.fileRoots.isEmpty() ->
                                "unavailable"
                            provider.kind ==
                                DikcizSearchProviderKind.Calendar &&
                                !DikcizSearchProviders
                                    .calendarPermissionGranted(context) ->
                                "unavailable"
                            else -> "available"
                        },
                    )
            }),
        )
        .put(
            "customActions",
            JSONArray(
                privateState.customActions.map(
                    DikcizCustomSearchAction::toPublicJson,
                ),
            ),
        )
        .apply {
            if (includePrivateDetails) {
                put("fileRoots", JSONArray(privateState.fileRoots))
                put("webSearchUrlTemplate", privateState.webSearchUrlTemplate)
            } else {
                put("fileRootCount", privateState.fileRoots.size)
            }
        }
        .put(
            "ranking",
            "tier exact>prefix>alias>substring>subtitle, then frecency " +
                "score, then provider order, then title",
        )
}
