package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * SURF-F dynamic Frequent wiring (amendment §5, §8,
 * NEXT-QUEUE-V3 §6.3–§6.4): caller duties and FQ-I1..I6
 * on the coordinator planner with a fake clock — launch,
 * return, late usage result, uninstall during a scan,
 * resize, column change, two widgets at once — plus the
 * no-dynamic-widget identity check (SURF-CFG opt-in).
 * The ranker itself is
 * FB1's golden/property suite; this pins the wiring.
 */
class DikcizFrequentSurfaceTest {

    private val now = 1_800_000_000_000L
    private val minute = 60_000L
    private val apps = (1..16).map { "com.p$it" }

    private fun spec(
        id: String = "w1",
        cells: Int = 6,
        columns: Int = 3,
    ) = DikcizDynamicFrequent.WidgetSpec(id, cells, columns)

    // detekt: test fixture builder, flat by design
    @Suppress("LongParameterList")
    private fun commit(
        widgets: List<DikcizDynamicFrequent.WidgetSpec> =
            listOf(spec()),
        eligible: Set<String> = apps.toSet(),
        pins: List<String> = emptyList(),
        anchors: Set<String> = emptySet(),
        taskbarVisible: Set<String> = emptySet(),
        utility: Map<String, Double> = apps.mapIndexed {
            index, pkg -> pkg to (16 - index) / 16.0
        }.toMap(),
        signals: Map<String, SurfaceSignal> = emptyMap(),
        newInstalls: List<NewInstall> = emptyList(),
        previous: Map<String, FrequentState> = emptyMap(),
        previousColumns: Map<String, Int> = emptyMap(),
        nowMs: Long = now,
        fresh: Boolean = true,
    ): DikcizDynamicFrequent.Plan =
        DikcizDynamicFrequent.commitWidgets(
            DikcizDynamicFrequent.CommitInput(
                widgets = widgets,
                eligible = eligible,
                pins = pins,
                anchors = anchors,
                taskbarVisible = taskbarVisible,
                shownOnTaskbarSurface = taskbarVisible,
                signals = signals,
                utility = utility,
                demotion = emptyMap(),
                frecencyRank = apps.mapIndexed {
                    index, pkg -> pkg to index
                }.toMap(),
                lastUsedMs = apps.associateWith { now - minute },
                newInstalls = newInstalls,
                previous = previous,
                previousColumns = previousColumns,
                nowMsByWidget = widgets.associate {
                    it.widgetId to nowMs
                },
                fresh = fresh,
                usageAccess = true,
                anchorLabel = "App com.p1",
            ),
        )

    private fun cells(
        plan: DikcizDynamicFrequent.Plan,
        id: String = "w1",
    ): List<String?> =
        plan.widgets.getValue(id).cells.map { it.packageName }

    @Test
    fun noDynamicWidgetLeavesCoordinatorPlanIdentical() {
        val eligible = apps.toSet()
        val previous = DikcizSurfaceStateStore.State(
            savedAtMs = now - minute,
            frequent = mapOf(
                "w1" to FrequentState(
                    cells = listOf("com.p3", null),
                    homeCell = mapOf("com.p3" to 0),
                    tenure = emptyMap(),
                    enteredAtMs = emptyMap(),
                ),
            ),
        )
        fun input(
            widgets: List<DikcizDynamicFrequent.WidgetSpec>,
        ) = DikcizSurfaceCoordinator.Input(
            visibleSlots = 8,
            dockCount = 8,
            pins = emptyList(),
            eligible = eligible,
            labels = eligible.associateWith { "App $it" },
            lastUsedMs = eligible.associateWith { now - minute },
            components = eligible.associateWith {
                DikcizSurfaceComponents(1.0, 0.0, 0.0, 0.0, 1.0)
            },
            overflowOrder = eligible.sorted(),
            previousState = previous,
            fresh = true,
            usageAccess = true,
            anchorPackage = null,
            nowMs = now,
            frequentWidgets = widgets,
            frequentWidgetIds = setOf("w1"),
        )
        val without = DikcizSurfaceCoordinator.plan(input(emptyList()))
        // No widget opted in with ranking "dynamic"
        // (SURF-CFG): no Frequent commit, and the carried
        // Frequent state is exactly as before.
        assertNull(without.frequent)
        assertEquals(previous.frequent, without.state.frequent)
        assertEquals(without.state, without.taskbarOnlyState)
        assertTrue(without.frequentColumns.isEmpty())
        // The same plan with one opted-in widget commits.
        val with = DikcizSurfaceCoordinator.plan(
            input(listOf(spec())),
        )
        assertTrue(with.frequent != null)
        assertEquals(without.entries, with.entries)
    }

    @Test
    fun pinsAfterAnchorsLeadAndTaskbarAppsAreLeftOut() {
        val plan = commit(
            pins = listOf("com.p1", "com.p2", "com.p3"),
            anchors = setOf("com.p1"),
            taskbarVisible = setOf("com.p1", "com.p4", "com.p5"),
        )
        val cells = cells(plan)
        assertEquals("com.p2", cells[0])
        assertEquals("com.p3", cells[1])
        assertEquals(
            WhyPlace.FREQUENT_PIN,
            plan.widgets.getValue("w1").cells[0].place,
        )
        assertEquals(
            WhyReason.PINNED,
            plan.widgets.getValue("w1").cells[0].reason?.reason,
        )
        assertFalse("com.p4" in cells)
        assertFalse("com.p5" in cells)
        assertTrue(
            plan.widgets.getValue("w1").countedChanges <= 2,
        )
    }

    @Test
    fun dedupeSpendsAtMostTwoCellsPerReturn() {
        val first = commit(widgets = listOf(spec(cells = 4)))
        val shown = cells(first).filterNotNull()
        assertEquals(4, shown.size)
        // All four enter the taskbar at once: two cells
        // change on this return, the rest on the next.
        val second = commit(
            widgets = listOf(spec(cells = 4)),
            taskbarVisible = shown.toSet(),
            previous = first.frequentState,
            nowMs = now + minute,
        )
        assertEquals(
            2, second.widgets.getValue("w1").countedChanges,
        )
        val third = commit(
            widgets = listOf(spec(cells = 4)),
            taskbarVisible = shown.toSet(),
            previous = second.frequentState,
            nowMs = now + 2 * minute,
        )
        assertEquals(
            2, third.widgets.getValue("w1").countedChanges,
        )
        assertTrue(
            cells(third).filterNotNull()
                .none { it in shown },
        )
    }

    @Test
    fun lateUsageResultNeverChangesFrequent() {
        val first = commit()
        val shown = cells(first).filterNotNull()
        // A CT-2 landing with no new use (fresh = false):
        // no dedupe, no swap, even though every shown app
        // is now on the taskbar and utilities flipped.
        val flipped = apps.mapIndexed { index, pkg ->
            pkg to index / 16.0
        }.toMap()
        val late = commit(
            taskbarVisible = shown.toSet(),
            utility = flipped,
            previous = first.frequentState,
            nowMs = now + minute,
            fresh = false,
        )
        assertEquals(cells(first), cells(late))
        assertEquals(
            0, late.widgets.getValue("w1").countedChanges,
        )
    }

    @Test
    fun uninstallDuringScanDoesNotComeBack() {
        val first = commit()
        val gone = cells(first).filterNotNull().first()
        val second = commit(
            eligible = (apps - gone).toSet(),
            previous = first.frequentState,
            nowMs = now + minute,
        )
        assertFalse(gone in cells(second))
        val shown = cells(second).filterNotNull()
        assertEquals(shown.size, shown.distinct().size)
        // CT-4 prune of carried state drops it everywhere.
        val pruned = DikcizSurfaceStateStore.State(
            frequent = first.frequentState,
        ).withoutPackage(gone)
        assertFalse(
            gone in pruned.frequent.getValue("w1")
                .cells.filterNotNull(),
        )
    }

    @Test
    fun resizePacksAndShrinkChangedCellsStayInNewGrid() {
        val first = commit(widgets = listOf(spec(cells = 6)))
        val shrunk = commit(
            widgets = listOf(spec(cells = 4)),
            previous = first.frequentState,
            nowMs = now + minute,
        )
        assertEquals(4, cells(shrunk).size)
        assertTrue(
            shrunk.widgets.getValue("w1").changedCells
                .all { it in 0..3 },
        )
        val kept = cells(first).filterNotNull()
            .filter { it in cells(shrunk) }
        assertEquals(
            kept,
            cells(shrunk).filterNotNull()
                .filter { it in kept },
        )
        val grown = commit(
            widgets = listOf(spec(cells = 8)),
            previous = shrunk.frequentState,
            nowMs = now + 2 * minute,
        )
        assertEquals(8, cells(grown).size)
    }

    @Test
    fun columnChangeAtSameNForgetsHomeCells() {
        val previous = mapOf(
            "w1" to FrequentState(
                cells = listOf(
                    "com.p1", "com.p2", "com.p3",
                    "com.p4", "com.p5", "com.p6",
                ),
                homeCell = mapOf("com.p9" to 2),
                tenure = emptyMap(),
                enteredAtMs = emptyMap(),
            ),
        )
        val sameColumns = commit(
            previous = previous,
            previousColumns = mapOf("w1" to 3),
            fresh = false,
        )
        assertEquals(
            2,
            sameColumns.frequentState.getValue("w1")
                .homeCell["com.p9"],
        )
        val newColumns = commit(
            widgets = listOf(spec(columns = 2)),
            previous = previous,
            previousColumns = mapOf("w1" to 3),
            fresh = false,
        )
        assertFalse(
            "com.p9" in newColumns.frequentState
                .getValue("w1").homeCell,
        )
    }

    @Test
    fun twoWidgetsCommitIndependently() {
        val plan = commit(
            widgets = listOf(
                spec(id = "w1", cells = 4),
                spec(id = "w2", cells = 4),
            ),
        )
        // Dedupe is against the taskbar only (§5.5): the
        // same app may lead both widgets.
        assertEquals(cells(plan, "w1"), cells(plan, "w2"))
        assertEquals(
            setOf("w1", "w2"), plan.frequentState.keys,
        )
    }

    @Test
    fun newInstallTakesLastCellUntil114Minutes() {
        val install = NewInstall(
            packageName = "com.new",
            installedAtMs = now - 10 * minute,
            launches = 0,
        )
        val eligible = (apps + "com.new").toSet()
        val utility = apps.mapIndexed { index, pkg ->
            pkg to (16 - index) / 16.0
        }.toMap() + ("com.new" to 0.0)
        val plan = commit(
            eligible = eligible,
            utility = utility,
            newInstalls = listOf(install),
        )
        val last = plan.widgets.getValue("w1").cells.last()
        assertEquals("com.new", last.packageName)
        assertEquals(WhyPlace.FREQUENT_NEW, last.place)
        assertEquals(WhyReason.NEW_INSTALL, last.reason?.reason)
        // At exactly 114:00 it is out (§5.4, strict).
        val expired = commit(
            eligible = eligible,
            utility = utility,
            newInstalls = listOf(
                install.copy(
                    installedAtMs = now - 114 * minute,
                ),
            ),
        )
        assertFalse("com.new" in cells(expired))
    }

    @Test
    fun savedStateValidationDiscardsCorruptEntries() {
        val duplicate = FrequentState(
            cells = listOf("com.p1", "com.p1"),
            homeCell = emptyMap(),
            tenure = emptyMap(),
            enteredAtMs = emptyMap(),
        )
        assertNull(
            DikcizDynamicFrequent.validatedState(duplicate, 6),
        )
        val homeOutside = FrequentState(
            cells = listOf("com.p1", "com.p2"),
            homeCell = mapOf("com.p9" to 5),
            tenure = emptyMap(),
            enteredAtMs = emptyMap(),
        )
        assertNull(
            DikcizDynamicFrequent.validatedState(homeOutside, 6),
        )
        // An empty grid is a wrong-length entry (§8):
        // discarded whole, with or without homes — a
        // home in an empty grid is outside it by
        // definition.
        assertNull(
            DikcizDynamicFrequent.validatedState(
                FrequentState(
                    cells = emptyList(),
                    homeCell = mapOf("com.p9" to 0),
                    tenure = emptyMap(),
                    enteredAtMs = emptyMap(),
                ),
                6,
            ),
        )
        assertNull(
            DikcizDynamicFrequent.validatedState(
                FrequentState(
                    cells = emptyList(),
                    homeCell = emptyMap(),
                    tenure = emptyMap(),
                    enteredAtMs = emptyMap(),
                ),
                6,
            ),
        )
        val valid = FrequentState(
            cells = listOf("com.p1", null),
            homeCell = mapOf("com.p9" to 1),
            tenure = emptyMap(),
            enteredAtMs = emptyMap(),
        )
        assertEquals(
            valid,
            DikcizDynamicFrequent.validatedState(valid, 6),
        )
        // A corrupt entry commits fresh instead of crashing.
        val plan = commit(previous = mapOf("w1" to duplicate))
        val shown = cells(plan).filterNotNull()
        assertEquals(shown.size, shown.distinct().size)
    }

    @Test
    fun commitClockStrictlyGrowsPerWidget() {
        val clock = DikcizFrequentCommitClock()
        assertEquals(now, clock.next("w1", now))
        assertEquals(now + 1, clock.next("w1", now))
        assertEquals(now + 2, clock.next("w1", now - minute))
        assertEquals(now, clock.next("w2", now))
    }

    @Test
    fun ct2SplitHoldsFrequentFreshAndColumns() {
        val oldFrequent = mapOf(
            "w1" to FrequentState(
                cells = listOf("com.p1"),
                homeCell = emptyMap(),
                tenure = emptyMap(),
                enteredAtMs = emptyMap(),
            ),
        )
        val newFrequent = mapOf(
            "w1" to FrequentState(
                cells = listOf("com.p2"),
                homeCell = emptyMap(),
                tenure = emptyMap(),
                enteredAtMs = emptyMap(),
            ),
        )
        val fullState = DikcizSurfaceStateStore.State(
            savedAtMs = now, frequent = newFrequent,
        )
        val taskbarOnlyState = DikcizSurfaceStateStore.State(
            savedAtMs = now, frequent = oldFrequent,
        )
        val freshCommit = DikcizSurfaceFreshCommit(
            maxLastUsedMs = now,
            maxInstallMs = 0L,
            eligible = apps.toSet(),
            nowMs = now,
        )
        val columns = mapOf("w1" to 2)
        // Split adoption: taskbar-only state, no Frequent,
        // no fresh consumption, no column recording.
        val split = DikcizSurfaceCoordinator.adoptionFor(
            fullState, taskbarOnlyState, freshCommit,
            columns, fullAdoption = false,
        )
        assertEquals(taskbarOnlyState, split.state)
        assertEquals(oldFrequent, split.state?.frequent)
        assertNull(split.freshCommit)
        assertTrue(split.frequentColumns.isEmpty())
        // The fresh watermark survives the split, so the
        // held commit's swap is still available when it
        // adopts in full — and only then is it consumed.
        val tracker = DikcizSurfaceFreshTracker()
        assertTrue(
            tracker.isFresh(
                now, 0L, apps.toSet(), now - minute,
            ),
        )
        split.freshCommit?.let { tracker.recordAdopted(it) }
        assertTrue(
            tracker.isFresh(
                now, 0L, apps.toSet(), now - minute,
            ),
        )
        val full = DikcizSurfaceCoordinator.adoptionFor(
            fullState, taskbarOnlyState, freshCommit,
            columns, fullAdoption = true,
        )
        assertEquals(fullState, full.state)
        assertEquals(columns, full.frequentColumns)
        tracker.recordAdopted(full.freshCommit!!)
        assertFalse(
            tracker.isFresh(
                now, 0L, apps.toSet(), now - minute,
            ),
        )
    }

    @Test
    fun frequentOnlyChangeIsASideEffectThatSplits() {
        // No score or suggestion change, Frequent changed:
        // the CT-2 landing must still split, never apply
        // the Frequent grid while Home is visible.
        assertTrue(
            DikcizSurfaceCoordinator.sideEffectsChanged(
                scoresChanged = false,
                suggestionsChanged = false,
                frequentChanged = true,
            ),
        )
        assertFalse(
            DikcizSurfaceCoordinator.sideEffectsChanged(
                scoresChanged = false,
                suggestionsChanged = false,
                frequentChanged = false,
            ),
        )
        assertEquals(
            DikcizSurfaceCoordinator.Landing.ApplyTaskbarOnly,
            DikcizSurfaceCoordinator.landingDecision(
                touchDownSinceStart = false,
                sideEffectsChanged = true,
            ),
        )
        assertEquals(
            DikcizSurfaceCoordinator.Landing.HoldPending,
            DikcizSurfaceCoordinator.landingDecision(
                touchDownSinceStart = true,
                sideEffectsChanged = true,
            ),
        )
        // Per-widget keys: swapping widgets or moving a
        // spacer is a visible Frequent change.
        assertTrue(
            DikcizSurfaceCoordinator.frequentKeysChanged(
                mapOf("w1" to listOf("a"), "w2" to listOf("b")),
                mapOf("w1" to listOf("b"), "w2" to listOf("a")),
            ),
        )
        assertTrue(
            DikcizSurfaceCoordinator.frequentKeysChanged(
                mapOf("w1" to listOf("a", "")),
                mapOf("w1" to listOf("", "a")),
            ),
        )
        assertFalse(
            DikcizSurfaceCoordinator.frequentKeysChanged(
                mapOf("w1" to listOf("a", "")),
                mapOf("w1" to listOf("a", "")),
            ),
        )
    }

    @Test
    fun changedFrequentHoldsWhileVisibleEvenWhenIdle() {
        // The non-recents idle ApplyNow case: Home visible
        // (idle or not — idleness is not an input), a
        // displayed grid, a changed candidate. It holds
        // for the return/idle adoption boundary.
        assertTrue(
            DikcizSurfaceCoordinator.frequentChangeMustHold(
                homeVisible = true,
                userInitiated = false,
                displayedFrequentEmpty = false,
                frequentChanged = true,
            ),
        )
        // CT-3 owner edit, CT-0 off-screen, first fill and
        // an unchanged grid may all render.
        assertFalse(
            DikcizSurfaceCoordinator.frequentChangeMustHold(
                homeVisible = true,
                userInitiated = true,
                displayedFrequentEmpty = false,
                frequentChanged = true,
            ),
        )
        assertFalse(
            DikcizSurfaceCoordinator.frequentChangeMustHold(
                homeVisible = false,
                userInitiated = false,
                displayedFrequentEmpty = false,
                frequentChanged = true,
            ),
        )
        assertFalse(
            DikcizSurfaceCoordinator.frequentChangeMustHold(
                homeVisible = true,
                userInitiated = false,
                displayedFrequentEmpty = true,
                frequentChanged = true,
            ),
        )
        assertFalse(
            DikcizSurfaceCoordinator.frequentChangeMustHold(
                homeVisible = true,
                userInitiated = false,
                displayedFrequentEmpty = false,
                frequentChanged = false,
            ),
        )
    }

    @Test
    fun columnsRecordOnlyOnAdoptionNotAtPlan() {
        val widgetId = "w-adopt-columns"
        val eligible = apps.toSet()
        val input = DikcizSurfaceCoordinator.Input(
            visibleSlots = 8,
            dockCount = 8,
            pins = emptyList(),
            eligible = eligible,
            labels = eligible.associateWith { "App $it" },
            lastUsedMs = eligible.associateWith { now - minute },
            components = eligible.associateWith {
                DikcizSurfaceComponents(1.0, 0.0, 0.0, 0.0, 1.0)
            },
            overflowOrder = eligible.sorted(),
            previousState = DikcizSurfaceStateStore.State(),
            fresh = true,
            usageAccess = true,
            anchorPackage = null,
            nowMs = now,
            frequentWidgets = listOf(
                spec(id = widgetId, cells = 6, columns = 2),
            ),
            frequentWidgetIds = setOf(widgetId),
        )
        val plan = DikcizSurfaceCoordinator.commitFrequent(
            input,
            signals = eligible.associateWith {
                SurfaceSignal(0.5, 0.0, 0.0, 0.0)
            },
            frecencyRank = apps.mapIndexed { index, pkg ->
                pkg to index
            }.toMap(),
            anchors = emptySet(),
            taskbarVisible = emptySet(),
            shownOnTaskbarSurface = emptySet(),
            previous = DikcizSurfaceStateStore.State(),
        )
        assertEquals(
            mapOf(widgetId to 2), plan.columnsByWidget,
        )
        // Planning alone records nothing: a held or
        // dropped plan leaves the §5.5 baseline alone.
        assertFalse(
            widgetId in
                DikcizDynamicFrequentRuntime.previousColumns(),
        )
        val split = DikcizSurfaceCoordinator.adoptionFor(
            fullState = null,
            taskbarOnlyState = null,
            freshCommit = null,
            frequentColumns = plan.columnsByWidget,
            fullAdoption = false,
        )
        DikcizDynamicFrequentRuntime
            .recordColumns(split.frequentColumns)
        assertFalse(
            widgetId in
                DikcizDynamicFrequentRuntime.previousColumns(),
        )
        val full = DikcizSurfaceCoordinator.adoptionFor(
            fullState = null,
            taskbarOnlyState = null,
            freshCommit = null,
            frequentColumns = plan.columnsByWidget,
            fullAdoption = true,
        )
        DikcizDynamicFrequentRuntime
            .recordColumns(full.frequentColumns)
        assertEquals(
            2,
            DikcizDynamicFrequentRuntime
                .previousColumns()[widgetId],
        )
    }

    @Test
    fun staticModeDedupesAgainstNothingBySpec() {
        // §5.3/§5.5 dedupe against the taskbar only;
        // static has no dock row and the chrome shortcut
        // row (present in every mode) is not the taskbar.
        assertEquals(
            emptyList<String>(),
            DikcizSurfaceCoordinator.frequentDockVisible(
                DikcizDockMode.Static,
                listOf("com.p1", "com.p2"),
            ),
        )
        assertEquals(
            listOf("com.p1", "com.p2"),
            DikcizSurfaceCoordinator.frequentDockVisible(
                DikcizDockMode.Predictive,
                listOf("com.p1", "com.p2"),
            ),
        )
        assertEquals(
            listOf("com.p1"),
            DikcizSurfaceCoordinator.frequentDockVisible(
                DikcizDockMode.Frecency,
                listOf("com.p1"),
            ),
        )
        // So in static mode pins lead (§5.2) and no app
        // is left out for sitting in the shortcut row.
        val plan = commit(
            pins = listOf("com.p1"),
            anchors = emptySet(),
            taskbarVisible = emptySet(),
        )
        assertEquals("com.p1", cells(plan)[0])
        assertEquals(
            WhyPlace.FREQUENT_PIN,
            plan.widgets.getValue("w1").cells[0].place,
        )
        assertTrue("com.p2" in cells(plan))
    }

    @Test
    fun newLabelOnlyOnTheNewInstallCell() {
        val install = NewInstall(
            packageName = "com.new",
            installedAtMs = now - 10 * minute,
            launches = 0,
        )
        val eligible = (apps + "com.new").toSet()
        // Small widget: fewer than 5 unpinned cells, so
        // there is no new-install cell even when the app
        // earns a cell on utility.
        val smallUtility = apps.mapIndexed { index, pkg ->
            pkg to (16 - index) / 32.0
        }.toMap() + ("com.new" to 1.0)
        val small = commit(
            widgets = listOf(spec(cells = 4)),
            eligible = eligible,
            utility = smallUtility,
            newInstalls = listOf(install),
        )
        val smallCell = small.widgets.getValue("w1").cells
            .first { it.packageName == "com.new" }
        assertFalse(smallCell.place == WhyPlace.FREQUENT_NEW)
        assertFalse(
            smallCell.reason?.reason == WhyReason.NEW_INSTALL,
        )
        // Already on the grid away from the last cell:
        // protected, but not the new-install cell.
        val previous = mapOf(
            "w1" to FrequentState(
                cells = listOf(
                    "com.p1", "com.p2", "com.new",
                    "com.p3", "com.p4", "com.p5",
                ),
                homeCell = emptyMap(),
                tenure = emptyMap(),
                enteredAtMs = emptyMap(),
            ),
        )
        val middle = commit(
            eligible = eligible,
            utility = smallUtility + ("com.new" to 0.0),
            newInstalls = listOf(install),
            previous = previous,
            fresh = false,
        )
        val middleCell = middle.widgets.getValue("w1")
            .cells[2]
        assertEquals("com.new", middleCell.packageName)
        assertEquals(WhyPlace.FREQUENT, middleCell.place)
        assertFalse(
            middleCell.reason?.reason == WhyReason.NEW_INSTALL,
        )
        // Last cell but pins leave fewer than 5 unpinned
        // cells: still not the new-install cell.
        val pinnedPrevious = mapOf(
            "w1" to FrequentState(
                cells = listOf(
                    "com.p1", "com.p2", "com.p3",
                    "com.p4", "com.p5", "com.new",
                ),
                homeCell = emptyMap(),
                tenure = emptyMap(),
                enteredAtMs = emptyMap(),
            ),
        )
        val pinned = commit(
            eligible = eligible,
            pins = listOf("com.p1", "com.p2"),
            utility = smallUtility + ("com.new" to 0.0),
            newInstalls = listOf(install),
            previous = pinnedPrevious,
            fresh = false,
        )
        val lastCell = pinned.widgets.getValue("w1")
            .cells.last()
        assertEquals("com.new", lastCell.packageName)
        assertFalse(lastCell.place == WhyPlace.FREQUENT_NEW)
        assertFalse(
            lastCell.reason?.reason == WhyReason.NEW_INSTALL,
        )
    }

    @Test
    fun fqInvariantsAcrossRandomReturns() {
        val random = Random(20261224)
        var previous: Map<String, FrequentState> = emptyMap()
        var eligible = apps.toSet()
        var at = now
        repeat(200) {
            at += minute
            // Occasional uninstall / reinstall.
            if (random.nextInt(20) == 0) {
                eligible = if (eligible.size > 8) {
                    eligible - eligible.random(random)
                } else {
                    apps.toSet()
                }
            }
            val taskbar = eligible.shuffled(random)
                .take(random.nextInt(0, 6)).toSet()
            val before = previous["w1"]?.cells ?: emptyList()
            val plan = commit(
                eligible = eligible,
                pins = listOf("com.p1", "com.p2"),
                anchors = setOf("com.p1"),
                taskbarVisible = taskbar,
                previous = previous,
                nowMs = at,
                fresh = random.nextBoolean(),
            )
            val widget = plan.widgets.getValue("w1")
            val shown = widget.cells.mapNotNull { it.packageName }
            // FQ-I2 budget, FQ-I3 no dup / eligible only,
            // FQ-I5 pin holds its leading cell.
            assertTrue(widget.countedChanges <= 2)
            assertEquals(shown.size, shown.distinct().size)
            assertTrue(shown.all { it in eligible })
            if ("com.p2" in eligible) {
                assertEquals("com.p2", widget.cells[0].packageName)
            }
            // FQ-I1: an app on the grid before and after
            // keeps its cell (N and pins never change here).
            before.forEachIndexed { index, pkg ->
                if (pkg != null && pkg in shown) {
                    assertEquals(
                        pkg, widget.cells[index].packageName,
                    )
                }
            }
            previous = plan.frequentState
        }
    }
}
