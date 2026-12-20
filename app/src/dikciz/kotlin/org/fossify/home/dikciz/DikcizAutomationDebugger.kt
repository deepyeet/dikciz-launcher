package org.fossify.home.dikciz

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** Bounded causal metadata. Event payloads remain in the permission-checked journal. */
internal object DikcizAutomationDebugger {
    const val TYPE_HISTORY = "automationHistory"
    const val TYPE_EVENT = "automationHistoryEvent"
    private const val MAXIMUM_RECORDS = 20000
    private const val RETENTION_DAYS = 7
    private const val RETENTION_MILLISECONDS = RETENTION_DAYS * 86400000L
    private const val MAXIMUM_NAME = 160
    @Volatile private var store: Store? = null
    private var nextPruneAt = 0L
    private var recordsSincePrune = 0
    private const val PRUNE_RECORD_INTERVAL = 128
    private const val PRUNE_INTERVAL_MILLISECONDS = 60000L
    private val current = ThreadLocal<Span?>()

    data class Span(val id: String, val traceId: String, val previous: Span?, var outcome: String = "completed", var code: String? = null)

    @Synchronized fun attach(context: Context) {
        if (store != null) return
        store = Store(context.applicationContext)
        database().execSQL("UPDATE history SET outcome = 'interrupted', code = 'process_restarted' WHERE outcome = 'running'")
    }

    fun parent(): String? = current.get()?.id
    fun capture(): Span? = current.get()?.let { Span(it.id, it.traceId, null) }
    fun <T> withParent(parent: Span?, action: () -> T): T {
        val previous = current.get()
        current.set(parent)
        try { return action() } finally { current.set(previous) }
    }

    fun begin(kind: String, name: String, revision: String? = null, event: JSONObject? = null, trigger: String? = null): Span? {
        if (store == null) return null
        val previous = current.get()
        val id = UUID.randomUUID().toString()
        val span = Span(id, previous?.traceId ?: id, previous)
        synchronized(this) {
            prune()
            database().insertOrThrow("history", null, ContentValues().apply {
                put("id", id); put("trace_id", span.traceId); put("parent_id", previous?.id)
                put("kind", kind); put("name", name.take(MAXIMUM_NAME)); put("revision", revision); put("trigger", trigger?.take(MAXIMUM_NAME))
                put("started", System.currentTimeMillis()); put("finished", 0); put("outcome", "running")
                put("journal_id", event?.optString("journalId")); put("sequence", event?.optLong("sequence"))
            })
        }
        current.set(span)
        return span
    }

    fun mark(outcome: String, code: String? = null) {
        current.get()?.let { it.outcome = outcome; it.code = code?.take(MAXIMUM_NAME) }
    }

    fun finish(span: Span?, outcome: String? = null, code: String? = null) {
        if (span == null) return
        try {
            synchronized(this) {
                database().update("history", ContentValues().apply {
                    put("finished", System.currentTimeMillis()); put("outcome", outcome ?: span.outcome)
                    put("code", (code ?: span.code)?.take(MAXIMUM_NAME))
                }, "id = ?", arrayOf(span.id))
            }
        } finally { current.set(span.previous) }
    }

    // detekt: boundary-rethrow - any action failure is marked failed by class, then rethrown unchanged
    @Suppress("TooGenericExceptionCaught")
    fun <T> dispatch(reference: JSONObject, name: String, action: () -> T): T {
        val span = begin("event", name, event = reference)
        try { return action() }
        catch (exception: Exception) { mark("failed", exception.javaClass.simpleName); throw exception }
        finally { finish(span) }
    }

    fun revision(source: String): String =
        DikcizCanonicalJson.sha256Hex(source.toByteArray(Charsets.UTF_8))

    fun execute(
        context: Context,
        type: String,
        request: JSONObject,
        actor: DikcizActor? = DikcizActorContext.current(),
    ): JSONObject {
        attach(context)
        if (type == TYPE_HISTORY) return history(request)
        return retainedEvent(
            context, request.getString("recordId"), actor,
        )
    }

    @Synchronized private fun history(request: JSONObject): JSONObject {
        prune(force = true)
        val filters = mutableListOf<String>()
        val args = mutableListOf<String>()
        for ((key, column) in mapOf("kind" to "kind", "name" to "name", "outcome" to "outcome", "traceId" to "trace_id", "recordId" to "id")) {
            if (request.has(key)) { filters.add("$column = ?"); args.add(request.getString(key)) }
        }
        val where = if (filters.isEmpty()) "" else " WHERE " + filters.joinToString(" AND ")
        val limit = request.optInt("limit", DikcizNativeCommands.DEFAULT_LIMIT)
        val offset = request.optInt("offset", 0)
        val db = database()
        db.beginTransactionNonExclusive()
        try {
            val total = db.rawQuery("SELECT COUNT(*) FROM history INDEXED BY history_filter$where", args.toTypedArray()).use { it.moveToFirst(); it.getInt(0) }
            val rows = JSONArray()
            db.rawQuery("SELECT id, trace_id, parent_id, kind, name, revision, started, finished, outcome, code, journal_id, sequence, trigger FROM history$where ORDER BY started DESC, rowid DESC LIMIT ? OFFSET ?",
                (args + listOf(limit.toString(), offset.toString())).toTypedArray()).use { cursor ->
                while (cursor.moveToNext()) {
                    val row = JSONObject()
                    listOf("id", "traceId", "parentId", "kind", "name", "sourceRevision").forEachIndexed { index, key -> row.put(key, cursor.getString(index) ?: JSONObject.NULL) }
                    row.put("startedAt", cursor.getLong(6)).put("finishedAt", cursor.getLong(7)).put("outcome", cursor.getString(8))
                        .put("code", cursor.getString(9) ?: JSONObject.NULL).put("journalId", cursor.getString(10) ?: JSONObject.NULL)
                        .put("sequence", if (cursor.isNull(11)) JSONObject.NULL else cursor.getLong(11))
                    row.put("trigger", cursor.getString(12) ?: JSONObject.NULL)
                    rows.put(row)
                }
            }
            db.setTransactionSuccessful()
            return JSONObject().put("items", rows).put("total", total).put("limit", limit).put("offset", offset)
                .put("hasMore", offset.toLong() + rows.length() < total).put("retentionDays", RETENTION_DAYS).put("maximumRecords", MAXIMUM_RECORDS)
                .put("payloadRetention", "Event payloads have separate journal time, count and byte limits. Old payloads may be expired.")
                .put("scope", "Dispatched events, widget/action handlers and shared commands since this feature was installed. No request arguments or results.")
        } finally { db.endTransaction() }
    }

    private fun retainedEvent(
        context: Context,
        id: String,
        actor: DikcizActor?,
    ): JSONObject {
        val row = history(JSONObject().put("recordId", id)).getJSONArray("items").optJSONObject(0)
            ?: DikcizNativeCommands.failure("automation_history_missing", "This history record has expired or does not exist")
        if (row.getString("kind") != "event") DikcizNativeCommands.invalid("Choose an event record")
        // Retained replay rechecks gate/dormant/hidden for the
        // requesting actor, never for nobody (T7 review B2).
        return DikcizEventJournal.replay(
            context, row.getString("journalId"),
            row.getLong("sequence"), actor,
        )
    }



    private fun prune(force: Boolean = false) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && now < nextPruneAt && ++recordsSincePrune < PRUNE_RECORD_INTERVAL) return
        recordsSincePrune = 0
        nextPruneAt = now + PRUNE_INTERVAL_MILLISECONDS
        database().delete("history", "started < ? AND outcome != 'running'", arrayOf((System.currentTimeMillis() - RETENTION_MILLISECONDS).toString()))
        database().execSQL("DELETE FROM history WHERE rowid IN (SELECT rowid FROM history WHERE outcome != 'running' ORDER BY started DESC, rowid DESC LIMIT -1 OFFSET ?)", arrayOf(MAXIMUM_RECORDS))
    }

    private fun database() = requireNotNull(store).writableDatabase
    private class Store(context: Context) : SQLiteOpenHelper(context, "dikciz-automation-history.db", null, 2) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE history(id TEXT PRIMARY KEY, trace_id TEXT NOT NULL, parent_id TEXT, kind TEXT NOT NULL, name TEXT NOT NULL, revision TEXT, started INTEGER NOT NULL, finished INTEGER NOT NULL, outcome TEXT NOT NULL, code TEXT, journal_id TEXT, sequence INTEGER, trigger TEXT)")
            db.execSQL("CREATE INDEX history_filter ON history(kind, name, outcome, trace_id, id)")
            db.execSQL("CREATE INDEX history_time ON history(started)")
            db.execSQL("CREATE INDEX history_trace ON history(trace_id, started)")
            db.execSQL("CREATE INDEX history_name ON history(name, started)")
        }
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            check(oldVersion == 1 && newVersion == 2)
            db.execSQL("ALTER TABLE history ADD COLUMN trigger TEXT")
            db.execSQL("CREATE INDEX history_filter ON history(kind, name, outcome, trace_id, id)")
        }
    }

    private fun text(maximum: Int = MAXIMUM_NAME) = JSONObject().put("type", "string").put("maxLength", maximum)
    private fun integer(minimum: Int, maximum: Int) = JSONObject().put("type", "integer").put("minimum", minimum).put("maximum", maximum)


    val DEFINITIONS = listOf(
        DikcizNativeCommands.Definition(TYPE_HISTORY, "frecency_automation_history",
            "Browse persistent causal automation metadata with seven-day/20000-record retention. Exact optional kind/name/outcome/traceId/recordId filters; newest first, limit/offset pagination. Links event to handler and command via traceId and parentId. No request arguments or payloads. Payload retention is separate. History starts at installation; it is not an audit of every Android action. Script simulation was removed with the script runtime in 0.97.0.",
            mapOf("limit" to integer(1, DikcizNativeCommands.MAXIMUM_LIMIT), "offset" to integer(0, DikcizNativeCommands.MAXIMUM_OFFSET), "kind" to text(), "name" to text(), "outcome" to text(), "traceId" to text(36), "recordId" to text(36))),
        DikcizNativeCommands.Definition(TYPE_EVENT, "frecency_automation_history_event",
            "Read a retained event payload by automationHistory event recordId. This grant discloses all event sources; current Android source permissions are rechecked. Expired, omitted or restarted journal payloads fail explicitly.", mapOf("recordId" to text(36)), setOf("recordId"))
    )
    val TYPES = setOf(TYPE_HISTORY, TYPE_EVENT)
}
