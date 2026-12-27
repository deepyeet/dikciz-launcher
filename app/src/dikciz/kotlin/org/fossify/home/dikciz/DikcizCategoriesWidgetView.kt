package org.fossify.home.dikciz

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.abs
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiHaptic
import org.fossify.home.dikciz.ui.UiHaptics
import org.fossify.home.dikciz.ui.uiPanelBackgroundDrawable
import org.fossify.home.dikciz.ui.uiRowFeedbackDrawable
import org.fossify.home.dikciz.ui.uiSearchFieldDrawable

/**
 * Native categories widget: compact group bubbles like the
 * original appGroup tiles (circular preview of the most
 * frecent members + title), rendered from first-class
 * category config instead of manually placed tiles. Top
 * frecency row first, then one bubble per category.
 * Tapping a bubble expands its members (frecency-ordered
 * by the host) in place; long-press drags a member onto
 * another category chip, or release opens the move menu.
 * Both edit the underlying category membership through
 * [onMove], so MCP category output reflects the change.
 * Search shows flat matching apps across categories.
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
    val userSerialNumber: Long = AppTargetKey.PERSONAL_USER_SERIAL,
)

/**
 * Semantic equality of two section lists for the render
 * short-circuit in [DikcizCategoriesWidgetView.setSections]:
 * every field a tile/bubble renders from, in order. The icon
 * compares by identity — a different drawable instance
 * re-renders (it may carry a new bitmap), while the same
 * instance is by construction what the current tiles already
 * show. Data-class equality is not used because it would
 * compare drawables with equals(), which is identity for
 * most drawables but not a contract worth leaning on.
 */
internal fun dikcizCategorySectionsSemanticallyEqual(
    first: List<DikcizCategorySection>,
    second: List<DikcizCategorySection>,
): Boolean {
    if (first === second) return true
    if (first.size != second.size) return false
    return first.indices.all { index ->
        val a = first[index]
        val b = second[index]
        a.categoryId == b.categoryId &&
            a.title == b.title &&
            a.isTopRow == b.isTopRow &&
            a.isUngrouped == b.isUngrouped &&
            a.entries.size == b.entries.size &&
            a.entries.indices.all { entryIndex ->
                val x = a.entries[entryIndex]
                val y = b.entries[entryIndex]
                x.label == y.label &&
                    x.component == y.component &&
                    x.packageName == y.packageName &&
                    x.icon === y.icon &&
                    x.sourceCategoryId == y.sourceCategoryId &&
                    x.ungrouped == y.ungrouped
            }
    }
}

internal data class DikcizCategorySection(
    /** Category id; null for the top row and Ungrouped. */
    val categoryId: String?,
    val title: String,
    val entries: List<DikcizCategoryTileEntry>,
    val isTopRow: Boolean = false,
    val isUngrouped: Boolean = false,
) {
    /** Stable identity for expand state / automation. */
    val key: String
        get() = when {
            isTopRow -> TOP_KEY
            isUngrouped -> UNGROUPED_KEY
            else -> categoryId ?: UNGROUPED_KEY
        }

    companion object {
        const val TOP_KEY = "top"
        const val UNGROUPED_KEY = "ungrouped"
    }
}

internal class DikcizCategoriesWidgetView(context: Context) :
    FrameLayout(context) {

    var onLaunch: (DikcizCategoryTileEntry) -> Unit = {}
    var onTileMenu: (DikcizCategoryTileEntry, View) -> Unit = { _, _ -> }
    var onMove: (
        entry: DikcizCategoryTileEntry,
        toCategoryId: String?,
    ) -> Unit = { _, _ -> }
    var onWidgetLongPressed: () -> Unit = {}
    var onCategoryMenu: (DikcizCategorySection, View) -> Unit =
        { _, _ -> }
    var onTileHold: (DikcizCategoryTileEntry, View) -> Unit =
        { _, _ -> }
    var onTileHoldLift: () -> Unit = {}
    var onTileHoldCancel: () -> Unit = {}

    /**
     * TalkBack "Add to Home" for a tile (DR-4): the same
     * outcome as the top-edge lift without a finger drag.
     */
    var onAddToHome: ((DikcizCategoryTileEntry) -> Boolean)? = null

    /**
     * One-drag session gate (PL-6.1): called when a tile
     * drag really starts, carrying an [onCancel] callback
     * invoked if the session is cancelled externally
     * (Home/screen-off/page-change/lock) so cancel never
     * commits a move on a later UP (DR-1). False refuses
     * the drag. End is called on every release/cancel that
     * began one.
     */
    var onDragSessionBegin: (((DragCancelReason) -> Unit) -> Boolean)? = null
    var onDragSessionEnd: (() -> Unit)? = null

    /**
     * Top-edge lift to Home (P2.3-T4b); true takes over.
     * Taking over includes the drag session: the host
     * transfers the tile's ticket to the Home drag
     * (P2.3 review B2), so this view must not end the
     * session after a successful lift. False leaves the
     * tile drag (and its session) exactly as it was.
     */
    var onLiftToHome: ((DikcizCategoryTileEntry, Float, Float) -> Boolean)? = null
    var onRendered: () -> Unit = {}
    var onExpandedChanged: () -> Unit = {}

    /** Drag/menu edits allowed (unlocked, not safe mode). */
    var editingEnabled: Boolean = true

    private val density = resources.displayMetrics.density
    private fun dp(value: Int): Int =
        LauncherDesignTokens.dpToPx(value, density)

    private val searchField: EditText
    private val clearSearchButton: ImageView
    private val searchRow: LinearLayout
    private val scrollView: ScrollView
    private val content: LinearLayout
    private val expandedOverlay: FrameLayout
    private val edgeGlowView: DragEdgeGlowView
    private val listEdgeDriver: DragListEdgeDriver

    private var sections: List<DikcizCategorySection> = emptyList()
    private var columns: Int = DEFAULT_COLUMNS
    private var iconSizeDp: Int = DEFAULT_ICON_DP
    private var showLabels: Boolean = true
    private var showSearch: Boolean = true
    private var query: String = ""
    /**
     * Host-cached frecency/pin/context/extra-text/alias
     * snapshot for search ranking, pushed via
     * [setSearchInputs]. Empty until the host first pushes,
     * which still ranks by text score alone.
     */
    private var searchInputs: DikcizAppSearchInputs =
        DikcizAppSearchInputs.EMPTY
    /** Expanded category key, null = bubble grid. */
    private var expandedKey: String? = null

    /**
     * Inputs of the most recent [render], for the
     * [setSections] short-circuit. Internal state (query,
     * expandedKey) needs no snapshot: every change to it
     * renders immediately, so the live view always reflects
     * it. [editingEnabled] is assigned externally without a
     * render, so it is snapshotted here and compared.
     */
    private data class RenderedInputs(
        val sections: List<DikcizCategorySection>,
        val columns: Int,
        val iconSizeDp: Int,
        val showLabels: Boolean,
        val showSearch: Boolean,
        val editingEnabled: Boolean,
    )

    private var renderedInputs: RenderedInputs? = null

    /** App tile views of the current render, in render order. */
    val tileViews = mutableListOf<Pair<DikcizCategoryTileEntry, View>>()
    /** Category bubble views by section key. */
    val bubbleViews = mutableListOf<Pair<String, View>>()

    private data class DropTarget(
        val section: DikcizCategorySection,
        val container: View,
    )

    private val dropTargets = mutableListOf<DropTarget>()

    /** Live scroll state for the home gesture detector. */
    fun canScrollUp(): Boolean = scrollView.canScrollVertically(-1)
    fun canScrollDown(): Boolean = scrollView.canScrollVertically(1)

    val isExpanded: Boolean get() = expandedKey != null

    /**
     * Home-return reset: clear the search, drop focus and
     * collapse any expanded section, restoring the
     * unfiltered grid the owner expects on return.
     */
    fun resetSearchAndCollapse() {
        disarmSearchFocus()
        clearSearchText()
        collapseExpanded()
    }

    /** Back / outside tap: collapse popup, true if consumed. */
    fun collapseExpanded(): Boolean {
        if (expandedKey == null) return false
        expandedKey = null
        render()
        onExpandedChanged()
        return true
    }

    private fun expand(key: String) {
        expandedKey = key
        render()
        onExpandedChanged()
    }

    /** Explicit tap on search: arm focus, raise keyboard. */
    private fun armSearchFocus() {
        searchField.isFocusable = true
        searchField.isFocusableInTouchMode = true
        if (searchField.requestFocus()) {
            searchField.setSelection(searchField.text?.length ?: 0)
            context.getSystemService(InputMethodManager::class.java)
                ?.showSoftInput(
                    searchField,
                    InputMethodManager.SHOW_IMPLICIT,
                )
        }
    }

    /**
     * Drop search focus and return the field to its
     * non-focusable resting state, so a later page switch
     * cannot restore focus and pop the keyboard unasked.
     */
    private fun disarmSearchFocus() {
        if (searchField.hasFocus()) searchField.clearFocus()
        searchField.isFocusable = false
        searchField.isFocusableInTouchMode = false
        searchField.windowToken?.let { token ->
            context.getSystemService(InputMethodManager::class.java)
                ?.hideSoftInputFromWindow(token, 0)
        }
    }

    /**
     * Clear the search text and restore the unfiltered grid.
     * Focus/keyboard state is left exactly as it was: clearing
     * is not dismissing, and tapping × on a resting field must
     * not arm the keyboard.
     */
    private fun clearSearchText() {
        if (searchField.text.isNullOrEmpty()) return
        searchField.setText("")
    }

    override fun onVisibilityChanged(
        changedView: View,
        visibility: Int,
    ) {
        super.onVisibilityChanged(changedView, visibility)
        // Page canvases toggle INVISIBLE on switch; a
        // focused search must not survive into the next
        // visit to this page.
        if (!isShown) disarmSearchFocus()
    }

    override fun onDetachedFromWindow() {
        disarmSearchFocus()
        super.onDetachedFromWindow()
    }

    init {
        background = uiPanelBackgroundDrawable()
        searchField = EditText(context).apply {
            hint = context.getString(R.string.dikciz_categories_search_hint)
            contentDescription =
                context.getString(R.string.dikciz_categories_search_hint)
            setSingleLine(true)
            background = uiSearchFieldDrawable()
            setTextColor(org.fossify.home.dikciz.ui.UiTheme.current.onSurface)
            setHintTextColor(
                org.fossify.home.dikciz.ui.UiTheme.current.onSurfaceMuted,
            )
            textSize = 15f
            minHeight = dp(48)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            // Never autofocus: an EditText is the first
            // focusable view on the page, so Android handed
            // it focus (and raised the keyboard) on every
            // page switch. It starts non-focusable; only an
            // explicit tap arms focus + keyboard, and
            // losing focus / leaving the page disarms it
            // again (see disarmSearchFocus).
            isFocusable = false
            isFocusableInTouchMode = false
            setOnClickListener { armSearchFocus() }
            setOnFocusChangeListener { _, hasFocus ->
                if (!hasFocus) disarmSearchFocus()
            }
            // Enter clears the search text (0.95.0): this
            // field has no launch-first-result behaviour to
            // fight (that is the drawer, which keeps it).
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, actionId, event ->
                val enterKey = event?.keyCode ==
                    KeyEvent.KEYCODE_ENTER &&
                    event.action == KeyEvent.ACTION_DOWN
                if (actionId == EditorInfo.IME_ACTION_SEARCH ||
                    actionId == EditorInfo.IME_ACTION_DONE ||
                    actionId == EditorInfo.IME_ACTION_GO ||
                    enterKey
                ) {
                    clearSearchText()
                    true
                } else {
                    false
                }
            }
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
                    clearSearchButton.visibility =
                        if (s.isNullOrEmpty()) GONE else VISIBLE
                    // Preserve casing: uppercase intent
                    // ("AGV", "GM") is a ranking signal for
                    // the soft smart-case scorer, which
                    // handles auto-capitalization itself.
                    val next = s?.toString()?.trim() ?: ""
                    if (next != query) {
                        query = next
                        render()
                    }
                }

                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        // × clear affordance (0.95.0), visible only while the
        // search text is non-empty. Not focusable, so tapping
        // it never steals focus from (or arms) the field.
        clearSearchButton = ImageView(context).apply {
            setImageResource(R.drawable.dikciz_icon_clear)
            imageTintList = android.content.res.ColorStateList
                .valueOf(
                    org.fossify.home.dikciz.ui.UiTheme.current
                        .onSurface,
                )
            contentDescription =
                context.getString(R.string.dikciz_app_drawer_search_clear)
            visibility = GONE
            isClickable = true
            isFocusable = false
            foreground = uiRowFeedbackDrawable()
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setOnClickListener { clearSearchText() }
        }
        content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(14))
        }
        scrollView = ScrollView(context).apply {
            isFillViewport = true
            // Belt and braces: the home gesture detector
            // yields to this widget via homeGestureContext
            // (native scrollable declaration); disallowing
            // intercept also stops any ViewGroup parent
            // from stealing the drag mid-scroll.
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
        searchRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                searchField,
                LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f,
                ),
            )
            addView(
                clearSearchButton,
                LinearLayout.LayoutParams(dp(40), dp(40)),
            )
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(
                searchRow,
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
        // Expanded group is an overlay bubble/popup over the
        // bubble grid, like regular groups: dimmed scrim
        // around an inset panel, tap outside dismisses.
        expandedOverlay = FrameLayout(context).apply {
            visibility = GONE
            setBackgroundColor(Color.argb(140, 0, 0, 0))
            isClickable = true
            contentDescription =
                context.getString(R.string.dikciz_categories_title)
            setOnClickListener { collapseExpanded() }
        }
        addView(
            expandedOverlay,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
        edgeGlowView = DragEdgeGlowView(context)
        addView(
            edgeGlowView,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
        listEdgeDriver = DragListEdgeDriver(
            viewport = scrollView,
            canScroll = { direction ->
                when (direction) {
                    DragEdgeDirection.Up -> scrollView.canScrollVertically(-1)
                    DragEdgeDirection.Down -> scrollView.canScrollVertically(1)
                    else -> false
                }
            },
            performScroll = { direction, stepPx ->
                when (direction) {
                    DragEdgeDirection.Up -> scrollView.smoothScrollBy(0, -stepPx)
                    DragEdgeDirection.Down -> scrollView.smoothScrollBy(0, stepPx)
                    else -> Unit
                }
            },
            glowView = edgeGlowView,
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
        val hadExpanded = expandedKey != null
        if (expandedKey != null &&
            sections.none { it.key == expandedKey }
        ) {
            expandedKey = null
        }
        val expandedCleared = hadExpanded && expandedKey == null
        // Rebinds (page switch, reconcile, publish) hand back
        // semantically identical sections most of the time;
        // rebuilding every tile/bubble view then is pure
        // churn and resets scroll/touch state. Skip the
        // rebuild when nothing render() reads has changed.
        // onRendered still fires so automation registration
        // (which also keys off visibility) stays exact.
        val rendered = renderedInputs
        if (!expandedCleared && rendered != null &&
            rendered.columns == this.columns &&
            rendered.iconSizeDp == this.iconSizeDp &&
            rendered.showLabels == this.showLabels &&
            rendered.showSearch == this.showSearch &&
            rendered.editingEnabled == editingEnabled &&
            dikcizCategorySectionsSemanticallyEqual(
                rendered.sections, sections,
            )
        ) {
            onRendered()
            return
        }
        render()
        if (expandedCleared) onExpandedChanged()
    }

    fun effectiveColumns(): Int = columns

    /**
     * Push the host's cached search-ranking inputs. The
     * snapshot is value-equal, so an unchanged push is a
     * no-op; a changed push re-renders only while a query
     * is active (the bubble grid does not read these
     * inputs, so idle pushes cause zero view churn and
     * the next keystroke picks the new snapshot up).
     * Goes through [render], not renderSearch directly:
     * render clears the previous tiles/automation state
     * and dispatches to the search render for a non-empty
     * query.
     */
    fun setSearchInputs(inputs: DikcizAppSearchInputs) {
        if (inputs == searchInputs) return
        searchInputs = inputs
        if (query.isNotEmpty()) render()
    }

    private fun render() {
        renderedInputs = RenderedInputs(
            sections = sections,
            columns = columns,
            iconSizeDp = iconSizeDp,
            showLabels = showLabels,
            showSearch = showSearch,
            editingEnabled = editingEnabled,
        )
        searchRow.visibility = if (showSearch) VISIBLE else GONE
        content.removeAllViews()
        tileViews.clear()
        bubbleViews.clear()
        dropTargets.clear()
        expandedOverlay.removeAllViews()
        expandedOverlay.visibility = GONE
        when {
            query.isNotEmpty() -> renderSearch()
            else -> {
                renderBubbles()
                if (expandedKey != null) renderExpandedOverlay()
            }
        }
        onRendered()
    }

    private fun renderSearch() {
        // First-wins dedup across non-top-row sections in
        // section order, before ranking, so the surviving
        // entry keeps its sourceCategoryId / ungrouped
        // metadata for tile menu/move actions. Plain
        // multi-term query + owner aliases; no search
        // grammar (scope/group/exclusion) in this widget.
        val seen = mutableSetOf<String>()
        val candidates = sections
            .filter { !it.isTopRow }
            .flatMap { it.entries }
            .filter { seen.add(it.component) }
        val aliasPackages = searchInputs.aliasPackagesFor(query)
        val results = DikcizFrecencyScoring.rankSearchMatchingBy(
            candidates,
            query,
            label = { it.label },
            packageName = { it.packageName },
            component = { it.component },
            score = {
                searchInputs.scoresByPackage[it.packageName] ?: 0.0
            },
            pinIndex = {
                searchInputs.pinIndexByPackage[it.packageName]
            },
            contextMultiplier = {
                searchInputs.contextByPackage[it.packageName] ?: 1.0
            },
            aliasMatch = { it.packageName in aliasPackages },
            extraText = {
                searchInputs.extraTextByPackage[it.packageName]
                    .orEmpty()
            },
            catalogAliases = {
                searchInputs.catalogAliasesFor(it.packageName)
            },
            newInstallDecay = {
                searchInputs.newInstallDecayByPackage[
                    it.packageName
                ] ?: 0.0
            },
        )
        if (results.isEmpty()) {
            content.addView(mutedText(
                context.getString(R.string.dikciz_categories_no_matches),
            ))
            return
        }
        addTileGrid(results)
    }

    private fun renderBubbles() {
        val top = sections.firstOrNull { it.isTopRow }
        if (top != null && top.entries.isNotEmpty()) {
            // No "Top apps" label: the row sits above the
            // categories unlabelled (owner, 2026-12-19).
            addTileGrid(top.entries)
        }
        val categories = sections.filter { !it.isTopRow }
        if (categories.isEmpty()) {
            content.addView(mutedText(
                context.getString(R.string.dikciz_categories_no_apps),
            ))
            return
        }
        var index = 0
        while (index < categories.size) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            for (slot in 0 until columns) {
                val section = categories.getOrNull(index + slot)
                if (section == null) {
                    row.addView(
                        View(context),
                        LinearLayout.LayoutParams(0, 1, 1f),
                    )
                } else {
                    row.addView(
                        bubbleView(section),
                        LinearLayout.LayoutParams(
                            0,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            1f,
                        ),
                    )
                }
            }
            content.addView(row, matchWrap())
            index += columns
        }
    }

    private fun renderExpandedOverlay() {
        val section = sections.firstOrNull { it.key == expandedKey }
        if (section == null) {
            expandedKey = null
            return
        }
        // E6 check-2 P3: category folder opens in the same kit panel header
        // (kit ArrowBack 48dp, DialogTitle, A2 corner 24 + 1dp divider, 48dp icons, UiLabel).
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = uiPanelBackgroundDrawable()
            val pad = dp(org.fossify.home.dikciz.ui.UiSize.SCREEN_MARGIN_DP)
            setPadding(pad, dp(10), pad, dp(12))
            isClickable = true
            setOnClickListener { /* inside popup: keep open */ }
        }
        val header = org.fossify.home.dikciz.folders.FolderPanelHeaderView(
            context = context,
            title = section.title,
            countBadge = section.entries.size,
            canRename = false,
            onBack = { collapseExpanded() },
        )
        panel.addView(header, matchWrap())
        if (editingEnabled) {
            panel.addView(dropChipRow(section), matchWrap())
        }
        val grid = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        if (section.entries.isEmpty()) {
            grid.addView(mutedText(
                context.getString(R.string.dikciz_categories_empty),
            ))
        } else {
            // Popup tiles are the automation-visible tiles
            // while expanded; bubble grid stays behind.
            tileViews.clear()
            addTileGrid(section.entries, grid)
        }
        panel.addView(
            ScrollView(context).apply {
                isFillViewport = false
                addView(grid, LayoutParams(
                    LayoutParams.MATCH_PARENT,
                    LayoutParams.WRAP_CONTENT,
                ))
            },
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        expandedOverlay.addView(
            panel,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            ).apply {
                setMargins(dp(28), dp(48), dp(28), dp(48))
            },
        )
        expandedOverlay.visibility = VISIBLE
    }

    /** Other categories as drag drop targets while expanded. */
    private fun dropChipRow(
        current: DikcizCategorySection,
    ): HorizontalScrollView {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(2), dp(4), dp(2), dp(6))
        }
        for (section in sections) {
            if (section.isTopRow || section.key == current.key) {
                continue
            }
            val chip = TextView(context).apply {
                text = section.title
                textSize = 13f
                setTextColor(
                    org.fossify.home.dikciz.ui.UiTheme.current.onSurface,
                )
                background = uiSearchFieldDrawable()
                setPadding(dp(10), dp(5), dp(10), dp(5))
                contentDescription = context.getString(
                    R.string.dikciz_categories_move_to,
                    section.title,
                )
            }
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(dp(3), 0, dp(3), 0) }
            row.addView(chip, params)
            dropTargets += DropTarget(section, chip)
        }
        return HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
    }

    private fun addTileGrid(
        entries: List<DikcizCategoryTileEntry>,
        parent: LinearLayout = content,
    ) {
        var index = 0
        while (index < entries.size) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            for (slot in 0 until columns) {
                val entry = entries.getOrNull(index + slot)
                if (entry == null) {
                    row.addView(
                        View(context),
                        LinearLayout.LayoutParams(0, 1, 1f),
                    )
                } else {
                    row.addView(
                        tileView(entry),
                        LinearLayout.LayoutParams(
                            0,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            1f,
                        ),
                    )
                }
            }
            parent.addView(row, matchWrap())
            index += columns
        }
    }

    private fun matchWrap() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT,
    )

    /** Original native group bubble: circular 2x2 preview. */
    private fun bubbleView(section: DikcizCategorySection): View {
        // CF1: preview selection is the shared pure rule
        // (up to 4, frecency first). Host order is already
        // frecency/stabilized and hidden/excluded/self are
        // dropped by the section builder, so rank position
        // is the frecency input and no entry is hidden.
        val previewEntries = DikcizCategoryPreview.compute(
            section.entries.mapIndexed { index, entry ->
                DikcizCategoryPreview.Member(
                    label = entry.label,
                    component = entry.component,
                    frecency =
                        (section.entries.size - index).toDouble(),
                )
            },
        ).mapNotNull { member ->
            section.entries.firstOrNull {
                it.component == member.component
            }
        }
        val bubble = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(4), dp(8), dp(4), dp(8))
            isClickable = true
            isFocusable = true
            foreground = uiRowFeedbackDrawable()
            contentDescription =
                DikcizCategoryPreview.talkBackLabel(
                    section.title,
                    totalApps = section.entries.size,
                    previewLabels =
                        previewEntries.map { it.label },
                )
            setOnClickListener { expand(section.key) }
            setOnLongClickListener {
                if (section.categoryId != null) {
                    onCategoryMenu(section, this)
                } else {
                    onWidgetLongPressed()
                }
                true
            }
            DikcizAccessibilityActions.installHoldAction(
                this,
                context.getString(
                    if (section.categoryId != null) {
                        R.string.dikciz_a11y_category_options
                    } else {
                        R.string.dikciz_a11y_widget_options
                    },
                ),
            )
        }
        val previewSize = dp(BUBBLE_PREVIEW_DP)
        val preview = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                previewSize,
                previewSize,
            )
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(DikcizUiStyle.SURFACE)
            }
            val mini = dp(BUBBLE_MINI_ICON_DP)
            // CF1 review fix: no margins between the
            // minis here. The 4dp gap token belongs to
            // the HTML filter row; as margins it grows
            // the 2x2 block from 36dp to 44dp and the
            // icons paint outside the fixed 50dp oval
            // (children are not clipped to it). The
            // un-margined block keeps the original
            // tangent-in-circle geometry.
            previewEntries
                .chunked(PREVIEW_COLUMNS)
                .forEach { entries ->
                    addView(LinearLayout(context).apply {
                        gravity = Gravity.CENTER_HORIZONTAL
                        entries.forEach { entry ->
                            addView(ImageView(context).apply {
                                layoutParams =
                                    LinearLayout.LayoutParams(
                                        mini,
                                        mini,
                                    )
                                scaleType = ImageView.ScaleType.FIT_CENTER
                                // Bubble carries the TalkBack
                                // label; minis are decoration.
                                contentDescription = null
                                importantForAccessibility =
                                    View.IMPORTANT_FOR_ACCESSIBILITY_NO
                                setImageDrawable(entry.icon)
                            })
                        }
                    })
                }
        }
        bubble.addView(preview)
        DikcizDots.bindFolder(bubble, preview, section.entries.map { DikcizDotApp(it.packageName, it.userSerialNumber) })
        bubble.addView(
            org.fossify.home.dikciz.ui.UiLabel(context).apply {
                visibility = if (showLabels) VISIBLE else GONE
                configure(
                    name = section.title,
                    allowSecondLine =
                        LauncherDesignTokens.labelLines >= 2,
                )
                setPadding(0, dp(4), 0, 0)
            },
        )
        bubble.addView(TextView(context).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            text = section.entries.size.toString()
            textSize = 11f
            setTextColor(
                org.fossify.home.dikciz.ui.UiTheme.current.onSurfaceMuted,
            )
        })
        bubbleViews += section.key to bubble
        return bubble
    }

    private fun mutedText(value: String): TextView = TextView(context).apply {
        text = value
        textSize = 13f
        gravity = Gravity.CENTER
        setTextColor(org.fossify.home.dikciz.ui.UiTheme.current.onSurfaceMuted)
        setPadding(dp(6), dp(10), dp(6), dp(10))
    }

    private fun tileView(entry: DikcizCategoryTileEntry): View {
        val tile = DikcizAppShortcutTileView(
            context,
            dp(ICON_LABEL_GAP_DP),
            dp(iconSizeDp),
            // FQ1: reserve the label line at the real
            // font scale (the clamped reserve let a
            // scaled label paint over the next row).
            standardLabelHeightPixels =
                DikcizAppCellGeometry.compute(
                    tokens = LauncherDesignTokens.metrics(
                        LauncherSurface.CategoriesTile,
                    ),
                    fontScale =
                        resources.configuration.fontScale,
                    density = density,
                    columns = columns,
                    widthPx =
                        resources.displayMetrics.widthPixels,
                    showLabels = showLabels,
                    labelLines = LauncherDesignTokens.labelLines,
                ).labelHeightPx,
        ).apply {
            foreground = uiRowFeedbackDrawable()
            contentDescription = entry.label
            isClickable = true
            isFocusable = true
            setPadding(dp(4), dp(6), dp(4), dp(6))
            val iconView = ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setImageDrawable(entry.icon)
            }
            addView(iconView)
            DikcizDots.bind(this, listOf(DikcizDotApp(entry.packageName, entry.userSerialNumber)), iconView)
            addView(
                org.fossify.home.dikciz.ui.UiLabel(context).apply {
                    visibility = if (showLabels) VISIBLE else GONE
                    configure(
                        name = entry.label,
                        allowSecondLine =
                            LauncherDesignTokens.labelLines >= 2,
                        sizeSp = LauncherDesignTokens.metrics(
                            LauncherSurface.CategoriesTile,
                        ).labelSp,
                    )
                },
            )
        }
        tileViews += entry to tile
        attachTileTouch(tile, entry)
        // Explicit menu action: touch long-press arms drag,
        // accessibility must not (P2.1). Route exactly like
        // touch release-still (P2.2): the unified popup, which
        // opens editing-disabled in locked/safe mode (A-14),
        // never the widget actions and never silent.
        DikcizAccessibilityActions.installActions(
            tile,
            listOf(
                LauncherAccessibilityActions.APP_ACTIONS_LABEL to {
                    onTileMenu(entry, tile)
                    onTileHoldLift()
                    true
                },
                context.getString(
                    R.string.dikciz_drag_add_to_home,
                ) to {
                    onAddToHome?.invoke(entry) ?: false
                },
            ),
        )
        return tile
    }

    /**
     * Tap launches; long-press arms drag (drop on a category
     * chip edits membership) or opens the move menu when
     * released without moving.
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
        // Set when the gesture is cancelled (system cancel
        // or a second finger) so the remaining finger's
        // release cannot launch, pop up or commit (P2.3-X1).
        // Cleared on the next down.
        var cancelled = false
        var sessionHeld = false
        // A refused lift (blocked state) must not retry on
        // every MOVE at the top edge — that spams the
        // blocked notice. Re-arm only after the finger
        // leaves the lift zone.
        var liftRefused = false
        var highlighted: DropTarget? = null

        fun clearHighlight() {
            highlighted?.container?.alpha = 1f
            highlighted = null
        }

        fun targetAt(rawX: Float, rawY: Float): DropTarget? {
            val location = IntArray(2)
            for (target in dropTargets) {
                target.container.getLocationOnScreen(location)
                if (rawX >= location[0] &&
                    rawX <= location[0] + target.container.width &&
                    rawY >= location[1] &&
                    rawY <= location[1] + target.container.height
                ) {
                    return target
                }
            }
            return null
        }

        fun cancelActiveDrag() {
            listEdgeDriver.stop()
            tile.animate().cancel()
            tile.translationX = 0f
            tile.translationY = 0f
            tile.scaleX = 1f
            tile.scaleY = 1f
            tile.alpha = 1f
            clearHighlight()
            val wasHeldWithoutDrag = armed && !dragging
            armed = false
            dragging = false
            sessionHeld = false
            cancelled = true
            parent?.requestDisallowInterceptTouchEvent(false)
            if (wasHeldWithoutDrag) {
                onTileHoldCancel()
            }
        }

        tile.setOnLongClickListener {
            if (cancelled) {
                return@setOnLongClickListener true
            }
            // Locked/safe: still arm so release-still opens the
            // app popup (editing disabled there); drag-move
            // below stays gated on editingEnabled.
            armed = true
            tile.alpha = 0.85f
            UiHaptics.perform(tile, UiHaptic.MenuOpens)
            // PL-2.2: menu at hold time, inert to lift.
            onTileHold(entry, tile)
            true
        }
        tile.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    armed = false
                    dragging = false
                    cancelled = false
                    liftRefused = false
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (cancelled) {
                        return@setOnTouchListener false
                    }
                    if (editingEnabled && armed && !dragging &&
                        (abs(event.rawX - downX) > touchSlop ||
                            abs(event.rawY - downY) > touchSlop)
                    ) {
                        if (onDragSessionBegin?.invoke { cancelActiveDrag() } == false) {
                            cancelled = true
                            return@setOnTouchListener false
                        }
                        sessionHeld = true
                        dragging = true
                        onTileHoldCancel()
                        parent?.requestDisallowInterceptTouchEvent(true)
                        view.bringToFront()
                    }
                    if (dragging && onLiftToHome != null) {
                        val location = IntArray(2)
                        getLocationOnScreen(location)
                        val inLiftZone =
                            event.rawY < location[1] + dp(24)
                        if (!inLiftZone) {
                            liftRefused = false
                        } else if (!liftRefused) {
                            if (onLiftToHome?.invoke(
                                    entry, event.rawX, event.rawY,
                                ) == true
                            ) {
                                // Home owns the drag now,
                                // session included (transferred,
                                // P2.3 review B2); this tile
                                // commits nothing (DR-1) and
                                // must not end the session.
                                listEdgeDriver.stop()
                                view.translationX = 0f
                                view.translationY = 0f
                                view.alpha = 1f
                                clearHighlight()
                                armed = false
                                dragging = false
                                cancelled = true
                                sessionHeld = false
                                parent?.requestDisallowInterceptTouchEvent(false)
                                return@setOnTouchListener true
                            }
                            liftRefused = true
                        }
                    }
                    if (dragging) {
                        view.translationX = event.rawX - downX
                        view.translationY = event.rawY - downY
                        val target = targetAt(event.rawX, event.rawY)
                        if (target !== highlighted) {
                            clearHighlight()
                            highlighted = target
                            target?.container?.alpha = 0.6f
                        }
                        listEdgeDriver.update(event.rawX, event.rawY)
                        true
                    } else {
                        false
                    }
                }
                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL,
                MotionEvent.ACTION_POINTER_DOWN,
                -> {
                    listEdgeDriver.stop()
                    // A cancel or a second finger commits
                    // nothing, whatever state the tile is in
                    // (P2.3-X1); the pure decision table is
                    // categoryTileReleaseOutcome. Cleanup is
                    // identical for every ending: tile back in
                    // place, highlight gone, intercept released.
                    val wasDragging = dragging
                    val wasArmed = armed
                    val target = if (wasDragging) {
                        targetAt(event.rawX, event.rawY)
                    } else {
                        null
                    }
                    val outcome = if (cancelled) {
                        CategoryTileReleaseOutcome.Nothing
                    } else {
                        categoryTileReleaseOutcome(
                            event = when (event.actionMasked) {
                                MotionEvent.ACTION_UP ->
                                    CategoryTileReleaseEvent.Up
                                MotionEvent.ACTION_POINTER_DOWN ->
                                    CategoryTileReleaseEvent.SecondFinger
                                else -> CategoryTileReleaseEvent.Cancel
                            },
                            dragging = wasDragging,
                            held = wasArmed,
                            overCategory = target != null,
                            editingEnabled = editingEnabled,
                        )
                    }
                    view.translationX = 0f
                    view.translationY = 0f
                    view.alpha = 1f
                    clearHighlight()
                    armed = false
                    dragging = false
                    if (sessionHeld) {
                        sessionHeld = false
                        onDragSessionEnd?.invoke()
                    }
                    if (event.actionMasked != MotionEvent.ACTION_UP) {
                        cancelled = true
                        if (wasArmed && !wasDragging) {
                            onTileHoldCancel()
                        }
                    }
                    parent?.requestDisallowInterceptTouchEvent(false)
                    when (outcome) {
                        CategoryTileReleaseOutcome.MoveToCategory -> {
                            // target is non-null here: the
                            // decision required a chip under
                            // the finger.
                            target?.let { dropTarget ->
                                onMove(
                                    entry,
                                    if (dropTarget.section.isUngrouped) {
                                        null
                                    } else {
                                        dropTarget.section.categoryId
                                    },
                                )
                            }
                            true
                        }
                        CategoryTileReleaseOutcome.OpenAppPopup -> {
                            // Menu opened at hold; lift arms it.
                            onTileHoldLift()
                            true
                        }
                        CategoryTileReleaseOutcome.Launch -> {
                            DikcizOpeningOrigin.from(view) { onLaunch(entry) }
                            true
                        }
                        CategoryTileReleaseOutcome.Nothing ->
                            wasDragging || wasArmed
                    }
                }
                else -> false
            }
        }
    }

    companion object {
        const val DEFAULT_COLUMNS = 4
        val DEFAULT_ICON_DP: Int
            get() = LauncherDesignTokens.metrics(
                LauncherSurface.CategoriesTile,
            ).iconDp
        const val ICON_LABEL_GAP_DP = 4
        // Same geometry as the original appGroup bubble.
        const val BUBBLE_PREVIEW_DP = 50
        val BUBBLE_MINI_ICON_DP: Int = LauncherDesignTokens.metrics(
            LauncherSurface.GroupMini,
        ).iconDp
        const val PREVIEW_COUNT =
            DikcizCategoryPreview.MAX_ICONS
        const val PREVIEW_COLUMNS = 2
    }
}
