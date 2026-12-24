package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TB1 signal contract (amendment v2 §3): fixed weights, no
 * renormalization, `0.0` = no evidence, demotion continuous.
 */
class DikcizSurfaceSignalsTest {

    @Test
    fun weightsSumToOne() {
        for (weights in listOf(SurfaceWeights.TASKBAR, SurfaceWeights.FREQUENT)) {
            val sum = weights.frecency + weights.follow + weights.time + weights.burst
            assertEquals(1.0, sum, 1e-12)
        }
        assertEquals(0.0, SurfaceWeights.TASKBAR.burst, 0.0)
    }

    @Test
    fun normalizeFrecencyIsLogRatioToMax() {
        assertTrue(DikcizSurfaceSignals.normalizeFrecency(emptyMap()).isEmpty())
        val normalized = DikcizSurfaceSignals.normalizeFrecency(
            mapOf("top" to 3.0, "half" to 1.0, "none" to 0.0),
        )
        assertEquals(1.0, normalized.getValue("top"), 1e-12)
        // ln(2) / ln(4) = 0.5
        assertEquals(0.5, normalized.getValue("half"), 1e-12)
        assertEquals(0.0, normalized.getValue("none"), 0.0)
    }

    @Test
    fun normalizeFrecencyDenominatorFloorsAtOne() {
        // Fmax < 1: denominator is ln(1 + 1), not ln(1 + Fmax).
        val normalized = DikcizSurfaceSignals.normalizeFrecency(
            mapOf("a" to 1.0, "b" to 0.0),
        )
        assertEquals(1.0, normalized.getValue("a"), 1e-12)
        val small = DikcizSurfaceSignals.normalizeFrecency(mapOf("a" to 0.5))
        assertTrue(small.getValue("a") < 1.0)
        assertTrue(small.getValue("a") > 0.0)
    }

    @Test
    fun normalizeFrecencyTreatsBadValuesAsNoEvidence() {
        val normalized = DikcizSurfaceSignals.normalizeFrecency(
            mapOf("neg" to -5.0, "nan" to Double.NaN, "top" to 3.0),
        )
        assertEquals(0.0, normalized.getValue("neg"), 0.0)
        assertEquals(0.0, normalized.getValue("nan"), 0.0)
        assertEquals(1.0, normalized.getValue("top"), 1e-12)
    }

    @Test
    fun normalizeLiftClampsAndHandlesBadCap() {
        assertEquals(0.5, DikcizSurfaceSignals.normalizeLift(0.25, 0.5), 1e-12)
        assertEquals(1.0, DikcizSurfaceSignals.normalizeLift(2.0, 0.5), 0.0)
        assertEquals(0.0, DikcizSurfaceSignals.normalizeLift(-1.0, 0.5), 0.0)
        assertEquals(0.0, DikcizSurfaceSignals.normalizeLift(0.25, 0.0), 0.0)
        assertEquals(0.0, DikcizSurfaceSignals.normalizeLift(0.25, -1.0), 0.0)
        assertEquals(0.0, DikcizSurfaceSignals.normalizeLift(Double.NaN, 0.5), 0.0)
        assertEquals(0.0, DikcizSurfaceSignals.normalizeLift(0.25, Double.NaN), 0.0)
    }

    @Test
    fun utilityIsWeightedSumTimesDemotion() {
        val signal = SurfaceSignal(frecency = 0.8, follow = 0.5, time = 0.4, burst = 1.0)
        // Taskbar ignores burst: 0.25*0.8 + 0.60*0.5 + 0.15*0.4 = 0.56
        assertEquals(
            0.56,
            DikcizSurfaceSignals.utility(signal, SurfaceWeights.TASKBAR),
            1e-12,
        )
        // Frequent: 0.30*0.8 + 0.50*0.5 + 0.15*0.4 + 0.05*1.0 = 0.60
        assertEquals(
            0.60,
            DikcizSurfaceSignals.utility(signal, SurfaceWeights.FREQUENT),
            1e-12,
        )
    }

    @Test
    fun demotionIsContinuous() {
        val signal = SurfaceSignal(frecency = 1.0, follow = 0.0, time = 0.0, burst = 0.0)
        val at03 = DikcizSurfaceSignals.utility(signal, SurfaceWeights.TASKBAR, demotion = 0.3)
        val at06 = DikcizSurfaceSignals.utility(signal, SurfaceWeights.TASKBAR, demotion = 0.6)
        assertEquals(0.25 * 0.3, at03, 1e-12)
        assertEquals(0.25 * 0.6, at06, 1e-12)
        assertTrue(at03 < at06)
        assertEquals(
            0.0,
            DikcizSurfaceSignals.utility(signal, SurfaceWeights.TASKBAR, demotion = 0.0),
            0.0,
        )
    }

    @Test
    fun zeroSignalAndSwitchedOffProviderGiveSameOrder() {
        // Provider off = follow 0.0 for everyone (§3.1); weights
        // are never renormalized, so the order must not move.
        val apps = mapOf(
            "a" to SurfaceSignal(frecency = 0.9, follow = 0.0, time = 0.1, burst = 0.0),
            "b" to SurfaceSignal(frecency = 0.5, follow = 0.0, time = 0.9, burst = 0.0),
            "c" to SurfaceSignal(frecency = 0.1, follow = 0.0, time = 0.2, burst = 0.0),
        )
        val orderWithZero = apps.entries
            .sortedByDescending { DikcizSurfaceSignals.utility(it.value, SurfaceWeights.TASKBAR) }
            .map { it.key }
        val noFollowWeights = SurfaceWeights(frecency = 0.25, follow = 0.0, time = 0.15, burst = 0.0)
        val orderProviderOff = apps.entries
            .sortedByDescending { DikcizSurfaceSignals.utility(it.value, noFollowWeights) }
            .map { it.key }
        assertEquals(orderProviderOff, orderWithZero)
        assertEquals(listOf("b", "a", "c"), orderWithZero)
    }
}
