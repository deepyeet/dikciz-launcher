package org.fossify.home.dikciz

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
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
    const val PACKAGE_NAME = "packageName"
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
                    subscription.event != DikcizAutomationEventType.WidgetChanged &&
                    subscription.event != DikcizAutomationEventType.Custom &&
                    subscription.event != DikcizAutomationEventType.Manual &&
                    subscription.event != DikcizAutomationEventType.ConfigChanged &&
                    subscription.event != DikcizAutomationEventType.AppLaunched &&
                    subscription.event != DikcizAutomationEventType.AgentCardPosted &&
                    subscription.event != DikcizAutomationEventType.AgentCardAction &&
                    subscription.event != DikcizAutomationEventType.ProfileChanged
            }
        }
    }



}

internal data class DikcizAutomationPolicy(
    val id: String,
    val title: String,
    val enabled: Boolean,
    val capabilities: Set<DikcizAutomationCapability>,
    val actions: Set<DikcizAutomationActionCapability>,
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
    val alarmIntervalMilliseconds: Long? = null,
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
    Screen("screen"),
    UserPresence("userPresence"),
    Alarm("alarm"),
    CalendarEventsMetadata("calendarEventsMetadata"),
    CalendarEventsContent("calendarEventsContent"),
    ContactsMetadata("contactsMetadata"),
    NotificationsMetadata("notificationsMetadata"),
    NotificationsContent("notificationsContent"),
    Accessibility("accessibility"),
    WidgetState("widgetState"),
    ManualTrigger("manualTrigger"),
    // T2 change feed: metadata-only families. Each is a new capability so
    // no existing policy silently gains config/card/usage events (G1).
    ConfigMetadata("configMetadata"),
    AppUsageMetadata("appUsageMetadata"),
    AgentCardsMetadata("agentCardsMetadata"),
    // T4 change-feed metadata families: new capabilities so no
    // existing policy silently gains profile/mode events (G1).
    ProfileMetadata("profileMetadata"),
    // T8: sensor-trigger events are a new capability so existing
    // sensors policies do not silently gain trigger transitions.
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
    ExplicitIntent("explicitIntent"),
    EmitEvent("emitEvent"),
    NotificationControl("notificationControl"),
    AccessibilityAction("accessibilityAction"),
    AccessibilityGesture("accessibilityGesture"),
    AccessibilityGlobalAction("accessibilityGlobalAction"),
    // Hardened fork: explicit policy grants for owner-equivalent command
    // types reached through context.request / dikciz.command. Absent grant
    // means the script/widget bridge denies the command.
    CommandShell("commandShell"),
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
    CommandAudit("commandAudit"),
    CommandWrapper("commandWrapper"),
    CommandAutomation("commandAutomation"),
    CommandBackup("commandBackup"),
    CommandIntent("commandIntent"),
    CommandApps("commandApps"),
    CommandDataReadContacts("commandDataRead.contacts"),
    CommandDataReadCalendar("commandDataRead.calendar"),
    CommandDataReadFiles("commandDataRead.files"),
    CommandDataReadNotifications("commandDataRead.notifications"),
    CommandDataReadUsage("commandDataRead.usage"),
    CommandDataReadSearchOwner("commandDataRead.searchOwner"),
    CommandDataReadAppInventory("commandDataRead.appInventory"),
    CommandDataReadDeviceTelemetry("commandDataRead.deviceTelemetry"),
    CommandDataWriteContacts("commandDataWrite.contacts"),
    CommandDataWriteCalendar("commandDataWrite.calendar"),
    CommandDataWriteFiles("commandDataWrite.files"),
    CommandDataWriteNotifications("commandDataWrite.notifications"),
    CommandDataWriteSearchOwner("commandDataWrite.searchOwner"),
    // T1b foundations: new buckets get their own grants so no existing
    // script grant silently widens (G1).
    CommandCapabilities("commandCapabilities"),
    CommandDataReadState("commandDataRead.state"),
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
    CommandSequence("commandSequence"),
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
    // T7 privileged buckets (design §8). commandPrivilegedAdmin is
    // deliberately inert (privileged administration is owner-only and
    // non-delegable). Gesture/global commands get dedicated
    // buckets: riding commandUiControl would silently widen every
    // existing UI script to gestures and global actions (G1).
    // notificationsImportant and media writes likewise never ride
    // the pre-existing notifications/media read buckets.
    CommandPrivilegedAdmin("commandPrivilegedAdmin"),
    CommandAccessibilityGesture("commandAccessibilityGesture"),
    CommandAccessibilityGlobal("commandAccessibilityGlobal"),
    CommandNotificationsImportant("commandDataRead.notificationsImportant"),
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
    CommandDataReadProjectionWeather("commandDataRead.projectionWeather"),
    CommandDataReadProjectionMuse("commandDataRead.projectionMuse"),
    CommandDataReadFilesIndex("commandDataRead.filesIndex"),
    CommandDataWriteFilesIndex("commandDataWrite.filesIndex"),
    // T9 playbook buckets (design §10.3): read/run/write split so
    // a definition-reading script cannot run or author playbooks.
    // commandPlaybooksAdmin is deliberately inert: activation is
    // owner-only and non-delegable. Inner actions still need their
    // own buckets at execution (N1).
    // Lifecycle buckets: read (status) / run (listener heal)
    // split so a health-reading script cannot rebind listeners;
    // token lifecycle is its own bucket (credential admin).
    CommandLifecycleRead("commandLifecycle.read"),
    CommandLifecycleRun("commandLifecycle.run"),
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
    // Categories (0.78.0): dedicated bucket so no existing
    // script grant widens to category membership edits.
    CommandCategories("commandCategories"),
    // T4 automation actions (script-returned / dispatch).
    SwitchProfile("switchProfile"),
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
    Screen("screen", DikcizAutomationCapability.Screen),
    UserPresent("userPresent", DikcizAutomationCapability.UserPresence),
    Alarm("alarm", DikcizAutomationCapability.Alarm),
    CalendarEvent("calendarEvent", DikcizAutomationCapability.CalendarEventsMetadata),
    ContactsChanged("contactsChanged", DikcizAutomationCapability.ContactsMetadata),
    NotificationPosted("notificationPosted", DikcizAutomationCapability.NotificationsMetadata),
    NotificationRemoved("notificationRemoved", DikcizAutomationCapability.NotificationsMetadata),
    AccessibilityWindow("accessibilityWindow", DikcizAutomationCapability.Accessibility),
    AccessibilityServiceState("accessibilityServiceState", DikcizAutomationCapability.Accessibility),
    WidgetChanged("widgetChanged", DikcizAutomationCapability.WidgetState),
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
    // T8 sensor triggers: hysteresis transitions only, payload is
    // trigger id/kind/state plus a coarsened value band. Raw
    // readings stay on the legacy sensor event.
    ;

    companion object {
        fun fromPersistedValue(value: String): DikcizAutomationEventType? {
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
    return true
}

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

    data class ExplicitIntent(
        val intentType: DikcizAutomationIntentType,
        val component: String,
        val action: String?,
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


    data class SwitchProfile(
        val profileID: String,
    ) : DikcizLuaAutomationAction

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
): Boolean {
    if (subscription.event == DikcizAutomationEventType.InterruptionFilter) {
        return hasNotificationPolicyAccess()
    }
    if (subscription.event == DikcizAutomationEventType.CalendarEvent) {
        return checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
    }
    if (subscription.event == DikcizAutomationEventType.ContactsChanged) {
        return checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
    }
    return true
}

internal fun Context.hasNotificationPolicyAccess(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
        return false
    }
    val notificationManager = getSystemService(NotificationManager::class.java) ?: return false
    return notificationManager.isNotificationPolicyAccessGranted
}
