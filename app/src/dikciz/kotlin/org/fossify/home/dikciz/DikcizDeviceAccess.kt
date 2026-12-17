package org.fossify.home.dikciz

import android.Manifest
import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.annotation.StringRes
import org.fossify.home.R
import org.json.JSONArray
import org.json.JSONObject

internal enum class DikcizDeviceAccessState(
    val persistedValue: String,
) {
    Granted("granted"),
    NeedsSetup("needsSetup"),
    Unavailable("unavailable"),
    OnDemand("onDemand"),
}

internal enum class DikcizDeviceAccessKind {
    RuntimePermission,
    SystemSettings,
    DeviceAdministration,
    OnDemand,
}

internal enum class DikcizDeviceAccessRequirement(
    val persistedValue: String,
    val kind: DikcizDeviceAccessKind,
    @StringRes val titleResourceID: Int,
) {
    HomeApp(
        "homeApp",
        DikcizDeviceAccessKind.SystemSettings,
        R.string.dikciz_device_access_home_app,
    ),
    SharedStorage(
        "sharedStorage",
        DikcizDeviceAccessKind.SystemSettings,
        R.string.dikciz_device_access_shared_storage,
    ),
    LocationForeground(
        "locationForeground",
        DikcizDeviceAccessKind.RuntimePermission,
        R.string.dikciz_device_access_location_foreground,
    ),
    LocationBackground(
        "locationBackground",
        DikcizDeviceAccessKind.RuntimePermission,
        R.string.dikciz_device_access_location_background,
    ),
    CameraAndMicrophone(
        "cameraAndMicrophone",
        DikcizDeviceAccessKind.RuntimePermission,
        R.string.dikciz_device_access_camera_and_microphone,
    ),
    Contacts(
        "contacts",
        DikcizDeviceAccessKind.RuntimePermission,
        R.string.dikciz_device_access_contacts,
    ),
    Calendar(
        "calendar",
        DikcizDeviceAccessKind.RuntimePermission,
        R.string.dikciz_device_access_calendar,
    ),
    Telephony(
        "telephony",
        DikcizDeviceAccessKind.RuntimePermission,
        R.string.dikciz_device_access_telephony,
    ),
    CallHistory(
        "callHistory",
        DikcizDeviceAccessKind.RuntimePermission,
        R.string.dikciz_device_access_call_history,
    ),
    Sms(
        "sms",
        DikcizDeviceAccessKind.RuntimePermission,
        R.string.dikciz_device_access_sms,
    ),
    Bluetooth(
        "bluetooth",
        DikcizDeviceAccessKind.RuntimePermission,
        R.string.dikciz_device_access_bluetooth,
    ),
    NearbyWifi(
        "nearbyWifi",
        DikcizDeviceAccessKind.RuntimePermission,
        R.string.dikciz_device_access_nearby_wifi,
    ),
    MediaLibrary(
        "mediaLibrary",
        DikcizDeviceAccessKind.RuntimePermission,
        R.string.dikciz_device_access_media_library,
    ),
    Notifications(
        "notifications",
        DikcizDeviceAccessKind.RuntimePermission,
        R.string.dikciz_device_access_notifications,
    ),
    ActivityRecognition(
        "activityRecognition",
        DikcizDeviceAccessKind.RuntimePermission,
        R.string.dikciz_device_access_activity_recognition,
    ),
    ExactAlarms(
        "exactAlarms",
        DikcizDeviceAccessKind.SystemSettings,
        R.string.dikciz_device_access_exact_alarms,
    ),
    Overlay(
        "overlay",
        DikcizDeviceAccessKind.SystemSettings,
        R.string.dikciz_device_access_overlay,
    ),
    SystemSettings(
        "systemSettings",
        DikcizDeviceAccessKind.SystemSettings,
        R.string.dikciz_device_access_system_settings,
    ),
    UsageAccess(
        "usageAccess",
        DikcizDeviceAccessKind.SystemSettings,
        R.string.dikciz_device_access_usage_access,
    ),
    IgnoreBatteryOptimizations(
        "ignoreBatteryOptimizations",
        DikcizDeviceAccessKind.SystemSettings,
        R.string.dikciz_device_access_ignore_battery_optimizations,
    ),
    NotificationListener(
        "notificationListener",
        DikcizDeviceAccessKind.SystemSettings,
        R.string.dikciz_device_access_notification_listener,
    ),
    NotificationPolicy(
        "notificationPolicy",
        DikcizDeviceAccessKind.SystemSettings,
        R.string.dikciz_device_access_notification_policy,
    ),
    Accessibility(
        "accessibility",
        DikcizDeviceAccessKind.SystemSettings,
        R.string.dikciz_device_access_accessibility,
    ),
    DeviceAdministration(
        "deviceAdministration",
        DikcizDeviceAccessKind.DeviceAdministration,
        R.string.dikciz_device_access_device_administration,
    ),
    InstallPackages(
        "installPackages",
        DikcizDeviceAccessKind.SystemSettings,
        R.string.dikciz_device_access_install_packages,
    ),
    RootShell(
        "rootShell",
        DikcizDeviceAccessKind.OnDemand,
        R.string.dikciz_device_access_root_shell,
    ),
    BodySensors(
        "bodySensors",
        DikcizDeviceAccessKind.RuntimePermission,
        R.string.dikciz_automation_grant_heart_rate_sensor,
    ),
    PhoneNumbers(
        "phoneNumbers",
        DikcizDeviceAccessKind.RuntimePermission,
        R.string.dikciz_device_access_phone_numbers,
    ),
}

internal data class DikcizDeviceAccessEntry(
    val requirement: DikcizDeviceAccessRequirement,
    val state: DikcizDeviceAccessState,
    /** Why a requirement is unavailable, when that is known. */
    val reason: String? = null,
)

internal object DikcizDeviceAccess {
    fun entries(context: Context): List<DikcizDeviceAccessEntry> {
        return DikcizDeviceAccessRequirement.entries.map { requirement ->
            entry(context, requirement)
        }
    }

    fun entry(
        context: Context,
        requirement: DikcizDeviceAccessRequirement,
    ): DikcizDeviceAccessEntry {
        val state = state(context, requirement)
        val reason = when {
            state != DikcizDeviceAccessState.Unavailable -> null
            !isSupported(requirement) -> REASON_UNSUPPORTED_ANDROID_VERSION
            else -> REASON_NOT_DECLARED_IN_BUILD
        }
        return DikcizDeviceAccessEntry(requirement, state, reason)
    }

    fun nextSetupRequirement(context: Context): DikcizDeviceAccessRequirement? {
        return entries(context)
            .firstOrNull { entry -> entry.state == DikcizDeviceAccessState.NeedsSetup }
            ?.requirement
    }

    fun runtimePermissions(requirement: DikcizDeviceAccessRequirement): Array<String> {
        return permissions(requirement).toTypedArray()
    }

    fun settingsIntent(
        context: Context,
        requirement: DikcizDeviceAccessRequirement,
    ): Intent? {
        val packageUri = android.net.Uri.parse("package:${context.packageName}")
        return when (requirement) {
            DikcizDeviceAccessRequirement.SharedStorage -> {
                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, packageUri)
            }

            DikcizDeviceAccessRequirement.HomeApp -> Intent(Settings.ACTION_HOME_SETTINGS)
            DikcizDeviceAccessRequirement.InstallPackages -> Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, packageUri)
            DikcizDeviceAccessRequirement.ExactAlarms -> {
                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, packageUri)
            }

            DikcizDeviceAccessRequirement.Overlay -> {
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, packageUri)
            }

            DikcizDeviceAccessRequirement.SystemSettings -> {
                Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, packageUri)
            }

            DikcizDeviceAccessRequirement.UsageAccess -> Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
            DikcizDeviceAccessRequirement.IgnoreBatteryOptimizations -> {
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri)
            }

            DikcizDeviceAccessRequirement.NotificationListener -> {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            }

            DikcizDeviceAccessRequirement.NotificationPolicy -> {
                Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            }

            DikcizDeviceAccessRequirement.Accessibility -> {
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            }

            else -> null
        }
    }

    fun document(context: Context): JSONObject {
        val entries = entries(context)
        val actionableEntries = entries.filter { entry ->
            entry.state != DikcizDeviceAccessState.Unavailable &&
                entry.state != DikcizDeviceAccessState.OnDemand
        }
        val grantedCount = actionableEntries.count { entry ->
            entry.state == DikcizDeviceAccessState.Granted
        }
        return JSONObject()
            .put(KEY_GRANTED_COUNT, grantedCount)
            .put(KEY_REQUIREMENT_COUNT, actionableEntries.size)
            .put(
                KEY_REQUIREMENTS,
                JSONArray().apply {
                    entries.forEach { entry ->
                        put(
                            JSONObject()
                                .put(KEY_ID, entry.requirement.persistedValue)
                                .put(KEY_KIND, entry.requirement.kind.persistedValue)
                                .put(KEY_STATE, entry.state.persistedValue)
                                .apply {
                                    entry.reason?.let { reason -> put(KEY_REASON, reason) }
                                },
                        )
                    }
                },
            )
    }

    fun state(
        context: Context,
        requirement: DikcizDeviceAccessRequirement,
    ): DikcizDeviceAccessState {
        if (requirement == DikcizDeviceAccessRequirement.RootShell) {
            return DikcizDeviceAccessState.OnDemand
        }
        if (!isSupported(requirement)) {
            return DikcizDeviceAccessState.Unavailable
        }
        // Hardened fork: a permission or component this build does not
        // declare can never be granted, so it is unavailable rather than
        // needsSetup. Offering setup for it would send the owner to a
        // settings screen that cannot change anything.
        if (!isDeclaredInBuild(context, requirement)) {
            return DikcizDeviceAccessState.Unavailable
        }
        if (requirement.kind == DikcizDeviceAccessKind.RuntimePermission) {
            return permissionState(context, permissions(requirement))
        }
        // Some platform probes throw SecurityException when the
        // permission they inspect is not declared in this build
        // (canRequestPackageInstalls without
        // REQUEST_INSTALL_PACKAGES after the permission trim).
        // That is "unavailable in this build", never a crash in
        // the grant-full-access flow.
        return try {
            if (hasSpecialAccess(context, requirement)) {
                DikcizDeviceAccessState.Granted
            } else {
                DikcizDeviceAccessState.NeedsSetup
            }
        } catch (_: SecurityException) {
            DikcizDeviceAccessState.Unavailable
        }
    }

    /**
     * Whether this build declares everything [requirement] needs: every
     * manifest permission it checks, plus its service or receiver component
     * where one is required. Read from the installed package, so a flavour
     * that re-adds a declaration reports needsSetup again without code
     * changes here.
     */
    private fun isDeclaredInBuild(
        context: Context,
        requirement: DikcizDeviceAccessRequirement,
    ): Boolean {
        val requiredPermissions = manifestPermissions(requirement)
        val requiredComponents = declaredComponents(requirement)
        if (requiredPermissions.isEmpty() && requiredComponents.isEmpty()) {
            return true
        }
        val packageInfo = declaredPackageInfo(context) ?: return false
        val requestedPermissions = packageInfo.requestedPermissions?.toSet().orEmpty()
        if (!requestedPermissions.containsAll(requiredPermissions)) {
            return false
        }
        val declaredComponentNames = buildSet {
            packageInfo.services?.forEach { service -> add(service.name) }
            packageInfo.receivers?.forEach { receiver -> add(receiver.name) }
        }
        return declaredComponentNames.containsAll(requiredComponents)
    }

    @Volatile
    private var cachedDeclaredPackage: Pair<String, android.content.pm.PackageInfo>? = null

    private fun declaredPackageInfo(context: Context): android.content.pm.PackageInfo? {
        cachedDeclaredPackage?.takeIf { (packageName, _) -> packageName == context.packageName }
            ?.let { (_, packageInfo) -> return packageInfo }
        val packageInfo = try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.GET_PERMISSIONS or
                    PackageManager.GET_SERVICES or
                    PackageManager.GET_RECEIVERS,
            )
        } catch (_: PackageManager.NameNotFoundException) {
            return null
        }
        cachedDeclaredPackage = context.packageName to packageInfo
        return packageInfo
    }

    /** Manifest permissions a requirement depends on, beyond runtime checks. */
    private fun manifestPermissions(
        requirement: DikcizDeviceAccessRequirement,
    ): List<String> {
        if (requirement.kind == DikcizDeviceAccessKind.RuntimePermission) {
            return permissions(requirement)
        }
        return when (requirement) {
            DikcizDeviceAccessRequirement.SharedStorage -> listOf(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Manifest.permission.MANAGE_EXTERNAL_STORAGE
                } else {
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                },
            )

            DikcizDeviceAccessRequirement.ExactAlarms -> {
                listOf(Manifest.permission.SCHEDULE_EXACT_ALARM)
            }

            DikcizDeviceAccessRequirement.Overlay -> {
                listOf(Manifest.permission.SYSTEM_ALERT_WINDOW)
            }

            DikcizDeviceAccessRequirement.SystemSettings -> {
                listOf(Manifest.permission.WRITE_SETTINGS)
            }

            DikcizDeviceAccessRequirement.UsageAccess -> {
                listOf(Manifest.permission.PACKAGE_USAGE_STATS)
            }

            DikcizDeviceAccessRequirement.IgnoreBatteryOptimizations -> {
                listOf(Manifest.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
            }

            DikcizDeviceAccessRequirement.NotificationPolicy -> {
                listOf(Manifest.permission.ACCESS_NOTIFICATION_POLICY)
            }

            DikcizDeviceAccessRequirement.InstallPackages -> {
                listOf(Manifest.permission.REQUEST_INSTALL_PACKAGES)
            }

            else -> emptyList()
        }
    }

    /** Service or receiver classes a requirement cannot work without. */
    private fun declaredComponents(
        requirement: DikcizDeviceAccessRequirement,
    ): List<String> {
        return when (requirement) {
            DikcizDeviceAccessRequirement.NotificationListener -> {
                listOf(DikcizNotificationListenerService::class.java.name)
            }

            DikcizDeviceAccessRequirement.Accessibility -> {
                listOf(DikcizAccessibilityAutomationService::class.java.name)
            }

            DikcizDeviceAccessRequirement.DeviceAdministration -> {
                listOf(DikcizDeviceAdminReceiver::class.java.name)
            }

            else -> emptyList()
        }
    }

    private fun isSupported(requirement: DikcizDeviceAccessRequirement): Boolean {
        return when (requirement) {
            DikcizDeviceAccessRequirement.LocationBackground,
            DikcizDeviceAccessRequirement.ActivityRecognition,
            -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

            DikcizDeviceAccessRequirement.Bluetooth -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            DikcizDeviceAccessRequirement.NearbyWifi,
            DikcizDeviceAccessRequirement.Notifications,
            -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

            DikcizDeviceAccessRequirement.ExactAlarms -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            else -> true
        }
    }

    private fun permissions(requirement: DikcizDeviceAccessRequirement): List<String> {
        return when (requirement) {
            DikcizDeviceAccessRequirement.LocationForeground -> listOf(
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.ACCESS_FINE_LOCATION,
            )

            DikcizDeviceAccessRequirement.LocationBackground -> {
                listOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            }

            DikcizDeviceAccessRequirement.CameraAndMicrophone -> listOf(
                Manifest.permission.CAMERA,
                Manifest.permission.RECORD_AUDIO,
            )

            // T8: read-only restoration. The contacts/calendar
            // requirements now mean the read permission only; no
            // write permission is declared in this build, and
            // enrolment (private, phone-only) is the second gate.
            DikcizDeviceAccessRequirement.Contacts -> listOf(
                Manifest.permission.READ_CONTACTS,
            )

            DikcizDeviceAccessRequirement.Calendar -> listOf(
                Manifest.permission.READ_CALENDAR,
            )

            DikcizDeviceAccessRequirement.PhoneNumbers -> listOf(
                Manifest.permission.READ_PHONE_STATE,
                Manifest.permission.READ_PHONE_NUMBERS,
            )

            DikcizDeviceAccessRequirement.Telephony -> listOf(
                Manifest.permission.READ_PHONE_STATE,
                Manifest.permission.READ_PHONE_NUMBERS,
                Manifest.permission.CALL_PHONE,
                Manifest.permission.ANSWER_PHONE_CALLS,
            )

            DikcizDeviceAccessRequirement.CallHistory -> listOf(
                Manifest.permission.READ_CALL_LOG,
                Manifest.permission.WRITE_CALL_LOG,
            )

            DikcizDeviceAccessRequirement.Sms -> listOf(
                Manifest.permission.READ_SMS,
                Manifest.permission.RECEIVE_SMS,
                Manifest.permission.SEND_SMS,
            )

            DikcizDeviceAccessRequirement.Bluetooth -> listOf(
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_SCAN,
            )

            DikcizDeviceAccessRequirement.NearbyWifi -> {
                listOf(Manifest.permission.NEARBY_WIFI_DEVICES)
            }

            DikcizDeviceAccessRequirement.MediaLibrary -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    listOf(
                        Manifest.permission.READ_MEDIA_AUDIO,
                        Manifest.permission.READ_MEDIA_IMAGES,
                        Manifest.permission.READ_MEDIA_VIDEO,
                    )
                } else {
                    listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
                }
            }

            DikcizDeviceAccessRequirement.Notifications -> {
                listOf(Manifest.permission.POST_NOTIFICATIONS)
            }

            DikcizDeviceAccessRequirement.BodySensors -> listOf(
                if (DikcizAutomationSensorPermission.usesGranularHealthPermissions())
                    DikcizAutomationSensorPermission.HEALTH_READ_HEART_RATE_PERMISSION
                else Manifest.permission.BODY_SENSORS,
            )

            DikcizDeviceAccessRequirement.ActivityRecognition -> {
                listOf(Manifest.permission.ACTIVITY_RECOGNITION)
            }

            else -> emptyList()
        }
    }

    private fun permissionState(
        context: Context,
        permissions: List<String>,
    ): DikcizDeviceAccessState {
        if (permissions.isEmpty()) {
            return DikcizDeviceAccessState.Granted
        }
        val isGranted = permissions.all { permission ->
            context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        }
        return if (isGranted) {
            DikcizDeviceAccessState.Granted
        } else {
            DikcizDeviceAccessState.NeedsSetup
        }
    }

    private fun hasSpecialAccess(
        context: Context,
        requirement: DikcizDeviceAccessRequirement,
    ): Boolean {
        return when (requirement) {
            DikcizDeviceAccessRequirement.HomeApp -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_HOME) == true
                } else {
                    context.packageManager.resolveActivity(
                        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                        PackageManager.MATCH_DEFAULT_ONLY,
                    )?.activityInfo?.packageName == context.packageName
                }
            }
            DikcizDeviceAccessRequirement.InstallPackages -> canRequestPackageInstalls(context)
            DikcizDeviceAccessRequirement.SharedStorage -> hasSharedStorageAccess(context)
            DikcizDeviceAccessRequirement.ExactAlarms -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val alarmManager = context.getSystemService(AlarmManager::class.java)
                    alarmManager?.canScheduleExactAlarms() == true
                } else {
                    true
                }
            }

            DikcizDeviceAccessRequirement.Overlay -> Settings.canDrawOverlays(context)
            DikcizDeviceAccessRequirement.SystemSettings -> Settings.System.canWrite(context)
            DikcizDeviceAccessRequirement.UsageAccess -> hasUsageAccess(context)
            DikcizDeviceAccessRequirement.IgnoreBatteryOptimizations -> {
                val powerManager = context.getSystemService(PowerManager::class.java)
                powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true
            }

            DikcizDeviceAccessRequirement.NotificationListener -> {
                DikcizAutomationStatus.hasNotificationListenerAccess(context)
            }

            DikcizDeviceAccessRequirement.NotificationPolicy -> context.hasNotificationPolicyAccess()
            DikcizDeviceAccessRequirement.Accessibility -> {
                DikcizAccessibilityAutomation.isEnabled(context)
            }
            DikcizDeviceAccessRequirement.DeviceAdministration -> {
                DikcizDeviceAdministration.isActive(context)
            }

            else -> false
        }
    }

    /**
     * Guarded install-source probe, shared with the APK installer:
     * false (unavailable) instead of SecurityException when
     * REQUEST_INSTALL_PACKAGES is not declared in this build.
     */
    fun canRequestPackageInstalls(context: Context): Boolean = try {
        context.packageManager.canRequestPackageInstalls()
    } catch (_: SecurityException) {
        false
    }

    private fun hasSharedStorageAccess(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Environment.isExternalStorageManager()
        }
        return context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun hasUsageAccess(context: Context): Boolean {
        val appOpsManager = context.getSystemService(AppOpsManager::class.java) ?: return false
        return appOpsManager.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName,
        ) == AppOpsManager.MODE_ALLOWED
    }

    private val DikcizDeviceAccessKind.persistedValue: String
        get() = when (this) {
            DikcizDeviceAccessKind.RuntimePermission -> "runtimePermission"
            DikcizDeviceAccessKind.SystemSettings -> "systemSettings"
            DikcizDeviceAccessKind.DeviceAdministration -> "deviceAdministration"
            DikcizDeviceAccessKind.OnDemand -> "onDemand"
        }

    private const val KEY_GRANTED_COUNT = "grantedCount"
    private const val KEY_ID = "id"
    private const val KEY_KIND = "kind"
    private const val KEY_REQUIREMENT_COUNT = "requirementCount"
    private const val KEY_REASON = "reason"
    private const val KEY_REQUIREMENTS = "requirements"
    const val REASON_NOT_DECLARED_IN_BUILD = "not_declared_in_build"
    const val REASON_UNSUPPORTED_ANDROID_VERSION = "unsupported_android_version"
    private const val KEY_STATE = "state"
}
