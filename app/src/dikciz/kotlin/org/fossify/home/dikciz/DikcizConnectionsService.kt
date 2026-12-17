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
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import java.util.concurrent.Executors

internal class DikcizConnectionsService : Service() {
    private val handler=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadExecutor()
    private var startId=0
    private var running=false
    private lateinit var logger: DikcizLogger
    private val refresh=object : Runnable {
        override fun run() {
            if (!running) return
            val active=runCatching { DikcizDeviceConnections.hasActive() || DikcizWifiNetworks.hasActive() }.getOrDefault(false)
            if (!active) { stopSelfResult(startId); return }
            handler.postDelayed(this,1000)
        }
    }
    override fun onCreate() {
        super.onCreate()
        logger=DikcizLogger("DikcizConnections",HomeConfigStore(applicationContext).logDirectory)
        runCatching { getSystemService(NotificationManager::class.java)?.createNotificationChannel(NotificationChannel(CHANNEL,"Device connections",NotificationManager.IMPORTANCE_LOW)) }
    }
    override fun onStartCommand(intent: Intent?,flags: Int,startId: Int): Int {
        this.startId=startId
        try {
            val stop=PendingIntent.getService(this,ID,Intent(this,javaClass).setAction(STOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val open=PendingIntent.getActivity(this,ID,Intent(this,DikcizHomeActivity::class.java),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val notification=Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_menu_share).setContentTitle("Frecency device connections")
                .setContentText("Owner-started connections are active").setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open)
                .addAction(Notification.Action.Builder(null,"Stop all",stop).build()).build()
            // Manifest declares specialUse only; requesting an
            // undeclared connectedDevice type is refused on Android
            // 14+ and must not be the promotion path.
            if (Build.VERSION.SDK_INT>=Build.VERSION_CODES.UPSIDE_DOWN_CAKE) startForeground(ID,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(ID,notification)
        } catch (exception: RuntimeException) {
            logger.warn("connection_foreground_rejected",mapOf("error_class" to exception.javaClass.simpleName))
            worker.execute { closeAll(); stopSelfResult(startId) }
            return START_NOT_STICKY
        }
        running=true
        if (intent?.action==STOP) worker.execute { closeAll(); stopSelfResult(startId) }
        else { handler.removeCallbacks(refresh); handler.post(refresh) }
        return START_NOT_STICKY
    }
    private fun closeAll() {
        runCatching { DikcizDeviceConnections.closeAll(logger) }
        runCatching { DikcizWifiNetworks.closeAll(applicationContext,logger) }
    }
    override fun onTimeout(startId: Int, fgsType: Int) {
        running=false
        worker.execute { closeAll() }
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelfResult(startId)
    }
    override fun onBind(intent: Intent?): IBinder?=null
    override fun onDestroy() {
        running=false; handler.removeCallbacksAndMessages(null); worker.shutdown(); super.onDestroy()
    }
    companion object {
        private const val CHANNEL="dikciz-device-connections"
        private const val ID = DikcizNotificationIds.CONNECTIONS
        private const val STOP="org.fossify.home.dikciz.CONNECTIONS_STOP"
        fun start(context: Context) {
            try { context.startForegroundService(Intent(context,DikcizConnectionsService::class.java)) }
            catch (exception: RuntimeException) { DikcizNativeCommands.failure("connection_foreground_required","Open Frecency before retaining device connections") }
        }
    }
}
