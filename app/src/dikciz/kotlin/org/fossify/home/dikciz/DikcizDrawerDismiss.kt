package org.fossify.home.dikciz

import kotlin.math.abs

/**
 * Pure swipe-down-to-close claim for the app drawer, kept
 * separate from touch plumbing so the thresholds are unit
 * testable. A drag only becomes a dismiss when it started where
 * a downward pull cannot mean "scroll the list" (header/search,
 * or the list already scrolled to its top), moves down past
 * touch slop, and stays vertically dominant. Release follows
 * [org.fossify.home.dikciz.drawer.DrawerDragRules].
 */
internal object DikcizDrawerDismiss {
    fun shouldIntercept(
        startedAtListTop: Boolean,
        dxPixels: Float,
        dyPixels: Float,
        touchSlopPixels: Int,
    ): Boolean =
        startedAtListTop &&
            dyPixels > touchSlopPixels &&
            dyPixels > abs(dxPixels)
}
