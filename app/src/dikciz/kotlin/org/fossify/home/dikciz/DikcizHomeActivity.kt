package org.fossify.home.dikciz

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.res.Configuration as AndroidConfiguration
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.net.Uri
import android.os.Bundle
import android.os.FileObserver
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.Button
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.core.content.ContextCompat
import androidx.core.view.doOnLayout
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import org.fossify.home.BuildConfig
import org.fossify.home.R
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.io.IOException
import kotlin.math.roundToInt

class DikcizHomeActivity : Activity() {

    internal class AppGroupTile(context: Context, val widget: AppGroupHomeWidget) : LinearLayout(context) {
        val preview = FrameLayout(context)
        val unavailable = TextView(context)
        var applications: List<DikcizLaunchableApp> = emptyList()
    }

    private val appGroupPackageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val packageName = intent.data?.schemeSpecificPart ?: return
            // Change feed: package events are journal-always, even with
            // no widget subscription (design §4.3). Metadata only.
            DikcizChangeFeed.packageChanged(context, intent)
            val plan = dikcizPackageEventPlan(
                intent.action,
                intent.getBooleanExtra(
                    Intent.EXTRA_REPLACING, false,
                ),
            ) ?: return
            // A package change can rename, re-icon or remove any app the
            // catalogue, group previews, chrome shortcuts and dock show.
            appIconCache.evictPackage(packageName)
            DikcizAppIcon.evictPackage(packageName)
            synchronized(appCatalogueLock) {
                appCatalogueGeneration += 1
                cachedLaunchableApps = null
                cachedAppGroupMembers.clear()
            }
            // Chrome app shortcuts resolve label/icon at render time and
            // the shortcut list itself does not change on a package
            // change, so without this the row keeps a removed app's old
            // icon and label until the next configuration edit.
            renderedChromeShortcuts = null
            renderedChromeShowLabels = null
            if (plan.pruneDisplayedPackage) {
                pruneDisplayedPackage(packageName)
            }
            prewarmCatalogue()
            configureLauncherControl()
            // A package event is an explicit boundary: the
            // order-stability hold must not keep a removed
            // app (or hide a newly installed one) on a
            // visible surface until idle/return. That hold
            // was the uninstall-refresh bug.
            refreshDock(
                userInitiated = plan.adoptRefreshImmediately,
            )
            cachedPageAutomationViews.values.forEach { views ->
                views.values.filterIsInstance<AppGroupTile>().forEach { tile ->
                    if (tile.widget.components.any { ComponentName.unflattenFromString(it)?.packageName == packageName }) {
                        refreshAppGroupTile(tile)
                    }
                }
            }
            // HTML widgets (Frequent) re-read their pool
            // now instead of at the next visibility flip
            // or 60s interval. No package name crosses:
            // the event only says the installed set moved.
            notifyHtmlWidgetsPackageChange()
        }
    }

    /**
     * Synchronously drop [packageName] from every displayed
     * surface and ranking cache, before the async dock scan
     * refills the row. Drawer query, categories query and
     * page selection are untouched: this is invalidation,
     * not a home return.
     */
    private fun pruneDisplayedPackage(packageName: String) {
        lastFrecencyScores = lastFrecencyScores - packageName
        lastFrecencyPins = lastFrecencyPins - packageName
        lastContextByPackage =
            lastContextByPackage - packageName
        DikcizDisplayedOrderState.publishScores(
            lastFrecencyScores, lastFrecencyPins,
        )
        DikcizFrequentOrderCache.invalidatePackage(packageName)
        DikcizDockRowState.invalidatePackage(packageName)
        runCatching {
            dockExecutor.execute {
                DikcizDockRowState.persist(applicationContext)
            }
        }
        displayedCategoryOrder.keys.toList().forEach { key ->
            displayedCategoryOrder[key] =
                displayedCategoryOrder[key].orEmpty()
                    .withoutPackage(packageName) { it }
        }
        pendingDockRefresh = pendingDockRefresh?.let { pending ->
            pending.copy(
                entries = pending.entries.withoutPackage(
                    packageName,
                ) { dikcizComponentKeyPackage(it.key) },
                suggestionEntries = pending.suggestionEntries
                    .withoutPackage(packageName) {
                        dikcizComponentKeyPackage(it.key)
                    },
                scores = pending.scores - packageName,
                pins = pending.pins - packageName,
            )
        }
        if (::dockView.isInitialized) {
            val kept = dockView.entries.withoutPackage(
                packageName,
            ) { dikcizComponentKeyPackage(it.key) }
            if (kept.size != dockView.entries.size) {
                dockView.setEntries(
                    kept.mapIndexed { index, entry ->
                        entry.copy(
                            semanticID =
                                dikcizDockSemanticID(index),
                        )
                    },
                )
                registerDockAutomationViews()
            }
        }
        lastSuggestionEntries = lastSuggestionEntries
            .withoutPackage(packageName) {
                dikcizComponentKeyPackage(it.key)
            }
        bindSuggestionsWidgets()
        bindCategoriesWidgets(adoptNewOrder = true)
        if (::appDrawer.isInitialized && appDrawer.isOpen) {
            appDrawer.removePackage(packageName)
            registerAppDrawerAutomationViews()
        }
    }

    /** Every live HTML widget view, retained pages included. */
    private fun allHtmlWidgetViews():
        List<DikcizHtmlWidgetView> {
        if (!::widgetContainer.isInitialized) return emptyList()
        val canvases = cachedPageCanvases.values.toSet() +
            widgetContainer
        return canvases.flatMap { canvas ->
            canvas.collectHtmlWidgetViews()
        }.distinct()
    }

    private fun notifyHtmlWidgetsPackageChange() {
        allHtmlWidgetViews().forEach { widgetView ->
            widgetView.notifyPackageChange()
        }
    }

    /**
     * Home-return reset (owner backlog 2026-12-22): the
     * app list/drawer hides and resets, the Frequent
     * widget search clears, categories search/expansion
     * resets. Runs on every start (return from another
     * app, recents, settings, uninstall dialog) and on a
     * Home intent while already home, before the first
     * frame and before any explicitly requested surface
     * (drawer shortcut extra) opens fresh. Cold start is
     * a no-op: nothing is open yet.
     */
    private fun resetSurfacesForHomeReturn() {
        if (::appDrawer.isInitialized && appDrawer.isOpen) {
            closeAppDrawer()
        } else if (::appDrawer.isInitialized) {
            appDrawer.clearSearch()
        }
        categoriesWidgetViews.values.forEach { view ->
            view.resetSearchAndCollapse()
        }
        allHtmlWidgetViews().forEach { widgetView ->
            widgetView.notifyHomeReturn()
        }
    }

    /**
     * Work-profile package events arrive only through
     * LauncherApps, never the personal broadcast receiver.
     * Personal events are skipped here (the receiver owns
     * them, including change-feed journaling); work events
     * invalidate the catalogue and the serial-scoped
     * drawer/categories rows. An unresolvable serial is
     * fail-closed: cache invalidation only, never aliasing
     * the event onto the personal copy.
     */
    private val launcherAppsPackageCallback =
        object : android.content.pm.LauncherApps.Callback() {
            override fun onPackageRemoved(
                packageName: String,
                user: android.os.UserHandle,
            ) = onProfilePackageEvent(packageName, user, true)

            override fun onPackageAdded(
                packageName: String,
                user: android.os.UserHandle,
            ) = onProfilePackageEvent(packageName, user, false)

            override fun onPackageChanged(
                packageName: String,
                user: android.os.UserHandle,
            ) = onProfilePackageEvent(packageName, user, false)

            override fun onPackagesAvailable(
                packageNames: Array<out String>,
                user: android.os.UserHandle,
                replacing: Boolean,
            ) {
                packageNames.forEach { packageName ->
                    onProfilePackageEvent(
                        packageName, user, false,
                    )
                }
            }

            override fun onPackagesUnavailable(
                packageNames: Array<out String>,
                user: android.os.UserHandle,
                replacing: Boolean,
            ) {
                if (replacing) return
                packageNames.forEach { packageName ->
                    onProfilePackageEvent(
                        packageName, user, true,
                    )
                }
            }
        }

    private fun onProfilePackageEvent(
        packageName: String,
        user: android.os.UserHandle,
        removed: Boolean,
    ) {
        if (user == android.os.Process.myUserHandle()) return
        val serial = AppShortcutFetcher.canonicalSerialFor(
            this, user,
        )
        appIconCache.evictPackage(packageName)
        synchronized(appCatalogueLock) {
            appCatalogueGeneration += 1
            cachedLaunchableApps = null
            cachedAppGroupMembers.clear()
        }
        if (removed && serial != null &&
            ::appDrawer.isInitialized && appDrawer.isOpen
        ) {
            appDrawer.removePackage(packageName, serial)
            registerAppDrawerAutomationViews()
        }
        prewarmCatalogue()
        bindCategoriesWidgets(adoptNewOrder = true)
        refreshDock(userInitiated = true)
        notifyHtmlWidgetsPackageChange()
    }

    internal lateinit var appDrawer: DikcizAppDrawerView

    // T3-2: lateinit backing-field checks are only legal inside
    // the declaring class; extracted handlers use these accessors.
    internal fun appDrawerInitialized(): Boolean =
        ::appDrawer.isInitialized

    internal fun agentCardsContainerInitialized(): Boolean =
        ::agentCardsContainer.isInitialized
    private var calendarChipView: android.widget.TextView? = null
    private var lastUnlockAutoSwitchMilliseconds = 0L
    // Unlock page auto-select (tranche D, opt-in): USER_PRESENT
    // only, hysteresis/cooldown in DikcizUnlockPage.
    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_USER_PRESENT) {
                applyUnlockPageAutoSelect()
                refreshCalendarChip()
            }
        }
    }
    private lateinit var bottomChromeRow: LinearLayout
    internal lateinit var dockView: DikcizDockView
    /** Live placed suggestions widgets by widget id (0.68.0). */
    internal val suggestionsWidgetViews =
        mutableMapOf<String, DikcizSuggestionsWidgetView>()
    private var lastSuggestionEntries:
        List<DikcizSuggestionStripView.Entry> = emptyList()
    /** Live placed categories widgets by widget id (0.78.0). */
    internal val categoriesWidgetViews =
        mutableMapOf<String, DikcizCategoriesWidgetView>()
    internal val registeredCategorySemanticIDs = mutableSetOf<String>()
    internal lateinit var horizontalPageIndicator: DikcizPageIndicatorView
    internal lateinit var launcherContent: LinearLayout
    private lateinit var pageArea: FrameLayout
    private lateinit var pageAreaRow: LinearLayout
    private var drawerPreviousFocus: View? = null
    private var homeAccessibilityBeforeDrawer = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
    private var homeFocusBeforeDrawer = ViewGroup.FOCUS_BEFORE_DESCENDANTS
    internal lateinit var launcherControl: DikcizLauncherControlView
    private lateinit var launcherWallpaper: ImageView
    internal lateinit var pageCanvasHost: FrameLayout
    internal lateinit var pageScrollView: DikcizPageScrollView
    private lateinit var safeModeControls: LinearLayout
    internal lateinit var agentCardsContainer: LinearLayout
    private val agentCardListener: () -> Unit = {
        runOnUiThread { if (::agentCardsContainer.isInitialized) renderAgentCards() }
    }
    /** Semantic ID -> posting actor label, for snapshot gating. */
    private val agentCardSemanticActors = mutableMapOf<String, String>()
    private val agentCardTimerRunnable = Runnable {
        if (!isFinishing && !isDestroyed) renderAgentCards()
    }
    private lateinit var safeModeExitButton: Button
    private lateinit var safeModeResetButton: Button
    internal lateinit var widgetContainer: DikcizPageGridLayout
    internal lateinit var verticalPageIndicator: DikcizPageIndicatorView

    internal lateinit var appWidgetHost: AppWidgetHost
    internal lateinit var appWidgetManager: AppWidgetManager
    internal lateinit var widgetPickerCatalogue: DikcizWidgetPickerCatalogue
    internal val homeConfigStore: HomeConfigStore
        get() = DikcizControlPlaneRuntime.homeConfigStore
    internal lateinit var dikcizThemeStore: DikcizThemeStore
    // T3-1: planes are runtime-owned and survive this activity
    // while the keepalive conditions hold.
    internal val automationControlPlane: DikcizAutomationControlPlane
        get() = DikcizControlPlaneRuntime.automationControlPlane
    internal val mcpControlPlane: DikcizMcpControlPlane
        get() = DikcizControlPlaneRuntime.mcpControlPlane

    // This instance's accessibility remote-demand provider, kept
    // for identity comparison on destroy: a recreated activity
    // registers its own, and the outgoing instance must not
    // clear the incoming one's provider.
    private var remoteDemandProvider: (() -> Int)? = null
    // FT-5 (PLAN.md v2 B1/B4/B6): per-instance tsnet supervisor,
    // identity-guarded auth restart callback, and the duplicate
    // poll-chain guard. A recreated instance gets a fresh
    // supervisor; the outgoing instance must not clear the
    // incoming one's restartCallback or stop its tsnet node.
    // T3-1: the supervisor is runtime-owned (process-scoped);
    // this activity reads/writes the same instance.
    internal val tsnetSupervisor: DikcizTsnetSupervisor
        get() = DikcizControlPlaneRuntime.tsnetSupervisor
    private var authRestartCallback: (() -> Unit)? = null
    private var lifecycleHealCallback: (() -> JSONObject)? = null
    private var controlConfigurationPollScheduled: Boolean
        get() = DikcizControlPlaneRuntime
            .controlConfigurationPollScheduled
        set(value) {
            DikcizControlPlaneRuntime
                .controlConfigurationPollScheduled = value
        }
    internal val deviceFiles by lazy {
        DikcizDeviceFiles(applicationContext, dikcizLogger)
    }
    internal val nativeData by lazy {
        DikcizNativeData(applicationContext, dikcizLogger)
    }
    // T3-1: logger/auth/ports are runtime-owned singletons.
    internal val dikcizLogger: DikcizLogger
        get() = DikcizControlPlaneRuntime.logger
    internal val remoteAccessAuth: DikcizRemoteAccessAuth
        get() = DikcizControlPlaneRuntime.remoteAccessAuth
    internal val controlPorts: DikcizControlPorts
        get() = DikcizControlPlaneRuntime.controlPorts
    internal lateinit var dikcizStyleRenderer: DikcizStyleRenderer
    private lateinit var appActionRunner: DikcizAppActionRunner
    private lateinit var homeGestureDetector: DikcizHomeGestureDetector
    internal val privilegedShell = DikcizPrivilegedShell()
    internal val automationViews = mutableMapOf<String, View>()
    internal var appActionSheetController: AppActionSheetController? = null
    internal var appMenuContextHolder: AppMenuHost? = null
    internal val cachedPageAutomationViews = mutableMapOf<String, Map<String, View>>()
    internal val cachedPageCanvases = mutableMapOf<String, DikcizPageGridLayout>()
    private val cachedPageModels = mutableMapOf<String, HomePage>()
    internal var renderedHomeConfiguration: HomeConfiguration? = null
    private var isConfigurationReloadPending = false
    private var hasDeferredConfigurationReload = false
    private var pendingPageSelectionSaves = 0
    @Volatile
    private var pageSelectionSaveRevision = 0L
    internal val widgetEditorAutomationSemanticIDs = mutableSetOf<String>()
    internal val providerAutomationViews = mutableMapOf<String, ProviderAutomationView>()
    internal val pendingHtmlContentFits = mutableSetOf<String>()
    private val recoveringHtmlWidgetIDs = mutableSetOf<String>()
    // Activation cards dismissed with "Not now", keyed by unit
    // key + current hash so a changed unit asks again.
    private val dismissedActivationCards = mutableSetOf<String>()
    internal var providerAutomationRenderTokenSequence = INITIAL_PROVIDER_AUTOMATION_RENDER_TOKEN
    private var activeTheme: DikcizTheme? = null

    /**
     * The live configuration. Every assignment is a load, save, or
     * replace that already applied, so it also records the
     * process-lifetime seed a recreated instance renders from
     * before its validating reload. Safe mode never stores: its
     * bundled-only configuration must not become the normal seed.
     */
    internal var homeConfiguration: HomeConfiguration? = null
        set(value) {
            field = value
            if (value != null && !isSafeMode) {
                DikcizHomeProcessCache.process.storeConfiguration(value)
            }
        }

    /** Last configuration seen, for onConfigurationChanged diffs. */
    private var lastKnownConfiguration: AndroidConfiguration? = null

    /** A visual configuration change deferred past an interaction. */
    private var hasPendingConfigurationRender = false

    /** This instance seeded its first frame from the process cache. */
    private var seededFromProcessCache = false

    /** Automation sync owed by a process-cache seed (after frame). */
    private var seededAutomationSyncPending = false
    private val controlConfigFileObservers
        get() = DikcizControlPlaneRuntime.controlConfigFileObservers
    private var controlConfigFingerprint: String?
        get() = DikcizControlPlaneRuntime.controlConfigFingerprint
        set(value) {
            DikcizControlPlaneRuntime.controlConfigFingerprint = value
        }
    private var appliedControlPorts: DikcizControlPortsStatus?
        get() = DikcizControlPlaneRuntime.appliedControlPorts
        set(value) {
            DikcizControlPlaneRuntime.appliedControlPorts = value
        }
    private val pollControlConfigurationRunnable = Runnable(::pollControlConfiguration)
    private val restartControlPlanesRunnable = Runnable(::refreshControlConfiguration)
    private val automationInstanceID = java.util.UUID.randomUUID().toString()
    private var isRemoteRestartScheduled = false
    private val configurationFileObservers = mutableListOf<ConfigurationFileObserver>()
    internal var pendingProviderWidget: PendingProviderWidget? = null
    internal var pendingProviderReconfiguration: ProviderHomeWidget? = null
    internal var activeWidgetEdit: ActiveWidgetEdit? = null
    internal var activeWidgetResize: ActiveWidgetResize? = null
    private var activeWidgetResizeGesture: WidgetResizeGesture? = null
    internal var activeWidgetMove: ActiveWidgetMove? = null
    private var isWidgetDropPending = false
    private var armedWidgetMoveID: String? = null
    internal var activeDialog: AlertDialog? = null

    /** Settings ancestor stack: Back pops to the parent page. */
    internal val settingsBackStack = DikcizSettingsBackStack()

    /** Suppresses stack-clear while a dialog is replaced or popped. */
    internal var suppressSettingsBackClear = false

    /**
     * Package the active dialog acts on, tagged at the app-actions
     * / destructive / launchable-actions show sites. While that
     * package is hidden the whole dialog is protected (masked in
     * every screenshot/stream, semantic tap and gesture gated)
     * for actors without hidden authority: its buttons carry
     * generic labels and semantic IDs that per-node hidden
     * matching cannot see.
     */
    internal var activeDialogHiddenPackage: String? = null

    /** Cached whole-dialog hidden flag; refreshed on every publish. */
    internal var activeDialogReferencesHidden: Boolean = false

    /** Active dialog is the policy dialog (real-owner-touch only). */
    internal var activeDialogIsPolicy: Boolean = false
    internal var securityDialogShownAtUptime: Long = 0
    private var pendingWidgetMove: PendingWidgetMove? = null
    internal var pageAutomationViewCapture: MutableMap<String, View>? = null
    private var pageBeingBuilt: HomePage? = null
    internal var visiblePermissionRequirement: DikcizDeviceAccessRequirement? = null
    internal lateinit var permissionRequests: DikcizPermissionRequests
    private var controlPlanesStarted: Boolean
        get() = DikcizControlPlaneRuntime.controlPlanesStarted
        set(value) {
            DikcizControlPlaneRuntime.controlPlanesStarted = value
        }
    private var controlPlanesStartedAtElapsed: Long
        get() = DikcizControlPlaneRuntime
            .controlPlanesStartedAtElapsed
        set(value) {
            DikcizControlPlaneRuntime
                .controlPlanesStartedAtElapsed = value
        }
    private var lastControlPlaneHealAtElapsed: Long
        get() = DikcizControlPlaneRuntime
            .lastControlPlaneHealAtElapsed
        set(value) {
            DikcizControlPlaneRuntime
                .lastControlPlaneHealAtElapsed = value
        }
    internal var isActivityStarted = false
    internal var isActivityResumed = false
    // Home-return diagnostics (stopped duration, trims since
    // stop) live in DikcizHomeProcessCache: on the recreate path
    // the instance that stopped is gone, and instance fields lost
    // the record exactly when the return flashed.
    private var controlPlaneStartAttemptsRemaining: Int
        get() = DikcizControlPlaneRuntime
            .controlPlaneStartAttemptsRemaining
        set(value) {
            DikcizControlPlaneRuntime
                .controlPlaneStartAttemptsRemaining = value
        }
    // T10 self-healing: heal timestamps for the crash-loop guard
    // and the degraded latch are runtime-owned (T3-1); the network
    // callback is registered by the runtime too.
    private val controlPlaneHealTimes
        get() = DikcizControlPlaneRuntime.controlPlaneHealTimes
    private var controlPlaneDegradedNotified: Boolean
        get() = DikcizControlPlaneRuntime.controlPlaneDegradedNotified
        set(value) {
            DikcizControlPlaneRuntime.controlPlaneDegradedNotified =
                value
        }
    private var isControlPlaneStartRetryScheduled: Boolean
        get() = DikcizControlPlaneRuntime
            .isControlPlaneStartRetryScheduled
        set(value) {
            DikcizControlPlaneRuntime
                .isControlPlaneStartRetryScheduled = value
        }
    internal var isConfigurationErrorVisible = false

    // P1-T3 last-good fallback: true while the rendered home is
    // the read-only last-good snapshot because the live tree
    // failed to load. Cleared by the first clean live reload.
    // Every transition publishes to DikcizLastGoodGuard, the
    // process-scoped enforcement below the UI (store saves,
    // automation gate, backup restore); view enabled state alone
    // never made this read-only (review B1).
    internal var lastGoodFallbackActive = false
        set(value) {
            field = value
            DikcizLastGoodGuard.setActive(value)
        }
    internal var lastGoodFallbackError: HomeConfigException? = null
    // P1.5 quarantine banner: dismissal keyed to quarantineDigest,
    // so a changed broken set re-shows the banner.
    internal var dismissedQuarantineDigest: String? = null
    internal var quarantineBannerView: LinearLayout? = null
    private var systemBackCallback: OnBackInvokedCallback? = null
    private var hasPendingDefaultHomePageSelection = false
    private var hasPendingRenderingAssetChange = false
    internal val mainHandler = Handler(Looper.getMainLooper())
    private val decelerateInterpolator = DecelerateInterpolator()
    private val reloadConfigurationRunnable = Runnable { reloadConfiguration(false) }
    private val pollConfigurationTreeRunnable = Runnable(::pollConfigurationTree)
    private val cacheNeighborPageRunnable = Runnable(::cacheNextNeighborPage)
    private var configurationTreeFingerprints: Map<String, String>? = null
    // Stat work for the poll never runs on the main thread. onStartCommand for
    // the automation service runs there too, and Android kills the process when
    // it cannot reach startForeground within five seconds of a foreground start.
    // T3-1: process-scoped runtime poll executor; a queued drop
    // or fingerprint scan finishes after activity destruction.
    private val configurationPollExecutor: ExecutorService
        get() = DikcizControlPlaneRuntime.pollExecutor
    // T10 lifecycle work (NAS backup/sync-sized transfers,
    // heartbeat, update check) never blocks the watchdog poll.
    private val lifecycleExecutor: ExecutorService =
        Executors.newSingleThreadExecutor()
    // Usage-event scans for the dock never run on the main thread and never
    // queue behind configuration loads.
    internal val dockExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    // Catalogue prewarm: queryIntentActivities + label loads for
    // every launcher activity never run on the main thread just
    // because the drawer opened first.
    private val catalogueExecutor: ExecutorService =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "dikciz-catalogue").apply { isDaemon = true }
        }
    private var cataloguePrewarmGeneration: Int? = null
    internal val appIconCache by lazy { DikcizAppIconCache.shared(this) }
    private val appCatalogueLock = Any()
    private var cachedLaunchableApps: List<DikcizLaunchableApp>? = null
    private val cachedAppGroupMembers = mutableMapOf<String, List<DikcizLaunchableApp>>()
    private var cachedWallpaperKey: String? = null
    private var cachedWallpaperBitmap: Bitmap? = null
    private var lastLoadedConfigurationFingerprints: Map<String, String>? = null
        set(value) {
            field = value
            // Keep the process seed's fingerprints in step, so a
            // recreated instance can skip the validating load only
            // when the tree still matches what was applied. A null
            // (observed external change) invalidates the seed's
            // fingerprints the same way.
            homeConfiguration?.let { configuration ->
                DikcizHomeProcessCache.process
                    .storeFingerprints(configuration, value)
            }
        }
    // Event types at least one enabled HTML widget subscribes to,
    // refreshed on configuration sync. A superset of deliverable
    // (activation is not checked) so the skip below can only skip
    // posts no widget could accept. Read on the automation event
    // thread, written on the main thread.
    @Volatile
    internal var htmlSubscribedEventTypes: Set<DikcizAutomationEventType> =
        emptySet()
    private var dockRefreshGeneration = 0
    private var dockRefreshInFlight = false
    private var dockRefreshPending = false
    private var dockRefreshPendingUserInitiated = false
    // Home-return order stability (0.87.0): the displayed
    // dock/Frequent/categories order freezes while Home is
    // visible. An async refresh landing mid-aim is held in
    // pendingDockRefresh and applied at the next return
    // (synchronously, before the first frame), off-screen
    // after a stop, or after a long no-touch idle stretch.
    // Elapsed-realtime milliseconds.
    private var homeVisibleSinceMilliseconds = 0L
    private var homeLastTouchMilliseconds = 0L
    private var pendingDockRefresh: DockRefreshResult? = null
    private val pendingOrderIdleRunnable = Runnable {
        applyPendingDockRefreshIfIdle()
    }
    /** Displayed category-section order by widget:section. */
    // Process-scope: a recreated activity must render the
    // order the owner last saw, not label order (0.87.0).
    private val displayedCategoryOrder =
        DikcizDisplayedOrderState.categoryOrder
    // Bumped on every package change; catalogue/group loads that started
    // before the change must not store their stale result afterwards.
    private var appCatalogueGeneration = 0
    private var renderedChromeShortcuts: List<DikcizChromeShortcut>? = null
    // dockShowLabels baked into the rendered entries; part of the
    // cache key (see dikcizChromeEntriesStale).
    private var renderedChromeShowLabels: Boolean? = null
    private var dockToggleController: DikcizDockToggleController? = null
    // One connectivity-profile flip at a time: the write is a
    // multi-command shell sequence, and a second tap mid-flip
    // would race it against a half-written profile.
    private val connectivityFlipInFlight = AtomicBoolean(false)

    private fun dockToggles(): DikcizDockToggleController =
        dockToggleController ?: DikcizDockToggleController(
            context = applicationContext,
            remoteAuthStatus = { remoteAccessAuth.status() },
            setRemoteAuthEnabled = { enabled ->
                remoteAccessAuth.setEnabledFromPhone(enabled)
                // Explicit phone resume clears any non-transient
                // tsnet retry block (e.g. remote_auth_required
                // latched while paused) before listeners restart.
                if (enabled) tsnetSupervisor.resetNonTransientBlock()
            },
            safeMode = { DikcizControlPlaneRuntime.safeMode },
            restartTsnet = { startTsnetNode() },
            restartControlPlanes = { restartControlPlanes() },
            // B8b live tile state: controlPlanesStarted short-
            // circuits before mcpControlPlane is touched, and it
            // only becomes true after that plane exists.
            mcpListening = {
                controlPlanesStarted && mcpControlPlane.isListening()
            },
            listenersDegraded = { DikcizLifecycleHealth.degraded },
            tsnetRunning = {
                DikcizTsnetNode.runtimeStateSnapshot() ==
                    DikcizTsnetNode.RuntimeState.RUNNING
            },
        ).also { dockToggleController = it }
    internal val registeredChromeSemanticIDs = mutableSetOf<String>()
    internal val registeredDockSemanticIDs = mutableSetOf<String>()
    internal val registeredSuggestionSemanticIDs = mutableSetOf<String>()
    internal val registeredDrawerSuggestionSemanticIDs =
        mutableSetOf<String>()
    /** Incumbent dock variable-slot package + when it last changed. */
    private var dockVariablePackage: String? = null
    private var dockVariableChangedAtMilliseconds = 0L
    /**
     * Last computed frecency scores/pins (dock refresh, drawer
     * open). Group-dialog ordering reads this cache instead of
     * scanning usage on the main thread at tap time.
     */
    @Volatile
    private var lastFrecencyScores: Map<String, Double> =
        DikcizDisplayedOrderState.scores
    @Volatile
    private var lastFrecencyPins: Map<String, Int> =
        DikcizDisplayedOrderState.pins
    /**
     * Last computed search context multipliers by package.
     * Context derives from the usage event log
     * ([searchContextByPackage]), so it is only ever computed
     * on the async drawer-metadata scan and cached here for
     * the categories widget search; the main thread never
     * reads the event log to build search inputs. Empty
     * until the first drawer scan lands in this activity
     * instance (context then simply contributes no bonus).
     */
    @Volatile
    private var lastContextByPackage: Map<String, Double> =
        emptyMap()
    internal var horizontalIndicatorEligible = false
    internal var verticalIndicatorEligible = false
    internal val hidePageIndicatorsRunnable = Runnable { hidePageIndicators() }
    // The control-plane start retry (flag + runnable + delay
    // policy) is runtime-owned: attached and detached bind
    // failures share it, and attach/destroy transitions cancel
    // and re-drive it. No activity-local retry runnable.

    // One-shot crash-loop auto Safe Mode (P1-T4), consumed from
    // the guard at activity creation; explicit restart normally
    // clears it.
    private var autoSafeMode = false

    internal val isSafeMode: Boolean
        get() = autoSafeMode ||
            intent.getBooleanExtra(EXTRA_SAFE_MODE, false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        autoSafeMode = DikcizCrashLoopGuard.consumeAutoSafeModePending()
        if (isSafeMode) {
            // Safe Mode is the repair surface: a guard left active
            // by a destroyed fallback predecessor must not block
            // its configReplace/reset recovery writes. A normal
            // recreation keeps the guard until its own clean load
            // clears it (applyReloadedConfiguration) or the
            // fallback re-boots, so there is no writable window
            // over the corrupt tree.
            DikcizLastGoodGuard.setActive(false)
        }
        DikcizDeviceInspection.activityCreateCount += 1
        lastKnownConfiguration = AndroidConfiguration(resources.configuration)
        DikcizLegacyChatCleanup.runOnce(applicationContext)
        setContentView(R.layout.activity_dikciz_home)
        bindViews()
        refreshSystemBackCallback()
        DikcizForegroundActivity.attach(application)
        DikcizBackups.attach(applicationContext)
        // T3-1: runtime state (store/logger/auth/ports/supervisor)
        // is process-scoped and lazy-initialised by the
        // application; init here is the idempotent safety net.
        // This activity attaches as the identity-guarded UI
        // delegate and publishes its intent safe mode, replacing
        // the runtime's fail-closed default.
        DikcizControlPlaneRuntime.init(applicationContext)
        DikcizControlPlaneRuntime.publishSafeMode(isSafeMode)
        dikcizThemeStore = DikcizThemeStore(this, homeConfigStore.themeDirectory)
        permissionRequests = DikcizPermissionRequests(this, dikcizLogger) {
            mainHandler.post { if (isActivityStarted && !isFinishing && !isDestroyed) showPendingPermissionRequest() }
        }
        dikcizStyleRenderer = DikcizStyleRenderer(
            context = this,
            fontDirectory = File(
                homeConfigStore.configurationFile.parentFile,
                DikcizStyleCodec.FONT_DIRECTORY_NAME,
            ),
            onFontFallback = { font ->
                dikcizLogger.warn(
                    EVENT_FONT_FALLBACK,
                    mapOf(
                        FIELD_FONT_ID to font.id,
                        FIELD_FONT_SOURCE to font.source.persistedValue,
                    ),
                )
            },
        )
        appWidgetManager = AppWidgetManager.getInstance(this)
        widgetPickerCatalogue = DikcizWidgetPickerCatalogue(
            context = this,
            appWidgetManager = appWidgetManager,
            logger = dikcizLogger,
            loadLaunchableApps = ::launchableApps,
        )
        appActionRunner = DikcizAppActionRunner(
            context = this,
            packageManager = packageManager,
            logger = dikcizLogger,
            privilegedShell = privilegedShell,
            launchComponent = ::launchExplicitComponent,
            addShortcut = ::addAppShortcutToSelectedPage,
        )
        homeGestureDetector = DikcizHomeGestureDetector(
            context = this,
            configuration = {
                homeConfiguration?.gestures
                    ?: DikcizGesturesConfiguration()
            },
            gestureContext = ::homeGestureContext,
            onGesture = ::performGestureAction,
            onPaging = ::performPageSwipe,
        )
        appWidgetHost = object : AppWidgetHost(this, APP_WIDGET_HOST_ID) {
            override fun onCreateView(
                context: Context,
                appWidgetID: Int,
                appWidget: AppWidgetProviderInfo,
            ): AppWidgetHostView {
                return DikcizProviderWidgetHostView(
                    context = context,
                    nextAutomationRenderToken = this@DikcizHomeActivity::nextProviderAutomationRenderToken,
                ).apply {
                    setAppWidget(appWidgetID, appWidget)
                }
            }
        }
        // T3-1: attach as UI delegate. The runtime owns the
        // planes, callbacks and demand provider; mirrors below
        // keep the identity-guarded destroy clears working.
        // Attach re-registers the process callbacks (a previous
        // stop-decision destroy cleared them in this process)
        // and re-drives start if a detached retry was pending.
        DikcizControlPlaneRuntime.onUiAttached(
            uiDelegate,
            // Real release version (dikciz flavor versionName is
            // the repo VERSION file), not the "1.0.0" fallback.
            serverVersion = BuildConfig.VERSION_NAME,
        )
        remoteDemandProvider =
            DikcizControlPlaneRuntime.remoteDemandProvider
        lifecycleHealCallback = DikcizControlPlaneRuntime.healCallback
        authRestartCallback =
            DikcizControlPlaneRuntime.authRestartCallback
        registerLifecycleNetworkCallback()
        DikcizAutomationEventBus.setHtmlDomPatchListener(applicationContext, ::patchRenderedHtmlDom)
        DikcizDeviceAccessActivity.attachHost(automationInstanceID, this@DikcizHomeActivity::publishAutomationUIRendered)
        ContextCompat.registerReceiver(
            this,
            appGroupPackageReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_CHANGED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addDataScheme("package")
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        runCatching {
            getSystemService(
                android.content.pm.LauncherApps::class.java,
            )?.registerCallback(launcherAppsPackageCallback)
        }
        ContextCompat.registerReceiver(
            this, unlockReceiver,
            IntentFilter(Intent.ACTION_USER_PRESENT),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        dikcizLogger.info(EVENT_ACTIVITY_CREATED)
    }

    // ---- T3-1 UI delegate (runtime-owned control plane) ----

    private val uiDelegate =
        object : DikcizControlPlaneRuntime.UiDelegate {
            override val uiInstanceId: String
                get() = automationInstanceID

            override fun snapshot(): JSONObject = automationSnapshot()

            override fun executeCommand(
                command: DikcizAutomationCommand,
            ): JSONObject {
                return try {
                    DikcizActivityLaunches.capture {
                        executeAutomationCommand(command)
                    }
                } catch (exception: DikcizAutomationRequestException) {
                    val recovery = permissionRequests.forFailure(
                        exception.code, command.autoRequestPermissions,
                    ) ?: throw exception
                    throw DikcizAutomationRequestException(
                        exception.code, exception.message.orEmpty(), recovery,
                        cause = exception,
                    )
                }
            }

            override fun responseSentUi(commandType: String, result: JSONObject) {
                if (commandType !in
                    DikcizDeviceInspection.RESPONSE_COMMAND_TYPES
                ) {
                    return
                }
                if (result.optString("state") == "already_active") return
                mainHandler.post {
                    if (isDestroyed || isFinishing ||
                        isRemoteRestartScheduled
                    ) {
                        return@post
                    }
                    isRemoteRestartScheduled = true
                    if (commandType ==
                        DikcizDeviceInspection.TYPE_LAUNCHER_HANDOFF
                    ) {
                        performLauncherHandoff(
                            result.getString(
                                DikcizDeviceInspection.KEY_PACKAGE_NAME,
                            ),
                        )
                        return@post
                    }
                    dikcizLogger.info("remote_restart_started")
                    intent.putExtra(
                        EXTRA_SAFE_MODE,
                        result.optBoolean(
                            DikcizAutomationControlPlane.KEY_SAFE_MODE,
                        ),
                    )
                    recreate()
                }
            }

            override fun configurationAvailable(): Boolean =
                homeConfiguration != null && !isConfigurationErrorVisible

            override fun isActivityStartedUi(): Boolean = isActivityStarted

            override fun onKeepaliveDisabledUi() {
                dikcizLogger.info(EVENT_CONTROL_KEEPALIVE_DISABLED)
            }

            override fun onControlPlaneServiceStartedUi() {
                mainHandler.post {
                    if (!isDestroyed && !isFinishing) {
                        startControlPlanesIfNeeded()
                    }
                }
            }

            override fun onNetworkChangedUi() = onLifecycleNetworkChanged()

            override fun scheduleControlConfigurationRefreshUi() =
                scheduleControlConfigurationRefresh()

            override fun healControlPlanesUi(reason: String) =
                healControlPlanes(reason)

            override fun startControlPlanesUi() = startControlPlanesIfNeeded()

            override fun restartControlPlanesUi() = restartControlPlanes()
        }

    override fun onStart() {
        super.onStart()
        isActivityStarted = true
        markHomeVisible()
        if (controlPlanesStarted) {
            mainHandler.removeCallbacks(pollControlConfigurationRunnable)
            mainHandler.post(pollControlConfigurationRunnable)
        }
        mainHandler.post { if (!isFinishing && !isDestroyed) showPendingPermissionRequest() }
        dikcizLogger.info(
            EVENT_ACTIVITY_STARTED,
            mapOf(FIELD_SAFE_MODE to isSafeMode),
        )
        if (!homeConfigStore.hasSharedStorageAccess()) {
            dikcizLogger.warn(EVENT_STORAGE_ACCESS_UNAVAILABLE)
            showStorageAccessRequirement()
            startControlPlanesIfNeeded()
            openRequestedDeviceAccessSetup()
            openRequestedPolicyConfirmation()
            return
        }
        if (homeConfiguration == null && isLauncherHomeIntent()) {
            hasPendingDefaultHomePageSelection = true
        }
        val startElapsedMilliseconds = SystemClock.elapsedRealtime()
        // A recreated instance renders synchronously from the
        // process cache before the first frame; the lifecycle
        // reload below then validates fingerprints asynchronously
        // instead of loading the whole tree on the main thread
        // behind the starting window (the navy-flash path).
        val recreated = homeConfiguration == null &&
            DikcizDeviceInspection.activityCreateCount > 1
        seedFromProcessCacheIfNeeded()
        resetSurfacesForHomeReturn()
        reselectHomePageSynchronously()
        reloadConfiguration(true, isLifecycleReload = true)
        val initialLoadMilliseconds =
            SystemClock.elapsedRealtime() - startElapsedMilliseconds
        applyPendingConfigurationRenderIfIdle()
        // Order stability: a refresh held during the previous
        // visible stretch applies now, synchronously before
        // the first frame, so the return shows one stable
        // order instead of swapping ~1s in. The refresh below
        // computes the next pending order.
        applyPendingDockRefreshAtReturn()
        refreshDock()
        startLauncherServicesAfterFirstFrame()
        logHomeReturnFirstFrame(
            startElapsedMilliseconds,
            recreated = recreated,
            initialLoadMilliseconds = initialLoadMilliseconds,
        )
        openRequestedDeviceAccessSetup()
        openRequestedPolicyConfirmation()
        openRequestedShortcutSurface()
    }

    /**
     * Seeds a fresh (recreated) instance from the last applied
     * configuration in the process cache and renders it
     * synchronously, so the first frame is the populated home
     * instead of the transparent starting window. The lifecycle
     * reload that follows validates the watched-tree fingerprints
     * on the poll executor: unchanged skips the load entirely, a
     * change applies through the normal reload path, and a fatal
     * error still replaces the surface with the error screen.
     * Safe mode and cold starts (empty cache) never seed.
     */
    // detekt: boundary - any seed render failure is logged and drops the seed whole; the synchronous cold-start load then runs
    @Suppress("TooGenericExceptionCaught")
    private fun seedFromProcessCacheIfNeeded() {
        val cached = DikcizHomeProcessCache.process
            .seedConfiguration(isSafeMode)
        if (!dikcizShouldSeedFromProcessCache(
                hasLiveConfiguration = homeConfiguration != null,
                safeMode = isSafeMode,
                hasCachedConfiguration = cached != null,
            ) || cached == null
        ) {
            return
        }
        try {
            homeConfiguration = cached
            lastLoadedConfigurationFingerprints =
                DikcizHomeProcessCache.process.seedFingerprints(cached)
            dikcizLogger.configure(cached.logging)
            DikcizRuntimeState.publishSelection(
                cached.selectedPageID,
                cached.homePageID,
            )
            renderConfiguration()
            seededFromProcessCache = true
            seededAutomationSyncPending = true
            dikcizLogger.info(
                EVENT_CONFIGURATION_SEEDED_FROM_PROCESS_CACHE,
                mapOf(
                    FIELD_PAGE_COUNT to cached.pages.size,
                    FIELD_FINGERPRINTS_KNOWN to
                        (lastLoadedConfigurationFingerprints != null),
                ),
            )
        } catch (exception: RuntimeException) {
            // A seed that cannot render must not strand the home:
            // drop it whole and let the synchronous initial load
            // run exactly as a cold start would.
            dikcizLogger.warn(
                EVENT_CONFIGURATION_SEED_REJECTED,
                mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
            )
            DikcizHomeProcessCache.process.invalidateConfiguration()
            homeConfiguration = null
            renderedHomeConfiguration = null
            lastLoadedConfigurationFingerprints = null
            runCatching { clearCachedPageCanvases() }
        }
    }

    /**
     * Visual configuration changes (uiMode, density, font scale,
     * locale, layout direction, color mode, screen size/layout)
     * no longer recreate the activity; they re-render the surface
     * from the in-memory configuration so colors, dimensions, and
     * text re-resolve without a load. Keyboard and orientation
     * changes keep the retained surface as before. An active
     * widget interaction or dialog defers the re-render to the
     * next start instead of tearing it down mid-gesture.
     */
    override fun onConfigurationChanged(newConfig: AndroidConfiguration) {
        super.onConfigurationChanged(newConfig)
        val changeMask = lastKnownConfiguration?.diff(newConfig) ?: 0
        lastKnownConfiguration = AndroidConfiguration(newConfig)
        val hasActiveInteraction = activeWidgetEdit != null ||
            activeWidgetMove != null || activeWidgetResize != null ||
            isWidgetDropPending || pendingWidgetMove != null ||
            activeDialog != null
        val needsRender = dikcizConfigurationChangeNeedsRender(
            changeMask = changeMask,
            visualChangeMask = VISUAL_CONFIGURATION_CHANGE_MASK,
            hasActiveWidgetInteraction = hasActiveInteraction,
        )
        dikcizLogger.info(
            EVENT_CONFIGURATION_CHANGED,
            mapOf(
                FIELD_CHANGE_MASK to changeMask,
                FIELD_RENDERED to (needsRender &&
                    homeConfiguration != null &&
                    renderedHomeConfiguration != null),
            ),
        )
        if (changeMask and VISUAL_CONFIGURATION_CHANGE_MASK == 0) return
        if (homeConfiguration == null || renderedHomeConfiguration == null) {
            // Nothing rendered yet: the initial load renders with
            // the new resources.
            return
        }
        if (!needsRender) {
            hasPendingConfigurationRender = true
            return
        }
        // A failed re-render leaves the retained surface stale
        // rather than crashing the launcher on a system change;
        // the next reload renders from disk state.
        runCatching { renderConfiguration(refreshAssets = true) }
            .onFailure { exception ->
                dikcizLogger.warn(
                    EVENT_CONFIGURATION_CHANGED,
                    mapOf(
                        FIELD_ERROR_CLASS to
                            exception::class.java.simpleName,
                    ),
                )
            }
    }

    /** Applies a deferred visual-change re-render once idle. */
    private fun applyPendingConfigurationRenderIfIdle() {
        if (!hasPendingConfigurationRender) return
        if (activeWidgetEdit != null || activeWidgetMove != null ||
            activeWidgetResize != null || isWidgetDropPending ||
            pendingWidgetMove != null || activeDialog != null
        ) {
            return
        }
        hasPendingConfigurationRender = false
        if (homeConfiguration != null && renderedHomeConfiguration != null) {
            runCatching { renderConfiguration(refreshAssets = true) }
                .onFailure { exception ->
                    dikcizLogger.warn(
                        EVENT_CONFIGURATION_CHANGED,
                        mapOf(
                            FIELD_ERROR_CLASS to
                                exception::class.java.simpleName,
                        ),
                    )
                }
        }
    }

    /**
     * A Home intent reselects the home page. Doing that through the
     * asynchronous configuration reload showed the previously
     * selected page first, then swapped (with the page-slide
     * animation) once the fingerprint scan and full load landed:
     * the return-home flash. When the surface is already rendered,
     * reselect synchronously and without animation before the
     * first frame; persistence rides the existing async page-save
     * path, which also defers the lifecycle reload until it lands.
     * Cold start (nothing rendered yet) keeps the pending flag for
     * the initial load.
     */
    private fun reselectHomePageSynchronously() {
        if (!hasPendingDefaultHomePageSelection || isSafeMode) return
        val configuration = homeConfiguration ?: return
        // Home-return page mode: Original page (default,
        // rememberLastPage on) keeps the page the owner
        // left; Chosen page reselects the home page. The
        // selection already persists, so this holds across
        // app launches and process death.
        val targetPageID = dikcizHomeReturnTargetPageID(
            mode = DikcizHomeReturnPageMode
                .fromRememberLastPage(
                    configuration.chrome.rememberLastPage,
                ),
            selectedPageID = configuration.selectedPageID,
            homePageID = configuration.homePageID,
            pageIDs = configuration.pages.map { it.id },
        )
        if (targetPageID == null) {
            hasPendingDefaultHomePageSelection = false
            return
        }
        if (renderedHomeConfiguration == null) return
        if (activeWidgetEdit != null || activeWidgetMove != null ||
            activeWidgetResize != null || isWidgetDropPending ||
            pendingWidgetMove != null
        ) {
            return
        }
        hasPendingDefaultHomePageSelection = false
        updatePageSelection(animateTransition = false) { current ->
            current.copy(selectedPageID = targetPageID)
        }
    }

    /**
     * Service starts (control listeners, widget host listening,
     * file observers, custom-app/journey resume) compete with the
     * first frame after onStart: binder calls and observer setup
     * on the main thread delayed it, leaving the transparent
     * window showing empty wallpaper. The retained surface draws
     * first; services start on the next animation frame. Every
     * start here is idempotent, and a stop before the frame just
     * defers to the next start.
     */
    private fun startLauncherServicesAfterFirstFrame() {
        window.decorView.postOnAnimation {
            if (!isActivityStarted || isFinishing || isDestroyed) {
                return@postOnAnimation
            }
            startLauncherServicesIfReady()
        }
    }

    private var bundledLibraryMaintenanceScheduled = false

    /**
     * P1-T2: bundled HTML library maintenance runs once per
     * activity instance (recreation re-runs the idempotent pass)
     * on a background executor after the first frame,
     * never on the cold-start config load path. The pass itself
     * never throws (per-package quarantine); anything quarantined
     * is logged and visible in Diagnostics.
     */
    private fun scheduleBundledLibraryMaintenance() {
        if (bundledLibraryMaintenanceScheduled || isSafeMode ||
            lastGoodFallbackActive
        ) return
        if (!homeConfigStore.hasSharedStorageAccess()) return
        bundledLibraryMaintenanceScheduled = true
        lifecycleExecutor.execute {
            homeConfigStore.installBundledPackages()
            val quarantined = LibraryQuarantineReport.snapshot()
            if (quarantined.isNotEmpty()) {
                dikcizLogger.warn(
                    "bundled_library_quarantine",
                    mapOf(
                        "packages" to quarantined.joinToString(",") { it.packageID },
                        "count" to quarantined.size,
                    ),
                )
            }
        }
    }

    private fun logHomeReturnFirstFrame(
        startElapsedMilliseconds: Long,
        recreated: Boolean,
        initialLoadMilliseconds: Long,
    ) {
        // Process-scoped stop record: fires on the recreate path
        // too, where the stopped instance no longer exists.
        val seeded = seededFromProcessCache
        seededFromProcessCache = false
        val stopRecord = DikcizHomeProcessCache.process.consumeStopRecord()
            ?: return
        window.decorView.postOnAnimation {
            if (isFinishing || isDestroyed) return@postOnAnimation
            dikcizLogger.info(
                EVENT_HOME_RETURN_FIRST_FRAME,
                mapOf(
                    FIELD_STOPPED_MILLISECONDS to
                        startElapsedMilliseconds -
                        stopRecord.stoppedElapsedMilliseconds,
                    FIELD_START_TO_FRAME_MILLISECONDS to
                        SystemClock.elapsedRealtime() - startElapsedMilliseconds,
                    FIELD_TRIM_COUNT_SINCE_STOP to
                        stopRecord.trimCountSinceStop,
                    FIELD_MAX_TRIM_LEVEL_SINCE_STOP to
                        stopRecord.maxTrimLevelSinceStop,
                    FIELD_SELECTED_IS_HOME to
                        (homeConfiguration?.let {
                            it.selectedPageID == it.homePageID
                        } ?: false),
                    FIELD_RECREATED to recreated,
                    FIELD_SEEDED_FROM_PROCESS_CACHE to seeded,
                    FIELD_INITIAL_LOAD_MILLISECONDS to initialLoadMilliseconds,
                ),
            )
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        DikcizHomeProcessCache.process.recordTrim(level)
        val action = dikcizTrimAction(level)
        val fields = mapOf(
            FIELD_TRIM_LEVEL to level,
            FIELD_TRIM_ACTION to action.name,
            FIELD_ACTIVITY_STARTED to isActivityStarted,
        )
        // UI_HIDDEN fires on every backgrounding; keep it at debug
        // so the info log stays a pressure signal, not a heartbeat.
        if (level <= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            dikcizLogger.debug(EVENT_TRIM_MEMORY, fields)
        } else {
            dikcizLogger.info(EVENT_TRIM_MEMORY, fields)
        }
        if (action != DikcizTrimAction.TrimRetainedNeighbors) return
        if (activeWidgetEdit != null || activeWidgetMove != null ||
            activeWidgetResize != null || isWidgetDropPending ||
            pendingWidgetMove != null
        ) {
            return
        }
        // Free retained neighbors, never the visible page: its
        // canvas, WebViews and icon bitmaps are the frame the user
        // returns to. Neighbor pages rebuild on next selection.
        val selectedPageID = homeConfiguration?.selectedPageID
        cachedPageCanvases.keys.toList()
            .filter { pageID ->
                pageID != selectedPageID &&
                    cachedPageCanvases[pageID] !== widgetContainer
            }
            .forEach { pageID ->
                cachedPageAutomationViews.remove(pageID)
                cachedPageModels.remove(pageID)
                cachedPageCanvases.remove(pageID)?.let(pageCanvasHost::removeView)
            }
        pruneSuggestionsWidgetViews()
        registerSuggestionAutomationViews()
        pruneCategoriesWidgetViews()
        registerCategoryAutomationViews()
        appIconCache.trimToHalf()
    }

    override fun onResume() {
        super.onResume()
        isActivityResumed = true
        refreshCalendarChip()
        mainHandler.post { showPendingPermissionRequest() }
    }

    override fun onPause() {
        isActivityResumed = false
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // Safe mode is per-launch intent state: republish so the
        // pipeline/policy context never carries a stale value.
        DikcizControlPlaneRuntime.publishSafeMode(isSafeMode)
        mainHandler.post { if (!isFinishing && !isDestroyed) showPendingPermissionRequest() }
        hasPendingDefaultHomePageSelection = isLauncherHomeIntent()
        dikcizLogger.info(
            EVENT_SAFE_MODE_LAUNCH_REQUESTED,
            mapOf(FIELD_SAFE_MODE to isSafeMode),
        )
        if (!homeConfigStore.hasSharedStorageAccess()) {
            showStorageAccessRequirement()
            startControlPlanesIfNeeded()
            openRequestedDeviceAccessSetup()
            openRequestedPolicyConfirmation()
            return
        }
        if (isLauncherHomeIntent()) {
            resetSurfacesForHomeReturn()
        }
        reselectHomePageSynchronously()
        reloadConfiguration(true, isLifecycleReload = true)
        // Home pressed while already home is a return
        // boundary: pending order applies synchronously here,
        // before the owner aims at anything.
        markHomeVisible()
        applyPendingDockRefreshAtReturn()
        refreshDock()
        if (isActivityStarted) {
            startLauncherServicesAfterFirstFrame()
        }
        openRequestedDeviceAccessSetup()
        openRequestedPolicyConfirmation()
        openRequestedShortcutSurface()
    }

    private fun openRequestedShortcutSurface() {
        val surface = intent.getStringExtra(
            DikcizShortcutActivity.EXTRA_HOME_SURFACE,
        ) ?: return
        intent.removeExtra(DikcizShortcutActivity.EXTRA_HOME_SURFACE)
        mainHandler.post {
            if (isFinishing || isDestroyed) return@post
            when (surface) {
                "drawer" -> openAppDrawer("ownShortcut")
                // B6: bridges/shareInbox extras are
                // unauthenticated (exported activity) and never
                // auto-open the security dialog; the owner opens
                // Bridges from Settings.
                else -> Unit
            }
        }
    }

    private fun openRequestedPolicyConfirmation() {
        val confirmationId =
            intent.getStringExtra(DikcizPolicy.EXTRA_CONFIRMATION_ID) ?: return
        val token = intent.getStringExtra(DikcizInternalHandoff.EXTRA_TOKEN)
        intent.removeExtra(DikcizPolicy.EXTRA_CONFIRMATION_ID)
        intent.removeExtra(DikcizInternalHandoff.EXTRA_TOKEN)
        // B6: only the notification's one-time handoff token
        // auto-opens the policy dialog; a forged extra from any
        // app opens nothing.
        if (!DikcizInternalHandoff.consume(
                this, "policy:$confirmationId", token,
            )
        ) {
            return
        }
        mainHandler.post {
            if (!isFinishing && !isDestroyed) {
                showPolicySettings(focusConfirmationId = confirmationId)
            }
        }
    }

    /**
     * Owner policy surface (T5): state, degraded warning, pending
     * confirmations with approve/deny, and the phone-only emergency
     * disable toggle. Rule authoring itself is via frecency_policy_*
     * owner tools; this dialog is the recovery/confirmation path
     * and works in safe mode.
     */
    /**
     * Policy dialog button: arms only on a qualifying real owner
     * touch (same mechanism as agent cards), so semantic tap,
     * accessibility clicks, keyboard activation and injected
     * gestures cannot approve a confirmation or toggle emergency
     * disable.
     */
    internal fun bridgesUpdateFromUi(patch: JSONObject): JSONObject? =
        runCatching {
            DikcizBridgeCommands.execute(
                applicationContext,
                DikcizBridges.TYPE_UPDATE,
                JSONObject().put("patch", patch),
                DikcizActor.ownerUi("bridges"),
            )
        }.onFailure { exception ->
            Toast.makeText(
                this,
                DikcizUserErrors.message(exception, "Bridges update failed"),
                Toast.LENGTH_LONG,
            ).show()
        }.getOrNull()

    /**
     * Live facts for the bridge UX model: bridge state plus
     * Android installation/permission checks. Installation is
     * "visible to Frecency" (package-visibility rules apply),
     * stated as such in the checklist wording.
     */
    internal fun bridgeUxInput(
        state: JSONObject,
        shareInboxCount: Int,
    ): DikcizBridgeUx.Input {
        fun installed(packageName: String): Boolean =
            DikcizBridgeCommands.packageInfo(
                applicationContext, packageName,
            ) != null
        fun granted(permission: String): Boolean =
            checkSelfPermission(permission) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        fun strings(array: JSONArray?): List<String> =
            if (array == null) {
                emptyList()
            } else {
                (0 until array.length()).map { array.optString(it) }
                    .filter { it.isNotEmpty() }
            }
        val termux = state.optJSONObject("termux") ?: JSONObject()
        val tasker = state.optJSONObject("tasker") ?: JSONObject()
        val muse = state.optJSONObject("muse") ?: JSONObject()
        val share = state.optJSONObject("share") ?: JSONObject()
        val destinations = share.optJSONArray("destinations")
        val destinationLabels = if (destinations == null) {
            emptyList()
        } else {
            (0 until destinations.length()).mapNotNull { index ->
                destinations.optJSONObject(index)
                    ?.optString("label")?.takeIf { it.isNotEmpty() }
            }
        }
        val termuxApi =
            DikcizBridgeCommands.termuxApiInfo(applicationContext)
        return DikcizBridgeUx.Input(
            corrupt = state.optBoolean("corrupt"),
            termuxEnabled = termux.optBoolean("enabled"),
            termuxInstalled = installed(DikcizBridges.TERMUX_PACKAGE),
            termuxPermissionGranted =
                granted(DikcizBridges.TERMUX_PERMISSION),
            termuxRunCommandApiAvailable =
                termuxApi.runCommandApiAvailable,
            termuxVariant = termuxApi.variant,
            termuxApiDetail = termuxApi.detail,
            termuxRoots = strings(termux.optJSONArray("allowedRoots")),
            taskerEnabled = tasker.optBoolean("enabled"),
            taskerInstalled =
                DikcizBridgeCommands.installedTaskerPackage(
                    applicationContext,
                ) != null,
            taskerPermissionGranted =
                granted(DikcizBridges.TASKER_PERMISSION),
            taskerLegacyAllowedTasks =
                strings(tasker.optJSONArray("legacyAllowedTasks")),
            taskerLegacyInboundEnabled =
                tasker.optBoolean("legacyInboundEnabled"),
            taskerLastRun = tasker.optJSONObject("lastRun")
                ?.let { last ->
                    "\"" + last.optString("taskName") +
                        "\" " + last.optString("outcome")
                } ?: "",
            taskerProxyConfigured = tasker
                .optJSONObject("proxy")
                ?.optBoolean("configured") ?: false,
            taskerProxyState = tasker.optJSONObject("proxy")
                ?.optString("lastProbeState")
                ?.ifEmpty { "unprobed" } ?: "not_configured",
            taskerWriteEnabled =
                tasker.optBoolean("writeEnabled"),
            taskerWritePrefix =
                tasker.optString("writePrefix")
                    .ifEmpty {
                        DikcizBridges
                            .DEFAULT_TASKER_WRITE_PREFIX
                    },
            museEnabled = muse.optBoolean("enabled"),
            museInstalled = installed(DikcizBridges.MUSE_PACKAGE),
            museLaunchable = packageManager
                .getLaunchIntentForPackage(
                    DikcizBridges.MUSE_PACKAGE,
                ) != null,
            museShareHandler = DikcizBridgeCommands.museHandlers(
                applicationContext, Intent.ACTION_SEND,
            ).isNotEmpty(),
            shareEnabled = share.optBoolean("enabled"),
            shareDestinationLabels = destinationLabels,
            shareInboxCount = shareInboxCount,
        )
    }

    /**
     * Run one bridge Test button. Blocked tests explain
     * themselves in place; runnable tests go through the same
     * bridge commands (owner-UI actor, bridge gate enforced)
     * and report a plain result by re-rendering the dialog.
     * Termux echo waits for its result off the main thread.
     */
    internal fun runTaskerTestTask(taskName: String) {
        val result = runCatching {
            DikcizBridgeCommands.execute(
                applicationContext,
                DikcizBridges.TYPE_TASKER_RUN,
                JSONObject().put("taskName", taskName),
                DikcizActor.ownerUi("bridges"),
            )
        }
        showBridgesSettings(
            settingsBack = SettingsBack.Keep,
            testResult = DikcizBridgeUx.testResultText(
                DikcizBridgeUx.TestAction.TaskerRun,
                result.getOrNull(),
                result.exceptionOrNull()?.let {
                    DikcizUserErrors.message(
                        it, "Tasker test failed",
                    )
                },
            ),
        )
    }

    // ---- Tasker proxy setup + write gate (phone-only) ----------
    // Pairing/rotation/forget are owner-UI acts only; no MCP tool
    // can pair, rotate, reveal or forget the proxy token.

    internal fun exportTaskerProxyProject() {
        val result = runCatching {
            val bytes = assets.open(DikcizTaskerProxy.ASSET_PATH)
                .use { it.readBytes() }
            val target = java.io.File(
                "/storage/emulated/0/Download/TaskerMCP.prj.xml",
            )
            target.parentFile?.mkdirs()
            target.writeBytes(bytes)
            "Wrote ${bytes.size} bytes to ${target.path}. " +
                "Import it in Tasker (replace any existing " +
                "TaskerMCP project or other 1821 listener; do " +
                "not duplicate), enable the TaskerMCP HTTP " +
                "profile, run TaskerMCP.Setup, then pair the " +
                "token it shows. Frecency does not auto-import " +
                "into Tasker."
        }
        showBridgesSettings(
            settingsBack = SettingsBack.Keep,
            testResult = result.getOrElse {
                "Project export failed: " +
                    DikcizUserErrors.message(
                        it, "could not write Downloads",
                    ) +
                    " (all-files access may be required)."
            },
        )
    }

    internal fun testTaskerProxy() {
        taskerProxyAsync("Testing proxy...") {
            val probe = DikcizTaskerProxy.probe(force = true)
            if (probe.state != "up") {
                "Proxy ${probe.state}: ${probe.detail}"
            } else {
                val list = DikcizBridgeCommands.execute(
                    applicationContext,
                    DikcizBridges.TYPE_TASKER_LIST,
                    JSONObject(),
                    DikcizActor.ownerUi("bridges"),
                )
                val counts = list.optJSONObject("counts")
                "Proxy up, project " +
                    (probe.projectVersion ?: "unknown") +
                    ". Listed " +
                    (counts?.optInt("tasks") ?: 0) + " tasks, " +
                    (counts?.optInt("profiles") ?: 0) +
                    " profiles, " +
                    (counts?.optInt("projects") ?: 0) +
                    " projects. Shared backup file: " +
                    list.optString("sharedBackupFile") + "."
            }
        }
    }

    internal fun rotateTaskerProxyToken() {
        taskerProxyAsync("Rotating proxy token...") {
            DikcizTaskerProxy.rotate()
        }
    }

    internal fun forgetTaskerProxyToken() {
        showBridgesSettings(
            settingsBack = SettingsBack.Keep,
            testResult = DikcizTaskerProxy.forget(),
        )
    }

    internal fun taskerProxyAsync(
        running: String,
        work: () -> String,
    ) {
        DikcizTaskerProxy.attach(applicationContext)
        showBridgesSettings(
            settingsBack = SettingsBack.Keep,
            testResult = running,
        )
        Thread {
            val text = runCatching { work() }.getOrElse {
                DikcizUserErrors.message(
                    it, "Tasker proxy action failed",
                )
            }
            mainHandler.post {
                if (!isFinishing && !isDestroyed) {
                    showBridgesSettings(
                        settingsBack = SettingsBack.Keep,
                        testResult = text,
                    )
                }
            }
        }.apply {
            name = "frecency-tasker-proxy"
            isDaemon = true
        }.start()
    }

    /**
     * Ask Android for a bridge permission (Termux RUN_COMMAND /
     * Tasker run-tasks). These permissions belong to the other
     * app and Android may not list them anywhere in Settings;
     * the runtime prompt is the grant route, and the dialog
     * text states plainly when Frecency cannot grant it.
     */
    internal fun requestBridgePermission(
        permission: String,
        requestCode: Int,
    ) {
        // Never request a permission the installed Termux
        // build does not define (Google Play build): Android
        // shows no dialog and there is no toggle to find.
        if (permission == DikcizBridges.TERMUX_PERMISSION) {
            val api = DikcizBridgeCommands
                .termuxApiInfo(applicationContext)
            if (!api.runCommandApiAvailable) {
                Toast.makeText(
                    this, api.detail, Toast.LENGTH_LONG,
                ).show()
                showBridgesSettings(
                    settingsBack = SettingsBack.Keep,
                )
                return
            }
        }
        if (checkSelfPermission(permission) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            showBridgesSettings(settingsBack = SettingsBack.Keep)
            return
        }
        // Android silently swallows requestPermissions after a
        // permanent denial: no dialog, immediate denied result.
        // That was the Termux RUN_COMMAND dead end (2026-12-19):
        // tapping Grant appeared to do nothing. Detect it and
        // deep-link to app settings with the reason stated.
        if (DikcizPermissionUx.grantState(this, permission) ==
            DikcizPermissionUx.GrantState.PermanentlyDenied
        ) {
            activeDialog?.dismiss()
            Toast.makeText(
                this,
                "Android won't show the $permission prompt " +
                    "again (permanently denied). Allow it for " +
                    "Frecency under Permissions / Additional " +
                    "permissions.",
                Toast.LENGTH_LONG,
            ).show()
            openAutomationAppSettings()
            return
        }
        DikcizPermissionUx.markRequested(this, permission)
        activeDialog?.dismiss()
        requestPermissions(arrayOf(permission), requestCode)
    }

    internal fun privilegedUpdateFromUi(patch: JSONObject): JSONObject? =
        runCatching {
            DikcizPrivilegedCommands.execute(
                applicationContext,
                DikcizPrivileged.TYPE_UPDATE,
                JSONObject().put("patch", patch),
                DikcizActor.ownerUi("privileged"),
            )
        }.onFailure { exception ->
            Toast.makeText(
                this,
                DikcizUserErrors.message(exception, "Gate update failed"),
                Toast.LENGTH_LONG,
            ).show()
        }.getOrNull()

    /** App label for a package, falling back to the package. */
    internal fun appLabelForPackage(packageName: String): String =
        runCatching {
            packageManager.getApplicationLabel(
                packageManager.getApplicationInfo(packageName, 0),
            ).toString()
        }.getOrDefault(packageName)

    /**
     * Notification-policy app picker (0.56.0): searchable app
     * list with icons and each app's current plain-language
     * setting. Configured apps sort first; configured packages
     * that are not launchable (or uninstalled) are included so
     * their settings stay editable. No package typing, no raw
     * JSON. Selecting an app opens its editor; closing the
     * editor returns here with fresh summaries.
     */
    internal fun dataSurfaceUpdateFromUi(
        patch: JSONObject,
        expectedRevision: String? = null,
    ): JSONObject? =
        runCatching {
            DikcizDataSurfaceCommands.execute(
                applicationContext,
                DikcizDataSurface.TYPE_UPDATE,
                JSONObject().put("patch", patch).apply {
                    // CAS against the state this dialog rendered:
                    // a change since then conflicts instead of
                    // being clobbered by a stale full-list patch.
                    expectedRevision?.takeIf { it.isNotEmpty() }
                        ?.let { put("expectedRevision", it) }
                },
                DikcizActor.ownerUi("dataSurface"),
            )
        }.onFailure { exception ->
            Toast.makeText(
                this,
                DikcizUserErrors.message(exception, "Data surface update failed"),
                Toast.LENGTH_LONG,
            ).show()
        }.getOrNull()

    /**
     * On-widget next-step acts (0.56.0): calendar/contacts
     * blocks enrol and/or request the Android permission in
     * place; a permanently denied permission deep-links to
     * Frecency's Android app settings (a runtime request
     * would silently no-op). Other blocks open their settings
     * surface. The card itself is real-touch armed, and
     * enrolment still goes through the phone-only owner-UI
     * dataSurfaceUpdate path.
     */
    private fun handleWidgetNextStep(
        step: DikcizDataConsentPrompt.NextStep,
        action: DikcizDataConsentPrompt.NextStepAction,
    ) {
        val domain = DikcizPermissionUx.forKind(step.kind)
        when (action) {
            DikcizDataConsentPrompt.NextStepAction.GrantPermission ->
                domain?.let(::requestDomainPermission)
            DikcizDataConsentPrompt.NextStepAction.TurnOnDomain ->
                domain?.let { turnOnDomainReading(it) }
            DikcizDataConsentPrompt.NextStepAction.OpenAppSettings -> {
                if (domain != null) {
                    // Enrol first if needed, so allowing the
                    // permission in Android settings is the
                    // only remaining step on return.
                    if (step.reason == "enrolment_required") {
                        enrolDomainReading(domain)
                    }
                    Toast.makeText(
                        this,
                        DikcizPermissionUx.statusLine(
                            domain,
                            enrolled = true,
                            state = DikcizPermissionUx.GrantState
                                .PermanentlyDenied,
                        ),
                        Toast.LENGTH_LONG,
                    ).show()
                }
                openAutomationAppSettings()
            }
            DikcizDataConsentPrompt.NextStepAction.OpenDataSurface ->
                showDataSurfaceSettings()
            DikcizDataConsentPrompt.NextStepAction.OpenPrivileged ->
                showPrivilegedSettings()
        }
    }

    /** Enrol read for one domain, preserving write enrolment. */
    internal fun enrolDomainReading(
        domain: DikcizPermissionUx.Domain,
    ): Boolean {
        val state = runCatching {
            DikcizDataSurfaceCommands.execute(
                applicationContext,
                DikcizDataSurface.TYPE_GET,
                JSONObject(),
                DikcizActor.ownerUi("dataSurface"),
            )
        }.getOrNull()
        val enrolments = state?.optJSONArray("enrolments")
        var writeEnrolled = false
        if (enrolments != null) {
            for (index in 0 until enrolments.length()) {
                val row = enrolments.optJSONObject(index) ?: continue
                if (row.optString("domain") == domain.domain) {
                    writeEnrolled = row.optBoolean("writeEnrolled")
                }
            }
        }
        val entry = JSONObject()
            .put("domain", domain.domain)
            .put("read", true)
            .put("write", writeEnrolled)
        return dataSurfaceUpdateFromUi(
            JSONObject().put("enrolments", JSONArray().put(entry)),
            state?.optString("revision")?.takeIf { it.isNotEmpty() },
        ) != null
    }

    /**
     * Show the Android runtime prompt for one domain, or
     * deep-link app settings when Android has permanently
     * denied it. Records that a prompt was requested, which
     * is what later separates permanent denial from
     * never-asked.
     */
    internal fun requestDomainPermission(
        domain: DikcizPermissionUx.Domain,
    ) {
        when (DikcizPermissionUx.grantState(this, domain)) {
            DikcizPermissionUx.GrantState.Granted -> {
                // Already granted (e.g. enrolment was the only
                // missing step): reload blocked widgets so
                // they re-read the projection now, before the
                // configuration reload retains/recreates them.
                reloadWidgetsForGrantedDomain(domain)
                reloadConfiguration(false)
                homeConfiguration?.let(this@DikcizHomeActivity::syncAutomationService)
            }
            DikcizPermissionUx.GrantState.PermanentlyDenied -> {
                Toast.makeText(
                    this,
                    DikcizPermissionUx.statusLine(
                        domain,
                        enrolled = true,
                        state = DikcizPermissionUx.GrantState
                            .PermanentlyDenied,
                    ),
                    Toast.LENGTH_LONG,
                ).show()
                openAutomationAppSettings()
            }
            DikcizPermissionUx.GrantState.Askable -> {
                // Close any settings dialog first: it would
                // otherwise reappear with pre-grant state.
                activeDialog?.dismiss()
                DikcizPermissionUx.markRequested(
                    this, domain.permission,
                )
                requestPermissions(
                    arrayOf(domain.permission),
                    if (domain.domain == "calendar") {
                        AUTOMATION_CALENDAR_PERMISSION_REQUEST_CODE
                    } else {
                        AUTOMATION_CONTACTS_PERMISSION_REQUEST_CODE
                    },
                )
            }
        }
    }

    /**
     * Reload every placed widget blocked on [domain] now that
     * its Android permission is granted. The grant alone does
     * not re-run a widget's projection read, and the focus-
     * return card rebuild left the stale unavailable result
     * in place; each view decides via its pending next step.
     */
    private fun reloadWidgetsForGrantedDomain(
        domain: DikcizPermissionUx.Domain,
    ) {
        if (!::widgetContainer.isInitialized) return
        widgetContainer.collectHtmlWidgetViews()
            .forEach { widgetView ->
                widgetView.reloadIfDataAccessGranted(domain.kind)
            }
    }

    /** One tap: enrol read + grant the Android permission. */
    internal fun turnOnDomainReading(
        domain: DikcizPermissionUx.Domain,
    ) {
        if (enrolDomainReading(domain)) {
            requestDomainPermission(domain)
        }
    }

    private fun openRequestedDeviceAccessSetup() {
        if (!intent.getBooleanExtra(DikcizDeviceAccessActivity.EXTRA_OPEN_SETUP, false)) return
        val token = intent.getStringExtra(DikcizInternalHandoff.EXTRA_TOKEN)
        intent.removeExtra(DikcizDeviceAccessActivity.EXTRA_OPEN_SETUP)
        intent.removeExtra(DikcizInternalHandoff.EXTRA_TOKEN)
        if (!DikcizInternalHandoff.consume(this, "deviceAccess", token)) {
            return
        }
        mainHandler.post {
            if (!isFinishing && !isDestroyed) showFullDeviceAccessSetup()
        }
    }

    override fun onStop() {
        isActivityStarted = false
        DikcizRuntimeState.publishHomeVisibility(
            visible = false,
            visibleSinceMilliseconds = homeVisibleSinceMilliseconds,
            lastTouchMilliseconds = homeLastTouchMilliseconds,
        )
        mainHandler.removeCallbacks(pendingOrderIdleRunnable)
        DikcizHomeProcessCache.process
            .recordStopped(SystemClock.elapsedRealtime())
        // Order stability: compute and apply the fresh order
        // off-screen (the just-launched app is already in the
        // usage/launch records), so the next return's first
        // frame carries it instead of swapping ~1s after
        // return. The Frequent pool adopts off-screen too.
        // A refresh still in flight at return simply becomes
        // pending; the displayed order never moves mid-aim.
        if (!isFinishing && !isDestroyed && homeConfiguration != null) {
            // Frequent-pool adoption chains off the dock
            // adoption (applyDockRefreshResult) so its dock
            // flags read the just-published row.
            refreshDock()
        }
        mainHandler.removeCallbacks(cacheNeighborPageRunnable)
        appWidgetHost.stopListening()
        DikcizAutomationEventBus.setConfigurationChangeListener(applicationContext, null)
        DikcizAutomationEventBus.setEventListener(applicationContext, null)
        stopConfigurationObserver()
        dikcizLogger.info(EVENT_ACTIVITY_STOPPED)
        super.onStop()
    }

    override fun onDestroy() {
        // T3-1: the runtime decides from the stop-rule table
        // whether the listeners/tsnet/keepalive keep running past
        // this activity. A replacement delegate may already be
        // attached (recreation), in which case this dying instance
        // must not clear or stop anything it now owns.
        val wasCurrentDelegate = DikcizControlPlaneRuntime
            .isCurrentDelegate(automationInstanceID)
        // Identity guards (B4): a dying instance during Activity
        // recreation must not clear callbacks the recreated
        // instance already registered. The callbacks themselves
        // are runtime-owned; the runtime re-registers them on a
        // keep-running destroy and on the next attach after a
        // stop-decision destroy.
        if (lifecycleHealCallback != null &&
            DikcizLifecycle.healCallback === lifecycleHealCallback
        ) {
            DikcizLifecycle.healCallback = null
        }
        lifecycleHealCallback = null
        if (authRestartCallback != null &&
            DikcizRemoteAccessAuth.restartCallback ===
            authRestartCallback
        ) {
            DikcizRemoteAccessAuth.restartCallback = null
        }
        authRestartCallback = null
        if (wasCurrentDelegate) {
            controlConfigurationPollScheduled = false
        }
        runCatching {
            getSystemService(
                android.content.pm.LauncherApps::class.java,
            )?.unregisterCallback(
                launcherAppsPackageCallback,
            )
        }
        unregisterReceiver(appGroupPackageReceiver)
        runCatching { unregisterReceiver(unlockReceiver) }
        DikcizAgentCards.removeListener(agentCardListener)
        DikcizDeviceAccessActivity.detachHost(automationInstanceID)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            systemBackCallback?.let(onBackInvokedDispatcher::unregisterOnBackInvokedCallback)
            systemBackCallback = null
        }
        mainHandler.removeCallbacks(pollControlConfigurationRunnable)
        mainHandler.removeCallbacks(restartControlPlanesRunnable)
        // configurationPollExecutor is the runtime's process
        // poll executor: a queued drop must finish its atomic
        // write after activity destruction, and the detached
        // watchdog keeps using it.
        lifecycleExecutor.shutdown()
        dockExecutor.shutdown()
        catalogueExecutor.shutdown()
        mainHandler.removeCallbacks(hidePageIndicatorsRunnable)
        // The start retry is runtime-owned: onUiDestroyed below
        // consumes/cancels it and re-drives the detached start
        // when keepalive still owes headless listeners. Removing
        // it here without clearing the shared flag stranded the
        // headless start.
        mainHandler.removeCallbacks(agentCardTimerRunnable)
        if (wasCurrentDelegate) {
            DikcizAccessibilityAutomation.publishAgentCardBounds(null)
        }
        if (wasCurrentDelegate) {
            DikcizAutomationEventBus.setHtmlDomPatchListener(
                applicationContext, null,
            )
        }
        val decision = DikcizControlPlaneRuntime.onUiDestroyed(
            automationInstanceID,
            recreating = isChangingConfigurations ||
                isRemoteRestartScheduled,
        )
        if (!decision.keepRunning) {
            // Identity-guarded tsnet stop (B4) before the loopback
            // planes stop: a recreated instance may already own
            // the node, and this dying instance must not kill it.
            // The runtime stop that follows is unguarded and
            // final (no TLS-up/HTTP-dead split-brain).
            DikcizTsnetNode.stopAsync(ownerToken = automationInstanceID)
            DikcizControlPlaneRuntime.applyStopDecision(decision)
            // Clear the remote-demand provider only if this
            // instance still owns it, then re-resolve so a
            // destroyed control plane stops arming the
            // transitions tier.
            if (remoteDemandProvider != null &&
                DikcizAccessibilityDemandCoordinator
                    .remoteDemandProvider === remoteDemandProvider
            ) {
                DikcizAccessibilityDemandCoordinator
                    .remoteDemandProvider = null
                DikcizAccessibilityDemandCoordinator.syncAsync(
                    applicationContext,
                )
            }
        }
        remoteDemandProvider = null
        if (wasCurrentDelegate) {
            DikcizAccessibilityAutomation.publishDockBounds(null)
            DikcizAccessibilityAutomation
                .publishSuggestionBounds(emptyList())
        }
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == LEGACY_STORAGE_PERMISSION_REQUEST_CODE) {
            reloadConfiguration(true)
            startLauncherServicesIfReady()
            return
        }
        if (requestCode in AUTOMATION_PERMISSION_REQUEST_CODES) {
            // Plain outcome for calendar/contacts: granted, or
            // denied with the permanent-denial state named
            // (the widget card / Data surface then offers the
            // Android-settings deep link instead of a prompt
            // Android would swallow).
            val domain = when (requestCode) {
                AUTOMATION_CALENDAR_PERMISSION_REQUEST_CODE ->
                    DikcizPermissionUx.CALENDAR
                AUTOMATION_CONTACTS_PERMISSION_REQUEST_CODE ->
                    DikcizPermissionUx.CONTACTS
                else -> null
            }
            if (domain != null) {
                val state = DikcizPermissionUx.grantState(this, domain)
                Toast.makeText(
                    this,
                    when (state) {
                        DikcizPermissionUx.GrantState.Granted ->
                            "${domain.plainName.replaceFirstChar {
                                it.uppercaseChar()
                            }} permission granted."
                        DikcizPermissionUx.GrantState
                            .PermanentlyDenied ->
                            DikcizPermissionUx.statusLine(
                                domain, enrolled = true, state = state,
                            )
                        DikcizPermissionUx.GrantState.Askable ->
                            "${domain.plainName.replaceFirstChar {
                                it.uppercaseChar()
                            }} permission not granted. " +
                                "You can grant it from the " +
                                "widget or Data surface settings."
                    },
                    Toast.LENGTH_LONG,
                ).show()
                if (state ==
                    DikcizPermissionUx.GrantState.Granted
                ) {
                    // Re-read the projection in blocked
                    // widgets now; the configuration reload
                    // below does not re-run their reads.
                    reloadWidgetsForGrantedDomain(domain)
                }
            }
            if (requestCode == BRIDGE_TERMUX_PERMISSION_REQUEST_CODE ||
                requestCode == BRIDGE_TASKER_PERMISSION_REQUEST_CODE
            ) {
                val permission = permissions.firstOrNull()
                val grantedNow = permission != null &&
                    checkSelfPermission(permission) ==
                    android.content.pm.PackageManager
                        .PERMISSION_GRANTED
                val termuxApi = if (
                    permission == DikcizBridges.TERMUX_PERMISSION
                ) {
                    DikcizBridgeCommands.termuxApiInfo(
                        applicationContext,
                    )
                } else {
                    null
                }
                val termuxApiAbsent =
                    termuxApi != null &&
                        !termuxApi.runCommandApiAvailable
                Toast.makeText(
                    this,
                    when {
                        grantedNow ->
                            "Permission granted. Run the " +
                                "bridge test to verify."
                        termuxApiAbsent -> termuxApi!!.detail
                        permission != null &&
                            DikcizPermissionUx.grantState(
                                this, permission,
                            ) == DikcizPermissionUx.GrantState
                                .PermanentlyDenied ->
                            "Permission permanently denied. " +
                                "Android won't prompt again; " +
                                "allow it in Android settings " +
                                "for Frecency."
                        else -> "Permission not granted."
                    },
                    Toast.LENGTH_LONG,
                ).show()
                showBridgesSettings(settingsBack = SettingsBack.Keep)
            }
            reloadConfiguration(false)
            homeConfiguration?.let(this@DikcizHomeActivity::syncAutomationService)
        }
        if (requestCode == TASKER_PERMISSION_REQUEST_CODE) {
            // Tasker chrome-tile grant prompt: refresh the tile
            // state in place; no dialog hijack.
            val grantedNow = checkSelfPermission(
                DikcizBridges.TASKER_PERMISSION,
            ) == android.content.pm.PackageManager
                .PERMISSION_GRANTED
            Toast.makeText(
                this,
                if (grantedNow) {
                    "Tasker run-tasks permission granted"
                } else {
                    "Tasker run-tasks permission not granted; " +
                        "grant it in Bridges settings"
                },
                Toast.LENGTH_LONG,
            ).show()
            renderedChromeShortcuts = null
            configureLauncherControl()
        }
        if (requestCode == FULL_DEVICE_ACCESS_PERMISSION_REQUEST_CODE) {
            reloadConfiguration(false)
            homeConfiguration?.let(this@DikcizHomeActivity::syncAutomationService)
        }
    }

    @Deprecated("Android platform callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            APP_WIDGET_BIND_REQUEST_CODE -> handleAppWidgetBindResult(resultCode)
            APP_WIDGET_CONFIGURATION_REQUEST_CODE -> handleAppWidgetConfigurationResult(resultCode)
            APP_WIDGET_RECONFIGURATION_REQUEST_CODE -> handleAppWidgetReconfigurationResult(resultCode)
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        // Order stability: any owner touch restarts the idle
        // clock, so a held order can never apply mid-aim.
        if (event.actionMasked == MotionEvent.ACTION_DOWN ||
            event.actionMasked == MotionEvent.ACTION_UP ||
            event.actionMasked == MotionEvent.ACTION_CANCEL
        ) {
            homeLastTouchMilliseconds = SystemClock.elapsedRealtime()
            DikcizRuntimeState.homeLastTouchMilliseconds =
                homeLastTouchMilliseconds
        }
        if (dismissExpandedCategoryOnOutsideTouch(event)) {
            return true
        }
        if (routeArmedWidgetMoveTouch(event)) {
            return true
        }
        if (homeGestureDetector.onTouchEvent(event)) {
            cancelPendingTouchDelivery(event)
            return true
        }
        if (routeWidgetResizeTouch(event)) {
            return true
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN && finishWidgetResizeWhenTouchedOutside(event)) {
            return true
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            dismissWidgetEditWhenTouchedOutside(event)
        }
        if (routeWidgetMoveTouch(event)) {
            return true
        }
        return super.dispatchTouchEvent(event)
    }

    // Android 12 and earlier still dispatch Back through this override.
    @SuppressLint("GestureBackNavigation")
    @Deprecated("Android 13 and newer use the system Back callback.")
    override fun onBackPressed() {
        if (handleLauncherBack()) {
            return
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    private fun handleLauncherBack(): Boolean {
        if (appDrawer.isOpen) {
            closeAppDrawer()
            return true
        }
        // Back gesture/button closes an expanded category
        // popup before doing anything else.
        if (categoriesWidgetViews.values.any { it.isExpanded && it.isShown }) {
            categoriesWidgetViews.values.forEach {
                if (it.isShown) it.collapseExpanded()
            }
            refreshSystemBackCallback()
            return true
        }
        // Root Back is a no-op, like a stock launcher: letting
        // it fall through finished the Home activity, so the
        // next launch recreated it with an empty dock row
        // until the usage scan landed (0.91.0).
        return true
    }

    private var expandedCategoryDismissTouch = false

    /**
     * Tap outside the categories widget while a group popup
     * is open dismisses it (regular-group behaviour) and
     * consumes that touch sequence; taps inside the widget
     * hit the popup scrim/panel themselves.
     */
    private fun dismissExpandedCategoryOnOutsideTouch(
        event: MotionEvent,
    ): Boolean {
        if (expandedCategoryDismissTouch) {
            if (event.actionMasked == MotionEvent.ACTION_UP ||
                event.actionMasked == MotionEvent.ACTION_CANCEL
            ) {
                expandedCategoryDismissTouch = false
            }
            return true
        }
        if (event.actionMasked != MotionEvent.ACTION_DOWN) {
            return false
        }
        val expanded = categoriesWidgetViews.values
            .filter { it.isExpanded && it.isShown }
        if (expanded.isEmpty()) return false
        val location = IntArray(2)
        val inside = expanded.any { view ->
            view.getLocationOnScreen(location)
            event.rawX >= location[0] &&
                event.rawX <= location[0] + view.width &&
                event.rawY >= location[1] &&
                event.rawY <= location[1] + view.height
        }
        if (inside) return false
        expanded.forEach { it.collapseExpanded() }
        refreshSystemBackCallback()
        expandedCategoryDismissTouch = true
        return true
    }

    private fun refreshSystemBackCallback() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return
        }
        systemBackCallback?.let(onBackInvokedDispatcher::unregisterOnBackInvokedCallback)
        systemBackCallback = null
        // Always registered (0.91.0): root Back must be
        // consumed or Android finishes the Home activity and
        // the dock row vanishes on the next launch. Overlay
        // priority only while the drawer/category popup is
        // open, so Back closes the drawer (and its keyboard,
        // via closeAppDrawer) in one press instead of the IME
        // consuming the first press; at root, default priority
        // leaves IME/dialog Back behaviour untouched.
        val overlay = appDrawer.isOpen ||
            categoriesWidgetViews.values.any {
                it.isExpanded && it.isShown
            }
        val callback = OnBackInvokedCallback { handleLauncherBack() }
        systemBackCallback = callback
        onBackInvokedDispatcher.registerOnBackInvokedCallback(
            if (overlay) {
                OnBackInvokedDispatcher.PRIORITY_OVERLAY
            } else {
                OnBackInvokedDispatcher.PRIORITY_DEFAULT
            },
            callback,
        )
    }

    private fun bindViews() {
        bottomChromeRow = findViewById(R.id.dikciz_bottom_chrome_row)
        dockView = findViewById(R.id.dikciz_dock)
        // Keep the accessibility layer's dock bounds current for
        // screenshot masking and dock long-press gesture gating.
        dockView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            publishDockBounds()
        }
        horizontalPageIndicator = findViewById(R.id.dikciz_horizontal_page_indicator)
        launcherContent = findViewById(R.id.dikciz_launcher_content)
        launcherWallpaper = findViewById(R.id.dikciz_launcher_wallpaper)
        pageArea = findViewById(R.id.dikciz_page_area)
        pageAreaRow = findViewById(R.id.dikciz_page_area_row)
        pageCanvasHost = findViewById(R.id.dikciz_page_canvas_host)
        pageScrollView = findViewById(R.id.dikciz_page_scroll)
        safeModeControls = findViewById(R.id.dikciz_safe_mode_controls)
        agentCardsContainer = findViewById(R.id.dikciz_agent_cards)
        agentCardsContainer.accessibilityLiveRegion =
            View.ACCESSIBILITY_LIVE_REGION_POLITE
        // Keep the accessibility layer's card bounds current for
        // screenshot masking and card gesture gating, like the
        // dock: the listener fires during the layout pass, before
        // the frame it describes draws, so published bounds are
        // never a render behind the visible cards.
        agentCardsContainer.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            publishAgentCardBounds()
        }
        DikcizAgentCards.addListener(agentCardListener)
        safeModeExitButton = findViewById(R.id.dikciz_safe_mode_exit)
        safeModeResetButton = findViewById(R.id.dikciz_safe_mode_reset)
        widgetContainer = findViewById(R.id.dikciz_widget_container)
        verticalPageIndicator = findViewById(R.id.dikciz_vertical_page_indicator)
        appDrawer = findViewById(R.id.dikciz_app_drawer)
        launcherControl = findViewById(R.id.dikciz_launcher_control)
        appDrawer.iconProvider = { application, sizePixels ->
            AppShortcutFetcher.badgedIcon(
                this,
                application.targetKey(),
                appIconCache.icon(application.component, sizePixels),
            )
        }
        appDrawer.suggestionStrip.addOnLayoutChangeListener {
                _, _, _, _, _, _, _, _, _ ->
            publishSuggestionBounds()
        }
        bindAppDrawer()
        pageScrollView.setOnTouchListener { view, event ->
            if (isSafeMode) {
                return@setOnTouchListener true
            }
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                view.performClick()
            }
            false
        }
    }

    internal fun configurePageIndicators(
        configuration: HomeConfiguration,
        selectedPage: HomePage,
    ) {
        val mode = configuration.chrome.pageIndicatorMode
        configurePageIndicator(
            indicator = horizontalPageIndicator,
            axis = PageNavigationAxis.Horizontal,
            mode = mode,
            pageTitles = configuration.pagesByColumn().map { pages -> pages.first().title },
            selectedIndex = configuration.columnIndex(selectedPage),
            semanticID = SEMANTIC_ID_HORIZONTAL_PAGE_INDICATOR,
        ) { columnIndex ->
            configuration.pagesByColumn().getOrNull(columnIndex)
                ?.minByOrNull { page -> abs(page.position.row - selectedPage.position.row) }
                ?.let { page -> selectPage(page.id) }
        }
        configurePageIndicator(
            indicator = verticalPageIndicator,
            axis = PageNavigationAxis.Vertical,
            mode = mode,
            pageTitles = configuration.pagesInColumn(selectedPage.position.column).map(HomePage::title),
            selectedIndex = configuration.rowIndex(selectedPage),
            semanticID = SEMANTIC_ID_VERTICAL_PAGE_INDICATOR,
        ) { rowIndex ->
            configuration.pagesInColumn(selectedPage.position.column).getOrNull(rowIndex)
                ?.let { page -> selectPage(page.id) }
        }
        if (mode == DikcizPageIndicatorMode.AutoHide) {
            showPageIndicatorsTemporarily()
        } else {
            mainHandler.removeCallbacks(hidePageIndicatorsRunnable)
        }
        updateBottomChromeRowVisibility()
    }

    private fun configurePageIndicator(
        indicator: DikcizPageIndicatorView,
        axis: PageNavigationAxis,
        mode: DikcizPageIndicatorMode,
        pageTitles: List<String>,
        selectedIndex: Int,
        semanticID: String,
        onPageSelectionRequested: (Int) -> Unit,
    ) {
        indicator.axis = axis.indicatorAxis
        indicator.isCompact = mode != DikcizPageIndicatorMode.Auto
        // Overlay and auto-hide rails both float over the canvas and
        // take no layout space, identically on both axes; auto-hide
        // additionally fades out after each page change.
        indicator.isOverlay = mode == DikcizPageIndicatorMode.Overlay ||
            mode == DikcizPageIndicatorMode.AutoHide
        // Invariant grid margin (P2.1, A-25): in-layout modes
        // (Auto/Compact) reserve the rail strip at any page
        // count, so adding a second page never resizes cells.
        // Below two pages the rail is INVISIBLE (space held,
        // nothing drawn, out of the accessibility tree); page
        // creation stays in the launcher control sheet, and
        // automation long-press on the registered rail view
        // still works because it remains in the hierarchy.
        val railLayout = LauncherDesignTokens.pageRailLayout(
            mode, pageTitles.size,
        )
        val eligible = railLayout.indicatorVisible
        when (axis) {
            PageNavigationAxis.Horizontal -> horizontalIndicatorEligible = eligible
            PageNavigationAxis.Vertical -> verticalIndicatorEligible = eligible
        }
        placePageIndicator(indicator, axis, mode)
        indicator.animate().cancel()
        indicator.isAutoHidden = false
        indicator.onAccessibilityFocusRequested = {
            showPageIndicatorsTemporarily()
        }
        indicator.alpha = ENABLED_WIDGET_ALPHA
        indicator.visibility = when {
            eligible -> View.VISIBLE
            railLayout.reservesLayoutSpace -> View.INVISIBLE
            else -> View.GONE
        }
        // Only an in-layout rail earns the grid's outer-padding
        // credit, and it earns it at any page count (A-25).
        // Overlay rails float over the canvas and hidden rails
        // are gone, so the grid keeps the full area in both.
        val railInLayout = railLayout.reservesLayoutSpace
        (cachedPageCanvases.values + widgetContainer).forEach { canvas ->
            when (axis) {
                PageNavigationAxis.Horizontal -> canvas.isHorizontalRailVisible = railInLayout
                PageNavigationAxis.Vertical -> canvas.isVerticalRailVisible = railInLayout
            }
        }
        if (axis == PageNavigationAxis.Horizontal) {
            // The chrome shortcuts share the bottom row with the horizontal
            // rail. When the rail leaves the row, stretch the shortcuts
            // across it and keep their buttons at the end instead of
            // jumping left.
            val parameters = launcherControl.layoutParams as LinearLayout.LayoutParams
            parameters.width = if (railInLayout) {
                LinearLayout.LayoutParams.WRAP_CONTENT
            } else {
                NO_SIZE
            }
            parameters.weight = if (railInLayout) NO_WEIGHT else FULL_WEIGHT
            launcherControl.layoutParams = parameters
            launcherControl.gravity = if (railInLayout) {
                Gravity.CENTER_VERTICAL
            } else {
                Gravity.CENTER_VERTICAL or Gravity.END
            }
        }
        indicator.setPages(pageTitles)
        indicator.setSelectedPageIndex(selectedIndex)
        indicator.onPageSelectionRequested = onPageSelectionRequested
        indicator.onPageEdgeLongPressed = { side -> createPageAtRailExtremity(axis, side) }
        indicator.onInteraction = { interaction ->
            dikcizLogger.debug(
                EVENT_PAGE_INDICATOR_INTERACTION,
                mapOf(
                    FIELD_ACTION to interaction.action.persistedValue,
                    FIELD_PAGE_AXIS to axis.persistedValue,
                    FIELD_FROM_PAGE_INDEX to interaction.fromPageIndex,
                    FIELD_TO_PAGE_INDEX to interaction.toPageIndex,
                ),
            )
            if (mode == DikcizPageIndicatorMode.AutoHide) {
                showPageIndicatorsTemporarily()
            }
        }
        registerAutomationView(semanticID, indicator)
        PageInsertionSide.entries.forEach { side ->
            registerAutomationView(pageIndicatorEdgeSemanticID(axis, side), indicator)
        }
    }

    /**
     * Parents a rail for [mode]: overlay rails float over the page canvas
     * (horizontal along its bottom edge, vertical along its end edge) and
     * take no layout space; every other mode restores the rail to its
     * original in-layout slot at the mode's thickness.
     */
    private fun placePageIndicator(
        indicator: DikcizPageIndicatorView,
        axis: PageNavigationAxis,
        mode: DikcizPageIndicatorMode,
    ) {
        val thickness = densityPixels(
            if (mode == DikcizPageIndicatorMode.Auto) {
                PAGE_INDICATOR_THICKNESS_DP
            } else {
                COMPACT_PAGE_INDICATOR_THICKNESS_DP
            },
        )
        if (mode == DikcizPageIndicatorMode.Overlay ||
            mode == DikcizPageIndicatorMode.AutoHide
        ) {
            if (indicator.parent !== pageArea) {
                (indicator.parent as? ViewGroup)?.removeView(indicator)
                pageArea.addView(indicator)
            }
            indicator.layoutParams = when (axis) {
                PageNavigationAxis.Horizontal -> FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    thickness,
                    Gravity.BOTTOM,
                )
                PageNavigationAxis.Vertical -> FrameLayout.LayoutParams(
                    thickness,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Gravity.END,
                )
            }
            return
        }
        val homeParent: ViewGroup = when (axis) {
            PageNavigationAxis.Horizontal -> bottomChromeRow
            PageNavigationAxis.Vertical -> pageAreaRow
        }
        if (indicator.parent !== homeParent) {
            (indicator.parent as? ViewGroup)?.removeView(indicator)
            // Horizontal rail sits before the chrome shortcuts; vertical
            // rail sits after the page area.
            val index = when (axis) {
                PageNavigationAxis.Horizontal -> 0
                PageNavigationAxis.Vertical -> homeParent.childCount
            }
            homeParent.addView(indicator, index)
        }
        indicator.layoutParams = when (axis) {
            PageNavigationAxis.Horizontal -> LinearLayout.LayoutParams(
                NO_SIZE,
                thickness,
                FULL_WEIGHT,
            )
            PageNavigationAxis.Vertical -> LinearLayout.LayoutParams(
                thickness,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
    }

    private fun hidePageIndicators() {
        if (homeConfiguration?.chrome?.pageIndicatorMode != DikcizPageIndicatorMode.AutoHide) {
            return
        }
        // Fade to alpha 0 but stay VISIBLE: INVISIBLE would drop
        // the rail from the accessibility tree and take TalkBack
        // page navigation with it. While auto-hidden the rail
        // passes touches through, and accessibility focus on it
        // restores visibility (see DikcizPageIndicatorView).
        listOf(horizontalPageIndicator, verticalPageIndicator).forEach { indicator ->
            if (indicator.visibility == View.VISIBLE && !indicator.isAutoHidden) {
                if (indicator.isAccessibilityFocused) {
                    // Never fade out from under TalkBack focus;
                    // re-check after another delay.
                    mainHandler.postDelayed(
                        hidePageIndicatorsRunnable,
                        PAGE_INDICATOR_AUTO_HIDE_DELAY_MILLISECONDS,
                    )
                    return@forEach
                }
                indicator.isAutoHidden = true
                indicator.animate()
                    .alpha(TRANSPARENT_OPACITY)
                    .setDuration(PAGE_INDICATOR_FADE_MILLISECONDS)
                    .start()
            }
        }
    }

    private fun updateBottomChromeRowVisibility() {
        val railInRow = horizontalPageIndicator.parent === bottomChromeRow &&
            horizontalPageIndicator.visibility != View.GONE
        bottomChromeRow.visibility = if (railInRow || launcherControl.visibility != View.GONE) {
            View.VISIBLE
        } else {
            View.GONE
        }
    }

    private fun startLauncherServicesIfReady() {
        // Startup services are individually fail-safe: Home must
        // render even if a listener, widget host or observer fails.
        runCatching { startControlPlanesIfNeeded() }
        if (homeConfiguration == null) return
        if (seededAutomationSyncPending) {
            // The seed rendered without the load path's automation
            // sync; the unchanged validating reload will not run
            // it either, so it is owed here, after the first frame.
            seededAutomationSyncPending = false
            homeConfiguration?.let { configuration ->
                runCatching { syncAutomationService(configuration) }
            }
        }
        runCatching { scheduleBundledLibraryMaintenance() }
        runCatching { prewarmCatalogue() }
        runCatching { appWidgetHost.startListening() }
        startConfigurationObserver()
        runCatching {
            DikcizAutomationEventBus.setConfigurationChangeListener(
                applicationContext,
                ::scheduleConfigurationReload,
            )
        }
        runCatching {
            DikcizAutomationEventBus.setEventListener(
                applicationContext,
                this@DikcizHomeActivity::deliverAutomationEventToHtmlWidgets,
            )
        }
    }

    /**
     * Self-healing rebind: a listener whose accept loop died or whose
     * socket closed while the activity believes it is started is restarted
     * instead of leaving the MCP backend answering 502 until Home is
     * reopened. Rate-limited so a persistently unbindable port cannot churn.
     */
    // detekt: boundary - watchdog entry: any heal failure is logged and the next poll retries; it never crashes Home
    @Suppress("TooGenericExceptionCaught")
    private fun healControlPlanes(reason: String) {
        // Watchdog entry point: a healing failure is logged and the
        // next poll retries; it never crashes Home.
        try {
            healControlPlanesLocked(reason)
        } catch (exception: RuntimeException) {
            dikcizLogger.warn(
                EVENT_CONTROL_PLANE_SERVICE_START_FAILED,
                mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
            )
        }
    }

    private fun healControlPlanesLocked(reason: String) {
        if (isDestroyed || isFinishing || isRemoteRestartScheduled) {
            return
        }
        if (!controlPlanesStarted) {
            startControlPlanesIfNeeded()
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (now - lastControlPlaneHealAtElapsed < CONTROL_PLANE_HEAL_MINIMUM_INTERVAL_MILLISECONDS) {
            return
        }
        // T10 crash-loop guard: repeated heals degrade to a
        // phone-visible state instead of silent retry forever.
        // Manual listenerHeal / Lifecycle settings clears it.
        if (reason != REASON_MANUAL_HEAL &&
            DikcizLifecycle.degradedAfterHeals(
                controlPlaneHealTimes, now,
            )
        ) {
            DikcizLifecycleHealth.degraded = true
            DikcizLifecycleHealth.lastError = "crash_loop_guard"
            publishLifecycleHealth()
            if (!controlPlaneDegradedNotified) {
                controlPlaneDegradedNotified = true
                Toast.makeText(
                    this,
                    "Frecency listeners keep failing and are " +
                        "degraded. Open Lifecycle settings to heal.",
                    Toast.LENGTH_LONG,
                ).show()
            }
            return
        }
        lastControlPlaneHealAtElapsed = now
        controlPlaneHealTimes += now
        controlPlaneHealTimes.removeAll { now - it > 600_000 }
        DikcizLifecycleHealth.restarts += 1
        DikcizLifecycleHealth.lastError = reason
        dikcizLogger.warn(
            EVENT_CONTROL_PLANE_REBIND,
            mapOf(FIELD_REASON to reason),
        )
        restartControlPlanes()
    }

    private fun controlPlanesHealthy(): Boolean {
        if (!controlPlanesStarted) {
            return false
        }
        // The accept threads start asynchronously after bind; only judge
        // health once they have had time to come up.
        if (SystemClock.elapsedRealtime() - controlPlanesStartedAtElapsed <
            CONTROL_PLANE_HEALTH_GRACE_MILLISECONDS
        ) {
            return true
        }
        return automationControlPlane.isListening() && mcpControlPlane.isListening()
    }

    // detekt: boundary - any listener start failure is logged by class; Home renders regardless and heal retries
    @Suppress("TooGenericExceptionCaught")
    private fun startControlPlanesIfNeeded() {
        try {
            startControlPlanesLocked()
        } catch (exception: RuntimeException) {
            dikcizLogger.warn(
                EVENT_CONTROL_PLANE_SERVICE_START_FAILED,
                mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
            )
        }
    }

    private fun startControlPlanesLocked() {
        startControlConfigurationObserver()
        if (isRemoteRestartScheduled || isControlPlaneStartRetryScheduled || isFinishing || isDestroyed) {
            return
        }
        if (controlPlanesStarted) {
            if (!controlPlanesHealthy()) {
                healControlPlanes(REASON_LISTENER_UNHEALTHY)
            } else if (!DikcizControlPlaneService.isRunning) {
                DikcizControlPlaneService.ensureStarted(
                    this,
                    controlPorts.status().keepaliveEnabled,
                )
            }
            return
        }
        val configured = controlPorts.status()
        // Hardened fork interlock: never bind a non-loopback address until
        // owner authentication is configured and enabled.
        val authStatus = remoteAccessAuth.status()
        val listenerConfiguration = if (
            !controlPorts.isLoopback(configured.listenAddress) && !(authStatus.enabled && authStatus.valid)
        ) {
            dikcizLogger.warn(
                "control_bind_refused_non_loopback_without_auth",
                mapOf("listen_address" to configured.listenAddress),
            )
            configured.copy(listenAddress = DikcizControlPorts.DEFAULT_LISTEN_ADDRESS)
        } else {
            configured
        }
        appliedControlPorts = listenerConfiguration
        val automationStarted = automationControlPlane.start(controlPorts.websocketEndpoint(listenerConfiguration))
        val mcpStarted = mcpControlPlane.start(controlPorts.mcpEndpoint(listenerConfiguration))
        if (!automationStarted || !mcpStarted) {
            automationControlPlane.stop()
            mcpControlPlane.stop()
            DikcizControlPlaneRuntime.scheduleControlPlaneStartRetry()
            return
        }
        DikcizAutomationEventBus.setRemoteEventListener(
            applicationContext,
            DikcizControlPlaneRuntime::publishAutomationEvent,
        )
        controlPlanesStarted = true
        DikcizRuntimeState.transports = JSONObject()
            .put("listenAddress", listenerConfiguration.listenAddress)
            .put("websocketPort", listenerConfiguration.websocketPort)
            .put("mcpPort", listenerConfiguration.mcpPort)
            .put("authEnabled", authStatus.enabled)
            .put("authConfigured", authStatus.configured)
            .put("listening", true)
        controlPlanesStartedAtElapsed = SystemClock.elapsedRealtime()
        controlPlaneStartAttemptsRemaining = CONTROL_PLANE_START_ATTEMPTS
        DikcizLifecycleHealth.degraded = false
        publishLifecycleHealth()
        DikcizControlPlaneService.setListenersRunning(this, true)
        // Keep the process at foreground importance while the listeners
        // are up; a cached launcher process is killed while other apps
        // are foreground and both listeners die with it. The owner's
        // keepalive opt-out is honoured here and on every watchdog tick.
        if (listenerConfiguration.keepaliveEnabled &&
            !DikcizControlPlaneService.stopOptOutLatched &&
            !DikcizControlPlaneService.ensureStarted(this, true)
        ) {
            dikcizLogger.warn(EVENT_CONTROL_PLANE_SERVICE_START_FAILED)
        }
        // Embedded tailnet node: no-op unless the owner enabled it on
        // the phone (default off), the AAR is compiled in, enrollment
        // completed, and remote bearer auth is still enabled and valid
        // (interlock re-checked at every start, not only enrollment).
        // It proxies tailnet TLS to these loopback listeners; the
        // existing ingress path is untouched. All starts go through
        // startTsnetManaged so supervisor backoff/block state and
        // the owner token stay consistent (B1/B4/B6).
        startTsnetManaged()
    }

    /**
     * Single tsnet start path (FT-5): applied ports (never the
     * merely-configured ones, B6), fresh remote-auth re-check,
     * this instance's owner token (B4), and supervisor outcome
     * wiring. A "cancelled" result means this attempt was
     * superseded by a stop/newer start (FT-2 fix loop): it is
     * neither success nor failure, so it must not feed backoff
     * or the failure log. [onResult] still observes every
     * outcome exactly once for UI callers.
     */
    internal fun startTsnetManaged(
        authKey: String = "",
        allowEnrollmentAttempt: Boolean = false,
        onResult: ((String?) -> Unit)? = null,
    ) {
        val ports = appliedControlPorts ?: controlPorts.status()
        val authStatus = remoteAccessAuth.status()
        DikcizTsnetNode.startAsync(
            this,
            ports.mcpPort,
            ports.websocketPort,
            authKey = authKey,
            remoteAuthValid = authStatus.enabled && authStatus.valid,
            allowEnrollmentAttempt = allowEnrollmentAttempt,
            ownerToken = automationInstanceID,
        ) { error ->
            mainHandler.post {
                when {
                    error == null -> tsnetSupervisor.onStartSucceeded()
                    error == "cancelled" -> Unit
                    else -> {
                        tsnetSupervisor.onStartFailed(
                            error,
                            SystemClock.elapsedRealtime(),
                        )
                        if (error != "disabled") {
                            dikcizLogger.warn(
                                "tsnet_node_start_failed",
                                mapOf(FIELD_ERROR_CLASS to error),
                            )
                        }
                    }
                }
                onResult?.invoke(error)
            }
        }
    }

    /**
     * Explicit-enable tsnet start (dock tile, tsnetSet): clears
     * any non-transient retry block first, then the managed
     * path. Supervisor retries and control-plane restarts call
     * [startTsnetManaged] directly so they cannot clear a block
     * the owner has not explicitly overridden.
     */
    internal fun startTsnetNode() {
        tsnetSupervisor.resetNonTransientBlock()
        startTsnetManaged()
    }

    private fun startControlConfigurationObserver() {
        if (homeConfigStore.hasSharedStorageAccess() &&
            controlConfigFileObservers.isEmpty()
        ) {
            replaceControlConfigurationObservers()
        }
        // The watchdog poll runs unconditionally (listener/tsnet
        // self-heal must not depend on shared-storage access),
        // but exactly one chain: repeated observer starts must
        // not stack duplicate polls (B6). The chain reschedules
        // itself; onStart remove+post keeps it single, and
        // onDestroy clears the flag.
        if (!controlConfigurationPollScheduled) {
            controlConfigurationPollScheduled = true
            mainHandler.post(pollControlConfigurationRunnable)
        }
    }

    private fun replaceControlConfigurationObservers() {
        // T3-1: observers are runtime-owned; their callback routes
        // back through scheduleControlConfigurationRefreshUi while
        // attached and refreshes headless while detached.
        DikcizControlPlaneRuntime.replaceControlObservers()
    }

    internal fun scheduleControlConfigurationRefresh() {
        mainHandler.post {
            mainHandler.removeCallbacks(restartControlPlanesRunnable)
            mainHandler.postDelayed(restartControlPlanesRunnable, CONTROL_PORTS_RESTART_DELAY_MILLISECONDS)
        }
    }

    private fun refreshControlConfiguration() {
        if (isDestroyed || isFinishing) return
        val status = controlPorts.status()
        val previous = appliedControlPorts
        if (previous != null && status.listenAddress == previous.listenAddress &&
            status.websocketPort == previous.websocketPort && status.mcpPort == previous.mcpPort
        ) return
        restartControlPlanes()
    }

    // detekt: probe/boundary - fingerprint failure keeps the last fingerprint; poll failure is logged and the watchdog reschedules in finally
    @Suppress("TooGenericExceptionCaught")
    private fun pollControlConfiguration() {
        if (isDestroyed || isFinishing) return
        configurationPollExecutor.execute {
            // Without shared-storage access the control directory
            // reads as empty; fingerprinting it would mismatch
            // forever and restart-loop the planes (B6). Keep the
            // last fingerprint unchanged and let the watchdog
            // half of the poll still run.
            val fingerprint = if (
                !homeConfigStore.hasSharedStorageAccess()
            ) {
                controlConfigFingerprint
            } else {
                try {
                    val root = homeConfigStore.configurationFile.parentFile
                    val directory = File(root, DikcizRemoteAccessAuth.CONTROL_DIRECTORY_NAME)
                    directoryFingerprint(directory, emptySet())
                } catch (ignored: RuntimeException) {
                    // Keep the watchdog alive on a fingerprint failure.
                    controlConfigFingerprint
                }
            }
            mainHandler.post {
                if (isDestroyed || isFinishing) return@post
                try {
                    pollControlConfigurationOnMain(fingerprint)
                } catch (exception: RuntimeException) {
                    dikcizLogger.warn(
                        EVENT_CONTROL_PLANE_SERVICE_START_FAILED,
                        mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
                    )
                } finally {
                    // Always reschedule: one bad tick must not kill
                    // the watchdog (or Home) permanently.
                    if (!isDestroyed && !isFinishing) {
                        mainHandler.removeCallbacks(pollControlConfigurationRunnable)
                        val interval = if (isActivityStarted) {
                            CONFIGURATION_POLL_INTERVAL_MS
                        } else {
                            CONTROL_BACKGROUND_POLL_INTERVAL_MS
                        }
                        mainHandler.postDelayed(pollControlConfigurationRunnable, interval)
                    }
                }
            }
        }
    }

    /**
     * T10: publish watchdog health and run due lifecycle work
     * (scheduled NAS backup, heartbeat, scheduled update check) on
     * the poll executor, never the main thread.
     */
    private fun publishLifecycleHealth() {
        val configured = appliedControlPorts ?: controlPorts.status()
        DikcizLifecycleHealth.lastCheckAt = System.currentTimeMillis()
        DikcizLifecycleHealth.websocketListening =
            automationControlPlane.isListening()
        DikcizLifecycleHealth.mcpListening = mcpControlPlane.isListening()
        DikcizLifecycleHealth.listenAddress = configured.listenAddress
        DikcizLifecycleHealth.websocketPort = configured.websocketPort
        DikcizLifecycleHealth.mcpPort = configured.mcpPort
        DikcizLifecycleHealth.configLoaded = homeConfiguration != null
        DikcizLifecycleHealth.journalWritable = runCatching {
            File(filesDir, "control").canWrite()
        }.getOrDefault(false)
        DikcizLifecycleHealth.addressPresent =
            configuredAddressPresent(configured.listenAddress)
    }

    private fun configuredAddressPresent(address: String): Boolean =
        runCatching {
            if (controlPorts.isLoopback(address)) return true
            java.net.NetworkInterface.getNetworkInterfaces()
                .toList().any { networkInterface ->
                    networkInterface.isUp &&
                        networkInterface.inetAddresses.toList().any {
                            it.hostAddress == address
                        }
                }
        }.getOrDefault(false)

    /**
     * T10 rebind on address change: when networks change and the
     * configured listen address is present again while listeners
     * are down (or bound elsewhere), heal — rebinding only to the
     * configured address, never widening to 0.0.0.0. Address
     * configuration itself stays phone-only.
     */
    private fun registerLifecycleNetworkCallback() {
        // T3-1: the callback is runtime-owned so it survives this
        // activity; while attached it routes back through
        // onNetworkChangedUi into onLifecycleNetworkChanged below.
        DikcizControlPlaneRuntime.ensureNetworkCallback()
    }

    private fun onLifecycleNetworkChanged() {
        if (isDestroyed || isFinishing) return
        publishLifecycleHealth()
        // Tsnet cold-reachability: a network change re-arms an
        // immediate retry after a transient start failure. This
        // runs before the loopback early-return below, which
        // would otherwise skip it for the default configuration.
        // onNetworkChanged itself no-ops when healthy or blocked
        // on a non-transient error (B1).
        if (DikcizTsnetNode.config(this).enabled &&
            DikcizTsnetNode.isEnrolled(this) &&
            tsnetSupervisor.onNetworkChanged(
                SystemClock.elapsedRealtime(),
            )
        ) {
            evaluateTsnetWatchdog()
        }
        val configured = controlPorts.status()
        if (controlPorts.isLoopback(configured.listenAddress)) return
        if (!configuredAddressPresent(configured.listenAddress)) return
        val applied = appliedControlPorts
        if (!controlPlanesStarted ||
            !controlPlanesHealthy() ||
            applied?.listenAddress != configured.listenAddress
        ) {
            healControlPlanes(REASON_ADDRESS_RETURNED)
        }
    }

    /**
     * One supervisor watchdog tick (FT-5 B1/B6). Every input is
     * re-read fresh on each call: config, enrollment, remote
     * auth, tsnet runtime state, both listeners, and the
     * degraded crash-loop latch. Returns the action taken so
     * the poll can keep its keepalive branches exclusive with
     * a heal.
     *
     * Listener truthfulness: raw isListening() is fed to the
     * supervisor so splitBrainDetected stays honest, but a
     * HEAL is only acted on while the planes are meant to be
     * up (controlPlanesStarted). Intentionally stopped planes
     * (launcher handoff, pre-first-start, start-retry pending)
     * must not be resurrected by the watchdog; those paths own
     * their own recovery, and a START_TSNET can never be
     * returned while a listener is dead, so tsnet is never
     * started into a dead loopback backend.
     */
    private fun evaluateTsnetWatchdog():
        DikcizTsnetSupervisor.Action {
        if (isDestroyed || isFinishing) {
            return DikcizTsnetSupervisor.Action.NONE
        }
        val config = DikcizTsnetNode.config(this)
        val authStatus = remoteAccessAuth.status()
        val action = tsnetSupervisor.evaluateWatchdog(
            nowElapsedMs = SystemClock.elapsedRealtime(),
            tsnetEnabled = config.enabled,
            tsnetEnrolled = DikcizTsnetNode.isEnrolled(this),
            remoteAuthValid = authStatus.enabled && authStatus.valid,
            tsnetState = DikcizTsnetNode.runtimeStateSnapshot(),
            mcpListening = mcpControlPlane.isListening(),
            wsListening = automationControlPlane.isListening(),
            listenersDegraded = DikcizLifecycleHealth.degraded,
        )
        when (action) {
            DikcizTsnetSupervisor.Action.HEAL_LOOPBACK_LISTENERS -> {
                if (controlPlanesStarted) {
                    if (tsnetSupervisor.snapshot().splitBrainDetected) {
                        dikcizLogger.warn(REASON_TSNET_MCP_BACKEND_DEAD)
                        healControlPlanes(REASON_TSNET_MCP_BACKEND_DEAD)
                    } else {
                        healControlPlanes(REASON_LISTENER_UNHEALTHY)
                    }
                }
            }
            DikcizTsnetSupervisor.Action.START_TSNET -> {
                if (controlPlanesStarted) startTsnetManaged()
            }
            DikcizTsnetSupervisor.Action.NONE -> Unit
        }
        return action
    }

    private fun pollControlConfigurationOnMain(fingerprint: String?) {
                publishLifecycleHealth()
                // Watchdog: this poll keeps running while Home is
                // backgrounded, so a dead listener, a stopped
                // keepalive service, or a failed tsnet node heals
                // without the owner reopening Home. The supervisor
                // tick replaces the old direct unhealthy-heal and
                // respects the degraded crash-loop guard (B6):
                // degraded + dead listeners returns NONE here and
                // must not fall through to a heal.
                val watchdogAction = evaluateTsnetWatchdog()
                if (watchdogAction ==
                    DikcizTsnetSupervisor.Action.HEAL_LOOPBACK_LISTENERS
                ) {
                    // Heal owns this tick, as the old else-if chain did.
                } else if (controlPlanesStarted &&
                    !controlPorts.status().keepaliveEnabled &&
                    DikcizControlPlaneService.isRunning
                ) {
                    // Opted out while running (settings, notification or
                    // listenerKeepaliveSet): stop, do not restart.
                    DikcizControlPlaneService.stop(this@DikcizHomeActivity)
                } else if (controlPlanesStarted && !isActivityStarted &&
                    !isDefaultHomeLauncher() && DikcizControlPlaneService.isRunning
                ) {
                    // Another launcher is Home now and Dikciz is
                    // backgrounded: the keepalive must not hold an
                    // ongoing notification for a launcher nobody chose.
                    // The listeners themselves stay up in-process; the
                    // next Home return re-evaluates.
                    DikcizControlPlaneService.stop(this@DikcizHomeActivity)
                } else if (controlPlanesStarted && !DikcizControlPlaneService.isRunning) {
                    DikcizControlPlaneService.ensureStarted(
                        this@DikcizHomeActivity,
                        controlPorts.status().keepaliveEnabled,
                    )
                }
                if (fingerprint != controlConfigFingerprint) {
                    controlConfigFingerprint = fingerprint
                    replaceControlConfigurationObservers()
                    scheduleControlConfigurationRefresh()
                }
    }

    /** Rebinds both control planes using the current public listener configuration. */
    // detekt: boundary - any rebind failure is logged by class; heal/poll retries, never crashes Home
    @Suppress("TooGenericExceptionCaught")
    internal fun restartControlPlanes() {
        try {
            restartControlPlanesLocked()
        } catch (exception: RuntimeException) {
            dikcizLogger.warn(
                EVENT_CONTROL_PLANE_SERVICE_START_FAILED,
                mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
            )
        }
    }

    private fun restartControlPlanesLocked() {
        // Stop the embedded node with the listeners: its proxy targets
        // the old ports. startControlPlanesLocked restarts it (serialized
        // behind this stop) if it is enabled. Unguarded on purpose:
        // after recreation the node may still carry a predecessor
        // instance's owner token, and this instance's rebind must
        // stop it before starting its own (contrast onDestroy, B4;
        // stale-instance restart paths are isDestroyed-guarded).
        DikcizTsnetNode.stopAsync()
        DikcizControlPlaneService.setListenersRunning(this, false)
        DikcizControlPlaneRuntime.cancelControlPlaneStartRetry()
        DikcizAutomationEventBus.setRemoteEventListener(applicationContext, null)
        mcpControlPlane.stop()
        automationControlPlane.stop()
        controlPlanesStarted = false
        DikcizRuntimeState.transports = null
        controlPlaneStartAttemptsRemaining = CONTROL_PLANE_START_ATTEMPTS
        startControlPlanesIfNeeded()
    }

    private fun startConfigurationObserver() {
        if (configurationFileObservers.isNotEmpty()) {
            dikcizLogger.debug(EVENT_CONFIGURATION_OBSERVER_ALREADY_RUNNING)
            return
        }
        replaceConfigurationObservers(homeConfiguration ?: return)
        dikcizLogger.info(EVENT_CONFIGURATION_OBSERVER_STARTED)
    }

    internal fun startConfigurationErrorObserver() {
        if (configurationFileObservers.isNotEmpty()) return
        val configurationDirectory = homeConfigStore.configurationFile.parentFile ?: return
        configurationFileObservers += ConfigurationFileObserver(
            configurationDirectory,
            { scheduleConfigurationReload() },
            setOf(DikcizRemoteAccessAuth.CONTROL_DIRECTORY_NAME),
        ).also(ConfigurationFileObserver::startWatching)
        startConfigurationTreePolling(null)
        dikcizLogger.info(EVENT_CONFIGURATION_OBSERVER_STARTED)
    }

    internal fun stopConfigurationObserver() {
        configurationFileObservers.forEach(ConfigurationFileObserver::stopWatching)
        configurationFileObservers.clear()
        mainHandler.removeCallbacks(reloadConfigurationRunnable)
        mainHandler.removeCallbacks(pollConfigurationTreeRunnable)
        configurationTreeFingerprints = null
        dikcizLogger.info(EVENT_CONFIGURATION_OBSERVER_STOPPED)
    }

    private fun replaceConfigurationObservers(configuration: HomeConfiguration) {
        configurationFileObservers.forEach(ConfigurationFileObserver::stopWatching)
        configurationFileObservers.clear()
        val configurationDirectory = homeConfigStore.configurationFile.parentFile?.absolutePath
        val renderingAssetDirectories = setOf(
            homeConfigStore.themeDirectory.absolutePath,
            homeConfigStore.wallpaperDirectory.absolutePath,
            homeConfigStore.fontDirectory.absolutePath,
        )
        homeConfigStore.configurationWatchDirectories(configuration).forEach { directory ->
            val ignoredPaths = if (directory.absolutePath == configurationDirectory) {
                setOf(DikcizRemoteAccessAuth.CONTROL_DIRECTORY_NAME)
            } else {
                emptySet()
            }
            configurationFileObservers += ConfigurationFileObserver(
                directory,
                {
                    scheduleConfigurationReload(
                        isRenderingAssetChange = directory.absolutePath in renderingAssetDirectories,
                    )
                },
                ignoredPaths,
            )
                .also(ConfigurationFileObserver::startWatching)
        }
        startConfigurationTreePolling(configuration)
    }

    /**
     * Backs the file observers up with a cheap stat poll.
     *
     * A FileObserver watches the FUSE view of shared storage. Writes that reach
     * the files another way, an adb push from a computer or this process saving
     * its own tree, never surface on that view, so an edit made outside the
     * launcher can sit on disk unnoticed. The public tree is documented to
     * reload automatically, so the observers carry the instant case and this
     * carries the rest.
     */
    private fun startConfigurationTreePolling(configuration: HomeConfiguration?) {
        mainHandler.removeCallbacks(pollConfigurationTreeRunnable)
        scanConfigurationTree(configuration) { fingerprints ->
            configurationTreeFingerprints = fingerprints
        }
    }

    private fun pollConfigurationTree() {
        val previous = configurationTreeFingerprints ?: return
        scanConfigurationTree(homeConfiguration) { current ->
            if (current == previous) return@scanConfigurationTree
            configurationTreeFingerprints = current
            val renderingAssetDirectories = setOf(
                homeConfigStore.themeDirectory.absolutePath,
                homeConfigStore.wallpaperDirectory.absolutePath,
                homeConfigStore.fontDirectory.absolutePath,
            )
            val changedDirectories = (previous.keys + current.keys).filter { directory ->
                previous[directory] != current[directory]
            }
            scheduleConfigurationReload(
                isRenderingAssetChange = changedDirectories.any { directory ->
                    directory in renderingAssetDirectories
                },
            )
        }
    }

    /**
     * Reads the watched tree on a worker thread and hands the result back on the
     * main thread, then schedules the next poll.
     *
     * The result is dropped when the observers have been stopped in the
     * meantime, so a scan already in flight cannot restart polling behind a
     * stopped activity.
     */
    private fun scanConfigurationTree(
        configuration: HomeConfiguration?,
        onScanned: (Map<String, String>) -> Unit,
    ) {
        configurationPollExecutor.execute {
            val fingerprints = currentConfigurationFingerprints(configuration)
            mainHandler.post {
                if (configurationFileObservers.isEmpty()) return@post
                onScanned(fingerprints)
                mainHandler.removeCallbacks(pollConfigurationTreeRunnable)
                mainHandler.postDelayed(
                    pollConfigurationTreeRunnable,
                    CONFIGURATION_POLL_INTERVAL_MS,
                )
            }
        }
    }

    private fun currentConfigurationFingerprints(
        configuration: HomeConfiguration?,
    ): Map<String, String> {
        val configurationDirectory = homeConfigStore.configurationFile.parentFile?.absolutePath
        val directories = configuration
            ?.let(homeConfigStore::configurationWatchDirectories)
            ?: listOfNotNull(homeConfigStore.configurationFile.parentFile)
        return directories.associate { directory ->
            val ignoredNames = if (directory.absolutePath == configurationDirectory) {
                setOf(
                    DikcizRemoteAccessAuth.CONTROL_DIRECTORY_NAME,
                    homeConfigStore.logDirectory.name,
                )
            } else {
                emptySet()
            }
            directory.absolutePath to directoryFingerprint(directory, ignoredNames)
        }
    }

    private fun directoryFingerprint(directory: File, ignoredNames: Set<String>): String {
        return directory.listFiles().orEmpty()
            // Atomic-write temps are not configuration (B2): a
            // live or orphaned temp must not fingerprint as an
            // external edit and trigger reload churn.
            .filterNot { file ->
                file.name in ignoredNames ||
                    DikcizAtomicFiles.isTemporaryFile(file)
            }
            .sortedBy(File::getName)
            .joinToString(FINGERPRINT_ENTRY_SEPARATOR) { file ->
                "${file.name}:${file.length()}:${file.lastModified()}"
            }
    }

    private fun scheduleConfigurationReload(isRenderingAssetChange: Boolean = false) {
        mainHandler.post {
            // An observed change must never be skipped by the lifecycle
            // fingerprint check, even if this reload is deferred past a stop.
            lastLoadedConfigurationFingerprints = null
            hasPendingRenderingAssetChange = hasPendingRenderingAssetChange || isRenderingAssetChange
            dikcizLogger.debug(EVENT_CONFIGURATION_FILE_CHANGED)
            mainHandler.removeCallbacks(reloadConfigurationRunnable)
            mainHandler.postDelayed(reloadConfigurationRunnable, CONFIGURATION_RELOAD_DEBOUNCE_MS)
        }
    }

    /**
     * Reloads the configuration tree. Lifecycle reloads (home return) may
     * skip the full load when the watched-tree fingerprints still match the
     * last successful load: re-reading, re-parsing and re-serializing the
     * whole tree on every app-to-home return was the main lag. Observer and
     * poll reloads never skip, so an external edit is always applied.
     * Fingerprints are name:length:mtime per directory, so a same-length
     * edit with a preserved mtime made while home was stopped could be
     * missed until the next observed change; that is the accepted residual.
     */
    private fun reloadConfiguration(
        showFatalError: Boolean,
        isLifecycleReload: Boolean = false,
    ) {
        if (isDestroyed || isFinishing) return
        if (isWidgetDropPending || pendingPageSelectionSaves > 0 || activeWidgetMove != null) {
            mainHandler.removeCallbacks(reloadConfigurationRunnable)
            mainHandler.postDelayed(reloadConfigurationRunnable, CONFIGURATION_RELOAD_DEBOUNCE_MS)
            return
        }
        if (isConfigurationReloadPending) {
            hasDeferredConfigurationReload = true
            return
        }
        val previous = homeConfiguration
        val refreshAssets = hasPendingRenderingAssetChange
        hasPendingRenderingAssetChange = false
        val selectHome = hasPendingDefaultHomePageSelection
        hasPendingDefaultHomePageSelection = false
        dikcizLogger.debug(EVENT_CONFIGURATION_RELOAD_STARTED, mapOf(FIELD_FATAL_ON_FAILURE to showFatalError))
        if (previous == null) {
            try {
                val configuration = configurationForCurrentMode(selectHome)
                applyReloadedConfiguration(
                    configuration = configuration,
                    previousConfiguration = null,
                    shouldRefreshRenderingAssets = refreshAssets,
                    hasSameConfiguration = false,
                    hasSameStaticConfiguration = false,
                )
                // No fingerprints yet: the first lifecycle reload scans
                // before loading and records those, so a change racing
                // this initial load cannot be fingerprinted as loaded.
                lastLoadedConfigurationFingerprints = null
            } catch (exception: HomeConfigException) {
                rejectConfigurationReload(exception, showFatalError)
            }
            return
        }
        val canSkipUnchangedLoad = isLifecycleReload && !isSafeMode && !refreshAssets &&
            renderedHomeConfiguration != null &&
            lastLoadedConfigurationFingerprints != null &&
            (!selectHome || previous.selectedPageID == previous.homePageID)
        val loadedFingerprints = lastLoadedConfigurationFingerprints
        isConfigurationReloadPending = true
        configurationPollExecutor.execute {
            val result = runCatching {
                // Scan BEFORE loading and record the pre-load
                // fingerprints. Scanning after the load raced an
                // external edit landing between load and scan: the new
                // file was fingerprinted as if loaded, and every later
                // lifecycle reload skipped it. With the pre-load scan,
                // an edit during the load differs on the next scan and
                // forces a reload.
                val fingerprintsBeforeLoad = currentConfigurationFingerprints(previous)
                if (canSkipUnchangedLoad &&
                    fingerprintsBeforeLoad == loadedFingerprints
                ) {
                    Triple(previous, true, true) to fingerprintsBeforeLoad
                } else {
                    val configuration = configurationForCurrentMode(selectHome)
                    Triple(
                        configuration,
                        homeConfigStore.hasSameSerializedConfiguration(configuration, previous),
                        homeConfigStore.hasSameStaticConfiguration(configuration, previous),
                    ) to fingerprintsBeforeLoad
                }
            }
            mainHandler.post {
                isConfigurationReloadPending = false
                if (isDestroyed || isFinishing) return@post
                if (homeConfiguration !== previous || isWidgetDropPending ||
                    pendingPageSelectionSaves > 0 || activeWidgetMove != null
                ) {
                    hasPendingRenderingAssetChange = hasPendingRenderingAssetChange || refreshAssets
                    hasDeferredConfigurationReload = false
                    scheduleConfigurationReload()
                    return@post
                }
                result.fold(
                    onSuccess = { (loaded, fingerprintsBeforeLoad) ->
                        val (configuration, same, sameStatic) = loaded
                        try {
                            applyReloadedConfiguration(
                                configuration = configuration,
                                previousConfiguration = previous,
                                shouldRefreshRenderingAssets = refreshAssets,
                                hasSameConfiguration = same,
                                hasSameStaticConfiguration = sameStatic,
                            )
                            if (!isSafeMode && homeConfiguration === configuration) {
                                lastLoadedConfigurationFingerprints =
                                    fingerprintsBeforeLoad
                            }
                        } catch (exception: HomeConfigException) {
                            rejectConfigurationReload(exception, showFatalError)
                        }
                    },
                    onFailure = { exception ->
                        rejectConfigurationReload(exception, showFatalError)
                    },
                )
                if (hasDeferredConfigurationReload) {
                    hasDeferredConfigurationReload = false
                    scheduleConfigurationReload()
                }
                if (isActivityStarted) startLauncherServicesAfterFirstFrame()
            }
        }
    }

    /**
     * Records watched-tree fingerprints after an own save, so the next
     * lifecycle reload can skip when nothing changed. The scan runs on
     * the poll executor and only lands while [configuration] is still
     * live and no watched file is newer than the save: a file edited
     * after the save must not be fingerprinted as saved. (Reloads scan
     * before loading instead; see reloadConfiguration.)
     */
    internal fun refreshLoadedConfigurationFingerprints(configuration: HomeConfiguration) {
        if (isSafeMode) {
            return
        }
        val savedAtMilliseconds = System.currentTimeMillis()
        configurationPollExecutor.execute {
            val fingerprints = currentConfigurationFingerprints(configuration)
            val editedAfterSave = fingerprints.values.any { directory ->
                directory.split(FINGERPRINT_ENTRY_SEPARATOR).any { entry ->
                    entry.substringAfterLast(':').toLongOrNull()
                        ?.let { modified -> modified > savedAtMilliseconds } == true
                }
            }
            mainHandler.post {
                if (homeConfiguration === configuration) {
                    lastLoadedConfigurationFingerprints =
                        if (editedAfterSave) null else fingerprints
                }
            }
        }
    }

    private fun applyReloadedConfiguration(
        configuration: HomeConfiguration,
        previousConfiguration: HomeConfiguration?,
        shouldRefreshRenderingAssets: Boolean,
        hasSameConfiguration: Boolean,
        hasSameStaticConfiguration: Boolean,
    ) {
        val needsHomeSurface = renderedHomeConfiguration == null
        isConfigurationErrorVisible = false
        if (!isSafeMode &&
            (lastGoodFallbackActive || DikcizLastGoodGuard.isActive)
        ) {
            // Clean live load: the fallback (this instance's, or a
            // destroyed predecessor's guard) ends here.
            lastGoodFallbackActive = false
            lastGoodFallbackError = null
            setEditingControlsEnabled(true)
        }
        if (hasSameConfiguration && !needsHomeSurface) {
            if (shouldRefreshRenderingAssets) {
                refreshRenderingAssets()
                return
            }
            dikcizLogger.debug(EVENT_CONFIGURATION_RELOAD_UNCHANGED)
            return
        }
        dikcizLogger.configure(configuration.logging)
        if (hasSameStaticConfiguration && !needsHomeSurface) {
            val previous = checkNotNull(previousConfiguration)
            homeConfiguration = configuration
            deliverHtmlWidgetStateUpdates(previous, configuration)
            replaceConfigurationObservers(configuration)
            if (shouldRefreshRenderingAssets) {
                refreshRenderingAssets()
                return
            }
            dikcizLogger.debug(EVENT_CONFIGURATION_RUNTIME_STATE_APPLIED)
            return
        }
        previousConfiguration?.let { previous ->
            cleanupRemovedProviderWidgets(previous, configuration)
            if (!isSafeMode) {
                runCatching { homeConfigStore.journalExternalEdit(previous, configuration) }
                    .onFailure { exception ->
                        dikcizLogger.warn(
                            EVENT_CONFIGURATION_SAVE_FAILED,
                            mapOf(
                                FIELD_ERROR_CLASS to
                                    exception::class.java.simpleName,
                            ),
                        )
                    }
            }
        }
        homeConfiguration = configuration
        DikcizRuntimeState.publishSelection(configuration.selectedPageID, configuration.homePageID)
        syncAutomationService(configuration)
        if (configurationFileObservers.isNotEmpty()) {
            replaceConfigurationObservers(configuration)
        }
        dikcizLogger.info(
            EVENT_CONFIGURATION_RELOAD_COMPLETED,
            mapOf(
                FIELD_PAGE_COUNT to configuration.pages.size,
                FIELD_SELECTED_PAGE_INDEX to configuration.pages.indexOfFirst {
                    it.id == configuration.selectedPageID
                },
            ),
        )
        renderConfiguration(refreshAssets = shouldRefreshRenderingAssets)
        if (!isSafeMode && !lastGoodFallbackActive) {
            // Provenance: snapshot only a clean load that has
            // rendered for the user (first frame), on a background
            // executor. Background/MCP writes never reach here.
            val rendered = configuration
            window.decorView.postOnAnimation {
                lifecycleExecutor.execute {
                    homeConfigStore.recordRenderedLastGood(rendered)
                }
            }
        }
    }

    private fun rejectConfigurationReload(exception: Throwable, showFatalError: Boolean) {
        dikcizLogger.warn(
            EVENT_CONFIGURATION_RELOAD_REJECTED,
            mapOf(
                FIELD_ERROR_CLASS to exception::class.java.simpleName,
                FIELD_ERROR_SUMMARY to exception.message.orEmpty(),
                FIELD_FATAL_ON_FAILURE to showFatalError,
            ),
        )
        if (lastGoodFallbackActive) {
            // Retry from the last-good banner failed again: stay on
            // the working snapshot and re-offer the actions.
            val failure = exception as? HomeConfigException
                ?: HomeConfigException("Configuration reload failed")
            lastGoodFallbackError = failure
            Toast.makeText(
                this,
                DikcizUserErrors.twoLayer(failure, "Configuration update failed")
                    .headline,
                Toast.LENGTH_LONG,
            ).show()
            showLastGoodBanner(failure)
            return
        }
        if (homeConfiguration == null || showFatalError) {
            // The error surface replaces the home; a recreated
            // instance must not seed the configuration that just
            // failed validation back onto the screen.
            DikcizHomeProcessCache.process.invalidateConfiguration()
            val failure = exception as? HomeConfigException
                ?: HomeConfigException("Configuration reload failed")
            showConfigurationError(failure)
            if (!isSafeMode) {
                tryBootLastGoodFallback(failure)
            }
            return
        }
        Toast.makeText(
                this,
                DikcizUserErrors.message(exception, "Configuration update failed"),
                Toast.LENGTH_LONG,
            ).show()
    }

    /**
     * P1-T3: when the live tree fails to load, boot the
     * tree-complete last-good snapshot in read-only banner mode
     * instead of leaving the owner on a dead-end panel. The fatal
     * panel is already showing; if a valid snapshot exists it is
     * swapped in asynchronously, and the file observer keeps
     * retrying the live tree automatically.
     */
    private fun tryBootLastGoodFallback(failure: HomeConfigException) {
        lifecycleExecutor.execute {
            val lastGood = homeConfigStore.readLastGoodConfiguration()
                ?: return@execute
            mainHandler.post {
                if (isDestroyed || isFinishing || !isConfigurationErrorVisible) {
                    return@post
                }
                lastGoodFallbackActive = true
                lastGoodFallbackError = failure
                isConfigurationErrorVisible = false
                homeConfiguration = lastGood
                dikcizLogger.configure(lastGood.logging)
                DikcizRuntimeState.publishSelection(
                    lastGood.selectedPageID,
                    lastGood.homePageID,
                )
                renderConfiguration()
                setEditingControlsEnabled(false)
                startConfigurationErrorObserver()
                dikcizLogger.warn(
                    "last_good_fallback_booted",
                    mapOf(FIELD_PAGE_COUNT to lastGood.pages.size),
                )
                showLastGoodBanner(failure)
            }
        }
    }

    internal fun showLastGoodBanner(failure: HomeConfigException) {
        val message = DikcizUserErrors.twoLayer(
            failure,
            "Configuration update failed",
        )
        val dialog = DikcizDialogs.builder(this)
            .setTitle(R.string.dikciz_last_good_title)
            .setMessage(
                getString(R.string.dikciz_last_good_body) +
                    "\n\n" + message.nextStep,
            )
            .setPositiveButton(R.string.dikciz_last_good_keep) { _, _ ->
                keepLastGoodPermanently()
            }
            .setNegativeButton(R.string.dikciz_error_retry) { _, _ ->
                reloadConfiguration(true)
            }
            .setNeutralButton(R.string.dikciz_error_details) { _, _ ->
                DikcizDialogs.builder(this)
                    .setTitle(R.string.dikciz_error_details)
                    .setMessage(
                        homeConfigStore.configurationFile.absolutePath +
                            "\n\n" + message.technicalDetail,
                    )
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            }
            .create()
        showActiveDialog(dialog, onShown = { publishAutomationUIRendered() })
    }

    private fun keepLastGoodPermanently() {
        lifecycleExecutor.execute {
            val result = runCatching {
                homeConfigStore.keepLastGoodPermanently(
                    DikcizUndoContext.fromActor(
                        DikcizActor.ownerUi("lastGoodRecovery"),
                        "lastGoodRestore",
                        summary = "Keep last working home permanently",
                        allowWithoutUndo = true,
                    ),
                )
            }
            mainHandler.post {
                if (isDestroyed || isFinishing) return@post
                result.onSuccess {
                    Toast.makeText(
                        this,
                        R.string.dikciz_last_good_kept,
                        Toast.LENGTH_LONG,
                    ).show()
                    reloadConfiguration(true)
                }.onFailure { error ->
                    Toast.makeText(
                        this,
                        DikcizUserErrors.message(
                            error,
                            "Could not keep the working version",
                        ),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    /** Fatal-panel Retry button: reload the live tree now. */
    internal fun retryConfigurationLoad() {
        reloadConfiguration(true)
    }

    private fun refreshRenderingAssets() {
        val configuration = homeConfiguration ?: return
        renderConfiguration(refreshAssets = true)
        dikcizLogger.info(
            EVENT_CONFIGURATION_ASSETS_RELOADED,
            mapOf(
                FIELD_SELECTED_PAGE_ID to configuration.selectedPageID,
                FIELD_THEME_ID to configuration.selectedThemeID.orEmpty(),
            ),
        )
    }

    // detekt: boundary - any backup/undo recovery failure is logged and converts to HomeConfigException with cause; configuration is not loaded
    @Suppress("TooGenericExceptionCaught")
    private fun configurationForCurrentMode(selectHome: Boolean): HomeConfiguration {
        try {
            DikcizBackups.recover(applicationContext)
        } catch (exception: Exception) {
            dikcizLogger.error("backup_recovery_failed", mapOf("error_class" to exception.javaClass.simpleName))
            throw HomeConfigException("Restore recovery needs attention. Current configuration has not been loaded.", cause = exception)
        }
        if (homeConfigStore.hasSharedStorageAccess()) {
            try {
                homeConfigStore.recoverUndoJournal()?.let { notice ->
                    dikcizLogger.warn("undo_recovery", mapOf("notice" to notice))
                }
            } catch (exception: Exception) {
                dikcizLogger.error(
                    "undo_recovery_failed",
                    mapOf("error_class" to exception.javaClass.simpleName),
                )
                throw HomeConfigException(
                    "Undo journal recovery needs attention. Current configuration has not been loaded.",
                    cause = exception,
                )
            }
        }
        val configuration = if (isSafeMode) {
            safeModeConfiguration(homeConfigStore.loadBundledConfiguration())
        } else {
            homeConfigStore.loadOrCreate()
        }
        if (!selectHome) {
            return configuration
        }
        val targetPageID = dikcizHomeReturnTargetPageID(
            mode = DikcizHomeReturnPageMode
                .fromRememberLastPage(
                    configuration.chrome.rememberLastPage,
                ),
            selectedPageID = configuration.selectedPageID,
            homePageID = configuration.homePageID,
            pageIDs = configuration.pages.map { it.id },
        ) ?: return configuration
        val homeSelection =
            configuration.copy(selectedPageID = targetPageID)
        persistDefaultHomePageSelection(homeSelection)
        return homeSelection
    }

    /**
     * Records the Home-intent page selection in the public manifest.
     *
     * The selection would otherwise live only in memory, so the next process
     * start would reload the previously selected page and reopen there. Safe
     * mode never writes, and a failed write still leaves the home page
     * rendered for this start.
     */
    private fun persistDefaultHomePageSelection(configuration: HomeConfiguration) {
        DikcizRuntimeState.publishSelection(
            configuration.selectedPageID, configuration.homePageID,
        )
        if (isSafeMode) {
            return
        }
        try {
            homeConfigStore.saveSelectedPage(configuration)
        } catch (exception: HomeConfigException) {
            dikcizLogger.warn(
                EVENT_CONFIGURATION_SAVE_FAILED,
                mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
            )
        }
    }

    private fun isDefaultHomeLauncher(): Boolean {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return packageManager.resolveActivity(home, NO_PACKAGE_FLAGS)
            ?.activityInfo?.packageName == packageName
    }

    private fun isLauncherHomeIntent(): Boolean {
        return intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)
    }

    private fun safeModeConfiguration(configuration: HomeConfiguration): HomeConfiguration {
        val homePage = configuration.pages.first { page -> page.id == configuration.homePageID }
        return configuration.copy(selectedPageID = homePage.id, pages = listOf(homePage))
    }

    internal fun renderConfiguration(refreshAssets: Boolean = false) {
        val configuration = homeConfiguration ?: return
        DikcizRuntimeState.publishProfile(
            DikcizProfiles.activeProfile(configuration).id,
        )
        val selectedPage = configuration.selectedPage() ?: return
        val previous = renderedHomeConfiguration
        val replaceSurfaces = refreshAssets || previous == null ||
            previous.nativeGrid != configuration.nativeGrid ||
            previous.styleDefaults != configuration.styleDefaults ||
            previous.selectedThemeID != configuration.selectedThemeID
        if (replaceSurfaces) {
            dikcizStyleRenderer.clearTypefaceCache()
            activeTheme = resolveActiveTheme(configuration)
        }
        activeDialog?.dismiss()
        activeDialog = null
        settingsBackStack.clear()
        dismissWidgetEditActions()
        pendingHtmlContentFits.clear()
        clearWidgetResizeState()
        activeWidgetMove?.let(::cancelWidgetMove)
        activeWidgetMove = null
        widgetContainer.dropPreviewCell = null
        widgetContainer.isGridGuideVisible = false
        clearPendingWidgetMove()
        if (replaceSurfaces) clearCachedPageCanvases() else reconcileCachedPageCanvases(configuration)
        renderedHomeConfiguration = configuration
        val selectedPageIndex = configuration.pages.indexOf(selectedPage)
        dikcizLogger.debug(
            EVENT_HOME_RENDERED,
            mapOf(
                FIELD_PAGE_COUNT to configuration.pages.size,
                FIELD_SELECTED_PAGE_INDEX to selectedPageIndex,
                FIELD_WIDGET_COUNT to selectedPage.widgets.size,
            ),
        )
        automationViews.clear()
        providerAutomationViews.clear()
        configureSafeModeControls()
        renderQuarantineBanner(configuration)
        renderAgentCards()
        configurePageIndicators(configuration, selectedPage)
        if (replaceSurfaces || previous?.launcherBackground != configuration.launcherBackground) {
            applyLauncherBackground(
                configuration.launcherBackground ?: DikcizLauncherBackground(),
                explicit = configuration.launcherBackground != null,
            )
        }
        registerAutomationView(SEMANTIC_ID_HORIZONTAL_PAGE_INDICATOR, horizontalPageIndicator)
        registerAutomationView(SEMANTIC_ID_VERTICAL_PAGE_INDICATOR, verticalPageIndicator)
        registerAutomationView(SEMANTIC_ID_PAGE_SCROLL, pageScrollView)
        showCachedPage(configuration, selectedPage)
        refreshDock()
        scheduleNeighborPageCache()
    }

    /**
     * Native agent-card surface (T2): structured plain-text cards,
     * never HTML. Safe mode hides cards entirely so they cannot become
     * a mutation path during recovery. Actions are the stored
     * allowlist, revalidated in DikcizAgentCards.ownerAct at tap time.
     */
    private fun renderAgentCards() {
        renderAgentCardsNow()
        // A GONE container may never lay out again, so its layout
        // listener alone cannot clear stale bounds; publish here
        // too. For a visible container this republishes the
        // pre-layout rectangle (correct for the frame still on
        // screen) and the layout listener then publishes the exact
        // new bounds during layout, before that frame draws.
        publishAgentCardBounds()
        scheduleAgentCardTimer()
    }

    /**
     * Publishes the agent-card container's screen bounds for
     * screenshot masking and card gesture gating in the
     * accessibility layer, mirroring [publishDockBounds]. Hidden
     * or zero-size containers publish null.
     */
    private fun publishAgentCardBounds() {
        if (!::agentCardsContainer.isInitialized) {
            DikcizAccessibilityAutomation.publishAgentCardBounds(null)
            return
        }
        val location = IntArray(2)
        agentCardsContainer.getLocationOnScreen(location)
        val bounds = dikcizAgentCardBoundsToPublish(
            visible = agentCardsContainer.visibility == View.VISIBLE,
            width = agentCardsContainer.width,
            height = agentCardsContainer.height,
            locationX = location[0],
            locationY = location[1],
        )
        DikcizAccessibilityAutomation.publishAgentCardBounds(
            bounds?.let { Rect(it[0], it[1], it[2], it[3]) },
        )
    }

    /**
     * Re-render when the visible set changes on its own (expiry,
     * snooze end, quiet-hours boundary) instead of leaving expired
     * cards up or snoozed cards down until an unrelated render.
     */
    private fun scheduleAgentCardTimer() {
        mainHandler.removeCallbacks(agentCardTimerRunnable)
        if (isFinishing || isDestroyed) return
        val next = DikcizAgentCards.nextTransitionAt(this) ?: return
        val delay = (next - System.currentTimeMillis() + 250L)
            .coerceIn(250L, 24L * 60 * 60 * 1000)
        mainHandler.postDelayed(agentCardTimerRunnable, delay)
    }

    private fun renderAgentCardsNow() {
        if (!::agentCardsContainer.isInitialized) return
        // Deregister every prior card view first: a stale detached
        // button must not stay tappable through automationViews
        // after expiry, dismissal, snooze or re-render.
        automationViews.keys.removeAll {
            DikcizAgentCards.isCardSemanticId(it)
        }
        agentCardSemanticActors.clear()
        // Published card bounds are deliberately not nulled here:
        // the previous frame's cards are still on screen until the
        // next layout/draw, and nulling now would leave them
        // unmasked and gesture-reachable in between. The layout
        // listener (and renderAgentCards for the GONE case)
        // republishes before the new frame draws.
        agentCardsContainer.removeAllViews()
        if (isSafeMode) {
            agentCardsContainer.visibility = View.GONE
            return
        }
        val (cards, hidden) = DikcizAgentCards.visibleCards(this)
        if (cards.isEmpty()) {
            agentCardsContainer.visibility = View.GONE
            return
        }
        agentCardsContainer.visibility = View.VISIBLE
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        for (card in cards) {
            val cardId = card.optString("cardId")
            val container = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(getColor(R.color.dikciz_widget_background))
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = dp(8) }
                contentDescription = card.optString("title")
            }
            registerAutomationView("launcher:agentCard:$cardId", container)
            agentCardSemanticActors["launcher:agentCard:$cardId"] =
                card.optString("actor")
            container.addView(TextView(this).apply {
                text = card.optString("title")
                setTextColor(getColor(R.color.dikciz_foreground))
                textSize = 16f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            })
            val body = card.optString("body")
            if (body.isNotEmpty()) {
                container.addView(TextView(this).apply {
                    text = body
                    setTextColor(getColor(R.color.dikciz_foreground))
                    textSize = 14f
                })
            }
            container.addView(TextView(this).apply {
                text = "${card.optString("kind")} · ${card.optString("priority")} · " +
                    card.optString("actor")
                setTextColor(getColor(R.color.dikciz_foreground))
                textSize = 12f
            })
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            val actions = card.optJSONArray("actions") ?: org.json.JSONArray()
            val declared = (0 until actions.length())
                .map { actions.getJSONObject(it) }
            val buttons = declared.ifEmpty {
                listOf(
                    org.json.JSONObject().put("actionId", "dismiss")
                        .put("kind", "dismiss").put("label", "Dismiss"),
                    org.json.JSONObject().put("actionId", "snooze")
                        .put("kind", "snooze").put("label", "Snooze"),
                )
            }
            for (action in buttons) {
                val actionId = action.optString("actionId")
                // Real owner touch only: the button arms on a
                // qualifying physical touch-down and the click is
                // honoured only with that arm still fresh. Semantic
                // tap (performClick), verifiedAction, accessibility
                // clicks and keyboard activation have no arm and are
                // ignored, so a posting agent cannot approve its
                // own card through any automation path.
                var armedDownTime = -1L
                val button = Button(this).apply {
                    text = action.optString("label", actionId)
                    minHeight = dp(48)
                    contentDescription =
                        "${action.optString("label", actionId)}: ${card.optString("title")}"
                    setOnTouchListener { view, event ->
                        val pointer = event.actionIndex
                        val qualifies = DikcizAgentCards.isRealOwnerTouch(
                            action = event.actionMasked,
                            toolType = event.getToolType(pointer),
                            deviceId = event.deviceId,
                            source = event.source,
                            downTime = event.downTime,
                            eventTime = event.eventTime,
                            x = event.getX(pointer),
                            y = event.getY(pointer),
                            width = view.width,
                            height = view.height,
                        )
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN ->
                                armedDownTime =
                                    if (qualifies) event.downTime else -1L
                            MotionEvent.ACTION_UP -> {
                                if (!qualifies ||
                                    armedDownTime != event.downTime
                                ) {
                                    armedDownTime = -1L
                                }
                            }
                            MotionEvent.ACTION_CANCEL ->
                                armedDownTime = -1L
                        }
                        false
                    }
                    setOnClickListener {
                        val armed = armedDownTime
                        armedDownTime = -1L
                        if (armed < 0L ||
                            SystemClock.uptimeMillis() - armed > 10_000L
                        ) {
                            return@setOnClickListener
                        }
                        onAgentCardAction(cardId, actionId)
                    }
                }
                registerAutomationView(
                    "launcher:agentCard:$cardId:action:$actionId", button,
                )
                agentCardSemanticActors[
                    "launcher:agentCard:$cardId:action:$actionId"
                ] = card.optString("actor")
                row.addView(button)
            }
            container.addView(row)
            agentCardsContainer.addView(container)
        }
        if (hidden > 0) {
            agentCardsContainer.addView(TextView(this).apply {
                text = "+$hidden more agent cards"
                setTextColor(getColor(R.color.dikciz_foreground))
                textSize = 12f
            })
        }
        // Bounds publish from the container's layout-change
        // listener (before draw) and from renderAgentCards; no
        // post{} publish, which landed a render behind the cards
        // it was meant to mask.
    }

    private fun onAgentCardAction(cardId: String, actionId: String) {
        if (isSafeMode) return
        val action = DikcizAgentCards.ownerAct(this, cardId, actionId) ?: return
        // T5: agent-authored card actions pass policy as ownerUi.
        val policyType = when (action.optString("kind")) {
            "openPage" -> "selectPage"
            "launchApp" -> "launchApp"
            "openUrl" -> "intent"
            "openMuse" -> DikcizBridges.TYPE_MUSE_OPEN
            else -> null
        }
        if (policyType != null) {
            try {
                DikcizPolicy.requireCommandTarget(
                    DikcizActor.ownerUi("agentCard"),
                    policyType,
                    JSONObject()
                        .put("pageId", action.optString("pageId"))
                        .put("component", action.optString("component"))
                        .put("action", "android.intent.action.VIEW"),
                    safeMode = isSafeMode,
                    executionId = DikcizActorPipeline.newExecutionId(),
                )
            } catch (exception: DikcizAutomationRequestException) {
                Toast.makeText(
                    this, DikcizUserErrors.message(exception, "Blocked by policy"),
                    Toast.LENGTH_SHORT,
                ).show()
                return
            }
        }
        when (action.optString("kind")) {
            "openPage" -> {
                val pageId = action.optString("pageId")
                val configuration = homeConfiguration
                if (configuration?.pages?.any { it.id == pageId } == true) {
                    selectPage(pageId)
                } else {
                    Toast.makeText(
                        this, R.string.dikciz_unavailable_app, Toast.LENGTH_SHORT,
                    ).show()
                }
            }
            "launchApp" -> {
                val component = ComponentName.unflattenFromString(
                    action.optString("component"),
                )
                // Only currently launchable entries: a card cannot
                // reach an arbitrary exported activity.
                if (component == null ||
                    launchableApps().none { it.component == component } ||
                    !launchExplicitComponent(component)
                ) {
                    Toast.makeText(
                        this, R.string.dikciz_unavailable_app, Toast.LENGTH_SHORT,
                    ).show()
                }
            }
            "openMuse" -> {
                val text = action.optString("text").ifEmpty { null }
                // B5 lineage: the card author's dormant status
                // rides the owner tap; a suspended author cannot
                // launder museOpen through a pre-posted card.
                val authorLabel = action.optString("cardActor")
                val tokenCreatedAt = DikcizRemoteAccessAuth.holdersOf(
                    this, setOf("command.museOpen"),
                ).firstOrNull { it.id == authorLabel }?.createdAt
                val lineageActor = DikcizActor(
                    DikcizActorKind.OwnerUi, "agentCard",
                    origin = DikcizBridges.cardAuthorActor(
                        authorLabel, tokenCreatedAt,
                    ),
                )
                val opened = runCatching {
                    DikcizBridgeCommands.openMuse(
                        this,
                        if (text == null) "launch" else "shareText",
                        text,
                        requireBridge = true,
                        actor = lineageActor,
                    )
                }
                if (opened.isFailure) {
                    Toast.makeText(
                        this,
                        opened.exceptionOrNull()?.message
                            ?: "Muse bridge unavailable",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
            "openUrl" -> {
                val url = action.optString("url")
                if (url.startsWith("https://")) {
                    runCatching {
                        startTrackedActivity(
                            Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)),
                        )
                    }.onFailure { exception ->
                        Toast.makeText(
                            this,
                            DikcizUserErrors.message(exception, "Opening link failed"),
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }
            }
        }
        renderAgentCards()
    }

    internal fun createCachedPageCanvas(
        configuration: HomeConfiguration,
        page: HomePage,
    ): DikcizPageGridLayout {
        val pageCanvas = DikcizPageGridLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            grid = configuration.nativeGrid
            visibility = View.INVISIBLE
        }
        configurePageCanvas(pageCanvas)
        val pageViews = mutableMapOf<String, View>()
        pageAutomationViewCapture = pageViews
        pageBeingBuilt = page
        try {
            if (page.widgets.isEmpty()) {
                pageCanvas.addView(createEmptyPageView(page))
            } else {
                page.widgetsInPageOrder().forEach { widget ->
                    pageCanvas.addView(
                        createWidgetView(
                            widget = widget,
                            isPageLocked = page.locked,
                        ),
                    )
                }
            }
            pageCanvas.setOnLongClickListener {
                if (page.locked || isSafeMode || lastGoodFallbackActive) {
                    return@setOnLongClickListener false
                }
                showPageMenu(page)
                true
            }
        } finally {
            pageBeingBuilt = null
            pageAutomationViewCapture = null
        }
        pageCanvasHost.addView(pageCanvas)
        cachedPageCanvases[page.id] = pageCanvas
        cachedPageAutomationViews[page.id] = pageViews
        cachedPageModels[page.id] = page
        return pageCanvas
    }

    private fun clearCachedPageCanvases() {
        pageCanvasHost.removeAllViews()
        cachedPageCanvases.clear()
        cachedPageAutomationViews.clear()
        cachedPageModels.clear()
        pruneSuggestionsWidgetViews()
        registerSuggestionAutomationViews()
    }

    private fun reconcileCachedPageCanvases(configuration: HomeConfiguration) {
        cachedPageCanvases.keys.toList().forEach { pageID ->
            val previous = cachedPageModels[pageID] ?: return@forEach
            val page = configuration.pages.firstOrNull { it.id == pageID }
            if (page == null || page.position != previous.position || page.locked != previous.locked ||
                page.widgets.isEmpty() != previous.widgets.isEmpty()
            ) {
                cachedPageAutomationViews.remove(pageID)
                cachedPageModels.remove(pageID)
                cachedPageCanvases.remove(pageID)?.let(pageCanvasHost::removeView)
                return@forEach
            }
            val canvas = cachedPageCanvases.getValue(pageID)
            val views = cachedPageAutomationViews.getValue(pageID).toMutableMap()
            previous.widgets.forEach widgetLoop@ { oldWidget ->
                val current = page.findWidget(oldWidget.id)
                val frame = views[widgetSemanticID(oldWidget.id)] ?: return@widgetLoop
                if (current != null && canReuseWidgetSurface(oldWidget, current)) {
                    if (oldWidget.cell != current.cell) {
                        (frame.layoutParams as DikcizPageGridLayout.LayoutParams).cell = current.cell
                        frame.translationX = NO_TRANSLATION_X
                        frame.translationY = NO_TRANSLATION_Y
                        frame.requestLayout()
                    }
                } else {
                    views.entries.removeAll { (_, view) -> viewBelongsToWidget(view, frame) }
                    canvas.removeView(frame)
                }
            }
            pageBeingBuilt = page
            pageAutomationViewCapture = views
            try {
                page.widgetsInPageOrder().forEach { widget ->
                    if (!views.containsKey(widgetSemanticID(widget.id))) {
                        canvas.addView(createWidgetView(widget, page.locked))
                    }
                }
                canvas.setOnLongClickListener {
                    if (page.locked || isSafeMode || lastGoodFallbackActive) false else {
                        showPageMenu(page)
                        true
                    }
                }
            } finally {
                pageBeingBuilt = null
                pageAutomationViewCapture = null
            }
            cachedPageAutomationViews[pageID] = views
            cachedPageModels[pageID] = page
            refreshCachedHtmlWidgets(page, canvas)
        }
        // Reconcile may have removed/resized suggestion widgets:
        // prune dead views and rebind at current capacity now,
        // not on the next async dock refresh.
        bindSuggestionsWidgets()
        bindCategoriesWidgets()
    }

    private fun canReuseWidgetSurface(previous: HomeWidget, current: HomeWidget): Boolean {
        val comparable = if (previous is HtmlHomeWidget && current is HtmlHomeWidget) {
            current.copy(cell = previous.cell, state = previous.state, itemStates = previous.itemStates)
        } else {
            current.withCell(previous.cell)
        }
        return previous == comparable
    }

    private fun viewBelongsToWidget(view: View, frame: View): Boolean {
        var ancestor: View? = view
        while (ancestor != null) {
            if (ancestor === frame) return true
            ancestor = ancestor.parent as? View
        }
        return false
    }

    private fun scheduleNeighborPageCache() {
        mainHandler.removeCallbacks(cacheNeighborPageRunnable)
        mainHandler.postDelayed(cacheNeighborPageRunnable, PAGE_TRANSITION_DURATION_MILLISECONDS)
    }

    private fun cacheNextNeighborPage() {
        if (!isActivityStarted || isFinishing || isDestroyed) return
        val configuration = homeConfiguration ?: return
        val selectedPage = configuration.selectedPage() ?: return
        if (activeWidgetMove != null || pendingWidgetMove != null || activeWidgetResize != null ||
            activeWidgetEdit != null || isWidgetDropPending
        ) {
            scheduleNeighborPageCache()
            return
        }
        val neighbors = pageSelectionNeighbors(configuration, selectedPage)
        val page = neighbors.firstOrNull { !cachedPageCanvases.containsKey(it.id) } ?: return
        val protectedPageIDs = (neighbors.map(HomePage::id) + selectedPage.id).toSet()
        trimCachedPageCanvases(protectedPageIDs)
        createCachedPageCanvas(configuration, page)
        scheduleNeighborPageCache()
    }

    private fun trimCachedPageCanvases(protectedPageIDs: Set<String>) {
        while (cachedPageCanvases.size >= PAGE_CACHE_MAXIMUM_COUNT) {
            val pageID = cachedPageCanvases.keys.firstOrNull { pageID ->
                pageID !in protectedPageIDs
            } ?: return
            cachedPageAutomationViews.remove(pageID)
            cachedPageModels.remove(pageID)
            cachedPageCanvases.remove(pageID)?.let(pageCanvasHost::removeView)
        }
        pruneSuggestionsWidgetViews()
        registerSuggestionAutomationViews()
    }

    private fun pageSelectionNeighbors(
        configuration: HomeConfiguration,
        selectedPage: HomePage,
    ): List<HomePage> {
        val columns = configuration.pagesByColumn()
        val selectedColumnIndex = configuration.columnIndex(selectedPage)
        val rows = configuration.pagesInColumn(selectedPage.position.column)
        val selectedRowIndex = configuration.rowIndex(selectedPage)
        return listOfNotNull(
            columns.getOrNull(selectedColumnIndex - PAGE_CACHE_NEIGHBOR_OFFSET)
                ?.minByOrNull { page -> abs(page.position.row - selectedPage.position.row) },
            columns.getOrNull(selectedColumnIndex + PAGE_CACHE_NEIGHBOR_OFFSET)
                ?.minByOrNull { page -> abs(page.position.row - selectedPage.position.row) },
            rows.getOrNull(selectedRowIndex - PAGE_CACHE_NEIGHBOR_OFFSET),
            rows.getOrNull(selectedRowIndex + PAGE_CACHE_NEIGHBOR_OFFSET),
        )
            .filter { page -> page.id != selectedPage.id }
            .distinctBy(HomePage::id)
    }

    internal fun refreshCachedHtmlWidgets(
        page: HomePage,
        pageCanvas: DikcizPageGridLayout,
    ) {
        val widgets = page.widgets
            .filterIsInstance<HtmlHomeWidget>()
            .associateBy(HtmlHomeWidget::id)
        pageCanvas.collectHtmlWidgetViews().forEach { widgetView ->
            val widget = widgets[widgetView.widgetID()] ?: return@forEach
            widgetView.deliverState(widget.state)
            widgetView.deliverItemStates(widget.itemStates)
            if (widget.heightMode == HtmlWidgetHeightMode.Content) {
                widgetView.requestContentHeight()
            }
        }
    }

    /**
     * The home surface is transparent over the system wallpaper by
     * default. Only an explicit configuration background paints it: a
     * custom wallpaper file renders in the wallpaper layer, and an
     * explicit colour (no wallpaper file) paints content and window.
     * Theme background colours never paint the home surface; they
     * belong to sheets, dialogs and widgets.
     */
    internal fun applyLauncherBackground(
        background: DikcizLauncherBackground,
        explicit: Boolean = false,
    ) {
        configurePageCanvas(widgetContainer)
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        launcherContent.setBackgroundColor(Color.TRANSPARENT)
        val wallpaper = background.wallpaper
        if (wallpaper == null) {
            launcherWallpaper.setImageDrawable(null)
            launcherWallpaper.visibility = View.GONE
            if (explicit) {
                val color = Color.parseColor(background.color)
                window.setBackgroundDrawable(ColorDrawable(color))
                launcherContent.setBackgroundColor(color)
            }
            return
        }
        val wallpaperFile = File(homeConfigStore.wallpaperDirectory, wallpaper)
        val bitmap = loadLauncherWallpaper(wallpaperFile)
        if (bitmap == null) {
            launcherWallpaper.setImageDrawable(null)
            launcherWallpaper.visibility = View.GONE
            dikcizLogger.warn(
                EVENT_LAUNCHER_WALLPAPER_FALLBACK,
                mapOf(FIELD_REASON to REASON_WALLPAPER_UNAVAILABLE),
            )
            return
        }
        launcherWallpaper.setImageBitmap(bitmap)
        launcherWallpaper.visibility = View.VISIBLE
        dikcizLogger.debug(EVENT_LAUNCHER_BACKGROUND_RENDERED)
    }

    private fun configurePageCanvas(pageCanvas: DikcizPageGridLayout) {
        pageCanvas.background = null
        val pageEdgeInsetPixels = densityPixels(PAGE_CONTENT_EDGE_INSET_DP)
        pageCanvas.setPadding(
            pageEdgeInsetPixels,
            pageEdgeInsetPixels,
            pageEdgeInsetPixels,
            pageEdgeInsetPixels,
        )
        val pageLayoutParameters = pageCanvas.layoutParams as ViewGroup.MarginLayoutParams
        pageLayoutParameters.setMargins(NO_PADDING, NO_PADDING, NO_PADDING, NO_PADDING)
        pageCanvas.layoutParams = pageLayoutParameters
    }

    private fun loadLauncherWallpaper(file: File): Bitmap? {
        if (!file.isFile) {
            return null
        }
        // Decoding the wallpaper on the main thread on every background
        // application was part of the home-return lag; reuse the decoded
        // bitmap until the file itself changes.
        val cacheKey = "${file.absolutePath}:${file.length()}:${file.lastModified()}"
        if (cacheKey == cachedWallpaperKey) {
            return cachedWallpaperBitmap
        }
        val bitmap = decodeLauncherWallpaper(file)
        // Only cache when the file did not change under the decode;
        // otherwise the next application would serve the stale bitmap
        // under the new file's key.
        if ("${file.absolutePath}:${file.length()}:${file.lastModified()}" == cacheKey) {
            cachedWallpaperKey = cacheKey
            cachedWallpaperBitmap = bitmap
        }
        return bitmap
    }

    private fun decodeLauncherWallpaper(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (
            bounds.outWidth <= NO_DIMENSION ||
            bounds.outHeight <= NO_DIMENSION ||
            maxOf(bounds.outWidth, bounds.outHeight) > MAXIMUM_WALLPAPER_DIMENSION_PIXELS
        ) {
            return null
        }
        val sampleSize = generateWallpaperSampleSize(bounds.outWidth, bounds.outHeight)
        return BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sampleSize },
        )
    }

    private fun generateWallpaperSampleSize(width: Int, height: Int): Int {
        var sampleSize = INITIAL_WALLPAPER_SAMPLE_SIZE
        while (maxOf(width / sampleSize, height / sampleSize) > MAXIMUM_WALLPAPER_DECODE_DIMENSION_PIXELS) {
            sampleSize *= WALLPAPER_SAMPLE_SIZE_MULTIPLIER
        }
        return sampleSize
    }

    private fun configureSafeModeControls() {
        if (!isSafeMode) {
            safeModeControls.visibility = View.GONE
            return
        }
        safeModeControls.visibility = View.VISIBLE
        safeModeResetButton.setOnClickListener { showResetConfirmation() }
        safeModeExitButton.setOnClickListener { restartInMode(false) }
        registerAutomationView(SEMANTIC_SAFE_MODE_RESET, safeModeResetButton)
        registerAutomationView(SEMANTIC_SAFE_MODE_EXIT, safeModeExitButton)
        dikcizLogger.info(EVENT_SAFE_MODE_RENDERED)
    }

    private fun createEmptyPageView(page: HomePage): LinearLayout {
        return LinearLayout(this).apply {
            layoutParams = DikcizPageGridLayout.LayoutParams(fullPageCell())
            gravity = Gravity.CENTER
            minimumHeight = densityPixels(EMPTY_PAGE_MINIMUM_HEIGHT_DP)
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), standardPadding(), standardPadding(), standardPadding())
            contentDescription = getString(R.string.dikciz_empty_page)
            isClickable = true
            setOnLongClickListener {
                if (page.locked || isSafeMode || lastGoodFallbackActive) {
                    return@setOnLongClickListener false
                }
                showPageMenu(page)
                true
            }
            addView(TextView(this@DikcizHomeActivity).apply {
                text = getString(R.string.dikciz_empty_page)
                setTextColor(getColor(R.color.dikciz_muted_foreground))
                gravity = Gravity.CENTER
            })
        }
    }

    private fun createWidgetView(
        widget: HomeWidget,
        isPageLocked: Boolean,
    ): FrameLayout {
        val isEnabled = widget.enabled
        // P1.5: placeholder suppresses move/resize/edit chrome.
        val isEditingLocked = isSafeMode || lastGoodFallbackActive ||
            isPageLocked || widget.locked ||
            widget is QuarantinedHomeWidget
        val hasMoveGestureZone = !isEditingLocked
        val isContentOwnedSurface = widget is HtmlHomeWidget ||
            widget is AppHomeWidget ||
            widget is AppGroupHomeWidget ||
            widget is ProviderHomeWidget
        // An HTML document is transparent, so its card frame and theme spacing are
        // drawn natively. App tiles and provider views draw their own surface.
        val drawsNativeFrame = !isContentOwnedSurface || widget is HtmlHomeWidget
        val appliesContentPadding = drawsNativeFrame || (widget is AppHomeWidget && widget.style?.padding != null)
        val style = selectedWidgetStyle(widget)
        val frameStyle = dikcizStyleRenderer.resolveWidgetFrameStyle(
            style = style,
            isEnabled = isEnabled,
            defaultCornerRadiusPixels = densityPixels(WIDGET_CORNER_RADIUS_DP).toFloat(),
        )
        return DikcizWidgetFrameLayout(this).apply {
            val widgetFrame = this
            if (widget is AppHomeWidget || widget is AppGroupHomeWidget) {
                // Icon tiles render at lattice-slot geometry
                // even in a narrower legacy cell; the centred
                // overflow into the grid gap must paint.
                clipChildren = false
                clipToPadding = false
            }
            layoutParams = widgetLayoutParams(widget).apply {
                if (drawsNativeFrame) {
                    dikcizStyleRenderer.applyMargins(this, frameStyle)
                }
            }
            alpha = if (isEnabled) ENABLED_WIDGET_ALPHA else DISABLED_WIDGET_ALPHA
            background = if (drawsNativeFrame) dikcizStyleRenderer.createBackground(frameStyle) else null
            contentDescription = if (widget is QuarantinedHomeWidget) {
                quarantinedWidgetDisplayTitle(
                    widget,
                    getString(
                        R.string.frecency_quarantined_widget_title,
                    ),
                ) + ". " + widget.plainHeadline
            } else {
                widget.title
            }
            resizeTouchCapture = { event ->
                !isEditingLocked && shouldCaptureWidgetResizeTouch(this, event)
            }
            setOnLongClickListener {
                if (widget is QuarantinedHomeWidget) {
                    return@setOnLongClickListener false
                }
                if (widget is HtmlHomeWidget) {
                    return@setOnLongClickListener true
                }
                if (widget is AppHomeWidget) {
                    showHomeTileAppMenu(widget, this)
                    return@setOnLongClickListener true
                }
                if (isEditingLocked) {
                    return@setOnLongClickListener false
                }
                showWidgetEditActions(widget, this)
                true
            }
            configureWidgetTapAction(widget, isEditingLocked)
            setOnTouchListener { view, event ->
                val hadResizeGesture = activeWidgetResizeGesture != null
                val handled = handleWidgetResizeTouch(this, event)
                if (
                    handled &&
                    event.actionMasked == MotionEvent.ACTION_UP &&
                    !hadResizeGesture
                ) {
                    view.performClick()
                }
                handled
            }
            val content = LinearLayout(this@DikcizHomeActivity).apply {
                // Categories/suggestions own a scrolling or
                // fitted grid: their content must fill the
                // cell, not wrap it, or the ScrollView inside
                // measures against the whole catalogue height
                // and the visible window lands mid-list
                // (0.84.0 categories page).
                val fillsCell = isContentOwnedSurface ||
                    widget is CategoriesHomeWidget ||
                    widget is SuggestionsHomeWidget
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    if (fillsCell) {
                        FrameLayout.LayoutParams.MATCH_PARENT
                    } else {
                        FrameLayout.LayoutParams.WRAP_CONTENT
                    },
                )
                orientation = LinearLayout.VERTICAL
                if (widget is AppHomeWidget || widget is AppGroupHomeWidget) {
                    gravity = Gravity.CENTER
                    clipChildren = false
                    clipToPadding = false
                }
                setPadding(
                    if (appliesContentPadding) frameStyle.padding.left else NO_PADDING,
                    if (appliesContentPadding) frameStyle.padding.top else NO_PADDING,
                    if (appliesContentPadding) frameStyle.padding.right else NO_PADDING,
                    if (appliesContentPadding) frameStyle.padding.bottom else NO_PADDING,
                )
                when (widget) {
                    is HtmlHomeWidget -> {
                        if (isEnabled) {
                            addHtmlWidgetContent(this, widget, widgetFrame)
                        }
                    }
                    is AppHomeWidget -> addAppWidgetContent(this, widget, style, isEnabled)
                    is AppGroupHomeWidget -> addAppGroupWidgetContent(this, widget, style, isEnabled)
                    is ProviderHomeWidget -> addProviderWidgetContent(this, widget, style, isEnabled)
                    is SuggestionsHomeWidget -> addSuggestionsWidgetContent(
                        this, widget, isEnabled, widgetFrame,
                        isEditingLocked,
                    )
                    is CategoriesHomeWidget -> addCategoriesWidgetContent(
                        this, widget, isEnabled, widgetFrame,
                        isEditingLocked,
                    )
                    is QuarantinedHomeWidget -> addQuarantinedWidgetContent(
                        this, widget, isPageLocked,
                    )
                }
                if (!isEnabled && widget !is QuarantinedHomeWidget) {
                    addView(createDisabledWidgetView())
                }
            }
            addView(content)
            if (hasMoveGestureZone) {
                // An icon tile has no live content, so the whole tile drags and a
                // still press opens its menu. A widget that owns its content keeps
                // the narrow top edge, because its body needs the touches itself.
                val iconTileTap: (() -> Unit)? = iconTileTapAction(widget, isEnabled)
                addView(
                    createWidgetMoveGestureZone(
                        widget = widget,
                        widgetView = this,
                        isFullTile = iconTileTap != null,
                        onTap = iconTileTap,
                    ),
                )
                addView(createWidgetWidthFillButton(widget, this))
                addView(createWidgetHeightFillButton(widget, this))
            }
        }.also { view -> registerAutomationView(widgetSemanticID(widget.id), view) }
    }

    private fun selectedWidgetStyle(widget: HomeWidget): DikcizStyle {
        val configuration = homeConfiguration ?: return widget.style ?: DikcizStyle()
        return (activeTheme?.widgetStyle ?: DikcizStyle())
            .mergedWith(configuration.styleDefaults.widget)
            .mergedWith(widget.style)
    }

    private fun resolveActiveTheme(configuration: HomeConfiguration): DikcizTheme? {
        val themeID = configuration.selectedThemeID ?: return null
        return try {
            dikcizThemeStore.loadCatalog().themes.firstOrNull { theme -> theme.id == themeID }
        } catch (exception: HomeConfigException) {
            dikcizLogger.warn(
                EVENT_THEME_CATALOGUE_LOAD_FAILED,
                mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
            )
            null
        }
    }

    internal fun View.configureWidgetTapAction(
        widget: HomeWidget,
        isEditingLocked: Boolean,
    ) {
        if (isEditingLocked) {
            return
        }
        when (widget) {
            is HtmlHomeWidget -> Unit
            is SuggestionsHomeWidget -> Unit
            is CategoriesHomeWidget -> Unit
            is QuarantinedHomeWidget -> Unit
            is AppHomeWidget,
            is AppGroupHomeWidget,
            is ProviderHomeWidget,
            -> Unit
        }
    }

    /**
     * The drag target that starts a move.
     *
     * An icon tile has no live content of its own, so the whole tile is the target and a
     * drag can begin anywhere on it. A widget that owns its content, an HTML document, a
     * provider view, keeps the narrow top edge, because covering
     * its body would swallow the touches that body exists to receive.
     *
     * [onTap] runs for a press that neither dragged nor became a long press, which is how
     * a full-tile zone still launches the app underneath it.
     */
    /**
     * What a tap on an icon tile does, or null when the tile is not an icon tile.
     *
     * A non-null action also makes the whole tile the drag zone, so the two stay
     * in step: every tile that can be dragged from anywhere can also be tapped
     * from anywhere. The action runs the launch itself rather than forwarding a
     * click to the view underneath, which the covering zone would swallow.
     */
    private fun iconTileTapAction(widget: HomeWidget, isEnabled: Boolean): (() -> Unit)? {
        if (!isEnabled) {
            return null
        }
        return when (widget) {
            is AppHomeWidget -> {
                val stored = ComponentName
                    .unflattenFromString(widget.component)
                    ?: return null
                val component = DikcizAppCatalogue
                    .resolveStoredComponent(
                        this, packageName, stored,
                    ) ?: return null
                { launchAppTile(widget, component) }
            }

            is AppGroupHomeWidget -> {
                { showAppGroupContents(widget) }
            }

            else -> null
        }
    }

    private fun createWidgetMoveGestureZone(
        widget: HomeWidget,
        widgetView: View,
        isFullTile: Boolean,
        onTap: (() -> Unit)?,
    ): View {
        // The top-edge zone overlays content-owned widgets, so it
        // can cover the top sliver of a bundled widget's declared
        // gesture region (the letter-pad Aa button sits 16px
        // from the card top). A touch starting in that region is
        // the widget's: neither the touch listener nor
        // onTouchEvent may consume it, or the hold becomes a
        // pending move / long-press edit instead of letter input
        // and the swipe never reaches the widget.
        fun startsInGestureRegion(event: MotionEvent): Boolean =
            event.actionMasked == MotionEvent.ACTION_DOWN &&
                widgetView.findHtmlWidgetView()
                    ?.isGestureRegionStart(event.rawX, event.rawY) == true
        return object : View(this) {
            override fun onTouchEvent(event: MotionEvent): Boolean {
                if (startsInGestureRegion(event)) return false
                return super.onTouchEvent(event)
            }
        }.apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                if (isFullTile) {
                    FrameLayout.LayoutParams.MATCH_PARENT
                } else {
                    densityPixels(WIDGET_TOP_EDGE_MOVE_GESTURE_HEIGHT_DP)
                },
                Gravity.TOP or Gravity.START,
            )
            contentDescription = getString(
                R.string.dikciz_widget_move_handle_description,
                widget.title,
            )
            isClickable = true
            isLongClickable = true
            background = getDrawable(R.drawable.dikciz_drawer_row)
            setOnLongClickListener {
                if (widget is AppHomeWidget) {
                    showHomeTileAppMenu(widget, widgetView)
                } else {
                    showWidgetEditActions(widget, widgetView)
                }
                true
            }
            if (onTap != null) {
                setOnClickListener { onTap() }
            }
            setOnTouchListener { view, event ->
                if (startsInGestureRegion(event)) {
                    false
                } else {
                    handleWidgetMoveTouch(
                        widget,
                        widgetView,
                        event,
                        isTopLevel = true,
                        pressTarget = view,
                        onTap = { view.performClick() },
                    )
                }
            }
            registerAutomationView(moveHandleSemanticID(widget.id), this)
        }
    }

    private fun createWidgetWidthFillButton(widget: HomeWidget, widgetView: View): Button {
        return Button(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                densityPixels(WIDGET_RESIZE_FILL_CONTROL_SIZE_DP),
                densityPixels(WIDGET_RESIZE_FILL_CONTROL_SIZE_DP),
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
            ).apply {
                bottomMargin = densityPixels(WIDGET_RESIZE_FILL_CONTROL_MARGIN_DP)
            }
            contentDescription = getString(R.string.dikciz_widget_resize_fill_width, widget.title)
            minHeight = NO_PADDING
            minWidth = NO_PADDING
            setPadding(NO_PADDING, NO_PADDING, NO_PADDING, NO_PADDING)
            tag = WIDGET_RESIZE_WIDTH_FILL_TAG
            text = getString(R.string.dikciz_widget_resize_fill_width_symbol)
            visibility = View.GONE
            setOnClickListener { fillWidgetResize(widget.id, widgetView, WidgetResizeFillAxis.Width) }
        }
    }

    private fun createWidgetHeightFillButton(widget: HomeWidget, widgetView: View): Button {
        return Button(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                densityPixels(WIDGET_RESIZE_FILL_CONTROL_SIZE_DP),
                densityPixels(WIDGET_RESIZE_FILL_CONTROL_SIZE_DP),
                Gravity.CENTER_VERTICAL or Gravity.END,
            ).apply {
                rightMargin = densityPixels(WIDGET_RESIZE_HEIGHT_FILL_CONTROL_MARGIN_DP)
            }
            contentDescription = getString(R.string.dikciz_widget_resize_fill_height, widget.title)
            minHeight = NO_PADDING
            minWidth = NO_PADDING
            setPadding(NO_PADDING, NO_PADDING, NO_PADDING, NO_PADDING)
            tag = WIDGET_RESIZE_HEIGHT_FILL_TAG
            text = getString(R.string.dikciz_widget_resize_fill_height_symbol)
            visibility = View.GONE
            setOnClickListener { fillWidgetResize(widget.id, widgetView, WidgetResizeFillAxis.Height) }
        }
    }

    private fun widgetLayoutParams(widget: HomeWidget): ViewGroup.MarginLayoutParams {
        return DikcizPageGridLayout.LayoutParams(widget.cell)
    }

    internal fun createWidgetEditButtons(widget: HomeWidget, widgetView: View): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val appearanceAction = Button(this@DikcizHomeActivity).apply {
                isAllCaps = false
                text = getString(R.string.dikciz_widget_appearance)
                contentDescription = text
                setOnClickListener {
                    dismissWidgetEditActions()
                    showWidgetAppearanceDialog(widget)
                }
                registerAutomationView(appearanceActionSemanticID(widget.id), this)
            }
            addView(createWidgetActionRow(listOf(appearanceAction)))
            val resizeAction = Button(this@DikcizHomeActivity).apply {
                isAllCaps = false
                text = getString(R.string.dikciz_widget_resize)
                contentDescription = getString(R.string.dikciz_widget_resize)
                setOnClickListener { beginWidgetResize(widget, widgetView) }
                registerAutomationView(resizeSemanticID(widget.id), this)
            }
            val editAction = when (widget) {
                is HtmlHomeWidget -> createWidgetEditButton(widget) {
                    homeConfiguration?.selectedPage()?.let { page ->
                        showEditHtmlWidgetDialog(page.id, widget)
                    }
                }
                is AppHomeWidget -> createWidgetEditButton(widget) { showEditAppWidgetDialog(widget) }
                is AppGroupHomeWidget -> createWidgetEditButton(widget) { showEditAppGroupDialog(widget) }
                is ProviderHomeWidget -> createWidgetEditButton(widget) { showEditProviderWidgetDialog(widget) }
                is SuggestionsHomeWidget -> createWidgetEditButton(widget) {
                    showEditSuggestionsWidgetDialog(widget)
                }
                is CategoriesHomeWidget -> createWidgetEditButton(widget) {
                    showEditCategoriesWidgetDialog(widget)
                }
                // Unreachable: long-press is suppressed on the
                // placeholder; Details is the only edit surface.
                is QuarantinedHomeWidget -> createWidgetEditButton(widget) {
                    showQuarantineItemDetails(widget)
                }
            }
            addView(createWidgetActionRow(listOfNotNull(editAction, resizeAction)))
            if (widget is HtmlHomeWidget) {
                val fitContentAction = Button(this@DikcizHomeActivity).apply {
                    isAllCaps = false
                    text = getString(R.string.dikciz_html_widget_fit_content)
                    contentDescription = getString(
                        R.string.dikciz_html_widget_fit_content_description,
                        widget.title,
                    )
                    setOnClickListener { requestHtmlWidgetContentFit(widget, widgetView) }
                    registerAutomationView(htmlWidgetFitContentSemanticID(widget.id), this)
                }
                addView(createWidgetActionRow(listOf(fitContentAction)))
            }
            val moveAction = Button(this@DikcizHomeActivity).apply {
                isAllCaps = false
                text = getString(R.string.dikciz_widget_move)
                contentDescription = getString(R.string.dikciz_widget_move_description, widget.title)
                setOnClickListener { armWidgetMove(widget, widgetView) }
                registerAutomationView(moveSemanticID(widget.id), this)
            }
            addView(createWidgetActionRow(listOf(moveAction)))
            val secondaryActions = listOf(
                Button(this@DikcizHomeActivity).apply {
                    isAllCaps = false
                    text = getString(
                        if (widget.locked) {
                            R.string.dikciz_widget_unlock
                        } else {
                            R.string.dikciz_widget_lock
                        },
                    )
                    setOnClickListener {
                        dismissWidgetEditActions()
                        setWidgetLocked(widget.id, !widget.locked)
                    }
                    registerAutomationView(lockSemanticID(widget.id), this)
                },
                Button(this@DikcizHomeActivity).apply {
                    isAllCaps = false
                    text = getString(R.string.dikciz_widget_delete)
                    contentDescription = getString(R.string.dikciz_widget_delete)
                    setOnClickListener {
                        dismissWidgetEditActions()
                        deleteTopLevelWidget(widget.id)
                    }
                    registerAutomationView(deleteSemanticID(widget.id), this)
                },
            )
            addView(createWidgetActionRow(secondaryActions))
        }
    }

    private fun createWidgetActionRow(actionViews: List<View>): LinearLayout {
        return LinearLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            gravity = Gravity.CENTER_HORIZONTAL
            orientation = LinearLayout.HORIZONTAL
            actionViews.forEach { actionView ->
                if (actionView is Button) {
                    DikcizUiStyle.button(actionView)
                    actionView.gravity = Gravity.CENTER
                }
                addView(
                    actionView,
                    LinearLayout.LayoutParams(
                        NO_PADDING,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        WIDGET_EDIT_ACTION_WEIGHT,
                    ),
                )
            }
        }
    }

    private fun createWidgetEditButton(widget: HomeWidget, onEdit: () -> Unit): Button {
        return Button(this).apply {
            isAllCaps = false
            text = getString(R.string.dikciz_widget_edit)
            contentDescription = getString(R.string.dikciz_widget_edit)
            setOnClickListener {
                dismissWidgetEditActions()
                onEdit()
            }
            registerAutomationView(editSemanticID(widget.id), this)
        }
    }

    private fun dismissWidgetEditWhenTouchedOutside(event: MotionEvent) {
        val activeEdit = activeWidgetEdit ?: return
        if (isTouchInsideView(event, activeEdit.widgetView)) {
            return
        }
        dismissWidgetEditActions()
    }

    internal fun dismissWidgetEditActions() {
        val activeEdit = activeWidgetEdit ?: return
        activeWidgetEdit = null
        clearWidgetEditAutomationViews(activeEdit.widgetID)
        activeEdit.actionsPopup.dismiss()
        publishAutomationUIRendered()
    }

    internal fun clearDismissedWidgetEdit(actionsPopup: PopupWindow, widgetID: String) {
        if (activeWidgetEdit?.actionsPopup !== actionsPopup) {
            return
        }
        activeWidgetEdit = null
        clearWidgetEditAutomationViews(widgetID)
        publishAutomationUIRendered()
    }

    /**
     * Forgets every control the widget action sheet registered.
     *
     * A control left behind keeps answering a snapshot after its sheet is gone,
     * so a remote client sees a button that is no longer on screen. The two
     * dismissal paths share this list because keeping two copies is what let
     * `move` and `addBlock` be forgotten from one of them.
     */
    private fun beginWidgetResize(
        widget: HomeWidget,
        widgetView: View,
        resizeHandles: Set<WidgetResizeHandle> = WidgetResizeHandle.entries.toSet(),
    ) {
        if (selectedPageOrWidgetIsLocked(widget.id)) {
            return
        }
        activeWidgetResize?.let { activeResize ->
            if (activeResize.widgetID != widget.id) {
                finishWidgetResize(activeResize)
            }
        }
        if (activeWidgetResize?.widgetID == widget.id) {
            return
        }
        dismissWidgetEditActions()
        activeWidgetResize = ActiveWidgetResize(
            widgetID = widget.id,
            widgetView = widgetView,
            initialBackground = widgetView.background,
            isWidgetEnabled = widget.enabled,
            resizeHandles = resizeHandles,
            initialCell = widget.cell,
            targetCell = widget.cell,
        )
        widgetView.elevation = densityPixels(WIDGET_RESIZE_ELEVATION_DP).toFloat()
        widgetContainer.isGridGuideVisible = true
        setWidgetMoveGestureZoneInteractive(widget.id, false)
        setWidgetResizeFillControlsVisible(widget.id, widgetView, true)
        widgetView.background = createWidgetBackground(
            isEnabled = widget.enabled,
            style = selectedWidgetStyle(widget),
        )
        (widgetView as? DikcizWidgetFrameLayout)?.resizeOverlay = createWidgetResizeOverlay(
            widget = widget,
            resizeHandles = resizeHandles,
        )
        dikcizLogger.debug(
            EVENT_WIDGET_RESIZE_STARTED,
            mapOf(FIELD_WIDGET_ID to widget.id),
        )
        publishAutomationUIRendered()
    }

    private fun handleWidgetResizeTouch(widgetView: View, event: MotionEvent): Boolean {
        val activeResize = activeWidgetResize ?: return false
        if (activeResize.widgetView !== widgetView) {
            return false
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val handle = resizeHandleAt(
                    widgetView,
                    event.x,
                    event.y,
                    activeResize.resizeHandles,
                ) ?: return false
                setWidgetTouchInterceptionBlocked(widgetView, true)
                beginWidgetResizeGesture(handle, event)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (activeWidgetResizeGesture == null) {
                    return false
                }
                updateWidgetResize(event)
                return true
            }

            MotionEvent.ACTION_CANCEL,
            MotionEvent.ACTION_UP,
            -> {
                val hadActiveGesture = activeWidgetResizeGesture != null
                activeWidgetResizeGesture = null
                setWidgetTouchInterceptionBlocked(widgetView, false)
                return hadActiveGesture
            }
        }
        return false
    }

    private fun shouldCaptureWidgetResizeTouch(widgetView: View, event: MotionEvent): Boolean {
        val activeResize = activeWidgetResize ?: return false
        if (activeResize.widgetView !== widgetView) {
            return false
        }
        if (activeWidgetResizeGesture != null) {
            return true
        }
        if (isTouchInsideWidgetResizeFillControl(widgetView, event)) {
            return false
        }
        return event.actionMasked == MotionEvent.ACTION_DOWN &&
            resizeHandleAt(widgetView, event.x, event.y, activeResize.resizeHandles) != null
    }

    private fun routeWidgetResizeTouch(event: MotionEvent): Boolean {
        val activeResize = activeWidgetResize ?: return false
        if (activeWidgetResizeGesture != null) {
            return handleWidgetResizeTouch(activeResize.widgetView, event)
        }
        if (event.actionMasked != MotionEvent.ACTION_DOWN) {
            return false
        }
        if (!isTouchInsideView(event, activeResize.widgetView)) {
            return false
        }
        if (isTouchInsideWidgetResizeFillControl(event, activeResize.widgetView)) {
            return false
        }
        val handle = resizeHandleAtScreen(
            activeResize.widgetView,
            event,
            activeResize.resizeHandles,
        ) ?: return false
        setWidgetTouchInterceptionBlocked(activeResize.widgetView, true)
        beginWidgetResizeGesture(handle, event)
        return true
    }

    private fun isTouchInsideWidgetResizeFillControl(event: MotionEvent, widgetView: View): Boolean {
        return WidgetResizeFillAxis.entries.any { axis ->
            val control = widgetView.findViewWithTag<Button>(axis.viewTag) ?: return@any false
            control.visibility == View.VISIBLE && isTouchInsideView(event, control)
        }
    }

    private fun isTouchInsideWidgetResizeFillControl(widgetView: View, event: MotionEvent): Boolean {
        return WidgetResizeFillAxis.entries.any { axis ->
            val control = widgetView.findViewWithTag<Button>(axis.viewTag) ?: return@any false
            control.visibility == View.VISIBLE &&
                event.x >= control.left && event.x <= control.right &&
                event.y >= control.top && event.y <= control.bottom
        }
    }

    private fun resizeHandleAtScreen(
        widgetView: View,
        event: MotionEvent,
        resizeHandles: Set<WidgetResizeHandle>,
    ): WidgetResizeHandle? {
        val viewLocation = IntArray(2)
        widgetView.getLocationOnScreen(viewLocation)
        return resizeHandleAt(
            widgetView,
            event.rawX - viewLocation[0],
            event.rawY - viewLocation[1],
            resizeHandles,
        )
    }

    private fun requiresHoldToMove(widget: HomeWidget): Boolean =
        widget is AppHomeWidget || widget is AppGroupHomeWidget

    private fun handleWidgetMoveTouch(
        widget: HomeWidget,
        widgetView: View,
        event: MotionEvent,
        isTopLevel: Boolean,
        pressTarget: View = widgetView,
        onTap: (() -> Unit)? = null,
    ): Boolean {
        if (!isTopLevel || activeWidgetEdit != null || activeWidgetResize != null) {
            return false
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                setWidgetTouchInterceptionBlocked(widgetView, !requiresHoldToMove(widget))
                beginPendingWidgetMove(widget, widgetView, pressTarget, event, onTap)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                activeWidgetMove?.let { activeMove ->
                    if (activeMove.widgetView === widgetView) {
                        updateWidgetMove(activeMove, event)
                        return true
                    }
                }
                val pendingMove = pendingWidgetMove ?: return false
                if (pendingMove.widgetView !== widgetView) {
                    return false
                }
                val deltaX = event.rawX - pendingMove.initialRawX
                val deltaY = event.rawY - pendingMove.initialRawY
                val touchSlop = ViewConfiguration.get(this).scaledTouchSlop.toFloat()
                if ((deltaX * deltaX) + (deltaY * deltaY) < touchSlop * touchSlop) {
                    return true
                }
                if (requiresHoldToMove(widget) && !pendingMove.isMoveReady) {
                    // Drifting past slop is not a cancelled tap: keep
                    // the pending press so a release inside the tile
                    // still launches/opens, and unblock interception
                    // so a real page swipe can still steal the touch
                    // (which arrives here as ACTION_CANCEL).
                    pendingMove.hasMovedBeyondSlop = true
                    setWidgetTouchInterceptionBlocked(widgetView, false)
                    return false
                }
                val initialRawX = pendingMove.initialRawX
                val initialRawY = pendingMove.initialRawY
                clearPendingWidgetMove(widgetView)
                widgetView.cancelLongPress()
                setWidgetTouchInterceptionBlocked(widgetView, true)
                if (!startWidgetMove(widget, widgetView, initialRawX, initialRawY)) {
                    setWidgetTouchInterceptionBlocked(widgetView, false)
                    return false
                }
                activeWidgetMove?.let { updateWidgetMove(it, event) }
                return true
            }

            MotionEvent.ACTION_UP -> {
                setWidgetTouchInterceptionBlocked(widgetView, false)
                activeWidgetMove?.let { activeMove ->
                    if (activeMove.widgetView === widgetView) {
                        updateWidgetMove(activeMove, event)
                        finishWidgetMove(activeMove)
                        return true
                    }
                }
                val pendingTap = pendingWidgetMove
                if (pendingTap?.widgetView === widgetView) {
                    clearPendingWidgetMove(widgetView)
                    if (pendingTap.isMoveReady) {
                        if (widget is AppHomeWidget) {
                            showHomeTileAppMenu(widget, widgetView)
                        } else {
                            showWidgetEditActions(widget, widgetView)
                        }
                    } else if (
                        DikcizTapGesture.resolvesAsTap(
                            isMoveReady = pendingTap.isMoveReady,
                            isTapExpired = pendingTap.isTapExpired,
                            releasedInsideTile = releaseInsideWidget(
                                widgetView,
                                event,
                            ),
                        )
                    ) {
                        pendingTap.onTap?.invoke()
                    }
                    return true
                }
            }

            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                setWidgetTouchInterceptionBlocked(widgetView, false)
                activeWidgetMove?.let { activeMove ->
                    if (activeMove.widgetView === widgetView) {
                        cancelWidgetMove(activeMove)
                        return true
                    }
                }
                if (pendingWidgetMove?.widgetView === widgetView) {
                    clearPendingWidgetMove(widgetView)
                    return true
                }
            }
        }
        return false
    }

    private fun routeWidgetMoveTouch(event: MotionEvent): Boolean {
        val activeMove = activeWidgetMove
        val pendingMove = pendingWidgetMove
        if (activeMove == null && pendingMove == null) {
            return false
        }
        val widgetID = activeMove?.widgetID ?: pendingMove?.widget?.id ?: return false
        val widget = homeConfiguration?.selectedPage()?.widgets?.firstOrNull { it.id == widgetID }
            ?: return false
        val widgetView = activeMove?.widgetView ?: pendingMove?.widgetView ?: return false
        return handleWidgetMoveTouch(widget, widgetView, event, true)
    }

    private fun beginPendingWidgetMove(
        widget: HomeWidget,
        widgetView: View,
        pressTarget: View,
        event: MotionEvent,
        onTap: (() -> Unit)?,
    ) {
        clearPendingWidgetMove()
        pressTarget.isPressed = true
        val longPressRunnable = Runnable {
            val pendingMove = pendingWidgetMove ?: return@Runnable
            if (pendingMove.widgetView !== widgetView) {
                return@Runnable
            }
            if (requiresHoldToMove(widget)) {
                if (pendingMove.hasMovedBeyondSlop) {
                    // Held after drifting: neither a tap nor a pickup.
                    pendingMove.isTapExpired = true
                    pendingMove.pressTarget.isPressed = false
                    return@Runnable
                }
                pendingMove.isMoveReady = true
                setWidgetTouchInterceptionBlocked(widgetView, true)
                widgetView.scaleX = WIDGET_PICKUP_SCALE
                widgetView.scaleY = WIDGET_PICKUP_SCALE
                widgetView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                return@Runnable
            }
            clearPendingWidgetMove(widgetView)
            setWidgetTouchInterceptionBlocked(widgetView, false)
            showWidgetEditActions(widget, widgetView)
        }
        pendingWidgetMove = PendingWidgetMove(
            widget = widget,
            widgetView = widgetView,
            pressTarget = pressTarget,
            initialRawX = event.rawX,
            initialRawY = event.rawY,
            longPressRunnable = longPressRunnable,
            onTap = onTap,
        )
        mainHandler.postDelayed(longPressRunnable, ViewConfiguration.getLongPressTimeout().toLong())
    }

    internal fun clearPendingWidgetMove(widgetView: View? = null) {
        val pendingMove = pendingWidgetMove ?: return
        if (widgetView != null && pendingMove.widgetView !== widgetView) {
            return
        }
        mainHandler.removeCallbacks(pendingMove.longPressRunnable)
        pendingMove.pressTarget.isPressed = false
        if (pendingMove.isMoveReady) {
            pendingMove.widgetView.scaleX = 1f
            pendingMove.widgetView.scaleY = 1f
        }
        pendingWidgetMove = null
    }

    private fun releaseInsideWidget(widgetView: View, event: MotionEvent): Boolean {
        val location = IntArray(2)
        widgetView.getLocationOnScreen(location)
        return DikcizTapGesture.releaseInsideTile(
            rawX = event.rawX,
            rawY = event.rawY,
            tileLeft = location[0],
            tileTop = location[1],
            tileWidth = widgetView.width,
            tileHeight = widgetView.height,
        )
    }

    private fun setWidgetTouchInterceptionBlocked(widgetView: View, isBlocked: Boolean) {
        widgetView.parent?.requestDisallowInterceptTouchEvent(isBlocked)
    }

    private fun resizeHandleAt(
        widgetView: View,
        x: Float,
        y: Float,
        resizeHandles: Set<WidgetResizeHandle>,
    ): WidgetResizeHandle? {
        val touchRadius = densityPixels(WIDGET_RESIZE_TOUCH_RADIUS_DP).toFloat()
        val pointRadius = densityPixels(WIDGET_RESIZE_POINT_RADIUS_DP).toFloat()
        return resizeHandles.minByOrNull { handle ->
            val horizontalDistance = x - handle.horizontalPosition.coordinate(
                widgetView.width,
                pointRadius,
            )
            val verticalDistance = y - handle.verticalPosition.coordinate(
                widgetView.height,
                pointRadius,
            )
            (horizontalDistance * horizontalDistance) + (verticalDistance * verticalDistance)
        }?.takeIf { handle ->
            val horizontalDistance = x - handle.horizontalPosition.coordinate(
                widgetView.width,
                pointRadius,
            )
            val verticalDistance = y - handle.verticalPosition.coordinate(
                widgetView.height,
                pointRadius,
            )
            (horizontalDistance * horizontalDistance) + (verticalDistance * verticalDistance) <= touchRadius * touchRadius
        }
    }

    private fun beginWidgetResizeGesture(handle: WidgetResizeHandle, event: MotionEvent) {
        val activeResize = activeWidgetResize ?: return
        activeWidgetResizeGesture = WidgetResizeGesture(
            handle = handle,
            initialRawX = event.rawX,
            initialRawY = event.rawY,
        )
        dikcizLogger.debug(
            EVENT_WIDGET_RESIZE_HANDLE_SELECTED,
            mapOf(
                FIELD_RESIZE_HANDLE to handle.semanticSuffix,
                FIELD_WIDGET_ID to activeResize.widgetID,
            ),
        )
    }

    /**
     * Snaps the resize to whole cells. The pointer chooses a cell edge, the candidate is
     * validated against the page, and an illegal candidate leaves the widget where it is
     * and turns the outline to the rejection colour.
     */
    private fun updateWidgetResize(event: MotionEvent) {
        val activeResize = activeWidgetResize ?: return
        val gesture = activeWidgetResizeGesture ?: return
        val candidate = resizeCandidateCell(activeResize, gesture, event) ?: return
        if (candidate == activeResize.targetCell) {
            return
        }
        val page = homeConfiguration?.selectedPage() ?: return
        val placement = DikcizGridLayoutEngine.resizeCandidate(
            grid = nativeGrid(),
            occupied = page.occupiedCells(),
            current = activeResize.initialCell,
            target = candidate,
        )
        if (placement is DikcizGridPlacement.Rejected) {
            setWidgetResizeRejected(activeResize, true)
            dikcizLogger.debug(
                EVENT_WIDGET_RESIZE_REJECTED,
                mapOf(
                    FIELD_REASON to placement.failure.persistedValue,
                    FIELD_WIDGET_ID to activeResize.widgetID,
                ),
            )
            return
        }
        setWidgetResizeRejected(activeResize, false)
        activeResize.targetCell = candidate
        activeResize.hasChanged = candidate != activeResize.initialCell
        applyWidgetCell(activeResize.widgetView, candidate)
        dikcizLogger.debug(
            EVENT_WIDGET_RESIZE_POINTER_UPDATED,
            mapOf(
                FIELD_COLUMN_SPAN to candidate.columnSpan,
                FIELD_RESIZE_HANDLE to gesture.handle.semanticSuffix,
                FIELD_ROW_SPAN to candidate.rowSpan,
                FIELD_WIDGET_ID to activeResize.widgetID,
            ),
        )
    }

    private fun resizeCandidateCell(
        activeResize: ActiveWidgetResize,
        gesture: WidgetResizeGesture,
        event: MotionEvent,
    ): DikcizGridRectangle? {
        val containerBounds = Rect()
        if (!widgetContainer.getGlobalVisibleRect(containerBounds)) {
            return null
        }
        val (pointerColumn, pointerRow) = widgetContainer.cellAt(
            (event.rawX - containerBounds.left).roundToInt(),
            (event.rawY - containerBounds.top).roundToInt(),
        )
        val current = activeResize.targetCell
        var column = current.column
        var endColumn = current.endColumn
        when (gesture.handle.horizontalDirection) {
            ResizeDirection.Negative -> column = pointerColumn.coerceIn(
                FIRST_CELL_INDEX,
                endColumn - DikcizGridRectangle.MINIMUM_SPAN,
            )

            ResizeDirection.Positive -> endColumn = (pointerColumn + NEXT_CELL_EDGE).coerceIn(
                column + DikcizGridRectangle.MINIMUM_SPAN,
                nativeGrid().columns,
            )

            ResizeDirection.None -> Unit
        }
        var row = current.row
        var endRow = current.endRow
        when (gesture.handle.verticalDirection) {
            ResizeDirection.Negative -> row = pointerRow.coerceIn(
                FIRST_CELL_INDEX,
                endRow - DikcizGridRectangle.MINIMUM_SPAN,
            )

            ResizeDirection.Positive -> endRow = (pointerRow + NEXT_CELL_EDGE).coerceIn(
                row + DikcizGridRectangle.MINIMUM_SPAN,
                nativeGrid().rows,
            )

            ResizeDirection.None -> Unit
        }
        return DikcizGridRectangle(
            column = column,
            row = row,
            columnSpan = endColumn - column,
            rowSpan = endRow - row,
        )
    }

    private fun setWidgetResizeRejected(activeResize: ActiveWidgetResize, isRejected: Boolean) {
        val overlay = (activeResize.widgetView as? DikcizWidgetFrameLayout)?.resizeOverlay
        (overlay as? WidgetResizeSelectionDrawable)?.isRejected = isRejected
    }

    /** Re-lays the widget onto a cell without persisting anything. */
    private fun applyWidgetCell(widgetView: View, cell: DikcizGridRectangle) {
        val layoutParams = widgetView.layoutParams as? DikcizPageGridLayout.LayoutParams ?: return
        layoutParams.cell = cell
        widgetView.layoutParams = layoutParams
        updateProviderWidgetHostHeight(
            widgetView = widgetView,
            heightPixels = widgetContainer.cellBounds(cell).height,
        )
    }

    internal fun nativeGrid(): DikcizNativeGrid {
        return homeConfiguration?.nativeGrid ?: DikcizNativeGrid.BUNDLED_DEFAULT
    }

    private fun finishWidgetResizeWhenTouchedOutside(event: MotionEvent): Boolean {
        val activeResize = activeWidgetResize ?: return false
        if (isTouchInsideView(event, activeResize.widgetView)) {
            return false
        }
        finishWidgetResize(activeResize)
        return true
    }

    private fun isTouchInsideView(event: MotionEvent, view: View): Boolean {
        val bounds = Rect()
        if (!view.getGlobalVisibleRect(bounds)) {
            return false
        }
        return event.rawX >= bounds.left && event.rawX < bounds.right &&
            event.rawY >= bounds.top && event.rawY < bounds.bottom
    }

    internal fun clearWidgetResizeState() {
        val activeResize = activeWidgetResize ?: return
        setWidgetTouchInterceptionBlocked(activeResize.widgetView, false)
        activeResize.widgetView.elevation = NO_ELEVATION
        (activeResize.widgetView as? DikcizWidgetFrameLayout)?.resizeOverlay = null
        activeWidgetResize = null
        activeWidgetResizeGesture = null
        widgetContainer.isGridGuideVisible = false
        setWidgetMoveGestureZoneInteractive(activeResize.widgetID, true)
        setWidgetResizeFillControlsVisible(activeResize.widgetID, activeResize.widgetView, false)
        activeResize.widgetView.background = activeResize.initialBackground
        val widget = homeConfiguration?.pages?.asSequence()
            ?.flatMap { it.widgets.asSequence() }?.firstOrNull { it.id == activeResize.widgetID }
        if (widget != null) {
            (activeResize.widgetView.layoutParams as DikcizPageGridLayout.LayoutParams).cell = widget.cell
            activeResize.widgetView.requestLayout()
        }
    }

    internal fun finishWidgetResize(activeResize: ActiveWidgetResize) {
        if (activeWidgetResize?.widgetID != activeResize.widgetID) {
            return
        }
        clearWidgetResizeState()
        if (!activeResize.hasChanged) {
            dikcizLogger.debug(
                EVENT_WIDGET_RESIZE_CANCELLED,
                mapOf(FIELD_WIDGET_ID to activeResize.widgetID),
            )
            publishAutomationUIRendered()
            return
        }
        val resizedCell = activeResize.targetCell
        if (!updateSelectedPage { page ->
                page.replaceWidget(activeResize.widgetID) { currentWidget ->
                    currentWidget.withCell(resizedCell)
                }
            }
        ) {
            dikcizLogger.warn(
                EVENT_WIDGET_RESIZE_SAVE_REJECTED,
                mapOf(FIELD_WIDGET_ID to activeResize.widgetID),
            )
            publishAutomationUIRendered()
            return
        }
        dikcizLogger.info(
            EVENT_WIDGET_RESIZED,
            mapOf(
                FIELD_COLUMN_SPAN to resizedCell.columnSpan,
                FIELD_ROW_SPAN to resizedCell.rowSpan,
                FIELD_WIDGET_ID to activeResize.widgetID,
            ),
        )
        publishAutomationUIRendered()
    }

    private fun setWidgetResizeFillControlsVisible(
        widgetID: String,
        widgetView: View,
        isVisible: Boolean,
    ) {
        WidgetResizeFillAxis.entries.forEach { axis ->
            val control = widgetView.findViewWithTag<Button>(axis.viewTag) ?: return@forEach
            control.visibility = if (isVisible) View.VISIBLE else View.GONE
            val semanticID = resizeFillSemanticID(widgetID, axis)
            if (isVisible) {
                registerAutomationView(semanticID, control)
            } else {
                automationViews.remove(semanticID)
            }
        }
    }

    /** Grows the widget to the full grid extent on one axis, when that stays legal. */
    private fun fillWidgetResize(
        widgetID: String,
        widgetView: View,
        axis: WidgetResizeFillAxis,
    ) {
        val activeResize = activeWidgetResize
        if (
            activeResize?.widgetID != widgetID ||
            activeResize.widgetView !== widgetView
        ) {
            return
        }
        val grid = nativeGrid()
        val current = activeResize.targetCell
        val filled = when (axis) {
            WidgetResizeFillAxis.Width -> current.copy(
                column = FIRST_CELL_INDEX,
                columnSpan = grid.columns,
            )

            WidgetResizeFillAxis.Height -> current.copy(
                row = FIRST_CELL_INDEX,
                rowSpan = grid.rows,
            )
        }
        val page = homeConfiguration?.selectedPage() ?: return
        val placement = DikcizGridLayoutEngine.resizeCandidate(
            grid = grid,
            occupied = page.occupiedCells(),
            current = activeResize.initialCell,
            target = filled,
        )
        if (placement is DikcizGridPlacement.Rejected) {
            setWidgetResizeRejected(activeResize, true)
            dikcizLogger.warn(
                EVENT_WIDGET_RESIZE_REJECTED,
                mapOf(
                    FIELD_REASON to placement.failure.persistedValue,
                    FIELD_RESIZE_FILL_AXIS to axis.persistedValue,
                    FIELD_WIDGET_ID to widgetID,
                ),
            )
            showGridFailureMessage(placement.failure)
            return
        }
        setWidgetResizeRejected(activeResize, false)
        activeResize.targetCell = filled
        activeResize.hasChanged = true
        applyWidgetCell(widgetView, filled)
        dikcizLogger.info(
            EVENT_WIDGET_RESIZE_FILLED,
            mapOf(
                FIELD_RESIZE_FILL_AXIS to axis.persistedValue,
                FIELD_WIDGET_ID to widgetID,
            ),
        )
    }

    /**
     * The span a new item asks for, bounded by the current grid. Insertion resolves the
     * real anchor, so the returned column and row are placeholders only.
     */
    internal fun requestedCell(span: DikcizGridSpan): DikcizGridRectangle {
        return span.boundedBy(nativeGrid()).atOrigin()
    }

    private fun fullPageCell(): DikcizGridRectangle {
        val grid = nativeGrid()
        return DikcizGridRectangle(
            column = FIRST_CELL_INDEX,
            row = FIRST_CELL_INDEX,
            columnSpan = grid.columns,
            rowSpan = grid.rows,
        )
    }

    private fun addHtmlWidgetContent(
        container: LinearLayout,
        widget: HtmlHomeWidget,
        widgetFrame: View,
    ) {
        val configuration = homeConfiguration ?: return
        val page = pageBeingBuilt ?: configuration.selectedPage() ?: return
        if (widget.showTitle) {
            // Opt-in small label; widgets carry no title chrome
            // by default.
            container.addView(
                android.widget.TextView(this).apply {
                    text = widget.title
                    textSize = 12F
                    setTextColor(getColor(R.color.dikciz_muted_foreground))
                    setPadding(
                        densityPixels(4), 0, densityPixels(4),
                        densityPixels(4),
                    )
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        if (!DikcizActivationPins.isWidgetActive(applicationContext, widget)) {
            // Inactive owner content is preserved but its JavaScript never
            // runs until owner activation. Show the native Activate /
            // Not now card instead of dead text; "Not now" falls back
            // to the plain inactive label for this unit hash.
            val detail = DikcizActivationPins
                .inactiveUnitDetails(applicationContext, configuration)
                .firstOrNull {
                    it.key == DikcizActivationPins.widgetKey(widget.id)
                }
            val request = detail?.let {
                DikcizActivationPrompt.Request(
                    widgetId = widget.id,
                    widgetTitle = widget.title,
                    change = it.change,
                    changedComponents = it.changedComponents,
                    currentHash = it.currentHash,
                )
            }
            if (request == null ||
                request.dismissalKey in dismissedActivationCards
            ) {
                container.addView(
                    android.widget.TextView(this).apply {
                        text = widget.title +
                            "\nInactive until re-activated by the owner"
                        gravity = android.view.Gravity.CENTER
                        isLongClickable = true
                        setOnLongClickListener {
                            showHtmlWidgetActions(page.id, widget.id)
                            true
                        }
                    },
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.MATCH_PARENT,
                    ),
                )
                return
            }
            container.addView(
                DikcizActivationPrompt.createCard(
                    activity = this,
                    request = request,
                    shownAtUptimeMilliseconds =
                        android.os.SystemClock.uptimeMillis(),
                    onActivate = {
                        if (!isFinishing && !isDestroyed) {
                            DikcizActivationPrompt.showConfirmation(
                                activity = this,
                                request = request,
                                worker = { runnable ->
                                    lifecycleExecutor.execute(runnable)
                                },
                                postToMain = { runnable ->
                                    mainHandler.post(runnable)
                                },
                                onActivated = {
                                    // Re-render starts the widget;
                                    // a data widget then raises
                                    // the consent card chain.
                                    renderConfiguration()
                                },
                            )
                        }
                    },
                    onDismiss = {
                        dismissedActivationCards.add(request.dismissalKey)
                        renderConfiguration()
                    },
                    onLongClick = {
                        showHtmlWidgetActions(page.id, widget.id)
                    },
                ),
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
            return
        }
        val widgetAddress = page.widgetAddress(widget).persistedValue
        val widgetContext = DikcizWebWidgetContext.selfWidget(configuration, page, widget)
        container.addView(
            DikcizHtmlWidgetView(
                this,
                widget,
                widgetContext,
                dikcizLogger,
                { request -> executeHtmlWidgetCommand(widgetAddress, request) },
                { contentHeightPixels ->
                    onHtmlWidgetContentHeightChanged(
                        page.id,
                        widget,
                        widgetFrame,
                        contentHeightPixels,
                    )
                },
                { showHtmlWidgetActions(page.id, widget.id) },
                { recoverHtmlWidgetRenderer(widget.id, container, widgetFrame) },
                { step, action ->
                    handleWidgetNextStep(step, action)
                },
                { payload, bounds, supersedesWidgetEdit ->
                    showHtmlAppMenu(
                        widget, widgetFrame, payload, bounds,
                        supersedesWidgetEdit,
                    )
                },
            ),
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    private fun executeHtmlWidgetCommand(
        sourceWidgetAddress: String,
        request: JSONObject,
    ): DikcizLocalCommands.Reply {
        // T1a: HTML widgets run as htmlWidget:<address>; the classification
        // registry decides per cell, and sensitive cells stay denied.
        if (request.optString(DikcizAutomationControlPlane.KEY_TYPE) ==
            DikcizAutomationControlPlane.TYPE_AUTOMATION_DISPATCH
        ) {
            request.put(DikcizAutomationControlPlane.KEY_SOURCE_WIDGET_ADDRESS, sourceWidgetAddress)
        }
        val widget = homeConfiguration?.widgetTarget(sourceWidgetAddress)?.let { target ->
            homeConfiguration?.pages?.firstOrNull { it.id == target.pageID }
                ?.widgets?.firstOrNull { it.id == target.widgetID }
        }
        if (widget == null || !DikcizActivationPins.isWidgetActive(applicationContext, widget)) {
            return DikcizLocalCommands.failure(
                request.opt(DikcizAutomationControlPlane.KEY_REQUEST_ID),
                "activation_required",
                "This widget is inactive until the owner re-activates it",
            )
        }
        return DikcizLocalCommands.execute(DikcizActor.htmlWidget(sourceWidgetAddress), request)
    }

    private fun recoverHtmlWidgetRenderer(
        widgetID: String,
        container: LinearLayout,
        widgetFrame: View,
    ) {
        if (!recoveringHtmlWidgetIDs.add(widgetID)) {
            return
        }
        mainHandler.post {
            try {
                val currentWidget = homeConfiguration
                    ?.selectedPage()
                    ?.widgets
                    ?.filterIsInstance<HtmlHomeWidget>()
                    ?.firstOrNull { widget -> widget.id == widgetID }
                if (
                    isFinishing ||
                    currentWidget == null ||
                    !widgetFrame.isAttachedToWindow ||
                    container.parent !== widgetFrame
                ) {
                    return@post
                }
                container.removeAllViews()
                if (currentWidget.enabled) {
                    addHtmlWidgetContent(container, currentWidget, widgetFrame)
                } else {
                    container.addView(createDisabledWidgetView())
                }
                dikcizLogger.info(
                    EVENT_HTML_WIDGET_RENDERER_RECOVERED,
                    mapOf(FIELD_WIDGET_ID to widgetID),
                )
            } finally {
                recoveringHtmlWidgetIDs.remove(widgetID)
            }
        }
    }

    internal fun updateHtmlSubscribedEventTypes(
        configuration: HomeConfiguration,
    ) {
        htmlSubscribedEventTypes = configuration.pages
            .flatMap { it.widgets }
            .filterIsInstance<HtmlHomeWidget>()
            .filter { it.enabled }
            .flatMap { it.eventSubscriptions }
            .map { it.event }
            .toSet()
    }

    private fun deliverHtmlWidgetStateUpdates(
        previousConfiguration: HomeConfiguration,
        currentConfiguration: HomeConfiguration,
    ) {
        val previousWidgets = previousConfiguration.selectedPage()
            ?.widgets
            ?.filterIsInstance<HtmlHomeWidget>()
            ?.associateBy(HtmlHomeWidget::id)
            .orEmpty()
        val currentWidgets = currentConfiguration.selectedPage()
            ?.widgets
            ?.filterIsInstance<HtmlHomeWidget>()
            ?.associateBy(HtmlHomeWidget::id)
            .orEmpty()
        widgetContainer.collectHtmlWidgetViews().forEach { widgetView ->
            val currentWidget = currentWidgets[widgetView.widgetID()] ?: return@forEach
            val previousWidget = previousWidgets[currentWidget.id]
            if (previousWidget?.serializedState != currentWidget.serializedState) {
                widgetView.deliverState(currentWidget.state)
            }
            if (previousWidget?.serializedItemStates != currentWidget.serializedItemStates) {
                widgetView.deliverItemStates(currentWidget.itemStates)
            }
        }
    }

    private fun patchRenderedHtmlDom(action: DikcizAutomationAction.PatchDom): String {
        if (Looper.myLooper() == mainHandler.looper) {
            return DikcizHtmlDomPatchOutcome.OperationFailed
        }
        val completion = CountDownLatch(1)
        var outcome = DikcizHtmlDomPatchOutcome.TargetNotRendered
        if (!mainHandler.post {
                val configuration = homeConfiguration
                val target = configuration?.widgetTarget(action.widgetAddress)
                if (isFinishing || configuration == null || target == null ||
                    configuration.selectedPageID != target.pageID
                ) {
                    completion.countDown()
                    return@post
                }
                val widget = configuration.selectedPage()
                    ?.widgets
                    ?.firstOrNull { candidate -> candidate.id == target.widgetID }
                if (widget !is HtmlHomeWidget) {
                    outcome = DikcizHtmlDomPatchOutcome.TargetNotHtml
                    completion.countDown()
                    return@post
                }
                val widgetView = widgetContainer.collectHtmlWidgetViews()
                    .firstOrNull { candidate -> candidate.widgetID() == widget.id }
                if (widgetView == null) {
                    completion.countDown()
                    return@post
                }
                widgetView.patchDom(action.selector, action.values) { result ->
                    outcome = result
                    completion.countDown()
                }
            }
        ) {
            return DikcizHtmlDomPatchOutcome.TargetNotRendered
        }
        return try {
            if (completion.await(HTML_DOM_PATCH_TIMEOUT_MILLISECONDS, TimeUnit.MILLISECONDS)) {
                outcome
            } else {
                DikcizHtmlDomPatchOutcome.OperationFailed
            }
        } catch (ignored: InterruptedException) {
            Thread.currentThread().interrupt()
            DikcizHtmlDomPatchOutcome.OperationFailed
        }
    }

    private fun requestHtmlWidgetContentFit(widget: HtmlHomeWidget, widgetView: View) {
        val htmlWidgetView = widgetView.findHtmlWidgetView()
        if (htmlWidgetView == null) {
            return
        }
        pendingHtmlContentFits.add(widget.id)
        if (htmlWidgetView.requestContentHeight()) {
            dikcizLogger.info(EVENT_HTML_WIDGET_CONTENT_FIT_REQUESTED, mapOf(FIELD_WIDGET_ID to widget.id))
            return
        }
        pendingHtmlContentFits.remove(widget.id)
        Toast.makeText(this, R.string.dikciz_html_widget_fit_content_unavailable, Toast.LENGTH_SHORT).show()
    }

    /**
     * Fits the HTML document inside its assigned row span.
     *
     * Content height is a render concern now. It never resizes the widget's cell, never
     * grows the page, and therefore never writes to the saved document.
     */
    private fun onHtmlWidgetContentHeightChanged(
        pageID: String,
        requestedWidget: HtmlHomeWidget,
        widgetView: View,
        contentHeightPixels: Int,
    ) {
        val widget = homeConfiguration?.selectedPage()?.findWidget(requestedWidget.id) as? HtmlHomeWidget ?: return
        if (homeConfiguration?.selectedPageID != pageID) {
            return
        }
        val isManualFit = pendingHtmlContentFits.remove(widget.id)
        if (widget.heightMode != HtmlWidgetHeightMode.Content && !isManualFit) {
            return
        }
        val cellHeightPixels = widgetContainer.cellBounds(widget.cell).height
        applyHtmlWidgetContentHeight(
            widgetView,
            contentHeightPixels.coerceIn(NO_PADDING, cellHeightPixels),
        )
        if (!isManualFit) {
            return
        }
        dikcizLogger.info(
            EVENT_HTML_WIDGET_CONTENT_FIT_APPLIED,
            mapOf(FIELD_WIDGET_ID to widget.id),
        )
    }

    private fun applyHtmlWidgetContentHeight(widgetView: View, heightPixels: Int) {
        val layoutParams = widgetView.layoutParams ?: return
        if (layoutParams.height == heightPixels) {
            return
        }
        layoutParams.height = heightPixels
        widgetView.layoutParams = layoutParams
        widgetContainer.requestLayout()
        pageScrollView.requestLayout()
    }

    internal fun View.findHtmlWidgetView(): DikcizHtmlWidgetView? {
        if (this is DikcizHtmlWidgetView) {
            return this
        }
        val group = this as? ViewGroup ?: return null
        for (index in 0 until group.childCount) {
            group.getChildAt(index).findHtmlWidgetView()?.let { return it }
        }
        return null
    }

    internal fun View.findCategoriesWidgetView():
        DikcizCategoriesWidgetView? {
        if (this is DikcizCategoriesWidgetView) {
            return this
        }
        val group = this as? ViewGroup ?: return null
        for (index in 0 until group.childCount) {
            group.getChildAt(index)
                .findCategoriesWidgetView()?.let { return it }
        }
        return null
    }

    internal fun View.collectHtmlWidgetViews(): List<DikcizHtmlWidgetView> {
        if (this is DikcizHtmlWidgetView) {
            return listOf(this)
        }
        val group = this as? ViewGroup ?: return emptyList()
        return List(group.childCount) { index -> group.getChildAt(index) }
            .flatMap { child -> child.collectHtmlWidgetViews() }
    }

    internal fun View.descendantViews(): List<View> {
        val group = this as? ViewGroup ?: return listOf(this)
        return listOf(this) + List(group.childCount) { index -> group.getChildAt(index) }
            .flatMap { child -> child.descendantViews() }
    }

    private fun addAppWidgetContent(
        container: LinearLayout,
        widget: AppHomeWidget,
        style: DikcizStyle,
        isEnabled: Boolean,
    ) {
        val storedComponent =
            ComponentName.unflattenFromString(widget.component)
        // Stored-component rot / no-DEFAULT / exported=false
        // launcher activities must not render "not
        // installed" while the package is installed: resolve
        // to the package's current launchable component.
        val component = storedComponent?.let { stored ->
            DikcizAppCatalogue.resolveStoredComponent(
                this, packageName, stored,
            )
        }
        val isAvailable = component != null
        val isLaunchEnabled = isEnabled && isAvailable
        val icon = if (component != null) {
            appShortcutIcon(component, widget.id)
        } else {
            null
        }
        val appShortcutView = when (widget.displayStyle) {
            AppWidgetDisplayStyle.IconWithLabel -> createIconWithLabelAppShortcut(
                widget,
                component,
                icon,
                style,
                isLaunchEnabled,
            )

            AppWidgetDisplayStyle.TextButton -> createAppShortcutButton(
                widget,
                component,
                icon = null,
                style = style,
                isLaunchEnabled = isLaunchEnabled,
            )

            AppWidgetDisplayStyle.IconAndLabelButton -> createAppShortcutButton(
                widget,
                component,
                icon,
                style,
                isLaunchEnabled,
            )
        }
        // The placeholder fills the tile whether or not the app resolves, so
        // an unavailable dock slot keeps the same geometry (and label centre)
        // as its available neighbours instead of collapsing to wrap content.
        appShortcutView.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.MATCH_PARENT,
        )
        registerAutomationView(appSemanticID(widget.id), appShortcutView)
        if (isAvailable) {
            container.addView(appShortcutView)
        } else {
            container.addView(FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.MATCH_PARENT,
                )
                addView(appShortcutView)
                addView(TextView(this@DikcizHomeActivity).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
                    )
                    text = getString(R.string.dikciz_unavailable_app)
                    setTextColor(getColor(R.color.dikciz_muted_foreground))
                    dikcizStyleRenderer.applyTextStyle(this, style)
                })
            })
        }
    }

    private fun addAppGroupWidgetContent(
        container: LinearLayout,
        widget: AppGroupHomeWidget,
        style: DikcizStyle,
        isEnabled: Boolean,
    ) {
        val folder = AppGroupTile(this, widget).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(preview)
            addView(TextView(this@DikcizHomeActivity).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    topMargin = densityPixels(APP_SHORTCUT_ICON_LABEL_GAP_DP)
                }
                gravity = Gravity.CENTER_HORIZONTAL
                maxLines = APP_TILE_LABEL_LINES
                ellipsize = TextUtils.TruncateAt.END
                // Unified options.showLabels=false hides the
                // group title under the preview too.
                visibility = if (widget.showLabels) {
                    View.VISIBLE
                } else {
                    View.GONE
                }
                text = widget.title
                setTextColor(getColor(R.color.dikciz_foreground))
                dikcizStyleRenderer.applyTextStyle(this, style)
            })
            addView(unavailable.apply {
                text = getString(R.string.dikciz_app_group_unavailable)
                setTextColor(getColor(R.color.dikciz_muted_foreground))
                dikcizStyleRenderer.applyTextStyle(this, style)
            })
            this.isEnabled = isEnabled
            if (isEnabled) {
                isClickable = true
                isFocusable = true
                foreground = getDrawable(R.drawable.dikciz_drawer_row)
                setOnClickListener { showAppGroupContents(widget) }
            }
        }
        refreshAppGroupTile(folder)
        container.addView(folder)
        registerAutomationView(appGroupSemanticID(widget.id), folder)
    }

    /**
     * Shown member order for a group (0.71.0): configured
     * order when auto-sort is off for the group (its own
     * autoSort, else the global chrome default) or no scores
     * are cached yet; otherwise pins, then frecency plus the
     * current next-app prediction boost, stabilized against
     * the last shown order (persisted per group) so near
     * peers do not swap on noise. Preview and dialog share
     * this order, so the tile face matches the opened group.
     */
    internal fun orderedGroupMembers(
        widget: AppGroupHomeWidget,
        visibleMembers: List<DikcizLaunchableApp>,
    ): List<DikcizLaunchableApp> {
        val configuration = homeConfiguration ?: return visibleMembers
        val autoSort = widget.autoSort ?: configuration.chrome.groupAutoSort
        if (!autoSort || lastFrecencyScores.isEmpty() ||
            visibleMembers.size < 2
        ) {
            return visibleMembers
        }
        val predictionRank = lastSuggestionEntries
            .mapIndexed { index, entry ->
                entry.key.substringBefore('/') to index
            }.toMap()
        val preferences = getSharedPreferences(
            GROUP_ORDER_PREFERENCES, MODE_PRIVATE,
        )
        val previousOrder = preferences.getString(widget.id, null)
            ?.split('\n')?.filter { it.isNotEmpty() }
            ?: emptyList()
        val ordered = DikcizGroupOrdering.orderMembersAuto(
            visibleMembers,
            key = { it.component.flattenToShortString() },
            packageName = { it.component.packageName },
            label = { it.label },
            scores = lastFrecencyScores,
            pinIndexByPackage = lastFrecencyPins,
            predictionRankByPackage = predictionRank,
            previousOrder = previousOrder,
            margin = configuration.frecency.effectiveHysteresisMargin(),
        )
        val orderKeys = ordered.map {
            it.component.flattenToShortString()
        }
        if (orderKeys != previousOrder) {
            preferences.edit()
                .putString(widget.id, orderKeys.joinToString("\n"))
                .apply()
        }
        return ordered
    }

    private fun refreshAppGroupTile(tile: AppGroupTile) {
        tile.applications = resolveAppGroupMembers(tile.widget.components)
        val hidden = homeConfiguration?.frecency?.hiddenPackages.orEmpty()
        val previewApplications = orderedGroupMembers(
            tile.widget,
            tile.applications.filter {
                it.component.packageName !in hidden
            },
        )
        tile.contentDescription = getString(
            R.string.dikciz_app_group_content_description,
            tile.widget.title,
            previewApplications.size,
        )
        tile.preview.removeAllViews()
        tile.preview.addView(createAppGroupPreview(previewApplications, tile.widget))
        tile.unavailable.visibility =
            if (previewApplications.isEmpty()) View.VISIBLE else View.GONE
    }

    internal fun resolveAppGroupMembers(components: List<String>): List<DikcizLaunchableApp> {
        // Group tiles re-render on every configuration change; resolving
        // members through PackageManager each time was part of the lag.
        // The cache clears on any package change.
        val cacheKey = components.joinToString(GROUP_MEMBER_CACHE_SEPARATOR)
        val generation = synchronized(appCatalogueLock) {
            cachedAppGroupMembers[cacheKey]?.let { return it }
            appCatalogueGeneration
        }
        val members = try {
            DikcizAppCatalogue.groupMembers(packageManager, packageName, components)
        } catch (exception: SecurityException) {
            dikcizLogger.warn(
                EVENT_APP_CATALOGUE_LOAD_REJECTED,
                mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
            )
            emptyList()
        }
        synchronized(appCatalogueLock) {
            if (generation == appCatalogueGeneration) {
                cachedAppGroupMembers[cacheKey] = members
            }
        }
        return members
    }

    private fun createAppGroupPreview(
        applications: List<DikcizLaunchableApp>,
        widget: AppGroupHomeWidget,
    ): LinearLayout {
        // Unified options (0.75.0) in miniature: preview
        // columns follow options.columns (capped by the
        // preview circle), preview icons scale with
        // options.iconSizeDp relative to the 48dp member cap.
        val previewColumns = (widget.columns ?: APP_GROUP_PREVIEW_COLUMNS)
            .coerceIn(1, AppGroupLimits.PREVIEW_COMPONENTS)
        val previewIconDp = minOf(
            widget.iconSizeDp?.let { iconSizeDp ->
                (iconSizeDp * APP_GROUP_ICON_SIZE_DP /
                    APP_SHORTCUT_ICON_MAXIMUM_DP).coerceAtLeast(12)
            } ?: APP_GROUP_ICON_SIZE_DP,
            (APP_GROUP_PREVIEW_SIZE_DP - 6) / previewColumns,
        ).coerceAtLeast(10)
        return LinearLayout(this).apply {
            val size = densityPixels(APP_GROUP_PREVIEW_SIZE_DP)
            layoutParams = FrameLayout.LayoutParams(size, size, Gravity.CENTER)
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(DikcizUiStyle.SURFACE)
            }
            applications.take(AppGroupLimits.PREVIEW_COMPONENTS).chunked(previewColumns)
                .forEach { row ->
                    addView(LinearLayout(this@DikcizHomeActivity).apply {
                        gravity = Gravity.CENTER_HORIZONTAL
                        row.forEach { application ->
                            addView(ImageView(this@DikcizHomeActivity).apply {
                                layoutParams = LinearLayout.LayoutParams(
                                    densityPixels(previewIconDp),
                                    densityPixels(previewIconDp),
                                )
                                contentDescription = getString(
                                    R.string.dikciz_app_widget_icon_content_description,
                                    application.label,
                                )
                                setImageDrawable(
                                    appIconCache.icon(
                                        application.component,
                                        densityPixels(previewIconDp),
                                    ),
                                )
                            })
                        }
                    })
                }
        }
    }

    internal fun positionAppGroupPanel(dialog: AlertDialog, tile: View, area: Rect, width: Int) {
        val window = dialog.window ?: return
        val decor = window.decorView
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(area.height(), View.MeasureSpec.AT_MOST),
        )
        val height = decor.measuredHeight.coerceIn(1, area.height())
        val anchor = IntArray(2).also(tile::getLocationOnScreen)
        val tileX = anchor[0] + tile.width / 2
        val tileY = anchor[1] + tile.height / 2
        val left = (tileX - width / 2).coerceIn(area.left, area.right - width)
        val top = (tileY - height / 2).coerceIn(area.top, area.bottom - height)
        window.attributes = window.attributes.apply {
            gravity = Gravity.CENTER
            x = left + width / 2 - area.centerX()
            y = top + height / 2 - area.centerY()
            this.width = width
            this.height = height
        }
        decor.pivotX = (tileX - left).toFloat()
        decor.pivotY = (tileY - top).toFloat()
        decor.scaleX = APP_GROUP_PANEL_OPEN_SCALE
        decor.scaleY = APP_GROUP_PANEL_OPEN_SCALE
        decor.animate().scaleX(1f).scaleY(1f)
            .setDuration(APP_GROUP_PANEL_ANIMATION_MS)
            .setInterpolator(decelerateInterpolator)
            .start()
    }

    /** Opened-group member cell: grows past 76dp for big icons. */
    internal fun appGroupMemberSizeDp(widget: AppGroupHomeWidget): Int =
        maxOf(
            APP_GROUP_MEMBER_SIZE_DP,
            (widget.iconSizeDp ?: APP_SHORTCUT_ICON_MAXIMUM_DP) + 28,
        )

    internal fun createAppGroupMember(
        pageID: String,
        widget: AppGroupHomeWidget,
        application: DikcizLaunchableApp,
        drag: DikcizAppGroupMemberDrag?,
        onSelected: () -> Unit,
    ): View {
        val component = application.component.flattenToShortString()
        val iconCapDp = widget.iconSizeDp ?: APP_SHORTCUT_ICON_MAXIMUM_DP
        val icon = appIconCache.icon(
            application.component,
            densityPixels(iconCapDp),
        ) ?: appIconCache.packageIcon(
            application.component.packageName,
            densityPixels(iconCapDp),
        ) ?: checkNotNull(getDrawable(android.R.drawable.sym_def_app_icon))
        return DikcizAppShortcutTileView(
            this,
            densityPixels(APP_SHORTCUT_ICON_LABEL_GAP_DP),
            densityPixels(iconCapDp),
            standardLabelHeightPixels = tileLabelReservePixels(),
        ).apply {
            layoutParams = LinearLayout.LayoutParams(
                densityPixels(appGroupMemberSizeDp(widget)),
                densityPixels(appGroupMemberSizeDp(widget)),
            ).apply {
                marginStart = densityPixels(APP_GROUP_MEMBER_GAP_DP)
                marginEnd = densityPixels(APP_GROUP_MEMBER_GAP_DP)
                topMargin = densityPixels(APP_GROUP_MEMBER_GAP_DP)
                bottomMargin = densityPixels(APP_GROUP_MEMBER_GAP_DP)
            }
            contentDescription = application.label
            foreground = getDrawable(R.drawable.dikciz_drawer_row)
            addView(ImageView(this@DikcizHomeActivity).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setImageDrawable(icon)
            })
            addView(TextView(this@DikcizHomeActivity).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                visibility = if (widget.showLabels) {
                    View.VISIBLE
                } else {
                    View.GONE
                }
                maxLines = APP_GROUP_MEMBER_LABEL_LINES
                ellipsize = TextUtils.TruncateAt.END
                text = application.label
                setTextColor(getColor(R.color.dikciz_foreground))
            })
            setOnClickListener {
                onSelected()
                launchExplicitComponent(application.component)
            }
            val memberView = this
            fun openMemberMenu() {
                showAppMenu(
                    application,
                    AppSurface.GROUP_MEMBER,
                    anchorView = memberView,
                    pageId = pageID,
                    widgetId = widget.id,
                    isWidgetLocked = drag == null,
                    onEdit = { showEditAppGroupDialog(widget) },
                    onRemove = {
                        val stored = widget.components.firstOrNull {
                            ComponentName.unflattenFromString(it) ==
                                application.component
                        }
                        stored?.let {
                            confirmAppGroupMemberRemoval(
                                widget, application.label, it,
                            )
                        }
                    },
                    onMoveToPage = {
                        moveAppGroupMemberToPage(
                            pageID, widget.id, application, cell = null,
                        )
                    },
                )
            }
            if (drag == null) {
                setOnLongClickListener {
                    openMemberMenu()
                    true
                }
            }
            drag?.bind(
                member = this,
                icon = icon,
                onMenu = { openMemberMenu() },
                onDrop = { x, y ->
                    appGroupDropCell(pageID, x, y)?.let { cell ->
                        moveAppGroupMemberToPage(pageID, widget.id, application, cell)
                    }
                },
            )
            // Explicit menu action: touch long-press arms
            // drag, accessibility must not (P2.1). Always
            // installed (P2.2): locked/safe (drag == null)
            // touch opens the popup editing-disabled, so
            // TalkBack gets the same popup, anchored here.
            DikcizAccessibilityActions.installAppActionsAction(this) {
                openMemberMenu()
                true
            }
            registerAutomationView(appGroupMemberSemanticID(widget.id, component), this)
        }
    }

    internal fun appGroupDropCell(pageID: String, x: Float, y: Float): DikcizGridRectangle? {
        val configuration = homeConfiguration ?: return null
        val page = configuration.selectedPage()?.takeIf { it.id == pageID && !it.locked } ?: return null
        if (page.widgets.size >= configuration.limits.maxWidgetsPerPage) return null

        val viewport = Rect()
        if (!pageScrollView.getGlobalVisibleRect(viewport) || !viewport.contains(x.toInt(), y.toInt())) return null
        val location = IntArray(SCREEN_LOCATION_VALUES)
        widgetContainer.getLocationOnScreen(location)
        val gridX = x.roundToInt() - location[SCREEN_LOCATION_X]
        val gridY = y.roundToInt() - location[SCREEN_LOCATION_Y]
        if (gridX !in widgetContainer.paddingLeft until widgetContainer.width - widgetContainer.paddingRight ||
            gridY !in widgetContainer.paddingTop until widgetContainer.height - widgetContainer.paddingBottom
        ) {
            return null
        }
        val (column, row) = widgetContainer.cellAt(gridX, gridY)
        val grid = nativeGrid()
        val span = DikcizWidgetSpans.app(grid)
        val cell = span.atOrigin().copy(
            column = DikcizGridLayoutEngine.snapAnchor(
                column, span.columnSpan, grid.columns,
            ),
            row = row.coerceIn(FIRST_CELL_INDEX, grid.rows - span.rowSpan),
        )
        return cell.takeIf { page.occupiedCells().none(it::overlaps) }
    }

    internal fun moveAppGroupMemberToPage(
        pageID: String,
        groupID: String,
        application: DikcizLaunchableApp,
        cell: DikcizGridRectangle?,
    ) {
        val saved = updateConfiguration { configuration ->
            val page = configuration.selectedPage()?.takeIf { it.id == pageID && !it.locked }
            val group = page?.findWidget(groupID) as? AppGroupHomeWidget
            val component = group?.components?.firstOrNull {
                ComponentName.unflattenFromString(it) == application.component
            }
            if (page == null || group == null || group.locked || component == null) {
                throw HomeConfigException(getString(R.string.dikciz_app_group_move_unavailable))
            }
            // No drop cell: the extracted tile takes a full
            // lattice slot like any new app tile. place()
            // with no rectangle used to hand it a single
            // cell, misaligned beside four-across neighbours.
            val placement = if (cell != null) {
                DikcizGridLayoutEngine.place(
                    configuration.nativeGrid, page.occupiedCells(), cell,
                )
            } else {
                DikcizGridLayoutEngine.placePreferredSpan(
                    grid = configuration.nativeGrid,
                    occupied = page.occupiedCells(),
                    preferred = DikcizWidgetSpans.app(
                        configuration.nativeGrid,
                    ),
                    requireLatticeSpan = true,
                )
            }
            if (page.widgets.size >= configuration.limits.maxWidgetsPerPage || placement !is DikcizGridPlacement.Placed) {
                throw HomeConfigException(getString(R.string.dikciz_grid_page_full))
            }
            val title = application.label.take(configuration.limits.maxTitleCharacters).trim()
            val shortcutID = newWidgetID(title, configuration)
                ?: throw HomeConfigException(getString(R.string.dikciz_widget_id_unavailable))
            val shortcut = AppHomeWidget(
                id = shortcutID,
                title = title,
                component = component,
                displayStyle = AppWidgetDisplayStyle.IconWithLabel,
                enabled = true,
                cell = placement.rectangle,
            )
            val remaining = page.withoutAppGroupMember(
                groupID,
                component,
                appGroupSurvivorTitle(group, component, configuration.limits.maxTitleCharacters),
            )
            configuration.replacePage(pageID) { remaining.copy(widgets = remaining.widgets + shortcut) }
        }
        if (saved) dikcizLogger.info(EVENT_APP_GROUP_MEMBER_MOVED, mapOf(FIELD_WIDGET_ID to groupID))
    }

    private fun appGroupSurvivorTitle(
        group: AppGroupHomeWidget,
        extractedComponent: String,
        maxLength: Int,
    ): String? {
        val survivor = group.components.singleOrNull { it != extractedComponent } ?: return null
        return resolveAppGroupMembers(listOf(survivor)).firstOrNull()
            ?.label?.take(maxLength)?.trim()?.takeIf(String::isNotEmpty)
    }

    internal fun confirmAppGroupMemberRemoval(
        widget: AppGroupHomeWidget,
        label: String,
        component: String,
    ) {
        showActiveDialog(
            DikcizDialogs.confirm(
                context = this,
                title = getString(R.string.dikciz_app_group_remove_title, label),
                message = getString(
                    R.string.dikciz_app_group_remove_message,
                    widget.title,
                ),
                confirmLabel = getString(R.string.dikciz_dialog_remove),
                role = DikcizButtonRole.Destructive,
            ) { removeAppGroupMember(widget, component) },
            positiveRole = DikcizButtonRole.Destructive,
        )
    }

    private fun removeAppGroupMember(widget: AppGroupHomeWidget, component: String) {
        val remaining = widget.components.filterNot { candidate -> candidate == component }
        val willCollapse = remaining.size <= SINGLE_APP_GROUP_MEMBER
        val didRemove = updateSelectedPage { page ->
            val group = page.findWidget(widget.id) as? AppGroupHomeWidget
            if (page.locked || group == null || group.locked || component !in group.components) {
                throw HomeConfigException(getString(R.string.dikciz_app_group_move_unavailable))
            }
            val maxLength = homeConfiguration?.limits?.maxTitleCharacters ?: group.title.length
            page.withoutAppGroupMember(widget.id, component, appGroupSurvivorTitle(group, component, maxLength))
        }
        if (!didRemove) {
            return
        }
        dikcizLogger.info(
            if (willCollapse) EVENT_APP_GROUP_COLLAPSED else EVENT_APP_GROUP_MEMBER_REMOVED,
            mapOf(
                FIELD_WIDGET_ID to widget.id,
                FIELD_APP_GROUP_MEMBER_COUNT to remaining.size,
            ),
        )
    }

    private fun createIconWithLabelAppShortcut(
        widget: AppHomeWidget,
        component: ComponentName?,
        icon: Drawable?,
        style: DikcizStyle,
        isLaunchEnabled: Boolean,
    ): View {
        return DikcizAppShortcutTileView(
            this,
            densityPixels(APP_SHORTCUT_ICON_LABEL_GAP_DP),
            // Unified options.iconSizeDp (0.75.0) caps the
            // icon; auto keeps the 48dp lattice cap.
            densityPixels(
                widget.iconSizeDp ?: APP_SHORTCUT_ICON_MAXIMUM_DP,
            ),
            slotGeometry = true,
            standardLabelHeightPixels = tileLabelReservePixels(),
        ).apply {
            contentDescription = appShortcutContentDescription(widget)
            icon?.let { drawable ->
                addView(ImageView(this@DikcizHomeActivity).apply {
                    // The tile hands the icon a square sized to the narrower side of the
                    // cell, and FIT_CENTER keeps the drawable's own proportions inside it.
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    contentDescription = getString(
                        R.string.dikciz_app_widget_icon_content_description,
                        widget.title,
                    )
                    setImageDrawable(drawable)
                })
            }
            addView(TextView(this@DikcizHomeActivity).apply {
                text = widget.title
                // Unified options.showLabels=false: icon only
                // (the tile view centres the icon alone).
                visibility = if (widget.showLabels) {
                    View.VISIBLE
                } else {
                    View.GONE
                }
                // One line, always: a wrapped second line
                // shrinks the icon and drops the tile off the
                // row baseline beside single-line neighbours.
                maxLines = APP_TILE_LABEL_LINES
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(getColor(R.color.dikciz_foreground))
                gravity = Gravity.CENTER_HORIZONTAL
                dikcizStyleRenderer.applyTextStyle(this, style)
            })
            configureAppShortcutAction(this, widget, component, isLaunchEnabled)
        }
    }

    private fun createAppShortcutButton(
        widget: AppHomeWidget,
        component: ComponentName?,
        icon: Drawable?,
        style: DikcizStyle,
        isLaunchEnabled: Boolean,
    ): Button {
        return Button(this).apply {
            // showLabels=false hides the button text when an
            // icon carries the tile; a text-only button keeps
            // its label (an empty button names nothing).
            text = if (widget.showLabels || icon == null) {
                widget.title
            } else {
                ""
            }
            isAllCaps = false
            dikcizStyleRenderer.applyTextStyle(this, style)
            contentDescription = appShortcutContentDescription(widget)
            if (icon != null) {
                widget.iconSizeDp?.let { iconSizeDp ->
                    val side = densityPixels(iconSizeDp)
                    icon.setBounds(0, 0, side, side)
                    setCompoundDrawablesRelative(icon, null, null, null)
                } ?: setCompoundDrawablesRelativeWithIntrinsicBounds(
                    icon, null, null, null,
                )
                compoundDrawablePadding = densityPixels(APP_SHORTCUT_BUTTON_ICON_GAP_DP)
            }
            configureAppShortcutAction(this, widget, component, isLaunchEnabled)
        }
    }

    private fun configureAppShortcutAction(
        view: View,
        widget: AppHomeWidget,
        component: ComponentName?,
        isLaunchEnabled: Boolean,
    ) {
        view.isEnabled = isLaunchEnabled
        if (!isLaunchEnabled || component == null) {
            return
        }
        view.isClickable = true
        view.isFocusable = true
        if (view is DikcizAppShortcutTileView) {
            view.foreground = getDrawable(R.drawable.dikciz_drawer_row)
        }
        view.setOnClickListener { launchAppTile(widget, component) }
        // TalkBack parity with touch long-press on the tile
        // frame (P2.2 unified popup; widget edit is its
        // More > Edit tile row). The host resolves the
        // tile's page lock and widget lock at invocation.
        DikcizAccessibilityActions.installAppActionsAction(view) {
            showHomeTileAppMenu(widget, view)
            true
        }
    }

    /**
     * Tap on an app tile: plain tiles launch the app; pinned-
     * shortcut tiles (0.57.0) launch the shortcut via
     * LauncherApps. A shortcut that disappeared (app updated,
     * unpinned elsewhere, shortcut-host permission lost) falls
     * back to launching the app, with a toast saying so — never
     * a silent different action. Archived/hidden packages never
     * reach here: their tiles are redacted upstream.
     */
    private fun launchAppTile(
        widget: AppHomeWidget,
        component: ComponentName,
    ) {
        val shortcutId = widget.shortcutId
        if (shortcutId == null) {
            launchExplicitComponent(component)
            return
        }
        val launcherApps = getSystemService(
            android.content.pm.LauncherApps::class.java,
        )
        val started = launcherApps != null &&
            runCatching {
                if (!launcherApps.hasShortcutHostPermission()) {
                    return@runCatching false
                }
                launcherApps.startShortcut(
                    component.packageName, shortcutId, null, null,
                    android.os.Process.myUserHandle(),
                )
                true
            }.getOrDefault(false)
        if (!started) {
            Toast.makeText(
                this,
                getString(
                    R.string.dikciz_shortcut_tile_fallback,
                    widget.title,
                ),
                Toast.LENGTH_SHORT,
            ).show()
            launchExplicitComponent(component)
        }
    }

    private fun appShortcutIcon(component: ComponentName?, widgetID: String): Drawable? {
        if (component == null) {
            return null
        }
        val icon = appIconCache.icon(
            component,
            densityPixels(APP_SHORTCUT_ICON_MAXIMUM_DP),
        )
        if (icon == null) {
            dikcizLogger.warn(
                EVENT_APP_SHORTCUT_ICON_UNAVAILABLE,
                mapOf(FIELD_WIDGET_ID to widgetID),
            )
        }
        return icon
    }

    private fun appShortcutContentDescription(widget: AppHomeWidget): String {
        return getString(
            R.string.dikciz_app_widget_content_description,
            widget.title,
            appWidgetDisplayStyleLabel(widget.displayStyle),
        )
    }

    internal fun appWidgetDisplayStyleLabel(displayStyle: AppWidgetDisplayStyle): String {
        return getString(
            when (displayStyle) {
                AppWidgetDisplayStyle.IconWithLabel -> {
                    R.string.dikciz_app_widget_display_style_icon_label
                }

                AppWidgetDisplayStyle.TextButton -> {
                    R.string.dikciz_app_widget_display_style_button
                }

                AppWidgetDisplayStyle.IconAndLabelButton -> {
                    R.string.dikciz_app_widget_display_style_icon_label_button
                }
            },
        )
    }

    private fun addProviderWidgetContent(
        container: LinearLayout,
        widget: ProviderHomeWidget,
        style: DikcizStyle,
        isEnabled: Boolean,
    ) {
        val providerInfo = appWidgetManager.getAppWidgetInfo(widget.appWidgetID)
        if (providerInfo == null || providerInfo.provider.flattenToString() != widget.provider) {
            dikcizLogger.warn(
                EVENT_PROVIDER_WIDGET_UNAVAILABLE,
                mapOf(FIELD_WIDGET_ID to widget.id),
            )
            container.addView(TextView(this).apply {
                text = getString(R.string.dikciz_unavailable_widget)
                setTextColor(getColor(R.color.dikciz_muted_foreground))
                dikcizStyleRenderer.applyTextStyle(this, style)
            })
            return
        }
        val hostView = appWidgetHost.createView(this, widget.appWidgetID, providerInfo).apply {
            this.isEnabled = isEnabled
            alpha = if (isEnabled) ENABLED_WIDGET_ALPHA else DISABLED_WIDGET_ALPHA
        }
        val initialHeightDP = providerWidgetInitialHeightDP(widget, providerInfo)
        registerProviderWidgetSizeReporter(hostView, widget.id)
        container.addView(
            hostView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        dikcizLogger.debug(
            EVENT_PROVIDER_WIDGET_HOST_CREATED,
            mapOf(
                FIELD_HEIGHT_DP to initialHeightDP,
                FIELD_WIDGET_ID to widget.id,
            ),
        )
    }

    private fun providerWidgetInitialHeightDP(
        widget: ProviderHomeWidget,
        providerInfo: AppWidgetProviderInfo,
    ): Int {
        val cellHeightPixels = widgetContainer.cellBounds(widget.cell).height
        if (cellHeightPixels <= NO_PADDING) {
            return providerInfo.minHeight
        }
        return pixelsToDP(cellHeightPixels)
    }

    private fun registerProviderWidgetSizeReporter(
        hostView: AppWidgetHostView,
        widgetID: String,
    ) {
        var lastReportedSize: Pair<Int, Int>? = null
        hostView.addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
            if (view.width <= NO_PADDING || view.height <= NO_PADDING) {
                return@addOnLayoutChangeListener
            }
            val reportedSize = pixelsToDP(view.width) to pixelsToDP(view.height)
            if (lastReportedSize == reportedSize) {
                return@addOnLayoutChangeListener
            }
            lastReportedSize = reportedSize
            hostView.updateAppWidgetSize(
                null,
                reportedSize.first,
                reportedSize.second,
                reportedSize.first,
                reportedSize.second,
            )
            dikcizLogger.debug(
                EVENT_PROVIDER_WIDGET_SIZE_REPORTED,
                mapOf(
                    FIELD_HEIGHT_DP to reportedSize.second,
                    FIELD_WIDGET_ID to widgetID,
                    FIELD_WIDTH_DP to reportedSize.first,
                ),
            )
        }
    }

    private fun updateProviderWidgetHostHeight(
        widgetView: View,
        heightPixels: Int,
    ) {
        val hostView = providerWidgetHostView(widgetView) ?: return
        val layoutParams = hostView.layoutParams
        if (layoutParams.height == heightPixels) {
            return
        }
        layoutParams.height = heightPixels
        hostView.layoutParams = layoutParams
    }

    internal fun providerWidgetHostView(widgetView: View): AppWidgetHostView? {
        if (widgetView is AppWidgetHostView) {
            return widgetView
        }
        if (widgetView !is ViewGroup) {
            return null
        }
        for (childIndex in FIRST_WIDGET_INDEX until widgetView.childCount) {
            val hostView = providerWidgetHostView(widgetView.getChildAt(childIndex))
            if (hostView != null) {
                return hostView
            }
        }
        return null
    }

    internal fun createWidgetTitle(
        title: String,
        style: DikcizStyle = DikcizStyle(),
        onClick: (() -> Unit)? = null,
    ): TextView {
        return TextView(this).apply {
            text = title
            setTextColor(getColor(R.color.dikciz_foreground))
            textSize = WIDGET_TITLE_TEXT_SIZE_SP
            dikcizStyleRenderer.applyTextStyle(this, style)
            if (onClick != null) {
                isClickable = true
                setOnClickListener { onClick.invoke() }
            }
        }
    }

    private fun createDisabledWidgetView(): TextView {
        return TextView(this).apply {
            text = getString(R.string.dikciz_disabled_widget)
            setTextColor(getColor(R.color.dikciz_muted_foreground))
            textSize = DISABLED_WIDGET_TEXT_SIZE_SP
        }
    }

    private fun createWidgetBackground(
        isEnabled: Boolean,
        style: DikcizStyle = DikcizStyle(),
    ): Drawable {
        val frameStyle = dikcizStyleRenderer.resolveWidgetFrameStyle(
            style = style,
            isEnabled = isEnabled,
            defaultCornerRadiusPixels = densityPixels(WIDGET_CORNER_RADIUS_DP).toFloat(),
        )
        return dikcizStyleRenderer.createBackground(frameStyle)
    }

    private fun createWidgetResizeOverlay(
        widget: HomeWidget,
        resizeHandles: Set<WidgetResizeHandle>,
    ): Drawable {
        val frameStyle = dikcizStyleRenderer.resolveWidgetFrameStyle(
            style = selectedWidgetStyle(widget),
            isEnabled = widget.enabled,
            defaultCornerRadiusPixels = densityPixels(WIDGET_CORNER_RADIUS_DP).toFloat(),
        )
        return WidgetResizeSelectionDrawable(
            cornerRadiusPixels = frameStyle.cornerRadiusPixels,
            outlineWidthPixels = densityPixels(WIDGET_RESIZE_OUTLINE_WIDTH_DP).toFloat(),
            pointRadiusPixels = densityPixels(WIDGET_RESIZE_POINT_RADIUS_DP).toFloat(),
            pointColor = getColor(R.color.dikciz_resize_point),
            rejectedColor = getColor(R.color.dikciz_resize_rejected),
            resizeHandles = resizeHandles,
        )
    }

    internal fun automationSnapshot(): JSONObject {
        DikcizOperationsActivity.current()?.let { screen ->
            return JSONObject().put(KEY_SCREEN, "operations")
                .put(KEY_SELECTED_PAGE_ID, homeConfiguration?.selectedPageID ?: JSONObject.NULL)
                .put(KEY_PAGES, homeConfiguration?.let(::automationPages) ?: JSONArray())
                .put(KEY_WIDGET_REFERENCES, JSONArray())
                .put(KEY_SCROLL, screen.scrollState())
                .put(KEY_NODES, JSONArray(screen.semanticViews().toSortedMap().map { (id, view) -> describeAutomationView(id, view) }))
        }
        DikcizDeviceAccessActivity.current()?.let { setup ->
            val configuration = homeConfiguration
            val nodes = JSONArray().apply {
                setup.semanticViews().toSortedMap().forEach { (semanticID, view) ->
                    put(describeAutomationView(semanticID, view))
                }
            }
            return JSONObject()
                .put(KEY_SCREEN, DikcizDeviceAccessActivity.SCREEN)
                .put(KEY_SELECTED_PAGE_ID, configuration?.selectedPageID ?: JSONObject.NULL)
                .put(KEY_PAGES, configuration?.let(::automationPages) ?: JSONArray())
                .put(KEY_WIDGET_REFERENCES, configuration?.let(::automationWidgetReferences) ?: JSONArray())
                .put(KEY_SCROLL, setup.scrollState())
                .put(KEY_NODES, nodes)
        }
        if (isConfigurationErrorVisible) {
            return configurationErrorAutomationSnapshot()
        }
        val configuration = homeConfiguration ?: return storageAccessAutomationSnapshot()
        val selectedPage = configuration.selectedPage()
            ?: throw automationFailure(MESSAGE_SELECTED_PAGE_UNAVAILABLE)
        return JSONObject()
            .put(KEY_SCREEN, VALUE_HOME_SCREEN)
            .put(KEY_SELECTED_PAGE_ID, selectedPage.id)
            .put(KEY_PAGES, automationPages(configuration))
            .put(KEY_WIDGET_REFERENCES, automationWidgetReferences(configuration))
            .put("quarantineDigest", configuration.quarantineDigest())
            .put(
                "quarantined",
                HomeConfigQuarantine.toMcpSummary(configuration),
            )
            .put(DikcizAutomationControlPlane.KEY_GRID, automationGrid(configuration.nativeGrid))
            .put(KEY_SCROLL, automationScrollState())
            .put(KEY_NODES, automationNodes())
    }

    private fun automationPages(configuration: HomeConfiguration): JSONArray {
        return JSONArray().apply {
            configuration.pages.forEach { page ->
                put(
                    JSONObject()
                        .put(KEY_ID, page.id)
                        .put(KEY_PAGE_LOCATION, page.referenceLocation())
                        .put(KEY_TITLE, boundedAutomationText(page.title))
                        .put(KEY_SELECTED, page.id == configuration.selectedPageID),
                )
            }
        }
    }

    private fun automationWidgetReferences(configuration: HomeConfiguration): JSONArray {
        return JSONArray().apply {
            configuration.pages.forEach { page ->
                page.widgets.forEach { widget ->
                    val redactTitle = !actorMaySeeHidden() && when (widget) {
                        is AppHomeWidget ->
                            ComponentName.unflattenFromString(widget.component)
                                ?.packageName in hiddenPackages()
                        else -> false
                    }
                    put(
                        JSONObject()
                            .put(KEY_ID, widget.id)
                            .put(KEY_PAGE_ID, page.id)
                            .put(KEY_PAGE_LOCATION, page.referenceLocation())
                            .put(
                                KEY_TITLE,
                                when {
                                    redactTitle -> JSONObject.NULL
                                    widget is QuarantinedHomeWidget ->
                                        "Unavailable widget"
                                    else -> boundedAutomationText(widget.title)
                                },
                            )
                            .put(KEY_TYPE, widget.typeReferenceValue())
                            .put(DikcizAutomationControlPlane.KEY_CELL, automationCell(widget.cell))
                            .put(KEY_BOUNDS, renderedWidgetBounds(widget.id)),
                    )
                }
            }
        }
    }

    /** The logical grid every page is laid out on. */
    internal fun automationGrid(grid: DikcizNativeGrid): JSONObject {
        return JSONObject()
            .put(DikcizAutomationControlPlane.KEY_COLUMNS, grid.columns)
            .put(DikcizAutomationControlPlane.KEY_ROWS, grid.rows)
            .put(DikcizAutomationControlPlane.KEY_GAP_DP, grid.gapDP)
            .put(DikcizAutomationControlPlane.KEY_OUTER_PADDING_DP, grid.outerPaddingDP)
    }

    private fun automationCell(cell: DikcizGridRectangle): JSONObject {
        return JSONObject()
            .put(DikcizAutomationControlPlane.KEY_COLUMN, cell.column)
            .put(DikcizAutomationControlPlane.KEY_ROW, cell.row)
            .put(DikcizAutomationControlPlane.KEY_COLUMN_SPAN, cell.columnSpan)
            .put(DikcizAutomationControlPlane.KEY_ROW_SPAN, cell.rowSpan)
    }

    /**
     * The rendered screen rectangle for a widget, or null when it is not on the selected
     * page. Clients pair this with the logical cell; only the cell is persistent.
     */
    private fun renderedWidgetBounds(widgetID: String): Any {
        val view = automationViews[widgetSemanticID(widgetID)] ?: return JSONObject.NULL
        val bounds = Rect()
        if (!view.getGlobalVisibleRect(bounds)) {
            return JSONObject.NULL
        }
        return JSONObject()
            .put(KEY_LEFT, bounds.left)
            .put(KEY_TOP, bounds.top)
            .put(KEY_RIGHT, bounds.right)
            .put(KEY_BOTTOM, bounds.bottom)
    }

    internal fun automationScrollState(): JSONObject {
        DikcizOperationsActivity.current()?.let { return it.scrollState() }
        DikcizDeviceAccessActivity.current()?.let { return it.scrollState() }
        return JSONObject()
            .put(KEY_Y, pageScrollView.scrollY)
            .put(KEY_RANGE, pageScrollView.verticalScrollRange())
            .put(KEY_EXTENT, pageScrollView.height)
    }

    internal fun automationNodes(): JSONArray {
        // Live whole-dialog flag for node redaction below.
        refreshActiveDialogReferencesHidden()
        refreshProviderAutomationViews()
        return JSONArray().apply {
            automationViews
                .plus(providerAutomationViews.mapValues { (_, providerView) -> providerView.view })
                .toSortedMap()
                .forEach { (semanticID, view) ->
                    put(describeAutomationView(semanticID, view))
                }
        }
    }

    internal fun actorMayReadUsage(): Boolean =
        DikcizActorPipeline.mayReadUsage(DikcizActorContext.current())

    /** Hidden-app authority for the current actor; fails closed. */
    internal fun actorMaySeeHidden(): Boolean =
        DikcizActorPipeline.maySeeHidden(DikcizActorContext.current())

    internal fun hiddenPackages(): Set<String> =
        homeConfiguration?.frecency?.hiddenPackages ?: emptySet()

    /**
     * Placed widgets whose identity is a hidden package, resolved
     * from configuration — not from rendered text. A custom title
     * ("Bank" renamed to "Notes") defeats label/package text
     * matching, so snapshot redaction, screenshot masking and tap
     * gating must resolve widget semantic IDs back to their
     * component/provider package.
     */
    private fun hiddenPlacedWidgetIDs(): Set<String> {
        val configuration = homeConfiguration ?: return emptySet()
        val hidden = configuration.frecency.hiddenPackages
        if (hidden.isEmpty()) return emptySet()
        return configuration.pages.flatMap { it.widgets }
            .filter { DikcizWebWidgetContext.widgetNamesHidden(it, hidden) }
            .map { it.id }
            .toSet()
    }

    /** Custom titles of hidden placed widgets (masking needles). */
    internal fun hiddenPlacedWidgetTitles(): List<String> {
        val configuration = homeConfiguration ?: return emptySet<String>().toList()
        val hidden = configuration.frecency.hiddenPackages
        if (hidden.isEmpty()) return emptyList()
        return configuration.pages.flatMap { it.widgets }
            .filter { DikcizWebWidgetContext.widgetNamesHidden(it, hidden) }
            .map { it.title }
            .filter { it.isNotBlank() }
    }

    /**
     * Whether the showing dialog references a hidden app, whole:
     * tagged with a now-hidden package at its show site
     * (app-actions / destructive / launchable-actions), or its
     * rendered text names a hidden package, label or custom
     * placed-widget title (hidden-apps list, group/editor
     * dialogs). Recomputed live so hiding/unhiding while the
     * dialog is open takes effect without waiting for a render.
     */
    internal fun referencesHiddenApp(semanticID: String, view: View?): Boolean {
        val hidden = hiddenPackages()
        if (hidden.isEmpty()) return false
        if (activeDialogReferencesHidden) {
            val dialogDecor = activeDialog?.window?.decorView
            if (dialogDecor != null && view?.rootView === dialogDecor) {
                return true
            }
            if (semanticID.startsWith(SEMANTIC_APP_ACTION_PREFIX) ||
                semanticID == SEMANTIC_APP_HIDE_TOGGLE ||
                semanticID == SEMANTIC_DIALOG_CLOSE
            ) {
                return true
            }
        }
        if (semanticID.startsWith(SEMANTIC_HIDDEN_APP_UNHIDE_PREFIX)) return true
        if (hidden.any { semanticID.contains(it) }) return true
        // Placed widget IDs (widget:<id>[:action...], appearance and
        // editor variants embed the id too): resolve from config so
        // a custom title cannot evade masking/redaction/tap gating.
        val hiddenWidgetIDs = hiddenPlacedWidgetIDs()
        if (hiddenWidgetIDs.any { widgetID ->
                semanticID == widgetSemanticID(widgetID) ||
                    semanticID.startsWith("${widgetSemanticID(widgetID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR") ||
                    semanticID.contains(":$widgetID:") ||
                    semanticID.endsWith(":$widgetID")
            }
        ) {
            return true
        }
        val texts = listOfNotNull(
            view?.contentDescription?.toString(),
            (view as? TextView)?.text?.toString(),
        )
        if (texts.isEmpty()) return false
        val hiddenLabels = launchableApps()
            .filter { it.component.packageName in hidden }
            .map { it.label } + hiddenPlacedWidgetTitles()
        return texts.any { text ->
            hidden.any { text.contains(it) } ||
                hiddenLabels.any { label ->
                    label.isNotBlank() && text.contains(label)
                }
        }
    }

    /**
     * Agent-card and policy-dialog controls require a real owner
     * touch: semantic tap/long-press/set-text/scroll-to is refused
     * for every actor, owner token included.
     */
    internal fun requireRealOwnerTouchSemantic(semanticID: String) {
        if (DikcizAgentCards.isCardSemanticId(semanticID)) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "Agent card actions require a real owner touch",
            )
        }
        if (DikcizPolicy.isPolicySemanticId(semanticID)) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "Policy dialog actions require a real owner touch",
            )
        }
    }

    /** Drop stale policy-dialog semantic views (dismiss/re-render). */
    internal fun deregisterPolicySemanticViews() {
        automationViews.keys.removeAll {
            DikcizPolicy.isPolicySemanticId(it)
        }
    }

    internal fun requireHiddenTapAuthority(semanticID: String) {
        if (actorMaySeeHidden()) return
        // Live whole-dialog flag: an app hidden after its
        // app-actions dialog opened gates the dialog's generic
        // buttons even if no render republished since.
        if (refreshActiveDialogReferencesHidden()) {
            publishHiddenAppProtection()
        }
        val view = automationViews[semanticID]
        if (referencesHiddenApp(semanticID, view)) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "Hidden app requires frecency/hidden authority",
            )
        }
    }

    /**
     * Whole-container card surfaces (accessibility tree, every
     * screenshot) are owner-only unredacted/unmasked: they render
     * every actor's cards together, so the binary agent-cards
     * grant would leak other actors' cards. Non-owners read their
     * own cards via the per-card semantic snapshot below and
     * agentCardsList.
     */
    internal fun actorMayReadAgentCardsOnScreen(): Boolean =
        DikcizActorPipeline.mayReadAgentCardsOnScreen(
            DikcizActorContext.current(),
        )

    /**
     * Card titles/action IDs in a snapshot require agent-cards
     * authority, and a scoped actor sees only its own cards (the
     * same boundary as agentCardsList); the owner sees all.
     */
    internal fun actorMayReadAgentCard(semanticID: String): Boolean {
        val actor = DikcizActorContext.current() ?: return false
        if (!DikcizActorPipeline.mayReadAgentCards(actor)) return false
        if (actor.effective.isOwner) return true
        return agentCardSemanticActors[semanticID] == actor.effective.label
    }

    internal fun automationResourceID(view: View): Any {
        val viewID = view.id
        if (viewID == View.NO_ID) {
            return JSONObject.NULL
        }
        return try {
            view.resources.getResourceName(viewID)
        } catch (ignored: Resources.NotFoundException) {
            JSONObject.NULL
        }
    }

    internal fun automationRole(view: View): String {
        return when (view) {
            is DikcizPageScrollView -> AUTOMATION_ROLE_SCROLL_CONTAINER
            is DikcizPageIndicatorView -> AUTOMATION_ROLE_PAGE_INDICATOR
            is DikcizWidgetFrameLayout -> AUTOMATION_ROLE_WIDGET
            is AppWidgetHostView -> AUTOMATION_ROLE_APP_WIDGET
            is Switch -> AUTOMATION_ROLE_SWITCH
            is EditText -> AUTOMATION_ROLE_TEXT_INPUT
            is RadioButton -> AUTOMATION_ROLE_RADIO_BUTTON
            is Button -> AUTOMATION_ROLE_BUTTON
            is ImageView -> if (view.isClickable) {
                AUTOMATION_ROLE_IMAGE_BUTTON
            } else {
                AUTOMATION_ROLE_IMAGE
            }

            is TextView -> if (view.isClickable) {
                AUTOMATION_ROLE_BUTTON
            } else {
                AUTOMATION_ROLE_STATIC_TEXT
            }

            else -> AUTOMATION_ROLE_VIEW
        }
    }

    internal fun prepareLauncherHandoff(command: DikcizAutomationCommand): JSONObject {
        val targetPackage = DikcizDeviceInspection.validatePackageName(command.request)
        if (targetPackage !in DikcizDeviceInspection.LAUNCHER_PACKAGES) {
            throw DikcizAutomationRequestException("unsupported_launcher_package", "handoff requires a Frecency release or debug package")
        }
        if (packageManager.getLaunchIntentForPackage(targetPackage) == null) {
            throw DikcizAutomationRequestException("package_not_found", "target launcher is not installed or enabled")
        }
        if (targetPackage != packageName) {
            validateLauncherHandoffAccess(targetPackage)
        }
        return JSONObject()
            .put("state", if (targetPackage == packageName) "already_active" else "scheduled")
            .put(DikcizDeviceInspection.KEY_PACKAGE_NAME, targetPackage)
            .put(DikcizDeviceInspection.KEY_INSTANCE_ID, DikcizControlPlaneRuntime.runtimeInstanceId)
    }

    @Suppress("DEPRECATION")
    private fun validateLauncherHandoffAccess(targetPackage: String) {
        val info = DikcizDeviceInspection.packageInfo(this, targetPackage)
        if (info.getLong("versionCode") < MINIMUM_LAUNCHER_HANDOFF_VERSION_CODE) {
            throw DikcizAutomationRequestException("unsupported_launcher_version", "target launcher must support shared listener addresses (0.15.3 or newer)")
        }
        val hasAccess = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val application = packageManager.getApplicationInfo(targetPackage, 0)
                getSystemService(android.app.AppOpsManager::class.java).checkOpNoThrow(
                    APP_OP_MANAGE_EXTERNAL_STORAGE,
                    application.uid,
                    targetPackage,
                ) == android.app.AppOpsManager.MODE_ALLOWED
            } else {
                packageManager.checkPermission(Manifest.permission.READ_EXTERNAL_STORAGE, targetPackage) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
            }
        } catch (ignored: SecurityException) {
            false
        }
        if (!hasAccess) {
            throw DikcizAutomationRequestException("target_access_required", "grant file access to the target launcher before handing off control")
        }
    }

    // detekt: boundary - any handoff start failure restores listeners via restoreAfterFailedHandoff (logged there)
    @Suppress("TooGenericExceptionCaught")
    private fun performLauncherHandoff(targetPackage: String) {
        DikcizControlPlaneRuntime.cancelControlPlaneStartRetry()
        // Stop-rule table: listeners, tsnet, FGS and the
        // automation service stop atomically before the target
        // launcher is started.
        DikcizControlPlaneRuntime.stopForLauncherHandoff()
        try {
            val target = packageManager.getLaunchIntentForPackage(targetPackage)
                ?: throw android.content.ActivityNotFoundException()
            startTrackedActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (exception: RuntimeException) {
            restoreAfterFailedHandoff(exception::class.java.simpleName)
            return
        }
        dikcizLogger.info("launcher_handoff_started", mapOf("target_package" to targetPackage))
        waitForLauncherHandoff(SystemClock.elapsedRealtime() + LAUNCHER_HANDOFF_TIMEOUT_MILLISECONDS)
    }

    private fun waitForLauncherHandoff(deadline: Long) {
        if (isDestroyed || isFinishing) return
        val endpoints = listOf(
            controlPorts.websocketEndpoint(controlPorts.status()),
            controlPorts.mcpEndpoint(controlPorts.status()),
        )
        configurationPollExecutor.execute {
            val ready = endpoints.all { endpoint ->
                try {
                    // Probe a real interface for wildcard bindings so a loopback fallback cannot strand remote clients.
                    val address = if (!endpoint.address.isAnyLocalAddress) {
                        endpoint.address
                    } else {
                        java.net.NetworkInterface.getNetworkInterfaces()
                            ?.let { java.util.Collections.list(it) }.orEmpty()
                            .asSequence()
                            .flatMap { java.util.Collections.list(it.inetAddresses).asSequence() }
                            .firstOrNull {
                                !it.isLoopbackAddress && !it.isLinkLocalAddress &&
                                    (it is java.net.Inet4Address) == (endpoint.address is java.net.Inet4Address)
                            }
                    } ?: return@all false
                    java.net.Socket().use { socket ->
                        socket.connect(java.net.InetSocketAddress(address, endpoint.port), LAUNCHER_HANDOFF_CONNECT_TIMEOUT_MILLISECONDS)
                    }
                    true
                } catch (ignored: java.io.IOException) {
                    false
                } catch (ignored: SecurityException) {
                    false
                }
            }
            mainHandler.post {
                if (isDestroyed || isFinishing) return@post
                if (ready) {
                    dikcizLogger.info("launcher_handoff_completed")
                    finish()
                    return@post
                }
                if (SystemClock.elapsedRealtime() >= deadline) {
                    restoreAfterFailedHandoff("listener_timeout")
                    return@post
                }
                mainHandler.postDelayed({ waitForLauncherHandoff(deadline) }, LAUNCHER_HANDOFF_POLL_MILLISECONDS)
            }
        }
    }

    private fun restoreAfterFailedHandoff(reason: String) {
        dikcizLogger.warn("launcher_handoff_failed", mapOf("reason" to reason))
        isRemoteRestartScheduled = false
        startControlPlanesIfNeeded()
        if (!isSafeMode && !isConfigurationErrorVisible) {
            homeConfiguration?.let(this@DikcizHomeActivity::syncAutomationService)
        }
    }

    internal fun accessibilitySnapshot(): JSONObject {
        return try {
            // Same dock redaction as the semantic snapshot: the
            // accessibility tree otherwise hands ordered recents
            // (button content descriptions, bounds order) to a bare
            // ui.read/ui.control or commandUiControl holder.
            DikcizAccessibilityAutomation.snapshot(
                redactDock = !actorMayReadUsage(),
                redactAgentCards = !actorMayReadAgentCardsOnScreen(),
                redactHidden = !actorMaySeeHidden(),
            )
        } catch (exception: DikcizAccessibilityAutomationException) {
            dikcizLogger.warn(
                EVENT_ACCESSIBILITY_SNAPSHOT_REJECTED,
                mapOf(FIELD_REASON to exception.code),
            )
            throw DikcizAutomationRequestException(exception.code, exception.message.orEmpty(), cause = exception)
        }
    }

    internal fun accessibilityAction(command: DikcizAutomationCommand): JSONObject {
        val action = command.request.getString(DikcizAutomationControlPlane.KEY_ACTION)
        return try {
            DikcizAccessibilityAutomation.performAction(
                snapshotID = command.request.getString(DikcizAutomationControlPlane.KEY_SNAPSHOT_ID),
                nodeID = command.request.getString(DikcizAutomationControlPlane.KEY_NODE_ID),
                actionName = action,
                actor = command.actor,
                allowDikcizControl = command.access?.isOwner != false,
                allowDockLongClick = actorMayReadUsage(),
                text = if (command.request.has(DikcizAutomationControlPlane.KEY_TEXT)) {
                    command.request.getString(DikcizAutomationControlPlane.KEY_TEXT)
                } else {
                    null
                },
            ).also { result ->
                dikcizLogger.info(
                    EVENT_ACCESSIBILITY_ACTION_COMPLETED,
                    mapOf(
                        FIELD_COMMAND_TYPE to command.type,
                        FIELD_OUTCOME to result.getString(KEY_OUTCOME),
                        FIELD_REASON to action,
                    ),
                )
            }
        } catch (exception: DikcizAccessibilityAutomationException) {
            dikcizLogger.warn(
                EVENT_ACCESSIBILITY_ACTION_REJECTED,
                mapOf(
                    FIELD_COMMAND_TYPE to command.type,
                    FIELD_REASON to exception.code,
                ),
            )
            throw DikcizAutomationRequestException(exception.code, exception.message.orEmpty(), cause = exception)
        }
    }

    internal fun automationHomeMap(): JSONObject {
        val configuration = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
        return JSONObject().put(
            KEY_PAGES,
            DikcizWebWidgetContext.pageMap(
                configuration, hiddenPackages = hiddenRedactionSet(),
            ),
        ).put(
            "quarantineDigest",
            configuration.quarantineDigest(),
        ).put(
            "quarantined",
            HomeConfigQuarantine.toMcpSummary(configuration),
        )
    }

    internal fun automationWidget(command: DikcizAutomationCommand): JSONObject {
        val configuration = loadAutomationConfiguration()
        val address = command.request.getString(DikcizAutomationControlPlane.KEY_WIDGET_ADDRESS)
        val target = configuration.widgetTarget(address) ?: throw automationFailure(MESSAGE_WIDGET_NOT_FOUND)
        val page = configuration.pages.first { candidate -> candidate.id == target.pageID }
        val widget = page.widgets.first { candidate -> candidate.id == target.widgetID }
        return enrichedWidgetDocument(page, widget).also { document ->
            when (widget) {
                is HtmlHomeWidget -> {
                    document.put(
                        HomeConfigStore.HTML_EVENT_SUBSCRIPTIONS_KEY,
                        homeConfigStore.htmlEventSubscriptionsDocument(widget),
                    )
                    val configRead = DikcizAutomationControlPlane.TYPE_CONFIG_GET
                    val access = command.access
                    if (access == null || (DikcizRemotePolicy.permits(access, configRead, null) &&
                            access.rules.permits(configRead, null))
                    ) {
                        document.put(HomeConfigStore.WIDGET_SOURCE_KEY, homeConfigStore.htmlSourceDocument(widget))
                    }
                }
                // AppGroup components already filtered by
                // enrichedWidgetDocument; never overwrite them with
                // the unfiltered member list (hidden leak).
                else -> Unit
            }
        }
    }

    /**
     * Creates one top-level item on the requested or currently selected page.
     *
     * The item always lands in the first fitting free cells of its page, so the
     * caller never chooses an anchor. Use `widgetMove` and `widgetResize` afterwards.
     * An HTML widget may name a library template with `packageId` (see
     * `launcherCatalogue`); the copy keeps the template source, height mode
     * and default span, with `title` overriding the template title. App
     * shortcuts keep the `appAction` addShortcut route and Android provider
     * widgets use `providerManage`.
     */
    internal fun launcherFailure(
        code: String,
        message: String,
        cause: Throwable? = null,
    ): DikcizAutomationRequestException {
        return DikcizAutomationRequestException(code, message, cause = cause)
    }

    internal fun pageManageDocument(
        configuration: HomeConfiguration,
        page: HomePage,
        action: String,
    ): JSONObject {
        return JSONObject()
            .put(DikcizAutomationControlPlane.KEY_ACTION, action)
            .put(DikcizAutomationControlPlane.KEY_PAGE_ID, page.id)
            .put(DikcizAutomationControlPlane.KEY_TITLE, page.title)
            .put("address", page.pageAddress())
            .put(
                "position",
                JSONObject()
                    .put(DikcizAutomationControlPlane.KEY_COLUMN, page.position.column)
                    .put(DikcizAutomationControlPlane.KEY_ROW, page.position.row),
            )
            .put(DikcizAutomationControlPlane.KEY_LOCKED, page.locked)
            .put("widgetCount", page.widgets.size)
            .put("home", page.id == configuration.homePageID)
            .put("selected", page.id == configuration.selectedPageID)
            .put("homePageId", configuration.homePageID)
            .put("selectedPageId", configuration.selectedPageID)
            .put("pageCount", configuration.pages.size)
    }

    /**
     * Page structure management for agents: the same operations the page
     * menu offers, with locks and safe mode enforced. Safe mode is rejected
     * by the command gate before this runs. Every mutation revalidates
     * against the freshly loaded configuration inside the save transform,
     * so a concurrent edit cannot be overwritten from a stale snapshot.
     */

    /**
     * Atomic layout batch (design §4.2). N1: every operation is
     * re-checked as its existing single command under the originating
     * actor before anything applies. Mandatory CAS, dry-run diff,
     * one save, one undo entry; any failure saves nothing.
     */
    /** Hidden set to redact for the current actor (empty = authority). */
    internal fun hiddenRedactionSet(): Set<String> =
        if (actorMaySeeHidden()) emptySet() else hiddenPackages()

    internal fun enrichedWidgetDocument(page: HomePage, widget: HomeWidget): JSONObject {
        if (widget is QuarantinedHomeWidget) {
            // Redacted placeholder only (review NB2).
            return DikcizWebWidgetContext.widgetDocument(page, widget)
                .put(DikcizAutomationControlPlane.KEY_PAGE_ID, page.id)
        }
        val document = DikcizWebWidgetContext.widgetDocument(
            page, widget, hiddenPackages = hiddenRedactionSet(),
        )
            .put(DikcizAutomationControlPlane.KEY_PAGE_ID, page.id)
            .put(DikcizAutomationControlPlane.KEY_LOCKED, widget.locked)
            .put(
                DikcizAutomationControlPlane.KEY_STYLE,
                widget.style?.let { style -> with(DikcizStyleCodec) { style.toJson() } }
                    ?: JSONObject.NULL,
            )
        // Placed hidden apps stay placed, but their identity does
        // not ride widgetGet to actors without hidden authority.
        val redactHidden = !actorMaySeeHidden()
        val hidden = hiddenPackages()
        when (widget) {
            is AppHomeWidget -> {
                val isHidden = redactHidden &&
                    ComponentName.unflattenFromString(widget.component)
                        ?.packageName in hidden
                if (isHidden) document.put(KEY_TITLE, JSONObject.NULL)
                document
                    .put(
                        DikcizAutomationControlPlane.KEY_COMPONENT,
                        if (isHidden) JSONObject.NULL else widget.component,
                    )
                    .put(DikcizAutomationControlPlane.KEY_DISPLAY_STYLE, widget.displayStyle.persistedValue)
            }
            is AppGroupHomeWidget -> document
                .put("autoSort", widget.autoSort ?: JSONObject.NULL)
                .put(
                KEY_GROUP_COMPONENTS,
                JSONArray(widget.components.filter { component ->
                    !redactHidden ||
                        ComponentName.unflattenFromString(component)
                            ?.packageName !in hidden
                }),
            )
            is ProviderHomeWidget -> {
                val isHidden = redactHidden &&
                    dikcizPackageOfComponent(widget.provider) in hidden
                if (isHidden) document.put(KEY_TITLE, JSONObject.NULL)
                document
                    .put(
                        DikcizAutomationControlPlane.KEY_PROVIDER,
                        if (isHidden) JSONObject.NULL else widget.provider,
                    )
                    .put("appWidgetId", widget.appWidgetID)
            }
            is HtmlHomeWidget -> document
                .put("heightMode", widget.heightMode.persistedValue)
                .put(
                    DikcizAutomationControlPlane.KEY_SHOW_TITLE,
                    widget.showTitle,
                )
            is SuggestionsHomeWidget -> document
                .put(
                    DikcizAutomationControlPlane.KEY_SHOW_WHY_LABELS,
                    widget.showWhyLabels,
                )
                .put(
                    DikcizAutomationControlPlane.KEY_MAX_COUNT,
                    widget.maxCount ?: JSONObject.NULL,
                )
            is QuarantinedHomeWidget -> document
                .put("kind", "widget")
                .put("headline", widget.plainHeadline)
            is CategoriesHomeWidget -> document
                .put(
                    DikcizAutomationControlPlane.KEY_TOP_COUNT,
                    widget.topCount ?: JSONObject.NULL,
                )
                .put(
                    DikcizAutomationControlPlane.KEY_SHOW_SEARCH,
                    widget.showSearch,
                )
                .put(
                    "categoryCount",
                    homeConfiguration?.let {
                        DikcizCategories.effective(it).size
                    } ?: 0,
                )
        }
        return document
    }

    /**
     * Widget structure management: delete, field patch validated per widget
     * type, and saving an HTML widget into the template library. A locked
     * page or widget refuses every change except a patch whose only field
     * unlocks the widget. Provider deletion releases its appWidgetId
     * through the normal configuration cleanup.
     */
    internal fun validatedPatchResizeCell(
        configuration: HomeConfiguration,
        page: HomePage,
        widget: HomeWidget,
        request: JSONObject,
    ): DikcizGridRectangle? {
        val sizePatch = try {
            DikcizWidgetOptionsCodec.parseSizePatch(
                request, "widgetManage patch",
            )
        } catch (exception: HomeConfigException) {
            throw launcherFailure(
                "validation_failed", exception.message.orEmpty(),
                cause = exception,
            )
        } ?: return null
        val requested = DikcizWidgetOptionsCodec.resizedCell(
            widget.cell, sizePatch,
        )
        val placement = DikcizGridLayoutEngine.moveCandidate(
            grid = configuration.nativeGrid,
            occupied = page.occupiedCells(),
            current = widget.cell,
            target = requested,
        )
        if (placement is DikcizGridPlacement.Rejected) {
            throw gridFailure(placement.failure)
        }
        return (placement as DikcizGridPlacement.Placed).rectangle
    }

    /**
     * Applies a catalogue theme the way the theme picker does, except style
     * overrides on locked pages and locked widgets are preserved: a lock
     * means that item is not edited, including by a theme.
     */
    internal fun localCatalogueFiles(directory: java.io.File, supported: (String) -> Boolean): List<String> {
        return directory.listFiles().orEmpty()
            .filter { file -> file.isFile && supported(file.name) }
            .map { file -> file.name }
            .sorted()
            .take(MAXIMUM_CATALOGUE_FILES)
    }

    internal fun frecencyConfiguration(): DikcizFrecencyConfiguration =
        (homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE))
            .frecency

    internal fun usageAccessGranted(): Boolean =
        DikcizDeviceAccess.state(
            applicationContext,
            DikcizDeviceAccessRequirement.UsageAccess,
        ) == DikcizDeviceAccessState.Granted

    internal fun notificationSignalAvailable(): Boolean =
        DikcizDeviceAccess.state(
            applicationContext,
            DikcizDeviceAccessRequirement.NotificationListener,
        ) == DikcizDeviceAccessState.Granted

    private fun frecencySignals(
        configuration: DikcizFrecencyConfiguration,
        windowDays: Int = configuration.windowDays,
    ): Pair<Map<String, DikcizAppSignals>, DikcizDetailedUsage> {
        val detailed = DikcizAppUsage.detailed(
            applicationContext, windowDays, includePrevious = false,
        )
        val local = DikcizFrecencySignals.read(applicationContext, windowDays)
        val search = local["search"].orEmpty()
        val notifications = local["notifications"].orEmpty()
        val packages = detailed.current.keys + search.keys + notifications.keys
        val merged = packages.associateWith { packageName ->
            val base = detailed.current[packageName]
                ?: DikcizAppSignals(packageName)
            base.copy(
                searchSelectionsByDay = search[packageName].orEmpty(),
                notificationsByDay = notifications[packageName].orEmpty(),
            )
        }
        return merged to detailed
    }

    internal fun frecencyBreakdowns(
        configuration: DikcizFrecencyConfiguration,
        applications: List<DikcizLaunchableApp>,
        explainOrder: Boolean = false,
    ): Pair<List<DikcizFrecencyBreakdown>, DikcizDetailedUsage> {
        val (signals, detailed) = frecencySignals(configuration)
        val wallNow = System.currentTimeMillis()
        // Freeze: scores evaluate as of the freeze start.
        val now = DikcizFreeze.effectiveNow(configuration, wallNow)
        val events = runCatching {
            DikcizLaunchEventLog.read(applicationContext).filter {
                it.packageName !in configuration.dontLearnPackages &&
                    it.packageName !in configuration.hiddenPackages
            }
        }.getOrElse { emptyList() }
        val seasonal: Map<String, Map<Int, Int>> =
            if (configuration.seasonalReactivation) {
            runCatching { DikcizSeasonalMemory.read(applicationContext) }
                .getOrElse { emptyMap() }
        } else {
            emptyMap()
        }
        val month = dikcizCurrentMonth(wallNow)
        // Batch: one pass + at most one sort for all packages,
        // identical per-package results (OD-10 wave C).
        val adjustments = DikcizSignalAdjustments.adjustments(
            applications.map { it.component.packageName },
            events, wallNow,
            monthCountsByPackage = seasonal,
            currentMonth = month,
            negativeSignalsEnabled = configuration.negativeSignals,
            coldStartEnabled = configuration.coldStartGrace,
            seasonalEnabled = configuration.seasonalReactivation,
        )
        val breakdowns = applications.map { application ->
            val packageName = application.component.packageName
            DikcizFrecencyScoring.breakdown(
                application,
                signals[packageName],
                configuration,
                now,
                adjustment = adjustments.getValue(packageName),
            )
        }
        val ranked = if (explainOrder) {
            DikcizFrecencyScoring.rankExplain(breakdowns)
        } else {
            DikcizFrecencyScoring.rank(breakdowns)
        }
        return ranked to detailed
    }

    /**
     * Scores + pins by package for drawer search ranking. No-usage
     * fallback is consistent with explain/catalogue: pins and
     * boosts still rank (scores are zero without signals), instead
     * of silently dropping to label order.
     */
    private fun frecencyScoresByPackage(): Pair<Map<String, Double>, Map<String, Int>> {
        val configuration = homeConfiguration?.frecency
            ?: return emptyMap<String, Double>() to emptyMap()
        val (breakdowns, _) = frecencyBreakdowns(configuration, launchableApps())
        return breakdowns.associate { it.packageName to it.score } to
            breakdowns.mapNotNull { breakdown ->
                // Permanent pins first, then temp pins offset
                // behind them (search tie-break order only).
                val index = breakdown.pinIndex
                    ?: breakdown.tempPinIndex?.let {
                        DikcizFrecencyConfiguration.MAXIMUM_PINS + it
                    }
                index?.let { breakdown.packageName to it }
            }.toMap()
    }

    /**
     * Context multipliers (item 5) for drawer search: hour
     * bucket + previous-app transitions from the event log,
     * capped at 2x inside the ranker, exact-prefix tier above
     * it. Only packages with evidence appear.
     */
    private fun searchContextByPackage(): Map<String, Double> {
        val dontLearn = homeConfiguration?.frecency?.dontLearnPackages
            ?: emptySet()
        val events = DikcizLaunchEventLog.read(applicationContext)
            .filter { it.packageName !in dontLearn }
        if (events.size < 4) return emptyMap()
        val calendar = java.util.Calendar.getInstance()
        val frecency = homeConfiguration?.frecency
        val context = DikcizSearchContext(
            hourOfDay = calendar.get(java.util.Calendar.HOUR_OF_DAY),
            charging = if (frecency?.chargingContext == true) {
                DikcizLiveContext.charging(applicationContext)
            } else {
                false
            },
            previousPackage = events.lastOrNull()?.packageName,
            bluetoothBucket = if (frecency?.bluetoothContext == true) {
                DikcizLiveContext.bluetoothBucket(applicationContext)
            } else {
                null
            },
            useCharging = frecency?.chargingContext == true,
            useBluetooth = frecency?.bluetoothContext == true,
        )
        val hourOf: (Long) -> Int = { timestamp ->
            java.util.Calendar.getInstance().apply {
                timeInMillis = timestamp
            }.get(java.util.Calendar.HOUR_OF_DAY)
        }
        // Batch form memoises hourOf per distinct timestamp.
        return DikcizContextBoost.multipliers(
            events.map { it.packageName }.distinct(),
            events, context, hourOf,
        ).filterValues { it > 1.0 }
    }

    internal fun requireHiddenAuthority(command: DikcizAutomationCommand) =
        DikcizActorPipeline.requireHiddenAuthority(command.actor)

    internal fun t4ActorLabel(command: DikcizAutomationCommand): String =
        command.actor?.effective?.label ?: "ownerUi:home"

    // ---- settings + diagnostics tranche handlers -------------------
    // Definitions/parsers: DikcizSettingsCommands /
    // DikcizDiagnosticsCommands. Authorization already ran in the
    // actor pipeline (phone-only predicate, owner-only sensitive
    // rows, appearance scope guard); handlers re-check the
    // load-bearing rows because direct in-process execute paths
    // bypass dispatch.

    internal fun controlPortsDocument(): JSONObject {
        val status = controlPorts.status()
        return JSONObject()
            .put("listenAddress", status.listenAddress)
            .put("websocketPort", status.websocketPort)
            .put("mcpPort", status.mcpPort)
            .put("custom", status.custom)
            .put("valid", status.valid)
            .put("state", status.state)
            .put("keepaliveEnabled", status.keepaliveEnabled)
    }

    internal fun tsnetStatusDocument(
        includeLogs: Boolean,
        maxLogLines: Int = 50,
    ): JSONObject {
        val config = DikcizTsnetNode.config(this)
        val goStatus = runCatching {
            JSONObject(DikcizTsnetNode.statusJson(this))
        }.getOrNull()
        val (lastStartError, lastStartErrorAt) =
            DikcizTsnetNode.lastStartError()
        val supervisor = tsnetSupervisor.snapshot()
        return DikcizDiagnosticsCommands.tsnetProjection(
            enabled = config.enabled,
            hostname = config.hostname,
            tags = config.tags,
            enrolled = DikcizTsnetNode.isEnrolled(this),
            compiledIn = DikcizTsnetNode.isCompiledIn(),
            supportedAbi = DikcizTsnetNode.isSupportedAbi(),
            goStatus = goStatus,
            lastStartError = lastStartError,
            lastStartErrorAt = lastStartErrorAt,
            includeLogs = includeLogs,
            maxLogLines = maxLogLines,
            goLogs = if (includeLogs) {
                runCatching {
                    JSONObject(
                        DikcizTsnetNode.logsJson(this, maxLogLines),
                    )
                }.getOrNull()
            } else {
                null
            },
            runtimeState = DikcizTsnetNode.runtimeStateSnapshot().name,
            consecutiveStartFailures = supervisor.consecutiveFailures,
            nextRetryAtElapsedMs = supervisor.nextRetryAtElapsedMs,
            retryBlocked = supervisor.retryBlocked,
        )
    }

    internal fun listenerStatusDocument(): JSONObject {
        val configured = controlPorts.status()
        val applied = appliedControlPorts
        val auth = remoteAccessAuth.status()
        val health = DikcizLifecycleHealth
        fun plane(
            configuredPort: Int,
            appliedPort: Int?,
            listening: Boolean,
        ): JSONObject = JSONObject()
            .put("configuredPort", configuredPort)
            .put("appliedPort", appliedPort ?: JSONObject.NULL)
            .put("listening", listening)
        val websocketListening = automationControlPlane.isListening()
        val mcpListening = mcpControlPlane.isListening()
        return JSONObject()
            .put("configuredAddress", configured.listenAddress)
            .put(
                "appliedAddress",
                applied?.listenAddress ?: JSONObject.NULL,
            )
            .put("recordValid", configured.valid)
            .put("recordState", configured.state)
            .put(
                "bindRefusedNonLoopback",
                configured.listenAddress != "127.0.0.1" &&
                    applied?.listenAddress == "127.0.0.1",
            )
            .put(
                "websocket",
                plane(
                    configured.websocketPort,
                    applied?.websocketPort,
                    websocketListening,
                ),
            )
            .put(
                "mcp",
                plane(configured.mcpPort, applied?.mcpPort, mcpListening),
            )
            .put(
                "http",
                plane(configured.mcpPort, applied?.mcpPort, mcpListening)
                    .put("sharesMcpSocket", true),
            )
            .put("started", controlPlanesStarted)
            .put("healthy", controlPlanesStarted && controlPlanesHealthy())
            // Split-brain computed fresh here (tailnet node up,
            // loopback backend dead), not from the supervisor's
            // last-tick snapshot, so diagnostics never lag a poll.
            .put(
                "tsnetSplitBrain",
                DikcizTsnetNode.runtimeStateSnapshot() ==
                    DikcizTsnetNode.RuntimeState.RUNNING &&
                    (!mcpListening || !websocketListening),
            )
            .put("keepalive", listenerKeepaliveDocument())
            .put(
                "watchdog",
                JSONObject()
                    .put("restarts", health.restarts)
                    .put("degraded", health.degraded)
                    .put(
                        "lastError",
                        DikcizRedaction.redactText(health.lastError),
                    )
                    .put("lastCheckAt", health.lastCheckAt)
                    .put(
                        "addressPresent",
                        health.addressPresent ?: JSONObject.NULL,
                    ),
            )
            .put(
                "remoteAuth",
                JSONObject()
                    .put("configured", auth.configured)
                    .put("enabled", auth.enabled)
                    .put("valid", auth.valid),
            )
    }

    /** In-process bundle for the settings diagnostics page. */
    internal fun diagnosticsBundleForUi(): JSONObject =
        diagnosticsBundleAutomation(
            DikcizAutomationCommand(
                type = DikcizDiagnosticsCommands.TYPE_BUNDLE,
                request = JSONObject()
                    .put("includeLogs", true)
                    .put("includeCrash", true)
                    .put("includeTsnetLogs", true),
                actor = DikcizActor.ownerUi("diagnostics-ui"),
            ),
        )

    internal fun t4Configuration(): HomeConfiguration =
        homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)

    /**
     * One journaled config revision for a T4 mutation, with optional
     * expectedConfigRevision CAS (layoutApply pattern). Transform
     * runs under the configuration lock against the stored config;
     * the whole result is validated before save. Returns
     * before to after; render/sync happen before returning.
     */
    internal fun t4Mutate(
        command: DikcizAutomationCommand,
        summary: String,
        transform: (HomeConfiguration) -> HomeConfiguration,
    ): Pair<HomeConfiguration, HomeConfiguration> {
        val expectedRevision = command.request.optString(
            DikcizAutomationControlPlane.KEY_EXPECTED_CONFIG_REVISION,
        ).takeIf { it.isNotBlank() }
        return homeConfigStore.withConfigurationLock {
            val current = homeConfigStore.loadOrCreate()
            val beforeRevision = DikcizCanonicalJson.structuralRevision(
                homeConfigStore.configurationDocument(current),
            )
            if (expectedRevision != null && beforeRevision != expectedRevision) {
                throw DikcizAutomationRequestException(
                    "config_revision_conflict",
                    "Configuration is at revision $beforeRevision, not " +
                        "the expected $expectedRevision; re-read and retry",
                )
            }
            val updated = try {
                transform(current)
            } catch (exception: HomeConfigException) {
                throw automationFailure(
                    exception.message ?: MESSAGE_CONFIGURATION_SAVE_FAILED,
                    cause = exception,
                )
            }
            homeConfigStore.validateConfigurationDocument(
                homeConfigStore.configurationDocument(updated),
            )
            val saved = try {
                homeConfigStore.save(
                    updated,
                    DikcizUndoContext.fromActor(
                        command.actor ?: DikcizActor.ownerUi("home"),
                        command.type,
                        summary = summary,
                        expectedRevision = expectedRevision,
                        discardQuarantined = command.request
                            .optBoolean("discardQuarantined", false),
                    ),
                    knownBefore = current,
                )
                if (!current.quarantineReport.isEmpty ||
                    !updated.quarantineReport.isEmpty
                ) {
                    homeConfigStore.loadOrCreate()
                } else {
                    updated
                }
            } catch (exception: DikcizUndoException) {
                if (exception.code == "revision_conflict") {
                    throw DikcizAutomationRequestException(
                        "config_revision_conflict",
                        exception.message.orEmpty(),
                        cause = exception,
                    )
                }
                throw DikcizAutomationRequestException(
                    exception.code,
                    exception.message.orEmpty(),
                    cause = exception,
                )
            }
            cleanupRemovedProviderWidgets(current, saved)
            homeConfiguration = saved
            DikcizRuntimeState.publishSelection(
                saved.selectedPageID, saved.homePageID,
            )
            DikcizRuntimeState.publishProfile(
                DikcizProfiles.activeProfile(saved).id,
            )
            syncAutomationService(saved)
            renderConfiguration()
            refreshLoadedConfigurationFingerprints(saved)
            current to saved
        }
    }

    internal fun t4Revision(configuration: HomeConfiguration): String =
        DikcizCanonicalJson.structuralRevision(
            homeConfigStore.configurationDocument(configuration),
        )

    internal fun requireToggleDndAuthoring(
        command: DikcizAutomationCommand,
        before: Map<DikcizGesture, DikcizGestureMapping>?,
        after: Map<DikcizGesture, DikcizGestureMapping>?,
    ) {
        if (DikcizToggleDndPins.introducesToggleDnd(before, after)) {
            DikcizActorPipeline.requireAuthorDnd(command.actor, command.type)
        }
    }

    internal fun syncToggleDndPinsIfAuthorized(
        command: DikcizAutomationCommand,
        source: String,
        mappings: Map<DikcizGesture, DikcizGestureMapping>?,
    ) {
        if (DikcizActorPipeline.mayAuthorDnd(command.actor)) {
            DikcizDndPinStore.syncToggleDndPins(
                applicationContext, source, mappings,
            )
        }
    }

    /** Package -> app-group titles, for g:/in:/tag: search. */
    internal fun groupMembersByPackage(): Map<String, Set<String>> {
        val configuration = homeConfiguration ?: return emptyMap()
        val members = mutableMapOf<String, MutableSet<String>>()
        for (page in configuration.pages) {
            for (widget in page.widgets) {
                if (widget is AppGroupHomeWidget) {
                    for (component in widget.components) {
                        val packageName = component.substringBefore('/')
                        members.getOrPut(packageName) { mutableSetOf() }
                            .add(widget.title)
                    }
                }
            }
        }
        // Tags and smart-group names join the group filter
        // space, so tag:name / in:name / g:name all resolve.
        val frecency = configuration.frecency
        for ((packageName, tags) in frecency.tags) {
            members.getOrPut(packageName) { mutableSetOf() }
                .addAll(tags)
        }
        if (frecency.smartGroups.isNotEmpty()) {
            val candidates = launchableApps().map { application ->
                DikcizSearchProviders.AppCandidate(
                    application.label,
                    application.component.flattenToString(),
                    application.component.packageName,
                )
            }
            for (group in frecency.smartGroups) {
                for (packageName in DikcizSmartGroups.members(
                    group, candidates, frecency.tags,
                )) {
                    members.getOrPut(packageName) { mutableSetOf() }
                        .add(group.name)
                }
            }
        }
        return members
    }

    @Volatile
    private var searchCandidateCache:
        Pair<Long, List<DikcizSearchProviders.AppCandidate>>? = null

    internal fun searchAppCandidates(
        configuration: HomeConfiguration,
    ): List<DikcizSearchProviders.AppCandidate> {
        // Drawer provider queries run per keystroke; the usage
        // scan behind frecency scores is cached for 30s.
        val cached = searchCandidateCache
        val now = System.currentTimeMillis()
        if (cached != null && now - cached.first < 30_000) {
            return cached.second.filter {
                it.packageName !in configuration.frecency.hiddenPackages
            }
        }
        val hidden = configuration.frecency.hiddenPackages
        val (scores, pins) = frecencyScoresByPackage()
        val candidates = launchableApps()
            .filter { it.component.packageName !in hidden }
            .map { application ->
                DikcizSearchProviders.AppCandidate(
                    label = application.label,
                    component = application.component.flattenToString(),
                    packageName = application.component.packageName,
                    score = scores[application.component.packageName] ?: 0.0,
                    pinned = application.component.packageName in pins,
                )
            }
        searchCandidateCache = now to candidates
        return candidates
    }

    internal fun categoriesDocument(
        configuration: HomeConfiguration,
        limit: Int,
    ): JSONObject {
        val categories = DikcizCategories.effective(configuration)
        val grouped = DikcizCategories.groupedPackages(categories)
        val hidden = configuration.frecency.hiddenPackages
        val redact = !actorMaySeeHidden()
        val ungroupedAll = launchableApps()
            .filter { app ->
                app.component.packageName !in grouped &&
                    app.component.packageName != packageName &&
                    (!redact || app.component.packageName !in hidden)
            }
            .distinctBy { it.component.packageName }
            .sortedBy { it.label.lowercase() }
        val documentCategories = if (redact && hidden.isNotEmpty()) {
            categories.map { category ->
                category.copy(
                    components = category.components.filter {
                        it.substringBefore('/') !in hidden
                    },
                )
            }
        } else {
            categories
        }
        return DikcizCategoriesCodec.resultJson(
            configuration,
            ungroupedAll.take(limit).map { app ->
                JSONObject()
                    .put("label", app.label)
                    .put(
                        "component",
                        app.component.flattenToString(),
                    )
                    .put("packageName", app.component.packageName)
            },
            ungroupedAll.size,
            documentCategories,
        )
    }

    internal fun listenerKeepaliveDocument(): JSONObject =
        DikcizControlPlaneRuntime.listenerKeepaliveDocument()

    /** Applies a keepalive preference change to the runtime now. */
    internal fun applyKeepalivePreference(enabled: Boolean) {
        DikcizControlPlaneRuntime.applyKeepalivePreference(enabled)
    }

    internal fun automationWidgetSpan(widgetType: String): DikcizGridSpan {
        return when (widgetType) {
            AUTOMATION_WIDGET_TYPE_HTML -> DikcizWidgetSpans.HTML
            DikcizAutomationControlPlane.WIDGET_TYPE_APP_GROUP -> DikcizWidgetSpans.appGroup(nativeGrid())
            AUTOMATION_WIDGET_TYPE_SUGGESTIONS -> DikcizWidgetSpans.SUGGESTIONS
            AUTOMATION_WIDGET_TYPE_CATEGORIES -> DikcizGridSpan(
                columnSpan = nativeGrid().columns,
                rowSpan = nativeGrid().rows,
            )
            else -> throw automationFailure(MESSAGE_UNSUPPORTED_WIDGET_TYPE)
        }
    }

    internal fun automationWidgetTitle(widgetType: String): String {
        return when (widgetType) {
            AUTOMATION_WIDGET_TYPE_HTML -> getString(R.string.dikciz_html_widget_default_title)
            DikcizAutomationControlPlane.WIDGET_TYPE_APP_GROUP -> getString(R.string.dikciz_app_group_default_title)
            AUTOMATION_WIDGET_TYPE_SUGGESTIONS ->
                getString(R.string.dikciz_suggestions_title)
            AUTOMATION_WIDGET_TYPE_CATEGORIES ->
                getString(R.string.dikciz_categories_title)

            else -> throw automationFailure(MESSAGE_UNSUPPORTED_WIDGET_TYPE)
        }
    }

    internal fun requestHtmlWidgetRendererCrash(command: DikcizAutomationCommand): JSONObject {
        val configuration = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
        val address = command.request.getString(DikcizAutomationControlPlane.KEY_WIDGET_ADDRESS)
        val target = configuration.widgetTarget(address) ?: throw automationFailure(MESSAGE_WIDGET_NOT_FOUND)
        if (configuration.selectedPageID != target.pageID) {
            return htmlWidgetRendererCrashResult(address, DikcizHtmlDomPatchOutcome.TargetNotRendered)
        }
        val widget = configuration.selectedPage()?.findWidget(target.widgetID)
        if (widget !is HtmlHomeWidget) {
            throw automationFailure(MESSAGE_HTML_WIDGET_REQUIRED)
        }
        val widgetView = widgetContainer.collectHtmlWidgetViews()
            .firstOrNull { candidate -> candidate.widgetID() == widget.id }
            ?: return htmlWidgetRendererCrashResult(address, DikcizHtmlDomPatchOutcome.TargetNotRendered)
        if (!widgetView.requestRendererCrash()) {
            return htmlWidgetRendererCrashResult(address, DikcizHtmlDomPatchOutcome.TargetNotRendered)
        }
        return htmlWidgetRendererCrashResult(address, OUTCOME_HTML_RENDERER_CRASH_REQUESTED)
    }

    private fun htmlWidgetRendererCrashResult(address: String, outcome: String): JSONObject {
        return JSONObject()
            .put(DikcizAutomationControlPlane.KEY_WIDGET_ADDRESS, address)
            .put(KEY_OUTCOME, outcome)
    }

    internal fun automationConfigurationDocument(): JSONObject {
        val configuration = loadAutomationConfiguration()
        val document = homeConfigStore.configurationDocument(configuration)
        // P1.5 T3/T4: clean document (existing `config` key plus
        // spec `configuration` alias) with sibling quarantineDigest
        // and quarantined[] (relative paths, no raw/detail).
        val payload = HomeConfigQuarantine.buildConfigGetPayload(
            configuration,
            document,
        )
        return JSONObject().put(KEY_CONFIG, document)
            .put("configuration", payload.getJSONObject("configuration"))
            .put("quarantineDigest", payload.getString("quarantineDigest"))
            .put("quarantined", payload.getJSONArray("quarantined"))
            .put("configRevision", DikcizCanonicalJson.structuralRevision(document))
            .put("configFullRevision", DikcizCanonicalJson.fullRevision(document))
    }

    internal fun inactiveUnitDetails(configuration: HomeConfiguration): JSONArray {
        val details = runCatching {
            DikcizActivationPins.inactiveUnitDetails(this, configuration)
        }.getOrDefault(emptyList())
        return JSONArray(details.map { it.toJson() })
    }

    internal fun appCatalogueDocument(command: DikcizAutomationCommand): JSONObject {
        val request = command.request
        val query = if (request.has(DikcizAutomationControlPlane.KEY_QUERY)) {
            request.getString(DikcizAutomationControlPlane.KEY_QUERY)
        } else {
            EMPTY_QUERY
        }
        val offset = request.optInt(DikcizAutomationControlPlane.KEY_OFFSET, 0)
        val limit = request.optInt(DikcizAutomationControlPlane.KEY_LIMIT, MAXIMUM_APP_CATALOGUE_ENTRIES)
        val sort = request.optString(DikcizAutomationControlPlane.KEY_SORT, "label")
        val windowDays = request.optInt(DikcizAutomationControlPlane.KEY_WINDOW_DAYS, DikcizAppUsage.WINDOW_DAYS)
        val includeHidden = request.optBoolean(
            DikcizAutomationControlPlane.KEY_INCLUDE_HIDDEN,
        )
        if (includeHidden) requireHiddenAuthority(command)
        val frecency = homeConfiguration?.frecency ?: DikcizFrecencyConfiguration()
        // Hidden apps leave the catalogue for every actor (widgets and
        // custom apps included) unless includeHidden was authorized.
        // App-match semantics (appScore != null, one prepared
        // query for the whole pass): keyboard-typo and
        // initialism queries match like drawer search, weak
        // package subsequences do not, and an empty query
        // scores 0 for everything so the sort routing below
        // (frecency/foreground/label) is unchanged. No alias
        // or extra-text input here, for any actor.
        val preparedQuery = DikcizFuzzySearch.PreparedQuery(query)
        val matching = launchableApps().filter { application ->
            (includeHidden ||
                application.component.packageName !in frecency.hiddenPackages) &&
                preparedQuery.appScore(
                    application.label,
                    application.component.packageName,
                ) != null
        }
        // DATA_READ.usage (foreground time) is not widget/custom access and
        // is separate from appInventory: actors that could not run the
        // sort=foreground cell (widgets, custom apps) get null
        // foregroundMilliseconds here too, not the values
        // embedded in a label-sorted catalogue.
        val usageAllowed = command.actor?.let { actor ->
            DikcizActorPipeline.allowsCommand(
                actor,
                DikcizAutomationControlPlane.TYPE_APP_CATALOGUE,
                JSONObject().put(DikcizAutomationControlPlane.KEY_SORT, "foreground"),
            )
        } == true
        val usage = if (usageAllowed) {
            DikcizAppUsage.read(this, windowDays)
        } else {
            DikcizAppUsage(false, "usage_not_granted_for_actor", emptyMap())
        }
        // Frecency scores only for actors who may run the frecency
        // variant; the pipeline already denied the sort itself to
        // everyone else, and query ranking must not leak the order
        // to a label-only actor either.
        val frecencyAllowed = sort == "frecency" || (query.isNotBlank() &&
            command.actor?.let { actor ->
                DikcizActorPipeline.allowsCommand(
                    actor,
                    DikcizAutomationControlPlane.TYPE_APP_CATALOGUE,
                    JSONObject().put(
                        DikcizAutomationControlPlane.KEY_SORT, "frecency",
                    ),
                )
            } == true)
        val breakdowns = if (frecencyAllowed) {
            frecencyBreakdowns(frecency, matching).first
        } else {
            emptyList()
        }
        val scores: Map<String, Double> =
            breakdowns.associate { it.component to it.score }
        val applications = when {
            // Frequent surface: pins first in config order, then
            // score; excluded packages removed (hidden already
            // filtered unless includeHidden was authorized).
            sort == "frecency" -> {
                val byComponent = matching.associateBy {
                    it.component.flattenToString()
                }
                breakdowns.filter { !it.excluded }
                    .mapNotNull { byComponent[it.component] }
            }
            sort == "foreground" && usage.available -> matching.sortedWith(
                compareByDescending<DikcizLaunchableApp> { application ->
                    usage.foregroundMilliseconds[application.component.packageName] ?: 0L
                }.thenBy(String.CASE_INSENSITIVE_ORDER) { application -> application.label }
                    .thenBy { application -> application.component.flattenToString() },
            )
            // Fuzzy score ranks every query; pins/frecency only
            // break ties for actors allowed to see that order, so
            // a label-only actor gains no usage signal.
            query.isNotBlank() -> DikcizFrecencyScoring.rankSearch(
                matching, query,
                if (frecencyAllowed) {
                    matching.associate {
                        it.component.packageName to
                            (scores[it.component.flattenToString()] ?: 0.0)
                    }
                } else {
                    emptyMap()
                },
                if (frecencyAllowed) {
                    breakdowns.mapNotNull { breakdown ->
                        breakdown.pinIndex?.let {
                            breakdown.packageName to it
                        }
                    }.toMap()
                } else {
                    emptyMap()
                },
            )
            else -> {
                // launchableApps is already label-sorted; a foreground sort
                // without usage access falls back to that order, signalled by
                // usageAvailable false and null foregroundMilliseconds.
                matching
            }
        }
        val maySeeHidden = command.actor?.let {
            DikcizActorPipeline.maySeeHidden(it)
        } == true
        val page = applications.drop(offset).take(limit)
        val entries = JSONArray()
        page.forEach { application ->
            val entry = JSONObject()
                .put(KEY_SEMANTIC_ID, drawerAppSemanticID(application))
                .put(KEY_LABEL, application.label.take(MAXIMUM_APP_LABEL_CHARACTERS))
                .put(KEY_PACKAGE_NAME, application.component.packageName)
                .put(KEY_COMPONENT, application.component.flattenToString())
                .put("foregroundMilliseconds", if (usage.available) {
                    usage.foregroundMilliseconds[application.component.packageName] ?: 0L
                } else {
                    JSONObject.NULL
                })
            if (sort == "frecency") {
                val rawScore =
                    scores[application.component.flattenToString()] ?: 0.0
                entry.put(
                    "frecencyScore",
                    // Non-owner scores coarsen like explain.
                    if (command.actor?.effective?.isOwner == true) {
                        rawScore
                    } else {
                        DikcizFrecencyScoring.coarsenScore(rawScore)
                    },
                )
            }
            if (maySeeHidden) {
                entry.put(
                    "hidden",
                    application.component.packageName in frecency.hiddenPackages,
                )
            }
            entries.put(entry)
        }
        dikcizLogger.debug(
            EVENT_APP_CATALOGUE_PROJECTED,
            mapOf(FIELD_RESULT_COUNT to entries.length()),
        )
        val nextOffset = offset + page.size
        val document = JSONObject()
            .put(KEY_APPS, entries)
            .put(KEY_ENTRY_COUNT, applications.size)
            .put(DikcizAutomationControlPlane.KEY_OFFSET, offset)
            .put(DikcizAutomationControlPlane.KEY_LIMIT, limit)
            .put(DikcizAutomationControlPlane.KEY_SORT, sort)
            .put(DikcizAutomationControlPlane.KEY_WINDOW_DAYS, windowDays)
            .put("hasMore", nextOffset < applications.size)
            .put("nextOffset", if (nextOffset < applications.size) nextOffset else JSONObject.NULL)
            .put("usageAvailable", usage.available)
            .put("usageReason", usage.reason ?: JSONObject.NULL)
            .put("usageWindowDays", windowDays)
            .put(KEY_TRUNCATED, nextOffset < applications.size)
            .put(DikcizAutomationControlPlane.KEY_ACTIONS, appActionDescriptors())
        if (maySeeHidden) {
            document.put("hiddenCount", frecency.hidden.size)
        }
        return document
    }

    private fun appActionDescriptors(): JSONArray {
        val descriptors = JSONArray()
        DikcizAppActionType.entries.forEach { action ->
            descriptors.put(
                JSONObject()
                    .put(KEY_ACTION_ID, action.persistedValue)
                    .put(KEY_LABEL, getString(action.labelResourceID))
                    .put(KEY_SEMANTIC_ID, appActionSemanticID(action))
                    .put(KEY_DESTRUCTIVE, action.isDestructive)
                    .put(
                        KEY_ROOT_REQUIRED,
                        action == DikcizAppActionType.ForceStop &&
                            appActionRunner.forceStopBackend() == null,
                    )
                    .put(
                        "forceStopBackend",
                        if (action == DikcizAppActionType.ForceStop) {
                            appActionRunner.forceStopBackend()
                                ?: JSONObject.NULL
                        } else {
                            JSONObject.NULL
                        },
                    ),
            )
        }
        return descriptors
    }

    internal fun runAppActionCommand(command: DikcizAutomationCommand): JSONObject {
        val actionValue = command.request.getString(DikcizAutomationControlPlane.KEY_ACTION)
        val action = DikcizAppActionType.fromPersistedValue(actionValue)
            ?: throw automationFailure(MESSAGE_UNSUPPORTED_APP_ACTION)
        val configuration = homeConfiguration
            ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
        val component = DikcizAppIdentifiers.parseComponent(
            command.request.getString(DikcizAutomationControlPlane.KEY_COMPONENT),
            configuration.limits.maxComponentCharacters,
        ) ?: throw automationFailure(MESSAGE_INVALID_APP_COMPONENT)
        val application = launchableApps().firstOrNull { it.component == component }
            ?: throw automationFailure(MESSAGE_APP_UNAVAILABLE)
        if (action == DikcizAppActionType.ForceStop &&
            appActionRunner.isShizukuReady()
        ) {
            // The Shizuku route carries the phone-only gate and
            // dormant-holder suspension for remote actors.
            DikcizPrivileged.attach(applicationContext)
            DikcizPrivileged.requireShizuku(command.actor)
        }
        val result = appActionRunner.run(action, application)
        val document = JSONObject()
            .put(DikcizAutomationControlPlane.KEY_ACTION, action.persistedValue)
            .put(KEY_COMPONENT, component.flattenToString())
            .put(KEY_PACKAGE_NAME, component.packageName)
            .put(KEY_LABEL, application.label.take(MAXIMUM_APP_LABEL_CHARACTERS))
            .put(KEY_OUTCOME, result.outcome)
            .put(KEY_SEMANTIC_ID, drawerAppSemanticID(application))
        result.exitCode?.let { exitCode -> document.put(KEY_EXIT_CODE, exitCode) }
        result.backend?.let { backend ->
            document.put(
                DikcizAutomationControlPlane.KEY_BACKEND, backend,
            )
        }
        return document
    }

    internal fun automationDiagnostics(): JSONObject {
        return JSONObject()
            .put(KEY_CONFIG_PATH, homeConfigStore.configurationFile.absolutePath)
            .put(KEY_LOG_DIRECTORY, homeConfigStore.logDirectory.absolutePath)
            .put(KEY_THEME_DIRECTORY, homeConfigStore.themeDirectory.absolutePath)
            .put(KEY_WALLPAPER_DIRECTORY, homeConfigStore.wallpaperDirectory.absolutePath)
            .put(KEY_CONTROL_PORT, automationControlPlane.port)
            .put(KEY_MCP_CONTROL_PORT, mcpControlPlane.port)
            .put(KEY_SCREEN, DikcizDeviceAccessActivity.current()?.let { DikcizDeviceAccessActivity.SCREEN } ?: VALUE_HOME_SCREEN)
            .put(KEY_HTML_WIDGET_RESOURCES, htmlWidgetResourceDiagnostics())
            .put(
                "libraryQuarantine",
                org.json.JSONArray().apply {
                    LibraryQuarantineReport.snapshot().forEach { entry ->
                        put(
                            JSONObject()
                                .put("packageId", entry.packageID)
                                .put("reason", entry.reason)
                                .put("atMilliseconds", entry.atMilliseconds),
                        )
                    }
                },
            )
            .put(DikcizDeviceInspection.KEY_APPLICATION, DikcizDeviceInspection.application(this, DikcizControlPlaneRuntime.runtimeInstanceId))
    }

    private fun htmlWidgetResourceDiagnostics(): JSONObject {
        val activeRenderers = widgetContainer.collectHtmlWidgetViews()
        val limits = homeConfiguration?.limits
        return JSONObject()
            .put(KEY_HTML_WIDGET_ACTIVE_RENDERER_COUNT, activeRenderers.size)
            .put(
                KEY_HTML_WIDGET_DOCUMENT_BYTES,
                activeRenderers.sumOf(DikcizHtmlWidgetView::documentByteCount),
            )
            .put(
                KEY_HTML_WIDGET_MAX_DOCUMENT_BYTES,
                limits?.maxHtmlWidgetDocumentBytes ?: EMPTY_HTML_WIDGET_RESOURCE_VALUE,
            )
            .put(
                KEY_HTML_WIDGET_MAX_RENDERERS_PER_PAGE,
                limits?.maxHtmlWidgetsPerPage ?: EMPTY_HTML_WIDGET_RESOURCE_VALUE,
            )
    }

    internal fun automationViewForSemanticID(
        semanticID: String,
        refreshProviderViews: Boolean = false,
    ): View? {
        DikcizOperationsActivity.current()?.let { return it.semanticViews()[semanticID] }
        DikcizDeviceAccessActivity.current()?.let { return it.semanticViews()[semanticID] }
        if (refreshProviderViews) {
            refreshProviderAutomationViews()
        }
        automationViews[semanticID]?.let { view -> return view }
        val providerView = providerAutomationViews[semanticID] ?: return null
        if (providerView.isCurrent()) {
            return providerView.view
        }
        providerAutomationViews.remove(semanticID)
        return null
    }

    internal fun currentWidgetForSemanticID(semanticID: String): HomeWidget? {
        if (!semanticID.startsWith(SEMANTIC_WIDGET_PREFIX)) {
            return null
        }
        val widgetID = semanticID
            .removePrefix(SEMANTIC_WIDGET_PREFIX)
            .substringBefore(SEMANTIC_WIDGET_ACTION_SEPARATOR)
        return homeConfiguration?.selectedPage()?.findWidget(widgetID)
    }

    internal fun loggableSemanticID(semanticID: String): String {
        // Drawer IDs carry the app's component name, which the log must not record.
        if (semanticID.startsWith(SEMANTIC_DRAWER_APP_ACTIONS_PREFIX)) {
            return SEMANTIC_DRAWER_APP_ACTIONS_PREFIX.removeSuffix(SEMANTIC_WIDGET_ACTION_SEPARATOR)
        }
        if (semanticID.startsWith(SEMANTIC_DRAWER_APP_PREFIX)) {
            return SEMANTIC_DRAWER_APP_PREFIX.removeSuffix(SEMANTIC_WIDGET_ACTION_SEPARATOR)
        }
        val appEntryPrefix = "$SEMANTIC_COMMAND_ENTRY_PREFIX$SEMANTIC_COMMAND_APP:"
        if (!semanticID.startsWith(appEntryPrefix)) {
            return semanticID
        }
        return when {
            semanticID.endsWith("$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_COMMAND_ADD_SHORTCUT") -> {
                "$SEMANTIC_COMMAND_ENTRY_PREFIX$SEMANTIC_COMMAND_APP:$SEMANTIC_COMMAND_ADD_SHORTCUT"
            }

            semanticID.endsWith("$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_COMMAND_LAUNCH") -> {
                "$SEMANTIC_COMMAND_ENTRY_PREFIX$SEMANTIC_COMMAND_APP:$SEMANTIC_COMMAND_LAUNCH"
            }

            else -> "$SEMANTIC_COMMAND_ENTRY_PREFIX$SEMANTIC_COMMAND_APP"
        }
    }

    internal fun commandSheetSearchSemanticID(): String =
        "$SEMANTIC_COMMAND_PREFIX$SEMANTIC_COMMAND_SEARCH"

    internal fun commandSheetEntrySemanticID(entry: CommandSheetEntry): String {
        return when (entry) {
            is ManagePageCommand -> "$SEMANTIC_COMMAND_ENTRY_PREFIX$SEMANTIC_COMMAND_MANAGE_PAGE:${entry.page.id}"
            SettingsCommand -> "$SEMANTIC_COMMAND_ENTRY_PREFIX$SEMANTIC_COMMAND_SETTINGS"
            is SelectPageCommand -> "$SEMANTIC_COMMAND_ENTRY_PREFIX$SEMANTIC_COMMAND_SELECT_PAGE:${entry.page.id}"
            is LaunchableAppCommand -> "$SEMANTIC_COMMAND_ENTRY_PREFIX$SEMANTIC_COMMAND_APP:${entry.application.component.flattenToString()}"
        }
    }

    internal fun pageMenuActionSemanticID(pageID: String, action: PageMenuAction): String {
        return "$SEMANTIC_PAGE_MENU_PREFIX$pageID$SEMANTIC_WIDGET_ACTION_SEPARATOR${action.semanticAction}"
    }

    internal fun pageMenuCloseSemanticID(pageID: String): String {
        return "$SEMANTIC_PAGE_MENU_PREFIX$pageID$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_PAGE_MENU_CLOSE"
    }

    internal fun pageRenameControlSemanticID(pageID: String, control: String): String {
        return "$SEMANTIC_PAGE_RENAME_PREFIX$pageID$SEMANTIC_WIDGET_ACTION_SEPARATOR$control"
    }

    internal fun widgetLocksInputSemanticID(pageID: String, widgetID: String): String {
        return "$SEMANTIC_WIDGET_LOCKS_PREFIX$pageID$SEMANTIC_WIDGET_ACTION_SEPARATOR" +
            "$SEMANTIC_WIDGET_LOCKS_WIDGET$SEMANTIC_WIDGET_ACTION_SEPARATOR$widgetID"
    }

    internal fun widgetLocksSaveSemanticID(pageID: String): String {
        return "$SEMANTIC_WIDGET_LOCKS_PREFIX$pageID$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_WIDGET_LOCKS_SAVE"
    }

    internal fun commandAppLaunchSemanticID(application: DikcizLaunchableApp): String =
        "$SEMANTIC_COMMAND_ENTRY_PREFIX$SEMANTIC_COMMAND_APP:${application.component.flattenToString()}:$SEMANTIC_COMMAND_LAUNCH"

    internal fun commandAppAddShortcutSemanticID(application: DikcizLaunchableApp): String =
        "$SEMANTIC_COMMAND_ENTRY_PREFIX$SEMANTIC_COMMAND_APP:${application.component.flattenToString()}:$SEMANTIC_COMMAND_ADD_SHORTCUT"

    /**
     * Publishes hidden-app labels/packages and the screen bounds of
     * registered views naming them, for accessibility-snapshot
     * redaction and display-screenshot masking. Refreshed on every
     * UI-rendered publish, which follows renders and dialog shows.
     */
    internal fun publishHiddenAppProtection() {
        val hidden = hiddenPackages()
        // Keep the fail-closed last-known cache current.
        homeConfiguration?.let {
            DikcizHiddenApps.remember(it.frecency.hiddenPackages)
        }
        // Whole-dialog bounds + hidden flag, always published
        // (null/false clears a dismissed dialog) so display
        // screenshots/streams mask it and gestures/accessibility
        // actions inside it gate, for actors without hidden
        // authority. Bounds are the decor's screen rectangle.
        val dialogReferencesHidden = refreshActiveDialogReferencesHidden()
        val dialogBounds = activeDialog?.takeIf { it.isShowing }
            ?.window?.decorView?.takeIf { it.width > 0 && it.height > 0 }
            ?.let { decor ->
                val location = IntArray(2)
                decor.getLocationOnScreen(location)
                Rect(
                    location[0], location[1],
                    location[0] + decor.width, location[1] + decor.height,
                )
            }
        DikcizAccessibilityAutomation.publishActiveDialog(
            dialogBounds, dialogReferencesHidden,
            policyDialog = activeDialogIsPolicy &&
                activeDialog?.isShowing == true,
        )
        if (hidden.isEmpty()) {
            DikcizAccessibilityAutomation.publishHiddenApps(
                emptyList(), emptyList(),
            )
            return
        }
        val labels = launchableApps()
            .filter { it.component.packageName in hidden }
            .map { it.label } + hiddenPlacedWidgetTitles()
        val bounds = automationViews.entries
            .filter { (id, view) ->
                view.visibility == View.VISIBLE && view.width > 0 &&
                    referencesHiddenApp(id, view)
            }
            .map { (_, view) ->
                val rect = Rect()
                view.getGlobalVisibleRect(rect)
                rect
            }
            .filter { !it.isEmpty }
            .distinct()
        DikcizAccessibilityAutomation.publishHiddenApps(
            hidden.toList() + labels, bounds,
        )
    }

    internal fun widgetSemanticID(widgetID: String): String = "$SEMANTIC_WIDGET_PREFIX$widgetID"

    internal fun providerWidgetHostSemanticID(widgetID: String): String =
        "${widgetSemanticID(widgetID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_ACTION_PROVIDER"

    internal fun providerWidgetDescendantSemanticID(
        widgetID: String,
        renderToken: Long,
        path: String,
    ): String =
        "${providerWidgetHostSemanticID(widgetID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR" +
            "$SEMANTIC_PROVIDER_RENDER_TOKEN_PREFIX$renderToken" +
            "$SEMANTIC_WIDGET_ACTION_SEPARATOR$path"

    internal fun appSemanticID(widgetID: String): String =
        "${widgetSemanticID(widgetID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_ACTION_APP"

    internal fun appGroupSemanticID(widgetID: String): String =
        "${widgetSemanticID(widgetID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_ACTION_APP_GROUP"

    internal fun resizeSemanticID(widgetID: String): String =
        "${widgetSemanticID(widgetID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_ACTION_RESIZE"

    internal fun htmlWidgetFitContentSemanticID(widgetID: String): String =
        "${widgetSemanticID(widgetID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_ACTION_FIT_CONTENT"

    internal fun editSemanticID(widgetID: String): String =
        "${widgetSemanticID(widgetID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_ACTION_EDIT"

    internal fun widgetEditorSemanticID(widgetID: String, control: String): String =
        "${widgetSemanticID(widgetID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_ACTION_EDITOR" +
            "$SEMANTIC_WIDGET_ACTION_SEPARATOR$control"

    internal fun widgetEditorDisplayStyleSemanticID(
        widgetID: String,
        displayStyle: AppWidgetDisplayStyle,
    ): String = widgetEditorSemanticID(
        widgetID,
        "$SEMANTIC_EDITOR_DISPLAY_STYLE$SEMANTIC_WIDGET_ACTION_SEPARATOR${displayStyle.persistedValue}",
    )

    internal fun widgetPickerSemanticID(pageID: String): String =
        "$SEMANTIC_PICKER_WIDGET_PREFIX$pageID"

    internal fun htmlWidgetPackagePickerSemanticID(pageID: String): String =
        "${widgetPickerSemanticID(pageID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_PICKER_HTML_PACKAGE"

    private fun htmlWidgetPackageEntrySemanticID(pickerID: String, packageID: String): String =
        "$pickerID$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_PICKER_ENTRY" +
            "$SEMANTIC_WIDGET_ACTION_SEPARATOR$packageID"

    internal fun htmlWidgetPackageLoadSemanticID(pickerID: String, packageID: String): String =
        "$pickerID$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_PICKER_LOAD" +
            "$SEMANTIC_WIDGET_ACTION_SEPARATOR$packageID"

    internal fun appRetargetPickerSemanticID(widgetID: String): String =
        "$SEMANTIC_PICKER_RETARGET_PREFIX$widgetID"

    internal fun pickerSearchSemanticID(pickerID: String): String =
        "$pickerID$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_PICKER_SEARCH"

    internal fun pickerPageFullSemanticID(pickerID: String): String =
        "$pickerID$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_PICKER_PAGE_FULL"

    private fun pickerCategorySemanticID(pickerID: String, categoryID: String): String =
        "$pickerID$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_PICKER_CATEGORY" +
            "$SEMANTIC_WIDGET_ACTION_SEPARATOR$categoryID"

    private fun pickerApplicationSemanticID(pickerID: String, packageName: String): String =
        "$pickerID$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_PICKER_APPLICATION" +
            "$SEMANTIC_WIDGET_ACTION_SEPARATOR$packageName"

    private fun pickerEntrySemanticID(pickerID: String, entry: WidgetPickerEntry): String {
        if (entry is HtmlWidgetPickerEntry) {
            return htmlWidgetPackageEntrySemanticID(
                "$pickerID$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_PICKER_HTML_PACKAGE",
                entry.packageValue.id,
            )
        }
        return "$pickerID$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_PICKER_ENTRY" +
            "$SEMANTIC_WIDGET_ACTION_SEPARATOR${entry.automationID}"
    }

    internal fun appearanceActionSemanticID(widgetID: String): String =
        "${widgetSemanticID(widgetID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_ACTION_APPEARANCE"

    internal fun appearanceControlSemanticID(
        target: AppearanceEditorTarget,
        control: DikcizStyleEditorControl,
    ): String = "$SEMANTIC_APPEARANCE_PREFIX${target.semanticID}:${control.persistedValue}"

    internal fun appearanceDialogActionSemanticID(
        target: AppearanceEditorTarget,
        action: String,
    ): String = "$SEMANTIC_APPEARANCE_PREFIX${target.semanticID}:$action"

    private fun resizeFillSemanticID(
        widgetID: String,
        axis: WidgetResizeFillAxis,
    ): String = "${widgetSemanticID(widgetID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR${axis.semanticAction}"

    internal fun deleteSemanticID(widgetID: String): String =
        "${widgetSemanticID(widgetID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_ACTION_DELETE"

    internal fun lockSemanticID(widgetID: String): String =
        "${widgetSemanticID(widgetID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_ACTION_LOCK"

    private fun moveHandleSemanticID(widgetID: String): String =
        "${widgetSemanticID(widgetID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_ACTION_MOVE_HANDLE"

    internal fun settingsGridSemanticID(setting: DikcizGridSetting): String =
        "$SEMANTIC_SETTINGS_GRID_PREFIX${setting.persistedValue}"

    internal fun settingsPageTitleSemanticID(pageID: String): String =
        "$SEMANTIC_SETTINGS_PAGE_PREFIX$pageID$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_SETTINGS_PAGE_TITLE"

    internal fun settingsAppearanceSemanticID(scope: AppearanceDefaultScope): String =
        "$SEMANTIC_SETTINGS_APPEARANCE_PREFIX${scope.semanticID}"

    internal fun themeSemanticID(themeID: String): String = "$SEMANTIC_THEME_PREFIX$themeID"

    private fun setWidgetMoveGestureZoneInteractive(widgetID: String, isInteractive: Boolean) {
        automationViews[moveHandleSemanticID(widgetID)]?.apply {
            isEnabled = isInteractive
            isClickable = isInteractive
            isLongClickable = isInteractive
        }
    }

    internal fun automationFailure(
        message: String,
        cause: Throwable? = null,
    ): DikcizAutomationRequestException {
        return DikcizAutomationRequestException(
            DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED,
            message,
            cause = cause,
        )
    }

    /**
     * A placement rejection as a typed control-plane failure. The code is the same finite
     * value the native UI and the diagnostics use, so both planes report one taxonomy.
     */
    internal fun gridFailure(failure: DikcizGridFailure): DikcizAutomationRequestException {
        return DikcizAutomationRequestException(
            gridFailureCode(failure),
            getString(gridFailureMessageResourceID(failure)),
        )
    }

    private fun gridFailureCode(failure: DikcizGridFailure): String {
        return when (failure) {
            DikcizGridFailure.PageFull -> DikcizAutomationControlPlane.ERROR_PAGE_FULL
            DikcizGridFailure.GridCollision -> DikcizAutomationControlPlane.ERROR_GRID_COLLISION
            DikcizGridFailure.GridBounds -> DikcizAutomationControlPlane.ERROR_GRID_BOUNDS
        }
    }

    internal fun selectPage(pageID: String): Boolean {
        val configuration = homeConfiguration ?: return false
        val selectedPage = configuration.selectedPage() ?: return false
        val selectedPageIndex = configuration.pages.indexOf(selectedPage)
        val destinationPage = configuration.pages.firstOrNull { it.id == pageID }
        if (destinationPage == null) {
            dikcizLogger.warn(
                EVENT_PAGE_SELECTION_REJECTED,
                mapOf(FIELD_REASON to REASON_PAGE_NOT_FOUND),
            )
            return false
        }
        val destinationPageIndex = configuration.pages.indexOf(destinationPage)
        // P1.5 RB6: explicitly selecting the fallback page sticks,
        // even when it is already the rendered selection.
        val selectionNeedsExplicitMark =
            configuration.quarantinedSelectionState?.let {
                !it.selectionExplicitlyChanged &&
                    it.fallbackSelectedPageId == pageID
            } == true
        if (destinationPageIndex == selectedPageIndex &&
            !selectionNeedsExplicitMark
        ) {
            return true
        }
        val didUpdate = updatePageSelection { currentConfiguration ->
            dikcizLogger.info(
                EVENT_PAGE_SELECTION_STARTED,
                mapOf(
                    FIELD_FROM_PAGE_INDEX to selectedPageIndex,
                    FIELD_TO_PAGE_INDEX to destinationPageIndex,
                ),
            )
            currentConfiguration.copy(
                selectedPageID = pageID,
                quarantinedSelectionState =
                    currentConfiguration.quarantinedSelectionState?.copy(
                        selectionExplicitlyChanged = true,
                    ),
            )
        }
        if (didUpdate) {
            dikcizLogger.info(
                EVENT_PAGE_SELECTED,
                mapOf(
                    FIELD_FROM_PAGE_INDEX to selectedPageIndex,
                    FIELD_TO_PAGE_INDEX to destinationPageIndex,
                ),
            )
            return true
        }
        return false
    }

    private fun updatePageSelection(
        animateTransition: Boolean = true,
        transform: (HomeConfiguration) -> HomeConfiguration,
    ): Boolean {
        if (isSafeMode) {
            dikcizLogger.warn(EVENT_SAFE_MODE_MUTATION_REJECTED)
            Toast.makeText(this, R.string.dikciz_safe_mode_message, Toast.LENGTH_LONG).show()
            return false
        }
        val currentConfiguration = homeConfiguration ?: return false
        val updatedConfiguration = transform(currentConfiguration)
        dikcizLogger.debug(
            EVENT_CONFIGURATION_SAVE_STARTED,
            mapOf(FIELD_PAGE_COUNT to updatedConfiguration.pages.size),
        )
        homeConfiguration = updatedConfiguration
        DikcizRuntimeState.publishSelection(
            updatedConfiguration.selectedPageID, updatedConfiguration.homePageID,
        )
        val selectedPage = updatedConfiguration.selectedPage() ?: return false
        showCachedPage(updatedConfiguration, selectedPage, animateTransition)
        scheduleNeighborPageCache()
        if (lastGoodFallbackActive) {
            // Navigation on the read-only snapshot is in-memory
            // only (B1): persisting the selection would rewrite
            // the corrupt tree's manifest.
            return true
        }
        val revision = ++pageSelectionSaveRevision
        pendingPageSelectionSaves++
        configurationPollExecutor.execute {
            val result = runCatching {
                if (revision == pageSelectionSaveRevision) homeConfigStore.saveSelectedPage(updatedConfiguration)
            }
            mainHandler.post {
                pendingPageSelectionSaves--
                if (isDestroyed || isFinishing) return@post
                result.fold(
                    onSuccess = {
                        dikcizLogger.debug(EVENT_CONFIGURATION_SAVE_COMPLETED)
                        refreshLoadedConfigurationFingerprints(updatedConfiguration)
                    },
                    onFailure = { exception ->
                        dikcizLogger.error(EVENT_CONFIGURATION_SAVE_FAILED, mapOf(
                            FIELD_ERROR_CLASS to exception::class.java.simpleName,
                            FIELD_ERROR_SUMMARY to exception.message.orEmpty(),
                        ))
                        Toast.makeText(
                this,
                DikcizUserErrors.message(exception, "Saving the selected page failed"),
                Toast.LENGTH_LONG,
            ).show()
                        scheduleConfigurationReload()
                    },
                )
            }
        }
        return true
    }

    private fun setHomePage(pageID: String) {
        // P1.5 RB6: explicitly setting the fallback as home sticks.
        val homeNeedsExplicitMark =
            homeConfiguration?.quarantinedSelectionState?.let {
                !it.homeExplicitlyChanged &&
                    it.fallbackHomePageId == pageID
            } == true
        if (homeConfiguration?.homePageID == pageID &&
            !homeNeedsExplicitMark
        ) {
            dikcizLogger.debug(
                EVENT_HOME_PAGE_SET_SKIPPED,
                mapOf(FIELD_HOME_PAGE_ID to pageID),
            )
            return
        }
        if (!updateConfiguration { configuration ->
                if (configuration.pages.none { page -> page.id == pageID }) {
                    return@updateConfiguration configuration
                }
                configuration.copy(
                    homePageID = pageID,
                    quarantinedSelectionState =
                        configuration.quarantinedSelectionState?.copy(
                            homeExplicitlyChanged = true,
                        ),
                )
            }
        ) {
            return
        }
        dikcizLogger.info(
            EVENT_HOME_PAGE_CHANGED,
            mapOf(FIELD_HOME_PAGE_ID to pageID),
        )
    }

    internal fun performPageMenuAction(page: HomePage, action: PageMenuAction) {
        if (!pageMenuActionEnabled(page, action)) {
            return
        }
        when (action) {
            PageMenuAction.Widgets -> showWidgetPicker(page, page.widgets.size)
            PageMenuAction.HtmlWidgets -> showHtmlWidgetManager(page)
            PageMenuAction.SetHome -> setHomePage(page.id)
            PageMenuAction.Rename -> showRenamePageDialog(page)
            PageMenuAction.Commands -> showCommandSheet(page)
            PageMenuAction.Settings -> showSettingsDialog()
            PageMenuAction.Delete -> mainHandler.post { deletePage(page) }
            PageMenuAction.Lock -> setPageLocked(page.id, true)
            PageMenuAction.Unlock -> setPageLocked(page.id, false)
            PageMenuAction.WidgetLocks -> showWidgetLocksDialog(page)
            PageMenuAction.MoveLeft,
            PageMenuAction.MoveRight,
            PageMenuAction.MoveUp,
            PageMenuAction.MoveDown,
            -> movePage(page, checkNotNull(action.moveDirection))
        }
    }

    internal fun pageMenuActions(page: HomePage): List<PageMenuAction> {
        return buildList {
            if (!page.locked) {
                add(PageMenuAction.Widgets)
                if (page.widgets.any { widget -> widget is HtmlHomeWidget }) {
                    add(PageMenuAction.HtmlWidgets)
                }
            }
            add(PageMenuAction.SetHome)
            add(if (page.locked) PageMenuAction.Unlock else PageMenuAction.Lock)
            add(PageMenuAction.WidgetLocks)
            add(PageMenuAction.Commands)
            if (page.locked) {
                return@buildList
            }
            add(PageMenuAction.Rename)
            add(PageMenuAction.Settings)
            if (page.widgets.isEmpty()) {
                add(PageMenuAction.Delete)
            }
            PageMenuAction.entries.filter { candidate -> candidate.moveDirection != null }
                .forEach(::add)
        }
    }

    internal fun pageMenuActionEnabled(page: HomePage, action: PageMenuAction): Boolean {
        val direction = action.moveDirection
        if (direction != null) {
            return !page.locked && homeConfiguration?.adjacentPage(page, direction) != null
        }
        return action != PageMenuAction.SetHome || page.id != homeConfiguration?.homePageID
    }

    internal fun DikcizStyleDefaults.styleFor(scope: AppearanceDefaultScope): DikcizStyle {
        return when (scope) {
            AppearanceDefaultScope.Widget -> widget
        }
    }

    internal fun DikcizStyleDefaults.withStyle(
        scope: AppearanceDefaultScope,
        style: DikcizStyle,
    ): DikcizStyleDefaults {
        return when (scope) {
            AppearanceDefaultScope.Widget -> copy(widget = style)
        }
    }

    internal fun boundedCommandSheetIcon(icon: Drawable): Drawable {
        val boundedIcon = icon.constantState?.newDrawable(resources)?.mutate() ?: icon.mutate()
        val iconSizePixels = densityPixels(COMMAND_SHEET_APP_ICON_SIZE_DP)
        boundedIcon.setBounds(NO_PADDING, NO_PADDING, iconSizePixels, iconSizePixels)
        return boundedIcon
    }

    internal fun commandSheetEntries(page: HomePage): List<CommandSheetEntry> {
        val configuration = homeConfiguration ?: return emptyList()
        val hiddenPackages = configuration.frecency.hiddenPackages
        val appEntries = launchableApps()
            .filter { it.component.packageName !in hiddenPackages }
            .map { application ->
            LaunchableAppCommand(
                application,
                appIconCache.icon(
                    application.component,
                    densityPixels(COMMAND_SHEET_APP_ICON_SIZE_DP),
                ),
            )
        }
        val pageEntries = configuration.pages.map(::SelectPageCommand)
        return listOf(SettingsCommand, ManagePageCommand(page)) + pageEntries + appEntries
    }

    /**
     * The launchable catalogue, cached until a package change. Every drawer
     * open, command sheet and catalogue command used to re-query and
     * re-label every launcher activity.
     */
    /**
     * Warms the launchable-apps cache off the main thread.
     * Generation-guarded: a package change during the load
     * discards the result (launchableApps re-checks), and a
     * second prewarm for the same generation is a no-op.
     */
    private fun prewarmCatalogue() {
        val generation = synchronized(appCatalogueLock) {
            if (cachedLaunchableApps != null ||
                cataloguePrewarmGeneration == appCatalogueGeneration
            ) {
                return
            }
            cataloguePrewarmGeneration = appCatalogueGeneration
            appCatalogueGeneration
        }
        catalogueExecutor.execute {
            try {
                val applications = launchableApps()
                // Warm icon caches off the main thread so
                // first home render / Frequent fill is
                // cache hits, not per-tile decode+encode.
                applications.forEach { application ->
                    appIconCache.icon(
                        application.component,
                        densityPixels(
                            APP_SHORTCUT_ICON_MAXIMUM_DP,
                        ),
                    )
                }
                DikcizAppIcon.preload(
                    this,
                    applications.map { it.component },
                )
            } finally {
                synchronized(appCatalogueLock) {
                    if (cataloguePrewarmGeneration == generation) {
                        cataloguePrewarmGeneration = null
                    }
                }
            }
        }
    }

    internal fun launchableApps(): List<DikcizLaunchableApp> {
        val generation = synchronized(appCatalogueLock) {
            cachedLaunchableApps?.let { return it }
            appCatalogueGeneration
        }
        val applications = try {
            DikcizAppCatalogue.loadAllProfiles(this, packageName).also { loaded ->
                dikcizLogger.debug(
                    EVENT_APP_CATALOGUE_LOADED,
                    mapOf(FIELD_ENTRY_COUNT to loaded.size),
                )
            }
        } catch (exception: SecurityException) {
            dikcizLogger.warn(
                EVENT_APP_CATALOGUE_LOAD_REJECTED,
                mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
            )
            return emptyList()
        }
        synchronized(appCatalogueLock) {
            // A package change during the load invalidated the cache;
            // storing this pre-change result would resurrect it.
            if (generation == appCatalogueGeneration) {
                cachedLaunchableApps = applications
            }
        }
        return applications
    }

    internal fun addAppShortcut(pageID: String, application: DikcizLaunchableApp): Boolean {
        return addAppShortcut(
            target = WidgetInsertionTarget(pageID, pageWidgets(pageID).size),
            application = application,
        )
    }

    private fun addAppShortcutToSelectedPage(application: DikcizLaunchableApp): Boolean {
        val pageID = homeConfiguration?.selectedPage()?.id ?: return false
        return addAppShortcut(pageID, application)
    }

    internal fun addAppShortcut(
        target: WidgetInsertionTarget,
        application: DikcizLaunchableApp,
    ): Boolean {
        if (layoutMutationBlocked(target.pageID)) return false
        val configuration = homeConfiguration ?: return false
        val component = appShortcutComponent(application) ?: return false
        val title = application.label.take(configuration.limits.maxTitleCharacters).trim()
        if (title.isEmpty()) {
            dikcizLogger.warn(
                EVENT_APP_SHORTCUT_REJECTED,
                mapOf(FIELD_REASON to REASON_EMPTY_APP_LABEL),
            )
            Toast.makeText(this, R.string.dikciz_app_shortcut_rejected, Toast.LENGTH_LONG).show()
            return false
        }
        val widgetID = newWidgetIDOrShowError(title) ?: return false
        val shortcut = AppHomeWidget(
            id = widgetID,
            title = title,
            component = component,
            displayStyle = AppWidgetDisplayStyle.IconWithLabel,
            enabled = true,
            cell = requestedCell(DikcizWidgetSpans.app(nativeGrid())),
        )
        if (!insertWidget(target, shortcut)) {
            return false
        }
        dikcizLogger.info(
            EVENT_APP_SHORTCUT_CREATED,
            mapOf(
                FIELD_COMPONENT_PACKAGE to application.component.packageName,
                FIELD_DISPLAY_STYLE to shortcut.displayStyle.persistedValue,
            ),
        )
        return true
    }

    internal fun appShortcutComponent(application: DikcizLaunchableApp): String? {
        val configuration = homeConfiguration ?: return null
        val component = application.component.flattenToShortString()
        if (component.length <= configuration.limits.maxComponentCharacters) {
            return component
        }
        dikcizLogger.warn(
            EVENT_APP_SHORTCUT_REJECTED,
            mapOf(FIELD_REASON to REASON_COMPONENT_TOO_LONG),
        )
        Toast.makeText(this, R.string.dikciz_app_shortcut_rejected, Toast.LENGTH_LONG).show()
        return null
    }

    private fun executeProviderResult(
        result: DikcizSearchResult,
        query: String,
    ) {
        val configuration = homeConfiguration
        val provider = configuration?.searchProviders
            ?.provider(result.providerId)
        if (configuration != null && provider != null) {
            // T5: provider execute is a configured action; policy
            // applies as ownerUi (query text never enters policy).
            val policyDenied = try {
                DikcizPolicy.requireCommandTarget(
                    DikcizActor.ownerUi("drawer"),
                    "searchProviderExecute",
                    JSONObject().put("providerId", result.providerId),
                    safeMode = isSafeMode,
                    executionId = DikcizActorPipeline.newExecutionId(),
                )
                false
            } catch (exception: DikcizAutomationRequestException) {
                Toast.makeText(
                    this,
                    DikcizUserErrors.message(exception, "Blocked by policy"),
                    Toast.LENGTH_SHORT,
                ).show()
                true
            }
            if (!policyDenied) {
                val outcome = DikcizSearchProviders.execute(
                    applicationContext,
                    provider,
                    DikcizSearchProviderStore.read(applicationContext),
                    result.actionId,
                    query,
                ) { component ->
                    component.packageName !in
                        configuration.frecency.hiddenPackages &&
                        launchExplicitComponent(
                            component,
                            DikcizLaunchSource.Shortcut,
                        )
                }
                when (outcome.optString("outcome")) {
                    "launched" -> {
                        if (result.actionId.startsWith(
                                DikcizSearchProviders
                                    .SHORTCUT_ACTION_PREFIX,
                            )
                        ) {
                            recordLaunchEvent(
                                result.actionId
                                    .removePrefix(
                                        DikcizSearchProviders
                                            .SHORTCUT_ACTION_PREFIX,
                                    )
                                    .substringBefore('/'),
                                DikcizLaunchSource.Shortcut,
                                queryLength = query.trim().length,
                            )
                        }
                        closeAppDrawer()
                    }
                    "unsupported" -> Toast.makeText(
                        this,
                        "File results are informational; open via " +
                            "a file manager",
                        Toast.LENGTH_SHORT,
                    ).show()
                    else -> Toast.makeText(
                        this, "Search result unavailable",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    private fun bindAppDrawer() {
        appDrawer.onCloseRequested = ::closeAppDrawer
        appDrawer.onLaunchRequested = { application ->
            val query = appDrawer.currentQuery
            val source = if (query.isNotBlank()) {
                DikcizLaunchSource.Search
            } else {
                DikcizLaunchSource.Drawer
            }
            if (application.userSerialNumber !=
                AppTargetKey.PERSONAL_USER_SERIAL
            ) {
                // N4: learn + close only when the work launch
                // actually started; failure toasts, records
                // nothing, and leaves the drawer open.
                val launched = launchWorkAppFromUI(
                    application.targetKey(),
                    application.label,
                    source,
                    queryLength = query.trim().length,
                    rankShown = appDrawer.rankOf(application),
                )
                if (launched) {
                    if (query.isNotBlank()) {
                        DikcizFrecencySignals.recordSearchSelection(
                            applicationContext,
                            application.component.packageName,
                        )
                    }
                    closeAppDrawer()
                }
            } else {
                if (query.isNotBlank()) {
                    // Search-selection signal: package + day only,
                    // never the query text.
                    DikcizFrecencySignals.recordSearchSelection(
                        applicationContext,
                        application.component.packageName,
                    )
                }
                recordLaunchEvent(
                    application.component.packageName,
                    source,
                    queryLength = query.trim().length,
                    rankShown = appDrawer.rankOf(application),
                )
                runAppActionFromUI(application, DikcizAppActionType.Launch)
            }
        }
        appDrawer.providerResultsProvider = { query ->
            val configuration = homeConfiguration
            if (configuration == null) {
                emptyList()
            } else {
                DikcizSearchProviders.query(
                    applicationContext,
                    configuration.searchProviders,
                    DikcizSearchProviderStore.read(applicationContext),
                    query,
                    // Candidates carry frecency for shortcut
                    // ranking; Apps kind itself is excluded
                    // below (drawer owns app rows).
                    searchAppCandidates(configuration),
                    limit = 12,
                    groupMembersByPackage = groupMembersByPackage(),
                    hiddenPackages = configuration.frecency.hiddenPackages,
                    includeKinds = DikcizSearchProviderKind.entries
                        .filter { it != DikcizSearchProviderKind.Apps }
                        .toSet(),
                    // Owner drawer: custom-action rows name the
                    // exact destination (anti-spoof, B2).
                    includePrivateDestinations = true,
                    conditionalRanking =
                        configuration.frecency
                            .providerConditionalRanking,
                    tagsByPackage = configuration.frecency.tags,
                    notesByPackage = configuration.frecency.notes,
                    smartGroups = configuration.frecency.smartGroups,
                    savedSearches =
                        configuration.frecency.savedSearches,
                ).results
            }
        }
        appDrawer.onProviderResultRequested = { result, query ->
            // App shortcuts can have side effects (send, pay,
            // call): confirm before firing (item 4). Grammar
            // help rows are informational.
            when {
                result.actionId == "grammar-help" -> Unit
                result.actionId.startsWith(
                    DikcizSearchProviders.SAVED_SEARCH_PREFIX,
                ) || result.actionId.startsWith(
                    DikcizSearchProviders.SMART_GROUP_PREFIX,
                ) -> {
                    val rerun = result.actionId.substringAfter(':')
                    appDrawer.searchInput.setText(rerun)
                    appDrawer.searchInput.setSelection(rerun.length)
                }
                result.actionId.startsWith(
                    DikcizSearchProviders.SHORTCUT_ACTION_PREFIX,
                ) -> {
                    val confirmDialog = panelDialogBuilder()
                        .setTitle(result.title)
                        .setMessage(
                            getString(
                                R.string.dikciz_shortcut_confirm,
                                result.subtitle ?: result.title,
                            ),
                        )
                        .setPositiveButton(
                            R.string.dikciz_shortcut_run,
                        ) { _, _ ->
                            executeProviderResult(result, query)
                        }
                        .setNegativeButton(
                            R.string.dikciz_dialog_cancel, null,
                        )
                        .create()
                    showActiveDialog(confirmDialog) {
                        publishAutomationUIRendered()
                    }
                }
                else -> executeProviderResult(result, query)
            }
        }
        appDrawer.onActionsRequested = { application, anchor ->
            showAppMenu(
                application, AppSurface.DRAWER_ROW, anchorView = anchor,
            )
        }
        appDrawer.onRowBound = { application, row, actionsButton ->
            registerAutomationView(drawerAppSemanticID(application), row)
            registerAutomationView(drawerAppActionsSemanticID(application), actionsButton)
        }
        appDrawer.onResultsRendered = { resultCount ->
            registerDrawerSuggestionAutomationViews()
            // The list recycles, so only rows it has actually bound may claim a semantic
            // node. Drop the previous result's rows here and let the adapter re-register
            // whatever the new result binds.
            clearAppDrawerRowAutomationViews()
            dikcizLogger.debug(
                EVENT_APP_DRAWER_FILTERED,
                mapOf(FIELD_RESULT_COUNT to resultCount),
            )
            publishAutomationUIRendered()
        }
    }

    /**
     * The assistant button launches the Muse app. When it is not installed,
     * say so and fall back to the app drawer instead of doing nothing.
     */
    private fun openAssistantApp() {
        val launchIntent = packageManager.getLaunchIntentForPackage(ASSISTANT_PACKAGE)
        if (launchIntent != null) {
            startActivity(launchIntent)
        } else {
            Toast.makeText(this, R.string.dikciz_assistant_not_installed, Toast.LENGTH_SHORT).show()
            openAppDrawer(DRAWER_SOURCE_CONTROL)
        }
    }

    /**
     * Renders the configured chrome shortcuts and re-registers chrome and
     * dock semantic views. Entries rebuild only when the shortcut list
     * itself changes, so page selection does not re-rasterize glyphs.
     */
    /**
     * Chrome shortcuts actually rendered: hidden apps leave the mini
     * row like the dock. If filtering empties the row while page
     * indicators are hidden, the lockout guard pill stays.
     */
    internal fun visibleChromeShortcuts(
        configuration: HomeConfiguration,
    ): List<DikcizChromeShortcut> {
        val hidden = configuration.frecency.hiddenPackages
        val visible = configuration.chrome.effectiveShortcuts().filter { shortcut ->
            shortcut.kind != DikcizChromeShortcutKind.App ||
                shortcut.component
                    ?.let(ComponentName::unflattenFromString)
                    ?.packageName !in hidden
        }
        return if (visible.isEmpty() &&
            configuration.chrome.pageIndicatorMode ==
            DikcizPageIndicatorMode.Hidden
        ) {
            listOf(DikcizChromeShortcut.action(DikcizChromeAction.LauncherControl))
        } else {
            visible
        }
    }

    internal fun configureLauncherControl() {
        val configuration = homeConfiguration
        if (configuration == null) {
            launcherControl.setControlsVisible(false)
            updateBottomChromeRowVisibility()
            return
        }
        val shortcuts = visibleChromeShortcuts(configuration)
        if (dikcizChromeEntriesStale(
                renderedShortcuts = renderedChromeShortcuts,
                shortcuts = shortcuts,
                renderedShowLabels = renderedChromeShowLabels,
                dockShowLabels = configuration.chrome.dockShowLabels,
                renderedButtonCount = launcherControl.buttons.size,
            )
        ) {
            renderedChromeShortcuts = shortcuts
            renderedChromeShowLabels = configuration.chrome.dockShowLabels
            launcherControl.setEntries(
                shortcuts.mapIndexed { index, shortcut -> chromeShortcutEntry(index, shortcut) },
            )
        }
        launcherControl.setControlsVisible(!isSafeMode)
        registerChromeAutomationViews()
        registerDockAutomationViews()
        updateBottomChromeRowVisibility()
        if (appDrawer.isOpen) {
            registerAppDrawerAutomationViews()
        }
    }

    /** Visible chrome label: toggles always, others per dockShowLabels. */
    private fun chromeDisplayLabel(
        kind: DikcizChromeShortcutKind,
        label: String,
    ): String? = dikcizChromeDisplayLabel(
        kind = kind,
        label = label,
        dockShowLabels = homeConfiguration?.chrome?.dockShowLabels == true,
    )

    private fun chromeShortcutEntry(
        index: Int,
        shortcut: DikcizChromeShortcut,
    ): DikcizLauncherControlView.Entry {
        return when (shortcut.kind) {
            DikcizChromeShortcutKind.Action -> {
                val action = checkNotNull(shortcut.action)
                val presentation =
                    when (action) {
                        DikcizChromeAction.AppDrawer -> ChromeActionPresentation(
                            R.string.dikciz_launcher_control_app_drawer,
                            R.drawable.dikciz_icon_route_app_drawer,
                            CHROME_GLYPH_SIZE_DP,
                            NO_DRAWABLE,
                            SEMANTIC_ANDROID_APPS,
                        )
                        DikcizChromeAction.PageSearch -> ChromeActionPresentation(
                            R.string.dikciz_page_search_open_description,
                            R.drawable.dikciz_icon_search,
                            CHROME_GLYPH_SIZE_DP,
                            R.color.dikciz_foreground,
                            SEMANTIC_PAGE_SEARCH,
                        )
                        DikcizChromeAction.Assistant -> ChromeActionPresentation(
                            R.string.dikciz_assistant_open,
                            R.drawable.dikciz_icon_assistant,
                            CHROME_ASSISTANT_GLYPH_SIZE_DP,
                            NO_DRAWABLE,
                            SEMANTIC_ASSISTANT,
                        )
                        DikcizChromeAction.LauncherControl -> ChromeActionPresentation(
                            R.string.dikciz_launcher_control_open_description,
                            R.drawable.dikciz_brand_mark,
                            CHROME_GLYPH_SIZE_DP,
                            NO_DRAWABLE,
                            SEMANTIC_LAUNCHER_CONTROL,
                        )
                    }
                DikcizLauncherControlView.Entry(
                    label = shortcut.label ?: getString(presentation.labelResourceID),
                    icon = chromeGlyphDrawable(
                        this,
                        presentation.iconResourceID,
                        densityPixels(presentation.iconSizeDP),
                        presentation.tintResourceID,
                    ),
                    semanticID = presentation.semanticID,
                    displayLabel = chromeDisplayLabel(
                        shortcut.kind,
                        shortcut.label ?: getString(presentation.labelResourceID),
                    ),
                    onLongPressed = { showDockEditSheet(index) },
                ) {
                    when (action) {
                        DikcizChromeAction.AppDrawer -> openAppDrawer(DRAWER_SOURCE_CONTROL)
                        DikcizChromeAction.PageSearch -> showPageSearchSheet()
                        DikcizChromeAction.Assistant -> openAssistantApp()
                        DikcizChromeAction.LauncherControl -> showLauncherControlSheet()
                    }
                }
            }
            DikcizChromeShortcutKind.Toggle -> {
                val toggle = checkNotNull(shortcut.toggle)
                val state = dockToggles().state(toggle)
                DikcizLauncherControlView.Entry(
                    label = shortcut.label ?: toggle.label,
                    icon = chromeGlyphDrawable(
                        this,
                        when (toggle) {
                            DikcizDockToggle.Mcp ->
                                R.drawable.dikciz_icon_toggle_hub
                            DikcizDockToggle.Tsnet ->
                                R.drawable.dikciz_icon_toggle_lan
                            DikcizDockToggle.AccessibilityGate ->
                                R.drawable.dikciz_icon_toggle_accessibility
                            DikcizDockToggle.NotificationGate ->
                                R.drawable.dikciz_icon_toggle_notifications
                            DikcizDockToggle.DoNotDisturb ->
                                R.drawable.dikciz_icon_toggle_dnd
                            DikcizDockToggle.Flashlight ->
                                R.drawable.dikciz_icon_toggle_flashlight
                            DikcizDockToggle.SafeMode ->
                                R.drawable.dikciz_icon_toggle_shield
                            DikcizDockToggle.Shizuku ->
                                R.drawable.dikciz_icon_toggle_shizuku
                            DikcizDockToggle.Termux ->
                                R.drawable.dikciz_icon_toggle_termux
                            DikcizDockToggle.Tasker ->
                                R.drawable.dikciz_icon_toggle_tasker
                            DikcizDockToggle.Connectivity ->
                                R.drawable.dikciz_icon_toggle_connectivity
                        },
                        densityPixels(CHROME_GLYPH_SIZE_DP),
                        R.color.dikciz_foreground,
                    ),
                    semanticID = "launcher:chrome:toggle:${toggle.persistedValue}",
                    toggleOn = state.on,
                    // Toggle tiles always show a label (0.65.0):
                    // glyphs alone were unreadable. A custom
                    // shortcut label wins over the short label.
                    displayLabel = chromeDisplayLabel(
                        shortcut.kind,
                        shortcut.label ?: toggle.shortLabel,
                    ),
                    onLongPressed = {
                        if (toggle == DikcizDockToggle.Connectivity) {
                            // Long-press: full captive-portal
                            // read-back detail (Termux-style
                            // special case before the generic
                            // settings-intent fallback), with
                            // Edit dock still reachable.
                            showConnectivityDetail(index)
                        } else if (toggle == DikcizDockToggle.Termux) {
                            // Long-press: Bridges settings/detail.
                            showBridgesSettings()
                        } else if (toggle == DikcizDockToggle.Tasker &&
                            dockToggles().settingsIntent(toggle) == null
                        ) {
                            // Tasker not installed: Bridges
                            // settings explains the bridge.
                            showBridgesSettings()
                        } else {
                            dockToggles().settingsIntent(toggle)
                                ?.let { intent ->
                                    runCatching {
                                        startActivity(intent)
                                    }.onFailure { exception ->
                                        Toast.makeText(
                                            this,
                                            DikcizUserErrors.message(
                                                exception, "Opening settings failed",
                                            ),
                                            Toast.LENGTH_LONG,
                                        ).show()
                                    }
                                } ?: showDockEditSheet(index)
                        }
                    },
                ) {
                    onDockToggleTapped(toggle)
                }
            }
            DikcizChromeShortcutKind.Page -> {
                val pageId = checkNotNull(shortcut.pageId)
                DikcizLauncherControlView.Entry(
                    label = shortcut.label ?: pageId,
                    icon = chromeGlyphDrawable(
                        this,
                        R.drawable.dikciz_icon_route_page,
                        densityPixels(CHROME_GLYPH_SIZE_DP),
                        R.color.dikciz_foreground,
                    ),
                    semanticID = "launcher:chrome:page:$index",
                    displayLabel = chromeDisplayLabel(
                        shortcut.kind,
                        shortcut.label ?: pageId,
                    ),
                    onLongPressed = { showDockEditSheet(index) },
                ) {
                    if (!selectPage(pageId)) {
                        Toast.makeText(
                            this, "Page not found: $pageId", Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            }
            DikcizChromeShortcutKind.App -> {
                val storedComponent = checkNotNull(
                    ComponentName.unflattenFromString(checkNotNull(shortcut.component)),
                )
                val component = DikcizAppCatalogue
                    .resolveStoredComponent(
                        this, packageName, storedComponent,
                    ) ?: storedComponent
                val appLabel = shortcut.label
                    ?: activityLabel(component)
                    ?: component.packageName
                DikcizLauncherControlView.Entry(
                    label = appLabel,
                    icon = appIconCache.icon(component, densityPixels(CHROME_APP_ICON_SIZE_DP))
                        ?: appIconCache.packageIcon(
                            component.packageName,
                            densityPixels(CHROME_APP_ICON_SIZE_DP),
                        ),
                    semanticID = "$SEMANTIC_CHROME_APP_PREFIX$index:${component.flattenToShortString()}",
                    displayLabel = chromeDisplayLabel(shortcut.kind, appLabel),
                    onLongPressed = { showDockEditSheet(index) },
                ) {
                    launchExplicitComponent(component)
                }
            }
        }
    }

    internal data class ChromeActionPresentation(
        val labelResourceID: Int,
        val iconResourceID: Int,
        val iconSizeDP: Int,
        val tintResourceID: Int,
        val semanticID: String,
    )

    private fun applicationLabel(packageName: String): String? =
        try {
            packageManager.getApplicationLabel(
                packageManager.getApplicationInfo(
                    packageName, NO_PACKAGE_FLAGS,
                ),
            ).toString().trim().ifEmpty { null }
        } catch (ignored: RuntimeException) {
            null
        }

    private fun activityLabel(component: ComponentName): String? {
        return try {
            packageManager.getActivityInfo(component, NO_PACKAGE_FLAGS)
                .loadLabel(packageManager)
                .toString()
                .trim()
                .ifEmpty { null }
        } catch (ignored: android.content.pm.PackageManager.NameNotFoundException) {
            null
        }
    }

    /**
     * Connectivity tile tap: the flip is a multi-command
     * Shizuku shell sequence, so it runs on the dock
     * background executor behind an in-flight guard (a second
     * tap mid-flip is told so, never queued against a
     * half-written profile) and reports on the main thread.
     */
    private fun onConnectivityTileTapped() {
        if (!connectivityFlipInFlight.compareAndSet(false, true)) {
            Toast.makeText(
                this,
                "Connectivity flip already in progress",
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        val queued = runCatching {
            dockExecutor.execute {
                val outcome = runCatching {
                    dockToggles().flipConnectivity()
                }.getOrElse { error ->
                    error.message ?: "Connectivity flip failed"
                }
                runOnUiThread {
                    connectivityFlipInFlight.set(false)
                    Toast.makeText(
                        this, outcome, Toast.LENGTH_LONG,
                    ).show()
                    renderedChromeShortcuts = null
                    renderedChromeShowLabels = null
                    configureLauncherControl()
                }
            }
        }
        if (queued.isFailure) {
            connectivityFlipInFlight.set(false)
            Toast.makeText(
                this,
                "Connectivity flip could not start",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    /** Long-press detail: full read-back plus Edit dock. */
    private fun showConnectivityDetail(index: Int) {
        AlertDialog.Builder(this)
            .setTitle(DikcizDockToggle.Connectivity.label)
            .setMessage(dockToggles().connectivityDetailText())
            .setPositiveButton("Edit dock") { _, _ ->
                showDockEditSheet(index)
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun onDockToggleTapped(toggle: DikcizDockToggle) {
        // Special-cased before the generic toggle path: the
        // connectivity flip is async shell work, never a
        // synchronous main-thread toggle.
        if (toggle == DikcizDockToggle.Connectivity) {
            onConnectivityTileTapped()
            return
        }
        val controller = dockToggles()
        val state = controller.state(toggle)
        fun apply() {
            val outcome = controller.toggle(toggle)
            Toast.makeText(this, outcome, Toast.LENGTH_SHORT).show()
            renderedChromeShortcuts = null
            renderedChromeShowLabels = null
            configureLauncherControl()
        }
        // B8b: enabled-but-unhealthy MCP keeps on=true so this
        // confirm gate is never bypassed; the owner chooses
        // restart vs pause instead of a silent auth flip.
        val mcpNeedsRecovery = toggle == DikcizDockToggle.Mcp &&
            state.on == true &&
            DikcizToggleLogic.mcpNeedsRecovery(
                enabled = remoteAccessAuth.status().enabled,
                mcpListening = controlPlanesStarted &&
                    mcpControlPlane.isListening(),
                degraded = DikcizLifecycleHealth.degraded,
            )
        if (mcpNeedsRecovery) {
            AlertDialog.Builder(this)
                .setTitle("MCP listener issue")
                .setMessage(state.detail)
                .setPositiveButton("Restart listeners") { _, _ ->
                    // Explicit manual recovery: clear the
                    // degraded latch, heal history, and tsnet
                    // retry block, then restart without touching
                    // remote-auth enabled state.
                    tsnetSupervisor.resetNonTransientBlock()
                    DikcizLifecycleHealth.degraded = false
                    controlPlaneHealTimes.clear()
                    controlPlaneDegradedNotified = false
                    val outcome = controller.restartMcpListeners()
                    Toast.makeText(
                        this, outcome, Toast.LENGTH_SHORT,
                    ).show()
                    renderedChromeShortcuts = null
                    renderedChromeShowLabels = null
                    configureLauncherControl()
                }
                .setNeutralButton("Pause MCP") { _, _ -> apply() }
                .setNegativeButton("Cancel", null)
                .show()
        } else if (toggle.requiresConfirm && state.on == true) {
            val isMcp = toggle == DikcizDockToggle.Mcp
            AlertDialog.Builder(this)
                .setTitle(
                    if (isMcp) "Pause MCP?" else "Turn off ${toggle.label}?",
                )
                .setMessage(
                    if (isMcp) {
                        "This pauses remote control and stops the " +
                            "listeners/tailnet node. Your access " +
                            "tokens are kept, not revoked. Tap this " +
                            "tile again to resume with fresh " +
                            "listeners; resuming never needs MCP."
                    } else {
                        "This cuts remote control access. " +
                            "Tap this tile again on the phone to turn it back on; " +
                            "re-enabling never needs MCP."
                    },
                )
                .setPositiveButton(if (isMcp) "Pause" else "Turn off") { _, _ -> apply() }
                .setNegativeButton("Cancel", null)
                .show()
        } else {
            apply()
        }
    }

    /**
     * Long-press dock editor (0.61.0 tranche): add a toggle/action,
     * move the pressed slot, or remove it. Full drag-reorder and
     * app picker remain backlog; MCP chromeSet edits everything.
     */
    internal fun saveChromeShortcuts(shortcuts: List<DikcizChromeShortcut>) {
        val updated = updateConfiguration { configuration ->
            configuration.copy(
                chrome = configuration.chrome.copy(chromeShortcuts = shortcuts),
            )
        }
        if (!updated) {
            Toast.makeText(
                this, "Could not save dock", Toast.LENGTH_SHORT,
            ).show()
        }
        renderedChromeShortcuts = null
        renderedChromeShowLabels = null
        configureLauncherControl()
    }

    internal fun publishDockBounds() {
        if (!::dockView.isInitialized || dockView.entries.isEmpty() ||
            dockView.visibility != View.VISIBLE || dockView.width <= 0 || dockView.height <= 0
        ) {
            DikcizAccessibilityAutomation.publishDockBounds(null)
            return
        }
        val location = IntArray(2)
        dockView.getLocationOnScreen(location)
        DikcizAccessibilityAutomation.publishDockBounds(
            Rect(
                location[0],
                location[1],
                location[0] + dockView.width,
                location[1] + dockView.height,
            ),
        )
    }

    internal fun publishSuggestionBounds() {
        val bounds = mutableListOf<Rect>()
        fun collect(strip: DikcizSuggestionStripView) {
            if (strip.entries.isEmpty() ||
                strip.visibility != View.VISIBLE ||
                strip.width <= 0 || strip.height <= 0
            ) {
                return
            }
            val location = IntArray(2)
            strip.getLocationOnScreen(location)
            bounds += Rect(
                location[0], location[1],
                location[0] + strip.width,
                location[1] + strip.height,
            )
        }
        suggestionsWidgetViews.values.forEach { view ->
            if (view.entries.isNotEmpty() && view.isShown &&
                view.width > 0 && view.height > 0
            ) {
                val location = IntArray(2)
                view.getLocationOnScreen(location)
                bounds += Rect(
                    location[0], location[1],
                    location[0] + view.width,
                    location[1] + view.height,
                )
            }
        }
        if (::appDrawer.isInitialized) {
            collect(appDrawer.suggestionStrip)
        }
        DikcizAccessibilityAutomation.publishSuggestionBounds(bounds)
    }

    private fun pruneSuggestionsWidgetViews() {
        if (!::pageCanvasHost.isInitialized) {
            suggestionsWidgetViews.clear()
            return
        }
        val liveIDs = homeConfiguration?.pages
            ?.flatMap { it.widgets }
            ?.filterIsInstance<SuggestionsHomeWidget>()
            ?.map { it.id }?.toSet()
        val iterator = suggestionsWidgetViews.entries.iterator()
        while (iterator.hasNext()) {
            val (widgetID, view) = iterator.next()
            var ancestor: View? = view
            var attached = false
            while (ancestor != null) {
                if (ancestor === pageCanvasHost) {
                    attached = true
                    break
                }
                ancestor = ancestor.parent as? View
            }
            if (!attached ||
                (liveIDs != null && widgetID !in liveIDs)
            ) {
                iterator.remove()
            }
        }
    }

    /** Bind cached entries into every live suggestions widget. */
    internal fun bindSuggestionsWidgets() {
        pruneSuggestionsWidgetViews()
        val configuration = homeConfiguration ?: return
        val widgets = configuration.pages.flatMap { it.widgets }
            .filterIsInstance<SuggestionsHomeWidget>()
        // Cached entries may predate a suggestions-off toggle or
        // a hide/exclude/dont-learn correction; re-filter at bind
        // time so stale cache never resurrects blocked apps.
        val frecency = configuration.frecency
        val blocked = frecency.hiddenPackages +
            frecency.excludedPackages +
            frecency.dontLearnPackages + packageName
        val usableEntries = if (frecency.suggestionsEnabled) {
            lastSuggestionEntries.filter { entry ->
                entry.key.substringBefore('/') !in blocked
            }
        } else {
            emptyList()
        }
        widgets.forEach { widget ->
            val view = suggestionsWidgetViews[widget.id]
                ?: return@forEach
            val capacity = dikcizSuggestionWidgetEffectiveCount(
                dikcizSuggestionWidgetCapacity(
                    widget.cell.columnSpan, widget.cell.rowSpan,
                    widget.columns,
                ),
                widget.maxCount,
            )
            val entries = if (widget.enabled && !isSafeMode) {
                usableEntries.take(capacity)
                    .mapIndexed { index, entry ->
                        suggestionsWidgetEntry(
                            entry, widget, index, view,
                        )
                    }
            } else {
                emptyList()
            }
            view.showWhyLabels = widget.showWhyLabels
            view.showLabels = widget.showLabels
            view.iconSizeDp = widget.iconSizeDp
            view.setEntries(
                entries,
                dikcizSuggestionWidgetColumns(
                    widget.cell.columnSpan, widget.columns,
                ),
                suggestionsEmptyText(),
            )
        }
        registerSuggestionAutomationViews()
    }

    private fun suggestionsEmptyText(): String = when {
        isSafeMode -> getString(
            R.string.dikciz_suggestions_empty_safe_mode,
        )
        homeConfiguration?.frecency?.suggestionsEnabled == false ->
            getString(R.string.dikciz_suggestions_empty_off)
        else -> getString(R.string.dikciz_suggestions_empty)
    }

    /**
     * Per-widget copy of a cached suggestion entry: cells
     * are shared across widgets/drawer, so the long-press
     * is rebound here to carry this widget's Edit entry.
     * The cached entry itself is never mutated.
     */
    private fun suggestionsWidgetEntry(
        entry: DikcizSuggestionStripView.Entry,
        widget: SuggestionsHomeWidget,
        index: Int,
        anchor: View,
    ): DikcizSuggestionStripView.Entry {
        val component = ComponentName.unflattenFromString(entry.key)
            ?: return entry.copy(
                semanticID = dikcizSuggestionSemanticID(
                    widget.id, index,
                ),
            )
        val application = DikcizLaunchableApp(
            label = entry.label,
            component = component,
        )
        return entry.copy(
            semanticID = dikcizSuggestionSemanticID(widget.id, index),
            onLongPressed = { cell ->
                showAppMenu(
                    application,
                    AppSurface.SUGGESTIONS_OR_FREQUENT,
                    anchorView = cell,
                    widgetId = widget.id,
                    isWidgetLocked = selectedPageOrWidgetIsLocked(widget.id),
                    onEdit = { showWidgetEditActions(widget, anchor) },
                )
            },
        )
    }

    private fun addSuggestionsWidgetContent(
        container: LinearLayout,
        widget: SuggestionsHomeWidget,
        isEnabled: Boolean,
        widgetFrame: View,
        isEditingLocked: Boolean,
    ) {
        val view = DikcizSuggestionsWidgetView(this).apply {
            id = R.id.dikciz_suggestions
            showWhyLabels = widget.showWhyLabels
            showLabels = widget.showLabels
            iconSizeDp = widget.iconSizeDp
            // Background/empty/gap long-press opens the same
            // edit actions as the frame and move zone; cells
            // keep the app sheet (with its Edit widget entry).
            onWidgetLongPressed = if (isEditingLocked) {
                null
            } else {
                { showWidgetEditActions(widget, widgetFrame) }
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT,
            )
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                publishSuggestionBounds()
            }
        }
        suggestionsWidgetViews[widget.id] = view
        container.addView(view)
        // Bind cache now; refreshDock fans out fresh entries.
        // Same stale-cache guard as bindSuggestionsWidgets:
        // suggestions-off or newly blocked apps never render.
        val frecency = homeConfiguration?.frecency
        val blocked = (frecency?.hiddenPackages ?: emptySet()) +
            (frecency?.excludedPackages ?: emptySet()) +
            (frecency?.dontLearnPackages ?: emptySet()) +
            packageName
        val capacity = dikcizSuggestionWidgetEffectiveCount(
            dikcizSuggestionWidgetCapacity(
                widget.cell.columnSpan, widget.cell.rowSpan,
                widget.columns,
            ),
            widget.maxCount,
        )
        view.setEntries(
            if (isEnabled && !isSafeMode &&
                frecency?.suggestionsEnabled != false
            ) {
                lastSuggestionEntries.filter { entry ->
                    entry.key.substringBefore('/') !in blocked
                }.take(capacity)
                    .mapIndexed { index, entry ->
                        suggestionsWidgetEntry(
                            entry, widget, index, widgetFrame,
                        )
                    }
            } else {
                emptyList()
            },
            dikcizSuggestionWidgetColumns(widget.cell.columnSpan, widget.columns),
            suggestionsEmptyText(),
        )
    }

    private fun pruneCategoriesWidgetViews() {
        if (!::pageCanvasHost.isInitialized) {
            categoriesWidgetViews.clear()
            return
        }
        val liveIDs = homeConfiguration?.pages
            ?.flatMap { it.widgets }
            ?.filterIsInstance<CategoriesHomeWidget>()
            ?.map { it.id }?.toSet()
        val iterator = categoriesWidgetViews.entries.iterator()
        while (iterator.hasNext()) {
            val (widgetID, view) = iterator.next()
            var ancestor: View? = view
            var attached = false
            while (ancestor != null) {
                if (ancestor === pageCanvasHost) {
                    attached = true
                    break
                }
                ancestor = ancestor.parent as? View
            }
            if (!attached ||
                (liveIDs != null && widgetID !in liveIDs)
            ) {
                iterator.remove()
            }
        }
    }

    /**
     * Search-ranking inputs for the categories widget,
     * built on the main thread strictly from in-memory
     * caches and configuration: adopted frecency
     * scores/pins, the context multipliers cached by the
     * async drawer-metadata scan, and owner aliases /
     * tags / notes derived from the loaded configuration.
     * Never reads the usage event log (context is the only
     * event-log-derived input, and it arrives via
     * [lastContextByPackage]).
     */
    private fun currentCategoriesSearchInputs():
        DikcizAppSearchInputs {
        val frecency = homeConfiguration?.frecency
        return DikcizAppSearchInputs(
            scoresByPackage = lastFrecencyScores,
            pinIndexByPackage = lastFrecencyPins,
            contextByPackage = lastContextByPackage,
            extraTextByPackage = frecency?.let { config ->
                searchExtraTextByPackage(config)
            } ?: emptyMap(),
            aliasesByToken = frecency?.let { config ->
                searchAliasesByToken(config.aliases)
            } ?: emptyMap(),
        )
    }

    /** Owner tags/notes text per package, as drawer search. */
    private fun searchExtraTextByPackage(
        config: DikcizFrecencyConfiguration,
    ): Map<String, String> =
        (config.tags.keys + config.notes.keys).associateWith { pkg ->
            (config.tags[pkg].orEmpty().joinToString(" ") + " " +
                config.notes[pkg].orEmpty()).trim()
        }

    /**
     * Owner aliases normalized to the value-equal
     * token -> packages shape [DikcizAppSearchInputs]
     * carries (trimmed, lowercase keys; blank tokens and
     * packages dropped; case-variant tokens union).
     */
    private fun searchAliasesByToken(
        aliases: Map<String, String>,
    ): Map<String, Set<String>> {
        if (aliases.isEmpty()) return emptyMap()
        val byToken = mutableMapOf<String, MutableSet<String>>()
        for ((token, packageName) in aliases) {
            val normalized = token.trim().lowercase()
            if (normalized.isEmpty() || packageName.isBlank()) {
                continue
            }
            byToken.getOrPut(normalized) { mutableSetOf() } +=
                packageName
        }
        return byToken
    }

    /**
     * Push fresh search inputs to every mounted categories
     * widget. The snapshot is value-equal and the widget
     * re-renders only while its query is non-empty, so an
     * unchanged or idle push is zero view churn.
     */
    private fun pushCategoriesSearchInputs() {
        pruneCategoriesWidgetViews()
        if (categoriesWidgetViews.isEmpty()) return
        val inputs = currentCategoriesSearchInputs()
        categoriesWidgetViews.values.forEach { view ->
            view.setSearchInputs(inputs)
        }
    }

    internal fun bindCategoriesWidgets(
        adoptNewOrder: Boolean = false,
    ) {
        pruneCategoriesWidgetViews()
        val configuration = homeConfiguration ?: return
        val widgets = configuration.pages.flatMap { page ->
            page.widgets.filterIsInstance<CategoriesHomeWidget>()
                .map { page to it }
        }
        // One snapshot per bind, pushed before setSections
        // so a search render triggered by either call ranks
        // with the fresh inputs. This is also the score /
        // metadata refresh landing: dock adoption and
        // configuration renders both rebind here.
        val searchInputs = if (widgets.isEmpty()) {
            null
        } else {
            currentCategoriesSearchInputs()
        }
        widgets.forEach { (page, widget) ->
            val view = categoriesWidgetViews[widget.id]
                ?: return@forEach
            view.editingEnabled = widget.enabled && !widget.locked &&
                !page.locked && !isSafeMode
            searchInputs?.let { view.setSearchInputs(it) }
            view.setSections(
                if (widget.enabled) {
                    stabilizeCategorySections(
                        widget,
                        categorySections(configuration, widget),
                        adoptNewOrder = adoptNewOrder,
                        margin = configuration.frecency
                            .effectiveHysteresisMargin(),
                    )
                } else {
                    emptyList()
                },
                widget.columns,
                widget.iconSizeDp,
                widget.showLabels,
                widget.showSearch,
            )
        }
        registerCategoryAutomationViews()
    }

    /**
     * Freeze or hysteresis-merge section entry order against
     * what is currently displayed, and record the result as
     * the displayed order. The top row arrives with overscan
     * candidates and truncates to its count after ordering,
     * so an incumbent is not evicted by a near-peer newcomer.
     */
    private fun stabilizeCategorySections(
        widget: CategoriesHomeWidget,
        sections: List<DikcizCategorySection>,
        adoptNewOrder: Boolean,
        margin: Double,
    ): List<DikcizCategorySection> {
        val columns = widget.columns
            ?: DikcizCategoriesWidgetView.DEFAULT_COLUMNS
        val topCount = widget.topCount ?: columns
        return sections.map { section ->
            val key = "${widget.id}:${section.key}"
            val displayed = displayedCategoryOrder[key].orEmpty()
            val candidate = section.entries.map { it.packageName }
            val order = when {
                displayed.isEmpty() -> candidate
                adoptNewOrder || !isActivityStarted ->
                    DikcizHomeOrderStability.hysteresisOrder(
                        previousOrder = displayed,
                        candidateOrder = candidate,
                        scores = lastFrecencyScores,
                        margin = margin,
                        pinned = lastFrecencyPins.keys,
                    )
                else -> DikcizHomeOrderStability.frozenOrder(
                    displayedOrder = displayed,
                    candidateOrder = candidate,
                )
            }
            var entries = DikcizHomeOrderStability.reorderByKeys(
                section.entries, order,
            ) { it.packageName }
            if (section.isTopRow && topCount > 0) {
                entries = entries.take(topCount)
            }
            displayedCategoryOrder[key] =
                entries.map { it.packageName }
            section.copy(entries = entries)
        }
    }

    /**
     * Sections for the categories widget: top-frecency row,
     * then each effective category (members frecency-ordered),
     * then Ungrouped. Hidden/excluded/self never render.
     */
    private fun categorySections(
        configuration: HomeConfiguration,
        widget: CategoriesHomeWidget,
    ): List<DikcizCategorySection> {
        val frecency = configuration.frecency
        val blocked = frecency.hiddenPackages +
            frecency.excludedPackages + packageName
        val catalogue = launchableApps()
            .filter { it.component.packageName !in blocked }
            .distinctBy { it.component.packageName }
        val byPackage = catalogue.associateBy {
            it.component.packageName
        }
        fun ordered(
            apps: List<DikcizLaunchableApp>,
        ): List<DikcizLaunchableApp> = DikcizCategories.frecencyOrder(
            apps,
            packageName = { it.component.packageName },
            label = { it.label },
            scores = lastFrecencyScores,
            pinIndexByPackage = lastFrecencyPins,
        )
        fun entry(
            app: DikcizLaunchableApp,
            sourceCategoryId: String?,
            ungrouped: Boolean = false,
        ): DikcizCategoryTileEntry {
            val iconCapDp = widget.iconSizeDp
                ?: APP_SHORTCUT_ICON_MAXIMUM_DP
            return DikcizCategoryTileEntry(
                label = app.label,
                component = app.component.flattenToString(),
                packageName = app.component.packageName,
                icon = appIconCache.icon(
                    app.component, densityPixels(iconCapDp),
                ) ?: appIconCache.packageIcon(
                    app.component.packageName,
                    densityPixels(iconCapDp),
                ) ?: getDrawable(
                    android.R.drawable.sym_def_app_icon,
                ),
                sourceCategoryId = sourceCategoryId,
                ungrouped = ungrouped,
                userSerialNumber = app.userSerialNumber,
            )
        }
        val categories = DikcizCategories.effective(configuration)
        val grouped = DikcizCategories.groupedPackages(categories)
        val columns = widget.columns
            ?: DikcizCategoriesWidgetView.DEFAULT_COLUMNS
        val sections = mutableListOf<DikcizCategorySection>()
        val topCount = widget.topCount ?: columns
        if (topCount > 0) {
            sections += DikcizCategorySection(
                categoryId = null,
                title = getString(R.string.dikciz_categories_top_apps),
                // Overscan 2x: stabilizeCategorySections orders
                // against the displayed row (freeze/hysteresis)
                // and truncates to topCount, so a near-peer
                // newcomer cannot evict an incumbent outright.
                entries = ordered(catalogue).take(topCount * 2)
                    .map { entry(it, null) },
                isTopRow = true,
            )
        }
        for (category in categories) {
            val members = category.components
                .mapNotNull { byPackage[it.substringBefore('/')] }
                .distinctBy { it.component.packageName }
            sections += DikcizCategorySection(
                categoryId = category.id,
                title = category.title,
                entries = ordered(members)
                    .map { entry(it, category.id) },
            )
        }
        val ungrouped = catalogue.filter {
            it.component.packageName !in grouped
        }
        sections += DikcizCategorySection(
            categoryId = null,
            title = getString(R.string.dikciz_categories_ungrouped),
            entries = ordered(ungrouped)
                .map { entry(it, null, ungrouped = true) },
            isUngrouped = true,
        )
        return sections
    }

    /**
     * Persist a drag/menu membership move. Same config write
     * path as other UI edits (journaled, undoable); MCP
     * categoriesList reads the same namespace.
     */
    internal fun moveCategoryEntry(
        entry: DikcizCategoryTileEntry,
        toCategoryId: String?,
    ) {
        val configuration = homeConfiguration ?: return
        // Dragging within Ungrouped is a no-op; only the top
        // row dropped on Ungrouped ungroups everywhere.
        if (entry.ungrouped && toCategoryId == null) return
        DikcizCategories.moved(
            DikcizCategories.effective(configuration),
            entry.component,
            entry.sourceCategoryId,
            toCategoryId,
        ) ?: return
        updateConfiguration { current ->
            val next = DikcizCategories.moved(
                DikcizCategories.effective(current),
                entry.component,
                entry.sourceCategoryId,
                toCategoryId,
            ) ?: return@updateConfiguration current
            DikcizCategories.withCategories(current, next)
        }
        dikcizLogger.info(
            EVENT_WIDGET_MANAGED,
            mapOf(FIELD_ACTION to "categoryMove"),
        )
    }

    private fun addCategoriesWidgetContent(
        container: LinearLayout,
        widget: CategoriesHomeWidget,
        isEnabled: Boolean,
        widgetFrame: View,
        isEditingLocked: Boolean,
    ) {
        val view = DikcizCategoriesWidgetView(this).apply {
            id = R.id.dikciz_categories
            editingEnabled = isEnabled && !isEditingLocked &&
                !isSafeMode
            onLaunch = { entry ->
                // Work-profile tile must launch the work copy,
                // not the personal component (P2.2).
                val component = ComponentName
                    .unflattenFromString(entry.component)
                if (component != null) {
                    if (entry.userSerialNumber !=
                        AppTargetKey.PERSONAL_USER_SERIAL
                    ) {
                        // N4/B4: result-checked + frecency
                        // recording, same as Drawer/Command Sheet.
                        launchWorkAppFromUI(
                            AppTargetKey(
                                entry.component,
                                component.packageName,
                                entry.userSerialNumber,
                            ),
                            entry.label,
                            DikcizLaunchSource.Home,
                        )
                    } else {
                        launchExplicitComponent(component)
                    }
                }
            }
            onTileMenu = { entry, tile ->
                val component = ComponentName.unflattenFromString(
                    entry.component,
                )
                if (component != null) {
                    showAppMenu(
                        DikcizLaunchableApp(
                            label = entry.label,
                            component = component,
                            userSerialNumber = entry.userSerialNumber,
                        ),
                        AppSurface.CATEGORIES_TILE,
                        anchorView = tile,
                        widgetId = widget.id,
                        categoryId = entry.sourceCategoryId,
                        isWidgetLocked = isEditingLocked,
                        onCategoryMove = {
                            showCategoryEntryMenu(entry)
                        },
                    )
                }
            }
            onMove = { entry, toCategoryId ->
                moveCategoryEntry(entry, toCategoryId)
            }
            onWidgetLongPressed = {
                if (!isEditingLocked) {
                    showWidgetEditActions(widget, widgetFrame)
                }
            }
            onRendered = { registerCategoryAutomationViews() }
            onExpandedChanged = { refreshSystemBackCallback() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT,
            )
        }
        categoriesWidgetViews[widget.id] = view
        container.addView(view)
        // Seed search ranking before the first sections
        // render; later score/metadata landings re-push via
        // bindCategoriesWidgets / pushCategoriesSearchInputs.
        view.setSearchInputs(currentCategoriesSearchInputs())
        val configuration = homeConfiguration
        view.setSections(
            if (isEnabled && configuration != null) {
                stabilizeCategorySections(
                    widget,
                    categorySections(configuration, widget),
                    adoptNewOrder = false,
                    margin = configuration.frecency
                        .effectiveHysteresisMargin(),
                )
            } else {
                emptyList()
            },
            widget.columns,
            widget.iconSizeDp,
            widget.showLabels,
            widget.showSearch,
        )
    }

    private fun buildSuggestionEntries(
        scores: Map<String, Double>,
        applications: List<DikcizLaunchableApp>,
        frecency: DikcizFrecencyConfiguration,
        drawer: Boolean,
        limit: Int = DikcizSuggestions.MAXIMUM_SUGGESTIONS,
    ): List<DikcizSuggestionStripView.Entry> {
        if (!frecency.suggestionsEnabled) return emptyList()
        val blocked = frecency.hiddenPackages +
            frecency.excludedPackages + frecency.dontLearnPackages +
            packageName
        val events = DikcizLaunchEventLog.read(applicationContext)
            .filter { it.packageName !in blocked }
        val labels = applications.associate {
            it.component.packageName to it.label
        }
        val pinnedPackages = frecency.pins
            .map { it.substringBefore('/') }.toSet()
        val explorationCandidates = scores.entries
            .filter { (packageName, score) ->
                packageName !in blocked &&
                    packageName !in pinnedPackages &&
                    score > 0.0 && score < 1.0
            }
            .map { it.key }
        val suggestions = DikcizSuggestions.rank(
            events = events,
            scores = scores,
            labels = labels,
            previousPackage = events.lastOrNull()?.packageName,
            blocked = blocked,
            nowMilliseconds = System.currentTimeMillis(),
            limit = limit,
            explorationCandidates = explorationCandidates,
        )
        return suggestions.mapIndexedNotNull { index, suggestion ->
            suggestionEntry(suggestion, index, drawer)
        }
    }

    private fun suggestionEntry(
        suggestion: DikcizSuggestion,
        index: Int,
        drawer: Boolean,
    ): DikcizSuggestionStripView.Entry? {
        // Not getLaunchIntentForPackage: its DEFAULT
        // semantics drop no-DEFAULT launcher activities.
        val component = DikcizAppCatalogue.launchComponent(
            packageManager, packageName,
            suggestion.packageName,
        ) ?: return null
        val label = activityLabel(component)
            ?: applicationLabel(suggestion.packageName)
            ?: suggestion.packageName
        val application = DikcizLaunchableApp(
            label = label, component = component,
        )
        return DikcizSuggestionStripView.Entry(
            key = component.flattenToString(),
            label = label,
            why = suggestion.why,
            icon = appIconCache.icon(
                component, densityPixels(SUGGESTION_ICON_SIZE_DP),
            ) ?: appIconCache.packageIcon(
                suggestion.packageName,
                densityPixels(SUGGESTION_ICON_SIZE_DP),
            ),
            semanticID = if (drawer) {
                dikcizDrawerSuggestionSemanticID(index)
            } else {
                dikcizSuggestionSemanticID(index)
            },
            onSelected = {
                if (drawer) closeAppDrawer()
                launchExplicitComponent(
                    component, DikcizLaunchSource.Suggestion,
                    rankShown = index,
                )
            },
            onLongPressed = { cell ->
                showAppMenu(
                    application,
                    AppSurface.SUGGESTIONS_OR_FREQUENT,
                    anchorView = cell,
                )
            },
        )
    }

    /**
     * Refreshes the native dock row from usage access on a worker thread.
     * Static mode and safe mode hide the row; missing usage access hides it
     * too rather than leaving an empty band. Usage samples stay in this
     * first-party path and are never exposed to placed widgets.
     */
    internal data class DockRefreshResult(
        val entries: List<DikcizDockView.Entry>,
        val usageAvailable: Boolean,
        val suggestionEntries: List<DikcizSuggestionStripView.Entry>,
        val variablePackage: String?,
        // Order stability (0.87.0): scores/pins, the dock-row
        // publication and the persisted stability state ride
        // the result and publish only when the order is
        // adopted, never when the scan merely finishes. A
        // held result must not leak fresh scores into a
        // page-switch categories bind or fresh dock flags
        // into the Frequent projection mid-aim.
        val scores: Map<String, Double> = emptyMap(),
        val pins: Map<String, Int> = emptyMap(),
        val dockMode: DikcizDockMode? = null,
        val stabilityState: DikcizDockStabilityState.State? = null,
    )

    private fun markHomeVisible() {
        val now = SystemClock.elapsedRealtime()
        homeVisibleSinceMilliseconds = now
        // A touch is imminent on return; the idle clock
        // starts here, not at the last pre-return touch.
        homeLastTouchMilliseconds = now
        DikcizRuntimeState.publishHomeVisibility(
            visible = true,
            visibleSinceMilliseconds = now,
            lastTouchMilliseconds = now,
        )
    }

    /**
     * Apply a held refresh at a return boundary, before the
     * first frame. No-op when nothing is held.
     */
    private fun applyPendingDockRefreshAtReturn() {
        val pending = pendingDockRefresh ?: return
        pendingDockRefresh = null
        mainHandler.removeCallbacks(pendingOrderIdleRunnable)
        // Never blank a shown row with a held transient-empty
        // scan at the return boundary (0.91.0).
        if (DikcizHomeOrderStability.isTransientEmptyDock(
                displayedKeys = dockView.entries.map { it.key },
                candidateKeys = pending.entries.map { it.key },
                usageAvailable = pending.usageAvailable,
                hasScores = pending.scores.isNotEmpty(),
                userInitiated = false,
                staticMode = pending.dockMode == DikcizDockMode.Static,
            )
        ) {
            return
        }
        applyDockRefreshResult(pending)
    }

    /** Idle adoption: apply the held refresh once untouched. */
    private fun applyPendingDockRefreshIfIdle() {
        val pending = pendingDockRefresh ?: return
        if (!isActivityStarted || isFinishing || isDestroyed) return
        val now = SystemClock.elapsedRealtime()
        if (!DikcizHomeOrderStability.isIdle(
                now,
                homeVisibleSinceMilliseconds,
                homeLastTouchMilliseconds,
            )
        ) {
            schedulePendingOrderIdleApply()
            return
        }
        pendingDockRefresh = null
        applyDockRefreshResult(pending)
    }

    private fun schedulePendingOrderIdleApply() {
        mainHandler.removeCallbacks(pendingOrderIdleRunnable)
        val deadline = DikcizHomeOrderStability
            .idleDeadlineMilliseconds(
                homeVisibleSinceMilliseconds,
                homeLastTouchMilliseconds,
            )
        val delay = (deadline - SystemClock.elapsedRealtime())
            .coerceAtLeast(1_000L)
        mainHandler.postDelayed(pendingOrderIdleRunnable, delay)
    }

    /**
     * Adopt a computed refresh: publish scores/pins/dock row,
     * rebind dock, Frequent/suggestions, categories and group
     * previews. Only called at an adoption boundary (return,
     * off-screen, idle, first fill, owner-initiated change).
     */
    private fun applyDockRefreshResult(result: DockRefreshResult) {
        runCatching {
            if (result.scores.isNotEmpty()) {
                lastFrecencyScores = result.scores
                lastFrecencyPins = result.pins
                DikcizDisplayedOrderState.publishScores(
                    result.scores, result.pins,
                )
            }
            result.stabilityState?.let { state ->
                dockExecutor.execute {
                    DikcizDockStabilityState.write(
                        applicationContext, state,
                    )
                }
            }
            result.dockMode?.let { mode ->
                DikcizDockRowState.publish(
                    mode,
                    result.entries.map {
                        it.key.substringBefore('/')
                    },
                )
                // Remember the adopted row so a recreated
                // activity seeds it synchronously (0.91.0).
                DikcizDockRowState.publishDisplayed(
                    mode,
                    result.entries.map { it.key },
                )
                runCatching {
                    dockExecutor.execute {
                        DikcizDockRowState.persist(applicationContext)
                    }
                }
            }
            // Mis-tap guard clock: identity change of
            // the variable slot starts the cooldown.
            if (result.variablePackage != dockVariablePackage) {
                dockVariablePackage = result.variablePackage
                dockVariableChangedAtMilliseconds =
                    System.currentTimeMillis()
            }
            dockView.setEntries(result.entries)
            registerDockAutomationViews()
            lastSuggestionEntries = result.suggestionEntries
            bindSuggestionsWidgets()
            bindCategoriesWidgets(adoptNewOrder = true)
            // Fresh scores/prediction can reorder
            // group previews; refresh the tiles.
            cachedPageAutomationViews.values.forEach { views ->
                views.values
                    .filterIsInstance<AppGroupTile>()
                    .forEach { refreshAppGroupTile(it) }
            }
            dikcizLogger.debug(
                EVENT_DOCK_REFRESHED,
                mapOf(
                    FIELD_ENTRY_COUNT to result.entries.size,
                    FIELD_USAGE_AVAILABLE to result.usageAvailable,
                ),
            )
            publishAutomationUIRendered()
            if (!isActivityStarted) {
                // Off-screen adoption: adopt the Frequent pool
                // now too, after the dock row published above,
                // so the next return serves one stable order.
                dockExecutor.execute {
                    runCatching {
                        DikcizDataSurfaceCommands
                            .prewarmFrequentOrder(applicationContext)
                    }
                }
            }
        }.onFailure { exception ->
            dikcizLogger.warn(
                EVENT_DOCK_REFRESHED,
                mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
            )
        }
    }

    /**
     * Whether [result] may adopt now or must hold as pending.
     * Holds when any displayed surface (dock, suggestions,
     * categories) already shows an order and Home is visible
     * and not idle; the held result applies at the next
     * return/off-screen/idle boundary.
     */
    private fun dockRefreshDecision(
        result: DockRefreshResult,
        userInitiated: Boolean,
    ): DikcizHomeOrderStability.Decision {
        // First fill of an empty dock always applies: the
        // categories-only guard below held the recovery scan
        // for 45s after a blank row was adopted, so the dock
        // stayed gone after Back/a fresh launch (0.91.0).
        if (dockView.entries.isEmpty() && result.entries.isNotEmpty()) {
            return DikcizHomeOrderStability.Decision.ApplyNow
        }
        val now = SystemClock.elapsedRealtime()
        val surfaces = listOf(
            dockView.entries.map { it.key } to
                result.entries.map { it.key },
            lastSuggestionEntries.map { it.key } to
                result.suggestionEntries.map { it.key },
        )
        for ((displayed, candidate) in surfaces) {
            if (DikcizHomeOrderStability.decide(
                    homeVisible = isActivityStarted,
                    displayedKeys = displayed,
                    candidateKeys = candidate,
                    nowMilliseconds = now,
                    visibleSinceMilliseconds =
                        homeVisibleSinceMilliseconds,
                    lastTouchMilliseconds =
                        homeLastTouchMilliseconds,
                    userInitiated = userInitiated,
                ) == DikcizHomeOrderStability.Decision.HoldPending
            ) {
                return DikcizHomeOrderStability.Decision.HoldPending
            }
        }
        // Categories-only change: fresh scores would reorder
        // the top row/members even when dock and suggestions
        // happen to be unchanged.
        if (!userInitiated && isActivityStarted &&
            result.scores.isNotEmpty() &&
            result.scores != lastFrecencyScores &&
            displayedCategoryOrder.values.any { it.isNotEmpty() } &&
            !DikcizHomeOrderStability.isIdle(
                now,
                homeVisibleSinceMilliseconds,
                homeLastTouchMilliseconds,
            )
        ) {
            return DikcizHomeOrderStability.Decision.HoldPending
        }
        return DikcizHomeOrderStability.Decision.ApplyNow
    }

    /**
     * Seed an empty dock synchronously from the last adopted
     * row (process state, else the private persisted copy) so
     * a recreated activity — Back, fresh launch, process
     * death — shows the row on the first frame instead of an
     * empty band until the usage scan lands (0.91.0). The
     * async refresh then adopts/holds by the usual rules;
     * blocked packages and the current dock count apply.
     */
    private fun seedDockFromLastDisplayed(
        chrome: DikcizChromeConfiguration,
        configuration: HomeConfiguration,
    ) {
        if (dockView.entries.isNotEmpty() || isSafeMode ||
            chrome.dockMode == DikcizDockMode.Static
        ) {
            return
        }
        DikcizDockRowState.restore(applicationContext)
        if (DikcizDockRowState.displayedMode != chrome.dockMode) return
        val frecency = configuration.frecency
        val blocked = frecency.hiddenPackages +
            frecency.excludedPackages + packageName +
            if (chrome.dockMode == DikcizDockMode.Predictive) {
                frecency.dontLearnPackages
            } else {
                emptySet()
            }
        val entries = DikcizDockRowState.displayedKeys
            .map { it.substringBefore('/') }
            .filter { it !in blocked }
            .distinct()
            .mapNotNull { packageName ->
                runCatching {
                    dockEntry(packageName, chrome.dockHeightDp)
                }.getOrNull()
            }
            .take(chrome.dockCount)
            .mapIndexed { index, entry ->
                entry.copy(semanticID = dikcizDockSemanticID(index))
            }
        if (entries.isNotEmpty()) {
            dockView.setEntries(entries)
            registerDockAutomationViews()
        }
    }

    // detekt: boundary - dock is decorative: any ranking failure is logged, the row is kept/hidden and the in-flight flag clears on the main post
    @Suppress("TooGenericExceptionCaught")
    internal fun refreshDock(userInitiated: Boolean = false) {
        val configuration = homeConfiguration ?: return
        // Effective dock: profile over chrome.
        val chrome = DikcizProfiles.effectiveChrome(configuration)
        dockView.dockHeightDp = chrome.dockHeightDp
        val suggestionsEnabled =
            configuration.frecency.suggestionsEnabled
        val hasCategoriesWidget = configuration.pages.any { page ->
            page.widgets.any { it is CategoriesHomeWidget && it.enabled }
        }
        if (isSafeMode ||
            (chrome.dockMode == DikcizDockMode.Static &&
                !suggestionsEnabled && !hasCategoriesWidget)
        ) {
            dockRefreshGeneration += 1
            dockRefreshPending = false
            dockRefreshPendingUserInitiated = false
            pendingDockRefresh = null
            mainHandler.removeCallbacks(pendingOrderIdleRunnable)
            if (dockView.entries.isNotEmpty()) {
                dockView.setEntries(emptyList())
                registerDockAutomationViews()
            }
            lastSuggestionEntries = emptyList()
            bindSuggestionsWidgets()
            bindCategoriesWidgets(adoptNewOrder = true)
            dockVariablePackage = null
            DikcizDockRowState.clear()
            runCatching {
                dockExecutor.execute {
                    DikcizDockRowState.persist(applicationContext)
                }
            }
            if (!isActivityStarted && !isSafeMode) {
                dockExecutor.execute {
                    runCatching {
                        DikcizDataSurfaceCommands
                            .prewarmFrequentOrder(applicationContext)
                    }
                }
            }
            return
        }
        seedDockFromLastDisplayed(chrome, configuration)
        // Coalesce: home return, package changes and configuration
        // reloads all request a refresh, and each one is a usage-event
        // scan. One scan in flight plus at most one queued re-run (with
        // the then-current configuration) replaces a queue of scans
        // whose results are all discarded but the last. The
        // suggestion strip rides the same scan.
        if (dockRefreshInFlight) {
            dockRefreshPending = true
            dockRefreshPendingUserInitiated =
                dockRefreshPendingUserInitiated || userInitiated
            return
        }
        dockRefreshInFlight = true
        val generation = ++dockRefreshGeneration
        dockExecutor.execute {
            // The dock is decorative: any usage/ranking/icon failure
            // hides or keeps the row and clears the in-flight flag,
            // it never crashes Home or wedges refresh forever.
            val result = try {
                dockRefreshResult(chrome)
            } catch (exception: RuntimeException) {
                dikcizLogger.warn(
                    EVENT_DOCK_REFRESHED,
                    mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
                )
                null
            } catch (ignored: OutOfMemoryError) {
                null
            }
            mainHandler.post {
                dockRefreshInFlight = false
                val rerun = dockRefreshPending
                val rerunUserInitiated =
                    dockRefreshPendingUserInitiated
                dockRefreshPending = false
                dockRefreshPendingUserInitiated = false
                if (!isDestroyed && !isFinishing && result != null &&
                    generation == dockRefreshGeneration &&
                    !DikcizHomeOrderStability.isTransientEmptyDock(
                        displayedKeys = dockView.entries.map { it.key },
                        candidateKeys = result.entries.map { it.key },
                        usageAvailable = result.usageAvailable,
                        hasScores = result.scores.isNotEmpty(),
                        userInitiated = userInitiated,
                        staticMode = result.dockMode ==
                            DikcizDockMode.Static,
                    )
                ) {
                    // Order stability (0.87.0): a scan landing
                    // while Home is visible must not move icons
                    // under the owner's finger. Hold it as
                    // pending for the next return/off-screen/
                    // idle boundary; the cached order stays.
                    when (dockRefreshDecision(result, userInitiated)) {
                        DikcizHomeOrderStability.Decision.ApplyNow -> {
                            pendingDockRefresh = null
                            mainHandler.removeCallbacks(
                                pendingOrderIdleRunnable,
                            )
                            applyDockRefreshResult(result)
                        }
                        DikcizHomeOrderStability.Decision.HoldPending -> {
                            pendingDockRefresh = result
                            schedulePendingOrderIdleApply()
                        }
                    }
                }
                if (rerun && !isDestroyed && !isFinishing) {
                    refreshDock(userInitiated = rerunUserInitiated)
                }
            }
        }
    }

    private fun dockRefreshResult(
        chrome: DikcizChromeConfiguration,
    ): DockRefreshResult {
        val frecency = homeConfiguration?.frecency
            ?: DikcizFrecencyConfiguration()
        // Hidden and excluded packages never reach the dock or
        // the suggestion strip, in either dynamic mode.
        val blocked = frecency.hiddenPackages +
            frecency.excludedPackages + packageName
        val applications = launchableApps().filter {
            it.component.packageName !in blocked
        }
        // One breakdown scan feeds dock ranking, suggestions
        // and the group-order cache whenever either surface
        // needs scores.
        val needsScores = chrome.dockMode ==
            DikcizDockMode.Frecency ||
            chrome.dockMode == DikcizDockMode.Predictive ||
            frecency.suggestionsEnabled ||
            homeConfiguration?.pages?.any { page ->
                page.widgets.any {
                    it is CategoriesHomeWidget && it.enabled
                }
            } == true
        val breakdowns: List<DikcizFrecencyBreakdown>
        var usageAvailable = false
        // Fresh scores/pins stay local to the scan and publish
        // only when the result is adopted (0.87.0); writing
        // the shared cache here let a page-switch categories
        // bind reorder mid-aim before the dock even applied.
        var freshScores: Map<String, Double> = emptyMap()
        var freshPins: Map<String, Int> = emptyMap()
        if (needsScores) {
            val (ranked, detailed) = frecencyBreakdowns(
                frecency, applications,
            )
            breakdowns = ranked
            usageAvailable = detailed.available
            freshScores = breakdowns.associate {
                it.packageName to it.score
            }
            freshPins = breakdowns.mapNotNull { breakdown ->
                val index = breakdown.pinIndex
                    ?: breakdown.tempPinIndex?.let {
                        DikcizFrecencyConfiguration.MAXIMUM_PINS + it
                    }
                index?.let { breakdown.packageName to it }
            }.toMap()
        } else {
            breakdowns = emptyList()
        }
        val hasSuggestionsWidget = homeConfiguration?.pages
            ?.any { page ->
                page.widgets.any { it is SuggestionsHomeWidget }
            } == true
        // Predictive dock mode computes suggestions even with
        // no suggestions widget placed: the dock row is the
        // surface. The limit covers a wide dock (dockCount up
        // to 16) as well as the widget cap; widget binding
        // still truncates to its own capacity.
        val suggestionEntries =
            if (frecency.suggestionsEnabled &&
                dikcizDockNeedsSuggestionEntries(
                    chrome.dockMode, hasSuggestionsWidget,
                )
            ) {
                runCatching {
                    buildSuggestionEntries(
                        freshScores, applications,
                        frecency, drawer = false,
                        limit = maxOf(
                            DikcizSuggestions
                                .MAXIMUM_WIDGET_SUGGESTIONS,
                            if (chrome.dockMode ==
                                DikcizDockMode.Predictive
                            ) {
                                chrome.dockCount
                            } else {
                                0
                            },
                        ),
                    )
                }.getOrElse { emptyList() }
            } else {
                emptyList()
            }
        if (chrome.dockMode == DikcizDockMode.Static) {
            // Dock-row publication happens at adoption
            // (dockMode rides the result), not at scan time.
            return DockRefreshResult(
                emptyList(), usageAvailable, suggestionEntries, null,
                scores = freshScores,
                pins = freshPins,
                dockMode = chrome.dockMode,
            )
        }
        val rankedPackages: List<String>
        var variablePackage: String? = null
        var pendingStabilityState:
            DikcizDockStabilityState.State? = null
        if (chrome.dockMode == DikcizDockMode.Frecency) {
            // Pins render without usage; non-pins need a positive
            // score (score floor). See dockPackages.
            val dockRanked = DikcizFrecencyScoring.dockPackages(
                breakdowns, usageAvailable,
            )
            // Stability engine: hysteresis margin + per-day
            // churn budget over the visible order. Pins and
            // temp-pins exempt. Then pinned anchors hold fixed
            // leading slots and exactly the last slot may vary
            // with prediction (0.55.0). State is private
            // derived data; a failed read degrades to plain
            // ranking with no variable slot.
            val planned = runCatching {
                val state = DikcizDockStabilityState.read(
                    applicationContext,
                )
                val today = System.currentTimeMillis() /
                    DikcizFrecencyScoring.DAY_MILLISECONDS
                val spent = if (state.epochDay == today) {
                    state.churnSpent
                } else {
                    0
                }
                val budget = (
                    frecency.effectiveChurnBudgetPerDay() - spent
                    ).coerceAtLeast(0)
                val pinnedPackages = breakdowns
                    .filter { it.pinned || it.tempPinned }
                    .map { it.packageName }.toSet()
                val scores = breakdowns.associate {
                    it.packageName to it.score
                }
                val stabilized = DikcizStability.stabilize(
                    previousOrder = state.order,
                    ranked = dockRanked,
                    scores = scores,
                    pinned = pinnedPackages,
                    margin = frecency.effectiveHysteresisMargin(),
                    churnBudget = budget,
                )
                // Anchors: permanent pins in config order.
                val anchors = breakdowns
                    .filter { it.pinned }
                    .sortedBy { it.pinIndex ?: Int.MAX_VALUE }
                    .map { it.packageName }
                    .distinct()
                // Cold-start exploration slot (0.58.0): one new
                // app gets a visible position to earn evidence,
                // applied before the variable-slot plan so anchors
                // and the variable slot still hold.
                val coldPackages = if (frecency.coldStartGrace) {
                    breakdowns.filter {
                        it.adjustmentLabels.any { label ->
                            label.startsWith("New app")
                        }
                    }.map { it.packageName }.toSet()
                } else {
                    emptySet()
                }
                val exploredOrder =
                    DikcizSignalAdjustments.explorationSlot(
                        stabilized.order, coldPackages,
                        protectedPrefix = anchors.size,
                    )
                // Variable candidate: top confident suggestion
                // (never the exploration pick).
                val candidate = suggestionEntries.firstOrNull()
                    ?.key?.substringBefore('/')
                val plan = DikcizDockVariableSlot.plan(
                    rankedStable = exploredOrder,
                    anchors = anchors,
                    dockCount = chrome.dockCount,
                    variableCandidate = candidate,
                    incumbentVariable = state.variablePackage,
                    scores = scores,
                    margin = frecency.effectiveHysteresisMargin(),
                    variableEnabled =
                        frecency.dockVariableSlotEnabled,
                )
                // Persisted only when this order is adopted
                // (0.87.0): a held order must not become the
                // stability baseline before it was ever shown.
                pendingStabilityState =
                    DikcizDockStabilityState.State(
                        order = plan.order.take(
                            DikcizChromeConfiguration.MAXIMUM_DOCK_COUNT,
                        ),
                        epochDay = today,
                        churnSpent = spent + stabilized.churn,
                        variablePackage = plan.variablePackage,
                    )
                plan
            }.getOrElse {
                DikcizDockVariableSlot.Plan(
                    dockRanked.take(chrome.dockCount), null,
                    emptyList(),
                )
            }
            rankedPackages = planned.order
            variablePackage = planned.variablePackage
        } else if (chrome.dockMode == DikcizDockMode.Predictive) {
            // One reserved slot for the most-recent app
            // (home -> back), a second only on an extremely
            // strong alternation signal; suggestions next
            // (hidden/excluded/dont-learn already filtered by
            // buildSuggestionEntries), frecency ranking fills
            // the rest. No stability state and no variable
            // slot: apart from the reserved recency slot the
            // row is the prediction, variablePackage stays
            // null so the mis-tap guard never arms, and
            // switching back to frecency mode resumes its
            // saved order. Dont-learn is excluded from the
            // recency slot and the fill too, so it cannot
            // re-enter through the back door.
            val recentUsage = DikcizAppUsage.dockSamples(
                applicationContext,
            )
            if (recentUsage.available) {
                usageAvailable = true
            }
            rankedPackages = DikcizDockRanking.predictiveOrder(
                suggestionPackages = suggestionEntries.map {
                    it.key.substringBefore('/')
                },
                frecencyPackages =
                    DikcizFrecencyScoring.dockPackages(
                        breakdowns, usageAvailable,
                    ),
                // Overscan like recents: unlaunchable
                // candidates drop while building entries.
                count = chrome.dockCount +
                    MAXIMUM_DOCK_CANDIDATE_OVERSCAN,
                excludedPackages = blocked +
                    frecency.dontLearnPackages,
                recentSamples = if (recentUsage.available) {
                    recentUsage.samples
                } else {
                    emptyList()
                },
                nowMilliseconds = System.currentTimeMillis(),
            )
        } else {
            val usage = DikcizAppUsage.dockSamples(applicationContext)
            usageAvailable = usage.available
            rankedPackages = if (usage.available) {
                DikcizDockRanking.rank(
                    samples = usage.samples,
                    mode = chrome.dockMode,
                    // Rank past the dock count: unlaunchable packages are
                    // filtered while building entries, and filtering
                    // after taking dockCount left slots empty even when
                    // more eligible apps existed.
                    count = chrome.dockCount +
                        MAXIMUM_DOCK_CANDIDATE_OVERSCAN,
                    nowMilliseconds = System.currentTimeMillis(),
                    excludedPackages = blocked,
                ).map { it.packageName }
            } else {
                emptyList()
            }
        }
        val entries = rankedPackages.asSequence()
            .mapNotNull { packageName ->
                runCatching {
                    dockEntry(
                        packageName, chrome.dockHeightDp,
                        isVariable = packageName == variablePackage,
                    )
                }.getOrNull()
            }
            .take(chrome.dockCount)
            .mapIndexed { index, entry ->
                entry.copy(
                    semanticID = dikcizDockSemanticID(index),
                    onSelected = {
                        // Mis-tap guard: owner finger only;
                        // deliberate automation taps are not
                        // the finger this protects.
                        val actor = DikcizActorContext.current()
                        val ownerFinger =
                            when (actor?.effective?.kind) {
                                null, DikcizActorKind.OwnerUi,
                                DikcizActorKind.Gesture -> true
                                else -> false
                            }
                        val component = ComponentName
                            .unflattenFromString(entry.key)
                        if (component != null &&
                            (!entry.isVariable || !ownerFinger ||
                                DikcizDockVariableSlot
                                    .variableTapAccepted(
                                        dockVariableChangedAtMilliseconds,
                                        System.currentTimeMillis(),
                                    ))
                        ) {
                            launchExplicitComponent(
                                component,
                                DikcizLaunchSource.Dock,
                                rankShown = index,
                            )
                        }
                    },
                )
            }
            .toList()
        // If entry building dropped the variable package
        // (unlaunchable), no slot varies.
        val renderedVariable = entries
            .firstOrNull { it.isVariable }
            ?.key?.substringBefore('/')
        // The row actually shown publishes at adoption so
        // the frecency projection keeps Frequent apps from
        // duplicating the predictive dock (0.73.0) without
        // changing dock flags under a visible widget (0.87.0).
        return DockRefreshResult(
            entries, usageAvailable, suggestionEntries,
            renderedVariable,
            scores = freshScores,
            pins = freshPins,
            dockMode = chrome.dockMode,
            stabilityState = pendingStabilityState,
        )
    }

    // detekt: probe - any label lookup failure omits this dock entry (null) instead of failing the row
    @Suppress("TooGenericExceptionCaught")
    private fun dockEntry(
        packageName: String,
        dockHeightDp: Int,
        isVariable: Boolean = false,
    ): DikcizDockView.Entry? {
        val component = DikcizAppCatalogue.launchComponent(
            packageManager, this.packageName, packageName,
        ) ?: return null
        val label = activityLabel(component)
            ?: applicationLabel(packageName)
            ?: packageName
        val application = DikcizLaunchableApp(label = label, component = component)
        return DikcizDockView.Entry(
            key = component.flattenToString(),
            label = label,
            icon = appIconCache.icon(
                component,
                densityPixels(
                    DikcizDockView.iconSizeDp(dockHeightDp),
                ),
            ) ?: appIconCache.packageIcon(
                packageName,
                densityPixels(
                    DikcizDockView.iconSizeDp(dockHeightDp),
                ),
            ),
            // Placeholder; refreshDock assigns the opaque slot index once
            // filtering settles which entries actually render.
            semanticID = SEMANTIC_DOCK,
            isVariable = isVariable,
            onSelected = {
                launchExplicitComponent(
                    component, DikcizLaunchSource.Dock,
                )
            },
            onLongPressed = { cell ->
                showAppMenu(
                    application,
                    AppSurface.FRECENT_DOCK,
                    anchorView = cell,
                )
            },
        )
    }

    /** Gesture context from real view bounds (T4 precedence). */
    private fun homeGestureContext(rawX: Float, rawY: Float): DikcizGestureContext {
        val configuration = homeConfiguration
        fun contains(view: View): Boolean {
            if (view.visibility != View.VISIBLE || view.width <= 0 ||
                view.height <= 0
            ) {
                return false
            }
            val location = IntArray(2)
            view.getLocationOnScreen(location)
            return rawX >= location[0] && rawX < location[0] + view.width &&
                rawY >= location[1] && rawY < location[1] + view.height
        }
        val bounds = homeGestureActivationBounds()
        val bottomZone = bounds != null &&
            rawY >= bounds.bottom - densityPixels(
                DikcizHomeGestureDetector.ACTIVATION_HEIGHT_DP,
            )
        var startOnWidget = false
        var scrollDeclaration: DikcizHtmlWidgetView
            .ScrollDeclaration? = null
        var nativeCanScrollUp = false
        var nativeCanScrollDown = false
        var nativeScrollable = false
        var startInWidgetEdgeStrip = false
        var startOnWidgetGestureRegion = false
        if (::widgetContainer.isInitialized) {
            for (index in 0 until widgetContainer.childCount) {
                val child = widgetContainer.getChildAt(index)
                if (child.visibility == View.VISIBLE &&
                    contains(child)
                ) {
                    startOnWidget = true
                    val htmlView = child.findHtmlWidgetView()
                    startOnWidgetGestureRegion =
                        htmlView?.isGestureRegionStart(rawX, rawY) == true
                    // Native categories widget scrolls too:
                    // without this declaration the paging
                    // detector claimed its vertical drags
                    // and bounced to the page below (the
                    // ScrollView's disallow-intercept does
                    // not reach the activity detector).
                    val categoriesView =
                        child.findCategoriesWidgetView()
                    if (categoriesView != null) {
                        nativeScrollable = true
                        nativeCanScrollUp =
                            categoriesView.canScrollUp()
                        nativeCanScrollDown =
                            categoriesView.canScrollDown()
                        val location = IntArray(2)
                        categoriesView.getLocationOnScreen(location)
                        val strip = densityPixels(
                            WIDGET_EDGE_STRIP_DP,
                        )
                        startInWidgetEdgeStrip =
                            rawX < location[0] + strip ||
                            rawX >= location[0] +
                            categoriesView.width - strip
                    }
                    val declaration = htmlView?.scrollDeclaration
                    if (htmlView != null && declaration != null) {
                        scrollDeclaration = declaration
                        val location = IntArray(2)
                        htmlView.getLocationOnScreen(location)
                        val strip = densityPixels(
                            WIDGET_EDGE_STRIP_DP,
                        )
                        startInWidgetEdgeStrip =
                            rawX < location[0] + strip ||
                            rawX >= location[0] + htmlView.width - strip
                    }
                    break
                }
            }
        }
        val columns = configuration?.pagesByColumn().orEmpty()
        val selected = configuration?.selectedPage()
        val columnIndex = if (configuration != null && selected != null) {
            configuration.columnIndex(selected)
        } else {
            0
        }
        val keyguard = getSystemService(
            android.app.KeyguardManager::class.java,
        )
        return DikcizGestureContext(
            drawerOpen = !::appDrawer.isInitialized || appDrawer.isOpen,
            dialogOpen = activeDialog != null || isConfigurationErrorVisible,
            safeMode = isSafeMode,
            editing = activeWidgetEdit != null ||
                activeWidgetResize != null || activeWidgetMove != null ||
                pendingWidgetMove?.isMoveReady == true ||
                armedWidgetMoveID != null,
            keyguardLocked = keyguard?.isKeyguardLocked == true,
            startOnDock = ::dockView.isInitialized &&
                contains(dockView),
            startOnCards = ::agentCardsContainer.isInitialized &&
                contains(agentCardsContainer),
            startOnChrome = (::launcherControl.isInitialized &&
                contains(launcherControl)) ||
                (::bottomChromeRow.isInitialized && contains(bottomChromeRow)) ||
                (::horizontalPageIndicator.isInitialized &&
                    contains(horizontalPageIndicator)) ||
                (::verticalPageIndicator.isInitialized &&
                    contains(verticalPageIndicator)),
            startOnBottomChrome = (::launcherControl.isInitialized &&
                contains(launcherControl)) ||
                (::bottomChromeRow.isInitialized && contains(bottomChromeRow)),
            startOnWidget = startOnWidget,
            startOnScrollableWidget =
                scrollDeclaration != null || nativeScrollable,
            widgetCanScrollUp =
                scrollDeclaration?.canScrollUp == true ||
                nativeCanScrollUp,
            widgetCanScrollDown =
                scrollDeclaration?.canScrollDown == true ||
                nativeCanScrollDown,
            startInWidgetEdgeStrip = startInWidgetEdgeStrip,
            startOnWidgetGestureRegion = startOnWidgetGestureRegion,
            startInBottomZone = bottomZone,
            hasPageToLeft = columnIndex > 0,
            hasPageToRight = columnIndex < columns.size - 1,
            hasPageAbove = configuration != null && selected != null &&
                configuration.rowIndex(selected) > 0,
            hasPageBelow = configuration != null && selected != null &&
                configuration.rowIndex(selected) <
                configuration.pagesInColumn(selected.position.column).size - 1,
        )
    }

    /** Relative paging swipe: select the neighbour page, if any. */
    private fun performPageSwipe(direction: PageMoveDirection) {
        val configuration = homeConfiguration ?: return
        val selected = configuration.selectedPage() ?: return
        val target = when (direction) {
            PageMoveDirection.Left, PageMoveDirection.Right -> {
                val columns = configuration.pagesByColumn()
                val index = configuration.columnIndex(selected) +
                    direction.columnOffset
                columns.getOrNull(index)
                    ?.minByOrNull { page ->
                        kotlin.math.abs(page.position.row - selected.position.row)
                    }
            }
            PageMoveDirection.Up, PageMoveDirection.Down -> {
                val rows = configuration.pagesInColumn(selected.position.column)
                rows.getOrNull(
                    configuration.rowIndex(selected) + direction.rowOffset,
                )
            }
        }
        target?.let { selectPage(it.id) }
    }

    /** Execute one resolved gesture action (owner touch, T4). */
    private fun performGestureAction(
        gesture: DikcizGesture,
        action: DikcizGestureAction,
    ) {
        val configuration = homeConfiguration ?: return
        // T5: gesture mappings are config-authored actions, so they
        // pass policy as the gesture actor (policy-only: the grant
        // layer for gestures is the pin/activation checks below).
        // OpenDrawer/OpenSearch are owner-touch navigation with no
        // command type and are not policy-gated, like tile taps.
        val policyType = when (action.kind) {
            DikcizGestureActionKind.SelectPage -> "selectPage"
            DikcizGestureActionKind.SwitchProfile -> "profileSwitch"
            DikcizGestureActionKind.LaunchApp -> "launchApp"
            DikcizGestureActionKind.ToggleDnd -> "dndSet"
            DikcizGestureActionKind.ActivateContextMode ->
                "contextModeActivate"
            else -> null
        }
        // One server execution identity for this gesture dispatch,
        // shared by the policy check and any command it constructs.
        val gestureExecutionId = DikcizActorPipeline.newExecutionId()
        if (policyType != null) {
            try {
                DikcizPolicy.requireCommandTarget(
                    DikcizActor(
                        DikcizActorKind.Gesture, gesture.persistedValue,
                    ),
                    policyType,
                    JSONObject().apply {
                        action.pageId?.let { put("pageId", it) }
                        action.profileId?.let { put("profileId", it) }
                        action.modeId?.let { put("modeId", it) }
                        action.component?.let { put("component", it) }
                    },
                    safeMode = isSafeMode,
                    executionId = gestureExecutionId,
                )
            } catch (exception: DikcizAutomationRequestException) {
                Toast.makeText(
                    this,
                    DikcizUserErrors.message(exception, "Blocked by policy"),
                    Toast.LENGTH_SHORT,
                ).show()
                return
            }
        }
        when (action.kind) {
            DikcizGestureActionKind.None -> Unit
            DikcizGestureActionKind.OpenDrawer ->
                openAppDrawer(DRAWER_SOURCE_GESTURE)
            DikcizGestureActionKind.OpenSearch -> {
                openAppDrawer(DRAWER_SOURCE_GESTURE)
                appDrawer.searchInput.requestFocus()
            }
            DikcizGestureActionKind.SelectPage ->
                action.pageId?.let { selectPage(it) }
            DikcizGestureActionKind.SwitchProfile -> {
                val profileId = action.profileId ?: return
                val command = DikcizAutomationCommand(
                    DikcizAutomationControlPlane.TYPE_PROFILE_SWITCH,
                    JSONObject().put(
                        DikcizAutomationControlPlane.KEY_PROFILE_ID,
                        profileId,
                    ),
                    actor = DikcizActor(
                        DikcizActorKind.Gesture, gesture.persistedValue,
                    ),
                    executionId = gestureExecutionId,
                )
                runCatching { profileSwitchAutomation(command) }
                    .onFailure {
                        Toast.makeText(
                            this, "Profile unavailable",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
            }
            DikcizGestureActionKind.LaunchApp -> {
                val component = action.component
                    ?.let(ComponentName::unflattenFromString) ?: return
                if (component.packageName in
                    configuration.frecency.hiddenPackages
                ) {
                    Toast.makeText(
                        this, R.string.dikciz_unavailable_app,
                        Toast.LENGTH_SHORT,
                    ).show()
                    return
                }
                launchExplicitComponent(component)
            }
            DikcizGestureActionKind.ToggleDnd -> {
                // Fire-time pin check (B1): only a toggleDnd
                // mapping pinned by a DND-authorized save toggles.
                // A mapping planted via config file, backup or an
                // edit.v5 save that preserved it unpinned is inert.
                val activeProfile = DikcizProfiles
                    .activeProfile(configuration)
                val source = if (activeProfile.gestureMappings
                        ?.containsKey(gesture) == true
                ) {
                    "profile:${activeProfile.id}"
                } else {
                    "base"
                }
                val mapping = DikcizProfiles
                    .effectiveGestures(configuration).mapping(gesture)
                if (!DikcizDndPinStore.toggleDndPinned(
                        applicationContext, source, gesture, mapping,
                    )
                ) {
                    Toast.makeText(
                        this,
                        "Do Not Disturb gesture not activated; " +
                            "re-save it as owner",
                        Toast.LENGTH_SHORT,
                    ).show()
                    return
                }
                val result = DikcizDnd.toggle(applicationContext)
                val message = when (result.optString("outcome")) {
                    "applied", "requested" ->
                        "Do Not Disturb: ${result.optString("filter")}"
                    "permission_required" ->
                        "Grant Do Not Disturb access in Settings first"
                    else -> "Do Not Disturb unavailable"
                }
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            }
            DikcizGestureActionKind.ActivateContextMode -> {
                // Context modes were removed in 0.53; a legacy
                // mapping parses but is inert.
                Toast.makeText(
                    this, "Context modes were removed",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    private fun homeGestureActivationBounds(): Rect? {
        // Bounds come from the launcher content area, never from the
        // chrome row: with empty chromeShortcuts (or the row otherwise
        // gone) the controls have no visible rect, and measuring from
        // them killed the drawer gesture exactly when it was the only
        // way into the drawer. The detector trims this to its bottom
        // activation band; fitsSystemWindows keeps it inside the bars.
        val content = Rect()
        if (launcherContent.getGlobalVisibleRect(content)) {
            return content
        }
        val page = Rect()
        return if (pageScrollView.getGlobalVisibleRect(page)) page else null
    }

    /**
     * The page child already received the down event before the gesture threshold was
     * reached, so it needs an explicit cancel or it stays visually pressed.
     */
    private fun cancelPendingTouchDelivery(event: MotionEvent) {
        val cancellation = MotionEvent.obtain(event)
        cancellation.action = MotionEvent.ACTION_CANCEL
        super.dispatchTouchEvent(cancellation)
        cancellation.recycle()
    }

    /**
     * Builds a platform dialog on the Dikciz dark panel theme. Without an explicit theme
     * these sheets resolve the generic platform alert surface, which reads as unfinished
     * plumbing next to the launcher's own chrome.
     */
    internal fun createPanelColumn(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), NO_PADDING, standardPadding(), standardPadding())
        }
    }

    internal fun createPanelSubtitle(value: String): TextView {
        return TextView(this).apply {
            contentDescription = value
            setPadding(
                NO_PADDING,
                NO_PADDING,
                NO_PADDING,
                densityPixels(PANEL_SUBTITLE_GAP_DP),
            )
            setTextColor(getColor(R.color.dikciz_muted_foreground))
            text = value
        }
    }

    internal fun createPanelRouteButton(
        label: String,
        iconResourceID: Int,
        isDestructive: Boolean,
        onSelected: () -> Unit,
    ): Button {
        val textColorResourceID = if (isDestructive) {
            R.color.dikciz_destructive_foreground
        } else {
            R.color.dikciz_foreground
        }
        return Button(this).apply {
            background = getDrawable(R.drawable.dikciz_panel_route)
            setTag(R.id.dikciz_preserve_background, true)
            compoundDrawablePadding = densityPixels(PANEL_ROUTE_ICON_GAP_DP)
            contentDescription = label
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            isAllCaps = false
            minHeight = densityPixels(PANEL_ROUTE_HEIGHT_DP)
            minimumHeight = densityPixels(PANEL_ROUTE_HEIGHT_DP)
            setCompoundDrawablesRelativeWithIntrinsicBounds(
                iconResourceID,
                NO_DRAWABLE,
                NO_DRAWABLE,
                NO_DRAWABLE,
            )
            setPadding(
                densityPixels(PANEL_ROUTE_HORIZONTAL_PADDING_DP),
                NO_PADDING,
                densityPixels(PANEL_ROUTE_HORIZONTAL_PADDING_DP),
                NO_PADDING,
            )
            setTextColor(getColor(textColorResourceID))
            text = label
            textSize = PANEL_ROUTE_TEXT_SIZE_SP
            setOnClickListener { onSelected() }
        }
    }

    internal fun panelRouteLayoutParameters(): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = densityPixels(PANEL_ROUTE_GAP_DP) }
    }

    /**
     * Settings section heading: a real accessibility heading, so
     * TalkBack heading navigation walks the settings sections
     * instead of reading every row.
     */
    internal fun pageMatchesSearch(page: HomePage, query: String): Boolean {
        val trimmedQuery = query.trim()
        if (trimmedQuery.isEmpty()) {
            return true
        }
        return page.title.contains(trimmedQuery, ignoreCase = true) ||
            page.pageAddress().contains(trimmedQuery, ignoreCase = true)
    }

    internal fun pageSearchEntrySemanticID(pageID: String): String =
        "$SEMANTIC_PAGE_SEARCH_PAGE_PREFIX$pageID"

    internal fun performLauncherControlAction(
        page: HomePage,
        action: DikcizLauncherControlAction,
    ) {
        dikcizLogger.info(
            EVENT_LAUNCHER_CONTROL_ACTION,
            mapOf(FIELD_ACTION to action.semanticAction),
        )
        when (action) {
            DikcizLauncherControlAction.AppDrawer -> openAppDrawer(DRAWER_SOURCE_CONTROL)
            DikcizLauncherControlAction.AddToPage -> showWidgetPicker(page, page.widgets.size)
            DikcizLauncherControlAction.ManagePage -> showPageMenu(page)
            DikcizLauncherControlAction.AddPageRight ->
                createPageAtRailExtremity(PageNavigationAxis.Horizontal, PageInsertionSide.After)
            DikcizLauncherControlAction.AddPageBelow ->
                createPageAtRailExtremity(PageNavigationAxis.Vertical, PageInsertionSide.After)
            DikcizLauncherControlAction.DikcizSettings -> showSettingsDialog()
        }
    }

    private fun openAppDrawer(source: String) {
        if (isSafeMode || appDrawer.isOpen) {
            return
        }
        val frecency = homeConfiguration?.frecency
        val applications = launchableApps().filter { application ->
            frecency == null ||
                application.component.packageName !in frecency.hiddenPackages
        }
        // Scores compute off the open path; until they land, search
        // ranks by label. The dock executor is the usage-scan lane.
        appDrawer.frecencyScores = emptyMap()
        appDrawer.frecencyPins = emptyMap()
        appDrawer.searchAliases = frecency?.aliases ?: emptyMap()
        appDrawer.extraTextByPackage = frecency?.let { config ->
            searchExtraTextByPackage(config)
        } ?: emptyMap()
        appDrawer.groupMembersByPackage = groupMembersByPackage()
        dockExecutor.execute {
            val (scores, pins) = runCatching { frecencyScoresByPackage() }
                .getOrElse { emptyMap<String, Double>() to emptyMap() }
            val context = runCatching { searchContextByPackage() }
                .getOrElse { emptyMap() }
            // Zero-query predictive row rides the same scan.
            val drawerSuggestions = runCatching {
                val configuration = homeConfiguration?.frecency
                    ?: DikcizFrecencyConfiguration()
                buildSuggestionEntries(
                    scores, applications, configuration,
                    drawer = true,
                )
            }.getOrElse { emptyList() }
            lastFrecencyScores = scores
            lastFrecencyPins = pins
            mainHandler.post {
                // Drawer-metadata refresh landing: cache the
                // event-log-derived context (computed above,
                // off-main) and push fresh search inputs to
                // mounted categories widgets even if the
                // drawer already closed. Value-equal inputs
                // and idle widgets make this zero-churn.
                lastContextByPackage = context
                if (!isDestroyed && !isFinishing) {
                    pushCategoriesSearchInputs()
                }
                if (appDrawer.isOpen) {
                    // Setting scores re-applies the current query.
                    appDrawer.frecencyPins = pins
                    appDrawer.contextByPackage = context
                    appDrawer.frecencyScores = scores
                    appDrawer.suggestionEntries = drawerSuggestions
                    registerDrawerSuggestionAutomationViews()
                }
            }
        }
        drawerPreviousFocus = launcherContent.findFocus()
        homeAccessibilityBeforeDrawer = launcherContent.importantForAccessibility
        homeFocusBeforeDrawer = launcherContent.descendantFocusability
        launcherContent.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        launcherContent.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        appDrawer.open(applications)
        refreshSystemBackCallback()
        registerAppDrawerAutomationViews()
        dikcizLogger.info(
            EVENT_APP_DRAWER_OPENED,
            mapOf(
                FIELD_ENTRY_COUNT to applications.size,
                FIELD_SOURCE to source,
            ),
        )
        publishAutomationUIRendered()
    }

    private fun closeAppDrawer() {
        if (!appDrawer.isOpen) {
            return
        }
        appDrawer.close()
        registerDrawerSuggestionAutomationViews()
        launcherContent.importantForAccessibility = homeAccessibilityBeforeDrawer
        launcherContent.descendantFocusability = homeFocusBeforeDrawer
        (drawerPreviousFocus ?: launcherControl.buttons.firstOrNull() ?: launcherControl)
            .requestFocus()
        drawerPreviousFocus = null
        refreshSystemBackCallback()
        clearAppDrawerAutomationViews()
        dikcizLogger.info(EVENT_APP_DRAWER_CLOSED)
        publishAutomationUIRendered()
    }

    /** Correct-everywhere config write (pin/tray/demote/dont-learn). */
    internal fun updateFrecencyCorrection(
        transform: (DikcizFrecencyConfiguration) ->
            DikcizFrecencyConfiguration,
    ) {
        val updated = updateConfiguration { configuration ->
            // Prune expired temp pins on write so config does
            // not accumulate dead tray entries.
            val now = System.currentTimeMillis()
            val pruned = configuration.frecency.copy(
                tempPins = configuration.frecency
                    .activeTempPins(now),
            )
            configuration.copy(frecency = transform(pruned))
        }
        if (!updated) return
        configureLauncherControl()
        refreshDock(userInitiated = true)
        if (appDrawer.isOpen) {
            val frecency = homeConfiguration?.frecency
            appDrawer.searchAliases = frecency?.aliases ?: emptyMap()
        }
    }

    internal fun setAppHidden(application: DikcizLaunchableApp, hidden: Boolean) {
        val packageName = application.component.packageName
        val updated = updateConfiguration { configuration ->
            val frecency = configuration.frecency
            val nextHidden = if (hidden) {
                (frecency.hidden + packageName).distinct()
            } else {
                frecency.hidden - packageName
            }
            configuration.copy(frecency = frecency.copy(hidden = nextHidden))
        }
        if (!updated) return
        if (appDrawer.isOpen) closeAppDrawer()
        configureLauncherControl()
        refreshDock(userInitiated = true)
        cachedPageAutomationViews.values.forEach { views ->
            views.values.filterIsInstance<AppGroupTile>().forEach { tile ->
                refreshAppGroupTile(tile)
            }
        }
        Toast.makeText(
            this,
            getString(
                if (hidden) R.string.dikciz_app_hidden
                else R.string.dikciz_app_unhidden,
                application.label,
            ),
            Toast.LENGTH_SHORT,
        ).show()
    }

    /**
     * Archive/unarchive from the app sheet (0.57.0). Launcher
     * state only; the toast states the honest boundary.
     * Protected packages (Frecency/Muse/role holders) refuse.
     */
    internal fun setAppArchived(
        application: DikcizLaunchableApp,
        archived: Boolean,
    ) {
        val packageName = application.component.packageName
        if (archived) {
            val refusal = DikcizAppArchive.archiveRefusal(
                packageName,
                DikcizAppArchive.protectedPackages(
                    this.packageName,
                    DikcizAppArchive.roleHolders(this),
                ),
                installed = true,
            )
            if (refusal != null) {
                Toast.makeText(
                    this, refusal, Toast.LENGTH_LONG,
                ).show()
                return
            }
        }
        val updated = updateConfiguration { configuration ->
            configuration.copy(
                frecency = if (archived) {
                    DikcizAppArchive.archive(
                        configuration.frecency, packageName,
                        System.currentTimeMillis(),
                    )
                } else {
                    DikcizAppArchive.unarchive(
                        configuration.frecency, packageName,
                    )
                },
            )
        }
        if (!updated) return
        homeConfiguration?.let {
            DikcizHiddenApps.remember(it.frecency.hiddenPackages)
        }
        if (appDrawer.isOpen) closeAppDrawer()
        configureLauncherControl()
        refreshDock(userInitiated = true)
        Toast.makeText(
            this,
            getString(
                if (archived) R.string.dikciz_app_archived
                else R.string.dikciz_app_unarchived,
                application.label,
            ),
            Toast.LENGTH_LONG,
        ).show()
    }

    /**
     * Pinned-shortcut home tile picker (0.57.0): the app's
     * LauncherApps shortcuts; choosing one Android-pins it and
     * places a tile on the selected page.
     */
    internal fun addShortcutTile(
        application: DikcizLaunchableApp,
        shortcutId: String,
        label: String,
    ) {
        val configuration = homeConfiguration ?: return
        val page = configuration.selectedPage() ?: return
        if (layoutMutationBlocked(page.id)) return
        // Android-pin first so the shortcut stays available;
        // failure to pin does not block the tile (tap falls
        // back honestly if the shortcut later disappears).
        val launcherApps = getSystemService(
            android.content.pm.LauncherApps::class.java,
        )
        if (launcherApps != null &&
            launcherApps.hasShortcutHostPermission()
        ) {
            runCatching {
                val query = android.content.pm.LauncherApps
                    .ShortcutQuery()
                    .setPackage(application.component.packageName)
                    .setQueryFlags(
                        android.content.pm.LauncherApps
                            .ShortcutQuery.FLAG_MATCH_PINNED,
                    )
                val handle = AppShortcutFetcher.userHandleFor(
                    this, application.targetKey(),
                ) ?: return@runCatching
                val pinned = launcherApps.getShortcuts(
                    query, handle,
                ).orEmpty().map { it.id }.toMutableSet()
                pinned += shortcutId
                launcherApps.pinShortcuts(
                    application.component.packageName,
                    pinned.toList(),
                    handle,
                )
            }
        }
        val title = label
            .take(configuration.limits.maxTitleCharacters).trim()
            .ifEmpty { application.label }
        val widgetID = newWidgetIDOrShowError(title) ?: return
        val tile = AppHomeWidget(
            id = widgetID,
            title = title,
            component = application.component.flattenToShortString(),
            shortcutId = shortcutId,
            displayStyle = AppWidgetDisplayStyle.IconWithLabel,
            enabled = true,
            cell = requestedCell(DikcizWidgetSpans.app(nativeGrid())),
        )
        val inserted = insertWidget(
            WidgetInsertionTarget(page.id, page.widgets.size),
            tile,
        )
        if (inserted) {
            Toast.makeText(
                this,
                getString(
                    R.string.dikciz_shortcut_tile_added, title,
                ),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    internal fun isForceStopAvailable(): Boolean =
        ::appActionRunner.isInitialized &&
            appActionRunner.isForceStopAvailable()

    internal fun beginAppAction(
        application: DikcizLaunchableApp,
        action: DikcizAppActionType,
    ) {
        if (action == DikcizAppActionType.ForceStop && !appActionRunner.isForceStopAvailable()) {
            showForceStopRootRequirement(application)
            return
        }
        if (!action.isDestructive) {
            runAppActionFromUI(application, action)
            return
        }
        confirmDestructiveAppAction(application, action)
    }

    /**
     * Android cannot stop a third-party app for an unprivileged launcher. Offer the real
     * App info route rather than a request that would silently do nothing.
     */
    private fun confirmDestructiveAppAction(
        application: DikcizLaunchableApp,
        action: DikcizAppActionType,
    ) {
        val messageResourceID = when (action) {
            DikcizAppActionType.Uninstall -> R.string.dikciz_app_action_confirm_uninstall
            else -> R.string.dikciz_app_action_confirm_force_stop
        }
        val dialog = panelDialogBuilder()
            .setTitle(getString(action.labelResourceID))
            .setMessage(
                getString(
                    messageResourceID,
                    application.label,
                    application.component.packageName,
                ),
            )
            .setNegativeButton(R.string.dikciz_dialog_cancel, null)
            .setPositiveButton(R.string.dikciz_app_action_confirm) { _, _ ->
                runAppActionFromUI(application, action)
            }
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.let { confirmButton ->
                registerAutomationView(SEMANTIC_APP_ACTION_CONFIRM, confirmButton)
            }
            publishAutomationUIRendered()
        }
        showActiveDialog(
            dialog,
            hiddenPackage = application.component.packageName,
        ) {
            clearAppActionAutomationViews()
            publishAutomationUIRendered()
        }
    }

    internal fun runAppActionFromUI(
        application: DikcizLaunchableApp,
        action: DikcizAppActionType,
    ) {
        val result = appActionRunner.run(action, application)
        if (action !in setOf(DikcizAppActionType.Launch, DikcizAppActionType.AppInfo) || !result.isSuccessful) {
            Toast.makeText(this, appActionOutcomeMessage(result, application), Toast.LENGTH_LONG).show()
        }
        if (action == DikcizAppActionType.Launch && result.isSuccessful) {
            closeAppDrawer()
        }
        if (action == DikcizAppActionType.AddShortcut && result.isSuccessful) {
            closeAppDrawer()
        }
        publishAutomationUIRendered()
    }

    private fun appActionOutcomeMessage(
        result: DikcizAppActionResult,
        application: DikcizLaunchableApp,
    ): String {
        val messageResourceID = when (result.outcome) {
            DikcizAppActionOutcome.LAUNCHED -> R.string.dikciz_app_action_outcome_launched
            DikcizAppActionOutcome.SHORTCUT_ADDED -> R.string.dikciz_app_action_outcome_shortcut_added
            DikcizAppActionOutcome.SHORTCUT_REJECTED -> R.string.dikciz_app_action_outcome_shortcut_rejected
            DikcizAppActionOutcome.APP_INFO_OPENED -> R.string.dikciz_app_action_outcome_app_info_opened
            DikcizAppActionOutcome.UNINSTALL_REQUESTED -> R.string.dikciz_app_action_outcome_uninstall_requested
            DikcizAppActionOutcome.UNINSTALL_NOT_PERMITTED ->
                R.string.dikciz_app_action_outcome_uninstall_not_permitted

            DikcizAppActionOutcome.FORCE_STOPPED -> R.string.dikciz_app_action_outcome_force_stopped
            DikcizAppActionOutcome.FORCE_STOP_FAILED -> R.string.dikciz_app_action_outcome_force_stop_failed
            DikcizAppActionOutcome.ROOT_UNAVAILABLE -> R.string.dikciz_app_action_force_stop_root_required
            DikcizAppActionOutcome.TARGET_UNAVAILABLE -> R.string.dikciz_app_action_outcome_target_unavailable
            else -> R.string.dikciz_app_action_outcome_android_rejected
        }
        if (messageResourceID == R.string.dikciz_app_action_force_stop_root_required) {
            return getString(messageResourceID)
        }
        return getString(messageResourceID, application.label)
    }

    private fun armWidgetMove(widget: HomeWidget, widgetView: View) {
        if (selectedPageOrWidgetIsLocked(widget.id)) {
            return
        }
        dismissWidgetEditActions()
        clearPendingWidgetMove()
        armedWidgetMoveID = widget.id
        widgetContainer.isGridGuideVisible = true
        (widgetView as? DikcizWidgetFrameLayout)?.resizeOverlay = createWidgetResizeOverlay(
            widget = widget,
            resizeHandles = emptySet(),
        )
        Toast.makeText(
            this,
            getString(R.string.dikciz_widget_move_armed, widget.title),
            Toast.LENGTH_LONG,
        ).show()
        dikcizLogger.info(EVENT_WIDGET_MOVE_ARMED, mapOf(FIELD_WIDGET_ID to widget.id))
        publishAutomationUIRendered()
    }

    /**
     * Once Move is armed the whole widget is the drag target, so a pointer that lands on it
     * starts the same move the narrow top edge starts. A touch anywhere else disarms.
     */
    private fun routeArmedWidgetMoveTouch(event: MotionEvent): Boolean {
        val widgetID = armedWidgetMoveID ?: return false
        if (event.actionMasked != MotionEvent.ACTION_DOWN) {
            return false
        }
        val widgetView = automationViews[widgetSemanticID(widgetID)]
        val widget = homeConfiguration?.selectedPage()?.widgets?.firstOrNull { it.id == widgetID }
        if (widgetView == null || widget == null || !isTouchInsideView(event, widgetView)) {
            clearArmedWidgetMove()
            return false
        }
        clearArmedWidgetMove()
        if (!startWidgetMove(widget, widgetView, event.rawX, event.rawY)) {
            return false
        }
        setWidgetTouchInterceptionBlocked(widgetView, true)
        return true
    }

    private fun clearArmedWidgetMove() {
        val widgetID = armedWidgetMoveID ?: return
        armedWidgetMoveID = null
        if (activeWidgetMove == null) {
            widgetContainer.isGridGuideVisible = false
        }
        (automationViews[widgetSemanticID(widgetID)] as? DikcizWidgetFrameLayout)?.resizeOverlay = null
    }

    internal fun launcherControlActionSemanticID(action: DikcizLauncherControlAction): String =
        "$SEMANTIC_LAUNCHER_CONTROL_PREFIX${action.semanticAction}"

    private fun appGroupMemberSemanticID(widgetID: String, component: String): String =
        "${appGroupSemanticID(widgetID)}$SEMANTIC_APP_GROUP_MEMBER_SEPARATOR$component"

    internal fun appActionSemanticID(action: DikcizAppActionType): String =
        "$SEMANTIC_APP_ACTION_PREFIX${action.semanticAction}"

    private fun drawerAppSemanticID(application: DikcizLaunchableApp): String =
        "$SEMANTIC_DRAWER_APP_PREFIX${application.component.flattenToString()}"

    private fun drawerAppActionsSemanticID(application: DikcizLaunchableApp): String =
        "$SEMANTIC_DRAWER_APP_ACTIONS_PREFIX${application.component.flattenToString()}"

    internal fun moveSemanticID(widgetID: String): String =
        "$SEMANTIC_WIDGET_PREFIX$widgetID$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_ACTION_MOVE"

    private fun pageWidgets(pageID: String): List<HomeWidget> {
        return homeConfiguration?.pages?.firstOrNull { it.id == pageID }?.widgets.orEmpty()
    }

    private fun pageIndicatorEdgeSemanticID(
        axis: PageNavigationAxis,
        side: PageInsertionSide,
    ): String {
        val indicatorSemanticID = when (axis) {
            PageNavigationAxis.Horizontal -> SEMANTIC_ID_HORIZONTAL_PAGE_INDICATOR
            PageNavigationAxis.Vertical -> SEMANTIC_ID_VERTICAL_PAGE_INDICATOR
        }
        return "$indicatorSemanticID$SEMANTIC_PAGE_INDICATOR_EDGE_PREFIX${side.semanticID}"
    }

    internal fun pageInsertionTargetForSemanticID(semanticID: String): PageInsertionTarget? {
        return PageNavigationAxis.entries.firstNotNullOfOrNull { axis ->
            PageInsertionSide.entries.firstOrNull { side ->
                semanticID == pageIndicatorEdgeSemanticID(axis, side)
            }?.let { side -> PageInsertionTarget(axis, side) }
        }
    }

    internal fun dockModeLabelResourceID(mode: DikcizDockMode): Int =
        when (mode) {
            DikcizDockMode.Static -> R.string.dikciz_dock_mode_static
            DikcizDockMode.Recents -> R.string.dikciz_dock_mode_recents
            DikcizDockMode.Frecency -> R.string.dikciz_dock_mode_frecency
            DikcizDockMode.Predictive -> R.string.dikciz_dock_mode_predictive
        }

    /**
     * Dock mode picker (0.72.0): the first on-phone surface for
     * `launcher.chrome.dockMode`, which was MCP-only. Shows and
     * edits the effective mode: when the active profile
     * overrides the dock mode, the checkmark is the profile's
     * mode, the override is labelled, and a choice writes
     * through to that profile (editing shadowed base chrome was
     * a visible no-op). The chrome shortcuts/toggles row is
     * untouched either way.
     */
    // The restart closes every control-plane connection, including one that just tapped Save.
    // The delay lets that tap's reply reach its client first.
    internal fun applyControlPortsChange(summary: TextView) {
        summary.text = controlPortsSummary(controlPorts.status())
        summary.contentDescription = summary.text
        Toast.makeText(this, R.string.dikciz_control_ports_saved, Toast.LENGTH_SHORT).show()
        scheduleControlConfigurationRefresh()
    }

    internal fun controlPortsSummary(status: DikcizControlPortsStatus): String {
        if (!status.valid) {
            return getString(R.string.dikciz_control_ports_status_invalid, status.websocketPort, status.mcpPort, status.listenAddress)
        }
        return getString(R.string.dikciz_control_ports_status, status.websocketPort, status.mcpPort, status.listenAddress)
    }

    internal fun remoteAccessAuthSummary(status: DikcizRemoteAccessAuthStatus): String {
        return when {
            !status.valid -> getString(R.string.dikciz_remote_auth_status_invalid)
            !status.configured -> getString(R.string.dikciz_remote_auth_status_unconfigured)
            status.enabled -> getString(R.string.dikciz_remote_auth_status_enabled)
            else -> getString(R.string.dikciz_remote_auth_status_disabled)
        }
    }

    internal fun remoteAccessAuthPasswordsMatch(first: CharArray, second: CharArray): Boolean {
        val firstBytes = String(first).toByteArray(StandardCharsets.UTF_8)
        val secondBytes = String(second).toByteArray(StandardCharsets.UTF_8)
        return try {
            MessageDigest.isEqual(firstBytes, secondBytes)
        } finally {
            firstBytes.fill(REMOTE_AUTH_PASSWORD_CLEAR_BYTE)
            secondBytes.fill(REMOTE_AUTH_PASSWORD_CLEAR_BYTE)
        }
    }

    internal fun requestFullDeviceAccess(requirement: DikcizDeviceAccessRequirement) {
        activeDialog?.dismiss()
        dikcizLogger.info(
            EVENT_DEVICE_ACCESS_REQUEST_STARTED,
            mapOf(FIELD_DEVICE_ACCESS_REQUIREMENT to requirement.persistedValue),
        )
        if (requirement == DikcizDeviceAccessRequirement.SharedStorage && Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), FULL_DEVICE_ACCESS_PERMISSION_REQUEST_CODE)
            return
        }
        when (requirement.kind) {
            DikcizDeviceAccessKind.RuntimePermission -> {
                requestPermissions(
                    DikcizDeviceAccess.runtimePermissions(requirement),
                    FULL_DEVICE_ACCESS_PERMISSION_REQUEST_CODE,
                )
            }

            DikcizDeviceAccessKind.SystemSettings -> {
                val settingsIntent = DikcizDeviceAccess.settingsIntent(this, requirement)
                if (settingsIntent == null) {
                    showFullDeviceAccessRequestUnavailable(requirement)
                    return
                }
                try {
                    startTrackedActivity(settingsIntent)
                } catch (exception: ActivityNotFoundException) {
                    showFullDeviceAccessRequestUnavailable(requirement, exception)
                }
            }

            DikcizDeviceAccessKind.OnDemand -> showFullDeviceAccessRequestUnavailable(requirement)
        }
    }

    /** Human summary of the redacted bundle for the diagnostics page. */
    internal fun diagnosticsSummaryText(bundle: JSONObject): String {
        val tsnet = bundle.optJSONObject("tsnet") ?: JSONObject()
        val listener = bundle.optJSONObject("listener") ?: JSONObject()
        val logs = bundle.optJSONObject("logs")
        val crash = bundle.optJSONObject("crash")
        fun boolText(value: Boolean) = if (value) "yes" else "no"
        return buildString {
            appendLine("Tsnet")
            appendLine("  enabled: ${boolText(tsnet.optBoolean("enabled"))}" +
                "  enrolled: ${boolText(tsnet.optBoolean("enrolled"))}" +
                "  running: ${boolText(tsnet.optBoolean("running"))}")
            appendLine("  healthy (running + cert): " +
                boolText(tsnet.optBoolean("healthy")))
            appendLine("  runtime state: " +
                tsnet.optString("runtimeState").ifBlank { "-" } +
                "  start failures: " +
                "${tsnet.optInt("consecutiveStartFailures")}" +
                "  retry blocked: " +
                boolText(tsnet.optBoolean("retryBlocked")) +
                "  next retry (elapsed ms): " +
                (if (tsnet.isNull("nextRetryAtElapsedMs")) {
                    "-"
                } else {
                    "${tsnet.optLong("nextRetryAtElapsedMs")}"
                }))
            appendLine("  hostname: ${tsnet.optString("hostname")}")
            appendLine("  fqdn: ${tsnet.optString("fqdn").ifBlank { "-" }}")
            appendLine("  cert domains: " +
                (tsnet.optJSONArray("certDomains")?.join(", ") ?: "-"))
            appendLine("  cert ready: ${boolText(tsnet.optBoolean("certReady"))}" +
                "  prewarm: ${tsnet.optString("prewarmState").ifBlank { "-" }}" +
                "  attempts: ${tsnet.optLong("certAttempts")}")
            tsnet.optString("certError").takeIf { it.isNotBlank() }?.let {
                appendLine("  cert error: $it")
            }
            tsnet.optString("lastError").takeIf { it.isNotBlank() }?.let {
                appendLine("  last error: $it")
            }
            if (!tsnet.isNull("lastStartError")) {
                appendLine("  last start error: " +
                    tsnet.optString("lastStartError"))
            }
            appendLine("  handshake errors: " +
                "${tsnet.optLong("handshakeErrors")}")
            tsnet.optString("lastHandshakeError")
                .takeIf { it.isNotBlank() }?.let {
                    appendLine("  last handshake error: $it")
                }
            appendLine("  proxied connections: " +
                "${tsnet.optLong("proxiedConns")}" +
                "  backend errors: ${tsnet.optLong("backendErrors")}")
            tsnet.optString("lastBackendError")
                .takeIf { it.isNotBlank() }?.let {
                    appendLine("  last backend error: $it")
                }
            appendLine()
            appendLine("Listeners")
            appendLine("  configured: ${listener.optString("configuredAddress")}" +
                "  applied: ${listener.optString("appliedAddress").ifBlank { "-" }}")
            appendLine("  bind refused non-loopback: " +
                boolText(listener.optBoolean("bindRefusedNonLoopback")))
            for (plane in listOf("websocket", "mcp", "http")) {
                val document = listener.optJSONObject(plane) ?: continue
                appendLine("  $plane: configured " +
                    "${document.optInt("configuredPort")}, applied " +
                    "${document.opt("appliedPort")}, listening " +
                    boolText(document.optBoolean("listening")))
            }
            appendLine("  healthy: ${boolText(listener.optBoolean("healthy"))}")
            appendLine("  tsnet split-brain: " +
                boolText(listener.optBoolean("tsnetSplitBrain")))
            val watchdog = listener.optJSONObject("watchdog")
            if (watchdog != null) {
                appendLine("  watchdog restarts: ${watchdog.optInt("restarts")}" +
                    "  degraded: ${boolText(watchdog.optBoolean("degraded"))}")
                watchdog.optString("lastError")
                    .takeIf { it.isNotBlank() }?.let {
                        appendLine("  watchdog error: $it")
                    }
            }
            appendLine()
            appendLine("Recent logs: " +
                "${logs?.optJSONArray("records")?.length() ?: 0} records" +
                if (logs?.optBoolean("truncated") == true) {
                    " (truncated)"
                } else {
                    ""
                })
            logs?.optJSONArray("records")?.let { records ->
                for (index in 0 until minOf(records.length(), 10)) {
                    val record = records.optJSONObject(index) ?: continue
                    appendLine("  ${record.optString("timestamp")} " +
                        "${record.optString("level")} " +
                        record.optString("event"))
                }
            }
            appendLine()
            appendLine("Crashes: " + when {
                crash == null -> "omitted"
                crash.has("name") -> "newest ${crash.optString("name")}"
                else -> "${crash.optJSONArray("crashes")?.length() ?: 0} stored"
            })
            val tsnetLogs = tsnet.optJSONArray("logs")
            if (tsnetLogs != null && tsnetLogs.length() > 0) {
                appendLine()
                appendLine("Tsnet log (redacted, newest last):")
                for (index in 0 until tsnetLogs.length()) {
                    appendLine("  " + tsnetLogs.optString(index))
                }
            }
        }.trimEnd()
    }

    internal fun themeSelectionDescription(configuration: HomeConfiguration): String {
        val catalog = try {
            dikcizThemeStore.loadCatalog()
        } catch (ignored: HomeConfigException) {
            return getString(R.string.dikciz_theme_status_unavailable)
        }
        return themeSelectionDescription(configuration, catalog)
    }

    internal fun themeSelectionDescription(
        configuration: HomeConfiguration,
        catalog: DikcizThemeCatalog,
    ): String {
        val state = configuration.themeState(catalog)
        if (state == DikcizThemeState.None) {
            return getString(R.string.dikciz_theme_status_none)
        }
        val themeName = catalog.themes
            .firstOrNull { theme -> theme.id == configuration.selectedThemeID }
            ?.title
            ?: configuration.selectedThemeID.orEmpty()
        return getString(
            R.string.dikciz_theme_status_named,
            themeName,
            getString(state.labelResourceID),
        )
    }

    private val DikcizThemeState.labelResourceID: Int
        get() = when (this) {
            DikcizThemeState.None -> R.string.dikciz_theme_state_none
            DikcizThemeState.Clean -> R.string.dikciz_theme_state_clean
            DikcizThemeState.Missing -> R.string.dikciz_theme_state_missing
            DikcizThemeState.Modified -> R.string.dikciz_theme_state_modified
        }

    internal fun applyNativeGrid(grid: DikcizNativeGrid): Boolean {
        val configuration = homeConfiguration ?: return false
        if (grid == configuration.nativeGrid) {
            return true
        }
        val resized = reflowNativeGrid(configuration, grid)
        if (!updateConfiguration { resized }) {
            return false
        }
        dikcizLogger.info(
            EVENT_PAGE_GRID_SAVED,
            mapOf(
                FIELD_COLUMN_SPAN to grid.columns,
                FIELD_ROW_SPAN to grid.rows,
                FIELD_EVICTED_COUNT to evictedGridWidgets(configuration, resized).length(),
            ),
        )
        val evictedCount = evictedGridWidgets(configuration, resized).length()
        val message = if (evictedCount > 0) {
            getString(R.string.dikciz_settings_grid_saved_evicted, evictedCount)
        } else {
            getString(R.string.dikciz_settings_grid_saved)
        }
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        return true
    }

    internal fun reflowNativeGrid(
        configuration: HomeConfiguration,
        grid: DikcizNativeGrid,
    ): HomeConfiguration {
        val pages = configuration.pages.map { page ->
            val cells = DikcizGridLayoutEngine.reflow(
                previous = configuration.nativeGrid,
                grid = grid,
                items = page.widgets.map { widget ->
                    DikcizGridItem(
                        id = widget.id,
                        cell = widget.cell,
                        resizeWithGrid = widget !is AppHomeWidget && widget !is AppGroupHomeWidget,
                    )
                },
            ).associate { it.id to it.cell }
            page.copy(widgets = page.widgets.mapNotNull { widget ->
                cells[widget.id]?.let { widget.withCell(it) }
            })
        }
        return configuration.copy(nativeGrid = grid, pages = pages)
    }

    internal fun evictedGridWidgets(
        previous: HomeConfiguration,
        resized: HomeConfiguration,
    ): JSONArray {
        val retainedIDs = resized.pages.flatMap { it.widgets }.map { it.id }.toSet()
        return JSONArray().apply {
            previous.pages.forEach { page ->
                page.widgets.filter { it.id !in retainedIDs }.forEach { widget ->
                    put(JSONObject().put(KEY_PAGE_ID, page.id).put(KEY_ID, widget.id))
                }
            }
        }
    }

    internal fun resetDikcizHome() {
        try {
            resetToBundledConfiguration(
                DikcizUndoContext.fromActor(
                    DikcizActor.ownerUi("settings"),
                    "reset",
                    // The reset confirmation (with quarantined
                    // count) is the explicit discard signal.
                    discardQuarantined = true,
                ),
            )
        } catch (exception: DikcizUndoException) {
            Toast.makeText(
                this,
                DikcizUserErrors.message(exception, "Reset failed"),
                Toast.LENGTH_LONG,
            ).show()
        } catch (exception: HomeConfigException) {
            Toast.makeText(
                this,
                DikcizUserErrors.message(exception, "Reset failed"),
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    internal fun resetToBundledConfiguration(undo: DikcizUndoContext): HomeConfiguration {
        val previousConfiguration = try {
            homeConfigStore.loadOrCreate()
        } catch (exception: HomeConfigException) {
            dikcizLogger.warn(
                EVENT_CONFIGURATION_RESET_SOURCE_UNAVAILABLE,
                mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
            )
            null
        }
        dikcizLogger.info(EVENT_CONFIGURATION_RESET_STARTED)
        val resetConfiguration = try {
            homeConfigStore.resetToBundledConfiguration(previousConfiguration, undo)
        } catch (exception: HomeConfigException) {
            dikcizLogger.error(
                EVENT_CONFIGURATION_RESET_FAILED,
                mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
            )
            throw exception
        }
        previousConfiguration?.let { previous ->
            cleanupRemovedProviderWidgets(previous, resetConfiguration)
        }
        if (isSafeMode) {
            // The reset takes effect on the next normal restart;
            // the pre-reset seed must not render there.
            DikcizHomeProcessCache.process.invalidateConfiguration()
        }
        homeConfiguration = if (isSafeMode) safeModeConfiguration(resetConfiguration) else resetConfiguration
        dikcizLogger.configure(resetConfiguration.logging)
        dikcizLogger.info(EVENT_CONFIGURATION_RESET_COMPLETED)
        // The file observer sees the reset as unchanged, so the reset starts or stops
        // the automation service itself, as a configuration replace does.
        syncAutomationService(resetConfiguration)
        renderConfiguration()
        return resetConfiguration
    }

    internal fun restartInMode(shouldUseSafeMode: Boolean) {
        if (!shouldUseSafeMode) {
            autoSafeMode = false
        }
        dikcizLogger.info(
            EVENT_SAFE_MODE_LAUNCH_REQUESTED,
            mapOf(FIELD_SAFE_MODE to shouldUseSafeMode),
        )
        startTrackedActivity(
            Intent(this, DikcizHomeActivity::class.java)
                .putExtra(EXTRA_SAFE_MODE, shouldUseSafeMode)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }

    /**
     * Unified widget options controls (0.75.0), shared by the
     * html/suggestions/appGroup/app edit dialogs: Columns
     * (Auto/2-8), Icon size (Auto/Small/Medium/Large, plus the
     * current custom dp when MCP set one), Show labels.
     * App tiles pass includeColumns=false (one tile, no grid).
     */
    internal class WidgetOptionsControls(
        val view: LinearLayout,
        val columnsInput: Spinner?,
        val iconSizeInput: Spinner,
        val showLabelsInput: CheckBox,
        private val columnValues: List<Int?>,
        private val iconValues: List<Int?>,
    ) {
        fun columns(): Int? =
            columnsInput?.let { columnValues[it.selectedItemPosition] }

        fun iconSizeDp(): Int? = iconValues[iconSizeInput.selectedItemPosition]

        fun showLabels(): Boolean = showLabelsInput.isChecked

        fun optionsPatch(): DikcizWidgetOptionsPatch =
            DikcizWidgetOptionsPatch(
                hasColumns = columnsInput != null,
                columns = columns(),
                hasIconSizeDp = true,
                iconSizeDp = iconSizeDp(),
                hasShowLabels = true,
                // Checked is the default: clear the key
                // instead of materializing showLabels:true.
                showLabels = if (showLabels()) null else false,
            )
    }

    internal fun createWidgetOptionsControls(
        current: DikcizWidgetOptions,
        includeColumns: Boolean,
    ): WidgetOptionsControls {
        val columnValues: List<Int?> = listOf(null) +
            (DikcizWidgetOptionsCodec.MINIMUM_COLUMNS..
                DikcizWidgetOptionsCodec.MAXIMUM_COLUMNS).toList()
        val columnsInput = if (includeColumns) {
            Spinner(this).apply {
                contentDescription =
                    getString(R.string.dikciz_dialog_widget_columns)
                minimumHeight = densityPixels(PANEL_MINIMUM_TOUCH_DP)
                adapter = ArrayAdapter(
                    this@DikcizHomeActivity,
                    android.R.layout.simple_spinner_dropdown_item,
                    columnValues.map { value ->
                        value?.toString() ?: getString(
                            R.string.dikciz_dialog_widget_option_auto,
                        )
                    },
                )
                setSelection(columnValues.indexOf(current.columns))
            }
        } else {
            null
        }
        val iconPresets: List<Pair<Int?, Int>> = listOf(
            null to R.string.dikciz_dialog_widget_option_auto,
            32 to R.string.dikciz_dialog_widget_icon_small,
            48 to R.string.dikciz_dialog_widget_icon_medium,
            64 to R.string.dikciz_dialog_widget_icon_large,
        )
        val iconValues = iconPresets.map { it.first }.toMutableList()
        val iconLabels = iconPresets.map { getString(it.second) }
            .toMutableList()
        if (current.iconSizeDp != null &&
            current.iconSizeDp !in iconValues
        ) {
            iconValues += current.iconSizeDp
            iconLabels += getString(
                R.string.dikciz_dialog_widget_icon_custom,
                current.iconSizeDp,
            )
        }
        val iconSizeInput = Spinner(this).apply {
            contentDescription =
                getString(R.string.dikciz_dialog_widget_icon_size)
            minimumHeight = densityPixels(PANEL_MINIMUM_TOUCH_DP)
            adapter = ArrayAdapter(
                this@DikcizHomeActivity,
                android.R.layout.simple_spinner_dropdown_item,
                iconLabels,
            )
            setSelection(iconValues.indexOf(current.iconSizeDp))
        }
        val showLabelsInput = CheckBox(this).apply {
            text = getString(R.string.dikciz_dialog_widget_show_labels)
            contentDescription = text
            isChecked = current.showLabels ?: true
        }
        val view = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            if (columnsInput != null) {
                addView(
                    createSettingsSectionHeading(
                        getString(R.string.dikciz_dialog_widget_columns),
                    ),
                )
                addView(columnsInput)
            }
            addView(
                createSettingsSectionHeading(
                    getString(R.string.dikciz_dialog_widget_icon_size),
                ),
            )
            addView(iconSizeInput)
            addView(showLabelsInput)
        }
        return WidgetOptionsControls(
            view, columnsInput, iconSizeInput, showLabelsInput,
            columnValues, iconValues,
        )
    }

    internal fun registerWidgetOptionsControls(
        widgetID: String,
        controls: WidgetOptionsControls,
    ) {
        controls.columnsInput?.let { input ->
            registerWidgetEditorAutomationView(
                widgetEditorSemanticID(widgetID, SEMANTIC_EDITOR_COLUMNS),
                input,
            )
        }
        registerWidgetEditorAutomationView(
            widgetEditorSemanticID(widgetID, SEMANTIC_EDITOR_ICON_SIZE),
            controls.iconSizeInput,
        )
        registerWidgetEditorAutomationView(
            widgetEditorSemanticID(widgetID, SEMANTIC_EDITOR_SHOW_LABELS),
            controls.showLabelsInput,
        )
    }

    internal fun providerInfoFor(widget: ProviderHomeWidget): AppWidgetProviderInfo? {
        return appWidgetManager.getAppWidgetInfo(widget.appWidgetID)?.takeIf { providerInfo ->
            providerInfo.provider.flattenToString() == widget.provider
        }
    }

    internal fun requestProviderReconfiguration(
        widget: ProviderHomeWidget,
        providerInfo: AppWidgetProviderInfo?,
    ) {
        if (providerInfo?.configure == null) {
            dikcizLogger.warn(
                EVENT_PROVIDER_WIDGET_RECONFIGURATION_REJECTED,
                mapOf(
                    FIELD_REASON to REASON_PROVIDER_CONFIGURATION_UNAVAILABLE,
                    FIELD_WIDGET_ID to widget.id,
                ),
            )
            Toast.makeText(this, R.string.dikciz_unavailable_widget, Toast.LENGTH_SHORT).show()
            return
        }
        pendingProviderReconfiguration = widget
        try {
            appWidgetHost.startAppWidgetConfigureActivityForResult(
                this,
                widget.appWidgetID,
                NO_APP_WIDGET_INTENT_FLAGS,
                APP_WIDGET_RECONFIGURATION_REQUEST_CODE,
                null,
            )
            dikcizLogger.info(
                EVENT_PROVIDER_WIDGET_RECONFIGURATION_REQUESTED,
                mapOf(FIELD_WIDGET_ID to widget.id),
            )
        } catch (exception: ActivityNotFoundException) {
            providerReconfigurationFailed(widget, exception)
        } catch (exception: SecurityException) {
            providerReconfigurationFailed(widget, exception)
        }
    }

    private fun handleAppWidgetReconfigurationResult(resultCode: Int) {
        val widget = pendingProviderReconfiguration ?: return
        pendingProviderReconfiguration = null
        if (resultCode != Activity.RESULT_OK) {
            dikcizLogger.warn(
                EVENT_PROVIDER_WIDGET_RECONFIGURATION_REJECTED,
                mapOf(FIELD_WIDGET_ID to widget.id),
            )
            return
        }
        renderConfiguration()
        dikcizLogger.info(
            EVENT_PROVIDER_WIDGET_RECONFIGURATION_COMPLETED,
            mapOf(FIELD_WIDGET_ID to widget.id),
        )
    }

    internal fun providerReconfigurationFailed(
        widget: ProviderHomeWidget,
        exception: Exception,
    ) {
        pendingProviderReconfiguration = null
        dikcizLogger.error(
            EVENT_PROVIDER_WIDGET_RECONFIGURATION_FAILED,
            mapOf(
                FIELD_ERROR_CLASS to exception::class.java.simpleName,
                FIELD_ERROR_SUMMARY to exception.message.orEmpty(),
                FIELD_WIDGET_ID to widget.id,
            ),
        )
        Toast.makeText(this, R.string.dikciz_unavailable_widget, Toast.LENGTH_SHORT).show()
    }

    internal fun dialogTitleText(dialog: AlertDialog): String? =
        dialog.window?.decorView
            ?.findViewById<TextView>(android.R.id.title)
            ?.text?.toString()?.takeIf { it.isNotBlank() }

    internal fun isDescendantOf(view: View, ancestor: View): Boolean {
        var current: View? = view
        while (current != null) {
            if (current === ancestor) return true
            current = current.parent as? View
        }
        return false
    }

    internal fun findFirstScrollView(view: View): ScrollView? {
        if (view is ScrollView) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                findFirstScrollView(view.getChildAt(index))?.let { return it }
            }
        }
        return null
    }

    internal fun addWidgetPickerCategory(
        container: LinearLayout,
        pickerID: String,
        category: WidgetPickerCategory,
        entries: List<WidgetPickerEntry>,
        shouldExpand: Boolean,
        entryDescriptionResource: Int = R.string.dikciz_widget_picker_entry_description,
        onEntrySelected: (WidgetPickerEntry) -> Unit,
    ) {
        val entriesContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (shouldExpand) View.VISIBLE else View.GONE
        }
        addWidgetPickerCategoryHeader(container, pickerID, category, entriesContainer)
        entries.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label }).forEach { entry ->
            entriesContainer.addView(
                createWidgetPickerEntryButton(
                    pickerID,
                    entry,
                    onEntrySelected,
                    entryDescriptionResource,
                ),
            )
        }
        container.addView(entriesContainer)
    }

    internal fun addWidgetPickerApplicationCategory(
        container: LinearLayout,
        pickerID: String,
        category: WidgetPickerCategory,
        applications: List<WidgetPickerApplication>,
        shouldExpand: Boolean,
        onEntrySelected: (WidgetPickerEntry) -> Unit,
    ) {
        val applicationsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (shouldExpand) View.VISIBLE else View.GONE
        }
        addWidgetPickerCategoryHeader(container, pickerID, category, applicationsContainer)
        applications.forEach { application ->
            applicationsContainer.addView(
                createWidgetPickerApplicationRow(
                    pickerID,
                    application,
                    shouldExpand,
                    onEntrySelected,
                ),
            )
        }
        container.addView(applicationsContainer)
    }

    private fun addWidgetPickerCategoryHeader(
        container: LinearLayout,
        pickerID: String,
        category: WidgetPickerCategory,
        entriesContainer: LinearLayout,
    ) {
        container.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            orientation = LinearLayout.HORIZONTAL
            setPadding(NO_PADDING, standardPadding(), NO_PADDING, NO_PADDING)
            addView(ImageView(this@DikcizHomeActivity).apply {
                contentDescription = category.label
                setImageDrawable(category.icon)
                layoutParams = LinearLayout.LayoutParams(
                    densityPixels(WIDGET_PICKER_ICON_SIZE_DP),
                    densityPixels(WIDGET_PICKER_ICON_SIZE_DP),
                )
            })
            val categoryButton = Button(this@DikcizHomeActivity).apply {
                DikcizUiStyle.button(this)
                text = category.label
                isAllCaps = false
                setOnClickListener {
                    entriesContainer.visibility = if (entriesContainer.visibility == View.VISIBLE) {
                        View.GONE
                    } else {
                        View.VISIBLE
                    }
                }
            }
            addView(categoryButton, LinearLayout.LayoutParams(
                NO_LAYOUT_SIZE, ViewGroup.LayoutParams.WRAP_CONTENT, FULL_LAYOUT_WEIGHT,
            ))
            registerWidgetPickerAutomationView(
                pickerCategorySemanticID(pickerID, category.automationID),
                categoryButton,
            )
        })
    }

    private fun createWidgetPickerApplicationRow(
        pickerID: String,
        application: WidgetPickerApplication,
        shouldExpand: Boolean,
        onEntrySelected: (WidgetPickerEntry) -> Unit,
    ): LinearLayout {
        val entriesContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (shouldExpand) View.VISIBLE else View.GONE
        }
        application.providers.forEach { provider ->
            entriesContainer.addView(
                createProviderWidgetPickerEntryRow(pickerID, application, provider, onEntrySelected),
            )
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(LinearLayout(this@DikcizHomeActivity).apply {
                gravity = Gravity.CENTER_VERTICAL
                orientation = LinearLayout.HORIZONTAL
                setPadding(
                    densityPixels(WIDGET_PICKER_CHILD_INDENT_DP),
                    standardPadding(),
                    NO_PADDING,
                    NO_PADDING,
                )
                addView(ImageView(this@DikcizHomeActivity).apply {
                    contentDescription = application.label
                    setImageDrawable(application.icon)
                    layoutParams = LinearLayout.LayoutParams(
                        densityPixels(WIDGET_PICKER_ICON_SIZE_DP),
                        densityPixels(WIDGET_PICKER_ICON_SIZE_DP),
                    )
                })
                val applicationButton = Button(this@DikcizHomeActivity).apply {
                    DikcizUiStyle.button(this)
                    text = application.label
                    contentDescription = getString(
                        R.string.dikciz_widget_picker_application_description,
                        application.label,
                    )
                    isAllCaps = false
                    setOnClickListener {
                        entriesContainer.visibility = if (entriesContainer.visibility == View.VISIBLE) {
                            View.GONE
                        } else {
                            View.VISIBLE
                        }
                    }
                }
                addView(applicationButton, LinearLayout.LayoutParams(
                    NO_LAYOUT_SIZE, ViewGroup.LayoutParams.WRAP_CONTENT, FULL_LAYOUT_WEIGHT,
                ))
                registerWidgetPickerAutomationView(
                    pickerApplicationSemanticID(pickerID, application.packageName),
                    applicationButton,
                )
            })
            addView(entriesContainer)
        }
    }

    private fun createWidgetPickerEntryButton(
        pickerID: String,
        entry: WidgetPickerEntry,
        onEntrySelected: (WidgetPickerEntry) -> Unit,
        entryDescriptionResource: Int = R.string.dikciz_widget_picker_entry_description,
    ): Button {
        return Button(this).apply {
            DikcizUiStyle.button(this)
            text = if (entry.description.isBlank()) {
                entry.label
            } else {
                getString(R.string.dikciz_html_widget_package_label, entry.label, entry.description)
            }
            val actionDescription = getString(entryDescriptionResource, entry.label)
            contentDescription = if (entry.description.isBlank()) {
                actionDescription
            } else {
                getString(R.string.dikciz_html_widget_package_label, actionDescription, entry.description)
            }
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            isAllCaps = false
            setPadding(
                densityPixels(WIDGET_PICKER_CHILD_INDENT_DP),
                paddingTop,
                paddingRight,
                paddingBottom,
            )
            setOnClickListener { onEntrySelected(entry) }
        }.also { button ->
            registerWidgetPickerAutomationView(pickerEntrySemanticID(pickerID, entry), button)
        }
    }

    private fun createProviderWidgetPickerEntryRow(
        pickerID: String,
        application: WidgetPickerApplication,
        provider: ProviderWidgetPickerEntry,
        onEntrySelected: (WidgetPickerEntry) -> Unit,
    ): LinearLayout {
        return LinearLayout(this).apply {
            contentDescription = getString(
                R.string.dikciz_widget_picker_provider_entry_description,
                provider.label,
                application.label,
            )
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            orientation = LinearLayout.HORIZONTAL
            setPadding(
                densityPixels(WIDGET_PICKER_CHILD_INDENT_DP),
                standardPadding(),
                NO_PADDING,
                standardPadding(),
            )
            addView(ImageView(this@DikcizHomeActivity).apply {
                contentDescription = getString(
                    R.string.dikciz_widget_picker_provider_preview_description,
                    provider.label,
                )
                adjustViewBounds = true
                scaleType = ImageView.ScaleType.FIT_CENTER
                setImageDrawable(provider.preview ?: application.icon)
                layoutParams = LinearLayout.LayoutParams(
                    densityPixels(WIDGET_PICKER_PREVIEW_WIDTH_DP),
                    densityPixels(WIDGET_PICKER_PREVIEW_HEIGHT_DP),
                )
            })
            addView(TextView(this@DikcizHomeActivity).apply {
                text = provider.label
                layoutParams = LinearLayout.LayoutParams(
                    NO_LAYOUT_SIZE,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    FULL_LAYOUT_WEIGHT,
                )
            })
            setOnClickListener { onEntrySelected(provider) }
        }.also { row ->
            registerWidgetPickerAutomationView(pickerEntrySemanticID(pickerID, provider), row)
        }
    }

    internal fun loadHtmlWidgetPickerPackages(): List<DikcizHtmlWidgetPackage> {
        return try {
            homeConfigStore.htmlWidgetPackages()
        } catch (exception: HomeConfigException) {
            dikcizLogger.warn(
                EVENT_HTML_WIDGET_LIBRARY_REJECTED,
                mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
            )
            Toast.makeText(this, R.string.dikciz_html_widget_library_unavailable, Toast.LENGTH_LONG).show()
            emptyList()
        }
    }

    internal fun addEmptyHtmlWidget(target: WidgetInsertionTarget) {
        val title = getString(R.string.dikciz_html_widget_default_title)
        val widgetID = newWidgetIDOrShowError(title) ?: return
        val widget = HtmlHomeWidget(
            id = widgetID,
            title = title,
            html = getString(R.string.dikciz_html_widget_blank_document),
            enabled = true,
            cell = requestedCell(DikcizWidgetSpans.HTML),
        )
        if (insertWidget(target, widget)) {
            dikcizLogger.info(EVENT_HTML_WIDGET_CREATED, mapOf(FIELD_WIDGET_ID to widget.id))
        }
    }

    internal fun htmlWidgetPreviewDocument(packageValue: DikcizHtmlWidgetPackage): String {
        return """
            <!doctype html>
            <html>
              <head>
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <style>${packageValue.css}</style>
              </head>
              <body>
                ${packageValue.html}
                <script>${packageValue.javascript}</script>
              </body>
            </html>
        """.trimIndent()
    }

    internal fun addHtmlWidget(
        target: WidgetInsertionTarget,
        packageValue: DikcizHtmlWidgetPackage,
    ): Boolean {
        val widgetID = newWidgetIDOrShowError(packageValue.id) ?: return false
        val widget = HtmlHomeWidget(
            id = widgetID,
            title = packageValue.title,
            html = packageValue.html,
            css = packageValue.css,
            javascript = packageValue.javascript,
            heightMode = packageValue.defaultHeightMode,
            enabled = true,
            cell = requestedCell(packageValue.defaultSpan),
        )
        if (!insertWidget(target, widget)) {
            return false
        }
        dikcizLogger.info(
            EVENT_HTML_WIDGET_CREATED,
            mapOf(
                FIELD_WIDGET_ID to widget.id,
                FIELD_WIDGET_PACKAGE_ID to packageValue.id,
            ),
        )
        return true
    }

    internal fun editorFilePicker(fields: List<EditText>, descriptionID: Int): Spinner {
        fields.drop(1).forEach { it.visibility = View.GONE }
        return Spinner(this).apply {
            contentDescription = getString(descriptionID)
            minimumHeight = densityPixels(PANEL_MINIMUM_TOUCH_DP)
            adapter = ArrayAdapter(
                this@DikcizHomeActivity,
                android.R.layout.simple_spinner_dropdown_item,
                fields.map { it.contentDescription },
            )
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    fields.forEachIndexed { index, field ->
                        field.visibility = if (position == index) View.VISIBLE else View.GONE
                    }
                    publishAutomationUIRendered()
                }

                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
        }
    }

    internal fun revealEditorFile(picker: Spinner, fields: List<EditText>, target: EditText) {
        picker.setSelection(fields.indexOf(target))
        fields.forEach { it.visibility = if (it === target) View.VISIBLE else View.GONE }
        target.requestFocus()
    }

    internal fun saveHtmlWidgetToLibrary(widget: HtmlHomeWidget, packageID: String) {
        try {
            homeConfigStore.saveHtmlWidgetPackage(widget, packageID)
        } catch (exception: HomeConfigException) {
            dikcizLogger.warn(
                EVENT_HTML_WIDGET_LIBRARY_SAVE_REJECTED,
                mapOf(
                    FIELD_ERROR_CLASS to exception::class.java.simpleName,
                    FIELD_WIDGET_ID to widget.id,
                    FIELD_WIDGET_PACKAGE_ID to packageID,
                ),
            )
            Toast.makeText(this, R.string.dikciz_html_widget_export_failed, Toast.LENGTH_LONG).show()
            return
        }
        dikcizLogger.info(
            EVENT_HTML_WIDGET_LIBRARY_SAVED,
            mapOf(FIELD_WIDGET_ID to widget.id, FIELD_WIDGET_PACKAGE_ID to packageID),
        )
        Toast.makeText(this, R.string.dikciz_html_widget_exported, Toast.LENGTH_SHORT).show()
    }

    internal fun addSuggestionsWidget(target: WidgetInsertionTarget) {
        val title = getString(R.string.dikciz_suggestions_title)
        val widgetID = newWidgetIDOrShowError(title) ?: return
        val widget = SuggestionsHomeWidget(
            id = widgetID,
            title = title,
            enabled = true,
            cell = requestedCell(DikcizWidgetSpans.SUGGESTIONS),
        )
        if (insertWidget(target, widget)) {
            refreshDock(userInitiated = true)
        }
    }

    internal fun addCategoriesWidget(target: WidgetInsertionTarget) {
        val title = getString(R.string.dikciz_categories_title)
        val widgetID = newWidgetIDOrShowError(title) ?: return
        val widget = CategoriesHomeWidget(
            id = widgetID,
            title = title,
            enabled = true,
            cell = fullPageCell(),
        )
        if (insertWidget(target, widget)) {
            refreshDock(userInitiated = true)
        }
    }

    internal fun styleHtmlWidgetEditorInput(input: EditText, isSourceCode: Boolean) {
        input.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = densityPixels(HTML_WIDGET_EDITOR_CORNER_RADIUS_DP).toFloat()
            setColor(Color.TRANSPARENT)
            setStroke(
                densityPixels(HTML_WIDGET_EDITOR_BORDER_WIDTH_DP),
                getColor(R.color.dikciz_control_border),
            )
        }
        val horizontalPadding = densityPixels(HTML_WIDGET_EDITOR_HORIZONTAL_PADDING_DP)
        val verticalPadding = densityPixels(HTML_WIDGET_EDITOR_VERTICAL_PADDING_DP)
        input.setPadding(horizontalPadding, verticalPadding, horizontalPadding, verticalPadding)
        if (!isSourceCode) {
            return
        }
        input.gravity = Gravity.TOP or Gravity.START
        input.inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        input.setTypeface(Typeface.MONOSPACE)
    }

    internal fun beginProviderWidgetAddition(
        target: WidgetInsertionTarget,
        providerInfo: AppWidgetProviderInfo,
    ) {
        val title = widgetPickerCatalogue.providerWidgetTitle(providerInfo)
        val widgetID = newWidgetIDOrShowError(title) ?: return
        val appWidgetID = appWidgetHost.allocateAppWidgetId()
        val widget = ProviderHomeWidget(
            id = widgetID,
            title = title,
            provider = providerInfo.provider.flattenToString(),
            appWidgetID = appWidgetID,
            enabled = true,
            cell = requestedCell(DikcizWidgetSpans.PROVIDER),
        )
        pendingProviderWidget = PendingProviderWidget(target, providerInfo, widget)
        if (appWidgetManager.bindAppWidgetIdIfAllowed(appWidgetID, providerInfo.provider)) {
            continueProviderWidgetAddition()
            return
        }
        val bindIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetID)
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, providerInfo.provider)
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, providerInfo.profile)
        }
        try {
            startActivityForResult(bindIntent, APP_WIDGET_BIND_REQUEST_CODE)
            dikcizLogger.info(EVENT_WIDGET_BIND_APPROVAL_REQUESTED)
        } catch (exception: ActivityNotFoundException) {
            discardPendingProviderWidget(EVENT_WIDGET_BIND_FAILED, exception)
        } catch (exception: SecurityException) {
            discardPendingProviderWidget(EVENT_WIDGET_BIND_FAILED, exception)
        }
    }

    private fun handleAppWidgetBindResult(resultCode: Int) {
        if (resultCode == Activity.RESULT_OK) {
            continueProviderWidgetAddition()
            return
        }
        discardPendingProviderWidget(EVENT_WIDGET_BIND_REJECTED, null)
    }

    internal fun continueProviderWidgetAddition() {
        val pendingWidget = pendingProviderWidget ?: return
        val configureComponent = pendingWidget.providerInfo.configure
        if (configureComponent == null) {
            persistPendingProviderWidget()
            return
        }
        try {
            appWidgetHost.startAppWidgetConfigureActivityForResult(
                this,
                pendingWidget.widget.appWidgetID,
                NO_APP_WIDGET_INTENT_FLAGS,
                APP_WIDGET_CONFIGURATION_REQUEST_CODE,
                null,
            )
            dikcizLogger.info(EVENT_WIDGET_CONFIGURATION_REQUESTED)
        } catch (exception: ActivityNotFoundException) {
            discardPendingProviderWidget(EVENT_WIDGET_CONFIGURATION_FAILED, exception)
        } catch (exception: SecurityException) {
            discardPendingProviderWidget(EVENT_WIDGET_CONFIGURATION_FAILED, exception)
        }
    }

    private fun handleAppWidgetConfigurationResult(resultCode: Int) {
        if (resultCode == Activity.RESULT_OK) {
            persistPendingProviderWidget()
            return
        }
        discardPendingProviderWidget(EVENT_WIDGET_CONFIGURATION_REJECTED, null)
    }

    private fun persistPendingProviderWidget() {
        val pendingWidget = pendingProviderWidget ?: return
        if (insertWidget(pendingWidget.target, pendingWidget.widget)) {
            pendingProviderWidget = null
            dikcizLogger.info(EVENT_PROVIDER_WIDGET_CREATED)
            return
        }
        discardPendingProviderWidget(EVENT_PROVIDER_WIDGET_CREATION_FAILED, null)
    }

    internal fun discardPendingProviderWidget(event: String, exception: Exception?) {
        val pendingWidget = pendingProviderWidget ?: return
        appWidgetHost.deleteAppWidgetId(pendingWidget.widget.appWidgetID)
        pendingProviderWidget = null
        val fields = mutableMapOf<String, Any>()
        if (exception != null) {
            fields[FIELD_ERROR_CLASS] = exception::class.java.simpleName
        }
        dikcizLogger.warn(event, fields)
    }

    internal fun deletePage(page: HomePage) {
        if (page.locked) {
            return
        }
        val configuration = homeConfiguration ?: return
        if (configuration.pages.size == MINIMUM_PAGE_COUNT) {
            dikcizLogger.warn(
                EVENT_PAGE_DELETION_REJECTED,
                mapOf(FIELD_REASON to REASON_LAST_PAGE),
            )
            Toast.makeText(this, R.string.dikciz_last_page, Toast.LENGTH_SHORT).show()
            return
        }
        if (page.widgets.isNotEmpty()) {
            dikcizLogger.warn(
                EVENT_PAGE_DELETION_REJECTED,
                mapOf(FIELD_REASON to REASON_PAGE_NOT_EMPTY),
            )
            Toast.makeText(this, R.string.dikciz_page_not_empty, Toast.LENGTH_SHORT).show()
            return
        }
        // P1.5 RB5: unplaced quarantined widgets on this page are
        // discarded by the delete; confirm with exact count first.
        val unplacedCount = page.quarantinedUnplacedWidgets.size
        if (unplacedCount > 0) {
            val dialog = DikcizDialogs.builder(this)
                .setTitle(R.string.frecency_quarantine_details_title)
                .setMessage(
                    getString(
                        R.string.frecency_quarantine_page_delete_confirm,
                        unplacedCount,
                    ),
                )
                .setNegativeButton(R.string.dikciz_dialog_cancel, null)
                .setPositiveButton(R.string.frecency_quarantine_remove) { _, _ ->
                    deletePageConfirmed(page, discardQuarantined = true)
                }
                .create()
            showActiveDialog(
                dialog,
                positiveRole = DikcizButtonRole.Destructive,
            )
            return
        }
        deletePageConfirmed(page, discardQuarantined = false)
    }

    private fun deletePageConfirmed(
        page: HomePage,
        discardQuarantined: Boolean,
    ) {
        val configuration = homeConfiguration ?: return
        val deletionAxis = configuration.pages.pageDeletionAxis(page)
        if (updateConfiguration(
                discardQuarantined = discardQuarantined,
            ) { currentConfiguration ->
            val remainingPages = currentConfiguration.pages
                .filterNot { candidate -> candidate.id == page.id }
                .compactPageCoordinatesAfterDeletion(page, deletionAxis)
            val selectedPageID = if (currentConfiguration.selectedPageID == page.id) {
                remainingPages.first().id
            } else {
                currentConfiguration.selectedPageID
            }
            val homePageID = if (currentConfiguration.homePageID == page.id) {
                remainingPages.first().id
            } else {
                currentConfiguration.homePageID
            }
            DikcizProfiles.withPageRemoved(
                currentConfiguration.copy(
                    homePageID = homePageID,
                    selectedPageID = selectedPageID,
                    pages = remainingPages,
                ),
                page.id,
            )
        }) {
            dikcizLogger.info(
                EVENT_PAGE_DELETED,
                mapOf(FIELD_PAGE_AXIS to deletionAxis.persistedValue),
            )
        }
    }

    internal fun deleteTopLevelWidget(widgetID: String) {
        val selectedPage = homeConfiguration?.selectedPage() ?: return
        if (selectedPage.locked || selectedPage.findWidget(widgetID)?.locked == true) {
            return
        }
        if (selectedPage.widgets.none { it.id == widgetID }) {
            dikcizLogger.warn(
                EVENT_WIDGET_DELETION_REJECTED,
                mapOf(
                    FIELD_REASON to REASON_WIDGET_NOT_TOP_LEVEL,
                    FIELD_WIDGET_ID to widgetID,
                ),
            )
            return
        }
        if (updateSelectedPage { page ->
                page.copy(widgets = page.widgets.filterNot { it.id == widgetID })
            }
        ) {
            dikcizLogger.info(EVENT_WIDGET_DELETED, mapOf(FIELD_WIDGET_ID to widgetID))
        }
    }

    private fun setWidgetLocked(widgetID: String, isLocked: Boolean) {
        if (homeConfiguration?.selectedPage()?.locked == true) {
            return
        }
        if (!updateSelectedPage { page ->
                page.replaceWidget(widgetID) { currentWidget -> currentWidget.withLocked(isLocked) }
            }
        ) {
            return
        }
        dikcizLogger.info(
            EVENT_WIDGET_LOCK_CHANGED,
            mapOf(
                FIELD_IS_LOCKED to isLocked,
                FIELD_WIDGET_ID to widgetID,
            ),
        )
    }

    internal fun saveWidgetLocks(pageID: String, requestedLocks: Map<String, Boolean>) {
        val page = homeConfiguration?.pages?.firstOrNull { candidate -> candidate.id == pageID } ?: return
        val changedWidgetCount = page.widgets.count { widget ->
            requestedLocks[widget.id] != null && requestedLocks[widget.id] != widget.locked
        }
        if (changedWidgetCount == NO_WIDGET_LOCK_CHANGES) {
            return
        }
        if (!updateConfiguration { configuration ->
                configuration.replacePage(pageID) { currentPage ->
                    currentPage.copy(
                        widgets = currentPage.widgets.map { widget ->
                            widget.withRequestedLocks(requestedLocks)
                        },
                    )
                }
            }
        ) {
            return
        }
        dikcizLogger.info(
            EVENT_WIDGET_LOCKS_SAVED,
            mapOf(
                FIELD_CHANGED_WIDGET_COUNT to changedWidgetCount,
                FIELD_SELECTED_PAGE_ID to pageID,
            ),
        )
    }

    private fun setPageLocked(pageID: String, isLocked: Boolean) {
        if (!updateConfiguration { configuration ->
                configuration.replacePage(pageID) { page -> page.copy(locked = isLocked) }
            }
        ) {
            return
        }
        dikcizLogger.info(
            EVENT_PAGE_LOCK_CHANGED,
            mapOf(
                FIELD_IS_LOCKED to isLocked,
                FIELD_SELECTED_PAGE_ID to pageID,
            ),
        )
    }

    internal fun selectedPageOrWidgetIsLocked(widgetID: String): Boolean {
        val page = homeConfiguration?.selectedPage() ?: return true
        return page.locked || page.widgetLockState(widgetID) != false
    }

    /**
     * Creates one durable empty page at the far end of a rail.
     *
     * The page is saved and selected in the same operation, so there is no pending
     * state to confirm or cancel and nothing to lose by navigating away. The insertion
     * targets the global extremity of the rail rather than the selected page's own
     * neighbourhood: holding the horizontal rail before its dots extends the home to the
     * left of every existing column and shifts the rest right.
     */
    internal fun createPageAtRailExtremity(
        axis: PageNavigationAxis,
        side: PageInsertionSide,
    ) {
        val configuration = homeConfiguration ?: return
        if (configuration.pages.size >= configuration.limits.maxPages) {
            dikcizLogger.warn(
                EVENT_PAGE_CREATION_REJECTED,
                mapOf(FIELD_REASON to REASON_MAXIMUM_PAGE_COUNT),
            )
            return
        }
        val selectedPage = configuration.selectedPage()
        if (selectedPage == null) {
            dikcizLogger.warn(
                EVENT_PAGE_CREATION_REJECTED,
                mapOf(FIELD_REASON to REASON_PAGE_NOT_FOUND),
            )
            return
        }
        if (selectedPage.locked) {
            dikcizLogger.warn(
                EVENT_PAGE_CREATION_REJECTED,
                mapOf(FIELD_REASON to REASON_PAGE_LOCKED),
            )
            return
        }
        val insertion = configuration.pageRailInsertion(selectedPage, axis, side)
        val insertedPages = insertion.pages
        if (insertion.position.column >= configuration.limits.maxPages ||
            insertion.position.row >= configuration.limits.maxPages ||
            insertedPages.any { page ->
                page.position.column >= configuration.limits.maxPages ||
                    page.position.row >= configuration.limits.maxPages
            }
        ) {
            dikcizLogger.warn(
                EVENT_PAGE_CREATION_REJECTED,
                mapOf(FIELD_REASON to REASON_MAXIMUM_PAGE_COUNT),
            )
            return
        }
        val page = HomePage(
            id = newPageID(),
            title = getString(R.string.dikciz_new_page),
            position = insertion.position,
            widgets = emptyList(),
        )
        if (!updateConfiguration { currentConfiguration ->
                val shifted = currentConfiguration
                    .pageRailInsertion(selectedPage, axis, side)
                    .pages
                DikcizProfiles.withPageAddedToActiveProfile(
                    currentConfiguration.copy(
                        selectedPageID = page.id, pages = shifted + page,
                    ),
                    page.id,
                )
            }
        ) {
            return
        }
        dikcizLogger.info(
            EVENT_PAGE_CREATED,
            mapOf(
                FIELD_PAGE_AXIS to axis.persistedValue,
                FIELD_PAGE_INSERTION_SIDE to side.semanticID,
                FIELD_PAGE_COLUMN to page.position.column,
                FIELD_PAGE_ROW to page.position.row,
            ),
        )
    }

    /**
     * Exchanges this page's coordinates with the neighbouring page in one direction.
     *
     * Nothing else about either page changes, and a direction with no existing neighbour
     * writes nothing at all.
     */
    private fun movePage(page: HomePage, direction: PageMoveDirection) {
        val configuration = homeConfiguration ?: return
        if (page.locked) {
            dikcizLogger.warn(
                EVENT_PAGE_MOVE_REJECTED,
                mapOf(
                    FIELD_REASON to REASON_PAGE_LOCKED,
                    FIELD_PAGE_DIRECTION to direction.persistedValue,
                ),
            )
            return
        }
        val neighbour = configuration.adjacentPage(page, direction)
        if (neighbour == null) {
            dikcizLogger.warn(
                EVENT_PAGE_MOVE_REJECTED,
                mapOf(
                    FIELD_REASON to REASON_PAGE_NOT_FOUND,
                    FIELD_PAGE_DIRECTION to direction.persistedValue,
                ),
            )
            return
        }
        if (!updateConfiguration { currentConfiguration ->
                currentConfiguration.withExchangedPagePositions(page, neighbour)
            }
        ) {
            return
        }
        dikcizLogger.info(
            EVENT_PAGE_MOVED,
            mapOf(
                FIELD_PAGE_DIRECTION to direction.persistedValue,
                FIELD_PAGE_COLUMN to neighbour.position.column,
                FIELD_PAGE_ROW to neighbour.position.row,
            ),
        )
    }

    /**
     * Places one new top-level item on the page grid.
     *
     * The requested span is placed at the first free row-major rectangle. A page with no
     * free cell left rejects the insertion with [DikcizGridFailure.PageFull] and writes
     * nothing. Successful insertion returns to normal interaction; Move and Resize
     * remain available through the item's edit actions.
     */
    internal fun insertWidget(pageID: String, insertionIndex: Int, widget: HomeWidget): Boolean {
        val configuration = homeConfiguration ?: return false
        val page = configuration.pages.firstOrNull { candidate -> candidate.id == pageID }
        if (page == null) {
            dikcizLogger.warn(
                EVENT_WIDGET_INSERTION_REJECTED,
                mapOf(FIELD_REASON to REASON_PAGE_NOT_FOUND),
            )
            return false
        }
        val placement = DikcizGridLayoutEngine.placePreferredSpan(
            grid = configuration.nativeGrid,
            occupied = page.occupiedCells(),
            preferred = DikcizGridSpan(widget.cell.columnSpan, widget.cell.rowSpan),
            // Icon tiles keep their full lattice slot or the
            // insert is rejected; squeezing one into a single
            // cell misaligns it against its neighbours.
            requireLatticeSpan = widget is AppHomeWidget ||
                widget is AppGroupHomeWidget,
        )
        if (placement is DikcizGridPlacement.Rejected) {
            reportGridRejection(
                event = EVENT_WIDGET_INSERTION_REJECTED,
                widgetID = widget.id,
                pageID = pageID,
                failure = placement.failure,
            )
            return false
        }
        val placedWidget = widget.withCell((placement as DikcizGridPlacement.Placed).rectangle)
        if (!updateConfiguration { currentConfiguration ->
            currentConfiguration
                .replacePage(pageID) { currentPage ->
                    val widgets = currentPage.widgets.toMutableList()
                    widgets.add(
                        insertionIndex.coerceIn(EMPTY_PAGE_INSERTION_INDEX, widgets.size),
                        placedWidget,
                    )
                    currentPage.copy(widgets = widgets)
                }
                .copy(selectedPageID = pageID)
        }) {
            return false
        }
        // Owner-UI insertion is an explicit activation action on exactly
        // this widget; no other unit is pinned.
        if (placedWidget is HtmlHomeWidget) {
            DikcizActivationPins.activate(
                this,
                DikcizActor.ownerUi("home:insertWidget"),
                listOfNotNull(DikcizActivationPins.widgetUnit(placedWidget)),
            )
        }
        dikcizLogger.info(
            EVENT_WIDGET_INSERTED,
            mapOf(
                FIELD_COLUMN to placedWidget.cell.column,
                FIELD_COLUMN_SPAN to placedWidget.cell.columnSpan,
                FIELD_ROW to placedWidget.cell.row,
                FIELD_ROW_SPAN to placedWidget.cell.rowSpan,
                FIELD_WIDGET_ID to placedWidget.id,
            ),
        )
        return true
    }

    internal fun insertWidget(target: WidgetInsertionTarget, widget: HomeWidget): Boolean {
        return insertWidget(target.pageID, target.insertionIndex, widget)
    }

    /** Whether the page has no free cell left for any further top-level item. */
    internal fun isPageFull(page: HomePage): Boolean {
        return DikcizGridLayoutEngine.isPageFull(nativeGrid(), page.occupiedCells())
    }

    private fun reportGridRejection(
        event: String,
        widgetID: String,
        pageID: String,
        failure: DikcizGridFailure,
    ) {
        dikcizLogger.warn(
            event,
            mapOf(
                FIELD_PAGE_ID to pageID,
                FIELD_REASON to failure.persistedValue,
                FIELD_WIDGET_ID to widgetID,
            ),
        )
        showGridFailureMessage(failure)
    }

    internal fun gridFailureMessageResourceID(failure: DikcizGridFailure): Int {
        return when (failure) {
            DikcizGridFailure.PageFull -> R.string.dikciz_grid_page_full
            DikcizGridFailure.GridCollision -> R.string.dikciz_grid_collision
            DikcizGridFailure.GridBounds -> R.string.dikciz_grid_bounds
        }
    }

    /**
     * The scroll offset that brings a descendant into view. A fixed native page normally
     * has nothing to scroll, so this resolves to the origin unless a container below the
     * page owns its own scrolling.
     */
    internal fun pageScrollTargetY(view: View): Int? {
        var scrollY = SCROLL_Y_ORIGIN
        var descendant = view
        while (descendant !== widgetContainer) {
            scrollY += descendant.top
            descendant = descendant.parent as? View ?: return null
        }
        return scrollY.coerceAtLeast(SCROLL_Y_ORIGIN)
    }

    private fun startWidgetMove(
        requestedWidget: HomeWidget,
        view: View,
        initialRawX: Float,
        initialRawY: Float,
    ): Boolean {
        if (isWidgetDropPending) return false
        val page = homeConfiguration?.selectedPage() ?: return false
        val widget = page.findWidget(requestedWidget.id)
        if (widget == null) {
            dikcizLogger.warn(
                EVENT_WIDGET_MOVE_REJECTED,
                mapOf(
                    FIELD_REASON to REASON_WIDGET_NOT_TOP_LEVEL,
                    FIELD_WIDGET_ID to requestedWidget.id,
                ),
            )
            return false
        }
        if (view.width <= NO_PADDING || view.height <= NO_PADDING) {
            dikcizLogger.warn(
                EVENT_WIDGET_MOVE_REJECTED,
                mapOf(
                    FIELD_REASON to REASON_MOVE_TARGET_UNAVAILABLE,
                    FIELD_WIDGET_ID to widget.id,
                ),
            )
            return false
        }
        view.animate().cancel()
        val bounds = widgetContainer.cellBounds(widget.cell)
        activeWidgetMove = ActiveWidgetMove(
            widgetID = widget.id,
            widgetView = view,
            initialCell = widget.cell,
            initialBounds = GridWidgetBounds(
                x = bounds.left,
                y = bounds.top,
                width = bounds.width,
                height = bounds.height,
            ),
            initialRawX = initialRawX,
            initialRawY = initialRawY,
            initialTranslationX = view.translationX,
            initialTranslationY = view.translationY,
            lastRawX = initialRawX,
            lastRawY = initialRawY,
            targetCell = widget.cell,
        )
        view.bringToFront()
        view.elevation = densityPixels(WIDGET_MOVE_ELEVATION_DP).toFloat()
        view.scaleX = WIDGET_PICKUP_SCALE
        view.scaleY = WIDGET_PICKUP_SCALE
        widgetContainer.isGridGuideVisible = true
        widgetContainer.dropPreviewCell = widget.cell
        dikcizLogger.info(
            EVENT_WIDGET_MOVE_STARTED,
            mapOf(FIELD_WIDGET_ID to widget.id),
        )
        return true
    }

    private fun updateWidgetMove(activeMove: ActiveWidgetMove, event: MotionEvent) {
        updateWidgetMove(activeMove, event.rawX, event.rawY)
    }

    private fun updateWidgetMove(
        activeMove: ActiveWidgetMove,
        rawX: Float,
        rawY: Float,
    ) {
        activeMove.lastRawX = rawX
        activeMove.lastRawY = rawY
        activeMove.widgetView.translationX = activeMove.initialTranslationX + rawX - activeMove.initialRawX
        activeMove.widgetView.translationY = activeMove.initialTranslationY + rawY - activeMove.initialRawY
        updateWidgetMove(activeMove)
    }

    /**
     * Updates the landing cell while the dragged view follows the pointer independently.
     * A collision preserves the last legal placement.
     */
    private fun updateWidgetMove(activeMove: ActiveWidgetMove) {
        val page = homeConfiguration?.selectedPage() ?: return
        // A merge or a trade is aimed with the finger, so the tile under the
        // pointer decides them. Plain placement still follows the widget's own
        // top left, which is what positions a large widget predictably.
        val pointer = pointerCell(activeMove)
        if (showWidgetCombinePreview(activeMove, page, pointer)) {
            return
        }
        clearWidgetCombinePreview(activeMove)
        if (showWidgetSwapPreview(activeMove, page, pointer)) {
            return
        }
        clearWidgetSwapPreview(activeMove)
        val candidate = moveCandidateCell(activeMove)
        if (candidate == activeMove.targetCell && activeMove.targetFailure == null) {
            return
        }
        val placement = DikcizGridLayoutEngine.moveCandidate(
            grid = nativeGrid(),
            occupied = page.occupiedCells(),
            current = activeMove.initialCell,
            target = candidate,
        )
        if (placement is DikcizGridPlacement.Rejected) {
            activeMove.targetFailure = placement.failure
            setWidgetMoveRejected(activeMove, true)
            return
        }
        activeMove.targetFailure = null
        setWidgetMoveRejected(activeMove, false)
        activeMove.targetCell = candidate
        applyWidgetMovePreview(activeMove)
    }

    /**
     * Shows the target swelling while the pointer sits on a tile it would join.
     *
     * A merge lands on an occupied cell, which the grid otherwise refuses, so
     * without this the tile would wear the refusal styling right up until the
     * drop quietly made a group instead.
     */
    /** Returns a merge target to its own size once the pointer leaves it. */
    internal fun clearWidgetCombinePreview(activeMove: ActiveWidgetMove) {
        restoreWidgetCombineScale(activeMove)
        activeMove.combineHoverTargetID = null
        activeMove.combineTargetID = null
    }

    /**
     * Shrinks the merge target back without forgetting it.
     *
     * The drop reads the target the drag was previewing, so ending the gesture
     * has to undo the swelling while the offer itself survives long enough to
     * be saved.
     */
    private fun restoreWidgetCombineScale(activeMove: ActiveWidgetMove) {
        activeMove.combineHoverRunnable?.let(mainHandler::removeCallbacks)
        activeMove.combineHoverRunnable = null
        val targetID = activeMove.combineHoverTargetID ?: return
        automationViews[widgetSemanticID(targetID)]?.apply {
            animate().cancel()
            scaleX = NO_SCALE_CHANGE
            scaleY = NO_SCALE_CHANGE
        }
    }

    /**
     * Offers a cell trade while the pointer sits on a widget this one can swap with.
     *
     * Both tiles move immediately so the trade is visible before the finger
     * lifts. Returns true while the offer stands, which keeps the ordinary
     * collision refusal from firing on a cell that is deliberately occupied.
     */
    /** Sends a swap partner back to its own cell once the pointer leaves it. */
    internal fun clearWidgetSwapPreview(activeMove: ActiveWidgetMove) {
        val partnerID = activeMove.swapPartnerID ?: return
        activeMove.swapPartnerID = null
        automationViews[widgetSemanticID(partnerID)]?.animate()
            ?.translationX(NO_TRANSLATION_X)?.translationY(NO_TRANSLATION_Y)
            ?.setDuration(WIDGET_FEEDBACK_DURATION_MILLISECONDS)?.start()
    }

    internal fun translateWidgetToCell(
        widgetID: String,
        fromCell: DikcizGridRectangle,
        toCell: DikcizGridRectangle,
    ) {
        val view = automationViews[widgetSemanticID(widgetID)] ?: return
        val from = widgetContainer.cellBounds(fromCell)
        val to = widgetContainer.cellBounds(toCell)
        view.animate()
            .translationX((to.left - from.left).toFloat())
            .translationY((to.top - from.top).toFloat())
            .setDuration(WIDGET_FEEDBACK_DURATION_MILLISECONDS)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    /** The grid cell the dragging finger is currently over. */
    private fun pointerCell(activeMove: ActiveWidgetMove): Pair<Int, Int> {
        val location = IntArray(SCREEN_LOCATION_VALUES)
        widgetContainer.getLocationOnScreen(location)
        return widgetContainer.cellAt(
            activeMove.lastRawX.roundToInt() - location[SCREEN_LOCATION_X],
            activeMove.lastRawY.roundToInt() - location[SCREEN_LOCATION_Y],
        )
    }

    private fun moveCandidateCell(activeMove: ActiveWidgetMove): DikcizGridRectangle {
        val grid = nativeGrid()
        val draggedX = activeMove.initialBounds.x +
            (activeMove.lastRawX - activeMove.initialRawX).roundToInt()
        val draggedY = activeMove.initialBounds.y +
            (activeMove.lastRawY - activeMove.initialRawY).roundToInt()
        val (column, row) = widgetContainer.cellAt(
            draggedX + widgetContainer.paddingLeft + activeMove.initialBounds.width / (2 * activeMove.initialCell.columnSpan),
            draggedY + widgetContainer.paddingTop + activeMove.initialBounds.height / (2 * activeMove.initialCell.rowSpan),
        )
        val cell = activeMove.initialCell
        return cell.copy(
            column = DikcizGridLayoutEngine.snapAnchor(
                column, cell.columnSpan, grid.columns,
            ),
            row = DikcizGridLayoutEngine.snapAnchor(
                row, cell.rowSpan, grid.rows,
            ),
        )
    }

    internal fun setWidgetMoveRejected(activeMove: ActiveWidgetMove, isRejected: Boolean) {
        val overlay = (activeMove.widgetView as? DikcizWidgetFrameLayout)?.resizeOverlay
        (overlay as? WidgetResizeSelectionDrawable)?.isRejected = isRejected
    }

    internal fun applyWidgetMovePreview(activeMove: ActiveWidgetMove) {
        widgetContainer.dropPreviewCell = activeMove.targetCell
    }

    private fun finishWidgetMove(activeMove: ActiveWidgetMove) {
        if (activeWidgetMove !== activeMove) return
        val releaseX = activeMove.widgetView.left + activeMove.widgetView.translationX
        val releaseY = activeMove.widgetView.top + activeMove.widgetView.translationY
        val configuration = homeConfiguration ?: return
        val page = configuration.selectedPage() ?: return
        val source = page.findWidget(activeMove.widgetID) ?: return
        val swapID = activeMove.swapPartnerID
        val combineTarget = activeMove.combineTargetID?.let(page::findWidget)
        val components = combineTarget?.let { groupedComponents(source, it) }
        val groupTitle = getString(R.string.dikciz_app_group_default_title)
        val groupID = if (combineTarget is AppGroupHomeWidget) combineTarget.id else {
            if (components != null) newWidgetID(groupTitle) else null
        }
        resetWidgetMovePreview(activeMove)
        activeWidgetMove = null
        activeMove.targetFailure?.let(this@DikcizHomeActivity::showGridFailureMessage)
        if (isSafeMode || lastGoodFallbackActive || page.locked ||
            source.locked || isWidgetDropPending
        ) {
            if (lastGoodFallbackActive) {
                Toast.makeText(
                    this,
                    R.string.dikciz_last_good_read_only,
                    Toast.LENGTH_LONG,
                ).show()
            }
            return
        }
        if (components != null && groupID == null) return
        if (swapID == null && components == null && activeMove.targetCell == activeMove.initialCell) {
            settleDroppedWidget(activeMove.widgetID, releaseX, releaseY)
            return
        }
        isWidgetDropPending = true
        // Keep the dropped item under the finger until the durable write completes.
        activeMove.widgetView.translationX = releaseX - activeMove.widgetView.left
        activeMove.widgetView.translationY = releaseY - activeMove.widgetView.top
        configurationPollExecutor.execute {
            val result = runCatching {
                homeConfigStore.withConfigurationLock {
                    val current = homeConfigStore.loadOrCreate()
                    val currentPage = current.pages.firstOrNull { it.id == page.id }
                        ?: throw HomeConfigException("The moved item's page no longer exists")
                    val currentSource = currentPage.findWidget(source.id)
                        ?: throw HomeConfigException("The moved item no longer exists")
                    if (currentPage.locked || currentSource.locked || currentSource.cell != activeMove.initialCell) {
                        throw HomeConfigException("The moved item changed while it was being dragged")
                    }
                    val updatedPage = when {
                        swapID != null -> {
                            val partner = currentPage.findWidget(swapID)
                                ?: throw HomeConfigException("The swap target no longer exists")
                            if (partner.locked || partner.cell != page.findWidget(swapID)?.cell) {
                                throw HomeConfigException("The swap target changed while dragging")
                            }
                            currentPage.withSwappedWidgetCells(source.id, swapID)
                        }
                        combineTarget != null && components != null && groupID != null -> {
                            val target = currentPage.findWidget(combineTarget.id)
                                ?: throw HomeConfigException("The group target no longer exists")
                            if (target.locked || target != combineTarget || currentSource != source) {
                                throw HomeConfigException("The group target changed while dragging")
                            }
                            currentPage.withCombinedAppGroup(
                                source.id, target.id, groupID, groupTitle, components,
                            )
                        }
                        else -> currentPage.moveWidget(source.id, activeMove.targetCell)
                    }
                    val updated = current.replacePage(page.id) { updatedPage }
                    homeConfigStore.save(
                        updated,
                        DikcizUndoContext.fromActor(
                            DikcizActor.ownerUi("widgetMove"), "widgetMove",
                        ),
                        knownBefore = current,
                    )
                    val event = when {
                        swapID != null -> EVENT_WIDGET_CELLS_SWAPPED
                        components != null && combineTarget is AppGroupHomeWidget -> EVENT_APP_GROUP_MEMBER_ADDED
                        components != null -> EVENT_APP_GROUP_CREATED
                        else -> EVENT_WIDGET_MOVED
                    }
                    val fields: Map<String, Any> = when {
                        swapID != null -> mapOf(
                            FIELD_WIDGET_ID to source.id,
                            FIELD_TARGET_WIDGET_ID to swapID,
                        )
                        components != null -> mapOf(
                            FIELD_WIDGET_ID to checkNotNull(groupID),
                            FIELD_APP_GROUP_MEMBER_COUNT to components.size,
                        )
                        else -> mapOf(
                            FIELD_WIDGET_ID to source.id,
                            FIELD_COLUMN to activeMove.targetCell.column,
                            FIELD_ROW to activeMove.targetCell.row,
                        )
                    }
                    dikcizLogger.info(event, fields)
                    updated
                }
            }
            result.exceptionOrNull()?.let { exception ->
                dikcizLogger.error(EVENT_CONFIGURATION_SAVE_FAILED, mapOf(
                    FIELD_ERROR_CLASS to exception::class.java.simpleName,
                    FIELD_ERROR_SUMMARY to exception.message.orEmpty(),
                ))
            }
            mainHandler.post {
                isWidgetDropPending = false
                if (isDestroyed || isFinishing) return@post
                result.fold(
                    onSuccess = { updated ->
                        if (homeConfiguration !== configuration) {
                            reloadConfiguration(false)
                            return@fold
                        }
                        cleanupRemovedProviderWidgets(configuration, updated)
                        homeConfiguration = updated
                        syncAutomationService(updated)
                        if (configurationFileObservers.isNotEmpty()) replaceConfigurationObservers(updated)
                        renderConfiguration()
                        if (components == null) settleDroppedWidget(source.id, releaseX, releaseY)
                    },
                    onFailure = { exception ->
                        activeMove.widgetView.animate()
                            .translationX(activeMove.initialTranslationX)
                            .translationY(activeMove.initialTranslationY)
                            .setDuration(WIDGET_FEEDBACK_DURATION_MILLISECONDS).start()
                        Toast.makeText(
                this,
                DikcizUserErrors.message(exception, "Moving the widget failed"),
                Toast.LENGTH_LONG,
            ).show()
                    },
                )
            }
        }
    }

    private fun settleDroppedWidget(widgetID: String, releaseX: Float, releaseY: Float) {
        val view = automationViews[widgetSemanticID(widgetID)] ?: return
        view.doOnLayout {
            if (!view.isAttachedToWindow || activeWidgetMove?.widgetView === view) return@doOnLayout
            view.translationX = releaseX - view.left
            view.translationY = releaseY - view.top
            view.animate()
                .translationX(0f).translationY(0f)
                .setDuration(WIDGET_FEEDBACK_DURATION_MILLISECONDS)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
    }

    internal fun cancelWidgetMove(activeMove: ActiveWidgetMove) {
        if (activeWidgetMove !== activeMove) {
            return
        }
        resetWidgetMovePreview(activeMove)
        activeWidgetMove = null
        dikcizLogger.debug(
            EVENT_WIDGET_MOVE_CANCELLED,
            mapOf(FIELD_WIDGET_ID to activeMove.widgetID),
        )
    }

    private fun resetWidgetMovePreview(activeMove: ActiveWidgetMove) {
        widgetContainer.isGridGuideVisible = false
        widgetContainer.dropPreviewCell = null
        restoreWidgetCombineScale(activeMove)
        activeMove.widgetView.scaleX = NO_SCALE_CHANGE
        activeMove.widgetView.scaleY = NO_SCALE_CHANGE
        activeMove.widgetView.elevation = NO_ELEVATION
        setWidgetMoveRejected(activeMove, false)
        homeConfiguration?.selectedPage()?.widgets?.forEach { widget ->
            automationViews[widgetSemanticID(widget.id)]?.apply {
                animate().cancel()
                translationX = if (widget.id == activeMove.widgetID) {
                    activeMove.initialTranslationX
                } else {
                    NO_TRANSLATION_X
                }
                translationY = if (widget.id == activeMove.widgetID) {
                    activeMove.initialTranslationY
                } else {
                    NO_TRANSLATION_Y
                }
            }
        }
    }

    internal fun updateSelectedPage(
        shouldRender: Boolean = true,
        transform: (HomePage) -> HomePage,
    ): Boolean {
        return updateConfiguration(shouldRender) { configuration ->
            val selectedPage = configuration.selectedPage() ?: return@updateConfiguration configuration
            configuration.replacePage(selectedPage.id, transform)
        }
    }

    internal fun updateConfiguration(
        shouldRender: Boolean = true,
        discardQuarantined: Boolean = false,
        transform: (HomeConfiguration) -> HomeConfiguration,
    ): Boolean {
        if (isSafeMode) {
            dikcizLogger.warn(EVENT_SAFE_MODE_MUTATION_REJECTED)
            Toast.makeText(this, R.string.dikciz_safe_mode_message, Toast.LENGTH_LONG).show()
            return false
        }
        if (lastGoodFallbackActive) {
            // Read-only snapshot (B1): refuse before any load/save
            // so settings edits cannot overwrite the corrupt tree.
            // The store gate is the backstop for paths that skip
            // this helper.
            dikcizLogger.warn(EVENT_LAST_GOOD_MUTATION_REJECTED)
            Toast.makeText(
                this,
                R.string.dikciz_last_good_read_only,
                Toast.LENGTH_LONG,
            ).show()
            return false
        }
        var currentConfiguration = homeConfiguration ?: return false
        val updatedConfiguration = try {
            homeConfigStore.withConfigurationLock {
                currentConfiguration = homeConfigStore.loadOrCreate()
                val updated = transform(currentConfiguration)
                dikcizLogger.debug(
                    EVENT_CONFIGURATION_SAVE_STARTED,
                    mapOf(FIELD_PAGE_COUNT to updated.pages.size),
                )
                homeConfigStore.save(
                    updated,
                    DikcizUndoContext.fromActor(
                        DikcizActorContext.current()
                            ?: DikcizActor.ownerUi("home"),
                        DikcizAuditContext.current()?.commandType ?: "uiEdit",
                        discardQuarantined = discardQuarantined,
                    ),
                    knownBefore = currentConfiguration,
                )
                // P1.5: a quarantined save may strip a discarded
                // namespace entry in the store; reload so the
                // in-memory model matches disk exactly.
                if (!currentConfiguration.quarantineReport.isEmpty ||
                    !updated.quarantineReport.isEmpty
                ) {
                    homeConfigStore.loadOrCreate()
                } else {
                    updated
                }
            }
        } catch (exception: DikcizUndoException) {
            dikcizLogger.error(
                EVENT_CONFIGURATION_SAVE_FAILED,
                mapOf(
                    FIELD_ERROR_CLASS to exception.javaClass.simpleName,
                    FIELD_ERROR_SUMMARY to exception.message.orEmpty(),
                ),
            )
            // P1.5: automation callers get the typed quarantine
            // code; the phone UI gets an explicit confirm before
            // any discard (namespace overwrite / page delete).
            val actorKind = DikcizActorContext.current()?.effective?.kind
            if (actorKind != null &&
                actorKind != DikcizActorKind.OwnerUi &&
                actorKind != DikcizActorKind.Gesture
            ) {
                throw DikcizAutomationRequestException(
                    exception.code,
                    exception.message.orEmpty(),
                    cause = exception,
                )
            }
            if (!discardQuarantined && exception.code in setOf(
                    "namespace_quarantined",
                    "configuration_quarantined",
                )
            ) {
                showQuarantineDiscardConfirm(exception) {
                    updateConfiguration(
                        shouldRender = shouldRender,
                        discardQuarantined = true,
                        transform = transform,
                    )
                }
                return false
            }
            Toast.makeText(
                this,
                DikcizUserErrors.message(exception, "Undo failed"),
                Toast.LENGTH_LONG,
            ).show()
            return false
        } catch (exception: HomeConfigException) {
            dikcizLogger.error(
                EVENT_CONFIGURATION_SAVE_FAILED,
                mapOf(
                    FIELD_ERROR_CLASS to exception::class.java.simpleName,
                    FIELD_ERROR_SUMMARY to exception.message.orEmpty(),
                ),
            )
            Toast.makeText(
                this,
                DikcizUserErrors.message(exception, "Undo failed"),
                Toast.LENGTH_LONG,
            ).show()
            return false
        }
        cleanupRemovedProviderWidgets(currentConfiguration, updatedConfiguration)
        homeConfiguration = updatedConfiguration
        DikcizRuntimeState.publishSelection(
            updatedConfiguration.selectedPageID, updatedConfiguration.homePageID,
        )
        syncAutomationService(updatedConfiguration)
        if (configurationFileObservers.isNotEmpty()) {
            replaceConfigurationObservers(updatedConfiguration)
        }
        dikcizLogger.debug(EVENT_CONFIGURATION_SAVE_COMPLETED)
        if (shouldRender) {
            renderConfiguration()
        }
        refreshLoadedConfigurationFingerprints(updatedConfiguration)
        return true
    }

    internal fun cleanupRemovedProviderWidgets(
        currentConfiguration: HomeConfiguration,
        updatedConfiguration: HomeConfiguration,
    ) {
        // P1.5 B11: quarantined provider bindings are exempt from
        // cleanup; only a non-twin removal releases one.
        val retainedAppWidgetIDs =
            updatedConfiguration.retainedProviderAppWidgetIDs()
        // Review B5: diff retained (healthy + preserved) so a
        // removed quarantined provider releases its binding.
        val removedAppWidgetIDs = currentConfiguration.retainedProviderAppWidgetIDs()
            .filterNot(retainedAppWidgetIDs::contains)
        removedAppWidgetIDs.forEach(appWidgetHost::deleteAppWidgetId)
        if (removedAppWidgetIDs.isNotEmpty()) {
            dikcizLogger.info(
                EVENT_PROVIDER_WIDGET_IDS_REMOVED,
                mapOf(FIELD_REMOVED_WIDGET_COUNT to removedAppWidgetIDs.size),
            )
        }
    }

    internal fun startTrackedActivity(intent: Intent): DikcizActivityLaunches.Launch =
        DikcizActivityLaunches.start(this, intent, dikcizLogger)

    /**
     * Record one owner launch into the private event log
     * (item 1). Remote actors never train the model:
     * only owner UI launches count, and dont-learn packages
     * are refused by the store. Best-effort, never blocks.
     */
    internal fun recordLaunchEvent(
        packageName: String,
        source: DikcizLaunchSource,
        queryLength: Int = 0,
        rankShown: Int = -1,
    ) {
        val actor = DikcizActorContext.current()
        // Only physical owner-UI launches train the model;
        // remote owner-token launches must not poison it.
        if (actor != null &&
            actor.effective.kind != DikcizActorKind.OwnerUi &&
            actor.effective.kind != DikcizActorKind.Gesture
        ) {
            return
        }
        val frecency = homeConfiguration?.frecency
        // Travel/project freeze: no learning while frozen.
        if (frecency != null && !DikcizFreeze.shouldLearn(
                frecency, System.currentTimeMillis(),
            )
        ) {
            return
        }
        val dontLearn = frecency?.dontLearnPackages ?: emptySet()
        DikcizLaunchEventLog.record(
            applicationContext, packageName, source,
            queryLength = queryLength,
            rankShown = rankShown,
            dontLearn = dontLearn,
            charging = if (frecency?.chargingContext == true) {
                DikcizLiveContext.charging(applicationContext)
            } else {
                null
            },
            bluetoothBucket = if (frecency?.bluetoothContext == true) {
                DikcizLiveContext.bluetoothBucket(applicationContext)
            } else {
                null
            },
        )
        if (frecency?.seasonalReactivation == true) {
            DikcizSeasonalMemory.record(
                applicationContext, packageName,
                dikcizCurrentMonth(System.currentTimeMillis()),
                dontLearn,
            )
        }
    }

    /**
     * Calendar next-event chip (tranche D, opt-in + enrolment).
     * A single line above the dock; tap opens the event. Any
     * missing gate hides it.
     */
    private fun refreshCalendarChip() {
        val chip = calendarChipView ?: run {
            calendarChipView =
                findViewById(R.id.dikciz_calendar_chip)
            calendarChipView
        } ?: return
        val enabled = homeConfiguration?.frecency?.calendarChip == true
        if (!enabled || isSafeMode) {
            chip.visibility = View.GONE
            return
        }
        dockExecutor.execute {
            val event = runCatching {
                DikcizCalendarChip.nextEvent(applicationContext)
            }.getOrNull()
            mainHandler.post {
                if (event == null) {
                    chip.visibility = View.GONE
                } else {
                    chip.text = DikcizCalendarChip.label(
                        event, System.currentTimeMillis(),
                    )
                    chip.visibility = View.VISIBLE
                    chip.setOnClickListener {
                        runCatching {
                            startActivity(
                                DikcizCalendarChip.viewIntent(event),
                            )
                        }.onFailure { exception ->
                            Toast.makeText(
                                this,
                                DikcizUserErrors.message(
                                    exception, "Opening calendar failed",
                                ),
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                    }
                }
            }
        }
    }

    /** Unlock page auto-select (tranche D, opt-in). */
    private fun applyUnlockPageAutoSelect() {
        val configuration = homeConfiguration ?: return
        val frecency = configuration.frecency
        if (!frecency.unlockPageAutoSelect || isSafeMode) return
        val now = System.currentTimeMillis()
        val calendar = java.util.Calendar.getInstance()
        val decision = DikcizUnlockPage.decide(
            currentPageId = configuration.selectedPageID,
            rules = frecency.unlockPageRules,
            hourOfDay = calendar.get(java.util.Calendar.HOUR_OF_DAY),
            charging = DikcizLiveContext.charging(applicationContext),
            lastAutoSwitchMilliseconds =
                lastUnlockAutoSwitchMilliseconds,
            nowMilliseconds = now,
        )
        if (!decision.switched) return
        if (configuration.pages.none { it.id == decision.pageId }) {
            return
        }
        lastUnlockAutoSwitchMilliseconds = now
        updatePageSelection(animateTransition = false) { current ->
            current.copy(selectedPageID = decision.pageId)
        }
    }

    internal fun launchExplicitComponent(
        storedComponent: ComponentName,
        source: DikcizLaunchSource = DikcizLaunchSource.Home,
        rankShown: Int = -1,
    ): Boolean {
        // Resolve stored-component rot first: an update
        // that renamed the launcher activity must not
        // read as "not installed" while the package is
        // present with a launchable activity.
        val component = DikcizAppCatalogue
            .resolveStoredComponent(
                this, packageName, storedComponent,
            )
        if (component == null) {
            dikcizLogger.warn(
                EVENT_EXPLICIT_APP_LAUNCH_REJECTED,
                mapOf(
                    FIELD_REASON to REASON_ACTIVITY_UNAVAILABLE,
                    FIELD_COMPONENT_PACKAGE to
                        storedComponent.packageName,
                ),
            )
            Toast.makeText(this, R.string.dikciz_unavailable_app, Toast.LENGTH_SHORT).show()
            return false
        }
        try {
            startTrackedActivity(
                DikcizActivityLaunches.appIntent(component),
            )
            DikcizChangeFeed.appLaunched(
                this, component.flattenToString(),
                DikcizActorContext.current()?.effective?.label ?: "ownerUi:home",
            )
            recordLaunchEvent(
                component.packageName, source,
                rankShown = rankShown,
            )
            dikcizLogger.info(
                EVENT_EXPLICIT_APP_LAUNCH_STARTED,
                mapOf(
                    FIELD_ACTION to DikcizAppActionType.Launch.persistedValue,
                    FIELD_COMPONENT_PACKAGE to component.packageName,
                ),
            )
            return true
        } catch (exception: ActivityNotFoundException) {
            dikcizLogger.warn(
                EVENT_EXPLICIT_APP_LAUNCH_FAILED,
                mapOf(
                    FIELD_ERROR_CLASS to exception::class.java.simpleName,
                    FIELD_COMPONENT_PACKAGE to component.packageName,
                    FIELD_ERROR_SUMMARY to exception.message.orEmpty(),
                ),
            )
            Toast.makeText(this, R.string.dikciz_unavailable_app, Toast.LENGTH_SHORT).show()
            return false
        } catch (exception: SecurityException) {
            // Exported=false launcher activity: the explicit
            // intent is refused, but the home app may start
            // it through LauncherApps exactly as the system
            // launcher does. Only a failure there is
            // honestly "not installed".
            val startedViaLauncherApps = runCatching {
                val launcherApps = getSystemService(
                    android.content.pm.LauncherApps::class.java,
                ) ?: return@runCatching false
                launcherApps.startMainActivity(
                    component,
                    android.os.Process.myUserHandle(),
                    null, null,
                )
                true
            }.getOrDefault(false)
            if (startedViaLauncherApps) {
                DikcizChangeFeed.appLaunched(
                    this, component.flattenToString(),
                    DikcizActorContext.current()
                        ?.effective?.label ?: "ownerUi:home",
                )
                recordLaunchEvent(
                    component.packageName, source,
                    rankShown = rankShown,
                )
                return true
            }
            dikcizLogger.warn(
                EVENT_EXPLICIT_APP_LAUNCH_FAILED,
                mapOf(
                    FIELD_ERROR_CLASS to exception::class.java.simpleName,
                    FIELD_COMPONENT_PACKAGE to component.packageName,
                ),
            )
            Toast.makeText(this, R.string.dikciz_unavailable_app, Toast.LENGTH_SHORT).show()
            return false
        }
    }

    internal fun openStorageAccessSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            requestPermissions(
                arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                LEGACY_STORAGE_PERMISSION_REQUEST_CODE,
            )
            return
        }
        val intent = Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:$packageName"),
        )
        try {
            startTrackedActivity(intent)
            dikcizLogger.info(EVENT_STORAGE_SETTINGS_OPENED)
        } catch (exception: ActivityNotFoundException) {
            dikcizLogger.error(
                EVENT_STORAGE_SETTINGS_LAUNCH_FAILED,
                mapOf(
                    FIELD_ERROR_CLASS to exception::class.java.simpleName,
                    FIELD_ERROR_SUMMARY to exception.message.orEmpty(),
                ),
            )
            Toast.makeText(
                this,
                DikcizUserErrors.message(exception, "Opening storage settings failed"),
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    // A view added to the grid without a cell gets one corner cell, which clipped
    // full-screen messages and their buttons. Messages span the whole grid instead.
    internal fun wholeGridLayoutParams(): DikcizPageGridLayout.LayoutParams {
        val grid = widgetContainer.grid
        return DikcizPageGridLayout.LayoutParams(
            DikcizGridRectangle(
                column = FIRST_CELL_INDEX,
                row = FIRST_CELL_INDEX,
                columnSpan = grid.columns,
                rowSpan = grid.rows,
            ),
        )
    }

    internal fun createMessagePanel(): LinearLayout {
        val padding = standardPadding()
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }
    }

    internal fun createThemedMessagePanel(style: DikcizStyle): LinearLayout {
        val frameStyle = dikcizStyleRenderer.resolveWidgetFrameStyle(
            style = style,
            isEnabled = true,
            defaultCornerRadiusPixels = densityPixels(WIDGET_CORNER_RADIUS_DP).toFloat(),
        )
        return createMessagePanel().apply {
            background = dikcizStyleRenderer.createBackground(frameStyle)
            setPadding(
                frameStyle.padding.left,
                frameStyle.padding.top,
                frameStyle.padding.right,
                frameStyle.padding.bottom,
            )
        }
    }

    internal fun setEditingControlsEnabled(isEnabled: Boolean) {
        widgetContainer.isEnabled = isEnabled
    }

    internal fun standardPadding(): Int {
        return densityPixels(STANDARD_PADDING_DP)
    }

    internal fun densityPixels(dp: Int): Int {
        return LauncherDesignTokens.dpToPx(
            dp, resources.displayMetrics.density,
        )
    }

    /** Standard one-line tile label reserve (P2.1 baseline). */
    internal fun tileLabelReservePixels(): Int =
        LauncherDesignTokens.labelReservePx(
            labelSp = LauncherDesignTokens.metrics(
                LauncherSurface.HomeTile,
            ).labelSp,
            density = resources.displayMetrics.density,
            fontScale = resources.configuration.fontScale,
        )

    private fun pixelsToDP(pixels: Int): Int {
        return (pixels / resources.displayMetrics.density).roundToInt()
    }

    internal fun newPageID(): String {
        return "$PAGE_ID_PREFIX-${UUID.randomUUID()}"
    }

    internal fun newWidgetIDOrShowError(title: String): String? {
        val widgetID = newWidgetID(title)
        if (widgetID != null) {
            return widgetID
        }
        dikcizLogger.warn(
            EVENT_WIDGET_ID_GENERATION_REJECTED,
            mapOf(FIELD_REASON to REASON_WIDGET_ID_CAPACITY),
        )
        Toast.makeText(this, R.string.dikciz_widget_id_unavailable, Toast.LENGTH_LONG).show()
        return null
    }

    internal fun newWidgetID(title: String, configuration: HomeConfiguration? = homeConfiguration): String? {
        configuration ?: return null
        // P1.5 RB5: new IDs must not collide with healthy or
        // quarantined page/widget IDs.
        val usedIDs = configuration.pages
            .flatMap(HomePage::widgets)
            .mapTo(mutableSetOf(), HomeWidget::id)
        usedIDs += configuration.pages.map { it.id.lowercase() }
        usedIDs += configuration.quarantinedIds()
        val usedLowercase = usedIDs.mapTo(mutableSetOf()) {
            it.lowercase()
        }
        val slug = slugifyWidgetTitle(title)
        for (suffix in FIRST_WIDGET_ID_SUFFIX..MAXIMUM_WIDGET_ID_SUFFIX) {
            val candidate = suffixedWidgetID(
                slug = slug,
                suffix = suffix,
                maximumLength = configuration.limits.maxIdentifierCharacters,
            ) ?: return null
            if (candidate.lowercase() !in usedLowercase) {
                return candidate
            }
        }
        return null
    }

    private fun slugifyWidgetTitle(title: String): String {
        val normalizedTitle = Normalizer.normalize(title, Normalizer.Form.NFKD)
            .replace(COMBINING_MARKS_PATTERN, EMPTY_QUERY)
            .lowercase(Locale.ROOT)
        return normalizedTitle
            .replace(NON_WIDGET_ID_CHARACTER_PATTERN, WIDGET_ID_SEPARATOR)
            .trim(WIDGET_ID_SEPARATOR_CHARACTER)
            .ifEmpty { WIDGET_ID_FALLBACK_SLUG }
    }

    private fun suffixedWidgetID(
        slug: String,
        suffix: Int,
        maximumLength: Int,
    ): String? {
        val suffixText = "$WIDGET_ID_SEPARATOR$suffix"
        val maximumSlugLength = maximumLength - suffixText.length
        if (maximumSlugLength < MINIMUM_WIDGET_ID_SLUG_LENGTH) {
            return null
        }
        val prefix = slug.take(maximumSlugLength)
            .trimEnd(WIDGET_ID_SEPARATOR_CHARACTER)
            .ifEmpty { WIDGET_ID_FALLBACK_SLUG.take(maximumSlugLength) }
        return "$prefix$suffixText"
    }

    internal fun widgetReferenceLabel(page: HomePage, widget: HomeWidget): String {
        return getString(
            R.string.dikciz_widget_reference_label,
            widget.title,
            widget.id,
            page.referenceLocation(),
        )
    }

    @Suppress("DEPRECATION")
    internal class ConfigurationFileObserver(
        directory: File,
        private val onConfigurationChange: () -> Unit,
        private val ignoredPaths: Set<String> = emptySet(),
    ) : FileObserver(directory.absolutePath, CONFIGURATION_FILE_EVENTS) {
        override fun onEvent(event: Int, path: String?) {
            if (path == null || path in ignoredPaths) {
                return
            }
            onConfigurationChange()
        }
    }

    internal data class AppearanceEditorTarget(
        val semanticID: String,
        val scope: String,
        val pageID: String? = null,
        val widgetID: String? = null,
    ) {
        fun logFields(): Map<String, Any> = buildMap {
            put(FIELD_APPEARANCE_SCOPE, scope)
            pageID?.let { put(FIELD_SELECTED_PAGE_ID, it) }
            widgetID?.let { put(FIELD_WIDGET_ID, it) }
        }
    }

    internal enum class WidgetResizeFillAxis(
        val persistedValue: String,
        val semanticAction: String,
        val viewTag: String,
    ) {
        Width(
            persistedValue = "width",
            semanticAction = SEMANTIC_ACTION_RESIZE_FILL_WIDTH,
            viewTag = WIDGET_RESIZE_WIDTH_FILL_TAG,
        ),
        Height(
            persistedValue = "height",
            semanticAction = SEMANTIC_ACTION_RESIZE_FILL_HEIGHT,
            viewTag = WIDGET_RESIZE_HEIGHT_FILL_TAG,
        ),
        ;
    }

    internal sealed interface CommandSheetEntry {
        val icon: Drawable?
            get() = null

        fun label(activity: Activity): String

        fun matches(query: String): Boolean
    }

    internal data class ManagePageCommand(
        val page: HomePage,
    ) : CommandSheetEntry {
        override fun label(activity: Activity): String {
            return activity.getString(R.string.dikciz_command_manage_page, page.title)
        }

        override fun matches(query: String): Boolean {
            return DikcizAppCatalogue.matchesQuery(
                query,
                page.title,
                COMMAND_MANAGE_PAGE_KEYWORD,
            )
        }
    }

    internal data object SettingsCommand : CommandSheetEntry {
        override fun label(activity: Activity): String {
            return activity.getString(R.string.dikciz_command_settings)
        }

        override fun matches(query: String): Boolean {
            return DikcizAppCatalogue.matchesQuery(query, COMMAND_SETTINGS_KEYWORD)
        }
    }

    internal data class SelectPageCommand(
        val page: HomePage,
    ) : CommandSheetEntry {
        override fun label(activity: Activity): String {
            return activity.getString(R.string.dikciz_command_select_page, page.title)
        }

        override fun matches(query: String): Boolean {
            return DikcizAppCatalogue.matchesQuery(
                query,
                page.title,
                COMMAND_SELECT_PAGE_KEYWORD,
            )
        }
    }

    internal data class LaunchableAppCommand(
        val application: DikcizLaunchableApp,
        override val icon: Drawable?,
    ) : CommandSheetEntry {

        override fun label(activity: Activity): String = application.label

        override fun matches(query: String): Boolean {
            return DikcizAppCatalogue.matchesQuery(
                query,
                application.label,
                application.component.flattenToString(),
            )
        }
    }

    internal companion object {

        const val GROUP_ORDER_PREFERENCES = "frecency_group_order"
        const val APP_WIDGET_BIND_REQUEST_CODE = 2
        const val APP_WIDGET_CONFIGURATION_REQUEST_CODE = 3
        const val APP_WIDGET_RECONFIGURATION_REQUEST_CODE = 4
        const val AUTOMATION_LOCATION_PERMISSION_REQUEST_CODE = 5
        const val AUTOMATION_NOTIFICATION_PERMISSION_REQUEST_CODE = 6
        const val AUTOMATION_SENSOR_PERMISSION_REQUEST_CODE = 7
        const val AUTOMATION_BLUETOOTH_PERMISSION_REQUEST_CODE = 8
        const val AUTOMATION_CALENDAR_PERMISSION_REQUEST_CODE = 9
        const val AUTOMATION_CONTACTS_PERMISSION_REQUEST_CODE = 14
        const val AUTOMATION_PHONE_STATE_PERMISSION_REQUEST_CODE = 10
        const val AUTOMATION_SMS_PERMISSION_REQUEST_CODE = 11
        const val AUTOMATION_HEALTH_CONNECT_PERMISSION_REQUEST_CODE = 12
        const val AUTOMATION_DEVICE_ADMINISTRATION_REQUEST_CODE = 13
        const val FULL_DEVICE_ACCESS_PERMISSION_REQUEST_CODE = 15
        const val BRIDGE_TERMUX_PERMISSION_REQUEST_CODE = 16
        const val BRIDGE_TASKER_PERMISSION_REQUEST_CODE = 17
        const val APP_WIDGET_HOST_ID = 13_737
        const val APPEARANCE_SCOPE_WIDGET = "widget"
        const val CONFIGURATION_FILE_EVENTS = FileObserver.CLOSE_WRITE or
            FileObserver.CREATE or
            FileObserver.DELETE or
            FileObserver.MOVED_TO
        const val CONFIGURATION_RELOAD_DEBOUNCE_MS = 150L

        // Configuration changes that re-resolve colors, dimensions,
        // or text. Declared in the manifest configChanges so they
        // re-render in place instead of recreating the activity;
        // orientation and keyboard changes keep the retained
        // surface and are deliberately absent here.
        const val VISUAL_CONFIGURATION_CHANGE_MASK =
            ActivityInfo.CONFIG_UI_MODE or
                ActivityInfo.CONFIG_DENSITY or
                ActivityInfo.CONFIG_FONT_SCALE or
                ActivityInfo.CONFIG_LOCALE or
                ActivityInfo.CONFIG_LAYOUT_DIRECTION or
                ActivityInfo.CONFIG_COLOR_MODE or
                ActivityInfo.CONFIG_SCREEN_SIZE or
                ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or
                ActivityInfo.CONFIG_SCREEN_LAYOUT
        // FileObservers carry the instant reload path; this poll only backs
        // them up for writes the FUSE view misses, so 5s keeps the stat
        // scan off the home-return path without losing edits.
        const val CONFIGURATION_POLL_INTERVAL_MS = 5_000L
        const val CONTROL_BACKGROUND_POLL_INTERVAL_MS = 10_000L
        const val FINGERPRINT_ENTRY_SEPARATOR = "|"
        const val EVENT_ACTIVITY_CREATED = "activity_created"
        const val EVENT_ACTIVITY_STARTED = "activity_started"
        const val EVENT_ACTIVITY_STOPPED = "activity_stopped"
        const val EVENT_HOME_RETURN_FIRST_FRAME = "home_return_first_frame"
        const val EVENT_CONFIGURATION_CHANGED = "configuration_changed"
        const val EVENT_CONFIGURATION_SEEDED_FROM_PROCESS_CACHE =
            "configuration_seeded_from_process_cache"
        const val EVENT_CONFIGURATION_SEED_REJECTED =
            "configuration_seed_rejected"
        const val EVENT_TRIM_MEMORY = "trim_memory"
        const val EVENT_DEVICE_ACCESS_REQUEST_STARTED = "device_access_request_started"
        const val EVENT_DEVICE_ACCESS_REQUEST_UNAVAILABLE = "device_access_request_unavailable"
        const val EVENT_DEVICE_ACCESS_SETUP_OPENED = "device_access_setup_opened"
        const val EVENT_AUTOMATION_APP_LAUNCHED = "automation_app_launch_requested"
        const val EVENT_ACCESSIBILITY_ACTION_COMPLETED = "accessibility_action_completed"
        const val EVENT_ACCESSIBILITY_ACTION_REJECTED = "accessibility_action_rejected"
        const val EVENT_ACCESSIBILITY_SNAPSHOT_REJECTED = "accessibility_snapshot_rejected"
        const val EVENT_AUTOMATION_CONFIGURATION_READ_REJECTED = "automation_configuration_read_rejected"
        const val EVENT_AUTOMATION_CONFIGURATION_REPLACED = "automation_configuration_replaced"
        const val EVENT_AUTOMATION_CONFIGURATION_REPLACE_REJECTED = "automation_configuration_replace_rejected"
        const val EVENT_AUTOMATION_INTENT_DISPATCHED = "automation_intent_dispatched"
        const val EVENT_AUTOMATION_INTENT_REJECTED = "automation_intent_rejected"
        const val EVENT_AUTOMATION_HEALTH_CONNECT_PERMISSION_REJECTED =
            "automation_health_connect_permission_rejected"
        const val EVENT_AUTOMATION_DEVICE_ADMINISTRATION_REQUEST_REJECTED =
            "automation_device_administration_request_rejected"
        const val EVENT_AUTOMATION_LONG_PRESSED = "automation_long_pressed"
        const val EVENT_AUTOMATION_SERVICE_START_REJECTED = "automation_service_start_rejected"
        const val EVENT_AUTOMATION_SERVICE_STOP_FALLBACK = "automation_service_stop_fallback"
        const val EVENT_AUTOMATION_SERVICE_SYNC_REQUESTED = "automation_service_sync_requested"
        const val EVENT_AUTOMATION_SCROLLED = "automation_scrolled"
        const val EVENT_AUTOMATION_SCROLLED_TO = "automation_scrolled_to"
        const val EVENT_AUTOMATION_TAPPED = "automation_tapped"
        const val EVENT_AUTOMATION_TEXT_SET = "automation_text_set"
        const val EVENT_AUTOMATION_UI_RENDERED = DikcizAutomationControlPlane.EVENT_UI_RENDERED
        const val EVENT_AUTOMATION_SHELL_COMPLETED = "automation_shell_completed"
        const val EVENT_AUTOMATION_SHELL_FAILED = "automation_shell_failed"
        const val EVENT_AUTOMATION_SHELL_REJECTED = "automation_shell_rejected"
        const val EVENT_AUTOMATION_SHELL_STARTED = "automation_shell_started"
        const val EVENT_APP_CATALOGUE_LOADED = "app_catalogue_loaded"
        const val EVENT_APP_CATALOGUE_LOAD_REJECTED = "app_catalogue_load_rejected"
        const val EVENT_APP_GROUP_CREATED = "app_group_created"
        const val EVENT_APP_GROUP_EDITED = "app_group_edited"
        const val EVENT_APP_SHORTCUT_CREATED = "app_shortcut_created"
        const val EVENT_APP_SHORTCUT_ICON_UNAVAILABLE = "app_shortcut_icon_unavailable"
        const val EVENT_APP_SHORTCUT_REJECTED = "app_shortcut_rejected"
        const val EVENT_APP_SHORTCUT_RETARGETED = "app_shortcut_retargeted"
        const val EVENT_APP_WIDGET_EDITED = "app_widget_edited"
        const val EVENT_APPEARANCE_EDITOR_OPENED = "appearance_editor_opened"
        const val EVENT_APPEARANCE_RESET = "appearance_reset"
        const val EVENT_APPEARANCE_SAVE_REJECTED = "appearance_save_rejected"
        const val EVENT_APPEARANCE_SAVED = "appearance_saved"
        const val EVENT_COMMAND_SHEET_FILTERED = "command_sheet_filtered"
        const val EVENT_COMMAND_SHEET_OPENED = "command_sheet_opened"
        const val EVENT_CONFIGURATION_FILE_CHANGED = "configuration_file_changed"
        const val EVENT_CONFIGURATION_ASSETS_RELOADED = "configuration_assets_reloaded"
        const val EVENT_CONFIGURATION_OBSERVER_ALREADY_RUNNING = "configuration_observer_already_running"
        const val EVENT_CONFIGURATION_OBSERVER_STARTED = "configuration_observer_started"
        const val EVENT_CONFIGURATION_OBSERVER_STOPPED = "configuration_observer_stopped"
        const val EVENT_CONFIGURATION_RELOAD_COMPLETED = "configuration_reload_completed"
        const val EVENT_CONFIGURATION_RELOAD_REJECTED = "configuration_reload_rejected"
        const val EVENT_CONFIGURATION_RELOAD_STARTED = "configuration_reload_started"
        const val EVENT_CONFIGURATION_RUNTIME_STATE_APPLIED = "configuration_runtime_state_applied"
        const val EVENT_CONFIGURATION_RELOAD_UNCHANGED = "configuration_reload_unchanged"
        const val EVENT_CONFIGURATION_SAVE_COMPLETED = "configuration_save_completed"
        const val EVENT_CONFIGURATION_SAVE_FAILED = "configuration_save_failed"
        const val EVENT_CONFIGURATION_SAVE_STARTED = "configuration_save_started"
        const val EVENT_CONFIGURATION_RESET_COMPLETED = "configuration_reset_completed"
        const val EVENT_CONFIGURATION_RESET_FAILED = "configuration_reset_failed"
        const val EVENT_CONFIGURATION_RESET_SOURCE_UNAVAILABLE = "configuration_reset_source_unavailable"
        const val EVENT_CONFIGURATION_RESET_STARTED = "configuration_reset_started"
        const val EVENT_EXPLICIT_APP_LAUNCH_REJECTED = "explicit_app_launch_rejected"
        const val EVENT_EXPLICIT_APP_LAUNCH_STARTED = "explicit_app_launch_started"
        const val EVENT_EXPLICIT_APP_LAUNCH_FAILED = "explicit_app_launch_failed"
        const val EVENT_FONT_FALLBACK = "font_fallback"
        const val EVENT_HOME_RENDERED = "home_rendered"
        const val EVENT_HOME_PAGE_CHANGED = "home_page_changed"
        const val EVENT_HOME_PAGE_SET_SKIPPED = "home_page_set_skipped"
        const val EVENT_HTML_WIDGET_CREATED = "html_widget_created"
        const val EVENT_HTML_WIDGET_CONTENT_FIT_APPLIED = "html_widget_content_fit_applied"
        const val EVENT_HTML_WIDGET_CONTENT_FIT_REQUESTED = "html_widget_content_fit_requested"
        const val EVENT_HTML_WIDGET_EDITED = "html_widget_edited"
        const val EVENT_HTML_WIDGET_LIBRARY_REJECTED = "html_widget_library_rejected"
        const val EVENT_HTML_WIDGET_LIBRARY_SAVED = "html_widget_library_saved"
        const val EVENT_HTML_WIDGET_LIBRARY_SAVE_REJECTED = "html_widget_library_save_rejected"
        const val EVENT_HTML_WIDGET_PREVIEW_OPENED = "html_widget_preview_opened"
        const val EVENT_HTML_WIDGET_RENDERER_RECOVERED = "html_widget_renderer_recovered"
        const val EVENT_LAUNCHER_BACKGROUND_RENDERED = "launcher_background_rendered"
        const val EVENT_LAUNCHER_WALLPAPER_FALLBACK = "launcher_wallpaper_fallback"
        const val EVENT_PAGE_INDICATOR_INTERACTION = "page_indicator_interaction"
        const val EVENT_PAGE_CREATED = "page_created"
        const val EVENT_PAGE_CREATION_REJECTED = "page_creation_rejected"
        const val EVENT_PAGE_DELETED = "page_deleted"
        const val EVENT_PAGE_DELETION_REJECTED = "page_deletion_rejected"
        const val EVENT_PAGE_LOCK_CHANGED = "page_lock_changed"
        const val EVENT_PAGE_MENU_OPENED = "page_menu_opened"
        const val EVENT_PAGE_MOVED = "page_moved"
        const val EVENT_PAGE_MOVE_REJECTED = "page_move_rejected"
        const val EVENT_PAGE_RENAMED = "page_renamed"
        const val EVENT_PAGE_SELECTED = "page_selected"
        const val EVENT_PAGE_SELECTION_STARTED = "page_selection_started"
        const val EVENT_PAGE_SELECTION_REJECTED = "page_selection_rejected"
        const val EVENT_PROVIDER_WIDGET_CREATED = "provider_widget_created"
        const val EVENT_PROVIDER_WIDGET_EDITED = "provider_widget_edited"
        const val EVENT_PROVIDER_WIDGET_CREATION_FAILED = "provider_widget_creation_failed"
        const val EVENT_PROVIDER_WIDGET_HOST_CREATED = "provider_widget_host_created"
        const val EVENT_PROVIDER_WIDGET_IDS_REMOVED = "provider_widget_ids_removed"
        const val EVENT_PROVIDER_WIDGET_SIZE_REPORTED = "provider_widget_size_reported"
        const val EVENT_PROVIDER_WIDGET_UNAVAILABLE = "provider_widget_unavailable"
        const val EVENT_PROVIDER_WIDGET_RECONFIGURATION_COMPLETED = "provider_widget_reconfiguration_completed"
        const val EVENT_PROVIDER_WIDGET_RECONFIGURATION_FAILED = "provider_widget_reconfiguration_failed"
        const val EVENT_PROVIDER_WIDGET_RECONFIGURATION_REJECTED = "provider_widget_reconfiguration_rejected"
        const val EVENT_PROVIDER_WIDGET_RECONFIGURATION_REQUESTED = "provider_widget_reconfiguration_requested"
        const val EVENT_STORAGE_ACCESS_UNAVAILABLE = "storage_access_unavailable"
        const val EVENT_STORAGE_SETTINGS_OPENED = "storage_settings_opened"
        const val EVENT_STORAGE_SETTINGS_LAUNCH_FAILED = "storage_settings_launch_failed"
        const val EVENT_SAFE_MODE_LAUNCH_REQUESTED = "safe_mode_launch_requested"
        const val EVENT_SAFE_MODE_MUTATION_REJECTED = "safe_mode_mutation_rejected"
        const val EVENT_LAST_GOOD_MUTATION_REJECTED = "last_good_mutation_rejected"
        const val EVENT_SAFE_MODE_RENDERED = "safe_mode_rendered"
        const val EVENT_SETTINGS_OPENED = "settings_opened"
        const val EVENT_SETTINGS_PAGES_SAVED = "settings_pages_saved"
        const val EVENT_THEME_APPLIED = "theme_applied"
        const val EVENT_THEME_APPLY_REJECTED = "theme_apply_rejected"
        const val EVENT_THEME_CATALOGUE_LOADED = "theme_catalogue_loaded"
        const val EVENT_THEME_CATALOGUE_LOAD_FAILED = "theme_catalogue_load_failed"
        const val EVENT_THEME_CATALOGUE_REJECTED = "theme_catalogue_rejected"
        const val EVENT_WIDGET_BIND_APPROVAL_REQUESTED = "widget_bind_approval_requested"
        const val EVENT_WIDGET_BIND_FAILED = "widget_bind_failed"
        const val EVENT_WIDGET_BIND_REJECTED = "widget_bind_rejected"
        const val EVENT_WIDGET_CONFIGURATION_FAILED = "widget_configuration_failed"
        const val EVENT_WIDGET_CONFIGURATION_REJECTED = "widget_configuration_rejected"
        const val EVENT_WIDGET_CONFIGURATION_REQUESTED = "widget_configuration_requested"
        const val EVENT_WIDGET_DELETED = "widget_deleted"
        const val LOCAL_HTML_COMMAND_OWNER_PREFIX = "htmlWidget:"
        const val EVENT_WIDGET_DELETION_REJECTED = "widget_deletion_rejected"
        const val EVENT_WIDGET_ID_GENERATION_REJECTED = "widget_id_generation_rejected"
        const val EVENT_PAGE_GRID_REJECTED = "page_grid_rejected"
        const val EVENT_PAGE_GRID_SAVED = "page_grid_saved"
        const val EVENT_WIDGET_INSERTED = "widget_inserted"
        const val EVENT_WIDGET_INSERTION_REJECTED = "widget_insertion_rejected"
        const val EVENT_WIDGET_MOVE_REJECTED = "widget_move_rejected"
        const val EVENT_WIDGET_MOVE_CANCELLED = "widget_move_cancelled"
        const val EVENT_WIDGET_MOVE_POINTER_UPDATED = "widget_move_pointer_updated"
        const val EVENT_WIDGET_MOVE_STARTED = "widget_move_started"
        const val EVENT_WIDGET_MOVED = "widget_moved"
        const val EVENT_WIDGET_CELLS_SWAPPED = "widget_cells_swapped"
        const val EVENT_APP_GROUP_MEMBER_ADDED = "app_group_member_added"
        const val EVENT_APP_GROUP_MEMBER_MOVED = "app_group_member_moved"
        const val EVENT_APP_GROUP_MEMBER_REMOVED = "app_group_member_removed"
        const val EVENT_APP_GROUP_COLLAPSED = "app_group_collapsed"
        const val EVENT_WIDGET_EDIT_ACTIONS_SHOWN = "widget_edit_actions_shown"
        const val EVENT_WIDGET_LOCK_CHANGED = "widget_lock_changed"
        const val EVENT_WIDGET_LOCKS_SAVED = "widget_locks_saved"
        const val EVENT_WIDGET_PICKER_OPENED = "widget_picker_opened"
        const val EVENT_WIDGET_PICKER_PAGE_FULL = "widget_picker_page_full"
        const val EVENT_WIDGET_RESIZE_FILLED = "widget_resize_filled"
        const val EVENT_WIDGET_RESIZE_CANCELLED = "widget_resize_cancelled"
        const val EVENT_WIDGET_RESIZE_HANDLE_SELECTED = "widget_resize_handle_selected"
        const val EVENT_WIDGET_RESIZE_POINTER_UPDATED = "widget_resize_pointer_updated"
        const val EVENT_WIDGET_RESIZE_REJECTED = "widget_resize_rejected"
        const val EVENT_WIDGET_RESIZE_SAVE_REJECTED = "widget_resize_save_rejected"
        const val EVENT_WIDGET_RESIZE_STARTED = "widget_resize_started"
        const val EVENT_WIDGET_RESIZED = "widget_resized"
        const val FIELD_ACTION = "action"
        const val FIELD_APPEARANCE_SCOPE = "appearance_scope"
        const val FIELD_ARCHIVE_NAME = "archive_name"
        const val FIELD_CHECKED = "checked"
        const val FIELD_CHANGED_WIDGET_COUNT = "changed_widget_count"
        const val FIELD_COMMAND_TYPE = "command_type"
        const val FIELD_OUTCOME = "outcome"
        const val FIELD_COMMAND_LENGTH = "command_length"
        const val FIELD_COMPONENT_COUNT = "component_count"
        const val FIELD_COLUMN = "column"
        const val FIELD_COLUMN_SPAN = "column_span"
        const val FIELD_COMPONENT_PACKAGE = "component_package"
        const val FIELD_DURATION_MILLISECONDS = "duration_milliseconds"
        const val FIELD_DEVICE_ACCESS_GRANTED_COUNT = "device_access_granted_count"
        const val FIELD_DEVICE_ACCESS_REQUIREMENT = "device_access_requirement"
        const val FIELD_DEVICE_ACCESS_REQUIREMENT_COUNT = "device_access_requirement_count"
        const val FIELD_DISPLAY_STYLE = "display_style"
        const val FIELD_ENTRY_COUNT = "entry_count"
        const val FIELD_USAGE_AVAILABLE = "usage_available"
        const val FIELD_ERROR_CLASS = "error_class"
        const val FIELD_ERROR_SUMMARY = "error_summary"
        const val FIELD_DELTA_Y = "delta_y"
        const val FIELD_FATAL_ON_FAILURE = "fatal_on_failure"
        const val FIELD_FONT_ID = "font_id"
        const val FIELD_FONT_SOURCE = "font_source"
        const val FIELD_FROM_PAGE_INDEX = "from_page_index"
        const val FIELD_FROM_WIDGET_INDEX = "from_widget_index"
        const val FIELD_HEIGHT_DP = "height_dp"
        const val FIELD_HOME_PAGE_ID = "home_page_id"
        const val FIELD_EXIT_CODE = "exit_code"
        const val FIELD_INTENT_TYPE = "intent_type"
        const val FIELD_INSERTION_INDEX = "insertion_index"
        const val FIELD_INSERTION_TARGET = "insertion_target"
        const val FIELD_IS_LOCKED = "is_locked"
        const val FIELD_OUTPUT_TRUNCATED = "output_truncated"
        const val FIELD_APP_GROUP_MEMBER_COUNT = "app_group_member_count"
        const val FIELD_TARGET_WIDGET_ID = "target_widget_id"
        const val FIELD_PAGE_COUNT = "page_count"
        const val FIELD_PAGE_AXIS = "page_axis"
        const val FIELD_PAGE_COLUMN = "page_column"
        const val FIELD_PAGE_DIRECTION = "page_direction"
        const val FIELD_PAGE_INSERTION_SIDE = "page_insertion_side"
        const val FIELD_PAGE_ROW = "page_row"
        const val FIELD_PAGE_ID = "page_id"
        const val FIELD_POPUP_PLACEMENT = "popup_placement"
        const val FIELD_SETTING = "setting"
        const val FIELD_REASON = "reason"
        const val FIELD_REPLACED = "replaced"
        const val FIELD_RESULT_COUNT = "result_count"
        const val FIELD_RAW_X = "raw_x"
        const val FIELD_ROOT_REQUESTED = "root_requested"
        const val FIELD_ROW = "row"
        const val FIELD_ROW_SPAN = "row_span"
        const val FIELD_RAW_Y = "raw_y"
        const val FIELD_REMOVED_WIDGET_COUNT = "removed_widget_count"
        const val FIELD_RESIZE_HANDLE = "resize_handle"
        const val FIELD_RESIZE_FILL_AXIS = "resize_fill_axis"
        const val FIELD_SCROLL_X = "scroll_x"
        const val FIELD_TEXT = "text"
        const val FIELD_SAFE_MODE = "safe_mode"
        const val FIELD_STOPPED_MILLISECONDS = "stopped_ms"
        const val FIELD_START_TO_FRAME_MILLISECONDS = "start_to_frame_ms"
        const val FIELD_TRIM_COUNT_SINCE_STOP = "trim_count_since_stop"
        const val FIELD_MAX_TRIM_LEVEL_SINCE_STOP = "max_trim_level_since_stop"
        const val FIELD_SELECTED_IS_HOME = "selected_is_home"
        const val FIELD_RECREATED = "recreated"
        const val FIELD_SEEDED_FROM_PROCESS_CACHE =
            "seeded_from_process_cache"
        const val FIELD_INITIAL_LOAD_MILLISECONDS = "initial_load_ms"
        const val FIELD_CHANGE_MASK = "change_mask"
        const val FIELD_RENDERED = "rendered"
        const val FIELD_FINGERPRINTS_KNOWN = "fingerprints_known"
        const val FIELD_TRIM_LEVEL = "trim_level"
        const val FIELD_TRIM_ACTION = "trim_action"
        const val FIELD_ACTIVITY_STARTED = "activity_started"
        const val FIELD_SELECTED_PAGE_INDEX = "selected_page_index"
        const val FIELD_SELECTED_PAGE_ID = "selected_page_id"
        const val FIELD_SEMANTIC_ID = "semantic_id"
        const val FIELD_REJECTED_THEME_COUNT = "rejected_theme_count"
        const val FIELD_THEME_COUNT = "theme_count"
        const val FIELD_THEME_ID = "theme_id"
        const val FIELD_THEME_STATE = "theme_state"
        const val FIELD_TASK_COUNT = "task_count"
        const val FIELD_TO_PAGE_INDEX = "to_page_index"
        const val FIELD_TO_WIDGET_INDEX = "to_widget_index"
        const val FIELD_WIDGET_COUNT = "widget_count"
        const val FIELD_EVICTED_COUNT = "evicted_count"
        const val FIELD_WIDGET_ID = "widget_id"
        const val FIELD_WIDGET_PACKAGE_ID = "widget_package_id"
        const val FIELD_WIDTH_DP = "width_dp"
        const val FIELD_X_DP = "x_dp"
        const val FIELD_Y_DP = "y_dp"
        const val DISABLED_WIDGET_ALPHA = 0.55F
        const val DISABLED_WIDGET_TEXT_SIZE_SP = 12F
        const val EMPTY_HTML_WIDGET_RESOURCE_VALUE = 0
        const val ENABLED_WIDGET_ALPHA = 1F
        const val FULL_LAYOUT_WEIGHT = 1F
        const val EXTRA_SAFE_MODE = "org.fossify.home.dikciz.extra.SAFE_MODE"
        const val FIRST_WIDGET_INDEX = 0
        const val FIRST_WIDGET_ID_SUFFIX = 1
        const val DIMENSION_DIVISOR = 2
        const val LOCATION_COMPONENT_COUNT = 2
        const val LOCATION_X = 0
        const val LOCATION_Y = 1
        const val MINIMUM_PAGE_COUNT = 1
        const val INITIAL_WALLPAPER_SAMPLE_SIZE = 1
        const val MAXIMUM_WALLPAPER_DECODE_DIMENSION_PIXELS = 2_048
        const val MAXIMUM_WALLPAPER_DIMENSION_PIXELS = 8_192
        const val NO_REJECTED_THEMES = 0
        const val MAXIMUM_AUTOMATION_NODE_TEXT_CHARACTERS = 4_096
        const val MAXIMUM_AUTOMATION_SCREENSHOT_BYTES = 4 * 1024 * 1024
        const val MAXIMUM_AUTOMATION_SCREENSHOT_EDGE = 1_024
        const val MAXIMUM_PROVIDER_AUTOMATION_DEPTH = 12
        const val MAXIMUM_PROVIDER_AUTOMATION_NODE_COUNT = 128
        const val MAXIMUM_PROVIDER_AUTOMATION_RENDER_TOKEN = Long.MAX_VALUE
        const val MAXIMUM_WIDGET_ID_SUFFIX = 1_000_000
        const val NO_LAYOUT_SIZE = 0
        const val NO_PADDING = 0
        const val NO_DRAWABLE = 0
        const val POPUP_PLACEMENT_ABOVE = "above"
        const val POPUP_PLACEMENT_BELOW = "below"
        const val NO_DIMENSION = 0
        const val NO_APP_WIDGET_INTENT_FLAGS = 0
        const val NO_ELEVATION = 0F
        const val NO_SCALE_CHANGE = 1F
        const val SCREEN_LOCATION_VALUES = 2
        const val SCREEN_LOCATION_X = 0
        const val SCREEN_LOCATION_Y = 1
        const val WIDGET_COMBINE_TARGET_SCALE = 1.12F
        const val WIDGET_COMBINE_HOVER_MILLISECONDS = 350L
        const val WIDGET_FEEDBACK_DURATION_MILLISECONDS = 120L
        const val PAGE_TRANSITION_DURATION_MILLISECONDS = 220L
        const val NO_WIDGET_LOCK_CHANGES = 0
        const val HTML_WIDGET_PREVIEW_DOCUMENT = "preview.html"
        const val HTML_WIDGET_PREVIEW_MIME = "text/html"
        const val HTML_WIDGET_PREVIEW_CHARSET = "UTF-8"
        const val HTML_DOM_PATCH_TIMEOUT_MILLISECONDS = 2_000L
        const val NO_TRANSLATION_X = 0F
        const val NO_TRANSLATION_Y = 0F
        const val EMPTY_PAGE_INSERTION_INDEX = 0
        const val FIRST_CELL_ADDRESS = 1
        const val HTML_WIDGET_EDITOR_BORDER_WIDTH_DP = 1
        const val HTML_WIDGET_EDITOR_CORNER_RADIUS_DP = 8
        const val HTML_WIDGET_EDITOR_HORIZONTAL_PADDING_DP = 12
        const val HTML_WIDGET_EDITOR_VERTICAL_PADDING_DP = 8
        const val FIRST_CELL_INDEX = 0
        const val NEXT_CELL_EDGE = 1
        const val EMPTY_PAGE_VIEWPORT_SIZE = 0
        const val EMPTY_PAGE_MINIMUM_HEIGHT_DP = 240
        const val EMPTY_PROVIDER_AUTOMATION_PATH = ""
        const val INITIAL_PROVIDER_AUTOMATION_RENDER_TOKEN = 0L
        const val PROVIDER_AUTOMATION_RENDER_TOKEN_INCREMENT = 1L
        const val EMPTY_QUERY = ""
        const val ASSISTANT_PACKAGE = "com.facebook.aura"
        const val DRAWER_SOURCE_CONTROL = "launcher_control"
        const val DRAWER_SOURCE_GESTURE = "home_gesture"
        const val MAXIMUM_APP_CATALOGUE_ENTRIES = 512
        const val MAXIMUM_CATALOGUE_FILES = 512
        const val EVENT_PAGE_MANAGED = "page_managed"
        const val EVENT_WIDGET_MANAGED = "widget_managed"
        const val MAXIMUM_APP_LABEL_CHARACTERS = 128
        const val KEY_APPS = "apps"
        const val KEY_COMPONENT = "component"
        const val KEY_DESTRUCTIVE = "destructive"
        const val KEY_ENTRY_COUNT = "entryCount"
        const val KEY_ACTION_ID = "id"
        const val KEY_LABEL = "label"
        const val KEY_PACKAGE_NAME = "packageName"
        const val KEY_ROOT_REQUIRED = "rootRequired"
        const val KEY_TRUNCATED = "truncated"
        const val FIELD_SOURCE = "source"
        const val EVENT_APP_CATALOGUE_PROJECTED = "app_catalogue_projected"
        const val EVENT_AUTOMATION_SETUP_OPENED = "automation_setup_opened"
        const val KEY_OPENED = "opened"
        const val EVENT_APP_DRAWER_CLOSED = "app_drawer_closed"
        const val EVENT_APP_DRAWER_FILTERED = "app_drawer_filtered"
        const val EVENT_APP_DRAWER_OPENED = "app_drawer_opened"
        const val EVENT_APP_ACTION_ROOT_REQUIRED = "app_action_root_required"
        const val EVENT_LAUNCHER_CONTROL_ACTION = "launcher_control_action"
        const val EVENT_LAUNCHER_CONTROL_OPENED = "launcher_control_opened"
        const val EVENT_PAGE_SEARCH_OPENED = "page_search_opened"
        const val EVENT_DOCK_REFRESHED = "dock_refreshed"
        const val EVENT_CONTROL_KEEPALIVE_DISABLED = "control_keepalive_disabled"
        const val EVENT_CONTROL_KEEPALIVE_CHANGED = "control_keepalive_changed"
        const val FIELD_KEEPALIVE_ENABLED = "keepalive_enabled"
        const val KEY_KEEPALIVE_ENABLED = "keepaliveEnabled"
        const val KEY_KEEPALIVE_RUNNING = "keepaliveRunning"
        const val KEY_LISTENERS_RUNNING = "listenersRunning"
        const val EVENT_CONTROL_PLANE_REBIND = "control_plane_rebind"
        const val EVENT_CONTROL_PLANE_SERVICE_START_FAILED = "control_plane_service_start_failed"
        const val REASON_ACCEPT_FAILURE = "accept_failure"
        const val REASON_LISTENER_UNHEALTHY = "listener_unhealthy"
        const val REASON_TSNET_MCP_BACKEND_DEAD =
            "tsnet_mcp_backend_dead"
        const val REASON_ADDRESS_RETURNED = "address_returned"
        const val REASON_MANUAL_HEAL = "manual_heal"
        const val CONTROL_PLANE_HEALTH_GRACE_MILLISECONDS = 5_000L
        const val CONTROL_PLANE_HEAL_MINIMUM_INTERVAL_MILLISECONDS = 30_000L
        const val REMOTE_AUTH_RESTART_DELAY_MILLISECONDS = 750L
        const val EVENT_CHROME_SAVED = "chrome_saved"
        const val EVENT_FRECENCY_SAVED = "frecency_saved"
        const val FIELD_DOCK_MODE = "dock_mode"
        const val FIELD_PAGE_INDICATOR_MODE = "page_indicator_mode"
        const val KEY_DOWNGRADE_WARNING = "downgradeWarning"
        const val EVENT_WIDGET_MOVE_ARMED = "widget_move_armed"
        const val MESSAGE_UNSUPPORTED_APP_ACTION = "app action is unsupported"
        const val SEMANTIC_ACTION_MOVE = "move"
        const val SEMANTIC_APP_ACTION_PREFIX = "app-action:"
        const val SEMANTIC_APP_ACTION_CONFIRM = "app-action:confirm"
        const val SEMANTIC_APP_ACTION_ROOT_APP_INFO = "app-action:root-app-info"
        const val SEMANTIC_DRAWER = "drawer"
        const val SEMANTIC_DRAWER_APP_PREFIX = "drawer:app:"
        const val SEMANTIC_DRAWER_APP_ACTIONS_PREFIX = "drawer:app-actions:"
        const val SEMANTIC_DRAWER_CLOSE = "drawer:close"
        const val SEMANTIC_DRAWER_EMPTY = "drawer:empty"
        const val SEMANTIC_DRAWER_SEARCH = "drawer:search"
        const val SEMANTIC_APP_GROUP_MEMBER_SEPARATOR = ":member:"
        const val SEMANTIC_LAUNCHER_CONTROL = "launcher:controls"
        const val SEMANTIC_LAUNCHER_CONTROL_PREFIX = "launcher:controls:"
        const val SEMANTIC_PAGE_SEARCH = "launcher:page-search"
        const val SEMANTIC_ANDROID_APPS = "launcher:android-apps"
        const val SEMANTIC_ASSISTANT = "launcher:assistant"
        const val SEMANTIC_CHROME_APP_PREFIX = "launcher:chrome:app:"
        const val SEMANTIC_DOCK = "launcher:dock"
        const val SEMANTIC_SUGGESTIONS = "launcher:suggestions"
        const val SEMANTIC_CATEGORIES = "launcher:categories"
        const val SEMANTIC_SUGGESTION_PREFIX = "launcher:suggestion:"
        const val SEMANTIC_DRAWER_SUGGESTIONS =
            "launcher:drawerSuggestions"
        const val SEMANTIC_DRAWER_SUGGESTION_PREFIX =
            "launcher:drawerSuggestion:"
        const val MAXIMUM_DOCK_CANDIDATE_OVERSCAN = 32
        const val SUGGESTION_ICON_SIZE_DP = 40
        const val CHROME_GLYPH_SIZE_DP = 16
        const val CHROME_ASSISTANT_GLYPH_SIZE_DP = 20
        const val CHROME_APP_ICON_SIZE_DP = 28
        const val NO_PACKAGE_FLAGS = 0
        const val GROUP_MEMBER_CACHE_SEPARATOR = "\u0000"
        const val SEMANTIC_PAGE_SEARCH_PREFIX = "launcher:page-search:"
        const val SEMANTIC_PAGE_SEARCH_QUERY = "launcher:page-search:query"
        const val SEMANTIC_PAGE_SEARCH_EMPTY = "launcher:page-search:empty"
        const val SEMANTIC_PAGE_SEARCH_PAGE_PREFIX = "launcher:page-search:page:"
        const val APP_SHORTCUT_BUTTON_ICON_GAP_DP = 8
        val APP_SHORTCUT_ICON_LABEL_GAP_DP: Int =
            LauncherDesignTokens.metrics(
                LauncherSurface.HomeTile,
            ).iconLabelGapDp
        val APP_SHORTCUT_ICON_MAXIMUM_DP: Int =
            LauncherDesignTokens.metrics(
                LauncherSurface.HomeTile,
            ).iconDp
        const val MINIMUM_PAGES_FOR_RAIL = 2
        const val PAGE_INDICATOR_THICKNESS_DP = 48
        const val COMPACT_PAGE_INDICATOR_THICKNESS_DP = 32
        const val PAGE_INDICATOR_AUTO_HIDE_DELAY_MILLISECONDS = 1_800L
        const val PAGE_INDICATOR_FADE_MILLISECONDS = 250L
        const val NO_WEIGHT = 0f
        const val FULL_WEIGHT = 1f
        const val NO_SIZE = 0
        val APP_GROUP_ICON_SIZE_DP: Int =
            LauncherDesignTokens.metrics(
                LauncherSurface.GroupMini,
            ).iconDp
        const val APP_GROUP_PREVIEW_SIZE_DP = 50
        const val APP_GROUP_MEMBER_SIZE_DP = 76
        const val APP_GROUP_MEMBER_GAP_DP = 4
        const val APP_GROUP_MEMBER_LABEL_LINES = 2
        val APP_TILE_LABEL_LINES: Int =
            LauncherDesignTokens.metrics(
                LauncherSurface.HomeTile,
            ).labelLines
        const val APP_GROUP_PANEL_MARGIN_DP = 8
        const val APP_GROUP_PANEL_MINIMUM_WIDTH_DP = 216
        const val APP_GROUP_PANEL_OPEN_SCALE = 0.82f
        const val APP_GROUP_PANEL_ANIMATION_MS = 200L
        const val SINGLE_APP_GROUP_MEMBER = 1
        const val APP_GROUP_PREVIEW_COLUMNS = 2
        const val COMMAND_SHEET_APP_ICON_GAP_DP = 8
        const val COMMAND_SHEET_APP_ICON_SIZE_DP = 32
        const val PAGE_ID_PREFIX = "page"
        const val TRANSPARENT_OPACITY = 0F
        const val REASON_ACTIVITY_UNAVAILABLE = "activity_unavailable"
        const val REASON_COMPONENT_TOO_LONG = "component_too_long"
        const val REASON_EMPTY_APP_LABEL = "empty_app_label"
        const val REASON_LAST_PAGE = "last_page"
        const val REASON_MAXIMUM_PAGE_COUNT = "maximum_page_count"
        const val REASON_PAGE_LOCKED = "page_locked"
        const val REASON_PAGE_NOT_EMPTY = "page_not_empty"
        const val REASON_GRID_VALUE_OUT_OF_RANGE = "grid_value_out_of_range"
        const val REASON_PAGE_NOT_FOUND = "page_not_found"
        const val REASON_DRAG_START_FAILED = "drag_start_failed"
        const val REASON_PROVIDER_CONFIGURATION_UNAVAILABLE = "provider_configuration_unavailable"
        const val REASON_MOVE_TARGET_UNAVAILABLE = "move_target_unavailable"
        const val REASON_WIDGET_NOT_TOP_LEVEL = "widget_not_top_level"
        const val REASON_WIDGET_ID_CAPACITY = "widget_id_capacity"
        const val REASON_WALLPAPER_UNAVAILABLE = "wallpaper_unavailable"
        const val OUTCOME_HTML_RENDERER_CRASH_REQUESTED = "crash_requested"
        const val SCROLL_X_ORIGIN = 0
        const val SCROLL_Y_ORIGIN = 0
        const val SETTINGS_TITLE_WEIGHT = 1F
        const val WIDGET_EDIT_ACTION_WEIGHT = 1F
        const val WIDGET_EDIT_MINIMUM_WIDTH_DP = 240
        const val WIDGET_EDIT_CORNER_RADIUS_DP = 16
        const val SCALE_SCREENSHOT_FILTER = true
        const val PAGE_CONTENT_EDGE_INSET_DP = 1
        const val PANEL_ROUTE_GAP_DP = 8
        const val PANEL_ROUTE_HEIGHT_DP = 56
        const val SETTINGS_HEADING_TOP_PADDING_DP = 20
        const val SETTINGS_HEADING_BOTTOM_PADDING_DP = 6
        const val SETTINGS_NAV_ROW_VERTICAL_PADDING_DP = 10
        const val SETTINGS_NAV_SUBTITLE_SCALE = 0.82F
        const val PANEL_ROUTE_HORIZONTAL_PADDING_DP = 16
        const val PANEL_ROUTE_ICON_GAP_DP = 16
        const val PANEL_ROUTE_TEXT_SIZE_SP = 16F
        const val PANEL_SUBTITLE_GAP_DP = 12
        const val PAGE_CACHE_MAXIMUM_COUNT = 5
        const val PAGE_CACHE_NEIGHBOR_OFFSET = 1
        const val STANDARD_PADDING_DP = 12
        const val HTML_WIDGET_SOURCE_MINIMUM_LINES = 6
        const val HTML_WIDGET_SOURCE_MAXIMUM_LINES = 12
        const val HTML_WIDGET_STATE_MINIMUM_LINES = 3
        const val WIDGET_CORNER_RADIUS_DP = 12
        const val WIDGET_EDGE_STRIP_DP = 20
        const val WIDGET_BORDER_WIDTH_DP = 1
        const val MINIMUM_WIDGET_ID_SLUG_LENGTH = 1
        const val WIDGET_ID_FALLBACK_SLUG = "widget"
        const val WIDGET_ID_SEPARATOR = "-"
        const val WIDGET_ID_SEPARATOR_CHARACTER = '-'
        const val WIDGET_PICKUP_SCALE = 1.08f
        const val WIDGET_MOVE_ELEVATION_DP = 12
        const val WIDGET_TOP_EDGE_MOVE_GESTURE_HEIGHT_DP = 24
        const val APP_OP_MANAGE_EXTERNAL_STORAGE = "android:manage_external_storage"
        const val MINIMUM_LAUNCHER_HANDOFF_VERSION_CODE = 1503
        const val LAUNCHER_HANDOFF_TIMEOUT_MILLISECONDS = 30_000L
        const val LAUNCHER_HANDOFF_POLL_MILLISECONDS = 250L
        const val LAUNCHER_HANDOFF_CONNECT_TIMEOUT_MILLISECONDS = 250
        const val CONTROL_PLANE_START_ATTEMPTS = 3
        const val WIDGET_PICKER_CHILD_INDENT_DP = 12
        const val WIDGET_PICKER_ICON_SIZE_DP = 40
        const val WIDGET_PICKER_PREVIEW_HEIGHT_DP = 72
        const val WIDGET_PICKER_PREVIEW_WIDTH_DP = 112
        const val WIDGET_RESIZE_OUTLINE_WIDTH_DP = 2
        const val WIDGET_RESIZE_ELEVATION_DP = 12
        const val WIDGET_RESIZE_FILL_CONTROL_MARGIN_DP = 8
        const val WIDGET_RESIZE_FILL_CONTROL_SIZE_DP = 48
        const val WIDGET_RESIZE_HEIGHT_FILL_TAG = "frecency_resize_height_fill"
        const val WIDGET_RESIZE_POINT_RADIUS_DP = 6
        const val WIDGET_RESIZE_TOUCH_RADIUS_DP = 24
        const val WIDGET_RESIZE_HEIGHT_FILL_CONTROL_MARGIN_DP =
            WIDGET_RESIZE_FILL_CONTROL_MARGIN_DP + WIDGET_RESIZE_TOUCH_RADIUS_DP
        const val WIDGET_RESIZE_WIDTH_FILL_TAG = "frecency_resize_width_fill"
        const val WIDGET_TITLE_TEXT_SIZE_SP = 20F
        const val WALLPAPER_SAMPLE_SIZE_MULTIPLIER = 2
        const val COMMAND_MANAGE_PAGE_KEYWORD = "manage"
        const val COMMAND_SELECT_PAGE_KEYWORD = "page"
        const val COMMAND_SETTINGS_KEYWORD = "settings"
        const val LOG_TAG = "DikcizHome"
        const val LEGACY_STORAGE_PERMISSION_REQUEST_CODE = 1
        const val KEY_BOUNDS = "bounds"
        const val KEY_BOTTOM = "bottom"
        const val KEY_CHECKED = "checked"
        const val KEY_CLASS_NAME = "className"
        const val KEY_CLICKABLE = "clickable"
        const val KEY_CONFIG_PATH = "configPath"
        const val KEY_HTML_WIDGET_ACTIVE_RENDERER_COUNT = "activeRendererCount"
        const val KEY_HTML_WIDGET_DOCUMENT_BYTES = "documentBytes"
        const val KEY_HTML_WIDGET_MAX_DOCUMENT_BYTES = "maxDocumentBytes"
        const val KEY_HTML_WIDGET_MAX_RENDERERS_PER_PAGE = "maxRenderersPerPage"
        const val KEY_HTML_WIDGET_RESOURCES = "htmlWidgetResources"
        const val KEY_GROUP_COMPONENTS = "components"
        const val KEY_AUTOMATION_SERVICE_SYNCED = "automationServiceSynced"
        const val KEY_ACTION_TYPE = "type"
        const val KEY_CONFIG = "config"
        const val KEY_CONTENT_DESCRIPTION = "contentDescription"
        const val KEY_CONTROL_PORT = "controlPort"
        const val KEY_DISPATCHED = "dispatched"
        const val KEY_ENABLED = "enabled"
        const val KEY_EXTENT = "extent"
        const val KEY_EXECUTION_SCOPE = "executionScope"
        const val VALUE_SHIZUKU_SHELL = "shizuku_shell"
        const val KEY_EXIT_CODE = "exitCode"
        const val KEY_FOUND = "found"
        const val KEY_HEIGHT = "height"
        const val KEY_ID = "id"
        const val KEY_LAUNCHED = "launched"
        const val KEY_LEFT = "left"
        const val KEY_LOG_DIRECTORY = "logDirectory"
        const val KEY_MCP_CONTROL_PORT = "mcpControlPort"
        const val KEY_NODE = "node"
        const val KEY_NODES = "nodes"
        const val KEY_OUTPUT = "output"
        const val KEY_OUTCOME = "outcome"
        const val KEY_OUTPUT_TRUNCATED = "outputTruncated"
        const val KEY_PAGES = "pages"
        const val KEY_EVICTED_WIDGETS = "evictedWidgets"
        const val KEY_PAGE_ID = "pageId"
        const val KEY_PAGE_LOCATION = "pageLocation"
        const val KEY_PNG_BASE64 = "pngBase64"
        const val KEY_RANGE = "range"
        const val KEY_RESOURCE_ID = "resourceId"
        const val KEY_ROLE = "role"
        const val KEY_RIGHT = "right"
        const val KEY_SCREEN = "screen"
        const val KEY_SCROLL = "scroll"
        const val KEY_SELECTED = "selected"
        const val KEY_SELECTED_PAGE_ID = "selectedPageId"
        const val KEY_SEMANTIC_ID = "semanticId"
        const val KEY_TEXT = "text"
        const val KEY_THEME_DIRECTORY = "themeDirectory"
        const val KEY_TITLE = "title"
        const val KEY_TOP = "top"
        const val KEY_TYPE = "type"
        const val KEY_VISIBLE = "visible"
        const val KEY_WALLPAPER_DIRECTORY = "wallpaperDirectory"
        const val KEY_WIDTH = "width"
        const val KEY_WIDGET_REFERENCES = "widgetReferences"
        const val KEY_Y = "y"
        const val MESSAGE_APP_UNAVAILABLE = "app widget target is unavailable"
        const val MESSAGE_APP_WIDGET_REQUIRED = "semantic ID must name an app widget"
        const val AUTOMATION_WIDGET_TYPE_HTML = "html"
        const val AUTOMATION_WIDGET_TYPE_SUGGESTIONS = "suggestions"
        const val AUTOMATION_WIDGET_TYPE_CATEGORIES = "categories"
        const val FIELD_WIDGET_TYPE = "widget_type"
        const val MESSAGE_CONFIGURATION_SAVE_FAILED = "configuration could not be saved"
        const val MESSAGE_GRID_CELL_REQUIRED = "cell is required for this command"
        const val MESSAGE_UNSUPPORTED_WIDGET_TYPE =
            "widgetType must be html, appGroup, suggestions, or categories"
        const val MESSAGE_WIDGET_ID_UNAVAILABLE = "a widget id could not be generated"
        const val MESSAGE_WIDGET_INSERTION_FAILED = "the widget could not be inserted"
        const val MESSAGE_CONFIGURATION_UNAVAILABLE = "launcher configuration is unavailable"
        const val MESSAGE_INVALID_AUTOMATION_ACTIONS = "automation actions are invalid"
        const val MESSAGE_INVALID_APP_COMPONENT = "app widget component is invalid"
        const val MESSAGE_INTENT_REJECTED = "Android rejected the requested intent"
        const val MESSAGE_INTENT_UNAVAILABLE = "Android activity intent is unavailable"
        const val MESSAGE_PAGE_NOT_FOUND = "page ID was not found"
        const val MESSAGE_SCREEN_UNAVAILABLE = "launcher screen is unavailable"
        const val MESSAGE_SCREENSHOT_TOO_LARGE = "screenshot exceeds its size limit"
        const val MESSAGE_SCREENSHOT_ENCODING_FAILED = "screenshot could not be encoded"
        const val MESSAGE_SELECTED_PAGE_UNAVAILABLE = "selected page is unavailable"
        const val MESSAGE_SEMANTIC_ID_NOT_FOUND = "semantic ID was not found on the selected page"
        const val MESSAGE_SAFE_MODE_READ_ONLY = "safe mode only allows recovery actions"
        const val MESSAGE_HTML_WIDGET_REQUIRED = "semantic ID must name an HTML widget"
        const val MESSAGE_SHELL_FAILED = "launcher shell command could not start"
        const val MESSAGE_UNSUPPORTED_INTENT_TYPE = "intentType is not supported"
        const val MESSAGE_UNSUPPORTED_AUTOMATION_COMMAND = "automation command is unsupported"
        const val MESSAGE_VIEW_NOT_ACTIONABLE = "semantic ID does not name an actionable view"
        const val MESSAGE_WIDGET_DISABLED = "widget is disabled"
        const val MESSAGE_WIDGET_NOT_FOUND = "the requested widget does not exist"
        const val AUTOMATION_ROLE_APP_WIDGET = "appWidget"
        const val AUTOMATION_ROLE_BUTTON = "button"
        const val AUTOMATION_ROLE_IMAGE = "image"
        const val AUTOMATION_ROLE_IMAGE_BUTTON = "imageButton"
        const val AUTOMATION_ROLE_PAGE_INDICATOR = "pageIndicator"
        const val AUTOMATION_ROLE_RADIO_BUTTON = "radioButton"
        const val AUTOMATION_ROLE_SCROLL_CONTAINER = "scrollContainer"
        const val AUTOMATION_ROLE_STATIC_TEXT = "staticText"
        const val AUTOMATION_ROLE_SWITCH = "switch"
        const val AUTOMATION_ROLE_TEXT_INPUT = "textInput"
        const val AUTOMATION_ROLE_VIEW = "view"
        const val AUTOMATION_ROLE_WIDGET = "widget"
        const val PNG_QUALITY = 100
        const val SEMANTIC_ACTION_APP = "app"
        const val SEMANTIC_ACTION_APP_GROUP = "app-group"
        const val SEMANTIC_ACTION_APPEARANCE = "appearance"
        const val SEMANTIC_ACTION_DELETE = "delete"
        const val SEMANTIC_ACTION_EDIT = "edit"
        const val SEMANTIC_ACTION_FIT_CONTENT = "fit-content"
        const val SEMANTIC_ACTION_LOCK = "lock"
        const val SEMANTIC_ACTION_MOVE_HANDLE = "move-handle"
        const val SEMANTIC_ACTION_PROVIDER = "provider"
        const val SEMANTIC_ACTION_RESIZE = "resize"
        const val SEMANTIC_ACTION_RESIZE_FILL_HEIGHT = "resize-fill-height"
        const val SEMANTIC_ACTION_RESIZE_FILL_WIDTH = "resize-fill-width"
        const val SEMANTIC_COMMAND_ADD_SHORTCUT = "add-shortcut"
        const val SEMANTIC_COMMAND_APP = "app"
        const val SEMANTIC_COMMAND_ENTRY_PREFIX = "command:entry:"
        const val SEMANTIC_COMMAND_LAUNCH = "launch"
        const val SEMANTIC_COMMAND_MANAGE_PAGE = "manage-page"
        const val SEMANTIC_COMMAND_PREFIX = "command:"
        const val SEMANTIC_DIALOG_CLOSE = "dialog:close"
        const val SEMANTIC_PAGE_MENU_PREFIX = "page:menu:"
        const val SEMANTIC_PAGE_MENU_CLOSE = "close"
        const val SEMANTIC_PAGE_RENAME_PREFIX = "page:rename:"
        const val SEMANTIC_PAGE_RENAME_SAVE = "save"
        const val SEMANTIC_PAGE_RENAME_TITLE = "title"
        const val SEMANTIC_WIDGET_LOCKS_PREFIX = "page:widget-locks:"
        const val SEMANTIC_WIDGET_LOCKS_SAVE = "save"
        const val SEMANTIC_WIDGET_LOCKS_WIDGET = "widget"
        const val SEMANTIC_COMMAND_SEARCH = "search"
        const val SEMANTIC_COMMAND_SELECT_PAGE = "select-page"
        const val SEMANTIC_COMMAND_SETTINGS = "settings"
        const val SEMANTIC_ACTION_EDITOR = "editor"
        const val SEMANTIC_PICKER_PREFIX = "picker:"
        const val SEMANTIC_PICKER_WIDGET_PREFIX = "picker:widget:"
        const val SEMANTIC_PICKER_RETARGET_PREFIX = "picker:retarget:"
        const val SEMANTIC_PICKER_PAGE_FULL = "page-full"
        const val SEMANTIC_PICKER_SEARCH = "search"
        const val SEMANTIC_PICKER_CATEGORY = "category"
        const val SEMANTIC_PICKER_APPLICATION = "application"
        const val SEMANTIC_PICKER_ENTRY = "entry"
        const val SEMANTIC_PICKER_HTML_PACKAGE = "html-package"
        const val SEMANTIC_PICKER_HTML_PACKAGE_ENTRY_SEGMENT = ":html-package:entry:"
        const val SEMANTIC_PICKER_HTML_PACKAGE_LOAD_SEGMENT = ":html-package:load:"
        const val SEMANTIC_PICKER_HTML_PACKAGE_SEGMENT = ":html-package:"
        const val SEMANTIC_PICKER_LOAD = "load"
        const val SEMANTIC_APPEARANCE_PREFIX = "appearance:"
        const val SEMANTIC_APPEARANCE_RESET = "reset"
        const val SEMANTIC_APPEARANCE_SAVE = "save"
        const val SEMANTIC_EDITOR_CSS = "css"
        const val SEMANTIC_EDITOR_DISPLAY_STYLE = "display-style"
        const val SEMANTIC_EDITOR_HTML = "html"
        const val SEMANTIC_EDITOR_FILE = "file"
        const val PANEL_MINIMUM_TOUCH_DP = 48
        const val SEMANTIC_EDITOR_AUTO_FIT_HEIGHT = "auto-fit-height"
        const val SEMANTIC_EDITOR_JAVASCRIPT = "javascript"
        const val SEMANTIC_EDITOR_OPEN = "open"
        const val SEMANTIC_EDITOR_PACKAGE_ID = "package-id"
        const val SEMANTIC_EDITOR_RECONFIGURE = "reconfigure"
        const val SEMANTIC_EDITOR_RETARGET = "retarget"
        const val SEMANTIC_EDITOR_SAVE = "save"
        const val SEMANTIC_EDITOR_SAVE_TO_LIBRARY = "save-to-library"
        const val SEMANTIC_EDITOR_STATE = "state"
        const val SEMANTIC_EDITOR_TITLE = "title"
        const val SEMANTIC_EDITOR_SHOW_WHY_LABELS = "show-why-labels"
        const val SEMANTIC_EDITOR_COLUMNS = "columns"
        const val SEMANTIC_EDITOR_ICON_SIZE = "icon-size"
        const val SEMANTIC_EDITOR_SHOW_LABELS = "show-labels"
        const val SEMANTIC_EDITOR_MAX_COUNT = "max-count"
        const val SEMANTIC_EDITOR_SHOW_SEARCH = "show-search"
        const val SEMANTIC_EDITOR_TOP_COUNT = "top-count"
        const val SEMANTIC_ID_HORIZONTAL_PAGE_INDICATOR = "page:navigation:horizontal"
        const val SEMANTIC_ID_PAGE_CANVAS = "page:canvas"
        const val SEMANTIC_ID_PAGE_SCROLL = "pageScroll"
        const val SEMANTIC_ID_VERTICAL_PAGE_INDICATOR = "page:navigation:vertical"
        const val SEMANTIC_PAGE_INDICATOR_EDGE_PREFIX = ":edge:"
        const val SEMANTIC_PROVIDER_RENDER_TOKEN_PREFIX = "r"
        const val SEMANTIC_WIDGET_ACTION_SEPARATOR = ":"
        const val SEMANTIC_PROVIDER_PATH_SEPARATOR = "."
        const val SEMANTIC_WIDGET_PREFIX = "widget:"
        const val SEMANTIC_SAFE_MODE_EXIT = "safeMode:exit"

        private val COMBINING_MARKS_PATTERN = Regex("\\p{M}+")
        private val NON_WIDGET_ID_CHARACTER_PATTERN = Regex("[^a-z0-9]+")
        const val SEMANTIC_SAFE_MODE_RESET = "safeMode:reset"
        const val SEMANTIC_SETTINGS_PAGE_PREFIX = "settings:page:"
        const val SEMANTIC_SETTINGS_APPEARANCE_PREFIX = "settings:appearance:"
        const val SEMANTIC_SETTINGS_PAGE_TITLE = "title"
        const val SEMANTIC_SETTINGS_GRID_PREFIX = "settings:grid:"
        const val SEMANTIC_SETTINGS_PREFIX = "settings:"
        const val SEMANTIC_SETTINGS_RESET = "settings:reset"
        const val SEMANTIC_SETTINGS_RESET_CONFIRM = "settings:reset-confirm"
        const val SEMANTIC_SETTINGS_SAFE_MODE = "settings:safe-mode"
        const val SEMANTIC_SETTINGS_SAVE_PAGE_GRID = "settings:save-page-grid"
        const val SEMANTIC_SETTINGS_SAVE_PAGES = "settings:save-pages"
        const val SEMANTIC_STORAGE_ACCESS_GRANT = "storage:grant"
        const val SEMANTIC_SETTINGS_AUTOMATION = "settings:automation"
        const val SEMANTIC_SETTINGS_HIDDEN_APPS = "settings:hidden-apps"
        const val SEMANTIC_APP_HIDE_TOGGLE = "launcher:appAction:hideToggle"
        const val SEMANTIC_HIDDEN_APP_UNHIDE_PREFIX = "settings:hiddenApps:"
        const val SEMANTIC_HIDDEN_REDACTED = "launcher:hiddenApp:redacted"
        const val SEMANTIC_SETTINGS_AUTOMATION_FULL_ACCESS = "settings:automation:full-access"
        const val SEMANTIC_SETTINGS_AUTOMATION_REMOTE_AUTH = "settings:automation:remote-auth"
        const val SEMANTIC_SETTINGS_AUTOMATION_ACCESS_PREFIX = "$SEMANTIC_SETTINGS_AUTOMATION:"
        const val SEMANTIC_SETTINGS_AUTOMATION_CLOSE =
            "${SEMANTIC_SETTINGS_AUTOMATION_ACCESS_PREFIX}close"
        const val SEMANTIC_SETTINGS_AUTOMATION_GRANT_BLUETOOTH =
            "${SEMANTIC_SETTINGS_AUTOMATION_ACCESS_PREFIX}grant-bluetooth"
        const val SEMANTIC_SETTINGS_AUTOMATION_GRANT_CALENDAR =
            "${SEMANTIC_SETTINGS_AUTOMATION_ACCESS_PREFIX}grant-calendar"
        const val SEMANTIC_SETTINGS_AUTOMATION_GRANT_CONTACTS =
            "${SEMANTIC_SETTINGS_AUTOMATION_ACCESS_PREFIX}grant-contacts"
        const val SEMANTIC_SETTINGS_AUTOMATION_GRANT_HEALTH_BACKGROUND =
            "${SEMANTIC_SETTINGS_AUTOMATION_ACCESS_PREFIX}grant-health-background"
        const val SEMANTIC_SETTINGS_AUTOMATION_GRANT_HEALTH_STEPS =
            "${SEMANTIC_SETTINGS_AUTOMATION_ACCESS_PREFIX}grant-health-steps"
        const val SEMANTIC_SETTINGS_AUTOMATION_GRANT_HEART_RATE_BACKGROUND =
            "${SEMANTIC_SETTINGS_AUTOMATION_ACCESS_PREFIX}grant-heart-rate-background"
        const val SEMANTIC_SETTINGS_AUTOMATION_GRANT_HEART_RATE_SENSOR =
            "${SEMANTIC_SETTINGS_AUTOMATION_ACCESS_PREFIX}grant-heart-rate-sensor"
        const val SEMANTIC_SETTINGS_AUTOMATION_GRANT_LOCATION =
            "${SEMANTIC_SETTINGS_AUTOMATION_ACCESS_PREFIX}grant-location"
        const val SEMANTIC_SETTINGS_AUTOMATION_GRANT_NOTIFICATIONS =
            "${SEMANTIC_SETTINGS_AUTOMATION_ACCESS_PREFIX}grant-notifications"
        const val SEMANTIC_SETTINGS_AUTOMATION_GRANT_PHONE_STATE =
            "${SEMANTIC_SETTINGS_AUTOMATION_ACCESS_PREFIX}grant-phone-state"
        const val SEMANTIC_SETTINGS_AUTOMATION_GRANT_SMS =
            "${SEMANTIC_SETTINGS_AUTOMATION_ACCESS_PREFIX}grant-sms"
        const val SEMANTIC_SETTINGS_AUTOMATION_GRANT_STEP_SENSOR =
            "${SEMANTIC_SETTINGS_AUTOMATION_ACCESS_PREFIX}grant-step-sensor"
        const val SEMANTIC_SETTINGS_AUTOMATION_OPEN_APP_SETTINGS =
            "${SEMANTIC_SETTINGS_AUTOMATION_ACCESS_PREFIX}open-app-settings"
        const val SEMANTIC_SETTINGS_AUTOMATION_OPEN_DEVICE_ADMINISTRATION =
            "${SEMANTIC_SETTINGS_AUTOMATION_ACCESS_PREFIX}open-device-administration"
        const val SEMANTIC_SETTINGS_AUTOMATION_OPEN_NOTIFICATION_LISTENER =
            "${SEMANTIC_SETTINGS_AUTOMATION_ACCESS_PREFIX}open-notification-listener"
        const val SEMANTIC_SETTINGS_AUTOMATION_OPEN_NOTIFICATION_POLICY =
            "${SEMANTIC_SETTINGS_AUTOMATION_ACCESS_PREFIX}open-notification-policy"
        const val SEMANTIC_SETTINGS_AUTOMATION_CONTROL_PORTS = "settings:automation:control-ports"
        const val SEMANTIC_SETTINGS_AUTOMATION_TSNET = "settings:automation:tsnet"
        const val SEMANTIC_SETTINGS_POLICY = "settings:policy"
        const val SEMANTIC_SETTINGS_BRIDGES = "settings:bridges"
        const val SEMANTIC_SETTINGS_PRIVILEGED = "settings:privileged"
        const val SEMANTIC_SETTINGS_DATA_SURFACE = "settings:dataSurface"
        const val SEMANTIC_SETTINGS_LIFECYCLE = "settings:lifecycle"
        const val SEMANTIC_POLICY_EMERGENCY_TOGGLE = "policy:emergency-toggle"
        const val SEMANTIC_POLICY_CONFIRM_PREFIX = "policy:confirm:"
        const val SEMANTIC_CONTROL_PORTS_PREFIX = "control-ports:"
        const val SEMANTIC_CONTROL_PORTS_CLOSE = "${SEMANTIC_CONTROL_PORTS_PREFIX}close"
        const val SEMANTIC_CONTROL_PORTS_KEEPALIVE = "${SEMANTIC_CONTROL_PORTS_PREFIX}keepalive"
        const val SEMANTIC_CONTROL_PORTS_MCP = "${SEMANTIC_CONTROL_PORTS_PREFIX}mcp"
        const val SEMANTIC_CONTROL_PORTS_RESET = "${SEMANTIC_CONTROL_PORTS_PREFIX}reset"
        const val SEMANTIC_CONTROL_PORTS_SAVE = "${SEMANTIC_CONTROL_PORTS_PREFIX}save"
        const val SEMANTIC_CONTROL_PORTS_LISTEN_ADDRESS = "${SEMANTIC_CONTROL_PORTS_PREFIX}listen-address"
        const val SEMANTIC_CONTROL_PORTS_WEBSOCKET = "${SEMANTIC_CONTROL_PORTS_PREFIX}websocket"
        const val CONTROL_PORTS_RESTART_DELAY_MILLISECONDS = 500L
        const val SEMANTIC_REMOTE_AUTH_PREFIX = "remote-auth:"
        const val SEMANTIC_REMOTE_AUTH_CLEAR_PASSWORD = "${SEMANTIC_REMOTE_AUTH_PREFIX}clear-password"
        const val SEMANTIC_REMOTE_AUTH_CLOSE = "${SEMANTIC_REMOTE_AUTH_PREFIX}close"
        const val SEMANTIC_REMOTE_AUTH_ENABLED = "${SEMANTIC_REMOTE_AUTH_PREFIX}enabled"
        const val SEMANTIC_REMOTE_AUTH_PASSWORD = "${SEMANTIC_REMOTE_AUTH_PREFIX}password"
        const val SEMANTIC_REMOTE_AUTH_PASSWORD_CONFIRMATION =
            "${SEMANTIC_REMOTE_AUTH_PREFIX}password-confirmation"
        const val SEMANTIC_REMOTE_AUTH_SET_PASSWORD = "${SEMANTIC_REMOTE_AUTH_PREFIX}set-password"
        const val REMOTE_AUTH_PASSWORD_CLEAR_BYTE: Byte = 0
        const val REMOTE_AUTH_PASSWORD_CLEAR_CHARACTER = '\u0000'
        const val SEMANTIC_SETTINGS_LOGGING = "settings:logging"
        const val SEMANTIC_LOGGING_PREFIX = "logging:"
        const val SEMANTIC_LOGGING_LEVEL_PREFIX = "${SEMANTIC_LOGGING_PREFIX}level:"
        const val SEMANTIC_LOGGING_RETENTION_DAYS = "${SEMANTIC_LOGGING_PREFIX}retention-days"
        const val SEMANTIC_LOGGING_SAVE = "${SEMANTIC_LOGGING_PREFIX}save"
        const val SEMANTIC_LOGGING_CANCEL = "${SEMANTIC_LOGGING_PREFIX}cancel"
        const val SEMANTIC_SETTINGS_THEMES = "settings:themes"
        val AUTOMATION_PERMISSION_REQUEST_CODES = setOf(
            AUTOMATION_BLUETOOTH_PERMISSION_REQUEST_CODE,
            AUTOMATION_CALENDAR_PERMISSION_REQUEST_CODE,
            AUTOMATION_CONTACTS_PERMISSION_REQUEST_CODE,
            AUTOMATION_LOCATION_PERMISSION_REQUEST_CODE,
            AUTOMATION_NOTIFICATION_PERMISSION_REQUEST_CODE,
            AUTOMATION_PHONE_STATE_PERMISSION_REQUEST_CODE,
            AUTOMATION_SMS_PERMISSION_REQUEST_CODE,
            AUTOMATION_SENSOR_PERMISSION_REQUEST_CODE,
            AUTOMATION_HEALTH_CONNECT_PERMISSION_REQUEST_CODE,
            BRIDGE_TERMUX_PERMISSION_REQUEST_CODE,
            BRIDGE_TASKER_PERMISSION_REQUEST_CODE,
        )
        const val SEMANTIC_THEME_PREFIX = "theme:"
        const val VALUE_HOME_SCREEN = "home"
        const val VALUE_CONFIGURATION_ERROR_SCREEN = "configuration_error"
        const val VALUE_STORAGE_ACCESS_SCREEN = "storage_access"
        val SAFE_MODE_ACTION_SEMANTIC_IDS = setOf(
            SEMANTIC_SAFE_MODE_EXIT,
            SEMANTIC_SAFE_MODE_RESET,
        )
        val AUTOMATION_BACKGROUND_COMMAND_TYPES = setOf(
            DikcizDeviceInspection.TYPE_DISPLAY_SCREENSHOT,
            DikcizAutomationControlPlane.TYPE_APP_CATALOGUE,
            DikcizAutomationControlPlane.TYPE_AUTOMATION_DISPATCH,
            DikcizAutomationControlPlane.TYPE_SHELL,
            DikcizAutomationControlPlane.TYPE_WIDGET_GET,
            DikcizAutomationControlPlane.TYPE_PROVIDER_CATALOGUE,
            DikcizAutomationControlPlane.TYPE_CONFIG_VALIDATE,
        ) + DikcizFileCommands.FIELDS.keys + DikcizNativeCommands.BACKGROUND_TYPES
        val STORAGE_ACCESS_COMMAND_TYPES = setOf(
            DikcizPermissionRequests.TYPE_REQUEST,
            DikcizDeviceInspection.TYPE_LAUNCHER_HANDOFF,
            DikcizDeviceInspection.TYPE_DISPLAY_SCREENSHOT,
            DikcizDeviceInspection.TYPE_DEVICE_INFO,
            DikcizDeviceInspection.TYPE_PACKAGE_INFO,
            DikcizDeviceInspection.TYPE_RESTART,
            DikcizAutomationControlPlane.TYPE_LISTENER_KEEPALIVE_GET,
            DikcizAutomationControlPlane.TYPE_LISTENER_KEEPALIVE_SET,
            DikcizAutomationControlPlane.TYPE_ACCESSIBILITY_ACTION,
            DikcizAutomationControlPlane.TYPE_ACCESSIBILITY_SNAPSHOT,
            DikcizAutomationControlPlane.TYPE_AUTOMATION_STATUS,
            DikcizAutomationControlPlane.TYPE_CONTROL_STATUS,
            DikcizAutomationControlPlane.TYPE_FIND,
            DikcizAutomationControlPlane.TYPE_SNAPSHOT,
            DikcizAutomationControlPlane.TYPE_TAP,
            DikcizAutomationControlPlane.TYPE_UI_DUMP,
            DikcizAutomationControlPlane.TYPE_PROVIDER_CATALOGUE,
            DikcizAutomationControlPlane.TYPE_CONFIG_VALIDATE,
        ) + DikcizFileCommands.FIELDS.keys + DikcizNativeCommands.FIELDS.keys
        // T1a: safe-mode status is a registry cell property. Native
        // readOnly=true no longer auto-joins: content-bearing reads
        // (content, notifications, files, health, location, audit) are
        // excluded; recovery types stay listed in the registry.
        val SAFE_MODE_READ_ONLY_COMMAND_TYPES: Set<String> = DikcizCommandRegistry.SAFE_MODE_TYPES
    }
}
