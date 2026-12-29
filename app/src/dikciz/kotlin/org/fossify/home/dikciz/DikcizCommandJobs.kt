package org.fossify.home.dikciz

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.FutureTask
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

/**
 * Live stdout tail for one running job (T3-3, B14). Retains the
 * raw trailing [RAW_WINDOW_BYTES] (8 KiB tail plus 2 KiB
 * lookbehind) so redaction runs over the whole window before the
 * trailing 8 KiB is sliced out: a secret straddling the 8 KiB
 * boundary is redacted whole instead of leaking its remainder.
 * Appends arrive on shell reader threads; all state is guarded by
 * this buffer's monitor.
 */
internal class LiveTailBuffer {
    private var window = ByteArray(0)

    var totalBytes: Long = 0
        private set

    var lastOutputAtMs: Long = 0
        private set

    @Synchronized
    fun append(bytes: ByteArray, count: Int) {
        if (count <= 0) return
        totalBytes += count
        lastOutputAtMs = System.currentTimeMillis()
        val combined = ByteArray(window.size + count)
        System.arraycopy(window, 0, combined, 0, window.size)
        System.arraycopy(bytes, 0, combined, window.size, count)
        window = if (combined.size > RAW_WINDOW_BYTES) {
            combined.copyOfRange(
                combined.size - RAW_WINDOW_BYTES, combined.size,
            )
        } else {
            combined
        }
    }

    fun appendText(text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        append(bytes, bytes.size)
    }

    @Synchronized
    fun isEmpty(): Boolean = totalBytes == 0L

    /**
     * Redacted trailing tail: [DikcizRedaction] over the full raw
     * window first, then the trailing [TAIL_BYTES] UTF-8 bytes,
     * sliced on a rune boundary. Newlines survive redaction by
     * redacting per line and rejoining (the shared redactor maps
     * control characters to spaces within a line).
     */
    @Synchronized
    fun snapshotRedactedTail(): String {
        if (window.isEmpty()) return ""
        // Drop a partial leading UTF-8 sequence left by the raw
        // window slice so decoding never invents replacement
        // characters at the seam.
        var start = 0
        while (start < window.size &&
            window[start].toInt() and 0xC0 == 0x80
        ) {
            start += 1
        }
        val text = String(
            window, start, window.size - start, Charsets.UTF_8,
        )
        val redacted = text.split('\n').joinToString("\n") { line ->
            DikcizRedaction.redactText(line.removeSuffix("\r"))
        }
        val bytes = redacted.toByteArray(Charsets.UTF_8)
        if (bytes.size <= TAIL_BYTES) return redacted
        var sliceStart = bytes.size - TAIL_BYTES
        while (sliceStart < bytes.size &&
            bytes[sliceStart].toInt() and 0xC0 == 0x80
        ) {
            sliceStart += 1
        }
        return String(
            bytes, sliceStart, bytes.size - sliceStart,
            Charsets.UTF_8,
        )
    }

    @Synchronized
    fun truncated(): Boolean = totalBytes > TAIL_BYTES

    companion object {
        const val TAIL_BYTES = 8_192
        const val RAW_WINDOW_BYTES = TAIL_BYTES + 2_048
    }
}

/** Persisted results survive disconnects; interrupted operations are never replayed. */
internal object DikcizCommandJobs {
    const val TYPE_START = "jobStart"
    const val TYPE_STATUS = "jobStatus"
    const val TYPE_LIST = "jobsList"
    const val TYPE_CANCEL = "jobCancel"
    private const val KEY_JOB = "jobId"
    private const val KEY_COMMAND = "command"
    private const val KEY_RETENTION = "retentionHours"
    private const val KEY_STATE = "state"
    private const val KEY_CREATED = "createdAtMilliseconds"
    private const val KEY_EXPIRES = "expiresAtMilliseconds"
    private const val KEY_FINGERPRINT = "fingerprint"
    private const val KEY_CANCEL = "cancellationRequested"
    private const val KEY_REQUEST = "idempotencyKey"
    private const val STATE_QUEUED = "queued"
    private const val STATE_RUNNING = "running"
    private const val STATE_COMPLETED = "completed"
    private const val STATE_FAILED = "failed"
    private const val STATE_CANCELLED = "cancelled"
    private const val STATE_INTERRUPTED = "interrupted"
    private const val MAXIMUM_RECORDS = 256
    private const val HOUR_MILLISECONDS = 3_600_000L
    private const val MAXIMUM_RECORD_BYTES = 1_048_576
    private val keyPattern = Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,79}")
    private val jobPattern = Regex("[a-f0-9-]{36}")
    private val records = LinkedHashMap<String, JSONObject>()
    private val tasks = ConcurrentHashMap<String, FutureTask<Unit>>()

    // T3-3 (B14): live output tails and destroyable child
    // processes, keyed by job id. The shell runners resolve the
    // owning job from the propagated actor lineage and capture
    // the sink/destroy callbacks explicitly into their reader
    // threads; no ThreadLocal crosses into a collector thread.
    private val liveTails = ConcurrentHashMap<String, LiveTailBuffer>()
    private val activeProcesses =
        ConcurrentHashMap<String, () -> Unit>()
    private val tailUnsupportedJobs =
        ConcurrentHashMap.newKeySet<String>()

    const val KEY_STDOUT_TAIL = "stdoutTail"
    const val KEY_STDOUT_TAIL_TRUNCATED = "stdoutTailTruncated"
    const val KEY_STDOUT_TOTAL_BYTES = "stdoutTotalBytes"
    const val KEY_LAST_OUTPUT_AT = "lastOutputAtMs"
    const val KEY_TAIL_UNSUPPORTED_PLAY_TERMUX =
        "tailUnsupportedOnPlayTermux"
    const val KEY_SHELL_ROUTE = "shellRoute"
    const val KEY_STARTED_BY_SCOPED = "startedByScoped"
    const val KEY_OUTPUT_DROPPED = "outputDropped"
    const val KEY_OUTPUT_DROPPED_REASON = "outputDroppedReason"
    private val ROOT_GATE_REFUSAL_CODES = setOf(
        DikcizRootGate.ERROR_DISABLED,
        DikcizRootGate.ERROR_SUSPENDED,
        DikcizRootGate.ERROR_CORRUPT,
        DikcizRootGate.ERROR_APP_SHELL_REFUSED,
    )

    /**
     * Job id owning the current dispatch, from the actor lineage
     * (a batch or sequence inside a job keeps the job wrapper).
     */
    internal fun currentJobId(): String? =
        DikcizActorContext.current()?.lineage
            ?.firstOrNull { it.kind == DikcizActorKind.Job }?.id

    /**
     * Output sink for the current job, or null outside a job.
     * Callers capture the returned lambda explicitly into their
     * reader threads.
     */
    internal fun currentOutputSink(): ((ByteArray, Int) -> Unit)? {
        val jobId = currentJobId() ?: return null
        val buffer = liveTails[jobId] ?: return null
        return { bytes, count -> buffer.append(bytes, count) }
    }

    /** Forward completed text output (Termux result bundle). */
    internal fun forwardOutputText(text: String) {
        val jobId = currentJobId() ?: return
        liveTails[jobId]?.appendText(text)
    }

    internal fun registerActiveProcess(
        jobId: String,
        destroy: () -> Unit,
    ) {
        activeProcesses[jobId] = destroy
    }

    internal fun unregisterActiveProcess(jobId: String) {
        activeProcesses.remove(jobId)
    }

    /**
     * Register the current job's child-process destroyer, when
     * running inside a job. Returns the job id to unregister, or
     * null outside a job.
     */
    internal fun registerCurrentProcess(
        destroy: () -> Unit,
    ): String? {
        val jobId = currentJobId() ?: return null
        registerActiveProcess(jobId, destroy)
        return jobId
    }
    private val executor = ThreadPoolExecutor(2, 2, 0L, TimeUnit.MILLISECONDS, LinkedBlockingQueue(MAXIMUM_RECORDS)) { task ->
        Thread(task, "dikciz-command-job").apply { isDaemon = true }
    }
    private var directory: File? = null

    @Volatile
    internal var persistForTest: ((JSONObject, File) -> Unit)? = null

    val DEFINITIONS = listOf(
        DikcizNativeCommands.Definition(TYPE_START, "frecency_job_start",
            "Persist and run one ordinary Frecency command asynchronously. Required idempotencyKey prevents duplicate submissions. Results survive disconnect and process death; interrupted work is never replayed automatically. Poll jobStatus for the original complete response including permission recovery and, for shell/termuxRun, the live redacted stdoutTail. Jobs cannot start other jobs, change remote authentication, or run taskerPersist (interactive owner-visible UI).",
            mapOf(KEY_COMMAND to JSONObject().put("type", "object").put("description", "Full ordinary command with type and its fields, optionally autoRequestPermissions."),
                KEY_REQUEST to text("Unique caller key; changed content with the same key conflicts.", 80),
                KEY_RETENTION to integer(1, 720, 168)), setOf(KEY_COMMAND, KEY_REQUEST), readOnly = false),
        DikcizNativeCommands.Definition(TYPE_STATUS, "frecency_job_status", "Read persisted job state and its full original command response. interrupted means outcome unknown after process loss. No automatic retry. While running, shell/termuxRun jobs also return stdoutTail (live redacted trailing 8 KiB of combined output), stdoutTailTruncated, stdoutTotalBytes and lastOutputAtMs; the final redacted tail is retained on the terminal record. Termux output arrives at completion (no streaming); on the Google Play Termux build tailUnsupportedOnPlayTermux is true and no tail is produced.", mapOf(KEY_JOB to text("Job ID from jobStart.", 36)), setOf(KEY_JOB)),
        DikcizNativeCommands.Definition(TYPE_LIST, "frecency_jobs_list", "List retained job metadata newest first. Includes queued/running/completed/failed/cancelled/interrupted state and cancellation requests; results are read separately with jobStatus.", mapOf("offset" to integer(0, DikcizNativeCommands.MAXIMUM_OFFSET, 0), "limit" to integer(1, DikcizNativeCommands.MAXIMUM_LIMIT, DikcizNativeCommands.DEFAULT_LIMIT))),
        DikcizNativeCommands.Definition(TYPE_CANCEL, "frecency_job_cancel", "Cancel queued work or request interruption of running work. A running shell child process is destroyed (destroy, then destroyForcibly) before the worker is interrupted. Cancellation never rolls back side effects or guarantees that Android stopped an operation. Read jobStatus for the final outcome.", mapOf(KEY_JOB to text("Job ID from jobStart.", 36)), setOf(KEY_JOB), readOnly = false),
    )
    val TYPES = setOf(TYPE_START, TYPE_STATUS, TYPE_LIST, TYPE_CANCEL)

    @Synchronized
    fun execute(context: Context, logger: DikcizLogger, type: String, request: JSONObject, autoRequestPermissions: Boolean, access: DikcizRemoteAccess? = null, readOnly: Boolean = false, actor: DikcizActor? = null): JSONObject {
        initialize(context, logger)
        prune()
        return when (type) {
            TYPE_START -> start(context, request, logger, autoRequestPermissions, access, readOnly, actor)
            TYPE_LIST -> {
                val items = records.values.filter { visibleTo(it, access, actor) }.sortedByDescending { it.getLong(KEY_CREATED) }.map(::metadata)
                DikcizNativeCommands.page(items, request).put("total", items.size)
            }
            TYPE_STATUS -> status(record(request, access, actor))
            TYPE_CANCEL -> cancel(record(request, access, actor))
            else -> DikcizNativeCommands.invalid()
        }
    }

    // detekt: storage boundary - any retained-job load failure converts to job_storage_invalid (typed failures rethrown as-is)
    @Suppress("TooGenericExceptionCaught")
    private fun initialize(context: Context, logger: DikcizLogger) {
        if (directory != null) return
        DikcizRootGate.attach(context)
        val root = File(context.filesDir, "command-jobs")
        if (!root.isDirectory && !root.mkdirs()) DikcizNativeCommands.failure("job_storage_failed", "Cannot create command job storage")
        val loaded = LinkedHashMap<String, JSONObject>()
        val rootOff = DikcizRootGate.state().phase != DikcizRootGate.Phase.On
        try {
            val files = root.listFiles()
                ?: DikcizNativeCommands.failure("job_storage_failed", "Cannot read command job storage")
            val candidates = files.filter { it.extension == "json" && jobPattern.matches(it.nameWithoutExtension) }
            if (candidates.size > MAXIMUM_RECORDS) DikcizNativeCommands.failure("job_storage_invalid", "Stored job capacity exceeded")
            candidates.forEach { file ->
                if (file.length() > MAXIMUM_RECORD_BYTES) DikcizNativeCommands.failure("job_storage_invalid", "A stored job exceeds its size limit")
                val record = JSONObject(AtomicFile(file).readFully().toString(Charsets.UTF_8))
                val id = record.getString(KEY_JOB)
                if (id != file.nameWithoutExtension ||
                    record.getString(KEY_STATE) !in setOf(STATE_QUEUED, STATE_RUNNING, STATE_COMPLETED, STATE_FAILED, STATE_CANCELLED, STATE_INTERRUPTED) ||
                    !keyPattern.matches(record.getString(KEY_REQUEST)) ||
                    !Regex("[a-f0-9]{64}").matches(record.getString(KEY_FINGERPRINT)) ||
                    record.getLong(KEY_CREATED) < 0 || record.getLong(KEY_EXPIRES) < record.getLong(KEY_CREATED)) {
                    DikcizNativeCommands.failure("job_storage_invalid", "A stored job has invalid metadata")
                }
                record.getBoolean(KEY_CANCEL)
                var modified = false
                if (record.getString(KEY_STATE) in setOf(STATE_RUNNING, STATE_QUEUED)) {
                    record.put(KEY_STATE, STATE_INTERRUPTED).put("outcomeKnown", false).put("finishedAtMilliseconds", System.currentTimeMillis())
                    modified = true
                    logger.warn("command_job_interrupted", mapOf("job_id" to id))
                }
                // D29-9 (B3): if a previous process died or failed to persist
                // between saving Root-off and scrubbing jobs, scrub on load.
                if (rootOff && isRootRouteJob(record) && hasUnscrubbedRootOutput(record)) {
                    scrubRootOutputLocked(record)
                    persistScrubbedOrDelete(record, root)
                    modified = false
                }
                if (modified) {
                    persist(record, root)
                }
                loaded[id] = record
            }
        } catch (exception: DikcizAutomationRequestException) {
            throw exception
        } catch (exception: Exception) {
            throw DikcizAutomationRequestException("job_storage_invalid", "Cannot load retained command jobs").apply { initCause(exception) }
        }
        records.putAll(loaded)
        directory = root
    }

    // detekt: job boundary - any job execution failure must record STATE_FAILED/outcomeKnown=false instead of killing the worker
    @Suppress("TooGenericExceptionCaught")
    private fun start(context: Context, request: JSONObject, logger: DikcizLogger, autoRequestPermissions: Boolean, access: DikcizRemoteAccess? = null, readOnly: Boolean = false, actor: DikcizActor? = null): JSONObject {
        val key = request.getString(KEY_REQUEST)
        val origin = actor ?: access?.let(DikcizActor::token)
            ?: DikcizNativeCommands.failure(DikcizActorPipeline.ERROR_DENIED, "Job has no originating actor")
        val actorId = access?.id ?: origin.label
        val command = JSONObject(request.getJSONObject(KEY_COMMAND).toString()).apply { remove("requestId") }
        if (autoRequestPermissions && !command.has(DikcizPermissionRequests.KEY_AUTO_REQUEST)) command.put(DikcizPermissionRequests.KEY_AUTO_REQUEST, true)
        val commandType = command.getString("type")
        // N1: inner command checked under the originating actor at
        // submission and again at execution below. Submission
        // PRECHECKs (creating a pending confirmation when required,
        // claiming nothing); execution is the one committing check,
        // keyed to the origin effective actor, so rate limits and
        // confirmations are never consumed twice or reset per job.
        DikcizActorPipeline.requireCommand(
            origin, commandType, command,
            recordAudit = false, policyMode = DikcizPolicy.Mode.PRECHECK,
            // Submission is not the execution dispatch: its
            // pre-check identity is its own, and execution below
            // mints a fresh one in the control plane, so a job can
            // never ride a claim made at submission time.
            executionId = DikcizActorPipeline.newExecutionId(),
        )
        // D29-9 (4.7.4): gate shell and force-stop jobs at submission
        // time as well as when they execute, under the originating actor.
        val shellRoute = gateShellOrForceStopAtSubmission(context, commandType, command, origin)
        if (readOnly) DikcizMcpControlPlane.requireReadOnlyCommand(commandType, command)
        val digest = DikcizCanonicalJson.sha256Hex(canonical(command).toString().toByteArray(Charsets.UTF_8))
        records.values.firstOrNull { it.getString(KEY_REQUEST) == key && it.optString("actorId", "owner") == actorId }?.let { existing ->
            if (existing.getString(KEY_FINGERPRINT) != digest) DikcizNativeCommands.failure("job_idempotency_conflict", "This idempotency key was used for a different command")
            return metadata(existing).put("deduplicated", true)
        }
        if (records.size >= MAXIMUM_RECORDS) DikcizNativeCommands.failure("job_capacity", "Retained job capacity reached; wait for retention expiry")
        val now = System.currentTimeMillis()
        val record = JSONObject().put(KEY_JOB, UUID.randomUUID().toString()).put(KEY_REQUEST, key).put(KEY_FINGERPRINT, digest)
            .put(KEY_STATE, STATE_QUEUED).put(KEY_CREATED, now).put(KEY_EXPIRES, now + request.optLong(KEY_RETENTION, 168) * HOUR_MILLISECONDS)
            .put("actorId", actorId).put(KEY_CANCEL, false).put("commandType", commandType).put("outcomeKnown", false)
            .put(KEY_STARTED_BY_SCOPED, !origin.effective.isOwner)
            .apply {
                if (shellRoute != null) put(KEY_SHELL_ROUTE, shellRoute.persistedValue)
            }
        val id = record.getString(KEY_JOB)
        persist(record)
        records[id] = record
        liveTails[id] = LiveTailBuffer()
        if (command.getString("type") == DikcizBridges.TYPE_TERMUX_RUN &&
            DikcizBridgeCommands.termuxApiInfo(context).variant ==
            DikcizBridges.TERMUX_VARIANT_GOOGLE_PLAY
        ) {
            // Play Termux has no RUN_COMMAND API, so no output can
            // ever arrive; say so on jobStatus instead of showing
            // an eternally empty tail. The owner's run_command
            // variant forwards its result output at completion.
            tailUnsupportedJobs += id
        }
        val task = FutureTask<Unit> {
            try {
                synchronized(this) {
                    if (record.getString(KEY_STATE) == STATE_CANCELLED) return@FutureTask Unit
                    record.put(KEY_STATE, STATE_RUNNING).put("startedAtMilliseconds", System.currentTimeMillis())
                    persist(record)
                }
                logger.info("command_job_started", mapOf("job_id" to id, "command_type" to command.getString("type")))
                // Token currency is rechecked by the pipeline at
                // execution; there are no script origins to rebuild
                // (script runtime removed 0.97.0).
                val reply = DikcizLocalCommands.execute(
                    DikcizActor.job(id, origin), command, access, readOnly,
                )
                synchronized(this) {
                    val response = reply.response
                    val errorCode = if (response.optString("type") == "error") {
                        response.optString("code")
                    } else {
                        ""
                    }
                    record.put("response", response).put("outcomeKnown", true)
                        .put(KEY_STATE, if (response.optString("type") == "result") STATE_COMPLETED else STATE_FAILED)
                    if (record.optBoolean(KEY_OUTPUT_DROPPED) ||
                        errorCode in ROOT_GATE_REFUSAL_CODES ||
                        (isRootRouteJob(record) && DikcizRootGate.state().phase != DikcizRootGate.Phase.On)
                    ) {
                        liveTails.remove(id)
                        scrubRootOutputLocked(record)
                    }
                    finish(record)
                }
                reply.delivered()
                logger.info("command_job_finished", mapOf("job_id" to id, "state" to record.getString(KEY_STATE)))
            } catch (exception: Exception) {
                synchronized(this) {
                    record.remove("response")
                    record.put(KEY_STATE, STATE_FAILED).put("outcomeKnown", false).put("error", "job_execution_failed")
                    finish(record)
                }
                logger.error("command_job_failed", mapOf("job_id" to id, "error_class" to exception.javaClass.simpleName))
            } finally {
                tasks.remove(id)
                Thread.interrupted()
            }
        }
        tasks[id] = task
        executor.execute(task)
        return metadata(record).put("deduplicated", false)
    }


    /**
     * jobStatus document: persisted record plus, while queued or
     * running, the live redacted tail. Actor scoping already ran
     * in [record]; the tail inherits it (B14).
     */
    internal fun status(record: JSONObject): JSONObject {
        val id = record.getString(KEY_JOB)
        val document = JSONObject(record.toString()).apply {
            remove(KEY_FINGERPRINT); remove(KEY_REQUEST)
        }
        val rootOff = isRootRouteJob(record) &&
            DikcizRootGate.state().phase != DikcizRootGate.Phase.On
        val state = record.getString(KEY_STATE)
        if (!rootOff && (state == STATE_QUEUED || state == STATE_RUNNING)) {
            liveTails[id]?.let { buffer ->
                document.put(KEY_STDOUT_TAIL, buffer.snapshotRedactedTail())
                    .put(KEY_STDOUT_TAIL_TRUNCATED, buffer.truncated())
                    .put(KEY_STDOUT_TOTAL_BYTES, buffer.totalBytes)
                    .put(
                        KEY_LAST_OUTPUT_AT,
                        if (buffer.lastOutputAtMs > 0) {
                            buffer.lastOutputAtMs
                        } else {
                            JSONObject.NULL
                        },
                    )
            }
            if (id in tailUnsupportedJobs) {
                document.put(KEY_TAIL_UNSUPPORTED_PLAY_TERMUX, true)
            }
        }
        if (rootOff) {
            scrubRootOutputLocked(document)
        }
        return document
    }

    /** Power mode off: every queued or running job is cancelled; its record stays. */
    @Synchronized
    fun cancelAll() {
        records.values.filter { it.getString(KEY_STATE) == STATE_QUEUED || it.getString(KEY_STATE) == STATE_RUNNING }
            .forEach { cancel(it) }
    }

    /**
     * Turning Root off (4.7.3): stop every Root-route job and every
     * App-route job started by a scoped caller, drop live tails, and
     * drop the stored result text of finished jobs that ran on a Root
     * route (including records already persisted on disk).
     */
    @Synchronized
    fun purgeForRootOff(context: Context? = null) {
        if (directory == null && context != null) {
            runCatching {
                val root = File(context.filesDir, "command-jobs")
                if (root.isDirectory) {
                    val files = root.listFiles().orEmpty()
                        .filter { it.extension == "json" && jobPattern.matches(it.nameWithoutExtension) }
                    files.forEach { file ->
                        runCatching {
                            val loaded = JSONObject(AtomicFile(file).readFully().toString(Charsets.UTF_8))
                            if (isRootRouteJob(loaded)) {
                                scrubRootOutputLocked(loaded)
                                persistScrubbedOrDelete(loaded, root)
                            }
                        }
                    }
                }
            }
        }
        records.values.forEach { record ->
            val id = record.getString(KEY_JOB)
            val isRoot = isRootRouteJob(record)
            val isScopedApp = record.optString(KEY_SHELL_ROUTE) == DikcizShellRoute.App.persistedValue &&
                record.optBoolean(KEY_STARTED_BY_SCOPED, false)
            if (isRoot || isScopedApp) {
                val state = record.optString(KEY_STATE)
                if (state == STATE_QUEUED || state == STATE_RUNNING) {
                    cancel(record)
                }
                liveTails.remove(id)
            }
            if (isRoot) {
                scrubRootOutputLocked(record)
                persistScrubbedOrDelete(record, directory)
            }
        }
    }

    /** Turning Root on (B1): drop live tails for scoped App jobs whose one-shots were killed. */
    @Synchronized
    fun cancelScopedAppForRootOn() {
        records.values.forEach { record ->
            val isScopedApp = record.optString(KEY_SHELL_ROUTE) == DikcizShellRoute.App.persistedValue &&
                record.optBoolean(KEY_STARTED_BY_SCOPED, false)
            if (isScopedApp) {
                val state = record.optString(KEY_STATE)
                if (state == STATE_QUEUED) {
                    cancel(record)
                }
            }
        }
    }

    private fun hasUnscrubbedRootOutput(record: JSONObject): Boolean {
        if (!record.optBoolean(KEY_OUTPUT_DROPPED, false)) return true
        if (record.has(KEY_STDOUT_TAIL)) return true
        val result = record.optJSONObject("response")?.optJSONObject("result")
        return result != null && (result.has("output") || result.has("events"))
    }

    // detekt: fail-closed scrub persistence - if saving the scrubbed job fails, delete the file so unscrubbed root output cannot survive on disk
    @Suppress("TooGenericExceptionCaught")
    private fun persistScrubbedOrDelete(record: JSONObject, root: File?) {
        if (root == null) return
        try {
            persist(record, root)
            // detekt: fail-closed scrub persistence - delete unscrubbed file on any save failure
        } catch (_: Exception) {
            val file = File(root, record.getString(KEY_JOB) + ".json")
            runCatching { AtomicFile(file).delete() }
            runCatching { file.delete() }
        }
    }

    private fun gateShellOrForceStopAtSubmission(
        context: Context,
        commandType: String,
        command: JSONObject,
        origin: DikcizActor,
    ): DikcizShellRoute? {
        if (commandType in DikcizShellRoute.SHELL_TYPES) {
            val route = DikcizShellRoute.of(commandType, command)
            when (route) {
                DikcizShellRoute.Root -> {
                    DikcizRootGate.attach(context)
                    DikcizRootGate.requireRoot(origin)
                    DikcizRootGate.requireCommandAllowed(
                        command.optString(DikcizAutomationControlPlane.KEY_COMMAND),
                    )
                }
                DikcizShellRoute.App -> {
                    DikcizRootGate.attach(context)
                    DikcizRootGate.requireAppShell(
                        origin,
                        DikcizRootGate.holdsRootGrant(origin, commandType),
                    )
                }
                DikcizShellRoute.Shizuku -> {
                    DikcizPrivileged.attach(context)
                    DikcizPrivileged.requireShizuku(origin)
                }
            }
            return route
        }
        if (commandType == DikcizAutomationControlPlane.TYPE_APP_ACTION &&
            command.optString(DikcizAutomationControlPlane.KEY_ACTION) ==
            DikcizAppActionType.ForceStop.persistedValue
        ) {
            DikcizPrivileged.attach(context)
            return if (DikcizShizukuClient.status(context).ready) {
                DikcizPrivileged.requireShizuku(origin)
                DikcizShellRoute.Shizuku
            } else {
                DikcizRootGate.attach(context)
                DikcizRootGate.requireRoot(origin)
                DikcizShellRoute.Root
            }
        }
        return null
    }

    private fun isRootRouteJob(record: JSONObject): Boolean {
        if (record.optString(KEY_SHELL_ROUTE) == DikcizShellRoute.Root.persistedValue) {
            return true
        }
        val result = record.optJSONObject("response")?.optJSONObject("result") ?: return false
        if (result.optString("executionScope") == DikcizPrivilegedShell.VALUE_ROOT ||
            result.optString(DikcizAutomationControlPlane.KEY_BACKEND) == DikcizAutomationControlPlane.BACKEND_ROOT
        ) {
            return true
        }
        return record.optString("commandType") == DikcizShellSessions.TYPE_READ &&
            result.optBoolean(DikcizAutomationControlPlane.KEY_ROOT, false)
    }

    private fun scrubRootOutputLocked(record: JSONObject) {
        record.remove(KEY_STDOUT_TAIL)
        record.remove(KEY_STDOUT_TAIL_TRUNCATED)
        record.remove(KEY_STDOUT_TOTAL_BYTES)
        record.remove(KEY_LAST_OUTPUT_AT)
        record.put(KEY_OUTPUT_DROPPED, true)
        record.put(KEY_OUTPUT_DROPPED_REASON, DikcizRootGate.ERROR_DISABLED)
        val result = record.optJSONObject("response")?.optJSONObject("result")
        if (result != null) {
            result.remove("output")
            result.remove("events")
            result.put(KEY_OUTPUT_DROPPED, true)
            result.put(KEY_OUTPUT_DROPPED_REASON, DikcizRootGate.ERROR_DISABLED)
        }
    }

    internal fun cancel(record: JSONObject): JSONObject {
        val id = record.getString(KEY_JOB)
        if (record.getString(KEY_STATE) == STATE_QUEUED) {
            record.put(KEY_CANCEL, true).put(KEY_STATE, STATE_CANCELLED).put("outcomeKnown", true)
            finish(record)
            tasks.remove(id)?.cancel(false)
        } else if (record.getString(KEY_STATE) == STATE_RUNNING) {
            record.put(KEY_CANCEL, true)
            persist(record)
            // B14: destroy the child process first; interrupting
            // the worker alone cannot unblock a stream read.
            activeProcesses[id]?.let { destroy ->
                runCatching { destroy() }
            }
            tasks[id]?.cancel(true)
        }
        return metadata(record)
    }

    internal fun finish(record: JSONObject) {
        record.put("finishedAtMilliseconds", System.currentTimeMillis())
        // Terminal retention (B14): snapshot the final redacted
        // tail into the persisted record and free the live buffer.
        val id = record.getString(KEY_JOB)
        liveTails.remove(id)?.let { buffer ->
            if (!buffer.isEmpty()) {
                record.put(KEY_STDOUT_TAIL, buffer.snapshotRedactedTail())
                    .put(KEY_STDOUT_TAIL_TRUNCATED, buffer.truncated())
                    .put(KEY_STDOUT_TOTAL_BYTES, buffer.totalBytes)
                    .put(KEY_LAST_OUTPUT_AT, buffer.lastOutputAtMs)
            }
        }
        if (tailUnsupportedJobs.remove(id)) {
            record.put(KEY_TAIL_UNSUPPORTED_PLAY_TERMUX, true)
        }
        activeProcesses.remove(id)
        if (record.has(KEY_STDOUT_TAIL) &&
            record.toString().toByteArray(Charsets.UTF_8).size >
            MAXIMUM_RECORD_BYTES
        ) {
            // The 1 MiB record cap wins over tail retention; the
            // drop is explicit, never silent.
            record.remove(KEY_STDOUT_TAIL)
            record.put("stdoutTailDropped", "record_capacity")
        }
        persist(record)
    }

    // detekt: cleanup-rethrow - any atomic-write failure must failWrite before propagating
    @Suppress("TooGenericExceptionCaught")
    private fun persist(record: JSONObject, root: File? = directory) {
        // Production always initializes storage in execute()
        // before any record exists; a null directory is the
        // unit-test seeded state, where AtomicFile is an Android
        // stub and persistence is not under test.
        if (root == null) return
        persistForTest?.let { hook ->
            hook(record, root)
            return
        }
        val bytes = record.toString().toByteArray(Charsets.UTF_8)
        if (bytes.size > MAXIMUM_RECORD_BYTES) DikcizNativeCommands.failure("job_result_too_large", "Job result exceeds retained record capacity")
        val file = AtomicFile(File(root, record.getString(KEY_JOB) + ".json"))
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (exception: Exception) {
            file.failWrite(stream)
            throw exception
        }
    }

    private fun visibleTo(record: JSONObject, access: DikcizRemoteAccess?, actor: DikcizActor?): Boolean {
        val owner = record.optString("actorId", "owner")
        return when {
            access?.isOwner == true -> true
            access != null -> owner == access.id
            actor == null -> false
            actor.effective.kind == DikcizActorKind.OwnerUi -> true
            else -> owner == actor.effective.label
        }
    }

    internal fun record(request: JSONObject, access: DikcizRemoteAccess?, actor: DikcizActor?): JSONObject {
        val record = records[request.getString(KEY_JOB)]
            ?: DikcizNativeCommands.failure("job_not_found", "No retained command job with that ID")
        if (!visibleTo(record, access, actor)) {
            DikcizNativeCommands.failure(DikcizRemotePolicy.ERROR_DENIED, "This job belongs to another caller")
        }
        return record
    }

    private fun metadata(record: JSONObject) = JSONObject(record.toString()).apply {
        // The tail belongs to jobStatus, not list/start metadata.
        remove("response"); remove(KEY_FINGERPRINT); remove(KEY_REQUEST)
        remove(KEY_STDOUT_TAIL)
    }

    private fun prune() {
        val now = System.currentTimeMillis()
        val expired = records.filterValues { it.getLong(KEY_EXPIRES) <= now && it.getString(KEY_STATE) !in setOf(STATE_QUEUED, STATE_RUNNING) }.keys
        expired.forEach { id ->
            AtomicFile(File(directory, id + ".json")).delete()
            records.remove(id)
        }
    }

    private fun canonical(value: Any?): Any? = when (value) {
        is JSONObject -> JSONObject().apply { value.keys().asSequence().sorted().forEach { put(it, canonical(value.get(it))) } }
        is JSONArray -> JSONArray((0 until value.length()).map { canonical(value.get(it)) })
        else -> value
    }

    fun validate(type: String, request: JSONObject) {
        if (type == TYPE_START) {
            if (!keyPattern.matches(request.getString(KEY_REQUEST))) DikcizNativeCommands.invalid("Invalid job idempotency key")
            val command = request.getJSONObject(KEY_COMMAND)
            val commandType = command.opt("type")
            if (commandType !is String || commandType !in DikcizAutomationControlPlane.COMMAND_KEYS || commandType in TYPES || commandType == DikcizRemotePolicy.TYPE_TOKENS || commandType == DikcizTaskerPersist.TYPE || commandType.startsWith("remoteAuth")) {
                DikcizNativeCommands.invalid("Unsupported nested job command")
            }
        }
        if (type in setOf(TYPE_STATUS, TYPE_CANCEL) && !jobPattern.matches(request.getString(KEY_JOB))) DikcizNativeCommands.invalid("Invalid job ID")
    }

    // ---- test hooks ------------------------------------------------
    // JVM unit tests cannot construct an Android Context or use
    // AtomicFile, so they seed records and live buffers directly
    // and exercise status/cancel/finish against them.

    @Synchronized
    internal fun seedForTest(
        record: JSONObject,
        buffer: LiveTailBuffer? = null,
        tailUnsupported: Boolean = false,
    ) {
        val id = record.getString(KEY_JOB)
        records[id] = record
        if (buffer != null) liveTails[id] = buffer
        if (tailUnsupported) tailUnsupportedJobs += id
    }

    @Synchronized
    internal fun resetForTest() {
        records.clear()
        tasks.clear()
        liveTails.clear()
        activeProcesses.clear()
        tailUnsupportedJobs.clear()
        directory = null
        persistForTest = null
    }

    private fun text(description: String, maximum: Int) = JSONObject().put("type", "string").put("description", description).put("maxLength", maximum)
    private fun integer(minimum: Int, maximum: Int, default: Int) = JSONObject().put("type", "integer").put("minimum", minimum).put("maximum", maximum).put("default", default)
}
