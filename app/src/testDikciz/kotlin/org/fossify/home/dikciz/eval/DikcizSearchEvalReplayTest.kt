package org.fossify.home.dikciz.eval

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * P5a-E3 replay engine unit tests: monotonic clock, transition
 * recording, half-life decay, bar ordering, cap detector.
 */
class DikcizSearchEvalReplayTest {

    private val labels = mapOf(
        "com.example.alpha" to "Alpha",
        "com.example.beta" to "Beta",
        "com.example.gamma" to "Gamma",
    )

    private fun replayCase(
        initial: List<ReplayInitialApp>,
        events: List<ReplayEvent>,
        barSize: Int = 2,
    ): EvalCase = EvalCase(
        id = "rep-test",
        kind = "replay",
        category = "app-graph",
        query = null,
        poolRef = "core-124",
        targetPackage = null,
        desired = EvalDesired(),
        baselineStatus = "PASS",
        baselineReason = "test",
        targetAdd = null,
        gateClass = "BLOCKING_NOW",
        jsParityRequired = false,
        replay = ReplaySpec(barSize, initial, events),
    )

    @Test
    fun transitionsRecordedAndClockMonotonic() {
        val engine = DikcizSearchEvalReplay(
            ShippedProductionEvalAdapter,
            labels,
        )
        val result = engine.run(
            replayCase(
                initial = listOf(
                    ReplayInitialApp("com.example.alpha", 10.0),
                    ReplayInitialApp("com.example.beta", 5.0),
                ),
                events = listOf(
                    ReplayEvent(
                        "launch", 0,
                        packageName = "com.example.alpha",
                    ),
                    ReplayEvent(
                        "launch", 5,
                        packageName = "com.example.beta",
                    ),
                    ReplayEvent(
                        "launch", 9,
                        packageName = "com.example.beta",
                    ),
                    ReplayEvent("barSnapshot", 10),
                ),
            ),
        )
        assertEquals(1, result.transitions.size)
        assertEquals(
            "com.example.alpha",
            result.transitions[0].fromPackage,
        )
        assertEquals("com.example.beta", result.transitions[0].toPackage)
        assertEquals(5, result.transitions[0].atMin)
        assertTrue(result.failures.isEmpty())

        try {
            engine.run(
                replayCase(
                    initial = listOf(
                        ReplayInitialApp("com.example.alpha", 1.0),
                    ),
                    events = listOf(
                        ReplayEvent("barSnapshot", 10),
                        ReplayEvent("barSnapshot", 9),
                    ),
                ),
            )
            fail("non-monotonic clock must throw")
        } catch (expected: IllegalStateException) {
            assertTrue(
                expected.message!!.contains("not monotonic"),
            )
        }
    }

    @Test
    fun frecencyDecaysWithShippedHalfLife() {
        assertEquals(
            10080.0,
            DikcizSearchEvalReplay.HALF_LIFE_MINUTES,
            1e-9,
        )
        val state = ReplayAppState(
            candidate = EvalCandidate(
                "Alpha",
                "com.example.alpha",
                "com.example.alpha/.Main",
            ),
            installedAtMin = -43200,
            launchMinutes = listOf(0),
            baseScore = 10.0,
        )
        // At t=0: base 10 + one fresh launch = 11.
        assertEquals(
            11.0,
            DikcizSearchEvalReplay.scoreAt(state, 0),
            1e-9,
        )
        // One half-life later both halves decay to 5.5.
        assertEquals(
            5.5,
            DikcizSearchEvalReplay.scoreAt(state, 10080),
            1e-9,
        )
    }

    @Test
    fun barOrdersPinThenFrecencyThenLabel() {
        val engine = DikcizSearchEvalReplay(
            ShippedProductionEvalAdapter,
            labels,
        )
        val result = engine.run(
            replayCase(
                initial = listOf(
                    ReplayInitialApp("com.example.alpha", 100.0),
                    ReplayInitialApp(
                        "com.example.beta",
                        1.0,
                        pinIndex = 0,
                    ),
                    ReplayInitialApp("com.example.gamma", 50.0),
                ),
                events = listOf(
                    ReplayEvent(
                        "barSnapshot", 0,
                        assertBarTop1 = "com.example.beta",
                        assertTailSlot = "com.example.alpha",
                    ),
                ),
            ),
        )
        assertTrue(result.failures.toString(), result.failures.isEmpty())
        assertEquals(
            listOf("com.example.beta", "com.example.alpha"),
            result.frames[0],
        )
    }

    @Test
    fun installDuplicateRejectedAndCapClean() {
        val engine = DikcizSearchEvalReplay(
            ShippedProductionEvalAdapter,
            labels,
        )
        try {
            engine.run(
                replayCase(
                    initial = listOf(
                        ReplayInitialApp("com.example.alpha", 1.0),
                    ),
                    events = listOf(
                        ReplayEvent(
                            "install", 0,
                            packageName = "com.example.alpha",
                            label = "Alpha",
                        ),
                    ),
                ),
            )
            fail("duplicate install must throw")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!.contains("install"))
        }
        val result = engine.run(
            replayCase(
                initial = listOf(
                    ReplayInitialApp("com.example.alpha", 1000.0),
                    ReplayInitialApp("com.example.beta", 1000.0),
                ),
                events = listOf(
                    ReplayEvent(
                        "query", 0,
                        query = "alp",
                        assertTop1 = "com.example.alpha",
                    ),
                ),
            ),
        )
        assertEquals(0, result.capViolations)
        assertTrue(result.failures.isEmpty())
    }
}
