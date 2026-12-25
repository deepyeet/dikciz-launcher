package org.fossify.home.dikciz.ui

import android.view.HapticFeedbackConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** PL-1.3: motion tokens, progress spring, haptic mapping. */
class UiMotionHapticsTest {
    @Test
    fun leavingIsFasterThanArriving() {
        assertTrue(UiMotion.OUT_MS < UiMotion.IN_MS)
        assertEquals(100L, UiMotion.durationMs(UiMotion.MOVE_MS, true))
        assertEquals(300L, UiMotion.durationMs(UiMotion.MOVE_MS, false))
    }

    @Test
    fun fingerFollowsAndCanReverseMidFlight() {
        val transition = UiProgressTransition()
        transition.dragTo(0.4f, 2f)
        assertEquals(0.4f, transition.progress)
        assertEquals(1f, transition.release())
        repeat(10) { transition.step(1f / 60f) }
        val midFlight = transition.progress
        assertTrue(midFlight > 0.4f)
        // Stop and turn back at any time.
        transition.dragTo(midFlight, -2f)
        assertEquals(0f, transition.release())
        repeat(240) { transition.step(1f / 60f) }
        assertTrue(transition.settled)
        assertEquals(0f, transition.progress)
    }

    @Test
    fun flingVelocityDecidesTarget() {
        val transition = UiProgressTransition()
        transition.dragTo(0.2f, 3f)
        assertEquals(1f, transition.release())
        transition.dragTo(0.8f, -3f)
        assertEquals(0f, transition.release())
    }

    @Test
    fun followSpringDoesNotBounceSettleDoes() {
        assertFalse(
            UiProgressTransition.followOvershoots(0f, 1f, 0f),
        )
        val settle = UiProgressTransition(bounce = true)
        settle.animateTo(1f)
        var overshot = false
        repeat(240) {
            if (settle.step(1f / 120f) > 1.001f) overshot = true
        }
        assertTrue(overshot)
        assertTrue(settle.settled)
    }

    @Test
    fun reducedMotionLandsWithoutTravel() {
        val transition = UiProgressTransition(reducedMotion = true)
        transition.dragTo(0.3f, 0f)
        assertEquals(0.3f, transition.progress)
        transition.animateTo(1f)
        assertEquals(1f, transition.progress)
        assertTrue(transition.settled)
    }

    @Test
    fun hapticMappingBySdkLevel() {
        assertEquals(
            HapticFeedbackConstants.LONG_PRESS,
            UiHaptics.constantFor(UiHaptic.MenuOpens, 35),
        )
        assertEquals(
            HapticFeedbackConstants.DRAG_START,
            UiHaptics.constantFor(UiHaptic.DragBegins, 34),
        )
        assertEquals(
            HapticFeedbackConstants.LONG_PRESS,
            UiHaptics.constantFor(UiHaptic.DragBegins, 33),
        )
        assertEquals(
            HapticFeedbackConstants.TOGGLE_ON,
            UiHaptics.constantFor(UiHaptic.SwitchOn, 34),
        )
        assertEquals(
            HapticFeedbackConstants.CONTEXT_CLICK,
            UiHaptics.constantFor(UiHaptic.SwitchOff, 30),
        )
        assertEquals(
            HapticFeedbackConstants.CONFIRM,
            UiHaptics.constantFor(UiHaptic.Done, 30),
        )
        assertEquals(
            HapticFeedbackConstants.REJECT,
            UiHaptics.constantFor(UiHaptic.Refused, 30),
        )
        assertEquals(
            HapticFeedbackConstants.CLOCK_TICK,
            UiHaptics.constantFor(UiHaptic.Step, 29),
        )
        // Eight meanings, distinct on a current phone except
        // the two switch directions sharing a family.
        val constants = UiHaptic.entries.map {
            UiHaptics.constantFor(it, 35)
        }
        assertEquals(8, constants.distinct().size)
    }
}
