package org.fossify.home.dikciz.drawer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Rect
import android.app.role.RoleManager
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.os.UserHandle
import android.os.UserManager
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.content.ContextCompat
import org.fossify.home.R
import org.fossify.home.dikciz.AppSurface
import org.fossify.home.dikciz.AppTargetKey
import org.fossify.home.dikciz.DikcizActor
import org.fossify.home.dikciz.DikcizActorContext
import org.fossify.home.dikciz.DikcizActorPipeline
import org.fossify.home.dikciz.DikcizAppCategory
import org.fossify.home.dikciz.DikcizBridgeCommands
import org.fossify.home.dikciz.DikcizBridges
import org.fossify.home.dikciz.DikcizCategories
import org.fossify.home.dikciz.DikcizCategoriesConfiguration
import org.fossify.home.dikciz.DikcizCategoryOrganization
import org.fossify.home.dikciz.DikcizCategoryProposals
import org.fossify.home.dikciz.DikcizDrawerOrganization
import org.fossify.home.dikciz.DrawerAppSortMode
import org.fossify.home.dikciz.DrawerBrowseMode
import org.fossify.home.dikciz.DrawerCategoryOrderMode
import org.fossify.home.dikciz.DrawerCategoryPresentation
import org.fossify.home.dikciz.SettingsScreenId
import org.fossify.home.dikciz.DikcizAppActionType
import org.fossify.home.dikciz.DikcizAppDrawerView
import org.fossify.home.dikciz.DrawerEntrance
import org.fossify.home.dikciz.DrawerWorkState
import org.fossify.home.dikciz.DikcizAutomationRequestException
import org.fossify.home.dikciz.DikcizAutomationUiSuppression
import org.fossify.home.dikciz.DikcizDrawerPriorPolicy
import org.fossify.home.dikciz.DikcizFrecencyConfiguration
import org.fossify.home.dikciz.DikcizFreeze
import org.fossify.home.dikciz.DikcizHomeActivity
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_APP_DRAWER_CLOSED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_APP_DRAWER_FILTERED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_APP_DRAWER_OPENED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_ENTRY_COUNT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_RESULT_COUNT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_SOURCE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.NO_PACKAGE_FLAGS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_DRAWER
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_DRAWER_APP_ACTIONS_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_DRAWER_APP_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_DRAWER_CATEGORY_CARD_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_DRAWER_CHIP_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_DRAWER_FILTER
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_DRAWER_MENU
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_DRAWER_CLOSE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_DRAWER_EMPTY
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_DRAWER_SEARCH
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_DRAWER_SECTION_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_DRAWER_SUGGESTIONS
import org.fossify.home.dikciz.DikcizLaunchEventLog
import org.fossify.home.dikciz.DikcizLaunchOriginClassifier
import org.fossify.home.dikciz.DikcizLaunchSource
import org.fossify.home.dikciz.DikcizLaunchableApp
import org.fossify.home.dikciz.DikcizMessages
import org.fossify.home.dikciz.DikcizNewInstallTracker
import org.fossify.home.dikciz.DikcizPolicy
import org.fossify.home.dikciz.DikcizScanLanding
import org.fossify.home.dikciz.DikcizSearchProvider
import org.fossify.home.dikciz.DikcizSearchProviderKind
import org.fossify.home.dikciz.DikcizSearchProviderStore
import org.fossify.home.dikciz.DikcizSearchProviders
import org.fossify.home.dikciz.DikcizSearchResult
import org.fossify.home.dikciz.DikcizUserErrors
import org.fossify.home.dikciz.InteractionSurface
import org.fossify.home.dikciz.LaunchOrigin
import org.fossify.home.dikciz.SearchPriorSnapshot
import org.fossify.home.dikciz.catalogueForDisplay
import org.fossify.home.dikciz.prewarmCatalogue
import org.fossify.home.dikciz.overlayHostOrNull
import org.fossify.home.dikciz.dikcizScanLanding
import org.fossify.home.dikciz.installDynamicExternalDragSource
import org.fossify.home.dikciz.installExternalDragSource
import org.fossify.home.dikciz.launchExplicitComponent
import org.fossify.home.dikciz.launchWorkAppFromUI
import org.fossify.home.dikciz.openSettingsHost
import org.fossify.home.dikciz.panelDialogBuilder
import org.fossify.home.dikciz.publishAutomationUIRendered
import org.fossify.home.dikciz.refreshSearchWiring
import org.fossify.home.dikciz.registerAutomationView
import org.fossify.home.dikciz.showActiveDialog
import org.fossify.home.dikciz.showAppMenu
import org.fossify.home.dikciz.showCategoryAddApps
import org.fossify.home.dikciz.showCategoryMenu
import org.fossify.home.dikciz.categoryEvidence
import org.fossify.home.dikciz.categoryReview
import org.fossify.home.dikciz.showCategorySuggestionsDialog
import org.fossify.home.dikciz.syncGraphWiring
import org.fossify.home.dikciz.ui.UiButtonKind
import org.fossify.home.dikciz.ui.UiField
import org.fossify.home.dikciz.ui.UiFocusReturn
import org.fossify.home.dikciz.ui.UiIcon
import org.fossify.home.dikciz.ui.UiRow
import org.fossify.home.dikciz.ui.UiRowTrailing
import org.fossify.home.dikciz.ui.overlay.UiDialog
import org.fossify.home.dikciz.ui.overlay.UiDialogAction
import org.fossify.home.dikciz.ui.overlay.UiMenu
import org.fossify.home.dikciz.ui.overlay.UiMenuItem
import org.fossify.home.dikciz.ui.overlay.UiOverlayHost
import org.fossify.home.dikciz.ui.overlay.UiSheet
import org.json.JSONObject

/**
 * PL-4.1 drawer host: owns all app-drawer wiring, lifecycle, shared state
 * (focus return, Home accessibility hiding, automation view registration,
 * package removal, palette repainting, search-prior generation guarding,
 * new-app badge calculation, and search-provider execution/menus) outside
 * [DikcizHomeActivity].
 */
internal class DrawerHost(
    private val activity: DikcizHomeActivity,
    val view: DikcizAppDrawerView,
) {
    private var previousFocus: View? = null
    private val registeredSuggestionSemanticIDs = mutableSetOf<String>()

    /** Incremented on graph-wiring invalidation so stale prepared priors drop. */
    var priorGeneration: Long = 0L
        private set

    /** Packages installed <= 3 days ago and not yet opened via Frecency. */
    @Volatile
    private var cachedNewAppPackages: Set<String> = emptySet()

    /**
     * DW-9 sort metadata, refreshed off-main with the rest
     * of [refreshMetadata]: opening never reads the launch
     * log or PackageManager on the main thread. The view
     * freezes both maps for the active opening.
     */
    @Volatile
    private var cachedLastUsedMsByPackage: Map<String, Long> =
        emptyMap()

    @Volatile
    private var cachedFirstInstallMsByPackage: Map<String, Long> =
        emptyMap()

    /** Off-main precomputed drawer suggestions for jump-free display before open. */
    private var cachedDrawerSuggestions: List<org.fossify.home.dikciz.DikcizSuggestionStripView.Entry> =
        emptyList()

    /**
     * NS-4 review B3: the Ungrouped Suggest pill boolean,
     * computed off-main from captured snapshots and cached
     * by every input the classifier reads. The pill only
     * exists in grouped browsing, so A-Z never computes it
     * at all; grouped mode never classifies on the main
     * thread just to decide whether to show the pill.
     */
    private data class CategoryPillKey(
        val categories: List<DikcizAppCategory>,
        val organization: DikcizCategoryOrganization,
        val drawerOrganization: DikcizDrawerOrganization,
        val hiddenPackages: Set<String>,
        val dontLearnPackages: Set<String>,
        val appGeneration: Int,
        // C4: a new agent proposal must relight the pill.
        val proposalsStamp: String = "",
    )

    private var cachedCategoryPill: Pair<CategoryPillKey, Boolean>? =
        null
    private var categoryPillInFlight: CategoryPillKey? = null

    val isOpen: Boolean
        get() = view.isOpen

    /** Exact-name Muse row is offered without a binder call per letter. */
    private var museAvailable = false
    private var profileReceiver: BroadcastReceiver? = null

    private val collapseStore = DrawerCollapseStore(activity.applicationContext)

    /**
     * DW-12 environment caches: work-profile state,
     * contacts availability and Muse availability are
     * binder/permission reads, so they refresh off-main
     * (init, resume, profile broadcasts) and opening
     * reads only these fields. Zero main-thread IPC on
     * the open path.
     */
    @Volatile
    private var cachedWorkState: DrawerWorkState? = null

    @Volatile
    private var cachedContactsAvailable: Boolean = false

    /**
     * DW-12 frecency epoch: bumped only when a sort or
     * search input actually changes value, so the warm
     * plan key stays stable across unchanged openings.
     */
    private var frecencyEpoch: Long = 0L

    /** Opening token: deferred wiring drops if superseded. */
    private var openGeneration: Long = 0L

    /** DW-12: one post-frame automation publish per open. */
    private var coalescePublish: Boolean = false
    private var publishPending: Boolean = false

    init {
        bindView()
        // Warm the fold cache and environment caches
        // off-main; the first opening then reads RAM.
        activity.dockExecutor.execute { collapseStore.load() }
        refreshEnvironmentCache()
    }

    /** Resume/package/profile refresh of the DW-12 caches. */
    fun onActivityResumed() {
        refreshEnvironmentCache()
        schedulePrewarm()
    }

    /** TRIM_MEMORY_UI_HIDDEN and worse drops the warm plan. */
    fun onTrimMemory(level: Int) {
        if (level >=
            android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        ) {
            view.evictWarmPlan()
        }
    }

    private fun refreshEnvironmentCache() {
        activity.dockExecutor.execute {
            val work = runCatching { workState() }.getOrNull()
            val contacts = runCatching { contactsAvailable() }
                .getOrDefault(false)
            val muse = runCatching { resolveMuseAvailable() }
                .getOrDefault(false)
            activity.mainHandler.post {
                if (activity.isDestroyed || activity.isFinishing) {
                    return@post
                }
                val changed = work != cachedWorkState ||
                    contacts != cachedContactsAvailable ||
                    muse != museAvailable
                cachedWorkState = work
                cachedContactsAvailable = contacts
                museAvailable = muse
                if (changed && view.isOpen) {
                    view.workState = work
                    view.setCategorySources(
                        drawerCategories(), contacts,
                    )
                }
                if (changed) schedulePrewarm()
            }
        }
    }

    private fun publishWarmKeyInputs() {
        val frecency = activity.homeConfiguration?.frecency
        view.warmKeyInputs = DrawerWarmKeyInputs(
            appCatalogueGeneration = activity.appCatalogueGeneration,
            // Copy-level entries, not packages: hiding
            // one work copy must invalidate the plan.
            hiddenPackagesHash = frecency?.let {
                (it.hidden.toSet() +
                    it.archived.map { app -> app.packageName }
                        .toSet()).hashCode()
            } ?: 0,
            frecencyEpoch = frecencyEpoch,
        )
    }

    /** A sort/search input changed value: new epoch, new plan. */
    private fun noteFrecencyInputsChanged() {
        frecencyEpoch += 1
        publishWarmKeyInputs()
        schedulePrewarm()
    }

    /**
     * DW-12 prewarm: snapshot the next opening's plan
     * inputs on main, build on the catalogue executor,
     * store under its whole-input key and pre-decode
     * the first viewport's icons. A snapshot whose key
     * no longer matches at open is simply never read.
     */
    /** I-11 exclusions: hidden/archived/don't-learn copies. */
    private fun excludedKeys(
        apps: List<org.fossify.home.dikciz.DikcizLaunchableApp>,
        frecency: org.fossify.home.dikciz
            .DikcizFrecencyConfiguration?,
    ): Set<String> = if (frecency == null) {
        emptySet()
    } else {
        apps.filter { application ->
            frecency.isHidden(application.targetKey()) ||
                frecency.isDontLearn(application.targetKey())
        }.mapTo(mutableSetOf()) { it.serializedTargetKey }
    }

    private fun schedulePrewarm() {
        if (activity.isDestroyed || activity.isFinishing) return
        publishWarmKeyInputs()
        // B1/B3: prewarm from the current catalogue and
        // current don't-learn set, not the last opening.
        val frecency = activity.homeConfiguration?.frecency
        val fresh = activity.catalogueForDisplay().filter {
            frecency == null || !frecency.isHidden(it.targetKey())
        }
        view.gestureExcludedKeys = excludedKeys(fresh, frecency)
        val inputs = view.snapshotNextOpenPlanInputs(fresh)
            ?: return
        val cached = view.warmCache.get(
            inputs.key, inputs.applications,
            inputs.sortInputs,
        )
        val density = view.resources.displayMetrics.density
        val mapIconPx = (DrawerMinimapModel.ICON_DP * density).toInt()
        if (cached?.minimap != null) {
            // Scrolling a long list can push map icons out.
            activity.catalogueExecutor.execute {
                prewarmMinimapIcons(cached, mapIconPx)
            }
            return
        }
        activity.catalogueExecutor.execute {
            // D29-11: a plan built at open has no Filter map
            // yet; keep its items (no resubmit) and add one.
            val plan = cached?.copy(
                minimap = DrawerBrowsePlanBuilder.minimap(inputs, cached),
            ) ?: DrawerBrowsePlanBuilder.build(inputs)
            view.warmCache.store(plan)
            prewarmMinimapIcons(plan, mapIconPx)
            val iconPx = (inputs.key.iconSize * density).toInt()
                .coerceAtLeast(1)
            plan.items.asSequence()
                .filterIsInstance<DrawerItem.AppEntry>()
                .take(PREWARM_ICON_COUNT)
                .forEach { entry ->
                    runCatching {
                        activity.appIconCache.icon(
                            entry.app.targetKey(), iconPx,
                        )
                    }
                }
        }
    }

    /**
     * D29-11: load the map's icons now, so the gesture only
     * reads the cache. Apps already loaded at any size stay.
     */
    private fun prewarmMinimapIcons(plan: DrawerPreparedPlan, sizePixels: Int) {
        val keys = plan.minimap?.bands
            ?.flatMapTo(LinkedHashSet()) { it.appKeys.take(PREWARM_ICONS_PER_BAND) }
            ?: return
        val targets = plan.sourceApplications
            .filter { it.serializedTargetKey in keys }
            .map { it.targetKey() }
        val loaded = activity.appIconCache.peek(targets)
        targets.filter { it.serializedKey() !in loaded }.forEach { target ->
            runCatching { activity.appIconCache.icon(target, sizePixels.coerceAtLeast(1)) }
        }
    }

    /**
     * Automation publish, coalesced to one post-frame
     * dispatch while an opening is in flight; direct
     * at every other time (typing, close, dialogs).
     */
    private fun publishRendered() {
        if (!coalescePublish) {
            activity.publishAutomationUIRendered()
            return
        }
        if (publishPending) return
        publishPending = true
        view.post {
            publishPending = false
            coalescePublish = false
            activity.publishAutomationUIRendered()
        }
    }

    private fun bindView() {
        view.iconProvider = { application, sizePixels ->
            activity.appIconCache.icon(application.targetKey(), sizePixels)
        }
        view.cachedIconProvider = { applications ->
            activity.appIconCache.peek(applications.map { it.targetKey() })
        }
        view.suggestionStrip.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            activity.publishSuggestionBounds()
        }
        view.onSuggestionsRowChanged = { registerSuggestionAutomationViews() }
        view.onCloseRequested = ::closeAnimated
        view.onDismissedByGesture = ::close
        view.onCategoryHold = ::showCategoryHoldMenu
        view.onNewCategoryRequested = ::showNewCategory
        view.onWorkPauseRequested = ::toggleWorkPause
        view.onFilterPillsChanged = {
            view.post(::registerFilterPillAutomationViews)
        }
        view.onOverflowRequested = ::showDrawerOverflow
        view.onGestureFilterSheetRequested = ::showGestureFilterSheet
        view.onCategoryCardBound = { sectionKey, card ->
            activity.registerAutomationView(
                SEMANTIC_DRAWER_CATEGORY_CARD_PREFIX + sectionKey, card,
            )
        }
        view.onBrowseModeRequested = ::saveBrowseMode
        view.onSuggestCategoriesRequested = {
            activity.showCategorySuggestionsDialog()
        }
        view.onCollapsedSectionsChanged = { sections ->
            collapseStore.save(sections)
            schedulePrewarm()
        }
        view.onSectionBound = { sectionKey, header ->
            activity.registerAutomationView(SEMANTIC_DRAWER_SECTION_PREFIX + sectionKey, header)
        }
        view.onLaunchRequested = ::handleAppLaunch
        view.providerResultsProvider = ::queryProviders
        view.syncExactProviderLookup = ::syncExactProviderResults
        view.onProviderResultRequested = ::handleProviderResult
        view.onProviderHoldRequested = ::showProviderHoldMenu
        view.onActionsRequested = { application, anchor ->
            activity.showAppMenu(
                application,
                AppSurface.DRAWER_ROW,
                anchorView = anchor,
            )
        }
        view.onRowBound = { application, row, actionsButton ->
            activity.registerAutomationView(drawerAppSemanticID(application), row)
            if (actionsButton != null) {
                activity.registerAutomationView(
                    drawerAppActionsSemanticID(application),
                    actionsButton,
                )
            }
            // Stable holder wiring (4.7): update bound app tag on every bind,
            // install touch/accessibility drag listener ONCE per row view.
            row.setTag(R.id.dikciz_drawer_bound_app, application)
            if (row.getTag(R.id.dikciz_drawer_drag_installed) != true) {
                row.setTag(R.id.dikciz_drawer_drag_installed, true)
                activity.installDynamicExternalDragSource(
                    view = row,
                    surface = InteractionSurface.DrawerCell,
                    appProvider = {
                        row.getTag(R.id.dikciz_drawer_bound_app) as? DikcizLaunchableApp
                    },
                    onTap = { app -> view.onLaunchRequested?.invoke(app) },
                    onHold = { app, anchor ->
                        activity.showAppMenu(
                            app,
                            AppSurface.DRAWER_ROW,
                            anchorView = anchor,
                            fingerDown = true,
                        )
                    },
                    onDragStarted = { close() },
                )
            }
        }
        view.suggestionStrip.onCellBound = { entry, cell ->
            entry.application?.let { application ->
                activity.installExternalDragSource(
                    view = cell,
                    application = application,
                    surface = InteractionSurface.FrequentCell,
                    onTap = { entry.onSelected() },
                    onHold = { entry.onLongPressed(cell) },
                    onDragStarted = { close() },
                )
            }
        }
        view.onResultsRendered = { resultCount ->
            registerSuggestionAutomationViews()
            clearRowAutomationViews()
            activity.dikcizLogger.debug(
                EVENT_APP_DRAWER_FILTERED,
                mapOf(FIELD_RESULT_COUNT to resultCount),
            )
            publishRendered()
        }
    }

    fun open(
        source: String,
        initialQuery: String? = null,
        entrance: DrawerEntrance = DrawerEntrance.Instant,
        focusSearch: Boolean = false,
    ) {
        if (activity.isSafeMode) return
        // Asked for again while leaving: finish leaving first.
        if (view.isOpen && view.isClosing) close()
        if (view.isOpen) {
            // Explicit search re-asked over the open list still focuses.
            if (focusSearch) view.focusSearchField()
            return
        }
        val generation = ++openGeneration
        coalescePublish = true
        val configuration = activity.homeConfiguration
        val frecency = configuration?.frecency
        val drawerConfig = configuration?.drawer ?: DikcizDrawerConfiguration()
        // DW-12: opening never loads the catalogue on the
        // main thread. The warm cache or last displayed
        // snapshot paints now; a cold catalogue prewarms
        // off-main and swaps in when it lands.
        val allApps = activity.catalogueForDisplay()
        if (allApps.isEmpty()) {
            activity.prewarmCatalogue { loaded ->
                if (!view.isOpen || generation != openGeneration) {
                    schedulePrewarm()
                    return@prewarmCatalogue
                }
                val current = activity.homeConfiguration?.frecency
                val browse = loaded.filter { application ->
                    current == null ||
                        !current.isHidden(application.targetKey())
                }
                publishWarmKeyInputs()
                // B3: cold landing recomputes exclusions
                // from the landed list, not the empty one.
                view.gestureExcludedKeys =
                    excludedKeys(browse, current)
                view.replaceApplications(browse)
                refreshMetadata(browse)
            }
        }
        val browseApps = allApps.filter { application ->
            frecency == null || !frecency.isHidden(application.targetKey())
        }
        val hiddenApps = if (drawerConfig.searchHidden && frecency != null) {
            allApps.filter { application ->
                frecency.isExplicitlyHidden(application.targetKey()) &&
                    !frecency.isArchived(application.targetKey())
            }
        } else {
            emptyList()
        }
        view.applyDrawerConfiguration(drawerConfig)
        applySavedBrowseMode()
        view.collapsedSections = collapseStore.load()
        val suggestions = primeableSuggestions(
            cachedDrawerSuggestions,
            frecency,
            browseApps.mapTo(mutableSetOf()) { it.component.packageName },
        )
        // Pre-fill suggestions BEFORE visible from off-main cached drawer
        // suggestions (never main-thread disk I/O and never an empty void when
        // cold-start suggestions are closed). Async updates while open stash
        // until the next opening (4.2).
        if (drawerConfig.showSuggestions && suggestions.isNotEmpty()) {
            view.primeSuggestionsBeforeOpen(suggestions)
        }
        view.reserveSuggestionsHeight = drawerConfig.showSuggestions &&
            (suggestions.isNotEmpty() || view.suggestionEntries.isNotEmpty())
        view.frecencyScores = activity.lastFrecencyScores
        view.frecencyPins = activity.lastFrecencyPins
        view.contextByPackage = activity.lastContextByPackage
        view.newAppPackages = cachedNewAppPackages
        view.lastUsedMsByPackage = cachedLastUsedMsByPackage
        view.firstInstallMsByPackage = cachedFirstInstallMsByPackage
        view.drawerOrganization =
            configuration?.drawerOrganization
                ?: DikcizDrawerOrganization()
        view.applyDrawerNavigation(
            configuration?.drawerNavigation
                ?: org.fossify.home.dikciz.drawer
                    .DikcizDrawerNavigation(),
        )
        view.hiddenApplications = hiddenApps
        publishWarmKeyInputs()
        // DW-12 + D29-4: search-only wiring (aliases, extra
        // text, group members, provider names, graph prepare)
        // always defers past the first frame on a blank query,
        // keyboard or not, so the new default does not slow the
        // first frame. The post below is queued before the
        // view's keyboard post, so wiring finishes first.
        val deferSearchWiring = initialQuery.isNullOrBlank()
        pushSearchInputs(deferSearchOnly = deferSearchWiring)

        activity.syncGraphWiring()
        // DW-9: with graph consent still on, the previous
        // opening's snapshot freezes into the smart sort
        // until the fresh one lands; consent off clears it
        // at once so no graph lift leaks into ordering.
        if (frecency?.graphSearchEnabled != true &&
            frecency?.graphSurfacesEnabled != true
        ) {
            view.searchPriorSnapshot = SearchPriorSnapshot.EMPTY
        }
        val wireSearch = {
            val aliases = frecency?.aliases ?: emptyMap()
            val aliasesChanged = aliases != view.searchAliases
            view.searchAliases = aliases
            view.providerNamesById = providerNamesById()
            val builtGraphSearch = frecency?.graphSearchEnabled == true
            val builtQueryPrior = frecency?.queryPriorEnabled == true
            val builtGeneration = priorGeneration
            activity.graphWiring.prepareSearch(
                System.currentTimeMillis(),
            ) { snapshot ->
                activity.mainHandler.post {
                    val current = activity.homeConfiguration?.frecency
                    val accept = current != null &&
                        builtGeneration == priorGeneration &&
                        DikcizDrawerPriorPolicy.acceptPrepared(
                            builtGraphSearch = builtGraphSearch,
                            builtQueryPrior = builtQueryPrior,
                            graphSearch = current.graphSearchEnabled,
                            queryPrior = current.queryPriorEnabled,
                        )
                    if (view.isOpen && accept) {
                        view.searchPriorSnapshot = snapshot
                    }
                }
            }
            val extraText = frecency?.let { config ->
                activity.searchExtraTextByPackage(config)
            } ?: emptyMap()
            val groupMembers = activity.groupMembersByPackage()
            val changed = aliasesChanged ||
                extraText != view.extraTextByPackage ||
                groupMembers != view.groupMembersByPackage
            view.extraTextByPackage = extraText
            view.groupMembersByPackage = groupMembers
            if (changed) {
                noteFrecencyInputsChanged()
            }
        }
        if (deferSearchWiring) {
            view.post {
                if (view.isOpen && generation == openGeneration) {
                    wireSearch()
                    pushDeferredSearchInputs()
                }
            }
        } else {
            wireSearch()
        }
        refreshMetadata(browseApps)

        previousFocus = activity.overlayHostOrNull()?.returnTarget()
            ?: UiFocusReturn.current(activity.launcherContent)
        activity.overlayHostOrNull()?.cover(COVER_NAME, activity.launcherContent)

        // DW-11 I-11: hidden, archived and dont-learn apps
        // never reach gesture-filter counts or previews.
        view.gestureExcludedKeys =
            excludedKeys(browseApps, frecency)
        // DW-12: cached environment only; no binder IPC.
        view.setCategorySources(drawerCategories(), cachedContactsAvailable)
        view.workState = cachedWorkState
        watchProfiles()
        // D29-4: only the owner's own opening (touch, gesture,
        // button) may raise the keyboard from the setting. An
        // MCP, job or script opening carries its actor here;
        // an accessibility-automation tap arrives actor-less,
        // so the armed click suppression decides, exactly as
        // it does for launch learning (review A-2).
        val actorKind = DikcizActorContext.current()?.effective?.kind
        val openedByOwner =
            DikcizLaunchOriginClassifier.launchOrigin(
                actorKind,
                DikcizAutomationUiSuppression.clickSuppressed(
                    SystemClock.elapsedRealtime(),
                ),
            ) == LaunchOrigin.OWNER
        view.open(
            browseApps,
            initialQuery = initialQuery,
            entrance = entrance,
            focusSearch = focusSearch,
            openedByOwner = openedByOwner,
        )
        activity.syncSystemBarAppearance()
        activity.refreshSystemBackCallback()
        registerAutomationViews()
        activity.dikcizLogger.info(
            EVENT_APP_DRAWER_OPENED,
            mapOf(
                FIELD_ENTRY_COUNT to browseApps.size,
                FIELD_SOURCE to source,
            ),
        )
        publishRendered()
    }

    // ---- Finger-following open and animated close (PL-4.3) ----

    fun beginDrag(source: String) {
        open(source, entrance = DrawerEntrance.Finger)
    }

    fun drag(travelPixels: Float) {
        view.dragOpen(travelPixels)
    }

    fun endDrag(travelPixels: Float, velocityPixelsPerSecond: Float) {
        view.releaseOpen(travelPixels, velocityPixelsPerSecond) { opened ->
            if (opened) activity.publishAutomationUIRendered() else close()
        }
    }

    /** The owner asked to leave: play it, then close. */
    fun closeAnimated() {
        view.slideClosed(::close)
    }

    /**
     * DW-4 hierarchical Back: the view peels one layer
     * (IME, query, scopes, filter); only CloseDrawer closes.
     */
    fun handleBack() {
        if (view.handleBackStep() == DrawerBackAction.CloseDrawer) {
            closeAnimated()
        }
    }

    /** Predictive Back peek only when Back will close. */
    fun willCloseOnBack(): Boolean = view.willCloseOnBack()

    fun close() {
        if (!view.isOpen) return
        openGeneration += 1
        coalescePublish = false
        unwatchProfiles()
        DikcizAutomationUiSuppression.clearTypedQuery()
        view.close()
        activity.syncSystemBarAppearance()
        registerSuggestionAutomationViews()
        activity.overlayHostOrNull()?.cover(COVER_NAME, null)
        UiFocusReturn.to(
            previousFocus?.takeIf { it.isShown }
                ?: activity.launcherControl.buttons.firstOrNull()
                ?: activity.launcherControl,
        )
        previousFocus = null
        activity.refreshSystemBackCallback()
        clearAutomationViews()
        activity.dikcizLogger.info(EVENT_APP_DRAWER_CLOSED)
        activity.publishAutomationUIRendered()
        // Warm the next opening while this one is fresh.
        schedulePrewarm()
    }

    fun clearSearch() {
        view.clearSearch()
    }

    fun applyPalette() {
        view.applyPalette()
        schedulePrewarm()
    }

    fun applyDrawerConfiguration(configuration: DikcizDrawerConfiguration) {
        view.applyDrawerConfiguration(configuration)
        schedulePrewarm()
    }

    fun applyDrawerNavigation(
        navigation: org.fossify.home.dikciz.drawer
            .DikcizDrawerNavigation,
    ) {
        view.applyDrawerNavigation(navigation)
    }

    fun onFrecencyUpdated() {
        val frecency = activity.homeConfiguration?.frecency
        // B3: a don't-learn change re-derives exclusions
        // and rewarms under the new preview key.
        view.gestureExcludedKeys = excludedKeys(
            activity.catalogueForDisplay().filter {
                frecency == null ||
                    !frecency.isHidden(it.targetKey())
            },
            frecency,
        )
        val aliases = frecency?.aliases ?: emptyMap()
        val changed = aliases != view.searchAliases
        if (view.isOpen) {
            view.searchAliases = aliases
        }
        if (changed) {
            noteFrecencyInputsChanged()
        } else {
            schedulePrewarm()
        }
    }

    fun onPackageRemoved(packageName: String, userSerialNumber: Long) {
        noteFrecencyInputsChanged()
        if (!view.isOpen) return
        view.removePackage(packageName, userSerialNumber)
        registerAutomationViews()
    }

    fun clearSearchPrior() {
        view.searchPriorSnapshot = SearchPriorSnapshot.EMPTY
        priorGeneration += 1
        noteFrecencyInputsChanged()
    }

    // ---- Chips, categories and the work profile (PL-4.5) ----

    private fun drawerCategories(): List<DrawerCategory> {
        val configuration = activity.homeConfiguration ?: return emptyList()
        return DikcizCategories.effective(configuration).map {
            DrawerCategory(it.id, it.title, it.memberKeys)
        }
    }

    /** Only when access was already granted: the chip never asks. */
    private fun contactsAvailable(): Boolean {
        val providers = activity.homeConfiguration?.searchProviders?.providers
            ?: return false
        return providers.any {
            it.enabled && it.kind == DikcizSearchProviderKind.Contacts
        } && DikcizSearchProviders.contactsPermissionGranted(
            activity.applicationContext,
        )
    }

    private fun showCategoryHoldMenu(category: DrawerCategory, anchor: View) {
        val configuration = activity.homeConfiguration ?: return
        val stored = DikcizCategories.effective(configuration)
            .firstOrNull { it.id == category.id } ?: return
        activity.showCategoryMenu(stored, anchor) {
            // Open: the detail in Items mode, else its filter.
            if (view.shownOrganization.effectiveCategoryPresentation ==
                DrawerCategoryPresentation.Items &&
                view.browseMode == DrawerBrowseMode.Grouped
            ) {
                view.openCategoryItem(DrawerChip.Category(category).key)
            } else {
                view.selectFilter(DrawerChip.Category(category))
            }
        }
    }

    /** The rows ask for their icons again; used when an app is paused or resumed. */
    fun redrawIcons() {
        view.recyclerView.adapter?.let { it.notifyItemRangeChanged(0, it.itemCount) }
    }

    private fun showNewCategory() {
        val host = activity.overlayHostOrNull() ?: return
        val field = UiField(activity).configure(
            label = activity.getString(R.string.dikciz_drawer_new_category_hint),
        )
        UiDialog.show(
            host = host,
            title = activity.getString(R.string.dikciz_drawer_new_category_title),
            content = field,
            actions = listOf(
                UiDialogAction(
                    label = activity.getString(R.string.dikciz_dialog_cancel),
                    dismisses = true,
                ),
                UiDialogAction(
                    label = activity.getString(
                        R.string.frecency_app_menu_new_category,
                    ),
                    kind = UiButtonKind.Filled,
                    dismisses = true,
                ) {
                    createCategory(field.input.text.toString().trim())
                },
            ),
        )
    }

    private fun createCategory(title: String) {
        if (title.isEmpty()) return
        var created: DikcizAppCategory? = null
        val saved = activity.updateConfiguration { current ->
            val existing = DikcizCategories.effective(current)
            val category = DikcizAppCategory(
                id = DikcizCategories.newCategoryId(title, existing),
                title = title.take(DikcizCategoriesConfiguration.MAXIMUM_TITLE_CHARACTERS),
            )
            created = category
            DikcizCategories.withCategories(current, existing + category)
        }
        val category = created ?: return
        if (!saved) return
        view.setCategorySources(drawerCategories(), contactsAvailable())
        view.selectFilter(
            DrawerChip.Category(
                DrawerCategory(category.id, category.title, category.memberKeys),
            ),
        )
        activity.showCategoryAddApps(category)
    }

    private fun otherProfiles(): List<UserHandle> =
        activity.getSystemService(UserManager::class.java)
            ?.userProfiles
            ?.filter { it != Process.myUserHandle() }
            .orEmpty()

    /** Null without a work profile, or below Android 9. */
    private fun workState(): DrawerWorkState? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        val profiles = otherProfiles()
        if (profiles.isEmpty()) return null
        val users = activity.getSystemService(UserManager::class.java) ?: return null
        return DrawerWorkState(
            paused = profiles.all(users::isQuietModeEnabled),
            hasHomeRole = hasHomeRole(),
        )
    }

    private fun hasHomeRole(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roles = activity.getSystemService(RoleManager::class.java)
                ?: return false
            return roles.isRoleHeld(RoleManager.ROLE_HOME)
        }
        val home = activity.packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            PackageManager.MATCH_DEFAULT_ONLY,
        )
        return home?.activityInfo?.packageName == activity.packageName
    }

    private fun toggleWorkPause() {
        val state = workState() ?: return
        if (!state.hasHomeRole) {
            runCatching {
                activity.startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
            }
            return
        }
        val users = activity.getSystemService(UserManager::class.java) ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        runCatching {
            otherProfiles().forEach {
                users.requestQuietModeEnabled(!state.paused, it)
            }
        }.onFailure {
            DikcizMessages.show(activity, R.string.dikciz_drawer_work_failed)
        }
        // The switch shows what Android reports; the profile
        // broadcast refreshes it when the change lands.
        view.workState = workState()
    }

    private fun watchProfiles() {
        if (profileReceiver != null || otherProfiles().isEmpty()) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                refreshEnvironmentCache()
            }
        }
        ContextCompat.registerReceiver(
            activity,
            receiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_MANAGED_PROFILE_AVAILABLE)
                addAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        profileReceiver = receiver
    }

    private fun unwatchProfiles() {
        profileReceiver?.let { runCatching { activity.unregisterReceiver(it) } }
        profileReceiver = null
    }

    /**
     * The active filter pill keeps the old chip semantic ID
     * (`drawer:chip:<key>`), so automation that tapped a
     * chip to clear a filter still finds its target.
     */
    private fun registerFilterPillAutomationViews() {
        if (!view.isOpen) return
        registerAutomationViews()
        view.filterPillViews.forEach { (key, pill) ->
            activity.registerAutomationView(
                SEMANTIC_DRAWER_CHIP_PREFIX + key, pill,
            )
        }
        publishRendered()
    }

    fun pushSearchInputs(deferSearchOnly: Boolean = false) {
        if (view.isOpen) {
            view.setCategorySources(
                drawerCategories(), cachedContactsAvailable,
            )
        }
        activity.homeConfiguration?.categoryOrganization?.let {
            view.categoryOrganization = it
        }
        activity.homeConfiguration?.drawerOrganization?.let {
            view.drawerOrganization = it
        }
        activity.homeConfiguration?.drawer?.let(view::applyDrawerConfiguration)
        activity.homeConfiguration?.drawerNavigation?.let(
            view::applyDrawerNavigation,
        )
        refreshCategoryPill()
        applySavedBrowseMode()
        if (!deferSearchOnly) {
            pushDeferredSearchInputs()
        }
    }

    /**
     * The search-only half of [pushSearchInputs]: catalog
     * aliases, new-install decay and provider names. On a
     * plain browse opening the host defers this past the
     * first frame (DW-12); a value change bumps the
     * frecency epoch so the warm plan rebuilds off-main.
     */
    private fun pushDeferredSearchInputs() {
        val (catalog, newInstall) = activity.searchWiring.inputs(
            catalogAliasesEnabled = activity.homeConfiguration
                ?.frecency?.catalogAliasesEnabled ?: true,
            newInstallBoostEnabled = activity.homeConfiguration
                ?.frecency?.newInstallBoostEnabled ?: true,
            nowMs = System.currentTimeMillis(),
        )
        val providers = providerNamesById()
        val changed = catalog != view.catalogAliasesByPackage ||
            newInstall != view.newInstallDecayByPackage ||
            providers != view.providerNamesById
        view.catalogAliasesByPackage = catalog
        view.newInstallDecayByPackage = newInstall
        view.providerNamesById = providers
        if (changed) {
            noteFrecencyInputsChanged()
        }
    }

    /**
     * Set the Suggest pill from cache and, on a miss,
     * compute it off-main. A stale cached value is never
     * shown: on a key change the pill hides until the
     * fresh result lands (it applies at the next plan
     * build, like every other search input).
     */
    private fun refreshCategoryPill() {
        val configuration = activity.homeConfiguration
        val organization = configuration?.categoryOrganization
        if (configuration == null || organization == null ||
            organization.effectiveDrawerBrowseMode !=
            DrawerBrowseMode.Grouped
        ) {
            // A-Z (or no configuration): the pill cannot
            // show, so the classifier does not run.
            view.hasCategorySuggestions = false
            return
        }
        val categories = DikcizCategories.effective(configuration)
        if (categories.size < DrawerBrowsePlanner.MINIMUM_CATEGORIES) {
            // Grouping is unavailable below two categories;
            // the list falls back to A-Z without the pill.
            view.hasCategorySuggestions = false
            return
        }
        val key = CategoryPillKey(
            categories = categories,
            organization = organization,
            drawerOrganization = configuration.drawerOrganization,
            hiddenPackages = configuration.frecency.hiddenPackages,
            dontLearnPackages = configuration.frecency.dontLearnPackages,
            appGeneration = activity.appCatalogueGeneration,
            proposalsStamp = DikcizCategoryProposals.stamp(
                activity.filesDir,
            ),
        )
        cachedCategoryPill?.let { (cachedKey, value) ->
            if (cachedKey == key) {
                view.hasCategorySuggestions = value
                return
            }
        }
        view.hasCategorySuggestions = false
        if (categoryPillInFlight == key) return
        val apps = activity.catalogueForDisplay()
        if (apps.isEmpty()) {
            // DW-12: a cold catalogue must not cache a
            // false pill; the catalogue landing pushes
            // search inputs again and recomputes.
            return
        }
        categoryPillInFlight = key
        val ownPackageName = activity.packageName
        activity.dockExecutor.execute {
            val value = runCatching {
                // D29-3: the entry point shows whenever
                // ungrouped apps exist, not only when the
                // classifier has a confident suggestion.
                val now = System.currentTimeMillis()
                !categoryReview(
                    configuration = configuration,
                    apps = apps,
                    ownPackageName = ownPackageName,
                    evidence = activity.categoryEvidence(
                        configuration, apps,
                    ),
                    agentProposals =
                        DikcizCategoryProposals.live(
                            DikcizCategoryProposals.file(
                                activity.filesDir,
                            ),
                            now,
                            activity.remoteAccessAuth
                                .liveTokenIds(now),
                        ),
                ).isEmpty
            }.getOrNull()
            activity.mainHandler.post {
                if (categoryPillInFlight == key) {
                    categoryPillInFlight = null
                }
                if (value != null &&
                    !activity.isDestroyed && !activity.isFinishing
                ) {
                    cachedCategoryPill = key to value
                    // Only paint it if the inputs it was
                    // computed from are still current; a
                    // newer push owns the pill otherwise.
                    val current = activity.homeConfiguration
                    if (current != null &&
                        DikcizCategories.effective(current) ==
                        key.categories &&
                        current.categoryOrganization ==
                        key.organization &&
                        current.drawerOrganization ==
                        key.drawerOrganization &&
                        activity.appCatalogueGeneration ==
                        key.appGeneration
                    ) {
                        view.hasCategorySuggestions = value
                        schedulePrewarm()
                    }
                }
            }
        }
    }

    private fun applySavedBrowseMode() {
        val organization = activity.homeConfiguration?.categoryOrganization ?: return
        view.categoryOrganization = organization
        view.applyBrowseMode(organization.effectiveDrawerBrowseMode)
    }

    /** Saved browse mode. A refused save leaves the list as it was. */
    private fun saveBrowseMode(mode: DrawerBrowseMode) {
        activity.updateConfiguration { current ->
            current.copy(
                categoryOrganization = current.categoryOrganization.copy(
                    drawerBrowseMode = mode,
                ),
            )
        }
        // Entering grouped mode is when the Suggest pill
        // first needs its (off-main) value; leaving it
        // clears the pill without classifying.
        refreshCategoryPill()
        applySavedBrowseMode()
    }

    /**
     * DW-10 overflow menu: everything the deleted top
     * category selector used to carry, plus view style,
     * sorts and collapse. Choices open as a second menu
     * at the same anchor with the current value named.
     */
    private fun showDrawerOverflow(anchor: View) {
        val host = activity.overlayHostOrNull() ?: return
        val organization = view.shownOrganization
        val grouped = view.browseMode == DrawerBrowseMode.Grouped &&
            DrawerBrowsePlanner.groupingAvailable(
                view.displayedApplications, drawerCategories(),
            )
        val viewStyle = when {
            view.browseMode != DrawerBrowseMode.Grouped ->
                R.string.dikciz_drawer_view_alphabetical
            organization.effectiveCategoryPresentation ==
                DrawerCategoryPresentation.Items ->
                R.string.dikciz_drawer_view_items
            else -> R.string.dikciz_drawer_view_sections
        }
        val items = mutableListOf<UiMenuItem>()
        items += UiMenuItem(
            title = activity.getString(R.string.dikciz_drawer_view_style),
            subtitle = activity.getString(viewStyle),
            opensPage = true,
        ) {
            showDrawerChoice(
                anchor,
                R.string.dikciz_drawer_view_style,
                listOf(
                    "sections" to activity.getString(
                        R.string.dikciz_drawer_view_sections,
                    ),
                    "items" to activity.getString(
                        R.string.dikciz_drawer_view_items,
                    ),
                    "alphabetical" to activity.getString(
                        R.string.dikciz_drawer_view_alphabetical,
                    ),
                ),
                when {
                    view.browseMode != DrawerBrowseMode.Grouped ->
                        "alphabetical"
                    organization.effectiveCategoryPresentation ==
                        DrawerCategoryPresentation.Items -> "items"
                    else -> "sections"
                },
            ) { style ->
                when (style) {
                    "sections" -> saveViewStyle(
                        DrawerCategoryPresentation.Sections,
                    )
                    "items" -> saveViewStyle(
                        DrawerCategoryPresentation.Items,
                    )
                    else -> saveBrowseMode(DrawerBrowseMode.Alphabetical)
                }
            }
        }
        items += UiMenuItem(
            title = activity.getString(R.string.dikciz_drawer_sort_apps),
            subtitle = activity.getString(
                appSortLabel(organization.effectiveWithinCategorySort),
            ),
            opensPage = true,
        ) {
            showDrawerChoice(
                anchor,
                R.string.dikciz_drawer_sort_apps,
                DrawerAppSortMode.entries.map { it to appSortLabel(it) },
                organization.effectiveWithinCategorySort,
            ) { mode ->
                saveDrawerOrganization { it.copy(withinCategorySort = mode) }
            }
        }
        items += UiMenuItem(
            title = activity.getString(
                R.string.dikciz_drawer_sort_categories,
            ),
            subtitle = activity.getString(
                categoryOrderLabel(organization.effectiveCategoryOrder),
            ),
            opensPage = true,
        ) {
            showDrawerChoice(
                anchor,
                R.string.dikciz_drawer_sort_categories,
                DrawerCategoryOrderMode.entries.map {
                    it to categoryOrderLabel(it)
                },
                organization.effectiveCategoryOrder,
            ) { mode ->
                saveDrawerOrganization { it.copy(categoryOrder = mode) }
            }
        }
        items += UiMenuItem(
            title = activity.getString(R.string.dikciz_drawer_filter),
            subtitle = filterLabel(view.activeFilter),
            opensPage = true,
        ) {
            val filters = DrawerChips.chips(
                view.displayedApplications,
                drawerCategories(),
                contactsAvailable(),
            )
            showDrawerChoice(
                anchor,
                R.string.dikciz_drawer_filter,
                filters.map { it.key to filterLabel(it) },
                view.activeFilter.key,
            ) { key ->
                filters.firstOrNull { it.key == key }
                    ?.let(view::selectFilter)
            }
        }
        if (grouped &&
            organization.effectiveCategoryPresentation ==
            DrawerCategoryPresentation.Sections
        ) {
            items += UiMenuItem(
                title = activity.getString(
                    R.string.dikciz_drawer_collapse_all,
                ),
            ) { view.collapseExpandAll(expand = false) }
            items += UiMenuItem(
                title = activity.getString(
                    R.string.dikciz_drawer_expand_all,
                ),
            ) { view.collapseExpandAll(expand = true) }
        }
        items += UiMenuItem(
            title = activity.getString(
                R.string.dikciz_drawer_new_category_title,
            ),
            icon = UiIcon.Add,
        ) { showNewCategory() }
        if (view.hasCategorySuggestions) {
            items += UiMenuItem(
                title = activity.getString(
                    R.string.dikciz_drawer_review_suggestions,
                ),
            ) { activity.showCategorySuggestionsDialog() }
        }
        items += UiMenuItem(
            title = activity.getString(R.string.dikciz_drawer_chip_scopes),
            subtitle = if (view.scopesShown) {
                activity.getString(R.string.dikciz_drawer_current)
            } else {
                null
            },
        ) { view.toggleScopes() }
        items += UiMenuItem(
            title = activity.getString(R.string.dikciz_drawer_settings),
        ) {
            close()
            activity.openSettingsHost(SettingsScreenId.SEARCH_PREDICTIONS)
        }
        UiMenu(activity).show(
            host = host,
            header = activity.getString(R.string.dikciz_app_drawer_title),
            firstPage = items,
            anchor = anchorRectInOverlay(anchor),
        )
    }

    private fun <T> showDrawerChoice(
        anchor: View,
        titleRes: Int,
        options: List<Pair<T, Int>>,
        current: T?,
        onPick: (T) -> Unit,
    ) {
        val host = activity.overlayHostOrNull() ?: return
        UiMenu(activity).show(
            host = host,
            header = activity.getString(titleRes),
            firstPage = options.map { (value, labelRes) ->
                UiMenuItem(
                    title = activity.getString(labelRes),
                    subtitle = if (value == current) {
                        activity.getString(R.string.dikciz_drawer_current)
                    } else {
                        null
                    },
                ) { onPick(value) }
            },
            anchor = anchorRectInOverlay(anchor),
        )
    }

    // Filter labels are already text, not resources.
    private fun showDrawerChoice(
        anchor: View,
        titleRes: Int,
        options: List<Pair<String, String>>,
        current: String?,
        onPick: (String) -> Unit,
    ) {
        val host = activity.overlayHostOrNull() ?: return
        UiMenu(activity).show(
            host = host,
            header = activity.getString(titleRes),
            firstPage = options.map { (value, label) ->
                UiMenuItem(
                    title = label,
                    subtitle = if (value == current) {
                        activity.getString(R.string.dikciz_drawer_current)
                    } else {
                        null
                    },
                ) { onPick(value) }
            },
            anchor = anchorRectInOverlay(anchor),
        )
    }

    private fun appSortLabel(mode: DrawerAppSortMode): Int = when (mode) {
        DrawerAppSortMode.Smart -> R.string.dikciz_drawer_sort_smart
        DrawerAppSortMode.Alphabetical ->
            R.string.dikciz_drawer_sort_alphabetical
        DrawerAppSortMode.Recent -> R.string.dikciz_drawer_sort_recent
        DrawerAppSortMode.Installed ->
            R.string.dikciz_drawer_sort_installed
    }

    private fun categoryOrderLabel(mode: DrawerCategoryOrderMode): Int =
        when (mode) {
            DrawerCategoryOrderMode.Smart ->
                R.string.dikciz_drawer_sort_smart
            DrawerCategoryOrderMode.Custom ->
                R.string.dikciz_drawer_order_custom
            DrawerCategoryOrderMode.Alphabetical ->
                R.string.dikciz_drawer_sort_alphabetical
            DrawerCategoryOrderMode.Count ->
                R.string.dikciz_drawer_order_count
        }

    private fun filterLabel(filter: DrawerChip): String = when (filter) {
        DrawerChip.All ->
            activity.getString(R.string.dikciz_drawer_chip_all)
        DrawerChip.Work ->
            activity.getString(R.string.dikciz_drawer_chip_work)
        is DrawerChip.Category -> filter.category.title
        DrawerChip.Ungrouped ->
            activity.getString(R.string.dikciz_drawer_chip_ungrouped)
        DrawerChip.Contacts ->
            activity.getString(R.string.dikciz_drawer_chip_contacts)
        DrawerChip.Recent ->
            activity.getString(R.string.dikciz_drawer_chip_recent)
        is DrawerChip.More ->
            activity.getString(R.string.dikciz_drawer_chip_more)
    }

    /**
     * DW-11 plain-tap picker: the accessible twin of the
     * hold-and-swipe scrub. D29-11: the same bands as the
     * map, one row of at least 48dp each, spoken as name and
     * count; picking applies exactly what releasing the scrub
     * on that band keeps.
     */
    private fun showGestureFilterSheet(sectors: List<FilterSector>) {
        val host = activity.overlayHostOrNull() ?: return
        val map = view.gestureMinimap(sectors)
        val icons = view.cachedMinimapIcons(map)
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
        }
        var entry: UiOverlayHost.Entry? = null
        fun picked(pick: () -> Unit) {
            entry?.let { host.dismiss(it) }
            pick()
        }
        val total = view.displayedApplications.size
        val allSelected = view.activeFilter == DrawerChip.All
        val all = activity.getString(R.string.dikciz_drawer_chip_all)
        val allRow = UiRow(activity).configure(
            title = all,
            icon = if (allSelected) UiIcon.Check else null,
            trailing = UiRowTrailing.Value,
            value = total.toString(),
            onClick = { picked { view.applyGestureSectorChoice(null) } },
        )
        allRow.isSelected = allSelected
        allRow.contentDescription = activity.resources.getQuantityString(
            R.plurals.dikciz_drawer_map_spoken, total, all, total,
        )
        column.addView(allRow)
        sectors.zip(map.bands).forEach { (sector, band) ->
            val row = DrawerMinimapSheetRow(
                activity, band, icons,
                current = view.activeFilter.key == sector.key,
            )
            row.setOnClickListener { picked { view.applyGestureSectorChoice(sector) } }
            column.addView(row)
        }
        entry = UiSheet.show(
            host = host,
            title = activity.getString(R.string.dikciz_drawer_filter),
            content = column,
        )
    }

    /**
     * An explicit overflow choice saves and applies at
     * once (re-freezing the sort); a refused save leaves
     * the list as it was.
     */
    private fun saveDrawerOrganization(
        transform: (DikcizDrawerOrganization) -> DikcizDrawerOrganization,
    ) {
        val saved = activity.updateConfiguration { current ->
            current.copy(
                drawerOrganization = transform(current.drawerOrganization),
            )
        }
        if (!saved) return
        activity.homeConfiguration?.drawerOrganization?.let {
            view.applyDrawerOrganizationNow(it)
        }
        refreshCategoryPill()
    }

    /** Sections/Items from the overflow: grouped + presentation. */
    private fun saveViewStyle(presentation: DrawerCategoryPresentation) {
        val saved = activity.updateConfiguration { current ->
            current.copy(
                categoryOrganization = current.categoryOrganization.copy(
                    drawerBrowseMode = DrawerBrowseMode.Grouped,
                ),
                drawerOrganization = current.drawerOrganization.copy(
                    categoryPresentation = presentation,
                ),
            )
        }
        if (!saved) return
        activity.homeConfiguration?.drawerOrganization?.let {
            view.drawerOrganization = it
        }
        view.applyBrowseMode(DrawerBrowseMode.Grouped)
        activity.homeConfiguration?.drawerOrganization?.let {
            view.applyDrawerOrganizationNow(it)
        }
        refreshCategoryPill()
    }

    fun refreshMetadata(applications: List<DikcizLaunchableApp>) {
        val generation = activity.appCatalogueGeneration
        activity.dockExecutor.execute {
            val (scores, pins) = runCatching { activity.frecencyScoresByPackage() }
                .getOrElse { emptyMap<String, Double>() to emptyMap() }
            val context = runCatching {
                activity.searchContextsByPackage()
            }.getOrElse { emptyMap() }
            val drawerSuggestions = runCatching {
                val configuration = activity.homeConfiguration?.frecency
                    ?: DikcizFrecencyConfiguration()
                activity.buildSuggestionEntries(
                    scores, applications, configuration, drawer = true,
                )
            }.getOrElse { emptyList() }
            val freshBadges = computeNewAppBadges(applications)
            val sortMetadata = computeSortMetadata(applications)
            activity.mainHandler.post {
                if (activity.isDestroyed || activity.isFinishing) return@post
                if (dikcizScanLanding(
                        generation,
                        activity.appCatalogueGeneration,
                    ) == DikcizScanLanding.DropStale
                ) {
                    refreshMetadata(
                        if (view.isOpen) view.displayedApplications else emptyList(),
                    )
                    return@post
                }
                // DW-12: the frecency epoch moves only
                // when an input value actually changed,
                // so unchanged openings keep their warm
                // plan key.
                val inputsChanged =
                    scores != activity.lastFrecencyScores ||
                        pins != activity.lastFrecencyPins ||
                        context != activity.lastContextByPackage ||
                        freshBadges != cachedNewAppPackages ||
                        sortMetadata.first !=
                        cachedLastUsedMsByPackage ||
                        sortMetadata.second !=
                        cachedFirstInstallMsByPackage
                activity.lastFrecencyScores = scores
                activity.lastFrecencyPins = pins
                activity.lastContextByPackage = context
                cachedNewAppPackages = freshBadges
                cachedLastUsedMsByPackage = sortMetadata.first
                cachedFirstInstallMsByPackage = sortMetadata.second
                cachedDrawerSuggestions = drawerSuggestions
                if (!view.isOpen) {
                    // Keep the view's next-opening inputs
                    // current for the prewarm snapshot.
                    view.frecencyScores = scores
                    view.frecencyPins = pins
                    view.contextByPackage = context
                    view.newAppPackages = freshBadges
                    view.lastUsedMsByPackage = sortMetadata.first
                    view.firstInstallMsByPackage = sortMetadata.second
                }
                pushSearchInputs()
                if (inputsChanged) {
                    noteFrecencyInputsChanged()
                } else {
                    schedulePrewarm()
                }
                if (activity.searchWiring.snapshot.generation !=
                    activity.appCatalogueGeneration
                ) {
                    activity.refreshSearchWiring(
                        activity.appCatalogueGeneration,
                        activity.catalogueForDisplay(),
                    )
                }
                if (view.isOpen) {
                    // Order rule (4.4): setters never re-rank the active query;
                    // scores count from the next typed letter, suggestions fill
                    // only into the reserved slot or stash for next open.
                    view.frecencyPins = pins
                    view.contextByPackage = context
                    view.frecencyScores = scores
                    view.newAppPackages = freshBadges
                    // Stash for the next opening; the frozen
                    // sort of this opening does not move.
                    view.lastUsedMsByPackage = sortMetadata.first
                    view.firstInstallMsByPackage = sortMetadata.second
                    view.onAsyncSuggestionsArrived(drawerSuggestions)
                    registerSuggestionAutomationViews()
                }
            }
        }
    }

    fun registerAutomationViews() {
        activity.registerAutomationView(SEMANTIC_DRAWER, view)
        activity.registerAutomationView(SEMANTIC_DRAWER_SEARCH, view.searchInput)
        activity.registerAutomationView(SEMANTIC_DRAWER_EMPTY, view.emptyStateView)
        activity.registerAutomationView(SEMANTIC_DRAWER_CLOSE, view.closeButton)
        activity.registerAutomationView(SEMANTIC_DRAWER_MENU, view.overflowButton)
        activity.registerAutomationView(SEMANTIC_DRAWER_FILTER, view.filterHandle)
    }

    fun registerSuggestionAutomationViews() {
        registeredSuggestionSemanticIDs.forEach(activity.automationViews::remove)
        registeredSuggestionSemanticIDs.clear()
        activity.publishSuggestionBounds()
        if (!view.isOpen ||
            view.currentQuery.isNotBlank() ||
            view.suggestionStrip.entries.isEmpty() ||
            !view.suggestionsVisible
        ) {
            return
        }
        activity.registerAutomationView(
            SEMANTIC_DRAWER_SUGGESTIONS,
            view.suggestionStrip,
        )
        registeredSuggestionSemanticIDs += SEMANTIC_DRAWER_SUGGESTIONS
        view.suggestionStrip.entries.forEachIndexed { index, entry ->
            val button = view.suggestionStrip.buttons.getOrNull(index)
                ?: return@forEachIndexed
            activity.registerAutomationView(entry.semanticID, button)
            registeredSuggestionSemanticIDs += entry.semanticID
        }
    }

    fun clearAutomationViews() {
        activity.automationViews.keys.removeAll { key -> key.startsWith(SEMANTIC_DRAWER) }
    }

    fun clearRowAutomationViews() {
        activity.automationViews.keys.removeAll { key ->
            key.startsWith(SEMANTIC_DRAWER_APP_PREFIX) ||
                key.startsWith(SEMANTIC_DRAWER_APP_ACTIONS_PREFIX) ||
                key.startsWith(SEMANTIC_DRAWER_SECTION_PREFIX) ||
                key.startsWith(SEMANTIC_DRAWER_CATEGORY_CARD_PREFIX)
        }
    }

    private fun handleAppLaunch(application: DikcizLaunchableApp) {
        val query = view.currentQuery
        val source = if (query.isNotBlank()) {
            DikcizLaunchSource.Search
        } else {
            DikcizLaunchSource.Drawer
        }
        val pickOrigin = DikcizLaunchOriginClassifier.searchPickOrigin(
            DikcizActorContext.current()?.effective?.kind,
            DikcizAutomationUiSuppression.clickSuppressed(SystemClock.elapsedRealtime()),
            DikcizAutomationUiSuppression.typedQueryActive(),
        )
        val pickFrecency = activity.homeConfiguration?.frecency
        val learnPick = DikcizDrawerPriorPolicy.shouldLearnPick(
            pickOrigin,
            frozen = pickFrecency != null &&
                !DikcizFreeze.shouldLearn(pickFrecency, System.currentTimeMillis()),
        )
        if (application.userSerialNumber != AppTargetKey.PERSONAL_USER_SERIAL) {
            val launched = activity.launchWorkAppFromUI(
                application.targetKey(),
                application.label,
                source,
                queryLength = query.trim().length,
                rankShown = view.rankOf(application),
            )
            if (launched) {
                cachedNewAppPackages = cachedNewAppPackages - application.packageName
                if (learnPick && query.isNotBlank()) {
                    org.fossify.home.dikciz.DikcizFrecencySignals.recordSearchSelection(
                        activity.applicationContext,
                        application.component.packageName,
                    )
                }
                if (learnPick && query.trim().length >= 2) {
                    activity.graphWiring.onSearchPick(
                        query,
                        application.serializedTargetKey,
                        pickOrigin,
                        System.currentTimeMillis(),
                    )
                }
                close()
            }
        } else {
            val launched = activity.runAppActionFromUI(
                application,
                DikcizAppActionType.Launch,
            )
            if (launched) {
                cachedNewAppPackages = cachedNewAppPackages - application.packageName
                activity.recordLaunchEvent(
                    application.component.packageName,
                    source,
                    queryLength = query.trim().length,
                    rankShown = view.rankOf(application),
                    graphKey = application.serializedTargetKey,
                )
                if (learnPick && query.isNotBlank()) {
                    org.fossify.home.dikciz.DikcizFrecencySignals.recordSearchSelection(
                        activity.applicationContext,
                        application.component.packageName,
                    )
                }
                if (learnPick && query.trim().length >= 2) {
                    activity.graphWiring.onSearchPick(
                        query,
                        application.serializedTargetKey,
                        pickOrigin,
                        System.currentTimeMillis(),
                    )
                }
            }
        }
    }

    private fun queryProviders(query: String): List<DikcizSearchResult> {
        val configuration = activity.homeConfiguration ?: return emptyList()
        return DikcizSearchProviders.query(
            activity.applicationContext,
            configuration.searchProviders,
            DikcizSearchProviderStore.read(activity.applicationContext),
            query,
            activity.searchAppCandidates(configuration),
            limit = 12,
            groupMembersByPackage = activity.groupMembersByPackage(),
            hiddenPackages = configuration.frecency.hiddenPackages,
            includeKinds = DikcizSearchProviderKind.entries
                .filter { it != DikcizSearchProviderKind.Apps }
                .toSet(),
            includePrivateDestinations = true,
            conditionalRanking = configuration.frecency.providerConditionalRanking,
            catalogAliasesByPackage = activity.searchWiring.inputs(
                configuration.frecency.catalogAliasesEnabled,
                configuration.frecency.newInstallBoostEnabled,
                System.currentTimeMillis(),
            ).first,
            tagsByPackage = configuration.frecency.tags,
            notesByPackage = configuration.frecency.notes,
            smartGroups = configuration.frecency.smartGroups,
            savedSearches = configuration.frecency.savedSearches,
        ).results
    }

    /**
     * Lightweight check for an exact-name "search in" provider
     * (web, Muse) from RAM, so typing its name puts it in the
     * second place on FIRST display without ever moving
     * visible rows after render. The other provider kinds
     * answer with item lists and keep arriving below.
     */
    private fun syncExactProviderResults(query: String): List<DikcizSearchResult> {
        val configuration = activity.homeConfiguration ?: return emptyList()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        return configuration.searchProviders.providers.mapIndexedNotNull { index, provider ->
            if (!provider.enabled) return@mapIndexedNotNull null
            val named = provider.title?.equals(trimmed, ignoreCase = true) == true ||
                provider.id.equals(trimmed, ignoreCase = true) ||
                provider.kind.persistedValue.equals(trimmed, ignoreCase = true)
            if (!named) return@mapIndexedNotNull null
            when (provider.kind) {
                DikcizSearchProviderKind.Web ->
                    DikcizSearchProviders.webResult(activity.resources, provider, trimmed, index)
                DikcizSearchProviderKind.Muse -> if (museAvailable) {
                    DikcizSearchProviders.museResult(activity.resources, provider, trimmed, index)
                } else {
                    null
                }
                else -> null
            }
        }
    }

    private fun resolveMuseAvailable(): Boolean {
        val providers = activity.homeConfiguration?.searchProviders?.providers
            .orEmpty()
        if (providers.none {
                it.enabled && it.kind == DikcizSearchProviderKind.Muse
            }
        ) {
            return false
        }
        return DikcizSearchProviders.museUnavailableReason(
            activity.applicationContext,
        ) == null
    }

    private fun handleProviderResult(result: DikcizSearchResult, query: String) {
        when {
            result.actionId == "grammar-help" -> Unit
            result.actionId.startsWith(DikcizSearchProviders.SAVED_SEARCH_PREFIX) ||
                result.actionId.startsWith(DikcizSearchProviders.SMART_GROUP_PREFIX) -> {
                val rerun = result.actionId.substringAfter(':')
                view.searchInput.setText(rerun)
                view.searchInput.setSelection(rerun.length)
            }
            result.actionId.startsWith(DikcizSearchProviders.SHORTCUT_ACTION_PREFIX) -> {
                val confirmDialog = activity.panelDialogBuilder()
                    .setTitle(result.title)
                    .setMessage(
                        activity.getString(
                            R.string.dikciz_shortcut_confirm,
                            result.subtitle ?: result.title,
                        ),
                    )
                    .setPositiveButton(R.string.dikciz_shortcut_run) { _, _ ->
                        executeProviderResult(result, query)
                    }
                    .setNegativeButton(R.string.dikciz_dialog_cancel, null)
                    .create()
                activity.showActiveDialog(confirmDialog) {
                    activity.publishAutomationUIRendered()
                }
            }
            else -> executeProviderResult(result, query)
        }
    }

    private fun executeProviderResult(result: DikcizSearchResult, query: String) {
        val configuration = activity.homeConfiguration ?: return
        val provider = configuration.searchProviders.provider(result.providerId) ?: return
        val policyDenied = try {
            DikcizPolicy.requireCommandTarget(
                DikcizActor.ownerUi("drawer"),
                "searchProviderExecute",
                JSONObject().put("providerId", result.providerId),
                safeMode = activity.isSafeMode,
                executionId = DikcizActorPipeline.newExecutionId(),
            )
            false
        } catch (exception: DikcizAutomationRequestException) {
            DikcizMessages.show(
                activity,
                DikcizUserErrors.message(activity.resources, exception, activity.getString(R.string.dikciz_blocked_by_policy)),
            )
            true
        }
        if (policyDenied) return
        val outcome = DikcizSearchProviders.execute(
            activity.applicationContext,
            provider,
            DikcizSearchProviderStore.read(activity.applicationContext),
            result.actionId,
            query,
        ) { component ->
            component.packageName !in configuration.frecency.hiddenPackages &&
                activity.launchExplicitComponent(
                    component,
                    DikcizLaunchSource.Shortcut,
                )
        }
        when (outcome.optString("outcome")) {
            "launched" -> {
                if (result.actionId.startsWith(DikcizSearchProviders.SHORTCUT_ACTION_PREFIX)) {
                    activity.recordLaunchEvent(
                        result.actionId
                            .removePrefix(DikcizSearchProviders.SHORTCUT_ACTION_PREFIX)
                            .substringBefore('/'),
                        DikcizLaunchSource.Shortcut,
                        queryLength = query.trim().length,
                    )
                }
                close()
            }
            "unsupported" -> DikcizMessages.show(
                activity,
                R.string.dikciz_drawer_provider_file_info,
            )
            else -> DikcizMessages.show(
                activity,
                R.string.dikciz_drawer_provider_unavailable,
            )
        }
    }

    /**
     * PL-4.4 provider row hold menu: "Set up search providers" + "Do not show".
     * "Do not show" persists by disabling the provider in `launcher.searchProviders`
     * (where provider config already lives; byte-identical when unused).
     */
    private fun showProviderHoldMenu(result: DikcizSearchResult, anchor: View) {
        val configuration = activity.homeConfiguration ?: return
        val provider = configuration.searchProviders.provider(result.providerId)
        val entries = mutableListOf<UiMenuItem>()
        entries += UiMenuItem(
            title = activity.getString(R.string.dikciz_drawer_provider_setup),
            icon = UiIcon.Tune,
            onClick = { showSearchProvidersSetupDialog() },
        )
        if (provider != null && provider.kind != DikcizSearchProviderKind.Apps) {
            entries += UiMenuItem(
                title = activity.getString(R.string.dikciz_drawer_provider_hide),
                icon = UiIcon.VisibilityOff,
                onClick = { disableProvider(provider) },
            )
        }
        UiMenu(activity).show(
            host = activity.overlayHost,
            header = activity.getString(R.string.dikciz_drawer_provider_menu_title),
            firstPage = entries,
            anchor = anchorRectInOverlay(anchor),
        )
    }

    private fun disableProvider(provider: DikcizSearchProvider) {
        val saved = activity.updateConfiguration { current ->
            val updatedProviders = current.searchProviders.providers.map { item ->
                if (item.id == provider.id) item.copy(enabled = false) else item
            }
            current.copy(
                searchProviders = current.searchProviders.copy(
                    providers = updatedProviders,
                ),
            )
        }
        if (saved) {
            view.hideProviderFromCurrentResults(provider.id)
            DikcizMessages.show(
                activity,
                activity.getString(
                    R.string.dikciz_drawer_provider_hidden_message,
                    provider.title ?: provider.id,
                ),
            )
        }
    }

    private fun showSearchProvidersSetupDialog() {
        val configuration = activity.homeConfiguration ?: return
        val listColumn = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
        }
        configuration.searchProviders.providers
            .filter { it.kind != DikcizSearchProviderKind.Apps }
            .forEach { provider ->
                val title = provider.title ?: provider.id.replaceFirstChar { it.uppercase() }
                listColumn.addView(
                    UiRow(activity).configure(
                        title = title,
                        trailing = UiRowTrailing.Switch,
                        switchChecked = provider.enabled,
                        onSwitchChanged = { enabled ->
                            activity.updateConfiguration { current ->
                                val next = current.searchProviders.providers.map { item ->
                                    if (item.id == provider.id) {
                                        item.copy(enabled = enabled)
                                    } else {
                                        item
                                    }
                                }
                                current.copy(
                                    searchProviders = current.searchProviders.copy(
                                        providers = next,
                                    ),
                                )
                            }
                        },
                    ),
                )
            }
        val scroll = ScrollView(activity).apply { addView(listColumn) }
        UiDialog.show(
            host = activity.overlayHost,
            title = activity.getString(R.string.dikciz_drawer_provider_setup_title),
            content = scroll,
            actions = listOf(
                UiDialogAction(
                    label = activity.getString(R.string.dikciz_dialog_close),
                    kind = UiButtonKind.Filled,
                    dismisses = true,
                ),
            ),
        )
    }

    private fun anchorRectInOverlay(anchor: View): Rect? {
        if (anchor.width <= 0 || anchor.height <= 0) return null
        val hostLoc = IntArray(2)
        val anchorLoc = IntArray(2)
        activity.overlayHost.getLocationOnScreen(hostLoc)
        anchor.getLocationOnScreen(anchorLoc)
        val left = anchorLoc[0] - hostLoc[0]
        val top = anchorLoc[1] - hostLoc[1]
        return Rect(left, top, left + anchor.width, top + anchor.height)
    }

    private fun providerNamesById(): Map<String, String> {
        val providers = activity.homeConfiguration?.searchProviders?.providers
            ?: return emptyMap()
        return providers.associate { provider ->
            provider.id to (provider.title ?: provider.id)
        }
    }

    /**
     * DW-9: last launch per package from Frecency's own
     * launch log (no usage-access permission, no new
     * signal) and first-install per package from
     * PackageManager, both off-main. Hidden and
     * don't-learn packages are left out entirely, so a
     * sort can never surface what frecency must not learn
     * from (I-11). Work copies share their package's
     * times; their rows stay distinct by target key.
     */
    private fun computeSortMetadata(
        applications: List<DikcizLaunchableApp>,
    ): Pair<Map<String, Long>, Map<String, Long>> {
        val frecency = activity.homeConfiguration?.frecency
        val blocked = frecency?.let {
            it.hiddenPackages + it.dontLearnPackages +
                it.excludedPackages
        }.orEmpty()
        val lastUsed = mutableMapOf<String, Long>()
        runCatching {
            DikcizLaunchEventLog.read(activity.applicationContext)
        }.getOrElse { emptyList() }.forEach { event ->
            if (event.packageName in blocked) return@forEach
            val known = lastUsed[event.packageName] ?: 0L
            if (event.timestampMilliseconds > known) {
                lastUsed[event.packageName] =
                    event.timestampMilliseconds
            }
        }
        val firstInstall = mutableMapOf<String, Long>()
        val packageManager = activity.applicationContext.packageManager
        applications.asSequence()
            .map { it.packageName }
            .distinct()
            .filter { it !in blocked }
            .forEach { packageName ->
                val installedMs = runCatching {
                    packageManager.getPackageInfo(
                        packageName, NO_PACKAGE_FLAGS,
                    ).firstInstallTime
                }.getOrDefault(0L)
                if (installedMs > 0L) {
                    firstInstall[packageName] = installedMs
                }
            }
        return lastUsed to firstInstall
    }

    /**
     * PL-4.2 new-app mark: installed after Frecency's own first install,
     * age <= 3 days, and not yet launched via Frecency's launch log.
     */
    private fun computeNewAppBadges(
        applications: List<DikcizLaunchableApp>,
    ): Set<String> {
        val nowMs = System.currentTimeMillis()
        val appContext = activity.applicationContext
        val launcherInstalledMs = runCatching {
            appContext.packageManager
                .getPackageInfo(activity.packageName, NO_PACKAGE_FLAGS)
                .firstInstallTime
        }.getOrDefault(0L)
        if (launcherInstalledMs <= 0L) return emptySet()
        val recent = mutableListOf<Pair<String, Long>>()
        for (app in applications) {
            if (app.userSerialNumber != AppTargetKey.PERSONAL_USER_SERIAL) continue
            val installedMs = runCatching {
                appContext.packageManager
                    .getPackageInfo(app.packageName, NO_PACKAGE_FLAGS)
                    .firstInstallTime
            }.getOrDefault(0L)
            if (isWithinNewBadgeWindow(installedMs, launcherInstalledMs, nowMs)) {
                recent += app.packageName to installedMs
            }
        }
        if (recent.isEmpty()) return emptySet()
        val events = runCatching { DikcizLaunchEventLog.read(appContext) }
            .getOrElse { emptyList() }
        return recent.mapNotNull { (pkg, installedMs) ->
            val launches = DikcizNewInstallTracker.launchesSinceInstall(
                events,
                pkg,
                installedMs,
            )
            if (launches == 0) pkg else null
        }.toSet()
    }

    private fun drawerAppSemanticID(application: DikcizLaunchableApp): String =
        "$SEMANTIC_DRAWER_APP_PREFIX${application.component.flattenToString()}"

    private fun drawerAppActionsSemanticID(application: DikcizLaunchableApp): String =
        "$SEMANTIC_DRAWER_APP_ACTIONS_PREFIX${application.component.flattenToString()}"

    companion object {
        private const val COVER_NAME = "appList"

        /** DW-12: first-viewport icons pre-decoded off-main. */
        private const val PREWARM_ICON_COUNT = 20

        /** D29-11: about two rows of a band on a phone. */
        private const val PREWARM_ICONS_PER_BAND = 18
        const val NEW_BADGE_WINDOW_MS: Long = 3L * 24L * 60L * 60L * 1000L

        fun drawerAppSemanticID(application: DikcizLaunchableApp): String =
            "$SEMANTIC_DRAWER_APP_PREFIX${application.component.flattenToString()}"

        /**
         * The cache is from before this opening: apply today's blocks again so
         * an app hidden, excluded or removed since then never shows.
         */
        fun primeableSuggestions(
            cached: List<org.fossify.home.dikciz.DikcizSuggestionStripView.Entry>,
            frecency: DikcizFrecencyConfiguration?,
            browsePackages: Set<String>,
        ): List<org.fossify.home.dikciz.DikcizSuggestionStripView.Entry> {
            if (frecency?.suggestionsEnabled == false) return emptyList()
            val blocked = frecency?.let {
                it.hiddenPackages + it.excludedPackages + it.dontLearnPackages
            }.orEmpty()
            return cached.filter { entry ->
                val packageName = entry.application?.component?.packageName
                    ?: return@filter true
                packageName in browsePackages && packageName !in blocked
            }
        }

        fun isWithinNewBadgeWindow(
            firstInstallMs: Long,
            launcherFirstRunMs: Long,
            nowMs: Long,
        ): Boolean =
            firstInstallMs > 0L &&
                firstInstallMs > launcherFirstRunMs &&
                nowMs >= firstInstallMs &&
                (nowMs - firstInstallMs) <= NEW_BADGE_WINDOW_MS
    }
}
