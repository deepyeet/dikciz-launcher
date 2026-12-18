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
            // Re-strip on load: rows written before recursive
            // stripping (0.42.1) may carry nested content fields or
            // location coordinates. Unparseable rows drop fail-closed.
            val sanitized = sanitizeSerialized(document.getString("serialized"))
                ?: continue
            val entry = Entry(document.getLong("sequence"), document.getString("name"),
                document.getLong("capturedAt"), sanitized,
                sanitized.toByteArray(Charsets.UTF_8).size,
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

    // Known content fields never enter durable journal storage
    // (design B8, §4.3): notification/calendar/clipboard/media/SMS
    // title and body text, live action tokens (redeemable authority,
    // 60-second life) and location coordinates stay on the live,
    // capability-gated dispatch only. Stripping is recursive over
    // nested objects/arrays and key-normalized (case and separators
    // ignored), so a custom payload cannot smuggle content past the
    // top level as {nested:{title:...}} or {lat:...}. Arbitrary
    // custom-payload fields under other keys are retained — that is
    // the documented journal contract, not a content guarantee.
    // Content reads go through their own commands.
    internal val JOURNAL_STRIPPED_KEYS = setOf(
        "actionTokens", "actionToken", "title", "text", "textTruncated",
        "description", "location", "messages", "message", "album",
        "artist", "body", "latitude", "longitude", "lat", "lng", "lon",
        "coordinates", "coordinate",
        // Track duration fingerprints media content exactly as
        // title/artist/album do; it never enters retention.
        "durationMilliseconds",
    )

    private val JOURNAL_STRIPPED_NORMALIZED =
        JOURNAL_STRIPPED_KEYS.map(::normalizeJournalKey).toSet()

    private fun normalizeJournalKey(key: String): String =
        key.lowercase().filter { it.isLetterOrDigit() }

    /** Recursive copy with every stripped key removed at any depth. */
    internal fun stripForJournal(value: Any?): Any? = when (value) {
        is JSONObject -> JSONObject().apply {
            for (key in value.keys()) {
                if (normalizeJournalKey(key) in JOURNAL_STRIPPED_NORMALIZED) {
                    continue
                }
                put(key, stripForJournal(value.opt(key)))
            }
        }
        is JSONArray -> JSONArray().apply {
            for (index in 0 until value.length()) {
                put(stripForJournal(value.opt(index)))
            }
        }
        else -> value
    }

    internal fun stripPayloadForJournal(payload: JSONObject): JSONObject =
        stripForJournal(JSONObject(payload.toString())) as JSONObject

    /** Sanitizes one stored serialized document; null drops the row. */
    internal fun sanitizeSerialized(serialized: String): String? =
        runCatching {
            val document = JSONObject(serialized)
            val payload = document.optJSONObject("payload")
            if (payload != null) {
                document.put("payload", stripPayloadForJournal(payload))
            }
            document.toString()
        }.getOrNull()

    fun append(event: DikcizAutomationEvent): JSONObject {
        val journalEvent = event.copy(
            payload = stripPayloadForJournal(event.payload),
        )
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
        // Every non-owner actor gets actor-namespaced consumers: a
        // scoped token or commandAudit/commandChangeFeed script
        // cannot ack, forget or enumerate another actor's (or the
        // owner's) durable cursors.
        val consumerPrefix = consumerPrefix(actor)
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
            return status(actor)
        }
    }

    private fun read(context: Context, logger: DikcizLogger, request: JSONObject, actor: DikcizActor? = null): JSONObject {
        val cursor = request.optLong("cursor", 0)
        val wait = request.optLong("waitMilliseconds", 0)
        val requestedFilter = request.optJSONArray("eventTypes")?.let { values ->
            (0 until values.length()).map { values.getString(it) }.toSet()
        }.orEmpty()
        // Grant-epoch filtering (G1): the actor's epoch decides which
        // types exist for it, whatever filter it passes. Legacy
        // holders (events.read / explicit journal grant / script
        // commandAudit) never receive T2 feed types; change-feed-only
        // holders (events.read.v2 / commandChangeFeed alone) see
        // exactly the journal-always metadata set; both epochs or
        // the owner see the full journal. The restriction
        // intersects the requested filter, never widens it.
        val feedAccess = feedAccess(actor)
        // Demand lease: a long-poll that could actually return an
        // accessibilityWindow event arms the transitions tier for
        // the wait, so the event it is waiting for can occur.
        // Without it the idle service would never produce the
        // transition and every wait would time out. Deliverability
        // mirrors replay: feed epoch admits the type, Android
        // accessibility is enabled, and the actor passes the
        // gate/dormant check.
        val releaseJournalWait = if (wait > 0 &&
            matchesName(
                feedAccess,
                DikcizAutomationEventType.AccessibilityWindow.persistedValue,
                requestedFilter,
            ) &&
            DikcizAccessibilityAutomation.isEnabled(context) &&
            DikcizPrivileged.accessibilityAllowed(actor)
        ) {
            DikcizAccessibilityDemandCoordinator.acquireJournalWait(context)
        } else {
            null
        }
        try {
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
                val matching = entries.any { it.sequence > cursor && matches(it, requestedFilter, feedAccess) }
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
                if (matches(entry, requestedFilter, feedAccess)) {
                    if (selected.size >= limit || bytes + entry.bytes > MAXIMUM_PAGE_BYTES) {
                        hasMore = true
                        break
                    }
                    selected.add(entry)
                    bytes += entry.bytes
                }
                nextCursor = entry.sequence
            }
            response = status(actor).put("events", JSONArray()).put("nextCursor", nextCursor)
                .put("hasMore", hasMore).put("historyGap", cursor < firstSequence() - 1)
                .put("lostEvents", maxOf(0L, firstSequence() - cursor - 1))
                .put("omittedEvents", selected.count { it.omitted })
        }
        val access = DikcizEventReplayAccess(context, logger, actor)
        val rows = JSONArray()
        var withheld = 0
        for (entry in selected) {
            if (!entry.omitted) {
                access.require(entry.type, entry.precision, entry.sensorType)
                // Hidden/policy recheck per entry (T7 review
                // B2): entries the actor may no longer see are
                // omitted from the page, counted, and the cursor
                // still advances past them.
                if (!access.visible(
                        entry.type, entryPackage(entry.serialized),
                    )
                ) {
                    withheld++
                    continue
                }
            }
            rows.put(JSONObject().put("sequence", entry.sequence).put("event", JSONObject(entry.serialized)))
        }
        return response.put("events", rows)
            .put(
                "omittedEvents",
                response.optInt("omittedEvents") + withheld,
            )
        } finally {
            releaseJournalWait?.invoke()
        }
    }

    /**
     * T9: retained journal snapshot for app-state-machine
     * derivation. Entries are the stripped journal documents
     * (content fields already removed at append time); the caller
     * holds the appStateMachineStatus/Advance grant, which is the
     * authority for the derived per-app state. Bounded by journal
     * retention (events/bytes/minutes).
     */
    internal fun snapshotForPlaybooks(context: Context): JSONObject {
        attach(context)
        return synchronized(lock) {
            prune()
            val rows = JSONArray()
            val omitted = JSONArray()
            for (entry in entries) {
                if (entry.omitted) {
                    // T9 B3: omitted payloads are sequence gaps in
                    // derivation; report them instead of silently
                    // skipping, so a machine cursor crossing one
                    // resets instead of deriving past a lost event.
                    omitted.put(entry.sequence)
                    continue
                }
                rows.put(
                    JSONObject().put("sequence", entry.sequence)
                        .put("capturedAt", entry.capturedAt)
                        .put("event", JSONObject(entry.serialized)),
                )
            }
            JSONObject().put("journalId", journalId)
                .put("firstSequence", firstSequence())
                .put("lastSequence", nextSequence - 1)
                .put("omittedSequences", omitted)
                .put("events", rows)
        }
    }

    /** Package named by one retained serialized event, if any. */
    internal fun entryPackage(serialized: String): String? =
        runCatching {
            JSONObject(serialized).optJSONObject("payload")
                ?.optString("packageName")?.takeIf { it.isNotEmpty() }
        }.getOrNull()

    fun replay(
        context: Context,
        expectedJournal: String,
        sequence: Long,
        actor: DikcizActor? = DikcizActorContext.current(),
    ): JSONObject {
        val entry = synchronized(lock) {
            prune()
            if (expectedJournal != journalId) DikcizNativeCommands.failure("event_journal_restarted", "Recorded event belongs to a different journal")
            entries.firstOrNull { it.sequence == sequence }
                ?: DikcizNativeCommands.failure("event_payload_expired", "This event payload is no longer retained")
        }
        if (entry.omitted) DikcizNativeCommands.failure("event_payload_omitted", "The original event exceeded the journal byte limit")
        val access = DikcizEventReplayAccess(
            context,
            DikcizLogger(
                "DikcizReplay", HomeConfigStore(context).logDirectory,
            ),
            actor,
        )
        access.require(entry.type, entry.precision, entry.sensorType)
        if (!access.visible(entry.type, entryPackage(entry.serialized))) {
            // Reads as expired: a now-hidden entry's existence is
            // not confirmed to an actor without hidden authority.
            DikcizNativeCommands.failure(
                "event_payload_expired",
                "This event payload is no longer retained",
            )
        }
        return JSONObject(entry.serialized)
    }

    /** Journal authority by grant epoch (G1). */
    internal enum class FeedAccess {
        Full, FullV2, Legacy, ChangeFeedOnly, ChangeFeedV3Only, Denied,
    }

    internal fun feedAccess(actor: DikcizActor?): FeedAccess {
        val effective = actor?.effective ?: return FeedAccess.Denied
        if (effective.isOwner) return FeedAccess.Full
        if (effective.kind in setOf(DikcizActorKind.Script, DikcizActorKind.Rule)) {
            val legacy = "commandAudit" in effective.scriptGrants
            val feed = "commandChangeFeed" in effective.scriptGrants
            val feedT4 = "commandChangeFeedT4" in effective.scriptGrants
            return when {
                legacy && feedT4 -> FeedAccess.Full
                legacy && feed -> FeedAccess.FullV2
                feedT4 -> FeedAccess.ChangeFeedV3Only
                feed -> FeedAccess.ChangeFeedOnly
                legacy -> FeedAccess.Legacy
                else -> FeedAccess.Denied
            }
        }
        val access = effective.access ?: return FeedAccess.Denied
        val feed = DikcizRemotePolicy.PERMISSION_EVENTS_READ_V2 in access.permissions
        val feedV3 = DikcizRemotePolicy.PERMISSION_EVENTS_READ_V3 in access.permissions
        val legacy = DikcizRemotePolicy.PERMISSION_EVENTS_READ in access.permissions ||
            DikcizRemoteCapabilities.permits(access, TYPE_READ, null) ||
            DikcizRemoteCapabilities.permits(access, TYPE_CONSUMER_READ, null)
        return when {
            legacy && feedV3 -> FeedAccess.Full
            legacy && feed -> FeedAccess.FullV2
            feedV3 -> FeedAccess.ChangeFeedV3Only
            feed -> FeedAccess.ChangeFeedOnly
            legacy -> FeedAccess.Legacy
            else -> FeedAccess.Denied
        }
    }

    internal fun changeFeedOnly(actor: DikcizActor?): Boolean =
        feedAccess(actor) in setOf(
            FeedAccess.ChangeFeedOnly, FeedAccess.ChangeFeedV3Only,
        )

    /**
     * Consumer namespace for [actor]: owner consumers are bare;
     * change-feed-only tokens keep their T2 `v2:` prefix; every
     * other non-owner (legacy token, script, rule) is length-tagged
     * actor-namespaced so prefixes cannot collide across actors.
     */
    internal fun consumerPrefix(actor: DikcizActor?): String {
        val effective = actor?.effective ?: return "actor:0::"
        if (effective.isOwner) return ""
        // v3 feed-only keeps the v2 consumer namespace so an epoch
        // upgrade does not orphan the actor's cursors.
        if (changeFeedOnly(actor) && effective.access != null) {
            return "v2:${effective.label}:"
        }
        return "actor:${effective.label.length}:${effective.label}:"
    }

    /** Pure epoch predicate, unit-tested per blocker. */
    internal fun matchesName(
        access: FeedAccess,
        name: String,
        requestedFilter: Set<String>,
    ): Boolean {
        val requested = requestedFilter.isEmpty() || name in requestedFilter
        if (!requested) return false
        return when (access) {
            FeedAccess.Full -> true
            // T2-epoch full access never gains T4 feed types (G1).
            FeedAccess.FullV2 -> name !in DikcizChangeFeed.T4_FEED_NAMES
            FeedAccess.Legacy ->
                name !in DikcizChangeFeed.NEW_FEED_NAMES &&
                    name !in DikcizChangeFeed.T4_FEED_NAMES
            FeedAccess.ChangeFeedOnly ->
                name in DikcizChangeFeed.JOURNAL_ALWAYS_NAMES &&
                    name !in DikcizChangeFeed.T4_FEED_NAMES
            FeedAccess.ChangeFeedV3Only ->
                name in DikcizChangeFeed.JOURNAL_ALWAYS_NAMES
            FeedAccess.Denied -> false
        }
    }

    private fun matches(
        entry: Entry,
        requestedFilter: Set<String>,
        access: FeedAccess,
    ): Boolean = matchesName(access, entry.name, requestedFilter)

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

    private fun status(actor: DikcizActor? = null): JSONObject {
        val access = feedAccess(actor)
        return JSONObject()
            .put("journalId", journalId).put("firstSequence", firstSequence()).put("lastSequence", nextSequence - 1)
            .put("retainedEvents", entries.size).put("retainedBytes", retainedBytes).put("evictedEvents", evictedEvents)
            .put("maximumEvents", maximumEvents).put("bufferBytes", bufferBytes).put("retentionMinutes", retentionMinutes)
            .put("maximumEventBytes", MAXIMUM_EVENT_BYTES).put("maximumPageBytes", MAXIMUM_PAGE_BYTES)
            .put("persistence", "sqlite")
            .put("feedAccess", access.name.lowercase())
            // Legacy-epoch actors do not learn the new feed type
            // names from status either.
            .put(
                "journalAlwaysTypes",
                JSONArray(
                    if (access == FeedAccess.Full ||
                        access == FeedAccess.ChangeFeedV3Only
                    ) {
                        DikcizChangeFeed.JOURNAL_ALWAYS_NAMES.sorted()
                    } else if (access == FeedAccess.FullV2 ||
                        access == FeedAccess.ChangeFeedOnly
                    ) {
                        (DikcizChangeFeed.JOURNAL_ALWAYS_NAMES -
                            DikcizChangeFeed.T4_FEED_NAMES).sorted()
                    } else {
                        emptyList()
                    },
                ),
            )
            .put("journalStrippedKeys", JSONArray(JOURNAL_STRIPPED_KEYS.sorted()))
            .put("locationCoordinatesJournaled", false)
            .put("contentFieldsJournaled", false)
    }

    private val LIMITS = mapOf(
        "maximumEvents" to integer(1, 16384),
        "bufferBytes" to integer(MAXIMUM_EVENT_BYTES.toLong(), 33_554_432),
        "retentionMinutes" to integer(1, 1440),
    )
    val DEFINITIONS = listOf(
        DikcizNativeCommands.Definition(TYPE_CONSUMER_READ, "dikciz_event_consumer_read",
            "Read durable events after a named consumer's last acknowledged cursor. Reading never acknowledges. Consumers are actor-namespaced for every non-owner. Feed types are filtered by grant epoch: legacy events.read/explicit/commandAudit holders never receive T2 change-feed types, events.read.v2/commandChangeFeed alone sees only journal-always metadata, both epochs see the full journal. Inspect historyGap before continuing.",
            mapOf("name" to text(80), "limit" to integer(1, 200), "waitMilliseconds" to integer(0, 30000),
                "eventTypes" to JSONObject().put("type", "array").put("minItems", 1).put("maxItems", MAXIMUM_FILTERS)
                    .put("uniqueItems", true).put("items", text(128))), setOf("name")),
        DikcizNativeCommands.Definition(TYPE_CONSUMER_ACK, "dikciz_event_consumer_ack",
            "Persist your actor-namespaced named consumer cursor after successful handling. Cursor must not move backwards or beyond the last dispatched event. Does not run actions. Requires the matching explicit operation grant, events.read.v2, or a script journal bucket for scoped clients.",
            mapOf("name" to text(80), "cursor" to integer(0, MAXIMUM_CURSOR)), setOf("name", "cursor"), readOnly = false),
        DikcizNativeCommands.Definition(TYPE_CONSUMERS, "dikciz_event_consumers_list",
            "List your actor-namespaced durable named event consumer cursors (owner sees all). Requires the matching explicit operation grant, events.read.v2, or a script journal bucket for scoped clients.", mapOf("limit" to integer(1, 200), "offset" to integer(0, 1000000))),
        DikcizNativeCommands.Definition(TYPE_CONSUMER_FORGET, "dikciz_event_consumer_forget",
            "Delete one of your actor-namespaced consumers' acknowledgements. A subsequent read starts at zero and may report an expired history gap. Requires the matching explicit operation grant, events.read.v2, or a script journal bucket for scoped clients.",
            mapOf("name" to text(80)), setOf("name"), readOnly = false),
        DikcizNativeCommands.Definition(TYPE_STATUS, "dikciz_event_journal_status",
            "Read durable automation-event replay epoch, cursors, retention and memory limits. Reading does not activate native subscriptions.", emptyMap()),
        DikcizNativeCommands.Definition(TYPE_READ, "dikciz_event_journal_read",
            "Replay actual automation events after cursor in the required journalId epoch, filtered by grant epoch (legacy holders never receive T2 change-feed types; change-feed-only holders see journal-always metadata only). Optional exact eventTypes filters, bounded long polling and pagination work across every ordinary binding. Known content fields and location coordinates are stripped recursively before journaling. Inspect historyGap/lostEvents and per-event omitted markers. Current Android source access is rechecked before returning retained payloads.",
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
