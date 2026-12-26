package org.fossify.home.dikciz

import java.io.File
import org.json.JSONObject

/**
 * PL-8 8.5: what the backup list shows about the archives kept in the home. An archive is sealed, so its date,
 * content and version are only known when it is made here or opened with its passphrase; this private note remembers
 * them. It lives in the files directory, outside every archived root: it is never in a backup, and losing it only
 * means the list falls back to file dates.
 */
internal object DikcizBackupIndex {
    const val FILE_NAME = "backup-index.json"
    const val REMINDER_AFTER_DAYS = 30L
    val EXTENSIONS = setOf("dikciz-backup", "frecency-backup")

    private const val MAXIMUM_BYTES = 262_144
    private const val DAY_MILLISECONDS = 86_400_000L
    private const val KEY_LAST = "lastBackupAt"
    private const val KEY_ARCHIVES = "archives"

    /** What is inside one archive. */
    data class Details(
        val madeAt: Long,
        val preset: String,
        val appVersion: String,
        val pages: Int,
        val apps: Int,
        val history: Boolean,
    )

    data class Listed(val file: File, val bytes: Long, val fileDate: Long, val details: Details?) {
        /** The date from the content where it is known. */
        val date: Long get() = details?.madeAt?.takeIf { it > 0 } ?: fileDate
    }

    fun archives(filesDir: File, directory: File): List<Listed> {
        val known = read(filesDir).optJSONObject(KEY_ARCHIVES)
        return directory.listFiles().orEmpty()
            .filter { it.isFile && it.extension in EXTENSIONS }
            .map { file ->
                Listed(file, file.length(), file.lastModified(), known?.optJSONObject(file.name)?.let(::details))
            }
            .sortedByDescending { it.date }
    }

    /** A backup was just made: remember it and when. */
    fun recordMade(filesDir: File, archive: File, details: Details) =
        write(filesDir, archive, details) { it.put(KEY_LAST, details.madeAt) }

    /** A kept archive was opened with its passphrase: its content is known now. */
    fun recordOpened(filesDir: File, archive: File, details: Details) = write(filesDir, archive, details) { it }

    /** Whole days since the last backup, or null when there has never been one. */
    fun daysSinceLastBackup(filesDir: File, directory: File?, now: Long): Long? {
        val recorded = read(filesDir).optLong(KEY_LAST, 0)
        // Before this note existed, the newest kept file is the only evidence.
        val last = recorded.takeIf { it > 0 }
            ?: directory?.let { archives(filesDir, it).maxOfOrNull(Listed::date) }
            ?: return null
        return ((now - last) / DAY_MILLISECONDS).coerceAtLeast(0)
    }

    private fun write(filesDir: File, archive: File, details: Details, also: (JSONObject) -> JSONObject) {
        val document = read(filesDir)
        val previous = document.optJSONObject(KEY_ARCHIVES)
        val kept = JSONObject()
        previous?.keys()?.forEach { name ->
            if (File(archive.parentFile, name).isFile) kept.put(name, previous.get(name))
        }
        kept.put(
            archive.name,
            JSONObject()
                .put("madeAt", details.madeAt)
                .put("preset", details.preset)
                .put("appVersion", details.appVersion)
                .put("pages", details.pages)
                .put("apps", details.apps)
                .put("history", details.history),
        )
        // A note that cannot be written never fails the backup or the preview it describes.
        runCatching {
            DikcizAtomicFiles.write(
                File(filesDir, FILE_NAME),
                also(document.put(KEY_ARCHIVES, kept)).toString().toByteArray(Charsets.UTF_8),
            )
        }
    }

    private fun read(filesDir: File): JSONObject = runCatching {
        JSONObject(DikcizAtomicFiles.readBounded(File(filesDir, FILE_NAME), MAXIMUM_BYTES).toString(Charsets.UTF_8))
    }.getOrElse { JSONObject() }

    private fun details(row: JSONObject) = Details(
        madeAt = row.optLong("madeAt"),
        preset = row.optString("preset"),
        appVersion = row.optString("appVersion"),
        pages = row.optInt("pages"),
        apps = row.optInt("apps"),
        history = row.optBoolean("history"),
    )
}
