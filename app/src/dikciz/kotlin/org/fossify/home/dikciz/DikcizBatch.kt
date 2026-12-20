package org.fossify.home.dikciz

import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Callable
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Future
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import org.json.JSONArray
import org.json.JSONObject

/**
 * Parallel read-only batch (T2-1, PLAN-REMAINDER.md v4 B1/B2/B3/N3/N10).
 *
 * One `frecency_batch` call carries 1..16 inner read-only calls.
 * Safety mirrors `sequence` exactly: every inner is canonicalised,
 * selector-cell checked read-only, denylist checked and PRECHECKed
 * (recordAudit=false, per-inner execution ID) before any executes;
 * dispatch then goes through the automation plane's
 * handleVerifiedCommand with the same execution ID, actor, access
 * and readOnly=true, so grant/policy claims are recognised (never
 * double-claimed), aggregate rate accounting is 1 outer + each
 * executed inner, and DikcizRemotePolicy.filterResult runs on
 * every inner result. This object owns parsing/validation and the
 * bounded-pool execution; the automation plane injects the real
 * precheck/dispatch so the pipeline stays the one authority.
 */
internal object DikcizBatch {
    const val TYPE = "batch"
    const val TOOL = "frecency_batch"
    const val KEY_CALLS = "calls"
    const val KEY_TIMEOUT_MILLISECONDS = "timeoutMs"
    const val MAXIMUM_CALLS = 16
    const val DEFAULT_TIMEOUT_MILLISECONDS = 15_000
    const val MINIMUM_TIMEOUT_MILLISECONDS = 1_000
    const val MAXIMUM_TIMEOUT_MILLISECONDS = 30_000
    const val MAXIMUM_INNER_REQUEST_BYTES = 64 * 1024
    const val MAXIMUM_TOTAL_REQUEST_BYTES = 256 * 1024
    const val MAXIMUM_BATCH_RESPONSE_BYTES = 2 * 1024 * 1024
    const val ERROR_BUSY = "batch_busy"
    const val ERROR_TIMEOUT = "batch_timeout"
    private const val MAXIMUM_ERROR_MESSAGE_CHARACTERS = 256

    /**
     * Inner types that are read-only cells but still forbidden in a
     * batch (v4 Global Rule 4 / N10): wrappers, jobs, shell and
     * remote-auth administration, and expensive/long-poll reads
     * whose cost or side channels do not belong in a parallel
     * read batch. Prefix rules cover the shell and remoteAuth families.
     */
    private val DENIED_TYPES = setOf(
        TYPE, "sequence", "verifiedAction",
        "jobStart", "jobStatus", "jobsList", "jobCancel",
        "taskerPersist",
        "remoteTokens", "policySimulate", "diagnosticsBundle",
        "screenshot", "displayScreenshot",
    )
    private val DENIED_PREFIXES = listOf("shell", "remoteAuth")

    data class Call(
        val index: Int,
        val id: String?,
        /** Canonical ordinary command type. */
        val type: String,
        /** Inner request with _ack/_fields stripped. */
        val request: JSONObject,
        val slimAck: Boolean,
        val projectionFields: List<String>?,
    )

    private fun invalid(message: String): Nothing =
        throw DikcizAutomationRequestException(
            DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED, message,
        )

    /** Canonicalise frecency_/dikciz_ tool names and ordinary types. */
    fun canonicalType(raw: String): String? {
        val normalized = DikcizMcpControlPlane.normalizeToolName(raw)
        DikcizMcpControlPlane.TOOL_COMMANDS[normalized]?.let { return it }
        return raw.takeIf {
            it in DikcizAutomationControlPlane.COMMAND_KEYS
        }
    }

    fun timeoutMilliseconds(request: JSONObject): Int {
        if (!request.has(KEY_TIMEOUT_MILLISECONDS)) {
            return DEFAULT_TIMEOUT_MILLISECONDS
        }
        val value = request.opt(KEY_TIMEOUT_MILLISECONDS)
        if (value !is Int && value !is Long) {
            invalid("timeoutMs must be an integer")
        }
        val timeout = (value as Number).toLong()
        if (timeout !in MINIMUM_TIMEOUT_MILLISECONDS.toLong()..
            MAXIMUM_TIMEOUT_MILLISECONDS.toLong()
        ) {
            invalid(
                "timeoutMs must be $MINIMUM_TIMEOUT_MILLISECONDS.." +
                    MAXIMUM_TIMEOUT_MILLISECONDS,
            )
        }
        return timeout.toInt()
    }

    /**
     * Parse and fully validate the batch envelope. Any failure
     * denies the whole batch before execution: unknown type,
     * write/unknown selector cell, denylisted type, inner
     * type/requestId keys, autoRequestPermissions=true, duplicate
     * or oversized ids, request byte caps, and inner field shape
     * (exact/allowed keys against COMMAND_KEYS /
     * COMMAND_REQUIRED_KEYS, mirroring handleVerifiedCommand).
     * [validateInner], when supplied by the automation plane,
     * additionally runs validateCommand on each inner envelope
     * here, so an invalid inner denies the whole batch before
     * anything executes instead of failing as a per-call entry
     * while siblings run (review N-1). The outer-envelope
     * validate() path passes no validator; batch() re-parses
     * with one before precheck/dispatch.
     */
    fun parse(
        request: JSONObject,
        validateInner: ((String, JSONObject) -> Unit)? = null,
    ): List<Call> {
        timeoutMilliseconds(request)
        val calls = request.optJSONArray(KEY_CALLS)
            ?: invalid("calls array is required")
        if (calls.length() !in 1..MAXIMUM_CALLS) {
            invalid("calls must contain 1..$MAXIMUM_CALLS entries")
        }
        if (calls.toString().toByteArray(StandardCharsets.UTF_8).size >
            MAXIMUM_TOTAL_REQUEST_BYTES
        ) {
            invalid("calls exceed $MAXIMUM_TOTAL_REQUEST_BYTES bytes")
        }
        val seenIds = mutableSetOf<String>()
        return (0 until calls.length()).map { index ->
            val entry = calls.optJSONObject(index)
                ?: invalid("call $index must be an object")
            val unknown = entry.keys().asSequence()
                .filter { it !in setOf("type", "request", "id") }.toList()
            if (unknown.isNotEmpty()) {
                invalid("call $index has unknown fields: $unknown")
            }
            val rawType = entry.opt("type") as? String
                ?: invalid("call $index type must be a string")
            val type = canonicalType(rawType)
                ?: invalid("call $index type is not a known command: $rawType")
            val id = if (entry.has("id")) {
                val value = entry.opt("id") as? String
                    ?: invalid("call $index id must be a string")
                if (value.isEmpty() || value.length > 64) {
                    invalid("call $index id must be 1..64 characters")
                }
                if (!seenIds.add(value)) {
                    invalid("duplicate call id: $value")
                }
                value
            } else {
                null
            }
            val inner = entry.optJSONObject("request")?.let {
                JSONObject(it.toString())
            } ?: if (entry.has("request")) {
                invalid("call $index request must be an object")
            } else {
                JSONObject()
            }
            if (inner.toString().toByteArray(StandardCharsets.UTF_8).size >
                MAXIMUM_INNER_REQUEST_BYTES
            ) {
                invalid(
                    "call $index request exceeds " +
                        "$MAXIMUM_INNER_REQUEST_BYTES bytes",
                )
            }
            if (inner.has(DikcizAutomationControlPlane.KEY_TYPE) ||
                inner.has(DikcizAutomationControlPlane.KEY_REQUEST_ID)
            ) {
                invalid("call $index request must not contain type/requestId")
            }
            if (inner.opt(
                    DikcizPermissionRequests.KEY_AUTO_REQUEST,
                ) == true
            ) {
                invalid(
                    "call $index autoRequestPermissions is not " +
                        "allowed in batch",
                )
            }
            // autoRequestPermissions=false is the default; strip it
            // like DikcizPermissionRequests.operation does at
            // dispatch so exact-key validation never sees it.
            inner.remove(DikcizPermissionRequests.KEY_AUTO_REQUEST)
            // Strip/project _ack/_fields here, before dispatch, so
            // exact-key validation never sees them; projection runs
            // after filterResult in the automation plane result.
            val slimAck = inner.optBoolean(DikcizSlimAck.KEY_ACK)
            inner.remove(DikcizSlimAck.KEY_ACK)
            val projectionFields = try {
                DikcizFieldProjection.parse(
                    inner.opt(DikcizFieldProjection.KEY_FIELDS),
                )
            } catch (exception: IllegalArgumentException) {
                invalid("call $index ${exception.message}")
            }
            inner.remove(DikcizFieldProjection.KEY_FIELDS)
            requireBatchable(index, type, inner)
            requireInnerFields(index, type, inner)
            validateInner?.invoke(
                type,
                JSONObject(inner.toString())
                    .put(
                        DikcizAutomationControlPlane.KEY_REQUEST_ID,
                        UUID.randomUUID().toString(),
                    )
                    .put(DikcizAutomationControlPlane.KEY_TYPE, type),
            )
            Call(index, id, type, inner, slimAck, projectionFields)
        }
    }

    /**
     * Inner field shape, mirroring handleVerifiedCommand: keys
     * must be within COMMAND_KEYS[type] (minus the envelope keys
     * the batch layer owns) and every required key present --
     * COMMAND_REQUIRED_KEYS[type] when defined, otherwise every
     * allowed key (the plane's requireExactKeys fallback).
     */
    private fun requireInnerFields(
        index: Int,
        type: String,
        inner: JSONObject,
    ) {
        val envelope = setOf(
            DikcizAutomationControlPlane.KEY_REQUEST_ID,
            DikcizAutomationControlPlane.KEY_TYPE,
        )
        val allowed = DikcizAutomationControlPlane.COMMAND_KEYS[type]
            ?.minus(envelope)
            ?: invalid("call $index type is not a known command: $type")
        val unknown = inner.keys().asSequence()
            .filter { it !in allowed }.toList()
        if (unknown.isNotEmpty()) {
            invalid("call $index has unknown fields: $unknown")
        }
        val required = DikcizAutomationControlPlane
            .COMMAND_REQUIRED_KEYS[type]?.minus(envelope) ?: allowed
        val missing = required.filter { !inner.has(it) }
        if (missing.isNotEmpty()) {
            invalid("call $index is missing fields: $missing")
        }
    }

    private fun requireBatchable(index: Int, type: String, inner: JSONObject) {
        if (type in DENIED_TYPES ||
            DENIED_PREFIXES.any { type.startsWith(it) }
        ) {
            invalid("call $index type $type is not allowed in batch")
        }
        if (type == "eventJournalRead" &&
            (inner.opt("waitMilliseconds") as? Number)?.toLong()
                ?.let { it > 0 } == true
        ) {
            invalid(
                "call $index eventJournalRead with " +
                    "waitMilliseconds > 0 is not allowed in batch",
            )
        }
        if (type in setOf(
                DikcizFileCommands.TYPE_FILE_LIST,
                DikcizFileCommands.TYPE_FILE_READ,
            ) && inner.opt(DikcizFileCommands.KEY_HASH) == true
        ) {
            invalid("call $index $type with hash=true is not allowed in batch")
        }
        // Exact selector cell: a mixed type's write variant (e.g.
        // fileManage action=delete, profileSwitch dryRun=false)
        // must not ride a read-only batch; unknown selector denies.
        val cell = DikcizCommandRegistry.cellFor(
            type, DikcizCommandRegistry.selectors(type, inner),
        )
        if (cell?.readOnly != true) {
            invalid("call $index type $type is not a read-only operation")
        }
    }

    fun validate(request: JSONObject) {
        parse(request)
    }

    // Shared bounded pool (N3): overload rejects with batch_busy
    // instead of spawning unbounded per-batch pools. Fixed size 4
    // (core == max): with core 2 and a 32-deep queue the executor
    // would never grow past 2 until the queue filled, so the
    // advertised parallelism was really 2 (review B-1/N-2).
    // allowCoreThreadTimeOut lets idle workers die after 30 s.
    // Main-thread reads still serialise safely through the
    // plane's mainHandler.
    private val pool = ThreadPoolExecutor(
        4, 4, 30, TimeUnit.SECONDS,
        ArrayBlockingQueue(32),
        ThreadPoolExecutor.AbortPolicy(),
    ).apply { allowCoreThreadTimeOut(true) }

    /**
     * Execute parsed calls. [precheck] runs for every call (in
     * order, on the calling thread) before any dispatch; a
     * precheck failure denies the whole batch with nothing
     * executed. [dispatch] returns the inner result JSONObject
     * (already grant/policy checked and result-filtered by the
     * automation plane) or throws DikcizAutomationRequestException
     * for a per-call failure entry. [beforeEach] runs inside the
     * worker immediately before dispatch (revocation re-check).
     */
    fun execute(
        calls: List<Call>,
        timeoutMilliseconds: Int,
        outerExecutionId: String,
        precheck: (Call, String) -> Unit,
        beforeEach: () -> Unit,
        dispatch: (Call, String) -> JSONObject,
    ): JSONObject {
        val executionIds = calls.map { call ->
            "batch:$outerExecutionId:${call.index}"
        }
        calls.forEachIndexed { position, call ->
            precheck(call, executionIds[position])
        }
        val startedAt = System.nanoTime()
        val submitted = mutableListOf<Future<JSONObject>>()
        val futures: List<Future<JSONObject>> = try {
            calls.mapIndexed { position, call ->
                pool.submit(Callable {
                    val callStarted = System.nanoTime()
                    val entry = JSONObject()
                        .put("index", call.index)
                        .put("type", call.type)
                    call.id?.let { entry.put("id", it) }
                    try {
                        beforeEach()
                        val result = dispatch(call, executionIds[position])
                        entry.put("ok", true).put(
                            "result",
                            when {
                                call.projectionFields != null ->
                                    DikcizFieldProjection.project(
                                        result, call.projectionFields,
                                    )
                                call.slimAck -> DikcizSlimAck.slim(result)
                                else -> result
                            },
                        )
                    } catch (exception: DikcizAutomationRequestException) {
                        entry.put("ok", false)
                            .put("error", exception.code)
                            .put("message", exception.message.orEmpty())
                        exception.permissionRequest?.let {
                            entry.put(
                                DikcizPermissionRequests.KEY_RECOVERY, it,
                            )
                        }
                    }
                    entry.put(
                        "elapsedMilliseconds",
                        (System.nanoTime() - callStarted) / 1_000_000,
                    )
                }).also { submitted += it }
            }
        } catch (exception: RejectedExecutionException) {
            // Whole-batch overload: cancel queued inners. Inners
            // already running cannot be un-started; cancel(true)
            // interrupts them, but a read that ignores interrupts
            // may still finish behind the batch_busy error. They
            // are read-only and their claims were already spent at
            // precheck, so this is wasted work, not a grant leak.
            submitted.forEach { it.cancel(true) }
            throw DikcizAutomationRequestException(
                ERROR_BUSY, "batch worker pool is saturated; retry shortly",
            )
        }
        val deadline = startedAt +
            TimeUnit.MILLISECONDS.toNanos(timeoutMilliseconds.toLong())
        var completed = 0
        var failed = 0
        var timedOut = false
        val results = JSONArray()
        var responseBytes = 0
        for ((position, call) in calls.withIndex()) {
            val remaining = deadline - System.nanoTime()
            val entry: JSONObject = try {
                val future = futures[position]
                when {
                    // A sibling timed out and cancelled the rest,
                    // but this inner had already completed: report
                    // its real entry, not batch_timeout (N-2).
                    future.isDone && !future.isCancelled ->
                        future.get()
                    remaining <= 0 -> throw TimeoutException()
                    else -> future.get(remaining, TimeUnit.NANOSECONDS)
                }
            } catch (exception: CancellationException) {
                // Cancelled while queued behind a timed-out sibling.
                timedOut = true
                timeoutEntry(call, timeoutMilliseconds)
            } catch (exception: TimeoutException) {
                timedOut = true
                futures.forEach { it.cancel(true) }
                timeoutEntry(call, timeoutMilliseconds)
            } catch (exception: ExecutionException) {
                JSONObject()
                    .put("index", call.index)
                    .put("type", call.type)
                    .apply { call.id?.let { put("id", it) } }
                    .put("ok", false)
                    .put(
                        "error",
                        DikcizAutomationControlPlane.ERROR_INTERNAL,
                    )
                    .put(
                        "message",
                        DikcizAutomationControlPlane.MESSAGE_INTERNAL_ERROR,
                    )
            } catch (exception: InterruptedException) {
                Thread.currentThread().interrupt()
                futures.forEach { it.cancel(true) }
                throw DikcizAutomationRequestException(
                    ERROR_TIMEOUT, "batch was interrupted",
                )
            }
            if (entry.optBoolean("ok")) completed++ else failed++
            // Response cap: replace an oversized inner result with
            // an explicit truncation marker; never emit invalid
            // JSON or drop the call entry.
            val entryBytes = entry.toString()
                .toByteArray(StandardCharsets.UTF_8).size
            if (responseBytes + entryBytes >
                MAXIMUM_BATCH_RESPONSE_BYTES
            ) {
                var truncated = false
                if (entry.has("result")) {
                    entry.put(
                        "result",
                        JSONObject()
                            .put("truncated", true)
                            .put("error", "batch_response_limit"),
                    )
                    truncated = true
                }
                // Error entries carry no result but can carry a
                // large message; cap that too so the envelope
                // stays within ~one small entry of the limit
                // instead of 16 unbounded messages (N-2).
                val message = entry.optString("message")
                if (message.length > MAXIMUM_ERROR_MESSAGE_CHARACTERS) {
                    entry.put(
                        "message",
                        message.take(MAXIMUM_ERROR_MESSAGE_CHARACTERS) +
                            "...[batch_response_limit]",
                    )
                    truncated = true
                }
                if (truncated) entry.put("truncated", true)
            }
            responseBytes += entry.toString()
                .toByteArray(StandardCharsets.UTF_8).size
            results.put(entry)
        }
        return JSONObject()
            .put("ok", failed == 0)
            .put("calls", calls.size)
            .put("completed", completed)
            .put("failed", failed)
            .put("timedOut", timedOut)
            .put(
                "elapsedMilliseconds",
                (System.nanoTime() - startedAt) / 1_000_000,
            )
            .put("results", results)
    }

    private fun timeoutEntry(
        call: Call,
        timeoutMilliseconds: Int,
    ): JSONObject = JSONObject()
        .put("index", call.index)
        .put("type", call.type)
        .apply { call.id?.let { put("id", it) } }
        .put("ok", false)
        .put("error", ERROR_TIMEOUT)
        .put(
            "message",
            "batch deadline of $timeoutMilliseconds ms exceeded",
        )
}
