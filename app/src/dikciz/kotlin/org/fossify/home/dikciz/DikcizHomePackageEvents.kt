package org.fossify.home.dikciz

// Home-return reset, package-event invalidation and explicit
// component launch extracted from DikcizHomeActivity
// (home-return bug bundle): the activity stays under its
// decomposition line ceiling. Bodies verbatim, receiver is
// the Activity.

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.widget.LinearLayout
import android.widget.Toast
import org.fossify.home.R
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.APP_SHORTCUT_ICON_MAXIMUM_DP
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.NO_PACKAGE_FLAGS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_APP_CATALOGUE_LOAD_REJECTED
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
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_GRAPH_WIRING
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.REASON_ACTIVITY_UNAVAILABLE

/**
 * Synchronously drop [packageName] from every displayed
 * surface and ranking cache, before the async dock scan
 * refills the row. Drawer query, categories query and
 * page selection are untouched: this is invalidation,
 * not a home return.
 */
internal fun DikcizHomeActivity.pruneDisplayedPackage(packageName: String) {
    // Search inputs lose the package now, not when the
    // serial loader removal lands (AN-W1a).
    searchWiring.prunePackage(packageName)
    // AG-W: uninstalled apps are removed from the graph
    // and query memory at once (bare package = all
    // profiles).
    graphWiring.forget(
        packageName, System.currentTimeMillis(),
    )
    lastFrecencyScores = lastFrecencyScores - packageName
    lastFrecencyPins = lastFrecencyPins - packageName
    lastContextByPackage =
        lastContextByPackage - packageName
    DikcizDisplayedOrderState.publishScores(
        lastFrecencyScores, lastFrecencyPins,
    )
    DikcizFrequentOrderCache.invalidatePackage(packageName)
    val prunedEpoch =
        DikcizDockRowState.invalidatePackage(packageName)
    // Surface state prunes with the displayed row (CT-4);
    // the guarded refresh that follows refills the slot.
    DikcizSurfaceStateHolder.prunePackage(
        applicationContext, packageName, dockExecutor,
    )
    runCatching {
        dockExecutor.execute {
            DikcizDockRowState.persist(
                applicationContext, prunedEpoch,
            )
        }
    }
    displayedCategoryOrder.keys.toList().forEach { key ->
        displayedCategoryOrder[key] =
            displayedCategoryOrder[key].orEmpty()
                .withoutPackage(packageName) { it }
    }
    // Includes the pending surface state/fresh commit, so
    // a later pending apply cannot resurrect the package.
    pendingDockRefresh = pendingDockRefresh
        ?.withoutPackage(packageName)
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
    // Prune the displayed snapshot serial-scoped (the
    // work copy survives a personal uninstall), then
    // bind categories from it: no synchronous catalogue
    // reload on the broadcast main thread. Prewarm
    // refills off-main and rebinds fresh.
    lastCatalogueSnapshot = lastCatalogueSnapshot
        ?.withoutPackageCopy(
            packageName,
            AppTargetKey.PERSONAL_USER_SERIAL,
            packageOf = { it.packageName },
            serialOf = { it.userSerialNumber },
        )
    bindSuggestionsWidgets()
    bindCategoriesWidgets(adoptNewOrder = true)
    if (appDrawerInitialized() && appDrawer.isOpen) {
        appDrawer.removePackage(
            packageName,
            AppTargetKey.PERSONAL_USER_SERIAL,
        )
        registerAppDrawerAutomationViews()
    }
}

/**
 * Catalogue a display bind may use without loading:
 * the warm cache, else the last displayed snapshot
 * (pruned on removal), else empty until prewarm lands.
 */
internal fun DikcizHomeActivity.catalogueForDisplay():
    List<DikcizLaunchableApp> =
    cachedLaunchableApps ?: lastCatalogueSnapshot
        ?: emptyList()

/**
 * Warms the launchable-apps cache off the main thread.
 * Generation-guarded: a package change during the load
 * discards the result (launchableApps re-checks) and
 * drops [onLoaded] callbacks registered for the stale
 * generation; the newer event's prewarm rebinds instead.
 * [onLoaded] runs on the main thread with the fresh
 * catalogue (or the pruned snapshot when the load
 * failed, so a bind never blanks over a failure and
 * this generation's callbacks are never orphaned).
 */
// detekt: platform boundary - any catalogue-load runtime
// failure delivers the pruned snapshot to the registered
// callbacks instead of orphaning them
@Suppress("TooGenericExceptionCaught")
internal fun DikcizHomeActivity.prewarmCatalogue(
    onLoaded: ((List<DikcizLaunchableApp>) -> Unit)? = null,
) {
    val generation = synchronized(appCatalogueLock) {
        cachedLaunchableApps?.let { cached ->
            refreshSearchWiring(appCatalogueGeneration, cached)
            if (onLoaded != null) {
                val captured = appCatalogueGeneration
                mainHandler.post {
                    if (!isDestroyed && !isFinishing &&
                        captured == appCatalogueGeneration
                    ) {
                        onLoaded(cached)
                    }
                }
            }
            return
        }
        if (onLoaded != null) {
            cataloguePrewarmCallbacks
                .getOrPut(appCatalogueGeneration) {
                    mutableListOf()
                } += onLoaded
        }
        if (cataloguePrewarmGeneration ==
            appCatalogueGeneration
        ) {
            return
        }
        cataloguePrewarmGeneration = appCatalogueGeneration
        appCatalogueGeneration
    }
    // A rejected executor (activity destroying) must
    // still deliver this generation's callbacks with the
    // pruned snapshot, never orphan them (AN-W1a). The
    // function-level detekt suppression covers the catch.
    try {
        catalogueExecutor.execute {
        try {
            // SecurityException is already mapped to
            // empty inside launchableApps; any other
            // load failure takes the same path so the
            // callbacks below still deliver the pruned
            // snapshot rather than lingering registered.
            val applications = try {
                launchableApps()
            } catch (exception: RuntimeException) {
                dikcizLogger.warn(
                    EVENT_APP_CATALOGUE_LOAD_REJECTED,
                    mapOf(
                        FIELD_ERROR_CLASS to
                            exception::class.java.simpleName,
                    ),
                )
                emptyList()
            }
            val callbacks = synchronized(appCatalogueLock) {
                cataloguePrewarmCallbacks
                    .remove(generation).orEmpty()
            }
            if (callbacks.isNotEmpty()) {
                val delivered = applications.ifEmpty {
                    catalogueForDisplay()
                }
                mainHandler.post {
                    if (!isDestroyed && !isFinishing &&
                        generation == appCatalogueGeneration
                    ) {
                        callbacks.forEach { it(delivered) }
                    }
                }
            }
            // AN-W1a: catalog + new-install inputs from
            // this union catalogue (snapshot fallback on
            // load failure, never a wiped catalog). Queued
            // on the same serial executor, generation-
            // guarded at publish.
            refreshSearchWiring(
                generation,
                applications.ifEmpty { catalogueForDisplay() },
            )
            // Warm icon caches off the main thread so
            // first home render / Frequent fill is
            // cache hits, not per-tile decode+encode.
            applications.forEach { application ->
                appIconCache.icon(
                    application.component,
                    densityPixels(
                        APP_SHORTCUT_ICON_MAXIMUM_DP,
                    ),
                )
            }
            DikcizAppIcon.preload(
                this,
                applications.map { it.component },
            )
        } finally {
            synchronized(appCatalogueLock) {
                if (cataloguePrewarmGeneration == generation) {
                    cataloguePrewarmGeneration = null
                }
            }
        }
        }
    } catch (exception: RuntimeException) {
        dikcizLogger.warn(
            EVENT_APP_CATALOGUE_LOAD_REJECTED,
            mapOf(
                FIELD_ERROR_CLASS to
                    exception::class.java.simpleName,
            ),
        )
        val callbacks = synchronized(appCatalogueLock) {
            if (cataloguePrewarmGeneration == generation) {
                cataloguePrewarmGeneration = null
            }
            cataloguePrewarmCallbacks
                .remove(generation).orEmpty()
        }
        if (callbacks.isNotEmpty()) {
            val delivered = catalogueForDisplay()
            mainHandler.post {
                if (!isDestroyed && !isFinishing &&
                    generation == appCatalogueGeneration
                ) {
                    callbacks.forEach { it(delivered) }
                }
            }
        }
    }
}

/**
 * Drawer metadata scan (scores/pins/context/suggestions)
 * off the open path; until it lands, search ranks by
 * label. The dock executor is the usage-scan lane.
 * Generation-guarded landing: a package event during the
 * scan pruned displayed state synchronously, so the
 * stale result (which still contains the removed
 * package) is dropped and the scan reruns against the
 * post-prune rows instead of resurrecting it.
 */
internal fun DikcizHomeActivity.refreshDrawerMetadata(
    applications: List<DikcizLaunchableApp>,
) {
    val generation = appCatalogueGeneration
    dockExecutor.execute {
        val (scores, pins) =
            runCatching { frecencyScoresByPackage() }
                .getOrElse {
                    emptyMap<String, Double>() to
                        emptyMap()
                }
        val context = runCatching { searchContextByPackage() }
            .getOrElse { emptyMap() }
        // Zero-query predictive row rides the same scan.
        val drawerSuggestions = runCatching {
            val configuration = homeConfiguration?.frecency
                ?: DikcizFrecencyConfiguration()
            buildSuggestionEntries(
                scores, applications, configuration,
                drawer = true,
            )
        }.getOrElse { emptyList() }
        mainHandler.post {
            if (isDestroyed || isFinishing) return@post
            if (dikcizScanLanding(
                    generation, appCatalogueGeneration,
                ) == DikcizScanLanding.DropStale
            ) {
                refreshDrawerMetadata(
                    if (appDrawerInitialized() &&
                        appDrawer.isOpen
                    ) {
                        appDrawer.displayedApplications
                    } else {
                        emptyList()
                    },
                )
                return@post
            }
            lastFrecencyScores = scores
            lastFrecencyPins = pins
            // Cache the event-log-derived context and push
            // fresh search inputs to mounted categories
            // widgets even if the drawer already closed.
            // Value-equal inputs and idle widgets make
            // this zero-churn.
            lastContextByPackage = context
            pushCategoriesSearchInputs()
            pushDrawerSearchInputs()
            if (searchWiring.snapshot.generation !=
                appCatalogueGeneration
            ) {
                refreshSearchWiring(
                    appCatalogueGeneration,
                    catalogueForDisplay(),
                )
            }
            if (appDrawerInitialized() && appDrawer.isOpen) {
                // Setting scores re-applies the query.
                appDrawer.frecencyPins = pins
                appDrawer.contextByPackage = context
                appDrawer.frecencyScores = scores
                appDrawer.suggestionEntries =
                    drawerSuggestions
                registerDrawerSuggestionAutomationViews()
            }
        }
    }
}

/** Build inputs retained on a home app tile's container. */
internal data class DikcizAppTileHolder(
    val widget: AppHomeWidget,
    val style: DikcizStyle,
    val isEnabled: Boolean,
)

/**
 * Refresh home page app tiles for [packageName] in place
 * on a package event: an uninstalled app's tile must
 * show unavailable (and a newly installed one's become
 * launchable) without waiting for a configuration
 * reload or home-return render. Only matching tiles
 * rebuild; availability resolves per package, never a
 * full catalogue load.
 */
internal fun DikcizHomeActivity.refreshHomeAppTiles(
    packageName: String,
) {
    val containers = cachedPageCanvases.values
        .flatMap { canvas -> canvas.descendantViews() }
        .filterIsInstance<LinearLayout>()
        .filter { container ->
            (container.tag as? DikcizAppTileHolder)
                ?.widget?.component
                ?.substringBefore('/') == packageName
        }
    containers.forEach { container ->
        val holder = container.tag as DikcizAppTileHolder
        container.removeAllViews()
        val view = addAppWidgetContent(
            container, holder.widget, holder.style,
            holder.isEnabled,
        )
        if (!holder.isEnabled) {
            container.addView(createDisabledWidgetView())
        }
        cachedPageAutomationViews.values.forEach { views ->
            if (views.containsKey(
                    appSemanticID(holder.widget.id),
                )
            ) {
                views[appSemanticID(holder.widget.id)] = view
            }
        }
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
internal fun DikcizHomeActivity.resetSurfacesForHomeReturn(
    closeSettingsHost: Boolean = false,
) {
    // B2: only a Home intent closes settings. This also runs
    // on every onStart (return from Android Settings / grant
    // / recents), where the dialog + host must survive so
    // the way back is not lost.
    if (closeSettingsHost) settingsHostHolder?.closeFromHome()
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
    if (removed && serial != null) {
        // Serial-scoped snapshot prune + drawer row; the
        // personal copy is untouched. An unresolvable
        // serial stays fail-closed: the snapshot may keep
        // the stale work row until the prewarm rebind.
        lastCatalogueSnapshot = lastCatalogueSnapshot
            ?.withoutPackageCopy(
                packageName, serial,
                packageOf = { it.packageName },
                serialOf = { it.userSerialNumber },
            )
        if (appDrawerInitialized() && appDrawer.isOpen) {
            appDrawer.removePackage(packageName, serial)
            registerAppDrawerAutomationViews()
        }
    }
    // Bind the displayed snapshot now (no synchronous
    // catalogue reload on the main looper). The bind
    // self-prewarms when the cache is cold and rebinds
    // once on landing; an explicit second prewarm here
    // bound twice per package event (AN-W1a).
    if (removed) searchWiring.prunePackage(packageName)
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
            graphKey = component.flattenToString(),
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
                graphKey = component.flattenToString(),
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


/**
 * AN-W1a search wiring: catalog aliases + new-install
 * decay into drawer/categories search. Mechanics only;
 * no alias-recall claim (AN-PR1b sealed held-out failed
 * 2/10, claim wording is E6's). Candidates come from
 * Unit A's union catalogue; loads/changes run on the one
 * serial catalogue executor and land under
 * `appCatalogueGeneration` through [dikcizScanLanding],
 * so a load started before an uninstall is dropped and
 * cannot bring the app back. No new receiver: package
 * events arrive through the existing receiver and
 * LauncherApps callback in this file's callers.
 */
internal data class DikcizSearchWiringSnapshot(
    val catalogAliasesByPackage:
        Map<String, List<DikcizCatalogAliasEntry>> = emptyMap(),
    val newInstallFacts: List<DikcizNewInstallTracker.Fact> =
        emptyList(),
    val launcherFirstRunMs: Long = 0L,
    val generation: Int = -1,
)

internal class DikcizCatalogSearchWiring(
    private val executor: java.util.concurrent.Executor,
    private val loader: DikcizAssetAliasCatalogLoader,
    private val firstInstallMs: (String) -> Long,
    private val launcherFirstRunMs: () -> Long,
    private val launchEvents: () -> List<DikcizLaunchEvent>,
    private val currentGeneration: () -> Int,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val onSnapshotChanged: () -> Unit = {},
) {
    @Volatile
    var snapshot: DikcizSearchWiringSnapshot =
        DikcizSearchWiringSnapshot()
        private set

    /**
     * Queue a catalog load pruned to [catalogue] (the
     * union catalogue) plus new-install facts for its
     * personal-profile packages, then publish one
     * snapshot. Both tasks run on the serial executor in
     * order; generation is rechecked immediately before
     * publishing, so a move during fact computation
     * drops the result (the newer event republishes).
     */
    fun refresh(
        generation: Int,
        catalogue: List<DikcizLaunchableApp>,
    ) {
        val basePackages = catalogue
            .map { DikcizAliasCatalog.basePackageName(it.packageName) }
            .toSet()
        val personalPackages = catalogue
            .filter {
                it.userSerialNumber ==
                    AppTargetKey.PERSONAL_USER_SERIAL
            }
            .map { it.packageName }
            .toSet()
        loader.loadAsync(basePackages)
        executor.execute {
            if (dikcizScanLanding(
                    generation, currentGeneration(),
                ) == DikcizScanLanding.DropStale
            ) {
                return@execute
            }
            val now = nowMs()
            val launcherFirstRun = launcherFirstRunMs()
            val fresh = personalPackages.mapNotNull { pkg ->
                val installedAt = firstInstallMs(pkg)
                val ageMinutes = (now - installedAt) / 60_000.0
                if (installedAt <= launcherFirstRun ||
                    ageMinutes < 0.0 ||
                    ageMinutes >
                    DikcizNewInstallTracker.SEARCH_WINDOW_MINUTES
                ) {
                    null
                } else {
                    pkg to installedAt
                }
            }
            val events = if (fresh.isEmpty()) {
                emptyList()
            } else {
                launchEvents()
            }
            val published = DikcizSearchWiringSnapshot(
                catalogAliasesByPackage =
                    loader.installedSnapshot(),
                newInstallFacts = fresh.map { (pkg, at) ->
                    DikcizNewInstallTracker.Fact(
                        packageName = pkg,
                        firstInstallMs = at,
                        launchesSinceInstall =
                            DikcizNewInstallTracker
                                .launchesSinceInstall(
                                    events, pkg, at,
                                ),
                    )
                },
                launcherFirstRunMs = launcherFirstRun,
                generation = generation,
            )
            // Recheck after fact computation: an uninstall
            // landing mid-refresh already pruned the
            // displayed snapshot; publishing the stale
            // snapshot now would resurrect the package in
            // search inputs. The newer event republishes.
            if (dikcizScanLanding(
                    generation, currentGeneration(),
                ) == DikcizScanLanding.DropStale
            ) {
                return@execute
            }
            snapshot = published
            onSnapshotChanged()
        }
    }

    /**
     * Synchronous displayed-input prune on uninstall:
     * the package leaves search inputs now, while the
     * loader's own removal queues serially behind any
     * in-flight load so it cannot resurrect there either.
     */
    fun prunePackage(packageName: String) {
        loader.onPackageRemoved(packageName)
        val base = DikcizAliasCatalog.basePackageName(packageName)
        snapshot = snapshot.copy(
            catalogAliasesByPackage =
                snapshot.catalogAliasesByPackage - base,
            newInstallFacts = snapshot.newInstallFacts
                .filter { it.packageName != packageName },
        )
    }

    /**
     * Search-input fragment at [nowMs]. The catalog half
     * is gated by `catalogAliasesEnabled` alone; the
     * new-install half by `newInstallBoostEnabled`
     * (SURF-CFG, default on). Each switch removes only
     * its own half.
     */
    fun inputs(
        catalogAliasesEnabled: Boolean,
        newInstallBoostEnabled: Boolean,
        nowMs: Long,
    ): Pair<
        Map<String, List<DikcizCatalogAliasEntry>>,
        Map<String, Double>,
        > {
        val current = snapshot
        return DikcizAliasCatalog.gatedAliases(
            catalogAliasesEnabled,
            current.catalogAliasesByPackage,
        ) to if (newInstallBoostEnabled) {
            DikcizNewInstallTracker.decayByPackage(
                current.newInstallFacts,
                current.launcherFirstRunMs,
                nowMs,
            )
        } else {
            emptyMap()
        }
    }
}

/**
 * Per-activity wiring on the activity's serial catalogue
 * executor. First-run guard without a new file: the
 * launcher's own `firstInstallTime` — apps installed at
 * or before the launcher itself never bulk-boost, and
 * upgrades keep the original install time.
 */
internal fun DikcizHomeActivity.createSearchWiring():
    DikcizCatalogSearchWiring {
    val appContext = applicationContext
    fun installTime(packageName: String): Long =
        runCatching {
            appContext.packageManager
                .getPackageInfo(packageName, NO_PACKAGE_FLAGS)
                .firstInstallTime
        }.getOrDefault(0L)
    return DikcizCatalogSearchWiring(
        executor = catalogueExecutor,
        loader = DikcizAssetAliasCatalogLoader(
            readAsset = {
                appContext.assets
                    .open(DikcizAliasCatalog.ASSET_PATH)
                    .bufferedReader()
                    .use { it.readText() }
            },
            executor = catalogueExecutor,
        ),
        firstInstallMs = ::installTime,
        launcherFirstRunMs = { installTime(packageName) },
        launchEvents = {
            DikcizLaunchEventLog.read(appContext)
        },
        currentGeneration = { appCatalogueGeneration },
        onSnapshotChanged = {
            mainHandler.post {
                if (!isDestroyed && !isFinishing) {
                    pushCategoriesSearchInputs()
                    pushDrawerSearchInputs()
                }
            }
        },
    )
}

/** Refresh wiring from a landed union catalogue. */
internal fun DikcizHomeActivity.refreshSearchWiring(
    generation: Int,
    catalogue: List<DikcizLaunchableApp>,
) {
    if (catalogue.isEmpty()) return
    // Same generation already published with a catalog:
    // do not re-parse the asset on cache-hit prewarms.
    val current = searchWiring.snapshot
    if (current.generation == generation &&
        current.catalogAliasesByPackage.isNotEmpty()
    ) {
        return
    }
    runCatching { searchWiring.refresh(generation, catalogue) }
}

/** Merge the wiring fragment into categories inputs. */
internal fun DikcizHomeActivity.withSearchWiring(
    inputs: DikcizAppSearchInputs,
): DikcizAppSearchInputs {
    val (catalog, newInstall) = searchWiring.inputs(
        catalogAliasesEnabled = homeConfiguration
            ?.frecency?.catalogAliasesEnabled ?: true,
        newInstallBoostEnabled = homeConfiguration
            ?.frecency?.newInstallBoostEnabled ?: true,
        nowMs = System.currentTimeMillis(),
    )
    return inputs.copy(
        catalogAliasesByPackage = catalog,
        newInstallDecayByPackage = newInstall,
    )
}

/** Push the wiring fragment to the drawer, if built. */
internal fun DikcizHomeActivity.pushDrawerSearchInputs() {
    if (!appDrawerInitialized()) return
    val (catalog, newInstall) = searchWiring.inputs(
        catalogAliasesEnabled = homeConfiguration
            ?.frecency?.catalogAliasesEnabled ?: true,
        newInstallBoostEnabled = homeConfiguration
            ?.frecency?.newInstallBoostEnabled ?: true,
        nowMs = System.currentTimeMillis(),
    )
    appDrawer.catalogAliasesByPackage = catalog
    appDrawer.newInstallDecayByPackage = newInstall
}

/**
 * AG-W wiring for this activity: graph + query memory
 * on the serial graph executor, files at the filesDir
 * root (P3b collector names), query key wrapped by
 * the Android Keystore with no fallback.
 */
internal fun DikcizHomeActivity.createGraphWiring():
    DikcizGraphWiring {
    val appContext = applicationContext
    val wiring = DikcizGraphWiring(
        executor = graphExecutor,
        files = FileGraphStoreFiles(appContext.filesDir),
        keyProvider = KeystoreQueryKeyProvider(
            appContext.filesDir,
        ),
        launcherPackage = packageName,
        launchLog = { graphLaunchLogRecords() },
        log = { message ->
            dikcizLogger.info(
                EVENT_GRAPH_WIRING,
                mapOf(FIELD_REASON to message),
            )
        },
    )
    DikcizGraphSessionHooks.register(wiring)
    return wiring
}

/**
 * Bootstrap rows from the launcher's own launch log:
 * package rows mapped to graph keys through the
 * current catalogue (personal copy first), hidden /
 * don't-learn / launcher / unmapped rows skipped. The
 * log only ever held owner starts.
 */
internal fun DikcizHomeActivity.graphLaunchLogRecords():
    List<GraphLaunchRecord> {
    val frecency = homeConfiguration?.frecency
    val keyByPackage = mutableMapOf<String, String>()
    for (app in lastCatalogueSnapshot.orEmpty()) {
        val existing = keyByPackage[app.packageName]
        if (existing == null ||
            app.userSerialNumber ==
            AppTargetKey.PERSONAL_USER_SERIAL
        ) {
            keyByPackage[app.packageName] =
                app.targetKey().serializedKey()
        }
    }
    return DikcizLaunchEventLog.read(applicationContext)
        .mapNotNull { event ->
            if (event.packageName == packageName) {
                return@mapNotNull null
            }
            if (frecency != null &&
                (event.packageName in
                    frecency.explicitHiddenPackages ||
                    event.packageName in
                    frecency.dontLearnPackages)
            ) {
                return@mapNotNull null
            }
            val key = keyByPackage[event.packageName]
                ?: return@mapNotNull null
            GraphLaunchRecord(
                key, event.source,
                event.timestampMilliseconds,
            )
        }
}

/**
 * Push the current configuration into the graph wiring:
 * switches, blocked set (explicit hidden + don't-learn;
 * archived keeps its graph per §12.5 test 6 and is
 * filtered from surfaces by the hidden set), demoted +
 * archived clear-picks, Safe Mode. Reconcile runs on
 * every sync, not only on a config diff in this process
 * (reviews A-1/A-5): stale files under an off switch are
 * deleted and exclusions changed while the process was
 * dead are pruned from RAM and disk. Synchronized: sync
 * is called from main and dock threads. Idempotent and
 * ordered: everything enqueues on the graph executor
 * before the caller's own graph call.
 */
internal fun DikcizHomeActivity.syncGraphWiring() {
    synchronized(graphSyncLock) {
        val frecency = homeConfiguration?.frecency ?: return
        val nowMs = System.currentTimeMillis()
        val previous = lastSyncedGraphFrecency
        graphWiring.setEnabled(!isSafeMode)
        graphWiring.reconcileExclusions(
            blockedKeys = frecency.explicitHiddenPackages +
                frecency.dontLearnPackages,
            demotedOrArchived = frecency.demotions.keys +
                frecency.archivedPackages,
            nowMs = nowMs,
        )
        graphWiring.applyFlags(
            GraphFlags(
                graphSearch = frecency.graphSearchEnabled,
                queryPrior = frecency.queryPriorEnabled,
                graphSurfaces = frecency.graphSurfacesEnabled,
            ),
            nowMs,
        )
        // A-6/R-2: either switch going on -> off (not
        // only both) or an exclusion change empties the
        // drawer's copy at once; the stale half must not
        // keep ranking until the drawer reopens. The
        // next drawer open re-prepares what remains on.
        // First sync has no previous: both-off still
        // clears any copy a recreated activity retained.
        val switchesOff = !frecency.graphSearchEnabled &&
            !frecency.queryPriorEnabled
        val switchWentOff = previous != null &&
            DikcizDrawerPriorPolicy.clearOnSync(
                previousGraphSearch =
                    previous.graphSearchEnabled,
                previousQueryPrior =
                    previous.queryPriorEnabled,
                graphSearch = frecency.graphSearchEnabled,
                queryPrior = frecency.queryPriorEnabled,
            )
        val exclusionsChanged = previous != null &&
            (previous.explicitHiddenPackages +
                previous.dontLearnPackages !=
                frecency.explicitHiddenPackages +
                frecency.dontLearnPackages ||
                previous.demotions.keys +
                previous.archivedPackages !=
                frecency.demotions.keys +
                frecency.archivedPackages)
        if (switchesOff || switchWentOff ||
            exclusionsChanged
        ) {
            appDrawer.searchPriorSnapshot =
                SearchPriorSnapshot.EMPTY
            drawerPriorGeneration += 1
        }
        lastSyncedGraphFrecency = frecency
    }
}
