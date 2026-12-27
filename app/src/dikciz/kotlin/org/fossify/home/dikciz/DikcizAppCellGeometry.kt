package org.fossify.home.dikciz

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Pure app-cell geometry for the home widgets (FQ1).
 *
 * The Frequent widget overlap (owner, 0.108.0: search bar
 * cuts labels, labels cover icons) came from cells whose
 * reserved height was smaller than icon + gap + label, so
 * centred content overflowed into the row above/below.
 * This object is the single place that reserves the full
 * stack: the search field owns its own row above the
 * grid, the label sits below the icon in normal flow,
 * and the cell height is exactly the sum of its parts.
 * No Android types, so every invariant is JVM-tested.
 */
internal object DikcizAppCellGeometry {

    /** Reserved search row: field height plus bottom gap. */
    const val SEARCH_FIELD_DP = 36
    const val SEARCH_ROW_GAP_DP = 10

    /** Axis-aligned rectangle in pixels, origin at the
     *  widget's content top-left. */
    internal data class Rect(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
    ) {
        fun intersects(other: Rect): Boolean =
            left < other.right && other.left < right &&
                top < other.bottom && other.top < bottom
    }

    internal data class Geometry(
        val columns: Int,
        val cellWidthPx: Int,
        val iconPx: Int,
        val gapPx: Int,
        val labelHeightPx: Int,
        val metadataHeightPx: Int,
        val cellHeightPx: Int,
        val searchRowHeightPx: Int,
    ) {
        /** The reserved search row, above every grid row. */
        fun searchRect(widthPx: Int): Rect =
            Rect(0, 0, max(0, widthPx), searchRowHeightPx)

        fun iconRect(row: Int, column: Int): Rect {
            val cellLeft = column * cellWidthPx
            val cellTop = searchRowHeightPx +
                row * cellHeightPx
            val iconLeft = cellLeft +
                max(0, (cellWidthPx - iconPx) / 2)
            return Rect(
                iconLeft,
                cellTop,
                iconLeft + iconPx,
                cellTop + iconPx,
            )
        }

        /** Label directly below its icon, inside its cell. */
        fun labelRect(row: Int, column: Int): Rect {
            val icon = iconRect(row, column)
            val top = icon.bottom + gapPx
            return Rect(
                column * cellWidthPx,
                top,
                (column + 1) * cellWidthPx,
                top + labelHeightPx,
            )
        }
    }

    /**
     * Geometry for [columns] equal cells across [widthPx].
     * The icon never exceeds its token and never exceeds
     * the cell width; the label line height uses the real
     * [fontScale] (no reserve clamp, which is what let a
     * scaled label paint over the next row's icon).
     * [showMetadata] reserves the why/metadata line under
     * the label; [labelLines] is the token's line count.
     *
     * NS-1: [measuredLabelLinePx] / [measuredMetadataLinePx]
     * are exact `ceil(descent - ascent)` line heights from
     * the rendering font (see `uiMeasuredLineHeightPx`);
     * when present they win over any factor estimate. The
     * headless fallback factor is [HEADLESS_LINE_HEIGHT_FACTOR]
     * (1.38), not the old 1.3, so pure-JVM estimates never
     * undercount real `Paint.FontMetrics` (~1.333x and up).
     */
    fun compute(
        tokens: TileMetrics,
        fontScale: Float,
        density: Float,
        columns: Int,
        widthPx: Int,
        showLabels: Boolean = true,
        showMetadata: Boolean = false,
        labelLines: Int = tokens.labelLines,
        iconDpOverride: Int? = null,
        measuredLabelLinePx: Int? = null,
        measuredMetadataLinePx: Int? = null,
    ): Geometry {
        val safeColumns = max(1, columns)
        val safeDensity = if (density > 0f) density else 1f
        val safeFontScale =
            if (fontScale > 0f) fontScale else 1f
        val cellWidthPx = max(0, widthPx) / safeColumns
        val iconTokenPx = LauncherDesignTokens.dpToPx(
            iconDpOverride ?: tokens.iconDp, safeDensity,
        )
        val iconPx = min(iconTokenPx, cellWidthPx)
            .coerceAtLeast(0)
        val gapPx = if (showLabels && tokens.labelSp > 0f) {
            LauncherDesignTokens.dpToPx(
                tokens.iconLabelGapDp, safeDensity,
            )
        } else {
            0
        }
        val labelHeightPx = if (
            showLabels && tokens.labelSp > 0f
        ) {
            (measuredLabelLinePx?.coerceAtLeast(0) ?: lineHeightPx(
                tokens.labelSp, safeDensity, safeFontScale,
            )) * max(1, labelLines)
        } else {
            0
        }
        val metadataHeightPx = if (
            showMetadata && tokens.metadataSp > 0f
        ) {
            measuredMetadataLinePx?.coerceAtLeast(0) ?: lineHeightPx(
                tokens.metadataSp, safeDensity, safeFontScale,
            )
        } else {
            0
        }
        return Geometry(
            columns = safeColumns,
            cellWidthPx = cellWidthPx,
            iconPx = iconPx,
            gapPx = gapPx,
            labelHeightPx = labelHeightPx,
            metadataHeightPx = metadataHeightPx,
            cellHeightPx = iconPx + gapPx + labelHeightPx +
                metadataHeightPx,
            searchRowHeightPx = LauncherDesignTokens.dpToPx(
                max(
                    SEARCH_FIELD_DP,
                    ceil(SEARCH_TEXT_SP * safeFontScale + SEARCH_FIELD_PADDING_DP).toInt(),
                ) + SEARCH_ROW_GAP_DP,
                safeDensity,
            ),
        )
    }

    /**
     * PL-5.7: number of whole cell rows that fit inside [availableHeightPx]
     * at the computed cell height (which already accounts for fontScale).
     */
    fun fittingRows(
        availableHeightPx: Int,
        cellHeightPx: Int,
        verticalPaddingPx: Int = 0,
    ): Int {
        val rowHeight = (cellHeightPx + verticalPaddingPx).coerceAtLeast(1)
        return (availableHeightPx / rowHeight).coerceAtLeast(1)
    }

    /**
     * PL-5.7: cell capacity derived from both widget size AND system font scale.
     * Larger fonts produce taller cells and therefore fewer rows so cells never
     * overlap or clip against the widget frame or search row.
     */
    fun fittingCapacity(
        widthPx: Int,
        heightPx: Int,
        columns: Int,
        tokens: TileMetrics,
        fontScale: Float,
        density: Float,
        showLabels: Boolean = true,
        showMetadata: Boolean = false,
        labelLines: Int = tokens.labelLines,
        iconDpOverride: Int? = null,
        hasSearchRow: Boolean = false,
        verticalPaddingPx: Int = 0,
        measuredLabelLinePx: Int? = null,
        measuredMetadataLinePx: Int? = null,
    ): Int {
        val geometry = compute(
            tokens = tokens,
            fontScale = fontScale,
            density = density,
            columns = columns,
            widthPx = widthPx,
            showLabels = showLabels,
            showMetadata = showMetadata,
            labelLines = labelLines,
            iconDpOverride = iconDpOverride,
            measuredLabelLinePx = measuredLabelLinePx,
            measuredMetadataLinePx = measuredMetadataLinePx,
        )
        val usableHeight = (heightPx - if (hasSearchRow) geometry.searchRowHeightPx else 0)
            .coerceAtLeast(0)
        return fittingRows(usableHeight, geometry.cellHeightPx, verticalPaddingPx) *
            geometry.columns
    }

    private const val SEARCH_TEXT_SP = 15f
    private const val SEARCH_FIELD_PADDING_DP = 16

    /**
     * NS-1 headless line-height factor: above real Roboto
     * `FontMetrics` (~1.333x) so an estimate made without a
     * font can only reserve too much, never clip.
     */
    const val HEADLESS_LINE_HEIGHT_FACTOR = 1.38f

    private fun lineHeightPx(
        textSp: Float,
        density: Float,
        fontScale: Float,
    ): Int = ceil(
        textSp * HEADLESS_LINE_HEIGHT_FACTOR *
            density * fontScale,
    ).toInt()
}
