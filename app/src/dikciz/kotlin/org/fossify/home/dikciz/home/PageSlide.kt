package org.fossify.home.dikciz.home

import android.view.Choreographer
import android.view.View
import kotlin.math.abs
import kotlin.math.sign
import org.fossify.home.dikciz.DikcizHomeActivity
import org.fossify.home.dikciz.DikcizPageDrag
import org.fossify.home.dikciz.DikcizPageGridLayout
import org.fossify.home.dikciz.PageMoveDirection
import org.fossify.home.dikciz.PageNavigationAxis
import org.fossify.home.dikciz.selectedPage
import org.fossify.home.dikciz.ui.UiHaptic
import org.fossify.home.dikciz.ui.UiHaptics
import org.fossify.home.dikciz.ui.UiMotion
import org.fossify.home.dikciz.ui.UiProgressTransition

/**
 * PL-5.2: the pages under a finger. Draws a [PageMovement]:
 * only the two pages at its position are on screen, each as a
 * cached picture while moving. The page is selected when the
 * finger lifts and the rest of the way is the same spring the
 * app list uses; the next finger may take it over.
 */
internal class PageSlide(
    private val activity: DikcizHomeActivity,
    private val pages: PageHost,
) : DikcizPageDrag {
    private var movement: PageMovement? = null
    private var axis = PageNavigationAxis.Horizontal
    private var frame: Choreographer.FrameCallback? = null
    private var limitFelt = false

    /** The page this movement is selecting right now. */
    private var selecting: String? = null

    val active: Boolean
        get() = movement != null

    fun keeps(pageID: String): Boolean = selecting == pageID

    private fun extent(): Float = when (axis) {
        PageNavigationAxis.Horizontal -> activity.pageCanvasHost.width
        PageNavigationAxis.Vertical -> activity.pageCanvasHost.height
    }.toFloat()

    override fun begin(direction: PageMoveDirection): Boolean {
        abort()
        val configuration = activity.homeConfiguration ?: return false
        val selected = configuration.selectedPage() ?: return false
        axis = if (direction.columnOffset != 0) {
            PageNavigationAxis.Horizontal
        } else {
            PageNavigationAxis.Vertical
        }
        if (extent() <= 0f) return false
        val movingAxis = axis
        movement = PageMovement(
            PageStrip(selected.id) { pageID, step ->
                val toward = PageMotionRules.direction(movingAxis, step)
                if (PageMotionRules.pagingAllowed(toward, configuration.gestures)) {
                    configuration.neighborPage(pageID, toward)?.id
                } else {
                    null
                }
            },
        )
        limitFelt = false
        pages.cancelPreparation()
        pages.indicators.showTemporarily()
        place()
        return true
    }

    override fun catchMovement(): PageNavigationAxis? {
        val current = movement ?: return null
        if (current.held) return null
        if (abs(current.heading - current.position) < PageMotionRules.ARRIVED_FRACTION) {
            finish()
            return null
        }
        stopFrame()
        current.catchNow()
        limitFelt = false
        return axis
    }

    override fun move(travelPixels: Float) {
        val current = movement ?: return
        val extent = extent().takeIf { it > 0f } ?: return
        val density = activity.resources.displayMetrics.density
        current.drag(travelPixels / extent, PageMotionRules.LIMIT_DP * density / extent)
        if (current.resisting && !limitFelt) {
            limitFelt = true
            UiHaptics.perform(activity.pageCanvasHost, UiHaptic.LimitReached)
        }
        place()
    }

    override fun end(travelPixels: Float, velocityPixelsPerSecond: Float) {
        val current = movement ?: return
        move(travelPixels)
        current.release(
            velocityPixelsPerSecond / activity.resources.displayMetrics.density,
        )
        select(current)
        settle(current, velocityPixelsPerSecond)
    }

    override fun cancel() {
        val current = movement ?: return
        current.cancel()
        select(current)
        settle(current, 0f)
    }

    /** Select the page the movement heads to, keeping the movement. */
    private fun select(current: PageMovement) {
        val target = current.pageAt(current.heading) ?: return
        if (target == activity.homeConfiguration?.selectedPageID) return
        selecting = target
        try {
            activity.selectPage(target)
        } finally {
            selecting = null
        }
    }

    private fun settle(current: PageMovement, velocityPixelsPerSecond: Float) {
        // Selecting can refuse or end the movement.
        if (movement !== current) return
        stopFrame()
        val selected = activity.homeConfiguration?.selectedPageID
        if (current.pageAt(current.heading) != selected) {
            finish()
            return
        }
        val target = current.heading.toFloat()
        val distance = target - current.position
        if (abs(distance) < CLOSE_ENOUGH) {
            finish()
            return
        }
        if (UiMotion.reducedMotion(activity)) {
            finish()
            pages.fadeIn(activity.widgetContainer)
            return
        }
        // One page of spring travel: the rest is already behind.
        val toward = sign(distance)
        val spring = UiProgressTransition()
        val velocity = -velocityPixelsPerSecond / extent() * toward
        spring.dragTo(1f - abs(distance), velocity)
        spring.animateTo(1f, velocity)
        var previous = 0L
        val callback = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                val step = if (previous == 0L) {
                    FIRST_STEP_SECONDS
                } else {
                    (frameTimeNanos - previous) / NANOS_PER_SECOND
                }
                previous = frameTimeNanos
                val progress = spring.step(step.coerceIn(0f, MAXIMUM_STEP_SECONDS))
                    .coerceAtMost(1f)
                current.settleAt(target - toward * (1f - progress))
                if (spring.settled || 1f - progress < CLOSE_ENOUGH) {
                    finish()
                } else {
                    place()
                    Choreographer.getInstance().postFrameCallback(this)
                }
            }
        }
        frame = callback
        Choreographer.getInstance().postFrameCallback(callback)
    }

    private fun place() {
        val current = movement ?: return
        val shown = current.visiblePages().mapNotNull { (index, pageID) ->
            canvas(pageID)?.let { index to it }
        }
        pages.canvases.values.forEach { canvas ->
            if (shown.none { it.second === canvas }) rest(canvas, View.INVISIBLE)
        }
        val extent = extent()
        shown.forEach { (index, canvas) ->
            canvas.animate().cancel()
            canvas.alpha = 1f
            val offset = (index - current.position) * extent
            canvas.translationX =
                if (axis == PageNavigationAxis.Horizontal) offset else 0f
            canvas.translationY =
                if (axis == PageNavigationAxis.Vertical) offset else 0f
            if (canvas.layerType != View.LAYER_TYPE_HARDWARE) {
                canvas.setLayerType(View.LAYER_TYPE_HARDWARE, null)
            }
            canvas.visibility = View.VISIBLE
        }
    }

    private fun canvas(pageID: String): DikcizPageGridLayout? {
        pages.canvases[pageID]?.let { return it }
        val configuration = activity.homeConfiguration ?: return null
        val page = configuration.pages.firstOrNull { it.id == pageID } ?: return null
        val resident = activity.widgetContainer
        return pages.create(configuration, page).apply {
            isHorizontalRailVisible = resident.isHorizontalRailVisible
            isVerticalRailVisible = resident.isVerticalRailVisible
        }
    }

    private fun rest(canvas: View, visibility: Int) {
        canvas.translationX = 0f
        canvas.translationY = 0f
        if (canvas.layerType != View.LAYER_TYPE_NONE) {
            canvas.setLayerType(View.LAYER_TYPE_NONE, null)
        }
        canvas.visibility = visibility
    }

    private fun stopFrame() {
        frame?.let { Choreographer.getInstance().removeFrameCallback(it) }
        frame = null
    }

    /** Arrived: the selected page alone, then ready the neighbours. */
    private fun finish() {
        if (movement == null) return
        abort()
        pages.schedulePreparation()
    }

    /** End any movement at once on the selected page. */
    fun abort() {
        stopFrame()
        if (movement == null) return
        movement = null
        pages.canvases.values.forEach { canvas ->
            rest(
                canvas,
                if (canvas === activity.widgetContainer) View.VISIBLE else View.INVISIBLE,
            )
        }
    }

    private companion object {
        const val FIRST_STEP_SECONDS = 1f / 60f
        const val MAXIMUM_STEP_SECONDS = 1f / 20f
        const val NANOS_PER_SECOND = 1_000_000_000f
        const val CLOSE_ENOUGH = 0.002f
    }
}
