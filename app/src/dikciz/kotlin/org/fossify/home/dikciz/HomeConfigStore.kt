package org.fossify.home.dikciz

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal class HomeConfigStore(
    private val context: Context?,
    val environment: HomeStorageEnvironment,
) {
    constructor(
        context: Context,
        storageRootOverride: File? = null,
    ) : this(context, HomeStorageEnvironment.fromContext(context, storageRootOverride))

    /** Pure-JVM construction (P1-T0): no Android Context required. */
    constructor(environment: HomeStorageEnvironment) : this(null, environment)

    // /sdcard/Frecency is the current tree. A pre-0.53 /sdcard/Dikciz
    // tree is renamed in place when Frecency is absent; when both
    // exist Frecency wins and the conflict is surfaced via
    // storageDirectoryConflict (nothing is deleted); when the rename
    // fails (e.g. storage access not yet granted) the legacy tree
    // keeps being read and the rename retries next process.
    val configurationDirectoryName: String by lazy {
        environment.privateHomeName ?: resolveConfigurationDirectoryName()
    }

    /** Resolved configuration tree directory (never hardcode the name). */
    val configurationDirectory: File
        get() = File(sharedStorageRoot(), configurationDirectoryName)

    val configurationFile: File = File(
        sharedStorageRoot(),
        "$configurationDirectoryName/$CONFIGURATION_FILE_NAME",
    )
    val fontDirectory: File = File(
        sharedStorageRoot(),
        "$configurationDirectoryName/${DikcizStyleCodec.FONT_DIRECTORY_NAME}",
    )
    val logDirectory: File = File(
        sharedStorageRoot(),
        "$configurationDirectoryName/$LOGS_DIRECTORY_NAME",
    )

    init {
        // Crash capture with a private-storage fallback: shared
        // storage may be unavailable exactly when the launcher is
        // crash-looping. Fail-safe; never blocks store creation.
        if (context != null) {
            runCatching {
                DikcizCrashHandler.install(
                    logDirectory,
                    File(environment.appPrivateFilesDir, "logs"),
                )
            }
        }
    }
    val themeDirectory: File = File(
        sharedStorageRoot(),
        "$configurationDirectoryName/$THEMES_DIRECTORY_NAME",
    )
    val wallpaperDirectory: File = File(
        sharedStorageRoot(),
        "$configurationDirectoryName/${DikcizLauncherBackgroundCodec.WALLPAPERS_DIRECTORY_NAME}",
    )
    val widgetLibraryDirectory: File = File(
        sharedStorageRoot(),
        "$configurationDirectoryName/$WIDGET_LIBRARY_DIRECTORY_NAME",
    )
    private val htmlWidgetLibrary by lazy {
        DikcizHtmlWidgetLibrary(environment, widgetLibraryDirectory)
    }
    private val pagesDirectory = File(
        sharedStorageRoot(),
        "$configurationDirectoryName/$PAGES_DIRECTORY_NAME",
    )
    private val htmlWidgetStates by lazy { DikcizHtmlWidgetStateStore(pagesDirectory) }
    private val starterIdentityFile = File(
        sharedStorageRoot(),
        "$configurationDirectoryName/$STARTER_IDENTITY_FILE_NAME",
    )

    fun hasSharedStorageAccess(): Boolean = environment.hasSharedStorageAccess()

    fun <T> withConfigurationLock(operation: () -> T): T = synchronized(CONFIGURATION_LOCK, operation)

    /**
     * Class A load (P1.5 Decision 2): QUARANTINE by default so a
     * corrupt widget/page/namespace never bricks the home while a
     * healthy page survives. Class B/C callers pass STRICT or gate
     * on the quarantine report explicitly.
     */
    fun loadOrCreate(
        mode: ConfigParseMode = ConfigParseMode.QUARANTINE,
    ): HomeConfiguration = loadOrCreateWithMigration(mode).configuration

    /**
     * [loadOrCreate] plus the categories-widget migration the
     * load produced (DW-1). Backup preview reads the count
     * from a staged store without archiving or persisting;
     * restore archives from the same record before applying.
     */
    fun loadOrCreateWithMigration(
        mode: ConfigParseMode = ConfigParseMode.QUARANTINE,
    ): ConfigLoadResult = withConfigurationLock {
        if (!environment.isOverrideRoot && DikcizBackups.blocksConfiguration(environment)) {
            throw HomeConfigException("Restore recovery is pending. Open Frecency Home to finish recovery.")
        }
        loadStoredConfiguration(mode)
    }

    private fun loadStoredConfiguration(
        mode: ConfigParseMode = ConfigParseMode.QUARANTINE,
    ): ConfigLoadResult {
        requireSharedStorageAccess()
        ensureConfigurationDirectory()
        ensurePublicDirectory(pagesDirectory, "pages")
        ensurePublicDirectory(fontDirectory, "fonts")
        ensurePublicDirectory(themeDirectory, "themes")
        ensurePublicDirectory(widgetLibraryDirectory, WIDGET_LIBRARY_DIRECTORY_NAME)
        ensureWallpaperDirectory()
        // Bundled library maintenance is deliberately NOT here:
        // it is Tier-0 quarantined background work after the first
        // frame (P1-T2), never a cold-start load dependency.
        if (!configurationFile.exists()) {
            // Fresh install only (P4-T3): the section 9.1
            // starter. An existing configuration, pristine
            // older starter included, is never transformed
            // into it; reconcile below keeps the old shape.
            saveFreshStarter()
        } else if (mode == ConfigParseMode.STRICT ||
            runCatching { loadConfigurationTree(ConfigParseMode.QUARANTINE) }
                .getOrNull()?.quarantineReport?.isEmpty != false
        ) {
            // Load-time auto-saves are suppressed while quarantined
            // (B4): a pristine-starter reconcile must never rewrite
            // manifests over quarantined raw files.
            reconcileBundledStarter()
        }
        if (!configurationFile.isFile) {
            throw HomeConfigException("${configurationFile.absolutePath} is not a file")
        }
        if (configurationFile.length() > MAXIMUM_CONFIGURATION_DOCUMENT_BYTES) {
            throw HomeConfigException(
                "${CONFIGURATION_FILE_NAME} exceeds the $MAXIMUM_CONFIGURATION_DOCUMENT_BYTES-byte recovery limit",
            )
        }

        val loadResult = loadConfigurationTreeWithMigration(mode)
        val loaded = loadResult.configuration
        // DW-1 categories-widget migration: the widget is
        // already dropped in memory and grouped browsing
        // applied. Persist the pruned tree exactly once, and
        // only on a clean live load: while quarantined the
        // auto-save is suppressed (raw files stay untouched
        // until the quarantine resolves), and a staged
        // (override-root) tree is never archived or rewritten
        // by a preview. Archive before pruning so placement
        // is reversible; this runs before the bundled-widget
        // refresh and HTML state migration saves, which would
        // otherwise prune the widget file first.
        if (loaded.quarantineReport.isEmpty &&
            !loadResult.migration.isEmpty &&
            !environment.isOverrideRoot
        ) {
            DikcizCategoriesWidgetMigration.archiveDroppedWidgets(
                environment.appPrivateFilesDir,
                loadResult.migration,
            )
            try {
                save(
                    loaded,
                    DikcizUndoContext.system(
                        "categoriesWidgetMigration",
                        skipJournalReason = "migration",
                    ),
                )
            // detekt: migration save failure retries next load
            } catch (_: HomeConfigException) {
                // A failed migration save must not brick the
                // home: the in-memory configuration is already
                // migrated, the raw widget file is still on
                // disk (and archived above), and the next load
                // retries the one-time persist.
            }
        }
        val configuration = if (loaded.quarantineReport.isEmpty) {
            refreshBundledPlacedWidgets(loaded)
        } else {
            loaded
        }
        if (serializeConfiguration(configuration).toByteArray(StandardCharsets.UTF_8).size >
            configuration.limits.maxConfigBytes
        ) {
            throw HomeConfigException(
                "${CONFIGURATION_FILE_NAME} exceeds its configured maxConfigBytes limit",
            )
        }
        // DW-1 review B1: load-time saves never run on a staged
        // (override-root) tree. A backup preview load that saved
        // here would prune the staged legacy categories widget
        // before restore could archive it.
        if (!environment.isOverrideRoot &&
            configuration.quarantineReport.isEmpty &&
            configuration.pages.any { page -> page.widgets.filterIsInstance<HtmlHomeWidget>().any { widget ->
                htmlWidgetStates.needsMigration(page.id, widget.id)
            } }
        ) {
            save(
                configuration,
                DikcizUndoContext.system("htmlWidgetStateMigration", skipJournalReason = "migration"),
            )
        }
        return ConfigLoadResult(configuration, loadResult.migration)
    }

    /**
     * Bundled placed-widget refresh on every load (widgets
     * redesign §3.3): a placed copy whose source is an older
     * shipped bundled version is replaced with the current APK
     * asset source, preserving address, cell, title, showTitle,
     * state and subscriptions; owner-edited source is untouched.
     * Idempotent and cheap, so no version gate or migration flag.
     *
     * Consent carry-over runs before the config save: the
     * migration is regenerated on every load while the config
     * still holds the old source, so a crash between the two
     * writes self-heals next load instead of stranding the
     * consent on a hash no widget has. A consent-store failure
     * never blocks loading the home; the Allow card is the
     * fallback. If the config save fails, the old configuration
     * is kept in memory and on disk (no half-refreshed home).
     */
    private fun refreshBundledPlacedWidgets(
        configuration: HomeConfiguration,
    ): HomeConfiguration {
        // DW-1 review B1: staged (override-root) loads are
        // read-only for migration (backup preview); refreshing
        // here would save and prune the staged legacy
        // categories widget before restore archives it. The
        // live load after restore refreshes as usual.
        if (environment.isOverrideRoot) return configuration
        val result = DikcizBundledWidgetRefresh.refreshPlaced(
            configuration,
            DikcizBundledWidgetRefresh.currentAssetSources(environment.openAsset),
        )
        if (!result.changed) {
            return configuration
        }
        // Consent carry-over needs the private data-surface
        // store; without a Context (pure-JVM staging/tests) keep
        // the on-disk source rather than refreshing unmigrated.
        val appContext = context ?: return configuration
        // State-mutation runCatching audit (P1-T4): consent
        // carry-over failure is logged with its disposition —
        // loading continues and the Allow card re-prompts, which
        // is the safe fallback; it must not silently strand or
        // silently grant consent.
        runCatching {
            DikcizDataSurface.attach(appContext)
            DikcizDataSurface.transactUpdate(null) { state ->
                DikcizBundledWidgetRefresh.migrateConsents(
                    state,
                    result.migrations,
                )
            }
        }.onFailure { exception ->
            runCatching {
                DikcizLogger("HomeConfigStore", logDirectory).warn(
                    "bundled_widget_consent_migration_failed",
                    mapOf(
                        "error_class" to exception::class.java.simpleName,
                        "disposition" to "load_continues_allow_card_fallback",
                    ),
                )
            }
        }
        return try {
            save(
                result.configuration,
                DikcizUndoContext.system(
                    "bundledWidgetRefresh",
                    skipJournalReason = "migration",
                ),
            )
            result.configuration
        } catch (_: HomeConfigException) {
            configuration
        }
    }

    fun parseHtmlEventSubscriptions(
        document: JSONObject,
        limits: DikcizLimits,
    ): List<DikcizAutomationSubscription> =
        document.parseHtmlWidgetEventSubscriptions("HTML widget patch", limits)

    fun htmlSourceDocument(widget: HtmlHomeWidget): JSONObject = JSONObject()
        .put(HTML_KEY, widget.html)
        .put(CSS_KEY, widget.css)
        .put(JAVASCRIPT_KEY, widget.javascript)

    fun htmlEventSubscriptionsDocument(widget: HtmlHomeWidget): JSONArray = JSONArray().apply {
        widget.eventSubscriptions.forEach { subscription -> put(subscription.toJson()) }
    }

    fun loadBundledConfiguration(): HomeConfiguration {
        val parsed = parseConfiguration(readBundledConfiguration())
        return if (context != null) {
            DikcizStarterApps.populate(context, parsed)
        } else {
            parsed
        }
    }

    /**
     * Identity of the bundled starter that produced the saved home, plus whether the saved
     * home is still exactly that starter.
     */
    fun bundledStarterState(): DikcizBundledStarterState {
        val recorded = readStarterIdentity()
        return DikcizBundledStarterState(
            packagedDigest = bundledStarterDigest(),
            seededDigest = recorded?.digest,
            isPristine = recorded?.isPristine ?: false,
        )
    }

    /** Whether a saved configuration already exists. */
    fun hasExistingConfiguration(): Boolean =
        configurationFile.isFile

    /**
     * Walkthrough WriteStarter (P4-T4b): write the fresh
     * starter only if no configuration exists at apply
     * time, checked and written under the configuration
     * lock. Returns true when written; an existing
     * configuration is a no-op, never an overwrite.
     * [choose] adds what was picked during the introduction
     * to the same one write.
     */
    fun writeFreshStarterIfAbsent(
        choose: (HomeConfiguration) -> HomeConfiguration = { it },
    ): Boolean =
        withConfigurationLock {
            requireSharedStorageAccess()
            ensureConfigurationDirectory()
            if (configurationFile.exists()) {
                false
            } else {
                saveFreshStarter(choose)
                true
            }
        }

    /**
     * PL-5.10: the one canonical starter Home definition, shared
     * between fresh installs and Reset home. Existing homes are
     * never migrated into it.
     */
    fun loadFreshStarterConfiguration(): HomeConfiguration {
        val bundled = parseConfiguration(readBundledConfiguration())
        return DikcizStarter.applyFreshStarter(bundled)
    }

    private fun saveFreshStarter(choose: (HomeConfiguration) -> HomeConfiguration = { it }) {
        save(
            choose(loadFreshStarterConfiguration()),
            DikcizUndoContext.system(
                "freshStarterSeed", skipJournalReason = "seed",
            ),
        )
        // N6: the fresh shape differs from the bundled
        // asset, so it is not a pristine bundled starter:
        // marking it pristine would let a future bundled
        // config.json change reconcile it back to the old
        // bundled shape, transforming an existing config.
        writeStarterIdentity(
            bundledStarterDigest(), isPristine = false,
        )
        requestFreshOrganize()
    }

    /**
     * DW-8: a Home just written from the fresh starter still
     * has no categories; the activity files the installed apps
     * once, off the main thread, after it first loads it.
     * Staged and test trees are not the live Home.
     */
    private fun requestFreshOrganize() {
        val live = context ?: return
        if (environment.isOverrideRoot) return
        DikcizWalkthroughStore.requestFreshOrganize(live)
    }

    private fun saveBundledStarter() {
        save(
            loadBundledConfiguration(),
            DikcizUndoContext.system("bundledStarterSeed", skipJournalReason = "seed"),
        )
        writeStarterIdentity(bundledStarterDigest(), isPristine = true)
    }

    /**
     * The public tree is seeded once and then owned by the user, so a newer build would
     * otherwise keep rendering a home produced by an older bundled starter forever. Replace
     * it only while it is still untouched, so a customised home is never silently discarded.
     */
    private fun reconcileBundledStarter() {
        val state = bundledStarterState()
        if (state.matchesPackagedStarter) {
            return
        }
        if (!state.isPristine) {
            return
        }
        saveBundledStarter()
    }

    private fun readStarterIdentity(): StarterIdentity? {
        if (!starterIdentityFile.isFile ||
            starterIdentityFile.length() > MAXIMUM_STARTER_IDENTITY_BYTES
        ) {
            return null
        }
        return try {
            val document = JSONObject(starterIdentityFile.readText(StandardCharsets.UTF_8))
            StarterIdentity(
                digest = document.getString(STARTER_DIGEST_KEY),
                isPristine = document.getBoolean(STARTER_PRISTINE_KEY),
            )
        } catch (_: JSONException) {
            null
        } catch (_: java.io.IOException) {
            null
        }
    }

    private fun writeStarterIdentity(digest: String, isPristine: Boolean) {
        val document = JSONObject()
            .put(STARTER_DIGEST_KEY, digest)
            .put(STARTER_PRISTINE_KEY, isPristine)
        try {
            writeAtomicFile(starterIdentityFile, document.toString())
        } catch (_: HomeConfigException) {
            // The starter marker is a recovery hint. A home that saved correctly must not
            // fail because the hint could not be written.
        }
    }

    private fun bundledStarterDigest(): String {
        return DikcizCanonicalJson.sha256Hex(
            readBundledConfiguration().toByteArray(StandardCharsets.UTF_8),
        )
    }

    private data class StarterIdentity(
        val digest: String,
        val isPristine: Boolean,
    )

    fun resetToBundledConfiguration(
        currentConfiguration: HomeConfiguration?,
        undo: DikcizUndoContext,
    ): HomeConfiguration {
        requireSharedStorageAccess()
        // Review NB8: a stale clean in-memory model must not
        // bypass the discard gate; probe disk when it shows no
        // quarantine.
        val current = if (
            currentConfiguration == null ||
            currentConfiguration.quarantineReport.isEmpty
        ) {
            runCatching { loadConfigurationTree(ConfigParseMode.QUARANTINE) }
                .getOrNull() ?: currentConfiguration
        } else {
            currentConfiguration
        }
        if (current != null && !current.quarantineReport.isEmpty) {
            requireQuarantineDiscardAuthority(undo, undo.discardQuarantined)
            // Save gate archives discarded raw data once.
        }
        // PL-5.10: reset produces the exact same start Home as a fresh install.
        val bundledConfiguration = loadFreshStarterConfiguration()
        val configuration = currentConfiguration?.copy(
            limits = bundledConfiguration.limits,
            launcherBackground = bundledConfiguration.launcherBackground,
            homePageID = bundledConfiguration.homePageID,
            selectedPageID = bundledConfiguration.selectedPageID,
            selectedThemeID = bundledConfiguration.selectedThemeID,
            styleDefaults = bundledConfiguration.styleDefaults,
            nativeGrid = bundledConfiguration.nativeGrid,
            chrome = bundledConfiguration.chrome,
            frecency = bundledConfiguration.frecency,
            gestures = bundledConfiguration.gestures,
            searchProviders = bundledConfiguration.searchProviders,
            profiles = bundledConfiguration.profiles,
            categories = bundledConfiguration.categories,
            appearance = bundledConfiguration.appearance,
            appNames = bundledConfiguration.appNames,
            drawer = bundledConfiguration.drawer,
            categoryOrganization = bundledConfiguration.categoryOrganization,
            drawerOrganization = bundledConfiguration.drawerOrganization,
            drawerNavigation = bundledConfiguration.drawerNavigation,
            knownApps = bundledConfiguration.knownApps,
            embeddingStudent =
                bundledConfiguration.embeddingStudent,
            // Reset is Fresh: the bundled stamp (applied,
            // notice done) replaces any previous one.
            launcherNamespaces =
                bundledConfiguration.launcherNamespaces,
            pages = bundledConfiguration.pages,
            quarantinedPages = emptyList(),
            quarantinedNamespaces = emptyList(),
            quarantinedSelectionState = null,
        ) ?: bundledConfiguration
        save(configuration, undo, knownBefore = current)
        requestFreshOrganize()
        htmlWidgetLibrary.installBundledPackages()
        return configuration
    }

    /**
     * Explicit bundled-library maintenance (picker refresh, reset,
     * post-first-frame background pass). Never throws; failures
     * land in [LibraryQuarantineReport].
     */
    fun installBundledPackages() {
        if (!hasSharedStorageAccess()) return
        // Last-good read-only (B1): library maintenance writes the
        // live tree, so it waits until the fallback clears. The
        // never-throw contract is preserved by skipping, and the
        // next picker/maintenance pass after recovery re-runs it.
        if (DikcizLastGoodGuard.isActive && !environment.isOverrideRoot) return
        runCatching { ensurePublicDirectory(widgetLibraryDirectory, WIDGET_LIBRARY_DIRECTORY_NAME) }
        htmlWidgetLibrary.installBundledPackages()
    }

    fun htmlWidgetPackages(): List<DikcizHtmlWidgetPackage> {
        requireSharedStorageAccess()
        // Picker/command surface, not the load path: seeding here
        // preserves the always-seeded guarantee without putting
        // maintenance back on cold start. Never throws. While the
        // last-good fallback is active this is a pure read: the
        // seeding write waits for recovery (B1).
        if (!DikcizLastGoodGuard.isActive || environment.isOverrideRoot) {
            htmlWidgetLibrary.installBundledPackages()
        }
        return htmlWidgetLibrary.listPackages()
    }

    fun loadHtmlWidgetPackage(packageID: String): DikcizHtmlWidgetPackage {
        requireSharedStorageAccess()
        return htmlWidgetLibrary.loadPackage(packageID)
    }

    fun saveHtmlWidgetPackage(
        widget: HtmlHomeWidget,
        packageID: String,
    ): DikcizHtmlWidgetPackage {
        requireSharedStorageAccess()
        if (!environment.isOverrideRoot) {
            DikcizLastGoodGuard.requireWritable("widget library save")
        }
        return htmlWidgetLibrary.savePackage(widget, packageID)
    }

    /**
     * The one structural-mutation choke point. [undo] is required with
     * no default so every call site names its actor/command/origin
     * (design §3.4): structural changes are journal-first two-phase
     * (prepared pre-image fsynced before the tree write, then marked
     * committed), CAS-checked when the context carries an expected
     * revision, and refused with `undo_unavailable` when the
     * pre-image exceeds the journal cap unless the owner explicitly
     * allows proceeding without undo. Pure runtime-state churn
     * (structural revision unchanged) writes without an entry.
     * Seed/migration/staging saves pass a skip reason and never
     * journal. Saving never pins activation units (B1).
     */
    fun save(
        configuration: HomeConfiguration,
        undo: DikcizUndoContext,
        knownBefore: HomeConfiguration? = null,
        journalWholeDocument: Boolean = false,
    ) = withConfigurationLock {
        requireLastGoodWritable(undo)
        saveStoredConfiguration(
            configuration,
            undo,
            knownBefore,
            journalWholeDocument,
        )
    }

    /**
     * Last-good read-only gate (B1) at the one structural-mutation
     * choke point: UI edits, settings dialogs and MCP config
     * writes all land here, so none of them can overwrite the
     * corrupt live tree from the snapshot without the explicit
     * Keep confirmation. Exempt, by construction not by actor
     * claim: staged/override trees (backup preview, tests — not
     * the live home), the explicit Keep write
     * ([DikcizLastGoodGuard.withExplicitRecovery]), and load-time
     * system migrations, which only run over a live tree that just
     * parsed cleanly and are part of that load succeeding (the
     * fallback clears when it renders). Seed saves are NOT exempt:
     * a vanished config file must not silently re-seed over the
     * fallback either.
     */
    private fun requireLastGoodWritable(undo: DikcizUndoContext) {
        if (environment.isOverrideRoot) return
        if (undo.actorKind == "system" &&
            undo.commandType in LAST_GOOD_EXEMPT_SYSTEM_COMMANDS
        ) {
            return
        }
        DikcizLastGoodGuard.requireWritable("configuration save")
    }

    // detekt: cleanup-rethrow - any tree-write failure restores the pre-image (or leaves the journal entry for startup recovery), then rethrows
    @Suppress("TooGenericExceptionCaught")
    private fun saveStoredConfiguration(
        inputConfiguration: HomeConfiguration,
        undo: DikcizUndoContext,
        knownBefore: HomeConfiguration?,
        journalWholeDocument: Boolean = false,
    ) {
        requireSharedStorageAccess()
        // P1.5 effect-based discard gate (RB5/RB8) at the one save
        // choke point: any save whose effect drops or overwrites
        // quarantined raw data needs owner authority + explicit
        // discard, and archives the raw data first. Dirty
        // quarantined namespaces are stripped from the saved model
        // once discard is authorised so the raw value is not
        // re-emitted over the owner's new value.
        val effectiveBefore = knownBefore ?: if (
            !environment.isOverrideRoot && undo.skipJournalReason == null &&
            configurationFile.isFile
        ) {
            runCatching { loadConfigurationTree(ConfigParseMode.QUARANTINE) }
                .getOrNull()
        } else {
            null
        }
        // RB6: external fix between load and save aborts before
        // the discard gate can archive/overwrite it, including
        // quarantined -> clean transition saves (review B6).
        if (!environment.isOverrideRoot &&
            undo.skipJournalReason == null
        ) {
            effectiveBefore?.let { requireQuarantineFresh(it) }
        }
        val configuration = enforceQuarantineDiscardGate(
            inputConfiguration,
            effectiveBefore,
            undo,
        )
        validateConfiguration(configuration)
        val serializedConfiguration = serializeConfiguration(configuration)
        val configurationBytes = serializedConfiguration.toByteArray(StandardCharsets.UTF_8)
        if (configurationBytes.size > configuration.limits.maxConfigBytes) {
            throw HomeConfigException(
                "${CONFIGURATION_FILE_NAME} exceeds its configured maxConfigBytes limit",
            )
        }
        ensureConfigurationDirectory()
        if (!configuration.quarantineReport.isEmpty ||
            (!journalWholeDocument &&
                effectiveBefore?.quarantineReport?.isEmpty == false)
        ) {
            // RB6 clobber guard + RB3 Gate 1/3: quarantined-era
            // Class-A saves bypass the external-edit journal (the
            // freshness check replaces it), never journal a clean
            // pre-image that would prune raw files on undo, and
            // write the undo barrier instead.
            requireQuarantineFresh(configuration)
            effectiveBefore?.let { requireQuarantineFresh(it) }
            val afterDocument = JSONObject(serializedConfiguration)
            val afterRevision =
                DikcizCanonicalJson.structuralRevision(afterDocument)
            val beforeDocument = currentDocumentOrNull()
            if (undo.expectedRevision != null) {
                val beforeRevision = beforeDocument?.let {
                    DikcizCanonicalJson.structuralRevision(it)
                }
                if (undo.expectedRevision != beforeRevision) {
                    throw DikcizUndoException(
                        "revision_conflict",
                        "Configuration changed since the expected revision; re-read and retry",
                    )
                }
            }
            val rawSnapshot = snapshotRawManifests()
            try {
                writeConfigurationTree(configuration)
            } catch (failure: Exception) {
                restoreRawManifests(rawSnapshot)
                throw failure
            }
            markStarterSuperseded()
            DikcizUndo.suppressedExternalRevision = afterRevision
            if (!environment.isOverrideRoot && undo.skipJournalReason == null) {
                runCatching {
                    DikcizUndo.attach(environment.appPrivateFilesDir)
                        .writeQuarantineBarrier(
                            beforeDocument ?: afterDocument,
                            afterRevision,
                        )
                }
            }
            return
        }
        if (environment.isOverrideRoot || undo.skipJournalReason != null) {
            writeConfigurationTree(configuration)
            markStarterSuperseded()
            return
        }
        val afterDocument = JSONObject(serializedConfiguration)
        val afterRevision = DikcizCanonicalJson.structuralRevision(afterDocument)
        // Runtime churn fast path: caller knows the previous model and
        // structure is unchanged, so no journal entry for this save.
        // The disk is still checked first: if it diverged from
        // knownBefore (external edit, or an internal save this model
        // missed), this write would destroy that disk document, and
        // no main journal entry follows to preserve it. The disk
        // document itself is therefore journaled as the pre-image
        // (after-revision = this save) before overwriting, so the
        // divergence stays undoable instead of surviving only as a
        // hash in a knownBefore -> disk history entry.
        if (knownBefore != null && undo.expectedRevision == null &&
            DikcizCanonicalJson.structuralRevision(configurationDocument(knownBefore)) ==
            afterRevision
        ) {
            journalExternalEditBeforeOverwrite(knownBefore, undo, overwritingRevision = afterRevision)
            writeConfigurationTree(configuration)
            markStarterSuperseded()
            DikcizUndo.suppressedExternalRevision = afterRevision
            return
        }
        val beforeDocument = currentDocumentOrNull()
        if (beforeDocument == null) {
            if (undo.expectedRevision != null) {
                throw DikcizUndoException(
                    "revision_conflict",
                    "Current configuration is unreadable; expected revision cannot be verified",
                )
            }
            // First save, or a recovery save over an unreadable tree:
            // no pre-image exists to journal. Proceed (recovery must
            // not be blocked) and leave an audit trace of the gap.
            val existedBefore = configurationFile.exists()
            writeConfigurationTree(configuration)
            markStarterSuperseded()
            DikcizUndo.suppressedExternalRevision = afterRevision
            if (existedBefore && context != null) {
                DikcizAudit.recordSystemEvent("undoPreimageUnavailable", undo.commandType)
            }
            return
        }
        val beforeRevision = DikcizCanonicalJson.structuralRevision(beforeDocument)
        if (knownBefore != null && undo.expectedRevision == null) {
            // Stale-model structural save: if the disk diverged from
            // the caller's model, that divergence is an external edit
            // (or an internal save the model missed). Journal it as
            // its own external entry first so history reads
            // knownBefore -> external -> this mutation, instead of
            // folding the external edit into this actor's entry.
            journalExternalEditBeforeOverwrite(knownBefore, undo, beforeDocument)
        }
        if (undo.expectedRevision != null && undo.expectedRevision != beforeRevision) {
            throw DikcizUndoException(
                "revision_conflict",
                "Configuration changed since the expected revision; re-read and retry",
            )
        }
        if (beforeRevision == afterRevision) {
            writeConfigurationTree(configuration)
            markStarterSuperseded()
            DikcizUndo.suppressedExternalRevision = afterRevision
            return
        }
        val journal = DikcizUndo.attach(environment.appPrivateFilesDir)
        val entry = try {
            journal.prepare(undo, beforeDocument, afterRevision)
        } catch (exception: DikcizUndoException) {
            if (exception.code == "undo_unavailable" && undo.owner && undo.allowWithoutUndo) {
                null
            } else {
                throw exception
            }
        }
        val rawSnapshot = snapshotRawManifests()
        try {
            writeConfigurationTree(configuration)
        } catch (failure: Exception) {
            // Quarantined raw manifests restore byte-identically;
            // a clean pre-image rewrite must never prune them (B6).
            restoreRawManifests(rawSnapshot)
            // Partial tree possible: restore the pre-image immediately
            // and mark recovered; if that fails, leave the prepared
            // entry for startup recovery and surface the failure.
            // Over a quarantined before-tree (whole-document replace)
            // the clean pre-image rewrite would prune raw files, so
            // raw manifests alone are restored (review B6).
            if (entry != null &&
                effectiveBefore?.quarantineReport?.isEmpty == false
            ) {
                // Review ND3: no lingering prepared entry for
                // startup recovery to replay over a healed tree.
                runCatching {
                    journal.mark(entry, DikcizUndoJournal.STATE_ABORTED)
                }
            }
            if (entry != null &&
                effectiveBefore?.quarantineReport?.isEmpty != false
            ) {
                val restored = runCatching {
                    writeConfigurationTree(
                        parseConfiguration(beforeDocument.toString(JSON_INDENTATION_SPACES)),
                    )
                }.isSuccess
                if (restored) {
                    runCatching {
                        journal.mark(entry, DikcizUndoJournal.STATE_RECOVERED)
                    }
                    DikcizUndo.suppressedExternalRevision = beforeRevision
                }
            }
            throw failure
        }
        markStarterSuperseded()
        DikcizUndo.suppressedExternalRevision = afterRevision
        entry?.let { journal.mark(it, DikcizUndoJournal.STATE_COMMITTED) }
        // Change feed (T2): structural saves are journal-always events
        // with metadata only. Emitted after commit, never on failure.
        context?.let { liveContext ->
            DikcizChangeFeed.configChanged(
                liveContext, undo.actorLabel, undo.commandType, beforeRevision,
                afterRevision, entry?.undoId, configuration.pages.size,
                configuration.pages.sumOf { it.widgets.size },
            )
        }
    }

    /** Expanded current document, or null when absent/unreadable. */
    fun currentDocumentOrNull(): JSONObject? {
        if (!configurationFile.isFile) return null
        return runCatching {
            configurationDocument(loadConfigurationTree(ConfigParseMode.QUARANTINE))
        }.getOrNull()
    }

    /**
     * Journal an external edit sitting on disk that the caller's
     * [knownBefore] model does not reflect, before a save overwrites
     * it. The external entry's pre-image is the caller's model and
     * its after-revision is the disk revision, so the edit stays
     * undoable after the overwrite. An unreadable disk tree, or a
     * pre-image over the journal cap, refuses the save (unless the
     * owner explicitly allowed proceeding without undo): destroying
     * an unjournaled external edit is not an option. A disk revision
     * matching the single-use internal-save suppression is our own
     * write, not an external edit, and consumes the suppression.
     * When [overwritingRevision] is set no main journal entry
     * follows, so the disk document itself becomes the pre-image
     * (suppression included) instead of only its hash surviving.
     */
    private fun journalExternalEditBeforeOverwrite(
        knownBefore: HomeConfiguration,
        undo: DikcizUndoContext,
        diskDocument: JSONObject? = currentDocumentOrNull(),
        overwritingRevision: String? = null,
    ) {
        val knownDocument = configurationDocument(knownBefore)
        val knownRevision = DikcizCanonicalJson.structuralRevision(knownDocument)
        if (diskDocument == null) {
            if (configurationFile.exists()) {
                if (undo.owner && undo.allowWithoutUndo) return
                throw DikcizUndoException(
                    "revision_conflict",
                    "Configuration on disk is unreadable and may hold an external " +
                        "edit; refusing to overwrite it without a journal pre-image",
                )
            }
            return
        }
        val diskRevision = DikcizCanonicalJson.structuralRevision(diskDocument)
        if (diskRevision == knownRevision) return
        val suppressedInternalSave =
            DikcizUndo.consumeSuppressedExternalRevision(diskRevision)
        if (overwritingRevision != null) {
            // No main entry will preserve the disk document, and
            // the suppression branch is no exception: a suppressed
            // internal save overwritten by a stale model is just as
            // destroyed as an external edit. Journal the disk
            // document as pre-image either way; only attribution
            // differs.
            if (!DikcizUndo.shouldJournalDiskBeforeOverwrite(
                    diskRevision, overwritingRevision,
                )
            ) {
                return
            }
            val preserved = DikcizUndo.attach(environment.appPrivateFilesDir).appendCommitted(
                if (suppressedInternalSave) {
                    DikcizUndoContext(
                        actorLabel = "system:configOverwrite",
                        actorKind = "system",
                        commandType = "externalEdit",
                        summary = "Internal configuration save overwritten " +
                            "by a stale-model save; disk document preserved",
                    )
                } else {
                    DikcizUndoContext(
                        actorLabel = "externalFile:config",
                        actorKind = "externalFile",
                        commandType = "externalEdit",
                        summary = "External configuration edit overwritten " +
                            "by a stale-model save; disk document preserved",
                    )
                },
                diskDocument,
                overwritingRevision,
            )
            if (preserved == null && !(undo.owner && undo.allowWithoutUndo)) {
                throw DikcizUndoException(
                    "undo_unavailable",
                    "Diverged configuration on disk could not be journaled; " +
                        "refusing to overwrite it. The owner may retry with " +
                        "allowWithoutUndo=true.",
                )
            }
            return
        }
        if (suppressedInternalSave) return
        val entry = DikcizUndo.attach(environment.appPrivateFilesDir).appendCommitted(
            DikcizUndoContext(
                actorLabel = "externalFile:config",
                actorKind = "externalFile",
                commandType = "externalEdit",
                summary = "External configuration file edit",
            ),
            knownDocument,
            diskRevision,
        )
        if (entry == null && !(undo.owner && undo.allowWithoutUndo)) {
            throw DikcizUndoException(
                "undo_unavailable",
                "External configuration edit could not be journaled; " +
                    "refusing to overwrite it. The owner may retry with " +
                    "allowWithoutUndo=true.",
            )
        }
    }

    /**
     * Startup crash recovery for prepared undo entries (design §3.4).
     * Runs before the home renders. Only the newest prepared entry
     * may restore its pre-image (selected page re-added); a newer
     * committed entry supersedes recovery entirely so a stale
     * prepared entry never rolls back over committed state. A failed
     * restore throws so the caller enters its configuration error
     * path instead of rendering a mixed tree.
     */
    fun recoverUndoJournal(): String? = withConfigurationLock {
        if (environment.isOverrideRoot) return@withConfigurationLock null
        // RB3 Gate 2: never replay a clean pre-image over a
        // quarantined live tree on boot; defer until resolution.
        val probe = if (configurationFile.isFile) {
            runCatching { loadConfigurationTree(ConfigParseMode.QUARANTINE) }
                .getOrNull()
        } else {
            null
        }
        if (probe != null && !probe.quarantineReport.isEmpty) {
            return@withConfigurationLock "deferred_quarantine: undo journal " +
                "recovery deferred while ${probe.quarantineReport.count} " +
                "broken item(s) are set aside"
        }
        val journal = DikcizUndo.attach(environment.appPrivateFilesDir)
        val currentRevision = currentDocumentOrNull()
            ?.let { DikcizCanonicalJson.structuralRevision(it) }
        DikcizUndoRecovery.recover(journal, currentRevision) { _, document ->
            val recovered = parseConfigurationWithMigration(
                document.toString(JSON_INDENTATION_SPACES),
            )
            DikcizCategoriesWidgetMigration.archiveDroppedWidgets(
                environment.appPrivateFilesDir,
                recovered.migration,
            )
            writeConfigurationTree(
                DikcizCategoriesWidgetMigration.applyMigration(
                    recovered.configuration,
                    recovered.migration,
                ),
            )
        }
    }

    /**
     * Journal an external-file edit observed on reload: the previously
     * loaded configuration is the pre-image. Internal saves set the
     * single-use suppressed revision so their own reload is not
     * double-journaled; the suppression is consumed (or cleared as
     * stale) on the first reload that observes a structural change,
     * so it can never swallow a later external edit landing on the
     * same revision. Activation pins are untouched: journaling never
     * reactivates.
     */
    fun journalExternalEdit(
        previous: HomeConfiguration,
        current: HomeConfiguration,
    ) {
        if (environment.isOverrideRoot) return
        val beforeDocument = configurationDocument(previous)
        val afterRevision = DikcizCanonicalJson.structuralRevision(
            configurationDocument(current),
        )
        val beforeRevision = DikcizCanonicalJson.structuralRevision(beforeDocument)
        if (beforeRevision == afterRevision) return
        if (DikcizUndo.consumeSuppressedExternalRevision(afterRevision)) return
        val entry = DikcizUndo.attach(environment.appPrivateFilesDir).appendCommitted(
            DikcizUndoContext(
                actorLabel = "externalFile:config",
                actorKind = "externalFile",
                commandType = "externalEdit",
                summary = "External configuration file edit",
            ),
            beforeDocument,
            afterRevision,
        )
        context?.let { liveContext ->
            DikcizChangeFeed.configChanged(
                liveContext, "externalFile:config", "externalEdit", beforeRevision,
                afterRevision, entry?.undoId, current.pages.size,
                current.pages.sumOf { it.widgets.size },
            )
        }
    }

    /**
     * A selection changes only the root manifest, so it must not rewrite every public
     * page and widget documents before the destination renders.
     */
    fun saveSelectedPage(configuration: HomeConfiguration) = withConfigurationLock {
        // Page selection is a live-tree write like any other (B1):
        // swiping pages on the read-only snapshot must not rewrite
        // the manifest of the corrupt tree.
        if (!environment.isOverrideRoot) {
            DikcizLastGoodGuard.requireWritable("selected-page save")
        }
        val latest = loadOrCreate()
        // RB6: an explicit selection sticks even when it names the
        // fallback page, so the original quarantined selection is
        // no longer re-emitted.
        val selectionState = latest.quarantinedSelectionState?.copy(
            selectionExplicitlyChanged = true,
        )
        saveSelectedPageManifest(
            latest.copy(
                selectedPageID = configuration.selectedPageID,
                quarantinedSelectionState = selectionState,
            ),
        )
    }

    private fun saveSelectedPageManifest(configuration: HomeConfiguration) {
        requireSharedStorageAccess()
        if (!configuration.quarantineReport.isEmpty) {
            requireQuarantineFresh(configuration)
        }
        if (configuration.pages.none { page -> page.id == configuration.selectedPageID }) {
            throw HomeConfigException(SELECTED_PAGE_ID_MISSING_MESSAGE)
        }
        val manifest = serializeManifest(configuration)
        if (manifest.toByteArray(StandardCharsets.UTF_8).size > configuration.limits.maxConfigBytes) {
            throw HomeConfigException(
                "${CONFIGURATION_FILE_NAME} exceeds its configured maxConfigBytes limit",
            )
        }
        ensureConfigurationDirectory()
        writeAtomicFileIfChanged(configurationFile, manifest)
        markStarterSuperseded()
    }

    private fun markStarterSuperseded() {
        val recorded = readStarterIdentity() ?: return
        if (!recorded.isPristine) {
            return
        }
        writeStarterIdentity(recorded.digest, isPristine = false)
    }



    fun readLoggingConfiguration(): DikcizLoggingConfiguration {
        requireSharedStorageAccess()
        return readJsonDocument(configurationFile, CONFIGURATION_FILE_NAME).parseLogging()
    }

    /** App-private tree-complete last-good snapshot (P1-T3). */
    val lastGoodSnapshotFile: File
        get() = File(environment.appPrivateFilesDir, LAST_GOOD_SNAPSHOT_FILE_NAME)

    /**
     * Persist the expanded canonical document of a configuration
     * that has just rendered cleanly for the user. Provenance
     * invariant: callers invoke this ONLY after a clean,
     * user-rendered first-frame home load — never from a
     * background/MCP write path — so the snapshot always describes
     * a home the owner actually saw working. The SHA-256 stamp is
     * corruption detection, not tamper-proofing (NB2). Atomic
     * temp+rename via [DikcizAtomicFiles]; unchanged documents are
     * not rewritten. Never throws into the render path.
     */
    fun recordRenderedLastGood(configuration: HomeConfiguration): Boolean =
        runCatching {
            // Provenance (B1): the snapshot itself is never a
            // "clean rendered load" worth re-recording.
            if (DikcizLastGoodGuard.isActive) return@runCatching false
            // Dual last-good guard (B13): a quarantined render is
            // not a clean home worth snapshotting.
            if (!configuration.quarantineReport.isEmpty) {
                return@runCatching false
            }
            val document = configurationDocument(configuration)
            val canonical = DikcizCanonicalJson.canonicalize(document)
            val existing = readLastGoodDocument()
            if (existing != null &&
                DikcizCanonicalJson.canonicalize(existing) == canonical
            ) {
                return@runCatching true
            }
            val wrapper = JSONObject()
                .put(LAST_GOOD_VERSION_KEY, LAST_GOOD_VERSION)
                .put(
                    LAST_GOOD_SHA256_KEY,
                    DikcizCanonicalJson.sha256Hex(
                        canonical.toByteArray(StandardCharsets.UTF_8),
                    ),
                )
                .put(LAST_GOOD_DOCUMENT_KEY, document)
            DikcizAtomicFiles.write(
                lastGoodSnapshotFile,
                wrapper.toString().toByteArray(StandardCharsets.UTF_8),
            )
            true
        }.getOrDefault(false)

    /**
     * Validated last-good document, or null when absent, corrupt,
     * checksum-mismatched, or no longer a valid configuration.
     */
    fun readLastGoodDocument(): JSONObject? {
        val file = lastGoodSnapshotFile
        if (!DikcizAtomicFiles.exists(file)) return null
        if (file.length() > MAXIMUM_CONFIGURATION_DOCUMENT_BYTES * 2L) return null
        return runCatching {
            val wrapper = JSONObject(
                DikcizAtomicFiles.readBounded(
                    file,
                    MAXIMUM_CONFIGURATION_DOCUMENT_BYTES * 2,
                ).toString(StandardCharsets.UTF_8),
            )
            if (wrapper.optInt(LAST_GOOD_VERSION_KEY, -1) != LAST_GOOD_VERSION) {
                return@runCatching null
            }
            val document = wrapper.optJSONObject(LAST_GOOD_DOCUMENT_KEY)
                ?: return@runCatching null
            val expected = wrapper.optString(LAST_GOOD_SHA256_KEY)
            val actual = DikcizCanonicalJson.sha256Hex(
                DikcizCanonicalJson.canonicalize(document)
                    .toByteArray(StandardCharsets.UTF_8),
            )
            if (expected != actual) null else document
        }.getOrNull()
    }

    fun readLastGoodConfiguration(): HomeConfiguration? {
        val document = readLastGoodDocument() ?: return null
        return try {
            validateConfigurationDocument(document)
        // detekt: invalid last-good document means no fallback; fatal panel is the disposition
        } catch (ignored: HomeConfigException) {
            null
        }
    }

    /** Last-good configuration, or a structured failure for the panel. */
    fun requireLastGoodConfiguration(): HomeConfiguration =
        readLastGoodConfiguration() ?: throw HomeConfigException(
            "No valid last-good snapshot is available " +
                "(${lastGoodSnapshotFile.absolutePath} missing or damaged)",
        )

    /**
     * Promote the last-good document to the live tree through the
     * normal strict replace path (undo journal included whenever a
     * readable pre-image exists).
     */
    fun keepLastGoodPermanently(undo: DikcizUndoContext): HomeConfiguration {
        val document = readLastGoodDocument()
            ?: throw HomeConfigException(
                "No valid last-good snapshot is available to keep",
            )
        // The one explicit recovery write the read-only guard
        // admits; undo journaling inside the strict replace path
        // is unchanged, so Keep stays undoable whenever a readable
        // pre-image exists.
        // Replace save gate archives discarded raw data once.
        return DikcizLastGoodGuard.withExplicitRecovery {
            replaceConfigurationDocument(
                document,
                undo.copy(discardQuarantined = true),
                discardQuarantined = true,
            )
        }
    }

    fun readConfigurationDocument(): JSONObject {
        val configuration = loadOrCreate()
        return configurationDocument(configuration)
    }

    fun configurationDocument(configuration: HomeConfiguration): JSONObject =
        JSONObject(serializeConfiguration(configuration))

    fun hasSameSerializedConfiguration(
        first: HomeConfiguration,
        second: HomeConfiguration,
    ): Boolean = serializeConfiguration(first) == serializeConfiguration(second) &&
        first.quarantineDigest() == second.quarantineDigest()

    fun hasSameStaticConfiguration(
        first: HomeConfiguration,
        second: HomeConfiguration,
    ): Boolean = serializeConfiguration(first.withoutRuntimeState()) ==
        serializeConfiguration(second.withoutRuntimeState()) &&
        first.quarantineDigest() == second.quarantineDigest()

    /**
     * Dry-run validation of a complete configuration document: the same
     * strict parse, model validation and size limits [replaceConfigurationDocument]
     * applies, without saving or touching the running home. Storage access
     * is not required, so this also works while safe mode or a storage
     * error blocks the saved configuration.
     */
    fun validateConfigurationDocument(document: JSONObject): HomeConfiguration =
        validateConfigurationDocumentWithMigration(document).configuration

    /**
     * Pure [validateConfigurationDocument] plus the
     * categories-widget migration the document would produce
     * (DW-1): no archive, no save, no grouped-mode rewrite.
     * Callers that report or apply the migration use this.
     */
    fun validateConfigurationDocumentWithMigration(
        document: JSONObject,
    ): ConfigLoadResult {
        val serializedConfiguration = document.toString(JSON_INDENTATION_SPACES)
        if (serializedConfiguration.toByteArray(StandardCharsets.UTF_8).size > MAXIMUM_CONFIGURATION_DOCUMENT_BYTES) {
            throw HomeConfigException(
                "$CONFIGURATION_FILE_NAME exceeds the $MAXIMUM_CONFIGURATION_DOCUMENT_BYTES-byte recovery limit",
            )
        }
        val parsed = parseConfigurationWithMigration(serializedConfiguration)
        val configuration = parsed.configuration
        validateConfiguration(configuration)
        if (serializeConfiguration(configuration).toByteArray(StandardCharsets.UTF_8).size >
            configuration.limits.maxConfigBytes
        ) {
            throw HomeConfigException(
                "$CONFIGURATION_FILE_NAME exceeds its configured maxConfigBytes limit",
            )
        }
        return parsed
    }

    fun replaceConfigurationDocument(
        document: JSONObject,
        undo: DikcizUndoContext,
        discardQuarantined: Boolean = false,
    ): HomeConfiguration =
        replaceConfigurationDocumentWithMigration(
            document, undo, discardQuarantined,
        ).configuration

    /**
     * Whole-document replace (configReplace, undo apply,
     * last-good keep) with the DW-1 migration: legacy
     * categories widgets in the incoming document are
     * dropped, archived to private storage before the save
     * prunes them, and grouped browsing is enabled when an
     * enabled widget migrated and no mode was chosen. A
     * staged (override-root) replace never archives into
     * live private storage.
     */
    fun replaceConfigurationDocumentWithMigration(
        document: JSONObject,
        undo: DikcizUndoContext,
        discardQuarantined: Boolean = false,
    ): ConfigLoadResult {
        requireSharedStorageAccess()
        // Class C (RB5/RB8): replacing the whole document over a
        // quarantined disk discards raw data, so it needs owner
        // authority + explicit discard, archiving raw first. A
        // still-fatal disk (corrupt root) has no quarantine report
        // and stays a recovery write.
        val probe = if (!environment.isOverrideRoot && configurationFile.isFile) {
            runCatching { loadConfigurationTree(ConfigParseMode.QUARANTINE) }
                .getOrNull()
        } else {
            null
        }
        val discarding = probe != null && !probe.quarantineReport.isEmpty
        if (discarding) {
            requireQuarantineDiscardAuthority(
                undo,
                discardQuarantined || undo.discardQuarantined,
            )
            // Save gate archives discarded raw data once.
        }
        val serializedConfiguration = document.toString(JSON_INDENTATION_SPACES)
        if (serializedConfiguration.toByteArray(StandardCharsets.UTF_8).size > MAXIMUM_CONFIGURATION_DOCUMENT_BYTES) {
            throw HomeConfigException(
                "$CONFIGURATION_FILE_NAME exceeds the $MAXIMUM_CONFIGURATION_DOCUMENT_BYTES-byte recovery limit",
            )
        }
        val parsed = parseConfigurationWithMigration(serializedConfiguration)
        // D29-8: undo, configReplace and last-good recovery
        // all land here. Keep the current stamp and ignore
        // one in the incoming document, so it cannot be
        // forged or cleared by a whole-document write.
        // Restore does not use this path; it adjusts the
        // staged stamp itself (DikcizBackups).
        val carried = when {
            probe != null ->
                DikcizSmartDefaultsMigration.carryStamp(
                    probe, parsed.configuration,
                )
            // No readable current config (missing or
            // corrupt root): there is no current stamp to
            // keep, so an incoming one is still ignored,
            // never adopted. Staged (override-root)
            // replaces are internal restore plumbing and
            // keep the staged document as staged.
            environment.isOverrideRoot ->
                parsed.configuration
            else -> DikcizSmartDefaultsMigration.withoutStamp(
                parsed.configuration,
            )
        }
        val configuration = DikcizCategoriesWidgetMigration.applyMigration(
            carried,
            parsed.migration,
        )
        if (!parsed.migration.isEmpty && !environment.isOverrideRoot) {
            DikcizCategoriesWidgetMigration.archiveDroppedWidgets(
                environment.appPrivateFilesDir,
                parsed.migration,
            )
        }
        save(
            configuration,
            if (discarding) undo.copy(discardQuarantined = true) else undo,
            knownBefore = probe,
            journalWholeDocument = true,
        )
        if (discarding && probe != null) {
            deleteQuarantinedRaw(probe, configuration)
        }
        return ConfigLoadResult(configuration, parsed.migration)
    }













    fun configurationWatchDirectories(configuration: HomeConfiguration): List<File> {
        return buildList {
            add(configurationFile.parentFile ?: return@buildList)
            add(pagesDirectory)
            add(themeDirectory)
            add(wallpaperDirectory)
            add(fontDirectory)
            configuration.pages.forEach { page ->
                val pageDirectory = pageDirectory(page.id)
                add(pageDirectory)
                add(widgetDirectory(page.id))
                page.widgets.filterIsInstance<HtmlHomeWidget>().forEach { widget ->
                    addAll(htmlWidgetStates.watchDirectories(page.id, widget.id))
                }
                // Quarantined state dirs are watched so an external
                // fix triggers auto-reload (B11).
                page.widgets.filterIsInstance<QuarantinedHomeWidget>()
                    .forEach { widget ->
                        widget.rawStateRelativeDir?.let { relative ->
                            add(File(configurationDirectory, relative))
                        }
                    }
                page.quarantinedUnplacedWidgets.forEach { widget ->
                    widget.rawStateRelativeDir?.let { relative ->
                        add(File(configurationDirectory, relative))
                    }
                }
            }
            configuration.quarantinedPages.forEach { page ->
                add(File(configurationDirectory, page.rawRelativeDir))
                add(
                    File(
                        File(configurationDirectory, page.rawRelativeDir),
                        WIDGETS_DIRECTORY_NAME,
                    ),
                )
            }
        }.distinctBy(File::getAbsolutePath)
    }

    private fun requireSharedStorageAccess() {
        if (!hasSharedStorageAccess()) {
            throw HomeConfigException("shared-storage access is not granted")
        }
    }

    private fun ensureConfigurationDirectory() {
        val directory = configurationFile.parentFile
            ?: throw HomeConfigException("configuration directory is unavailable")
        if (directory.exists() && !directory.isDirectory) {
            throw HomeConfigException("${directory.absolutePath} is not a directory")
        }
        if (!directory.exists() && !directory.mkdirs()) {
            throw HomeConfigException("could not create ${directory.absolutePath}")
        }
    }

    private fun ensurePublicDirectory(directory: File, name: String) {
        if (directory.exists() && !directory.isDirectory) {
            throw HomeConfigException("$name directory is unavailable")
        }
        if (!directory.exists() && !directory.mkdirs()) {
            throw HomeConfigException("$name directory could not be created")
        }
    }

    private fun ensureWallpaperDirectory() {
        if (wallpaperDirectory.exists() && !wallpaperDirectory.isDirectory) {
            throw HomeConfigException("wallpapers directory is unavailable")
        }
        if (!wallpaperDirectory.exists() && !wallpaperDirectory.mkdirs()) {
            throw HomeConfigException("wallpapers directory could not be created")
        }
    }

    private fun readBundledConfiguration(): String {
        return environment.openAsset(BUNDLED_CONFIGURATION_FILE_NAME)
            .bufferedReader(StandardCharsets.UTF_8)
            .use { it.readText() }
    }

    // detekt: boundary - any atomic-write failure converts to HomeConfigException
    @Suppress("TooGenericExceptionCaught")
    private fun writeAtomicFile(target: File, content: String) {
        target.parentFile?.let { parent -> ensurePublicDirectory(parent, parent.name) }
        try {
            DikcizAtomicFiles.write(target, content.toByteArray(StandardCharsets.UTF_8))
        } catch (exception: Exception) {
            throw configurationWriteFailure(target, exception)
        }
    }

    private fun configurationWriteFailure(target: File, exception: Exception): HomeConfigException {
        val detail = exception.message.orEmpty().take(MAXIMUM_WRITE_FAILURE_DETAIL_CHARACTERS)
        return HomeConfigException(
            "could not save ${target.absolutePath}: ${exception::class.java.simpleName}: $detail",
            exception,
        )
    }

    private fun writeAtomicFileIfChanged(target: File, content: String) {
        if (hasSameStoredContent(target, content)) {
            return
        }
        writeAtomicFile(target, content)
    }

    /**
     * Answers whether the file on disk already holds exactly this content.
     *
     * The answer only decides whether a write can be skipped, so a read that
     * fails answers no and the write goes ahead. Shared storage is allowed to
     * fail: a public file can be replaced or truncated by anyone, and a
     * process killed mid-write leaves one that returns an I/O error on the
     * next read. Letting that escape from a comparison would end the launcher
     * over work it was about to redo anyway.
     */
    private fun hasSameStoredContent(target: File, content: String): Boolean {
        if (!target.isFile || target.length() > MAXIMUM_CONFIGURATION_DOCUMENT_BYTES) {
            return false
        }
        return try {
            target.readText(StandardCharsets.UTF_8) == content
        } catch (_: IOException) {
            false
        }
    }

    private fun loadConfigurationTree(
        mode: ConfigParseMode = ConfigParseMode.STRICT,
    ): HomeConfiguration =
        loadConfigurationTreeWithMigration(mode).configuration

    /**
     * Directory-tree load with its DW-1 migration record.
     * The returned configuration already has the migration
     * applied in memory (widget dropped, grouped browsing
     * when the rule fires); persisting and archiving are
     * the caller's decision (see loadStoredConfiguration).
     */
    internal fun loadConfigurationTreeWithMigration(
        mode: ConfigParseMode = ConfigParseMode.STRICT,
    ): ConfigLoadResult {
        if (mode == ConfigParseMode.QUARANTINE) {
            return loadQuarantineTreeWithMigration()
        }
        val root = readJsonDocument(configurationFile, CONFIGURATION_FILE_NAME)
        val limits = root.requireObject(LIMITS_NAMESPACE_KEY, CONFIGURATION_FILE_NAME).parseLimits()
        val launcher = root.requireObject(LAUNCHER_NAMESPACE_KEY, CONFIGURATION_FILE_NAME)
        val home = launcher.requireObject(HOME_NAMESPACE_KEY, LAUNCHER_NAMESPACE_KEY)
        val pageReferences = home.requireArray(
            PAGES_KEY,
            "$LAUNCHER_NAMESPACE_KEY.$HOME_NAMESPACE_KEY",
        )
        val expandedPages = JSONArray()
        repeat(pageReferences.length()) { index ->
            val pageID = pageReferences.requireIdentifierAt(index, "$PAGES_KEY[$index]", limits)
            expandedPages.put(loadExpandedPage(pageID, limits))
        }
        val expandedHome = JSONObject(home.toString()).put(PAGES_KEY, expandedPages)
        val expandedLauncher = JSONObject(launcher.toString()).put(HOME_NAMESPACE_KEY, expandedHome)
        // Legacy `scripts`/`automation` sections (script runtime,
        // removed 0.97.0) are ignored here and dropped on next save;
        // the on-disk script/automation directories are left alone.
        val expandedRoot = JSONObject(root.toString())
            .put(LAUNCHER_NAMESPACE_KEY, expandedLauncher)
        val parsed = parseConfigurationWithMigration(expandedRoot.toString())
        return ConfigLoadResult(
            DikcizCategoriesWidgetMigration.applyMigration(
                parsed.configuration,
                parsed.migration,
            ),
            parsed.migration,
        )
    }




    private fun loadExpandedPage(pageID: String, limits: DikcizLimits): JSONObject {
        val pageFile = File(pageDirectory(pageID), PAGE_FILE_NAME)
        val page = readJsonDocument(pageFile, "$PAGES_DIRECTORY_NAME/$pageID/$PAGE_FILE_NAME")
        val persistedPageID = page.requireIdentifier(ID_KEY, PAGE_FILE_NAME, limits)
        if (persistedPageID != pageID) {
            throw HomeConfigException("page reference $pageID does not match page id $persistedPageID")
        }
        val widgetReferences = page.requireArray(WIDGETS_KEY, "page $pageID")
        val expandedWidgets = JSONArray()
        repeat(widgetReferences.length()) { index ->
            val widgetID = widgetReferences.requireIdentifierAt(
                index,
                "$WIDGETS_KEY[$index]",
                limits,
            )
            val widgetFile = File(widgetDirectory(pageID), "$widgetID.$JSON_FILE_EXTENSION")
            val widget = readJsonDocument(
                widgetFile,
                "$PAGES_DIRECTORY_NAME/$pageID/$WIDGETS_DIRECTORY_NAME/$widgetID.$JSON_FILE_EXTENSION",
            )
            val persistedWidgetID = widget.requireIdentifier(ID_KEY, "widget $widgetID", limits)
            if (persistedWidgetID != widgetID) {
                throw HomeConfigException(
                    "widget reference $widgetID does not match widget id $persistedWidgetID",
                )
            }
            if (widget.optString(TYPE_KEY) == HTML_WIDGET_TYPE) {
                htmlWidgetStates.expand(pageID, widgetID, widget)
            }
            expandedWidgets.put(widget)
        }
        return JSONObject(page.toString()).put(WIDGETS_KEY, expandedWidgets)
    }

    // detekt: boundary - any document read failure converts to HomeConfigException (JSON errors keep their own message)
    @Suppress("TooGenericExceptionCaught")
    private fun readJsonDocument(file: File, context: String): JSONObject {
        if (!file.isFile) {
            throw HomeConfigException("$context is missing")
        }
        if (file.length() > MAXIMUM_CONFIGURATION_DOCUMENT_BYTES) {
            throw HomeConfigException("$context exceeds the document size limit")
        }
        return try {
            JSONObject(file.readText(StandardCharsets.UTF_8))
        } catch (exception: JSONException) {
            throw HomeConfigException("$context is not valid JSON", exception)
        } catch (exception: Exception) {
            throw HomeConfigException("$context could not be read", exception)
        }
    }





    private fun writeConfigurationTree(configuration: HomeConfiguration) {
        configuration.pages.forEach { page ->
            page.widgets.forEach { widget ->
                // Quarantined raw files are never rewritten (B4);
                // QuarantinedHomeWidget.toJson() throws as fail-safe.
                if (widget is QuarantinedHomeWidget) return@forEach
                val document = widget.toJson()
                if (widget is HtmlHomeWidget) htmlWidgetStates.save(page.id, widget, document)
                writeAtomicFileIfChanged(
                    File(widgetDirectory(page.id), "${widget.id}.$JSON_FILE_EXTENSION"),
                    document.toString(JSON_INDENTATION_SPACES),
                )
            }
            writeAtomicFileIfChanged(
                File(pageDirectory(page.id), PAGE_FILE_NAME),
                page.toManifestJson().toString(JSON_INDENTATION_SPACES),
            )
        }
        writeAtomicFileIfChanged(
            configurationFile,
            serializeManifest(configuration),
        )
        pruneRemovedPageDocuments(configuration)
    }

    /**
     * Removes the page and widget documents the saved configuration no longer names.
     *
     * Writing alone would leave a file behind for every deleted widget and every
     * deleted page, so the public tree would keep growing with documents that
     * nothing loads. Combining two app tiles into a group removes two widgets at
     * once, which made the stale files easy to collect.
     *
     * Only documents this store writes are removed. A foreign file keeps its
     * directory alive, because the public tree is allowed to carry namespaces
     * this launcher does not own.
     */
    private fun pruneRemovedPageDocuments(configuration: HomeConfiguration) {
        archivePrunedCategoriesWidgets(configuration)
        val pageIDs = configuration.pages.mapTo(mutableSetOf(), HomePage::id)
        // Quarantined page dirs and widget/state dirs are exempt
        // from prune until explicit removal (B3/B4).
        configuration.quarantinedPages.forEach { pageIDs += it.pageId }
        configuration.pages.forEach { page ->
            val keptWidgetFiles = page.widgets.mapTo(mutableSetOf()) { widget ->
                "${widget.id}.$JSON_FILE_EXTENSION"
            }
            page.quarantinedUnplacedWidgets.forEach { widget ->
                keptWidgetFiles += "${widget.id}.$JSON_FILE_EXTENSION"
            }
            val keptStateIDs = page.widgets
                .filterIsInstance<HtmlHomeWidget>()
                .map { widget -> widget.id }
                .toMutableSet()
            page.widgets.filterIsInstance<QuarantinedHomeWidget>()
                .forEach { keptStateIDs += it.id }
            page.quarantinedUnplacedWidgets.forEach { keptStateIDs += it.id }
            htmlWidgetStates.prune(page.id, keptStateIDs)
            deleteOwnedJsonFiles(widgetDirectory(page.id), keptWidgetFiles)
        }
        pagesDirectory.listFiles().orEmpty().forEach { directory ->
            if (!directory.isDirectory || directory.name in pageIDs) {
                return@forEach
            }
            htmlWidgetStates.prune(directory.name, emptySet())
            deleteOwnedJsonFiles(File(directory, WIDGETS_DIRECTORY_NAME), emptySet())
            File(directory, WIDGETS_DIRECTORY_NAME).takeIf(::isEmptyDirectory)?.delete()
            File(directory, PAGE_FILE_NAME).delete()
            directory.takeIf(::isEmptyDirectory)?.delete()
        }
    }

    /**
     * DW-1 review B1: the save/prune choke point. Any on-disk
     * categories widget file the saved model no longer names
     * is archived to private storage before prune deletes it,
     * on the live tree only. This closes the paths the load
     * migration cannot: a quarantined load drops the widget
     * in memory without auto-saving, and the owner's later
     * save (or an external-edit save) would otherwise prune
     * the raw file unarchived. Staged (override-root) trees
     * never archive here: preview stays zero-write and
     * restore archives explicitly into live storage.
     * Archiving is content-deduped, so the explicit load /
     * configReplace archives do not double up with this one.
     */
    private fun archivePrunedCategoriesWidgets(
        configuration: HomeConfiguration,
    ) {
        if (environment.isOverrideRoot) return
        val keptByPage = configuration.pages.associate { page ->
            page.id to (
                page.widgets.map { "${it.id}.$JSON_FILE_EXTENSION" } +
                    page.quarantinedUnplacedWidgets.map {
                        "${it.id}.$JSON_FILE_EXTENSION"
                    }
                ).toSet()
        }
        val exemptPages = keptByPage.keys +
            configuration.quarantinedPages.map { it.pageId }
        val dropped = mutableListOf<DroppedLegacyWidget>()
        pagesDirectory.listFiles().orEmpty()
            .filter { it.isDirectory }
            .forEach { pageDirectory ->
                val pageId = pageDirectory.name
                val kept = keptByPage[pageId]
                if (kept == null && pageId in exemptPages) {
                    return@forEach
                }
                File(pageDirectory, WIDGETS_DIRECTORY_NAME)
                    .listFiles().orEmpty()
                    .filter {
                        it.isFile &&
                            it.name.endsWith(".$JSON_FILE_EXTENSION") &&
                            (kept == null || it.name !in kept)
                    }
                    .forEach { file ->
                        droppedCategoriesWidget(pageId, file)
                            ?.let(dropped::add)
                    }
            }
        if (dropped.isNotEmpty()) {
            DikcizCategoriesWidgetMigration.archiveDroppedWidgets(
                environment.appPrivateFilesDir,
                LegacyWidgetMigration(dropped),
            )
        }
    }

    /** One pruned widget file as a dropped legacy record, if it is a categories widget. */
    private fun droppedCategoriesWidget(
        pageId: String,
        file: File,
    ): DroppedLegacyWidget? {
        if (file.length() > MAXIMUM_CONFIGURATION_DOCUMENT_BYTES) {
            return null
        }
        val text = runCatching {
            file.readText(StandardCharsets.UTF_8)
        }.getOrNull() ?: return null
        val document = runCatching { JSONObject(text) }.getOrNull()
        if (document == null) {
            // Damaged JSON: still archive a file that declares
            // itself a categories widget rather than pruning
            // the only copy.
            if (!CATEGORIES_TYPE_PATTERN.containsMatchIn(text)) {
                return null
            }
            return DroppedLegacyWidget(
                type = CATEGORIES_WIDGET_TYPE,
                widgetId = file.name.removeSuffix(
                    ".$JSON_FILE_EXTENSION",
                ),
                pageId = pageId,
                enabled = false,
                rawJson = text,
            )
        }
        if (document.optString(TYPE_KEY) != CATEGORIES_WIDGET_TYPE) {
            return null
        }
        return DroppedLegacyWidget(
            type = CATEGORIES_WIDGET_TYPE,
            widgetId = document.optString(ID_KEY).ifEmpty {
                file.name.removeSuffix(".$JSON_FILE_EXTENSION")
            },
            pageId = pageId,
            enabled = document.optBoolean(ENABLED_KEY, false),
            rawJson = document.toString(),
        )
    }

    private fun deleteOwnedJsonFiles(directory: File, keptFileNames: Set<String>) {
        directory.listFiles().orEmpty().forEach { file ->
            if (!file.isFile || !file.name.endsWith(".$JSON_FILE_EXTENSION")) {
                return@forEach
            }
            if (file.name in keptFileNames) {
                return@forEach
            }
            file.delete()
        }
    }

    private fun isEmptyDirectory(directory: File): Boolean {
        return directory.isDirectory && directory.listFiles().orEmpty().isEmpty()
    }

    private fun pageDirectory(pageID: String): File = File(pagesDirectory, pageID)

    private fun widgetDirectory(pageID: String): File = File(pageDirectory(pageID), WIDGETS_DIRECTORY_NAME)

    private fun parseConfiguration(
        rawConfiguration: String,
        validate: Boolean = true,
    ): HomeConfiguration =
        parseConfigurationWithMigration(rawConfiguration, validate)
            .configuration

    /**
     * Pure expanded-document parse (DW-1): legacy categories
     * widgets drop into the returned migration record with
     * zero side effects. Grouped-mode application, archiving
     * and persistence belong to the caller.
     */
    private fun parseConfigurationWithMigration(
        rawConfiguration: String,
        validate: Boolean = true,
    ): ConfigLoadResult {
        val root = try {
            JSONObject(rawConfiguration)
        } catch (exception: JSONException) {
            throw HomeConfigException("$CONFIGURATION_FILE_NAME is not valid JSON", exception)
        }
        val limits = root.requireObject(LIMITS_NAMESPACE_KEY, CONFIGURATION_FILE_NAME).parseLimits()
        val logging = root.parseLogging()
        val launcher = root.requireObject(LAUNCHER_NAMESPACE_KEY, CONFIGURATION_FILE_NAME)
        val home = launcher.requireObject(HOME_NAMESPACE_KEY, LAUNCHER_NAMESPACE_KEY)
        home.requireOnlyKeys(HOME_KEYS, "$LAUNCHER_NAMESPACE_KEY.$HOME_NAMESPACE_KEY")
        val selectedPageID = home.requireIdentifier(
            SELECTED_PAGE_ID_KEY,
            "$LAUNCHER_NAMESPACE_KEY.$HOME_NAMESPACE_KEY",
            limits,
        )
        val (pages, droppedCategories) = home.requireArray(
            PAGES_KEY,
            "$LAUNCHER_NAMESPACE_KEY.$HOME_NAMESPACE_KEY",
        ).parsePages(limits)
        val configuration = HomeConfiguration(
            version = root.requireInt(VERSION_KEY, CONFIGURATION_FILE_NAME),
            limits = limits,
            logging = logging,
            rootNamespaces = root.copyNamespacesExcept(
                setOf(
                    AUTOMATION_NAMESPACE_KEY,
                    VERSION_KEY,
                    LIMITS_NAMESPACE_KEY,
                    LOGGING_NAMESPACE_KEY,
                    LAUNCHER_NAMESPACE_KEY,
                    SCRIPTS_NAMESPACE_KEY,
                ),
                CONFIGURATION_FILE_NAME,
            ),
            launcherNamespaces = launcher.copyNamespacesExcept(
                setOf(
                    HOME_NAMESPACE_KEY, DikcizChromeCodec.CHROME_KEY,
                    DikcizFrecencyCodec.FRECENCY_KEY,
                    DikcizGesturesCodec.GESTURES_KEY,
                    DikcizSearchProvidersCodec.SEARCH_PROVIDERS_KEY,
                    DikcizProfilesCodec.PROFILES_KEY,
                    DikcizCategoriesCodec.CATEGORIES_KEY,
                    DikcizAppearanceCodec.APPEARANCE_KEY,
                    DikcizAppNamesCodec.APP_NAMES_KEY,
                    org.fossify.home.dikciz.drawer.DikcizDrawerCodec.DRAWER_KEY,
                    DikcizCategoryOrganizationCodec.CATEGORY_ORGANIZATION_KEY,
                    DikcizDrawerOrganizationCodec.DRAWER_ORGANIZATION_KEY,
                    org.fossify.home.dikciz.drawer.DikcizDrawerNavigationCodec.NAMESPACE_KEY,
                    DikcizKnownAppsCodec.NAMESPACE_KEY,
                ),
                LAUNCHER_NAMESPACE_KEY,
            ),
            chrome = DikcizChromeCodec.parseOptional(launcher, LAUNCHER_NAMESPACE_KEY),
            frecency = DikcizFrecencyCodec.parseOptional(launcher, LAUNCHER_NAMESPACE_KEY),
            gestures = DikcizGesturesCodec.parseOptional(launcher, LAUNCHER_NAMESPACE_KEY),
            searchProviders = DikcizSearchProvidersCodec.parseOptional(
                launcher, LAUNCHER_NAMESPACE_KEY,
            ),
            profiles = DikcizProfilesCodec.parseOptional(launcher, LAUNCHER_NAMESPACE_KEY),
            categories = DikcizCategoriesCodec.parseOptional(
                launcher, LAUNCHER_NAMESPACE_KEY,
            ),
            appearance = DikcizAppearanceCodec.parseOptional(
                launcher, LAUNCHER_NAMESPACE_KEY,
            ),
            appNames = DikcizAppNamesCodec.parseOptional(
                launcher, LAUNCHER_NAMESPACE_KEY,
            ),
            drawer = org.fossify.home.dikciz.drawer.DikcizDrawerCodec.parseOptional(
                launcher, LAUNCHER_NAMESPACE_KEY,
            ),
            categoryOrganization = DikcizCategoryOrganizationCodec.parseOptional(
                launcher, LAUNCHER_NAMESPACE_KEY,
            ),
            drawerOrganization = DikcizDrawerOrganizationCodec.parseOptional(
                launcher, LAUNCHER_NAMESPACE_KEY,
            ),
            drawerNavigation = org.fossify.home.dikciz.drawer.DikcizDrawerNavigationCodec.parseOptional(
                launcher, LAUNCHER_NAMESPACE_KEY,
            ),
            knownApps = DikcizKnownAppsCodec.parseOptional(
                launcher, LAUNCHER_NAMESPACE_KEY,
            ),
            embeddingStudent =
                DikcizEmbeddingStudentCodec.parseOptional(
                    launcher, LAUNCHER_NAMESPACE_KEY,
                ),
            launcherBackground = DikcizLauncherBackgroundCodec.parseOptional(
                home,
                "$LAUNCHER_NAMESPACE_KEY.$HOME_NAMESPACE_KEY",
            ),
            homePageID = home.optionalIdentifier(
                HOME_PAGE_ID_KEY,
                "$LAUNCHER_NAMESPACE_KEY.$HOME_NAMESPACE_KEY",
                limits,
            ) ?: selectedPageID,
            selectedPageID = selectedPageID,
            selectedThemeID = home.optionalIdentifier(
                SELECTED_THEME_ID_KEY,
                "$LAUNCHER_NAMESPACE_KEY.$HOME_NAMESPACE_KEY",
                limits,
            ),
            nativeGrid = home.parseNativeGrid("$LAUNCHER_NAMESPACE_KEY.$HOME_NAMESPACE_KEY"),
            styleDefaults = DikcizStyleCodec.parseOptionalStyleDefaults(
                home,
                "$LAUNCHER_NAMESPACE_KEY.$HOME_NAMESPACE_KEY",
            ),
            pages = pages,
        )
        if (validate) validateConfiguration(configuration)
        return ConfigLoadResult(
            configuration,
            LegacyWidgetMigration(droppedCategories),
        )
    }

    private fun JSONObject.parseLogging(): DikcizLoggingConfiguration {
        if (!has(LOGGING_NAMESPACE_KEY)) {
            return DEFAULT_LOGGING_CONFIGURATION
        }
        val logging = requireObject(LOGGING_NAMESPACE_KEY, CONFIGURATION_FILE_NAME)
        logging.requireOnlyKeys(LOGGING_KEYS, LOGGING_NAMESPACE_KEY)
        val levelValue = logging.requireString(
            LOG_LEVEL_KEY,
            LOGGING_NAMESPACE_KEY,
            MAXIMUM_LOG_LEVEL_LENGTH,
        )
        val level = DikcizLogLevel.fromPersistedValue(levelValue)
            ?: throw HomeConfigException("$LOGGING_NAMESPACE_KEY.$LOG_LEVEL_KEY has an unknown level")
        return DikcizLoggingConfiguration(
            level = level,
            retentionDays = logging.requireBoundedInt(
                LOG_RETENTION_DAYS_KEY,
                LOGGING_NAMESPACE_KEY,
                MINIMUM_LOG_RETENTION_DAYS,
                HARD_MAXIMUM_LOG_RETENTION_DAYS,
            ),
            maxTotalBytes = logging.requireBoundedInt(
                LOG_MAXIMUM_TOTAL_BYTES_KEY,
                LOGGING_NAMESPACE_KEY,
                MINIMUM_LOG_MAXIMUM_TOTAL_BYTES,
                HARD_MAXIMUM_LOG_MAXIMUM_TOTAL_BYTES,
            ),
        )
    }

    /**
     * Returns null for a subscription to a removed event (0.53
     * sensor/location/health/SMS/phone/media/clipboard/bluetooth/
     * device-admin/context-mode; 0.97 manual/widgetChanged):
     * dropped with a warning so an old
     * configuration still loads. Legacy option keys for those
     * events stay in [AUTOMATION_SUBSCRIPTION_KEYS] and are ignored.
     */
    private fun JSONObject.parseAutomationSubscription(
        context: String,
        limits: DikcizLimits,
    ): DikcizAutomationSubscription? {
        requireOnlyKeys(AUTOMATION_SUBSCRIPTION_KEYS, context)
        val eventName = requireString(
            AUTOMATION_EVENT_KEY,
            context,
            DikcizAutomationEventNames.MAXIMUM_CUSTOM_EVENT_NAME_CHARACTERS,
        )
        if (eventName in REMOVED_AUTOMATION_EVENT_NAMES) {
            DikcizLogger("config", logDirectory).warn(
                "legacy_subscription_dropped",
                mapOf("event" to eventName),
            )
            return null
        }
        val knownEvent = DikcizAutomationEventType.fromPersistedValue(eventName)
        val event = knownEvent ?: DikcizAutomationEventType.Custom
        val customEventName = if (knownEvent == null) {
            if (!DikcizAutomationEventNames.isValidCustomName(eventName)) {
                throw HomeConfigException("$context has an invalid custom event")
            }
            eventName
        } else {
            null
        }
        val alarmInterval = optionalBoundedLong(
            AUTOMATION_ALARM_INTERVAL_MILLISECONDS_KEY,
            context,
            MINIMUM_AUTOMATION_ALARM_INTERVAL_MILLISECONDS,
            MAXIMUM_AUTOMATION_ALARM_INTERVAL_MILLISECONDS,
        )
        val packageNames = optionalAutomationPackageNames(context)
        validateAutomationSubscriptionShape(context, event, packageNames, alarmInterval)
        return DikcizAutomationSubscription(
            event = event,
            minimumIntervalMilliseconds = requireBoundedLong(
                AUTOMATION_MINIMUM_INTERVAL_MILLISECONDS_KEY,
                context,
                MINIMUM_AUTOMATION_INTERVAL_MILLISECONDS,
                MAXIMUM_AUTOMATION_INTERVAL_MILLISECONDS,
            ),
            coalescingKey = optionalIdentifier(AUTOMATION_COALESCING_KEY, context, limits),
            packageNames = packageNames,
            alarmIntervalMilliseconds = alarmInterval,
            customEventName = customEventName,
        )
    }

    private fun JSONObject.optionalAutomationPackageNames(context: String): List<String> {
        if (!has(AUTOMATION_PACKAGES_KEY)) {
            return emptyList()
        }
        return requireArray(AUTOMATION_PACKAGES_KEY, context).parseAutomationPackageNames(
            "$context.$AUTOMATION_PACKAGES_KEY",
        )
    }



    private fun JSONArray.parseAutomationPackageNames(context: String): List<String> {
        val packages = this
        if (packages.length() > MAXIMUM_AUTOMATION_PACKAGES) {
            throw HomeConfigException("$context has too many package names")
        }
        return List(packages.length()) { index ->
            val packageName = packages.getStringAt(
                index,
                "$context[$index]",
                MAXIMUM_AUTOMATION_PACKAGE_NAME_CHARACTERS,
            )
            if (!ANDROID_PACKAGE_NAME_PATTERN.matches(packageName)) {
                throw HomeConfigException("$context has an invalid package name")
            }
            packageName
        }.also { names ->
            if (names.map(String::lowercase).distinct().size != names.size) {
                throw HomeConfigException("$context has duplicate package names")
            }
        }
    }

    private fun validateAutomationSubscriptionShape(
        context: String,
        event: DikcizAutomationEventType,
        packageNames: List<String>,
        alarmInterval: Long?,
    ) {
        if (event == DikcizAutomationEventType.Alarm && alarmInterval == null) {
            throw HomeConfigException("$context alarm subscriptions need alarmIntervalMilliseconds")
        }
        if (event != DikcizAutomationEventType.Alarm && alarmInterval != null) {
            throw HomeConfigException("$context alarm options only apply to alarm events")
        }
        if (
            event != DikcizAutomationEventType.NotificationPosted &&
            event != DikcizAutomationEventType.NotificationRemoved &&
            packageNames.isNotEmpty()
        ) {
            throw HomeConfigException("$context package filters only apply to notification events")
        }
    }






    private fun validateState(
        state: JSONObject,
        context: String,
        limits: DikcizLimits,
    ) {
        if (state.toString().toByteArray(StandardCharsets.UTF_8).size > MAXIMUM_STATE_BYTES) {
            throw HomeConfigException("$context exceeds the byte limit")
        }
        validateStateObject(state, context, limits, ROOT_STATE_DEPTH)
    }



    private fun validateStateObject(
        value: JSONObject,
        context: String,
        limits: DikcizLimits,
        depth: Int,
    ) {
        if (depth > MAXIMUM_STATE_DEPTH) {
            throw HomeConfigException("$context exceeds the nesting limit")
        }
        if (value.length() > MAXIMUM_STATE_ENTRIES) {
            throw HomeConfigException("$context has too many entries")
        }
        val keys = value.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (!STATE_KEY_PATTERN.matches(key)) {
                throw HomeConfigException("$context has an invalid state key")
            }
            validateStateValue(value.get(key), "$context.$key", limits, depth + ONE_STATE_LEVEL)
        }
    }

    private fun validateStateArray(
        value: JSONArray,
        context: String,
        limits: DikcizLimits,
        depth: Int,
    ) {
        if (depth > MAXIMUM_STATE_DEPTH) {
            throw HomeConfigException("$context exceeds the nesting limit")
        }
        if (value.length() > MAXIMUM_STATE_ENTRIES) {
            throw HomeConfigException("$context has too many entries")
        }
        repeat(value.length()) { index ->
            validateStateValue(value.get(index), "$context[$index]", limits, depth + ONE_STATE_LEVEL)
        }
    }

    private fun validateStateValue(
        value: Any,
        context: String,
        limits: DikcizLimits,
        depth: Int,
    ) {
        when (value) {
            is JSONObject -> validateStateObject(value, context, limits, depth)
            is JSONArray -> validateStateArray(value, context, limits, depth)
            is String -> {
                if (value.length > limits.maxTextCharacters || value.contains(NUL_CHARACTER)) {
                    throw HomeConfigException("$context has an invalid string")
                }
            }

            is Number -> {
                if (!value.toDouble().isFinite()) {
                    throw HomeConfigException("$context has an invalid number")
                }
            }

            is Boolean,
            JSONObject.NULL,
            -> Unit

            else -> throw HomeConfigException("$context has an unsupported value")
        }
    }

    private fun JSONObject.parseLimits(): DikcizLimits {
        requireOnlyKeys(LIMIT_KEYS, LIMITS_NAMESPACE_KEY)
        return DikcizLimits(
            maxConfigBytes = requireBoundedInt(
                MAX_CONFIG_BYTES_KEY,
                LIMITS_NAMESPACE_KEY,
                MINIMUM_CONFIG_BYTES,
                MAXIMUM_CONFIGURATION_DOCUMENT_BYTES,
            ),
            maxComponentCharacters = requireBoundedInt(
                MAX_COMPONENT_CHARACTERS_KEY,
                LIMITS_NAMESPACE_KEY,
                MINIMUM_COMPONENT_CHARACTERS,
                HARD_MAXIMUM_COMPONENT_CHARACTERS,
            ),
            maxHtmlWidgetDocumentBytes = requireBoundedInt(
                MAX_HTML_WIDGET_DOCUMENT_BYTES_KEY,
                LIMITS_NAMESPACE_KEY,
                HtmlWidgetResourceLimits.MINIMUM_DOCUMENT_BYTES,
                HtmlWidgetResourceLimits.HARD_MAXIMUM_DOCUMENT_BYTES,
            ),
            maxHtmlWidgetsPerPage = requireBoundedInt(
                MAX_HTML_WIDGETS_PER_PAGE_KEY,
                LIMITS_NAMESPACE_KEY,
                HtmlWidgetResourceLimits.MINIMUM_RENDERERS_PER_PAGE,
                HtmlWidgetResourceLimits.HARD_MAXIMUM_RENDERERS_PER_PAGE,
            ),
            maxIdentifierCharacters = requireBoundedInt(
                MAX_IDENTIFIER_CHARACTERS_KEY,
                LIMITS_NAMESPACE_KEY,
                MINIMUM_IDENTIFIER_CHARACTERS,
                HARD_MAXIMUM_IDENTIFIER_CHARACTERS,
            ),
            maxPages = requireBoundedInt(
                MAX_PAGES_KEY,
                LIMITS_NAMESPACE_KEY,
                MINIMUM_PAGE_COUNT,
                HARD_MAXIMUM_PAGE_COUNT,
            ),
            maxTextCharacters = requireBoundedInt(
                MAX_TEXT_CHARACTERS_KEY,
                LIMITS_NAMESPACE_KEY,
                MINIMUM_TEXT_CHARACTERS,
                HARD_MAXIMUM_TEXT_CHARACTERS,
            ),
            maxTitleCharacters = requireBoundedInt(
                MAX_TITLE_CHARACTERS_KEY,
                LIMITS_NAMESPACE_KEY,
                MINIMUM_TITLE_CHARACTERS,
                HARD_MAXIMUM_TITLE_CHARACTERS,
            ),
            maxWidgetsPerPage = requireBoundedInt(
                MAX_WIDGETS_PER_PAGE_KEY,
                LIMITS_NAMESPACE_KEY,
                MINIMUM_WIDGET_COUNT,
                HARD_MAXIMUM_WIDGET_COUNT,
            ),
        )
    }

    private fun JSONArray.parsePages(
        limits: DikcizLimits,
    ): Pair<List<HomePage>, List<DroppedLegacyWidget>> {
        if (length() !in MINIMUM_PAGE_COUNT..limits.maxPages) {
            throw HomeConfigException(
                "$LAUNCHER_NAMESPACE_KEY.$HOME_NAMESPACE_KEY.$PAGES_KEY must contain " +
                    "$MINIMUM_PAGE_COUNT through ${limits.maxPages} pages",
            )
        }
        val parsed = List(length()) { index ->
            getJSONObjectAt(index, "$PAGES_KEY[$index]").parsePage(index, limits)
        }
        return parsed.map { it.first } to
            parsed.flatMap { it.second }
    }

    private fun JSONObject.parsePage(
        index: Int,
        limits: DikcizLimits,
    ): Pair<HomePage, List<DroppedLegacyWidget>> {
        val context = "$PAGES_KEY[$index]"
        requireOnlyKeys(PAGE_KEYS, context)
        val pageId = requireIdentifier(ID_KEY, context, limits)
        val (widgets, droppedCategories) =
            requireArray(WIDGETS_KEY, context)
                .parseWidgets(context, pageId, limits)
        return HomePage(
            id = pageId,
            title = requireTitle(TITLE_KEY, context, limits),
            position = requirePagePosition(context, limits),
            widgets = widgets,
            locked = optionalBoolean(DikcizStyleCodec.LOCKED_KEY, context),
        ) to droppedCategories
    }

    private fun JSONObject.requirePagePosition(
        pageContext: String,
        limits: DikcizLimits,
    ): PagePosition {
        val context = "$pageContext.$POSITION_KEY"
        val value = requireObject(POSITION_KEY, pageContext)
        value.requireOnlyKeys(PAGE_POSITION_KEYS, context)
        return PagePosition(
            column = value.requireBoundedInt(
                PAGE_COLUMN_KEY,
                context,
                PAGE_POSITION_MINIMUM_INDEX,
                limits.maxPages - 1,
            ),
            row = value.requireBoundedInt(
                PAGE_ROW_KEY,
                context,
                PAGE_POSITION_MINIMUM_INDEX,
                limits.maxPages - 1,
            ),
        )
    }

    private fun JSONArray.parseWidgets(
        pageContext: String,
        pageId: String,
        limits: DikcizLimits,
    ): Pair<List<HomeWidget>, List<DroppedLegacyWidget>> {
        if (length() > limits.maxWidgetsPerPage) {
            throw HomeConfigException("$pageContext has more than ${limits.maxWidgetsPerPage} widgets")
        }
        val widgets = mutableListOf<HomeWidget>()
        val droppedCategories = mutableListOf<DroppedLegacyWidget>()
        repeat(length()) { index ->
            val context = "$pageContext.$WIDGETS_KEY[$index]"
            when (
                val result = getJSONObjectAt(index, context)
                    .parseWidget(context, limits, pageId)
            ) {
                is ParsedWidgetResult.Loaded -> widgets += result.widget
                is ParsedWidgetResult.DroppedLegacy -> {
                    if (result.legacy.type == CATEGORIES_WIDGET_TYPE) {
                        droppedCategories += result.legacy
                    }
                }
            }
        }
        return widgets to droppedCategories
    }

    /**
     * Pure widget parse (DW-1): removed widget types return
     * [ParsedWidgetResult.DroppedLegacy] with their raw JSON
     * instead of a placed widget or a parse failure, so a
     * legacy layout never bricks and the caller can archive
     * and count the migration. No side effects.
     */
    private fun JSONObject.parseWidget(
        context: String,
        limits: DikcizLimits,
        pageId: String = "",
    ): ParsedWidgetResult {
        return when (val type = requireString(TYPE_KEY, context, MAXIMUM_TYPE_LENGTH)) {
            HTML_WIDGET_TYPE ->
                ParsedWidgetResult.Loaded(parseHtmlWidget(context, limits))
            APP_WIDGET_TYPE ->
                ParsedWidgetResult.Loaded(parseAppWidget(context, limits))
            APP_GROUP_WIDGET_TYPE ->
                ParsedWidgetResult.Loaded(parseAppGroupWidget(context, limits))
            PROVIDER_WIDGET_TYPE ->
                ParsedWidgetResult.Loaded(parseProviderWidget(context, limits))
            // Script dashboard widget removed with the script runtime
            // (0.97.0) and the categories widget removed by the
            // drawer overhaul (DW-1): a placed copy is dropped on
            // load so the rest of the layout keeps working. The
            // raw document is carried in the result, unvalidated
            // beyond its type, so even a damaged legacy copy
            // migrates instead of bricking the home.
            SCRIPT_DASHBOARD_WIDGET_TYPE, CATEGORIES_WIDGET_TYPE ->
                ParsedWidgetResult.DroppedLegacy(
                    DroppedLegacyWidget(
                        type = type,
                        widgetId = optString(ID_KEY),
                        pageId = pageId,
                        enabled = optBoolean(ENABLED_KEY, false),
                        rawJson = toString(),
                    ),
                )
            SUGGESTIONS_WIDGET_TYPE ->
                ParsedWidgetResult.Loaded(parseSuggestionsWidget(context, limits))
            else -> throw HomeConfigException("$context has an unknown widget type: $type")
        }
    }

    private fun JSONObject.parseHtmlWidget(
        context: String,
        limits: DikcizLimits,
    ): HtmlHomeWidget {
        requireOnlyKeys(HTML_WIDGET_KEYS, context)
        val html = requireText(HTML_KEY, context, limits)
        if (html.isBlank()) {
            throw HomeConfigException("$context.$HTML_KEY must not be blank")
        }
        return HtmlHomeWidget(
            id = requireIdentifier(ID_KEY, context, limits),
            title = requireTitle(TITLE_KEY, context, limits),
            html = html,
            css = optionalText(CSS_KEY, context, limits),
            javascript = optionalText(JAVASCRIPT_KEY, context, limits),
            state = parseHtmlWidgetState(context, limits),
            itemStates = DikcizHtmlWidgetStateStore.initialStates(
                html,
                if (has(ITEM_STATES_KEY)) requireObject(ITEM_STATES_KEY, context) else JSONObject(),
            ),
            heightMode = optionalHtmlWidgetHeightMode(context),
            showTitle = optionalBoolean(SHOW_TITLE_KEY, context),
            eventSubscriptions = parseHtmlWidgetEventSubscriptions(context, limits),
            enabled = requireBoolean(ENABLED_KEY, context),
            cell = requireWidgetCell(context),
            style = DikcizStyleCodec.parseOptionalStyle(this, context),
            locked = optionalBoolean(DikcizStyleCodec.LOCKED_KEY, context),
        )
    }

    private fun JSONObject.parseHtmlWidgetState(
        context: String,
        limits: DikcizLimits,
    ): JSONObject {
        if (!has(STATE_KEY)) {
            return JSONObject()
        }
        val state = requireObject(STATE_KEY, context)
        validateHtmlWidgetState(state, "$context.$STATE_KEY", limits)
        return JSONObject(state.toString())
    }

    private fun JSONObject.optionalHtmlWidgetHeightMode(context: String): HtmlWidgetHeightMode {
        if (!has(HTML_HEIGHT_MODE_KEY)) {
            return HtmlWidgetHeightMode.Fixed
        }
        val persistedValue = requireString(HTML_HEIGHT_MODE_KEY, context, MAXIMUM_TYPE_LENGTH)
        return HtmlWidgetHeightMode.fromPersistedValue(persistedValue)
            ?: throw HomeConfigException("$context.$HTML_HEIGHT_MODE_KEY is invalid")
    }

    private fun JSONObject.parseHtmlWidgetEventSubscriptions(
        context: String,
        limits: DikcizLimits,
    ): List<DikcizAutomationSubscription> {
        if (!has(HTML_EVENT_SUBSCRIPTIONS_KEY)) {
            return emptyList()
        }
        val subscriptions = requireArray(HTML_EVENT_SUBSCRIPTIONS_KEY, context)
        if (subscriptions.length() > MAXIMUM_AUTOMATION_SUBSCRIPTIONS) {
            throw HomeConfigException("$context has too many HTML event subscriptions")
        }
        return List(subscriptions.length()) { index ->
            subscriptions.getJSONObjectAt(index, "$context.$HTML_EVENT_SUBSCRIPTIONS_KEY[$index]")
                .parseAutomationSubscription("$context.$HTML_EVENT_SUBSCRIPTIONS_KEY[$index]", limits)
        }.filterNotNull()
    }

    private fun JSONObject.parseAppWidget(
        context: String,
        limits: DikcizLimits,
    ): AppHomeWidget {
        requireOnlyKeys(APP_WIDGET_KEYS, context)
        val component = requireString(
            COMPONENT_KEY,
            context,
            limits.maxComponentCharacters,
        )
        if (AppTargetKey.parse(component) == null) {
            throw HomeConfigException("$context has an invalid explicit Android component")
        }
        return AppHomeWidget(
            id = requireIdentifier(ID_KEY, context, limits),
            title = requireTitle(TITLE_KEY, context, limits),
            component = component,
            shortcutId = if (has(SHORTCUT_ID_KEY)) {
                requireString(SHORTCUT_ID_KEY, context, 256)
                    .also { shortcutId ->
                        if (shortcutId.isBlank() ||
                            shortcutId.any(Char::isISOControl)
                        ) {
                            throw HomeConfigException(
                                "$context.$SHORTCUT_ID_KEY is invalid",
                            )
                        }
                    }
            } else {
                null
            },
            displayStyle = optionalAppWidgetDisplayStyle(context),
            iconSizeDp = DikcizWidgetOptionsCodec
                .parsePersistedIconSizeDp(this, context),
            showLabels = DikcizWidgetOptionsCodec
                .parsePersistedShowLabels(this, context),
            enabled = requireBoolean(ENABLED_KEY, context),
            cell = requireWidgetCell(context),
            style = DikcizStyleCodec.parseOptionalStyle(this, context),
            locked = optionalBoolean(DikcizStyleCodec.LOCKED_KEY, context),
        )
    }

    private fun JSONObject.parseAppGroupWidget(
        context: String,
        limits: DikcizLimits,
    ): AppGroupHomeWidget {
        requireOnlyKeys(APP_GROUP_WIDGET_KEYS, context)
        val components = requireArray(COMPONENTS_KEY, context).parseAppGroupComponents(context, limits)
        return AppGroupHomeWidget(
            id = requireIdentifier(ID_KEY, context, limits),
            title = requireTitle(TITLE_KEY, context, limits),
            components = components,
            autoSort = parseOptionalAutoSort(context),
            columns = DikcizWidgetOptionsCodec
                .parsePersistedColumns(this, context),
            iconSizeDp = DikcizWidgetOptionsCodec
                .parsePersistedIconSizeDp(this, context),
            showLabels = DikcizWidgetOptionsCodec
                .parsePersistedShowLabels(this, context),
            enabled = requireBoolean(ENABLED_KEY, context),
            cell = requireWidgetCell(context),
            style = DikcizStyleCodec.parseOptionalStyle(this, context),
            locked = optionalBoolean(DikcizStyleCodec.LOCKED_KEY, context),
        )
    }

    private fun JSONObject.parseOptionalAutoSort(context: String): Boolean? {
        if (!has(AUTO_SORT_KEY) || isNull(AUTO_SORT_KEY)) return null
        val value = opt(AUTO_SORT_KEY)
        if (value !is Boolean) {
            throw HomeConfigException("$context.$AUTO_SORT_KEY must be a boolean or null")
        }
        return value
    }

    private fun JSONArray.parseAppGroupComponents(
        context: String,
        limits: DikcizLimits,
    ): List<String> {
        if (length() !in AppGroupLimits.MINIMUM_COMPONENTS..AppGroupLimits.MAXIMUM_COMPONENTS) {
            throw HomeConfigException(
                "$context.$COMPONENTS_KEY must contain ${AppGroupLimits.MINIMUM_COMPONENTS} through " +
                    "${AppGroupLimits.MAXIMUM_COMPONENTS} Android components",
            )
        }
        val components = List(length()) { index ->
            val component = getStringAt(
                index,
                "$context.$COMPONENTS_KEY[$index]",
                limits.maxComponentCharacters,
            )
            if (AppTargetKey.parse(component) == null) {
                throw HomeConfigException("$context.$COMPONENTS_KEY[$index] has an invalid Android component")
            }
            component
        }
        if (components.toSet().size != components.size) {
            throw HomeConfigException("$context.$COMPONENTS_KEY has duplicate Android components")
        }
        return components
    }

    private fun JSONObject.parseProviderWidget(
        context: String,
        limits: DikcizLimits,
    ): ProviderHomeWidget {
        requireOnlyKeys(PROVIDER_WIDGET_KEYS, context)
        val provider = requireString(
            PROVIDER_KEY,
            context,
            limits.maxComponentCharacters,
        )
        if (AppTargetKey.parse(provider) == null) {
            throw HomeConfigException("$context has an invalid app widget provider")
        }
        return ProviderHomeWidget(
            id = requireIdentifier(ID_KEY, context, limits),
            title = requireTitle(TITLE_KEY, context, limits),
            provider = provider,
            appWidgetID = requireBoundedInt(
                APP_WIDGET_ID_KEY,
                context,
                MINIMUM_APP_WIDGET_ID,
                Int.MAX_VALUE,
            ),
            enabled = requireBoolean(ENABLED_KEY, context),
            cell = requireWidgetCell(context),
            style = DikcizStyleCodec.parseOptionalStyle(this, context),
            locked = optionalBoolean(DikcizStyleCodec.LOCKED_KEY, context),
        )
    }

    private fun JSONObject.parseSuggestionsWidget(
        context: String,
        limits: DikcizLimits,
    ): SuggestionsHomeWidget {
        requireOnlyKeys(SUGGESTIONS_WIDGET_KEYS, context)
        val layoutMode = DikcizSuggestionsWidgetCodec
            .parseLayoutMode(this, context)
        return SuggestionsHomeWidget(
            id = requireIdentifier(ID_KEY, context, limits),
            title = requireTitle(TITLE_KEY, context, limits),
            enabled = requireBoolean(ENABLED_KEY, context),
            cell = requireWidgetCell(context),
            style = DikcizStyleCodec.parseOptionalStyle(this, context),
            locked = optionalBoolean(DikcizStyleCodec.LOCKED_KEY, context),
            showWhyLabels = DikcizSuggestionsWidgetCodec
                .parseShowWhyLabels(this, context),
            maxCount = DikcizSuggestionsWidgetCodec
                .parseMaxCount(this, context, layoutMode),
            columns = DikcizWidgetOptionsCodec
                .parsePersistedColumns(this, context),
            iconSizeDp = DikcizWidgetOptionsCodec
                .parsePersistedIconSizeDp(this, context),
            showLabels = DikcizWidgetOptionsCodec
                .parsePersistedShowLabels(this, context),
            ranking = DikcizSuggestionsWidgetCodec
                .parseRanking(this, context),
            layoutMode = layoutMode,
        )
    }

    private fun JSONObject.requireWidgetCell(context: String): DikcizGridRectangle {
        val value = requireObject(CELL_KEY, context)
        val cellContext = "$context.$CELL_KEY"
        value.requireOnlyKeys(WIDGET_CELL_KEYS, cellContext)
        return DikcizGridRectangle(
            column = value.requireBoundedInt(
                CELL_COLUMN_KEY,
                cellContext,
                MINIMUM_CELL_INDEX,
                DikcizNativeGrid.MAXIMUM_COLUMNS - CELL_INDEX_LIMIT_OFFSET,
            ),
            row = value.requireBoundedInt(
                CELL_ROW_KEY,
                cellContext,
                MINIMUM_CELL_INDEX,
                DikcizNativeGrid.MAXIMUM_ROWS - CELL_INDEX_LIMIT_OFFSET,
            ),
            columnSpan = value.requireBoundedInt(
                CELL_COLUMN_SPAN_KEY,
                cellContext,
                DikcizGridRectangle.MINIMUM_SPAN,
                DikcizNativeGrid.MAXIMUM_COLUMNS,
            ),
            rowSpan = value.requireBoundedInt(
                CELL_ROW_SPAN_KEY,
                cellContext,
                DikcizGridRectangle.MINIMUM_SPAN,
                DikcizNativeGrid.MAXIMUM_ROWS,
            ),
        )
    }

    private fun JSONObject.parseNativeGrid(context: String): DikcizNativeGrid {
        if (!has(NATIVE_GRID_KEY)) {
            return DikcizNativeGrid.BUNDLED_DEFAULT
        }
        val value = requireObject(NATIVE_GRID_KEY, context)
        val gridContext = "$context.$NATIVE_GRID_KEY"
        value.requireOnlyKeys(NATIVE_GRID_KEYS, gridContext)
        return DikcizNativeGrid(
            columns = value.requireBoundedInt(
                GRID_COLUMNS_KEY,
                gridContext,
                DikcizNativeGrid.MINIMUM_COLUMNS,
                DikcizNativeGrid.MAXIMUM_COLUMNS,
            ),
            rows = value.requireBoundedInt(
                GRID_ROWS_KEY,
                gridContext,
                DikcizNativeGrid.MINIMUM_ROWS,
                DikcizNativeGrid.MAXIMUM_ROWS,
            ),
            gapDP = value.requireBoundedInt(
                GRID_GAP_DP_KEY,
                gridContext,
                DikcizNativeGrid.MINIMUM_GAP_DP,
                DikcizNativeGrid.MAXIMUM_GAP_DP,
            ),
            outerPaddingDP = value.requireBoundedInt(
                GRID_OUTER_PADDING_DP_KEY,
                gridContext,
                DikcizNativeGrid.MINIMUM_OUTER_PADDING_DP,
                DikcizNativeGrid.MAXIMUM_OUTER_PADDING_DP,
            ),
        )
    }

    private fun validateConfiguration(configuration: HomeConfiguration) {
        if (configuration.version != CURRENT_CONFIGURATION_VERSION) {
            throw HomeConfigException(
                "$CONFIGURATION_FILE_NAME version must be $CURRENT_CONFIGURATION_VERSION",
            )
        }
        validateLimits(configuration.limits)
        validateLogging(configuration.logging)
        configuration.launcherBackground?.let { background ->
            DikcizLauncherBackgroundCodec.validate(
                background,
                "$LAUNCHER_NAMESPACE_KEY.$HOME_NAMESPACE_KEY.${DikcizLauncherBackgroundCodec.BACKGROUND_KEY}",
            )
        }
        DikcizStyleCodec.validate(
            configuration.styleDefaults.widget,
            "$LAUNCHER_NAMESPACE_KEY.$HOME_NAMESPACE_KEY.${DikcizStyleCodec.STYLE_DEFAULTS_KEY}.widget",
        )
        DikcizChromeCodec.validate(
            configuration.chrome,
            "$LAUNCHER_NAMESPACE_KEY.${DikcizChromeCodec.CHROME_KEY}",
        )
        DikcizFrecencyCodec.validate(
            configuration.frecency,
            "$LAUNCHER_NAMESPACE_KEY.${DikcizFrecencyCodec.FRECENCY_KEY}",
        )
        DikcizGesturesCodec.validate(
            configuration.gestures,
            "$LAUNCHER_NAMESPACE_KEY.${DikcizGesturesCodec.GESTURES_KEY}",
        )
        DikcizSearchProvidersCodec.validate(
            configuration.searchProviders,
            "$LAUNCHER_NAMESPACE_KEY.${DikcizSearchProvidersCodec.SEARCH_PROVIDERS_KEY}",
        )
        DikcizProfilesCodec.validate(
            configuration.profiles,
            "$LAUNCHER_NAMESPACE_KEY.${DikcizProfilesCodec.PROFILES_KEY}",
        )
        DikcizCategoriesCodec.validate(
            configuration.categories,
            "$LAUNCHER_NAMESPACE_KEY.${DikcizCategoriesCodec.CATEGORIES_KEY}",
        )
        DikcizAppearanceCodec.validate(
            configuration.appearance,
            "$LAUNCHER_NAMESPACE_KEY.${DikcizAppearanceCodec.APPEARANCE_KEY}",
        )
        DikcizAppNamesCodec.validate(
            configuration.appNames,
            LAUNCHER_NAMESPACE_KEY,
        )
        org.fossify.home.dikciz.drawer.DikcizDrawerCodec.validate(
            configuration.drawer,
            "$LAUNCHER_NAMESPACE_KEY.${org.fossify.home.dikciz.drawer.DikcizDrawerCodec.DRAWER_KEY}",
        )
        DikcizCategoryOrganizationCodec.validate(
            configuration.categoryOrganization,
            "$LAUNCHER_NAMESPACE_KEY." +
                DikcizCategoryOrganizationCodec.CATEGORY_ORGANIZATION_KEY,
        )
        DikcizDrawerOrganizationCodec.validate(
            configuration.drawerOrganization,
            "$LAUNCHER_NAMESPACE_KEY." +
                DikcizDrawerOrganizationCodec.DRAWER_ORGANIZATION_KEY,
        )
        org.fossify.home.dikciz.drawer.DikcizDrawerNavigationCodec.validate(
            configuration.drawerNavigation,
            "$LAUNCHER_NAMESPACE_KEY." + org.fossify.home.dikciz.drawer.DikcizDrawerNavigationCodec.NAMESPACE_KEY,
        )
        DikcizKnownAppsCodec.validate(
            configuration.knownApps,
            "$LAUNCHER_NAMESPACE_KEY." +
                DikcizKnownAppsCodec.NAMESPACE_KEY,
        )
        DikcizEmbeddingStudentCodec.validate(
            configuration.embeddingStudent,
            "$LAUNCHER_NAMESPACE_KEY." +
                DikcizEmbeddingStudentCodec.NAMESPACE_KEY,
        )
        DikcizProfilesCodec.validateAgainstPages(
            configuration.profiles,
            configuration.pages.map(HomePage::id).toSet() +
                configuration.quarantinedPages.map { it.pageId }.toSet(),
            "$LAUNCHER_NAMESPACE_KEY.${DikcizProfilesCodec.PROFILES_KEY}",
        )
        validateNamespaces(configuration.rootNamespaces, CONFIGURATION_FILE_NAME)
        validateNamespaces(configuration.launcherNamespaces, LAUNCHER_NAMESPACE_KEY)
        if (configuration.pages.size !in MINIMUM_PAGE_COUNT..configuration.limits.maxPages) {
            throw HomeConfigException("$CONFIGURATION_FILE_NAME has an invalid page count")
        }
        if (configuration.pages.none { it.id == configuration.selectedPageID }) {
            throw HomeConfigException(SELECTED_PAGE_ID_MISSING_MESSAGE)
        }
        if (configuration.pages.none { it.id == configuration.homePageID }) {
            throw HomeConfigException("homePageId does not identify a page")
        }
        configuration.selectedThemeID?.let { themeID ->
            validateIdentifier(themeID, configuration.limits, "selectedThemeId")
        }

        val pageIDs = mutableSetOf<String>()
        val pagePositions = mutableSetOf<PagePosition>()
        val widgetIDs = mutableSetOf<String>()
        configuration.pages.forEach { page ->
            validateIdentifier(page.id, configuration.limits, "page id")
            validateTitle(page.title, configuration.limits, "page title")
            if (!pageIDs.add(canonicalIdentifier(page.id))) {
                throw HomeConfigException(
                    "$CONFIGURATION_FILE_NAME has a case-insensitive duplicate page id: ${page.id}",
                )
            }
            if (!pagePositions.add(page.position)) {
                throw HomeConfigException(
                    "$CONFIGURATION_FILE_NAME has duplicate page position: ${page.position.column},${page.position.row}",
                )
            }
            validateWidgets(page, configuration.limits, widgetIDs)
            validatePageGrid(page, configuration.nativeGrid)
        }
        // P1.5 RB5: a healthy id may not reuse a non-twin
        // quarantined id (create uniqueness vs healthy + quarantined).
        // Twins legitimately share their healthy twin's id.
        val healthyIDs = pageIDs + widgetIDs
        val quarantinedIDs = configuration.pages.flatMap { page ->
            page.quarantinedUnplacedWidgets
                .filterNot { it.isDuplicateTwin }
                .map { canonicalIdentifier(it.id) }
        } + configuration.quarantinedPages
            .filterNot { it.isDuplicateTwin }
            .map { canonicalIdentifier(it.pageId) }
        quarantinedIDs.firstOrNull { it in healthyIDs }?.let { collision ->
            throw HomeConfigException(
                "$CONFIGURATION_FILE_NAME id already exists quarantined: $collision",
            )
        }
        validateHtmlWidgetResources(configuration)
    }




    private fun validateAutomationSubscription(
        subscription: DikcizAutomationSubscription,
        context: String,
    ) {
        if (subscription.minimumIntervalMilliseconds !in MINIMUM_AUTOMATION_INTERVAL_MILLISECONDS..MAXIMUM_AUTOMATION_INTERVAL_MILLISECONDS) {
            throw HomeConfigException("$context has an invalid minimum interval")
        }
        if (
            subscription.event == DikcizAutomationEventType.Custom &&
            !DikcizAutomationEventNames.isValidCustomName(subscription.customEventName.orEmpty())
        ) {
            throw HomeConfigException("$context has an invalid custom event")
        }
        if (
            subscription.event != DikcizAutomationEventType.Custom &&
            subscription.customEventName != null
        ) {
            throw HomeConfigException("$context assigns a custom name to a native event")
        }
    }

    private fun subscriptionIdentity(subscription: DikcizAutomationSubscription): String {
        return listOf(
            subscription.customEventName ?: subscription.event.persistedValue,
            subscription.coalescingKey.orEmpty(),
        ).joinToString(":")
    }

    private fun validateLimits(limits: DikcizLimits) {
        validateLimit(
            limits.maxConfigBytes,
            MINIMUM_CONFIG_BYTES,
            MAXIMUM_CONFIGURATION_DOCUMENT_BYTES,
            MAX_CONFIG_BYTES_KEY,
        )
        validateLimit(
            limits.maxComponentCharacters,
            MINIMUM_COMPONENT_CHARACTERS,
            HARD_MAXIMUM_COMPONENT_CHARACTERS,
            MAX_COMPONENT_CHARACTERS_KEY,
        )
        validateLimit(
            limits.maxHtmlWidgetDocumentBytes,
            HtmlWidgetResourceLimits.MINIMUM_DOCUMENT_BYTES,
            HtmlWidgetResourceLimits.HARD_MAXIMUM_DOCUMENT_BYTES,
            MAX_HTML_WIDGET_DOCUMENT_BYTES_KEY,
        )
        validateLimit(
            limits.maxHtmlWidgetsPerPage,
            HtmlWidgetResourceLimits.MINIMUM_RENDERERS_PER_PAGE,
            HtmlWidgetResourceLimits.HARD_MAXIMUM_RENDERERS_PER_PAGE,
            MAX_HTML_WIDGETS_PER_PAGE_KEY,
        )
        validateLimit(
            limits.maxIdentifierCharacters,
            MINIMUM_IDENTIFIER_CHARACTERS,
            HARD_MAXIMUM_IDENTIFIER_CHARACTERS,
            MAX_IDENTIFIER_CHARACTERS_KEY,
        )
        validateLimit(limits.maxPages, MINIMUM_PAGE_COUNT, HARD_MAXIMUM_PAGE_COUNT, MAX_PAGES_KEY)
        validateLimit(
            limits.maxTextCharacters,
            MINIMUM_TEXT_CHARACTERS,
            HARD_MAXIMUM_TEXT_CHARACTERS,
            MAX_TEXT_CHARACTERS_KEY,
        )
        validateLimit(
            limits.maxTitleCharacters,
            MINIMUM_TITLE_CHARACTERS,
            HARD_MAXIMUM_TITLE_CHARACTERS,
            MAX_TITLE_CHARACTERS_KEY,
        )
        validateLimit(
            limits.maxWidgetsPerPage,
            MINIMUM_WIDGET_COUNT,
            HARD_MAXIMUM_WIDGET_COUNT,
            MAX_WIDGETS_PER_PAGE_KEY,
        )
    }

    private fun validateLogging(logging: DikcizLoggingConfiguration) {
        validateLimit(
            logging.retentionDays,
            MINIMUM_LOG_RETENTION_DAYS,
            HARD_MAXIMUM_LOG_RETENTION_DAYS,
            LOG_RETENTION_DAYS_KEY,
            LOGGING_NAMESPACE_KEY,
        )
        validateLimit(
            logging.maxTotalBytes,
            MINIMUM_LOG_MAXIMUM_TOTAL_BYTES,
            HARD_MAXIMUM_LOG_MAXIMUM_TOTAL_BYTES,
            LOG_MAXIMUM_TOTAL_BYTES_KEY,
            LOGGING_NAMESPACE_KEY,
        )
    }

    private fun validateLimit(
        value: Int,
        minimum: Int,
        maximum: Int,
        name: String,
        namespace: String = LIMITS_NAMESPACE_KEY,
    ) {
        if (value !in minimum..maximum) {
            throw HomeConfigException("$namespace.$name must be $minimum through $maximum")
        }
    }

    private fun validateNamespaces(namespaces: JSONObject, context: String) {
        val iterator = namespaces.keys()
        while (iterator.hasNext()) {
            val key = iterator.next()
            validateNamespaceName(key, context)
            if (namespaces.get(key) !is JSONObject) {
                throw HomeConfigException("$context.$key must be an object")
            }
        }
    }

    private fun validateWidgets(
        page: HomePage,
        limits: DikcizLimits,
        widgetIDs: MutableSet<String>,
    ) {
        if (page.widgets.size > limits.maxWidgetsPerPage) {
            throw HomeConfigException("page ${page.id} has more than ${limits.maxWidgetsPerPage} widgets")
        }
        page.widgets.forEach { widget ->
            validateWidget(widget, limits, widgetIDs)
        }
    }

    private fun validateHtmlWidgetResources(configuration: HomeConfiguration) {
        configuration.pages.forEach { page ->
            val renderedWidgets = page.widgets
                .filterIsInstance<HtmlHomeWidget>()
                .filter { widget -> widget.enabled }
            if (renderedWidgets.size > configuration.limits.maxHtmlWidgetsPerPage) {
                throw HomeConfigException(
                    "page ${page.id} has more than ${configuration.limits.maxHtmlWidgetsPerPage} " +
                        "enabled HTML widgets",
                )
            }
            renderedWidgets.forEach { widget ->
                val widgetContext = DikcizWebWidgetContext.selfWidget(configuration, page, widget)
                val documentBytes = DikcizHtmlWidgetDocument.byteCount(widget, widgetContext)
                if (documentBytes > configuration.limits.maxHtmlWidgetDocumentBytes) {
                    throw HomeConfigException(
                        "widget ${widget.id} exceeds the HTML widget document byte limit",
                    )
                }
            }
        }
    }

    private fun validateWidget(
        widget: HomeWidget,
        limits: DikcizLimits,
        widgetIDs: MutableSet<String>,
    ) {
        validateIdentifier(widget.id, limits, "widget id")
        if (widget is QuarantinedHomeWidget) {
            // Placeholder: empty-sentinel title, no type validation;
            // grid occupancy is checked in validatePageGrid (RB5).
            if (!widgetIDs.add(canonicalIdentifier(widget.id))) {
                throw HomeConfigException(
                    "$CONFIGURATION_FILE_NAME has a case-insensitive duplicate widget id: ${widget.id}",
                )
            }
            return
        }
        validateTitle(widget.title, limits, "widget title")
        widget.style?.let { style ->
            DikcizStyleCodec.validate(style, "widget ${widget.id}.${DikcizStyleCodec.STYLE_KEY}")
        }
        if (!widgetIDs.add(canonicalIdentifier(widget.id))) {
            throw HomeConfigException(
                "$CONFIGURATION_FILE_NAME has a case-insensitive duplicate widget id: ${widget.id}",
            )
        }
        when (widget) {
            is HtmlHomeWidget -> validateHtmlWidget(widget, limits)
            is AppHomeWidget -> {
                validateComponent(widget, limits)
                DikcizWidgetOptionsCodec.validatePersisted(
                    null, widget.iconSizeDp, "widget ${widget.id}",
                )
            }
            is AppGroupHomeWidget -> {
                validateAppGroup(widget, limits)
                DikcizWidgetOptionsCodec.validatePersisted(
                    widget.columns, widget.iconSizeDp, "widget ${widget.id}",
                )
            }
            is ProviderHomeWidget -> validateProviderWidget(widget, limits)
            is SuggestionsHomeWidget -> {
                DikcizSuggestionsWidgetCodec
                    .validate(widget, "widget ${widget.id}")
                DikcizWidgetOptionsCodec.validatePersisted(
                    widget.columns, widget.iconSizeDp, "widget ${widget.id}",
                )
            }
            is QuarantinedHomeWidget -> Unit
        }
    }

    private fun validateHtmlWidget(
        widget: HtmlHomeWidget,
        limits: DikcizLimits,
    ) {
        validateText(widget.html, limits)
        if (widget.html.isBlank()) {
            throw HomeConfigException("widget ${widget.id} html must not be blank")
        }
        validateText(widget.css, limits)
        validateText(widget.javascript, limits)
        validateHtmlWidgetState(widget.state, "widget ${widget.id} state", limits)
        if (widget.itemStates.length() > DikcizHtmlWidgetStateStore.MAXIMUM_ITEMS) {
            throw HomeConfigException("HTML widget has too many item states")
        }
        widget.itemStates.keys().forEach { itemID ->
            if (!DikcizHtmlWidgetStateStore.ID_PATTERN.matches(itemID)) throw HomeConfigException("HTML item state ID is invalid")
            val itemState = widget.itemStates.opt(itemID) as? JSONObject
                ?: throw HomeConfigException("HTML item state must be an object")
            validateHtmlWidgetState(itemState, "widget ${widget.id} item state", limits)
        }
        validateHtmlWidgetEventSubscriptions(widget)
    }

    private fun validateHtmlWidgetEventSubscriptions(
        widget: HtmlHomeWidget,
    ) {
        val subscriptionKeys = mutableSetOf<String>()
        widget.eventSubscriptions.forEach { subscription ->
            validateAutomationSubscription(subscription, "widget ${widget.id}")
            val key = subscriptionIdentity(subscription)
            if (!subscriptionKeys.add(key)) {
                throw HomeConfigException("widget ${widget.id} has duplicate event subscriptions")
            }
        }
    }

    private fun validateHtmlWidgetState(
        state: JSONObject,
        context: String,
        limits: DikcizLimits,
    ) {
        validateState(state, context, limits)
    }

    /**
     * Every item must sit inside the configured grid, and two items may never claim the
     * same cell. An external edit that breaks either rule is rejected before it can render.
     */
    private fun validatePageGrid(page: HomePage, grid: DikcizNativeGrid) {
        val placed = mutableListOf<DikcizGridRectangle>()
        page.widgets.forEach { widget ->
            val cell = widget.cell
            if (!DikcizGridLayoutEngine.isWithinBounds(grid, cell)) {
                throw HomeConfigException(
                    "page ${page.id} widget ${widget.id} $CELL_KEY leaves the " +
                        "${grid.columns}x${grid.rows} native grid " +
                        "(${DikcizGridFailure.GridBounds.persistedValue})",
                )
            }
            if (DikcizGridLayoutEngine.collides(cell, placed)) {
                throw HomeConfigException(
                    "page ${page.id} widget ${widget.id} $CELL_KEY overlaps another widget " +
                        "(${DikcizGridFailure.GridCollision.persistedValue})",
                )
            }
            placed.add(cell)
        }
    }

    private fun validateComponent(widget: AppHomeWidget, limits: DikcizLimits) {
        if (widget.component.length > limits.maxComponentCharacters) {
            throw HomeConfigException("widget ${widget.id} has an oversized component")
        }
        if (AppTargetKey.parse(widget.component) == null) {
            throw HomeConfigException("widget ${widget.id} has an invalid component")
        }
        widget.shortcutId?.let { shortcutId ->
            if (shortcutId.isBlank() || shortcutId.length > 256 ||
                shortcutId.any(Char::isISOControl)
            ) {
                throw HomeConfigException(
                    "widget ${widget.id} has an invalid shortcutId",
                )
            }
        }
    }

    private fun validateAppGroup(widget: AppGroupHomeWidget, limits: DikcizLimits) {
        if (widget.components.size !in AppGroupLimits.MINIMUM_COMPONENTS..AppGroupLimits.MAXIMUM_COMPONENTS) {
            throw HomeConfigException("widget ${widget.id} has an invalid app group component count")
        }
        val components = mutableSetOf<String>()
        widget.components.forEach { component ->
            if (component.length > limits.maxComponentCharacters) {
                throw HomeConfigException("widget ${widget.id} has an oversized app group component")
            }
            if (AppTargetKey.parse(component) == null) {
                throw HomeConfigException("widget ${widget.id} has an invalid app group component")
            }
            if (!components.add(component)) {
                throw HomeConfigException("widget ${widget.id} has duplicate app group components")
            }
        }
    }

    private fun validateProviderWidget(widget: ProviderHomeWidget, limits: DikcizLimits) {
        if (widget.provider.length > limits.maxComponentCharacters) {
            throw HomeConfigException("widget ${widget.id} has an oversized app widget provider")
        }
        if (AppTargetKey.parse(widget.provider) == null) {
            throw HomeConfigException("widget ${widget.id} has an invalid app widget provider")
        }
        if (widget.appWidgetID < MINIMUM_APP_WIDGET_ID) {
            throw HomeConfigException("widget ${widget.id} has an invalid app widget ID")
        }
    }

    private fun serializeConfiguration(configuration: HomeConfiguration): String {
        val root = configuration.rootNamespaces.copyObject().apply {
            put(VERSION_KEY, configuration.version)
            put(LIMITS_NAMESPACE_KEY, configuration.limits.toJson())
            put(LOGGING_NAMESPACE_KEY, configuration.logging.toJson())
            put(
                LAUNCHER_NAMESPACE_KEY,
                configuration.launcherNamespaces.copyObject().apply {
                    put(HOME_NAMESPACE_KEY, configuration.toHomeJson())
                    put(
                        DikcizChromeCodec.CHROME_KEY,
                        with(DikcizChromeCodec) { configuration.chrome.toJson() },
                    )
                    put(
                        DikcizFrecencyCodec.FRECENCY_KEY,
                        with(DikcizFrecencyCodec) { configuration.frecency.toJson() },
                    )
                    put(
                        DikcizGesturesCodec.GESTURES_KEY,
                        with(DikcizGesturesCodec) { configuration.gestures.toJson() },
                    )
                    put(
                        DikcizSearchProvidersCodec.SEARCH_PROVIDERS_KEY,
                        with(DikcizSearchProvidersCodec) {
                            configuration.searchProviders.toJson()
                        },
                    )
                    put(
                        DikcizProfilesCodec.PROFILES_KEY,
                        with(DikcizProfilesCodec) {
                            filteredProfiles(configuration).toJson()
                        },
                    )
                    // Categories (0.78.0) serialize only once
                    // materialised; absent means implicit
                    // derivation from app-group widgets.
                    if (configuration.categories.materialized) {
                        put(
                            DikcizCategoriesCodec.CATEGORIES_KEY,
                            with(DikcizCategoriesCodec) {
                                configuration.categories.toJson()
                            },
                        )
                    }
                    // Appearance keys exist only when changed
                    // (plan 1.9); a default appearance writes
                    // no namespace at all.
                    if (!configuration.appearance.isDefault) {
                        put(
                            DikcizAppearanceCodec.APPEARANCE_KEY,
                            with(DikcizAppearanceCodec) {
                                configuration.appearance.toJson()
                            },
                        )
                    }
                    // Own names exist only when set (PL-2.5).
                    if (configuration.appNames.isNotEmpty()) {
                        put(
                            DikcizAppNamesCodec.APP_NAMES_KEY,
                            with(DikcizAppNamesCodec) {
                                configuration.appNames.toJson()
                            },
                        )
                    }
                    // Drawer keys exist only when non-default (PL-4.2, P-3).
                    if (!configuration.drawer.isDefault) {
                        put(
                            org.fossify.home.dikciz.drawer.DikcizDrawerCodec.DRAWER_KEY,
                            with(org.fossify.home.dikciz.drawer.DikcizDrawerCodec) {
                                configuration.drawer.toJson()
                            },
                        )
                    }
                    if (!configuration.categoryOrganization.isDefault) {
                        put(
                            DikcizCategoryOrganizationCodec.CATEGORY_ORGANIZATION_KEY,
                            with(DikcizCategoryOrganizationCodec) {
                                configuration.categoryOrganization.toJson()
                            },
                        )
                    }
                    if (!configuration.drawerOrganization.isDefault) {
                        put(
                            DikcizDrawerOrganizationCodec.DRAWER_ORGANIZATION_KEY,
                            with(DikcizDrawerOrganizationCodec) {
                                configuration.drawerOrganization.toJson()
                            },
                        )
                    }
                    if (!configuration.drawerNavigation.isDefault) {
                        put(
                            org.fossify.home.dikciz.drawer.DikcizDrawerNavigationCodec.NAMESPACE_KEY,
                            with(org.fossify.home.dikciz.drawer.DikcizDrawerNavigationCodec) {
                                configuration.drawerNavigation.toJson()
                            },
                        )
                    }
                    // Known-apps switch exists only once set
                    // (absent is on, the smart default).
                    if (!configuration.knownApps.isDefault) {
                        put(
                            DikcizKnownAppsCodec.NAMESPACE_KEY,
                            with(DikcizKnownAppsCodec) {
                                configuration.knownApps.toJson()
                            },
                        )
                    }
                    if (!configuration.embeddingStudent.isDefault) {
                        put(
                            DikcizEmbeddingStudentCodec
                                .NAMESPACE_KEY,
                            with(DikcizEmbeddingStudentCodec) {
                                configuration.embeddingStudent
                                    .toJson()
                            },
                        )
                    }
                },
            )
        }
        return root.toString(JSON_INDENTATION_SPACES)
    }

    private fun HomeConfiguration.withoutRuntimeState(): HomeConfiguration {
        return copy(
            pages = pages.map { page ->
                page.copy(
                    widgets = page.widgets.map { widget ->
                        if (widget is HtmlHomeWidget) {
                            widget.copy(state = JSONObject(), itemStates = JSONObject())
                        } else {
                            widget
                        }
                    },
                )
            },
        )
    }

    private fun serializeManifest(configuration: HomeConfiguration): String {
        val root = configuration.rootNamespaces.copyObject().apply {
            put(VERSION_KEY, configuration.version)
            put(LIMITS_NAMESPACE_KEY, configuration.limits.toJson())
            put(LOGGING_NAMESPACE_KEY, configuration.logging.toJson())
            put(
                LAUNCHER_NAMESPACE_KEY,
                configuration.launcherNamespaces.copyObject().apply {
                    put(HOME_NAMESPACE_KEY, configuration.toHomeManifestJson())
                    put(
                        DikcizChromeCodec.CHROME_KEY,
                        with(DikcizChromeCodec) { configuration.chrome.toJson() },
                    )
                    put(
                        DikcizFrecencyCodec.FRECENCY_KEY,
                        with(DikcizFrecencyCodec) { configuration.frecency.toJson() },
                    )
                    put(
                        DikcizGesturesCodec.GESTURES_KEY,
                        with(DikcizGesturesCodec) { configuration.gestures.toJson() },
                    )
                    put(
                        DikcizSearchProvidersCodec.SEARCH_PROVIDERS_KEY,
                        with(DikcizSearchProvidersCodec) {
                            configuration.searchProviders.toJson()
                        },
                    )
                    put(
                        DikcizProfilesCodec.PROFILES_KEY,
                        with(DikcizProfilesCodec) { configuration.profiles.toJson() },
                    )
                    // Categories (0.78.0) serialize only once
                    // materialised; absent means implicit
                    // derivation from app-group widgets.
                    if (configuration.categories.materialized) {
                        put(
                            DikcizCategoriesCodec.CATEGORIES_KEY,
                            with(DikcizCategoriesCodec) {
                                configuration.categories.toJson()
                            },
                        )
                    }
                    // Appearance keys exist only when changed
                    // (plan 1.9); a default appearance writes
                    // no namespace at all.
                    if (!configuration.appearance.isDefault) {
                        put(
                            DikcizAppearanceCodec.APPEARANCE_KEY,
                            with(DikcizAppearanceCodec) {
                                configuration.appearance.toJson()
                            },
                        )
                    }
                    // Own names exist only when set (PL-2.5).
                    if (configuration.appNames.isNotEmpty()) {
                        put(
                            DikcizAppNamesCodec.APP_NAMES_KEY,
                            with(DikcizAppNamesCodec) {
                                configuration.appNames.toJson()
                            },
                        )
                    }
                    // Drawer keys exist only when non-default (PL-4.2, P-3).
                    if (!configuration.drawer.isDefault) {
                        put(
                            org.fossify.home.dikciz.drawer.DikcizDrawerCodec.DRAWER_KEY,
                            with(org.fossify.home.dikciz.drawer.DikcizDrawerCodec) {
                                configuration.drawer.toJson()
                            },
                        )
                    }
                    if (!configuration.categoryOrganization.isDefault) {
                        put(
                            DikcizCategoryOrganizationCodec.CATEGORY_ORGANIZATION_KEY,
                            with(DikcizCategoryOrganizationCodec) {
                                configuration.categoryOrganization.toJson()
                            },
                        )
                    }
                    if (!configuration.drawerOrganization.isDefault) {
                        put(
                            DikcizDrawerOrganizationCodec.DRAWER_ORGANIZATION_KEY,
                            with(DikcizDrawerOrganizationCodec) {
                                configuration.drawerOrganization.toJson()
                            },
                        )
                    }
                    if (!configuration.drawerNavigation.isDefault) {
                        put(
                            org.fossify.home.dikciz.drawer.DikcizDrawerNavigationCodec.NAMESPACE_KEY,
                            with(org.fossify.home.dikciz.drawer.DikcizDrawerNavigationCodec) {
                                configuration.drawerNavigation.toJson()
                            },
                        )
                    }
                    // Known-apps switch exists only once set
                    // (absent is on, the smart default).
                    if (!configuration.knownApps.isDefault) {
                        put(
                            DikcizKnownAppsCodec.NAMESPACE_KEY,
                            with(DikcizKnownAppsCodec) {
                                configuration.knownApps.toJson()
                            },
                        )
                    }
                    if (!configuration.embeddingStudent.isDefault) {
                        put(
                            DikcizEmbeddingStudentCodec
                                .NAMESPACE_KEY,
                            with(DikcizEmbeddingStudentCodec) {
                                configuration.embeddingStudent
                                    .toJson()
                            },
                        )
                    }
                },
            )
        }
        applyQuarantinedNamespacesToManifest(root, configuration)
        return root.toString(JSON_INDENTATION_SPACES)
    }

    private fun DikcizLimits.toJson(): JSONObject {
        return JSONObject()
            .put(MAX_CONFIG_BYTES_KEY, maxConfigBytes)
            .put(MAX_COMPONENT_CHARACTERS_KEY, maxComponentCharacters)
            .put(MAX_HTML_WIDGET_DOCUMENT_BYTES_KEY, maxHtmlWidgetDocumentBytes)
            .put(MAX_HTML_WIDGETS_PER_PAGE_KEY, maxHtmlWidgetsPerPage)
            .put(MAX_IDENTIFIER_CHARACTERS_KEY, maxIdentifierCharacters)
            .put(MAX_PAGES_KEY, maxPages)
            .put(MAX_TEXT_CHARACTERS_KEY, maxTextCharacters)
            .put(MAX_TITLE_CHARACTERS_KEY, maxTitleCharacters)
            .put(MAX_WIDGETS_PER_PAGE_KEY, maxWidgetsPerPage)
    }

    private fun DikcizLoggingConfiguration.toJson(): JSONObject {
        return JSONObject()
            .put(LOG_LEVEL_KEY, level.persistedValue)
            .put(LOG_RETENTION_DAYS_KEY, retentionDays)
            .put(LOG_MAXIMUM_TOTAL_BYTES_KEY, maxTotalBytes)
    }

    private fun DikcizAutomationSubscription.toJson(): JSONObject = JSONObject()
        .put(AUTOMATION_EVENT_KEY, customEventName ?: event.persistedValue)
        .put(AUTOMATION_MINIMUM_INTERVAL_MILLISECONDS_KEY, minimumIntervalMilliseconds)
        .apply {
            coalescingKey?.let { put(AUTOMATION_COALESCING_KEY, it) }
            if (packageNames.isNotEmpty()) {
                put(AUTOMATION_PACKAGES_KEY, JSONArray(packageNames))
            }
            alarmIntervalMilliseconds?.let { put(AUTOMATION_ALARM_INTERVAL_MILLISECONDS_KEY, it) }
        }

    private fun HomeConfiguration.toHomeJson(): JSONObject {
        return JSONObject()
            .put(HOME_PAGE_ID_KEY, homePageID)
            .put(SELECTED_PAGE_ID_KEY, selectedPageID)
            .put(NATIVE_GRID_KEY, nativeGrid.toJson())
            .put(DikcizStyleCodec.STYLE_DEFAULTS_KEY, DikcizStyleCodec.run { styleDefaults.toJson() })
            .put(PAGES_KEY, JSONArray().apply {
                pages.forEach { put(it.toJson()) }
            })
            .apply {
                launcherBackground?.let { background ->
                    put(
                        DikcizLauncherBackgroundCodec.BACKGROUND_KEY,
                        DikcizLauncherBackgroundCodec.run { background.toJson() },
                    )
                }
                selectedThemeID?.let { put(SELECTED_THEME_ID_KEY, it) }
            }
    }

    private fun HomeConfiguration.toHomeManifestJson(): JSONObject {
        val selection = quarantinedSelectionState
        val manifestHomePageID = if (
            selection?.originalHomePageId != null &&
            !selection.homeExplicitlyChanged
        ) {
            selection.originalHomePageId
        } else {
            homePageID
        }
        val manifestSelectedPageID = if (
            selection?.originalSelectedPageId != null &&
            !selection.selectionExplicitlyChanged
        ) {
            selection.originalSelectedPageId
        } else {
            selectedPageID
        }
        return JSONObject()
            .put(HOME_PAGE_ID_KEY, manifestHomePageID)
            .put(SELECTED_PAGE_ID_KEY, manifestSelectedPageID)
            .put(NATIVE_GRID_KEY, nativeGrid.toJson())
            .put(DikcizStyleCodec.STYLE_DEFAULTS_KEY, DikcizStyleCodec.run { styleDefaults.toJson() })
            .put(PAGES_KEY, JSONArray().apply {
                HomeConfigQuarantine.mergeManifestIds(
                    pages.map(HomePage::id),
                    quarantinedPages.map { page ->
                        Triple(
                            page.pageId,
                            page.originalManifestIndex,
                            page.isDuplicateTwin,
                        )
                    },
                ).forEach(::put)
            })
            .apply {
                launcherBackground?.let { background ->
                    put(
                        DikcizLauncherBackgroundCodec.BACKGROUND_KEY,
                        DikcizLauncherBackgroundCodec.run { background.toJson() },
                    )
                }
                selectedThemeID?.let { put(SELECTED_THEME_ID_KEY, it) }
            }
    }

    private fun HomePage.toJson(): JSONObject {
        val json = JSONObject()
            .put(ID_KEY, id)
            .put(TITLE_KEY, title)
            .put(POSITION_KEY, position.toJson())
            .put(DikcizStyleCodec.LOCKED_KEY, locked)
            .put(WIDGETS_KEY, JSONArray().apply {
                // Clean document only: placeholders never serialise.
                widgets.filterNot { it is QuarantinedHomeWidget }
                    .forEach { put(it.toJson()) }
            })
        return json
    }

    private fun HomePage.toManifestJson(): JSONObject {
        return JSONObject()
            .put(ID_KEY, id)
            .put(TITLE_KEY, title)
            .put(POSITION_KEY, position.toJson())
            .put(DikcizStyleCodec.LOCKED_KEY, locked)
            .put(WIDGETS_KEY, JSONArray().apply {
                HomeConfigQuarantine.mergeManifestIds(
                    widgets.map(HomeWidget::id),
                    quarantinedUnplacedWidgets.map { widget ->
                        Triple(
                            widget.id,
                            widget.originalManifestIndex,
                            widget.isDuplicateTwin,
                        )
                    },
                ).forEach(::put)
            })
    }

    private fun PagePosition.toJson(): JSONObject {
        return JSONObject()
            .put(PAGE_COLUMN_KEY, column)
            .put(PAGE_ROW_KEY, row)
    }

    private fun HomeWidget.toJson(): JSONObject {
        if (this is QuarantinedHomeWidget) {
            throw IllegalStateException(
                "item_quarantined: quarantined widget $id must never serialise",
            )
        }
        val json = JSONObject()
            .put(ID_KEY, id)
            .put(TITLE_KEY, title)
            .put(ENABLED_KEY, enabled)
            .put(DikcizStyleCodec.LOCKED_KEY, locked)
            .put(CELL_KEY, cell.toJson())
        style?.let { value ->
            json.put(DikcizStyleCodec.STYLE_KEY, DikcizStyleCodec.run { value.toJson() })
        }
        when (this) {
            is HtmlHomeWidget -> {
                json.put(TYPE_KEY, HTML_WIDGET_TYPE)
                json.put(HTML_KEY, html)
                json.put(CSS_KEY, css)
                json.put(JAVASCRIPT_KEY, javascript)
                json.put(STATE_KEY, JSONObject(state.toString()))
                json.put(ITEM_STATES_KEY, JSONObject(itemStates.toString()))
                json.put(HTML_HEIGHT_MODE_KEY, heightMode.persistedValue)
                if (showTitle) json.put(SHOW_TITLE_KEY, true)
                json.put(HTML_EVENT_SUBSCRIPTIONS_KEY, JSONArray().apply {
                    eventSubscriptions.forEach { subscription -> put(subscription.toJson()) }
                })
            }
            is AppHomeWidget -> {
                json.put(TYPE_KEY, APP_WIDGET_TYPE)
                json.put(COMPONENT_KEY, component)
                shortcutId?.let { json.put(SHORTCUT_ID_KEY, it) }
                json.put(DISPLAY_STYLE_KEY, displayStyle.persistedValue)
                DikcizWidgetOptionsCodec.writePersisted(
                    json, null, iconSizeDp, showLabels,
                )
            }
            is AppGroupHomeWidget -> {
                json.put(TYPE_KEY, APP_GROUP_WIDGET_TYPE)
                json.put(COMPONENTS_KEY, JSONArray().apply {
                    components.forEach(::put)
                })
                autoSort?.let { json.put(AUTO_SORT_KEY, it) }
                DikcizWidgetOptionsCodec.writePersisted(
                    json, columns, iconSizeDp, showLabels,
                )
            }
            is ProviderHomeWidget -> {
                json.put(TYPE_KEY, PROVIDER_WIDGET_TYPE)
                json.put(PROVIDER_KEY, provider)
                json.put(APP_WIDGET_ID_KEY, appWidgetID)
            }
            is SuggestionsHomeWidget -> {
                json.put(TYPE_KEY, SUGGESTIONS_WIDGET_TYPE)
                DikcizSuggestionsWidgetCodec.write(json, this)
                DikcizWidgetOptionsCodec.writePersisted(
                    json, columns, iconSizeDp, showLabels,
                )
            }
            is QuarantinedHomeWidget -> throw IllegalStateException(
                "item_quarantined: quarantined widget $id must never serialise",
            )
        }
        return json
    }

    private fun DikcizGridRectangle.toJson(): JSONObject {
        return JSONObject()
            .put(CELL_COLUMN_KEY, column)
            .put(CELL_ROW_KEY, row)
            .put(CELL_COLUMN_SPAN_KEY, columnSpan)
            .put(CELL_ROW_SPAN_KEY, rowSpan)
    }

    private fun DikcizNativeGrid.toJson(): JSONObject {
        return JSONObject()
            .put(GRID_COLUMNS_KEY, columns)
            .put(GRID_ROWS_KEY, rows)
            .put(GRID_GAP_DP_KEY, gapDP)
            .put(GRID_OUTER_PADDING_DP_KEY, outerPaddingDP)
    }

    private fun JSONObject.requireOnlyKeys(allowedKeys: Set<String>, context: String) {
        val iterator = keys()
        while (iterator.hasNext()) {
            val key = iterator.next()
            if (key !in allowedKeys) {
                throw HomeConfigException("$context has an unknown key: $key")
            }
        }
    }

    private fun JSONObject.requireArray(key: String, context: String): JSONArray {
        val value = requireValue(key, context)
        if (value !is JSONArray) {
            throw HomeConfigException("$context.$key must be an array")
        }
        return value
    }

    private fun JSONObject.requireObject(key: String, context: String): JSONObject {
        val value = requireValue(key, context)
        if (value !is JSONObject) {
            throw HomeConfigException("$context.$key must be an object")
        }
        return value
    }

    private fun JSONObject.requireString(key: String, context: String, maximumLength: Int): String {
        val value = requireValue(key, context)
        if (value !is String) {
            throw HomeConfigException("$context.$key must be a string")
        }
        if (value.length > maximumLength || value.contains(NUL_CHARACTER)) {
            throw HomeConfigException("$context.$key has an invalid length or character")
        }
        return value
    }

    private fun JSONObject.requireIdentifier(
        key: String,
        context: String,
        limits: DikcizLimits,
    ): String {
        val value = requireString(key, context, limits.maxIdentifierCharacters)
        validateIdentifier(value, limits, "$context.$key")
        return value
    }

    private fun JSONObject.optionalIdentifier(
        key: String,
        context: String,
        limits: DikcizLimits,
    ): String? {
        if (!has(key)) {
            return null
        }
        return requireIdentifier(key, context, limits)
    }

    private fun JSONObject.requireTitle(
        key: String,
        context: String,
        limits: DikcizLimits,
    ): String {
        val value = requireString(key, context, limits.maxTitleCharacters)
        validateTitle(value, limits, "$context.$key")
        return value
    }

    private fun JSONObject.requireText(
        key: String,
        context: String,
        limits: DikcizLimits,
    ): String {
        // Widget source only: floored at the source cap so a
        // bundled script larger than the configured generic
        // text limit still loads and refreshes (0.106.0
        // frecency-apps script.js is 80,469 bytes against the
        // default 65,536 maxTextCharacters).
        val value = requireString(
            key,
            context,
            maxOf(
                limits.maxTextCharacters,
                HtmlWidgetResourceLimits.MAXIMUM_SOURCE_BYTES,
            ),
        )
        validateText(value, limits)
        return value
    }

    private fun JSONObject.optionalText(
        key: String,
        context: String,
        limits: DikcizLimits,
    ): String {
        if (!has(key)) {
            return ""
        }
        return requireText(key, context, limits)
    }

    private fun JSONObject.requireBoolean(key: String, context: String): Boolean {
        val value = requireValue(key, context)
        if (value !is Boolean) {
            throw HomeConfigException("$context.$key must be a boolean")
        }
        return value
    }

    private fun JSONObject.optionalBoolean(
        key: String,
        context: String,
        defaultValue: Boolean = false,
    ): Boolean {
        if (!has(key)) {
            return defaultValue
        }
        return requireBoolean(key, context)
    }

    private fun JSONObject.optionalAppWidgetDisplayStyle(
        context: String,
    ): AppWidgetDisplayStyle {
        if (!has(DISPLAY_STYLE_KEY)) {
            return AppWidgetDisplayStyle.IconWithLabel
        }
        val persistedValue = requireString(
            DISPLAY_STYLE_KEY,
            context,
            MAXIMUM_APP_WIDGET_DISPLAY_STYLE_LENGTH,
        )
        return AppWidgetDisplayStyle.fromPersistedValue(persistedValue)
            ?: throw HomeConfigException(
                "$context has an unknown app widget display style: $persistedValue",
            )
    }

    private fun JSONObject.requireInt(key: String, context: String): Int {
        val value = requireValue(key, context)
        if (value !is Number || value.toLong().toDouble() != value.toDouble()) {
            throw HomeConfigException("$context.$key must be an integer")
        }
        val number = value.toLong()
        if (number !in Int.MIN_VALUE..Int.MAX_VALUE) {
            throw HomeConfigException("$context.$key is outside the integer range")
        }
        return number.toInt()
    }

    private fun JSONObject.requireBoundedInt(
        key: String,
        context: String,
        minimum: Int,
        maximum: Int,
    ): Int {
        val value = requireInt(key, context)
        if (value !in minimum..maximum) {
            throw HomeConfigException("$context.$key must be $minimum through $maximum")
        }
        return value
    }

    private fun JSONObject.requireBoundedLong(
        key: String,
        context: String,
        minimum: Long,
        maximum: Long,
    ): Long {
        val value = requireValue(key, context)
        if (value !is Number || value.toLong().toDouble() != value.toDouble()) {
            throw HomeConfigException("$context.$key must be an integer")
        }
        val number = value.toLong()
        if (number !in minimum..maximum) {
            throw HomeConfigException("$context.$key must be $minimum through $maximum")
        }
        return number
    }

    private fun JSONObject.optionalBoundedLong(
        key: String,
        context: String,
        minimum: Long,
        maximum: Long,
    ): Long? {
        if (!has(key)) {
            return null
        }
        return requireBoundedLong(key, context, minimum, maximum)
    }

    private fun JSONObject.requireValue(key: String, context: String): Any {
        if (!has(key) || isNull(key)) {
            throw HomeConfigException("$context.$key is required")
        }
        return get(key)
    }

    private fun JSONArray.getJSONObjectAt(index: Int, context: String): JSONObject {
        val value = get(index)
        if (value !is JSONObject) {
            throw HomeConfigException("$context must be an object")
        }
        return value
    }

    private fun JSONArray.getStringAt(index: Int, context: String, maximumLength: Int): String {
        val value = get(index)
        if (value !is String || value.length > maximumLength || value.contains(NUL_CHARACTER)) {
            throw HomeConfigException("$context must be a valid string")
        }
        return value
    }

    private fun JSONArray.requireIdentifierAt(
        index: Int,
        context: String,
        limits: DikcizLimits,
    ): String {
        val value = get(index)
        if (value !is String) {
            throw HomeConfigException("$context must be an identifier string")
        }
        validateIdentifier(value, limits, context)
        return value
    }

    private fun JSONObject.copyNamespacesExcept(
        excludedKeys: Set<String>,
        context: String,
    ): JSONObject {
        val copy = JSONObject()
        val iterator = keys()
        while (iterator.hasNext()) {
            val key = iterator.next()
            if (key in excludedKeys) {
                continue
            }
            validateNamespaceName(key, context)
            val value = get(key)
            if (value !is JSONObject) {
                throw HomeConfigException("$context.$key must be an object")
            }
            copy.put(key, value)
        }
        return copy
    }

    private fun JSONObject.copyObject(): JSONObject {
        val copy = JSONObject()
        val iterator = keys()
        while (iterator.hasNext()) {
            val key = iterator.next()
            copy.put(key, get(key))
        }
        return copy
    }

    private fun validateNamespaceName(value: String, context: String) {
        if (!NAMESPACE_PATTERN.matches(value)) {
            throw HomeConfigException("$context has an invalid namespace: $value")
        }
    }

    private fun validateIdentifier(value: String, limits: DikcizLimits, context: String) {
        if (value.length > limits.maxIdentifierCharacters || !IDENTIFIER_PATTERN.matches(value)) {
            throw HomeConfigException("$context has an invalid identifier")
        }
    }

    private fun canonicalIdentifier(value: String): String = value.lowercase(Locale.ROOT)

    private fun validateTitle(value: String, limits: DikcizLimits, context: String) {
        if (value.isBlank() || value.length > limits.maxTitleCharacters || value.contains(NUL_CHARACTER)) {
            throw HomeConfigException("$context cannot be blank or contain an invalid character")
        }
    }

    private fun validateText(value: String, limits: DikcizLimits) {
        // Widget source only; see requireText for the floor.
        val maximum = maxOf(
            limits.maxTextCharacters,
            HtmlWidgetResourceLimits.MAXIMUM_SOURCE_BYTES,
        )
        if (value.length > maximum || value.contains(NUL_CHARACTER)) {
            throw HomeConfigException("text has an invalid length or character")
        }
    }

    private fun sharedStorageRoot(): File = environment.sharedStorageRoot

    private fun resolveConfigurationDirectoryName(): String {
        // Synchronized across instances: HomeConfigStore is created
        // freely on many threads, and an unsynchronized race let
        // one instance rename Dikciz -> Frecency while another,
        // having already checked, failed its own rename (source
        // gone) and kept using the legacy name -- recreating a
        // split-brain /sdcard/Dikciz tree beside /sdcard/Frecency.
        // Once the current tree is resolved for a root it is
        // cached process-wide; a legacy fallback (rename failed,
        // e.g. storage access not yet granted) is not cached, so
        // the rename retries on the next store creation.
        val root = sharedStorageRoot()
        return synchronized(CONFIGURATION_LOCK) {
            resolvedDirectoryNames[root.absolutePath]?.let {
                return@synchronized it
            }
            val current = File(root, CONFIGURATION_DIRECTORY_NAME)
            val legacy = File(root, LEGACY_CONFIGURATION_DIRECTORY_NAME)
            val resolved = when {
                current.exists() -> {
                    if (legacy.exists()) storageDirectoryConflict = true
                    CONFIGURATION_DIRECTORY_NAME
                }
                !legacy.exists() -> CONFIGURATION_DIRECTORY_NAME
                runCatching { legacy.renameTo(current) }
                    .getOrDefault(false) -> CONFIGURATION_DIRECTORY_NAME
                // Rename failed but the current tree appeared
                // anyway (another process won): use it, never the
                // legacy name.
                current.exists() -> CONFIGURATION_DIRECTORY_NAME
                else -> LEGACY_CONFIGURATION_DIRECTORY_NAME
            }
            if (resolved == CONFIGURATION_DIRECTORY_NAME) {
                resolvedDirectoryNames[root.absolutePath] = resolved
            }
            resolved
        }
    }

    // ------------------------------------------------------------------
    // P1.5 config quarantine (spec v2.1 Decisions 1-5, RB1-RB8)
    // ------------------------------------------------------------------

    private data class WidgetScreening(
        val healthyJson: JSONObject?,
        val healthyWidget: HomeWidget?,
        val placed: QuarantinedHomeWidget?,
        val unplaced: QuarantinedUnplacedWidget?,
        val originalIndex: Int,
        // DW-1: a removed categories widget screened out of
        // the page, carried for archive/count. Never a
        // placeholder: migration is not quarantine.
        val droppedCategories: DroppedLegacyWidget? = null,
    )

    private data class PageScreening(
        val expandedJson: JSONObject,
        val placeholders: List<QuarantinedHomeWidget>,
        val unplaced: List<QuarantinedUnplacedWidget>,
        val widgetOrder: List<String>,
        val droppedCategories: List<DroppedLegacyWidget> = emptyList(),
    )

    /**
     * QUARANTINE tree load: screen every page/widget/namespace,
     * quarantine what is broken, parse the clean remainder, then
     * inject placeholders and validate the whole. Still-fatal set
     * (Decision 3) throws exactly as STRICT does.
     */
    private fun loadQuarantineTreeWithMigration(): ConfigLoadResult {
        val root = readJsonDocument(configurationFile, CONFIGURATION_FILE_NAME)
        if (root.requireInt(VERSION_KEY, CONFIGURATION_FILE_NAME) !=
            CURRENT_CONFIGURATION_VERSION
        ) {
            throw HomeConfigException(
                "$CONFIGURATION_FILE_NAME version must be $CURRENT_CONFIGURATION_VERSION",
            )
        }
        val limits = root.requireObject(LIMITS_NAMESPACE_KEY, CONFIGURATION_FILE_NAME)
            .parseLimits()
        root.parseLogging()
        val launcher = root.requireObject(LAUNCHER_NAMESPACE_KEY, CONFIGURATION_FILE_NAME)
        val home = launcher.requireObject(HOME_NAMESPACE_KEY, LAUNCHER_NAMESPACE_KEY)
        home.requireOnlyKeys(HOME_KEYS, "$LAUNCHER_NAMESPACE_KEY.$HOME_NAMESPACE_KEY")
        val nativeGrid = home.parseNativeGrid("$LAUNCHER_NAMESPACE_KEY.$HOME_NAMESPACE_KEY")
        val originalSelected = home.requireIdentifier(
            SELECTED_PAGE_ID_KEY,
            "$LAUNCHER_NAMESPACE_KEY.$HOME_NAMESPACE_KEY",
            limits,
        )
        val originalHome = home.optionalIdentifier(
            HOME_PAGE_ID_KEY,
            "$LAUNCHER_NAMESPACE_KEY.$HOME_NAMESPACE_KEY",
            limits,
        ) ?: originalSelected

        val quarantinedNamespaces = mutableListOf<QuarantinedNamespace>()
        val expandedRoot = JSONObject(root.toString())
        val expandedLauncher = expandedRoot.getJSONObject(LAUNCHER_NAMESPACE_KEY)
        val expandedHome = expandedLauncher.getJSONObject(HOME_NAMESPACE_KEY)
        screenNamespaces(
            launcher,
            home,
            expandedLauncher,
            expandedHome,
            quarantinedNamespaces,
        )

        val pageReferences = home.requireArray(
            PAGES_KEY,
            "$LAUNCHER_NAMESPACE_KEY.$HOME_NAMESPACE_KEY",
        )
        if (pageReferences.length() < MINIMUM_PAGE_COUNT) {
            throw HomeConfigException(
                "$LAUNCHER_NAMESPACE_KEY.$HOME_NAMESPACE_KEY.$PAGES_KEY must contain " +
                    "$MINIMUM_PAGE_COUNT through ${limits.maxPages} pages",
            )
        }
        val quarantinedPages = mutableListOf<QuarantinedPage>()
        val screenings = linkedMapOf<String, PageScreening>()
        val expandedPages = JSONArray()
        val seenPageIds = mutableSetOf<String>()
        val seenPositions = mutableSetOf<PagePosition>()
        val seenWidgetIds = mutableSetOf<String>()
        var healthyPageCount = 0
        repeat(pageReferences.length()) { index ->
            val pageId = pageReferences.requireIdentifierAt(
                index,
                "$PAGES_KEY[$index]",
                limits,
            )
            if (!seenPageIds.add(canonicalIdentifier(pageId))) {
                quarantinedPages += quarantinedPageRecord(
                    pageId,
                    index,
                    isDuplicateTwin = true,
                    errorCode = "page_duplicate_id",
                    headline = "A saved page appears twice",
                    detail = "pages/$pageId is listed more than once",
                )
                return@repeat
            }
            if (healthyPageCount >= limits.maxPages) {
                quarantinedPages += quarantinedPageRecord(
                    pageId,
                    index,
                    isDuplicateTwin = false,
                    errorCode = "limit_exceeded",
                    headline = "A saved page is over the page limit",
                    detail = "pages/$pageId exceeds maxPages ${limits.maxPages}",
                )
                return@repeat
            }
            val screening = try {
                screenPage(
                    pageId,
                    limits,
                    nativeGrid,
                    seenWidgetIds,
                    seenPositions,
                )
            } catch (failure: QuarantinePageFailure) {
                quarantinedPages += quarantinedPageRecord(
                    pageId,
                    index,
                    isDuplicateTwin = false,
                    errorCode = failure.errorCode,
                    headline = failure.headline,
                    detail = failure.message.orEmpty(),
                )
                null
            }
            if (screening != null) {
                healthyPageCount++
                screenings[pageId] = screening
                expandedPages.put(screening.expandedJson)
            }
        }
        if (healthyPageCount < MINIMUM_PAGE_COUNT) {
            throw HomeConfigException(
                "No healthy page could be loaded from $CONFIGURATION_FILE_NAME",
            )
        }
        val healthyPageIds = screenings.keys.toList()
        val fallbackHome = originalHome.takeIf { it in healthyPageIds }
            ?: healthyPageIds.first()
        val fallbackSelected = originalSelected.takeIf { it in healthyPageIds }
            ?: fallbackHome
        expandedHome.put(SELECTED_PAGE_ID_KEY, fallbackSelected)
        expandedHome.put(HOME_PAGE_ID_KEY, fallbackHome)
        expandedHome.put(PAGES_KEY, expandedPages)

        var configuration = parseConfiguration(
            expandedRoot.toString(),
            validate = false,
        )
        // Inject placeholders/unplaced in original manifest order.
        configuration = configuration.copy(
            pages = configuration.pages.map { page ->
                val screening = screenings[page.id] ?: return@map page
                val healthyById = page.widgets.associateBy(HomeWidget::id)
                val placedById = screening.placeholders.associateBy { it.id }
                val ordered = screening.widgetOrder.mapNotNull { widgetId ->
                    healthyById[widgetId] ?: placedById[widgetId]
                }
                page.copy(
                    widgets = ordered,
                    quarantinedUnplacedWidgets = screening.unplaced,
                )
            },
            quarantinedPages = quarantinedPages,
            quarantinedNamespaces = quarantinedNamespaces,
            quarantinedSelectionState = if (
                originalSelected !in healthyPageIds ||
                originalHome !in healthyPageIds
            ) {
                QuarantinedSelectionState(
                    originalSelectedPageId = originalSelected,
                    fallbackSelectedPageId = fallbackSelected,
                    originalHomePageId = originalHome,
                    fallbackHomePageId = fallbackHome,
                )
            } else {
                null
            },
        )
        // HTML document-byte budget attribution needs the real
        // widget context, so it runs post-parse (Decision 3).
        configuration = quarantineHtmlBudgetExcess(configuration)
        // Profiles referencing a page that is neither healthy nor
        // quarantined quarantine the profiles namespace (RB2);
        // references to quarantined pages stay unfiltered.
        configuration = quarantineInvalidProfiles(configuration, root)
        validateConfiguration(configuration)
        val migration = LegacyWidgetMigration(
            screenings.values.flatMap { it.droppedCategories },
        )
        return ConfigLoadResult(
            DikcizCategoriesWidgetMigration.applyMigration(
                configuration,
                migration,
            ),
            migration,
        )
    }

    private class QuarantinePageFailure(
        val errorCode: String,
        val headline: String,
        message: String,
        cause: Throwable? = null,
    ) : Exception(message, cause)

    private fun screenPage(
        pageId: String,
        limits: DikcizLimits,
        nativeGrid: DikcizNativeGrid,
        seenWidgetIds: MutableSet<String>,
        seenPositions: MutableSet<PagePosition>,
    ): PageScreening {
        val pageFile = File(pageDirectory(pageId), PAGE_FILE_NAME)
        val page = try {
            readJsonDocument(pageFile, "$PAGES_DIRECTORY_NAME/$pageId/$PAGE_FILE_NAME")
        } catch (failure: HomeConfigException) {
            throw QuarantinePageFailure(
                errorCode = when {
                    !pageFile.isFile -> "page_missing"
                    pageFile.length() > MAXIMUM_CONFIGURATION_DOCUMENT_BYTES ->
                        "page_oversized"
                    else -> "page_corrupt"
                },
                headline = "A saved page could not be loaded",
                message = failure.message.orEmpty(),
                cause = failure,
            )
        }
        val header = try {
            page.requireOnlyKeys(PAGE_KEYS, "page $pageId")
            val persistedId = page.requireIdentifier(ID_KEY, PAGE_FILE_NAME, limits)
            if (persistedId != pageId) {
                throw QuarantinePageFailure(
                    "page_id_mismatch",
                    "A saved page could not be loaded",
                    "page reference $pageId does not match page id $persistedId",
                )
            }
            page.requireTitle(TITLE_KEY, "page $pageId", limits)
            val position = page.requirePagePosition("page $pageId", limits)
            page.optionalBoolean(DikcizStyleCodec.LOCKED_KEY, "page $pageId")
            val references = page.requireArray(WIDGETS_KEY, "page $pageId")
            // Review ND2: validate every widget reference before
            // mutating seenPositions/seenWidgetIds, so a bad ref
            // cannot over-quarantine later healthy pages/widgets.
            repeat(references.length()) { index ->
                references.requireIdentifierAt(
                    index,
                    "$WIDGETS_KEY[$index]",
                    limits,
                )
            }
            position
        } catch (failure: QuarantinePageFailure) {
            throw failure
        } catch (failure: HomeConfigException) {
            throw QuarantinePageFailure(
                "page_header_invalid",
                "A saved page could not be loaded",
                failure.message.orEmpty(),
                failure,
            )
        }
        if (!seenPositions.add(header)) {
            throw QuarantinePageFailure(
                "page_duplicate_position",
                "A saved page overlaps another page",
                "page $pageId duplicates position ${header.column},${header.row}",
            )
        }
        val widgetReferences = page.getJSONArray(WIDGETS_KEY)
        val healthyJson = JSONArray()
        val placeholders = mutableListOf<QuarantinedHomeWidget>()
        val unplaced = mutableListOf<QuarantinedUnplacedWidget>()
        val droppedCategories = mutableListOf<DroppedLegacyWidget>()
        val widgetOrder = mutableListOf<String>()
        val occupied = mutableListOf<DikcizGridRectangle>()
        var placedCount = 0
        var enabledHtmlCount = 0
        repeat(widgetReferences.length()) { index ->
            val widgetId = widgetReferences.requireIdentifierAt(
                index,
                "$WIDGETS_KEY[$index]",
                limits,
            )
            val screening = screenWidget(
                pageId = pageId,
                widgetId = widgetId,
                index = index,
                limits = limits,
                nativeGrid = nativeGrid,
                seenWidgetIds = seenWidgetIds,
                occupied = occupied,
                placedCount = placedCount,
                enabledHtmlCount = enabledHtmlCount,
            )
            screening.healthyJson?.let { healthyJson.put(it) }
            screening.placed?.let { placeholders += it }
            screening.unplaced?.let { unplaced += it }
            screening.droppedCategories?.let { droppedCategories += it }
            if (screening.healthyJson != null || screening.placed != null) {
                widgetOrder += widgetId
                placedCount++
                val cell = screening.healthyWidget?.cell ?: screening.placed?.cell
                cell?.let { occupied += it }
                val healthy = screening.healthyWidget
                if (healthy is HtmlHomeWidget && healthy.enabled) {
                    enabledHtmlCount++
                }
            }
        }
        return PageScreening(
            expandedJson = JSONObject(page.toString()).put(WIDGETS_KEY, healthyJson),
            placeholders = placeholders,
            unplaced = unplaced,
            widgetOrder = widgetOrder,
            droppedCategories = droppedCategories,
        )
    }

    private fun screenWidget(
        pageId: String,
        widgetId: String,
        index: Int,
        limits: DikcizLimits,
        nativeGrid: DikcizNativeGrid,
        seenWidgetIds: MutableSet<String>,
        occupied: List<DikcizGridRectangle>,
        placedCount: Int,
        enabledHtmlCount: Int,
    ): WidgetScreening {
        val rawRelativePath =
            "$PAGES_DIRECTORY_NAME/$pageId/$WIDGETS_DIRECTORY_NAME/" +
                "$widgetId.$JSON_FILE_EXTENSION"
        val stateRelativeDir =
            "$PAGES_DIRECTORY_NAME/$pageId/$WIDGETS_DIRECTORY_NAME/$widgetId"
        val widgetFile = File(widgetDirectory(pageId), "$widgetId.$JSON_FILE_EXTENSION")
        val stateDir = File(widgetDirectory(pageId), widgetId)
        fun rawHash(): String = rawContentHash(widgetFile, stateDir)
        fun unplaced(
            errorCode: String,
            headline: String,
            detail: String,
            typeHint: String? = null,
            providerId: Int? = null,
            twin: Boolean = false,
        ) = WidgetScreening(
            healthyJson = null,
            healthyWidget = null,
            placed = null,
            unplaced = QuarantinedUnplacedWidget(
                id = widgetId,
                originalManifestIndex = index,
                isDuplicateTwin = twin,
                widgetTypeHint = typeHint,
                preservedProviderAppWidgetId = providerId,
                rawRelativePath = rawRelativePath,
                rawStateRelativeDir = stateRelativeDir,
                rawContentSha256 = rawHash(),
                errorCode = errorCode,
                plainHeadline = headline,
                technicalDetail = HomeConfigQuarantine.technicalDetail(detail),
            ),
            originalIndex = index,
        )
        fun placedOrUnplaced(
            errorCode: String,
            headline: String,
            detail: String,
            cell: DikcizGridRectangle?,
            typeHint: String?,
            providerId: Int?,
        ): WidgetScreening {
            val canPlace = cell != null &&
                DikcizGridLayoutEngine.isWithinBounds(nativeGrid, cell) &&
                !DikcizGridLayoutEngine.collides(cell, occupied) &&
                placedCount < limits.maxWidgetsPerPage
            return if (canPlace && cell != null) {
                WidgetScreening(
                    healthyJson = null,
                    healthyWidget = null,
                    placed = QuarantinedHomeWidget(
                        id = widgetId,
                        cell = cell,
                        originalManifestIndex = index,
                        widgetTypeHint = typeHint,
                        preservedProviderAppWidgetId = providerId,
                        rawRelativePath = rawRelativePath,
                        rawStateRelativeDir = stateRelativeDir,
                        rawContentSha256 = rawHash(),
                        errorCode = errorCode,
                        plainHeadline = headline,
                        technicalDetail =
                            HomeConfigQuarantine.technicalDetail(detail),
                    ),
                    unplaced = null,
                    originalIndex = index,
                )
            } else {
                unplaced(errorCode, headline, detail, typeHint, providerId)
            }
        }

        if (!seenWidgetIds.add(canonicalIdentifier(widgetId))) {
            val hint = runCatching {
                readJsonDocument(widgetFile, rawRelativePath)
            }.getOrNull()
            return unplaced(
                errorCode = "widget_duplicate_id",
                headline = "A saved widget appears twice",
                detail = "$rawRelativePath duplicates an earlier widget id",
                typeHint = hint?.let { widgetTypeHint(it) },
                providerId = hint?.let { preservedProviderId(it) },
                twin = true,
            )
        }
        val widgetJson = try {
            readJsonDocument(widgetFile, rawRelativePath)
        } catch (failure: HomeConfigException) {
            return placedOrUnplaced(
                errorCode = when {
                    !widgetFile.isFile -> "widget_missing"
                    widgetFile.length() > MAXIMUM_CONFIGURATION_DOCUMENT_BYTES ->
                        "widget_oversized"
                    else -> "widget_corrupt"
                },
                headline = "A saved widget could not be loaded",
                detail = failure.message.orEmpty(),
                cell = null,
                typeHint = null,
                providerId = null,
            )
        }
        val typeHint = widgetTypeHint(widgetJson)
        val providerId = preservedProviderId(widgetJson)
        val cell = runCatching {
            widgetJson.requireWidgetCell("widget $widgetId")
        }.getOrNull()
        val persistedId = runCatching {
            widgetJson.requireIdentifier(ID_KEY, "widget $widgetId", limits)
        }.getOrNull()
        if (persistedId != widgetId) {
            return placedOrUnplaced(
                "widget_id_mismatch",
                "A saved widget could not be loaded",
                "widget reference $widgetId does not match widget id $persistedId",
                cell,
                typeHint,
                providerId,
            )
        }
        if (typeHint == HTML_WIDGET_TYPE) {
            try {
                htmlWidgetStates.expand(pageId, widgetId, widgetJson)
            } catch (failure: HomeConfigException) {
                return placedOrUnplaced(
                    "widget_state_corrupt",
                    "A saved widget could not be loaded",
                    failure.message.orEmpty(),
                    cell,
                    typeHint,
                    providerId,
                )
            }
        }
        val parsed = try {
            val widget = when (
                val result = widgetJson.parseWidget(
                    "widget $widgetId", limits, pageId,
                )
            ) {
                is ParsedWidgetResult.Loaded -> result.widget
                is ParsedWidgetResult.DroppedLegacy -> return WidgetScreening(
                    healthyJson = null,
                    healthyWidget = null,
                    placed = null,
                    unplaced = null,
                    originalIndex = index,
                    droppedCategories = result.legacy.takeIf {
                        it.type == CATEGORIES_WIDGET_TYPE
                    },
                )
            }
            validateWidget(widget, limits, mutableSetOf())
            widget
        } catch (failure: HomeConfigException) {
            return placedOrUnplaced(
                "widget_parse_failed",
                "A saved widget could not be loaded",
                failure.message.orEmpty(),
                cell,
                typeHint,
                providerId,
            )
        }
        if (!DikcizGridLayoutEngine.isWithinBounds(nativeGrid, parsed.cell)) {
            return unplaced(
                "widget_cell_out_of_bounds",
                "A saved widget does not fit the grid",
                "widget $widgetId cell leaves the native grid",
                typeHint,
                providerId,
            )
        }
        if (DikcizGridLayoutEngine.collides(parsed.cell, occupied)) {
            return unplaced(
                "widget_grid_overlap",
                "A saved widget overlaps another widget",
                "widget $widgetId cell overlaps another widget",
                typeHint,
                providerId,
            )
        }
        if (placedCount >= limits.maxWidgetsPerPage) {
            return unplaced(
                "limit_exceeded",
                "A saved widget is over the widget limit",
                "widget $widgetId exceeds maxWidgetsPerPage ${limits.maxWidgetsPerPage}",
                typeHint,
                providerId,
            )
        }
        if (parsed is HtmlHomeWidget && parsed.enabled &&
            enabledHtmlCount >= limits.maxHtmlWidgetsPerPage
        ) {
            return unplaced(
                "widget_html_count_exceeded",
                "A saved widget is over the HTML widget limit",
                "widget $widgetId exceeds maxHtmlWidgetsPerPage " +
                    limits.maxHtmlWidgetsPerPage,
                typeHint,
                providerId,
            )
        }
        return WidgetScreening(widgetJson, parsed, null, null, index)
    }

    private fun widgetTypeHint(widgetJson: JSONObject): String? =
        widgetJson.optString(TYPE_KEY)
            .takeIf { it.isNotEmpty() && it.length <= 32 }

    private fun preservedProviderId(widgetJson: JSONObject): Int? {
        if (widgetJson.optString(TYPE_KEY) != PROVIDER_WIDGET_TYPE) return null
        val value = widgetJson.opt(APP_WIDGET_ID_KEY) as? Number ?: return null
        return value.toInt().takeIf { it > MINIMUM_APP_WIDGET_ID }
    }

    private fun quarantinedPageRecord(
        pageId: String,
        index: Int,
        isDuplicateTwin: Boolean,
        errorCode: String,
        headline: String,
        detail: String,
    ): QuarantinedPage {
        val relativeDir = "$PAGES_DIRECTORY_NAME/$pageId"
        return QuarantinedPage(
            pageId = pageId,
            originalManifestIndex = index,
            isDuplicateTwin = isDuplicateTwin,
            rawRelativeDir = relativeDir,
            rawContentSha256 = directoryContentHash(pageDirectory(pageId)),
            errorCode = errorCode,
            plainHeadline = headline,
            technicalDetail = HomeConfigQuarantine.technicalDetail(detail),
        )
    }

    private fun quarantineHtmlBudgetExcess(
        configuration: HomeConfiguration,
    ): HomeConfiguration {
        var changed = false
        val pages = configuration.pages.map { page ->
            val widgets = page.widgets.map { widget ->
                if (widget !is HtmlHomeWidget || !widget.enabled) {
                    return@map widget
                }
                val context = DikcizWebWidgetContext.selfWidget(
                    configuration,
                    page,
                    widget,
                )
                val bytes = DikcizHtmlWidgetDocument.byteCount(widget, context)
                if (bytes <= configuration.limits.maxHtmlWidgetDocumentBytes) {
                    return@map widget
                }
                changed = true
                val index = page.widgets.indexOf(widget)
                QuarantinedHomeWidget(
                    id = widget.id,
                    cell = widget.cell,
                    originalManifestIndex = index,
                    widgetTypeHint = HTML_WIDGET_TYPE,
                    preservedProviderAppWidgetId = null,
                    rawRelativePath = "$PAGES_DIRECTORY_NAME/${page.id}/" +
                        "$WIDGETS_DIRECTORY_NAME/${widget.id}.$JSON_FILE_EXTENSION",
                    rawStateRelativeDir = "$PAGES_DIRECTORY_NAME/${page.id}/" +
                        "$WIDGETS_DIRECTORY_NAME/${widget.id}",
                    rawContentSha256 = rawContentHash(
                        File(
                            widgetDirectory(page.id),
                            "${widget.id}.$JSON_FILE_EXTENSION",
                        ),
                        File(widgetDirectory(page.id), widget.id),
                    ),
                    errorCode = "widget_budget_exceeded",
                    plainHeadline = "A saved widget is too large to load",
                    technicalDetail = HomeConfigQuarantine.technicalDetail(
                        "widget ${widget.id} exceeds the HTML widget " +
                            "document byte limit",
                    ),
                )
            }
            page.copy(widgets = widgets)
        }
        return if (changed) configuration.copy(pages = pages) else configuration
    }

    private fun quarantineInvalidProfiles(
        configuration: HomeConfiguration,
        root: JSONObject,
    ): HomeConfiguration {
        if (!configuration.profiles.materialized) return configuration
        val known = configuration.pages.map(HomePage::id).toSet() +
            configuration.quarantinedPages.map { it.pageId }.toSet()
        val missing = configuration.profiles.profiles
            .flatMap { it.pageIds }
            .filter { it !in known }
        if (missing.isEmpty()) return configuration
        val launcher = root.optJSONObject(LAUNCHER_NAMESPACE_KEY)
        val raw = launcher?.opt(DikcizProfilesCodec.PROFILES_KEY)
        val rawText = raw?.let { encodeRawNamespace(it) }.orEmpty()
        return configuration.copy(
            profiles = DikcizProfilesConfiguration(),
            quarantinedNamespaces = configuration.quarantinedNamespaces +
                QuarantinedNamespace(
                    parentScope = NamespaceParent.LAUNCHER,
                    key = DikcizProfilesCodec.PROFILES_KEY,
                    rawJsonText = rawText,
                    rawContentSha256 = sha256Hex(rawText),
                    fallbackValue = DikcizProfilesConfiguration(),
                    errorCode = "namespace_invalid",
                    plainHeadline = "A saved setting could not be loaded",
                    technicalDetail = HomeConfigQuarantine.technicalDetail(
                        "launcher.profiles references missing page(s): " +
                            missing.joinToString(),
                    ),
                ),
        )
    }

    /**
     * Screen the 8 optional namespaces (Decision 4): corrupt ones
     * fall back safely and are recorded; frecency fails closed
     * when hidden/archived cannot be extracted (RB1).
     */
    private fun screenNamespaces(
        launcher: JSONObject,
        home: JSONObject,
        expandedLauncher: JSONObject,
        expandedHome: JSONObject,
        quarantined: MutableList<QuarantinedNamespace>,
    ) {
        fun record(
            parent: NamespaceParent,
            key: String,
            raw: Any,
            fallback: Any?,
            failure: HomeConfigException,
        ) {
            val rawText = encodeRawNamespace(raw)
            quarantined += QuarantinedNamespace(
                parentScope = parent,
                key = key,
                rawJsonText = rawText,
                rawContentSha256 = sha256Hex(rawText),
                fallbackValue = fallback,
                errorCode = "namespace_invalid",
                plainHeadline = "A saved setting could not be loaded",
                technicalDetail = HomeConfigQuarantine.technicalDetail(
                    failure.message,
                ),
            )
        }
        fun launcherNamespace(
            key: String,
            fallback: Any?,
            parseAndValidate: () -> Unit,
            installFallback: () -> Unit,
        ) {
            if (!launcher.has(key)) return
            try {
                parseAndValidate()
            } catch (failure: HomeConfigException) {
                record(
                    NamespaceParent.LAUNCHER,
                    key,
                    launcher.get(key),
                    fallback,
                    failure,
                )
                installFallback()
            }
        }
        launcherNamespace(
            DikcizChromeCodec.CHROME_KEY,
            DikcizChromeConfiguration(),
            {
                DikcizChromeCodec.validate(
                    DikcizChromeCodec.parseOptional(launcher, LAUNCHER_NAMESPACE_KEY),
                    "$LAUNCHER_NAMESPACE_KEY.${DikcizChromeCodec.CHROME_KEY}",
                )
            },
            { expandedLauncher.remove(DikcizChromeCodec.CHROME_KEY) },
        )
        if (launcher.has(DikcizFrecencyCodec.FRECENCY_KEY)) {
            try {
                DikcizFrecencyCodec.validate(
                    DikcizFrecencyCodec.parseOptional(
                        launcher,
                        LAUNCHER_NAMESPACE_KEY,
                    ),
                    "$LAUNCHER_NAMESPACE_KEY.${DikcizFrecencyCodec.FRECENCY_KEY}",
                )
            } catch (failure: HomeConfigException) {
                val raw = launcher.get(DikcizFrecencyCodec.FRECENCY_KEY)
                val fallback = (raw as? JSONObject)?.let {
                    DikcizFrecencyCodec.extractPrivacyPreservingFallback(it)
                } ?: throw HomeConfigException(
                    "launcher.frecency hidden/archived could not be " +
                        "preserved; refusing to unhide apps",
                    failure,
                )
                record(
                    NamespaceParent.LAUNCHER,
                    DikcizFrecencyCodec.FRECENCY_KEY,
                    raw,
                    fallback,
                    failure,
                )
                expandedLauncher.put(
                    DikcizFrecencyCodec.FRECENCY_KEY,
                    with(DikcizFrecencyCodec) { fallback.toJson() },
                )
            }
        }
        launcherNamespace(
            DikcizGesturesCodec.GESTURES_KEY,
            DikcizGesturesConfiguration(),
            {
                DikcizGesturesCodec.validate(
                    DikcizGesturesCodec.parseOptional(
                        launcher,
                        LAUNCHER_NAMESPACE_KEY,
                    ),
                    "$LAUNCHER_NAMESPACE_KEY.${DikcizGesturesCodec.GESTURES_KEY}",
                )
            },
            { expandedLauncher.remove(DikcizGesturesCodec.GESTURES_KEY) },
        )
        launcherNamespace(
            DikcizSearchProvidersCodec.SEARCH_PROVIDERS_KEY,
            DikcizSearchProvidersConfiguration(),
            {
                DikcizSearchProvidersCodec.validate(
                    DikcizSearchProvidersCodec.parseOptional(
                        launcher,
                        LAUNCHER_NAMESPACE_KEY,
                    ),
                    "$LAUNCHER_NAMESPACE_KEY." +
                        DikcizSearchProvidersCodec.SEARCH_PROVIDERS_KEY,
                )
            },
            {
                expandedLauncher.remove(
                    DikcizSearchProvidersCodec.SEARCH_PROVIDERS_KEY,
                )
            },
        )
        launcherNamespace(
            DikcizProfilesCodec.PROFILES_KEY,
            DikcizProfilesConfiguration(),
            {
                DikcizProfilesCodec.validate(
                    DikcizProfilesCodec.parseOptional(
                        launcher,
                        LAUNCHER_NAMESPACE_KEY,
                    ),
                    "$LAUNCHER_NAMESPACE_KEY.${DikcizProfilesCodec.PROFILES_KEY}",
                )
            },
            { expandedLauncher.remove(DikcizProfilesCodec.PROFILES_KEY) },
        )
        launcherNamespace(
            DikcizCategoriesCodec.CATEGORIES_KEY,
            DikcizCategoriesConfiguration(),
            {
                DikcizCategoriesCodec.validate(
                    DikcizCategoriesCodec.parseOptional(
                        launcher,
                        LAUNCHER_NAMESPACE_KEY,
                    ),
                    "$LAUNCHER_NAMESPACE_KEY.${DikcizCategoriesCodec.CATEGORIES_KEY}",
                )
            },
            { expandedLauncher.remove(DikcizCategoriesCodec.CATEGORIES_KEY) },
        )
        launcherNamespace(
            DikcizAppearanceCodec.APPEARANCE_KEY,
            DikcizAppearanceConfiguration(),
            {
                DikcizAppearanceCodec.validate(
                    DikcizAppearanceCodec.parseOptional(
                        launcher,
                        LAUNCHER_NAMESPACE_KEY,
                    ),
                    "$LAUNCHER_NAMESPACE_KEY.${DikcizAppearanceCodec.APPEARANCE_KEY}",
                )
            },
            { expandedLauncher.remove(DikcizAppearanceCodec.APPEARANCE_KEY) },
        )
        launcherNamespace(
            DikcizAppNamesCodec.APP_NAMES_KEY,
            emptyMap<String, String>(),
            {
                DikcizAppNamesCodec.validate(
                    DikcizAppNamesCodec.parseOptional(
                        launcher,
                        LAUNCHER_NAMESPACE_KEY,
                    ),
                    LAUNCHER_NAMESPACE_KEY,
                )
            },
            { expandedLauncher.remove(DikcizAppNamesCodec.APP_NAMES_KEY) },
        )
        launcherNamespace(
            org.fossify.home.dikciz.drawer.DikcizDrawerCodec.DRAWER_KEY,
            org.fossify.home.dikciz.drawer.DikcizDrawerConfiguration(),
            {
                org.fossify.home.dikciz.drawer.DikcizDrawerCodec.validate(
                    org.fossify.home.dikciz.drawer.DikcizDrawerCodec.parseOptional(
                        launcher,
                        LAUNCHER_NAMESPACE_KEY,
                    ),
                    "$LAUNCHER_NAMESPACE_KEY." +
                        org.fossify.home.dikciz.drawer.DikcizDrawerCodec.DRAWER_KEY,
                )
            },
            {
                expandedLauncher.remove(
                    org.fossify.home.dikciz.drawer.DikcizDrawerCodec.DRAWER_KEY,
                )
            },
        )
        launcherNamespace(
            DikcizCategoryOrganizationCodec.CATEGORY_ORGANIZATION_KEY,
            DikcizCategoryOrganization(),
            {
                DikcizCategoryOrganizationCodec.validate(
                    DikcizCategoryOrganizationCodec.parseOptional(
                        launcher,
                        LAUNCHER_NAMESPACE_KEY,
                    ),
                    "$LAUNCHER_NAMESPACE_KEY." +
                        DikcizCategoryOrganizationCodec.CATEGORY_ORGANIZATION_KEY,
                )
            },
            {
                expandedLauncher.remove(
                    DikcizCategoryOrganizationCodec.CATEGORY_ORGANIZATION_KEY,
                )
            },
        )
        launcherNamespace(
            DikcizDrawerOrganizationCodec.DRAWER_ORGANIZATION_KEY,
            DikcizDrawerOrganization(),
            {
                DikcizDrawerOrganizationCodec.validate(
                    DikcizDrawerOrganizationCodec.parseOptional(
                        launcher,
                        LAUNCHER_NAMESPACE_KEY,
                    ),
                    "$LAUNCHER_NAMESPACE_KEY." +
                        DikcizDrawerOrganizationCodec.DRAWER_ORGANIZATION_KEY,
                )
            },
            {
                expandedLauncher.remove(
                    DikcizDrawerOrganizationCodec.DRAWER_ORGANIZATION_KEY,
                )
            },
        )
        launcherNamespace(
            org.fossify.home.dikciz.drawer.DikcizDrawerNavigationCodec.NAMESPACE_KEY,
            org.fossify.home.dikciz.drawer.DikcizDrawerNavigation(),
            {
                org.fossify.home.dikciz.drawer.DikcizDrawerNavigationCodec.validate(
                    org.fossify.home.dikciz.drawer.DikcizDrawerNavigationCodec.parseOptional(
                        launcher,
                        LAUNCHER_NAMESPACE_KEY,
                    ),
                    "$LAUNCHER_NAMESPACE_KEY." + org.fossify.home.dikciz.drawer.DikcizDrawerNavigationCodec.NAMESPACE_KEY,
                )
            },
            {
                expandedLauncher.remove(org.fossify.home.dikciz.drawer.DikcizDrawerNavigationCodec.NAMESPACE_KEY)
            },
        )
        launcherNamespace(
            DikcizEmbeddingStudentCodec.NAMESPACE_KEY,
            DikcizEmbeddingStudentSettings(),
            {
                DikcizEmbeddingStudentCodec.validate(
                    DikcizEmbeddingStudentCodec.parseOptional(
                        launcher,
                        LAUNCHER_NAMESPACE_KEY,
                    ),
                    "$LAUNCHER_NAMESPACE_KEY." +
                        DikcizEmbeddingStudentCodec.NAMESPACE_KEY,
                )
            },
            {
                expandedLauncher.remove(
                    DikcizEmbeddingStudentCodec.NAMESPACE_KEY,
                )
            },
        )
        launcherNamespace(
            DikcizKnownAppsCodec.NAMESPACE_KEY,
            DikcizKnownAppsSettings(),
            {
                DikcizKnownAppsCodec.validate(
                    DikcizKnownAppsCodec.parseOptional(
                        launcher,
                        LAUNCHER_NAMESPACE_KEY,
                    ),
                    "$LAUNCHER_NAMESPACE_KEY." +
                        DikcizKnownAppsCodec.NAMESPACE_KEY,
                )
            },
            {
                expandedLauncher.remove(
                    DikcizKnownAppsCodec.NAMESPACE_KEY,
                )
            },
        )
        if (home.has(DikcizLauncherBackgroundCodec.BACKGROUND_KEY)) {
            try {
                DikcizLauncherBackgroundCodec.parseOptional(
                    home,
                    "$LAUNCHER_NAMESPACE_KEY.$HOME_NAMESPACE_KEY",
                )?.let { background ->
                    DikcizLauncherBackgroundCodec.validate(
                        background,
                        "$LAUNCHER_NAMESPACE_KEY.$HOME_NAMESPACE_KEY." +
                            DikcizLauncherBackgroundCodec.BACKGROUND_KEY,
                    )
                }
            } catch (failure: HomeConfigException) {
                record(
                    NamespaceParent.HOME,
                    DikcizLauncherBackgroundCodec.BACKGROUND_KEY,
                    home.get(DikcizLauncherBackgroundCodec.BACKGROUND_KEY),
                    null,
                    failure,
                )
                expandedHome.remove(DikcizLauncherBackgroundCodec.BACKGROUND_KEY)
            }
        }
        if (home.has(DikcizStyleCodec.STYLE_DEFAULTS_KEY)) {
            try {
                val defaults = DikcizStyleCodec.parseOptionalStyleDefaults(
                    home,
                    "$LAUNCHER_NAMESPACE_KEY.$HOME_NAMESPACE_KEY",
                )
                DikcizStyleCodec.validate(
                    defaults.widget,
                    "$LAUNCHER_NAMESPACE_KEY.$HOME_NAMESPACE_KEY." +
                        "${DikcizStyleCodec.STYLE_DEFAULTS_KEY}.widget",
                )
            } catch (failure: HomeConfigException) {
                record(
                    NamespaceParent.HOME,
                    DikcizStyleCodec.STYLE_DEFAULTS_KEY,
                    home.get(DikcizStyleCodec.STYLE_DEFAULTS_KEY),
                    DikcizStyleDefaults(),
                    failure,
                )
                expandedHome.remove(DikcizStyleCodec.STYLE_DEFAULTS_KEY)
            }
        }
    }

    /** Profiles with quarantined page ids filtered (clean doc only, RB2). */
    private fun filteredProfiles(
        configuration: HomeConfiguration,
    ): DikcizProfilesConfiguration {
        val quarantinedIds = configuration.quarantinedPages
            .map { it.pageId }
            .toSet()
        if (quarantinedIds.isEmpty() ||
            !configuration.profiles.materialized
        ) {
            return configuration.profiles
        }
        val healthyIds = configuration.pages.map(HomePage::id).toSet()
        val profiles = configuration.profiles.profiles.mapNotNull { profile ->
            val pageIds = profile.pageIds.filter { it !in quarantinedIds }
            if (pageIds.isEmpty()) {
                null
            } else {
                profile.copy(
                    pageIds = pageIds,
                    homePageId = profile.homePageId
                        .takeIf { it in pageIds } ?: pageIds.first(),
                    selectedPageId = profile.selectedPageId
                        .takeIf { it in pageIds } ?: pageIds.first(),
                )
            }
        }
        if (profiles.isEmpty()) return DikcizProfilesConfiguration()
        val active = configuration.profiles.activeProfileId
            ?.takeIf { id -> profiles.any { it.id == id } }
            ?: profiles.first().id
        return DikcizProfilesConfiguration(
            activeProfileId = active,
            profiles = profiles.filter { profile ->
                profile.pageIds.all { it in healthyIds }
            }.ifEmpty { profiles },
        )
    }

    /** Re-emit quarantined namespace raw JSON in the manifest only. */
    private fun applyQuarantinedNamespacesToManifest(
        root: JSONObject,
        configuration: HomeConfiguration,
    ) {
        if (configuration.quarantinedNamespaces.isEmpty()) return
        val launcher = root.optJSONObject(LAUNCHER_NAMESPACE_KEY) ?: return
        val home = launcher.optJSONObject(HOME_NAMESPACE_KEY)
        configuration.quarantinedNamespaces.forEach { namespace ->
            val raw = decodeRawNamespace(namespace.rawJsonText)
            when (namespace.parentScope) {
                NamespaceParent.LAUNCHER -> launcher.put(namespace.key, raw)
                NamespaceParent.HOME -> home?.put(namespace.key, raw)
            }
        }
    }

    private fun namespaceFieldValue(
        configuration: HomeConfiguration,
        namespace: QuarantinedNamespace,
    ): Any? = when (namespace.parentScope to namespace.key) {
        NamespaceParent.LAUNCHER to DikcizChromeCodec.CHROME_KEY ->
            configuration.chrome
        NamespaceParent.LAUNCHER to DikcizFrecencyCodec.FRECENCY_KEY ->
            configuration.frecency
        NamespaceParent.LAUNCHER to DikcizGesturesCodec.GESTURES_KEY ->
            configuration.gestures
        NamespaceParent.LAUNCHER to
            DikcizSearchProvidersCodec.SEARCH_PROVIDERS_KEY ->
            configuration.searchProviders
        NamespaceParent.LAUNCHER to DikcizProfilesCodec.PROFILES_KEY ->
            configuration.profiles
        NamespaceParent.LAUNCHER to DikcizCategoriesCodec.CATEGORIES_KEY ->
            configuration.categories
        NamespaceParent.LAUNCHER to DikcizAppearanceCodec.APPEARANCE_KEY ->
            configuration.appearance
        NamespaceParent.LAUNCHER to DikcizAppNamesCodec.APP_NAMES_KEY ->
            configuration.appNames
        NamespaceParent.LAUNCHER to
            org.fossify.home.dikciz.drawer.DikcizDrawerCodec.DRAWER_KEY ->
            configuration.drawer
        NamespaceParent.LAUNCHER to
            DikcizCategoryOrganizationCodec.CATEGORY_ORGANIZATION_KEY ->
            configuration.categoryOrganization
        NamespaceParent.LAUNCHER to
            DikcizDrawerOrganizationCodec.DRAWER_ORGANIZATION_KEY ->
            configuration.drawerOrganization
        NamespaceParent.LAUNCHER to org.fossify.home.dikciz.drawer.DikcizDrawerNavigationCodec.NAMESPACE_KEY ->
            configuration.drawerNavigation
        NamespaceParent.LAUNCHER to
            DikcizKnownAppsCodec.NAMESPACE_KEY ->
            configuration.knownApps
        NamespaceParent.LAUNCHER to
            DikcizEmbeddingStudentCodec.NAMESPACE_KEY ->
            configuration.embeddingStudent
        NamespaceParent.HOME to DikcizLauncherBackgroundCodec.BACKGROUND_KEY ->
            configuration.launcherBackground
        NamespaceParent.HOME to DikcizStyleCodec.STYLE_DEFAULTS_KEY ->
            configuration.styleDefaults
        else -> namespace.fallbackValue
    }

    internal fun requireQuarantineDiscardAuthority(
        undo: DikcizUndoContext,
        discardQuarantined: Boolean,
    ) {
        if (!undo.owner) {
            throw DikcizUndoException(
                "owner_required_to_discard_quarantine",
                "Only the owner may discard broken saved items",
            )
        }
        if (!discardQuarantined) {
            throw DikcizUndoException(
                "configuration_quarantined",
                "Broken saved items are set aside; explicit " +
                    "discardQuarantined=true is required to clear them",
            )
        }
    }

    private fun quarantineItemKey(item: QuarantineItem): String =
        "${item.kind}\u0000${item.pageId.orEmpty()}\u0000${item.id}"

    /**
     * Effect-based gate: returns the configuration to save, or
     * throws typed errors. Archives discarded raw data first.
     */
    private fun enforceQuarantineDiscardGate(
        configuration: HomeConfiguration,
        before: HomeConfiguration?,
        undo: DikcizUndoContext,
    ): HomeConfiguration {
        if (environment.isOverrideRoot || undo.skipJournalReason != null) {
            return configuration
        }
        var result = configuration
        val dirtyNamespaces = result.quarantinedNamespaces.filter { namespace ->
            namespaceFieldValue(result, namespace) != namespace.fallbackValue
        }
        val beforeItems = before?.quarantineReport?.items.orEmpty()
        val afterKeys = result.quarantineReport.items
            .map(::quarantineItemKey)
            .toSet()
        val discarded = beforeItems.filter {
            quarantineItemKey(it) !in afterKeys
        }
        if (dirtyNamespaces.isEmpty() && discarded.isEmpty()) return result
        if (dirtyNamespaces.isNotEmpty() && discarded.isEmpty() &&
            !undo.discardQuarantined
        ) {
            throw DikcizUndoException(
                "namespace_quarantined",
                "A broken saved setting (${dirtyNamespaces.first().key}) " +
                    "would be overwritten; reset it or pass " +
                    "discardQuarantined=true as the owner",
            )
        }
        requireQuarantineDiscardAuthority(undo, undo.discardQuarantined)
        if (before != null && discarded.isNotEmpty()) {
            archiveQuarantinedItems(before, discarded, "discard")
        }
        if (dirtyNamespaces.isNotEmpty()) {
            archiveQuarantinedNamespaces(dirtyNamespaces, "namespace-overwrite")
            result = result.copy(
                quarantinedNamespaces = result.quarantinedNamespaces
                    .filter { it !in dirtyNamespaces },
            )
        }
        return result
    }

    /** RB6 pre-write freshness check against external fixes. */
    internal fun requireQuarantineFresh(configuration: HomeConfiguration) {
        if (configuration.quarantineReport.isEmpty) return
        fun changed(what: String): Nothing = throw DikcizUndoException(
            "external_config_changed",
            "$what changed on disk since it was loaded; reload before saving",
        )
        configuration.pages.forEach { page ->
            page.widgets.filterIsInstance<QuarantinedHomeWidget>()
                .forEach { widget ->
                    val current = rawContentHash(
                        File(configurationDirectory, widget.rawRelativePath),
                        widget.rawStateRelativeDir?.let {
                            File(configurationDirectory, it)
                        },
                    )
                    if (current != widget.rawContentSha256) {
                        changed(widget.rawRelativePath)
                    }
                }
            page.quarantinedUnplacedWidgets.forEach { widget ->
                val current = rawContentHash(
                    File(configurationDirectory, widget.rawRelativePath),
                    widget.rawStateRelativeDir?.let {
                        File(configurationDirectory, it)
                    },
                )
                if (current != widget.rawContentSha256) {
                    changed(widget.rawRelativePath)
                }
            }
        }
        configuration.quarantinedPages.forEach { page ->
            val current = directoryContentHash(
                File(configurationDirectory, page.rawRelativeDir),
            )
            if (current != page.rawContentSha256) {
                changed(page.rawRelativeDir)
            }
        }
        if (configuration.quarantinedNamespaces.isNotEmpty()) {
            val root = runCatching {
                readJsonDocument(configurationFile, CONFIGURATION_FILE_NAME)
            }.getOrNull() ?: changed(CONFIGURATION_FILE_NAME)
            val launcher = root.optJSONObject(LAUNCHER_NAMESPACE_KEY)
            val home = launcher?.optJSONObject(HOME_NAMESPACE_KEY)
            configuration.quarantinedNamespaces.forEach { namespace ->
                val parent = when (namespace.parentScope) {
                    NamespaceParent.LAUNCHER -> launcher
                    NamespaceParent.HOME -> home
                }
                val current = parent?.opt(namespace.key)
                    ?: changed("launcher.${namespace.key}")
                if (sha256Hex(encodeRawNamespace(current)) !=
                    namespace.rawContentSha256
                ) {
                    changed("launcher.${namespace.key}")
                }
            }
        }
    }

    internal fun archiveQuarantined(
        configuration: HomeConfiguration,
        reason: String,
    ): File? = archiveQuarantinedItems(
        configuration,
        configuration.quarantineReport.items,
        reason,
    )

    private fun archiveQuarantinedItems(
        configuration: HomeConfiguration,
        items: List<QuarantineItem>,
        reason: String,
    ): File? {
        if (items.isEmpty()) return null
        val entries = items.map { item ->
            when (item.kind) {
                "namespace" -> {
                    val namespace = configuration.quarantinedNamespaces
                        .firstOrNull { it.key == item.id }
                    DikcizQuarantineArchive.Entry(
                        relativePath = "namespaces/${item.id}.json",
                        source = null,
                        rawText = namespace?.let {
                            rawNamespaceArchiveText(it.rawJsonText)
                        },
                        errorCode = item.errorCode,
                    )
                }
                "page" -> DikcizQuarantineArchive.Entry(
                    relativePath = item.rawRelativePath.orEmpty(),
                    source = item.rawRelativePath?.let {
                        File(configurationDirectory, it)
                    },
                    errorCode = item.errorCode,
                )
                else -> DikcizQuarantineArchive.Entry(
                    relativePath = item.rawRelativePath.orEmpty(),
                    source = item.rawRelativePath?.let {
                        File(configurationDirectory, it)
                    },
                    errorCode = item.errorCode,
                )
            }
        }.toMutableList()
        // Include HTML state dirs alongside widget files.
        configuration.pages.forEach { page ->
            page.widgets.filterIsInstance<QuarantinedHomeWidget>()
                .filter { widget ->
                    items.any { it.kind == "widget" && it.id == widget.id }
                }
                .forEach { widget ->
                    widget.rawStateRelativeDir?.let { relative ->
                        entries += DikcizQuarantineArchive.Entry(
                            relativePath = relative,
                            source = File(configurationDirectory, relative),
                            errorCode = widget.errorCode,
                        )
                    }
                }
            page.quarantinedUnplacedWidgets
                .filter { widget ->
                    items.any {
                        it.kind == "unplacedWidget" && it.id == widget.id
                    }
                }
                .forEach { widget ->
                    widget.rawStateRelativeDir?.let { relative ->
                        entries += DikcizQuarantineArchive.Entry(
                            relativePath = relative,
                            source = File(configurationDirectory, relative),
                            errorCode = widget.errorCode,
                        )
                    }
                }
        }
        return DikcizQuarantineArchive.archive(
            environment.appPrivateFilesDir,
            reason,
            entries,
        )
    }

    /**
     * Lossless raw namespace encoding (review B2): wrap the value
     * in a 1-element array so string/number/boolean/null raw values
     * round-trip exactly instead of being re-parsed unquoted.
     */
    private fun encodeRawNamespace(raw: Any): String =
        JSONArray().put(raw).toString()

    private fun decodeRawNamespace(rawJsonText: String): Any =
        runCatching { JSONArray(rawJsonText).get(0) }
            .getOrDefault(rawJsonText)

    private fun rawNamespaceArchiveText(rawJsonText: String): String =
        when (val raw = decodeRawNamespace(rawJsonText)) {
            is String -> JSONObject.quote(raw)
            else -> raw.toString()
        }

    private fun archiveQuarantinedNamespaces(
        namespaces: List<QuarantinedNamespace>,
        reason: String,
    ): File? = DikcizQuarantineArchive.archive(
        environment.appPrivateFilesDir,
        reason,
        namespaces.map { namespace ->
            DikcizQuarantineArchive.Entry(
                relativePath = "namespaces/${namespace.key}.json",
                source = null,
                rawText = rawNamespaceArchiveText(namespace.rawJsonText),
                errorCode = namespace.errorCode,
            )
        },
    )

    /** Delete raw files for discarded items, honouring twin safety. */
    internal fun deleteQuarantinedRaw(
        before: HomeConfiguration,
        after: HomeConfiguration,
    ) {
        val afterKeys = after.quarantineReport.items
            .map(::quarantineItemKey)
            .toSet()
        // Review B1: never delete a path the after-model holds
        // healthy (configReplace/keepLastGood repairing the same
        // id writes the healthy file before this runs).
        val healthyPaths = buildSet {
            after.pages.forEach { page ->
                add("$PAGES_DIRECTORY_NAME/${page.id}")
                page.widgets.forEach { widget ->
                    add(
                        "$PAGES_DIRECTORY_NAME/${page.id}/" +
                            "$WIDGETS_DIRECTORY_NAME/${widget.id}.json",
                    )
                    add(
                        "$PAGES_DIRECTORY_NAME/${page.id}/" +
                            "$WIDGETS_DIRECTORY_NAME/${widget.id}",
                    )
                }
            }
        }
        before.pages.forEach { page ->
            page.widgets.filterIsInstance<QuarantinedHomeWidget>()
                .forEach { widget ->
                    val key = "widget\u0000${page.id}\u0000${widget.id}"
                    if (key !in afterKeys &&
                        widget.rawRelativePath !in healthyPaths
                    ) {
                        File(configurationDirectory, widget.rawRelativePath)
                            .delete()
                        widget.rawStateRelativeDir?.let {
                            deleteTree(File(configurationDirectory, it))
                        }
                    }
                }
            page.quarantinedUnplacedWidgets.forEach { widget ->
                val key = "unplacedWidget\u0000${page.id}\u0000${widget.id}"
                if (key !in afterKeys && !widget.isDuplicateTwin &&
                    widget.rawRelativePath !in healthyPaths
                ) {
                    File(configurationDirectory, widget.rawRelativePath)
                        .delete()
                    widget.rawStateRelativeDir?.let {
                        deleteTree(File(configurationDirectory, it))
                    }
                }
            }
        }
        before.quarantinedPages.forEach { page ->
            val key = "page\u0000\u0000${page.pageId}"
            if (key !in afterKeys && !page.isDuplicateTwin &&
                page.rawRelativeDir !in healthyPaths
            ) {
                deleteTree(File(configurationDirectory, page.rawRelativeDir))
            }
        }
    }

    private fun deleteTree(file: File) {
        if (file.isDirectory) {
            file.listFiles().orEmpty().forEach(::deleteTree)
        }
        file.delete()
    }

    // --- Explicit removal APIs (RB4/RB8) ---

    fun removeQuarantinedWidget(
        pageId: String,
        widgetId: String,
        undo: DikcizUndoContext,
    ): HomeConfiguration = withConfigurationLock {
        requireQuarantineDiscardAuthority(undo, discardQuarantined = true)
        val current = loadOrCreate()
        requireQuarantineFresh(current)
        val page = current.pages.firstOrNull { it.id == pageId }
            ?: throw HomeConfigException("page $pageId does not exist")
        if (page.widgets.none {
                it is QuarantinedHomeWidget && it.id == widgetId
            }
        ) {
            throw HomeConfigException(
                "item_quarantined: widget $widgetId is not quarantined",
            )
        }
        val next = current.copy(
            pages = current.pages.map { candidate ->
                if (candidate.id == pageId) {
                    candidate.copy(
                        widgets = candidate.widgets.filterNot {
                            it is QuarantinedHomeWidget && it.id == widgetId
                        },
                    )
                } else {
                    candidate
                }
            },
        )
        save(
            next,
            undo.copy(discardQuarantined = true),
            knownBefore = current,
        )
        deleteQuarantinedRaw(current, next)
        loadOrCreate()
    }

    fun removeQuarantinedUnplacedWidget(
        pageId: String,
        widgetId: String,
        undo: DikcizUndoContext,
    ): HomeConfiguration = withConfigurationLock {
        requireQuarantineDiscardAuthority(undo, discardQuarantined = true)
        val current = loadOrCreate()
        requireQuarantineFresh(current)
        val page = current.pages.firstOrNull { it.id == pageId }
            ?: throw HomeConfigException("page $pageId does not exist")
        val target = page.quarantinedUnplacedWidgets
            .firstOrNull { it.id == widgetId }
            ?: throw HomeConfigException(
                "item_quarantined: widget $widgetId is not quarantined",
            )
        // Twin safety: snapshot shared files so prune during save
        // can never delete the healthy twin's file/state (RB4).
        val twinSnapshot = if (target.isDuplicateTwin) {
            snapshotFiles(
                listOf(
                    File(configurationDirectory, target.rawRelativePath),
                ) + listOfNotNull(
                    target.rawStateRelativeDir?.let {
                        File(configurationDirectory, it)
                    },
                ).flatMap { dir ->
                    dir.walkTopDown().filter { it.isFile }.toList()
                },
            )
        } else {
            emptyMap()
        }
        val next = current.copy(
            pages = current.pages.map { candidate ->
                if (candidate.id == pageId) {
                    candidate.copy(
                        quarantinedUnplacedWidgets =
                            candidate.quarantinedUnplacedWidgets
                                .filterNot { it.id == widgetId },
                    )
                } else {
                    candidate
                }
            },
        )
        save(
            next,
            undo.copy(discardQuarantined = true),
            knownBefore = current,
        )
        restoreFiles(twinSnapshot)
        if (!target.isDuplicateTwin) {
            deleteQuarantinedRaw(current, next)
        }
        loadOrCreate()
    }

    fun removeQuarantinedPage(
        pageId: String,
        undo: DikcizUndoContext,
    ): HomeConfiguration = withConfigurationLock {
        requireQuarantineDiscardAuthority(undo, discardQuarantined = true)
        val current = loadOrCreate()
        requireQuarantineFresh(current)
        val target = current.quarantinedPages
            .firstOrNull { it.pageId == pageId }
            ?: throw HomeConfigException(
                "item_quarantined: page $pageId is not quarantined",
            )
        // Review B3: twin removal drops only the duplicate
        // manifest entry; the healthy twin keeps its profile
        // membership and selection originals.
        val next = if (target.isDuplicateTwin) {
            current.copy(
                quarantinedPages = current.quarantinedPages
                    .filterNot { it.pageId == pageId },
            )
        } else {
            current.copy(
                quarantinedPages = current.quarantinedPages
                    .filterNot { it.pageId == pageId },
                profiles = DikcizProfiles.withPageRemoved(
                    current.copy(
                        pages = current.pages,
                    ),
                    pageId,
                ).profiles,
                quarantinedSelectionState =
                    current.quarantinedSelectionState?.let { state ->
                        state.copy(
                            originalSelectedPageId =
                                state.originalSelectedPageId
                                    ?.takeIf { it != pageId },
                            originalHomePageId = state.originalHomePageId
                                ?.takeIf { it != pageId },
                        )
                    },
            )
        }
        save(
            next,
            undo.copy(discardQuarantined = true),
            knownBefore = current,
        )
        if (!target.isDuplicateTwin) {
            deleteQuarantinedRaw(current, next)
        }
        loadOrCreate()
    }

    fun resetQuarantinedNamespace(
        key: String,
        undo: DikcizUndoContext,
    ): HomeConfiguration = withConfigurationLock {
        requireQuarantineDiscardAuthority(undo, discardQuarantined = true)
        val current = loadOrCreate()
        requireQuarantineFresh(current)
        val target = current.quarantinedNamespaces
            .firstOrNull { it.key == key }
            ?: throw HomeConfigException(
                "namespace_quarantined: $key is not quarantined",
            )
        // Save gate archives the discarded namespace once (NB4).
        val next = current.copy(
            quarantinedNamespaces = current.quarantinedNamespaces
                .filterNot { it.key == key },
        )
        save(
            next,
            undo.copy(discardQuarantined = true),
            knownBefore = current,
        )
        loadOrCreate()
    }

    private fun snapshotFiles(files: List<File>): Map<File, ByteArray> =
        files.filter { it.isFile && it.length() <= MAXIMUM_CONFIGURATION_DOCUMENT_BYTES }
            .associateWith { it.readBytes() }

    private fun restoreFiles(snapshot: Map<File, ByteArray>) {
        snapshot.forEach { (file, bytes) ->
            if (!file.isFile || !file.readBytes().contentEquals(bytes)) {
                file.parentFile?.mkdirs()
                DikcizAtomicFiles.write(file, bytes)
            }
        }
    }

    private fun snapshotRawManifests(): Map<File, ByteArray> {
        val files = mutableListOf(configurationFile)
        pagesDirectory.listFiles().orEmpty()
            .filter { it.isDirectory }
            .forEach { files += File(it, PAGE_FILE_NAME) }
        return snapshotFiles(files)
    }

    private fun restoreRawManifests(snapshot: Map<File, ByteArray>) {
        restoreFiles(snapshot)
    }

    // --- Capped raw hashing (RNB2) ---

    private fun sha256Hex(text: String): String =
        DikcizCanonicalJson.sha256Hex(
            text.toByteArray(StandardCharsets.UTF_8),
        )

    private fun cappedFileBytes(file: File): ByteArray {
        if (!file.isFile) return ByteArray(0)
        return file.inputStream().use { stream ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (out.size() < MAXIMUM_CONFIGURATION_DOCUMENT_BYTES) {
                val read = stream.read(
                    buffer,
                    0,
                    minOf(
                        buffer.size,
                        MAXIMUM_CONFIGURATION_DOCUMENT_BYTES - out.size(),
                    ),
                )
                if (read < 0) break
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }
    }

    private fun rawContentHash(file: File, stateDir: File?): String {
        val parts = mutableListOf<String>()
        parts += if (file.isFile) {
            "file:${file.length()}:" +
                DikcizCanonicalJson.sha256Hex(cappedFileBytes(file))
        } else {
            "missing:${file.name}"
        }
        if (stateDir != null && stateDir.isDirectory) {
            parts += directoryHashParts(stateDir)
        }
        return sha256Hex(parts.joinToString("\n"))
    }

    private fun directoryContentHash(directory: File): String {
        if (!directory.isDirectory) return sha256Hex("missing:${directory.name}")
        return sha256Hex(directoryHashParts(directory).joinToString("\n"))
    }

    private fun directoryHashParts(directory: File): List<String> {
        val cap = 32L * 1024 * 1024
        var total = 0L
        val parts = mutableListOf<String>()
        val files = directory.walkTopDown()
            .filter { it.isFile }
            .sortedBy { it.relativeTo(directory).path }
            .toList()
        for (file in files) {
            if (total > cap) {
                parts += "truncated:$total"
                break
            }
            total += file.length()
            parts += "${file.relativeTo(directory).path}:${file.length()}:" +
                DikcizCanonicalJson.sha256Hex(cappedFileBytes(file))
        }
        return parts
    }

    companion object {
        private val CONFIGURATION_LOCK = Any()

        // Process-wide storage-directory resolution, keyed by
        // storage root (tests override the root). Guarded by
        // CONFIGURATION_LOCK; see resolveConfigurationDirectoryName.
        private val resolvedDirectoryNames = mutableMapOf<String, String>()

        // True when both /sdcard/Frecency and /sdcard/Dikciz exist:
        // Frecency is used, the legacy tree is left untouched for the
        // owner to reconcile. Surfaced in automation status.
        @Volatile
        var storageDirectoryConflict: Boolean = false
            private set

        const val CONFIGURATION_DIRECTORY_NAME = "Frecency"
        const val LEGACY_CONFIGURATION_DIRECTORY_NAME = "Dikciz"
        const val STARTER_IDENTITY_FILE_NAME = ".bundled-starter"
        const val CONFIGURATION_FILE_NAME = "config.json"
        const val LAST_GOOD_SNAPSHOT_FILE_NAME = "last-good-snapshot.json"
        private const val LAST_GOOD_VERSION = 1
        private const val LAST_GOOD_VERSION_KEY = "version"
        private const val LAST_GOOD_SHA256_KEY = "sha256"
        private const val LAST_GOOD_DOCUMENT_KEY = "document"
        const val LOGS_DIRECTORY_NAME = "logs"
        const val THEMES_DIRECTORY_NAME = "themes"
        const val WIDGET_LIBRARY_DIRECTORY_NAME = "widget-library"

        private const val APP_WIDGET_TYPE = "app"
        private const val APP_GROUP_WIDGET_TYPE = "appGroup"
        private const val APP_WIDGET_ID_KEY = "appWidgetId"
        private const val AUTOMATION_ALARM_INTERVAL_MILLISECONDS_KEY = "alarmIntervalMilliseconds"
        private const val AUTOMATION_COALESCING_KEY = "coalescingKey"
        private const val AUTOMATION_EVENT_KEY = "event"
        private const val AUTOMATION_HEALTH_REFRESH_INTERVAL_MILLISECONDS_KEY =
            "healthRefreshIntervalMilliseconds"
        private const val AUTOMATION_LOCATION_PRECISION_KEY = "locationPrecision"
        private const val AUTOMATION_MINIMUM_INTERVAL_MILLISECONDS_KEY = "minimumIntervalMilliseconds"
        private const val AUTOMATION_NAMESPACE_KEY = "automation"
        private const val AUTOMATION_PACKAGES_KEY = "packages"
        private const val AUTOMATION_SAMPLING_PERIOD_MICROSECONDS_KEY = "samplingPeriodMicroseconds"
        private const val AUTOMATION_SENSOR_TYPES_KEY = "sensorTypes"
        private const val BUNDLED_CONFIGURATION_FILE_NAME = "config.json"
        private const val MAXIMUM_STARTER_IDENTITY_BYTES = 4_096L
        private const val STARTER_DIGEST_KEY = "bundledStarterDigest"
        private const val STARTER_PRISTINE_KEY = "isPristine"
        private const val COMPONENT_KEY = "component"
        private const val COMPONENTS_KEY = "components"
        private const val AUTO_SORT_KEY = "autoSort"
        private const val CSS_KEY = "css"
        private const val CELL_INDEX_LIMIT_OFFSET = 1
        private const val CURRENT_CONFIGURATION_VERSION = 4
        private const val MINIMUM_CELL_INDEX = 0
        private const val DISPLAY_STYLE_KEY = "displayStyle"
        private const val SHORTCUT_ID_KEY = "shortcutId"
        private const val ENABLED_KEY = "enabled"
        private const val HTML_HEIGHT_MODE_KEY = "heightMode"
        private const val SHOW_TITLE_KEY = "showTitle"
        const val HTML_EVENT_SUBSCRIPTIONS_KEY = "eventSubscriptions"
        const val WIDGET_SOURCE_KEY = "source"
        private const val HTML_KEY = "html"
        private const val HTML_WIDGET_TYPE = "html"
        private const val HARD_MAXIMUM_COMPONENT_CHARACTERS = 8_192
        const val MAXIMUM_CONFIGURATION_DOCUMENT_BYTES = 8_388_608
        // Load-time system migrations exempt from the last-good
        // read-only gate (see requireLastGoodWritable).
        private val LAST_GOOD_EXEMPT_SYSTEM_COMMANDS = setOf(
            "htmlWidgetStateMigration",
            "bundledWidgetRefresh",
        )
        const val MAXIMUM_AUTOMATION_SUBSCRIPTIONS = 128
        private const val HARD_MAXIMUM_IDENTIFIER_CHARACTERS = 256
        private const val HARD_MAXIMUM_PAGE_COUNT = 256
        private const val HARD_MAXIMUM_TEXT_CHARACTERS = 1_000_000
        const val HARD_MAXIMUM_TITLE_CHARACTERS = 8_192
        private const val HARD_MAXIMUM_WIDGET_COUNT = 1_024
        private const val HOME_NAMESPACE_KEY = "home"
        private const val HOME_PAGE_ID_KEY = "homePageId"
        private const val ID_KEY = "id"
        private const val JSON_INDENTATION_SPACES = 2
        private const val LAUNCHER_NAMESPACE_KEY = "launcher"
        private const val LIMITS_NAMESPACE_KEY = "limits"
        private const val LOGGING_NAMESPACE_KEY = "logging"
        private const val LOG_LEVEL_KEY = "level"
        private const val LOG_MAXIMUM_TOTAL_BYTES_KEY = "maxTotalBytes"
        private const val LOG_NOTIFY_ON_SCRIPT_ERROR_KEY = "notifyOnScriptError"
        private const val LOG_RETENTION_DAYS_KEY = "retentionDays"
        private const val LOG_SCRIPT_ERROR_NOTIFICATION_MINIMUM_INTERVAL_MILLISECONDS_KEY =
            "scriptErrorNotificationMinimumIntervalMilliseconds"
        private const val MAX_COMPONENT_CHARACTERS_KEY = "maxComponentCharacters"
        private const val MAX_CONFIG_BYTES_KEY = "maxConfigBytes"
        private const val MAX_HTML_WIDGET_DOCUMENT_BYTES_KEY = "maxHtmlWidgetDocumentBytes"
        private const val MAX_HTML_WIDGETS_PER_PAGE_KEY = "maxHtmlWidgetsPerPage"
        private const val MAX_IDENTIFIER_CHARACTERS_KEY = "maxIdentifierCharacters"
        private const val MAX_PAGES_KEY = "maxPages"
        private const val MAX_TEXT_CHARACTERS_KEY = "maxTextCharacters"
        private const val MAX_TITLE_CHARACTERS_KEY = "maxTitleCharacters"
        private const val MAX_WIDGETS_PER_PAGE_KEY = "maxWidgetsPerPage"
        private const val MAXIMUM_LOG_LEVEL_LENGTH = 16
        private const val MAXIMUM_APP_WIDGET_DISPLAY_STYLE_LENGTH = 24
        private const val MAXIMUM_STATE_BYTES = 65_536
        private const val MAXIMUM_STATE_DEPTH = 8
        private const val MAXIMUM_STATE_ENTRIES = 128
        private const val MAXIMUM_TYPE_LENGTH = 16
        private const val MAXIMUM_AUTOMATION_ALARM_INTERVAL_MILLISECONDS = 86_400_000L
        private const val MAXIMUM_AUTOMATION_INTERVAL_MILLISECONDS = 86_400_000L
        private const val MAXIMUM_AUTOMATION_PACKAGE_NAME_CHARACTERS = 255
        private const val MAXIMUM_AUTOMATION_PACKAGES = 64
        private val REMOVED_AUTOMATION_EVENT_NAMES = setOf(
            "bluetoothState", "sensor", "sensorTrigger", "healthDailySteps",
            "location", "phoneState", "smsReceived", "mediaSession",
            "clipboardChanged", "deviceAdminState", "contextModeChanged",
            // Script-runtime events removed in 0.97.0.
            "manual", "widgetChanged",
        )
        private const val MINIMUM_COMPONENT_CHARACTERS = 1
        // 0 is the disconnected state after a cross-device
        // restore: the widget renders a "Tap to reconnect"
        // tile until the owner rebinds it (P3b, WINDOW §2.5).
        private const val MINIMUM_APP_WIDGET_ID = 0
        private const val MINIMUM_AUTOMATION_ALARM_INTERVAL_MILLISECONDS = 60_000L
        private const val MINIMUM_AUTOMATION_INTERVAL_MILLISECONDS = 0L
        private const val MINIMUM_CONFIG_BYTES = 1_024
        private const val MINIMUM_IDENTIFIER_CHARACTERS = 1
        private const val MINIMUM_PAGE_COUNT = 1
        private const val MINIMUM_LOG_MAXIMUM_TOTAL_BYTES = 65_536
        private const val MINIMUM_LOG_RETENTION_DAYS = 1
        private const val MINIMUM_TEXT_CHARACTERS = 0
        private const val MINIMUM_TITLE_CHARACTERS = 1
        private const val MINIMUM_WIDGET_COUNT = 0
        private const val MAXIMUM_WRITE_FAILURE_DETAIL_CHARACTERS = 512
        private const val JSON_FILE_EXTENSION = "json"
        private const val JAVASCRIPT_KEY = "javascript"
        private const val NUL_CHARACTER = '\u0000'
        private const val PAGE_FILE_NAME = "page.json"
        private const val PAGES_KEY = "pages"
        private const val PAGES_DIRECTORY_NAME = "pages"
        private const val POSITION_KEY = "position"
        private const val CELL_KEY = "cell"
        private const val CELL_COLUMN_KEY = "column"
        private const val CELL_COLUMN_SPAN_KEY = "columnSpan"
        private const val CELL_ROW_KEY = "row"
        private const val CELL_ROW_SPAN_KEY = "rowSpan"
        private const val GRID_COLUMNS_KEY = "columns"
        private const val GRID_GAP_DP_KEY = "gapDp"
        private const val GRID_OUTER_PADDING_DP_KEY = "outerPaddingDp"
        private const val GRID_ROWS_KEY = "rows"
        private const val NATIVE_GRID_KEY = "nativeGrid"
        private const val PAGE_COLUMN_KEY = "column"
        private const val PAGE_POSITION_MINIMUM_INDEX = 0
        private const val PAGE_ROW_KEY = "row"
        private const val SELECTED_PAGE_ID_KEY = "selectedPageId"
        private const val SELECTED_PAGE_ID_MISSING_MESSAGE = "selectedPageId does not identify a page"
        private const val SELECTED_THEME_ID_KEY = "selectedThemeId"
        private const val SCRIPTS_NAMESPACE_KEY = "scripts"
        private const val STATE_KEY = "state"
        private const val ITEM_STATES_KEY = DikcizHtmlWidgetStateStore.ITEM_STATES_FIELD
        private const val TITLE_KEY = "title"
        private const val TYPE_KEY = "type"
        private const val PROVIDER_KEY = "provider"
        private const val PROVIDER_WIDGET_TYPE = "provider"
        private const val VERSION_KEY = "version"
        private const val WIDGETS_KEY = "widgets"
        private const val WIDGETS_DIRECTORY_NAME = "widgets"
        private const val SCRIPT_DASHBOARD_WIDGET_TYPE = "scriptDashboard"
        private const val SUGGESTIONS_WIDGET_TYPE = "suggestions"
        private const val CATEGORIES_WIDGET_TYPE =
            DikcizCategoriesWidgetMigration.CATEGORIES_WIDGET_TYPE
        private val CATEGORIES_TYPE_PATTERN = Regex(
            "\"type\"\\s*:\\s*\"categories\"",
        )
        private const val ONE_STATE_LEVEL = 1
        private const val ROOT_STATE_DEPTH = 0

        private val IDENTIFIER_PATTERN = Regex("^[A-Za-z][A-Za-z0-9_.-]*$")
        private val ANDROID_PACKAGE_NAME_PATTERN = Regex(
            "^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$",
        )
        private val NAMESPACE_PATTERN = Regex("^[A-Za-z][A-Za-z0-9_.-]*$")
        private val STATE_KEY_PATTERN = Regex("^[A-Za-z][A-Za-z0-9_.-]*$")
        private val HOME_KEYS = setOf(
            DikcizLauncherBackgroundCodec.BACKGROUND_KEY,
            HOME_PAGE_ID_KEY,
            SELECTED_PAGE_ID_KEY,
            SELECTED_THEME_ID_KEY,
            DikcizStyleCodec.STYLE_DEFAULTS_KEY,
            NATIVE_GRID_KEY,
            PAGES_KEY,
        )
        private val AUTOMATION_SUBSCRIPTION_KEYS = setOf(
            AUTOMATION_EVENT_KEY,
            AUTOMATION_MINIMUM_INTERVAL_MILLISECONDS_KEY,
            AUTOMATION_COALESCING_KEY,
            AUTOMATION_PACKAGES_KEY,
            AUTOMATION_SENSOR_TYPES_KEY,
            AUTOMATION_SAMPLING_PERIOD_MICROSECONDS_KEY,
            AUTOMATION_ALARM_INTERVAL_MILLISECONDS_KEY,
            AUTOMATION_LOCATION_PRECISION_KEY,
            AUTOMATION_HEALTH_REFRESH_INTERVAL_MILLISECONDS_KEY,
        )
        private val NATIVE_WIDGET_KEYS = setOf(
            ID_KEY,
            TITLE_KEY,
            TYPE_KEY,
            ENABLED_KEY,
            CELL_KEY,
            DikcizStyleCodec.STYLE_KEY,
            DikcizStyleCodec.LOCKED_KEY,
        )
        private val SUGGESTIONS_WIDGET_KEYS =
            NATIVE_WIDGET_KEYS + setOf(
                DikcizSuggestionsWidgetCodec.SHOW_WHY_LABELS_KEY,
                DikcizSuggestionsWidgetCodec.MAX_COUNT_KEY,
                DikcizSuggestionsWidgetCodec.RANKING_KEY,
                DikcizSuggestionsWidgetCodec.LAYOUT_MODE_KEY,
                DikcizWidgetOptionsCodec.COLUMNS_KEY,
                DikcizWidgetOptionsCodec.ICON_SIZE_DP_KEY,
                DikcizWidgetOptionsCodec.SHOW_LABELS_KEY,
            )
        private val LOGGING_KEYS = setOf(
            LOG_LEVEL_KEY,
            LOG_RETENTION_DAYS_KEY,
            LOG_MAXIMUM_TOTAL_BYTES_KEY,
            LOG_NOTIFY_ON_SCRIPT_ERROR_KEY,
            LOG_SCRIPT_ERROR_NOTIFICATION_MINIMUM_INTERVAL_MILLISECONDS_KEY,
        )
        private val LIMIT_KEYS = setOf(
            MAX_CONFIG_BYTES_KEY,
            MAX_COMPONENT_CHARACTERS_KEY,
            MAX_HTML_WIDGET_DOCUMENT_BYTES_KEY,
            MAX_HTML_WIDGETS_PER_PAGE_KEY,
            MAX_IDENTIFIER_CHARACTERS_KEY,
            MAX_PAGES_KEY,
            MAX_TEXT_CHARACTERS_KEY,
            MAX_TITLE_CHARACTERS_KEY,
            MAX_WIDGETS_PER_PAGE_KEY,
        )
        private val PAGE_KEYS = setOf(
            ID_KEY,
            TITLE_KEY,
            POSITION_KEY,
            DikcizStyleCodec.LOCKED_KEY,
            WIDGETS_KEY,
        )
        private val HTML_WIDGET_KEYS = setOf(
            ID_KEY,
            TYPE_KEY,
            TITLE_KEY,
            HTML_KEY,
            CSS_KEY,
            JAVASCRIPT_KEY,
            STATE_KEY,
            HTML_HEIGHT_MODE_KEY,
            SHOW_TITLE_KEY,
            HTML_EVENT_SUBSCRIPTIONS_KEY,
            ITEM_STATES_KEY,
            ENABLED_KEY,
            CELL_KEY,
            DikcizStyleCodec.STYLE_KEY,
            DikcizStyleCodec.LOCKED_KEY,
        )
        private val APP_WIDGET_KEYS = setOf(
            ID_KEY,
            TYPE_KEY,
            TITLE_KEY,
            COMPONENT_KEY,
            DISPLAY_STYLE_KEY,
            SHORTCUT_ID_KEY,
            DikcizWidgetOptionsCodec.ICON_SIZE_DP_KEY,
            DikcizWidgetOptionsCodec.SHOW_LABELS_KEY,
            ENABLED_KEY,
            CELL_KEY,
            DikcizStyleCodec.STYLE_KEY,
            DikcizStyleCodec.LOCKED_KEY,
        )
        private val APP_GROUP_WIDGET_KEYS = setOf(
            ID_KEY,
            TYPE_KEY,
            TITLE_KEY,
            COMPONENTS_KEY,
            AUTO_SORT_KEY,
            DikcizWidgetOptionsCodec.COLUMNS_KEY,
            DikcizWidgetOptionsCodec.ICON_SIZE_DP_KEY,
            DikcizWidgetOptionsCodec.SHOW_LABELS_KEY,
            ENABLED_KEY,
            CELL_KEY,
            DikcizStyleCodec.STYLE_KEY,
            DikcizStyleCodec.LOCKED_KEY,
        )
        private val PROVIDER_WIDGET_KEYS = setOf(
            ID_KEY,
            TYPE_KEY,
            TITLE_KEY,
            PROVIDER_KEY,
            APP_WIDGET_ID_KEY,
            ENABLED_KEY,
            CELL_KEY,
            DikcizStyleCodec.STYLE_KEY,
            DikcizStyleCodec.LOCKED_KEY,
        )
        private val WIDGET_CELL_KEYS = setOf(
            CELL_COLUMN_KEY,
            CELL_ROW_KEY,
            CELL_COLUMN_SPAN_KEY,
            CELL_ROW_SPAN_KEY,
        )
        private val NATIVE_GRID_KEYS = setOf(
            GRID_COLUMNS_KEY,
            GRID_ROWS_KEY,
            GRID_GAP_DP_KEY,
            GRID_OUTER_PADDING_DP_KEY,
        )
        private val PAGE_POSITION_KEYS = setOf(PAGE_COLUMN_KEY, PAGE_ROW_KEY)
        private val DEFAULT_LOGGING_CONFIGURATION = DikcizLoggingConfiguration(
            level = DikcizLogLevel.Info,
            retentionDays = DikcizLoggingConfiguration.DEFAULT_RETENTION_DAYS,
            maxTotalBytes = DikcizLoggingConfiguration.DEFAULT_MAXIMUM_TOTAL_BYTES,
        )
        private const val HARD_MAXIMUM_LOG_MAXIMUM_TOTAL_BYTES = 134_217_728
        private const val HARD_MAXIMUM_LOG_RETENTION_DAYS = 90
    }
}

internal class HomeConfigException(
    message: String,
    cause: Throwable? = null,
) : IllegalStateException(message, cause)
