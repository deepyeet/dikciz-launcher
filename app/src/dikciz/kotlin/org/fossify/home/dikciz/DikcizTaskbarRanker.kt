package org.fossify.home.dikciz

import kotlin.math.max
import kotlin.math.min

/**
 * Recency-taskbar ranker (TB1, DESIGN-AMENDMENT-TASKBAR-FREQUENT
 * v2 §4). Pure Kotlin: no Android types, no clock, no I/O
 * (TB-I6), and nothing calls this yet — SURF-T wires it to the
 * dock's `recents` mode.
 *
 * Layout is `[anchors][recency R][smart P]` over the `V` slots
 * fully visible without scrolling. An app never moves while it
 * stays on the bar (TB-I1), the protected set of most recently
 * used apps is always on it (TB-I2), and an app returning to the
 * recency section takes its own last slot when that slot is free
 * or held by an unprotected app. Reference: `layout` and
 * `tb_commit` in `sim/surfaces_v2_sim.py`; the golden vectors in
 * `surface-golden-vectors-v1.json` pin the exact behavior.
 */

/** Section sizes for one visible-slot count. */
internal data class TaskbarLayout(
    val anchors: Int,
    val recency: Int,
    val smart: Int,
)

/**
 * Carried bar state. [recency] and [smart] hold one entry per
 * slot (`null` = empty slot, never a placeholder app);
 * [slotHome] remembers the recency slot each app last held,
 * including apps currently off the bar.
 */
internal data class TaskbarState(
    val recency: List<String?>,
    val smart: List<String?>,
    val slotHome: Map<String, Int>,
)

/**
 * One commit's inputs. Only eligible apps appear anywhere:
 * hidden packages never enter [eligible], [pins], [lastUsedMs]
 * or [utility]. [fresh] means a new use or a new install since
 * the last commit; without it the smart section cannot swap.
 */
internal data class TaskbarInput(
    val visibleSlots: Int,
    val pins: List<String>,
    val eligible: Set<String>,
    val lastUsedMs: Map<String, Long>,
    val utility: Map<String, Double>,
    /** 0 = best; absent reads as 999 in tie-breaks. */
    val frecencyRank: Map<String, Int>,
    val fresh: Boolean,
)

/** Result of one commit: new state, anchors, protected set. */
internal data class TaskbarCommit(
    val state: TaskbarState,
    val anchors: List<String>,
    /** Most recently used first; all of it is on the bar. */
    val protectedApps: List<String>,
)

internal object DikcizTaskbarRanker {

    /** Smart-slot swap margin: `U > U(old) × 1.15 + EPS`. */
    const val SMART_MARGIN = 0.15

    /** Absolute part of the smart-slot swap threshold. */
    const val EPS = 0.02

    /** Protected set is `R − 2` most recent (at least 2). */
    private const val PROTECTED_SLACK = 2

    private const val ABSENT_RANK = 999

    /**
     * §4.1: anchors `a = min(eligible pins, max(0, V − 5))`;
     * of the remaining `M = V − a` slots, smart `P` is 0 when
     * `M ≤ 2`, 1 when `M ≤ 5`, else 2; recency takes the rest.
     */
    fun layout(visibleSlots: Int, eligiblePins: Int): TaskbarLayout {
        val visible = max(0, visibleSlots)
        val anchors = min(max(0, eligiblePins), max(0, visible - 5))
        val managed = visible - anchors
        val smart = when {
            managed <= 2 -> 0
            managed <= 5 -> 1
            else -> 2
        }
        return TaskbarLayout(anchors, managed - smart, smart)
    }

    /**
     * §4.3 commit, step for step. [prev] is the state carried
     * from the last commit for this visible-slot count, or
     * `null` on first run.
     */
    fun commit(prev: TaskbarState?, input: TaskbarInput): TaskbarCommit {
        val pins = input.pins.filter { it in input.eligible }.distinct()
        val layout = layout(input.visibleSlots, pins.size)
        val anchors = pins.take(layout.anchors)
        val start = startingSections(prev, layout, anchors.toSet(), input)
        val recency = start.recency.toMutableList()
        val smart = start.smart.toMutableList()
        val slotHome = start.slotHome.toMutableMap()
        val gone = mutableSetOf<String>()

        val recent = input.lastUsedMs.keys
            .filter { it in input.eligible }
            .sortedWith(
                compareByDescending<String> { input.lastUsedMs[it] ?: Long.MIN_VALUE }
                    .thenBy { it },
            )
        val protectedApps = recent.take(
            min(layout.recency, max(2, layout.recency - PROTECTED_SLACK)),
        )
        val protectedSet = protectedApps.toSet()

        admitProtected(
            protectedApps, anchors, recency, smart, slotHome, gone, input, protectedSet,
        )
        fillRecency(recent.drop(protectedApps.size), anchors, recency, smart, slotHome, gone)
        recency.forEachIndexed { index, pkg ->
            if (pkg != null) slotHome[pkg] = index
        }
        fillSmart(anchors, recency, smart, gone, input, protectedSet)

        return TaskbarCommit(
            state = TaskbarState(recency.toList(), smart.toList(), slotHome.toMap()),
            anchors = anchors,
            protectedApps = protectedApps,
        )
    }

    /**
     * §4.3 steps 1–2: reflow only when the section sizes changed
     * (pack recency left in old order, dropping the least
     * recently used until it fits; keep the first smart apps;
     * forget slot homes), then null out apps that are no longer
     * eligible or became anchors.
     */
    private fun startingSections(
        prev: TaskbarState?,
        layout: TaskbarLayout,
        anchors: Set<String>,
        input: TaskbarInput,
    ): TaskbarState {
        val reflow = prev == null ||
            prev.recency.size != layout.recency ||
            prev.smart.size != layout.smart
        val packed = if (reflow) {
            val keep = (prev?.recency ?: emptyList()).filterNotNull().toMutableList()
            while (keep.size > layout.recency) {
                val drop = keep.minWithOrNull(
                    compareBy<String> { input.lastUsedMs[it] ?: -1L }.thenBy { it },
                )
                keep.removeAt(keep.indexOf(drop))
            }
            val keptSmart = (prev?.smart ?: emptyList())
                .filterNotNull()
                .take(layout.smart)
            TaskbarState(
                recency = keep + List(layout.recency - keep.size) { null },
                smart = keptSmart + List(layout.smart - keptSmart.size) { null },
                slotHome = emptyMap(),
            )
        } else {
            prev
        }
        fun ok(pkg: String?): String? =
            pkg?.takeIf { it in input.eligible && it !in anchors }
        return TaskbarState(
            recency = packed.recency.map(::ok),
            smart = packed.smart.map(::ok),
            slotHome = packed.slotHome,
        )
    }

    /**
     * §4.3 step 4: admit each protected app not already on the
     * bar, oldest first so the newest entrant evicts last. It
     * takes its own last slot when free, else the leftmost free
     * slot; with none free it replaces an unprotected app — the
     * one in its own last slot if unprotected, otherwise the
     * least recently used. Replaced apps are [gone] for the rest
     * of this commit (step 8).
     */
    private fun admitProtected(
        protectedApps: List<String>,
        anchors: List<String>,
        recency: MutableList<String?>,
        smart: MutableList<String?>,
        slotHome: Map<String, Int>,
        gone: MutableSet<String>,
        input: TaskbarInput,
        protectedSet: Set<String>,
    ) {
        for (pkg in protectedApps.asReversed()) {
            if (pkg in anchors || pkg in recency || pkg in smart) continue
            val free = recency.indices.filter { recency[it] == null }
            val home = slotHome[pkg]
            val slot = if (free.isNotEmpty()) {
                if (home != null && home in free) home else free.first()
            } else {
                val evictable = recency.indices.filter {
                    recency[it]?.let { occupant -> occupant !in protectedSet } ?: false
                }
                val chosen = if (home != null && home in evictable) {
                    home
                } else {
                    evictable.minWithOrNull(
                        compareBy<Int> { input.lastUsedMs[recency[it]] ?: -1L }
                            .thenBy { recency[it] ?: "" },
                    )!!
                }
                gone += recency[chosen]!!
                chosen
            }
            recency[slot] = pkg
        }
    }

    /**
     * §4.3 step 5: fill remaining free recency slots from the
     * other used apps, most recent first, same slot choice,
     * without evicting anyone.
     */
    private fun fillRecency(
        rest: List<String>,
        anchors: List<String>,
        recency: MutableList<String?>,
        smart: MutableList<String?>,
        slotHome: Map<String, Int>,
        gone: Set<String>,
    ) {
        for (pkg in rest) {
            val free = recency.indices.filter { recency[it] == null }
            if (free.isEmpty()) break
            if (pkg in anchors || pkg in recency || pkg in smart || pkg in gone) continue
            val home = slotHome[pkg]
            recency[if (home != null && home in free) home else free.first()] = pkg
        }
    }

    /**
     * §4.3 step 7: fill empty smart slots left to right from
     * eligible apps off the bar with `U > 0` (ties: better
     * frecency rank, then package name), then — only when
     * [TaskbarInput.fresh] — at most one swap (TB-I4): the
     * lowest-U smart app outside the protected set is replaced
     * when the best remaining candidate clears the margin.
     */
    private fun fillSmart(
        anchors: List<String>,
        recency: List<String?>,
        smart: MutableList<String?>,
        gone: Set<String>,
        input: TaskbarInput,
        protectedSet: Set<String>,
    ) {
        val onBar = anchors.toSet() + recency.filterNotNull() + smart.filterNotNull()
        val candidates = input.eligible
            .filter { it !in onBar && it !in gone && utilityOf(input, it) > 0.0 }
            .sortedWith(
                compareByDescending<String> { utilityOf(input, it) }
                    .thenBy { input.frecencyRank[it] ?: ABSENT_RANK }
                    .thenBy { it },
            )
            .toMutableList()
        for (index in smart.indices) {
            if (smart[index] == null && candidates.isNotEmpty()) {
                smart[index] = candidates.removeAt(0)
            }
        }
        if (smart.isEmpty() || candidates.isEmpty() || !input.fresh) return
        val victims = smart.indices.filter {
            smart[it] != null && smart[it] !in protectedSet
        }
        if (victims.isEmpty()) return
        val victim = victims.minWithOrNull(
            compareBy<Int> { utilityOf(input, smart[it]!!) }.thenBy { it },
        )!!
        val incumbent = utilityOf(input, smart[victim]!!)
        if (utilityOf(input, candidates.first()) > incumbent * (1.0 + SMART_MARGIN) + EPS) {
            smart[victim] = candidates.first()
        }
    }

    private fun utilityOf(input: TaskbarInput, pkg: String): Double =
        input.utility[pkg] ?: 0.0
}
