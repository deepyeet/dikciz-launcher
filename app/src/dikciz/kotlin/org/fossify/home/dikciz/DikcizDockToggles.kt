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
 * re-enable path, which never depends on MCP being up.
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
    fun mcpState(configured: Boolean, enabled: Boolean, valid: Boolean): DikcizToggleState =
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
            else -> state(
                DikcizDockToggle.Mcp, enabled,
                DikcizToggleAvailability.Available,
                if (enabled) "Remote MCP access on" else "Remote MCP access off",
            )
        }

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
internal class DikcizDockToggleController(
    private val context: Context,
    private val remoteAuthStatus: () -> DikcizRemoteAccessAuthStatus,
    private val setRemoteAuthEnabled: (Boolean) -> Unit,
    private val safeMode: () -> Boolean,
    private val restartTsnet: () -> Unit,
) {
    @Volatile private var torchOn: Boolean = false
    private var torchCallbackRegistered = false

    fun state(toggle: DikcizDockToggle): DikcizToggleState = when (toggle) {
        DikcizDockToggle.Mcp -> {
            val status = remoteAuthStatus()
            DikcizToggleLogic.mcpState(status.configured, status.enabled, status.valid)
        }
        DikcizDockToggle.Tsnet -> {
            val status = runCatching {
                JSONObject(DikcizTsnetNode.statusJson(context))
            }.getOrNull()
            DikcizToggleLogic.tsnetState(
                enabled = DikcizTsnetNode.config(context).enabled,
                enrolled = DikcizTsnetNode.isEnrolled(context),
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
        DikcizDockToggle.DoNotDisturb -> DikcizToggleLogic.dndState(
            filter = DikcizDnd.currentFilter(context),
            canSet = DikcizDnd.policyAccessGranted(context),
        )
        DikcizDockToggle.Flashlight -> {
            registerTorchCallback()
            DikcizToggleLogic.flashlightState(flashCameraId() != null, torchOn)
        }
        DikcizDockToggle.SafeMode ->
            DikcizToggleLogic.safeModeState(safeMode())
    }

    /** Returns a short honest outcome for the owner. */
    fun toggle(toggle: DikcizDockToggle): String {
        val current = state(toggle)
        if (current.availability != DikcizToggleAvailability.Available) {
            return current.detail
        }
        val target = !(current.on ?: false)
        return runCatching {
            when (toggle) {
                DikcizDockToggle.Mcp -> {
                    setRemoteAuthEnabled(target)
                    if (target) "MCP remote access on" else "MCP remote access off"
                }
                DikcizDockToggle.Tsnet -> {
                    val config = DikcizTsnetNode.config(context)
                    DikcizTsnetNode.saveConfig(context, config.copy(enabled = target))
                    if (target) restartTsnet() else DikcizTsnetNode.stopAsync()
                    if (target) "Tailscale node starting" else "Tailscale node stopping"
                }
                DikcizDockToggle.AccessibilityGate -> {
                    setGate(DikcizPrivileged.FEATURE_ACCESSIBILITY, target)
                    gateOutcome("Accessibility", target, androidAccessibilityEnabled())
                }
                DikcizDockToggle.NotificationGate -> {
                    setGate(DikcizPrivileged.FEATURE_NOTIFICATION, target)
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
                    val result = DikcizDnd.setFilter(context, filter)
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
                    val manager = context.getSystemService(CameraManager::class.java)
                        ?: return "Camera service unavailable"
                    manager.setTorchMode(cameraId, target)
                    torchOn = target
                    if (target) "Flashlight on" else "Flashlight off"
                }
                DikcizDockToggle.SafeMode -> current.detail
            }
        }.getOrElse { error ->
            error.message ?: "Toggle failed"
        }
    }

    /** Long-press target: the relevant Android/launcher settings. */
    fun settingsIntent(toggle: DikcizDockToggle): Intent? = when (toggle) {
        DikcizDockToggle.AccessibilityGate ->
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        DikcizDockToggle.NotificationGate ->
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        DikcizDockToggle.DoNotDisturb ->
            Intent(DikcizDnd.SETTINGS_ACTION)
        else -> null
    }

    private fun gateOutcome(name: String, target: Boolean, androidOn: Boolean): String =
        when {
            target && androidOn -> "$name gate on"
            target -> "$name gate on; enable Android access in Settings (long-press)"
            else -> "$name gate off"
        }

    private fun setGate(feature: String, enabled: Boolean) {
        DikcizPrivileged.update { state ->
            val gate = state.gate(feature)
            state.withGate(
                feature,
                gate.copy(enabled = enabled, epoch = gate.epoch + 1),
            )
        }
    }

    private fun androidAccessibilityEnabled(): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        return enabled.split(':').any { it.startsWith(context.packageName + "/") }
    }

    private fun androidNotificationListenerEnabled(): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
            ?: return false
        return runCatching {
            manager.isNotificationListenerAccessGranted(
                android.content.ComponentName(
                    context,
                    DikcizNotificationListenerService::class.java,
                ),
            )
        }.getOrDefault(false)
    }

    private fun flashCameraId(): String? {
        val manager = context.getSystemService(CameraManager::class.java)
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
        val manager = context.getSystemService(CameraManager::class.java) ?: return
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
}
