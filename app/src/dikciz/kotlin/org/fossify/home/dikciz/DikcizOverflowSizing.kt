package org.fossify.home.dikciz

/**
 * Overflow-safe sizing for fixed-count chrome rows (dock, chrome
 * shortcuts). At maximum counts the preferred button width does
 * not fit a 360dp screen (dock 8 x 56dp, shortcuts 8 x 48dp), so
 * buttons shrink evenly to fit the available width instead of
 * clipping the end of the row. Pure math, unit-tested.
 */
internal object DikcizOverflowSizing {
    /**
     * Per-button width in dp: [preferredDp] when [count] buttons
     * fit in [availableDp], otherwise an even share of the
     * available width. Never below 1dp, never above preferred.
     */
    fun fitButtonWidthDp(
        availableDp: Int,
        count: Int,
        preferredDp: Int,
    ): Int {
        if (count <= 0 || preferredDp <= 0) return preferredDp
        if (availableDp <= 0) return preferredDp
        val evenShare = availableDp / count
        return evenShare.coerceIn(1, preferredDp)
    }

    /**
     * Like [fitButtonWidthDp], but keeps [reserveDp] of the row
     * for a sibling (the page indicator sharing the chrome row)
     * as long as each button still gets [minimumDp].
     */
    fun fitButtonWidthDpWithReserve(
        availableDp: Int,
        count: Int,
        preferredDp: Int,
        reserveDp: Int,
        minimumDp: Int,
    ): Int {
        if (count <= 0) return preferredDp
        val reserved = availableDp - reserveDp
        val available = if (reserved >= count * minimumDp) {
            reserved
        } else {
            availableDp
        }
        return fitButtonWidthDp(available, count, preferredDp)
    }

    /** True when [count] buttons at [preferredDp] fit [availableDp]. */
    fun fits(availableDp: Int, count: Int, preferredDp: Int): Boolean =
        count <= 0 || availableDp >= count * preferredDp
}
