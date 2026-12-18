package org.fossify.home.dikciz

import android.content.Context
import android.graphics.Color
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
 * Labels are optional (chrome `dockShowLabels`, default off).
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
        val onLongPressed: () -> Unit,
        /**
         * The one variable prediction slot (0.55.0): marked
         * "Suggested" so its identity is never mistaken for a
         * stable anchor, whatever the label setting.
         */
        val isVariable: Boolean = false,
    )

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

    /** Optional text labels under icons (chrome `dockShowLabels`). */
    var dockShowLabels: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            // Force a rebuild on the next setEntries.
            renderedHeightDp = -1
            if (entries.isNotEmpty()) {
                val current = entries
                entries = emptyList()
                buttons = emptyList()
                setEntries(current)
            }
        }

    private var renderedHeightDp: Int = dockHeightDp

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
        if (buttons.size == newEntries.size &&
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
                    entry.onLongPressed()
                    true
                }
            }
            visibility = if (newEntries.isEmpty()) View.GONE else View.VISIBLE
            return
        }
        entries = newEntries
        renderedHeightDp = dockHeightDp
        row.removeAllViews()
        buttons = newEntries.map { entry ->
            val cell = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                // Press/focus feedback only; no surface behind
                // the icon.
                background = context.getDrawable(
                    R.drawable.dikciz_drawer_row,
                )
                contentDescription = if (entry.isVariable) {
                    context.getString(
                        R.string.dikciz_dock_variable_entry_description,
                        entry.label,
                    )
                } else {
                    entry.label
                }
                ViewCompat.setStateDescription(
                    this,
                    context.getString(R.string.dikciz_dock_entry_state),
                )
                isClickable = true
                isLongClickable = true
                setOnClickListener { entry.onSelected() }
                setOnLongClickListener {
                    entry.onLongPressed()
                    true
                }
            }
            val iconSize = densityPixels(
                iconSizeDp(dockHeightDp, dockShowLabels),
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
            if (entry.isVariable && !dockShowLabels) {
                cell.addView(
                    TextView(context).apply {
                        text = context.getString(
                            R.string.dikciz_suggestion_entry_state,
                        )
                        textSize = VARIABLE_TEXT_SP
                        setTextColor(Color.WHITE)
                        gravity = Gravity.CENTER
                        maxLines = 1
                        setShadowLayer(4f, 0f, 1f, Color.BLACK)
                        importantForAccessibility =
                            View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    },
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }
            if (dockShowLabels) {
                cell.addView(
                    TextView(context).apply {
                        text = entry.label
                        textSize = LABEL_TEXT_SP
                        setTextColor(Color.WHITE)
                        gravity = Gravity.CENTER
                        maxLines = 1
                        ellipsize = android.text.TextUtils
                            .TruncateAt.END
                        setShadowLayer(4f, 0f, 1f, Color.BLACK)
                    },
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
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
        visibility = if (newEntries.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun renderIdentity(entry: Entry): DikcizDockRenderIdentity =
        DikcizDockRenderIdentity(
            key = entry.key,
            label = entry.label +
                if (entry.isVariable) "\u0000variable" else "",
            semanticID = entry.semanticID,
            // Icon drawables are fresh wrappers around the cached
            // bitmap; the bitmap instance is the render identity.
            // A non-bitmap icon has no provable identity, so it
            // compares by wrapper and always rebuilds.
            iconToken = (entry.icon as? BitmapDrawable)?.bitmap ?: entry.icon,
        )

    private fun densityPixels(valueDP: Int): Int {
        return (valueDP * resources.displayMetrics.density).toInt()
    }

    internal companion object {
        private const val NO_SIZE = 0
        private const val MINIMUM_BUTTON_WIDTH_DP = 52
        private const val LABEL_TEXT_SP = 11f
        private const val VARIABLE_TEXT_SP = 9f

        /** Frequent-apps grid icon edge; the dock matches it. */
        const val GRID_ICON_DP = 48

        /**
         * Cell width: icon plus breathing room, never below a
         * comfortable touch target. Overflow scrolls instead of
         * shrinking cells.
         */
        fun buttonWidthDp(dockHeightDp: Int): Int =
            maxOf(MINIMUM_BUTTON_WIDTH_DP, dockHeightDp * 7 / 8)

        /**
         * Icon edge: grid-consistent 48dp at the default 64dp
         * row, stepping down only when the row is too short (or
         * labels take the bottom band).
         */
        fun iconSizeDp(dockHeightDp: Int, showLabels: Boolean = false): Int {
            val reserved = if (showLabels) 30 else 12
            return minOf(GRID_ICON_DP, dockHeightDp - reserved)
                .coerceAtLeast(24)
        }
    }
}
