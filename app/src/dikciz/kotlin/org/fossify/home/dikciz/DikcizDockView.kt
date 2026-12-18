package org.fossify.home.dikciz

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import org.fossify.home.R

/**
 * The native dynamic dock row: recent or frecent apps as a taskbar-style
 * strip above the bottom chrome. It is first-party UI fed directly from
 * usage access in the home activity; usage data is never handed to HTML
 * widgets or custom apps, which the command registry denies usage reads.
 *
 * The row hides itself when it has no entries (static mode, usage access
 * missing, or nothing resumed yet) instead of leaving an empty band.
 */
internal class DikcizDockView @JvmOverloads constructor(
    context: Context,
    attributes: AttributeSet? = null,
    defaultStyleAttribute: Int = 0,
) : LinearLayout(context, attributes, defaultStyleAttribute) {
    internal data class Entry(
        /** Stable component identity, for render-unchanged checks. */
        val key: String,
        val label: String,
        val icon: Drawable?,
        val semanticID: String,
        val onSelected: () -> Unit,
        val onLongPressed: () -> Unit,
    )

    /** Buttons parallel to the last [setEntries] call, for semantic registration. */
    var buttons: List<ImageButton> = emptyList()
        private set

    var entries: List<Entry> = emptyList()
        private set

    /**
     * Row height in dp (chrome `dockHeightDp`). Changing it
     * relayouts the retained buttons immediately; the next
     * [setEntries] rebuilds instead of taking the
     * render-unchanged path, so icons re-decode at the new size.
     */
    var dockHeightDp: Int = DikcizChromeConfiguration.DEFAULT_DOCK_HEIGHT_DP
        set(value) {
            if (field == value) return
            field = value
            buttons.forEach { button ->
                button.layoutParams = LayoutParams(
                    densityPixels(buttonWidthDp(value)),
                    densityPixels(value),
                )
            }
            requestLayout()
        }

    private var renderedHeightDp: Int = dockHeightDp

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER
        visibility = View.GONE
    }

    fun setEntries(newEntries: List<Entry>) {
        // Home return refreshes the dock on every start. Rebuilding
        // identical buttons (removeAllViews + new ImageButtons) made
        // the row flash and re-layout even when nothing changed, so
        // a render-identical refresh only rebinds callbacks onto the
        // retained buttons.
        if (buttons.size == newEntries.size &&
            renderedHeightDp == dockHeightDp &&
            dikcizDockRenderUnchanged(
                entries.map(::renderIdentity),
                newEntries.map(::renderIdentity),
            )
        ) {
            entries = newEntries
            buttons.zip(newEntries).forEach { (button, entry) ->
                button.setOnClickListener { entry.onSelected() }
                button.setOnLongClickListener {
                    entry.onLongPressed()
                    true
                }
            }
            visibility = if (newEntries.isEmpty()) View.GONE else View.VISIBLE
            return
        }
        entries = newEntries
        renderedHeightDp = dockHeightDp
        removeAllViews()
        buttons = newEntries.map { entry ->
            ImageButton(context).apply {
                backgroundTintList = null
                val surface = requireNotNull(context.getDrawable(R.drawable.dikciz_control_pill))
                val feedback = requireNotNull(context.getDrawable(R.drawable.dikciz_drawer_row))
                background = InsetDrawable(
                    LayerDrawable(arrayOf(surface, feedback)),
                    densityPixels(DOCK_INSET_DP),
                )
                scaleType = ImageView.ScaleType.CENTER
                setPadding(NO_SIZE, NO_SIZE, NO_SIZE, NO_SIZE)
                contentDescription = entry.label
                ViewCompat.setStateDescription(
                    this,
                    context.getString(R.string.dikciz_dock_entry_state),
                )
                entry.icon?.let { icon -> setImageDrawable(icon) }
                setOnClickListener { entry.onSelected() }
                setOnLongClickListener {
                    entry.onLongPressed()
                    true
                }
            }.also { button ->
                addView(
                    button,
                    LayoutParams(
                        densityPixels(buttonWidthDp(dockHeightDp)),
                        densityPixels(dockHeightDp),
                    ),
                )
            }
        }
        visibility = if (newEntries.isEmpty()) View.GONE else View.VISIBLE
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Overflow-safe: at the maximum dock count the preferred
        // width clips on a 360dp screen, so buttons shrink evenly
        // to the measured width instead.
        val availablePx = MeasureSpec.getSize(widthMeasureSpec) -
            paddingLeft - paddingRight
        if (availablePx > 0 && buttons.isNotEmpty()) {
            val density = resources.displayMetrics.density
            val widthDp = DikcizOverflowSizing.fitButtonWidthDp(
                availableDp = (availablePx / density).toInt(),
                count = buttons.size,
                preferredDp = buttonWidthDp(dockHeightDp),
            )
            val widthPx = densityPixels(widthDp)
            buttons.forEach { button ->
                val params = button.layoutParams as LayoutParams
                if (params.width != widthPx) {
                    params.width = widthPx
                    button.layoutParams = params
                }
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun renderIdentity(entry: Entry): DikcizDockRenderIdentity =
        DikcizDockRenderIdentity(
            key = entry.key,
            label = entry.label,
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
        private const val DOCK_INSET_DP = 4
        private const val NO_SIZE = 0
        private const val MINIMUM_BUTTON_WIDTH_DP = 48
        private const val ICON_INSET_DP = 20

        /**
         * Buttons are taller than wide so the default row
         * (64dp, 6 entries) fits a 360dp-wide screen:
         * 6 * 56dp = 336dp. Width never drops below the 48dp
         * minimum touch target.
         */
        fun buttonWidthDp(dockHeightDp: Int): Int =
            maxOf(MINIMUM_BUTTON_WIDTH_DP, dockHeightDp * 7 / 8)

        /** Icon edge for a row height: 44dp at the 64dp default. */
        fun iconSizeDp(dockHeightDp: Int): Int =
            (dockHeightDp - ICON_INSET_DP).coerceAtLeast(24)
    }
}
