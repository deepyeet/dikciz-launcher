package org.fossify.home.dikciz

import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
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

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER
        visibility = View.GONE
    }

    fun setEntries(newEntries: List<Entry>) {
        entries = newEntries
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
                entry.icon?.let { icon -> setImageDrawable(icon) }
                setOnClickListener { entry.onSelected() }
                setOnLongClickListener {
                    entry.onLongPressed()
                    true
                }
            }.also { button ->
                addView(
                    button,
                    LayoutParams(densityPixels(DOCK_BUTTON_SIZE_DP), densityPixels(DOCK_BUTTON_SIZE_DP)),
                )
            }
        }
        visibility = if (newEntries.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun densityPixels(valueDP: Int): Int {
        return (valueDP * resources.displayMetrics.density).toInt()
    }

    internal companion object {
        const val DOCK_BUTTON_SIZE_DP = 48
        const val DOCK_ICON_SIZE_DP = 32
        private const val DOCK_INSET_DP = 4
        private const val NO_SIZE = 0
    }
}
