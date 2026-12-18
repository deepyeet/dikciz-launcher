package org.fossify.home.dikciz

import kotlin.math.abs

/**
 * Pure tap-resolution rules shared by icon tiles and the app-group
 * panel.
 *
 * A tap whose finger drifts past the touch slop is still a tap when
 * it is released inside the tile: standard Android click semantics
 * keep the pressed state until the finger leaves the view, and the
 * slop exists for scroll interception, not for cancelling clicks.
 * The previous tile handling cleared the pending tap on the first
 * move past slop, so the release had no click left to fire and the
 * tap silently did nothing; the group panel's ScrollView stole the
 * same drifting taps by intercepting at the stock slop.
 */
internal object DikcizTapGesture {
    /** Release inside the tile bounds (raw/screen coordinates). */
    fun releaseInsideTile(
        rawX: Float,
        rawY: Float,
        tileLeft: Int,
        tileTop: Int,
        tileWidth: Int,
        tileHeight: Int,
    ): Boolean =
        rawX >= tileLeft && rawX < tileLeft + tileWidth &&
            rawY >= tileTop && rawY < tileTop + tileHeight

    /**
     * Whether a pending icon-tile press still resolves as a tap on
     * release: not move-ready (that is a long press), not expired
     * by a long press after drifting, and released inside the tile.
     */
    fun resolvesAsTap(
        isMoveReady: Boolean,
        isTapExpired: Boolean,
        releasedInsideTile: Boolean,
    ): Boolean = !isMoveReady && !isTapExpired && releasedInsideTile

    /**
     * Group-panel scroll interception: only a deliberate vertical
     * drag steals the touch from a member tile. The stock
     * ScrollView slop (~8dp) is inside normal tap drift, so member
     * taps with slight finger roll were cancelled before release.
     */
    fun panelShouldIntercept(
        deltaX: Float,
        deltaY: Float,
        interceptSlopPixels: Float,
    ): Boolean =
        abs(deltaY) > interceptSlopPixels && abs(deltaY) > abs(deltaX)

    /** Panel intercept slop: three stock slops, at least 24dp. */
    fun panelInterceptSlopPixels(touchSlopPixels: Int, density: Float): Float =
        maxOf(touchSlopPixels * 3f, PANEL_INTERCEPT_MINIMUM_DP * density)

    private const val PANEL_INTERCEPT_MINIMUM_DP = 24f
}
