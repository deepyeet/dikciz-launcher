package org.fossify.home.dikciz

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import org.fossify.home.R

/**
 * Whether a keepalive start request should proceed: the persisted
 * preference must allow it, the notification-Stop latch must not be
 * set (it outranks a record whose opt-out persist failed), and the
 * service must not already be running or start-requested.
 */
internal fun dikcizKeepaliveShouldStart(
    keepaliveEnabled: Boolean,
    stopOptOutLatched: Boolean,
    isRunning: Boolean,
): Boolean = keepaliveEnabled && !stopOptOutLatched && !isRunning

/**
 * Foreground-service keepalive for the MCP and WebSocket control listeners.
 *
 * The listeners live in the process-scoped
 * [DikcizControlPlaneRuntime] (T3-1), not in the home activity:
 * they survive activity destruction while the keepalive conditions
 * hold, and a sticky restart of this service re-checks keepalive,
 * the stop latch and default-Home before starting them headless.
 * This service holds the process at foreground importance while
 * the listeners are up, so Android does not kill the cached
 * launcher process while another app is foreground. The
 * notification distinguishes listeners running with Home attached,
 * listeners running without Home open, and listeners stopped, and
 * carries a Stop action.
 *
 * Opt-out and lifecycle: the owner can disable the keepalive in control
 * settings, from the notification's Stop action, or with
 * listenerKeepaliveSet; the choice persists in the control record and
 * every start path checks it. Notification Stop latches the opt-out
 * and, with no UI attached, stops the listeners and tsnet too; with
 * Home attached the listeners stay up while Home lives. A sticky
 * restart with the keepalive disabled, or with a different default
 * launcher and no UI attached, stops itself instead of holding an
 * ongoing notification for a launcher nobody chose.
 *
 * Type justification: `specialUse` with the existing
 * FOREGROUND_SERVICE_SPECIAL_USE permission (no new permission). The work
 * is an owner-enabled local control server for the launcher itself; it is
 * not data sync, media, location or any other typed category, and the
 * subtype property in the manifest says so. The notification is ongoing
 * and low-importance, and tapping it opens Home.
 */
internal class DikcizControlPlaneService : Service() {
    override fun onCreate() {
        super.onCreate()
        isRunning = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            // The notification Stop action is an opt-out, not a pause:
            // persist it first so the activity watchdog does not restart
            // the service on its next poll. The in-process latch covers
            // a persist failure: without it the watchdog re-reads the
            // still-enabled record, restarts the service, and Stop
            // loops forever. Only an explicit re-enable clears it.
            stopOptOutLatched = true
            isRunning = false
            persistKeepaliveEnabled(false)
            runCatching {
                DikcizControlPlaneRuntime
                    .onKeepaliveDisabledFromService()
            }
            if (!startForegroundNotification()) {
                stopSelfResult(startId)
                return START_NOT_STICKY
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        if (!startForegroundNotification()) {
            // Android refused the foreground start (for example a sticky
            // restart it will not promote). Staying alive without calling
            // startForeground makes the platform kill the whole launcher
            // process at the deadline, so stop instead; the next Home
            // start requests the service again from the foreground.
            isRunning = false
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        if (!DikcizPowerMode.isOn(this) || stopOptOutLatched || !keepaliveEnabled() ||
            (!DikcizControlPlaneRuntime.uiAttached && !isDefaultHome())
        ) {
            isRunning = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        runCatching {
            DikcizControlPlaneRuntime.onControlPlaneServiceStarted()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        super.onDestroy()
    }

    /**
     * Foreground-service timeout (Android 15+): the platform gives a
     * short grace period to stop; missing it kills the process.
     * Stop cleanly and report not-running so the watchdog/Home can
     * re-request from the foreground instead of crash-looping.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        // Stop-rule table: detached listeners/tsnet stop with the
        // FGS; attached listeners stay up while Home lives.
        runCatching { DikcizControlPlaneRuntime.onFgsTimeout() }
        isRunning = false
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelfResult(startId)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun keepaliveEnabled(): Boolean =
        // A corrupt/unreadable control record disables the keepalive;
        // it must not throw out of onStartCommand and kill Home.
        runCatching {
            DikcizControlPlaneRuntime.controlPorts.status()
                .keepaliveEnabled
        }.getOrDefault(false)

    // detekt: best-effort persist - stop proceeds under in-process latch; failure logged by class only
    @Suppress("TooGenericExceptionCaught")
    private fun persistKeepaliveEnabled(enabled: Boolean) {
        try {
            DikcizControlPlaneRuntime.controlPorts
                .setKeepaliveEnabled(enabled)
        } catch (exception: RuntimeException) {
            // The stop still proceeds under the in-process latch; the
            // settings toggle remains the durable path. Log the class
            // only: the record path is not diagnostic material.
            android.util.Log.w(
                LOG_TAG,
                "keepalive opt-out persist failed: ${exception.javaClass.simpleName}",
            )
        }
    }

    private fun isDefaultHome(): Boolean = runCatching {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolved = packageManager.resolveActivity(home, 0)
        resolved?.activityInfo?.packageName == packageName
    }.getOrDefault(false)

    // detekt: platform boundary - ForegroundServiceStartNotAllowed and kin must not escape and kill the process; falls back to notification check
    @Suppress("TooGenericExceptionCaught")
    private fun startForegroundNotification(): Boolean {
        // Every step (channel, build, promote, active-notification
        // probe) is fail-safe: any RuntimeException means "not
        // promoted", and the caller stops the service instead of
        // letting the exception or the FGS deadline kill Home.
        // A denied POST_NOTIFICATIONS permission does not throw here;
        // the system still tracks the foreground notification.
        val notificationManager = getSystemService(NotificationManager::class.java)
            ?: return false
        return try {
            notificationManager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.dikciz_control_service_channel),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
            val notification = buildNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (ignored: RuntimeException) {
            // ForegroundServiceStartNotAllowedException is an
            // IllegalStateException; letting any of these escape
            // kills the process.
            runCatching {
                notificationManager.activeNotifications.any { it.id == NOTIFICATION_ID }
            }.getOrDefault(false)
        }
    }

    private fun buildNotification(): Notification {
        val openHome = PendingIntent.getActivity(
            this,
            NOTIFICATION_ID,
            Intent(this, DikcizHomeActivity::class.java)
                .setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this,
            NOTIFICATION_ID,
            Intent(this, DikcizControlPlaneService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // Honest state: running with Home attached, running
        // headless without Home open, or stopped.
        val textResource = when {
            listenersRunning &&
                DikcizControlPlaneRuntime.uiAttached ->
                R.string.dikciz_control_service_text_running
            listenersRunning ->
                R.string.dikciz_control_service_text_detached
            else -> R.string.dikciz_control_service_text_stopped
        }
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.dikciz_app_name))
            .setContentText(getString(textResource))
            .setContentIntent(openHome)
            .addAction(
                Notification.Action.Builder(
                    null,
                    getString(R.string.dikciz_control_service_stop),
                    stop,
                ).build(),
            )
            .setOngoing(true)
            .setSmallIcon(android.R.drawable.ic_popup_sync)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "dikciz-control-listeners"
        private const val LOG_TAG = "DikcizControlPlaneService"
        const val ACTION_STOP = "org.fossify.home.dikciz.action.STOP_CONTROL_KEEPALIVE"
        private const val NOTIFICATION_ID = DikcizNotificationIds.CONTROL_PLANE_KEEPALIVE

        /**
         * Running or start-requested. Updated synchronously by
         * [ensureStarted]/[stop]/the Stop action, not only in
         * onCreate/onDestroy, so a listenerKeepaliveSet result never
         * reports the pre-change state while Android delivers the
         * start/stop asynchronously. A refused promotion or a destroy
         * resets it to false.
         */
        @Volatile
        var isRunning: Boolean = false
            private set

        /**
         * Notification-Stop opt-out latch for this process. Set even
         * when persisting the opt-out fails, so the watchdog cannot
         * restart the service against a still-enabled record and loop
         * the Stop action. Cleared only by an explicit re-enable
         * (settings switch or listenerKeepaliveSet true).
         */
        @Volatile
        var stopOptOutLatched: Boolean = false
            private set

        fun clearStopOptOut() {
            stopOptOutLatched = false
        }

        /** Latches the opt-out (notification Stop / keepalive off). */
        fun latchStopOptOut() {
            stopOptOutLatched = true
        }

        @Volatile
        private var listenersRunning: Boolean = false

        /**
         * Requests the keepalive. Safe to call repeatedly and from the
         * background: a refused background foreground-service start is
         * reported as false and retried on the next Home start or watchdog
         * tick, never thrown into the caller. A disabled keepalive is
         * never started, whatever the caller believes.
         */
        // detekt: platform boundary - refused foreground-service start is a false result for the caller, not a crash
        @Suppress("TooGenericExceptionCaught")
        fun ensureStarted(context: Context, keepaliveEnabled: Boolean): Boolean {
            if (!DikcizPowerMode.isOn(context)) return false
            if (!dikcizKeepaliveShouldStart(keepaliveEnabled, stopOptOutLatched, isRunning)) {
                return isRunning && keepaliveEnabled && !stopOptOutLatched
            }
            val accepted = try {
                context.startForegroundService(
                    Intent(context, DikcizControlPlaneService::class.java),
                ) != null
            } catch (ignored: RuntimeException) {
                false
            }
            // Synchronous state: callers reporting keepaliveRunning
            // (listenerKeepaliveSet) must not read the stale
            // pre-start value while onCreate is still queued.
            if (accepted) {
                isRunning = true
            }
            return accepted
        }

        /** Stops the keepalive now; the persisted opt-out is the caller's. */
        // detekt: best-effort stop - refused stopService leaves lifetime bounded by the service's own start-command checks
        @Suppress("TooGenericExceptionCaught")
        fun stop(context: Context) {
            listenersRunning = false
            try {
                context.stopService(Intent(context, DikcizControlPlaneService::class.java))
                // Synchronous state, as in ensureStarted: a following
                // listenerKeepaliveGet/Set must not report the service
                // still running while onDestroy is queued.
                isRunning = false
            } catch (ignored: RuntimeException) {
                // Nothing to stop through a refused call; the service's
                // own start-command checks still bound its lifetime.
            }
        }

        /**
         * Records whether the runtime's listeners are actually up
         * and refreshes the ongoing notification to match. Re-running the
         * start command rebuilds it through startForeground, the one
         * update path Android guarantees for a foreground service; a
         * refused background start leaves the text for the next Home
         * return instead of posting a standalone notification.
         */
        // detekt: best-effort refresh - refused background start leaves notification text for next start command/Home return
        @Suppress("TooGenericExceptionCaught")
        fun setListenersRunning(
            context: Context,
            running: Boolean,
            forceRefresh: Boolean = false,
        ) {
            if (listenersRunning == running && !forceRefresh) {
                return
            }
            listenersRunning = running
            if (!isRunning || stopOptOutLatched) {
                // Never resurrect the service to refresh its text
                // after an opt-out.
                return
            }
            try {
                context.startService(Intent(context, DikcizControlPlaneService::class.java))
            } catch (ignored: RuntimeException) {
                // Background start refused; the next start command or
                // Home return refreshes the text.
            }
        }
    }
}
