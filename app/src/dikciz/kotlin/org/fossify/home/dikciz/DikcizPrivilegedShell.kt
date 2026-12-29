package org.fossify.home.dikciz

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONObject

/** Process-start seam for both shell runners and Root gate probes (D29-9, I-10). */
internal fun interface ProcessStarter {
    fun start(argv: List<String>): Process
}

internal data class DikcizShellResult(
    val exitCode: Int,
    val output: String,
    val isOutputTruncated: Boolean,
)

/**
 * Execution context for one-shot shell commands tracked against Root gate
 * transitions (D29-9 review B1).
 */
internal data class DikcizShellExecutionContext(
    val actor: DikcizActor? = null,
    val commandType: String = DikcizAutomationControlPlane.TYPE_SHELL,
    val gateCheck: (() -> Unit)? = null,
    val wrapRootGroup: Boolean = true,
)

/**
 * Process-start site 1 (D29-9): every root invocation checks [rootAllowed]
 * right before starting `su`, wraps user root commands in a tracked `setsid`
 * process group, re-checks the gate after start and in wait slices, and kills
 * the process group while discarding output on any gate refusal or turn-off.
 * No default argument may allow root.
 */
internal class DikcizPrivilegedShell(
    private val rootAllowed: () -> Boolean = { false },
    private val starter: ProcessStarter = defaultProcessStarter,
) {
    fun isRootAvailable(): Boolean {
        if (!rootAllowed()) return false
        val probe = try {
            run(
                ROOT_SHELL_PROBE_COMMAND,
                useRoot = true,
                timeoutMilliseconds = ROOT_PROBE_TIMEOUT_MILLISECONDS,
                executionContext = DikcizShellExecutionContext(wrapRootGroup = false),
            )
            // detekt: availability probe maps gate refusal to unavailable=false
        } catch (_: DikcizAutomationRequestException) {
            return false
            // detekt: availability probe maps missing/unexecutable su to unavailable=false
        } catch (_: IOException) {
            return false
            // detekt: availability probe maps security refusal to unavailable=false
        } catch (_: SecurityException) {
            return false
        }
        return probe.exitCode == SHELL_EXIT_CODE_SUCCESS && probe.output.trim() == ROOT_SHELL_USER_ID
    }

    fun rootUnavailable(): DikcizAutomationRequestException {
        return DikcizAutomationRequestException(
            DikcizAutomationControlPlane.ERROR_ROOT_UNAVAILABLE,
            MESSAGE_ROOT_SHELL_UNAVAILABLE,
        )
    }

    @Suppress("LongParameterList")
    fun run(
        command: String,
        useRoot: Boolean,
        timeoutMilliseconds: Long = DEFAULT_SHELL_TIMEOUT_MILLISECONDS,
        maxOutputBytes: Int = DEFAULT_SHELL_OUTPUT_BYTES,
        onOutputChunk: ((ByteArray, Int) -> Unit)? = null,
        shellPathOverride: String? = null,
        executionContext: DikcizShellExecutionContext = DikcizShellExecutionContext(),
    ): DikcizShellResult {
        val shellPath = shellPathOverride
            ?: if (useRoot) ROOT_SHELL_PATH else ANDROID_SHELL_PATH
        val isRoot = useRoot || isRootShellPath(shellPath)
        val route = if (isRoot) DikcizShellRoute.Root else DikcizShellRoute.App
        val effectiveGateCheck: () -> Unit = {
            if (isRoot && !rootAllowed()) {
                throw DikcizRootGate.disabledError()
            }
            executionContext.gateCheck?.invoke()
        }
        effectiveGateCheck()

        val active = ActiveOneShot(
            route = route,
            actor = executionContext.actor,
            killStarter = starter,
            gateCheck = effectiveGateCheck,
        )
        activeOneShots[active.id] = active
        val wrapGroup = isRoot && executionContext.wrapRootGroup
        var jobId: String? = null
        try {
            val argv = buildArgv(shellPath, command, wrapGroup)
            val process = starter.start(argv)
            active.process = process
            // Close TOCTOU window between pre-check and process start (B1).
            enforceActiveGateOrKill(active)
            // T3-3 (B14) + D29-9 (B1): jobCancel terminates the full tracked
            // root process group (killOwnRootGroup), not only the `su` client.
            jobId = DikcizCommandJobs.registerCurrentProcess {
                active.terminate()
            }
            val outputSink = onOutputChunk
                ?: DikcizCommandJobs.currentOutputSink()
            return runProcess(
                active = active,
                process = process,
                timeoutMilliseconds = timeoutMilliseconds,
                maxOutputBytes = maxOutputBytes,
                onOutputChunk = outputSink,
                parseRootHandshake = wrapGroup,
            )
        } finally {
            activeOneShots.remove(active.id, active)
            jobId?.let(DikcizCommandJobs::unregisterActiveProcess)
            if (isRoot) {
                val group = active.processGroup.get()
                if (group > 1) unregisterOwnRootGroup(group)
            }
        }
    }

    /** Clean-up kill of a root process group Frecency itself started (4.7.3). */
    fun killOwnRootGroup(groupId: Int) {
        Companion.killOwnRootGroup(groupId, starter)
    }

    private fun buildArgv(
        shellPath: String,
        command: String,
        wrapGroup: Boolean,
    ): List<String> {
        if (!wrapGroup) return listOf(shellPath, SHELL_COMMAND_ARGUMENT, command)
        val inner = listOf(
            "/system/bin/setsid",
            "-w",
            ANDROID_SHELL_PATH,
            SHELL_COMMAND_ARGUMENT,
            ONE_SHOT_GROUP_WRAPPER,
            "dikciz-shell",
            command,
        )
        return listOf(
            shellPath,
            SHELL_COMMAND_ARGUMENT,
            inner.joinToString(" ", transform = ::quoteArgument),
        )
    }

    private fun enforceActiveGateOrKill(active: ActiveOneShot) {
        active.refusal.get()?.let { refusal ->
            active.terminate()
            throw refusal
        }
        try {
            active.gateCheck()
        } catch (refusal: DikcizAutomationRequestException) {
            active.refusal.compareAndSet(null, refusal)
            active.terminate()
            throw refusal
        }
    }

    @Suppress("LongParameterList")
    private fun runProcess(
        active: ActiveOneShot,
        process: Process,
        timeoutMilliseconds: Long,
        maxOutputBytes: Int,
        onOutputChunk: ((ByteArray, Int) -> Unit)?,
        parseRootHandshake: Boolean,
    ): DikcizShellResult {
        val outputCollector = ShellOutputCollector(maxOutputBytes)
        val reader = Thread(
            {
                collectShellOutput(
                    input = process.inputStream,
                    collector = outputCollector,
                    onOutputChunk = onOutputChunk,
                    parseRootHandshake = parseRootHandshake,
                    onGroupPid = active::onGroupPid,
                )
            },
            SHELL_OUTPUT_READER_THREAD_NAME,
        )
        reader.isDaemon = true
        reader.start()

        val deadlineNanos = System.nanoTime() +
            TimeUnit.MILLISECONDS.toNanos(timeoutMilliseconds.coerceAtLeast(1L))
        while (true) {
            try {
                enforceActiveGateOrKill(active)
            } catch (refusal: DikcizAutomationRequestException) {
                joinAndInterruptReader(reader)
                throw refusal
            }
            val remainingMs = TimeUnit.NANOSECONDS.toMillis(
                deadlineNanos - System.nanoTime(),
            )
            if (remainingMs <= 0L) {
                active.terminate()
                terminateShellProcess(process)
                joinAndInterruptReader(reader)
                throw DikcizAutomationRequestException(
                    DikcizAutomationControlPlane.ERROR_TIMEOUT,
                    MESSAGE_SHELL_TIMEOUT,
                )
            }
            val sliceMs = minOf(SLICE_WAIT_MILLISECONDS, remainingMs)
            if (process.waitFor(sliceMs, TimeUnit.MILLISECONDS)) {
                break
            }
        }
        // Final gate check before collecting/returning any output (B1).
        try {
            enforceActiveGateOrKill(active)
        } catch (refusal: DikcizAutomationRequestException) {
            joinAndInterruptReader(reader)
            throw refusal
        }
        awaitShellOutput(reader, outputCollector)
        enforceActiveGateOrKill(active)
        return DikcizShellResult(
            exitCode = process.exitValue(),
            output = outputCollector.text(),
            isOutputTruncated = outputCollector.isTruncated,
        )
    }

    private fun joinAndInterruptReader(reader: Thread) {
        reader.join(SHELL_OUTPUT_READER_JOIN_MILLISECONDS)
        if (reader.isAlive) reader.interrupt()
    }

    // detekt: collector boundary - any stream read failure is recorded as collector.failure for the caller to classify
    @Suppress("TooGenericExceptionCaught")
    private fun collectShellOutput(
        input: InputStream,
        collector: ShellOutputCollector,
        onOutputChunk: ((ByteArray, Int) -> Unit)? = null,
        parseRootHandshake: Boolean = false,
        onGroupPid: ((Int) -> Unit)? = null,
    ) {
        try {
            input.use { stream ->
                if (parseRootHandshake && onGroupPid != null) {
                    readHandshakeOrForward(stream, collector, onOutputChunk, onGroupPid)
                }
                val buffer = ByteArray(SHELL_OUTPUT_READ_BUFFER_BYTES)
                while (true) {
                    val bytesRead = stream.read(buffer)
                    if (bytesRead < NO_BYTES_READ) {
                        return
                    }
                    collector.append(buffer, bytesRead)
                    runCatching {
                        onOutputChunk?.invoke(buffer, bytesRead)
                    }
                }
            }
        } catch (exception: Exception) {
            collector.failure = exception
        }
    }

    private fun readHandshakeOrForward(
        stream: InputStream,
        collector: ShellOutputCollector,
        onOutputChunk: ((ByteArray, Int) -> Unit)?,
        onGroupPid: (Int) -> Unit,
    ) {
        val prefixBytes = ONE_SHOT_HANDSHAKE_PREFIX.toByteArray(StandardCharsets.UTF_8)
        val header = ByteArrayOutputStream(MAXIMUM_HANDSHAKE_BYTES)
        var matchedPrefix = true
        while (header.size() < MAXIMUM_HANDSHAKE_BYTES) {
            val next = stream.read()
            if (next < 0) break
            header.write(next)
            val currentSize = header.size()
            if (currentSize <= prefixBytes.size &&
                next.toByte() != prefixBytes[currentSize - 1]
            ) {
                matchedPrefix = false
                break
            }
            if (next == NEWLINE_BYTE) break
        }
        val bytes = header.toByteArray()
        if (bytes.isEmpty()) return
        if (matchedPrefix) {
            val line = String(bytes, StandardCharsets.UTF_8).trimEnd('\r', '\n')
            val pid = line.takeIf { it.startsWith(ONE_SHOT_HANDSHAKE_PREFIX) }
                ?.removePrefix(ONE_SHOT_HANDSHAKE_PREFIX)
                ?.toIntOrNull()
            if (pid != null && pid > 1) {
                onGroupPid(pid)
                return
            }
        }
        collector.append(bytes, bytes.size)
        runCatching { onOutputChunk?.invoke(bytes, bytes.size) }
    }

    private fun terminateShellProcess(process: Process) {
        process.destroy()
        if (process.waitFor(SHELL_COMMAND_TERMINATION_WAIT_MILLISECONDS, TimeUnit.MILLISECONDS)) {
            return
        }
        process.destroyForcibly()
        process.waitFor(SHELL_COMMAND_TERMINATION_WAIT_MILLISECONDS, TimeUnit.MILLISECONDS)
    }

    private fun awaitShellOutput(reader: Thread, collector: ShellOutputCollector) {
        reader.join(SHELL_OUTPUT_READER_JOIN_MILLISECONDS)
        if (reader.isAlive) {
            reader.interrupt()
            throw shellFailure(MESSAGE_SHELL_OUTPUT_TIMEOUT)
        }
        collector.failure?.let { exception ->
            throw shellFailure(exception.message ?: MESSAGE_SHELL_OUTPUT_FAILED)
        }
    }

    private fun shellFailure(message: String): DikcizAutomationRequestException {
        return DikcizAutomationRequestException(
            DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED,
            message,
        )
    }

    private class ActiveOneShot(
        val route: DikcizShellRoute,
        val actor: DikcizActor?,
        val killStarter: ProcessStarter,
        val gateCheck: () -> Unit,
    ) {
        val id: String = UUID.randomUUID().toString()
        val startedByScoped: Boolean = actor != null && !(
            actor.effective.isOwner &&
                actor.lineage.all { it.isOwner || it.kind == DikcizActorKind.Job }
            )
        @Volatile var process: Process? = null
        val processGroup = AtomicInteger(0)
        val refusal = AtomicReference<DikcizAutomationRequestException?>()
        val cancelled = AtomicBoolean(false)
        val killed = AtomicBoolean(false)

        fun onGroupPid(pid: Int) {
            processGroup.set(pid)
            registerOwnRootGroup(pid)
            if (cancelled.get() || refusal.get() != null) {
                terminate()
            }
        }

        fun terminate() {
            cancelled.set(true)
            val group = processGroup.get()
            if (route == DikcizShellRoute.Root && group > 1 && killed.compareAndSet(false, true)) {
                runCatching { killOwnRootGroup(group, killStarter) }
            }
            process?.let { proc ->
                runCatching { proc.outputStream.close() }
                runCatching { proc.destroy() }
                if (proc.isAlive) runCatching { proc.destroyForcibly() }
            }
        }
    }

    private class ShellOutputCollector(private val maxOutputBytes: Int) {
        private val output = ByteArrayOutputStream()

        @Volatile
        var failure: Exception? = null

        @Volatile
        var isTruncated = false

        fun append(buffer: ByteArray, bytesRead: Int) {
            val remainingBytes = maxOutputBytes - output.size()
            val bytesToWrite = minOf(remainingBytes.coerceAtLeast(NO_BYTES_READ), bytesRead)
            if (bytesToWrite > NO_BYTES_READ) {
                output.write(buffer, NO_BYTES_READ, bytesToWrite)
            }
            if (bytesToWrite < bytesRead) {
                isTruncated = true
            }
        }

        fun text(): String = String(output.toByteArray(), StandardCharsets.UTF_8)
    }

    companion object {
        const val ANDROID_SHELL_PATH = "/system/bin/sh"
        const val DEFAULT_SHELL_OUTPUT_BYTES = 64 * 1024
        const val MAXIMUM_SHELL_OUTPUT_BYTES = 1024 * 1024
        const val DEFAULT_SHELL_TIMEOUT_MILLISECONDS = 30_000L
        const val MAXIMUM_SHELL_TIMEOUT_MILLISECONDS = Int.MAX_VALUE
        const val KEY_MAX_OUTPUT_BYTES = "maxOutputBytes"
        private const val MINIMUM_OPTION_VALUE = 1
        private const val MESSAGE_INVALID_OPTIONS = "shell timeout and output size must be positive integers within the advertised limits"
        private const val ROOT_PROBE_TIMEOUT_MILLISECONDS = 5_000L
        private const val ROOT_GROUP_KILL_WAIT_MILLISECONDS = 1_000L
        private const val SLICE_WAIT_MILLISECONDS = 50L
        private const val MAXIMUM_HANDSHAKE_BYTES = 64
        private const val NEWLINE_BYTE = 10
        internal const val ONE_SHOT_HANDSHAKE_PREFIX = "DIKCIZ_SHELL_PID:"
        private const val ONE_SHOT_GROUP_WRAPPER =
            "printf 'DIKCIZ_SHELL_PID:%s\n' \"\$\$\"; exec 3<&0; " +
                "(cat >/dev/null; kill -KILL -- -\$\$) <&3 3<&- >/dev/null 2>&1 & " +
                "exec /system/bin/sh -c \"\$1\" 3<&- </dev/null"
        const val MESSAGE_ROOT_SHELL_UNAVAILABLE = "root shell is unavailable"
        const val MESSAGE_SHELL_OUTPUT_FAILED = "launcher shell output could not be read"
        const val MESSAGE_SHELL_OUTPUT_TIMEOUT = "launcher shell output did not finish in time"
        const val MESSAGE_SHELL_TIMEOUT = "launcher shell command timed out"
        const val NO_BYTES_READ = 0
        const val ROOT_SHELL_PATH = "su"
        const val ROOT_SHELL_PROBE_COMMAND = "id -u"
        const val ROOT_SHELL_USER_ID = "0"
        const val SHELL_COMMAND_ARGUMENT = "-c"
        const val SHELL_COMMAND_TERMINATION_WAIT_MILLISECONDS = 500L
        const val SHELL_EXIT_CODE_SUCCESS = 0
        const val SHELL_OUTPUT_READER_JOIN_MILLISECONDS = 1_000L
        const val SHELL_OUTPUT_READER_THREAD_NAME = "dikciz-shell-output"
        const val SHELL_OUTPUT_READ_BUFFER_BYTES = 4_096
        const val VALUE_APP_SANDBOX = "app_sandbox"
        const val VALUE_ROOT = "root"

        /** Process-start site 1 of 2 in app/src/dikciz (enforced by source ratchet). */
        internal val defaultProcessStarter: ProcessStarter = ProcessStarter { argv ->
            ProcessBuilder(argv)
                .redirectErrorStream(true)
                .start()
        }

        private val ownRootProcessGroups = ConcurrentHashMap.newKeySet<Int>()
        private val activeOneShots = ConcurrentHashMap<String, ActiveOneShot>()

        internal fun registerOwnRootGroup(groupId: Int) {
            if (groupId > 1) ownRootProcessGroups.add(groupId)
        }

        internal fun unregisterOwnRootGroup(groupId: Int) {
            ownRootProcessGroups.remove(groupId)
        }

        internal fun isOwnRootGroup(groupId: Int): Boolean =
            groupId in ownRootProcessGroups

        internal fun clearOwnRootGroupsForTest() {
            ownRootProcessGroups.clear()
            activeOneShots.values.forEach { it.terminate() }
            activeOneShots.clear()
        }

        /**
         * Turning Root off (4.7.3, B1): kill every active Root one-shot and
         * every scoped App one-shot; owner App one-shots survive.
         */
        fun stopForRootOff() {
            activeOneShots.values.forEach { active ->
                if (active.route == DikcizShellRoute.Root) {
                    active.refusal.compareAndSet(null, DikcizRootGate.disabledError())
                    active.terminate()
                } else if (active.startedByScoped) {
                    active.refusal.compareAndSet(null, DikcizRootGate.appShellRefusedError())
                    active.terminate()
                }
            }
        }

        /**
         * Turning Root on (B1): immediately re-check and kill any running
         * scoped App one-shot (e.g. started under NeverOn) that fails
         * `requireAppShell` under the new On epoch.
         */
        fun stopForRootOn() {
            activeOneShots.values.forEach { active ->
                if (active.route == DikcizShellRoute.App && active.startedByScoped) {
                    try {
                        active.gateCheck()
                    } catch (refusal: DikcizAutomationRequestException) {
                        active.refusal.compareAndSet(null, refusal)
                        active.terminate()
                    }
                }
            }
        }

        /** Power mode off: terminate all active one-shots. */
        fun stopAll() {
            activeOneShots.values.forEach { it.terminate() }
        }

        /**
         * Clean-up kill of a root process group that Frecency itself
         * started (4.7.3, I-10 second exception): one fixed command
         * with nothing supplied by a caller, only for a group ID in
         * Frecency's own in-memory registry.
         */
        fun killOwnRootGroup(
            groupId: Int,
            starter: ProcessStarter = defaultProcessStarter,
        ) {
            if (groupId <= 1 || !ownRootProcessGroups.remove(groupId)) return
            val process = starter.start(
                listOf(
                    ROOT_SHELL_PATH,
                    SHELL_COMMAND_ARGUMENT,
                    "kill -KILL -- -$groupId",
                ),
            )
            try {
                if (!process.waitFor(ROOT_GROUP_KILL_WAIT_MILLISECONDS, TimeUnit.MILLISECONDS)) {
                    runCatching { process.destroy() }
                    runCatching { process.destroyForcibly() }
                }
                // detekt: cleanup kill restores interrupt flag and forcibly destroys helper process
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                runCatching { process.destroyForcibly() }
            } finally {
                runCatching { process.inputStream.close() }
                runCatching { process.outputStream.close() }
                runCatching { process.errorStream.close() }
            }
        }

        internal fun isRootShellPath(path: String): Boolean =
            path == ROOT_SHELL_PATH || path.endsWith("/$ROOT_SHELL_PATH")

        private fun quoteArgument(value: String): String =
            "'" + value.replace("'", "'\"'\"'") + "'"

        fun validateOptions(request: JSONObject) {
            val limits = mapOf(
                DikcizAutomationControlPlane.KEY_TIMEOUT_MILLISECONDS to MAXIMUM_SHELL_TIMEOUT_MILLISECONDS,
                KEY_MAX_OUTPUT_BYTES to MAXIMUM_SHELL_OUTPUT_BYTES,
            )
            for ((key, maximum) in limits) {
                if (!request.has(key)) continue
                val value = request.opt(key)
                if ((value !is Int && value !is Long) ||
                    (value as Number).toLong() !in MINIMUM_OPTION_VALUE.toLong()..maximum.toLong()
                ) {
                    throw DikcizAutomationRequestException(
                        DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED,
                        MESSAGE_INVALID_OPTIONS,
                    )
                }
            }
        }
    }
}
