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
import android.widget.TextView
import android.text.TextUtils
import android.util.TypedValue
import androidx.core.view.ViewCompat
import org.fossify.home.R

internal enum class DikcizLauncherControlAction(
    val semanticAction: String,
    val labelResourceID: Int,
    val iconResourceID: Int,
) {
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
        /**
         * Toggle state for quick-toggle tiles: true = on (full
         * opacity, state description), false = off (dimmed),
         * null = not a toggle or state unknown.
         */
        val toggleOn: Boolean? = null,
        /**
         * Visible text under the icon. Toggle tiles always carry
         * one (0.65.0: abstract toggles are unreadable as glyphs
         * alone); other entries follow chrome dockShowLabels.
         * Null hides the label. [label] stays the full
         * content description regardless.
         */
        val displayLabel: String? = null,
        val onLongPressed: (() -> Unit)? = null,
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
        // One labeled slot makes every cell icon+label tall, so
        // icons stay on one baseline and the row height is the
        // tallest cell instead of clipping/centering per slot.
        val reserveLabelSpace = newEntries.any { it.displayLabel != null }
        buttons = newEntries.map { entry ->
            val button = createPillButton(entry)
            addView(
                createCell(entry, button, reserveLabelSpace),
                cellLayoutParameters(),
            )
            button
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
            ViewCompat.setStateDescription(
                this,
                when (entry.toggleOn) {
                    true -> "On"
                    false -> "Off"
                    null -> context.getString(R.string.dikciz_chrome_entry_state)
                },
            )
            alpha = if (entry.toggleOn == false) TOGGLE_OFF_ALPHA else 1f
            entry.icon?.let { icon -> setImageDrawable(icon) }
            setOnClickListener { entry.onSelected() }
            entry.onLongPressed?.let { longPress ->
                isLongClickable = true
                setOnLongClickListener {
                    longPress()
                    true
                }
            }
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Overflow-safe: eight shortcuts at 48dp exceed a 360dp
        // row (the page indicator shares it), so pills shrink
        // evenly to the measured width instead of clipping.
        val availablePx = MeasureSpec.getSize(widthMeasureSpec) -
            paddingLeft - paddingRight
        if (availablePx > 0 && buttons.isNotEmpty() &&
            MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED
        ) {
            val density = resources.displayMetrics.density
            val sizeDp = DikcizOverflowSizing.fitButtonWidthDpWithReserve(
                availableDp = (availablePx / density).toInt(),
                count = buttons.size,
                preferredDp = CONTROL_SIZE_DP,
                reserveDp = INDICATOR_RESERVE_DP,
                minimumDp = MINIMUM_CONTROL_SIZE_DP,
            )
            val sizePx = densityPixels(sizeDp)
            for (index in 0 until childCount) {
                val cell = getChildAt(index)
                val cellParams = cell.layoutParams as LayoutParams
                if (cellParams.width != sizePx) {
                    cellParams.width = sizePx
                    cell.layoutParams = cellParams
                }
            }
            buttons.forEach { button ->
                val params = button.layoutParams as LayoutParams
                if (params.width != sizePx || params.height != sizePx) {
                    params.width = sizePx
                    params.height = sizePx
                    button.layoutParams = params
                }
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun pillLayoutParameters(): LayoutParams {
        val size = densityPixels(CONTROL_SIZE_DP)
        return LayoutParams(size, size)
    }

    private fun cellLayoutParameters(): LayoutParams {
        val size = densityPixels(CONTROL_SIZE_DP)
        return LayoutParams(size, LayoutParams.WRAP_CONTENT)
    }

    /** Icon pill plus optional label underneath, one dock slot. */
    private fun createCell(
        entry: Entry,
        button: ImageButton,
        reserveLabelSpace: Boolean,
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(button, pillLayoutParameters())
            val text = entry.displayLabel
            if (text != null || reserveLabelSpace) {
                addView(
                    TextView(context).apply {
                        // Unlabeled slot in a labeled row: an
                        // invisible same-size line keeps the cell
                        // (and icon baseline) the same height.
                        this.text = text ?: " "
                        visibility = if (text == null) {
                            View.INVISIBLE
                        } else {
                            View.VISIBLE
                        }
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, LABEL_TEXT_SP)
                        setTextColor(context.getColor(R.color.dikciz_foreground))
                        gravity = Gravity.CENTER
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        alpha = if (entry.toggleOn == false) TOGGLE_OFF_ALPHA else 1f
                        // The button carries the full description;
                        // the visible label is not a second target.
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    },
                    LayoutParams(
                        LayoutParams.MATCH_PARENT,
                        LayoutParams.WRAP_CONTENT,
                    ),
                )
            }
        }
    }

    private fun densityPixels(valueDP: Int): Int {
        return (valueDP * resources.displayMetrics.density).toInt()
    }

    internal companion object {
        const val CONTROL_SIZE_DP = 48
        private const val INDICATOR_RESERVE_DP = 48
        private const val MINIMUM_CONTROL_SIZE_DP = 36
        private const val CONTROL_INSET_DP = 8
        private const val NO_SIZE = 0
        private const val TOGGLE_OFF_ALPHA = 0.45f
        private const val LABEL_TEXT_SP = 10f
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
