package org.fossify.home.dikciz

import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import org.json.JSONArray
import org.json.JSONObject

/**
 * Undo journal (design §3.4, R5): snapshot journal, not inverse
 * operations, designed against the real multi-file configuration
 * store. Journal-first two-phase commit: a `prepared` entry with the
 * compressed structural pre-image is appended and fsynced before the
 * tree write, then marked `committed`. Crash recovery resolves
 * `prepared` entries against the current structural revision.
 *
 * Pre-images live in private storage, never /sdcard: they contain
 * scripts and anything else owners put in configuration. Eviction is
 * per-actor partitioned so a flooding actor evicts only its own
 * history, never the owner's.
 */
internal data class DikcizUndoContext(
    val actorLabel: String,
    val actorKind: String,
    val commandType: String,
    val summary: String = commandType,
    val expectedRevision: String? = null,
    val allowWithoutUndo: Boolean = false,
    val owner: Boolean = false,
    /** Seed/migration/staging saves that must not journal, with reason. */
    val skipJournalReason: String? = null,
) {
    val partition: String
        get() = when (actorKind) {
            "ownerUi", "ownerToken" -> "owner"
            "scopedToken" -> "token:$actorLabel"
            "externalFile" -> "external"
            "system" -> "system"
            else -> "placed"
        }

    companion object {
        fun fromActor(
            actor: DikcizActor?,
            commandType: String,
            summary: String = commandType,
            expectedRevision: String? = null,
            allowWithoutUndo: Boolean = false,
        ): DikcizUndoContext {
            val effective = actor?.effective
            return DikcizUndoContext(
                actorLabel = effective?.label ?: "system:unknown",
                actorKind = effective?.kind?.label ?: "system",
                commandType = commandType,
                summary = summary,
                expectedRevision = expectedRevision,
                allowWithoutUndo = allowWithoutUndo,
                owner = effective?.isOwner == true,
            )
        }

        fun system(commandType: String, skipJournalReason: String? = null) =
            DikcizUndoContext(
                actorLabel = "system:$commandType",
                actorKind = "system",
                commandType = commandType,
                skipJournalReason = skipJournalReason,
            )
    }
}

internal class DikcizUndoException(
    val code: String,
    message: String,
) : IllegalStateException(message)

internal data class DikcizUndoEntry(
    val undoId: String,
    val at: Long,
    val actorLabel: String,
    val actorKind: String,
    val partition: String,
    val commandType: String,
    val summary: String,
    val beforeRevision: String,
    val afterRevision: String,
    val beforeSelectedPageId: String?,
    val state: String,
    val preimageBytes: Long,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("undoId", undoId).put("at", at).put("actor", actorLabel)
        .put("actorKind", actorKind).put("partition", partition)
        .put("commandType", commandType).put("summary", summary)
        .put("beforeRevision", beforeRevision).put("afterRevision", afterRevision)
        .put("state", state).put("preimageBytes", preimageBytes)

    fun metadataJson(): JSONObject = JSONObject()
        .put("undoId", undoId).put("at", at).put("actor", actorLabel)
        .put("actorKind", actorKind).put("partition", partition)
        .put("commandType", commandType).put("summary", summary)
        .put("beforeRevision", beforeRevision).put("afterRevision", afterRevision)
        .put("beforeSelectedPageId", beforeSelectedPageId ?: JSONObject.NULL)
        .put("state", state).put("preimageBytes", preimageBytes)
}

internal class DikcizUndoJournal(private val directory: File) {
    companion object {
        const val MAXIMUM_PREIMAGE_BYTES = 2 * 1024 * 1024
        const val MAXIMUM_ENTRIES = 100
        const val MAXIMUM_TOTAL_BYTES = 32L * 1024 * 1024
        const val RETENTION_MILLISECONDS = 30L * 24 * 60 * 60 * 1000
        const val STATE_PREPARED = "prepared"
        const val STATE_COMMITTED = "committed"
        const val STATE_ABORTED = "aborted"
        const val STATE_RECOVERED = "recovered"
        private val ID_PATTERN = Regex("[a-f0-9-]{36}")
        private val PARTITION_CAPS = mapOf(
            "owner" to 40, "placed" to 10, "external" to 10, "system" to 10,
        )
        private const val TOKEN_PARTITION_CAP = 10

        fun partitionCap(partition: String): Int =
            PARTITION_CAPS[partition] ?: TOKEN_PARTITION_CAP

        /** Crash-recovery decision for one prepared entry (design §3.4). */
        fun recoveryDecision(entry: DikcizUndoEntry, currentRevision: String): String = when {
            currentRevision == entry.afterRevision -> STATE_COMMITTED
            currentRevision == entry.beforeRevision -> STATE_ABORTED
            else -> STATE_RECOVERED
        }
    }

    private val lock = Any()

    /**
     * Append a prepared entry and fsync it before the caller writes
     * the configuration tree. Throws [DikcizUndoException]
     * `undo_unavailable` when the compressed pre-image exceeds the
     * per-entry cap and the caller may not proceed without undo:
     * silent loss of undo is not an option.
     */
    fun prepare(
        context: DikcizUndoContext,
        beforeDocument: JSONObject,
        afterRevision: String,
        now: Long = System.currentTimeMillis(),
    ): DikcizUndoEntry = synchronized(lock) {
        val structural = DikcizCanonicalJson.structuralDocument(beforeDocument)
        val compressed = gzip(structural.toString().toByteArray(Charsets.UTF_8))
        if (compressed.size > MAXIMUM_PREIMAGE_BYTES) {
            throw DikcizUndoException(
                "undo_unavailable",
                "Undo pre-image is ${compressed.size} bytes compressed, over the " +
                    "$MAXIMUM_PREIMAGE_BYTES-byte cap; the mutation was refused. " +
                    "The owner may retry with allowWithoutUndo=true.",
            )
        }
        val entry = DikcizUndoEntry(
            undoId = UUID.randomUUID().toString(),
            at = now,
            actorLabel = context.actorLabel,
            actorKind = context.actorKind,
            partition = context.partition,
            commandType = context.commandType,
            summary = context.summary.take(160),
            beforeRevision = DikcizCanonicalJson.structuralRevision(beforeDocument),
            afterRevision = afterRevision,
            beforeSelectedPageId = beforeDocument.optJSONObject("launcher")
                ?.optJSONObject("home")?.optString("selectedPageId")
                ?.takeIf { it.isNotEmpty() },
            state = STATE_PREPARED,
            preimageBytes = compressed.size.toLong(),
        )
        ensureDirectory()
        writeFileSync(preimageFile(entry.undoId), compressed)
        writeFileSync(metadataFile(entry.undoId), entry.metadataJson().toString().toByteArray(Charsets.UTF_8))
        fsyncDirectory()
        entry
    }

    fun mark(entry: DikcizUndoEntry, state: String): DikcizUndoEntry = synchronized(lock) {
        val updated = entry.copy(state = state)
        writeFileSync(
            metadataFile(entry.undoId),
            updated.metadataJson().toString().toByteArray(Charsets.UTF_8),
        )
        fsyncDirectory()
        pruneLocked()
        updated
    }

    /** Append an already-committed entry (external-file edits). */
    fun appendCommitted(
        context: DikcizUndoContext,
        beforeDocument: JSONObject,
        afterRevision: String,
        now: Long = System.currentTimeMillis(),
    ): DikcizUndoEntry? = try {
        val entry = prepare(context, beforeDocument, afterRevision, now)
        mark(entry, STATE_COMMITTED)
    } catch (_: DikcizUndoException) {
        // The external edit already landed; refusing is impossible.
        // Record the loss in eviction metadata instead of hiding it.
        synchronized(lock) { recordEviction(context.partition) }
        null
    }

    fun entries(): List<DikcizUndoEntry> = synchronized(lock) { readEntriesLocked() }

    fun entry(undoId: String): DikcizUndoEntry? {
        if (!ID_PATTERN.matches(undoId)) return null
        return entries().firstOrNull { it.undoId == undoId }
    }

    fun preimage(entry: DikcizUndoEntry): JSONObject {
        val file = preimageFile(entry.undoId)
        if (!file.isFile || file.length() > MAXIMUM_PREIMAGE_BYTES) {
            throw DikcizUndoException("undo_unavailable", "Undo pre-image is missing or oversized")
        }
        // Bounded expansion: never allocate past the recovery ceiling.
        val bytes = GZIPInputStream(file.inputStream()).use { stream ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                if (out.size() + read > 16 * 1024 * 1024) {
                    throw DikcizUndoException(
                        "undo_unavailable",
                        "Undo pre-image expands beyond the recovery ceiling",
                    )
                }
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }
        return JSONObject(bytes.toString(Charsets.UTF_8))
    }

    /** Find a retained pre-image by structural revision (configDiff fromRevision). */
    fun preimageForRevision(revision: String): Pair<DikcizUndoEntry, JSONObject>? =
        entries().filter { it.beforeRevision == revision && it.state != STATE_PREPARED }
            .maxByOrNull { it.at }
            ?.let { it to preimage(it) }

    fun evictedCounts(): Map<String, Long> = synchronized(lock) {
        val file = File(directory, "evictions.json")
        if (!file.isFile) return emptyMap()
        runCatching {
            val document = JSONObject(file.readText())
            document.keys().asSequence().associateWith { document.optLong(it) }
        }.getOrDefault(emptyMap())
    }

    fun prune(now: Long = System.currentTimeMillis()) = synchronized(lock) { pruneLocked(now) }

    private fun pruneLocked(now: Long = System.currentTimeMillis()) {
        var entries = readEntriesLocked()
        // TTL first, then per-partition caps, then global caps. A
        // prepared entry is never evicted: it is a crash-recovery
        // record, and dropping it would strand a mixed tree.
        val evict = mutableListOf<DikcizUndoEntry>()
        entries.filter { it.state != STATE_PREPARED && now - it.at > RETENTION_MILLISECONDS }
            .forEach { evict += it }
        entries = entries - evict.toSet()
        for ((partition, group) in entries.groupBy { it.partition }) {
            val cap = partitionCap(partition)
            val removable = group.filter { it.state != STATE_PREPARED }.sortedBy { it.at }
            val excess = group.size - cap
            if (excess > 0) evict += removable.take(excess)
        }
        entries = entries - evict.toSet()
        var totalBytes = entries.sumOf { it.preimageBytes }
        // Global pressure evicts non-owner history before the owner's,
        // oldest first within each class.
        val removable = entries.filter { it.state != STATE_PREPARED }
            .sortedWith(compareBy({ it.partition == "owner" }, { it.at }))
        var index = 0
        while ((entries.size - index > MAXIMUM_ENTRIES || totalBytes > MAXIMUM_TOTAL_BYTES) &&
            index < removable.size
        ) {
            val victim = removable[index++]
            evict += victim
            totalBytes -= victim.preimageBytes
        }
        val distinct = evict.distinctBy { it.undoId }
        distinct.forEach { victim ->
            metadataFile(victim.undoId).delete()
            preimageFile(victim.undoId).delete()
            recordEvictionLocked(victim.partition)
        }
        if (distinct.isNotEmpty()) fsyncDirectory()
    }

    private fun readEntriesLocked(): List<DikcizUndoEntry> {
        if (!directory.isDirectory) return emptyList()
        return directory.listFiles()
            ?.filter { it.name.endsWith(".json") && ID_PATTERN.matches(it.name.removeSuffix(".json")) }
            ?.mapNotNull { file ->
                runCatching {
                    val document = JSONObject(file.readText())
                    DikcizUndoEntry(
                        undoId = document.getString("undoId"),
                        at = document.getLong("at"),
                        actorLabel = document.getString("actor"),
                        actorKind = document.getString("actorKind"),
                        partition = document.getString("partition"),
                        commandType = document.getString("commandType"),
                        summary = document.optString("summary"),
                        beforeRevision = document.getString("beforeRevision"),
                        afterRevision = document.getString("afterRevision"),
                        beforeSelectedPageId = document.optString("beforeSelectedPageId")
                            .takeIf { it.isNotEmpty() },
                        state = document.getString("state"),
                        preimageBytes = document.optLong("preimageBytes"),
                    )
                }.getOrNull()
            }
            ?.sortedByDescending { it.at }
            ?: emptyList()
    }

    private fun recordEviction(partition: String) = recordEvictionLocked(partition)

    private fun recordEvictionLocked(partition: String) {
        ensureDirectory()
        val file = File(directory, "evictions.json")
        val document = if (file.isFile) {
            runCatching { JSONObject(file.readText()) }.getOrDefault(JSONObject())
        } else {
            JSONObject()
        }
        document.put(partition, document.optLong(partition) + 1)
        writeFileSync(file, document.toString().toByteArray(Charsets.UTF_8))
    }

    private fun metadataFile(undoId: String) = File(directory, "$undoId.json")
    private fun preimageFile(undoId: String) = File(directory, "$undoId.gz")

    private fun ensureDirectory() {
        if (!directory.isDirectory && !directory.mkdirs()) {
            throw DikcizUndoException("undo_unavailable", "Undo journal directory is unavailable")
        }
    }

    private fun writeFileSync(file: File, bytes: ByteArray) {
        val temporary = File(file.parentFile, file.name + ".tmp")
        FileOutputStream(temporary).use { stream ->
            stream.write(bytes)
            stream.flush()
            stream.fd.sync()
        }
        if (!temporary.renameTo(file)) {
            temporary.delete()
            throw DikcizUndoException("undo_unavailable", "Undo journal write failed")
        }
    }

    private fun fsyncDirectory() {
        runCatching {
            java.io.RandomAccessFile(directory, "r").use { it.fd.sync() }
        }
    }

    private fun gzip(bytes: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(bytes) }
        return out.toByteArray()
    }
}

/** Process-wide journal handle + external-edit suppression (design §3.4). */
internal object DikcizUndo {
    @Volatile
    private var journal: DikcizUndoJournal? = null

    /** Revision a just-committed internal save produced; the reload it
     * triggers must not be journaled again as an external edit. */
    @Volatile
    var suppressedExternalRevision: String? = null

    /** Set when startup recovery restored a pre-image; surfaced on phone. */
    @Volatile
    var recoveryNotice: String? = null

    fun attach(filesDir: File): DikcizUndoJournal {
        return journal ?: synchronized(this) {
            journal ?: DikcizUndoJournal(File(filesDir, "undo-journal")).also { journal = it }
        }
    }

    fun journalOrNull(): DikcizUndoJournal? = journal
}
