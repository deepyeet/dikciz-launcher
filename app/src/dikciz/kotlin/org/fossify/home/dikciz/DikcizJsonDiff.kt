package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject

/**
 * Bounded structural JSON diff (design §3.2) and the configuration
 * diff specialised by stable ID (design §3.5). Pure functions over
 * JSON; every cap reports itself through `truncated` plus per-cap
 * counts so a truncated diff never reads as a complete one.
 */
internal object DikcizJsonDiff {
    const val MAXIMUM_CHANGES = 200
    const val MAXIMUM_DEPTH = 8
    const val MAXIMUM_STRING_CHARACTERS = 128
    const val MAXIMUM_ARRAY_ENTRIES = 50
    const val MAXIMUM_EXAMINED_NODES = 5000
    const val MAXIMUM_DIFF_BYTES = 64 * 1024
    const val MAXIMUM_CLIENT_DOCUMENT_BYTES = 256 * 1024

    private class Caps {
        var changes = 0
        var depth = 0
        var strings = 0
        var arrayEntries = 0
        var examinedNodes = 0
        var bytes = 0
        val truncated: Boolean
            get() = changes > 0 || depth > 0 || strings > 0 || arrayEntries > 0 ||
                examinedNodes > 0 || bytes > 0

        fun document(): JSONObject = JSONObject()
            .put("changes", changes).put("depth", depth).put("strings", strings)
            .put("arrayEntries", arrayEntries).put("examinedNodes", examinedNodes)
            .put("bytes", bytes)
    }

    fun diff(from: Any?, to: Any?): JSONObject {
        val caps = Caps()
        val changes = JSONArray()
        walk("", from, to, 0, changes, caps)
        var result = JSONObject().put("changes", changes)
            .put("truncated", caps.truncated).put("capCounts", caps.document())
        // Total-size cap: drop trailing changes until the encoded diff
        // fits, counting what was dropped.
        while (result.toString().toByteArray(Charsets.UTF_8).size > MAXIMUM_DIFF_BYTES &&
            changes.length() > 0
        ) {
            changes.remove(changes.length() - 1)
            caps.bytes++
            result = JSONObject().put("changes", changes)
                .put("truncated", true).put("capCounts", caps.document())
        }
        return result
    }

    private fun walk(
        path: String,
        from: Any?,
        to: Any?,
        depth: Int,
        changes: JSONArray,
        caps: Caps,
    ) {
        caps.examinedNodes++
        if (caps.examinedNodes > MAXIMUM_EXAMINED_NODES) {
            caps.examinedNodes = MAXIMUM_EXAMINED_NODES + 1
            return
        }
        if (equal(from, to)) return
        if (depth >= MAXIMUM_DEPTH) {
            caps.depth++
            record(path, from, to, changes, caps)
            return
        }
        when {
            from is JSONObject && to is JSONObject -> {
                val keys = (from.keys().asSequence() + to.keys().asSequence())
                    .toSortedSet()
                for (key in keys) {
                    walk(
                        if (path.isEmpty()) key else "$path.$key",
                        if (from.has(key)) from.opt(key) else MISSING,
                        if (to.has(key)) to.opt(key) else MISSING,
                        depth + 1, changes, caps,
                    )
                }
            }
            from is JSONArray && to is JSONArray -> {
                val examined = maxOf(from.length(), to.length())
                if (examined > MAXIMUM_ARRAY_ENTRIES) {
                    caps.arrayEntries += examined - MAXIMUM_ARRAY_ENTRIES
                }
                for (index in 0 until minOf(examined, MAXIMUM_ARRAY_ENTRIES)) {
                    walk(
                        "$path[$index]",
                        if (index < from.length()) from.opt(index) else MISSING,
                        if (index < to.length()) to.opt(index) else MISSING,
                        depth + 1, changes, caps,
                    )
                }
            }
            else -> record(path, from, to, changes, caps)
        }
    }

    private fun record(
        path: String,
        from: Any?,
        to: Any?,
        changes: JSONArray,
        caps: Caps,
    ) {
        if (changes.length() >= MAXIMUM_CHANGES) {
            caps.changes++
            return
        }
        changes.put(
            JSONObject().put("path", path.ifEmpty { "$" })
                .put("from", bounded(from, caps))
                .put("to", bounded(to, caps)),
        )
    }

    private fun bounded(value: Any?, caps: Caps): Any = when (value) {
        MISSING -> JSONObject().put("missing", true)
        null, JSONObject.NULL -> JSONObject.NULL
        is String -> if (value.length > MAXIMUM_STRING_CHARACTERS) {
            caps.strings++
            value.take(MAXIMUM_STRING_CHARACTERS) + "…"
        } else {
            value
        }
        is JSONObject, is JSONArray -> {
            val text = DikcizCanonicalJson.canonicalize(value)
            if (text.length > MAXIMUM_STRING_CHARACTERS) caps.strings++
            JSONObject().put("canonical", text.take(MAXIMUM_STRING_CHARACTERS))
                .put("sha256", DikcizCanonicalJson.sha256Hex(text.toByteArray(Charsets.UTF_8)))
        }
        else -> value
    }

    private fun equal(first: Any?, second: Any?): Boolean {
        if (first === MISSING || second === MISSING) return first === second
        val left = if (first == JSONObject.NULL) null else first
        val right = if (second == JSONObject.NULL) null else second
        if (left == null || right == null) return left == right
        if (left is Number && right is Number) {
            return DikcizCanonicalJson.normalizeNumber(left) ==
                DikcizCanonicalJson.normalizeNumber(right)
        }
        if (left is JSONObject || left is JSONArray || right is JSONObject || right is JSONArray) {
            return DikcizCanonicalJson.canonicalize(left) ==
                DikcizCanonicalJson.canonicalize(right)
        }
        return left == right
    }

    private val MISSING = Any()
}

/**
 * Configuration diff by stable ID (design §3.5): pages, widgets,
 * scripts and automation policies/scripts are matched by ID, so a
 * page move reads as a move, not delete+create. Script and HTML
 * widget sources diff as hash + line counts unless [includeSource]
 * (owner / configGet holders only). Runtime state is excluded; the
 * selected page is reported separately as navigation.
 */
internal object DikcizConfigDiff {
    private val SOURCE_FIELDS = setOf("source", "html", "css", "javascript")

    fun diff(from: JSONObject, to: JSONObject, includeSource: Boolean): JSONObject {
        val fromStructural = DikcizCanonicalJson.structuralDocument(from)
        val toStructural = DikcizCanonicalJson.structuralDocument(to)
        val pages = idDiff(
            homePages(fromStructural), homePages(toStructural), includeSource,
        ) { fromPage, toPage ->
            JSONObject().put(
                "widgets",
                idDiff(widgetsOf(fromPage), widgetsOf(toPage), includeSource) { _, _ -> null },
            )
        }
        val scripts = idDiff(
            arrayObjects(fromStructural.optJSONArray("scripts")),
            arrayObjects(toStructural.optJSONArray("scripts")),
            includeSource,
        ) { _, _ -> null }
        val automation = JSONObject()
            .put(
                "policies",
                idDiff(
                    arrayObjects(fromStructural.optJSONObject("automation")?.optJSONArray("policies")),
                    arrayObjects(toStructural.optJSONObject("automation")?.optJSONArray("policies")),
                    includeSource,
                ) { _, _ -> null },
            )
            .put(
                "scripts",
                idDiff(
                    arrayObjects(fromStructural.optJSONObject("automation")?.optJSONArray("scripts")),
                    arrayObjects(toStructural.optJSONObject("automation")?.optJSONArray("scripts")),
                    includeSource,
                ) { _, _ -> null },
            )
        val namespaces = namespaceDiff(fromStructural, toStructural)
        val summary = summary(pages, scripts, automation, namespaces)
        val result = JSONObject()
            .put("fromRevision", DikcizCanonicalJson.structuralRevision(from))
            .put("toRevision", DikcizCanonicalJson.structuralRevision(to))
            .put("pages", pages).put("scripts", scripts)
            .put("automation", automation).put("namespaces", namespaces)
            .put("summary", summary)
        val fromSelected = selectedPage(from)
        val toSelected = selectedPage(to)
        if (fromSelected != toSelected) {
            result.put(
                "navigation",
                JSONObject().put("selectedPageIdFrom", fromSelected ?: JSONObject.NULL)
                    .put("selectedPageIdTo", toSelected ?: JSONObject.NULL),
            )
        }
        // Reuse the §3.2 caps: if the specialised diff itself is too
        // large, fall back to the bounded generic diff and say so.
        if (result.toString().toByteArray(Charsets.UTF_8).size >
            DikcizJsonDiff.MAXIMUM_DIFF_BYTES
        ) {
            val generic = DikcizJsonDiff.diff(
                redact(fromStructural, includeSource),
                redact(toStructural, includeSource),
            )
            return JSONObject()
                .put("fromRevision", result.getString("fromRevision"))
                .put("toRevision", result.getString("toRevision"))
                .put("summary", summary).put("truncated", true)
                .put("changes", generic.getJSONArray("changes"))
                .put("capCounts", generic.getJSONObject("capCounts"))
        }
        return result.put("truncated", false)
    }

    /**
     * Whether restoring [to] over [from] touches privilege-bearing
     * parts: scripts, automation, unknown namespaces, limits,
     * logging, chrome, and the launcher home (pages, widgets, home
     * page, style defaults). Structural documents already strip
     * runtime state and the selected page, so any remaining
     * difference in those sections is a real structural rollback,
     * not navigation churn. A scoped actor may only roll such a
     * change back over its own non-diverged entry (see undoApply);
     * anything else needs owner or config authority.
     */
    fun touchesPrivilege(from: JSONObject, to: JSONObject): Boolean =
        touchesHardPrivilege(from, to) || homeOrChromeDiffers(from, to)

    /**
     * The security-bearing subset: scripts, automation, unknown
     * namespaces, limits and logging. Rolling these back needs
     * owner or config authority even for the entry's own actor,
     * diverged or not: limits/logging bound every other actor, and
     * restored scripts/policies interact with activation pins.
     */
    fun touchesHardPrivilege(from: JSONObject, to: JSONObject): Boolean {
        val fromStructural = DikcizCanonicalJson.structuralDocument(from)
        val toStructural = DikcizCanonicalJson.structuralDocument(to)
        fun canonical(document: JSONObject, key: String): String =
            DikcizCanonicalJson.canonicalize(document.opt(key))
        for (key in listOf("scripts", "automation", "limits", "logging", "version")) {
            if (canonical(fromStructural, key) != canonical(toStructural, key)) return true
        }
        val ownedRoot = setOf("version", "limits", "logging", "automation", "scripts", "launcher")
        val rootKeys = (fromStructural.keys().asSequence() + toStructural.keys().asSequence())
            .toSet() - ownedRoot
        if (rootKeys.any { canonical(fromStructural, it) != canonical(toStructural, it) }) {
            return true
        }
        val fromLauncher = fromStructural.optJSONObject("launcher") ?: JSONObject()
        val toLauncher = toStructural.optJSONObject("launcher") ?: JSONObject()
        // D29-8: the smart-defaults stamp is carried across
        // undo/replace, never part of the privilege diff, or
        // a scoped caller could no longer undo its own edit.
        // D30-1: drawerNavigation deliberately gets no such
        // carve-out; rolling it back is hard-privilege and
        // needs owner/config authority.
        val launcherKeys = (fromLauncher.keys().asSequence() + toLauncher.keys().asSequence())
            .toSet() - setOf(
                "home", "chrome",
                DikcizSmartDefaultsMigration.NAMESPACE_KEY,
            )
        return launcherKeys.any {
            DikcizCanonicalJson.canonicalize(fromLauncher.opt(it)) !=
                DikcizCanonicalJson.canonicalize(toLauncher.opt(it))
        }
    }

    private fun homeOrChromeDiffers(from: JSONObject, to: JSONObject): Boolean {
        val fromLauncher = DikcizCanonicalJson.structuralDocument(from)
            .optJSONObject("launcher") ?: JSONObject()
        val toLauncher = DikcizCanonicalJson.structuralDocument(to)
            .optJSONObject("launcher") ?: JSONObject()
        return listOf("home", "chrome").any { key ->
            DikcizCanonicalJson.canonicalize(fromLauncher.opt(key)) !=
                DikcizCanonicalJson.canonicalize(toLauncher.opt(key))
        }
    }

    private fun homePages(document: JSONObject): List<JSONObject> =
        arrayObjects(document.optJSONObject("launcher")?.optJSONObject("home")?.optJSONArray("pages"))

    private fun widgetsOf(page: JSONObject): List<JSONObject> =
        arrayObjects(page.optJSONArray("widgets"))

    private fun selectedPage(document: JSONObject): String? =
        document.optJSONObject("launcher")?.optJSONObject("home")
            ?.optString("selectedPageId")?.takeIf { it.isNotEmpty() }

    private fun arrayObjects(array: JSONArray?): List<JSONObject> =
        if (array == null) {
            emptyList()
        } else {
            (0 until array.length()).mapNotNull { array.optJSONObject(it) }
        }

    private fun idOf(entry: JSONObject): String =
        entry.optString("id").ifEmpty { entry.optString("scriptId") }

    private fun idDiff(
        from: List<JSONObject>,
        to: List<JSONObject>,
        includeSource: Boolean,
        nested: (JSONObject, JSONObject) -> JSONObject?,
    ): JSONObject {
        val fromById = from.associateBy(::idOf)
        val toById = to.associateBy(::idOf)
        val added = (toById.keys - fromById.keys).sorted()
        val removed = (fromById.keys - toById.keys).sorted()
        val changed = JSONArray()
        for (id in (fromById.keys intersect toById.keys).sorted()) {
            val fromEntry = fromById.getValue(id)
            val toEntry = toById.getValue(id)
            val fields = changedFields(fromEntry, toEntry, includeSource)
            val extra = nested(fromEntry, toEntry)
            val nestedWidgets = extra?.optJSONObject("widgets")
            val nestedChanged = nestedWidgets != null &&
                (nestedWidgets.getJSONArray("added").length() > 0 ||
                    nestedWidgets.getJSONArray("removed").length() > 0 ||
                    nestedWidgets.getJSONArray("changed").length() > 0)
            if (fields.isNotEmpty() || nestedChanged) {
                val row = JSONObject().put("id", id)
                    .put("fields", JSONArray(fields.map { it.first }))
                val sources = fields.mapNotNull { (field, detail) ->
                    detail?.let { field to it }
                }
                if (sources.isNotEmpty()) {
                    row.put("sourceChanges", JSONObject().apply {
                        sources.forEach { (field, detail) -> put(field, detail) }
                    })
                }
                extra?.keys()?.forEach { key -> row.put(key, extra.get(key)) }
                changed.put(row)
            }
        }
        return JSONObject().put("added", JSONArray(added))
            .put("removed", JSONArray(removed)).put("changed", changed)
    }

    private fun changedFields(
        from: JSONObject,
        to: JSONObject,
        includeSource: Boolean,
    ): List<Pair<String, JSONObject?>> {
        val keys = (from.keys().asSequence() + to.keys().asSequence()).toSortedSet()
        return keys.mapNotNull { key ->
            if (key == "widgets") return@mapNotNull null
            val fromValue = from.opt(key)
            val toValue = to.opt(key)
            if (DikcizCanonicalJson.canonicalize(fromValue) ==
                DikcizCanonicalJson.canonicalize(toValue)
            ) {
                null
            } else if (key in SOURCE_FIELDS && !includeSource) {
                key to JSONObject()
                    .put("from", sourceSummary(fromValue))
                    .put("to", sourceSummary(toValue))
            } else {
                key to null
            }
        }
    }

    private fun sourceSummary(value: Any?): JSONObject {
        val text = value as? String ?: return JSONObject().put("missing", true)
        return JSONObject()
            .put("sha256", DikcizCanonicalJson.sha256Hex(text.toByteArray(Charsets.UTF_8)))
            .put("lines", if (text.isEmpty()) 0 else text.count { it == '\n' } + 1)
            .put("bytes", text.toByteArray(Charsets.UTF_8).size)
    }

    private fun namespaceDiff(from: JSONObject, to: JSONObject): JSONObject {
        val result = JSONObject()
        val ownedRoot = setOf("version", "limits", "logging", "automation", "scripts", "launcher")
        val rootKeys = (from.keys().asSequence() + to.keys().asSequence()).toSortedSet()
        for (key in rootKeys) {
            if (key in ownedRoot && key != "limits" && key != "logging" && key != "version") continue
            if (DikcizCanonicalJson.canonicalize(from.opt(key)) !=
                DikcizCanonicalJson.canonicalize(to.opt(key))
            ) {
                result.put(key, JSONObject().put("changed", true))
            }
        }
        val fromLauncher = from.optJSONObject("launcher") ?: JSONObject()
        val toLauncher = to.optJSONObject("launcher") ?: JSONObject()
        val launcherKeys = (fromLauncher.keys().asSequence() + toLauncher.keys().asSequence())
            .toSortedSet()
        for (key in launcherKeys) {
            if (key == "home") {
                val fromHome = fromLauncher.optJSONObject("home") ?: JSONObject()
                val toHome = toLauncher.optJSONObject("home") ?: JSONObject()
                val homeKeys = (fromHome.keys().asSequence() + toHome.keys().asSequence())
                    .toSortedSet() - "pages"
                val changedHome = homeKeys.filter {
                    DikcizCanonicalJson.canonicalize(fromHome.opt(it)) !=
                        DikcizCanonicalJson.canonicalize(toHome.opt(it))
                }
                if (changedHome.isNotEmpty()) {
                    result.put("launcher.home", JSONObject().put("fields", JSONArray(changedHome)))
                }
            } else if (DikcizCanonicalJson.canonicalize(fromLauncher.opt(key)) !=
                DikcizCanonicalJson.canonicalize(toLauncher.opt(key))
            ) {
                result.put("launcher.$key", JSONObject().put("changed", true))
            }
        }
        return result
    }

    private fun redact(document: JSONObject, includeSource: Boolean): JSONObject {
        if (includeSource) return document
        val copy = JSONObject(document.toString())
        fun walk(value: Any?) {
            when (value) {
                is JSONObject -> value.keys().asSequence().toList().forEach { key ->
                    if (key in SOURCE_FIELDS && value.opt(key) is String) {
                        value.put(key, sourceSummary(value.opt(key)))
                    } else {
                        walk(value.opt(key))
                    }
                }
                is JSONArray -> for (index in 0 until value.length()) walk(value.opt(index))
            }
        }
        walk(copy)
        return copy
    }

    private fun summary(
        pages: JSONObject,
        scripts: JSONObject,
        automation: JSONObject,
        namespaces: JSONObject,
    ): String {
        fun part(name: String, section: JSONObject): String? {
            val added = section.getJSONArray("added").length()
            val removed = section.getJSONArray("removed").length()
            val changed = section.getJSONArray("changed").length()
            if (added + removed + changed == 0) return null
            return "$name +$added -$removed ~$changed"
        }
        val parts = listOfNotNull(
            part("pages", pages),
            part("scripts", scripts),
            part("automationPolicies", automation.getJSONObject("policies")),
            part("automationScripts", automation.getJSONObject("scripts")),
            if (namespaces.length() > 0) "namespaces ${namespaces.length()} changed" else null,
        )
        return if (parts.isEmpty()) "no structural change" else parts.joinToString(", ")
    }
}
