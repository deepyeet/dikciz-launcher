package org.fossify.home.dikciz

import android.content.Context
import android.system.ErrnoException
import android.system.OsConstants
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

/**
 * One phone-only Root gate in its own private file
 * (`filesDir/control/root-gate.json`) (D29-9, plan 4.7).
 *
 * Deliberately NOT an entry in [DikcizPrivileged.FEATURES] and NOT a
 * `privilegedUpdate` patch key: keeping it in its own file avoids the
 * legacy alias trap (V-23) and ensures 0.117 neither corrupts
 * `privileged.json` nor deletes this file on downgrade/upgrade (V-13).
 *
 * Four phases:
 * - [Phase.NeverOn]: no file, or a clean Check found no root.
 * - [Phase.On]: owner tapped Turn on and `su -c id` returned uid 0.
 *   Carries a millisecond epoch and reaffirmed holder set.
 * - [Phase.OffUnchecked]: was on, was reset, or a probe did not finish
 *   cleanly. Magisk may still allow Frecency's uid, so scoped app-uid
 *   shells are refused until Check reports clean no-root.
 * - [Phase.Damaged]: file exists on disk but cannot be parsed strictly.
 *   Everything fails closed until a direct owner-UI [reset] writes
 *   [Phase.OffUnchecked].
 */
internal object DikcizRootGate {
    enum class Phase(val persistedValue: String) {
        NeverOn("never_on"),
        On("on"),
        OffUnchecked("off_unchecked"),
        Damaged("damaged"),
    }

    data class State(
        val phase: Phase,
        val epoch: Long = 0,
        val reaffirmed: Set<String> = emptySet(),
    )

    internal enum class ProbeOutcome {
        RootGranted,
        CleanNoRoot,
        Unclear,
    }

    const val ERROR_DISABLED = "root_gate_disabled"
    const val ERROR_SUSPENDED = "root_gate_suspended"
    const val ERROR_CORRUPT = "root_gate_corrupt"
    const val ERROR_APP_SHELL_REFUSED = "root_gate_shell_refused"
    const val ERROR_COMMAND_REFUSED = "root_command_refused"

    const val MAXIMUM_TIMEOUT_MILLISECONDS =
        DikcizShizukuClient.MAXIMUM_TIMEOUT_MILLISECONDS
    const val MAXIMUM_OUTPUT_BYTES =
        DikcizShizukuClient.MAXIMUM_OUTPUT_BYTES
    const val MAXIMUM_REAFFIRMED = DikcizPrivileged.MAXIMUM_REAFFIRMED
    const val MAXIMUM_DOCUMENT_BYTES = 64 * 1024
    const val DEFAULT_PROBE_TIMEOUT_MILLISECONDS = 15_000L

    private const val FILE_NAME = "root-gate.json"
    private const val VERSION = 1
    private const val PROBE_COMMAND = "id"
    private const val PROBE_MAX_OUTPUT_BYTES = 4_096
    private const val PROBE_READER_JOIN_MILLISECONDS = 1_000L
    private const val PROBE_TERMINATION_WAIT_MILLISECONDS = 500L
    private const val SETTINGS_LOCATION = "Frecency Settings, Root access"

    private val UID_ZERO_PATTERN = Regex("""(^|\s)uid=0(\D|$)""")
    private val UNCLEAR_OUTPUT_HINTS = listOf(
        "cannot execute",
        "timeout",
        "timed out",
        "daemon",
        "interrupted",
        "broken pipe",
        "connection",
        "busy",
        "resource temporarily unavailable",
    )
    private val EXPLICIT_DENIAL_PATTERNS = listOf(
        "permission denied",
        "access denied",
        "root denied",
        "su denied",
        "request denied",
        "denied by",
        "not allowed",
        "user denied",
        "rejected",
    )
    private const val EXIT_CODE_PERMISSION_DENIED = 13
    private const val EXIT_CODE_GENERIC_ERROR = 1
    private val ROOT_SHELL_COMMANDS = setOf(
        DikcizAutomationControlPlane.TYPE_SHELL,
        DikcizShellStreams.TYPE_START,
        DikcizShellSessions.TYPE_START,
    )
    private val FORCE_STOP_GRANTS = setOf(
        "command.appAction",
        "command.appAction.action.forceStop",
    )

    private val lock = Any()

    // Application context only (attach() normalises); no leak.
    @android.annotation.SuppressLint("StaticFieldLeak")
    @Volatile
    private var attachedContext: Context? = null

    @Volatile
    private var testFilesDir: File? = null

    @Volatile
    private var cached: State? = null

    @Volatile
    private var cachedRootProbe: Boolean? = null

    private var transitionGeneration: Long = 0L

    /** Test seam: process starter for `turnOn`/`check` probes (production uses site 1). */
    @Volatile
    internal var probeStarter: ProcessStarter =
        DikcizPrivilegedShell.defaultProcessStarter

    @Volatile
    internal var probeTimeoutMilliseconds: Long =
        DEFAULT_PROBE_TIMEOUT_MILLISECONDS

    @Volatile
    internal var clock: () -> Long = System::currentTimeMillis

    @Volatile
    internal var writeFileForTest: ((File, ByteArray) -> Unit)? = null

    /** A turn-off or reset that changed memory but not the saved file. */
    enum class UnsavedChange { TurnOff, Reset }

    /** Set until a later save succeeds, so the page keeps warning. */
    @Volatile
    internal var unsavedChange: UnsavedChange? = null
        private set

    fun attach(context: Context) {
        attachedContext = context.applicationContext ?: context
        synchronized(lock) {
            if (cached == null) loadLocked()
        }
    }

    internal fun attachFilesDirForTest(filesDir: File) {
        synchronized(lock) {
            testFilesDir = filesDir
            cached = null
            cachedRootProbe = null
            unsavedChange = null
            loadLocked()
        }
    }

    private fun file(): File? =
        testFilesDir?.let { File(it, "control/$FILE_NAME") }
            ?: attachedContext?.let { File(it.filesDir, "control/$FILE_NAME") }

    fun state(): State = synchronized(lock) {
        loadOrCachedLocked()
    }

    fun isGateOn(): Boolean = state().phase == Phase.On

    private fun loadOrCachedLocked(): State {
        cached?.let { return it }
        loadLocked()
        return cached ?: State(Phase.NeverOn)
    }

    // detekt: parse fallback, fail-closed - any read/parse failure yields Phase.Damaged so every root and scoped app shell is refused until owner reset
    @Suppress("TooGenericExceptionCaught")
    private fun loadLocked() {
        val target = file() ?: run {
            cached = State(Phase.NeverOn)
            return
        }
        if (!DikcizAtomicFiles.exists(target)) {
            cached = State(Phase.NeverOn)
            return
        }
        try {
            val bytes = DikcizAtomicFiles.readBounded(target, MAXIMUM_DOCUMENT_BYTES)
            cached = parse(JSONObject(String(bytes, StandardCharsets.UTF_8)))
            // detekt: parse fallback, fail-closed - unreadable or invalid file transitions to Damaged
        } catch (_: Exception) {
            cached = State(Phase.Damaged)
            cachedRootProbe = null
        }
    }

    internal fun parse(document: JSONObject): State {
        val allowed = setOf("version", "phase", "epoch", "reaffirmedHolders")
        if (document.keys().asSequence().any { it !in allowed }) {
            throw IllegalStateException("unknown root gate key")
        }
        if (document.opt("version") != VERSION) {
            throw IllegalStateException("unsupported root gate version")
        }
        val phaseRaw = document.opt("phase") as? String
            ?: throw IllegalStateException("missing root gate phase")
        val phase = when (phaseRaw) {
            Phase.NeverOn.persistedValue -> Phase.NeverOn
            Phase.On.persistedValue -> Phase.On
            Phase.OffUnchecked.persistedValue -> Phase.OffUnchecked
            else -> throw IllegalStateException("unknown root gate phase")
        }
        val epoch = if (document.has("epoch")) {
            val rawEpoch = document.opt("epoch")
            if (rawEpoch !is Int && rawEpoch !is Long) {
                throw IllegalStateException("invalid root gate epoch")
            }
            (rawEpoch as Number).toLong()
        } else {
            0L
        }
        if (epoch < 0L || (phase == Phase.On && epoch <= 0L)) {
            throw IllegalStateException("invalid root gate epoch value")
        }
        val reaffirmed = if (document.has("reaffirmedHolders")) {
            val array = document.optJSONArray("reaffirmedHolders")
                ?: throw IllegalStateException("invalid reaffirmedHolders")
            if (array.length() > MAXIMUM_REAFFIRMED) {
                throw IllegalStateException("reaffirmedHolders exceeds limit")
            }
            buildSet {
                for (index in 0 until array.length()) {
                    val value = array.opt(index) as? String
                        ?: throw IllegalStateException("non-string holder")
                    if (value.isBlank() || value.length > 160 ||
                        value.any(Char::isISOControl)
                    ) {
                        throw IllegalStateException("invalid holder id")
                    }
                    add(value)
                }
            }
        } else {
            emptySet()
        }
        return State(
            phase = phase,
            epoch = if (phase == Phase.On) epoch else 0L,
            reaffirmed = if (phase == Phase.On) reaffirmed else emptySet(),
        )
    }

    internal fun toDocument(state: State): JSONObject {
        require(state.phase != Phase.Damaged) { "cannot persist Damaged state" }
        return JSONObject()
            .put("version", VERSION)
            .put("phase", state.phase.persistedValue)
            .put("epoch", if (state.phase == Phase.On) state.epoch else 0L)
            .put(
                "reaffirmedHolders",
                JSONArray(
                    if (state.phase == Phase.On) {
                        state.reaffirmed.sorted()
                    } else {
                        emptyList()
                    },
                ),
            )
    }

    private fun saveLocked(state: State) {
        val target = file() ?: return
        val bytes = toDocument(state).toString().toByteArray(StandardCharsets.UTF_8)
        require(bytes.size <= MAXIMUM_DOCUMENT_BYTES) {
            "root gate document too large"
        }
        val writer = writeFileForTest
        if (writer != null) {
            writer(target, bytes)
        } else {
            DikcizAtomicFiles.write(target, bytes)
        }
        unsavedChange = null
    }

    // ---- authorization (4.7.2) -----------------------------------

    fun requireRoot(actor: DikcizActor?) {
        val current = state()
        if (current.phase == Phase.Damaged) throw corruptError()
        if (current.phase != Phase.On) throw disabledError()
        if (actor == null) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "Root access requires an actor",
            )
        }
        requireNotSuspended(actor, current)
    }

    fun requireAppShell(actor: DikcizActor?, holdsRootGrant: Boolean) {
        val isOwnerCaller = actor != null &&
            actor.effective.isOwner &&
            actor.lineage.all {
                it.isOwner || it.kind == DikcizActorKind.Job
            }
        if (isOwnerCaller) return
        val current = state()
        when (current.phase) {
            Phase.Damaged -> throw corruptError()
            Phase.NeverOn -> Unit
            Phase.OffUnchecked -> throw DikcizAutomationRequestException(
                ERROR_APP_SHELL_REFUSED,
                "App-level shell is refused for scoped tokens while Root is off and unchecked, because Magisk may still allow Frecency; run Check in $SETTINGS_LOCATION",
            )
            Phase.On -> {
                if (actor == null) {
                    throw DikcizAutomationRequestException(
                        DikcizActorPipeline.ERROR_DENIED,
                        "App-level shell requires an actor",
                    )
                }
                if (!holdsRootGrant) {
                    throw DikcizAutomationRequestException(
                        ERROR_APP_SHELL_REFUSED,
                        "While Root is on, app-level shell requires root authority for the same command",
                    )
                }
                requireNotSuspended(actor, current)
            }
        }
    }

    fun requireCommandAllowed(command: String) {
        DikcizShizukuClient.refusedReason(command)?.let { reason ->
            throw DikcizAutomationRequestException(
                ERROR_COMMAND_REFUSED,
                reason.replace("the Shizuku route", "privileged root shell"),
            )
        }
    }

    fun holdsRootGrant(actor: DikcizActor?, type: String): Boolean {
        val effective = actor?.effective ?: return false
        if (effective.isOwner) return true
        val rootRequest = JSONObject()
            .put(DikcizAutomationControlPlane.KEY_ROOT, true)
        if (type == DikcizAutomationControlPlane.TYPE_SHELL) {
            rootRequest.put(
                DikcizAutomationControlPlane.KEY_BACKEND,
                DikcizAutomationControlPlane.BACKEND_ROOT,
            )
        }
        return DikcizActorPipeline.allowsCommand(actor, type, rootRequest)
    }

    fun allowsRoot(actor: DikcizActor?): Boolean = try {
        requireRoot(actor)
        true
        // detekt: boolean query adapter - refusal throws DikcizAutomationRequestException
    } catch (_: DikcizAutomationRequestException) {
        false
    }

    fun allowsAppShell(
        actor: DikcizActor?,
        holdsRootGrant: Boolean,
    ): Boolean = try {
        requireAppShell(actor, holdsRootGrant)
        true
        // detekt: boolean query adapter - refusal throws DikcizAutomationRequestException
    } catch (_: DikcizAutomationRequestException) {
        false
    }

    /**
     * App-menu / availability check (4.7.2, I-10): never starts `su`
     * while Root is off; while Root is on, uses a per-process cached
     * probe result.
     */
    fun isRootAvailableCached(shell: DikcizPrivilegedShell): Boolean {
        if (state().phase != Phase.On) return false
        cachedRootProbe?.let { return it }
        val available = shell.isRootAvailable()
        if (state().phase == Phase.On) {
            cachedRootProbe = available
        }
        return available
    }

    internal fun rootRelevantGrants(): Set<String> =
        DikcizRemoteCapabilities.entries
            .filter {
                it.command in ROOT_SHELL_COMMANDS ||
                    it.id in FORCE_STOP_GRANTS
            }
            .map { it.id }
            .toSet()

    internal fun suspendedHoldersFrom(
        holders: List<DikcizRemoteAccessAuth.Companion.Holder>,
    ): List<String> {
        val current = state()
        if (current.phase != Phase.On) return emptyList()
        return DikcizDormancy.suspendedHolderIds(
            holders.map { holder ->
                DikcizDormancy.HolderRef(
                    holder.id,
                    holder.createdAt,
                    holder.ancestors.map { it.id to it.createdAt },
                )
            },
            current.epoch,
            current.reaffirmed,
        )
    }

    fun suspendedHolders(context: Context): List<String> {
        if (state().phase != Phase.On) return emptyList()
        return suspendedHoldersFrom(
            DikcizRemoteAccessAuth.holdersOf(context, rootRelevantGrants()),
        )
    }

    // ---- phone-only state transitions (4.7.1) --------------------

    fun turnOn(actor: DikcizActor): State {
        requireDirectOwnerUi(actor)
        val gen: Long
        val wasOn: Boolean
        synchronized(lock) {
            val current = loadOrCachedLocked()
            if (current.phase == Phase.Damaged) throw corruptError()
            wasOn = current.phase == Phase.On
            // Write OffUnchecked BEFORE probing: if Frecency dies after
            // Magisk approves the prompt, state must not read NeverOn.
            val unchecked = State(Phase.OffUnchecked)
            saveLocked(unchecked)
            cached = unchecked
            cachedRootProbe = null
            gen = ++transitionGeneration
        }
        val outcome = runProbe()
        val result = synchronized(lock) {
            if (transitionGeneration != gen) return@synchronized loadOrCachedLocked()
            val next = when (outcome) {
                ProbeOutcome.RootGranted -> {
                    cachedRootProbe = true
                    State(Phase.On, epoch = clock(), reaffirmed = emptySet())
                }
                ProbeOutcome.CleanNoRoot -> {
                    cachedRootProbe = false
                    State(Phase.NeverOn)
                }
                ProbeOutcome.Unclear -> {
                    cachedRootProbe = null
                    State(Phase.OffUnchecked)
                }
            }
            if (next != cached) {
                saveLocked(next)
                cached = next
            }
            next
        }
        if (result.phase == Phase.On) {
            stopForRootOn()
        } else if (wasOn) {
            stopAndPurgeForRootOff()
        }
        return result
    }

    // detekt: fail-closed turnOff - persist errors still switch in-memory state off and purge before rethrowing
    @Suppress("TooGenericExceptionCaught")
    fun turnOff(actor: DikcizActor): State {
        requireDirectOwnerUi(actor)
        var saveFailure: Exception? = null
        val next = synchronized(lock) {
            val current = loadOrCachedLocked()
            if (current.phase == Phase.Damaged) throw corruptError()
            val unchecked = State(Phase.OffUnchecked)
            cached = unchecked
            cachedRootProbe = null
            transitionGeneration++
            try {
                saveLocked(unchecked)
            } catch (exception: Exception) {
                saveFailure = exception
                unsavedChange = UnsavedChange.TurnOff
            }
            unchecked
        }
        stopAndPurgeForRootOff()
        saveFailure?.let { throw it }
        return next
    }

    fun check(actor: DikcizActor): State {
        requireDirectOwnerUi(actor)
        val before: State
        val gen: Long
        synchronized(lock) {
            before = loadOrCachedLocked()
            if (before.phase == Phase.Damaged) throw corruptError()
            gen = ++transitionGeneration
            if (before.phase == Phase.NeverOn) {
                // Write OffUnchecked before probing in case Magisk already
                // allows Frecency (e.g. cleared app data or pre-0.118 grant)
                // and the process dies mid-probe.
                val unchecked = State(Phase.OffUnchecked)
                saveLocked(unchecked)
                cached = unchecked
                cachedRootProbe = null
            }
        }
        val outcome = runProbe()
        var needsPurge = false
        val result = synchronized(lock) {
            if (transitionGeneration != gen) return@synchronized loadOrCachedLocked()
            val next = when (outcome) {
                ProbeOutcome.CleanNoRoot -> {
                    cachedRootProbe = false
                    needsPurge = before.phase == Phase.On
                    State(Phase.NeverOn)
                }
                ProbeOutcome.RootGranted -> {
                    cachedRootProbe = true
                    if (before.phase == Phase.On) before else State(Phase.OffUnchecked)
                }
                ProbeOutcome.Unclear -> {
                    cachedRootProbe = null
                    needsPurge = before.phase == Phase.On
                    State(Phase.OffUnchecked)
                }
            }
            if (next != cached) {
                saveLocked(next)
                cached = next
            }
            next
        }
        if (needsPurge) stopAndPurgeForRootOff()
        return result
    }

    fun reaffirm(actor: DikcizActor, tokenId: String): State {
        requireDirectOwnerUi(actor)
        val holder = if (tokenId.startsWith("token:")) tokenId else "token:$tokenId"
        if (!DikcizBridgeCommands.isHolderId(holder)) {
            DikcizNativeCommands.invalid("invalid holder id: $tokenId")
        }
        return synchronized(lock) {
            val current = loadOrCachedLocked()
            if (current.phase == Phase.Damaged) throw corruptError()
            if (current.phase != Phase.On) throw disabledError()
            if (holder !in current.reaffirmed &&
                current.reaffirmed.size >= MAXIMUM_REAFFIRMED
            ) {
                DikcizNativeCommands.invalid("too many reaffirmed root holders")
            }
            val next = current.copy(reaffirmed = current.reaffirmed + holder)
            if (next != current) {
                saveLocked(next)
                cached = next
                transitionGeneration++
            }
            next
        }
    }

    // detekt: fail-closed reset - persist errors still switch in-memory state off and purge before rethrowing
    @Suppress("TooGenericExceptionCaught")
    fun reset(actor: DikcizActor): State {
        requireDirectOwnerUi(actor)
        var saveFailure: Exception? = null
        val next = synchronized(lock) {
            val unchecked = State(Phase.OffUnchecked)
            cached = unchecked
            cachedRootProbe = null
            transitionGeneration++
            try {
                saveLocked(unchecked)
            } catch (exception: Exception) {
                saveFailure = exception
                unsavedChange = UnsavedChange.Reset
            }
            unchecked
        }
        stopAndPurgeForRootOff()
        saveFailure?.let { throw it }
        return next
    }

    // ---- probe execution & classification (8.3) ------------------

    // detekt: probe boundary - any unexpected failure during `su -c id` probe is classified fail-closed as Unclear (OffUnchecked)
    @Suppress("TooGenericExceptionCaught")
    private fun runProbe(): ProbeOutcome {
        val process = try {
            probeStarter.start(
                listOf(
                    DikcizPrivilegedShell.ROOT_SHELL_PATH,
                    DikcizPrivilegedShell.SHELL_COMMAND_ARGUMENT,
                    PROBE_COMMAND,
                ),
            )
        } catch (exception: IOException) {
            return classifyProbeStartError(exception)
            // detekt: fail-closed probe start - non-IOException yields OffUnchecked
        } catch (_: Exception) {
            return ProbeOutcome.Unclear
        }
        val output = ByteArrayOutputStream()
        var readFailed = false
        val reader = Thread(
            {
                try {
                    process.inputStream.use { stream ->
                        val buffer = ByteArray(1024)
                        while (true) {
                            val count = stream.read(buffer)
                            if (count < 0) break
                            val remaining = PROBE_MAX_OUTPUT_BYTES - output.size()
                            if (remaining > 0) {
                                output.write(buffer, 0, minOf(remaining, count))
                            }
                        }
                    }
                    // detekt: fail-closed probe reader - read failure marks outcome Unclear
                } catch (_: Exception) {
                    readFailed = true
                }
            },
            "dikciz-root-probe",
        ).apply { isDaemon = true }
        reader.start()
        val finished = try {
            process.waitFor(probeTimeoutMilliseconds, TimeUnit.MILLISECONDS)
            // detekt: fail-closed probe wait - interrupt restores flag, kills probe, returns Unclear
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            destroyProbeProcess(process)
            return ProbeOutcome.Unclear
            // detekt: fail-closed probe wait - unexpected error kills probe, returns Unclear
        } catch (_: Exception) {
            destroyProbeProcess(process)
            return ProbeOutcome.Unclear
        }
        if (!finished) {
            destroyProbeProcess(process)
            reader.join(PROBE_READER_JOIN_MILLISECONDS)
            if (reader.isAlive) reader.interrupt()
            return ProbeOutcome.Unclear
        }
        reader.join(PROBE_READER_JOIN_MILLISECONDS)
        if (reader.isAlive) {
            reader.interrupt()
            return ProbeOutcome.Unclear
        }
        if (readFailed) return ProbeOutcome.Unclear
        val exitCode = try {
            process.exitValue()
            // detekt: fail-closed probe exitValue - unavailable exit code returns Unclear
        } catch (_: Exception) {
            return ProbeOutcome.Unclear
        }
        return classifyProbeOutput(
            exitCode,
            String(output.toByteArray(), StandardCharsets.UTF_8),
        )
    }

    private fun destroyProbeProcess(process: Process) {
        runCatching { process.destroy() }
        val exited = runCatching {
            process.waitFor(PROBE_TERMINATION_WAIT_MILLISECONDS, TimeUnit.MILLISECONDS)
        }.getOrDefault(false)
        if (!exited) {
            runCatching { process.destroyForcibly() }
            runCatching {
                process.waitFor(PROBE_TERMINATION_WAIT_MILLISECONDS, TimeUnit.MILLISECONDS)
            }
        }
    }

    internal fun classifyProbeStartError(exception: IOException): ProbeOutcome {
        val chain = generateSequence<Throwable>(exception) { it.cause }.take(8)
        for (cause in chain) {
            if (cause is ErrnoException &&
                (cause.errno == OsConstants.ENOENT || cause.errno == OsConstants.EACCES)
            ) {
                return ProbeOutcome.CleanNoRoot
            }
            val message = cause.message.orEmpty().lowercase()
            if (message.contains("error=2,") ||
                message.contains("no such file or directory") ||
                message.contains("error=13,") ||
                message.contains("permission denied")
            ) {
                return ProbeOutcome.CleanNoRoot
            }
        }
        return ProbeOutcome.Unclear
    }

    internal fun classifyProbeOutput(exitCode: Int, output: String): ProbeOutcome {
        val trimmed = output.trim()
        val hasUidZero = UID_ZERO_PATTERN.containsMatchIn(trimmed) || trimmed == "0"
        if (exitCode == 0) {
            return if (hasUidZero) ProbeOutcome.RootGranted else ProbeOutcome.Unclear
        }
        if (hasUidZero) return ProbeOutcome.Unclear
        if (UNCLEAR_OUTPUT_HINTS.any { trimmed.contains(it, ignoreCase = true) }) {
            return ProbeOutcome.Unclear
        }
        // D29-9 (B4): only exit 13 (EACCES) or exit 1 with explicit denial text
        // counts as CleanNoRoot (NeverOn). Exits 126/127, empty exit 1,
        // "Cannot execute", signals, and other outputs fail closed as Unclear.
        if (exitCode == EXIT_CODE_PERMISSION_DENIED) {
            return ProbeOutcome.CleanNoRoot
        }
        if (exitCode == EXIT_CODE_GENERIC_ERROR &&
            EXPLICIT_DENIAL_PATTERNS.any { trimmed.contains(it, ignoreCase = true) }
        ) {
            return ProbeOutcome.CleanNoRoot
        }
        return ProbeOutcome.Unclear
    }

    // ---- helpers -------------------------------------------------

    private fun stopAndPurgeForRootOff() {
        DikcizPrivilegedShell.stopForRootOff()
        DikcizShellStreams.stopForRootOff()
        DikcizShellSessions.stopAndPurgeForRootOff()
        DikcizCommandJobs.purgeForRootOff(attachedContext)
    }

    private fun stopForRootOn() {
        DikcizPrivilegedShell.stopForRootOn()
        DikcizShellStreams.stopForRootOn()
        DikcizCommandJobs.cancelScopedAppForRootOn()
    }

    private fun requireDirectOwnerUi(actor: DikcizActor) {
        if (actor.kind != DikcizActorKind.OwnerUi || actor.origin != null) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "Root access control is phone-only (direct owner UI); tokens, jobs and wrapped actors " +
                    "cannot change it; open $SETTINGS_LOCATION",
            )
        }
    }

    private fun requireNotSuspended(actor: DikcizActor, current: State) {
        for (member in actor.lineage) {
            if (DikcizDormancy.memberSuspended(
                    member, current.epoch, current.reaffirmed, attachedContext,
                )
            ) {
                throw DikcizAutomationRequestException(
                    ERROR_SUSPENDED,
                    "This grant predates Root enablement and is suspended until the owner reaffirms the holder on the phone in $SETTINGS_LOCATION",
                )
            }
        }
    }

    internal fun disabledError(): DikcizAutomationRequestException =
        DikcizAutomationRequestException(
            ERROR_DISABLED,
            "Root access is off; the owner turns it on on the phone in $SETTINGS_LOCATION",
        )

    internal fun appShellRefusedError(): DikcizAutomationRequestException =
        DikcizAutomationRequestException(
            ERROR_APP_SHELL_REFUSED,
            "App-level shell is refused for scoped tokens while Root is off and unchecked, because Magisk may still allow Frecency; run Check in $SETTINGS_LOCATION",
        )

    internal fun corruptError(): DikcizAutomationRequestException =
        DikcizAutomationRequestException(
            ERROR_CORRUPT,
            "Root access state is damaged and fails closed; reset it on the phone in $SETTINGS_LOCATION",
        )

    internal fun resetForTest(
        state: State = State(Phase.NeverOn),
        clearFilesDir: Boolean = true,
    ) {
        synchronized(lock) {
            if (clearFilesDir) {
                attachedContext = null
                testFilesDir = null
            }
            cached = state
            cachedRootProbe = null
            unsavedChange = null
            transitionGeneration = 0L
            probeStarter = DikcizPrivilegedShell.defaultProcessStarter
            probeTimeoutMilliseconds = DEFAULT_PROBE_TIMEOUT_MILLISECONDS
            clock = System::currentTimeMillis
            writeFileForTest = null
        }
    }
}
