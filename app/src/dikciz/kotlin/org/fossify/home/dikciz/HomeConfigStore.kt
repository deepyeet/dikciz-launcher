package org.fossify.home.dikciz

import android.content.ComponentName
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
    val configurationDirectoryName: String by lazy { resolveConfigurationDirectoryName() }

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

    fun loadOrCreate(): HomeConfiguration = withConfigurationLock {
        if (!environment.isOverrideRoot && DikcizBackups.blocksConfiguration(environment)) {
            throw HomeConfigException("Restore recovery is pending. Open Frecency Home to finish recovery.")
        }
        loadStoredConfiguration()
    }

    private fun loadStoredConfiguration(): HomeConfiguration {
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
            saveBundledStarter()
        } else {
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

        val configuration = refreshBundledPlacedWidgets(loadConfigurationTree())
        if (serializeConfiguration(configuration).toByteArray(StandardCharsets.UTF_8).size >
            configuration.limits.maxConfigBytes
        ) {
            throw HomeConfigException(
                "${CONFIGURATION_FILE_NAME} exceeds its configured maxConfigBytes limit",
            )
        }
        if (configuration.pages.any { page -> page.widgets.filterIsInstance<HtmlHomeWidget>().any { widget ->
                htmlWidgetStates.needsMigration(page.id, widget.id)
            } }
        ) {
            save(
                configuration,
                DikcizUndoContext.system("htmlWidgetStateMigration", skipJournalReason = "migration"),
            )
        }
        return configuration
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
        val result = DikcizBundledWidgetRefresh.refreshPlaced(
            configuration,
            DikcizBundledWidgetRefresh.currentAssetSources(environment.openAsset),
        )
        if (!result.changed) {
            return configuration
        }
        if (context == null) {
            // Consent carry-over needs the private data-surface
            // store; without a Context (pure-JVM staging/tests) keep
            // the on-disk source rather than refreshing unmigrated.
            return configuration
        }
        // State-mutation runCatching audit (P1-T4): consent
        // carry-over failure is logged with its disposition —
        // loading continues and the Allow card re-prompts, which
        // is the safe fallback; it must not silently strand or
        // silently grant consent.
        runCatching {
            DikcizDataSurface.attach(context)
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
        val bundledConfiguration = loadBundledConfiguration()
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
            pages = bundledConfiguration.pages,
        ) ?: bundledConfiguration
        save(configuration, undo, knownBefore = currentConfiguration)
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
    ) = withConfigurationLock {
        requireLastGoodWritable(undo)
        saveStoredConfiguration(configuration, undo, knownBefore)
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
        configuration: HomeConfiguration,
        undo: DikcizUndoContext,
        knownBefore: HomeConfiguration?,
    ) {
        requireSharedStorageAccess()
        validateConfiguration(configuration)
        val serializedConfiguration = serializeConfiguration(configuration)
        val configurationBytes = serializedConfiguration.toByteArray(StandardCharsets.UTF_8)
        if (configurationBytes.size > configuration.limits.maxConfigBytes) {
            throw HomeConfigException(
                "${CONFIGURATION_FILE_NAME} exceeds its configured maxConfigBytes limit",
            )
        }
        ensureConfigurationDirectory()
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
        try {
            writeConfigurationTree(configuration)
        } catch (failure: Exception) {
            // Partial tree possible: restore the pre-image immediately
            // and mark recovered; if that fails, leave the prepared
            // entry for startup recovery and surface the failure.
            if (entry != null) {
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
            configurationDocument(loadConfigurationTree())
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
        val journal = DikcizUndo.attach(environment.appPrivateFilesDir)
        val currentRevision = currentDocumentOrNull()
            ?.let { DikcizCanonicalJson.structuralRevision(it) }
        DikcizUndoRecovery.recover(journal, currentRevision) { _, document ->
            writeConfigurationTree(
                parseConfiguration(document.toString(JSON_INDENTATION_SPACES)),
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
        saveSelectedPageManifest(latest.copy(selectedPageID = configuration.selectedPageID))
    }

    private fun saveSelectedPageManifest(configuration: HomeConfiguration) {
        requireSharedStorageAccess()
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
        return DikcizLastGoodGuard.withExplicitRecovery {
            replaceConfigurationDocument(document, undo)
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
    ): Boolean = serializeConfiguration(first) == serializeConfiguration(second)

    fun hasSameStaticConfiguration(
        first: HomeConfiguration,
        second: HomeConfiguration,
    ): Boolean = serializeConfiguration(first.withoutRuntimeState()) ==
        serializeConfiguration(second.withoutRuntimeState())

    /**
     * Dry-run validation of a complete configuration document: the same
     * strict parse, model validation and size limits [replaceConfigurationDocument]
     * applies, without saving or touching the running home. Storage access
     * is not required, so this also works while safe mode or a storage
     * error blocks the saved configuration.
     */
    fun validateConfigurationDocument(document: JSONObject): HomeConfiguration {
        val serializedConfiguration = document.toString(JSON_INDENTATION_SPACES)
        if (serializedConfiguration.toByteArray(StandardCharsets.UTF_8).size > MAXIMUM_CONFIGURATION_DOCUMENT_BYTES) {
            throw HomeConfigException(
                "$CONFIGURATION_FILE_NAME exceeds the $MAXIMUM_CONFIGURATION_DOCUMENT_BYTES-byte recovery limit",
            )
        }
        val configuration = parseConfiguration(serializedConfiguration)
        validateConfiguration(configuration)
        if (serializeConfiguration(configuration).toByteArray(StandardCharsets.UTF_8).size >
            configuration.limits.maxConfigBytes
        ) {
            throw HomeConfigException(
                "$CONFIGURATION_FILE_NAME exceeds its configured maxConfigBytes limit",
            )
        }
        return configuration
    }

    fun replaceConfigurationDocument(
        document: JSONObject,
        undo: DikcizUndoContext,
    ): HomeConfiguration {
        requireSharedStorageAccess()
        val serializedConfiguration = document.toString(JSON_INDENTATION_SPACES)
        if (serializedConfiguration.toByteArray(StandardCharsets.UTF_8).size > MAXIMUM_CONFIGURATION_DOCUMENT_BYTES) {
            throw HomeConfigException(
                "$CONFIGURATION_FILE_NAME exceeds the $MAXIMUM_CONFIGURATION_DOCUMENT_BYTES-byte recovery limit",
            )
        }
        val configuration = parseConfiguration(serializedConfiguration)
        save(configuration, undo)
        return configuration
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

    private fun loadConfigurationTree(): HomeConfiguration {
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
        return parseConfiguration(expandedRoot.toString())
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
        val pageIDs = configuration.pages.mapTo(mutableSetOf(), HomePage::id)
        configuration.pages.forEach { page ->
            val keptWidgetFiles = page.widgets.mapTo(mutableSetOf()) { widget ->
                "${widget.id}.$JSON_FILE_EXTENSION"
            }
            htmlWidgetStates.prune(page.id, page.widgets.filterIsInstance<HtmlHomeWidget>().map { widget -> widget.id }.toSet())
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

    private fun parseConfiguration(rawConfiguration: String): HomeConfiguration {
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
            pages = home.requireArray(
                PAGES_KEY,
                "$LAUNCHER_NAMESPACE_KEY.$HOME_NAMESPACE_KEY",
            ).parsePages(limits),
        )
        validateConfiguration(configuration)
        return configuration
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

    private fun JSONArray.parsePages(limits: DikcizLimits): List<HomePage> {
        if (length() !in MINIMUM_PAGE_COUNT..limits.maxPages) {
            throw HomeConfigException(
                "$LAUNCHER_NAMESPACE_KEY.$HOME_NAMESPACE_KEY.$PAGES_KEY must contain " +
                    "$MINIMUM_PAGE_COUNT through ${limits.maxPages} pages",
            )
        }
        return List(length()) { index ->
            getJSONObjectAt(index, "$PAGES_KEY[$index]").parsePage(index, limits)
        }
    }

    private fun JSONObject.parsePage(index: Int, limits: DikcizLimits): HomePage {
        val context = "$PAGES_KEY[$index]"
        requireOnlyKeys(PAGE_KEYS, context)
        return HomePage(
            id = requireIdentifier(ID_KEY, context, limits),
            title = requireTitle(TITLE_KEY, context, limits),
            position = requirePagePosition(context, limits),
            widgets = requireArray(WIDGETS_KEY, context).parseWidgets(context, limits),
            locked = optionalBoolean(DikcizStyleCodec.LOCKED_KEY, context),
        )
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
        limits: DikcizLimits,
    ): List<HomeWidget> {
        if (length() > limits.maxWidgetsPerPage) {
            throw HomeConfigException("$pageContext has more than ${limits.maxWidgetsPerPage} widgets")
        }
        return List(length()) { index ->
            val context = "$pageContext.$WIDGETS_KEY[$index]"
            getJSONObjectAt(index, context).parseWidget(context, limits)
        }.filterNotNull()
    }

    private fun JSONObject.parseWidget(
        context: String,
        limits: DikcizLimits,
    ): HomeWidget? {
        return when (val type = requireString(TYPE_KEY, context, MAXIMUM_TYPE_LENGTH)) {
            HTML_WIDGET_TYPE -> parseHtmlWidget(context, limits)
            APP_WIDGET_TYPE -> parseAppWidget(context, limits)
            APP_GROUP_WIDGET_TYPE -> parseAppGroupWidget(context, limits)
            PROVIDER_WIDGET_TYPE -> parseProviderWidget(context, limits)
            // Script dashboard widget removed with the script runtime
            // (0.97.0): a placed copy is dropped on load so the rest
            // of the layout keeps working.
            SCRIPT_DASHBOARD_WIDGET_TYPE -> null
            SUGGESTIONS_WIDGET_TYPE -> parseSuggestionsWidget(context, limits)
            CATEGORIES_WIDGET_TYPE -> parseCategoriesWidget(context, limits)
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
        if (ComponentName.unflattenFromString(component) == null) {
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
            if (ComponentName.unflattenFromString(component) == null) {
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
        if (ComponentName.unflattenFromString(provider) == null) {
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
                .parseMaxCount(this, context),
            columns = DikcizWidgetOptionsCodec
                .parsePersistedColumns(this, context),
            iconSizeDp = DikcizWidgetOptionsCodec
                .parsePersistedIconSizeDp(this, context),
            showLabels = DikcizWidgetOptionsCodec
                .parsePersistedShowLabels(this, context),
        )
    }

    private fun JSONObject.parseCategoriesWidget(
        context: String,
        limits: DikcizLimits,
    ): CategoriesHomeWidget {
        requireOnlyKeys(CATEGORIES_WIDGET_KEYS, context)
        return CategoriesHomeWidget(
            id = requireIdentifier(ID_KEY, context, limits),
            title = requireTitle(TITLE_KEY, context, limits),
            enabled = requireBoolean(ENABLED_KEY, context),
            cell = requireWidgetCell(context),
            style = DikcizStyleCodec.parseOptionalStyle(this, context),
            locked = optionalBoolean(DikcizStyleCodec.LOCKED_KEY, context),
            topCount = DikcizCategoriesWidgetCodec
                .parseTopCount(this, context),
            showSearch = DikcizCategoriesWidgetCodec
                .parseShowSearch(this, context),
            columns = DikcizWidgetOptionsCodec
                .parsePersistedColumns(this, context),
            iconSizeDp = DikcizWidgetOptionsCodec
                .parsePersistedIconSizeDp(this, context),
            showLabels = DikcizWidgetOptionsCodec
                .parsePersistedShowLabels(this, context),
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
        DikcizProfilesCodec.validateAgainstPages(
            configuration.profiles,
            configuration.pages.map(HomePage::id).toSet(),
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
            is CategoriesHomeWidget -> {
                DikcizCategoriesWidgetCodec
                    .validate(widget, "widget ${widget.id}")
                DikcizWidgetOptionsCodec.validatePersisted(
                    widget.columns, widget.iconSizeDp, "widget ${widget.id}",
                )
            }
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
        if (ComponentName.unflattenFromString(widget.component) == null) {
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
            if (ComponentName.unflattenFromString(component) == null) {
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
        if (ComponentName.unflattenFromString(widget.provider) == null) {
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
                },
            )
        }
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
        return JSONObject()
            .put(HOME_PAGE_ID_KEY, homePageID)
            .put(SELECTED_PAGE_ID_KEY, selectedPageID)
            .put(NATIVE_GRID_KEY, nativeGrid.toJson())
            .put(DikcizStyleCodec.STYLE_DEFAULTS_KEY, DikcizStyleCodec.run { styleDefaults.toJson() })
            .put(PAGES_KEY, JSONArray().apply {
                pages.forEach { page -> put(page.id) }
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
                widgets.forEach { put(it.toJson()) }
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
                widgets.forEach { widget -> put(widget.id) }
            })
    }

    private fun PagePosition.toJson(): JSONObject {
        return JSONObject()
            .put(PAGE_COLUMN_KEY, column)
            .put(PAGE_ROW_KEY, row)
    }

    private fun HomeWidget.toJson(): JSONObject {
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
            is CategoriesHomeWidget -> {
                json.put(TYPE_KEY, CATEGORIES_WIDGET_TYPE)
                DikcizCategoriesWidgetCodec.write(json, this)
                DikcizWidgetOptionsCodec.writePersisted(
                    json, columns, iconSizeDp, showLabels,
                )
            }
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
        private const val MINIMUM_APP_WIDGET_ID = 1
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
        private const val CATEGORIES_WIDGET_TYPE = "categories"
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
                DikcizWidgetOptionsCodec.COLUMNS_KEY,
                DikcizWidgetOptionsCodec.ICON_SIZE_DP_KEY,
                DikcizWidgetOptionsCodec.SHOW_LABELS_KEY,
            )
        private val CATEGORIES_WIDGET_KEYS =
            NATIVE_WIDGET_KEYS + setOf(
                DikcizCategoriesWidgetCodec.TOP_COUNT_KEY,
                DikcizCategoriesWidgetCodec.SHOW_SEARCH_KEY,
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
