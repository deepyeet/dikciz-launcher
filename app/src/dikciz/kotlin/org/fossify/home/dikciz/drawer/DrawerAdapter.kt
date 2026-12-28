package org.fossify.home.dikciz.drawer

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.recyclerview.widget.RecyclerView
import java.util.Locale
import org.fossify.home.R
import org.fossify.home.dikciz.DikcizAccessibilityActions
import org.fossify.home.dikciz.DikcizDots
import org.fossify.home.dikciz.dotApp
import org.fossify.home.dikciz.DikcizLaunchableApp
import org.fossify.home.dikciz.DikcizOpeningOrigin
import org.fossify.home.dikciz.DikcizSearchResult
import org.fossify.home.dikciz.DikcizSuggestionStripView
import org.fossify.home.dikciz.LauncherDesignTokens
import org.fossify.home.dikciz.LauncherSurface
import org.fossify.home.dikciz.ui.UiIcon
import org.fossify.home.dikciz.ui.UiLabel
import org.fossify.home.dikciz.ui.UiRow
import org.fossify.home.dikciz.ui.UiRowTrailing
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiState
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.uiDp
import org.fossify.home.dikciz.ui.uiIconButtonDrawable
import org.fossify.home.dikciz.ui.uiRowFeedbackDrawable
import org.fossify.home.dikciz.ui.uiSectionHeading
import org.fossify.home.dikciz.ui.uiSurfaceDrawable

internal data class DrawerAdapterCallbacks(
    val iconProvider: (DikcizLaunchableApp, Int) -> Drawable?,
    val onAppClick: (DikcizLaunchableApp) -> Unit,
    val onAppLongClick: (DikcizLaunchableApp, View) -> Unit,
    val onAppBound: (DikcizLaunchableApp, View, View?) -> Unit,
    val onShowAllClick: () -> Unit,
    val onProviderClick: (DikcizSearchResult) -> Unit,
    val onProviderLongClick: (DikcizSearchResult, View) -> Unit,
    val onClearSearchClick: () -> Unit,
    val onWorkPauseClick: () -> Unit = {},
    val onSectionToggle: (String) -> Unit = {},
    val onSectionLongClick: (String, View) -> Unit = { _, _ -> },
    val onSectionBound: (String, View) -> Unit = { _, _ -> },
    val onSuggestCategoriesClick: () -> Unit = {},
    /** DW-10 Category Items card tap / hold / bound. */
    val onCategoryCardClick: (String) -> Unit = {},
    val onCategoryCardLongClick: (String, View) -> Unit = { _, _ -> },
    val onCategoryCardBound: (String, View) -> Unit = { _, _ -> },
    /** DW-10 detail header back chevron. */
    val onCategoryDetailBack: () -> Unit = {},
    /** DW-3: the one suggestion strip, hosted by the first browse row. */
    val suggestionsStripProvider: () -> DikcizSuggestionStripView,
    /** The strip row bound or recycled: automation bounds follow it. */
    val onSuggestionsRowChanged: () -> Unit = {},
)

/**
 * PL-4.2/4.4/4.7 RecyclerView adapter with stable IDs and stable ViewHolders.
 *
 * Listeners are wired ONCE inside each ViewHolder's constructor reading its
 * mutable `bound` field, so scrolling or typing causes zero per-row listener
 * allocation churn (4.7). Icons are fetched through [callbacks] at exact
 * rendered pixel sizes (PL-3 pipeline, never decoded on the main thread).
 */
internal class DrawerAdapter(
    private val callbacks: DrawerAdapterCallbacks,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    var items: List<DrawerItem> = emptyList()
        private set

    var markedPosition: Int = RecyclerView.NO_POSITION
        private set

    init {
        setHasStableIds(true)
    }

    // Every keystroke replaces the whole result list and the
    // ids are stable, so a diff would only add main-thread work.
    @SuppressLint("NotifyDataSetChanged")
    fun submitItems(newItems: List<DrawerItem>, newMarked: Int = RecyclerView.NO_POSITION) {
        items = newItems
        markedPosition = newMarked
        notifyDataSetChanged()
    }

    fun setMarked(position: Int) {
        if (position == markedPosition) return
        val previous = markedPosition
        markedPosition = position
        if (previous in items.indices) notifyItemChanged(previous)
        if (position in items.indices) notifyItemChanged(position)
    }

    override fun getItemCount(): Int = items.size

    override fun getItemId(position: Int): Long = items[position].stableId

    override fun getItemViewType(position: Int): Int = when (val item = items[position]) {
        is DrawerItem.SectionHeader -> TYPE_SECTION
        is DrawerItem.CategorySectionHeader -> TYPE_CATEGORY_HEADER
        is DrawerItem.AppEntry -> if (item.grid) TYPE_GRID_APP else TYPE_LIST_APP
        is DrawerItem.ShowAllRow -> TYPE_SHOW_ALL
        is DrawerItem.ProviderEntry -> TYPE_PROVIDER
        is DrawerItem.EmptyStateRow -> TYPE_EMPTY
        is DrawerItem.SearchingRow -> TYPE_SEARCHING
        is DrawerItem.WorkPauseRow -> TYPE_WORK_PAUSE
        is DrawerItem.SuggestionsStripRow -> TYPE_SUGGESTIONS_STRIP
        is DrawerItem.SectionMoreRow -> TYPE_SECTION_MORE
        is DrawerItem.CategoryCardEntry -> TYPE_CATEGORY_CARD
        is DrawerItem.CategoryDetailHeader -> TYPE_CATEGORY_DETAIL
    }

    fun spanSize(position: Int, spanCount: Int): Int {
        val item = items.getOrNull(position) ?: return spanCount
        // Cards take one span of the card grid the view
        // sizes (2-3 across); grid apps one app span;
        // everything else is a full-width row.
        return if (
            (item is DrawerItem.AppEntry && item.grid) ||
            item is DrawerItem.CategoryCardEntry
        ) {
            1
        } else {
            spanCount
        }
    }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): RecyclerView.ViewHolder {
        val context = parent.context
        return when (viewType) {
            TYPE_SECTION -> SectionHolder(context)
            TYPE_CATEGORY_HEADER -> CategoryHeaderHolder(context)
            TYPE_GRID_APP -> GridAppHolder(context)
            TYPE_LIST_APP -> ListAppHolder(context)
            TYPE_SHOW_ALL -> ShowAllHolder(context)
            TYPE_PROVIDER -> ProviderHolder(context)
            TYPE_EMPTY -> EmptyHolder(context)
            TYPE_SEARCHING -> SearchingHolder(context)
            TYPE_WORK_PAUSE -> WorkPauseHolder(context)
            TYPE_SUGGESTIONS_STRIP -> SuggestionsStripHolder(context)
            TYPE_SECTION_MORE -> SectionMoreHolder(context)
            TYPE_CATEGORY_CARD -> CategoryCardHolder(context)
            TYPE_CATEGORY_DETAIL -> CategoryDetailHolder(context)
            else -> error("Unknown drawer viewType $viewType")
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val item = items[position]
        val marked = position == markedPosition
        when (holder) {
            is SectionHolder -> holder.bind(item as DrawerItem.SectionHeader)
            is CategoryHeaderHolder ->
                holder.bind(item as DrawerItem.CategorySectionHeader)
            is GridAppHolder -> holder.bind(item as DrawerItem.AppEntry, marked)
            is ListAppHolder -> holder.bind(item as DrawerItem.AppEntry, marked)
            is ShowAllHolder -> holder.bind(item as DrawerItem.ShowAllRow, marked)
            is ProviderHolder -> holder.bind(item as DrawerItem.ProviderEntry, marked)
            is EmptyHolder -> holder.bind(item as DrawerItem.EmptyStateRow)
            is SearchingHolder -> holder.bind()
            is WorkPauseHolder -> holder.bind(item as DrawerItem.WorkPauseRow)
            is SuggestionsStripHolder ->
                holder.bind(item as DrawerItem.SuggestionsStripRow)
            is SectionMoreHolder ->
                holder.bind(item as DrawerItem.SectionMoreRow)
            is CategoryCardHolder ->
                holder.bind(item as DrawerItem.CategoryCardEntry, marked)
            is CategoryDetailHolder ->
                holder.bind(item as DrawerItem.CategoryDetailHeader)
        }
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        if (holder is SuggestionsStripHolder) holder.detachStrip()
        super.onViewRecycled(holder)
    }

    private fun applyMarkedBackground(view: View, marked: Boolean) {
        val palette = UiTheme.current
        view.background = if (marked) {
            view.uiSurfaceDrawable(
                fill = Color.TRANSPARENT,
                cornerDp = UiSize.CORNER_CARD_DP,
                stroke = palette.accent,
                strokeDp = 2,
            )
        } else {
            view.uiRowFeedbackDrawable()
        }
    }

    private fun highlightedText(
        label: String,
        matchedIndices: Set<Int>,
    ): CharSequence {
        if (matchedIndices.isEmpty()) return label
        val palette = UiTheme.current
        val builder = SpannableStringBuilder(label)
        var start = -1
        for (i in 0..label.length) {
            val inside = i < label.length && i in matchedIndices
            if (inside && start < 0) {
                start = i
            } else if (!inside && start >= 0) {
                builder.setSpan(
                    ForegroundColorSpan(palette.accent),
                    start,
                    i,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
                builder.setSpan(
                    StyleSpan(Typeface.BOLD),
                    start,
                    i,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
                start = -1
            }
        }
        return builder
    }

    // ---- ViewHolders (stable listeners in init) ----------------------------

    private class SectionHolder(context: Context) : RecyclerView.ViewHolder(
        uiSectionHeading(context, "").apply {
            // A6: the list already has the screen margin.
            setPaddingRelative(0, paddingTop, paddingEnd, paddingBottom)
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            ViewCompat.setAccessibilityHeading(this, true)
            // A Latin letter stays at the start edge when the list is mirrored.
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        },
    ) {
        private val heading = itemView as TextView

        fun bind(item: DrawerItem.SectionHeader) {
            heading.text = item.letter
            heading.contentDescription = if (item.letter == DrawerAlphabet.SYMBOLS_SECTION) {
                heading.context.getString(R.string.dikciz_drawer_section_symbols)
            } else {
                item.letter
            }
        }
    }

    private inner class CategoryHeaderHolder(context: Context) : RecyclerView.ViewHolder(
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = uiRowFeedbackDrawable()
            isClickable = true
            isFocusable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            // DW-10 collapsed quick-look header: 52dp.
            minimumHeight = uiDp(SECTION_HEADER_MIN_DP)
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            ViewCompat.setAccessibilityHeading(this, true)
        },
    ) {
        private val root = itemView as LinearLayout
        /** DW-10: up to four 18dp mini preview icons. */
        private val previewViews: List<ImageView> = (0 until 4).map {
            ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                importantForAccessibility =
                    View.IMPORTANT_FOR_ACCESSIBILITY_NO
                visibility = View.GONE
            }
        }
        private val titleView = TextView(context).apply {
            applyUiType(UiTypeRole.Section, color = UiTheme.current.accent)
            maxLines = Int.MAX_VALUE
            ellipsize = null
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        private val countView = TextView(context).apply {
            applyUiType(UiTypeRole.Body, color = UiTheme.current.onSurfaceMuted)
            setSingleLine()
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        private val suggestView = TextView(context).apply {
            text = context.getString(
                R.string.dikciz_category_suggest,
            )
            contentDescription = context.getString(
                R.string.dikciz_category_suggest_description,
            )
            applyUiType(
                UiTypeRole.Button,
                color = UiTheme.current.onAccent,
            )
            background = uiSurfaceDrawable(
                fill = UiTheme.current.accent,
                cornerDp = UiSize.CORNER_DIALOG_DP,
            )
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            minimumHeight = uiDp(UiSize.TOUCH_TARGET_DP)
            val pad = uiDp(UiSize.spacingDp[3])
            setPadding(pad, 0, pad, 0)
            visibility = View.GONE
            setOnClickListener {
                callbacks.onSuggestCategoriesClick()
            }
        }
        private val chevronView = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            imageTintList = ColorStateList.valueOf(UiTheme.current.onSurfaceMuted)
        }
        private var bound: DrawerItem.CategorySectionHeader? = null
        private var optionsActionID: Int? = null

        init {
            // Title and count share the free width, so a long name
            // wraps beside its count instead of pushing it away.
            val words = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                importantForAccessibility =
                    View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                addView(
                    titleView,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        0f,
                    ),
                )
                addView(
                    countView,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { marginStart = uiDp(SECTION_COUNT_GAP_DP) },
                )
            }
            root.addView(
                words,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            previewViews.forEach { preview ->
                val size = root.uiDp(PREVIEW_ICON_DP)
                root.addView(
                    preview,
                    LinearLayout.LayoutParams(size, size).apply {
                        marginStart = root.uiDp(PREVIEW_ICON_GAP_DP)
                    },
                )
            }
            root.addView(
                suggestView,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { marginEnd = root.uiDp(SECTION_COUNT_GAP_DP) },
            )
            val slot = root.uiDp(UiSize.TOUCH_TARGET_DP)
            root.addView(chevronView, LinearLayout.LayoutParams(slot, slot))
            root.setOnClickListener {
                bound?.let { callbacks.onSectionToggle(it.sectionKey) }
            }
        }

        fun bind(item: DrawerItem.CategorySectionHeader) {
            bound = item
            val resources = root.resources
            suggestView.visibility =
                if (item.showSuggest) View.VISIBLE else View.GONE
            titleView.text = item.title
            countView.text = String.format(Locale.getDefault(), "%d", item.count)
            previewViews.forEachIndexed { index, preview ->
                val app = item.previewApps.getOrNull(index)
                if (app == null) {
                    preview.visibility = View.GONE
                    preview.setImageDrawable(null)
                } else {
                    preview.visibility = View.VISIBLE
                    preview.setImageDrawable(
                        callbacks.iconProvider(
                            app, root.uiDp(PREVIEW_ICON_DP),
                        ),
                    )
                }
            }
            chevronView.setImageResource(
                if (item.collapsed) {
                    UiIcon.ExpandMore.drawableRes
                } else {
                    UiIcon.ExpandLess.drawableRes
                },
            )
            root.contentDescription = item.title
            ViewCompat.setStateDescription(
                root,
                when {
                    item.peekMoreCount > 0 -> resources.getString(
                        R.string.dikciz_drawer_section_peek,
                        item.peekMoreCount,
                    )
                    item.collapsed -> resources.getQuantityString(
                        R.plurals.dikciz_drawer_section_collapsed,
                        item.count,
                        item.count,
                    )
                    else -> resources.getQuantityString(
                        R.plurals.dikciz_drawer_section_expanded,
                        item.count,
                        item.count,
                    )
                },
            )
            ViewCompat.replaceAccessibilityAction(
                root,
                AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK,
                resources.getString(
                    if (item.collapsed) {
                        R.string.dikciz_drawer_section_expand
                    } else {
                        R.string.dikciz_drawer_section_collapse
                    },
                ),
                null,
            )
            bindOptions(item)
            callbacks.onSectionBound(item.sectionKey, root)
        }

        /** Hold and the named action exist only for real categories. */
        private fun bindOptions(item: DrawerItem.CategorySectionHeader) {
            optionsActionID?.let { ViewCompat.removeAccessibilityAction(root, it) }
            optionsActionID = null
            if (item.categoryId == null) {
                root.setOnLongClickListener(null)
                root.isLongClickable = false
                return
            }
            root.setOnLongClickListener {
                callbacks.onSectionLongClick(item.sectionKey, root)
                true
            }
            optionsActionID = ViewCompat.addAccessibilityAction(
                root,
                root.resources.getString(R.string.dikciz_a11y_category_options),
            ) { host, _ -> host.performLongClick() }
        }
    }

    private inner class GridAppHolder(context: Context) : RecyclerView.ViewHolder(
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = uiRowFeedbackDrawable()
            isClickable = true
            isFocusable = true
            isLongClickable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            val padH = uiDp(GRID_PAD_H_DP)
            val padV = uiDp(GRID_PAD_V_DP)
            setPadding(padH, padV, padH, padV)
            minimumWidth = uiDp(UiSize.TOUCH_TARGET_DP)
            minimumHeight = uiDp(UiSize.TOUCH_TARGET_DP)
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        },
    ) {
        private val root = itemView as LinearLayout
        private val iconView = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        private val labelView = UiLabel(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        private val newBadgeView = TextView(context).apply {
            gravity = Gravity.CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            visibility = View.GONE
            applyUiType(UiTypeRole.Reason, color = UiTheme.current.accent)
            text = context.getString(R.string.dikciz_drawer_badge_new)
        }
        private var boundApp: DikcizLaunchableApp? = null

        init {
            val iconDp = LauncherDesignTokens.metrics(LauncherSurface.HomeTile).iconDp
            val iconPx = root.uiDp(iconDp)
            root.addView(iconView, LinearLayout.LayoutParams(iconPx, iconPx))
            root.addView(
                labelView,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = root.uiDp(GRID_LABEL_GAP_DP) },
            )
            root.addView(
                newBadgeView,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = root.uiDp(2) },
            )
            root.setOnClickListener { DikcizOpeningOrigin.from(root) { boundApp?.let(callbacks.onAppClick) } }
            root.setOnLongClickListener {
                boundApp?.let { app -> callbacks.onAppLongClick(app, root) }
                true
            }
        }

        fun bind(item: DrawerItem.AppEntry, marked: Boolean) {
            boundApp = item.app
            applyMarkedBackground(root, marked)
            val iconDp = LauncherDesignTokens.metrics(LauncherSurface.HomeTile).iconDp
            val iconPx = root.uiDp(iconDp)
            val iconLp = iconView.layoutParams
            if (iconLp.width != iconPx || iconLp.height != iconPx) {
                iconLp.width = iconPx
                iconLp.height = iconPx
                iconView.layoutParams = iconLp
            }
            iconView.setImageDrawable(callbacks.iconProvider(item.app, iconPx))
            labelView.configure(
                name = item.app.label,
                allowSecondLine = LauncherDesignTokens.labelLines >= 2,
                sizeSp = UiTypeRole.Label.sizeSp,
                color = UiTheme.current.onSurface,
                shadow = false,
            )
            newBadgeView.visibility = if (item.isNew) View.VISIBLE else View.GONE
            root.contentDescription = item.contentDescription
            DikcizDots.bind(root, listOf(item.app.targetKey().dotApp), iconView)
            callbacks.onAppBound(item.app, root, null)
        }
    }

    private inner class ListAppHolder(context: Context) : RecyclerView.ViewHolder(
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = uiRowFeedbackDrawable()
            isClickable = true
            isFocusable = true
            isLongClickable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            minimumHeight = uiDp(LIST_MIN_HEIGHT_DP)
            val padH = uiDp(LIST_PAD_H_DP)
            val padV = uiDp(LIST_PAD_V_DP)
            setPadding(padH, padV, padH, padV)
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        },
    ) {
        private val root = itemView as LinearLayout
        private val iconView = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        private val labelView = UiLabel(context).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        private val subtitleView = TextView(context).apply {
            applyUiType(UiTypeRole.Body, color = UiTheme.current.onSurfaceMuted)
            maxLines = Int.MAX_VALUE
            ellipsize = null
            visibility = View.GONE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        private val overflowButton = ImageButton(context).apply {
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setImageResource(UiIcon.MoreVert.drawableRes)
            background = uiIconButtonDrawable()
            imageTintList = ColorStateList.valueOf(UiTheme.current.onSurface)
            val pad = uiDp(ICON_BUTTON_PADDING_DP)
            setPadding(pad, pad, pad, pad)
        }
        private var boundApp: DikcizLaunchableApp? = null

        init {
            val iconPx = root.uiDp(UiSize.ICON_LIST_DP)
            root.addView(iconView, LinearLayout.LayoutParams(iconPx, iconPx))
            val textColumn = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                importantForAccessibility =
                    View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                val gap = uiDp(LIST_LABEL_GAP_DP)
                setPadding(gap, 0, gap, 0)
            }
            textColumn.addView(
                labelView,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            textColumn.addView(
                subtitleView,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = root.uiDp(2) },
            )
            root.addView(
                textColumn,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            val touchPx = root.uiDp(UiSize.TOUCH_TARGET_DP)
            root.addView(overflowButton, LinearLayout.LayoutParams(touchPx, touchPx))

            root.setOnClickListener { DikcizOpeningOrigin.from(root) { boundApp?.let(callbacks.onAppClick) } }
            root.setOnLongClickListener {
                boundApp?.let { app -> callbacks.onAppLongClick(app, root) }
                true
            }
            overflowButton.setOnClickListener {
                boundApp?.let { app -> callbacks.onAppLongClick(app, overflowButton) }
            }
        }

        fun bind(item: DrawerItem.AppEntry, marked: Boolean) {
            boundApp = item.app
            applyMarkedBackground(root, marked)
            val iconPx = root.uiDp(UiSize.ICON_LIST_DP)
            iconView.setImageDrawable(callbacks.iconProvider(item.app, iconPx))
            val displayLabel = highlightedText(item.app.label, item.matchedIndices)
            labelView.configure(
                name = displayLabel,
                allowSecondLine = true,
                sizeSp = UiTypeRole.Row.sizeSp,
                color = UiTheme.current.onSurface,
                shadow = false,
            )
            if (item.subtitle.isNullOrBlank()) {
                subtitleView.visibility = View.GONE
            } else {
                subtitleView.text = item.subtitle
                subtitleView.visibility = View.VISIBLE
            }
            root.contentDescription = item.contentDescription
            DikcizDots.bind(root, listOf(item.app.targetKey().dotApp), iconView)
            overflowButton.contentDescription = root.context.getString(
                R.string.dikciz_app_drawer_entry_actions_description,
                item.app.label,
            )
            callbacks.onAppBound(item.app, root, overflowButton)
        }
    }

    private inner class ShowAllHolder(context: Context) : RecyclerView.ViewHolder(
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = uiRowFeedbackDrawable()
            isClickable = true
            isFocusable = true
            minimumHeight = uiDp(UiSize.TOUCH_TARGET_DP)
            val padH = uiDp(LIST_PAD_H_DP)
            val padV = uiDp(LIST_PAD_V_DP)
            setPadding(padH, padV, padH, padV)
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        },
    ) {
        private val root = itemView as LinearLayout
        private val labelView = TextView(context).apply {
            applyUiType(UiTypeRole.Button, color = UiTheme.current.accent)
        }

        init {
            val icon = UiIcon.ExpandMore.imageView(
                context,
                tint = UiTheme.current.accent,
                sizeDp = UiSize.LINE_ICON_DP,
            )
            val iconSlot = root.uiDp(UiSize.ICON_LIST_DP)
            val iconMargin = (iconSlot - root.uiDp(UiSize.LINE_ICON_DP)) / 2
            root.addView(
                icon,
                LinearLayout.LayoutParams(
                    root.uiDp(UiSize.LINE_ICON_DP),
                    root.uiDp(UiSize.LINE_ICON_DP),
                ).apply {
                    marginStart = iconMargin
                    marginEnd = iconMargin
                },
            )
            root.addView(
                labelView,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = root.uiDp(LIST_LABEL_GAP_DP)
                },
            )
            root.setOnClickListener { callbacks.onShowAllClick() }
        }

        fun bind(item: DrawerItem.ShowAllRow, marked: Boolean) {
            applyMarkedBackground(root, marked)
            val text = root.context.getString(R.string.dikciz_drawer_show_all, item.totalCount)
            labelView.text = text
            root.contentDescription = text
        }
    }

    private inner class ProviderHolder(context: Context) : RecyclerView.ViewHolder(
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = uiRowFeedbackDrawable()
            isClickable = true
            isFocusable = true
            isLongClickable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            minimumHeight = uiDp(LIST_MIN_HEIGHT_DP)
            val padH = uiDp(LIST_PAD_H_DP)
            val padV = uiDp(LIST_PAD_V_DP)
            setPadding(padH, padV, padH, padV)
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        },
    ) {
        private val root = itemView as LinearLayout
        // Child 0 is the icon ImageView (UiTintTest.providerRowGlyphIsMutedSearch).
        private val iconView = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        private val titleView = TextView(context).apply {
            applyUiType(UiTypeRole.Row, color = UiTheme.current.onSurface)
            maxLines = Int.MAX_VALUE
            ellipsize = null
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        private val subtitleView = TextView(context).apply {
            applyUiType(UiTypeRole.Body, color = UiTheme.current.onSurfaceMuted)
            maxLines = Int.MAX_VALUE
            ellipsize = null
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        private var boundResult: DikcizSearchResult? = null

        init {
            val iconPx = root.uiDp(UiSize.ICON_LIST_DP)
            val pad = root.uiDp(8)
            iconView.setPadding(pad, pad, pad, pad)
            root.addView(iconView, LinearLayout.LayoutParams(iconPx, iconPx))
            val texts = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                importantForAccessibility =
                    View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                val gap = uiDp(LIST_LABEL_GAP_DP)
                setPadding(gap, 0, gap, 0)
            }
            texts.addView(titleView)
            texts.addView(
                subtitleView,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = root.uiDp(2) },
            )
            root.addView(
                texts,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            root.setOnClickListener { DikcizOpeningOrigin.from(root) { boundResult?.let(callbacks.onProviderClick) } }
            root.setOnLongClickListener {
                boundResult?.let { result -> callbacks.onProviderLongClick(result, root) }
                true
            }
            DikcizAccessibilityActions.installHoldAction(
                root,
                root.context.getString(R.string.dikciz_a11y_more_options),
            )
        }

        fun bind(item: DrawerItem.ProviderEntry, marked: Boolean) {
            val result = item.result
            boundResult = result
            applyMarkedBackground(root, marked)
            val drawable = AppCompatResources
                .getDrawable(root.context, UiIcon.Search.drawableRes)
                ?.mutate()
                ?.apply { setTint(UiTheme.current.onSurfaceMuted) }
            iconView.setImageDrawable(drawable)
            titleView.text = result.title
            if (result.subtitle.isNullOrBlank()) {
                subtitleView.visibility = View.GONE
                root.contentDescription = result.title
            } else {
                subtitleView.text = result.subtitle
                subtitleView.visibility = View.VISIBLE
                root.contentDescription = "${result.title}, ${result.subtitle}"
            }
        }
    }

    private inner class EmptyHolder(context: Context) : RecyclerView.ViewHolder(
        UiState(context).apply {
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        },
    ) {
        private val stateView = itemView as UiState

        fun bind(item: DrawerItem.EmptyStateRow) {
            val sentence = item.message ?: if (item.query.isNotEmpty()) {
                stateView.context.getString(R.string.dikciz_drawer_no_app_matches, item.query)
            } else {
                stateView.context.getString(R.string.dikciz_drawer_no_apps)
            }
            val buttonLabel = if (item.showClear) {
                stateView.context.getString(R.string.dikciz_drawer_clear_button)
            } else {
                null
            }
            stateView.configure(
                icon = UiIcon.Search,
                sentence = sentence,
                buttonLabel = buttonLabel,
                loading = false,
                onButton = if (item.showClear) callbacks.onClearSearchClick else null,
            )
        }
    }

    private class SearchingHolder(context: Context) : RecyclerView.ViewHolder(
        UiState(context).apply {
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        },
    ) {
        private val stateView = itemView as UiState
        private var configured = false

        fun bind() {
            if (configured) return
            configured = true
            stateView.configure(
                icon = null,
                sentence = stateView.context.getString(R.string.dikciz_drawer_searching),
                buttonLabel = null,
                loading = true,
            )
        }
    }

    private inner class WorkPauseHolder(context: Context) : RecyclerView.ViewHolder(
        UiRow(context).apply {
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        },
    ) {
        private val row = itemView as UiRow

        fun bind(item: DrawerItem.WorkPauseRow) {
            val ctx = row.context
            val subtitle = when {
                !item.hasHomeRole ->
                    ctx.getString(R.string.dikciz_drawer_work_pause_needs_home_role)
                item.paused -> ctx.getString(R.string.dikciz_drawer_work_paused_subtitle)
                else -> ctx.getString(R.string.dikciz_drawer_work_active_subtitle)
            }
            row.configure(
                title = ctx.getString(R.string.dikciz_drawer_work_pause),
                subtitle = subtitle,
                icon = UiIcon.Work,
                trailing = if (item.hasHomeRole) {
                    UiRowTrailing.Switch
                } else {
                    UiRowTrailing.OutsideArrow
                },
                switchChecked = item.paused,
                onClick = if (item.hasHomeRole) null else callbacks.onWorkPauseClick,
                onSwitchChanged = if (item.hasHomeRole) {
                    { _ -> callbacks.onWorkPauseClick() }
                } else {
                    null
                },
            )
        }
    }

    /**
     * DW-3: Suggested heading + the view-owned strip as one
     * full-span scrollable row. The strip is a single instance
     * (its ID, semantic IDs and drag wiring stay put); binding
     * adopts it, recycling detaches it so a scrolled-away or
     * removed row never leaves it shown or bound for automation.
     */
    private inner class SuggestionsStripHolder(context: Context) :
        RecyclerView.ViewHolder(
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            },
        ) {
        private val root = itemView as LinearLayout
        private val heading = uiSectionHeading(
            context,
            context.getString(R.string.dikciz_drawer_suggested_heading),
        ).apply { setPadding(0, 0, 0, 0) }
        private val stripSlot = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        init {
            root.addView(heading)
            root.addView(
                stripSlot,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = root.uiDp(SUGGESTED_STRIP_TOP_MARGIN_DP) },
            )
        }

        fun bind(item: DrawerItem.SuggestionsStripRow) {
            // Palette can change while the holder is pooled.
            heading.applyUiType(
                UiTypeRole.Section,
                color = UiTheme.current.accent,
            )
            heading.visibility =
                if (item.hasEntries) View.VISIBLE else View.INVISIBLE
            root.minimumHeight = item.reservedHeightPx
            val strip = callbacks.suggestionsStripProvider()
            if (strip.parent !== stripSlot) {
                (strip.parent as? ViewGroup)?.removeView(strip)
                stripSlot.addView(
                    strip,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }
            strip.visibility =
                if (item.hasEntries) View.VISIBLE else View.INVISIBLE
            callbacks.onSuggestionsRowChanged()
        }

        fun detachStrip() {
            val strip = callbacks.suggestionsStripProvider()
            if (strip.parent === stripSlot) stripSlot.removeView(strip)
            callbacks.onSuggestionsRowChanged()
        }
    }


    /** DW-10 one-row peek `+N`: expands its section. */
    private inner class SectionMoreHolder(context: Context) :
        RecyclerView.ViewHolder(
            TextView(context).apply {
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                minimumHeight = uiDp(UiSize.TOUCH_TARGET_DP)
                background = uiRowFeedbackDrawable()
                applyUiType(
                    UiTypeRole.Button,
                    color = UiTheme.current.accent,
                )
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            },
        ) {
        private val label = itemView as TextView
        private var bound: DrawerItem.SectionMoreRow? = null

        init {
            label.setOnClickListener {
                bound?.let { callbacks.onSectionToggle(it.sectionKey) }
            }
        }

        fun bind(item: DrawerItem.SectionMoreRow) {
            bound = item
            val text = label.context.getString(
                R.string.dikciz_drawer_section_more, item.moreCount,
            )
            label.text = text
            label.contentDescription = text
        }
    }

    /**
     * DW-10 Category Items card: 2x2 mini-icon preview,
     * title and count. The whole card is the touch target
     * and the TalkBack node; preview icons are decoration
     * named in its description.
     */
    private inner class CategoryCardHolder(context: Context) :
        RecyclerView.ViewHolder(
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = uiSurfaceDrawable(
                    fill = UiTheme.current.surface,
                    cornerDp = UiSize.CORNER_CARD_DP,
                    stroke = UiTheme.current.outline,
                )
                isClickable = true
                isFocusable = true
                isLongClickable = true
                importantForAccessibility =
                    View.IMPORTANT_FOR_ACCESSIBILITY_YES
                minimumHeight = uiDp(UiSize.TOUCH_TARGET_DP)
                val pad = uiDp(CARD_PAD_DP)
                setPadding(pad, pad, pad, pad)
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    val gap = uiDp(CARD_GAP_DP)
                    setMargins(gap, gap, gap, gap)
                }
            },
        ) {
        private val root = itemView as LinearLayout
        private val previewViews: List<ImageView> = (0 until 4).map {
            ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                importantForAccessibility =
                    View.IMPORTANT_FOR_ACCESSIBILITY_NO
                visibility = View.GONE
            }
        }
        private val titleView = TextView(context).apply {
            applyUiType(
                UiTypeRole.Section, color = UiTheme.current.onSurface,
            )
            maxLines = Int.MAX_VALUE
            ellipsize = null
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            importantForAccessibility =
                View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        private val countView = TextView(context).apply {
            applyUiType(
                UiTypeRole.Body,
                color = UiTheme.current.onSurfaceMuted,
            )
            importantForAccessibility =
                View.IMPORTANT_FOR_ACCESSIBILITY_NO
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        }
        private var bound: DrawerItem.CategoryCardEntry? = null
        private var optionsActionID: Int? = null

        init {
            // 2x2 preview grid at the card's start edge.
            val size = root.uiDp(CARD_PREVIEW_ICON_DP)
            val gap = root.uiDp(PREVIEW_ICON_GAP_DP)
            listOf(0, 2).forEach { first ->
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    importantForAccessibility =
                        View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                }
                listOf(first, first + 1).forEach { index ->
                    row.addView(
                        previewViews[index],
                        LinearLayout.LayoutParams(size, size).apply {
                            if (index == first + 1) marginStart = gap
                        },
                    )
                }
                root.addView(
                    row,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { if (first == 2) topMargin = gap },
                )
            }
            root.addView(
                titleView,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = root.uiDp(UiSize.spacingDp[2]) },
            )
            root.addView(countView)
            root.setOnClickListener {
                bound?.let { callbacks.onCategoryCardClick(it.sectionKey) }
            }
        }

        fun bind(item: DrawerItem.CategoryCardEntry, marked: Boolean) {
            bound = item
            if (marked) {
                applyMarkedBackground(root, true)
            } else {
                root.background = root.uiSurfaceDrawable(
                    fill = UiTheme.current.surface,
                    cornerDp = UiSize.CORNER_CARD_DP,
                    stroke = UiTheme.current.outline,
                )
            }
            previewViews.forEachIndexed { index, preview ->
                val app = item.previewApps.getOrNull(index)
                if (app == null) {
                    preview.visibility = View.INVISIBLE
                    preview.setImageDrawable(null)
                } else {
                    preview.visibility = View.VISIBLE
                    preview.setImageDrawable(
                        callbacks.iconProvider(
                            app, root.uiDp(CARD_PREVIEW_ICON_DP),
                        ),
                    )
                }
            }
            titleView.text = item.title
            countView.text = root.resources.getQuantityString(
                R.plurals.dikciz_app_drawer_count,
                item.count,
                item.count,
            )
            root.contentDescription = item.contentDescription
            optionsActionID?.let {
                ViewCompat.removeAccessibilityAction(root, it)
            }
            optionsActionID = null
            if (item.categoryId == null) {
                root.setOnLongClickListener(null)
                root.isLongClickable = false
            } else {
                root.isLongClickable = true
                root.setOnLongClickListener {
                    callbacks.onCategoryCardLongClick(item.sectionKey, root)
                    true
                }
                optionsActionID = ViewCompat.addAccessibilityAction(
                    root,
                    root.resources.getString(
                        R.string.dikciz_a11y_category_options,
                    ),
                ) { host, _ -> host.performLongClick() }
            }
            callbacks.onCategoryCardBound(item.sectionKey, root)
        }
    }

    /**
     * DW-10 Category Items detail header: back chevron,
     * title and count, Suggest pill for Ungrouped, and
     * the category overflow for real categories.
     */
    private inner class CategoryDetailHolder(context: Context) :
        RecyclerView.ViewHolder(
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = uiDp(SECTION_HEADER_MIN_DP)
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            },
        ) {
        private val root = itemView as LinearLayout
        private val backButton = ImageButton(context).apply {
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setImageResource(UiIcon.ArrowBack.drawableRes)
            background = uiIconButtonDrawable()
            imageTintList =
                ColorStateList.valueOf(UiTheme.current.onSurface)
            val pad = uiDp(ICON_BUTTON_PADDING_DP)
            setPadding(pad, pad, pad, pad)
            contentDescription = context.getString(
                R.string.dikciz_drawer_category_back,
            )
            setOnClickListener { callbacks.onCategoryDetailBack() }
        }
        private val titleView = TextView(context).apply {
            applyUiType(
                UiTypeRole.Section, color = UiTheme.current.accent,
            )
            maxLines = Int.MAX_VALUE
            ellipsize = null
        }
        private val countView = TextView(context).apply {
            applyUiType(
                UiTypeRole.Body,
                color = UiTheme.current.onSurfaceMuted,
            )
            setSingleLine()
        }
        private val suggestView = TextView(context).apply {
            text = context.getString(R.string.dikciz_category_suggest)
            contentDescription = context.getString(
                R.string.dikciz_category_suggest_description,
            )
            applyUiType(
                UiTypeRole.Button, color = UiTheme.current.onAccent,
            )
            background = uiSurfaceDrawable(
                fill = UiTheme.current.accent,
                cornerDp = UiSize.CORNER_DIALOG_DP,
            )
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            minimumHeight = uiDp(UiSize.TOUCH_TARGET_DP)
            val pad = uiDp(UiSize.spacingDp[3])
            setPadding(pad, 0, pad, 0)
            visibility = View.GONE
            setOnClickListener { callbacks.onSuggestCategoriesClick() }
        }
        private val overflowButton = ImageButton(context).apply {
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setImageResource(UiIcon.MoreVert.drawableRes)
            background = uiIconButtonDrawable()
            imageTintList =
                ColorStateList.valueOf(UiTheme.current.onSurface)
            val pad = uiDp(ICON_BUTTON_PADDING_DP)
            setPadding(pad, pad, pad, pad)
            visibility = View.GONE
        }
        private var bound: DrawerItem.CategoryDetailHeader? = null

        init {
            val touch = root.uiDp(UiSize.TOUCH_TARGET_DP)
            root.addView(
                backButton, LinearLayout.LayoutParams(touch, touch),
            )
            root.addView(
                titleView,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { marginStart = root.uiDp(SECTION_COUNT_GAP_DP) },
            )
            root.addView(
                countView,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { marginStart = root.uiDp(SECTION_COUNT_GAP_DP) },
            )
            root.addView(
                View(context),
                LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
                ),
            )
            root.addView(
                suggestView,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            root.addView(
                overflowButton, LinearLayout.LayoutParams(touch, touch),
            )
            overflowButton.setOnClickListener {
                bound?.let {
                    callbacks.onSectionLongClick(it.sectionKey, overflowButton)
                }
            }
            ViewCompat.setAccessibilityHeading(titleView, true)
        }

        fun bind(item: DrawerItem.CategoryDetailHeader) {
            bound = item
            titleView.text = item.title
            titleView.contentDescription = item.title
            countView.text = String.format(
                Locale.getDefault(), "%d", item.count,
            )
            suggestView.visibility =
                if (item.showSuggest) View.VISIBLE else View.GONE
            overflowButton.visibility =
                if (item.categoryId != null) View.VISIBLE else View.GONE
            overflowButton.contentDescription = root.context.getString(
                R.string.dikciz_drawer_category_options_for, item.title,
            )
            callbacks.onSectionBound(item.sectionKey, root)
        }
    }

    companion object {
        const val TYPE_SECTION = 0
        const val TYPE_GRID_APP = 1
        const val TYPE_LIST_APP = 2
        const val TYPE_SHOW_ALL = 3
        const val TYPE_PROVIDER = 4
        const val TYPE_EMPTY = 5
        const val TYPE_SEARCHING = 6
        const val TYPE_WORK_PAUSE = 7
        const val TYPE_CATEGORY_HEADER = 8
        const val TYPE_SUGGESTIONS_STRIP = 9
        const val TYPE_SECTION_MORE = 10
        const val TYPE_CATEGORY_CARD = 11
        const val TYPE_CATEGORY_DETAIL = 12
        /** DW-10 quick-look mini icon (plan: 18dp). */
        const val PREVIEW_ICON_DP = 18
        const val PREVIEW_ICON_GAP_DP = 4
        const val CARD_PREVIEW_ICON_DP = 28
        const val CARD_PAD_DP = 12
        const val CARD_GAP_DP = 6
        const val SECTION_HEADER_MIN_DP = 52
        private const val SUGGESTED_STRIP_TOP_MARGIN_DP = 4

        private const val SECTION_COUNT_GAP_DP = 8

        private const val GRID_PAD_H_DP = 4
        private const val GRID_PAD_V_DP = 8
        private const val GRID_LABEL_GAP_DP = 6
        private const val LIST_MIN_HEIGHT_DP = 56
        private const val LIST_PAD_H_DP = 8
        private const val LIST_PAD_V_DP = 6
        private const val LIST_LABEL_GAP_DP = 12
        private const val ICON_BUTTON_PADDING_DP = 8
    }
}
