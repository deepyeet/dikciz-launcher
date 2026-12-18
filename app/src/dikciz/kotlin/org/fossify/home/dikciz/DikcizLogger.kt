package org.fossify.home.dikciz

import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import org.json.JSONArray
import org.json.JSONObject

internal data class DikcizScriptLogSnapshot(
    val records: List<DikcizScriptLogRecord>,
    val isTruncated: Boolean,
)

internal data class DikcizScriptLogRecord(
    val timestamp: String,
    val level: String,
    val event: String,
    val scriptID: String,
    val scriptKind: String?,
    val policyID: String?,
    val eventType: String?,
    val actionType: String?,
    val outcome: String?,
    val reason: String?,
    val diagnostic: String?,
    val componentPackage: String?,
)

internal const val DIKCIZ_MAXIMUM_SCRIPT_LOG_RECORDS = 100

internal class DikcizLogger(
    private val component: String,
    private val logDirectory: File,
) {
    init {
        // Every component builds a logger before doing work, so this
        // is the earliest common install point for crash capture.
        DikcizCrashHandler.install(logDirectory)
    }

    @Volatile
    private var configuration = DEFAULT_CONFIGURATION

    @Synchronized
    fun configure(logging: DikcizLoggingConfiguration) {
        if (configuration == logging) {
            return
        }
        configuration = logging
        info(
            EVENT_LOGGING_CONFIGURED,
            mapOf(
                FIELD_LEVEL to logging.level.persistedValue,
                FIELD_RETENTION_DAYS to logging.retentionDays,
                FIELD_MAXIMUM_TOTAL_BYTES to logging.maxTotalBytes,
                FIELD_NOTIFY_ON_SCRIPT_ERROR to logging.notifyOnScriptError,
                FIELD_SCRIPT_ERROR_NOTIFICATION_MINIMUM_INTERVAL_MILLISECONDS to
                    logging.scriptErrorNotificationMinimumIntervalMilliseconds,
            ),
        )
    }

    fun debug(event: String, fields: Map<String, Any> = emptyMap()) {
        write(DikcizLogLevel.Debug, event, fields)
    }

    fun info(event: String, fields: Map<String, Any> = emptyMap()) {
        write(DikcizLogLevel.Info, event, fields)
    }

    fun warn(event: String, fields: Map<String, Any> = emptyMap()) {
        write(DikcizLogLevel.Warn, event, fields)
    }

    fun error(event: String, fields: Map<String, Any> = emptyMap()) {
        write(DikcizLogLevel.Error, event, fields)
    }

    fun recentScriptLogSnapshot(maximumRecords: Int): DikcizScriptLogSnapshot {
        // Diagnostics read the file: flush the async writer first
        // so the snapshot includes everything logged so far.
        flush()
        return recentScriptLogSnapshotFlushed(maximumRecords)
    }

    @Synchronized
    private fun recentScriptLogSnapshotFlushed(
        maximumRecords: Int,
    ): DikcizScriptLogSnapshot {
        val recordLimit = maximumRecords.coerceIn(
            MINIMUM_SCRIPT_LOG_RECORDS,
            DIKCIZ_MAXIMUM_SCRIPT_LOG_RECORDS,
        )
        val records = mutableListOf<DikcizScriptLogRecord>()
        val logFiles = logFiles().sortedByDescending(DatedLogFile::date)
        var isTruncated = logFiles.size > MAXIMUM_SCRIPT_LOG_FILES
        for (logFile in logFiles.take(MAXIMUM_SCRIPT_LOG_FILES)) {
            if (records.size == recordLimit) {
                isTruncated = true
                break
            }
            if (logFile.file.length() > MAXIMUM_SCRIPT_LOG_READ_BYTES_PER_FILE) {
                isTruncated = true
            }
            readRecentScriptLogRecords(logFile.file).forEach { record ->
                if (records.size == recordLimit) {
                    isTruncated = true
                    return@forEach
                }
                records.add(record)
            }
        }
        return DikcizScriptLogSnapshot(records, isTruncated)
    }

    /**
     * Flush barrier: returns once every record enqueued before
     * this call is written and synced, or after [timeoutMilliseconds].
     * Diagnostics and crash capture flush before reading/writing
     * log files; ordinary logging never waits.
     */
    fun flush(timeoutMilliseconds: Long = DEFAULT_FLUSH_TIMEOUT_MILLISECONDS): Boolean =
        writerFor(logDirectory).flush(timeoutMilliseconds)

    private fun write(level: DikcizLogLevel, event: String, fields: Map<String, Any>) {
        // Logging must never crash the launcher: a NaN field value, a
        // full disk or a logcat failure is dropped, not thrown into
        // whichever service or render path happened to log.
        try {
            val current = configuration
            if (level.priority < current.level.priority) {
                return
            }
            // Serialization, redaction and file IO run on the
            // shared writer thread; the caller only timestamps and
            // enqueues. Logcat stays synchronous and cheap.
            val record = DikcizLogRecord(
                timestamp = Instant.now().toString(),
                date = LocalDate.now(ZoneOffset.UTC),
                level = level,
                component = component,
                event = event,
                fields = fields,
                retentionDays = current.retentionDays,
                maxTotalBytes = current.maxTotalBytes.toLong(),
            )
            writeToLogcat(level, event)
            writerFor(logDirectory).enqueue(record)
        } catch (_: RuntimeException) {
            // Dropped record; see above.
        } catch (_: OutOfMemoryError) {
            // Dropped record; see above.
        }
    }

    private fun writeToLogcat(level: DikcizLogLevel, event: String) {
        // Event name only: the full redacted record is serialized
        // on the writer thread for the file, and logcat is a
        // breadcrumb, not a second copy of every field.
        when (level) {
            DikcizLogLevel.Debug -> Log.d(component, event)
            DikcizLogLevel.Info -> Log.i(component, event)
            DikcizLogLevel.Warn -> Log.w(component, event)
            DikcizLogLevel.Error -> Log.e(component, event)
        }
    }

    private fun readRecentScriptLogRecords(file: File): List<DikcizScriptLogRecord> {
        val canonicalLogDirectory = try {
            logDirectory.canonicalFile
        } catch (_: Exception) {
            return emptyList()
        }
        val canonicalFile = try {
            file.canonicalFile
        } catch (_: Exception) {
            return emptyList()
        }
        if (canonicalFile.parentFile != canonicalLogDirectory || !canonicalFile.isFile) {
            return emptyList()
        }
        val fileLength = file.length()
        if (fileLength <= EMPTY_FILE_LENGTH) {
            return emptyList()
        }
        val byteCount = minOf(fileLength, MAXIMUM_SCRIPT_LOG_READ_BYTES_PER_FILE).toInt()
        val startOffset = fileLength - byteCount
        val content = try {
            FileInputStream(file).use { input ->
                input.channel.position(startOffset)
                val bytes = ByteArray(byteCount)
                val readCount = input.read(bytes)
                if (readCount <= EMPTY_FILE_LENGTH) {
                    return emptyList()
                }
                String(bytes, FIRST_BYTE_INDEX, readCount, Charsets.UTF_8)
            }
        } catch (_: Exception) {
            return emptyList()
        }
        val completeLines = if (startOffset > EMPTY_FILE_LENGTH) {
            content.substringAfter(LINE_SEPARATOR, EMPTY_STRING)
        } else {
            content
        }
        return completeLines.lineSequence()
            .filter { line -> line.length <= MAXIMUM_SCRIPT_LOG_LINE_CHARACTERS }
            .mapNotNull(::parseScriptLogRecord)
            .toList()
            .takeLast(DIKCIZ_MAXIMUM_SCRIPT_LOG_RECORDS)
            .asReversed()
    }

    private fun parseScriptLogRecord(line: String): DikcizScriptLogRecord? {
        val value = try {
            JSONObject(line)
        } catch (_: Exception) {
            return null
        }
        val timestamp = value.safeString(FIELD_TIMESTAMP, MAXIMUM_TIMESTAMP_CHARACTERS) ?: return null
        val level = value.safeString(FIELD_LEVEL, MAXIMUM_LEVEL_CHARACTERS) ?: return null
        val event = value.safeString(FIELD_EVENT, MAXIMUM_EVENT_CHARACTERS) ?: return null
        val appID = value.safeString("app_id", MAXIMUM_SCRIPT_ID_CHARACTERS)
        val scriptID = value.safeString(FIELD_SCRIPT_ID, MAXIMUM_SCRIPT_ID_CHARACTERS)
            ?: appID ?: value.safeString(FIELD_COMPONENT, MAXIMUM_SCRIPT_ID_CHARACTERS)
            ?: return null
        return DikcizScriptLogRecord(
            timestamp = timestamp,
            level = level,
            event = event,
            scriptID = scriptID,
            scriptKind = value.safeString(FIELD_SCRIPT_KIND, MAXIMUM_FIELD_VALUE_CHARACTERS) ?: appID?.let { "app" },
            policyID = value.safeString(FIELD_POLICY_ID, MAXIMUM_FIELD_VALUE_CHARACTERS),
            eventType = value.safeString(FIELD_EVENT_TYPE, MAXIMUM_FIELD_VALUE_CHARACTERS),
            actionType = value.safeString(FIELD_ACTION_TYPE, MAXIMUM_FIELD_VALUE_CHARACTERS)
                ?: value.safeString(FIELD_ACTION, MAXIMUM_FIELD_VALUE_CHARACTERS),
            outcome = value.safeString(FIELD_OUTCOME, MAXIMUM_FIELD_VALUE_CHARACTERS),
            reason = value.safeString(FIELD_REASON, MAXIMUM_FIELD_VALUE_CHARACTERS),
            diagnostic = value.safeString(FIELD_DIAGNOSTIC, MAXIMUM_FIELD_VALUE_CHARACTERS),
            componentPackage = value.safeString(FIELD_COMPONENT_PACKAGE, MAXIMUM_FIELD_VALUE_CHARACTERS),
        )
    }

    private fun JSONObject.safeString(key: String, maximumLength: Int): String? {
        val value = opt(key) as? String ?: return null
        val sanitized = value.filter { character -> character >= MINIMUM_DISPLAY_CHARACTER && character != DELETE_CHARACTER }
            .take(maximumLength)
        return sanitized.ifBlank { null }
    }

    private fun logFiles(): List<DatedLogFile> {
        return logDirectory.listFiles()
            ?.mapNotNull { file ->
                if (!file.isFile) {
                    return@mapNotNull null
                }
                parseLogDate(file.name)?.let { date -> DatedLogFile(file, date) }
            }
            ?: emptyList()
    }

    private fun parseLogDate(fileName: String): LocalDate? {
        val match = LOG_FILE_NAME_PATTERN.matchEntire(fileName) ?: return null
        return try {
            LocalDate.parse(match.groupValues[1], DateTimeFormatter.ISO_LOCAL_DATE)
        } catch (_: DateTimeParseException) {
            null
        }
    }

    private data class DatedLogFile(
        val file: File,
        val date: LocalDate,
    )

    companion object {
        val DEFAULT_CONFIGURATION = DikcizLoggingConfiguration(
            level = DikcizLogLevel.Info,
            retentionDays = DikcizLoggingConfiguration.DEFAULT_RETENTION_DAYS,
            maxTotalBytes = DikcizLoggingConfiguration.DEFAULT_MAXIMUM_TOTAL_BYTES,
        )
        val LOG_FILE_NAME_PATTERN = Regex("^(\\d{4}-\\d{2}-\\d{2})\\.log$")
        val REDACTED_FIELD_NAME_FRAGMENTS = setOf(
            "api_key",
            "authorization",
            "cookie",
            "password",
            "secret",
            "token",
        )
        val BEARER_CREDENTIAL_PATTERN = Regex("(?i)bearer\\s+[^\\s,;]+")
        val SENSITIVE_ASSIGNMENT_PATTERN = Regex(
            "(?i)\\b(api[_-]?key|authorization|cookie|password|secret|token)\\b(\\s*[:=]\\s*)[^\\s,;]+",
        )
        const val DELETE_CHARACTER = '\u007f'
        const val EMPTY_FILE_LENGTH = 0L
        const val EMPTY_STRING = ""
        const val EVENT_LOGGING_CONFIGURED = "logging_configured"
        const val FIELD_ACTION = "action"
        const val FIELD_ACTION_TYPE = "action_type"
        const val FIELD_COMPONENT_PACKAGE = "component_package"
        const val EMPTY_FIELD_KEY = ""
        const val FIELD_COMPONENT = "component"
        const val FIELD_DIAGNOSTIC = "diagnostic"
        const val FIELD_EVENT = "event"
        const val FIELD_EVENT_TYPE = "event_type"
        const val FIELD_LEVEL = "level"
        const val FIELD_MAXIMUM_TOTAL_BYTES = "max_total_bytes"
        const val FIELD_NOTIFY_ON_SCRIPT_ERROR = "notify_on_script_error"
        const val FIELD_OUTCOME = "outcome"
        const val FIELD_POLICY_ID = "policy_id"
        const val FIELD_REASON = "reason"
        const val FIELD_RETENTION_DAYS = "retention_days"
        const val FIELD_SCRIPT_ID = "script_id"
        const val FIELD_SCRIPT_ERROR_NOTIFICATION_MINIMUM_INTERVAL_MILLISECONDS =
            "script_error_notification_minimum_interval_milliseconds"
        const val FIELD_SCRIPT_KIND = "script_kind"
        const val FIELD_TIMESTAMP = "timestamp"
        const val FIRST_BYTE_INDEX = 0
        const val FIRST_CAPTURE_GROUP = 1
        const val LINE_SEPARATOR = "\n"
        const val MAXIMUM_EVENT_CHARACTERS = 96
        const val MAXIMUM_FIELD_VALUE_CHARACTERS = 256
        const val MAXIMUM_LEVEL_CHARACTERS = 16
        const val MAXIMUM_SCRIPT_ID_CHARACTERS = 256
        const val MAXIMUM_SCRIPT_LOG_LINE_CHARACTERS = 8_192
        const val MAXIMUM_SCRIPT_LOG_FILES = 90
        const val MAXIMUM_SCRIPT_LOG_READ_BYTES_PER_FILE = 65_536L
        const val MAXIMUM_TIMESTAMP_CHARACTERS = 64
        const val MINIMUM_DISPLAY_CHARACTER = ' '
        const val MINIMUM_SCRIPT_LOG_RECORDS = 1
        const val NULL_FIELD_KEY = "null"
        const val REDACTED_VALUE = "[REDACTED]"
        const val SECOND_CAPTURE_GROUP = 2
        const val DEFAULT_FLUSH_TIMEOUT_MILLISECONDS = 5_000L

        // One async writer per log directory, shared by every
        // logger instance writing there, so file order is the
        // enqueue order across components.
        private val writers =
            ConcurrentHashMap<String, DikcizAsyncLogWriter>()

        private fun writerFor(directory: File): DikcizAsyncLogWriter {
            val key = try {
                directory.canonicalPath
            } catch (_: Exception) {
                directory.absolutePath
            }
            return writers.computeIfAbsent(key) {
                DikcizAsyncLogWriter(directory, ::serializeRecord)
            }
        }

        /** Flush barrier for readers of a log directory. */
        internal fun flushDirectory(
            directory: File,
            timeoutMilliseconds: Long = DEFAULT_FLUSH_TIMEOUT_MILLISECONDS,
        ): Boolean = writerFor(directory).flush(timeoutMilliseconds)

        internal fun droppedRecordCount(directory: File): Long =
            writerFor(directory).droppedRecords()

        private fun serializeRecord(record: DikcizLogRecord): String {
            val json = JSONObject()
                .put(FIELD_TIMESTAMP, record.timestamp)
                .put(FIELD_LEVEL, record.level.persistedValue)
                .put(FIELD_COMPONENT, record.component)
                .put(FIELD_EVENT, record.event)
            record.fields.forEach { (key, value) ->
                json.put(key, redactValue(key, value))
            }
            return "$json$LINE_SEPARATOR"
        }

        private fun redactValue(key: String, value: Any?): Any {
            if (isSensitiveKey(key)) {
                return REDACTED_VALUE
            }
            return when (value) {
                null -> JSONObject.NULL
                is String -> redactText(value)
                is JSONObject -> redactObject(value)
                is Map<*, *> -> redactMap(value)
                is Iterable<*> -> redactIterable(value)
                is Array<*> -> redactIterable(value.asIterable())
                else -> value
            }
        }

        private fun redactText(value: String): String {
            return value
                .replace(SENSITIVE_ASSIGNMENT_PATTERN) { match ->
                    "${match.groupValues[FIRST_CAPTURE_GROUP]}${match.groupValues[SECOND_CAPTURE_GROUP]}$REDACTED_VALUE"
                }
                .replace(BEARER_CREDENTIAL_PATTERN, "Bearer $REDACTED_VALUE")
        }

        private fun redactObject(value: JSONObject): JSONObject {
            val redacted = JSONObject()
            val keys = value.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                redacted.put(key, redactValue(key, value.opt(key)))
            }
            return redacted
        }

        private fun redactMap(value: Map<*, *>): JSONObject {
            return JSONObject().apply {
                value.forEach { (key, nestedValue) ->
                    val nestedKey = key?.toString() ?: NULL_FIELD_KEY
                    put(nestedKey, redactValue(nestedKey, nestedValue))
                }
            }
        }

        private fun redactIterable(value: Iterable<*>): JSONArray {
            return JSONArray().apply {
                value.forEach { nestedValue -> put(redactValue(EMPTY_FIELD_KEY, nestedValue)) }
            }
        }

        private fun isSensitiveKey(key: String): Boolean {
            return REDACTED_FIELD_NAME_FRAGMENTS.any { fragment ->
                key.contains(fragment, ignoreCase = true)
            }
        }
    }
}

/** One queued log record; serialization happens on the writer. */
internal data class DikcizLogRecord(
    val timestamp: String,
    val date: LocalDate,
    val level: DikcizLogLevel,
    val component: String,
    val event: String,
    val fields: Map<String, Any>,
    val retentionDays: Int,
    val maxTotalBytes: Long,
)

/**
 * Bounded single-writer queue for one log directory.
 *
 * Previously every record opened the daily file and called
 * `fd.sync()` on the caller's thread — often the main thread.
 * Now callers timestamp and enqueue; one daemon writer thread
 * serializes, appends and syncs in batches: `fd.sync()` when a
 * batch contains warn/error, when 250 ms have passed since the
 * last sync with data outstanding, or at a flush barrier.
 * Ordering is enqueue order across every logger sharing the
 * directory. The queue is bounded: under overflow debug/info
 * records drop first, warn/error evict the oldest debug/info
 * (then the oldest record), and drops are counted. A flush
 * barrier is never dropped and its latch is released in a
 * finally even when the batch fails. The writer loop catches
 * Throwable per batch, failed records count as dropped, and a
 * dead writer thread is restarted on the next enqueue/flush:
 * logging failures can lose records, never the writer.
 */
internal class DikcizAsyncLogWriter(
    private val directory: File,
    private val serialize: (DikcizLogRecord) -> String,
    private val capacity: Int = DEFAULT_CAPACITY,
    private val syncIntervalMilliseconds: Long =
        DEFAULT_SYNC_INTERVAL_MILLISECONDS,
) {
    private sealed interface Entry {
        class Record(val record: DikcizLogRecord) : Entry
        class Barrier(val latch: CountDownLatch) : Entry
    }

    private val lock = Object()
    private val queue = ArrayDeque<Entry>()
    private val dropped = AtomicLong(0)

    @Volatile
    private var writerThread: Thread? = null

    // Writer-thread confined stream state.
    private var stream: FileOutputStream? = null
    private var streamDate: LocalDate? = null
    private var lastSyncAtMilliseconds = 0L

    @Volatile
    private var unsynced = false
    private var lastCleanupKey: String? = null

    fun droppedRecords(): Long = dropped.get()

    fun enqueue(record: DikcizLogRecord) {
        synchronized(lock) {
            if (queue.size >= capacity) {
                val evictable = queue.firstOrNull {
                    it is Entry.Record &&
                        it.record.level.priority <
                        DikcizLogLevel.Warn.priority
                }
                when {
                    evictable != null -> {
                        queue.remove(evictable)
                        dropped.incrementAndGet()
                    }
                    record.level.priority < DikcizLogLevel.Warn.priority -> {
                        // Full of warn/error and barriers: the new
                        // low-priority record is the one dropped.
                        dropped.incrementAndGet()
                        return
                    }
                    else -> {
                        val oldest = queue.firstOrNull {
                            it is Entry.Record
                        }
                        if (oldest != null) {
                            queue.remove(oldest)
                            dropped.incrementAndGet()
                        }
                    }
                }
            }
            queue.addLast(Entry.Record(record))
            ensureWriterLocked()
            lock.notifyAll()
        }
    }

    /**
     * Barrier: true once every record enqueued before this call
     * is written and synced. Never blocks the writer thread
     * itself (crash capture from a logging failure must not
     * deadlock).
     */
    fun flush(timeoutMilliseconds: Long): Boolean {
        if (Thread.currentThread() === writerThread) return true
        val latch = CountDownLatch(1)
        synchronized(lock) {
            // Nothing queued, nothing unsynced and no live writer
            // (never started, or died): already flushed. A dead
            // writer with queued/unsynced work falls through and
            // ensureWriterLocked restarts it for the barrier.
            if (queue.isEmpty() && !unsynced &&
                writerThread?.isAlive != true
            ) {
                return true
            }
            // Make room without dropping the barrier: evict
            // low-priority records first.
            while (queue.size >= capacity) {
                val evictable = queue.firstOrNull {
                    it is Entry.Record &&
                        it.record.level.priority <
                        DikcizLogLevel.Warn.priority
                } ?: break
                queue.remove(evictable)
                dropped.incrementAndGet()
            }
            queue.addLast(Entry.Barrier(latch))
            ensureWriterLocked()
            lock.notifyAll()
        }
        return try {
            latch.await(timeoutMilliseconds, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
    }

    private fun ensureWriterLocked() {
        // Restart a dead writer: a non-null thread reference is
        // not proof of life, and a writer that died (interrupt,
        // fatal error escaping the loop) must not silently take
        // every later record and flush barrier with it.
        if (writerThread?.isAlive == true) return
        writerThread = Thread(::runWriter, "dikciz-log-writer").apply {
            isDaemon = true
            start()
        }
    }

    private fun runWriter() {
        while (true) {
            try {
                val batch = mutableListOf<Entry>()
                synchronized(lock) {
                    while (queue.isEmpty()) {
                        val waitMilliseconds = syncWaitMilliseconds()
                        if (waitMilliseconds == 0L) break
                        if (waitMilliseconds < 0) {
                            lock.wait()
                        } else {
                            lock.wait(waitMilliseconds)
                        }
                    }
                    while (queue.isNotEmpty() &&
                        batch.size < MAXIMUM_BATCH
                    ) {
                        batch.add(queue.removeFirst())
                    }
                }
                if (batch.isEmpty()) {
                    // Sync deadline reached with data outstanding.
                    syncStream()
                    continue
                }
                processBatch(batch)
            } catch (_: InterruptedException) {
                // Interrupted idle writer exits; clear the slot so
                // the next enqueue/flush restarts a writer instead
                // of queueing behind a dead thread.
                Thread.currentThread().interrupt()
                synchronized(lock) {
                    if (writerThread === Thread.currentThread()) {
                        writerThread = null
                    }
                }
                return
            } catch (_: Throwable) {
                // The writer cannot die: a fatal error escaping a
                // batch (serialization, stream, cleanup) is
                // counted with the dropped records in
                // processBatch/writeRecord and the loop continues
                // with the next batch. A short pause keeps a
                // persistently failing stream from hot-spinning.
                runCatching { Thread.sleep(WRITER_FAILURE_PAUSE_MS) }
            }
        }
    }

    /** -1 wait forever, 0 sync now, else milliseconds to deadline. */
    private fun syncWaitMilliseconds(): Long {
        if (!unsynced) return -1
        val elapsed = System.currentTimeMillis() - lastSyncAtMilliseconds
        val remaining = syncIntervalMilliseconds - elapsed
        return if (remaining <= 0) 0 else remaining
    }

    private fun processBatch(batch: List<Entry>) {
        var urgent = false
        try {
            batch.forEach { entry ->
                when (entry) {
                    is Entry.Record -> {
                        if (entry.record.level.priority >=
                            DikcizLogLevel.Warn.priority
                        ) {
                            urgent = true
                        }
                        writeRecord(entry.record)
                    }
                    is Entry.Barrier -> {
                        try {
                            syncStream()
                        } finally {
                            entry.latch.countDown()
                        }
                    }
                }
            }
            if (urgent ||
                (unsynced && syncWaitMilliseconds() == 0L)
            ) {
                syncStream()
            }
        } catch (_: Throwable) {
            // Catch-all: nothing in a batch may kill the writer.
            // Per-record failures are already counted as dropped
            // in writeRecord; barriers are released in finally.
        } finally {
            // A barrier latch is released no matter how the batch
            // failed; countDown past zero is a no-op.
            batch.forEach { entry ->
                if (entry is Entry.Barrier) entry.latch.countDown()
            }
        }
    }

    private fun writeRecord(record: DikcizLogRecord) {
        try {
            val output = streamFor(record)
            output.write(serialize(record).toByteArray(Charsets.UTF_8))
            unsynced = true
        } catch (exception: Throwable) {
            // A failed record (including an Error from
            // serialization) is dropped and counted, never thrown
            // into the writer loop; the next record retries the
            // stream.
            dropped.incrementAndGet()
            closeStream()
            runCatching {
                Log.e(record.component, "persistent log write failed", exception)
            }
        }
    }

    private fun streamFor(record: DikcizLogRecord): FileOutputStream {
        val existing = stream
        if (existing != null && streamDate == record.date) {
            return existing
        }
        closeStream()
        if (!directory.exists() && !directory.mkdirs()) {
            throw IllegalStateException("log directory unavailable")
        }
        cleanupIfNeeded(record)
        val opened = FileOutputStream(
            File(directory, "${record.date}.log"), true,
        )
        stream = opened
        streamDate = record.date
        return opened
    }

    private fun syncStream() {
        val output = stream ?: run {
            unsynced = false
            return
        }
        try {
            output.flush()
            output.fd.sync()
        } catch (_: Throwable) {
            closeStream()
        }
        lastSyncAtMilliseconds = System.currentTimeMillis()
        unsynced = false
    }

    private fun closeStream() {
        val output = stream ?: return
        stream = null
        streamDate = null
        try {
            output.flush()
            output.fd.sync()
        } catch (_: Throwable) {
            // Closing anyway.
        }
        try {
            output.close()
        } catch (_: Throwable) {
            // Closing anyway.
        }
        lastSyncAtMilliseconds = System.currentTimeMillis()
        unsynced = false
    }

    private fun cleanupIfNeeded(record: DikcizLogRecord) {
        val key = "${record.date}|${record.retentionDays}|" +
            record.maxTotalBytes
        if (lastCleanupKey == key) return
        lastCleanupKey = key
        val oldestRetained = record.date.minusDays(
            (record.retentionDays - 1).toLong(),
        )
        val files = directory.listFiles().orEmpty()
            .mapNotNull { file ->
                if (!file.isFile) return@mapNotNull null
                val match = LOG_FILE_NAME_PATTERN
                    .matchEntire(file.name) ?: return@mapNotNull null
                val date = try {
                    LocalDate.parse(
                        match.groupValues[1],
                        DateTimeFormatter.ISO_LOCAL_DATE,
                    )
                } catch (_: DateTimeParseException) {
                    return@mapNotNull null
                }
                file to date
            }
        files.filter { it.second < oldestRetained }
            .forEach { it.first.delete() }
        var totalBytes = files
            .filter { it.second >= oldestRetained }
            .sumOf { it.first.length() }
        files.filter { it.second >= oldestRetained }
            .sortedBy { it.second }
            .filter { it.second != record.date }
            .forEach { (file, _) ->
                if (totalBytes <= record.maxTotalBytes) return@forEach
                val bytes = file.length()
                if (file.delete()) totalBytes -= bytes
            }
    }

    companion object {
        const val DEFAULT_CAPACITY = 1_024
        const val DEFAULT_SYNC_INTERVAL_MILLISECONDS = 250L
        private const val MAXIMUM_BATCH = 256
        private const val WRITER_FAILURE_PAUSE_MS = 10L
        private val LOG_FILE_NAME_PATTERN =
            Regex("^(\\d{4}-\\d{2}-\\d{2})\\.log$")
    }
}
