package org.fossify.home.dikciz

import java.io.File
import java.nio.charset.StandardCharsets
import org.json.JSONArray
import org.json.JSONObject

/**
 * Pre-removal preservation archive (spec v2.1 RB8): before any
 * removal/discard of quarantined raw data, copy the affected raw
 * files/dirs/JSON to app-private
 * `quarantine-archive/<epochMs>-<reason>/` with a manifest.json.
 * Best-effort: a failed archive never blocks the owner's explicit
 * removal, but the result is surfaced to diagnostics. Retention is
 * max 10 snapshots / 4 MiB total, FIFO; per-file cap matches the
 * configuration document cap. Excluded from backups/sync by living
 * in app-private storage.
 */
internal object DikcizQuarantineArchive {
    const val DIRECTORY_NAME = "quarantine-archive"
    const val MAXIMUM_SNAPSHOTS = 10
    const val MAXIMUM_TOTAL_BYTES = 4L * 1024 * 1024

    data class Entry(
        val relativePath: String,
        val source: File?,
        val rawText: String? = null,
        val errorCode: String? = null,
    )

    /** Returns the snapshot directory, or null when nothing was archived. */
    fun archive(
        appPrivateFilesDir: File,
        reason: String,
        entries: List<Entry>,
        now: Long = System.currentTimeMillis(),
    ): File? {
        if (entries.isEmpty()) return null
        return runCatching {
            val root = File(appPrivateFilesDir, DIRECTORY_NAME)
            if (!root.isDirectory && !root.mkdirs()) return@runCatching null
            val safeReason = reason.replace(Regex("[^A-Za-z0-9_.-]"), "-")
                .take(48).ifEmpty { "removal" }
            var snapshot = File(root, "$now-$safeReason")
            var suffix = 1
            while (snapshot.exists()) {
                snapshot = File(root, "$now-$safeReason-${suffix++}")
            }
            if (!snapshot.mkdirs()) return@runCatching null
            val manifestEntries = JSONArray()
            var copiedBytes = 0L
            entries.forEach { entry ->
                val relative = entry.relativePath
                    .replace('\\', '/')
                    .split('/')
                    .filter { it.isNotEmpty() && it != "." && it != ".." }
                    .joinToString("/")
                    .ifEmpty { "raw" }
                val bytes = when {
                    entry.rawText != null ->
                        entry.rawText.toByteArray(StandardCharsets.UTF_8)
                    entry.source?.isFile == true ->
                        readCapped(entry.source)
                    entry.source?.isDirectory == true -> {
                        copiedBytes += copyDirectoryCapped(
                            entry.source,
                            File(snapshot, relative),
                            MAXIMUM_TOTAL_BYTES - copiedBytes,
                        )
                        null
                    }
                    else -> null
                }
                if (bytes != null) {
                    val capped = bytes.copyOf(
                        minOf(
                            bytes.size.toLong(),
                            HomeConfigStore.MAXIMUM_CONFIGURATION_DOCUMENT_BYTES.toLong(),
                            (MAXIMUM_TOTAL_BYTES - copiedBytes).coerceAtLeast(0),
                        ).toInt(),
                    )
                    val target = File(snapshot, relative)
                    target.parentFile?.mkdirs()
                    DikcizAtomicFiles.write(target, capped)
                    copiedBytes += capped.size
                }
                manifestEntries.put(
                    JSONObject()
                        .put("relativePath", relative)
                        .put("errorCode", entry.errorCode ?: JSONObject.NULL),
                )
            }
            val manifest = JSONObject()
                .put("archivedAtEpochMilliseconds", now)
                .put("reason", safeReason)
                .put("entries", manifestEntries)
            DikcizAtomicFiles.write(
                File(snapshot, "manifest.json"),
                manifest.toString(2).toByteArray(StandardCharsets.UTF_8),
            )
            prune(root)
            snapshot
        }.getOrNull()
    }

    private fun readCapped(file: File): ByteArray {
        val cap = HomeConfigStore.MAXIMUM_CONFIGURATION_DOCUMENT_BYTES
        return file.inputStream().use { stream ->
            val buffer = ByteArray(minOf(cap, 64 * 1024))
            val out = java.io.ByteArrayOutputStream()
            while (out.size() < cap) {
                val read = stream.read(
                    buffer,
                    0,
                    minOf(buffer.size, cap - out.size()),
                )
                if (read < 0) break
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }
    }

    private fun copyDirectoryCapped(
        source: File,
        target: File,
        budget: Long,
    ): Long {
        if (budget <= 0) return 0
        var copied = 0L
        val files = source.walkTopDown()
            .filter { it.isFile }
            .sortedBy { it.relativeTo(source).path }
            .toList()
        for (file in files) {
            if (copied >= budget) break
            val relative = file.relativeTo(source).path
            val bytes = readCapped(file)
            val capped = bytes.copyOf(
                minOf(bytes.size.toLong(), budget - copied).toInt(),
            )
            val destination = File(target, relative)
            destination.parentFile?.mkdirs()
            DikcizAtomicFiles.write(destination, capped)
            copied += capped.size
        }
        return copied
    }

    private fun prune(root: File) {
        val snapshots = root.listFiles().orEmpty()
            .filter { it.isDirectory }
            .sortedBy { it.name }
        val excessCount = snapshots.size - MAXIMUM_SNAPSHOTS
        var remaining = snapshots.toMutableList()
        if (excessCount > 0) {
            snapshots.take(excessCount).forEach { deleteTree(it) }
            remaining = snapshots.drop(excessCount).toMutableList()
        }
        fun totalBytes(): Long = remaining.sumOf { snapshot ->
            snapshot.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        }
        while (remaining.size > 1 && totalBytes() > MAXIMUM_TOTAL_BYTES) {
            deleteTree(remaining.removeAt(0))
        }
    }

    private fun deleteTree(file: File) {
        if (file.isDirectory) {
            file.listFiles().orEmpty().forEach(::deleteTree)
        }
        file.delete()
    }
}
