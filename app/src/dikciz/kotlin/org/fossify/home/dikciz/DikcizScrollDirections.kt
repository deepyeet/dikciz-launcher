package org.fossify.home.dikciz

import android.view.View
import android.view.ViewGroup

/**
 * Which way the content under a finger can still scroll.
 * [canScrollUp] means toward the top (more above, a
 * swipe-down scrolls it); [canScrollDown] means toward the
 * bottom (more below, a swipe-up scrolls it). Same meaning
 * as the HTML widgets' `scrollRegion` declaration, so the
 * gesture context reads both the same way.
 */
internal data class DikcizScrollDirections(
    val canScrollUp: Boolean = false,
    val canScrollDown: Boolean = false,
) {
    val any: Boolean
        get() = canScrollUp || canScrollDown

    operator fun plus(other: DikcizScrollDirections): DikcizScrollDirections =
        DikcizScrollDirections(
            canScrollUp = canScrollUp || other.canScrollUp,
            canScrollDown = canScrollDown || other.canScrollDown,
        )
}

/**
 * Whether anything drawn under the finger can still scroll,
 * and which way, so a vertical drag there scrolls it while
 * it can and pages only at its edge. Both directions are
 * probed: a native list (Google Calendar) that was scrolled
 * down must keep a swipe-down too, not just the swipe-up
 * that took it there.
 */
internal fun View.scrollDirectionsAt(
    rawX: Float,
    rawY: Float,
): DikcizScrollDirections {
    if (visibility != View.VISIBLE) return DikcizScrollDirections()
    val location = IntArray(2)
    getLocationOnScreen(location)
    if (rawX < location[0] || rawX >= location[0] + width ||
        rawY < location[1] || rawY >= location[1] + height
    ) {
        return DikcizScrollDirections()
    }
    var directions = DikcizScrollDirections(
        canScrollUp = canScrollVertically(-1),
        canScrollDown = canScrollVertically(1),
    )
    val group = this as? ViewGroup ?: return directions
    for (index in 0 until group.childCount) {
        directions += group.getChildAt(index)
            .scrollDirectionsAt(rawX, rawY)
        if (directions.canScrollUp && directions.canScrollDown) break
    }
    return directions
}
