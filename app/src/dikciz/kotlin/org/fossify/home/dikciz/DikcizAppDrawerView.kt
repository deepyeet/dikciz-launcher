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
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewTreeObserver
import android.os.SystemClock
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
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
import org.fossify.home.dikciz.drawer.DikcizDrawerNavigation
import org.fossify.home.dikciz.drawer.DrawerBackMode
import org.fossify.home.dikciz.drawer.DrawerAdapter
import org.fossify.home.dikciz.drawer.DrawerAdapterCallbacks
import org.fossify.home.dikciz.drawer.DrawerBackAction
import org.fossify.home.dikciz.drawer.DrawerBackPolicy
import org.fossify.home.dikciz.drawer.DrawerBackState
import org.fossify.home.dikciz.drawer.DrawerBrowseInputs
import org.fossify.home.dikciz.drawer.DrawerBrowsePlanBuilder
import org.fossify.home.dikciz.drawer.DrawerBrowsePlanner
import org.fossify.home.dikciz.drawer.DrawerCategory
import org.fossify.home.dikciz.drawer.DrawerChip
import org.fossify.home.dikciz.drawer.DrawerChips
import org.fossify.home.dikciz.drawer.DrawerCopy
import org.fossify.home.dikciz.drawer.DrawerDragOwner
import org.fossify.home.dikciz.drawer.DrawerDragPolicy
import org.fossify.home.dikciz.drawer.DrawerDragRules
import org.fossify.home.dikciz.drawer.DrawerEffectiveLayout
import org.fossify.home.dikciz.drawer.DrawerGestureFilterModel
import org.fossify.home.dikciz.drawer.DrawerGestureFilterOverlay
import org.fossify.home.dikciz.drawer.DrawerGestureScrub
import org.fossify.home.dikciz.drawer.DrawerGestureSpec
import org.fossify.home.dikciz.drawer.DrawerGestureTitles
import org.fossify.home.dikciz.drawer.DrawerItem
import org.fossify.home.dikciz.drawer.DrawerLayoutMode
import org.fossify.home.dikciz.drawer.DrawerKeyboardAction
import org.fossify.home.dikciz.drawer.DrawerKeyboardPolicy
import org.fossify.home.dikciz.drawer.DrawerLayoutSpec
import org.fossify.home.dikciz.drawer.DrawerLetterBar
import org.fossify.home.dikciz.drawer.DrawerLetterBubble
import org.fossify.home.dikciz.drawer.DrawerMarkNavigation
import org.fossify.home.dikciz.drawer.DrawerMinimap
import org.fossify.home.dikciz.drawer.DrawerMinimapModel
import org.fossify.home.dikciz.drawer.DrawerPlanKey
import org.fossify.home.dikciz.drawer.DrawerPreparedPlan
import org.fossify.home.dikciz.drawer.DrawerQuerySession
import org.fossify.home.dikciz.drawer.DrawerSearchInputs
import org.fossify.home.dikciz.drawer.DrawerSectionTitles
import org.fossify.home.dikciz.drawer.DrawerSortInputs
import org.fossify.home.dikciz.drawer.DrawerSlide
import org.fossify.home.dikciz.drawer.DrawerWarmCache
import org.fossify.home.dikciz.drawer.DrawerWarmKeyInputs
import org.fossify.home.dikciz.drawer.FilterSector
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
import org.fossify.home.dikciz.ui.uiSurfaceDrawable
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

    /** DW-10: the active-filter pill row changed; re-register it. */
    var onFilterPillsChanged: (() -> Unit)? = null

    /** DW-10: overflow button tapped; the host owns the menu. */
    var onOverflowRequested: ((View) -> Unit)? = null

    /**
     * DW-11: plain tap on the Filter handle (or its
     * TalkBack/automation click); the host owns the sheet.
     */
    var onGestureFilterSheetRequested: ((List<FilterSector>) -> Unit)? =
        null

    /**
     * DW-11: serialized keys never counted or previewed by
     * the gesture filter (hidden, archived, dont-learn;
     * plan I-11). The host refreshes this on open.
     */
    var gestureExcludedKeys: Set<String> = emptySet()

    /** The owner picked a view style; the host saves the choice. */
    var onBrowseModeRequested: ((DrawerBrowseMode) -> Unit)? = null
    var onCollapsedSectionsChanged: ((Set<String>) -> Unit)? = null

    /** DW-3: the scrollable Suggested row bound or recycled. */
    var onSuggestionsRowChanged: (() -> Unit)? = null
    var onSectionBound: ((String, View) -> Unit)? = null

    /** DW-10: a Category Items card bound; register its ID. */
    var onCategoryCardBound: ((String, View) -> Unit)? = null

    /** NS-4: Ungrouped Suggest pill tapped. */
    var onSuggestCategoriesRequested: (() -> Unit)? = null

    /**
     * NS-4: host sets this when suggestions exist. The
     * classifier lands off-main after open; painting the
     * pill must not wait for an incidental render.
     */
    var hasCategorySuggestions: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (isOpen && currentQuery.isBlank()) {
                renderCurrentState(scrollToTop = false)
            }
        }

    /** NS-3: the saved browse choice; A–Z until the configuration says otherwise. */
    var browseMode: DrawerBrowseMode = DrawerBrowseMode.Alphabetical
        private set

    /** Folded section keys, restored by the host before opening. */
    var collapsedSections: Set<String> = emptySet()

    /** Header/card positions while grouped browse is on screen. */
    var groupedSectionPositions: Map<String, Int> = emptyMap()
        private set

    /**
     * DW-10 Category Items: the opened category's section
     * key, or null on the card grid. Back returns here
     * before it clears a filter or closes (DW-4 policy).
     */
    var openedCategoryKey: String? = null
        private set

    /**
     * DW-10 session expansions for the Collapsed and
     * OneRow collapse modes. Remember mode persists folds
     * in [collapsedSections] instead; these never save.
     */
    private var expandedSections: Set<String> = emptySet()

    /** Null when there is no work profile or pausing is unsupported. */
    var workState: DrawerWorkState? = null
        set(value) {
            if (field == value) return
            field = value
            if (!isOpen) return
            // Grouped, the pause switch is part of the Work section.
            if (isGroupedNow() || activeFilter == DrawerChip.Work) {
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

    /**
     * D29-11: already loaded icons of these apps, keyed by
     * serialized target key. Never starts a load, so the
     * Filter map can ask for them inside the gesture.
     */
    var cachedIconProvider: ((List<DikcizLaunchableApp>) -> Map<String, Drawable>)? = null

    val searchInput: EditText
    val closeButton: ImageButton
    val emptyStateView: TextView

    internal val recyclerView: RecyclerView
    private val layoutManager: GridLayoutManager
    private val adapter: DrawerAdapter
    private val letterBar: DrawerLetterBar
    private val letterBubble: DrawerLetterBubble
    private val clearSearchButton: ImageButton
    internal val hideKeyboardButton: ImageButton
    private var hideKeyboardButtonReady = false
    private val countView: TextView

    /** DW-10 overflow button beside the search pill. */
    val overflowButton: ImageButton

    /** DW-11 bottom-end thumb Filter handle (48dp pill). */
    internal val filterHandle: LinearLayout
    private val filterHandleLabel: TextView
    private val filterHandleIcon: ImageView

    /** DW-11 hold-and-swipe listbox over the list. */
    internal val gestureOverlay: DrawerGestureFilterOverlay
    private val filterPillRow: LinearLayout
    private val scopesChipsScroll: HorizontalScrollView
    private val scopesChipsRow: LinearLayout

    private var drawerConfig: DikcizDrawerConfiguration = DikcizDrawerConfiguration()
    private var scopesExpanded: Boolean = false
    private var categories: List<DrawerCategory> = emptyList()
    private var contactsAvailable = false

    /**
     * The active filter (Work, a category, Ungrouped or
     * Contacts), set from the overflow menu and cleared
     * from its pill or Back. All is unfiltered browsing.
     * The DW-11 thumb handle drives the same state.
     */
    internal var activeFilter: DrawerChip = DrawerChip.All
        private set

    /** Active-filter pill views by filter key, for automation. */
    internal val filterPillViews = linkedMapOf<String, View>()
    private var filterPillSignature: String? = null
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
    /** D29-4: the keyboard was up when this gesture started. */
    private var imeVisibleAtDown = false
    private var categoryOpenAtDown = false
    private var filterActiveAtDown = false
    private var gestureFilterOpenAtDown = false
    /** D29-4: this gesture put the keyboard away; it owns the rest. */
    private var keyboardDragClaimed = false
    /** D29-4: the owner opened this drawer (not MCP, a job, a script). */
    private var openedByOwner = true

    /** Bumped per opening; stale layout/post callbacks check it. */
    private var openGeneration = 0

    private val slide = DrawerSlide(this)
    private var pastCommitPoint = false

    /**
     * DW-11 gesture-filter session: non-null while the
     * thumb is down on the Filter handle and the overlay
     * is up. [filterBeforeGesture] is what cancel, a
     * second finger, focus loss or Back restores; release
     * keeps whatever the scrub applied live.
     */
    private var gestureScrub: DrawerGestureScrub? = null
    private var gestureSectors: List<FilterSector> = emptyList()
    private var filterBeforeGesture: DrawerChip = DrawerChip.All
    private var gestureJumpMode: Boolean = false
    /** Finger position at the start, screen coordinates. */
    private var gestureDownY: Float = 0f
    /** Thumb position in overlay coordinates, at the start and now. */
    private var gestureThumbDownY: Float = 0f
    private var gestureThumbY: Float = 0f
    private var pendingGestureOverlay: Runnable? = null
    /** Geometry last laid out without a keyboard (D29-11). */
    private var restingWidthPx: Int = 0
    private var restingHeightPx: Int = 0
    private var restingPaddingBottomPx: Int = 0
    private var gestureDownAtMs: Long = 0L
    private var suppressFilterHandleClick = false
    private var gestureScrollBefore: Pair<Int, Int>? = null
    private var navigationBarBottomPx: Int = 0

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

    /** D30-1 Back/swipe behaviour; effective mode, live-applied. */
    var drawerNavigation: DikcizDrawerNavigation =
        DikcizDrawerNavigation()

    val backMode: DrawerBackMode
        get() = drawerNavigation.effectiveBackBehavior

    fun applyDrawerNavigation(navigation: DikcizDrawerNavigation) {
        drawerNavigation = navigation
    }
    var lastUsedMsByPackage: Map<String, Long> = emptyMap()
    var firstInstallMsByPackage: Map<String, Long> = emptyMap()

    private var frozenOrganization: DikcizDrawerOrganization =
        DikcizDrawerOrganization()
    private var frozenSortInputs: DrawerSortInputs =
        DrawerSortInputs.EMPTY

    /**
     * DW-12 warm browse plan. The host precomputes the
     * next opening's zero-query plan off-main into
     * [warmCache]; [renderCurrentState] reuses it only
     * on a whole-key match, and a repeat unchanged
     * opening neither replans nor notifies the adapter
     * because the bound items are retained while GONE.
     */
    internal val warmCache = DrawerWarmCache()

    /** Host-owned plan-key inputs; see [DrawerWarmKeyInputs]. */
    var warmKeyInputs: DrawerWarmKeyInputs = DrawerWarmKeyInputs()

    /** Saved category organisation, for the plan key. */
    var categoryOrganization: DikcizCategoryOrganization =
        DikcizCategoryOrganization()

    /** Last browse catalogue, retained for host prewarm. */
    internal var warmApplications: List<DikcizLaunchableApp> =
        emptyList()
        private set

    private var lastSubmittedPlanKey: DrawerPlanKey? = null
    private var lastSubmittedItems: List<DrawerItem>? = null
    private var lastSubmittedSuggestions: Triple<
        Boolean, Boolean, Int,
        >? = null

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

    /**
     * DW-12: the whole-input key for a browse plan in
     * the given state. Defaults describe the list on
     * screen now; the host prewarm overrides filter,
     * opened category and expansions to describe the
     * next opening instead.
     */
    internal fun planKey(
        activeFilterKey: String = activeFilter.key,
        openedCategoryId: String? = openedCategoryKey,
        expanded: Set<String> = expandedSections,
        organization: DikcizDrawerOrganization = frozenOrganization,
    ): DrawerPlanKey {
        val layout = effectiveLayout(isSearching = false)
        return DrawerPlanKey(
            appCatalogueGeneration =
                warmKeyInputs.appCatalogueGeneration,
            categories = categories,
            // The mode on screen, not only the saved
            // organisation: an overflow mode switch must
            // invalidate the grouped/flat plan.
            categoryOrganization = categoryOrganization.copy(
                drawerBrowseMode = browseMode,
            ),
            drawerOrganization = organization,
            drawerConfig = drawerConfig,
            collapsedSections = collapsedSections +
                expanded.map { "expanded:$it" },
            workState = workState,
            hiddenPackagesHash = warmKeyInputs.hiddenPackagesHash,
            frecencyEpoch = warmKeyInputs.frecencyEpoch,
            newAppPackages = newAppPackages,
            hasCategorySuggestions = hasCategorySuggestions,
            activeFilterKey = activeFilterKey,
            openedCategoryId = openedCategoryId,
            widthPx = width.takeIf { it > 0 }
                ?: resources.displayMetrics.widthPixels,
            fontScale = resources.configuration.fontScale,
            layoutDirection = layoutDirection,
            locale = Locale.getDefault(),
            labelLines = LauncherDesignTokens.labelLines,
            iconSize = if (layout.isGrid) {
                LauncherDesignTokens
                    .metrics(LauncherSurface.HomeTile).iconDp
            } else {
                UiSize.ICON_LIST_DP
            },
            paletteId = appliedPalette.hashCode(),
            previewExcludedKeys = gestureExcludedKeys,
        )
    }

    private fun browseInputs(
        key: DrawerPlanKey,
        sourceApplications: List<DikcizLaunchableApp>,
        filter: DrawerChip,
        opened: String?,
        expanded: Set<String>,
        organization: DikcizDrawerOrganization,
        sortInputs: DrawerSortInputs,
    ): DrawerBrowseInputs = DrawerBrowseInputs(
        key = key,
        applications = sourceApplications,
        filteredApplications = DrawerChips.filter(
            sourceApplications, filter, categories,
            sortInputs.lastUsedMsByPackage,
        ),
        categories = categories,
        browseMode = browseMode,
        activeFilter = filter,
        openedCategoryKey = opened,
        collapsedSections = collapsedSections,
        expandedSections = expanded,
        workState = workState,
        hasCategorySuggestions = hasCategorySuggestions,
        organization = organization,
        sortInputs = sortInputs,
        searchInputs = currentInputs(),
        copy = drawerCopy(),
        titles = DrawerSectionTitles(
            work = context.getString(R.string.dikciz_drawer_chip_work),
            ungrouped = context.getString(
                R.string.dikciz_drawer_chip_ungrouped,
            ),
        ),
        emptyMessage = when (filter) {
            DrawerChip.Contacts ->
                context.getString(R.string.dikciz_drawer_contacts_hint)
            is DrawerChip.Category,
            DrawerChip.Recent,
            is DrawerChip.More,
            -> filterNameFor(filter)?.let {
                context.getString(
                    R.string.dikciz_drawer_category_empty, it,
                )
            }
            else -> null
        },
        layout = effectiveLayout(isSearching = false),
        cardColumns = cardColumns(),
        locale = Locale.getDefault(),
        previewExcludedKeys = gestureExcludedKeys,
    )

    /**
     * DW-12 host prewarm snapshot: the next opening's
     * zero-query plan inputs (All filter, no opened
     * category, no session expansions, organisation and
     * sort as they will freeze at open), captured on
     * main so the build can run off-main. Null until a
     * catalogue has been shown once.
     */
    internal fun snapshotNextOpenPlanInputs(
        freshApplications: List<DikcizLaunchableApp>,
    ): DrawerBrowseInputs? {
        // B1: the host passes the current catalogue
        // (hidden/archived filtered), never the previous
        // opening's list.
        if (freshApplications.isEmpty()) return null
        val organization = drawerOrganization
        return browseInputs(
            key = planKey(
                activeFilterKey = DrawerChip.All.key,
                openedCategoryId = null,
                expanded = emptySet(),
                organization = organization,
            ),
            sourceApplications = freshApplications,
            filter = DrawerChip.All,
            opened = null,
            expanded = emptySet(),
            organization = organization,
            sortInputs = currentSortInputs(),
        ).copy(
            gestureSpec = DrawerGestureSpec(gestureSectorCap(), gestureTitles()),
        )
    }

    /**
     * DW-12: paint a prepared browse plan. When the
     * adapter already holds exactly these items (the
     * retained list from the previous opening, same
     * suggestions signature), nothing is submitted and
     * no notify fires; the caller still refreshes
     * pills, count and automation around it.
     */
    internal fun applyPreparedPlan(
        plan: DrawerPreparedPlan,
        scrollToTop: Boolean,
    ) {
        if (plan.isGrouped) {
            browseSectionPositions = emptyMap()
            letterBar.setLetters(emptyList())
            letterBubble.hideBubble()
            recyclerView.setPaddingRelative(
                0, 0, uiDp(CONTENT_PADDING_DP), 0,
            )
        } else {
            browseSectionPositions = plan.browseSectionPositions
            letterBar.setLetters(plan.letters)
            val lane = if (plan.letters.size >= 2) {
                LETTER_BAR_LANE_DP
            } else {
                0
            }
            recyclerView.setPaddingRelative(
                0, 0, uiDp(CONTENT_PADDING_DP + lane), 0,
            )
        }
        alignSuggestions()
        if (layoutManager.spanCount != plan.spanCount) {
            layoutManager.spanCount = plan.spanCount
        }
        var items = plan.items
        var sectionPositions = plan.sectionPositions
        var browsePositions = plan.browseSectionPositions
        val row = suggestionsRowItem()
        val signature = Triple(
            row != null,
            row?.hasEntries == true,
            row?.reservedHeightPx ?: 0,
        )
        if (row != null) {
            items = listOf(row) + items
            sectionPositions =
                sectionPositions.mapValues { it.value + 1 }
            browsePositions =
                browsePositions.mapValues { it.value + 1 }
        }
        val retained = lastSubmittedPlanKey == plan.key &&
            lastSubmittedSuggestions == signature &&
            adapter.items === lastSubmittedItems &&
            adapter.items === items
        if (!retained) {
            val marked = if (scrollToTop) {
                RecyclerView.NO_POSITION
            } else if (sectionPositions.isNotEmpty()) {
                val markedID = adapter.items
                    .getOrNull(adapter.markedPosition)?.stableId
                items.indexOfFirst {
                    it.actionable && it.stableId == markedID
                }
            } else {
                adapter.markedPosition.takeIf {
                    it in items.indices && items[it].actionable
                } ?: RecyclerView.NO_POSITION
            }
            adapter.submitItems(items, marked)
            lastSubmittedPlanKey = plan.key
            lastSubmittedItems = items
            lastSubmittedSuggestions = signature
        }
        if (scrollToTop) {
            layoutManager.scrollToPositionWithOffset(0, 0)
        }
        groupedSectionPositions = sectionPositions
        browseSectionPositions = browsePositions
        if (openedCategoryKey != null &&
            plan.key.openedCategoryId == null
        ) {
            // The builder fell back from a vanished
            // opened category to the card grid.
            openedCategoryKey = null
        }
    }

    /**
     * DW-12 trim: drop the prepared plan, the retained
     * bound items and the recycled pool. The next
     * opening replans from scratch.
     */
    internal fun evictWarmPlan() {
        warmCache.evict()
        lastSubmittedPlanKey = null
        lastSubmittedItems = null
        lastSubmittedSuggestions = null
        if (!isOpen) {
            adapter.submitItems(emptyList())
            recyclerView.recycledViewPool.clear()
        }
    }

    /**
     * DW-12 cold catalogue landing while the drawer is
     * already open on a snapshot (or empty): swap the
     * catalogue in place, preserving query and filter,
     * instead of leaving the first opening blank.
     */
    internal fun replaceApplications(
        loaded: List<DikcizLaunchableApp>,
    ) {
        applications = loaded
        warmApplications = loaded
        if (!isOpen) return
        querySession.reset()
        providerQuery = null
        applyQuery(currentQuery)
    }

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
            navigationBarBottomPx = insets.getInsets(
                WindowInsetsCompat.Type.navigationBars(),
            ).bottom
            updateFilterHandleVisibility()
            updateHideKeyboardButton()
            showPendingGestureOverlayIfKeyboardGone()
            ViewCompat.onApplyWindowInsets(view, insets)
        }
        styled { setBackgroundColor(it.background) }
        visibility = View.GONE

        // DW-10 slim top bar: one row, search pill plus
        // overflow and close. The old title/count header
        // and the category chip row are gone; the count
        // lives at the end of the search pill.
        countView = TextView(context).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setSingleLine()
        }.styled { applyUiType(UiTypeRole.Body, color = it.onSurfaceMuted) }

        overflowButton = iconButton(UiIcon.MoreVert.drawableRes).styled {
            applyIconRoles(it)
        }.apply {
            contentDescription =
                context.getString(R.string.dikciz_drawer_overflow)
            setOnClickListener { onOverflowRequested?.invoke(this) }
        }

        closeButton = iconButton(UiIcon.Close.drawableRes).styled {
            applyIconRoles(it)
        }.apply {
            contentDescription = context.getString(R.string.dikciz_app_drawer_close)
            setOnClickListener { onCloseRequested?.invoke() }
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

        // D29-4: put the keyboard away without closing the drawer.
        hideKeyboardButton = iconButton(UiIcon.ExpandMore.drawableRes).styled {
            applyIconRoles(it)
        }.apply {
            contentDescription =
                context.getString(R.string.dikciz_drawer_hide_keyboard)
            visibility = View.GONE
            setOnClickListener {
                hideKeyboard()
                searchInput.clearFocus()
            }
        }
        hideKeyboardButtonReady = true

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
            addView(countView)
            val touchPx = uiDp(UiSize.TOUCH_TARGET_DP)
            addView(clearSearchButton, LinearLayout.LayoutParams(touchPx, touchPx))
            addView(hideKeyboardButton, LinearLayout.LayoutParams(touchPx, touchPx))
        }.styled { background = uiSearchFieldDrawable() }

        val topBar = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            orientation = LinearLayout.HORIZONTAL
            addView(
                searchField,
                LinearLayout.LayoutParams(
                    0,
                    uiDp(SEARCH_FIELD_HEIGHT_DP),
                    1f,
                ),
            )
            val touchPx = uiDp(UiSize.TOUCH_TARGET_DP)
            addView(
                overflowButton,
                LinearLayout.LayoutParams(touchPx, touchPx).apply {
                    marginStart = uiDp(TOP_BAR_GAP_DP)
                },
            )
            addView(closeButton, LinearLayout.LayoutParams(touchPx, touchPx))
        }

        filterPillRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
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
        paletteStyles.add {
            filterPillSignature = null
            updateFilterPills()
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
                onWorkPauseClick = { onWorkPauseRequested?.invoke() },
                onSectionToggle = ::toggleSection,
                onSectionLongClick = ::holdSection,
                onSectionBound = { key, header -> onSectionBound?.invoke(key, header) },
                onSuggestCategoriesClick = {
                    onSuggestCategoriesRequested?.invoke()
                },
                onCategoryCardClick = ::openCategoryItem,
                onCategoryCardLongClick = ::holdSection,
                onCategoryCardBound = { key, card ->
                    onCategoryCardBound?.invoke(key, card)
                },
                onCategoryDetailBack = ::closeCategoryItem,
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
                    if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                        hideKeyboard()
                    }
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

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = uiDp(CONTENT_PADDING_DP)
            setPadding(pad, pad, pad, 0)
            addView(topBar)
            addView(
                filterPillRow,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = uiDp(FILTER_PILL_TOP_MARGIN_DP) },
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

        // DW-11 bottom-end thumb Filter handle: a floating
        // 48dp pill (RTL mirrors it to bottom-start) that
        // hides while the keyboard is up. Plain tap opens
        // the accessible sheet; hold-and-slide-up scrubs
        // the sector listbox. The touch listener owns the
        // scrub; the click listener is the TalkBack and
        // automation path to the same sheet.
        filterHandleIcon = ImageView(context).apply {
            importantForAccessibility =
                View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setImageResource(UiIcon.Tune.drawableRes)
        }
        filterHandleLabel = TextView(context).apply {
            text = context.getString(R.string.dikciz_drawer_filter_handle)
            setSingleLine()
            importantForAccessibility =
                View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        filterHandle = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            contentDescription = context.getString(
                R.string.dikciz_drawer_filter_handle_description,
            )
            elevation = uiDp(UiSize.ELEVATION_MENU_DP).toFloat()
            val padH = uiDp(FILTER_HANDLE_PADDING_H_DP)
            setPadding(padH, 0, padH, 0)
            val iconPx = uiDp(FILTER_HANDLE_ICON_DP)
            addView(
                filterHandleIcon,
                LinearLayout.LayoutParams(iconPx, iconPx).apply {
                    marginEnd = uiDp(FILTER_HANDLE_GAP_DP)
                },
            )
            addView(filterHandleLabel)
            setOnClickListener {
                // A scrub or hold ends with performClick for
                // accessibility; only a plain tap (and the
                // TalkBack/automation click, which has no
                // touch) opens the picker sheet.
                if (suppressFilterHandleClick) {
                    suppressFilterHandleClick = false
                } else {
                    requestGestureFilterSheet()
                }
            }
            setOnTouchListener { view, event ->
                val handled = onFilterHandleTouch(event)
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    view.performClick()
                }
                handled
            }
        }
        paletteStyles.add { palette ->
            filterHandle.background = uiSurfaceDrawable(
                fill = palette.surfaceRaised,
                cornerDp = UiSize.CORNER_FULL_DP,
                stroke = palette.outline,
            )
            filterHandleIcon.imageTintList =
                ColorStateList.valueOf(palette.onSurface)
            filterHandleLabel.applyUiType(
                UiTypeRole.Button, color = palette.onSurface,
            )
        }
        paletteStyles.last()(UiTheme.current)
        addView(
            filterHandle,
            LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                uiDp(UiSize.TOUCH_TARGET_DP),
                Gravity.BOTTOM or Gravity.END,
            ).apply {
                marginEnd = uiDp(CONTENT_PADDING_DP)
                bottomMargin = uiDp(CONTENT_PADDING_DP)
            },
        )
        gestureOverlay = DrawerGestureFilterOverlay(context).apply {
            iconProvider = { app, sizePx ->
                this@DikcizAppDrawerView.iconProvider?.invoke(app, sizePx)
            }
        }
        paletteStyles.add { gestureOverlay.applyPalette() }
        addView(
            gestureOverlay,
            LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        // The handle stays above the overlay scrim: the
        // thumb target never dims under its own listbox.
        filterHandle.bringToFront()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (!keyboardInsetShown()) {
            restingWidthPx = width
            restingHeightPx = height
            restingPaddingBottomPx = paddingBottom
        }
        showPendingGestureOverlayIfKeyboardGone()
    }

    private fun keyboardInsetShown(): Boolean = keyboardVisible() || imeShownByInsets

    /** D29-11: the drawer's height once the keyboard has left. */
    private fun keyboardFreeHeightPx(): Int {
        val current = height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        return if (keyboardInsetShown() && restingWidthPx == width) {
            maxOf(current, restingHeightPx)
        } else {
            current
        }
    }

    /** D29-11: where the Filter handle sits once the keyboard has left. */
    private fun keyboardFreeHandleTop(): Int {
        if (!keyboardInsetShown()) return filterHandle.top
        val margin = (filterHandle.layoutParams as? LayoutParams)?.bottomMargin ?: 0
        val padding = if (restingWidthPx == width) restingPaddingBottomPx else navigationBarBottomPx
        return keyboardFreeHeightPx() - padding - margin - filterHandle.height
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // The IME resizing the window is also how a keyboard
        // the system raised on focus (not via showKeyboard)
        // announces itself; keep the hide button in step.
        updateHideKeyboardButton()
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
        openedByOwner: Boolean = true,
    ) {
        focusSearchOnOpen = focusSearch
        this.openedByOwner = openedByOwner
        openGeneration += 1
        // DW-9: freeze sort + organisation for this opening.
        frozenOrganization = drawerOrganization
        frozenSortInputs = currentSortInputs()
        applications = loadedApplications
        warmApplications = loadedApplications
        querySession.reset()
        providerQuery = null
        providersLoading = false
        scopesExpanded = false
        activeFilter = DrawerChip.All
        openedCategoryKey = null
        expandedSections = emptySet()
        scopeChipState = null
        isClosing = false
        dismissDragging = false
        keyboardDragClaimed = false
        pastCommitPoint = false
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
        filterPillSignature = null
        updateFilterPills()
        applyQuery(startQuery)
        updateFilterHandleVisibility()
        // Focus now so hardware typing lands in the field; the
        // soft keyboard comes once the list has arrived.
        if (entrance != DrawerEntrance.Finger &&
            keyboardAction() != DrawerKeyboardAction.None
        ) {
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

    /**
     * D29-4 (plan 4.5): the pure policy decides from the setting,
     * who opened the drawer, the window height, touch exploration
     * and a hardware keyboard. A typed query counts as explicit
     * search, as before.
     */
    private fun keyboardAction(
        explicitSearch: Boolean = focusSearchOnOpen ||
            currentQuery.isNotEmpty(),
    ): DrawerKeyboardAction {
        val heightDp = ((height.takeIf { it > 0 }
            ?: resources.displayMetrics.heightPixels) / density()).toInt()
        val accessibility = context.getSystemService(
            AccessibilityManager::class.java,
        )
        // A real alphabetic input device, not the configuration's
        // keyboard type: emulators and test runtimes report a
        // QWERTY configuration with no keyboard attached.
        val inputManager = context.getSystemService(
            android.hardware.input.InputManager::class.java,
        )
        val hardwareKeyboard = inputManager?.inputDeviceIds?.any { id ->
            val device = inputManager.getInputDevice(id)
            device != null && !device.isVirtual &&
                device.keyboardType ==
                InputDevice.KEYBOARD_TYPE_ALPHABETIC &&
                device.sources and InputDevice.SOURCE_KEYBOARD != 0
        } == true &&
            // The owner can ask Android to show the soft
            // keyboard even with a hardware one attached;
            // that explicit choice wins over focus-only.
            android.provider.Settings.Secure.getInt(
                context.contentResolver,
                "show_ime_with_hard_keyboard",
                0,
            ) != 1
        // A short window keeps the drawer visible beside the IME.
        searchInput.imeOptions = EditorInfo.IME_ACTION_GO or
            if (heightDp < DrawerKeyboardPolicy.SHORT_WINDOW_DP) {
                EditorInfo.IME_FLAG_NO_FULLSCREEN or
                    EditorInfo.IME_FLAG_NO_EXTRACT_UI
            } else {
                0
            }
        return DrawerKeyboardPolicy.onArrived(
            openKeyboard = drawerConfig.openKeyboard,
            explicitSearch = explicitSearch,
            openedByOwner = openedByOwner,
            windowHeightDp = heightDp,
            touchExploration =
                accessibility?.isTouchExplorationEnabled == true,
            hardwareKeyboard = hardwareKeyboard,
        )
    }

    /** Explicit search asked again while already open. */
    fun focusSearchField() {
        if (!isOpen || isClosing) return
        focusSearchOnOpen = true
        if (keyboardAction() == DrawerKeyboardAction.Raise) {
            showKeyboard()
        } else {
            searchInput.requestFocus()
        }
    }

    // AccessibilityFocus: landing TalkBack focus on the
    // search field is the point of the FocusOnly row.
    @android.annotation.SuppressLint("AccessibilityFocus")
    private fun arrived(
        fromLayout: Boolean = false,
        // Snapshot at arrival: a query typed while the first
        // layout is pending must not turn this opening into an
        // explicit-search opening after the fact.
        explicitSearch: Boolean = focusSearchOnOpen ||
            currentQuery.isNotEmpty(),
    ) {
        // The drawer is GONE until open(), so its height (the
        // short-window test, split screen included) is only
        // known after layout. A retained height from before
        // a rotation or split-screen resize while closed is
        // stale, so a pending layout also waits. The
        // generation check keeps a callback from an opening
        // that already closed out of the next one.
        val generation = openGeneration
        if ((height == 0 || isLayoutRequested) && !fromLayout) {
            viewTreeObserver.addOnGlobalLayoutListener(
                object : ViewTreeObserver.OnGlobalLayoutListener {
                    override fun onGlobalLayout() {
                        viewTreeObserver.removeOnGlobalLayoutListener(this)
                        if (isOpen && !isClosing &&
                            generation == openGeneration
                        ) {
                            arrived(
                                fromLayout = true,
                                explicitSearch = explicitSearch,
                            )
                        }
                    }
                },
            )
            return
        }
        when (keyboardAction(explicitSearch)) {
            DrawerKeyboardAction.None -> Unit
            DrawerKeyboardAction.FocusOnly -> {
                searchInput.requestFocus()
                // TalkBack: land accessibility focus on the field
                // without raising the keyboard over the reader.
                searchInput.performAccessibilityAction(
                    AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS,
                    null,
                )
            }
            DrawerKeyboardAction.Raise -> {
                searchInput.requestFocus()
                if (fromLayout) {
                    showKeyboard()
                } else {
                    searchInput.post {
                        if (isOpen && !isClosing &&
                            generation == openGeneration &&
                            keyboardAction(explicitSearch) ==
                            DrawerKeyboardAction.Raise
                        ) {
                            showKeyboard()
                        }
                    }
                }
            }
        }
    }

    private fun showKeyboard() {
        searchInput.requestFocus()
        imeRequestedAtMs = SystemClock.elapsedRealtime()
        context.getSystemService(InputMethodManager::class.java)
            ?.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT)
        updateHideKeyboardButton()
    }

    fun hideKeyboard() {
        imeRequestedAtMs = 0L
        context.getSystemService(InputMethodManager::class.java)
            ?.hideSoftInputFromWindow(windowToken, 0)
        updateHideKeyboardButton()
    }

    /** The hide button shows only while the keyboard is up. */
    private fun updateHideKeyboardButton() {
        if (!hideKeyboardButtonReady) return
        hideKeyboardButton.visibility =
            if (isOpen && isImeActive()) View.VISIBLE else View.GONE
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
        gestureFilterOpen = gestureScrub != null,
        imeVisible = isImeActive(),
        hasQuery = currentQuery.isNotEmpty(),
        scopesExpanded = scopesExpanded,
        hasOpenedCategoryItem = openedCategoryKey != null,
        hasActiveFilter = activeFilter != DrawerChip.All,
    )

    /** Predictive Back peek only when Back will close the drawer. */
    fun willCloseOnBack(): Boolean =
        isOpen && DrawerBackPolicy.willCloseDrawer(
            currentBackState(), backMode,
        )

    /**
     * DW-4: execute one hierarchical Back step. Every layer
     * except [DrawerBackAction.CloseDrawer] is handled here;
     * closing is the host's (animated), so it is only reported.
     */
    fun handleBackStep(): DrawerBackAction {
        if (!isOpen) return DrawerBackAction.Ignore
        val action = DrawerBackPolicy.resolve(currentBackState(), backMode)
        when (action) {
            DrawerBackAction.Ignore,
            DrawerBackAction.CloseDrawer,
            -> Unit
            // DW-11: Back mid-scrub cancels and restores.
            DrawerBackAction.DismissGestureFilter -> cancelGestureFilter()
            DrawerBackAction.CloseCategoryItem -> closeCategoryItem()
            DrawerBackAction.HideKeyboard -> {
                hideKeyboard()
                searchInput.clearFocus()
            }
            DrawerBackAction.ClearQuery -> clearSearch()
            DrawerBackAction.CollapseScopes -> {
                scopesExpanded = false
                scopeChipState = null
                rebuildScopeChips(
                    DikcizSearchGrammar.parse(currentQuery).scope,
                )
            }
            DrawerBackAction.ClearFilter -> {
                selectFilter(DrawerChip.All)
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

    /** Category and filter sources for the drawer. */
    fun setCategorySources(
        newCategories: List<DrawerCategory>,
        hasContacts: Boolean,
    ) {
        if (categories == newCategories && contactsAvailable == hasContacts) return
        categories = newCategories
        contactsAvailable = hasContacts
        if (!isOpen) return
        // DW-11 sectors are not overflow chips: Recent
        // survives a source refresh, More rebinds to the
        // fresh categories it merged (or clears if they went).
        val kept = when (val filter = activeFilter) {
            DrawerChip.Recent -> filter
            is DrawerChip.More -> {
                val fresh = categories.filter { category ->
                    filter.categories.any { it.id == category.id }
                }
                if (fresh.isEmpty() && !filter.includeWork &&
                    !filter.includeRecent && !filter.includeUngrouped
                ) {
                    null
                } else {
                    filter.copy(categories = fresh)
                }
            }
            else -> DrawerChips.chips(
                applications, categories, contactsAvailable,
            ).firstOrNull { it.key == filter.key }
        }
        val changed = kept != activeFilter
        activeFilter = kept ?: DrawerChip.All
        // An opened category that vanished returns to the grid.
        if (openedCategoryKey != null &&
            openedCategoryKey !in DrawerBrowsePlanner.sectionKeys(
                applications, categories, workState != null,
            )
        ) {
            openedCategoryKey = null
        }
        if (changed) {
            restartQuery()
        } else {
            renderCurrentState(scrollToTop = false)
        }
    }

    /** Takes the saved choice; grouping leaves any filter. */
    fun applyBrowseMode(mode: DrawerBrowseMode) {
        if (browseMode == mode) return
        browseMode = mode
        if (!isOpen) return
        val leavesFilter = mode == DrawerBrowseMode.Grouped &&
            activeFilter != DrawerChip.All
        if (leavesFilter) activeFilter = DrawerChip.All
        if (mode != DrawerBrowseMode.Grouped) openedCategoryKey = null
        if (leavesFilter) {
            restartQuery()
        } else {
            renderCurrentState(scrollToTop = true)
        }
    }

    internal fun isGroupedNow(): Boolean = DrawerBrowsePlanner.isGrouped(
        browseMode, applications, categories, activeFilter, currentQuery,
    )

    /** Section keys currently on screen, for Collapse/Expand all. */
    internal fun shownSectionKeys(): Set<String> =
        groupedSectionPositions.keys

    /**
     * Header or `+N` tap. Remember mode persists the fold;
     * Collapsed and OneRow toggle this opening's expansion
     * set and save nothing.
     */
    private fun toggleSection(sectionKey: String) {
        when (frozenOrganization.effectiveSectionCollapseMode) {
            DrawerSectionCollapseMode.Remember -> {
                collapsedSections = if (sectionKey in collapsedSections) {
                    collapsedSections - sectionKey
                } else {
                    collapsedSections + sectionKey
                }
                onCollapsedSectionsChanged?.invoke(collapsedSections)
            }
            DrawerSectionCollapseMode.Collapsed,
            DrawerSectionCollapseMode.OneRow,
            -> {
                expandedSections = if (sectionKey in expandedSections) {
                    expandedSections - sectionKey
                } else {
                    expandedSections + sectionKey
                }
            }
        }
        renderCurrentState(scrollToTop = false)
    }

    /** Overflow Collapse/Expand all, in the current mode's terms. */
    fun collapseExpandAll(expand: Boolean) {
        val keys = DrawerBrowsePlanner.sectionKeys(
            applications, categories, workState != null,
        )
        when (frozenOrganization.effectiveSectionCollapseMode) {
            DrawerSectionCollapseMode.Remember -> {
                collapsedSections = if (expand) emptySet() else keys
                onCollapsedSectionsChanged?.invoke(collapsedSections)
            }
            DrawerSectionCollapseMode.Collapsed,
            DrawerSectionCollapseMode.OneRow,
            -> expandedSections = if (expand) keys else emptySet()
        }
        if (isOpen) renderCurrentState(scrollToTop = false)
    }

    private fun holdSection(sectionKey: String, header: View) {
        val category = categories.firstOrNull {
            DrawerChip.Category(it).key == sectionKey
        } ?: return
        onCategoryHold?.invoke(category, header)
    }

    /** Category Items card tap: open the category inline. */
    fun openCategoryItem(sectionKey: String) {
        if (openedCategoryKey == sectionKey) return
        openedCategoryKey = sectionKey
        hideKeyboard()
        renderCurrentState(scrollToTop = true)
    }

    /** Back from an opened category to the card grid. */
    fun closeCategoryItem() {
        if (openedCategoryKey == null) return
        openedCategoryKey = null
        renderCurrentState(scrollToTop = true)
    }

    /** Overflow Search scopes toggle. */
    fun toggleScopes() {
        scopesExpanded = !scopesExpanded
        scopeChipState = null
        rebuildScopeChips(DikcizSearchGrammar.parse(currentQuery).scope)
    }

    internal val scopesShown: Boolean
        get() = scopesExpanded

    /**
     * Set the active filter from the overflow menu (DW-11:
     * the thumb handle). Filtering never writes the search
     * field; typing searches inside the filter.
     */
    fun selectFilter(filter: DrawerChip) {
        activeFilter = filter
        openedCategoryKey = null
        restartQuery()
    }

    private fun restartQuery() {
        querySession.reset()
        providerQuery = null
        applyQuery(currentQuery)
    }

    private fun filterApplications(
        source: List<DikcizLaunchableApp>,
    ): List<DikcizLaunchableApp> = DrawerChips.filter(
        source, activeFilter, categories,
        frozenSortInputs.lastUsedMsByPackage,
    )

    // ---- DW-11 bottom-thumb gesture filter ----

    /** Sectors for the current opening, cap fitted to height. */
    internal fun buildGestureSectors(): List<FilterSector> =
        DrawerGestureFilterModel.buildSectors(
            applications = applications,
            categories = categories,
            sortInputs = frozenSortInputs,
            maxSectors = gestureSectorCap(),
            titles = gestureTitles(),
            excludedKeys = gestureExcludedKeys,
        )

    private fun gestureSectorCap(): Int {
        val usableDp = keyboardFreeHeightPx() / density() -
            GESTURE_TOP_RESERVE_DP - GESTURE_HANDLE_ZONE_DP
        return (usableDp / GESTURE_MIN_ROW_DP).toInt().coerceIn(
            GESTURE_MIN_SECTORS,
            DrawerGestureFilterModel.DEFAULT_MAX_SECTORS,
        )
    }

    private fun gestureTitles() = DrawerGestureTitles(
        work = context.getString(R.string.dikciz_drawer_chip_work),
        recent = context.getString(R.string.dikciz_drawer_chip_recent),
        ungrouped = context.getString(R.string.dikciz_drawer_chip_ungrouped),
        more = context.getString(R.string.dikciz_drawer_chip_more),
    )

    /**
     * D29-11: the map of [sectors]: the one the warm plan
     * built off main when it still matches, else built now.
     */
    internal fun gestureMinimap(sectors: List<FilterSector>): DrawerMinimap {
        val warm = warmCache.minimapFor(
            applications, categories, frozenSortInputs, gestureExcludedKeys,
        )
        val matches = warm != null &&
            warm.bands.map { Triple(it.sectorKey, it.title, it.total) } ==
            sectors.map { Triple(it.key, it.title, it.memberCount) }
        return warm?.takeIf { matches } ?: DrawerMinimapModel.build(
            sectors, applications, categories, frozenSortInputs, gestureExcludedKeys,
        )
    }

    /** D29-11: the icons of [map] that are loaded already, by target key. */
    internal fun cachedMinimapIcons(map: DrawerMinimap): Map<String, Drawable> {
        val keys = map.bands.flatMapTo(HashSet()) { it.appKeys }
        return cachedIconProvider?.invoke(
            applications.filter { it.serializedTargetKey in keys },
        ).orEmpty()
    }

    /**
     * The handle shows only while it can do something: the
     * drawer is open and some sector exists. D29-4: it stays
     * visible above the keyboard, clearing the IME and
     * navigation bar insets; using it puts the keyboard away.
     */
    internal fun updateFilterHandleVisibility() {
        val params = filterHandle.layoutParams as? LayoutParams
        // The host already pads this view for the IME, so
        // the handle clears the keyboard with its usual
        // margin; adding the IME inset here would
        // double-count and push it to the top.
        val bottom = uiDp(CONTENT_PADDING_DP) +
            navigationBarBottomPx
        if (params != null && params.bottomMargin != bottom) {
            params.bottomMargin = bottom
            filterHandle.layoutParams = params
        }
        val hasSectors = applications.isNotEmpty() &&
            (categories.isNotEmpty() ||
                applications.any {
                    it.userSerialNumber !=
                        AppTargetKey.PERSONAL_USER_SERIAL
                } ||
                frozenSortInputs.lastUsedMsByPackage.values.any { it > 0L })
        filterHandle.visibility = if (
            isOpen && !isClosing && hasSectors
        ) {
            View.VISIBLE
        } else {
            View.GONE
        }
        ViewCompat.setStateDescription(
            filterHandle,
            filterName() ?: context.getString(
                R.string.dikciz_drawer_chip_all,
            ),
        )
        val bottomPadding = if (filterHandle.visibility == View.VISIBLE) {
            uiDp(FILTER_HANDLE_CLEARANCE_DP) +
                navigationBarBottomPx
        } else {
            0
        }
        if (recyclerView.paddingBottom != bottomPadding) {
            recyclerView.setPaddingRelative(
                recyclerView.paddingStart, 0,
                recyclerView.paddingEnd, bottomPadding,
            )
        }
    }

    private fun requestGestureFilterSheet() {
        if (!isOpen || isClosing) return
        // D29-4: the keyboard goes first and does not come back.
        if (isImeActive()) {
            hideKeyboard()
            searchInput.clearFocus()
        }
        val sectors = buildGestureSectors()
        if (sectors.isEmpty()) return
        onGestureFilterSheetRequested?.invoke(sectors)
    }

    /**
     * A sheet row was picked: the same apply the scrub
     * release keeps (jump when configured and grouped,
     * filter otherwise). Null is the All row.
     */
    internal fun applyGestureSectorChoice(sector: FilterSector?) {
        val jump = frozenOrganization.effectiveGestureFilterMode ==
            DrawerGestureFilterMode.Jump && isGroupedNow()
        if (sector == null) {
            if (jump) {
                layoutManager.scrollToPositionWithOffset(0, 0)
            } else if (activeFilter != DrawerChip.All) {
                selectFilter(DrawerChip.All)
            }
            return
        }
        if (jump) {
            jumpToSector(sector)
        } else {
            selectFilter(sector.toChip(categories))
        }
    }

    private fun onFilterHandleTouch(event: MotionEvent): Boolean {
        if (!isOpen || isClosing) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                filterHandle.parent
                    ?.requestDisallowInterceptTouchEvent(true)
                val keyboardWasUp = isImeActive()
                if (keyboardWasUp) {
                    // Measured before it goes: the map is laid
                    // out for the height the drawer is getting.
                    hideKeyboard()
                    searchInput.clearFocus()
                }
                beginGestureFilter(event, keyboardWasUp)
            }
            MotionEvent.ACTION_MOVE -> moveGestureFilter(event)
            MotionEvent.ACTION_UP -> endGestureFilter(event, apply = true)
            MotionEvent.ACTION_POINTER_DOWN,
            MotionEvent.ACTION_CANCEL,
            -> endGestureFilter(event, apply = false)
            else -> return false
        }
        return true
    }

    private fun beginGestureFilter(event: MotionEvent, keyboardWasUp: Boolean) {
        dropPendingGestureOverlay()
        gestureSectors = buildGestureSectors()
        if (gestureSectors.isEmpty()) {
            gestureScrub = null
            return
        }
        filterBeforeGesture = activeFilter
        gestureJumpMode =
            frozenOrganization.effectiveGestureFilterMode ==
            DrawerGestureFilterMode.Jump && isGroupedNow()
        // Screen coordinates: the handle moves when the
        // keyboard leaves, the finger does not.
        gestureDownY = event.rawY
        gestureThumbDownY = filterHandle.top - paddingTop + event.y
        gestureThumbY = gestureThumbDownY
        gestureDownAtMs = event.eventTime
        val firstVisible = layoutManager.findFirstVisibleItemPosition()
        gestureScrollBefore = if (firstVisible >= 0) {
            val top = recyclerView
                .findViewHolderForAdapterPosition(firstVisible)
                ?.itemView?.top?.minus(recyclerView.paddingTop) ?: 0
            firstVisible to top
        } else {
            null
        }
        val anchor = gestureSectors.indexOfFirst {
            it.key == activeFilter.key
        }
        val heightDp = keyboardFreeHeightPx() / density()
        gestureScrub = DrawerGestureScrub(
            sectorCount = gestureSectors.size,
            stepDp = DrawerGestureFilterModel.stepDp(
                gestureSectors.size,
                heightDp - GESTURE_HANDLE_ZONE_DP,
            ),
            anchorIndex = anchor,
            hasPriorSelection = activeFilter != DrawerChip.All,
        )
        val bottomPx = keyboardFreeHandleTop() - paddingTop - uiDp(GESTURE_LIST_GAP_DP)
        val thumbX = filterHandle.left - paddingLeft + filterHandle.width / 2f
        val show = Runnable {
            pendingGestureOverlay = null
            val scrub = gestureScrub ?: return@Runnable
            val map = gestureMinimap(gestureSectors)
            gestureOverlay.show(
                newSectors = gestureSectors,
                selected = scrub.selectedIndex,
                status = gestureStatusText(scrub.selectedIndex),
                thumbCenterX = thumbX,
                thumbCenterY = gestureThumbY,
                bottomPx = bottomPx,
                minimap = map,
                cachedIcons = cachedMinimapIcons(map),
            )
        }
        // D29-11: with the keyboard up, draw once it has
        // gone or after 150ms, whichever comes first.
        if (keyboardWasUp) {
            pendingGestureOverlay = show
            postDelayed(show, KEYBOARD_LEAVE_MS)
        } else {
            show.run()
        }
    }

    private fun showPendingGestureOverlayIfKeyboardGone() {
        val show = pendingGestureOverlay ?: return
        if (keyboardInsetShown()) return
        removeCallbacks(show)
        // Not inside this layout or insets pass: the
        // overlay requests its own.
        post(show)
        pendingGestureOverlay = null
    }

    private fun dropPendingGestureOverlay() {
        pendingGestureOverlay?.let(::removeCallbacks)
        pendingGestureOverlay = null
    }

    private fun moveGestureFilter(event: MotionEvent) {
        val scrub = gestureScrub ?: return
        val upDp = (gestureDownY - event.rawY) / density()
        val previous = scrub.selectedIndex
        val index = scrub.update(upDp)
        if (index != previous) {
            UiHaptics.perform(filterHandle, UiHaptic.Step)
            applyGestureIndex(index)
        }
        gestureThumbY = gestureThumbDownY + event.rawY - gestureDownY
        gestureOverlay.update(
            selected = index,
            status = gestureStatusText(index),
            thumbCenterY = gestureThumbY,
        )
    }

    private fun endGestureFilter(event: MotionEvent, apply: Boolean) {
        val scrub = gestureScrub ?: return
        gestureScrub = null
        hideGestureOverlay()
        if (!apply) {
            // Cancel, second finger: restore exactly what
            // the gesture started from, and suppress the
            // performClick the final finger-up fires.
            suppressFilterHandleClick = true
            if (gestureJumpMode) {
                gestureScrollBefore?.let { (position, offset) ->
                    layoutManager.scrollToPositionWithOffset(position, offset)
                }
            } else if (activeFilter != filterBeforeGesture) {
                selectFilter(filterBeforeGesture)
            }
            return
        }
        val tapped = !scrub.moved &&
            event.eventTime - gestureDownAtMs < GESTURE_TAP_MS
        // Plain tap: performClick opens the accessible
        // picker. A scrub or plain hold suppresses it and
        // changes nothing beyond the live filter.
        suppressFilterHandleClick = !tapped
    }

    /** Back, focus loss or close mid-scrub: restore and hide. */
    internal fun cancelGestureFilter() {
        if (gestureScrub == null) return
        gestureScrub = null
        hideGestureOverlay()
        if (gestureJumpMode) {
            gestureScrollBefore?.let { (position, offset) ->
                layoutManager.scrollToPositionWithOffset(position, offset)
            }
        } else if (activeFilter != filterBeforeGesture) {
            selectFilter(filterBeforeGesture)
        }
    }

    private fun hideGestureOverlay() {
        dropPendingGestureOverlay()
        gestureOverlay.hide()
    }

    private fun applyGestureIndex(index: Int) {
        val scrub = gestureScrub ?: return
        if (index < 0) {
            // Centre after an excursion clears; small wobble
            // with a vanished anchor keeps the prior filter.
            if (!scrub.moved) return
            if (gestureJumpMode) {
                layoutManager.scrollToPositionWithOffset(0, 0)
            } else if (activeFilter != DrawerChip.All) {
                selectFilter(DrawerChip.All)
            }
            announceGestureSelection(null)
            return
        }
        val sector = gestureSectors.getOrNull(index) ?: return
        if (gestureJumpMode) {
            jumpToSector(sector)
        } else {
            val chip = sector.toChip(categories)
            if (chip != activeFilter) selectFilter(chip)
        }
        announceGestureSelection(sector)
    }

    private fun jumpToSector(sector: FilterSector) {
        if (openedCategoryKey != null) closeCategoryItem()
        val key = when {
            sector.categoryIds.isNotEmpty() ->
                "category.${sector.categoryIds.first()}"
            sector.includeUngrouped -> DrawerChip.Ungrouped.key
            sector.includeWork -> DrawerChip.Work.key
            else -> null
        }
        val position = key?.let { groupedSectionPositions[it] }
        if (position != null) {
            layoutManager.scrollToPositionWithOffset(position, 0)
        } else {
            // Recent has no section; its jump is the top.
            layoutManager.scrollToPositionWithOffset(0, 0)
        }
    }

    private fun gestureStatusText(index: Int): String {
        val sector = gestureSectors.getOrNull(index)
        return if (sector != null) {
            context.getString(
                R.string.dikciz_drawer_gesture_status,
                sector.title, sector.memberCount,
            )
        } else if (gestureJumpMode) {
            context.getString(R.string.dikciz_drawer_gesture_slide_jump)
        } else {
            context.getString(R.string.dikciz_drawer_gesture_slide)
        }
    }

    private fun announceGestureSelection(sector: FilterSector?) {
        val label = sector?.let {
            DikcizCategoryPreview.talkBackLabel(
                it.title, it.memberCount,
                it.previewApps.map { app -> app.label },
            )
        } ?: context.getString(R.string.dikciz_drawer_chip_all)
        filterHandle.announceForAccessibility(label)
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
        // DW-11: a scrub never outlives the drawer; the
        // filter it applied live resets with the rest.
        gestureScrub = null
        hideGestureOverlay()
        suppressQueryUpdates = true
        try {
            clearSearch()
        } finally {
            suppressQueryUpdates = false
        }
        slide.reset()
        isClosing = false
        dismissDragging = false
        keyboardDragClaimed = false
        hideKeyboard()
        visibility = View.GONE
        applications = emptyList()
        hiddenApplications = emptyList()
        activeFilter = DrawerChip.All
        openedCategoryKey = null
        expandedSections = emptySet()
        scopeChipState = null
        querySession.reset()
        providerGeneration += 1
        providerQuery = null
        providersLoading = false
        // DW-12: the bound browse items, section
        // positions, recycled pool and sort/search
        // inputs stay resident while GONE, so a repeat
        // unchanged opening repaints the retained plan
        // with no replan and no adapter notify. Trim
        // evicts them; the host clears automation views
        // and a GONE drawer exposes nothing to TalkBack.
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
    }

    // ---- Swipe down to close: the open movement, reversed ----

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (isClosing) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dismissDownX = event.rawX
                dismissDownY = event.rawY
                dismissDragging = false
                keyboardDragClaimed = false
                imeVisibleAtDown = isImeActive()
                categoryOpenAtDown = openedCategoryKey != null
                filterActiveAtDown = activeFilter != DrawerChip.All
                gestureFilterOpenAtDown = gestureScrub != null
                dismissStartedAtListTop = isListAtTop() ||
                    event.y < listTopInDrawer()
                dismissVelocity?.recycle()
                dismissVelocity = VelocityTracker.obtain()
                trackDismiss(event)
            }
            MotionEvent.ACTION_MOVE -> if (claimDrag(event)) return true
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dismissStartedAtListTop = false
            }
        }
        return dismissDragging || keyboardDragClaimed
    }

    /**
     * D29-4: a downward drag that started with the keyboard up
     * hides it once and consumes the rest of the gesture; it can
     * never dismiss the drawer or bring the keyboard back. With
     * the keyboard down, the old dismiss claim applies.
     */
    private fun claimDrag(event: MotionEvent): Boolean {
        trackDismiss(event)
        if (dismissDragging || keyboardDragClaimed) return false
        val dx = event.rawX - dismissDownX
        val dy = event.rawY - dismissDownY
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        if (dy <= kotlin.math.abs(dx)) return false
        return when (
            DrawerDragPolicy.owner(
                imeVisibleAtDown = imeVisibleAtDown,
                listAtTopAtDown = dismissStartedAtListTop,
                deltaY = dy,
                touchSlop = slop,
                mode = backMode,
                hasOpenedCategoryItem = categoryOpenAtDown,
                hasActiveFilter = filterActiveAtDown,
                gestureFilterOpen = gestureFilterOpenAtDown,
            )
        ) {
            DrawerDragOwner.Keyboard -> {
                keyboardDragClaimed = true
                parent?.requestDisallowInterceptTouchEvent(true)
                hideKeyboard()
                searchInput.clearFocus()
                true
            }
            DrawerDragOwner.Dismiss -> {
                if (DikcizDrawerDismiss.shouldIntercept(
                        dismissStartedAtListTop, dx, dy, slop,
                    )
                ) {
                    beginDismissDrag()
                    true
                } else {
                    false
                }
            }
            DrawerDragOwner.LayerStep -> {
                // Layered like Back inside category/filter/
                // scrub: one step, rest of gesture consumed.
                keyboardDragClaimed = true
                parent?.requestDisallowInterceptTouchEvent(true)
                if (handleBackStep() ==
                    DrawerBackAction.CloseDrawer
                ) {
                    onCloseRequested?.invoke()
                }
                true
            }
            DrawerDragOwner.List, null -> false
        }
    }

    private fun beginDismissDrag() {
        dismissDragging = true
        pastCommitPoint = false
        parent?.requestDisallowInterceptTouchEvent(true)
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
        if (keyboardDragClaimed) {
            // The keyboard is away; swallow the rest so this
            // gesture cannot turn into a dismiss.
            if (event.actionMasked == MotionEvent.ACTION_UP ||
                event.actionMasked == MotionEvent.ACTION_CANCEL
            ) {
                keyboardDragClaimed = false
                performClick()
            }
            return true
        }
        if (!dismissDragging) {
            // No child took the finger (the header): intercept
            // is not asked again, so the claim happens here.
            if (event.actionMasked == MotionEvent.ACTION_MOVE) {
                claimDrag(event)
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
        // D29-4: an abandoned drag never brings the keyboard back.
        slide.settle(!closes, upwardVelocity) {
            isClosing = false
            if (closes) {
                onDismissedByGesture?.invoke()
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
    /**
     * D30-1, API <33: with no overlay Back callback the IME
     * would steal Back at the drawer top. In one-press mode
     * at the top (no category/filter/scrub) consume
     * ACTION_DOWN and close; repeats are consumed and
     * ignored, ACTION_UP is consumed so nothing else also
     * handles it. Layered mode and sub-views pass through:
     * the IME/activity ladder applies there.
     */
    override fun dispatchKeyEventPreIme(event: KeyEvent): Boolean {
        if (!isOpen ||
            event.keyCode != KeyEvent.KEYCODE_BACK ||
            !DrawerBackPolicy.consumePreImeBack(
                android.os.Build.VERSION.SDK_INT,
                currentBackState(),
                backMode,
            )
        ) {
            return super.dispatchKeyEventPreIme(event)
        }
        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount == 0 && !isClosing) {
                    onCloseRequested?.invoke()
                }
            }
            KeyEvent.ACTION_UP -> Unit
            else -> return super.dispatchKeyEventPreIme(event)
        }
        return true
    }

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
        val query = DrawerChips.effectiveQuery(typed, activeFilter)
        val syncProviders = if (query.isBlank()) {
            emptyList()
        } else {
            syncExactProviderLookup?.invoke(query).orEmpty()
        }
        val queryChanged = querySession.onQuery(
            query = query,
            applications = filterApplications(applications),
            hiddenApplications = filterApplications(hiddenApplications),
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
        is DrawerItem.CategoryCardEntry -> {
            openCategoryItem(item.sectionKey)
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
        val appCount: Int
        val providerCount: Int
        if (isSearching) {
            browseSectionPositions = emptyMap()
            letterBar.setLetters(emptyList())
            letterBubble.hideBubble()
            recyclerView.setPaddingRelative(0, 0, uiDp(CONTENT_PADDING_DP), 0)
            val items = querySession.buildSearchItems(
                inputs = currentInputs(),
                copy = drawerCopy(),
                providersLoading = providersLoading,
                noAppMessage = filterName()?.let {
                    context.getString(
                        R.string.dikciz_drawer_chip_empty,
                        it,
                        query.trim(),
                    )
                },
            )
            if (layoutManager.spanCount != layout.columns) {
                layoutManager.spanCount = layout.columns
            }
            val firstActionable = items.indexOfFirst { it.actionable }
            val marked = if (scrollToTop) {
                firstActionable
            } else {
                adapter.markedPosition.takeIf {
                    it in items.indices && items[it].actionable
                } ?: firstActionable
            }
            adapter.submitItems(items, marked)
            // Search items are not the retained browse
            // plan; returning to browse resubmits it.
            lastSubmittedPlanKey = null
            lastSubmittedItems = null
            lastSubmittedSuggestions = null
            if (scrollToTop) {
                layoutManager.scrollToPositionWithOffset(0, 0)
            }
            groupedSectionPositions = emptyMap()
            appCount = querySession.visibleApps.size
            providerCount = querySession.displayedProviders.size
        } else {
            // DW-12: zero-query browse paints a prepared
            // plan. A whole-key cache hit skips planning
            // and collation; a miss builds synchronously
            // (correctness first) and warms the cache for
            // the next opening.
            val key = planKey()
            val plan = warmCache.get(
                key, applications, frozenSortInputs,
            ) ?: DrawerBrowsePlanBuilder
                .build(
                    browseInputs(
                        key = key,
                        sourceApplications = applications,
                        filter = activeFilter,
                        opened = openedCategoryKey,
                        expanded = expandedSections,
                        organization = frozenOrganization,
                        sortInputs = frozenSortInputs,
                    ),
                )
                .also { warmCache.store(it) }
            applyPreparedPlan(plan, scrollToTop)
            appCount = plan.appCount
            providerCount = 0
        }
        updateFilterPills()
        rebuildScopeChips(DikcizSearchGrammar.parse(query).scope)

        // Automation keeps the full total; people see apps (N1).
        val resultCount = appCount + providerCount
        countView.text = resources.getQuantityString(
            R.plurals.dikciz_app_drawer_count,
            appCount,
            appCount,
        )
        countView.visibility = when {
            resources.configuration.fontScale >= 1.8f -> View.GONE
            isSearching && appCount == 0 -> View.INVISIBLE
            else -> View.VISIBLE
        }
        clearSearchButton.visibility = if (query.isEmpty()) View.GONE else View.VISIBLE
        emptyStateView.text = if (isSearching) {
            context.getString(R.string.dikciz_drawer_no_app_matches, query.trim())
        } else {
            context.getString(R.string.dikciz_drawer_no_apps)
        }
        emptyStateView.contentDescription = emptyStateView.text
        updateFilterHandleVisibility()
        onResultsRendered?.invoke(resultCount)
    }

    /** Category Items cards: 2 across, 3 on wide screens. */
    private fun cardColumns(): Int =
        if (usableGridWidthDp() >= CARD_WIDE_WIDTH_DP) 3 else 2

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
            activeFilter == DrawerChip.All &&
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

    private fun filterName(): String? = filterNameFor(activeFilter)

    private fun filterNameFor(filter: DrawerChip): String? = when (filter) {
        DrawerChip.All -> null
        DrawerChip.Work -> context.getString(R.string.dikciz_drawer_chip_work)
        is DrawerChip.Category -> filter.category.title
        DrawerChip.Ungrouped ->
            context.getString(R.string.dikciz_drawer_chip_ungrouped)
        DrawerChip.Contacts ->
            context.getString(R.string.dikciz_drawer_chip_contacts)
        DrawerChip.Recent ->
            context.getString(R.string.dikciz_drawer_chip_recent)
        is DrawerChip.More ->
            context.getString(R.string.dikciz_drawer_chip_more)
    }

    private fun scopeName(scope: DikcizSearchScope): String =
        context.getString(
            when (scope) {
                DikcizSearchScope.Apps -> R.string.dikciz_drawer_scope_apps
                DikcizSearchScope.Groups -> R.string.dikciz_drawer_scope_groups
                DikcizSearchScope.Settings ->
                    R.string.dikciz_drawer_scope_settings
                DikcizSearchScope.Actions ->
                    R.string.dikciz_drawer_scope_actions
                DikcizSearchScope.Files -> R.string.dikciz_drawer_scope_files
                DikcizSearchScope.Calendar ->
                    R.string.dikciz_drawer_scope_calendar
                DikcizSearchScope.Help -> R.string.dikciz_drawer_scope_help
                DikcizSearchScope.Contacts ->
                    R.string.dikciz_drawer_chip_contacts
                DikcizSearchScope.Notifications ->
                    R.string.frecency_app_menu_notifications
            },
        )

    /**
     * DW-10 active filter pill row: 0dp (GONE) while
     * unfiltered, one pill per active layer otherwise
     * (`Finance - 14 x`, `Scope: Files x`). Tapping a pill
     * clears that layer; Back clears them in policy order.
     * Rebuilt only when its signature changes, so typing
     * never drops focus from a pill.
     */
    private fun updateFilterPills() {
        // in:/tag: group operators light the same pill as g:.
        val scope = DikcizSearchGrammar.parse(currentQuery).scope
            ?: DikcizSearchScope.Groups.takeIf { hasGroupOperator() }
        val filterCount = if (
            activeFilter == DrawerChip.All ||
            activeFilter == DrawerChip.Contacts
        ) {
            null
        } else {
            filterApplications(applications).size
        }
        val signature = "${activeFilter.key}|$filterCount|$scope"
        if (signature == filterPillSignature) return
        filterPillSignature = signature
        filterPillRow.removeAllViews()
        filterPillViews.clear()
        filterName()?.let { name ->
            val label = if (filterCount != null) {
                "$name \u00b7 $filterCount \u00d7"
            } else {
                "$name \u00d7"
            }
            val pill = UiChip(context).configure(
                label = label,
                selected = true,
                onClick = { selectFilter(DrawerChip.All) },
            )
            pill.contentDescription = context.getString(
                R.string.dikciz_drawer_filter_clear, name,
            )
            filterPillViews[activeFilter.key] = pill
            filterPillRow.addView(
                pill,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { marginEnd = uiDp(FILTER_PILL_GAP_DP) },
            )
        }
        if (scope != null) {
            val name = scopeName(scope)
            val label = context.getString(
                R.string.dikciz_drawer_filter_scope, name,
            ) + " \u00d7"
            val pill = UiChip(context).configure(
                label = label,
                selected = true,
                onClick = { clearScope() },
            )
            pill.contentDescription = context.getString(
                R.string.dikciz_drawer_filter_clear, label,
            )
            filterPillViews["scope"] = pill
            filterPillRow.addView(
                pill,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        filterPillRow.visibility =
            if (filterPillViews.isEmpty()) View.GONE else View.VISIBLE
        onFilterPillsChanged?.invoke()
    }

    private fun hasGroupOperator(): Boolean =
        currentQuery.split(Regex("\\s+")).any { token ->
            val lower = token.lowercase()
            (lower.startsWith("in:") && lower.length > 3) ||
                (lower.startsWith("tag:") && lower.length > 4)
        }

    private fun clearScope() {
        if (hasGroupOperator()) {
            val kept = currentQuery.split(Regex("\\s+"))
                .filter { token ->
                    val lower = token.lowercase()
                    !lower.startsWith("in:") && !lower.startsWith("tag:")
                }
                .joinToString(" ")
            searchInput.setText(kept)
            searchInput.setSelection(kept.length)
        }
        if (DikcizSearchGrammar.parse(currentQuery).scope != null) {
            applyScopePrefix("")
        }
    }

    private fun rebuildScopeChips(activeScope: DikcizSearchScope?) {
        val gap = uiDp(FILTER_PILL_GAP_DP)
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
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        // DW-11: losing the window mid-scrub cancels it.
        if (!hasWindowFocus) cancelGestureFilter()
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
        const val FILTER_PILL_TOP_MARGIN_DP = 8
        const val FILTER_PILL_GAP_DP = 8
        const val TOP_BAR_GAP_DP = 4
        const val CARD_WIDE_WIDTH_DP = 560
        const val EMPTY_QUERY = ""
        const val ICON_BUTTON_PADDING_DP = 8
        const val BACK_PEEK_FRACTION = 0.08f
        const val VELOCITY_UNITS_PER_SECOND = 1000
        const val LETTER_BAR_LANE_DP = 32
        const val LETTER_BUBBLE_END_MARGIN_DP = 56
        const val LIST_TOP_MARGIN_DP = 8
        const val SEARCH_FIELD_HEIGHT_DP = 50
        const val SEARCH_HORIZONTAL_PADDING_DP = 12
        const val SEARCH_ICON_GAP_DP = 10
        const val SEARCH_ICON_SIZE_DP = 20
        const val SUGGESTED_STRIP_TOP_MARGIN_DP = 4
        const val IME_REQUEST_LAG_MS = 350L
        const val FILTER_HANDLE_PADDING_H_DP = 14
        const val FILTER_HANDLE_ICON_DP = 20
        const val FILTER_HANDLE_GAP_DP = 6
        const val FILTER_HANDLE_CLEARANCE_DP = 72
        const val GESTURE_TOP_RESERVE_DP = 112
        const val GESTURE_HANDLE_ZONE_DP = 80
        const val GESTURE_MIN_ROW_DP = 36
        const val GESTURE_MIN_SECTORS = 6
        const val GESTURE_LIST_GAP_DP = 8
        const val GESTURE_TAP_MS = 300L
        const val KEYBOARD_LEAVE_MS = 150L
    }
}
