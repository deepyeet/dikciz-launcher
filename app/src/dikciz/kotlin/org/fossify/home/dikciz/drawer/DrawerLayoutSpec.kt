package org.fossify.home.dikciz.drawer

/**
 * PL-4.2 pure grid/list layout calculation.
 *
 * Rules:
 * - Grid default: 4 columns, or as many as fit at >= 76dp cell
 *   width (5+ on wide screens/landscape).
 * - fontScale >= 1.5 -> at most 3 columns.
 * - fontScale >= 1.8 -> single-column List regardless of layout preference.
 * - Explicit List preference -> single-column List.
 * - Active search query -> always List (handled by caller).
 */
internal data class DrawerEffectiveLayout(
    val isGrid: Boolean,
    val columns: Int,
)

internal object DrawerLayoutSpec {
    const val MIN_GRID_CELL_DP = 76
    const val DEFAULT_GRID_COLUMNS = 4
    const val MIN_GRID_COLUMNS = 2
    const val MAX_GRID_COLUMNS = 8
    const val LARGE_FONT_GRID_COLUMNS = 3
    const val FONT_SCALE_THREE_COLUMNS = 1.5f
    const val FONT_SCALE_FORCE_LIST = 1.8f
    /** Horizontal chrome subtracted from screen width (16dp start + 32dp letter-bar lane). */
    const val BROWSE_HORIZONTAL_INSET_DP = 48

    fun resolve(
        preference: DrawerLayoutMode,
        availableWidthDp: Int,
        fontScale: Float,
        isSearching: Boolean = false,
    ): DrawerEffectiveLayout {
        if (isSearching || preference == DrawerLayoutMode.List ||
            fontScale >= FONT_SCALE_FORCE_LIST
        ) {
            return DrawerEffectiveLayout(isGrid = false, columns = 1)
        }
        val columns = gridColumns(availableWidthDp, fontScale)
        return DrawerEffectiveLayout(isGrid = true, columns = columns)
    }

    /**
     * Grid column count for a grid container of [availableWidthDp]
     * at [fontScale] (< [FONT_SCALE_FORCE_LIST]).
     */
    fun gridColumns(availableWidthDp: Int, fontScale: Float): Int {
        val safeWidth = availableWidthDp.coerceAtLeast(0)
        val fitting = (safeWidth / MIN_GRID_CELL_DP)
            .coerceIn(MIN_GRID_COLUMNS, MAX_GRID_COLUMNS)
        val base = if (safeWidth >= MIN_GRID_CELL_DP * DEFAULT_GRID_COLUMNS) {
            maxOf(DEFAULT_GRID_COLUMNS, fitting)
        } else {
            fitting
        }
        return if (fontScale >= FONT_SCALE_THREE_COLUMNS) {
            minOf(base, LARGE_FONT_GRID_COLUMNS)
        } else {
            base
        }
    }
}
