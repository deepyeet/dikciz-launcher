package org.fossify.home.dikciz

import java.io.File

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
     * reset is complete. The in-memory holders go first
     * (P3a review B1): deleting the files alone left the
     * adopted surface state and dock row in memory, and the
     * debounced writer / next persist rewrote them back.
     */
    fun clearAll(filesDir: File): List<String> {
        DikcizSurfaceStateHolder.clearForReset()
        DikcizDockRowState.clear()
        return storePaths.filter { path ->
            val file = File(filesDir, path)
            file.exists() && !file.delete()
        }
    }
}
