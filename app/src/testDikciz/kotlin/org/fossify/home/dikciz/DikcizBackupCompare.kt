package org.fossify.home.dikciz

import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/**
 * R1 (move set): compare two decrypted backup payloads and
 * report the NAMES of differing keys, never values. Runs only
 * in unit tests on a development machine; nothing here ships
 * in the APK. The output names configuration keys and file
 * paths from the owner's own backup, so treat it as private
 * and do not paste it into public places.
 *
 * Move mode is the strict definition: a backup made in the
 * new app after restoring the old app's backup must equal the
 * first except creation time, archive id, source app, the
 * re-enrolment (re-enable) list, the omitted list and Android
 * widget ids.
 *
 * Week mode additionally allows, without comment, only:
 * launch-history files that still load through their real
 * schema and do not shrink by entry count (the launch-event
 * log may shrink only as cap rollover, with both counts near
 * its cap), and saved widget state. History that appears
 * from nowhere, an includesHistory flip, and category
 * additions are never silent: additions are listed by
 * component name for the owner to confirm, and every other
 * difference is listed by name the same way.
 */
internal object DikcizBackupCompare {
    enum class Mode { MOVE, WEEK }

    data class Result(
        val unexpected: List<String>,
        val allowed: List<String>,
    )

    private val VOLATILE_TOP_KEYS = listOf(
        "createdAt", "archiveUuid", "source",
        "reEnrolmentManifest", "omitted",
    )

    private const val LAUNCH_EVENTS_FILE = "frecency-events.json"

    /**
     * Cap rollover keeps the event log at its cap; a shrink
     * is rollover only while both counts stay within this
     * fraction of the cap. A drop below it is listed for
     * confirmation (retention pruning can do that, but it is
     * not silent).
     */
    private const val ROLLOVER_NEAR_CAP_FRACTION = 20

    fun parseMode(raw: String?): Mode =
        when (raw?.trim()?.lowercase()) {
            null, "", "move" -> Mode.MOVE
            "week" -> Mode.WEEK
            else -> throw IllegalArgumentException(
                "FRECENCY_BACKUP_COMPARE_MODE must be move or week",
            )
        }

    /**
     * Real archives only: the payload must pass the same
     * [DikcizBackupV3.parsePayload] validation restore uses
     * (top-level keys, documents, manifest, and history rows:
     * known names only, no duplicates, sha256 of the bytes),
     * plus the file-row checks restore preview applies
     * (exact row keys, no duplicate paths, safe known-root
     * paths, sha256 of the bytes) and a real schema load of
     * every history store. Anything else is refused, never
     * compared as if it were a backup.
     */
    fun validatePayload(payload: JSONObject) {
        val parsed = DikcizBackupV3.parsePayload(payload)
        validateFileRows(parsed)
        for (index in 0 until parsed.history.length()) {
            val row = parsed.history.getJSONObject(index)
            val name = row.getString("name")
            val data = DikcizBackupV3.decodeBase64(
                row.getString("data"),
            )
            if (historyMetric(name, data) == null) {
                DikcizNativeCommands.invalid(
                    "Invalid backup history schema: $name",
                )
            }
        }
    }

    private fun validateFileRows(parsed: DikcizBackupV3.Parsed) {
        val roots = if (parsed.version == 1) {
            setOf(
                "pages", "scripts", "widget-library", "themes",
                "fonts", "wallpapers", "automation",
            )
        } else {
            DikcizBackupV3.ROOTS
        }
        val seen = mutableSetOf<String>()
        for (index in 0 until parsed.files.length()) {
            val row = parsed.files.getJSONObject(index)
            if (row.keys().asSequence().toSet() !=
                setOf("path", "sha256", "data")
            ) {
                DikcizNativeCommands.invalid("Invalid file manifest")
            }
            val path = row.getString("path")
            val parts = path.split('/')
            val knownRoot = path in DikcizBackupV3.ROOT_FILES ||
                parts.first() in roots ||
                DikcizBackupV3.isLegacyIgnoredPath(path)
            if (!knownRoot || '\\' in path ||
                path.toByteArray(Charsets.UTF_8).size > 2048 ||
                parts.any {
                    it.isEmpty() || it == "." || it == ".." ||
                        it.any(Char::isISOControl)
                }
            ) {
                DikcizNativeCommands.invalid("Unsafe backup path")
            }
            if (!seen.add(path)) {
                DikcizNativeCommands.invalid("Duplicate backup path")
            }
            val data = DikcizBackupV3.decodeBase64(
                row.getString("data"),
            )
            if (DikcizBackupCodec.digest(data) !=
                row.getString("sha256")
            ) {
                DikcizNativeCommands.invalid(
                    "Invalid backup file bytes",
                )
            }
        }
    }

    fun compare(
        first: JSONObject,
        second: JSONObject,
        mode: Mode,
    ): Result {
        val a = JSONObject(first.toString())
        val b = JSONObject(second.toString())
        for (key in VOLATILE_TOP_KEYS) {
            a.remove(key)
            b.remove(key)
        }
        val unexpected = mutableListOf<String>()
        val allowed = mutableListOf<String>()

        compareFiles(
            a.optJSONArray("files"), b.optJSONArray("files"),
            mode, unexpected, allowed,
        )
        a.remove("files")
        b.remove("files")
        compareHistory(
            a.optJSONArray("history"), b.optJSONArray("history"),
            mode, unexpected, allowed,
        )
        a.remove("history")
        b.remove("history")
        if (a.opt("includesHistory") != b.opt("includesHistory")) {
            // Both modes: history appearing or vanishing as a
            // whole is a decision to confirm, never a silent
            // Week allowance.
            unexpected += "includesHistory"
        }
        a.remove("includesHistory")
        b.remove("includesHistory")
        compareDocuments(
            a.optJSONArray("searchDocuments"),
            b.optJSONArray("searchDocuments"),
            unexpected,
        )
        a.remove("searchDocuments")
        b.remove("searchDocuments")
        compareCategories(a, b, mode, unexpected, allowed)
        normalizeWidgetIds(a)
        normalizeWidgetIds(b)
        diff("", a, b, mode, unexpected, allowed)
        return Result(unexpected.sorted(), allowed.sorted())
    }

    /**
     * Rows keyed by [key]; duplicate keys and malformed rows
     * are flagged by name instead of silently keeping the
     * last row.
     */
    private fun rowsBy(
        rows: JSONArray?,
        key: String,
        prefix: String,
        unexpected: MutableList<String>,
    ): Map<String, JSONObject> {
        if (rows == null) return emptyMap()
        val result = mutableMapOf<String, JSONObject>()
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index)
            val name = row?.opt(key) as? String
            if (row == null || name.isNullOrEmpty()) {
                unexpected += "$prefix[$index]"
                continue
            }
            if (result.put(name, row) != null) {
                val label = "$prefix[$name] (duplicate)"
                if (label !in unexpected) unexpected += label
            }
        }
        return result
    }

    private fun decode(row: JSONObject): ByteArray? =
        try {
            Base64.getDecoder().decode(row.optString("data"))
            // detekt: undecodable row data is a difference to report, not a crash
        } catch (ignored: IllegalArgumentException) {
            null
        }

    /** A row whose sha256 does not match its own bytes. */
    private fun checkSha(
        label: String,
        row: JSONObject,
        data: ByteArray,
        unexpected: MutableList<String>,
    ) {
        if (row.optString("sha256") !=
            DikcizBackupCodec.digest(data)
        ) {
            val shaLabel = "$label.sha256"
            if (shaLabel !in unexpected) unexpected += shaLabel
        }
    }

    private fun isWidgetStatePath(path: String): Boolean {
        val parts = path.split('/')
        val name = parts.last()
        return parts.first() == "pages" &&
            (name == "state.json" || name == ".dikciz-widget")
    }

    private fun compareFiles(
        first: JSONArray?,
        second: JSONArray?,
        mode: Mode,
        unexpected: MutableList<String>,
        allowed: MutableList<String>,
    ) {
        val a = rowsBy(first, "path", "files", unexpected)
        val b = rowsBy(second, "path", "files", unexpected)
        for (path in (a.keys + b.keys).sorted()) {
            val label = "files[$path]"
            val rowA = a[path]
            val rowB = b[path]
            val dataA = rowA?.let { decode(it) }
            val dataB = rowB?.let { decode(it) }
            if (rowA != null && dataA != null) {
                checkSha(label, rowA, dataA, unexpected)
            }
            if (rowB != null && dataB != null) {
                checkSha(label, rowB, dataB, unexpected)
            }
            if (rowA == null || rowB == null) {
                if (mode == Mode.WEEK && isWidgetStatePath(path)) {
                    allowed += label
                } else {
                    unexpected += label
                }
                continue
            }
            if (dataA == null || dataB == null) {
                unexpected += "$label.data"
                continue
            }
            if (dataA.contentEquals(dataB)) continue
            if (mode == Mode.WEEK && isWidgetStatePath(path)) {
                allowed += label
                continue
            }
            val jsonA = parseJson(dataA)
            val jsonB = parseJson(dataB)
            if (jsonA == null || jsonB == null) {
                unexpected += "$label.data"
            } else {
                normalizeWidgetIds(jsonA)
                normalizeWidgetIds(jsonB)
                diff(label, jsonA, jsonB, mode, unexpected, allowed)
            }
        }
    }

    private fun parseJson(data: ByteArray): Any? {
        val text = data.toString(Charsets.UTF_8).trimStart()
        return try {
            when {
                text.startsWith("{") -> JSONObject(text)
                text.startsWith("[") -> JSONArray(text)
                else -> null
            }
            // detekt: non-JSON file rows are reported by name, not parsed further
        } catch (ignored: org.json.JSONException) {
            null
        }
    }

    private fun compareHistory(
        first: JSONArray?,
        second: JSONArray?,
        mode: Mode,
        unexpected: MutableList<String>,
        allowed: MutableList<String>,
    ) {
        val a = rowsBy(first, "name", "history", unexpected)
        val b = rowsBy(second, "name", "history", unexpected)
        for (name in (a.keys + b.keys).sorted()) {
            val label = "history[$name]"
            val rowA = a[name]
            val rowB = b[name]
            if (name !in DikcizBackupV3.HISTORY_FILES) {
                unexpected += "$label (unknown)"
                continue
            }
            val dataA = rowA?.let { decode(it) }
            val dataB = rowB?.let { decode(it) }
            if (rowA != null && dataA != null) {
                checkSha(label, rowA, dataA, unexpected)
            }
            if (rowB != null && dataB != null) {
                checkSha(label, rowB, dataB, unexpected)
            }
            if (rowB == null) {
                // History present before and absent after is
                // data loss in both modes.
                unexpected += label
                continue
            }
            if (dataB == null) {
                unexpected += "$label.data"
                continue
            }
            val metricB = historyMetric(name, dataB)
            if (mode == Mode.WEEK && metricB == null) {
                unexpected += "$label.data (schema)"
            }
            if (rowA == null) {
                // Appearing history is never a silent Week
                // allowance: the first backup either carried
                // it or the owner confirms why it exists now.
                unexpected += label
                continue
            }
            if (dataA == null) {
                unexpected += "$label.data"
                continue
            }
            if (dataA.contentEquals(dataB)) continue
            if (mode == Mode.MOVE) {
                val jsonA = parseJson(dataA)
                val jsonB = parseJson(dataB)
                if (jsonA == null || jsonB == null) {
                    unexpected += "$label.data"
                } else {
                    diff(label, jsonA, jsonB, mode, unexpected, allowed)
                }
                continue
            }
            val metricA = historyMetric(name, dataA)
            if (metricA == null) {
                unexpected += "$label.data (schema)"
                continue
            }
            if (metricB == null) continue
            // Week: growth is judged by entry count through
            // the real schema, never by byte size, which a
            // longer package name could inflate while entries
            // are lost.
            val shrank = metricB < metricA
            val rollover = name == LAUNCH_EVENTS_FILE &&
                rolloverShrink(metricA, metricB)
            if (shrank && !rollover) {
                unexpected += "$label.data (shrank)"
            } else {
                allowed += label
            }
        }
    }

    private fun rolloverShrink(before: Long, after: Long): Boolean {
        val cap = DikcizLaunchEventLog.MAXIMUM_EVENTS.toLong()
        val nearCap = cap - cap / ROLLOVER_NEAR_CAP_FRACTION
        return before in nearCap..cap && after in nearCap..cap
    }

    /**
     * Load one history store through its real schema and
     * return its entry count (event count, counter sum or
     * edge count), or null when it does not load cleanly:
     * unknown name, wrong shape, or rows the real loader
     * would drop. Dock stability is derived daily state with
     * no count to protect, so a clean load counts as zero on
     * both sides.
     */
    private fun historyMetric(name: String, data: ByteArray): Long? {
        val text = data.toString(Charsets.UTF_8)
        val document = runCatching { JSONObject(text) }.getOrNull()
            ?: return null
        return when (name) {
            LAUNCH_EVENTS_FILE -> eventMetric(document, text)
            "frecency-signals.json" -> signalsMetric(document)
            "frecency-seasonal.json" -> seasonalMetric(document, text)
            "frecency-dock-stability.json" ->
                if (dockLoads(document)) 0L else null
            "control/share-pair-ranking.json" ->
                sharePairMetric(document, text)
            "app-graph-v1.json" -> graphMetric(document, text)
            else -> null
        }
    }

    private fun keysOf(document: JSONObject): Set<String> =
        document.keys().asSequence().toSet()

    private fun isIntegral(value: Any?): Boolean =
        value is Int || value is Long

    private fun eventMetric(
        document: JSONObject,
        text: String,
    ): Long? {
        if (keysOf(document) != setOf("version", "events") ||
            document.opt("version") != 1
        ) {
            return null
        }
        val events = document.optJSONArray("events") ?: return null
        if (events.length() > DikcizLaunchEventLog.MAXIMUM_EVENTS) {
            return null
        }
        for (index in 0 until events.length()) {
            val row = events.optJSONObject(index) ?: return null
            if (!keysOf(row).containsAll(setOf("p", "t", "s")) ||
                (keysOf(row) - setOf("p", "t", "s", "q", "r", "v", "c", "b"))
                    .isNotEmpty() ||
                !isIntegral(row.opt("t")) ||
                row.optLong("t") < 0 ||
                row.has("q") && (!isIntegral(row.opt("q")) ||
                    row.optInt("q") !in 0..64) ||
                row.has("r") && (!isIntegral(row.opt("r")) ||
                    row.optInt("r") < -1) ||
                row.has("c") && row.opt("c") !is Boolean ||
                row.has("v") && row.opt("v") !is String ||
                row.has("b") && row.opt("b") !is String
            ) {
                return null
            }
        }
        // The real loader drops rows with an invalid package
        // or source; a clean load keeps every row.
        val decoded = DikcizLaunchEventLog.decode(text)
        if (decoded.size != events.length()) return null
        return decoded.size.toLong()
    }

    private fun signalsMetric(document: JSONObject): Long? {
        if ((keysOf(document) - setOf("search", "notifications"))
                .isNotEmpty()
        ) {
            return null
        }
        var total = 0L
        for (kind in keysOf(document)) {
            val byPackage = document.optJSONObject(kind)
                ?: return null
            for (packageName in keysOf(byPackage)) {
                if (!DikcizFrecencyCodec.isValidPackage(packageName)) {
                    return null
                }
                val byDay = byPackage.optJSONObject(packageName)
                    ?: return null
                for (day in keysOf(byDay)) {
                    val count = byDay.opt(day)
                    if (day.toLongOrNull() == null ||
                        day.toLong() < 0 || !isIntegral(count) ||
                        (count as Number).toLong() <= 0
                    ) {
                        return null
                    }
                    total += (count as Number).toLong()
                }
            }
        }
        return total
    }

    private fun seasonalMetric(
        document: JSONObject,
        text: String,
    ): Long? {
        if (keysOf(document) != setOf("version", "packages") ||
            document.opt("version") != 1
        ) {
            return null
        }
        val packages = document.optJSONObject("packages")
            ?: return null
        for (packageName in keysOf(packages)) {
            val row = packages.optJSONObject(packageName)
                ?: return null
            for (month in keysOf(row)) {
                val count = row.opt(month)
                if (month.toIntOrNull() !in 0..11 ||
                    !isIntegral(count) ||
                    (count as Number).toLong() <= 0
                ) {
                    return null
                }
            }
        }
        val decoded = DikcizSeasonalMemory.decode(text)
        if (decoded.size != packages.length()) return null
        return decoded.values.sumOf { months ->
            months.values.sum().toLong()
        }
    }

    private fun dockLoads(document: JSONObject): Boolean {
        if ((keysOf(document) -
            setOf("order", "epochDay", "churnSpent", "variablePackage"))
                .isNotEmpty()
        ) {
            return false
        }
        val order = document.optJSONArray("order") ?: return false
        val seen = mutableSetOf<String>()
        for (index in 0 until order.length()) {
            val packageName = order.opt(index) as? String
                ?: return false
            if (!DikcizFrecencyCodec.isValidPackage(packageName) ||
                !seen.add(packageName)
            ) {
                return false
            }
        }
        if (!isIntegral(document.opt("epochDay")) ||
            document.optLong("epochDay") < -1 ||
            !isIntegral(document.opt("churnSpent")) ||
            document.optInt("churnSpent") < 0
        ) {
            return false
        }
        val variable = document.opt("variablePackage")
        return variable == null ||
            variable is String &&
            DikcizFrecencyCodec.isValidPackage(variable)
    }

    private fun sharePairMetric(
        document: JSONObject,
        text: String,
    ): Long? {
        if (keysOf(document) != setOf("version", "pairs") ||
            document.opt("version") != 1
        ) {
            return null
        }
        val pairs = document.optJSONArray("pairs") ?: return null
        for (index in 0 until pairs.length()) {
            val row = pairs.optJSONObject(index) ?: return null
            if (keysOf(row) != setOf("s", "c", "t", "n", "u") ||
                !isIntegral(row.opt("n")) ||
                row.optInt("n") !in 1..DikcizSharePairStore.MAXIMUM_COUNT ||
                !isIntegral(row.opt("u")) || row.optLong("u") < 0
            ) {
                return null
            }
        }
        // The real loader prunes invalid and over-cap rows; a
        // clean load keeps every row.
        val decoded = DikcizSharePairStore.decode(text)
        if (decoded.size != pairs.length()) return null
        return decoded.sumOf { it.count.toLong() }
    }

    private fun graphMetric(
        document: JSONObject,
        text: String,
    ): Long? {
        if (keysOf(document) != setOf("v", "t", "k", "e") ||
            document.opt("v") != 1
        ) {
            return null
        }
        val keys = document.optJSONArray("k") ?: return null
        val edges = document.optJSONArray("e") ?: return null
        // The real loader fails closed to an empty engine on
        // any corruption, so a clean load reproduces exactly
        // the claimed node and edge counts.
        val engine = DikcizAppGraphEngine.fromSerialized(
            text, System.currentTimeMillis(),
        )
        if (engine.nodeCount != keys.length() ||
            engine.edgeCount != edges.length()
        ) {
            return null
        }
        return engine.edgeCount.toLong()
    }

    private fun compareDocuments(
        first: JSONArray?,
        second: JSONArray?,
        unexpected: MutableList<String>,
    ) {
        fun byCollection(rows: JSONArray?): Map<String, List<String>> {
            if (rows == null) return emptyMap()
            val grouped = mutableMapOf<String, MutableList<String>>()
            val seen = mutableSetOf<Pair<String, String>>()
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index)
                if (row == null) {
                    unexpected += "searchDocuments[$index]"
                    continue
                }
                val identity = row.optString("collection") to
                    row.optString("id")
                if (!seen.add(identity)) {
                    val label = "searchDocuments" +
                        "[${identity.first}] (duplicate)"
                    if (label !in unexpected) unexpected += label
                }
                grouped.getOrPut(identity.first) { mutableListOf() } +=
                    DikcizCanonicalJson.canonicalize(row)
            }
            return grouped.mapValues { it.value.sorted() }
        }
        val a = byCollection(first)
        val b = byCollection(second)
        for (collection in (a.keys + b.keys).sorted()) {
            if (a[collection] != b[collection]) {
                unexpected += "searchDocuments[$collection]"
            }
        }
    }

    /**
     * Category membership is compared by category id. Week
     * mode flags everything the id map would otherwise hide:
     * category and component order, duplicate ids and
     * components, and keys outside the real schema. Added
     * components are listed by name for confirmation, never
     * silently allowed. Removes the subtree from both
     * payloads; the rest of the configuration is diffed
     * generically.
     */
    private fun compareCategories(
        a: JSONObject,
        b: JSONObject,
        mode: Mode,
        unexpected: MutableList<String>,
        allowed: MutableList<String>,
    ) {
        fun extract(root: JSONObject): JSONObject? {
            val launcher = root.optJSONObject("configuration")
                ?.optJSONObject("launcher") ?: return null
            val categories = launcher.optJSONObject("categories")
            launcher.remove("categories")
            return categories
        }
        val categoriesA = extract(a)
        val categoriesB = extract(b)
        val prefix = "configuration.launcher.categories"
        if (categoriesA == null && categoriesB == null) return
        if (categoriesA == null || categoriesB == null) {
            unexpected += prefix
            return
        }
        if (mode == Mode.MOVE) {
            diff(prefix, categoriesA, categoriesB, mode, unexpected, allowed)
            return
        }
        val before = unexpected.size
        compareCategoriesWeek(
            prefix, categoriesA, categoriesB, unexpected,
        )
        // Real schema load: patterns, lengths and caps the
        // name-level checks above do not cover. Only named
        // when nothing more specific already was.
        val schemaLoads = runCatching {
            DikcizCategoriesCodec.parse(categoriesA, prefix)
            DikcizCategoriesCodec.parse(categoriesB, prefix)
        }.isSuccess
        if (!schemaLoads && unexpected.size == before) {
            unexpected += "$prefix (schema)"
        }
    }

    private fun compareCategoriesWeek(
        prefix: String,
        categoriesA: JSONObject,
        categoriesB: JSONObject,
        unexpected: MutableList<String>,
    ) {
        for (key in (keysOf(categoriesA) + keysOf(categoriesB))
            .sorted()
        ) {
            if (key !in setOf("version", "categories")) {
                unexpected += "$prefix.$key"
            }
        }
        if (categoriesA.opt("version") != categoriesB.opt("version")) {
            unexpected += "$prefix.version"
        }
        val rowsA = categoryRows(prefix, categoriesA, unexpected)
        val rowsB = categoryRows(prefix, categoriesB, unexpected)
        val common = rowsA.keys.intersect(rowsB.keys)
        val orderA = rowsA.keys.filter { it in common }
        val orderB = rowsB.keys.filter { it in common }
        if (orderA != orderB) unexpected += "$prefix.order"
        for (id in (rowsA.keys + rowsB.keys).sorted()) {
            val label = "$prefix[$id]"
            val rowA = rowsA[id]
            val rowB = rowsB[id]
            if (rowA == null || rowB == null) {
                unexpected += label
                continue
            }
            compareCategoryRow(label, rowA, rowB, unexpected)
        }
    }

    /**
     * Category rows by id in list order; duplicate ids
     * (case-insensitive, as the codec refuses them) and
     * malformed rows are flagged, first row wins.
     */
    private fun categoryRows(
        prefix: String,
        root: JSONObject,
        unexpected: MutableList<String>,
    ): Map<String, JSONObject> {
        val rows = root.optJSONArray("categories")
        if (rows == null) {
            val label = "$prefix.categories"
            if (label !in unexpected) unexpected += label
            return emptyMap()
        }
        val result = linkedMapOf<String, JSONObject>()
        val seenLower = mutableSetOf<String>()
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index)
            val id = row?.opt("id") as? String
            if (row == null || id.isNullOrEmpty()) {
                unexpected += "$prefix.categories[$index]"
                continue
            }
            if (!seenLower.add(id.lowercase())) {
                val label = "$prefix[$id] (duplicate)"
                if (label !in unexpected) unexpected += label
                continue
            }
            result[id] = row
        }
        return result
    }

    private fun compareCategoryRow(
        label: String,
        rowA: JSONObject,
        rowB: JSONObject,
        unexpected: MutableList<String>,
    ) {
        for (key in (keysOf(rowA) + keysOf(rowB)).sorted()) {
            if (key !in setOf("id", "title", "components")) {
                unexpected += "$label.$key"
            }
        }
        if (rowA.opt("title") != rowB.opt("title")) {
            unexpected += "$label.title"
        }
        val before = components(label, rowA, unexpected)
        val after = components(label, rowB, unexpected)
        val common = before.toSet().intersect(after.toSet())
        if (before.filter { it in common } !=
            after.filter { it in common }
        ) {
            unexpected += "$label.components.order"
        }
        if ((before.toSet() - after.toSet()).isNotEmpty()) {
            unexpected += "$label.components (removals)"
        }
        for (component in (after.toSet() - before.toSet()).sorted()) {
            unexpected +=
                "$label.components[$component] (addition - confirm)"
        }
    }

    private fun components(
        label: String,
        row: JSONObject,
        unexpected: MutableList<String>,
    ): List<String> {
        val array = row.optJSONArray("components")
        if (array == null) {
            val name = "$label.components"
            if (name !in unexpected) unexpected += name
            return emptyList()
        }
        val result = mutableListOf<String>()
        val seenCopies = mutableSetOf<String>()
        for (index in 0 until array.length()) {
            val component = array.opt(index) as? String
            if (component.isNullOrEmpty()) {
                unexpected += "$label.components[$index]"
                continue
            }
            if (!seenCopies.add(dikcizCopyKey(component))) {
                val name = "$label.components (duplicate)"
                if (name !in unexpected) unexpected += name
            }
            result += component
        }
        return result
    }

    private fun normalizeWidgetIds(value: Any?) {
        when (value) {
            is JSONObject -> {
                if (value.has("appWidgetId")) {
                    value.put("appWidgetId", 0)
                }
                value.keys().asSequence().toList().forEach { key ->
                    normalizeWidgetIds(value.opt(key))
                }
            }
            is JSONArray -> for (index in 0 until value.length()) {
                normalizeWidgetIds(value.opt(index))
            }
        }
    }

    private fun diff(
        path: String,
        a: Any?,
        b: Any?,
        mode: Mode,
        unexpected: MutableList<String>,
        allowed: MutableList<String>,
    ) {
        when {
            a is JSONObject && b is JSONObject -> {
                val keys = (a.keys().asSequence().toSet() +
                    b.keys().asSequence().toSet()).sorted()
                for (key in keys) {
                    val child = if (path.isEmpty()) key else "$path.$key"
                    if (!a.has(key) || !b.has(key)) {
                        record(child, a, key, mode, unexpected, allowed)
                    } else if (isWeekWidgetState(a, key, mode)) {
                        if (DikcizCanonicalJson.canonicalize(a.opt(key)) !=
                            DikcizCanonicalJson.canonicalize(b.opt(key))
                        ) {
                            allowed += child
                        }
                    } else {
                        diff(
                            child, a.opt(key), b.opt(key),
                            mode, unexpected, allowed,
                        )
                    }
                }
            }
            a is JSONArray && b is JSONArray -> {
                if (a.length() != b.length()) {
                    unexpected += "$path.length"
                }
                for (index in 0 until minOf(a.length(), b.length())) {
                    diff(
                        "$path[$index]", a.opt(index), b.opt(index),
                        mode, unexpected, allowed,
                    )
                }
            }
            DikcizCanonicalJson.canonicalize(a) !=
                DikcizCanonicalJson.canonicalize(b) ->
                unexpected += path
        }
    }

    private fun isWeekWidgetState(
        parent: JSONObject,
        key: String,
        mode: Mode,
    ): Boolean = mode == Mode.WEEK &&
        (key == "state" || key == "itemStates") &&
        parent.optString("type") == "html"

    /**
     * A key present on one side only. Saved HTML widget state
     * is the one Week allowance inside the configuration.
     */
    private fun record(
        path: String,
        parent: JSONObject,
        key: String,
        mode: Mode,
        unexpected: MutableList<String>,
        allowed: MutableList<String>,
    ) {
        if (isWeekWidgetState(parent, key, mode)) {
            allowed += path
        } else {
            unexpected += path
        }
    }
}
