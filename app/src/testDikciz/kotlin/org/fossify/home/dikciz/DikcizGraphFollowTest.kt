package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AG-W2 follow signal + why-label evidence gate
 * (E6 adjudication §13.2/§13.4): "After {App}" rests
 * on at least three direct starts, always.
 */
class DikcizGraphFollowTest {

    private val t0 = 1_700_000_000_000L
    private val a = "com.example.alpha/.Main"
    private val b = "com.example.beta/.Main"

    @Test
    fun signalTableAroundGates() {
        // Evidence below 1.5: no signal.
        assertEquals(
            0.0, DikcizGraphFollow.signal(0.55, 1.49, 0L), 0.0,
        )
        assertTrue(
            DikcizGraphFollow.signal(0.55, 1.5, 0L) > 0.99,
        )
        // Anchor age gate at 15 minutes.
        assertTrue(
            DikcizGraphFollow.signal(
                0.55, 3.0, 15 * 60_000L,
            ) > 0.0,
        )
        assertEquals(
            0.0,
            DikcizGraphFollow.signal(
                0.55, 3.0, 15 * 60_000L + 1,
            ),
            0.0,
        )
        assertEquals(
            0.0, DikcizGraphFollow.signal(0.55, 3.0, -1L), 0.0,
        )
        // Affinity scaling and cap.
        assertEquals(
            0.0, DikcizGraphFollow.signal(0.0, 3.0, 0L), 0.0,
        )
        assertEquals(
            1.0, DikcizGraphFollow.signal(1.0, 3.0, 0L), 0.0,
        )
        assertEquals(
            0.5,
            DikcizGraphFollow.signal(0.275, 3.0, 0L),
            1e-9,
        )
        // Label gate.
        assertFalse(DikcizGraphFollow.mayNameAnchor(1.99))
        assertTrue(DikcizGraphFollow.mayNameAnchor(2.0))
    }

    private fun evidenceAfter(
        starts: Int,
        weight: Double,
    ): Double {
        val engine = DikcizAppGraphEngine()
        repeat(starts) { index ->
            engine.recordLaunch(a, t0 + index * 120_000, 1.0)
            engine.recordLaunch(
                b, t0 + index * 120_000 + 60_000, weight,
            )
        }
        return engine.nextEvidence(
            b, a, t0 + starts * 120_000,
        )
    }

    @Test
    fun twoStartsNeverLabelThreeWithinHourDo() {
        assertFalse(
            DikcizGraphFollow.mayNameAnchor(
                evidenceAfter(2, 1.0),
            ),
        )
        assertTrue(
            DikcizGraphFollow.mayNameAnchor(
                evidenceAfter(3, 1.0),
            ),
        )
    }

    @Test
    fun fourDockStartsDoNotLabelFiveDo() {
        assertFalse(
            DikcizGraphFollow.mayNameAnchor(
                evidenceAfter(4, 0.5),
            ),
        )
        assertTrue(
            DikcizGraphFollow.mayNameAnchor(
                evidenceAfter(5, 0.5),
            ),
        )
    }

    @Test
    fun whyLabelBlockedBelowEvidenceGate() {
        val signal = SurfaceSignal(
            frecency = 0.1, follow = 1.0,
            time = 0.0, burst = 0.0,
        )
        val weights = SurfaceWeights.TASKBAR
        val utility = DikcizSurfaceSignals.utility(
            signal, weights, 1.0,
        )
        fun reason(allowed: Boolean) = DikcizWhyLabels.reason(
            WhyInput(
                place = WhyPlace.SMART,
                ageMs = 2 * 60 * 60_000L,
                utility = utility,
                signal = signal,
                weights = weights,
                demotion = 1.0,
                bestOffSurface = utility - 0.01,
                frecencyRank = 20,
                anchorNameable = true,
                followLabelAllowed = allowed,
            ),
        )
        assertEquals(WhyReason.AFTER_APP, reason(true))
        assertFalse(reason(false) == WhyReason.AFTER_APP)
    }
}
