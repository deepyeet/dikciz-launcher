package org.fossify.home.dikciz

import android.content.ComponentName
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.AttributeSet
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.core.view.ViewCompat
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiPalette
import org.fossify.home.dikciz.ui.uiEmptyStateDrawable
import org.fossify.home.dikciz.ui.uiIconButtonDrawable
import org.fossify.home.dikciz.ui.uiRowFeedbackDrawable
import org.fossify.home.dikciz.ui.uiSearchFieldDrawable

/**
 * The native launcher app drawer. It is a recycling [ListView] over the real Android
 * launcher catalogue and never hosts a WebView, so app enumeration stays a native surface.
 */
internal class DikcizAppDrawerView @JvmOverloads constructor(
    context: Context,
    attributes: AttributeSet? = null,
    defaultStyleAttribute: Int = 0,
) : FrameLayout(context, attributes, defaultStyleAttribute) {
    var onLaunchRequested: ((DikcizLaunchableApp) -> Unit)? = null
    var onActionsRequested: ((DikcizLaunchableApp, View) -> Unit)? = null
    var onCloseRequested: (() -> Unit)? = null
    var onRowBound: ((DikcizLaunchableApp, View, View) -> Unit)? = null
    var onResultsRendered: ((Int) -> Unit)? = null

    /**
     * Non-app search provider results for a query (settings,
     * actions, web, contacts, files), supplied by the activity.
     * App results stay the drawer's own frecency-ranked rows, so
     * the provider must exclude the apps kind to avoid duplicates.
     */
    var providerResultsProvider: ((String) -> List<DikcizSearchResult>)? = null
    var onProviderResultRequested: ((DikcizSearchResult, String) -> Unit)? = null
    private var providerResults: List<DikcizSearchResult> = emptyList()

    // Provider queries (settings/actions/web/contacts/files plus
    // the private-state read) run off the main thread: typing
    // must not wait on disk or contact scans. A generation
    // counter guards delivery — a result computed for an older
    // query, or after close, is dropped instead of rendering
    // under the current query. Volatile: the executor thread
    // reads it before invoking the provider, so a queued query
    // already superseded (newer keystroke, close, detach) is
    // skipped without paying the provider scan at all.
    private var providerExecutor: ExecutorService? = null

    @Volatile
    private var providerGeneration = 0
    private var providerQuery: String? = null

    /** Resolves a row icon at the requested pixel size; backed by the icon cache. */
    var iconProvider: ((DikcizLaunchableApp, Int) -> Drawable?)? = null

    val searchInput: EditText
    val closeButton: ImageButton
    val emptyStateView: TextView

    private val appList: ListView
    private val adapter = ApplicationAdapter()
    private val clearSearchButton: ImageButton
    private val countView: TextView
    private val emptyState: View
    private var applications: List<DikcizLaunchableApp> = emptyList()
    private var dismissDownX = 0f
    private var dismissDownY = 0f
    private var dismissStartedAtListTop = false
    private var dismissDragging = false
    private var dismissAnimating = false
    private var visibleApplications: List<DikcizLaunchableApp> = emptyList()

    /**
     * Frecency scores by package for search ranking. Setting them
     * re-applies the current query: scores arrive asynchronously
     * after open, and a query typed before they land must re-rank
     * instead of keeping label order until the next keystroke.
     */
    var frecencyScores: Map<String, Double> = emptyMap()
        set(value) {
            field = value
            if (isOpen) applyQuery(currentQuery)
        }

    /** Pin index by package; pins rank first within a match tier. */
    var frecencyPins: Map<String, Int> = emptyMap()

    /** Context multipliers by package (capped 2x in the ranker). */
    var contextByPackage: Map<String, Double> = emptyMap()

    /** Owner search aliases: lowercase token -> package. */
    var searchAliases: Map<String, String> = emptyMap()

    /** Package -> group titles it belongs to (in:/g: search). */
    var groupMembersByPackage: Map<String, Set<String>> = emptyMap()
    /** Owner tags/notes text per package (tranche D search). */
    var extraTextByPackage: Map<String, String> = emptyMap()

    /**
     * Catalog aliases by base package (AN-W1a), already
     * gated by `catalogAliasesEnabled` at the host.
     * Setting re-applies an open query, like scores.
     */
    var catalogAliasesByPackage:
        Map<String, List<DikcizCatalogAliasEntry>> = emptyMap()
        set(value) {
            field = value
            if (isOpen) applyQuery(currentQuery)
        }

    /** New-install decay by package (AN-W1a). */
    var newInstallDecayByPackage: Map<String, Double> =
        emptyMap()
        set(value) {
            field = value
            if (isOpen) applyQuery(currentQuery)
        }

    /**
     * AG-W search prior snapshot (graph + query memory),
     * prepared in the background when the drawer opens.
     * Setting it does NOT re-apply the query: the list
     * is not re-sorted when it arrives; it counts from
     * the next letter on. Empty while switches are off,
     * so search is identical to before.
     */
    @Volatile
    var searchPriorSnapshot: SearchPriorSnapshot =
        SearchPriorSnapshot.EMPTY

    /**
     * Role colours of the parts built once. The view is inflated
     * with the layout, before the host installs the owner's
     * palette, so [applyPalette] paints them again from it.
     */
    private val paletteStyles = mutableListOf<(UiPalette) -> Unit>()

    /** The palette the parts and rows were last painted from. */
    private var appliedPalette =
        org.fossify.home.dikciz.ui.UiTheme.current

    /**
     * Zero-query predictive row (0.55.0): frecency/transition
     * suggestions above the alphabetical list, visible only
     * while the query is blank. The list itself never
     * reorders — additive surface, spatial stability, and the
     * list order must not leak a usage ranking. The strip is
     * usage-ordered like the dock, so it carries its own view
     * ID for snapshot/screenshot/a11y redaction.
     */
    val suggestionStrip = DikcizSuggestionStripView(context).apply {
        id = R.id.dikciz_drawer_suggestions
    }.styled { recolorText(it.onSurface) }

    var suggestionEntries: List<DikcizSuggestionStripView.Entry> =
        emptyList()
        set(value) {
            field = value
            suggestionStrip.setEntries(value)
            updateSuggestionStripVisibility()
        }

    private fun updateSuggestionStripVisibility() {
        suggestionStrip.visibility = if (
            isOpen && currentQuery.isBlank() &&
            suggestionEntries.isNotEmpty()
        ) {
            View.VISIBLE
        } else {
            View.GONE
        }
    }

    /** Rank the app currently holds in the visible list, -1 if absent. */
    fun rankOf(application: DikcizLaunchableApp): Int =
        visibleApplications.indexOfFirst {
            it.component == application.component
        }

    val currentQuery: String get() = searchInput.text?.toString().orEmpty()

    /** Rows currently listed (post-prune), for scan reruns. */
    val displayedApplications: List<DikcizLaunchableApp>
        get() = applications

    val isOpen: Boolean
        get() = visibility == View.VISIBLE

    init {
        // The drawer covers the page, so it must swallow touches that would otherwise
        // reach the page canvas underneath it.
        isClickable = true
        isFocusableInTouchMode = true
        ViewCompat.setAccessibilityPaneTitle(this, context.getString(R.string.dikciz_app_drawer_title))
        styled { setBackgroundColor(it.background) }
        visibility = View.GONE

        val title = TextView(context).apply {
            setTypeface(typeface, Typeface.BOLD)
            text = context.getString(R.string.dikciz_app_drawer_title)
            textSize = TITLE_TEXT_SIZE_SP
        }.styled { setTextColor(it.onSurface) }
        countView = TextView(context).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setSingleLine()
            textSize = COUNT_TEXT_SIZE_SP
        }.styled { setTextColor(it.onSurfaceMuted) }
        val titleColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(title)
            addView(countView)
        }
        closeButton = iconButton(R.drawable.dikciz_icon_close).styled {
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
                LinearLayout.LayoutParams(
                    NO_SIZE,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    TITLE_WEIGHT,
                ),
            )
            addView(
                closeButton,
                LinearLayout.LayoutParams(
                    densityPixels(ICON_BUTTON_SIZE_DP),
                    densityPixels(ICON_BUTTON_SIZE_DP),
                ),
            )
        }

        searchInput = EditText(context).apply {
            // The field's boundary is drawn by the surrounding pill, so the platform
            // underline would read as a second, competing edge.
            background = null
            contentDescription = context.getString(R.string.dikciz_app_drawer_search)
            hint = context.getString(R.string.dikciz_app_drawer_search)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH ||
                    actionId == EditorInfo.IME_ACTION_GO ||
                    actionId == EditorInfo.IME_ACTION_DONE
                ) {
                    launchFirstResult()
                } else {
                    false
                }
            }
            setPadding(NO_SIZE, NO_SIZE, NO_SIZE, NO_SIZE)
            setSingleLine()
            textSize = SEARCH_TEXT_SIZE_SP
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
            setHintTextColor(it.onSurfaceMuted)
            setTextColor(it.onSurface)
        }
        clearSearchButton = iconButton(R.drawable.dikciz_icon_clear).styled {
            applyIconRoles(it)
        }.apply {
            contentDescription = context.getString(R.string.dikciz_app_drawer_search_clear)
            visibility = View.GONE
            setOnClickListener { searchInput.setText(EMPTY_QUERY) }
        }
        val searchField = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            orientation = LinearLayout.HORIZONTAL
            setPadding(
                densityPixels(SEARCH_HORIZONTAL_PADDING_DP),
                NO_SIZE,
                densityPixels(SEARCH_HORIZONTAL_PADDING_DP),
                NO_SIZE,
            )
            addView(
                ImageView(context).apply {
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    setImageDrawable(context.getDrawable(R.drawable.dikciz_icon_search))
                }.styled {
                    imageTintList = android.content.res.ColorStateList
                        .valueOf(it.onSurfaceMuted)
                },
                LinearLayout.LayoutParams(
                    densityPixels(SEARCH_ICON_SIZE_DP),
                    densityPixels(SEARCH_ICON_SIZE_DP),
                ),
            )
            addView(
                searchInput,
                LinearLayout.LayoutParams(
                    NO_SIZE,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    SEARCH_INPUT_WEIGHT,
                ).apply {
                    marginStart = densityPixels(SEARCH_ICON_GAP_DP)
                    marginEnd = densityPixels(SEARCH_ICON_GAP_DP)
                },
            )
            addView(
                clearSearchButton,
                LinearLayout.LayoutParams(
                    densityPixels(SEARCH_CLEAR_SIZE_DP),
                    densityPixels(SEARCH_CLEAR_SIZE_DP),
                ),
            )
        }.styled { background = uiSearchFieldDrawable() }

        emptyStateView = TextView(context).apply {
            contentDescription = context.getString(R.string.dikciz_app_drawer_empty)
            gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            text = context.getString(R.string.dikciz_app_drawer_empty)
            textSize = EMPTY_TITLE_TEXT_SIZE_SP
        }.styled { setTextColor(it.onSurface) }
        emptyState = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            orientation = LinearLayout.VERTICAL
            setPadding(
                densityPixels(EMPTY_PADDING_DP),
                densityPixels(EMPTY_PADDING_DP),
                densityPixels(EMPTY_PADDING_DP),
                densityPixels(EMPTY_PADDING_DP),
            )
            visibility = View.GONE
            addView(emptyStateView)
            addView(
                TextView(context).apply {
                    gravity = Gravity.CENTER
                    text = context.getString(R.string.dikciz_app_drawer_empty_hint)
                    textSize = EMPTY_HINT_TEXT_SIZE_SP
                }.styled { setTextColor(it.onSurfaceMuted) },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = densityPixels(EMPTY_HINT_GAP_DP) },
            )
        }.styled { background = uiEmptyStateDrawable() }

        appList = ListView(context).apply {
            divider = null
            dividerHeight = NO_SIZE
            isVerticalScrollBarEnabled = true
            adapter = this@DikcizAppDrawerView.adapter
        }
        val listArea = FrameLayout(context).apply {
            addView(
                appList,
                LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            addView(
                emptyState,
                LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER,
                ).apply {
                    marginStart = densityPixels(EMPTY_SIDE_MARGIN_DP)
                    marginEnd = densityPixels(EMPTY_SIDE_MARGIN_DP)
                },
            )
        }

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                densityPixels(CONTENT_PADDING_DP),
                densityPixels(CONTENT_PADDING_DP),
                densityPixels(CONTENT_PADDING_DP),
                NO_SIZE,
            )
            addView(header)
            addView(
                searchField,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    densityPixels(SEARCH_FIELD_HEIGHT_DP),
                ).apply { topMargin = densityPixels(SEARCH_FIELD_TOP_MARGIN_DP) },
            )
            addView(
                scopeChipsRow(),
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = densityPixels(SEARCH_FIELD_TOP_MARGIN_DP) },
            )
            addView(
                suggestionStrip,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = densityPixels(LIST_TOP_MARGIN_DP) },
            )
            addView(
                listArea,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    NO_SIZE,
                    LIST_WEIGHT,
                ).apply { topMargin = densityPixels(LIST_TOP_MARGIN_DP) },
            )
        }
        addView(
            content,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
    }

    /**
     * Scope chips (item 4): tapping inserts/replaces the scope
     * prefix in the query, so grammar is discoverable without
     * memorising prefixes. Chips are plain buttons with real
     * labels for TalkBack.
     */
    private fun scopeChipsRow(): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val chips = listOf(
            "All" to "",
            "Apps" to "a:",
            "Groups" to "g:",
            "Settings" to "s:",
            "Actions" to ">",
            "Files" to "f:",
            "Calendar" to "e:",
            "Help" to "?",
        )
        for ((label, prefix) in chips) {
            row.addView(
                TextView(context).apply {
                    text = label
                    contentDescription = "Search scope $label"
                    textSize = COUNT_TEXT_SIZE_SP
                    setPadding(
                        densityPixels(10), densityPixels(6),
                        densityPixels(10), densityPixels(6),
                    )
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { applyScopePrefix(prefix) }
                }.styled { setTextColor(it.onSurface) },
            )
        }
        return android.widget.HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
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
    }

    fun open(loadedApplications: List<DikcizLaunchableApp>) {
        applications = loadedApplications
        animate().cancel()
        translationY = 0f
        dismissDragging = false
        dismissAnimating = false
        searchInput.setText(EMPTY_QUERY)
        visibility = View.VISIBLE
        bringToFront()
        applyQuery(EMPTY_QUERY)
        // Every open path (dock/bottom-edge swipe-up, drawer
        // button, shortcut) lands ready to type: focus the search
        // field and raise the keyboard. Posted because the window
        // may not have focus yet in the gesture dispatch that
        // opened the drawer, and showSoftInput before focus lands
        // is dropped.
        searchInput.requestFocus()
        searchInput.post {
            if (isOpen) {
                searchInput.requestFocus()
                context.getSystemService(InputMethodManager::class.java)
                    ?.showSoftInput(
                        searchInput,
                        InputMethodManager.SHOW_IMPLICIT,
                    )
            }
        }
    }

    /** Clear the search text without opening or closing. */
    fun clearSearch() {
        if (searchInput.text?.isNotEmpty() == true) {
            searchInput.setText(EMPTY_QUERY)
        }
    }

    /**
     * Drop the [userSerialNumber] copy of [packageName]
     * (uninstall while the drawer is open), preserving the
     * current query: the remaining results re-rank under
     * it immediately. Serial-scoped both ways: removing
     * the personal copy must not hide the work copy.
     */
    fun removePackage(
        packageName: String,
        userSerialNumber: Long,
    ) {
        applications = applications.withoutPackageCopy(
            packageName,
            userSerialNumber,
            packageOf = { it.component.packageName },
            serialOf = { it.userSerialNumber },
        )
        if (userSerialNumber !=
            AppTargetKey.PERSONAL_USER_SERIAL
        ) {
            // Work-profile removal: personal surfaces keyed
            // by package (suggestions, scores) still hold
            // the personal copy and must not be pruned.
            if (isOpen) applyQuery(currentQuery)
            return
        }
        suggestionEntries = suggestionEntries.withoutPackage(
            packageName,
        ) { dikcizComponentKeyPackage(it.key) }
        catalogAliasesByPackage =
            catalogAliasesByPackage - packageName
        newInstallDecayByPackage =
            newInstallDecayByPackage - packageName
        // The scores setter re-applies the current query
        // while open, re-ranking the remaining rows.
        frecencyScores = frecencyScores - packageName
    }

    fun close() {
        // Closing always resets the search: a reopened or
        // home-returned drawer must never resurrect the
        // last query (open() also clears, defence in depth
        // for snapshot/TalkBack state while closed).
        clearSearch()
        animate().cancel()
        translationY = 0f
        dismissDragging = false
        dismissAnimating = false
        context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(windowToken, 0)
        visibility = View.GONE
        applications = emptyList()
        visibleApplications = emptyList()
        providerResults = emptyList()
        providerGeneration += 1
        providerQuery = null
        frecencyScores = emptyMap()
        frecencyPins = emptyMap()
        catalogAliasesByPackage = emptyMap()
        newInstallDecayByPackage = emptyMap()
        suggestionEntries = emptyList()
        adapter.notifyDataSetChanged()
    }


    /**
     * Swipe down closes the drawer: from the header/search area,
     * or pulling the list down while it is already at its top
     * (overscroll). The drawer follows the finger; release past
     * the threshold animates it away, a short drag snaps back.
     * Taps and list scrolling are untouched until the drag is
     * unambiguously a downward pull.
     */
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (dismissAnimating) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dismissDownX = event.rawX
                dismissDownY = event.rawY
                dismissDragging = false
                dismissStartedAtListTop = isListAtTop() ||
                    event.y < appListTopInDrawer()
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
                    // Children (search field, list) must not keep
                    // the gesture once the drawer owns it.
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
                if (DikcizDrawerDismiss.shouldCloseOnRelease(
                        event.rawY - dismissDownY,
                        resources.displayMetrics.density,
                    )
                ) {
                    animateClose()
                } else {
                    animate().translationY(0f)
                        .setDuration(SNAP_BACK_MS).start()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                dismissDragging = false
                animate().translationY(0f)
                    .setDuration(SNAP_BACK_MS).start()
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

    private fun isListAtTop(): Boolean {
        if (appList.visibility != View.VISIBLE) return true
        if (appList.firstVisiblePosition > 0) return false
        val first = appList.getChildAt(0) ?: return true
        return first.top >= appList.paddingTop
    }

    private fun appListTopInDrawer(): Int {
        var top = 0
        var view: View = appList
        while (view !== this) {
            top += view.top
            view = view.parent as? View ?: break
        }
        return top
    }

    fun visibleApplication(index: Int): DikcizLaunchableApp? = visibleApplications.getOrNull(index)

    private fun applyQuery(query: String) {
        updateSuggestionStripVisibility()
        // Search ranking: fuzzy score first, pins then frecency
        // break ties, even before async frecency scores land (or
        // without usage access at all). Empty query keeps the
        // alphabetical drawer. Single pass: each app is scored
        // once, non-matches drop, survivors decorated-sort.
        visibleApplications = if (query.isBlank()) {
            applications
        } else {
            // Grammar (item 4): scope prefixes/operators parse
            // here; the app list searches the remaining text,
            // provider rows get the scoped query in the activity.
            val rawParsed = DikcizSearchGrammar.parse(query)
            // g: scope: text names a group, not an app label.
            val parsed = if (
                rawParsed.scope == DikcizSearchScope.Groups &&
                rawParsed.groupFilter == null &&
                rawParsed.text.isNotBlank()
            ) {
                rawParsed.copy(
                    groupFilter = rawParsed.text, text = "",
                )
            } else {
                rawParsed
            }
            val aliasPackages = parsed.aliasPackages(searchAliases)
            if (parsed.scope != null &&
                parsed.scope != DikcizSearchScope.Apps &&
                parsed.scope != DikcizSearchScope.Groups
            ) {
                // Scoped away from apps: no app rows.
                emptyList()
            } else {
                // One hash + one bucket lookup per letter.
                val queryAffinities = searchPriorSnapshot
                    .queryAffinities(parsed.text)
                DikcizFrecencyScoring.rankSearchMatchingBy(
                    applications.filter { application ->
                        parsed.matchesGroup(
                            application.component.packageName,
                            groupMembersByPackage,
                        ) && !parsed.isExcluded(
                            application.label,
                            application.component.packageName,
                        ) && parsed.matchesExact(
                            application.label,
                            application.component.packageName,
                        )
                    },
                    parsed.text,
                    label = { it.label },
                    packageName = { it.component.packageName },
                    component = {
                        it.component.flattenToString()
                    },
                    score = {
                        frecencyScores[it.component.packageName]
                            ?: 0.0
                    },
                    pinIndex = {
                        frecencyPins[it.component.packageName]
                    },
                    contextMultiplier = {
                        contextByPackage[it.component.packageName]
                            ?: 1.0
                    },
                    aliasMatch = {
                        it.component.packageName in aliasPackages
                    },
                    extraText = {
                        extraTextByPackage[
                            it.component.packageName
                        ].orEmpty()
                    },
                    catalogAliases = {
                        catalogAliasesByPackage[
                            DikcizAliasCatalog.basePackageName(
                                it.component.packageName,
                            )
                        ].orEmpty()
                    },
                    newInstallDecay = {
                        newInstallDecayByPackage[
                            it.component.packageName
                        ] ?: 0.0
                    },
                    // B4: switches off / empty snapshot pay
                    // no per-item key or map work at all.
                    graphAffinity = if (
                        searchPriorSnapshot.hasGraph
                    ) {
                        { app: DikcizLaunchableApp ->
                            searchPriorSnapshot.graphByKey[
                                app.serializedTargetKey
                            ] ?: 0.0
                        }
                    } else {
                        { 0.0 }
                    },
                    queryAffinity = if (
                        queryAffinities.isNotEmpty()
                    ) {
                        { app: DikcizLaunchableApp ->
                            queryAffinities[
                                app.serializedTargetKey
                            ] ?: 0.0
                        }
                    } else {
                        { 0.0 }
                    },
                )
            }
        }
        if (query.isBlank()) {
            providerGeneration += 1
            providerQuery = null
            providerResults = emptyList()
        } else if (query != providerQuery) {
            // New query: stale provider rows must not render under
            // it while the fresh query runs off-main. Re-applying
            // the same query (frecency scores landing) keeps the
            // in-flight or delivered provider rows.
            providerQuery = query
            providerResults = emptyList()
            val generation = ++providerGeneration
            val provider = providerResultsProvider
            if (provider != null) {
                val executor = providerExecutor
                    ?: Executors.newSingleThreadExecutor { runnable ->
                        Thread(runnable, "dikciz-drawer-providers").apply {
                            isDaemon = true
                        }
                    }.also { providerExecutor = it }
                executor.execute {
                    if (generation != providerGeneration) {
                        return@execute
                    }
                    val results = runCatching { provider(query) }
                        .getOrNull().orEmpty()
                    post {
                        if (generation != providerGeneration ||
                            !isOpen || currentQuery != query
                        ) {
                            return@post
                        }
                        providerResults = results
                        renderResults(query)
                    }
                }
            }
        }
        renderResults(query)
    }

    /** IME Search/Enter launches the top result, app or provider. */
    private fun launchFirstResult(): Boolean {
        visibleApplications.firstOrNull()?.let { application ->
            onLaunchRequested?.invoke(application)
            return true
        }
        providerResults.firstOrNull()?.let { result ->
            onProviderResultRequested?.invoke(result, currentQuery)
            return true
        }
        return false
    }

    private fun renderResults(query: String) {
        val resultCount = visibleApplications.size + providerResults.size
        // Provider rows are not apps: once they are included the
        // count says "results", not "apps".
        countView.text = resources.getQuantityString(
            if (providerResults.isEmpty()) {
                R.plurals.dikciz_app_drawer_count
            } else {
                R.plurals.dikciz_app_drawer_result_count
            },
            resultCount,
            resultCount,
        )
        clearSearchButton.visibility = if (query.isEmpty()) View.GONE else View.VISIBLE
        emptyState.visibility = if (resultCount == 0) View.VISIBLE else View.GONE
        appList.visibility = if (resultCount == 0) View.GONE else View.VISIBLE
        adapter.notifyDataSetChanged()
        onResultsRendered?.invoke(resultCount)
    }

    override fun onDetachedFromWindow() {
        providerGeneration += 1
        providerQuery = null
        providerExecutor?.shutdown()
        providerExecutor = null
        super.onDetachedFromWindow()
    }

    /** Paints [this] from the palette now and on every [applyPalette]. */
    private fun <T : View> T.styled(style: T.(UiPalette) -> Unit): T {
        style(org.fossify.home.dikciz.ui.UiTheme.current)
        paletteStyles.add { palette -> style(palette) }
        return this
    }

    /**
     * Repaint after the host installs a palette. Rows and their
     * overflow buttons are rebuilt rather than repainted, at the
     * same scroll position. The host installs on every full
     * re-render, so an unchanged palette does nothing.
     */
    fun applyPalette() {
        val palette = org.fossify.home.dikciz.ui.UiTheme.current
        if (palette == appliedPalette) return
        appliedPalette = palette
        paletteStyles.forEach { style -> style(palette) }
        val scroll = appList.onSaveInstanceState()
        appList.adapter = adapter
        appList.onRestoreInstanceState(scroll)
    }

    private fun ImageButton.applyIconRoles(palette: UiPalette) {
        background = uiIconButtonDrawable()
        imageTintList =
            android.content.res.ColorStateList.valueOf(palette.onSurface)
    }

    private fun iconButton(iconResourceID: Int): ImageButton {
        return ImageButton(context).apply {
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setImageDrawable(context.getDrawable(iconResourceID))
            applyIconRoles(org.fossify.home.dikciz.ui.UiTheme.current)
            setPadding(
                densityPixels(ICON_BUTTON_PADDING_DP),
                densityPixels(ICON_BUTTON_PADDING_DP),
                densityPixels(ICON_BUTTON_PADDING_DP),
                densityPixels(ICON_BUTTON_PADDING_DP),
            )
        }
    }

    private fun densityPixels(valueDP: Int): Int {
        return LauncherDesignTokens.dpToPx(
            valueDP, resources.displayMetrics.density,
        )
    }

    private inner class ApplicationAdapter : BaseAdapter() {
        override fun getCount(): Int =
            visibleApplications.size + providerResults.size

        override fun getItem(position: Int): Any? =
            visibleApplications.getOrNull(position)
                ?: providerResults.getOrNull(
                    position - visibleApplications.size,
                )

        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = convertView as? LinearLayout ?: createRow()
            if (position >= visibleApplications.size) {
                return bindProviderRow(
                    row,
                    providerResults[position - visibleApplications.size],
                )
            }
            val application = visibleApplications[position]
            val icon = row.getChildAt(ROW_ICON_INDEX) as ImageView
            val labels = row.getChildAt(ROW_LABELS_INDEX) as LinearLayout
            val overflow = row.getChildAt(ROW_OVERFLOW_INDEX) as ImageButton
            val label = labels.getChildAt(LABEL_TITLE_INDEX) as TextView
            val packageLabel = labels.getChildAt(LABEL_PACKAGE_INDEX) as TextView
            icon.setImageDrawable(
                iconProvider?.invoke(application, densityPixels(ROW_ICON_SIZE_DP)),
            )
            label.text = application.label
            packageLabel.text = application.component.packageName
            row.contentDescription = context.getString(
                R.string.dikciz_app_drawer_entry_description,
                application.label,
                application.component.packageName,
            )
            // The row owns its own click instead of the list item click, so a real touch
            // and an automation tap on the row take the same path and the pressed state
            // renders on the row itself.
            row.setOnClickListener { onLaunchRequested?.invoke(application) }
            row.setOnLongClickListener {
                onActionsRequested?.invoke(application, row)
                true
            }
            overflow.visibility = View.VISIBLE
            overflow.importantForAccessibility =
                View.IMPORTANT_FOR_ACCESSIBILITY_YES
            overflow.contentDescription = context.getString(
                R.string.dikciz_app_drawer_entry_actions_description,
                application.label,
            )
            overflow.setOnClickListener { onActionsRequested?.invoke(application, overflow) }
            onRowBound?.invoke(application, row, overflow)
            return row
        }

        private fun bindProviderRow(
            row: LinearLayout,
            result: DikcizSearchResult,
        ): View {
            val icon = row.getChildAt(ROW_ICON_INDEX) as ImageView
            val labels = row.getChildAt(ROW_LABELS_INDEX) as LinearLayout
            val overflow = row.getChildAt(ROW_OVERFLOW_INDEX) as ImageButton
            val label = labels.getChildAt(LABEL_TITLE_INDEX) as TextView
            val packageLabel = labels.getChildAt(LABEL_PACKAGE_INDEX) as TextView
            // Tinted on the drawable: the view is recycled for app icons.
            icon.setImageDrawable(
                context.getDrawable(R.drawable.dikciz_icon_search)
                    ?.mutate()
                    ?.apply {
                        setTint(
                            org.fossify.home.dikciz.ui.UiTheme.current
                                .onSurfaceMuted,
                        )
                    },
            )
            label.text = result.title
            packageLabel.text = result.subtitle
            row.contentDescription = "${result.title}, ${result.subtitle}"
            val query = currentQuery
            row.setOnClickListener {
                onProviderResultRequested?.invoke(result, query)
            }
            row.setOnLongClickListener(null)
            overflow.visibility = View.INVISIBLE
            overflow.importantForAccessibility =
                View.IMPORTANT_FOR_ACCESSIBILITY_NO
            overflow.setOnClickListener(null)
            return row
        }

        private fun createRow(): LinearLayout {
            val row = LinearLayout(context).apply {
                background = uiRowFeedbackDrawable()
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = densityPixels(ROW_MINIMUM_HEIGHT_DP)
                orientation = LinearLayout.HORIZONTAL
                setPadding(
                    densityPixels(ROW_HORIZONTAL_PADDING_DP),
                    densityPixels(ROW_VERTICAL_PADDING_DP),
                    densityPixels(ROW_HORIZONTAL_PADDING_DP),
                    densityPixels(ROW_VERTICAL_PADDING_DP),
                )
            }
            row.importantForAccessibility =
                View.IMPORTANT_FOR_ACCESSIBILITY_YES
            row.addView(
                ImageView(context).apply {
                    importantForAccessibility =
                        View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },
                LinearLayout.LayoutParams(
                    densityPixels(ROW_ICON_SIZE_DP),
                    densityPixels(ROW_ICON_SIZE_DP),
                ),
            )
            val labels = LinearLayout(context).apply {
                importantForAccessibility =
                    View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                orientation = LinearLayout.VERTICAL
                setPadding(
                    densityPixels(ROW_LABEL_GAP_DP),
                    NO_SIZE,
                    densityPixels(ROW_LABEL_GAP_DP),
                    NO_SIZE,
                )
            }
            labels.addView(
                TextView(context).apply {
                    ellipsize = TextUtils.TruncateAt.END
                    setSingleLine()
                    setTextColor(org.fossify.home.dikciz.ui.UiTheme.current.onSurface)
                    textSize = ROW_LABEL_TEXT_SIZE_SP
                },
            )
            labels.addView(
                TextView(context).apply {
                    // The package is the row's disambiguator, so it is truncated in the
                    // middle to keep both the vendor prefix and the app segment visible.
                    ellipsize = TextUtils.TruncateAt.MIDDLE
                    setSingleLine()
                    setTextColor(org.fossify.home.dikciz.ui.UiTheme.current.onSurfaceMuted)
                    textSize = ROW_PACKAGE_TEXT_SIZE_SP
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = densityPixels(ROW_PACKAGE_GAP_DP) },
            )
            row.addView(
                labels,
                LinearLayout.LayoutParams(
                    NO_SIZE,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    LABELS_WEIGHT,
                ),
            )
            row.addView(
                iconButton(R.drawable.dikciz_icon_overflow),
                LinearLayout.LayoutParams(
                    densityPixels(ICON_BUTTON_SIZE_DP),
                    densityPixels(ICON_BUTTON_SIZE_DP),
                ),
            )
            return row
        }
    }

    private companion object {
        const val CONTENT_PADDING_DP = 16
        const val COUNT_TEXT_SIZE_SP = 13F
        const val EMPTY_HINT_GAP_DP = 6
        const val EMPTY_HINT_TEXT_SIZE_SP = 13F
        const val EMPTY_PADDING_DP = 24
        const val EMPTY_QUERY = ""
        const val EMPTY_SIDE_MARGIN_DP = 8
        const val EMPTY_TITLE_TEXT_SIZE_SP = 16F
        const val ICON_BUTTON_PADDING_DP = 8
        const val ICON_BUTTON_SIZE_DP = 48
        const val CLOSE_ANIMATION_MS = 180L
        const val SNAP_BACK_MS = 140L
        const val LABELS_WEIGHT = 1F
        const val LABEL_PACKAGE_INDEX = 1
        const val LABEL_TITLE_INDEX = 0
        const val LIST_TOP_MARGIN_DP = 10
        const val LIST_WEIGHT = 1F
        const val NO_SIZE = 0
        const val ROW_HORIZONTAL_PADDING_DP = 8
        const val ROW_ICON_INDEX = 0
        val ROW_ICON_SIZE_DP: Int = LauncherDesignTokens.metrics(
            LauncherSurface.DrawerList,
        ).iconDp
        const val ROW_LABELS_INDEX = 1
        val ROW_LABEL_GAP_DP: Int = LauncherDesignTokens.metrics(
            LauncherSurface.DrawerList,
        ).iconLabelGapDp
        val ROW_LABEL_TEXT_SIZE_SP: Float =
            LauncherDesignTokens.metrics(
                LauncherSurface.DrawerList,
            ).labelSp
        const val ROW_MINIMUM_HEIGHT_DP = 72
        const val ROW_OVERFLOW_INDEX = 2
        const val ROW_PACKAGE_GAP_DP = 2
        val ROW_PACKAGE_TEXT_SIZE_SP: Float =
            LauncherDesignTokens.metrics(
                LauncherSurface.DrawerList,
            ).metadataSp
        const val ROW_VERTICAL_PADDING_DP = 10
        const val SEARCH_CLEAR_SIZE_DP = 48
        const val SEARCH_FIELD_HEIGHT_DP = 50
        const val SEARCH_FIELD_TOP_MARGIN_DP = 14
        const val SEARCH_HORIZONTAL_PADDING_DP = 12
        const val SEARCH_ICON_GAP_DP = 10
        const val SEARCH_ICON_SIZE_DP = 20
        const val SEARCH_INPUT_WEIGHT = 1F
        const val SEARCH_TEXT_SIZE_SP = 16F
        const val TITLE_TEXT_SIZE_SP = 24F
        const val TITLE_WEIGHT = 1F
    }
}
