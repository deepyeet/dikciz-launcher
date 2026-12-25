package org.fossify.home.dikciz

import android.content.Context
import org.fossify.home.R

/**
 * Dock reason rendering (SURF-T, amendment §4.5 + §6):
 * [DikcizWhyLabels] decides the reason and copy resource;
 * this formatter resolves it against `strings_surfaces.xml`
 * and owns the pure cell geometry (icon size, reason-line
 * drop rule, compact/regular tier, compact fit estimate).
 * Reasons are shown by default in recents (taskbar) mode;
 * chrome `dockShowReasons` (SURF-CFG) switches the line
 * and its spoken reason off (§9).
 */

/** One dock entry's reason, computed at commit (§6.1). */
internal data class DikcizDockReason(
    val reason: WhyReason,
    /** Last-used instant for RECENT ages; null without one. */
    val lastUsedMs: Long?,
    /** Anchor app label for AFTER_APP; null when unnameable. */
    val anchorLabel: String?,
    val usageAccess: Boolean,
) {
    /** Age at [nowMs], refreshed on return; never negative. */
    fun ageMs(nowMs: Long): Long? =
        lastUsedMs?.let { (nowMs - it).coerceAtLeast(0L) }
}

internal object DikcizWhyLabelFormatter {

    /**
     * Reason band height (PL-3.4): 13dp line at font
     * scale 1, growing with the system font; the icon
     * gives up the space, text is never cut by a fixed
     * band. Short form shows when the full reason does
     * not fit; full text stays in the hold menu.
     */
    val REASON_LINE_DP: Int
        get() = kotlin.math.ceil(
            13f * LauncherDesignTokens.fontScale,
        ).toInt()

    /** Below this icon edge the reason line is dropped (§4.5). */
    const val MINIMUM_ICON_WITH_REASON_DP = 36

    /** Cells narrower than this use compact copy (§6.2). */
    const val REGULAR_MINIMUM_CELL_DP = 72

    private data class Resource(val id: Int, val plural: Boolean)

    private val resources: Map<String, Resource> = mapOf(
        "why_recent_now_compact" to Resource(R.string.why_recent_now_compact, false),
        "why_recent_now_regular" to Resource(R.string.why_recent_now_regular, false),
        "why_recent_now_spoken" to Resource(R.string.why_recent_now_spoken, false),
        "why_recent_now_spoken_opened" to Resource(R.string.why_recent_now_spoken_opened, false),
        "why_recent_now_sheet" to Resource(R.string.why_recent_now_sheet, false),
        "why_recent_now_sheet_opened" to Resource(R.string.why_recent_now_sheet_opened, false),
        "why_recent_minutes_compact" to Resource(R.plurals.why_recent_minutes_compact, true),
        "why_recent_minutes_regular" to Resource(R.plurals.why_recent_minutes_regular, true),
        "why_recent_minutes_spoken" to Resource(R.plurals.why_recent_minutes_spoken, true),
        "why_recent_minutes_spoken_opened" to Resource(R.plurals.why_recent_minutes_spoken_opened, true),
        "why_recent_minutes_sheet" to Resource(R.plurals.why_recent_minutes_sheet, true),
        "why_recent_minutes_sheet_opened" to Resource(R.plurals.why_recent_minutes_sheet_opened, true),
        "why_recent_hours_compact" to Resource(R.plurals.why_recent_hours_compact, true),
        "why_recent_hours_regular" to Resource(R.plurals.why_recent_hours_regular, true),
        "why_recent_hours_spoken" to Resource(R.plurals.why_recent_hours_spoken, true),
        "why_recent_hours_spoken_opened" to Resource(R.plurals.why_recent_hours_spoken_opened, true),
        "why_recent_hours_sheet" to Resource(R.plurals.why_recent_hours_sheet, true),
        "why_recent_hours_sheet_opened" to Resource(R.plurals.why_recent_hours_sheet_opened, true),
        "why_recent_days_compact" to Resource(R.plurals.why_recent_days_compact, true),
        "why_recent_days_regular" to Resource(R.plurals.why_recent_days_regular, true),
        "why_recent_days_spoken" to Resource(R.plurals.why_recent_days_spoken, true),
        "why_recent_days_spoken_opened" to Resource(R.plurals.why_recent_days_spoken_opened, true),
        "why_recent_days_sheet" to Resource(R.plurals.why_recent_days_sheet, true),
        "why_recent_days_sheet_opened" to Resource(R.plurals.why_recent_days_sheet_opened, true),
        "why_after_app_compact" to Resource(R.string.why_after_app_compact, false),
        "why_after_app_regular" to Resource(R.string.why_after_app_regular, false),
        "why_after_app_spoken" to Resource(R.string.why_after_app_spoken, false),
        "why_after_app_sheet" to Resource(R.string.why_after_app_sheet, false),
        "why_usual_time_compact" to Resource(R.string.why_usual_time_compact, false),
        "why_usual_time_regular" to Resource(R.string.why_usual_time_regular, false),
        "why_usual_time_spoken" to Resource(R.string.why_usual_time_spoken, false),
        "why_usual_time_sheet" to Resource(R.string.why_usual_time_sheet, false),
        "why_usual_time_spoken_opened" to Resource(R.string.why_usual_time_spoken_opened, false),
        "why_usual_time_sheet_opened" to Resource(R.string.why_usual_time_sheet_opened, false),
        "why_heavy_use_compact" to Resource(R.string.why_heavy_use_compact, false),
        "why_heavy_use_regular" to Resource(R.string.why_heavy_use_regular, false),
        "why_heavy_use_spoken" to Resource(R.string.why_heavy_use_spoken, false),
        "why_heavy_use_sheet" to Resource(R.string.why_heavy_use_sheet, false),
        "why_heavy_use_spoken_opened" to Resource(R.string.why_heavy_use_spoken_opened, false),
        "why_heavy_use_sheet_opened" to Resource(R.string.why_heavy_use_sheet_opened, false),
        "why_frequent_compact" to Resource(R.string.why_frequent_compact, false),
        "why_frequent_regular" to Resource(R.string.why_frequent_regular, false),
        "why_frequent_spoken" to Resource(R.string.why_frequent_spoken, false),
        "why_frequent_sheet" to Resource(R.string.why_frequent_sheet, false),
        "why_frequent_spoken_opened" to Resource(R.string.why_frequent_spoken_opened, false),
        "why_frequent_sheet_opened" to Resource(R.string.why_frequent_sheet_opened, false),
        "why_suggested_compact" to Resource(R.string.why_suggested_compact, false),
        "why_suggested_regular" to Resource(R.string.why_suggested_regular, false),
        "why_suggested_spoken" to Resource(R.string.why_suggested_spoken, false),
        "why_suggested_sheet" to Resource(R.string.why_suggested_sheet, false),
        "why_pinned_compact" to Resource(R.string.why_pinned_compact, false),
        "why_pinned_regular" to Resource(R.string.why_pinned_regular, false),
        "why_pinned_spoken" to Resource(R.string.why_pinned_spoken, false),
        "why_pinned_sheet" to Resource(R.string.why_pinned_sheet, false),
        "why_new_install_compact" to Resource(R.string.why_new_install_compact, false),
        "why_new_install_regular" to Resource(R.string.why_new_install_regular, false),
        "why_new_install_spoken" to Resource(R.string.why_new_install_spoken, false),
        "why_new_install_sheet" to Resource(R.plurals.why_new_install_sheet, true),
    )

    /** Every resource this formatter can resolve (WL-5 test). */
    val handledResNames: Set<String> get() = resources.keys

    fun tierForCellWidth(cellWidthDp: Int): WhyTier =
        if (cellWidthDp < REGULAR_MINIMUM_CELL_DP) {
            WhyTier.COMPACT
        } else {
            WhyTier.REGULAR
        }

    /**
     * §4.5 icon edge with a reason line:
     * `min(48, dockHeightDp - reasonLine - 4)`, or null when
     * that is under 36dp and the reason line is dropped (the
     * icon then stays as today, [DikcizDockView.iconSizeDp]).
     * The row height itself never changes.
     */
    fun iconSizeDpWithReason(dockHeightDp: Int): Int? {
        val icon = minOf(
            DikcizDockView.GRID_ICON_DP,
            dockHeightDp - REASON_LINE_DP - 4,
        )
        return icon.takeIf { it >= MINIMUM_ICON_WITH_REASON_DP }
    }

    fun reasonShown(dockHeightDp: Int): Boolean =
        iconSizeDpWithReason(dockHeightDp) != null

    /**
     * Conservative compact-fit estimate (§6.2): average glyph
     * advance 0.62em at [textSp] scaled by [fontScale], plus
     * letter-spacing slack. The dock metadata size is 9sp, so
     * the longest compact copy ("For you", "Pinned") fits a
     * 51dp cell at font scale 1.0 and 1.3 without ellipsis;
     * the view still ellipsizes as a safety net, and TalkBack
     * carries the full spoken reason either way.
     */
    fun compactTextWidthDp(
        text: String,
        textSp: Float,
        fontScale: Float,
    ): Double = text.length * 0.62 * textSp * fontScale

    fun compactFits(
        text: String,
        cellWidthDp: Int,
        textSp: Float,
        fontScale: Float,
    ): Boolean =
        compactTextWidthDp(text, textSp, fontScale) <= cellWidthDp

    /**
     * Formatted copy for [reason] at [tier], or null when the
     * truth rule has no text there (age reason without an
     * age, AFTER_APP without a nameable anchor).
     */
    fun format(
        context: Context,
        reason: DikcizDockReason,
        tier: WhyTier,
        nowMs: Long,
    ): String? {
        val copy = DikcizWhyLabels.copy(
            reason.reason, reason.ageMs(nowMs), tier,
            reason.usageAccess,
        ) ?: return null
        if (copy.needsAnchorName && reason.anchorLabel.isNullOrBlank()) {
            return null
        }
        val resource = resources[copy.resName] ?: return null
        return if (resource.plural) {
            val quantity = copy.quantity ?: return null
            context.resources.getQuantityString(
                resource.id, quantity, quantity,
            )
        } else if (copy.needsAnchorName) {
            context.getString(resource.id, reason.anchorLabel)
        } else {
            context.getString(resource.id)
        }
    }

    /**
     * TalkBack text for a dock cell (WL-3): the reason is
     * spoken only when the reason line is shown at this dock
     * height. The composed description is the same field the
     * semantic snapshot redacts for dock entries (WL-4).
     */
    fun contentDescription(
        context: Context,
        label: String,
        reason: DikcizDockReason?,
        dockHeightDp: Int,
        nowMs: Long,
    ): String {
        if (reason == null || !reasonShown(dockHeightDp)) return label
        val spoken = format(context, reason, WhyTier.SPOKEN, nowMs)
            ?: return label
        return context.getString(
            R.string.dikciz_dock_entry_reason_description,
            label, spoken,
        )
    }
}
