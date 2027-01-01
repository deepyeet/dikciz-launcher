package org.fossify.home.dikciz

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import org.fossify.home.dikciz.search.LocalSearchIndex
import org.json.JSONArray
import org.json.JSONObject

/**
 * Encrypted portable snapshots (backup v3, P3b). Restore
 * never touches authorization state: tokens, keys, bridges,
 * policy, ports and allowlists stay exactly as this phone
 * has them (BK-3); the archive carries only a fixed-ID
 * re-enrolment manifest for the post-restore checklist.
 */
internal object DikcizBackups {
    const val TYPE_CREATE = "backupCreate"
    const val TYPE_PREVIEW = "backupPreview"
    const val TYPE_RESTORE = "backupRestore"
    const val TYPE_LIST = "backupsList"
    private const val WORK_DIRECTORY = "backup-work"
    private const val COMMITTED_MARKER_FILE = "restore-committed.json"
    private const val ARCHIVE_DIRECTORY = "backups"
    private const val MAXIMUM_ARCHIVE_BYTES =
        DikcizBackupCodec.MAXIMUM_ARCHIVE_BYTES
    private const val MAXIMUM_DATA_BYTES = 33554432L
    private const val MAXIMUM_FILES = 4096
    private const val MAXIMUM_PATH_BYTES = 2048
    private const val MAXIMUM_STAGED_CONFIG_BYTES = 8_388_608L
    private const val PREVIEW_LIFETIME = 900000L
    private val LEGACY_ROOTS = setOf("pages", "scripts", "widget-library", "themes", "fonts", "wallpapers", "automation")
    // "apps" (custom-app runtime, removed in 0.53), "assistant"
    // (skills/agents/rules library, removed in 0.96) and
    // "scripts"/"automation" (script runtime, removed in 0.97)
    // are not archived; old archives carrying those files restore
    // with the sections ignored, never staged, and existing
    // directories on disk are left untouched.
    private val ROOTS = DikcizBackupV3.ROOTS
    private val ROOT_FILES = DikcizBackupV3.ROOT_FILES
    private const val KEY_EMPTY_HOME = "emptyHome"
    private val restoreOwner = ThreadLocal<Boolean>()
    private val backupLock = Any()
    private val ID = Regex("[a-f0-9-]{36}")
    @Volatile private var protectedRoot: File? = null

    /** The stage behind the owner's preview screen; the next look replaces it instead of filling the four slots. */
    private var ownerPreviewId: String? = null

    /**
     * P1-T0 seam: every backup operation runs against a session
     * carrying the (optional) Android Context plus the storage
     * environment. Production sessions are built from a Context;
     * JVM tests build one from a TemporaryFolder environment with
     * no Context at all.
     */
    private class Session(
        val context: Context?,
        val environment: HomeStorageEnvironment,
    ) {
        val filesDir: File get() = environment.appPrivateFilesDir
        fun store(): HomeConfigStore = HomeConfigStore(context, environment)
        fun stagedStore(stageRoot: File): HomeConfigStore =
            HomeConfigStore(context, environment.withSharedStorageRoot(stageRoot))

        fun documentStore(): DikcizBackupRestore.DocumentStore? =
            DikcizBackupRestore.documentStoreOverride
                ?: context?.let { LocalSearchDocumentStore(it) }

        fun sourcePackage(): String =
            DikcizBackupRestore.sourcePackageOverride
                ?: FrecencyPackages.running(context)

        fun sourceVersion(): String =
            DikcizBackupRestore.sourceVersionOverride
                ?: context?.let { ctx ->
                    runCatching {
                        ctx.packageManager
                            .getPackageInfo(ctx.packageName, 0)
                            .versionName
                    }.getOrNull()
                } ?: "unknown"

        fun hostOwns(appWidgetID: Int, provider: String): Boolean {
            DikcizBackupRestore.hostOwnsOverride?.let {
                return it(appWidgetID, provider)
            }
            val ctx = context ?: return false
            val info = AppWidgetManager.getInstance(ctx)
                .getAppWidgetInfo(appWidgetID) ?: return false
            return info.provider ==
                ComponentName.unflattenFromString(provider)
        }
    }

    /**
     * Production search-document port. Built-in derived
     * collections (docs/tools/files/tools@scoped) are not
     * owner data and never enter a backup.
     */
    private class LocalSearchDocumentStore(
        context: Context,
    ) : DikcizBackupRestore.DocumentStore {
        private val index = LocalSearchIndex(context)

        override fun ownerDocuments():
            List<DikcizBackupV3.SearchDocument> =
            index.ownerDocuments(
                DikcizBackupV3.BUILT_IN_COLLECTIONS,
            ).map {
                DikcizBackupV3.SearchDocument(
                    it.first, it.second.id, it.second.title,
                    it.second.text, it.second.aliases,
                    it.second.uri, it.second.payload,
                    it.second.readOnly,
                )
            }

        override fun restoreDocuments(
            documents: List<DikcizBackupV3.SearchDocument>,
        ) {
            index.restoreDocuments(documents.map {
                it.collection to LocalSearchIndex.Document(
                    it.id, it.title, it.text, it.aliases,
                    it.uri, "{}", it.readOnly,
                )
            })
        }

        override fun checkRestoreCapacity(
            documents: List<DikcizBackupV3.SearchDocument>,
        ) {
            val projected = index.restoreProjectedDocumentCount(
                documents.map { it.collection to it.id }.toSet(),
            )
            if (projected >
                LocalSearchIndex.MAXIMUM_TOTAL_DOCUMENTS
            ) {
                DikcizNativeCommands.failure(
                    "backup_document_capacity",
                    "This backup's search documents do not fit " +
                        "this phone's search index " +
                        "($projected of " +
                        "${LocalSearchIndex.MAXIMUM_TOTAL_DOCUMENTS}" +
                        "). Remove search documents, then " +
                        "preview again.",
                )
            }
        }
    }

    private fun session(context: Context): Session =
        Session(context, HomeStorageEnvironment.fromContext(context))

    fun blocksConfiguration(context: Context): Boolean =
        blocksConfiguration(HomeStorageEnvironment.fromContext(context))

    fun blocksConfiguration(environment: HomeStorageEnvironment): Boolean =
        restoreOwner.get() != true &&
            atomicExists(File(environment.appPrivateFilesDir, WORK_DIRECTORY + "/restore.json"))

    private fun <T> withRestoreOwner(action: () -> T): T {
        val previous = restoreOwner.get()
        restoreOwner.set(true)
        return try { action() } finally { restoreOwner.set(previous) }
    }

    fun attach(context: Context) {
        attach(HomeStorageEnvironment.fromContext(context))
    }

    fun attach(environment: HomeStorageEnvironment) {
        protectedRoot = File(environment.appPrivateFilesDir, WORK_DIRECTORY).canonicalFile
    }

    fun isProtected(file: File): Boolean = protectedRoot?.let { file.canonicalFile.toPath().startsWith(it.toPath()) } == true
    fun containsProtected(file: File): Boolean = protectedRoot?.let { it.toPath().startsWith(file.canonicalFile.toPath()) } == true

    fun recover(context: Context) = recover(session(context))

    fun recover(environment: HomeStorageEnvironment) =
        recover(Session(null, environment))

    private fun recover(session: Session) {
        // Ordinary UI reloads must not wait on a handler that needs the main thread.
        if (!atomicExists(File(session.filesDir, WORK_DIRECTORY + "/restore.json"))) return
        synchronized(backupLock) { recoverLocked(session) }
    }

    private fun recoverLocked(session: Session) {
        try {
            recoverPending(session)
        } catch (ignored: java.io.IOException) {
            DikcizNativeCommands.failure("backup_recovery_failed", "Restore storage is unavailable. Restore access before retrying.")
        } catch (ignored: org.json.JSONException) {
            DikcizNativeCommands.failure("backup_recovery_failed", "Restore recovery record is damaged")
        }
    }

    private fun recoverPending(session: Session) {
        val work = work(session)
        val checkpoint = File(work, "restore.json")
        if (!atomicExists(checkpoint)) return
        val record = try {
            JSONObject(readAtomicBounded(checkpoint, 1024).toString(Charsets.UTF_8))
        } catch (ignored: org.json.JSONException) {
            DikcizNativeCommands.failure("backup_recovery_failed", "Restore recovery record is damaged")
        } catch (ignored: java.io.IOException) {
            DikcizNativeCommands.failure("backup_recovery_failed", "Restore recovery record is unreadable")
        } catch (ignored: DikcizAutomationRequestException) {
            DikcizNativeCommands.failure("backup_recovery_failed", "Restore recovery record is oversized")
        }
        val id = record.optString("id")
        val version = record.optInt("version", 1)
        // Optional in every version: the restore started with no Home, so rolling it back leaves none.
        val keys = record.keys().asSequence().toSet() - KEY_EMPTY_HOME
        val validKeys = when (version) {
            1 -> keys == setOf("id")
            2 -> keys == setOf("id", "version")
            3 -> keys == setOf("id", "version", "applyHistory")
            else -> false
        }
        if (!validKeys || !ID.matches(id)) {
            DikcizNativeCommands.failure(
                "backup_recovery_failed",
                "Invalid restore recovery record",
            )
        }
        // Commit order (WINDOW §2.8): checkpoint, then the
        // committed marker, then the idempotent apply. No
        // marker: nothing live was touched past the rollback
        // snapshot, so roll back. Marker: the restore is
        // committed; finish the apply from the retained
        // stage. Legacy checkpoints (v1/v2) wrote the marker
        // after applying, so a marker there means cleanup
        // only — the same finish path is idempotent over an
        // already-applied tree when a stage still exists.
        val committedMarker = File(work, COMMITTED_MARKER_FILE)
        val markerID = committedRestoreID(committedMarker)
        if (markerID != id && atomicExists(committedMarker)) {
            // A marker file exists but is unreadable or names
            // another restore: storage damage, not "not
            // committed". Rolling back could un-apply config
            // and history while already-upserted search
            // documents stay, leaving a mix; fail closed with
            // the checkpoint retained instead (review A2).
            DikcizNativeCommands.failure(
                "backup_recovery_failed",
                "Restore commit marker is damaged; " +
                    "recovery refused rather than guessing",
            )
        }
        if (markerID != id) {
            val previous = File(work, "rollback/" + id)
            val emptyHome = record.optBoolean(KEY_EMPTY_HOME)
            val configuration = File(previous, "config.json")
            val missing = !emptyHome && (!configuration.isFile || configuration.length() == 0L)
            if (!previous.isDirectory || missing) {
                DikcizNativeCommands.failure("backup_recovery_failed", "Restore rollback data is missing or incomplete")
            }
            // Roll back exactly what was snapshotted. Current
            // roots always replace (a restore may have created
            // one the snapshot lacked); legacy-only roots
            // (scripts/automation) replace only when the
            // snapshot actually carries them — a v1 restore
            // snapshots current roots only, so deleting the
            // live legacy directories would destroy data the
            // archive never touched (review A1). A genuine
            // old-build snapshot carrying them still rolls
            // them back.
            val roots = if (version >= 2) {
                ROOTS
            } else {
                ROOTS + (LEGACY_ROOTS - ROOTS).filter {
                    File(previous, it).exists()
                }
            }
            session.store().withConfigurationLock {
                replacePublic(
                    session, previous, roots,
                    guardCode = "backup_recovery_failed", requireConfiguration = !emptyHome,
                )
                if (version >= 3) {
                    DikcizBackupRestore.rollbackHistory(
                        session.filesDir, previous,
                    )
                }
                DikcizAtomicFiles.delete(checkpoint)
            }
        } else {
            if (version >= 3) {
                finishCommittedRestore(
                    session, id,
                    applyHistory = record.optBoolean(
                        "applyHistory", false,
                    ),
                )
            }
            DikcizAtomicFiles.delete(checkpoint)
        }
        DikcizAtomicFiles.delete(committedMarker)
        File(work, "rollback/" + id).deleteRecursively()
        if (version >= 3) {
            File(work, "previews/" + id).deleteRecursively()
        }
    }

    /**
     * Idempotent post-marker apply, shared by restore and
     * crash recovery: config tree, then history, then
     * search documents. Repeating it converges to the same
     * state, which is what makes BK-2 hold.
     */
    private fun finishCommittedRestore(
        session: Session,
        id: String,
        applyHistory: Boolean,
    ) {
        val stage = File(work(session), "previews/" + id)
        val stagedStore = session.stagedStore(File(stage, "root"))
        val stagedDirectory = stagedStore.configurationDirectory
        requireStagedSource(stagedDirectory, "backup_recovery_failed")
        val v3 = readStageV3(stage)
        session.store().withConfigurationLock {
            withRestoreOwner {
                replacePublic(session, stagedDirectory, ROOTS)
            }
            DikcizBackupRestore.crashPoint("afterConfig")
            if (applyHistory) {
                DikcizBackupRestore.applyHistory(
                    session.filesDir, stage,
                )
                // D29-7: the restored graph may predate the
                // replay fix (invented links). The marker
                // describes this phone's graph file, and
                // history restore just replaced that file,
                // so the one-time rebuild is owed again
                // from the restored launch log.
                session.context?.let { context ->
                    DikcizInstallState.setGraphReplayVersion(
                        context, 0,
                    )
                }
            }
            DikcizBackupRestore.crashPoint("afterHistory")
            if (v3 != null && v3.documents.isNotEmpty()) {
                session.documentStore()?.restoreDocuments(
                    v3.documents,
                ) ?: DikcizNativeCommands.failure(
                    "backup_recovery_failed",
                    "Search documents cannot be restored here",
                )
            }
            DikcizBackupRestore.crashPoint("afterDocuments")
            withRestoreOwner { session.store().loadOrCreate() }
        }
    }

    private data class StageV3(
        val preset: DikcizBackupV3.Preset,
        val includesHistory: Boolean,
        val documents: List<DikcizBackupV3.SearchDocument>,
        val manifest: List<DikcizBackupManifest.Entry>,
        val omitted: DikcizBackupV3.Omitted,
        val reconnectWidgets: Int,
    )

    private fun readStageV3(stage: File): StageV3? {
        val file = File(stage, "v3.json")
        if (!file.isFile) return null
        val json = JSONObject(file.readText(Charsets.UTF_8))
        val documents = json.getJSONArray("searchDocuments")
        return StageV3(
            preset = DikcizBackupV3.Preset.entries.first {
                it.wire == json.getString("preset")
            },
            includesHistory = json.getBoolean("includesHistory"),
            documents = (0 until documents.length()).map { index ->
                val row = documents.getJSONObject(index)
                DikcizBackupV3.SearchDocument(
                    row.getString("collection"),
                    row.getString("id"),
                    row.getString("title"),
                    row.getString("text"),
                    row.getString("aliases"),
                    row.getString("uri"),
                    "{}",
                    row.getBoolean("readOnly"),
                )
            },
            manifest = DikcizBackupManifest.parse(
                json.getJSONArray("reEnrolmentManifest"),
            ),
            omitted = DikcizBackupV3.Omitted(
                json.getJSONObject("omitted")
                    .getInt("documentUris"),
                json.getJSONObject("omitted")
                    .getInt("documentPayloads"),
            ),
            reconnectWidgets = json.optInt("reconnectWidgets", 0),
        )
    }

    // detekt: parse fallback - any marker read/parse failure means not committed; rollback is the safe direction
    @Suppress("TooGenericExceptionCaught")
    private fun committedRestoreID(marker: File): String? {
        return try {
            JSONObject(readAtomicBounded(marker, 1024).toString(Charsets.UTF_8))
                .optString("id").takeIf { ID.matches(it) }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Atomic writes can leave only a legacy .bak copy after a
     * crash in an older build; a direct File read would miss it
     * (checkpoint/marker/preview metadata would look absent and
     * recovery would take the wrong branch).
     */
    private fun atomicExists(file: File): Boolean = DikcizAtomicFiles.exists(file)

    private fun readAtomicBounded(file: File, maximum: Int): ByteArray {
        val source = if (file.isFile) file else File(file.path + ".bak")
        return source.inputStream().use {
            DikcizBackupCodec.readBounded(it, maximum)
        }
    }

    fun execute(
        context: Context,
        type: String,
        request: JSONObject,
        actor: DikcizActor? = null,
    ): JSONObject = execute(session(context), type, request, actor)

    /** Pure-JVM entry point (P1-T0/T1 tests): no Context required. */
    fun execute(
        environment: HomeStorageEnvironment,
        type: String,
        request: JSONObject,
        actor: DikcizActor? = null,
    ): JSONObject = execute(Session(null, environment), type, request, actor)

    private fun execute(
        session: Session,
        type: String,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        if (type == TYPE_LIST) return executeLocked(session, type, request, actor)
        return synchronized(backupLock) { executeLocked(session, type, request, actor) }
    }

    private fun executeLocked(
        session: Session,
        type: String,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        // Last-good read-only (review B1): restore replaces the
        // live tree, so it waits for the explicit Keep (or Safe
        // Mode) like every other mutation. Preview/create/list
        // stay available; recovery of an interrupted restore
        // (recoverPending) is not gated — it finishes a restore
        // that already committed to replacing the tree.
        if (type == TYPE_RESTORE && DikcizLastGoodGuard.isActive) {
            DikcizNativeCommands.failure(
                "last_good_read_only",
                DikcizLastGoodGuard.MESSAGE_READ_ONLY,
            )
        }
        // A pending checkpoint owns its stage and rollback:
        // finish or roll back the interrupted restore before
        // any create/preview/restore can clean up previews,
        // expire a stage, or snapshot a half-applied tree
        // (review A3). Recovery failure refuses the operation
        // with the stage untouched. List is read-only and
        // stays available without the lock.
        if (type != TYPE_LIST) recoverLocked(session)
        work(session)
        if (type == TYPE_LIST) {
            val directory = File(root(session), ARCHIVE_DIRECTORY)
            val files = directory.listFiles()
                ?.filter { it.isFile && it.extension in DikcizBackupIndex.EXTENSIONS }
                ?.sortedByDescending(File::lastModified).orEmpty()
            return DikcizNativeCommands.page(files, request) {
                JSONObject().put("path", it.absolutePath).put("bytes", it.length()).put("modifiedAt", it.lastModified()).put("encrypted", true)
            }.put("total", files.size)
                .put("unknownItems", unknownItemsJson(session))
        }
        if (type == TYPE_RESTORE) return restore(session, request, actor)
        val passphrase = request.getString("passphrase").toCharArray()
        if (passphrase.size !in 12..1024) DikcizNativeCommands.invalid("Use a backup passphrase with 12 to 1024 characters")
        return try {
            if (type == TYPE_CREATE) create(session, request, passphrase) else preview(session, request, passphrase)
        } finally { passphrase.fill('\u0000') }
    }

    private fun root(session: Session) = session.store().configurationDirectory

    /**
     * F1: unknown config-tree items are named on screen
     * only (list/create responses), never in the archive.
     */
    private fun unknownItemsJson(session: Session): JSONArray {
        val root = runCatching { root(session) }.getOrNull()
            ?: return JSONArray()
        if (!root.isDirectory) return JSONArray()
        return JSONArray().apply {
            DikcizBackupV3.unknownItems(root).forEach { item ->
                put(
                    JSONObject().put("name", item.name)
                        .put("bytes", item.bytes),
                )
            }
        }
    }
    private fun work(session: Session): File {
        val directory = File(session.filesDir, WORK_DIRECTORY).canonicalFile
        protectedRoot = directory
        if (!directory.isDirectory && !directory.mkdirs()) DikcizNativeCommands.failure("backup_storage_failed", "Could not create private backup staging")
        return directory
    }

    /**
     * Revision covering the whole archive, not only the expanded
     * configuration document: structural configuration (runtime
     * state and selected page stripped, as in
     * [DikcizCanonicalJson.structuralRevision]) plus every
     * archived file's path/sha256 and the custom-app install
     * records. A theme or app
     * change that leaves config.json untouched therefore still
     * moves the sync revision. Known runtime churn is excluded
     * for the same reason structural revision strips it:
     * config.json itself (covered by the structural document),
     * the starter-identity hint, widget/app state files, and
     * timer/run/alert runtime records. (Legacy script state paths
     * stay volatile so old archive revisions are stable.)
     * Pure over the snapshot objects, so the revision returned
     * with an archive is derived from that archive's snapshot,
     * never read separately before or after it.
     */
    internal fun archiveRevision(
        configuration: JSONObject,
        files: JSONArray,
    ): String {
        val fileRows = (0 until files.length())
            .map { files.getJSONObject(it) }
            .filter { !isVolatileArchivePath(it.getString("path")) }
            .sortedBy { it.getString("path") }
        return DikcizCanonicalJson.revisionOf(
            JSONObject()
                .put("kind", "dikciz-archive-revision")
                .put("version", 1)
                .put(
                    "configuration",
                    DikcizCanonicalJson.structuralDocument(configuration),
                )
                .put(
                    "files",
                    JSONArray(fileRows.map {
                        JSONObject()
                            .put("path", it.getString("path"))
                            .put("sha256", it.getString("sha256"))
                    }),
                )
        )
    }

    internal fun isVolatileArchivePath(path: String): Boolean {
        if (path == "config.json" || path == ".bundled-starter") {
            return true
        }
        // Surface state (SURF-T §8) is private derived usage
        // data in filesDir, outside every archived root; name
        // it here too so it can never enter an archive or its
        // revision even if a future root overlaps filesDir.
        if (path == DikcizSurfaceStateStore.RELATIVE_PATH ||
            path.endsWith("/surface-state-v1.json")
        ) {
            return true
        }
        val parts = path.split('/')
        val name = parts.last()
        return when (parts.first()) {
            "pages" -> name == "state.json" || name == ".dikciz-widget"
            "scripts" -> name == "state.json" || name == "run-status.json"
            else -> false
        }
    }





    private data class CreateOptions(
        val preset: DikcizBackupV3.Preset,
        val includeHistory: Boolean,
        val includeWallpaper: Boolean,
    )

    private fun createOptions(request: JSONObject): CreateOptions {
        val preset = when (request.optString("preset", "full")) {
            "full" -> DikcizBackupV3.Preset.FULL
            "share" -> DikcizBackupV3.Preset.SHARE
            else -> DikcizNativeCommands.invalid(
                "preset must be full or share",
            )
        }
        return CreateOptions(
            preset = preset,
            includeHistory = request.optBoolean(
                "includeHistory", true,
            ),
            includeWallpaper = request.optBoolean(
                "includeWallpaper", false,
            ),
        )
    }

    private fun createBytesLocked(
        session: Session,
        passphrase: CharArray,
        options: CreateOptions,
    ): Made {
        val config = session.store()
        val share = options.preset == DikcizBackupV3.Preset.SHARE
        val built = config.withConfigurationLock {
            // P1.5 RB8: a backup must be a complete working home.
            // While items are quarantined the clean document would
            // silently omit them, so create fails closed; the
            // owner fixes/removes them on Home first (raw is
            // archived on removal).
            val live = config.loadOrCreate()
            if (!live.quarantineReport.isEmpty) {
                DikcizNativeCommands.failure(
                    "backup_quarantined_items_present",
                    "${live.quarantineReport.items.size} broken item(s) " +
                        "are set aside on Home. Fix or remove them " +
                        "first, then back up again.",
                )
            }
            val rawFiles = archiveFiles(
                root(session), includeData = true,
            )
            val rawConfiguration =
                config.readConfigurationDocument()
            val configuration = if (share) {
                DikcizBackupV3.shareConfiguration(rawConfiguration)
            } else {
                DikcizBackupV3.fullConfiguration(rawConfiguration)
            }
            val files = if (share) {
                DikcizBackupV3.shareFiles(
                    rawFiles, configuration,
                    options.includeWallpaper,
                )
            } else {
                DikcizBackupV3.fullFiles(rawFiles)
            }
            val includeHistory = !share && options.includeHistory
            val (history, historyOmitted) = if (includeHistory) {
                DikcizBackupRestore.historyRows(session.filesDir)
            } else {
                JSONArray() to emptyList()
            }
            val (documents, omitted) = if (share) {
                emptyList<DikcizBackupV3.SearchDocument>() to
                    DikcizBackupV3.Omitted(0, 0)
            } else {
                DikcizBackupV3.sanitizeDocuments(
                    session.documentStore()?.ownerDocuments()
                        .orEmpty(),
                )
            }
            val manifest = if (share) {
                emptyList()
            } else {
                DikcizBackupManifest.collect(session.filesDir)
            }
            val payload = DikcizBackupV3.buildPayload(
                DikcizBackupV3.PayloadInput(
                preset = options.preset,
                includesHistory = includeHistory,
                createdAt = System.currentTimeMillis(),
                archiveUuid = UUID.randomUUID().toString(),
                sourcePackage = session.sourcePackage(),
                sourceVersion = session.sourceVersion(),
                configuration = configuration,
                files = files,
                history = history,
                documents = documents,
                manifest = manifest,
                omitted = omitted,
                ),
            )
            val report = JSONObject()
                .put("preset", options.preset.wire)
                // Effective, matching the payload: no rows,
                // no history claim (review A4).
                .put(
                    "includesHistory",
                    includeHistory && history.length() > 0,
                )
                .put("historyFiles", history.length())
                .put("searchDocuments", documents.size)
                .put(
                    "omitted",
                    JSONObject()
                        .put("documentUris", omitted.documentUris)
                        .put(
                            "documentPayloads",
                            omitted.documentPayloads,
                        ),
                )
                .put(
                    "historyOmitted",
                    JSONArray(historyOmitted),
                )
                .put(
                    "checklist",
                    DikcizBackupManifest.checklist(manifest),
                )
                .put(
                    "configurationRevision",
                    archiveRevision(configuration, files),
                )
            Built(
                payload,
                report,
                DikcizBackupIndex.Details(
                    madeAt = payload.getLong("createdAt"),
                    preset = options.preset.wire,
                    appVersion = session.sourceVersion(),
                    pages = pageCount(configuration),
                    apps = DikcizBackupContents.appsIn(configuration).size,
                    history = includeHistory && history.length() > 0,
                ),
            )
        }
        val plain = built.payload.toString()
            .toByteArray(Charsets.UTF_8)
        if (plain.size >
            MAXIMUM_ARCHIVE_BYTES -
            DikcizBackupCodec.HEADER_ALLOWANCE
        ) {
            DikcizNativeCommands.failure(
                "backup_too_large",
                "Backup exceeds 64 MiB encoded capacity",
            )
        }
        val bytes = try {
            DikcizBackupCodec.encrypt(plain, passphrase)
        } finally {
            plain.fill(0)
        }
        return Made(bytes, built.report, built.details)
    }

    private class Built(val payload: JSONObject, val report: JSONObject, val details: DikcizBackupIndex.Details)

    private class Made(val bytes: ByteArray, val report: JSONObject, val details: DikcizBackupIndex.Details)

    private fun pageCount(configuration: JSONObject): Int = configuration.optJSONObject("launcher")
        ?.optJSONObject("home")?.optJSONArray("pages")?.length() ?: 0

    private fun create(
        session: Session,
        request: JSONObject,
        passphrase: CharArray,
    ): JSONObject {
        val options = createOptions(request)
        val made = createBytesLocked(session, passphrase, options)
        val encoded = made.bytes
        val directory = File(root(session), ARCHIVE_DIRECTORY)
        if (!directory.isDirectory && !directory.mkdirs()) DikcizNativeCommands.failure("backup_storage_failed", "Cannot create backup directory")
        val destination = File(directory, UUID.randomUUID().toString() + ".dikciz-backup")
        atomicWrite(destination, encoded)
        DikcizBackupIndex.recordMade(session.filesDir, destination, made.details)
        return made.report
            .put("path", destination.absolutePath)
            .put("bytes", encoded.size)
            .put("sha256", DikcizBackupCodec.digest(encoded))
            .put("encrypted", true)
            .put("unknownItems", unknownItemsJson(session))
            .put(
                "message",
                "Tokens, keys and authorization settings " +
                    "never leave this device.",
            )
    }

    /**
     * Archived file rows for [source]: path + sha256, plus base64
     * data when [includeData] (snapshot) or hash-only when not
     * (current-revision read, streaming so status does not load
     * the whole tree into memory). Same traversal, symlink and
     * size bounds either way, so both describe the same archive.
     */
    private fun archiveFiles(source: File, includeData: Boolean): JSONArray {
        val rows = JSONArray()
        var bytes = 0L
        for (file in source.walkTopDown().onEnter {
            it == source || it.relativeTo(source).invariantSeparatorsPath.substringBefore('/') in ROOTS
        }) {
            val path = file.relativeTo(source).invariantSeparatorsPath
            if (path.isEmpty()) continue
            // Crash-orphaned atomic-write temps never enter an
            // archive (review B2), wherever in the tree they sit.
            if (file.isFile && DikcizAtomicFiles.isTemporaryFile(file)) {
                continue
            }
            val top = path.substringBefore('/')
            if (top !in ROOTS && path !in ROOT_FILES) continue
            if (isVolatileArchivePath(path) &&
                path.endsWith("/surface-state-v1.json")
            ) {
                continue
            }
            requireOrdinary(file, source)
            if (!file.isFile) continue
            validatePath(path, ROOTS)
            val length = file.length()
            bytes += length
            if (bytes > MAXIMUM_DATA_BYTES || rows.length() >= MAXIMUM_FILES) {
                DikcizNativeCommands.failure("backup_too_large", "Backup data exceeds 32 MiB or 4096 files")
            }
            val row = JSONObject().put("path", path)
            if (includeData) {
                val data = file.inputStream().use {
                    DikcizBackupCodec.readBounded(it)
                }
                if (data.size.toLong() != length) DikcizNativeCommands.failure("backup_changed", "A backup input changed while being read")
                row.put("sha256", DikcizBackupCodec.digest(data))
                    .put(
                        "data",
                        java.util.Base64.getEncoder()
                            .encodeToString(data),
                    )
            } else {
                val messageDigest = MessageDigest.getInstance("SHA-256")
                var count = 0L
                file.inputStream().use { input ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        count += read
                        if (count > MAXIMUM_DATA_BYTES) {
                            DikcizNativeCommands.failure("backup_too_large", "Backup data exceeds 32 MiB or 4096 files")
                        }
                        messageDigest.update(buffer, 0, read)
                    }
                }
                if (count != length) DikcizNativeCommands.failure("backup_changed", "A backup input changed while being read")
                row.put(
                    "sha256",
                    DikcizCanonicalJson.hex(messageDigest.digest()),
                )
            }
            rows.put(row)
        }
        return rows
    }

    /**
     * Pre-commit document gate (review A2): the store must
     * exist and the archive's documents must fit alongside
     * what is already indexed. Runs at preview and again in
     * restore before the checkpoint, so the post-marker
     * apply cannot fail deterministically on capacity or
     * store availability. A concurrent index writer filling
     * the store between this check and the apply can still
     * defer the finish until space frees; it cannot strand
     * a mix the check could have foreseen.
     */
    private fun validateDocumentRestore(
        session: Session,
        documents: List<DikcizBackupV3.SearchDocument>,
    ) {
        if (documents.isEmpty()) return
        val store = session.documentStore()
            ?: DikcizNativeCommands.failure(
                "backup_documents_unavailable",
                "Search documents cannot be restored here",
            )
        store.checkRestoreCapacity(documents)
    }

    /**
     * Preview of an archive the owner picked in Android's file picker (first-run restore). The bytes come straight
     * from the picker, so the file tools stay closed to private storage. In-process owner UI only, never a command.
     */
    fun previewOwnerPick(context: Context, bytes: ByteArray, passphrase: CharArray): JSONObject {
        if (passphrase.size !in 12..1024) DikcizNativeCommands.invalid("Use a backup passphrase with 12 to 1024 characters")
        val session = session(context)
        return synchronized(backupLock) {
            recoverLocked(session)
            // Recovery has run, so no checkpoint still needs the earlier stage.
            ownerPreviewId?.let { File(work(session), "previews/$it").deleteRecursively() }
            var parsed: DikcizBackupV3.Parsed? = null
            val preview = previewBytes(session, bytes, passphrase) { parsed = it }
            // What the owner's preview screen shows on top of the command's answer.
            val opened = checkNotNull(parsed)
            ownerPreviewId = preview.getString("previewId")
            preview.put("madeAt", opened.createdAt)
                .put("appVersion", opened.sourceVersion)
                .put("apps", JSONArray(DikcizBackupContents.appsIn(opened.configuration).sorted()))
        }
    }

    /** The owner opened an archive kept in the home: remember what is in it for the list. */
    fun noteOpened(context: Context, archive: File, preview: JSONObject) {
        DikcizBackupIndex.recordOpened(
            context.filesDir,
            archive,
            DikcizBackupIndex.Details(
                madeAt = preview.optLong("madeAt"),
                preset = preview.optString("preset"),
                appVersion = preview.optString("appVersion"),
                pages = preview.optInt("pages"),
                apps = preview.optJSONArray("apps")?.length() ?: 0,
                history = preview.optBoolean("includesHistory"),
            ),
        )
    }

    /** Where this install keeps the archives it makes. */
    fun archiveDirectory(context: Context): File = File(root(session(context)), ARCHIVE_DIRECTORY)

    /**
     * The live Home for merging and counting, or null when there is none. Reading a missing Home would write the
     * starter, which preview and restore must never do.
     */
    private fun liveDocumentOrNull(session: Session): JSONObject? = runCatching {
        session.store().takeIf { it.hasExistingConfiguration() }?.readConfigurationDocument()
    }.getOrNull()

    /**
     * The home's own `backups/` archives stay previewable when the home is in private storage, which the file
     * tools refuse. Only a direct child with the backup extension, after links are resolved.
     */
    private fun ownArchive(session: Session, path: String): File? {
        val requested = File(path)
        if (!requested.isAbsolute || requested.extension !in DikcizBackupIndex.EXTENSIONS) return null
        val resolved = requested.canonicalFile
        val archives = File(root(session), ARCHIVE_DIRECTORY).canonicalFile
        return resolved.takeIf { it.parentFile == archives && it.extension in DikcizBackupIndex.EXTENSIONS }
    }

    private fun preview(session: Session, request: JSONObject, passphrase: CharArray): JSONObject {
        val path = request.getString("path")
        val file = ownArchive(session, path) ?: DikcizFileCommands.file(JSONObject().put("path", path))
        if (!file.isFile || file.length() > MAXIMUM_ARCHIVE_BYTES) DikcizNativeCommands.invalid("Invalid or oversized backup")
        val bytes = file.inputStream().use {
            DikcizBackupCodec.readBounded(it)
        }
        return previewBytes(session, bytes, passphrase)
    }

    // detekt: cleanup-rethrow - any staging failure must delete the stage before propagating
    @Suppress("TooGenericExceptionCaught")
    private fun previewBytes(
        session: Session,
        bytes: ByteArray,
        passphrase: CharArray,
        onParsed: (DikcizBackupV3.Parsed) -> Unit = {},
    ): JSONObject {
        if (bytes.size > MAXIMUM_ARCHIVE_BYTES) DikcizNativeCommands.invalid("Backup exceeds 64 MiB")
        val plain = DikcizBackupCodec.decrypt(bytes, passphrase)
        val snapshot = try {
            JSONObject(plain.toString(Charsets.UTF_8))
        } finally {
            plain.fill(0)
        }
        val parsed = DikcizBackupV3.parsePayload(snapshot)
        onParsed(parsed)
        val version = parsed.version
        // Capacity/availability refusal happens at preview,
        // before staging or cleanup touches anything, and
        // again in restore before the checkpoint: a
        // deterministic document failure must never be
        // discovered after the committed marker (review A2).
        validateDocumentRestore(session, parsed.documents)
        // Transform before staging: share restores keep this
        // phone's learning/widget state; provider widgets keep
        // their system ID only under the WINDOW §2.5 rule,
        // otherwise they become disconnected reconnect tiles.
        val liveConfiguration = liveDocumentOrNull(session)
        var stagedConfiguration =
            DikcizBackupV3.copyJson(parsed.configuration)
        if (parsed.preset == DikcizBackupV3.Preset.SHARE &&
            liveConfiguration != null
        ) {
            stagedConfiguration = DikcizBackupV3.mergeLiveLearning(
                liveConfiguration, stagedConfiguration,
            )
        }
        val preRestoreWidgets = liveConfiguration?.let {
            DikcizBackupV3.providerWidgetsIn(it)
        }.orEmpty()
        val reconnectWidgets =
            DikcizBackupV3.invalidateProviderWidgets(
                stagedConfiguration, preRestoreWidgets,
            ) { appWidgetID, provider ->
                session.hostOwns(appWidgetID, provider)
            }
        val id = UUID.randomUUID().toString()
        val previewRoot = File(work(session), "previews")
        // Belt and braces behind the executeLocked recovery
        // gate: cleanup never deletes the stage a pending
        // checkpoint still references (review A3).
        val checkpointID = runCatching {
            JSONObject(
                readAtomicBounded(
                    File(work(session), "restore.json"), 1024,
                ).toString(Charsets.UTF_8),
            ).optString("id")
        }.getOrNull()
        previewRoot.listFiles()?.filter {
            it.isDirectory && ID.matches(it.name) &&
                it.name != checkpointID
        }?.forEach { previous ->
            val metadata = File(previous, "preview.json")
            if (!metadata.exists() || System.currentTimeMillis() - metadata.lastModified() > PREVIEW_LIFETIME) {
                previous.deleteRecursively()
            }
        }
        if ((previewRoot.listFiles()?.size ?: 0) >= 4) DikcizNativeCommands.failure("backup_preview_capacity", "At most four restore previews can be staged")
        val stage = File(previewRoot, id)
        if (!stage.mkdirs()) DikcizNativeCommands.failure("backup_storage_failed", "Cannot stage backup")
        try {
            val files = parsed.files
            if (files.length() > MAXIMUM_FILES) DikcizNativeCommands.invalid("Too many backup files")
            var total = 0L
            val paths = mutableSetOf<String>()
            // Stage under the current directory name. Staging as
            // legacy "Dikciz" let the staged store rename the tree
            // to "Frecency" during validation while restore copied
            // from the hardcoded legacy path (P0-1 silent wipe).
            val public = File(
                stage,
                "root/" + HomeConfigStore.CONFIGURATION_DIRECTORY_NAME,
            )
            if (!public.mkdirs()) DikcizNativeCommands.failure("backup_storage_failed", "Cannot stage home")
            for (index in 0 until files.length()) {
                val entry = files.getJSONObject(index)
                if (entry.keys().asSequence().toSet() != setOf("path", "sha256", "data")) DikcizNativeCommands.invalid("Invalid file manifest")
                val path = entry.getString("path")
                if (DikcizBackupV3.isLegacyIgnoredPath(path)) continue
                // Archives written before the B2 fix can carry
                // crash-orphaned atomic-write temps; never stage
                // (and therefore never restore) them.
                if (DikcizAtomicFiles.isTemporaryName(
                        path.substringAfterLast('/'),
                    )
                ) continue
                validatePath(path, if (version >= 2) ROOTS else LEGACY_ROOTS)
                if (!paths.add(path)) DikcizNativeCommands.invalid("Duplicate backup path")
                var data = DikcizBackupV3.decodeBase64(
                    entry.getString("data"),
                )
                total += data.size
                if (total > MAXIMUM_DATA_BYTES ||
                    DikcizBackupCodec.digest(data) !=
                    entry.getString("sha256")
                ) {
                    DikcizNativeCommands.invalid(
                        "Invalid backup file bytes",
                    )
                }
                data = if (path == "config.json" ||
                    path.startsWith("pages/") &&
                    path.endsWith(".json")
                ) {
                    transformStagedJson(
                        data, parsed, preRestoreWidgets, session,
                    )
                } else {
                    data
                }
                val output = File(public, path)
                if (!output.parentFile!!.isDirectory && !output.parentFile!!.mkdirs()) DikcizNativeCommands.failure("backup_storage_failed", "Cannot stage backup file")
                atomicWrite(output, data)
            }
            if ("config.json" !in paths) DikcizNativeCommands.invalid("Backup has no home manifest")
            // Stage v3 sections beside the tree so crash
            // recovery can finish the apply without the
            // passphrase or the archive.
            if (version == 3) {
                stageV3Sections(stage, parsed, reconnectWidgets)
            }
            val stagedStore = session.stagedStore(File(stage, "root"))
            // P1.5 RB8: preview validates the archive strictly in
            // staging; live quarantine does not block preview.
            // DW-1: the staged load is pure for migration: a
            // legacy categories widget drops in memory and is
            // counted for the preview answer, but nothing is
            // archived and the staged tree keeps the raw widget
            // file until restore decides. Preview never writes
            // the migration archive or the live tree.
            val stagedLoad = stagedStore.loadOrCreateWithMigration(
                ConfigParseMode.STRICT,
            )
            val configuration = stagedLoad.configuration
            if (stagedStore.configurationDocument(configuration).toString() != stagedConfiguration.toString()) {
                // JSON key order is not significant; compare a
                // normalized round trip through the pure parser,
                // with the same migration applied in memory.
                val normalizedParsed =
                    stagedStore.validateConfigurationDocumentWithMigration(
                        stagedConfiguration,
                    )
                val normalized =
                    DikcizCategoriesWidgetMigration.applyMigration(
                        normalizedParsed.configuration,
                        normalizedParsed.migration,
                    )
                if (!stagedStore.hasSameSerializedConfiguration(configuration, normalized)) DikcizNativeCommands.invalid("Backup manifest and assembled home disagree")
            }
            val checksum = DikcizBackupCodec.digest(bytes)
            val metadata = JSONObject().put("id", id).put("sha256", checksum).put("createdAt", System.currentTimeMillis())
                .put("files", files.length()).put("bytes", total).put("pages", configuration.pages.size)
                .put("widgets", configuration.pages.sumOf { it.widgets.size })
                .put(
                    DikcizCategoriesWidgetMigration.MIGRATED_COUNT_KEY,
                    stagedLoad.migration.migratedCategoriesWidgets,
                )
                .put("legacyChatIgnored", parsed.legacySectionsIgnored)
                .put("version", version)
                .put("preset", parsed.preset.wire)
                .put("includesHistory", parsed.includesHistory)
                .put("historyFiles", parsed.history.length())
                .put(
                    "targetHasHistory",
                    DikcizBackupRestore.hasHistory(session.filesDir),
                )
                .put("searchDocuments", parsed.documents.size)
                .put(
                    "checklist",
                    DikcizBackupManifest.checklist(parsed.manifest),
                )
                .put(
                    "omitted",
                    JSONObject()
                        .put(
                            "documentUris",
                            parsed.omitted.documentUris,
                        )
                        .put(
                            "documentPayloads",
                            parsed.omitted.documentPayloads,
                        ),
                )
                .put("reconnectWidgets", reconnectWidgets)
                .put("sourcePackage", parsed.sourcePackage)
                .put("configurationRevision", archiveRevision(
                    parsed.configuration,
                    parsed.files,
                ))
                // Live quarantined count for the phone-UI restore
                // confirm (RB8); restore archives them first.
                .put(
                    "liveQuarantinedCount",
                    runCatching {
                        // Only an existing Home is read: loading would create the starter where there is none.
                        session.store().takeIf { it.hasExistingConfiguration() }
                            ?.loadOrCreate()?.quarantineReport?.items?.size ?: 0
                    }.getOrDefault(0),
                )
            atomicWrite(File(stage, "preview.json"), metadata.toString().toByteArray(Charsets.UTF_8))
            return metadata.put("previewId", id).put("state", "ready_for_confirmation")
                .put("message", "Restore replaces home. Authorization settings, tokens and listener addresses on this phone stay unchanged; the checklist names what to set up again. Restored widgets stay inactive unless activateAutomation=true.")
        } catch (exception: Exception) {
            stage.deleteRecursively()
            throw exception
        }
    }

    private fun stageV3Sections(
        stage: File,
        parsed: DikcizBackupV3.Parsed,
        reconnectWidgets: Int,
    ) {
        for (index in 0 until parsed.history.length()) {
            val row = parsed.history.getJSONObject(index)
            val name = row.getString("name")
            val target = File(stage, "history/$name")
            target.parentFile?.mkdirs()
            atomicWrite(
                target,
                DikcizBackupV3.decodeBase64(row.getString("data")),
            )
        }
        val documents = JSONArray().apply {
            parsed.documents.forEach { document ->
                put(
                    JSONObject()
                        .put("collection", document.collection)
                        .put("id", document.id)
                        .put("title", document.title)
                        .put("text", document.text)
                        .put("aliases", document.aliases)
                        .put("uri", document.uri)
                        .put("readOnly", document.readOnly),
                )
            }
        }
        val v3 = JSONObject()
            .put("preset", parsed.preset.wire)
            .put("includesHistory", parsed.includesHistory)
            .put("searchDocuments", documents)
            .put(
                "reEnrolmentManifest",
                DikcizBackupManifest.toJson(parsed.manifest),
            )
            .put(
                "omitted",
                JSONObject()
                    .put(
                        "documentUris",
                        parsed.omitted.documentUris,
                    )
                    .put(
                        "documentPayloads",
                        parsed.omitted.documentPayloads,
                    ),
            )
            .put("reconnectWidgets", reconnectWidgets)
        atomicWrite(
            File(stage, "v3.json"),
            v3.toString().toByteArray(Charsets.UTF_8),
        )
    }

    /**
     * Page/widget JSON files carry the same provider
     * appWidgetId as the configuration document; apply the
     * same keep/invalidate decision so the two never
     * disagree after restore.
     */
    private fun transformStagedJson(
        data: ByteArray,
        parsed: DikcizBackupV3.Parsed,
        preRestore: List<Triple<String, String, Int>>,
        session: Session,
    ): ByteArray {
        var json = runCatching {
            JSONObject(data.toString(Charsets.UTF_8))
        }.getOrNull() ?: return data
        if (parsed.preset == DikcizBackupV3.Preset.SHARE) {
            val live = liveDocumentOrNull(session)
            if (live != null) {
                json = DikcizBackupV3.mergeLiveLearning(live, json)
            }
        }
        val invalidated =
            DikcizBackupV3.invalidateProviderWidgets(
                json, preRestore,
            ) { appWidgetID, provider ->
                session.hostOwns(appWidgetID, provider)
            }
        // Re-encode only when something actually changed:
        // untouched files stay byte-identical, which X-1
        // (S2 == S1) depends on.
        val original = runCatching {
            JSONObject(data.toString(Charsets.UTF_8))
        }.getOrNull()
        val changed = invalidated > 0 ||
            original == null ||
            DikcizCanonicalJson.canonicalize(json) !=
            DikcizCanonicalJson.canonicalize(original)
        return if (changed) {
            json.toString().toByteArray(Charsets.UTF_8)
        } else {
            data
        }
    }

    // detekt: cleanup-rethrow - any restore failure must roll back before propagating
    @Suppress("TooGenericExceptionCaught")
    private fun restore(session: Session, request: JSONObject, actor: DikcizActor?): JSONObject {
        val id = request.getString("previewId")
        if (!ID.matches(id) || request.opt("confirm") != true) DikcizNativeCommands.invalid("A previewId and confirm=true are required")
        // activateAutomation is an explicit owner activation request:
        // a scoped/widget/custom/unknown actor asking for it is
        // denied before anything is restored, never silently ignored.
        val activateAutomation = request.optBoolean("activateAutomation", false)
        if (activateAutomation && !DikcizActorContext.mayActivate(actor ?: DikcizActorContext.current())) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "Only the owner can restore with activateAutomation=true",
            )
        }
        val stage = File(work(session), "previews/" + id)
        val metadataFile = File(stage, "preview.json")
        if (!atomicExists(metadataFile)) DikcizNativeCommands.failure("backup_preview_missing", "Preview is missing or expired")
        val metadata = JSONObject(readAtomicBounded(metadataFile, 65536).toString(Charsets.UTF_8))
        if (System.currentTimeMillis() - metadata.getLong("createdAt") > PREVIEW_LIFETIME) {
            stage.deleteRecursively()
            DikcizNativeCommands.failure("backup_preview_expired", "Preview expired. Preview the archive again.")
        }
        if (request.getString("sha256") != metadata.getString("sha256")) DikcizNativeCommands.invalid("Confirm the exact preview checksum")
        // Capture the exact staged directory the preview validated
        // (resolving a legacy-named stage by rename if needed) and
        // fail closed before touching the live tree if it is gone
        // or invalid. loadOrCreate() on a missing stage would seed
        // a starter and restore that over the owner's home.
        val stagedStore = session.stagedStore(File(stage, "root"))
        val stagedDirectory = stagedStore.configurationDirectory
        requireStagedSource(stagedDirectory)
        // Re-check document capacity/availability now, not
        // only at preview: the index may have filled since,
        // and this refusal must land before the checkpoint
        // and marker, with no live byte changed (review A2).
        validateDocumentRestore(
            session,
            readStageV3(stage)?.documents.orEmpty(),
        )
        val store = session.store()
        return store.withConfigurationLock {
            // P1.5 RB8 Class C: restoring over a quarantined live
            // tree discards broken raw data, so it is owner-only
            // and archives the live raw first. confirm=true plus
            // the UI count are the explicit discard signal.
            // A restore into an install with no Home must not create one first: a kill before the commit marker
            // would leave the starter behind, looking like the restored Home.
            val emptyHome = !store.hasExistingConfiguration()
            val liveQuarantined = runCatching { if (emptyHome) null else store.loadOrCreate() }
                .getOrNull()
                ?.takeIf { !it.quarantineReport.isEmpty }
            if (liveQuarantined != null) {
                val effective = (actor ?: DikcizActorContext.current())
                    ?.effective
                if (effective?.isOwner != true) {
                    DikcizNativeCommands.failure(
                        "owner_required_to_discard_quarantine",
                        "Restoring over " +
                            "${liveQuarantined.quarantineReport.items.size} " +
                            "quarantined item(s) requires owner authority",
                    )
                }
                store.archiveQuarantined(
                    liveQuarantined,
                    "backup-restore",
                )
            }
            val rollback = File(work(session), "rollback/" + id)
            if (!rollback.mkdirs()) DikcizNativeCommands.failure("backup_storage_failed", "Cannot prepare restore rollback")
            // Removed roots (scripts/automation) are never replaced:
            // existing on-disk directories stay untouched.
            val roots = ROOTS
            copyPublic(root(session), rollback, roots)
            val v3 = readStageV3(stage)
            val isV3 = metadata.optInt("version", 1) >= 3
            // History choice (WINDOW §2.8): a phone that
            // already has usage history keeps it by default;
            // never mixed, because launches would count twice.
            val targetHasHistory =
                DikcizBackupRestore.hasHistory(session.filesDir)
            val applyHistory = isV3 &&
                v3?.includesHistory == true &&
                (!targetHasHistory ||
                    request.optBoolean("replaceHistory", false))
            if (isV3) {
                DikcizBackupRestore.snapshotHistory(
                    session.filesDir, rollback,
                )
                if (v3?.preset == DikcizBackupV3.Preset.SHARE) {
                    DikcizBackupRestore.preserveLiveSharePaths(
                        root(session), stagedDirectory,
                    )
                }
            }
            val committedMarker = File(work(session), COMMITTED_MARKER_FILE)
            DikcizAtomicFiles.delete(committedMarker)
            val checkpoint = File(work(session), "restore.json")
            atomicWrite(
                checkpoint,
                JSONObject().put("id", id).apply {
                    if (emptyHome) put(KEY_EMPTY_HOME, true)
                    when {
                        isV3 -> {
                            put("version", 3)
                            put("applyHistory", applyHistory)
                        }
                        metadata.optInt("version", 1) == 2 ->
                            put("version", 2)
                    }
                }.toString().toByteArray(Charsets.UTF_8),
            )
            var migratedCategoriesWidgets = metadata.optInt(
                DikcizCategoriesWidgetMigration.MIGRATED_COUNT_KEY, 0,
            )
            try {
                DikcizBackupRestore.crashPoint("afterCheckpoint")
                // DW-1: archive legacy categories widgets from
                // the staged tree into live private storage and
                // prune the stage before the commit marker, so
                // the applied tree, crash recovery and the undo
                // after-document all see the migrated home and
                // launcher.categories survives verbatim (full
                // preset). A retry after a crash here finds the
                // stage already pruned and keeps the preview
                // count from the metadata.
                val stagedLoad = stagedStore.loadOrCreateWithMigration(
                    ConfigParseMode.STRICT,
                )
                // D29-8 restore stamp: stamped keeps its
                // state (notice done), unstamped gets an
                // offer. Written into the stage before the
                // journal after-document is read, so undo,
                // crash recovery and the applied tree agree.
                // Preview never reaches here and changes
                // nothing live. A share restore is the
                // exception: its stage already carries this
                // phone's live stamp (mergeLiveLearning), so
                // a pending notice or offer must survive
                // exactly as it was, not be marked done.
                val isShareRestore =
                    v3?.preset == DikcizBackupV3.Preset.SHARE
                val restoredConfiguration =
                    if (isShareRestore) {
                        stagedLoad.configuration
                    } else {
                        DikcizSmartDefaultsMigration.restored(
                            stagedLoad.configuration,
                        )
                    }
                if (restoredConfiguration !=
                    stagedLoad.configuration
                ) {
                    stagedStore.save(
                        restoredConfiguration,
                        DikcizUndoContext.system(
                            "smartDefaultsRestore",
                            skipJournalReason = "migration",
                        ),
                    )
                }
                if (!stagedLoad.migration.isEmpty) {
                    DikcizCategoriesWidgetMigration.archiveDroppedWidgets(
                        session.filesDir,
                        stagedLoad.migration,
                    )
                    stagedStore.save(
                        restoredConfiguration,
                        DikcizUndoContext.system(
                            "categoriesWidgetMigration",
                            skipJournalReason = "migration",
                        ),
                    )
                    migratedCategoriesWidgets = maxOf(
                        migratedCategoriesWidgets,
                        stagedLoad.migration.migratedCategoriesWidgets,
                    )
                }
                // Journal the pre-restore configuration document before
                // replacing the public tree (§3.4). Scope is partial:
                // themes/fonts/wallpapers/widget-library/custom-app
                // runtime changed by the restore are not in the
                // pre-image and undo reports that.
                val undoActor = actor ?: DikcizActorContext.current()
                val undoContext = DikcizUndoContext.fromActor(
                    undoActor, TYPE_RESTORE,
                    summary = "Backup restore",
                    allowWithoutUndo = request.optBoolean("allowWithoutUndo", false),
                )
                val beforeDocument = store.currentDocumentOrNull()
                val afterDocument = stagedStore.configurationDocument(
                    stagedStore.loadOrCreate(ConfigParseMode.STRICT),
                )
                val undoEntry = if (beforeDocument != null &&
                    DikcizCanonicalJson.structuralRevision(beforeDocument) !=
                    DikcizCanonicalJson.structuralRevision(afterDocument)
                ) {
                    try {
                        DikcizUndo.attach(session.filesDir).prepare(
                            undoContext, beforeDocument,
                            DikcizCanonicalJson.structuralRevision(afterDocument),
                        )
                    } catch (exception: DikcizUndoException) {
                        if (exception.code == "undo_unavailable" && undoContext.owner &&
                            undoContext.allowWithoutUndo
                        ) {
                            null
                        } else {
                            throw DikcizAutomationRequestException(
                                exception.code, exception.message.orEmpty(),
                                cause = exception,
                            )
                        }
                    }
                } else {
                    null
                }
                if (isV3) {
                    // Commit point first (WINDOW §2.8): the
                    // marker lands before any live byte
                    // changes; the apply after it is
                    // idempotent and recovery finishes it.
                    atomicWrite(committedMarker, JSONObject().put("id", id).toString().toByteArray(Charsets.UTF_8))
                    DikcizBackupRestore.crashPoint("afterMarker")
                    finishCommittedRestore(
                        session, id, applyHistory,
                    )
                } else {
                    withRestoreOwner {
                        replacePublic(session, stagedDirectory, roots)
                        store.loadOrCreate()
                    }
                    atomicWrite(committedMarker, JSONObject().put("id", id).toString().toByteArray(Charsets.UTF_8))
                }
                undoEntry?.let {
                    DikcizUndo.attach(session.filesDir)
                        .mark(it, DikcizUndoJournal.STATE_COMMITTED)
                    DikcizUndo.suppressedExternalRevision = it.afterRevision
                }
                DikcizAtomicFiles.delete(checkpoint)
                DikcizAtomicFiles.delete(committedMarker)
                var activatedUnits = emptyList<String>()
                if (activateAutomation) {
                    // Explicit owner activation after restore: pin the
                    // restored units and report exactly which. Without
                    // the flag, restored content stays inactive pending
                    // explicit re-activation.
                    val units = DikcizActivationPins.configurationUnits(store.loadOrCreate()).values
                    val liveContext = session.context
                        ?: DikcizNativeCommands.failure(
                            "backup_restore_failed",
                            "Widget activation requires the phone UI",
                        )
                    activatedUnits = DikcizActivationPins.activate(
                        liveContext, actor ?: DikcizActorContext.current(), units,
                    )
                }
                rollback.deleteRecursively()
                stage.deleteRecursively()
                JSONObject().put("state", "restored").put("sha256", metadata.getString("sha256"))
                    .put("sourcePackage", metadata.optString("sourcePackage"))
                    .put("preset", v3?.preset?.wire ?: "full")
                    .put("historyApplied", applyHistory)
                    .put(
                        "historyKept",
                        isV3 && v3?.includesHistory == true &&
                            !applyHistory,
                    )
                    .put(
                        "searchDocumentsRestored",
                        v3?.documents?.size ?: 0,
                    )
                    .put(
                        "reconnectWidgets",
                        v3?.reconnectWidgets ?: 0,
                    )
                    .put(
                        "checklist",
                        DikcizBackupManifest.checklist(
                            v3?.manifest.orEmpty(),
                        ),
                    )
                    .put(
                        "quarantinedDiscarded",
                        liveQuarantined?.quarantineReport?.items?.size ?: 0,
                    )
                    .put(
                        DikcizCategoriesWidgetMigration.MIGRATED_COUNT_KEY,
                        migratedCategoriesWidgets,
                    )
                    .put("automationActivated", activateAutomation)
                    .put("activatedUnits", JSONArray(activatedUnits))
                    .put("undoId", undoEntry?.undoId ?: JSONObject.NULL)
                    .put(
                        "undoScope",
                        "configuration document only; themes/fonts/wallpapers/" +
                            "widget-library/custom-app runtime are not restored by undo",
                    )
            } catch (exception: Exception) {
                val committed =
                    committedRestoreID(committedMarker) == id
                // Recovery re-running the same finish path
                // must not mask the original failure; attach
                // it as suppressed instead (review A2).
                try {
                    recoverLocked(session)
                } catch (recovery: Exception) {
                    exception.addSuppressed(recovery)
                }
                if (!committed) runCatching {
                    // Rollback restored the previous tree: the prepared
                    // entry never landed.
                    DikcizUndo.attach(session.filesDir).entries()
                        .filter {
                            it.state == DikcizUndoJournal.STATE_PREPARED &&
                                it.commandType == TYPE_RESTORE
                        }
                        .forEach {
                            DikcizUndo.attach(session.filesDir)
                                .mark(it, DikcizUndoJournal.STATE_ABORTED)
                        }
                }
                throw exception
            }
        }
    }

    /**
     * Fail-closed pre-delete guard (P0-1): the staged source must
     * exist and contain a parseable config.json before anything in
     * the live tree is deleted.
     */
    private fun requireStagedSource(source: File, code: String = "backup_preview_missing") {
        val manifest = File(source, "config.json")
        // Bounded read (review NB5): a staged config can be tens
        // of MiB from a 64 MiB archive; the guard must not OOM
        // proving the tree it is about to protect. The cap is the
        // configuration document recovery limit.
        val valid = source.isDirectory && manifest.isFile &&
            manifest.length() in 1..MAXIMUM_STAGED_CONFIG_BYTES &&
            runCatching {
                JSONObject(
                    DikcizAtomicFiles.readBounded(
                        manifest,
                        MAXIMUM_STAGED_CONFIG_BYTES.toInt(),
                    ).toString(Charsets.UTF_8),
                )
            }.isSuccess
        if (!valid) {
            DikcizNativeCommands.failure(
                code,
                "Staged backup is missing or damaged. Preview the archive again.",
            )
        }
    }

    private fun replacePublic(
        session: Session,
        source: File,
        roots: Set<String> = ROOTS,
        guardCode: String = "backup_preview_missing",
        requireConfiguration: Boolean = true,
    ) {
        if (requireConfiguration) requireStagedSource(source, guardCode)
        val destination = root(session)
        for (name in roots + ROOT_FILES) {
            val old = File(destination, name)
            if (old.exists()) {
                requireOrdinary(old, destination)
                old.walkTopDown().forEach { requireOrdinary(it, destination) }
                if (!old.deleteRecursively()) DikcizNativeCommands.failure("backup_restore_failed", "Could not replace previous home data")
            }
        }
        copyPublic(source, destination, roots)
    }

    private fun copyPublic(source: File, destination: File, roots: Set<String> = ROOTS) {
        if (!destination.isDirectory && !destination.mkdirs()) DikcizNativeCommands.failure("backup_storage_failed", "Cannot prepare restore destination")
        for (name in roots + ROOT_FILES) {
            val input = File(source, name)
            if (!input.exists()) continue
            input.walkTopDown().forEach { requireOrdinary(it, source) }
            if (input.isDirectory) {
                // Copy file by file so crash-orphaned atomic-write
                // temps are never carried into the restored (or
                // rollback) tree (review B2).
                val targetRoot = File(destination, name)
                input.walkTopDown().forEach { entry ->
                    if (entry == input) return@forEach
                    if (entry.isFile &&
                        DikcizAtomicFiles.isTemporaryFile(entry)
                    ) {
                        return@forEach
                    }
                    val target = File(
                        targetRoot,
                        entry.relativeTo(input).path,
                    )
                    if (entry.isDirectory) {
                        if (!target.isDirectory && !target.mkdirs()) {
                            DikcizNativeCommands.failure("backup_storage_failed", "Could not copy a complete home backup")
                        }
                    } else {
                        target.parentFile?.mkdirs()
                        try {
                            entry.copyTo(target, overwrite = false)
                        } catch (exception: java.io.IOException) {
                            DikcizNativeCommands.failure(
                                "backup_storage_failed",
                                "Could not copy a complete home backup: " +
                                    exception.message.orEmpty(),
                            )
                        }
                    }
                }
                if (!targetRoot.isDirectory && !targetRoot.mkdirs()) {
                    DikcizNativeCommands.failure("backup_storage_failed", "Could not copy a complete home backup")
                }
            } else input.copyTo(File(destination, name), overwrite = false)
        }
    }

    /**
     * [file] sits under [root] and no link lies between them. The root itself may be reached through one: Android
     * gives private storage as /data/user/0/..., which is a link to /data/data/....
     */
    private fun requireOrdinary(file: File, root: File) {
        val canonicalRoot = root.canonicalFile
        val canonical = file.canonicalFile
        val expected = File(canonicalRoot, file.absoluteFile.relativeTo(root.absoluteFile).path)
        if (canonical != expected || !canonical.toPath().startsWith(canonicalRoot.toPath())) {
            DikcizNativeCommands.invalid("Backup data must not contain symbolic links or escaped paths")
        }
    }

    private fun validatePath(path: String, roots: Set<String>) {
        val parts = path.split('/')
        if (path.toByteArray(Charsets.UTF_8).size > MAXIMUM_PATH_BYTES || parts.any { it.isEmpty() || it == "." || it == ".." || it.any(Char::isISOControl) } ||
            '\\' in path || (path !in ROOT_FILES && parts.first() !in roots)) DikcizNativeCommands.invalid("Unsafe backup path")
    }

    private fun atomicWrite(destination: File, data: ByteArray) {
        DikcizAtomicFiles.write(destination, data)
    }

    private fun text(size: Int) = JSONObject().put("type", "string").put("maxLength", size)
    private val PASSWORD = text(1024).put("minLength", 12).put("description", "Backup encryption passphrase. Never log or put it in prompts.")
    private val BOOLEAN = JSONObject().put("type", "boolean").put("default", false)
    val DEFINITIONS = listOf(
        DikcizNativeCommands.Definition(TYPE_CREATE, "frecency_backup_create", "Create an AES-GCM encrypted backup v3. preset full (default) includes home, widget files and search documents, plus usage history unless includeHistory=false, and a names-and-counts re-enrolment manifest. preset share is an allowlist layout with no history, documents, learning data or widget state; wallpaper only with includeWallpaper=true. Tokens, keys and authorization settings never leave the device. Passphrase required. Requires the matching explicit operation grant for scoped remote clients.",
            mapOf(
                "passphrase" to PASSWORD,
                "preset" to JSONObject().put("type", "string")
                    .put("enum", JSONArray(listOf("full", "share")))
                    .put("default", "full"),
                "includeHistory" to JSONObject()
                    .put("type", "boolean").put("default", true),
                "includeWallpaper" to BOOLEAN,
            ), setOf("passphrase"), readOnly = false),
        DikcizNativeCommands.Definition(TYPE_PREVIEW, "frecency_backup_preview", "Decrypt and validate an archive into protected staging without replacing current state. Returns counts, previewId and sha256 for explicit restore confirmation. A legacy categories widget in the archive is counted in migratedCategoriesWidgets and will be migrated on restore; preview writes no migration archive and does not touch the live home. Preview expires after 15 minutes. Requires the matching explicit operation grant for scoped remote clients.",
            mapOf("path" to text(4096), "passphrase" to PASSWORD), setOf("path", "passphrase"), readOnly = false),
        DikcizNativeCommands.Definition(TYPE_RESTORE, "frecency_backup_restore", "Replace home from a validated preview, with rollback recovery and an undo-journal entry for the previous configuration document (partial scope: assets and custom-app runtime are not in the undo pre-image; owner allowWithoutUndo proceeds when the pre-image exceeds the journal cap). A legacy chat section in an older archive is ignored. Requires previewId, exact sha256 and confirm=true. Restored widgets remain inactive unless activateAutomation=true. Imported pending or claimed app timers always require review; active alerts and native sessions are not resumed. Authorization state on this phone is never changed by restore; the response checklist names what to set up again. Usage history in the archive replaces this phone's only with replaceHistory=true when this phone already has history. A legacy categories widget in the archive is dropped and archived to private storage before applying, launcher.categories is preserved, grouped drawer browsing is enabled when an enabled widget migrated and no browse mode was chosen, and the count is reported as migratedCategoriesWidgets.",
            mapOf("previewId" to text(36), "sha256" to text(64), "confirm" to BOOLEAN, "activateAutomation" to BOOLEAN, "allowWithoutUndo" to BOOLEAN, "replaceHistory" to BOOLEAN),
            setOf("previewId", "sha256", "confirm"), readOnly = false),
        DikcizNativeCommands.Definition(TYPE_LIST, "frecency_backups_list", "List encrypted archive paths and metadata without reading contents. Requires the matching explicit operation grant for scoped remote clients.",
            mapOf("limit" to JSONObject().put("type", "integer").put("minimum", 1).put("maximum", 200),
                "offset" to JSONObject().put("type", "integer").put("minimum", 0).put("maximum", 1000000))),
    )
    val TYPES = setOf(TYPE_CREATE, TYPE_PREVIEW, TYPE_RESTORE, TYPE_LIST)
}
