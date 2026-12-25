package org.fossify.home.dikciz

import java.io.File

/**
 * Learned-history epoch (P3a re-review B1): reset bumps it,
 * and every write-back path that can recreate a reset store
 * captures it before the reset can interleave — at dock
 * scan start for a refresh result, at load start for the
 * surface-state read, at queue time for an executor write —
 * and re-checks it under [lock] at the moment it would
 * publish or write. A capture from before the bump is
 * stale and the publish/write is dropped, so a held or
 * in-flight pre-reset result, a debounced write already
 * handed to the dock executor, and a load racing the
 * delete cannot resurrect pre-reset state after the reset.
 *
 * One lock serializes the bump + holder clears + file
 * deletes in [LearnedReset.clearAll] against the guarded
 * check-and-write/publish sections: a guarded write either
 * completes before the reset (its file is then deleted) or
 * observes the bumped epoch and drops. The lock is held
 * across small file writes/deletes on the dock executor
 * and across the user-initiated reset on the main thread;
 * contention is bounded by those writes.
 */
internal object DikcizLearnedEpoch {
    private val lock = Any()

    @Volatile
    private var epoch: Long = 0L

    /**
     * Epoch to capture at scan/load/queue start. Takes
     * the lock so a capture cannot slip between a reset's
     * bump and its deletes and then read pre-reset stores
     * under the new epoch.
     */
    fun current(): Long = withLock { epoch }

    fun isCurrent(captured: Long): Boolean = epoch == captured

    /** Run [block] serialized against reset and guarded writes. */
    fun <T> withLock(block: () -> T): T = synchronized(lock, block)

    /** Bump; call only under [withLock] (reset). */
    fun bumpLocked() {
        epoch += 1
    }
}

/**
 * Reset learned history (P3a-T4 + F3/IF-15): AG-W is the
 * sole deleter of the graph, query memory, wrapped key
 * file and Keystore entry; this object deletes the other
 * learned stores and invalidates P3a's in-memory holders.
 * Pins, hidden apps and layout are config, not learned
 * stores, and are untouched.
 */
internal object LearnedReset {
    /** Relative to filesDir; deleted by this object. */
    val storePaths: List<String> = listOf(
        "frecency-events.json",
        "frecency-signals.json",
        "frecency-seasonal.json",
        "frecency-dock-stability.json",
        "control/share-pair-ranking.json",
        "frecency-dock-row.json",
        "frecency/surface-state-v1.json",
    )

    /** Relative to filesDir; deleted only by AG-W. */
    val agwStorePaths: List<String> = listOf(
        "app-graph-v1.json",
        "query-prior-v1.json",
        "query-prior-key-v1.json",
    )

    const val AGW_KEYSTORE_ALIAS =
        "dikciz-query-prior-wrap-v1"

    data class Result(
        val failedPaths: List<String>,
        val graphResult: ClearResult?,
    ) {
        /** Null graphResult means it did not finish in time. */
        val graphCleared: Boolean =
            graphResult?.let {
                it.graphCleared && it.queryCleared &&
                    it.keyCleared
            } ?: false
        val complete: Boolean =
            failedPaths.isEmpty() && graphCleared
    }

    /**
     * Full reset order (F3): [graphClear] first, outside
     * the epoch lock and (by the caller's construction)
     * not on the main thread, waiting at most the caller's
     * bound; then the epoch bump, holder clears and file
     * deletes under the lock. A surface update that began
     * before the bump and still knew the old graph is
     * discarded by its captured epoch. Nobody waits for
     * the graph thread while holding the lock, and the
     * graph thread never needs the epoch lock.
     */
    @Volatile
    var restoreInProgress: Boolean = false
        private set

    /**
     * PL-0.6 review (F3e): bumped at every restore start,
     * under [claimLock] + the epoch lock. A reset captures
     * it at claim time and threads it to both halves; if
     * it changed by the time either half runs — including
     * a restore that already finished, when
     * [restoreInProgress] is false again — that half is
     * superseded and must not delete restored stores.
     * The graph wiring reads this same counter, so the
     * two halves cannot disagree about which restore won.
     */
    @Volatile
    var restoreGeneration: Long = 0L
        private set

    // Reset and restore claim against each other
    // atomically: onStoresReplacing takes claimLock too,
    // so a reset either claims before a restore starts
    // (and is then superseded by generation) or sees the
    // restore flag and refuses whole. A second reset
    // refuses instead of interleaving two clears.
    // Lock order everywhere: wiring restoreLock, then
    // claimLock, then the epoch lock; never reversed.
    private val claimLock = Any()
    private var resetClaimed = false
    private var restoreDepth = 0

    fun reset(
        filesDir: File,
        epochClear: (File, Long) -> List<String> =
            { dir, generation -> clearAll(dir, generation) },
        graphClear: (Long) -> ClearResult?,
    ): Result {
        val generationAtClaim: Long
        synchronized(claimLock) {
            // F3b: Reset during restore refuses whole; no
            // graph clear, no epoch file deletes, restored
            // files stay byte-identical.
            if (restoreInProgress) {
                return Result(
                    listOf("restore in progress"),
                    ClearResult(false, false, false),
                )
            }
            if (resetClaimed) {
                return Result(
                    listOf("reset in progress"),
                    ClearResult(false, false, false),
                )
            }
            resetClaimed = true
            generationAtClaim = restoreGeneration
        }
        try {
            val graphResult = graphClear(generationAtClaim)
            // A restore that started during the graph wait
            // wins even if it already finished: the flag
            // alone would read false again here and the
            // epoch half would delete restored stores.
            if (restoreInProgress ||
                generationAtClaim != restoreGeneration
            ) {
                return Result(
                    listOf("restore in progress"), graphResult,
                )
            }
            return Result(
                epochClear(filesDir, generationAtClaim),
                graphResult,
            )
        } finally {
            synchronized(claimLock) { resetClaimed = false }
        }
    }

    /**
     * Epoch part of reset: bump, empty P3a memories and
     * delete [storePaths]. Returns names that could not
     * be deleted. AG-W files are never touched here.
     */
    fun clearAll(
        filesDir: File,
        expectedGeneration: Long = restoreGeneration,
    ): List<String> =
        DikcizLearnedEpoch.withLock {
            // The restore flag and generation are set under
            // this same lock (onStoresReplacing), so the
            // check and the deletes are atomic against a
            // restore starting, and a restore that started
            // and finished after the reset claimed is seen
            // by generation. No restored file is deleted.
            if (restoreInProgress ||
                expectedGeneration != restoreGeneration
            ) {
                return@withLock listOf("restore in progress")
            }
            DikcizLearnedEpoch.bumpLocked()
            DikcizSurfaceStateHolder.clearForReset()
            DikcizDockRowState.clearForReset()
            storePaths.filter { path ->
                val file = File(filesDir, path)
                file.exists() && !file.delete()
            }
        }

    /**
     * Restore announcements (IF-16): both "being replaced"
     * and "were replaced" raise the epoch and empty P3a's
     * memories, without deleting files. A stability or
     * dock-row write planned before the restore therefore
     * drops on its epoch check and cannot replace the
     * restored files.
     */
    fun onStoresReplacing() {
        // claimLock makes flag+generation atomic against
        // a reset claim; the epoch lock makes them atomic
        // against clearAll's check-and-delete. Depth, not
        // a boolean: overlapping restores (apply then
        // rollback) must not clear each other's flag.
        synchronized(claimLock) {
            DikcizLearnedEpoch.withLock {
                restoreDepth += 1
                restoreInProgress = true
                restoreGeneration += 1
                DikcizLearnedEpoch.bumpLocked()
                DikcizSurfaceStateHolder.clearForReset()
                DikcizDockRowState.clearForReset()
            }
        }
    }

    fun onStoresReplaced() {
        synchronized(claimLock) {
            DikcizLearnedEpoch.withLock {
                DikcizLearnedEpoch.bumpLocked()
                DikcizSurfaceStateHolder.clearForReset()
                DikcizDockRowState.clearForReset()
                if (restoreDepth > 0) restoreDepth -= 1
                restoreInProgress = restoreDepth > 0
            }
        }
    }
}
