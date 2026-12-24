package org.fossify.home.dikciz

import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * P3b-T3: staged, crash-safe restore mechanics
 * (WINDOW §2.8). Order in [DikcizBackups.restore]:
 * everything staged and validated, rollback snapshot taken,
 * checkpoint written, one committed marker written to disk,
 * then config folder, history and search documents applied
 * (each step idempotent), marker removed. Process death
 * before the marker: recovery rolls back config and history
 * to the old state. Process death after it: recovery
 * finishes the apply from the retained stage. Search
 * documents are additive upserts and are never deleted by
 * restore or rollback, so the old-or-new claim covers the
 * config tree and history; documents only move forward.
 * Power loss is not proven: the config tree copy is not
 * fsynced (see P3B-FULL-GATE.md claim scoping).
 *
 * Restore touches only the config folder, the HISTORY
 * stores (when history is applied) and search documents.
 * Authorization stores are never read, written or deleted
 * here (BK-3): what was on stays on, what was off stays off.
 */
internal object DikcizBackupRestore {
    /**
     * Test-only crash injection. Production never sets this.
     * Points: afterCheckpoint, afterMarker, afterConfig,
     * afterHistory, afterDocuments. A hook throwing an
     * [Error] simulates process death: it bypasses the
     * restore failure handler exactly as a kill would.
     */
    @Volatile
    var crashHook: ((String) -> Unit)? = null

    fun crashPoint(point: String) {
        crashHook?.invoke(point)
    }

    /** Search-document port; production adapts LocalSearchIndex. */
    interface DocumentStore {
        fun ownerDocuments(): List<DikcizBackupV3.SearchDocument>
        fun restoreDocuments(
            documents: List<DikcizBackupV3.SearchDocument>,
        )

        /**
         * Refuses (typed failure) when upserting [documents]
         * would exceed the store's total capacity, counting
         * only incoming collection+ID pairs not already
         * present. Called at preview and again before the
         * restore checkpoint, so a deterministic capacity
         * failure can never strand a committed restore
         * half-applied (review A2).
         */
        fun checkRestoreCapacity(
            documents: List<DikcizBackupV3.SearchDocument>,
        )
    }

    /** JVM test seam; null in production. */
    @Volatile
    var documentStoreOverride: DocumentStore? = null

    /** Source identity seam for the cross-ID gate (X-1). */
    @Volatile
    var sourcePackageOverride: String? = null

    @Volatile
    var sourceVersionOverride: String? = null

    /**
     * Host-ownership seam: production asks AppWidgetManager;
     * JVM tests state it directly. Null means use Android.
     */
    @Volatile
    var hostOwnsOverride: ((Int, String) -> Boolean)? = null

    // --- history stores ---

    fun hasHistory(filesDir: File): Boolean =
        DikcizBackupV3.HISTORY_FILES.any {
            File(filesDir, it).isFile &&
                File(filesDir, it).length() > 0L
        }

    /**
     * History rows for export. An unreadable or unparseable
     * history file is left out and named; it never blocks
     * the backup (WINDOW §2.7).
     */
    fun historyRows(
        filesDir: File,
    ): Pair<JSONArray, List<String>> {
        val rows = JSONArray()
        val omitted = mutableListOf<String>()
        for (name in DikcizBackupV3.HISTORY_FILES) {
            val file = File(filesDir, name)
            if (!file.isFile) continue
            val data = runCatching {
                val bytes = file.readBytes()
                // History stores are JSON; a corrupt one is
                // omitted rather than archived as poison.
                JSONObject(bytes.toString(Charsets.UTF_8))
                bytes
            }.getOrNull()
            if (data == null) {
                omitted += name
            } else {
                rows.put(
                    JSONObject()
                        .put("name", name)
                        .put(
                            "sha256",
                            DikcizBackupCodec.digest(data),
                        )
                        .put(
                            "data",
                            java.util.Base64.getEncoder()
                                .encodeToString(data),
                        ),
                )
            }
        }
        return rows to omitted
    }

    /**
     * Snapshots current history into [rollbackDir] so a
     * pre-marker crash can restore it byte for byte,
     * including which files were absent.
     */
    fun snapshotHistory(filesDir: File, rollbackDir: File) {
        val present = JSONArray()
        for (name in DikcizBackupV3.HISTORY_FILES) {
            val source = File(filesDir, name)
            if (!source.isFile) continue
            val target = File(rollbackDir, "history/$name")
            target.parentFile?.mkdirs()
            DikcizAtomicFiles.write(target, source.readBytes())
            present.put(name)
        }
        DikcizAtomicFiles.write(
            File(rollbackDir, "history-manifest.json"),
            JSONObject().put("present", present).toString()
                .toByteArray(Charsets.UTF_8),
        )
    }

    fun rollbackHistory(filesDir: File, rollbackDir: File) {
        val manifestFile = File(rollbackDir, "history-manifest.json")
        if (!manifestFile.isFile) return
        // IF-01: in-memory stores stop writing, then drop
        // RAM, around the file replacement (review A-3).
        DikcizGraphSessionHooks.notifyStoresReplacing()
        try {
            rollbackHistoryFiles(filesDir, rollbackDir)
        } finally {
            DikcizGraphSessionHooks.notifyStoresReplaced()
        }
    }

    private fun rollbackHistoryFiles(
        filesDir: File,
        rollbackDir: File,
    ) {
        val manifestFile = File(rollbackDir, "history-manifest.json")
        val present = JSONObject(
            manifestFile.readText(Charsets.UTF_8),
        ).getJSONArray("present")
        val presentNames = (0 until present.length())
            .map { present.getString(it) }.toSet()
        for (name in DikcizBackupV3.HISTORY_FILES) {
            val target = File(filesDir, name)
            if (name in presentNames) {
                val source = File(rollbackDir, "history/$name")
                target.parentFile?.mkdirs()
                DikcizAtomicFiles.write(target, source.readBytes())
            } else {
                DikcizAtomicFiles.delete(target)
            }
        }
    }

    /**
     * Applies staged history byte for byte. Stores absent
     * from the archive are deleted, so a second export
     * equals the first (X-1). Idempotent.
     */
    fun applyHistory(filesDir: File, stageDir: File) {
        DikcizGraphSessionHooks.notifyStoresReplacing()
        try {
            applyHistoryFiles(filesDir, stageDir)
        } finally {
            DikcizGraphSessionHooks.notifyStoresReplaced()
        }
    }

    private fun applyHistoryFiles(filesDir: File, stageDir: File) {
        for (name in DikcizBackupV3.HISTORY_FILES) {
            val staged = File(stageDir, "history/$name")
            val target = File(filesDir, name)
            if (staged.isFile) {
                target.parentFile?.mkdirs()
                DikcizAtomicFiles.write(target, staged.readBytes())
            } else {
                DikcizAtomicFiles.delete(target)
            }
        }
    }

    // --- share-restore preservation ---

    /**
     * Copies live paths a shared layout must not overwrite
     * (HTML widget state/items, unused widget packages,
     * wallpaper when the archive carries none) into the
     * staged tree where the archive has nothing. Runs
     * before the committed marker, so a crash here changes
     * no live byte.
     */
    fun preserveLiveSharePaths(liveRoot: File, stagedRoot: File) {
        val livePages = File(liveRoot, "pages")
        if (livePages.isDirectory) {
            livePages.walkTopDown()
                .filter { it.isFile }
                .forEach { file ->
                    val relative = file.relativeTo(liveRoot)
                        .invariantSeparatorsPath
                    val parts = relative.split('/')
                    val preserved = parts.last() == "state.json" ||
                        parts.last() == ".dikciz-widget" ||
                        "items" in parts
                    if (!preserved) return@forEach
                    if (DikcizAtomicFiles.isTemporaryFile(file)) {
                        return@forEach
                    }
                    val target = File(stagedRoot, relative)
                    if (!target.exists()) {
                        target.parentFile?.mkdirs()
                        DikcizAtomicFiles.write(
                            target, file.readBytes(),
                        )
                    }
                }
        }
        // Inline HTML widget state in page definitions: the
        // shared layout carries none, so live state by widget
        // ID is merged into staged page files.
        val liveConfig = runCatching {
            val file = File(liveRoot, "config.json")
            if (file.isFile) {
                JSONObject(file.readText(Charsets.UTF_8))
            } else {
                null
            }
        }.getOrNull()
        val stagedPages = File(stagedRoot, "pages")
        if (liveConfig != null && stagedPages.isDirectory) {
            stagedPages.walkTopDown()
                .filter { it.isFile && it.name.endsWith(".json") }
                .forEach { staged ->
                    val json = runCatching {
                        JSONObject(staged.readText(Charsets.UTF_8))
                    }.getOrNull() ?: return@forEach
                    val merged = DikcizBackupV3.mergeLiveLearning(
                        liveConfig, json,
                    )
                    if (merged.toString() != json.toString()) {
                        DikcizAtomicFiles.write(
                            staged,
                            merged.toString()
                                .toByteArray(Charsets.UTF_8),
                        )
                    }
                }
        }
        for (rootName in listOf("widget-library", "wallpapers")) {
            val liveDir = File(liveRoot, rootName)
            if (!liveDir.isDirectory) continue
            val stagedDir = File(stagedRoot, rootName)
            val stagedHasContent = stagedDir.isDirectory &&
                stagedDir.walkTopDown().any { it.isFile }
            if (rootName == "wallpapers" && stagedHasContent) continue
            liveDir.walkTopDown()
                .filter { it.isFile }
                .forEach { file ->
                    if (DikcizAtomicFiles.isTemporaryFile(file)) {
                        return@forEach
                    }
                    val relative = file.relativeTo(liveRoot)
                        .invariantSeparatorsPath
                    val target = File(stagedRoot, relative)
                    if (!target.exists()) {
                        target.parentFile?.mkdirs()
                        DikcizAtomicFiles.write(
                            target, file.readBytes(),
                        )
                    }
                }
        }
    }
}
