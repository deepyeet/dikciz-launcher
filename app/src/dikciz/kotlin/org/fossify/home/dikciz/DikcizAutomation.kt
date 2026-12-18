package org.fossify.home.dikciz

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.os.Build
import org.json.JSONObject

internal object DikcizAutomationApi {
    const val CURRENT_VERSION = 1
}

internal object DikcizAutomationEventNames {
    const val MAXIMUM_CUSTOM_EVENT_NAME_CHARACTERS = 128

    private val customEventNamePattern = Regex("^[A-Za-z][A-Za-z0-9_.:-]*$")

    fun isValidCustomName(value: String): Boolean {
        return value.length in 1..MAXIMUM_CUSTOM_EVENT_NAME_CHARACTERS &&
            NUL_CHARACTER !in value &&
            customEventNamePattern.matches(value)
    }

    private const val NUL_CHARACTER = '\u0000'
}

internal object DikcizAutomationEventPayload {
    const val ACCURACY = "accuracy"
    const val ALTITUDE = "altitude"
    const val BEARING = "bearing"
    const val LATITUDE = "latitude"
    const val LONGITUDE = "longitude"
    const val PACKAGE_NAME = "packageName"
    const val PROVIDER = "provider"
    const val SENSOR_TYPE = "sensorType"
    const val SPEED = "speed"
}

internal object DikcizAutomationSensorPermission {
    const val HEALTH_READ_HEART_RATE_PERMISSION = "android.permission.health.READ_HEART_RATE"
    const val HEALTH_READ_HEALTH_DATA_IN_BACKGROUND_PERMISSION =
        "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND"

    fun hasActivityRecognitionPermission(context: Context): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            context.hasPermission(Manifest.permission.ACTIVITY_RECOGNITION)
    }

    fun hasLegacyBodySensorsPermission(context: Context): Boolean {
        return !usesGranularHealthPermissions() && context.hasPermission(Manifest.permission.BODY_SENSORS)
    }

    fun hasLegacyBodySensorsBackgroundPermission(context: Context): Boolean {
        return !usesGranularHealthPermissions() &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.hasPermission(Manifest.permission.BODY_SENSORS_BACKGROUND)
    }

    fun hasHeartRatePermission(context: Context): Boolean {
        if (usesGranularHealthPermissions()) {
            return context.hasPermission(HEALTH_READ_HEART_RATE_PERMISSION)
        }
        return hasLegacyBodySensorsPermission(context)
    }

    fun hasHeartRateBackgroundPermission(context: Context): Boolean {
        if (usesGranularHealthPermissions()) {
            return context.hasPermission(HEALTH_READ_HEALTH_DATA_IN_BACKGROUND_PERMISSION)
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return true
        }
        return hasLegacyBodySensorsBackgroundPermission(context)
    }

    fun hasPermission(context: Context, sensorType: Int): Boolean {
        if (sensorType == Sensor.TYPE_STEP_COUNTER || sensorType == Sensor.TYPE_STEP_DETECTOR) {
            return hasActivityRecognitionPermission(context)
        }
        if (sensorType == Sensor.TYPE_HEART_RATE) {
            return hasHeartRatePermission(context) && hasHeartRateBackgroundPermission(context)
        }
        return true
    }

    fun requiresActivityRecognition(sensorTypes: Collection<Int>): Boolean {
        return sensorTypes.any { sensorType ->
            sensorType == Sensor.TYPE_STEP_COUNTER || sensorType == Sensor.TYPE_STEP_DETECTOR
        }
    }

    fun requiresHeartRate(sensorTypes: Collection<Int>): Boolean {
        return Sensor.TYPE_HEART_RATE in sensorTypes
    }

    fun usesGranularHealthPermissions(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA
    }

    private fun Context.hasPermission(permission: String): Boolean {
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    }
}

internal data class DikcizAutomationConfiguration(
    val apiVersion: Int = DikcizAutomationApi.CURRENT_VERSION,
    val policies: List<DikcizAutomationPolicy> = emptyList(),
    val scripts: List<DikcizAutomationScript> = emptyList(),
) {
    fun policy(id: String): DikcizAutomationPolicy? = policies.firstOrNull { it.id == id }

    fun isEnabled(): Boolean = scripts.any { script ->
        script.enabled
    }

    fun requiresBackgroundService(): Boolean {
        return scripts.any { script ->
            script.enabled && script.subscriptions.any { subscription ->
                subscription.event != DikcizAutomationEventType.NotificationPosted &&
                    subscription.event != DikcizAutomationEventType.NotificationRemoved &&
                subscription.event != DikcizAutomationEventType.MediaSession &&
                subscription.event != DikcizAutomationEventType.SmsReceived &&
                    subscription.event != DikcizAutomationEventType.DeviceAdminState &&
                    subscription.event != DikcizAutomationEventType.ClipboardChanged &&
                    subscription.event != DikcizAutomationEventType.WidgetChanged &&
                    subscription.event != DikcizAutomationEventType.Custom &&
                    subscription.event != DikcizAutomationEventType.Manual &&
                    subscription.event != DikcizAutomationEventType.ConfigChanged &&
                    subscription.event != DikcizAutomationEventType.AppLaunched &&
                    subscription.event != DikcizAutomationEventType.AgentCardPosted &&
                    subscription.event != DikcizAutomationEventType.AgentCardAction &&
                    subscription.event != DikcizAutomationEventType.ProfileChanged &&
                    subscription.event != DikcizAutomationEventType.ContextModeChanged
            }
        }
    }

    fun requiresActivityRecognitionSensorAccess(): Boolean {
        return DikcizAutomationSensorPermission.requiresActivityRecognition(activeSensorTypes())
    }

    fun requiresHeartRateSensorAccess(): Boolean {
        return DikcizAutomationSensorPermission.requiresHeartRate(activeSensorTypes())
    }

    private fun activeSensorTypes(): Set<Int> {
        return scripts.asSequence()
            .filter(DikcizAutomationScript::enabled)
            .flatMap(DikcizAutomationScript::subscriptions)
            .filter { subscription -> subscription.event == DikcizAutomationEventType.Sensor }
            .flatMap(DikcizAutomationSubscription::sensorTypes)
            .toSet()
    }
}

internal data class DikcizAutomationPolicy(
    val id: String,
    val title: String,
    val enabled: Boolean,
    val capabilities: Set<DikcizAutomationCapability>,
    val actions: Set<DikcizAutomationActionCapability>,
    val mediaSessionPackages: List<String> = emptyList(),
    val notificationActionPackages: List<String> = emptyList(),
)

internal data class DikcizAutomationScript(
    val scriptID: String,
    val policyID: String,
    val enabled: Boolean,
    val subscriptions: List<DikcizAutomationSubscription>,
)

internal data class DikcizAutomationSubscription(
    val event: DikcizAutomationEventType,
    val minimumIntervalMilliseconds: Long,
    val coalescingKey: String?,
    val packageNames: List<String> = emptyList(),
    val sensorTypes: List<Int> = emptyList(),
    val samplingPeriodMicroseconds: Int? = null,
    val alarmIntervalMilliseconds: Long? = null,
    val locationPrecision: DikcizLocationPrecision? = null,
    val healthRefreshIntervalMilliseconds: Long? = null,
    val customEventName: String? = null,
)

internal enum class DikcizAutomationCapability(
    val persistedValue: String,
) {
    Time("time"),
    Battery("battery"),
    Charging("charging"),
    PowerSaveState("powerSaveState"),
    DeviceIdleState("deviceIdleState"),
    NightModeState("nightModeState"),
    DeviceConfiguration("deviceConfiguration"),
    AppPackagesMetadata("appPackagesMetadata"),
    RingerModeState("ringerModeState"),
    InterruptionFilterState("interruptionFilterState"),
    Connectivity("connectivity"),
    ThermalState("thermalState"),
    BluetoothState("bluetoothState"),
    Screen("screen"),
    UserPresence("userPresence"),
    Alarm("alarm"),
    Sensors("sensors"),
    HealthSteps("healthSteps"),
    LocationApproximate("locationApproximate"),
    LocationPrecise("locationPrecise"),
    CalendarEventsMetadata("calendarEventsMetadata"),
    CalendarEventsContent("calendarEventsContent"),
    ContactsMetadata("contactsMetadata"),
    PhoneState("phoneState"),
    SmsMetadata("smsMetadata"),
    SmsContent("smsContent"),
    NotificationsMetadata("notificationsMetadata"),
    NotificationsContent("notificationsContent"),
    MediaSessionsMetadata("mediaSessionsMetadata"),
    MediaSessionsContent("mediaSessionsContent"),
    ClipboardMetadata("clipboardMetadata"),
    ClipboardContent("clipboardContent"),
    Accessibility("accessibility"),
    WidgetState("widgetState"),
    DeviceAdministration("deviceAdministration"),
    ManualTrigger("manualTrigger"),
    // T2 change feed: metadata-only families. Each is a new capability so
    // no existing policy silently gains config/card/usage events (G1).
    ConfigMetadata("configMetadata"),
    AppUsageMetadata("appUsageMetadata"),
    AgentCardsMetadata("agentCardsMetadata"),
    // T4 change-feed metadata families: new capabilities so no
    // existing policy silently gains profile/mode events (G1).
    ProfileMetadata("profileMetadata"),
    ContextModeMetadata("contextModeMetadata"),
    // T8: sensor-trigger events are a new capability so existing
    // sensors policies do not silently gain trigger transitions.
    SensorTriggers("sensorTriggers"),
    ;

    companion object {
        fun fromPersistedValue(value: String): DikcizAutomationCapability? {
            return entries.firstOrNull { it.persistedValue == value }
        }
    }
}

internal enum class DikcizAutomationActionCapability(
    val persistedValue: String,
) {
    SelectPage("selectPage"),
    PatchWidget("patchWidget"),
    PatchState("patchState"),
    PatchDom("patchDom"),
    LaunchApp("launchApp"),
    AppAction("appAction"),
    PostNotification("postNotification"),
    SendSms("sendSms"),
    ExplicitIntent("explicitIntent"),
    EmitEvent("emitEvent"),
    MediaControl("mediaControl"),
    MediaVolume("mediaVolume"),
    NotificationControl("notificationControl"),
    LockDevice("lockDevice"),
    AccessibilityAction("accessibilityAction"),
    AccessibilityGesture("accessibilityGesture"),
    AccessibilityGlobalAction("accessibilityGlobalAction"),
    // Hardened fork: explicit policy grants for owner-equivalent command
    // types reached through context.request / dikciz.command. Absent grant
    // means the script/widget bridge denies the command.
    CommandShell("commandShell"),
    CommandInstall("commandInstall"),
    CommandTokens("commandTokens"),
    CommandConfig("commandConfig"),
    CommandLauncher("commandLauncher"),
    CommandLauncherChrome("commandLauncherChrome"),
    CommandControlKeepalive("commandControlKeepalive"),
    // T1a (design R1): every command cell names exactly one bucket grant.
    // DATA_READ/DATA_WRITE are split by resource domain; granting a script
    // calendar reads never implies SMS reads, and no umbrella grant exists.
    CommandUiControl("commandUiControl"),
    CommandDeviceControl("commandDeviceControl"),
    CommandComms("commandComms"),
    CommandAudit("commandAudit"),
    CommandWrapper("commandWrapper"),
    CommandAutomation("commandAutomation"),
    CommandBackup("commandBackup"),
    CommandCustomApps("commandCustomApps"),
    CommandIntent("commandIntent"),
    CommandApps("commandApps"),
    CommandClipboard("commandClipboard"),
    CommandDataReadContacts("commandDataRead.contacts"),
    CommandDataReadCalendar("commandDataRead.calendar"),
    CommandDataReadSms("commandDataRead.sms"),
    CommandDataReadCallLog("commandDataRead.callLog"),
    CommandDataReadMedia("commandDataRead.media"),
    CommandDataReadFiles("commandDataRead.files"),
    CommandDataReadHealth("commandDataRead.health"),
    CommandDataReadLocation("commandDataRead.location"),
    CommandDataReadNotifications("commandDataRead.notifications"),
    CommandDataReadUsage("commandDataRead.usage"),
    CommandDataReadSearchOwner("commandDataRead.searchOwner"),
    CommandDataReadAppInventory("commandDataRead.appInventory"),
    CommandDataReadDeviceTelemetry("commandDataRead.deviceTelemetry"),
    CommandDataWriteContacts("commandDataWrite.contacts"),
    CommandDataWriteCalendar("commandDataWrite.calendar"),
    CommandDataWriteFiles("commandDataWrite.files"),
    CommandDataWriteHealth("commandDataWrite.health"),
    CommandDataWriteLocation("commandDataWrite.location"),
    CommandDataWriteNotifications("commandDataWrite.notifications"),
    CommandDataWriteSearchOwner("commandDataWrite.searchOwner"),
    // T1b foundations: new buckets get their own grants so no existing
    // script grant silently widens (G1).
    CommandCapabilities("commandCapabilities"),
    CommandDataReadState("commandDataRead.state"),
    CommandDataReadPresence("commandDataRead.presence"),
    CommandWake("commandWake"),
    // Undo/config-diff get their own grants: riding commandConfig
    // would silently widen every existing config script to journal
    // rollback and pre-image diffs.
    CommandUndo("commandUndo"),
    CommandConfigDiff("commandConfigDiff"),
    // T2: new buckets get their own grants (G1). layoutApply has a
    // dedicated bucket: riding commandLauncher would silently widen
    // every existing launcher script to atomic batches (0.42.1 review).
    // Per-operation grants are still re-checked at execution.
    CommandVerifiedAction("commandVerifiedAction"),
    CommandLayoutApply("commandLayoutApply"),
    // Change-feed journal reads for scripts: commandAudit is the
    // legacy-epoch journal grant and never sees T2 feed types;
    // commandChangeFeed is the new-epoch grant (journal-always set,
    // actor-namespaced consumers). Both together read the full journal.
    CommandChangeFeed("commandChangeFeed"),
    CommandDataReadIntentCatalogue("commandDataRead.intentCatalogue"),
    CommandAgentCards("commandAgentCards"),
    CommandAgentCardsPolicy("commandAgentCardsPolicy"),
    // T3: frecency config (weights/pins/boosts/exclusions/hidden) is
    // its own bucket; riding commandLauncher/commandLauncherChrome
    // would silently widen existing scripts to the hide list.
    CommandFrecency("commandFrecency"),
    // T3 review (G1): explain/analytics and the catalogue frecency
    // sort are new behaviour-data reads. Riding the pre-existing
    // commandDataRead.usage bucket would silently widen every
    // existing usage script to them, so they get a dedicated read
    // bucket. commandFrecency (model/hide list) and
    // commandFrecencyRead (breakdown/analytics) are separate: a
    // script needs the read bucket for the numbers and
    // commandFrecency additionally for includeHidden variants.
    CommandFrecencyRead("commandFrecencyRead"),
    // T4: dedicated buckets so no existing script grant widens to
    // gestures, search providers, profiles, context modes or DND.
    // T4 review (0.44.1): search-provider update/query/execute are
    // separate buckets — the single commandSearchProviders bucket
    // let a registry-edit script also query contacts/files and
    // execute custom actions. The old bucket ID is retired and
    // grants nothing; each split bucket is a new ID (G1).
    // Context-mode composition (commandContextModes) likewise does
    // not carry DND: pinning/applying a mode DND portion and
    // authoring a toggleDnd gesture additionally need commandDnd,
    // and reading DND alone is commandDnd.read.
    CommandGestures("commandGestures"),
    CommandSearchProvidersUpdate("commandSearchProviders.update"),
    CommandSearchProvidersQuery("commandSearchProviders.query"),
    CommandSearchProvidersExecute("commandSearchProviders.execute"),
    CommandProfiles("commandProfiles"),
    CommandContextModes("commandContextModes"),
    CommandDnd("commandDnd"),
    CommandDndRead("commandDnd.read"),
    // T4 feed epoch: profileChanged/contextModeChanged journal
    // reads; commandChangeFeed (T2 epoch) never sees them.
    CommandChangeFeedT4("commandChangeFeedT4"),
    // T5 policy bucket. Deliberately inert: policy authoring is
    // owner-only and cannot be delegated to scripts (a script that
    // could rewrite policy could remove restrictions on itself).
    // The bucket exists so the registry classification is explicit
    // and any persisted grant is recognised, never honoured.
    CommandPolicy("commandPolicy"),
    // T6 bridge buckets. Each bridge is its own grant so no
    // existing script grant widens to Termux/Tasker/Muse/share/
    // typed intents (G1). commandBridges and commandShareInbox
    // are deliberately inert: bridge administration and the
    // received-share inbox are owner-only and non-delegable.
    CommandTermux("commandTermux"),
    CommandTasker("commandTasker"),
    CommandMuse("commandMuse"),
    CommandShare("commandShare"),
    CommandIntentTyped("commandIntentTyped"),
    CommandRoles("commandRoles"),
    CommandShortcutsRead("commandShortcuts.read"),
    CommandShortcuts("commandShortcuts"),
    CommandBridges("commandBridges"),
    CommandShareInbox("commandShareInbox"),
    // T7 privileged buckets (design §8). commandPrivileged is the
    // Shizuku facade bucket; commandPrivilegedAdmin is deliberately
    // inert (privileged administration is owner-only and
    // non-delegable). Gesture/global commands get dedicated
    // buckets: riding commandUiControl would silently widen every
    // existing UI script to gestures and global actions (G1).
    // notificationsImportant and media writes likewise never ride
    // the pre-existing notifications/media read buckets.
    CommandPrivileged("commandPrivileged"),
    CommandPrivilegedAdmin("commandPrivilegedAdmin"),
    CommandAccessibilityGesture("commandAccessibilityGesture"),
    CommandAccessibilityGlobal("commandAccessibilityGlobal"),
    CommandNotificationsImportant("commandDataRead.notificationsImportant"),
    CommandDataWriteMedia("commandDataWrite.media"),
    // T8 data-surface buckets (design §9). commandDataSurfaceAdmin
    // is deliberately inert: enrolment/consent/roots are owner-only
    // and non-delegable. Each projection kind, the file index and
    // sensor triggers get dedicated buckets so no existing data
    // grant widens to them (G1).
    CommandDataSurfaceAdmin("commandDataSurfaceAdmin"),
    CommandDataReadProjectionAgenda("commandDataRead.projectionAgenda"),
    CommandDataReadProjectionContacts("commandDataRead.projectionContacts"),
    CommandDataReadProjectionFrecency("commandDataRead.projectionFrecency"),
    CommandDataReadProjectionNotifications("commandDataRead.projectionNotifications"),
    CommandDataReadProjectionDevice("commandDataRead.projectionDevice"),
    CommandDataReadProjectionClock("commandDataRead.projectionClock"),
    CommandDataReadFilesIndex("commandDataRead.filesIndex"),
    CommandDataWriteFilesIndex("commandDataWrite.filesIndex"),
    CommandDataReadSensorTriggers("commandDataRead.sensorTriggers"),
    // T9 playbook buckets (design §10.3): read/run/write split so
    // a definition-reading script cannot run or author playbooks.
    // commandPlaybooksAdmin is deliberately inert: activation is
    // owner-only and non-delegable. Inner actions still need their
    // own buckets at execution (N1).
    CommandPlaybooksRead("commandPlaybooks.read"),
    CommandPlaybooksRun("commandPlaybooks.run"),
    CommandPlaybooksWrite("commandPlaybooks.write"),
    CommandPlaybooksAdmin("commandPlaybooksAdmin"),
    // T10 lifecycle buckets (design §12): read/run split so a
    // health-reading script cannot trigger egress, NAS backup or
    // sync; token lifecycle is its own bucket (credential admin);
    // commandLifecycleAdmin is deliberately inert (administration
    // is owner-only, material configuration phone-only).
    CommandLifecycleRead("commandLifecycle.read"),
    CommandLifecycleRun("commandLifecycle.run"),
    CommandLifecycleAdmin("commandLifecycleAdmin"),
    CommandTokenLifecycle("commandTokenLifecycle"),
    // Settings tranche buckets (G1): logging/limits/appearance each
    // get their own grant so no existing script grant widens.
    // commandSettingsAdmin is deliberately inert: limitsSet,
    // controlPortsSet, tsnetSet and scriptAuthorityManage are
    // owner-only and non-delegable. commandScriptManage is the
    // delegable script-record bucket (policy/subscription authority
    // is not in it).
    CommandLauncherLogging("commandLauncherLogging"),
    CommandLauncherLimits("commandLauncherLimits"),
    CommandLauncherAppearance("commandLauncherAppearance"),
    CommandScriptManage("commandScriptManage"),
    CommandSettingsAdmin("commandSettingsAdmin"),
    CommandLauncherPorts("commandLauncherPorts"),
    // T4 automation actions (script-returned / dispatch).
    SwitchProfile("switchProfile"),
    ActivateMode("activateMode"),
    ;

    companion object {
        fun fromPersistedValue(value: String): DikcizAutomationActionCapability? {
            return entries.firstOrNull { it.persistedValue == value }
        }
    }
}

internal enum class DikcizAutomationEventType(
    val persistedValue: String,
    val capability: DikcizAutomationCapability,
) {
    Time("time", DikcizAutomationCapability.Time),
    Battery("battery", DikcizAutomationCapability.Battery),
    Charging("charging", DikcizAutomationCapability.Charging),
    PowerSaveMode("powerSaveMode", DikcizAutomationCapability.PowerSaveState),
    DeviceIdleMode("deviceIdleMode", DikcizAutomationCapability.DeviceIdleState),
    NightMode("nightMode", DikcizAutomationCapability.NightModeState),
    DeviceConfiguration("deviceConfiguration", DikcizAutomationCapability.DeviceConfiguration),
    PackageChanged("packageChanged", DikcizAutomationCapability.AppPackagesMetadata),
    RingerMode("ringerMode", DikcizAutomationCapability.RingerModeState),
    InterruptionFilter("interruptionFilter", DikcizAutomationCapability.InterruptionFilterState),
    Connectivity("connectivity", DikcizAutomationCapability.Connectivity),
    ThermalStatus("thermalStatus", DikcizAutomationCapability.ThermalState),
    BluetoothState("bluetoothState", DikcizAutomationCapability.BluetoothState),
    Screen("screen", DikcizAutomationCapability.Screen),
    UserPresent("userPresent", DikcizAutomationCapability.UserPresence),
    Alarm("alarm", DikcizAutomationCapability.Alarm),
    Sensor("sensor", DikcizAutomationCapability.Sensors),
    HealthDailySteps("healthDailySteps", DikcizAutomationCapability.HealthSteps),
    Location("location", DikcizAutomationCapability.LocationApproximate),
    CalendarEvent("calendarEvent", DikcizAutomationCapability.CalendarEventsMetadata),
    ContactsChanged("contactsChanged", DikcizAutomationCapability.ContactsMetadata),
    PhoneState("phoneState", DikcizAutomationCapability.PhoneState),
    SmsReceived("smsReceived", DikcizAutomationCapability.SmsMetadata),
    NotificationPosted("notificationPosted", DikcizAutomationCapability.NotificationsMetadata),
    NotificationRemoved("notificationRemoved", DikcizAutomationCapability.NotificationsMetadata),
    MediaSession("mediaSession", DikcizAutomationCapability.MediaSessionsMetadata),
    ClipboardChanged("clipboardChanged", DikcizAutomationCapability.ClipboardMetadata),
    AccessibilityWindow("accessibilityWindow", DikcizAutomationCapability.Accessibility),
    AccessibilityServiceState("accessibilityServiceState", DikcizAutomationCapability.Accessibility),
    WidgetChanged("widgetChanged", DikcizAutomationCapability.WidgetState),
    DeviceAdminState("deviceAdminState", DikcizAutomationCapability.DeviceAdministration),
    Manual("manual", DikcizAutomationCapability.ManualTrigger),
    Custom("custom", DikcizAutomationCapability.ManualTrigger),
    // T2 change-feed completion (design §4.3). Payloads are metadata
    // only: revisions/counts, package names, card ids/actions. Never
    // config content, card bodies, or notification text/tokens.
    ConfigChanged("configChanged", DikcizAutomationCapability.ConfigMetadata),
    AppLaunched("appLaunched", DikcizAutomationCapability.AppUsageMetadata),
    AgentCardPosted("agentCardPosted", DikcizAutomationCapability.AgentCardsMetadata),
    AgentCardAction("agentCardAction", DikcizAutomationCapability.AgentCardsMetadata),
    // T4: metadata only (profile/mode IDs, actor, reason). Never
    // trigger values (SSID/location) or mode composition.
    ProfileChanged("profileChanged", DikcizAutomationCapability.ProfileMetadata),
    ContextModeChanged(
        "contextModeChanged", DikcizAutomationCapability.ContextModeMetadata,
    ),
    // T8 sensor triggers: hysteresis transitions only, payload is
    // trigger id/kind/state plus a coarsened value band. Raw
    // readings stay on the legacy sensor event.
    SensorTrigger("sensorTrigger", DikcizAutomationCapability.SensorTriggers),
    ;

    companion object {
        fun fromPersistedValue(value: String): DikcizAutomationEventType? {
            return entries.firstOrNull { it.persistedValue == value }
        }
    }
}

internal enum class DikcizLocationPrecision(
    val persistedValue: String,
    val capability: DikcizAutomationCapability,
) {
    Approximate("approximate", DikcizAutomationCapability.LocationApproximate),
    Precise("precise", DikcizAutomationCapability.LocationPrecise),
    ;

    companion object {
        fun fromPersistedValue(value: String): DikcizLocationPrecision? {
            return entries.firstOrNull { it.persistedValue == value }
        }
    }
}

internal data class DikcizAutomationEvent(
    val type: DikcizAutomationEventType,
    val source: String,
    val timestampMilliseconds: Long,
    val coalescingKey: String,
    val payload: JSONObject,
    val locationPrecision: DikcizLocationPrecision? = null,
    val customEventName: String? = null,
    val targetScriptID: String? = null,
    val customEventDepth: Int = 0,
) {
    val name: String
        get() = customEventName ?: type.persistedValue
}

internal fun DikcizAutomationSubscription.matches(event: DikcizAutomationEvent): Boolean {
    if (event.type != this.event) {
        return false
    }
    if (
        event.type == DikcizAutomationEventType.Location &&
        locationPrecision != event.locationPrecision
    ) {
        return false
    }
    if (
        this.event == DikcizAutomationEventType.Custom &&
        customEventName != event.customEventName
    ) {
        return false
    }
    if (packageNames.isNotEmpty()) {
        val packageName = event.payload.optString(DikcizAutomationEventPayload.PACKAGE_NAME)
        if (packageName !in packageNames) {
            return false
        }
    }
    if (sensorTypes.isNotEmpty()) {
        val sensorType = event.payload.optInt(DikcizAutomationEventPayload.SENSOR_TYPE, INVALID_SENSOR_TYPE)
        if (sensorType !in sensorTypes) {
            return false
        }
    }
    return true
}

private const val INVALID_SENSOR_TYPE = -1

internal sealed interface DikcizLuaAutomationAction {
    data class SelectPage(
        val pageID: String,
    ) : DikcizLuaAutomationAction

    data class PatchWidget(
        val widgetAddress: String,
        val values: JSONObject,
    ) : DikcizLuaAutomationAction

    data class PatchState(
        val values: JSONObject,
    ) : DikcizLuaAutomationAction

    data class PatchDom(
        val widgetAddress: String,
        val selector: String,
        val values: JSONObject,
    ) : DikcizLuaAutomationAction

    data class LaunchApp(
        val component: String,
    ) : DikcizLuaAutomationAction

    data class AppAction(
        val action: DikcizAppActionType,
        val component: String,
    ) : DikcizLuaAutomationAction

    data class PostNotification(
        val title: String,
        val text: String,
    ) : DikcizLuaAutomationAction

    /** Submits one SMS. Android may persist it for a non-default messaging app. */
    data class SendSms(
        val recipient: String,
        val body: String,
    ) : DikcizLuaAutomationAction

    data class ExplicitIntent(
        val intentType: DikcizAutomationIntentType,
        val component: String,
        val action: String?,
    ) : DikcizLuaAutomationAction

    data class MediaControl(
        val packageName: String,
        val command: DikcizMediaControlCommand,
        val positionMilliseconds: Long?,
    ) : DikcizLuaAutomationAction

    data class SetMediaVolume(
        val levelPercent: Int,
    ) : DikcizLuaAutomationAction

    data class NotificationControl(
        val actionToken: String,
    ) : DikcizLuaAutomationAction

    data class EmitEvent(
        val eventName: String,
        val payload: JSONObject,
        val coalescingKey: String?,
    ) : DikcizLuaAutomationAction

    data class AccessibilityAction(
        val snapshotID: String,
        val nodeID: String,
        val action: String,
        val text: String?,
    ) : DikcizLuaAutomationAction

    data class AccessibilityGesture(
        val gesture: DikcizAccessibilityGesture,
    ) : DikcizLuaAutomationAction

    data class AccessibilityGlobalAction(
        val action: DikcizAccessibilityGlobalAction,
    ) : DikcizLuaAutomationAction

    data object LockDevice : DikcizLuaAutomationAction

    data class SwitchProfile(
        val profileID: String,
    ) : DikcizLuaAutomationAction

    data class ActivateContextMode(
        val modeID: String,
    ) : DikcizLuaAutomationAction
}

internal enum class DikcizMediaControlCommand(
    val persistedValue: String,
) {
    Play("play"),
    Pause("pause"),
    PlayPause("playPause"),
    SkipNext("skipNext"),
    SkipPrevious("skipPrevious"),
    SeekTo("seekTo"),
    ;

    companion object {
        fun fromPersistedValue(value: String): DikcizMediaControlCommand? {
            return entries.firstOrNull { it.persistedValue == value }
        }
    }
}

internal enum class DikcizAutomationIntentType(
    val persistedValue: String,
) {
    Activity("activity"),
    Broadcast("broadcast"),
    ;

    companion object {
        fun fromPersistedValue(value: String): DikcizAutomationIntentType? {
            return entries.firstOrNull { it.persistedValue == value }
        }
    }
}

internal fun Context.hasAndroidSubscriptionPermission(
    subscription: DikcizAutomationSubscription,
    sensorType: Int? = null,
): Boolean {
    if (subscription.event == DikcizAutomationEventType.MediaSession) {
        return DikcizMediaSessionMonitor.hasAccess(this)
    }
    if (subscription.event == DikcizAutomationEventType.BluetoothState) {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    }
    if (subscription.event == DikcizAutomationEventType.InterruptionFilter) {
        return hasNotificationPolicyAccess()
    }
    if (subscription.event == DikcizAutomationEventType.CalendarEvent) {
        return checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
    }
    if (subscription.event == DikcizAutomationEventType.ContactsChanged) {
        return checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
    }
    if (subscription.event == DikcizAutomationEventType.PhoneState) {
        return checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
    }
    if (subscription.event == DikcizAutomationEventType.SmsReceived) {
        return checkSelfPermission(Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED
    }
    if (subscription.event == DikcizAutomationEventType.Sensor) {
        if (sensorType != null) {
            return sensorType in subscription.sensorTypes &&
                DikcizAutomationSensorPermission.hasPermission(this, sensorType)
        }
        return subscription.sensorTypes.any { configuredSensorType ->
            DikcizAutomationSensorPermission.hasPermission(this, configuredSensorType)
        }
    }
    if (subscription.event != DikcizAutomationEventType.Location) {
        return true
    }
    return when (subscription.locationPrecision) {
        DikcizLocationPrecision.Approximate -> {
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }

        DikcizLocationPrecision.Precise -> {
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }

        null -> false
    }
}

internal fun Context.hasNotificationPolicyAccess(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
        return false
    }
    val notificationManager = getSystemService(NotificationManager::class.java) ?: return false
    return notificationManager.isNotificationPolicyAccessGranted
}
