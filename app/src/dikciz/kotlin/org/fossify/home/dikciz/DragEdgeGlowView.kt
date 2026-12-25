package org.fossify.home.dikciz

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import androidx.core.graphics.ColorUtils
import org.fossify.home.dikciz.ui.UiMotion
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTheme

/**
 * PL-6.3 edge glow view: glows along whichever screen or list edge
 * ([DragEdgeDirection]) currently has a running edge-turn or edge-scroll clock.
 * Kit-only colours (`UiTheme.current.accent` via `ColorUtils`).
 */
internal class DragEdgeGlowView(
    context: Context,
) : View(context) {

    var activeEdge: DragEdgeDirection? = null
        set(value) {
            if (field == value) return
            field = value
            cachedShaderEdge = null
            val reduced = UiMotion.reducedMotion(context)
            if (value == null) {
                if (reduced) {
                    animate().cancel()
                    alpha = 0f
                    visibility = GONE
                } else {
                    animate()
                        .alpha(0f)
                        .setDuration(UiMotion.QUICK_MS)
                        .setInterpolator(UiMotion.outInterpolator)
                        .withEndAction {
                            if (activeEdge == null) visibility = GONE
                        }
                        .start()
                }
            } else {
                visibility = VISIBLE
                if (reduced) {
                    animate().cancel()
                    alpha = 1f
                } else {
                    animate().cancel()
                    if (alpha < 0.05f) alpha = 0f
                    animate()
                        .alpha(1f)
                        .setDuration(UiMotion.QUICK_MS)
                        .setInterpolator(UiMotion.inInterpolator)
                        .start()
                }
            }
            invalidate()
        }

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var cachedShaderEdge: DragEdgeDirection? = null
    private var cachedWidth: Int = 0
    private var cachedHeight: Int = 0
    private var cachedAccent: Int = 0

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        visibility = GONE
        alpha = 0f
    }

    /** Instant visibility for deterministic golden captures (no animator needed). */
    fun showEdgeImmediate(edge: DragEdgeDirection?) {
        animate().cancel()
        activeEdge = edge
        if (edge != null) {
            visibility = VISIBLE
            alpha = 1f
        } else {
            visibility = GONE
            alpha = 0f
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val edge = activeEdge ?: return
        if (width <= 0 || height <= 0) return
        val palette = UiTheme.current
        val bandPx = UiSize.dp(EDGE_GLOW_BAND_DP, resources.displayMetrics.density)
            .toFloat()
            .coerceAtMost(minOf(width, height) / 2f)
        if (cachedShaderEdge != edge ||
            cachedWidth != width ||
            cachedHeight != height ||
            cachedAccent != palette.accent
        ) {
            val strong = ColorUtils.setAlphaComponent(palette.accent, EDGE_GLOW_ALPHA)
            val transparent = ColorUtils.setAlphaComponent(palette.accent, 0)
            glowPaint.shader = when (edge) {
                DragEdgeDirection.Left -> LinearGradient(
                    0f, 0f, bandPx, 0f, strong, transparent, Shader.TileMode.CLAMP,
                )
                DragEdgeDirection.Right -> LinearGradient(
                    width.toFloat(), 0f, width - bandPx, 0f, strong, transparent, Shader.TileMode.CLAMP,
                )
                DragEdgeDirection.Up -> LinearGradient(
                    0f, 0f, 0f, bandPx, strong, transparent, Shader.TileMode.CLAMP,
                )
                DragEdgeDirection.Down -> LinearGradient(
                    0f, height.toFloat(), 0f, height - bandPx, strong, transparent, Shader.TileMode.CLAMP,
                )
            }
            cachedShaderEdge = edge
            cachedWidth = width
            cachedHeight = height
            cachedAccent = palette.accent
        }
        when (edge) {
            DragEdgeDirection.Left -> canvas.drawRect(0f, 0f, bandPx, height.toFloat(), glowPaint)
            DragEdgeDirection.Right -> canvas.drawRect(width - bandPx, 0f, width.toFloat(), height.toFloat(), glowPaint)
            DragEdgeDirection.Up -> canvas.drawRect(0f, 0f, width.toFloat(), bandPx, glowPaint)
            DragEdgeDirection.Down -> canvas.drawRect(0f, height - bandPx, width.toFloat(), height.toFloat(), glowPaint)
        }
    }

    private companion object {
        const val EDGE_GLOW_BAND_DP = 32
        const val EDGE_GLOW_ALPHA = 112 // ~44% accent glow at edge fading to 0
    }
}

/**
 * Clock-driven edge auto-scroll driver for scrollable lists/grids during drag (PL-6.3):
 * wraps [DragListEdgeScrollState] with a [Handler] timer so holding a dragged item
 * still near a scroll edge scrolls steadily without needing finger movement, and
 * optionally drives a [DragEdgeGlowView].
 */
internal class DragListEdgeDriver(
    private val viewport: View,
    private val canScroll: (DragEdgeDirection) -> Boolean,
    private val performScroll: (DragEdgeDirection, Int) -> Unit,
    private val glowView: DragEdgeGlowView? = null,
    private val edgeZoneDp: Float = LIST_EDGE_ZONE_DP,
    private val handler: Handler = Handler(Looper.getMainLooper()),
) {
    private val state = DragListEdgeScrollState(edgeZoneDp = edgeZoneDp)
    private val location = IntArray(2)
    private var tickRunnable: Runnable? = null

    fun update(rawX: Float, rawY: Float) {
        if (viewport.width <= 0 || viewport.height <= 0) {
            stop()
            return
        }
        val density = viewport.resources.displayMetrics.density
        viewport.getLocationOnScreen(location)
        val xDp = (rawX - location[0]) / density
        val yDp = (rawY - location[1]) / density
        val widthDp = viewport.width / density
        val heightDp = viewport.height / density
        val step = state.update(
            xDp = xDp,
            yDp = yDp,
            widthDp = widthDp,
            heightDp = heightDp,
            atMs = SystemClock.elapsedRealtime(),
            canScrollLeft = canScroll(DragEdgeDirection.Left),
            canScrollRight = canScroll(DragEdgeDirection.Right),
            canScrollUp = canScroll(DragEdgeDirection.Up),
            canScrollDown = canScroll(DragEdgeDirection.Down),
        )
        applyStep(step)
    }

    fun stop() {
        tickRunnable?.let(handler::removeCallbacks)
        tickRunnable = null
        state.reset()
        glowView?.activeEdge = null
    }

    private fun applyStep(step: DragListEdgeScrollState.Step) {
        glowView?.activeEdge = step.activeEdge
        step.scrollNow?.let { direction ->
            val stepPx = UiSize.dp(LIST_SCROLL_STEP_DP, viewport.resources.displayMetrics.density)
            performScroll(direction, stepPx)
        }
        val nextDelay = step.nextTickInMs
        if (nextDelay == null) {
            tickRunnable?.let(handler::removeCallbacks)
            tickRunnable = null
            return
        }
        if (tickRunnable == null) {
            val runnable = Runnable {
                tickRunnable = null
                val active = state.activeEdge ?: return@Runnable
                val tick = state.onClockTick(
                    atMs = SystemClock.elapsedRealtime(),
                    canScrollInActive = canScroll(active),
                )
                applyStep(tick)
            }
            tickRunnable = runnable
            handler.postDelayed(runnable, nextDelay)
        }
    }

    private companion object {
        const val LIST_EDGE_ZONE_DP = 48f
        const val LIST_SCROLL_STEP_DP = 14
    }
}
