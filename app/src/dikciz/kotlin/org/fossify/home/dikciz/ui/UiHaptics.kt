package org.fossify.home.dikciz.ui

import android.annotation.SuppressLint
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View

/** Eight vibration meanings instead of one buzz (plan 1.6). */
internal enum class UiHaptic {
    MenuOpens,
    DragBegins,
    LimitReached,
    Step,
    SwitchOn,
    SwitchOff,
    Done,
    Refused,
}

/**
 * The kit maps meanings to Android's constants. The finer
 * ones exist from Android 14 (steps, limits, switches, drag)
 * or 11 (done, refused); older phones get the nearest one.
 * One setting (appearance.haptics) turns them all off. No
 * permission is needed.
 */
internal object UiHaptics {
    // Every API 30/34 constant is guarded by the sdkInt
    // parameter (kept as a parameter so unit tests can pin
    // the fallback table); lint cannot see through it.
    @SuppressLint("InlinedApi")
    fun constantFor(haptic: UiHaptic, sdkInt: Int): Int = when (haptic) {
        UiHaptic.MenuOpens -> HapticFeedbackConstants.LONG_PRESS
        UiHaptic.DragBegins ->
            if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                HapticFeedbackConstants.DRAG_START
            } else {
                HapticFeedbackConstants.LONG_PRESS
            }
        UiHaptic.LimitReached ->
            if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                HapticFeedbackConstants.SEGMENT_TICK
            } else {
                HapticFeedbackConstants.CLOCK_TICK
            }
        UiHaptic.Step ->
            if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                HapticFeedbackConstants.SEGMENT_FREQUENT_TICK
            } else {
                HapticFeedbackConstants.CLOCK_TICK
            }
        UiHaptic.SwitchOn ->
            if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                HapticFeedbackConstants.TOGGLE_ON
            } else {
                HapticFeedbackConstants.CONTEXT_CLICK
            }
        UiHaptic.SwitchOff ->
            if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                HapticFeedbackConstants.TOGGLE_OFF
            } else {
                HapticFeedbackConstants.CONTEXT_CLICK
            }
        UiHaptic.Done ->
            if (sdkInt >= Build.VERSION_CODES.R) {
                HapticFeedbackConstants.CONFIRM
            } else {
                HapticFeedbackConstants.CONTEXT_CLICK
            }
        UiHaptic.Refused ->
            if (sdkInt >= Build.VERSION_CODES.R) {
                HapticFeedbackConstants.REJECT
            } else {
                HapticFeedbackConstants.LONG_PRESS
            }
    }

    fun perform(view: View, haptic: UiHaptic) {
        if (!UiTheme.hapticsEnabled) return
        view.performHapticFeedback(
            constantFor(haptic, Build.VERSION.SDK_INT),
        )
    }
}
