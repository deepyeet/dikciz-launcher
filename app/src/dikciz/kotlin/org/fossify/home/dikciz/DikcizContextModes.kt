package org.fossify.home.dikciz

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.util.AtomicFile
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.Calendar
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import org.json.JSONArray
import org.json.JSONObject

/**
 * Do Not Disturb (design §6.4, T4 sole home for backlog item 19).
 *
 * `ACCESS_NOTIFICATION_POLICY` is declared in T4 with this
 * justification: it is special access the owner grants/revokes in
 * Android Settings, it carries no data access (no notification
 * content — that would need the listener, which stays undeclared),
 * and without declaring it `setInterruptionFilter` can never work
 * even for an owner who wants it. Default is ungranted; every path
 * reports `permission_required` honestly instead of prompting or
 * pretending. Reading the current filter does not require the
 * grant on current Android (the state snapshot already reads it),
 * but a platform refusal is reported, never masked.
 */
internal enum class DikcizDndFilter(
    val persistedValue: String,
    val androidValue: Int,
) {
    All("all", NotificationManager.INTERRUPTION_FILTER_ALL),
    Priority("priority", NotificationManager.INTERRUPTION_FILTER_PRIORITY),
    None("none", NotificationManager.INTERRUPTION_FILTER_NONE),
    Alarms("alarms", NotificationManager.INTERRUPTION_FILTER_ALARMS),
    ;

    companion object {
        fun fromPersistedValue(value: String): DikcizDndFilter? =
            entries.firstOrNull { it.persistedValue == value }

        fun fromAndroidValue(value: Int): DikcizDndFilter? =
            entries.firstOrNull { it.androidValue == value }
    }
}

internal object DikcizDnd {
    const val SETTINGS_ACTION =
        "android.settings.NOTIFICATION_POLICY_ACCESS_SETTINGS"

    fun policyAccessGranted(context: Context): Boolean =
        context.hasNotificationPolicyAccess()

    /** Current filter, or null when Android reports unknown/refuses. */
    fun currentFilter(context: Context): DikcizDndFilter? {
        val manager = context.getSystemService(NotificationManager::class.java)
            ?: return null
        val value = runCatching { manager.currentInterruptionFilter }
            .getOrNull() ?: return null
        return DikcizDndFilter.fromAndroidValue(value)
    }

    fun document(context: Context): JSONObject {
        val granted = policyAccessGranted(context)
        val filter = currentFilter(context)
        return JSONObject()
            .put("filter", filter?.persistedValue ?: "unknown")
            .put("policyAccessGranted", granted)
            .put("canSet", granted)
            .put(
                "state",
                when {
                    filter == null -> "unavailable"
                    granted -> "available"
                    else -> "read_only"
                },
            )
            .apply {
                if (!granted) {
                    put(
                        "recovery",
                        JSONObject()
                            .put("action", SETTINGS_ACTION)
                            .put(
                                "message",
                                "Grant Do Not Disturb access to Frecency in " +
                                    "Android Settings to let it set the filter. " +
                                    "Nothing is granted by default.",
                            ),
                    )
                }
            }
    }

    /**
     * Set the filter. Returns the resulting document with an honest
     * outcome: `applied`, `permission_required` (no policy access;
     * nothing changed), or `unavailable`.
     */
    fun setFilter(context: Context, filter: DikcizDndFilter): JSONObject {
        if (!policyAccessGranted(context)) {
            return document(context)
                .put("outcome", "permission_required")
                .put("requestedFilter", filter.persistedValue)
        }
        val manager = context.getSystemService(NotificationManager::class.java)
            ?: return document(context)
                .put("outcome", "unavailable")
                .put("requestedFilter", filter.persistedValue)
        return try {
            manager.setInterruptionFilter(filter.androidValue)
            document(context)
                .put(
                    "outcome",
                    if (currentFilter(context) == filter) {
                        "applied"
                    } else {
                        "requested"
                    },
                )
                .put("requestedFilter", filter.persistedValue)
        } catch (_: SecurityException) {
            document(context)
                .put("outcome", "permission_required")
                .put("requestedFilter", filter.persistedValue)
        }
    }

    /** Gesture toggle: all -> priority, anything else -> all. */
    fun toggle(context: Context): JSONObject {
        val target = if (currentFilter(context) == DikcizDndFilter.All) {
            DikcizDndFilter.Priority
        } else {
            DikcizDndFilter.All
        }
        return setFilter(context, target)
    }
}

/**
 * Context modes (design §6.4, T4): named bundles — profile, theme,
 * dock override, agent-card quiet, DND filter, gesture override —
 * activated manually or by triggers (time window, battery,
 * charging, Wi-Fi, location radius). Composition is convenience
 * config under `launcher.contextModes`; the DND part is the one
 * security-relevant piece, so a mode carrying a `dndFilter` only
 * applies it when the exact mode document was pinned in private
 * storage by an owner command/UI update (design §2.1 P1). A
 * config-file edit that changes the mode unpins its DND portion
 * until the owner re-saves it; profile/dock/quiet still apply.
 *
 * Auto-switching is quiet (no toast/notification), journaled as a
 * metadata event, and hysteresis-guarded: battery triggers have a
 * 5-point exit band, deactivation can require a dwell period, and
 * a cooldown bounds switch frequency. Location and Wi-Fi SSID
 * triggers report unavailable in the hardened build (no location
 * permission is declared) instead of silently never matching.
 */
internal enum class DikcizContextTriggerKind(val persistedValue: String) {
    TimeWindow("timeWindow"),
    BatteryBelow("batteryBelow"),
    BatteryAbove("batteryAbove"),
    Charging("charging"),
    WifiConnected("wifiConnected"),
    WifiSsid("wifiSsid"),
    LocationRadius("locationRadius"),
    ;

    companion object {
        fun fromPersistedValue(value: String): DikcizContextTriggerKind? =
            entries.firstOrNull { it.persistedValue == value }
    }
}

internal data class DikcizContextTrigger(
    val kind: DikcizContextTriggerKind,
    val startMinute: Int? = null,
    val endMinute: Int? = null,
    /** ISO days 1=Mon..7=Sun; empty means every day. */
    val days: List<Int> = emptyList(),
    val percent: Int? = null,
    val charging: Boolean? = null,
    val connected: Boolean? = null,
    val ssid: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val radiusMeters: Int? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("kind", kind.persistedValue)
        .apply {
            startMinute?.let { put("startMinute", it) }
            endMinute?.let { put("endMinute", it) }
            if (days.isNotEmpty()) put("days", JSONArray(days))
            percent?.let { put("percent", it) }
            charging?.let { put("charging", it) }
            connected?.let { put("connected", it) }
            ssid?.let { put("ssid", it) }
            latitude?.let { put("latitude", it) }
            longitude?.let { put("longitude", it) }
            radiusMeters?.let { put("radiusMeters", it) }
        }
}

internal data class DikcizContextMode(
    val id: String,
    val title: String,
    val enabled: Boolean = true,
    val priority: Int = 0,
    val profileId: String? = null,
    val themeId: String? = null,
    val dockMode: DikcizDockMode? = null,
    val dockCount: Int? = null,
    val cardsQuiet: Boolean = false,
    val dndFilter: DikcizDndFilter? = null,
    val gestureMappings: Map<DikcizGesture, DikcizGestureMapping>? = null,
    val triggers: List<DikcizContextTrigger> = emptyList(),
    val cooldownMinutes: Int = DEFAULT_COOLDOWN_MINUTES,
    val dwellMinutes: Int = 0,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("title", title)
        .put("enabled", enabled)
        .put("priority", priority)
        .put("cardsQuiet", cardsQuiet)
        .put("cooldownMinutes", cooldownMinutes)
        .put("dwellMinutes", dwellMinutes)
        .put("triggers", JSONArray(triggers.map(DikcizContextTrigger::toJson)))
        .apply {
            profileId?.let { put("profileId", it) }
            themeId?.let { put("themeId", it) }
            dockMode?.let { put("dockMode", it.persistedValue) }
            dockCount?.let { put("dockCount", it) }
            dndFilter?.let { put("dndFilter", it.persistedValue) }
            gestureMappings?.let { mappings ->
                put("gestureMappings", JSONObject().apply {
                    for (gesture in DikcizGesture.entries) {
                        mappings[gesture]?.let {
                            put(gesture.persistedValue, it.toJson())
                        }
                    }
                })
            }
        }

    /** Pin hash over the exact mode document (DND portion gate). */
    fun pinHash(): String = DikcizCanonicalJson.revisionOf(toJson())

    companion object {
        const val DEFAULT_COOLDOWN_MINUTES = 5
    }
}

internal data class DikcizContextModesConfiguration(
    val activeModeId: String? = null,
    val modes: List<DikcizContextMode> = emptyList(),
) {
    fun mode(id: String): DikcizContextMode? = modes.firstOrNull { it.id == id }
    fun activeMode(): DikcizContextMode? = activeModeId?.let(::mode)

    companion object {
        const val MAXIMUM_MODES = 32
        const val MAXIMUM_TRIGGERS = 8
    }
}

/** Observable context the trigger evaluator matches against. */
internal data class DikcizContextSnapshot(
    val nowMilliseconds: Long,
    val minuteOfDay: Int,
    /** ISO day 1=Mon..7=Sun. */
    val dayOfWeek: Int,
    val batteryPercent: Int? = null,
    val charging: Boolean? = null,
    val wifiConnected: Boolean? = null,
    val wifiSsid: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
)

/** Private runtime state for hysteresis/cooldown/manual override. */
internal data class DikcizContextModeRuntimeState(
    val autoActivatedModeId: String? = null,
    val manualOverrideUntilMilliseconds: Long = 0,
    val lastAutoSwitchMilliseconds: Long = 0,
    val triggerFalseSinceMilliseconds: Long = 0,
    val previousProfileId: String? = null,
    /** Theme before the first chained mode changed it; recorded
     * separately because a null theme is a real value to restore. */
    val previousThemeId: String? = null,
    val previousThemeRecorded: Boolean = false,
    val previousDndFilter: String? = null,
    val modeSetDndFilter: String? = null,
    val dndPins: Map<String, String> = emptyMap(),
) {
    /** State with [keys] pins revoked (mode/profile/gesture delete). */
    fun withoutPins(keys: Collection<String>): DikcizContextModeRuntimeState =
        if (keys.none { it in dndPins }) this
        else copy(dndPins = dndPins - keys.toSet())
}

internal data class DikcizContextDecision(
    val activateModeId: String? = null,
    val deactivate: Boolean = false,
    val reason: String,
    val matchedModeIds: List<String> = emptyList(),
    val unavailableTriggers: List<String> = emptyList(),
    /** Caller persists this when dwell timing starts/clears. */
    val triggerFalseSinceMilliseconds: Long? = null,
)

internal object DikcizContextEvaluator {
    const val BATTERY_HYSTERESIS_PERCENT = 5

    fun evaluate(
        configuration: DikcizContextModesConfiguration,
        snapshot: DikcizContextSnapshot,
        state: DikcizContextModeRuntimeState,
    ): DikcizContextDecision {
        val unavailable = mutableListOf<String>()
        val matched = configuration.modes.filter { mode ->
            // Evaluate every trigger (no short-circuit) so all
            // unavailable reasons are reported, not just the first.
            mode.enabled && mode.triggers.isNotEmpty() &&
                mode.triggers.map { trigger ->
                    matches(trigger, snapshot, relaxed = false, unavailable)
                }.all { it }
        }
        val matchedIds = matched.map(DikcizContextMode::id)
        val activeId = configuration.activeModeId
        val activeMode = configuration.activeMode()
        // The active auto mode stays matched inside its hysteresis
        // band even when it no longer strictly matches.
        val activeStillMatched = activeMode != null &&
            activeMode.enabled && activeMode.triggers.isNotEmpty() &&
            activeMode.triggers.all { trigger ->
                matches(trigger, snapshot, relaxed = true, null)
            }
        val candidate = matched.maxWithOrNull(
            compareBy<DikcizContextMode> { it.priority }
                .thenBy { -configuration.modes.indexOf(it) },
        ) ?: activeMode?.takeIf { activeStillMatched }

        if (snapshot.nowMilliseconds < state.manualOverrideUntilMilliseconds &&
            candidate?.id != activeId
        ) {
            return DikcizContextDecision(
                reason = "manual_override",
                matchedModeIds = matchedIds,
                unavailableTriggers = unavailable.distinct(),
            )
        }
        if (candidate != null && candidate.id != activeId) {
            val cooldown = candidate.cooldownMinutes * 60_000L
            if (state.lastAutoSwitchMilliseconds > 0 &&
                snapshot.nowMilliseconds - state.lastAutoSwitchMilliseconds < cooldown
            ) {
                return DikcizContextDecision(
                    reason = "cooldown",
                    matchedModeIds = matchedIds,
                    unavailableTriggers = unavailable.distinct(),
                )
            }
            return DikcizContextDecision(
                activateModeId = candidate.id,
                reason = "trigger_matched",
                matchedModeIds = matchedIds,
                unavailableTriggers = unavailable.distinct(),
                triggerFalseSinceMilliseconds = 0,
            )
        }
        if (candidate != null) {
            return DikcizContextDecision(
                reason = "already_active",
                matchedModeIds = matchedIds,
                unavailableTriggers = unavailable.distinct(),
                triggerFalseSinceMilliseconds = 0,
            )
        }
        // Nothing matches. Only an auto-activated mode deactivates
        // itself; a manually activated mode stays until the owner
        // or a higher-priority trigger changes it.
        if (activeMode == null || state.autoActivatedModeId != activeId) {
            return DikcizContextDecision(
                reason = "no_match",
                matchedModeIds = matchedIds,
                unavailableTriggers = unavailable.distinct(),
            )
        }
        val dwell = activeMode.dwellMinutes * 60_000L
        if (dwell > 0) {
            if (state.triggerFalseSinceMilliseconds == 0L) {
                return DikcizContextDecision(
                    reason = "dwell_started",
                    matchedModeIds = matchedIds,
                    unavailableTriggers = unavailable.distinct(),
                    triggerFalseSinceMilliseconds = snapshot.nowMilliseconds,
                )
            }
            if (snapshot.nowMilliseconds -
                state.triggerFalseSinceMilliseconds < dwell
            ) {
                return DikcizContextDecision(
                    reason = "dwell",
                    matchedModeIds = matchedIds,
                    unavailableTriggers = unavailable.distinct(),
                )
            }
        }
        val cooldown = activeMode.cooldownMinutes * 60_000L
        if (state.lastAutoSwitchMilliseconds > 0 &&
            snapshot.nowMilliseconds - state.lastAutoSwitchMilliseconds < cooldown
        ) {
            return DikcizContextDecision(
                reason = "cooldown",
                matchedModeIds = matchedIds,
                unavailableTriggers = unavailable.distinct(),
            )
        }
        return DikcizContextDecision(
            deactivate = true,
            reason = "trigger_cleared",
            matchedModeIds = matchedIds,
            unavailableTriggers = unavailable.distinct(),
            triggerFalseSinceMilliseconds = 0,
        )
    }

    fun matches(
        trigger: DikcizContextTrigger,
        snapshot: DikcizContextSnapshot,
        relaxed: Boolean,
        unavailable: MutableList<String>?,
    ): Boolean = when (trigger.kind) {
        DikcizContextTriggerKind.TimeWindow -> timeWindowMatches(trigger, snapshot)
        DikcizContextTriggerKind.BatteryBelow -> {
            val percent = snapshot.batteryPercent
            if (percent == null) {
                unavailable?.add("batteryBelow:battery_unavailable")
                false
            } else {
                val threshold = checkNotNull(trigger.percent) +
                    if (relaxed) BATTERY_HYSTERESIS_PERCENT else 0
                percent <= threshold
            }
        }
        DikcizContextTriggerKind.BatteryAbove -> {
            val percent = snapshot.batteryPercent
            if (percent == null) {
                unavailable?.add("batteryAbove:battery_unavailable")
                false
            } else {
                val threshold = checkNotNull(trigger.percent) -
                    if (relaxed) BATTERY_HYSTERESIS_PERCENT else 0
                percent >= threshold
            }
        }
        DikcizContextTriggerKind.Charging -> {
            val charging = snapshot.charging
            if (charging == null) {
                unavailable?.add("charging:battery_unavailable")
                false
            } else {
                charging == trigger.charging
            }
        }
        DikcizContextTriggerKind.WifiConnected -> {
            val connected = snapshot.wifiConnected
            if (connected == null) {
                unavailable?.add("wifiConnected:connectivity_unavailable")
                false
            } else {
                connected == trigger.connected
            }
        }
        DikcizContextTriggerKind.WifiSsid -> {
            val ssid = snapshot.wifiSsid
            if (ssid == null) {
                unavailable?.add(
                    "wifiSsid:ssid_unavailable_without_location_permission",
                )
                false
            } else {
                ssid == trigger.ssid
            }
        }
        DikcizContextTriggerKind.LocationRadius -> {
            val latitude = snapshot.latitude
            val longitude = snapshot.longitude
            if (latitude == null || longitude == null) {
                unavailable?.add(
                    "locationRadius:location_permission_not_declared",
                )
                false
            } else {
                haversineMeters(
                    latitude, longitude,
                    checkNotNull(trigger.latitude),
                    checkNotNull(trigger.longitude),
                ) <= checkNotNull(trigger.radiusMeters)
            }
        }
    }

    private fun timeWindowMatches(
        trigger: DikcizContextTrigger,
        snapshot: DikcizContextSnapshot,
    ): Boolean {
        val start = checkNotNull(trigger.startMinute)
        val end = checkNotNull(trigger.endMinute)
        val minute = snapshot.minuteOfDay
        val days = trigger.days
        fun dayMatches(day: Int) = days.isEmpty() || day in days
        return if (start <= end) {
            minute in start until end && dayMatches(snapshot.dayOfWeek)
        } else {
            // Overnight window: evening of a listed day through the
            // morning of the next.
            (minute >= start && dayMatches(snapshot.dayOfWeek)) ||
                (minute < end &&
                    dayMatches(if (snapshot.dayOfWeek == 1) 7 else snapshot.dayOfWeek - 1))
        }
    }

    internal fun haversineMeters(
        latitude1: Double,
        longitude1: Double,
        latitude2: Double,
        longitude2: Double,
    ): Double {
        val earthRadius = 6_371_000.0
        val deltaLatitude = Math.toRadians(latitude2 - latitude1)
        val deltaLongitude = Math.toRadians(longitude2 - longitude1)
        val a = sin(deltaLatitude / 2) * sin(deltaLatitude / 2) +
            cos(Math.toRadians(latitude1)) * cos(Math.toRadians(latitude2)) *
            sin(deltaLongitude / 2) * sin(deltaLongitude / 2)
        return earthRadius * 2 * atan2(sqrt(a), sqrt(1 - a))
    }
}

internal object DikcizContextModes {
    /** Pure Wi-Fi state: null = unknown, never a guessed false. */
    fun wifiConnectedState(
        hasConnectivityService: Boolean,
        hasActiveNetwork: Boolean,
        hasWifiTransport: Boolean?,
    ): Boolean? = when {
        !hasConnectivityService -> null
        !hasActiveNetwork -> false
        else -> hasWifiTransport
    }

    /** Capture observable context. Location/SSID stay null when the
     * hardened build cannot read them; triggers then report
     * unavailable rather than guessing. */
    fun snapshot(context: Context): DikcizContextSnapshot {
        val calendar = Calendar.getInstance()
        val isoDay = when (calendar.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> 1
            Calendar.TUESDAY -> 2
            Calendar.WEDNESDAY -> 3
            Calendar.THURSDAY -> 4
            Calendar.FRIDAY -> 5
            Calendar.SATURDAY -> 6
            else -> 7
        }
        val battery = context.registerReceiver(
            null, IntentFilter(Intent.ACTION_BATTERY_CHANGED),
        )
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val status = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val connectivity =
            context.getSystemService(ConnectivityManager::class.java)
        val activeNetwork = connectivity?.activeNetwork
        val capabilities = activeNetwork
            ?.let { connectivity.getNetworkCapabilities(it) }
        // Unknown is not disconnected: no connectivity service or
        // no capabilities for the active network reports null, so
        // wifiConnected triggers report unavailable instead of
        // matching connected=false on a guess. No active network
        // at all is a known disconnected state.
        val wifiConnected = wifiConnectedState(
            hasConnectivityService = connectivity != null,
            hasActiveNetwork = activeNetwork != null,
            hasWifiTransport = capabilities
                ?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
        )
        val ssid = if (wifiConnected == true) {
            @Suppress("DEPRECATION")
            val raw = runCatching {
                context.getSystemService(WifiManager::class.java)
                    ?.connectionInfo?.ssid
            }.getOrNull()
            raw?.trim('"')?.takeIf {
                it.isNotBlank() && it != "<unknown ssid>"
            }
        } else {
            null
        }
        return DikcizContextSnapshot(
            nowMilliseconds = System.currentTimeMillis(),
            minuteOfDay = calendar.get(Calendar.HOUR_OF_DAY) * 60 +
                calendar.get(Calendar.MINUTE),
            dayOfWeek = isoDay,
            batteryPercent = if (level >= 0 && scale > 0) {
                level * 100 / scale
            } else {
                null
            },
            charging = if (status >= 0) {
                status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
            } else {
                null
            },
            wifiConnected = wifiConnected,
            wifiSsid = ssid,
            // No location permission is declared in the hardened
            // build; location triggers are unavailable, honestly.
            latitude = null,
            longitude = null,
        )
    }

    /**
     * Pure mode activation over a configuration value: active mode,
     * profile switch and theme override land in one revision.
     * Dock/cards/gesture overrides are render-time reads of the
     * active mode, and DND is a side effect the caller performs
     * (and reports) separately. Null modeId deactivates, restoring
     * [restoreProfileId] when given.
     */
    fun applyMode(
        configuration: HomeConfiguration,
        modeId: String?,
        restoreProfileId: String? = null,
    ): HomeConfiguration? {
        if (modeId == null) {
            var updated = configuration.copy(
                contextModes = configuration.contextModes.copy(
                    activeModeId = null,
                ),
            )
            if (restoreProfileId != null) {
                updated = DikcizProfiles.applySwitch(updated, restoreProfileId)
                    ?: updated
            }
            return updated
        }
        val mode = configuration.contextModes.mode(modeId) ?: return null
        var updated = configuration.copy(
            contextModes = configuration.contextModes.copy(
                activeModeId = mode.id,
            ),
        )
        if (mode.profileId != null) {
            updated = DikcizProfiles.applySwitch(updated, mode.profileId)
                ?: return null
        }
        if (mode.themeId != null) {
            updated = updated.copy(selectedThemeID = mode.themeId)
        }
        return updated
    }

    fun activeMode(configuration: HomeConfiguration): DikcizContextMode? =
        configuration.contextModes.activeMode()

    /** Effective dock: context mode wins over profile over chrome. */
    fun effectiveChrome(configuration: HomeConfiguration): DikcizChromeConfiguration {
        val profile = DikcizProfiles.activeProfile(configuration)
        val mode = activeMode(configuration)
        return configuration.chrome.copy(
            dockMode = mode?.dockMode ?: profile.dockMode
                ?: configuration.chrome.dockMode,
            dockCount = mode?.dockCount ?: profile.dockCount
                ?: configuration.chrome.dockCount,
        )
    }

    /** Effective gestures: mode override wins over profile over base. */
    fun effectiveGestures(
        configuration: HomeConfiguration,
    ): DikcizGesturesConfiguration {
        val profileOverride =
            DikcizProfiles.activeProfile(configuration).gestureMappings
        val modeOverride = activeMode(configuration)?.gestureMappings
        if (profileOverride == null && modeOverride == null) {
            return configuration.gestures
        }
        return DikcizGesturesConfiguration(
            configuration.gestures.mappings +
                profileOverride.orEmpty() + modeOverride.orEmpty(),
        )
    }

    fun cardsQuiet(configuration: HomeConfiguration): Boolean =
        activeMode(configuration)?.cardsQuiet == true

    fun triggerAvailability(
        configuration: HomeConfiguration,
        snapshot: DikcizContextSnapshot,
    ): List<String> {
        val unavailable = mutableListOf<String>()
        for (mode in configuration.contextModes.modes) {
            for (trigger in mode.triggers) {
                DikcizContextEvaluator.matches(
                    trigger, snapshot, relaxed = false, unavailable,
                )
            }
        }
        return unavailable.distinct()
    }
}

/**
 * Private context-mode runtime state + DND pins. Lives in
 * `filesDir/control/`, excluded from backup/sync/undo like other
 * security-policy state; a corrupt store fails closed (no pins, no
 * auto state) rather than inventing authority.
 */
internal object DikcizContextModeStateStore {
    private const val FILE_NAME = "context-modes.json"
    private const val VERSION = 1

    private fun storeFile(context: Context) =
        File(context.filesDir, "control/$FILE_NAME")

    @Synchronized
    fun read(context: Context): DikcizContextModeRuntimeState {
        val file = storeFile(context)
        if (!file.exists() && !File(file.path + ".bak").exists()) {
            return DikcizContextModeRuntimeState()
        }
        return try {
            val document = JSONObject(
                AtomicFile(file).openRead().use {
                    it.readBytes().toString(StandardCharsets.UTF_8)
                },
            )
            if (document.optInt("version") != VERSION) {
                return DikcizContextModeRuntimeState()
            }
            val pins = document.optJSONObject("dndPins")
            DikcizContextModeRuntimeState(
                autoActivatedModeId = document.optString("autoActivatedModeId")
                    .takeIf(String::isNotBlank),
                manualOverrideUntilMilliseconds =
                    document.optLong("manualOverrideUntilMilliseconds"),
                lastAutoSwitchMilliseconds =
                    document.optLong("lastAutoSwitchMilliseconds"),
                triggerFalseSinceMilliseconds =
                    document.optLong("triggerFalseSinceMilliseconds"),
                previousProfileId = document.optString("previousProfileId")
                    .takeIf(String::isNotBlank),
                previousThemeId = document.optString("previousThemeId")
                    .takeIf(String::isNotBlank),
                previousThemeRecorded =
                    document.optBoolean("previousThemeRecorded"),
                previousDndFilter = document.optString("previousDndFilter")
                    .takeIf(String::isNotBlank),
                modeSetDndFilter = document.optString("modeSetDndFilter")
                    .takeIf(String::isNotBlank),
                dndPins = pins?.keys()?.asSequence()
                    ?.associateWith { pins.getString(it) }.orEmpty(),
            )
        } catch (_: Exception) {
            DikcizContextModeRuntimeState()
        }
    }

    @Synchronized
    fun write(context: Context, state: DikcizContextModeRuntimeState) {
        val file = storeFile(context)
        val parent = file.parentFile ?: return
        if (!parent.exists() && !parent.mkdirs()) return
        val document = JSONObject()
            .put("version", VERSION)
            .put(
                "autoActivatedModeId",
                state.autoActivatedModeId ?: JSONObject.NULL,
            )
            .put(
                "manualOverrideUntilMilliseconds",
                state.manualOverrideUntilMilliseconds,
            )
            .put("lastAutoSwitchMilliseconds", state.lastAutoSwitchMilliseconds)
            .put(
                "triggerFalseSinceMilliseconds",
                state.triggerFalseSinceMilliseconds,
            )
            .put("previousProfileId", state.previousProfileId ?: JSONObject.NULL)
            .put("previousThemeId", state.previousThemeId ?: JSONObject.NULL)
            .put("previousThemeRecorded", state.previousThemeRecorded)
            .put("previousDndFilter", state.previousDndFilter ?: JSONObject.NULL)
            .put("modeSetDndFilter", state.modeSetDndFilter ?: JSONObject.NULL)
            .put("dndPins", JSONObject(state.dndPins as Map<*, *>))
        val atomicFile = AtomicFile(file)
        var output: FileOutputStream? = null
        try {
            output = atomicFile.startWrite()
            output.write(document.toString(2).toByteArray(StandardCharsets.UTF_8))
            output.fd.sync()
            atomicFile.finishWrite(output)
        } catch (_: Exception) {
            output?.let(atomicFile::failWrite)
        }
    }

    /**
     * Pin the DND portion of exactly these modes. Callers gate on
     * DND authoring authority (owner / explicit command.dndSet /
     * commandDnd); this store only records.
     */
    fun pinModes(context: Context, modes: Collection<DikcizContextMode>) {
        val withDnd = modes.filter { it.dndFilter != null }
        if (withDnd.isEmpty()) return
        val state = read(context)
        write(
            context,
            state.copy(
                dndPins = state.dndPins +
                    withDnd.associate { it.id to it.pinHash() },
            ),
        )
    }

    fun dndPinned(context: Context, mode: DikcizContextMode): Boolean =
        mode.dndFilter == null ||
            read(context).dndPins[mode.id] == mode.pinHash()

    /** Record arbitrary DND pins (toggleDnd gesture mappings). */
    fun pinEntries(context: Context, pins: Map<String, String>) {
        if (pins.isEmpty()) return
        val state = read(context)
        write(context, state.copy(dndPins = state.dndPins + pins))
    }

    /**
     * Revoke pins by key. Deleting a mode/profile (or removing its
     * DND portion / toggleDnd mapping) revokes, so recreating the
     * same ID/document through config cannot resurrect authority
     * the owner pinned for the deleted unit.
     */
    fun revokePins(context: Context, keys: Collection<String>) {
        if (keys.isEmpty()) return
        val state = read(context)
        val updated = state.withoutPins(keys)
        if (updated != state) write(context, updated)
    }

    /**
     * Replace one source's toggleDnd pins with exactly [mappings]:
     * pin current toggleDnd mappings, revoke stale ones. Callers
     * gate on DND authoring authority.
     */
    fun syncToggleDndPins(
        context: Context,
        source: String,
        mappings: Map<DikcizGesture, DikcizGestureMapping>?,
    ) {
        val state = read(context)
        val kept = state.dndPins - DikcizToggleDndPins.pinKeysFor(source)
        write(
            context,
            state.copy(
                dndPins = kept + DikcizToggleDndPins.pinsFor(source, mappings),
            ),
        )
    }

    fun toggleDndPinned(
        context: Context,
        source: String,
        gesture: DikcizGesture,
        mapping: DikcizGestureMapping,
    ): Boolean = DikcizToggleDndPins.isPinned(
        read(context).dndPins, source, gesture, mapping,
    )
}

internal object DikcizContextModesCodec {
    const val CONTEXT_MODES_KEY = "contextModes"
    private const val VERSION = 1
    private val KEYS = setOf("version", "activeModeId", "modes")
    private val MODE_KEYS = setOf(
        "id", "title", "enabled", "priority", "profileId", "themeId",
        "dockMode", "dockCount", "cardsQuiet", "dndFilter",
        "gestureMappings", "triggers", "cooldownMinutes", "dwellMinutes",
    )
    private val TRIGGER_KEYS = setOf(
        "kind", "startMinute", "endMinute", "days", "percent",
        "charging", "connected", "ssid", "latitude", "longitude",
        "radiusMeters",
    )
    private val PATCH_KEYS = setOf("upsert", "delete")

    fun parseOptional(
        launcher: JSONObject,
        context: String,
    ): DikcizContextModesConfiguration {
        if (!launcher.has(CONTEXT_MODES_KEY)) {
            return DikcizContextModesConfiguration()
        }
        val modesContext = "$context.$CONTEXT_MODES_KEY"
        val document = launcher.opt(CONTEXT_MODES_KEY) as? JSONObject
            ?: throw HomeConfigException("$modesContext must be an object")
        return parse(document, modesContext)
    }

    fun parse(
        document: JSONObject,
        context: String,
    ): DikcizContextModesConfiguration {
        DikcizStrictJson.requireOnlyKeys(document, KEYS, context)
        DikcizStrictJson.requireVersion(document, context, VERSION)
        val modes = DikcizStrictJson.objectList(
            document, "modes", context,
            DikcizContextModesConfiguration.MAXIMUM_MODES,
        ).mapIndexed { index, mode ->
            parseMode(mode, "$context.modes[$index]")
        }
        val configuration = DikcizContextModesConfiguration(
            activeModeId = DikcizStrictJson.optionalString(
                document, "activeModeId", context, 80,
                DikcizStrictJson.ID_PATTERN,
            ),
            modes = modes,
        )
        validate(configuration, context)
        return configuration
    }

    fun parseMode(document: JSONObject, context: String): DikcizContextMode {
        DikcizStrictJson.requireOnlyKeys(document, MODE_KEYS, context)
        val mode = DikcizContextMode(
            id = DikcizStrictJson.requireString(
                document, "id", context, 80, DikcizStrictJson.ID_PATTERN,
            ),
            title = DikcizStrictJson.requireString(document, "title", context, 120),
            enabled = DikcizStrictJson.optionalBoolean(
                document, "enabled", context, true,
            ),
            priority = DikcizStrictJson.optionalInt(
                document, "priority", context, 0, -100..100,
            ),
            profileId = DikcizStrictJson.optionalString(
                document, "profileId", context, 80,
                DikcizStrictJson.ID_PATTERN,
            ),
            themeId = DikcizStrictJson.optionalString(
                document, "themeId", context, 80, DikcizStrictJson.ID_PATTERN,
            ),
            dockMode = DikcizStrictJson.optionalString(
                document, "dockMode", context, 32,
            )?.let { value ->
                DikcizDockMode.fromPersistedValue(value)
                    ?: throw HomeConfigException("$context.dockMode is invalid")
            },
            dockCount = if (document.has("dockCount")) {
                DikcizStrictJson.optionalInt(
                    document, "dockCount", context,
                    DikcizChromeConfiguration.DEFAULT_DOCK_COUNT,
                    DikcizChromeConfiguration.MINIMUM_DOCK_COUNT..
                        DikcizChromeConfiguration.MAXIMUM_DOCK_COUNT,
                )
            } else {
                null
            },
            cardsQuiet = DikcizStrictJson.optionalBoolean(
                document, "cardsQuiet", context, false,
            ),
            dndFilter = DikcizStrictJson.optionalString(
                document, "dndFilter", context, 32,
            )?.let { value ->
                DikcizDndFilter.fromPersistedValue(value)
                    ?: throw HomeConfigException("$context.dndFilter is invalid")
            },
            gestureMappings = if (document.has("gestureMappings")) {
                DikcizGesturesCodec.parseMappings(
                    document.opt("gestureMappings") as? JSONObject
                        ?: throw HomeConfigException(
                            "$context.gestureMappings must be an object",
                        ),
                    "$context.gestureMappings",
                )
            } else {
                null
            },
            triggers = DikcizStrictJson.objectList(
                document, "triggers", context,
                DikcizContextModesConfiguration.MAXIMUM_TRIGGERS,
            ).mapIndexed { index, trigger ->
                parseTrigger(trigger, "$context.triggers[$index]")
            },
            cooldownMinutes = DikcizStrictJson.optionalInt(
                document, "cooldownMinutes", context,
                DikcizContextMode.DEFAULT_COOLDOWN_MINUTES, 0..1440,
            ),
            dwellMinutes = DikcizStrictJson.optionalInt(
                document, "dwellMinutes", context, 0, 0..1440,
            ),
        )
        validateMode(mode, context)
        return mode
    }

    fun parseTrigger(
        document: JSONObject,
        context: String,
    ): DikcizContextTrigger {
        DikcizStrictJson.requireOnlyKeys(document, TRIGGER_KEYS, context)
        val kindValue = DikcizStrictJson.requireString(
            document, "kind", context, 32,
        )
        val kind = DikcizContextTriggerKind.fromPersistedValue(kindValue)
            ?: throw HomeConfigException("$context.kind is not a trigger kind")
        val days = if (document.has("days")) {
            val array = document.opt("days") as? JSONArray
                ?: throw HomeConfigException("$context.days must be an array")
            if (array.length() > 7) {
                throw HomeConfigException("$context.days must contain at most 7 days")
            }
            List(array.length()) { index ->
                val value = array.opt(index) as? Number
                    ?: throw HomeConfigException("$context.days[$index] must be 1 to 7")
                if (value.toDouble() != value.toLong().toDouble() ||
                    value.toInt() !in 1..7
                ) {
                    throw HomeConfigException("$context.days[$index] must be 1 to 7")
                }
                value.toInt()
            }.also {
                if (it.distinct().size != it.size) {
                    throw HomeConfigException("$context.days must not contain duplicates")
                }
            }
        } else {
            emptyList()
        }
        val trigger = DikcizContextTrigger(
            kind = kind,
            startMinute = if (document.has("startMinute")) {
                DikcizStrictJson.optionalInt(
                    document, "startMinute", context, 0, 0..1439,
                )
            } else {
                null
            },
            endMinute = if (document.has("endMinute")) {
                DikcizStrictJson.optionalInt(
                    document, "endMinute", context, 0, 0..1439,
                )
            } else {
                null
            },
            days = days,
            percent = if (document.has("percent")) {
                DikcizStrictJson.optionalInt(
                    document, "percent", context, 0, 0..100,
                )
            } else {
                null
            },
            charging = if (document.has("charging")) {
                DikcizStrictJson.optionalBoolean(
                    document, "charging", context, false,
                )
            } else {
                null
            },
            connected = if (document.has("connected")) {
                DikcizStrictJson.optionalBoolean(
                    document, "connected", context, false,
                )
            } else {
                null
            },
            ssid = DikcizStrictJson.optionalString(document, "ssid", context, 64),
            latitude = if (document.has("latitude")) {
                DikcizStrictJson.optionalDouble(
                    document, "latitude", context, 0.0, -90.0..90.0,
                )
            } else {
                null
            },
            longitude = if (document.has("longitude")) {
                DikcizStrictJson.optionalDouble(
                    document, "longitude", context, 0.0, -180.0..180.0,
                )
            } else {
                null
            },
            radiusMeters = if (document.has("radiusMeters")) {
                DikcizStrictJson.optionalInt(
                    document, "radiusMeters", context, 0, 10..100_000,
                )
            } else {
                null
            },
        )
        validateTrigger(trigger, context)
        return trigger
    }

    fun validateTrigger(trigger: DikcizContextTrigger, context: String) {
        val present = listOfNotNull(
            trigger.startMinute?.let { "startMinute" },
            trigger.endMinute?.let { "endMinute" },
            trigger.days.takeIf { it.isNotEmpty() }?.let { "days" },
            trigger.percent?.let { "percent" },
            trigger.charging?.let { "charging" },
            trigger.connected?.let { "connected" },
            trigger.ssid?.let { "ssid" },
            trigger.latitude?.let { "latitude" },
            trigger.longitude?.let { "longitude" },
            trigger.radiusMeters?.let { "radiusMeters" },
        ).toSet()
        val required = when (trigger.kind) {
            DikcizContextTriggerKind.TimeWindow ->
                setOf("startMinute", "endMinute")
            DikcizContextTriggerKind.BatteryBelow,
            DikcizContextTriggerKind.BatteryAbove,
            -> setOf("percent")
            DikcizContextTriggerKind.Charging -> setOf("charging")
            DikcizContextTriggerKind.WifiConnected -> setOf("connected")
            DikcizContextTriggerKind.WifiSsid -> setOf("ssid")
            DikcizContextTriggerKind.LocationRadius ->
                setOf("latitude", "longitude", "radiusMeters")
        }
        val allowed = if (trigger.kind == DikcizContextTriggerKind.TimeWindow) {
            required + "days"
        } else {
            required
        }
        if (!present.containsAll(required)) {
            throw HomeConfigException(
                "$context requires ${required.sorted().joinToString()} " +
                    "for ${trigger.kind.persistedValue}",
            )
        }
        if (present.any { it !in allowed }) {
            throw HomeConfigException(
                "$context carries a field ${trigger.kind.persistedValue} does not use",
            )
        }
        if (trigger.kind == DikcizContextTriggerKind.TimeWindow &&
            trigger.startMinute == trigger.endMinute
        ) {
            throw HomeConfigException(
                "$context time window must not be empty; use startMinute != endMinute",
            )
        }
    }

    fun validateMode(mode: DikcizContextMode, context: String) {
        DikcizStrictJson.validateText(
            mode.id, "$context.id", 80, DikcizStrictJson.ID_PATTERN,
        )
        DikcizStrictJson.validateText(mode.title, "$context.title", 120)
        if (mode.priority !in -100..100) {
            throw HomeConfigException("$context.priority must be -100 to 100")
        }
        if (mode.cooldownMinutes !in 0..1440 || mode.dwellMinutes !in 0..1440) {
            throw HomeConfigException(
                "$context cooldown/dwell minutes must be 0 to 1440",
            )
        }
        if (mode.triggers.size > DikcizContextModesConfiguration.MAXIMUM_TRIGGERS) {
            throw HomeConfigException("$context.triggers has too many entries")
        }
        mode.triggers.forEachIndexed { index, trigger ->
            validateTrigger(trigger, "$context.triggers[$index]")
        }
        mode.gestureMappings?.values?.forEach { mapping ->
            DikcizGesturesCodec.validateAction(
                mapping.action, "$context.gestureMappings",
            )
        }
    }

    fun validate(
        configuration: DikcizContextModesConfiguration,
        context: String,
    ) {
        if (configuration.modes.size >
            DikcizContextModesConfiguration.MAXIMUM_MODES
        ) {
            throw HomeConfigException(
                "$context.modes must contain at most " +
                    "${DikcizContextModesConfiguration.MAXIMUM_MODES} modes",
            )
        }
        val ids = configuration.modes.map { it.id.lowercase() }
        if (ids.distinct().size != ids.size) {
            throw HomeConfigException("$context.modes has duplicate mode IDs")
        }
        configuration.modes.forEachIndexed { index, mode ->
            validateMode(mode, "$context.modes[$index]")
        }
        val active = configuration.activeModeId
        if (active != null && configuration.modes.none { it.id == active }) {
            throw HomeConfigException(
                "$context.activeModeId does not identify a mode",
            )
        }
    }

    /** Cross-check mode profile references against real profiles. */
    fun validateAgainstProfiles(
        configuration: DikcizContextModesConfiguration,
        profileIds: Set<String>,
        context: String,
    ) {
        for (mode in configuration.modes) {
            val profileId = mode.profileId ?: continue
            if (profileId !in profileIds) {
                throw HomeConfigException(
                    "$context mode ${mode.id} references missing profile $profileId",
                )
            }
        }
    }

    /**
     * `contextModesUpdate` patch: upsert/delete modes. Deleting
     * the active mode deactivates it in the same revision.
     * Returns the updated configuration and the upserted modes
     * (for DND pinning by the caller).
     */
    fun applyPatch(
        current: DikcizContextModesConfiguration,
        patch: JSONObject,
        context: String,
    ): Pair<DikcizContextModesConfiguration, List<DikcizContextMode>> {
        DikcizStrictJson.requireOnlyKeys(patch, PATCH_KEYS, context)
        if (patch.length() == 0) {
            throw HomeConfigException("$context must change at least one field")
        }
        var modes = current.modes
        val upserts = if (patch.has("upsert")) {
            DikcizStrictJson.objectList(
                patch, "upsert", context,
                DikcizContextModesConfiguration.MAXIMUM_MODES,
            ).mapIndexed { index, mode ->
                parseMode(mode, "$context.upsert[$index]")
            }
        } else {
            emptyList()
        }
        for (upsert in upserts) {
            modes = modes.filterNot { it.id == upsert.id } + upsert
        }
        if (patch.has("delete")) {
            val deletions = DikcizStrictJson.stringList(
                patch, "delete", context,
                DikcizContextModesConfiguration.MAXIMUM_MODES, 80,
                DikcizStrictJson.ID_PATTERN,
            )
            for (id in deletions) {
                if (modes.none { it.id == id }) {
                    throw HomeConfigException("$context.delete names unknown mode $id")
                }
            }
            modes = modes.filterNot { it.id in deletions }
        }
        val updated = DikcizContextModesConfiguration(
            activeModeId = current.activeModeId
                ?.takeIf { id -> modes.any { it.id == id } },
            modes = modes,
        )
        validate(updated, context)
        return updated to upserts
    }

    fun DikcizContextModesConfiguration.toJson(): JSONObject = JSONObject()
        .put("version", VERSION)
        .apply {
            activeModeId?.let { put("activeModeId", it) }
            put("modes", JSONArray(modes.map(DikcizContextMode::toJson)))
        }

    fun resultJson(
        context: Context,
        configuration: HomeConfiguration,
        includeTriggerDetails: Boolean,
    ): JSONObject {
        val modes = configuration.contextModes
        val snapshot = DikcizContextModes.snapshot(context)
        val state = DikcizContextModeStateStore.read(context)
        return JSONObject()
            .put("version", VERSION)
            .put("activeModeId", modes.activeModeId ?: JSONObject.NULL)
            .put(
                "modes",
                JSONArray(modes.modes.map { mode ->
                    mode.toJson().apply {
                        put("active", mode.id == modes.activeModeId)
                        put(
                            "dndPinned",
                            DikcizContextModeStateStore.dndPinned(context, mode),
                        )
                        if (!includeTriggerDetails) {
                            // SSID/location trigger values are
                            // sensitive: bundle holders see kinds only.
                            put(
                                "triggers",
                                JSONArray(mode.triggers.map { trigger ->
                                    JSONObject().put(
                                        "kind", trigger.kind.persistedValue,
                                    )
                                }),
                            )
                        }
                    }
                }),
            )
            .put(
                "unavailableTriggers",
                JSONArray(
                    DikcizContextModes.triggerAvailability(
                        configuration, snapshot,
                    ),
                ),
            )
            .put("autoActivatedModeId", state.autoActivatedModeId ?: JSONObject.NULL)
            .put(
                "manualOverrideUntilMilliseconds",
                state.manualOverrideUntilMilliseconds,
            )
            .put("dnd", DikcizDnd.document(context))
    }
}

/**
 * Two-phase mode activation shared by the command, gesture,
 * automation-action and trigger-evaluator paths: [plan] computes
 * the configuration revision to save; the caller saves it (one
 * journaled revision) and only then calls [applySideEffects] for
 * the DND change and private-state bookkeeping, so a failed save
 * never leaves DND switched without the mode.
 */
internal data class DikcizModeActivationPlan(
    val updatedConfiguration: HomeConfiguration,
    val modeId: String?,
    val previousProfileId: String?,
    val previousThemeId: String? = null,
    val previousThemeRecorded: Boolean = false,
    val dndFilterToSet: DikcizDndFilter?,
    val dndSkippedReason: String?,
    val restoreDndFilter: DikcizDndFilter?,
)

internal object DikcizContextModeActivation {
    const val DEFAULT_MANUAL_OVERRIDE_MINUTES = 240

    /** Pre-mode composition to restore on deactivation. */
    internal data class PreviousComposition(
        val previousProfileId: String?,
        val previousThemeId: String?,
        val previousThemeRecorded: Boolean,
    )

    /**
     * Pure chained-switch decision: when a mode is already active,
     * the original pre-mode profile/theme recorded for it carries
     * over (manual and auto chains alike); otherwise the current
     * profile/theme is recorded when the new mode changes them.
     */
    fun previousComposition(
        chained: Boolean,
        state: DikcizContextModeRuntimeState,
        currentProfileId: String,
        modeProfileId: String?,
        modeThemeId: String?,
        targetProfileThemeId: String?,
        currentThemeId: String?,
    ): PreviousComposition {
        val previousProfileId = state.previousProfileId
            ?.takeIf { chained }
            ?: currentProfileId.takeIf { modeProfileId != null }
        var recorded = state.previousThemeRecorded && chained
        var themeId = state.previousThemeId.takeIf { recorded }
        if (!recorded && (modeThemeId != null ||
                targetProfileThemeId != null)
        ) {
            recorded = true
            themeId = currentThemeId
        }
        return PreviousComposition(previousProfileId, themeId, recorded)
    }

    /** Pure override decision (manual deactivation included). */
    fun manualOverrideUntil(
        nowMilliseconds: Long,
        manual: Boolean,
        manualOverrideMinutes: Int,
        preserveManualState: Boolean,
        existingUntilMilliseconds: Long,
    ): Long = when {
        preserveManualState -> existingUntilMilliseconds
        manual -> nowMilliseconds + manualOverrideMinutes * 60_000L
        else -> 0
    }

    /**
     * [dndAuthorized] is the caller's DND authority verdict
     * (DikcizActorPipeline.mayApplyModeDnd): without it the DND
     * portion — set on activation, restore on deactivation — is
     * skipped and reported, while profile/theme/dock/quiet still
     * apply. [reapply] is an upsert of the already-active mode:
     * composition removals (profile/theme/DND) revert immediately
     * instead of waiting for deactivation. [dndPinnedOverride]
     * lets an authorized upsert plan against the pin it is about
     * to write after the config save commits.
     */
    fun plan(
        context: Context,
        configuration: HomeConfiguration,
        modeId: String?,
        dndAuthorized: Boolean = true,
        reapply: Boolean = false,
        dndPinnedOverride: Boolean? = null,
    ): DikcizModeActivationPlan? {
        val state = DikcizContextModeStateStore.read(context)
        val currentProfileId = DikcizProfiles.activeProfile(configuration).id
        val chained = configuration.contextModes.activeModeId != null
        if (modeId == null) {
            var updated = DikcizContextModes.applyMode(
                configuration, null,
                restoreProfileId = state.previousProfileId,
            ) ?: return null
            if (state.previousThemeRecorded) {
                updated = updated.copy(
                    selectedThemeID = state.previousThemeId,
                )
            }
            val currentDnd = DikcizDnd.currentFilter(context)
            val restore = state.previousDndFilter
                ?.let(DikcizDndFilter::fromPersistedValue)
                ?.takeIf {
                    state.modeSetDndFilter != null &&
                        currentDnd?.persistedValue == state.modeSetDndFilter
                }
            return DikcizModeActivationPlan(
                updatedConfiguration = updated,
                modeId = null,
                previousProfileId = null,
                dndFilterToSet = null,
                dndSkippedReason = if (restore != null && !dndAuthorized) {
                    "dnd_not_authorized"
                } else {
                    null
                },
                restoreDndFilter = restore?.takeIf { dndAuthorized },
            )
        }
        val mode = configuration.contextModes.mode(modeId) ?: return null
        var updated = DikcizContextModes.applyMode(configuration, modeId)
            ?: return null
        // Chained switches (manual or auto) preserve the original
        // pre-mode profile/theme: deactivation returns home, not
        // to the previous mode's composition.
        val targetProfileTheme = mode.profileId?.let { profileId ->
            DikcizProfiles.effectiveProfiles(configuration)
                .firstOrNull { it.id == profileId }?.themeId
        }
        val previous = previousComposition(
            chained = chained,
            state = state,
            currentProfileId = currentProfileId,
            modeProfileId = mode.profileId,
            modeThemeId = mode.themeId,
            targetProfileThemeId = targetProfileTheme,
            currentThemeId = configuration.selectedThemeID,
        )
        var previousProfileId = previous.previousProfileId
        var previousThemeRecorded = previous.previousThemeRecorded
        var previousThemeId = previous.previousThemeId
        var restoreDndFilter: DikcizDndFilter? = null
        if (reapply) {
            // Upsert of the active mode: removals revert now.
            if (mode.profileId == null && state.previousProfileId != null) {
                updated = DikcizProfiles.applySwitch(
                    updated, state.previousProfileId,
                ) ?: updated
                // The mode's own theme still wins over the restored
                // profile's theme.
                if (mode.themeId != null) {
                    updated = updated.copy(selectedThemeID = mode.themeId)
                }
                previousProfileId = null
            }
            if (mode.themeId == null && targetProfileTheme == null &&
                state.previousThemeRecorded
            ) {
                updated = updated.copy(
                    selectedThemeID = state.previousThemeId,
                )
                previousThemeRecorded = false
                previousThemeId = null
            }
            if (mode.dndFilter == null && dndAuthorized) {
                val currentDnd = DikcizDnd.currentFilter(context)
                restoreDndFilter = state.previousDndFilter
                    ?.let(DikcizDndFilter::fromPersistedValue)
                    ?.takeIf {
                        state.modeSetDndFilter != null &&
                            currentDnd?.persistedValue ==
                            state.modeSetDndFilter
                    }
            }
        }
        val pinned = dndPinnedOverride
            ?: DikcizContextModeStateStore.dndPinned(context, mode)
        val dndSkippedReason = when {
            mode.dndFilter == null -> null
            !dndAuthorized -> "dnd_not_authorized"
            !pinned -> "dnd_not_pinned"
            !DikcizDnd.policyAccessGranted(context) ->
                "permission_required"
            else -> null
        }
        return DikcizModeActivationPlan(
            updatedConfiguration = updated,
            modeId = modeId,
            previousProfileId = previousProfileId,
            previousThemeId = previousThemeId,
            previousThemeRecorded = previousThemeRecorded,
            dndFilterToSet = mode.dndFilter?.takeIf { dndSkippedReason == null },
            dndSkippedReason = dndSkippedReason,
            restoreDndFilter = restoreDndFilter,
        )
    }

    /**
     * Apply DND + private state after the config save committed.
     * Manual activation AND manual deactivation both hold against
     * trigger evaluation for [manualOverrideMinutes] (default
     * 240): deactivating by hand must not let the still-matching
     * trigger reactivate the mode on the next evaluation. Auto
     * activation records itself for trigger deactivation.
     * [preserveManualState] is an upsert-reapply of the active
     * mode: override/auto bookkeeping carries over unchanged.
     */
    fun applySideEffects(
        context: Context,
        plan: DikcizModeActivationPlan,
        manual: Boolean,
        manualOverrideMinutes: Int = DEFAULT_MANUAL_OVERRIDE_MINUTES,
        preserveManualState: Boolean = false,
    ): JSONObject {
        val now = System.currentTimeMillis()
        val state = DikcizContextModeStateStore.read(context)
        var dndOutcome: String? = null
        var previousDndFilter = state.previousDndFilter
        var modeSetDndFilter = state.modeSetDndFilter
        if (plan.dndFilterToSet != null) {
            if (modeSetDndFilter == null) {
                previousDndFilter = DikcizDnd.currentFilter(context)
                    ?.persistedValue
            }
            val result = DikcizDnd.setFilter(context, plan.dndFilterToSet)
            dndOutcome = result.optString("outcome")
            modeSetDndFilter = if (dndOutcome == "applied" ||
                dndOutcome == "requested"
            ) {
                plan.dndFilterToSet.persistedValue
            } else {
                modeSetDndFilter
            }
        } else if (plan.dndSkippedReason != null) {
            dndOutcome = plan.dndSkippedReason
        }
        if (plan.restoreDndFilter != null) {
            val result = DikcizDnd.setFilter(context, plan.restoreDndFilter)
            dndOutcome = result.optString("outcome")
            previousDndFilter = null
            modeSetDndFilter = null
        }
        if (plan.modeId == null &&
            plan.dndSkippedReason != "dnd_not_authorized"
        ) {
            // An unauthorized deactivation skips the DND restore
            // and keeps the bookkeeping, so a later authorized
            // activation/deactivation can still restore the
            // pre-mode filter while it remains mode-set.
            previousDndFilter = null
            modeSetDndFilter = null
        }
        val manualOverrideUntil = manualOverrideUntil(
            now, manual, manualOverrideMinutes, preserveManualState,
            state.manualOverrideUntilMilliseconds,
        )
        DikcizContextModeStateStore.write(
            context,
            state.copy(
                autoActivatedModeId = when {
                    preserveManualState -> state.autoActivatedModeId
                    plan.modeId == null -> null
                    manual -> null
                    else -> plan.modeId
                },
                manualOverrideUntilMilliseconds = manualOverrideUntil,
                lastAutoSwitchMilliseconds = if (manual || preserveManualState) {
                    state.lastAutoSwitchMilliseconds
                } else {
                    now
                },
                triggerFalseSinceMilliseconds = 0,
                previousProfileId = plan.previousProfileId,
                previousThemeId = plan.previousThemeId,
                previousThemeRecorded = plan.previousThemeRecorded,
                previousDndFilter = previousDndFilter,
                modeSetDndFilter = modeSetDndFilter,
            ),
        )
        return JSONObject()
            .put("activeModeId", plan.modeId ?: JSONObject.NULL)
            .put("dndOutcome", dndOutcome ?: JSONObject.NULL)
            .put(
                "dndSkippedReason",
                plan.dndSkippedReason ?: JSONObject.NULL,
            )
            .put("manualOverrideUntilMilliseconds", manualOverrideUntil)
    }
}
