package org.fossify.home.dikciz

import kotlin.math.abs

/**
 * Pure swipe-down-to-close decision for the app drawer, kept
 * separate from touch plumbing so the thresholds are unit
 * testable. A drag only becomes a dismiss when it started where
 * a downward pull cannot mean "scroll the list" (header/search,
 * or the list already scrolled to its top), moves down past
 * touch slop, and stays vertically dominant.
 */
internal object DikcizDrawerDismiss {
    /** Drag distance (dp) past which release closes the drawer. */
    const val CLOSE_THRESHOLD_DP = 96

    fun shouldIntercept(
        startedAtListTop: Boolean,
        dxPixels: Float,
        dyPixels: Float,
        touchSlopPixels: Int,
    ): Boolean =
        startedAtListTop &&
            dyPixels > touchSlopPixels &&
            dyPixels > abs(dxPixels)

    fun shouldCloseOnRelease(
        dyPixels: Float,
        density: Float,
    ): Boolean = dyPixels >= CLOSE_THRESHOLD_DP * density

    /** Drawer follows the finger, never above its resting place. */
    fun dragTranslation(dyPixels: Float): Float = dyPixels.coerceAtLeast(0f)
}
