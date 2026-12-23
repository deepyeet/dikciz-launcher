package org.fossify.home.dikciz

import android.content.Context
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.AccessDeniedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject

internal class DikcizDeviceFiles(
    context: Context,
    private val logger: DikcizLogger,
) {
    private val writeLock = Any()

    init {
        DikcizFileCommands.attach(context)
        // Android provisions app-specific external roots through Context, not mkdir.
        context.getExternalFilesDir(null)
    }

    fun execute(command: DikcizAutomationCommand): JSONObject {
        try {
            command.actor?.let {
                DikcizActorPipeline.requireCommand(
                    it, command.type, command.request,
                    executionId = command.executionId,
                )
            }
            DikcizFileCommands.validate(command.type, command.request, true)
            return when (command.type) {
                DikcizFileCommands.TYPE_FILE_LIST -> list(command.request)
                DikcizFileCommands.TYPE_FILE_READ -> read(command.request)
                DikcizFileCommands.TYPE_FILE_WRITE -> synchronized(writeLock) { write(command.request) }
                DikcizFileCommands.TYPE_FILE_MKDIR -> synchronized(writeLock) { mkdir(command.request) }
                else -> throw DikcizAutomationRequestException(
                    DikcizAutomationControlPlane.ERROR_UNKNOWN_COMMAND,
                    DikcizAutomationControlPlane.MESSAGE_UNKNOWN_COMMAND,
                )
            }
        } catch (exception: SecurityException) {
            throw DikcizFileCommands.failure(DikcizFileCommands.ERROR_ACCESS_DENIED, exception)
        } catch (exception: AccessDeniedException) {
            throw DikcizFileCommands.failure(DikcizFileCommands.ERROR_ACCESS_DENIED, exception)
        } catch (exception: NoSuchFileException) {
            throw DikcizFileCommands.failure(DikcizFileCommands.ERROR_NOT_FOUND, exception)
        } catch (exception: FileAlreadyExistsException) {
            throw DikcizFileCommands.failure(DikcizFileCommands.ERROR_EXISTS, exception)
        } catch (exception: IOException) {
            throw DikcizFileCommands.failure(DikcizFileCommands.ERROR_IO, exception)
        }
    }

    private fun list(request: JSONObject): JSONObject {
        val hash = request.optBoolean(DikcizFileCommands.KEY_HASH, false)
        val hashBudget = HashBudget()
        val directory = DikcizFileCommands.file(request)
        val attributes = Files.readAttributes(directory.toPath(), BasicFileAttributes::class.java)
        if (!attributes.isDirectory) {
            throw DikcizFileCommands.failure(DikcizFileCommands.ERROR_NOT_DIRECTORY)
        }
        val offset = request.optLong(DikcizFileCommands.KEY_OFFSET, 0L)
        val limit = request.optInt(DikcizFileCommands.KEY_LIMIT, DikcizFileCommands.DEFAULT_LIST_LIMIT)
        val items = JSONArray()
        var hasMore: Boolean
        Files.newDirectoryStream(directory.toPath()).use { entries ->
            // The private app folder (BK-5) is invisible to file
            // commands, including listings of its parent.
            val iterator = entries.iterator().asSequence()
                .map { it.toFile() }
                .filter { !DikcizFileCommands.isProtectedPath(it) }
                .iterator()
            var skipped = 0L
            while (skipped < offset && iterator.hasNext()) {
                iterator.next()
                skipped++
            }
            while (items.length() < limit && iterator.hasNext()) {
                val entry = iterator.next()
                try {
                    val row = metadata(entry)
                    if (hash) addHash(row, entry, hashBudget)
                    items.put(row)
                } catch (exception: IOException) {
                    logger.warn(EVENT_ENTRY_UNAVAILABLE, mapOf(FIELD_ERROR_CLASS to exception.javaClass.simpleName))
                    items.put(
                        JSONObject()
                            .put(DikcizFileCommands.KEY_PATH, entry.absolutePath)
                            .put(KEY_NAME, entry.name)
                            .put(KEY_ERROR, DikcizFileCommands.ERROR_ACCESS_DENIED),
                    )
                }
            }
            hasMore = iterator.hasNext()
        }
        return JSONObject()
            .put(DikcizFileCommands.KEY_PATH, directory.path)
            .put(KEY_PARENT, directory.parent ?: JSONObject.NULL)
            .put(KEY_ITEMS, items)
            .put(DikcizFileCommands.KEY_OFFSET, offset)
            .put(DikcizFileCommands.KEY_LIMIT, limit)
            .put(KEY_HAS_MORE, hasMore)
    }

    private fun read(request: JSONObject): JSONObject {
        val file = DikcizFileCommands.file(request)
        requireRegularFile(file)
        val offset = request.optLong(DikcizFileCommands.KEY_OFFSET, 0L)
        val limit = request.optInt(DikcizFileCommands.KEY_LIMIT, DikcizFileCommands.DEFAULT_CHUNK_BYTES)
        val buffer = ByteArray(limit + 1)
        var count = 0
        RandomAccessFile(file, READ_MODE).use { input ->
            input.seek(offset)
            while (count < buffer.size) {
                val read = input.read(buffer, count, buffer.size - count)
                if (read < 0) break
                count += read
            }
        }
        val bytesRead = minOf(count, limit)
        val result = metadata(file)
        if (request.optBoolean(DikcizFileCommands.KEY_HASH, false)) {
            // Whole-file hash, independent of offset/limit chunk.
            addHash(result, file, HashBudget())
        }
        return result
            .put(DikcizFileCommands.KEY_OFFSET, offset)
            .put(DikcizFileCommands.KEY_LIMIT, limit)
            .put(KEY_BYTES_READ, bytesRead)
            .put(KEY_NEXT_OFFSET, offset + bytesRead)
            .put(KEY_EOF, count <= limit)
            .put(DikcizFileCommands.KEY_DATA_BASE64, Base64.getEncoder().encodeToString(buffer.copyOf(bytesRead)))
    }

    internal class HashFailure(val code: String) : Exception(code)

    companion object {
        internal const val KEY_SHA256 = "sha256"
        internal const val KEY_HASH_ERROR = "hashError"
        internal const val KEY_HASH_SKIPPED_REASON = "hashSkippedReason"
        internal const val HASH_SKIPPED_EXCEEDS_CAP = "exceeds_32mib_cap"
        internal const val HASH_SKIPPED_LIST_LIMIT = "list_hash_limit"
        internal const val HASH_SKIPPED_BYTE_BUDGET = "list_hash_byte_budget"
        internal const val HASH_ERROR_SYMLINK = "symlink_not_hashed"
        internal const val HASH_ERROR_CHANGED = "file_changed_during_hash"
        internal const val HASH_ERROR_INTERRUPTED = "hash_interrupted"

        /**
         * Streamed whole-file SHA-256 (64 KiB chunks). Re-verifies
         * the canonical path is not protected/credential and not a
         * symlink immediately before opening, checks interruption
         * between chunks, and detects size change mid-read.
         * Returns (hex digest, bytes hashed).
         */
        internal fun sha256WholeFile(
            entry: File,
            expectedSize: Long,
        ): Pair<String, Long> {
            if (Files.isSymbolicLink(entry.toPath())) {
                throw HashFailure(HASH_ERROR_SYMLINK)
            }
            val canonical = try {
                entry.canonicalFile
            } catch (ignored: IOException) {
                throw HashFailure(DikcizFileCommands.ERROR_ACCESS_DENIED)
            }
            if (DikcizFileCommands.isCredentialPath(canonical) ||
                DikcizFileCommands.isProtectedPath(canonical)
            ) {
                throw HashFailure(DikcizFileCommands.ERROR_ACCESS_DENIED)
            }
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            try {
                Files.newInputStream(canonical.toPath()).use { input ->
                    val buffer = ByteArray(HASH_CHUNK_BYTES)
                    while (true) {
                        if (Thread.currentThread().isInterrupted) {
                            throw HashFailure(HASH_ERROR_INTERRUPTED)
                        }
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > DikcizFileCommands.MAXIMUM_HASH_BYTES) {
                            throw HashFailure(HASH_ERROR_CHANGED)
                        }
                        digest.update(buffer, 0, read)
                    }
                }
            } catch (ignored: IOException) {
                throw HashFailure(DikcizFileCommands.ERROR_IO)
            }
            val sizeAfter = try {
                Files.size(canonical.toPath())
            } catch (ignored: IOException) {
                throw HashFailure(HASH_ERROR_CHANGED)
            }
            if (total != expectedSize || sizeAfter != expectedSize) {
                throw HashFailure(HASH_ERROR_CHANGED)
            }
            return DikcizCanonicalJson.hex(digest.digest()) to total
        }

        private const val HASH_CHUNK_BYTES = 65_536
        /** Per-call hash accounting (T2-1, v4 B7 DoS bounds). */
        internal class HashBudget {
            var hashedFiles: Int = 0
            var hashedBytes: Long = 0
        }

        /**
         * Attach sha256 (whole file) or sha256=null plus exactly one of
         * hashSkippedReason / hashError to [row]. Never throws for a
         * per-entry problem: list entries stay isolated, and a fileRead
         * chunk still returns when only its hash failed. Protected,
         * credential and symlinked paths are refused before opening.
         */
        internal fun addHash(row: JSONObject, entry: File, budget: HashBudget) {
            val attributes = try {
                Files.readAttributes(
                    entry.toPath(), BasicFileAttributes::class.java,
                    java.nio.file.LinkOption.NOFOLLOW_LINKS,
                )
            } catch (ignored: IOException) {
                row.put(KEY_SHA256, JSONObject.NULL)
                    .put(KEY_HASH_ERROR, DikcizFileCommands.ERROR_ACCESS_DENIED)
                return
            }
            if (!attributes.isRegularFile) {
                // Directories/other kinds carry no hash fields; a symlink
                // (not a regular file under NOFOLLOW) is refused loudly.
                if (attributes.isSymbolicLink) {
                    row.put(KEY_SHA256, JSONObject.NULL)
                        .put(KEY_HASH_ERROR, HASH_ERROR_SYMLINK)
                }
                return
            }
            val size = attributes.size()
            val skipped = when {
                size > DikcizFileCommands.MAXIMUM_HASH_BYTES ->
                    HASH_SKIPPED_EXCEEDS_CAP
                budget.hashedFiles >= DikcizFileCommands.MAXIMUM_LIST_HASH_FILES ->
                    HASH_SKIPPED_LIST_LIMIT
                budget.hashedBytes + size >
                    DikcizFileCommands.MAXIMUM_LIST_HASH_TOTAL_BYTES ->
                    HASH_SKIPPED_BYTE_BUDGET
                else -> null
            }
            if (skipped != null) {
                row.put(KEY_SHA256, JSONObject.NULL)
                    .put(KEY_HASH_SKIPPED_REASON, skipped)
                return
            }
            // Reserve budget before hashing, with no refund on
            // failure (review B-2): counting only successes let a
            // directory of late-failing files stream up to
            // 32 MiB each for hundreds of entries, bypassing the
            // 64-file / 64 MiB aggregate bound on the failure path.
            budget.hashedFiles++
            budget.hashedBytes += size
            try {
                val (digest, _) = sha256WholeFile(entry, size)
                row.put(KEY_SHA256, digest)
            } catch (exception: HashFailure) {
                row.put(KEY_SHA256, JSONObject.NULL)
                    .put(KEY_HASH_ERROR, exception.code)
            }
        }
        private const val READ_MODE = "r"
        private const val KEY_NAME = "name"
        private const val KEY_ERROR = "error"
        private const val KEY_PARENT = "parent"
        private const val KEY_ITEMS = "items"
        private const val KEY_HAS_MORE = "hasMore"
        private const val KEY_BYTES_READ = "bytesRead"
        private const val KEY_BYTES_WRITTEN = "bytesWritten"
        private const val KEY_NEXT_OFFSET = "nextOffset"
        private const val KEY_EOF = "eof"
        private const val KEY_KIND = "kind"
        private const val KEY_SIZE = "size"
        private const val KEY_MODIFIED_AT = "modifiedAtMilliseconds"
        private const val KEY_READABLE = "readable"
        private const val KEY_WRITABLE = "writable"
        private const val KIND_DIRECTORY = "directory"
        private const val KIND_FILE = "file"
        private const val EVENT_ENTRY_UNAVAILABLE = "file_entry_unavailable"
        private const val EVENT_FILE_WRITTEN = "file_written"
        private const val EVENT_DIRECTORY_CREATED = "directory_created"
        private const val FIELD_ERROR_CLASS = "error_class"
    }

    private fun write(request: JSONObject): JSONObject {
        val file = DikcizFileCommands.file(request)
        val offset = request.optLong(DikcizFileCommands.KEY_OFFSET, 0L)
        val overwrite = request.optBoolean(DikcizFileCommands.KEY_OVERWRITE, false)
        val data = try {
            Base64.getDecoder().decode(request.getString(DikcizFileCommands.KEY_DATA_BASE64))
        } catch (exception: IllegalArgumentException) {
            throw DikcizFileCommands.failure(DikcizFileCommands.ERROR_BASE64, exception)
        }
        if (data.size > DikcizFileCommands.MAXIMUM_CHUNK_BYTES) {
            throw DikcizFileCommands.failure(DikcizFileCommands.ERROR_CHUNK_SIZE)
        }
        val options = if (offset > 0L) {
            requireRegularFile(file)
            if (file.length() != offset) {
                throw DikcizFileCommands.failure(DikcizFileCommands.ERROR_OFFSET)
            }
            arrayOf(StandardOpenOption.WRITE, StandardOpenOption.APPEND)
        } else if (overwrite) {
            arrayOf(StandardOpenOption.WRITE, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)
        } else {
            arrayOf(StandardOpenOption.WRITE, StandardOpenOption.CREATE_NEW)
        }
        Files.newOutputStream(file.toPath(), *options).use { output -> output.write(data) }
        logger.info(EVENT_FILE_WRITTEN, mapOf(KEY_BYTES_WRITTEN to data.size))
        return metadata(file)
            .put(KEY_BYTES_WRITTEN, data.size)
            .put(KEY_NEXT_OFFSET, offset + data.size)
    }

    private fun mkdir(request: JSONObject): JSONObject {
        val file = DikcizFileCommands.file(request)
        if (request.optBoolean(DikcizFileCommands.KEY_PARENTS, false)) {
            Files.createDirectories(file.toPath())
        } else if (!file.isDirectory) {
            Files.createDirectory(file.toPath())
        }
        logger.info(EVENT_DIRECTORY_CREATED)
        return metadata(file)
    }

    private fun requireRegularFile(file: File) {
        val attributes = Files.readAttributes(file.toPath(), BasicFileAttributes::class.java)
        if (!attributes.isRegularFile) {
            throw DikcizFileCommands.failure(DikcizFileCommands.ERROR_NOT_FILE)
        }
    }

    private fun metadata(file: File): JSONObject {
        val attributes = Files.readAttributes(file.toPath(), BasicFileAttributes::class.java)
        return JSONObject()
            .put(DikcizFileCommands.KEY_PATH, file.absolutePath)
            .put(KEY_NAME, file.name)
            .put(KEY_KIND, if (attributes.isDirectory) KIND_DIRECTORY else KIND_FILE)
            .put(KEY_SIZE, attributes.size())
            .put(KEY_MODIFIED_AT, attributes.lastModifiedTime().toMillis())
            .put(KEY_READABLE, file.canRead())
            .put(KEY_WRITABLE, file.canWrite())
    }

}

internal object DikcizFileCommands {
    const val TYPE_FILE_LIST = "fileList"
    const val TYPE_FILE_READ = "fileRead"
    const val TYPE_FILE_WRITE = "fileWrite"
    const val TYPE_FILE_MKDIR = "fileMkdir"
    const val KEY_PATH = "path"
    const val KEY_OFFSET = "offset"
    const val KEY_LIMIT = "limit"
    const val KEY_DATA_BASE64 = "dataBase64"
    const val KEY_OVERWRITE = "overwrite"
    const val KEY_PARENTS = "parents"
    const val KEY_HASH = "hash"
    /** Whole-file hash caps (T2-1, v4 B7). */
    const val MAXIMUM_HASH_BYTES = 32L * 1024 * 1024
    const val MAXIMUM_LIST_HASH_FILES = 64
    const val MAXIMUM_LIST_HASH_TOTAL_BYTES = 64L * 1024 * 1024
    const val DEFAULT_LIST_LIMIT = 100
    const val MAXIMUM_LIST_LIMIT = 500
    const val DEFAULT_CHUNK_BYTES = 65_536
    const val MAXIMUM_CHUNK_BYTES = 262_144
    const val MAXIMUM_BASE64_CHARACTERS = (MAXIMUM_CHUNK_BYTES + 2) / 3 * 4
    const val MAXIMUM_PATH_CHARACTERS = 4096
    private const val MAXIMUM_JSON_INTEGER = 9_007_199_254_740_991L
    const val MAXIMUM_OFFSET = MAXIMUM_JSON_INTEGER - MAXIMUM_CHUNK_BYTES
    const val ERROR_ACCESS_DENIED = "file_access_denied"
    const val ERROR_NOT_FOUND = "file_not_found"
    const val ERROR_NOT_DIRECTORY = "not_a_directory"
    const val ERROR_NOT_FILE = "not_a_file"
    const val ERROR_EXISTS = "file_exists"
    const val ERROR_IO = "file_io_failed"
    const val ERROR_OFFSET = "file_offset_mismatch"
    const val ERROR_BASE64 = "invalid_base64"
    const val ERROR_CHUNK_SIZE = "file_chunk_too_large"
    val FIELDS = linkedMapOf(
        TYPE_FILE_LIST to setOf(KEY_PATH, KEY_OFFSET, KEY_LIMIT, KEY_HASH),
        TYPE_FILE_READ to setOf(KEY_PATH, KEY_OFFSET, KEY_LIMIT, KEY_HASH),
        TYPE_FILE_WRITE to setOf(KEY_PATH, KEY_OFFSET, KEY_DATA_BASE64, KEY_OVERWRITE),
        TYPE_FILE_MKDIR to setOf(KEY_PATH, KEY_PARENTS),
    )
    val REQUIRED_FIELDS = FIELDS.keys.associateWith { type ->
        when (type) {
            TYPE_FILE_WRITE -> setOf(KEY_PATH, KEY_DATA_BASE64)
            else -> setOf(KEY_PATH)
        }
    }
    val READ_ONLY_TYPES = setOf(TYPE_FILE_LIST, TYPE_FILE_READ)
    val TOOLS = linkedMapOf(
        "frecency_file_list" to TYPE_FILE_LIST,
        "frecency_file_read" to TYPE_FILE_READ,
        "frecency_file_write" to TYPE_FILE_WRITE,
        "frecency_file_mkdir" to TYPE_FILE_MKDIR,
    )
    private const val MESSAGE_INVALID = "invalid file command arguments"
    private const val MESSAGE_OPERATION_FAILED = "file operation failed"
    private const val MESSAGE_INVALID_PATH = "path must be a bounded absolute filesystem path"
    private val ENVELOPE_FIELDS = setOf(
        DikcizAutomationControlPlane.KEY_REQUEST_ID,
        DikcizAutomationControlPlane.KEY_TYPE,
    )

    fun validate(type: String, request: JSONObject, allowEnvelope: Boolean = false) {
        val allowed = FIELDS.getValue(type) + if (allowEnvelope) ENVELOPE_FIELDS else emptySet()
        if (request.keys().asSequence().any { it !in allowed } || REQUIRED_FIELDS.getValue(type).any { !request.has(it) }) {
            invalid()
        }
        file(request, false)
        if (request.has(KEY_OFFSET)) integer(request, KEY_OFFSET, 0L, MAXIMUM_OFFSET)
        if (request.has(KEY_LIMIT)) {
            integer(request, KEY_LIMIT, 1L, if (type == TYPE_FILE_LIST) MAXIMUM_LIST_LIMIT.toLong() else MAXIMUM_CHUNK_BYTES.toLong())
        }
        for (key in listOf(KEY_OVERWRITE, KEY_PARENTS, KEY_HASH)) {
            if (request.has(key) && request.opt(key) !is Boolean) invalid()
        }
        if (request.has(KEY_DATA_BASE64)) {
            val data = request.opt(KEY_DATA_BASE64)
            if (data !is String || data.length > MAXIMUM_BASE64_CHARACTERS) invalid()
        }
    }

    fun file(request: JSONObject, canonical: Boolean = true): File {
        val path = request.opt(KEY_PATH)
        if (path !is String || path.isBlank() || path.length > MAXIMUM_PATH_CHARACTERS || '\u0000' in path || !File(path).isAbsolute) {
            throw DikcizAutomationRequestException(DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED, MESSAGE_INVALID_PATH)
        }
        val resolved = if (canonical) File(path).canonicalFile else File(path)
        if (isCredentialPath(resolved)) throw failure(ERROR_ACCESS_DENIED)
        return resolved
    }

    private fun credentialFiles(): List<File> {
        // Lexical fallback keeps the credential record protected
        // (and the check JVM-testable) if external storage cannot
        // be resolved; on device the Environment path is used.
        val external = runCatching {
            android.os.Environment.getExternalStorageDirectory()
        }.getOrNull() ?: File("/sdcard")
        // Both the current Frecency tree and a not-yet-migrated
        // legacy Dikciz tree keep their credential record protected.
        return listOf(
            HomeConfigStore.CONFIGURATION_DIRECTORY_NAME,
            HomeConfigStore.LEGACY_CONFIGURATION_DIRECTORY_NAME,
        ).flatMap { directory ->
            val record = File(external, directory + "/" + DikcizRemoteAccessAuth.CONTROL_DIRECTORY_NAME + "/" + DikcizRemoteAccessAuth.RECORD_FILE_NAME).canonicalFile
            listOf(record, File(record.path + ".bak"), File(record.path + ".new"), File(record.path + ".lock"))
        }
    }

    /**
     * BK-5 (P3b-S1): the whole private app folder is closed to
     * raw file tools, not a list of folders inside it. The
     * protected root registered at attach is the app data
     * directory (parent of `filesDir`), so `files/`,
     * `databases/`, `shared_prefs/`, `cache/` and every future
     * private store are denied read, write, list, copy, move,
     * delete and search without being named. Comparison is on
     * the canonical path, so `..` segments and symlinks into
     * the folder resolve before the check, and a lexical check
     * covers both spellings of the folder
     * (`/data/data/<package>` and `/data/user/<n>/<package>`,
     * plus the device-encrypted `/data/user_de/<n>/<package>`)
     * for any user number, including a spelling whose canonical
     * form points at another user's copy.
     *
     * There are no exceptions. P3b-S1 step 0 found no guide,
     * tool text or test that uses file tools on `filesDir/logs`,
     * `share-inbox/`, `tasker-exports/` or `share-outbox/` today
     * (logs are documented under `/sdcard/Frecency/logs/`, the
     * share inbox has typed owner-only commands), so all four
     * stay closed with the rest of the folder.
     *
     * Before attach (no root registered) a lexical fail-closed
     * fallback denies any private-folder spelling for any
     * package, plus the legacy `files/control` /
     * `files/state-snapshots` segment sequences. Attach runs in
     * Application.onCreate before any command can arrive, so
     * the fallback only ever guards tests and early calls.
     *
     * This does not sandbox a shell running as the app itself;
     * an owner-granted shell keeps whatever its Android
     * identity permits. The file-tool guide says so.
     */
    @Volatile private var protectedRoots: List<File> = emptyList()

    @Volatile private var privatePackageName: String? = null

    fun attach(context: Context) {
        val appContext = context.applicationContext
        val filesDir = appContext.filesDir
        val dataDir = filesDir.parentFile ?: filesDir
        protectedRoots = listOf(dataDir.canonicalFile)
        privatePackageName = appContext.packageName
    }

    internal fun installProtectedRootsForTest(roots: List<File>) {
        protectedRoots = roots.map { it.canonicalFile }
        privatePackageName = null
    }

    internal fun installPrivateGuardForTest(
        dataDir: File,
        packageName: String,
    ) {
        protectedRoots = listOf(dataDir.canonicalFile)
        privatePackageName = packageName
    }

    fun isProtectedPath(file: File): Boolean {
        val canonical = runCatching { file.canonicalFile }
            .getOrDefault(file.absoluteFile)
        val roots = protectedRoots
        if (roots.any { root ->
                canonical.path == root.path ||
                    canonical.path.startsWith(
                        root.path + File.separator,
                    )
            }
        ) {
            return true
        }
        // Lexical spelling check on both the canonical and the
        // as-given absolute path: canonicalisation may rewrite
        // /data/data to /data/user/0, and a path into another
        // user's copy canonicalises to itself.
        val packageName = privatePackageName
        return listOf(canonical.path, file.absolutePath).any { path ->
            isPrivateFolderSpelling(path, packageName) ||
                (roots.isEmpty() && isLegacyProtectedSpelling(path))
        }
    }

    /** True when [file] is an ancestor of a protected root. */
    fun containsProtectedPath(file: File): Boolean {
        val canonical = runCatching { file.canonicalFile }
            .getOrDefault(file.absoluteFile)
        val roots = protectedRoots
        if (roots.any { root ->
                root.path.startsWith(canonical.path + File.separator)
            }
        ) {
            return true
        }
        if (isProtectedPath(canonical)) return true
        // Lexical ancestors of a private-folder spelling, e.g.
        // /data, /data/user, /data/user/10: moving or deleting
        // one would take the private folder with it.
        val packageName = privatePackageName
        return listOf(canonical.path, file.absolutePath).any { path ->
            isPrivateFolderAncestor(path, packageName) ||
                (roots.isEmpty() &&
                    path.split('/').filter { it.isNotEmpty() }
                        .lastOrNull() == "files")
        }
    }

    /**
     * True when [path] is `/data/data/<pkg>`,
     * `/data/user/<n>/<pkg>` or `/data/user_de/<n>/<pkg>`, or
     * anything beneath one. With a known [packageName] only
     * that package matches (any user number); without one, any
     * package matches (fail closed before attach).
     */
    private fun isPrivateFolderSpelling(
        path: String,
        packageName: String?,
    ): Boolean {
        val segments = path.split('/').filter { it.isNotEmpty() }
        val packageIndex = when {
            segments.size >= 3 &&
                segments[0] == "data" && segments[1] == "data" -> 2
            segments.size >= 4 && segments[0] == "data" &&
                (segments[1] == "user" || segments[1] == "user_de") &&
                segments[2].all { it.isDigit() } &&
                segments[2].isNotEmpty() -> 3
            else -> return false
        }
        return packageName == null ||
            segments[packageIndex] == packageName
    }

    /** True when [path] strictly contains a private folder. */
    private fun isPrivateFolderAncestor(
        path: String,
        packageName: String?,
    ): Boolean {
        val segments = path.split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty() || segments[0] != "data") return false
        return when (segments.size) {
            // /data contains every spelling.
            1 -> true
            // /data/data, /data/user, /data/user_de contain the
            // per-package / per-user folders beneath them.
            2 -> segments[1] in setOf("data", "user", "user_de")
            // /data/user/<n> contains that user's private folder.
            3 -> (segments[1] == "user" || segments[1] == "user_de") &&
                segments[2].isNotEmpty() &&
                segments[2].all { it.isDigit() }
            else -> false
        }
    }

    /** Pre-S1 protected segment sequences, unattached only. */
    private fun isLegacyProtectedSpelling(path: String): Boolean {
        val segments = path.split('/')
        return segments.zipWithNext().any { (parent, name) ->
            parent == "files" &&
                (name == "control" || name == "state-snapshots")
        }
    }

    fun isCredentialPath(file: File): Boolean =
        isProtectedPath(file) || DikcizBackups.isProtected(file) ||
            credentialFiles().any { it == file.canonicalFile }

    fun containsCredentials(file: File): Boolean =
        containsProtectedPath(file) ||
            DikcizBackups.containsProtected(file) ||
            credentialFiles().any { credential ->
                credential.toPath().startsWith(file.canonicalFile.toPath())
            }

    fun failure(code: String, cause: Throwable? = null): DikcizAutomationRequestException {
        return DikcizAutomationRequestException(code, MESSAGE_OPERATION_FAILED).apply {
            if (cause != null) initCause(cause)
        }
    }

    private fun integer(request: JSONObject, key: String, minimum: Long, maximum: Long) {
        val value = request.opt(key)
        if (value !is Int && value !is Long) invalid()
        if ((value as Number).toLong() !in minimum..maximum) invalid()
    }

    private fun invalid(): Nothing {
        throw DikcizAutomationRequestException(DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED, MESSAGE_INVALID)
    }
}
