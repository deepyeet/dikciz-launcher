package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.Before

/**
 * T3 frecency model, codec, grants (G1) and result filtering.
 * Pure-logic only.
 */
class DikcizT3Test {
    @Before
    fun installEmptyPolicy() {
        // Policy fails closed unattached; production attaches in
        // Application.onCreate, tests install the empty document.
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
    }

    private val now = 200L * DikcizFrecencyScoring.DAY_MILLISECONDS

    private fun breakdown(
        label: String,
        packageName: String,
        signals: DikcizAppSignals? = null,
        configuration: DikcizFrecencyConfiguration = DikcizFrecencyConfiguration(),
    ) = DikcizFrecencyScoring.breakdown(
        label, packageName, "$packageName/.Main", signals, configuration, now,
    )

    private fun signals(
        packageName: String,
        launchesToday: Int = 0,
        launchesDaysAgo: Map<Long, Int> = emptyMap(),
        foregroundMinutes: Long = 0,
        lastUsedDaysAgo: Double? = null,
    ): DikcizAppSignals {
        val today = now / DikcizFrecencyScoring.DAY_MILLISECONDS
        val byDay = launchesDaysAgo.mapKeys { today - it.key }.toMutableMap()
        if (launchesToday > 0) byDay[today] = launchesToday
        return DikcizAppSignals(
            packageName = packageName,
            launchesByDay = byDay,
            foregroundMilliseconds = foregroundMinutes * 60_000,
            lastUsedMilliseconds = lastUsedDaysAgo?.let {
                now - (it * DikcizFrecencyScoring.DAY_MILLISECONDS).toLong()
            } ?: 0L,
        )
    }

    @Test
    fun scoringIsDeterministicAndHalfLifeDecays() {
        val fresh = breakdown("A", "com.a", signals("com.a", launchesToday = 10))
        val again = breakdown("A", "com.a", signals("com.a", launchesToday = 10))
        assertEquals(fresh.score, again.score, 0.0)
        // Same launch count one half-life (7d) ago decays to ~half.
        val old = breakdown(
            "A", "com.a", signals("com.a", launchesDaysAgo = mapOf(7L to 10)),
        )
        assertTrue(old.decayedLaunches < fresh.decayedLaunches)
        assertEquals(0.5, old.decayedLaunches / fresh.decayedLaunches, 0.05)
        assertEquals(0.5, DikcizFrecencyScoring.decay(7.0, 7.0), 1e-9)
        assertEquals(1.0, DikcizFrecencyScoring.decay(0.0, 7.0), 0.0)
        // Shorter half-life forgets faster.
        val fast = breakdown(
            "A", "com.a", signals("com.a", launchesDaysAgo = mapOf(7L to 10)),
            DikcizFrecencyConfiguration(halfLifeDays = 1.0),
        )
        assertTrue(fast.score < old.score)
        // Never used: recency zero, daysSince null.
        val unused = breakdown("B", "com.b")
        assertEquals(0.0, unused.recencyScore, 0.0)
        assertEquals(null, unused.daysSinceLastUsed)
        assertEquals(0.0, unused.score, 0.0)
    }

    @Test
    fun pinsFirstInConfigOrderThenScoreBoostAndFlags() {
        val configuration = DikcizFrecencyConfiguration(
            pins = listOf("com.pin2", "com.pin1/.Main"),
            boosts = mapOf("com.boosted" to 3.0, "com.zero" to 0.0),
            exclusions = listOf("com.excluded"),
            hidden = listOf("com.hidden"),
        )
        val ranked = DikcizFrecencyScoring.rank(listOf(
            breakdown("Popular", "com.popular",
                signals("com.popular", launchesToday = 50), configuration),
            breakdown("Pin1", "com.pin1", null, configuration),
            breakdown("Pin2", "com.pin2", null, configuration),
            breakdown("Boosted", "com.boosted",
                signals("com.boosted", launchesToday = 5), configuration),
            breakdown("Zero", "com.zero",
                signals("com.zero", launchesToday = 50), configuration),
            breakdown("Excluded", "com.excluded",
                signals("com.excluded", launchesToday = 50), configuration),
            breakdown("Hidden", "com.hidden",
                signals("com.hidden", launchesToday = 50), configuration),
        ))
        assertEquals("com.pin2", ranked[0].packageName)
        assertEquals("com.pin1", ranked[1].packageName)
        assertTrue(ranked[0].pinned && ranked[1].pinned)
        val zero = ranked.single { it.packageName == "com.zero" }
        assertEquals(0.0, zero.score, 0.0)
        assertTrue(ranked.single { it.packageName == "com.excluded" }.excluded)
        assertTrue(ranked.single { it.packageName == "com.hidden" }.hidden)
        val boosted = ranked.single { it.packageName == "com.boosted" }
        assertEquals(3.0, boosted.boost, 0.0)
        // Frequent-surface caller filter (dock): hidden/excluded removed.
        val dock = ranked.filter { !it.hidden && !it.excluded }
        assertFalse(dock.any { it.packageName in setOf("com.hidden", "com.excluded") })
    }

    @Test
    fun fuzzyScoreBeatsFrecencyTiesBreakByFrecency() {
        data class App(val label: String, val pkg: String)
        val apps = listOf(
            App("Camera", "com.camera"),
            App("Camcorder Pro", "com.camcorder"),
            App("Scam Shield", "com.scam"),
            App("Photos", "com.cam.photos"),
        )
        val scores = mapOf(
            "com.camera" to 1.0, "com.camcorder" to 100.0,
            "com.scam" to 100.0, "com.cam.photos" to 100.0,
        )
        val ranked = DikcizFrecencyScoring.rankSearchBy(
            apps, "cam",
            label = { it.label }, packageName = { it.pkg },
            component = { "${it.pkg}/.Main" }, score = { scores[it.pkg] ?: 0.0 },
        )
        // Prefix matches (Camera, Camcorder) before substring
        // (Scam), package match last; equal fuzzy scores break
        // by frecency.
        assertEquals(
            listOf("com.camcorder", "com.camera", "com.scam", "com.cam.photos"),
            ranked.map { it.pkg },
        )
        // Exact label beats a frequent prefix match.
        val exact = DikcizFrecencyScoring.rankSearchBy(
            listOf(App("Cam", "com.cam"), App("Camera", "com.camera")), "cam",
            label = { it.label }, packageName = { it.pkg },
            component = { "${it.pkg}/.Main" },
            score = { if (it.pkg == "com.camera") 100.0 else 0.0 },
        )
        assertEquals("com.cam", exact.first().pkg)
        assertTrue(
            DikcizFrecencyScoring.searchScore("cam", "Cam", "com.x") >
                DikcizFrecencyScoring.searchScore("cam", "Camera", "com.x"),
        )
        assertEquals(0, DikcizFrecencyScoring.searchScore("", "Cam", "com.x"))
    }

    @Test
    fun codecDefaultsStrictnessBoundsAndPatchMerge() {
        val defaults = DikcizFrecencyCodec.parse(JSONObject(), "test")
        assertEquals(7.0, defaults.halfLifeDays, 0.0)
        assertEquals(28, defaults.windowDays)
        assertTrue(defaults.hidden.isEmpty())

        fun rejects(document: JSONObject) {
            try {
                DikcizFrecencyCodec.parse(document, "test")
                fail("expected rejection: $document")
            } catch (expected: HomeConfigException) {
                // expected
            }
        }
        rejects(JSONObject().put("bogus", 1))
        rejects(JSONObject().put("version", 2))
        rejects(JSONObject().put("halfLifeDays", 0.1))
        rejects(JSONObject().put("halfLifeDays", 91))
        rejects(JSONObject().put("windowDays", 0))
        rejects(JSONObject().put("windowDays", 91))
        rejects(JSONObject().put("weights", JSONObject().put("frequency", 11)))
        rejects(JSONObject().put("weights", JSONObject().put("nope", 1)))
        rejects(JSONObject().put("boosts", JSONObject().put("com.a", 11)))
        rejects(JSONObject().put("boosts", JSONObject().put("not a package", 1)))
        rejects(JSONObject().put("hidden", JSONArray(listOf("com.a", "com.a"))))
        rejects(JSONObject().put("hidden", JSONArray(listOf("com..a"))))
        rejects(JSONObject().put("pins", JSONArray(listOf("com.a/"))))
        rejects(JSONObject().put("hidden", "com.a"))

        // Patch merges weights per key, replaces lists wholesale.
        val base = DikcizFrecencyConfiguration(
            weights = DikcizFrecencyWeights(frequency = 2.0, recency = 3.0),
            hidden = listOf("com.old"),
        )
        val patched = DikcizFrecencyCodec.applyPatch(
            base,
            JSONObject()
                .put("weights", JSONObject().put("recency", 0.5))
                .put("hidden", JSONArray(listOf("com.new"))),
            "patch",
        )
        assertEquals(2.0, patched.weights.frequency, 0.0)
        assertEquals(0.5, patched.weights.recency, 0.0)
        assertEquals(listOf("com.new"), patched.hidden)
        // Round trip through toJson/parse.
        val roundTrip = DikcizFrecencyCodec.parse(
            with(DikcizFrecencyCodec) { patched.toJson() }, "test",
        )
        assertEquals(patched, roundTrip)
    }

    private fun access(vararg permissions: String) = DikcizRemoteAccess(
        "0123456789abcdef", "test", permissions.toSet(),
    ) { true }

    private fun permits(
        access: DikcizRemoteAccess,
        type: String,
        request: JSONObject = JSONObject(),
    ) = DikcizRemotePolicy.permits(access, type, request)

    @Test
    fun existingBundlesGainNoFrecencyCapability() {
        for (bundle in listOf("apps.read", "apps.read.v2")) {
            val holder = access(bundle)
            assertTrue(permits(holder, "appCatalogue",
                JSONObject().put("sort", "label")))
            assertFalse(bundle, permits(holder, "appCatalogue",
                JSONObject().put("sort", "frecency")))
            assertFalse(bundle, permits(holder, "appCatalogue",
                JSONObject().put("includeHidden", true)))
            assertFalse(bundle, permits(holder, "frecencyExplain"))
            assertFalse(bundle, permits(holder, "usageAnalytics"))
            assertFalse(bundle, permits(holder, "frecencyGet"))
        }
        for (bundle in listOf("launcher.read", "launcher.read.v2")) {
            assertFalse(bundle, permits(access(bundle), "frecencyGet"))
        }
        for (bundle in listOf("launcher.edit", "launcher.edit.v2", "launcher.edit.v3")) {
            assertFalse(bundle, permits(access(bundle), "frecencyUpdate",
                JSONObject().put("patch", JSONObject())))
            assertFalse(bundle, permits(access(bundle), "frecencyGet"))
        }
        // Sort-specific explicit grant does not widen.
        val labelOnly = access("command.appCatalogue.sort.label")
        assertTrue(permits(labelOnly, "appCatalogue",
            JSONObject().put("sort", "label")))
        assertFalse(permits(labelOnly, "appCatalogue",
            JSONObject().put("sort", "frecency")))
        assertFalse(permits(labelOnly, "appCatalogue",
            JSONObject().put("sort", "label").put("includeHidden", true)))
        val frecencySort = access("command.appCatalogue.sort.frecency")
        assertTrue(permits(frecencySort, "appCatalogue",
            JSONObject().put("sort", "frecency")))
        assertFalse(permits(frecencySort, "appCatalogue",
            JSONObject().put("sort", "frecency").put("includeHidden", true)))
    }

    @Test
    fun newBundlesAndExplicitGrantsWork() {
        val appsV3 = access("apps.read.v3")
        assertTrue(permits(appsV3, "appCatalogue",
            JSONObject().put("sort", "frecency")))
        assertTrue(permits(appsV3, "appCatalogue",
            JSONObject().put("includeHidden", true)))
        assertTrue(permits(appsV3, "frecencyExplain"))
        assertTrue(permits(appsV3, "frecencyExplain",
            JSONObject().put("includeHidden", true)))
        assertTrue(permits(appsV3, "usageAnalytics",
            JSONObject().put("includeHidden", true)))
        assertFalse(permits(appsV3, "frecencyGet"))
        assertFalse(permits(appsV3, "frecencyUpdate",
            JSONObject().put("patch", JSONObject())))

        val readV3 = access("launcher.read.v3")
        assertTrue(permits(readV3, "frecencyGet"))
        assertFalse(permits(readV3, "frecencyUpdate",
            JSONObject().put("patch", JSONObject())))

        val editV4 = access("launcher.edit.v4")
        assertTrue(permits(editV4, "frecencyGet"))
        assertTrue(permits(editV4, "frecencyUpdate",
            JSONObject().put("patch", JSONObject())))

        // Explicit grants.
        assertTrue(permits(access("command.frecencyGet"), "frecencyGet"))
        assertTrue(permits(access("command.frecencyExplain"), "frecencyExplain"))
        assertFalse(permits(access("command.frecencyExplain"),
            "frecencyExplain", JSONObject().put("includeHidden", true)))
        val explainPlusHidden = access(
            "command.frecencyExplain", "command.frecencyGet",
        )
        assertTrue(permits(explainPlusHidden, "frecencyExplain",
            JSONObject().put("includeHidden", true)))
        // All-operations catalogue grant is hidden-authorized by design.
        assertTrue(permits(access("command.appCatalogue"), "appCatalogue",
            JSONObject().put("sort", "frecency").put("includeHidden", true)))
    }

    @Test
    fun maySeeHiddenFailsClosed() {
        assertFalse(DikcizActorPipeline.maySeeHidden(null))
        assertTrue(DikcizActorPipeline.maySeeHidden(
            DikcizActor.ownerUi("home")))
        assertFalse(DikcizActorPipeline.maySeeHidden(
            DikcizActor.htmlWidget("1H1V-x")))
        assertFalse(DikcizActorPipeline.maySeeHidden(
            DikcizActor.customApp("app")))
        assertFalse(DikcizActorPipeline.maySeeHidden(
            DikcizActor.script("s", setOf("commandDataRead.usage"))))
        assertTrue(DikcizActorPipeline.maySeeHidden(
            DikcizActor.script("s", setOf("commandFrecency"))))
        assertFalse(DikcizActorPipeline.maySeeHidden(
            DikcizActor.script("s", setOf("commandLauncher"))))
    }

    @Test
    fun registryCellsDenyWidgetsAndSplitScriptBuckets() {
        val widget = DikcizActor.htmlWidget("1H1V-x")
        val custom = DikcizActor.customApp("app")
        for (type in listOf(
            "frecencyGet", "frecencyUpdate", "frecencyExplain", "usageAnalytics",
        )) {
            assertFalse(type, DikcizActorPipeline.allowsCommand(
                widget, type, JSONObject()))
            assertFalse(type, DikcizActorPipeline.allowsCommand(
                custom, type, JSONObject()))
        }
        assertFalse(DikcizActorPipeline.allowsCommand(
            widget, "appCatalogue",
            JSONObject().put("sort", "frecency")))
        assertFalse(DikcizActorPipeline.allowsCommand(
            widget, "appCatalogue",
            JSONObject().put("includeHidden", true)))
        assertTrue(DikcizActorPipeline.allowsCommand(
            widget, "appCatalogue", JSONObject().put("sort", "label")))

        // G1 (0.43.1): usage bucket alone no longer opens explain;
        // the dedicated commandFrecencyRead bucket does.
        val usageScript = DikcizActor.script("u", setOf("commandDataRead.usage"))
        assertFalse(DikcizActorPipeline.allowsCommand(
            usageScript, "frecencyExplain", JSONObject()))
        val readScript = DikcizActor.script("r", setOf("commandFrecencyRead"))
        assertTrue(DikcizActorPipeline.allowsCommand(
            readScript, "frecencyExplain", JSONObject()))
        assertFalse(DikcizActorPipeline.allowsCommand(
            usageScript, "frecencyExplain",
            JSONObject().put("includeHidden", true)))
        assertFalse(DikcizActorPipeline.allowsCommand(
            usageScript, "frecencyGet", JSONObject()))
        val frecencyScript = DikcizActor.script("f", setOf("commandFrecency"))
        assertTrue(DikcizActorPipeline.allowsCommand(
            frecencyScript, "frecencyGet", JSONObject()))
        assertTrue(DikcizActorPipeline.allowsCommand(
            frecencyScript, "frecencyExplain",
            JSONObject().put("includeHidden", true)))
        // Catalogue has exactly the sort x includeHidden partition.
        val catalogueCells = DikcizCommandRegistry.CELLS.filter {
            it.type == "appCatalogue"
        }
        assertEquals(12, catalogueCells.size)
    }

    @Test
    fun filterResultStripsScoresAndHiddenRowsForScoped() {
        val catalogue = JSONObject()
            .put("hiddenCount", 2)
            .put("apps", JSONArray().put(JSONObject()
                .put("packageName", "com.a")
                .put("frecencyScore", 1.5)
                .put("hidden", true)))
        val filtered = DikcizRemotePolicy.filterResult(
            "appCatalogue", catalogue, access("apps.read"),
        )
        assertFalse(filtered.has("hiddenCount"))
        val row = filtered.getJSONArray("apps").getJSONObject(0)
        assertFalse(row.has("frecencyScore"))
        assertFalse(row.has("hidden"))

        val explain = JSONObject().put("apps", JSONArray()
            .put(JSONObject().put("packageName", "com.visible")
                .put("components", JSONObject().put("hidden", false)))
            .put(JSONObject().put("packageName", "com.hidden")
                .put("components", JSONObject().put("hidden", true))))
        val explainFiltered = DikcizRemotePolicy.filterResult(
            "frecencyExplain", explain, access("command.frecencyExplain"),
        )
        assertEquals(1, explainFiltered.getJSONArray("apps").length())
        assertEquals(
            "com.visible",
            explainFiltered.getJSONArray("apps").getJSONObject(0)
                .getString("packageName"),
        )
    }

}
