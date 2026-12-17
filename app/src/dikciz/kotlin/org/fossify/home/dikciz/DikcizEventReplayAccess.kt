package org.fossify.home.dikciz

import android.app.ActivityManager
import android.content.Context
import android.hardware.Sensor
import androidx.health.connect.client.HealthConnectClient
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.fossify.home.dikciz.DikcizAutomationEventType as Event

/**
 * Recheck platform access before disclosing retained event
 * payloads. Privileged-bridge events (T7 review B2) additionally
 * recheck the second gate and dormant-holder suspension for the
 * reading actor, plus hidden-app and per-app policy filtering
 * per entry: retention in the journal is not a disclosure grant,
 * and closing a gate, suspending a holder, hiding an app or
 * narrowing policy after capture must shrink what replay returns.
 */
internal class DikcizEventReplayAccess(
    private val context: Context,
    private val logger: DikcizLogger,
    private val actor: DikcizActor? = null,
) {
    private var stepsAllowed: Boolean? = null
    private var hiddenPackages: Set<String>? = null

    private fun hidden(): Set<String> = hiddenPackages
        ?: DikcizHiddenApps.visibleTo(context, actor)
            .also { hiddenPackages = it }

    /**
     * Whether one retained entry may be disclosed to the actor:
     * false when its package is now hidden from the actor, when
     * notification policy hides it, or when a media entry's app
     * is no longer media-allowed (hidden mode trumps
     * media-allowed). Page reads omit such entries; single-entry
     * replay denies. Gate/access failures throw from [require]
     * instead, matching the other source-access rechecks.
     */
    fun visible(type: Event, packageName: String?): Boolean {
        DikcizPrivileged.attach(context)
        return replayVisible(actor, type, packageName, hidden())
    }

    fun require(type: Event, precision: DikcizLocationPrecision?, sensorType: Int?) {
        when (type) {
            Event.NotificationPosted, Event.NotificationRemoved -> {
                if (!DikcizAutomationStatus.hasNotificationListenerAccess(context)) denied("notificationListener")
                DikcizPrivileged.attach(context)
                DikcizPrivileged.requireNotification(actor)
            }
            Event.MediaSession -> {
                if (!DikcizMediaSessionMonitor.hasAccess(context)) denied("notificationListener")
                DikcizPrivileged.attach(context)
                DikcizPrivileged.requireNotification(actor)
            }
            Event.AccessibilityWindow,
            Event.AccessibilityServiceState -> {
                if (!DikcizAccessibilityAutomation.isEnabled(context)) {
                    DikcizNativeCommands.failure("accessibility_not_enabled", "Enable Android Accessibility before reading retained UI events")
                }
                DikcizPrivileged.attach(context)
                DikcizPrivileged.requireAccessibility(actor)
            }
            Event.ClipboardChanged -> {
                val state = ActivityManager.RunningAppProcessInfo()
                ActivityManager.getMyMemoryState(state)
                if (state.importance > ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) {
                    DikcizNativeCommands.failure("event_journal_foreground_required", "Open Frecency before reading retained clipboard events")
                }
            }
            Event.HealthDailySteps -> {
                if (stepsAllowed == null) stepsAllowed = healthStepsAccess()
                if (stepsAllowed != true) DikcizNativeCommands.failure(
                    "health_connect_permission_required",
                    "Grant Health Connect step reading in Frecency automation settings before reading retained health events",
                )
            }
            else -> {
                val subscription = DikcizAutomationSubscription(
                    event = type, minimumIntervalMilliseconds = 0L, coalescingKey = null,
                    locationPrecision = precision, sensorTypes = listOfNotNull(sensorType),
                )
                if (type == Event.Sensor && (sensorType == null || sensorType < 0)) {
                    DikcizNativeCommands.failure("event_sensor_access_unknown", "Retained sensor event has no valid permission identity")
                }
                if (context.hasAndroidSubscriptionPermission(subscription, sensorType)) return
                denied(when (type) {
                    Event.CalendarEvent -> "calendar"
                    Event.ContactsChanged -> "contacts"
                    Event.PhoneState -> "telephony"
                    Event.SmsReceived -> "sms"
                    Event.BluetoothState -> "bluetooth"
                    Event.InterruptionFilter -> "notificationPolicy"
                    Event.Location -> "locationForeground"
                    Event.Sensor -> if (sensorType in setOf(Sensor.TYPE_STEP_COUNTER, Sensor.TYPE_STEP_DETECTOR)) {
                        "activityRecognition"
                    } else {
                        "bodySensors"
                    }
                    else -> "eventSource"
                })
            }
        }
    }

    private fun healthStepsAccess(): Boolean {
        if (!DikcizHealthConnectAutomation.isAvailable(context)) return false
        return try {
            runBlocking {
                withTimeout(HEALTH_PERMISSION_TIMEOUT) {
                    HealthConnectClient.getOrCreate(context).permissionController.getGrantedPermissions()
                        .containsAll(DikcizHealthConnectAutomation.requestedStepsPermissions())
                }
            }
        } catch (exception: Exception) {
            if (exception is InterruptedException) throw exception
            logger.warn("event_replay_health_access_unconfirmed", mapOf("error_class" to exception.javaClass.simpleName))
            false
        }
    }

    private fun denied(requirement: String): Nothing = DikcizNativeCommands.failure(
        "native_permission_" + requirement,
        "Current Android source access is required before reading retained events",
    )

    companion object {
        private const val HEALTH_PERMISSION_TIMEOUT = 5000L

        /** Pure per-entry replay visibility, for unit tests. */
        internal fun replayVisible(
            actor: DikcizActor?,
            type: Event,
            packageName: String?,
            hiddenPackages: Set<String>,
        ): Boolean {
            if (packageName.isNullOrEmpty()) return true
            if (packageName in hiddenPackages) return false
            return when (type) {
                Event.NotificationPosted,
                Event.NotificationRemoved ->
                    DikcizNotificationAccess.modeFor(
                        actor, packageName,
                    ) != DikcizPrivileged.MODE_HIDDEN
                Event.MediaSession ->
                    DikcizNotificationAccess.mediaAllowed(
                        actor, packageName,
                    )
                else -> true
            }
        }
    }
}
