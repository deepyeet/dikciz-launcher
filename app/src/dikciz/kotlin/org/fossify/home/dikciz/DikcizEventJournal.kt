package org.fossify.home.dikciz

import android.content.Context
import android.os.SystemClock
import java.util.ArrayDeque
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** Durable replay records only events that the automation bus actually dispatches. */
internal object DikcizEventJournal {
    const val TYPE_STATUS = "eventJournalStatus"
    const val TYPE_READ = "eventJournalRead"
    const val TYPE_CONFIGURE = "eventJournalConfigure"
    const val TYPE_CONSUMER_READ = "eventConsumerRead"
    const val TYPE_CONSUMER_ACK = "eventConsumerAck"
    const val TYPE_CONSUMERS = "eventConsumersList"
    const val TYPE_CONSUMER_FORGET = "eventConsumerForget"
    private const val DEFAULT_EVENTS = 2048
    private const val DEFAULT_BUFFER = 8_388_608
    private const val DEFAULT_RETENTION = 60
    private const val MAXIMUM_EVENT_BYTES = 65_536
    private const val MAXIMUM_PAGE_BYTES = 262_144
    private const val MINUTE_MILLISECONDS = 60_000L
    private const val MAXIMUM_CURSOR = 9_007_199_254_740_991L
    private const val MAXIMUM_FILTERS = 32
    private val lock = Object()
    private var journalId = UUID.randomUUID().toString()
    private var storage: DikcizEventStorage? = null
    private val entries = ArrayDeque<Entry>()
    private var maximumEvents = DEFAULT_EVENTS
    private var bufferBytes = DEFAULT_BUFFER
    private var retentionMinutes = DEFAULT_RETENTION
    private var retainedBytes = 0
    private var nextSequence = 1L
    private var evictedEvents = 0L

    private data class Entry(
        val sequence: Long,
        val name: String,
        val capturedAt: Long,
        val serialized: String,
        val bytes: Int,
        val type: DikcizAutomationEventType,
        val precision: DikcizLocationPrecision?,
        val sensorType: Int?,
        val omitted: Boolean,
    )

    fun attach(context: Context) = synchronized(lock) {
        if (storage != null) return@synchronized
        val saved = DikcizEventStorage(context.applicationContext)
        val state = saved.state()
        journalId = state.getString("journalId")
        nextSequence = state.getLong("nextSequence")
        maximumEvents = state.optInt("maximumEvents", DEFAULT_EVENTS)
        bufferBytes = state.optInt("bufferBytes", DEFAULT_BUFFER)
        retentionMinutes = state.optInt("retentionMinutes", DEFAULT_RETENTION)
        for (document in saved.entries()) {
            val entry = Entry(document.getLong("sequence"), document.getString("name"),
                document.getLong("capturedAt"), document.getString("serialized"), document.getInt("bytes"),
                DikcizAutomationEventType.valueOf(document.getString("eventType")),
                document.optString("precision").takeIf(String::isNotEmpty)?.let(DikcizLocationPrecision::valueOf),
                if (document.isNull("sensorType")) null else document.getInt("sensorType"), document.getBoolean("omitted"))
            entries.addLast(entry)
            retainedBytes += entry.bytes
        }
        storage = saved
        prune()
    }

    private fun persist(entry: Entry? = null) {
        val document = entry?.let {
            JSONObject().put("sequence", it.sequence).put("name", it.name).put("capturedAt", it.capturedAt)
                .put("serialized", it.serialized).put("bytes", it.bytes).put("eventType", it.type.name)
                .put("precision", it.precision?.name ?: "").put("sensorType", it.sensorType ?: JSONObject.NULL)
                .put("omitted", it.omitted)
        }
        storage?.save(JSONObject().put("journalId", journalId).put("nextSequence", nextSequence)
            .put("maximumEvents", maximumEvents).put("bufferBytes", bufferBytes).put("retentionMinutes", retentionMinutes),
            document, firstSequence())
    }

    // Content fields never enter durable journal storage (design B8,
    // §4.3): notification/calendar/clipboard/media title and body text
    // and live action tokens (redeemable authority, 60-second life)
    // stay on the live, capability-gated dispatch only. The journal is
    // a metadata feed; content reads go through their own commands.
    private val JOURNAL_STRIPPED_KEYS = setOf(
        "actionTokens", "title", "text", "textTruncated", "description",
        "location", "messages", "album", "artist",
    )

    fun append(event: DikcizAutomationEvent): JSONObject {
        val journalEvent = if (JOURNAL_STRIPPED_KEYS.any(event.payload::has)) {
            event.copy(
                payload = JSONObject(event.payload.toString()).apply {
                    JOURNAL_STRIPPED_KEYS.forEach(::remove)
                },
            )
        } else {
            event
        }
        val document = journalEvent.toDocument().toString()
        val bytes = document.toByteArray(Charsets.UTF_8).size
        synchronized(lock) {
            val sequence = nextSequence++
            val omitted = bytes > MAXIMUM_EVENT_BYTES
            val serialized = if (omitted) {
                JSONObject().put("type", event.name).put("omitted", true)
                    .put("reason", "event_too_large").put("originalBytes", bytes).toString()
            } else {
                document
            }
            val entry = Entry(
                sequence, event.name, System.currentTimeMillis(), serialized, serialized.toByteArray(Charsets.UTF_8).size,
                event.type, event.locationPrecision,
                if (event.type == DikcizAutomationEventType.Sensor) event.payload.optInt("sensorType", -1) else null,
                omitted,
            )
            entries.addLast(entry)
            retainedBytes += entry.bytes
            prune(persistChanges = false)
            persist(entry.takeIf { it.sequence >= firstSequence() })
            lock.notifyAll()
            return JSONObject().put("journalId", journalId).put("sequence", sequence)
        }
    }

    fun execute(context: Context, logger: DikcizLogger, type: String, request: JSONObject, actor: DikcizActor? = null): JSONObject {
        if (type == TYPE_READ) return read(context, logger, request, actor)
        // Change-feed-only actors get actor-namespaced consumers: a
        // scoped token cannot ack, forget or enumerate another
        // actor's (or the owner's) durable cursors.
        val consumerPrefix = if (changeFeedOnly(actor)) {
            "v2:${actor?.effective?.label}:"
        } else {
            ""
        }
        fun consumerName(): String = consumerPrefix + request.getString("name")
        if (type == TYPE_CONSUMER_READ) {
            val cursor = synchronized(lock) { requireNotNull(storage).cursor(consumerName()) }
            val replay = JSONObject(request.toString()).put("journalId", journalId).put("cursor", cursor)
            validate(TYPE_READ, replay)
            return read(context, logger, replay, actor)
                .put("consumer", request.getString("name")).put("acknowledgedCursor", cursor)
        }
        synchronized(lock) {
            if (type == TYPE_CONSUMERS) {
                val rows = requireNotNull(storage).consumers()
                    .filter {
                        consumerPrefix.isEmpty() ||
                            it.optString("name").startsWith(consumerPrefix)
                    }
                    .map {
                        if (consumerPrefix.isEmpty()) it else JSONObject(it.toString())
                            .put(
                                "name",
                                it.optString("name").removePrefix(consumerPrefix),
                            )
                    }
                return DikcizNativeCommands.page(rows, request).put("total", rows.size)
            }
            if (type == TYPE_CONSUMER_ACK) {
                val cursor = request.getLong("cursor")
                if (cursor >= nextSequence) DikcizNativeCommands.invalid("Cannot acknowledge a future event")
                requireNotNull(storage).acknowledge(consumerName(), cursor)
                return JSONObject().put("name", request.getString("name")).put("cursor", cursor).put("journalId", journalId)
            }
            if (type == TYPE_CONSUMER_FORGET) {
                requireNotNull(storage).forget(consumerName())
                return JSONObject().put("name", request.getString("name")).put("forgotten", true)
            }
            if (type == TYPE_CONFIGURE) {
                maximumEvents = request.optInt("maximumEvents", maximumEvents)
                bufferBytes = request.optInt("bufferBytes", bufferBytes)
                retentionMinutes = request.optInt("retentionMinutes", retentionMinutes)
            }
            prune()
            if (type == TYPE_CONFIGURE) persist()
            lock.notifyAll()
            return status()
        }
    }

    private fun read(context: Context, logger: DikcizLogger, request: JSONObject, actor: DikcizActor? = null): JSONObject {
        val cursor = request.optLong("cursor", 0)
        val wait = request.optLong("waitMilliseconds", 0)
        val requestedFilter = request.optJSONArray("eventTypes")?.let { values ->
            (0 until values.length()).map { values.getString(it) }.toSet()
        }.orEmpty()
        // Change-feed-only consumers (events.read.v2 without the full
        // events.read bundle or an explicit consumer grant) see exactly
        // the journal-always metadata set, whatever filter they pass:
        // the restriction intersects, never widens (G1).
        val changeFeedOnly = changeFeedOnly(actor)
        val filter = if (changeFeedOnly) {
            if (requestedFilter.isEmpty()) DikcizChangeFeed.JOURNAL_ALWAYS_NAMES
            else requestedFilter intersect DikcizChangeFeed.JOURNAL_ALWAYS_NAMES
        } else {
            requestedFilter
        }
        val selected = mutableListOf<Entry>()
        val response: JSONObject
        synchronized(lock) {
            if (request.getString("journalId") != journalId) {
                DikcizNativeCommands.failure("event_journal_restarted", "The event journal changed; read eventJournalStatus and choose a new cursor")
            }
            if (cursor >= nextSequence) DikcizNativeCommands.invalid("Event cursor is ahead of this journal")
            val deadline = SystemClock.elapsedRealtime() + wait
            while (true) {
                prune()
                val gap = cursor < firstSequence() - 1
                val matching = entries.any { it.sequence > cursor && matches(it, filter, changeFeedOnly) }
                val remaining = deadline - SystemClock.elapsedRealtime()
                if (gap || matching || remaining <= 0) break
                val untilExpiry = entries.peekFirst()?.let {
                    it.capturedAt + retentionMinutes * MINUTE_MILLISECONDS - System.currentTimeMillis()
                } ?: remaining
                lock.wait(minOf(remaining, maxOf(1L, untilExpiry)))
            }
            var nextCursor = maxOf(cursor, firstSequence() - 1)
            var bytes = 0
            var hasMore = false
            val limit = request.optInt("limit", DikcizNativeCommands.DEFAULT_LIMIT)
            for (entry in entries) {
                if (entry.sequence <= cursor) continue
                if (matches(entry, filter, changeFeedOnly)) {
                    if (selected.size >= limit || bytes + entry.bytes > MAXIMUM_PAGE_BYTES) {
                        hasMore = true
                        break
                    }
                    selected.add(entry)
                    bytes += entry.bytes
                }
                nextCursor = entry.sequence
            }
            response = status().put("events", JSONArray()).put("nextCursor", nextCursor)
                .put("hasMore", hasMore).put("historyGap", cursor < firstSequence() - 1)
                .put("lostEvents", maxOf(0L, firstSequence() - cursor - 1))
                .put("omittedEvents", selected.count { it.omitted })
        }
        val access = DikcizEventReplayAccess(context, logger)
        val rows = JSONArray()
        for (entry in selected) {
            if (!entry.omitted) access.require(entry.type, entry.precision, entry.sensorType)
            rows.put(JSONObject().put("sequence", entry.sequence).put("event", JSONObject(entry.serialized)))
        }
        return response.put("events", rows)
    }

    fun replay(context: Context, expectedJournal: String, sequence: Long): JSONObject {
        val entry = synchronized(lock) {
            prune()
            if (expectedJournal != journalId) DikcizNativeCommands.failure("event_journal_restarted", "Recorded event belongs to a different journal")
            entries.firstOrNull { it.sequence == sequence }
                ?: DikcizNativeCommands.failure("event_payload_expired", "This event payload is no longer retained")
        }
        if (entry.omitted) DikcizNativeCommands.failure("event_payload_omitted", "The original event exceeded the journal byte limit")
        DikcizEventReplayAccess(context, DikcizLogger("DikcizReplay", HomeConfigStore(context).logDirectory))
            .require(entry.type, entry.precision, entry.sensorType)
        return JSONObject(entry.serialized)
    }

    private fun matches(
        entry: Entry,
        filter: Set<String>,
        changeFeedOnly: Boolean = false,
    ): Boolean =
        // An empty change-feed intersection matches nothing; an empty
        // unrestricted filter matches everything.
        if (changeFeedOnly) entry.name in filter
        else filter.isEmpty() || entry.name in filter

    /**
     * True when this actor's journal authority is the change-feed
     * bundle only. Owner, full events.read holders, explicit
     * command.eventJournalRead/eventConsumerRead holders and local
     * script actors (bucket-gated by the pipeline) keep full reads.
     */
    internal fun changeFeedOnly(actor: DikcizActor?): Boolean {
        val effective = actor?.effective ?: return false
        if (effective.isOwner) return false
        val access = effective.access ?: return false
        if (DikcizRemotePolicy.PERMISSION_EVENTS_READ in access.permissions) return false
        if (DikcizRemoteCapabilities.permits(access, TYPE_READ, null) ||
            DikcizRemoteCapabilities.permits(access, TYPE_CONSUMER_READ, null)
        ) {
            return false
        }
        return DikcizRemotePolicy.PERMISSION_EVENTS_READ_V2 in access.permissions
    }

    private fun firstSequence(): Long = entries.peekFirst()?.sequence ?: nextSequence

    private fun prune(persistChanges: Boolean = true) {
        val previousFirst = firstSequence()
        val oldest = System.currentTimeMillis() - retentionMinutes * MINUTE_MILLISECONDS
        while (entries.isNotEmpty() &&
            (entries.size > maximumEvents || retainedBytes > bufferBytes || entries.first.capturedAt <= oldest)) {
            retainedBytes -= entries.removeFirst().bytes
            evictedEvents++
        }
        if (persistChanges && previousFirst != firstSequence()) persist()
    }

    private fun status(): JSONObject = JSONObject()
        .put("journalId", journalId).put("firstSequence", firstSequence()).put("lastSequence", nextSequence - 1)
        .put("retainedEvents", entries.size).put("retainedBytes", retainedBytes).put("evictedEvents", evictedEvents)
        .put("maximumEvents", maximumEvents).put("bufferBytes", bufferBytes).put("retentionMinutes", retentionMinutes)
        .put("maximumEventBytes", MAXIMUM_EVENT_BYTES).put("maximumPageBytes", MAXIMUM_PAGE_BYTES)
        .put("persistence", "sqlite")
        .put("journalAlwaysTypes", JSONArray(DikcizChangeFeed.JOURNAL_ALWAYS_NAMES.sorted()))
        .put("contentFieldsJournaled", false)

    private val LIMITS = mapOf(
        "maximumEvents" to integer(1, 16384),
        "bufferBytes" to integer(MAXIMUM_EVENT_BYTES.toLong(), 33_554_432),
        "retentionMinutes" to integer(1, 1440),
    )
    val DEFINITIONS = listOf(
        DikcizNativeCommands.Definition(TYPE_CONSUMER_READ, "dikciz_event_consumer_read",
            "Read durable events after a named consumer's last acknowledged cursor. Reading never acknowledges. Reconnects and process restarts retain the epoch and cursor. Inspect historyGap before continuing. Requires the matching explicit operation grant or the events.read.v2 change-feed bundle (journal-always metadata types only) for scoped remote clients.",
            mapOf("name" to text(80), "limit" to integer(1, 200), "waitMilliseconds" to integer(0, 30000),
                "eventTypes" to JSONObject().put("type", "array").put("minItems", 1).put("maxItems", MAXIMUM_FILTERS)
                    .put("uniqueItems", true).put("items", text(128))), setOf("name")),
        DikcizNativeCommands.Definition(TYPE_CONSUMER_ACK, "dikciz_event_consumer_ack",
            "Persist a named consumer cursor after successful handling. Cursor must not move backwards or beyond the last dispatched event. Does not run actions. Requires the matching explicit operation grant for scoped remote clients.",
            mapOf("name" to text(80), "cursor" to integer(0, MAXIMUM_CURSOR)), setOf("name", "cursor"), readOnly = false),
        DikcizNativeCommands.Definition(TYPE_CONSUMERS, "dikciz_event_consumers_list",
            "List durable named event consumer cursors. Requires the matching explicit operation grant for scoped remote clients.", mapOf("limit" to integer(1, 200), "offset" to integer(0, 1000000))),
        DikcizNativeCommands.Definition(TYPE_CONSUMER_FORGET, "dikciz_event_consumer_forget",
            "Delete one consumer's acknowledgement. A subsequent read starts at zero and may report an expired history gap. Requires the matching explicit operation grant for scoped remote clients.",
            mapOf("name" to text(80)), setOf("name"), readOnly = false),
        DikcizNativeCommands.Definition(TYPE_STATUS, "dikciz_event_journal_status",
            "Read durable automation-event replay epoch, cursors, retention and memory limits. Reading does not activate native subscriptions.", emptyMap()),
        DikcizNativeCommands.Definition(TYPE_READ, "dikciz_event_journal_read",
            "Replay actual automation events after cursor in the required journalId epoch. Optional exact eventTypes filters, bounded long polling and pagination work across every ordinary binding. Inspect historyGap/lostEvents and per-event omitted markers. Current Android source access is rechecked before returning retained payloads.",
            mapOf("journalId" to text(36), "cursor" to integer(0, MAXIMUM_CURSOR).put("default", 0),
                "limit" to integer(1, DikcizNativeCommands.MAXIMUM_LIMIT.toLong()).put("default", DikcizNativeCommands.DEFAULT_LIMIT),
                "waitMilliseconds" to integer(0, 30000).put("default", 0),
                "eventTypes" to JSONObject().put("type", "array").put("minItems", 1).put("maxItems", MAXIMUM_FILTERS)
                    .put("uniqueItems", true).put("items", text(128))), setOf("journalId")),
        DikcizNativeCommands.Definition(TYPE_CONFIGURE, "dikciz_event_journal_configure",
            "Adjust durable replay count, byte and age limits. Defaults are 2048 events, 8 MiB and 60 minutes. Lower limits immediately evict old history; limits persist across process death. Does not change native sensor/location subscriptions.",
            LIMITS, readOnly = false),
    )
    val TYPES = setOf(TYPE_STATUS, TYPE_READ, TYPE_CONFIGURE, TYPE_CONSUMER_READ, TYPE_CONSUMER_ACK, TYPE_CONSUMERS, TYPE_CONSUMER_FORGET)

    fun validate(type: String, request: JSONObject) {
        if (type in setOf(TYPE_CONSUMER_READ, TYPE_CONSUMER_ACK, TYPE_CONSUMER_FORGET)) {
            if (!Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,79}").matches(request.getString("name"))) {
                DikcizNativeCommands.invalid("Invalid event consumer name")
            }
        }
        if (type != TYPE_READ) return
        val id = request.getString("journalId")
        if (!Regex("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}").matches(id)) {
            DikcizNativeCommands.invalid("Invalid event journal ID")
        }
        val filters = request.optJSONArray("eventTypes") ?: return
        if (filters.length() !in 1..MAXIMUM_FILTERS) DikcizNativeCommands.invalid("Event filters require 1 through 32 names")
        val seen = mutableSetOf<String>()
        for (index in 0 until filters.length()) {
            val value = filters.opt(index)
            if (value !is String || !DikcizAutomationEventNames.isValidCustomName(value) || !seen.add(value)) {
                DikcizNativeCommands.invalid("Event filters require unique exact event names")
            }
        }
    }

    private fun text(maximum: Int) = JSONObject().put("type", "string").put("maxLength", maximum)
    private fun integer(minimum: Long, maximum: Long) =
        JSONObject().put("type", "integer").put("minimum", minimum).put("maximum", maximum)
}
