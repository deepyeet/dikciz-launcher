package org.fossify.home.dikciz

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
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
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import org.fossify.home.R
import org.fossify.home.dikciz.drawer.DikcizDrawerConfiguration
import org.fossify.home.dikciz.drawer.DrawerAdapter
import org.fossify.home.dikciz.drawer.DrawerAdapterCallbacks
import org.fossify.home.dikciz.drawer.DrawerCopy
import org.fossify.home.dikciz.drawer.DrawerEffectiveLayout
import org.fossify.home.dikciz.drawer.DrawerItem
import org.fossify.home.dikciz.drawer.DrawerLayoutMode
import org.fossify.home.dikciz.drawer.DrawerLayoutSpec
import org.fossify.home.dikciz.drawer.DrawerLetterBar
import org.fossify.home.dikciz.drawer.DrawerLetterBubble
import org.fossify.home.dikciz.drawer.DrawerQuerySession
import org.fossify.home.dikciz.drawer.DrawerSearchInputs
import org.fossify.home.dikciz.ui.UiChip
import org.fossify.home.dikciz.ui.UiIcon
import org.fossify.home.dikciz.ui.UiPalette
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.uiDp
import org.fossify.home.dikciz.ui.uiIconButtonDrawable
import org.fossify.home.dikciz.ui.uiSearchFieldDrawable
import org.fossify.home.dikciz.ui.uiTypeReservePx

/**
 * The native launcher app drawer (PL-4). Built on [RecyclerView] with stable
 * IDs and stable ViewHolders, grid default with list option, locale collation
 * sections + 48dp letter rail, reserved-height Suggested row, order-stable
 * search results, and kit drawing throughout. Never hosts a WebView.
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
    private val suggestedContainer: LinearLayout
    private val suggestedHeading: TextView
    private val primaryChipsRow: LinearLayout
    private val scopesChipsScroll: HorizontalScrollView
    private val scopesChipsRow: LinearLayout

    private var drawerConfig: DikcizDrawerConfiguration = DikcizDrawerConfiguration()
    private var scopesExpanded: Boolean = false
    private var isLoadingState: Boolean = false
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
    private var dismissAnimating = false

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

    private val paletteStyles = mutableListOf<(UiPalette) -> Unit>()
    private var appliedPalette: UiPalette = UiTheme.current

    /**
     * Zero-query predictive row: reserved height above browse content so
     * nothing jumps when suggestions land, and frozen once populated until the
     * next opening (4.2). Keeps view ID [R.id.dikciz_drawer_suggestions] for
     * redaction and automation bounds.
     */
    val suggestionStrip = DikcizSuggestionStripView(context).apply {
        id = R.id.dikciz_drawer_suggestions
    }.styled { recolorText(it.onSurface) }

    private var suggestionsLockedForOpen: Boolean = false
    private var pendingSuggestionEntries: List<DikcizSuggestionStripView.Entry>? = null
    var reserveSuggestionsHeight: Boolean = false

    var suggestionEntries: List<DikcizSuggestionStripView.Entry> = emptyList()
        set(value) {
            field = value
            suggestionStrip.setEntries(value)
            updateSuggestedVisibility()
        }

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
            updateSuggestedVisibility()
            renderCurrentState(scrollToTop = false)
        }
    }

    fun setLoading(loading: Boolean) {
        if (isLoadingState == loading) return
        isLoadingState = loading
        if (isOpen) {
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
        ViewCompat.setAccessibilityPaneTitle(
            this,
            context.getString(R.string.dikciz_app_drawer_title),
        )
        styled { setBackgroundColor(it.background) }
        visibility = View.GONE

        val title = TextView(context).apply {
            text = context.getString(R.string.dikciz_app_drawer_title)
        }.styled { applyUiType(UiTypeRole.DialogTitle, color = it.onSurface) }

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
                    applyQuery(value?.toString().orEmpty())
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
        }
        rebuildChips()
        paletteStyles.add { rebuildChips() }

        suggestedHeading = TextView(context).apply {
            text = context.getString(R.string.dikciz_drawer_suggested_heading)
        }.styled { applyUiType(UiTypeRole.Reason, color = it.onSurfaceMuted) }

        suggestedContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(suggestedHeading)
            addView(
                suggestionStrip,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = uiDp(4) },
            )
        }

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
                HorizontalScrollView(context).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(primaryChipsRow)
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = uiDp(CHIPS_TOP_MARGIN_DP) },
            )
            addView(
                scopesChipsScroll,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = uiDp(4) },
            )
            addView(
                suggestedContainer,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = uiDp(LIST_TOP_MARGIN_DP) },
            )
            addView(
                listArea,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    0,
                    1f,
                ).apply { topMargin = uiDp(LIST_TOP_MARGIN_DP) },
            )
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

    fun open(
        loadedApplications: List<DikcizLaunchableApp>,
        initialQuery: String? = null,
    ) {
        applications = loadedApplications
        querySession.reset()
        providersLoading = false
        scopesExpanded = false
        animate().cancel()
        translationY = 0f
        alpha = 1f
        dismissDragging = false
        dismissAnimating = false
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
        if (drawerConfig.openKeyboard || startQuery.isNotEmpty()) {
            searchInput.requestFocus()
            searchInput.post {
                if (isOpen && (drawerConfig.openKeyboard || currentQuery.isNotEmpty())) {
                    searchInput.requestFocus()
                    context.getSystemService(InputMethodManager::class.java)
                        ?.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT)
                }
            }
        }
    }

    fun clearSearch() {
        if (searchInput.text?.isNotEmpty() == true) {
            searchInput.setText(EMPTY_QUERY)
        }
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
        if (userSerialNumber == AppTargetKey.PERSONAL_USER_SERIAL) {
            suggestionEntries = suggestionEntries.withoutPackage(packageName) {
                dikcizComponentKeyPackage(it.key)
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
        clearSearch()
        animate().cancel()
        translationY = 0f
        alpha = 1f
        dismissDragging = false
        dismissAnimating = false
        context.getSystemService(InputMethodManager::class.java)
            ?.hideSoftInputFromWindow(windowToken, 0)
        visibility = View.GONE
        applications = emptyList()
        hiddenApplications = emptyList()
        querySession.reset()
        browseSectionPositions = emptyMap()
        providerGeneration += 1
        providerQuery = null
        providersLoading = false
        frecencyScores = emptyMap()
        frecencyPins = emptyMap()
        catalogAliasesByPackage = emptyMap()
        newInstallDecayByPackage = emptyMap()
        suggestionsLockedForOpen = false
        pendingSuggestionEntries = null
        suggestionEntries = emptyList()
        letterBubble.hideBubble()
        adapter.submitItems(emptyList())
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (dismissAnimating) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dismissDownX = event.rawX
                dismissDownY = event.rawY
                dismissDragging = false
                dismissStartedAtListTop = isListAtTop() ||
                    event.y < listTopInDrawer()
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dismissDragging && DikcizDrawerDismiss.shouldIntercept(
                        dismissStartedAtListTop,
                        event.rawX - dismissDownX,
                        event.rawY - dismissDownY,
                        ViewConfiguration.get(context).scaledTouchSlop,
                    )
                ) {
                    dismissDragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dismissStartedAtListTop = false
            }
        }
        return dismissDragging
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!dismissDragging) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                translationY = DikcizDrawerDismiss.dragTranslation(
                    event.rawY - dismissDownY,
                )
            }
            MotionEvent.ACTION_UP -> {
                dismissDragging = false
                performClick()
                if (DikcizDrawerDismiss.shouldCloseOnRelease(
                        event.rawY - dismissDownY,
                        resources.displayMetrics.density,
                    )
                ) {
                    animateClose()
                } else {
                    animate().translationY(0f).setDuration(SNAP_BACK_MS).start()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                dismissDragging = false
                animate().translationY(0f).setDuration(SNAP_BACK_MS).start()
            }
        }
        return true
    }

    private fun animateClose() {
        dismissAnimating = true
        context.getSystemService(InputMethodManager::class.java)
            ?.hideSoftInputFromWindow(windowToken, 0)
        animate().translationY(height.toFloat())
            .setDuration(CLOSE_ANIMATION_MS)
            .withEndAction {
                dismissAnimating = false
                onCloseRequested?.invoke()
            }
            .start()
    }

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

    private fun applyQuery(query: String) {
        updateSuggestedVisibility()
        val syncProviders = if (query.isBlank()) {
            emptyList()
        } else {
            syncExactProviderLookup?.invoke(query).orEmpty()
        }
        val queryChanged = querySession.onQuery(
            query = query,
            applications = applications,
            hiddenApplications = hiddenApplications,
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
                            !isOpen || currentQuery != query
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
        return activateItem(target)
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
        val density = resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
        val widthPx = width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val screenWidthDp = (widthPx / density).toInt()
        val usableWidthDp = (screenWidthDp - DrawerLayoutSpec.BROWSE_HORIZONTAL_INSET_DP)
            .coerceAtLeast(DrawerLayoutSpec.MIN_GRID_CELL_DP * DrawerLayoutSpec.MIN_GRID_COLUMNS)
        return DrawerLayoutSpec.resolve(
            preference = drawerConfig.layout,
            availableWidthDp = usableWidthDp,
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
        val items: List<DrawerItem>
        if (isSearching) {
            browseSectionPositions = emptyMap()
            letterBar.setLetters(emptyList())
            letterBubble.hideBubble()
            recyclerView.setPaddingRelative(0, 0, 0, 0)
            items = querySession.buildSearchItems(
                inputs = inputs,
                copy = copy,
                providersLoading = providersLoading,
            )
        } else {
            val (browseItems, sections) = DrawerQuerySession.buildBrowseItems(
                applications = applications,
                isGrid = layout.isGrid,
                locale = Locale.getDefault(),
                inputs = inputs,
                copy = copy,
                isLoading = isLoadingState,
            )
            browseSectionPositions = sections
            val letters = sections.keys.toList()
            letterBar.setLetters(letters)
            val endPad = if (letters.size >= 2) uiDp(LETTER_BAR_LANE_DP) else 0
            recyclerView.setPaddingRelative(0, 0, endPad, 0)
            items = browseItems
        }

        val firstActionable = if (isSearching) {
            items.indexOfFirst { it.actionable }
        } else {
            RecyclerView.NO_POSITION
        }
        val marked = if (scrollToTop) {
            firstActionable
        } else {
            adapter.markedPosition.takeIf { it in items.indices && items[it].actionable }
                ?: firstActionable
        }
        adapter.submitItems(items, marked)
        if (scrollToTop) {
            layoutManager.scrollToPositionWithOffset(0, 0)
        }

        val appCount = querySession.visibleApps.size
        val providerCount = querySession.displayedProviders.size
        val resultCount = appCount + providerCount
        countView.text = if (isLoadingState && !isSearching && applications.isEmpty()) {
            ""
        } else {
            resources.getQuantityString(
                if (providerCount == 0) {
                    R.plurals.dikciz_app_drawer_count
                } else {
                    R.plurals.dikciz_app_drawer_result_count
                },
                resultCount,
                resultCount,
            )
        }
        clearSearchButton.visibility = if (query.isEmpty()) View.GONE else View.VISIBLE
        emptyStateView.text = if (isSearching) {
            context.getString(R.string.dikciz_drawer_no_app_matches, query.trim())
        } else {
            context.getString(R.string.dikciz_drawer_no_apps)
        }
        emptyStateView.contentDescription = emptyStateView.text
        onResultsRendered?.invoke(resultCount)
    }

    private fun updateSuggestedVisibility() {
        val showBand = isOpen &&
            drawerConfig.showSuggestions &&
            currentQuery.isBlank() &&
            !isLoadingState &&
            (suggestionEntries.isNotEmpty() || reserveSuggestionsHeight)
        val hasEntries = showBand && suggestionEntries.isNotEmpty()
        suggestedContainer.minimumHeight = if (showBand) reservedSuggestedHeightPx() else 0
        suggestedContainer.visibility = if (showBand) View.VISIBLE else View.GONE
        suggestedHeading.visibility = if (hasEntries) View.VISIBLE else View.INVISIBLE
        suggestionStrip.visibility = if (hasEntries) View.VISIBLE else View.INVISIBLE
    }

    private fun reservedSuggestedHeightPx(): Int {
        val density = resources.displayMetrics.density
        val fontScale = resources.configuration.fontScale
        val headingPx = uiTypeReservePx(UiTypeRole.Reason, 1, density, fontScale)
        val geometry = DikcizAppCellGeometry.compute(
            tokens = LauncherDesignTokens.metrics(LauncherSurface.FrequentWidget),
            fontScale = fontScale,
            density = density,
            columns = 1,
            widthPx = uiDp(SUGGESTED_CELL_WIDTH_DP),
            showMetadata = true,
            labelLines = LauncherDesignTokens.labelLines,
        )
        return headingPx + uiDp(12) + geometry.cellHeightPx
    }

    private fun rebuildChips() {
        primaryChipsRow.removeAllViews()
        val gap = uiDp(CHIP_GAP_DP)
        val parsed = DikcizSearchGrammar.parse(currentQuery)
        val activeScope = parsed.scope

        primaryChipsRow.addView(
            UiChip(context).configure(
                label = context.getString(R.string.dikciz_drawer_chip_all),
                selected = activeScope == null,
                onClick = { applyScopePrefix("") },
            ),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = gap },
        )
        primaryChipsRow.addView(
            UiChip(context).configure(
                label = context.getString(R.string.dikciz_drawer_chip_scopes),
                selected = scopesExpanded || activeScope != null,
                onClick = {
                    scopesExpanded = !scopesExpanded
                    rebuildChips()
                },
            ),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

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
        rebuildChips()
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
        const val CLOSE_ANIMATION_MS = 180L
        const val SNAP_BACK_MS = 140L
        const val LETTER_BAR_LANE_DP = 32
        const val LETTER_BUBBLE_END_MARGIN_DP = 56
        const val LIST_TOP_MARGIN_DP = 8
        const val SEARCH_FIELD_HEIGHT_DP = 50
        const val SEARCH_FIELD_TOP_MARGIN_DP = 14
        const val SEARCH_HORIZONTAL_PADDING_DP = 12
        const val SEARCH_ICON_GAP_DP = 10
        const val SEARCH_ICON_SIZE_DP = 20
        const val SUGGESTED_CELL_WIDTH_DP = 84
    }
}
