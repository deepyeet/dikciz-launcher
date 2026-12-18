package org.fossify.home.dikciz

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import org.fossify.home.R

/**
 * Next-app suggestion strip (0.55.0): an additive predictive
 * row above the dock on Home, and the zero-query row at the
 * top of the drawer. It never replaces the page grid, dock or
 * alphabetical drawer list, never auto-launches, and hides
 * itself entirely when the confidence gate is closed (no
 * entries), so cold start costs no layout.
 *
 * Each cell shows icon, label and the why-label ("Often after
 * Chrome", "Frequent", "Explore · rarely opened") so the
 * prediction is explainable at a glance; long-press opens the
 * same app action sheet as the dock (pin/demote/dont-learn
 * corrections live there). Identity stays in the owner's
 * accessibility label; semantic IDs are opaque slot indices
 * and snapshot/screenshot/a11y redaction treats the strip
 * exactly like the dock, because its order is usage data.
 */
internal class DikcizSuggestionStripView @JvmOverloads constructor(
    context: Context,
    attributes: AttributeSet? = null,
    defaultStyleAttribute: Int = 0,
) : HorizontalScrollView(context, attributes, defaultStyleAttribute) {
    internal data class Entry(
        /** Stable component identity, for render-unchanged checks. */
        val key: String,
        val label: String,
        val why: String,
        val icon: Drawable?,
        val semanticID: String,
        val onSelected: () -> Unit,
        val onLongPressed: () -> Unit,
    )

    /** Cells parallel to the last [setEntries], for semantic registration. */
    var buttons: List<View> = emptyList()
        private set

    var entries: List<Entry> = emptyList()
        private set

    private val row = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
    }

    init {
        isHorizontalScrollBarEnabled = false
        isFillViewport = true
        overScrollMode = OVER_SCROLL_NEVER
        visibility = View.GONE
        contentDescription =
            context.getString(R.string.dikciz_suggestions_title)
        addView(
            row,
            LayoutParams(
                LayoutParams.WRAP_CONTENT,
                LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    fun setEntries(newEntries: List<Entry>) {
        // Home return refreshes suggestions on every start;
        // identical cells only rebind callbacks (dock rule).
        if (buttons.size == newEntries.size &&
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
            visibility = if (newEntries.isEmpty()) {
                View.GONE
            } else {
                View.VISIBLE
            }
            return
        }
        entries = newEntries
        row.removeAllViews()
        buttons = newEntries.map { entry ->
            val cell = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = context.getDrawable(
                    R.drawable.dikciz_drawer_row,
                )
                contentDescription = context.getString(
                    R.string.dikciz_suggestion_entry_description,
                    entry.label,
                    entry.why,
                )
                ViewCompat.setStateDescription(
                    this,
                    context.getString(
                        R.string.dikciz_suggestion_entry_state,
                    ),
                )
                isClickable = true
                isLongClickable = true
                setOnClickListener { entry.onSelected() }
                setOnLongClickListener {
                    entry.onLongPressed()
                    true
                }
                setPadding(
                    densityPixels(CELL_HORIZONTAL_PADDING_DP),
                    densityPixels(CELL_VERTICAL_PADDING_DP),
                    densityPixels(CELL_HORIZONTAL_PADDING_DP),
                    densityPixels(CELL_VERTICAL_PADDING_DP),
                )
            }
            val iconSize = densityPixels(ICON_SIZE_DP)
            cell.addView(
                ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER
                    contentDescription = null
                    importantForAccessibility =
                        View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    entry.icon?.let { setImageDrawable(it) }
                },
                LinearLayout.LayoutParams(iconSize, iconSize),
            )
            cell.addView(
                TextView(context).apply {
                    text = entry.label
                    textSize = LABEL_TEXT_SP
                    setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setShadowLayer(4f, 0f, 1f, Color.BLACK)
                    importantForAccessibility =
                        View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },
                LinearLayout.LayoutParams(
                    densityPixels(CELL_WIDTH_DP),
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
            cell.addView(
                TextView(context).apply {
                    text = entry.why
                    textSize = WHY_TEXT_SP
                    setTextColor(Color.WHITE)
                    alpha = WHY_ALPHA
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setShadowLayer(4f, 0f, 1f, Color.BLACK)
                    importantForAccessibility =
                        View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },
                LinearLayout.LayoutParams(
                    densityPixels(CELL_WIDTH_DP),
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
            row.addView(
                cell,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
            cell
        }
        visibility = if (newEntries.isEmpty()) {
            View.GONE
        } else {
            View.VISIBLE
        }
    }

    private fun renderIdentity(
        entry: Entry,
    ): DikcizDockRenderIdentity = DikcizDockRenderIdentity(
        key = entry.key,
        // Why-label is rendered text: a changed reason with the
        // same app must rebuild, not silently keep the old one.
        label = entry.label + "\u0000" + entry.why,
        semanticID = entry.semanticID,
        iconToken = (entry.icon as? BitmapDrawable)?.bitmap
            ?: entry.icon,
    )

    private fun densityPixels(valueDP: Int): Int =
        (valueDP * resources.displayMetrics.density).toInt()

    private companion object {
        const val ICON_SIZE_DP = 40
        const val CELL_WIDTH_DP = 84
        const val CELL_HORIZONTAL_PADDING_DP = 6
        const val CELL_VERTICAL_PADDING_DP = 4
        const val LABEL_TEXT_SP = 11f
        const val WHY_TEXT_SP = 9f
        const val WHY_ALPHA = 0.85f
    }
}

/**
 * Opaque suggestion semantic ID: slot index only, never the
 * package or label (dock rule: order is usage data).
 */
internal fun dikcizSuggestionSemanticID(index: Int): String =
    "launcher:suggestion:$index"

internal fun dikcizDrawerSuggestionSemanticID(index: Int): String =
    "launcher:drawerSuggestion:$index"
