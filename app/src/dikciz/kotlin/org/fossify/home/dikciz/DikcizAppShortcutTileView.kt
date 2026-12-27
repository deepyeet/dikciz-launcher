package org.fossify.home.dikciz

import android.content.Context
import android.view.View
import android.view.ViewGroup

/**
 * An app shortcut tile: one icon above one label, centred together in the grid cell.
 *
 * The icon takes the largest square left once the label has its line, measured against
 * the narrower side of the cell and capped by the caller (48dp for launcher tiles, so
 * native dock icons match the HTML starter grids). A tile is a grid cell rather than a fixed box, so one
 * fixed icon size would sit marooned in a large cell and overflow a small one.
 *
 * A LinearLayout cannot centre the pair. Its weight accounting reserves the space it
 * handed the icon rather than the smaller square the icon took, which leaves the group
 * against the top of the cell.
 *
 * The first child is the icon and the last is the label. A tile whose app has no icon
 * carries the label alone.
 *
 * A tile squeezed into a narrower cell than its lattice slot (a legacy span-1 tile
 * among span-2 neighbours) still renders at slot geometry: the icon keeps its capped
 * size and the single-line label measures against twice the icon cap, both centred
 * on the cell and overflowing symmetrically into the grid gap instead of shrinking,
 * wrapping to two lines and shifting off the row baseline (0.73.0). Callers disable
 * clipping on the tile's ancestors for icon tiles so the overflow paints.
 */
internal class DikcizAppShortcutTileView(
    context: Context,
    private val iconLabelGapPixels: Int,
    private val maximumIconSidePixels: Int = Int.MAX_VALUE,
    // Home-grid tiles render at lattice-slot geometry even
    // in a narrower cell; fixed-size dialog tiles must not
    // overflow their box.
    private val slotGeometry: Boolean = false,
    // Standard one-line label reserve: when positive, the
    // icon top-anchors against this reserve instead of the
    // actual label height, so 1-line, 2-line, and no-label
    // neighbours share one icon baseline (P2.1, A-24).
    // Zero keeps the legacy centred pair (dialog tiles).
    private val standardLabelHeightPixels: Int = 0,
) : ViewGroup(context) {

    init {
        // PL-3.4: nothing paints over a neighbour; the
        // name uses the free space inside its own cell
        // (icon plus half the free space each side, at
        // most 96dp) and cell-edge clipping is back on.
        clipChildren = true
        clipToPadding = true
    }

    // A GONE label (unified options.showLabels=false,
    // 0.75.0) is no label: the icon centres alone and
    // takes the space the label line would have used.
    private val labelView: View?
        get() = if (childCount > NO_CHILDREN) {
            getChildAt(childCount - 1).takeIf { it.visibility != View.GONE }
        } else {
            null
        }

    private val iconView: View?
        get() = if (childCount > SINGLE_CHILD) {
            getChildAt(FIRST_CHILD_INDEX)
        } else {
            null
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // UNSPECIFIED carries no bound (size is meaningless);
        // AT_MOST is a cap, not a target. Claiming the full
        // available height under AT_MOST made every row of
        // the categories widget's ScrollView balloon to the
        // remaining viewport height (0.84.0): search at the
        // top, top row mid-screen, next section header at
        // the bottom. Grid cells measure EXACTLY and are
        // unaffected.
        val widthMode = MeasureSpec.getMode(widthMeasureSpec)
        val heightMode = MeasureSpec.getMode(heightMeasureSpec)
        val availableWidth = if (widthMode == MeasureSpec.UNSPECIFIED) {
            UNBOUNDED
        } else {
            (MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight)
                .coerceAtLeast(NO_SIZE)
        }
        val availableHeight = if (heightMode == MeasureSpec.UNSPECIFIED) {
            UNBOUNDED
        } else {
            (MeasureSpec.getSize(heightMeasureSpec) - paddingTop - paddingBottom)
                .coerceAtLeast(NO_SIZE)
        }
        val label = labelView
        // Label width floor: the lattice slot an icon tile
        // belongs in is about twice the icon cap wide, so a
        // narrow cell does not truncate a label its slot
        // would have shown whole.
        val labelCapPx = (MAXIMUM_LABEL_WIDTH_DP *
            resources.displayMetrics.density).toInt()
        val labelWidth = minOf(availableWidth, labelCapPx)
        label?.measure(
            MeasureSpec.makeMeasureSpec(labelWidth, MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(availableHeight, MeasureSpec.AT_MOST),
        )
        val icon = iconView
        if (icon != null) {
            val labelHeight = label?.measuredHeight ?: NO_SIZE
            // Width may overflow the cell by up to half again
            // (span-1 cell, span-2 icon) so the icon matches
            // its neighbours; a genuinely tiny cell still
            // shrinks it instead of covering the row.
            val widthAllowance = if (slotGeometry) {
                maxOf(
                    availableWidth,
                    availableWidth * ICON_OVERFLOW_NUMERATOR /
                        ICON_OVERFLOW_DENOMINATOR,
                )
            } else {
                availableWidth
            }
            val iconSide = minOf(
                widthAllowance,
                availableHeight - labelHeight - gapFor(icon, label),
                maximumIconSidePixels,
            ).coerceAtLeast(NO_SIZE)
            val iconSpec = MeasureSpec.makeMeasureSpec(iconSide, MeasureSpec.EXACTLY)
            icon.measure(iconSpec, iconSpec)
        }
        val iconSide = icon?.measuredHeight ?: NO_SIZE
        val labelHeight = label?.measuredHeight ?: NO_SIZE
        val desiredWidth = paddingLeft + paddingRight +
            maxOf(iconSide, label?.measuredWidth ?: NO_SIZE)
        val desiredHeight = paddingTop + paddingBottom +
            iconSide + gapFor(icon, label) + labelHeight
        setMeasuredDimension(
            resolveSize(desiredWidth, widthMeasureSpec),
            resolveSize(desiredHeight, heightMeasureSpec),
        )
    }

    override fun onLayout(isChanged: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val width = right - left
        val height = bottom - top
        val icon = iconView
        val label = labelView
        val iconSide = icon?.measuredHeight ?: NO_SIZE
        val labelHeight = label?.measuredHeight ?: NO_SIZE
        val gap = if (standardLabelHeightPixels > NO_SIZE && icon != null) {
            iconLabelGapPixels
        } else {
            gapFor(icon, label)
        }
        // Top-anchor only anchors an icon; a label-only tile
        // (no icon drawable) keeps the legacy centred label.
        var childTop = if (standardLabelHeightPixels > NO_SIZE && icon != null) {
            paddingTop + LauncherDesignTokens.topAnchoredIconTopPx(
                contentHeightPx = height - paddingTop - paddingBottom,
                iconPx = iconSide,
                gapPx = gap,
                standardLabelPx = standardLabelHeightPixels,
                actualLabelPx = labelHeight,
            )
        } else {
            ((height - iconSide - gap - labelHeight) / HALF)
                .coerceAtLeast(NO_SIZE)
        }
        if (icon != null) {
            // No coerceAtLeast: an overflowing icon centres
            // on the cell instead of hugging its left edge.
            val iconLeft = (width - iconSide) / HALF
            icon.layout(iconLeft, childTop, iconLeft + iconSide, childTop + iconSide)
            childTop += iconSide + gap
        }
        if (label == null) {
            return
        }
        val labelLeft = (width - label.measuredWidth) / HALF
        label.layout(
            labelLeft,
            childTop,
            labelLeft + label.measuredWidth,
            childTop + labelHeight,
        )
    }

    private fun gapFor(icon: View?, label: View?): Int {
        if (icon == null || label == null || label.measuredHeight <= NO_SIZE) {
            return NO_SIZE
        }
        return iconLabelGapPixels
    }

    private companion object {
        const val NO_SIZE = 0
        const val UNBOUNDED = 1 shl 29
        const val NO_CHILDREN = 0
        const val SINGLE_CHILD = 1
        const val FIRST_CHILD_INDEX = 0
        const val HALF = 2
        const val MAXIMUM_LABEL_WIDTH_DP = 96
        const val ICON_OVERFLOW_NUMERATOR = 3
        const val ICON_OVERFLOW_DENOMINATOR = 2
    }
}
