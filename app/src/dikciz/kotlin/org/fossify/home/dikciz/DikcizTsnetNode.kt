package org.fossify.home.dikciz

import android.content.Context
import android.os.Build
import android.util.AtomicFile
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.json.JSONObject

/**
 * Embedded Tailscale node (tsnet via gomobile), default OFF.
 *
 * When enabled on the phone, Frecency joins the tailnet as its own node
 * (own hostname/IP/cert, tagged identity) and proxies TLS on :443/:8443
 * to the existing loopback MCP/WebSocket listeners. This replaces the
 * ingress reverse-proxy hop; until it is proven on device, ingress stays
 * as the fallback and this stays disabled.
 *
 * Trust boundaries, deliberately:
 * - Config lives in private app storage (filesDir/control/tsnet.json),
 *   never in /sdcard/Dikciz, so no remote file/config tool can enable it.
 * - The auth key is entered on the phone, passed straight to the Go
 *   node for first enrollment, and never persisted or logged here.
 *   Node state (the node key) lives in filesDir/tsnet; allowBackup is
 *   false, so it cannot be restored onto another device.
 * - The Go AAR is a build artifact (scripts/build-tsnet-aar.sh), not
 *   committed. Builds without it compile and run identically with the
 *   feature absent; the bridge is reflection so there is no compile-time
 *   dependency. [isCompiledIn] distinguishes the two without
 *   initializing the bridge class, so a disabled feature never loads
 *   the Go runtime.
 * - Every start requires remote bearer auth to be enabled and valid,
 *   the same interlock as binding a non-loopback address: the tailnet
 *   must never reach an unauthenticated control plane. The caller
 *   re-checks auth status at each start, not only at enrollment.
 * - Auto-start requires a completed enrollment (marker written after
 *   the first successful start), so a failed first enrollment cannot
 *   make every restart retry an interactive login. The phone dialog
 *   may always attempt a start explicitly.
 */
internal object DikcizTsnetNode {

    enum class RuntimeState { IDLE, STARTING, RUNNING, FAILED }

    data class Config(
        val enabled: Boolean = false,
        val hostname: String = DEFAULT_HOSTNAME,
        val tags: String = DEFAULT_TAGS,
    )

    const val DEFAULT_HOSTNAME = "frecency"
    const val DEFAULT_TAGS = "tag:frecency"

    private const val ERROR_DISABLED = "disabled"
    private const val ERROR_REMOTE_AUTH_REQUIRED = "remote_auth_required"
    private const val ERROR_UNSUPPORTED_ABI = "unsupported_abi"
    private const val ERROR_NOT_COMPILED_IN = "not_compiled_in"
    private const val ERROR_NOT_ENROLLED = "not_enrolled"
    private const val ERROR_CANCELLED = "cancelled"
    private const val TEST_DRAIN_TIMEOUT_SECONDS = 5L

    private const val CONFIG_DIRECTORY = "control"
    private const val CONFIG_FILE = "tsnet.json"
    private const val STATE_DIRECTORY = "tsnet"
    private const val ENROLLED_MARKER = ".dikciz-enrolled"
    private const val BRIDGE_CLASS = "eu.psyb0t.dikciz.tsnetmobile.Tsnetmobile"
    private val CONFIG_KEYS = setOf("enabled", "hostname", "tags")

    // Start/stop are serialized: a control-plane restart stops the node
    // (proxy target ports may have changed) and immediately starts it
    // again, and the Go side rejects overlapping starts.
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "dikciz-tsnet").apply { isDaemon = true }
    }

    private val stateLock = Any()

    /**
     * True once an executing start has claimed the bridge class
     * (whose static init loads libgojni and starts the Go runtime).
     * Gates stop/status so a disabled feature never loads libgojni.
     */
    @Volatile
    private var bridgeLoaded = false

    @Volatile
    private var runtimeState = RuntimeState.IDLE

    /**
     * Owner identity token (e.g., Activity automationInstanceID) for
     * the currently starting/running node. Used by [stopAsync] so a
     * dying Activity's onDestroy cannot tear down a recreated
     * Activity's tsnet node (B4).
     */
    @Volatile
    private var currentOwnerToken: Any? = null

    @Volatile
    private var startGeneration = 0L

    @Volatile
    internal var stopBridgeHookForTest: (() -> Unit)? = null

    fun runtimeStateSnapshot(): RuntimeState = runtimeState

    internal fun bridgeLoadedSnapshot(): Boolean = bridgeLoaded

    internal fun ownerTokenSnapshot(): Any? = currentOwnerToken

    /**
     * Last observed enrolment state for context-free callers (the
     * actor pipeline's phone-only predicate). Defaults false, so an
     * unobserved node fails closed to phone-only enable; handlers
     * re-check with a real context before mutating.
     */
    @Volatile
    private var enrolledObserved = false

    fun enrolledSnapshot(): Boolean = enrolledObserved

    @Volatile
    private var lastStartError: String? = null

    @Volatile
    private var lastStartErrorAt: Long? = null

    fun lastStartError(): Pair<String?, Long?> = lastStartError to lastStartErrorAt

    internal fun recordStartResult(error: String?) {
        if (error == null) {
            lastStartError = null
            lastStartErrorAt = null
        } else {
            lastStartError = error
            lastStartErrorAt = System.currentTimeMillis()
        }
    }

    private val hostnamePattern = Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$")
    private val tagPattern = Regex("^tag:[a-z0-9][a-z0-9-]*$")

    fun isValidHostname(hostname: String): Boolean = hostnamePattern.matches(hostname)

    fun isValidTags(tags: String): Boolean =
        tags.split(",").map { it.trim() }.let { parts ->
            parts.isNotEmpty() && parts.all { tagPattern.matches(it) }
        }

    /** The AAR currently ships arm64 only; other ABIs must not load it. */
    fun isSupportedAbi(): Boolean =
        Build.SUPPORTED_ABIS?.firstOrNull() == "arm64-v8a"

    fun isCompiledIn(): Boolean = try {
        // initialize=false: presence check only. Initializing the
        // gomobile bridge loads libgojni.so and starts the Go runtime,
        // which a default-off feature must not do.
        Class.forName(BRIDGE_CLASS, false, javaClass.classLoader)
        true
    } catch (_: ClassNotFoundException) {
        false
    } catch (_: LinkageError) {
        false
    }

    // detekt: parse fallback - any config read/parse failure fails closed to disabled defaults
    @Suppress("TooGenericExceptionCaught")
    fun config(context: Context): Config {
        val file = configFile(context)
        if (!file.isFile) return Config()
        return try {
            parseConfig(JSONObject(file.readText()))
        } catch (_: Exception) {
            // A corrupt record must fail closed: disabled, defaults.
            Config()
        }
    }

    /**
     * Strict shape, like the other private control records: unknown
     * keys, a non-boolean enabled flag, or an invalid hostname/tags
     * value invalidates the whole record (disabled) instead of
     * coercing or falling back per-field while staying enabled.
     */
    internal fun parseConfig(json: JSONObject): Config {
        if (!CONFIG_KEYS.containsAll(json.keys().asSequence().toSet())) return Config()
        val enabled = if (json.has("enabled")) {
            json.opt("enabled") as? Boolean ?: return Config()
        } else {
            false
        }
        val hostname = if (json.has("hostname")) {
            (json.opt("hostname") as? String)
                ?.takeIf { isValidHostname(it) } ?: return Config()
        } else {
            DEFAULT_HOSTNAME
        }
        val tags = if (json.has("tags")) {
            (json.opt("tags") as? String)
                ?.takeIf { isValidTags(it) } ?: return Config()
        } else {
            DEFAULT_TAGS
        }
        return Config(enabled = enabled, hostname = hostname, tags = tags)
    }

    // detekt: cleanup-rethrow - any atomic-write failure must failWrite before converting to IllegalStateException
    @Suppress("TooGenericExceptionCaught")
    fun saveConfig(context: Context, config: Config) {
        require(isValidHostname(config.hostname)) { "invalid tsnet hostname" }
        require(isValidTags(config.tags)) { "invalid tsnet tags" }
        val file = configFile(context)
        val parent = file.parentFile
        check(parent != null && (parent.exists() || parent.mkdirs())) {
            "could not persist tsnet config"
        }
        val json = JSONObject()
            .put("enabled", config.enabled)
            .put("hostname", config.hostname)
            .put("tags", config.tags)
        val atomicFile = AtomicFile(file)
        var output: FileOutputStream? = null
        try {
            output = atomicFile.startWrite()
            output.write(json.toString().toByteArray(Charsets.UTF_8))
            output.fd.sync()
            atomicFile.finishWrite(output)
        } catch (exception: Exception) {
            output?.let(atomicFile::failWrite)
            throw IllegalStateException("could not persist tsnet config", exception)
        }
    }

    /**
     * True once a start has completed successfully (enrollment state
     * plus bound TLS listeners); later starts need no auth key. The
     * marker is ours, not tsnet's state file: tsnet creates
     * tailscaled.state before enrollment succeeds, so its existence
     * must not authorize auto-start retries of an interactive login.
     */
    fun isEnrolled(context: Context): Boolean =
        File(stateDir(context), ENROLLED_MARKER).isFile.also {
            enrolledObserved = it
        }

    fun stateDir(context: Context): File = File(context.filesDir, STATE_DIRECTORY)

    private fun configFile(context: Context): File =
        File(File(context.filesDir, CONFIG_DIRECTORY), CONFIG_FILE)

    internal fun preDispatchError(
        config: Config,
        remoteAuthValid: Boolean,
        isSupportedAbiCheck: () -> Boolean,
        isCompiledInCheck: () -> Boolean,
        authKey: String,
        allowEnrollmentAttempt: Boolean,
        isEnrolledCheck: () -> Boolean,
    ): String? = when {
        !config.enabled -> ERROR_DISABLED
        !remoteAuthValid -> ERROR_REMOTE_AUTH_REQUIRED
        !isSupportedAbiCheck() -> ERROR_UNSUPPORTED_ABI
        !isCompiledInCheck() -> ERROR_NOT_COMPILED_IN
        authKey.isEmpty() && !allowEnrollmentAttempt && !isEnrolledCheck() -> ERROR_NOT_ENROLLED
        else -> null
    }

    private fun applyPreDispatchRejection(
        error: String,
        onResult: (String?) -> Unit,
    ) {
        synchronized(stateLock) {
            // A rejected redundant start must not clobber a node that
            // is already starting/running: reporting FAILED/IDLE while
            // the Go node serves would hide split-brain from the
            // supervisor and spin its restart loop. The rejection is
            // still recorded and reported to this caller.
            if (runtimeState != RuntimeState.STARTING &&
                runtimeState != RuntimeState.RUNNING
            ) {
                runtimeState = if (error == ERROR_DISABLED) {
                    RuntimeState.IDLE
                } else {
                    RuntimeState.FAILED
                }
            }
        }
        recordStartResult(error)
        onResult(error)
    }

    /**
     * Starts the node on a background thread if (and only if) it is
     * enabled, [remoteAuthValid] (re-checked by the caller at every
     * start), compiled in, on a supported ABI, and either enrolled,
     * given a one-time [authKey], or explicitly attempted from the
     * phone dialog ([allowEnrollmentAttempt]). [ownerToken] binds the
     * lifecycle of this start to the owning instance so a stale
     * [stopAsync] from a destroyed predecessor cannot stop it.
     * [onResult] is invoked exactly once with null on success or a
     * short error string ("cancelled" when a stop or a newer start
     * supersedes this attempt before it takes effect); it is called
     * on the background thread, except for pre-dispatch rejections
     * which call it synchronously.
     */
    // detekt: boundary - executor rejection (RuntimeException) is recorded and reported via onResult, never thrown to caller
    @Suppress("TooGenericExceptionCaught")
    fun startAsync(
        context: Context,
        mcpPort: Int,
        wsPort: Int,
        authKey: String = "",
        remoteAuthValid: Boolean = false,
        allowEnrollmentAttempt: Boolean = false,
        ownerToken: Any? = null,
        onResult: (String?) -> Unit = {},
    ) {
        // Power mode off: a superseded start, never a failure the supervisor counts.
        if (!DikcizPowerMode.isOn(context)) {
            onResult("cancelled")
            return
        }
        val config = config(context)
        val rejection = preDispatchError(
            config = config,
            remoteAuthValid = remoteAuthValid,
            isSupportedAbiCheck = ::isSupportedAbi,
            isCompiledInCheck = ::isCompiledIn,
            authKey = authKey,
            allowEnrollmentAttempt = allowEnrollmentAttempt,
            isEnrolledCheck = { isEnrolled(context) },
        )
        if (rejection != null) {
            applyPreDispatchRejection(rejection, onResult)
            return
        }
        val appContext = context.applicationContext
        val generation = synchronized(stateLock) {
            currentOwnerToken = ownerToken
            runtimeState = RuntimeState.STARTING
            ++startGeneration
        }
        try {
            executor.execute {
                startOnExecutor(
                    generation, appContext, config, authKey, mcpPort, wsPort, onResult,
                )
            }
        } catch (exception: RuntimeException) {
            synchronized(stateLock) {
                if (generation == startGeneration) {
                    currentOwnerToken = null
                    runtimeState = RuntimeState.FAILED
                }
            }
            recordStartResult(exception.javaClass.simpleName)
            onResult(exception.javaClass.simpleName)
        }
    }

    // detekt: boundary - any bridge failure incl. LinkageError converts to the start error string; Throwable is deliberate (see catch)
    @Suppress("TooGenericExceptionCaught")
    private fun startOnExecutor(
        generation: Long,
        appContext: Context,
        config: Config,
        authKey: String,
        mcpPort: Int,
        wsPort: Int,
        onResult: (String?) -> Unit,
    ) {
        if (generation != startGeneration) {
            onResult(ERROR_CANCELLED)
            return
        }
        // Re-read config at execution time: a disable pressed while
        // this start sat in the queue must not bring the node up.
        if (!config(appContext).enabled) {
            val current = synchronized(stateLock) {
                if (generation == startGeneration) {
                    currentOwnerToken = null
                    runtimeState = RuntimeState.IDLE
                    true
                } else {
                    false
                }
            }
            if (current) {
                recordStartResult(ERROR_DISABLED)
                onResult(ERROR_DISABLED)
            } else {
                onResult(ERROR_CANCELLED)
            }
            return
        }
        // Claim the bridge load only once this start is really
        // executing: a start cancelled while queued must not make
        // a later stopAsync load libgojni just to stop nothing.
        val claimed = synchronized(stateLock) {
            if (generation == startGeneration) {
                bridgeLoaded = true
                true
            } else {
                false
            }
        }
        if (!claimed) {
            onResult(ERROR_CANCELLED)
            return
        }
        val error = try {
            val bridge = Class.forName(BRIDGE_CLASS)
            bridge.getMethod(
                "start",
                String::class.java, String::class.java, String::class.java,
                String::class.java, Long::class.javaPrimitiveType,
                Long::class.javaPrimitiveType,
            ).invoke(
                null,
                stateDir(appContext).absolutePath,
                config.hostname,
                authKey,
                config.tags,
                mcpPort.toLong(),
                wsPort.toLong(),
            )
            // First successful start completes enrollment; mark it
            // so later auto-starts need no key and no dialog.
            runCatching {
                val dir = stateDir(appContext)
                dir.mkdirs()
                File(dir, ENROLLED_MARKER).writeText("enrolled\n")
            }
            null
        } catch (throwable: Throwable) {
            // InvocationTargetException wraps the Go error; its cause
            // message is diagnostic, never the auth key. Throwable,
            // not Exception: a LinkageError loading libgojni must
            // still report instead of silently killing the task.
            (throwable.cause ?: throwable).message
                ?: throwable.javaClass.simpleName
        }
        val current = synchronized(stateLock) {
            if (generation == startGeneration) {
                runtimeState = if (error == null) RuntimeState.RUNNING else RuntimeState.FAILED
                true
            } else {
                false
            }
        }
        if (error == null) enrolledObserved = true
        if (current) {
            recordStartResult(error)
            onResult(error)
        } else {
            // Superseded while Go start was executing: the queued
            // stop/newer start owns the node now, but this caller
            // still gets its exactly-once result.
            onResult(ERROR_CANCELLED)
        }
    }

    /**
     * Stops the embedded node unless [ownerToken] is non-null and
     * belongs to a different owner than the active [currentOwnerToken]
     * (prevents a destroyed Activity from killing a recreated
     * Activity's node). Passing `ownerToken = null` stops
     * unconditionally.
     */
    fun stopAsync(ownerToken: Any? = null) {
        val shouldQueueStop = synchronized(stateLock) {
            val activeOwner = currentOwnerToken
            if (ownerToken != null && activeOwner != null && activeOwner !== ownerToken) {
                return
            }
            startGeneration += 1
            currentOwnerToken = null
            runtimeState = RuntimeState.IDLE
            bridgeLoaded
        }
        // Never touch the bridge unless an executing start claimed it:
        // loading it starts the Go runtime even when disabled.
        if (!shouldQueueStop) return
        executor.execute {
            val hook = stopBridgeHookForTest
            if (hook != null) {
                hook.invoke()
            } else {
                runCatching {
                    Class.forName(BRIDGE_CLASS).getMethod("stop").invoke(null)
                }
            }
        }
    }

    /** JSON status from the Go node, or a local stub when absent/off. */
    // detekt: boundary - any bridge/status failure converts to a not-running stub carrying lastError class
    @Suppress("TooGenericExceptionCaught")
    fun statusJson(context: Context): String {
        if (!bridgeLoaded || runtimeState == RuntimeState.IDLE || !isSupportedAbi() || !isCompiledIn()) {
            return JSONObject()
                .put("running", false)
                .put("compiledIn", isCompiledIn())
                .put("enabled", config(context).enabled)
                .put("enrolled", isEnrolled(context))
                .toString()
        }
        return try {
            val raw = Class.forName(BRIDGE_CLASS)
                .getMethod("status").invoke(null) as String
            JSONObject(raw)
                .put("compiledIn", true)
                .put("enabled", config(context).enabled)
                .put("enrolled", isEnrolled(context))
                .toString()
        } catch (throwable: Throwable) {
            JSONObject()
                .put("running", false)
                .put("compiledIn", true)
                .put("lastError", throwable.javaClass.simpleName)
                .toString()
        }
    }

    /**
     * Pre-redacted Go log ring as JSON
     * ({"lines":[...],"truncated":bool,"totalBytes":int,
     * "available":bool}), or an empty-ring stub with
     * available=false when the bridge was never loaded or the
     * AAR predates Logs() (NoSuchMethodException). The marker
     * distinguishes a genuinely empty ring (available=true)
     * from no bridge at all, so logsAvailable in the projection
     * never claims logs exist when they cannot be read. Never
     * loads libgojni for a diagnostics read, and never contains
     * the auth URL: Go redacts at storage time.
     */
    fun logsJson(context: Context, maxLines: Int): String =
        logsJson(
            maxLines = maxLines,
            bridgeReady = bridgeLoaded && isSupportedAbi() &&
                isCompiledIn(),
            invokeBridge = { clamped ->
                Class.forName(BRIDGE_CLASS, true, context.classLoader)
                    .getMethod("logs", Long::class.javaPrimitiveType)
                    .invoke(null, clamped.toLong()) as String
            },
        )

    // detekt: best-effort probe - any bridge logs failure (incl. LinkageError) falls back to the unavailable stub
    @Suppress("TooGenericExceptionCaught")
    internal fun logsJson(
        maxLines: Int,
        bridgeReady: Boolean,
        invokeBridge: (Int) -> String,
    ): String {
        val fallback = JSONObject()
            .put("lines", org.json.JSONArray())
            .put("truncated", false)
            .put("totalBytes", 0)
            .put("available", false)
            .toString()
        if (!bridgeReady) return fallback
        return try {
            JSONObject(invokeBridge(maxLines.coerceIn(1, 200)))
                .put("available", true)
                .toString()
        } catch (_: NoSuchMethodException) {
            // Older AAR without Logs(): caller falls back to the
            // Status log tail.
            fallback
        } catch (_: Throwable) {
            fallback
        }
    }

    internal fun evaluatePreDispatchForTest(
        config: Config,
        remoteAuthValid: Boolean,
        supportedAbi: Boolean,
        compiledIn: Boolean,
        authKey: String = "",
        allowEnrollmentAttempt: Boolean = false,
        enrolled: Boolean = false,
        onResult: (String?) -> Unit = {},
    ): String? {
        val rejection = preDispatchError(
            config = config,
            remoteAuthValid = remoteAuthValid,
            isSupportedAbiCheck = { supportedAbi },
            isCompiledInCheck = { compiledIn },
            authKey = authKey,
            allowEnrollmentAttempt = allowEnrollmentAttempt,
            isEnrolledCheck = { enrolled },
        )
        if (rejection != null) {
            applyPreDispatchRejection(rejection, onResult)
        }
        return rejection
    }

    internal fun setStateForTest(
        state: RuntimeState,
        ownerToken: Any?,
        bridgeLoaded: Boolean,
    ) {
        synchronized(stateLock) {
            // Invalidate any queued real start so it cannot overwrite
            // the state this test just installed.
            startGeneration += 1
            this.runtimeState = state
            this.currentOwnerToken = ownerToken
            this.bridgeLoaded = bridgeLoaded
        }
    }

    internal fun resetForTest() {
        synchronized(stateLock) {
            bridgeLoaded = false
            runtimeState = RuntimeState.IDLE
            currentOwnerToken = null
            // Bump, never reset to a fixed value: a start queued
            // before the reset must not collide with the generation
            // of the next start dispatched after it.
            startGeneration += 1
        }
        stopBridgeHookForTest = null
        enrolledObserved = false
        recordStartResult(null)
    }

    internal fun drainExecutorForTest() {
        executor.submit {}.get(TEST_DRAIN_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    }
}
