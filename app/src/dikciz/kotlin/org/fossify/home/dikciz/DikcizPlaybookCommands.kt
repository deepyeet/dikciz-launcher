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

    /**
     * Activated app state machines arming accessibility demand,
     * as (transitions-tier machines, content-tier machines). A
     * machine counts once, at the highest tier any of its
     * `accessibilityWindow` transitions needs; a match naming the
     * content-changed event type is the explicit content request.
     * Inactive, invalid or unreadable definitions arm nothing:
     * derivation would never consume their events. Disk work;
     * callers run it on worker threads via the demand coordinator.
     */
    internal fun accessibilityMachineDemand(
        context: Context,
    ): Pair<Int, Int> {
        if (!HomeConfigStore(context).hasSharedStorageAccess()) {
            return 0 to 0
        }
        val dir = directory(context, DikcizPlaybooks.KIND_MACHINE)
        if (!dir.isDirectory) return 0 to 0
        var transitions = 0
        var content = 0
        val files = dir.listFiles().orEmpty()
            .filter { it.name.endsWith(".json") }
            .sortedBy { it.name }
            .take(DikcizPlaybooks.MAXIMUM_DEFINITIONS)
        for (file in files) {
            val id = file.name.removeSuffix(".json")
            if (!DikcizPlaybooks.ID_PATTERN.matches(id)) continue
            val stored = runCatching {
                load(context, DikcizPlaybooks.KIND_MACHINE, id)
            }.getOrNull() ?: continue
            if (!stored.active) continue
            var tier: DikcizAccessibilityTier? = null
            for (transition in stored.definition.transitions) {
                val event = transition.event ?: continue
                val matchEventType = event.optJSONObject("match")
                    ?.opt("eventType") as? Number
                val needed = DikcizAccessibilityDemand.stateMachineTier(
                    event.optString("type"),
                    matchEventType?.toInt(),
                ) ?: continue
                if (needed == DikcizAccessibilityTier.Content) {
                    tier = needed
                    break
                }
                tier = needed
            }
            when (tier) {
                DikcizAccessibilityTier.Content -> content += 1
                DikcizAccessibilityTier.Transitions -> transitions += 1
                else -> Unit
            }
        }
        return transitions to content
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
                            !step.optBoolean("rolledBack") &&
                            step.optString("state") in setOf(
                                "verified", "completed_unverified",
                            ),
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
        if (kind == DikcizPlaybooks.KIND_MACHINE) {
            // A saved revision is inactive until re-activated, so
            // this usually disarms; either way demand follows.
            DikcizAccessibilityDemandCoordinator.syncAsync(context)
        }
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
        if (kind == DikcizPlaybooks.KIND_MACHINE) {
            DikcizAccessibilityDemandCoordinator.syncAsync(context)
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
        if (kind == DikcizPlaybooks.KIND_MACHINE) {
            DikcizAccessibilityDemandCoordinator.syncAsync(context)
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
            // B5: the device section is not grant-filtered by
            // sectionsFor; without the presence read it must not
            // become a screen/lock/charging oracle through a
            // definition's deviceState predicates.
            if (!actor.effective.isOwner &&
                !DikcizActorPipeline.allowsCommand(
                    actor, "presenceGet", JSONObject(),
                )
            ) {
                sections.put(
                    "device",
                    JSONObject().put("available", false)
                        .put("reason", "grant_required"),
                )
            }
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

        fun packageInstalled(packageName: String): Boolean? {
            // B5: package presence is a packageInfo read; without
            // that grant it is unknown, never an oracle through a
            // definition's packageInstalled/packageAbsent states.
            if (!actor.effective.isOwner &&
                !DikcizActorPipeline.allowsCommand(
                    actor, "packageInfo",
                    JSONObject().put("packageName", packageName),
                )
            ) {
                return null
            }
            return try {
                context.packageManager.getPackageInfo(packageName, 0)
                true
            } catch (_: PackageManager.NameNotFoundException) {
                false
            } catch (_: Exception) {
                null
            }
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
        // B7: substitute and revalidate every action and rollback
        // action before anything dispatches — including for the
        // owner, whose grant shortcut must not skip validation.
        // An input that widens a verb fails here, in dry-run and
        // pre-check, not after the forward action applied.
        for (transition in transitions) {
            transition.action?.let {
                DikcizPlaybooks.substitutedAction(
                    it, inputs, "transition ${transition.id}",
                )
            }
            transition.rollbackAction?.let {
                DikcizPlaybooks.substitutedAction(
                    it, inputs, "transition ${transition.id} rollback",
                )
            }
        }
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
                val substituted = DikcizPlaybooks.substitutedAction(
                    action, inputs, "transition ${transition.id}",
                )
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
        // B4: rollback reads only stored run data. The pinned
        // package (accessibility target scoping) is recorded now,
        // from the activated revision, never re-read from the
        // shared-storage definition at rollback time.
        .put(
            "package",
            stored.definition.packageName ?: JSONObject.NULL,
        )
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

    /**
     * Idempotency decision over stored runs (B1 seam): the newest
     * run for this actor + key decides — replay it when the digest
     * matches and it finished, conflict on a different digest,
     * busy while it is still running, null when no run claims the
     * key. Callers check before the execution lock as a fast path
     * and again inside it, so a same-key run that completes while
     * waiting for the lock is replayed, never duplicated.
     */
    internal fun idempotencyDecision(
        runs: JSONArray,
        actorKey: String,
        key: String,
        digest: String,
    ): JSONObject? {
        if (key.isEmpty()) return null
        for (index in runs.length() - 1 downTo 0) {
            val run = runs.optJSONObject(index) ?: continue
            if (run.optString("actorKey") != actorKey ||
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
            return run
        }
        return null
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
        val run = idempotencyDecision(
            runs, actor.policyKey, key,
            digestOf(request, stored.revision),
        ) ?: return null
        return runSummary(run).put("replayed", true)
            .put("id", stored.definition.id)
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
        // Pinned package for accessibility target scoping: the
        // activated definition's package during a run, the stored
        // run record's package during rollback (B4) — never a
        // definition re-read from shared storage.
        packageName: String?,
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
                packageName?.let {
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
        // B7: substitute and validate the action AND its rollback
        // before any dispatch. A rollback an input widens refuses
        // the step here, not after the forward action applied.
        // The validated rollback is stored on the step record up
        // front (rollback only replays verified/completed steps,
        // so storing before dispatch cannot roll back an action
        // that never ran).
        val substituted = try {
            val validated = DikcizPlaybooks.substitutedAction(
                action, inputs, "transition ${transition.id}",
            )
            transition.rollbackAction?.let { rollback ->
                stepRecord.put(
                    "rollbackAction",
                    DikcizPlaybooks.substitutedAction(
                        rollback, inputs,
                        "transition ${transition.id} rollback",
                    ),
                )
            }
            validated
        } catch (exception: DikcizAutomationRequestException) {
            return StepOutcome(
                "failed", false, 0, exception.code, exception.message,
            )
        }
        // B4: pin the from-state detect for rollback verification.
        definition.state(transition.from)?.detect?.let { fromDetect ->
            stepRecord.put("fromDetect", JSONObject(fromDetect.toString()))
        }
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
                    context, actor, definition.packageName, substituted,
                    detector, dispatch,
                ) { implicitRollback = it }
                if (!stepRecord.has("rollbackAction") ||
                    stepRecord.isNull("rollbackAction")
                ) {
                    // Authored rollback was validated and stored
                    // before dispatch (B7); only the implicit
                    // select-page rollback is captured here.
                    implicitRollback?.let {
                        stepRecord.put("rollbackAction", it)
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
        if (request.optBoolean("dryRun")) {
            // B5: an inactive definition is untrusted shared-storage
            // config; dry-running it reviews the document and the
            // caller's own grant denials, but must not probe live
            // device state through its detect predicates or gates.
            // Detection runs only for the owner-activated revision,
            // and then only through grant-filtered surfaces.
            val detection = if (stored.active) {
                detector.refresh()
                detector.detect(definition)
            } else {
                null
            }
            return JSONObject()
                .put("state", "dry_run")
                .put("id", definition.id)
                .put("revision", stored.revision)
                .put("active", stored.active)
                .put(
                    "detectedStates",
                    JSONArray(detection?.detected ?: emptyList<String>()),
                )
                .put(
                    "unverifiableStates",
                    JSONArray(
                        detection?.unverifiable ?: emptyList<String>(),
                    ),
                )
                .put(
                    "detectionSkipped",
                    if (stored.active) JSONObject.NULL else "inactive",
                )
                .put(
                    "gateBlock",
                    if (stored.active) {
                        gateBlock(context, playbookActor, definition)
                            ?: JSONObject.NULL
                    } else {
                        JSONObject.NULL
                    },
                )
                .put(
                    "plannedTransitions",
                    plannedTransitions(playbookActor, definition, inputs),
                )
                .put(
                    "inputs",
                    JSONArray(definition.inputs.map { it.name }),
                )
        }
        detector.refresh()
        val gate = gateBlock(context, playbookActor, definition)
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
            // B1: recheck idempotency inside the execution lock.
            // The pre-lock check is only a fast path; a concurrent
            // same-key run may have completed between it and lock
            // acquisition, and executing again would duplicate it.
            idempotentReplay(context, actor, request, stored)?.let {
                return it
            }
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
                // B6: expected state before goal. Overlapping
                // predicates resolve to the expected state; the
                // goal is reached only as the expected state, or
                // initially when entry does not also detect.
                val resolution = DikcizPlaybooks.resolveRunState(
                    definition, detection.detected, expected,
                )
                if (resolution.goalReached) {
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
                // No detected state = unknown: abort, never guess.
                val current = resolution.current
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
                    context, actor, run, detector, dispatch,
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
     * Rollback plan from stored run data only (B4): eligible steps
     * (verified/completed, not yet rolled back, with a recorded
     * rollback action) in reverse order, each carrying its pinned
     * from-state detect. The definition on shared storage is never
     * consulted — it may have been edited or replaced since the
     * run, and rollback authority comes from the previously
     * activated revision recorded in the run.
     */
    internal fun rollbackPlan(run: JSONObject): List<JSONObject> {
        val steps = run.optJSONArray("steps") ?: return emptyList()
        val plan = mutableListOf<JSONObject>()
        for (index in steps.length() - 1 downTo 0) {
            val step = steps.optJSONObject(index) ?: continue
            if (step.optString("state") !in setOf(
                    "verified", "completed_unverified",
                ) || step.optBoolean("rolledBack")
            ) {
                continue
            }
            val rollback = step.optJSONObject("rollbackAction")
                ?: continue
            plan += JSONObject()
                .put("index", step.optInt("index", index))
                .put("transitionId", step.optString("transitionId"))
                .put("from", step.optString("from"))
                .put("to", step.optString("to"))
                .put("rollbackAction", JSONObject(rollback.toString()))
                .put(
                    "fromDetect",
                    step.optJSONObject("fromDetect")?.let {
                        JSONObject(it.toString())
                    } ?: JSONObject.NULL,
                )
                .put(
                    "package",
                    run.optString("package").takeIf {
                        it.isNotEmpty() && !run.isNull("package")
                    } ?: JSONObject.NULL,
                )
        }
        return plan
    }

    /**
     * Execute recorded rollback actions in reverse. Shared by
     * playbookRollback and rollbackOnFailure. Mutates [run] step
     * records; caller persists. Stored run data only (B4): pinned
     * package and per-step from-state detect come from the run
     * record, never from a definition re-read at rollback time.
     * Legacy runs without pinned data roll back unverified and
     * unscoped rather than trusting current shared storage.
     */
    private fun rollbackSteps(
        context: Context,
        actor: DikcizActor,
        run: JSONObject,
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
                dispatchAction(
                    context, playbookActor,
                    run.optString("package").takeIf {
                        it.isNotEmpty() && !run.isNull("package")
                    },
                    rollback, detector, dispatch,
                ) { }
                // Verify against the pinned from-state detect
                // recorded with the step, where one exists and is
                // verifiable; otherwise report unverified rather
                // than claiming restoration.
                var verified: Boolean? = null
                val fromDetect = step.optJSONObject("fromDetect")
                    ?.takeIf {
                        runCatching {
                            DikcizPlaybooks.validateDetect(
                                it, "rollback",
                            )
                        }.isSuccess
                    }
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
        // B4: no definition load here at all. Rollback plan,
        // package scoping and verification detects come from the
        // stored run record only, so an edited, replaced or
        // deleted shared-storage definition cannot redirect it.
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
                                !step.optBoolean("rolledBack") &&
                                step.optString("state") in setOf(
                                    "verified", "completed_unverified",
                                ),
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
            // Detection surfaces from stored steps only (B4):
            // accessibility when a rollback action or pinned
            // from-detect needs it, semantic likewise.
            val storedSteps = run.optJSONArray("steps") ?: JSONArray()
            var needsAccessibility = false
            var needsSemantic = false
            for (index in 0 until storedSteps.length()) {
                val step = storedSteps.optJSONObject(index) ?: continue
                if (step.optJSONObject("rollbackAction")
                        ?.optString("type") == "accessibilityAction"
                ) {
                    needsAccessibility = true
                }
                when (step.optJSONObject("fromDetect")
                    ?.optString("kind")) {
                    "accessibilityNodePresent",
                    "accessibilityNodeAbsent",
                    -> needsAccessibility = true
                    "semanticNodePresent", "semanticNodeAbsent",
                    "launcherPage",
                    -> needsSemantic = true
                }
            }
            val detector = Detector(
                context, playbookActor, semantic,
                needsAccessibility, needsSemantic,
            )
            detector.refresh()
            val result = rollbackSteps(
                context, actor, run, detector, dispatch,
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

    internal data class MachineDerivation(
        val derivation: DikcizPlaybooks.Derivation,
        val journal: JSONObject,
        /** Events between the cursor and the retained journal were lost. */
        val historyGap: Boolean,
        val lostEvents: Long,
        /** journal_gap / journal_changed / revision_changed, or null. */
        val resetReason: String?,
        /**
         * An established cursor crossed a gap or journal change:
         * advance resets to entry at the journal head instead of
         * acting on a derivation that missed events (B3).
         */
        val resetRequired: Boolean,
    )

    private fun deriveMachine(
        context: Context,
        stored: Stored,
        detector: Detector?,
    ): MachineDerivation {
        val state = loadState(context)
        val marker = state.optJSONObject("machines")
            ?.optJSONObject(stored.definition.id)
        val journal = DikcizEventJournal.snapshotForPlaybooks(context)
        val journalId = journal.optString("journalId")
        val firstSequence = journal.optLong("firstSequence")
        val lastSequence = journal.optLong("lastSequence")
        val omitted = mutableListOf<Long>()
        val omittedRows = journal.optJSONArray("omittedSequences")
            ?: JSONArray()
        for (index in 0 until omittedRows.length()) {
            omitted += omittedRows.optLong(index)
        }
        val revisionMatches =
            marker?.optString("revision") == stored.revision
        val journalMatches =
            marker?.optString("journalId") == journalId
        var resetReason: String? = null
        var resetRequired = false
        var historyGap = false
        var lostEvents = 0L
        val startState: String
        val after: Long
        when {
            marker != null && revisionMatches && journalMatches -> {
                val cursor = marker.optLong("lastSequence")
                lostEvents = DikcizPlaybooks.journalGapLost(
                    cursor, firstSequence, lastSequence, omitted,
                )
                if (lostEvents > 0) {
                    // B3: retention pruning or payload omission
                    // removed events after the cursor. Derivation
                    // from the cursor state is unsound; report the
                    // gap and derive best-effort from entry over
                    // the retained journal for status, while
                    // advance resets instead of acting on it.
                    historyGap = true
                    resetReason = "journal_gap"
                    resetRequired = true
                    startState = stored.definition.entry
                    after = maxOf(0L, firstSequence - 1)
                } else {
                    startState = marker.optString("state")
                        .takeIf { stored.definition.state(it) != null }
                        ?: stored.definition.entry
                    after = cursor
                }
            }
            marker != null && revisionMatches && !journalMatches -> {
                historyGap = true
                resetReason = "journal_changed"
                resetRequired = true
                startState = stored.definition.entry
                after = 0L
            }
            marker != null && !revisionMatches -> {
                resetReason = "revision_changed"
                startState = stored.definition.entry
                after = 0L
            }
            else -> {
                // No established cursor: derivation replays the
                // retained journal from entry. A pruned head is
                // partial history, reported but not a reset.
                lostEvents = DikcizPlaybooks.journalGapLost(
                    0L, firstSequence, lastSequence, omitted,
                )
                historyGap = lostEvents > 0
                startState = stored.definition.entry
                after = 0L
            }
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
        // B2: guards are evaluated live through the caller's
        // grant-filtered detector, cached per transition.
        val guardCache = mutableMapOf<String, DikcizPlaybooks.Observation?>()
        val derivation = DikcizPlaybooks.derive(
            stored.definition, startState, after, events,
        ) { transition ->
            guardCache.getOrPut(transition.id) {
                val guard = transition.guard ?: return@getOrPut null
                val detect = if (guard.optString("kind") == "state") {
                    stored.definition
                        .state(guard.optString("state"))?.detect
                } else {
                    guard
                }
                if (detect == null || detector == null) {
                    DikcizPlaybooks.Observation(
                        holds = false,
                        verifiable = false,
                        observed = JSONObject(),
                        unavailableReason = "guard_unverifiable",
                    )
                } else {
                    detector.evaluate(detect)
                }
            }
        }
        return MachineDerivation(
            derivation, journal, historyGap, lostEvents,
            resetReason, resetRequired,
        )
    }

    private fun derivationFields(
        result: JSONObject,
        machine: MachineDerivation,
    ): JSONObject = result
        .put("historyGap", machine.historyGap)
        .put("lostEvents", machine.lostEvents)
        .put("resetReason", machine.resetReason ?: JSONObject.NULL)
        .put("resetRequired", machine.resetRequired)
        .put(
            "guardBlockedTransition",
            machine.derivation.guardBlocked?.id ?: JSONObject.NULL,
        )
        .put(
            "guardBlockedSequence",
            machine.derivation.guardBlockedSequence ?: JSONObject.NULL,
        )
        .put(
            "guardReason",
            machine.derivation.guardReason ?: JSONObject.NULL,
        )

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
        if (!stored.active) {
            // B5: an inactive definition is untrusted shared-storage
            // config. Status must not turn its event matchers and
            // detect predicates into a journal/device oracle for a
            // playbooks.read holder: no derivation, no live
            // detection until the owner activates the revision.
            return JSONObject()
                .put("id", stored.definition.id)
                .put("kind", DikcizPlaybooks.KIND_MACHINE)
                .put("package", stored.definition.packageName)
                .put("revision", stored.revision)
                .put("active", false)
                .put("state", JSONObject.NULL)
                .put("pendingTransition", JSONObject.NULL)
                .put("pendingTo", JSONObject.NULL)
                .put("pendingSequence", JSONObject.NULL)
                .put("appliedEventCount", 0)
                .put("lastSequence", JSONObject.NULL)
                .put("journalId", JSONObject.NULL)
                .put("journalLastSequence", JSONObject.NULL)
                .put("detectedStates", JSONArray())
                .put("unverifiableStates", JSONArray())
                .put("derivationSkipped", "inactive")
                .put("detectionSkipped", "inactive")
        }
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
        val machine = deriveMachine(context, stored, detector)
        val derivation = machine.derivation
        val journal = machine.journal
        val detection = detector.detect(stored.definition)
        return derivationFields(
            JSONObject()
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
            ),
            machine,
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
        val playbookActor = DikcizActor(
            DikcizActorKind.Playbook, definition.id, origin = actor,
        )
        if (request.optBoolean("dryRun")) {
            // B5: inactive dry-run reviews the document and the
            // caller's grant denials only — no journal derivation
            // or guard probing through untrusted config.
            val machine = if (stored.active) {
                val detector = Detector(
                    context, playbookActor, semantic,
                    needsAccessibility(definition),
                    needsSemantic(definition),
                )
                detector.refresh()
                deriveMachine(context, stored, detector)
            } else {
                null
            }
            val result = JSONObject()
                .put("state", "dry_run")
                .put("id", definition.id)
                .put("revision", stored.revision)
                .put("active", stored.active)
                .put(
                    "derivedState",
                    machine?.derivation?.state ?: JSONObject.NULL,
                )
                .put(
                    "pendingTransition",
                    machine?.derivation?.pending?.id ?: JSONObject.NULL,
                )
                .put(
                    "pendingTo",
                    machine?.derivation?.pending?.to ?: JSONObject.NULL,
                )
                .put(
                    "derivationSkipped",
                    if (stored.active) JSONObject.NULL else "inactive",
                )
                .put(
                    "plannedTransitions",
                    plannedTransitions(playbookActor, definition, inputs),
                )
            return if (machine != null) {
                derivationFields(result, machine)
            } else {
                result
            }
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
            // B1: recheck idempotency inside the execution lock; a
            // concurrent same-key advance may have completed since
            // the pre-lock check.
            idempotentReplay(context, actor, request, stored)?.let {
                return it
            }
            // Derive under the execution lock: a derivation
            // computed before another advance finished could
            // re-execute an already-consumed pending transition.
            // Guards evaluate through this detector (B2).
            val detector = Detector(
                context, playbookActor, semantic,
                needsAccessibility(definition),
                needsSemantic(definition),
            )
            detector.refresh()
            val machine = deriveMachine(context, stored, detector)
            val derivation = machine.derivation
            val journal = machine.journal
            if (machine.resetRequired) {
                // B3: the cursor crossed lost events (or a journal
                // change). Reset to entry at the journal head and
                // report; never execute a pending transition
                // derived past a gap. The reset is recorded so an
                // idempotency-key replay returns it instead of
                // proceeding on the next call.
                persistMarker(
                    context, stored, journal, definition.entry,
                    journal.optLong("lastSequence"),
                )
                val run = newRunRecord(
                    DikcizPlaybooks.KIND_MACHINE, stored, actor, request,
                )
                run.put("state", "history_gap_reset")
                    .put("error", "playbook_history_gap")
                    .put("finishedAt", System.currentTimeMillis())
                persistRun(context, run)
                return derivationFields(
                    runSummary(run)
                        .put("id", definition.id)
                        .put("derivedState", definition.entry)
                        .put("pendingTransition", JSONObject.NULL)
                        .put(
                            "message",
                            "journal history gap: derivation reset " +
                                "to entry; no transition executed",
                        ),
                    machine,
                )
            }
            if (derivation.guardBlocked != null) {
                // B2: a guard could not be evaluated. Persist only
                // passive progress before the blocked event; the
                // cursor never jumps it, and nothing executes.
                persistMarker(
                    context, stored, journal, derivation.state,
                    derivation.lastSequence,
                )
                val run = newRunRecord(
                    DikcizPlaybooks.KIND_MACHINE, stored, actor, request,
                )
                run.put("state", "guard_blocked")
                    .put("error", "playbook_guard_unverifiable")
                    .put("finishedAt", System.currentTimeMillis())
                persistRun(context, run)
                return derivationFields(
                    runSummary(run)
                        .put("id", definition.id)
                        .put("derivedState", derivation.state)
                        .put("pendingTransition", JSONObject.NULL)
                        .put(
                            "message",
                            "guard for transition " +
                                "${derivation.guardBlocked.id} is " +
                                "unverifiable (" +
                                (derivation.guardReason ?: "unknown") +
                                "); cursor not advanced past it",
                        ),
                    machine,
                )
            }
            val pending = derivation.pending
            if (pending == null) {
                // Idempotent no-op; persist the passive cursor so
                // later derivations start from here.
                persistMarker(
                    context, stored, journal,
                    derivation.state,
                    journal.optLong("lastSequence"),
                )
                return derivationFields(
                    JSONObject()
                        .put("state", "no_pending_transition")
                        .put("id", definition.id)
                        .put("derivedState", derivation.state)
                        .put("revision", stored.revision),
                    machine,
                )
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
                return derivationFields(
                    runSummary(run)
                        .put("id", definition.id)
                        .put("derivedState", derivation.state)
                        .put(
                            "pendingTransition", pending.id,
                        )
                        .put(
                            "message",
                            outcome.message ?: JSONObject.NULL,
                        ),
                    machine,
                )
            }
            // Move past the pending event, then re-derive passive
            // transitions from the remaining journal.
            persistMarker(
                context, stored, journal, pending.to,
                derivation.pendingSequence ?: derivation.lastSequence,
            )
            detector.refresh()
            val afterMachine = deriveMachine(context, stored, detector)
            val after = afterMachine.derivation
            // The marker must pin the journal the post-advance
            // derivation actually read (afterMachine.journal), in
            // both branches — the pre-execution journal may be a
            // stale epoch/head by now.
            val marker = advanceMarker(afterMachine, definition.entry)
            if (afterMachine.resetRequired) {
                // Omitted/pruned events after the pending sequence:
                // reset rather than persist a cursor past a gap.
                persistMarker(
                    context, stored, marker.journal, marker.state,
                    marker.lastSequence,
                )
                return derivationFields(
                    runSummary(run)
                        .put("id", definition.id)
                        .put("derivedState", definition.entry)
                        .put("pendingTransition", JSONObject.NULL),
                    afterMachine,
                )
            }
            persistMarker(
                context, stored, marker.journal, marker.state,
                marker.lastSequence,
            )
            return derivationFields(
                runSummary(run)
                    .put("id", definition.id)
                    .put("derivedState", after.state)
                    .put(
                        "pendingTransition",
                        after.pending?.id ?: JSONObject.NULL,
                    ),
                afterMachine,
            )
        } finally {
            executionLock.unlock()
        }
    }

    internal data class AdvanceMarker(
        val journal: JSONObject,
        val state: String,
        val lastSequence: Long,
    )

    /**
     * Marker to persist after a successful advance, derived solely
     * from the post-advance re-derivation: its journal (epoch and
     * head) is the one pinned, never the pre-execution journal.
     * Reset pins entry at that journal's head; otherwise the
     * derived state, at the journal head only when no pending or
     * guard-blocked event would be jumped.
     */
    internal fun advanceMarker(
        afterMachine: MachineDerivation,
        entryState: String,
    ): AdvanceMarker {
        val after = afterMachine.derivation
        return if (afterMachine.resetRequired) {
            AdvanceMarker(
                afterMachine.journal, entryState,
                afterMachine.journal.optLong("lastSequence"),
            )
        } else {
            AdvanceMarker(
                afterMachine.journal, after.state,
                if (after.pending == null &&
                    after.guardBlocked == null
                ) {
                    afterMachine.journal.optLong("lastSequence")
                } else {
                    // Never jump a pending or guard-blocked event.
                    after.lastSequence
                },
            )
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
