package org.fossify.home.dikciz

import android.Manifest
import android.annotation.TargetApi
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.database.ContentObserver
import android.database.Cursor
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.FileObserver
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.util.Base64
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject
import org.fossify.home.R

/**
 * Identity of the launcher's own foreground-service notification.
 *
 * The notification listener has to recognise it, so it lives outside the
 * service's private constants.
 */
internal object DikcizAutomationForegroundNotification {
    const val CHANNEL_ID = "dikciz-automation-service"
    const val ID = DikcizNotificationIds.AUTOMATION_SERVICE
}

/**
 * Stops the service through its own start queue. Android delivers start commands
 * in order, so a pending startForegroundService reaches startForeground before this
 * stop runs. Calling stopService during that window kills the launcher process with
 * ForegroundServiceDidNotStartInTimeException.
 */
internal const val DIKCIZ_AUTOMATION_SERVICE_ACTION_STOP = "org.fossify.home.dikciz.AUTOMATION_STOP"

internal class DikcizAutomationService : Service() {
    private lateinit var homeConfigStore: HomeConfigStore
    private lateinit var logger: DikcizLogger
    private var latestStartID = 0
    private var broadcastReceiverRegistered = false
    private var packageLifecycleReceiverRegistered = false
    private var calendarEventObserverRegistered = false
    private var contactsObserverRegistered = false
    private var calendarEventReconciliationLimitReached = false
    private var connectivityRegistered = false
    private var configuration: HomeConfiguration? = null
    private var scheduledAlarmInterval: Long? = null
    private var scheduledAlarmSchedule: AlarmSchedule? = null
    private var nextAlarmElapsedRealtime = 0L
    private var powerManager: PowerManager? = null
    private var audioManager: AudioManager? = null
    private var thermalStatusListener: PowerManager.OnThermalStatusChangedListener? = null
    private val calendarEventSignatures = mutableMapOf<Long, String>()
    private val configurationHandler = Handler(Looper.getMainLooper())
    private val configurationObservers = mutableListOf<ConfigurationFileObserver>()
    private val configurationReload = Runnable { reconfigure() }
    private val foregroundAlarm = Runnable { deliverAlarm(SOURCE_FOREGROUND_TIMER) }

    private val calendarEventObserver = object : ContentObserver(configurationHandler) {
        override fun onChange(selfChange: Boolean, uri: android.net.Uri?) {
            runCatching { onCalendarChange(uri) }
        }

        private fun onCalendarChange(uri: android.net.Uri?) {
            logger.debug(
                EVENT_CALENDAR_CHANGE_RECEIVED,
                mapOf(FIELD_REASON to calendarChangeReason(uri)),
            )
            if (calendarEventID(uri) != null) {
                dispatchCalendarEvent(uri)
                return
            }
            reconcileCalendarEvents()
        }
    }

    private val contactsObserver = object : ContentObserver(configurationHandler) {
        override fun onChange(selfChange: Boolean, uri: android.net.Uri?) {
            runCatching { dispatchContactsChanged() }
        }
    }

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            runCatching {
                systemEvents(intent).forEach { event ->
                    DikcizAutomationEventBus.enqueue(context, event)
                }
            }
        }
    }

    private val packageLifecycleReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // Journal-always change feed (T2): recorded whether or not
            // a script subscribes; deduped against the home receiver.
            runCatching { DikcizChangeFeed.packageChanged(context, intent) }
        }
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val connectivityManager = getSystemService(ConnectivityManager::class.java)
            val capabilities = connectivityManager?.getNetworkCapabilities(network)
            if (capabilities == null) {
                dispatchConnectivity(
                    state = STATE_CONNECTED,
                    validated = false,
                    metered = false,
                    transports = emptyList(),
                )
                return
            }
            dispatchConnectivity(capabilities)
        }

        override fun onLost(network: Network) {
            dispatchDisconnectedConnectivity()
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            dispatchConnectivity(capabilities)
        }
    }


    override fun onCreate() {
        super.onCreate()
        activeService = this
        homeConfigStore = HomeConfigStore(applicationContext)
        logger = DikcizLogger(LOG_TAG, homeConfigStore.logDirectory)
        powerManager = getSystemService(PowerManager::class.java)
        audioManager = getSystemService(AudioManager::class.java)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartID = startId
        val foregroundReady = startForegroundForConfiguration(configuration)
        if (intent?.action == DIKCIZ_AUTOMATION_SERVICE_ACTION_STOP) {
            if (stopSelfResult(startId)) stopForeground(STOP_FOREGROUND_REMOVE)
            return START_NOT_STICKY
        }
        if (!foregroundReady) {
            // Android refused the foreground start, which it does for a service
            // launched from the background. The launch used
            // startForegroundService, so the only way out is to stop now.
            // Staying alive without a foreground notification makes the
            // platform kill the whole launcher process at the deadline.
            stopSelfResult(latestStartID)
            return START_NOT_STICKY
        }
        // Post-promotion work is fail-safe: a deterministic failure
        // (bad config, revoked permission, binder death) stops this
        // service non-sticky instead of crashing the launcher and
        // being sticky-restarted into the same failure.
        return try {
            onStartCommandPromoted(intent)
        } catch (exception: RuntimeException) {
            runCatching {
                logger.error(
                    "automation_service_start_failed",
                    mapOf(FIELD_ERROR_CLASS to exception.javaClass.simpleName),
                )
            }
            stopSelfResult(latestStartID)
            START_NOT_STICKY
        }
    }

    private fun onStartCommandPromoted(
        intent: Intent?,
    ): Int {
        DikcizOperations.attach(applicationContext)
        DikcizEventJournal.attach(applicationContext)
        DikcizBackups.attach(applicationContext)
        if (homeConfigStore.hasSharedStorageAccess()) {
            runCatching { homeConfigStore.recoverUndoJournal() }
        }
        val recoveringAlarm = intent?.action == ACTION_ALARM && scheduledAlarmInterval == null
        reconfigure()
        if (intent?.action == ACTION_ALARM) {
            if (recoveringAlarm) {
                nextAlarmElapsedRealtime = SystemClock.elapsedRealtime()
            }
            deliverAlarm(SOURCE_WAKEUP_ALARM, recoveringAlarm)
        }
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        runCatching { dispatchNightMode(isNightMode(newConfig)) }
        runCatching { dispatchDeviceConfiguration(newConfig) }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // FGS timeout grace period: stop now, non-sticky, rather
        // than letting the platform kill the launcher process.
        runCatching { unregisterSources() }
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelfResult(startId)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        if (activeService === this) activeService = null
        // Process death skips this callback, retaining its wakeup recovery alarm.
        runCatching { cancelAlarm() }
        runCatching { unregisterConfigurationObservers() }
        runCatching { unregisterSources() }
        super.onDestroy()
    }







    private fun reconfigure() {
        val loadedConfiguration = try {
            DikcizBackups.recover(applicationContext)
            homeConfigStore.loadOrCreate()
        } catch (exception: DikcizAutomationRequestException) {
            logger.error("backup_recovery_failed", mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName))
            unregisterSources()
            stopSelfResult(latestStartID)
            return
        } catch (exception: HomeConfigException) {
            logger.warn(
                EVENT_CONFIGURATION_REJECTED,
                mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
            )
            if (configuration == null) {
                stopSelfResult(latestStartID)
            }
            return
        }
        configuration = loadedConfiguration
        logger.configure(loadedConfiguration.logging)
        DikcizAutomationEventBus.acceptConfiguration(applicationContext, loadedConfiguration)
        configureSources(loadedConfiguration)
    }

    private fun configureSources(loadedConfiguration: HomeConfiguration) {
        if (!loadedConfiguration.requiresBackgroundAutomationService()) {
            cancelAlarm()
            unregisterSources()
            unregisterConfigurationObservers()
            stopSelfResult(latestStartID)
            return
        }
        unregisterSources()
        replaceConfigurationObservers(loadedConfiguration)
        if (!startForegroundForConfiguration(loadedConfiguration)) {
            unregisterSources()
            stopSelfResult(latestStartID)
            return
        }
        // Each source registers independently: one revoked
        // permission or dead binder disables that source only,
        // never the service or the launcher hosting it.
        listOf<() -> Unit>(
            { registerSystemReceiver(loadedConfiguration) },
            { registerPackageLifecycleReceiver(loadedConfiguration) },
            { emitConfiguredNightMode(loadedConfiguration) },
            { emitConfiguredDeviceConfiguration(loadedConfiguration) },
            { registerCalendarEvents(loadedConfiguration) },
            { registerContactsChanges(loadedConfiguration) },
            { registerConnectivity(loadedConfiguration) },
            { registerThermalStatus(loadedConfiguration) },
            { scheduleAlarm(loadedConfiguration) },
        ).forEach { register ->
            try {
                register()
            } catch (exception: RuntimeException) {
                logger.warn(
                    "automation_source_registration_failed",
                    mapOf(FIELD_ERROR_CLASS to exception.javaClass.simpleName),
                )
            }
        }
    }

    private fun startForegroundForConfiguration(configuration: HomeConfiguration?): Boolean {
        // Every start command reaches startForeground. Android gives five
        // seconds from startForegroundService to that call and kills the whole
        // process otherwise, and only the platform knows whether an earlier
        // start already satisfied the one in flight, so the service never
        // decides to skip it.
        val notificationManager = getSystemService(NotificationManager::class.java) ?: return false
        try {
            notificationManager.createNotificationChannel(
                NotificationChannel(
                    FOREGROUND_CHANNEL_ID,
                    FOREGROUND_CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
            val notification = android.app.Notification.Builder(this, FOREGROUND_CHANNEL_ID)
                .setContentTitle(getString(R.string.dikciz_app_name))
                .setContentText(FOREGROUND_NOTIFICATION_TEXT)
                .setOngoing(true)
                .setSmallIcon(android.R.drawable.ic_popup_sync)
                .build()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // Manifest declares dataSync|specialUse only.
                val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else {
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                }
                startForeground(FOREGROUND_NOTIFICATION_ID, notification, serviceType)
            } else {
                startForeground(FOREGROUND_NOTIFICATION_ID, notification)
            }
            return true
        } catch (exception: RuntimeException) {
            // Android refuses a foreground start from the background, and
            // reports it as ForegroundServiceStartNotAllowedException, which is
            // an IllegalStateException. Letting any promotion failure
            // escape kills the launcher process.
            return reportForegroundStartRejected(exception, notificationManager)
        }
    }

    /**
     * Reports a refused foreground start and answers whether the service can
     * carry on.
     *
     * A refusal is only fatal while this service is not already in the
     * foreground. When it is, the refused start had nothing to add and the
     * service keeps working. That question is answered from the platform's own
     * record of the posted foreground notification, because a field tracking
     * the same thing falls out of step whenever Android ends the foreground
     * state on its own, and then a start command skips startForeground and the
     * launcher process is killed at the deadline.
     */
    private fun reportForegroundStartRejected(
        exception: Exception,
        notificationManager: NotificationManager,
    ): Boolean {
        logger.warn(
            EVENT_FOREGROUND_START_REJECTED,
            mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
        )
        return runCatching {
            notificationManager.activeNotifications.any { notification ->
                notification.id == FOREGROUND_NOTIFICATION_ID
            }
        }.getOrDefault(false)
    }

    private fun registerSystemReceiver(configuration: HomeConfiguration) {
        val events = configuredEventTypes(configuration)
        if (broadcastReceiverRegistered) {
            unregisterReceiver(systemReceiver)
            broadcastReceiverRegistered = false
        }
        val filter = IntentFilter().apply {
            if (DikcizAutomationEventType.Battery in events ||
                DikcizAutomationEventType.Charging in events
            ) {
                addAction(Intent.ACTION_BATTERY_CHANGED)
            }
            if (DikcizAutomationEventType.Time in events) {
                addAction(Intent.ACTION_TIME_TICK)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            }
            if (DikcizAutomationEventType.PowerSaveMode in events) {
                addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            }
            if (DikcizAutomationEventType.DeviceIdleMode in events) {
                addAction(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED)
            }
            if (DikcizAutomationEventType.RingerMode in events) {
                addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
            }
            // Listen before Do Not Disturb access exists, so the grant itself reports the
            // current filter. Each broadcast checks access again before it emits.
            if (
                DikcizAutomationEventType.InterruptionFilter in events ||
                hasConfiguredInterruptionFilterSubscription(configuration)
            ) {
                addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
                addAction(NotificationManager.ACTION_NOTIFICATION_POLICY_ACCESS_GRANTED_CHANGED)
            }
            if (DikcizAutomationEventType.Screen in events) {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            }
            if (DikcizAutomationEventType.UserPresent in events) addAction(Intent.ACTION_USER_PRESENT)
        }
        if (filter.countActions() == NO_ACTIONS) {
            return
        }
        registerReceiver(systemReceiver, filter)
        broadcastReceiverRegistered = true
        emitConfiguredPowerSaveMode(configuration)
        emitConfiguredDeviceIdleMode(configuration)
        emitConfiguredRingerMode(configuration)
        emitConfiguredInterruptionFilter(configuration)
    }

    private fun registerPackageLifecycleReceiver(configuration: HomeConfiguration) {
        if (packageLifecycleReceiverRegistered) {
            unregisterReceiver(packageLifecycleReceiver)
            packageLifecycleReceiverRegistered = false
        }
        // Always registered: packageChanged is a journal-always
        // change-feed event, not subscription-gated (design §4.3).
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme(PACKAGE_URI_SCHEME)
        }
        registerReceiver(packageLifecycleReceiver, filter)
        packageLifecycleReceiverRegistered = true
    }

    private fun registerConnectivity(configuration: HomeConfiguration) {
        val connectivityManager = getSystemService(ConnectivityManager::class.java) ?: return
        val shouldRegister = DikcizAutomationEventType.Connectivity in configuredEventTypes(configuration)
        if (connectivityRegistered) {
            connectivityManager.unregisterNetworkCallback(networkCallback)
            connectivityRegistered = false
        }
        if (!shouldRegister || checkSelfPermission(Manifest.permission.ACCESS_NETWORK_STATE) != PackageManager.PERMISSION_GRANTED) {
            return
        }
        connectivityManager.registerDefaultNetworkCallback(networkCallback)
        connectivityRegistered = true
    }

    @TargetApi(Build.VERSION_CODES.Q)
    private fun registerThermalStatus(configuration: HomeConfiguration) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return
        }
        unregisterThermalStatus()
        if (!hasThermalStatusSubscription(configuration)) {
            return
        }
        val manager = powerManager ?: return
        val listener = PowerManager.OnThermalStatusChangedListener(::dispatchThermalStatus)
        try {
            manager.addThermalStatusListener(listener)
            thermalStatusListener = listener
            dispatchThermalStatus(manager.currentThermalStatus)
            logger.info(EVENT_THERMAL_STATUS_REGISTERED, emptyMap())
        } catch (exception: IllegalStateException) {
            logger.warn(
                EVENT_THERMAL_STATUS_REGISTRATION_REJECTED,
                mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
            )
        } catch (exception: SecurityException) {
            logger.warn(
                EVENT_THERMAL_STATUS_REGISTRATION_REJECTED,
                mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
            )
        }
    }

    /**
     * T8 observer gate, checked at registration AND rechecked at
     * every dispatch/reconcile: unenrolling or revoking the
     * permission stops observer events immediately, even while
     * the observer is still registered.
     */
    private fun dataObserverAllowed(
        domain: String,
        permission: String,
    ): Boolean {
        DikcizDataSurface.attach(applicationContext)
        return DikcizDataSurface.observerAllowed(
            domain,
            checkSelfPermission(permission) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }

    private fun registerCalendarEvents(configuration: HomeConfiguration) {
        if (calendarEventObserverRegistered) {
            contentResolver.unregisterContentObserver(calendarEventObserver)
            calendarEventObserverRegistered = false
        }
        calendarEventSignatures.clear()
        calendarEventReconciliationLimitReached = false
        if (!hasCalendarEventSubscription(configuration)) {
            return
        }
        // T8 second gate: calendar events need phone enrolment as
        // well as the Android permission; neither alone enables
        // the observer.
        if (!dataObserverAllowed(
                "calendar",
                android.Manifest.permission.READ_CALENDAR,
            )
        ) {
            return
        }
        calendarEventObservations()?.let(::replaceCalendarEventSignatures)
        try {
            contentResolver.registerContentObserver(
                CalendarContract.CONTENT_URI,
                true,
                calendarEventObserver,
            )
            calendarEventObserverRegistered = true
            logger.info(EVENT_CALENDAR_REGISTERED, emptyMap())
            reconcileCalendarEvents()
        } catch (exception: SecurityException) {
            logger.warn(
                EVENT_CALENDAR_REGISTRATION_REJECTED,
                mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
            )
        }
    }

    private fun registerContactsChanges(configuration: HomeConfiguration) {
        if (contactsObserverRegistered) {
            contentResolver.unregisterContentObserver(contactsObserver)
            contactsObserverRegistered = false
        }
        if (!hasContactsChangedSubscription(configuration)) {
            return
        }
        if (!dataObserverAllowed(
                "contacts",
                android.Manifest.permission.READ_CONTACTS,
            )
        ) {
            return
        }
        try {
            contentResolver.registerContentObserver(
                ContactsContract.Contacts.CONTENT_URI,
                true,
                contactsObserver,
            )
            contactsObserverRegistered = true
            logger.info(EVENT_CONTACTS_REGISTERED, emptyMap())
        } catch (exception: SecurityException) {
            logger.warn(
                EVENT_CONTACTS_REGISTRATION_REJECTED,
                mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
            )
        }
    }






    private fun scheduleAlarm(configuration: HomeConfiguration) {
        val alarmSchedule = alarmSchedule(configuration)
        if (alarmSchedule == scheduledAlarmSchedule) {
            return
        }
        cancelAlarm()
        val interval = alarmSchedule.interval ?: return
        scheduledAlarmInterval = interval
        scheduledAlarmSchedule = alarmSchedule
        nextAlarmElapsedRealtime = SystemClock.elapsedRealtime() + interval
        armAlarm()
    }

    private fun alarmSchedule(configuration: HomeConfiguration): AlarmSchedule {
        val scriptSubscriptions = configuration.automation.scripts.asSequence()
            .flatMap { automationScript ->
                val policy = configuration.automation.policy(automationScript.policyID)
                val script = configuration.scripts.firstOrNull { candidate ->
                    candidate.id == automationScript.scriptID
                }
                if (
                    !automationScript.enabled ||
                    policy?.enabled != true ||
                    script?.enabled != true
                ) {
                    return@flatMap emptySequence()
                }
                automationScript.subscriptions.asSequence()
                    .filter { subscription ->
                        subscription.event == DikcizAutomationEventType.Alarm &&
                            policy.allows(subscription) &&
                            hasAndroidSubscriptionPermission(subscription)
                    }
                    .map { subscription ->
                        AlarmScheduleSubscription(automationScript.scriptID, subscription)
                    }
            }
            .toSet()
        val htmlSubscriptions = widgetAndAgentSubscriptions(configuration, DikcizAutomationEventType.Alarm)
            .filter(::hasAndroidSubscriptionPermission)
            .toSet()
        val interval = (scriptSubscriptions.asSequence().map { item -> item.subscription } +
            htmlSubscriptions.asSequence())
            .mapNotNull(DikcizAutomationSubscription::alarmIntervalMilliseconds)
            .minOrNull()
        return AlarmSchedule(interval, scriptSubscriptions, htmlSubscriptions)
    }

    private fun alarmPendingIntent(): PendingIntent = PendingIntent.getBroadcast(
        this,
        ALARM_REQUEST_CODE,
        Intent(this, DikcizAutomationAlarmReceiver::class.java).setAction(ACTION_ALARM),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun cancelAlarm() {
        configurationHandler.removeCallbacks(foregroundAlarm)
        getSystemService(AlarmManager::class.java)?.cancel(alarmPendingIntent())
        scheduledAlarmInterval = null
        scheduledAlarmSchedule = null
        logger.debug(EVENT_ALARM_CANCELLED)
    }

    private fun armAlarm() {
        configurationHandler.removeCallbacks(foregroundAlarm)
        configurationHandler.postDelayed(
            foregroundAlarm,
            (nextAlarmElapsedRealtime - SystemClock.elapsedRealtime()).coerceAtLeast(0L),
        )
        getSystemService(AlarmManager::class.java)?.setAndAllowWhileIdle(
            AlarmManager.ELAPSED_REALTIME_WAKEUP,
            nextAlarmElapsedRealtime,
            alarmPendingIntent(),
        )
    }

    private fun deliverAlarm(
        source: String,
        recoveredFromProcessLoss: Boolean = false,
    ) {
        val interval = scheduledAlarmInterval ?: return
        val now = SystemClock.elapsedRealtime()
        if (now < nextAlarmElapsedRealtime) {
            armAlarm()
            return
        }
        val lateness = now - nextAlarmElapsedRealtime
        // One shared deadline prevents duplicate callbacks and catch-up bursts.
        nextAlarmElapsedRealtime = now + interval
        armAlarm()
        logger.info(
            EVENT_ALARM_DELIVERED,
            mapOf(
                FIELD_SOURCE to source,
                FIELD_LATENESS_MILLISECONDS to lateness,
                FIELD_RECOVERY to recoveredFromProcessLoss,
            ),
        )
        DikcizAutomationEventBus.enqueue(
            applicationContext,
            automationEvent(
                type = DikcizAutomationEventType.Alarm,
                source = SOURCE_ALARM,
                coalescingKey = SOURCE_ALARM,
                payload = JSONObject()
                    .put(PAYLOAD_ALARM_ELAPSED_REALTIME, now)
                    .put(PAYLOAD_ALARM_RECOVERY, recoveredFromProcessLoss),
            ),
        )
    }



    private fun unregisterSources() {
        if (broadcastReceiverRegistered) {
            unregisterReceiver(systemReceiver)
            broadcastReceiverRegistered = false
        }
        if (packageLifecycleReceiverRegistered) {
            unregisterReceiver(packageLifecycleReceiver)
            packageLifecycleReceiverRegistered = false
        }
        if (connectivityRegistered) {
            getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(networkCallback)
            connectivityRegistered = false
        }
        unregisterThermalStatus()
        if (calendarEventObserverRegistered) {
            contentResolver.unregisterContentObserver(calendarEventObserver)
            calendarEventObserverRegistered = false
        }
        if (contactsObserverRegistered) {
            contentResolver.unregisterContentObserver(contactsObserver)
            contactsObserverRegistered = false
        }
        calendarEventSignatures.clear()
        calendarEventReconciliationLimitReached = false
    }


    private fun replaceConfigurationObservers(configuration: HomeConfiguration) {
        unregisterConfigurationObservers()
        homeConfigStore.configurationWatchDirectories(configuration)
            .distinctBy { file -> file.absolutePath }
            .forEach { directory ->
                ConfigurationFileObserver(directory).also { observer ->
                    observer.startWatching()
                    configurationObservers += observer
                }
            }
    }

    private fun unregisterConfigurationObservers() {
        configurationHandler.removeCallbacks(configurationReload)
        configurationObservers.forEach(FileObserver::stopWatching)
        configurationObservers.clear()
    }

    private fun configuredEventTypes(configuration: HomeConfiguration): Set<DikcizAutomationEventType> {
        val scriptEvents = DikcizAutomationEventType.entries.filterTo(mutableSetOf()) { event ->
            activeSubscriptions(configuration, event).isNotEmpty()
        }
        return scriptEvents + widgetAndAgentSubscriptions(configuration).map(DikcizAutomationSubscription::event)
    }

    private fun activeSubscriptions(
        configuration: HomeConfiguration,
        event: DikcizAutomationEventType,
    ): List<DikcizAutomationSubscription> {
        return allowedScriptSubscriptions(configuration, event).filter(::hasAndroidSubscriptionPermission)
    }

    private fun allowedScriptSubscriptions(
        configuration: HomeConfiguration,
        event: DikcizAutomationEventType,
    ): List<DikcizAutomationSubscription> {
        return configuration.automation.scripts.flatMap { script ->
            val policy = configuration.automation.policy(script.policyID)
            val luaScript = configuration.scripts.firstOrNull { candidate -> candidate.id == script.scriptID }
            if (!script.enabled || policy?.enabled != true || luaScript?.enabled != true) {
                return@flatMap emptyList()
            }
            script.subscriptions.filter { subscription ->
                subscription.event == event && policy.allows(subscription)
            }
        }
    }

    private fun hasConfiguredInterruptionFilterSubscription(configuration: HomeConfiguration): Boolean {
        val event = DikcizAutomationEventType.InterruptionFilter
        return allowedScriptSubscriptions(configuration, event).isNotEmpty() ||
            widgetAndAgentSubscriptions(configuration, event).isNotEmpty()
    }

    private fun widgetAndAgentSubscriptions(
        configuration: HomeConfiguration,
        event: DikcizAutomationEventType? = null,
    ): List<DikcizAutomationSubscription> {
        return configuration.pages.asSequence()
            .flatMap { page -> page.widgets.asSequence() }
            .filterIsInstance<HtmlHomeWidget>()
            .filter(HtmlHomeWidget::enabled)
            .flatMap { widget -> widget.eventSubscriptions.asSequence() }
            .filter { subscription -> event == null || subscription.event == event }
            .toList()
    }

    private fun registeredSubscriptions(
        configuration: HomeConfiguration,
        event: DikcizAutomationEventType,
    ): List<DikcizAutomationSubscription> {
        return (activeSubscriptions(configuration, event) + widgetAndAgentSubscriptions(configuration, event))
            .filter(::hasAndroidSubscriptionPermission)
    }

    private fun DikcizAutomationPolicy.allows(subscription: DikcizAutomationSubscription): Boolean =
        subscription.event.capability in capabilities





    private fun hasThermalStatusSubscription(configuration: HomeConfiguration): Boolean {
        return registeredSubscriptions(configuration, DikcizAutomationEventType.ThermalStatus).isNotEmpty()
    }

    private fun hasPowerSaveModeSubscription(configuration: HomeConfiguration): Boolean {
        return registeredSubscriptions(configuration, DikcizAutomationEventType.PowerSaveMode).isNotEmpty()
    }

    private fun hasDeviceIdleModeSubscription(configuration: HomeConfiguration): Boolean {
        return registeredSubscriptions(configuration, DikcizAutomationEventType.DeviceIdleMode).isNotEmpty()
    }

    private fun hasNightModeSubscription(configuration: HomeConfiguration): Boolean {
        return registeredSubscriptions(configuration, DikcizAutomationEventType.NightMode).isNotEmpty()
    }

    private fun hasDeviceConfigurationSubscription(configuration: HomeConfiguration): Boolean {
        return registeredSubscriptions(configuration, DikcizAutomationEventType.DeviceConfiguration).isNotEmpty()
    }

    private fun hasRingerModeSubscription(configuration: HomeConfiguration): Boolean {
        return registeredSubscriptions(configuration, DikcizAutomationEventType.RingerMode).isNotEmpty()
    }

    private fun hasInterruptionFilterSubscription(configuration: HomeConfiguration): Boolean {
        return registeredSubscriptions(configuration, DikcizAutomationEventType.InterruptionFilter).isNotEmpty()
    }

    @TargetApi(Build.VERSION_CODES.Q)
    private fun unregisterThermalStatus() {
        val listener = thermalStatusListener
        thermalStatusListener = null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || listener == null) {
            return
        }
        try {
            powerManager?.removeThermalStatusListener(listener)
        } catch (exception: IllegalArgumentException) {
            logger.warn(
                EVENT_THERMAL_STATUS_UNREGISTRATION_REJECTED,
                mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
            )
        }
    }

    private fun hasCalendarEventSubscription(configuration: HomeConfiguration): Boolean {
        return registeredSubscriptions(configuration, DikcizAutomationEventType.CalendarEvent).isNotEmpty()
    }

    private fun hasContactsChangedSubscription(configuration: HomeConfiguration): Boolean {
        return registeredSubscriptions(configuration, DikcizAutomationEventType.ContactsChanged).isNotEmpty()
    }




    private fun emitConfiguredPowerSaveMode(configuration: HomeConfiguration) {
        if (!hasPowerSaveModeSubscription(configuration)) {
            return
        }
        val manager = powerManager ?: return
        dispatchPowerSaveMode(manager.isPowerSaveMode)
    }

    private fun emitConfiguredDeviceIdleMode(configuration: HomeConfiguration) {
        if (!hasDeviceIdleModeSubscription(configuration)) {
            return
        }
        val manager = powerManager ?: return
        dispatchDeviceIdleMode(manager.isDeviceIdleMode)
    }

    private fun emitConfiguredNightMode(configuration: HomeConfiguration) {
        if (!hasNightModeSubscription(configuration)) {
            return
        }
        dispatchNightMode(isNightMode(resources.configuration))
    }

    private fun emitConfiguredDeviceConfiguration(configuration: HomeConfiguration) {
        if (!hasDeviceConfigurationSubscription(configuration)) {
            return
        }
        dispatchDeviceConfiguration(resources.configuration)
    }

    private fun emitConfiguredRingerMode(configuration: HomeConfiguration) {
        if (!hasRingerModeSubscription(configuration)) {
            return
        }
        val manager = audioManager ?: return
        dispatchRingerMode(manager.ringerMode)
    }

    private fun emitConfiguredInterruptionFilter(configuration: HomeConfiguration) {
        if (!hasInterruptionFilterSubscription(configuration)) {
            return
        }
        val manager = getSystemService(NotificationManager::class.java) ?: return
        dispatchInterruptionFilter(manager.currentInterruptionFilter)
    }

    private fun systemEvents(intent: Intent): List<DikcizAutomationEvent> {
        if (intent.action == Intent.ACTION_BATTERY_CHANGED) {
            return buildList {
                if (hasConfiguredEvent(DikcizAutomationEventType.Battery)) {
                    add(batteryEvent(intent))
                }
                if (hasConfiguredEvent(DikcizAutomationEventType.Charging)) {
                    add(chargingEvent(intent))
                }
            }
        }
        return systemEvent(intent)?.let(::listOf).orEmpty()
    }

    private fun hasConfiguredEvent(event: DikcizAutomationEventType): Boolean {
        return configuration?.let(::configuredEventTypes)?.contains(event) == true
    }

    private fun batteryEvent(intent: Intent): DikcizAutomationEvent {
        return automationEvent(
            DikcizAutomationEventType.Battery,
            SOURCE_BATTERY,
            COALESCING_BATTERY,
            JSONObject()
                .put(PAYLOAD_LEVEL, intent.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, UNKNOWN_LEVEL))
                .put(PAYLOAD_STATUS, intent.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, UNKNOWN_STATUS)),
        )
    }

    private fun chargingEvent(intent: Intent): DikcizAutomationEvent {
        return automationEvent(
            DikcizAutomationEventType.Charging,
            SOURCE_POWER,
            COALESCING_CHARGING,
            JSONObject().put(
                PAYLOAD_CHARGING,
                intent.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, NO_POWER_SOURCE) != NO_POWER_SOURCE,
            ),
        )
    }

    private fun systemEvent(intent: Intent): DikcizAutomationEvent? {
        return when (intent.action) {
            Intent.ACTION_TIME_TICK,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            -> automationEvent(
                DikcizAutomationEventType.Time,
                SOURCE_TIME,
                COALESCING_TIME,
                JSONObject().put(PAYLOAD_ACTION, intent.action),
            )

            Intent.ACTION_SCREEN_ON,
            Intent.ACTION_SCREEN_OFF,
            -> automationEvent(
                DikcizAutomationEventType.Screen,
                SOURCE_SCREEN,
                COALESCING_SCREEN,
                JSONObject().put(PAYLOAD_SCREEN_ON, intent.action == Intent.ACTION_SCREEN_ON),
            )

            Intent.ACTION_USER_PRESENT -> automationEvent(
                DikcizAutomationEventType.UserPresent,
                SOURCE_USER,
                COALESCING_USER,
                JSONObject(),
            )

            PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> powerSaveModeEvent()

            PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED -> deviceIdleModeEvent()

            AudioManager.RINGER_MODE_CHANGED_ACTION -> ringerModeEvent(intent)

            NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED,
            NotificationManager.ACTION_NOTIFICATION_POLICY_ACCESS_GRANTED_CHANGED,
            -> interruptionFilterEvent()

            else -> null
        }
    }




    private fun dispatchPowerSaveMode(enabled: Boolean) {
        if (!hasPowerSaveModeSubscription(configuration ?: return)) {
            return
        }
        DikcizAutomationEventBus.enqueue(
            applicationContext,
            powerSaveModeEvent(enabled),
        )
    }

    private fun powerSaveModeEvent(): DikcizAutomationEvent? {
        val manager = powerManager ?: return null
        return powerSaveModeEvent(manager.isPowerSaveMode)
    }

    private fun powerSaveModeEvent(enabled: Boolean): DikcizAutomationEvent {
        return automationEvent(
            DikcizAutomationEventType.PowerSaveMode,
            SOURCE_POWER_SAVE,
            COALESCING_POWER_SAVE,
            JSONObject().put(PAYLOAD_ENABLED, enabled),
        )
    }

    private fun dispatchDeviceIdleMode(idle: Boolean) {
        if (!hasDeviceIdleModeSubscription(configuration ?: return)) {
            return
        }
        DikcizAutomationEventBus.enqueue(
            applicationContext,
            deviceIdleModeEvent(idle),
        )
    }

    private fun deviceIdleModeEvent(): DikcizAutomationEvent? {
        val loadedConfiguration = configuration ?: return null
        if (!hasDeviceIdleModeSubscription(loadedConfiguration)) {
            return null
        }
        val manager = powerManager ?: return null
        return deviceIdleModeEvent(manager.isDeviceIdleMode)
    }

    private fun deviceIdleModeEvent(idle: Boolean): DikcizAutomationEvent {
        return automationEvent(
            DikcizAutomationEventType.DeviceIdleMode,
            SOURCE_DEVICE_IDLE,
            COALESCING_DEVICE_IDLE,
            JSONObject().put(PAYLOAD_IDLE, idle),
        )
    }

    private fun dispatchNightMode(night: Boolean) {
        if (!hasNightModeSubscription(configuration ?: return)) {
            return
        }
        DikcizAutomationEventBus.enqueue(
            applicationContext,
            nightModeEvent(night),
        )
    }

    private fun nightModeEvent(night: Boolean): DikcizAutomationEvent {
        return automationEvent(
            DikcizAutomationEventType.NightMode,
            SOURCE_NIGHT_MODE,
            COALESCING_NIGHT_MODE,
            JSONObject().put(PAYLOAD_NIGHT, night),
        )
    }

    private fun isNightMode(configuration: Configuration): Boolean {
        val nightMode = configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return nightMode == Configuration.UI_MODE_NIGHT_YES
    }

    private fun dispatchDeviceConfiguration(configuration: Configuration) {
        if (!hasDeviceConfigurationSubscription(this.configuration ?: return)) {
            return
        }
        DikcizAutomationEventBus.enqueue(
            applicationContext,
            deviceConfigurationEvent(configuration),
        )
    }

    private fun deviceConfigurationEvent(configuration: Configuration): DikcizAutomationEvent {
        return automationEvent(
            DikcizAutomationEventType.DeviceConfiguration,
            SOURCE_DEVICE_CONFIGURATION,
            COALESCING_DEVICE_CONFIGURATION,
            JSONObject()
                .put(PAYLOAD_ORIENTATION, orientationName(configuration.orientation))
                .put(PAYLOAD_FONT_SCALE_PERCENT, fontScalePercent(configuration.fontScale)),
        )
    }

    private fun fontScalePercent(fontScale: Float): Int {
        val rawPercent = fontScale * FONT_SCALE_PERCENT_MULTIPLIER
        if (!rawPercent.isFinite()) {
            return DEFAULT_FONT_SCALE_PERCENT
        }
        return rawPercent.roundToInt().coerceIn(
            MINIMUM_FONT_SCALE_PERCENT,
            MAXIMUM_FONT_SCALE_PERCENT,
        )
    }

    private fun orientationName(orientation: Int): String {
        return when (orientation) {
            Configuration.ORIENTATION_PORTRAIT -> ORIENTATION_PORTRAIT
            Configuration.ORIENTATION_LANDSCAPE -> ORIENTATION_LANDSCAPE
            else -> ORIENTATION_UNDEFINED
        }
    }

    private fun dispatchRingerMode(mode: Int) {
        if (!hasRingerModeSubscription(configuration ?: return)) {
            return
        }
        val name = ringerModeName(mode) ?: return
        DikcizAutomationEventBus.enqueue(
            applicationContext,
            ringerModeEvent(name),
        )
    }

    private fun ringerModeEvent(intent: Intent): DikcizAutomationEvent? {
        val mode = intent.getIntExtra(AudioManager.EXTRA_RINGER_MODE, INVALID_RINGER_MODE)
        val name = ringerModeName(mode) ?: return null
        return ringerModeEvent(name)
    }

    private fun ringerModeEvent(name: String): DikcizAutomationEvent {
        return automationEvent(
            DikcizAutomationEventType.RingerMode,
            SOURCE_RINGER,
            COALESCING_RINGER_MODE,
            JSONObject().put(PAYLOAD_MODE, name),
        )
    }

    private fun ringerModeName(mode: Int): String? {
        return when (mode) {
            AudioManager.RINGER_MODE_NORMAL -> RINGER_MODE_NORMAL
            AudioManager.RINGER_MODE_SILENT -> RINGER_MODE_SILENT
            AudioManager.RINGER_MODE_VIBRATE -> RINGER_MODE_VIBRATE
            else -> null
        }
    }

    private fun dispatchInterruptionFilter(filter: Int) {
        if (!hasInterruptionFilterSubscription(configuration ?: return)) {
            return
        }
        val mode = interruptionFilterName(filter) ?: return
        DikcizAutomationEventBus.enqueue(
            applicationContext,
            interruptionFilterEvent(mode),
        )
    }

    private fun interruptionFilterEvent(): DikcizAutomationEvent? {
        val loadedConfiguration = configuration ?: return null
        if (!hasInterruptionFilterSubscription(loadedConfiguration)) {
            return null
        }
        val manager = getSystemService(NotificationManager::class.java) ?: return null
        val mode = interruptionFilterName(manager.currentInterruptionFilter) ?: return null
        return interruptionFilterEvent(mode)
    }

    private fun interruptionFilterEvent(mode: String): DikcizAutomationEvent {
        return automationEvent(
            DikcizAutomationEventType.InterruptionFilter,
            SOURCE_INTERRUPTION_FILTER,
            COALESCING_INTERRUPTION_FILTER,
            JSONObject().put(PAYLOAD_MODE, mode),
        )
    }

    private fun interruptionFilterName(filter: Int): String? {
        return when (filter) {
            NotificationManager.INTERRUPTION_FILTER_ALL -> INTERRUPTION_FILTER_ALL
            NotificationManager.INTERRUPTION_FILTER_PRIORITY -> INTERRUPTION_FILTER_PRIORITY
            NotificationManager.INTERRUPTION_FILTER_ALARMS -> INTERRUPTION_FILTER_ALARMS
            NotificationManager.INTERRUPTION_FILTER_NONE -> INTERRUPTION_FILTER_NONE
            NotificationManager.INTERRUPTION_FILTER_UNKNOWN -> INTERRUPTION_FILTER_UNKNOWN
            else -> null
        }
    }



    private fun dispatchConnectivity(capabilities: NetworkCapabilities) {
        if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            dispatchDisconnectedConnectivity()
            return
        }
        dispatchConnectivity(
            state = STATE_CONNECTED,
            validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
            metered = !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
            transports = CONNECTIVITY_TRANSPORTS.mapNotNull { transport ->
                transport.name.takeIf { capabilities.hasTransport(transport.value) }
            },
        )
    }

    private fun dispatchDisconnectedConnectivity() {
        dispatchConnectivity(
            state = STATE_DISCONNECTED,
            validated = false,
            metered = false,
            transports = emptyList(),
        )
    }

    private fun dispatchConnectivity(
        state: String,
        validated: Boolean,
        metered: Boolean,
        transports: List<String>,
    ) {
        val payloadTransports = JSONArray()
        transports.forEach { transport -> payloadTransports.put(transport) }
        DikcizAutomationEventBus.enqueue(
            applicationContext,
            automationEvent(
                DikcizAutomationEventType.Connectivity,
                SOURCE_CONNECTIVITY,
                COALESCING_CONNECTIVITY,
                JSONObject()
                    .put(PAYLOAD_STATE, state)
                    .put(PAYLOAD_VALIDATED, validated)
                    .put(PAYLOAD_METERED, metered)
                    .put(PAYLOAD_TRANSPORTS, payloadTransports),
            ),
        )
    }

    @TargetApi(Build.VERSION_CODES.Q)
    private fun dispatchThermalStatus(level: Int) {
        if (!hasThermalStatusSubscription(configuration ?: return)) {
            return
        }
        val status = thermalStatusName(level) ?: run {
            logger.warn(
                EVENT_THERMAL_STATUS_IGNORED,
                mapOf(FIELD_REASON to REASON_THERMAL_STATUS_UNSUPPORTED),
            )
            return
        }
        DikcizAutomationEventBus.enqueue(
            applicationContext,
            automationEvent(
                DikcizAutomationEventType.ThermalStatus,
                SOURCE_THERMAL,
                COALESCING_THERMAL_STATUS,
                JSONObject()
                    .put(PAYLOAD_LEVEL, level)
                    .put(PAYLOAD_STATUS, status),
            ),
        )
    }

    @TargetApi(Build.VERSION_CODES.Q)
    private fun thermalStatusName(level: Int): String? {
        return when (level) {
            PowerManager.THERMAL_STATUS_NONE -> THERMAL_STATUS_NONE
            PowerManager.THERMAL_STATUS_LIGHT -> THERMAL_STATUS_LIGHT
            PowerManager.THERMAL_STATUS_MODERATE -> THERMAL_STATUS_MODERATE
            PowerManager.THERMAL_STATUS_SEVERE -> THERMAL_STATUS_SEVERE
            PowerManager.THERMAL_STATUS_CRITICAL -> THERMAL_STATUS_CRITICAL
            PowerManager.THERMAL_STATUS_EMERGENCY -> THERMAL_STATUS_EMERGENCY
            PowerManager.THERMAL_STATUS_SHUTDOWN -> THERMAL_STATUS_SHUTDOWN
            else -> null
        }
    }

    private fun dispatchCalendarEvent(uri: android.net.Uri?) {
        if (!calendarEventObserverRegistered ||
            !dataObserverAllowed(
                "calendar",
                android.Manifest.permission.READ_CALENDAR,
            )
        ) {
            return
        }
        val eventID = calendarEventID(uri) ?: return
        if (!hasCalendarEventSubscription(configuration ?: return)) {
            return
        }
        val eventUri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventID)
        try {
            contentResolver.query(eventUri, CALENDAR_EVENT_PROJECTION, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) {
                    return
                }
                val event = calendarEvent(cursor)
                if (eventID in calendarEventSignatures) {
                    calendarEventSignatures[eventID] = calendarEventSignature(event)
                }
                DikcizAutomationEventBus.enqueue(applicationContext, event)
            }
        } catch (exception: SecurityException) {
            logCalendarQueryRejected(exception)
        } catch (exception: IllegalArgumentException) {
            logCalendarQueryRejected(exception)
        }
    }

    private fun dispatchContactsChanged() {
        if (!contactsObserverRegistered ||
            !dataObserverAllowed(
                "contacts",
                android.Manifest.permission.READ_CONTACTS,
            ) ||
            !hasContactsChangedSubscription(configuration ?: return)
        ) {
            return
        }
        DikcizAutomationEventBus.enqueue(
            applicationContext,
            automationEvent(
                DikcizAutomationEventType.ContactsChanged,
                SOURCE_CONTACTS,
                COALESCING_CONTACTS_CHANGED,
                JSONObject().put(PAYLOAD_CHANGE, CONTACTS_CHANGE_CHANGED),
            ),
        )
    }

    private fun reconcileCalendarEvents() {
        if (!calendarEventObserverRegistered ||
            !dataObserverAllowed(
                "calendar",
                android.Manifest.permission.READ_CALENDAR,
            ) ||
            !hasCalendarEventSubscription(configuration ?: return)
        ) {
            return
        }
        val observations = calendarEventObservations() ?: return
        val previousSignatures = calendarEventSignatures.toMap()
        replaceCalendarEventSignatures(observations)
        observations.events.forEach { observation ->
            if (previousSignatures[observation.eventID] == observation.signature) {
                return@forEach
            }
            DikcizAutomationEventBus.enqueue(applicationContext, observation.event)
        }
    }

    private fun calendarEventObservations(): CalendarEventObservations? {
        if (!dataObserverAllowed(
                "calendar",
                android.Manifest.permission.READ_CALENDAR,
            )
        ) {
            return null
        }
        return try {
            val events = mutableListOf<CalendarEventObservation>()
            contentResolver.query(
                CalendarContract.Events.CONTENT_URI,
                CALENDAR_EVENT_PROJECTION,
                null,
                null,
                CALENDAR_EVENT_SORT_ORDER,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val event = calendarEvent(cursor)
                    events += CalendarEventObservation(
                        eventID = event.payload.getLong(PAYLOAD_CALENDAR_EVENT_ID),
                        event = event,
                        signature = calendarEventSignature(event),
                    )
                }
            }
            CalendarEventObservations(
                events = events,
                isLimitReached = events.size == MAXIMUM_CALENDAR_EVENT_RECONCILIATION_RECORDS,
            )
        } catch (exception: SecurityException) {
            logCalendarQueryRejected(exception)
            null
        } catch (exception: IllegalArgumentException) {
            logCalendarQueryRejected(exception)
            null
        }
    }

    private fun replaceCalendarEventSignatures(observations: CalendarEventObservations) {
        calendarEventSignatures.clear()
        observations.events.forEach { observation ->
            calendarEventSignatures[observation.eventID] = observation.signature
        }
        if (
            observations.isLimitReached &&
            !calendarEventReconciliationLimitReached
        ) {
            logger.warn(EVENT_CALENDAR_RECONCILIATION_LIMIT_REACHED, emptyMap())
        }
        calendarEventReconciliationLimitReached = observations.isLimitReached
    }

    private fun calendarEventSignature(event: DikcizAutomationEvent): String {
        return Base64.encodeToString(
            MessageDigest.getInstance(CALENDAR_EVENT_DIGEST_ALGORITHM).digest(
                event.payload.toString().toByteArray(StandardCharsets.UTF_8),
            ),
            Base64.NO_WRAP,
        )
    }

    private fun calendarEventID(uri: android.net.Uri?): Long? {
        if (uri?.authority != CalendarContract.AUTHORITY) {
            return null
        }
        val pathSegments = uri.pathSegments
        if (
            pathSegments.size != CALENDAR_EVENT_URI_PATH_SEGMENT_COUNT ||
            pathSegments[CALENDAR_EVENT_COLLECTION_PATH_SEGMENT_INDEX] != CALENDAR_EVENTS_PATH_SEGMENT
        ) {
            return null
        }
        return pathSegments[CALENDAR_EVENT_ID_PATH_SEGMENT_INDEX].toLongOrNull()
    }

    private fun calendarChangeReason(uri: android.net.Uri?): String {
        if (uri == null) {
            return REASON_CALENDAR_URI_MISSING
        }
        if (uri.authority != CalendarContract.AUTHORITY) {
            return REASON_CALENDAR_AUTHORITY_UNSUPPORTED
        }
        val pathSegments = uri.pathSegments
        if (pathSegments.isEmpty()) {
            return REASON_CALENDAR_AUTHORITY_ROOT
        }
        if (pathSegments.size == CALENDAR_EVENT_COLLECTION_PATH_SEGMENT_COUNT &&
            pathSegments[CALENDAR_EVENT_COLLECTION_PATH_SEGMENT_INDEX] == CALENDAR_EVENTS_PATH_SEGMENT
        ) {
            return REASON_CALENDAR_EVENTS_COLLECTION
        }
        if (pathSegments.size == CALENDAR_EVENT_URI_PATH_SEGMENT_COUNT &&
            pathSegments[CALENDAR_EVENT_COLLECTION_PATH_SEGMENT_INDEX] == CALENDAR_EVENTS_PATH_SEGMENT
        ) {
            return REASON_CALENDAR_EVENT_ITEM
        }
        return REASON_CALENDAR_PATH_UNSUPPORTED
    }

    private fun logCalendarQueryRejected(exception: Exception) {
        logger.warn(
            EVENT_CALENDAR_QUERY_REJECTED,
            mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
        )
    }

    private fun calendarEvent(cursor: Cursor): DikcizAutomationEvent {
        val eventID = cursor.getLong(cursor.getColumnIndexOrThrow(CalendarContract.Events._ID))
        val payload = JSONObject()
            .put(PAYLOAD_CALENDAR_EVENT_ID, eventID)
            .put(
                PAYLOAD_CALENDAR_ID,
                cursor.getLong(cursor.getColumnIndexOrThrow(CalendarContract.Events.CALENDAR_ID)),
            )
            .put(
                PAYLOAD_CALENDAR_START_MILLISECONDS,
                cursor.getLong(cursor.getColumnIndexOrThrow(CalendarContract.Events.DTSTART)),
            )
            .put(
                PAYLOAD_CALENDAR_END_MILLISECONDS,
                cursor.getLong(cursor.getColumnIndexOrThrow(CalendarContract.Events.DTEND)),
            )
            .put(
                PAYLOAD_CALENDAR_ALL_DAY,
                cursor.getInt(cursor.getColumnIndexOrThrow(CalendarContract.Events.ALL_DAY)) != NO_CALENDAR_BOOLEAN_VALUE,
            )
            .put(
                PAYLOAD_CALENDAR_AVAILABILITY,
                cursor.getInt(cursor.getColumnIndexOrThrow(CalendarContract.Events.AVAILABILITY)),
            )
            .put(
                PAYLOAD_CALENDAR_STATUS,
                cursor.getInt(cursor.getColumnIndexOrThrow(CalendarContract.Events.STATUS)),
            )
            .put(
                PAYLOAD_CALENDAR_RECURRING,
                !cursor.getString(cursor.getColumnIndexOrThrow(CalendarContract.Events.RRULE)).isNullOrBlank(),
            )
            .put(
                PAYLOAD_CALENDAR_DESCRIPTION,
                calendarEventText(cursor, CalendarContract.Events.DESCRIPTION),
            )
            .put(
                PAYLOAD_CALENDAR_LOCATION,
                calendarEventText(cursor, CalendarContract.Events.EVENT_LOCATION),
            )
            .put(
                PAYLOAD_CALENDAR_TITLE,
                calendarEventText(cursor, CalendarContract.Events.TITLE),
            )
        return automationEvent(
            DikcizAutomationEventType.CalendarEvent,
            SOURCE_CALENDAR,
            "$COALESCING_CALENDAR_EVENT_PREFIX$eventID",
            payload,
        )
    }

    private fun calendarEventText(cursor: Cursor, column: String): String {
        return cursor.getString(cursor.getColumnIndexOrThrow(column))
            .orEmpty()
            .take(MAXIMUM_CALENDAR_EVENT_TEXT_CHARACTERS)
    }

    private data class CalendarEventObservation(
        val eventID: Long,
        val event: DikcizAutomationEvent,
        val signature: String,
    )

    private data class CalendarEventObservations(
        val events: List<CalendarEventObservation>,
        val isLimitReached: Boolean,
    )

    private data class AlarmSchedule(
        val interval: Long?,
        val scriptSubscriptions: Set<AlarmScheduleSubscription>,
        val htmlSubscriptions: Set<DikcizAutomationSubscription>,
    )

    private data class AlarmScheduleSubscription(
        val scriptID: String,
        val subscription: DikcizAutomationSubscription,
    )

    private fun automationEvent(
        type: DikcizAutomationEventType,
        source: String,
        coalescingKey: String,
        payload: JSONObject,
    ): DikcizAutomationEvent {
        return DikcizAutomationEvent(
            type = type,
            source = source,
            timestampMilliseconds = System.currentTimeMillis(),
            coalescingKey = coalescingKey,
            payload = payload,
        )
    }

    @Suppress("DEPRECATION")
    private inner class ConfigurationFileObserver(
        directory: File,
    ) : FileObserver(directory.absolutePath, CONFIGURATION_FILE_OBSERVER_EVENTS) {
        override fun onEvent(event: Int, path: String?) {
            if (event and CONFIGURATION_FILE_OBSERVER_EVENTS == NO_FILE_EVENT) {
                return
            }
            configurationHandler.removeCallbacks(configurationReload)
            configurationHandler.postDelayed(configurationReload, CONFIGURATION_RELOAD_DEBOUNCE_MILLISECONDS)
        }
    }

    companion object {
        @android.annotation.SuppressLint("StaticFieldLeak")
        private var activeService: DikcizAutomationService? = null


        private val CONNECTIVITY_TRANSPORTS = listOf(
            ConnectivityTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH, TRANSPORT_BLUETOOTH),
            ConnectivityTransport(NetworkCapabilities.TRANSPORT_CELLULAR, TRANSPORT_CELLULAR),
            ConnectivityTransport(NetworkCapabilities.TRANSPORT_ETHERNET, TRANSPORT_ETHERNET),
            ConnectivityTransport(NetworkCapabilities.TRANSPORT_VPN, TRANSPORT_VPN),
            ConnectivityTransport(NetworkCapabilities.TRANSPORT_WIFI, TRANSPORT_WIFI),
            ConnectivityTransport(NetworkCapabilities.TRANSPORT_WIFI_AWARE, TRANSPORT_WIFI_AWARE),
        )
        const val ACTION_ALARM = "org.fossify.home.dikciz.AUTOMATION_ALARM"
        const val ALARM_REQUEST_CODE = 7301
        const val COALESCING_BATTERY = "battery"
        const val COALESCING_CALENDAR_EVENT_PREFIX = "calendar:"
        const val COALESCING_CHARGING = "charging"
        const val COALESCING_CONNECTIVITY = "connectivity"
        const val COALESCING_CONTACTS_CHANGED = "contacts"
        const val COALESCING_DEVICE_CONFIGURATION = "device-configuration"
        const val COALESCING_DEVICE_IDLE = "device-idle"
        const val COALESCING_INTERRUPTION_FILTER = "interruption-filter"
        const val COALESCING_NIGHT_MODE = "night-mode"
        const val COALESCING_POWER_SAVE = "power-save"
        const val COALESCING_RINGER_MODE = "ringer-mode"
        const val COALESCING_THERMAL_STATUS = "thermal"
        const val COALESCING_SCREEN = "screen"
        const val COALESCING_TIME = "time"
        const val COALESCING_USER = "user"
        const val CONFIGURATION_FILE_OBSERVER_EVENTS =
            FileObserver.CLOSE_WRITE or FileObserver.CREATE or FileObserver.DELETE or FileObserver.MOVED_FROM or
                FileObserver.MOVED_TO
        const val CONFIGURATION_RELOAD_DEBOUNCE_MILLISECONDS = 150L
        const val EVENT_CONFIGURATION_REJECTED = "automation_service_configuration_rejected"
        const val EVENT_FOREGROUND_START_REJECTED = "automation_foreground_start_rejected"
        const val EVENT_ALARM_CANCELLED = "automation_alarm_cancelled"
        const val EVENT_ALARM_DELIVERED = "automation_alarm_delivered"
        const val FIELD_SOURCE = "source"
        const val FIELD_LATENESS_MILLISECONDS = "lateness_ms"
        const val FIELD_RECOVERY = "recovery"
        const val SOURCE_ALARM = "alarm"
        const val SOURCE_FOREGROUND_TIMER = "foreground_timer"
        const val SOURCE_WAKEUP_ALARM = "wakeup_alarm"
        const val EVENT_CALENDAR_CHANGE_RECEIVED = "automation_calendar_change_received"
        const val EVENT_CALENDAR_QUERY_REJECTED = "automation_calendar_event_query_rejected"
        const val EVENT_CALENDAR_RECONCILIATION_LIMIT_REACHED = "automation_calendar_reconciliation_limit_reached"
        const val EVENT_CALENDAR_REGISTERED = "automation_calendar_event_registered"
        const val EVENT_CALENDAR_REGISTRATION_REJECTED = "automation_calendar_event_registration_rejected"
        const val EVENT_CONTACTS_REGISTERED = "automation_contacts_registered"
        const val EVENT_CONTACTS_REGISTRATION_REJECTED = "automation_contacts_registration_rejected"
        const val EVENT_THERMAL_STATUS_IGNORED = "automation_thermal_status_ignored"
        const val EVENT_THERMAL_STATUS_REGISTERED = "automation_thermal_status_registered"
        const val EVENT_THERMAL_STATUS_REGISTRATION_REJECTED = "automation_thermal_status_registration_rejected"
        const val EVENT_THERMAL_STATUS_UNREGISTRATION_REJECTED = "automation_thermal_status_unregistration_rejected"
        const val FIELD_ERROR_CLASS = "error_class"
        const val FIELD_REASON = "reason"
        const val FOREGROUND_CHANNEL_ID = DikcizAutomationForegroundNotification.CHANNEL_ID
        const val FOREGROUND_CHANNEL_NAME = "Frecency automation service"
        const val FOREGROUND_NOTIFICATION_ID = DikcizAutomationForegroundNotification.ID
        const val FOREGROUND_NOTIFICATION_TEXT = "Automation sources are active"
        const val INVALID_RINGER_MODE = -1
        const val CALENDAR_EVENT_COLLECTION_PATH_SEGMENT_INDEX = 0
        const val CALENDAR_EVENT_COLLECTION_PATH_SEGMENT_COUNT = 1
        const val CALENDAR_EVENT_ID_PATH_SEGMENT_INDEX = 1
        const val CALENDAR_EVENT_URI_PATH_SEGMENT_COUNT = 2
        const val CALENDAR_EVENTS_PATH_SEGMENT = "events"
        val CALENDAR_EVENT_PROJECTION = arrayOf(
            CalendarContract.Events._ID,
            CalendarContract.Events.CALENDAR_ID,
            CalendarContract.Events.DTSTART,
            CalendarContract.Events.DTEND,
            CalendarContract.Events.ALL_DAY,
            CalendarContract.Events.AVAILABILITY,
            CalendarContract.Events.STATUS,
            CalendarContract.Events.RRULE,
            CalendarContract.Events.DESCRIPTION,
            CalendarContract.Events.EVENT_LOCATION,
            CalendarContract.Events.TITLE,
        )
        val CALENDAR_EVENT_SORT_ORDER =
            "${CalendarContract.Events._ID} DESC LIMIT $MAXIMUM_CALENDAR_EVENT_RECONCILIATION_RECORDS"
        const val CALENDAR_EVENT_DIGEST_ALGORITHM = "SHA-256"
        const val DEFAULT_FONT_SCALE_PERCENT = 100
        const val FONT_SCALE_PERCENT_MULTIPLIER = 100
        const val LOG_TAG = "DikcizAutomationService"
        const val MAXIMUM_CALENDAR_EVENT_TEXT_CHARACTERS = 512
        const val MAXIMUM_CALENDAR_EVENT_RECONCILIATION_RECORDS = 256
        const val MAXIMUM_FONT_SCALE_PERCENT = 300
        const val MINIMUM_FONT_SCALE_PERCENT = 50
        const val NO_ACTIONS = 0
        const val NO_CALENDAR_BOOLEAN_VALUE = 0
        const val NO_FILE_EVENT = 0
        const val NO_POWER_SOURCE = 0
        const val PAYLOAD_ACCURACY = "accuracy"
        const val PAYLOAD_ACTION = "action"
        const val PAYLOAD_ALARM_ELAPSED_REALTIME = "alarmElapsedRealtime"
        const val PAYLOAD_ALARM_RECOVERY = "alarmRecovery"
        const val PAYLOAD_CALENDAR_ALL_DAY = "allDay"
        const val PAYLOAD_CALENDAR_AVAILABILITY = "availability"
        const val PAYLOAD_CALENDAR_DESCRIPTION = "description"
        const val PAYLOAD_CALENDAR_END_MILLISECONDS = "endMilliseconds"
        const val PAYLOAD_CALENDAR_EVENT_ID = "eventId"
        const val PAYLOAD_CALENDAR_ID = "calendarId"
        const val PAYLOAD_CALENDAR_LOCATION = "location"
        const val PAYLOAD_CALENDAR_RECURRING = "recurring"
        const val PAYLOAD_CALENDAR_START_MILLISECONDS = "startMilliseconds"
        const val PAYLOAD_CALENDAR_STATUS = "status"
        const val PAYLOAD_CALENDAR_TITLE = "title"
        const val PAYLOAD_CHARGING = "charging"
        const val PAYLOAD_CHANGE = "change"
        const val PAYLOAD_ENABLED = "enabled"
        const val PAYLOAD_FONT_SCALE_PERCENT = "fontScalePercent"
        const val PAYLOAD_IDLE = "idle"
        const val PAYLOAD_LEVEL = "level"
        const val PAYLOAD_METERED = "metered"
        const val PAYLOAD_MODE = "mode"
        const val PAYLOAD_NIGHT = "night"
        const val PAYLOAD_ORIENTATION = "orientation"
        const val PAYLOAD_PACKAGE_NAME = "packageName"
        const val PAYLOAD_SCREEN_ON = "screenOn"
        const val PAYLOAD_STATE = "state"
        const val PAYLOAD_STATUS = "status"
        const val PAYLOAD_TRANSPORTS = "transports"
        const val PAYLOAD_VALIDATED = "validated"
        const val PACKAGE_URI_SCHEME = "package"
        const val REASON_PERMISSION_MISSING = "permission_missing"
        const val REASON_CALENDAR_AUTHORITY_UNSUPPORTED = "calendar_authority_unsupported"
        const val REASON_CALENDAR_AUTHORITY_ROOT = "calendar_authority_root"
        const val REASON_CALENDAR_EVENT_ITEM = "calendar_event_item"
        const val REASON_CALENDAR_EVENTS_COLLECTION = "calendar_events_collection"
        const val REASON_CALENDAR_PATH_UNSUPPORTED = "calendar_path_unsupported"
        const val REASON_CALENDAR_URI_MISSING = "calendar_uri_missing"
        const val REASON_THERMAL_STATUS_UNSUPPORTED = "thermal_status_unsupported"
        const val SOURCE_BATTERY = "battery"
        const val SOURCE_CALENDAR = "calendar"
        const val SOURCE_CONNECTIVITY = "connectivity"
        const val SOURCE_CONTACTS = "contacts"
        const val SOURCE_DEVICE_CONFIGURATION = "device-configuration"
        const val SOURCE_DEVICE_IDLE = "device-idle"
        const val SOURCE_INTERRUPTION_FILTER = "interruption-filter"
        const val SOURCE_NIGHT_MODE = "night-mode"
        const val SOURCE_POWER = "power"
        const val SOURCE_POWER_SAVE = "power-save"
        const val SOURCE_RINGER = "ringer"
        const val SOURCE_SCREEN = "screen"
        const val SOURCE_TIME = "time"
        const val SOURCE_THERMAL = "thermal"
        const val SOURCE_USER = "user"
        const val STATE_CONNECTED = "connected"
        const val STATE_DISCONNECTED = "disconnected"
        const val TRANSPORT_BLUETOOTH = "bluetooth"
        const val TRANSPORT_CELLULAR = "cellular"
        const val TRANSPORT_ETHERNET = "ethernet"
        const val TRANSPORT_VPN = "vpn"
        const val TRANSPORT_WIFI = "wifi"
        const val TRANSPORT_WIFI_AWARE = "wifiAware"
        const val THERMAL_STATUS_CRITICAL = "critical"
        const val THERMAL_STATUS_EMERGENCY = "emergency"
        const val THERMAL_STATUS_LIGHT = "light"
        const val THERMAL_STATUS_MODERATE = "moderate"
        const val THERMAL_STATUS_NONE = "none"
        const val THERMAL_STATUS_SEVERE = "severe"
        const val THERMAL_STATUS_SHUTDOWN = "shutdown"
        const val RINGER_MODE_NORMAL = "normal"
        const val RINGER_MODE_SILENT = "silent"
        const val RINGER_MODE_VIBRATE = "vibrate"
        const val ORIENTATION_LANDSCAPE = "landscape"
        const val ORIENTATION_PORTRAIT = "portrait"
        const val ORIENTATION_UNDEFINED = "undefined"
        const val CONTACTS_CHANGE_CHANGED = "changed"
        const val INTERRUPTION_FILTER_ALL = "all"
        const val INTERRUPTION_FILTER_PRIORITY = "priority"
        const val INTERRUPTION_FILTER_ALARMS = "alarms"
        const val INTERRUPTION_FILTER_NONE = "none"
        const val INTERRUPTION_FILTER_UNKNOWN = "unknown"
        const val UNKNOWN_LEVEL = -1
        const val UNKNOWN_STATUS = -1
    }

    private data class ConnectivityTransport(
        val value: Int,
        val name: String,
    )
}

internal class DikcizAutomationAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_ALARM) {
            return
        }
        runCatching { onAlarm(context) }
    }

    private fun onAlarm(context: Context) {
        val store = HomeConfigStore(context.applicationContext)
        DikcizLogger(LOG_TAG, store.logDirectory).info(EVENT_ALARM_RECEIVED)
        val serviceIntent = Intent(context, DikcizAutomationService::class.java).setAction(ACTION_ALARM)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(serviceIntent)
            } else {
                context.startService(serviceIntent)
            }
        } catch (exception: IllegalStateException) {
            logServiceStartRejected(context, exception)
        } catch (exception: SecurityException) {
            logServiceStartRejected(context, exception)
        }
    }

    private fun logServiceStartRejected(context: Context, exception: Exception) {
        val store = HomeConfigStore(context.applicationContext)
        DikcizLogger(LOG_TAG, store.logDirectory).warn(
            EVENT_ALARM_SERVICE_START_REJECTED,
            mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
        )
    }

    private companion object {
        const val ACTION_ALARM = "org.fossify.home.dikciz.AUTOMATION_ALARM"
        const val EVENT_ALARM_RECEIVED = "automation_alarm_receiver_received"
        const val EVENT_ALARM_SERVICE_START_REJECTED = "automation_alarm_service_start_rejected"
        const val FIELD_ERROR_CLASS = "error_class"
        const val LOG_TAG = "DikcizAutomationAlarm"
    }
}
