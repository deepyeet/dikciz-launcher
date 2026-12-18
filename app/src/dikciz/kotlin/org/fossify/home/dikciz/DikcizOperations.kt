package org.fossify.home.dikciz

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.TrafficStats
import android.os.Debug
import android.os.Process
import android.os.SystemClock
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Metadata only. Request arguments and result payloads never enter the activity database. */
internal object DikcizOperations {
    const val TYPE_READ = "activityRead"
    const val TYPE_RESOURCES = "resourceUsage"
    const val TYPE_CANCEL = "activityCancel"
    const val TYPE_CONTROL = "resourceControl"
    private var application: android.app.Application? = null
    private const val MINUTE_MILLISECONDS = 60000L
    private const val NANOS_PER_MILLISECOND = 1000000L
    private var store: Store? = null
    private var metrics: DikcizSystemMetrics? = null
    private val actor = ThreadLocal<String?>()
    private val running = ConcurrentHashMap<String, Thread>()
    private val cancellationRequested = ConcurrentHashMap.newKeySet<String>()

    @Synchronized
    fun attach(context: Context) {
        if (store != null) return
        application = context.applicationContext as android.app.Application
        store = Store(context.applicationContext)
        metrics = DikcizSystemMetrics(context.applicationContext)
        DikcizAutomationDebugger.attach(context)
        DikcizAudit.attach(context)
        DikcizUndo.attach(context.filesDir)
        DikcizPresence.attach(context)
        DikcizPolicy.attach(context)
        if (DikcizAudit.available()) {
            // R5 reconciliation replaces the blind running-row update:
            // audit-finalised outcomes apply first, crashed commands
            // finalise interrupted into the chain in start order, and
            // pre-audit rows get one chained gap record.
            runCatching { DikcizAudit.reconcile(database()) }
        } else {
            database().execSQL("UPDATE activity SET outcome = 'interrupted', outcome_known = 0 WHERE outcome = 'running'")
        }
    }

    fun currentActor(): String? = actor.get()

    suspend fun <T> withActorContext(value: String, action: suspend () -> T): T =
        withContext(actor.asContextElement(value.take(MAXIMUM_ACTOR))) { action() }

    fun <T> withActor(value: String, action: () -> T): T {
        val previous = actor.get()
        actor.set(value.take(MAXIMUM_ACTOR))
        return try { action() } finally { actor.set(previous) }
    }

    fun <T> trace(
        request: JSONObject,
        access: DikcizRemoteAccess?,
        remote: Boolean,
        transport: String = if (remote) "remote" else "local",
        executionId: String = DikcizActorPipeline.newExecutionId(),
        action: () -> T,
    ): T {
        if (store == null) return action()
        val type = request.optString("type")
        if ((type !in DikcizAutomationControlPlane.COMMAND_KEYS && type !in setOf(DikcizShellStreams.TYPE_START, DikcizShellStreams.TYPE_STOP)) ||
            type in setOf(TYPE_READ, TYPE_RESOURCES, DikcizAutomationDebugger.TYPE_HISTORY, DikcizAutomationDebugger.TYPE_EVENT)) return action()
        val id = UUID.randomUUID().toString()
        val source = access?.id ?: actor.get() ?: if (remote) "remote-owner" else "local-owner"
        val started = SystemClock.elapsedRealtime()
        val startedAt = System.currentTimeMillis()
        val cpu = Debug.threadCpuTimeNanos()
        val mutating = isMutation(type, request)
        val parent = DikcizAuditContext.current()
        synchronized(this) {
            prune()
            database().insertOrThrow("activity", null, ContentValues().apply {
                put("id", id); put("request_id", request.optString("requestId").take(MAXIMUM_ACTOR))
                put("actor", source); put("actor_name", access?.name ?: source); put("command", type)
                put("mutating", if (mutating) 1 else 0); put("started", startedAt)
                put("duration", 0); put("cpu", 0); put("outcome", "running"); put("outcome_known", 0)
            })
            // Audit intent at command start (R5 ordering): intent,
            // then finalisation, then the operations outcome update,
            // then the opsApplied marker.
            DikcizAudit.intent(
                id, source, type, request,
                parent?.activityId ?: DikcizActorContext.current()?.parent,
                mutating, startedAt,
            )
        }
        val span = DikcizAutomationDebugger.begin("command", type)
        running[id] = Thread.currentThread()
        var outcome = "failed"
        var code: String? = null
        var known = false
        // The audit frame carries this dispatch's server-generated
        // execution identity; same-type re-checks on this thread
        // recognise the dispatch's policy claim through it. The
        // client requestId (stored on the activity row for
        // correlation only) is never claim identity.
        val frame = DikcizAuditContext.Frame(id, type, executionId)
        try {
            val result = DikcizAuditContext.withFrame(frame, action)
            outcome = "completed"
            known = true
            return result
        } catch (exception: DikcizAutomationRequestException) {
            outcome = "rejected"
            code = exception.code.take(MAXIMUM_ACTOR)
            known = true
            throw exception
        } finally {
            synchronized(this) {
                val cancelled = cancellationRequested.remove(id)
                val finalOutcome = if (cancelled && !known) "interrupted" else outcome
                val duration = (SystemClock.elapsedRealtime() - started).coerceAtLeast(0)
                if (finalOutcome == "rejected" && code == "remote_auth_required" &&
                    access == null
                ) {
                    // Unauthenticated attempts never get per-request
                    // rows: aggregate counter only (§3.3).
                    DikcizAudit.discardIntent(id)
                    DikcizAudit.noteUnauthenticated(transport)
                    database().delete("activity", "id = ?", arrayOf(id))
                } else {
                    val chained = DikcizAudit.finalise(
                        id, finalOutcome, known, code,
                        if (finalOutcome == "rejected") null else frame.authorizedBy,
                        duration,
                    )
                    if (!chained) {
                        // Coalesced denial repeat: the aggregate carries
                        // the count; no per-request operations row.
                        database().delete("activity", "id = ?", arrayOf(id))
                    } else {
                        database().update("activity", ContentValues().apply {
                            put("duration", duration)
                            put("cpu", ((Debug.threadCpuTimeNanos() - cpu) / NANOS_PER_MILLISECOND).coerceAtLeast(0))
                            put("outcome", finalOutcome)
                            put("outcome_known", if (known) 1 else 0)
                            put("code", code)
                        }, "id = ?", arrayOf(id))
                        DikcizAudit.markOpsApplied(id)
                    }
                }
                running.remove(id)
            }
            DikcizAutomationDebugger.finish(span, outcome, code)
        }
    }

    @Synchronized
    fun consume(access: DikcizRemoteAccess) {
        if (access.id == "owner") return
        val now = System.currentTimeMillis()
        val db = database()
        db.beginTransaction()
        try {
            db.delete("usage", "used_at <= ?", arrayOf((now - MINUTE_MILLISECONDS).toString()))
            val count = db.rawQuery("SELECT COUNT(*) FROM usage WHERE actor = ?", arrayOf(access.id)).use { it.moveToFirst(); it.getInt(0) }
            if (access.rules.requestsPerMinute > 0 && count >= access.rules.requestsPerMinute) {
                DikcizNativeCommands.failure("remote_rate_limited", "Token request limit reached. Retry after the rolling minute expires.")
            }
            // R3: a lineage subtree shares its nearest finite ancestor's
            // rate as an aggregate cap, in addition to per-token caps, so
            // minting children cannot multiply throughput.
            if (access.aggregateRequestsPerMinute > 0 && access.aggregateTokenIds.isNotEmpty()) {
                val placeholders = access.aggregateTokenIds.joinToString(",") { "?" }
                val aggregate = db.rawQuery(
                    "SELECT COUNT(*) FROM usage WHERE actor IN ($placeholders)",
                    access.aggregateTokenIds.toTypedArray(),
                ).use { it.moveToFirst(); it.getInt(0) }
                if (aggregate >= access.aggregateRequestsPerMinute) {
                    DikcizNativeCommands.failure("remote_rate_limited", "Token subtree request limit reached. Retry after the rolling minute expires.")
                }
            }
            db.insertOrThrow("usage", null, ContentValues().apply { put("actor", access.id); put("used_at", now) })
            db.insertWithOnConflict("last_used", null, ContentValues().apply {
                put("actor", access.id); put("used_at", now)
            }, SQLiteDatabase.CONFLICT_REPLACE)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    @Synchronized
    fun lastUsed(id: String): Long? {
        if (store == null) return null
        return database().rawQuery("SELECT used_at FROM last_used WHERE actor = ?", arrayOf(id)).use {
            if (it.moveToFirst()) it.getLong(0) else null
        }
    }

    @Synchronized
    fun execute(type: String, request: JSONObject, actor: DikcizActor? = null): JSONObject = when (type) {
        TYPE_READ -> read(request)
        TYPE_RESOURCES -> resources(actor)
        TYPE_CONTROL -> control(request, actor)
        TYPE_CANCEL -> {
            val id = request.getString("activityId")
            val thread = running[id]
            val canInterrupt = thread != null && thread !== android.os.Looper.getMainLooper().thread
            if (canInterrupt) {
                cancellationRequested.add(id)
                thread?.interrupt()
            }
            JSONObject().put("activityId", id).put("cancellationRequested", canInterrupt)
                .put("state", if (canInterrupt) "requested" else if (thread != null) "main_thread_operation" else "not_running")
                .put("message", "Interruption is best effort. Completed effects remain. Read activity history for the outcome.")
        }
        else -> DikcizNativeCommands.invalid()
    }

    private fun control(request: JSONObject, actor: DikcizActor?): JSONObject {
        val target = request.optString("target", "script")
        if (request.has("scriptId") && (target != "script" || request.has("id"))) {
            DikcizNativeCommands.invalid("Use scriptId alone, or target and id")
        }
        if (target != "widget" && request.has("pageId")) DikcizNativeCommands.invalid("pageId is only valid for widgets")
        if (target != "activation" && request.has("units")) {
            DikcizNativeCommands.invalid("units is only valid for activation")
        }
        if (target != "activation" && request.has("expectedHashes")) {
            DikcizNativeCommands.invalid(
                "expectedHashes is only valid for activation",
            )
        }
        val context = requireNotNull(application)
        if (target == "activation") return activateUnits(request, actor, context)
        val id = request.optString("id", request.optString("scriptId"))
        if (id.isBlank()) DikcizNativeCommands.invalid("Provide the exact resource id")
        if (target in setOf("imageStream", "speechStream")) {
            // Inner command re-checked and executed under the originating
            // actor (N1), never re-entered as owner UI.
            val stopType = if (target == "imageStream") {
                DikcizImageStreams.TYPE_STOP
            } else {
                DikcizSpeechStreams.TYPE_STOP
            }
            val stopRequest = JSONObject().put("type", stopType).put("streamId", id)
            val origin = actor ?: DikcizActorContext.current()
                ?: throw DikcizAutomationRequestException(
                    DikcizActorPipeline.ERROR_DENIED, "resourceControl has no actor",
                )
            // PRECHECK here (creates a pending confirmation when
            // required); the local-command execution below is the
            // one committing check for the inner stop.
            val innerExecutionId = DikcizActorPipeline.newExecutionId()
            DikcizActorPipeline.requireInnerCommand(
                origin, stopType, stopRequest,
                policyMode = DikcizPolicy.Mode.PRECHECK,
                executionId = innerExecutionId,
            )
            val reply = DikcizLocalCommands.execute(
                origin, stopRequest, executionId = innerExecutionId,
            )
            if (reply.response.optString("type") != "result") {
                throw DikcizAutomationRequestException(
                    reply.response.optString("code", "native_operation_failed"),
                    reply.response.optString("message", "Stream stop failed"),
                )
            }
            reply.delivered()
            return reply.response.getJSONObject("result")
        }
        if (target !in setOf("script", "widget")) DikcizNativeCommands.invalid("Unknown resource target")
        val configStore = HomeConfigStore(context)
        configStore.withConfigurationLock {
            val configuration = configStore.loadOrCreate()
            if (target == "script") {
                if (configuration.scripts.none { it.id == id }) {
                    DikcizNativeCommands.failure("native_record_not_found", "Script not found")
                }
                configStore.save(
                    configuration.copy(scripts = configuration.scripts.map {
                        if (it.id == id) it.copy(enabled = false) else it
                    }),
                    DikcizUndoContext.fromActor(
                        actor ?: DikcizActorContext.current(), TYPE_CONTROL,
                    ),
                    knownBefore = configuration,
                )
            } else {
                val pageId = request.optString("pageId")
                if (pageId.isBlank()) DikcizNativeCommands.invalid("Widget control requires pageId")
                val page = configuration.pages.find { it.id == pageId }
                    ?: DikcizNativeCommands.failure("native_record_not_found", "Page not found")
                if (page.widgets.none { it.id == id && it is HtmlHomeWidget }) {
                    DikcizNativeCommands.failure("native_record_not_found", "HTML widget not found on this page")
                }
                configStore.save(
                    configuration.copy(pages = configuration.pages.map { existing ->
                        if (existing.id != pageId) existing else existing.copy(widgets = existing.widgets.map {
                            if (it.id == id && it is HtmlHomeWidget) it.copy(enabled = false) else it
                        })
                    }),
                    DikcizUndoContext.fromActor(
                        actor ?: DikcizActorContext.current(), TYPE_CONTROL,
                    ),
                    knownBefore = configuration,
                )
            }
        }
        return JSONObject().put("target", target).put("id", id).put("enabled", false).put("state", "disabled")
            .put("message", "Configuration reload stops future work. An in-flight action may finish.")
    }

    /**
     * Explicit owner activation (B1): pin exactly the units listed in
     * `units` (or the single `id`). OwnerUi/ownerToken only — a scoped
     * token, script, widget, custom app or unknown actor is denied here
     * even if it holds the resourceControl grant, and no save path pins
     * as a side effect. Unknown unit keys fail the whole request so a
     * typo cannot silently activate a subset. `expectedHashes`
     * (unit key to the `currentHash` the owner reviewed) is the
     * TOCTOU guard the phone surfaces always send: when present it
     * must cover exactly the requested units, and any unit whose
     * hash changed since review refuses the whole request.
     */
    private fun activateUnits(
        request: JSONObject,
        actor: DikcizActor?,
        context: android.content.Context,
    ): JSONObject {
        val origin = actor ?: DikcizActorContext.current()
        if (!DikcizActorContext.mayActivate(origin)) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "Only the owner can activate automation units",
            )
        }
        val requested = mutableListOf<String>()
        request.optJSONArray("units")?.let { units ->
            if (units.length() !in 1..MAXIMUM_ACTIVATION_UNITS) {
                DikcizNativeCommands.invalid("units must list 1 to $MAXIMUM_ACTIVATION_UNITS unit keys")
            }
            for (index in 0 until units.length()) {
                val key = units.opt(index) as? String
                    ?: DikcizNativeCommands.invalid("units must be unit key strings")
                if (key.isBlank() || key.length > MAXIMUM_UNIT_KEY) {
                    DikcizNativeCommands.invalid("Invalid unit key")
                }
                requested += key
            }
        }
        if (request.has("id")) requested += request.getString("id")
        if (requested.isEmpty() || requested.distinct().size != requested.size) {
            DikcizNativeCommands.invalid("Provide units (or id) naming each unit once")
        }
        val expectedHashes = if (request.has("expectedHashes")) {
            val hashes = request.optJSONObject("expectedHashes")
                ?: DikcizNativeCommands.invalid(
                    "expectedHashes must map unit keys to reviewed hashes",
                )
            val parsed = hashes.keys().asSequence().associateWith { key ->
                val hash = hashes.opt(key) as? String
                    ?: DikcizNativeCommands.invalid(
                        "expectedHashes values must be hash strings",
                    )
                if (hash.length != MAXIMUM_UNIT_HASH ||
                    hash.any { it !in '0'..'9' && it !in 'a'..'f' }
                ) {
                    DikcizNativeCommands.invalid(
                        "expectedHashes values must be SHA-256 hex",
                    )
                }
                hash
            }
            if (parsed.keys != requested.toSet()) {
                DikcizNativeCommands.invalid(
                    "expectedHashes must cover exactly the requested units",
                )
            }
            parsed
        } else {
            null
        }
        val configStore = HomeConfigStore(context)
        val configuration = configStore.loadOrCreate()
        val available = DikcizActivationPins.configurationUnits(configuration).toMutableMap()
        val appStore = DikcizCustomAppStore(context)
        for (appId in appStore.ids()) {
            runCatching { appStore.read(appId) }.getOrNull()?.let { app ->
                DikcizActivationPins.customAppUnit(app).also { available[it.key] = it }
            }
        }
        val unknown = requested.filter { it !in available }
        if (unknown.isNotEmpty()) {
            DikcizNativeCommands.failure(
                "activation_unit_not_found",
                "Unknown activation units: " + unknown.joinToString(", "),
            )
        }
        val units = requested.map { available.getValue(it) }
        if (expectedHashes != null) {
            val changed = DikcizActivationPins.changedSinceReview(
                units, expectedHashes,
            )
            if (changed.isNotEmpty()) {
                DikcizNativeCommands.failure(
                    "activation_changed_since_review",
                    "Changed since review: " +
                        changed.joinToString(", ") +
                        ". Nothing was activated; review the current " +
                        "units and retry.",
                )
            }
        }
        val activated = DikcizActivationPins.activate(
            context, origin, units,
        )
        if (activated.size != requested.size) {
            DikcizNativeCommands.failure(
                "activation_failed", "Activation pins could not be stored; nothing was activated",
            )
        }
        return JSONObject().put("target", "activation")
            .put("activatedUnits", JSONArray(activated))
            .put("state", "active")
            .put(
                "message",
                "Exactly the listed units were pinned. Other inactive units remain inactive.",
            )
    }

    private fun read(request: JSONObject): JSONObject {
        prune()
        val clauses = mutableListOf<String>()
        val args = mutableListOf<String>()
        for ((key, column) in mapOf("actor" to "actor", "outcome" to "outcome", "command" to "command")) {
            if (request.has(key)) {
                if (key == "outcome" && request.getString(key) == "problem") {
                    clauses.add("outcome IN ('failed', 'rejected', 'interrupted')")
                } else { clauses.add("$column = ?"); args.add(request.getString(key)) }
            }
        }
        if (request.has("since")) {
            clauses.add("started >= ?")
            args.add(request.getLong("since").toString())
        }
        if (request.has("until")) {
            clauses.add("started <= ?")
            args.add(request.getLong("until").toString())
        }
        if (request.optBoolean("mutatingOnly", false)) clauses.add("mutating = 1")
        val where = if (clauses.isEmpty()) "" else " WHERE " + clauses.joinToString(" AND ")
        val db = database()
        val opsTotal = db.rawQuery("SELECT COUNT(*) FROM activity$where", args.toTypedArray()).use { it.moveToFirst(); it.getInt(0) }
        val limit = request.optInt("limit", DikcizNativeCommands.DEFAULT_LIMIT)
        val offset = request.optInt("offset", 0)
        val items = mutableListOf<JSONObject>()
        // Fetch enough ops rows to merge denial summaries/aggregates
        // into the same ordering before paging.
        db.rawQuery("SELECT id, request_id, actor, command, started, duration, cpu, outcome, outcome_known, code, actor_name, mutating FROM activity$where ORDER BY started DESC, rowid DESC LIMIT ?",
            (args + listOf((offset + limit).toString())).toTypedArray()).use { cursor ->
            while (cursor.moveToNext()) items += JSONObject()
                .put("id", cursor.getString(0)).put("requestId", cursor.getString(1))
                .put("actor", cursor.getString(2)).put("command", cursor.getString(3))
                .put("startedAt", cursor.getLong(4)).put("durationMilliseconds", cursor.getLong(5))
                .put("executorThreadCpuMilliseconds", cursor.getLong(6)).put("outcome", cursor.getString(7))
                .put("outcomeKnown", cursor.getInt(8) == 1).put("code", cursor.getString(9) ?: JSONObject.NULL)
                .put("actorName", cursor.getString(10)).put("mutating", cursor.getInt(11) == 1)
                .put("cancellationRequested", cursor.getString(0) in cancellationRequested)
        }
        val auditRows = DikcizAudit.rowsFor(items.map { it.getString("id") })
        for (item in items) {
            val audit = auditRows[item.getString("id")]
            if (audit == null) {
                item.put("auditAvailable", false)
            } else {
                val fields = audit.auditFields()
                fields.keys().forEach { key -> item.put(key, fields.get(key)) }
            }
        }
        val outcomeFilter = request.optString("outcome")
        val denialItems = if (outcomeFilter.isEmpty() || outcomeFilter in setOf("rejected", "problem")) {
            DikcizAudit.denialItems(
                actor = request.optString("actor").takeIf { it.isNotEmpty() },
                command = request.optString("command").takeIf { it.isNotEmpty() },
                since = if (request.has("since")) request.getLong("since") else null,
                until = if (request.has("until")) request.getLong("until") else null,
            ).filter { !request.optBoolean("mutatingOnly", false) || it.optBoolean("mutating") }
        } else {
            emptyList()
        }
        val merged = (items + denialItems)
            .sortedByDescending { it.optLong("startedAt") }
        val page = merged.drop(offset).take(limit)
        val total = opsTotal + denialItems.size
        val retention = DikcizAudit.retention()
        val result = JSONObject().put("items", JSONArray(page)).put("total", total)
            .put("offset", offset).put("limit", limit)
            .put("hasMore", offset.toLong() + limit < total)
            .put("retentionDays", retention.retentionDays)
            .put("maximumRecords", retention.maximumRecords)
            .put("auditAvailable", DikcizAudit.available())
            .put("chainHead", DikcizAudit.chainHead())
            .put("checkpoint", DikcizAudit.checkpoint() ?: JSONObject.NULL)
        if (request.optBoolean("verifyChain", false)) {
            val pageIds = page.mapNotNull { it.optString("id").takeIf { id -> id.isNotEmpty() } }
            result.put("chainVerification", DikcizAudit.verify(
                DikcizAudit.rowsFor(pageIds).values,
            ))
        }
        return result
    }

    private fun resources(actor: DikcizActor? = null): JSONObject {
        val actors = JSONArray()
        database().rawQuery("""SELECT actor, COUNT(*), SUM(duration), SUM(cpu),
            SUM(CASE WHEN outcome = 'running' THEN 1 ELSE 0 END)
            FROM activity GROUP BY actor ORDER BY SUM(cpu) DESC LIMIT 100""", null).use { cursor ->
            while (cursor.moveToNext()) actors.put(JSONObject().put("actor", cursor.getString(0))
                .put("commands", cursor.getLong(1)).put("durationMilliseconds", cursor.getLong(2))
                .put("executorThreadCpuMilliseconds", cursor.getLong(3)).put("running", cursor.getLong(4)))
        }
        val configurationStore = HomeConfigStore(requireNotNull(application))
        if (!configurationStore.hasSharedStorageAccess()) {
            DikcizNativeCommands.failure("native_permission_sharedStorage", "Shared-storage access is required to inspect configured resources")
        }
        val configuration = configurationStore.loadOrCreate()
        val widgets = JSONArray(configuration?.pages.orEmpty().flatMap { page ->
            page.widgets.filterIsInstance<HtmlHomeWidget>().map { widget ->
                JSONObject().put("id", widget.id).put("pageId", page.id).put("title", widget.title).put("enabled", widget.enabled)
                    .put("subscriptions", JSONArray(widget.eventSubscriptions.map { it.event.persistedValue }))
            }
        })
        val scripts = JSONArray(configuration?.scripts.orEmpty().map { script ->
            JSONObject().put("id", script.id).put("title", script.title).put("enabled", script.enabled)
                .put("subscriptions", JSONArray(configuration?.automation?.scripts.orEmpty()
                    .filter { it.scriptID == script.id && it.enabled }.flatMap { it.subscriptions }.map { it.event.persistedValue }))
        })
        val uid = Process.myUid()
        val appStore = DikcizCustomAppStore(requireNotNull(application))
        val inactive = runCatching {
            DikcizActivationPins.inactiveUnitDetails(
                requireNotNull(application), configuration,
                appStore.ids().mapNotNull { runCatching { appStore.read(it) }.getOrNull() },
            )
        }.getOrDefault(emptyList())
        return JSONObject().put("scripts", scripts).put("widgets", widgets)
            .put("inactiveUnits", JSONArray(inactive.map { it.key }))
            .put("inactiveUnitDetails", JSONArray(inactive.map { it.toJson() }))
            .put("imageStreams", DikcizImageStreams.execute(requireNotNull(application), DikcizImageStreams.TYPE_LIST, JSONObject(), actor))
            .put("process", requireNotNull(metrics).read()).put("actors", actors)
            .put("uidReceivedBytes", TrafficStats.getUidRxBytes(uid)).put("uidSentBytes", TrafficStats.getUidTxBytes(uid))
            .put("networkScope", "android_uid_since_boot")
            .put("cpuScope", "executor_thread_only")
            .put("batteryAttributionAvailable", false)
            .put("limitations", "Actor CPU excludes Android main-thread work and WebView JavaScript. Android does not expose per-widget battery drain.")
    }

    private fun prune() {
        val retention = DikcizAudit.retention()
        val cutoff = System.currentTimeMillis() -
            retention.retentionDays * 24L * 60 * 60 * 1000
        if (DikcizAudit.available()) {
            // Coordinated prune (§3.3): audit prefix + checkpoint
            // first, then the matching operations rows. Operations
            // rows with no audit row (pre-audit history) prune by age.
            val prunedIds = DikcizAudit.prune()
            for (chunk in prunedIds.chunked(400)) {
                val placeholders = chunk.joinToString(",") { "?" }
                database().delete("activity", "id IN ($placeholders)", chunk.toTypedArray())
            }
            val expired = mutableListOf<String>()
            database().rawQuery(
                "SELECT id FROM activity WHERE started < ? AND outcome != 'running' " +
                    "ORDER BY started LIMIT 5000",
                arrayOf(cutoff.toString()),
            ).use { cursor -> while (cursor.moveToNext()) expired += cursor.getString(0) }
            val audited = DikcizAudit.rowsFor(expired).keys
            val unaudited = expired.filter { it !in audited }
            for (chunk in unaudited.chunked(400)) {
                val placeholders = chunk.joinToString(",") { "?" }
                database().delete("activity", "id IN ($placeholders)", chunk.toTypedArray())
            }
            return
        }
        database().delete("activity", "started < ? AND outcome != 'running'", arrayOf(cutoff.toString()))
        database().execSQL("DELETE FROM activity WHERE rowid IN (SELECT rowid FROM activity WHERE outcome != 'running' ORDER BY started DESC, rowid DESC LIMIT -1 OFFSET ?)", arrayOf(retention.maximumRecords))
    }

    private fun database() = requireNotNull(store) { "Activity storage is not attached" }.writableDatabase

    private class Store(context: Context) : SQLiteOpenHelper(context, "dikciz-operations.db", null, 2) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE activity (id TEXT PRIMARY KEY, request_id TEXT NOT NULL, actor TEXT NOT NULL, command TEXT NOT NULL, started INTEGER NOT NULL, duration INTEGER NOT NULL, cpu INTEGER NOT NULL, outcome TEXT NOT NULL, outcome_known INTEGER NOT NULL, code TEXT, actor_name TEXT NOT NULL DEFAULT '', mutating INTEGER NOT NULL DEFAULT 0)")
            db.execSQL("CREATE INDEX activity_time ON activity(started)")
            db.execSQL("CREATE INDEX activity_actor ON activity(actor, started)")
            db.execSQL("CREATE TABLE usage (actor TEXT NOT NULL, used_at INTEGER NOT NULL)")
            db.execSQL("CREATE INDEX usage_actor_time ON usage(actor, used_at)")
            db.execSQL("CREATE TABLE last_used (actor TEXT PRIMARY KEY, used_at INTEGER NOT NULL)")
        }
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            check(oldVersion == 1 && newVersion == 2)
            db.execSQL("ALTER TABLE activity ADD COLUMN actor_name TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE activity ADD COLUMN mutating INTEGER NOT NULL DEFAULT 0")
        }
    }

    private fun isMutation(type: String, request: JSONObject): Boolean = try {
        DikcizMcpControlPlane.requireReadOnlyCommand(type, request)
        false
    } catch (_: DikcizAutomationRequestException) { true }

    private const val MAXIMUM_ACTOR = 80
    private const val MAXIMUM_ACTIVATION_UNITS = 512
    private const val MAXIMUM_UNIT_KEY = 160
    private const val MAXIMUM_UNIT_HASH = 64
    private fun text(maximum: Int) = JSONObject().put("type", "string").put("maxLength", maximum)
    private fun integer(minimum: Int, maximum: Int) = JSONObject().put("type", "integer").put("minimum", minimum).put("maximum", maximum)
    val DEFINITIONS = listOf(
        DikcizNativeCommands.Definition(TYPE_READ, "dikciz_activity_read",
            "Read persistent command metadata without arguments or payloads, joined with audit fields " +
                "(argumentsDigest, digestEpoch, authorizedBy, parentActivityId, seq/prevHash/rowHash, auditKind) " +
                "when available. Filters: actor, outcome, command, since/until epoch milliseconds, mutatingOnly. " +
                "Denied attempts coalesce per minute window into chained summaries plus live aggregates flagged " +
                "unfinalised. Every response carries the audit chain head and prune checkpoint; verifyChain=true " +
                "verifies the returned page plus checkpoint continuity. Retention is configurable with " +
                "activityConfigure (default 7 days / 10000 records). Requires the matching explicit operation " +
                "grant for scoped remote clients.",
            mapOf(
                "limit" to integer(1, 200), "offset" to integer(0, 1000000),
                "actor" to text(MAXIMUM_ACTOR), "outcome" to text(32),
                "command" to text(64),
                "since" to JSONObject().put("type", "integer").put("minimum", 0),
                "until" to JSONObject().put("type", "integer").put("minimum", 0),
                "mutatingOnly" to JSONObject().put("type", "boolean").put("default", false),
                "verifyChain" to JSONObject().put("type", "boolean").put("default", false),
            )),
        DikcizNativeCommands.Definition(TYPE_RESOURCES, "dikciz_resource_usage",
            "Read measured process CPU/RAM/storage, UID network counters and command executor CPU grouped by actor. Explicitly excludes unmeasurable per-widget battery and WebView CPU attribution. Requires the matching explicit operation grant for scoped remote clients.", emptyMap()),
        DikcizNativeCommands.Definition(TYPE_CONTROL, "dikciz_resource_control",
            "Stop one resource: target script/widget disables future configuration work; imageStream/speechStream stops capture. Supply target and id, plus pageId for widgets. Legacy scriptId is accepted alone. target activation is the explicit owner-only activation action: units lists exact inactive unit keys (script:<id>, widget:<id>, customApp:<id> from automationStatus.inactiveUnitDetails) to pin; expectedHashes maps each unit key to the currentHash reviewed and refuses the whole request if a unit changed since review; scoped tokens and placed content can never activate, and saving configuration never pins. Requires the matching explicit operation grant for scoped remote clients.",
            mapOf("scriptId" to text(MAXIMUM_ACTOR), "id" to text(MAXIMUM_UNIT_KEY), "pageId" to text(MAXIMUM_ACTOR),
                "units" to JSONObject().put("type", "array").put("minItems", 1).put("maxItems", MAXIMUM_ACTIVATION_UNITS)
                    .put("uniqueItems", true).put("items", text(MAXIMUM_UNIT_KEY)),
                "expectedHashes" to JSONObject().put("type", "object")
                    .put("additionalProperties", text(MAXIMUM_UNIT_HASH)),
                "target" to JSONObject().put("type", "string").put("enum", JSONArray(listOf("script", "widget", "imageStream", "speechStream", "activation")))),
            readOnly = false),
        DikcizNativeCommands.Definition(TYPE_CANCEL, "dikciz_activity_cancel",
            "Request best-effort thread interruption of one running activity. Does not roll back completed effects or prove Android stopped work. Poll activityRead. Requires the matching explicit operation grant for scoped remote clients.",
            mapOf("activityId" to text(36)), setOf("activityId"), readOnly = false),
    )
    val TYPES = setOf(TYPE_READ, TYPE_RESOURCES, TYPE_CANCEL, TYPE_CONTROL)
}
