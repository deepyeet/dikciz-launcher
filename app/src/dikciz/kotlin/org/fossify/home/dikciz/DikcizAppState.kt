package org.fossify.home.dikciz

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.drawable.Drawable
import android.os.UserManager
import java.util.concurrent.ConcurrentHashMap

/**
 * PL-9.5: why an installed app cannot run now.
 *
 * Paused: Android suspended it (focus mode, a timer, a device policy) or its work profile is switched off. The icon
 * is grey and a tap still starts it, so Android shows its own words about who paused it and how to get it back.
 * Turned off: the owner disabled it in Android; it cannot start, so Frecency says so.
 *
 * Suspension is remembered until a package callback forgets it, because every icon asks.
 */
internal object DikcizAppState {
    private val suspended = ConcurrentHashMap<Pair<String, Long>, Boolean>()

    fun isPaused(context: Context, packageName: String, userSerialNumber: Long): Boolean {
        if (userSerialNumber != AppTargetKey.PERSONAL_USER_SERIAL) {
            val handle = AppShortcutFetcher.resolveUserHandle(context, userSerialNumber) ?: return false
            val users = context.getSystemService(UserManager::class.java)
            if (runCatching { users?.isQuietModeEnabled(handle) }.getOrNull() == true) return true
        }
        return suspended.getOrPut(packageName to userSerialNumber) {
            readSuspended(context, packageName, userSerialNumber)
        }
    }

    private fun readSuspended(context: Context, packageName: String, userSerialNumber: Long): Boolean = runCatching {
        val handle = AppShortcutFetcher.resolveUserHandle(context, userSerialNumber) ?: return false
        val info = context.getSystemService(LauncherApps::class.java)?.getApplicationInfo(packageName, 0, handle)
        info != null && info.flags and ApplicationInfo.FLAG_SUSPENDED != 0
    }.getOrDefault(false)

    /** Installed in the owner's profile but disabled. */
    fun isTurnedOff(context: Context, packageName: String): Boolean = try {
        !context.packageManager.getApplicationInfo(packageName, PackageManager.MATCH_DISABLED_COMPONENTS).enabled
        // detekt: an app Android does not know is not installed, which is a different answer.
    } catch (ignored: PackageManager.NameNotFoundException) {
        false
    }

    /** [icon] without colour, for an app that cannot run now. Only this drawable changes, never a shared bitmap. */
    fun greyed(icon: Drawable): Drawable = icon.apply {
        colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
        alpha = PAUSED_ALPHA
    }

    fun forget(packageName: String) {
        suspended.keys.removeAll { it.first == packageName }
    }

    fun forgetAll() = suspended.clear()

    private const val PAUSED_ALPHA = 150
}
