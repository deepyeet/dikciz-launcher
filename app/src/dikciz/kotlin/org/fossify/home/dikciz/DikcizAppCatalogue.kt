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
    /**
     * For an activity-alias, the flattened target activity;
     * [componentString] itself otherwise. Only the
     * PackageManager load knows it (ResolveInfo), and the
     * union merge uses it to drop alias/target duplicates.
     */
    val targetComponentString: String = componentString,
    /** Original label when [label] is the owner's own name. */
    val originalLabel: String? = null,
    /** ApplicationInfo category; -1 when undeclared. */
    val androidCategory: Int = -1,
) {
    fun targetKey(): AppTargetKey =
        AppTargetKey(componentString, packageName, userSerialNumber)

    /**
     * Serialized target key, cached at construction so
     * per-keystroke search ranking does no key building
     * (review B4). Body property: not part of identity.
     */
    val serializedTargetKey: String =
        if (userSerialNumber ==
            AppTargetKey.PERSONAL_USER_SERIAL
        ) {
            componentString
        } else {
            "$componentString#u$userSerialNumber"
        }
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
                // An empty activity label must not make an
                // installed app invisible (GigSky class):
                // fall back to the application label, then
                // the package name, instead of dropping it.
                val activityLabel = info.label?.toString()
                val label = dikcizCatalogueLabel(
                    activityLabel = activityLabel,
                    applicationLabel = if (
                        activityLabel.isNullOrBlank()
                    ) {
                        runCatching {
                            info.applicationInfo?.loadLabel(
                                context.packageManager,
                            )?.toString()
                        }.getOrNull()
                    } else {
                        null
                    },
                    packageName = component.packageName,
                )
                DikcizLaunchableApp(
                    label = label,
                    component = component,
                    userSerialNumber = serial,
                    androidCategory =
                        info.applicationInfo?.category ?: -1,
                )
            }
        }
        // Union with the personal PackageManager catalogue:
        // LauncherApps and PackageManager disagree on some
        // installed apps (activity-alias and no-DEFAULT
        // shapes), and an app either source can launch
        // must not read as "not installed" in the drawer.
        // The PM load is personal-profile only, so work
        // entries still come solely from LauncherApps with
        // a resolved serial (fail-closed, never aliased).
        val personal = runCatching {
            load(context.packageManager, launcherPackageName)
        }.getOrDefault(emptyList())
        return dikcizMergeCatalogues(applications, personal)
            .distinctBy { it.targetKey().serializedKey() }
            .sortedWith(
                compareBy<DikcizLaunchableApp> { it.label.lowercase() }
                    .thenBy { it.userSerialNumber }
                    .thenBy { it.componentString },
            )
    }

    fun groupMembers(
        context: Context,
        launcherPackageName: String,
        savedComponents: List<String>,
    ): List<DikcizLaunchableApp> {
        // Members are serialized keys (PL-2.6 review):
        // `pkg/cls#u<serial>` resolves the work copy via
        // LauncherApps, never the personal fallback.
        val targets = savedComponents.mapNotNull {
            AppTargetKey.parse(it)
        }
        val personal = targets.filter { !it.isWorkProfile }
        val components = personal.mapNotNull {
            ComponentName.unflattenFromString(it.componentName)
        }
        val applications = components.groupBy { it.packageName }.flatMap { (packageName, members) ->
            load(context.packageManager, launcherPackageName, packageName, members.toSet())
        }.associateBy(DikcizLaunchableApp::component)
        val work = targets.filter { it.isWorkProfile }
        val workByKey = if (work.isEmpty()) {
            emptyMap()
        } else {
            loadAllProfiles(context, launcherPackageName)
                .associateBy { it.serializedTargetKey }
        }
        // A saved component that no longer resolves (app
        // update renamed its launcher activity) must not
        // drop the member while the package is installed:
        // substitute the package's current launchable
        // activity of the same copy, deduped.
        val fallbackByPackage =
            mutableMapOf<String, DikcizLaunchableApp?>()
        val resolved = targets.mapNotNull { target ->
            if (target.isWorkProfile) {
                workByKey[target.serializedKey()]
                    ?: workByKey.values.firstOrNull {
                        it.packageName == target.packageName &&
                            it.userSerialNumber ==
                            target.userSerialNumber
                    }
            } else {
                val component = ComponentName
                    .unflattenFromString(target.componentName)
                component?.let { applications[it] }
                    ?: fallbackByPackage
                        .getOrPut(target.packageName) {
                            load(
                                context.packageManager,
                                launcherPackageName,
                                target.packageName, emptySet(),
                            ).firstOrNull()
                        }
            }
        }
        return resolved.distinctBy { it.serializedTargetKey }
    }

    /**
     * Current launchable component for [packageName], or
     * null when the package has no available MAIN/LAUNCHER
     * activity. Deliberately not
     * `getLaunchIntentForPackage`: that probe applies
     * CATEGORY_DEFAULT semantics on some Android versions,
     * so a MAIN/LAUNCHER activity without DEFAULT (the
     * Lutron/GigSky class) reads as not installed even
     * though `Intent.makeMainActivity` launches it. The
     * MAIN+LAUNCHER query below requires no DEFAULT.
     */
    fun launchComponent(
        packageManager: PackageManager,
        launcherPackageName: String,
        packageName: String,
    ): ComponentName? = load(
        packageManager, launcherPackageName, packageName,
        emptySet(),
    ).firstOrNull()?.component

    /**
     * Resolve a stored component to one that can launch
     * now: itself when available, else the package's
     * current launchable activity (stored-component rot
     * after an app update), else null (genuinely gone).
     */
    fun resolveStoredComponent(
        context: Context,
        launcherPackageName: String,
        component: ComponentName,
    ): ComponentName? {
        val storedAvailable =
            DikcizActivityAvailability.isAvailable(
                context, component,
            )
        val packageLaunch = if (storedAvailable) {
            null
        } else {
            launchComponent(
                context.packageManager, launcherPackageName,
                component.packageName,
            )
        }
        val resolvedKey = dikcizResolveStoredComponentKey(
            storedKey = component.flattenToString(),
            storedAvailable = storedAvailable,
            packageLaunchKey =
                packageLaunch?.flattenToString(),
        ) ?: return null
        return if (resolvedKey ==
            component.flattenToString()
        ) {
            component
        } else {
            packageLaunch
        }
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
                // MATCH_ALL surfaces disabled activities
                // too; listing one only to fail its launch
                // as "not installed" is the mirror-image
                // bug. Non-exported launcher activities
                // stay: LauncherApps can start them.
                // Availability is the manifest fact the
                // tile probe already uses (Lutron fix).
                if (!DikcizActivityAvailability.decide(
                        exists = true,
                        activityEnabled = activityInfo.enabled,
                        applicationEnabled =
                            activityInfo.applicationInfo
                                ?.enabled ?: false,
                        exported = activityInfo.exported,
                        samePackage = activityInfo.packageName ==
                            launcherPackageName,
                        // This query is MAIN+LAUNCHER, so
                        // membership is already established:
                        // exported=false must not hide it.
                        launcherActivity = true,
                    )
                ) {
                    return@mapNotNull null
                }
                val activityLabel = runCatching {
                    resolveInfo.loadLabel(packageManager)
                        .toString()
                }.getOrNull()
                val label = dikcizCatalogueLabel(
                    activityLabel = activityLabel,
                    applicationLabel = if (
                        activityLabel.isNullOrBlank()
                    ) {
                        runCatching {
                            activityInfo.applicationInfo
                                ?.loadLabel(packageManager)
                                ?.toString()
                        }.getOrNull()
                    } else {
                        null
                    },
                    packageName = activityInfo.packageName,
                )
                DikcizLaunchableApp(
                    label = label,
                    component = component,
                    androidCategory =
                        activityInfo.applicationInfo?.category ?: -1,
                    targetComponentString =
                        dikcizAliasTargetComponentString(
                            activityInfo.packageName,
                            activityInfo.targetActivity,
                        ) ?: component.flattenToString(),
                )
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

/**
 * Catalogue label fallback: activity label, then
 * application label, then package name. An installed,
 * launchable app must never vanish from every list
 * because one label resource resolved empty.
 */
internal fun dikcizCatalogueLabel(
    activityLabel: String?,
    applicationLabel: String?,
    packageName: String,
): String = activityLabel?.trim()?.takeIf { it.isNotEmpty() }
    ?: applicationLabel?.trim()?.takeIf { it.isNotEmpty() }
    ?: packageName

/**
 * Flattened target component of an activity-alias, or null
 * when [targetActivity] is absent (not an alias). The
 * manifest value may be relative (".Main" or "Main").
 * Emitted in full ComponentName.flattenToString() form
 * ("pkg/pkg.Main"): flattenToString does NOT shorten a
 * class under the package prefix — that is
 * flattenToShortString() ("pkg/.Main"). Catalogue
 * componentStrings use flattenToString(), so the target
 * must too (D1 correction, 2026-12-23).
 */
internal fun dikcizAliasTargetComponentString(
    packageName: String,
    targetActivity: String?,
): String? {
    val target = targetActivity?.trim()?.takeIf {
        it.isNotEmpty()
    } ?: return null
    val className = when {
        target.startsWith(".") -> packageName + target
        '.' !in target -> "$packageName.$target"
        else -> target
    }
    return "$packageName/$className"
}

/**
 * Canonical component string for dedupe comparisons,
 * following ComponentName.unflattenFromString()
 * semantics: "pkg/.Main" (flattenToShortString form)
 * and "pkg/pkg.Main" (flattenToString form) denote the
 * same component, because unflattening expands a
 * leading-dot class with the package. Canonicalizing
 * both sides of the catalogue merge means a producer
 * switching between the two flattened forms cannot
 * silently inert alias dedupe (the D1 failure shape).
 * A string with no '/' is returned unchanged.
 */
internal fun dikcizCanonicalComponentString(
    componentString: String,
): String {
    val separator = componentString.indexOf('/')
    if (separator < 0) return componentString
    val packageName =
        componentString.substring(0, separator)
    val className =
        componentString.substring(separator + 1)
    return if (className.startsWith(".")) {
        "$packageName/$packageName$className"
    } else {
        componentString
    }
}

/**
 * Union of the LauncherApps catalogue (all profiles) with
 * the personal PackageManager catalogue. LauncherApps
 * entries win per target key (they carry the profile
 * serial); personal entries the other source missed are
 * added. Work-profile entries are never synthesized from
 * the personal load.
 *
 * Alias duplicates: when one source reports an
 * activity-alias and the other its target activity, the
 * keys differ and the drawer would show the app twice.
 * The PackageManager load records each alias's target, so
 * a personal entry is dropped when it is the alias of a
 * LauncherApps personal entry, or the target of an alias
 * LauncherApps reported. Alias+target pairs only
 * PackageManager sees are kept as before the union.
 * Every comparison canonicalizes via
 * [dikcizCanonicalComponentString], so short
 * ("pkg/.Main") and full ("pkg/pkg.Main") flattened
 * forms dedupe against each other either way.
 */
internal fun dikcizMergeCatalogues(
    launcherApps: List<DikcizLaunchableApp>,
    personal: List<DikcizLaunchableApp>,
): List<DikcizLaunchableApp> {
    fun canonicalKey(app: DikcizLaunchableApp): String =
        AppTargetKey(
            dikcizCanonicalComponentString(
                app.componentString,
            ),
            app.packageName,
            app.userSerialNumber,
        ).serializedKey()
    val known = launcherApps.map(::canonicalKey).toSet()
    val launcherPersonalComponents = launcherApps
        .filter {
            it.userSerialNumber ==
                AppTargetKey.PERSONAL_USER_SERIAL
        }
        .map {
            dikcizCanonicalComponentString(it.componentString)
        }.toSet()
    val aliasTargetsInLauncher = personal
        .filter {
            dikcizCanonicalComponentString(
                it.componentString,
            ) in launcherPersonalComponents &&
                dikcizCanonicalComponentString(
                    it.targetComponentString,
                ) != dikcizCanonicalComponentString(
                    it.componentString,
                )
        }
        .map {
            dikcizCanonicalComponentString(
                it.targetComponentString,
            )
        }.toSet()
    return launcherApps + personal.filter { entry ->
        canonicalKey(entry) !in known &&
            dikcizCanonicalComponentString(
                entry.targetComponentString,
            ) !in launcherPersonalComponents &&
            dikcizCanonicalComponentString(
                entry.componentString,
            ) !in aliasTargetsInLauncher
    }
}

/**
 * Stored-component decision, pure for tests: keep the
 * stored component when it is still available, else
 * substitute the package's current launchable component,
 * else unavailable. Package identity never changes, so
 * a tile can never silently retarget to another app.
 */
internal fun dikcizResolveStoredComponentKey(
    storedKey: String,
    storedAvailable: Boolean,
    packageLaunchKey: String?,
): String? = when {
    storedAvailable -> storedKey
    packageLaunchKey != null &&
        dikcizComponentKeyPackage(packageLaunchKey) ==
        dikcizComponentKeyPackage(storedKey) -> packageLaunchKey
    else -> null
}
