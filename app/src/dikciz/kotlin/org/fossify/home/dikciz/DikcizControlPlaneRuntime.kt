package org.fossify.home.dikciz

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkRequest
import android.os.FileObserver
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.io.File
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import org.fossify.home.BuildConfig
import org.json.JSONArray
import org.json.JSONObject

/**
 * Process-scoped control-plane runtime (T3-1, PLAN-REMAINDER v4 B12).
 *
 * Ownership split:
 * - This runtime owns the listeners (automation + MCP planes), the
 *   embedded tsnet supervisor/start/stop, the remote-auth record and
 *   its restart callback, the control-ports record, safe mode, the
 *   watchdog poll, the control-configuration observers and the
 *   network callback. It survives [DikcizHomeActivity] destruction
 *   whenever the stop-rule table says the listeners keep running,
 *   and a sticky foreground-service restart can start it headless
 *   with no activity at all.
 * - The activity is a detachable UI delegate ([UiDelegate]),
 *   identity-guarded by its uiInstanceId: attach B then detach A
 *   keeps B attached. UI commands fail fast with
 *   [ERROR_UI_UNAVAILABLE] while detached; only the enumerated
 *   [HEADLESS_COMMAND_TYPES] execute without a UI.
 *
 * [init] is lazy by contract: it constructs state only (auth,
 * ports, supervisor, restart callback, local-command endpoint) and
 * never starts sockets, tsnet, observers or the keepalive, so a
 * receiver/alarm process entry stays silent. Listeners start only
 * from the home activity or from the keepalive service after its
 * re-checks (keepalive enabled, no stop latch, default Home,
 * non-loopback auth interlock).
 *
 * Identity: [runtimeInstanceId] is the process runtime identity
 * reported as `instanceId` (deviceInfo / restart acknowledgement /
 * capabilities). It is stable across activity recreation and is
 * bumped only by `frecency_restart`, after the acknowledgement
 * carrying the pre-bump value has been delivered, so the client
 * restart-verification contract (acknowledged id differs from the
 * next deviceInfo id) is preserved. The delegate's uiInstanceId
 * is a separate per-activity identity used only for attach/detach
 * guarding.
 *
 * Safe mode is owned here with a fail-closed default: until an
 * activity publishes its intent extra (or a restart requests a
 * mode), the runtime is in safe mode, so a headless runtime that
 * starts before/without that publication refuses non-recovery
 * commands instead of reading "unknown" as "not safe". Storage
 * gating likewise fails closed: without shared-storage access only
 * [STORAGE_ACCESS_COMMAND_TYPES] may run.
 */
internal object DikcizControlPlaneRuntime : DikcizAutomationTarget {

    const val ERROR_UI_UNAVAILABLE = "launcher_ui_unavailable"
    const val MESSAGE_UI_UNAVAILABLE =
        "Launcher UI is not attached; only headless commands are available. Open Frecency Home."

    /**
     * Strict enumerated headless allowlist (v4 B12): Context-only
     * commands that may execute with no UI delegate attached.
     * Everything else (UI, layout, config, accessibility/
     * notification/DND UI paths, phone-only gates) fails fast with
     * [ERROR_UI_UNAVAILABLE]. `batch` is listed because its inner
     * calls dispatch back through this target one by one, so a
     * non-headless inner fails with [ERROR_UI_UNAVAILABLE] and no
     * UI command ever executes detached; the batch wrapper itself
     * lives in the automation plane (not T3-1-owned), so the
     * all-inners-headless check is enforced per inner at dispatch,
     * not as a pre-execution batch rejection.
     */
    val HEADLESS_COMMAND_TYPES: Set<String> = setOf(
        "controlStatus", "tsnetStatus", "listenerStatus",
        "listenerHeal", "listenerKeepaliveGet",
        "listenerKeepaliveSet", "launcherLogsTail", "crashLogs",
        "diagnosticsBundle", "lifecycleStatus", "deviceInfo",
        "deviceState", "resourceUsage", "remoteAuthStatus",
        "remoteAuthEnable", "remoteAuthDisable", "remoteTokens",
        "tokenLifecycle", "fileList", "fileRead", "fileWrite",
        "fileMkdir", "shell", "shellSessionStart",
        "shellSessionRead", "shellSessionStop",
        "shellSessionForget", "shellSessionsList", "shellStream",
        "shellStreamStop", "termuxStatus", "termuxRun",
        "taskerStatus", "taskerRun", "taskerList", "taskerGet",
        "taskerExport", "taskerPut", "taskerDelete",
        "taskerImport", "jobStart", "jobStatus", "jobsList",
        "jobCancel", "activityRead", "activityConfigure",
        "activityCancel", "eventJournalStatus",
        "eventJournalRead", "eventJournalConfigure",
        "eventConsumerRead", "eventConsumerAck",
        "eventConsumerForget", "eventConsumersList",
        "capabilities", "batch",
    )

    /**
     * Commands allowed while shared-storage access (and therefore
     * the launcher configuration) is unavailable. Mirrors the
     * activity's storage-access set; the runtime checks
     * [HomeConfigStore.hasSharedStorageAccess] directly so the
     * gate holds headless too.
     */
    val STORAGE_ACCESS_COMMAND_TYPES: Set<String> = setOf(
        DikcizPermissionRequests.TYPE_REQUEST,
        DikcizDeviceInspection.TYPE_LAUNCHER_HANDOFF,
        DikcizDeviceInspection.TYPE_DISPLAY_SCREENSHOT,
        DikcizDeviceInspection.TYPE_DEVICE_INFO,
        DikcizDeviceInspection.TYPE_PACKAGE_INFO,
        DikcizDeviceInspection.TYPE_RESTART,
        DikcizAutomationControlPlane.TYPE_LISTENER_KEEPALIVE_GET,
        DikcizAutomationControlPlane.TYPE_LISTENER_KEEPALIVE_SET,
        DikcizAutomationControlPlane.TYPE_ACCESSIBILITY_ACTION,
        DikcizAutomationControlPlane.TYPE_ACCESSIBILITY_SNAPSHOT,
        DikcizAutomationControlPlane.TYPE_AUTOMATION_STATUS,
        DikcizAutomationControlPlane.TYPE_CONTROL_STATUS,
        DikcizAutomationControlPlane.TYPE_FIND,
        DikcizAutomationControlPlane.TYPE_SNAPSHOT,
        DikcizAutomationControlPlane.TYPE_TAP,
        DikcizAutomationControlPlane.TYPE_UI_DUMP,
        DikcizAutomationControlPlane.TYPE_PROVIDER_CATALOGUE,
        DikcizAutomationControlPlane.TYPE_CONFIG_VALIDATE,
    ) + DikcizFileCommands.FIELDS.keys + DikcizNativeCommands.FIELDS.keys

    /** Commands that do not need the main thread (activity parity). */
    val BACKGROUND_COMMAND_TYPES: Set<String> = setOf(
        DikcizDeviceInspection.TYPE_DISPLAY_SCREENSHOT,
        DikcizAutomationControlPlane.TYPE_APP_CATALOGUE,
        DikcizAutomationControlPlane.TYPE_AUTOMATION_DISPATCH,
        DikcizAutomationControlPlane.TYPE_SHELL,
        DikcizAutomationControlPlane.TYPE_WIDGET_GET,
        DikcizAutomationControlPlane.TYPE_PROVIDER_CATALOGUE,
        DikcizAutomationControlPlane.TYPE_CONFIG_VALIDATE,
        // Reads PackageManager for the classifier.
        DikcizAutomationControlPlane.TYPE_CATEGORY_SUGGEST,
    ) + DikcizFileCommands.FIELDS.keys +
        DikcizNativeCommands.BACKGROUND_TYPES

    /** The detachable home-activity UI surface. */
    internal interface UiDelegate {
        val uiInstanceId: String
        fun snapshot(): JSONObject
        fun executeCommand(command: DikcizAutomationCommand): JSONObject
        fun responseSentUi(commandType: String, result: JSONObject)
        fun configurationAvailable(): Boolean
        fun isActivityStartedUi(): Boolean
        fun onKeepaliveDisabledUi()
        fun onControlPlaneServiceStartedUi()
        fun onNetworkChangedUi()
        fun scheduleControlConfigurationRefreshUi()
        fun healControlPlanesUi(reason: String)
        fun startControlPlanesUi()
        fun restartControlPlanesUi()
    }

    /**
     * Lifecycle exits pinned by the v4 stop-rule table.
     * [RemoteAuthPaused] and [Restart] are table-only rows: no
     * production caller applies them through [applyStopDecision].
     * The wired paths are behaviorally equivalent —
     * [authRestartCallback] restarts the planes with tsnet
     * withheld on pause, and [responseSent] bumps the runtime id
     * and recreates the UI after the restart acknowledgement.
     * The rows stay so the unit matrix pins the whole table.
     */
    internal enum class StopEvent {
        UiDestroyed,
        KeepaliveDisabled,
        DefaultHomeLostBackgrounded,
        LauncherHandoff,
        RemoteAuthPaused,
        FgsTimeout,
        Restart,
    }

    internal data class StopDecision(
        val stopListeners: Boolean = false,
        val stopTsnet: Boolean = false,
        val stopFgs: Boolean = false,
        val stopAutomationService: Boolean = false,
        val latchStopOptOut: Boolean = false,
        val restartListeners: Boolean = false,
        val bumpRuntimeInstanceId: Boolean = false,
        val recreateUi: Boolean = false,
    ) {
        val keepRunning: Boolean
            get() = !stopListeners && !stopTsnet && !stopFgs
    }

    /**
     * The 7-case stop-rule table as a pure decision, so the whole
     * matrix is unit-testable without Android.
     *
     * [uiAttached] means a (possibly different) delegate is still
     * attached after the event; [recreating] means the destroyed
     * activity is being recreated (configuration change or the
     * restart command), so a replacement delegate is imminent.
     */
    internal fun stopDecision(
        event: StopEvent,
        uiAttached: Boolean,
        keepaliveEnabled: Boolean,
        stopOptOutLatched: Boolean,
        isDefaultHome: Boolean,
        recreating: Boolean = false,
    ): StopDecision = when (event) {
        StopEvent.UiDestroyed -> when {
            // Another delegate already attached, or recreation is
            // in flight: detach only, everything keeps running.
            uiAttached || recreating -> StopDecision()
            keepaliveEnabled && !stopOptOutLatched && isDefaultHome ->
                StopDecision()
            // Keepalive off (or latched, or no longer default
            // Home) and permanent destroy: stop cleanly.
            else -> StopDecision(
                stopListeners = true, stopTsnet = true,
                stopFgs = true,
            )
        }
        StopEvent.KeepaliveDisabled -> StopDecision(
            // Notification Stop / listenerKeepaliveSet(false):
            // FGS stops and the opt-out latches; listeners stay
            // up while Home lives, stop when detached.
            stopListeners = !uiAttached,
            stopTsnet = !uiAttached,
            stopFgs = true,
            latchStopOptOut = true,
        )
        StopEvent.DefaultHomeLostBackgrounded -> StopDecision(
            stopListeners = true, stopTsnet = true, stopFgs = true,
        )
        StopEvent.LauncherHandoff -> StopDecision(
            stopListeners = true, stopTsnet = true, stopFgs = true,
            stopAutomationService = true,
        )
        StopEvent.RemoteAuthPaused -> StopDecision(
            // Tsnet stops; loopback planes restart so auth fails
            // closed on the new state. FGS unchanged.
            stopTsnet = true, restartListeners = true,
        )
        StopEvent.FgsTimeout -> StopDecision(
            stopListeners = !uiAttached,
            stopTsnet = !uiAttached,
            stopFgs = true,
        )
        StopEvent.Restart -> StopDecision(
            bumpRuntimeInstanceId = true, recreateUi = true,
        )
    }

    /**
     * Whether a sticky-service start may start the listeners
     * headless: keepalive enabled, no stop latch, still default
     * Home. The non-loopback auth interlock is applied at bind
     * time (downgrade to loopback, tsnet withheld) exactly as on
     * the activity path, so it is not a start refusal here.
     */
    internal fun serviceStartAllowed(
        keepaliveEnabled: Boolean,
        stopOptOutLatched: Boolean,
        isDefaultHome: Boolean,
    ): Boolean = keepaliveEnabled && !stopOptOutLatched && isDefaultHome

    // ---- Core state (pure, unit-tested via DikcizControlPlaneRuntimeTest) ----

    @Volatile
    var runtimeInstanceId: String = UUID.randomUUID().toString()
        private set

    /**
     * Fail-closed default: safe mode until an activity publishes
     * its intent extra or a restart requests a mode.
     */
    @Volatile
    var safeMode: Boolean = true
        private set

    @Volatile
    private var uiDelegate: UiDelegate? = null

    val uiAttached: Boolean
        get() = uiDelegate != null

    val uiInstanceId: String?
        get() = uiDelegate?.uiInstanceId

    fun isCurrentDelegate(uiInstanceId: String): Boolean =
        uiDelegate?.uiInstanceId == uiInstanceId

    @Synchronized
    fun attachUiDelegate(delegate: UiDelegate) {
        uiDelegate = delegate
    }

    /** Identity-guarded detach: a stale delegate cannot detach its replacement. */
    @Synchronized
    fun detachUiDelegate(uiInstanceId: String): Boolean {
        if (uiDelegate?.uiInstanceId != uiInstanceId) return false
        uiDelegate = null
        return true
    }

    /**
     * Which start path a UI attach/destroy transition must drive
     * immediately. A pending start retry belongs to the era that
     * scheduled it: crossing an attach/destroy boundary cancels
     * it and re-drives the now-appropriate start path instead of
     * letting the shared retry flag strand the listeners (the
     * retry runnable is runtime-owned and routes by attach
     * state, but a transition must not wait out its delay — up
     * to the 30 s recovery retry — with nobody driving start).
     */
    internal enum class StartDrive { NONE, ATTACHED, DETACHED }

    /** Outcome of the pure destroy transition (see [onUiDestroyedCore]). */
    internal data class UiDestroyTransition(
        val decision: StopDecision,
        val startDrive: StartDrive,
        /** True when this transition consumed the pending retry flag. */
        val retryConsumed: Boolean,
    )

    /**
     * Installs the runtime-owned process callbacks. Idempotent;
     * called from [init], from every UI attach, and from a
     * keep-running UI destroy. The attach call is load-bearing:
     * a stop-decision destroy identity-clears all three
     * callbacks in the dying activity and nothing re-registers
     * them while detached/stopped, so without it the auth-pause
     * stop rule, `listenerHeal` and accessibility remote demand
     * stay dead for the rest of the process after Home reopens.
     */
    internal fun installProcessCallbacks() {
        DikcizRemoteAccessAuth.restartCallback = authRestartCallback
        DikcizLifecycle.healCallback = healCallback
        DikcizAccessibilityDemandCoordinator.remoteDemandProvider =
            remoteDemandProvider
    }

    /** Clears the shared start-retry flag; true if one was pending. */
    @Synchronized
    internal fun consumeStartRetryFlag(): Boolean {
        val wasScheduled = isControlPlaneStartRetryScheduled
        isControlPlaneStartRetryScheduled = false
        return wasScheduled
    }

    /**
     * Pure attach transition: attach the delegate, restore the
     * process callbacks a stop-decision destroy cleared, and
     * consume any pending start retry. [StartDrive.ATTACHED]
     * means a retry was pending and the caller must cancel the
     * posted retry runnable and drive the attached start path
     * now; with no retry pending the activity's own start path
     * (after the first frame) drives start as before.
     */
    @Synchronized
    internal fun onUiAttachedCore(delegate: UiDelegate): StartDrive {
        attachUiDelegate(delegate)
        installProcessCallbacks()
        return if (consumeStartRetryFlag()) {
            StartDrive.ATTACHED
        } else {
            StartDrive.NONE
        }
    }

    /**
     * Pure destroy transition: identity-guarded detach, the
     * stop-rule decision, process-callback restore on a
     * keep-running destroy, and start-retry ownership. Only the
     * current delegate's destroy (or a destroy with no delegate
     * attached) owns the pending retry; a stale destroy behind
     * an attached replacement must not consume the replacement
     * era's retry. A stop decision consumes the retry and
     * drives nothing. A keep-running destroy with no delegate
     * left and listeners not started drives the detached start
     * only when [serviceStartAllowed] holds — keep-running
     * solely because recreation is in flight (keepalive off /
     * latched / not default Home) must not resurrect listeners
     * headless; the replacement attach drives the attached
     * start instead.
     */
    @Synchronized
    internal fun onUiDestroyedCore(
        uiInstanceId: String,
        recreating: Boolean,
        keepaliveEnabled: Boolean,
        stopOptOutLatched: Boolean,
        isDefaultHome: Boolean,
    ): UiDestroyTransition {
        val wasCurrentDelegate = detachUiDelegate(uiInstanceId)
        val decision = stopDecision(
            StopEvent.UiDestroyed,
            uiAttached = uiAttached,
            keepaliveEnabled = keepaliveEnabled,
            stopOptOutLatched = stopOptOutLatched,
            isDefaultHome = isDefaultHome,
            recreating = recreating,
        )
        val ownsRetry = wasCurrentDelegate || !uiAttached
        val retryConsumed = ownsRetry && consumeStartRetryFlag()
        if (decision.keepRunning) {
            installProcessCallbacks()
        }
        val startDrive = when {
            !decision.keepRunning -> StartDrive.NONE
            uiAttached -> StartDrive.NONE
            controlPlanesStarted -> StartDrive.NONE
            serviceStartAllowed(
                keepaliveEnabled, stopOptOutLatched, isDefaultHome,
            ) -> StartDrive.DETACHED
            else -> StartDrive.NONE
        }
        return UiDestroyTransition(decision, startDrive, retryConsumed)
    }

    internal fun currentDelegate(): UiDelegate? = uiDelegate

    /**
     * What Home or a restart last published; null in a process where
     * neither has, where [safeMode] is only automation's fail-closed
     * default and says nothing about Home.
     */
    @Volatile
    var publishedSafeMode: Boolean? = null
        private set

    /** Publishes safe mode (activity intent / restart) and mirrors it. */
    fun publishSafeMode(value: Boolean) {
        publishedSafeMode = value
        safeMode = value
        DikcizRuntimeState.safeMode = value
        DikcizAccessibilityDemandCoordinator.setSafeMode(value)
    }

    /** Bumps the runtime identity (restart) and mirrors it. */
    @Synchronized
    fun bumpRuntimeInstanceId(): String {
        runtimeInstanceId = UUID.randomUUID().toString()
        DikcizRuntimeState.instanceId = runtimeInstanceId
        return runtimeInstanceId
    }

    /**
     * Execution gate shared by attached and detached dispatch:
     * safe mode first (recovery cells only, tap exempt as before),
     * then the detached headless allowlist, then storage gating.
     * Throws the same typed failures the activity path threw.
     */
    internal fun requireExecutable(
        command: DikcizAutomationCommand,
        storageAvailable: Boolean,
    ) {
        // Last-good read-only (review B1): while the snapshot is
        // rendered, automation may read and navigate but never
        // mutate — config writes, file writes, shell, settings
        // sets and backup restore included, none of which may
        // overwrite the corrupt live tree without the owner's
        // explicit Keep. Read-only registry cells pass; benign
        // navigation/launch/restart types pass by name (restart
        // into Safe Mode is a recovery path). Unknown types fail
        // closed. This gate is shared by attached and detached
        // dispatch; the store gate backstops in-process writers.
        if (DikcizLastGoodGuard.isActive &&
            command.type !in LAST_GOOD_BENIGN_COMMAND_TYPES &&
            DikcizCommandRegistry.cellFor(
                command.type,
                DikcizCommandRegistry.selectors(
                    command.type, command.request,
                ),
            )?.readOnly != true
        ) {
            throw DikcizAutomationRequestException(
                DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED,
                DikcizLastGoodGuard.MESSAGE_READ_ONLY,
            )
        }
        if (safeMode &&
            command.type != DikcizAutomationControlPlane.TYPE_TAP &&
            DikcizCommandRegistry.cellFor(
                command.type,
                DikcizCommandRegistry.selectors(
                    command.type, command.request,
                ),
            )?.safeModeAllowed != true
        ) {
            throw DikcizAutomationRequestException(
                DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED,
                MESSAGE_SAFE_MODE_READ_ONLY,
            )
        }
        if (!uiAttached && command.type !in HEADLESS_COMMAND_TYPES) {
            throw DikcizAutomationRequestException(
                ERROR_UI_UNAVAILABLE, MESSAGE_UI_UNAVAILABLE,
            )
        }
        if (!storageAvailable &&
            command.type !in STORAGE_ACCESS_COMMAND_TYPES
        ) {
            throw DikcizAutomationRequestException(
                DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED,
                MESSAGE_CONFIGURATION_UNAVAILABLE,
            )
        }
    }

    /** Test-only reset of the pure core state. */
    @Synchronized
    internal fun resetCoreForTest() {
        uiDelegate = null
        safeMode = true
        DikcizLastGoodGuard.setActive(false)
        runtimeInstanceId = UUID.randomUUID().toString()
        isControlPlaneStartRetryScheduled = false
        controlPlanesStarted = false
        controlPlaneStartAttemptsRemaining =
            CONTROL_PLANE_START_ATTEMPTS
        DikcizRemoteAccessAuth.restartCallback = null
        DikcizLifecycle.healCallback = null
        DikcizAccessibilityDemandCoordinator.remoteDemandProvider =
            null
    }

    /** Test-only: forget what only this process held, so a killed and restarted process can be simulated. */
    @Synchronized
    internal fun forgetProcessForTest() {
        resetCoreForTest()
        appContext = null
        automationPlane = null
        mcpPlane = null
        // A dead process watches nothing: dropped, not stopped.
        synchronized(controlConfigFileObservers) { controlConfigFileObservers.clear() }
    }

    // ---- Android runtime state ----

    private const val LOG_TAG = "DikcizHome"
    private const val MESSAGE_SAFE_MODE_READ_ONLY =
        "safe mode only allows recovery actions"
    // Non-read-only command types that mutate nothing on disk and
    // stay available on the read-only last-good home (B1): tap to
    // launch, page navigation, scrolling, app launch, and restart
    // (including into Safe Mode, a recovery path). Long-press and
    // set-text are excluded: they open edit surfaces / write
    // widget state.
    private val LAST_GOOD_BENIGN_COMMAND_TYPES = setOf(
        DikcizAutomationControlPlane.TYPE_TAP,
        DikcizAutomationControlPlane.TYPE_SELECT_PAGE,
        DikcizAutomationControlPlane.TYPE_SCROLL_BY,
        DikcizAutomationControlPlane.TYPE_SCROLL_TO,
        DikcizAutomationControlPlane.TYPE_LAUNCH_APP,
        DikcizDeviceInspection.TYPE_RESTART,
    )
    private const val MESSAGE_CONFIGURATION_UNAVAILABLE =
        "launcher configuration is unavailable"
    private const val EVENT_CONTROL_KEEPALIVE_CHANGED =
        "control_keepalive_changed"
    private const val EVENT_CONTROL_KEEPALIVE_DISABLED =
        "control_keepalive_disabled"
    private const val EVENT_CONTROL_PLANE_SERVICE_START_FAILED =
        "control_plane_service_start_failed"
    private const val EVENT_CONTROL_PLANE_REBIND =
        "control_plane_rebind"
    private const val REASON_ACCEPT_FAILURE = "accept_failure"
    private const val REASON_LISTENER_UNHEALTHY = "listener_unhealthy"
    private const val REASON_TSNET_MCP_BACKEND_DEAD =
        "tsnet_mcp_backend_dead"
    private const val REASON_ADDRESS_RETURNED = "address_returned"
    private const val REASON_MANUAL_HEAL = "manual_heal"
    private const val CONTROL_PLANE_HEALTH_GRACE_MILLISECONDS = 5_000L
    private const val CONTROL_PLANE_HEAL_MINIMUM_INTERVAL_MILLISECONDS =
        30_000L
    private const val REMOTE_AUTH_RESTART_DELAY_MILLISECONDS = 750L
    private const val CONTROL_PLANE_START_ATTEMPTS = 3
    private const val CONTROL_PLANE_RECOVERY_RETRY_DELAY_MILLISECONDS =
        30_000L
    private const val CONTROL_PLANE_START_RETRY_DELAY_MILLISECONDS = 500L
    private const val CONTROL_PORTS_RESTART_DELAY_MILLISECONDS = 500L
    private const val BACKGROUND_POLL_INTERVAL_MS = 10_000L
    private const val KEY_KEEPALIVE_ENABLED = "keepaliveEnabled"
    private const val KEY_KEEPALIVE_RUNNING = "keepaliveRunning"
    private const val KEY_LISTENERS_RUNNING = "listenersRunning"

    // Lazy so the pure core (stop rules, gates, delegate
    // identity) is JVM-unit-testable without Android stubs.
    private val mainHandler: Handler by lazy {
        Handler(Looper.getMainLooper())
    }

    @Volatile
    private var appContext: Context? = null

    lateinit var homeConfigStore: HomeConfigStore
        private set
    lateinit var logger: DikcizLogger
        private set
    lateinit var remoteAccessAuth: DikcizRemoteAccessAuth
        private set
    lateinit var controlPorts: DikcizControlPorts
        private set

    val tsnetSupervisor = DikcizTsnetSupervisor()

    private var automationPlane: DikcizAutomationControlPlane? = null
    private var mcpPlane: DikcizMcpControlPlane? = null
    private var serverVersion: String = BuildConfig.VERSION_NAME

    // Listener/watchdog state shared with the attached activity
    // path (the activity reads/writes these through delegating
    // properties so attached behaviour is unchanged).
    @Volatile var controlPlanesStarted = false
    @Volatile var controlPlanesStartedAtElapsed = 0L
    @Volatile var lastControlPlaneHealAtElapsed = 0L
    @Volatile var controlPlaneStartAttemptsRemaining =
        CONTROL_PLANE_START_ATTEMPTS
    @Volatile var controlPlaneDegradedNotified = false
    @Volatile var isControlPlaneStartRetryScheduled = false
    @Volatile var appliedControlPorts: DikcizControlPortsStatus? = null
    @Volatile var controlConfigFingerprint: String? = null
    @Volatile var controlConfigurationPollScheduled = false
    val controlPlaneHealTimes = mutableListOf<Long>()
    val controlConfigFileObservers =
        mutableListOf<ControlConfigurationFileObserver>()

    /** Process-scoped poll executor; never shut down on UI destroy. */
    val pollExecutor: ExecutorService by lazy {
        Executors.newSingleThreadExecutor()
    }

    private val privilegedShell = DikcizPrivilegedShell()
    private val deviceFiles by lazy {
        DikcizDeviceFiles(requireContext(), logger)
    }
    private val nativeData by lazy {
        DikcizNativeData(requireContext(), logger)
    }

    private var networkCallback: ConnectivityManager.NetworkCallback? =
        null
    private var detachedPollScheduled = false
    private var headlessAttached = false

    /**
     * The remote-auth restart callback owned by the runtime
     * (registered in [init], on every UI attach, and after a
     * keep-running UI destroy — a stop-decision destroy clears
     * it, and the next attach restores it). Pause stops tsnet
     * and restarts the loopback planes
     * so auth fails closed; resume clears any tsnet retry block
     * latched while paused, then restarts.
     */
    val authRestartCallback: () -> Unit = {
        mainHandler.postDelayed({
            val authStatus = remoteAccessAuth.status()
            if (authStatus.enabled && authStatus.valid) {
                tsnetSupervisor.resetNonTransientBlock()
            }
            restartControlPlanes()
        }, REMOTE_AUTH_RESTART_DELAY_MILLISECONDS)
    }

    /** listenerHeal callback owned by the runtime. */
    val healCallback: () -> JSONObject = {
        mainHandler.post {
            synchronized(controlPlaneHealTimes) {
                controlPlaneHealTimes.clear()
            }
            DikcizLifecycleHealth.degraded = false
            controlPlaneDegradedNotified = false
            tsnetSupervisor.resetNonTransientBlock()
            healControlPlanes(REASON_MANUAL_HEAL)
        }
        publishLifecycleHealth()
        DikcizLifecycleHealth.document(owner = true)
    }

    /** Accessibility remote-demand provider owned by the runtime. */
    val remoteDemandProvider: () -> Int = {
        automationPlane?.accessibilityDemandCount() ?: 0
    }

    fun requireContext(): Context =
        checkNotNull(appContext) { "runtime not initialised" }

    val isInitialised: Boolean
        get() = appContext != null

    /**
     * Lazy process-entry initialisation: constructs state only.
     * Never starts sockets, tsnet, observers, the network
     * callback or the keepalive service.
     */
    @Synchronized
    fun init(context: Context) {
        if (appContext != null) return
        val application = context.applicationContext
        appContext = application
        homeConfigStore = HomeConfigStore(application)
        logger = DikcizLogger(LOG_TAG, homeConfigStore.logDirectory)
        val configurationDirectory =
            checkNotNull(homeConfigStore.configurationFile.parentFile)
        remoteAccessAuth = DikcizRemoteAccessAuth(
            application.filesDir, configurationDirectory, logger,
        )
        controlPorts = DikcizControlPorts(
            application.filesDir, configurationDirectory, logger,
        )
        DikcizRuntimeState.instanceId = runtimeInstanceId
        DikcizRuntimeState.safeMode = safeMode
        installProcessCallbacks()
        DikcizAccessibilityDemandCoordinator.setSafeMode(safeMode)
        attachLocalCommands()
    }

    private fun attachLocalCommands() {
        DikcizLocalCommands.attach(
            runtimeInstanceId,
            { request, actor, access, readOnly, executionId ->
                DikcizOperations.withActor(actor.label) {
                    ensurePlanes().first.executeLocalCommand(
                        request, readOnly = readOnly,
                        verifiedAccess = access, actor = actor,
                        executionId = executionId,
                    )
                }
            },
            ::responseSent,
        )
    }

    /**
     * Attaches process state headless commands need (operations/
     * audit, event journal, lifecycle) on first listener start or
     * headless dispatch — not at process entry.
     */
    @Synchronized
    private fun ensureHeadlessAttached() {
        if (headlessAttached) return
        headlessAttached = true
        val context = requireContext()
        DikcizOperations.attach(context)
        DikcizEventJournal.attach(context)
        DikcizLifecycle.attach(context)
    }

    /** Constructs the planes (no sockets) on first use. */
    @Synchronized
    fun ensurePlanes(
        version: String = serverVersion,
    ): Pair<DikcizAutomationControlPlane, DikcizMcpControlPlane> {
        serverVersion = version
        automationPlane?.let { automation ->
            mcpPlane?.let { return automation to it }
        }
        ensureHeadlessAttached()
        val context = requireContext()
        val automation = DikcizAutomationControlPlane(
            mainHandler, this, logger, remoteAccessAuth,
        )
        val mcp = DikcizMcpControlPlane(
            mainHandler, this, logger, remoteAccessAuth,
            { request, authorization, readOnly, remote, verifiedAccess ->
                // Transport already resolved this credential
                // once at the MCP gate; thread it through so
                // dispatch does not resolve (bcrypt) again.
                // Currency is re-checked in the pipeline.
                automation.executeLocalCommand(
                    request, authorization, readOnly, remote,
                    verifiedAccess = verifiedAccess,
                    transport = "mcp",
                )
            },
            DikcizMcpResources(context.assets, logger),
            serverVersion = serverVersion,
        )
        val healOnAcceptFailure: () -> Unit = {
            mainHandler.post { healControlPlanes(REASON_ACCEPT_FAILURE) }
        }
        automation.onAcceptFailure = healOnAcceptFailure
        mcp.onAcceptFailure = healOnAcceptFailure
        automation.onClientsChanged = {
            DikcizAccessibilityDemandCoordinator.syncAsync(context)
        }
        automationPlane = automation
        mcpPlane = mcp
        return automation to mcp
    }

    val automationControlPlane: DikcizAutomationControlPlane
        get() = ensurePlanes().first
    val mcpControlPlane: DikcizMcpControlPlane
        get() = ensurePlanes().second

    fun listenersRunning(): Boolean =
        controlPlanesStarted &&
            (automationPlane?.isListening() == true) &&
            (mcpPlane?.isListening() == true)

    fun controlPlanesHealthy(): Boolean {
        if (!controlPlanesStarted) return false
        if (SystemClock.elapsedRealtime() -
            controlPlanesStartedAtElapsed <
            CONTROL_PLANE_HEALTH_GRACE_MILLISECONDS
        ) {
            return true
        }
        return automationPlane?.isListening() == true &&
            mcpPlane?.isListening() == true
    }

    fun isDefaultHome(): Boolean = runCatching {
        val context = requireContext()
        val home = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
        context.packageManager.resolveActivity(home, 0)
            ?.activityInfo?.packageName == context.packageName
    }.getOrDefault(false)

    // ---- DikcizAutomationTarget ----

    override fun snapshot(): JSONObject =
        uiDelegate?.snapshot() ?: throw DikcizAutomationRequestException(
            ERROR_UI_UNAVAILABLE, MESSAGE_UI_UNAVAILABLE,
        )

    override fun hostContext(): Context = requireContext()

    override fun requiresMainThread(
        command: DikcizAutomationCommand,
    ): Boolean {
        // Detached non-headless commands fail fast on the caller
        // thread instead of hopping to main first.
        if (!uiAttached && command.type !in HEADLESS_COMMAND_TYPES) {
            return false
        }
        return command.type !in BACKGROUND_COMMAND_TYPES
    }

    override fun execute(command: DikcizAutomationCommand): JSONObject {
        requireExecutable(
            command,
            // Fail closed if storage state cannot be read.
            storageAvailable = runCatching {
                homeConfigStore.hasSharedStorageAccess()
            }.getOrDefault(false),
        )
        val delegate = uiDelegate
        if (delegate != null) {
            return delegate.executeCommand(command)
        }
        return executeHeadless(command)
    }

    override fun completeResult(result: JSONObject): JSONObject =
        DikcizActivityLaunches.complete(result)

    override fun responseSent(commandType: String, result: JSONObject) {
        when (commandType) {
            DikcizDeviceInspection.TYPE_RESTART -> {
                if (result.optString("state") == "already_active") return
                // NB3: an intentional frecency_restart resets the
                // crash-loop ring; it is not a crash cycle.
                DikcizCrashLoopGuard.resetForIntentionalRestart()
                // The acknowledgement carrying the pre-bump
                // runtimeInstanceId has been delivered; bump now
                // and publish the requested mode before the UI
                // recreates, preserving restart verification.
                publishSafeMode(
                    result.optBoolean(
                        DikcizAutomationControlPlane.KEY_SAFE_MODE,
                    ),
                )
                bumpRuntimeInstanceId()
                attachLocalCommands()
                uiDelegate?.responseSentUi(commandType, result)
            }
            DikcizAutomationControlPlane.TYPE_LISTENER_KEEPALIVE_SET -> {
                // Detached opt-out stops the listeners only after
                // the response has been delivered over them.
                if (!uiAttached &&
                    !result.optBoolean(KEY_KEEPALIVE_ENABLED, true)
                ) {
                    mainHandler.post {
                        if (!uiAttached) {
                            applyStopDecision(
                                stopDecision(
                                    StopEvent.KeepaliveDisabled,
                                    uiAttached = false,
                                    keepaliveEnabled = false,
                                    stopOptOutLatched = true,
                                    isDefaultHome = isDefaultHome(),
                                ),
                            )
                        }
                    }
                }
            }
            else -> uiDelegate?.responseSentUi(commandType, result)
        }
    }

    /**
     * Headless dispatch for [HEADLESS_COMMAND_TYPES] with no UI
     * delegate. Attached dispatch delegates to the activity, so
     * these handlers only run detached (sticky FGS / destroyed
     * Home) and use application-context equivalents throughout.
     */
    private fun executeHeadless(
        command: DikcizAutomationCommand,
    ): JSONObject {
        ensureHeadlessAttached()
        // No permission-recovery UI exists headless; a typed
        // failure from the handler is the honest result and
        // propagates unwrapped.
        return DikcizActivityLaunches.capture {
            executeHeadlessLocked(command)
        }
    }

    private fun executeHeadlessLocked(
        command: DikcizAutomationCommand,
    ): JSONObject {
        val context = requireContext()
        if (command.type in DikcizFileCommands.FIELDS) {
            return deviceFiles.execute(command)
        }
        return when (command.type) {
            DikcizAutomationControlPlane.TYPE_CONTROL_STATUS ->
                DikcizControlStatus.document(
                    safeMode,
                    DikcizCommandRegistry.SAFE_MODE_TYPES,
                    emptySet(),
                    automationPlane?.port ?: 0,
                    mcpPlane?.port ?: 0,
                    automationPlane?.listenAddress
                        ?: DikcizControlPorts.DEFAULT_LISTEN_ADDRESS,
                    mcpPlane?.listenAddress
                        ?: DikcizControlPorts.DEFAULT_LISTEN_ADDRESS,
                )
            DikcizDiagnosticsCommands.TYPE_TSNET_STATUS ->
                tsnetStatusDocument(
                    includeLogs = command.request
                        .optBoolean("includeLogs", false),
                    maxLogLines = command.request
                        .optInt("maxLogLines", 50).coerceIn(1, 200),
                )
            DikcizDiagnosticsCommands.TYPE_LISTENER_STATUS ->
                listenerStatusDocument()
            DikcizDiagnosticsCommands.TYPE_LOGS_TAIL ->
                DikcizDiagnosticsCommands.logTail(
                    homeConfigStore.logDirectory,
                    DikcizDiagnosticsCommands.parseLogTailRequest(
                        command.request,
                    ),
                )
            DikcizDiagnosticsCommands.TYPE_CRASH_LOGS ->
                DikcizDiagnosticsCommands.crashLogs(
                    homeConfigStore.logDirectory,
                    File(context.filesDir, "logs"),
                    command.request.optString("name")
                        .takeIf { it.isNotBlank() },
                    command.request.optInt("maxBytes", 32_768),
                )
            DikcizDiagnosticsCommands.TYPE_BUNDLE ->
                diagnosticsBundle(command)
            DikcizAutomationControlPlane.TYPE_LISTENER_KEEPALIVE_GET ->
                listenerKeepaliveDocument()
            DikcizAutomationControlPlane.TYPE_LISTENER_KEEPALIVE_SET ->
                listenerKeepaliveSet(command)
            DikcizDeviceInspection.TYPE_DEVICE_INFO ->
                DikcizDeviceInspection.deviceInfo(
                    context, runtimeInstanceId,
                )
            DikcizAutomationControlPlane.TYPE_SHELL ->
                runShell(command)
            DikcizShellStreams.TYPE_START -> JSONObject()
            in DikcizNativeCommands.FIELDS ->
                nativeData.execute(command)
            else -> throw DikcizAutomationRequestException(
                ERROR_UI_UNAVAILABLE, MESSAGE_UI_UNAVAILABLE,
            )
        }
    }

    // detekt: boundary - any shell-backend start failure converts to a typed validation error; typed DikcizAutomationRequestException rethrows unwrapped above the generic catch
    @Suppress("TooGenericExceptionCaught", "RethrowCaughtException")
    private fun runShell(
        command: DikcizAutomationCommand,
    ): JSONObject {
        val context = requireContext()
        val shellCommand = command.request.getString(
            DikcizAutomationControlPlane.KEY_COMMAND,
        )
        val useRoot = command.request.opt(
            DikcizAutomationControlPlane.KEY_ROOT,
        ) as? Boolean ?: false
        val backend = command.request.optString(
            DikcizAutomationControlPlane.KEY_BACKEND,
        ).ifEmpty {
            if (useRoot) {
                DikcizAutomationControlPlane.BACKEND_ROOT
            } else {
                DikcizAutomationControlPlane.BACKEND_APP
            }
        }
        val executionScope: String
        val result: DikcizShellResult
        try {
            DikcizPrivilegedShell.validateOptions(command.request)
            val timeoutMilliseconds = command.request.optLong(
                DikcizAutomationControlPlane.KEY_TIMEOUT_MILLISECONDS,
                DikcizPrivilegedShell.DEFAULT_SHELL_TIMEOUT_MILLISECONDS,
            )
            val maxOutputBytes = command.request.optInt(
                DikcizPrivilegedShell.KEY_MAX_OUTPUT_BYTES,
                DikcizPrivilegedShell.DEFAULT_SHELL_OUTPUT_BYTES,
            )
            when (backend) {
                DikcizAutomationControlPlane.BACKEND_SHIZUKU -> {
                    DikcizPrivileged.attach(context)
                    DikcizPrivileged.requireShizuku(command.actor)
                    executionScope = "shizuku_shell"
                    result = DikcizShizukuClient.runShell(
                        context, shellCommand, timeoutMilliseconds,
                        maxOutputBytes,
                    )
                }
                DikcizAutomationControlPlane.BACKEND_ROOT -> {
                    if (!privilegedShell.isRootAvailable()) {
                        throw privilegedShell.rootUnavailable()
                    }
                    executionScope = DikcizPrivilegedShell.VALUE_ROOT
                    result = privilegedShell.run(
                        shellCommand, true, timeoutMilliseconds,
                        maxOutputBytes,
                    )
                }
                else -> {
                    executionScope =
                        DikcizPrivilegedShell.VALUE_APP_SANDBOX
                    result = privilegedShell.run(
                        shellCommand, false, timeoutMilliseconds,
                        maxOutputBytes,
                    )
                }
            }
        } catch (exception: DikcizAutomationRequestException) {
            throw exception
        } catch (ignored: Exception) {
            throw DikcizAutomationRequestException(
                DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED,
                "launcher shell command could not start",
            )
        }
        return JSONObject()
            .put("executionScope", executionScope)
            .put(DikcizAutomationControlPlane.KEY_BACKEND, backend)
            .put("exitCode", result.exitCode)
            .put("output", result.output)
            .put("outputTruncated", result.isOutputTruncated)
    }

    // ---- Keepalive documents / preference ----

    fun listenerKeepaliveDocument(): JSONObject {
        val status = controlPorts.status()
        return JSONObject()
            .put(
                KEY_KEEPALIVE_ENABLED,
                status.keepaliveEnabled &&
                    !DikcizControlPlaneService.stopOptOutLatched,
            )
            .put(
                KEY_KEEPALIVE_RUNNING,
                DikcizControlPlaneService.isRunning,
            )
            .put(
                KEY_LISTENERS_RUNNING,
                controlPlanesStarted && controlPlanesHealthy(),
            )
    }

    fun listenerKeepaliveSet(
        command: DikcizAutomationCommand,
    ): JSONObject {
        val enabled = command.request.getBoolean(
            DikcizAutomationControlPlane.KEY_ENABLED,
        )
        try {
            controlPorts.setKeepaliveEnabled(enabled)
        } catch (exception: DikcizControlPortsException) {
            throw DikcizAutomationRequestException(
                DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED,
                exception.message.orEmpty(),
                cause = exception,
            )
        }
        applyKeepalivePreference(enabled)
        logger.info(
            EVENT_CONTROL_KEEPALIVE_CHANGED,
            mapOf("keepalive_enabled" to enabled),
        )
        return listenerKeepaliveDocument()
    }

    /**
     * Applies a keepalive preference change now. Disabling latches
     * the opt-out and stops the FGS; listeners stay up while the
     * UI is attached and stop (after the response, for the command
     * path) when detached. Enabling is the one path that clears
     * the latch. Enabling while detached with listeners stopped
     * deliberately starts neither listeners nor FGS (the result
     * document honestly reports `listenersRunning=false`):
     * keepalive returns on the next Home attach/start, or
     * immediately for the FGS only when listeners already run.
     */
    fun applyKeepalivePreference(enabled: Boolean) {
        val context = requireContext()
        if (!enabled) {
            DikcizControlPlaneService.latchStopOptOut()
            DikcizControlPlaneService.stop(context)
            uiDelegate?.onKeepaliveDisabledUi()
        } else {
            DikcizControlPlaneService.clearStopOptOut()
            if (controlPlanesStarted) {
                DikcizControlPlaneService.ensureStarted(context, true)
            }
        }
    }

    // ---- Diagnostics documents (headless) ----

    fun tsnetStatusDocument(
        includeLogs: Boolean,
        maxLogLines: Int = 50,
    ): JSONObject {
        val context = requireContext()
        val config = DikcizTsnetNode.config(context)
        val goStatus = runCatching {
            JSONObject(DikcizTsnetNode.statusJson(context))
        }.getOrNull()
        val (lastStartError, lastStartErrorAt) =
            DikcizTsnetNode.lastStartError()
        val supervisor = tsnetSupervisor.snapshot()
        return DikcizDiagnosticsCommands.tsnetProjection(
            enabled = config.enabled,
            hostname = config.hostname,
            tags = config.tags,
            enrolled = DikcizTsnetNode.isEnrolled(context),
            compiledIn = DikcizTsnetNode.isCompiledIn(),
            supportedAbi = DikcizTsnetNode.isSupportedAbi(),
            goStatus = goStatus,
            lastStartError = lastStartError,
            lastStartErrorAt = lastStartErrorAt,
            includeLogs = includeLogs,
            maxLogLines = maxLogLines,
            goLogs = if (includeLogs) {
                runCatching {
                    JSONObject(
                        DikcizTsnetNode.logsJson(context, maxLogLines),
                    )
                }.getOrNull()
            } else {
                null
            },
            runtimeState = DikcizTsnetNode.runtimeStateSnapshot().name,
            consecutiveStartFailures = supervisor.consecutiveFailures,
            nextRetryAtElapsedMs = supervisor.nextRetryAtElapsedMs,
            retryBlocked = supervisor.retryBlocked,
        )
    }

    fun listenerStatusDocument(): JSONObject {
        val configured = controlPorts.status()
        val applied = appliedControlPorts
        val auth = remoteAccessAuth.status()
        val health = DikcizLifecycleHealth
        val websocketListening =
            automationPlane?.isListening() == true
        val mcpListening = mcpPlane?.isListening() == true
        fun plane(
            configuredPort: Int,
            appliedPort: Int?,
            listening: Boolean,
        ): JSONObject = JSONObject()
            .put("configuredPort", configuredPort)
            .put("appliedPort", appliedPort ?: JSONObject.NULL)
            .put("listening", listening)
        return JSONObject()
            .put("configuredAddress", configured.listenAddress)
            .put(
                "appliedAddress",
                applied?.listenAddress ?: JSONObject.NULL,
            )
            .put("recordValid", configured.valid)
            .put("recordState", configured.state)
            .put(
                "bindRefusedNonLoopback",
                configured.listenAddress != "127.0.0.1" &&
                    applied?.listenAddress == "127.0.0.1",
            )
            .put(
                "websocket",
                plane(
                    configured.websocketPort,
                    applied?.websocketPort, websocketListening,
                ),
            )
            .put(
                "mcp",
                plane(
                    configured.mcpPort, applied?.mcpPort, mcpListening,
                ),
            )
            .put(
                "http",
                plane(
                    configured.mcpPort, applied?.mcpPort, mcpListening,
                ).put("sharesMcpSocket", true),
            )
            .put("started", controlPlanesStarted)
            .put(
                "healthy",
                controlPlanesStarted && controlPlanesHealthy(),
            )
            .put(
                "tsnetSplitBrain",
                DikcizTsnetNode.runtimeStateSnapshot() ==
                    DikcizTsnetNode.RuntimeState.RUNNING &&
                    (!mcpListening || !websocketListening),
            )
            .put("keepalive", listenerKeepaliveDocument())
            .put(
                "watchdog",
                JSONObject()
                    .put("restarts", health.restarts)
                    .put("degraded", health.degraded)
                    .put(
                        "lastError",
                        DikcizRedaction.redactText(health.lastError),
                    )
                    .put("lastCheckAt", health.lastCheckAt)
                    .put(
                        "addressPresent",
                        health.addressPresent ?: JSONObject.NULL,
                    ),
            )
            .put(
                "remoteAuth",
                JSONObject()
                    .put("configured", auth.configured)
                    .put("enabled", auth.enabled)
                    .put("valid", auth.valid),
            )
            .put("uiAttached", uiAttached)
            .put("runtimeInstanceId", runtimeInstanceId)
    }

    private fun diagnosticsBundle(
        command: DikcizAutomationCommand,
    ): JSONObject {
        val context = requireContext()
        val actor = command.actor
        fun allowed(type: String): Boolean =
            actor != null && DikcizActorPipeline.allowsCommand(
                actor, type, JSONObject(),
            )
        val bundle = JSONObject()
            .put("generatedAt", System.currentTimeMillis())
            .put("safeMode", safeMode)
            .put(
                "application",
                DikcizDeviceInspection.application(
                    context, runtimeInstanceId,
                ),
            )
            .put("truncated", false)
        val omitted = JSONArray()
        fun component(
            name: String,
            type: String,
            include: Boolean,
            build: () -> JSONObject,
        ) {
            if (!include) {
                omitted.put(
                    JSONObject().put("component", name)
                        .put("reason", "not requested"),
                )
                return
            }
            if (!allowed(type)) {
                omitted.put(
                    JSONObject().put("component", name)
                        .put("reason", "denied for caller"),
                )
                return
            }
            bundle.put(name, build())
        }
        component(
            "listener",
            DikcizDiagnosticsCommands.TYPE_LISTENER_STATUS,
            include = true,
        ) { listenerStatusDocument() }
        component(
            "tsnet",
            DikcizDiagnosticsCommands.TYPE_TSNET_STATUS,
            include = true,
        ) {
            tsnetStatusDocument(
                includeLogs = command.request
                    .optBoolean("includeTsnetLogs", false),
            )
        }
        component(
            "logs",
            DikcizDiagnosticsCommands.TYPE_LOGS_TAIL,
            include = command.request.optBoolean("includeLogs", true),
        ) {
            DikcizDiagnosticsCommands.logTail(
                homeConfigStore.logDirectory,
                DikcizDiagnosticsCommands.LogTailRequest(
                    maxLines = 100, maxBytes = 65_536,
                ),
            )
        }
        component(
            "crash",
            DikcizDiagnosticsCommands.TYPE_CRASH_LOGS,
            include = command.request.optBoolean("includeCrash", true),
        ) {
            val list = DikcizDiagnosticsCommands.crashLogs(
                homeConfigStore.logDirectory,
                File(context.filesDir, "logs"),
                name = null, maxBytes = 16_384,
            )
            val newest = list.optJSONArray("crashes")
                ?.optJSONObject(0)?.optString("name")
            if (newest.isNullOrBlank()) {
                list
            } else {
                DikcizDiagnosticsCommands.crashLogs(
                    homeConfigStore.logDirectory,
                    File(context.filesDir, "logs"),
                    name = newest, maxBytes = 16_384,
                )
            }
        }
        component(
            "accessibilityDemand",
            DikcizDiagnosticsCommands.TYPE_LISTENER_STATUS,
            include = true,
        ) { DikcizAccessibilityDemandCoordinator.diagnostics() }
        component(
            "iconCache",
            DikcizDiagnosticsCommands.TYPE_LISTENER_STATUS,
            include = true,
        ) { DikcizAppIconCache.shared(context).stats() }
        bundle.put("omitted", omitted)
        return DikcizDiagnosticsCommands.enforceBundleCap(bundle)
    }

    // ---- Lifecycle: start / stop / heal / restart ----

    /**
     * Activity attach: restore the process callbacks (a
     * stop-decision destroy cleared them; `init` early-returns
     * in the same process, so attach is the restore point),
     * cancel the detached poll chain (the activity chain takes
     * over on start) and make sure the planes exist. Normally
     * does not start listeners — the activity start path does
     * that after the first frame, as before — but a start retry
     * pending from the detached era is cancelled and the
     * attached start path driven immediately, so the shared
     * retry flag cannot strand the listeners while Home is open.
     */
    fun onUiAttached(delegate: UiDelegate, serverVersion: String) {
        val startDrive = onUiAttachedCore(delegate)
        ensurePlanes(serverVersion)
        DikcizAccessibilityDemandCoordinator.syncAsync(
            requireContext(),
        )
        if (startDrive == StartDrive.ATTACHED) {
            // Cancel the stale posted retry before driving start:
            // the drive may schedule a fresh retry on the same
            // runnable, which must not be removed after the fact.
            mainHandler.removeCallbacks(retryStartRunnable)
            delegate.startControlPlanesUi()
        }
        mainHandler.post {
            if (uiAttached) {
                cancelDetachedPoll()
            }
        }
    }

    /**
     * Activity destroy: identity-guarded detach, then the
     * stop-rule table decides. Keep-running re-registers the
     * process callbacks the dying activity identity-cleared and,
     * when no delegate remains, starts the detached watchdog. A
     * pending start retry is consumed by the transition (never
     * left for a runnable the dying activity removed) and the
     * detached start is re-driven when keepalive still owes
     * headless listeners.
     */
    fun onUiDestroyed(
        uiInstanceId: String,
        recreating: Boolean,
    ): StopDecision {
        val transition = onUiDestroyedCore(
            uiInstanceId = uiInstanceId,
            recreating = recreating,
            keepaliveEnabled =
                runCatching { controlPorts.status().keepaliveEnabled }
                    .getOrDefault(false),
            stopOptOutLatched =
                DikcizControlPlaneService.stopOptOutLatched,
            isDefaultHome = isDefaultHome(),
        )
        if (transition.retryConsumed) {
            mainHandler.removeCallbacks(retryStartRunnable)
        }
        val decision = transition.decision
        if (decision.keepRunning) {
            registerProcessCallbacks()
            if (!uiAttached && controlPlanesStarted) {
                // Refresh the ongoing notification to the detached
                // wording and keep the watchdog running headless.
                DikcizControlPlaneService.setListenersRunning(
                    requireContext(), listenersRunning(),
                    forceRefresh = true,
                )
                scheduleDetachedPoll()
            }
            if (transition.startDrive == StartDrive.DETACHED) {
                // Destroyed before the activity start path ran (or
                // with a start retry pending): keepalive still
                // owes headless listeners. A recreating activity
                // re-attaches first and the posted check then
                // no-ops; the stop-rule guard is re-read at fire
                // time so an opt-out in between still wins.
                mainHandler.post {
                    if (!uiAttached && detachedStartAllowed()) {
                        startControlPlanes()
                    }
                }
            }
        }
        // A stop decision is applied by the caller after its
        // identity-guarded tsnet stop, so the guarded stop still
        // precedes the plane stops exactly as before T3-1.
        return decision
    }

    private fun registerProcessCallbacks() {
        installProcessCallbacks()
        DikcizAccessibilityDemandCoordinator.syncAsync(
            requireContext(),
        )
    }

    /**
     * Stop-rule guard for runtime-driven detached starts (the
     * destroy re-drive and the start-retry runnable): keepalive
     * enabled, no stop latch, still default Home, re-read at
     * fire time. Explicit heal/auth-restart detached starts keep
     * their existing semantics and do not route through here.
     */
    private fun detachedStartAllowed(): Boolean = serviceStartAllowed(
        keepaliveEnabled =
            runCatching { controlPorts.status().keepaliveEnabled }
                .getOrDefault(false),
        stopOptOutLatched =
            DikcizControlPlaneService.stopOptOutLatched,
        isDefaultHome = isDefaultHome(),
    )

    /** Notification Stop / keepalive opt-out from the service. */
    fun onKeepaliveDisabledFromService() {
        logger.info(EVENT_CONTROL_KEEPALIVE_DISABLED)
        val decision = stopDecision(
            StopEvent.KeepaliveDisabled,
            uiAttached = uiAttached,
            keepaliveEnabled = false,
            stopOptOutLatched = true,
            isDefaultHome = isDefaultHome(),
        )
        if (uiAttached) {
            uiDelegate?.onKeepaliveDisabledUi()
        } else {
            applyStopDecision(decision)
        }
    }

    /** FGS timeout (Android 15+): stop cleanly per the table. */
    fun onFgsTimeout() {
        val decision = stopDecision(
            StopEvent.FgsTimeout,
            uiAttached = uiAttached,
            keepaliveEnabled =
                runCatching { controlPorts.status().keepaliveEnabled }
                    .getOrDefault(false),
            stopOptOutLatched =
                DikcizControlPlaneService.stopOptOutLatched,
            isDefaultHome = isDefaultHome(),
        )
        if (!uiAttached) {
            applyStopDecision(decision)
        }
    }

    /**
     * Keepalive service started (sticky restart or explicit
     * request). Attached: the activity start path runs, as
     * before. Detached: re-check keepalive + stop latch +
     * default Home before starting listeners/tsnet headless.
     */
    fun onControlPlaneServiceStarted() {
        val delegate = uiDelegate
        if (delegate != null) {
            delegate.onControlPlaneServiceStartedUi()
            return
        }
        val keepaliveEnabled =
            runCatching { controlPorts.status().keepaliveEnabled }
                .getOrDefault(false)
        if (!serviceStartAllowed(
                keepaliveEnabled,
                DikcizControlPlaneService.stopOptOutLatched,
                isDefaultHome(),
            )
        ) {
            DikcizControlPlaneService.stop(requireContext())
            return
        }
        mainHandler.post {
            if (!uiAttached) startControlPlanes()
        }
    }

    /** Power mode off: listeners, Tailscale, the keepalive and automation services all stop now. */
    fun stopForPowerOff() {
        // Nothing has been initialised: nothing is running.
        if (!isInitialised) return
        applyStopDecision(
            StopDecision(stopListeners = true, stopTsnet = true, stopFgs = true, stopAutomationService = true),
        )
    }

    /** Launcher handoff: stop everything atomically per the table. */
    fun stopForLauncherHandoff() {
        applyStopDecision(
            stopDecision(
                StopEvent.LauncherHandoff,
                uiAttached = uiAttached,
                keepaliveEnabled = false,
                stopOptOutLatched = false,
                isDefaultHome = isDefaultHome(),
            ),
        )
    }

    internal fun applyStopDecision(decision: StopDecision) {
        val context = requireContext()
        if (decision.latchStopOptOut) {
            DikcizControlPlaneService.latchStopOptOut()
        }
        if (decision.stopTsnet) {
            DikcizTsnetNode.stopAsync()
        }
        if (decision.stopListeners) {
            cancelDetachedPoll()
            cancelControlPlaneStartRetry()
            DikcizAutomationEventBus.setRemoteEventListener(
                context, null,
            )
            mcpPlane?.stop()
            automationPlane?.stop()
            controlPlanesStarted = false
            DikcizRuntimeState.transports = null
            stopControlObservers()
            unregisterNetworkCallback()
            DikcizControlPlaneService.setListenersRunning(
                context, false,
            )
        }
        if (decision.stopFgs) {
            DikcizControlPlaneService.stop(context)
        }
        if (decision.stopAutomationService) {
            runCatching {
                context.stopService(
                    Intent(context, DikcizAutomationService::class.java),
                )
            }
        }
        if (decision.restartListeners) {
            restartControlPlanes()
        }
        publishLifecycleHealth()
    }

    /**
     * The single start-retry runnable for both start paths
     * (attached activity bind failure and detached headless bind
     * failure share the flag, so they must share the runnable).
     * Routes by attach state at fire time: attached drives the
     * activity start path, detached drives the headless start
     * behind the stop-rule guard. Attach/destroy transitions
     * cancel it and re-drive immediately instead of waiting.
     */
    private val retryStartRunnable = Runnable {
        isControlPlaneStartRetryScheduled = false
        val delegate = uiDelegate
        if (delegate != null) {
            delegate.startControlPlanesUi()
        } else if (detachedStartAllowed()) {
            startControlPlanes()
        }
    }

    /**
     * Schedules the shared start retry after a bind failure on
     * either start path. Attempts/delay policy is runtime-owned
     * so the attached and detached paths cannot drift.
     */
    fun scheduleControlPlaneStartRetry() {
        val delay = if (controlPlaneStartAttemptsRemaining == 0) {
            CONTROL_PLANE_RECOVERY_RETRY_DELAY_MILLISECONDS
        } else {
            controlPlaneStartAttemptsRemaining -= 1
            CONTROL_PLANE_START_RETRY_DELAY_MILLISECONDS
        }
        isControlPlaneStartRetryScheduled = true
        mainHandler.postDelayed(retryStartRunnable, delay)
    }

    /** Cancels the pending start retry; true if one was pending. */
    fun cancelControlPlaneStartRetry(): Boolean {
        mainHandler.removeCallbacks(retryStartRunnable)
        return consumeStartRetryFlag()
    }

    /**
     * Detached listener start (sticky FGS / heal / restart with
     * no UI). Mirrors the activity start path: non-loopback bind
     * interlock downgrades to loopback until owner auth is
     * enabled+valid, tsnet only starts behind valid auth, and
     * the keepalive opt-out is honoured.
     */
    // detekt: boundary - detached start failures are logged with error class, not thrown into lifecycle callers
    @Suppress("TooGenericExceptionCaught")
    fun startControlPlanes() {
        try {
            startControlPlanesLocked()
        } catch (exception: RuntimeException) {
            logger.warn(
                EVENT_CONTROL_PLANE_SERVICE_START_FAILED,
                mapOf(
                    "error_class" to
                        exception.javaClass.simpleName,
                ),
            )
        }
    }

    private fun startControlPlanesLocked() {
        val context = requireContext()
        if (!DikcizPowerMode.isOn(context)) return
        ensureHeadlessAttached()
        ensureNetworkCallback()
        startControlObservers()
        scheduleDetachedPoll()
        if (isControlPlaneStartRetryScheduled) return
        if (controlPlanesStarted) {
            if (!controlPlanesHealthy()) {
                healControlPlanes(REASON_LISTENER_UNHEALTHY)
            } else if (!DikcizControlPlaneService.isRunning) {
                DikcizControlPlaneService.ensureStarted(
                    context, controlPorts.status().keepaliveEnabled,
                )
            }
            return
        }
        val (automation, mcp) = ensurePlanes()
        val configured = controlPorts.status()
        val authStatus = remoteAccessAuth.status()
        val listenerConfiguration = if (
            !controlPorts.isLoopback(configured.listenAddress) &&
            !(authStatus.enabled && authStatus.valid)
        ) {
            logger.warn(
                "control_bind_refused_non_loopback_without_auth",
                mapOf("listen_address" to configured.listenAddress),
            )
            configured.copy(
                listenAddress =
                    DikcizControlPorts.DEFAULT_LISTEN_ADDRESS,
            )
        } else {
            configured
        }
        appliedControlPorts = listenerConfiguration
        val automationStarted = automation.start(
            controlPorts.websocketEndpoint(listenerConfiguration),
        )
        val mcpStarted = mcp.start(
            controlPorts.mcpEndpoint(listenerConfiguration),
        )
        if (!automationStarted || !mcpStarted) {
            automation.stop()
            mcp.stop()
            scheduleControlPlaneStartRetry()
            return
        }
        DikcizAutomationEventBus.setRemoteEventListener(
            context, ::publishAutomationEvent,
        )
        controlPlanesStarted = true
        DikcizRuntimeState.transports = JSONObject()
            .put("listenAddress", listenerConfiguration.listenAddress)
            .put("websocketPort", listenerConfiguration.websocketPort)
            .put("mcpPort", listenerConfiguration.mcpPort)
            .put("authEnabled", authStatus.enabled)
            .put("authConfigured", authStatus.configured)
            .put("listening", true)
        controlPlanesStartedAtElapsed = SystemClock.elapsedRealtime()
        controlPlaneStartAttemptsRemaining =
            CONTROL_PLANE_START_ATTEMPTS
        DikcizLifecycleHealth.degraded = false
        publishLifecycleHealth()
        DikcizControlPlaneService.setListenersRunning(context, true)
        if (listenerConfiguration.keepaliveEnabled &&
            !DikcizControlPlaneService.stopOptOutLatched &&
            !DikcizControlPlaneService.ensureStarted(context, true)
        ) {
            logger.warn(EVENT_CONTROL_PLANE_SERVICE_START_FAILED)
        }
        startTsnetManaged()
    }

    /** Routes a restart to the attached activity path or headless. */
    // detekt: boundary - detached restart failures are logged with error class, not thrown into lifecycle callers
    @Suppress("TooGenericExceptionCaught")
    fun restartControlPlanes() {
        val delegate = uiDelegate
        if (delegate != null) {
            delegate.restartControlPlanesUi()
            return
        }
        try {
            restartControlPlanesLocked()
        } catch (exception: RuntimeException) {
            logger.warn(
                EVENT_CONTROL_PLANE_SERVICE_START_FAILED,
                mapOf(
                    "error_class" to
                        exception.javaClass.simpleName,
                ),
            )
        }
    }

    private fun restartControlPlanesLocked() {
        val context = requireContext()
        DikcizTsnetNode.stopAsync()
        DikcizControlPlaneService.setListenersRunning(context, false)
        cancelControlPlaneStartRetry()
        DikcizAutomationEventBus.setRemoteEventListener(context, null)
        mcpPlane?.stop()
        automationPlane?.stop()
        controlPlanesStarted = false
        DikcizRuntimeState.transports = null
        controlPlaneStartAttemptsRemaining =
            CONTROL_PLANE_START_ATTEMPTS
        startControlPlanes()
    }

    /** Routes a heal to the attached activity path or headless. */
    // detekt: boundary - detached heal failures are logged with error class, not thrown into lifecycle callers
    @Suppress("TooGenericExceptionCaught")
    fun healControlPlanes(reason: String) {
        val delegate = uiDelegate
        if (delegate != null) {
            delegate.healControlPlanesUi(reason)
            return
        }
        try {
            healControlPlanesLocked(reason)
        } catch (exception: RuntimeException) {
            logger.warn(
                EVENT_CONTROL_PLANE_SERVICE_START_FAILED,
                mapOf(
                    "error_class" to
                        exception.javaClass.simpleName,
                ),
            )
        }
    }

    private fun healControlPlanesLocked(reason: String) {
        if (!controlPlanesStarted) {
            startControlPlanes()
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (now - lastControlPlaneHealAtElapsed <
            CONTROL_PLANE_HEAL_MINIMUM_INTERVAL_MILLISECONDS
        ) {
            return
        }
        if (reason != REASON_MANUAL_HEAL &&
            DikcizLifecycle.degradedAfterHeals(
                controlPlaneHealTimes, now,
            )
        ) {
            DikcizLifecycleHealth.degraded = true
            DikcizLifecycleHealth.lastError = "crash_loop_guard"
            publishLifecycleHealth()
            controlPlaneDegradedNotified = true
            return
        }
        lastControlPlaneHealAtElapsed = now
        synchronized(controlPlaneHealTimes) {
            controlPlaneHealTimes += now
            controlPlaneHealTimes.removeAll { now - it > 600_000 }
        }
        DikcizLifecycleHealth.restarts += 1
        DikcizLifecycleHealth.lastError = reason
        logger.warn(
            EVENT_CONTROL_PLANE_REBIND, mapOf("reason" to reason),
        )
        restartControlPlanesLocked()
    }

    /** Explicit-enable tsnet start (detached): clears retry block. */
    fun startTsnetNode() {
        tsnetSupervisor.resetNonTransientBlock()
        startTsnetManaged()
    }

    /**
     * Single detached tsnet start path: applied ports, fresh
     * remote-auth re-check, runtime owner token, supervisor
     * outcome wiring. A "cancelled" result is superseded, never
     * a failure.
     */
    fun startTsnetManaged(
        authKey: String = "",
        allowEnrollmentAttempt: Boolean = false,
        onResult: ((String?) -> Unit)? = null,
    ) {
        val context = requireContext()
        val ports = appliedControlPorts ?: controlPorts.status()
        val authStatus = remoteAccessAuth.status()
        DikcizTsnetNode.startAsync(
            context,
            ports.mcpPort,
            ports.websocketPort,
            authKey = authKey,
            remoteAuthValid = authStatus.enabled && authStatus.valid,
            allowEnrollmentAttempt = allowEnrollmentAttempt,
            ownerToken = runtimeInstanceId,
        ) { error ->
            mainHandler.post {
                when {
                    error == null ->
                        tsnetSupervisor.onStartSucceeded()
                    error == "cancelled" -> Unit
                    else -> {
                        tsnetSupervisor.onStartFailed(
                            error, SystemClock.elapsedRealtime(),
                        )
                        if (error != "disabled") {
                            logger.warn(
                                "tsnet_node_start_failed",
                                mapOf("error_class" to error),
                            )
                        }
                    }
                }
                onResult?.invoke(error)
            }
        }
    }

    fun publishAutomationEvent(event: DikcizAutomationEvent) {
        val automation = automationPlane ?: return
        if (!automation.hasClients()) return
        automation.publish(
            DikcizAutomationControlPlane.EVENT_AUTOMATION_EVENT,
            mapOf(
                DikcizAutomationControlPlane.EVENT_FIELD_EVENT to
                    event.toDocument(),
            ),
            feedType = event.name,
        )
    }

    fun publishLifecycleHealth() {
        val configured = appliedControlPorts ?: runCatching {
            controlPorts.status()
        }.getOrNull() ?: return
        DikcizLifecycleHealth.lastCheckAt = System.currentTimeMillis()
        DikcizLifecycleHealth.websocketListening =
            automationPlane?.isListening() == true
        DikcizLifecycleHealth.mcpListening =
            mcpPlane?.isListening() == true
        DikcizLifecycleHealth.listenAddress = configured.listenAddress
        DikcizLifecycleHealth.websocketPort = configured.websocketPort
        DikcizLifecycleHealth.mcpPort = configured.mcpPort
        DikcizLifecycleHealth.configLoaded =
            uiDelegate?.configurationAvailable() ?: false
        DikcizLifecycleHealth.journalWritable = runCatching {
            File(requireContext().filesDir, "control").canWrite()
        }.getOrDefault(false)
        DikcizLifecycleHealth.addressPresent =
            configuredAddressPresent(configured.listenAddress)
    }

    private fun configuredAddressPresent(address: String): Boolean =
        runCatching {
            if (controlPorts.isLoopback(address)) return true
            java.net.NetworkInterface.getNetworkInterfaces()
                .toList().any { networkInterface ->
                    networkInterface.isUp &&
                        networkInterface.inetAddresses.toList().any {
                            it.hostAddress == address
                        }
                }
        }.getOrDefault(false)

    // ---- Watchdog poll / observers / network (detached) ----

    private val detachedPollRunnable = Runnable {
        detachedPollScheduled = false
        if (!uiAttached && controlPlanesStarted) {
            pollDetached()
        }
    }

    private fun scheduleDetachedPoll() {
        if (uiAttached || detachedPollScheduled) return
        detachedPollScheduled = true
        mainHandler.postDelayed(
            detachedPollRunnable, BACKGROUND_POLL_INTERVAL_MS,
        )
    }

    private fun cancelDetachedPoll() {
        detachedPollScheduled = false
        mainHandler.removeCallbacks(detachedPollRunnable)
    }

    // detekt: probe/boundary - fingerprint failure reuses the last fingerprint; poll failure is logged and rescheduled in finally
    @Suppress("TooGenericExceptionCaught")
    private fun pollDetached() {
        pollExecutor.execute {
            val fingerprint =
                if (!homeConfigStore.hasSharedStorageAccess()) {
                    controlConfigFingerprint
                } else {
                    try {
                        val root =
                            homeConfigStore.configurationFile.parentFile
                        val directory = File(
                            root,
                            DikcizRemoteAccessAuth
                                .CONTROL_DIRECTORY_NAME,
                        )
                        directoryFingerprint(directory)
                    } catch (ignored: RuntimeException) {
                        controlConfigFingerprint
                    }
                }
            mainHandler.post {
                if (uiAttached || !controlPlanesStarted) {
                    return@post
                }
                try {
                    pollDetachedOnMain(fingerprint)
                } catch (exception: RuntimeException) {
                    logger.warn(
                        EVENT_CONTROL_PLANE_SERVICE_START_FAILED,
                        mapOf(
                            "error_class" to
                                exception.javaClass.simpleName,
                        ),
                    )
                } finally {
                    if (!uiAttached && controlPlanesStarted) {
                        scheduleDetachedPoll()
                    }
                }
            }
        }
    }

    private fun pollDetachedOnMain(fingerprint: String?) {
        publishLifecycleHealth()
        // Stop-rule exits that can happen while detached:
        // keepalive opted out, or another launcher became Home.
        val keepaliveEnabled = controlPorts.status().keepaliveEnabled
        if (!keepaliveEnabled ||
            DikcizControlPlaneService.stopOptOutLatched
        ) {
            applyStopDecision(
                stopDecision(
                    StopEvent.KeepaliveDisabled,
                    uiAttached = false,
                    keepaliveEnabled = keepaliveEnabled,
                    stopOptOutLatched =
                        DikcizControlPlaneService.stopOptOutLatched,
                    isDefaultHome = isDefaultHome(),
                ),
            )
            return
        }
        if (!isDefaultHome()) {
            applyStopDecision(
                stopDecision(
                    StopEvent.DefaultHomeLostBackgrounded,
                    uiAttached = false,
                    keepaliveEnabled = keepaliveEnabled,
                    stopOptOutLatched = false,
                    isDefaultHome = false,
                ),
            )
            return
        }
        val watchdogAction = evaluateTsnetWatchdog()
        if (watchdogAction !=
            DikcizTsnetSupervisor.Action.HEAL_LOOPBACK_LISTENERS &&
            !DikcizControlPlaneService.isRunning
        ) {
            DikcizControlPlaneService.ensureStarted(
                requireContext(), keepaliveEnabled,
            )
        }
        if (fingerprint != controlConfigFingerprint) {
            controlConfigFingerprint = fingerprint
            replaceControlObservers()
            scheduleControlConfigurationRefresh()
        }
    }

    private fun evaluateTsnetWatchdog():
        DikcizTsnetSupervisor.Action {
        val context = requireContext()
        val config = DikcizTsnetNode.config(context)
        val authStatus = remoteAccessAuth.status()
        val action = tsnetSupervisor.evaluateWatchdog(
            nowElapsedMs = SystemClock.elapsedRealtime(),
            tsnetEnabled = config.enabled,
            tsnetEnrolled = DikcizTsnetNode.isEnrolled(context),
            remoteAuthValid = authStatus.enabled && authStatus.valid,
            tsnetState = DikcizTsnetNode.runtimeStateSnapshot(),
            mcpListening = mcpPlane?.isListening() == true,
            wsListening = automationPlane?.isListening() == true,
            listenersDegraded = DikcizLifecycleHealth.degraded,
        )
        when (action) {
            DikcizTsnetSupervisor.Action.HEAL_LOOPBACK_LISTENERS -> {
                if (controlPlanesStarted) {
                    if (tsnetSupervisor.snapshot()
                        .splitBrainDetected
                    ) {
                        logger.warn(REASON_TSNET_MCP_BACKEND_DEAD)
                        healControlPlanes(
                            REASON_TSNET_MCP_BACKEND_DEAD,
                        )
                    } else {
                        healControlPlanes(REASON_LISTENER_UNHEALTHY)
                    }
                }
            }
            DikcizTsnetSupervisor.Action.START_TSNET -> {
                if (controlPlanesStarted) startTsnetManaged()
            }
            DikcizTsnetSupervisor.Action.NONE -> Unit
        }
        return action
    }

    fun startControlObservers() {
        if (homeConfigStore.hasSharedStorageAccess() &&
            controlConfigFileObservers.isEmpty()
        ) {
            replaceControlObservers()
        }
    }

    fun replaceControlObservers() {
        synchronized(controlConfigFileObservers) {
            controlConfigFileObservers.forEach(
                ControlConfigurationFileObserver::stopWatching,
            )
            controlConfigFileObservers.clear()
            val root =
                homeConfigStore.configurationFile.parentFile ?: return
            listOf(
                root,
                File(
                    root,
                    DikcizRemoteAccessAuth.CONTROL_DIRECTORY_NAME,
                ),
            ).filter(File::isDirectory).forEach { directory ->
                controlConfigFileObservers +=
                    ControlConfigurationFileObserver(
                        directory,
                        ::scheduleControlConfigurationRefresh,
                    ).also(
                        ControlConfigurationFileObserver::startWatching,
                    )
            }
        }
    }

    private fun stopControlObservers() {
        synchronized(controlConfigFileObservers) {
            controlConfigFileObservers.forEach(
                ControlConfigurationFileObserver::stopWatching,
            )
            controlConfigFileObservers.clear()
        }
    }

    /**
     * Control-record change: attached routes to the activity
     * refresh, detached refreshes here after the same delay so a
     * response in flight flushes before listeners rebind.
     */
    fun scheduleControlConfigurationRefresh() {
        val delegate = uiDelegate
        if (delegate != null) {
            delegate.scheduleControlConfigurationRefreshUi()
            return
        }
        mainHandler.post {
            mainHandler.removeCallbacks(refreshRunnable)
            mainHandler.postDelayed(
                refreshRunnable,
                CONTROL_PORTS_RESTART_DELAY_MILLISECONDS,
            )
        }
    }

    private val refreshRunnable = Runnable {
        if (uiAttached) return@Runnable
        val status = controlPorts.status()
        val previous = appliedControlPorts
        if (previous != null &&
            status.listenAddress == previous.listenAddress &&
            status.websocketPort == previous.websocketPort &&
            status.mcpPort == previous.mcpPort
        ) {
            return@Runnable
        }
        restartControlPlanes()
    }

    /** Same fingerprint shape as the activity poll (name:length:mtime). */
    private fun directoryFingerprint(directory: File): String =
        directory.listFiles().orEmpty()
            .sortedBy(File::getName)
            .joinToString("|") { file ->
                "${file.name}:${file.length()}:${file.lastModified()}"
            }

    fun ensureNetworkCallback() {
        if (networkCallback != null) return
        val context = requireContext()
        val manager = context.getSystemService(
            ConnectivityManager::class.java,
        ) ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                mainHandler.post { onNetworkChanged() }
            }

            override fun onLinkPropertiesChanged(
                network: Network,
                linkProperties: android.net.LinkProperties,
            ) {
                mainHandler.post { onNetworkChanged() }
            }

            override fun onLost(network: Network) {
                mainHandler.post { publishLifecycleHealth() }
            }
        }
        networkCallback = callback
        runCatching {
            manager.registerNetworkCallback(
                NetworkRequest.Builder().build(), callback,
            )
        }.onFailure {
            // Not registered: clear the latch so a later ensure
            // retries instead of believing the callback is live.
            if (networkCallback === callback) networkCallback = null
        }
    }

    private fun unregisterNetworkCallback() {
        val callback = networkCallback ?: return
        networkCallback = null
        runCatching {
            requireContext().getSystemService(
                ConnectivityManager::class.java,
            )?.unregisterNetworkCallback(callback)
        }
    }

    private fun onNetworkChanged() {
        val delegate = uiDelegate
        if (delegate != null) {
            delegate.onNetworkChangedUi()
            return
        }
        if (!controlPlanesStarted) return
        publishLifecycleHealth()
        val context = requireContext()
        if (DikcizTsnetNode.config(context).enabled &&
            DikcizTsnetNode.isEnrolled(context) &&
            tsnetSupervisor.onNetworkChanged(
                SystemClock.elapsedRealtime(),
            )
        ) {
            evaluateTsnetWatchdog()
        }
        val configured = controlPorts.status()
        if (controlPorts.isLoopback(configured.listenAddress)) return
        if (!configuredAddressPresent(configured.listenAddress)) return
        val applied = appliedControlPorts
        if (!controlPlanesHealthy() ||
            applied?.listenAddress != configured.listenAddress
        ) {
            healControlPlanes(REASON_ADDRESS_RETURNED)
        }
    }

    /** File observer for the control-configuration directories. */
    internal class ControlConfigurationFileObserver(
        directory: File,
        private val onConfigurationChange: () -> Unit,
    ) : FileObserver(directory.absolutePath, FILE_EVENTS) {
        override fun onEvent(event: Int, path: String?) {
            if (path == null) return
            onConfigurationChange()
        }

        companion object {
            private const val FILE_EVENTS = CLOSE_WRITE or
                MOVED_TO or DELETE or CREATE
        }
    }
}
