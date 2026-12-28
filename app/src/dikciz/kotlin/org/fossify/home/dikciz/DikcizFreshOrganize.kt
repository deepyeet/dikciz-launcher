package org.fossify.home.dikciz

/**
 * DW-8: the one-time filing of the installed apps after a Home
 * is written from the fresh starter (first run or Reset Home),
 * so a new drawer opens grouped instead of all "Ungrouped".
 *
 * Runs only while the Home still has no category at all, so it
 * can never reshuffle a Home that was restored, replaced or
 * edited in the meantime. Only the classifier's sure verdicts
 * move anything ([DikcizCategoryAutoOrganizer.organizeFresh]).
 */

/**
 * Classifier verdicts for [apps] as the organizer takes them.
 * Reads PackageManager, so call it from a worker thread.
 */
internal fun DikcizHomeActivity.organizeApps(
    configuration: HomeConfiguration,
    apps: List<DikcizLaunchableApp>,
    frecency: Map<String, Double> = emptyMap(),
): List<DikcizOrganizeApp> {
    if (apps.isEmpty()) return emptyList()
    val model = categoryModel()
    val classifier = DikcizCategoryClassifierV2(model)
    val ownerText = categoryOwnerText(configuration)
    val signals = appFeatureExtractor.extract(apps, ownerText) {
        it !in model.popular
    }
    return apps.map { app ->
        DikcizOrganizeApp(
            component = app.serializedTargetKey,
            packageName = app.packageName,
            label = app.label,
            verdict = classifier.appVerdict(
                signals[app.serializedTargetKey]
                    ?: DikcizAppFeatureExtractor.basicSignals(
                        app, ownerText(app.packageName),
                    ),
            ),
            frecency = frecency[app.packageName] ?: 0.0,
        )
    }
}

internal fun awaitsFreshOrganize(configuration: HomeConfiguration): Boolean {
    val axis = configuration.drawerOrganization.taxonomyAxis
    return axis != null && axis != DikcizTaxonomyAxis.None &&
        DikcizCategories.effective(configuration).isEmpty()
}

/**
 * Called after a Home load and after Reset Home. Cheap when
 * nothing is requested. The request stays until the result is
 * saved, so a killed process or a failed save tries again at
 * the next start.
 */
internal fun DikcizHomeActivity.organizeFreshHomeIfPending() {
    if (freshOrganizeRunning || isSafeMode || lastGoodFallbackActive) return
    if (!DikcizWalkthroughStore.freshOrganizeRequested(this)) return
    val configuration = homeConfiguration ?: return
    if (!awaitsFreshOrganize(configuration)) {
        DikcizWalkthroughStore.clearFreshOrganize(this)
        return
    }
    val apps = launchableApps().filter { it.packageName != packageName }
    if (apps.isEmpty()) return
    freshOrganizeRunning = true
    dockExecutor.execute {
        val classified = runCatching { organizeApps(configuration, apps) }
            .onFailure {
                dikcizLogger.warn(
                    EVENT_FRESH_ORGANIZE_FAILED,
                    mapOf("errorClass" to it::class.java.simpleName),
                )
            }.getOrNull()
        mainHandler.post {
            freshOrganizeRunning = false
            if (classified != null) fileFreshHome(classified)
        }
    }
}

private fun DikcizHomeActivity.fileFreshHome(apps: List<DikcizOrganizeApp>) {
    if (isDestroyed || isFinishing) return
    // Checked again against what is loaded now.
    val current = homeConfiguration ?: return
    val changes = awaitsFreshOrganize(current) &&
        DikcizCategoryAutoOrganizer.organizeFresh(current, apps) !== current
    if (changes) {
        val saved = DikcizActorContext.withActor(
            DikcizActor.system(FRESH_ORGANIZE_ACTOR),
        ) {
            updateConfiguration {
                if (awaitsFreshOrganize(it)) {
                    DikcizCategoryAutoOrganizer.organizeFresh(it, apps)
                } else {
                    it
                }
            }
        }
        if (!saved) return
    }
    DikcizWalkthroughStore.clearFreshOrganize(this)
}

private const val FRESH_ORGANIZE_ACTOR = "freshOrganize"
private const val EVENT_FRESH_ORGANIZE_FAILED = "fresh_organize_failed"
