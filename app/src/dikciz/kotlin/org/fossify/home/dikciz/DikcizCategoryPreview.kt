package org.fossify.home.dikciz

/**
 * Pure category-preview selection/geometry (CF1).
 *
 * Step 0 found the owner's left filter list in the HTML
 * frecency-apps widget (one representative icon + category
 * name, thumb covering the right); the native categories
 * widget already shows a 2x2 mini preview per bubble. This
 * object is the shared native rule for that preview — up
 * to [MAX_ICONS] members, frecency first — and the HTML
 * widget mirrors it in computeGroups(). Hidden and
 * archived apps are never previewed: the hosts already
 * exclude them (native section builder drops
 * hidden/excluded/self; the frecency projection excludes
 * hidden), and the filter here is the second line so a
 * future caller cannot leak one into a preview row.
 * No Android types, so every invariant is JVM-tested.
 */
internal object DikcizCategoryPreview {

    /** Preview icons per category (18dp group-mini token). */
    const val MAX_ICONS = 4

    /** Gap between preview icons, dp. */
    const val GAP_DP = 4

    /** Minimum filter-row height (touch target), dp. */
    const val MIN_ROW_HEIGHT_DP = 48

    internal data class Member(
        val label: String,
        val component: String,
        val frecency: Double,
        val hidden: Boolean = false,
        val archived: Boolean = false,
    )

    /**
     * Up to [max] preview members: hidden/archived
     * excluded, frecency descending, then label
     * (case-insensitive), then component for determinism.
     * Duplicate components keep only their best-ranked
     * occurrence.
     */
    fun compute(
        members: List<Member>,
        max: Int = MAX_ICONS,
    ): List<Member> {
        if (max <= 0) return emptyList()
        return members
            .filter { !it.hidden && !it.archived }
            .sortedWith(
                compareByDescending<Member> { it.frecency }
                    .thenBy { it.label.lowercase() }
                    .thenBy { it.component },
            )
            .distinctBy { it.component }
            .take(max)
    }

    /**
     * Physical left edges of the preview icons in a
     * start-aligned row. LTR: the first icon's left edge
     * is exactly [startPaddingPx] (thumb covers the right,
     * so the preview hugs the start). RTL mirrors: the
     * first icon hugs the right edge at the same padding.
     */
    fun iconLeftEdgesPx(
        iconCount: Int,
        iconPx: Int,
        gapPx: Int,
        startPaddingPx: Int,
        rowWidthPx: Int,
        rtl: Boolean,
    ): List<Int> {
        if (iconCount <= 0) return emptyList()
        val step = iconPx + gapPx
        return (0 until iconCount).map { index ->
            if (rtl) {
                rowWidthPx - startPaddingPx - iconPx -
                    index * step
            } else {
                startPaddingPx + index * step
            }
        }
    }

    /**
     * TalkBack label: "<Category>, <n> app(s), including
     * <A>, <B>, <C>". Names are the first three preview
     * labels; the including clause is omitted when the
     * preview is empty.
     */
    fun talkBackLabel(
        category: String,
        totalApps: Int,
        previewLabels: List<String>,
    ): String {
        val apps = if (totalApps == 1) "1 app"
        else "$totalApps apps"
        val names = previewLabels.take(3)
            .filter { it.isNotBlank() }
        return if (names.isEmpty()) {
            "$category, $apps"
        } else {
            "$category, $apps, including " +
                names.joinToString(", ")
        }
    }
}
