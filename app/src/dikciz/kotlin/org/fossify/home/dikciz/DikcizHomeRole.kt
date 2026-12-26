package org.fossify.home.dikciz

import android.annotation.SuppressLint
import android.app.Activity
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiButton
import org.fossify.home.dikciz.ui.UiButtonKind
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.overlay.UiSheet
import org.fossify.home.dikciz.ui.uiDp

/** Being the Home app: whether, and asking Android for it. */
internal object DikcizHomeRole {
    const val REQUEST_CODE = 7803

    fun isHeld(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roles = context.getSystemService(RoleManager::class.java) ?: return false
            return roles.isRoleHeld(RoleManager.ROLE_HOME)
        }
        val home = context.packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            PackageManager.MATCH_DEFAULT_ONLY,
        )
        return home?.activityInfo?.packageName == context.packageName
    }

    /** Android's own Home app question; before Android 10, or without it, the Home app settings. */
    fun request(activity: Activity): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roles = activity.getSystemService(RoleManager::class.java)
            if (roles?.isRoleAvailable(RoleManager.ROLE_HOME) == true) {
                activity.startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_HOME), REQUEST_CODE)
                return true
            }
        }
        return openSettings(activity)
    }

    fun openSettings(activity: Activity): Boolean = try {
        activity.startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
        true
        // detekt: a phone without this screen is told to the owner by the caller
    } catch (_: ActivityNotFoundException) {
        false
    }
}

/** Why Home shows the Home app card. */
internal enum class DikcizHomeNotice { Reminder, Lost }

/**
 * When Home shows the card again: once, three days after an introduction that ended without the Home role, and once
 * each time the role is lost afterwards. Kept in the introduction's private preferences, so no backup carries it, and
 * an install that never saw the introduction is never tracked.
 */
internal object DikcizHomeReminder {
    const val DELAY_MILLISECONDS = 3L * 24 * 60 * 60 * 1000
    private const val KEY_SINCE = "homeSince"
    private const val KEY_HELD = "homeHeld"
    private const val KEY_REMINDED = "homeReminded"

    /** Replaced in tests. */
    @Volatile
    var now: () -> Long = System::currentTimeMillis

    /** Part of the commit that records the introduction as finished. */
    fun startClock(editor: SharedPreferences.Editor, held: Boolean) {
        editor.putLong(KEY_SINCE, now()).putBoolean(KEY_HELD, held).remove(KEY_REMINDED)
    }

    /** The card to show now, if any. It is recorded as shown before it is drawn, so it cannot come back. */
    // Lint: commit is the point, "once" must survive a kill right after the card appears.
    @SuppressLint("ApplySharedPref")
    fun take(context: Context): DikcizHomeNotice? {
        val preferences = DikcizWalkthroughStore.preferences(context)
        if (!preferences.contains(KEY_SINCE)) return null
        val wasHeld = preferences.getBoolean(KEY_HELD, false)
        if (DikcizHomeRole.isHeld(context)) {
            if (!wasHeld) preferences.edit().putBoolean(KEY_HELD, true).commit()
            return null
        }
        val notice = when {
            wasHeld -> DikcizHomeNotice.Lost
            preferences.getBoolean(KEY_REMINDED, false) -> null
            now() - preferences.getLong(KEY_SINCE, 0) >= DELAY_MILLISECONDS -> DikcizHomeNotice.Reminder
            else -> null
        } ?: return null
        preferences.edit().putBoolean(KEY_HELD, false).putBoolean(KEY_REMINDED, true).commit()
        return notice
    }
}

/** The card over Home, when nothing else is open. It is only offered, never insisted on. */
internal fun DikcizHomeActivity.showHomeAppNoticeIfDue() {
    if (isSafeMode || homeConfiguration == null) return
    val host = overlayHostOrNull() ?: return
    // A loaded Home has its app list; nothing else may be open over it.
    val busy = activeDialog?.isShowing == true || settingsHostHolder?.isOpen == true ||
        host.hasModal || drawerHost.isOpen
    if (busy) return
    val notice = DikcizHomeReminder.take(this) ?: return
    val title = getString(
        when (notice) {
            DikcizHomeNotice.Reminder -> R.string.dikciz_intro_home_title
            DikcizHomeNotice.Lost -> R.string.dikciz_home_lost_title
        },
    )
    val content = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val side = uiDp(UiSize.SCREEN_MARGIN_DP)
        setPadding(side, 0, side, 0)
    }
    content.addView(
        TextView(this).apply {
            text = getString(R.string.dikciz_intro_home_body)
            applyUiType(UiTypeRole.Body, color = UiTheme.current.onSurfaceMuted)
        },
    )
    var entry: org.fossify.home.dikciz.ui.overlay.UiOverlayHost.Entry? = null
    fun verb(label: Int, kind: UiButtonKind, action: () -> Unit) = content.addView(
        UiButton.create(this, getString(label), kind) {
            entry?.let { host.dismiss(it) }
            action()
        },
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = uiDp(UiSize.spacingDp[1]) },
    )
    verb(R.string.dikciz_intro_home_choose, UiButtonKind.Filled) {
        if (!DikcizHomeRole.request(this)) {
            DikcizMessages.show(this, R.string.dikciz_intro_home_no_setting, long = true)
        }
    }
    verb(R.string.dikciz_home_notice_dismiss, UiButtonKind.Text) {}
    entry = UiSheet.show(host = host, title = title, content = content)
}
