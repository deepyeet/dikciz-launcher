package org.fossify.home.dikciz

import android.content.Context
import java.io.File
import java.nio.charset.StandardCharsets
import org.json.JSONException
import org.json.JSONObject

internal data class DikcizHtmlWidgetPackage(
    val id: String,
    val title: String,
    val description: String,
    val html: String,
    val css: String,
    val javascript: String,
    val defaultSpan: DikcizGridSpan,
    val defaultHeightMode: HtmlWidgetHeightMode,
)

/**
 * Observable record of bundled-library packages quarantined by
 * Tier-0 maintenance (P1-T2): the package was skipped, its on-disk
 * copy left untouched, and Home kept loading. Surfaced in
 * Diagnostics; deduplicated by package + reason so repeated
 * maintenance passes do not grow it without bound.
 */
internal object LibraryQuarantineReport {
    internal data class Entry(
        val packageID: String,
        val reason: String,
        val atMilliseconds: Long,
    )

    private val entries = mutableListOf<Entry>()

    @Synchronized
    fun record(packageID: String, reason: String) {
        val bounded = reason.take(512)
        if (entries.any { it.packageID == packageID && it.reason == bounded }) {
            return
        }
        entries += Entry(packageID, bounded, System.currentTimeMillis())
        while (entries.size > 64) entries.removeAt(0)
    }

    @Synchronized
    fun snapshot(): List<Entry> = entries.toList()

    @Synchronized
    fun clear() = entries.clear()
}

internal class DikcizHtmlWidgetLibrary(
    private val environment: HomeStorageEnvironment,
    private val directory: File,
) {
    // Compatibility constructor: the library only ever opens
    // bundled assets through the environment, so build it without
    // touching Context storage APIs (JVM tests pass a stub
    // Context whose storage getters throw).
    constructor(context: Context, directory: File) : this(
        HomeStorageEnvironment(
            sharedStorageRoot = directory.parentFile ?: directory,
            appPrivateFilesDir = directory,
            hasSharedStorageAccess = { true },
            openAsset = { name -> context.assets.open(name) },
        ),
        directory,
    )

    /**
     * Seed or refresh every bundled package from APK assets.
     *
     * Absent packages are seeded. A present package whose
     * html/css/javascript hash is a shipped version of that
     * package (see [DikcizBundledWidgetRefresh]) is overwritten
     * from assets, so widget fixes in an APK upgrade actually
     * reach the picker; the manifest is bundled metadata and
     * refreshes with it. Owner-edited source (hash in no shipped
     * set) is left byte-identical. Files are written atomically
     * and only when their content differs.
     */
    /**
     * Tier-0 quarantine (P1-T2): this maintenance pass MUST NEVER
     * throw. It runs off the cold-start load path, and every
     * per-package failure — interrupted-replacement recovery,
     * asset read, oversized/corrupt on-disk copy, atomic replace —
     * quarantines that one package (recorded in
     * [LibraryQuarantineReport], existing target restored/left
     * untouched) and continues with its siblings. The 0.106.0
     * brick was exactly this pass throwing into config load.
     */
    // detekt: boundary - per-package quarantine: any failure is recorded and skipped, never thrown into Home
    @Suppress("TooGenericExceptionCaught")
    fun installBundledPackages() {
        try {
            ensureDirectory(directory, DIRECTORY_LABEL)
        } catch (exception: Exception) {
            LibraryQuarantineReport.record(
                DIRECTORY_LABEL,
                exception.message ?: exception::class.java.simpleName,
            )
            return
        }
        BUNDLED_PACKAGE_IDS.forEach { packageID ->
            var target: File? = null
            var existedBefore = false
            var snapshot: Map<String, PackageFileSnapshot>? = null
            try {
                // Directory resolution and snapshotting are inside
                // the quarantine try too: no per-package step may
                // throw out of this pass (review NB1).
                val resolved = packageDirectory(packageID)
                target = resolved
                existedBefore = resolved.exists()
                snapshot = if (existedBefore) {
                    snapshotPackage(resolved)
                } else {
                    null
                }
                installBundledPackage(packageID, resolved)
            } catch (exception: Exception) {
                val resolvedTarget = target
                LibraryQuarantineReport.record(
                    packageID,
                    exception.message ?: exception::class.java.simpleName,
                )
                if (resolvedTarget != null && snapshot != null) {
                    restorePackageSnapshot(resolvedTarget, snapshot)
                } else if (resolvedTarget != null &&
                    !existedBefore && resolvedTarget.exists()
                ) {
                    resolvedTarget.deleteRecursively()
                }
            }
        }
    }

    private fun installBundledPackage(packageID: String, target: File) {
        recoverInterruptedReplacement(packageID)
        val assetFiles = PACKAGE_FILE_NAMES.associateWith { name ->
            environment.openAsset("$ASSET_DIRECTORY/$packageID/$name")
                .bufferedReader(StandardCharsets.UTF_8)
                .use { reader -> reader.readText() }
        }
        if (!target.exists()) {
            ensureDirectory(target, packageID)
            assetFiles.forEach { (name, content) ->
                writeAtomicFile(File(target, name), content)
            }
            return
        }
        val oversized = PACKAGE_FILE_NAMES.firstOrNull { name ->
            File(target, name).length() > MAXIMUM_SOURCE_BYTES
        }
        if (oversized != null) {
            throw HomeConfigException(
                "$oversized exceeds the source size limit",
            )
        }
        // Present but unreadable is corrupt/edited, not absent:
        // leave it alone (recoverInterruptedReplacement above
        // already validated readable packages).
        val existing = existingSource(target, packageID) ?: return
        val current = DikcizBundledWidgetRefresh.BundledSource(
            packageId = packageID,
            html = assetFiles.getValue(HTML_FILE_NAME),
            css = assetFiles.getValue(CSS_FILE_NAME),
            javascript = assetFiles.getValue(JAVASCRIPT_FILE_NAME),
        )
        if (!DikcizBundledWidgetRefresh.libraryShouldWrite(
                packageID,
                existing,
                current,
            )
        ) {
            // Owner-edited (or unreadable) library copy: the
            // library is the picker's stock, but an edit is
            // still the owner's; never overwrite it.
            return
        }
        assetFiles.forEach { (name, content) ->
            val file = File(target, name)
            val onDisk = runCatching {
                file.readText(StandardCharsets.UTF_8)
            }.getOrNull()
            if (onDisk != content) {
                writeAtomicFile(file, content)
            }
        }
    }

    /**
     * Pre-maintenance state of one package file. Absent and
     * unreadable are distinct (review NB1): conflating them let a
     * failed pass delete an owner file it merely could not read
     * (oversized, transient IO error).
     */
    private sealed interface PackageFileSnapshot {
        data object Absent : PackageFileSnapshot
        data object Unreadable : PackageFileSnapshot
        data class Present(val content: String) : PackageFileSnapshot
    }

    private fun snapshotPackage(
        target: File,
    ): Map<String, PackageFileSnapshot> =
        PACKAGE_FILE_NAMES.associateWith { name ->
            val file = File(target, name)
            when {
                !file.exists() -> PackageFileSnapshot.Absent
                !file.isFile || file.length() > MAXIMUM_SOURCE_BYTES ->
                    PackageFileSnapshot.Unreadable
                else -> runCatching {
                    PackageFileSnapshot.Present(
                        file.readText(StandardCharsets.UTF_8),
                    )
                }.getOrDefault(PackageFileSnapshot.Unreadable)
            }
        }

    private fun restorePackageSnapshot(
        target: File,
        snapshot: Map<String, PackageFileSnapshot>,
    ) {
        snapshot.forEach { (name, state) ->
            runCatching {
                val file = File(target, name)
                when (state) {
                    // Was absent before the pass: a file the pass
                    // created is removed again.
                    PackageFileSnapshot.Absent -> {
                        if (file.isFile &&
                            file.length() <= MAXIMUM_SOURCE_BYTES
                        ) {
                            file.delete()
                        }
                    }
                    // Could not be read before the pass: never
                    // delete or overwrite what we cannot account for.
                    PackageFileSnapshot.Unreadable -> Unit
                    is PackageFileSnapshot.Present -> {
                        if (!file.isFile ||
                            file.readText(StandardCharsets.UTF_8) !=
                            state.content
                        ) {
                            writeAtomicFile(file, state.content)
                        }
                    }
                }
            }
        }
    }

    /** On-disk source of a present package, or null if unreadable. */
    private fun existingSource(
        target: File,
        packageID: String,
    ): DikcizBundledWidgetRefresh.BundledSource? {
        fun read(name: String): String? = runCatching {
            File(target, name).readText(StandardCharsets.UTF_8)
        }.getOrNull()
        val html = read(HTML_FILE_NAME) ?: return null
        val css = read(CSS_FILE_NAME) ?: return null
        val javascript = read(JAVASCRIPT_FILE_NAME) ?: return null
        return DikcizBundledWidgetRefresh.BundledSource(
            packageId = packageID,
            html = html,
            css = css,
            javascript = javascript,
        )
    }

    fun listPackages(): List<DikcizHtmlWidgetPackage> {
        ensureDirectory(directory, DIRECTORY_LABEL)
        return libraryPackageIDs()
            ?.asSequence()
            ?.mapNotNull(::loadPackageOrNull)
            ?.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { item -> item.title })
            ?.toList()
            ?: emptyList()
    }

    fun loadPackage(packageID: String): DikcizHtmlWidgetPackage {
        validatePackageID(packageID)
        ensureDirectory(directory, DIRECTORY_LABEL)
        recoverInterruptedReplacement(packageID)
        return readPackage(packageDirectory(packageID), packageID)
    }

    fun savePackage(widget: HtmlHomeWidget, packageID: String): DikcizHtmlWidgetPackage {
        validatePackageID(packageID)
        ensureDirectory(directory, DIRECTORY_LABEL)
        recoverInterruptedReplacement(packageID)
        val target = packageDirectory(packageID)
        val staging = recoveryDirectory(packageID, STAGING_SUFFIX)
        val backup = recoveryDirectory(packageID, BACKUP_SUFFIX)
        if (staging.exists()) {
            throw HomeConfigException("widget package $packageID has unfinished staging data")
        }
        if (backup.exists()) {
            throw HomeConfigException("widget package $packageID has unfinished backup data")
        }
        ensureDirectory(staging, "widget package staging")
        val packageValue = DikcizHtmlWidgetPackage(
            id = packageID,
            title = widget.title,
            description = widget.title,
            html = widget.html,
            css = widget.css,
            javascript = widget.javascript,
            defaultSpan = DikcizGridSpan(widget.cell.columnSpan, widget.cell.rowSpan),
            defaultHeightMode = widget.heightMode,
        )
        writePackage(staging, packageValue)
        readPackage(staging, packageID)
        publishStagedPackage(target, staging, backup, packageID)
        return packageValue
    }

    // detekt: boundary - one corrupt package must not hide healthy siblings from the picker
    @Suppress("TooGenericExceptionCaught")
    private fun loadPackageOrNull(packageID: String): DikcizHtmlWidgetPackage? {
        return try {
            loadPackage(packageID)
        } catch (exception: Exception) {
            LibraryQuarantineReport.record(
                packageID,
                exception.message ?: exception::class.java.simpleName,
            )
            null
        }
    }

    private fun readPackage(
        packageDirectory: File,
        expectedPackageID: String,
    ): DikcizHtmlWidgetPackage {
        validatePackageFiles(packageDirectory)
        val manifest = readManifest(File(packageDirectory, MANIFEST_FILE_NAME))
        requireExactKeys(manifest, MANIFEST_KEYS, "widget package manifest")
        val packageID = requirePackageID(manifest, KEY_ID)
        if (packageID != expectedPackageID) {
            throw HomeConfigException("widget package manifest ID does not match its directory")
        }
        // Accept MINIMUM_VERSION..CURRENT_VERSION: v1 manifests lack only the
        // optional heightMode, so rejecting them bricks config load for
        // packages seeded by older builds. Writes always emit CURRENT_VERSION.
        manifest.requireInt(KEY_VERSION, MINIMUM_VERSION, CURRENT_VERSION)
        return DikcizHtmlWidgetPackage(
            id = packageID,
            title = manifest.requireText(KEY_TITLE, MAXIMUM_TITLE_CHARACTERS),
            description = manifest.requireText(KEY_DESCRIPTION, MAXIMUM_DESCRIPTION_CHARACTERS),
            html = readSourceFile(packageDirectory, HTML_FILE_NAME, required = true),
            css = readSourceFile(packageDirectory, CSS_FILE_NAME, required = false),
            javascript = readSourceFile(packageDirectory, JAVASCRIPT_FILE_NAME, required = false),
            defaultSpan = manifest.requireSpan(),
            defaultHeightMode = manifest.optionalHeightMode(),
        )
    }

    private fun writePackage(directory: File, value: DikcizHtmlWidgetPackage) {
        writeAtomicFile(File(directory, HTML_FILE_NAME), value.html)
        if (value.css.isNotEmpty()) {
            writeAtomicFile(File(directory, CSS_FILE_NAME), value.css)
        }
        if (value.javascript.isNotEmpty()) {
            writeAtomicFile(File(directory, JAVASCRIPT_FILE_NAME), value.javascript)
        }
        writeAtomicFile(
            File(directory, MANIFEST_FILE_NAME),
            JSONObject()
                .put(KEY_VERSION, CURRENT_VERSION)
                .put(KEY_ID, value.id)
                .put(KEY_TITLE, value.title)
                .put(KEY_DESCRIPTION, value.description)
                .put(KEY_HEIGHT_MODE, value.defaultHeightMode.persistedValue)
                .put(KEY_SPAN, JSONObject()
                    .put(KEY_COLUMN_SPAN, value.defaultSpan.columnSpan)
                    .put(KEY_ROW_SPAN, value.defaultSpan.rowSpan))
                .toString(JSON_INDENTATION_SPACES),
        )
    }

    private fun readManifest(file: File): JSONObject {
        val content = readTextFile(file, MANIFEST_FILE_NAME)
        return try {
            JSONObject(content)
        } catch (exception: JSONException) {
            throw HomeConfigException("$MANIFEST_FILE_NAME is not valid JSON", exception)
        }
    }

    private fun readSourceFile(directory: File, name: String, required: Boolean): String {
        val file = File(directory, name)
        if (!file.exists() && !required) {
            return ""
        }
        val source = readTextFile(file, name)
        if (required && source.isBlank()) {
            throw HomeConfigException("$name must not be blank")
        }
        return source
    }

    // detekt: boundary - HomeConfigException passes through unwrapped; any other read failure converts to HomeConfigException with cause
    @Suppress("TooGenericExceptionCaught", "RethrowCaughtException")
    private fun readTextFile(file: File, label: String): String {
        if (!file.isFile) {
            throw HomeConfigException("$label is missing")
        }
        if (file.length() > MAXIMUM_SOURCE_BYTES) {
            throw HomeConfigException("$label exceeds the source size limit")
        }
        return try {
            file.readText(StandardCharsets.UTF_8).also { source ->
                if (source.contains(NUL_CHARACTER)) {
                    throw HomeConfigException("$label contains an invalid character")
                }
            }
        } catch (exception: HomeConfigException) {
            throw exception
        } catch (exception: Exception) {
            throw HomeConfigException("could not read $label", exception)
        }
    }

    private fun JSONObject.requireSpan(): DikcizGridSpan {
        val value = opt(KEY_SPAN)
        if (value !is JSONObject) {
            throw HomeConfigException("widget package span must be an object")
        }
        requireExactKeys(value, SPAN_KEYS, "widget package span")
        return DikcizGridSpan(
            columnSpan = value.requireInt(
                KEY_COLUMN_SPAN,
                DikcizGridRectangle.MINIMUM_SPAN,
                DikcizNativeGrid.MAXIMUM_COLUMNS,
            ),
            rowSpan = value.requireInt(
                KEY_ROW_SPAN,
                DikcizGridRectangle.MINIMUM_SPAN,
                DikcizNativeGrid.MAXIMUM_ROWS,
            ),
        )
    }

    private fun JSONObject.optionalHeightMode(): HtmlWidgetHeightMode {
        if (!has(KEY_HEIGHT_MODE)) {
            return HtmlWidgetHeightMode.Fixed
        }
        val value = opt(KEY_HEIGHT_MODE)
        if (value !is String) {
            throw HomeConfigException("widget package $KEY_HEIGHT_MODE is invalid")
        }
        return HtmlWidgetHeightMode.fromPersistedValue(value)
            ?: throw HomeConfigException("widget package $KEY_HEIGHT_MODE is invalid")
    }

    private fun JSONObject.requireInt(key: String, minimum: Int, maximum: Int): Int {
        val value = opt(key)
        if (value !is Number || value.toLong().toDouble() != value.toDouble()) {
            throw HomeConfigException("widget package $key must be an integer")
        }
        val number = value.toLong()
        if (number !in minimum.toLong()..maximum.toLong()) {
            throw HomeConfigException("widget package $key is out of range")
        }
        return number.toInt()
    }

    private fun JSONObject.requireText(key: String, maximumLength: Int): String {
        val value = opt(key)
        if (value !is String || value.isBlank() || value.length > maximumLength || value.contains(NUL_CHARACTER)) {
            throw HomeConfigException("widget package $key is invalid")
        }
        return value
    }

    private fun requirePackageID(value: JSONObject, key: String): String {
        val packageID = value.requireText(key, MAXIMUM_PACKAGE_ID_CHARACTERS)
        validatePackageID(packageID)
        return packageID
    }

    private fun requireExactKeys(value: JSONObject, allowed: Set<String>, context: String) {
        val keys = value.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key !in allowed) {
                throw HomeConfigException("$context has an unknown key: $key")
            }
        }
    }

    private fun validatePackageFiles(packageDirectory: File) {
        // Crash-orphaned atomic-write temps are invisible here and
        // cleaned up once old enough to be orphaned for certain
        // (review B2): a temp left by a killed library write must
        // never permanently quarantine the package. A young temp
        // may belong to a live concurrent write; it is ignored,
        // not deleted.
        DikcizAtomicFiles.cleanupOrphanedTemporaries(packageDirectory)
        val files = packageDirectory.listFiles()
            ?: throw HomeConfigException("widget package files are unavailable")
        files.forEach { file ->
            if (DikcizAtomicFiles.isTemporaryFile(file)) {
                return@forEach
            }
            if (!file.isFile || file.name !in PACKAGE_FILE_NAMES) {
                throw HomeConfigException("widget package has an unsupported file: ${file.name}")
            }
        }
    }

    private fun validatePackageID(packageID: String) {
        if (!PACKAGE_ID_PATTERN.matches(packageID)) {
            throw HomeConfigException("widget package ID must be a readable lowercase slug")
        }
    }

    private fun libraryPackageIDs(): Set<String>? {
        return directory.listFiles()
            ?.asSequence()
            ?.mapNotNull { file ->
                when {
                    file.isDirectory && PACKAGE_ID_PATTERN.matches(file.name) -> file.name
                    file.isDirectory -> recoveryPackageID(file.name)
                    else -> null
                }
            }
            ?.toSet()
    }

    private fun recoveryPackageID(directoryName: String): String? {
        return RECOVERY_DIRECTORY_PATTERN.matchEntire(directoryName)
            ?.groupValues
            ?.get(RECOVERY_PACKAGE_ID_GROUP)
    }

    private fun recoverInterruptedReplacement(packageID: String) {
        val target = packageDirectory(packageID)
        val staging = recoveryDirectory(packageID, STAGING_SUFFIX)
        val backup = recoveryDirectory(packageID, BACKUP_SUFFIX)
        when {
            target.exists() -> {
                readPackage(target, packageID)
                discardRecoveryDirectory(staging, "staging")
                discardRecoveryDirectory(backup, "backup")
            }

            staging.exists() && backup.exists() -> {
                if (isReadablePackage(staging, packageID)) {
                    publishRecoveredPackage(staging, target, packageID, "staging")
                    discardRecoveryDirectory(backup, "backup")
                } else {
                    publishRecoveredPackage(backup, target, packageID, "backup")
                    discardRecoveryDirectory(staging, "staging")
                }
            }

            staging.exists() -> publishRecoveredPackage(staging, target, packageID, "staging")
            backup.exists() -> publishRecoveredPackage(backup, target, packageID, "backup")
        }
    }

    private fun isReadablePackage(directory: File, packageID: String): Boolean {
        return try {
            readPackage(directory, packageID)
            true
        } catch (ignored: HomeConfigException) {
            false
        }
    }

    private fun publishStagedPackage(
        target: File,
        staging: File,
        backup: File,
        packageID: String,
    ) {
        if (!target.exists()) {
            publishRecoveredPackage(staging, target, packageID, "staging")
            return
        }
        readPackage(target, packageID)
        if (!target.renameTo(backup)) {
            throw HomeConfigException("could not retain widget package $packageID before replacement")
        }
        if (!staging.renameTo(target)) {
            if (!backup.renameTo(target)) {
                throw HomeConfigException("could not restore widget package $packageID after replacement failure")
            }
            throw HomeConfigException("could not publish widget package $packageID")
        }
        readPackage(target, packageID)
        discardRecoveryDirectory(backup, "backup")
    }

    private fun publishRecoveredPackage(
        source: File,
        target: File,
        packageID: String,
        sourceLabel: String,
    ) {
        val packageValue = readPackage(source, packageID)
        if (source.renameTo(target)) {
            readPackage(target, packageID)
            return
        }
        val publish = recoveryDirectory(packageID, PUBLISH_SUFFIX)
        discardRecoveryDirectory(publish, "temporary publish")
        ensureDirectory(publish, "widget package temporary publish")
        writePackage(publish, packageValue)
        readPackage(publish, packageID)
        if (!publish.renameTo(target)) {
            throw HomeConfigException("could not recover widget package $packageID")
        }
        readPackage(target, packageID)
        discardRecoveryDirectory(source, sourceLabel)
    }

    private fun discardRecoveryDirectory(recovery: File, label: String) {
        if (!recovery.exists()) {
            return
        }
        if (!recovery.isDirectory) {
            throw HomeConfigException("widget package $label data is unavailable")
        }
        DikcizAtomicFiles.cleanupOrphanedTemporaries(recovery)
        val files = recovery.listFiles()
            ?: throw HomeConfigException("widget package $label data is unavailable")
        // Atomic-write temps inside a recovery directory are
        // discardable like the package files themselves (B2);
        // anything else unknown still refuses the discard.
        if (files.any { file ->
                !DikcizAtomicFiles.isTemporaryFile(file) &&
                    (!file.isFile || file.name !in RECOVERY_FILE_NAMES)
            }
        ) {
            throw HomeConfigException("widget package $label data is unsafe to discard")
        }
        files.forEach { file ->
            if (!file.delete()) {
                throw HomeConfigException("could not discard widget package $label file")
            }
        }
        if (!recovery.delete()) {
            throw HomeConfigException("could not discard widget package $label directory")
        }
    }

    private fun packageDirectory(packageID: String): File {
        val root = directory.canonicalFile
        val candidate = File(root, packageID).canonicalFile
        if (candidate.parentFile != root) {
            throw HomeConfigException("widget package path escapes the library")
        }
        return candidate
    }

    private fun recoveryDirectory(packageID: String, suffix: String): File {
        return packageDirectory("$RECOVERY_DIRECTORY_PREFIX$packageID$suffix")
    }

    private fun ensureDirectory(directory: File, label: String) {
        if (directory.exists() && !directory.isDirectory) {
            throw HomeConfigException("$label directory is unavailable")
        }
        if (!directory.exists() && !directory.mkdirs()) {
            throw HomeConfigException("$label directory could not be created")
        }
    }

    // detekt: boundary - any atomic write failure converts to HomeConfigException with cause
    @Suppress("TooGenericExceptionCaught")
    private fun writeAtomicFile(target: File, content: String) {
        try {
            DikcizAtomicFiles.write(target, content.toByteArray(StandardCharsets.UTF_8))
        } catch (exception: Exception) {
            throw HomeConfigException("could not save ${target.name}", exception)
        }
    }

    private companion object {
        const val ASSET_DIRECTORY = "widget-library"
        const val BACKUP_SUFFIX = ".backup"
        const val CSS_FILE_NAME = "style.css"
        const val CURRENT_VERSION = 2
        const val DIRECTORY_LABEL = "widget-library"
        const val HTML_FILE_NAME = "index.html"
        const val JAVASCRIPT_FILE_NAME = "script.js"
        const val JSON_INDENTATION_SPACES = 2
        const val KEY_DESCRIPTION = "description"
        const val KEY_HEIGHT_MODE = "heightMode"
        const val KEY_COLUMN_SPAN = "columnSpan"
        const val KEY_ID = "id"
        const val KEY_ROW_SPAN = "rowSpan"
        const val KEY_TITLE = "title"
        const val KEY_VERSION = "version"
        const val KEY_SPAN = "span"
        const val MANIFEST_FILE_NAME = "widget.json"
        const val MAXIMUM_DESCRIPTION_CHARACTERS = 512
        const val MAXIMUM_PACKAGE_ID_CHARACTERS = 80
        const val MAXIMUM_SOURCE_BYTES =
            HtmlWidgetResourceLimits.MAXIMUM_SOURCE_BYTES.toLong()
        const val MAXIMUM_TITLE_CHARACTERS = 120
        const val MINIMUM_VERSION = 1
        const val NUL_CHARACTER = '\u0000'
        const val PUBLISH_SUFFIX = ".publish"
        const val RECOVERY_DIRECTORY_PREFIX = "."
        const val RECOVERY_PACKAGE_ID_GROUP = 1
        const val STAGING_SUFFIX = ".staging"
        // Hardened fork: only search/frequent-apps oriented packages are
        // seeded; sensor/notification/markets packages are not installed.
        val BUNDLED_PACKAGE_IDS = listOf(
            "home-dashboard",
            "command-deck",
            "quick-apps",
            "quick-note",
            "notifications-important",
            // T8 consented data widgets: each renders nothing but
            // an enrolment hint until the owner consents its exact
            // address + source hash for the projection kind.
            "agenda",
            "contacts-quick",
            "frecency-apps",
            "device-status",
            "clock-alarm",
            "weather",
            "muse-status",
        )
        val MANIFEST_KEYS = setOf(
            KEY_VERSION,
            KEY_ID,
            KEY_TITLE,
            KEY_DESCRIPTION,
            KEY_HEIGHT_MODE,
            KEY_SPAN,
        )
        val PACKAGE_FILE_NAMES = listOf(HTML_FILE_NAME, CSS_FILE_NAME, JAVASCRIPT_FILE_NAME, MANIFEST_FILE_NAME)
        val PACKAGE_ID_PATTERN = Regex("^[a-z][a-z0-9-]*$")
        val RECOVERY_DIRECTORY_PATTERN = Regex(
            "^\\.([a-z][a-z0-9-]*)\\.(?:staging|backup)$",
        )
        val RECOVERY_FILE_NAMES = PACKAGE_FILE_NAMES + PACKAGE_FILE_NAMES.map { name -> "$name.new" }
        val SPAN_KEYS = setOf(KEY_COLUMN_SPAN, KEY_ROW_SPAN)
    }
}
