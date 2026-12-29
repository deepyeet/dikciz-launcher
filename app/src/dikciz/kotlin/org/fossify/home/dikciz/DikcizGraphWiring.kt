package org.fossify.home.dikciz

import java.io.File
import java.lang.ref.WeakReference
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

/**
 * AG-W wiring (E6 adjudication §12/§13): owns the app
 * graph engine and the query-prior store, confines all
 * mutation to one background executor in start order,
 * and publishes immutable snapshots for search. With
 * every switch off it records nothing and creates no
 * file (GW-1); pre-existing files over an off switch
 * are deleted by idempotent reconcile (review A-1),
 * including in Safe Mode and on first sync. Safe Mode
 * / read-only: nothing is recorded or read, RAM stores
 * are dropped, and explicit off-deletion still runs.
 *
 * Files (deviation from §3.11's `filesDir/frecency/`
 * prefix, recorded in AGW-GATE.md): the merged P3b
 * backup collector already names `app-graph-v1.json`
 * at the filesDir root as HISTORY, so all three files
 * live at the filesDir root: graph HISTORY, query
 * memory and its wrapped key OUT.
 */
internal data class GraphFlags(
    val graphSearch: Boolean,
    val queryPrior: Boolean,
    val graphSurfaces: Boolean,
    // D29-8 I-16: smart-defaults notice pending and not
    // yet laid out on a resumed Home in this process.
    // Switches read as on for off-deletion decisions,
    // but nothing loads, rebuilds or records.
    val recordingHeld: Boolean = false,
) {
    val graphRecording: Boolean
        get() = graphSearch || graphSurfaces
    val anyOn: Boolean
        get() = graphRecording || queryPrior

    companion object {
        val OFF = GraphFlags(false, false, false)
    }
}

/** One launch-log row mapped to a graph key (bootstrap). */
internal data class GraphLaunchRecord(
    val key: String,
    val source: DikcizLaunchSource,
    val atMs: Long,
)

/**
 * One row of launch-history replay (D29-7). A row that
 * cannot be learned — hidden, now don't-learn, the
 * launcher itself, unmapped, or a package with both a
 * personal and a work copy (the log cannot say which
 * started) — is a [Break]: it ends the session instead
 * of disappearing, so no link is invented across it.
 * Break carries no package name (I-8).
 *
 * V-25 limitation: don't-learn, frozen and automation
 * starts are absent from the log, so A, don't-learn
 * app, B still looks like A, B in replay; the live
 * path breaks there. Writing those rows would record
 * what the owner asked not to record, so the error —
 * limited to pairs inside the session window — is
 * accepted and documented.
 */
internal sealed interface GraphBootstrapRow {
    data class Launch(
        val record: GraphLaunchRecord,
    ) : GraphBootstrapRow

    data object Break : GraphBootstrapRow
}

/**
 * Storage seam: real files in production, memory in
 * tests. Deletes report whether the file (and its tmp)
 * are actually gone, so a failed deletion is retried
 * on the next reconcile instead of logged as done.
 */
internal interface GraphStoreFiles {
    fun readGraph(): String?
    fun writeGraph(text: String)
    fun deleteGraph(): Boolean
    fun graphExists(): Boolean
    fun readQuery(): String?
    fun writeQuery(text: String)
    fun deleteQuery(): Boolean
    fun queryExists(): Boolean
    /** F3b: durable reset-pending marker (process death). */
    fun writeResetMarker(): Boolean = false
    fun resetMarkerExists(): Boolean = false
    fun deleteResetMarker(): Boolean = true
}

internal class FileGraphStoreFiles(
    private val filesDir: File,
) : GraphStoreFiles {
    override fun readGraph(): String? = read(GRAPH_FILE)
    override fun writeGraph(text: String) = write(GRAPH_FILE, text)
    override fun deleteGraph(): Boolean = delete(GRAPH_FILE)
    override fun graphExists(): Boolean = exists(GRAPH_FILE)
    override fun readQuery(): String? = read(QUERY_FILE)
    override fun writeQuery(text: String) = write(QUERY_FILE, text)
    override fun deleteQuery(): Boolean = delete(QUERY_FILE)
    override fun queryExists(): Boolean = exists(QUERY_FILE)
    override fun writeResetMarker(): Boolean =
        runCatching {
            filesDir.mkdirs()
            File(filesDir, RESET_MARKER_FILE).writeText("1")
            true
        }.getOrDefault(false)
    override fun resetMarkerExists(): Boolean =
        File(filesDir, RESET_MARKER_FILE).exists()
    override fun deleteResetMarker(): Boolean =
        delete(RESET_MARKER_FILE)

    private fun read(name: String): String? {
        val file = File(filesDir, name)
        if (!file.isFile) return null
        return runCatching { file.readText() }.getOrNull()
    }

    private fun write(name: String, text: String) {
        filesDir.mkdirs()
        val target = File(filesDir, name)
        val tmp = File(filesDir, "$name.tmp")
        tmp.writeText(text)
        check(tmp.renameTo(target)) { "rename failed" }
    }

    private fun exists(name: String): Boolean =
        File(filesDir, name).exists() ||
            File(filesDir, "$name.tmp").exists()

    private fun delete(name: String): Boolean {
        val target = File(filesDir, name)
        val tmp = File(filesDir, "$name.tmp")
        runCatching { target.delete() }
        runCatching { tmp.delete() }
        return !target.exists() && !tmp.exists()
    }

    companion object {
        const val GRAPH_FILE = "app-graph-v1.json"
        const val QUERY_FILE = "query-prior-v1.json"
        const val QUERY_KEY_FILE = "query-prior-key-v1.json"
        const val RESET_MARKER_FILE = "reset-pending-v1.marker"
    }
}

/** Query key seam: Keystore in production, fixed in tests. */
internal interface QueryKeyProvider {
    /** Null = key unavailable; query memory stays inactive. */
    fun loadOrCreate(): KeyMaterial?

    /** True when key file, tmp and Keystore entry are gone. */
    fun delete(): Boolean

    data class KeyMaterial(
        val key: ByteArray,
        val rotated: Boolean,
    )
}

internal class KeystoreQueryKeyProvider(
    filesDir: File,
) : QueryKeyProvider {
    private val delegate = DikcizQueryPriorKey(
        File(filesDir, FileGraphStoreFiles.QUERY_KEY_FILE),
        AndroidQueryKeyWrapBackend(),
    )

    override fun loadOrCreate(): QueryKeyProvider.KeyMaterial? =
        delegate.loadOrCreate()?.let {
            QueryKeyProvider.KeyMaterial(it.key, it.rotated)
        }

    override fun delete(): Boolean = delegate.delete()
}

/**
 * Immutable query-memory view for one search session:
 * bucket hash -> affinities, hashed with a memory-only
 * copy of the key. One hash + one lookup per letter.
 */
internal class QueryPriorView(
    private val affinitiesByHash:
        Map<String, Map<String, Double>>,
    private val hasher: DikcizQueryPriorStore,
) {
    val hasAffinities: Boolean
        get() = affinitiesByHash.values.any { it.isNotEmpty() }

    fun affinities(query: String): Map<String, Double> {
        val hash = hasher.bucketHashFor(query)
            ?: return emptyMap()
        return affinitiesByHash[hash] ?: emptyMap()
    }
}

/** Immutable, safe to read from any thread. */
internal class SearchPriorSnapshot(
    val graphByKey: Map<String, Double>,
    private val query: QueryPriorView?,
) {
    val hasGraph: Boolean get() = graphByKey.isNotEmpty()
    val hasQuery: Boolean get() = query?.hasAffinities == true
    val isEmpty: Boolean get() = !hasGraph && !hasQuery

    fun queryAffinities(
        normalizedQuery: String,
    ): Map<String, Double> =
        query?.affinities(normalizedQuery) ?: emptyMap()

    companion object {
        val EMPTY = SearchPriorSnapshot(emptyMap(), null)
    }
}

/** Surface follow for one commit (AG-W2). */
internal data class SurfaceGraphFollow(
    /** Graph signal per package, whole calculation. */
    val signalByPackage: Map<String, Double>,
    /** Direct evidence per package, for why-labels. */
    val evidenceByPackage: Map<String, Double>,
)

internal data class ClearResult(
    val graphCleared: Boolean,
    val queryCleared: Boolean,
    val keyCleared: Boolean,
)

/**
 * Process-wide session hooks (reviews A-2/A-3):
 * automation activity-start surfaces that cannot reach
 * the activity (bridge funnel, provider execute,
 * Tasker) end the graph session through here, and
 * backup restore announces store replacement around
 * apply/rollback (IF-01). One wiring registers itself
 * weakly; a recreated activity replaces it.
 */
internal object DikcizGraphSessionHooks {
    internal interface Listener {
        fun onUnknownStart()
        fun onStoresReplacing()
        fun onStoresReplaced()
    }

    @Volatile
    private var listener: WeakReference<Listener>? = null

    fun register(value: Listener) {
        listener = WeakReference(value)
    }

    fun notifyUnknownStart() {
        listener?.get()?.onUnknownStart()
    }

    fun notifyStoresReplacing() {
        listener?.get()?.onStoresReplacing()
    }

    fun notifyStoresReplaced() {
        listener?.get()?.onStoresReplaced()
    }
}

// detekt: one wiring owner with injected seams; splitting
// it would scatter the confinement invariant
@Suppress("LongParameterList")
internal class DikcizGraphWiring(
    private val executor: Executor,
    private val files: GraphStoreFiles,
    private val keyProvider: QueryKeyProvider,
    private val launcherPackage: String,
    // Null means the catalogue is not loaded yet:
    // bootstrap/rebuild postpones instead of mapping
    // every row to nothing.
    private val launchLog: () -> List<GraphBootstrapRow>? =
        { emptyList() },
    private val log: (String) -> Unit = {},
    private val surfaceWaitMs: Long = SURFACE_WAIT_MS,
    // D29-7 one-time rebuild marker (private install
    // state in production). Defaults say already done,
    // so tests that do not care never rebuild.
    private val replayVersion: () -> Int = { REPLAY_VERSION },
    private val markReplayed: () -> Boolean = { true },
) : DikcizGraphSessionHooks.Listener {
    @Volatile private var flags = GraphFlags.OFF
    @Volatile private var enabled = true

    /**
     * Restore is replacing the store files (IF-01):
     * checked synchronously by persist/recording paths
     * so a task queued before the restore cannot write
     * the pre-restore RAM back over the restored file.
     */
    @Volatile private var storesReplacing = false

    /**
     * PL-0.6 review (F3e): serializes every graph-file
     * check-and-mutate section (clear, marker handling,
     * off-deletion, prune, persist, load) against the
     * restore announcements, which run on the restore
     * thread, not the graph executor. Without it a clear
     * task could pass the generation check, a restore
     * could then announce, write restored stores and
     * finish, and the clear would delete them. With it,
     * either the mutation completes before the announce
     * (restore writes after, and wins) or it observes
     * the flag/generation and skips. The generation
     * itself lives in [LearnedReset] so the epoch half
     * of a reset judges the same restore. Lock order:
     * restoreLock, then LearnedReset's claim/epoch locks.
     */
    private val restoreLock = Any()

    /**
     * F3: Reset clears requested but whose graph tasks
     * have not finished. Counted, not a boolean: one
     * clear finishing must not unmark a second queued
     * clear, and a superseded clear must not drop the
     * marker a newer clear wrote. Incremented
     * synchronously in [clearAll] before enqueue, so a
     * search/surface read or a switch sync that
     * interleaves with a hung graph thread cannot adopt
     * or reload the pre-Reset graph. Decremented by
     * each clear task itself, whenever it runs: a
     * timed-out Reset therefore stays marked and is
     * deleted at that next opportunity.
     */
    @Volatile private var pendingClearCount = 0
    private var latestClearSeq = 0L

    private fun resetPending(): Boolean =
        pendingClearCount > 0

    private var blocked: Set<String> = emptySet()
    private var clearPicksKeys: Set<String> = emptySet()
    private var exclusionsReconciled = false
    private var graph: DikcizAppGraphEngine? = null
    private var queryStore: DikcizQueryPriorStore? = null
    private var queryKey: ByteArray? = null
    private var recentStarts =
        mutableListOf<Pair<String, Long>>()
    private var sessionEnded = false
    private var graphDirty = false
    private var queryDirty = false
    private var lastWriteMs = 0L
    private var lastNowMs = 0L

    // A-1: deletion is pending until it verifiably
    // succeeds; first sync starts pending so stale
    // files under an off switch are removed, and a
    // failed delete is retried by the next reconcile.
    private var graphDeletionPending = true
    private var queryDeletionPending = true

    // A-4: a failed key load latches until the flags
    // change, so syncs do not retry Keystore work (or
    // log) on every launch/drawer/surface commit.
    private var queryKeyUnavailable = false
    private var graphBootstrapped = false
    private var rebuildPending = false

    @Volatile
    var snapshot: SearchPriorSnapshot = SearchPriorSnapshot.EMPTY
        private set

    /**
     * Whether the graph can contribute search affinity
     * (0.116.0, NS-5): a prepared snapshot already has
     * graph affinities, or a persisted graph exists for
     * the next prepare to load. Search context uses
     * this to hand transition affinity to the graph
     * (useFollow = false) instead of double-counting
     * followLift + graphBonus. Reads one file-exists
     * check; callers are off the main thread. A graph
     * bootstrapped in this process persists on load,
     * so the only uncovered window is a context scan
     * racing the very first bootstrap sync.
     */
    fun hasGraphData(): Boolean =
        snapshot.hasGraph ||
            runCatching { files.graphExists() }
                .getOrDefault(false)

    // -------------------------------------------------
    // Configuration
    // -------------------------------------------------

    fun applyFlags(newFlags: GraphFlags, nowMs: Long) {
        executor.execute { applyFlagsLocked(newFlags, nowMs) }
    }

    /**
     * Safe Mode / read-only copy: record and read
     * nothing. Entering drops the RAM stores (a later
     * flush cannot write them back); leaving re-applies
     * the last flags, so an off toggled inside Safe
     * Mode is honoured and an on reloads from disk.
     */
    fun setEnabled(value: Boolean) {
        executor.execute {
            if (enabled == value) return@execute
            enabled = value
            snapshot = SearchPriorSnapshot.EMPTY
            if (!value) {
                dropRamStores()
            } else {
                applyFlagsLocked(flags, lastNowMs)
            }
        }
    }

    fun updateBlockedKeys(keys: Set<String>) {
        executor.execute {
            reconcileExclusionsLocked(
                keys, clearPicksKeys, lastNowMs,
            )
        }
    }

    /**
     * A-5: reconcile hidden/don't-learn (blocked) and
     * demoted/archived (clear-picks) against RAM and
     * files on every sync, not only on a config diff
     * in this process. Idempotent: unchanged sets with
     * stores already pruned do no work.
     */
    fun reconcileExclusions(
        blockedKeys: Set<String>,
        demotedOrArchived: Set<String>,
        nowMs: Long,
    ) {
        executor.execute {
            reconcileExclusionsLocked(
                blockedKeys, demotedOrArchived, nowMs,
            )
        }
    }

    private fun applyFlagsLocked(
        newFlags: GraphFlags,
        nowMs: Long,
    ) {
        synchronized(restoreLock) {
            val old = flags
            flags = newFlags
            lastNowMs = nowMs
            if (old != newFlags) {
                // Any switch change re-arms deletion checks
                // and clears the key-failure latch (A-4).
                graphDeletionPending = true
                queryDeletionPending = true
                queryKeyUnavailable = false
                snapshot = SearchPriorSnapshot.EMPTY
            }
            if (resetPending()) {
                // The queued clear decides file state under
                // these newest flags; loading or deleting here
                // could resurrect or race it.
                snapshot = SearchPriorSnapshot.EMPTY
                return
            }
            if (!storesReplacing && files.resetMarkerExists()) {
                // F3b: a Reset timed out and the process died
                // before the clear ran. Delete graph, query
                // and key before any load; marker removed
                // only when all three verifiably succeed.
                dropRamStores()
                val graphOk = runCatching { files.deleteGraph() }
                    .getOrDefault(false)
                val queryOk = runCatching { files.deleteQuery() }
                    .getOrDefault(false)
                val keyOk = runCatching { keyProvider.delete() }
                    .getOrDefault(false)
                graphDeletionPending = !graphOk
                queryDeletionPending = !(queryOk && keyOk)
                graphBootstrapped = true
                if (graphOk && queryOk && keyOk) {
                    files.deleteResetMarker()
                } else {
                    snapshot = SearchPriorSnapshot.EMPTY
                    return
                }
            }
            // Off-deletion is the owner's explicit off being
            // honoured, not new learning: it runs in Safe
            // Mode too, and on first sync over stale files.
            if (!newFlags.graphRecording) {
                deleteGraphLocked()
            }
            if (!newFlags.queryPrior) {
                deleteQueryLocked()
            }
            if (!enabled || storesReplacing) {
                snapshot = SearchPriorSnapshot.EMPTY
                return
            }
            if (newFlags.recordingHeld) {
                snapshot = SearchPriorSnapshot.EMPTY
                return
            }
            if (newFlags.graphRecording &&
                (graph == null || rebuildPending)
            ) {
                loadGraph(
                    nowMs,
                    bootstrap = !graphBootstrapped,
                )
            }
            if (newFlags.queryPrior && queryStore == null &&
                !queryKeyUnavailable
            ) {
                loadQuery(nowMs)
            }
            if (!newFlags.anyOn) {
                snapshot = SearchPriorSnapshot.EMPTY
            }

        }
    }

    private fun deleteGraphLocked() {
        synchronized(restoreLock) {
            graph = null
            recentStarts.clear()
            sessionEnded = true
            graphDirty = false
            graphBootstrapped = false
            // R-4: a task queued before a restore must not
            // delete the restored graph file. Deletion stays
            // pending; the first post-restore sync reconciles
            // under the restored config (restore wins, IF-01).
            if (storesReplacing) {
                graphDeletionPending = true
                return
            }
            if (!graphDeletionPending && !files.graphExists()) {
                return
            }
            val ok = runCatching { files.deleteGraph() }
                .getOrDefault(false)
            graphDeletionPending = !ok
            if (ok) {
                log("graph learning off: learned graph deleted")
            } else {
                log("graph learning off: graph delete failed, retrying")
            }

        }
    }

    private fun deleteQueryLocked() {
        synchronized(restoreLock) {
            queryStore = null
            queryKey?.fill(0)
            queryKey = null
            queryDirty = false
            queryKeyUnavailable = false
            // R-4: as deleteGraphLocked — no file or key
            // mutation during the restore window; pending
            // stays set for the post-restore sync.
            if (storesReplacing) {
                queryDeletionPending = true
                return
            }
            if (!queryDeletionPending && !files.queryExists()) {
                return
            }
            val fileOk = runCatching { files.deleteQuery() }
                .getOrDefault(false)
            val keyOk = runCatching { keyProvider.delete() }
                .getOrDefault(false)
            queryDeletionPending = !(fileOk && keyOk)
            if (fileOk && keyOk) {
                log("query memory off: memory and key deleted")
            } else {
                log("query memory off: delete failed, retrying")
            }

        }
    }

    private fun dropRamStores() {
        graph = null
        queryStore = null
        queryKey?.fill(0)
        queryKey = null
        recentStarts.clear()
        sessionEnded = true
        graphDirty = false
        queryDirty = false
        snapshot = SearchPriorSnapshot.EMPTY
    }

    private fun loadGraph(nowMs: Long, bootstrap: Boolean) {
        val generation = LearnedReset.restoreGeneration
        val text = runCatching { files.readGraph() }.getOrNull()
        // Load unblocked, then prune: fromSerialized with
        // a blocked key present rejects the whole file,
        // which would lose the graph when one app was
        // hidden while the process was dead (A-5).
        val existing = if (text != null) {
            DikcizAppGraphEngine.fromSerialized(
                text, nowMs, emptySet(),
            )
        } else {
            null
        }
        val needsReplay = bootstrap &&
            runCatching { replayVersion() }
                .getOrDefault(REPLAY_VERSION) < REPLAY_VERSION
        if (existing != null && !needsReplay) {
            graph = existing
            rebuildPending = false
            graphBootstrapped = true
            if (pruneGraphEngine(existing)) {
                graphDirty = true
                persist(nowMs, force = true)
            }
            if (sessionEnded) existing.endSession()
            return
        }
        if (!bootstrap && existing == null) {
            // Switch toggled on after Reset: start empty,
            // never resurrect from the log.
            val engine = DikcizAppGraphEngine()
            graph = engine
            pruneGraphEngine(engine)
            if (sessionEnded) engine.endSession()
            return
        }
        // Bootstrap (no file) or one-time rebuild (file
        // from a build that invented links, marker below
        // REPLAY_VERSION): replay the launcher's own
        // launch log, newest 2,000 rows in order.
        val rows = runCatching { launchLog() }
            .getOrDefault(null)
        if (rows == null) {
            // Catalogue not loaded: postpone. Keep any
            // existing graph usable; do not set
            // graphBootstrapped, retry on the next sync.
            if (existing != null) {
                graph = existing
                pruneGraphEngine(existing)
                rebuildPending = true
            } else {
                graph = null
            }
            return
        }
        val tail = rows.takeLast(MAX_BOOTSTRAP_LAUNCHES)
        if (existing != null && tail.isEmpty()) {
            // Empty log: the old graph stays (nothing
            // better to build from) and the marker is
            // not written, so a later non-empty log can
            // still rebuild. A log of only Break rows is
            // not empty: it rebuilds to an empty graph,
            // or invented links would stay shown forever.
            graph = existing
            rebuildPending = false
            graphBootstrapped = true
            if (pruneGraphEngine(existing)) {
                graphDirty = true
                persist(nowMs, force = true)
            }
            if (sessionEnded) existing.endSession()
            return
        }
        val engine = DikcizAppGraphEngine()
        engine.updateBlockedKeys(blocked)
        // Replay mutates the live session state; if the
        // rebuilt graph is not adopted (superseded, or
        // the write fails over an existing graph), the
        // session must stay with the graph that remains.
        val recentBefore = recentStarts.toList()
        val sessionEndedBefore = sessionEnded
        fun restoreSession() {
            recentStarts.clear()
            recentStarts.addAll(recentBefore)
            sessionEnded = sessionEndedBefore
        }
        replayRows(engine, tail)
        pruneGraphEngine(engine)
        // Replace the file atomically (tmp + rename in
        // the store), then write the marker. A reset or
        // restore that started meanwhile wins: no write,
        // no marker, old state kept.
        val superseded = generation !=
            LearnedReset.restoreGeneration ||
            storesReplacing || resetPending()
        if (superseded) {
            if (existing != null) graph = existing
            restoreSession()
            return
        }
        val wrote = if (tail.isNotEmpty()) {
            runCatching {
                files.writeGraph(engine.serialize(nowMs))
            }.isSuccess
        } else {
            true
        }
        if (!wrote) {
            // Failure leaves the old file and no marker;
            // RAM keeps matching the file.
            log("graph replay write failed, will retry")
            if (existing != null) {
                graph = existing
                rebuildPending = true
                restoreSession()
            } else {
                graph = engine
                graphDirty = true
            }
            return
        }
        graph = engine
        graphDirty = false
        rebuildPending = false
        graphBootstrapped = true
        if (needsReplay || existing == null) {
            runCatching { markReplayed() }
        }
        if (sessionEnded) engine.endSession()
    }

    private fun replayRows(
        engine: DikcizAppGraphEngine,
        rows: List<GraphBootstrapRow>,
    ) {
        var lastWasBreak = false
        for (row in rows) {
            when (row) {
                is GraphBootstrapRow.Break -> {
                    if (!lastWasBreak) {
                        engine.endSession()
                        recentStarts.clear()
                        sessionEnded = true
                    }
                    lastWasBreak = true
                }
                is GraphBootstrapRow.Launch -> {
                    lastWasBreak = false
                    val record = row.record
                    val weight = DikcizGraphLaunchPolicy
                        .weight(
                            record.source,
                            LaunchOrigin.OWNER,
                        ) ?: continue
                    engine.recordLaunch(
                        record.key, record.atMs, weight,
                    )
                    rememberStart(record.key, record.atMs)
                    sessionEnded = false
                }
            }
        }
    }

    /** True when a blocked key was actually removed. */
    private fun pruneGraphEngine(
        engine: DikcizAppGraphEngine,
    ): Boolean {
        val hadBlocked = engine.nodeKeys().any { key ->
            AppTargetKey.parse(key)?.isHiddenBy(blocked) == true
        }
        engine.updateBlockedKeys(blocked)
        return hadBlocked
    }

    private fun loadQuery(nowMs: Long) {
        val material = runCatching { keyProvider.loadOrCreate() }
            .getOrNull()
        if (material == null) {
            // No unprotected fallback, ever. Latched
            // until the flags change (A-4): one log line.
            queryKeyUnavailable = true
            log("query memory inactive: key unavailable")
            queryStore = null
            return
        }
        queryKey = material.key
        val hadMemory = files.queryExists()
        if (material.rotated && hadMemory) {
            // Old hashes match nothing under a new key.
            val ok = runCatching { files.deleteQuery() }
                .getOrDefault(false)
            log(
                if (ok) {
                    "query memory key rotated: old memory deleted"
                } else {
                    "query memory key rotated: old memory " +
                        "delete failed"
                },
            )
            if (!ok) {
                // Do not load hashes under the lost key.
                queryKeyUnavailable = true
                queryStore = null
                return
            }
        }
        val text = if (material.rotated) {
            null
        } else {
            runCatching { files.readQuery() }.getOrNull()
        }
        // As with the graph: load unblocked, then prune
        // blocked + demoted/archived, persisting at once.
        val store = if (text != null) {
            DikcizQueryPriorStore.fromSerialized(
                material.key, text, nowMs, emptySet(),
            )
        } else {
            DikcizQueryPriorStore(material.key)
        }
        queryStore = store
        if (pruneQueryStore(store)) {
            queryDirty = true
            persist(nowMs, force = true)
        }
    }

    /** True when a blocked/clear-picks key was removed. */
    private fun pruneQueryStore(
        store: DikcizQueryPriorStore,
    ): Boolean {
        val doomed = blocked + clearPicksKeys
        val hadDoomed = store.targetKeys().any { key ->
            AppTargetKey.parse(key)?.isHiddenBy(doomed) == true
        }
        store.updateBlockedKeys(blocked)
        if (clearPicksKeys.isNotEmpty()) {
            store.prune(clearPicksKeys)
        }
        return hadDoomed
    }

    private fun reconcileExclusionsLocked(
        blockedKeys: Set<String>,
        demotedOrArchived: Set<String>,
        nowMs: Long,
    ) {
        lastNowMs = nowMs
        val changed = !exclusionsReconciled ||
            blockedKeys != blocked ||
            demotedOrArchived != clearPicksKeys
        blocked = blockedKeys
        clearPicksKeys = demotedOrArchived
        exclusionsReconciled = true
        if (!changed) return
        snapshot = SearchPriorSnapshot.EMPTY
        recentStarts.removeAll { (key, _) -> isBlocked(key) }
        // RAM stores prune and persist immediately; a
        // store that is not loaded (switch off, Safe
        // Mode, key unavailable) prunes its file
        // directly, so a blocked key never stays on
        // disk until some later launch (A-5).
        val engine = graph
        if (engine != null) {
            if (pruneGraphEngine(engine)) {
                graphDirty = true
            }
        } else if (flags.graphRecording &&
            !flags.recordingHeld
        ) {
            pruneGraphFileLocked(nowMs)
        }
        val store = queryStore
        if (store != null) {
            if (pruneQueryStore(store)) {
                queryDirty = true
            }
        } else if (flags.queryPrior && !flags.recordingHeld) {
            pruneQueryFileLocked(nowMs)
        }
        persist(nowMs, force = true)
    }

    private fun pruneGraphFileLocked(nowMs: Long) {
        synchronized(restoreLock) {
            // R-4: no file mutation in the restore window.
            if (storesReplacing) return
            val text = runCatching { files.readGraph() }
                .getOrNull() ?: return
            val engine = DikcizAppGraphEngine.fromSerialized(
                text, nowMs, emptySet(),
            )
            if (!pruneGraphEngine(engine)) return
            val ok = runCatching {
                files.writeGraph(engine.serialize(nowMs))
            }.isSuccess
            if (!ok) log("graph prune write failed")

        }
    }

    private fun pruneQueryFileLocked(nowMs: Long) {
        synchronized(restoreLock) {
            // R-4: no file mutation in the restore window.
            if (storesReplacing) return
            val text = runCatching { files.readQuery() }
                .getOrNull() ?: return
            val pruned = DikcizQueryPriorStore.pruneSerialized(
                text, blocked + clearPicksKeys, nowMs,
            ) ?: return
            val ok = runCatching { files.writeQuery(pruned) }
                .isSuccess
            if (!ok) log("query memory prune write failed")

        }
    }

    // -------------------------------------------------
    // Restore (IF-01) and unknown starts (A-2)
    // -------------------------------------------------

    override fun onStoresReplacing() {
        // Under restoreLock, atomic against a clear task's
        // check-and-delete and against clearAll's queueing
        // preamble: a clear either finished before this
        // announce (restore writes after it and wins) or
        // observes the flag/generation and is superseded.
        synchronized(restoreLock) {
            // F3b: a pending reset marker must not delete
            // the restored graph later. Finish the part a
            // backup never carries (query + key) now, then
            // drop the marker; restore replaces the graph.
            // The queued clear stays counted as pending
            // until its task runs and reports superseded;
            // unmarking here would let reads adopt the
            // pre-reset graph in between.
            if (files.resetMarkerExists()) {
                val graphOk = runCatching { files.deleteGraph() }
                    .getOrDefault(false)
                val queryOk = runCatching { files.deleteQuery() }
                    .getOrDefault(false)
                val keyOk = runCatching { keyProvider.delete() }
                    .getOrDefault(false)
                if (graphOk && queryOk && keyOk) {
                    files.deleteResetMarker()
                }
            }
            storesReplacing = true
            snapshot = SearchPriorSnapshot.EMPTY
            // IF-16: P3a memories/epoch too, no file
            // deletes. Also bumps the shared restore
            // generation the epoch half judges by.
            LearnedReset.onStoresReplacing()
        }
    }

    override fun onStoresReplaced() {
        // IF-16: again after replacement, synchronously,
        // so a write planned during the window drops.
        LearnedReset.onStoresReplaced()
        val generationAtReplaced =
            LearnedReset.restoreGeneration
        executor.execute {
            synchronized(restoreLock) {
                // A newer restore announced after this one
                // finished (apply, then rollback): its
                // replaced task clears the flag, not this
                // stale one. Clearing here would open the
                // window mid-restore.
                if (generationAtReplaced !=
                    LearnedReset.restoreGeneration
                ) {
                    return@synchronized
                }
                // Drop RAM and dirty state; the next sync
                // with the restored config loads the
                // restored graph or deletes it when the
                // restored switches are off. Reloading
                // here under the pre-restore flags could
                // bootstrap/write a graph the restored
                // config never asked for.
                dropRamStores()
                graphDeletionPending = true
                queryDeletionPending = true
                queryKeyUnavailable = false
                graphBootstrapped = false
                exclusionsReconciled = false
                storesReplacing = false
            }
        }
    }

    override fun onUnknownStart() = onUnknownStartInternal()

    // -------------------------------------------------
    // Recording
    // -------------------------------------------------

    fun onLaunch(
        key: String,
        source: DikcizLaunchSource,
        origin: LaunchOrigin,
        atMs: Long,
    ) {
        executor.execute {
            lastNowMs = atMs
            val weight = DikcizGraphLaunchPolicy.weight(
                source, origin,
            )
            if (weight == null) {
                // Automation: not learned, session ends —
                // even with switches off or in Safe Mode,
                // so a later turn-on cannot link across it.
                graph?.endSession()
                sessionEnded = true
                return@execute
            }
            if (!enabled || storesReplacing ||
                resetPending() || !flags.graphRecording ||
                flags.recordingHeld
            ) {
                return@execute
            }
            val engine = graph ?: return@execute
            if (isBlocked(key) ||
                key.substringBefore('/') == launcherPackage
            ) {
                // Hidden / don't-learn / launcher itself:
                // passed to the engine, which ends the
                // session itself for blocked keys.
                engine.recordLaunch(key, atMs, weight)
                sessionEnded = true
                return@execute
            }
            engine.recordLaunch(key, atMs, weight)
            rememberStart(key, atMs)
            sessionEnded = false
            markDirty(graph = true)
            persist(atMs)
        }
    }

    /** A start whose key is unknown still ends the session. */
    fun onUnknownStartInternal() {
        executor.execute {
            graph?.endSession()
            sessionEnded = true
        }
    }

    fun onSearchPick(
        normalizedQuery: String,
        key: String,
        origin: LaunchOrigin,
        atMs: Long,
    ) {
        executor.execute {
            lastNowMs = atMs
            if (!enabled || storesReplacing ||
                resetPending() || !flags.queryPrior ||
                flags.recordingHeld
            ) {
                return@execute
            }
            if (origin != LaunchOrigin.OWNER) return@execute
            val store = queryStore ?: return@execute
            store.recordPick(normalizedQuery, key, atMs)
            markDirty(query = true)
            persist(atMs)
        }
    }

    // -------------------------------------------------
    // Reading
    // -------------------------------------------------

    /**
     * Calculate the graph value for all apps once, in
     * the background, when the drawer/search opens.
     * Until it lands, search works without it; the list
     * is not re-sorted when it arrives.
     */
    fun prepareSearch(
        nowMs: Long,
        done: (SearchPriorSnapshot) -> Unit,
    ) {
        executor.execute {
            lastNowMs = nowMs
            val result = if (!enabled || storesReplacing ||
                resetPending() || !flags.anyOn ||
                flags.recordingHeld
            ) {
                SearchPriorSnapshot.EMPTY
            } else {
                buildSnapshot(nowMs)
            }
            snapshot = result
            done(result)
        }
    }

    private fun buildSnapshot(nowMs: Long): SearchPriorSnapshot {
        val graphByKey = if (flags.graphSearch) {
            graphAffinities(nowMs)
        } else {
            emptyMap()
        }
        val queryView = if (flags.queryPrior) {
            val store = queryStore
            val key = queryKey
            if (store != null && key != null) {
                QueryPriorView(
                    store.exportAffinities(nowMs),
                    DikcizQueryPriorStore(key, blocked),
                )
            } else {
                null
            }
        } else {
            null
        }
        return SearchPriorSnapshot(graphByKey, queryView)
    }

    private fun graphAffinities(
        nowMs: Long,
    ): Map<String, Double> {
        val engine = graph ?: return emptyMap()
        val anchor = anchorKey(nowMs)
        val coOpen = coOpenKeys(nowMs, anchor)
        val candidates = engine.nodeKeys() + coOpen
        val result = HashMap<String, Double>()
        for (candidate in candidates) {
            if (candidate == anchor || isBlocked(candidate)) {
                continue
            }
            val affinity = engine.graphAffinity(
                candidate, anchor, coOpen, nowMs,
            )
            if (affinity > 0.0) result[candidate] = affinity
        }
        return result
    }

    /** Last own start, at most 15 min old and nameable. */
    private fun anchorKey(nowMs: Long): String? {
        if (sessionEnded) return null
        val last = recentStarts.lastOrNull() ?: return null
        if (nowMs - last.second !in 0..ANCHOR_MAX_AGE_MS) {
            return null
        }
        if (isBlocked(last.first)) return null
        if (last.first.substringBefore('/') == launcherPackage) {
            return null
        }
        return last.first
    }

    /**
     * Recently started from here: last 5 different apps
     * started within 30 minutes, without the anchor,
     * hidden/don't-learn and the launcher itself. Own
     * starts only — never usage statistics.
     */
    private fun coOpenKeys(
        nowMs: Long,
        anchor: String?,
    ): List<String> {
        val seen = mutableSetOf<String>()
        val result = mutableListOf<String>()
        for ((key, atMs) in recentStarts.asReversed()) {
            if (nowMs - atMs !in 0..CO_OPEN_WINDOW_MS) continue
            if (key == anchor || isBlocked(key)) continue
            if (key.substringBefore('/') == launcherPackage) {
                continue
            }
            if (seen.add(key)) {
                result += key
                if (result.size >= MAX_CO_OPEN) break
            }
        }
        return result
    }

    /**
     * AG-W2 follow for one surface commit. The flag
     * decision runs inside the executor task, after any
     * queued sync (review B1: deciding on the caller's
     * thread read stale flags on cold start). Null only
     * when the switch is off / Safe Mode, so the caller
     * keeps today's signal for the whole calculation.
     * On timeout, interrupt or read failure with the
     * switch on, the result is a total zero map — the
     * graph calculation with no signal — never a silent
     * fallback to today's signal (GS-2). Callers invoke
     * this only when the config switch is on.
     */
    fun surfaceFollow(
        anchorKey: String?,
        anchorAgeMs: Long,
        keyByPackage: Map<String, String>,
        nowMs: Long,
    ): SurfaceGraphFollow? {
        if (resetPending()) {
            // F3: never adopt the pre-Reset graph, and do
            // not wait out a hung graph thread for it.
            return if (enabled && flags.graphSurfaces) {
                zeroFollow(keyByPackage)
            } else {
                null
            }
        }
        val latch = CountDownLatch(1)
        var result: SurfaceGraphFollow? = null
        var decided = false
        executor.execute {
            try {
                lastNowMs = nowMs
                result = if (!enabled || !flags.graphSurfaces ||
                    flags.recordingHeld
                ) {
                    null
                } else if (storesReplacing || resetPending()) {
                    zeroFollow(keyByPackage)
                } else {
                    runCatching {
                        surfaceFollowLocked(
                            anchorKey, anchorAgeMs,
                            keyByPackage, nowMs,
                        )
                    }.getOrElse {
                        log("surface graph read failed: zero signal")
                        zeroFollow(keyByPackage)
                    }
                }
                decided = true
            } finally {
                latch.countDown()
            }
        }
        val finished = try {
            latch.await(surfaceWaitMs, TimeUnit.MILLISECONDS)
        // detekt: interrupt restored below; zero signal
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        if (finished && decided) return result
        log("surface graph read timed out: zero signal")
        return zeroFollow(keyByPackage)
    }

    /**
     * Read-only app-graph neighbours for the category
     * classifier (DW-7). Empty unless graph learning is on
     * (`graphSearch || graphSurfaces`, the owner's GW-1
     * consent), and in Safe Mode, during a restore or a
     * pending reset. Waits for the graph thread, so call it
     * from a worker, never from the graph executor.
     */
    fun topLearnNeighbors(
        keys: Collection<String>,
        limit: Int,
        nowMs: Long,
    ): Map<String, List<Pair<String, Double>>> {
        val latch = CountDownLatch(1)
        var result = emptyMap<String, List<Pair<String, Double>>>()
        executor.execute {
            try {
                val engine = graph
                if (engine != null && enabled && flags.graphRecording &&
                    !storesReplacing && !resetPending() &&
                    !flags.recordingHeld
                ) {
                    result = keys.associateWith {
                        engine.topLearnNeighbors(it, limit, nowMs)
                    }.filterValues { it.isNotEmpty() }
                }
            } finally {
                latch.countDown()
            }
        }
        val finished = try {
            latch.await(surfaceWaitMs, TimeUnit.MILLISECONDS)
        // detekt: interrupt restored below; no neighbours
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        return if (finished) result else emptyMap()
    }

    private fun zeroFollow(
        keyByPackage: Map<String, String>,
    ): SurfaceGraphFollow = SurfaceGraphFollow(
        signalByPackage = keyByPackage.keys.associateWith { 0.0 },
        evidenceByPackage = keyByPackage.keys.associateWith { 0.0 },
    )

    private fun surfaceFollowLocked(
        anchorKey: String?,
        anchorAgeMs: Long,
        keyByPackage: Map<String, String>,
        nowMs: Long,
    ): SurfaceGraphFollow {
        val engine = graph
        val signals = HashMap<String, Double>()
        val evidence = HashMap<String, Double>()
        for ((pkg, key) in keyByPackage) {
            var signal = 0.0
            var direct = 0.0
            if (engine != null && anchorKey != null &&
                key != anchorKey && !isBlocked(key) &&
                !isBlocked(anchorKey)
            ) {
                direct = engine.nextEvidence(key, anchorKey, nowMs)
                val affinity = engine.graphAffinity(
                    key, anchorKey, emptyList(), nowMs,
                )
                signal = DikcizGraphFollow.signal(
                    affinity, direct, anchorAgeMs,
                )
            }
            signals[pkg] = signal
            evidence[pkg] = direct
        }
        return SurfaceGraphFollow(signals, evidence)
    }

    // -------------------------------------------------
    // Forgetting
    // -------------------------------------------------

    /** Hidden, don't-learn, uninstalled: gone at once. */
    fun forget(key: String, nowMs: Long) {
        executor.execute {
            lastNowMs = nowMs
            snapshot = SearchPriorSnapshot.EMPTY
            graph?.prune(setOf(key))
            queryStore?.prune(setOf(key))
            recentStarts.removeAll { it.first == key }
            if (graph == null && flags.graphRecording &&
                !flags.recordingHeld
            ) {
                pruneGraphFileForLocked(setOf(key), nowMs)
            }
            if (queryStore == null && flags.queryPrior &&
                !flags.recordingHeld
            ) {
                pruneQueryFileForLocked(setOf(key), nowMs)
            }
            markDirty(graph = true, query = true)
            persist(nowMs, force = true)
        }
    }

    /** Demoted/archived: query picks gone, graph stays. */
    fun clearPicks(key: String, nowMs: Long) {
        executor.execute {
            lastNowMs = nowMs
            snapshot = SearchPriorSnapshot.EMPTY
            queryStore?.prune(setOf(key))
            if (queryStore == null && flags.queryPrior &&
                !flags.recordingHeld
            ) {
                pruneQueryFileForLocked(setOf(key), nowMs)
            }
            markDirty(query = true)
            persist(nowMs, force = true)
        }
    }

    private fun pruneGraphFileForLocked(
        keys: Set<String>,
        nowMs: Long,
    ) {
        synchronized(restoreLock) {
            // R-4: no file mutation in the restore window.
            if (storesReplacing) return
            val text = runCatching { files.readGraph() }
                .getOrNull() ?: return
            val engine = DikcizAppGraphEngine.fromSerialized(
                text, nowMs, emptySet(),
            )
            val had = engine.nodeKeys().any { key ->
                AppTargetKey.parse(key)?.isHiddenBy(keys) == true
            }
            if (!had) return
            engine.prune(keys)
            engine.updateBlockedKeys(blocked)
            runCatching {
                files.writeGraph(engine.serialize(nowMs))
            }.onFailure { log("graph prune write failed") }

        }
    }

    private fun pruneQueryFileForLocked(
        keys: Set<String>,
        nowMs: Long,
    ) {
        synchronized(restoreLock) {
            // R-4: no file mutation in the restore window.
            if (storesReplacing) return
            val text = runCatching { files.readQuery() }
                .getOrNull() ?: return
            val pruned = DikcizQueryPriorStore.pruneSerialized(
                text, keys, nowMs,
            ) ?: return
            runCatching { files.writeQuery(pruned) }
                .onFailure { log("query memory prune write failed") }

        }
    }

    /**
     * Reset learned history: everything gone, including
     * the query key file and Keystore entry (A-4). With
     * the query switch still on, a fresh store is built
     * under a fresh key, so pre-Reset memory copies are
     * not decryptable under a still-live key.
     */
    fun clearAll(
        nowMs: Long,
        expectedGeneration: Long =
            LearnedReset.restoreGeneration,
        done: (ClearResult) -> Unit = {},
    ) {
        // Queueing preamble under restoreLock, atomic
        // against a restore announce: capture of the
        // generation, the pending mark and the durable
        // marker cannot straddle a restore start. A reset
        // claimed before a restore threads its claim-time
        // generation in, so a restore that started and
        // finished before this call still supersedes it.
        var seq = -1L
        synchronized(restoreLock) {
            // Generation alone decides here, not the flag:
            // a reset claimed after a restore finished but
            // before its queued RAM-drop task cleared the
            // flag carries the current generation and its
            // task queues behind that drop, so it must
            // proceed. A clear queued mid-restore with the
            // current generation is still superseded by
            // the flag check in its task if it runs before
            // the replaced task.
            if (expectedGeneration ==
                LearnedReset.restoreGeneration
            ) {
                seq = ++latestClearSeq
                pendingClearCount += 1
                snapshot = SearchPriorSnapshot.EMPTY
                // F3b: durable marker first, so process
                // death before the clear task runs cannot
                // resurrect the deleted graph/picks on
                // next startup.
                files.writeResetMarker()
            }
        }
        if (seq < 0L) {
            // Already superseded at queue time: no marker
            // written, nothing marked pending, report
            // not-cleared honestly; restore wins.
            log("reset skipped: restore superseded it")
            executor.execute {
                done(ClearResult(false, false, false))
            }
            return
        }
        executor.execute {
            var result = ClearResult(false, false, false)
            try {
                // Check-and-delete under restoreLock: a
                // restore announce cannot slip between the
                // generation check and the deletes, write
                // restored stores, and have this task
                // delete them.
                synchronized(restoreLock) {
                    lastNowMs = nowMs
                    if (storesReplacing ||
                        expectedGeneration !=
                        LearnedReset.restoreGeneration
                    ) {
                        snapshot = SearchPriorSnapshot.EMPTY
                        // Drop the marker only if it is
                        // still this clear's: a newer clear
                        // queued after the restore wrote
                        // the same file for itself, and
                        // deleting it would lose that
                        // reset if the process then died.
                        if (seq == latestClearSeq) {
                            files.deleteResetMarker()
                        }
                        log("reset skipped: restore superseded it")
                        return@synchronized
                    }
                    dropRamStores()
                    val graphOk =
                        runCatching { files.deleteGraph() }
                            .getOrDefault(false)
                    val queryOk =
                        runCatching { files.deleteQuery() }
                            .getOrDefault(false)
                    val keyOk =
                        runCatching { keyProvider.delete() }
                            .getOrDefault(false)
                    graphDeletionPending = !graphOk
                    queryDeletionPending = !(queryOk && keyOk)
                    // No bootstrap resurrection after
                    // Reset: the next load waits for a
                    // switch toggle.
                    graphBootstrapped = true
                    if (enabled && flags.graphRecording) {
                        graph = DikcizAppGraphEngine().also {
                            it.updateBlockedKeys(blocked)
                        }
                    }
                    queryKeyUnavailable =
                        !keyOk && flags.queryPrior
                    snapshot = SearchPriorSnapshot.EMPTY
                    if (enabled && flags.queryPrior && keyOk) {
                        loadQuery(nowMs)
                    }
                    if (graphOk && queryOk && keyOk &&
                        seq == latestClearSeq
                    ) {
                        files.deleteResetMarker()
                    }
                    result = ClearResult(graphOk, queryOk, keyOk)
                }
            } finally {
                synchronized(restoreLock) {
                    pendingClearCount -= 1
                }
            }
            done(result)
        }
    }

    /** Launcher goes to the background: write now. */
    fun flush(nowMs: Long) {
        executor.execute {
            lastNowMs = nowMs
            persist(nowMs, force = true)
        }
    }

    // -------------------------------------------------
    // Internals (executor-confined)
    // -------------------------------------------------

    private fun rememberStart(key: String, atMs: Long) {
        recentStarts.removeAll { it.first == key }
        recentStarts += key to atMs
        recentStarts.removeAll {
            atMs - it.second > CO_OPEN_WINDOW_MS
        }
        while (recentStarts.size > MAX_RECENT_STARTS) {
            recentStarts.removeAt(0)
        }
    }

    private fun isBlocked(key: String): Boolean {
        val parsed = AppTargetKey.parse(key) ?: return true
        return parsed.isHiddenBy(blocked)
    }

    private fun markDirty(
        graph: Boolean = false,
        query: Boolean = false,
    ) {
        if (graph && this.graph != null) graphDirty = true
        if (query && queryStore != null) queryDirty = true
    }

    private fun persist(nowMs: Long, force: Boolean = false) {
        synchronized(restoreLock) {
            if (storesReplacing || resetPending() || !enabled ||
                flags.recordingHeld
            ) return
            if (!force && nowMs - lastWriteMs < WRITE_THROTTLE_MS) {
                return
            }
            var wrote = false
            if (graphDirty) {
                val engine = graph
                if (engine != null) {
                    val ok = runCatching {
                        files.writeGraph(engine.serialize(nowMs))
                    }.isSuccess
                    if (ok) {
                        graphDirty = false
                        wrote = true
                    } else {
                        log("graph write failed")
                    }
                }
            }
            if (queryDirty) {
                val store = queryStore
                if (store != null) {
                    val ok = runCatching {
                        files.writeQuery(store.serialize(nowMs))
                    }.isSuccess
                    if (ok) {
                        queryDirty = false
                        wrote = true
                    } else {
                        log("query memory write failed")
                    }
                }
            }
            if (wrote) lastWriteMs = nowMs

        }
    }

    companion object {
        const val ANCHOR_MAX_AGE_MS = 15 * 60_000L
        const val CO_OPEN_WINDOW_MS = 30 * 60_000L
        const val MAX_CO_OPEN = 5
        const val MAX_RECENT_STARTS = 32
        const val MAX_BOOTSTRAP_LAUNCHES = 2_000
        const val REPLAY_VERSION = 1
        const val WRITE_THROTTLE_MS = 5_000L
        private const val SURFACE_WAIT_MS = 2_000L
    }
}
