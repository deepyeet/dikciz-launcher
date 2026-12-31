package org.fossify.home.dikciz

import java.io.File
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/**
 * P3b-T2: backup payload v3 (WINDOW §2.7), pure over JSON
 * and file rows. The envelope is [DikcizBackupCodec]; this
 * object owns what may enter a payload:
 *
 * - `full`: config tree + search documents, optionally the
 *   HISTORY stores, plus the NAME-only re-enrolment manifest.
 * - `share`: an allowlist (WINDOW §2.3). No history, no
 *   documents, no manifest, no learning section, no HTML
 *   widget state, wallpaper only when ticked.
 * - OUT stores (tokens, keys, tsnet identity, query memory,
 *   surface state, first-run time, …) have no representation
 *   here at all, so they cannot leak by construction; the
 *   marker test proves it against a fixture tree.
 *
 * v1/v2 payloads keep reading forever; a higher version is
 * refused with an update message, never half-applied.
 */
internal object DikcizBackupV3 {
    enum class Preset(val wire: String) {
        FULL("full"),
        SHARE("share"),
    }

    data class SearchDocument(
        val collection: String,
        val id: String,
        val title: String,
        val text: String,
        val aliases: String = "",
        val uri: String = "",
        val payload: String = "{}",
        val readOnly: Boolean = true,
    )

    data class Omitted(val documentUris: Int, val documentPayloads: Int)

    data class Parsed(
        val version: Int,
        val preset: Preset,
        val includesHistory: Boolean,
        val configuration: JSONObject,
        val files: JSONArray,
        val history: JSONArray,
        val documents: List<SearchDocument>,
        val manifest: List<DikcizBackupManifest.Entry>,
        val omitted: Omitted,
        val sourcePackage: String,
        val legacySectionsIgnored: Boolean,
        val createdAt: Long,
        val sourceVersion: String,
    )

    /** HISTORY class stores (WINDOW §2.2B), relative to filesDir. */
    val HISTORY_FILES = listOf(
        "frecency-events.json",
        "frecency-signals.json",
        "frecency-seasonal.json",
        "frecency-dock-stability.json",
        "control/share-pair-ranking.json",
        "app-graph-v1.json",
    )

    val ROOTS = setOf(
        "pages", "widget-library", "themes", "fonts", "wallpapers",
    )
    val ROOT_FILES = setOf("config.json", ".bundled-starter")
    private val LEGACY_IGNORED_ROOTS =
        setOf("apps", "assistant", "scripts", "automation")

    /**
     * Learning keys inside `launcher.frecency` (step-0 list):
     * pins/demotions/tags/aliases/saved searches per WINDOW
     * §2.3, plus the sibling learned/personal keys in
     * DikcizFrecencyCodec. Structural preferences (weights,
     * preset, toggles) stay in a shared layout.
     */
    val LEARNING_KEYS = setOf(
        "pins", "boosts", "exclusions", "hidden", "archived",
        "tempPins", "demotions", "dontLearn", "aliases", "tags",
        "notes", "smartGroups", "savedSearches",
        "negativeSignals", "graphSearchEnabled",
        "queryPriorEnabled", "graphSurfacesEnabled",
        "freezeStartedAtEpochMilliseconds",
        "freezeUntilEpochMilliseconds", "freezeLabel",
        "unlockPageRules",
    )

    /**
     * First-run / install timestamps never travel: restored
     * on a new phone they would make every app there look
     * newly installed (§8.1). Stripped recursively from the
     * configuration copy in every preset.
     */
    private val FIRST_RUN_KEYS = setOf(
        "firstInstallTime", "firstRunAt", "firstRunTime",
        "launcherFirstRunAt", "installedAtEpochMilliseconds",
    )

    private val V3_KEYS = setOf(
        "version", "createdAt", "archiveUuid", "source", "preset",
        "includesHistory", "configuration", "files", "history",
        "searchDocuments", "reEnrolmentManifest", "omitted",
    )
    private val ALLOWED_URI_SCHEMES =
        setOf("https", "http", "mailto", "tel", "geo")

    /**
     * Built-in derived search collections (DikcizSearch
     * docs/tools/files plus the scoped tool catalogue
     * tools@scoped): never exported, never restorable.
     * Exporting tools@scoped would carry which tools a
     * scoped client's grant could see; restoring into any
     * of them would poison collections the normal index
     * command protects (review B2).
     */
    val BUILT_IN_COLLECTIONS =
        setOf("docs", "tools", "files", "tools@scoped")

    // Same shape rules the normal index command enforces
    // (DikcizSearch COLLECTION_ID / ID).
    private val COLLECTION_ID = Regex("[a-z][a-z0-9_.-]{0,63}")
    private val DOCUMENT_ID =
        Regex("[A-Za-z0-9][A-Za-z0-9_.:/#-]{0,255}")
    private const val MAXIMUM_DOCUMENTS = 10000
    private const val MAXIMUM_HISTORY_FILES = 16

    data class PayloadInput(
        val preset: Preset,
        val includesHistory: Boolean,
        val createdAt: Long,
        val archiveUuid: String,
        val sourcePackage: String,
        val sourceVersion: String,
        val configuration: JSONObject,
        val files: JSONArray,
        val history: JSONArray,
        val documents: List<SearchDocument>,
        val manifest: List<DikcizBackupManifest.Entry>,
        val omitted: Omitted,
    )

    fun buildPayload(input: PayloadInput): JSONObject {
        val preset = input.preset
        val includesHistory = input.includesHistory
        val createdAt = input.createdAt
        val archiveUuid = input.archiveUuid
        val sourcePackage = input.sourcePackage
        val sourceVersion = input.sourceVersion
        val configuration = input.configuration
        val files = input.files
        val history = input.history
        val documents = input.documents
        val manifest = input.manifest
        val omitted = input.omitted
        val share = preset == Preset.SHARE
        return JSONObject()
            .put("version", 3)
            .put("createdAt", createdAt)
            .put("archiveUuid", archiveUuid)
            .put(
                "source",
                JSONObject()
                    .put("packageName", sourcePackage)
                    .put("versionName", sourceVersion),
            )
            .put("preset", preset.wire)
            // Effective only with rows: an archive carrying no
            // history must never read as "replace history"
            // (review A4).
            .put(
                "includesHistory",
                !share && includesHistory && history.length() > 0,
            )
            .put("configuration", configuration)
            .put("files", files)
            .put("history", if (share) JSONArray() else history)
            .put(
                "searchDocuments",
                if (share) JSONArray() else documentsJson(documents),
            )
            .put(
                "reEnrolmentManifest",
                if (share) {
                    JSONArray()
                } else {
                    DikcizBackupManifest.toJson(manifest)
                },
            )
            .put(
                "omitted",
                JSONObject()
                    .put(
                        "documentUris",
                        if (share) 0 else omitted.documentUris,
                    )
                    .put(
                        "documentPayloads",
                        if (share) 0 else omitted.documentPayloads,
                    ),
            )
    }

    /**
     * Strict payload reader for v1, v2 and v3. Unknown v3
     * fields refuse the archive; legacy chat/appRuntime
     * sections are shape-checked and ignored as before.
     */
    fun parsePayload(snapshot: JSONObject): Parsed {
        val version = snapshot.opt("version")
        if (version is Int && version > 3) {
            DikcizNativeCommands.failure(
                "backup_newer_version",
                "Created by a newer Frecency Launcher. " +
                    "Update the app to restore it.",
            )
        }
        if (version !in setOf(1, 2, 3)) {
            DikcizNativeCommands.invalid("Unsupported backup format")
        }
        val keys = snapshot.keys().asSequence().toSet()
        return if (version == 3) {
            parseV3(snapshot, keys)
        } else {
            parseLegacy(snapshot, keys, version as Int)
        }
    }

    private fun parseLegacy(
        snapshot: JSONObject,
        keys: Set<String>,
        version: Int,
    ): Parsed {
        val base = setOf("version", "createdAt", "configuration", "files")
        if (!keys.containsAll(base) ||
            !(keys - base).all {
                it in setOf("chat", "includesApiKeys", "appRuntime")
            } ||
            snapshot.has("includesApiKeys") &&
            snapshot.opt("includesApiKeys") !is Boolean ||
            snapshot.has("chat") && snapshot.opt("chat") !is JSONObject ||
            snapshot.has("appRuntime") &&
            snapshot.opt("appRuntime") !is JSONArray
        ) {
            DikcizNativeCommands.invalid("Unsupported backup format")
        }
        return Parsed(
            version = version,
            preset = Preset.FULL,
            includesHistory = false,
            configuration = snapshot.getJSONObject("configuration"),
            files = snapshot.getJSONArray("files"),
            history = JSONArray(),
            documents = emptyList(),
            manifest = emptyList(),
            omitted = Omitted(0, 0),
            sourcePackage = "",
            legacySectionsIgnored = "chat" in keys ||
                "appRuntime" in keys,
            createdAt = snapshot.optLong("createdAt"),
            sourceVersion = "",
        )
    }

    private fun parseV3(snapshot: JSONObject, keys: Set<String>): Parsed {
        if (keys != V3_KEYS) {
            DikcizNativeCommands.invalid("Unsupported backup format")
        }
        val preset = Preset.entries.firstOrNull {
            it.wire == snapshot.optString("preset")
        } ?: DikcizNativeCommands.invalid("Unsupported backup format")
        val includesHistory = snapshot.opt("includesHistory") as? Boolean
            ?: DikcizNativeCommands.invalid("Unsupported backup format")
        val history = snapshot.getJSONArray("history")
        val documents = parseDocuments(
            snapshot.getJSONArray("searchDocuments"),
        )
        val manifest = DikcizBackupManifest.parse(
            snapshot.getJSONArray("reEnrolmentManifest"),
        )
        val omittedJson = snapshot.getJSONObject("omitted")
        if (omittedJson.keys().asSequence().toSet() !=
            setOf("documentUris", "documentPayloads")
        ) {
            DikcizNativeCommands.invalid("Unsupported backup format")
        }
        val omitted = Omitted(
            omittedJson.getInt("documentUris"),
            omittedJson.getInt("documentPayloads"),
        )
        if (omitted.documentUris < 0 || omitted.documentPayloads < 0) {
            DikcizNativeCommands.invalid("Unsupported backup format")
        }
        if (preset == Preset.SHARE &&
            (includesHistory || history.length() > 0 ||
                documents.isNotEmpty() || manifest.isNotEmpty())
        ) {
            // A share archive carrying full-only sections is
            // malformed or hostile; refuse rather than guess.
            DikcizNativeCommands.invalid("Unsupported backup format")
        }
        validateHistory(history)
        val source = snapshot.getJSONObject("source")
        return Parsed(
            version = 3,
            preset = preset,
            // Same effective rule as buildPayload, applied to
            // archives written before it: flag set but zero
            // rows means no history travels and none is
            // replaced (review A4).
            includesHistory = includesHistory &&
                history.length() > 0,
            configuration = snapshot.getJSONObject("configuration"),
            files = snapshot.getJSONArray("files"),
            history = history,
            documents = documents,
            manifest = manifest,
            omitted = omitted,
            sourcePackage = source.optString("packageName"),
            legacySectionsIgnored = false,
            createdAt = snapshot.optLong("createdAt"),
            sourceVersion = source.optString("versionName"),
        )
    }

    private fun validateHistory(history: JSONArray) {
        if (history.length() > MAXIMUM_HISTORY_FILES) {
            DikcizNativeCommands.invalid("Invalid backup history")
        }
        val seen = mutableSetOf<String>()
        for (index in 0 until history.length()) {
            val row = history.getJSONObject(index)
            val name = row.optString("name")
            if (row.keys().asSequence().toSet() !=
                setOf("name", "sha256", "data") ||
                name !in HISTORY_FILES || !seen.add(name)
            ) {
                DikcizNativeCommands.invalid("Invalid backup history")
            }
            val data = decodeBase64(row.getString("data"))
            if (DikcizBackupCodec.digest(data) != row.getString("sha256")) {
                DikcizNativeCommands.invalid("Invalid backup history")
            }
            // History stores are JSON objects; export omits a
            // corrupt one rather than archiving poison, so a
            // row that is empty or unparseable refuses the
            // archive instead of wiping the target store
            // byte-for-byte at apply time (review A4).
            val parseable = data.isNotEmpty() && runCatching {
                JSONObject(data.toString(Charsets.UTF_8))
            }.isSuccess
            if (!parseable) {
                DikcizNativeCommands.invalid("Invalid backup history")
            }
        }
    }

    fun decodeBase64(value: String): ByteArray = try {
        Base64.getMimeDecoder().decode(value)
        // detekt: malformed base64 refuses the archive
    } catch (ignored: IllegalArgumentException) {
        DikcizNativeCommands.invalid("Invalid backup file bytes")
    }

    // --- search documents (FULL class, WINDOW §2.3) ---

    /**
     * Keeps owner documents, drops executable-adjacent parts.
     * `uri` survives only with a visible-action scheme
     * (case/whitespace-insensitive check); `payload` is
     * omitted for every document because the search reader
     * returns it as a tool definition to callers
     * (DikcizSearch.documentJson), so it is tool-call
     * adjacent. Omissions are counted, never silent.
     * Built-in derived collections are not owner data and
     * are excluded here (and refused on parse).
     */
    fun sanitizeDocuments(
        documents: List<SearchDocument>,
    ): Pair<List<SearchDocument>, Omitted> {
        var uris = 0
        var payloads = 0
        val kept = documents
            // Built-in derived collections are not owner
            // data, whatever the caller handed us (B2).
            .filter { it.collection !in BUILT_IN_COLLECTIONS }
            .sortedWith(compareBy({ it.collection }, { it.id }))
            .map { document ->
                val uri = document.uri.trim()
                val keptUri = when {
                    uri.isEmpty() -> ""
                    uriAllowed(uri) -> uri
                    else -> {
                        uris++
                        ""
                    }
                }
                if (document.payload.isNotEmpty() &&
                    document.payload != "{}"
                ) {
                    payloads++
                }
                document.copy(uri = keptUri, payload = "{}")
            }
        return kept to Omitted(uris, payloads)
    }

    fun uriAllowed(uri: String): Boolean {
        val trimmed = uri.trim()
        if (trimmed.any { it.isISOControl() || it == ' ' }) return false
        val scheme = trimmed.substringBefore(':', "")
            .lowercase()
        return scheme in ALLOWED_URI_SCHEMES &&
            trimmed.length > scheme.length + 1
    }

    private fun documentsJson(
        documents: List<SearchDocument>,
    ): JSONArray = JSONArray().apply {
        documents.forEach { document ->
            put(
                JSONObject()
                    .put("collection", document.collection)
                    .put("id", document.id)
                    .put("title", document.title)
                    .put("text", document.text)
                    .put("aliases", document.aliases)
                    .put("uri", document.uri)
                    .put("readOnly", document.readOnly),
            )
        }
    }

    private fun parseDocuments(array: JSONArray): List<SearchDocument> {
        if (array.length() > MAXIMUM_DOCUMENTS) {
            DikcizNativeCommands.invalid("Too many search documents")
        }
        val seen = mutableSetOf<Pair<String, String>>()
        return (0 until array.length()).map { index ->
            val row = array.getJSONObject(index)
            if (row.keys().asSequence().toSet() != setOf(
                    "collection", "id", "title", "text",
                    "aliases", "uri", "readOnly",
                )
            ) {
                DikcizNativeCommands.invalid("Invalid search document")
            }
            val document = SearchDocument(
                collection = row.getString("collection"),
                id = row.getString("id"),
                title = row.getString("title"),
                text = row.getString("text"),
                aliases = row.getString("aliases"),
                uri = row.getString("uri"),
                payload = "{}",
                readOnly = row.getBoolean("readOnly"),
            )
            if (document.collection in BUILT_IN_COLLECTIONS ||
                !COLLECTION_ID.matches(document.collection) ||
                !DOCUMENT_ID.matches(document.id) ||
                !seen.add(document.collection to document.id) ||
                document.uri.isNotEmpty() &&
                !uriAllowed(document.uri)
            ) {
                // A restored document must never regain a link
                // export would have stripped.
                DikcizNativeCommands.invalid("Invalid search document")
            }
            document
        }
    }

    // --- configuration filtering ---

    fun copyJson(document: JSONObject): JSONObject =
        JSONObject(document.toString())

    /** Full-preset configuration: only first-run keys go. */
    fun fullConfiguration(configuration: JSONObject): JSONObject =
        copyJson(configuration).also { stripFirstRunKeys(it) }

    // Share allowlist (WINDOW §2.3, review B1): select,
    // don't subtract. Only these root/launcher/home/frecency
    // keys may travel; unknown namespaces (preserved verbatim
    // by HomeConfigStore), searchProviders enablement,
    // profiles, categories and logging are dropped, so the
    // recipient gets defaults for them and nothing unaudited
    // reaches a stranger.
    private val SHARE_ROOT_KEYS = listOf("version", "limits")
    private val SHARE_HOME_KEYS = setOf(
        "background", "homePageId", "selectedPageId",
        "selectedThemeId", "styleDefaults", "nativeGrid",
        "pages",
    )

    // Structural frecency preferences only; every learning
    // key (LEARNING_KEYS) and any future personal key stays
    // out until explicitly added here.
    private val SHARE_FRECENCY_KEYS = setOf(
        "version", "weights", "halfLifeDays", "windowDays",
        "preset", "hysteresisMargin", "churnBudgetPerDay",
        "suggestionsEnabled", "dockVariableSlotEnabled",
        "chargingContext", "bluetoothContext", "calendarChip",
        "unlockPageAutoSelect", "coldStartGrace",
        "seasonalReactivation", "providerConditionalRanking",
        "catalogAliasesEnabled",
    )

    private val SHARE_ORGANIZATION_KEYS = setOf(
        DikcizCategoryOrganizationCodec.VERSION_KEY,
        DikcizCategoryOrganizationCodec.DRAWER_BROWSE_MODE_KEY,
    )

    private fun selectKeys(
        source: JSONObject,
        keys: Set<String>,
    ): JSONObject = JSONObject().apply {
        keys.forEach { key ->
            if (source.has(key)) put(key, source.opt(key))
        }
    }

    /**
     * Share-preset configuration: an allowlist selection
     * (home/chrome/frecency-structural/gestures), HTML
     * widget state removed; layout, grid, dock, style,
     * themes and gesture mappings stay (F2: a gesture grants
     * nothing by itself). Page/widget definition files have
     * no launcher namespace; for them only first-run keys
     * and widget state are stripped, as before.
     */
    fun shareConfiguration(configuration: JSONObject): JSONObject {
        val copy = fullConfiguration(configuration)
        val launcher = copy.optJSONObject("launcher")
            ?: return copy.also { stripWidgetState(it) }
        val selectedLauncher = JSONObject()
        launcher.optJSONObject("home")?.let { home ->
            selectedLauncher.put(
                "home", selectKeys(home, SHARE_HOME_KEYS),
            )
        }
        // drawerNavigation is an enum preference only (D30-1).
        for (key in listOf(
            "chrome", "gestures", "appearance", "drawer",
            "drawerNavigation",
        )) {
            if (launcher.has(key)) {
                selectedLauncher.put(key, launcher.opt(key))
            }
        }
        launcher.optJSONObject("frecency")?.let { frecency ->
            selectedLauncher.put(
                "frecency",
                selectKeys(frecency, SHARE_FRECENCY_KEYS),
            )
        }
        // Only the A–Z or grouped choice travels. Pins and dismissed
        // suggestions name the owner's apps and habits: never shared.
        launcher.optJSONObject(DikcizCategoryOrganizationCodec.CATEGORY_ORGANIZATION_KEY)
            ?.takeIf { it.has(DikcizCategoryOrganizationCodec.DRAWER_BROWSE_MODE_KEY) }
            ?.let { organization ->
                selectedLauncher.put(
                    DikcizCategoryOrganizationCodec.CATEGORY_ORGANIZATION_KEY,
                    selectKeys(organization, SHARE_ORGANIZATION_KEYS),
                )
            }
        // Drawer organisation (DW-5): structural preferences
        // travel; excludedMemberships name the owner's apps
        // and autoCategorizeNewApps would act on the
        // recipient's installs, so neither is shared. A
        // namespace holding only those two is omitted.
        launcher.optJSONObject(
            DikcizDrawerOrganizationCodec.DRAWER_ORGANIZATION_KEY,
        )?.let { organization ->
            val selected = selectKeys(
                organization,
                DikcizDrawerOrganizationCodec.SHARE_KEYS,
            )
            if (selected.length() > 1 ||
                (selected.length() == 1 &&
                    !selected.has(
                        DikcizDrawerOrganizationCodec.VERSION_KEY,
                    ))
            ) {
                selectedLauncher.put(
                    DikcizDrawerOrganizationCodec
                        .DRAWER_ORGANIZATION_KEY,
                    selected,
                )
            }
        }
        val selected = JSONObject()
        SHARE_ROOT_KEYS.forEach { key ->
            if (copy.has(key)) selected.put(key, copy.opt(key))
        }
        selected.put("launcher", selectedLauncher)
        stripWidgetState(selected)
        return selected
    }

    private fun stripFirstRunKeys(value: Any?) {
        when (value) {
            is JSONObject -> {
                FIRST_RUN_KEYS.forEach(value::remove)
                value.keys().asSequence().toList().forEach { key ->
                    stripFirstRunKeys(value.opt(key))
                }
            }
            is JSONArray -> for (index in 0 until value.length()) {
                stripFirstRunKeys(value.opt(index))
            }
        }
    }

    private fun stripWidgetState(value: Any?) {
        when (value) {
            is JSONObject -> {
                if (value.optString("type") == "html") {
                    value.remove("state")
                    value.remove("itemStates")
                }
                value.keys().asSequence().toList().forEach { key ->
                    stripWidgetState(value.opt(key))
                }
            }
            is JSONArray -> for (index in 0 until value.length()) {
                stripWidgetState(value.opt(index))
            }
        }
    }

    /**
     * Share restore leaves the phone's own learning and
     * widget state alone (WINDOW §2.3): live values are
     * merged back into the staged configuration before it
     * is applied.
     */
    fun mergeLiveLearning(
        live: JSONObject,
        staged: JSONObject,
    ): JSONObject {
        val result = copyJson(staged)
        val liveFrecency = live.optJSONObject("launcher")
            ?.optJSONObject("frecency")
        val resultLauncher = result.optJSONObject("launcher")
            ?: return result
        if (liveFrecency != null) {
            val target = resultLauncher.optJSONObject("frecency")
                ?: JSONObject().also {
                    resultLauncher.put("frecency", it)
                }
            LEARNING_KEYS.forEach { key ->
                if (liveFrecency.has(key)) {
                    target.put(key, liveFrecency.opt(key))
                }
            }
        }
        // D29-8: a share preset carries no stamp; the
        // phone's own stamp (or its absence) survives a
        // share restore, exactly like its learning.
        val liveStamp = live.optJSONObject("launcher")
            ?.opt("smartDefaults")
        if (liveStamp != null) {
            resultLauncher.put("smartDefaults", liveStamp)
        } else {
            resultLauncher.remove("smartDefaults")
        }
        // The known-apps filing switch is the phone's own
        // choice, never shared: a share restore keeps the
        // live value (or its absence, which means on)
        // instead of silently turning filing back on.
        val liveKnownApps = live.optJSONObject("launcher")
            ?.opt(DikcizKnownAppsCodec.NAMESPACE_KEY)
        if (liveKnownApps != null) {
            resultLauncher.put(
                DikcizKnownAppsCodec.NAMESPACE_KEY,
                liveKnownApps,
            )
        } else {
            resultLauncher.remove(
                DikcizKnownAppsCodec.NAMESPACE_KEY,
            )
        }
        // Same for the student suggestion switch.
        val liveStudent = live.optJSONObject("launcher")
            ?.opt(DikcizEmbeddingStudentCodec.NAMESPACE_KEY)
        if (liveStudent != null) {
            resultLauncher.put(
                DikcizEmbeddingStudentCodec.NAMESPACE_KEY,
                liveStudent,
            )
        } else {
            resultLauncher.remove(
                DikcizEmbeddingStudentCodec.NAMESPACE_KEY,
            )
        }
        val liveStates = mutableMapOf<String, JSONObject>()
        collectWidgetState(live, liveStates)
        applyWidgetState(result, liveStates)
        return result
    }

    private fun collectWidgetState(
        value: Any?,
        into: MutableMap<String, JSONObject>,
    ) {
        when (value) {
            is JSONObject -> {
                if (value.optString("type") == "html") {
                    val id = value.optString("id")
                    if (id.isNotEmpty()) into[id] = value
                }
                value.keys().asSequence().toList().forEach { key ->
                    collectWidgetState(value.opt(key), into)
                }
            }
            is JSONArray -> for (index in 0 until value.length()) {
                collectWidgetState(value.opt(index), into)
            }
        }
    }

    private fun applyWidgetState(
        value: Any?,
        states: Map<String, JSONObject>,
    ) {
        when (value) {
            is JSONObject -> {
                if (value.optString("type") == "html") {
                    val live = states[value.optString("id")]
                    if (live != null) {
                        if (live.has("state")) {
                            value.put("state", live.opt("state"))
                        }
                        if (live.has("itemStates")) {
                            value.put(
                                "itemStates",
                                live.opt("itemStates"),
                            )
                        }
                    }
                }
                value.keys().asSequence().toList().forEach { key ->
                    applyWidgetState(value.opt(key), states)
                }
            }
            is JSONArray -> for (index in 0 until value.length()) {
                applyWidgetState(value.opt(index), states)
            }
        }
    }

    // --- file-row filtering (share allowlist) ---

    /**
     * Share file rows: pages/widget definitions, themes,
     * fonts, used widget packages; no widget state/items,
     * no wallpaper unless ticked, no starter hint.
     * [configuration] is the already-filtered document; its
     * bytes replace the config.json row so the archive is
     * self-consistent.
     */
    fun shareFiles(
        files: JSONArray,
        configuration: JSONObject,
        includeWallpaper: Boolean,
    ): JSONArray {
        val usedPackages = usedWidgetPackages(files, configuration)
        val rows = JSONArray()
        for (index in 0 until files.length()) {
            val row = files.getJSONObject(index)
            val path = row.getString("path")
            if (!sharePathAllowed(path, usedPackages, includeWallpaper)) {
                continue
            }
            rows.put(
                JSONObject(row.toString()).also { copy ->
                    val transformed = transformShareFileData(
                        path,
                        decodeBase64(row.getString("data")),
                    )
                    if (transformed != null) {
                        copy.put(
                            "sha256",
                            DikcizBackupCodec.digest(transformed),
                        ).put(
                            "data",
                            Base64.getEncoder()
                                .encodeToString(transformed),
                        )
                    }
                },
            )
        }
        return rows
    }

    /**
     * On-disk config.json is not the expanded configuration
     * document (pages are identifier strings there), so file
     * rows are filtered in their own shape: learning keys
     * and widget state stripped wherever they appear.
     */
    fun transformShareFileData(
        path: String,
        data: ByteArray,
    ): ByteArray? {
        if (path != "config.json" &&
            !(path.startsWith("pages/") && path.endsWith(".json"))
        ) {
            return null
        }
        val json = runCatching {
            JSONObject(data.toString(Charsets.UTF_8))
        }.getOrNull() ?: return null
        val filtered = shareConfiguration(json)
        return filtered.toString().toByteArray(Charsets.UTF_8)
    }

    fun transformFullFileData(
        path: String,
        data: ByteArray,
    ): ByteArray? {
        if (path != "config.json") return null
        val json = runCatching {
            JSONObject(data.toString(Charsets.UTF_8))
        }.getOrNull() ?: return null
        return fullConfiguration(json).toString()
            .toByteArray(Charsets.UTF_8)
    }

    fun fullFiles(files: JSONArray): JSONArray {
        val rows = JSONArray()
        for (index in 0 until files.length()) {
            val row = files.getJSONObject(index)
            val path = row.getString("path")
            rows.put(
                JSONObject(row.toString()).also { copy ->
                    val transformed = transformFullFileData(
                        path,
                        decodeBase64(row.getString("data")),
                    )
                    if (transformed != null) {
                        copy.put(
                            "sha256",
                            DikcizBackupCodec.digest(transformed),
                        ).put(
                            "data",
                            Base64.getEncoder()
                                .encodeToString(transformed),
                        )
                    }
                },
            )
        }
        return rows
    }

    fun fileRow(path: String, data: ByteArray): JSONObject = JSONObject()
        .put("path", path)
        .put("sha256", DikcizBackupCodec.digest(data))
        .put("data", Base64.getEncoder().encodeToString(data))

    // Known widget-library package files
    // (DikcizHtmlWidgetLibrary PACKAGE_FILE_NAMES).
    private val SHARE_PACKAGE_FILES = setOf(
        "index.html", "style.css", "script.js", "widget.json",
    )
    private val SHARE_FONT_EXTENSIONS = setOf("otf", "ttc", "ttf")
    private val SHARE_WALLPAPER_EXTENSIONS =
        setOf("jpg", "jpeg", "png", "webp")

    /**
     * Definition shapes only (review B1): a stray file
     * inside a shared root (pages/<id>/notes.txt,
     * themes/x/extra, an extra file in a used package)
     * never travels to a stranger.
     */
    private fun sharePathAllowed(
        path: String,
        usedPackages: Set<String>,
        includeWallpaper: Boolean,
    ): Boolean {
        val parts = path.split('/')
        val name = parts.last()
        val extension = name.substringAfterLast('.', "")
            .lowercase()
        return when {
            path == "config.json" -> true
            parts.size == 3 && parts[0] == "pages" &&
                name == "page.json" -> true
            parts.size == 4 && parts[0] == "pages" &&
                parts[2] == "widgets" &&
                extension == "json" -> true
            parts.size == 2 && parts[0] == "themes" &&
                extension == "json" -> true
            parts.size == 2 && parts[0] == "fonts" &&
                extension in SHARE_FONT_EXTENSIONS -> true
            parts.size == 3 && parts[0] == "widget-library" &&
                parts[1] in usedPackages &&
                name in SHARE_PACKAGE_FILES -> true
            includeWallpaper && parts.size == 2 &&
                parts[0] == "wallpapers" &&
                extension in SHARE_WALLPAPER_EXTENSIONS -> true
            else -> false
        }
    }

    /**
     * A widget-library package is "used" when a page widget's
     * inline HTML matches the package source or names the
     * package. Unused packages stay out of a shared layout.
     */
    private fun usedWidgetPackages(
        files: JSONArray,
        configuration: JSONObject,
    ): Set<String> {
        val html = StringBuilder()
        collectHtml(configuration, html)
        val used = mutableSetOf<String>()
        for (index in 0 until files.length()) {
            val row = files.getJSONObject(index)
            val path = row.getString("path")
            val parts = path.split('/')
            if (parts.first() != "widget-library" || parts.size < 3) {
                continue
            }
            val packageId = parts[1]
            if (packageId in used) continue
            val named = html.contains(packageId)
            val sourceMatches = parts.last() == "index.html" &&
                runCatching {
                    val source = decodeBase64(row.getString("data"))
                        .toString(Charsets.UTF_8).trim()
                    source.isNotEmpty() && html.contains(source)
                }.getOrDefault(false)
            if (named || sourceMatches) used += packageId
        }
        return used
    }

    private fun collectHtml(value: Any?, into: StringBuilder) {
        when (value) {
            is JSONObject -> value.keys().asSequence().toList()
                .forEach { key ->
                    val child = value.opt(key)
                    if (key == "html" && child is String) {
                        into.append(child).append('\n')
                    } else {
                        collectHtml(child, into)
                    }
                }
            is JSONArray -> for (index in 0 until value.length()) {
                collectHtml(value.opt(index), into)
            }
        }
    }

    // --- provider widgets (WINDOW §2.5) ---

    /**
     * Pure keep/invalidate decision: a restored provider
     * widget keeps its system ID only when the pre-restore
     * layout had the same widget (ID + provider + system ID)
     * and the host confirms it still owns that ID for that
     * provider. Otherwise the ID becomes 0 (disconnected,
     * "Tap to reconnect").
     */
    fun providerWidgetKeepsId(
        widgetId: String,
        provider: String,
        appWidgetID: Int,
        preRestore: List<Triple<String, String, Int>>,
        hostOwns: (Int, String) -> Boolean,
    ): Boolean = appWidgetID > 0 &&
        preRestore.any {
            it.first == widgetId && it.second == provider &&
                it.third == appWidgetID
        } && hostOwns(appWidgetID, provider)

    fun providerWidgetsIn(
        configuration: JSONObject,
    ): List<Triple<String, String, Int>> {
        val found = mutableListOf<Triple<String, String, Int>>()
        collectProviderWidgets(configuration, found)
        return found
    }

    private fun collectProviderWidgets(
        value: Any?,
        into: MutableList<Triple<String, String, Int>>,
    ) {
        when (value) {
            is JSONObject -> {
                if (value.optString("type") == "provider") {
                    into += Triple(
                        value.optString("id"),
                        value.optString("provider"),
                        value.optInt("appWidgetId", 0),
                    )
                }
                value.keys().asSequence().toList().forEach { key ->
                    collectProviderWidgets(value.opt(key), into)
                }
            }
            is JSONArray -> for (index in 0 until value.length()) {
                collectProviderWidgets(value.opt(index), into)
            }
        }
    }

    /** Invalidates non-kept provider IDs in place; returns count. */
    fun invalidateProviderWidgets(
        configuration: JSONObject,
        preRestore: List<Triple<String, String, Int>>,
        hostOwns: (Int, String) -> Boolean,
    ): Int {
        var invalidated = 0
        fun walk(value: Any?) {
            when (value) {
                is JSONObject -> {
                    if (value.optString("type") == "provider" &&
                        value.optInt("appWidgetId", 0) != 0 &&
                        !providerWidgetKeepsId(
                            value.optString("id"),
                            value.optString("provider"),
                            value.optInt("appWidgetId", 0),
                            preRestore,
                            hostOwns,
                        )
                    ) {
                        value.put("appWidgetId", 0)
                        invalidated++
                    }
                    value.keys().asSequence().toList().forEach { key ->
                        walk(value.opt(key))
                    }
                }
                is JSONArray -> for (index in 0 until value.length()) {
                    walk(value.opt(index))
                }
            }
        }
        walk(configuration)
        return invalidated
    }

    // --- unknown tree items (F1) ---

    data class UnknownItem(val name: String, val bytes: Long)

    /**
     * Top-level config-tree entries that are not part of a
     * backup. Names/bytes are for the export screen only;
     * they never enter the archive.
     */
    fun unknownItems(root: File): List<UnknownItem> {
        val known = ROOTS + ROOT_FILES + setOf(
            "backups", "logs", "control",
        ) + LEGACY_IGNORED_ROOTS
        return root.listFiles().orEmpty()
            .filter { it.name !in known }
            .map { entry ->
                val bytes = if (entry.isDirectory) {
                    entry.walkTopDown()
                        .filter { it.isFile }
                        .sumOf { it.length() }
                } else {
                    entry.length()
                }
                UnknownItem(entry.name, bytes)
            }
            .sortedBy { it.name }
    }

    fun isLegacyIgnoredPath(path: String): Boolean =
        path.substringBefore('/') in LEGACY_IGNORED_ROOTS
}
