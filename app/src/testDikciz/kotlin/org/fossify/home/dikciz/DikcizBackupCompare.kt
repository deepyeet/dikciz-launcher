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
 * launch-history files that still load and do not shrink
 * (unless the launch-event log was at its 4,000-event cap),
 * saved widget state, and category entries added for apps
 * installed or filed automatically during the week. Every
 * other difference is listed by name for the owner to confirm
 * as their own change.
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

    /** DikcizLaunchEventLog.MAXIMUM_EVENTS, the history cap. */
    private const val LAUNCH_EVENT_CAP = 4000
    private const val LAUNCH_EVENTS_FILE = "frecency-events.json"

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
            val path = "includesHistory"
            if (mode == Mode.WEEK) allowed += path else unexpected += path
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

    private fun rowsBy(
        rows: JSONArray?,
        key: String,
    ): Map<String, JSONObject> {
        if (rows == null) return emptyMap()
        val result = mutableMapOf<String, JSONObject>()
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            result[row.optString(key)] = row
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
        val a = rowsBy(first, "path")
        val b = rowsBy(second, "path")
        for (path in (a.keys + b.keys).sorted()) {
            val label = "files[$path]"
            val rowA = a[path]
            val rowB = b[path]
            if (rowA == null || rowB == null) {
                if (mode == Mode.WEEK && isWidgetStatePath(path)) {
                    allowed += label
                } else {
                    unexpected += label
                }
                continue
            }
            val dataA = decode(rowA)
            val dataB = decode(rowB)
            if (dataA == null || dataB == null) {
                unexpected += "$label.data"
                continue
            }
            if (dataA.contentEquals(dataB)) {
                if (rowA.optString("sha256") != rowB.optString("sha256")) {
                    unexpected += "$label.sha256"
                }
                continue
            }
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
        val a = rowsBy(first, "name")
        val b = rowsBy(second, "name")
        for (name in (a.keys + b.keys).sorted()) {
            val label = "history[$name]"
            val rowA = a[name]
            val rowB = b[name]
            if (rowB == null) {
                // History present before and absent after is
                // data loss in both modes.
                unexpected += label
                continue
            }
            val dataB = decode(rowB)
            if (dataB == null || parseJson(dataB) !is JSONObject) {
                unexpected += "$label.data"
                continue
            }
            if (rowA == null) {
                if (mode == Mode.WEEK) allowed += label else unexpected += label
                continue
            }
            val dataA = decode(rowA)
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
            // Week: history may grow or roll over at its cap,
            // but must not shrink below what was restored.
            val atCap = name == LAUNCH_EVENTS_FILE &&
                eventCount(dataA) >= LAUNCH_EVENT_CAP
            if (dataB.size < dataA.size && !atCap) {
                unexpected += "$label.data (shrank)"
            } else {
                allowed += label
            }
        }
    }

    private fun eventCount(data: ByteArray): Int {
        val json = parseJson(data) as? JSONObject ?: return 0
        return json.optJSONArray("events")?.length() ?: 0
    }

    private fun compareDocuments(
        first: JSONArray?,
        second: JSONArray?,
        unexpected: MutableList<String>,
    ) {
        fun byCollection(rows: JSONArray?): Map<String, List<String>> {
            if (rows == null) return emptyMap()
            val grouped = mutableMapOf<String, MutableList<String>>()
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: continue
                grouped.getOrPut(row.optString("collection")) { mutableListOf() } +=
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
     * Category membership is compared by category id so added
     * entries can be allowed in Week mode without naming the
     * apps. Removes the subtree from both payloads; the rest
     * of the configuration is diffed generically.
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
        if (categoriesA.opt("version") != categoriesB.opt("version")) {
            unexpected += "$prefix.version"
        }
        fun byId(root: JSONObject): Map<String, JSONObject> {
            val rows = root.optJSONArray("categories") ?: return emptyMap()
            val result = mutableMapOf<String, JSONObject>()
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: continue
                result[row.optString("id")] = row
            }
            return result
        }
        val rowsA = byId(categoriesA)
        val rowsB = byId(categoriesB)
        for (id in (rowsA.keys + rowsB.keys).sorted()) {
            val label = "$prefix[$id]"
            val rowA = rowsA[id]
            val rowB = rowsB[id]
            if (rowA == null || rowB == null) {
                unexpected += label
                continue
            }
            if (rowA.optString("title") != rowB.optString("title")) {
                unexpected += "$label.title"
            }
            fun components(row: JSONObject): Set<String> {
                val array = row.optJSONArray("components")
                    ?: return emptySet()
                return (0 until array.length())
                    .map { array.optString(it) }.toSet()
            }
            val before = components(rowA)
            val after = components(rowB)
            if ((after - before).isNotEmpty()) {
                allowed += "$label.components (additions)"
            }
            if ((before - after).isNotEmpty()) {
                unexpected += "$label.components (removals)"
            }
        }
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
