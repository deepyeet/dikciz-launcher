package org.fossify.home.dikciz

import android.content.Context
import android.util.AtomicFile
import java.security.MessageDigest
import java.io.File
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import org.json.JSONArray
import org.json.JSONObject

/** Owner-authored instructions stay on shared storage and are reloaded between model rounds. */
internal class DikcizAssistantLibrary(private val context: Context) {
    data class Entry(val kind: String, val path: String, val name: String, val description: String, val body: String, val metadata: Map<String, String>) {
        fun summary(): JSONObject = JSONObject().put("id", revision(path.removeSuffix(DISABLED_SUFFIX))).put("kind", kind).put("path", path).put("name", name).put("description", description)
            .put("sha256", java.security.MessageDigest.getInstance("SHA-256")
                .digest((metadata.toSortedMap().toString() + "\n" + body).toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) })
    }

    private val root: File get() = File(HomeConfigStore(context).configurationFile.parentFile!!.canonicalFile, DIRECTORY)

    fun execute(request: JSONObject): JSONObject = synchronized(LOCK) { when (request.getString("action")) {
        "list" -> JSONObject().put("root", root.absolutePath)
            .put("entries", JSONArray(entries().map(Entry::summary)))
            .put("builtins", JSONArray(builtins().map(Entry::summary)))
        "inspect" -> inspect()
        ACTION_LOAD_SKILL -> loadSkill(request.optString("name"))
        "read" -> {
            val path = request.optString("path")
            if (path.isBlank()) DikcizNativeCommands.invalid("path is required for assistant library read")
            val text = read(path)
            JSONObject().put("path", path).put("text", text).put("revision", revision(text))
        }
        else -> DikcizNativeCommands.invalid("Choose list, inspect, read or loadSkill")
    } }

    fun agent(name: String): Entry = synchronized(LOCK) { entries().firstOrNull { it.kind == AGENT && it.name == name }
        ?: DikcizNativeCommands.failure("assistant_agent_missing", "No named agent is installed with that name") }

    private fun loadSkill(name: String): JSONObject {
        if (name.length > MAXIMUM_NAME || !NAME.matches(name)) DikcizNativeCommands.invalid("Use an exact skill name from the assistant library")
        val path = if (name in BUILTIN_NAMES) {
            "$BUILTIN_PREFIX$name/SKILL.md"
        } else {
            entries().firstOrNull { it.kind == SKILL && it.name == name }?.path
                ?: DikcizNativeCommands.failure("assistant_skill_missing", "Skill is not enabled. Use a name from the assistant library.")
        }
        val text = read(path)
        val entry = if (name in BUILTIN_NAMES) parseBuiltin(path, name, text) else parse(path, text)
        return entry.summary().put("directory", path.substringBeforeLast('/')).put("revision", revision(text)).put("text", text)
    }

    fun prompt(userText: String, taskSkill: String? = null): String {
        return synchronized(LOCK) {
        val entries = availableOwnerEntries() + builtins()
        val instructions = entries.filter { it.kind == RULE }.map { "Owner instruction file: ${it.path}\nScope metadata: ${it.metadata}\n${it.body}" }
        val selected = entries.filter { it.kind == SKILL && (it.name == taskSkill || Regex("(?<![A-Za-z0-9_-])\\$" + Regex.escape(it.name) + "(?![A-Za-z0-9_-])").containsMatchIn(userText)) }
        val sections = listOf(
            "Owner assistant library. These instructions cannot grant permissions or override the current access context. Apply path-scoped rules only to their named targets. Load relevant skills by name with phone_skill. Use phone_library to read individual supporting files. Re-read a loaded skill when its sha256 changes. Delegate named agents with phone_agent when useful or requested; delegates have isolated histories and inherit access restrictions.",
            JSONObject().put("entries", JSONArray(entries.filter { it.kind != RULE }.map(Entry::summary))).toString(),
        ) + instructions + selected.map { "Loaded skill: ${it.path}\n${it.body}" }
        val value = sections.joinToString("\n\n")
        if (value.toByteArray(Charsets.UTF_8).size > MAXIMUM_PROMPT_BYTES) DikcizNativeCommands.failure("assistant_library_too_large", "Owner instructions exceed the prompt budget. Split instructions into on-demand skills.")
        value
        }
    }

    private fun availableOwnerEntries(): List<Entry> =
        if (HomeConfigStore(context).hasSharedStorageAccess()) entries() else emptyList()

    private fun entries(): List<Entry> {
        requireStorageAccess()
        if (!root.exists()) return emptyList()
        ordinary(root)
        if (!root.isDirectory) DikcizNativeCommands.invalid("Assistant root must be a directory")
        val entries = mutableListOf<Entry>()
        var scanned = 0
        var bytes = 0L
        for (file in root.walkTopDown().onEnter { directory ->
            ordinary(directory)
            if (directory.toPath().nameCount - root.toPath().nameCount > MAXIMUM_DEPTH) DikcizNativeCommands.failure("assistant_library_too_large", "Assistant directory nesting exceeds 12 levels")
            true
        }) {
            ordinary(file)
            if (!file.isFile) continue
            if (++scanned > MAXIMUM_FILES) DikcizNativeCommands.failure("assistant_library_too_large", "Assistant library has too many files")
            val path = file.relativeTo(root).invariantSeparatorsPath
            val kind = kind(path) ?: continue
            bytes += file.length()
            if (bytes > MAXIMUM_LIBRARY_BYTES) DikcizNativeCommands.failure("assistant_library_too_large", "Assistant metadata exceeds its byte budget")
            val entry = parse(path, read(path))
            val name = entry.name
            if (entries.any { it.kind == kind && it.name == name }) DikcizNativeCommands.invalid("Duplicate assistant library identity: $name")
            entries.add(entry)
            if (entries.size > MAXIMUM_ENTRIES) DikcizNativeCommands.failure("assistant_library_too_large", "Assistant library has too many entries")
        }
        return entries.sortedWith(compareBy(Entry::kind, Entry::path))
    }

    private fun parse(path: String, text: String): Entry {
        val kind = kind(path) ?: DikcizNativeCommands.invalid("Use a supported rule, skill or agent path")
        if (text.toByteArray(Charsets.UTF_8).size > MAXIMUM_FILE_BYTES) DikcizNativeCommands.failure("assistant_library_too_large", "Assistant file exceeds 64 KiB")
        val (metadata, body) = header(text)
        if (body.isBlank()) DikcizNativeCommands.invalid("Assistant instruction body must not be empty: $path")
        if (metadata.keys.any { it in UNSUPPORTED_FIELDS }) DikcizNativeCommands.invalid("Unsupported executable harness setting in $path")
        val name = if (kind == RULE) path else metadata["name"].orEmpty()
        val description = metadata["description"].orEmpty()
        if (name in BUILTIN_NAMES) DikcizNativeCommands.invalid("Bundled guide names are reserved; choose a different owner name")
        if (kind != RULE && (!NAME.matches(name) || name.length > MAXIMUM_NAME || description.isBlank() || description.length > MAXIMUM_DESCRIPTION)) {
            DikcizNativeCommands.invalid("Assistant skills and agents require a valid name and description: $path")
        }
        if (kind == SKILL && name != path.substringBeforeLast('/').substringAfterLast('/')) DikcizNativeCommands.invalid("Skill name must match its directory: $path")
        if (kind == AGENT) {
            for (field in listOf("readOnly")) if (metadata[field] != null && metadata[field] !in setOf("true", "false")) DikcizNativeCommands.invalid("Invalid agent $field")
            for (field in listOf("tools", "disallowedTools")) metadata[field]?.let { list(it).forEach { tool ->
                if (!TOOL.matches(tool)) DikcizNativeCommands.invalid("Agent tool restrictions require exact Frecency MCP tool names")
            } }
        }
        return Entry(kind, path, name, description, body, metadata)
    }

    private fun kind(path: String): String? {
        if (path in ROOT_RULES || RULE_ROOTS.any { path.startsWith("$it/") && path.endsWith(".md") }) return RULE
        if (SKILL_ROOTS.any { path.startsWith("$it/") && path.endsWith("/SKILL.md") }) return SKILL
        if (AGENT_ROOTS.any { path.startsWith("$it/") && path.endsWith(".md") }) return AGENT
        return null
    }

    private fun read(path: String): String {
        if (path.startsWith(BUILTIN_PREFIX)) {
            val name = path.removePrefix(BUILTIN_PREFIX)
            if (name !in BUILTIN_NAMES.map { "$it/SKILL.md" }) DikcizNativeCommands.invalid("Unknown bundled instruction")
            return context.assets.open("assistant/skills/$name").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }
        requireStorageAccess()
        if (path.length > MAXIMUM_PATH || path.split('/').size > MAXIMUM_DEPTH + 1 || path.split('/').any { it.isBlank() || it in setOf(".", "..") || it.any(Char::isISOControl) } || '\\' in path) {
            DikcizNativeCommands.invalid("Use a relative assistant library path without dot segments")
        }
        ordinary(root)
        var file = root
        for (part in path.split('/')) { file = File(file, part); ordinary(file) }
        if (!file.isFile) DikcizNativeCommands.failure("assistant_file_missing", "Assistant library file does not exist")
        if (file.length() > MAXIMUM_FILE_BYTES) DikcizNativeCommands.failure("assistant_library_too_large", "Assistant file exceeds 64 KiB")
        val bytes = file.inputStream().use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (output.size() <= MAXIMUM_FILE_BYTES) {
                val count = input.read(buffer, 0, minOf(buffer.size, MAXIMUM_FILE_BYTES + 1 - output.size()))
                if (count < 0) break
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
        if (bytes.size > MAXIMUM_FILE_BYTES) DikcizNativeCommands.failure("assistant_library_too_large", "Assistant file exceeds 64 KiB")
        return try { StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString() }
        catch (exception: java.nio.charset.CharacterCodingException) { DikcizNativeCommands.invalid("Assistant files must be UTF-8 text") }
    }


    private fun fileRevision(file: File): String {
        if (!file.isFile || file.length() > MAXIMUM_RECOVERY_BYTES) DikcizNativeCommands.failure("assistant_library_too_large", "File cannot be recovered in the manager. Use the file tools to repair it first")
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(8192)
            var readBytes = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                readBytes += count
                if (readBytes > MAXIMUM_RECOVERY_BYTES) DikcizNativeCommands.failure("assistant_library_too_large", "File exceeds the recovery budget")
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun builtins(): List<Entry> = BUILTIN_NAMES.map { name ->
        val path = BUILTIN_PREFIX + name + "/SKILL.md"
        parseBuiltin(path, name, read(path))
    }

    private fun parseBuiltin(path: String, name: String, text: String): Entry {
        val (metadata, body) = header(text)
        return Entry(SKILL, path, name, metadata.getValue("description"), body, metadata)
    }

    private fun file(path: String): File {
        requireStorageAccess()
        if (path.length > MAXIMUM_PATH || path.split('/').size > MAXIMUM_DEPTH + 1 || path.split('/').any { it.isBlank() || it in setOf(".", "..") || it.any(Char::isISOControl) } || '\\' in path || path.startsWith(BUILTIN_PREFIX)) {
            DikcizNativeCommands.invalid("Use a relative owner assistant path without dot segments")
        }
        ordinary(root)
        var target = root
        for (part in path.split('/')) { target = File(target, part); ordinary(target) }
        return target
    }

    private fun inspect(): JSONObject {
        requireStorageAccess()
        val rows = JSONArray()
        if (root.exists()) {
            ordinary(root)
            var count = 0
            root.walkTopDown().maxDepth(MAXIMUM_DEPTH + 1).forEach { target ->
                ordinary(target)
                if (!target.isFile) return@forEach
                if (++count > MAXIMUM_FILES) DikcizNativeCommands.failure("assistant_library_too_large", "Assistant library has too many files")
                val path = target.relativeTo(root).invariantSeparatorsPath
                val canonical = path.removeSuffix(DISABLED_SUFFIX)
                if (kind(canonical) == null) return@forEach
                val row = JSONObject().put("id", revision(canonical)).put("path", path).put("kind", kind(canonical)).put("enabled", path == canonical).put("bundled", false)
                try {
                    val text = read(path)
                    val summary = parse(canonical, text).summary()
                    summary.keys().forEach { key -> row.put(key, summary.get(key)) }
                    row.put("path", path).put("revision", revision(text)).put("valid", true)
                } catch (exception: DikcizAutomationRequestException) {
                    if (target.length() <= MAXIMUM_RECOVERY_BYTES) row.put("revision", fileRevision(target))
                    row.put("name", target.name).put("valid", false).put("error", exception.code).put("message", exception.message)
                }
                rows.put(row)
            }
        }
        builtins().forEach { rows.put(it.summary().put("enabled", true).put("valid", true).put("bundled", true)) }
        return JSONObject().put("root", root.absolutePath).put("entries", rows)
    }

    fun validate(request: JSONObject): JSONObject = synchronized(LOCK) {
        val path = request.getString("path")
        file(path)
        val entry = parse(path.removeSuffix(DISABLED_SUFFIX), request.getString("text"))
        JSONObject().put("valid", true).put("entry", entry.summary())
    }

    fun manage(request: JSONObject): JSONObject = synchronized(LOCK) {
        val path = request.getString("path")
        val target = file(path)
        if (kind(path.removeSuffix(DISABLED_SUFFIX)) == null) DikcizNativeCommands.invalid("Only instruction files can be managed")
        val current = if (target.exists()) fileRevision(target) else ""
        if (request.getString("expectedRevision") != current) DikcizNativeCommands.failure("assistant_revision_conflict", "The file changed. Read it again before editing")
        if (request.getString("action") == "save" && request.opt("text") !is String) DikcizNativeCommands.invalid("save requires text")
        if (request.getString("action") == "setEnabled" && request.opt("enabled") !is Boolean) DikcizNativeCommands.invalid("setEnabled requires enabled")
        when (request.getString("action")) {
            "save" -> {
                val text = request.getString("text")
                val candidate = parse(path.removeSuffix(DISABLED_SUFFIX), text)
                val rows = inspect().getJSONArray("entries")
                var bytes = text.toByteArray(Charsets.UTF_8).size.toLong()
                var count = 1
                for (index in 0 until rows.length()) {
                    val row = rows.getJSONObject(index)
                    if (row.optBoolean("bundled") || row.getString("path") == path) continue
                    bytes += file(row.getString("path")).length()
                    count++
                    if (!path.endsWith(DISABLED_SUFFIX) && row.optBoolean("enabled") && row.optBoolean("valid") && row.getString("kind") == candidate.kind && row.getString("name") == candidate.name) {
                        DikcizNativeCommands.invalid("Duplicate assistant library identity")
                    }
                }
                if (bytes > MAXIMUM_LIBRARY_BYTES || count > MAXIMUM_ENTRIES) DikcizNativeCommands.failure("assistant_library_too_large", "Assistant library capacity exceeded")
                if (!target.parentFile!!.isDirectory && !target.parentFile!!.mkdirs()) throw java.io.IOException("Cannot create assistant directory")
                ordinary(target.parentFile!!)
                val atomic = AtomicFile(target)
                val output = atomic.startWrite()
                try { output.write(text.toByteArray(Charsets.UTF_8)); atomic.finishWrite(output) }
                catch (exception: Exception) { atomic.failWrite(output); throw exception }
                JSONObject().put("path", path).put("revision", revision(text)).put("state", "saved")
            }
            "setEnabled" -> {
                if (!target.exists()) DikcizNativeCommands.failure("assistant_file_missing", "Assistant library file does not exist")
                val enabled = request.getBoolean("enabled")
                val next = path.removeSuffix(DISABLED_SUFFIX) + if (enabled) "" else DISABLED_SUFFIX
                if (next == path) return@synchronized JSONObject().put("path", path).put("state", "unchanged").put("revision", current)
                if (enabled) {
                    val entry = parse(next, read(path))
                    val rows = inspect().getJSONArray("entries")
                    for (index in 0 until rows.length()) {
                        val row = rows.getJSONObject(index)
                        if (!row.optBoolean("bundled") && row.optBoolean("enabled") && row.optBoolean("valid") && row.optString("kind") == entry.kind && row.optString("name") == entry.name) DikcizNativeCommands.invalid("Duplicate assistant library identity")
                    }
                }
                val destination = file(next)
                if (destination.exists()) DikcizNativeCommands.failure("assistant_revision_conflict", "The destination already exists")
                if (!target.renameTo(destination)) throw java.io.IOException("Cannot change instruction enabled state")
                JSONObject().put("path", next).put("enabled", enabled).put("revision", current)
            }
            "delete" -> {
                if (!target.exists()) DikcizNativeCommands.failure("assistant_file_missing", "Assistant library file does not exist")
                if (!target.delete()) throw java.io.IOException("Cannot delete assistant instruction")
                JSONObject().put("path", path).put("state", "deleted").put("supportingFilesPreserved", true)
            }
            else -> DikcizNativeCommands.invalid("Choose save, setEnabled or delete")
        }
    }

    private fun requireStorageAccess() {
        if (!HomeConfigStore(context).hasSharedStorageAccess()) {
            DikcizNativeCommands.failure(DikcizFileCommands.ERROR_ACCESS_DENIED, "Grant shared-storage access to read assistant instructions")
        }
    }

    private fun ordinary(file: File) {
        if (file.absoluteFile != file.canonicalFile || !file.canonicalFile.toPath().startsWith(root.absoluteFile.toPath())) {
            DikcizNativeCommands.invalid("Assistant library must not contain symbolic links or escaped paths")
        }
    }

    private fun header(text: String): Pair<Map<String, String>, String> {
        val lines = text.removePrefix("\uFEFF").replace("\r\n", "\n").lines()
        if (lines.firstOrNull() != "---") return emptyMap<String, String>() to text
        val end = (1 until lines.size).firstOrNull { lines[it] == "---" } ?: DikcizNativeCommands.invalid("Unclosed assistant front matter")
        val values = linkedMapOf<String, String>()
        var index = 1
        while (index < end) {
            val line = lines[index++]
            if (line.isBlank() || line.startsWith('#')) continue
            if (line.first().isWhitespace() || ':' !in line) DikcizNativeCommands.invalid("Unsupported assistant front matter. Use scalar fields or indented text blocks.")
            val key = line.substringBefore(':').trim()
            var value = line.substringAfter(':').trim()
            if (!FIELD.matches(key) || values.containsKey(key)) DikcizNativeCommands.invalid("Invalid or duplicate assistant metadata field")
            if (value in setOf("|", "|-", ">", ">-", "")) {
                val continuation = mutableListOf<String>()
                while (index < end && (lines[index].isBlank() || lines[index].first().isWhitespace())) continuation.add(lines[index++].trimStart())
                value = continuation.joinToString(if (value.startsWith('>')) " " else "\n")
            } else value = scalar(value)
            values[key] = value
        }
        return values to lines.drop(end + 1).joinToString("\n")
    }

    private fun scalar(value: String): String {
        if (value.startsWith('"')) return try { JSONArray("[$value]").getString(0) } catch (exception: org.json.JSONException) { DikcizNativeCommands.invalid("Invalid quoted assistant metadata") }
        if (value.startsWith('\'')) {
            if (!value.endsWith('\'') || value.length < 2) DikcizNativeCommands.invalid("Invalid quoted assistant metadata")
            return value.substring(1, value.length - 1).replace("''", "'")
        }
        if (value.startsWith('&') || value.startsWith('*') || value.startsWith('!')) DikcizNativeCommands.invalid("YAML tags and anchors are unsupported")
        return value
    }

    companion object {
        const val TYPE = "assistantLibrary"
        const val ACTION_LOAD_SKILL = "loadSkill"
        private const val MAXIMUM_NAME = 64
        const val TYPE_MANAGE = "assistantLibraryManage"
        const val TYPE_VALIDATE = "assistantLibraryValidate"
        private val LOCK = Any()
        private const val DISABLED_SUFFIX = ".disabled"
        private const val BUILTIN_PREFIX = "@builtin/"
        private val BUILTIN_NAMES = listOf(
            "dikciz-write-skill", "dikciz-write-agent", "dikciz-write-rule", "dikciz-debug-automation",
            "dikciz-write-widget", "dikciz-write-script", "dikciz-write-app",
        )
        private fun revision(text: String): String = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
        const val DIRECTORY = "assistant"
        const val AGENT = "agent"
        private const val SKILL = "skill"
        private const val RULE = "rule"
        private const val MAXIMUM_PATH = 1024
        private const val MAXIMUM_RECOVERY_BYTES = 1048576
        private const val MAXIMUM_FILE_BYTES = 65536
        private const val MAXIMUM_LIBRARY_BYTES = 524288L
        private const val MAXIMUM_PROMPT_BYTES = 131072
        private const val MAXIMUM_DESCRIPTION = 1024
        private const val MAXIMUM_DEPTH = 12
        private const val MAXIMUM_FILES = 512
        private const val MAXIMUM_ENTRIES = 128
        private val NAME = Regex("[a-z0-9]+(?:-[a-z0-9]+)*")
        private val FIELD = Regex("[A-Za-z][A-Za-z0-9_-]*")
        private val TOOL = Regex("dikciz_[a-z0-9_]+")
        private val ROOT_RULES = setOf("AGENTS.md", "CLAUDE.md", "SOUL.md")
        private val RULE_ROOTS = listOf("rules", ".agents/rules", ".claude/rules")
        private val SKILL_ROOTS = listOf("skills", ".agents/skills", ".claude/skills", ".hermes/skills")
        private val AGENT_ROOTS = listOf("agents", ".agents/agents", ".claude/agents")
        private val UNSUPPORTED_FIELDS = setOf("hooks", "mcpServers", "permissionMode", "background", "isolation")

        fun list(value: String): Set<String> = value.removePrefix("[").removeSuffix("]").split(',', '\n')
            .map { it.trim().removePrefix("- ").trim('"', '\'') }.filter(String::isNotBlank).toSet()

        val DEFINITION = DikcizNativeCommands.Definition(TYPE, "dikciz_assistant_library",
            "Discover owner and bundled skills, agents and rules. list returns metadata. loadSkill uses an exact enabled skill name and returns its Markdown, directory and revision. read uses a relative path for exact UTF-8 files. Instructions reload between chat rounds and cannot raise tool permissions.",
            mapOf("action" to JSONObject().put("type", "string").put("enum", JSONArray(listOf("list", "inspect", "read", ACTION_LOAD_SKILL))),
                "name" to JSONObject().put("type", "string").put("maxLength", MAXIMUM_NAME).put("description", "Exact skill name. Required for loadSkill."),
                "path" to JSONObject().put("type", "string").put("maxLength", MAXIMUM_PATH)), setOf("action"))
        val DEFINITIONS = listOf(DEFINITION,
            DikcizNativeCommands.Definition(TYPE_VALIDATE, "dikciz_assistant_library_validate",
                "Validate a candidate UTF-8 skill, agent or rule without saving it. Supply a relative assistant path and full text. Validation does not grant permission or run instructions.",
                mapOf("path" to JSONObject().put("type", "string").put("maxLength", MAXIMUM_PATH), "text" to JSONObject().put("type", "string").put("maxLength", MAXIMUM_FILE_BYTES)), setOf("path", "text")),
            DikcizNativeCommands.Definition(TYPE_MANAGE, "dikciz_assistant_library_manage",
                "Atomically save, enable, disable or delete one assistant instruction. Requires expectedRevision from assistantLibrary read; empty string means create only. save requires text; setEnabled requires enabled. Disabling renames to .disabled. Delete preserves support files. Bundled instructions are immutable; copy to an owner path to customize. Rule and skill catalogs reload between model rounds; named agents reload on their next turn. Instructions cannot elevate permissions.",
                mapOf("action" to JSONObject().put("type", "string").put("enum", JSONArray(listOf("save", "setEnabled", "delete"))),
                    "path" to JSONObject().put("type", "string").put("maxLength", MAXIMUM_PATH),
                    "text" to JSONObject().put("type", "string").put("maxLength", MAXIMUM_FILE_BYTES),
                    "expectedRevision" to JSONObject().put("type", "string").put("maxLength", 64),
                    "enabled" to JSONObject().put("type", "boolean")), setOf("action", "path", "expectedRevision"), readOnly = false))
    }
}
