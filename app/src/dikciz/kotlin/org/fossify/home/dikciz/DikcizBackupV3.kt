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
        "negativeSignals", "freezeStartedAtEpochMilliseconds",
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
     * are excluded by the caller.
     */
    fun sanitizeDocuments(
        documents: List<SearchDocument>,
    ): Pair<List<SearchDocument>, Omitted> {
        var uris = 0
        var payloads = 0
        val kept = documents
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
            if (document.collection.isEmpty() ||
                document.id.isEmpty() ||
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

    /**
     * Share-preset configuration: learning section and HTML
     * widget state removed; layout, grid, dock, style,
     * themes and gesture mappings stay (F2: a gesture grants
     * nothing by itself).
     */
    fun shareConfiguration(configuration: JSONObject): JSONObject {
        val copy = fullConfiguration(configuration)
        val launcher = copy.optJSONObject("launcher") ?: return copy
        launcher.optJSONObject("frecency")?.let { frecency ->
            LEARNING_KEYS.forEach(frecency::remove)
        }
        stripWidgetState(copy)
        return copy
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

    private fun sharePathAllowed(
        path: String,
        usedPackages: Set<String>,
        includeWallpaper: Boolean,
    ): Boolean {
        val parts = path.split('/')
        val name = parts.last()
        return when (parts.first()) {
            "config.json" -> true
            ".bundled-starter" -> false
            "pages" -> name != "state.json" &&
                name != ".dikciz-widget" &&
                "items" !in parts
            "widget-library" ->
                parts.getOrNull(1) in usedPackages
            "themes", "fonts" -> true
            "wallpapers" -> includeWallpaper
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
