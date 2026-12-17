package org.fossify.home.dikciz

import android.content.Context
import android.util.AtomicFile
import android.util.Base64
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
    private const val MAXIMUM_RUNTIME_BYTES = 4194304
    private const val MAXIMUM_DATA_BYTES = 33554432L
    private const val MAXIMUM_FILES = 4096
    private const val MAXIMUM_PATH_BYTES = 2048
    private const val PREVIEW_LIFETIME = 900000L
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val KEY_BITS = 256
    private const val TAG_BITS = 128
    private const val KDF_ITERATIONS = 600000
    private val MAGIC = "DIKCIZB1".toByteArray(Charsets.US_ASCII)
    private val RANDOM = SecureRandom()
    private val LEGACY_ROOTS = setOf("pages", "scripts", "widget-library", "themes", "fonts", "wallpapers", "automation")
    private val ROOTS = LEGACY_ROOTS + setOf("apps", "assistant")
    private val ROOT_FILES = setOf("config.json", ".bundled-starter")
    private val restoreOwner = ThreadLocal<Boolean>()
    private val backupLock = Any()
    private val ID = Regex("[a-f0-9-]{36}")
    @Volatile private var protectedRoot: File? = null

    fun blocksConfiguration(context: Context): Boolean =
        restoreOwner.get() != true && atomicExists(File(context.filesDir, WORK_DIRECTORY + "/restore.json"))

    private fun <T> withRestoreOwner(action: () -> T): T {
        val previous = restoreOwner.get()
        restoreOwner.set(true)
        return try { action() } finally { restoreOwner.set(previous) }
    }

    fun attach(context: Context) { protectedRoot = File(context.filesDir, WORK_DIRECTORY).canonicalFile }

    fun isProtected(file: File): Boolean = protectedRoot?.let { file.canonicalFile.toPath().startsWith(it.toPath()) } == true
    fun containsProtected(file: File): Boolean = protectedRoot?.let { it.toPath().startsWith(file.canonicalFile.toPath()) } == true

    fun recover(context: Context) {
        // Ordinary UI reloads must not wait on a handler that needs the main thread.
        if (!atomicExists(File(context.filesDir, WORK_DIRECTORY + "/restore.json"))) return
        DikcizCustomApps.requireBackupCaller()
        synchronized(backupLock) { DikcizCustomApps.withBackupLock { recoverLocked(context) } }
    }

    private fun recoverLocked(context: Context) {
        try {
            recoverPending(context)
        } catch (exception: java.io.IOException) {
            DikcizNativeCommands.failure("backup_recovery_failed", "Restore storage is unavailable. Restore access before retrying.")
        } catch (exception: org.json.JSONException) {
            DikcizNativeCommands.failure("backup_recovery_failed", "Restore recovery record is damaged")
        }
    }

    private fun recoverPending(context: Context) {
        val work = work(context)
        val checkpoint = File(work, "restore.json")
        if (!atomicExists(checkpoint)) return
        val record = try {
            JSONObject(readAtomicBounded(checkpoint, 1024).toString(Charsets.UTF_8))
        } catch (exception: org.json.JSONException) {
            DikcizNativeCommands.failure("backup_recovery_failed", "Restore recovery record is damaged")
        } catch (exception: java.io.IOException) {
            DikcizNativeCommands.failure("backup_recovery_failed", "Restore recovery record is unreadable")
        } catch (exception: DikcizAutomationRequestException) {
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
            HomeConfigStore(context).withConfigurationLock {
                if (record.optInt("version", 1) == 2) {
                    val runtimeFile = File(previous, "app-runtime.json")
                    if (!atomicExists(runtimeFile)) DikcizNativeCommands.failure("backup_recovery_failed", "App runtime rollback data is missing")
                    val appRuntime = DikcizCustomApps.validateBackup(JSONArray(readAtomicBounded(runtimeFile, MAXIMUM_RUNTIME_BYTES).toString(Charsets.UTF_8)))
                    replacePublic(context, previous, roots)
                    DikcizCustomApps.restoreBackup(context, appRuntime, activate = false, rollback = true)
                } else replacePublic(context, previous, roots)
                AtomicFile(checkpoint).delete()
            }
        } else {
            AtomicFile(checkpoint).delete()
        }
        AtomicFile(committedMarker).delete()
        File(work, "rollback/" + id).deleteRecursively()
    }

    private fun committedRestoreID(marker: File): String? {
        return try {
            JSONObject(readAtomicBounded(marker, 1024).toString(Charsets.UTF_8))
                .optString("id").takeIf { ID.matches(it) }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Files written through [AtomicFile] must be read through it:
     * a crash mid-write can leave only the .bak copy, which a
     * direct File read misses (checkpoint/marker/preview metadata
     * would look absent and recovery would take the wrong branch).
     */
    private fun atomicExists(file: File): Boolean =
        file.isFile || File(file.path + ".bak").isFile

    private fun readAtomicBounded(file: File, maximum: Int): ByteArray =
        AtomicFile(file).openRead().use { readBounded(it, maximum) }

    fun execute(
        context: Context,
        type: String,
        request: JSONObject,
        actor: DikcizActor? = null,
    ): JSONObject {
        if (type == TYPE_LIST) return executeLocked(context, type, request, actor)
        DikcizCustomApps.requireBackupCaller()
        return synchronized(backupLock) { executeLocked(context, type, request, actor) }
    }

    private fun executeLocked(
        context: Context,
        type: String,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        work(context)
        if (type == TYPE_LIST) {
            val directory = File(root(context), ARCHIVE_DIRECTORY)
            val files = directory.listFiles()?.filter { it.isFile && it.extension == "dikciz-backup" }?.sortedByDescending(File::lastModified).orEmpty()
            return DikcizNativeCommands.page(files, request) {
                JSONObject().put("path", it.absolutePath).put("bytes", it.length()).put("modifiedAt", it.lastModified()).put("encrypted", true)
            }.put("total", files.size)
        }
        if (type == TYPE_RESTORE) return restore(context, request, actor)
        val passphrase = request.getString("passphrase").toCharArray()
        if (passphrase.size !in 12..1024) DikcizNativeCommands.invalid("Use a backup passphrase with 12 to 1024 characters")
        return try {
            if (type == TYPE_CREATE) create(context, request, passphrase) else preview(context, request, passphrase)
        } finally { passphrase.fill('\u0000') }
    }

    private fun root(context: Context) = requireNotNull(HomeConfigStore(context).configurationFile.parentFile)
    private fun work(context: Context): File {
        val directory = File(context.filesDir, WORK_DIRECTORY).canonicalFile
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
     * records. A theme, script, automation, assistant or app
     * change that leaves config.json untouched therefore still
     * moves the sync revision. Known runtime churn is excluded
     * for the same reason structural revision strips it:
     * config.json itself (covered by the structural document),
     * the starter-identity hint, script/widget/app state files,
     * script run status, and timer/run/alert runtime records.
     * Pure over the snapshot objects, so the revision returned
     * with an archive is derived from that archive's snapshot,
     * never read separately before or after it.
     */
    internal fun archiveRevision(
        configuration: JSONObject,
        files: JSONArray,
        appRuntime: JSONArray?,
    ): String {
        val fileRows = (0 until files.length())
            .map { files.getJSONObject(it) }
            .filter { !isVolatileArchivePath(it.getString("path")) }
            .sortedBy { it.getString("path") }
        val installRows = appRuntime?.let { runtime ->
            (0 until runtime.length())
                .map { runtime.getJSONObject(it) }
                .filter { it.optString("kind") == "app-install" }
                .sortedBy { it.optString("id") }
        }.orEmpty()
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
                .put(
                    "appInstalls",
                    JSONArray(installRows.map {
                        JSONObject()
                            .put("kind", it.getString("kind"))
                            .put("id", it.getString("id"))
                            .put("document", it.getJSONObject("document"))
                    }),
                ),
        )
    }

    internal fun isVolatileArchivePath(path: String): Boolean {
        if (path == "config.json" || path == ".bundled-starter") {
            return true
        }
        val parts = path.split('/')
        val name = parts.last()
        return when (parts.first()) {
            "pages" -> name == "state.json" || name == ".dikciz-widget"
            "scripts" -> name == "state.json" || name == "run-status.json"
            "apps" -> parts.size == 3 && name == "state.json"
            else -> false
        }
    }

    /**
     * Archive revision of the current tree, for sync status/CAS.
     * Taken under the configuration lock only (file hashing is
     * streaming and bounded by the archive caps); the snapshot
     * taken at publish time is authoritative and is compared
     * against the caller's expected revision there, so a runtime
     * record changing during this read surfaces as a CAS
     * conflict at publish, never as a silently wrong bundle.
     * Empty when no configuration exists yet.
     */
    fun currentArchiveRevision(context: Context): String {
        val config = HomeConfigStore(context)
        if (!config.configurationFile.isFile) return ""
        return config.withConfigurationLock {
            val configuration = config.currentDocumentOrNull()
                ?: return@withConfigurationLock ""
            archiveRevision(
                configuration,
                archiveFiles(root(context), includeData = false),
                DikcizCustomApps.exportBackup(context),
            )
        }
    }

    /**
     * T10: encrypted archive bytes for NAS backup / config sync.
     * Same format and exclusions as backupCreate; the caller owns
     * transport. Returns bytes to the archive revision derived
     * from the exact snapshot inside those bytes.
     */
    fun createArchiveBytes(
        context: Context,
        passphrase: CharArray,
    ): Pair<ByteArray, String> {
        DikcizCustomApps.requireBackupCaller()
        return synchronized(backupLock) {
            work(context)
            createBytesLocked(context, passphrase)
        }
    }

    /** T10: preview archive bytes fetched from a sync/backup target. */
    fun previewArchiveBytes(
        context: Context,
        bytes: ByteArray,
        passphrase: CharArray,
    ): JSONObject {
        DikcizCustomApps.requireBackupCaller()
        return synchronized(backupLock) {
            work(context)
            previewBytes(context, bytes, passphrase)
        }
    }

    /**
     * T10: restore a preview staged by [previewArchiveBytes],
     * running [validateLocal] (the local-revision CAS recheck)
     * immediately before the restore, inside the canonical lock
     * order backup -> custom-app -> configuration that every
     * backup path uses. Holding the configuration lock first and
     * then taking the backup lock (the old sync-apply shape)
     * deadlocks against a concurrent backup create, which holds
     * the backup lock and then takes the configuration lock.
     * [validateLocal] runs with all three held (the restore
     * re-enters the inner two), so no configuration edit can
     * slip between the check and the replace.
     */
    fun restorePreviewCas(
        context: Context,
        previewId: String,
        sha256: String,
        activateAutomation: Boolean,
        allowWithoutUndo: Boolean,
        actor: DikcizActor?,
        validateLocal: () -> Unit,
    ): JSONObject {
        DikcizCustomApps.requireBackupCaller()
        return synchronized(backupLock) {
            work(context)
            DikcizCustomApps.withBackupLock {
                HomeConfigStore(context).withConfigurationLock {
                    validateLocal()
                    restore(
                        context,
                        JSONObject()
                            .put("previewId", previewId)
                            .put("sha256", sha256)
                            .put("confirm", true)
                            .put("activateAutomation", activateAutomation)
                            .put("allowWithoutUndo", allowWithoutUndo),
                        actor,
                    )
                }
            }
        }
    }

    private fun createBytesLocked(
        context: Context,
        passphrase: CharArray,
    ): Pair<ByteArray, String> {
        val config = HomeConfigStore(context)
        val snapshot = DikcizCustomApps.withBackupLock { config.withConfigurationLock {
            val files = archiveFiles(root(context), includeData = true)
            JSONObject().put("version", 2).put("appRuntime", DikcizCustomApps.exportBackup(context)).put("createdAt", System.currentTimeMillis())
                .put("configuration", config.readConfigurationDocument()).put("files", files)
        }
        }
        // Revision from this snapshot object, not a separate read:
        // a configuration edit landing between a pre-read and the
        // snapshot must not label the bundle with the wrong
        // revision.
        val revision = archiveRevision(
            snapshot.getJSONObject("configuration"),
            snapshot.getJSONArray("files"),
            snapshot.getJSONArray("appRuntime"),
        )
        val plain = snapshot.toString().toByteArray(Charsets.UTF_8)
        if (plain.size > MAXIMUM_ARCHIVE_BYTES - HEADER_ALLOWANCE) DikcizNativeCommands.failure("backup_too_large", "Backup exceeds 64 MiB encoded capacity")
        val bytes = try { encrypt(plain, passphrase) } finally { plain.fill(0) }
        return bytes to revision
    }

    private fun create(context: Context, request: JSONObject, passphrase: CharArray): JSONObject {
        val encoded = createBytesLocked(context, passphrase).first
        val directory = File(root(context), ARCHIVE_DIRECTORY)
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
            val top = path.substringBefore('/')
            if (top !in ROOTS && path !in ROOT_FILES) continue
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
                    .put("data", Base64.encodeToString(data, Base64.NO_WRAP))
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
                    messageDigest.digest().joinToString("") { "%02x".format(it) },
                )
            }
            rows.put(row)
        }
        return rows
    }

    private fun preview(context: Context, request: JSONObject, passphrase: CharArray): JSONObject {
        val file = DikcizFileCommands.file(JSONObject().put("path", request.getString("path")))
        if (!file.isFile || file.length() > MAXIMUM_ARCHIVE_BYTES) DikcizNativeCommands.invalid("Invalid or oversized backup")
        val bytes = file.inputStream().use { readBounded(it) }
        return previewBytes(context, bytes, passphrase)
    }

    private fun previewBytes(context: Context, bytes: ByteArray, passphrase: CharArray): JSONObject {
        if (bytes.size > MAXIMUM_ARCHIVE_BYTES) DikcizNativeCommands.invalid("Backup exceeds 64 MiB")
        val plain = try { decrypt(bytes, passphrase) } catch (exception: java.security.GeneralSecurityException) {
            DikcizNativeCommands.failure("backup_decryption_failed", "Wrong passphrase or damaged backup")
        }
        val snapshot = try { JSONObject(plain.toString(Charsets.UTF_8)) } finally { plain.fill(0) }
        val version = snapshot.opt("version")
        // Archives written before the built-in chat was removed carry a chat
        // section (and an includesApiKeys flag). Accept and ignore both:
        // the section is shape-checked only, never staged or restored.
        val base = setOf("version", "createdAt", "configuration", "files") +
            if (version == 2) setOf("appRuntime") else emptySet()
        val keys = snapshot.keys().asSequence().toSet()
        val legacyChatIgnored = "chat" in keys
        if (!keys.containsAll(base) || !(keys - base).all { it in setOf("chat", "includesApiKeys") } ||
            version !in setOf(1, 2) ||
            snapshot.has("includesApiKeys") && snapshot.opt("includesApiKeys") !is Boolean ||
            snapshot.has("chat") && snapshot.opt("chat") !is JSONObject
        ) {
            DikcizNativeCommands.invalid("Unsupported backup format")
        }
        val id = UUID.randomUUID().toString()
        val previewRoot = File(work(context), "previews")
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
            val public = File(stage, "root/Dikciz")
            if (!public.mkdirs()) DikcizNativeCommands.failure("backup_storage_failed", "Cannot stage home")
            for (index in 0 until files.length()) {
                val entry = files.getJSONObject(index)
                if (entry.keys().asSequence().toSet() != setOf("path", "sha256", "data")) DikcizNativeCommands.invalid("Invalid file manifest")
                val path = entry.getString("path")
                validatePath(path, if (version == 2) ROOTS else LEGACY_ROOTS)
                if (!paths.add(path)) DikcizNativeCommands.invalid("Duplicate backup path")
                val data = Base64.decode(entry.getString("data"), Base64.DEFAULT)
                total += data.size
                if (total > MAXIMUM_DATA_BYTES || digest(data) != entry.getString("sha256")) DikcizNativeCommands.invalid("Invalid backup file bytes")
                val output = File(public, path)
                if (!output.parentFile!!.isDirectory && !output.parentFile!!.mkdirs()) DikcizNativeCommands.failure("backup_storage_failed", "Cannot stage backup file")
                atomicWrite(output, data)
            }
            if ("config.json" !in paths) DikcizNativeCommands.invalid("Backup has no home manifest")
            val stagedStore = HomeConfigStore(context, File(stage, "root"))
            val configuration = stagedStore.loadOrCreate()
            if (stagedStore.configurationDocument(configuration).toString() != snapshot.getJSONObject("configuration").toString()) {
                // JSON key order is not significant; compare a normalized round trip through the existing parser.
                val normalized = stagedStore.replaceConfigurationDocument(
                    snapshot.getJSONObject("configuration"),
                    DikcizUndoContext.system("backupPreview", skipJournalReason = "staging"),
                )
                if (!stagedStore.hasSameSerializedConfiguration(configuration, normalized)) DikcizNativeCommands.invalid("Backup manifest and assembled home disagree")
            }
            val appStore = DikcizCustomAppStore(context, public)
            if (version == 2) {
                for (appId in appStore.ids()) appStore.read(appId)
                val appRuntime = DikcizCustomApps.validateBackup(snapshot.getJSONArray("appRuntime"))
                atomicWrite(File(stage, "app-runtime.json"), appRuntime.toString().toByteArray(Charsets.UTF_8))
            }
            val checksum = digest(bytes)
            val metadata = JSONObject().put("id", id).put("sha256", checksum).put("createdAt", System.currentTimeMillis())
                .put("files", files.length()).put("bytes", total).put("pages", configuration.pages.size)
                .put("widgets", configuration.pages.sumOf { it.widgets.size }).put("scripts", configuration.scripts.size)
                .put("legacyChatIgnored", legacyChatIgnored).put("version", version)
                .put("customApps", appStore.ids().size).put("assistantFiles", paths.count { it.startsWith("assistant/") })
                .put("configurationRevision", archiveRevision(
                    snapshot.getJSONObject("configuration"),
                    snapshot.getJSONArray("files"),
                    if (version == 2) snapshot.getJSONArray("appRuntime") else null,
                ))
            atomicWrite(File(stage, "preview.json"), metadata.toString().toByteArray(Charsets.UTF_8))
            return metadata.put("previewId", id).put("state", "ready_for_confirmation")
                .put("message", "Restore replaces home, plus apps and assistant files in format 2. Older archives preserve those directories, and any legacy chat section in them is ignored. Remote authentication and listener settings remain. Automation stays disabled unless activateAutomation=true. Imported pending app timers always require review.")
        } catch (exception: Exception) {
            stage.deleteRecursively()
            throw exception
        }
    }

    private fun restore(context: Context, request: JSONObject, actor: DikcizActor?): JSONObject {
        val id = request.getString("previewId")
        if (!ID.matches(id) || request.opt("confirm") != true) DikcizNativeCommands.invalid("A previewId and confirm=true are required")
        // activateAutomation is an explicit owner activation request:
        // a scoped/script/widget/custom/unknown actor asking for it is
        // denied before anything is restored, never silently ignored.
        val activateAutomation = request.optBoolean("activateAutomation", false)
        if (activateAutomation && !DikcizActorContext.mayActivate(actor ?: DikcizActorContext.current())) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "Only the owner can restore with activateAutomation=true",
            )
        }
        val stage = File(work(context), "previews/" + id)
        val metadataFile = File(stage, "preview.json")
        if (!atomicExists(metadataFile)) DikcizNativeCommands.failure("backup_preview_missing", "Preview is missing or expired")
        val metadata = JSONObject(readAtomicBounded(metadataFile, 65536).toString(Charsets.UTF_8))
        if (System.currentTimeMillis() - metadata.getLong("createdAt") > PREVIEW_LIFETIME) {
            stage.deleteRecursively()
            DikcizNativeCommands.failure("backup_preview_expired", "Preview expired. Preview the archive again.")
        }
        if (request.getString("sha256") != metadata.getString("sha256")) DikcizNativeCommands.invalid("Confirm the exact preview checksum")
        val store = HomeConfigStore(context)
        return DikcizCustomApps.withBackupLock { store.withConfigurationLock {
            val rollback = File(work(context), "rollback/" + id)
            if (!rollback.mkdirs()) DikcizNativeCommands.failure("backup_storage_failed", "Cannot prepare restore rollback")
            val roots = if (metadata.optInt("version", 1) == 2) ROOTS else LEGACY_ROOTS
            copyPublic(root(context), rollback, roots)
            if (metadata.optInt("version", 1) == 2) atomicWrite(File(rollback, "app-runtime.json"),
                DikcizCustomApps.exportBackup(context).toString().toByteArray(Charsets.UTF_8))
            val committedMarker = File(work(context), COMMITTED_MARKER_FILE)
            AtomicFile(committedMarker).delete()
            val checkpoint = File(work(context), "restore.json")
            atomicWrite(checkpoint, JSONObject().put("id", id).apply { if (metadata.optInt("version", 1) == 2) put("version", 2) }.toString().toByteArray(Charsets.UTF_8))
            try {
                val stagedStore = HomeConfigStore(context, File(stage, "root"))
                val configuration = stagedStore.loadOrCreate()
                if (!request.optBoolean("activateAutomation", false)) {
                    stagedStore.save(
                        configuration.copy(scripts = configuration.scripts.map { it.copy(enabled = false) }),
                        DikcizUndoContext.system("backupRestoreStage", skipJournalReason = "staging"),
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
                    stagedStore.loadOrCreate(),
                )
                val undoEntry = if (beforeDocument != null &&
                    DikcizCanonicalJson.structuralRevision(beforeDocument) !=
                    DikcizCanonicalJson.structuralRevision(afterDocument)
                ) {
                    try {
                        DikcizUndo.attach(context.filesDir).prepare(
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
                            )
                        }
                    }
                } else {
                    null
                }
                withRestoreOwner {
                    replacePublic(context, File(stage, "root/Dikciz"), roots)
                    if (metadata.optInt("version", 1) == 2) DikcizCustomApps.restoreBackup(context,
                        JSONArray(readAtomicBounded(File(stage, "app-runtime.json"), MAXIMUM_RUNTIME_BYTES).toString(Charsets.UTF_8)), request.optBoolean("activateAutomation", false))
                    store.loadOrCreate()
                }
                // Commit point: after this atomic marker lands, recovery
                // treats the restore as committed and never rolls back.
                atomicWrite(committedMarker, JSONObject().put("id", id).toString().toByteArray(Charsets.UTF_8))
                undoEntry?.let {
                    DikcizUndo.attach(context.filesDir)
                        .mark(it, DikcizUndoJournal.STATE_COMMITTED)
                    DikcizUndo.suppressedExternalRevision = it.afterRevision
                }
                AtomicFile(checkpoint).delete()
                AtomicFile(committedMarker).delete()
                DikcizCustomApps.refreshAfterBackup(context)
                var activatedUnits = emptyList<String>()
                if (activateAutomation) {
                    // Explicit owner activation after restore: pin the
                    // restored units and report exactly which. Without
                    // the flag, restored content stays inactive pending
                    // explicit re-activation.
                    val appStore = DikcizCustomAppStore(context)
                    val units = DikcizActivationPins.configurationUnits(store.loadOrCreate()).values +
                        appStore.ids().mapNotNull { appId ->
                            runCatching { appStore.read(appId) }.getOrNull()
                                ?.let(DikcizActivationPins::customAppUnit)
                        }
                    activatedUnits = DikcizActivationPins.activate(
                        context, actor ?: DikcizActorContext.current(), units,
                    )
                }
                rollback.deleteRecursively()
                stage.deleteRecursively()
                JSONObject().put("state", "restored").put("sha256", metadata.getString("sha256"))
                    .put("automationActivated", activateAutomation)
                    .put("activatedUnits", JSONArray(activatedUnits))
                    .put("undoId", undoEntry?.undoId ?: JSONObject.NULL)
                    .put(
                        "undoScope",
                        "configuration document only; themes/fonts/wallpapers/" +
                            "widget-library/custom-app runtime are not restored by undo",
                    )
            } catch (exception: Exception) {
                recoverLocked(context)
                runCatching {
                    // Rollback restored the previous tree: the prepared
                    // entry never landed.
                    DikcizUndo.attach(context.filesDir).entries()
                        .filter {
                            it.state == DikcizUndoJournal.STATE_PREPARED &&
                                it.commandType == TYPE_RESTORE
                        }
                        .forEach {
                            DikcizUndo.attach(context.filesDir)
                                .mark(it, DikcizUndoJournal.STATE_ABORTED)
                        }
                }
                throw exception
            }
        } }
    }

    private fun replacePublic(context: Context, source: File, roots: Set<String> = ROOTS) {
        val destination = root(context)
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
                if (!input.copyRecursively(File(destination, name), overwrite = false)) {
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
        val atomic = AtomicFile(destination)
        val output = atomic.startWrite()
        try { output.write(data); atomic.finishWrite(output) }
        catch (exception: Exception) { atomic.failWrite(output); throw exception }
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

    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private const val HEADER_ALLOWANCE = 64
    private fun text(size: Int) = JSONObject().put("type", "string").put("maxLength", size)
    private val PASSWORD = text(1024).put("minLength", 12).put("description", "Backup encryption passphrase. Never log or put it in prompts.")
    private val BOOLEAN = JSONObject().put("type", "boolean").put("default", false)
    val DEFINITIONS = listOf(
        DikcizNativeCommands.Definition(TYPE_CREATE, "dikciz_backup_create", "Create an AES-GCM encrypted portable home, widget-state, Lua, custom-app files/state/runtime and assistant skills/rules/agents snapshot. Passphrase required. Remote credentials and control ports always remain outside backups. Requires the matching explicit operation grant for scoped remote clients.",
            mapOf("passphrase" to PASSWORD), setOf("passphrase"), readOnly = false),
        DikcizNativeCommands.Definition(TYPE_PREVIEW, "dikciz_backup_preview", "Decrypt and validate an archive into protected staging without replacing current state. Returns counts, previewId and sha256 for explicit restore confirmation. Preview expires after 15 minutes. Requires the matching explicit operation grant for scoped remote clients.",
            mapOf("path" to text(4096), "passphrase" to PASSWORD), setOf("path", "passphrase"), readOnly = false),
        DikcizNativeCommands.Definition(TYPE_RESTORE, "dikciz_backup_restore", "Replace home from a validated preview, with rollback recovery and an undo-journal entry for the previous configuration document (partial scope: assets and custom-app runtime are not in the undo pre-image; owner allowWithoutUndo proceeds when the pre-image exceeds the journal cap). A legacy chat section in an older archive is ignored. Requires previewId, exact sha256 and confirm=true. Future automation remains disabled unless activateAutomation=true. Imported pending or claimed app timers always require review; active alerts and native sessions are not resumed. Remote auth and ports remain.",
            mapOf("previewId" to text(36), "sha256" to text(64), "confirm" to BOOLEAN, "activateAutomation" to BOOLEAN, "allowWithoutUndo" to BOOLEAN),
            setOf("previewId", "sha256", "confirm"), readOnly = false),
        DikcizNativeCommands.Definition(TYPE_LIST, "dikciz_backups_list", "List encrypted archive paths and metadata without reading contents. Requires the matching explicit operation grant for scoped remote clients.",
            mapOf("limit" to JSONObject().put("type", "integer").put("minimum", 1).put("maximum", 200),
                "offset" to JSONObject().put("type", "integer").put("minimum", 0).put("maximum", 1000000))),
    )
    val TYPES = setOf(TYPE_CREATE, TYPE_PREVIEW, TYPE_RESTORE, TYPE_LIST)
}
