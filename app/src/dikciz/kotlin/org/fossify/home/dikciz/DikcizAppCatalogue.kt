package org.fossify.home.dikciz

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.os.UserManager

private const val MATCHING_LABEL_ORDER = 0

/**
 * One launchable activity. Icons are deliberately not loaded here: decoding
 * every app's icon on each catalogue load was a home-return cost. Display
 * sites resolve icons through [DikcizAppIconCache] at their own size.
 */
internal data class DikcizLaunchableApp(
    val label: String,
    val component: ComponentName,
    // Explicit so pure logic/tests never call Android methods
    // on ComponentName (not mocked in unit tests).
    val packageName: String = component.packageName,
    val componentString: String = component.flattenToString(),
    /** Canonical profile serial: 0 = personal (bare key). */
    val userSerialNumber: Long = AppTargetKey.PERSONAL_USER_SERIAL,
) {
    fun targetKey(): AppTargetKey =
        AppTargetKey(componentString, packageName, userSerialNumber)
}

internal object DikcizAppCatalogue {
    fun load(
        packageManager: PackageManager,
        launcherPackageName: String,
    ): List<DikcizLaunchableApp> = load(packageManager, launcherPackageName, null, emptySet())

    /**
     * P2.2 work-profile catalogue: every profile's launchable
     * activities via LauncherApps, personal serial canonicalized
     * to 0 so personal keys stay bare. Falls back to the personal
     * PackageManager load when LauncherApps is unavailable.
     */
    fun loadAllProfiles(
        context: Context,
        launcherPackageName: String,
    ): List<DikcizLaunchableApp> {
        val launcherApps = context.getSystemService(LauncherApps::class.java)
        val userManager = context.getSystemService(UserManager::class.java)
        if (launcherApps == null || userManager == null) {
            return load(context.packageManager, launcherPackageName)
        }
        val profiles = runCatching { userManager.userProfiles }
            .getOrDefault(emptyList())
        if (profiles.isEmpty()) {
            return load(context.packageManager, launcherPackageName)
        }
        val applications = profiles.flatMap { profile ->
            // N6: unresolved profile is skipped, never aliased
            // to the personal copy.
            val serial = AppShortcutFetcher.canonicalSerialFor(
                context, profile,
            ) ?: return@flatMap emptyList()
            runCatching {
                launcherApps.getActivityList(null, profile)
            }.getOrDefault(emptyList()).mapNotNull { info ->
                val component = info.componentName ?: return@mapNotNull null
                if (component.packageName == launcherPackageName) {
                    return@mapNotNull null
                }
                val label = info.label?.toString()?.trim().orEmpty()
                if (label.isEmpty()) return@mapNotNull null
                DikcizLaunchableApp(
                    label = label,
                    component = component,
                    userSerialNumber = serial,
                )
            }
        }
        if (applications.isEmpty()) {
            return load(context.packageManager, launcherPackageName)
        }
        return applications
            .distinctBy { it.targetKey().serializedKey() }
            .sortedWith(
                compareBy<DikcizLaunchableApp> { it.label.lowercase() }
                    .thenBy { it.userSerialNumber }
                    .thenBy { it.componentString },
            )
    }

    fun groupMembers(
        packageManager: PackageManager,
        launcherPackageName: String,
        savedComponents: List<String>,
    ): List<DikcizLaunchableApp> {
        val components = savedComponents.mapNotNull(ComponentName::unflattenFromString)
        val applications = components.groupBy { it.packageName }.flatMap { (packageName, members) ->
            load(packageManager, launcherPackageName, packageName, members.toSet())
        }.associateBy(DikcizLaunchableApp::component)
        return components.mapNotNull(applications::get)
    }

    private fun load(
        packageManager: PackageManager,
        launcherPackageName: String,
        packageFilter: String?,
        components: Set<ComponentName>,
    ): List<DikcizLaunchableApp> {
        val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            if (packageFilter != null) setPackage(packageFilter)
        }
        return packageManager.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
            .asSequence()
            .mapNotNull { resolveInfo ->
                val activityInfo = resolveInfo.activityInfo ?: return@mapNotNull null
                if (activityInfo.packageName == launcherPackageName) {
                    return@mapNotNull null
                }
                val component = ComponentName(activityInfo.packageName, activityInfo.name)
                if (components.isNotEmpty() && component !in components) {
                    return@mapNotNull null
                }
                val label = resolveInfo.loadLabel(packageManager).toString().trim()
                if (label.isEmpty()) {
                    return@mapNotNull null
                }
                DikcizLaunchableApp(label = label, component = component)
            }
            .distinctBy { it.component.flattenToString() }
            .sortedWith(
                Comparator { first, second ->
                    val labelOrder = first.label.compareTo(second.label, ignoreCase = true)
                    if (labelOrder != MATCHING_LABEL_ORDER) {
                        labelOrder
                    } else {
                        first.component.flattenToString().compareTo(second.component.flattenToString())
                    }
                }
            )
            .toList()
    }

    fun find(
        packageManager: PackageManager,
        launcherPackageName: String,
        component: ComponentName,
    ): DikcizLaunchableApp? {
        return load(packageManager, launcherPackageName).firstOrNull { it.component == component }
    }

    fun matchesQuery(query: String, vararg values: String): Boolean {
        val normalizedQuery = query.trim()
        if (normalizedQuery.isEmpty()) {
            return true
        }
        return values.any { value -> value.contains(normalizedQuery, ignoreCase = true) }
    }
}
