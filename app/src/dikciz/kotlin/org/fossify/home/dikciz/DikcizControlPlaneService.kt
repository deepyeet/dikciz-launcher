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
 * The listeners themselves live in [DikcizHomeActivity], so before this
 * service the launcher process was a cached process whenever the owner used
 * another app: Android killed it under memory pressure, both listeners died
 * with it, and the MCP backend returned sustained 502s until Home was
 * opened again. Holding a foreground service keeps the process at
 * foreground importance while the listeners are up.
 *
 * Type justification: `specialUse` with the existing
 * FOREGROUND_SERVICE_SPECIAL_USE permission (no new permission). The work
 * is an owner-enabled local control server for the launcher itself; it is
 * not data sync, media, location or any other typed category, and the
 * subtype property in the manifest says so. The notification is ongoing
 * and low-importance, and tapping it opens Home.
 *
 * The service is sticky. If the process is killed despite the foreground
 * state, Android recreates the service; it then asks the attached home
 * activity (if any) to rebind the listeners, and otherwise leaves the
 * ongoing notification as the tap-to-recover path instead of yanking the
 * owner out of another app into Home.
 */
internal class DikcizControlPlaneService : Service() {
    override fun onCreate() {
        super.onCreate()
        isRunning = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!startForegroundNotification()) {
            // Android refused the foreground start (for example a sticky
            // restart it will not promote). Staying alive without calling
            // startForeground makes the platform kill the whole launcher
            // process at the deadline, so stop instead; the next Home
            // start requests the service again from the foreground.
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
        val openHome = PendingIntent.getActivity(
            this,
            NOTIFICATION_ID,
            Intent(this, DikcizHomeActivity::class.java)
                .setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.dikciz_app_name))
            .setContentText(getString(R.string.dikciz_control_service_text))
            .setContentIntent(openHome)
            .setOngoing(true)
            .setSmallIcon(android.R.drawable.ic_popup_sync)
            .build()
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

    internal interface Host {
        fun onControlPlaneServiceStarted()
    }

    companion object {
        private const val CHANNEL_ID = "dikciz-control-listeners"
        private const val NOTIFICATION_ID = 7303

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        private var host: Host? = null

        fun attachHost(host: Host) {
            this.host = host
        }

        fun detachHost(host: Host) {
            if (this.host === host) {
                this.host = null
            }
        }

        /**
         * Requests the keepalive. Safe to call repeatedly and from the
         * background: a refused background foreground-service start is
         * reported as false and retried on the next Home start or watchdog
         * tick, never thrown into the caller.
         */
        fun ensureStarted(context: Context): Boolean {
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
    }
}
