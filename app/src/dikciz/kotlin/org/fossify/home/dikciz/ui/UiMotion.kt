package org.fossify.home.dikciz.ui

import android.animation.TimeInterpolator
import android.provider.Settings
import android.content.Context
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * PL-1.3 motion tokens (plan 1.5). Leaving is always faster
 * than arriving. Less motion (Android animations off or the
 * appearance.reduceMotion switch) fades in 100ms and nothing
 * travels or grows; following the finger stays.
 */
internal object UiMotion {
    const val QUICK_MS = 100L
    const val OUT_MS = 150L
    const val IN_MS = 250L
    const val MOVE_MS = 300L
    const val REDUCED_FADE_MS = 100L

    /** Everything that leaves: speeding up. */
    val outInterpolator: TimeInterpolator = AccelerateInterpolator()

    /** Menu, message, dialog arriving: slowing down. */
    val inInterpolator: TimeInterpolator = DecelerateInterpolator()

    /** Something changes place: standard curve. */
    val moveInterpolator: TimeInterpolator =
        PathInterpolator(0.2f, 0f, 0f, 1f)

    fun reducedMotion(context: Context): Boolean {
        if (UiTheme.reduceMotion) return true
        val scale = Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
        return scale == 0f
    }

    /** Duration for a token under the current motion setting. */
    fun durationMs(tokenMs: Long, reduced: Boolean): Long =
        if (reduced) REDUCED_FADE_MS else tokenMs
}

/**
 * One finger-following transition for app list, pages, sheet
 * and the back gesture (plan 1.5). Whatever a finger moves
 * follows the finger and can be stopped and turned back at
 * any time: [dragTo] sets progress and velocity directly,
 * [release] settles with a spring that takes over the
 * finger's speed. Pure calculation, table-tested.
 *
 * Progress 0 = closed/at rest start, 1 = fully open/arrived.
 */
internal class UiProgressTransition(
    /** Spring stiffness; follow = no bounce, settle = slight. */
    private val bounce: Boolean = false,
    private val reducedMotion: Boolean = false,
) {
    var progress: Float = 0f
        private set
    var velocity: Float = 0f
        private set
    var target: Float = 0f
        private set
    var dragging: Boolean = false
        private set

    val settled: Boolean
        get() = !dragging &&
            abs(progress - target) < SETTLE_EPSILON &&
            abs(velocity) < SETTLE_VELOCITY

    /** Finger down / moving: progress follows exactly. */
    fun dragTo(newProgress: Float, newVelocity: Float) {
        dragging = true
        progress = newProgress.coerceIn(0f, 1f)
        velocity = newVelocity
        target = progress
    }

    /**
     * Finger lifts: settle to the nearest end, unless the
     * finger's speed already decided. Returns the target.
     */
    fun release(): Float {
        dragging = false
        target = when {
            velocity > FLING_VELOCITY -> 1f
            velocity < -FLING_VELOCITY -> 0f
            progress >= 0.5f -> 1f
            else -> 0f
        }
        if (reducedMotion) {
            // Nothing travels: the fade is the caller's 100ms;
            // progress lands on the target at once.
            progress = target
            velocity = 0f
        }
        return target
    }

    /** Programmatic open/close, interruptible by [dragTo]. */
    fun animateTo(newTarget: Float, initialVelocity: Float = 0f) {
        dragging = false
        target = newTarget.coerceIn(0f, 1f)
        velocity = initialVelocity
        if (reducedMotion) {
            progress = target
            velocity = 0f
        }
    }

    /**
     * Advance the spring by [dtSeconds]. Returns progress.
     * Critically damped (follow) or slightly underdamped
     * (settle, dropped icon / resized widget).
     */
    fun step(dtSeconds: Float): Float {
        if (dragging || settled || dtSeconds <= 0f) {
            if (settled) {
                progress = target
                velocity = 0f
            }
            return progress
        }
        // Sub-step for stability at low frame rates.
        var remaining = dtSeconds
        while (remaining > 0f) {
            val dt = minOf(remaining, MAX_STEP_SECONDS)
            remaining -= dt
            val displacement = progress - target
            val acceleration = -STIFFNESS * displacement -
                damping() * velocity
            velocity += acceleration * dt
            progress += velocity * dt
        }
        if (settled) {
            progress = target
            velocity = 0f
        }
        return progress
    }

    private fun damping(): Float {
        val critical = 2f * sqrt(STIFFNESS)
        return if (bounce) critical * SETTLE_DAMPING_RATIO else critical
    }

    companion object {
        private const val STIFFNESS = 320f
        private const val SETTLE_DAMPING_RATIO = 0.72f
        private const val FLING_VELOCITY = 1.2f
        private const val SETTLE_EPSILON = 0.001f
        private const val SETTLE_VELOCITY = 0.01f
        private const val MAX_STEP_SECONDS = 1f / 240f

        /**
         * Closed-form critically-damped check used by tests:
         * sign of approach never overshoots for follow.
         */
        fun followOvershoots(
            start: Float,
            target: Float,
            velocity: Float,
        ): Boolean {
            val transition = UiProgressTransition(bounce = false)
            transition.dragTo(start, velocity)
            transition.animateTo(target, velocity)
            val direction = sign(target - start)
            if (direction == 0f) return false
            repeat(240) {
                val value = transition.step(1f / 120f)
                if ((value - target) * direction > 0.001f) return true
            }
            return false
        }

        /** Exponential fade progress for reduced motion. */
        fun fadeProgress(elapsedMs: Long): Float =
            1f - exp(-elapsedMs.toFloat() / UiMotion.REDUCED_FADE_MS)
    }
}
