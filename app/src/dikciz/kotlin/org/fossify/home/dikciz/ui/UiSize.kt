package org.fossify.home.dikciz.ui

import android.content.Context
import android.view.View
import kotlin.math.roundToInt

/**
 * PL-1.2 size tokens (plan 1.4). All conversions round once,
 * here in the kit; the private truncating helpers that used
 * to scatter through surfaces delegate to [dp].
 */
internal object UiSize {
    val spacingDp = intArrayOf(4, 8, 12, 16, 24, 32)
    const val SCREEN_MARGIN_DP = 16
    const val CORNER_SMALL_DP = 8
    const val CORNER_CARD_DP = 16
    const val CORNER_MENU_DP = 24
    const val CORNER_DIALOG_DP = 28
    /** Larger than any half height: a full (pill) corner. */
    const val CORNER_FULL_DP = 999
    const val ELEVATION_CARD_DP = 0
    const val ELEVATION_CHIP_DRAG_DP = 2
    const val ELEVATION_MENU_DP = 6
    const val ELEVATION_DRAGGED_DP = 12
    const val TOUCH_TARGET_DP = 48
    const val ICON_SMALL_DP = 40
    const val ICON_STANDARD_DP = 48
    const val ICON_LARGE_DP = 56
    const val ICON_TASKBAR_DELTA_DP = 8
    const val ICON_LIST_DP = 40
    const val LINE_ICON_DP = 24
    const val LINE_ICON_STROKE_DP = 2
    const val MENU_MIN_WIDTH_DP = 200
    const val MENU_MAX_WIDTH_DP = 280
    const val MENU_MAX_WINDOW_FRACTION = 0.72f
    const val DIALOG_MAX_WIDTH_DP = 560
    const val SHEET_MAX_WIDTH_DP = 640
    const val SETTINGS_COLUMN_MAX_WIDTH_DP = 640
    const val SHEET_MAX_HEIGHT_FRACTION = 0.75f
    const val MENU_MAX_HEIGHT_FRACTION = 0.60f
    const val DIALOG_MAX_HEIGHT_FRACTION = 0.85f

    /** The one dp-to-px conversion: round, never truncate. */
    fun dp(value: Int, density: Float): Int =
        (value * density).roundToInt()

    fun dp(value: Float, density: Float): Int =
        (value * density).roundToInt()
}

internal fun Context.uiDp(value: Int): Int =
    UiSize.dp(value, resources.displayMetrics.density)

internal fun View.uiDp(value: Int): Int =
    UiSize.dp(value, resources.displayMetrics.density)

/** Guarantee the 48dp touch target even if drawing is smaller. */
internal fun View.ensureTouchTarget() {
    val minimum = uiDp(UiSize.TOUCH_TARGET_DP)
    if (minimumWidth < minimum) minimumWidth = minimum
    if (minimumHeight < minimum) minimumHeight = minimum
}
