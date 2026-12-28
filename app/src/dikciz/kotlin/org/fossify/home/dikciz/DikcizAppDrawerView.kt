package org.fossify.home.dikciz

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.VelocityTracker
import android.view.MotionEvent
import android.os.SystemClock
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.util.AttributeSet
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import org.fossify.home.R
import org.fossify.home.dikciz.drawer.DikcizDrawerConfiguration
import org.fossify.home.dikciz.drawer.DrawerAdapter
import org.fossify.home.dikciz.drawer.DrawerAdapterCallbacks
import org.fossify.home.dikciz.drawer.DrawerBackAction
import org.fossify.home.dikciz.drawer.DrawerBackPolicy
import org.fossify.home.dikciz.drawer.DrawerBackState
import org.fossify.home.dikciz.drawer.DrawerBrowsePlanner
import org.fossify.home.dikciz.drawer.DrawerCategory
import org.fossify.home.dikciz.drawer.DrawerChip
import org.fossify.home.dikciz.drawer.DrawerChips
import org.fossify.home.dikciz.drawer.DrawerCopy
import org.fossify.home.dikciz.drawer.DrawerDragRules
import org.fossify.home.dikciz.drawer.DrawerEffectiveLayout
import org.fossify.home.dikciz.drawer.DrawerItem
import org.fossify.home.dikciz.drawer.DrawerLayoutMode
import org.fossify.home.dikciz.drawer.DrawerLayoutSpec
import org.fossify.home.dikciz.drawer.DrawerLetterBar
import org.fossify.home.dikciz.drawer.DrawerLetterBubble
import org.fossify.home.dikciz.drawer.DrawerMarkNavigation
import org.fossify.home.dikciz.drawer.DrawerQuerySession
import org.fossify.home.dikciz.drawer.DrawerSearchInputs
import org.fossify.home.dikciz.drawer.DrawerSectionTitles
import org.fossify.home.dikciz.drawer.DrawerSortInputs
import org.fossify.home.dikciz.drawer.DrawerSlide
import org.fossify.home.dikciz.ui.UiChip
import org.fossify.home.dikciz.ui.UiHaptic
import org.fossify.home.dikciz.ui.UiHaptics
import org.fossify.home.dikciz.ui.UiIcon
import org.fossify.home.dikciz.ui.UiMotion
import org.fossify.home.dikciz.ui.UiPalette
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.uiDp
import org.fossify.home.dikciz.ui.uiIconButtonDrawable
import org.fossify.home.dikciz.ui.uiSearchFieldDrawable
import org.fossify.home.dikciz.ui.uiTypeReservePx

/** How the list arrives: at once, by the tap movement, or under a finger. */
internal enum class DrawerEntrance { Instant, Tap, Finger }

/** Whether work apps are paused and whether this app may pause them. */
internal data class DrawerWorkState(
    val paused: Boolean,
    val hasHomeRole: Boolean,
)

/**
 * The native launcher app drawer (PL-4). Built on [RecyclerView] with stable
 * IDs and stable ViewHolders, grid default with list option, locale collation
 * sections + 48dp letter rail, reserved-height Suggested row, order-stable
 * search results, and kit drawing throughout. NS-3 adds grouped browse:
 * one folding icon section per category. Never hosts a WebView.
 */
internal class DikcizAppDrawerView @JvmOverloads constructor(
    context: Context,
    attributes: AttributeSet? = null,
    defaultStyleAttribute: Int = 0,
) : FrameLayout(context, attributes, defaultStyleAttribute) {
    var onLaunchRequested: ((DikcizLaunchableApp) -> Unit)? = null
    var onActionsRequested: ((DikcizLaunchableApp, View) -> Unit)? = null
    var onCloseRequested: (() -> Unit)? = null
    var onRowBound: ((DikcizLaunchableApp, View, View?) -> Unit)? = null
    var onResultsRendered: ((Int) -> Unit)? = null

    /** The finger dragged the list closed; it is already off screen. */
    var onDismissedByGesture: (() -> Unit)? = null
    var onCategoryHold: ((DrawerCategory, View) -> Unit)? = null
    var onNewCategoryRequested: (() -> Unit)? = null
    var onWorkPauseRequested: (() -> Unit)? = null
    var onChipsChanged: (() -> Unit)? = null

    /** The owner tapped the Grouped chip; the host saves the choice. */
    var onBrowseModeRequested: ((DrawerBrowseMode) -> Unit)? = null
    var onCollapsedSectionsChanged: ((Set<String>) -> Unit)? = null

    /** DW-3: the scrollable Suggested row bound or recycled. */
    var onSuggestionsRowChanged: (() -> Unit)? = null
    var onSectionBound: ((String, View) -> Unit)? = null

    /** NS-4: Ungrouped Suggest pill tapped. */
    var onSuggestCategoriesRequested: (() -> Unit)? = null

    /** NS-4: host sets this when suggestions exist. */
    var hasCategorySuggestions: Boolean = false

    /** NS-3: the saved browse choice; A–Z until the configuration says otherwise. */
    var browseMode: DrawerBrowseMode = DrawerBrowseMode.Alphabetical
        private set

    /** Folded section keys, restored by the host before opening. */
    var collapsedSections: Set<String> = emptySet()

    /** Header positions while grouped sections are on screen, else empty. */
    var groupedSectionPositions: Map<String, Int> = emptyMap()
        private set

    /** The section whose chip is lit. */
    var activeSection: String? = null
        private set

    /** A chip tap keeps its section lit until the list moves again. */
    private var jumpedSection: String? = null
    private var groupedChips = false
    private var groupedSectionKeys: Set<String> = emptySet()

    /** Null when there is no work profile or pausing is unsupported. */
    var workState: DrawerWorkState? = null
        set(value) {
            if (field == value) return
            field = value
            if (!isOpen) return
            // Grouped, the pause switch is part of the Work section.
            if (groupedChips) rebuildChips()
            if (groupedChips || selectedChip == DrawerChip.Work) {
                renderCurrentState(scrollToTop = false)
            }
        }

    /** Test seam: the soft keyboard is a window inset. */
    var keyboardVisible: () -> Boolean = {
        ViewCompat.getRootWindowInsets(this)
            ?.isVisible(WindowInsetsCompat.Type.ime()) == true
    }

    /**
     * Non-app search provider results for a query (settings, actions, web,
     * contacts, files), run off-main by this view and delivered below already-
     * displayed rows so nothing shifts under the user's finger.
     */
    var providerResultsProvider: ((String) -> List<DikcizSearchResult>)? = null
    var syncExactProviderLookup: ((String) -> List<DikcizSearchResult>)? = null
    var onProviderResultRequested: ((DikcizSearchResult, String) -> Unit)? = null
    var onProviderHoldRequested: ((DikcizSearchResult, View) -> Unit)? = null

    /** Resolves an app icon at the exact pixel size via the PL-3 icon cache. */
    var iconProvider: ((DikcizLaunchableApp, Int) -> Drawable?)? = null

    val searchInput: EditText
    val closeButton: ImageButton
    val emptyStateView: TextView

    internal val recyclerView: RecyclerView
    private val layoutManager: GridLayoutManager
    private val adapter: DrawerAdapter
    private val letterBar: DrawerLetterBar
    private val letterBubble: DrawerLetterBubble
    private val clearSearchButton: ImageButton
    private val countView: TextView
    private val primaryChipsRow: LinearLayout
    private val primaryChipsScroll: HorizontalScrollView
    private val scopesChipsScroll: HorizontalScrollView
    private val scopesChipsRow: LinearLayout

    private var drawerConfig: DikcizDrawerConfiguration = DikcizDrawerConfiguration()
    private var scopesExpanded: Boolean = false
    private var categories: List<DrawerCategory> = emptyList()
    private var contactsAvailable = false
    internal var selectedChip: DrawerChip = DrawerChip.All
        private set
    private var chips: List<DrawerChip> = emptyList()
    internal val chipViews = linkedMapOf<String, UiChip>()
    private var scopeChipState: Triple<DikcizSearchScope?, Boolean, Set<String>>? = null
    private var providersLoading: Boolean = false

    private var applications: List<DikcizLaunchableApp> = emptyList()
    var hiddenApplications: List<DikcizLaunchableApp> = emptyList()

    private val querySession = DrawerQuerySession()
    private var browseSectionPositions: Map<String, Int> = emptyMap()
    private var lastEffectiveLayout: DrawerEffectiveLayout =
        DrawerEffectiveLayout(isGrid = true, columns = DrawerLayoutSpec.DEFAULT_GRID_COLUMNS)

    private var providerExecutor: ExecutorService? = null

    @Volatile
    private var providerGeneration = 0
    private var providerQuery: String? = null

    private var dismissDownX = 0f
    private var dismissDownY = 0f
    private var dismissStartedAtListTop = false
    private var dismissDragging = false
    private var dismissVelocity: VelocityTracker? = null
    private var keyboardHiddenByDrag = false

    private val slide = DrawerSlide(this)
    private var pastCommitPoint = false

    /** Leaving the screen: still drawn, no longer interactive. */
    var isClosing: Boolean = false
        private set

    /** DW-4: TextWatcher gate while close() clears the query. */
    private var suppressQueryUpdates: Boolean = false

    /**
     * DW-4 IME race state: live insets lag a frame behind
     * showSoftInput on API 33-36 PRIORITY_OVERLAY, so a focused
     * field within [IME_REQUEST_LAG_MS] of the request also
     * counts as IME-visible for Back. An empty-query field that
     * merely holds focus past the window never traps Back.
     */
    private var imeShownByInsets: Boolean = false
    private var imeRequestedAtMs: Long = 0L

    val openProgress: Float
        get() = slide.progress

    // ---- Search inputs (order rule 4.4: setters NEVER re-rank the active query) ----

    var frecencyScores: Map<String, Double> = emptyMap()
    var frecencyPins: Map<String, Int> = emptyMap()
    var contextByPackage: Map<String, Double> = emptyMap()
    var searchAliases: Map<String, String> = emptyMap()
    var groupMembersByPackage: Map<String, Set<String>> = emptyMap()
    var extraTextByPackage: Map<String, String> = emptyMap()
    var catalogAliasesByPackage: Map<String, List<DikcizCatalogAliasEntry>> = emptyMap()
    var newInstallDecayByPackage: Map<String, Double> = emptyMap()
    var newAppPackages: Set<String> = emptySet()
    var providerNamesById: Map<String, String> = emptyMap()

    @Volatile
    var searchPriorSnapshot: SearchPriorSnapshot = SearchPriorSnapshot.EMPTY

    /**
     * DW-9 sort sources for the NEXT opening. The host
     * refreshes these off-main; [open] freezes them into
     * [frozenSortInputs] and [frozenOrganization], so a
     * late refresh never reorders the open list (I-12).
     * Absent organisation is alphabetical + custom: an
     * existing drawer never reshuffles by upgrading (I-5).
     */
    var drawerOrganization: DikcizDrawerOrganization =
        DikcizDrawerOrganization()
    var lastUsedMsByPackage: Map<String, Long> = emptyMap()
    var firstInstallMsByPackage: Map<String, Long> = emptyMap()

    private var frozenOrganization: DikcizDrawerOrganization =
        DikcizDrawerOrganization()
    private var frozenSortInputs: DrawerSortInputs =
        DrawerSortInputs.EMPTY

    /** The organisation the open list is actually showing. */
    internal val shownOrganization: DikcizDrawerOrganization
        get() = frozenOrganization

    /**
     * The owner explicitly changed organisation in the
     * drawer overflow: adopt and re-freeze at once. A
     * settings or automation change mid-open goes through
     * [drawerOrganization] and waits for the next opening.
     */
    fun applyDrawerOrganizationNow(
        organization: DikcizDrawerOrganization,
    ) {
        drawerOrganization = organization
        frozenOrganization = organization
        frozenSortInputs = currentSortInputs()
        if (isOpen) renderCurrentState(scrollToTop = false)
    }

    private fun currentSortInputs(): DrawerSortInputs =
        DrawerSortInputs(
            frecencyScores = frecencyScores,
            frecencyPins = frecencyPins,
            contextByPackage = contextByPackage,
            graphByKey = searchPriorSnapshot.graphByKey,
            newInstallDecayByPackage = newInstallDecayByPackage,
            lastUsedMsByPackage = lastUsedMsByPackage,
            firstInstallMsByPackage = firstInstallMsByPackage,
        )

    private val paletteStyles = mutableListOf<(UiPalette) -> Unit>()
    private var appliedPalette: UiPalette = UiTheme.current

    /**
     * Zero-query predictive row (DW-3): when opted in it is the
     * scrollable first browse row, never pinned above the list;
     * reserved height so nothing jumps when suggestions land, and
     * frozen once populated until the next opening (4.2). Keeps
     * view ID [R.id.dikciz_drawer_suggestions] for redaction and
     * automation bounds.
     */
    val suggestionStrip = DikcizSuggestionStripView(context).apply {
        id = R.id.dikciz_drawer_suggestions
    }.styled { recolorText(it.onSurface, it.onSurfaceMuted) }

    private var suggestionsLockedForOpen: Boolean = false
    private var pendingSuggestionEntries: List<DikcizSuggestionStripView.Entry>? = null
    var reserveSuggestionsHeight: Boolean = false

    private var suppressSuggestionRender: Boolean = false

    var suggestionEntries: List<DikcizSuggestionStripView.Entry> = emptyList()
        set(value) {
            val changed = field != value
            field = value
            suggestionStrip.setEntries(value)
            if (changed && isOpen && !suppressSuggestionRender) {
                renderCurrentState(scrollToTop = false)
            }
        }

    /** Opted-in Suggested entries are on the browse list right now. */
    val suggestionsVisible: Boolean
        get() = suggestionsRowItem() != null && suggestionEntries.isNotEmpty()

    /** Pre-populate suggestions before the drawer becomes visible (no jump). */
    fun primeSuggestionsBeforeOpen(entries: List<DikcizSuggestionStripView.Entry>) {
        pendingSuggestionEntries = null
        suggestionEntries = entries
        suggestionsLockedForOpen = entries.isNotEmpty()
    }

    /**
     * Async metadata arrival while open: if the reserved row is already filled
     * for this opening, or no space was reserved, stash for the NEXT opening so
     * nothing jumps under the user's finger. An empty reserved row fills in
     * place without shifting anything below it.
     */
    fun onAsyncSuggestionsArrived(entries: List<DikcizSuggestionStripView.Entry>) {
        if (suggestionsLockedForOpen || (isOpen && !reserveSuggestionsHeight)) {
            pendingSuggestionEntries = entries
            return
        }
        suggestionEntries = entries
        suggestionsLockedForOpen = true
    }

    fun applyDrawerConfiguration(config: DikcizDrawerConfiguration) {
        val changed = drawerConfig != config
        drawerConfig = config
        if (changed && isOpen) {
            renderCurrentState(scrollToTop = false)
        }
    }

    /** Rank the app currently holds in the visible list, -1 if absent. */
    fun rankOf(application: DikcizLaunchableApp): Int =
        querySession.visibleApps.indexOfFirst { it.component == application.component }

    val currentQuery: String
        get() = searchInput.text?.toString().orEmpty()

    val displayedApplications: List<DikcizLaunchableApp>
        get() = applications

    val isOpen: Boolean
        get() = visibility == View.VISIBLE

    init {
        isClickable = true
        isFocusableInTouchMode = true
        // Takes taps from Home below; its letters stay TalkBack's headings (PL-10.2).
        DikcizAccessibilityActions.quiet(this)
        ViewCompat.setAccessibilityPaneTitle(
            this,
            context.getString(R.string.dikciz_app_drawer_title),
        )
        ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
            imeShownByInsets =
                insets.isVisible(WindowInsetsCompat.Type.ime())
            ViewCompat.onApplyWindowInsets(view, insets)
        }
        styled { setBackgroundColor(it.background) }
        visibility = View.GONE

        val title = TextView(context).apply {
            text = context.getString(R.string.dikciz_app_drawer_title)
        }.styled { applyUiType(UiTypeRole.Title, color = it.onSurface) }

        countView = TextView(context).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setSingleLine()
        }.styled { applyUiType(UiTypeRole.Body, color = it.onSurfaceMuted) }

        val titleColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(title)
            addView(countView)
        }

        closeButton = iconButton(UiIcon.Close.drawableRes).styled {
            applyIconRoles(it)
        }.apply {
            contentDescription = context.getString(R.string.dikciz_app_drawer_close)
            setOnClickListener { onCloseRequested?.invoke() }
        }

        val header = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            orientation = LinearLayout.HORIZONTAL
            addView(
                titleColumn,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            val touchPx = uiDp(UiSize.TOUCH_TARGET_DP)
            addView(closeButton, LinearLayout.LayoutParams(touchPx, touchPx))
        }

        searchInput = EditText(context).apply {
            background = null
            contentDescription = context.getString(R.string.dikciz_app_drawer_search)
            hint = context.getString(R.string.dikciz_drawer_search_hint)
            imeOptions = EditorInfo.IME_ACTION_GO
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            gravity = Gravity.CENTER_VERTICAL
            minHeight = uiDp(UiSize.TOUCH_TARGET_DP)
            setPadding(0, 0, 0, 0)
            setSingleLine()
            setOnEditorActionListener { _, actionId, event ->
                when {
                    // A hardware Enter reports key down, repeats and key
                    // up here; only the first key down launches.
                    event != null && (
                        event.action != KeyEvent.ACTION_DOWN || event.repeatCount > 0
                        ) -> true
                    actionId == EditorInfo.IME_ACTION_GO ||
                        actionId == EditorInfo.IME_ACTION_SEARCH ||
                        actionId == EditorInfo.IME_ACTION_DONE ||
                        actionId == EditorInfo.IME_NULL ||
                        event?.keyCode == KeyEvent.KEYCODE_ENTER -> launchFirstResult()
                    else -> false
                }
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(
                    value: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int,
                ) = Unit

                override fun onTextChanged(
                    value: CharSequence?,
                    start: Int,
                    before: Int,
                    count: Int,
                ) {
                    // DW-4: close() clearing the field must not
                    // rebuild browse under the closing drawer.
                    if (!suppressQueryUpdates) {
                        applyQuery(value?.toString().orEmpty())
                    }
                }

                override fun afterTextChanged(value: Editable?) = Unit
            })
        }.styled {
            applyUiType(UiTypeRole.Row, color = it.onSurface)
            setHintTextColor(it.onSurfaceMuted)
        }

        clearSearchButton = iconButton(UiIcon.Close.drawableRes).styled {
            applyIconRoles(it)
        }.apply {
            contentDescription = context.getString(R.string.dikciz_app_drawer_search_clear)
            visibility = View.GONE
            setOnClickListener { clearSearch() }
        }

        val searchField = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            orientation = LinearLayout.HORIZONTAL
            val padH = uiDp(SEARCH_HORIZONTAL_PADDING_DP)
            setPadding(padH, 0, padH, 0)
            addView(
                ImageView(context).apply {
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    setImageResource(UiIcon.Search.drawableRes)
                }.styled {
                    imageTintList = ColorStateList.valueOf(it.onSurfaceMuted)
                },
                LinearLayout.LayoutParams(
                    uiDp(SEARCH_ICON_SIZE_DP),
                    uiDp(SEARCH_ICON_SIZE_DP),
                ),
            )
            addView(
                searchInput,
                LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    1f,
                ).apply {
                    marginStart = uiDp(SEARCH_ICON_GAP_DP)
                    marginEnd = uiDp(SEARCH_ICON_GAP_DP)
                },
            )
            val touchPx = uiDp(UiSize.TOUCH_TARGET_DP)
            addView(clearSearchButton, LinearLayout.LayoutParams(touchPx, touchPx))
        }.styled { background = uiSearchFieldDrawable() }

        primaryChipsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        scopesChipsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        scopesChipsScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            addView(scopesChipsRow)
            bleedToScreenEdge()
        }
        rebuildChips()
        paletteStyles.add { rebuildChips() }

        // Hidden semantic anchor keeping SEMANTIC_DRAWER_EMPTY & UiTintTest intact.
        emptyStateView = TextView(context).apply {
            text = context.getString(R.string.dikciz_app_drawer_empty)
            contentDescription = text
            visibility = View.GONE
        }.styled { applyUiType(UiTypeRole.Body, color = it.onSurface) }

        adapter = DrawerAdapter(
            DrawerAdapterCallbacks(
                iconProvider = { app, sizePx -> iconProvider?.invoke(app, sizePx) },
                onAppClick = { app -> onLaunchRequested?.invoke(app) },
                onAppLongClick = { app, anchor -> onActionsRequested?.invoke(app, anchor) },
                onAppBound = { app, row, overflow -> onRowBound?.invoke(app, row, overflow) },
                onShowAllClick = { expandShowAll() },
                onProviderClick = { result ->
                    onProviderResultRequested?.invoke(result, currentQuery)
                },
                onProviderLongClick = { result, anchor ->
                    onProviderHoldRequested?.invoke(result, anchor)
                },
                onClearSearchClick = { clearSearch() },
                onWorkPauseClick = { onWorkPauseRequested?.invoke() },
                onSectionToggle = ::toggleSection,
                onSectionLongClick = ::holdSection,
                onSectionBound = { key, header -> onSectionBound?.invoke(key, header) },
                onSuggestCategoriesClick = {
                    onSuggestCategoriesRequested?.invoke()
                },
                suggestionsStripProvider = { suggestionStrip },
                onSuggestionsRowChanged = {
                    onSuggestionsRowChanged?.invoke()
                },
            ),
        )

        layoutManager = GridLayoutManager(context, DrawerLayoutSpec.DEFAULT_GRID_COLUMNS).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int): Int =
                    adapter.spanSize(position, spanCount)
            }
        }

        recyclerView = RecyclerView(context).apply {
            layoutManager = this@DikcizAppDrawerView.layoutManager
            adapter = this@DikcizAppDrawerView.adapter
            itemAnimator = null
            clipToPadding = false
            isVerticalScrollBarEnabled = true
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrollStateChanged(list: RecyclerView, newState: Int) {
                    if (newState != RecyclerView.SCROLL_STATE_IDLE) {
                        jumpedSection = null
                    }
                    if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                        hideKeyboard()
                    }
                }

                override fun onScrolled(list: RecyclerView, dx: Int, dy: Int) {
                    // A jump reports no distance, from inside layout.
                    if (dy == 0) list.post { followActiveSection() } else followActiveSection()
                }
            })
        }

        letterBar = DrawerLetterBar(context).apply {
            visibility = View.GONE
        }.styled { applyPalette() }

        letterBubble = DrawerLetterBubble(context).styled { applyPalette() }

        letterBar.onLetterSelected = { letter, centerY ->
            browseSectionPositions[letter]?.let { position ->
                layoutManager.scrollToPositionWithOffset(position, 0)
            }
            letterBubble.showLetter(letter, centerY, recyclerView.height)
        }
        letterBar.onScrubFinished = { letterBubble.hideBubble() }

        val listArea = FrameLayout(context).apply {
            addView(
                recyclerView,
                LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            addView(
                letterBar,
                LayoutParams(
                    uiDp(UiSize.TOUCH_TARGET_DP),
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Gravity.END,
                ),
            )
            val bubblePx = uiDp(DrawerLetterBubble.BUBBLE_SIZE_DP)
            addView(
                letterBubble,
                LayoutParams(bubblePx, bubblePx, Gravity.END or Gravity.TOP).apply {
                    marginEnd = uiDp(LETTER_BUBBLE_END_MARGIN_DP)
                },
            )
            addView(
                emptyStateView,
                LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER,
                ),
            )
        }

        primaryChipsScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(primaryChipsRow)
            bleedToScreenEdge()
        }

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = uiDp(CONTENT_PADDING_DP)
            setPadding(pad, pad, pad, 0)
            addView(header)
            addView(
                searchField,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    uiDp(SEARCH_FIELD_HEIGHT_DP),
                ).apply { topMargin = uiDp(SEARCH_FIELD_TOP_MARGIN_DP) },
            )
            addView(
                primaryChipsScroll,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    topMargin = uiDp(CHIPS_TOP_MARGIN_DP)
                    marginEnd = -uiDp(CONTENT_PADDING_DP)
                },
            )
            addView(
                scopesChipsScroll,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    topMargin = uiDp(4)
                    marginEnd = -uiDp(CONTENT_PADDING_DP)
                },
            )
            addView(
                listArea,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    0,
                    1f,
                ).apply {
                    topMargin = uiDp(LIST_TOP_MARGIN_DP)
                    // To the screen edge: the letter bar gets its
                    // own lane instead of covering row buttons.
                    marginEnd = -uiDp(CONTENT_PADDING_DP)
                },
            )
            clipToPadding = false
        }
        addView(
            content,
            LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && w != oldw && isOpen) {
            renderCurrentState(scrollToTop = false)
        }
    }

    /** DW-3: explicit search (top bar / openSearch) for this opening. */
    private var focusSearchOnOpen: Boolean = false

    fun open(
        loadedApplications: List<DikcizLaunchableApp>,
        initialQuery: String? = null,
        entrance: DrawerEntrance = DrawerEntrance.Instant,
        focusSearch: Boolean = false,
    ) {
        focusSearchOnOpen = focusSearch
        // DW-9: freeze sort + organisation for this opening.
        frozenOrganization = drawerOrganization
        frozenSortInputs = currentSortInputs()
        applications = loadedApplications
        querySession.reset()
        providerQuery = null
        providersLoading = false
        scopesExpanded = false
        selectedChip = DrawerChip.All
        scopeChipState = null
        isClosing = false
        dismissDragging = false
        keyboardHiddenByDrag = false
        pastCommitPoint = false
        jumpedSection = null
        activeSection = null
        slide.reset()
        // Apply any suggestions stashed during the previous opening before visible.
        pendingSuggestionEntries?.let { stashed ->
            pendingSuggestionEntries = null
            suggestionEntries = stashed
            suggestionsLockedForOpen = stashed.isNotEmpty()
        }
        val startQuery = initialQuery.orEmpty()
        if (currentQuery != startQuery) {
            searchInput.setText(startQuery)
            searchInput.setSelection(startQuery.length)
        }
        visibility = View.VISIBLE
        bringToFront()
        rebuildChips()
        applyQuery(startQuery)
        // Focus now so hardware typing lands in the field; the
        // soft keyboard comes once the list has arrived.
        if (entrance != DrawerEntrance.Finger && wantsKeyboard()) {
            searchInput.requestFocus()
        }
        when (entrance) {
            DrawerEntrance.Instant -> arrived()
            DrawerEntrance.Tap -> {
                slide.dragTo(0f)
                slide.play(open = true, onEnd = ::arrived)
            }
            DrawerEntrance.Finger -> slide.dragTo(0f)
        }
    }

    private fun wantsKeyboard(): Boolean =
        focusSearchOnOpen || drawerConfig.openKeyboard ||
            currentQuery.isNotEmpty()

    /** Explicit search asked again while already open. */
    fun focusSearchField() {
        if (!isOpen || isClosing) return
        focusSearchOnOpen = true
        showKeyboard()
    }

    private fun arrived() {
        if (!wantsKeyboard()) return
        searchInput.requestFocus()
        searchInput.post {
            if (isOpen && !isClosing && wantsKeyboard()) showKeyboard()
        }
    }

    private fun showKeyboard() {
        searchInput.requestFocus()
        imeRequestedAtMs = SystemClock.elapsedRealtime()
        context.getSystemService(InputMethodManager::class.java)
            ?.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT)
    }

    fun hideKeyboard() {
        imeRequestedAtMs = 0L
        context.getSystemService(InputMethodManager::class.java)
            ?.hideSoftInputFromWindow(windowToken, 0)
    }

    /** Live IME, or the request-lag window right after asking. */
    internal fun isImeActive(): Boolean =
        keyboardVisible() || imeShownByInsets ||
            (searchInput.isFocused && imeRequestedAtMs != 0L &&
                SystemClock.elapsedRealtime() - imeRequestedAtMs <
                IME_REQUEST_LAG_MS)

    /** First Back (4.3): put the keyboard away, keep the list. */
    fun hideKeyboardIfShown(): Boolean {
        if (!isOpen || isClosing || !isImeActive()) return false
        hideKeyboard()
        searchInput.clearFocus()
        return true
    }

    private fun currentBackState(): DrawerBackState = DrawerBackState(
        isClosing = isClosing,
        // DW-11 wires the gesture filter; DW-10 the category item.
        gestureFilterOpen = false,
        imeVisible = isImeActive(),
        hasQuery = currentQuery.isNotEmpty(),
        scopesExpanded = scopesExpanded,
        hasOpenedCategoryItem = false,
        hasActiveFilter = selectedChip != DrawerChip.All,
    )

    /** Predictive Back peek only when Back will close the drawer. */
    fun willCloseOnBack(): Boolean =
        isOpen && DrawerBackPolicy.willCloseDrawer(currentBackState())

    /**
     * DW-4: execute one hierarchical Back step. Every layer
     * except [DrawerBackAction.CloseDrawer] is handled here;
     * closing is the host's (animated), so it is only reported.
     */
    fun handleBackStep(): DrawerBackAction {
        if (!isOpen) return DrawerBackAction.Ignore
        val action = DrawerBackPolicy.resolve(currentBackState())
        when (action) {
            DrawerBackAction.Ignore,
            DrawerBackAction.CloseDrawer,
            // Not reachable until DW-11/DW-10 raise their layers.
            DrawerBackAction.DismissGestureFilter,
            DrawerBackAction.CloseCategoryItem,
            -> Unit
            DrawerBackAction.HideKeyboard -> {
                hideKeyboard()
                searchInput.clearFocus()
            }
            DrawerBackAction.ClearQuery -> clearSearch()
            DrawerBackAction.CollapseScopes -> {
                scopesExpanded = false
                scopeChipState = null
                updateChipSelection()
            }
            DrawerBackAction.ClearFilter -> {
                selectChip(DrawerChip.All)
                clearScope()
            }
        }
        return action
    }

    // ---- Finger-following open (4.3) ----

    /** [travel] pixels the finger has moved upward past touch slop. */
    fun dragOpen(travel: Float) {
        if (!isOpen || isClosing) return
        val fraction = DrawerDragRules.fraction(travel, slide.travelPixels())
        buzzAtCommitPoint(fraction)
        slide.dragTo(fraction)
    }

    /**
     * The finger lifted: finish opening, or go back. [done]
     * reports which once the list has stopped.
     */
    fun releaseOpen(
        travel: Float,
        velocityPixelsPerSecond: Float,
        done: (Boolean) -> Unit,
    ) {
        if (!isOpen || isClosing) return
        dragOpen(travel)
        val opens = DrawerDragRules.commits(
            slide.progress,
            velocityPixelsPerSecond / density(),
        )
        isClosing = !opens
        slide.settle(opens, velocityPixelsPerSecond) {
            isClosing = false
            if (opens) arrived()
            done(opens)
        }
    }

    /** Button, Back: the same movement, run backwards. */
    fun slideClosed(done: () -> Unit) {
        if (!isOpen || isClosing) return
        isClosing = true
        hideKeyboard()
        slide.play(open = false) {
            isClosing = false
            done()
        }
    }

    /** Predictive Back: the list leans out with the gesture. */
    fun setBackProgress(progress: Float) {
        if (!willCloseOnBack() || UiMotion.reducedMotion(context)) {
            return
        }
        slide.dragTo(1f - BACK_PEEK_FRACTION * progress.coerceIn(0f, 1f))
    }

    fun cancelBackProgress() {
        if (!isOpen || isClosing || slide.progress >= 1f) return
        slide.settle(open = true, velocityPixelsPerSecond = 0f) {}
    }

    private fun buzzAtCommitPoint(fraction: Float) {
        val past = fraction >= DrawerDragRules.COMMIT_FRACTION
        if (past && !pastCommitPoint) {
            UiHaptics.perform(this, UiHaptic.LimitReached)
        }
        pastCommitPoint = past
    }

    private fun density(): Float =
        resources.displayMetrics.density.takeIf { it > 0f } ?: 1f

    fun clearSearch() {
        if (searchInput.text?.isNotEmpty() == true) {
            searchInput.setText(EMPTY_QUERY)
        }
    }

    /** A hardware key typed while the field did not have focus. */
    fun typeText(text: CharSequence) {
        if (!isOpen || isClosing) return
        searchInput.requestFocus()
        searchInput.append(text)
        searchInput.setSelection(searchInput.text.length)
    }

    /** Category chip sources for the drawer (4.5). */
    fun setChipSources(
        newCategories: List<DrawerCategory>,
        hasContacts: Boolean,
    ) {
        if (categories == newCategories && contactsAvailable == hasContacts) return
        categories = newCategories
        contactsAvailable = hasContacts
        if (!isOpen) return
        val kept = DrawerChips.chips(applications, categories, contactsAvailable)
            .firstOrNull { it.key == selectedChip.key }
        val changed = kept != selectedChip
        selectedChip = kept ?: DrawerChip.All
        val wasGrouped = groupedSectionPositions.isNotEmpty()
        rebuildChips()
        if (changed) {
            restartQuery()
        } else if (groupedChips || wasGrouped) {
            renderCurrentState(scrollToTop = false)
        }
    }

    /** Takes the saved choice; turning grouping on leaves any filter chip. */
    fun applyBrowseMode(mode: DrawerBrowseMode) {
        if (browseMode == mode) return
        browseMode = mode
        if (!isOpen) return
        val leavesFilter = mode == DrawerBrowseMode.Grouped && selectedChip != DrawerChip.All
        if (leavesFilter) selectedChip = DrawerChip.All
        rebuildChips()
        if (leavesFilter) restartQuery() else renderCurrentState(scrollToTop = true)
    }

    private fun toggleSection(sectionKey: String) {
        collapsedSections = if (sectionKey in collapsedSections) {
            collapsedSections - sectionKey
        } else {
            collapsedSections + sectionKey
        }
        jumpedSection = null
        onCollapsedSectionsChanged?.invoke(collapsedSections)
        renderCurrentState(scrollToTop = false)
    }

    private fun holdSection(sectionKey: String, header: View) {
        val category = categories.firstOrNull { DrawerChip.Category(it).key == sectionKey }
            ?: return
        onCategoryHold?.invoke(category, header)
    }

    /**
     * A section chip while grouped: go to its header. While
     * searching, or for a category with no listed app, the chip
     * filters the list as it does in A–Z.
     */
    private fun openSection(chip: DrawerChip) {
        if (currentQuery.isNotBlank() || chip.key !in groupedSectionKeys) {
            selectChip(chip)
            return
        }
        if (selectedChip != DrawerChip.All) selectChip(DrawerChip.All)
        val position = groupedSectionPositions[chip.key] ?: return
        hideKeyboard()
        jumpedSection = chip.key
        layoutManager.scrollToPositionWithOffset(position, 0)
        activeSection = chip.key
        updateChipSelection()
        revealChip(chip.key)
    }

    private fun followActiveSection() {
        if (groupedSectionPositions.isEmpty()) return
        val section = jumpedSection ?: DrawerBrowsePlanner.sectionAt(
            groupedSectionPositions,
            layoutManager.findFirstVisibleItemPosition(),
        ) ?: return
        if (section == activeSection) return
        activeSection = section
        updateChipSelection()
        revealChip(section)
    }

    /** Brings the lit chip into the chip row's visible part. */
    private fun revealChip(key: String) {
        val chip = chipViews[key] ?: return
        val width = primaryChipsScroll.width
        if (width <= 0 || chip.width <= 0) return
        val start = primaryChipsRow.left + chip.left
        val end = primaryChipsRow.left + chip.right
        if (start < primaryChipsScroll.scrollX) {
            primaryChipsScroll.scrollTo(start, 0)
        } else if (end > primaryChipsScroll.scrollX + width) {
            primaryChipsScroll.scrollTo(end - width, 0)
        }
    }

    fun selectChip(chip: DrawerChip) {
        selectedChip = chip
        updateChipSelection()
        restartQuery()
    }

    private fun restartQuery() {
        querySession.reset()
        providerQuery = null
        applyQuery(currentQuery)
    }

    private fun chipApplications(
        source: List<DikcizLaunchableApp>,
    ): List<DikcizLaunchableApp> {
        // A typed group (g:, in:, tag:) chooses on its own.
        return DrawerChips.filter(source, selectedChip, categories)
    }

    fun removePackage(packageName: String, userSerialNumber: Long) {
        applications = applications.withoutPackageCopy(
            packageName,
            userSerialNumber,
            packageOf = { it.component.packageName },
            serialOf = { it.userSerialNumber },
        )
        hiddenApplications = hiddenApplications.withoutPackageCopy(
            packageName,
            userSerialNumber,
            packageOf = { it.component.packageName },
            serialOf = { it.userSerialNumber },
        )
        querySession.removePackage(packageName, userSerialNumber)
        if (isOpen) rebuildChips()
        if (userSerialNumber == AppTargetKey.PERSONAL_USER_SERIAL) {
            suppressSuggestionRender = true
            try {
                suggestionEntries = suggestionEntries.withoutPackage(packageName) {
                    dikcizComponentKeyPackage(it.key)
                }
            } finally {
                suppressSuggestionRender = false
            }
            catalogAliasesByPackage = catalogAliasesByPackage - packageName
            newInstallDecayByPackage = newInstallDecayByPackage - packageName
            frecencyScores = frecencyScores - packageName
        }
        if (isOpen) {
            renderCurrentState(scrollToTop = false)
        }
    }

    fun hideProviderFromCurrentResults(providerId: String) {
        if (querySession.hideProvider(providerId) && isOpen) {
            renderCurrentState(scrollToTop = false)
        }
    }

    fun close() {
        suppressQueryUpdates = true
        try {
            clearSearch()
        } finally {
            suppressQueryUpdates = false
        }
        slide.reset()
        isClosing = false
        dismissDragging = false
        keyboardHiddenByDrag = false
        hideKeyboard()
        visibility = View.GONE
        applications = emptyList()
        hiddenApplications = emptyList()
        selectedChip = DrawerChip.All
        scopeChipState = null
        querySession.reset()
        browseSectionPositions = emptyMap()
        groupedSectionPositions = emptyMap()
        activeSection = null
        jumpedSection = null
        providerGeneration += 1
        providerQuery = null
        providersLoading = false
        frecencyScores = emptyMap()
        frecencyPins = emptyMap()
        catalogAliasesByPackage = emptyMap()
        newInstallDecayByPackage = emptyMap()
        suggestionsLockedForOpen = false
        pendingSuggestionEntries = null
        suppressSuggestionRender = true
        try {
            suggestionEntries = emptyList()
        } finally {
            suppressSuggestionRender = false
        }
        focusSearchOnOpen = false
        letterBubble.hideBubble()
        adapter.submitItems(emptyList())
    }

    // ---- Swipe down to close: the open movement, reversed ----

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (isClosing) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dismissDownX = event.rawX
                dismissDownY = event.rawY
                dismissDragging = false
                dismissStartedAtListTop = isListAtTop() ||
                    event.y < listTopInDrawer()
                dismissVelocity?.recycle()
                dismissVelocity = VelocityTracker.obtain()
                trackDismiss(event)
            }
            MotionEvent.ACTION_MOVE -> if (claimDismissDrag(event)) return true
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dismissStartedAtListTop = false
            }
        }
        return dismissDragging
    }

    private fun claimDismissDrag(event: MotionEvent): Boolean {
        trackDismiss(event)
        val claimed = !dismissDragging && DikcizDrawerDismiss.shouldIntercept(
            dismissStartedAtListTop,
            event.rawX - dismissDownX,
            event.rawY - dismissDownY,
            ViewConfiguration.get(context).scaledTouchSlop,
        )
        if (claimed) beginDismissDrag()
        return claimed
    }

    private fun beginDismissDrag() {
        dismissDragging = true
        pastCommitPoint = false
        parent?.requestDisallowInterceptTouchEvent(true)
        keyboardHiddenByDrag = keyboardVisible()
        hideKeyboard()
    }

    private fun trackDismiss(event: MotionEvent) {
        // The view moves under the finger: track screen space.
        val screen = MotionEvent.obtain(event)
        screen.offsetLocation(event.rawX - event.x, event.rawY - event.y)
        dismissVelocity?.addMovement(screen)
        screen.recycle()
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!dismissDragging) {
            // No child took the finger (the header): intercept
            // is not asked again, so the claim happens here.
            if (event.actionMasked == MotionEvent.ACTION_MOVE) {
                claimDismissDrag(event)
            }
            return super.onTouchEvent(event)
        }
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        val travel = (event.rawY - dismissDownY - slop).coerceAtLeast(0f)
        val fraction = DrawerDragRules.fraction(travel, slide.travelPixels())
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                trackDismiss(event)
                buzzAtCommitPoint(fraction)
                slide.dragTo(1f - fraction)
            }
            MotionEvent.ACTION_UP -> {
                trackDismiss(event)
                performClick()
                val downward = dismissVelocity?.let { tracker ->
                    tracker.computeCurrentVelocity(VELOCITY_UNITS_PER_SECOND)
                    tracker.yVelocity
                } ?: 0f
                slide.dragTo(1f - fraction)
                finishDismissDrag(
                    closes = DrawerDragRules.commits(fraction, downward / density()),
                    upwardVelocity = -downward,
                )
            }
            MotionEvent.ACTION_CANCEL -> finishDismissDrag(false, 0f)
        }
        return true
    }

    private fun finishDismissDrag(closes: Boolean, upwardVelocity: Float) {
        dismissDragging = false
        isClosing = closes
        val restoreKeyboard = keyboardHiddenByDrag
        keyboardHiddenByDrag = false
        slide.settle(!closes, upwardVelocity) {
            isClosing = false
            if (closes) {
                onDismissedByGesture?.invoke()
            } else if (restoreKeyboard) {
                showKeyboard()
            }
        }
    }

    // ---- Hardware keys (4.6) ----

    private val consumedKeys = mutableSetOf<Int>()

    /**
     * Escape clears the search, then closes. With the search
     * field focused the arrows move the marked row (Enter
     * launches it, through the field's editor action).
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && handleKey(event.keyCode)) {
            consumedKeys.add(event.keyCode)
            return true
        }
        if (event.action == KeyEvent.ACTION_UP && consumedKeys.remove(event.keyCode)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /**
     * Escape walks the same hierarchy as Back (DW-4); while
     * closing it is a consumed no-op, never a fall-through.
     */
    fun handleEscape(): Boolean {
        if (!isOpen) return false
        if (handleBackStep() == DrawerBackAction.CloseDrawer) {
            onCloseRequested?.invoke()
        }
        return true
    }

    private fun handleKey(keyCode: Int): Boolean {
        if (!isOpen) return false
        if (keyCode == KeyEvent.KEYCODE_ESCAPE) return handleEscape()
        if (isClosing) return false
        if (!searchInput.isFocused) return false
        val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
        // Left and right belong to the text cursor once there is text.
        val sideways = currentQuery.isEmpty() && lastEffectiveLayout.columns > 1
        val move = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> DrawerMarkNavigation.Move.Up
            KeyEvent.KEYCODE_DPAD_DOWN -> DrawerMarkNavigation.Move.Down
            KeyEvent.KEYCODE_DPAD_LEFT -> if (!sideways) {
                return false
            } else if (rtl) {
                DrawerMarkNavigation.Move.Next
            } else {
                DrawerMarkNavigation.Move.Previous
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (!sideways) {
                return false
            } else if (rtl) {
                DrawerMarkNavigation.Move.Previous
            } else {
                DrawerMarkNavigation.Move.Next
            }
            else -> return false
        }
        moveMark(move)
        return true
    }

    private fun moveMark(move: DrawerMarkNavigation.Move) {
        val items = adapter.items
        val target = DrawerMarkNavigation.target(
            items,
            lastEffectiveLayout.columns,
            adapter.markedPosition,
            move,
        )
        if (target !in items.indices) return
        adapter.setMarked(target)
        recyclerView.scrollToPosition(target)
    }

    internal val markedItem: DrawerItem?
        get() = adapter.items.getOrNull(adapter.markedPosition)

    internal fun isListAtTop(): Boolean {
        if (recyclerView.visibility != View.VISIBLE) return true
        return !recyclerView.canScrollVertically(-1)
    }

    private fun listTopInDrawer(): Int {
        var top = 0
        var view: View = recyclerView
        while (view !== this) {
            top += view.top
            view = view.parent as? View ?: break
        }
        return top
    }

    fun visibleApplication(index: Int): DikcizLaunchableApp? =
        querySession.visibleApps.getOrNull(index)

    private fun currentInputs(): DrawerSearchInputs = DrawerSearchInputs(
        frecencyScores = frecencyScores,
        frecencyPins = frecencyPins,
        contextByPackage = contextByPackage,
        searchAliases = searchAliases,
        groupMembersByPackage = groupMembersByPackage,
        extraTextByPackage = extraTextByPackage,
        catalogAliasesByPackage = catalogAliasesByPackage,
        newInstallDecayByPackage = newInstallDecayByPackage,
        searchPriorSnapshot = searchPriorSnapshot,
        newAppPackages = newAppPackages,
        providerNamesById = providerNamesById,
    )

    private fun drawerCopy(): DrawerCopy = DrawerCopy(
        work = context.getString(R.string.dikciz_drawer_label_work),
        hidden = context.getString(R.string.dikciz_drawer_label_hidden),
        newMark = context.getString(R.string.dikciz_drawer_badge_new),
        categoryFormat = { title ->
            context.getString(R.string.dikciz_drawer_label_category, title)
        },
        yourNameForFormat = { original ->
            context.getString(R.string.dikciz_drawer_label_your_name_for, original)
        },
        alsoCalledFormat = { alias ->
            context.getString(R.string.dikciz_drawer_label_also_called, alias)
        },
    )

    private fun applyQuery(typed: String) {
        updateChipSelection()
        val query = DrawerChips.effectiveQuery(typed, selectedChip)
        val syncProviders = if (query.isBlank()) {
            emptyList()
        } else {
            syncExactProviderLookup?.invoke(query).orEmpty()
        }
        val queryChanged = querySession.onQuery(
            query = query,
            applications = chipApplications(applications),
            hiddenApplications = chipApplications(hiddenApplications),
            inputs = currentInputs(),
            initialProviders = syncProviders,
        )
        if (query.isBlank()) {
            providerGeneration += 1
            providerQuery = null
            providersLoading = false
        } else if (query != providerQuery) {
            providerQuery = query
            val generation = ++providerGeneration
            val provider = providerResultsProvider
            if (provider != null) {
                providersLoading = true
                val executor = providerExecutor
                    ?: Executors.newSingleThreadExecutor { runnable ->
                        Thread(runnable, "dikciz-drawer-providers").apply {
                            isDaemon = true
                        }
                    }.also { providerExecutor = it }
                executor.execute {
                    if (generation != providerGeneration) return@execute
                    val results = runCatching { provider(query) }
                        .getOrNull().orEmpty()
                    post {
                        if (generation != providerGeneration ||
                            !isOpen || currentQuery != typed
                        ) {
                            return@post
                        }
                        providersLoading = false
                        querySession.onLateProviders(query, results, providerNamesById)
                        renderCurrentState(scrollToTop = false)
                    }
                }
            } else {
                providersLoading = false
            }
        }
        if (queryChanged || isOpen) {
            renderCurrentState(scrollToTop = queryChanged)
        }
    }

    private fun expandShowAll() {
        if (querySession.expandAll()) {
            renderCurrentState(scrollToTop = false)
        }
    }

    /** IME Go / Enter launches the marked or first actionable row always. */
    private fun launchFirstResult(): Boolean {
        val items = adapter.items
        val marked = adapter.markedPosition
            .takeIf { it in items.indices && items[it].actionable }
            ?.let { items[it] }
        val target = marked ?: items.firstOrNull { it.actionable } ?: return false
        val row = recyclerView.findViewHolderForAdapterPosition(items.indexOf(target))?.itemView
            ?: return activateItem(target)
        return DikcizOpeningOrigin.from(row) { activateItem(target) }
    }

    private fun activateItem(item: DrawerItem): Boolean = when (item) {
        is DrawerItem.AppEntry -> {
            onLaunchRequested?.invoke(item.app)
            true
        }
        is DrawerItem.ProviderEntry -> {
            onProviderResultRequested?.invoke(item.result, currentQuery)
            true
        }
        is DrawerItem.ShowAllRow -> {
            expandShowAll()
            true
        }
        else -> false
    }

    private fun effectiveLayout(isSearching: Boolean): DrawerEffectiveLayout {
        return DrawerLayoutSpec.resolve(
            preference = drawerConfig.layout,
            availableWidthDp = usableGridWidthDp(),
            fontScale = resources.configuration.fontScale,
            isSearching = isSearching,
        )
    }

    private fun renderCurrentState(scrollToTop: Boolean) {
        val query = currentQuery
        val isSearching = query.isNotBlank()
        val layout = effectiveLayout(isSearching)
        lastEffectiveLayout = layout
        if (layoutManager.spanCount != layout.columns) {
            layoutManager.spanCount = layout.columns
        }
        val inputs = currentInputs()
        val copy = drawerCopy()
        var items: List<DrawerItem>
        var sectionPositions: Map<String, Int> = emptyMap()
        if (isSearching) {
            browseSectionPositions = emptyMap()
            letterBar.setLetters(emptyList())
            letterBubble.hideBubble()
            recyclerView.setPaddingRelative(0, 0, uiDp(CONTENT_PADDING_DP), 0)
            items = querySession.buildSearchItems(
                inputs = inputs,
                copy = copy,
                providersLoading = providersLoading,
                noAppMessage = chipName()?.let {
                    context.getString(
                        R.string.dikciz_drawer_chip_empty,
                        it,
                        query.trim(),
                    )
                },
            )
        } else if (
            DrawerBrowsePlanner.isGrouped(browseMode, applications, categories, selectedChip, query)
        ) {
            val plan = DrawerBrowsePlanner.build(
                applications = applications,
                categories = categories,
                isGrid = layout.isGrid,
                locale = Locale.getDefault(),
                inputs = inputs,
                copy = copy,
                titles = DrawerSectionTitles(
                    work = context.getString(R.string.dikciz_drawer_chip_work),
                    ungrouped = context.getString(R.string.dikciz_drawer_chip_ungrouped),
                ),
                collapsed = collapsedSections,
                workPauseRow = workState
                    ?.let { DrawerItem.WorkPauseRow(it.paused, it.hasHomeRole) },
                hasCategorySuggestions = hasCategorySuggestions,
                appSort = frozenOrganization.effectiveWithinCategorySort,
                categoryOrder = frozenOrganization.effectiveCategoryOrder,
                sortInputs = frozenSortInputs,
            )
            // Sections replace the letters, and take back their lane.
            browseSectionPositions = emptyMap()
            letterBar.setLetters(emptyList())
            letterBubble.hideBubble()
            recyclerView.setPaddingRelative(0, 0, uiDp(CONTENT_PADDING_DP), 0)
            alignSuggestions()
            sectionPositions = plan.sectionPositions
            items = plan.items
        } else {
            val (browseItems, sections) = DrawerQuerySession.buildBrowseItems(
                applications = chipApplications(applications),
                isGrid = layout.isGrid,
                locale = Locale.getDefault(),
                inputs = inputs,
                copy = copy,
                workPauseRow = workState
                    ?.takeIf { selectedChip == DrawerChip.Work }
                    ?.let { DrawerItem.WorkPauseRow(it.paused, it.hasHomeRole) },
                appSort = frozenOrganization.effectiveWithinCategorySort,
                sortInputs = frozenSortInputs,
                emptyMessage = when (selectedChip) {
                    DrawerChip.Contacts ->
                        context.getString(R.string.dikciz_drawer_contacts_hint)
                    is DrawerChip.Category -> chipName()?.let {
                        context.getString(R.string.dikciz_drawer_category_empty, it)
                    }
                    else -> null
                },
            )
            browseSectionPositions = sections
            val letters = sections.keys.toList()
            letterBar.setLetters(letters)
            val lane = if (letters.size >= 2) LETTER_BAR_LANE_DP else 0
            recyclerView.setPaddingRelative(0, 0, uiDp(CONTENT_PADDING_DP + lane), 0)
            alignSuggestions()
            items = browseItems
        }

        // DW-3: opted-in Suggested scrolls as the first browse row;
        // section/letter positions shift by that one row.
        suggestionsRowItem()?.let { row ->
            items = listOf(row) + items
            sectionPositions = sectionPositions.mapValues { it.value + 1 }
            browseSectionPositions =
                browseSectionPositions.mapValues { it.value + 1 }
        }

        val firstActionable = if (isSearching) {
            items.indexOfFirst { it.actionable }
        } else {
            RecyclerView.NO_POSITION
        }
        val marked = if (scrollToTop) {
            firstActionable
        } else if (sectionPositions.isNotEmpty()) {
            // Folding moves positions: the mark follows its row.
            val markedID = adapter.items.getOrNull(adapter.markedPosition)?.stableId
            items.indexOfFirst { it.actionable && it.stableId == markedID }
        } else {
            adapter.markedPosition.takeIf { it in items.indices && items[it].actionable }
                ?: firstActionable
        }
        adapter.submitItems(items, marked)
        if (scrollToTop) {
            layoutManager.scrollToPositionWithOffset(0, 0)
        }
        groupedSectionPositions = sectionPositions
        if (scrollToTop) jumpedSection = null
        jumpedSection = jumpedSection?.takeIf { it in sectionPositions }
        activeSection = jumpedSection
            ?: activeSection?.takeIf { !scrollToTop && it in sectionPositions }
            ?: sectionPositions.keys.firstOrNull()
        if (groupedChips) updateChipSelection()

        val appCount = querySession.visibleApps.size
        val providerCount = querySession.displayedProviders.size
        // Automation keeps the full total; people see apps (N1).
        val resultCount = appCount + providerCount
        countView.text = resources.getQuantityString(
            R.plurals.dikciz_app_drawer_count,
            appCount,
            appCount,
        )
        countView.visibility =
            if (isSearching && appCount == 0) View.INVISIBLE else View.VISIBLE
        clearSearchButton.visibility = if (query.isEmpty()) View.GONE else View.VISIBLE
        emptyStateView.text = if (isSearching) {
            context.getString(R.string.dikciz_drawer_no_app_matches, query.trim())
        } else {
            context.getString(R.string.dikciz_drawer_no_apps)
        }
        emptyStateView.contentDescription = emptyStateView.text
        onResultsRendered?.invoke(resultCount)
    }

    /** A6: Suggested cells sit on the grid's columns. */
    private fun alignSuggestions() {
        suggestionStrip.columns = DrawerLayoutSpec.gridColumns(
            usableGridWidthDp(),
            resources.configuration.fontScale,
        )
    }

    private fun usableGridWidthDp(): Int {
        val density = resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
        val widthPx = width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        return ((widthPx / density).toInt() - DrawerLayoutSpec.BROWSE_HORIZONTAL_INSET_DP)
            .coerceAtLeast(DrawerLayoutSpec.MIN_GRID_CELL_DP * DrawerLayoutSpec.MIN_GRID_COLUMNS)
    }

    private fun suggestionsRowItem(): DrawerItem.SuggestionsStripRow? {
        val showBand = isOpen &&
            drawerConfig.showSuggestions &&
            currentQuery.isBlank() &&
            selectedChip == DrawerChip.All &&
            (suggestionEntries.isNotEmpty() || reserveSuggestionsHeight)
        if (!showBand) return null
        return DrawerItem.SuggestionsStripRow(
            hasEntries = suggestionEntries.isNotEmpty(),
            reservedHeightPx = reservedSuggestedHeightPx(),
        )
    }

    private fun reservedSuggestedHeightPx(): Int {
        val density = resources.displayMetrics.density
        val fontScale = resources.configuration.fontScale
        val headingPx = uiTypeReservePx(UiTypeRole.Section, 1, density, fontScale)
        return headingPx + uiDp(SUGGESTED_STRIP_TOP_MARGIN_DP) +
            suggestionStrip.cellHeightPx()
    }

    private fun chipName(): String? = when (val chip = selectedChip) {
        DrawerChip.All -> null
        DrawerChip.Work -> context.getString(R.string.dikciz_drawer_chip_work)
        is DrawerChip.Category -> chip.category.title
        DrawerChip.Ungrouped ->
            context.getString(R.string.dikciz_drawer_chip_ungrouped)
        DrawerChip.Contacts ->
            context.getString(R.string.dikciz_drawer_chip_contacts)
    }

    /**
     * A–Z: All, Scopes, then Work, the categories, Ungrouped,
     * Contacts and New; category chips filter in place. Grouped:
     * the section chips jump to their headers instead, and All
     * shows only as the way back from a filter. The Grouped
     * switch leads whenever there is something to group. Only
     * the scope chips in the second row write a prefix.
     */
    private fun rebuildChips() {
        val focused = chipViews.entries.firstOrNull { it.value.isFocused }?.key
        primaryChipsRow.removeAllViews()
        chipViews.clear()
        chips = DrawerChips.chips(applications, categories, contactsAvailable)
        val groupable = DrawerBrowsePlanner.groupingAvailable(applications, categories)
        groupedChips = groupable && browseMode == DrawerBrowseMode.Grouped
        groupedSectionKeys = if (groupedChips) {
            DrawerBrowsePlanner.sectionKeys(applications, categories, workState != null)
        } else {
            emptySet()
        }
        if (groupable) addGroupedSwitchChip()
        if (groupedChips) addSectionChips() else addFilterChips()
        addChip(
            NEW_CHIP_KEY,
            context.getString(R.string.dikciz_drawer_chip_new),
            chipIcon(UiIcon.Add),
        ) { onNewCategoryRequested?.invoke() }.contentDescription =
            context.getString(R.string.dikciz_drawer_new_category_title)
        scopeChipState = null
        updateChipSelection()
        focused?.let { chipViews[it]?.requestFocus() }
        onChipsChanged?.invoke()
    }

    private fun addGroupedSwitchChip() {
        addChip(
            GROUPED_CHIP_KEY,
            context.getString(R.string.dikciz_drawer_chip_grouped),
        ) {
            onBrowseModeRequested?.invoke(
                if (browseMode == DrawerBrowseMode.Grouped) {
                    DrawerBrowseMode.Alphabetical
                } else {
                    DrawerBrowseMode.Grouped
                },
            )
        }.contentDescription =
            context.getString(R.string.dikciz_drawer_chip_grouped_description)
    }

    private fun addFilterChips() {
        chips.forEach { chip ->
            when (chip) {
                DrawerChip.All -> {
                    addAllChip()
                    addScopesChip()
                }
                DrawerChip.Work -> addWorkChip { selectChip(chip) }
                is DrawerChip.Category -> addCategoryChip(chip) { selectChip(chip) }
                DrawerChip.Ungrouped -> addUngroupedChip { selectChip(chip) }
                DrawerChip.Contacts -> addContactsChip { selectChip(chip) }
            }
        }
    }

    private fun addSectionChips() {
        addAllChip()
        if (DrawerChip.Work.key in groupedSectionKeys) {
            addWorkChip { openSection(DrawerChip.Work) }
        }
        categories.forEach { category ->
            val chip = DrawerChip.Category(category)
            addCategoryChip(chip) { openSection(chip) }
        }
        if (DrawerChip.Ungrouped.key in groupedSectionKeys) {
            addUngroupedChip { openSection(DrawerChip.Ungrouped) }
        }
        if (contactsAvailable) {
            addContactsChip {
                selectChip(
                    if (selectedChip == DrawerChip.Contacts) {
                        DrawerChip.All
                    } else {
                        DrawerChip.Contacts
                    },
                )
            }
        }
        addScopesChip()
    }

    private fun addAllChip() {
        addChip(
            DrawerChip.All.key,
            context.getString(R.string.dikciz_drawer_chip_all),
        ) {
            selectChip(DrawerChip.All)
            clearScope()
        }
    }

    private fun addScopesChip() {
        addChip(
            SCOPES_CHIP_KEY,
            context.getString(R.string.dikciz_drawer_chip_scopes),
        ) {
            scopesExpanded = !scopesExpanded
            scopeChipState = null
            updateChipSelection()
        }
    }

    private fun addWorkChip(onClick: () -> Unit) {
        addChip(
            DrawerChip.Work.key,
            context.getString(R.string.dikciz_drawer_chip_work),
            chipIcon(UiIcon.Work),
            onClick,
        )
    }

    private fun addCategoryChip(chip: DrawerChip.Category, onClick: () -> Unit) {
        val view = addChip(chip.key, chip.category.title, categoryIcon(chip.category), onClick)
        view.setOnLongClickListener {
            onCategoryHold?.invoke(chip.category, view)
            true
        }
        DikcizAccessibilityActions.installHoldAction(
            view,
            context.getString(R.string.dikciz_a11y_category_options),
        )
    }

    private fun addUngroupedChip(onClick: () -> Unit) {
        addChip(
            DrawerChip.Ungrouped.key,
            context.getString(R.string.dikciz_drawer_chip_ungrouped),
            onClick = onClick,
        )
    }

    private fun addContactsChip(onClick: () -> Unit) {
        addChip(
            DrawerChip.Contacts.key,
            context.getString(R.string.dikciz_drawer_chip_contacts),
            onClick = onClick,
        )
    }

    private fun addChip(
        key: String,
        label: String,
        icon: Drawable? = null,
        onClick: () -> Unit,
    ): UiChip {
        val chip = UiChip(context)
        chip.tag = ChipSpec(label, icon, onClick)
        chipViews[key] = chip
        primaryChipsRow.addView(
            chip,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = uiDp(CHIP_GAP_DP) },
        )
        return chip
    }

    private class ChipSpec(
        val label: String,
        val icon: Drawable?,
        val onClick: () -> Unit,
    )

    private fun styleChip(chip: UiChip, selected: Boolean) {
        val spec = chip.tag as? ChipSpec ?: return
        val description = chip.contentDescription
        chip.configure(label = spec.label, selected = selected, onClick = spec.onClick)
        chip.isSelected = selected
        if (spec.label != description && description != null) {
            chip.contentDescription = description
        }
        spec.icon?.let { icon ->
            chip.compoundDrawablePadding = uiDp(CHIP_ICON_GAP_DP)
            // Absolute slots by direction: relative ones resolve
            // only after attach and would miss the first frame.
            if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) {
                chip.setCompoundDrawables(null, null, icon, null)
            } else {
                chip.setCompoundDrawables(icon, null, null, null)
            }
        }
    }

    private fun chipIcon(icon: UiIcon): Drawable? =
        AppCompatResources.getDrawable(context, icon.drawableRes)
            ?.mutate()
            ?.apply {
                setTint(UiTheme.current.onSurface)
                setBounds(0, 0, uiDp(CHIP_ICON_DP), uiDp(CHIP_ICON_DP))
            }

    /** A category has no icon of its own: its first app stands in. */
    private fun categoryIcon(category: DrawerCategory): Drawable? {
        val member = applications.firstOrNull {
            it.serializedTargetKey in category.memberKeys
        } ?: return chipIcon(UiIcon.Category)
        val size = uiDp(CHIP_ICON_DP)
        return iconProvider?.invoke(member, size)?.apply {
            setBounds(0, 0, size, size)
        } ?: chipIcon(UiIcon.Category)
    }

    /**
     * Repaint only what changed. A typed g:/in:/tag: that
     * names a category lights its chip; the field is never
     * written to.
     */
    private fun updateChipSelection() {
        val scope = DikcizSearchGrammar.parse(currentQuery).scope
        val typed = DrawerChips.typedCategory(currentQuery, categories)
        if (groupedChips) {
            chipViews[DrawerChip.All.key]?.visibility =
                if (selectedChip == DrawerChip.All) View.GONE else View.VISIBLE
        }
        val selected = buildSet {
            typed?.let { add(DrawerChip.Category(it).key) }
            if (selectedChip != DrawerChip.All) {
                add(selectedChip.key)
            } else if (scope == null && typed == null) {
                add(activeSection?.takeIf { currentQuery.isBlank() } ?: DrawerChip.All.key)
            }
            if (scopesExpanded || scope != null) add(SCOPES_CHIP_KEY)
            if (browseMode == DrawerBrowseMode.Grouped) add(GROUPED_CHIP_KEY)
        }
        val previous = scopeChipState
        val state = Triple(scope, scopesExpanded, selected)
        if (state == previous) return
        val typedKey = typed?.let { DrawerChip.Category(it).key }
        val revealTyped = typedKey != null &&
            scopeChipState?.third?.contains(typedKey) != true
        scopeChipState = state
        chipViews.forEach { (key, chip) ->
            // Only what changed: scrolling moves one chip's light.
            if (previous == null || (key in selected) != (key in previous.third)) {
                styleChip(chip, key in selected)
            }
        }
        if (revealTyped) {
            chipViews[typedKey]?.let { chip ->
                chip.post {
                    chip.requestRectangleOnScreen(
                        android.graphics.Rect(0, 0, chip.width, chip.height),
                    )
                }
            }
        }
        // Rebuilding would drop focus from the scope row.
        if (previous == null || previous.first != scope || previous.second != scopesExpanded) {
            rebuildScopeChips(scope)
        }
    }

    private fun clearScope() {
        if (DikcizSearchGrammar.parse(currentQuery).scope != null) {
            applyScopePrefix("")
        }
    }

    private fun rebuildScopeChips(activeScope: DikcizSearchScope?) {
        val gap = uiDp(CHIP_GAP_DP)
        scopesChipsRow.removeAllViews()
        scopesChipsScroll.visibility = if (scopesExpanded) View.VISIBLE else View.GONE
        if (scopesExpanded) {
            val scopes = listOf(
                Triple(R.string.dikciz_drawer_scope_apps, "a:", DikcizSearchScope.Apps),
                Triple(R.string.dikciz_drawer_scope_groups, "g:", DikcizSearchScope.Groups),
                Triple(R.string.dikciz_drawer_scope_settings, "s:", DikcizSearchScope.Settings),
                Triple(R.string.dikciz_drawer_scope_actions, ">", DikcizSearchScope.Actions),
                Triple(R.string.dikciz_drawer_scope_files, "f:", DikcizSearchScope.Files),
                Triple(R.string.dikciz_drawer_scope_calendar, "e:", DikcizSearchScope.Calendar),
                Triple(R.string.dikciz_drawer_scope_help, "?", DikcizSearchScope.Help),
            )
            scopes.forEachIndexed { index, (labelRes, prefix, scope) ->
                val label = context.getString(labelRes)
                val chip = UiChip(context).configure(
                    label = label,
                    selected = activeScope == scope,
                    onClick = { applyScopePrefix(prefix) },
                )
                chip.contentDescription = context.getString(
                    R.string.dikciz_drawer_scope_description,
                    label,
                )
                scopesChipsRow.addView(
                    chip,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        if (index < scopes.lastIndex) marginEnd = gap
                    },
                )
            }
        }
    }

    private fun applyScopePrefix(prefix: String) {
        val parsed = DikcizSearchGrammar.parse(currentQuery)
        val rest = parsed.text
        val next = when {
            prefix.isEmpty() -> rest
            prefix == ">" || prefix == "?" ->
                if (rest.isEmpty()) prefix else "$prefix $rest"
            else -> prefix + rest
        }
        searchInput.setText(next)
        searchInput.setSelection(next.length)
        searchInput.requestFocus()
        updateChipSelection()
    }

    override fun onDetachedFromWindow() {
        providerGeneration += 1
        providerQuery = null
        providerExecutor?.shutdown()
        providerExecutor = null
        super.onDetachedFromWindow()
    }

    private fun <T : View> T.styled(style: T.(UiPalette) -> Unit): T {
        style(UiTheme.current)
        paletteStyles.add { palette -> style(palette) }
        return this
    }

    /**
     * Repaint after the host installs a palette. Unchanged palette is a no-op
     * (preserves ViewHolders and scroll position); changed palette repaints all
     * surfaces and rebuilds recycled holders at the exact scroll offset.
     */
    fun applyPalette() {
        val palette = UiTheme.current
        if (palette == appliedPalette) return
        appliedPalette = palette
        paletteStyles.forEach { style -> style(palette) }
        val firstPos = layoutManager.findFirstVisibleItemPosition()
        val firstTop = if (firstPos != RecyclerView.NO_POSITION) {
            recyclerView.getChildAt(0)?.top?.minus(recyclerView.paddingTop) ?: 0
        } else {
            0
        }
        recyclerView.recycledViewPool.clear()
        recyclerView.adapter = null
        recyclerView.adapter = adapter
        if (firstPos != RecyclerView.NO_POSITION) {
            layoutManager.scrollToPositionWithOffset(firstPos, firstTop)
        }
    }

    /** N2: a chip is cut by the screen, never by an inner margin. */
    private fun HorizontalScrollView.bleedToScreenEdge() {
        setPaddingRelative(0, 0, uiDp(CONTENT_PADDING_DP), 0)
        clipToPadding = false
    }

    private fun ImageButton.applyIconRoles(palette: UiPalette) {
        background = uiIconButtonDrawable()
        imageTintList = ColorStateList.valueOf(palette.onSurface)
    }

    private fun iconButton(iconResourceID: Int): ImageButton {
        return ImageButton(context).apply {
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setImageResource(iconResourceID)
            applyIconRoles(UiTheme.current)
            val pad = uiDp(ICON_BUTTON_PADDING_DP)
            setPadding(pad, pad, pad, pad)
        }
    }

    private companion object {
        const val CONTENT_PADDING_DP = 16
        const val CHIPS_TOP_MARGIN_DP = 10
        const val CHIP_GAP_DP = 8
        const val EMPTY_QUERY = ""
        const val ICON_BUTTON_PADDING_DP = 8
        const val BACK_PEEK_FRACTION = 0.08f
        const val VELOCITY_UNITS_PER_SECOND = 1000
        const val CHIP_ICON_DP = 16
        const val CHIP_ICON_GAP_DP = 6
        const val SCOPES_CHIP_KEY = "scopes"
        const val GROUPED_CHIP_KEY = "grouped"
        const val NEW_CHIP_KEY = "new"
        const val LETTER_BAR_LANE_DP = 32
        const val LETTER_BUBBLE_END_MARGIN_DP = 56
        const val LIST_TOP_MARGIN_DP = 8
        const val SEARCH_FIELD_HEIGHT_DP = 50
        const val SEARCH_FIELD_TOP_MARGIN_DP = 14
        const val SEARCH_HORIZONTAL_PADDING_DP = 12
        const val SEARCH_ICON_GAP_DP = 10
        const val SEARCH_ICON_SIZE_DP = 20
        const val SUGGESTED_STRIP_TOP_MARGIN_DP = 4
        const val IME_REQUEST_LAG_MS = 350L
    }
}
