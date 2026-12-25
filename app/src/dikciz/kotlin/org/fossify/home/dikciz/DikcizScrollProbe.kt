package org.fossify.home.dikciz

import android.view.View
import android.view.ViewGroup

/**
 * PL-4.3 precedence: whether anything drawn under the finger
 * can still move up, so a swipe-up there scrolls it.
 */
internal fun View.hasScrollableContentAt(rawX: Float, rawY: Float): Boolean {
    if (visibility != View.VISIBLE) return false
    val location = IntArray(2)
    getLocationOnScreen(location)
    if (rawX < location[0] || rawX >= location[0] + width ||
        rawY < location[1] || rawY >= location[1] + height
    ) {
        return false
    }
    if (canScrollVertically(1)) return true
    val group = this as? ViewGroup ?: return false
    return (0 until group.childCount).any {
        group.getChildAt(it).hasScrollableContentAt(rawX, rawY)
    }
}
