package org.fossify.home.dikciz

import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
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
    /** P1.5 RB5/RB8: explicit owner discard of quarantined raw data. */
    val discardQuarantined: Boolean = false,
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
            discardQuarantined: Boolean = false,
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
                discardQuarantined = discardQuarantined,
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
        const val STATE_INVALIDATED = "invalidated"
        const val COMMAND_QUARANTINE_BARRIER = "quarantine_edit_barrier"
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

        /**
         * Re-add the navigation selection a structural pre-image strips.
         * [DikcizCanonicalJson.structuralDocument] removes
         * `selectedPageId`, so a raw pre-image does not parse as a
         * configuration at all; every restore path (crash recovery,
         * undo apply) must go through here. The recorded
         * before-selection wins when its page still exists in the
         * restored document, then the home page, then the first page.
         */
        fun restoreDocument(entry: DikcizUndoEntry, preimage: JSONObject): JSONObject {
            val restore = JSONObject(preimage.toString())
            val home = restore.optJSONObject("launcher")?.optJSONObject("home")
                ?: throw DikcizUndoException(
                    "undo_unavailable", "Undo pre-image has no launcher home",
                )
            val pageIds = home.optJSONArray("pages")?.let { pages ->
                (0 until pages.length()).mapNotNull {
                    pages.optJSONObject(it)?.optString("id")?.takeIf(String::isNotEmpty)
                }
            }.orEmpty()
            val selected = entry.beforeSelectedPageId?.takeIf { it in pageIds }
                ?: home.optString("homePageId").takeIf { it in pageIds }
                ?: pageIds.firstOrNull()
                ?: throw DikcizUndoException(
                    "undo_unavailable", "Undo pre-image has no pages",
                )
            home.put("selectedPageId", selected)
            return restore
        }

        data class RecoveryPlan(
            /** Entry whose pre-image must be restored, or null. */
            val restoreEntry: DikcizUndoEntry?,
            /** Final state per prepared entry ID (restore entry included). */
            val markStates: Map<String, String>,
            /** True when a newer committed entry superseded recovery. */
            val supersededByCommitted: Boolean,
        )

        /**
         * Crash-recovery plan over the whole journal. Only the newest
         * prepared entry may restore: older prepared entries predate
         * it, and restoring them after (or instead of) it would roll
         * back over the newer change. A committed/recovered entry
         * newer than every prepared entry means a completed mutation
         * already landed on top of the interrupted one, so no
         * pre-image is restored over that newer committed state; the
         * stale prepared entries are marked aborted instead. Entry
         * timestamps are monotonic (see [prepare]), so `at` is a
         * total order for entries this build wrote.
         */
        fun recoveryPlan(
            entries: List<DikcizUndoEntry>,
            currentRevision: String?,
        ): RecoveryPlan {
            val prepared = entries
                .filter { it.state == STATE_PREPARED }
                .sortedWith(compareBy({ it.at }, { it.undoId }))
            if (prepared.isEmpty()) {
                return RecoveryPlan(null, emptyMap(), supersededByCommitted = false)
            }
            val newest = prepared.last()
            val newerCommitted = entries.any {
                it.state in setOf(STATE_COMMITTED, STATE_RECOVERED) && it.at > newest.at
            }
            if (newerCommitted) {
                return RecoveryPlan(
                    restoreEntry = null,
                    markStates = prepared.associate { it.undoId to STATE_ABORTED },
                    supersededByCommitted = true,
                )
            }
            val decision = if (currentRevision == null) {
                STATE_RECOVERED
            } else {
                recoveryDecision(newest, currentRevision)
            }
            val marks = LinkedHashMap<String, String>()
            for (older in prepared.dropLast(1)) {
                marks[older.undoId] = if (
                    decision != STATE_RECOVERED &&
                    currentRevision == older.afterRevision
                ) {
                    STATE_COMMITTED
                } else {
                    STATE_ABORTED
                }
            }
            marks[newest.undoId] = decision
            return RecoveryPlan(
                restoreEntry = newest.takeIf { decision == STATE_RECOVERED },
                markStates = marks,
                supersededByCommitted = false,
            )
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
        // Monotonic timestamps: recovery ordering ("newest prepared",
        // "newer committed") must be a total order even for saves in
        // the same millisecond.
        val monotonicAt = maxOf(now, (readEntriesLocked().maxOfOrNull { it.at } ?: 0L) + 1)
        val entry = DikcizUndoEntry(
            undoId = UUID.randomUUID().toString(),
            at = monotonicAt,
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

    /**
     * P1.5 RB3 Gate 3: a quarantined-era save invalidates every
     * pre-quarantine entry so post-resolution undo can never roll
     * back across quarantined edits. The barrier entry itself is
     * the record; invalidated entries stay listed but unusable.
     */
    fun writeQuarantineBarrier(
        beforeDocument: JSONObject,
        afterRevision: String,
    ): DikcizUndoEntry? {
        val barrier = appendCommitted(
            DikcizUndoContext(
                actorLabel = "system:quarantine",
                actorKind = "system",
                commandType = COMMAND_QUARANTINE_BARRIER,
                summary = "Undo paused while quarantined; earlier entries invalidated",
            ),
            beforeDocument,
            afterRevision,
        ) ?: return null
        // Review B4: invalidate every earlier applicable entry
        // (committed or recovered, same-millisecond included) and
        // the barrier itself, so nothing pre-quarantine or the
        // barrier can be applied after resolution.
        entries()
            .filter {
                it.at <= barrier.at &&
                    it.state in setOf(STATE_COMMITTED, STATE_RECOVERED)
            }
            .forEach { mark(it, STATE_INVALIDATED) }
        return barrier
    }

    /** True when [entry] predates (or is) a quarantine barrier. */
    fun isBarrierInvalidated(entry: DikcizUndoEntry): Boolean {
        if (entry.state == STATE_INVALIDATED) return true
        if (entry.commandType == COMMAND_QUARANTINE_BARRIER) return true
        return entries().any {
            it.commandType == COMMAND_QUARANTINE_BARRIER &&
                it.at >= entry.at && it.undoId != entry.undoId
        }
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

    /**
     * Find a retained pre-image by structural revision (configDiff
     * fromRevision). [visible] is the caller's actor-visibility
     * check: another actor's pre-image must read as absent, exactly
     * like undo list/preview/apply, and an older visible entry with
     * the same revision still resolves when a newer one is hidden.
     */
    fun preimageForRevision(
        revision: String,
        visible: (DikcizUndoEntry) -> Boolean = { true },
    ): Pair<DikcizUndoEntry, JSONObject>? =
        entries().filter {
            it.beforeRevision == revision && it.state != STATE_PREPARED &&
                it.state != STATE_INVALIDATED && visible(it)
        }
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

    /**
     * Single-use suppression: returns true (and clears) only when
     * [revision] is the just-committed internal revision. A stale
     * suppression must never swallow a later external edit that
     * happens to land on the same revision, so observing any other
     * revision clears it too.
     */
    /**
     * Whether overwriting the disk document would destroy content
     * no other journal entry preserves: true whenever the disk
     * revision differs from the overwriting revision, including
     * the suppressed-internal-save branch. Pure for tests.
     */
    fun shouldJournalDiskBeforeOverwrite(
        diskRevision: String,
        overwritingRevision: String,
    ): Boolean = diskRevision != overwritingRevision

    @Synchronized
    fun consumeSuppressedExternalRevision(revision: String): Boolean {
        val suppressed = suppressedExternalRevision ?: return false
        suppressedExternalRevision = null
        return suppressed == revision
    }
}

/**
 * Crash-recovery execution shared by the configuration store and
 * tests: plan over the journal, restore at most the newest prepared
 * pre-image (with its selected page re-added), then mark every
 * prepared entry. A failed restore throws before any marking, so
 * the prepared entries survive for the next attempt instead of
 * stranding a mixed tree behind an aborted record.
 */
internal object DikcizUndoRecovery {
    fun recover(
        journal: DikcizUndoJournal,
        currentRevision: String?,
        restore: (DikcizUndoEntry, JSONObject) -> Unit,
    ): String? {
        val entries = journal.entries()
        val plan = DikcizUndoJournal.recoveryPlan(entries, currentRevision)
        if (plan.markStates.isEmpty()) return null
        var notice: String? = null
        plan.restoreEntry?.let { entry ->
            val document = DikcizUndoJournal.restoreDocument(entry, journal.preimage(entry))
            restore(entry, document)
            DikcizUndo.suppressedExternalRevision = entry.beforeRevision
            notice = "Recovered configuration from undo journal entry " +
                entry.undoId + " (" + entry.commandType + " by " +
                entry.actorLabel + "); the interrupted change was rolled back."
        }
        val byId = entries.associateBy { it.undoId }
        for ((undoId, state) in plan.markStates) {
            byId[undoId]?.let { journal.mark(it, state) }
        }
        if (plan.supersededByCommitted) {
            DikcizAudit.recordSystemEvent("undoRecoverySuperseded", "newerCommitted")
        } else if (notice != null) {
            DikcizAudit.recordSystemEvent(
                "undoRecovery", plan.restoreEntry?.commandType,
            )
        }
        if (notice != null) DikcizUndo.recoveryNotice = notice
        return notice
    }
}
