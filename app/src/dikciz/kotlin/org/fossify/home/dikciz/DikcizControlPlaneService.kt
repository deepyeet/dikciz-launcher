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
 * Foreground-service keepalive for the MCP and WebSocket control listeners.
 *
 * The listeners themselves live in [DikcizHomeActivity] (their command
 * target is the activity's semantic snapshot and executor, so moving
 * listener ownership into this service would mean moving the whole home
 * surface with it). This service therefore claims only what it does: it
 * holds the process at foreground importance while the activity's
 * listeners are up, so Android does not kill the cached launcher process
 * while another app is foreground. The notification says exactly that,
 * distinguishes "listeners running" from "listeners stopped, tap to
 * reopen Home" after a sticky restart with no host activity, and carries
 * a Stop action.
 *
 * Opt-out and lifecycle: the owner can disable the keepalive in control
 * settings, from the notification's Stop action, or with
 * listenerKeepaliveSet; the choice persists in the control record and
 * every start path checks it. The activity stops the service when it is
 * permanently destroyed (not on recreation), after a launcher handoff,
 * and when another launcher has become the default Home while Dikciz is
 * backgrounded. A sticky restart with the keepalive disabled, or with a
 * different default launcher and no host activity, stops itself instead
 * of holding an ongoing notification for a launcher nobody chose.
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
            // the service on its next poll.
            persistKeepaliveEnabled(false)
            host?.onKeepaliveDisabled()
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
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        if (!keepaliveEnabled() || (host == null && !isDefaultHome())) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        host?.onControlPlaneServiceStarted()
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun keepaliveEnabled(): Boolean = controlPorts().status().keepaliveEnabled

    private fun persistKeepaliveEnabled(enabled: Boolean) {
        try {
            controlPorts().setKeepaliveEnabled(enabled)
        } catch (exception: RuntimeException) {
            // The stop still proceeds; the activity watchdog re-reads the
            // record and the settings toggle remains the durable path.
        }
    }

    private fun controlPorts(): DikcizControlPorts {
        val store = HomeConfigStore(this)
        return DikcizControlPorts(
            filesDir,
            checkNotNull(store.configurationFile.parentFile),
            DikcizLogger(LOG_TAG, store.logDirectory),
        )
    }

    private fun isDefaultHome(): Boolean {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolved = packageManager.resolveActivity(home, 0)
        return resolved?.activityInfo?.packageName == packageName
    }

    private fun startForegroundNotification(): Boolean {
        val notificationManager = getSystemService(NotificationManager::class.java)
            ?: return false
        notificationManager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.dikciz_control_service_channel),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        val notification = buildNotification()
        return try {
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
        } catch (exception: SecurityException) {
            notificationManager.activeNotifications.any { it.id == NOTIFICATION_ID }
        } catch (exception: IllegalStateException) {
            // ForegroundServiceStartNotAllowedException is an
            // IllegalStateException; letting it escape kills the process.
            notificationManager.activeNotifications.any { it.id == NOTIFICATION_ID }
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
        // Honest state: the service only knows the listeners are running
        // while a host activity has told it so. A sticky restart after
        // process death has no host and no listeners until Home reopens.
        val textResource = if (host != null && listenersRunning) {
            R.string.dikciz_control_service_text_running
        } else {
            R.string.dikciz_control_service_text_stopped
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

    internal interface Host {
        fun onControlPlaneServiceStarted()
        fun onKeepaliveDisabled()
    }

    companion object {
        private const val CHANNEL_ID = "dikciz-control-listeners"
        private const val LOG_TAG = "DikcizControlPlaneService"
        const val ACTION_STOP = "org.fossify.home.dikciz.action.STOP_CONTROL_KEEPALIVE"
        private const val NOTIFICATION_ID = DikcizNotificationIds.CONTROL_PLANE_KEEPALIVE

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        private var host: Host? = null

        @Volatile
        private var listenersRunning: Boolean = false

        fun attachHost(host: Host) {
            this.host = host
        }

        fun detachHost(host: Host) {
            if (this.host === host) {
                this.host = null
                listenersRunning = false
            }
        }

        /**
         * Requests the keepalive. Safe to call repeatedly and from the
         * background: a refused background foreground-service start is
         * reported as false and retried on the next Home start or watchdog
         * tick, never thrown into the caller. A disabled keepalive is
         * never started, whatever the caller believes.
         */
        fun ensureStarted(context: Context, keepaliveEnabled: Boolean): Boolean {
            if (!keepaliveEnabled) {
                return false
            }
            if (isRunning) {
                return true
            }
            return try {
                context.startForegroundService(
                    Intent(context, DikcizControlPlaneService::class.java),
                ) != null
            } catch (exception: RuntimeException) {
                false
            }
        }

        /** Stops the keepalive now; the persisted opt-out is the caller's. */
        fun stop(context: Context) {
            listenersRunning = false
            try {
                context.stopService(Intent(context, DikcizControlPlaneService::class.java))
            } catch (exception: RuntimeException) {
                // Nothing to stop through a refused call; the service's
                // own start-command checks still bound its lifetime.
            }
        }

        /**
         * Records whether the host activity's listeners are actually up
         * and refreshes the ongoing notification to match. Re-running the
         * start command rebuilds it through startForeground, the one
         * update path Android guarantees for a foreground service; a
         * refused background start leaves the text for the next Home
         * return instead of posting a standalone notification.
         */
        fun setListenersRunning(context: Context, running: Boolean) {
            if (listenersRunning == running) {
                return
            }
            listenersRunning = running
            if (!isRunning) {
                return
            }
            try {
                context.startService(Intent(context, DikcizControlPlaneService::class.java))
            } catch (exception: RuntimeException) {
                // Background start refused; the next start command or
                // Home return refreshes the text.
            }
        }
    }
}
