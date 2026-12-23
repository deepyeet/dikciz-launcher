package org.fossify.home.dikciz

// Home-return reset, package-event invalidation and explicit
// component launch extracted from DikcizHomeActivity
// (home-return bug bundle): the activity stays under its
// decomposition line ceiling. Bodies verbatim, receiver is
// the Activity.

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.widget.Toast
import org.fossify.home.R
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.NO_PACKAGE_FLAGS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_EXPLICIT_APP_LAUNCH_FAILED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_EXPLICIT_APP_LAUNCH_REJECTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_EXPLICIT_APP_LAUNCH_STARTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_STORAGE_SETTINGS_LAUNCH_FAILED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_STORAGE_SETTINGS_OPENED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_ACTION
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_COMPONENT_PACKAGE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_ERROR_CLASS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_ERROR_SUMMARY
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_REASON
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.REASON_ACTIVITY_UNAVAILABLE

/**
 * Synchronously drop [packageName] from every displayed
 * surface and ranking cache, before the async dock scan
 * refills the row. Drawer query, categories query and
 * page selection are untouched: this is invalidation,
 * not a home return.
 */
internal fun DikcizHomeActivity.pruneDisplayedPackage(packageName: String) {
    lastFrecencyScores = lastFrecencyScores - packageName
    lastFrecencyPins = lastFrecencyPins - packageName
    lastContextByPackage =
        lastContextByPackage - packageName
    DikcizDisplayedOrderState.publishScores(
        lastFrecencyScores, lastFrecencyPins,
    )
    DikcizFrequentOrderCache.invalidatePackage(packageName)
    DikcizDockRowState.invalidatePackage(packageName)
    runCatching {
        dockExecutor.execute {
            DikcizDockRowState.persist(applicationContext)
        }
    }
    displayedCategoryOrder.keys.toList().forEach { key ->
        displayedCategoryOrder[key] =
            displayedCategoryOrder[key].orEmpty()
                .withoutPackage(packageName) { it }
    }
    pendingDockRefresh = pendingDockRefresh?.let { pending ->
        pending.copy(
            entries = pending.entries.withoutPackage(
                packageName,
            ) { dikcizComponentKeyPackage(it.key) },
            suggestionEntries = pending.suggestionEntries
                .withoutPackage(packageName) {
                    dikcizComponentKeyPackage(it.key)
                },
            scores = pending.scores - packageName,
            pins = pending.pins - packageName,
        )
    }
    if (dockViewInitialized()) {
        val kept = dockView.entries.withoutPackage(
            packageName,
        ) { dikcizComponentKeyPackage(it.key) }
        if (kept.size != dockView.entries.size) {
            dockView.setEntries(
                kept.mapIndexed { index, entry ->
                    entry.copy(
                        semanticID =
                            dikcizDockSemanticID(index),
                    )
                },
            )
            registerDockAutomationViews()
        }
    }
    lastSuggestionEntries = lastSuggestionEntries
        .withoutPackage(packageName) {
            dikcizComponentKeyPackage(it.key)
        }
    bindSuggestionsWidgets()
    bindCategoriesWidgets(adoptNewOrder = true)
    if (appDrawerInitialized() && appDrawer.isOpen) {
        appDrawer.removePackage(packageName)
        registerAppDrawerAutomationViews()
    }
}

internal fun DikcizHomeActivity.allHtmlWidgetViews():
    List<DikcizHtmlWidgetView> {
    if (!widgetContainerInitialized()) return emptyList()
    val canvases = cachedPageCanvases.values.toSet() +
        widgetContainer
    return canvases.flatMap { canvas ->
        canvas.collectHtmlWidgetViews()
    }.distinct()
}

internal fun DikcizHomeActivity.notifyHtmlWidgetsPackageChange() {
    allHtmlWidgetViews().forEach { widgetView ->
        widgetView.notifyPackageChange()
    }
}

/**
 * Home-return reset (owner backlog 2026-12-22): the
 * app list/drawer hides and resets, the Frequent
 * widget search clears, categories search/expansion
 * resets. Runs on every start (return from another
 * app, recents, settings, uninstall dialog) and on a
 * Home intent while already home, before the first
 * frame and before any explicitly requested surface
 * (drawer shortcut extra) opens fresh. Cold start is
 * a no-op: nothing is open yet.
 */
internal fun DikcizHomeActivity.resetSurfacesForHomeReturn() {
    if (appDrawerInitialized() && appDrawer.isOpen) {
        closeAppDrawer()
    } else if (appDrawerInitialized()) {
        appDrawer.clearSearch()
    }
    categoriesWidgetViews.values.forEach { view ->
        view.resetSearchAndCollapse()
    }
    allHtmlWidgetViews().forEach { widgetView ->
        widgetView.notifyHomeReturn()
    }
}

internal fun DikcizHomeActivity.onProfilePackageEvent(
    packageName: String,
    user: android.os.UserHandle,
    removed: Boolean,
) {
    if (user == android.os.Process.myUserHandle()) return
    val serial = AppShortcutFetcher.canonicalSerialFor(
        this, user,
    )
    appIconCache.evictPackage(packageName)
    synchronized(appCatalogueLock) {
        appCatalogueGeneration += 1
        cachedLaunchableApps = null
        cachedAppGroupMembers.clear()
    }
    if (removed && serial != null &&
        appDrawerInitialized() && appDrawer.isOpen
    ) {
        appDrawer.removePackage(packageName, serial)
        registerAppDrawerAutomationViews()
    }
    prewarmCatalogue()
    bindCategoriesWidgets(adoptNewOrder = true)
    refreshDock(userInitiated = true)
    notifyHtmlWidgetsPackageChange()
}

internal fun DikcizHomeActivity.applicationLabel(packageName: String): String? =
    try {
        packageManager.getApplicationLabel(
            packageManager.getApplicationInfo(
                packageName, NO_PACKAGE_FLAGS,
            ),
        ).toString().trim().ifEmpty { null }
        // detekt: label lookup is best-effort; caller falls
        // back to the package name.
    } catch (ignored: RuntimeException) {
        null
    }

internal fun DikcizHomeActivity.activityLabel(component: ComponentName): String? {
    return try {
        packageManager.getActivityInfo(component, NO_PACKAGE_FLAGS)
            .loadLabel(packageManager)
            .toString()
            .trim()
            .ifEmpty { null }
    } catch (ignored: android.content.pm.PackageManager.NameNotFoundException) {
        null
    }
}

internal fun DikcizHomeActivity.launchExplicitComponent(
    storedComponent: ComponentName,
    source: DikcizLaunchSource = DikcizLaunchSource.Home,
    rankShown: Int = -1,
): Boolean {
    // Resolve stored-component rot first: an update
    // that renamed the launcher activity must not
    // read as "not installed" while the package is
    // present with a launchable activity.
    val component = DikcizAppCatalogue
        .resolveStoredComponent(
            this, packageName, storedComponent,
        )
    if (component == null) {
        dikcizLogger.warn(
            EVENT_EXPLICIT_APP_LAUNCH_REJECTED,
            mapOf(
                FIELD_REASON to REASON_ACTIVITY_UNAVAILABLE,
                FIELD_COMPONENT_PACKAGE to
                    storedComponent.packageName,
            ),
        )
        Toast.makeText(this, R.string.dikciz_unavailable_app, Toast.LENGTH_SHORT).show()
        return false
    }
    try {
        startTrackedActivity(
            DikcizActivityLaunches.appIntent(component),
        )
        DikcizChangeFeed.appLaunched(
            this, component.flattenToString(),
            DikcizActorContext.current()?.effective?.label ?: "ownerUi:home",
        )
        recordLaunchEvent(
            component.packageName, source,
            rankShown = rankShown,
        )
        dikcizLogger.info(
            EVENT_EXPLICIT_APP_LAUNCH_STARTED,
            mapOf(
                FIELD_ACTION to DikcizAppActionType.Launch.persistedValue,
                FIELD_COMPONENT_PACKAGE to component.packageName,
            ),
        )
        return true
    } catch (exception: ActivityNotFoundException) {
        dikcizLogger.warn(
            EVENT_EXPLICIT_APP_LAUNCH_FAILED,
            mapOf(
                FIELD_ERROR_CLASS to exception::class.java.simpleName,
                FIELD_COMPONENT_PACKAGE to component.packageName,
                FIELD_ERROR_SUMMARY to exception.message.orEmpty(),
            ),
        )
        Toast.makeText(this, R.string.dikciz_unavailable_app, Toast.LENGTH_SHORT).show()
        return false
    } catch (exception: SecurityException) {
        // Exported=false launcher activity: the explicit
        // intent is refused, but the home app may start
        // it through LauncherApps exactly as the system
        // launcher does. Only a failure there is
        // honestly "not installed".
        val startedViaLauncherApps = runCatching {
            val launcherApps = getSystemService(
                android.content.pm.LauncherApps::class.java,
            ) ?: return@runCatching false
            launcherApps.startMainActivity(
                component,
                android.os.Process.myUserHandle(),
                null, null,
            )
            true
        }.getOrDefault(false)
        if (startedViaLauncherApps) {
            DikcizChangeFeed.appLaunched(
                this, component.flattenToString(),
                DikcizActorContext.current()
                    ?.effective?.label ?: "ownerUi:home",
            )
            recordLaunchEvent(
                component.packageName, source,
                rankShown = rankShown,
            )
            return true
        }
        dikcizLogger.warn(
            EVENT_EXPLICIT_APP_LAUNCH_FAILED,
            mapOf(
                FIELD_ERROR_CLASS to exception::class.java.simpleName,
                FIELD_COMPONENT_PACKAGE to component.packageName,
            ),
        )
        Toast.makeText(this, R.string.dikciz_unavailable_app, Toast.LENGTH_SHORT).show()
        return false
    }
}

/**
 * Work-profile package events arrive only through
 * LauncherApps, never the personal broadcast receiver.
 * Personal events are skipped here (the receiver owns
 * them, including change-feed journaling); work events
 * invalidate the catalogue and the serial-scoped
 * drawer/categories rows. An unresolvable serial is
 * fail-closed: cache invalidation only, never aliasing
 * the event onto the personal copy.
 */
internal fun dikcizLauncherAppsPackageCallback(
    activity: DikcizHomeActivity,
): android.content.pm.LauncherApps.Callback =
    object : android.content.pm.LauncherApps.Callback() {
        override fun onPackageRemoved(
            packageName: String,
            user: android.os.UserHandle,
        ) = activity.onProfilePackageEvent(packageName, user, true)

        override fun onPackageAdded(
            packageName: String,
            user: android.os.UserHandle,
        ) = activity.onProfilePackageEvent(packageName, user, false)

        override fun onPackageChanged(
            packageName: String,
            user: android.os.UserHandle,
        ) = activity.onProfilePackageEvent(packageName, user, false)

        override fun onPackagesAvailable(
            packageNames: Array<out String>,
            user: android.os.UserHandle,
            replacing: Boolean,
        ) {
            packageNames.forEach { packageName ->
                activity.onProfilePackageEvent(
                    packageName, user, false,
                )
            }
        }

        override fun onPackagesUnavailable(
            packageNames: Array<out String>,
            user: android.os.UserHandle,
            replacing: Boolean,
        ) {
            if (replacing) return
            packageNames.forEach { packageName ->
                activity.onProfilePackageEvent(
                    packageName, user, true,
                )
            }
        }
    }

