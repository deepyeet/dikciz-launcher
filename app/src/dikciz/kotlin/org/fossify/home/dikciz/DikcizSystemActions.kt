package org.fossify.home.dikciz

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.annotation.StringRes
import org.fossify.home.R

/**
 * Android's own screens a Home gesture can open (PL-9.3). The
 * notification shade and quick settings open through the status
 * bar with the right Frecency already declares; recent apps and
 * the lock exist only as accessibility actions.
 */
internal enum class DikcizSystemAction(
    @StringRes val title: Int,
    val global: DikcizAccessibilityGlobalAction,
    val statusBarMethod: String? = null,
    val minimumSdk: Int = Build.VERSION_CODES.BASE,
) {
    Notifications(
        R.string.dikciz_settings_gesture_action_notifications,
        DikcizAccessibilityGlobalAction.Notifications,
        "expandNotificationsPanel",
    ),
    QuickSettings(
        R.string.dikciz_settings_gesture_action_quick_settings,
        DikcizAccessibilityGlobalAction.QuickSettings,
        "expandSettingsPanel",
    ),
    RecentApps(R.string.dikciz_settings_gesture_action_recents, DikcizAccessibilityGlobalAction.Recents),
    LockScreen(
        R.string.dikciz_settings_gesture_action_lock,
        DikcizAccessibilityGlobalAction.LockScreen,
        minimumSdk = Build.VERSION_CODES.P,
    ),
}

internal val DikcizGestureActionKind.systemAction: DikcizSystemAction?
    get() = when (this) {
        DikcizGestureActionKind.Notifications -> DikcizSystemAction.Notifications
        DikcizGestureActionKind.QuickSettings -> DikcizSystemAction.QuickSettings
        DikcizGestureActionKind.RecentApps -> DikcizSystemAction.RecentApps
        DikcizGestureActionKind.LockScreen -> DikcizSystemAction.LockScreen
        else -> null
    }

internal enum class DikcizSystemActionResult { Opened, NeedsAccessibility, NotReady, NeedsNewerAndroid, Refused }

/** Owner-gesture execution only: no automation path calls this. */
internal object DikcizSystemActions {
    private const val TAG = "FrecencyGestures"
    private const val STATUS_BAR_SERVICE = "statusbar"

    fun run(context: Context, action: DikcizSystemAction): DikcizSystemActionResult {
        if (Build.VERSION.SDK_INT < action.minimumSdk) return DikcizSystemActionResult.NeedsNewerAndroid
        if (action.statusBarMethod != null && openThroughStatusBar(context, action.statusBarMethod)) {
            return DikcizSystemActionResult.Opened
        }
        return when (DikcizAccessibilityAutomation.performOwnerGlobalAction(action.global)) {
            true -> DikcizSystemActionResult.Opened
            false -> DikcizSystemActionResult.Refused
            null -> if (DikcizAccessibilityAutomation.isEnabled(context)) {
                DikcizSystemActionResult.NotReady
            } else {
                DikcizSystemActionResult.NeedsAccessibility
            }
        }
    }

    /** The gesture can only work through the accessibility service, and it is off. */
    fun lacksAccessibility(context: Context, action: DikcizSystemAction): Boolean =
        action.statusBarMethod == null && !DikcizAccessibilityAutomation.isEnabled(context)

    @SuppressLint("WrongConstant", "PrivateApi")
    private fun openThroughStatusBar(context: Context, method: String): Boolean {
        val statusBar = context.getSystemService(STATUS_BAR_SERVICE) ?: return false
        return try {
            Class.forName("android.app.StatusBarManager").getMethod(method).invoke(statusBar)
            true
        } catch (exception: ReflectiveOperationException) {
            Log.w(TAG, "status bar $method unavailable: ${exception.javaClass.simpleName}")
            false
        } catch (exception: SecurityException) {
            Log.w(TAG, "status bar $method refused: ${exception.javaClass.simpleName}")
            false
        }
    }
}
