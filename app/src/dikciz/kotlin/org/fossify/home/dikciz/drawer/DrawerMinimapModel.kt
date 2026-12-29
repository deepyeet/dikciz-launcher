package org.fossify.home.dikciz.drawer

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import org.fossify.home.dikciz.AppTargetKey
import org.fossify.home.dikciz.DikcizCategoryPreview
import org.fossify.home.dikciz.DikcizLaunchableApp

/** One sector drawn small: its name, up to 24 icons and how many apps it holds. */
internal data class DrawerMinimapBand(
    val sectorKey: String,
    val title: String,
    /** Serialized target keys, best first, capped at [DrawerMinimapModel.MAX_BAND_APPS]. */
    val appKeys: List<String>,
    /** Visible apps in the sector; hidden, archived and don't-learn apps are not counted. */
    val total: Int,
)

/** The whole drawer drawn small: one band per Filter sector, in sector order. */
internal data class DrawerMinimap(val bands: List<DrawerMinimapBand>)

/** How the bands are drawn on one screen. */
internal data class DrawerMinimapLayout(
    val bandHeightDp: Float,
    val iconDp: Int,
    val iconRows: Int,
    val iconsPerRow: Int,
)

/** What the sector builder needs, captured on main so the map is built off it. */
internal data class DrawerGestureSpec(
    val maxSectors: Int,
    val titles: DrawerGestureTitles,
)

/**
 * D29-11 (plan 4.3): pure builder of the zoomed-out map shown
 * while the Filter handle is held. Bands come from
 * [DrawerGestureFilterModel.buildSectors], so their order,
 * merging and exclusions are the gesture's own. No Android
 * types and no icons: the view resolves cached ones.
 */
internal object DrawerMinimapModel {
    const val MAX_BAND_APPS = 24

    /** Kept free above the map for the status line, dp. */
    const val TOP_RESERVE_DP = 112f

    /**
     * D30-4: the reserve grows with the font scale, so at
     * 1.3 the panel top stays below the taller search bar
     * and active filter pill instead of overlapping them.
     */
    fun topReserveDp(fontScale: Float): Float =
        TOP_RESERVE_DP + max(0f, (fontScale - 1f) * 36f)

    /** Kept free below the map for the Filter handle, dp. */
    const val BOTTOM_RESERVE_DP = 72f

    /** Map panel inset from the screen edge and its inner padding, dp. */
    const val PANEL_MARGIN_DP = 8f
    const val PANEL_PADDING_DP = 6f
    const val BAND_PADDING_DP = 8f

    const val MIN_BAND_DP = 30f
    const val MAX_BAND_DP = 72f
    const val SMALL_BAND_DP = 40f
    const val TWO_ROW_BAND_DP = 60f
    const val ICON_DP = 24
    const val SMALL_ICON_DP = 20
    const val ICON_GAP_DP = 4f

    private const val NAME_COLUMN_DP = 140f
    private const val NAME_COLUMN_MAX_FRACTION = 0.36f
    private const val COUNT_COLUMN_DP = 34f

    /** One line of 14sp text at scale 1.0, and the air around it, dp. */
    private const val TEXT_LINE_DP = 17.5f
    private const val TEXT_PADDING_DP = 4f

    fun nameColumnDp(widthDp: Float, fontScale: Float): Float =
        min(NAME_COLUMN_DP * fontScale, widthDp * NAME_COLUMN_MAX_FRACTION)

    fun countColumnDp(fontScale: Float): Float = COUNT_COLUMN_DP * fontScale

    fun build(sectors: List<FilterSector>, plan: DrawerPreparedPlan): DrawerMinimap =
        build(
            sectors,
            plan.sourceApplications,
            plan.key.categories,
            plan.sortInputs,
            plan.key.previewExcludedKeys,
        )

    fun build(
        sectors: List<FilterSector>,
        applications: List<DikcizLaunchableApp>,
        categories: List<DrawerCategory>,
        sortInputs: DrawerSortInputs,
        excludedKeys: Set<String>,
    ): DrawerMinimap {
        val visible = applications
            .filter { it.serializedTargetKey !in excludedKeys }
            .distinctBy { it.serializedTargetKey }
        val grouped = categories.flatMapTo(HashSet()) { it.memberKeys }
        return DrawerMinimap(
            sectors.map { sector ->
                val members = members(sector, visible, categories, grouped, sortInputs)
                DrawerMinimapBand(
                    sectorKey = sector.key,
                    title = sector.title,
                    appKeys = ordered(sector, members, sortInputs),
                    total = members.size,
                )
            },
        )
    }

    /**
     * Null = the map does not fit (landscape, too many bands
     * for the height or the text size): draw the listbox.
     * [heightDp] is the screen height without the keyboard.
     */
    fun layout(
        map: DrawerMinimap,
        widthDp: Float,
        heightDp: Float,
        fontScale: Float,
    ): DrawerMinimapLayout? {
        if (map.bands.isEmpty() || widthDp > heightDp) return null
        val available = heightDp - topReserveDp(fontScale) - BOTTOM_RESERVE_DP -
            PANEL_PADDING_DP * 2
        val fitted = available / map.bands.size
        val needed = max(MIN_BAND_DP, TEXT_LINE_DP * fontScale + TEXT_PADDING_DP)
        if (fitted < needed) return null
        val band = fitted.coerceAtMost(MAX_BAND_DP)
        val icon = if (band < SMALL_BAND_DP) SMALL_ICON_DP else ICON_DP
        val iconsWidth = widthDp - (PANEL_MARGIN_DP + PANEL_PADDING_DP + BAND_PADDING_DP) * 2 -
            nameColumnDp(widthDp, fontScale) - countColumnDp(fontScale)
        val perRow = floor((iconsWidth + ICON_GAP_DP) / (icon + ICON_GAP_DP)).toInt()
        if (perRow < 1) return null
        return DrawerMinimapLayout(
            bandHeightDp = band,
            iconDp = icon,
            iconRows = if (band >= TWO_ROW_BAND_DP) 2 else 1,
            iconsPerRow = perRow,
        )
    }

    private fun members(
        sector: FilterSector,
        visible: List<DikcizLaunchableApp>,
        categories: List<DrawerCategory>,
        grouped: Set<String>,
        sortInputs: DrawerSortInputs,
    ): List<DikcizLaunchableApp> {
        val inCategories = categories
            .filter { it.id in sector.categoryIds }
            .flatMapTo(HashSet()) { it.memberKeys }
        return visible.filter { app ->
            val key = app.serializedTargetKey
            key in inCategories ||
                (sector.includeWork && app.userSerialNumber != AppTargetKey.PERSONAL_USER_SERIAL) ||
                (sector.includeRecent && lastUsed(app, sortInputs) > 0L) ||
                (sector.includeUngrouped && key !in grouped)
        }
    }

    /** The preview order: most used first; the Recent sector newest first. */
    private fun ordered(
        sector: FilterSector,
        members: List<DikcizLaunchableApp>,
        sortInputs: DrawerSortInputs,
    ): List<String> {
        val recentOnly = sector.includeRecent && sector.categoryIds.isEmpty() &&
            !sector.includeWork && !sector.includeUngrouped
        return DikcizCategoryPreview.compute(
            members.map { app ->
                DikcizCategoryPreview.Member(
                    label = app.label,
                    component = app.serializedTargetKey,
                    frecency = if (recentOnly) {
                        lastUsed(app, sortInputs).toDouble()
                    } else {
                        sortInputs.frecencyScores[app.packageName] ?: 0.0
                    },
                )
            },
            max = MAX_BAND_APPS,
        ).map { it.component }
    }

    private fun lastUsed(app: DikcizLaunchableApp, sortInputs: DrawerSortInputs): Long =
        sortInputs.lastUsedMsByPackage[app.packageName] ?: 0L
}
