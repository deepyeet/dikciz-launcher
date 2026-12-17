package org.fossify.home.dikciz

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.json.JSONObject

internal class DikcizNotificationListenerService : NotificationListenerService() {
    private lateinit var mediaSessionMonitor: DikcizMediaSessionMonitor

    override fun onCreate() {
        super.onCreate()
        mediaSessionMonitor = DikcizMediaSessionMonitor(applicationContext)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        connected = this
        // A media-session failure must not kill the listener (or the
        // launcher process hosting it) on connect.
        runCatching { mediaSessionMonitor.start() }
    }

    override fun onListenerDisconnected() {
        if (connected === this) connected = null
        runCatching { mediaSessionMonitor.stop() }
        runCatching { DikcizNotificationActionRegistry.clear() }
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        if (connected === this) connected = null
        runCatching { mediaSessionMonitor.stop() }
        runCatching { DikcizNotificationActionRegistry.clear() }
        super.onDestroy()
    }

    override fun onNotificationPosted(notification: StatusBarNotification) {
        // System callbacks: an exception here crashes the launcher
        // process, and the system rebinds the listener into the same
        // notification, looping. Drop the event instead.
        runCatching {
            if (isOwnForegroundServiceNotification(notification)) {
                return
            }
            // Frecency notification signal: package + day count only.
            DikcizFrecencySignals.recordNotification(
                applicationContext, notification.packageName,
            )
            dispatch(
                DikcizAutomationEventType.NotificationPosted,
                notification,
            )
        }
    }

    override fun onNotificationRemoved(notification: StatusBarNotification) {
        runCatching {
            if (isOwnForegroundServiceNotification(notification)) {
                return
            }
            DikcizNotificationActionRegistry.remove(notification.key)
            dispatch(DikcizAutomationEventType.NotificationRemoved, notification)
        }
    }

    /**
     * Answers whether this is the launcher's own automation-service
     * notification, which is never an automation event.
     *
     * Android requires startForeground on every start command the service
     * receives, and each call re-posts this notification. Reporting it would
     * hand every script an event the launcher caused by configuring itself,
     * and a script that writes anything in response closes a loop: the write
     * reloads the configuration, the reload restarts the service, and the
     * service posts the notification again. Notifications this launcher posts
     * on a script's behalf are ordinary content and still reported.
     */
    private fun isOwnForegroundServiceNotification(
        notification: StatusBarNotification,
    ): Boolean {
        return notification.packageName == packageName &&
            notification.id == DikcizAutomationForegroundNotification.ID &&
            notification.notification.channelId == DikcizAutomationForegroundNotification.CHANNEL_ID
    }

    private fun dispatch(
        type: DikcizAutomationEventType,
        notification: StatusBarNotification,
    ) {
        // T7 (design §8.3, R9): automation events are metadata
        // only — key, package, category, post time — even for
        // full-mode apps. Title, text and action tokens never
        // enter events or the journal; tokens are minted only
        // inside an authorised notificationsList. With the
        // second gate off, or for hidden-mode apps, no event is
        // dispatched at all.
        DikcizPrivileged.attach(applicationContext)
        if (!DikcizPrivileged.gateEnabled(
                DikcizPrivileged.FEATURE_NOTIFICATION,
            )
        ) {
            return
        }
        if (DikcizPrivileged.notificationPolicy()
                .modeFor(notification.packageName) ==
            DikcizPrivileged.MODE_HIDDEN
        ) {
            return
        }
        val payload = JSONObject()
            .put(PAYLOAD_CATEGORY, notification.notification.category ?: JSONObject.NULL)
            .put(PAYLOAD_NOTIFICATION_ID, notification.id)
            .put(PAYLOAD_NOTIFICATION_KEY, notification.key)
            .put(PAYLOAD_PACKAGE_NAME, notification.packageName)
            .put(PAYLOAD_POST_TIME, notification.postTime)
        DikcizAutomationEventBus.enqueue(
            applicationContext,
            DikcizAutomationEvent(
                type = type,
                source = "$SOURCE_NOTIFICATION_PREFIX${notification.packageName}",
                timestampMilliseconds = System.currentTimeMillis(),
                coalescingKey = "$COALESCING_NOTIFICATION_PREFIX${notification.key}",
                payload = payload,
            ),
        )
    }

    companion object {
        @Volatile
        private var connected: DikcizNotificationListenerService? = null

        fun currentNotifications(): Array<StatusBarNotification>? = connected?.activeNotifications

        fun control(key: String, snoozeMilliseconds: Long?): JSONObject {
            val listener = connected ?: DikcizNativeCommands.failure("notification_listener_unavailable", "Android notification listener is not connected")
            val notification = listener.activeNotifications.firstOrNull { it.key == key }
                ?: DikcizNativeCommands.failure(DikcizNativeCommands.ERROR_NOT_FOUND, "Notification is no longer active")
            if (snoozeMilliseconds == null) {
                listener.cancelNotification(key)
            } else {
                listener.snoozeNotification(key, snoozeMilliseconds)
            }
            return JSONObject().put("state", "submitted").put("notificationKey", notification.key)
                .put("action", if (snoozeMilliseconds == null) "dismiss" else "snooze")
        }

        const val COALESCING_NOTIFICATION_PREFIX = "notification:"
        const val PAYLOAD_CATEGORY = "category"
        const val PAYLOAD_NOTIFICATION_ACTION_TOKENS = "actionTokens"
        const val PAYLOAD_NOTIFICATION_ID = "notificationId"
        const val PAYLOAD_NOTIFICATION_KEY = "notificationKey"
        const val PAYLOAD_NOTIFICATION_TEXT = "text"
        const val PAYLOAD_NOTIFICATION_TITLE = "title"
        const val PAYLOAD_PACKAGE_NAME = "packageName"
        const val PAYLOAD_POST_TIME = "postTime"
        const val SOURCE_NOTIFICATION_PREFIX = "notification:"
    }
}
