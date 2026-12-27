package org.fossify.home.dikciz.home

import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import kotlin.math.ceil
import kotlin.math.roundToInt
import org.fossify.home.R
import org.fossify.home.dikciz.DikcizAccessibilityActions
import org.fossify.home.dikciz.DikcizChromeConfiguration
import org.fossify.home.dikciz.DikcizHomeActivity
import org.fossify.home.dikciz.DikcizLauncherControlView
import org.fossify.home.dikciz.overlayHostOrNull
import org.fossify.home.dikciz.ui.UiIcon
import org.fossify.home.dikciz.ui.UiRow
import org.fossify.home.dikciz.ui.UiRowTrailing
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.overlay.UiOverlayHost
import org.fossify.home.dikciz.ui.overlay.UiSheet
import org.fossify.home.dikciz.ui.uiDp

/**
 * PL-5.5 pure taskbar geometry:
 * - Whole icons fit at 48dp cells inside a quiet rounded bar (8dp horizontal padding each side):
 *   6@320dp, 7@360dp, 8@412dp, 9@448dp — never a half icon.
 * - Derived from the display's narrow side so rotation never changes slot count or stable places.
 * - Default dockCount (8) stays untouched in config; only an explicit user-set count larger than
 *   fitCount scrolls (with edge fade and whole-icon scroll snapping).
 */
internal object TaskbarGeometry {
    const val CELL_DP = 48
    const val ICON_DP = 40
    const val BAR_SIDE_PADDING_DP = 8
    const val BAR_TOTAL_HORIZONTAL_PADDING_DP = BAR_SIDE_PADDING_DP * 2
    const val MINIMUM_ICON_DP = 24
    const val REASON_BASE_LINE_DP = 13f
    const val ICON_VERTICAL_GAP_DP = 6
    const val ICON_NO_REASON_PADDING_DP = 8

    /** Rotation-stable narrow display side in dp. */
    fun narrowSideDp(widthDp: Int, heightDp: Int): Int =
        minOf(widthDp, heightDp).coerceAtLeast(CELL_DP + BAR_TOTAL_HORIZONTAL_PADDING_DP)

    /** Number of whole 48dp cells that fit in [narrowWidthDp] without scrolling. */
    fun fitCount(narrowWidthDp: Int): Int =
        ((narrowWidthDp - BAR_TOTAL_HORIZONTAL_PADDING_DP) / CELL_DP).coerceAtLeast(1)

    /**
     * Scrolling activates only when the owner explicitly chose a dockCount larger than
     * what fits (never for the untouched default 8 on a narrower screen such as 360dp).
     */
    fun shouldScroll(narrowWidthDp: Int, configuredDockCount: Int): Boolean {
        val fits = fitCount(narrowWidthDp)
        return configuredDockCount > fits &&
            configuredDockCount != DikcizChromeConfiguration.DEFAULT_DOCK_COUNT
    }

    /**
     * Effective slot count given to the ranker and rendered in the bar.
     * Untouched default 8 caps cleanly at fitCount (7@360dp, 8@412dp).
     */
    fun effectiveSlotCount(narrowWidthDp: Int, configuredDockCount: Int): Int {
        val safeConfigured = configuredDockCount.coerceAtLeast(1)
        return if (shouldScroll(narrowWidthDp, safeConfigured)) {
            safeConfigured
        } else {
            minOf(safeConfigured, fitCount(narrowWidthDp)).coerceAtLeast(1)
        }
    }

    /** Visible whole slots (V) handed to the taskbar ranker. */
    fun visibleSlots(narrowWidthDp: Int, configuredDockCount: Int): Int =
        minOf(effectiveSlotCount(narrowWidthDp, configuredDockCount), fitCount(narrowWidthDp))
            .coerceAtLeast(1)

    /**
     * Width in dp of each cell inside [viewportWidthDp] for [slotCount] slots.
     * When scrolling, fixed at [CELL_DP] (48dp); when fitting, whole-divides
     * the inner bar width so all icons distribute cleanly with zero half icons.
     */
    fun cellWidthDp(
        viewportWidthDp: Int,
        narrowWidthDp: Int,
        configuredDockCount: Int,
        slotCount: Int,
    ): Int {
        val inner = (viewportWidthDp - BAR_TOTAL_HORIZONTAL_PADDING_DP).coerceAtLeast(CELL_DP)
        val fits = fitCount(narrowWidthDp)
        if (slotCount <= 0) return CELL_DP
        return if (slotCount > fits || shouldScroll(narrowWidthDp, configuredDockCount)) {
            CELL_DP
        } else {
            (inner / minOf(slotCount, fits)).coerceAtLeast(CELL_DP)
        }
    }

    /** 40dp icon inside the quiet bar, scaling down only when row height is tight. */
    fun iconDp(
        dockHeightDp: Int,
        showReason: Boolean,
        fontScale: Float,
    ): Int {
        val safeScale = if (fontScale > 0f) fontScale else 1f
        val reserved = if (showReason) {
            ceil(REASON_BASE_LINE_DP * safeScale).toInt() + ICON_VERTICAL_GAP_DP
        } else {
            ICON_NO_REASON_PADDING_DP
        }
        return minOf(ICON_DP, dockHeightDp - reserved).coerceAtLeast(MINIMUM_ICON_DP)
    }

    /** Snap horizontal scroll offset so scrolling stops cleanly on whole icons. */
    fun snapScrollX(scrollX: Int, cellWidthPx: Int, maxScrollX: Int): Int {
        if (cellWidthPx <= 0 || maxScrollX <= 0) return 0
        val clamped = scrollX.coerceIn(0, maxScrollX)
        val index = (clamped.toFloat() / cellWidthPx).roundToInt()
        return (index * cellWidthPx).coerceIn(0, maxScrollX)
    }
}

/**
 * PL-5.6 pure shortcut-row partitioning: 48dp touch targets; when entries exceed
 * the available width, the last slot becomes "More" and holds the overflow.
 */
internal object ShortcutRowLayout {
    const val TOUCH_TARGET_DP = 48
    const val ICON_DP = 24

    data class Partition<T>(
        val visible: List<T>,
        val overflow: List<T>,
    ) {
        val hasMore: Boolean get() = overflow.isNotEmpty()
    }

    fun <T> partition(
        entries: List<T>,
        availableWidthDp: Int,
        reserveDp: Int = 0,
    ): Partition<T> {
        if (entries.isEmpty()) return Partition(emptyList(), emptyList())
        val usable = (availableWidthDp - reserveDp).coerceAtLeast(TOUCH_TARGET_DP)
        val slots = (usable / TOUCH_TARGET_DP).coerceAtLeast(1)
        if (entries.size <= slots) {
            return Partition(entries, emptyList())
        }
        val direct = (slots - 1).coerceAtLeast(0)
        return Partition(
            visible = entries.take(direct),
            overflow = entries.drop(direct),
        )
    }
}

/**
 * PL-5.6 / N7 overflow sheet opened by the shortcut row's "More" button:
 * kit [UiRow] rows with leading glyph, right-end [UiRowTrailing.Switch] for
 * toggles, and [UiRowTrailing.Nothing] for immediate actions.
 */
internal fun DikcizHomeActivity.showShortcutOverflowSheet(
    hidden: List<DikcizLauncherControlView.Entry>,
) {
    if (hidden.isEmpty()) return
    val host = overlayHostOrNull() ?: return
    var entryRef: UiOverlayHost.Entry? = null
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, uiDp(UiSize.spacingDp[0]), 0, uiDp(UiSize.spacingDp[1]))
    }
    hidden.forEach { shortcut ->
        val isToggle = shortcut.toggleOn != null
        val row = UiRow(this).configure(
            title = shortcut.label,
            icon = if (shortcut.icon == null) UiIcon.Apps else null,
            iconDrawable = shortcut.icon,
            iconSizeDp = UiSize.LINE_ICON_DP,
            trailing = if (isToggle) UiRowTrailing.Switch else UiRowTrailing.Nothing,
            switchChecked = shortcut.toggleOn == true,
            onClick = if (isToggle) {
                null
            } else {
                {
                    entryRef?.let { host.dismiss(it) }
                    shortcut.onSelected()
                }
            },
            onSwitchChanged = if (isToggle) {
                {
                    entryRef?.let { host.dismiss(it) }
                    shortcut.onSelected()
                }
            } else {
                null
            },
        )
        shortcut.onLongPressed?.let { longPress ->
            row.isLongClickable = true
            row.setOnLongClickListener {
                entryRef?.let { host.dismiss(it) }
                longPress(row)
                true
            }
            DikcizAccessibilityActions.installHoldAction(row, getString(R.string.dikciz_a11y_more_options))
        }
        column.addView(
            row,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }
    entryRef = UiSheet.show(
        host = host,
        title = getString(R.string.dikciz_shortcut_more_description),
        content = column,
    )
}
