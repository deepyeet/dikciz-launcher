package org.fossify.home.dikciz

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import org.fossify.home.R
import org.fossify.home.dikciz.ui.uiRowFeedbackDrawable

/**
 * The native dynamic dock row: recent or frecent apps as a
 * taskbar-style strip above the bottom chrome. It is first-party
 * UI fed directly from usage access in the home activity; usage
 * data is never handed to HTML widgets or custom apps, which the
 * command registry denies usage reads.
 *
 * Icons sit directly on the wallpaper — no pill/circle surface
 * behind them, only the press/focus feedback drawable. Icon size
 * matches the frequent-apps grid (48dp at the default row
 * height) instead of deriving from the row height. The row
 * scrolls horizontally when entries exceed the width, so a
 * larger dock count stays dense instead of shrinking targets.
 * This row never shows app labels (owner decision
 * 2026-12-18): chrome `dockShowLabels` scopes to the bottom
 * chrome shortcut row only. In recents (taskbar) mode each
 * icon instead carries a short reason line under it, shown
 * by default (SURF-T, amendment §6) and switchable with
 * chrome `dockShowReasons` (SURF-CFG); the row height
 * never changes to fit it (§4.5).
 *
 * The row hides itself when it has no entries (static mode,
 * usage access missing, or nothing resumed yet) instead of
 * leaving an empty band.
 */
internal class DikcizDockView @JvmOverloads constructor(
    context: Context,
    attributes: AttributeSet? = null,
    defaultStyleAttribute: Int = 0,
) : HorizontalScrollView(context, attributes, defaultStyleAttribute) {
    internal data class Entry(
        /** Stable component identity, for render-unchanged checks. */
        val key: String,
        val label: String,
        val icon: Drawable?,
        val semanticID: String,
        val onSelected: () -> Unit,
        val onLongPressed: (View) -> Unit,
        /**
         * The one variable prediction slot (0.55.0): marked
         * "Suggested" so its identity is never mistaken for a
         * stable anchor, whatever the label setting.
         */
        val isVariable: Boolean = false,
        /**
         * Taskbar reason (recents mode only): rendered under
         * the icon and spoken after the app name, only while
         * the reason line fits the row height (WL-3).
         */
        val reason: DikcizDockReason? = null,
        /** 1dp hairline before this entry (smart section). */
        val dividerBefore: Boolean = false,
        /** App identity for drag-to-Home (P2.3-T4b). */
        val application: DikcizLaunchableApp? = null,
    )

    /** Called per bound cell; drag source install (T4b). */
    var onCellBound: ((Entry, View) -> Unit)? = null

    /** Cells parallel to the last [setEntries] call, for semantic registration. */
    var buttons: List<View> = emptyList()
        private set

    var entries: List<Entry> = emptyList()
        private set

    private val row = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
    }

    /**
     * Row height in dp (chrome `dockHeightDp`). Changing it
     * relayouts the retained cells immediately; the next
     * [setEntries] rebuilds instead of taking the
     * render-unchanged path, so icons re-decode at the new size.
     */
    var dockHeightDp: Int = DikcizChromeConfiguration.DEFAULT_DOCK_HEIGHT_DP
        set(value) {
            if (field == value) return
            field = value
            relayoutCells()
        }

    /**
     * Chrome `dockShowReasons` (SURF-CFG, default on):
     * off hides the reason line and its spoken reason.
     * The entry keeps its reason value, so the mis-tap
     * cooldown for a changed slot still applies.
     */
    var showReasons: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            if (entries.isNotEmpty()) {
                forceRebuild = true
                setEntries(entries)
            }
        }

    /**
     * Rendered reason/variable colour (B1), set by the
     * host from [DikcizRenderedText.dockArgb]: white over
     * the wallpaper, theme text over a known explicit
     * launcher background. Changing it rebuilds the row.
     */
    var textColorArgb: Int = DikcizRenderedText.WHITE_ARGB
        set(value) {
            if (field == value) return
            field = value
            if (entries.isNotEmpty()) {
                forceRebuild = true
                setEntries(entries)
            }
        }


    private var renderedHeightDp: Int = dockHeightDp

    /** Reason texts as rendered, for age-refresh change checks. */
    private var renderedReasonTexts: List<String> = emptyList()
    private var forceRebuild: Boolean = false

    init {
        isHorizontalScrollBarEnabled = false
        isFillViewport = true
        overScrollMode = OVER_SCROLL_NEVER
        visibility = View.GONE
        addView(
            row,
            LayoutParams(
                LayoutParams.WRAP_CONTENT,
                LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    private fun relayoutCells() {
        buttons.forEach { cell ->
            cell.layoutParams = LinearLayout.LayoutParams(
                densityPixels(buttonWidthDp(dockHeightDp)),
                densityPixels(dockHeightDp),
            )
        }
        requestLayout()
    }

    fun setEntries(newEntries: List<Entry>) {
        // Home return refreshes the dock on every start. Rebuilding
        // identical cells made the row flash and re-layout even
        // when nothing changed, so a render-identical refresh only
        // rebinds callbacks onto the retained cells.
        if (!forceRebuild && buttons.size == newEntries.size &&
            renderedHeightDp == dockHeightDp &&
            dikcizDockRenderUnchanged(
                entries.map(::renderIdentity),
                newEntries.map(::renderIdentity),
            )
        ) {
            entries = newEntries
            buttons.zip(newEntries).forEach { (cell, entry) ->
                cell.setOnClickListener { entry.onSelected() }
                cell.setOnLongClickListener {
                    entry.onLongPressed(cell)
                    true
                }
                onCellBound?.invoke(entry, cell)
            }
            visibility = if (newEntries.isEmpty()) View.GONE else View.VISIBLE
            return
        }
        entries = newEntries
        renderedHeightDp = dockHeightDp
        forceRebuild = false
        renderedReasonTexts = newEntries.map {
            (reasonText(it) ?: "") + "\u0000" +
                entryContentDescription(it)
        }
        row.removeAllViews()
        buttons = newEntries.map { entry ->
            if (entry.dividerBefore) {
                row.addView(
                    View(context).apply {
                        setBackgroundColor(dividerColorArgb())
                        importantForAccessibility =
                            View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    },
                    LinearLayout.LayoutParams(
                        densityPixels(1),
                        densityPixels(dockHeightDp),
                    ),
                )
            }
            val cell = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                // Press/focus feedback only; no surface behind
                // the icon.
                background = uiRowFeedbackDrawable()
                contentDescription = entryContentDescription(entry)
                ViewCompat.setStateDescription(
                    this,
                    context.getString(R.string.dikciz_dock_entry_state),
                )
                isClickable = true
                isLongClickable = true
                setOnClickListener { entry.onSelected() }
                setOnLongClickListener {
                    entry.onLongPressed(this)
                    true
                }
                DikcizAccessibilityActions.installAppActionsAction(this)
            }
            val iconSize = densityPixels(
                iconSizeDpForEntry(
                    dockHeightDp, entry, showReasons,
                ),
            )
            cell.addView(
                ImageButton(context).apply {
                    background = null
                    backgroundTintList = null
                    scaleType = ImageView.ScaleType.CENTER
                    setPadding(NO_SIZE, NO_SIZE, NO_SIZE, NO_SIZE)
                    contentDescription = entry.label
                    isClickable = false
                    isLongClickable = false
                    entry.icon?.let { icon -> setImageDrawable(icon) }
                },
                LinearLayout.LayoutParams(iconSize, iconSize),
            )
            if (entry.isVariable) {
                cell.addView(
                    TextView(context).apply {
                        text = context.getString(
                            R.string.dikciz_suggestion_entry_state,
                        )
                        textSize = VARIABLE_TEXT_SP
                        setTextColor(textColorArgb)
                        gravity = Gravity.CENTER
                        maxLines = 1
                        setShadowLayer(
                            4f, 0f, 1f,
                            DikcizRenderedText.shadowArgb(
                                textColorArgb,
                            ),
                        )
                        importantForAccessibility =
                            View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    },
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }
            reasonText(entry)?.let { text ->
                cell.addView(
                    TextView(context).apply {
                        this.text = text
                        textSize = VARIABLE_TEXT_SP
                        setTextColor(textColorArgb)
                        gravity = Gravity.CENTER
                        maxLines = 1
                        ellipsize =
                            android.text.TextUtils.TruncateAt.END
                        includeFontPadding = false
                        setShadowLayer(
                            4f, 0f, 1f,
                            DikcizRenderedText.shadowArgb(
                                textColorArgb,
                            ),
                        )
                        importantForAccessibility =
                            View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    },
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        densityPixels(
                            DikcizWhyLabelFormatter.REASON_LINE_DP,
                        ),
                    ),
                )
            }
            row.addView(
                cell,
                LinearLayout.LayoutParams(
                    densityPixels(buttonWidthDp(dockHeightDp)),
                    densityPixels(dockHeightDp),
                ),
            )
            cell
        }
        buttons.zip(newEntries).forEach { (cell, entry) ->
            onCellBound?.invoke(entry, cell)
        }
        visibility = if (newEntries.isEmpty()) View.GONE else View.VISIBLE
    }

    /**
     * Reason line text at the current row height, or null
     * when the entry has no reason or the line is dropped
     * for a short row (§4.5). Compact copy under 72dp cells.
     */
    private fun reasonText(entry: Entry): String? {
        if (!showReasons) return null
        val reason = entry.reason ?: return null
        if (!DikcizWhyLabelFormatter.reasonShown(dockHeightDp)) {
            return null
        }
        return DikcizWhyLabelFormatter.format(
            context, reason,
            DikcizWhyLabelFormatter.tierForCellWidth(
                buttonWidthDp(dockHeightDp),
            ),
            System.currentTimeMillis(),
        )
    }

    private fun entryContentDescription(entry: Entry): String =
        if (entry.isVariable) {
            context.getString(
                R.string.dikciz_dock_variable_entry_description,
                entry.label,
            )
        } else {
            DikcizWhyLabelFormatter.contentDescription(
                context, entry.label,
                if (showReasons) entry.reason else null,
                dockHeightDp, System.currentTimeMillis(),
            )
        }

    /**
     * Ages refresh on return (§6.1): reason texts and spoken
     * descriptions recompute from the stored last-used
     * instants without changing membership or order. A
     * no-op when nothing age-based is shown.
     */
    fun refreshReasonAges() {
        if (entries.none { it.reason != null }) return
        val currentTexts = entries.map {
            (reasonText(it) ?: "") + "\u0000" +
                entryContentDescription(it)
        }
        if (currentTexts == renderedReasonTexts) return
        forceRebuild = true
        setEntries(entries)
    }

    private fun renderIdentity(entry: Entry): DikcizDockRenderIdentity =
        dikcizDockRenderIdentity(
            entry = entry,
            reasonText = reasonText(entry),
            // Spoken description is part of identity: an
            // anchor or usage-access change under identical
            // visible copy must rebuild, not keep stale
            // TalkBack text.
            contentDescription = entryContentDescription(entry),
            iconToken = (entry.icon as? BitmapDrawable)?.bitmap
                ?: entry.icon,
        )

    /** Hairline in the rendered text colour, softened. */
    private fun dividerColorArgb(): Int =
        (DIVIDER_ALPHA shl ALPHA_SHIFT) or
            (textColorArgb and RGB_MASK)

    private fun densityPixels(valueDP: Int): Int {
        return LauncherDesignTokens.dpToPx(
            valueDP, resources.displayMetrics.density,
        )
    }

    internal companion object {
        private const val NO_SIZE = 0
        private const val DIVIDER_ALPHA: Int = 0x66
        private const val ALPHA_SHIFT: Int = 24
        private const val RGB_MASK: Int = 0x00FFFFFF
        private const val MINIMUM_BUTTON_WIDTH_DP = 52
        private val VARIABLE_TEXT_SP: Float =
            LauncherDesignTokens.metrics(
                LauncherSurface.FrequentDock,
            ).metadataSp

        /** Frequent-apps grid icon edge; the dock matches it. */
        val GRID_ICON_DP: Int
            get() = LauncherDesignTokens
                .metrics(LauncherSurface.FrequentDock).iconDp

        /**
         * Cell width: icon plus breathing room, never below a
         * comfortable touch target. Overflow scrolls instead of
         * shrinking cells.
         */
        fun buttonWidthDp(dockHeightDp: Int): Int =
            maxOf(MINIMUM_BUTTON_WIDTH_DP, dockHeightDp * 7 / 8)

        /**
         * Icon edge: grid-consistent 48dp at the default 64dp
         * row, stepping down only when the row is too short.
         * No label band is reserved: this row is unlabeled.
         */
        fun iconSizeDp(dockHeightDp: Int): Int {
            return minOf(GRID_ICON_DP, dockHeightDp - 12)
                .coerceAtLeast(24)
        }

        /**
         * Icon edge for one entry: taskbar entries reserve
         * the reason line (§4.5); every other entry keeps
         * today's size exactly (rollback modes unchanged).
         */
        fun iconSizeDpForEntry(
            dockHeightDp: Int,
            entry: Entry,
            showReasons: Boolean = true,
        ): Int = if (entry.reason == null || !showReasons) {
            iconSizeDp(dockHeightDp)
        } else {
            DikcizWhyLabelFormatter
                .iconSizeDpWithReason(dockHeightDp)
                ?: iconSizeDp(dockHeightDp)
        }
    }
}

/**
 * Render identity for one dock entry, spoken description
 * included. Icon drawables are fresh wrappers around the
 * cached bitmap; the bitmap instance is the identity. A
 * non-bitmap icon has no provable identity, so it compares
 * by wrapper and always rebuilds.
 */
internal fun dikcizDockRenderIdentity(
    entry: DikcizDockView.Entry,
    reasonText: String?,
    contentDescription: String,
    iconToken: Any?,
): DikcizDockRenderIdentity = DikcizDockRenderIdentity(
    key = entry.key,
    label = entry.label +
        (if (entry.isVariable) "\u0000variable" else "") +
        "\u0000" + (reasonText ?: "") +
        "\u0000" + contentDescription +
        (if (entry.dividerBefore) "\u0000divider" else ""),
    semanticID = entry.semanticID,
    iconToken = iconToken,
)
