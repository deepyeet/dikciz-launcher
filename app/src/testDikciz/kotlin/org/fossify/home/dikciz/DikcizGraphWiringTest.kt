package org.fossify.home.dikciz

import java.io.File
import java.util.concurrent.Executor
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Assert.fail
import org.junit.Test

/**
 * AG-W1 wiring: switches off by default and inert,
 * co-open from own starts only, automation never
 * learned, query memory under a wrapped key, deletion
 * on switch-off / hide / demote / reset.
 */
class DikcizGraphWiringTest {

    // PL-0.6: LearnedReset.restoreInProgress is process-wide;
    // a test that starts a restore without finishing it must
    // not leak the flag into the next test in this JVM.
    @Before
    @After
    fun clearRestoreFlag() {
        if (LearnedReset.restoreInProgress) {
            LearnedReset.onStoresReplaced()
        }
    }

    private class FakeFiles : GraphStoreFiles {
        var graph: String? = null
        var query: String? = null
        var graphWrites = 0
        var failGraphDelete = false
        var failQueryDelete = false
        override fun readGraph(): String? = graph
        override fun writeGraph(text: String) {
            graph = text
            graphWrites += 1
        }
        override fun deleteGraph(): Boolean {
            if (failGraphDelete) return false
            graph = null
            return true
        }
        override fun graphExists(): Boolean = graph != null
        override fun readQuery(): String? = query
        override fun writeQuery(text: String) {
            query = text
        }
        override fun deleteQuery(): Boolean {
            if (failQueryDelete) return false
            query = null
            return true
        }
        override fun queryExists(): Boolean = query != null
        var marker = false
        override fun writeResetMarker(): Boolean {
            marker = true
            return true
        }
        override fun resetMarkerExists(): Boolean = marker
        override fun deleteResetMarker(): Boolean {
            marker = false
            return true
        }
    }

    private class FakeKey(
        var available: Boolean = true,
        var rotated: Boolean = false,
    ) : QueryKeyProvider {
        var deleted = false
        var loadCount = 0
        var deleteCount = 0
        var failDelete = false
        private var seed = 1
        override fun loadOrCreate():
            QueryKeyProvider.KeyMaterial? {
            loadCount += 1
            if (!available) return null
            val material = QueryKeyProvider.KeyMaterial(
                ByteArray(32) { (it + seed).toByte() },
                rotated,
            )
            rotated = false
            return material
        }
        override fun delete(): Boolean {
            deleteCount += 1
            if (failDelete) return false
            deleted = true
            // Next mint is a fresh key, signalling rotation.
            seed += 100
            rotated = true
            return true
        }
    }

    private val direct = Executor { it.run() }
    private val t0 = 1_700_000_000_000L
    private val a = "com.example.alpha/.Main"
    private val b = "com.example.beta/.Main"
    private val c = "com.example.gamma/.Main"
    private val h = "com.example.hidden/.Main"

    private fun wiring(
        files: FakeFiles = FakeFiles(),
        key: FakeKey = FakeKey(),
        log: List<GraphBootstrapRow>? = emptyList(),
        logs: MutableList<String>? = null,
        executor: Executor = direct,
        surfaceWaitMs: Long = 2_000L,
        launchLog: (() -> List<GraphBootstrapRow>?)? = null,
        replayVersion: () -> Int = { 1 },
        markReplayed: () -> Boolean = { true },
    ): DikcizGraphWiring = DikcizGraphWiring(
        executor = executor,
        files = files,
        keyProvider = key,
        launcherPackage = "com.example.launcher",
        launchLog = launchLog ?: { log },
        log = { message -> logs?.add(message) },
        surfaceWaitMs = surfaceWaitMs,
        replayVersion = replayVersion,
        markReplayed = markReplayed,
    )

    private fun launch(
        wiring: DikcizGraphWiring,
        key: String,
        atMs: Long,
        source: DikcizLaunchSource = DikcizLaunchSource.Search,
        origin: LaunchOrigin = LaunchOrigin.OWNER,
    ) = wiring.onLaunch(key, source, origin, atMs)

    private fun launchRow(
        key: String,
        atMs: Long,
    ): GraphBootstrapRow = GraphBootstrapRow.Launch(
        GraphLaunchRecord(key, DikcizLaunchSource.Search, atMs),
    )

    private fun prepare(
        wiring: DikcizGraphWiring,
        atMs: Long,
    ): SearchPriorSnapshot {
        var result = SearchPriorSnapshot.EMPTY
        wiring.prepareSearch(atMs) { result = it }
        return result
    }

    @Test
    fun switchesOffRecordNothingAndCreateNoFile() {
        val files = FakeFiles()
        val wiring = wiring(files)
        wiring.applyFlags(GraphFlags.OFF, t0)
        repeat(100) { index ->
            launch(wiring, if (index % 2 == 0) a else b, t0 + index)
        }
        repeat(50) {
            wiring.onSearchPick(
                "alp", a, LaunchOrigin.OWNER, t0,
            )
        }
        wiring.flush(t0 + 60_000)
        assertNull(files.graph)
        assertNull(files.query)
        assertTrue(prepare(wiring, t0).graphByKey.isEmpty())
    }

    @Test
    fun weightTableEverySourceBothOrigins() {
        val expected = mapOf(
            DikcizLaunchSource.Dock to 0.5,
            DikcizLaunchSource.Suggestion to 0.5,
            DikcizLaunchSource.Search to 1.0,
            DikcizLaunchSource.Drawer to 1.0,
            DikcizLaunchSource.Home to 1.0,
            DikcizLaunchSource.Notification to 0.5,
            DikcizLaunchSource.Shortcut to 0.5,
            DikcizLaunchSource.External to 0.5,
        )
        for ((source, weight) in expected) {
            assertEquals(
                weight,
                DikcizGraphLaunchPolicy.weight(
                    source, LaunchOrigin.OWNER,
                )!!,
                0.0,
            )
            assertNull(
                DikcizGraphLaunchPolicy.weight(
                    source, LaunchOrigin.AUTOMATION,
                ),
            )
        }
    }

    @Test
    fun automationStartNotLearnedAndEndsSession() {
        val wiring = wiring()
        wiring.applyFlags(
            GraphFlags(true, false, true), t0,
        )
        // Habit A -> C three times.
        repeat(3) { index ->
            launch(wiring, a, t0 + index * 120_000)
            launch(wiring, c, t0 + index * 120_000 + 60_000)
        }
        val before = prepare(wiring, t0 + 400_000)
        assertTrue((before.graphByKey[a] ?: 0.0) > 0.0)
        // Agent opens B, then owner opens C: no A->C link
        // may form across B, and B itself is not learned.
        launch(wiring, a, t0 + 500_000)
        launch(
            wiring, b, t0 + 560_000,
            origin = LaunchOrigin.AUTOMATION,
        )
        val afterAgent = prepare(wiring, t0 + 570_000)
        assertFalse(afterAgent.graphByKey.containsKey(b))
        val evidenceBefore = wiring.surfaceFollow(
            a, 0L,
            mapOf(
                "com.example.beta" to b,
                "com.example.gamma" to c,
            ),
            t0 + 570_000,
        )!!.evidenceByPackage
        launch(wiring, c, t0 + 620_000)
        val follow = wiring.surfaceFollow(
            a, 0L,
            mapOf(
                "com.example.beta" to b,
                "com.example.gamma" to c,
            ),
            t0 + 620_000,
        )!!
        // No A->C evidence formed across agent B (decay
        // only), and B itself carries no evidence from A.
        assertTrue(
            follow.evidenceByPackage
                .getValue("com.example.gamma") <=
                evidenceBefore.getValue("com.example.gamma") +
                1e-9,
        )
        assertEquals(
            0.0,
            follow.evidenceByPackage
                .getValue("com.example.beta"),
            0.0,
        )
    }

    @Test
    fun coOpenFromOwnStartsOnlyWithinWindow() {
        val wiring = wiring()
        wiring.applyFlags(
            GraphFlags(true, false, false), t0,
        )
        launch(wiring, a, t0)
        launch(wiring, b, t0 + 60_000)
        // Anchor is B (last own start); A is co-open.
        val snapshot = prepare(wiring, t0 + 120_000)
        assertTrue(
            "graphByKey=${snapshot.graphByKey}",
            (snapshot.graphByKey[a] ?: 0.0) > 0.0,
        )
        // 31 minutes later the anchor is stale (>15 min)
        // but B is still co-open (<=30 min from its start
        // at +1 min): only the co-open part remains.
        val stale = prepare(wiring, t0 + 31 * 60_000)
        assertTrue((stale.graphByKey[b] ?: 0.0) > 0.0)
        assertFalse(stale.graphByKey.containsKey(a))
        // Past 30 min from every start: nothing.
        val gone = prepare(wiring, t0 + 32 * 60_000)
        assertTrue(gone.graphByKey.isEmpty())
    }

    @Test
    fun hiddenStartEndsSessionAndIsNeverStored() {
        val files = FakeFiles()
        val wiring = wiring(files)
        wiring.updateBlockedKeys(setOf("com.example.hidden"))
        wiring.applyFlags(
            GraphFlags(true, true, false), t0,
        )
        launch(wiring, a, t0)
        launch(wiring, h, t0 + 60_000)
        launch(wiring, c, t0 + 120_000)
        wiring.onSearchPick("hid", h, LaunchOrigin.OWNER, t0)
        wiring.flush(t0 + 180_000)
        assertFalse(files.graph!!.contains("hidden"))
        assertFalse(files.query!!.contains("hidden"))
        assertFalse(files.query!!.contains("hid"))
    }

    @Test
    fun queryMemoryPickAffinityAndSwitchOffDeletes() {
        val files = FakeFiles()
        val key = FakeKey()
        val wiring = wiring(files, key)
        wiring.applyFlags(
            GraphFlags(false, true, false), t0,
        )
        repeat(3) {
            wiring.onSearchPick(
                "alpha", a, LaunchOrigin.OWNER, t0 + it,
            )
        }
        // Automation picks are not learned.
        repeat(3) {
            wiring.onSearchPick(
                "beta", b, LaunchOrigin.AUTOMATION, t0 + it,
            )
        }
        val snapshot = prepare(wiring, t0 + 10_000)
        assertTrue(
            "query=${snapshot.queryAffinities("alp")}",
            (snapshot.queryAffinities("alp")[a] ?: 0.0) > 0.0,
        )
        assertTrue(snapshot.queryAffinities("bet").isEmpty())
        wiring.flush(t0 + 20_000)
        // The query text itself is never stored; only
        // hashed prefixes (the target key legitimately
        // contains the package name).
        assertFalse(files.query!!.contains("\"alp\""))
        assertFalse(files.query!!.contains("\"alpha\""))
        wiring.applyFlags(GraphFlags.OFF, t0 + 30_000)
        assertNull(files.query)
        assertTrue(key.deleted)
    }

    @Test
    fun keyUnavailableKeepsQueryMemoryInactive() {
        val files = FakeFiles()
        val key = FakeKey(available = false)
        val logs = mutableListOf<String>()
        val wiring = wiring(files, key, logs = logs)
        wiring.applyFlags(
            GraphFlags(false, true, false), t0,
        )
        wiring.onSearchPick("alpha", a, LaunchOrigin.OWNER, t0)
        wiring.flush(t0 + 60_000)
        assertNull(files.query)
        assertTrue(
            prepare(wiring, t0).queryAffinities("alp")
                .isEmpty(),
        )
        // A-4 latch: repeated syncs neither retry the
        // key load nor log again; a flag toggle retries.
        repeat(5) {
            wiring.applyFlags(
                GraphFlags(false, true, false), t0 + it,
            )
        }
        assertEquals(1, key.loadCount)
        assertEquals(
            1,
            logs.count { it.contains("key unavailable") },
        )
        wiring.applyFlags(GraphFlags.OFF, t0 + 10)
        wiring.applyFlags(
            GraphFlags(false, true, false), t0 + 11,
        )
        assertEquals(2, key.loadCount)
    }

    @Test
    fun rotatedKeyDeletesOldMemory() {
        val files = FakeFiles()
        files.query = """{"v":1,"t":0,"k":[],"b":[]}"""
        val wiring = wiring(files, FakeKey(rotated = true))
        wiring.applyFlags(
            GraphFlags(false, true, false), t0,
        )
        assertNull(files.query)
    }

    @Test
    fun graphSwitchesOffDeleteGraph() {
        val files = FakeFiles()
        val wiring = wiring(files)
        wiring.applyFlags(
            GraphFlags(true, false, true), t0,
        )
        launch(wiring, a, t0)
        launch(wiring, b, t0 + 60_000)
        wiring.flush(t0 + 120_000)
        assertTrue(files.graph != null)
        // One graph switch still on: graph stays.
        wiring.applyFlags(
            GraphFlags(false, false, true), t0 + 180_000,
        )
        assertTrue(files.graph != null)
        wiring.applyFlags(GraphFlags.OFF, t0 + 240_000)
        assertNull(files.graph)
    }

    @Test
    fun forgetClearPicksAndClearAll() {
        val files = FakeFiles()
        val wiring = wiring(files)
        wiring.applyFlags(
            GraphFlags(true, true, false), t0,
        )
        repeat(3) { index ->
            launch(wiring, a, t0 + index * 120_000)
            launch(wiring, b, t0 + index * 120_000 + 60_000)
            wiring.onSearchPick(
                "beta", b, LaunchOrigin.OWNER, t0 + index,
            )
        }
        launch(wiring, a, t0 + 390_000)
        // Demote: picks gone, graph stays.
        wiring.clearPicks(b, t0 + 400_000)
        var snapshot = prepare(wiring, t0 + 400_000)
        assertTrue(snapshot.queryAffinities("bet").isEmpty())
        assertTrue((snapshot.graphByKey[b] ?: 0.0) > 0.0)
        // Forget: both gone.
        wiring.forget(b, t0 + 410_000)
        snapshot = prepare(wiring, t0 + 410_000)
        assertFalse(snapshot.graphByKey.containsKey(b))
        // Reset: files gone.
        var result: ClearResult? = null
        wiring.clearAll(t0 + 420_000) { result = it }
        assertTrue(result!!.graphCleared)
        assertTrue(result!!.queryCleared)
        assertTrue(result!!.keyCleared)
        assertNull(files.graph)
        assertNull(files.query)
    }

    @Test
    fun bootstrapFromLaunchLogOnce() {
        val files = FakeFiles()
        val log = listOf(
            launchRow(a, t0),
            launchRow(b, t0 + 60_000),
            launchRow(a, t0 + 120_000),
            launchRow(b, t0 + 180_000),
        )
        val wiring = wiring(files, log = log)
        wiring.applyFlags(
            GraphFlags(true, false, false), t0 + 240_000,
        )
        launch(wiring, a, t0 + 230_000)
        val snapshot = prepare(wiring, t0 + 240_000)
        assertTrue(
            "graphByKey=${snapshot.graphByKey}",
            (snapshot.graphByKey[b] ?: 0.0) > 0.0,
        )
        assertTrue(files.graph != null)
    }

    @Test
    fun bootstrapBreakPreventsInventedLink() {
        // D29-7: A, hidden, B in the log must not invent
        // an A->B link; the hidden row ends the session.
        val log = listOf(
            launchRow(a, t0),
            GraphBootstrapRow.Break,
            launchRow(b, t0 + 60_000),
            launchRow(a, t0 + 120_000),
            GraphBootstrapRow.Break,
            GraphBootstrapRow.Break,
            launchRow(b, t0 + 180_000),
        )
        val wiring = wiring(log = log)
        wiring.applyFlags(
            GraphFlags(true, false, true), t0 + 240_000,
        )
        val follow = wiring.surfaceFollow(
            a, 0L, mapOf("com.example.beta" to b),
            t0 + 240_000,
        )!!
        assertEquals(
            0.0,
            follow.evidenceByPackage
                .getValue("com.example.beta"),
            0.0,
        )
    }

    @Test
    fun surfacesOnlyBootstrapsFromLaunchLog() {
        val log = listOf(
            launchRow(a, t0),
            launchRow(b, t0 + 60_000),
            launchRow(a, t0 + 120_000),
            launchRow(b, t0 + 180_000),
            launchRow(a, t0 + 240_000),
            launchRow(b, t0 + 300_000),
        )
        val wiring = wiring(log = log)
        wiring.applyFlags(
            GraphFlags(false, false, true), t0 + 360_000,
        )
        val follow = wiring.surfaceFollow(
            a, 0L, mapOf("com.example.beta" to b),
            t0 + 360_000,
        )!!
        assertTrue(
            follow.evidenceByPackage
                .getValue("com.example.beta") > 0.0,
        )
    }

    @Test
    fun emptyCataloguePostponesBootstrap() {
        var rows: List<GraphBootstrapRow>? = null
        val wiring = wiring(launchLog = { rows })
        wiring.applyFlags(
            GraphFlags(true, false, false), t0,
        )
        assertTrue(prepare(wiring, t0).graphByKey.isEmpty())
        rows = listOf(
            launchRow(a, t0),
            launchRow(b, t0 + 60_000),
            launchRow(a, t0 + 120_000),
            launchRow(b, t0 + 180_000),
        )
        wiring.applyFlags(
            GraphFlags(true, false, false), t0 + 240_000,
        )
        launch(wiring, a, t0 + 230_000)
        assertTrue(
            (prepare(wiring, t0 + 240_000)
                .graphByKey[b] ?: 0.0) > 0.0,
        )
    }

    @Test
    fun replayMatchesLiveLinks() {
        val events = listOf(
            a to t0, b to t0 + 60_000,
            a to t0 + 120_000, b to t0 + 180_000,
            a to t0 + 240_000, c to t0 + 300_000,
        )
        val live = wiring()
        live.applyFlags(GraphFlags(true, false, true), t0)
        for ((key, at) in events) launch(live, key, at)
        val replayed = wiring(
            log = events.map { (key, at) -> launchRow(key, at) },
        )
        replayed.applyFlags(
            GraphFlags(true, false, true), t0 + 360_000,
        )
        val packages = mapOf(
            "com.example.beta" to b,
            "com.example.gamma" to c,
        )
        assertEquals(
            live.surfaceFollow(a, 0L, packages, t0 + 360_000)!!
                .evidenceByPackage,
            replayed.surfaceFollow(
                a, 0L, packages, t0 + 360_000,
            )!!.evidenceByPackage,
        )
    }

    @Test
    fun rebuildOnceDropsInventedLinkAndMarksAfterWrite() {
        // Seed a 0.117-style graph with an invented A->B
        // link (built by direct launches), marker at 0,
        // log showing A, Break, B: rebuild loses the link.
        val files = FakeFiles()
        val seed = wiring(files)
        seed.applyFlags(GraphFlags(true, false, true), t0)
        repeat(3) { index ->
            launch(seed, a, t0 + index * 120_000)
            launch(seed, b, t0 + index * 120_000 + 60_000)
        }
        seed.flush(t0 + 400_000)
        assertTrue(files.graph != null)
        var version = 0
        var marks = 0
        val log = listOf(
            launchRow(a, t0),
            GraphBootstrapRow.Break,
            launchRow(b, t0 + 60_000),
        )
        val wiring = wiring(
            files, log = log,
            replayVersion = { version },
            markReplayed = { marks += 1; version = 1; true },
        )
        wiring.applyFlags(
            GraphFlags(true, false, true), t0 + 480_000,
        )
        assertEquals(1, marks)
        val follow = wiring.surfaceFollow(
            a, 0L, mapOf("com.example.beta" to b),
            t0 + 480_000,
        )!!
        assertEquals(
            0.0,
            follow.evidenceByPackage
                .getValue("com.example.beta"),
            0.0,
        )
        // Runs once: a second wiring over the rebuilt
        // file with marker 1 does not rebuild or re-mark.
        val again = wiring(
            files, log = log,
            replayVersion = { version },
            markReplayed = { marks += 1; true },
        )
        again.applyFlags(
            GraphFlags(true, false, true), t0 + 540_000,
        )
        assertEquals(1, marks)
    }

    @Test
    fun rebuildEmptyLogKeepsOldGraphAndMarker() {
        val files = FakeFiles()
        val seed = wiring(files)
        seed.applyFlags(GraphFlags(true, false, true), t0)
        launch(seed, a, t0)
        launch(seed, b, t0 + 60_000)
        seed.flush(t0 + 120_000)
        val seeded = files.graph
        var marks = 0
        val wiring = wiring(
            files, log = emptyList(),
            replayVersion = { 0 },
            markReplayed = { marks += 1; true },
        )
        wiring.applyFlags(
            GraphFlags(true, false, true), t0 + 180_000,
        )
        assertEquals(seeded, files.graph)
        assertEquals(0, marks)
    }

    @Test
    fun rebuildAllBreakLogDropsOldGraphAndMarks() {
        // A log whose rows all break (hidden, unmapped,
        // dual-profile) is not an empty log: keeping the
        // old graph would show its invented links until
        // some later launch happened to rebuild.
        val files = FakeFiles()
        val seed = wiring(files)
        seed.applyFlags(GraphFlags(true, false, true), t0)
        launch(seed, a, t0)
        launch(seed, b, t0 + 60_000)
        seed.flush(t0 + 120_000)
        val seeded = files.graph
        var marks = 0
        val wiring = wiring(
            files,
            log = listOf(
                GraphBootstrapRow.Break,
                GraphBootstrapRow.Break,
            ),
            replayVersion = { 0 },
            markReplayed = { marks += 1; true },
        )
        wiring.applyFlags(
            GraphFlags(true, false, true), t0 + 180_000,
        )
        assertEquals(1, marks)
        assertTrue(files.graph != seeded)
        val follow = wiring.surfaceFollow(
            a, 0L, mapOf("com.example.beta" to b),
            t0 + 180_000,
        )!!
        assertEquals(
            0.0,
            follow.evidenceByPackage
                .getValue("com.example.beta"),
            0.0,
        )
    }

    @Test
    fun rebuildCrashBeforeMarkerRepeatsSafely() {
        val files = FakeFiles()
        val seed = wiring(files)
        seed.applyFlags(GraphFlags(true, false, true), t0)
        repeat(3) { index ->
            launch(seed, a, t0 + index * 120_000)
            launch(seed, b, t0 + index * 120_000 + 60_000)
        }
        seed.flush(t0 + 400_000)
        val log = listOf(
            launchRow(a, t0),
            launchRow(b, t0 + 60_000),
            launchRow(a, t0 + 120_000),
            launchRow(b, t0 + 180_000),
        )
        // First attempt: file replaced, marker write
        // fails (crash window). Second: rebuild repeats
        // from the same log, same result, marker lands.
        var version = 0
        val first = wiring(
            files, log = log,
            replayVersion = { version },
            markReplayed = { false },
        )
        first.applyFlags(
            GraphFlags(true, false, true), t0 + 480_000,
        )
        val rebuiltOnce = files.graph
        val second = wiring(
            files, log = log,
            replayVersion = { version },
            markReplayed = { version = 1; true },
        )
        second.applyFlags(
            GraphFlags(true, false, true), t0 + 540_000,
        )
        assertEquals(1, version)
        assertEquals(rebuiltOnce, files.graph)
    }

    @Test
    fun resetBeforeRebuildWins() {
        val files = FakeFiles()
        val seed = wiring(files)
        seed.applyFlags(GraphFlags(true, false, true), t0)
        launch(seed, a, t0)
        launch(seed, b, t0 + 60_000)
        seed.flush(t0 + 120_000)
        var marks = 0
        val wiring = wiring(
            files,
            log = listOf(
                launchRow(a, t0),
                launchRow(b, t0 + 60_000),
            ),
            replayVersion = { 0 },
            markReplayed = { marks += 1; true },
        )
        wiring.clearAll(t0 + 180_000)
        wiring.applyFlags(
            GraphFlags(true, false, true), t0 + 240_000,
        )
        wiring.flush(t0 + 300_000)
        assertNull(files.graph)
        assertEquals(0, marks)
    }

    @Test
    fun surfaceFollowEvidenceAndWholeCalculation() {
        val wiring = wiring()
        wiring.applyFlags(
            GraphFlags(false, false, true), t0,
        )
        // Two full-weight A->B starts: evidence < 2.0,
        // no label; signal needs >= 1.5.
        repeat(2) { index ->
            launch(wiring, a, t0 + index * 120_000)
            launch(wiring, b, t0 + index * 120_000 + 60_000)
        }
        var follow = wiring.surfaceFollow(
            a, 60_000,
            mapOf(
                "com.example.beta" to b,
                "com.example.gamma" to c,
            ),
            t0 + 240_000,
        )!!
        assertTrue(
            follow.evidenceByPackage
                .getValue("com.example.beta") < 2.0,
        )
        assertFalse(
            DikcizGraphFollow.mayNameAnchor(
                follow.evidenceByPackage
                    .getValue("com.example.beta"),
            ),
        )
        // Whole calculation: unknown app gets 0, no
        // fallback to today's signal.
        assertEquals(
            0.0,
            follow.signalByPackage
                .getValue("com.example.gamma"),
            0.0,
        )
        // Third start inside the hour: label allowed.
        launch(wiring, a, t0 + 300_000)
        launch(wiring, b, t0 + 360_000)
        follow = wiring.surfaceFollow(
            a, 60_000,
            mapOf("com.example.beta" to b),
            t0 + 420_000,
        )!!
        assertTrue(
            DikcizGraphFollow.mayNameAnchor(
                follow.evidenceByPackage
                    .getValue("com.example.beta"),
            ),
        )
        assertTrue(
            follow.signalByPackage
                .getValue("com.example.beta") > 0.0,
        )
        // Anchor older than 15 minutes: signal 0.
        val stale = wiring.surfaceFollow(
            a, 16 * 60_000,
            mapOf("com.example.beta" to b),
            t0 + 420_000,
        )!!
        assertEquals(
            0.0,
            stale.signalByPackage.getValue("com.example.beta"),
            0.0,
        )
    }

    @Test
    fun workProfileKeysStaySeparate() {
        val wiring = wiring()
        wiring.applyFlags(
            GraphFlags(true, false, false), t0,
        )
        val workB = "com.example.beta/.Main#u10"
        repeat(3) { index ->
            launch(wiring, a, t0 + index * 120_000)
            launch(wiring, workB, t0 + index * 120_000 + 60_000)
        }
        launch(wiring, a, t0 + 390_000)
        val snapshot = prepare(wiring, t0 + 400_000)
        assertTrue(
            "graphByKey=${snapshot.graphByKey}",
            (snapshot.graphByKey[workB] ?: 0.0) > 0.0,
        )
        assertFalse(snapshot.graphByKey.containsKey(b))
    }

    @Test
    fun configDefaultsOmittedAndRoundTrip() {
        val defaults = DikcizFrecencyConfiguration()
        assertFalse(defaults.graphSearchEnabled)
        assertFalse(defaults.queryPriorEnabled)
        assertFalse(defaults.graphSurfacesEnabled)
        val json = with(DikcizFrecencyCodec) { defaults.toJson() }
        assertFalse(json.has("graphSearchEnabled"))
        assertFalse(json.has("queryPriorEnabled"))
        assertFalse(json.has("graphSurfacesEnabled"))
        val on = defaults.copy(
            graphSearchEnabled = true,
            queryPriorEnabled = true,
            graphSurfacesEnabled = true,
        )
        val parsed = DikcizFrecencyCodec.parse(
            with(DikcizFrecencyCodec) { on.toJson() }, "test",
        )
        assertEquals(on.graphSearchEnabled, parsed.graphSearchEnabled)
        assertEquals(on.queryPriorEnabled, parsed.queryPriorEnabled)
        assertEquals(
            on.graphSurfacesEnabled, parsed.graphSurfacesEnabled,
        )
        val patched = DikcizFrecencyCodec.applyPatch(
            defaults,
            JSONObject().put("graphSearchEnabled", true),
            "test",
        )
        assertTrue(patched.graphSearchEnabled)
        assertFalse(patched.queryPriorEnabled)
        try {
            DikcizFrecencyCodec.applyPatch(
                defaults,
                JSONObject().put("queryPriorEnabled", "yes"),
                "test",
            )
            fail("invalid boolean must be refused")
        // detekt: refusal is the asserted outcome
        } catch (expected: HomeConfigException) {
            // Strict codec, as for every other switch.
        }
    }

    private fun seededGraphText(): String {
        val engine = DikcizAppGraphEngine()
        repeat(3) { index ->
            engine.recordLaunch(a, t0 + index * 120_000, 1.0)
            engine.recordLaunch(b, t0 + index * 120_000 + 60_000, 1.0)
            engine.recordLaunch(h, t0 + index * 120_000 + 90_000, 1.0)
        }
        return engine.serialize(t0 + 400_000)
    }

    private fun seededQueryText(): String {
        val store = DikcizQueryPriorStore(
            ByteArray(32) { (it + 1).toByte() },
        )
        repeat(3) {
            store.recordPick("beta", b, t0 + it)
            store.recordPick("hidden", h, t0 + it)
            store.recordPick("alpha", a, t0 + it)
        }
        return store.serialize(t0 + 400_000)
    }

    @Test
    fun firstSyncOffDeletesPreExistingFilesAndKey() {
        // A-1: MCP-off + process restart, restore with
        // switches off, downgrade: first sync is OFF
        // against OFF and must still delete everything.
        val files = FakeFiles()
        files.graph = seededGraphText()
        files.query = seededQueryText()
        val key = FakeKey()
        val wiring = wiring(files, key)
        wiring.applyFlags(GraphFlags.OFF, t0)
        assertNull(files.graph)
        assertNull(files.query)
        assertTrue(key.deleted)
    }

    @Test
    fun offInSafeModeDeletesAndExitDoesNotResurrect() {
        val files = FakeFiles()
        val key = FakeKey()
        val wiring = wiring(files, key)
        wiring.applyFlags(GraphFlags(true, true, false), t0)
        launch(wiring, a, t0)
        launch(wiring, b, t0 + 60_000)
        wiring.onSearchPick("beta", b, LaunchOrigin.OWNER, t0)
        wiring.flush(t0 + 120_000)
        assertTrue(files.graph != null)
        assertTrue(files.query != null)
        wiring.setEnabled(false)
        wiring.applyFlags(GraphFlags.OFF, t0 + 180_000)
        assertNull(files.graph)
        assertNull(files.query)
        assertTrue(key.deleted)
        wiring.setEnabled(true)
        wiring.flush(t0 + 240_000)
        assertNull(files.graph)
        assertNull(files.query)
    }

    @Test
    fun deleteFailureRetriesOnNextSyncAndLogsHonestly() {
        val files = FakeFiles()
        files.graph = seededGraphText()
        files.query = seededQueryText()
        files.failGraphDelete = true
        val key = FakeKey()
        key.failDelete = true
        val logs = mutableListOf<String>()
        val wiring = wiring(files, key, logs = logs)
        wiring.applyFlags(GraphFlags.OFF, t0)
        assertTrue(files.graph != null)
        assertTrue(logs.any { it.contains("delete failed") })
        assertFalse(logs.any { it.contains("deleted") })
        files.failGraphDelete = false
        key.failDelete = false
        wiring.applyFlags(GraphFlags.OFF, t0 + 60_000)
        assertNull(files.graph)
        assertNull(files.query)
        assertTrue(key.deleted)
    }

    @Test
    fun restoreReplacedFileSurvivesFlushAndOffDeletesIt() {
        // A-3/IF-01: start -> restore -> background ->
        // file is still the restored one.
        val files = FakeFiles()
        val wiring = wiring(files)
        wiring.applyFlags(GraphFlags(true, false, false), t0)
        launch(wiring, a, t0)
        launch(wiring, b, t0 + 60_000)
        wiring.flush(t0 + 120_000)
        val restored = seededGraphText()
        wiring.onStoresReplacing()
        files.graph = restored
        wiring.onStoresReplaced()
        wiring.flush(t0 + 180_000)
        assertEquals(restored, files.graph)
        // Restored switches off: restored graph deleted.
        wiring.applyFlags(GraphFlags.OFF, t0 + 240_000)
        assertNull(files.graph)
    }

    @Test
    fun restoreThenOnLoadsRestoredGraphNotOldRam() {
        val files = FakeFiles()
        val wiring = wiring(files)
        wiring.applyFlags(GraphFlags(true, false, false), t0)
        launch(wiring, a, t0)
        launch(wiring, c, t0 + 60_000)
        wiring.flush(t0 + 120_000)
        wiring.onStoresReplacing()
        files.graph = seededGraphText()
        wiring.onStoresReplaced()
        wiring.applyFlags(
            GraphFlags(true, false, false), t0 + 180_000,
        )
        launch(wiring, a, t0 + 240_000)
        val snapshot = prepare(wiring, t0 + 300_000)
        assertTrue((snapshot.graphByKey[b] ?: 0.0) > 0.0)
    }

    @Test
    fun exclusionsPrunedOnFirstSyncFromDisk() {
        // A-5: hidden + archived changed while process
        // dead; first sync prunes both files at once,
        // other apps remain.
        val files = FakeFiles()
        files.graph = seededGraphText()
        files.query = seededQueryText()
        val wiring = wiring(files)
        wiring.reconcileExclusions(
            blockedKeys = setOf("com.example.hidden"),
            demotedOrArchived = setOf("com.example.beta"),
            nowMs = t0 + 400_000,
        )
        wiring.applyFlags(GraphFlags(true, true, false), t0 + 400_000)
        assertFalse(files.graph!!.contains("hidden"))
        assertFalse(files.query!!.contains("hidden"))
        assertFalse(files.query!!.contains("beta"))
        assertTrue(files.graph!!.contains("beta"))
        assertTrue(files.query!!.contains("alpha"))
    }

    @Test
    fun exclusionsPruneFilesWhenStoreNotLoaded() {
        // A-5: Safe Mode / key unavailable must not leave
        // a blocked key on disk.
        val files = FakeFiles()
        files.graph = seededGraphText()
        files.query = seededQueryText()
        val wiring = wiring(files, FakeKey(available = false))
        wiring.applyFlags(GraphFlags(true, true, false), t0 + 400_000)
        wiring.setEnabled(false)
        wiring.reconcileExclusions(
            blockedKeys = setOf("com.example.hidden"),
            demotedOrArchived = setOf("com.example.beta"),
            nowMs = t0 + 460_000,
        )
        assertFalse(files.graph!!.contains("hidden"))
        assertFalse(files.query!!.contains("hidden"))
        assertFalse(files.query!!.contains("beta"))
    }

    @Test
    fun partialSwitchOffAndForgetClearSnapshot() {
        // A-6.
        val wiring = wiring()
        wiring.applyFlags(GraphFlags(true, true, false), t0)
        repeat(3) { index ->
            launch(wiring, a, t0 + index * 120_000)
            launch(wiring, b, t0 + index * 120_000 + 60_000)
            wiring.onSearchPick(
                "beta", b, LaunchOrigin.OWNER, t0 + index,
            )
        }
        launch(wiring, a, t0 + 390_000)
        assertFalse(prepare(wiring, t0 + 400_000).isEmpty)
        wiring.applyFlags(
            GraphFlags(false, true, false), t0 + 410_000,
        )
        assertTrue(wiring.snapshot.isEmpty)
        wiring.applyFlags(GraphFlags(true, true, false), t0 + 420_000)
        launch(wiring, a, t0 + 430_000)
        assertFalse(prepare(wiring, t0 + 440_000).isEmpty)
        wiring.forget(b, t0 + 450_000)
        assertTrue(wiring.snapshot.isEmpty)
    }

    @Test
    fun unknownStartBeforeLoadEndsSessionAcrossBootstrap() {
        // A-2: automation start before first sync; the
        // bootstrap tail must not link across it.
        val log = listOf(
            launchRow(a, t0),
            launchRow(c, t0 + 60_000),
            launchRow(a, t0 + 120_000),
            launchRow(c, t0 + 180_000),
        )
        val wiring = wiring(log = log)
        wiring.onUnknownStart()
        wiring.applyFlags(
            GraphFlags(true, false, true), t0 + 240_000,
        )
        val evidenceBefore = wiring.surfaceFollow(
            a, 0L, mapOf("com.example.gamma" to c), t0 + 240_000,
        )!!.evidenceByPackage.getValue("com.example.gamma")
        launch(wiring, c, t0 + 300_000)
        val evidenceAfter = wiring.surfaceFollow(
            a, 0L, mapOf("com.example.gamma" to c), t0 + 300_000,
        )!!.evidenceByPackage.getValue("com.example.gamma")
        assertTrue(evidenceAfter <= evidenceBefore + 1e-9)
    }

    @Test
    fun clearAllDeletesKeyAndRebuildsFreshStore() {
        // A-4 Reset.
        val files = FakeFiles()
        val key = FakeKey()
        val wiring = wiring(files, key)
        wiring.applyFlags(GraphFlags(true, true, false), t0)
        repeat(3) {
            wiring.onSearchPick(
                "beta", b, LaunchOrigin.OWNER, t0 + it,
            )
        }
        wiring.flush(t0 + 60_000)
        assertTrue(files.query != null)
        var result: ClearResult? = null
        wiring.clearAll(t0 + 120_000) { result = it }
        assertTrue(result!!.keyCleared)
        assertTrue(key.deleted)
        assertNull(files.graph)
        // Fresh store under fresh key: old affinity gone,
        // new picks learn.
        assertTrue(
            prepare(wiring, t0 + 130_000)
                .queryAffinities("bet").isEmpty(),
        )
        repeat(3) {
            wiring.onSearchPick(
                "beta", b, LaunchOrigin.OWNER, t0 + 140_000 + it,
            )
        }
        assertTrue(
            (prepare(wiring, t0 + 150_000)
                .queryAffinities("bet")[b] ?: 0.0) > 0.0,
        )
        // Graph does not bootstrap-resurrect after Reset.
        wiring.flush(t0 + 160_000)
        assertNull(files.graph)
    }

    @Test
    fun surfaceFollowQueuedSyncDecidesInsideExecutor() {
        // B1 cold start: sync enqueues applyFlags, then
        // surfaceFollow must see surfaces on, not stale OFF.
        val queue = mutableListOf<Runnable>()
        val queued = Executor { queue += it }
        val wiring = wiring(executor = queued)
        wiring.applyFlags(GraphFlags(false, false, true), t0)
        var follow: SurfaceGraphFollow? = null
        val caller = Thread {
            follow = wiring.surfaceFollow(
                a, 0L, mapOf("com.example.beta" to b), t0,
            )
        }
        caller.start()
        // Drain until the follow task has run.
        val deadline = System.currentTimeMillis() + 5_000
        while (caller.isAlive &&
            System.currentTimeMillis() < deadline
        ) {
            val tasks = queue.toList()
            queue.clear()
            tasks.forEach { it.run() }
            Thread.sleep(5)
        }
        caller.join(1_000)
        assertFalse(caller.isAlive)
        assertTrue(follow != null)
        assertEquals(
            0.0,
            follow!!.signalByPackage.getValue("com.example.beta"),
            0.0,
        )
    }

    @Test
    fun surfaceFollowTimeoutReturnsTotalZeros() {
        // B1/GS-2: no silent fallback to today's signal.
        val never = Executor { }
        val wiring = wiring(executor = never, surfaceWaitMs = 50)
        val follow = wiring.surfaceFollow(
            a, 0L,
            mapOf(
                "com.example.beta" to b,
                "com.example.gamma" to c,
            ),
            t0,
        )!!
        assertEquals(2, follow.signalByPackage.size)
        assertTrue(follow.signalByPackage.values.all { it == 0.0 })
        assertTrue(follow.evidenceByPackage.values.all { it == 0.0 })
    }

    @Test
    fun privacyByteScanFilesAndBackupFates() {
        // A-8 test 9 seam: no query text or key material
        // in files/logs; query/key/tmp never in HISTORY.
        val files = FakeFiles()
        val logs = mutableListOf<String>()
        val wiring = wiring(files, logs = logs)
        wiring.applyFlags(GraphFlags(true, true, false), t0)
        repeat(3) { index ->
            launch(wiring, a, t0 + index * 120_000)
            launch(wiring, b, t0 + index * 120_000 + 60_000)
            wiring.onSearchPick(
                "secretquery", b, LaunchOrigin.OWNER, t0 + index,
            )
        }
        wiring.flush(t0 + 400_000)
        val keyHex = (1..32).joinToString("") {
            "%02x".format(it)
        }
        for (text in listOf(files.graph!!, files.query!!) + logs) {
            assertFalse(text.contains("secretquery"))
            assertFalse(text.contains("\"sec\""))
            assertFalse(text.lowercase().contains(keyHex))
        }
        assertTrue(
            DikcizBackupV3.HISTORY_FILES
                .contains("app-graph-v1.json"),
        )
        for (name in DikcizBackupV3.HISTORY_FILES) {
            assertFalse(name.contains("query-prior"))
        }
    }

    @Test
    fun originClassifierAndSuppression() {
        // A-2 pure seam.
        DikcizAutomationUiSuppression.resetForTests()
        assertEquals(
            LaunchOrigin.OWNER,
            DikcizLaunchOriginClassifier.launchOrigin(null, false),
        )
        assertEquals(
            LaunchOrigin.AUTOMATION,
            DikcizLaunchOriginClassifier.launchOrigin(null, true),
        )
        assertEquals(
            LaunchOrigin.OWNER,
            DikcizLaunchOriginClassifier.launchOrigin(
                DikcizActorKind.OwnerUi, false,
            ),
        )
        assertEquals(
            LaunchOrigin.AUTOMATION,
            DikcizLaunchOriginClassifier.launchOrigin(
                DikcizActorKind.ScopedToken, false,
            ),
        )
        assertEquals(
            LaunchOrigin.AUTOMATION,
            DikcizLaunchOriginClassifier.searchPickOrigin(
                null, false, automationTypedQuery = true,
            ),
        )
        DikcizAutomationUiSuppression.armClick(1_000)
        assertTrue(
            DikcizAutomationUiSuppression.clickSuppressed(2_000),
        )
        assertFalse(
            DikcizAutomationUiSuppression.clickSuppressed(7_000),
        )
        DikcizAutomationUiSuppression.armTypedQuery()
        assertTrue(DikcizAutomationUiSuppression.typedQueryActive())
        DikcizAutomationUiSuppression.clearTypedQuery()
        assertFalse(DikcizAutomationUiSuppression.typedQueryActive())
        DikcizAutomationUiSuppression.resetForTests()
    }

    @Test
    fun restoreWindowQueuedTasksDoNotMutateRestoredFiles() {
        // R-4: tasks queued before a restore, running
        // during applyHistory with pre-restore off flags
        // / exclusions, must not delete or prune the
        // restored graph (or the device-local query
        // memory/key). Restore wins; the first
        // post-restore sync reconciles under the
        // restored config.
        val files = FakeFiles()
        val key = FakeKey()
        val wiring = wiring(files, key)
        wiring.applyFlags(GraphFlags(true, true, false), t0)
        launch(wiring, a, t0)
        launch(wiring, b, t0 + 60_000)
        wiring.onSearchPick(
            "beta", b, LaunchOrigin.OWNER, t0,
        )
        wiring.flush(t0 + 120_000)
        val queryBefore = files.query
        assertTrue(queryBefore != null)

        wiring.onStoresReplacing()
        val restored = seededGraphText()
        files.graph = restored
        // Pre-restore off flags delete nothing now.
        wiring.applyFlags(GraphFlags.OFF, t0 + 180_000)
        assertEquals(restored, files.graph)
        assertEquals(queryBefore, files.query)
        assertFalse(key.deleted)
        // Pre-restore exclusions prune nothing now.
        wiring.reconcileExclusions(
            blockedKeys = setOf("com.example.hidden"),
            demotedOrArchived = setOf("com.example.beta"),
            nowMs = t0 + 190_000,
        )
        assertEquals(restored, files.graph)
        assertEquals(queryBefore, files.query)
        // Forget / clear-picks / Reset mutate nothing.
        wiring.forget(b, t0 + 200_000)
        wiring.clearPicks(b, t0 + 210_000)
        assertEquals(restored, files.graph)
        assertEquals(queryBefore, files.query)
        var result: ClearResult? = null
        wiring.clearAll(t0 + 220_000) { result = it }
        assertEquals(
            ClearResult(false, false, false), result,
        )
        assertEquals(restored, files.graph)
        assertEquals(queryBefore, files.query)
        assertFalse(key.deleted)

        // Post-restore sync under restored off switches:
        // deletion-pending reconciles and deletes.
        wiring.onStoresReplaced()
        wiring.applyFlags(GraphFlags.OFF, t0 + 240_000)
        assertNull(files.graph)
        assertNull(files.query)
        assertTrue(key.deleted)

        // File-prune paths: store not loaded (Safe Mode)
        // with switches on would prune the files
        // directly outside the restore window.
        val files2 = FakeFiles()
        files2.graph = seededGraphText()
        files2.query = seededQueryText()
        val wiring2 = wiring(files2)
        wiring2.applyFlags(
            GraphFlags(true, true, false), t0 + 400_000,
        )
        wiring2.setEnabled(false)
        val graph2 = files2.graph
        val query2 = files2.query
        wiring2.onStoresReplacing()
        wiring2.reconcileExclusions(
            blockedKeys = setOf("com.example.hidden"),
            demotedOrArchived = setOf("com.example.beta"),
            nowMs = t0 + 460_000,
        )
        wiring2.forget(b, t0 + 470_000)
        wiring2.clearPicks(b, t0 + 480_000)
        assertEquals(graph2, files2.graph)
        assertEquals(query2, files2.query)
    }


    @Test
    fun resetPendingZeroFollowAndLaterDeletion() {
        val files = FakeFiles()
        val key = FakeKey()
        val queue = mutableListOf<Runnable>()
        val wiring = wiring(
            files, key, executor = Executor { queue += it },
        )
        fun drain() {
            while (queue.isNotEmpty()) {
                queue.removeAt(0).run()
            }
        }
        wiring.applyFlags(GraphFlags(true, true, true), t0)
        drain()
        launch(wiring, a, t0)
        launch(wiring, b, t0 + 60_000)
        wiring.onSearchPick(
            "beta", b, LaunchOrigin.OWNER, t0,
        )
        wiring.flush(t0 + 120_000)
        drain()
        assertTrue(files.graph != null)
        assertTrue(files.query != null)
        // Clear requested; graph thread has not run it.
        var result: ClearResult? = null
        wiring.clearAll(t0 + 180_000) { result = it }
        assertTrue(wiring.snapshot.graphByKey.isEmpty())
        val follow = wiring.surfaceFollow(
            a, 0L, mapOf("com.example.beta" to b),
            t0 + 180_000,
        )!!
        assertEquals(
            0.0,
            follow.evidenceByPackage
                .getValue("com.example.beta"),
            0.0,
        )
        // Switch sync during pending must not reload old.
        wiring.applyFlags(GraphFlags(true, true, true), t0)
        drain()
        assertEquals(ClearResult(true, true, true), result)
        assertNull(files.graph)
        assertNull(files.query)
        assertTrue(key.deleted)
        // Background flush does not resurrect; search
        // has no link and no pick.
        wiring.flush(t0 + 240_000)
        drain()
        assertNull(files.graph)
        var snapshot = SearchPriorSnapshot.EMPTY
        wiring.prepareSearch(t0 + 240_000) { snapshot = it }
        drain()
        assertTrue(snapshot.graphByKey.isEmpty())
        assertTrue(
            snapshot.queryAffinities("bet").isEmpty(),
        )
    }

    @Test
    fun restoreAnnouncementsInvalidateP3aMemories() {
        val wiring = wiring()
        LearnedReset.clearAll(createTempDir("restore-epoch"))
        val epochBefore = DikcizLearnedEpoch.current()
        DikcizSurfaceStateHolder.adoptInMemory(
            DikcizSurfaceStateStore.State(savedAtMs = 1L),
        )
        DikcizDockRowState.publishDisplayed(
            DikcizDockMode.Predictive,
            listOf("com.example.old/.Main"),
            epochBefore,
        )
        wiring.onStoresReplacing()
        assertTrue(
            DikcizLearnedEpoch.current() > epochBefore,
        )
        assertNull(DikcizSurfaceStateHolder.adoptedState())
        assertTrue(DikcizDockRowState.displayedKeys.isEmpty())
        val epochMiddle = DikcizLearnedEpoch.current()
        wiring.onStoresReplaced()
        assertTrue(
            DikcizLearnedEpoch.current() > epochMiddle,
        )
    }

    @Test
    fun randomOrdersResetRestoreUpdateStartSwitching() {
        val files = FakeFiles()
        val key = FakeKey()
        val wiring = wiring(files, key)
        val random = kotlin.random.Random(97001)
        var now = t0
        wiring.applyFlags(GraphFlags(true, true, true), now)
        repeat(1_000) {
            now += 1_000
            when (random.nextInt(6)) {
                0 -> {
                    var result: ClearResult? = null
                    wiring.clearAll(now) { result = it }
                    assertTrue(result!!.graphCleared)
                    assertTrue(
                        prepare(wiring, now)
                            .queryAffinities("bet")
                            .isEmpty(),
                    )
                }
                1 -> {
                    wiring.onStoresReplacing()
                    wiring.onStoresReplaced()
                    wiring.applyFlags(
                        GraphFlags(true, true, true), now,
                    )
                }
                2 -> wiring.surfaceFollow(
                    a, 0L,
                    mapOf("com.example.beta" to b), now,
                )
                3 -> {
                    launch(
                        wiring,
                        if (random.nextBoolean()) a else b,
                        now,
                    )
                    wiring.onSearchPick(
                        "beta", b, LaunchOrigin.OWNER, now,
                    )
                }
                4 -> wiring.applyFlags(
                    GraphFlags(
                        random.nextBoolean(),
                        random.nextBoolean(),
                        random.nextBoolean(),
                    ),
                    now,
                )
                else -> wiring.flush(now)
            }
        }
        wiring.applyFlags(GraphFlags(true, true, true), now)
        var result: ClearResult? = null
        wiring.clearAll(now + 1_000) { result = it }
        assertEquals(ClearResult(true, true, true), result)
        wiring.flush(now + 2_000)
        assertNull(files.graph)
        assertNull(files.query)
        assertTrue(
            prepare(wiring, now + 2_000)
                .queryAffinities("bet").isEmpty(),
        )
    }

    @Test
    fun drawerPriorPolicyPartialOffAndFreeze() {
        // R-2: either switch on -> off clears the drawer
        // copy; both-off and on->on do not need the
        // transition rule. Late snapshot built under
        // both-on is dropped if either went off, kept
        // only while both built-under switches stay on.
        assertTrue(
            DikcizDrawerPriorPolicy.clearOnSync(
                true, true, false, true,
            ),
        )
        assertTrue(
            DikcizDrawerPriorPolicy.clearOnSync(
                true, true, true, false,
            ),
        )
        assertFalse(
            DikcizDrawerPriorPolicy.clearOnSync(
                true, true, true, true,
            ),
        )
        assertFalse(
            DikcizDrawerPriorPolicy.clearOnSync(
                false, true, true, true,
            ),
        )
        assertFalse(
            DikcizDrawerPriorPolicy.acceptPrepared(
                true, true, false, true,
            ),
        )
        assertFalse(
            DikcizDrawerPriorPolicy.acceptPrepared(
                true, true, true, false,
            ),
        )
        assertTrue(
            DikcizDrawerPriorPolicy.acceptPrepared(
                true, true, true, true,
            ),
        )
        assertTrue(
            DikcizDrawerPriorPolicy.acceptPrepared(
                false, true, false, true,
            ),
        )
        assertFalse(
            DikcizDrawerPriorPolicy.acceptPrepared(
                false, true, true, false,
            ),
        )
        // R-3: owner pick learns only outside a freeze;
        // automation never learns.
        assertTrue(
            DikcizDrawerPriorPolicy.shouldLearnPick(
                LaunchOrigin.OWNER, frozen = false,
            ),
        )
        assertFalse(
            DikcizDrawerPriorPolicy.shouldLearnPick(
                LaunchOrigin.OWNER, frozen = true,
            ),
        )
        assertFalse(
            DikcizDrawerPriorPolicy.shouldLearnPick(
                LaunchOrigin.AUTOMATION, frozen = false,
            ),
        )
    }

    @Test
    fun sessionHooksNotifyRegisteredWiring() {
        val files = FakeFiles()
        files.graph = seededGraphText()
        val wiring = wiring(files)
        DikcizGraphSessionHooks.register(wiring)
        wiring.applyFlags(GraphFlags(true, false, false), t0)
        DikcizGraphSessionHooks.notifyStoresReplacing()
        val restored = seededGraphText()
        files.graph = restored
        DikcizGraphSessionHooks.notifyStoresReplaced()
        wiring.flush(t0 + 60_000)
        assertEquals(restored, files.graph)
        DikcizGraphSessionHooks.notifyUnknownStart()
    }

    @Test
    fun appInfoBetweenOwnerStartsFormsNoLink() {
        // R2-1/R3-1 / A-2 seam: the production decision
        // every DikcizAppActionRunner caller traverses
        // (typed action, TYPE_APP_ACTION, UI), with its
        // default notify into the registered wiring —
        // not a direct hooks-registry call. Notify fires
        // on accepted start, before awaitOutcome, so it
        // covers every outcome an accepted AppInfo/
        // Uninstall start can report — including the
        // pass-throughs the old outcome-keyed hook
        // missed (launch_unverified, launch_not_observed,
        // device_locked). An AppInfo start between owner
        // A and owner C must form no A->C link; a
        // rejected AppInfo (start throws, nothing
        // started) must not end the session either, so
        // the control link does form.
        var notified = 0
        for (outcome in listOf(
            DikcizAppActionOutcome.APP_INFO_OPENED,
            DikcizAppActionOutcome.APP_INFO_REQUESTED,
            DikcizAppActionOutcome.UNINSTALL_REQUESTED,
            // R3-1 pass-through outcomes: accepted start,
            // observation unverified / not observed /
            // device locked.
            DikcizActivityLaunches.UNVERIFIED,
            DikcizActivityLaunches.NOT_OBSERVED,
            DikcizActivityLaunches.LOCKED,
        )) {
            val order = mutableListOf<String>()
            val accepted = DikcizAppActionSession
                .notifyOnAcceptedStart(
                    start = {
                        order += "start"
                        outcome
                    },
                    notify = {
                        order += "notify"
                        notified += 1
                    },
                )
            // Notify already fired when the seam returns;
            // production calls awaitOutcome only after
            // this point, so no outcome awaitOutcome can
            // return is reported before the session ends.
            assertEquals(listOf("start", "notify"), order)
            order += "await:$accepted"
            assertEquals(
                listOf("start", "notify", "await:$outcome"),
                order,
            )
        }
        assertEquals(6, notified)
        // Rejected start: throws out of the seam,
        // notifies nothing (ANDROID_REJECTED /
        // TARGET_UNAVAILABLE in production;
        // UNINSTALL_NOT_PERMITTED never reaches a start).
        try {
            DikcizAppActionSession.notifyOnAcceptedStart(
                start = {
                    throw IllegalStateException("rejected")
                },
                notify = { notified += 1 },
            )
            fail("rejected start must propagate")
        } catch (rejected: IllegalStateException) {
            // Expected: session survives a rejected start.
            assertEquals("rejected", rejected.message)
        }
        assertEquals(6, notified)

        val wiring = wiring()
        DikcizGraphSessionHooks.register(wiring)
        wiring.applyFlags(
            GraphFlags(true, false, true), t0,
        )
        repeat(3) { index ->
            launch(wiring, a, t0 + index * 120_000)
            launch(wiring, c, t0 + index * 120_000 + 60_000)
        }
        fun gammaEvidence(atMs: Long): Double =
            wiring.surfaceFollow(
                a, 0L,
                mapOf("com.example.gamma" to c),
                atMs,
            )!!.evidenceByPackage
                .getValue("com.example.gamma")
        val evidenceBefore = gammaEvidence(t0 + 400_000)
        assertTrue(evidenceBefore > 0.0)
        launch(wiring, a, t0 + 500_000)
        // Accepted AppInfo start, default notify; the
        // outcome awaitOutcome later returns (opened,
        // requested, or a pass-through above) is
        // irrelevant — the session already ended.
        DikcizAppActionSession.notifyOnAcceptedStart { }
        launch(wiring, c, t0 + 560_000)
        val evidenceAfterAppInfo = gammaEvidence(t0 + 560_000)
        assertTrue(
            "evidence $evidenceBefore -> " +
                "$evidenceAfterAppInfo across AppInfo",
            evidenceAfterAppInfo <= evidenceBefore + 1e-9,
        )
        // Control: rejected AppInfo starts nothing, the
        // session survives, and A->C evidence grows.
        launch(wiring, a, t0 + 640_000)
        try {
            DikcizAppActionSession.notifyOnAcceptedStart {
                throw IllegalStateException("rejected")
            }
            fail("rejected start must propagate")
        } catch (rejected: IllegalStateException) {
            // Expected: session survives a rejected start.
            assertEquals("rejected", rejected.message)
        }
        launch(wiring, c, t0 + 700_000)
        assertTrue(
            gammaEvidence(t0 + 700_000) >
                evidenceAfterAppInfo,
        )
    }

    @Test
    fun appActionSessionHookIsCentralInRunner() {
        // R2-1/R3-1 source pins (no Robolectric in this
        // suite): the hook lives in the runner every
        // caller funnels through, on accepted start
        // before awaitOutcome, with no outcome-keyed
        // post-hoc check left; the typed-action
        // duplicate is gone; both work-profile starts
        // notify on success (5 notify sites in
        // AppMenuHost: shortcut + work AppInfo +
        // work uninstall + notifications + store).
        fun source(name: String): String {
            val candidates = listOf(
                "app/src/dikciz/kotlin/org/fossify/home/" +
                    "dikciz/$name",
                "src/dikciz/kotlin/org/fossify/home/" +
                    "dikciz/$name",
                "../app/src/dikciz/kotlin/org/fossify/" +
                    "home/dikciz/$name",
            ).map(::File)
            return candidates.firstOrNull { it.isFile }
                ?.readText()
                ?: error("source not found: $name")
        }
        val appActions = source("DikcizAppActions.kt")
        // Accepted-start seam wraps the Android start,
        // and awaitOutcome runs only after it returns:
        // notify-before-await, outcome-independent.
        val seam =
            appActions.indexOf(".notifyOnAcceptedStart {")
        val androidStart =
            appActions.indexOf("DikcizActivityLaunches.start(")
        val await = appActions.indexOf("launch.awaitOutcome()")
        assertTrue(seam in 0 until androidStart)
        assertTrue(androidStart < await)
        // No outcome-keyed hook remains to drift from
        // the pass-through outcomes again.
        assertFalse(appActions.contains("notifyIfSessionEnding"))
        assertFalse(
            appActions.contains("SESSION_ENDING_OUTCOMES"),
        )
        // startAndroidActivity is AppInfo/Uninstall
        // only: definition + exactly its two callers,
        // so the unconditional accepted-start notify
        // cannot fire for Launch/AddShortcut/ForceStop.
        assertEquals(
            2,
            appActions
                .split("startAndroidActivity(intent)")
                .size - 1,
        )
        assertEquals(
            1,
            appActions
                .split("fun startAndroidActivity").size - 1,
        )
        assertFalse(
            source("DikcizAutomationRuntime.kt")
                .contains("APP_INFO_OPENED"),
        )
        assertEquals(
            5,
            source("AppMenuHost.kt")
                .split("notifyUnknownStart()").size - 1,
        )
    }

    @Test
    fun resetMarkerSurvivesProcessDeath() {
        val files = FakeFiles()
        val key = FakeKey()
        val queue = mutableListOf<Runnable>()
        val wiring = wiring(
            files, key, executor = Executor { queue += it },
        )
        fun drain() {
            while (queue.isNotEmpty()) queue.removeAt(0).run()
        }
        wiring.applyFlags(GraphFlags(true, true, true), t0)
        drain()
        launch(wiring, a, t0)
        launch(wiring, b, t0 + 60_000)
        wiring.flush(t0 + 120_000)
        drain()
        assertTrue(files.graph != null)
        // Clear requested, thread hung, process dies:
        // queue (the clear task) is simply dropped.
        wiring.clearAll(t0 + 180_000) {}
        assertTrue(files.marker)
        assertTrue(files.graph != null)
        // New process: second wiring, same files. First
        // sync deletes before any load; no resurrection.
        val wiring2 = wiring(files, key)
        wiring2.applyFlags(GraphFlags(true, true, true), t0)
        assertNull(files.graph)
        assertFalse(files.marker)
        assertTrue(key.deleted)
        var snapshot = SearchPriorSnapshot.EMPTY
        wiring2.prepareSearch(t0) { snapshot = it }
        assertTrue(snapshot.graphByKey.isEmpty())
    }

    @Test
    fun resetDuringRestoreRefusesWhole() {
        val dir = createTempDir("reset-during-restore")
        try {
            LearnedReset.storePaths.forEach { path ->
                val file = File(dir, path)
                file.parentFile?.mkdirs()
                file.writeText("restored")
            }
            LearnedReset.onStoresReplacing()
            try {
                var graphCalled = false
                val result = LearnedReset.reset(dir) {
                    graphCalled = true
                    ClearResult(true, true, true)
                }
                assertFalse(graphCalled)
                assertFalse(result.complete)
                LearnedReset.storePaths.forEach {
                    assertEquals(
                        "restored", File(dir, it).readText(),
                    )
                }
            } finally {
                LearnedReset.onStoresReplaced()
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    // PL-0.6 (F3e): a clear queued before a restore that
    // has already finished must not delete restored
    // stores, and its marker is dropped.
    @Test
    fun queuedClearSupersededByFinishedRestore() {
        val files = FakeFiles()
        files.graph = "restored-graph"
        files.query = "restored-query"
        val queue = mutableListOf<Runnable>()
        val wiring = wiring(files = files, executor = Executor { queue += it })
        var result: ClearResult? = null
        wiring.clearAll(t0) { result = it }
        assertTrue(files.marker)
        wiring.onStoresReplacing()
        // Restore writes its stores, then announces done.
        files.graph = "restored-graph"
        files.query = "restored-query"
        wiring.onStoresReplaced()
        // Run everything queued (restore RAM drop, then clear).
        while (queue.isNotEmpty()) queue.removeAt(0).run()
        assertEquals(ClearResult(false, false, false), result)
        assertEquals("restored-graph", files.graph)
        assertEquals("restored-query", files.query)
        assertFalse(files.marker)
    }

    // PL-0.6: epoch clear during restore deletes nothing.
    @Test
    fun epochClearDuringRestoreDeletesNothing() {
        val dir = createTempDir("epoch-clear-restore")
        try {
            LearnedReset.storePaths.forEach { path ->
                val file = File(dir, path)
                file.parentFile?.mkdirs()
                file.writeText("restored")
            }
            LearnedReset.onStoresReplacing()
            try {
                assertEquals(
                    listOf("restore in progress"),
                    LearnedReset.clearAll(dir),
                )
                LearnedReset.storePaths.forEach {
                    assertEquals("restored", File(dir, it).readText())
                }
            } finally {
                LearnedReset.onStoresReplaced()
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    // PL-0.6: a second reset while one is claimed refuses.
    @Test
    fun secondResetWhileClaimedRefuses() {
        val dir = createTempDir("second-reset")
        try {
            var inner: LearnedReset.Result? = null
            val outer = LearnedReset.reset(dir) {
                inner = LearnedReset.reset(dir) {
                    ClearResult(true, true, true)
                }
                ClearResult(true, true, true)
            }
            assertTrue(outer.complete)
            assertEquals(
                listOf("reset in progress"), inner?.failedPaths,
            )
            assertFalse(inner?.complete ?: true)
        } finally {
            dir.deleteRecursively()
        }
    }

    // PL-0.6 review S1: a reset claimed before a restore
    // that starts AND finishes during its graph wait must
    // not delete restored epoch stores. The flag alone
    // reads false again by then; generation decides.
    @Test
    fun resetSupersededByFinishedRestoreKeepsEpochStores() {
        val dir = createTempDir("reset-finished-restore")
        try {
            LearnedReset.storePaths.forEach { path ->
                val file = File(dir, path)
                file.parentFile?.mkdirs()
                file.writeText("restored")
            }
            val result = LearnedReset.reset(dir) {
                LearnedReset.onStoresReplacing()
                LearnedReset.onStoresReplaced()
                ClearResult(false, false, false)
            }
            assertFalse(result.complete)
            assertEquals(
                listOf("restore in progress"),
                result.failedPaths,
            )
            LearnedReset.storePaths.forEach {
                assertEquals("restored", File(dir, it).readText())
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    // PL-0.6 review S1: epoch clear carrying a stale
    // generation after a finished restore deletes nothing.
    @Test
    fun epochClearWithStaleGenerationDeletesNothing() {
        val dir = createTempDir("epoch-stale-generation")
        try {
            LearnedReset.storePaths.forEach { path ->
                val file = File(dir, path)
                file.parentFile?.mkdirs()
                file.writeText("restored")
            }
            val stale = LearnedReset.restoreGeneration
            LearnedReset.onStoresReplacing()
            LearnedReset.onStoresReplaced()
            assertEquals(
                listOf("restore in progress"),
                LearnedReset.clearAll(dir, stale),
            )
            LearnedReset.storePaths.forEach {
                assertEquals("restored", File(dir, it).readText())
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    // PL-0.6 review S1: a superseded clear must not drop
    // the marker a newer clear (queued after the restore)
    // wrote for itself.
    @Test
    fun supersededClearKeepsNewerClearMarker() {
        val files = FakeFiles()
        files.graph = "restored-graph"
        files.query = "restored-query"
        val queue = mutableListOf<Runnable>()
        val wiring = wiring(
            files = files, executor = Executor { queue += it },
        )
        var first: ClearResult? = null
        var second: ClearResult? = null
        wiring.clearAll(t0) { first = it }
        wiring.onStoresReplacing()
        files.graph = "restored-graph"
        files.query = "restored-query"
        wiring.onStoresReplaced()
        // Newer reset after the restore: writes the marker
        // again for itself. Its task is queued last.
        wiring.clearAll(t0 + 1_000) { second = it }
        assertTrue(files.marker)
        // Run only the first clear task (queue order:
        // first clear, replaced RAM drop, second clear —
        // run until first reports, then stop).
        while (first == null && queue.isNotEmpty()) {
            queue.removeAt(0).run()
        }
        assertEquals(ClearResult(false, false, false), first)
        assertTrue(
            "newer clear marker must survive",
            files.marker,
        )
        assertEquals("restored-graph", files.graph)
        while (queue.isNotEmpty()) queue.removeAt(0).run()
        assertEquals(ClearResult(true, true, true), second)
        assertNull(files.graph)
        assertFalse(files.marker)
    }

    // PL-0.6 review S1: apply-then-rollback — the first
    // restore's queued replaced task must not clear the
    // replacing flag while the second restore is running.
    @Test
    fun staleReplacedTaskKeepsSecondRestoreWindow() {
        val files = FakeFiles()
        files.graph = "restored-graph"
        files.query = "restored-query"
        val queue = mutableListOf<Runnable>()
        val wiring = wiring(
            files = files, executor = Executor { queue += it },
        )
        wiring.onStoresReplacing()
        wiring.onStoresReplaced()
        // Rollback restore starts before the queued
        // replaced task runs.
        wiring.onStoresReplacing()
        while (queue.isNotEmpty()) queue.removeAt(0).run()
        // Still inside the second restore: a clear queued
        // now is superseded by its task, marker dropped,
        // restored stores intact.
        var result: ClearResult? = null
        wiring.clearAll(t0) { result = it }
        while (queue.isNotEmpty()) queue.removeAt(0).run()
        assertEquals(ClearResult(false, false, false), result)
        assertFalse(files.marker)
        assertEquals("restored-graph", files.graph)
        wiring.onStoresReplaced()
        while (queue.isNotEmpty()) queue.removeAt(0).run()
    }
}
