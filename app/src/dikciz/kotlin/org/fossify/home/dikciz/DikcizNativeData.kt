package org.fossify.home.dikciz

import android.Manifest
import android.app.AlarmManager
import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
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
    private val androidSdk = DikcizAndroidSdkBridge.get(context, logger)
    private val simSubscriptions = DikcizSimSubscriptions(context, logger)
    private val bluetoothControl = DikcizBluetoothControl(context, logger)
    private val gattControl = DikcizGattControl(context, logger, bluetoothControl::permittedAdapter)
    private val locationServices = DikcizLocationServices(context)
    private val usbControl = DikcizUsbControl(context, logger)
    private val fileManagement = DikcizFileManagement()
    private val notificationControl = DikcizNotificationControl(context)
    private val content = DikcizContentData(context)
    private val sensorReadings = DikcizSensorReadings(context)
    private val mediaCapture = DikcizMediaCapture(context)
    private val cameraVideo = DikcizCameraVideo(context, logger)
    private val speechOutput = DikcizSpeechOutput(context)
    private val speechRecognition = DikcizSpeechRecognition(context)
    private val hardwareControl = DikcizHardwareControl(context)
    private val wifiControl = DikcizWifiControl(context, hardwareControl::wifi)
    private val systemMetrics = DikcizSystemMetrics(context)

    init {
        DikcizShellSessions.attachLogger(logger)
        DikcizMicrophoneStreams.attachLogger(logger)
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
        if (command.type == DikcizJourneys.CONTROL && command.request.optString("action") in setOf("cancel", "checkIn")) {
            DikcizCustomApps.signalCancellation(DikcizCustomApps.SAFETY_ID)
        }
        if (command.type == DikcizCustomAppCommands.EVENT && command.request.optBoolean("interruptRunning") ||
            command.type == DikcizCustomAppCommands.CONTROL && command.request.optString("action") in setOf("disable", "remove")) {
            DikcizCustomApps.signalCancellation(command.request.getString("appId"))
        }
        try {
            val result = when (command.type) {
                in DikcizCustomAppCommands.TYPES -> DikcizCustomApps.execute(context, command.type, command.request, actor = command.actor)
                DikcizPackageCommands.INSTALL_SET -> DikcizApkInstaller(context.applicationContext, logger).installSet(command.request)
                DikcizPackageCommands.CANCEL -> DikcizApkInstaller(context.applicationContext, logger).cancel(command.request)
                in DikcizWifiNetworks.TYPES -> DikcizWifiNetworks.execute(DikcizForegroundActivity.current(context) ?: context, logger, command.type, command.request)
                in DikcizHealthRecords.TYPES -> DikcizHealthRecords.execute(DikcizForegroundActivity.current(context) ?: context, command.type, command.request, command.autoRequestPermissions)
                in DikcizVision.TYPES -> DikcizVision.execute(context, command.type, command.request)
                in DikcizDeviceConnections.TYPES -> DikcizDeviceConnections.execute(DikcizForegroundActivity.current(context) ?: context, logger, command.type, command.request, command.autoRequestPermissions)
                in DikcizJourneys.TYPES -> DikcizJourneys.execute(context, command.type, command.request)
                in DikcizImageStreams.TYPES -> DikcizImageStreams.execute(context, command.type, command.request, command.actor)
                in DikcizSpeechStreams.TYPES -> DikcizSpeechStreams.execute(context, speechRecognition, command.type, command.request)
                in DikcizBackups.TYPES -> DikcizBackups.execute(context, command.type, command.request, command.actor)
                in DikcizAutomationRules.TYPES -> DikcizAutomationRules.execute(context, command.type, command.request, command.actor)
                in DikcizAutomationDebugger.TYPES -> DikcizAutomationDebugger.execute(context, command.type, command.request, command.actor)
                in DikcizOperations.TYPES -> DikcizOperations.execute(command.type, command.request, command.actor)
                DikcizCapabilities.TYPE -> DikcizCapabilities.execute(context, command.actor)
                in DikcizStateSnapshot.TYPES -> DikcizStateSnapshot.execute(context, command.type, command.request, command.actor)
                in DikcizUndoCommands.TYPES -> DikcizUndoCommands.execute(context, command.type, command.request, command.actor)
                in DikcizPresence.TYPES -> DikcizPresence.execute(context, command.type, command.request, command.actor)
                in DikcizPolicy.TYPES -> DikcizPolicy.execute(context, command.type, command.request, command.actor)
                in DikcizBridges.TYPES -> DikcizBridgeCommands.execute(context, command.type, command.request, command.actor)
                in DikcizPrivileged.TYPES -> DikcizPrivilegedCommands.execute(context, command.type, command.request, command.actor)
                in DikcizDataSurface.TYPES -> DikcizDataSurfaceCommands.execute(context, command.type, command.request, command.actor)
                in DikcizPlaybooks.TYPES -> DikcizPlaybookCommands.execute(context, command.type, command.request, command.actor)
                in DikcizLifecycle.TYPES -> DikcizLifecycleCommands.execute(context, command.type, command.request, command.actor)
                in DikcizSearch.TYPES -> DikcizSearch.get(context, logger).execute(command)
                in DikcizAndroidSdkCommands.TYPES -> androidSdk.execute(command)
                DikcizAssistantLibrary.TYPE -> DikcizAssistantLibrary(context).execute(command.request)
                DikcizAssistantLibrary.TYPE_MANAGE -> DikcizAssistantLibrary(context).manage(command.request)
                DikcizAssistantLibrary.TYPE_VALIDATE -> DikcizAssistantLibrary(context).validate(command.request)
                in DikcizMicrophoneStreams.TYPES -> DikcizMicrophoneStreams.execute(context, logger, command.type, command.request)
                in DikcizEventJournal.TYPES -> DikcizEventJournal.execute(context, logger, command.type, command.request, command.actor)
                in DikcizShellSessions.TYPES -> DikcizShellSessions.execute(logger, command.type, command.request)
                in DikcizSpeechModels.TYPES -> DikcizSpeechModels.execute(context, logger, command.type, command.request)
                DikcizWifiControl.TYPE -> wifiControl.scan(command.request)
                DikcizMicrophoneSession.TYPE -> DikcizMicrophoneSession.execute(context, logger, command.request)
                DikcizAudioPlayback.TYPE -> DikcizAudioPlayback.execute(context, logger, command.request)
                DikcizGattControl.TYPE -> gattControl.execute(command.request)
                DikcizBluetoothControl.TYPE_SCAN -> bluetoothControl.scan(command.request)
                DikcizBluetoothControl.TYPE_PAIR -> bluetoothControl.pair(command.request)
                DikcizBluetoothControl.TYPE_EXCHANGE -> bluetoothControl.exchange(command.request)
                in DikcizNfcControl.TYPES -> DikcizNfcControl(DikcizForegroundActivity.current(context) ?: context, logger).execute(command.type, command.request)
                DikcizLocationServices.TYPE_GEOCODE -> locationServices.geocode(command.request)
                DikcizLocationServices.TYPE_GNSS -> locationServices.gnss(command.request)
                DikcizUsbControl.TYPE_ACCESS -> usbControl.requestAccess(command.request)
                DikcizUsbControl.TYPE_TRANSFER -> usbControl.transfer(command.request, command.autoRequestPermissions)
                in DikcizCommandJobs.TYPES -> DikcizCommandJobs.execute(context.applicationContext, logger, command.type, command.request, command.autoRequestPermissions, command.access, command.readOnly, command.actor)
                DikcizFileManagement.TYPE -> fileManagement.execute(command.request)
                DikcizNotificationControl.TYPE -> notificationControl.execute(command.request, command.actor)
                DikcizNativeCommands.TYPE_STATUS -> content.status()
                DikcizNativeCommands.TYPE_QUERY -> content.query(command.request)
                DikcizNativeCommands.TYPE_WRITE -> content.write(command.request, false)
                DikcizNativeCommands.TYPE_BATCH -> content.write(command.request, true)
                DikcizNativeCommands.TYPE_SMS_SEND -> DikcizSmsStatus.send(context, command.request)
                DikcizNativeCommands.TYPE_SMS_STATUS -> DikcizSmsStatus.status(context, command.request)
                DikcizNativeCommands.TYPE_SIM_LIST -> simSubscriptions.read(command.request,
                    command.access?.let { DikcizRemotePolicy.mayReadSimNumbers(it) } != false)
                DikcizNativeCommands.TYPE_CALL -> call(command.request)
                DikcizNativeCommands.TYPE_CLIPBOARD_GET -> clipboard()
                DikcizNativeCommands.TYPE_CLIPBOARD_SET -> {
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Frecency", command.request.getString(DikcizNativeCommands.KEY_TEXT)))
                    JSONObject().put("state", "written")
                }
                in DikcizSensorStreams.TYPES -> DikcizSensorStreams.execute(context, command)
                DikcizNativeCommands.TYPE_SENSOR_READINGS -> sensorReadings.read(command.request)
                DikcizNativeCommands.TYPE_CAMERAS -> mediaCapture.cameras()
                DikcizUssdControl.TYPE -> DikcizUssdControl.execute(context, command.request)
                DikcizCameraVideo.TYPE -> cameraVideo.record(command.request)
                DikcizNativeCommands.TYPE_CAMERA_CAPTURE -> mediaCapture.photo(command.request)
                DikcizNativeCommands.TYPE_MICROPHONE_RECORD -> mediaCapture.microphone(command.request)
                DikcizHardwareControl.TYPE_TORCH -> hardwareControl.torch(command.request)
                DikcizHardwareControl.TYPE_VIBRATION -> hardwareControl.vibration(command.request)
                DikcizHardwareControl.TYPE_SETTINGS -> hardwareControl.settings(command.request)
                DikcizHardwareControl.TYPE_BLUETOOTH -> hardwareControl.bluetooth(command.request)
                DikcizHardwareControl.TYPE_USB -> hardwareControl.usb(command.request)
                DikcizHardwareControl.TYPE_NFC -> hardwareControl.nfc()
                DikcizHardwareControl.TYPE_WIFI -> hardwareControl.wifi(command.request)
                DikcizHardwareControl.TYPE_AUDIO -> hardwareControl.audioDevices(command.request)
                DikcizHardwareControl.TYPE_CAMERA -> hardwareControl.cameraCapabilities(command.request)
                DikcizSpeechOutput.TYPE_VOICES -> speechOutput.voices(command.request)
                DikcizSpeechOutput.TYPE_STOP -> speechOutput.stop()
                DikcizNativeCommands.TYPE_SPEECH_STATUS -> speechRecognition.status()
                DikcizNativeCommands.TYPE_SPEECH_RECOGNIZE -> speechRecognition.recognize(command.request)
                DikcizNativeCommands.TYPE_SPEECH_STOP -> speechRecognition.stop()
                DikcizNativeCommands.TYPE_SYNTHESIZE -> speechOutput.speak(command.request, true)
                DikcizNativeCommands.TYPE_SPEAK -> speechOutput.speak(command.request)
                DikcizNativeCommands.TYPE_CALL_AUDIO -> mediaCapture.callAudio(command.request)
                DikcizNativeCommands.TYPE_LOCATION -> location(command.request)
                DikcizNativeCommands.TYPE_NOTIFICATIONS -> notifications(command.request, command.actor)
                DikcizNativeCommands.TYPE_MEDIA -> media(command.request, command.actor)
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

    @Suppress("DEPRECATION")
    private fun call(request: JSONObject): JSONObject {
        val manager = context.getSystemService(TelecomManager::class.java) ?: DikcizNativeCommands.failure(DikcizNativeCommands.ERROR_UNAVAILABLE, "Telecom service unavailable")
        val action = request.getString("action")
        when (action) {
            "state" -> {
                if (context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
                    DikcizNativeCommands.failure("native_permission_telephony", "Android phone permission is required")
                }
                return JSONObject().put("inCall", manager.isInCall).put("inManagedCall", manager.isInManagedCall)
            }
            "place" -> {
                if (context.checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
                    DikcizNativeCommands.failure("native_permission_telephony", "Android phone permission is required")
                }
                manager.placeCall(Uri.fromParts("tel", DikcizNativeCommands.normalizedRecipient(request.getString(DikcizNativeCommands.KEY_RECIPIENT)), null), Bundle())
                return JSONObject().put("state", "accepted").put("connected", false)
            }
            "answer" -> {
                if (context.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED) {
                    DikcizNativeCommands.failure("native_permission_telephony", "Android phone permission is required")
                }
                manager.acceptRingingCall()
                return JSONObject().put("state", "accepted")
            }
            "end" -> {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                    DikcizNativeCommands.failure("unsupported_android_version", "Ending calls requires Android 9 or newer")
                }
                if (context.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED) {
                    DikcizNativeCommands.failure("native_permission_telephony", "Android phone permission is required")
                }
                return JSONObject().put("state", if (manager.endCall()) "ended" else "not_ended")
            }
            else -> DikcizNativeCommands.invalid()
        }
    }

    private fun clipboard(): JSONObject {
        val manager = context.getSystemService(ClipboardManager::class.java)
        val clip = manager.primaryClip ?: return JSONObject().put("available", false).put("reason", "empty_or_android_restricted")
        val text = if (clip.itemCount > 0) clip.getItemAt(0).text?.toString() else null
        return JSONObject().put("available", text != null).put("text", text?.take(DikcizNativeCommands.MAXIMUM_TEXT) ?: JSONObject.NULL)
            .put("truncated", (text?.length ?: 0) > DikcizNativeCommands.MAXIMUM_TEXT)
    }

    private fun location(request: JSONObject): JSONObject = DikcizLocation.read(context, request, logger)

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

    private fun media(request: JSONObject, actor: DikcizActor?): JSONObject {
        // T7: media sessions are notification-listener surface:
        // second gate, dormant suspension and mediaAllowedApps
        // intersect the media.read grant; track metadata only
        // for full-mode apps.
        DikcizPrivileged.attach(context)
        DikcizPrivileged.requireNotification(actor)
        requireNotificationAccess()
        // Hidden apps leave the media list like every other
        // hidden surface; hidden-mode policy trumps
        // media-allowed inside mediaAllowed.
        val hidden = DikcizHiddenApps.visibleTo(context, actor)
        val controllers = DikcizNotificationAccess.mediaControllers(context)
            .filter {
                it.packageName !in hidden &&
                    DikcizNotificationAccess.mediaAllowed(
                        actor, it.packageName,
                    )
            }
        val items = controllers.sortedBy { it.packageName }.map { controller ->
            DikcizNotificationAccess.mediaProject(actor, controller)
        }
        return DikcizNativeCommands.page(items, request)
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
