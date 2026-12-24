package org.fossify.home.dikciz

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.io.FileOutputStream
import java.security.KeyStore
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONArray
import org.json.JSONObject

/**
 * Audit hardening (design §3.3, R5). The operations database stays at
 * version 2 untouched for downgrade safety; new audit fields live in
 * a separate private database `dikciz-audit.db` keyed by activity ID.
 * Old builds ignore it; new builds join on read. Orphan audit rows
 * are harmless; activity rows without audit fields read as
 * `auditAvailable:false`.
 *
 * - `argumentsDigest`: HMAC-SHA256 over an allowlist-inverted
 *   projection (command type + sorted field names + allowlisted
 *   scalar fields only). Free text, passphrases, tokens, bodies,
 *   shell text, file data and URIs are excluded by construction.
 * - Finalised rows only are hash-chained (rows are inserted running
 *   and updated in place, so chaining at insert is impossible).
 *   Pruning deletes a prefix of the chain and writes an HMAC-signed
 *   checkpoint; verification runs checkpoint -> head.
 * - Denial coalescing never mutates a chained row: the first denial
 *   in a minute window is chained, repeats increment an unchained
 *   aggregate, and a chained summary is finalised at window close.
 * - Cross-DB atomicity is ordering + reconciliation: audit intent at
 *   start, audit finalisation transaction first, then the operations
 *   outcome update, then an `opsApplied` marker excluded from the
 *   canonical hashed fields.
 */
internal object DikcizAuditProjection {
    /** Scalar fields safe to include in a digest for any command. */
    private val ALLOWLISTED_SCALARS = setOf(
        "action", "operation", "resource", "kind", "mode", "target", "setting",
        "sort", "collection", "widgetType", "intentType", "language", "level",
        "event", "displayStyle", "axis", "side", "direction", "security",
        "safeMode", "confirm", "enabled", "locked", "root", "background",
        "dryRun", "activateAutomation", "autoRequestPermissions", "mutatingOnly",
        "verifyChain", "includeHidden", "overwrite", "parents", "humanize",
        "limit", "offset", "windowDays", "timeoutMilliseconds", "leaseSeconds",
        "retentionDays", "maximumRecords", "rotateAuditKeys", "allowWithoutUndo",
        "columns", "rows", "gapDp", "outerPaddingDp", "dockCount", "dockHeightDp",
        "sizePixels",
        "durationMilliseconds", "samplingPeriodMicroseconds", "historyMilliseconds",
        "capacity", "deliveryIntervalMilliseconds", "maxAgeMilliseconds",
        "sensorId", "subscriptionId", "column", "row", "columnSpan", "rowSpan",
        "deltaY", "value", "ratePercent", "pitchPercent", "jpegQuality",
        "jpegOrientation", "zoomPercent", "exposureCompensation", "autofocusMode",
        "maxDimension", "sampleRateHz", "rotationDegrees", "since", "until",
        "command", "outcome", "actor", "expectedCurrentRevision",
        "undoId", "snapshotId", "baselineId", "fromId", "toId", "pageId",
        "widgetAddress", "themeId", "appId", "packageId",
        "packageName", "component", "id", "activityId", "jobId", "streamId",
        "sessionId", "leaseId", "previewId", "sha256", "semanticId",
        "sourceWidgetAddress", "requirement", "dockMode", "pageIndicatorMode",
        "sensorType", "conditionField", "conditionOperator",
        "expectedRevision", "confirmationId", "decision", "commandType",
        "actorKind", "recordDryRun", "fieldClass", "scope",
        "websocketPort", "mcpPort", "maxLines", "maxBytes", "includeLogs",
        // Tasker general bridge: which task ran is auditable;
        // variable values never enter the projection (names only
        // via FIELD_NAMES_ONLY below).
        "taskName",
        // Tasker read proxy: entity kind/name auditable, XML
        // bodies and variable values never enter the projection.
        "entityName",
        // Tasker import confirm sha is auditable (it is an
        // anti-stale check value, not a credential); the XML
        // body itself never enters the projection.
        "confirmSnapshotSha256",
        "includeCrash", "includeTsnetLogs",
    )
    /** Allowlisted keys whose string values are enum/ID-like, never free text. */
    private val STRING_SCALARS = setOf(
        "action", "operation", "resource", "kind", "mode", "target", "setting",
        "sort", "collection", "widgetType", "intentType", "language", "level",
        "event", "displayStyle", "axis", "side", "direction", "security",
        "command", "outcome", "actor", "expectedCurrentRevision",
        "undoId", "snapshotId", "baselineId", "fromId", "toId", "pageId",
        "widgetAddress", "themeId", "appId", "packageId",
        "packageName", "component", "id", "activityId", "jobId", "streamId",
        "sessionId", "leaseId", "previewId", "sha256", "semanticId",
        "sourceWidgetAddress", "requirement", "dockMode", "pageIndicatorMode",
        "sensorType", "conditionField", "conditionOperator",
        "expectedRevision", "confirmationId", "decision", "commandType",
        "actorKind", "fieldClass", "scope", "taskName",
        "entityName", "confirmSnapshotSha256",
    )
    private val ACTIVITY_READ_ONLY = setOf("command", "actor", "outcome")
    private val NESTED_COMMAND_FIELDS = setOf("command")
    private val NESTED_OBJECT_FIELDS = setOf("rule", "cell", "position", "provider")
    private val FIELD_NAMES_ONLY = setOf(
        "values", "filter", "state", "itemStates", "style", "displayStyleObject",
        "backReferences", "sample", "inputs", "extras",
        // Settings tranche: patch/record bodies are field-names only
        // in audit digests; values (destinations, secrets, script
        // source, style documents) never enter the projection.
        "patch", "record", "subscription", "policy", "fields",
        // Tasker variables: names only, values may carry secrets.
        "variables",
        // PA4 find-act: searched/expected values never enter the
        // projection; field names only.
        "find", "expect",
    )
    private val DOCUMENT_FIELDS = setOf(
        "config", "from", "to", "fromDocument", "toDocument", "document",
    )
    private const val MAXIMUM_ARRAY_ELEMENTS = 8
    private const val MAXIMUM_SCALAR_CHARACTERS = 512

    fun projection(type: String, request: JSONObject): JSONObject {
        val known = DikcizCommandRegistry.cells(type).isNotEmpty() ||
            type in DikcizCommandRegistry.LOCAL_TYPES
        val result = JSONObject().put("type", type)
            .put("fields", JSONArray(request.keys().asSequence().sorted().toList()))
        if (!known) return result
        val selectors = DikcizCommandRegistry.SELECTOR_FIELDS[type].orEmpty().toSet()
        val fields = JSONObject()
        for (key in request.keys().asSequence().sorted()) {
            if (key == "type" || key == "requestId") continue
            // `command` is shell text on shell commands and a filter
            // only on activityRead; likewise actor/outcome filters.
            // Free text is excluded by construction, per type.
            val value = request.opt(key)
            if (key in ACTIVITY_READ_ONLY && value is String &&
                type != DikcizOperations.TYPE_READ
            ) continue
            when {
                key in DOCUMENT_FIELDS && value is JSONObject ->
                    fields.put(key, JSONObject().put(
                        "structuralRevision",
                        DikcizCanonicalJson.structuralRevision(value),
                    ))
                key in NESTED_COMMAND_FIELDS && value is JSONObject ->
                    fields.put(key, projection(value.optString("type"), value))
                key == "operations" && value is JSONArray ->
                    fields.put(key, arrayProjection(value) { element ->
                        if (element is JSONObject) projection("contentWrite", element)
                        else scalar(element)
                    })
                key == "actions" && value is JSONArray ->
                    fields.put(key, arrayProjection(value) { element ->
                        if (element is JSONObject) {
                            projection(element.optString("type", "automationAction"), element)
                        } else {
                            scalar(element)
                        }
                    })
                key in NESTED_OBJECT_FIELDS && value is JSONObject ->
                    fields.put(key, projection(type, value))
                // PA4: action object contributes its type only;
                // entered text never enters the projection.
                key == "action" && type == "findAct" &&
                    value is JSONObject ->
                    fields.put(key, JSONObject().put(
                        "type",
                        value.optString("type").takeIf {
                            it in setOf(
                                "tap", "longPress", "setText",
                                "scrollForward", "scrollBackward",
                            )
                        } ?: JSONObject.NULL,
                    ))
                key in FIELD_NAMES_ONLY && value is JSONObject ->
                    fields.put(key, JSONObject().put(
                        "fields",
                        JSONArray(value.keys().asSequence().sorted().toList()),
                    ))
                (key in selectors || key in ALLOWLISTED_SCALARS) &&
                    (value is Number || value is Boolean ||
                        (value is String && (key in selectors || key in STRING_SCALARS))) ->
                    fields.put(key, scalar(value))
                value is JSONArray && value.length() <= MAXIMUM_ARRAY_ELEMENTS &&
                    (0 until value.length()).all {
                        value.opt(it) is String && key in setOf("sections", "units", "columns", "permissions")
                    } && key != "permissions" ->
                    fields.put(key, JSONArray((0 until value.length()).map {
                        (value.opt(it) as String).take(MAXIMUM_SCALAR_CHARACTERS)
                    }))
                key == "permissions" && value is JSONArray ->
                    // Grant IDs are allowlisted scalars by design: which
                    // grants were minted is exactly what audit must prove.
                    fields.put(key, arrayProjection(value) { scalar(it) })
                else -> Unit // excluded by construction
            }
        }
        return result.put("values", fields)
    }

    private fun scalar(value: Any?): Any = when (value) {
        is String -> value.take(MAXIMUM_SCALAR_CHARACTERS)
        is Number, is Boolean -> value
        else -> JSONObject.NULL
    }

    private fun arrayProjection(
        array: JSONArray,
        project: (Any?) -> Any,
    ): JSONObject {
        val elements = JSONArray()
        for (index in 0 until minOf(array.length(), MAXIMUM_ARRAY_ELEMENTS)) {
            elements.put(project(array.opt(index)))
        }
        val result = JSONObject().put("length", array.length()).put("elements", elements)
        if (array.length() > MAXIMUM_ARRAY_ELEMENTS) {
            // Length + canonical hash of the remainder, so truncation
            // cannot make distinct calls digest-equal by construction.
            val remainder = JSONArray()
            for (index in MAXIMUM_ARRAY_ELEMENTS until array.length()) {
                remainder.put(project(array.opt(index)))
            }
            result.put(
                "remainderSha256",
                DikcizCanonicalJson.sha256Hex(
                    DikcizCanonicalJson.canonicalize(remainder).toByteArray(Charsets.UTF_8),
                ),
            )
        }
        return result
    }

    fun digest(key: ByteArray, type: String, request: JSONObject): String =
        hmacHex(key, DikcizCanonicalJson.canonicalize(projection(type, request)))

    fun hmacHex(key: ByteArray, text: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return DikcizCanonicalJson.hex(mac.doFinal(text.toByteArray(Charsets.UTF_8)))
    }
}

/** Pure chain mathematics, unit-tested without Android. */
internal object DikcizAuditChain {
    const val GENESIS_HASH =
        "0000000000000000000000000000000000000000000000000000000000000000"

    fun canonicalRow(row: Map<String, Any?>): String =
        DikcizCanonicalJson.canonicalize(row)

    fun rowHash(key: ByteArray, prevHash: String, row: Map<String, Any?>): String =
        DikcizAuditProjection.hmacHex(key, prevHash + "\n" + canonicalRow(row))

    fun checkpointSignature(
        key: ByteArray,
        lastPrunedSeq: Long,
        lastPrunedHash: String,
        prunedCount: Long,
        at: Long,
    ): String = DikcizAuditProjection.hmacHex(
        key,
        "checkpoint\n" + canonicalRow(
            mapOf(
                "lastPrunedSeq" to lastPrunedSeq,
                "lastPrunedHash" to lastPrunedHash,
                "prunedCount" to prunedCount,
                "at" to at,
            ),
        ),
    )

    /**
     * Prefix prune count: expired rows only count while they form a
     * contiguous prefix of the chain; the row cap can extend the
     * prefix. Interior rows are never deleted to meet a quota.
     */
    fun prunePrefixCount(
        startedAtBySeq: List<Long>,
        cutoff: Long,
        maximumRecords: Int,
    ): Int {
        var expiredPrefix = 0
        while (expiredPrefix < startedAtBySeq.size &&
            startedAtBySeq[expiredPrefix] < cutoff
        ) {
            expiredPrefix++
        }
        val excess = (startedAtBySeq.size - maximumRecords).coerceAtLeast(0)
        return maxOf(expiredPrefix, excess).coerceAtMost(startedAtBySeq.size)
    }

    /** Prune count from aggregates, without scanning every row. */
    fun pruneCount(total: Int, expiredPrefix: Int, maximumRecords: Int): Int =
        maxOf(expiredPrefix, (total - maximumRecords).coerceAtLeast(0))
            .coerceAtMost(total)

    data class ChainLink(val seq: Long, val prevHash: String?, val rowHash: String?)

    /**
     * Seq continuity + prev-hash linkage over the whole retained
     * chain, from the prune checkpoint (or genesis) to the head.
     * A deleted interior row shows up as a seq gap and a prev-hash
     * break at the next retained row; verifying only a returned
     * page cannot see either when the neighbours are not both on
     * the page. Problems are capped so a badly damaged chain does
     * not produce an unbounded report.
     */
    fun verifyContinuity(
        chain: List<ChainLink>,
        checkpointSeq: Long,
        checkpointHash: String?,
    ): List<String> {
        val problems = mutableListOf<String>()
        fun report(problem: String) {
            if (problems.size < 20) problems += problem
        }
        var expectedSeq = checkpointSeq + 1
        var expectedPrev = if (checkpointSeq == 0L) {
            GENESIS_HASH
        } else {
            checkpointHash ?: run {
                report("checkpoint at seq $checkpointSeq has no hash")
                GENESIS_HASH
            }
        }
        var previousSeq: Long? = null
        for (link in chain.sortedBy { it.seq }) {
            if (link.seq == previousSeq) {
                report("seq ${link.seq}: duplicate chain row")
                continue
            }
            if (link.seq != expectedSeq) {
                report(
                    if (link.seq > expectedSeq) {
                        "missing seq $expectedSeq..${link.seq - 1}: " +
                            "deleted interior row(s) or checkpoint gap"
                    } else {
                        "seq ${link.seq}: retained row at or before checkpoint " +
                            "seq $checkpointSeq"
                    },
                )
            }
            if (link.prevHash != expectedPrev) {
                report("seq ${link.seq}: prevHash does not continue the chain")
            }
            expectedSeq = link.seq + 1
            expectedPrev = link.rowHash ?: GENESIS_HASH
            previousSeq = link.seq
        }
        return problems
    }

    /**
     * Reconciliation outcome for an audit intent row: no operations
     * row (attempt may never have run) or a still-running one means
     * interrupted; a finalised operations row lends its outcome, so
     * the intent finalises into the chain instead of orphaning.
     */
    fun reconcileIntentOutcome(opsOutcome: String?): String =
        if (opsOutcome == null || opsOutcome == "running") "interrupted" else opsOutcome

    fun denialWindow(now: Long): Long = now / 60000L * 60000L

    val DENIAL_CODES = setOf(
        DikcizActorPipeline.ERROR_DENIED,
        DikcizRemotePolicy.ERROR_DENIED,
        DikcizMcpControlPlane.ERROR_READ_ONLY_VIOLATION,
        "remote_rate_limited",
        "remote_auth_required",
        "undo_privilege_denied",
        "revision_conflict",
        // T5 policy denials coalesce like other denial classes:
        // first in the minute window chains, repeats aggregate.
        DikcizPolicy.ERROR_DENIED,
        DikcizPolicy.ERROR_REQUIREMENT,
    )
}

/**
 * Thread-local audit linkage: parent activity + authorizedBy capture.
 * The frame also carries the dispatch's server-generated execution
 * identity (never the client requestId): same-type re-checks on this
 * thread recognise the dispatch's policy claim through it, while a
 * second dispatch — even one reusing the same client requestId and
 * arguments — runs under a fresh frame identity and claims afresh.
 */
internal object DikcizAuditContext {
    data class Frame(
        val activityId: String,
        val commandType: String,
        val executionId: String = DikcizActorPipeline.newExecutionId(),
        var authorizedBy: String? = null,
    )

    private val current = ThreadLocal<Frame?>()

    fun current(): Frame? = current.get()

    fun <T> withFrame(frame: Frame, action: () -> T): T {
        val previous = current.get()
        current.set(frame)
        return try {
            action()
        } finally {
            current.set(previous)
        }
    }

    /**
     * Record the grant that authorised the traced command, from the
     * execution-time pipeline check. Inner-wrapper checks for other
     * types never overwrite the outer row.
     */
    fun recordAuthorized(type: String, authorizedBy: String) {
        val frame = current.get() ?: return
        if (frame.commandType == type) frame.authorizedBy = authorizedBy
    }

    /**
     * Execution identity of the traced dispatch, for a re-check of
     * the same command type only. Inner-wrapper checks for other
     * types are distinct operations and must carry (or derive)
     * their own identity, never ride the outer dispatch's claim.
     */
    fun executionIdFor(type: String): String? =
        current.get()?.takeIf { it.commandType == type }?.executionId
}

internal data class DikcizAuditRetention(
    val retentionDays: Int = DikcizAudit.DEFAULT_RETENTION_DAYS,
    val maximumRecords: Int = DikcizAudit.DEFAULT_MAXIMUM_RECORDS,
)

internal object DikcizAudit {
    const val TYPE_CONFIGURE = "activityConfigure"
    const val DEFAULT_RETENTION_DAYS = 7
    const val MINIMUM_RETENTION_DAYS = 1
    const val MAXIMUM_RETENTION_DAYS = 90
    const val DEFAULT_MAXIMUM_RECORDS = 10000
    const val MINIMUM_MAXIMUM_RECORDS = 100
    const val MAXIMUM_MAXIMUM_RECORDS = 100_000
    private const val MAXIMUM_AGGREGATES = 4096
    private var store: Store? = null
    private var filesDir: File? = null
    private var keys: Keys? = null

    @Synchronized
    fun attach(context: Context) {
        if (store != null) return
        filesDir = context.filesDir
        store = Store(context.applicationContext)
        keys = Keys.load(context.filesDir)
        database().rawQuery("PRAGMA synchronous = FULL", null).use { it.moveToFirst() }
    }

    fun available(): Boolean = store != null && keys != null

    fun keyStorage(): String = keys?.storage ?: "unavailable"
    fun digestEpoch(): Int = keys?.epoch ?: 0

    private fun database(): SQLiteDatabase =
        requireNotNull(store) { "Audit storage is not attached" }.writableDatabase

    @Synchronized
    fun intent(
        activityId: String,
        actor: String,
        command: String,
        request: JSONObject,
        parentActivityId: String?,
        mutating: Boolean,
        startedAt: Long,
    ) {
        if (!available()) return
        val currentKeys = requireNotNull(keys)
        database().insertWithOnConflict("audit_rows", null, ContentValues().apply {
            put("activity_id", activityId)
            put("state", "intent")
            put("kind", "command")
            put("actor", actor)
            put("command", command)
            put(
                "digest",
                DikcizAuditProjection.digest(currentKeys.digestKey, command, request),
            )
            put("digest_epoch", currentKeys.epoch)
            put("parent_activity_id", parentActivityId)
            put("started_at", startedAt)
            put("mutating", if (mutating) 1 else 0)
            put("ops_applied", 0)
        }, SQLiteDatabase.CONFLICT_IGNORE)
    }

    /**
     * Finalise one row into the chain. Returns false when the row was
     * a coalesced denial repeat (caller deletes its operations row).
     */
    @Synchronized
    fun finalise(
        activityId: String,
        outcome: String,
        outcomeKnown: Boolean,
        code: String?,
        authorizedBy: String?,
        durationMs: Long,
        now: Long = System.currentTimeMillis(),
    ): Boolean {
        if (!available()) return true
        closeExpiredWindowsLocked(now)
        val db = database()
        val row = readRow(db, activityId) ?: return true
        if (row.state == "finalised") return true
        val denied = outcome == "rejected" && code in DikcizAuditChain.DENIAL_CODES
        if (denied) {
            val window = DikcizAuditChain.denialWindow(now)
            val aggregate = db.rawQuery(
                "SELECT repeat_count FROM aggregates WHERE actor = ? AND command = ? " +
                    "AND code = ? AND window_start = ?",
                arrayOf(row.actor, row.command, code, window.toString()),
            ).use { if (it.moveToFirst()) it.getLong(0) else null }
            if (aggregate != null) {
                db.execSQL(
                    "UPDATE aggregates SET repeat_count = repeat_count + 1 WHERE actor = ? " +
                        "AND command = ? AND code = ? AND window_start = ?",
                    arrayOf(row.actor, row.command, code, window.toString()),
                )
                db.delete("audit_rows", "activity_id = ?", arrayOf(activityId))
                return false
            }
            db.insertWithOnConflict("aggregates", null, ContentValues().apply {
                put("actor", row.actor)
                put("command", row.command)
                put("code", code)
                put("window_start", window)
                put("repeat_count", 0)
                put("first_activity_id", activityId)
                put("mutating", if (row.mutating) 1 else 0)
            }, SQLiteDatabase.CONFLICT_IGNORE)
            trimAggregatesLocked()
        }
        finaliseLocked(
            activityId = activityId,
            outcome = outcome,
            outcomeKnown = outcomeKnown,
            code = code,
            authorizedBy = if (denied) null else authorizedBy,
            durationMs = durationMs,
        )
        return true
    }

    /** Drop an intent that must never chain (unauthenticated attempt). */
    @Synchronized
    fun discardIntent(activityId: String) {
        if (!available()) return
        database().delete(
            "audit_rows", "activity_id = ? AND state = 'intent'", arrayOf(activityId),
        )
    }

    @Synchronized
    fun markOpsApplied(activityId: String) {
        if (!available()) return
        database().execSQL(
            "UPDATE audit_rows SET ops_applied = 1 WHERE activity_id = ?",
            arrayOf(activityId),
        )
    }

    @Synchronized
    fun noteUnauthenticated(transport: String) {
        if (!available()) return
        val db = database()
        val now = System.currentTimeMillis()
        db.execSQL(
            "INSERT INTO unauthenticated (transport, count, last_seen) VALUES (?, 1, ?) " +
                "ON CONFLICT(transport) DO UPDATE SET count = count + 1, last_seen = excluded.last_seen",
            arrayOf(transport, now.toString()),
        )
    }

    @Synchronized
    fun unauthenticatedCounters(): JSONObject {
        val result = JSONObject()
        if (!available()) return result
        database().rawQuery(
            "SELECT transport, count, last_seen FROM unauthenticated ORDER BY transport",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.put(
                    cursor.getString(0),
                    JSONObject().put("count", cursor.getLong(1))
                        .put("lastSeenAt", cursor.getLong(2)),
                )
            }
        }
        return result
    }

    fun retention(): DikcizAuditRetention {
        val dir = filesDir ?: return DikcizAuditRetention()
        val file = File(dir, "control/audit-retention.json")
        if (!file.isFile) return DikcizAuditRetention()
        return runCatching {
            val document = JSONObject(file.readText())
            DikcizAuditRetention(
                retentionDays = document
                    .optInt("retentionDays", DEFAULT_RETENTION_DAYS)
                    .coerceIn(MINIMUM_RETENTION_DAYS, MAXIMUM_RETENTION_DAYS),
                maximumRecords = document
                    .optInt("maximumRecords", DEFAULT_MAXIMUM_RECORDS)
                    .coerceIn(
                        MINIMUM_MAXIMUM_RECORDS, MAXIMUM_MAXIMUM_RECORDS,
                    ),
            )
        }.getOrDefault(DikcizAuditRetention())
    }

    @Synchronized
    fun configure(request: JSONObject): JSONObject {
        val current = retention()
        val updated = DikcizAuditRetention(
            retentionDays = if (request.has("retentionDays")) {
                request.getInt("retentionDays")
            } else {
                current.retentionDays
            },
            maximumRecords = if (request.has("maximumRecords")) {
                request.getInt("maximumRecords")
            } else {
                current.maximumRecords
            },
        )
        if (updated.retentionDays !in
            MINIMUM_RETENTION_DAYS..MAXIMUM_RETENTION_DAYS ||
            updated.maximumRecords !in
                MINIMUM_MAXIMUM_RECORDS..MAXIMUM_MAXIMUM_RECORDS
        ) {
            DikcizNativeCommands.invalid(
                "retentionDays must be " +
                    "$MINIMUM_RETENTION_DAYS..$MAXIMUM_RETENTION_DAYS and " +
                    "maximumRecords $MINIMUM_MAXIMUM_RECORDS.." +
                    "$MAXIMUM_MAXIMUM_RECORDS",
            )
        }
        val dir = requireNotNull(filesDir)
        val control = File(dir, "control").apply { mkdirs() }
        writeFileSync(
            File(control, "audit-retention.json"),
            JSONObject().put("retentionDays", updated.retentionDays)
                .put("maximumRecords", updated.maximumRecords)
                .toString().toByteArray(Charsets.UTF_8),
        )
        var rotated = false
        if (request.optBoolean("rotateAuditKeys", false)) {
            keys = requireNotNull(keys).rotated(dir)
            rotated = true
        }
        return JSONObject()
            .put("retentionDays", updated.retentionDays)
            .put("maximumRecords", updated.maximumRecords)
            .put("digestEpoch", digestEpoch())
            .put("keyStorage", keyStorage())
            .put("keysRotated", rotated)
            .put("chainHead", chainHead())
            .put("checkpoint", checkpoint() ?: JSONObject.NULL)
    }

    @Synchronized
    fun chainHead(): JSONObject {
        if (!available()) return JSONObject().put("seq", 0)
            .put("rowHash", DikcizAuditChain.GENESIS_HASH)
        val db = database()
        return db.rawQuery(
            "SELECT seq, row_hash FROM audit_rows WHERE state = 'finalised' " +
                "ORDER BY seq DESC LIMIT 1",
            null,
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                JSONObject().put("seq", cursor.getLong(0)).put("rowHash", cursor.getString(1))
            } else {
                val checkpoint = checkpointLocked(db)
                JSONObject().put("seq", checkpoint?.optLong("lastPrunedSeq") ?: 0)
                    .put(
                        "rowHash",
                        checkpoint?.optString("lastPrunedHash")
                            ?: DikcizAuditChain.GENESIS_HASH,
                    )
            }
        }
    }

    @Synchronized
    fun checkpoint(): JSONObject? = if (available()) checkpointLocked(database()) else null

    private fun checkpointLocked(db: SQLiteDatabase): JSONObject? =
        db.rawQuery(
            "SELECT last_pruned_seq, last_pruned_hash, pruned_count, at, signature, epoch " +
                "FROM checkpoints ORDER BY id DESC LIMIT 1",
            null,
        ).use { cursor ->
            if (!cursor.moveToFirst()) {
                null
            } else {
                JSONObject().put("lastPrunedSeq", cursor.getLong(0))
                    .put("lastPrunedHash", cursor.getString(1))
                    .put("prunedCount", cursor.getLong(2))
                    .put("at", cursor.getLong(3))
                    .put("signature", cursor.getString(4))
                    .put("epoch", cursor.getInt(5))
            }
        }

    data class Row(
        val activityId: String,
        val seq: Long?,
        val prevHash: String?,
        val rowHash: String?,
        val state: String,
        val kind: String,
        val actor: String,
        val command: String,
        val authorizedBy: String?,
        val digest: String?,
        val digestEpoch: Int,
        val parentActivityId: String?,
        val outcome: String?,
        val outcomeKnown: Boolean,
        val code: String?,
        val startedAt: Long,
        val durationMs: Long,
        val mutating: Boolean,
        val repeatCount: Long,
        val windowStart: Long?,
        val windowEnd: Long?,
        val opsApplied: Boolean,
    ) {
        fun canonicalFields(): Map<String, Any?> = mapOf(
            "activityId" to activityId,
            "seq" to seq,
            "actor" to actor,
            "command" to command,
            "authorizedBy" to authorizedBy,
            "argumentsDigest" to digest,
            "digestEpoch" to digestEpoch,
            "parentActivityId" to parentActivityId,
            "outcome" to outcome,
            "outcomeKnown" to outcomeKnown,
            "code" to code,
            "startedAt" to startedAt,
            "durationMilliseconds" to durationMs,
            "mutating" to mutating,
            "kind" to kind,
            "repeatCount" to repeatCount,
            "windowStart" to windowStart,
            "windowEnd" to windowEnd,
        )

        fun auditFields(): JSONObject = JSONObject()
            .put("auditAvailable", kind != "reconciliation")
            .put("argumentsDigest", digest ?: JSONObject.NULL)
            .put("digestEpoch", digestEpoch)
            .put("authorizedBy", authorizedBy ?: JSONObject.NULL)
            .put("parentActivityId", parentActivityId ?: JSONObject.NULL)
            .put("seq", seq ?: JSONObject.NULL)
            .put("prevHash", prevHash ?: JSONObject.NULL)
            .put("rowHash", rowHash ?: JSONObject.NULL)
            .put("auditKind", kind)
    }

    @Synchronized
    fun rowsFor(activityIds: Collection<String>): Map<String, Row> {
        if (!available() || activityIds.isEmpty()) return emptyMap()
        val db = database()
        val result = mutableMapOf<String, Row>()
        for (chunk in activityIds.chunked(400)) {
            val placeholders = chunk.joinToString(",") { "?" }
            db.rawQuery(
                "SELECT $COLUMNS FROM audit_rows WHERE activity_id IN ($placeholders)",
                chunk.toTypedArray(),
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val row = cursorRow(cursor)
                    result[row.activityId] = row
                }
            }
        }
        return result
    }

    /** Denial summary + live aggregate items for activityRead merging. */
    @Synchronized
    fun denialItems(
        actor: String?,
        command: String?,
        since: Long?,
        until: Long?,
    ): List<JSONObject> {
        if (!available()) return emptyList()
        closeExpiredWindowsLocked(System.currentTimeMillis())
        val db = database()
        val items = mutableListOf<JSONObject>()
        db.rawQuery(
            "SELECT $COLUMNS FROM audit_rows WHERE kind = 'denial_summary' " +
                "ORDER BY started_at DESC LIMIT 1000",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val row = cursorRow(cursor)
                if (actor != null && row.actor != actor) continue
                if (command != null && row.command != command) continue
                if (since != null && row.startedAt < since) continue
                if (until != null && row.startedAt > until) continue
                items += JSONObject()
                    .put("id", row.activityId).put("requestId", "")
                    .put("actor", row.actor).put("actorName", row.actor)
                    .put("command", row.command).put("startedAt", row.startedAt)
                    .put("durationMilliseconds", 0).put("executorThreadCpuMilliseconds", 0)
                    .put("outcome", "rejected").put("outcomeKnown", true)
                    .put("code", row.code ?: JSONObject.NULL).put("mutating", row.mutating)
                    .put("cancellationRequested", false)
                    .put("repeatCount", row.repeatCount)
                    .put("windowStart", row.windowStart ?: JSONObject.NULL)
                    .put("windowEnd", row.windowEnd ?: JSONObject.NULL)
                    .put("unfinalised", false)
                    .also { item ->
                        row.auditFields().keys().forEach { key -> item.put(key, row.auditFields().get(key)) }
                    }
            }
        }
        db.rawQuery(
            "SELECT actor, command, code, window_start, repeat_count, mutating FROM aggregates " +
                "WHERE repeat_count > 0 ORDER BY window_start DESC LIMIT 1000",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val aggregateActor = cursor.getString(0)
                val aggregateCommand = cursor.getString(1)
                val windowStart = cursor.getLong(3)
                if (actor != null && aggregateActor != actor) continue
                if (command != null && aggregateCommand != command) continue
                if (since != null && windowStart < since) continue
                if (until != null && windowStart > until) continue
                items += JSONObject()
                    .put("id", "denial-aggregate:$aggregateActor:$aggregateCommand:$windowStart")
                    .put("requestId", "").put("actor", aggregateActor)
                    .put("actorName", aggregateActor).put("command", aggregateCommand)
                    .put("startedAt", windowStart).put("durationMilliseconds", 0)
                    .put("executorThreadCpuMilliseconds", 0)
                    .put("outcome", "rejected").put("outcomeKnown", true)
                    .put("code", cursor.getString(2)).put("mutating", cursor.getInt(5) == 1)
                    .put("cancellationRequested", false)
                    .put("repeatCount", cursor.getLong(4))
                    .put("windowStart", windowStart)
                    .put("windowEnd", windowStart + 60000)
                    .put("unfinalised", true).put("auditAvailable", false)
                    .put("auditKind", "denial_aggregate")
            }
        }
        return items
    }

    /**
     * Verify the returned page's row hashes plus whole-chain
     * continuity (§3.3): every retained finalised row from the
     * prune checkpoint (or genesis) to the head must form a
     * contiguous seq run with prev-hash linkage, so a deleted
     * interior row fails verification even when neither neighbour
     * is on the returned page. Page rows must also still exist in
     * the chain with the hash they were read with.
     */
    @Synchronized
    fun verify(rows: Collection<Row>): JSONObject {
        val currentKeys = keys
        val problems = JSONArray()
        var verified = 0
        val chain = mutableListOf<DikcizAuditChain.ChainLink>()
        val chainBySeq = mutableMapOf<Long, DikcizAuditChain.ChainLink>()
        if (available()) {
            database().rawQuery(
                "SELECT seq, prev_hash, row_hash FROM audit_rows " +
                    "WHERE state = 'finalised' AND seq IS NOT NULL ORDER BY seq",
                null,
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val link = DikcizAuditChain.ChainLink(
                        cursor.getLong(0), cursor.getString(1), cursor.getString(2),
                    )
                    chain += link
                    chainBySeq[link.seq] = link
                }
            }
        } else {
            problems.put("audit storage unavailable")
        }
        val checkpoint = checkpoint()
        val checkpointSeq = checkpoint?.optLong("lastPrunedSeq") ?: 0L
        val checkpointHash = checkpoint?.optString("lastPrunedHash")
            ?.takeIf { it.isNotEmpty() }
        val continuityProblems = if (available()) {
            DikcizAuditChain.verifyContinuity(chain, checkpointSeq, checkpointHash)
        } else {
            emptyList()
        }
        continuityProblems.forEach { problems.put(it) }
        for (row in rows) {
            if (row.state != "finalised" || row.seq == null) continue
            val retained = chainBySeq[row.seq]
            if (retained == null || retained.rowHash != row.rowHash) {
                problems.put("seq ${row.seq}: page row is not in the retained chain")
                continue
            }
            val chainKey = currentKeys?.chainKey(row.digestEpoch)
            if (chainKey == null) {
                problems.put("seq ${row.seq}: chain key for epoch ${row.digestEpoch} unavailable")
                continue
            }
            val expected = DikcizAuditChain.rowHash(
                chainKey, row.prevHash ?: DikcizAuditChain.GENESIS_HASH, row.canonicalFields(),
            )
            if (expected != row.rowHash) {
                problems.put("seq ${row.seq}: row hash mismatch")
                continue
            }
            verified++
        }
        var checkpointVerified = true
        if (checkpoint != null) {
            val epoch = checkpoint.optInt("epoch", digestEpoch())
            val chainKey = currentKeys?.chainKey(epoch)
            val expected = chainKey?.let {
                DikcizAuditChain.checkpointSignature(
                    it,
                    checkpoint.getLong("lastPrunedSeq"),
                    checkpoint.getString("lastPrunedHash"),
                    checkpoint.getLong("prunedCount"),
                    checkpoint.getLong("at"),
                )
            }
            checkpointVerified = expected != null && expected == checkpoint.optString("signature")
            if (!checkpointVerified) problems.put("checkpoint signature mismatch")
            // Continuity from the checkpoint into the first retained
            // row is part of verifyContinuity; a checkpoint whose
            // next seq is missing fails there, not silently here.
            if (continuityProblems.isNotEmpty()) checkpointVerified = false
        }
        return JSONObject()
            .put("verified", problems.length() == 0)
            .put("verifiedRows", verified)
            .put("chainRows", chain.size)
            .put("continuityVerified", continuityProblems.isEmpty() && available())
            .put("checkpointVerified", checkpointVerified)
            .put("problems", problems)
    }

    /**
     * Coordinated prune: audit prefix (checkpoint) before operations
     * rows. Returns activity IDs whose operations rows may be deleted.
     * Aggregate queries only (count, first non-expired seq, the
     * pruned prefix itself) instead of scanning every finalised row.
     * A seq gap in or before the pruned prefix refuses the prune:
     * checkpointing over a deleted interior row would launder the
     * deletion into a signed checkpoint and hide it from verify.
     */
    @Synchronized
    fun prune(now: Long = System.currentTimeMillis()): List<String> {
        if (!available()) return emptyList()
        closeExpiredWindowsLocked(now)
        val retention = retention()
        val cutoff = now - retention.retentionDays * 24L * 60 * 60 * 1000
        val db = database()
        fun longQuery(sql: String, args: Array<String>? = null): Long? =
            db.rawQuery(sql, args).use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
            }
        val total = longQuery(
            "SELECT COUNT(*) FROM audit_rows WHERE state = 'finalised'",
        )?.toInt() ?: 0
        if (total == 0) return emptyList()
        val firstNonExpiredSeq = longQuery(
            "SELECT MIN(seq) FROM audit_rows WHERE state = 'finalised' " +
                "AND started_at >= ?",
            arrayOf(cutoff.toString()),
        )
        val expiredPrefix = if (firstNonExpiredSeq == null) {
            total
        } else {
            longQuery(
                "SELECT COUNT(*) FROM audit_rows WHERE state = 'finalised' AND seq < ?",
                arrayOf(firstNonExpiredSeq.toString()),
            )?.toInt() ?: 0
        }
        val count = DikcizAuditChain.pruneCount(total, expiredPrefix, retention.maximumRecords)
        if (count == 0) return emptyList()
        val pruned = mutableListOf<Pair<Long, String>>()
        db.rawQuery(
            "SELECT seq, activity_id FROM audit_rows WHERE state = 'finalised' " +
                "ORDER BY seq LIMIT ?",
            arrayOf(count.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                pruned += cursor.getLong(0) to cursor.getString(1)
            }
        }
        if (pruned.size != count) return emptyList()
        val previousCheckpoint = checkpointLocked(db)
        val expectedFirstSeq = (previousCheckpoint?.optLong("lastPrunedSeq") ?: 0L) + 1
        val firstSeq = pruned.first().first
        val lastSeq = pruned.last().first
        if (firstSeq != expectedFirstSeq || lastSeq - firstSeq + 1 != count.toLong()) {
            // Gap before/inside the prefix: leave every row in place
            // for verifyChain to report; never checkpoint over it.
            return emptyList()
        }
        val lastHash = db.rawQuery(
            "SELECT row_hash FROM audit_rows WHERE seq = ?",
            arrayOf(lastSeq.toString()),
        ).use { if (it.moveToFirst()) it.getString(0) else DikcizAuditChain.GENESIS_HASH }
        val totalPruned = (previousCheckpoint?.optLong("prunedCount") ?: 0) + count
        val currentKeys = requireNotNull(keys)
        db.beginTransaction()
        try {
            db.delete("audit_rows", "seq IS NOT NULL AND seq <= ?", arrayOf(lastSeq.toString()))
            db.insertOrThrow("checkpoints", null, ContentValues().apply {
                put("last_pruned_seq", lastSeq)
                put("last_pruned_hash", lastHash)
                put("pruned_count", totalPruned)
                put("at", now)
                put(
                    "signature",
                    DikcizAuditChain.checkpointSignature(
                        currentKeys.chainKey(currentKeys.epoch)!!,
                        lastSeq, lastHash, totalPruned, now,
                    ),
                )
                put("epoch", currentKeys.epoch)
            })
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return pruned.map { it.second }
    }

    /**
     * Startup reconciliation (R5), idempotent. [ops] is the operations
     * database; audit finalisation happens first, then ops updates,
     * then opsApplied markers. Never leaves a silent hole.
     */
    @Synchronized
    fun reconcile(ops: SQLiteDatabase) {
        if (!available()) return
        val db = database()
        val now = System.currentTimeMillis()
        closeExpiredWindowsLocked(now)
        // Audit-finalised without ops update: apply outcome from audit.
        val unapplied = mutableListOf<Row>()
        db.rawQuery(
            "SELECT $COLUMNS FROM audit_rows WHERE state = 'finalised' AND ops_applied = 0 " +
                "AND kind = 'command' ORDER BY seq",
            null,
        ).use { cursor -> while (cursor.moveToNext()) unapplied += cursorRow(cursor) }
        for (row in unapplied) {
            val exists = ops.rawQuery(
                "SELECT COUNT(*) FROM activity WHERE id = ?",
                arrayOf(row.activityId),
            ).use { it.moveToFirst(); it.getInt(0) > 0 }
            if (exists) {
                ops.update("activity", ContentValues().apply {
                    put("outcome", row.outcome ?: "interrupted")
                    put("outcome_known", if (row.outcomeKnown) 1 else 0)
                    put("code", row.code)
                    put("duration", row.durationMs)
                }, "id = ?", arrayOf(row.activityId))
            }
            markOpsApplied(row.activityId)
        }
        // Running ops rows (crash mid-command): finalise interrupted
        // in start order and chain them now.
        val running = mutableListOf<Array<String>>()
        ops.rawQuery(
            "SELECT id, actor, command, started, mutating FROM activity " +
                "WHERE outcome = 'running' ORDER BY started, rowid",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                running += arrayOf(
                    cursor.getString(0), cursor.getString(1), cursor.getString(2),
                    cursor.getLong(3).toString(), cursor.getInt(4).toString(),
                )
            }
        }
        for (row in running) {
            val id = row[0]
            val actor = row[1]
            val command = row[2]
            val started = row[3]
            val mutating = row[4]
            if (readRow(db, id) == null) {
                intent(id, actor, command, JSONObject(), null, mutating == "1", started.toLong())
            }
            finaliseLocked(id, "interrupted", false, null, null, 0)
            ops.update("activity", ContentValues().apply {
                put("outcome", "interrupted")
                put("outcome_known", 0)
            }, "id = ?", arrayOf(id))
            markOpsApplied(id)
        }
        // Every remaining audit intent finalises here, so none
        // orphans: no ops row (the attempt may never have run) or a
        // still-running one finalises interrupted; a finalised ops
        // row lends its outcome/code/duration. Previously an intent
        // whose ops row had finalised was left in intent state
        // forever, invisible to the chain and to pruning.
        val orphanIntents = mutableListOf<Row>()
        db.rawQuery(
            "SELECT $COLUMNS FROM audit_rows WHERE state = 'intent' ORDER BY started_at",
            null,
        ).use { cursor -> while (cursor.moveToNext()) orphanIntents += cursorRow(cursor) }
        for (row in orphanIntents) {
            val opsRow = ops.rawQuery(
                "SELECT outcome, outcome_known, code, duration FROM activity WHERE id = ?",
                arrayOf(row.activityId),
            ).use { cursor ->
                if (cursor.moveToFirst()) {
                    arrayOf(
                        cursor.getString(0),
                        cursor.getInt(1).toString(),
                        cursor.getString(2),
                        cursor.getLong(3).toString(),
                    )
                } else {
                    null
                }
            }
            val outcome = DikcizAuditChain.reconcileIntentOutcome(opsRow?.get(0))
            finaliseLocked(
                row.activityId,
                outcome,
                outcomeKnown = outcome != "interrupted" && opsRow?.get(1) == "1",
                code = if (outcome == "interrupted") null else opsRow?.get(2),
                authorizedBy = null,
                durationMs = opsRow?.get(3)?.toLongOrNull() ?: 0,
            )
            markOpsApplied(row.activityId)
        }
        // Non-command finalised rows (denial summaries, system and
        // reconciliation rows) have no ops row to apply to; a crash
        // between finalise and markOpsApplied must not leave them
        // looking unapplied forever.
        db.execSQL(
            "UPDATE audit_rows SET ops_applied = 1 WHERE state = 'finalised' " +
                "AND kind != 'command' AND ops_applied = 0",
        )
        // Ops-finalised without audit finalisation: one chained
        // reconciliation row naming the gap; those rows read as
        // auditAvailable:false. Never a silent hole.
        val auditedIds = db.rawQuery("SELECT activity_id FROM audit_rows", null).use { cursor ->
            buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }
        val missing = ops.rawQuery(
            "SELECT id FROM activity WHERE outcome != 'running'",
            null,
        ).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }.filter { it !in auditedIds }
        if (missing.isNotEmpty()) {
            // One chained row per distinct gap set (keyed by the hash
            // of the missing IDs, stored as the row digest): repeat
            // startups over the same pre-audit rows stay quiet, a new
            // gap is never silent.
            val gapHash = DikcizCanonicalJson.sha256Hex(
                missing.sorted().joinToString("\n").toByteArray(Charsets.UTF_8),
            )
            val already = db.rawQuery(
                "SELECT COUNT(*) FROM audit_rows WHERE kind = 'reconciliation' AND digest = ?",
                arrayOf(gapHash),
            ).use { it.moveToFirst(); it.getInt(0) }
            if (already == 0) {
                val id = "reconciliation:" + UUID.randomUUID().toString()
                intent(id, "system:audit", "auditReconcile", JSONObject(), null, false, now)
                db.execSQL(
                    "UPDATE audit_rows SET kind = 'reconciliation', repeat_count = ?, " +
                        "digest = ? WHERE activity_id = ?",
                    arrayOf(missing.size.toString(), gapHash, id),
                )
                finaliseLocked(id, "completed", true, "audit_gap_reconciled", "local:system", 0)
                markOpsApplied(id)
            }
        }
    }

    /**
     * Record a policy denial. When the denial is the traced
     * command itself, the trace row already carries the code, so
     * nothing extra is written. Inner-command and automation-action
     * denials get their own coalesced row linked to the parent.
     * The message (rule id/reason) is not stored: audit rows carry
     * codes and digests, never free text.
     */
    fun recordPolicyDenial(
        actor: DikcizActor,
        target: String,
        code: String,
        @Suppress("UNUSED_PARAMETER") message: String,
    ) {
        if (!available()) return
        val frame = DikcizAuditContext.current()
        if (frame != null && frame.commandType == target) return
        val id = "policy:" + UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        intent(
            id, actor.effective.label, target, JSONObject(),
            frame?.activityId ?: actor.parent, true, now,
        )
        finalise(id, "rejected", true, code, null, 0, now)
    }

    /** Append a finalised system audit row (undo recovery, etc.). */
    @Synchronized
    fun recordSystemEvent(command: String, code: String?) {
        if (!available()) return
        val id = "system:" + UUID.randomUUID().toString()
        intent(id, "system:audit", command, JSONObject(), null, true, System.currentTimeMillis())
        finaliseLocked(id, "completed", true, code, "local:system", 0)
        markOpsApplied(id)
    }

    private fun finaliseLocked(
        activityId: String,
        outcome: String,
        outcomeKnown: Boolean,
        code: String?,
        authorizedBy: String?,
        durationMs: Long,
    ) {
        val db = database()
        val row = readRow(db, activityId) ?: return
        if (row.state == "finalised") return
        val currentKeys = requireNotNull(keys)
        db.beginTransaction()
        try {
            val head = db.rawQuery(
                "SELECT seq, row_hash FROM audit_rows WHERE state = 'finalised' " +
                    "ORDER BY seq DESC LIMIT 1",
                null,
            ).use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getLong(0) to cursor.getString(1)
                } else {
                    val checkpoint = checkpointLocked(db)
                    (checkpoint?.optLong("lastPrunedSeq") ?: 0L) to
                        (checkpoint?.optString("lastPrunedHash")
                            ?: DikcizAuditChain.GENESIS_HASH)
                }
            }
            val seq = head.first + 1
            val finalRow = row.copy(
                seq = seq,
                prevHash = head.second,
                state = "finalised",
                outcome = outcome,
                outcomeKnown = outcomeKnown,
                code = code,
                authorizedBy = authorizedBy,
                durationMs = durationMs,
            )
            // If the intent epoch's chain key was lost (corrupt key
            // record), chain under the current epoch and record that
            // epoch on the row so verification stays honest.
            val chainEpoch = if (currentKeys.chainKey(row.digestEpoch) != null) {
                row.digestEpoch
            } else {
                currentKeys.epoch
            }
            val hash = DikcizAuditChain.rowHash(
                requireNotNull(currentKeys.chainKey(chainEpoch)),
                head.second,
                finalRow.copy(digestEpoch = chainEpoch).canonicalFields(),
            )
            db.update("audit_rows", ContentValues().apply {
                put("seq", seq)
                put("prev_hash", head.second)
                put("row_hash", hash)
                put("state", "finalised")
                put("outcome", outcome)
                put("outcome_known", if (outcomeKnown) 1 else 0)
                put("code", code)
                put("authorized_by", authorizedBy)
                put("duration_ms", durationMs)
                put("digest_epoch", chainEpoch)
            }, "activity_id = ?", arrayOf(activityId))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun closeExpiredWindowsLocked(now: Long) {
        if (!available()) return
        val db = database()
        val currentWindow = DikcizAuditChain.denialWindow(now)
        data class Aggregate(
            val actor: String, val command: String, val code: String,
            val windowStart: Long, val repeatCount: Long,
            val firstId: String, val mutating: Boolean,
        )
        val expired = mutableListOf<Aggregate>()
        db.rawQuery(
            "SELECT actor, command, code, window_start, repeat_count, first_activity_id, mutating " +
                "FROM aggregates WHERE window_start < ? ORDER BY window_start",
            arrayOf(currentWindow.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                expired += Aggregate(
                    cursor.getString(0), cursor.getString(1), cursor.getString(2),
                    cursor.getLong(3), cursor.getLong(4),
                    cursor.getString(5) ?: "", cursor.getInt(6) == 1,
                )
            }
        }
        for (aggregate in expired) {
            db.delete(
                "aggregates",
                "actor = ? AND command = ? AND code = ? AND window_start = ?",
                arrayOf(
                    aggregate.actor, aggregate.command, aggregate.code,
                    aggregate.windowStart.toString(),
                ),
            )
            if (aggregate.repeatCount <= 0) continue
            val id = "denial-summary:" + UUID.randomUUID().toString()
            intent(
                id, aggregate.actor, aggregate.command, JSONObject(),
                aggregate.firstId.ifEmpty { null }, aggregate.mutating,
                aggregate.windowStart,
            )
            db.execSQL(
                "UPDATE audit_rows SET kind = 'denial_summary', repeat_count = ?, " +
                    "window_start = ?, window_end = ? WHERE activity_id = ?",
                arrayOf(
                    aggregate.repeatCount.toString(),
                    aggregate.windowStart.toString(),
                    (aggregate.windowStart + 60000).toString(), id,
                ),
            )
            finaliseLocked(id, "rejected", true, aggregate.code, null, 0)
            markOpsApplied(id)
        }
    }

    private fun trimAggregatesLocked() {
        val db = database()
        val count = db.rawQuery("SELECT COUNT(*) FROM aggregates", null)
            .use { it.moveToFirst(); it.getInt(0) }
        if (count <= MAXIMUM_AGGREGATES) return
        // Bound distinct denial keys: close oldest windows early
        // (summaries finalise) rather than dropping counts.
        val oldest = db.rawQuery(
            "SELECT MIN(window_start) FROM aggregates", null,
        ).use { it.moveToFirst(); if (it.isNull(0)) null else it.getLong(0) } ?: return
        closeExpiredWindowsLocked(oldest + 60000)
        if (db.rawQuery("SELECT COUNT(*) FROM aggregates", null)
                .use { it.moveToFirst(); it.getInt(0) } > MAXIMUM_AGGREGATES
        ) {
            db.execSQL(
                "DELETE FROM aggregates WHERE window_start = (SELECT MIN(window_start) FROM aggregates)",
            )
        }
    }

    private fun readRow(db: SQLiteDatabase, activityId: String): Row? =
        db.rawQuery(
            "SELECT $COLUMNS FROM audit_rows WHERE activity_id = ?",
            arrayOf(activityId),
        ).use { cursor -> if (cursor.moveToFirst()) cursorRow(cursor) else null }

    private fun cursorRow(cursor: android.database.Cursor): Row = Row(
        activityId = cursor.getString(0),
        seq = if (cursor.isNull(1)) null else cursor.getLong(1),
        prevHash = cursor.getString(2),
        rowHash = cursor.getString(3),
        state = cursor.getString(4),
        kind = cursor.getString(5),
        actor = cursor.getString(6),
        command = cursor.getString(7),
        authorizedBy = cursor.getString(8),
        digest = cursor.getString(9),
        digestEpoch = cursor.getInt(10),
        parentActivityId = cursor.getString(11),
        outcome = cursor.getString(12),
        outcomeKnown = cursor.getInt(13) == 1,
        code = cursor.getString(14),
        startedAt = cursor.getLong(15),
        durationMs = cursor.getLong(16),
        mutating = cursor.getInt(17) == 1,
        repeatCount = cursor.getLong(18),
        windowStart = if (cursor.isNull(19)) null else cursor.getLong(19),
        windowEnd = if (cursor.isNull(20)) null else cursor.getLong(20),
        opsApplied = cursor.getInt(21) == 1,
    )

    private const val COLUMNS =
        "activity_id, seq, prev_hash, row_hash, state, kind, actor, command, " +
            "authorized_by, digest, digest_epoch, parent_activity_id, outcome, " +
            "outcome_known, code, started_at, duration_ms, mutating, repeat_count, " +
            "window_start, window_end, ops_applied"

    private fun writeFileSync(file: File, bytes: ByteArray) {
        val temporary = File(file.parentFile, file.name + ".tmp")
        FileOutputStream(temporary).use { stream ->
            stream.write(bytes)
            stream.flush()
            stream.fd.sync()
        }
        check(temporary.renameTo(file)) { "atomic write failed: ${file.name}" }
    }

    private class Store(context: Context) :
        SQLiteOpenHelper(context, "dikciz-audit.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE audit_rows (activity_id TEXT PRIMARY KEY, seq INTEGER UNIQUE, " +
                    "prev_hash TEXT, row_hash TEXT, state TEXT NOT NULL, kind TEXT NOT NULL, " +
                    "actor TEXT NOT NULL, command TEXT NOT NULL, authorized_by TEXT, " +
                    "digest TEXT, digest_epoch INTEGER NOT NULL, parent_activity_id TEXT, " +
                    "outcome TEXT, outcome_known INTEGER NOT NULL DEFAULT 0, code TEXT, " +
                    "started_at INTEGER NOT NULL, duration_ms INTEGER NOT NULL DEFAULT 0, " +
                    "mutating INTEGER NOT NULL DEFAULT 0, repeat_count INTEGER NOT NULL DEFAULT 0, " +
                    "window_start INTEGER, window_end INTEGER, " +
                    "ops_applied INTEGER NOT NULL DEFAULT 0)",
            )
            db.execSQL("CREATE INDEX audit_seq ON audit_rows(seq)")
            db.execSQL("CREATE INDEX audit_started ON audit_rows(started_at)")
            db.execSQL(
                "CREATE TABLE checkpoints (id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "last_pruned_seq INTEGER NOT NULL, last_pruned_hash TEXT NOT NULL, " +
                    "pruned_count INTEGER NOT NULL, at INTEGER NOT NULL, " +
                    "signature TEXT NOT NULL, epoch INTEGER NOT NULL)",
            )
            db.execSQL(
                "CREATE TABLE aggregates (actor TEXT NOT NULL, command TEXT NOT NULL, " +
                    "code TEXT NOT NULL, window_start INTEGER NOT NULL, " +
                    "repeat_count INTEGER NOT NULL, first_activity_id TEXT, " +
                    "mutating INTEGER NOT NULL DEFAULT 0, " +
                    "PRIMARY KEY (actor, command, code, window_start))",
            )
            db.execSQL(
                "CREATE TABLE unauthenticated (transport TEXT PRIMARY KEY, " +
                    "count INTEGER NOT NULL, last_seen INTEGER NOT NULL)",
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            check(oldVersion == newVersion) { "audit DB downgrade/upgrade is not supported" }
        }
    }

    /**
     * Digest + chain keys, generated on device and stored in private
     * storage wrapped by an Android Keystore key. Rotation starts a
     * new digest epoch recorded per row; old chain keys are retained
     * (wrapped) so verification survives rotation, old digest keys
     * are dropped so digests stop being correlatable across epochs.
     */
    private class Keys(
        val epoch: Int,
        val digestKey: ByteArray,
        private val chainKeys: Map<Int, ByteArray>,
        val storage: String,
    ) {
        fun chainKey(epoch: Int): ByteArray? = chainKeys[epoch]

        fun rotated(filesDir: File): Keys {
            val next = Keys(
                epoch = epoch + 1,
                digestKey = randomKey(),
                chainKeys = chainKeys + (epoch + 1 to randomKey()),
                storage = storage,
            )
            next.persist(filesDir)
            return next
        }

        fun persist(filesDir: File) {
            val control = File(filesDir, "control").apply { mkdirs() }
            val epochs = JSONObject()
            for ((epochNumber, chainKey) in chainKeys) {
                val entry = JSONObject().put("chain", wrap(chainKey))
                if (epochNumber == epoch) entry.put("digest", wrap(digestKey))
                epochs.put(epochNumber.toString(), entry)
            }
            val document = JSONObject().put("version", 1).put("epoch", epoch)
                .put("storage", storage).put("epochs", epochs)
            writeFileSync(
                File(control, "audit-keys.json"),
                document.toString().toByteArray(Charsets.UTF_8),
            )
        }

        private fun wrap(raw: ByteArray): JSONObject {
            if (storage != STORAGE_KEYSTORE) {
                return JSONObject().put("raw", Base64.encodeToString(raw, Base64.NO_WRAP))
            }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, keystoreKey())
            return JSONObject()
                .put("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
                .put(
                    "data",
                    Base64.encodeToString(cipher.doFinal(raw), Base64.NO_WRAP),
                )
        }

        companion object {
            const val STORAGE_KEYSTORE = "keystore"
            const val STORAGE_PRIVATE_FILE = "private_file_fallback"
            private const val ALIAS = "dikciz-audit-wrap-v1"
            private val RANDOM = SecureRandom()

            fun randomKey(): ByteArray = ByteArray(32).also { RANDOM.nextBytes(it) }

            fun keystoreKey(): SecretKey {
                val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                (keyStore.getKey(ALIAS, null) as? SecretKey)?.let { return it }
                val generator = KeyGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore",
                )
                generator.init(
                    KeyGenParameterSpec.Builder(
                        ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                    )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build(),
                )
                return generator.generateKey()
            }

            fun load(filesDir: File): Keys {
                val file = File(filesDir, "control/audit-keys.json")
                if (file.isFile) {
                    runCatching {
                        val document = JSONObject(file.readText())
                        val epoch = document.getInt("epoch")
                        val storage = document.optString("storage", STORAGE_PRIVATE_FILE)
                        val epochs = document.getJSONObject("epochs")
                        val chainKeys = mutableMapOf<Int, ByteArray>()
                        var digestKey: ByteArray? = null
                        for (name in epochs.keys()) {
                            val entry = epochs.getJSONObject(name)
                            chainKeys[name.toInt()] = unwrap(entry.getJSONObject("chain"), storage)
                            if (name.toInt() == epoch && entry.has("digest")) {
                                digestKey = unwrap(entry.getJSONObject("digest"), storage)
                            }
                        }
                        return Keys(
                            epoch,
                            requireNotNull(digestKey) { "digest key missing" },
                            chainKeys,
                            storage,
                        )
                    }
                    // Corrupt key record: start a new epoch past the
                    // recorded one rather than failing every command
                    // or silently reusing epoch numbers. Old rows
                    // verify only if their chain keys survived, which
                    // they did not; verification reports that honestly.
                    val recordedEpoch = runCatching {
                        JSONObject(file.readText()).optInt("epoch", 0)
                    }.getOrDefault(0)
                    val storage = runCatching { keystoreKey(); STORAGE_KEYSTORE }
                        .getOrDefault(STORAGE_PRIVATE_FILE)
                    val epoch = recordedEpoch + 1
                    val fresh = Keys(epoch, randomKey(), mapOf(epoch to randomKey()), storage)
                    runCatching { fresh.persist(filesDir) }
                    return fresh
                }
                val storage = runCatching { keystoreKey(); STORAGE_KEYSTORE }
                    .getOrDefault(STORAGE_PRIVATE_FILE)
                val fresh = Keys(1, randomKey(), mapOf(1 to randomKey()), storage)
                runCatching { fresh.persist(filesDir) }
                return fresh
            }

            private fun unwrap(entry: JSONObject, storage: String): ByteArray {
                if (storage != STORAGE_KEYSTORE || entry.has("raw")) {
                    return Base64.decode(entry.getString("raw"), Base64.NO_WRAP)
                }
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(
                    Cipher.DECRYPT_MODE,
                    keystoreKey(),
                    GCMParameterSpec(
                        128,
                        Base64.decode(entry.getString("iv"), Base64.NO_WRAP),
                    ),
                )
                return cipher.doFinal(Base64.decode(entry.getString("data"), Base64.NO_WRAP))
            }
        }
    }
}
