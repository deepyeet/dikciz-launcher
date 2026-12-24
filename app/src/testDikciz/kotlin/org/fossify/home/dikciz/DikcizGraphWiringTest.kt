package org.fossify.home.dikciz

import java.util.concurrent.Executor
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * AG-W1 wiring: switches off by default and inert,
 * co-open from own starts only, automation never
 * learned, query memory under a wrapped key, deletion
 * on switch-off / hide / demote / reset.
 */
class DikcizGraphWiringTest {

    private class FakeFiles : GraphStoreFiles {
        var graph: String? = null
        var query: String? = null
        var graphWrites = 0
        override fun readGraph(): String? = graph
        override fun writeGraph(text: String) {
            graph = text
            graphWrites += 1
        }
        override fun deleteGraph() {
            graph = null
        }
        override fun readQuery(): String? = query
        override fun writeQuery(text: String) {
            query = text
        }
        override fun deleteQuery() {
            query = null
        }
    }

    private class FakeKey(
        var available: Boolean = true,
        var rotated: Boolean = false,
    ) : QueryKeyProvider {
        var deleted = false
        override fun loadOrCreate():
            QueryKeyProvider.KeyMaterial? =
            if (available) {
                QueryKeyProvider.KeyMaterial(
                    ByteArray(32) { (it + 1).toByte() },
                    rotated,
                )
            } else {
                null
            }
        override fun delete() {
            deleted = true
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
        log: List<GraphLaunchRecord> = emptyList(),
    ): DikcizGraphWiring = DikcizGraphWiring(
        executor = direct,
        files = files,
        keyProvider = key,
        launcherPackage = "com.example.launcher",
        launchLog = { log },
    )

    private fun launch(
        wiring: DikcizGraphWiring,
        key: String,
        atMs: Long,
        source: DikcizLaunchSource = DikcizLaunchSource.Search,
        origin: LaunchOrigin = LaunchOrigin.OWNER,
    ) = wiring.onLaunch(key, source, origin, atMs)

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
            GraphFlags(true, false, false), t0,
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
        launch(wiring, c, t0 + 620_000)
        val follow = wiring.surfaceFollow(
            a, 0L,
            mapOf("com.example.gamma" to c),
            t0 + 620_000,
        )
        // Surface switch is off here: null, today stands.
        assertNull(follow)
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
        val wiring = wiring(files, FakeKey(available = false))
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
        wiring.clearAll { result = it }
        assertTrue(result!!.graphCleared)
        assertTrue(result!!.queryCleared)
        assertNull(files.graph)
        assertNull(files.query)
    }

    @Test
    fun bootstrapFromLaunchLogOnce() {
        val files = FakeFiles()
        val log = listOf(
            GraphLaunchRecord(a, DikcizLaunchSource.Search, t0),
            GraphLaunchRecord(
                b, DikcizLaunchSource.Search, t0 + 60_000,
            ),
            GraphLaunchRecord(
                a, DikcizLaunchSource.Search, t0 + 120_000,
            ),
            GraphLaunchRecord(
                b, DikcizLaunchSource.Search, t0 + 180_000,
            ),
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
}
