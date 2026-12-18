package org.fossify.home.dikciz

import android.Manifest
import android.app.AlarmManager
import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.telecom.TelecomManager
import org.json.JSONObject

internal class DikcizNativeData(
    private val context: Context,
    private val logger: DikcizLogger,
) {
    private val fileManagement = DikcizFileManagement()
    private val notificationControl = DikcizNotificationControl(context)
    private val content = DikcizContentData(context)
    private val systemMetrics = DikcizSystemMetrics(context)

    init {
        DikcizShellSessions.attachLogger(logger)
    }

    fun execute(command: DikcizAutomationCommand): JSONObject {
        // Validate before any committing policy check, so a
        // malformed request never spends a rate slot or approval.
        DikcizNativeCommands.validate(command.type, command.request, true)
        if (command.readOnly && command.type !in DikcizNativeCommands.READ_ONLY_TYPES) DikcizNativeCommands.failure("native_read_only", "Read-only execution cannot mutate the phone")
        // Defense in depth: direct native dispatch (custom apps, owner UI)
        // re-runs the pipeline; control-plane callers already passed it
        // under this dispatch's server execution identity, so the
        // claim is recognised.
        command.actor?.let {
            DikcizActorPipeline.requireCommand(
                it, command.type, command.request,
                executionId = command.executionId,
            )
        }
        if (command.type == DikcizNativeCommands.TYPE_BATCH) {
            // N1: every inner operation is checked as its own cell at
            // execution time under the originating actor, each with
            // its own execution identity derived from the outer call.
            val operations = command.request.optJSONArray("operations")
            if (operations != null && command.actor != null) {
                for (index in 0 until operations.length()) {
                    DikcizActorPipeline.requireCommand(
                        command.actor,
                        DikcizNativeCommands.TYPE_WRITE,
                        operations.getJSONObject(index),
                        executionId = "${command.executionId}:batch:$index",
                    )
                }
            }
        }
        try {
            val result = when (command.type) {
                in DikcizBackups.TYPES -> DikcizBackups.execute(context, command.type, command.request, command.actor)
                in DikcizAutomationDebugger.TYPES -> DikcizAutomationDebugger.execute(context, command.type, command.request, command.actor)
                in DikcizOperations.TYPES -> DikcizOperations.execute(command.type, command.request, command.actor)
                DikcizCapabilities.TYPE -> DikcizCapabilities.execute(context, command.actor)
                in DikcizStateSnapshot.TYPES -> DikcizStateSnapshot.execute(context, command.type, command.request, command.actor)
                in DikcizUndoCommands.TYPES -> DikcizUndoCommands.execute(context, command.type, command.request, command.actor)
                in DikcizPolicy.TYPES -> DikcizPolicy.execute(context, command.type, command.request, command.actor)
                in DikcizBridges.TYPES -> DikcizBridgeCommands.execute(context, command.type, command.request, command.actor)
                in DikcizPrivileged.TYPES -> DikcizPrivilegedCommands.execute(context, command.type, command.request, command.actor)
                in DikcizDataSurface.TYPES -> DikcizDataSurfaceCommands.execute(context, command.type, command.request, command.actor)
                DikcizAppArchive.TYPE -> DikcizAppArchive.execute(context, command.request, command.actor)
                in DikcizLifecycle.TYPES -> DikcizLifecycleCommands.execute(context, command.type, command.request, command.actor)
                in DikcizSearch.TYPES -> DikcizSearch.get(context, logger).execute(command)
                DikcizAssistantLibrary.TYPE -> DikcizAssistantLibrary(context).execute(command.request)
                DikcizAssistantLibrary.TYPE_MANAGE -> DikcizAssistantLibrary(context).manage(command.request)
                DikcizAssistantLibrary.TYPE_VALIDATE -> DikcizAssistantLibrary(context).validate(command.request)
                in DikcizEventJournal.TYPES -> DikcizEventJournal.execute(context, logger, command.type, command.request, command.actor)
                in DikcizShellSessions.TYPES -> DikcizShellSessions.execute(logger, command.type, command.request)
                in DikcizCommandJobs.TYPES -> DikcizCommandJobs.execute(context.applicationContext, logger, command.type, command.request, command.autoRequestPermissions, command.access, command.readOnly, command.actor)
                DikcizFileManagement.TYPE -> fileManagement.execute(command.request)
                DikcizNotificationControl.TYPE -> notificationControl.execute(command.request, command.actor)
                DikcizNativeCommands.TYPE_STATUS -> content.status()
                DikcizNativeCommands.TYPE_QUERY -> content.query(command.request)
                DikcizNativeCommands.TYPE_WRITE -> content.write(command.request, false)
                DikcizNativeCommands.TYPE_BATCH -> content.write(command.request, true)
                DikcizNativeCommands.TYPE_NOTIFICATIONS -> notifications(command.request, command.actor)
                DikcizNativeCommands.TYPE_DEVICE_STATE -> deviceState()
                DikcizNativeCommands.TYPE_APP_ICON -> DikcizAppIcon.read(context, command.request)
                DikcizIntentCatalogue.TYPE -> DikcizIntentCatalogue.execute(context, command.request)
                DikcizAgentCards.TYPE_POST, DikcizAgentCards.TYPE_LIST,
                DikcizAgentCards.TYPE_MANAGE, DikcizAgentCards.TYPE_POLICY ->
                    DikcizAgentCards.execute(context, command.type, command.request, command.actor)
                else -> DikcizNativeCommands.invalid()
            }
            val fields = mapOf("command_type" to command.type)
            if (command.type in DikcizNativeCommands.READ_ONLY_TYPES) {
                logger.debug("native_command_completed", fields)
            } else {
                logger.info("native_command_completed", fields)
            }
            return result
        } catch (exception: DikcizAutomationRequestException) {
            throw exception
        } catch (exception: SecurityException) {
            logger.warn("native_access_denied", mapOf("command_type" to command.type, "error_class" to exception.javaClass.simpleName))
            throw DikcizAutomationRequestException("native_access_denied", "Android denied this native operation; permissions, app roles or foreground restrictions may apply").apply { initCause(exception) }
        } catch (exception: Exception) {
            logger.error("native_command_failed", mapOf("command_type" to command.type, "error_class" to exception.javaClass.simpleName))
            throw DikcizAutomationRequestException(DikcizNativeCommands.ERROR_FAILED, "Android native operation failed; no success is confirmed").apply { initCause(exception) }
        }
    }



    private fun notifications(request: JSONObject, actor: DikcizActor?): JSONObject {
        // T7 second gate + dormant suspension + per-app policy
        // (design §8.3): metadata-only by default, full only for
        // owner-opted apps, hidden apps leave the list.
        DikcizPrivileged.attach(context)
        DikcizPrivileged.requireNotification(actor)
        requireNotificationAccess()
        val all = DikcizNotificationListenerService.currentNotifications()
            ?: DikcizNativeCommands.failure("notification_listener_unavailable", "Android notification listener is not connected")
        // Hidden apps' notifications (package, title, text, action
        // tokens) leave the list for actors without hidden
        // authority, like every other hidden surface. Page counts
        // therefore describe visible notifications only.
        val hidden = DikcizHiddenApps.visibleTo(context, actor)
        val notifications = all.filter {
            it.packageName !in hidden &&
                DikcizNotificationAccess.visible(actor, it)
        }
        return DikcizNativeCommands.page(notifications.sortedBy { it.key }, request) { notification ->
            DikcizNotificationAccess.project(actor, notification)
        }
    }


    private fun requireNotificationAccess() {
        if (!DikcizAutomationStatus.hasNotificationListenerAccess(context)) {
            DikcizNativeCommands.failure("native_permission_notificationListener", "Enable Android notification-listener access")
        }
    }

    private fun deviceState(): JSONObject {
        val power = context.getSystemService(PowerManager::class.java)
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val audio = context.getSystemService(AudioManager::class.java)
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val network = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
        return JSONObject().put("nextAlarmAtMilliseconds", context.getSystemService(AlarmManager::class.java)?.nextAlarmClock?.triggerTime ?: JSONObject.NULL)
            .put("system", systemMetrics.read()).put("screenInteractive", power.isInteractive).put("keyguardLocked", keyguard.isKeyguardLocked)
            .put("deviceLocked", keyguard.isDeviceLocked).put("powerSaveMode", power.isPowerSaveMode)
            .put("batteryLevel", battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: JSONObject.NULL)
            .put("batteryScale", battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: JSONObject.NULL)
            .put("batteryTemperatureTenthsCelsius", battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: JSONObject.NULL)
            .put("batteryVoltageMillivolts", battery?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1) ?: JSONObject.NULL)
            .put("chargingSource", battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: JSONObject.NULL)
            .put("ringerMode", audio.ringerMode).put("mediaVolume", audio.getStreamVolume(AudioManager.STREAM_MUSIC))
            .put("mediaVolumeMaximum", audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
            .put("networkAvailable", network != null).put("internetValidated", network?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ?: false)
            .put("wifi", network?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ?: false)
            .put("cellular", network?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ?: false)
            .put("vpn", network?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ?: false)
    }

}
