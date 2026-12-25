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
 * - Asset v2 (0.100.0, tranche T-C) re-adds only POST /import
 *   and POST /config in the dispatcher; /run, /stop, /vars/get,
 *   /vars/set, /profile and /command still answer 405. A leaked
 *   token plus loopback reach can therefore write Tasker config
 *   phone-side; Frecency's own write path is additionally behind
 *   the separate phone-only write gate (default off), the
 *   write-allow name prefix, snapshot-before-write and diff
 *   checks. The old read-only asset (1-frecency-ro1) still
 *   answers reads; writes against it fail 405 with a re-import
 *   instruction.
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
    const val EXPECTED_PROJECT_VERSION = "1-frecency-rw1"
    const val READ_ONLY_PROJECT_VERSION = "1-frecency-ro1"
    const val ASSET_PATH = "tasker/TaskerMCP.prj.xml"
    const val SHARED_BACKUP_PATH =
        "/sdcard/Tasker/configs/user/tasker-mcp-live.xml"

    private const val TOKEN_FILE = "control/tasker-proxy.json"
    private const val EXPORT_DIR = "tasker-exports"
    private const val MAX_EXPORTS_KEPT = 10
    const val MAX_BACKUP_BYTES = 8 * 1024 * 1024
    private const val MAX_SMALL_RESPONSE_BYTES = 256 * 1024
    private const val MAX_GLOBAL_NAMES = 2_000
    private const val MAX_GLOBAL_NAME_LENGTH = 128
    private val GLOBAL_NAME_FORMAT = Regex("[\\p{L}\\p{N}_]+")
    const val MAX_INLINE_XML_BYTES = 1024 * 1024
    const val MAX_ENTITY_XML_BYTES = 1024 * 1024
    const val PERSIST_WARNING =
        "persisted=false: this edit lives in Tasker's running " +
            "copy only. Open Tasker and back out of the editor " +
            "to save it, or it vanishes on Tasker restart. " +
            "Frecency does not drive the Tasker editor."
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
            body: ByteArray,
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
        // detekt: boundary - ProxyException passes through unwrapped; any socket/parse failure converts to tasker_proxy_down with error class in message
        @Suppress("TooGenericExceptionCaught", "RethrowCaughtException")
        override fun request(
            method: String,
            path: String,
            token: String,
            maxBytes: Int,
            body: ByteArray,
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
                    if (body.isNotEmpty()) {
                        append("Content-Type: application/xml; ")
                        append("charset=utf-8\r\n")
                    }
                    append("Content-Length: ").append(body.size)
                    append("\r\n")
                    append("Connection: close\r\n\r\n")
                }
                socket.getOutputStream().apply {
                    write(head.toByteArray(Charsets.US_ASCII))
                    if (body.isNotEmpty()) write(body)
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
                    cause = exception,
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
        cause: Throwable? = null,
    ) : IllegalStateException(message, cause)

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

    // detekt: cleanup-rethrow - any token write failure failWrites before propagating
    @Suppress("TooGenericExceptionCaught")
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
            MAX_SMALL_RESPONSE_BYTES, ByteArray(0),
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
                ByteArray(0),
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
                        when (version) {
                            EXPECTED_PROJECT_VERSION ->
                                "Vendored asset v2 answering on " +
                                    "loopback (read routes plus " +
                                    "/import and /config; other " +
                                    "mutating routes 405)."
                            READ_ONLY_PROJECT_VERSION ->
                                "Read-only asset v1 answering; " +
                                    "reads work, config writes " +
                                    "will 405. Re-import the " +
                                    "vendored asset from Bridges " +
                                    "settings, re-run " +
                                    "TaskerMCP.Setup in Tasker, " +
                                    "then pair again."
                            else ->
                                "Proxy answering but project " +
                                    "version is " +
                                    "${version ?: "unknown"}, " +
                                    "not " +
                                    "$EXPECTED_PROJECT_VERSION: " +
                                    "a stock upstream import is " +
                                    "not route-stripped and has " +
                                    "the AllowRemote bypass. " +
                                    "Replace it with the " +
                                    "vendored asset."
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
        .put(
                "readOnlyAsset",
                probe.projectVersion ==
                    READ_ONLY_PROJECT_VERSION,
            )
            .put(
                "writeRoutes",
                if (probe.projectVersion ==
                    EXPECTED_PROJECT_VERSION
                ) {
                    "import_config_only"
                } else {
                    "unavailable_or_unverified"
                },
            )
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
            405 -> throw ProxyException(
                "tasker_proxy_read_only_asset",
                "Tasker proxy answered 405 during $what: the " +
                    "imported TaskerMCP project is the " +
                    "read-only asset v1 (or older). Export " +
                    "the vendored project from Bridges " +
                    "settings, re-import it in Tasker " +
                    "(replace, do not duplicate), re-run " +
                    "TaskerMCP.Setup, then pair again.",
            )
            400 -> throw ProxyException(
                "tasker_proxy_bad_xml",
                "Tasker proxy rejected the request body " +
                    "(400) during $what.",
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
            "GET", "/backup", token, MAX_BACKUP_BYTES, ByteArray(0),
        )
        requireOk(response, "backup read")
        val sharedOutcome = deleteSharedBackup(sharedFile)
        val xml = response.text()
        val document = parseTaskerXml(xml)
        redact(document)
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

    private fun childText(element: Element, tag: String): String? =
        childTextRaw(element, tag)?.trim()?.ifEmpty { null }

    /** Untrimmed child text: write paths refuse surrounding
     * whitespace instead of trimming a name into compliance. */
    private fun childTextRaw(element: Element, tag: String): String? {
        var child = element.firstChild
        while (child != null) {
            if (child is Element && child.tagName == tag) {
                return child.textContent
            }
            child = child.nextSibling
        }
        return null
    }

    private data class GlobalNames(
        val names: List<String>,
        val omitted: Int,
    )

    /**
     * Global variable names from the proxy's varlist route. Globals
     * live outside the Tasker configuration, so the backup XML
     * cannot name them. Names only: an entry that is not a plain
     * variable name (for example "name=value"), is over-long or
     * is past the count cap is left out and counted.
     */
    private fun fetchGlobalNames(transport: Transport): GlobalNames {
        val token = requireToken()
        val response = transport.request(
            "POST", "/vars/list", token,
            MAX_SMALL_RESPONSE_BYTES, ByteArray(0),
        )
        requireOk(response, "global variable list")
        val array = runCatching {
            JSONObject(response.text()).getJSONArray("globals")
        }.getOrNull() ?: throw ProxyException(
            "tasker_proxy_error",
            "Tasker proxy global variable list carried no " +
                "globals array.",
        )
        val entries = (0 until array.length()).map { array.opt(it) }
        if (entries.isEmpty()) {
            // The request authenticated, so %TaskerMCP_Token exists: an
            // empty reply is a failed listing (varlist ignores %err).
            throw ProxyException(
                "tasker_proxy_error",
                "Tasker proxy returned no global variables although its " +
                    "own token global exists.",
            )
        }
        val usable = entries.mapNotNull { entry ->
            (entry as? String)?.removePrefix("%")?.takeIf {
                it.length <= MAX_GLOBAL_NAME_LENGTH &&
                    GLOBAL_NAME_FORMAT.matches(it) && it != token
            }
        }
        val unique = usable.distinct().sorted()
        val names = unique.take(MAX_GLOBAL_NAMES)
        return GlobalNames(
            names,
            entries.size - usable.size + unique.size - names.size,
        )
    }

    /**
     * Adds the globals fields. A failed read never fails the whole
     * list, and is labelled so the empty array is not read as "no
     * globals".
     */
    private fun putGlobals(result: JSONObject, transport: Transport) {
        try {
            val globals = fetchGlobalNames(transport)
            result.put("globals", JSONArray(globals.names))
                .put("globalsSource", "varlist")
                .put("globalsOmitted", globals.omitted)
        } catch (exception: ProxyException) {
            result.put("globals", JSONArray())
                .put("globalsSource", "unavailable")
                .put("globalsError", exception.code)
                .put("globalsDetail", exception.message)
        }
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
        val result = JSONObject()
            .put("outcome", "ok")
            .put("projects", array("project"))
            .put("profiles", array("profile"))
            .put("tasks", array("task"))
            .put("scenes", array("scene"))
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
        putGlobals(result, transport)
        return result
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
        val snapshot = writeSnapshot(backup, exportDir)
        val counts = entities(backup.document)
            .groupingBy { it.kind }.eachCount()
        return JSONObject()
            .put("outcome", "ok")
            .put("path", snapshot.path)
            .put("sha256", snapshot.sha256)
            .put("bytes", snapshot.bytes)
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

    // ---- write tools (tranche T-C, warn-only persist) --------------
    //
    // Every write: fresh backup -> snapshot file (kept, last 10)
    // -> merge/delete/import into a proposed document -> diff
    // fresh-vs-proposed (put/delete refuse any change outside
    // the prefix-named target plus project membership) -> POST
    // /config -> verify by re-reading /backup. The stored proxy
    // token is restored into the proposed document before send
    // (backups are redacted; sending the redacted document would
    // replace %TaskerMCP_Token with "[redacted]" and break
    // pairing). Results always carry persisted=false: Tasker
    // config edits land in the running copy and are lost on
    // Tasker restart unless the owner saves in the editor.
    // Frecency never drives the editor silently or otherwise.

    internal data class Snapshot(
        val path: String,
        val sha256: String,
        val bytes: Int,
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("path", path).put("sha256", sha256)
            .put("bytes", bytes)
    }

    internal fun writeSnapshot(
        backup: Backup,
        exportDir: File?,
    ): Snapshot {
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
        return Snapshot(
            file.absolutePath, sha256Hex(bytes), bytes.size,
        )
    }

    private fun defaultExportDir(): File? =
        attachedContext?.let { File(it.filesDir, EXPORT_DIR) }

    // Last write, persisted privately so status survives process
    // death. Names only, never XML or values.
    private const val LAST_WRITE_FILE =
        "control/tasker-last-write.json"

    @Volatile internal var testLastWrite: JSONObject? = null

    // detekt: best-effort diagnostic - record write failure failWrites and is dropped; the Tasker write itself is verified/reported separately
    @Suppress("TooGenericExceptionCaught")
    internal fun recordLastWrite(
        tool: String,
        kind: String?,
        name: String?,
        verified: Boolean,
    ) {
        val record = JSONObject()
            .put("tool", tool)
            .put("kind", kind ?: JSONObject.NULL)
            .put("name", name ?: JSONObject.NULL)
            .put("at", System.currentTimeMillis())
            .put("verified", verified)
            .put("persisted", false)
        if (useTestTokenStore) {
            testLastWrite = record
            return
        }
        val file = attachedContext?.let {
            File(it.filesDir, LAST_WRITE_FILE)
        } ?: return
        runCatching {
            file.parentFile?.mkdirs()
            val atomic = AtomicFile(file)
            val stream = atomic.startWrite()
            try {
                stream.write(
                    record.toString()
                        .toByteArray(Charsets.UTF_8),
                )
                atomic.finishWrite(stream)
            } catch (exception: Exception) {
                atomic.failWrite(stream)
                throw exception
            }
        }
    }

    fun lastWriteJson(): Any {
        if (useTestTokenStore) {
            return testLastWrite ?: JSONObject.NULL
        }
        val file = attachedContext?.let {
            File(it.filesDir, LAST_WRITE_FILE)
        } ?: return JSONObject.NULL
        if (!file.isFile) return JSONObject.NULL
        return runCatching {
            JSONObject(file.readText(Charsets.UTF_8))
        }.getOrNull() ?: JSONObject.NULL
    }

    internal fun validateWriteName(name: String?, prefix: String) {
        if (prefix.isEmpty()) {
            throw ProxyException(
                "tasker_write_disabled",
                "Tasker write prefix is empty, which disables " +
                    "put/delete. The owner sets it on the phone " +
                    "in Bridges settings (default MCP_).",
            )
        }
        if (name.isNullOrBlank() || name != name.trim() ||
            name.any { it.isISOControl() }
        ) {
            throw ProxyException(
                "tasker_proxy_bad_xml",
                "Entity name is missing or has surrounding " +
                    "whitespace/control characters; refused " +
                    "rather than trimmed into compliance.",
            )
        }
        if (!name.startsWith(prefix) || name.length <= prefix.length) {
            throw ProxyException(
                "tasker_write_prefix_refused",
                "Entity name \"$name\" is outside the " +
                    "write-allow prefix \"$prefix\"; refused. " +
                    "The prefix governs config writes only, " +
                    "not which tasks may run.",
            )
        }
    }

    /**
     * Parse one entity element (<Task> or <Profile>), optionally
     * wrapped in a TaskerData export holding exactly that entity.
     */
    internal fun parseEntityXml(kind: String, xml: String): Element {
        if (xml.toByteArray(Charsets.UTF_8).size >
            MAX_ENTITY_XML_BYTES
        ) {
            throw ProxyException(
                "tasker_proxy_too_large",
                "Entity XML exceeds $MAX_ENTITY_XML_BYTES bytes",
            )
        }
        val document = parseStrictXml(xml)
        val root = document.documentElement
        val tag = if (kind == "task") "Task" else "Profile"
        if (root.tagName == tag) return root
        if (root.tagName == "TaskerData") {
            val matches = entities(document)
                .filter { it.kind == kind }
            if (matches.size == 1 &&
                entities(document).size == 1
            ) {
                return matches.single().element
            }
            throw ProxyException(
                "tasker_proxy_bad_xml",
                "Wrapped entity XML must contain exactly one " +
                    "$kind and nothing else; use taskerImport " +
                    "for whole configurations.",
            )
        }
        throw ProxyException(
            "tasker_proxy_bad_xml",
            "Entity XML root is ${root.tagName}, expected $tag.",
        )
    }

    /**
     * Whole-config structural validation for import/proposed
     * documents: no anonymous task/profile/scene (an unnamed
     * profile is a real automation that would bypass the
     * prefix), no duplicate kind+name, no duplicate task/profile
     * id (shared id counter), names free of surrounding
     * whitespace/control characters.
     */
    internal fun validateConfigDocument(document: Document) {
        val all = entities(document)
        for (entity in all) {
            if (entity.kind in setOf("task", "profile", "scene")) {
                val name = childTextRaw(entity.element, "nme")
                    ?: childTextRaw(entity.element, "name")
                if (name.isNullOrBlank() || name != name.trim() ||
                    name.any { it.isISOControl() }
                ) {
                    throw ProxyException(
                        "tasker_proxy_bad_xml",
                        "Configuration contains an anonymous or " +
                            "whitespace-named ${entity.kind} " +
                            "(id ${entity.id}); refused.",
                    )
                }
            }
        }
        val names = all.filter { it.name != null }
            .map { "${it.kind}:${it.name}" }
        if (names.distinct().size != names.size) {
            throw ProxyException(
                "tasker_proxy_bad_xml",
                "Configuration contains duplicate entity names.",
            )
        }
        val ids = all.filter {
            it.kind in setOf("task", "profile") && it.id != null
        }.map { it.id }
        if (ids.distinct().size != ids.size) {
            throw ProxyException(
                "tasker_proxy_bad_xml",
                "Configuration contains duplicate task/profile " +
                    "ids.",
            )
        }
    }

    internal data class Diff(
        val added: List<String>,
        val changed: List<String>,
        val removed: List<String>,
    ) {
        fun toJson(): JSONObject {
            fun capped(values: List<String>) = JSONObject()
                .put("count", values.size)
                .put(
                    "names",
                    JSONArray(values.take(MAX_DIFF_NAMES)),
                )
            return JSONObject()
                .put("added", capped(added))
                .put("changed", capped(changed))
                .put("removed", capped(removed))
        }

        companion object {
            const val MAX_DIFF_NAMES = 100
        }
    }

    /**
     * Entity/global map for diffing. The proxy-token global is
     * excluded: backups redact it and proposed documents restore
     * the real value, so it would always read as changed.
     */
    internal fun diffMap(document: Document): Map<String, String> {
        val map = sortedMapOf<String, String>()
        for (entity in entities(document)) {
            val key = if (entity.name != null) {
                "${entity.kind}:${entity.name}"
            } else {
                "${entity.kind}:#${entity.id ?: "?"}"
            }
            map[key] = serialize(entity.element)
        }
        val variables = document.getElementsByTagName("Variable")
        for (index in 0 until variables.length) {
            val element = variables.item(index) as? Element
                ?: continue
            val name = (childText(element, "nme")
                ?: childText(element, "name"))
                ?.removePrefix("%") ?: continue
            if (name == "TaskerMCP_Token") continue
            map["global:$name"] = serialize(element)
        }
        return map
    }

    internal fun diffDocuments(
        before: Map<String, String>,
        after: Map<String, String>,
    ): Diff = Diff(
        added = (after.keys - before.keys).sorted(),
        changed = before.keys.intersect(after.keys)
            .filter { before[it] != after[it] }.sorted(),
        removed = (before.keys - after.keys).sorted(),
    )

    /**
     * Restore the real proxy token into a proposed document,
     * but only where a token Variable element already exists
     * (a backup that carries globals). See the no-append note
     * at the end: synthesizing one broke live config imports.
     */
    internal fun restoreToken(document: Document, token: String) {
        val variables = document.getElementsByTagName("Variable")
        for (index in 0 until variables.length) {
            val element = variables.item(index) as? Element
                ?: continue
            val name = (childText(element, "nme")
                ?: childText(element, "name"))
                ?.removePrefix("%")
            if (name == "TaskerMCP_Token") {
                var child = element.firstChild
                var wrote = false
                while (child != null) {
                    if (child is Element &&
                        child.tagName in setOf("val", "value")
                    ) {
                        child.textContent = token
                        wrote = true
                    }
                    child = child.nextSibling
                }
                if (!wrote) {
                    val value = document.createElement("val")
                    value.textContent = token
                    element.appendChild(value)
                }
                return
            }
        }
        // No Variable element in the document: globals live
        // outside the Data Backup config (live-verified
        // 2026-12-20: /backup carries no Variable elements at
        // all, token included), so there is nothing to restore
        // and the token global survives a config import
        // untouched. Never synthesize a Variable element here:
        // the appended element (no sr attribute, invented
        // shape) made Tasker silently reject the whole
        // /config import, surfacing only as
        // applied_unverified with the config unchanged.
    }

    private fun setChildText(
        document: Document,
        element: Element,
        tag: String,
        text: String,
    ) {
        var child = element.firstChild
        while (child != null) {
            if (child is Element && child.tagName == tag) {
                child.textContent = text
                return
            }
            child = child.nextSibling
        }
        val created = document.createElement(tag)
        created.textContent = text
        element.insertBefore(created, element.firstChild)
    }

    private fun nextFreeId(document: Document): Int {
        val max = entities(document)
            .filter { it.kind in setOf("task", "profile") }
            .mapNotNull { it.id?.toIntOrNull() }
            .maxOrNull() ?: 0
        return max + 1
    }

    /** Add/remove an id in project membership lists (tids/pids). */
    private fun updateProjectMembership(
        document: Document,
        kind: String,
        id: String,
        add: Boolean,
    ) {
        val tag = if (kind == "task") "tids" else "pids"
        val projects = entities(document)
            .filter { it.kind == "project" }
        if (add) {
            val already = projects.any { project ->
                childText(project.element, tag)
                    ?.split(',')?.map { it.trim() }
                    ?.contains(id) == true
            }
            if (already) return
            val target = projects.firstOrNull {
                it.name == "Base"
            } ?: projects.firstOrNull() ?: return
            val current = childText(target.element, tag)
                ?.split(',')?.map { it.trim() }
                ?.filter { it.isNotEmpty() }.orEmpty()
            setChildText(
                document, target.element, tag,
                (current + id).joinToString(","),
            )
        } else {
            for (project in projects) {
                val current = childText(project.element, tag)
                    ?.split(',')?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }.orEmpty()
                if (id in current) {
                    setChildText(
                        document, project.element, tag,
                        (current - id).joinToString(","),
                    )
                }
            }
        }
    }

    /**
     * POST the proposed whole configuration to /config and
     * verify by re-reading. /config answers 202, then Tasker
     * replaces the config and restarts its monitor, so the
     * verify read polls briefly. Returns verified honestly:
     * false means applied-but-unconfirmed, never success.
     */
    internal data class VerifyOutcome(
        val verified: Boolean,
        val sharedOutcome: String,
        val detail: String,
    )

    /**
     * Poll the backup readback until [verify] passes. The
     * detail distinguishes the two applied_unverified shapes
     * that used to be indistinguishable: readbacks succeeded
     * but never showed the change (Tasker rejected/reverted
     * the import) versus no readback ever succeeded (proxy
     * down through the verify window, e.g. monitor restart).
     */
    internal fun verifyReadback(
        transport: Transport,
        verifyAttempts: Int,
        verifySleepMs: Long,
        verify: (Document) -> Boolean,
    ): VerifyOutcome {
        var sharedOutcome = "absent"
        var readbacks = 0
        var lastError: String? = null
        repeat(verifyAttempts) { attempt ->
            if (attempt > 0 && verifySleepMs > 0) {
                Thread.sleep(verifySleepMs)
            }
            val readback = runCatching {
                fetchBackup(transport)
            }.onFailure { error ->
                lastError = (error as? ProxyException)?.code
                    ?: error.javaClass.simpleName
            }.getOrNull()
            if (readback != null) {
                readbacks++
                sharedOutcome = readback.sharedFileOutcome
                if (verify(readback.document)) {
                    return VerifyOutcome(
                        true, sharedOutcome,
                        "verified on readback attempt " +
                            "${attempt + 1} of $verifyAttempts",
                    )
                }
            }
        }
        val detail = if (readbacks > 0) {
            "readback succeeded $readbacks time(s) over " +
                "$verifyAttempts attempts but never showed " +
                "the change; Tasker rejected or reverted " +
                "the import"
        } else {
            "no readback succeeded over $verifyAttempts " +
                "attempts (last error: " +
                "${lastError ?: "unknown"}); the proxy was " +
                "unreachable through the verify window"
        }
        return VerifyOutcome(false, sharedOutcome, detail)
    }

    internal fun applyConfig(
        proposedXml: String,
        transport: Transport,
        verifyAttempts: Int = 12,
        verifySleepMs: Long = 1_000,
        verify: (Document) -> Boolean,
    ): VerifyOutcome {
        val token = requireToken()
        val response = transport.request(
            "POST", "/config", token, MAX_SMALL_RESPONSE_BYTES,
            proposedXml.toByteArray(Charsets.UTF_8),
        )
        if (response.status != 202 && response.status != 200) {
            requireOk(response, "config write")
        }
        return verifyReadback(
            transport, verifyAttempts, verifySleepMs, verify,
        )
    }

    /**
     * Apply one task through POST /import (Import Data type
     * Task, in place by name) instead of replacing the whole
     * configuration. This is the upstream tasker-mcp create/
     * edit path and, unlike /config, it answers after the
     * import with Tasker's own error surfaced, so a rejected
     * task is a plain failure instead of applied_unverified.
     * The entity is wrapped in a TaskerData export carrying
     * the live config's root attributes. New tasks land in
     * Tasker's Base project; project membership in the diff
     * is the proposed-config view, not a promise about which
     * project Tasker files it under.
     */
    internal fun applyTaskImport(
        document: Document,
        imported: Element,
        transport: Transport,
        verifyAttempts: Int,
        verifySleepMs: Long,
        verify: (Document) -> Boolean,
    ): VerifyOutcome {
        val root = document.documentElement
        val sr = root.getAttribute("sr")
        val dvi = root.getAttribute("dvi").ifEmpty { "1" }
        val tv = root.getAttribute("tv")
        val body = buildString {
            append("<TaskerData sr=\"").append(sr)
            append("\" dvi=\"").append(dvi).append("\"")
            if (tv.isNotEmpty()) {
                append(" tv=\"").append(tv).append("\"")
            }
            append(">")
            append(serialize(imported))
            append("</TaskerData>")
        }
        val response = transport.request(
            "POST", "/import", requireToken(),
            MAX_SMALL_RESPONSE_BYTES,
            body.toByteArray(Charsets.UTF_8),
        )
        if (response.status in listOf(401, 403, 405, 503)) {
            requireOk(response, "task import")
        }
        if (response.status != 200) {
            val detail = runCatching {
                JSONObject(response.text()).optString("error")
            }.getOrNull().orEmpty()
            throw ProxyException(
                "tasker_import_failed",
                "Tasker Import Data refused the task " +
                    "(HTTP ${response.status}" +
                    (if (detail.isNotEmpty()) ": $detail" else "") +
                    "). Nothing was applied.",
            )
        }
        return verifyReadback(
            transport, verifyAttempts, verifySleepMs, verify,
        )
    }

    private fun writeResult(
        outcome: String,
        diff: Diff,
        snapshot: Snapshot?,
        sharedOutcome: String,
        extra: JSONObject,
        verifyDetail: String? = null,
    ): JSONObject = extra
        .put("outcome", outcome)
        .put("persisted", false)
        .put("persistWarning", PERSIST_WARNING)
        .put("diff", diff.toJson())
        .put("snapshot", snapshot?.toJson() ?: JSONObject.NULL)
        .put("sharedBackupFile", sharedOutcome)
        .put("detail", sharedFileNote(sharedOutcome))
        .apply {
            if (verifyDetail != null) {
                put("verifyDetail", verifyDetail)
            }
        }

    fun put(
        kind: String,
        xml: String,
        prefix: String,
        dryRun: Boolean,
        transport: Transport = SocketTransport(),
        exportDir: File? = defaultExportDir(),
        verifyAttempts: Int = 12,
        verifySleepMs: Long = 1_000,
    ): JSONObject = synchronized(lock) {
        if (kind !in setOf("task", "profile")) {
            throw ProxyException(
                "tasker_proxy_bad_xml",
                "taskerPut kind must be task or profile.",
            )
        }
        val entityElement = parseEntityXml(kind, xml)
        val name = childTextRaw(entityElement, "nme")
            ?: childTextRaw(entityElement, "name")
        validateWriteName(name, prefix)
        val backup = fetchBackup(transport)
        val before = diffMap(backup.document)
        val snapshot = if (dryRun) {
            null
        } else {
            writeSnapshot(backup, exportDir)
        }
        val document = backup.document
        val imported = document.importNode(entityElement, true)
            as Element
        val existing = entities(document).filter {
            it.kind == kind && it.name == name
        }
        if (existing.size > 1) {
            throw ProxyException(
                "tasker_entity_ambiguous",
                "Current configuration has ${existing.size} " +
                    "${kind}s named \"$name\"; refused.",
            )
        }
        val existingOne = existing.singleOrNull()
        val suppliedId = childText(imported, "id")
        val id = when {
            existingOne?.id != null -> existingOne.id
            suppliedId != null &&
                entities(document).none {
                    it.kind in setOf("task", "profile") &&
                        it.id == suppliedId
                } -> suppliedId
            else -> nextFreeId(document).toString()
        }
        setChildText(document, imported, "id", id)
        // Keep the sr attribute in step with the id: cloned
        // entity XML (the natural way to author a task)
        // carries the source entity's sr, and a duplicate sr
        // is exactly the kind of inconsistency Tasker's
        // importer rejects silently.
        imported.setAttribute(
            "sr",
            (if (kind == "task") "task" else "prof") + id,
        )
        if (existingOne != null) {
            document.documentElement.replaceChild(
                imported, existingOne.element,
            )
        } else {
            document.documentElement.appendChild(imported)
        }
        updateProjectMembership(document, kind, id, add = true)
        if (kind == "profile") {
            val taskIds = entities(document)
                .filter { it.kind == "task" }
                .mapNotNull { it.id }.toSet()
            for (tag in listOf("mid0", "mid1")) {
                val ref = childText(imported, tag)
                if (ref != null && ref !in taskIds) {
                    throw ProxyException(
                        "tasker_proxy_bad_xml",
                        "Profile $tag references task id $ref, " +
                            "which does not exist in the " +
                            "current configuration; refused.",
                    )
                }
            }
        }
        validateConfigDocument(document)
        val diff = diffDocuments(before, diffMap(document))
        val target = "$kind:$name"
        val outside = (diff.added + diff.changed).filter {
            it != target && !it.startsWith("project:")
        } + diff.removed
        if (outside.isNotEmpty()) {
            throw ProxyException(
                "tasker_write_prefix_refused",
                "Proposed write would change entities outside " +
                    "the target: ${outside.take(10)}; refused.",
            )
        }
        val extra = JSONObject()
            .put("kind", kind).put("name", name).put("id", id)
            .put("created", existingOne == null)
            .put("dryRun", dryRun)
        if (dryRun) {
            return@synchronized writeResult(
                "dry_run", diff, null,
                backup.sharedFileOutcome, extra,
            )
        }
        val verify: (Document) -> Boolean = { readback ->
            entities(readback).any {
                it.kind == kind && it.name == name
            }
        }
        val outcome = if (kind == "task") {
            applyTaskImport(
                document, imported, transport,
                verifyAttempts, verifySleepMs, verify,
            )
        } else {
            restoreToken(document, requireToken())
            applyConfig(
                serialize(document), transport,
                verifyAttempts, verifySleepMs, verify,
            )
        }
        recordLastWrite(
            "taskerPut", kind, name, outcome.verified,
        )
        extra.put("verified", outcome.verified)
        writeResult(
            if (outcome.verified) {
                "ok"
            } else {
                "applied_unverified"
            },
            diff, snapshot, outcome.sharedOutcome, extra,
            outcome.detail,
        )
    }

    fun delete(
        kind: String,
        name: String,
        prefix: String,
        dryRun: Boolean,
        transport: Transport = SocketTransport(),
        exportDir: File? = defaultExportDir(),
        verifyAttempts: Int = 12,
        verifySleepMs: Long = 1_000,
    ): JSONObject = synchronized(lock) {
        if (kind !in setOf("task", "profile")) {
            throw ProxyException(
                "tasker_proxy_bad_xml",
                "taskerDelete kind must be task or profile.",
            )
        }
        validateWriteName(name, prefix)
        val backup = fetchBackup(transport)
        val before = diffMap(backup.document)
        val matches = entities(backup.document).filter {
            it.kind == kind && it.name == name
        }
        if (matches.isEmpty()) {
            throw ProxyException(
                "tasker_entity_not_found",
                "No Tasker $kind named \"$name\" to delete.",
            )
        }
        if (matches.size > 1) {
            throw ProxyException(
                "tasker_entity_ambiguous",
                "${matches.size} Tasker ${kind}s named " +
                    "\"$name\"; refused.",
            )
        }
        val target = matches.single()
        if (kind == "task" && target.id != null) {
            val referencing = entities(backup.document)
                .filter { it.kind == "profile" }
                .filter { profile ->
                    listOf("mid0", "mid1").any { tag ->
                        childText(profile.element, tag) ==
                            target.id
                    }
                }
                .mapNotNull { it.name }
            if (referencing.isNotEmpty()) {
                throw ProxyException(
                    "tasker_write_refused_referenced",
                    "Task \"$name\" is the entry/exit task of " +
                        "profile(s) $referencing; delete or " +
                        "repoint those first. Refused rather " +
                        "than leaving a dangling reference.",
                )
            }
        }
        val snapshot = if (dryRun) {
            null
        } else {
            writeSnapshot(backup, exportDir)
        }
        val document = backup.document
        target.id?.let {
            updateProjectMembership(document, kind, it, add = false)
        }
        document.documentElement.removeChild(target.element)
        val diff = diffDocuments(before, diffMap(document))
        val outside = diff.added + diff.changed.filter {
            !it.startsWith("project:")
        } + (diff.removed - "$kind:$name")
        if (outside.isNotEmpty()) {
            throw ProxyException(
                "tasker_write_prefix_refused",
                "Proposed delete would change entities " +
                    "outside the target: ${outside.take(10)}; " +
                    "refused.",
            )
        }
        val extra = JSONObject()
            .put("kind", kind).put("name", name)
            .put("id", target.id ?: JSONObject.NULL)
            .put("dryRun", dryRun)
        if (dryRun) {
            return@synchronized writeResult(
                "dry_run", diff, null,
                backup.sharedFileOutcome, extra,
            )
        }
        restoreToken(document, requireToken())
        val outcome = applyConfig(
            serialize(document), transport,
            verifyAttempts, verifySleepMs,
        ) { readback ->
            entities(readback).none {
                it.kind == kind && it.name == name
            }
        }
        recordLastWrite(
            "taskerDelete", kind, name, outcome.verified,
        )
        extra.put("verified", outcome.verified)
        writeResult(
            if (outcome.verified) {
                "ok"
            } else {
                "applied_unverified"
            },
            diff, snapshot, outcome.sharedOutcome, extra,
            outcome.detail,
        )
    }

    /**
     * Whole-config import. Destructive beyond the prefix by
     * design, so: snapshot of the current config is always
     * taken first and kept; a non-dry-run import requires
     * confirmSnapshotSha256 to equal that fresh snapshot's
     * sha256, proving the config has not changed since the
     * export/dry-run the caller reviewed. The confirm value is
     * an anti-stale check, not a credential: the write gate and
     * the explicit grant are the authorization.
     */
    fun import(
        xml: String,
        confirmSnapshotSha256: String?,
        dryRun: Boolean,
        transport: Transport = SocketTransport(),
        exportDir: File? = defaultExportDir(),
        verifyAttempts: Int = 12,
        verifySleepMs: Long = 1_000,
    ): JSONObject = synchronized(lock) {
        val proposed = parseTaskerXml(xml)
        validateConfigDocument(proposed)
        val backup = fetchBackup(transport)
        val snapshot = writeSnapshot(backup, exportDir)
        val diff = diffDocuments(
            diffMap(backup.document), diffMap(proposed),
        )
        val extra = JSONObject()
            .put("dryRun", dryRun)
            .put("tokenPreserved", true)
        if (dryRun) {
            extra.put(
                "confirmSnapshotSha256", snapshot.sha256,
            ).put(
                "confirmNote",
                "Review the diff, then re-call with " +
                    "confirmSnapshotSha256 set to this value. " +
                    "If the Tasker config changes in between, " +
                    "the fresh snapshot sha will differ and " +
                    "the import will refuse.",
            )
            return@synchronized writeResult(
                "dry_run", diff, snapshot,
                backup.sharedFileOutcome, extra,
            )
        }
        if (confirmSnapshotSha256.isNullOrBlank() ||
            confirmSnapshotSha256.lowercase() != snapshot.sha256
        ) {
            throw ProxyException(
                "tasker_import_confirm_mismatch",
                "confirmSnapshotSha256 does not match the " +
                    "fresh pre-import snapshot; the Tasker " +
                    "config may have changed since your " +
                    "export/dry-run. Nothing was imported. " +
                    "Run taskerImport with dryRun=true, " +
                    "review the diff, and confirm with the " +
                    "sha it returns. The snapshot taken just " +
                    "now is kept at ${snapshot.path}.",
            )
        }
        // Preserve the proxy's own globals if the imported
        // config lacks them, so pairing/version reporting
        // survive a restore of a pre-proxy export.
        for (globalName in listOf(
            "TaskerMCP_Version", "TaskerMCP_SetupError",
        )) {
            val inProposed = proposed
                .getElementsByTagName("Variable")
            var present = false
            for (index in 0 until inProposed.length) {
                val element = inProposed.item(index)
                    as? Element ?: continue
                val name = (childText(element, "nme")
                    ?: childText(element, "name"))
                    ?.removePrefix("%")
                if (name == globalName) present = true
            }
            if (!present) {
                val inBackup = backup.document
                    .getElementsByTagName("Variable")
                for (index in 0 until inBackup.length) {
                    val element = inBackup.item(index)
                        as? Element ?: continue
                    val name = (childText(element, "nme")
                        ?: childText(element, "name"))
                        ?.removePrefix("%")
                    if (name == globalName) {
                        proposed.documentElement.appendChild(
                            proposed.importNode(element, true),
                        )
                    }
                }
            }
        }
        restoreToken(proposed, requireToken())
        val proposedMap = diffMap(proposed)
        val outcome = applyConfig(
            serialize(proposed), transport,
            verifyAttempts, verifySleepMs,
        ) { readback ->
            diffDocuments(proposedMap, diffMap(readback))
                .let {
                    it.added.isEmpty() && it.changed.isEmpty() &&
                        it.removed.isEmpty()
                }
        }
        recordLastWrite(
            "taskerImport", null, null, outcome.verified,
        )
        extra.put("verified", outcome.verified)
        writeResult(
            if (outcome.verified) {
                "ok"
            } else {
                "applied_unverified"
            },
            diff, snapshot, outcome.sharedOutcome, extra,
            outcome.detail,
        )
    }

    // ---- strict XML ---------------------------------------------------

    /**
     * Strict TaskerData parse: DOCTYPE and entities rejected
     * outright (Tasker's own parser behaviour is unknown, so
     * nothing with a DTD is accepted or forwarded), external
     * entities off, size/depth/node caps, single TaskerData root.
     */
    internal fun parseTaskerXml(xml: String): Document {
        val document = parseStrictXml(xml)
        if (document.documentElement?.tagName != "TaskerData") {
            throw ProxyException(
                "tasker_proxy_bad_xml",
                "Tasker configuration root is not TaskerData.",
            )
        }
        return document
    }

    // detekt: parse boundary - any XML parse failure converts to tasker_proxy_bad_xml with error class in message
    @Suppress("TooGenericExceptionCaught")
    internal fun parseStrictXml(xml: String): Document {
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
                cause = exception,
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
    internal fun redact(document: Document) {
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
