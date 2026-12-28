package org.fossify.home.dikciz.drawer

import java.util.Locale
import kotlin.math.abs
import org.fossify.home.dikciz.AppTargetKey
import org.fossify.home.dikciz.DikcizCategoryPreview
import org.fossify.home.dikciz.DikcizLaunchableApp

/** Localized titles of the gesture-filter sectors that are not categories. */
internal data class DrawerGestureTitles(
    val work: String = "Work",
    val recent: String = "Recent",
    val ungrouped: String = "Ungrouped",
    val more: String = "More",
)

/**
 * DW-11: one hold-and-swipe sector. A plain category sector
 * carries one [categoryIds] entry; the merged tail sector
 * ("More") carries several and may also fold in Work,
 * Recent or Ungrouped when the cap forces it. [key] matches
 * the [DrawerChip] key the sector selects, so the anchor
 * for a re-entered gesture is a key lookup. [memberCount]
 * and [previewApps] exclude hidden, archived and
 * dont-learn apps (plan I-11): the host passes their keys
 * as excluded and they never reach a count or an icon here,
 * even though a dont-learn app still shows in the filtered
 * list itself.
 */
internal data class FilterSector(
    val key: String,
    val title: String,
    val categoryIds: List<String> = emptyList(),
    val includeWork: Boolean = false,
    val includeRecent: Boolean = false,
    val includeUngrouped: Boolean = false,
    val memberCount: Int = 0,
    val previewApps: List<DikcizLaunchableApp> = emptyList(),
) {
    /** The drawer filter this sector applies in Filter mode. */
    fun toChip(categories: List<DrawerCategory>): DrawerChip = when {
        includeWork && categoryIds.isEmpty() &&
            !includeRecent && !includeUngrouped -> DrawerChip.Work
        includeRecent && categoryIds.isEmpty() &&
            !includeWork && !includeUngrouped -> DrawerChip.Recent
        includeUngrouped && categoryIds.isEmpty() &&
            !includeWork && !includeRecent -> DrawerChip.Ungrouped
        categoryIds.size == 1 && !includeWork &&
            !includeRecent && !includeUngrouped ->
            categories.firstOrNull { it.id == categoryIds.single() }
                ?.let { DrawerChip.Category(it) }
                ?: DrawerChip.More(
                    categories.filter { it.id in categoryIds },
                    includeWork, includeRecent, includeUngrouped,
                )
        else -> DrawerChip.More(
            categories.filter { it.id in categoryIds },
            includeWork, includeRecent, includeUngrouped,
        )
    }
}

/**
 * DW-11 pure sector builder: the native mirror of the
 * Frequent widget's semantic pre-filter (frecency-apps
 * script.js computeGroups), extended with Work and Recent.
 * Categories keep a stable A-Z order so rows stay put as
 * usage shifts (muscle memory); only the overflow merge
 * reads usage, folding the lowest-usage tail into "More"
 * so every app stays reachable by some swipe. No Android
 * types, so every invariant is JVM-tested.
 */
internal object DrawerGestureFilterModel {
    /** Travel before the first sector step, dp. */
    const val DEAD_ZONE_DP = 16f

    /** Widest sector step, dp; compressed on short screens. */
    const val STEP_MAX_DP = 30f

    /** Floor for the compressed step, dp. */
    const val STEP_MIN_DP = 12f

    /** Boundary slack so a resting thumb does not jitter, dp. */
    const val HYSTERESIS_DP = 6f

    /** Returning this close to the hold point clears, dp. */
    const val CENTRE_DP = 12f

    /** Sectors shown before the tail merges into More. */
    const val DEFAULT_MAX_SECTORS = 14

    /**
     * Step for [sectorCount] rows in [usableHeightDp] of
     * upward travel: 30dp until the rows would outrun the
     * thumb sweep, then compressed proportionally so every
     * row still fits one sweep from the hold point.
     */
    fun stepDp(sectorCount: Int, usableHeightDp: Float): Float {
        if (sectorCount <= 1) return STEP_MAX_DP
        val fitted = (usableHeightDp - DEAD_ZONE_DP) / sectorCount
        return fitted.coerceIn(STEP_MIN_DP, STEP_MAX_DP)
    }

    private data class Entry(
        val sector: FilterSector,
        val members: List<DikcizLaunchableApp>,
        val usage: Double,
        /** Merge order: categories first, Work last. */
        val mergeRank: Int,
    )

    fun buildSectors(
        applications: List<DikcizLaunchableApp>,
        categories: List<DrawerCategory>,
        sortInputs: DrawerSortInputs,
        maxSectors: Int = DEFAULT_MAX_SECTORS,
        titles: DrawerGestureTitles = DrawerGestureTitles(),
        excludedKeys: Set<String> = emptySet(),
        locale: Locale = Locale.getDefault(),
    ): List<FilterSector> {
        val visible = applications.filter {
            it.serializedTargetKey !in excludedKeys
        }
        if (visible.isEmpty()) return emptyList()
        val grouped = categories.flatMapTo(HashSet()) { it.memberKeys }
        fun preview(
            members: List<DikcizLaunchableApp>,
            recent: Boolean = false,
        ): List<DikcizLaunchableApp> {
            val byKey = members.associateBy { it.serializedTargetKey }
            return DikcizCategoryPreview.compute(
                members.map { app ->
                    DikcizCategoryPreview.Member(
                        label = app.label,
                        component = app.serializedTargetKey,
                        frecency = if (recent) {
                            (sortInputs.lastUsedMsByPackage[
                                app.packageName,
                            ] ?: 0L).toDouble()
                        } else {
                            sortInputs.frecencyScores[app.packageName]
                                ?: 0.0
                        },
                    )
                },
            ).mapNotNull { byKey[it.component] }
        }
        fun usage(members: List<DikcizLaunchableApp>): Double =
            members.sumOf {
                sortInputs.frecencyScores[it.packageName] ?: 0.0
            }
        val entries = mutableListOf<Entry>()
        val categoryEntries = categories.mapNotNull { category ->
            val members = visible.filter {
                it.serializedTargetKey in category.memberKeys
            }
            if (members.isEmpty()) {
                null
            } else {
                Entry(
                    sector = FilterSector(
                        key = DrawerChip.Category(category).key,
                        title = category.title,
                        categoryIds = listOf(category.id),
                        memberCount = members.size,
                        previewApps = preview(members),
                    ),
                    members = members,
                    usage = usage(members),
                    mergeRank = 0,
                )
            }
        }.sortedWith(
            compareBy<Entry> { it.sector.title.lowercase(locale) }
                .thenBy { it.sector.key },
        )
        entries += categoryEntries
        val work = visible.filter(::isWork)
        if (work.isNotEmpty()) {
            entries += Entry(
                sector = FilterSector(
                    key = DrawerChip.Work.key,
                    title = titles.work,
                    includeWork = true,
                    memberCount = work.size,
                    previewApps = preview(work),
                ),
                members = work,
                usage = usage(work),
                mergeRank = 3,
            )
        }
        val recent = visible.filter {
            (sortInputs.lastUsedMsByPackage[it.packageName] ?: 0L) > 0L
        }
        if (recent.isNotEmpty()) {
            entries += Entry(
                sector = FilterSector(
                    key = DrawerChip.Recent.key,
                    title = titles.recent,
                    includeRecent = true,
                    memberCount = recent.size,
                    previewApps = preview(recent, recent = true),
                ),
                members = recent,
                usage = usage(recent),
                mergeRank = 2,
            )
        }
        val ungrouped = visible.filter {
            it.serializedTargetKey !in grouped
        }
        // Ungrouped is only a filter when categories exist;
        // alone it would name the whole list.
        if (ungrouped.isNotEmpty() && categoryEntries.isNotEmpty()) {
            entries += Entry(
                sector = FilterSector(
                    key = DrawerChip.Ungrouped.key,
                    title = titles.ungrouped,
                    includeUngrouped = true,
                    memberCount = ungrouped.size,
                    previewApps = preview(ungrouped),
                ),
                members = ungrouped,
                usage = usage(ungrouped),
                mergeRank = 1,
            )
        }
        val cap = maxSectors.coerceAtLeast(1)
        if (entries.size <= cap) return entries.map { it.sector }
        // Merge the lowest-usage tail into More until the cap
        // fits; coverage is preserved, granularity goes. More
        // sits last (the far end of the sweep).
        val mergeCount = entries.size - cap + 1
        val merged = entries.sortedWith(
            compareBy<Entry> { it.mergeRank }
                .thenBy { it.usage }
                .thenBy { it.members.size }
                .thenBy { it.sector.title.lowercase(locale) },
        ).take(mergeCount)
        val mergedSet = merged.toSet()
        val moreMembers = merged.flatMap { it.members }
            .distinctBy { it.serializedTargetKey }
        val more = FilterSector(
            key = DrawerChip.More(emptyList()).key,
            title = titles.more,
            categoryIds = merged.flatMap { it.sector.categoryIds },
            includeWork = merged.any { it.sector.includeWork },
            includeRecent = merged.any { it.sector.includeRecent },
            includeUngrouped = merged.any { it.sector.includeUngrouped },
            memberCount = moreMembers.size,
            previewApps = preview(moreMembers),
        )
        return entries.filter { it !in mergedSet }.map { it.sector } + more
    }

    private fun isWork(app: DikcizLaunchableApp): Boolean =
        app.userSerialNumber != AppTargetKey.PERSONAL_USER_SERIAL
}

/**
 * DW-11 pure scrub state machine, mirroring the Frequent
 * widget's indexForDisplacement with the sign flipped for a
 * bottom thumb handle: upward travel steps to later
 * sectors. Scrubbing anchors at the sector the gesture
 * started on (or centre, -1, when unfiltered), so
 * re-entering with a filter set adjusts from that row
 * instead of restarting. Returning to the centre after an
 * excursion clears and re-anchors above the first row;
 * a plain hold changes nothing; ends clamp, never wrap.
 * Crossing a boundary takes the boundary plus hysteresis
 * in the direction of travel, crossing back takes it
 * minus hysteresis.
 */
internal class DrawerGestureScrub(
    private val sectorCount: Int,
    private val stepDp: Float,
    anchorIndex: Int,
    private val hasPriorSelection: Boolean,
) {
    private var anchor: Int = anchorIndex

    var selectedIndex: Int = anchorIndex
        private set

    /** The thumb made a real excursion from the hold point. */
    var moved: Boolean = false
        private set

    /**
     * Sector for [upDp] of upward travel from the hold
     * point (negative when the thumb slides back down).
     * -1 is centre: no sector. When the prior filter's
     * sector vanished ([hasPriorSelection] with no anchor)
     * and the thumb has not really moved, -1 still means
     * "keep the prior filter" — the caller tells the two
     * apart with [moved].
     */
    fun update(upDp: Float): Int {
        if (abs(upDp) >=
            DrawerGestureFilterModel.DEAD_ZONE_DP +
            DrawerGestureFilterModel.HYSTERESIS_DP
        ) {
            moved = true
        }
        if (hasPriorSelection && anchor < 0 && !moved) {
            return selectedIndex
        }
        if (moved && abs(upDp) <= DrawerGestureFilterModel.CENTRE_DP) {
            anchor = -1
            selectedIndex = -1
            return selectedIndex
        }
        var index = selectedIndex
        while (index < sectorCount - 1 &&
            upDp >= boundary(index + 1) +
            DrawerGestureFilterModel.HYSTERESIS_DP
        ) {
            index += 1
        }
        while (index >= 0 &&
            upDp <= boundary(index) -
            DrawerGestureFilterModel.HYSTERESIS_DP
        ) {
            index -= 1
        }
        selectedIndex = index
        return selectedIndex
    }

    /**
     * Upward-travel boundary between sector k-1 and k,
     * relative to the anchor: the first step away from the
     * anchor sits at the dead zone, each further sector one
     * step beyond.
     */
    private fun boundary(k: Int): Float = if (k > anchor) {
        DrawerGestureFilterModel.DEAD_ZONE_DP + (k - anchor - 1) * stepDp
    } else {
        -(DrawerGestureFilterModel.DEAD_ZONE_DP + (anchor - k) * stepDp)
    }
}
