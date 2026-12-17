package org.fossify.home.dikciz

import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.AtomicFile
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.locks.ReentrantLock
import org.json.JSONArray
import org.json.JSONObject

/**
 * T9 playbook / app-state-machine commands and executor.
 *
 * Storage: definitions are executable configuration on shared storage
 * (`playbooks/<id>.json`, `app-state-machines/<id>.json` under the
 * Frecency config root, symlink-refusing, bounded, strict-parsed on
 * every read). Activation pins, run records, idempotency records and
 * machine cursors are private (`filesDir/control/activation-pins.json`
 * via DikcizActivationPins, `filesDir/control/playbooks.json` here);
 * corrupt private state fails closed for execution.
 *
 * Execution (playbookRun / playbookRollback / appStateMachineAdvance)
 * is intercepted by the control plane so every inner action dispatch
 * re-runs the full actor pipeline under a playbook actor delegating
 * to the originating actor (N1): classification, grant, token rules,
 * read-only, safe mode, policy and presence gates all apply per
 * transition at execution time, exactly as if the caller had issued
 * the inner command directly. The wrapper can only narrow: the
 * closed action allowlist in DikcizPlaybooks is checked again on the
 * substituted request before dispatch.
 */
/** Inner dispatch supplied by the control plane (N1 pipeline). */
internal typealias DikcizPlaybookInnerDispatch =
    (DikcizActor, String, JSONObject) -> JSONObject

internal object DikcizPlaybookCommands {
    private const val PRIVATE_FILE = "playbooks.json"
    private const val MAXIMUM_RUNS = 100
    private val stateLock = Object()
    private val executionLock = ReentrantLock()
    @Volatile private var recoveredInterrupted = false

    private fun text(maximum: Int, description: String? = null): JSONObject =
        JSONObject().put("type", "string").put("maxLength", maximum)
            .apply { description?.let { put("description", it) } }

    private fun enumeration(vararg values: String): JSONObject =
        text(64).put("enum", JSONArray(values.toList()))

    private fun bool(description: String): JSONObject =
        JSONObject().put("type", "boolean").put("default", false)
            .put("description", description)

    private fun obj(description: String): JSONObject =
        JSONObject().put("type", "object").put("description", description)

    private val idField = text(
        64, "Definition id: lowercase kebab-case, matches the document id.",
    )
    private val revisionField = text(
        64, "SHA-256 revision from list/read; empty string means create only.",
    )
    private val documentField = obj(
        "Complete definition document (version 1). See " +
            "docs/playbooks.md for the schema: states with detect " +
            "predicates, transitions with one allowlisted action " +
            "(accessibilityAction, appAction launch/appInfo, " +
            "selectPage, notificationManage dismiss/snooze, wait), " +
            "postcondition, timeout, onFailure, optional " +
            "rollbackAction and typed inputs.",
    )
    private val inputsField = obj(
        "Typed input values by declared name; substituted into " +
            "action request text fields only.",
    )
    private val idempotencyField = text(
        80,
        "Caller idempotency key: replaying the same key with the " +
            "same arguments returns the recorded run instead of " +
            "re-executing; the same key with different arguments " +
            "conflicts.",
    )

    val DEFINITIONS = listOf(
        DikcizNativeCommands.Definition(
            DikcizPlaybooks.TYPE_LIST, "dikciz_playbooks_list",
            "List playbook definitions on shared storage with title, " +
                "package, states, action types, revision and whether " +
                "the exact revision is owner-activated. Invalid files " +
                "are reported as invalid rows, never executed. Needs " +
                "playbooks.read or the explicit command.playbooksList " +
                "grant. Works in safe mode.",
            emptyMap(), readOnly = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizPlaybooks.TYPE_READ, "dikciz_playbook_read",
            "Read one playbook definition document with its revision " +
                "and activation state. Needs playbooks.read or the " +
                "explicit command.playbookRead grant.",
            mapOf("id" to idField), setOf("id"), readOnly = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizPlaybooks.TYPE_VALIDATE, "dikciz_playbook_validate",
            "Dry-run validate a playbook document (or a stored id): " +
                "strict schema, closed action allowlist, state " +
                "reachability, input placeholders. Writes nothing, " +
                "activates nothing. Needs playbooks.read or the " +
                "explicit command.playbookValidate grant. Works in " +
                "safe mode.",
            mapOf("id" to idField, "document" to documentField),
            readOnly = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizPlaybooks.TYPE_SAVE, "dikciz_playbook_save",
            "Save (create or replace) one playbook definition with " +
                "expectedRevision CAS (empty string creates only). " +
                "Saving never activates: a changed revision is " +
                "inactive until the owner activates it on the phone " +
                "or with an owner playbookActivate. Explicit " +
                "command.playbookSave grant only; no bundle includes " +
                "authoring.",
            mapOf(
                "id" to idField, "document" to documentField,
                "expectedRevision" to revisionField,
            ),
            setOf("id", "document", "expectedRevision"),
            readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizPlaybooks.TYPE_DELETE, "dikciz_playbook_delete",
            "Delete one playbook definition with expectedRevision " +
                "CAS. Run records are retained. Explicit " +
                "command.playbookDelete grant only.",
            mapOf(
                "id" to idField, "expectedRevision" to revisionField,
            ),
            setOf("id", "expectedRevision"), readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizPlaybooks.TYPE_ACTIVATE, "dikciz_playbook_activate",
            "Owner-only activation administration: activate pins the " +
                "exact current revision in private storage so it may " +
                "run, deactivate removes the pin, resetRunState " +
                "clears this playbook's run/idempotency records. " +
                "Explicit command.playbookActivate grants are inert " +
                "for scoped tokens and scripts; activation is an " +
                "owner act (phone UI or owner token).",
            mapOf(
                "id" to idField,
                "action" to enumeration(
                    "activate", "deactivate", "resetRunState",
                ),
                "expectedRevision" to revisionField,
            ),
            setOf("id", "action"), readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizPlaybooks.TYPE_RUN, "dikciz_playbook_run",
            "Run one owner-activated playbook as a verified " +
                "multi-step workflow: detect state before each step " +
                "(unknown state aborts, never guesses), dispatch " +
                "each allowlisted inner action through the full " +
                "grant/policy/presence pipeline under your actor, " +
                "poll its postcondition, honour retryOnce/goto " +
                "failure policies, bounded steps and time. dryRun " +
                "validates, detects the current state and reports " +
                "planned transitions plus per-action grant checks " +
                "without acting (works inactive and in safe mode). " +
                "idempotencyKey makes retries safe. " +
                "rollbackOnFailure runs recorded rollback actions in " +
                "reverse after a failure. Needs explicit " +
                "command.playbookRun plus every inner action and " +
                "detection read grant; no bundle includes running.",
            mapOf(
                "id" to idField,
                "dryRun" to bool("Plan only; execute nothing."),
                "inputs" to inputsField,
                "idempotencyKey" to idempotencyField,
                "expectedRevision" to revisionField,
                "rollbackOnFailure" to bool(
                    "On failure, run completed steps' rollback " +
                        "actions in reverse.",
                ),
            ),
            setOf("id"), readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizPlaybooks.TYPE_RUNS, "dikciz_playbook_runs",
            "List recorded playbook/machine runs (newest first) or " +
                "read one by runId: state, revision, per-step " +
                "outcomes and rollback availability. Scoped actors " +
                "see only their own runs. Explicit " +
                "command.playbookRuns grant only. Works in safe mode.",
            mapOf(
                "id" to idField,
                "runId" to text(64, "One run id to read in full."),
                "limit" to JSONObject().put("type", "integer")
                    .put("minimum", 1).put("maximum", 100),
            ),
            readOnly = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizPlaybooks.TYPE_ROLLBACK, "dikciz_playbook_rollback",
            "Roll back one recorded run: execute its completed " +
                "steps' rollback actions in reverse through the " +
                "full pipeline, verified against each step's " +
                "from-state where detectable. Resumable and " +
                "idempotent: already-rolled-back steps are skipped. " +
                "dryRun reports the plan only. Needs explicit " +
                "command.playbookRollback plus the rollback inner " +
                "grants.",
            mapOf(
                "runId" to text(64, "Run id from playbookRuns."),
                "dryRun" to bool("Plan only; execute nothing."),
            ),
            setOf("runId"), readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizPlaybooks.TYPE_MACHINE_LIST,
            "dikciz_app_state_machines_list",
            "List per-app state machine definitions with package, " +
                "states, revision and activation state. Needs " +
                "playbooks.read or the explicit " +
                "command.appStateMachinesList grant. Works in safe mode.",
            emptyMap(), readOnly = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizPlaybooks.TYPE_MACHINE_READ,
            "dikciz_app_state_machine_read",
            "Read one app state machine definition with revision " +
                "and activation state. Needs playbooks.read or the " +
                "explicit command.appStateMachineRead grant.",
            mapOf("id" to idField), setOf("id"), readOnly = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizPlaybooks.TYPE_MACHINE_VALIDATE,
            "dikciz_app_state_machine_validate",
            "Dry-run validate an app state machine document (or a " +
                "stored id): per-app package, event transitions, " +
                "closed action allowlist, reachability. Writes " +
                "nothing. Needs playbooks.read or the explicit " +
                "command.appStateMachineValidate grant. Works in " +
                "safe mode.",
            mapOf("id" to idField, "document" to documentField),
            readOnly = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizPlaybooks.TYPE_MACHINE_SAVE,
            "dikciz_app_state_machine_save",
            "Save one app state machine definition with " +
                "expectedRevision CAS. Saving never activates. " +
                "Explicit command.appStateMachineSave grant only.",
            mapOf(
                "id" to idField, "document" to documentField,
                "expectedRevision" to revisionField,
            ),
            setOf("id", "document", "expectedRevision"),
            readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizPlaybooks.TYPE_MACHINE_DELETE,
            "dikciz_app_state_machine_delete",
            "Delete one app state machine definition with " +
                "expectedRevision CAS. Explicit " +
                "command.appStateMachineDelete grant only.",
            mapOf(
                "id" to idField, "expectedRevision" to revisionField,
            ),
            setOf("id", "expectedRevision"), readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizPlaybooks.TYPE_MACHINE_ACTIVATE,
            "dikciz_app_state_machine_activate",
            "Owner-only activation administration for one app state " +
                "machine: activate pins the exact revision, " +
                "deactivate removes the pin, resetRunState clears " +
                "its cursor and run records. Explicit grants are " +
                "inert for scoped tokens and scripts.",
            mapOf(
                "id" to idField,
                "action" to enumeration(
                    "activate", "deactivate", "resetRunState",
                ),
                "expectedRevision" to revisionField,
            ),
            setOf("id", "action"), readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizPlaybooks.TYPE_MACHINE_STATUS,
            "dikciz_app_state_machine_status",
            "Derive one app state machine's current state by " +
                "replaying durable journal events from its cursor: " +
                "passive transitions apply, the first action-bearing " +
                "transition is reported pending (never executed " +
                "unattended), and live state detection is reported " +
                "alongside. Pure read; idempotent. Needs " +
                "playbooks.read or the explicit " +
                "command.appStateMachineStatus grant. Works in safe " +
                "mode.",
            mapOf("id" to idField), setOf("id"), readOnly = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizPlaybooks.TYPE_MACHINE_ADVANCE,
            "dikciz_app_state_machine_advance",
            "Advance one owner-activated app state machine: derive " +
                "from the journal, and if an action-bearing " +
                "transition is pending, execute its allowlisted " +
                "action verified through the full pipeline under " +
                "your actor, then move the cursor past its event. " +
                "No pending transition is an idempotent no-op. " +
                "dryRun reports the pending plan without acting. " +
                "Needs explicit command.appStateMachineAdvance plus " +
                "the inner action and detection grants.",
            mapOf(
                "id" to idField,
                "dryRun" to bool("Plan only; execute nothing."),
                "inputs" to inputsField,
                "idempotencyKey" to idempotencyField,
                "expectedRevision" to revisionField,
            ),
            setOf("id"), readOnly = false,
        ),
    )

    private fun invalid(message: String): Nothing =
        throw DikcizAutomationRequestException("validation_failed", message)

    private fun failure(code: String, message: String): Nothing =
        throw DikcizAutomationRequestException(code, message)

    fun validate(type: String, request: JSONObject) {
        fun id() {
            val value = request.optString("id")
            if (!DikcizPlaybooks.ID_PATTERN.matches(value)) {
                invalid("id must be lowercase kebab-case")
            }
        }
        fun revision(key: String = "expectedRevision", required: Boolean) {
            if (!request.has(key)) {
                if (required) invalid("$key is required")
                return
            }
            val value = request.opt(key) as? String
                ?: invalid("$key must be a string")
            if (value.isNotEmpty() &&
                !Regex("[a-f0-9]{64}").matches(value)
            ) {
                invalid("$key must be a SHA-256 revision or empty")
            }
        }
        fun idempotency() {
            if (!request.has("idempotencyKey")) return
            val value = request.optString("idempotencyKey")
            if (!Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,79}").matches(value)) {
                invalid("idempotencyKey is invalid")
            }
        }
        when (type) {
            DikcizPlaybooks.TYPE_LIST,
            DikcizPlaybooks.TYPE_MACHINE_LIST,
            -> Unit
            DikcizPlaybooks.TYPE_READ,
            DikcizPlaybooks.TYPE_MACHINE_READ,
            DikcizPlaybooks.TYPE_MACHINE_STATUS,
            -> id()
            DikcizPlaybooks.TYPE_VALIDATE,
            DikcizPlaybooks.TYPE_MACHINE_VALIDATE,
            -> {
                val hasId = request.has("id")
                val hasDocument = request.has("document")
                if (hasId == hasDocument) {
                    invalid("supply exactly one of id or document")
                }
                if (hasId) id()
            }
            DikcizPlaybooks.TYPE_SAVE,
            DikcizPlaybooks.TYPE_MACHINE_SAVE,
            -> {
                id()
                revision(required = true)
            }
            DikcizPlaybooks.TYPE_DELETE,
            DikcizPlaybooks.TYPE_MACHINE_DELETE,
            -> {
                id()
                revision(required = true)
            }
            DikcizPlaybooks.TYPE_ACTIVATE,
            DikcizPlaybooks.TYPE_MACHINE_ACTIVATE,
            -> {
                id()
                revision(required = false)
            }
            DikcizPlaybooks.TYPE_RUN,
            DikcizPlaybooks.TYPE_MACHINE_ADVANCE,
            -> {
                id()
                revision(required = false)
                idempotency()
            }
            DikcizPlaybooks.TYPE_RUNS -> {
                if (request.has("id")) id()
                if (request.has("runId") &&
                    request.optString("runId").isBlank()
                ) {
                    invalid("runId is blank")
                }
            }
            DikcizPlaybooks.TYPE_ROLLBACK -> {
                if (request.optString("runId").isBlank()) {
                    invalid("runId is required")
                }
            }
            else -> invalid("unknown playbook command")
        }
    }

    // ---- definition storage (shared, untrusted) ----

    private fun kindOf(type: String): String =
        if (type.startsWith("appStateMachine")) {
            DikcizPlaybooks.KIND_MACHINE
        } else {
            DikcizPlaybooks.KIND_PLAYBOOK
        }

    private fun directory(context: Context, kind: String): File {
        val root = HomeConfigStore(context).configurationFile.parentFile
            ?: failure("playbook_storage_unavailable", "No config root")
        return File(
            root,
            if (kind == DikcizPlaybooks.KIND_MACHINE) {
                DikcizPlaybooks.DIRECTORY_MACHINES
            } else {
                DikcizPlaybooks.DIRECTORY_PLAYBOOKS
            },
        )
    }

    private fun requireStorage(context: Context) {
        if (!HomeConfigStore(context).hasSharedStorageAccess()) {
            failure(
                DikcizFileCommands.ERROR_ACCESS_DENIED,
                "Grant shared-storage access to read playbook definitions",
            )
        }
    }

    /** Refuse symlinks and escapes, assistant-library style. */
    private fun ordinary(file: File, root: File) {
        if (file.absoluteFile != file.canonicalFile ||
            !file.canonicalFile.toPath()
                .startsWith(root.absoluteFile.toPath())
        ) {
            invalid("playbook storage must not contain symbolic links")
        }
    }

    private fun definitionFile(
        context: Context,
        kind: String,
        id: String,
    ): File {
        val dir = directory(context, kind)
        val file = File(dir, "$id.json")
        ordinary(dir, dir.parentFile ?: dir)
        ordinary(file, dir)
        return file
    }

    internal data class Stored(
        val definition: DikcizPlaybooks.Definition,
        val revision: String,
        val active: Boolean,
    )

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    private fun readBytes(file: File): ByteArray {
        if (file.length() > DikcizPlaybooks.MAXIMUM_DEFINITION_BYTES) {
            failure(
                "playbook_too_large",
                "definition exceeds " +
                    "${DikcizPlaybooks.MAXIMUM_DEFINITION_BYTES} bytes",
            )
        }
        val bytes = file.readBytes()
        if (bytes.size > DikcizPlaybooks.MAXIMUM_DEFINITION_BYTES) {
            failure("playbook_too_large", "definition is too large")
        }
        return bytes
    }

    private fun unitFor(stored: Stored): DikcizActivationPins.Unit =
        DikcizActivationPins.documentUnit(
            if (stored.definition.kind == DikcizPlaybooks.KIND_MACHINE) {
                DikcizActivationPins.appStateMachineKey(stored.definition.id)
            } else {
                DikcizActivationPins.playbookKey(stored.definition.id)
            },
            stored.definition.document,
        )

    private fun load(
        context: Context,
        kind: String,
        id: String,
    ): Stored {
        requireStorage(context)
        val file = definitionFile(context, kind, id)
        if (!file.isFile) {
            failure("playbook_not_found", "no $kind definition: $id")
        }
        val bytes = readBytes(file)
        val document = try {
            JSONObject(bytes.toString(Charsets.UTF_8))
        } catch (_: Exception) {
            invalid("$kind $id is not a JSON object")
        }
        val definition = DikcizPlaybooks.parse(kind, document)
        if (definition.id != id) {
            invalid("$kind file $id.json declares id ${definition.id}")
        }
        val stored = Stored(definition, sha256(bytes), active = false)
        return stored.copy(
            active = DikcizActivationPins.isUnitActive(
                context, unitFor(stored),
            ),
        )
    }

    private fun listDefinitions(
        context: Context,
        kind: String,
    ): JSONObject {
        requireStorage(context)
        val dir = directory(context, kind)
        val rows = JSONArray()
        if (dir.isDirectory) {
            ordinary(dir, dir.parentFile ?: dir)
            val files = dir.listFiles().orEmpty()
                .filter { it.name.endsWith(".json") }
                .sortedBy { it.name }
            if (files.size > DikcizPlaybooks.MAXIMUM_DEFINITIONS) {
                failure(
                    "playbook_too_many",
                    "more than ${DikcizPlaybooks.MAXIMUM_DEFINITIONS} " +
                        "definitions",
                )
            }
            for (file in files) {
                val id = file.name.removeSuffix(".json")
                try {
                    if (!DikcizPlaybooks.ID_PATTERN.matches(id)) {
                        invalid("file name is not a definition id")
                    }
                    val stored = load(context, kind, id)
                    rows.put(
                        DikcizPlaybooks.summary(
                            stored.definition, stored.revision,
                            stored.active,
                        ),
                    )
                } catch (exception: DikcizAutomationRequestException) {
                    rows.put(
                        JSONObject().put("id", id).put("kind", kind)
                            .put("valid", false)
                            .put("active", false)
                            .put("error", exception.code)
                            .put(
                                "message",
                                exception.message.orEmpty().take(256),
                            ),
                    )
                }
            }
        }
        return JSONObject()
            .put("kind", kind)
            .put("directory", dir.absolutePath)
            .put("definitions", rows)
    }

    // ---- private state: runs, cursors, idempotency ----

    private fun privateFile(context: Context): File =
        File(context.filesDir, "control/$PRIVATE_FILE")

    /**
     * Load private state; corrupt state fails closed for execution
     * surfaces. First load in a process marks leftover `running`
     * records interrupted (process death mid-run; outcome unknown,
     * never replayed).
     */
    private fun loadState(context: Context): JSONObject =
        synchronized(stateLock) { loadStateLocked(context) }

    private fun loadStateLocked(context: Context): JSONObject {
        val file = privateFile(context)
        if (!file.exists() &&
            !File(file.path + ".bak").exists()
        ) {
            return JSONObject().put("version", 1)
                .put("runs", JSONArray())
                .put("machines", JSONObject())
        }
        val state = try {
            JSONObject(
                AtomicFile(file).openRead().use {
                    it.readBytes().toString(Charsets.UTF_8)
                },
            )
        } catch (_: Exception) {
            failure(
                "playbook_state_corrupt",
                "private playbook state is corrupt; execution is " +
                    "blocked until the owner resets run state",
            )
        }
        if (state.opt("version") != 1 ||
            state.optJSONArray("runs") == null ||
            state.optJSONObject("machines") == null
        ) {
            failure(
                "playbook_state_corrupt",
                "private playbook state has an unknown shape",
            )
        }
        if (!recoveredInterrupted) {
            recoveredInterrupted = true
            var changed = false
            val runs = state.getJSONArray("runs")
            for (index in 0 until runs.length()) {
                val run = runs.optJSONObject(index) ?: continue
                if (run.optString("state") == "running") {
                    run.put("state", "interrupted")
                        .put("outcomeKnown", false)
                    changed = true
                }
            }
            if (changed) saveStateLocked(context, state)
        }
        return state
    }

    private fun saveStateLocked(context: Context, state: JSONObject) {
        val file = privateFile(context)
        val parent = file.parentFile
            ?: failure("playbook_state_unavailable", "no private dir")
        if (!parent.exists() && !parent.mkdirs()) {
            failure("playbook_state_unavailable", "cannot create state dir")
        }
        val atomic = AtomicFile(file)
        var output: java.io.FileOutputStream? = null
        try {
            output = atomic.startWrite()
            output.write(state.toString().toByteArray(Charsets.UTF_8))
            output.fd.sync()
            atomic.finishWrite(output)
        } catch (exception: Exception) {
            output?.let(atomic::failWrite)
            throw exception
        }
    }

    private fun updateState(
        context: Context,
        mutate: (JSONObject) -> Unit,
    ): JSONObject = synchronized(stateLock) {
        val state = loadStateLocked(context)
        mutate(state)
        // Bound retained runs; oldest finished records evict first.
        val runs = state.getJSONArray("runs")
        while (runs.length() > MAXIMUM_RUNS) {
            var evict = -1
            for (index in 0 until runs.length()) {
                if (runs.optJSONObject(index)
                        ?.optString("state") != "running"
                ) {
                    evict = index
                    break
                }
            }
            if (evict < 0) break
            runs.remove(evict)
        }
        saveStateLocked(context, state)
        state
    }

    private fun findRun(state: JSONObject, runId: String): JSONObject? {
        val runs = state.optJSONArray("runs") ?: return null
        for (index in 0 until runs.length()) {
            val run = runs.optJSONObject(index) ?: continue
            if (run.optString("runId") == runId) return run
        }
        return null
    }

    private fun runVisible(run: JSONObject, actor: DikcizActor?): Boolean {
        val effective = actor?.effective ?: return false
        return effective.isOwner ||
            run.optString("actorKey") == actor.policyKey
    }

    /** Run summary without stored rollback request payloads. */
    private fun runSummary(run: JSONObject): JSONObject {
        val steps = JSONArray()
        val stored = run.optJSONArray("steps") ?: JSONArray()
        for (index in 0 until stored.length()) {
            val step = stored.optJSONObject(index) ?: continue
            steps.put(
                JSONObject()
                    .put("index", step.optInt("index"))
                    .put("transitionId", step.optString("transitionId"))
                    .put("from", step.optString("from"))
                    .put("to", step.optString("to"))
                    .put("actionType", step.optString("actionType"))
                    .put("state", step.optString("state"))
                    .put("attempts", step.optInt("attempts", 1))
                    .put(
                        "verified",
                        step.opt("verified") ?: JSONObject.NULL,
                    )
                    .put(
                        "rollbackAvailable",
                        step.has("rollbackAction") &&
                            !step.isNull("rollbackAction") &&
                            !step.optBoolean("rolledBack"),
                    )
                    .put("rolledBack", step.optBoolean("rolledBack"))
                    .put(
                        "error",
                        step.opt("error") ?: JSONObject.NULL,
                    ),
            )
        }
        return JSONObject()
            .put("runId", run.optString("runId"))
            .put("kind", run.optString("kind"))
            .put("id", run.optString("id"))
            .put("revision", run.optString("revision"))
            .put("state", run.optString("state"))
            .put("actor", run.optString("actorLabel"))
            .put("startedAt", run.optLong("startedAt"))
            .put(
                "finishedAt",
                if (run.has("finishedAt")) {
                    run.optLong("finishedAt")
                } else {
                    JSONObject.NULL
                },
            )
            .put("outcomeKnown", run.optBoolean("outcomeKnown", true))
            .put("steps", steps)
            .put("error", run.opt("error") ?: JSONObject.NULL)
    }

    // ---- non-executor commands ----

    fun execute(
        context: Context,
        type: String,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        validate(type, request)
        val kind = kindOf(type)
        return when (type) {
            DikcizPlaybooks.TYPE_LIST,
            DikcizPlaybooks.TYPE_MACHINE_LIST,
            -> listDefinitions(context, kind)
            DikcizPlaybooks.TYPE_READ,
            DikcizPlaybooks.TYPE_MACHINE_READ,
            -> {
                val stored = load(context, kind, request.getString("id"))
                DikcizPlaybooks.summary(
                    stored.definition, stored.revision, stored.active,
                ).put("document", stored.definition.document)
            }
            DikcizPlaybooks.TYPE_VALIDATE,
            DikcizPlaybooks.TYPE_MACHINE_VALIDATE,
            -> {
                val definition = if (request.has("document")) {
                    DikcizPlaybooks.parse(
                        kind, request.getJSONObject("document"),
                    )
                } else {
                    load(context, kind, request.getString("id")).definition
                }
                JSONObject().put("valid", true)
                    .put("id", definition.id)
                    .put("kind", kind)
                    .put("states", definition.states.size)
                    .put("transitions", definition.transitions.size)
                    .put(
                        "actionTypes",
                        JSONArray(
                            DikcizPlaybooks.innerTypes(definition)
                                .sorted(),
                        ),
                    )
                    .put(
                        "inputs",
                        JSONArray(definition.inputs.map { it.name }),
                    )
            }
            DikcizPlaybooks.TYPE_SAVE,
            DikcizPlaybooks.TYPE_MACHINE_SAVE,
            -> saveDefinition(context, kind, request)
            DikcizPlaybooks.TYPE_DELETE,
            DikcizPlaybooks.TYPE_MACHINE_DELETE,
            -> deleteDefinition(context, kind, request)
            DikcizPlaybooks.TYPE_ACTIVATE,
            DikcizPlaybooks.TYPE_MACHINE_ACTIVATE,
            -> activate(context, kind, request, actor)
            DikcizPlaybooks.TYPE_RUNS -> runs(context, request, actor)
            DikcizPlaybooks.TYPE_MACHINE_STATUS -> {
                // Direct native path (no semantic snapshot supplier):
                // derivation still works; live detection reports
                // semantic nodes unavailable rather than guessing.
                val statusActor = actor ?: failure(
                    DikcizActorPipeline.ERROR_DENIED,
                    "command has no actor",
                )
                executeMachineStatus(
                    context, request, statusActor,
                ) { null }
            }
            in DikcizPlaybooks.EXECUTOR_TYPES -> failure(
                "playbook_executor_unavailable",
                "playbook execution requires the control plane " +
                    "(inner actions dispatch through the actor pipeline)",
            )
            else -> invalid("unknown playbook command")
        }
    }

    private fun saveDefinition(
        context: Context,
        kind: String,
        request: JSONObject,
    ): JSONObject {
        requireStorage(context)
        val id = request.getString("id")
        val document = request.getJSONObject("document")
        val definition = DikcizPlaybooks.parse(kind, document)
        if (definition.id != id) {
            invalid("document id ${definition.id} does not match $id")
        }
        val bytes = document.toString(2).toByteArray(Charsets.UTF_8)
        if (bytes.size > DikcizPlaybooks.MAXIMUM_DEFINITION_BYTES) {
            failure("playbook_too_large", "definition is too large")
        }
        val file = definitionFile(context, kind, id)
        val current = if (file.isFile) sha256(readBytes(file)) else ""
        if (request.getString("expectedRevision") != current) {
            failure(
                "playbook_revision_conflict",
                "definition changed; read it again before saving",
            )
        }
        val dir = file.parentFile
            ?: failure("playbook_storage_unavailable", "no directory")
        if (!dir.exists() && !dir.mkdirs()) {
            failure("playbook_storage_unavailable", "cannot create directory")
        }
        ordinary(dir, dir.parentFile ?: dir)
        val atomic = AtomicFile(file)
        var output: java.io.FileOutputStream? = null
        try {
            output = atomic.startWrite()
            output.write(bytes)
            output.fd.sync()
            atomic.finishWrite(output)
        } catch (exception: Exception) {
            output?.let(atomic::failWrite)
            throw exception
        }
        val stored = load(context, kind, id)
        return JSONObject().put("id", id).put("kind", kind)
            .put("state", "saved")
            .put("revision", stored.revision)
            .put("active", stored.active)
            .put(
                "activationRequired",
                !stored.active,
            )
    }

    private fun deleteDefinition(
        context: Context,
        kind: String,
        request: JSONObject,
    ): JSONObject {
        requireStorage(context)
        val id = request.getString("id")
        val file = definitionFile(context, kind, id)
        if (!file.isFile) {
            failure("playbook_not_found", "no $kind definition: $id")
        }
        if (request.getString("expectedRevision") !=
            sha256(readBytes(file))
        ) {
            failure(
                "playbook_revision_conflict",
                "definition changed; read it again before deleting",
            )
        }
        if (!file.delete()) {
            failure("playbook_delete_failed", "could not delete $id")
        }
        return JSONObject().put("id", id).put("kind", kind)
            .put("state", "deleted")
            .put("runRecordsRetained", true)
    }

    private fun activate(
        context: Context,
        kind: String,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        // Defence in depth: the pipeline already refuses non-owners;
        // the handler repeats it so direct native dispatch cannot
        // activate either.
        if (actor?.effective?.kind !in setOf(
                DikcizActorKind.OwnerUi, DikcizActorKind.OwnerToken,
            )
        ) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "playbook activation is owner-only",
            )
        }
        val id = request.getString("id")
        val action = request.getString("action")
        if (action == "resetRunState") {
            // Owner-only recovery: when private state is corrupt,
            // reset replaces it wholesale instead of failing on
            // the same corrupt load it exists to repair.
            var recoveredCorruptState = false
            try {
                updateState(context) { state ->
                    val runs = state.getJSONArray("runs")
                    for (index in runs.length() - 1 downTo 0) {
                        val run = runs.optJSONObject(index)
                            ?: continue
                        if (run.optString("id") == id &&
                            run.optString("kind") == kind
                        ) {
                            runs.remove(index)
                        }
                    }
                    state.getJSONObject("machines").remove(id)
                }
            } catch (exception: DikcizAutomationRequestException) {
                if (exception.code != "playbook_state_corrupt") {
                    throw exception
                }
                synchronized(stateLock) {
                    saveStateLocked(
                        context,
                        JSONObject().put("version", 1)
                            .put("runs", JSONArray())
                            .put("machines", JSONObject()),
                    )
                    recoveredInterrupted = true
                }
                recoveredCorruptState = true
            }
            return JSONObject().put("id", id).put("kind", kind)
                .put("state", "run_state_reset")
                .put(
                    "recoveredCorruptState", recoveredCorruptState,
                )
        }
        val stored = load(context, kind, id)
        if (request.has("expectedRevision") &&
            request.optString("expectedRevision").isNotEmpty() &&
            request.optString("expectedRevision") != stored.revision
        ) {
            failure(
                "playbook_revision_conflict",
                "definition changed; review the current revision " +
                    "before activating",
            )
        }
        val unit = unitFor(stored)
        val done = when (action) {
            "activate" -> DikcizActivationPins.activate(
                context, actor, listOf(unit),
            ).isNotEmpty()
            "deactivate" -> DikcizActivationPins.deactivate(
                context, actor, listOf(unit.key),
            ).isNotEmpty()
            else -> invalid("unknown activation action")
        }
        if (!done) {
            failure(
                "playbook_activation_failed",
                "activation pin could not be written",
            )
        }
        return JSONObject().put("id", id).put("kind", kind)
            .put(
                "state",
                if (action == "activate") "activated" else "deactivated",
            )
            .put("revision", stored.revision)
            .put("active", action == "activate")
    }

    private fun runs(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        val state = loadState(context)
        val all = state.optJSONArray("runs") ?: JSONArray()
        if (request.has("runId")) {
            val run = findRun(state, request.getString("runId"))
            if (run == null || !runVisible(run, actor)) {
                failure("playbook_run_not_found", "no such run")
            }
            return runSummary(run)
        }
        val limit = request.optInt("limit", 20).coerceIn(1, 100)
        val rows = JSONArray()
        for (index in all.length() - 1 downTo 0) {
            if (rows.length() >= limit) break
            val run = all.optJSONObject(index) ?: continue
            if (!runVisible(run, actor)) continue
            if (request.has("id") &&
                run.optString("id") != request.optString("id")
            ) {
                continue
            }
            rows.put(runSummary(run))
        }
        return JSONObject().put("runs", rows)
    }

    // ---- executor ----

    private class Detector(
        private val context: Context,
        private val actor: DikcizActor,
        private val semantic: (DikcizActor) -> JSONObject?,
        private val needsAccessibility: Boolean,
        private val needsSemantic: Boolean,
    ) {
        var sections: JSONObject = JSONObject()
            private set
        var semanticSnapshot: JSONObject? = null
            private set
        var accessibility: JSONObject? = null
            private set

        fun refresh() {
            sections = DikcizStateSnapshot.sectionsFor(
                context, actor,
                listOf("device", "launcher", "foreground", "notifications"),
            )
            semanticSnapshot = if (needsSemantic &&
                DikcizActorPipeline.allowsCommand(
                    actor, "snapshot", JSONObject(),
                )
            ) {
                runCatching { semantic(actor) }.getOrNull()
            } else {
                null
            }
            accessibility = if (needsAccessibility &&
                DikcizActorPipeline.allowsCommand(
                    actor, "accessibilitySnapshot", JSONObject(),
                ) &&
                DikcizAccessibilityAutomation.isEnabled(context)
            ) {
                runCatching {
                    DikcizAccessibilityAutomation.snapshot(actor = actor)
                }.getOrNull()
            } else {
                null
            }
        }

        fun packageInstalled(packageName: String): Boolean? = try {
            context.packageManager.getPackageInfo(packageName, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: Exception) {
            null
        }

        fun detect(definition: DikcizPlaybooks.Definition) =
            DikcizPlaybooks.detectStates(
                definition, sections, semanticSnapshot, accessibility,
                ::packageInstalled,
            )

        fun evaluate(detect: JSONObject) =
            DikcizPlaybooks.evaluateDetect(
                detect, sections, semanticSnapshot, accessibility,
                ::packageInstalled,
            )
    }

    private fun needsAccessibility(
        definition: DikcizPlaybooks.Definition,
    ): Boolean {
        val detects = definition.states.mapNotNull { it.detect } +
            definition.transitions.mapNotNull { it.postcondition } +
            definition.transitions.mapNotNull { it.guard }
        return detects.any {
            it.optString("kind").startsWith("accessibilityNode")
        } || definition.transitions.any {
            it.action?.optString("type") == "accessibilityAction" ||
                it.rollbackAction?.optString("type") ==
                "accessibilityAction"
        }
    }

    private fun needsSemantic(
        definition: DikcizPlaybooks.Definition,
    ): Boolean {
        val detects = definition.states.mapNotNull { it.detect } +
            definition.transitions.mapNotNull { it.postcondition } +
            definition.transitions.mapNotNull { it.guard }
        return detects.any {
            it.optString("kind").startsWith("semanticNode") ||
                it.optString("kind") == "launcherPage"
        }
    }

    /** Representative inner request for grant/policy pre-checks. */
    private fun representativeRequest(action: JSONObject): JSONObject {
        val type = action.optString("type")
        val request = action.optJSONObject("request") ?: JSONObject()
        return when (type) {
            "accessibilityAction" -> JSONObject()
                .put("snapshotId", "precheck")
                .put("nodeId", "precheck")
                .put("action", request.optString("action"))
                .apply {
                    if (request.has("text")) {
                        put("text", request.optString("text"))
                    }
                }
            "notificationManage" -> JSONObject()
                .put("action", request.optString("action"))
                .put("notificationKey", "precheck")
                .apply {
                    if (request.has("durationMilliseconds")) {
                        put(
                            "durationMilliseconds",
                            request.optLong("durationMilliseconds"),
                        )
                    }
                }
            else -> JSONObject(request.toString())
        }
    }

    /**
     * All-or-nothing authority pre-check (design §10.3): every inner
     * action and every detection read surface must be granted before
     * the first step, so a run never acts and then discovers it
     * cannot verify. Returns denial descriptions (empty = allowed).
     */
    private fun authorityDenials(
        actor: DikcizActor,
        definition: DikcizPlaybooks.Definition,
        inputs: Map<String, Any>,
        transitions: List<DikcizPlaybooks.Transition> =
            definition.transitions,
    ): List<String> {
        if (actor.effective.isOwner) return emptyList()
        val denials = mutableListOf<String>()
        fun require(type: String, request: JSONObject, why: String) {
            if (!DikcizActorPipeline.allowsCommand(actor, type, request)) {
                denials += "$type ($why)"
            }
        }
        for (transition in transitions) {
            for (action in listOfNotNull(
                transition.action, transition.rollbackAction,
            )) {
                val substituted = DikcizPlaybooks.substitute(
                    action, inputs,
                ) as JSONObject
                val type = substituted.optString("type")
                if (type == "wait") continue
                require(
                    type, representativeRequest(substituted),
                    "transition ${transition.id}",
                )
                if (type == "accessibilityAction") {
                    require(
                        "accessibilitySnapshot", JSONObject(),
                        "node resolution for ${transition.id}",
                    )
                }
                if (type == "notificationManage") {
                    require(
                        "notificationsList", JSONObject(),
                        "notification resolution for ${transition.id}",
                    )
                }
            }
        }
        val detects = definition.states.mapNotNull { it.detect } +
            transitions.mapNotNull { it.postcondition } +
            transitions.mapNotNull { it.guard }
        for (detect in detects) {
            when (detect.optString("kind")) {
                "accessibilityNodePresent", "accessibilityNodeAbsent" ->
                    require(
                        "accessibilitySnapshot", JSONObject(),
                        "state detection",
                    )
                "semanticNodePresent", "semanticNodeAbsent" ->
                    require("snapshot", JSONObject(), "state detection")
                "notificationPresent", "notificationAbsent" ->
                    require(
                        "notificationsList", JSONObject(),
                        "state detection",
                    )
                "foregroundPackage" -> {
                    if (!DikcizActorPipeline.mayReadUsage(actor) &&
                        !DikcizActorPipeline.allowsCommand(
                            actor, "accessibilitySnapshot", JSONObject(),
                        )
                    ) {
                        denials += "foregroundPackage detection " +
                            "(usage or accessibility read)"
                    }
                }
                "launcherPage", "configRevision" -> {
                    if (!DikcizActorPipeline.allowsCommand(
                            actor, "homeGet", JSONObject(),
                        ) &&
                        !DikcizActorPipeline.allowsCommand(
                            actor, "configGet", JSONObject(),
                        ) &&
                        !DikcizActorPipeline.allowsCommand(
                            actor, "snapshot", JSONObject(),
                        )
                    ) {
                        denials += "launcher detection (home/config read)"
                    }
                }
                "deviceState" -> require(
                    "presenceGet", JSONObject(), "state detection",
                )
                "packageInstalled", "packageAbsent" -> require(
                    "packageInfo",
                    JSONObject().put(
                        "packageName", detect.optString("packageName"),
                    ),
                    "state detection",
                )
            }
        }
        return denials.distinct()
    }

    /**
     * Definition presence gates, checked before the run and before
     * every transition. Returns a block reason or null. Inner input
     * actions additionally pass DikcizPresence.requireInputAllowed
     * inside their own dispatch.
     */
    private fun gateBlock(
        context: Context,
        actor: DikcizActor,
        definition: DikcizPlaybooks.Definition,
    ): String? {
        val gates = definition.gates ?: return null
        if (!gates.optBoolean("requireScreenOn") &&
            !gates.optBoolean("requireUnlocked") &&
            !gates.optBoolean("forbidInHand")
        ) {
            return null
        }
        val presence = DikcizPresence.presence(context, actor)
        if (gates.optBoolean("requireScreenOn") &&
            !presence.optBoolean("screenOn")
        ) {
            return "screen is off"
        }
        if (gates.optBoolean("requireUnlocked") &&
            presence.optBoolean("keyguardLocked")
        ) {
            return "keyguard is locked"
        }
        if (gates.optBoolean("forbidInHand")) {
            val inHand = presence.optJSONObject("phoneInHand")
            if (inHand?.optString("state") == "inHand" &&
                inHand.optString("confidence") in
                setOf("high", "medium")
            ) {
                return "phone is in hand"
            }
            if (presence.optBoolean("keyguardLocked")) {
                return "keyguard is locked"
            }
        }
        return null
    }

    private fun digestOf(request: JSONObject, revision: String): String {
        val copy = JSONObject(request.toString())
        copy.remove("idempotencyKey")
        copy.remove("dryRun")
        return sha256(
            (revision + "|" + DikcizPlaybooks.canonical(copy))
                .toByteArray(Charsets.UTF_8),
        )
    }

    private fun newRunRecord(
        kind: String,
        stored: Stored,
        actor: DikcizActor,
        request: JSONObject,
    ): JSONObject = JSONObject()
        .put("runId", UUID.randomUUID().toString())
        .put("kind", kind)
        .put("id", stored.definition.id)
        .put("revision", stored.revision)
        .put("state", "running")
        .put("actorKey", actor.policyKey)
        .put("actorLabel", actor.effective.label)
        .put("startedAt", System.currentTimeMillis())
        .put("outcomeKnown", true)
        .put("steps", JSONArray())
        .put(
            "idempotencyKey",
            request.optString("idempotencyKey").ifEmpty { JSONObject.NULL },
        )
        .put("digest", digestOf(request, stored.revision))

    private fun persistRun(context: Context, run: JSONObject) {
        updateState(context) { state ->
            val runs = state.getJSONArray("runs")
            var replaced = false
            for (index in 0 until runs.length()) {
                if (runs.optJSONObject(index)?.optString("runId") ==
                    run.optString("runId")
                ) {
                    runs.put(index, JSONObject(run.toString()))
                    replaced = true
                    break
                }
            }
            if (!replaced) runs.put(JSONObject(run.toString()))
        }
    }

    private fun idempotentReplay(
        context: Context,
        actor: DikcizActor,
        request: JSONObject,
        stored: Stored,
    ): JSONObject? {
        val key = request.optString("idempotencyKey")
        if (key.isEmpty()) return null
        val state = loadState(context)
        val runs = state.optJSONArray("runs") ?: return null
        val digest = digestOf(request, stored.revision)
        for (index in runs.length() - 1 downTo 0) {
            val run = runs.optJSONObject(index) ?: continue
            if (run.optString("actorKey") != actor.policyKey ||
                run.optString("idempotencyKey") != key
            ) {
                continue
            }
            if (run.optString("digest") != digest) {
                failure(
                    "playbook_idempotency_conflict",
                    "idempotencyKey was already used with different " +
                        "arguments",
                )
            }
            if (run.optString("state") == "running") {
                failure(
                    "playbook_busy",
                    "a run with this idempotencyKey is in progress",
                )
            }
            return runSummary(run).put("replayed", true)
                .put("id", stored.definition.id)
        }
        return null
    }

    /**
     * Dispatch one substituted allowlisted action. Returns the inner
     * result; throws DikcizAutomationRequestException on failure.
     * [captureImplicitRollback] receives an implicit rollback action
     * (previous page for selectPage) when the transition authored
     * none.
     */
    private fun dispatchAction(
        context: Context,
        actor: DikcizActor,
        definition: DikcizPlaybooks.Definition,
        action: JSONObject,
        detector: Detector,
        dispatch: DikcizPlaybookInnerDispatch,
        captureImplicitRollback: (JSONObject) -> Unit,
    ): JSONObject {
        // Re-validate the substituted action: substitution must never
        // widen the allowlist (e.g. an input naming another verb).
        DikcizPlaybooks.validateAction(action, "transition")
        val type = action.optString("type")
        val request = action.optJSONObject("request") ?: JSONObject()
        return when (type) {
            "wait" -> {
                val milliseconds = request.optLong("milliseconds")
                if (milliseconds > 0) {
                    try {
                        Thread.sleep(milliseconds)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        failure("interrupted", "wait was interrupted")
                    }
                }
                JSONObject().put("state", "waited")
                    .put("milliseconds", milliseconds)
            }
            "selectPage" -> {
                val previous = detector.semanticSnapshot
                    ?.optString("selectedPageId")
                    ?.takeIf { it.isNotEmpty() }
                    ?: detector.sections.optJSONObject("launcher")
                        ?.optString("selectedPageId")
                        ?.takeIf { it.isNotEmpty() }
                val result = dispatch(
                    actor, "selectPage",
                    JSONObject().put("pageId", request.optString("pageId")),
                )
                if (previous != null &&
                    previous != request.optString("pageId")
                ) {
                    captureImplicitRollback(
                        JSONObject().put("type", "selectPage")
                            .put(
                                "request",
                                JSONObject().put("pageId", previous),
                            ),
                    )
                }
                result
            }
            "appAction" -> dispatch(
                actor, "appAction",
                JSONObject()
                    .put("action", request.optString("action"))
                    .put("component", request.optString("component")),
            )
            "accessibilityAction" -> {
                DikcizPresence.requireInputAllowed(
                    context, actor, "accessibilityAction",
                )
                detector.refresh()
                val accessibility = detector.accessibility
                    ?: failure(
                        "accessibility_service_unavailable",
                        "accessibility detection source is unavailable; " +
                            "refusing to act blind",
                    )
                val target = JSONObject(
                    (request.optJSONObject("target") ?: JSONObject())
                        .toString(),
                )
                definition.packageName?.let {
                    target.put("packageName", it)
                }
                val node = DikcizPlaybooks.findAccessibilityNode(
                    accessibility, target,
                ) ?: failure(
                    "playbook_node_not_found",
                    "no accessibility node matches the transition target",
                )
                val inner = JSONObject()
                    .put(
                        "snapshotId",
                        accessibility.optString("snapshotId"),
                    )
                    .put("nodeId", node.optString("nodeId"))
                    .put("action", request.optString("action"))
                if (request.has("text")) {
                    inner.put("text", request.optString("text"))
                }
                dispatch(actor, "accessibilityAction", inner)
            }
            "notificationManage" -> {
                val packageName = request.optString("packageName")
                val notifications =
                    DikcizNotificationListenerService
                        .currentNotifications()
                        ?: failure(
                            "notification_listener_unavailable",
                            "notification listener is not connected",
                        )
                val target = notifications
                    .filter { it.packageName == packageName }
                    .maxByOrNull { it.postTime }
                    ?: failure(
                        "playbook_notification_not_found",
                        "no active notification for $packageName",
                    )
                val inner = JSONObject()
                    .put("action", request.optString("action"))
                    .put("notificationKey", target.key)
                if (request.has("durationMilliseconds")) {
                    inner.put(
                        "durationMilliseconds",
                        request.optLong("durationMilliseconds"),
                    )
                }
                dispatch(actor, "notificationManage", inner)
            }
            else -> invalid("action type is not allowlisted: $type")
        }
    }

    private fun postconditionDetect(
        definition: DikcizPlaybooks.Definition,
        transition: DikcizPlaybooks.Transition,
    ): JSONObject? {
        val postcondition = transition.postcondition
        if (postcondition != null) {
            return if (postcondition.optString("kind") == "state") {
                definition.state(postcondition.optString("state"))?.detect
            } else {
                postcondition
            }
        }
        return definition.state(transition.to)?.detect
    }

    internal data class StepOutcome(
        val state: String,
        val verified: Boolean?,
        val attempts: Int,
        val error: String?,
        val message: String?,
    )

    /**
     * Execute one transition with verification. Refuses before
     * acting when the postcondition source is unavailable and
     * verification is required (never run blind).
     */
    private fun executeTransition(
        context: Context,
        actor: DikcizActor,
        definition: DikcizPlaybooks.Definition,
        transition: DikcizPlaybooks.Transition,
        inputs: Map<String, Any>,
        detector: Detector,
        dispatch: DikcizPlaybookInnerDispatch,
        deadlineElapsed: Long,
        stepRecord: JSONObject,
    ): StepOutcome {
        val action = transition.action
            ?: return StepOutcome("no_action", null, 0, null, null)
        val substituted = DikcizPlaybooks.substitute(action, inputs)
            as JSONObject
        val detect = postconditionDetect(definition, transition)
        val maximumAttempts =
            if (transition.onFailure == "retryOnce") 2 else 1
        var attempt = 0
        var lastError: String? = null
        var lastMessage: String? = null
        while (attempt < maximumAttempts) {
            attempt++
            try {
                gateBlock(context, actor, definition)?.let {
                    failure("presence_gate", "playbook gate: $it")
                }
                if (detect == null &&
                    transition.verification == "required"
                ) {
                    // Refuse before acting, never after.
                    failure(
                        "playbook_unverifiable",
                        "transition has no postcondition or " +
                            "detectable target state",
                    )
                }
                detector.refresh()
                if (detect != null &&
                    transition.verification == "required"
                ) {
                    val before = detector.evaluate(detect)
                    if (!before.verifiable) {
                        failure(
                            "playbook_unverifiable",
                            "postcondition source is unavailable (" +
                                (before.unavailableReason ?: "unknown") +
                                "); refusing to run blind",
                        )
                    }
                    if (before.holds) {
                        // Already satisfied: idempotent step, do not
                        // re-apply a mutating action.
                        stepRecord.put("alreadySatisfied", true)
                        return StepOutcome(
                            "already_satisfied", true, attempt, null, null,
                        )
                    }
                }
                var implicitRollback: JSONObject? = null
                dispatchAction(
                    context, actor, definition, substituted, detector,
                    dispatch,
                ) { implicitRollback = it }
                if (!stepRecord.has("rollbackAction") ||
                    stepRecord.isNull("rollbackAction")
                ) {
                    val authored = transition.rollbackAction?.let {
                        DikcizPlaybooks.substitute(it, inputs) as JSONObject
                    }
                    val rollback = authored ?: implicitRollback
                    if (rollback != null) {
                        stepRecord.put("rollbackAction", rollback)
                    }
                }
                if (detect == null) {
                    return StepOutcome(
                        "completed_unverified", false, attempt, null, null,
                    )
                }
                val stepDeadline = minOf(
                    SystemClock.elapsedRealtime() +
                        transition.timeoutMilliseconds,
                    deadlineElapsed,
                )
                var last: DikcizPlaybooks.Observation? = null
                while (true) {
                    detector.refresh()
                    last = detector.evaluate(detect)
                    if (last.holds && last.verifiable) {
                        return StepOutcome(
                            "verified", true, attempt, null, null,
                        )
                    }
                    if (last.holds && !last.verifiable &&
                        transition.verification == "allowUnverified"
                    ) {
                        return StepOutcome(
                            "completed_unverified", false, attempt,
                            null, null,
                        )
                    }
                    val remaining =
                        stepDeadline - SystemClock.elapsedRealtime()
                    if (remaining <= 0) break
                    Thread.sleep(
                        minOf(
                            transition.pollIntervalMilliseconds.toLong(),
                            remaining,
                        ),
                    )
                }
                val observation = last
                if (observation != null && !observation.verifiable &&
                    transition.verification == "allowUnverified"
                ) {
                    return StepOutcome(
                        "completed_unverified", false, attempt, null, null,
                    )
                }
                failure(
                    if (observation?.verifiable == true) {
                        "playbook_postcondition_timeout"
                    } else {
                        "playbook_unverifiable"
                    },
                    "postcondition did not hold within " +
                        "${transition.timeoutMilliseconds} ms; last " +
                        "observed ${observation?.observed}",
                )
            } catch (exception: DikcizAutomationRequestException) {
                lastError = exception.code
                lastMessage = exception.message
                if (attempt >= maximumAttempts) break
            }
        }
        return StepOutcome(
            "failed", false, attempt, lastError, lastMessage,
        )
    }

    private fun plannedTransitions(
        actor: DikcizActor,
        definition: DikcizPlaybooks.Definition,
        inputs: Map<String, Any>,
    ): JSONArray {
        val rows = JSONArray()
        for (transition in definition.transitions) {
            val denials = authorityDenials(
                actor, definition, inputs, listOf(transition),
            )
            rows.put(
                JSONObject()
                    .put("id", transition.id)
                    .put("from", transition.from)
                    .put("to", transition.to)
                    .put(
                        "actionType",
                        transition.action?.optString("type")
                            ?: JSONObject.NULL,
                    )
                    .put("verification", transition.verification)
                    .put("onFailure", transition.onFailure)
                    .put(
                        "rollbackAvailable",
                        transition.rollbackAction != null,
                    )
                    .put("grantAllowed", denials.isEmpty())
                    .put("grantDenials", JSONArray(denials)),
            )
        }
        return rows
    }

    private fun checkRevision(request: JSONObject, stored: Stored) {
        val expected = request.optString("expectedRevision")
        if (expected.isNotEmpty() && expected != stored.revision) {
            failure(
                "playbook_revision_conflict",
                "definition revision changed; re-read and re-validate",
            )
        }
    }

    fun executeRun(
        context: Context,
        request: JSONObject,
        actor: DikcizActor,
        dispatch: DikcizPlaybookInnerDispatch,
        semantic: (DikcizActor) -> JSONObject?,
    ): JSONObject {
        validate(DikcizPlaybooks.TYPE_RUN, request)
        val stored = load(
            context, DikcizPlaybooks.KIND_PLAYBOOK,
            request.getString("id"),
        )
        checkRevision(request, stored)
        val definition = stored.definition
        val inputs = DikcizPlaybooks.resolveInputs(
            definition, request.optJSONObject("inputs"),
        )
        val playbookActor = DikcizActor(
            DikcizActorKind.Playbook, definition.id, origin = actor,
        )
        val detector = Detector(
            context, playbookActor, semantic,
            needsAccessibility(definition), needsSemantic(definition),
        )
        detector.refresh()
        val detection = detector.detect(definition)
        val gate = gateBlock(context, playbookActor, definition)
        if (request.optBoolean("dryRun")) {
            return JSONObject()
                .put("state", "dry_run")
                .put("id", definition.id)
                .put("revision", stored.revision)
                .put("active", stored.active)
                .put(
                    "detectedStates",
                    JSONArray(detection.detected),
                )
                .put(
                    "unverifiableStates",
                    JSONArray(detection.unverifiable),
                )
                .put("gateBlock", gate ?: JSONObject.NULL)
                .put(
                    "plannedTransitions",
                    plannedTransitions(playbookActor, definition, inputs),
                )
                .put(
                    "inputs",
                    JSONArray(definition.inputs.map { it.name }),
                )
        }
        if (!stored.active) {
            failure(
                "playbook_not_active",
                "playbook revision ${stored.revision} is not " +
                    "owner-activated; dry-run it, then activate the " +
                    "exact revision",
            )
        }
        idempotentReplay(context, actor, request, stored)?.let {
            return it
        }
        val denials = authorityDenials(playbookActor, definition, inputs)
        if (denials.isNotEmpty()) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "playbook authority pre-check failed: " +
                    denials.joinToString(", "),
            )
        }
        if (gate != null) {
            failure("presence_gate", "playbook gate: $gate")
        }
        if (!executionLock.tryLock()) {
            failure(
                "playbook_busy",
                "another playbook execution is in progress",
            )
        }
        try {
            return runLocked(
                context, request, actor, playbookActor, stored,
                inputs, detector, dispatch,
            )
        } finally {
            executionLock.unlock()
        }
    }

    private fun runLocked(
        context: Context,
        request: JSONObject,
        actor: DikcizActor,
        playbookActor: DikcizActor,
        stored: Stored,
        inputs: Map<String, Any>,
        detector: Detector,
        dispatch: DikcizPlaybookInnerDispatch,
    ): JSONObject {
        val definition = stored.definition
        val run = newRunRecord(
            DikcizPlaybooks.KIND_PLAYBOOK, stored, actor, request,
        )
        val actorWithParent = playbookActor.copy(
            parent = run.optString("runId"),
        )
        persistRun(context, run)
        val startedElapsed = SystemClock.elapsedRealtime()
        val deadline = startedElapsed + definition.timeoutMilliseconds
        var expected: String? = null
        var failureState: String? = null
        var failureError: String? = null
        var failureMessage: String? = null
        var steps = 0
        try {
            while (true) {
                if (SystemClock.elapsedRealtime() > deadline) {
                    failureState = "timeout"
                    failureError = "playbook_timeout"
                    failureMessage = "run exceeded " +
                        "${definition.timeoutMilliseconds} ms"
                    break
                }
                detector.refresh()
                val detection = detector.detect(definition)
                val goal = definition.goal!!
                if (goal in detection.detected &&
                    (expected == goal || steps > 0 ||
                        definition.entry !in detection.detected)
                ) {
                    failureState = null
                    run.put("state", "goal_reached")
                    break
                }
                if (steps >= definition.maximumSteps) {
                    failureState = "failed"
                    failureError = "playbook_step_limit"
                    failureMessage = "exceeded maxSteps " +
                        definition.maximumSteps
                    break
                }
                // Current state: expected first, then entry, then
                // first declared detected state with outgoing edges.
                // No detected state = unknown: abort, never guess.
                val current = when {
                    expected != null && expected in detection.detected ->
                        expected
                    expected == null &&
                        definition.entry in detection.detected ->
                        definition.entry
                    expected == null -> definition.states
                        .map { it.id }
                        .firstOrNull {
                            it in detection.detected &&
                                definition.transitionsFrom(it).isNotEmpty()
                        }
                    else -> null
                }
                if (current == null) {
                    failureState = "failed"
                    failureError = if (detection.detected.isEmpty()) {
                        "playbook_unknown_state"
                    } else {
                        "playbook_state_mismatch"
                    }
                    failureMessage = "expected ${expected ?: definition.entry}" +
                        ", detected ${detection.detected}, " +
                        "unverifiable ${detection.unverifiable}"
                    break
                }
                val candidates = definition.transitionsFrom(current)
                val transition = candidates.firstOrNull { candidate ->
                    val guard = candidate.guard ?: return@firstOrNull true
                    val detect = if (guard.optString("kind") == "state") {
                        definition.state(guard.optString("state"))?.detect
                    } else {
                        guard
                    } ?: return@firstOrNull false
                    val observation = detector.evaluate(detect)
                    observation.holds && observation.verifiable
                }
                if (transition == null) {
                    failureState = "failed"
                    failureError = "playbook_no_transition"
                    failureMessage = "no transition from $current " +
                        "has a holding guard"
                    break
                }
                val stepRecord = JSONObject()
                    .put("index", steps)
                    .put("transitionId", transition.id)
                    .put("from", transition.from)
                    .put("to", transition.to)
                    .put(
                        "actionType",
                        transition.action?.optString("type") ?: "",
                    )
                    .put("state", "running")
                    .put("rolledBack", false)
                run.getJSONArray("steps").put(stepRecord)
                persistRun(context, run)
                val outcome = executeTransition(
                    context, actorWithParent, definition, transition,
                    inputs, detector, dispatch, deadline, stepRecord,
                )
                steps++
                stepRecord.put("state", outcome.state)
                    .put("attempts", outcome.attempts)
                    .put(
                        "verified",
                        outcome.verified ?: JSONObject.NULL,
                    )
                if (outcome.error != null) {
                    stepRecord.put("error", outcome.error)
                }
                persistRun(context, run)
                if (outcome.state == "failed") {
                    if (transition.onFailure.startsWith("goto:")) {
                        expected = transition.onFailure
                            .removePrefix("goto:")
                        continue
                    }
                    failureState = "failed"
                    failureError = outcome.error
                    failureMessage = outcome.message
                    break
                }
                expected = transition.to
                if (expected == goal) {
                    // Next loop confirms goal detection; a verified
                    // postcondition already proved the target state
                    // detect where one exists.
                    detector.refresh()
                    val after = detector.detect(definition)
                    if (goal in after.detected ||
                        outcome.verified == true
                    ) {
                        run.put("state", "goal_reached")
                        break
                    }
                }
            }
        } catch (exception: DikcizAutomationRequestException) {
            failureState = "failed"
            failureError = exception.code
            failureMessage = exception.message
        } catch (exception: Exception) {
            failureState = "failed"
            failureError = "playbook_internal_error"
            failureMessage = exception.message?.take(256)
        }
        if (failureState != null) {
            run.put("state", failureState)
            if (failureError != null) run.put("error", failureError)
            if (request.optBoolean("rollbackOnFailure")) {
                val rollback = rollbackSteps(
                    context, actor, run, definition, detector, dispatch,
                )
                run.put("rollback", rollback)
                if (rollback.optInt("rolledBack") > 0 &&
                    rollback.optInt("failed") == 0
                ) {
                    run.put("state", "failed_rolled_back")
                } else if (rollback.optInt("failed") > 0) {
                    run.put("state", "failed_rollback_failed")
                }
            }
        }
        run.put("finishedAt", System.currentTimeMillis())
            .put(
                "elapsedMilliseconds",
                SystemClock.elapsedRealtime() - startedElapsed,
            )
        persistRun(context, run)
        return runSummary(run)
            .put("id", definition.id)
            .put("revision", stored.revision)
            .put(
                "message",
                failureMessage ?: JSONObject.NULL,
            )
            .put(
                "elapsedMilliseconds",
                run.optLong("elapsedMilliseconds"),
            )
    }

    /**
     * Execute recorded rollback actions in reverse. Shared by
     * playbookRollback and rollbackOnFailure. Mutates [run] step
     * records; caller persists.
     */
    private fun rollbackSteps(
        context: Context,
        actor: DikcizActor,
        run: JSONObject,
        definition: DikcizPlaybooks.Definition?,
        detector: Detector,
        dispatch: DikcizPlaybookInnerDispatch,
    ): JSONObject {
        val steps = run.optJSONArray("steps") ?: JSONArray()
        var rolledBack = 0
        var failed = 0
        var skipped = 0
        val rows = JSONArray()
        val playbookActor = DikcizActor(
            DikcizActorKind.Playbook, run.optString("id"),
            origin = actor, parent = run.optString("runId"),
        )
        for (index in steps.length() - 1 downTo 0) {
            val step = steps.optJSONObject(index) ?: continue
            // already_satisfied steps applied no action, so there
            // is nothing of ours to roll back.
            if (step.optString("state") !in setOf(
                    "verified", "completed_unverified",
                ) || step.optBoolean("rolledBack")
            ) {
                skipped++
                continue
            }
            val rollback = step.optJSONObject("rollbackAction")
            if (rollback == null) {
                skipped++
                rows.put(
                    JSONObject()
                        .put("transitionId", step.optString("transitionId"))
                        .put("state", "no_rollback_action"),
                )
                continue
            }
            try {
                DikcizPlaybooks.validateAction(rollback, "rollback")
                val type = rollback.optString("type")
                if (type != "wait" &&
                    !actor.effective.isOwner &&
                    !DikcizActorPipeline.allowsCommand(
                        playbookActor, type,
                        representativeRequest(rollback),
                    )
                ) {
                    throw DikcizAutomationRequestException(
                        DikcizActorPipeline.ERROR_DENIED,
                        "rollback inner grant missing: $type",
                    )
                }
                val definitionForDispatch = definition
                    ?: load(
                        context, run.optString("kind"),
                        run.optString("id"),
                    ).definition
                dispatchAction(
                    context, playbookActor, definitionForDispatch,
                    rollback, detector, dispatch,
                ) { }
                // Verify against the from-state detect where one
                // exists and is verifiable; otherwise report
                // unverified rather than claiming restoration.
                var verified: Boolean? = null
                val fromDetect = definitionForDispatch
                    .state(step.optString("from"))?.detect
                if (fromDetect != null) {
                    val stepDeadline = SystemClock.elapsedRealtime() +
                        15_000
                    while (true) {
                        detector.refresh()
                        val observation = detector.evaluate(fromDetect)
                        if (observation.holds && observation.verifiable) {
                            verified = true
                            break
                        }
                        if (!observation.verifiable) {
                            verified = false
                            break
                        }
                        if (SystemClock.elapsedRealtime() >=
                            stepDeadline
                        ) {
                            verified = false
                            break
                        }
                        Thread.sleep(250)
                    }
                }
                step.put("rolledBack", true)
                rolledBack++
                rows.put(
                    JSONObject()
                        .put("transitionId", step.optString("transitionId"))
                        .put("state", "rolled_back")
                        .put("verified", verified ?: JSONObject.NULL),
                )
            } catch (exception: DikcizAutomationRequestException) {
                failed++
                rows.put(
                    JSONObject()
                        .put("transitionId", step.optString("transitionId"))
                        .put("state", "rollback_failed")
                        .put("error", exception.code)
                        .put(
                            "message",
                            exception.message.orEmpty().take(256),
                        ),
                )
            }
            persistRun(context, run)
        }
        return JSONObject()
            .put("rolledBack", rolledBack)
            .put("failed", failed)
            .put("skipped", skipped)
            .put("steps", rows)
    }

    fun executeRollback(
        context: Context,
        request: JSONObject,
        actor: DikcizActor,
        dispatch: DikcizPlaybookInnerDispatch,
        semantic: (DikcizActor) -> JSONObject?,
    ): JSONObject {
        validate(DikcizPlaybooks.TYPE_ROLLBACK, request)
        val state = loadState(context)
        val run = findRun(state, request.getString("runId"))
        if (run == null || !runVisible(run, actor)) {
            failure("playbook_run_not_found", "no such run")
        }
        val definition = runCatching {
            load(context, run.optString("kind"), run.optString("id"))
                .definition
        }.getOrNull()
        if (request.optBoolean("dryRun")) {
            val steps = run.optJSONArray("steps") ?: JSONArray()
            val plan = JSONArray()
            for (index in steps.length() - 1 downTo 0) {
                val step = steps.optJSONObject(index) ?: continue
                plan.put(
                    JSONObject()
                        .put("transitionId", step.optString("transitionId"))
                        .put("from", step.optString("from"))
                        .put("to", step.optString("to"))
                        .put(
                            "rollbackAvailable",
                            step.has("rollbackAction") &&
                                !step.isNull("rollbackAction") &&
                                !step.optBoolean("rolledBack"),
                        )
                        .put("rolledBack", step.optBoolean("rolledBack")),
                )
            }
            return JSONObject().put("state", "dry_run")
                .put("runId", run.optString("runId"))
                .put("id", run.optString("id"))
                .put("plan", plan)
        }
        if (!executionLock.tryLock()) {
            failure(
                "playbook_busy",
                "another playbook execution is in progress",
            )
        }
        try {
            val playbookActor = DikcizActor(
                DikcizActorKind.Playbook, run.optString("id"),
                origin = actor, parent = run.optString("runId"),
            )
            val detector = Detector(
                context, playbookActor, semantic,
                definition?.let(::needsAccessibility) ?: true,
                definition?.let(::needsSemantic) ?: true,
            )
            detector.refresh()
            val result = rollbackSteps(
                context, actor, run, definition, detector, dispatch,
            )
            val newState = when {
                result.optInt("failed") > 0 -> "rollback_failed"
                result.optInt("rolledBack") > 0 -> "rolled_back"
                else -> "nothing_to_roll_back"
            }
            run.put("rollbackState", newState)
            persistRun(context, run)
            return result.put("state", newState)
                .put("runId", run.optString("runId"))
                .put("id", run.optString("id"))
        } finally {
            executionLock.unlock()
        }
    }

    // ---- app state machines ----

    private fun machineMarker(
        state: JSONObject,
        stored: Stored,
    ): JSONObject? {
        val marker = state.optJSONObject("machines")
            ?.optJSONObject(stored.definition.id) ?: return null
        if (marker.optString("revision") != stored.revision) return null
        return marker
    }

    private fun deriveMachine(
        context: Context,
        stored: Stored,
    ): Pair<DikcizPlaybooks.Derivation, JSONObject> {
        val state = loadState(context)
        val marker = machineMarker(state, stored)
        val journal = DikcizEventJournal.snapshotForPlaybooks(context)
        val journalId = journal.optString("journalId")
        val markerJournal = marker?.optString("journalId")
        val startState = if (marker != null &&
            markerJournal == journalId
        ) {
            marker.optString("state")
                .takeIf { stored.definition.state(it) != null }
                ?: stored.definition.entry
        } else {
            stored.definition.entry
        }
        val after = if (marker != null && markerJournal == journalId) {
            marker.optLong("lastSequence")
        } else {
            0L
        }
        val events = mutableListOf<Triple<Long, String, JSONObject>>()
        val rows = journal.optJSONArray("events") ?: JSONArray()
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            val event = row.optJSONObject("event") ?: continue
            events += Triple(
                row.optLong("sequence"),
                event.optString("type"),
                event.optJSONObject("payload") ?: JSONObject(),
            )
        }
        val derivation = DikcizPlaybooks.derive(
            stored.definition, startState, after, events,
        )
        return derivation to journal
    }

    fun executeMachineStatus(
        context: Context,
        request: JSONObject,
        actor: DikcizActor,
        semantic: (DikcizActor) -> JSONObject?,
    ): JSONObject {
        validate(DikcizPlaybooks.TYPE_MACHINE_STATUS, request)
        val stored = load(
            context, DikcizPlaybooks.KIND_MACHINE,
            request.getString("id"),
        )
        val (derivation, journal) = deriveMachine(context, stored)
        val playbookActor = DikcizActor(
            DikcizActorKind.Playbook, stored.definition.id,
            origin = actor,
        )
        val detector = Detector(
            context, playbookActor, semantic,
            needsAccessibility(stored.definition),
            needsSemantic(stored.definition),
        )
        detector.refresh()
        val detection = detector.detect(stored.definition)
        return JSONObject()
            .put("id", stored.definition.id)
            .put("kind", DikcizPlaybooks.KIND_MACHINE)
            .put("package", stored.definition.packageName)
            .put("revision", stored.revision)
            .put("active", stored.active)
            .put("state", derivation.state)
            .put(
                "pendingTransition",
                derivation.pending?.id ?: JSONObject.NULL,
            )
            .put(
                "pendingTo",
                derivation.pending?.to ?: JSONObject.NULL,
            )
            .put(
                "pendingSequence",
                derivation.pendingSequence ?: JSONObject.NULL,
            )
            .put(
                "appliedEventCount",
                derivation.appliedSequences.size,
            )
            .put("lastSequence", derivation.lastSequence)
            .put("journalId", journal.optString("journalId"))
            .put(
                "journalLastSequence",
                journal.optLong("lastSequence"),
            )
            .put("detectedStates", JSONArray(detection.detected))
            .put(
                "unverifiableStates",
                JSONArray(detection.unverifiable),
            )
    }

    fun executeMachineAdvance(
        context: Context,
        request: JSONObject,
        actor: DikcizActor,
        dispatch: DikcizPlaybookInnerDispatch,
        semantic: (DikcizActor) -> JSONObject?,
    ): JSONObject {
        validate(DikcizPlaybooks.TYPE_MACHINE_ADVANCE, request)
        val stored = load(
            context, DikcizPlaybooks.KIND_MACHINE,
            request.getString("id"),
        )
        checkRevision(request, stored)
        val definition = stored.definition
        val inputs = DikcizPlaybooks.resolveInputs(
            definition, request.optJSONObject("inputs"),
        )
        val (derivation, journal) = deriveMachine(context, stored)
        val playbookActor = DikcizActor(
            DikcizActorKind.Playbook, definition.id, origin = actor,
        )
        if (request.optBoolean("dryRun")) {
            return JSONObject()
                .put("state", "dry_run")
                .put("id", definition.id)
                .put("revision", stored.revision)
                .put("active", stored.active)
                .put("derivedState", derivation.state)
                .put(
                    "pendingTransition",
                    derivation.pending?.id ?: JSONObject.NULL,
                )
                .put(
                    "pendingTo",
                    derivation.pending?.to ?: JSONObject.NULL,
                )
                .put(
                    "plannedTransitions",
                    plannedTransitions(playbookActor, definition, inputs),
                )
        }
        if (!stored.active) {
            failure(
                "playbook_not_active",
                "app state machine revision ${stored.revision} is " +
                    "not owner-activated",
            )
        }
        idempotentReplay(context, actor, request, stored)?.let {
            return it
        }
        if (!executionLock.tryLock()) {
            failure(
                "playbook_busy",
                "another playbook execution is in progress",
            )
        }
        try {
            // Re-derive under the execution lock: a derivation
            // computed before another advance finished could
            // re-execute an already-consumed pending transition.
            val (derivation, journal) = deriveMachine(context, stored)
            val pending = derivation.pending
            if (pending == null) {
                // Idempotent no-op; persist the passive cursor so
                // later derivations start from here.
                persistMarker(
                    context, stored, journal,
                    derivation.state,
                    journal.optLong("lastSequence"),
                )
                return JSONObject()
                    .put("state", "no_pending_transition")
                    .put("id", definition.id)
                    .put("derivedState", derivation.state)
                    .put("revision", stored.revision)
            }
            val denials = authorityDenials(
                playbookActor, definition, inputs, listOf(pending),
            )
            if (denials.isNotEmpty()) {
                throw DikcizAutomationRequestException(
                    DikcizActorPipeline.ERROR_DENIED,
                    "advance authority pre-check failed: " +
                        denials.joinToString(", "),
                )
            }
            gateBlock(context, playbookActor, definition)?.let {
                failure("presence_gate", "playbook gate: $it")
            }
            val run = newRunRecord(
                DikcizPlaybooks.KIND_MACHINE, stored, actor, request,
            )
            persistRun(context, run)
            val detector = Detector(
                context, playbookActor, semantic,
                needsAccessibility(definition),
                needsSemantic(definition),
            )
            detector.refresh()
            val stepRecord = JSONObject()
                .put("index", 0)
                .put("transitionId", pending.id)
                .put("from", pending.from)
                .put("to", pending.to)
                .put("actionType", pending.action?.optString("type") ?: "")
                .put("state", "running")
                .put("rolledBack", false)
            run.getJSONArray("steps").put(stepRecord)
            persistRun(context, run)
            val outcome = executeTransition(
                context, playbookActor.copy(
                    parent = run.optString("runId"),
                ),
                definition, pending, inputs, detector, dispatch,
                SystemClock.elapsedRealtime() +
                    definition.timeoutMilliseconds,
                stepRecord,
            )
            stepRecord.put("state", outcome.state)
                .put("attempts", outcome.attempts)
                .put("verified", outcome.verified ?: JSONObject.NULL)
            if (outcome.error != null) {
                stepRecord.put("error", outcome.error)
            }
            run.put(
                "state",
                if (outcome.state == "failed") "failed" else "advanced",
            )
            if (outcome.error != null) run.put("error", outcome.error)
            run.put("finishedAt", System.currentTimeMillis())
            persistRun(context, run)
            if (outcome.state == "failed") {
                // Cursor does not move: the pending transition can
                // be retried after the cause is fixed.
                return runSummary(run)
                    .put("id", definition.id)
                    .put("derivedState", derivation.state)
                    .put(
                        "pendingTransition", pending.id,
                    )
                    .put(
                        "message",
                        outcome.message ?: JSONObject.NULL,
                    )
            }
            // Move past the pending event, then re-derive passive
            // transitions from the remaining journal.
            persistMarker(
                context, stored, journal, pending.to,
                derivation.pendingSequence ?: derivation.lastSequence,
            )
            val (after, _) = deriveMachine(context, stored)
            persistMarker(
                context, stored, journal, after.state,
                if (after.pending == null) {
                    journal.optLong("lastSequence")
                } else {
                    after.lastSequence
                },
            )
            return runSummary(run)
                .put("id", definition.id)
                .put("derivedState", after.state)
                .put(
                    "pendingTransition",
                    after.pending?.id ?: JSONObject.NULL,
                )
        } finally {
            executionLock.unlock()
        }
    }

    private fun persistMarker(
        context: Context,
        stored: Stored,
        journal: JSONObject,
        state: String,
        lastSequence: Long,
    ) {
        updateState(context) { privateState ->
            privateState.getJSONObject("machines").put(
                stored.definition.id,
                JSONObject()
                    .put("revision", stored.revision)
                    .put("journalId", journal.optString("journalId"))
                    .put("state", state)
                    .put("lastSequence", lastSequence)
                    .put("updatedAt", System.currentTimeMillis()),
            )
        }
    }
}
