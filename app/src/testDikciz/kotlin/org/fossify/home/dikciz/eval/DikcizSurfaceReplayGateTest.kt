package org.fossify.home.dikciz.eval

import java.io.File
import org.fossify.home.dikciz.DikcizArchivedApp
import org.fossify.home.dikciz.DikcizFrequentRanker
import org.fossify.home.dikciz.DikcizFrecencyConfiguration
import org.fossify.home.dikciz.DikcizFrecencyScoring
import org.fossify.home.dikciz.DikcizLaunchEvent
import org.fossify.home.dikciz.DikcizLaunchSource
import org.fossify.home.dikciz.DikcizSurfaceSignalAccessor
import org.fossify.home.dikciz.DikcizTaskbarRanker
import org.fossify.home.dikciz.DikcizWhyLabels
import org.fossify.home.dikciz.FrequentInput
import org.fossify.home.dikciz.FrequentState
import org.fossify.home.dikciz.NewInstall
import org.fossify.home.dikciz.SurfaceSignal
import org.fossify.home.dikciz.SurfaceWeights
import org.fossify.home.dikciz.TaskbarInput
import org.fossify.home.dikciz.TaskbarState
import org.fossify.home.dikciz.WhyInput
import org.fossify.home.dikciz.WhyPlace
import org.fossify.home.dikciz.WhyReason
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RP1 replay gates (amendment v2 §10.4, §11.4).
 *
 * DEV and HELD-OUT are separate test methods on purpose:
 * tuning happens on DEV only, and HELD-OUT runs once after
 * the design is frozen (§10.5). A DEV-only run is
 * `--tests "*DikcizSurfaceReplayGateTest.devGates*"` and never
 * generates a held-out trace. The full suite runs both splits
 * plus the baseline comparison; that is the parked gate.
 *
 * Baseline protocol (§10.5): exact values live in
 * `surface-replay-baseline-v1.json`. Regenerate only with
 * `-Ddikciz.eval.writeSnapshot=true` (the forwarded eval
 * snapshot flag) after a deliberate
 * change, with an old → new table and reason in the report.
 * Gate failures are reported as failures here; nothing tunes
 * itself to the check traces.
 */
class DikcizSurfaceReplayGateTest {

    companion object {
        internal val dev: SurfaceSplitResult by lazy {
            DikcizSurfaceSplits.runDev()
        }
        internal val heldOut: SurfaceSplitResult by lazy {
            DikcizSurfaceSplits.runHeldOut()
        }
        internal val devTwelveCells: SurfaceSplitResult by lazy {
            DikcizSurfaceSplits.runDevTwelveCells()
        }
        internal val shapeATwelveCells: SurfaceSplitResult by lazy {
            DikcizSurfaceSplits.runShapeATwelveCells()
        }
        private const val MINUTE_MS = 60_000L
        private const val DAY_MS = 24L * 60L * MINUTE_MS
    }

    @Test
    fun devGates() {
        assertGates(dev)
    }

    @Test
    fun heldOutGates() {
        assertGates(heldOut)
    }

    /**
     * P4-T1a (NEXT-QUEUE-V3 §9.3): RP1 harness at
     * N = 12 cells on DEV seeds. §9.3 gates G-1 to G-9;
     * [assertGates] also asserts G-10 and G-13 from the
     * same evaluation, so a pass here is strictly
     * stronger than the card requires. A failure means
     * 4 × 2, no tuning, and the 84001 split is not run.
     */
    @Test
    fun devTwelveCellGates() {
        assertGates(devTwelveCells)
    }

    /**
     * P4-T1a evidence split (§9.3): N = 12 on seeds
     * 84001–84010, run once for the 4 × 3 decision after
     * DEV passed with the design frozen; later suite runs
     * are regression replays of spent seeds, as with
     * RP1's held-out split. 83001–83010 stay reserved.
     */
    @Test
    fun shapeATwelveCellGates() {
        assertGates(shapeATwelveCells)
    }

    private fun assertGates(result: SurfaceSplitResult) {
        println(DikcizSurfaceGates.report(result))
        assertEquals(30, result.traces)
        assertTrue("launches ${result.launches}", result.launches > 0)
        assertEquals(result.launches, result.commits)
        val failures = DikcizSurfaceGates.evaluate(result)
            .filter { !it.pass }
        assertTrue(
            "${result.split} gate failures: " +
                failures.joinToString { "${it.id} ${it.value}" },
            failures.isEmpty(),
        )
    }

    @Test
    fun baselineMatchesExactValues() {
        val results = listOf(dev, heldOut)
        if (System.getProperty("dikciz.eval.writeSnapshot") == "true") {
            val file = baselineFile()
            file.parentFile?.mkdirs()
            file.writeText(
                DikcizSurfaceBaseline.build(results).toString(1) + "\n",
            )
            println("wrote baseline to ${file.path}")
            return
        }
        val stored = JSONObject(baselineBytes().toString(Charsets.UTF_8))
        val differences = DikcizSurfaceBaseline.differences(stored, results)
        assertTrue(
            "baseline differences (old -> new):\n" +
                differences.joinToString("\n"),
            differences.isEmpty(),
        )
    }

    private fun baselineFile(): File {
        val candidates = listOf(
            "app/src/testDikcizDebug/resources/" +
                DikcizSurfaceBaseline.RESOURCE,
            "src/testDikcizDebug/resources/" +
                DikcizSurfaceBaseline.RESOURCE,
        )
        return candidates.map(::File).firstOrNull {
            it.parentFile?.isDirectory == true
        } ?: File(candidates[0])
    }

    private fun baselineBytes(): ByteArray {
        val stream = javaClass.getResourceAsStream(
            "/${DikcizSurfaceBaseline.RESOURCE}",
        )
        if (stream != null) return stream.readBytes()
        val file = baselineFile()
        assertTrue(
            "baseline ${DikcizSurfaceBaseline.RESOURCE} not found",
            file.isFile,
        )
        return file.readBytes()
    }

    /**
     * G-12: locked search metrics are unchanged by RP1 (the
     * search-eval gate in the same suite proves the corpus
     * numbers); here the cap table of §7.3 and SI-1 — surfaces
     * add no term to a search — are pinned directly.
     */
    @Test
    fun searchCapAndSurfaceIndependence() {
        val table = mapOf(
            4 to 4, 8 to 8, 12 to 9, 14 to 10,
            17 to 11, 20 to 12, 22 to 12, 30 to 12,
        )
        for ((raw, bonus) in table) {
            assertEquals(
                "raw $raw",
                bonus,
                DikcizFrecencyScoring.priorBonusFor(2, raw),
            )
        }
        assertEquals(0, DikcizFrecencyScoring.priorBonusFor(0, 30))
        assertEquals(0, DikcizFrecencyScoring.priorBonusFor(1, 30))
        assertEquals(12, DikcizFrecencyScoring.MAX_PRIOR_BONUS)

        // SI-1: for the same engine state, search inputs and
        // order are identical whether surfaces commit or not.
        val engine = SurfaceEngineState()
        val base = DikcizSurfaceTraceGenerator.START_MS
        val apps = (0 until 12).map { surfacePackageName(it) }
        apps.forEachIndexed { index, pkg ->
            repeat(index + 1) { day ->
                engine.recordOwn(pkg, base + day * DAY_MS + index * MINUTE_MS)
            }
        }
        val now = base + 13 * DAY_MS
        val snapshot = engine.snapshot(now, apps.toSet())
        fun searchOrder(): List<String> =
            DikcizFrecencyScoring.rankSearchBy(
                items = apps,
                query = "app",
                label = { it },
                packageName = { it },
                component = { "$it/.Main" },
                score = { snapshot.breakdownScores[it] ?: 0.0 },
                pinIndex = { null },
                contextMultiplier = { 1.0 },
                aliasMatch = { false },
            )
        val before = searchOrder()
        val scoresBefore = snapshot.breakdownScores.toMap()
        DikcizTaskbarRanker.commit(
            null,
            TaskbarInput(
                visibleSlots = 8,
                pins = emptyList(),
                eligible = snapshot.eligible,
                lastUsedMs = snapshot.lastUsedMs,
                utility = snapshot.utility(SurfaceWeights.TASKBAR),
                frecencyRank = snapshot.frecencyRank,
                fresh = true,
            ),
        )
        assertEquals(scoresBefore, snapshot.breakdownScores)
        assertEquals(before, searchOrder())
    }

    // ---- §10.6 scenarios -------------------------------------------

    private fun utilityOf(vararg entries: Pair<String, Double>) =
        entries.toMap()

    /** rep-11: rotation through 3–6 apps; nothing moves. */
    @Test
    fun rep11RotationNoMovesProtectedVisible() {
        for (count in 3..6) {
            val apps = (0 until count).map { "rot$it" }
            val eligible = apps.toSet() + (0 until 10).map { "fill$it" }
            val utility = eligible.associateWith {
                if (it.startsWith("rot")) 0.5 else 0.1
            }
            var taskbar: TaskbarState? = null
            var frequent: FrequentState? = null
            val lastUsed = mutableMapOf<String, Long>()
            var previousBar: List<String?>? = null
            var previousFrequent: List<String?>? = null
            var now = DikcizSurfaceTraceGenerator.START_MS
            repeat(30) { step ->
                val launched = apps[step % count]
                val tb = DikcizTaskbarRanker.commit(
                    taskbar,
                    TaskbarInput(
                        8, emptyList(), eligible, lastUsed.toMap(),
                        utility, emptyMap(), fresh = true,
                    ),
                )
                taskbar = tb.state
                val bar = tb.anchors + tb.state.recency + tb.state.smart
                assertTrue(
                    "protected visible k=$count step=$step",
                    bar.filterNotNull().containsAll(tb.protectedApps),
                )
                val fq = DikcizFrequentRanker.commit(
                    frequent,
                    FrequentInput(
                        8, emptyList(), eligible,
                        bar.filterNotNull().toSet(), utility,
                        emptyMap(), lastUsed.toMap(), null, now,
                        fresh = true,
                    ),
                )
                frequent = fq.state
                previousBar?.let { previous ->
                    for ((index, pkg) in bar.withIndex()) {
                        if (pkg != null && pkg in previous) {
                            assertEquals(
                                "bar move k=$count step=$step $pkg",
                                previous.indexOf(pkg),
                                index,
                            )
                        }
                    }
                }
                previousFrequent?.let { previous ->
                    for ((index, pkg) in fq.state.cells.withIndex()) {
                        if (pkg != null && pkg in previous) {
                            assertEquals(
                                "frequent move k=$count step=$step $pkg",
                                previous.indexOf(pkg),
                                index,
                            )
                        }
                    }
                }
                previousBar = bar
                previousFrequent = fq.state.cells
                now += 5 * MINUTE_MS
                lastUsed[launched] = now
            }
        }
    }

    /** rep-12: A → B → A, where A was a smart pick. */
    @Test
    fun rep12SmartPickSurvivesSwitchBack() {
        val recent = listOf("b", "c", "d", "e", "f", "g")
        val eligible = (recent + listOf("a", "h", "i")).toSet()
        val utility = utilityOf(
            "a" to 0.9, "h" to 0.8, "i" to 0.7,
            "b" to 0.3, "c" to 0.3, "d" to 0.3,
            "e" to 0.3, "f" to 0.3, "g" to 0.3,
        )
        var now = DikcizSurfaceTraceGenerator.START_MS
        val lastUsed = recent.mapIndexed { index, pkg ->
            pkg to now - (index + 1) * MINUTE_MS
        }.toMap().toMutableMap()
        fun commit(state: TaskbarState?): Pair<TaskbarState, List<String?>> {
            val result = DikcizTaskbarRanker.commit(
                state,
                TaskbarInput(
                    8, emptyList(), eligible, lastUsed.toMap(),
                    utility, emptyMap(), fresh = true,
                ),
            )
            return result.state to
                (result.anchors + result.state.recency + result.state.smart)
        }
        var (state, bar) = commit(null)
        assertTrue("a is a smart pick", "a" in state.smart)
        now += MINUTE_MS
        lastUsed["a"] = now
        val second = commit(state)
        state = second.first
        bar = second.second
        assertTrue("a still on bar after launch", "a" in bar)
        now += MINUTE_MS
        lastUsed["b"] = now
        bar = commit(state).second
        assertTrue("a still on bar after B", "a" in bar)
    }

    /** rep-15: hidden/archived/dontLearn never shown or named. */
    @Test
    fun rep15HiddenArchivedDontLearnNeverShownOrNamed() {
        val base = DikcizSurfaceTraceGenerator.START_MS
        val configuration = DikcizFrecencyConfiguration(
            hidden = listOf("hidden.app"),
            archived = listOf(
                DikcizArchivedApp("archived.app", base, false),
            ),
            dontLearn = listOf("dontlearn.app"),
        )
        assertTrue("archived.app" in configuration.hiddenPackages)
        val eligible = setOf("one.app", "two.app", "three.app")
        val events = (0 until 6).flatMap { index ->
            listOf(
                DikcizLaunchEvent(
                    "hidden.app",
                    base + index * 10 * MINUTE_MS,
                    DikcizLaunchSource.Search,
                ),
                DikcizLaunchEvent(
                    "one.app",
                    base + index * 10 * MINUTE_MS + MINUTE_MS,
                    DikcizLaunchSource.Search,
                    previousPackage = "hidden.app",
                ),
            )
        }
        val components = DikcizSurfaceSignalAccessor.surfaceComponents(
            packages = eligible + "dontlearn.app",
            anchorPackage = "hidden.app",
            nowMs = base + DAY_MS,
            signalsByPackage = emptyMap(),
            configuration = configuration,
            events = events,
            hourOfDay = 12,
            hourOf = { 12 },
        )
        assertTrue(
            "hidden anchor yields follow 0",
            components.values.all { it.followLift == 0.0 },
        )
        assertEquals(
            0.0,
            components.getValue("dontlearn.app").baseFrecency,
            0.0,
        )
        val utility = eligible.associateWith { 0.5 } +
            mapOf(
                "hidden.app" to 1.0,
                "archived.app" to 1.0,
                "dontlearn.app" to 1.0,
            )
        val lastUsed = utility.keys.associateWith { base }
        val tb = DikcizTaskbarRanker.commit(
            null,
            TaskbarInput(
                8, emptyList(), eligible, lastUsed, utility,
                emptyMap(), fresh = true,
            ),
        )
        val bar = tb.anchors + tb.state.recency + tb.state.smart
        val fq = DikcizFrequentRanker.commit(
            null,
            FrequentInput(
                8, emptyList(), eligible, bar.filterNotNull().toSet(),
                utility, emptyMap(), lastUsed, null, base,
                fresh = true,
            ),
        )
        val shown = (bar + fq.state.cells).filterNotNull().toSet()
        assertTrue(shown.none { it in setOf(
            "hidden.app", "archived.app", "dontlearn.app",
        ) })
        val reason = DikcizWhyLabels.reason(
            WhyInput(
                place = WhyPlace.SMART,
                ageMs = null,
                utility = 0.6,
                signal = SurfaceSignal(0.0, 1.0, 0.0, 0.0),
                weights = SurfaceWeights.TASKBAR,
                demotion = 1.0,
                bestOffSurface = 0.1,
                frecencyRank = 0,
                anchorNameable = false,
            ),
        )
        assertFalse(reason == WhyReason.AFTER_APP)
    }

    /** rep-16: notification chain of 5 apps at 3 s; bar unchanged. */
    @Test
    fun rep16TransientChainLeavesBarUnchanged() {
        val base = DikcizSurfaceTraceGenerator.START_MS
        val engine = SurfaceEngineState()
        val apps = (0 until 12).map { surfacePackageName(it) }
        apps.forEachIndexed { index, pkg ->
            engine.recordOwn(pkg, base + index * 10 * MINUTE_MS)
        }
        val now = base + 3 * 60 * MINUTE_MS
        val before = engine.snapshot(now, apps.toSet())
        val commit = { snapshot: SurfaceSnapshot ->
            DikcizTaskbarRanker.commit(
                null,
                TaskbarInput(
                    8, emptyList(), snapshot.eligible,
                    snapshot.lastUsedMs,
                    snapshot.utility(SurfaceWeights.TASKBAR),
                    snapshot.frecencyRank, fresh = false,
                ),
            )
        }
        val barBefore = commit(before).let {
            it.anchors + it.state.recency + it.state.smart
        }
        (70..74).forEachIndexed { index, app ->
            engine.recordTransient(
                surfacePackageName(app),
                now + index * 3_000L,
            )
        }
        val after = engine.snapshot(now + MINUTE_MS, apps.toSet())
        assertEquals(before.lastUsedMs, after.lastUsedMs)
        val barAfter = commit(after).let {
            it.anchors + it.state.recency + it.state.smart
        }
        assertEquals(barBefore, barAfter)
    }

    /** rep-17: burst of 3 installs; never-opened first; 114 min. */
    @Test
    fun rep17InstallBurstNeverOpenedFirstAndExpires() {
        val base = DikcizSurfaceTraceGenerator.START_MS
        val installs = listOf(
            NewInstall("new.a", base, launches = 0),
            NewInstall("new.b", base + 4 * MINUTE_MS, launches = 2),
            NewInstall("new.c", base + 8 * MINUTE_MS, launches = 0),
        )
        val picked = DikcizFrequentRanker.pickNewInstall(
            installs,
            base + 10 * MINUTE_MS,
            emptySet(),
        )
        assertEquals("new.c", picked)
        assertNull(
            DikcizFrequentRanker.pickNewInstall(
                installs,
                base + 8 * MINUTE_MS + 115 * MINUTE_MS,
                emptySet(),
            ),
        )
        val regular = (0 until 10).map { "reg$it" }
        val eligible = (regular + installs.map { it.packageName }).toSet()
        val utility = regular.mapIndexed { index, pkg ->
            pkg to (0.9 - index * 0.05)
        }.toMap() + installs.associate { it.packageName to 0.0 }
        val first = DikcizFrequentRanker.commit(
            null,
            FrequentInput(
                8, emptyList(), eligible, emptySet(), utility,
                emptyMap(), emptyMap(), picked, base + 10 * MINUTE_MS,
                fresh = true,
            ),
        )
        assertEquals("new.c", first.state.cells.last())
        val later = DikcizFrequentRanker.commit(
            first.state,
            FrequentInput(
                8, emptyList(), eligible, emptySet(), utility,
                emptyMap(), emptyMap(), null,
                base + 8 * MINUTE_MS + 115 * MINUTE_MS,
                fresh = true,
            ),
        )
        assertFalse("new.c" in later.state.cells)
    }

    /**
     * rep-18 (model): a late usage landing with a finger down
     * is held and applied at the next return, with the 700 ms
     * cooldown on changed slots (L-2/L-3). The coordinator
     * itself is SURF-T; this pins the semantics it must keep.
     */
    @Test
    fun rep18LateUsageHeldWhileFingerDown() {
        val eligible = (0 until 12).map { "app$it" }.toSet()
        val utility = eligible.associateWith { 0.5 }
        val base = DikcizSurfaceTraceGenerator.START_MS
        val lastUsedBefore = (0 until 6).associate {
            "app$it" to base - it * MINUTE_MS
        }
        val displayed = DikcizTaskbarRanker.commit(
            null,
            TaskbarInput(
                8, emptyList(), eligible, lastUsedBefore, utility,
                emptyMap(), fresh = true,
            ),
        ).let { it.anchors + it.state.recency + it.state.smart }
        // Usage lands showing app11 used most recently.
        val landed = DikcizTaskbarRanker.commit(
            null,
            TaskbarInput(
                8, emptyList(), eligible,
                lastUsedBefore + ("app11" to base + MINUTE_MS),
                utility, emptyMap(), fresh = true,
            ),
        ).let { it.anchors + it.state.recency + it.state.smart }
        var pending: List<String?>? = null
        var shown = displayed
        val fingerDown = true
        if (fingerDown) {
            pending = landed
        } else {
            shown = landed
        }
        assertEquals("held while finger down", displayed, shown)
        // Next return: apply, cooldown on changed slots.
        val applied = pending!!
        val cooldown = applied.indices.filter { applied[it] != shown[it] }
        shown = applied
        assertTrue("app11 admitted", "app11" in shown)
        assertTrue("changed slots cool down", cooldown.isNotEmpty())
        assertTrue(cooldown.all { shown[it] != displayed[it] })
    }

    /** rep-19: uninstall during a scan; the app does not return. */
    @Test
    fun rep19UninstalledAppDoesNotReturn() {
        val base = DikcizSurfaceTraceGenerator.START_MS
        val withApp = (0 until 10).map { "app$it" }.toSet()
        val utility = withApp.associateWith { 0.5 }
        val lastUsed = withApp.associateWith { base }
        val first = DikcizTaskbarRanker.commit(
            null,
            TaskbarInput(
                8, emptyList(), withApp, lastUsed, utility,
                emptyMap(), fresh = true,
            ),
        )
        val victim = (first.state.recency + first.state.smart)
            .filterNotNull().first()
        // Stale scan still carries the victim's utility/last-used;
        // eligibility is the gate (§8 L-1 drops the stale landing,
        // and the rerun commits without the package).
        val eligible = withApp - victim
        val second = DikcizTaskbarRanker.commit(
            first.state,
            TaskbarInput(
                8, emptyList(), eligible, lastUsed, utility,
                emptyMap(), fresh = true,
            ),
        )
        val bar = second.anchors + second.state.recency + second.state.smart
        assertFalse(victim in bar)
        val fq = DikcizFrequentRanker.commit(
            null,
            FrequentInput(
                8, emptyList(), eligible, bar.filterNotNull().toSet(),
                utility, emptyMap(), lastUsed, null, base,
                fresh = true,
            ),
        )
        assertFalse(victim in fq.state.cells)
    }

    /**
     * rep-20: the smart pick is tapped every time it appears
     * for 14 days; search bonus stays capped (§7.3 SI-2), and
     * after its use stops other apps replace it on the bar.
     * Prints how much its search bonus grew.
     */
    @Test
    fun rep20SmartPickFeedbackLoopCappedAndReplaced() {
        val base = DikcizSurfaceTraceGenerator.START_MS
        val engine = SurfaceEngineState()
        val core = (0 until 12).map { "core$it" }
        val target = "target.app"
        val eligible = (core + target).toSet()
        // Prehistory: core apps heavy and recent, target moderate.
        for (day in 0 until 3) {
            core.forEachIndexed { index, pkg ->
                engine.recordOwn(
                    pkg,
                    base + day * DAY_MS + index * 30 * MINUTE_MS,
                )
            }
            engine.recordOwn(target, base + day * DAY_MS + 5 * 60 * MINUTE_MS)
            engine.recordOwn(target, base + day * DAY_MS + 6 * 60 * MINUTE_MS)
        }
        var taskbar: TaskbarState? = null
        var frequent: FrequentState? = null
        val ownEvents = mutableListOf<DikcizLaunchEvent>()
        var lastOwn: String? = null
        fun commitAt(now: Long): Pair<List<String?>, List<String?>> {
            val snapshot = engine.snapshot(now, eligible)
            val tb = DikcizTaskbarRanker.commit(
                taskbar,
                TaskbarInput(
                    8, emptyList(), eligible, snapshot.lastUsedMs,
                    snapshot.utility(SurfaceWeights.TASKBAR),
                    snapshot.frecencyRank, fresh = true,
                ),
            )
            taskbar = tb.state
            val bar = tb.anchors + tb.state.recency + tb.state.smart
            val fq = DikcizFrequentRanker.commit(
                frequent,
                FrequentInput(
                    8, emptyList(), eligible,
                    bar.filterNotNull().toSet(),
                    snapshot.utility(SurfaceWeights.FREQUENT),
                    snapshot.frecencyRank, snapshot.lastUsedAllMs,
                    null, now, fresh = true,
                ),
            )
            frequent = fq.state
            return bar to fq.state.cells
        }
        fun searchBonus(now: Long): Int {
            val snapshot = engine.snapshot(now, eligible)
            val context = DikcizSurfaceSearchPrior.contextMultiplier(
                target,
                ownEvents,
                lastOwn,
                SurfaceEngineState.hourOfDay(now),
            )
            return DikcizSurfaceSearchPrior.priorBonus(
                snapshot.breakdownScores[target] ?: 0.0,
                context,
            )
        }
        fun launch(pkg: String, now: Long, source: DikcizLaunchSource) {
            engine.recordOwn(pkg, now)
            ownEvents += DikcizLaunchEvent(
                pkg,
                now,
                source,
                previousPackage = lastOwn?.takeIf { it != pkg },
            )
            lastOwn = pkg
        }
        val bonusStart = searchBonus(base + 3 * DAY_MS)
        var maxBonus = bonusStart
        var targetTaps = 0
        for (day in 3 until 17) {
            var tappedToday = false
            for (slot in 0 until 6) {
                val now = base + day * DAY_MS +
                    (8 + slot * 2) * 60 * MINUTE_MS
                val (bar, cells) = commitAt(now)
                val visible = target in bar || target in cells
                if (visible && !tappedToday) {
                    launch(
                        target,
                        now,
                        if (target in bar) {
                            DikcizLaunchSource.Dock
                        } else {
                            DikcizLaunchSource.Suggestion
                        },
                    )
                    tappedToday = true
                    targetTaps += 1
                } else {
                    launch(
                        core[(day + slot) % core.size],
                        now,
                        DikcizLaunchSource.Search,
                    )
                }
            }
            val bonus = searchBonus(base + (day + 1) * DAY_MS)
            maxBonus = maxOf(maxBonus, bonus)
            assertTrue("bonus capped day $day: $bonus", bonus <= 12)
        }
        val bonusEnd = searchBonus(base + 17 * DAY_MS)
        println(
            "rep-20 target taps $targetTaps, search bonus " +
                "$bonusStart -> $bonusEnd (max $maxBonus, cap 12)",
        )
        assertTrue("target was tapped", targetTaps > 0)
        // Use stops: rotate the 12 core apps only, at a
        // heavier return rate. Replacement needs admission
        // pressure: with a working set that fits the bar, a
        // recency occupant fossilizes by design (TB-I1
        // stability; measured in this unit's report), so the
        // rotation is wider than the bar.
        var replacedDay: Int? = null
        for (day in 17 until 59) {
            for (slot in 0 until 12) {
                val now = base + day * DAY_MS +
                    (7 + slot) * 60 * MINUTE_MS
                val (bar, _) = commitAt(now)
                if (target !in bar && replacedDay == null) {
                    replacedDay = day - 17
                }
                launch(
                    core[(day + slot) % core.size],
                    now,
                    DikcizLaunchSource.Search,
                )
            }
            if (replacedDay != null) break
        }
        println("rep-20 target left bar after $replacedDay idle days")
        assertTrue("target replaced on bar", replacedDay != null)
    }

    /** rep-21: no usage access; no invented times. */
    @Test
    fun rep21NoUsageAccessUsesLauncherLaunchesOnly() {
        val base = DikcizSurfaceTraceGenerator.START_MS
        val engine = SurfaceEngineState(usageAccess = false)
        engine.recordOwn("own.app", base)
        engine.recordExternal("ext.app", base + 10 * MINUTE_MS)
        engine.recordTransient("brief.app", base + 11 * MINUTE_MS)
        val now = base + 30 * MINUTE_MS
        val snapshot = engine.snapshot(
            now,
            setOf("own.app", "ext.app", "brief.app"),
        )
        assertEquals(mapOf("own.app" to base), snapshot.lastUsedMs)
        assertEquals("own.app", snapshot.anchor)
        assertEquals(
            0.0,
            snapshot.components.getValue("ext.app").baseFrecency,
            0.0,
        )
        assertTrue(snapshot.dockSamples.isEmpty())
        // Age labels read launcher launches: 30 minutes.
        val reason = DikcizWhyLabels.reason(
            WhyInput(
                place = WhyPlace.RECENCY,
                ageMs = now - base,
                utility = 0.0,
                signal = SurfaceSignal(0.0, 0.0, 0.0, 0.0),
                weights = SurfaceWeights.TASKBAR,
                demotion = 1.0,
                bestOffSurface = 0.0,
                frecencyRank = null,
                anchorNameable = true,
            ),
        )
        assertEquals(WhyReason.RECENT, reason)
    }

}
