package org.fossify.home.dikciz

import android.content.Context
import android.content.pm.PackageManager
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuRemoteProcess

/**
 * Shizuku bridge, revived 0.93.0 as pure shell-uid (ADB) access
 * at the owner's direction (supersedes the 0.52.0 removal, but
 * not the T7 design: no per-target enrolment, no allowlisted
 * operation facade, no user service). The only capability is
 * running a shell command as uid 2000 via the Shizuku
 * server process API, exposed through the existing `shell`
 * command as `backend=shizuku` and preferred for force-stop.
 *
 * Gates, all required, none cached as ready:
 * 1. the phone-only owner gate in private privileged state
 *    (default off, dormant-holder suspension on enable);
 * 2. Shizuku manager installed and its server running — an
 *    ADB-started server dies on reboot and cannot self-start,
 *    so not-running is a normal reported state, never papered
 *    over from a cached binder;
 * 3. the owner granted Frecency access in the Shizuku prompt;
 * 4. the server runs as shell uid 2000. A root-mode server
 *    (uid 0) is refused outright: this bridge is ADB access,
 *    and silently upgrading to root would change its meaning.
 *    Root stays the separate `su` path.
 *
 * Dependency decision: the official pinned
 * `dev.rikka.shizuku:api` + `:provider` 13.1.5 artifacts
 * (checksum-verified in the build, as in T7) rather than a
 * hand-rolled binder protocol. The provider/binder handshake
 * and permission prompt are exactly the parts that break
 * across Shizuku versions; the surface used here is small
 * (ping/uid/version/permission/newProcess).
 */
internal object DikcizShizukuClient {
    const val PACKAGE = "moe.shizuku.privileged.api"
    const val SHELL_UID = 2000
    const val ROOT_UID = 0

    const val STATE_NOT_INSTALLED = "not_installed"
    const val STATE_NOT_RUNNING = "not_running"
    const val STATE_PERMISSION_REQUIRED = "permission_required"
    const val STATE_READY = "ready"
    const val STATE_DISABLED = "disabled_by_owner"
    const val STATE_ROOT_REFUSED = "root_server_refused"
    const val STATE_VERSION_UNSUPPORTED = "version_unsupported"

    const val ERROR_NOT_READY = "shizuku_not_ready"
    const val ERROR_COMMAND_REFUSED = "shizuku_command_refused"

    /** Caps for the shell-uid route, tighter than app/root shell. */
    const val MAXIMUM_TIMEOUT_MILLISECONDS = 120_000L
    const val MAXIMUM_OUTPUT_BYTES = 256 * 1024

    private const val PERMISSION_REQUEST_CODE = 0x5A17
    private const val MINIMUM_SERVER_VERSION = 11
    private const val OUTPUT_READ_BUFFER_BYTES = 4_096
    private const val READER_JOIN_MILLISECONDS = 1_000L

    data class Status(
        val state: String,
        val gateEnabled: Boolean,
        val installed: Boolean,
        val running: Boolean,
        val permissionGranted: Boolean,
        val serverUid: Int?,
        val serverVersion: Int?,
    ) {
        val ready: Boolean get() = state == STATE_READY

        val serverMode: String?
            get() = when (serverUid) {
                SHELL_UID -> "shell"
                ROOT_UID -> "root"
                null -> null
                else -> "other"
            }

        /** Plain-language detail for the dock tile / settings. */
        val detail: String
            get() = when (state) {
                STATE_READY -> "Shizuku shell ready (uid 2000)"
                STATE_DISABLED ->
                    "Shizuku bridge disabled; tap to enable on the phone"
                STATE_NOT_INSTALLED ->
                    "Shizuku is not installed"
                STATE_NOT_RUNNING ->
                    "Shizuku is not running; start it in the Shizuku " +
                        "app (it does not survive a reboot)"
                STATE_PERMISSION_REQUIRED ->
                    "Shizuku permission required; grant Frecency " +
                        "access in the Shizuku prompt"
                STATE_ROOT_REFUSED ->
                    "Shizuku server is running as root; this bridge " +
                        "only accepts shell (uid 2000) mode"
                else -> "Shizuku server version is not supported"
            }

        fun toJson(): JSONObject = JSONObject()
            .put("state", state)
            .put("detail", detail)
            .put("gateEnabled", gateEnabled)
            .put("installed", installed)
            .put("running", running)
            .put("permissionGranted", permissionGranted)
            .put("serverUid", serverUid ?: JSONObject.NULL)
            .put("serverMode", serverMode ?: JSONObject.NULL)
            .put("serverVersion", serverVersion ?: JSONObject.NULL)
    }

    /**
     * Pure state classification from live observations, so the
     * honesty rules are unit-testable: disabled wins over
     * everything, ready requires every gate, root is refused
     * rather than surfaced as ready.
     */
    internal fun classify(
        gateEnabled: Boolean,
        corrupt: Boolean,
        installed: Boolean,
        running: Boolean,
        serverUid: Int?,
        serverVersion: Int?,
        preV11: Boolean,
        permissionGranted: Boolean,
    ): String = when {
        !gateEnabled || corrupt -> STATE_DISABLED
        !installed && !running -> STATE_NOT_INSTALLED
        !running -> STATE_NOT_RUNNING
        serverVersion == null ||
            serverVersion < MINIMUM_SERVER_VERSION || preV11 ->
            STATE_VERSION_UNSUPPORTED
        serverUid == ROOT_UID -> STATE_ROOT_REFUSED
        serverUid != SHELL_UID -> STATE_VERSION_UNSUPPORTED
        !permissionGranted -> STATE_PERMISSION_REQUIRED
        else -> STATE_READY
    }

    /**
     * Destructive-command floor for the shell-uid route. This
     * is an accident guard, not a sandbox: a shell command can
     * always be obfuscated past a text check, and the grant /
     * gate / audit pipeline is the actual control. It exists so
     * a plainly destructive package or device operation is
     * refused by name instead of running — uninstall and data
     * clear go through their confirmed UI paths, reboot and
     * factory reset are owner acts on the phone.
     */
    internal fun refusedReason(command: String): String? {
        val normalized = command.lowercase()
            .replace(Regex("\\s+"), " ")
            .trim()
        for ((pattern, reason) in REFUSED_PATTERNS) {
            if (pattern.containsMatchIn(normalized)) return reason
        }
        return null
    }

    private val REFUSED_PATTERNS: List<Pair<Regex, String>> = listOf(
        Regex("""(^|[;&|]\s*)(pm|cmd package)\s+uninstall\b""") to
            "package uninstall is refused on the Shizuku route; " +
            "use the confirmed uninstall action",
        Regex("""(^|[;&|]\s*)(pm|cmd package)\s+clear\b""") to
            "clearing app data is refused on the Shizuku route",
        Regex("""(^|[;&|]\s*)(reboot|svc power reboot)\b""") to
            "reboot is refused on the Shizuku route",
        Regex("""factory_?reset|master_clear""") to
            "factory reset is refused on the Shizuku route",
        Regex("""(^|[;&|]\s*)rm\s+(-[a-z]*r[a-z]*f|-[a-z]*f[a-z]*r)\s+/(\s|$)""") to
            "recursive delete of / is refused on the Shizuku route",
        Regex("""(^|[;&|]\s*)(mkfs|mke2fs|wipefs)\b""") to
            "filesystem formatting is refused on the Shizuku route",
        Regex("""\bdd\b[^;&|]*\bof=/dev/(block|mmcblk|sd)""") to
            "raw block-device writes are refused on the Shizuku route",
    )

    /** Live status; every field re-observed, nothing cached. */
    fun status(context: Context): Status {
        DikcizPrivileged.attach(context)
        val gateEnabled = DikcizPrivileged.state().shizuku.enabled
        val installed = runCatching {
            context.packageManager.getPackageInfo(PACKAGE, 0)
            true
        }.getOrDefault(false)
        val running = runCatching { Shizuku.pingBinder() }
            .getOrDefault(false)
        val serverUid = if (running) {
            runCatching { Shizuku.getUid() }.getOrNull()
        } else {
            null
        }
        val serverVersion = if (running) {
            runCatching { Shizuku.getVersion() }.getOrNull()
        } else {
            null
        }
        val preV11 = running && runCatching { Shizuku.isPreV11() }
            .getOrDefault(true)
        val permissionGranted = running && runCatching {
            Shizuku.checkSelfPermission() ==
                PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        return Status(
            state = classify(
                gateEnabled = gateEnabled,
                corrupt = DikcizPrivileged.isCorrupt(),
                installed = installed,
                running = running,
                serverUid = serverUid,
                serverVersion = serverVersion,
                preV11 = preV11,
                permissionGranted = permissionGranted,
            ),
            gateEnabled = gateEnabled,
            installed = installed,
            running = running,
            permissionGranted = permissionGranted,
            serverUid = serverUid,
            serverVersion = serverVersion,
        )
    }

    /**
     * Ask Shizuku for API permission. Owner-UI only by call-site
     * discipline (dock tile tap / Privileged settings); the
     * Shizuku manager shows its own grant prompt. Returns false
     * when there is nothing to ask (not running, already
     * granted, root-refused, gate off).
     */
    fun requestPermission(context: Context): Boolean {
        val status = status(context)
        if (status.state != STATE_PERMISSION_REQUIRED) return false
        return runCatching {
            Shizuku.requestPermission(PERMISSION_REQUEST_CODE)
            true
        }.getOrDefault(false)
    }

    /**
     * Run one command as shell uid 2000. Readiness is checked
     * immediately before dispatch and the server identity is
     * part of that check, so a server restart into root mode
     * between status and run cannot slip through.
     */
    // detekt: bridge boundary - any Shizuku process-start failure converts to ERROR_NOT_READY naming the stage, cause chained
    @Suppress("TooGenericExceptionCaught")
    fun runShell(
        context: Context,
        command: String,
        timeoutMilliseconds: Long,
        maxOutputBytes: Int,
        onOutputChunk: ((ByteArray, Int) -> Unit)? = null,
    ): DikcizShellResult {
        refusedReason(command)?.let { reason ->
            throw DikcizAutomationRequestException(
                ERROR_COMMAND_REFUSED, reason,
            )
        }
        val status = status(context)
        if (!status.ready) {
            throw DikcizAutomationRequestException(
                ERROR_NOT_READY,
                "Shizuku bridge is not ready: ${status.state}. " +
                    status.detail,
            )
        }
        val timeout = timeoutMilliseconds
            .coerceIn(1, MAXIMUM_TIMEOUT_MILLISECONDS)
        val outputCap = maxOutputBytes
            .coerceIn(1, MAXIMUM_OUTPUT_BYTES)
        val process = try {
            newShellProcess(command)
        } catch (exception: Exception) {
            throw DikcizAutomationRequestException(
                ERROR_NOT_READY,
                "Shizuku process start failed: " +
                    exception.javaClass.simpleName,
            ).apply { initCause(exception) }
        }
        // T3-3 (B14): inside a command job, register the child
        // for jobCancel destroy and capture the job output sink
        // explicitly into both reader threads.
        val jobId = DikcizCommandJobs.registerCurrentProcess {
            runCatching { process.destroy() }
            runCatching { process.destroyForcibly() }
        }
        val outputSink = onOutputChunk
            ?: DikcizCommandJobs.currentOutputSink()
        try {
            return runProcess(
                process, timeout, outputCap, outputSink,
            )
        } finally {
            jobId?.let(DikcizCommandJobs::unregisterActiveProcess)
        }
    }

    // detekt: bridge boundary - wait/exit-read failures destroy-or-report by stage as ERROR_NOT_READY, cause chained
    @Suppress("TooGenericExceptionCaught")
    private fun runProcess(
        process: ShizukuRemoteProcess,
        timeout: Long,
        outputCap: Int,
        onOutputChunk: ((ByteArray, Int) -> Unit)?,
    ): DikcizShellResult {
        val collector = OutputCollector(outputCap)
        val reader = Thread(
            { collect(process.inputStream, collector, onOutputChunk) },
            "dikciz-shizuku-output",
        )
        reader.isDaemon = true
        reader.start()
        // stderr is merged by the shell redirect below only for
        // the app/root paths; Shizuku gives separate streams, so
        // drain stderr into the same bounded collector.
        val errorReader = Thread(
            { collect(process.errorStream, collector, onOutputChunk) },
            "dikciz-shizuku-error",
        )
        errorReader.isDaemon = true
        errorReader.start()
        // ShizukuRemoteProcess does not implement the timed
        // Process.waitFor(long, TimeUnit) contract: calling it
        // throws IllegalThreadStateException ("process hasn't
        // exited") immediately, which is exactly how every
        // backend=shizuku command failed on device in 0.93.0
        // (bridge ready, rish fine, `id` reported as the generic
        // "could not start"). Its own waitForTimeout is the
        // supported timed wait. Any failure from the wait or
        // exit-value read is named by stage instead of escaping
        // as the caller's generic shell-start failure.
        val exited = try {
            process.waitForTimeout(timeout, TimeUnit.MILLISECONDS)
        } catch (exception: Exception) {
            runCatching { process.destroy() }
            throw DikcizAutomationRequestException(
                ERROR_NOT_READY,
                "Shizuku process wait failed: " +
                    exception.javaClass.simpleName,
            ).apply { initCause(exception) }
        }
        if (!exited) {
            runCatching { process.destroy() }
            reader.join(READER_JOIN_MILLISECONDS)
            errorReader.join(READER_JOIN_MILLISECONDS)
            throw DikcizAutomationRequestException(
                DikcizAutomationControlPlane.ERROR_TIMEOUT,
                "Shizuku shell command timed out after " +
                    "$timeout ms and was destroyed",
            )
        }
        reader.join(READER_JOIN_MILLISECONDS)
        errorReader.join(READER_JOIN_MILLISECONDS)
        val exitCode = try {
            process.exitValue()
        } catch (exception: Exception) {
            throw DikcizAutomationRequestException(
                ERROR_NOT_READY,
                "Shizuku process exit read failed: " +
                    exception.javaClass.simpleName,
            ).apply { initCause(exception) }
        }
        return DikcizShellResult(
            exitCode = exitCode,
            output = collector.text(),
            isOutputTruncated = collector.isTruncated,
        )
    }

    /**
     * `Shizuku.newProcess` is private in the 13.1.5 API
     * artifact (the public surface is the user-service
     * binding); shell-uid process creation is reached by
     * reflection, the same route rish and other shell clients
     * use. The returned [ShizukuRemoteProcess] runs as the
     * server uid, which status() has already pinned to shell
     * 2000. It is kept as the concrete type, not widened to
     * [Process], because its timed wait is waitForTimeout —
     * the timed Process.waitFor contract is not implemented
     * (see runShell).
     */
    private fun newShellProcess(command: String): ShizukuRemoteProcess {
        val method = Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java,
        )
        method.isAccessible = true
        return try {
            method.invoke(
                null,
                arrayOf(
                    DikcizPrivilegedShell.ANDROID_SHELL_PATH,
                    DikcizPrivilegedShell.SHELL_COMMAND_ARGUMENT,
                    command,
                ),
                null,
                null,
            ) as ShizukuRemoteProcess
        } catch (exception: java.lang.reflect
            .InvocationTargetException
        ) {
            throw exception.targetException ?: exception
        }
    }

    private fun collect(
        input: InputStream,
        collector: OutputCollector,
        onOutputChunk: ((ByteArray, Int) -> Unit)? = null,
    ) {
        try {
            input.use { stream ->
                val buffer = ByteArray(OUTPUT_READ_BUFFER_BYTES)
                while (true) {
                    val read = stream.read(buffer)
                    if (read < 0) return
                    collector.append(buffer, read)
                    runCatching { onOutputChunk?.invoke(buffer, read) }
                }
            }
        } catch (_: Exception) {
            // Stream closed by destroy/timeout; collected output
            // so far is what the caller gets.
        }
    }

    private class OutputCollector(private val maxBytes: Int) {
        private val output = ByteArrayOutputStream()

        @Volatile
        var isTruncated = false
            private set

        @Synchronized
        fun append(buffer: ByteArray, count: Int) {
            val remaining = (maxBytes - output.size())
                .coerceAtLeast(0)
            val written = minOf(remaining, count)
            if (written > 0) output.write(buffer, 0, written)
            if (written < count) isTruncated = true
        }

        @Synchronized
        fun text(): String =
            String(output.toByteArray(), StandardCharsets.UTF_8)
    }
}
