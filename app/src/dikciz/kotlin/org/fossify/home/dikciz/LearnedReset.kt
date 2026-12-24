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
 * Reset learned history (P3a-T4): one call clears every
 * learned store. The list is the HISTORY class of
 * private-store-fates-v1.json plus derived surface state and
 * the query-prior candidates (pre-ruled OUT; deleted when
 * present so the reset is complete whichever name AG-W
 * lands). Pins, hidden apps and layout are config, not
 * learned stores, and are untouched.
 */
internal object LearnedReset {
    /** Relative to filesDir. */
    val storePaths: List<String> = listOf(
        "frecency-events.json",
        "frecency-signals.json",
        "frecency-seasonal.json",
        "frecency-dock-stability.json",
        "control/share-pair-ranking.json",
        "app-graph-v1.json",
        "frecency-dock-row.json",
        "frecency/surface-state-v1.json",
        "frecency/query-prior-v1.json",
        "query-memory",
        "query-memory-salt",
    )

    /**
     * Deletes every store present under [filesDir]. Returns
     * the names that could not be deleted; empty means the
     * reset is complete. The epoch bump, the in-memory
     * holder clears and the deletes run under the epoch
     * lock (P3a review B1 + re-review): deleting the files
     * alone left the adopted surface state and dock row in
     * memory for the debounced writer / next persist to
     * rewrite, and an unguarded clear still lost to a
     * write already queued on the dock executor or a
     * pre-reset refresh applying afterwards.
     */
    fun clearAll(filesDir: File): List<String> =
        DikcizLearnedEpoch.withLock {
            DikcizLearnedEpoch.bumpLocked()
            DikcizSurfaceStateHolder.clearForReset()
            DikcizDockRowState.clearForReset()
            storePaths.filter { path ->
                val file = File(filesDir, path)
                file.exists() && !file.delete()
            }
        }
}
