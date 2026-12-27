package org.fossify.home.dikciz

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.text.TextUtils
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import kotlin.math.roundToInt
import org.fossify.home.R
import org.fossify.home.dikciz.home.ShortcutRowLayout
import org.fossify.home.dikciz.ui.UiIcon
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.uiControlPillDrawable
import org.fossify.home.dikciz.ui.uiRowFeedbackDrawable
import org.fossify.home.dikciz.ui.uiSurfaceDrawable
import org.fossify.home.dikciz.ui.uiWallpaperShadow

internal enum class DikcizLauncherControlAction(
    val semanticAction: String,
    val labelResourceID: Int,
    val iconResourceID: Int,
) {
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
 * PL-5.6 bottom chrome shortcut row:
 * - 48dp touch targets (never shrunk below 48dp).
 * - 24dp kit icons.
 * - Optional name below, max 2 lines, kit type role.
 * - A plain action is the taskbar material. A toggle is filled when on and outlined
 *   when off, plus TalkBack state ("On" / "Off").
 * - Overflow: when entries exceed available 48dp slots, the last slot becomes "More"
 *   and opens the overflow sheet via [onOverflowClicked].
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
        val toggleOn: Boolean? = null,
        val displayLabel: String? = null,
        val onLongPressed: ((View) -> Unit)? = null,
        /** The app this shortcut opens, for its notification dot. */
        val dotApps: List<DikcizDotApp> = emptyList(),
        val onSelected: () -> Unit,
    )

    private var entries: List<Entry> = emptyList()
    private var areControlsVisible = true
    private var lastRenderedWidthDp: Int = -1

    /** Called when the overflow "More" button is tapped with the hidden entries. */
    var onOverflowClicked: ((List<Entry>, View) -> Unit)? = null

    /** Direct buttons currently rendered, parallel to [visibleEntries]. */
    var buttons: List<ImageButton> = emptyList()
        private set

    var visibleEntries: List<Entry> = emptyList()
        private set

    var overflowEntries: List<Entry> = emptyList()
        private set

    init {
        orientation = HORIZONTAL
        // A5: icons stay level under labels of any height.
        gravity = Gravity.TOP
        isBaselineAligned = false
    }

    fun setEntries(newEntries: List<Entry>) {
        entries = newEntries
        lastRenderedWidthDp = -1
        renderForWidth(currentAvailableWidthDp())
    }

    fun setControlsVisible(areControlsVisible: Boolean) {
        this.areControlsVisible = areControlsVisible
        updateVisibility()
    }

    private fun currentAvailableWidthDp(): Int {
        val density = resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
        val availablePx = if (width > 0) {
            width - paddingLeft - paddingRight
        } else {
            // Before first layout pass, show all entries until real width is known.
            Int.MAX_VALUE
        }
        return if (availablePx == Int.MAX_VALUE) {
            Int.MAX_VALUE
        } else {
            (availablePx / density).toInt()
        }
    }

    private fun renderForWidth(availableWidthDp: Int) {
        removeAllViews()
        val partition = if (availableWidthDp == Int.MAX_VALUE) {
            ShortcutRowLayout.Partition(entries, emptyList())
        } else {
            ShortcutRowLayout.partition(entries, availableWidthDp)
        }
        visibleEntries = partition.visible
        overflowEntries = partition.overflow
        val reserveLabelSpace = entries.any { it.displayLabel != null }

        val builtButtons = mutableListOf<ImageButton>()
        partition.visible.forEach { entry ->
            val button = createPillButton(entry)
            if (entry.dotApps.isNotEmpty()) DikcizDots.bind(button, entry.dotApps, button)
            addView(
                createCell(entry, button, reserveLabelSpace),
                cellLayoutParameters(),
            )
            builtButtons.add(button)
        }
        if (partition.hasMore) {
            val moreLabel = context.getString(R.string.dikciz_shortcut_more)
            val moreEntry = Entry(
                label = context.getString(R.string.dikciz_shortcut_more_description),
                icon = chromeGlyphDrawable(
                    context,
                    UiIcon.MoreHoriz.drawableRes,
                    densityPixels(ShortcutRowLayout.ICON_DP),
                    UiTheme.current.onSurface,
                ),
                semanticID = "launcher:chrome:more",
                displayLabel = if (reserveLabelSpace) moreLabel else null,
                onSelected = {},
            )
            val moreButton = createPillButton(moreEntry).apply {
                setOnClickListener {
                    onOverflowClicked?.invoke(partition.overflow, this)
                }
            }
            addView(
                createCell(moreEntry, moreButton, reserveLabelSpace),
                cellLayoutParameters(),
            )
            builtButtons.add(moreButton)
        }
        buttons = builtButtons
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
        val palette = UiTheme.current
        return ImageButton(context).apply {
            backgroundTintList = null
            val surface = when (entry.toggleOn) {
                true -> uiSurfaceDrawable(
                    fill = palette.accentContainer,
                    cornerDp = UiSize.CORNER_DIALOG_DP,
                )
                false -> uiSurfaceDrawable(
                    fill = palette.surface,
                    cornerDp = UiSize.CORNER_DIALOG_DP,
                    stroke = palette.outline,
                )
                null -> uiControlPillDrawable()
            }
            val feedback = uiRowFeedbackDrawable()
            background = InsetDrawable(
                LayerDrawable(arrayOf(surface, feedback)),
                densityPixels(CONTROL_INSET_DP),
            )
            scaleType = ImageView.ScaleType.CENTER
            setPadding(NO_SIZE, NO_SIZE, NO_SIZE, NO_SIZE)
            minimumWidth = densityPixels(CONTROL_SIZE_DP)
            minimumHeight = densityPixels(CONTROL_SIZE_DP)
            contentDescription = entry.label
            ViewCompat.setStateDescription(
                this,
                when (entry.toggleOn) {
                    true -> context.getString(R.string.dikciz_toggle_state_on)
                    false -> context.getString(R.string.dikciz_toggle_state_off)
                    null -> context.getString(R.string.dikciz_chrome_entry_state)
                },
            )
            alpha = 1f
            entry.icon?.let { icon -> setImageDrawable(icon) }
            if (entry.toggleOn == true) {
                imageTintList = ColorStateList.valueOf(palette.onAccentContainer)
            }
            setOnClickListener { view -> DikcizOpeningOrigin.from(view) { entry.onSelected() } }
            entry.onLongPressed?.let { longPress ->
                isLongClickable = true
                setOnLongClickListener {
                    longPress(this)
                    true
                }
                DikcizAccessibilityActions.installHoldAction(
                    this,
                    context.getString(R.string.dikciz_a11y_more_options),
                )
            }
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val mode = MeasureSpec.getMode(widthMeasureSpec)
        val availablePx = MeasureSpec.getSize(widthMeasureSpec) -
            paddingLeft - paddingRight
        if (availablePx > 0 && entries.isNotEmpty() && mode != MeasureSpec.UNSPECIFIED) {
            val density = resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
            val availableDp = (availablePx / density).toInt()
            if (availableDp != lastRenderedWidthDp) {
                lastRenderedWidthDp = availableDp
                renderForWidth(availableDp)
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

    /** Icon pill plus optional label underneath (max 2 lines, kit type role). */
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
                        this.text = text ?: " "
                        visibility = if (text == null) {
                            View.INVISIBLE
                        } else {
                            View.VISIBLE
                        }
                        // A1: no card behind the name.
                        applyUiType(UiTypeRole.Reason, color = UiTheme.current.onWallpaper)
                        uiWallpaperShadow()
                        gravity = Gravity.CENTER
                        maxLines = MAX_LABEL_LINES
                        ellipsize = TextUtils.TruncateAt.END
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

    private fun densityPixels(valueDP: Int): Int =
        (valueDP * resources.displayMetrics.density).roundToInt()

    internal companion object {
        const val CONTROL_SIZE_DP = ShortcutRowLayout.TOUCH_TARGET_DP
        private const val CONTROL_INSET_DP = 6
        private const val NO_SIZE = 0
        private const val MAX_LABEL_LINES = 2
    }
}

/**
 * The name printed under an action. A shortcut cell is 48dp wide, so
 * the app list prints a short name; TalkBack keeps the full one.
 */
internal fun chromeNameResource(action: DikcizChromeAction, spokenResource: Int): Int =
    if (action == DikcizChromeAction.AppDrawer) {
        R.string.dikciz_chrome_apps_name
    } else {
        spokenResource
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
    tintColor: Int? = null,
): Drawable? {
    val drawable = context.getDrawable(iconResourceID) ?: return null
    val tint = tintColor
    return BitmapDrawable(
        context.resources,
        rasterizeDrawable(drawable, sizePixels, tint),
    )
}
