package org.fossify.home.dikciz.drawer

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.Choreographer
import android.view.View
import kotlin.math.abs
import org.fossify.home.dikciz.ui.UiMotion
import org.fossify.home.dikciz.ui.UiProgressTransition

/** PL-4.3 release rule for the finger-following app list. Pure. */
internal object DrawerDragRules {
    const val COMMIT_FRACTION = 0.30f
    const val COMMIT_VELOCITY_DP = 800f
    const val TAP_DURATION_MS = 250L

    /**
     * Whether letting go completes the movement. [fraction] and
     * [velocityDpPerSecond] are measured along the movement
     * (opening: upward; closing: downward). A fling back the
     * other way at the same speed always returns.
     */
    fun commits(fraction: Float, velocityDpPerSecond: Float): Boolean = when {
        velocityDpPerSecond >= COMMIT_VELOCITY_DP -> true
        velocityDpPerSecond <= -COMMIT_VELOCITY_DP -> false
        else -> fraction >= COMMIT_FRACTION
    }

    /** Fraction of [travel] the finger has covered, 0..1. */
    fun fraction(distance: Float, travel: Float): Float =
        if (travel <= 0f) 0f else (distance / travel).coerceIn(0f, 1f)
}

/**
 * Moves the app list between closed (progress 0, below the
 * screen) and open (progress 1): following a finger, settling
 * with the finger's speed, or playing the 250ms button-tap
 * movement. With less motion the finger is still followed;
 * the automatic part fades instead of travelling.
 */
internal class DrawerSlide(private val view: View) {
    var progress: Float = 1f
        private set

    private var animator: ValueAnimator? = null
    private var frame: Choreographer.FrameCallback? = null

    val running: Boolean
        get() = animator != null || frame != null

    private fun travel(): Float {
        val own = view.height
        if (own > 0) return own.toFloat()
        val parent = (view.parent as? View)?.height ?: 0
        if (parent > 0) return parent.toFloat()
        return view.resources.displayMetrics.heightPixels.toFloat()
    }

    fun travelPixels(): Float = travel()

    /** Finger position: progress follows exactly. */
    fun dragTo(value: Float) {
        stop()
        view.alpha = 1f
        place(value)
    }

    fun reset() {
        stop()
        view.alpha = 1f
        place(1f)
    }

    /** Cancel any running movement without its end callback. */
    fun stop() {
        frame?.let { Choreographer.getInstance().removeFrameCallback(it) }
        frame = null
        val running = animator ?: return
        animator = null
        running.removeAllListeners()
        running.removeAllUpdateListeners()
        running.cancel()
    }

    /** Button tap, Back and programmatic user moves. */
    fun play(open: Boolean, onEnd: () -> Unit) {
        stop()
        if (UiMotion.reducedMotion(view.context)) {
            fade(open, onEnd)
            return
        }
        view.alpha = 1f
        val from = progress
        val to = if (open) 1f else 0f
        val duration = if (open) UiMotion.IN_MS else UiMotion.OUT_MS
        val curve = if (open) UiMotion.inInterpolator else UiMotion.outInterpolator
        animate(from, to, duration, curve, ::place, onEnd)
    }

    /**
     * Finger lifted: spring to the decided end, taking over the
     * finger's speed ([velocityPixelsPerSecond], upward positive).
     */
    fun settle(
        open: Boolean,
        velocityPixelsPerSecond: Float,
        onEnd: () -> Unit,
    ) {
        stop()
        if (UiMotion.reducedMotion(view.context)) {
            fade(open, onEnd)
            return
        }
        val transition = UiProgressTransition()
        val velocity = velocityPixelsPerSecond / travel()
        transition.dragTo(progress, velocity)
        transition.animateTo(if (open) 1f else 0f, velocity)
        var previous = 0L
        val callback = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                val step = if (previous == 0L) {
                    FIRST_STEP_SECONDS
                } else {
                    (frameTimeNanos - previous) / NANOS_PER_SECOND
                }
                previous = frameTimeNanos
                place(transition.step(step.coerceIn(0f, MAXIMUM_STEP_SECONDS)))
                if (transition.settled ||
                    abs(transition.progress - transition.target) < CLOSE_ENOUGH
                ) {
                    frame = null
                    place(transition.target)
                    onEnd()
                } else {
                    Choreographer.getInstance().postFrameCallback(this)
                }
            }
        }
        frame = callback
        Choreographer.getInstance().postFrameCallback(callback)
    }

    private fun fade(open: Boolean, onEnd: () -> Unit) {
        val from = if (open) 0f else view.alpha
        if (open) {
            place(1f)
            view.alpha = from
        }
        val curve = if (open) UiMotion.inInterpolator else UiMotion.outInterpolator
        animate(from, if (open) 1f else 0f, UiMotion.REDUCED_FADE_MS, curve, { value ->
            view.alpha = value
        }) {
            if (!open) progress = 0f
            onEnd()
        }
    }

    private fun animate(
        from: Float,
        to: Float,
        durationMs: Long,
        curve: android.animation.TimeInterpolator,
        apply: (Float) -> Unit,
        onEnd: () -> Unit,
    ) {
        apply(from)
        animator = ValueAnimator.ofFloat(from, to).apply {
            duration = durationMs
            interpolator = curve
            addUpdateListener { apply(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    animator = null
                    apply(to)
                    onEnd()
                }
            })
            start()
        }
    }

    private fun place(value: Float) {
        progress = value.coerceIn(0f, 1f)
        view.translationY = travel() * (1f - progress)
    }

    private companion object {
        const val FIRST_STEP_SECONDS = 1f / 60f
        const val MAXIMUM_STEP_SECONDS = 1f / 20f
        const val NANOS_PER_SECOND = 1_000_000_000f
        const val CLOSE_ENOUGH = 0.002f
    }
}
