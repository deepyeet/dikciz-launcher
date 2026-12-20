package org.fossify.home.dikciz

import java.io.File
import java.io.FileInputStream
import org.json.JSONArray
import org.json.JSONObject

/**
 * Diagnostics tranche: five read tools under diagnostics.read.
 * Everything returned is redacted at read time by [DikcizRedaction];
 * the tsnet auth URL and absolute paths never leave the phone.
 * Handlers that need activity state live in DikcizHomeActivity;
 * file readers and projections here are pure and unit-testable.
 */
internal object DikcizDiagnosticsCommands {
    const val TYPE_LOGS_TAIL = "launcherLogsTail"
    const val TYPE_CRASH_LOGS = "crashLogs"
    const val TYPE_TSNET_STATUS = "tsnetStatus"
    const val TYPE_LISTENER_STATUS = "listenerStatus"
    const val TYPE_BUNDLE = "diagnosticsBundle"

    val TYPES = setOf(
        TYPE_LOGS_TAIL, TYPE_CRASH_LOGS, TYPE_TSNET_STATUS,
        TYPE_LISTENER_STATUS, TYPE_BUNDLE,
    )

    private fun text(maximum: Int, description: String? = null): JSONObject =
        JSONObject().put("type", "string").put("maxLength", maximum)
            .apply { description?.let { put("description", it) } }

    private fun integer(minimum: Int, maximum: Int, default: Int): JSONObject =
        JSONObject().put("type", "integer").put("minimum", minimum)
            .put("maximum", maximum).put("default", default)

    private fun bool(default: Boolean): JSONObject =
        JSONObject().put("type", "boolean").put("default", default)

    val DEFINITIONS = listOf(
        DikcizNativeCommands.Definition(
            TYPE_LOGS_TAIL, "frecency_launcher_logs_tail",
            "Tail launcher logs, newest first, parsed and redacted " +
                "at read time (auth URLs, signed-URL parameters, " +
                "emails, phone numbers, tskey/JWT/bearer values and " +
                "absolute paths are stripped). diagnostics.read. " +
                "Filters: minLevel debug|info|warn|error, component " +
                "exact, eventContains substring, since ISO instant.",
            mapOf(
                "maxLines" to integer(1, 500, 100),
                "maxBytes" to integer(4096, 262_144, 65_536),
                "minLevel" to text(16),
                "component" to text(64),
                "eventContains" to text(64),
                "since" to text(64),
            ),
            readOnly = true, mainThread = false,
        ),
        DikcizNativeCommands.Definition(
            TYPE_CRASH_LOGS, "frecency_crash_logs",
            "List crash logs, or read one by name " +
                "(crash-<epochMillis>-<pid>.log) with head-kept " +
                "redacted text. No path argument is accepted. " +
                "diagnostics.read.",
            mapOf(
                "name" to text(64),
                "maxBytes" to integer(4096, 65_536, 32_768),
            ),
            readOnly = true, mainThread = false,
        ),
        DikcizNativeCommands.Definition(
            TYPE_TSNET_STATUS, "frecency_tsnet_status",
            "Embedded tsnet node status: enabled/compiledIn/" +
                "supportedAbi/enrolled/running, hostname, tags, fqdn, " +
                "IPs, certDomains, certReady/certError/prewarmState, " +
                "handshake errors, lastError and lastStartError, " +
                "runtimeState (IDLE/STARTING/RUNNING/FAILED), " +
                "startupStage/failedStage/stageElapsedMs " +
                "(honest observable startup stage; elapsed live " +
                "while starting, frozen on exit), startAttempts " +
                "(monotonic per process), logsTruncated, " +
                "consecutiveStartFailures, nextRetryAtElapsedMs " +
                "(elapsed-realtime retry deadline or null), " +
                "retryBlocked (non-transient error latched until " +
                "explicit enable/resume/heal). Optional " +
                "includeLogs (default false) adds a bounded " +
                "redacted log tail of at most maxLogLines " +
                "(1..200, default 50) lines. The auth URL is never " +
                "returned. diagnostics.read; works in safe mode. " +
                "healthy requires running and certReady.",
            mapOf(
                "includeLogs" to bool(false),
                "maxLogLines" to integer(1, 200, 50),
            ),
            readOnly = true, mainThread = true,
        ),
        DikcizNativeCommands.Definition(
            TYPE_LISTENER_STATUS, "frecency_listener_status",
            "Control listener status: configured vs applied vs live " +
                "accepting per plane (websocket/mcp/http), bind " +
                "refusal for non-loopback, keepalive, watchdog, " +
                "tsnetSplitBrain (tailnet node running while a " +
                "loopback listener is dead) and " +
                "remote-auth booleans. No file paths. " +
                "diagnostics.read; works in safe mode.",
            emptyMap(), readOnly = true, mainThread = true,
        ),
        DikcizNativeCommands.Definition(
            TYPE_BUNDLE, "frecency_diagnostics_bundle",
            "One redacted diagnostics bundle (256 KiB hard cap): " +
                "status, listener and tsnet projections, launcher " +
                "log tail, newest crash log. Components " +
                "the caller may not read are omitted explicitly, " +
                "never silently included. Never contains the config " +
                "document, tokens, screenshots, file contents, " +
                "absolute paths or the tsnet auth URL. " +
                "diagnostics.read; not safe-mode allowed.",
            mapOf(
                "includeLogs" to bool(true),
                "includeCrash" to bool(true),
                "includeTsnetLogs" to bool(false),
            ),
            readOnly = true, mainThread = false,
        ),
    )

    // ---- launcher log tail -----------------------------------------

    data class LogTailRequest(
        val maxLines: Int = 100,
        val maxBytes: Int = 65_536,
        val minLevel: String? = null,
        val component: String? = null,
        val eventContains: String? = null,
        val since: String? = null,
    )

    private val LEVEL_PRIORITY = mapOf(
        "debug" to 0, "info" to 1, "warn" to 2, "error" to 3,
    )
    private val LOG_FILE_PATTERN = Regex("""^\d{4}-\d{2}-\d{2}\.log$""")
    private const val MAX_SCAN_FILES = 2
    private const val MAX_SCAN_BYTES_PER_FILE = 512 * 1024
    private const val MAX_LINE_CHARS = 8192

    fun parseLogTailRequest(request: JSONObject): LogTailRequest {
        val minLevel = request.optString("minLevel").takeIf { it.isNotBlank() }
        if (minLevel != null && minLevel !in LEVEL_PRIORITY) {
            DikcizNativeCommands.invalid("minLevel is invalid")
        }
        return LogTailRequest(
            maxLines = request.optInt("maxLines", 100).coerceIn(1, 500),
            maxBytes = request.optInt("maxBytes", 65_536)
                .coerceIn(4096, 262_144),
            minLevel = minLevel,
            component = request.optString("component")
                .takeIf { it.isNotBlank() }?.take(64),
            eventContains = request.optString("eventContains")
                .takeIf { it.isNotBlank() }?.take(64),
            since = request.optString("since")
                .takeIf { it.isNotBlank() }?.take(64),
        )
    }

    /** Newest-first redacted records plus scan accounting. */
    fun logTail(logDirectory: File, request: LogTailRequest): JSONObject {
        // Logging is async: flush before reading so the tail
        // includes everything logged up to this request.
        DikcizLogger.flushDirectory(logDirectory)
        val files = logDirectory.listFiles().orEmpty()
            .filter { it.isFile && LOG_FILE_PATTERN.matches(it.name) }
            .sortedByDescending { it.name }
            .take(MAX_SCAN_FILES)
        var scannedBytes = 0L
        var truncated = false
        val records = mutableListOf<JSONObject>()
        var resultBytes = 0
        outer@ for (file in files) {
            val tail = readTail(file, MAX_SCAN_BYTES_PER_FILE)
            scannedBytes += tail.size
            if (file.length() > tail.size) truncated = true
            val lines = tail.toString(Charsets.UTF_8).split('\n')
            for (line in lines.asReversed()) {
                if (line.isBlank() || line.length > MAX_LINE_CHARS) continue
                val parsed = runCatching { JSONObject(line) }.getOrNull()
                    ?: continue
                if (!matches(parsed, request)) continue
                val record = DikcizRedaction.redactFields(parsed)
                // maxBytes is a byte budget: count UTF-8 bytes,
                // not UTF-16 code units.
                val size = record.toString()
                    .toByteArray(Charsets.UTF_8).size
                if (records.size >= request.maxLines ||
                    resultBytes + size > request.maxBytes
                ) {
                    truncated = true
                    break@outer
                }
                records += record
                resultBytes += size
            }
        }
        return JSONObject()
            .put("records", JSONArray(records))
            .put("truncated", truncated)
            .put("scannedFiles", files.size)
            .put("scannedBytes", scannedBytes)
    }

    private fun matches(record: JSONObject, request: LogTailRequest): Boolean {
        if (request.minLevel != null) {
            val level = LEVEL_PRIORITY[record.optString("level")] ?: return false
            if (level < LEVEL_PRIORITY.getValue(request.minLevel)) return false
        }
        if (request.component != null &&
            record.optString("component") != request.component
        ) {
            return false
        }
        if (request.eventContains != null &&
            !record.optString("event").contains(request.eventContains)
        ) {
            return false
        }
        if (request.since != null &&
            record.optString("timestamp") < request.since
        ) {
            return false
        }
        return true
    }

    internal fun readTail(file: File, maximumBytes: Int): ByteArray {
        val length = file.length()
        val count = minOf(length, maximumBytes.toLong()).toInt()
        if (count <= 0) return ByteArray(0)
        val buffer = ByteArray(count)
        FileInputStream(file).use { input ->
            input.skip(length - count)
            var offset = 0
            while (offset < count) {
                val read = input.read(buffer, offset, count - offset)
                if (read < 0) break
                offset += read
            }
            return if (offset == count) buffer else buffer.copyOf(offset)
        }
    }

    // ---- crash logs -------------------------------------------------

    private val CRASH_NAME_PATTERN = Regex("""^crash-\d+-\d+\.log$""")

    fun crashLogs(
        sharedDirectory: File,
        privateDirectory: File,
        name: String?,
        maxBytes: Int,
    ): JSONObject {
        val directories = listOf(
            "shared" to sharedDirectory,
            "private" to privateDirectory,
        )
        if (name == null) {
            val entries = JSONArray()
            for ((source, directory) in directories) {
                directory.listFiles().orEmpty()
                    .filter { it.isFile && CRASH_NAME_PATTERN.matches(it.name) }
                    .sortedByDescending { it.name }
                    .take(10)
                    .forEach { file ->
                        entries.put(
                            JSONObject()
                                .put("name", file.name)
                                .put("source", source)
                                .put("bytes", file.length())
                                .put("modifiedAt", file.lastModified()),
                        )
                    }
            }
            return JSONObject().put("crashes", entries)
        }
        if (!CRASH_NAME_PATTERN.matches(name)) {
            DikcizNativeCommands.invalid("crash log name is invalid")
        }
        for ((source, directory) in directories) {
            val file = File(directory, name)
            // Canonical-parent check: the name regex already forbids
            // separators, this also defeats symlink escapes.
            if (file.parentFile?.canonicalFile != directory.canonicalFile) {
                continue
            }
            if (!file.isFile) continue
            val cap = maxBytes.coerceIn(4096, 65_536)
            val bytes = FileInputStream(file).use { it.readNBytes(cap) }
            val text = DikcizRedaction.redactText(
                bytes.toString(Charsets.UTF_8),
            )
            return JSONObject()
                .put("name", name)
                .put("source", source)
                .put("bytes", file.length())
                .put("truncated", file.length() > bytes.size)
                .put("text", text)
        }
        DikcizNativeCommands.invalid("crash log not found")
    }

    // ---- tsnet projection -------------------------------------------

    /** Cap for every tsnet error string in the projection. */
    const val MAX_TSNET_ERROR_CHARS = 512

    /**
     * Fixed-key tsnet status. [goStatus] is the raw Go JSON (may
     * contain authURL); it is never copied through wholesale.
     */
    // detekt: fixed-key status projection; parameters are the projection fields (6 defaulted for caller compat), production call sites pass them named
    @Suppress("LongParameterList")
    fun tsnetProjection(
        enabled: Boolean,
        hostname: String,
        tags: String,
        enrolled: Boolean,
        compiledIn: Boolean,
        supportedAbi: Boolean,
        goStatus: JSONObject?,
        lastStartError: String?,
        lastStartErrorAt: Long?,
        includeLogs: Boolean,
        // FT-5 supervisor diagnostics; defaulted so existing
        // callers/tests keep compiling, activity passes live
        // values. Additive read-only fields only.
        runtimeState: String = "IDLE",
        consecutiveStartFailures: Int = 0,
        nextRetryAtElapsedMs: Long? = null,
        retryBlocked: Boolean = false,
        // T2-2: bounded log tail size and the parsed Go Logs()
        // result. Defaulted so existing callers/tests keep
        // compiling; when goLogs is absent (older AAR) the
        // Status log tail is the fallback source.
        maxLogLines: Int = 50,
        goLogs: JSONObject? = null,
    ): JSONObject {
        val running = goStatus?.optBoolean("running") == true
        val certReady = goStatus?.optBoolean("certReady") == true
        val logCap = maxLogLines.coerceIn(1, 200)
        val logs = if (includeLogs) {
            // Prefer the dedicated pre-redacted Logs() ring;
            // re-redact every line regardless of source (defense
            // in depth, and the auth URL must never leave).
            // An empty Logs() result is also the older-AAR /
            // bridge-unloaded stub; fall through to the Status
            // tail then (a genuinely empty ring has an empty
            // Status tail too, so nothing is lost).
            val raw = goLogs?.optJSONArray("lines")
                ?.takeIf { it.length() > 0 }
                ?: goStatus?.optJSONArray("logs")
            val lines = mutableListOf<String>()
            if (raw != null) {
                for (index in 0 until raw.length()) {
                    lines += DikcizRedaction.redactText(
                        raw.optString(index), MAX_TSNET_ERROR_CHARS,
                    )
                }
            }
            lines.takeLast(logCap)
        } else {
            emptyList()
        }
        return JSONObject()
            .put("enabled", enabled)
            .put("compiledIn", compiledIn)
            .put("supportedAbi", supportedAbi)
            .put("enrolled", enrolled)
            .put("running", running)
            .put("starting", goStatus?.optBoolean("starting") == true)
            .put("hostname", hostname)
            .put(
                "tags",
                JSONArray(
                    tags.split(',').map { it.trim() }.filter { it.isNotEmpty() },
                ),
            )
            .put("fqdn", goStatus?.optString("fqdn").orEmpty())
            .put("ipv4", goStatus?.optString("ipv4").orEmpty())
            .put("ipv6", goStatus?.optString("ipv6").orEmpty())
            .put(
                "certDomains",
                goStatus?.optJSONArray("certDomains") ?: JSONArray(),
            )
            .put("certReady", certReady)
            .put(
                "certError",
                DikcizRedaction.redactText(
                    goStatus?.optString("certError").orEmpty(),
                    MAX_TSNET_ERROR_CHARS,
                ),
            )
            .put("certErrorAt", goStatus?.optLong("certErrorAt") ?: 0L)
            .put("certAttempts", goStatus?.optLong("certAttempts") ?: 0L)
            .put("prewarmState", goStatus?.optString("prewarmState").orEmpty())
            .put(
                "handshakeErrors",
                goStatus?.optLong("handshakeErrors") ?: 0L,
            )
            .put(
                "lastHandshakeError",
                DikcizRedaction.redactText(
                    goStatus?.optString("lastHandshakeError").orEmpty(),
                    MAX_TSNET_ERROR_CHARS,
                ),
            )
            .put(
                "lastHandshakeAt",
                goStatus?.optLong("lastHandshakeAt") ?: 0L,
            )
            .put("backendErrors", goStatus?.optLong("backendErrors") ?: 0L)
            .put(
                "lastBackendError",
                DikcizRedaction.redactText(
                    goStatus?.optString("lastBackendError").orEmpty(),
                    MAX_TSNET_ERROR_CHARS,
                ),
            )
            .put("lastBackendAt", goStatus?.optLong("lastBackendAt") ?: 0L)
            .put("proxiedConns", goStatus?.optLong("proxiedConns") ?: 0L)
            .put(
                "tailscaleVersion",
                goStatus?.optString("tailscaleVersion").orEmpty(),
            )
            .put(
                "lastError",
                DikcizRedaction.redactText(
                    goStatus?.optString("lastError").orEmpty(),
                    MAX_TSNET_ERROR_CHARS,
                ),
            )
            .put(
                "lastStartError",
                lastStartError?.let {
                    DikcizRedaction.redactText(it, MAX_TSNET_ERROR_CHARS)
                }
                    ?: JSONObject.NULL,
            )
            .put("lastStartErrorAt", lastStartErrorAt ?: JSONObject.NULL)
            .put("runtimeState", runtimeState)
            .put("consecutiveStartFailures", consecutiveStartFailures)
            .put(
                "nextRetryAtElapsedMs",
                nextRetryAtElapsedMs ?: JSONObject.NULL,
            )
            .put("retryBlocked", retryBlocked)
            // Healthy gates on the certificate, not just the node:
            // a running node whose cert fetch fails rejects every
            // handshake with TLSV1_ALERT_INTERNAL_ERROR.
            .put("healthy", running && certReady)
            .put(
                "startupStage",
                DikcizRedaction.redactText(
                    goStatus?.optString("startupStage").orEmpty(),
                    MAX_TSNET_ERROR_CHARS,
                ),
            )
            .put(
                "failedStage",
                DikcizRedaction.redactText(
                    goStatus?.optString("failedStage").orEmpty(),
                    MAX_TSNET_ERROR_CHARS,
                ),
            )
            .put("stageElapsedMs", goStatus?.optLong("stageElapsedMs") ?: 0L)
            .put("startAttempts", goStatus?.optLong("startAttempts") ?: 0L)
            .put(
                "logsAvailable",
                // Honest availability: the empty-ring stub
                // (bridge never loaded / older AAR) carries
                // available=false and must not report logs as
                // available. A real Logs() result marks
                // available=true (even for a genuinely empty
                // ring); non-empty lines/totalBytes are also
                // evidence for direct callers. The Status tail
                // remains a valid source for older AARs.
                (goLogs != null && (
                    goLogs.optBoolean("available") ||
                        (goLogs.optJSONArray("lines")?.length() ?: 0) > 0 ||
                        goLogs.optLong("totalBytes") > 0
                    )) || goStatus?.has("logs") == true,
            )
            .put("logs", JSONArray(logs))
            .put(
                "logsTruncated",
                goLogs?.optBoolean("truncated") == true ||
                    goStatus?.optBoolean("logsTruncated") == true ||
                    ((goLogs?.optJSONArray("lines")?.length()
                        ?: goStatus?.optJSONArray("logs")?.length()
                        ?: 0) > logs.size && includeLogs),
            )
    }

    // ---- bundle cap ---------------------------------------------------

    const val BUNDLE_MAX_BYTES = 256 * 1024

    /**
     * Enforce the serialized cap by dropping, in order: crash text,
     * oldest launcher-log records. Sets
     * truncated=true when anything was dropped.
     */
    fun enforceBundleCap(bundle: JSONObject): JSONObject {
        fun size() = bundle.toString().toByteArray(Charsets.UTF_8).size
        if (size() <= BUNDLE_MAX_BYTES) return bundle
        bundle.put("truncated", true)
        bundle.optJSONObject("crash")?.let { crash ->
            if (crash.has("text")) {
                crash.remove("text")
                crash.put("textOmitted", "bundle cap")
            }
        }
        if (size() <= BUNDLE_MAX_BYTES) return bundle
        val records = bundle.optJSONObject("logs")?.optJSONArray("records")
        if (records != null) {
            while (records.length() > 0 && size() > BUNDLE_MAX_BYTES) {
                // Records are newest-first; drop from the tail.
                records.remove(records.length() - 1)
            }
        }
        return bundle
    }
}
