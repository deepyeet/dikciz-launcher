package org.fossify.home.dikciz

import android.content.Context
import android.graphics.drawable.Drawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.EditText
import android.text.TextUtils
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.fossify.home.R
import kotlin.math.abs

/**
 * Native categories widget (0.78.0): the second-page app
 * catalogue rendered from first-class category config, never
 * from manually placed tiles. Top-frecency row first, then
 * one section per category (members frecency-ordered by the
 * host), then Ungrouped. Tiles are the native group/icon
 * interface ([DikcizAppShortcutTileView]); long-press arms a
 * drag and dropping on another section edits the underlying
 * category membership through [onMove] (host persists config,
 * so MCP list output reflects the move). Long-press without
 * moving opens the host menu (accessible alternative).
 */
internal data class DikcizCategoryTileEntry(
    val label: String,
    val component: String,
    val packageName: String,
    val icon: Drawable?,
    /** Category this tile was rendered from; null = top row. */
    val sourceCategoryId: String?,
    /** True when rendered in the Ungrouped section. */
    val ungrouped: Boolean = false,
)

internal data class DikcizCategorySection(
    /** Category id; null for the top row and Ungrouped. */
    val categoryId: String?,
    val title: String,
    val entries: List<DikcizCategoryTileEntry>,
    val isTopRow: Boolean = false,
    val isUngrouped: Boolean = false,
)

internal class DikcizCategoriesWidgetView(context: Context) :
    FrameLayout(context) {

    var onLaunch: (DikcizCategoryTileEntry) -> Unit = {}
    var onTileMenu: (DikcizCategoryTileEntry) -> Unit = {}
    /**
     * Drag drop: move [entry] from [fromCategoryId] (null =
     * top row or Ungrouped, distinguished by
     * [DikcizCategoryTileEntry.ungrouped]) to [toCategoryId]
     * (null = Ungrouped section).
     */
    var onMove: (
        entry: DikcizCategoryTileEntry,
        toCategoryId: String?,
    ) -> Unit = { _, _ -> }
    var onWidgetLongPressed: () -> Unit = {}
    /** Fired after a re-render so the host can register tiles. */
    var onRendered: () -> Unit = {}

    /** Drag/menu edits allowed (unlocked, not safe mode). */
    var editingEnabled: Boolean = true

    private val density = resources.displayMetrics.density
    private fun dp(value: Int): Int = (value * density).toInt()

    private val searchField: EditText
    private val scrollView: ScrollView
    private val content: LinearLayout

    private var sections: List<DikcizCategorySection> = emptyList()
    private var columns: Int = DEFAULT_COLUMNS
    private var iconSizeDp: Int = DEFAULT_ICON_DP
    private var showLabels: Boolean = true
    private var showSearch: Boolean = true
    private var query: String = ""

    /** Tile views of the current render, in render order. */
    val tileViews = mutableListOf<Pair<DikcizCategoryTileEntry, View>>()

    private data class SectionHolder(
        val section: DikcizCategorySection,
        val container: LinearLayout,
    )

    private val sectionHolders = mutableListOf<SectionHolder>()

    init {
        // Panel surface like the Frequent widget: bare
        // white text over wallpaper was unreadable and
        // gave no cue where the widget/scroll area ends.
        setBackgroundResource(R.drawable.dikciz_panel_background)
        searchField = EditText(context).apply {
            hint = context.getString(R.string.dikciz_categories_search_hint)
            contentDescription =
                context.getString(R.string.dikciz_categories_search_hint)
            setSingleLine(true)
            setBackgroundResource(R.drawable.dikciz_search_field)
            setTextColor(context.getColor(R.color.dikciz_foreground))
            setHintTextColor(
                context.getColor(R.color.dikciz_muted_foreground),
            )
            textSize = 15f
            setPadding(dp(14), dp(8), dp(14), dp(8))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int,
                ) = Unit

                override fun onTextChanged(
                    s: CharSequence?,
                    start: Int,
                    before: Int,
                    count: Int,
                ) {
                    val next = s?.toString()?.trim()?.lowercase() ?: ""
                    if (next != query) {
                        query = next
                        render()
                    }
                }

                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(14))
        }
        scrollView = ScrollView(context).apply {
            isFillViewport = true
            // Internal scroll wins over page paging while
            // the content can actually move in the drag
            // direction; at the edge the gesture falls
            // through to the page swipe. Without this the
            // launcher's paging detector steals vertical
            // drags and the catalogue never scrolls.
            var downY = 0f
            setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> downY = event.y
                    MotionEvent.ACTION_MOVE -> {
                        val dy = event.y - downY
                        val canScroll = when {
                            dy > 0 -> canScrollVertically(-1)
                            dy < 0 -> canScrollVertically(1)
                            else -> false
                        }
                        parent?.requestDisallowInterceptTouchEvent(
                            canScroll,
                        )
                    }
                    MotionEvent.ACTION_UP,
                    MotionEvent.ACTION_CANCEL ->
                        parent?.requestDisallowInterceptTouchEvent(
                            false,
                        )
                }
                false
            }
            addView(
                content,
                LayoutParams(
                    LayoutParams.MATCH_PARENT,
                    LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(
                searchField,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    setMargins(dp(10), dp(10), dp(10), dp(2))
                },
            )
            addView(
                scrollView,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f,
                ),
            )
        }
        addView(
            column,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
        setOnLongClickListener {
            onWidgetLongPressed()
            true
        }
    }

    fun setSections(
        sections: List<DikcizCategorySection>,
        columns: Int?,
        iconSizeDp: Int?,
        showLabels: Boolean,
        showSearch: Boolean,
    ) {
        this.sections = sections
        this.columns = (columns ?: DEFAULT_COLUMNS)
            .coerceIn(2, DikcizWidgetOptionsCodec.MAXIMUM_COLUMNS)
        this.iconSizeDp = iconSizeDp ?: DEFAULT_ICON_DP
        this.showLabels = showLabels
        this.showSearch = showSearch
        render()
    }

    /** Effective column count (host top-row sizing). */
    fun effectiveColumns(): Int = columns

    private fun matches(entry: DikcizCategoryTileEntry): Boolean {
        if (query.isEmpty()) return true
        return entry.label.lowercase().contains(query) ||
            entry.packageName.lowercase().contains(query)
    }

    private fun render() {
        searchField.visibility = if (showSearch) VISIBLE else GONE
        content.removeAllViews()
        tileViews.clear()
        sectionHolders.clear()
        var anyVisible = false
        for (section in sections) {
            val visible = section.entries.filter(::matches)
            if (query.isNotEmpty() && visible.isEmpty()) continue
            anyVisible = true
            val container = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(4), dp(8), dp(4), dp(6))
            }
            container.addView(sectionHeader(section, visible.size))
            if (visible.isEmpty()) {
                container.addView(mutedText(
                    context.getString(R.string.dikciz_categories_empty),
                ))
            } else {
                var index = 0
                while (index < visible.size) {
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                    }
                    for (slot in 0 until columns) {
                        val entry = visible.getOrNull(index + slot)
                        if (entry == null) {
                            row.addView(
                                View(context),
                                LinearLayout.LayoutParams(0, 1, 1f),
                            )
                        } else {
                            row.addView(
                                tileView(entry),
                                LinearLayout.LayoutParams(0,
                                    LinearLayout.LayoutParams.WRAP_CONTENT,
                                    1f),
                            )
                        }
                    }
                    container.addView(
                        row,
                        LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                        ),
                    )
                    index += columns
                }
            }
            content.addView(
                container,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
            sectionHolders += SectionHolder(section, container)
        }
        if (!anyVisible) {
            content.addView(mutedText(
                context.getString(
                    if (query.isEmpty()) {
                        R.string.dikciz_categories_no_apps
                    } else {
                        R.string.dikciz_categories_no_matches
                    },
                ),
            ))
        }
        onRendered()
    }

    private fun sectionHeader(
        section: DikcizCategorySection,
        visibleCount: Int,
    ): TextView = TextView(context).apply {
        text = if (section.isTopRow) {
            section.title
        } else {
            "${section.title}  $visibleCount"
        }
        textSize = 15f
        setTextColor(context.getColor(R.color.dikciz_foreground))
        setPadding(dp(6), dp(2), dp(6), dp(4))
        contentDescription = text
    }

    private fun mutedText(value: String): TextView = TextView(context).apply {
        text = value
        textSize = 13f
        gravity = Gravity.CENTER
        setTextColor(context.getColor(R.color.dikciz_muted_foreground))
        setPadding(dp(6), dp(10), dp(6), dp(10))
    }

    private fun tileView(entry: DikcizCategoryTileEntry): View {
        val tile = DikcizAppShortcutTileView(
            context,
            dp(ICON_LABEL_GAP_DP),
            dp(iconSizeDp),
        ).apply {
            foreground = context.getDrawable(R.drawable.dikciz_drawer_row)
            contentDescription = entry.label
            isClickable = true
            isFocusable = true
            setPadding(dp(4), dp(6), dp(4), dp(6))
            addView(ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setImageDrawable(entry.icon)
            })
            addView(TextView(context).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                visibility = if (showLabels) VISIBLE else GONE
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                text = entry.label
                textSize = 12f
                setTextColor(context.getColor(R.color.dikciz_foreground))
            })
        }
        tileViews += entry to tile
        attachTileTouch(tile, entry)
        return tile
    }

    /**
     * Tap launches; long-press arms drag (or opens the menu
     * when released without moving). While dragging, the tile
     * follows the finger, the section under the finger is
     * highlighted, edges auto-scroll, and the drop reports
     * the target section to the host.
     */
    private fun attachTileTouch(
        tile: View,
        entry: DikcizCategoryTileEntry,
    ) {
        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var armed = false
        var dragging = false
        var highlighted: SectionHolder? = null

        fun clearHighlight() {
            highlighted?.container?.background = null
            highlighted = null
        }

        fun holderAt(rawY: Float): SectionHolder? {
            val location = IntArray(2)
            for (holder in sectionHolders) {
                holder.container.getLocationOnScreen(location)
                val top = location[1]
                val bottom = top + holder.container.height
                if (rawY >= top && rawY <= bottom) return holder
            }
            return null
        }

        tile.setOnLongClickListener {
            if (!editingEnabled) {
                onWidgetLongPressed()
                return@setOnLongClickListener true
            }
            armed = true
            tile.alpha = 0.85f
            tile.performHapticFeedback(
                android.view.HapticFeedbackConstants.LONG_PRESS,
            )
            true
        }
        tile.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    armed = false
                    dragging = false
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (armed && !dragging &&
                        (abs(event.rawX - downX) > touchSlop ||
                            abs(event.rawY - downY) > touchSlop)
                    ) {
                        dragging = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                        view.bringToFront()
                    }
                    if (dragging) {
                        view.translationX = event.rawX - downX
                        view.translationY = event.rawY - downY
                        val holder = holderAt(event.rawY)
                        if (holder !== highlighted) {
                            clearHighlight()
                            highlighted = holder
                            holder?.container?.setBackgroundResource(
                                R.drawable.dikciz_panel_background,
                            )
                        }
                        val location = IntArray(2)
                        scrollView.getLocationOnScreen(location)
                        val edge = dp(56)
                        when {
                            event.rawY < location[1] + edge ->
                                scrollView.smoothScrollBy(0, -dp(24))
                            event.rawY >
                                location[1] + scrollView.height - edge ->
                                scrollView.smoothScrollBy(0, dp(24))
                        }
                        true
                    } else {
                        false
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val wasDragging = dragging
                    val wasArmed = armed
                    val target = if (wasDragging) {
                        holderAt(event.rawY)
                    } else {
                        null
                    }
                    view.translationX = 0f
                    view.translationY = 0f
                    view.alpha = 1f
                    clearHighlight()
                    armed = false
                    dragging = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    when {
                        wasDragging && target != null &&
                            !target.section.isTopRow -> {
                            onMove(
                                entry,
                                if (target.section.isUngrouped) {
                                    null
                                } else {
                                    target.section.categoryId
                                },
                            )
                            true
                        }
                        wasDragging -> true
                        wasArmed -> {
                            onTileMenu(entry)
                            true
                        }
                        event.actionMasked == MotionEvent.ACTION_UP -> {
                            onLaunch(entry)
                            true
                        }
                        else -> false
                    }
                }
                else -> false
            }
        }
    }

    companion object {
        const val DEFAULT_COLUMNS = 4
        const val DEFAULT_ICON_DP = 48
        const val ICON_LABEL_GAP_DP = 4
    }
}
