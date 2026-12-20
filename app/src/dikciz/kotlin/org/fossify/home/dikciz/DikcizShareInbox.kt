package org.fossify.home.dikciz

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.AtomicFile
import java.io.File
import java.io.InputStream
import org.json.JSONArray
import org.json.JSONObject

/**
 * Share-receive inbox (design §7.5, R7): streams copied into
 * private `filesDir/share-inbox/`, per item ≤32 MiB, total quota
 * 128 MiB enforced before copying, TTL 24 h, deleted on
 * discard/expiry (forwarding copies streams to the outbox, which
 * is retained for the same TTL so a submitted share stays
 * readable), orphan sweep at startup, never `/sdcard`. The inbox
 * index lives in `filesDir/control/`, outside the FileProvider
 * root (B1): a read grant on one shared stream can never be
 * turned into a guessable URI for the index listing every item. The sender's URI grant is used only to read the
 * shared stream once; it is never persisted
 * (`takePersistableUriPermission` is not called) and never
 * forwarded — forwarding re-shares Frecency's own copy through
 * its FileProvider, so Frecency cannot be used as a confused
 * deputy to grant a third app access to the sender's content.
 *
 * Inbound share is untrusted input: no auto-execution, no URL
 * fetching, no file opening beyond bounded metadata. Declared
 * sizes are untrusted; copying enforces a hard streamed-byte cap.
 */
internal object DikcizShareInbox {
    const val MAXIMUM_TEXT_BYTES = 64 * 1024
    const val MAXIMUM_STREAMS = 8
    const val MAXIMUM_ITEM_BYTES = 32L * 1024 * 1024
    const val MAXIMUM_TOTAL_BYTES = 128L * 1024 * 1024
    const val TTL_MILLISECONDS = 24L * 60 * 60 * 1000
    const val MAXIMUM_ITEMS = 64
    /** Retained forwarded/outbox copies share the inbox quota. */
    const val MAXIMUM_OUTBOX_BYTES = MAXIMUM_TOTAL_BYTES

    /** MIME allowlist for received streams (type/subtype, `*` subtype ok). */
    val ALLOWED_MIME_TYPES = setOf(
        "text/plain", "text/html", "text/csv", "text/markdown",
        "application/pdf", "application/json", "application/zip",
        "image/*", "audio/*", "video/*",
    )

    private const val INDEX_NAME = "share-inbox-index.json"
    /** Index path relative to filesDir; outside the provider root. */
    internal const val INDEX_RELATIVE_PATH = "control/$INDEX_NAME"
    private const val LEGACY_INDEX_NAME = "index.json"
    private val lock = Any()
    /** Guards outbox sweep/cap/reservation as one atomic step. */
    private val outboxLock = Any()
    /** Bytes reserved by in-flight outbox copies (quota). */
    private var outboxReservedBytes = 0L

    data class StreamItem(
        val fileName: String,
        val displayName: String,
        val mimeType: String,
        val bytes: Long,
    )

    data class Item(
        val id: String,
        val receivedAt: Long,
        val source: String,
        val mimeType: String,
        val subject: String?,
        val text: String?,
        val streams: List<StreamItem>,
        val state: String = "pending",
        /**
         * Sender package when Android reported a referrer
         * (0.55.0 share pair ranking). Internal only: never
         * serialized to MCP/share JSON, where it would name
         * the sending app to bridge actors.
         */
        val sourcePackage: String? = null,
    ) {
        val totalBytes: Long get() = streams.sumOf { it.bytes }
        fun expired(now: Long): Boolean = now - receivedAt > TTL_MILLISECONDS
    }

    fun directory(context: Context): File =
        File(context.filesDir, "share-inbox").apply { mkdirs() }

    fun outboxDirectory(context: Context): File =
        File(context.filesDir, "share-outbox").apply { mkdirs() }

    internal fun mimeAllowed(mimeType: String): Boolean {
        val normalized = mimeType.lowercase().substringBefore(';').trim()
        if (!Regex("[a-z0-9!#&^_.+-]+/[a-z0-9!#&^_.+*-]+").matches(normalized)) {
            return false
        }
        return normalized in ALLOWED_MIME_TYPES ||
            (normalized.substringBefore('/') + "/*") in ALLOWED_MIME_TYPES
    }

    internal fun safeDisplayName(name: String?): String {
        val cleaned = (name ?: "shared-file")
            .replace(Regex("[\\\\/\\u0000-\\u001f\\u007f]"), "_")
            .trim()
            .take(120)
        return cleaned.ifEmpty { "shared-file" }
    }

    /**
     * Index outside the provider root (B1), alongside the other
     * private control state. A legacy index inside the inbox
     * directory (pre-0.46.1) is migrated on first access and the
     * provider-reachable copy deleted.
     */
    private fun indexFile(context: Context): File {
        val index = File(context.filesDir, INDEX_RELATIVE_PATH)
        index.parentFile?.mkdirs()
        val legacy = File(directory(context), LEGACY_INDEX_NAME)
        if (!index.isFile && legacy.isFile) {
            runCatching {
                legacy.copyTo(index, overwrite = false)
            }
        }
        if (legacy.isFile) legacy.delete()
        return index
    }

    /** Bytes currently retained in the outbox (quota accounting). */
    fun outboxBytes(context: Context): Long =
        outboxDirectory(context).listFiles()
            ?.filter { it.isFile }?.sumOf { it.length() } ?: 0

    /**
     * Remaining outbox quota after sweeping expired copies, capped
     * per stream and net of bytes already reserved by in-flight
     * copies. Pure quota arithmetic for unit tests.
     */
    internal fun outboxCopyCap(
        retainedBytes: Long,
        reservedBytes: Long = 0,
        maximumBytes: Long = MAXIMUM_ITEM_BYTES,
    ): Long = minOf(
        maximumBytes,
        (MAXIMUM_OUTBOX_BYTES - retainedBytes - reservedBytes)
            .coerceAtLeast(0),
    )

    /**
     * One in-flight outbox copy's quota reservation. The cap is
     * reserved before copying starts and released afterwards
     * (the finished file then counts as retained), so concurrent
     * copies cannot each spend the same remaining quota.
     */
    internal class OutboxReservation internal constructor(
        val target: File,
        val cap: Long,
        internal val reservedBytes: Long,
    )

    /**
     * Atomically sweep expired copies, compute the cap net of
     * retained + reserved bytes, and reserve it. Returns null
     * when no quota remains. Callers must [releaseOutbox] in a
     * finally block and delete [OutboxReservation.target] on any
     * failure so no partial copy is retained.
     */
    fun reserveOutbox(
        context: Context,
        maximumBytes: Long = MAXIMUM_ITEM_BYTES,
        now: Long = System.currentTimeMillis(),
    ): OutboxReservation? = synchronized(outboxLock) {
        val retained = sweepOutboxLocked(context, now)
        // A zero-byte stream still needs a (1-byte) reservation
        // slot so it is not mistaken for exhausted quota.
        val cap = outboxCopyCap(
            retained, outboxReservedBytes,
            maximumBytes.coerceAtLeast(1),
        )
        if (cap <= 0) {
            null
        } else {
            outboxReservedBytes += cap
            OutboxReservation(
                File(outboxDirectory(context), DikcizBridges.newId("out-")),
                cap,
                cap,
            )
        }
    }

    fun releaseOutbox(reservation: OutboxReservation) {
        synchronized(outboxLock) {
            outboxReservedBytes =
                (outboxReservedBytes - reservation.reservedBytes)
                    .coerceAtLeast(0)
        }
    }

    /** Reserved in-flight bytes; for tests/diagnostics. */
    internal fun outboxReservedBytes(): Long =
        synchronized(outboxLock) { outboxReservedBytes }

    /** Sweep expired outbox copies; returns retained bytes. */
    fun sweepOutbox(
        context: Context,
        now: Long = System.currentTimeMillis(),
    ): Long = synchronized(outboxLock) {
        sweepOutboxLocked(context, now)
    }

    private fun sweepOutboxLocked(context: Context, now: Long): Long {
        var retained = 0L
        outboxDirectory(context).listFiles()?.forEach { file ->
            if (now - file.lastModified() > TTL_MILLISECONDS) {
                file.delete()
            } else if (file.isFile) {
                retained += file.length()
            }
        }
        return retained
    }

    fun items(context: Context): List<Item> = synchronized(lock) {
        loadLocked(context)
    }

    private fun loadLocked(context: Context): List<Item> {
        val file = indexFile(context)
        if (!file.isFile) return emptyList()
        return try {
            if (file.length() > 1024 * 1024) return emptyList()
            val array = JSONObject(file.readText(Charsets.UTF_8))
                .optJSONArray("items") ?: return emptyList()
            (0 until array.length()).mapNotNull { index ->
                val entry = array.optJSONObject(index) ?: return@mapNotNull null
                val streams = entry.optJSONArray("streams")?.let { streamArray ->
                    (0 until streamArray.length()).mapNotNull { streamIndex ->
                        val stream = streamArray.optJSONObject(streamIndex)
                            ?: return@mapNotNull null
                        StreamItem(
                            fileName = stream.optString("fileName"),
                            displayName = stream.optString("displayName"),
                            mimeType = stream.optString("mimeType"),
                            bytes = stream.optLong("bytes", 0),
                        )
                    }
                }.orEmpty()
                Item(
                    id = entry.optString("id"),
                    receivedAt = entry.optLong("receivedAt", 0),
                    source = entry.optString("source"),
                    mimeType = entry.optString("mimeType"),
                    subject = entry.optString("subject").ifEmpty { null },
                    text = entry.optString("text").ifEmpty { null },
                    streams = streams,
                    state = entry.optString("state", "pending"),
                    sourcePackage = entry
                        .optString("sourcePackage")
                        .takeIf {
                            DikcizFrecencyCodec.isValidPackage(it)
                        },
                ).takeIf { it.id.isNotEmpty() }
            }
        } catch (_: Exception) {
            // Corrupt index: inbox fails closed (empty), files are
            // swept as orphans rather than trusted.
            emptyList()
        }
    }

    // detekt: cleanup-rethrow - any atomic-write failure must failWrite before propagating
    @Suppress("TooGenericExceptionCaught")
    private fun saveLocked(context: Context, items: List<Item>) {
        val document = JSONObject().put(
            "items",
            JSONArray(items.map { item ->
                JSONObject()
                    .put("id", item.id)
                    .put("receivedAt", item.receivedAt)
                    .put("source", item.source)
                    .put("mimeType", item.mimeType)
                    .put("subject", item.subject ?: "")
                    .put("text", item.text ?: "")
                    .put("state", item.state)
                    .apply {
                        item.sourcePackage?.let {
                            put("sourcePackage", it)
                        }
                    }
                    .put(
                        "streams",
                        JSONArray(item.streams.map { stream ->
                            JSONObject()
                                .put("fileName", stream.fileName)
                                .put("displayName", stream.displayName)
                                .put("mimeType", stream.mimeType)
                                .put("bytes", stream.bytes)
                        }),
                    )
            }),
        )
        val atomic = AtomicFile(indexFile(context))
        val stream = atomic.startWrite()
        try {
            stream.write(document.toString().toByteArray(Charsets.UTF_8))
            stream.flush()
            atomic.finishWrite(stream)
        } catch (exception: Exception) {
            atomic.failWrite(stream)
            throw exception
        }
    }

    /**
     * Copy one shared stream under the hard byte cap. Returns the
     * stored item, or null when the cap/quota would be exceeded
     * (the partial copy is deleted).
     */
    // detekt: cleanup-rethrow - any copy failure deletes the partial target and spends no quota before propagating
    @Suppress("TooGenericExceptionCaught")
    internal fun copyBounded(
        input: InputStream,
        target: File,
        maximumBytes: Long,
    ): Long? {
        var total = 0L
        val buffer = ByteArray(64 * 1024)
        try {
            target.outputStream().use { output ->
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > maximumBytes) {
                        output.close()
                        target.delete()
                        return null
                    }
                    output.write(buffer, 0, read)
                }
            }
        } catch (exception: Exception) {
            // Partial cleanup: a failed copy (unreadable stream,
            // disk error) retains nothing and spends no quota.
            target.delete()
            throw exception
        }
        return total
    }

    /**
     * Store a received share. [streams] are (uri, declaredMime)
     * pairs already count-bounded by the caller. Throws
     * [DikcizAutomationRequestException] with a stable code on
     * bound violations; nothing is stored on failure.
     */
    // detekt: cleanup-rethrow - any stream-store or index-save failure deletes stored files before propagating
    @Suppress("TooGenericExceptionCaught")
    fun receive(
        context: Context,
        source: String,
        mimeType: String,
        subject: String?,
        text: String?,
        streams: List<Pair<Uri, String?>>,
        now: Long = System.currentTimeMillis(),
        sourcePackage: String? = null,
    ): Item {
        if (streams.size > MAXIMUM_STREAMS) {
            throw DikcizAutomationRequestException(
                "share_too_many_streams",
                "At most $MAXIMUM_STREAMS streams per share",
            )
        }
        if (text != null &&
            text.toByteArray(Charsets.UTF_8).size > MAXIMUM_TEXT_BYTES
        ) {
            throw DikcizAutomationRequestException(
                "share_text_too_large",
                "Shared text exceeds $MAXIMUM_TEXT_BYTES bytes",
            )
        }
        // B1: never receive Frecency's own provider content back
        // into the inbox (inbox/outbox exfil loop), whatever
        // sender presented it.
        if (streams.any { (uri, _) ->
                uri.scheme.equals("content", ignoreCase = true) &&
                    DikcizBridges.isOwnAuthority(uri.authority)
            }
        ) {
            throw DikcizAutomationRequestException(
                "validation_failed",
                "content URIs from Frecency's own providers are refused",
            )
        }
        if (streams.isEmpty() && text.isNullOrEmpty()) {
            throw DikcizAutomationRequestException(
                "share_empty",
                "Share carries neither text nor streams",
            )
        }
        synchronized(lock) {
            sweepLocked(context, now)
            val existing = loadLocked(context)
            if (existing.size >= MAXIMUM_ITEMS) {
                throw DikcizAutomationRequestException(
                    "share_inbox_full",
                    "Share inbox is full; forward or discard items first",
                )
            }
            val usedBytes = existing.sumOf { it.totalBytes }
            val id = DikcizBridges.newId("share-")
            val stored = mutableListOf<StreamItem>()
            try {
                streams.forEachIndexed { index, (uri, declaredMime) ->
                    val resolvedMime = (
                        declaredMime
                            ?: context.contentResolver.getType(uri)
                            ?: mimeType
                        ).lowercase().substringBefore(';').trim()
                    if (!mimeAllowed(resolvedMime)) {
                        throw DikcizAutomationRequestException(
                            "share_mime_not_allowed",
                            "Shared stream type $resolvedMime is not allowlisted",
                        )
                    }
                    val displayName = queryDisplayName(context, uri)
                    val fileName = "$id-$index"
                    val target = File(directory(context), fileName)
                    val remainingQuota = MAXIMUM_TOTAL_BYTES - usedBytes -
                        stored.sumOf { it.bytes }
                    val cap = minOf(MAXIMUM_ITEM_BYTES, remainingQuota)
                    if (cap <= 0) {
                        throw DikcizAutomationRequestException(
                            "share_inbox_quota",
                            "Share inbox quota exceeded",
                        )
                    }
                    val input = context.contentResolver
                        .openInputStream(uri)
                        ?: throw DikcizAutomationRequestException(
                            "share_stream_unreadable",
                            "Shared stream could not be read",
                        )
                    val bytes = input.use { copyBounded(it, target, cap) }
                    if (bytes == null) {
                        throw DikcizAutomationRequestException(
                            "share_stream_too_large",
                            "Shared stream exceeds the size cap",
                        )
                    }
                    stored += StreamItem(fileName, displayName, resolvedMime, bytes)
                }
            } catch (exception: Exception) {
                stored.forEach { File(directory(context), it.fileName).delete() }
                throw exception
            }
            val item = Item(
                id = id,
                receivedAt = now,
                source = source.take(64),
                mimeType = mimeType.lowercase().substringBefore(';').trim()
                    .ifEmpty { "text/plain" },
                subject = subject?.take(512),
                text = text,
                streams = stored,
                sourcePackage = sourcePackage?.takeIf {
                    DikcizFrecencyCodec.isValidPackage(it)
                },
            )
            try {
                saveLocked(context, existing + item)
            } catch (exception: Exception) {
                stored.forEach {
                    File(directory(context), it.fileName).delete()
                }
                throw exception
            }
            return item
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String {
        val name = runCatching {
            context.contentResolver.query(
                uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
        return safeDisplayName(name)
    }

    fun remove(context: Context, id: String): Item? = synchronized(lock) {
        val existing = loadLocked(context)
        val item = existing.firstOrNull { it.id == id } ?: return null
        item.streams.forEach { File(directory(context), it.fileName).delete() }
        saveLocked(context, existing.filterNot { it.id == id })
        item
    }

    /** Delete expired items and orphan files. Safe at startup. */
    fun sweep(context: Context, now: Long = System.currentTimeMillis()) {
        synchronized(lock) { sweepLocked(context, now) }
        // B4: forwarded copies are retained for the full share TTL
        // after submit (the recipient may read lazily); only then
        // are they residue.
        runCatching { sweepOutbox(context, now) }
    }

    private fun sweepLocked(context: Context, now: Long) {
        val existing = loadLocked(context)
        val live = existing.filterNot { it.expired(now) }
        if (live.size != existing.size) {
            existing.filter { it.expired(now) }.forEach { item ->
                item.streams.forEach {
                    File(directory(context), it.fileName).delete()
                }
            }
            saveLocked(context, live)
        }
        // The index is outside this directory (B1); anything here
        // that is not a live stream file — including a legacy
        // in-root index — is an orphan and deleted.
        val referenced = live.flatMap { item ->
            item.streams.map { it.fileName }
        }.toSet()
        directory(context).listFiles()?.forEach { file ->
            if (file.name !in referenced) file.delete()
        }
    }

    fun toJson(item: Item, includeText: Boolean): JSONObject = JSONObject()
        .put("id", item.id)
        .put("receivedAt", item.receivedAt)
        .put("expiresAt", item.receivedAt + TTL_MILLISECONDS)
        .put("source", item.source)
        .put("mimeType", item.mimeType)
        .put("subject", item.subject ?: JSONObject.NULL)
        .put("state", item.state)
        .put("textBytes", item.text?.toByteArray(Charsets.UTF_8)?.size ?: 0)
        .put(
            "textDigest",
            item.text?.let { DikcizBridges.sha256Hex(it) } ?: JSONObject.NULL,
        )
        .apply {
            if (includeText) put("text", item.text ?: JSONObject.NULL)
        }
        .put(
            "streams",
            JSONArray(item.streams.map { stream ->
                JSONObject()
                    .put("displayName", stream.displayName)
                    .put("mimeType", stream.mimeType)
                    .put("bytes", stream.bytes)
            }),
        )
}
