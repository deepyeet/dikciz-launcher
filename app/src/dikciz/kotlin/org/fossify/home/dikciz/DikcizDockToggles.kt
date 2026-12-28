package org.fossify.home.dikciz

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.provider.Settings
import org.json.JSONObject

/**
 * Quick-toggle registry for the configurable bottom chrome row
 * (0.61.0). Each toggle reads its state from ground truth at render
 * time — never a cached assumption — and reports honestly when the
 * platform or a missing grant makes it read-only or unavailable.
 *
 * Toggles that can cut the owner's remote control path (MCP remote
 * auth, tsnet) are marked [requiresConfirm]; the dock UI confirms
 * before turning them off, and the tile itself is the local
 * re-enable path, which never depends on MCP being up. The MCP
 * tile is a pause/resume switch, not a revocation: pausing keeps
 * every access token intact (auth resolves nobody while paused)
 * and both directions restart the listeners/tsnet, so an
 * off/on cycle is also the listener reboot path.
 */
internal enum class DikcizDockToggle(
    val persistedValue: String,
    val label: String,
    /** Short text shown under the dock tile icon (0.65.0). */
    val shortLabel: String,
    val requiresConfirm: Boolean = false,
) {
    Mcp("mcp", "MCP", "MCP", requiresConfirm = true),
    Tsnet("tsnet", "Tailscale", "Tailnet", requiresConfirm = true),
    AccessibilityGate("accessibilityGate", "Accessibility", "Access"),
    NotificationGate("notificationGate", "Notifications", "Notif"),
    DoNotDisturb("doNotDisturb", "Do Not Disturb", "DND"),
    Flashlight("flashlight", "Flashlight", "Torch"),
    SafeMode("safeMode", "Safe mode", "Safe"),
    // 0.93.0 Shizuku shell-uid bridge. Tap toggles the
    // phone-only owner gate (the kill switch; never depends on
    // MCP), long-press opens the Shizuku manager. No confirm on
    // disable: turning it off is the safe direction.
    Shizuku("shizuku", "Shizuku", "Shizuku"),
    // 0.93.0 Termux bridge switch. Tap toggles the phone-only
    // bridge gate, long-press opens Bridges settings. Live
    // state carries variant/permission; allow-external-apps is
    // inside Termux's private config and honestly reported as
    // unverifiable before a run.
    Termux("termux", "Termux", "Termux"),
    // 0.98.0 Tasker general bridge switch. Tap toggles the
    // phone-only bridge gate, long-press opens Tasker (Bridges
    // settings when not installed). Picker-only: not seeded into
    // existing layouts and not in the fresh defaults; the owner
    // adds it from the dock editor / chrome_set. No confirm on
    // disable: turning it off is the kill switch.
    Tasker("tasker", "Tasker", "Tasker"),
    // Connectivity-check profile switch: tap flips the
    // captive-portal probe endpoints between the China
    // (google.cn) profile and rest-of-world (delete-to-stock)
    // through the Shizuku shell route; long-press shows the
    // full Settings.Global read-back. Picker-only like
    // Tasker: not seeded into existing layouts and not in
    // the fresh defaults or the bridge seed list. No
    // confirm: flipping back is one tap and neither profile
    // cuts remote control.
    Connectivity("connectivityCheck", "Connectivity check", "NetCheck"),
    ;

    companion object {
        fun fromPersistedValue(value: String): DikcizDockToggle? =
            entries.firstOrNull { it.persistedValue == value }
    }
}

internal enum class DikcizToggleAvailability { Available, ReadOnly, Unavailable }

internal data class DikcizToggleState(
    val toggle: DikcizDockToggle,
    /** Null when the platform will not tell us. */
    val on: Boolean?,
    val availability: DikcizToggleAvailability,
    val detail: String,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("toggle", toggle.persistedValue)
        .put("label", toggle.label)
        .put("on", on ?: JSONObject.NULL)
        .put("availability", availability.name.lowercase())
        .put("detail", detail)
        .put("requiresConfirm", toggle.requiresConfirm)
}

/** Pure state classification, unit-testable without Android. */
internal object DikcizToggleLogic {
    fun mcpState(
        configured: Boolean,
        enabled: Boolean,
        valid: Boolean,
        mcpListening: Boolean = true,
        degraded: Boolean = false,
        tsnetRunning: Boolean = false,
    ): DikcizToggleState =
        when {
            !configured -> state(
                DikcizDockToggle.Mcp, null,
                DikcizToggleAvailability.Unavailable,
                "Remote auth is not configured; set a password in launcher settings",
            )
            !valid -> state(
                DikcizDockToggle.Mcp, null,
                DikcizToggleAvailability.Unavailable,
                "Remote auth record is invalid; repair it in launcher settings",
            )
            !enabled -> state(
                DikcizDockToggle.Mcp, false,
                DikcizToggleAvailability.Available,
                "Remote MCP access paused; tokens kept, tap to resume",
            )
            else -> state(
                // B8b owner-safe semantics: keep on=true while auth is enabled so
                // requiresConfirm is never bypassed and tapping an unhealthy tile
                // cannot silently flip auth state.
                DikcizDockToggle.Mcp, true,
                DikcizToggleAvailability.Available,
                when {
                    degraded -> "MCP listeners degraded — tap to restart or pause"
                    !mcpListening && tsnetRunning ->
                        "Tailnet up, MCP listener dead — tap to restart or pause"
                    !mcpListening -> "MCP listener stopped — tap to restart or pause"
                    else -> "Remote MCP access on"
                },
            )
        }

    fun mcpNeedsRecovery(
        enabled: Boolean,
        mcpListening: Boolean,
        degraded: Boolean,
    ): Boolean = enabled && (!mcpListening || degraded)

    fun tsnetState(
        enabled: Boolean,
        enrolled: Boolean,
        compiledIn: Boolean,
        running: Boolean,
    ): DikcizToggleState = when {
        !compiledIn -> state(
            DikcizDockToggle.Tsnet, null,
            DikcizToggleAvailability.Unavailable,
            "tsnet is not compiled into this build",
        )
        !enrolled -> state(
            DikcizDockToggle.Tsnet, false,
            DikcizToggleAvailability.ReadOnly,
            "Not enrolled; enrol from launcher settings",
        )
        else -> state(
            DikcizDockToggle.Tsnet, enabled && running,
            DikcizToggleAvailability.Available,
            when {
                enabled && running -> "Tailnet node running"
                enabled -> "Enabled but not running"
                else -> "Tailnet node off"
            },
        )
    }

    fun gateState(
        toggle: DikcizDockToggle,
        gateEnabled: Boolean,
        androidEnabled: Boolean,
    ): DikcizToggleState = state(
        toggle,
        gateEnabled && androidEnabled,
        DikcizToggleAvailability.Available,
        when {
            gateEnabled && androidEnabled -> "On"
            gateEnabled -> "Gate on, Android access off; long-press for settings"
            androidEnabled -> "Android access on, Frecency gate off"
            else -> "Off"
        },
    )

    fun dndState(filter: DikcizDndFilter?, canSet: Boolean): DikcizToggleState =
        when {
            filter == null -> state(
                DikcizDockToggle.DoNotDisturb, null,
                DikcizToggleAvailability.Unavailable,
                "Android did not report the interruption filter",
            )
            !canSet -> state(
                DikcizDockToggle.DoNotDisturb,
                filter != DikcizDndFilter.All,
                DikcizToggleAvailability.ReadOnly,
                "Grant Do Not Disturb access in Android Settings to change it",
            )
            else -> state(
                DikcizDockToggle.DoNotDisturb,
                filter != DikcizDndFilter.All,
                DikcizToggleAvailability.Available,
                "Filter: ${filter.persistedValue}",
            )
        }

    fun flashlightState(hasFlash: Boolean, on: Boolean?): DikcizToggleState =
        if (!hasFlash) {
            state(
                DikcizDockToggle.Flashlight, null,
                DikcizToggleAvailability.Unavailable,
                "No camera flash on this device",
            )
        } else {
            state(
                DikcizDockToggle.Flashlight, on,
                DikcizToggleAvailability.Available,
                if (on == true) "Torch on" else "Torch off",
            )
        }

    /**
     * Shizuku tile state from the live bridge status. `on` is
     * true only when the bridge is actually ready (gate on,
     * server running as shell uid, permission granted); every
     * other state is off with the honest reason in the detail,
     * so the tile never claims ready from cache. The tile is
     * always tappable: tap toggles the owner gate, which is
     * the local kill switch and re-enable path.
     */
    fun shizukuState(status: DikcizShizukuClient.Status): DikcizToggleState =
        state(
            DikcizDockToggle.Shizuku,
            status.ready,
            DikcizToggleAvailability.Available,
            status.detail,
        )

    /**
     * Termux tile state from live observations. `on` only when
     * the bridge gate is enabled, the installed build actually
     * has the RUN_COMMAND API, and the permission is granted.
     * The Play build (no API at all) is off with the variant
     * named, never a grant dead end.
     */
    fun termuxState(
        bridgeEnabled: Boolean,
        corrupt: Boolean,
        api: DikcizBridges.TermuxApiInfo,
        permissionGranted: Boolean,
    ): DikcizToggleState {
        val detail = when {
            corrupt ->
                "Bridge state is corrupt and fails closed; " +
                    "reset it in Bridges settings"
            !bridgeEnabled ->
                "Termux bridge disabled; tap to enable on the " +
                    "phone. " + api.detail
            !api.runCommandApiAvailable -> api.detail
            !permissionGranted ->
                "Termux bridge on, RUN_COMMAND permission not " +
                    "granted; long-press for Bridges settings. " +
                    "allow-external-apps is unverifiable " +
                    "before a run"
            else ->
                "Termux bridge ready (${api.variant}); " +
                    "allow-external-apps is unverifiable " +
                    "before a run"
        }
        return state(
            DikcizDockToggle.Termux,
            bridgeEnabled && !corrupt &&
                api.runCommandApiAvailable && permissionGranted,
            DikcizToggleAvailability.Available,
            detail,
        )
    }

    /**
     * Tasker tile state from live observations. `on` only when
     * the gate is enabled, Tasker is installed and the
     * run-tasks permission is granted. Allow External Access
     * inside Tasker is unreadable, so ready still names it as
     * unverifiable rather than claiming a run will fire.
     */
    fun taskerState(
        bridgeEnabled: Boolean,
        corrupt: Boolean,
        installed: Boolean,
        permissionGranted: Boolean,
        // Cached proxy probe only (never a socket on render):
        // not_configured/down/up/unauthorized/error/unprobed.
        proxyState: String = "unprobed",
        writeEnabled: Boolean = false,
        writePrefix: String =
            DikcizBridges.DEFAULT_TASKER_WRITE_PREFIX,
    ): DikcizToggleState {
        val proxyNote = when (proxyState) {
            "up" -> " Proxy up (cached probe)."
            "down" -> " Proxy down (cached probe)."
            "not_configured" ->
                " Proxy not paired (Bridges settings)."
            "unauthorized" ->
                " Proxy token rejected; re-pair in " +
                    "Bridges settings."
            else -> ""
        } + if (writeEnabled && bridgeEnabled && !corrupt) {
            " Config writes ARMED (prefix $writePrefix; " +
                "separate gate in Bridges settings)."
        } else {
            ""
        }
        val detail = when {
            corrupt ->
                "Bridge state is corrupt and fails closed; " +
                    "reset it in Bridges settings"
            !installed ->
                "Tasker is not installed (or not visible); " +
                    "tap toggles the gate, long-press opens " +
                    "Bridges settings"
            !bridgeEnabled ->
                "Tasker bridge disabled; tap to enable on " +
                    "the phone. Any named task can then run " +
                    "for explicit-grant callers. Gate off stops " +
                    "Frecency calling the proxy; it does not " +
                    "close Tasker's 1821 listener (disable the " +
                    "TaskerMCP HTTP profile in Tasker for that)." +
                    proxyNote
            !permissionGranted ->
                "Tasker bridge on, run-tasks permission not " +
                    "granted; tap again or long-press for " +
                    "Bridges settings to grant it"
            else ->
                "Tasker bridge ready; Allow External Access " +
                    "in Tasker (Misc) is unverifiable " +
                    "before a run." + proxyNote
        }
        return state(
            DikcizDockToggle.Tasker,
            bridgeEnabled && !corrupt && installed &&
                permissionGranted,
            DikcizToggleAvailability.Available,
            detail,
        )
    }

    /**
     * Connectivity tile state from the classified
     * captive-portal profile. `on` is the China profile,
     * off is rest-of-world, and Custom/Unknown are honestly
     * neither (null). Writes need the Shizuku shell route,
     * so the tile is Available only when that route is
     * ready; otherwise it is ReadOnly and the detail still
     * names the live profile plus why it cannot flip.
     */
    fun connectivityState(
        classification: DikcizConnectivityCheck.Classification,
        shizukuReady: Boolean,
        shizukuDetail: String,
    ): DikcizToggleState {
        val profileDetail = when (classification.profile) {
            DikcizConnectivityCheck.Profile.China ->
                "China profile (google.cn probes)"
            DikcizConnectivityCheck.Profile.RestOfWorld ->
                "Rest-of-world profile (stock endpoints)"
            DikcizConnectivityCheck.Profile.Custom ->
                "Custom profile; mismatched: " +
                    classification.mismatchedKeys.joinToString()
            DikcizConnectivityCheck.Profile.Unknown ->
                "Connectivity-check profile unknown " +
                    "(Settings.Global read failed)"
        }
        val actionDetail = if (shizukuReady) {
            when (classification.profile) {
                DikcizConnectivityCheck.Profile.China ->
                    "tap for rest-of-world"
                DikcizConnectivityCheck.Profile.RestOfWorld ->
                    "tap for China"
                DikcizConnectivityCheck.Profile.Custom,
                DikcizConnectivityCheck.Profile.Unknown ->
                    "tap resets to rest-of-world"
            }
        } else {
            "read-only until the Shizuku shell route is " +
                "ready: $shizukuDetail"
        }
        return state(
            DikcizDockToggle.Connectivity,
            when (classification.profile) {
                DikcizConnectivityCheck.Profile.China -> true
                DikcizConnectivityCheck.Profile.RestOfWorld -> false
                DikcizConnectivityCheck.Profile.Custom,
                DikcizConnectivityCheck.Profile.Unknown -> null
            },
            if (shizukuReady) {
                DikcizToggleAvailability.Available
            } else {
                DikcizToggleAvailability.ReadOnly
            },
            "$profileDetail; $actionDetail",
        )
    }

    fun safeModeState(safeMode: Boolean): DikcizToggleState = state(
        DikcizDockToggle.SafeMode, safeMode,
        DikcizToggleAvailability.ReadOnly,
        if (safeMode) {
            "Safe mode is on; restart the launcher normally to leave it"
        } else {
            "Safe mode off; it is entered at launch, not toggled live"
        },
    )

    private fun state(
        toggle: DikcizDockToggle,
        on: Boolean?,
        availability: DikcizToggleAvailability,
        detail: String,
    ): DikcizToggleState = DikcizToggleState(toggle, on, availability, detail)
}

/**
 * Android-backed toggle reads/writes. The activity supplies the
 * pieces only it owns (remote auth, safe mode, tsnet ports).
 */
internal class DikcizDockToggleController private constructor(
    private val context: Context?,
    private val remoteAuthStatus: () -> DikcizRemoteAccessAuthStatus,
    private val setRemoteAuthEnabled: (Boolean) -> Unit,
    private val safeMode: () -> Boolean,
    private val restartTsnet: () -> Unit,
    /**
     * Rebinds the MCP/WebSocket listeners and the tsnet node
     * (which only starts when auth is enabled+valid). Called
     * after every MCP pause/resume so pausing actually tears
     * the node down and resuming is a clean listener reboot,
     * not just a flag flip over a possibly dead listener.
     */
    private val restartControlPlanes: () -> Unit = {},
    private val mcpListening: () -> Boolean = { true },
    private val listenersDegraded: () -> Boolean = { false },
    private val tsnetRunning: () -> Boolean = { false },
    @Suppress("UNUSED_PARAMETER") privateConstructorMarker: Unit,
) {
    constructor(
        context: Context,
        remoteAuthStatus: () -> DikcizRemoteAccessAuthStatus,
        setRemoteAuthEnabled: (Boolean) -> Unit,
        safeMode: () -> Boolean,
        restartTsnet: () -> Unit,
        restartControlPlanes: () -> Unit = {},
        mcpListening: () -> Boolean = { true },
        listenersDegraded: () -> Boolean = { false },
        tsnetRunning: () -> Boolean = { false },
    ) : this(
        context = context,
        remoteAuthStatus = remoteAuthStatus,
        setRemoteAuthEnabled = setRemoteAuthEnabled,
        safeMode = safeMode,
        restartTsnet = restartTsnet,
        restartControlPlanes = restartControlPlanes,
        mcpListening = mcpListening,
        listenersDegraded = listenersDegraded,
        tsnetRunning = tsnetRunning,
        privateConstructorMarker = Unit,
    )

    @Volatile private var torchOn: Boolean = false
    private var torchCallbackRegistered = false

    private fun requireContext(): Context =
        checkNotNull(context) { "Android context is required for this toggle" }

    /**
     * Restarts the MCP/WebSocket control planes and tsnet without
     * changing remote-auth enabled state (B8b recovery action).
     */
    fun restartMcpListeners(): String {
        restartControlPlanes()
        return "Restarting MCP listeners"
    }

    /** Tiles whose feature only exists with Power mode on say so instead of pretending to work. */
    private fun powerOffState(toggle: DikcizDockToggle): DikcizToggleState? =
        if (toggle in NEEDS_POWER_MODE && !DikcizPowerMode.isOn()) {
            DikcizToggleState(toggle, false, DikcizToggleAvailability.Unavailable, DikcizPowerMode.OFF_MESSAGE)
        } else {
            null
        }

    fun state(toggle: DikcizDockToggle): DikcizToggleState = powerOffState(toggle) ?: when (toggle) {
        DikcizDockToggle.Mcp -> {
            val status = remoteAuthStatus()
            DikcizToggleLogic.mcpState(
                configured = status.configured,
                enabled = status.enabled,
                valid = status.valid,
                mcpListening = mcpListening(),
                degraded = listenersDegraded(),
                tsnetRunning = tsnetRunning(),
            )
        }
        DikcizDockToggle.Tsnet -> {
            val appContext = requireContext()
            val status = runCatching {
                JSONObject(DikcizTsnetNode.statusJson(appContext))
            }.getOrNull()
            DikcizToggleLogic.tsnetState(
                enabled = DikcizTsnetNode.config(appContext).enabled,
                enrolled = DikcizTsnetNode.isEnrolled(appContext),
                compiledIn = DikcizTsnetNode.isCompiledIn(),
                running = status?.optBoolean("running") ?: false,
            )
        }
        DikcizDockToggle.AccessibilityGate -> DikcizToggleLogic.gateState(
            toggle,
            gateEnabled = DikcizPrivileged.state().accessibility.enabled,
            androidEnabled = androidAccessibilityEnabled(),
        )
        DikcizDockToggle.NotificationGate -> DikcizToggleLogic.gateState(
            toggle,
            gateEnabled = DikcizPrivileged.state().notification.enabled,
            androidEnabled = androidNotificationListenerEnabled(),
        )
        DikcizDockToggle.DoNotDisturb -> {
            val appContext = requireContext()
            DikcizToggleLogic.dndState(
                filter = DikcizDnd.currentFilter(appContext),
                canSet = DikcizDnd.policyAccessGranted(appContext),
            )
        }
        DikcizDockToggle.Flashlight -> {
            registerTorchCallback()
            DikcizToggleLogic.flashlightState(flashCameraId() != null, torchOn)
        }
        DikcizDockToggle.SafeMode ->
            DikcizToggleLogic.safeModeState(safeMode())
        DikcizDockToggle.Shizuku ->
            DikcizToggleLogic.shizukuState(
                DikcizShizukuClient.status(requireContext()),
            )
        DikcizDockToggle.Tasker -> {
            val appContext = requireContext()
            DikcizBridges.attach(appContext)
            DikcizTaskerProxy.attach(appContext)
            DikcizToggleLogic.taskerState(
                bridgeEnabled =
                    DikcizBridges.state().tasker.enabled,
                corrupt = DikcizBridges.isCorrupt(),
                installed = DikcizBridgeCommands
                    .installedTaskerPackage(appContext) != null,
                permissionGranted = appContext.checkSelfPermission(
                    DikcizBridges.TASKER_PERMISSION,
                ) == android.content.pm.PackageManager
                    .PERMISSION_GRANTED,
                proxyState = if (
                    !DikcizTaskerProxy.isConfigured()
                ) {
                    "not_configured"
                } else {
                    DikcizTaskerProxy.cachedProbe()?.state
                        ?: "unprobed"
                },
                writeEnabled =
                    DikcizBridges.state().taskerWriteEnabled,
                writePrefix =
                    DikcizBridges.state().taskerWritePrefix,
            )
        }
        DikcizDockToggle.Connectivity -> {
            val status =
                DikcizShizukuClient.status(requireContext())
            DikcizToggleLogic.connectivityState(
                classification = DikcizConnectivityCheck
                    .classify(connectivityRawValues()),
                shizukuReady = status.ready,
                shizukuDetail = status.detail,
            )
        }
        DikcizDockToggle.Termux -> {
            val appContext = requireContext()
            DikcizBridges.attach(appContext)
            DikcizToggleLogic.termuxState(
                bridgeEnabled =
                    DikcizBridges.state().termux.enabled,
                corrupt = DikcizBridges.isCorrupt(),
                api = DikcizBridgeCommands.termuxApiInfo(appContext),
                permissionGranted = appContext.checkSelfPermission(
                    DikcizBridges.TERMUX_PERMISSION,
                ) == android.content.pm.PackageManager
                    .PERMISSION_GRANTED,
            )
        }
    }

    /**
     * True when a tap would switch an access gate on. Read from
     * the saved gate: a tile's `on` can mean ready or running.
     */
    fun opensGate(toggle: DikcizDockToggle): Boolean {
        if (powerOffState(toggle) != null) return false
        return when (toggle) {
            DikcizDockToggle.Mcp -> remoteAuthStatus().let { it.configured && it.valid && !it.enabled }
            DikcizDockToggle.Tsnet -> DikcizTsnetNode.isCompiledIn() &&
                DikcizTsnetNode.isEnrolled(requireContext()) &&
                !DikcizTsnetNode.config(requireContext()).enabled
            DikcizDockToggle.AccessibilityGate -> !DikcizPrivileged.state().accessibility.enabled
            DikcizDockToggle.NotificationGate -> !DikcizPrivileged.state().notification.enabled
            DikcizDockToggle.Shizuku -> {
                DikcizPrivileged.attach(requireContext())
                !DikcizPrivileged.isCorrupt() && !DikcizPrivileged.state().shizuku.enabled
            }
            DikcizDockToggle.Termux, DikcizDockToggle.Tasker -> {
                DikcizBridges.attach(requireContext())
                val bridges = DikcizBridges.state()
                !DikcizBridges.isCorrupt() && !(
                    if (toggle == DikcizDockToggle.Termux) bridges.termux.enabled else bridges.tasker.enabled
                )
            }
            else -> false
        }
    }

    /** Returns a short honest outcome for the owner. */
    fun toggle(toggle: DikcizDockToggle): String {
        powerOffState(toggle)?.let { return it.detail }
        if (toggle == DikcizDockToggle.Shizuku) {
            return toggleShizuku()
        }
        if (toggle == DikcizDockToggle.Termux) {
            return toggleTermux()
        }
        if (toggle == DikcizDockToggle.Tasker) {
            return toggleTasker()
        }
        if (toggle == DikcizDockToggle.Connectivity) {
            // Blocking shell sequence; the dock UI special-
            // cases this tile onto a background executor
            // before the generic toggle path, so this branch
            // is only for non-UI callers that accept blocking.
            return flipConnectivity()
        }
        val current = state(toggle)
        if (current.availability != DikcizToggleAvailability.Available) {
            return current.detail
        }
        val target = !(current.on ?: false)
        return runCatching {
            when (toggle) {
                DikcizDockToggle.Mcp -> {
                    setRemoteAuthEnabled(target)
                    restartControlPlanes()
                    if (target) {
                        "MCP resumed; listeners restarting"
                    } else {
                        "MCP paused; tokens kept, tap again to resume"
                    }
                }
                DikcizDockToggle.Tsnet -> {
                    val appContext = requireContext()
                    val config = DikcizTsnetNode.config(appContext)
                    DikcizTsnetNode.saveConfig(appContext, config.copy(enabled = target))
                    if (target) restartTsnet() else DikcizTsnetNode.stopAsync()
                    if (target) "Tailscale node starting" else "Tailscale node stopping"
                }
                DikcizDockToggle.AccessibilityGate -> {
                    toggleGate(
                        DikcizPrivileged.FEATURE_ACCESSIBILITY,
                        target, "dock-accessibility",
                    )
                    gateOutcome("Accessibility", target, androidAccessibilityEnabled())
                }
                DikcizDockToggle.NotificationGate -> {
                    toggleGate(
                        DikcizPrivileged.FEATURE_NOTIFICATION,
                        target, "dock-notification",
                    )
                    gateOutcome(
                        "Notifications", target,
                        androidNotificationListenerEnabled(),
                    )
                }
                DikcizDockToggle.DoNotDisturb -> {
                    val filter = if (target) {
                        DikcizDndFilter.Priority
                    } else {
                        DikcizDndFilter.All
                    }
                    val result = DikcizDnd.setFilter(requireContext(), filter)
                    when (result.optString("outcome")) {
                        "applied" -> if (target) "Do Not Disturb on" else "Do Not Disturb off"
                        "permission_required" ->
                            "Grant Do Not Disturb access in Android Settings first"
                        else -> "Do Not Disturb change requested"
                    }
                }
                DikcizDockToggle.Flashlight -> {
                    val cameraId = flashCameraId()
                        ?: return "No camera flash on this device"
                    val manager = requireContext().getSystemService(CameraManager::class.java)
                        ?: return "Camera service unavailable"
                    manager.setTorchMode(cameraId, target)
                    torchOn = target
                    if (target) "Flashlight on" else "Flashlight off"
                }
                DikcizDockToggle.SafeMode -> current.detail
                DikcizDockToggle.Shizuku -> current.detail
                DikcizDockToggle.Termux -> current.detail
                DikcizDockToggle.Tasker -> current.detail
                DikcizDockToggle.Connectivity -> current.detail
            }
        }.getOrElse { error ->
            error.message ?: "Toggle failed"
        }
    }

    /** Long-press target: the relevant Android/launcher settings. */
    /**
     * Shizuku tap: flip the phone-only owner gate through the
     * privilegedUpdate owner-UI path (epoch bump + dormant
     * suspension on enable). Enabling when the server is
     * running but permission is missing also fires the Shizuku
     * grant prompt, so one tap walks the owner to ready.
     * Disabling is immediate and needs nothing remote.
     */
    private fun toggleShizuku(): String {
        val appContext = requireContext()
        DikcizPrivileged.attach(appContext)
        if (DikcizPrivileged.isCorrupt()) {
            return "Gate state is corrupt and fails closed; " +
                "reset it in Frecency settings › Accessibility, notifications and Shizuku"
        }
        val enabled = DikcizPrivileged.state().shizuku.enabled
        val result = runCatching {
            DikcizPrivilegedCommands.execute(
                appContext,
                DikcizPrivileged.TYPE_UPDATE,
                org.json.JSONObject().put(
                    "patch",
                    org.json.JSONObject().put(
                        "shizuku",
                        org.json.JSONObject()
                            .put("enabled", !enabled),
                    ),
                ),
                DikcizActor.ownerUi("dock-shizuku"),
            )
        }
        if (result.isFailure) {
            return "Shizuku gate update failed"
        }
        if (enabled) return "Shizuku bridge disabled"
        val status = DikcizShizukuClient.status(appContext)
        if (status.state ==
            DikcizShizukuClient.STATE_PERMISSION_REQUIRED &&
            DikcizShizukuClient.requestPermission(appContext)
        ) {
            return "Shizuku bridge enabled; grant Frecency " +
                "access in the Shizuku prompt"
        }
        return "Shizuku bridge enabled. " + status.detail
    }

    /**
     * Termux tap: flip the phone-only bridge gate through the
     * bridgesUpdate owner-UI path (epoch bump + dormant
     * suspension on enable). Long-press opens Bridges
     * settings, handled by the activity (no intent exists).
     */
    private fun toggleTermux(): String {
        val appContext = requireContext()
        DikcizBridges.attach(appContext)
        if (DikcizBridges.isCorrupt()) {
            return "Bridge state is corrupt and fails closed; " +
                "reset it in Bridges settings"
        }
        val enabled = DikcizBridges.state().termux.enabled
        val result = runCatching {
            DikcizBridgeCommands.execute(
                appContext,
                DikcizBridges.TYPE_UPDATE,
                org.json.JSONObject().put(
                    "patch",
                    org.json.JSONObject().put(
                        "termux",
                        org.json.JSONObject()
                            .put("enabled", !enabled),
                    ),
                ),
                DikcizActor.ownerUi("dock-termux"),
            )
        }
        if (result.isFailure) return "Termux bridge update failed"
        if (enabled) return "Termux bridge disabled"
        return "Termux bridge enabled. " +
            state(DikcizDockToggle.Termux).detail
    }

    /**
     * Tasker tap: flip the phone-only bridge gate through the
     * bridgesUpdate owner-UI path (epoch bump + dormant
     * suspension on enable). Enabling with the run-tasks
     * permission missing also fires the runtime permission
     * request when the controller's context is an activity, so
     * one tap walks the owner to ready; otherwise the outcome
     * names the Bridges-settings grant route. Disabling is
     * immediate and needs nothing remote.
     */
    private fun toggleTasker(): String {
        val appContext = requireContext()
        DikcizBridges.attach(appContext)
        if (DikcizBridges.isCorrupt()) {
            return "Bridge state is corrupt and fails closed; " +
                "reset it in Bridges settings"
        }
        val enabled = DikcizBridges.state().tasker.enabled
        val result = runCatching {
            DikcizBridgeCommands.execute(
                appContext,
                DikcizBridges.TYPE_UPDATE,
                org.json.JSONObject().put(
                    "patch",
                    org.json.JSONObject().put(
                        "tasker",
                        org.json.JSONObject()
                            .put("enabled", !enabled),
                    ),
                ),
                DikcizActor.ownerUi("dock-tasker"),
            )
        }
        if (result.isFailure) return "Tasker bridge update failed"
        if (enabled) return "Tasker bridge disabled"
        val permissionGranted = appContext.checkSelfPermission(
            DikcizBridges.TASKER_PERMISSION,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val activity = appContext as? android.app.Activity
        if (!permissionGranted && activity != null &&
            DikcizBridgeCommands.installedTaskerPackage(appContext) != null
        ) {
            DikcizPermissionUx.markRequested(
                appContext, DikcizBridges.TASKER_PERMISSION,
            )
            activity.requestPermissions(
                arrayOf(DikcizBridges.TASKER_PERMISSION),
                TASKER_PERMISSION_REQUEST_CODE,
            )
            return "Tasker bridge enabled; grant the " +
                "run-tasks permission in the prompt"
        }
        return "Tasker bridge enabled. " +
            state(DikcizDockToggle.Tasker).detail
    }

    /**
     * Raw captive-portal Settings.Global strings (null value
     * = key absent), or null when the read itself failed.
     * Readable without any permission; the pure classifier
     * parses the raw strings, including the int-valued
     * mode/use_https keys.
     */
    private fun connectivityRawValues(): Map<String, String?>? =
        runCatching {
            val resolver = requireContext().contentResolver
            DikcizConnectivityCheck.KEYS.associateWith { key ->
                Settings.Global.getString(resolver, key)
            }
        }.getOrNull()

    /** Full read-back text for the long-press detail dialog. */
    fun connectivityDetailText(): String {
        val raw = connectivityRawValues()
        val classification =
            DikcizConnectivityCheck.classify(raw)
        val status = DikcizShizukuClient.status(requireContext())
        val writeDetail = if (status.ready) {
            "Shizuku shell route ready; tap flips the profile."
        } else {
            "Read-only until the Shizuku shell route is " +
                "ready: ${status.detail}"
        }
        return DikcizConnectivityCheck.detailText(
            raw, classification,
        ) + "\n\n" + writeDetail
    }

    /**
     * Connectivity tap: flip China <-> rest-of-world (Custom/
     * Unknown reset to rest-of-world) through the Shizuku
     * shell route with fixed commands, stopping at the first
     * failure and verifying by read-back. Blocking — the
     * dock UI runs this on a background executor behind an
     * in-flight guard. When the shell route is not ready
     * nothing is written and the honest read-only detail is
     * the outcome.
     */
    fun flipConnectivity(): String {
        powerOffState(DikcizDockToggle.Connectivity)?.let { return it.detail }
        val appContext = requireContext()
        val status = DikcizShizukuClient.status(appContext)
        val current = DikcizConnectivityCheck.classify(
            connectivityRawValues(),
        )
        if (!status.ready) {
            return DikcizToggleLogic.connectivityState(
                classification = current,
                shizukuReady = false,
                shizukuDetail = status.detail,
            ).detail
        }
        val target =
            DikcizConnectivityCheck.flipTarget(current.profile)
        return DikcizConnectivityCheck.writeProfile(
            target = target,
            runner = DikcizConnectivityCheck.ShellRunner {
                command, timeoutMilliseconds ->
                DikcizShizukuClient.runShell(
                    appContext,
                    command,
                    timeoutMilliseconds,
                    DikcizConnectivityCheck.MAXIMUM_OUTPUT_BYTES,
                ).exitCode
            },
            readBack = {
                DikcizConnectivityCheck.classify(
                    connectivityRawValues(),
                )
            },
        ).message
    }

    fun settingsIntent(toggle: DikcizDockToggle): Intent? = when (toggle) {
        DikcizDockToggle.AccessibilityGate ->
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        DikcizDockToggle.NotificationGate ->
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        DikcizDockToggle.DoNotDisturb ->
            Intent(DikcizDnd.SETTINGS_ACTION)
        DikcizDockToggle.Shizuku ->
            requireContext().packageManager.getLaunchIntentForPackage(
                DikcizShizukuClient.PACKAGE,
            )
        // Long-press: Tasker itself; null when not installed,
        // and the activity falls back to Bridges settings.
        DikcizDockToggle.Tasker -> {
            val appContext = requireContext()
            DikcizBridgeCommands.installedTaskerPackage(appContext)
                ?.let {
                    appContext.packageManager
                        .getLaunchIntentForPackage(it)
                }
        }
        else -> null
    }

    private fun gateOutcome(name: String, target: Boolean, androidOn: Boolean): String =
        when {
            target && androidOn -> "$name gate on"
            target -> "$name gate on; enable Android access in Settings (long-press)"
            else -> "$name gate off"
        }

    /**
     * Accessibility/notification tap: flip the phone-only
     * gate through the privilegedUpdate owner-UI path, as
     * the Shizuku tile already does, so enabling bumps the
     * dormant epoch to the present time and clears
     * reaffirmations (D29-1, V-19: the old private write
     * stored `epoch + 1`, suspending nobody). Disabling
     * keeps the epoch.
     */
    private fun toggleGate(
        feature: String,
        enabled: Boolean,
        surface: String,
    ) {
        DikcizPrivilegedCommands.execute(
            requireContext(),
            DikcizPrivileged.TYPE_UPDATE,
            JSONObject().put(
                "patch",
                JSONObject().put(
                    feature,
                    JSONObject().put("enabled", enabled),
                ),
            ),
            DikcizActor.ownerUi(surface),
        )
    }

    private fun androidAccessibilityEnabled(): Boolean {
        val appContext = requireContext()
        val enabled = Settings.Secure.getString(
            appContext.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        return enabled.split(':').any { it.startsWith(appContext.packageName + "/") }
    }

    private fun androidNotificationListenerEnabled(): Boolean {
        val appContext = requireContext()
        val manager = appContext.getSystemService(NotificationManager::class.java)
            ?: return false
        return runCatching {
            manager.isNotificationListenerAccessGranted(
                android.content.ComponentName(
                    appContext,
                    DikcizNotificationListenerService::class.java,
                ),
            )
        }.getOrDefault(false)
    }

    private fun flashCameraId(): String? {
        val manager = requireContext().getSystemService(CameraManager::class.java)
            ?: return null
        return runCatching {
            manager.cameraIdList.firstOrNull { id ->
                manager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        }.getOrNull()
    }

    private fun registerTorchCallback() {
        if (torchCallbackRegistered) return
        val manager = requireContext().getSystemService(CameraManager::class.java) ?: return
        runCatching {
            manager.registerTorchCallback(
                object : CameraManager.TorchCallback() {
                    override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                        torchOn = enabled
                    }
                },
                null,
            )
            torchCallbackRegistered = true
        }
    }

    companion object {
        private val NEEDS_POWER_MODE = setOf(
            DikcizDockToggle.Mcp,
            DikcizDockToggle.Tsnet,
            DikcizDockToggle.AccessibilityGate,
            DikcizDockToggle.NotificationGate,
            DikcizDockToggle.Shizuku,
            DikcizDockToggle.Termux,
            DikcizDockToggle.Tasker,
            DikcizDockToggle.Connectivity,
        )

        internal fun createForTest(
            remoteAuthStatus: () -> DikcizRemoteAccessAuthStatus,
            setRemoteAuthEnabled: (Boolean) -> Unit = {},
            safeMode: () -> Boolean = { false },
            restartTsnet: () -> Unit = {},
            restartControlPlanes: () -> Unit = {},
            mcpListening: () -> Boolean = { true },
            listenersDegraded: () -> Boolean = { false },
            tsnetRunning: () -> Boolean = { false },
        ): DikcizDockToggleController = DikcizDockToggleController(
            context = null,
            remoteAuthStatus = remoteAuthStatus,
            setRemoteAuthEnabled = setRemoteAuthEnabled,
            safeMode = safeMode,
            restartTsnet = restartTsnet,
            restartControlPlanes = restartControlPlanes,
            mcpListening = mcpListening,
            listenersDegraded = listenersDegraded,
            tsnetRunning = tsnetRunning,
            privateConstructorMarker = Unit,
        )
    }
}

/** Runtime-permission request code for the Tasker tile grant. */
internal const val TASKER_PERMISSION_REQUEST_CODE = 18
