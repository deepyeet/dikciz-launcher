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
import org.fossify.home.R

internal enum class DikcizLauncherControlAction(
    val semanticAction: String,
    val labelResourceID: Int,
    val iconResourceID: Int,
) {
    DikcizApps(
        "apps",
        R.string.dikciz_launcher_control_apps,
        R.drawable.dikciz_icon_route_app_drawer,
    ),
    AutomationDebugger(
        "automation-debugger",
        R.string.dikciz_launcher_control_debugger,
        R.drawable.dikciz_icon_route_settings,
    ),
    AssistantLibrary(
        "assistant-library",
        R.string.dikciz_launcher_control_library,
        R.drawable.dikciz_icon_route_settings,
    ),
    AppDrawer(
        "app-drawer",
        R.string.dikciz_launcher_control_app_drawer,
        R.drawable.dikciz_icon_route_app_drawer,
    ),
    AddToPage(
        "add-to-page",
        R.string.dikciz_launcher_control_add_to_page,
        R.drawable.dikciz_icon_route_add,
    ),
    ManagePage(
        "manage-page",
        R.string.dikciz_launcher_control_manage_page,
        R.drawable.dikciz_icon_route_page,
    ),
    // Page creation also lives here, not only on the indicator rails: a rail
    // collapses when its axis has fewer than two pages, so the long-press
    // target is gone exactly when a second page is most likely to be wanted.
    AddPageRight(
        "add-page-right",
        R.string.dikciz_launcher_control_add_page_right,
        R.drawable.dikciz_icon_route_add,
    ),
    AddPageBelow(
        "add-page-below",
        R.string.dikciz_launcher_control_add_page_below,
        R.drawable.dikciz_icon_route_add,
    ),
    DikcizSettings(
        "dikciz-settings",
        R.string.dikciz_launcher_control_settings,
        R.drawable.dikciz_icon_route_settings,
    ),
    ;
}

/**
 * The bottom chrome row: an ordered list of mini-shortcuts (built-in
 * launcher actions or apps) from `launcher.chrome.chromeShortcuts`. The
 * activity resolves labels, icons and callbacks; this view only renders.
 *
 * Each button is an [ImageButton] with scaleType CENTER over an exact-size
 * rasterized glyph. The previous Button with a compound drawable and empty
 * text laid the glyph out as icon-plus-empty-text, which sat left of centre
 * in the pill; CENTER over a bitmap whose intrinsic size is the glyph size
 * centres it exactly, including the 108dp-intrinsic brand mark.
 */
internal class DikcizLauncherControlView @JvmOverloads constructor(
    context: Context,
    attributes: AttributeSet? = null,
    defaultStyleAttribute: Int = 0,
) : LinearLayout(context, attributes, defaultStyleAttribute) {
    internal data class Entry(
        val label: String,
        val icon: Drawable?,
        val semanticID: String,
        val onSelected: () -> Unit,
    )

    private var entries: List<Entry> = emptyList()
    private var areControlsVisible = true

    /** Buttons parallel to the last [setEntries] call, for semantic registration. */
    var buttons: List<ImageButton> = emptyList()
        private set

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun setEntries(newEntries: List<Entry>) {
        entries = newEntries
        removeAllViews()
        buttons = newEntries.map { entry ->
            createPillButton(entry).also { button ->
                addView(button, pillLayoutParameters())
            }
        }
        updateVisibility()
    }

    fun setControlsVisible(areControlsVisible: Boolean) {
        this.areControlsVisible = areControlsVisible
        updateVisibility()
    }

    private fun updateVisibility() {
        visibility = if (areControlsVisible && entries.isNotEmpty()) {
            View.VISIBLE
        } else {
            View.GONE
        }
    }

    private fun createPillButton(entry: Entry): ImageButton {
        return ImageButton(context).apply {
            backgroundTintList = null
            val surface = requireNotNull(context.getDrawable(R.drawable.dikciz_control_pill))
            val feedback = requireNotNull(context.getDrawable(R.drawable.dikciz_drawer_row))
            background = InsetDrawable(
                LayerDrawable(arrayOf(surface, feedback)),
                densityPixels(CONTROL_INSET_DP),
            )
            scaleType = ImageView.ScaleType.CENTER
            setPadding(NO_SIZE, NO_SIZE, NO_SIZE, NO_SIZE)
            contentDescription = entry.label
            entry.icon?.let { icon -> setImageDrawable(icon) }
            setOnClickListener { entry.onSelected() }
        }
    }

    private fun pillLayoutParameters(): LayoutParams {
        val size = densityPixels(CONTROL_SIZE_DP)
        return LayoutParams(size, size)
    }

    private fun densityPixels(valueDP: Int): Int {
        return (valueDP * resources.displayMetrics.density).toInt()
    }

    internal companion object {
        const val CONTROL_SIZE_DP = 48
        private const val CONTROL_INSET_DP = 8
        private const val NO_SIZE = 0
    }
}

/**
 * Rasterizes a chrome glyph resource to an exact-size bitmap drawable so an
 * ImageButton with scaleType CENTER centres it. A multi-colour mark such as
 * the brand mark passes no tint, because a tint would flatten it.
 */
internal fun chromeGlyphDrawable(
    context: Context,
    iconResourceID: Int,
    sizePixels: Int,
    tintColorResourceID: Int = 0,
): Drawable? {
    val drawable = context.getDrawable(iconResourceID) ?: return null
    val tint = if (tintColorResourceID != 0) context.getColor(tintColorResourceID) else null
    return BitmapDrawable(
        context.resources,
        rasterizeDrawable(drawable, sizePixels, tint),
    )
}
