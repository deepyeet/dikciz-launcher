package org.fossify.home.dikciz

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Single visual-geometry source for launcher surfaces (P2.1,
 * AUDIT-A A-23..A-28). Pure Kotlin: no Android types, so every
 * rule is JVM-tested. Surfaces keep different jobs (drawer =
 * categorized full list, bottom frecent dock = centerpiece,
 * frequent widget = ambient pile); tokens name each surface's
 * geometry instead of flattening them into one size.
 */
internal enum class LauncherDensityPreset {
    Compact,
    Standard,
    Comfortable,
}

internal enum class LauncherSurface {
    HomeTile,
    FrequentDock,
    FrequentWidget,
    CategoriesTile,
    DrawerList,
    GroupMini,
    ChromeSlot,
}

/** Geometry for one surface at one density preset. */
internal data class TileMetrics(
    val iconDp: Int,
    val labelSp: Float,
    val metadataSp: Float,
    val iconLabelGapDp: Int,
    val labelLines: Int,
    val minimumTouchDp: Int = LauncherDesignTokens.MINIMUM_TOUCH_DP,
)

internal object LauncherDesignTokens {
    // PL-1.2: size tokens live in the kit (UiSize); surface
    // geometry below stays until PL-3/4/5 move each surface.
    const val MINIMUM_TOUCH_DP = org.fossify.home.dikciz.ui.UiSize.TOUCH_TARGET_DP

    /** Baseline reserve math is stable up to this font scale. */
    const val FONT_SCALE_RESERVE_CLAMP = 1.3f

    /** Approximate single-line label height as a multiple of sp. */
    const val LABEL_LINE_HEIGHT_FACTOR = 1.3f

    const val WCAG_AA_NORMAL_TEXT = 4.5
    const val WCAG_AA_LARGE_TEXT = 3.0

    /** Widest cell stride before the grid centres instead. */
    const val MAXIMUM_CELL_STRIDE_DP = 96

    /**
     * PL-3.3 chosen icon size; installed with the theme.
     * Standard keeps every surface at its shipped size,
     * Small/Large shift app-icon surfaces by 8dp (plan
     * 1.4: 40/48/56). List/chrome/mini geometry is fixed.
     */
    @Volatile
    var iconSize: IconSize = IconSize.Standard

    /** PL-3.4 chosen app-name lines (1 or 2). */
    @Volatile
    var labelLines: Int = 2

    /** System font scale; reason band grows with it. */
    @Volatile
    var fontScale: Float = 1f

    fun metrics(
        surface: LauncherSurface,
        preset: LauncherDensityPreset = LauncherDensityPreset.Standard,
    ): TileMetrics {
        val standard = when (surface) {
            LauncherSurface.HomeTile -> TileMetrics(
                iconDp = 48, labelSp = 12f, metadataSp = 10f,
                iconLabelGapDp = 4, labelLines = 1,
            )
            // Bottom frecent centerpiece: largest icon, no
            // labels (owner 2026-12-18); metadata is the
            // variable-slot "Suggested" caption.
            // Reason line 10sp (plan 1.3, PL-3.4); the
            // band grows with the system font.
            LauncherSurface.FrequentDock -> TileMetrics(
                iconDp = 48, labelSp = 0f, metadataSp = 10f,
                iconLabelGapDp = 0, labelLines = 0,
            )
            // Fit-to-span widget: 48dp icons clip in common
            // 2-row spans; shape is an open owner decision
            // (P2.1-SPEC section 6), so 40dp stays named here
            // until that decision lands.
            LauncherSurface.FrequentWidget -> TileMetrics(
                iconDp = 40, labelSp = 12f, metadataSp = 10f,
                iconLabelGapDp = 4, labelLines = 1,
            )
            LauncherSurface.CategoriesTile -> TileMetrics(
                iconDp = 48, labelSp = 12f, metadataSp = 10f,
                iconLabelGapDp = 4, labelLines = 2,
            )
            // Full-screen find-anything list: title/metadata
            // are list geometry, not tile geometry.
            LauncherSurface.DrawerList -> TileMetrics(
                iconDp = 44, labelSp = 17f, metadataSp = 12f,
                iconLabelGapDp = 14, labelLines = 1,
            )
            LauncherSurface.GroupMini -> TileMetrics(
                iconDp = 18, labelSp = 0f, metadataSp = 0f,
                iconLabelGapDp = 0, labelLines = 0,
            )
            LauncherSurface.ChromeSlot -> TileMetrics(
                iconDp = 28, labelSp = 10f, metadataSp = 10f,
                iconLabelGapDp = 2, labelLines = 1,
            )
        }
        val sized = when (surface) {
            LauncherSurface.HomeTile,
            LauncherSurface.FrequentDock,
            LauncherSurface.FrequentWidget,
            LauncherSurface.CategoriesTile,
            -> standard.copy(
                iconDp = (standard.iconDp +
                    (iconSize.dp - IconSize.Standard.dp))
                    .coerceAtLeast(24),
            )
            else -> standard
        }
        return when (preset) {
            LauncherDensityPreset.Standard -> sized
            LauncherDensityPreset.Compact -> sized.copy(
                iconDp = max(16, sized.iconDp - 4),
                labelSp = max(0f, sized.labelSp - 1f),
                metadataSp = max(0f, sized.metadataSp - 1f),
            )
            LauncherDensityPreset.Comfortable -> sized.copy(
                iconDp = sized.iconDp + 4,
                labelSp = if (sized.labelSp == 0f) 0f else sized.labelSp + 1f,
                metadataSp = if (sized.metadataSp == 0f) 0f else sized.metadataSp + 1f,
            )
        }
    }

    /** Uniform dp-to-px: round, never truncate (A-28). */
    fun dpToPx(dp: Int, density: Float): Int =
        org.fossify.home.dikciz.ui.UiSize.dp(dp, density)

    fun dpToPx(dp: Float, density: Float): Int =
        org.fossify.home.dikciz.ui.UiSize.dp(dp, density)

    /**
     * Pixel height reserved for a standard one-line label when
     * anchoring the icon baseline. Font scale is clamped for
     * the reserve only; rendered text always uses system sp.
     */
    fun labelReservePx(
        labelSp: Float,
        density: Float,
        fontScale: Float,
    ): Int {
        if (labelSp <= 0f) return 0
        val clampedScale = min(fontScale, FONT_SCALE_RESERVE_CLAMP)
            .coerceAtLeast(0f)
        return Math.round(
            labelSp * LABEL_LINE_HEIGHT_FACTOR * density * clampedScale,
        )
    }

    /**
     * Top-anchored icon offset inside a tile content box
     * (A-24): computed from the standard label reserve so
     * 1-line, 2-line, and no-label neighbours share one icon
     * Y. A label taller than the reserve moves the icon up
     * only enough to avoid clipping.
     */
    fun topAnchoredIconTopPx(
        contentHeightPx: Int,
        iconPx: Int,
        gapPx: Int,
        standardLabelPx: Int,
        actualLabelPx: Int,
    ): Int {
        val standardTop = max(
            0,
            (contentHeightPx - iconPx - gapPx - standardLabelPx) / 2,
        )
        val fitTop = max(
            0,
            contentHeightPx - iconPx - gapPx - actualLabelPx,
        )
        return min(standardTop, fitTop)
    }

    /**
     * WCAG 2.x contrast ratio between two ARGB colors.
     * Alpha is ignored: composite translucent colors over
     * their background first, or the ratio overstates.
     */
    fun contrastRatio(foregroundArgb: Int, backgroundArgb: Int): Double {
        val foreground = relativeLuminance(foregroundArgb)
        val background = relativeLuminance(backgroundArgb)
        val lighter = max(foreground, background)
        val darker = min(foreground, background)
        return (lighter + CONTRAST_OFFSET) / (darker + CONTRAST_OFFSET)
    }

    fun meetsWcagAa(ratio: Double, largeText: Boolean): Boolean =
        ratio >= if (largeText) WCAG_AA_LARGE_TEXT else WCAG_AA_NORMAL_TEXT

    private fun relativeLuminance(argb: Int): Double {
        fun channel(shift: Int): Double {
            val value = ((argb shr shift) and CHANNEL_MASK) / CHANNEL_MAX
            return if (value <= SRGB_LINEAR_THRESHOLD) {
                value / SRGB_LINEAR_DIVISOR
            } else {
                ((value + SRGB_OFFSET) / SRGB_SCALE).pow(SRGB_EXPONENT)
            }
        }
        return LUMINANCE_RED * channel(RED_SHIFT) +
            LUMINANCE_GREEN * channel(GREEN_SHIFT) +
            LUMINANCE_BLUE * channel(BLUE_SHIFT)
    }

    /**
     * Animation duration honoring the system animator scale:
     * scale 0 (reduced motion) means no animation.
     */
    fun animationDurationMs(baseMs: Long, animatorScale: Float): Long {
        // NaN/infinite scale is not a setting; fall back to
        // the base duration instead of throwing in roundToInt.
        if (!animatorScale.isFinite()) return baseMs.coerceAtLeast(0L)
        if (animatorScale <= 0f) return 0L
        return (baseMs * animatorScale).roundToInt().toLong()
            .coerceAtLeast(0L)
    }

    enum class WindowWidthClass { Compact, Medium, Expanded }

    fun windowWidthClass(widthDp: Int): WindowWidthClass = when {
        widthDp < MEDIUM_WIDTH_DP -> WindowWidthClass.Compact
        widthDp < EXPANDED_WIDTH_DP -> WindowWidthClass.Medium
        else -> WindowWidthClass.Expanded
    }

    /**
     * Cell stride for a viewport, clamped so landscape/tablet
     * widths centre the grid instead of stretching cells.
     */
    fun clampedCellStridePx(
        viewportPx: Int,
        columns: Int,
        outerPaddingPx: Int,
        density: Float,
    ): Int {
        if (columns <= 0) return 0
        val usable = max(0, viewportPx - outerPaddingPx * 2)
        val natural = usable / columns
        return min(natural, dpToPx(MAXIMUM_CELL_STRIDE_DP, density))
    }

    /** Icon size that fits a cell width, never above the token. */
    fun iconDpForCellWidth(surface: LauncherSurface, cellWidthDp: Int): Int =
        min(metrics(surface).iconDp, max(0, cellWidthDp))

    /**
     * Page-rail layout decision (A-25 invariant): in-layout
     * modes reserve their strip at any page count so cells
     * never resize when a second page appears; overlay modes
     * never take layout space; hidden takes none.
     */
    data class PageRailLayout(
        val reservesLayoutSpace: Boolean,
        val indicatorVisible: Boolean,
    )

    fun pageRailLayout(
        mode: DikcizPageIndicatorMode,
        pageCount: Int,
    ): PageRailLayout {
        val eligible = pageCount >= MINIMUM_PAGES_FOR_RAIL &&
            mode != DikcizPageIndicatorMode.Hidden
        val inLayout = mode == DikcizPageIndicatorMode.Auto ||
            mode == DikcizPageIndicatorMode.Compact
        return PageRailLayout(
            reservesLayoutSpace = inLayout,
            indicatorVisible = eligible,
        )
    }

    const val MINIMUM_PAGES_FOR_RAIL = 2

    private const val MEDIUM_WIDTH_DP = 600
    private const val EXPANDED_WIDTH_DP = 840
    private const val CONTRAST_OFFSET = 0.05
    private const val CHANNEL_MASK = 0xFF
    private const val CHANNEL_MAX = 255.0
    private const val SRGB_LINEAR_THRESHOLD = 0.03928
    private const val SRGB_LINEAR_DIVISOR = 12.92
    private const val SRGB_OFFSET = 0.055
    private const val SRGB_SCALE = 1.055
    private const val SRGB_EXPONENT = 2.4
    private const val LUMINANCE_RED = 0.2126
    private const val LUMINANCE_GREEN = 0.7152
    private const val LUMINANCE_BLUE = 0.0722
    private const val RED_SHIFT = 16
    private const val GREEN_SHIFT = 8
    private const val BLUE_SHIFT = 0
}

/**
 * TalkBack/Switch-Access custom-action matrix (P2.1-SPEC
 * section 4). [availableNow] is false for actions whose
 * behavior lands in P2.2/P2.3, so nothing claims unbuilt UI.
 */
internal data class AccessibilityActionSpec(
    val id: String,
    val label: String,
    val availableNow: Boolean,
)

internal object LauncherAccessibilityActions {
    const val APP_ACTIONS_ID = "appActions"
    const val APP_ACTIONS_LABEL = "App actions"

    fun customActionsFor(surface: LauncherSurface): List<AccessibilityActionSpec> =
        when (surface) {
            LauncherSurface.HomeTile -> listOf(
                spec(APP_ACTIONS_ID, APP_ACTIONS_LABEL, true),
                spec("moveTile", "Move tile", false),
                spec("removeTile", "Remove", false),
                spec("addToGroup", "Add to group", false),
            )
            LauncherSurface.FrequentDock,
            LauncherSurface.FrequentWidget,
            -> listOf(
                spec(APP_ACTIONS_ID, APP_ACTIONS_LABEL, true),
                spec("pinUnpin", "Pin or unpin", false),
                spec("addToHome", "Add to Home", false),
            )
            LauncherSurface.CategoriesTile -> listOf(
                spec(APP_ACTIONS_ID, APP_ACTIONS_LABEL, true),
                spec("moveCategory", "Move to category", false),
                spec("addToHome", "Add to Home", false),
            )
            LauncherSurface.DrawerList -> listOf(
                // Labeled 48dp overflow button is the equivalent.
                spec(APP_ACTIONS_ID, APP_ACTIONS_LABEL, true),
            )
            LauncherSurface.GroupMini,
            LauncherSurface.ChromeSlot,
            -> emptyList()
        }

    private fun spec(id: String, label: String, now: Boolean) =
        AccessibilityActionSpec(id, label, now)
}
