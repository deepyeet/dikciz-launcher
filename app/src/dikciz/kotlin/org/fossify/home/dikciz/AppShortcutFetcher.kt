package org.fossify.home.dikciz

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Process
import android.os.UserHandle
import android.os.UserManager

/**
 * P2.2 per-profile shortcut fetch/launch. Every call resolves the
 * exact [UserHandle] for the target's serial — the old hardcoded
 * `Process.myUserHandle()` silently fetched/launched the personal
 * copy of a work app. Non-default-launcher (no shortcut-host
 * permission) and stale-profile failures return empty/false: the
 * popup simply hides its shortcuts section, never crashes/toasts.
 */
internal object AppShortcutFetcher {

    /** Exact handle for [target]; personal serial = this process. */
    fun userHandleFor(context: Context, target: AppTargetKey): UserHandle? =
        resolveUserHandle(context, target.userSerialNumber)

    /**
     * N7 serial-only handle resolution (no fabricated component):
     * personal serial = this process, negative = unresolved.
     */
    fun resolveUserHandle(
        context: Context,
        userSerialNumber: Long,
    ): UserHandle? {
        if (userSerialNumber == AppTargetKey.PERSONAL_USER_SERIAL) {
            return Process.myUserHandle()
        }
        if (userSerialNumber < AppTargetKey.PERSONAL_USER_SERIAL) {
            return null
        }
        val userManager = context.getSystemService(UserManager::class.java)
            ?: return null
        return runCatching {
            userManager.getUserForSerialNumber(userSerialNumber)
        }.getOrNull()
    }

    /**
     * Canonical serial for a real profile handle (personal = 0).
     * N6 fail-closed: a non-personal handle whose serial cannot
     * be resolved returns null, never the personal serial.
     */
    fun canonicalSerialFor(context: Context, handle: UserHandle): Long? {
        if (handle == Process.myUserHandle()) {
            return AppTargetKey.PERSONAL_USER_SERIAL
        }
        val userManager = context.getSystemService(UserManager::class.java)
            ?: return null
        val personal = runCatching {
            userManager.getSerialNumberForUser(Process.myUserHandle())
        }.getOrNull()
        val actual = runCatching {
            userManager.getSerialNumberForUser(handle)
        }.getOrNull()
        return AppTargetKey.canonicalSerialOrNull(actual, personal)
    }

    fun fetch(context: Context, target: AppTargetKey): List<AppShortcutItem> {
        val launcherApps = context.getSystemService(LauncherApps::class.java)
            ?: return emptyList()
        if (!runCatching { launcherApps.hasShortcutHostPermission() }
                .getOrDefault(false)
        ) {
            return emptyList()
        }
        val handle = userHandleFor(context, target) ?: return emptyList()
        val query = LauncherApps.ShortcutQuery()
            .setPackage(target.packageName)
            .setQueryFlags(
                LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                    LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                    LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED,
            )
        // SecurityException (not default launcher) / IllegalState
        // (profile gone) both mean "no shortcuts section".
        val shortcuts = runCatching {
            launcherApps.getShortcuts(query, handle).orEmpty()
        }.getOrDefault(emptyList())
        return AppActionMenuBuilder.normalizeShortcuts(
            shortcuts.filter { it.isEnabled }.map { shortcut ->
                AppShortcutItem(
                    id = shortcut.id,
                    shortLabel = shortcut.shortLabel?.toString()
                        ?.take(MAX_LABEL).orEmpty(),
                    longLabel = shortcut.longLabel?.toString()
                        ?.take(MAX_LABEL),
                    packageName = shortcut.`package`,
                    userSerialNumber = target.userSerialNumber,
                    rank = shortcut.rank,
                    isManifest = shortcut.isDeclaredInManifest,
                    isPinned = shortcut.isPinned,
                )
            },
        )
    }

    fun launchShortcut(
        context: Context,
        item: AppShortcutItem,
        sourceBounds: Rect?,
    ): Boolean {
        val launcherApps = context.getSystemService(LauncherApps::class.java)
            ?: return false
        val handle = resolveUserHandle(
            context, item.userSerialNumber,
        ) ?: return false
        return runCatching {
            launcherApps.startShortcut(
                item.packageName, item.id, sourceBounds ?: DikcizOpeningOrigin.bounds,
                DikcizOpeningOrigin.options, handle,
            )
            true
        }.getOrDefault(false)
    }

    fun launchApp(
        context: Context,
        target: AppTargetKey,
        sourceBounds: Rect?,
    ): Boolean {
        val launcherApps = context.getSystemService(LauncherApps::class.java)
            ?: return false
        val component = ComponentName.unflattenFromString(
            target.componentName,
        ) ?: return false
        val handle = userHandleFor(context, target) ?: return false
        return runCatching {
            launcherApps.startMainActivity(
                component, handle, sourceBounds ?: DikcizOpeningOrigin.bounds, DikcizOpeningOrigin.options,
            )
            true
        }.getOrDefault(false)
    }

    /** Work-profile badged icon; personal icon passes through. */
    fun badgedIcon(
        context: Context,
        target: AppTargetKey,
        icon: Drawable?,
    ): Drawable? {
        if (icon == null || !target.isWorkProfile) return icon
        val handle = userHandleFor(context, target) ?: return icon
        return runCatching {
            context.packageManager.getUserBadgedIcon(icon, handle)
        }.getOrDefault(icon)
    }

    /**
     * Shortcut icons for the hold menu (PL-2.3). Call off
     * the main thread; failures simply leave the quiet
     * placeholder in the row.
     */
    fun shortcutIcons(
        context: Context,
        target: AppTargetKey,
        shortcuts: List<AppShortcutItem>,
        sizePx: Int,
    ): Map<String, Drawable> {
        val launcherApps = context.getSystemService(
            LauncherApps::class.java,
        ) ?: return emptyMap()
        if (!runCatching { launcherApps.hasShortcutHostPermission() }
                .getOrDefault(false)
        ) {
            return emptyMap()
        }
        val handle = userHandleFor(context, target)
            ?: return emptyMap()
        val query = LauncherApps.ShortcutQuery()
            .setPackage(target.packageName)
            .setQueryFlags(
                LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                    LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                    LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED,
            )
        val infos = runCatching {
            launcherApps.getShortcuts(query, handle).orEmpty()
        }.getOrDefault(emptyList())
            .associateBy { it.id }
        val density = context.resources.displayMetrics.densityDpi
        return shortcuts.mapNotNull { shortcut ->
            val info = infos[shortcut.id] ?: return@mapNotNull null
            val icon = runCatching {
                launcherApps.getShortcutIconDrawable(
                    info,
                    density,
                )
            }.getOrNull() ?: return@mapNotNull null
            icon.setBounds(0, 0, sizePx, sizePx)
            shortcut.id to icon
        }.toMap()
    }

    private const val MAX_LABEL = 80
}
