package org.fossify.home.dikciz

import kotlin.math.max
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * FB1 dynamic Frequent invariants (amendment v2 §5.6): FQ-I1 to
 * FQ-I5 over seeded random commits in four mixes, plus targeted
 * budget, assignment, swap-threshold and new-install cases.
 * Exact behavior is pinned separately by the golden vectors.
 * FQ-I6 (pure, no Android imports) is checked by grep in the
 * gate record.
 */
class DikcizFrequentRankerTest {

    private val pool = (0 until 26).map { "p" + it.toString().padStart(2, '0') }

    private fun input(
        cells: Int = 8,
        pins: List<String> = emptyList(),
        eligible: Set<String> = pool.toSet(),
        taskbarVisible: Set<String> = emptySet(),
        utility: Map<String, Double> = pool.associateWith { 0.5 },
        frecencyRank: Map<String, Int> =
            pool.withIndex().associate { it.value to it.index },
        lastUsedMs: Map<String, Long> = emptyMap(),
        newInstall: String? = null,
        nowMs: Long = 0L,
        fresh: Boolean = true,
    ) = FrequentInput(
        cells, pins, eligible, taskbarVisible, utility,
        frecencyRank, lastUsedMs, newInstall, nowMs, fresh,
    )

    private fun state(
        cells: List<String?>,
        homeCell: Map<String, Int> = emptyMap(),
        tenure: Map<String, Int> = emptyMap(),
        enteredAtMs: Map<String, Long> = emptyMap(),
    ) = FrequentState(cells, homeCell, tenure, enteredAtMs)

    /** Effective leading pins (§5.2): eligible, deduped, at most N−3. */
    private fun effectivePins(input: FrequentInput): List<String> =
        input.pins.filter { it in input.eligible }.distinct()
            .take(max(0, input.cells - 3))

    private fun assertCommonInvariants(
        input: FrequentInput,
        commit: FrequentCommit,
    ) {
        assertEquals(max(0, input.cells), commit.state.cells.size)
        // FQ-I3: no app twice, no ineligible app.
        val shown = commit.state.cells.filterNotNull()
        assertEquals(shown.size, shown.toSet().size)
        assertTrue(shown.all { it in input.eligible })
        // FQ-I5: pins hold exactly their leading cells.
        val pins = effectivePins(input)
        assertEquals(pins, commit.state.cells.take(pins.size))
        // FQ-I2: at most 2 counted changes.
        assertTrue(commit.countedChanges in 0..DikcizFrequentRanker.CHANGE_BUDGET)
        assertTrue(commit.countedChanges <= commit.changedCells.size)
        // Carried bookkeeping only names shown apps (homes excepted:
        // stale homes of apps off the grid are the point).
        assertEquals(shown.toSet(), commit.state.tenure.keys)
        assertTrue(commit.state.enteredAtMs.keys.all { it in shown })
        assertTrue(
            commit.state.homeCell.values.all { it in commit.state.cells.indices },
        )
    }

    @Test
    fun invariantsHoldOverSeededRandomCommits() {
        // FB1 as built: N = 1 to 8, seed and sequence
        // unchanged so this stays the original evidence.
        assertEquals(2_000, runSeededCommits(maxCells = 8, seed = 20261223))
    }

    /**
     * P4-T1a (NEXT-QUEUE-V3 §9.3): the same four mixes and
     * invariants with N = 1 to 12, for the 4 × 3 Shape A
     * grid. Initial cell counts cover every N in 1..12
     * across the sequences; resizes land anywhere in
     * 1..12, including across the old 8-cell ceiling.
     */
    @Test
    fun invariantsHoldOverSeededRandomCommitsUpToTwelveCells() {
        assertEquals(
            2_000,
            runSeededCommits(maxCells = 12, seed = 20261224),
        )
    }

    private fun runSeededCommits(maxCells: Int, seed: Int): Int {
        val rng = Random(seed)
        var commits = 0
        // Four mixes (§11.3 test 2), 500 commits each.
        for (mix in 0 until 4) {
            for (sequence in 0 until 20) {
                var cellCount = 1 + (sequence + mix) % maxCells
                var pins = pool.take((sequence + mix) % 4)
                var eligible = pool.take(22).toSet()
                val lastUsed = mutableMapOf<String, Long>()
                var now = 0L
                var state: FrequentState? = null
                var prevCells: List<String?>? = null
                var prevPins: List<String>? = null
                repeat(25) { step ->
                    now += rng.nextLong(1, 3_600_000)
                    val fresh = rng.nextDouble() < 0.85
                    if (fresh) {
                        repeat(rng.nextInt(1, 6)) {
                            val pkg = pool[rng.nextInt(22)]
                            lastUsed[pkg] = now - rng.nextLong(0, 500_000)
                        }
                    }
                    var newInstall: String? = null
                    when (mix) {
                        // Install burst: new apps keep arriving.
                        1 -> if (rng.nextDouble() < 0.5) {
                            val pkg = pool[22 + rng.nextInt(4)]
                            eligible = eligible + pkg
                            newInstall = pkg
                        }
                        // Pin edits.
                        2 -> if (rng.nextDouble() < 0.4) {
                            pins = pool.shuffled(rng).take(rng.nextInt(0, 6))
                        }
                        // Uninstalls and reinstalls.
                        3 -> when (rng.nextInt(5)) {
                            0 -> eligible = eligible - pool[rng.nextInt(26)]
                            1 -> eligible = eligible + pool[rng.nextInt(26)]
                            else -> Unit
                        }
                        else -> Unit
                    }
                    if (rng.nextDouble() < 0.08) {
                        cellCount = 1 + rng.nextInt(maxCells)
                    }
                    val taskbar = pool.shuffled(rng)
                        .take(rng.nextInt(0, 9))
                        .filter { it in eligible }
                        .toSet()
                    if (newInstall != null && newInstall in taskbar) {
                        newInstall = null
                    }
                    val current = input(
                        cells = cellCount,
                        pins = pins,
                        eligible = eligible,
                        taskbarVisible = taskbar,
                        utility = pool.associateWith { rng.nextDouble() },
                        frecencyRank = pool.shuffled(rng).withIndex()
                            .associate { it.value to it.index },
                        lastUsedMs = lastUsed.toMap(),
                        newInstall = newInstall,
                        nowMs = now,
                        fresh = fresh,
                    )
                    val commit = DikcizFrequentRanker.commit(state, current)
                    commits++
                    assertCommonInvariants(current, commit)
                    val cellsNow = commit.state.cells
                    // changedCells is exactly the visible diff.
                    val expectedChanged = cellsNow.indices.filter {
                        cellsNow[it] != prevCells?.getOrNull(it)
                    }.toSet()
                    assertEquals("mix $mix step $step", expectedChanged, commit.changedCells)
                    // FQ-I1: a retained app keeps its cell, except
                    // on a change of N or a pin edit.
                    if (
                        prevCells != null &&
                        prevCells.size == cellsNow.size &&
                        prevPins == effectivePins(current)
                    ) {
                        for ((index, pkg) in prevCells.withIndex()) {
                            if (pkg != null && pkg in cellsNow) {
                                assertEquals(
                                    "FQ-I1 mix $mix step $step $pkg moved",
                                    index,
                                    cellsNow.indexOf(pkg),
                                )
                            }
                        }
                    }
                    state = commit.state
                    prevCells = cellsNow
                    prevPins = effectivePins(current)
                }
            }
        }
        return commits
    }

    @Test
    fun fourAppsEnteringTaskbarChangeTwoCellsNowRestNextReturn() {
        val apps = listOf("a", "b", "c", "d", "e", "f", "g", "h", "i", "j", "k", "l")
        val utility = apps.withIndex().associate { it.value to 0.90 - it.index * 0.01 }
        val first = DikcizFrequentRanker.commit(
            null,
            input(eligible = apps.toSet(), utility = utility, nowMs = 0L),
        )
        assertEquals(apps.take(8), first.state.cells)
        assertEquals(0, first.countedChanges)

        val dedupe = input(
            eligible = apps.toSet(),
            taskbarVisible = setOf("a", "b", "c", "d"),
            utility = utility,
            lastUsedMs = mapOf("a" to 100L, "b" to 200L, "c" to 300L, "d" to 400L),
            nowMs = 1_000L,
        )
        // Least recently used duplicates go first; budget is 2.
        val second = DikcizFrequentRanker.commit(first.state, dedupe)
        assertEquals(
            listOf("i", "j", "c", "d", "e", "f", "g", "h"),
            second.state.cells,
        )
        assertEquals(2, second.countedChanges)
        assertEquals(setOf(0, 1), second.changedCells)

        val third = DikcizFrequentRanker.commit(
            second.state,
            dedupe.copy(nowMs = 2_000L),
        )
        assertEquals(
            listOf("i", "j", "k", "l", "e", "f", "g", "h"),
            third.state.cells,
        )
        assertEquals(2, third.countedChanges)
    }

    @Test
    fun assignmentHonoursHomeCellOverEarlierFreeCell() {
        // c's home is the later free cell; d takes the earlier one.
        val commit = DikcizFrequentRanker.commit(
            state(listOf(null, null, "x", "y", "z"), homeCell = mapOf("c" to 1)),
            input(
                cells = 5,
                eligible = setOf("x", "y", "z", "c", "d"),
                utility = mapOf("c" to 0.9, "d" to 0.8, "x" to 0.5, "y" to 0.5, "z" to 0.5),
                fresh = false,
            ),
        )
        assertEquals(listOf("d", "c", "x", "y", "z"), commit.state.cells)
        assertEquals(0, commit.countedChanges)
    }

    @Test
    fun homeBonusDecidesWhoIsPickedForAFreeCell() {
        // c (0.86 + 0.05 home bonus) beats d (0.90) for cell 0.
        val commit = DikcizFrequentRanker.commit(
            state(listOf(null, "x", "y", "z", "w"), homeCell = mapOf("c" to 0)),
            input(
                cells = 5,
                eligible = setOf("x", "y", "z", "w", "c", "d"),
                utility = mapOf(
                    "c" to 0.86, "d" to 0.90,
                    "x" to 0.5, "y" to 0.5, "z" to 0.5, "w" to 0.5,
                ),
                fresh = false,
            ),
        )
        assertEquals(listOf("c", "x", "y", "z", "w"), commit.state.cells)
    }

    @Test
    fun pickNewInstallOrderAndLimits() {
        val minute = 60_000L
        val now = 1_000 * minute
        // Never-opened first, then newest; an opened newer app loses.
        assertEquals(
            "new-never",
            DikcizFrequentRanker.pickNewInstall(
                listOf(
                    NewInstall("old-never", now - 100 * minute, 0),
                    NewInstall("new-opened", now - minute, 1),
                    NewInstall("new-never", now - 2 * minute, 0),
                ),
                now,
                emptySet(),
            ),
        )
        // Exactly 114 minutes old is no longer under the limit.
        assertEquals(
            null,
            DikcizFrequentRanker.pickNewInstall(
                listOf(NewInstall("a", now - 114 * minute, 0)),
                now,
                emptySet(),
            ),
        )
        assertEquals(
            "a",
            DikcizFrequentRanker.pickNewInstall(
                listOf(NewInstall("a", now - 114 * minute + 1, 3)),
                now,
                emptySet(),
            ),
        )
        // 4 launches, on the taskbar, and future installs are out.
        assertEquals(
            null,
            DikcizFrequentRanker.pickNewInstall(
                listOf(
                    NewInstall("a", now - minute, 4),
                    NewInstall("b", now - minute, 0),
                    NewInstall("c", now + minute, 0),
                ),
                now,
                setOf("b"),
            ),
        )
    }

    @Test
    fun pinsHoldLeadingCellsCappedAndUncounted() {
        val commit = DikcizFrequentRanker.commit(
            state(listOf("a", "b", "c", "d", "e", "f")),
            input(
                cells = 6,
                pins = listOf("p1", "p2", "p3", "p4", "p5"),
                eligible = setOf("a", "b", "c", "d", "e", "f", "p1", "p2", "p3", "p4", "p5"),
                fresh = false,
            ),
        )
        // At most N−3 = 3 pins lead; the rest stay off the grid.
        assertEquals(listOf("p1", "p2", "p3", "d", "e", "f"), commit.state.cells)
        assertEquals(0, commit.countedChanges)
        assertEquals(setOf(0, 1, 2), commit.changedCells)
    }

    @Test
    fun displacedAppCannotReturnInSameCommit() {
        // FQ-I4: p1 displaces a; the empty cell refills with g,
        // not with a, even though a has the highest utility.
        val commit = DikcizFrequentRanker.commit(
            state(listOf("a", null, "c", "d", "e", "f")),
            input(
                cells = 6,
                pins = listOf("p1"),
                eligible = setOf("a", "c", "d", "e", "f", "g", "p1"),
                utility = mapOf("a" to 0.99, "g" to 0.10),
                fresh = false,
            ),
        )
        assertEquals(listOf("p1", "g", "c", "d", "e", "f"), commit.state.cells)
    }

    @Test
    fun pinOnTaskbarIsExemptFromDedupe() {
        val commit = DikcizFrequentRanker.commit(
            state(listOf("p1", "a", "b", "c", "d")),
            input(
                cells = 5,
                pins = listOf("p1"),
                eligible = setOf("p1", "a", "b", "c", "d", "e"),
                taskbarVisible = setOf("p1", "a"),
                utility = mapOf("e" to 0.9),
                nowMs = 1_000L,
            ),
        )
        assertEquals(listOf("p1", "e", "b", "c", "d"), commit.state.cells)
        assertEquals(1, commit.countedChanges)
    }

    @Test
    fun newInstallTakesLastCellAndCountsOnce() {
        val prev = state(listOf("a", "b", "c", "d", "e"))
        val eligible = setOf("a", "b", "c", "d", "e", "new")
        val placed = DikcizFrequentRanker.commit(
            prev,
            input(cells = 5, eligible = eligible, newInstall = "new", nowMs = 1_000L),
        )
        assertEquals(listOf("a", "b", "c", "d", "new"), placed.state.cells)
        assertEquals(1, placed.countedChanges)
        assertEquals(setOf(4), placed.changedCells)

        // Not fresh: no placement.
        val stale = DikcizFrequentRanker.commit(
            prev,
            input(
                cells = 5, eligible = eligible, newInstall = "new",
                nowMs = 1_000L, fresh = false,
            ),
        )
        assertEquals(listOf("a", "b", "c", "d", "e"), stale.state.cells)

        // Fewer than 5 unpinned cells: no install cell.
        val pinned = DikcizFrequentRanker.commit(
            state(listOf("p1", "b", "c", "d", "e")),
            input(
                cells = 5, pins = listOf("p1"),
                eligible = eligible + "p1", newInstall = "new", nowMs = 1_000L,
            ),
        )
        assertEquals(listOf("p1", "b", "c", "d", "e"), pinned.state.cells)

        // On the taskbar or ineligible: never placed, even if passed.
        val onTaskbar = DikcizFrequentRanker.commit(
            prev,
            input(
                cells = 5, eligible = eligible, newInstall = "new",
                taskbarVisible = setOf("new"), nowMs = 1_000L,
            ),
        )
        assertEquals(listOf("a", "b", "c", "d", "e"), onTaskbar.state.cells)
        val ineligible = DikcizFrequentRanker.commit(
            prev,
            input(
                cells = 5, eligible = eligible - "new",
                newInstall = "new", nowMs = 1_000L,
            ),
        )
        assertEquals(listOf("a", "b", "c", "d", "e"), ineligible.state.cells)
    }

    @Test
    fun newInstallAlreadyOnGridIsProtectedFromSwap() {
        val commit = DikcizFrequentRanker.commit(
            state(
                listOf("a", "b", "c", "d", "new"),
                enteredAtMs = mapOf(
                    "a" to 0L, "b" to 0L, "c" to 0L, "d" to 0L, "new" to 0L,
                ),
            ),
            input(
                cells = 5,
                eligible = setOf("a", "b", "c", "d", "new", "z"),
                utility = mapOf(
                    "a" to 0.10, "b" to 0.10, "c" to 0.10,
                    "d" to 0.10, "new" to 0.01, "z" to 0.99,
                ),
                newInstall = "new",
                nowMs = 3_600_000L,
            ),
        )
        // z swaps out a, not the protected new install.
        assertEquals(listOf("z", "b", "c", "d", "new"), commit.state.cells)
        assertEquals(1, commit.countedChanges)
    }

    @Test
    fun swapThresholdIsStrictAndWidensForRecentArrivals() {
        val prev = state(
            listOf("a", "b", "c", "d", "e"),
            enteredAtMs = mapOf("a" to 0L, "b" to 0L, "c" to 0L, "d" to 0L, "e" to 0L),
        )
        val eligible = setOf("a", "b", "c", "d", "e", "z")
        fun commitWith(zUtility: Double, prevState: FrequentState, nowMs: Long) =
            DikcizFrequentRanker.commit(
                prevState,
                input(
                    cells = 5,
                    eligible = eligible,
                    utility = mapOf(
                        "a" to 0.50, "b" to 0.60, "c" to 0.70,
                        "d" to 0.80, "e" to 0.90, "z" to zUtility,
                    ),
                    nowMs = nowMs,
                ),
            )
        val hour = 3_600_000L
        // Exactly at 0.50 × 1.10 + 0.02: no swap. Just above: swap.
        assertEquals(
            listOf("a", "b", "c", "d", "e"),
            commitWith(0.57, prev, hour).state.cells,
        )
        assertEquals(
            listOf("z", "b", "c", "d", "e"),
            commitWith(0.571, prev, hour).state.cells,
        )
        // a arrived 5 minutes ago: margin is 1.20, threshold 0.62.
        val recent = prev.copy(
            enteredAtMs = prev.enteredAtMs + ("a" to hour - 5 * 60_000L),
        )
        assertEquals(
            listOf("a", "b", "c", "d", "e"),
            commitWith(0.60, recent, hour).state.cells,
        )
        assertEquals(
            listOf("z", "b", "c", "d", "e"),
            commitWith(0.621, recent, hour).state.cells,
        )
        // Exactly 10 minutes ago is no longer recent.
        val tenMinutes = prev.copy(
            enteredAtMs = prev.enteredAtMs + ("a" to hour - 600_000L),
        )
        assertEquals(
            listOf("z", "b", "c", "d", "e"),
            commitWith(0.571, tenMinutes, hour).state.cells,
        )
        // An app that entered at this very timestamp is not a victim.
        val justEntered = prev.copy(
            enteredAtMs = prev.enteredAtMs + ("a" to hour),
        )
        assertEquals(
            listOf("a", "b", "c", "d", "e"),
            commitWith(0.60, justEntered, hour).state.cells,
        )
    }

    @Test
    fun swapPrefersCandidatesHomeCellWhenItBeatsThreshold() {
        val prev = state(
            listOf("a", "b", "c", "d", "e"),
            homeCell = mapOf("z" to 2),
            enteredAtMs = mapOf("a" to 0L, "b" to 0L, "c" to 0L, "d" to 0L, "e" to 0L),
        )
        val eligible = setOf("a", "b", "c", "d", "e", "z")
        fun commitWith(zUtility: Double) = DikcizFrequentRanker.commit(
            prev,
            input(
                cells = 5,
                eligible = eligible,
                utility = mapOf(
                    "a" to 0.10, "b" to 0.20, "c" to 0.30,
                    "d" to 0.40, "e" to 0.50, "z" to zUtility,
                ),
                nowMs = 3_600_000L,
            ),
        )
        // z beats c's threshold (0.35): takes its home cell.
        assertEquals(
            listOf("a", "b", "z", "d", "e"),
            commitWith(0.40).state.cells,
        )
        // z beats only a's threshold (0.13): takes a's cell.
        assertEquals(
            listOf("z", "b", "c", "d", "e"),
            commitWith(0.34).state.cells,
        )
    }

    @Test
    fun notFreshRefillsEmptiesButNeverDedupesOrSwaps() {
        val commit = DikcizFrequentRanker.commit(
            state(listOf(null, "b", "c", "d", "e")),
            input(
                cells = 5,
                eligible = setOf("b", "c", "d", "e", "f", "z"),
                taskbarVisible = setOf("b"),
                utility = mapOf("f" to 0.90, "z" to 0.99, "b" to 0.01),
                nowMs = 1_000L,
                fresh = false,
            ),
        )
        // The empty cell refills with the best candidate; the
        // duplicate b stays and no swap happens.
        assertEquals(listOf("z", "b", "c", "d", "e"), commit.state.cells)
        assertEquals(0, commit.countedChanges)
    }

    @Test
    fun dedupeWithNoCandidatesLeavesDuplicateInPlace() {
        val commit = DikcizFrequentRanker.commit(
            state(listOf("a", "b", "c", "d", "e")),
            input(
                cells = 5,
                eligible = setOf("a", "b", "c", "d", "e"),
                taskbarVisible = setOf("a", "b"),
                lastUsedMs = mapOf("a" to 100L, "b" to 200L),
                nowMs = 1_000L,
            ),
        )
        assertEquals(listOf("a", "b", "c", "d", "e"), commit.state.cells)
        assertEquals(0, commit.countedChanges)
        assertEquals(emptySet<Int>(), commit.changedCells)
    }

    @Test
    fun resizePacksInOrderAndForgetsHomesAndTenure() {
        val prev = state(
            listOf("a", "b", "c", "d", "e", "f", "g", "h"),
            homeCell = mapOf("a" to 0, "h" to 7),
            tenure = mapOf("a" to 5, "b" to 5),
            enteredAtMs = mapOf("a" to 123L),
        )
        val eligible = setOf("a", "b", "c", "d", "e", "f", "g", "h")
        val shrunk = DikcizFrequentRanker.commit(
            prev,
            input(cells = 5, eligible = eligible, fresh = false, nowMs = 1_000L),
        )
        assertEquals(listOf("a", "b", "c", "d", "e"), shrunk.state.cells)
        assertEquals(emptyMap<String, Int>(), shrunk.state.homeCell)
        assertTrue(shrunk.state.tenure.values.all { it == 1 })
        assertEquals(123L, shrunk.state.enteredAtMs["a"])
        assertEquals(0, shrunk.countedChanges)
        assertEquals(emptySet<Int>(), shrunk.changedCells)

        val grown = DikcizFrequentRanker.commit(
            shrunk.state,
            input(
                cells = 8,
                eligible = eligible,
                utility = mapOf("f" to 0.3, "g" to 0.2, "h" to 0.1),
                fresh = false,
                nowMs = 2_000L,
            ),
        )
        assertEquals(
            listOf("a", "b", "c", "d", "e", "f", "g", "h"),
            grown.state.cells,
        )
        assertEquals(0, grown.countedChanges)
        assertEquals(setOf(5, 6, 7), grown.changedCells)
    }

    @Test
    fun ineligibleRemovalRefillsUncounted() {
        val commit = DikcizFrequentRanker.commit(
            state(listOf("a", "b", "c", "d", "e")),
            input(
                cells = 5,
                eligible = setOf("b", "c", "d", "e", "f"),
                utility = mapOf("f" to 0.01),
                nowMs = 1_000L,
            ),
        )
        assertEquals(listOf("f", "b", "c", "d", "e"), commit.state.cells)
        assertEquals(0, commit.countedChanges)
        assertEquals(setOf(0), commit.changedCells)
    }

    @Test
    fun homeCellEarnedAfterThreeCommitsExceptNewInstall() {
        val eligible = setOf("a", "b", "c", "d", "e")
        val utility = mapOf(
            "a" to 0.9, "b" to 0.8, "c" to 0.7, "d" to 0.6, "e" to 0.5,
        )
        var current: FrequentState? = null
        repeat(3) { step ->
            val commit = DikcizFrequentRanker.commit(
                current,
                input(
                    cells = 5, eligible = eligible, utility = utility,
                    nowMs = step * 1_000L, fresh = false,
                ),
            )
            current = commit.state
            if (step < 2) {
                assertEquals(emptyMap<String, Int>(), current.homeCell)
            }
        }
        assertEquals(
            mapOf("a" to 0, "b" to 1, "c" to 2, "d" to 3, "e" to 4),
            current!!.homeCell,
        )

        // The new install never earns a home while it is one.
        val prev = state(
            listOf("a", "b", "c", "d", "new"),
            tenure = mapOf("a" to 2, "b" to 2, "c" to 2, "d" to 2, "new" to 2),
        )
        val withNew = DikcizFrequentRanker.commit(
            prev,
            input(
                cells = 5,
                eligible = eligible + "new",
                utility = utility,
                newInstall = "new",
                nowMs = 10_000L,
                fresh = false,
            ),
        )
        assertEquals(3, withNew.state.tenure["new"])
        assertTrue("new" !in withNew.state.homeCell)
        assertEquals(0, withNew.state.homeCell["a"])

        val afterNew = DikcizFrequentRanker.commit(
            withNew.state,
            input(
                cells = 5,
                eligible = eligible + "new",
                utility = utility,
                nowMs = 11_000L,
                fresh = false,
            ),
        )
        assertEquals(4, afterNew.state.homeCell["new"])
    }

    @Test
    fun zeroUtilityStillFillsAndSmallGridsDoNotCrash() {
        // No U > 0 floor on Frequent: rank order fills the grid.
        val filled = DikcizFrequentRanker.commit(
            null,
            input(
                cells = 3,
                eligible = setOf("a", "b", "c", "d"),
                utility = emptyMap(),
                frecencyRank = mapOf("d" to 0, "c" to 1, "b" to 2, "a" to 3),
                fresh = false,
            ),
        )
        assertEquals(listOf("d", "c", "b"), filled.state.cells)
        assertEquals(0, filled.countedChanges)

        // N = 1: no pin fits (cap N−3), best utility wins.
        val single = DikcizFrequentRanker.commit(
            null,
            input(
                cells = 1,
                pins = listOf("a"),
                eligible = setOf("a", "b"),
                utility = mapOf("a" to 0.1, "b" to 0.9),
                fresh = false,
            ),
        )
        assertEquals(listOf("b"), single.state.cells)

        val empty = DikcizFrequentRanker.commit(
            null,
            input(cells = 0, eligible = setOf("a"), fresh = false),
        )
        assertEquals(emptyList<String?>(), empty.state.cells)
        assertEquals(0, empty.countedChanges)
    }

    @Test
    fun duplicateAndIneligiblePinsAreIgnored() {
        val commit = DikcizFrequentRanker.commit(
            null,
            input(
                cells = 8,
                pins = listOf("x", "x", "a", "a"),
                eligible = setOf("a", "b", "c", "d", "e", "f", "g", "h"),
                utility = mapOf(
                    "b" to 0.9, "c" to 0.8, "d" to 0.7, "e" to 0.6,
                    "f" to 0.5, "g" to 0.4, "h" to 0.3, "a" to 0.1,
                ),
                fresh = false,
            ),
        )
        assertEquals(
            listOf("a", "b", "c", "d", "e", "f", "g", "h"),
            commit.state.cells,
        )
    }
}
