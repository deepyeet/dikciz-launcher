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
            lineHeightPx(
                tokens.labelSp, safeDensity, safeFontScale,
            ) * max(1, labelLines)
        } else {
            0
        }
        val metadataHeightPx = if (
            showMetadata && tokens.metadataSp > 0f
        ) {
            lineHeightPx(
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
                SEARCH_FIELD_DP + SEARCH_ROW_GAP_DP,
                safeDensity,
            ),
        )
    }

    private fun lineHeightPx(
        textSp: Float,
        density: Float,
        fontScale: Float,
    ): Int = ceil(
        textSp * LauncherDesignTokens.LABEL_LINE_HEIGHT_FACTOR *
            density * fontScale,
    ).toInt()
}
