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

    // PL-0.6 (F3e): reset and restore claim against each
    // other atomically. A reset that claimed first still
    // loses to a restore that starts during its graph
    // wait (epoch part aborts, graph part is generation-
    // guarded in the wiring), but it reports that honestly
    // instead of deleting restored files; a second reset
    // refuses instead of interleaving two clears.
    private val claimLock = Any()
    private var resetClaimed = false

    fun reset(
        filesDir: File,
        epochClear: (File) -> List<String> = { clearAll(it) },
        graphClear: () -> ClearResult?,
    ): Result {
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
        }
        try {
            val graphResult = graphClear()
            if (restoreInProgress) {
                return Result(
                    listOf("restore in progress"), graphResult,
                )
            }
            return Result(epochClear(filesDir), graphResult)
        } finally {
            synchronized(claimLock) { resetClaimed = false }
        }
    }

    /**
     * Epoch part of reset: bump, empty P3a memories and
     * delete [storePaths]. Returns names that could not
     * be deleted. AG-W files are never touched here.
     */
    fun clearAll(filesDir: File): List<String> =
        DikcizLearnedEpoch.withLock {
            // PL-0.6: the restore flag is set under this
            // same lock (onStoresReplacing), so a restore
            // that started after reset's claim is seen
            // here and no restored epoch file is deleted.
            if (restoreInProgress) {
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
        // Flag under the epoch lock, before invalidate:
        // clearAll checks it under the same lock, so the
        // two cannot interleave (PL-0.6).
        DikcizLearnedEpoch.withLock {
            restoreInProgress = true
            DikcizLearnedEpoch.bumpLocked()
            DikcizSurfaceStateHolder.clearForReset()
            DikcizDockRowState.clearForReset()
        }
    }

    fun onStoresReplaced() {
        DikcizLearnedEpoch.withLock {
            DikcizLearnedEpoch.bumpLocked()
            DikcizSurfaceStateHolder.clearForReset()
            DikcizDockRowState.clearForReset()
            restoreInProgress = false
        }
    }
}
