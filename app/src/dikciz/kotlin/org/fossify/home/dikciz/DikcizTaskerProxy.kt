package org.fossify.home.dikciz

import android.content.Context
import android.util.AtomicFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.StringWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node

/**
 * Read-only proxy to the vendored tasker-mcp project running inside
 * Tasker (tranche T-B; plan frecency-tasker-mcp-perf-plan.md 1.3,
 * audit tasker-mcp-vendor-audit.md).
 *
 * Transport is plain HTTP to a hardcoded 127.0.0.1:1821. There is
 * deliberately no URL/host/port configuration anywhere in the MCP
 * surface: an override would be an SSRF footgun. "127.0.0.1" is
 * dialled literally, never "localhost" (which may resolve ::1; the
 * dispatcher's loopback check reads the IPv4 caller variable).
 *
 * Honest limits, stated in status/docs/UI rather than hidden:
 * - Tasker's HTTP server binds all interfaces; loopback-only is
 *   enforced by the vendored dispatcher (403 before token check),
 *   not by the socket. The LAN can reach the port and get 403.
 * - The Frecency Tasker gate stops Frecency calling this proxy. It
 *   does not close the Tasker listener; disabling the
 *   "TaskerMCP HTTP" profile in Tasker does that.
 * - The vendored asset is read-only phone-side: mutating routes
 *   answer 405 in the dispatcher, so a leaked token cannot write
 *   config or run tasks through the proxy in this tranche. It can
 *   still read the full Tasker configuration.
 * - Every /backup makes Tasker write the full configuration to
 *   /sdcard/Tasker/configs/user/tasker-mcp-live.xml in shared
 *   storage. After each read Frecency attempts to delete that file
 *   and reports the outcome; deletion needs all-files access and
 *   can fail, in which case the plaintext file remains.
 *
 * Token pairing (audit redesign of plan 1.3): the owner runs
 * TaskerMCP.Setup in Tasker, pastes the flashed token into Bridges
 * settings (phone-only), and Frecency immediately calls
 * /token/rotate and stores only the rotated token, in private
 * storage. The flashed/clipboard token is then dead. The stored
 * token is never returned by any MCP tool, never audited, and is
 * redacted from every XML document before storage or return.
 */
internal object DikcizTaskerProxy {
    const val HOST = "127.0.0.1"
    const val PORT = 1821
    const val EXPECTED_PROJECT_VERSION = "1-frecency-ro1"
    const val ASSET_PATH = "tasker/TaskerMCP.prj.xml"
    const val SHARED_BACKUP_PATH =
        "/sdcard/Tasker/configs/user/tasker-mcp-live.xml"

    private const val TOKEN_FILE = "control/tasker-proxy.json"
    private const val EXPORT_DIR = "tasker-exports"
    private const val MAX_EXPORTS_KEPT = 10
    const val MAX_BACKUP_BYTES = 8 * 1024 * 1024
    private const val MAX_SMALL_RESPONSE_BYTES = 256 * 1024
    const val MAX_INLINE_XML_BYTES = 1024 * 1024
    private const val MAX_XML_NODES = 200_000
    private const val MAX_XML_DEPTH = 64
    private const val CONNECT_TIMEOUT_MS = 1_000
    private const val READ_TIMEOUT_MS = 10_000
    private const val PROBE_CACHE_MS = 30_000L
    private val TOKEN_FORMAT = Regex("[0-9a-f]{64}")

    /** One HTTP exchange with the Tasker project. Test seam. */
    internal data class Response(val status: Int, val body: ByteArray) {
        fun text(): String = body.toString(Charsets.UTF_8)
    }

    internal fun interface Transport {
        fun request(
            method: String,
            path: String,
            token: String,
            maxBytes: Int,
        ): Response
    }

    /**
     * Raw-socket HTTP/1.1 client: no redirects, no proxy, no DNS
     * (literal loopback), bounded response, short timeouts.
     * Host/port are constructor parameters only so unit tests can
     * point it at a fake loopback server; production uses the
     * hardcoded constants and nothing in the MCP surface can
     * change them.
     */
    internal class SocketTransport(
        private val host: String = HOST,
        private val port: Int = PORT,
        private val connectTimeoutMs: Int = CONNECT_TIMEOUT_MS,
        private val readTimeoutMs: Int = READ_TIMEOUT_MS,
    ) : Transport {
        override fun request(
            method: String,
            path: String,
            token: String,
            maxBytes: Int,
        ): Response {
            val socket = Socket()
            try {
                socket.connect(
                    InetSocketAddress(host, port), connectTimeoutMs,
                )
                socket.soTimeout = readTimeoutMs
                val head = buildString {
                    append(method).append(' ').append(path)
                    append(" HTTP/1.1\r\n")
                    append("Host: ").append(host).append(':')
                    append(port).append("\r\n")
                    append("Authorization: Bearer ").append(token)
                    append("\r\n")
                    append("Content-Length: 0\r\n")
                    append("Connection: close\r\n\r\n")
                }
                socket.getOutputStream().apply {
                    write(head.toByteArray(Charsets.US_ASCII))
                    flush()
                }
                val input = socket.getInputStream()
                val raw = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    raw.write(buffer, 0, read)
                    if (raw.size() > maxBytes + MAX_HEADER_BYTES) {
                        throw ProxyException(
                            "tasker_proxy_too_large",
                            "Tasker proxy response exceeds " +
                                "$maxBytes bytes",
                        )
                    }
                }
                return parseHttpResponse(raw.toByteArray(), maxBytes)
            } catch (exception: ProxyException) {
                throw exception
            } catch (exception: Exception) {
                throw ProxyException(
                    "tasker_proxy_down",
                    "Tasker proxy at $HOST:$PORT is unreachable " +
                        "(${exception.javaClass.simpleName}). Import " +
                        "the vendored TaskerMCP project, enable the " +
                        "TaskerMCP HTTP profile and pair the token " +
                        "in Bridges settings.",
                )
            } finally {
                runCatching { socket.close() }
            }
        }

        private companion object {
            const val MAX_HEADER_BYTES = 64 * 1024
        }
    }

    internal class ProxyException(
        val code: String,
        message: String,
    ) : IllegalStateException(message)

    /** Parse a raw HTTP response; pure, unit-tested. */
    internal fun parseHttpResponse(
        raw: ByteArray,
        maxBytes: Int,
    ): Response {
        val separator = indexOfHeaderEnd(raw)
        if (separator < 0) {
            throw ProxyException(
                "tasker_proxy_error",
                "Tasker proxy returned a malformed HTTP response",
            )
        }
        val head = raw.copyOfRange(0, separator)
            .toString(Charsets.US_ASCII)
        val statusLine = head.lineSequence().firstOrNull().orEmpty()
        val status = statusLine.split(' ').getOrNull(1)
            ?.toIntOrNull() ?: throw ProxyException(
            "tasker_proxy_error",
            "Tasker proxy returned a malformed status line",
        )
        var body = raw.copyOfRange(separator + 4, raw.size)
        val headers = head.lineSequence().drop(1).mapNotNull { line ->
            val colon = line.indexOf(':')
            if (colon <= 0) {
                null
            } else {
                line.substring(0, colon).trim().lowercase() to
                    line.substring(colon + 1).trim()
            }
        }.toMap()
        if (headers["transfer-encoding"]
                ?.contains("chunked", ignoreCase = true) == true
        ) {
            body = decodeChunked(body)
        }
        if (body.size > maxBytes) {
            throw ProxyException(
                "tasker_proxy_too_large",
                "Tasker proxy response exceeds $maxBytes bytes",
            )
        }
        return Response(status, body)
    }

    private fun indexOfHeaderEnd(raw: ByteArray): Int {
        for (index in 0 until raw.size - 3) {
            if (raw[index] == '\r'.code.toByte() &&
                raw[index + 1] == '\n'.code.toByte() &&
                raw[index + 2] == '\r'.code.toByte() &&
                raw[index + 3] == '\n'.code.toByte()
            ) {
                return index
            }
        }
        return -1
    }

    private fun decodeChunked(body: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        var position = 0
        while (position < body.size) {
            val lineEnd = indexOfCrlf(body, position)
            if (lineEnd < 0) break
            val sizeText = body.copyOfRange(position, lineEnd)
                .toString(Charsets.US_ASCII)
                .substringBefore(';').trim()
            val size = sizeText.toIntOrNull(16) ?: break
            if (size == 0) break
            val start = lineEnd + 2
            val end = minOf(start + size, body.size)
            out.write(body, start, end - start)
            position = end + 2
        }
        return out.toByteArray()
    }

    private fun indexOfCrlf(body: ByteArray, from: Int): Int {
        for (index in from until body.size - 1) {
            if (body[index] == '\r'.code.toByte() &&
                body[index + 1] == '\n'.code.toByte()
            ) {
                return index
            }
        }
        return -1
    }

    // ---- token storage (private, phone-only pairing) ---------------

    @Volatile private var attachedContext: Context? = null
    private val lock = Any()

    fun attach(context: Context) {
        attachedContext = context.applicationContext
    }

    private fun tokenFile(): File? = attachedContext?.let {
        File(it.filesDir, TOKEN_FILE)
    }

    /** Unit-test token store; never set in production. */
    @Volatile internal var testToken: String? = null
    @Volatile internal var useTestTokenStore: Boolean = false

    internal fun storedToken(): String? {
        if (useTestTokenStore) return testToken
        val file = tokenFile() ?: return null
        if (!file.isFile) return null
        return runCatching {
            val document = JSONObject(
                file.readText(Charsets.UTF_8),
            )
            document.optString("token").takeIf {
                TOKEN_FORMAT.matches(it)
            }
        }.getOrNull()
    }

    fun isConfigured(): Boolean = storedToken() != null

    private fun storeToken(token: String) {
        if (useTestTokenStore) {
            testToken = token
            cachedProbe = null
            return
        }
        val file = tokenFile() ?: throw ProxyException(
            "tasker_proxy_error", "proxy storage is not attached",
        )
        require(TOKEN_FORMAT.matches(token)) { "bad token format" }
        file.parentFile?.mkdirs()
        val atomic = AtomicFile(file)
        val stream = atomic.startWrite()
        try {
            stream.write(
                JSONObject().put("token", token)
                    .put("pairedAt", System.currentTimeMillis())
                    .toString().toByteArray(Charsets.UTF_8),
            )
            atomic.finishWrite(stream)
        } catch (exception: Exception) {
            atomic.failWrite(stream)
            throw exception
        }
        cachedProbe = null
    }

    /**
     * Phone-only pairing: rotate the Setup-flashed token away and
     * store only the rotated one. If the rotate response is lost
     * the pair is desynced; recovery is re-running Setup in Tasker
     * and pairing again. Returns a plain result line for the UI;
     * never returns a token.
     */
    fun pair(
        initialToken: String,
        transport: Transport = SocketTransport(),
    ): String {
        val initial = initialToken.trim().lowercase()
        if (!TOKEN_FORMAT.matches(initial)) {
            throw ProxyException(
                "tasker_proxy_error",
                "That is not a TaskerMCP token (64 hex characters " +
                    "from running TaskerMCP.Setup in Tasker).",
            )
        }
        val rotated = rotateWith(initial, transport)
        storeToken(rotated)
        return "Paired. The token Setup showed is now dead; " +
            "Frecency stored only the rotated token."
    }

    /** Phone-only rotation of the stored token. */
    fun rotate(
        transport: Transport = SocketTransport(),
    ): String {
        val current = storedToken() ?: throw ProxyException(
            "tasker_proxy_not_configured",
            "No proxy token is stored; pair first in Bridges " +
                "settings.",
        )
        storeToken(rotateWith(current, transport))
        return "Proxy token rotated; the previous token is invalid " +
            "immediately."
    }

    private fun rotateWith(
        token: String,
        transport: Transport,
    ): String {
        val response = transport.request(
            "POST", "/token/rotate", token,
            MAX_SMALL_RESPONSE_BYTES,
        )
        requireOk(response, "token rotation")
        val rotated = runCatching {
            JSONObject(response.text()).optString("token")
        }.getOrNull().orEmpty()
        if (!TOKEN_FORMAT.matches(rotated)) {
            throw ProxyException(
                "tasker_proxy_error",
                "Token rotation response carried no valid token. " +
                    "Pairing may be desynced: re-run " +
                    "TaskerMCP.Setup in Tasker and pair again.",
            )
        }
        return rotated
    }

    /**
     * Phone-only forget. This deletes Frecency's copy only; the
     * token inside Tasker stays valid until Setup is re-run, and
     * the listener stays open until its profile is disabled.
     */
    fun forget(): String {
        if (useTestTokenStore) testToken = null
        tokenFile()?.let { AtomicFile(it).delete() }
        cachedProbe = null
        return "Stored proxy token deleted. The token inside " +
            "Tasker is still valid until you re-run " +
            "TaskerMCP.Setup there, and the port stays open " +
            "until the TaskerMCP HTTP profile is disabled."
    }

    // ---- probe / status ---------------------------------------------

    internal data class Probe(
        val state: String,
        val projectVersion: String?,
        val taskerVersion: String?,
        val at: Long,
        val detail: String,
    )

    @Volatile private var cachedProbe: Probe? = null

    /** Last probe without touching the socket (chrome render). */
    fun cachedProbe(): Probe? = cachedProbe

    internal fun resetProbeForTest() {
        cachedProbe = null
    }

    /**
     * Authenticated /ping, cached 30s. Only called from
     * taskerStatus and Bridges settings, never from chrome render.
     */
    fun probe(
        force: Boolean = false,
        transport: Transport = SocketTransport(),
        now: Long = System.currentTimeMillis(),
    ): Probe {
        val token = storedToken() ?: return Probe(
            "not_configured", null, null, now,
            "No proxy token stored. Export the vendored " +
                "TaskerMCP project from Bridges settings, import " +
                "it in Tasker (replace any existing TaskerMCP " +
                "project or other 1821 listener, do not " +
                "duplicate), enable the TaskerMCP HTTP profile, " +
                "run TaskerMCP.Setup, then pair the token here.",
        ).also { cachedProbe = it }
        cachedProbe?.let {
            if (!force && now - it.at < PROBE_CACHE_MS) return it
        }
        val probe = try {
            val response = transport.request(
                "GET", "/ping", token, MAX_SMALL_RESPONSE_BYTES,
            )
            when (response.status) {
                200 -> {
                    val document = runCatching {
                        JSONObject(response.text())
                    }.getOrNull()
                    val version = document
                        ?.optString("project")?.ifEmpty { null }
                    Probe(
                        "up", version,
                        document?.optString("tasker")
                            ?.ifEmpty { null },
                        now,
                        if (version == EXPECTED_PROJECT_VERSION) {
                            "Vendored read-only asset answering on " +
                                "loopback."
                        } else {
                            "Proxy answering but project version " +
                                "is ${version ?: "unknown"}, not " +
                                "$EXPECTED_PROJECT_VERSION: a " +
                                "stock upstream import is not " +
                                "read-only and has the " +
                                "AllowRemote bypass. Replace it " +
                                "with the vendored asset."
                        },
                    )
                }
                401 -> Probe(
                    "unauthorized", null, null, now,
                    "Stored token rejected (401). Re-run " +
                        "TaskerMCP.Setup in Tasker and pair again.",
                )
                503 -> Probe(
                    "not_configured", null, null, now,
                    "TaskerMCP token is not set inside Tasker " +
                        "(503). Run TaskerMCP.Setup there, then " +
                        "pair.",
                )
                else -> Probe(
                    "error", null, null, now,
                    "Proxy /ping answered HTTP ${response.status}.",
                )
            }
        } catch (exception: ProxyException) {
            Probe(
                if (exception.code == "tasker_proxy_down") {
                    "down"
                } else {
                    "error"
                },
                null, null, now,
                exception.message ?: "proxy probe failed",
            )
        }
        cachedProbe = probe
        return probe
    }

    fun statusJson(probe: Probe): JSONObject = JSONObject()
        .put("state", probe.state)
        .put("port", PORT)
        .put("host", HOST)
        .put(
            "projectVersion",
            probe.projectVersion ?: JSONObject.NULL,
        )
        .put(
            "expectedProjectVersion", EXPECTED_PROJECT_VERSION,
        )
        .put("readOnlyAsset", true)
        .put("configured", isConfigured())
        .put("probedAt", probe.at)
        .put("detail", probe.detail)
        .put(
            "listenerNote",
            "Tasker's HTTP socket binds all interfaces; " +
                "loopback-only is enforced by the vendored " +
                "dispatcher (LAN callers get 403). Turning the " +
                "Frecency Tasker gate off stops Frecency calling " +
                "the proxy; it does not close the port. Disable " +
                "the TaskerMCP HTTP profile in Tasker to close it.",
        )

    // ---- read tools ---------------------------------------------------

    private fun requireToken(): String = storedToken()
        ?: throw ProxyException(
            "tasker_proxy_not_configured",
            "No Tasker proxy token is stored. Pair in Bridges " +
                "settings (export project, import in Tasker, run " +
                "TaskerMCP.Setup, paste token).",
        )

    private fun requireOk(response: Response, what: String) {
        when (response.status) {
            200 -> Unit
            401 -> throw ProxyException(
                "tasker_proxy_unauthorized",
                "Tasker proxy rejected the stored token (401) " +
                    "during $what. Re-run TaskerMCP.Setup in " +
                    "Tasker and pair again in Bridges settings.",
            )
            403 -> throw ProxyException(
                "tasker_proxy_error",
                "Tasker proxy refused a loopback caller (403) " +
                    "during $what; the imported project is not " +
                    "the vendored asset or its dispatcher changed.",
            )
            503 -> throw ProxyException(
                "tasker_proxy_not_configured",
                "TaskerMCP token is not set inside Tasker (503) " +
                    "during $what. Run TaskerMCP.Setup there, " +
                    "then pair.",
            )
            else -> throw ProxyException(
                "tasker_proxy_error",
                "Tasker proxy answered HTTP ${response.status} " +
                    "during $what.",
            )
        }
    }

    internal data class Backup(
        val document: Document,
        val redactedXml: String,
        val sharedFileOutcome: String,
        val bytes: Int,
    )

    /**
     * Fetch /backup, redact, and attempt to delete the plaintext
     * shared-storage file Tasker just wrote. Serialized so two
     * reads cannot race the delete.
     */
    internal fun fetchBackup(
        transport: Transport = SocketTransport(),
        sharedFile: File = File(SHARED_BACKUP_PATH),
    ): Backup = synchronized(lock) {
        val token = requireToken()
        val response = transport.request(
            "GET", "/backup", token, MAX_BACKUP_BYTES,
        )
        requireOk(response, "backup read")
        val sharedOutcome = deleteSharedBackup(sharedFile)
        val xml = response.text()
        val document = parseTaskerXml(xml)
        redact(document, token)
        val redacted = serialize(document)
            .replace(token, "[redacted]")
        Backup(
            document, redacted, sharedOutcome,
            redacted.toByteArray(Charsets.UTF_8).size,
        )
    }

    internal fun deleteSharedBackup(file: File): String = when {
        !file.exists() -> "absent"
        runCatching { file.delete() }.getOrDefault(false) &&
            !file.exists() -> "deleted"
        else -> "present_undeletable"
    }

    private fun sharedFileNote(outcome: String): String = when (outcome) {
        "deleted" ->
            "Tasker wrote the full configuration to " +
                "$SHARED_BACKUP_PATH in shared storage; " +
                "Frecency deleted it after reading."
        "absent" ->
            "No shared-storage backup file was present after " +
                "the read."
        else ->
            "WARNING: the full Tasker configuration remains in " +
                "plaintext at $SHARED_BACKUP_PATH in shared " +
                "storage; Frecency could not delete it (needs " +
                "all-files access). Delete it by hand."
    }

    internal data class Entity(
        val kind: String,
        val id: String?,
        val name: String?,
        val element: Element,
    )

    internal fun entities(document: Document): List<Entity> {
        val root = document.documentElement
        val result = mutableListOf<Entity>()
        val kinds = mapOf(
            "Project" to "project", "Profile" to "profile",
            "Task" to "task", "Scene" to "scene",
        )
        var child = root.firstChild
        while (child != null) {
            if (child is Element && child.tagName in kinds) {
                result += Entity(
                    kind = kinds.getValue(child.tagName),
                    id = childText(child, "id"),
                    name = childText(child, "nme")
                        ?: childText(child, "name"),
                    element = child,
                )
            }
            child = child.nextSibling
        }
        return result
    }

    internal fun globalNames(document: Document): List<String> {
        val names = mutableListOf<String>()
        val variables = document.getElementsByTagName("Variable")
        for (index in 0 until variables.length) {
            val element = variables.item(index) as? Element
                ?: continue
            val name = childText(element, "nme")
                ?: childText(element, "name") ?: continue
            names += name.removePrefix("%")
        }
        return names.sorted()
    }

    private fun childText(element: Element, tag: String): String? {
        var child = element.firstChild
        while (child != null) {
            if (child is Element && child.tagName == tag) {
                return child.textContent?.trim()?.ifEmpty { null }
            }
            child = child.nextSibling
        }
        return null
    }

    fun list(
        kindFilter: String?,
        transport: Transport = SocketTransport(),
    ): JSONObject {
        val backup = fetchBackup(transport)
        val all = entities(backup.document)
        val selected = if (kindFilter == null) {
            all
        } else {
            all.filter { it.kind == kindFilter }
        }
        fun array(kind: String): JSONArray {
            val array = JSONArray()
            selected.filter { it.kind == kind }.forEach { entity ->
                array.put(
                    JSONObject()
                        .put("kind", entity.kind)
                        .put("id", entity.id ?: JSONObject.NULL)
                        .put(
                            "name",
                            entity.name ?: JSONObject.NULL,
                        ),
                )
            }
            return array
        }
        return JSONObject()
            .put("outcome", "ok")
            .put("projects", array("project"))
            .put("profiles", array("profile"))
            .put("tasks", array("task"))
            .put("scenes", array("scene"))
            .put(
                "globals",
                JSONArray(globalNames(backup.document)),
            )
            .put(
                "counts",
                JSONObject()
                    .put(
                        "projects",
                        all.count { it.kind == "project" },
                    )
                    .put(
                        "profiles",
                        all.count { it.kind == "profile" },
                    )
                    .put("tasks", all.count { it.kind == "task" })
                    .put(
                        "scenes",
                        all.count { it.kind == "scene" },
                    ),
            )
            .put("backupBytes", backup.bytes)
            .put("sharedBackupFile", backup.sharedFileOutcome)
            .put("detail", sharedFileNote(backup.sharedFileOutcome))
    }

    fun get(
        kind: String,
        name: String?,
        id: String?,
        includeXml: Boolean,
        maxXmlBytes: Int,
        transport: Transport = SocketTransport(),
    ): JSONObject {
        val backup = fetchBackup(transport)
        val matches = entities(backup.document).filter { entity ->
            entity.kind == kind &&
                (name == null || entity.name == name) &&
                (id == null || entity.id == id)
        }
        if (matches.isEmpty()) {
            throw ProxyException(
                "tasker_entity_not_found",
                "No Tasker $kind " +
                    (name?.let { "named \"$it\"" }
                        ?: "with id $id") +
                    " in the current configuration.",
            )
        }
        if (matches.size > 1) {
            throw ProxyException(
                "tasker_entity_ambiguous",
                "${matches.size} Tasker ${kind}s match; " +
                    "disambiguate by id: " +
                    matches.mapNotNull { it.id }.joinToString(),
            )
        }
        val entity = matches.single()
        val xml = serialize(entity.element)
        val xmlBytes = xml.toByteArray(Charsets.UTF_8).size
        val capped = minOf(maxXmlBytes, MAX_INLINE_XML_BYTES)
        val result = JSONObject()
            .put("outcome", "ok")
            .put("kind", entity.kind)
            .put("id", entity.id ?: JSONObject.NULL)
            .put("name", entity.name ?: JSONObject.NULL)
            .put("xmlBytes", xmlBytes)
            .put(
                "actionCount",
                entity.element
                    .getElementsByTagName("Action").length,
            )
            .put("sharedBackupFile", backup.sharedFileOutcome)
            .put("detail", sharedFileNote(backup.sharedFileOutcome))
        if (includeXml && xmlBytes <= capped) {
            result.put("xml", xml)
        } else if (includeXml) {
            result.put("xml", JSONObject.NULL)
                .put(
                    "xmlOmitted",
                    "Entity XML is $xmlBytes bytes, over the " +
                        "$capped byte inline cap; use " +
                        "taskerExport for the full snapshot.",
                )
        }
        return result
    }

    /**
     * Full-config snapshot to Frecency private storage. Returns
     * path + sha256 + size, never inline XML. Keeps the last
     * [MAX_EXPORTS_KEPT]; filenames carry no entity names.
     */
    fun export(
        transport: Transport = SocketTransport(),
        exportDir: File? = attachedContext?.let {
            File(it.filesDir, EXPORT_DIR)
        },
    ): JSONObject {
        val backup = fetchBackup(transport)
        val dir = exportDir ?: throw ProxyException(
            "tasker_proxy_error", "export storage is not attached",
        )
        dir.mkdirs()
        val bytes = backup.redactedXml.toByteArray(Charsets.UTF_8)
        val stamp = System.currentTimeMillis()
        var file = File(dir, "tasker-export-$stamp.xml")
        var suffix = 1
        while (file.exists()) {
            file = File(dir, "tasker-export-$stamp-${suffix++}.xml")
        }
        file.writeBytes(bytes)
        pruneExports(dir)
        val counts = entities(backup.document)
            .groupingBy { it.kind }.eachCount()
        return JSONObject()
            .put("outcome", "ok")
            .put("path", file.absolutePath)
            .put("sha256", sha256Hex(bytes))
            .put("bytes", bytes.size)
            .put(
                "counts",
                JSONObject()
                    .put("projects", counts["project"] ?: 0)
                    .put("profiles", counts["profile"] ?: 0)
                    .put("tasks", counts["task"] ?: 0)
                    .put("scenes", counts["scene"] ?: 0),
            )
            .put("redacted", true)
            .put("sharedBackupFile", backup.sharedFileOutcome)
            .put("detail", sharedFileNote(backup.sharedFileOutcome))
    }

    private fun pruneExports(dir: File) {
        val files = dir.listFiles { file ->
            file.isFile && file.name.startsWith("tasker-export-") &&
                file.name.endsWith(".xml")
        }?.sortedByDescending { it.lastModified() }.orEmpty()
        files.drop(MAX_EXPORTS_KEPT).forEach {
            runCatching { it.delete() }
        }
    }

    internal fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    // ---- strict XML ---------------------------------------------------

    /**
     * Strict TaskerData parse: DOCTYPE and entities rejected
     * outright (Tasker's own parser behaviour is unknown, so
     * nothing with a DTD is accepted or forwarded), external
     * entities off, size/depth/node caps, single TaskerData root.
     */
    internal fun parseTaskerXml(xml: String): Document {
        if (xml.toByteArray(Charsets.UTF_8).size >
            MAX_BACKUP_BYTES
        ) {
            throw ProxyException(
                "tasker_proxy_too_large",
                "Tasker configuration exceeds $MAX_BACKUP_BYTES " +
                    "bytes",
            )
        }
        if (xml.contains("<!DOCTYPE") || xml.contains("<!ENTITY")) {
            throw ProxyException(
                "tasker_proxy_bad_xml",
                "Tasker configuration contains a DOCTYPE/entity " +
                    "declaration; refused.",
            )
        }
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isExpandEntityReferences = false
            runCatching {
                setFeature(
                    "http://apache.org/xml/features/" +
                        "disallow-doctype-decl", true,
                )
            }
            runCatching {
                setFeature(
                    "http://xml.org/sax/features/" +
                        "external-general-entities", false,
                )
            }
            runCatching {
                setFeature(
                    "http://xml.org/sax/features/" +
                        "external-parameter-entities", false,
                )
            }
            runCatching {
                setAttribute(
                    "http://javax.xml.XMLConstants/property/accessExternalDTD", "",
                )
            }
            runCatching {
                setAttribute(
                    "http://javax.xml.XMLConstants/property/accessExternalSchema", "",
                )
            }
        }
        val document = try {
            factory.newDocumentBuilder().parse(
                xml.byteInputStream(Charsets.UTF_8),
            )
        } catch (exception: Exception) {
            throw ProxyException(
                "tasker_proxy_bad_xml",
                "Tasker configuration is not well-formed XML " +
                    "(${exception.javaClass.simpleName}).",
            )
        }
        if (document.documentElement?.tagName != "TaskerData") {
            throw ProxyException(
                "tasker_proxy_bad_xml",
                "Tasker configuration root is not TaskerData.",
            )
        }
        checkXmlLimits(document.documentElement, 1, intArrayOf(0))
        return document
    }

    private fun checkXmlLimits(
        node: Node,
        depth: Int,
        counter: IntArray,
    ) {
        if (depth > MAX_XML_DEPTH) {
            throw ProxyException(
                "tasker_proxy_bad_xml",
                "Tasker configuration XML is nested deeper than " +
                    "$MAX_XML_DEPTH.",
            )
        }
        if (++counter[0] > MAX_XML_NODES) {
            throw ProxyException(
                "tasker_proxy_bad_xml",
                "Tasker configuration XML exceeds " +
                    "$MAX_XML_NODES nodes.",
            )
        }
        var child = node.firstChild
        while (child != null) {
            checkXmlLimits(child, depth + 1, counter)
            child = child.nextSibling
        }
    }

    /**
     * Redact the proxy token wherever it appears: the
     * %TaskerMCP_Token global's value element (whatever token it
     * currently holds) plus exact-string replacement by callers.
     * A restored redacted config gets "[redacted]" as that global;
     * re-running Setup after a restore is the recovery.
     */
    internal fun redact(document: Document, token: String) {
        val variables = document.getElementsByTagName("Variable")
        for (index in 0 until variables.length) {
            val element = variables.item(index) as? Element
                ?: continue
            val name = (childText(element, "nme")
                ?: childText(element, "name"))
                ?.removePrefix("%")
            if (name == "TaskerMCP_Token") {
                var child = element.firstChild
                while (child != null) {
                    if (child is Element &&
                        child.tagName in setOf("val", "value")
                    ) {
                        child.textContent = "[redacted]"
                    }
                    child = child.nextSibling
                }
            }
        }
    }

    internal fun serialize(node: Node): String {
        val factory = TransformerFactory.newInstance()
        runCatching {
            factory.setFeature(
                XMLConstants.FEATURE_SECURE_PROCESSING, true,
            )
        }
        runCatching {
            factory.setAttribute(
                "http://javax.xml.XMLConstants/property/accessExternalDTD", "",
            )
        }
        runCatching {
            factory.setAttribute(
                "http://javax.xml.XMLConstants/property/accessExternalStylesheet", "",
            )
        }
        val transformer = factory.newTransformer().apply {
            setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes")
            setOutputProperty(OutputKeys.ENCODING, "UTF-8")
        }
        val writer = StringWriter()
        transformer.transform(DOMSource(node), StreamResult(writer))
        return writer.toString()
    }
}
