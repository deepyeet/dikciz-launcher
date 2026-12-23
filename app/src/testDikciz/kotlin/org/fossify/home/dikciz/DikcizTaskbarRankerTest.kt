package org.fossify.home.dikciz

import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TB1 taskbar ranker invariants (amendment v2 §4.4): TB-I1 to
 * TB-I5 over seeded random commits, plus targeted slot-home,
 * smart-swap threshold and small-dock cases. Exact behavior is
 * pinned separately by the golden vectors.
 */
class DikcizTaskbarRankerTest {

    private val pool = (0 until 26).map { "p" + it.toString().padStart(2, '0') }

    private fun input(
        visibleSlots: Int = 8,
        pins: List<String> = emptyList(),
        eligible: Set<String> = pool.toSet(),
        lastUsedMs: Map<String, Long> = emptyMap(),
        utility: Map<String, Double> = pool.associateWith { 0.5 },
        frecencyRank: Map<String, Int> = pool.withIndex().associate { it.value to it.index },
        fresh: Boolean = true,
    ) = TaskbarInput(visibleSlots, pins, eligible, lastUsedMs, utility, frecencyRank, fresh)

    private fun barOf(commit: TaskbarCommit): List<String?> =
        commit.anchors + commit.state.recency + commit.state.smart

    /** Independent recomputation of the protected set W (§4.3 step 3). */
    private fun expectedProtected(input: TaskbarInput): List<String> {
        val eligiblePins = input.pins.filter { it in input.eligible }.distinct().size
        val recency = DikcizTaskbarRanker.layout(input.visibleSlots, eligiblePins).recency
        val recent = input.lastUsedMs.keys
            .filter { it in input.eligible }
            .sortedWith(
                compareByDescending<String> { input.lastUsedMs[it] ?: Long.MIN_VALUE }
                    .thenBy { it },
            )
        return recent.take(min(recency, max(2, recency - 2)))
    }

    private fun assertCommonInvariants(input: TaskbarInput, commit: TaskbarCommit) {
        val eligiblePins = input.pins.filter { it in input.eligible }.distinct().size
        val layout = DikcizTaskbarRanker.layout(input.visibleSlots, eligiblePins)
        assertEquals(layout.anchors, commit.anchors.size)
        assertEquals(layout.recency, commit.state.recency.size)
        assertEquals(layout.smart, commit.state.smart.size)
        // TB-I3: no app twice, no ineligible app.
        val shown = barOf(commit).filterNotNull()
        assertEquals(shown.size, shown.toSet().size)
        assertTrue(shown.all { it in input.eligible })
        // TB-I2: all of W on the bar, and W is what was reported.
        assertEquals(expectedProtected(input), commit.protectedApps)
        assertTrue(commit.protectedApps.all { it in shown })
    }

    @Test
    fun layoutMatchesSectionSizes() {
        assertEquals(TaskbarLayout(0, 6, 2), DikcizTaskbarRanker.layout(8, 0))
        assertEquals(TaskbarLayout(3, 4, 1), DikcizTaskbarRanker.layout(8, 4))
        assertEquals(TaskbarLayout(3, 4, 1), DikcizTaskbarRanker.layout(8, 9))
        assertEquals(TaskbarLayout(0, 1, 0), DikcizTaskbarRanker.layout(1, 3))
        assertEquals(TaskbarLayout(0, 2, 0), DikcizTaskbarRanker.layout(2, 0))
        assertEquals(TaskbarLayout(0, 4, 2), DikcizTaskbarRanker.layout(6, 0))
        assertEquals(TaskbarLayout(0, 4, 1), DikcizTaskbarRanker.layout(5, 0))
        assertEquals(TaskbarLayout(0, 0, 0), DikcizTaskbarRanker.layout(0, 0))
    }

    @Test
    fun invariantsHoldOverSeededRandomCommits() {
        val rng = Random(20261223)
        var commits = 0
        // Fixed V and pins per sequence: TB-I1/TB-I4 apply strictly.
        for (sequence in 0 until 50) {
            val visible = 1 + sequence % 12
            val pins = pool.take(sequence % 5)
            var eligible = pool.take(22).toSet()
            val lastUsed = mutableMapOf<String, Long>()
            var now = 0L
            var state: TaskbarState? = null
            var prevBar: List<String?>? = null
            var prevSmart: List<String?> = emptyList()
            repeat(40) {
                now += rng.nextLong(1, 10_000)
                val fresh = rng.nextDouble() < 0.85
                if (fresh) {
                    repeat(rng.nextInt(1, 6)) {
                        val pkg = pool[rng.nextInt(22)]
                        // Occasional exact ties exercise the package-name break.
                        lastUsed[pkg] = if (rng.nextDouble() < 0.2) now else now - rng.nextLong(0, 500)
                    }
                }
                // Eligibility churn among non-pins only.
                when (rng.nextInt(10)) {
                    0 -> eligible = eligible - pool[rng.nextInt(5, 22)]
                    1 -> eligible = eligible + pool[rng.nextInt(22)]
                    else -> Unit
                }
                val utility = pool.associateWith { rng.nextDouble() }
                val rank = pool.shuffled(rng).withIndex().associate { it.value to it.index }
                val current = input(visible, pins, eligible, lastUsed.toMap(), utility, rank, fresh)
                val commit = DikcizTaskbarRanker.commit(state, current)
                commits++
                assertCommonInvariants(current, commit)
                val bar = barOf(commit)
                if (prevBar != null) {
                    // TB-I1: an app on the bar before and after keeps its slot.
                    for ((index, pkg) in prevBar.withIndex()) {
                        if (pkg != null && pkg in bar) {
                            assertEquals("TB-I1 $pkg moved", index, bar.indexOf(pkg))
                        }
                    }
                    // TB-I4: at most one smart swap (removals of
                    // ineligible apps are not swaps).
                    val swaps = prevSmart.zip(commit.state.smart).count { (old, new) ->
                        old != null && old != new && old in eligible && old !in pins
                    }
                    assertTrue("TB-I4 swaps=$swaps", swaps <= 1)
                }
                // TB-I5 shape: no fresh use and no change. The
                // reference (§4.3 step 8) lets an app evicted in
                // this commit fill a still-empty slot only on the
                // next commit, so the repeat may fill empty slots
                // but never moves or replaces an occupant; the
                // commit after that is an exact fixed point.
                val again = DikcizTaskbarRanker.commit(
                    commit.state,
                    current.copy(fresh = false),
                )
                for ((index, pkg) in bar.withIndex()) {
                    if (pkg != null) assertEquals(pkg, barOf(again)[index])
                }
                val third = DikcizTaskbarRanker.commit(
                    again.state,
                    current.copy(fresh = false),
                )
                assertEquals(barOf(again), barOf(third))
                assertEquals(again.state, third.state)
                state = commit.state
                prevBar = bar
                prevSmart = commit.state.smart
            }
        }
        assertEquals(2000, commits)
    }

    @Test
    fun invariantsHoldWhenVisibleSlotsAndPinsChange() {
        val rng = Random(777)
        var state: TaskbarState? = null
        val lastUsed = mutableMapOf<String, Long>()
        var now = 0L
        repeat(500) {
            now += rng.nextLong(1, 10_000)
            val visible = rng.nextInt(1, 13)
            val pins = pool.shuffled(rng).take(rng.nextInt(0, 5))
            val eligible = pool.filter { rng.nextDouble() < 0.9 }.toSet()
            if (rng.nextDouble() < 0.85) {
                repeat(rng.nextInt(1, 6)) { lastUsed[pool[rng.nextInt(26)]] = now }
            }
            val current = input(
                visibleSlots = visible,
                pins = pins,
                eligible = eligible,
                lastUsedMs = lastUsed.toMap(),
                utility = pool.associateWith { rng.nextDouble() },
                frecencyRank = pool.shuffled(rng).withIndex().associate { it.value to it.index },
                fresh = rng.nextDouble() < 0.85,
            )
            val commit = DikcizTaskbarRanker.commit(state, current)
            assertCommonInvariants(current, commit)
            state = commit.state
        }
    }

    @Test
    fun rotationThroughSixAppsKeepsProtectedSetAndPlaces() {
        val apps = listOf("a", "b", "c", "d", "e", "f")
        val eligible = (apps + listOf("g", "h")).toSet()
        val utility = eligible.associateWith { 0.1 }
        val rank = eligible.withIndex().associate { it.value to it.index }
        val lastUsed = mutableMapOf<String, Long>()
        var state: TaskbarState? = null
        var prevPositions = emptyMap<String, Int>()
        var now = 0L
        var usedCount = 0
        repeat(4) {
            for (app in apps) {
                now += 60_000L
                lastUsed[app] = now
                usedCount = min(apps.size, usedCount + 1)
                val commit = DikcizTaskbarRanker.commit(
                    state,
                    input(8, emptyList(), eligible, lastUsed.toMap(), utility, rank, fresh = true),
                )
                val bar = barOf(commit)
                // Protected set = last 4 used, always on the bar.
                assertTrue(commit.protectedApps.all { it in bar })
                assertEquals(min(4, usedCount), commit.protectedApps.size)
                val positions = bar.withIndex()
                    .filter { it.value != null }
                    .associate { it.value!! to it.index }
                for ((pkg, index) in prevPositions) {
                    if (pkg in positions) assertEquals("$pkg moved", index, positions[pkg])
                }
                prevPositions = positions
                state = commit.state
            }
        }
    }

    @Test
    fun returningAppTakesItsOwnSlotOverLeftmostFree() {
        val prev = TaskbarState(
            recency = listOf("a", null, null, "d", "e", "f"),
            smart = listOf("s1", "s2"),
            slotHome = mapOf("g" to 2),
        )
        val eligible = setOf("a", "d", "e", "f", "g", "s1", "s2")
        val lastUsed = mapOf(
            "g" to 400L, "a" to 300L, "d" to 200L, "e" to 100L, "f" to 50L,
        )
        val commit = DikcizTaskbarRanker.commit(
            prev,
            input(8, emptyList(), eligible, lastUsed, eligible.associateWith { 0.1 }),
        )
        assertEquals(listOf("a", null, "g", "d", "e", "f"), commit.state.recency)
        assertEquals(2, commit.state.slotHome["g"])
    }

    @Test
    fun smartSwapNeedsFreshUseAndClearsMarginExactly() {
        val eligible = setOf("a", "b", "c", "d", "s1", "s2", "cand")
        val lastUsed = mapOf("a" to 400L, "b" to 300L, "c" to 200L, "d" to 100L)
        val baseUtility = mapOf(
            "a" to 0.0, "b" to 0.0, "c" to 0.0, "d" to 0.0,
            "s1" to 0.5, "s2" to 0.4, "cand" to 0.1,
        )
        val first = DikcizTaskbarRanker.commit(
            null,
            input(6, emptyList(), eligible, lastUsed, baseUtility),
        )
        assertEquals(listOf("s1", "s2"), first.state.smart)
        // Victim is s2 (lowest U): threshold 0.4 * 1.15 + 0.02 = 0.48.
        val atThreshold = baseUtility + ("cand" to 0.48)
        val noSwap = DikcizTaskbarRanker.commit(
            first.state,
            input(6, emptyList(), eligible, lastUsed, atThreshold, fresh = true),
        )
        assertEquals(listOf("s1", "s2"), noSwap.state.smart)
        val above = baseUtility + ("cand" to 0.481)
        val swapped = DikcizTaskbarRanker.commit(
            first.state,
            input(6, emptyList(), eligible, lastUsed, above, fresh = true),
        )
        assertEquals(listOf("s1", "cand"), swapped.state.smart)
        // Same candidate, no fresh use: no swap (TB-I5 shape).
        val stale = DikcizTaskbarRanker.commit(
            first.state,
            input(6, emptyList(), eligible, lastUsed, above, fresh = false),
        )
        assertEquals(listOf("s1", "s2"), stale.state.smart)
    }

    @Test
    fun evictedAppJoinsSmartOnlyOnNextCommit() {
        // §4.3 step 8: an app replaced in step 4 is not used in
        // steps 5/7 of the same commit, so with an empty smart
        // slot it can only fill it on the next commit. That is
        // the reference behavior (tb_commit, golden vectors);
        // it is a literal exception to TB-I5's "same bar" wording
        // in this edge — flagged for E6 in TB1-GATE.md, not
        // silently "fixed" away from the reference.
        val prev = TaskbarState(
            recency = listOf("a", "b", "c", "d", "e", "f"),
            smart = listOf("s", null),
            slotHome = mapOf("a" to 0, "b" to 1, "c" to 2, "d" to 3, "e" to 4, "f" to 5),
        )
        val eligible = setOf("a", "b", "c", "d", "e", "f", "g", "s")
        val lastUsed = mapOf(
            "g" to 100L, "a" to 90L, "b" to 80L, "c" to 70L,
            "d" to 60L, "e" to 50L, "f" to 10L,
        )
        val utility = eligible.associateWith { 0.0 } + ("f" to 0.9) + ("s" to 0.5)
        val first = DikcizTaskbarRanker.commit(
            prev,
            input(8, emptyList(), eligible, lastUsed, utility, fresh = true),
        )
        assertEquals(listOf("a", "b", "c", "d", "e", "g"), first.state.recency)
        assertEquals(listOf("s", null), first.state.smart)
        val second = DikcizTaskbarRanker.commit(
            first.state,
            input(8, emptyList(), eligible, lastUsed, utility, fresh = false),
        )
        assertEquals(listOf("s", "f"), second.state.smart)
        // And then it is stable.
        val third = DikcizTaskbarRanker.commit(
            second.state,
            input(8, emptyList(), eligible, lastUsed, utility, fresh = false),
        )
        assertEquals(second.state, third.state)
    }

    @Test
    fun noSmartSlotsOnSmallDocks() {
        for (visible in listOf(1, 2)) {
            val commit = DikcizTaskbarRanker.commit(
                null,
                input(visible, lastUsedMs = mapOf("p00" to 10L, "p01" to 5L)),
            )
            assertTrue(commit.state.smart.isEmpty())
            assertEquals(visible, commit.state.recency.size)
            assertTrue("p00" in commit.state.recency)
            assertTrue(commit.protectedApps.all { it in commit.state.recency })
        }
    }

    @Test
    fun emptyInputsProduceEmptyBar() {
        val commit = DikcizTaskbarRanker.commit(
            null,
            input(8, eligible = emptySet(), utility = emptyMap(), frecencyRank = emptyMap()),
        )
        assertEquals(List(6) { null }, commit.state.recency)
        assertEquals(listOf(null, null), commit.state.smart)
        assertTrue(commit.anchors.isEmpty())
        assertTrue(commit.protectedApps.isEmpty())
    }

    @Test
    fun anchorsAreEligiblePinsUpToCap() {
        val pins = listOf("p00", "gone", "p01", "p02", "p03", "p04")
        val commit = DikcizTaskbarRanker.commit(null, input(8, pins = pins))
        // V=8 caps anchors at 3; ineligible pin skipped, rest overflow.
        assertEquals(listOf("p00", "p01", "p02"), commit.anchors)
        assertTrue(commit.state.recency.none { it in commit.anchors })
        assertTrue(commit.state.smart.none { it in commit.anchors })
    }
}
