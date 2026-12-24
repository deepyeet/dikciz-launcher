package org.fossify.home.dikciz

import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

/**
 * AG-W wiring (E6 adjudication §12/§13): owns the app
 * graph engine and the query-prior store, confines all
 * mutation to one background executor in start order,
 * and publishes immutable snapshots for search. With
 * every switch off it records nothing, reads nothing
 * and creates no file (GW-1). Safe Mode / read-only:
 * nothing is recorded or read.
 *
 * Files (deviation from §3.11's `filesDir/frecency/`
 * prefix, recorded in AGW-GATE.md): the merged P3b
 * backup collector already names `app-graph-v1.json`
 * at the filesDir root as HISTORY, and AG-W must not
 * edit backup code, so all three files live at the
 * filesDir root: graph HISTORY, query memory and its
 * wrapped key OUT.
 */
internal data class GraphFlags(
    val graphSearch: Boolean,
    val queryPrior: Boolean,
    val graphSurfaces: Boolean,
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

/** Storage seam: real files in production, memory in tests. */
internal interface GraphStoreFiles {
    fun readGraph(): String?
    fun writeGraph(text: String)
    fun deleteGraph()
    fun readQuery(): String?
    fun writeQuery(text: String)
    fun deleteQuery()
}

internal class FileGraphStoreFiles(
    private val filesDir: File,
) : GraphStoreFiles {
    override fun readGraph(): String? = read(GRAPH_FILE)
    override fun writeGraph(text: String) = write(GRAPH_FILE, text)
    override fun deleteGraph() = delete(GRAPH_FILE)
    override fun readQuery(): String? = read(QUERY_FILE)
    override fun writeQuery(text: String) = write(QUERY_FILE, text)
    override fun deleteQuery() = delete(QUERY_FILE)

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

    private fun delete(name: String) {
        runCatching { File(filesDir, name).delete() }
        runCatching { File(filesDir, "$name.tmp").delete() }
    }

    companion object {
        const val GRAPH_FILE = "app-graph-v1.json"
        const val QUERY_FILE = "query-prior-v1.json"
        const val QUERY_KEY_FILE = "query-prior-key-v1.json"
    }
}

/** Query key seam: Keystore in production, fixed in tests. */
internal interface QueryKeyProvider {
    /** Null = key unavailable; query memory stays inactive. */
    fun loadOrCreate(): KeyMaterial?
    fun delete()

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
    )

    override fun loadOrCreate(): QueryKeyProvider.KeyMaterial? =
        delegate.loadOrCreate()?.let {
            QueryKeyProvider.KeyMaterial(it.key, it.rotated)
        }

    override fun delete() = delegate.delete()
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
)

// detekt: one wiring owner with injected seams; splitting
// it would scatter the confinement invariant
@Suppress("LongParameterList")
internal class DikcizGraphWiring(
    private val executor: Executor,
    private val files: GraphStoreFiles,
    private val keyProvider: QueryKeyProvider,
    private val launcherPackage: String,
    private val launchLog: () -> List<GraphLaunchRecord> =
        { emptyList() },
    private val log: (String) -> Unit = {},
) {
    @Volatile private var flags = GraphFlags.OFF
    @Volatile private var enabled = true
    private var blocked: Set<String> = emptySet()
    private var graph: DikcizAppGraphEngine? = null
    private var queryStore: DikcizQueryPriorStore? = null
    private var queryKey: ByteArray? = null
    private var recentStarts =
        mutableListOf<Pair<String, Long>>()
    private var sessionEnded = false
    private var graphDirty = false
    private var queryDirty = false
    private var lastWriteMs = 0L

    @Volatile
    var snapshot: SearchPriorSnapshot = SearchPriorSnapshot.EMPTY
        private set

    // -------------------------------------------------
    // Configuration
    // -------------------------------------------------

    fun applyFlags(newFlags: GraphFlags, nowMs: Long) {
        executor.execute { applyFlagsLocked(newFlags, nowMs) }
    }

    /** Safe Mode / read-only copy: record and read nothing. */
    fun setEnabled(value: Boolean) {
        executor.execute {
            enabled = value
            if (!value) snapshot = SearchPriorSnapshot.EMPTY
        }
    }

    fun updateBlockedKeys(keys: Set<String>) {
        executor.execute {
            if (keys == blocked) return@execute
            blocked = keys
            graph?.updateBlockedKeys(keys)
            queryStore?.updateBlockedKeys(keys)
            recentStarts.removeAll { (key, _) ->
                isBlocked(key)
            }
            markDirty(graph = true, query = true)
        }
    }

    private fun applyFlagsLocked(
        newFlags: GraphFlags,
        nowMs: Long,
    ) {
        val old = flags
        flags = newFlags
        if (!enabled) {
            snapshot = SearchPriorSnapshot.EMPTY
            return
        }
        if (newFlags.graphRecording && graph == null) {
            loadGraph(nowMs, bootstrap = newFlags.graphSearch &&
                !old.graphSearch)
        }
        if (!newFlags.graphRecording && old.graphRecording) {
            graph = null
            recentStarts.clear()
            sessionEnded = false
            graphDirty = false
            runCatching { files.deleteGraph() }
            log("graph learning off: learned graph deleted")
        }
        if (newFlags.queryPrior && queryStore == null) {
            loadQuery(nowMs)
        }
        if (!newFlags.queryPrior && old.queryPrior) {
            queryStore = null
            queryKey?.fill(0)
            queryKey = null
            queryDirty = false
            runCatching { files.deleteQuery() }
            runCatching { keyProvider.delete() }
            log("query memory off: memory and key deleted")
        }
        if (!newFlags.anyOn) {
            snapshot = SearchPriorSnapshot.EMPTY
        }
    }

    private fun loadGraph(nowMs: Long, bootstrap: Boolean) {
        val text = runCatching { files.readGraph() }.getOrNull()
        val engine = if (text != null) {
            DikcizAppGraphEngine.fromSerialized(
                text, nowMs, blocked,
            )
        } else {
            DikcizAppGraphEngine(blocked)
        }
        graph = engine
        if (text == null && bootstrap) {
            // Build once from the launcher's own launch
            // log (newest 2,000, in order, same weights)
            // so search does not start empty. The log
            // only ever held owner starts, so automation
            // cannot be told apart inside it — there is
            // none to tell apart.
            val rows = runCatching { launchLog() }
                .getOrDefault(emptyList())
                .takeLast(MAX_BOOTSTRAP_LAUNCHES)
            for (row in rows) {
                val weight = DikcizGraphLaunchPolicy.weight(
                    row.source, LaunchOrigin.OWNER,
                ) ?: continue
                engine.recordLaunch(row.key, row.atMs, weight)
                rememberStart(row.key, row.atMs)
            }
            if (rows.isNotEmpty()) {
                graphDirty = true
                persist(nowMs, force = true)
            }
        }
    }

    private fun loadQuery(nowMs: Long) {
        val material = runCatching { keyProvider.loadOrCreate() }
            .getOrNull()
        if (material == null) {
            // No unprotected fallback, ever.
            log("query memory inactive: key unavailable")
            queryStore = null
            return
        }
        queryKey = material.key
        if (material.rotated) {
            // Old hashes match nothing under a new key.
            runCatching { files.deleteQuery() }
            log("query memory key rotated: old memory deleted")
        }
        val text = if (material.rotated) {
            null
        } else {
            runCatching { files.readQuery() }.getOrNull()
        }
        queryStore = if (text != null) {
            DikcizQueryPriorStore.fromSerialized(
                material.key, text, nowMs, blocked,
            )
        } else {
            DikcizQueryPriorStore(material.key, blocked)
        }
    }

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
            if (!enabled || !flags.graphRecording) return@execute
            val engine = graph ?: return@execute
            val weight = DikcizGraphLaunchPolicy.weight(
                source, origin,
            )
            if (weight == null) {
                // Automation: not learned, session ends.
                engine.endSession()
                sessionEnded = true
                return@execute
            }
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
    fun onUnknownStart(origin: LaunchOrigin) {
        executor.execute {
            if (!enabled || !flags.graphRecording) return@execute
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
            if (!enabled || !flags.queryPrior) return@execute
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
            val result = if (!enabled || !flags.anyOn) {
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
     * AG-W2 follow for one surface commit. Runs the
     * graph read on the wiring executor and waits on
     * the caller's (dock) thread — never the main
     * thread. Null when the switch is off, so the
     * caller keeps today's signal for the whole
     * calculation; non-null replaces it for every app,
     * with no per-app fallback and no co-open.
     */
    fun surfaceFollow(
        anchorKey: String?,
        anchorAgeMs: Long,
        keyByPackage: Map<String, String>,
        nowMs: Long,
    ): SurfaceGraphFollow? {
        if (!enabled || !flags.graphSurfaces) return null
        val latch = CountDownLatch(1)
        var result: SurfaceGraphFollow? = null
        executor.execute {
            try {
                result = surfaceFollowLocked(
                    anchorKey, anchorAgeMs, keyByPackage, nowMs,
                )
            } finally {
                latch.countDown()
            }
        }
        val finished = runCatching {
            latch.await(SURFACE_WAIT_MS, TimeUnit.MILLISECONDS)
        }.getOrDefault(false)
        return if (finished) result else null
    }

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
            graph?.prune(setOf(key))
            queryStore?.prune(setOf(key))
            recentStarts.removeAll { it.first == key }
            markDirty(graph = true, query = true)
            persist(nowMs, force = true)
        }
    }

    /** Demoted/archived: query picks gone, graph stays. */
    fun clearPicks(key: String, nowMs: Long) {
        executor.execute {
            queryStore?.prune(setOf(key))
            markDirty(query = true)
            persist(nowMs, force = true)
        }
    }

    /** Reset learned history: everything gone. */
    fun clearAll(nowMs: Long, done: (ClearResult) -> Unit = {}) {
        executor.execute {
            graph?.clear()
            queryStore?.clear()
            recentStarts.clear()
            sessionEnded = false
            graphDirty = false
            queryDirty = false
            val graphOk = runCatching { files.deleteGraph() }
                .isSuccess
            val queryOk = runCatching { files.deleteQuery() }
                .isSuccess
            snapshot = SearchPriorSnapshot.EMPTY
            done(ClearResult(graphOk, queryOk))
        }
    }

    /** Launcher goes to the background: write now. */
    fun flush(nowMs: Long) {
        executor.execute { persist(nowMs, force = true) }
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

    companion object {
        const val ANCHOR_MAX_AGE_MS = 15 * 60_000L
        const val CO_OPEN_WINDOW_MS = 30 * 60_000L
        const val MAX_CO_OPEN = 5
        const val MAX_RECENT_STARTS = 32
        const val MAX_BOOTSTRAP_LAUNCHES = 2_000
        const val WRITE_THROTTLE_MS = 5_000L
        private const val SURFACE_WAIT_MS = 2_000L
    }
}
