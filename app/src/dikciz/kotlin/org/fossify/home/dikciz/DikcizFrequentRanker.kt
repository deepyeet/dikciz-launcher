package org.fossify.home.dikciz

import kotlin.math.max

/**
 * Dynamic Frequent ranker (FB1, DESIGN-AMENDMENT-TASKBAR-FREQUENT
 * v2 §5). Pure Kotlin: no Android types, no clock, no I/O
 * (FQ-I6), and nothing calls this yet — SURF-F wires it to the
 * native Suggestions widget with `ranking: "dynamic"`. The HTML
 * `frecency-apps` widget is untouched by this design (G-6).
 *
 * The grid is stable: an app never moves while it stays (FQ-I1),
 * and at most [DikcizFrequentRanker.CHANGE_BUDGET] counted cells
 * change per return home (FQ-I2), dedupe against the taskbar and
 * the new-install cell included. Leading cells hold pins that did
 * not fit as taskbar anchors; the last cell can hold a new
 * install. Reference: `fq_commit` in `sim/surfaces_v2_sim.py`;
 * the golden vectors in `surface-golden-vectors-v1.json` pin the
 * exact behavior.
 */

/**
 * Carried grid state for one widget. [cells] holds one entry per
 * cell (`null` = empty, never a placeholder app); [homeCell]
 * remembers the cell an app held for
 * [DikcizFrequentRanker.HOME_TENURE] commits in a row, including
 * apps currently off the grid; [tenure] counts consecutive
 * commits in the current cell; [enteredAtMs] is when each shown
 * app entered its cell (absent = long ago).
 */
internal data class FrequentState(
    val cells: List<String?>,
    val homeCell: Map<String, Int>,
    val tenure: Map<String, Int>,
    val enteredAtMs: Map<String, Long>,
)

/**
 * One commit's inputs. Only eligible apps appear anywhere:
 * hidden packages never enter [eligible], [pins], [utility] or
 * [newInstall]. [pins] are the eligible pins after the taskbar's
 * anchors, in pin order; [taskbarVisible] is every app visible
 * on the taskbar, for dedupe (§5.3 step 3). [newInstall] is
 * passed only when it is not on the taskbar. [fresh] means a new
 * use or a new install since the last commit; without it there
 * is no dedupe, no new-install placement and no swap, though
 * empty cells still refill.
 */
internal data class FrequentInput(
    /** Cell count N of the widget, 1–8. */
    val cells: Int,
    val pins: List<String>,
    val eligible: Set<String>,
    val taskbarVisible: Set<String>,
    val utility: Map<String, Double>,
    /** 0 = best; absent reads as 999 in tie-breaks. */
    val frecencyRank: Map<String, Int>,
    val lastUsedMs: Map<String, Long>,
    val newInstall: String?,
    val nowMs: Long,
    val fresh: Boolean,
)

/**
 * Result of one commit. [changedCells] is every cell whose
 * occupant differs from the previous state (a missing previous
 * cell reads as empty), exceptions included — it is what a
 * renderer would repaint. [countedChanges] is the §5.3 budget
 * accounting over visible changes only: a new-install placement,
 * a dedupe replacement that actually replaced, and each swap
 * count once; removals of ineligible apps, pin edits, a change
 * of N and first fills of empty cells do not. It never exceeds
 * [DikcizFrequentRanker.CHANGE_BUDGET] (FQ-I2).
 */
internal data class FrequentCommit(
    val state: FrequentState,
    val changedCells: Set<Int>,
    val countedChanges: Int,
)

/** One install candidate for [DikcizFrequentRanker.pickNewInstall]. */
internal data class NewInstall(
    val packageName: String,
    val installedAtMs: Long,
    val launches: Int,
)

internal object DikcizFrequentRanker {

    /** Counted cells that may change per return home (§5.3). */
    const val CHANGE_BUDGET = 2

    /** Swap margin: `U > U(old) × 1.10 + EPS`. */
    const val MARGIN = 0.10

    /** Swap margin against an app that arrived recently. */
    const val MARGIN_NEW = 0.20

    /** "Arrived recently" window for [MARGIN_NEW]. */
    const val NEW_MS = 10 * 60_000L

    /** Candidate-order bonus when its home cell is being filled. */
    const val HOME_BONUS = 0.05

    /** Consecutive commits in one cell that make it a home cell. */
    const val HOME_TENURE = 3

    /** Absolute part of the swap threshold. */
    const val EPS = 0.02

    /** Unpinned cells needed before a new install gets a cell. */
    const val MIN_CELLS_FOR_INSTALL = 5

    private const val ABSENT_RANK = 999

    // §5.4: shown while under 114 minutes old (rep-17)
    // and launched fewer than 4 times. Values come from
    // DikcizNewInstallPolicy (NS-5), unchanged.
    private const val NEW_INSTALL_MAX_AGE_MS =
        (DikcizNewInstallPolicy.FREQUENT_WINDOW_MINUTES *
            60_000.0).toLong()
    private const val NEW_INSTALL_MAX_LAUNCHES =
        DikcizNewInstallPolicy.MAX_BOOSTED_LAUNCHES + 1

    /**
     * §5.3 commit, step for step. [prev] is the state carried
     * from the last commit for this widget, or `null` on first
     * run. A change of columns at the same N forgets home cells
     * (§5.5); the caller expresses that by passing [prev] with an
     * empty [FrequentState.homeCell], as N alone cannot see it.
     */
    fun commit(prev: FrequentState?, input: FrequentInput): FrequentCommit {
        val cellCount = max(0, input.cells)
        val pins = input.pins
            .filter { it in input.eligible }
            .distinct()
            .take(max(0, cellCount - 3))
        val start = startingGrid(prev, cellCount)
        // §5.3 step 1: remove apps that are no longer eligible.
        // [start] stays the previous grid gone/tenure measure against.
        val cells = start.cells
            .map { it?.takeIf { pkg -> pkg in input.eligible } }
            .toMutableList()
        val homeCell = start.homeCell.toMutableMap()
        val enteredAtMs = start.enteredAtMs.toMutableMap()
        val countedCells = mutableSetOf<Int>()

        placePins(pins, cells)

        val duplicates = input.taskbarVisible - pins.toSet()
        var budget = CHANGE_BUDGET
        val protectedCells = pins.indices.toMutableSet()
        val newInstall = effectiveNewInstall(input, cellCount, pins, duplicates)
        if (newInstall != null) {
            val existing = cells.indexOf(newInstall)
            if (existing >= 0) {
                // Already on the grid: protected in this commit.
                protectedCells += existing
            } else if (input.fresh && budget > 0) {
                cells[cellCount - 1] = newInstall
                enteredAtMs[newInstall] = input.nowMs
                protectedCells += cellCount - 1
                countedCells += cellCount - 1
                budget--
            }
        }

        val empties = cells.indices.filter { cells[it] == null }
        // Apps that left in this commit cannot return in it (FQ-I4):
        // ineligible removals and occupants displaced by pins or
        // the new install. A pin that moved cells is still shown,
        // so it is not gone.
        val gone = start.cells.filterNotNull().filter { it !in cells }.toSet()
        val replacements = if (input.fresh) {
            cells.indices
                .filter { cells[it] in duplicates && it !in protectedCells }
                .sortedWith(
                    compareBy<Int> { input.lastUsedMs[cells[it]] ?: 0L }
                        .thenBy { it },
                )
                .take(budget)
        } else {
            emptyList()
        }
        budget -= replacements.size

        val candidates = refill(
            empties, replacements, cells, homeCell, enteredAtMs,
            gone, duplicates, countedCells, input,
        )
        swap(
            budget, candidates, cells, homeCell, enteredAtMs,
            protectedCells, countedCells, input,
        )

        val tenure = updateTenureAndHomes(
            start, cells, homeCell, newInstall,
        )
        val shown = cells.filterNotNull()
        val state = FrequentState(
            cells = cells.toList(),
            homeCell = homeCell.toMap(),
            tenure = tenure,
            enteredAtMs = shown
                .filter { it in enteredAtMs }
                .associateWith { enteredAtMs.getValue(it) },
        )
        val changedCells = cells.indices
            .filter { cells[it] != prev?.cells?.getOrNull(it) }
            .toSet()
        return FrequentCommit(state, changedCells, countedCells.size)
    }

    /**
     * §5.4 order over install candidates the caller has already
     * filtered to eligible, personal-profile apps installed after
     * the launcher's first run and neither demoted nor hidden:
     * under 114 minutes old, launched fewer than 4 times, not on
     * the taskbar; never-opened apps first, then the newest.
     * Exact ties break by package name so the pick is stable.
     */
    fun pickNewInstall(
        installs: List<NewInstall>,
        nowMs: Long,
        taskbarVisible: Set<String>,
    ): String? = installs
        .filter {
            val ageMs = nowMs - it.installedAtMs
            ageMs in 0 until NEW_INSTALL_MAX_AGE_MS &&
                it.launches in 0 until NEW_INSTALL_MAX_LAUNCHES &&
                it.packageName !in taskbarVisible
        }
        .distinctBy { it.packageName }
        .sortedWith(
            compareBy<NewInstall> { it.launches > 0 }
                .thenByDescending { it.installedAtMs }
                .thenBy { it.packageName },
        )
        .firstOrNull()
        ?.packageName

    /**
     * §5.3 step 1 (first half): a change of N packs the shown
     * apps in their old order into the new size and forgets home
     * cells and tenure; entry times survive. The returned cells
     * are also the "previous
     * grid" tenure and the gone set are measured against, exactly
     * as in the reference.
     */
    private fun startingGrid(prev: FrequentState?, cellCount: Int): FrequentState {
        val resized = prev == null || prev.cells.size != cellCount
        val packed = if (resized) {
            val keep = (prev?.cells ?: emptyList())
                .filterNotNull()
                .distinct()
                .take(cellCount)
            FrequentState(
                cells = keep + List(cellCount - keep.size) { null },
                homeCell = emptyMap(),
                tenure = emptyMap(),
                enteredAtMs = prev?.enteredAtMs ?: emptyMap(),
            )
        } else {
            // A carried state should never repeat an app (FQ-I3);
            // if one does, keep its first cell.
            val seen = mutableSetOf<String>()
            prev.copy(
                cells = prev.cells.map { pkg ->
                    pkg?.takeIf { seen.add(it) }
                },
            )
        }
        return packed
    }

    /**
     * §5.3 step 1 (second half) and §5.2: pins hold exactly the
     * leading cells (FQ-I5). Whoever was there leaves; a pin
     * shown elsewhere moves up. Pin edits are the user's, so
     * none of this is budgeted.
     */
    private fun placePins(pins: List<String>, cells: MutableList<String?>) {
        for ((index, pin) in pins.withIndex()) {
            for (cell in cells.indices) {
                if (cells[cell] == pin) cells[cell] = null
            }
            cells[index] = pin
        }
    }

    private fun effectiveNewInstall(
        input: FrequentInput,
        cellCount: Int,
        pins: List<String>,
        duplicates: Set<String>,
    ): String? = input.newInstall?.takeIf {
        cellCount - pins.size >= MIN_CELLS_FOR_INSTALL &&
            it in input.eligible &&
            it !in duplicates &&
            it !in pins
    }

    /**
     * §5.3 steps 3–4: refill the empty cells (ascending) and the
     * marked duplicate cells (in marking order, least recently
     * used first) together. Candidates are eligible apps not on
     * the grid, not on the taskbar and not gone this commit,
     * ordered by utility plus [HOME_BONUS] when their home cell
     * is being filled. Those whose home cell is being filled go
     * there first; the rest take the remaining cells in order, so
     * an app whose home is a later free cell is never placed into
     * an earlier one. If candidates run out, a marked duplicate
     * stays (its budget unit is still spent). Returns the full
     * step-4 candidate order for step 5.
     */
    private fun refill(
        empties: List<Int>,
        replacements: List<Int>,
        cells: MutableList<String?>,
        homeCell: Map<String, Int>,
        enteredAtMs: MutableMap<String, Long>,
        gone: Set<String>,
        duplicates: Set<String>,
        countedCells: MutableSet<Int>,
        input: FrequentInput,
    ): List<String> {
        val slots = (empties + replacements).toMutableList()
        val candidates = orderedCandidates(
            cells, homeCell, slots.toSet(), gone, duplicates, input,
        )
        if (slots.isEmpty()) return candidates
        val picks = candidates.take(slots.size).toMutableList()
        val replacementSet = replacements.toSet()
        fun place(cell: Int, pkg: String) {
            if (cell in replacementSet && cells[cell] != pkg) {
                countedCells += cell
            }
            cells[cell] = pkg
            enteredAtMs[pkg] = input.nowMs
        }
        for (pkg in picks.toList()) {
            val home = homeCell[pkg]
            if (home != null && home in slots) {
                slots.remove(home)
                picks.remove(pkg)
                place(home, pkg)
            }
        }
        for ((cell, pkg) in slots.zip(picks)) {
            place(cell, pkg)
        }
        return candidates
    }

    /**
     * §5.3 step 5: with the remaining budget, walk the remaining
     * candidates in step-4 order. The app to replace is the
     * lowest-utility one among cells that are not pinned, not
     * protected and not filled in this commit — unless the
     * candidate's own home cell is among them and beats that
     * app's threshold. The threshold margin is [MARGIN_NEW] for
     * an app that arrived less than [NEW_MS] ago, else [MARGIN].
     * Stop at the first candidate that fails. [candidates] is
     * step 4's order, home bonus included; apps step 4 placed
     * drop out, the rest keep their order.
     */
    private fun swap(
        budget: Int,
        candidates: List<String>,
        cells: MutableList<String?>,
        homeCell: Map<String, Int>,
        enteredAtMs: MutableMap<String, Long>,
        protectedCells: Set<Int>,
        countedCells: MutableSet<Int>,
        input: FrequentInput,
    ) {
        if (!input.fresh) return
        var remaining = budget
        val rest = candidates.filter { it !in cells }.toMutableList()
        while (remaining > 0 && rest.isNotEmpty()) {
            val candidate = rest.removeAt(0)
            val victims = cells.indices.filter { cell ->
                cell !in protectedCells &&
                    cells[cell] != null &&
                    enteredAtMs[cells[cell]] != input.nowMs
            }
            if (victims.isEmpty()) break
            fun threshold(cell: Int): Double {
                val occupant = cells[cell]!!
                val entered = enteredAtMs[occupant]
                val margin = if (
                    entered != null && input.nowMs - entered < NEW_MS
                ) {
                    MARGIN_NEW
                } else {
                    MARGIN
                }
                return utilityOf(input, occupant) * (1.0 + margin) + EPS
            }
            var victim = victims.minWithOrNull(
                compareBy<Int> { utilityOf(input, cells[it]!!) }
                    .thenBy { it },
            )!!
            val home = homeCell[candidate]
            if (
                home != null && home in victims &&
                utilityOf(input, candidate) > threshold(home)
            ) {
                victim = home
            }
            if (utilityOf(input, candidate) <= threshold(victim)) break
            cells[victim] = candidate
            enteredAtMs[candidate] = input.nowMs
            countedCells += victim
            remaining--
        }
    }

    /**
     * Step-4 candidate order (§3.3 ties): utility plus
     * [HOME_BONUS] when the app's home cell is in [slotSet], then
     * better frecency rank, then package name. Unlike the
     * taskbar's smart slots there is no `U > 0` floor: the grid
     * fills with the best available even at zero utility.
     */
    private fun orderedCandidates(
        cells: List<String?>,
        homeCell: Map<String, Int>,
        slotSet: Set<Int>,
        gone: Set<String>,
        duplicates: Set<String>,
        input: FrequentInput,
    ): List<String> {
        val shown = cells.filterNotNull().toSet()
        return input.eligible
            .filter { it !in shown && it !in duplicates && it !in gone }
            .sortedWith(
                compareByDescending<String> {
                    utilityOf(input, it) +
                        if (homeCell[it] in slotSet) HOME_BONUS else 0.0
                }
                    .thenBy { input.frecencyRank[it] ?: ABSENT_RANK }
                    .thenBy { it },
            )
    }

    /**
     * §5.3 step 6: an app that has held the same cell for
     * [HOME_TENURE] commits in a row has that cell as its home
     * cell — except the new install, which never earns one while
     * it is the new install. Stale homes of apps off the grid are
     * kept; that is what lets them return to their cell.
     */
    private fun updateTenureAndHomes(
        start: FrequentState,
        cells: List<String?>,
        homeCell: MutableMap<String, Int>,
        newInstall: String?,
    ): Map<String, Int> {
        val tenure = mutableMapOf<String, Int>()
        for ((index, pkg) in cells.withIndex()) {
            if (pkg == null) continue
            val held = if (start.cells.getOrNull(index) == pkg) {
                (start.tenure[pkg] ?: 0) + 1
            } else {
                1
            }
            tenure[pkg] = held
            if (held >= HOME_TENURE && pkg != newInstall) {
                homeCell[pkg] = index
            }
        }
        return tenure
    }

    private fun utilityOf(input: FrequentInput, pkg: String): Double {
        val utility = input.utility[pkg] ?: 0.0
        return if (utility.isFinite()) utility else 0.0
    }
}
