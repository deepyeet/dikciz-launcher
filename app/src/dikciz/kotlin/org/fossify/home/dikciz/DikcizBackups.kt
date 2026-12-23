package org.fossify.home.dikciz

import android.content.Context
import java.util.Base64
import java.io.File
import java.io.InputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONArray
import org.json.JSONObject

/** Encrypted portable snapshots. Restore preserves listener configuration and remote credentials. */
internal object DikcizBackups {
    const val TYPE_CREATE = "backupCreate"
    const val TYPE_PREVIEW = "backupPreview"
    const val TYPE_RESTORE = "backupRestore"
    const val TYPE_LIST = "backupsList"
    private const val WORK_DIRECTORY = "backup-work"
    private const val COMMITTED_MARKER_FILE = "restore-committed.json"
    private const val ARCHIVE_DIRECTORY = "backups"
    private const val MAXIMUM_ARCHIVE_BYTES = 67108864
    private const val MAXIMUM_DATA_BYTES = 33554432L
    private const val MAXIMUM_FILES = 4096
    private const val MAXIMUM_PATH_BYTES = 2048
    private const val MAXIMUM_STAGED_CONFIG_BYTES = 8_388_608L
    private const val PREVIEW_LIFETIME = 900000L
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val KEY_BITS = 256
    private const val TAG_BITS = 128
    private const val KDF_ITERATIONS = 600000
    private val MAGIC = "DIKCIZB1".toByteArray(Charsets.US_ASCII)
    private val RANDOM = SecureRandom()
    private val LEGACY_ROOTS = setOf("pages", "scripts", "widget-library", "themes", "fonts", "wallpapers", "automation")
    // "apps" (custom-app runtime, removed in 0.53), "assistant"
    // (skills/agents/rules library, removed in 0.96) and
    // "scripts"/"automation" (script runtime, removed in 0.97)
    // are not archived; old archives carrying those files restore
    // with the sections ignored, never staged, and existing
    // directories on disk are left untouched.
    private val ROOTS = setOf("pages", "widget-library", "themes", "fonts", "wallpapers")
    private val ROOT_FILES = setOf("config.json", ".bundled-starter")
    private val restoreOwner = ThreadLocal<Boolean>()
    private val backupLock = Any()
    private val ID = Regex("[a-f0-9-]{36}")
    @Volatile private var protectedRoot: File? = null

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
        if (record.keys().asSequence().toSet() !in setOf(setOf("id"), setOf("id", "version")) || record.has("version") && record.opt("version") != 2 || !ID.matches(id)) DikcizNativeCommands.failure("backup_recovery_failed", "Invalid restore recovery record")
        val roots = if (record.optInt("version", 1) == 2) ROOTS else LEGACY_ROOTS
        // The private committed marker replaces the old chat-database commit
        // record: it is written atomically only after the restored public
        // tree and app runtime are in place and the configuration loads.
        // A checkpoint without a matching marker rolls back; a matching
        // marker means the restore committed and only cleanup was lost.
        val committedMarker = File(work, COMMITTED_MARKER_FILE)
        if (committedRestoreID(committedMarker) != id) {
            val previous = File(work, "rollback/" + id)
            if (!previous.isDirectory || !File(previous, "config.json").isFile || File(previous, "config.json").length() == 0L) {
                DikcizNativeCommands.failure("backup_recovery_failed", "Restore rollback data is missing or incomplete")
            }
            session.store().withConfigurationLock {
                replacePublic(session, previous, roots, guardCode = "backup_recovery_failed")
                DikcizAtomicFiles.delete(checkpoint)
            }
        } else {
            DikcizAtomicFiles.delete(checkpoint)
        }
        DikcizAtomicFiles.delete(committedMarker)
        File(work, "rollback/" + id).deleteRecursively()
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
        return source.inputStream().use { readBounded(it, maximum) }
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
        work(session)
        if (type == TYPE_LIST) {
            val directory = File(root(session), ARCHIVE_DIRECTORY)
            val files = directory.listFiles()?.filter { it.isFile && it.extension == "dikciz-backup" }?.sortedByDescending(File::lastModified).orEmpty()
            return DikcizNativeCommands.page(files, request) {
                JSONObject().put("path", it.absolutePath).put("bytes", it.length()).put("modifiedAt", it.lastModified()).put("encrypted", true)
            }.put("total", files.size)
        }
        if (type == TYPE_RESTORE) return restore(session, request, actor)
        val passphrase = request.getString("passphrase").toCharArray()
        if (passphrase.size !in 12..1024) DikcizNativeCommands.invalid("Use a backup passphrase with 12 to 1024 characters")
        return try {
            if (type == TYPE_CREATE) create(session, passphrase) else preview(session, request, passphrase)
        } finally { passphrase.fill('\u0000') }
    }

    private fun root(session: Session) = session.store().configurationDirectory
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





    private fun createBytesLocked(
        session: Session,
        passphrase: CharArray,
    ): Pair<ByteArray, String> {
        val config = session.store()
        val snapshot = config.withConfigurationLock {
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
            val files = archiveFiles(root(session), includeData = true)
            JSONObject().put("version", 2).put("createdAt", System.currentTimeMillis())
                .put("configuration", config.readConfigurationDocument()).put("files", files)
        }
        // Revision from this snapshot object, not a separate read:
        // a configuration edit landing between a pre-read and the
        // snapshot must not label the bundle with the wrong
        // revision.
        val revision = archiveRevision(
            snapshot.getJSONObject("configuration"),
            snapshot.getJSONArray("files"),
        )
        val plain = snapshot.toString().toByteArray(Charsets.UTF_8)
        if (plain.size > MAXIMUM_ARCHIVE_BYTES - HEADER_ALLOWANCE) DikcizNativeCommands.failure("backup_too_large", "Backup exceeds 64 MiB encoded capacity")
        val bytes = try { encrypt(plain, passphrase) } finally { plain.fill(0) }
        return bytes to revision
    }

    private fun create(session: Session, passphrase: CharArray): JSONObject {
        val encoded = createBytesLocked(session, passphrase).first
        val directory = File(root(session), ARCHIVE_DIRECTORY)
        if (!directory.isDirectory && !directory.mkdirs()) DikcizNativeCommands.failure("backup_storage_failed", "Cannot create backup directory")
        val destination = File(directory, UUID.randomUUID().toString() + ".dikciz-backup")
        atomicWrite(destination, encoded)
        return JSONObject().put("path", destination.absolutePath).put("bytes", encoded.size).put("sha256", digest(encoded))
            .put("encrypted", true)
            .put("message", "Remote credentials and control listener settings are excluded.")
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
                val data = file.inputStream().use { readBounded(it) }
                if (data.size.toLong() != length) DikcizNativeCommands.failure("backup_changed", "A backup input changed while being read")
                row.put("sha256", digest(data))
                    .put("data", Base64.getEncoder().encodeToString(data))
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

    private fun preview(session: Session, request: JSONObject, passphrase: CharArray): JSONObject {
        val file = DikcizFileCommands.file(JSONObject().put("path", request.getString("path")))
        if (!file.isFile || file.length() > MAXIMUM_ARCHIVE_BYTES) DikcizNativeCommands.invalid("Invalid or oversized backup")
        val bytes = file.inputStream().use { readBounded(it) }
        return previewBytes(session, bytes, passphrase)
    }

    // detekt: cleanup-rethrow - any staging failure must delete the stage before propagating
    @Suppress("TooGenericExceptionCaught")
    private fun previewBytes(session: Session, bytes: ByteArray, passphrase: CharArray): JSONObject {
        if (bytes.size > MAXIMUM_ARCHIVE_BYTES) DikcizNativeCommands.invalid("Backup exceeds 64 MiB")
        val plain = try { decrypt(bytes, passphrase) } catch (ignored: java.security.GeneralSecurityException) {
            DikcizNativeCommands.failure("backup_decryption_failed", "Wrong passphrase or damaged backup")
        }
        val snapshot = try { JSONObject(plain.toString(Charsets.UTF_8)) } finally { plain.fill(0) }
        val version = snapshot.opt("version")
        // Archives written before the built-in chat was removed carry a chat
        // section (and an includesApiKeys flag). Accept and ignore both:
        // the section is shape-checked only, never staged or restored.
        val base = setOf("version", "createdAt", "configuration", "files")
        val keys = snapshot.keys().asSequence().toSet()
        val legacyChatIgnored = "chat" in keys
        // Removed sections (legacy chat, custom-app appRuntime) are
        // shape-checked only and ignored on restore.
        if (!keys.containsAll(base) || !(keys - base).all { it in setOf("chat", "includesApiKeys", "appRuntime") } ||
            version !in setOf(1, 2) ||
            snapshot.has("includesApiKeys") && snapshot.opt("includesApiKeys") !is Boolean ||
            snapshot.has("chat") && snapshot.opt("chat") !is JSONObject ||
            snapshot.has("appRuntime") && snapshot.opt("appRuntime") !is JSONArray
        ) {
            DikcizNativeCommands.invalid("Unsupported backup format")
        }
        val id = UUID.randomUUID().toString()
        val previewRoot = File(work(session), "previews")
        previewRoot.listFiles()?.filter { it.isDirectory && ID.matches(it.name) }?.forEach { previous ->
            val metadata = File(previous, "preview.json")
            if (!metadata.exists() || System.currentTimeMillis() - metadata.lastModified() > PREVIEW_LIFETIME) {
                previous.deleteRecursively()
            }
        }
        if ((previewRoot.listFiles()?.size ?: 0) >= 4) DikcizNativeCommands.failure("backup_preview_capacity", "At most four restore previews can be staged")
        val stage = File(previewRoot, id)
        if (!stage.mkdirs()) DikcizNativeCommands.failure("backup_storage_failed", "Cannot stage backup")
        try {
            val files = snapshot.getJSONArray("files")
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
                if (path.startsWith("apps/") || path.startsWith("assistant/") ||
                    path.startsWith("scripts/") || path.startsWith("automation/")) continue
                // Archives written before the B2 fix can carry
                // crash-orphaned atomic-write temps; never stage
                // (and therefore never restore) them.
                if (DikcizAtomicFiles.isTemporaryName(
                        path.substringAfterLast('/'),
                    )
                ) continue
                validatePath(path, if (version == 2) ROOTS else LEGACY_ROOTS)
                if (!paths.add(path)) DikcizNativeCommands.invalid("Duplicate backup path")
                val data = Base64.getMimeDecoder().decode(entry.getString("data"))
                total += data.size
                if (total > MAXIMUM_DATA_BYTES || digest(data) != entry.getString("sha256")) DikcizNativeCommands.invalid("Invalid backup file bytes")
                val output = File(public, path)
                if (!output.parentFile!!.isDirectory && !output.parentFile!!.mkdirs()) DikcizNativeCommands.failure("backup_storage_failed", "Cannot stage backup file")
                atomicWrite(output, data)
            }
            if ("config.json" !in paths) DikcizNativeCommands.invalid("Backup has no home manifest")
            val stagedStore = session.stagedStore(File(stage, "root"))
            // P1.5 RB8: preview validates the archive strictly in
            // staging; live quarantine does not block preview.
            val configuration = stagedStore.loadOrCreate(
                ConfigParseMode.STRICT,
            )
            if (stagedStore.configurationDocument(configuration).toString() != snapshot.getJSONObject("configuration").toString()) {
                // JSON key order is not significant; compare a normalized round trip through the existing parser.
                val normalized = stagedStore.replaceConfigurationDocument(
                    snapshot.getJSONObject("configuration"),
                    DikcizUndoContext.system("backupPreview", skipJournalReason = "staging"),
                )
                if (!stagedStore.hasSameSerializedConfiguration(configuration, normalized)) DikcizNativeCommands.invalid("Backup manifest and assembled home disagree")
            }
            val checksum = digest(bytes)
            val metadata = JSONObject().put("id", id).put("sha256", checksum).put("createdAt", System.currentTimeMillis())
                .put("files", files.length()).put("bytes", total).put("pages", configuration.pages.size)
                .put("widgets", configuration.pages.sumOf { it.widgets.size })
                .put("legacyChatIgnored", legacyChatIgnored).put("version", version)
                .put("configurationRevision", archiveRevision(
                    snapshot.getJSONObject("configuration"),
                    snapshot.getJSONArray("files"),
                ))
                // Live quarantined count for the phone-UI restore
                // confirm (RB8); restore archives them first.
                .put(
                    "liveQuarantinedCount",
                    runCatching {
                        session.store().loadOrCreate()
                            .quarantineReport.items.size
                    }.getOrDefault(0),
                )
            atomicWrite(File(stage, "preview.json"), metadata.toString().toByteArray(Charsets.UTF_8))
            return metadata.put("previewId", id).put("state", "ready_for_confirmation")
                .put("message", "Restore replaces home in format 2. Removed apps/, assistant/, scripts/ and automation/ sections in older archives are ignored, as is any legacy chat section. Remote authentication and listener settings remain. Restored widgets stay inactive unless activateAutomation=true. Imported pending app timers always require review.")
        } catch (exception: Exception) {
            stage.deleteRecursively()
            throw exception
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
        val store = session.store()
        return store.withConfigurationLock {
            // P1.5 RB8 Class C: restoring over a quarantined live
            // tree discards broken raw data, so it is owner-only
            // and archives the live raw first. confirm=true plus
            // the UI count are the explicit discard signal.
            val liveQuarantined = runCatching { store.loadOrCreate() }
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
            val committedMarker = File(work(session), COMMITTED_MARKER_FILE)
            DikcizAtomicFiles.delete(committedMarker)
            val checkpoint = File(work(session), "restore.json")
            atomicWrite(checkpoint, JSONObject().put("id", id).apply { if (metadata.optInt("version", 1) == 2) put("version", 2) }.toString().toByteArray(Charsets.UTF_8))
            try {
                stagedStore.loadOrCreate(ConfigParseMode.STRICT)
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
                withRestoreOwner {
                    replacePublic(session, stagedDirectory, roots)
                    store.loadOrCreate()
                }
                // Commit point: after this atomic marker lands, recovery
                // treats the restore as committed and never rolls back.
                atomicWrite(committedMarker, JSONObject().put("id", id).toString().toByteArray(Charsets.UTF_8))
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
                    .put(
                        "quarantinedDiscarded",
                        liveQuarantined?.quarantineReport?.items?.size ?: 0,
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
                recoverLocked(session)
                runCatching {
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
    ) {
        requireStagedSource(source, guardCode)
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

    private fun requireOrdinary(file: File, root: File) {
        if (file.absoluteFile != file.canonicalFile || !file.canonicalFile.toPath().startsWith(root.canonicalFile.toPath())) {
            DikcizNativeCommands.invalid("Backup data must not contain symbolic links or escaped paths")
        }
    }

    private fun validatePath(path: String, roots: Set<String>) {
        val parts = path.split('/')
        if (path.toByteArray(Charsets.UTF_8).size > MAXIMUM_PATH_BYTES || parts.any { it.isEmpty() || it == "." || it == ".." || it.any(Char::isISOControl) } ||
            '\\' in path || (path !in ROOT_FILES && parts.first() !in roots)) DikcizNativeCommands.invalid("Unsafe backup path")
    }

    private fun readBounded(
        input: InputStream,
        maximum: Int = MAXIMUM_ARCHIVE_BYTES,
    ): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (output.size().toLong() + count > maximum) {
                DikcizNativeCommands.failure("backup_too_large", "Backup input exceeds its size cap")
            }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun atomicWrite(destination: File, data: ByteArray) {
        DikcizAtomicFiles.write(destination, data)
    }

    private fun cipher(mode: Int, password: CharArray, salt: ByteArray, iv: ByteArray): Cipher {
        val spec = PBEKeySpec(password, salt, KDF_ITERATIONS, KEY_BITS)
        val bytes = try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(bytes, "AES"), GCMParameterSpec(TAG_BITS, iv))
                updateAAD(MAGIC)
            }
        } finally { bytes.fill(0) }
    }

    private fun encrypt(plain: ByteArray, password: CharArray): ByteArray {
        val salt = ByteArray(SALT_BYTES).also(RANDOM::nextBytes)
        val iv = ByteArray(IV_BYTES).also(RANDOM::nextBytes)
        return MAGIC + salt + iv + cipher(Cipher.ENCRYPT_MODE, password, salt, iv).doFinal(plain)
    }

    private fun decrypt(bytes: ByteArray, password: CharArray): ByteArray {
        val offset = MAGIC.size + SALT_BYTES + IV_BYTES
        if (bytes.size <= offset || !bytes.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) {
            DikcizNativeCommands.invalid("Unsupported backup header")
        }
        return cipher(Cipher.DECRYPT_MODE, password,
            bytes.copyOfRange(MAGIC.size, MAGIC.size + SALT_BYTES), bytes.copyOfRange(MAGIC.size + SALT_BYTES, offset))
            .doFinal(bytes, offset, bytes.size - offset)
    }

    private fun digest(bytes: ByteArray) = DikcizCanonicalJson.sha256Hex(bytes)
    private const val HEADER_ALLOWANCE = 64
    private fun text(size: Int) = JSONObject().put("type", "string").put("maxLength", size)
    private val PASSWORD = text(1024).put("minLength", 12).put("description", "Backup encryption passphrase. Never log or put it in prompts.")
    private val BOOLEAN = JSONObject().put("type", "boolean").put("default", false)
    val DEFINITIONS = listOf(
        DikcizNativeCommands.Definition(TYPE_CREATE, "frecency_backup_create", "Create an AES-GCM encrypted portable home and widget-state snapshot. Passphrase required. Remote credentials and control ports always remain outside backups. Requires the matching explicit operation grant for scoped remote clients.",
            mapOf("passphrase" to PASSWORD), setOf("passphrase"), readOnly = false),
        DikcizNativeCommands.Definition(TYPE_PREVIEW, "frecency_backup_preview", "Decrypt and validate an archive into protected staging without replacing current state. Returns counts, previewId and sha256 for explicit restore confirmation. Preview expires after 15 minutes. Requires the matching explicit operation grant for scoped remote clients.",
            mapOf("path" to text(4096), "passphrase" to PASSWORD), setOf("path", "passphrase"), readOnly = false),
        DikcizNativeCommands.Definition(TYPE_RESTORE, "frecency_backup_restore", "Replace home from a validated preview, with rollback recovery and an undo-journal entry for the previous configuration document (partial scope: assets and custom-app runtime are not in the undo pre-image; owner allowWithoutUndo proceeds when the pre-image exceeds the journal cap). A legacy chat section in an older archive is ignored. Requires previewId, exact sha256 and confirm=true. Restored widgets remain inactive unless activateAutomation=true. Imported pending or claimed app timers always require review; active alerts and native sessions are not resumed. Remote auth and ports remain.",
            mapOf("previewId" to text(36), "sha256" to text(64), "confirm" to BOOLEAN, "activateAutomation" to BOOLEAN, "allowWithoutUndo" to BOOLEAN),
            setOf("previewId", "sha256", "confirm"), readOnly = false),
        DikcizNativeCommands.Definition(TYPE_LIST, "frecency_backups_list", "List encrypted archive paths and metadata without reading contents. Requires the matching explicit operation grant for scoped remote clients.",
            mapOf("limit" to JSONObject().put("type", "integer").put("minimum", 1).put("maximum", 200),
                "offset" to JSONObject().put("type", "integer").put("minimum", 0).put("maximum", 1000000))),
    )
    val TYPES = setOf(TYPE_CREATE, TYPE_PREVIEW, TYPE_RESTORE, TYPE_LIST)
}
