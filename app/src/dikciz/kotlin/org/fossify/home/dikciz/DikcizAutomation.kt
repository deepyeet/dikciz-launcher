package org.fossify.home.dikciz

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONObject

/**
 * Automation events and typed actions for HTML widgets and remote
 * clients. The built-in Lua/JavaScript script runtime was removed in
 * 0.97.0 (owner decision: Tasker/Termux/Muse do event automation
 * better); what remains is the event bus feeding placed HTML widget
 * subscriptions and WebSocket clients, plus typed-action dispatch
 * for widgets and owner/token callers. Legacy `scripts`/`automation`
 * configuration sections are ignored on load.
 */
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

internal data class DikcizAutomationSubscription(
    val event: DikcizAutomationEventType,
    val minimumIntervalMilliseconds: Long,
    val coalescingKey: String?,
    val packageNames: List<String> = emptyList(),
    val alarmIntervalMilliseconds: Long? = null,
    val customEventName: String? = null,
)

internal enum class DikcizAutomationEventType(
    val persistedValue: String,
) {
    Time("time"),
    Battery("battery"),
    Charging("charging"),
    PowerSaveMode("powerSaveMode"),
    DeviceIdleMode("deviceIdleMode"),
    NightMode("nightMode"),
    DeviceConfiguration("deviceConfiguration"),
    PackageChanged("packageChanged"),
    RingerMode("ringerMode"),
    InterruptionFilter("interruptionFilter"),
    Connectivity("connectivity"),
    ThermalStatus("thermalStatus"),
    Screen("screen"),
    UserPresent("userPresent"),
    Alarm("alarm"),
    CalendarEvent("calendarEvent"),
    ContactsChanged("contactsChanged"),
    NotificationPosted("notificationPosted"),
    NotificationRemoved("notificationRemoved"),
    AccessibilityWindow("accessibilityWindow"),
    AccessibilityServiceState("accessibilityServiceState"),
    Custom("custom"),
    ConfigChanged("configChanged"),
    AppLaunched("appLaunched"),
    AgentCardPosted("agentCardPosted"),
    AgentCardAction("agentCardAction"),
    ProfileChanged("profileChanged"),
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

internal sealed interface DikcizAutomationAction {
    data class SelectPage(
        val pageID: String,
    ) : DikcizAutomationAction

    data class PatchWidget(
        val widgetAddress: String,
        val values: JSONObject,
    ) : DikcizAutomationAction

    data class PatchDom(
        val widgetAddress: String,
        val selector: String,
        val values: JSONObject,
    ) : DikcizAutomationAction

    data class LaunchApp(
        val component: String,
    ) : DikcizAutomationAction

    data class AppAction(
        val action: DikcizAppActionType,
        val component: String,
    ) : DikcizAutomationAction

    data class PostNotification(
        val title: String,
        val text: String,
    ) : DikcizAutomationAction

    data class ExplicitIntent(
        val intentType: DikcizAutomationIntentType,
        val component: String,
        val action: String?,
    ) : DikcizAutomationAction

    data class NotificationControl(
        val actionToken: String,
    ) : DikcizAutomationAction

    data class EmitEvent(
        val eventName: String,
        val payload: JSONObject,
        val coalescingKey: String?,
    ) : DikcizAutomationAction

    data class AccessibilityAction(
        val snapshotID: String,
        val nodeID: String,
        val action: String,
        val text: String?,
    ) : DikcizAutomationAction

    data class AccessibilityGesture(
        val gesture: DikcizAccessibilityGesture,
    ) : DikcizAutomationAction

    data class AccessibilityGlobalAction(
        val action: DikcizAccessibilityGlobalAction,
    ) : DikcizAutomationAction


    data class SwitchProfile(
        val profileID: String,
    ) : DikcizAutomationAction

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
