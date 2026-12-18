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
import android.content.DialogInterface
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.res.Configuration as AndroidConfiguration
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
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
import android.text.Editable
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.TextWatcher
import android.text.TextUtils
import android.util.Base64
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.doOnLayout
import androidx.health.connect.client.PermissionController
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sqrt
import kotlin.math.roundToInt
import org.fossify.home.BuildConfig
import org.fossify.home.R
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

class DikcizHomeActivity : Activity(), DikcizControlPlaneService.Host {
    private data class ScriptDashboardRunStatusTextTag(
        val scriptID: String,
        val field: ScriptDashboardRunStatusField,
    )

    private enum class ScriptDashboardRunStatusField {
        Status,
        LastRun,
    }

    private class AppGroupTile(context: Context, val widget: AppGroupHomeWidget) : LinearLayout(context) {
        val preview = FrameLayout(context)
        val unavailable = TextView(context)
        var applications: List<DikcizLaunchableApp> = emptyList()
    }

    private val appGroupPackageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val packageName = intent.data?.schemeSpecificPart ?: return
            // Change feed: package events are journal-always, even with
            // no script subscription (design §4.3). Metadata only.
            DikcizChangeFeed.packageChanged(context, intent)
            if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false) && intent.action != Intent.ACTION_PACKAGE_REPLACED) return
            // A package change can rename, re-icon or remove any app the
            // catalogue, group previews, chrome shortcuts and dock show.
            appIconCache.evictPackage(packageName)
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
            prewarmCatalogue()
            configureLauncherControl()
            refreshDock()
            cachedPageAutomationViews.values.forEach { views ->
                views.values.filterIsInstance<AppGroupTile>().forEach { tile ->
                    if (tile.widget.components.any { ComponentName.unflattenFromString(it)?.packageName == packageName }) {
                        refreshAppGroupTile(tile)
                    }
                }
            }
        }
    }

    private lateinit var appDrawer: DikcizAppDrawerView
    private lateinit var bottomChromeRow: LinearLayout
    private lateinit var dockView: DikcizDockView
    private lateinit var horizontalPageIndicator: DikcizPageIndicatorView
    private lateinit var launcherContent: LinearLayout
    private lateinit var pageArea: FrameLayout
    private lateinit var pageAreaRow: LinearLayout
    private var drawerPreviousFocus: View? = null
    private var homeAccessibilityBeforeDrawer = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
    private var homeFocusBeforeDrawer = ViewGroup.FOCUS_BEFORE_DESCENDANTS
    private lateinit var launcherControl: DikcizLauncherControlView
    private lateinit var launcherWallpaper: ImageView
    private lateinit var pageCanvasHost: FrameLayout
    private lateinit var pageScrollView: DikcizPageScrollView
    private lateinit var safeModeControls: LinearLayout
    private lateinit var agentCardsContainer: LinearLayout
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
    private lateinit var widgetContainer: DikcizPageGridLayout
    private lateinit var verticalPageIndicator: DikcizPageIndicatorView

    private lateinit var appWidgetHost: AppWidgetHost
    private lateinit var appWidgetManager: AppWidgetManager
    private lateinit var widgetPickerCatalogue: DikcizWidgetPickerCatalogue
    private lateinit var homeConfigStore: HomeConfigStore
    private lateinit var dikcizThemeStore: DikcizThemeStore
    private lateinit var automationControlPlane: DikcizAutomationControlPlane
    private lateinit var mcpControlPlane: DikcizMcpControlPlane

    // This instance's accessibility remote-demand provider, kept
    // for identity comparison on destroy: a recreated activity
    // registers its own, and the outgoing instance must not
    // clear the incoming one's provider.
    private var remoteDemandProvider: (() -> Int)? = null
    private val deviceFiles by lazy { DikcizDeviceFiles(this, dikcizLogger) }
    private val nativeData by lazy { DikcizNativeData(this, dikcizLogger) }
    private lateinit var dikcizLogger: DikcizLogger
    private lateinit var remoteAccessAuth: DikcizRemoteAccessAuth
    private lateinit var controlPorts: DikcizControlPorts
    private lateinit var dikcizStyleRenderer: DikcizStyleRenderer
    private lateinit var appActionRunner: DikcizAppActionRunner
    private lateinit var homeGestureDetector: DikcizHomeGestureDetector
    private val privilegedShell = DikcizPrivilegedShell()
    private val automationViews = mutableMapOf<String, View>()
    private val cachedPageAutomationViews = mutableMapOf<String, Map<String, View>>()
    private val cachedPageCanvases = mutableMapOf<String, DikcizPageGridLayout>()
    private val cachedPageModels = mutableMapOf<String, HomePage>()
    private var renderedHomeConfiguration: HomeConfiguration? = null
    private var isConfigurationReloadPending = false
    private var hasDeferredConfigurationReload = false
    private var pendingPageSelectionSaves = 0
    @Volatile
    private var pageSelectionSaveRevision = 0L
    private val widgetEditorAutomationSemanticIDs = mutableSetOf<String>()
    private val providerAutomationViews = mutableMapOf<String, ProviderAutomationView>()
    private val pendingHtmlContentFits = mutableSetOf<String>()
    private val recoveringHtmlWidgetIDs = mutableSetOf<String>()
    // Activation cards dismissed with "Not now", keyed by unit
    // key + current hash so a changed unit asks again.
    private val dismissedActivationCards = mutableSetOf<String>()
    private var providerAutomationRenderTokenSequence = INITIAL_PROVIDER_AUTOMATION_RENDER_TOKEN
    private var activeTheme: DikcizTheme? = null

    /**
     * The live configuration. Every assignment is a load, save, or
     * replace that already applied, so it also records the
     * process-lifetime seed a recreated instance renders from
     * before its validating reload. Safe mode never stores: its
     * bundled-only configuration must not become the normal seed.
     */
    private var homeConfiguration: HomeConfiguration? = null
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
    private val controlConfigFileObservers = mutableListOf<ConfigurationFileObserver>()
    private var controlConfigFingerprint: String? = null
    private var appliedControlPorts: DikcizControlPortsStatus? = null
    private val pollControlConfigurationRunnable = Runnable(::pollControlConfiguration)
    private val restartControlPlanesRunnable = Runnable(::refreshControlConfiguration)
    private val automationInstanceID = java.util.UUID.randomUUID().toString()
    private var isRemoteRestartScheduled = false
    private val configurationFileObservers = mutableListOf<ConfigurationFileObserver>()
    private var pendingProviderWidget: PendingProviderWidget? = null
    private var pendingProviderReconfiguration: ProviderHomeWidget? = null
    private var activeWidgetEdit: ActiveWidgetEdit? = null
    private var activeWidgetResize: ActiveWidgetResize? = null
    private var activeWidgetResizeGesture: WidgetResizeGesture? = null
    private var activeWidgetMove: ActiveWidgetMove? = null
    private var isWidgetDropPending = false
    private var armedWidgetMoveID: String? = null
    private var activeDialog: AlertDialog? = null

    /** Settings ancestor stack: Back pops to the parent page. */
    private val settingsBackStack = DikcizSettingsBackStack()

    /** Suppresses stack-clear while a dialog is replaced or popped. */
    private var suppressSettingsBackClear = false

    /**
     * Package the active dialog acts on, tagged at the app-actions
     * / destructive / launchable-actions show sites. While that
     * package is hidden the whole dialog is protected (masked in
     * every screenshot/stream, semantic tap and gesture gated)
     * for actors without hidden authority: its buttons carry
     * generic labels and semantic IDs that per-node hidden
     * matching cannot see.
     */
    private var activeDialogHiddenPackage: String? = null

    /** Cached whole-dialog hidden flag; refreshed on every publish. */
    private var activeDialogReferencesHidden: Boolean = false

    /** Active dialog is the policy dialog (real-owner-touch only). */
    private var activeDialogIsPolicy: Boolean = false
    private var securityDialogShownAtUptime: Long = 0
    private var pendingWidgetMove: PendingWidgetMove? = null
    private var pageAutomationViewCapture: MutableMap<String, View>? = null
    private var pageBeingBuilt: HomePage? = null
    private var visiblePermissionRequirement: DikcizDeviceAccessRequirement? = null
    private lateinit var permissionRequests: DikcizPermissionRequests
    private var controlPlanesStarted = false
    private var controlPlanesStartedAtElapsed = 0L
    private var lastControlPlaneHealAtElapsed = 0L
    private var isActivityStarted = false
    private var isActivityResumed = false
    // Home-return diagnostics (stopped duration, trims since
    // stop) live in DikcizHomeProcessCache: on the recreate path
    // the instance that stopped is gone, and instance fields lost
    // the record exactly when the return flashed.
    private var controlPlaneStartAttemptsRemaining = CONTROL_PLANE_START_ATTEMPTS
    // T10 self-healing: heal timestamps for the crash-loop guard,
    // network callback for configured-address rebind, degraded latch.
    private val controlPlaneHealTimes = mutableListOf<Long>()
    private var controlPlaneDegradedNotified = false
    private var lifecycleNetworkCallback:
        android.net.ConnectivityManager.NetworkCallback? = null
    private var isControlPlaneStartRetryScheduled = false
    private var isConfigurationErrorVisible = false
    private var systemBackCallback: OnBackInvokedCallback? = null
    private var hasPendingDefaultHomePageSelection = false
    private var hasPendingRenderingAssetChange = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private val decelerateInterpolator = DecelerateInterpolator()
    private val reloadConfigurationRunnable = Runnable { reloadConfiguration(false) }
    private val pollConfigurationTreeRunnable = Runnable(::pollConfigurationTree)
    private val cacheNeighborPageRunnable = Runnable(::cacheNextNeighborPage)
    private var configurationTreeFingerprints: Map<String, String>? = null
    // Stat work for the poll never runs on the main thread. onStartCommand for
    // the automation service runs there too, and Android kills the process when
    // it cannot reach startForeground within five seconds of a foreground start.
    private val configurationPollExecutor: ExecutorService =
        Executors.newSingleThreadExecutor()
    // T10 lifecycle work (NAS backup/sync-sized transfers,
    // heartbeat, update check) never blocks the watchdog poll.
    private val lifecycleExecutor: ExecutorService =
        Executors.newSingleThreadExecutor()
    // Usage-event scans for the dock never run on the main thread and never
    // queue behind configuration loads.
    private val dockExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    // Catalogue prewarm: queryIntentActivities + label loads for
    // every launcher activity never run on the main thread just
    // because the drawer opened first.
    private val catalogueExecutor: ExecutorService =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "dikciz-catalogue").apply { isDaemon = true }
        }
    private var cataloguePrewarmGeneration: Int? = null
    private val appIconCache by lazy { DikcizAppIconCache.shared(this) }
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
    private var htmlSubscribedEventTypes: Set<DikcizAutomationEventType> =
        emptySet()
    private var dockRefreshGeneration = 0
    private var dockRefreshInFlight = false
    private var dockRefreshPending = false
    // Bumped on every package change; catalogue/group loads that started
    // before the change must not store their stale result afterwards.
    private var appCatalogueGeneration = 0
    private var renderedChromeShortcuts: List<DikcizChromeShortcut>? = null
    private val registeredChromeSemanticIDs = mutableSetOf<String>()
    private val registeredDockSemanticIDs = mutableSetOf<String>()
    private var horizontalIndicatorEligible = false
    private var verticalIndicatorEligible = false
    private val hidePageIndicatorsRunnable = Runnable { hidePageIndicators() }
    private val retryControlPlaneStartRunnable = Runnable {
        isControlPlaneStartRetryScheduled = false
        startControlPlanesIfNeeded()
    }

    private val isSafeMode: Boolean
        get() = intent.getBooleanExtra(EXTRA_SAFE_MODE, false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DikcizDeviceInspection.activityCreateCount += 1
        lastKnownConfiguration = AndroidConfiguration(resources.configuration)
        DikcizLegacyChatCleanup.runOnce(applicationContext)
        setContentView(R.layout.activity_dikciz_home)
        bindViews()
        DikcizForegroundActivity.attach(application)
        DikcizBackups.attach(applicationContext)
        DikcizOperations.attach(applicationContext)
        DikcizEventJournal.attach(applicationContext)
        homeConfigStore = HomeConfigStore(this)
        dikcizThemeStore = DikcizThemeStore(this, homeConfigStore.themeDirectory)
        dikcizLogger = DikcizLogger(LOG_TAG, homeConfigStore.logDirectory)
        permissionRequests = DikcizPermissionRequests(this, dikcizLogger) {
            mainHandler.post { if (isActivityStarted && !isFinishing && !isDestroyed) showPendingPermissionRequest() }
        }
        val configurationDirectory = checkNotNull(homeConfigStore.configurationFile.parentFile)
        remoteAccessAuth = DikcizRemoteAccessAuth(
            filesDir,
            configurationDirectory,
            dikcizLogger,
        )
        controlPorts = DikcizControlPorts(filesDir, configurationDirectory, dikcizLogger)
        DikcizRuntimeState.instanceId = automationInstanceID
        DikcizRuntimeState.safeMode = isSafeMode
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
                    nextAutomationRenderToken = ::nextProviderAutomationRenderToken,
                ).apply {
                    setAppWidget(appWidgetID, appWidget)
                }
            }
        }
        val automationTarget = object : DikcizAutomationTarget {
            override fun snapshot(): JSONObject = automationSnapshot()

            override fun hostContext(): android.content.Context = this@DikcizHomeActivity

            override fun requiresMainThread(command: DikcizAutomationCommand): Boolean {
                return command.type !in AUTOMATION_BACKGROUND_COMMAND_TYPES
            }

            override fun execute(command: DikcizAutomationCommand): JSONObject {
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
                    )
                }
            }

            override fun completeResult(result: JSONObject): JSONObject = DikcizActivityLaunches.complete(result)

            override fun responseSent(commandType: String, result: JSONObject) {
                if (commandType !in DikcizDeviceInspection.RESPONSE_COMMAND_TYPES) return
                if (result.optString("state") == "already_active") return
                mainHandler.post {
                    if (isDestroyed || isFinishing || isRemoteRestartScheduled) return@post
                    isRemoteRestartScheduled = true
                    if (commandType == DikcizDeviceInspection.TYPE_LAUNCHER_HANDOFF) {
                        performLauncherHandoff(result.getString(DikcizDeviceInspection.KEY_PACKAGE_NAME))
                        return@post
                    }
                    dikcizLogger.info("remote_restart_started")
                    intent.putExtra(
                        EXTRA_SAFE_MODE,
                        result.optBoolean(DikcizAutomationControlPlane.KEY_SAFE_MODE),
                    )
                    recreate()
                }
            }
        }
        automationControlPlane = DikcizAutomationControlPlane(
            mainHandler,
            automationTarget,
            dikcizLogger,
            remoteAccessAuth,
        )
        DikcizLocalCommands.attach(
            automationInstanceID,
            { request, actor, access, readOnly, executionId -> DikcizOperations.withActor(actor.label) { automationControlPlane.executeLocalCommand(request, readOnly = readOnly, verifiedAccess = access, actor = actor, executionId = executionId) } },
            automationTarget::responseSent,
        )
        mcpControlPlane = DikcizMcpControlPlane(
            mainHandler,
            automationTarget,
            dikcizLogger,
            remoteAccessAuth,
            { request, authorization, readOnly, remote -> automationControlPlane.executeLocalCommand(request, authorization, readOnly, remote, transport = "mcp") },
            DikcizMcpResources(assets, dikcizLogger),
        )
        val healOnAcceptFailure: () -> Unit = {
            mainHandler.post { healControlPlanes(REASON_ACCEPT_FAILURE) }
        }
        automationControlPlane.onAcceptFailure = healOnAcceptFailure
        mcpControlPlane.onAcceptFailure = healOnAcceptFailure
        // Accessibility demand: a deliverable WebSocket client arms
        // the transitions tier; connect/disconnect re-resolves.
        DikcizAccessibilityDemandCoordinator.setSafeMode(isSafeMode)
        val provider: () -> Int = {
            automationControlPlane.accessibilityDemandCount()
        }
        remoteDemandProvider = provider
        DikcizAccessibilityDemandCoordinator.remoteDemandProvider = provider
        automationControlPlane.onClientsChanged = {
            DikcizAccessibilityDemandCoordinator.syncAsync(
                applicationContext,
            )
        }
        // T10: listenerHeal command + lifecycle state attach.
        DikcizLifecycle.attach(applicationContext)
        DikcizLifecycle.healCallback = {
            mainHandler.post {
                controlPlaneHealTimes.clear()
                DikcizLifecycleHealth.degraded = false
                controlPlaneDegradedNotified = false
                healControlPlanes(REASON_MANUAL_HEAL)
            }
            publishLifecycleHealth()
            DikcizLifecycleHealth.document(owner = true)
        }
        registerLifecycleNetworkCallback()
        DikcizControlPlaneService.attachHost(this)
        DikcizAutomationEventBus.setHtmlDomPatchListener(applicationContext, ::patchRenderedHtmlDom)
        DikcizDeviceAccessActivity.attachHost(automationInstanceID, ::publishAutomationUIRendered)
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
        dikcizLogger.info(EVENT_ACTIVITY_CREATED)
    }

    override fun onStart() {
        super.onStart()
        isActivityStarted = true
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
        reselectHomePageSynchronously()
        reloadConfiguration(true, isLifecycleReload = true)
        val initialLoadMilliseconds =
            SystemClock.elapsedRealtime() - startElapsedMilliseconds
        applyPendingConfigurationRenderIfIdle()
        refreshDock()
        startLauncherServicesAfterFirstFrame(resumePrograms = true)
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
        if (::dikcizLogger.isInitialized) dikcizLogger.info(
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
                if (::dikcizLogger.isInitialized) dikcizLogger.warn(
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
        if (renderedHomeConfiguration == null) return
        if (configuration.selectedPageID == configuration.homePageID) {
            hasPendingDefaultHomePageSelection = false
            return
        }
        if (activeWidgetEdit != null || activeWidgetMove != null ||
            activeWidgetResize != null || isWidgetDropPending ||
            pendingWidgetMove != null
        ) {
            return
        }
        hasPendingDefaultHomePageSelection = false
        updatePageSelection(animateTransition = false) { current ->
            current.copy(selectedPageID = current.homePageID)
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
    private fun startLauncherServicesAfterFirstFrame(
        resumePrograms: Boolean = false,
    ) {
        window.decorView.postOnAnimation {
            if (!isActivityStarted || isFinishing || isDestroyed) {
                return@postOnAnimation
            }
            startLauncherServicesIfReady()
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
        appIconCache.trimToHalf()
    }

    override fun onResume() {
        super.onResume()
        isActivityResumed = true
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
        DikcizRuntimeState.safeMode = isSafeMode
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
        reselectHomePageSynchronously()
        reloadConfiguration(true, isLifecycleReload = true)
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
    private fun policyDialogButton(
        label: String,
        semanticID: String,
        action: () -> Unit,
    ): Button {
        var armedDownTime = -1L
        return Button(this).apply {
            text = label
            contentDescription = label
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
                        // B6 arming delay: a press that began
                        // before the dialog had been visible for
                        // the delay never arms the button.
                        armedDownTime = if (
                            qualifies &&
                            DikcizBridges.securityDialogArmed(
                                securityDialogShownAtUptime,
                                event.downTime,
                            )
                        ) {
                            event.downTime
                        } else {
                            -1L
                        }
                    MotionEvent.ACTION_UP -> {
                        if (!qualifies || armedDownTime != event.downTime) {
                            armedDownTime = -1L
                        }
                    }
                    MotionEvent.ACTION_CANCEL -> armedDownTime = -1L
                }
                false
            }
            setOnClickListener {
                val armed = armedDownTime
                armedDownTime = -1L
                if (armed < 0L ||
                    SystemClock.uptimeMillis() - armed > 10_000L
                ) {
                    // Refused clicks explain themselves: this
                    // surface only accepts a real finger touch on
                    // the phone, so automation, keyboard and
                    // accessibility activation cannot confirm a
                    // security change. Arming is unchanged.
                    Toast.makeText(
                        this@DikcizHomeActivity,
                        R.string.dikciz_real_touch_required,
                        Toast.LENGTH_LONG,
                    ).show()
                    announceForAccessibility(
                        getString(R.string.dikciz_real_touch_required),
                    )
                    return@setOnClickListener
                }
                action()
            }
            registerAutomationView(semanticID, this)
        }
    }

    private fun showPolicySettings(focusConfirmationId: String? = null, settingsBack: SettingsBack = SettingsBack.Clear) {
        DikcizPolicy.attach(applicationContext)
        // Re-render: stale confirmation buttons from the previous
        // dialog must not stay reachable through automationViews.
        deregisterPolicySemanticViews()
        val state = DikcizPolicy.policyGet()
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
            addView(TextView(this@DikcizHomeActivity).apply {
                text = DikcizStatusSummary.policy(state)
                contentDescription = text
            })
            val pending = state.optJSONArray("pendingConfirmations")
            if (pending != null) {
                for (index in 0 until pending.length()) {
                    val record = pending.optJSONObject(index) ?: continue
                    if (record.optString("status") != "pending") continue
                    val id = record.optString("id")
                    addView(TextView(this@DikcizHomeActivity).apply {
                        text = "Confirmation required: " +
                            record.optString("summary") +
                            if (id == focusConfirmationId) " (opened from notification)" else ""
                        contentDescription = text
                    })
                    addView(
                        policyDialogButton(
                            "Approve once",
                            SEMANTIC_POLICY_CONFIRM_PREFIX + id + ":approve",
                        ) {
                            runCatching {
                                DikcizPolicy.execute(
                                    applicationContext,
                                    DikcizPolicy.TYPE_CONFIRM,
                                    JSONObject()
                                        .put("confirmationId", id)
                                        .put("decision", "approve"),
                                    DikcizActor.ownerUi("policy"),
                                )
                            }
                            showPolicySettings(settingsBack = SettingsBack.Keep)
                        },
                    )
                    addView(
                        policyDialogButton(
                            "Deny",
                            SEMANTIC_POLICY_CONFIRM_PREFIX + id + ":deny",
                        ) {
                            runCatching {
                                DikcizPolicy.execute(
                                    applicationContext,
                                    DikcizPolicy.TYPE_CONFIRM,
                                    JSONObject()
                                        .put("confirmationId", id)
                                        .put("decision", "deny"),
                                    DikcizActor.ownerUi("policy"),
                                )
                            }
                            showPolicySettings(settingsBack = SettingsBack.Keep)
                        },
                    )
                }
            }
            addView(
                policyDialogButton(
                    if (state.optBoolean("emergencyDisabled")) {
                        "Re-enable policy enforcement"
                    } else {
                        "Emergency disable policy"
                    },
                    SEMANTIC_POLICY_EMERGENCY_TOGGLE,
                ) {
                    val document = JSONObject(
                        state.optJSONObject("document")?.toString() ?: "{}",
                    )
                    document.put(
                        "emergencyDisabled",
                        !state.optBoolean("emergencyDisabled"),
                    )
                    runCatching {
                        DikcizPolicy.execute(
                            applicationContext,
                            DikcizPolicy.TYPE_UPDATE,
                            JSONObject()
                                .put("document", document)
                                .put(
                                    "expectedRevision",
                                    state.optString("revision"),
                                ),
                            DikcizActor.ownerUi("policy"),
                        )
                    }.onFailure { exception ->
                        Toast.makeText(
                            this@DikcizHomeActivity,
                            DikcizUserErrors.message(exception, "Policy update failed"),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                    showPolicySettings(settingsBack = SettingsBack.Keep)
                },
            )
        }
        val dialog = DikcizDialogs.builder(this)
            .setTitle("Policy")
            .setView(ScrollView(this).apply { addView(form) })
            .setNegativeButton(R.string.dikciz_dialog_close, null)
            .create()
        showActiveDialog(dialog, policyDialog = true, settingsBack = settingsBack)
    }

    /**
     * Bridges settings (T6): phone-only enablement, Tasker secret
     * rotation, plugin-mapping revocation, dormant-holder
     * reaffirmation and corrupt-state reset. Buttons reuse the
     * policy dialog's real-touch arming and `policy:` semantic IDs
     * so existing semantic/accessibility gating and redaction
     * apply unchanged; allowlist authoring itself is via the
     * owner bridgesUpdate tool.
     */
    private fun bridgesUpdateFromUi(patch: JSONObject): JSONObject? =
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

    private fun showBridgesSettings(secretOnce: String? = null, settingsBack: SettingsBack = SettingsBack.Clear) {
        DikcizBridges.attach(applicationContext)
        deregisterPolicySemanticViews()
        val state = runCatching {
            DikcizBridgeCommands.execute(
                applicationContext,
                DikcizBridges.TYPE_GET,
                JSONObject(),
                DikcizActor.ownerUi("bridges"),
            )
        }.getOrNull() ?: JSONObject()
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
            addView(TextView(this@DikcizHomeActivity).apply {
                text = buildString {
                    if (state.optBoolean("corrupt")) {
                        append("Bridge state is CORRUPT and fails ")
                        append("closed. Reset below to recover.\n")
                    }
                    append("Bridges are disabled until enabled here. ")
                    append("Enabling suspends pre-existing scoped/")
                    append("script grant holders until reaffirmed.")
                    if (secretOnce != null) {
                        append("\n\nTasker secret (shown once, enter ")
                        append("in Tasker):\n").append(secretOnce)
                    }
                }
                contentDescription = text
            })
            for (bridge in DikcizBridges.BRIDGES) {
                val section = state.optJSONObject(bridge) ?: JSONObject()
                val enabled = section.optBoolean("enabled")
                val suspended = section.optJSONArray("suspendedHolders")
                addView(TextView(this@DikcizHomeActivity).apply {
                    text = buildString {
                        append(bridge).append(": ")
                        append(if (enabled) "enabled" else "disabled")
                        when (bridge) {
                            DikcizBridges.BRIDGE_TERMUX -> append(
                                "\nRoots: " + section.optJSONArray(
                                    "allowedRoots",
                                )?.toString(),
                            )
                            DikcizBridges.BRIDGE_TASKER -> {
                                append("\nInbound: ")
                                append(
                                    if (section.optBoolean(
                                            "inboundEnabled",
                                        )
                                    ) "on" else "off",
                                )
                                append("\nAllowlisted tasks: ")
                                append(
                                    section.optJSONArray("allowedTasks")
                                        ?.length() ?: 0,
                                )
                                append("\nSecret configured: ")
                                append(
                                    section.optBoolean(
                                        "secretConfigured",
                                    ),
                                )
                                append("\nInbound accepted/rejected: ")
                                append(section.optLong("inboundAccepted"))
                                append("/")
                                append(section.optLong("inboundRejected"))
                            }
                            DikcizBridges.BRIDGE_SHARE -> {
                                append("\nDestinations: ")
                                append(
                                    section.optJSONArray("destinations")
                                        ?.length() ?: 0,
                                )
                            }
                        }
                        if (suspended != null && suspended.length() > 0) {
                            append("\nSuspended dormant holders: ")
                            append(suspended.toString())
                        }
                    }
                    contentDescription = text
                })
                addView(
                    policyDialogButton(
                        if (enabled) "Disable $bridge" else "Enable $bridge",
                        "policy:bridges:$bridge:toggle",
                    ) {
                        bridgesUpdateFromUi(
                            JSONObject().put(
                                bridge,
                                JSONObject().put("enabled", !enabled),
                            ),
                        )
                        showBridgesSettings(settingsBack = SettingsBack.Keep)
                    },
                )
                if (suspended != null && suspended.length() > 0) {
                    // B5: exact script/rule/token holder ids from
                    // enumeration; reaffirm individually or all,
                    // on the phone only.
                    for (index in 0 until suspended.length()) {
                        val holder = suspended.optString(index)
                        if (!DikcizBridgeCommands.isHolderId(holder)) {
                            continue
                        }
                        addView(
                            policyDialogButton(
                                "Reaffirm $holder",
                                "policy:bridges:$bridge:reaffirm:$holder",
                            ) {
                                bridgesUpdateFromUi(
                                    JSONObject().put(
                                        "reaffirmHolders",
                                        JSONArray()
                                            .put("$bridge:$holder"),
                                    ),
                                )
                                showBridgesSettings(settingsBack = SettingsBack.Keep)
                            },
                        )
                    }
                    addView(
                        policyDialogButton(
                            "Reaffirm all $bridge holders",
                            "policy:bridges:$bridge:reaffirm",
                        ) {
                            val entries = JSONArray()
                            for (index in 0 until suspended.length()) {
                                val holder = suspended.optString(index)
                                if (DikcizBridgeCommands
                                        .isHolderId(holder)
                                ) {
                                    entries.put("$bridge:$holder")
                                }
                            }
                            if (entries.length() > 0) {
                                bridgesUpdateFromUi(
                                    JSONObject().put(
                                        "reaffirmHolders", entries,
                                    ),
                                )
                            }
                            showBridgesSettings(settingsBack = SettingsBack.Keep)
                        },
                    )
                }
            }
            val tasker = state.optJSONObject("tasker") ?: JSONObject()
            addView(
                policyDialogButton(
                    if (tasker.optBoolean("inboundEnabled")) {
                        "Disable Tasker inbound"
                    } else {
                        "Enable Tasker inbound"
                    },
                    "policy:bridges:tasker:inbound",
                ) {
                    bridgesUpdateFromUi(
                        JSONObject().put(
                            "tasker",
                            JSONObject().put(
                                "inboundEnabled",
                                !tasker.optBoolean("inboundEnabled"),
                            ),
                        ),
                    )
                    showBridgesSettings(settingsBack = SettingsBack.Keep)
                },
            )
            addView(
                policyDialogButton(
                    "Rotate Tasker secret",
                    "policy:bridges:tasker:rotate",
                ) {
                    val result = bridgesUpdateFromUi(
                        JSONObject().put(
                            "tasker",
                            JSONObject().put("rotateSecret", true),
                        ),
                    )
                    showBridgesSettings(
                        result?.optString("taskerSecretOnce")
                            ?.ifEmpty { null },
                    )
                },
            )
            val mappings = tasker.optJSONArray("pluginMappings")
            if (mappings != null) {
                for (index in 0 until mappings.length()) {
                    val mapping = mappings.optJSONObject(index) ?: continue
                    val id = mapping.optString("id")
                    addView(
                        policyDialogButton(
                            "Revoke plugin " +
                                mapping.optString("eventName"),
                            "policy:bridges:tasker:revoke:$id",
                        ) {
                            bridgesUpdateFromUi(
                                JSONObject().put(
                                    "tasker",
                                    JSONObject().put(
                                        "revokePluginMappings",
                                        JSONArray().put(id),
                                    ),
                                ),
                            )
                            showBridgesSettings(settingsBack = SettingsBack.Keep)
                        },
                    )
                }
            }
            val inbox = runCatching {
                DikcizBridgeCommands.execute(
                    applicationContext,
                    DikcizBridges.TYPE_SHARE_INBOX_LIST,
                    JSONObject(),
                    DikcizActor.ownerUi("bridges"),
                )
            }.getOrNull()
            addView(TextView(this@DikcizHomeActivity).apply {
                text = "Share inbox: " + (inbox?.optInt("count") ?: 0) +
                    " pending item(s)"
                contentDescription = text
            })
            if (state.optBoolean("corrupt")) {
                addView(
                    policyDialogButton(
                        "Reset bridge state",
                        "policy:bridges:reset",
                    ) {
                        bridgesUpdateFromUi(
                            JSONObject().put("reset", true),
                        )
                        showBridgesSettings(settingsBack = SettingsBack.Keep)
                    },
                )
            }
        }
        val scroll = android.widget.ScrollView(this).apply {
            addView(form)
        }
        val dialog = DikcizDialogs.builder(this)
            .setTitle("Bridges")
            .setView(scroll)
            .setNegativeButton(R.string.dikciz_dialog_close, null)
            .create()
        showActiveDialog(dialog, policyDialog = true, settingsBack = settingsBack)
    }


    /**
     * Privileged settings (T7): phone-only gate enablement,
     * enrolment, caps, notification policy, confirmation
     * approval, dormant-holder reaffirmation and corrupt-state
     * reset. Buttons reuse the policy dialog's real-touch arming
     * and `policy:` semantic IDs so semantic/accessibility gating
     * and redaction apply unchanged. Every mutation goes through
     * privilegedUpdate as the owner-UI actor; the handler refuses
     * every other actor.
     */
    private fun privilegedUpdateFromUi(patch: JSONObject): JSONObject? =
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

    private fun showPrivilegedSettings(settingsBack: SettingsBack = SettingsBack.Clear) {
        DikcizPrivileged.attach(applicationContext)
        deregisterPolicySemanticViews()
        val state = runCatching {
            DikcizPrivilegedCommands.execute(
                applicationContext,
                DikcizPrivileged.TYPE_GET,
                JSONObject(),
                DikcizActor.ownerUi("privileged"),
            )
        }.getOrNull() ?: JSONObject()
        val accessibility =
            state.optJSONObject("accessibility") ?: JSONObject()
        val notification =
            state.optJSONObject("notification") ?: JSONObject()
        val policy = notification.optJSONObject("policy") ?: JSONObject()
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
            fun label(textValue: String) {
                addView(TextView(this@DikcizHomeActivity).apply {
                    text = textValue
                    contentDescription = textValue
                })
            }
            fun field(hint: String, semanticID: String): EditText {
                val edit = EditText(this@DikcizHomeActivity).apply {
                    this.hint = hint
                    contentDescription = hint
                    setSingleLine(true)
                }
                registerAutomationView(semanticID, edit)
                addView(edit)
                return edit
            }
            label(buildString {
                if (state.optBoolean("corrupt")) {
                    append("Gate state is CORRUPT and fails ")
                    append("closed. Reset below to recover.\n")
                }
                append("All gated surfaces are off until enabled ")
                append("here. Enabling suspends pre-existing scoped/")
                append("script holders until reaffirmed.\n\n")
                append("Accessibility: Android ")
                append(
                    if (accessibility.optBoolean("androidEnabled")) {
                        "enabled"
                    } else {
                        "disabled"
                    },
                )
                append(", remote gate ")
                append(
                    if (accessibility.optBoolean("enabled")) "on" else "off",
                )
                append("\nNotifications: Android listener ")
                append(
                    if (notification.optBoolean("androidListenerAccess")) {
                        "granted"
                    } else {
                        "not granted"
                    },
                )
                append(", remote gate ")
                append(
                    if (notification.optBoolean("enabled")) "on" else "off",
                )
                append("\nNotification policy: default ")
                append(policy.optString("defaultMode", "metadata"))
                append(", full/hidden apps ")
                append(policy.optJSONObject("apps")?.length() ?: 0)
                append(", reply ")
                append(policy.optJSONArray("replyAllowedApps")?.length() ?: 0)
                append(", action ")
                append(policy.optJSONArray("actionAllowedApps")?.length() ?: 0)
            })
            // Gate toggles.
            for ((feature, section) in listOf(
                "accessibility" to accessibility,
                "notification" to notification,
            )) {
                val enabled = section.optBoolean("enabled")
                addView(policyDialogButton(
                    if (enabled) {
                        "Disable $feature gate"
                    } else {
                        "Enable $feature gate"
                    },
                    "policy:privileged:$feature:toggle",
                ) {
                    privilegedUpdateFromUi(
                        JSONObject().put(
                            feature,
                            JSONObject().put("enabled", !enabled),
                        ),
                    )
                    showPrivilegedSettings(settingsBack = SettingsBack.Keep)
                })
                val suspended = section.optJSONArray("suspendedHolders")
                if (suspended != null && suspended.length() > 0) {
                    label("Suspended $feature holders: $suspended")
                    for (index in 0 until suspended.length()) {
                        val holder = suspended.optString(index)
                        if (!DikcizPrivilegedCommands.isHolderId(holder)) {
                            continue
                        }
                        addView(policyDialogButton(
                            "Reaffirm $holder",
                            "policy:privileged:$feature:reaffirm:$holder",
                        ) {
                            privilegedUpdateFromUi(
                                JSONObject().put(
                                    "reaffirmHolders",
                                    JSONArray().put("$feature:$holder"),
                                ),
                            )
                            showPrivilegedSettings(settingsBack = SettingsBack.Keep)
                        })
                    }
                    addView(policyDialogButton(
                        "Reaffirm all $feature holders",
                        "policy:privileged:$feature:reaffirm",
                    ) {
                        val entries = JSONArray()
                        for (index in 0 until suspended.length()) {
                            val holder = suspended.optString(index)
                            if (DikcizPrivilegedCommands.isHolderId(holder)) {
                                entries.put("$feature:$holder")
                            }
                        }
                        if (entries.length() > 0) {
                            privilegedUpdateFromUi(
                                JSONObject().put(
                                    "reaffirmHolders", entries,
                                ),
                            )
                        }
                        showPrivilegedSettings(settingsBack = SettingsBack.Keep)
                    })
                }
            }
            addView(policyDialogButton(
                "Open Android Accessibility settings",
                "policy:privileged:accessibility:android-settings",
            ) {
                openAutomationSystemSettings(
                    Settings.ACTION_ACCESSIBILITY_SETTINGS,
                )
            })
            addView(policyDialogButton(
                "Open Android notification listener settings",
                "policy:privileged:notification:android-settings",
            ) {
                openAutomationSystemSettings(
                    Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS,
                )
            })
            // Notification policy authoring.
            label(
                "Notification policy apps: " +
                    (policy.optJSONObject("apps")?.toString() ?: "{}") +
                    "\nReply: " +
                    policy.optJSONArray("replyAllowedApps").toString() +
                    "\nAction: " +
                    policy.optJSONArray("actionAllowedApps").toString() +
                    "\nImportant widgets: " +
                    policy.optJSONArray("importantWidgetAddresses")
                        .toString(),
            )
            val proposedAction =
                notification.optJSONArray("proposedActionAllowedApps")
            if ((proposedAction?.length() ?: 0) > 0) {
                label(
                    "Migration proposals (not applied): action " +
                        proposedAction.toString(),
                )
                addView(policyDialogButton(
                    "Accept migration proposals",
                    "policy:privileged:notification:accept-proposals",
                ) {
                    fun merged(key: String, proposed: JSONArray?) =
                        JSONArray().apply {
                            val current = policy.optJSONArray(key)
                            val seen = mutableSetOf<String>()
                            for (array in listOf(current, proposed)) {
                                if (array == null) continue
                                for (i in 0 until array.length()) {
                                    val value = array.optString(i)
                                    if (seen.add(value)) put(value)
                                }
                            }
                        }
                    privilegedUpdateFromUi(
                        JSONObject().put(
                            "notificationPolicy",
                            JSONObject()
                                .put(
                                    "actionAllowedApps",
                                    merged(
                                        "actionAllowedApps",
                                        proposedAction,
                                    ),
                                )
                        ),
                    )
                    showPrivilegedSettings(settingsBack = SettingsBack.Keep)
                })
            }
            val policyPackage = field(
                "Notification app package",
                "policy:privileged:notification:package",
            )
            val policyMode = field(
                "Mode: metadata, full or hidden",
                "policy:privileged:notification:mode",
            )
            // App picker: the package field doubles as the search
            // filter; no manual package typing needed.
            addView(policyDialogButton(
                "Pick app (field above filters)",
                "policy:privileged:notification:pick-app",
            ) {
                val filter = policyPackage.text.toString()
                    .trim().lowercase()
                val apps = DikcizAppCatalogue.load(
                    packageManager, packageName,
                ).filter { app ->
                    filter.isEmpty() ||
                        app.label.lowercase().contains(filter) ||
                        app.component.packageName.lowercase()
                            .contains(filter)
                }.sortedBy { it.label.lowercase() }.take(100)
                if (apps.isEmpty()) {
                    Toast.makeText(
                        this@DikcizHomeActivity,
                        "No apps match",
                        Toast.LENGTH_SHORT,
                    ).show()
                } else {
                    DikcizDialogs.builder(this@DikcizHomeActivity)
                        .setTitle("Pick app")
                        .setItems(
                            apps.map {
                                "${it.label}\n" +
                                    it.component.packageName
                            }.toTypedArray(),
                        ) { _, which ->
                            policyPackage.setText(
                                apps[which].component.packageName,
                            )
                        }
                        .setNegativeButton(
                            R.string.dikciz_dialog_close, null,
                        )
                        .show()
                }
            })
            for (mode in listOf("metadata", "full", "hidden")) {
                addView(policyDialogButton(
                    "Mode: $mode",
                    "policy:privileged:notification:mode:$mode",
                ) { policyMode.setText(mode) })
            }
            addView(policyDialogButton(
                "Set app notification mode",
                "policy:privileged:notification:set-mode",
            ) {
                val apps = JSONObject(
                    policy.optJSONObject("apps")?.toString() ?: "{}",
                )
                apps.put(
                    policyPackage.text.toString().trim(),
                    policyMode.text.toString().trim(),
                )
                privilegedUpdateFromUi(
                    JSONObject().put(
                        "notificationPolicy",
                        JSONObject().put("apps", apps),
                    ),
                )
                showPrivilegedSettings(settingsBack = SettingsBack.Keep)
            })
            for ((key, labelText) in listOf(
                "replyAllowedApps" to "reply",
                "actionAllowedApps" to "action",
            )) {
                addView(policyDialogButton(
                    "Toggle $labelText-allowed for package above",
                    "policy:privileged:notification:toggle:$labelText",
                ) {
                    val packageName =
                        policyPackage.text.toString().trim()
                    val current = policy.optJSONArray(key)
                    val values = mutableListOf<String>()
                    if (current != null) {
                        for (i in 0 until current.length()) {
                            values += current.optString(i)
                        }
                    }
                    if (packageName in values) {
                        values.remove(packageName)
                    } else if (packageName.isNotEmpty()) {
                        values += packageName
                    }
                    privilegedUpdateFromUi(
                        JSONObject().put(
                            "notificationPolicy",
                            JSONObject().put(key, JSONArray(values)),
                        ),
                    )
                    showPrivilegedSettings(settingsBack = SettingsBack.Keep)
                })
            }
            val widgetAddress = field(
                "Important widget address",
                "policy:privileged:notification:widget-address",
            )
            addView(policyDialogButton(
                "Toggle important widget enrolment",
                "policy:privileged:notification:toggle-widget",
            ) {
                val address = widgetAddress.text.toString().trim()
                val current =
                    policy.optJSONArray("importantWidgetAddresses")
                val values = mutableListOf<String>()
                if (current != null) {
                    for (i in 0 until current.length()) {
                        values += current.optString(i)
                    }
                }
                if (address in values) {
                    values.remove(address)
                } else if (address.isNotEmpty()) {
                    values += address
                }
                privilegedUpdateFromUi(
                    JSONObject().put(
                        "notificationPolicy",
                        JSONObject().put(
                            "importantWidgetAddresses",
                            JSONArray(values),
                        ),
                    ),
                )
                showPrivilegedSettings(settingsBack = SettingsBack.Keep)
            })
            if (state.optBoolean("corrupt")) {
                addView(policyDialogButton(
                    "Reset gate state",
                    "policy:privileged:reset",
                ) {
                    privilegedUpdateFromUi(
                        JSONObject().put("reset", true),
                    )
                    showPrivilegedSettings(settingsBack = SettingsBack.Keep)
                })
            }
        }
        val scroll = android.widget.ScrollView(this).apply {
            addView(form)
        }
        val dialog = DikcizDialogs.builder(this)
            .setTitle("Accessibility & notifications")
            .setView(scroll)
            .setNegativeButton(R.string.dikciz_dialog_close, null)
            .create()
        showActiveDialog(dialog, policyDialog = true, settingsBack = settingsBack)
    }


    /**
     * Data surface settings (T8): phone-only enrolment for
     * content domains, per-widget projection consent and
     * file-index roots. Buttons reuse the policy
     * dialog's real-touch arming and `policy:` semantic IDs.
     * Every mutation goes through dataSurfaceUpdate as the
     * owner-UI actor; the handler refuses enrolment, consent and
     * root changes from every other actor, including the owner
     * token.
     */
    private fun dataSurfaceUpdateFromUi(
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

    private fun showDataSurfaceSettings(settingsBack: SettingsBack = SettingsBack.Clear) {
        DikcizDataSurface.attach(applicationContext)
        deregisterPolicySemanticViews()
        val state = runCatching {
            DikcizDataSurfaceCommands.execute(
                applicationContext,
                DikcizDataSurface.TYPE_GET,
                JSONObject(),
                DikcizActor.ownerUi("dataSurface"),
            )
        }.getOrNull() ?: JSONObject()
        val revision = state.optString("revision")
            .takeIf { it.isNotEmpty() }
        val enrolments = state.optJSONArray("enrolments") ?: JSONArray()
        val consents = state.optJSONArray("widgetConsents") ?: JSONArray()
        val fileIndex = state.optJSONObject("fileIndex") ?: JSONObject()
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
            fun label(textValue: String) {
                addView(TextView(this@DikcizHomeActivity).apply {
                    text = textValue
                    contentDescription = textValue
                })
            }
            fun field(hint: String, semanticID: String): EditText {
                val edit = EditText(this@DikcizHomeActivity).apply {
                    this.hint = hint
                    contentDescription = hint
                    setSingleLine(true)
                }
                registerAutomationView(semanticID, edit)
                addView(edit)
                return edit
            }
            label(buildString {
                if (state.optBoolean("corrupt")) {
                    append("Data surface state is CORRUPT and fails ")
                    append("closed. Reset below to recover.\n")
                }
                append("Content domains are off until enrolled here ")
                append("AND the Android permission is granted. Only ")
                append("READ_CALENDAR and READ_CONTACTS are declared; ")
                append("provider writes stay impossible in this ")
                append("build even if write enrolment is on.\n\n")
                for (index in 0 until enrolments.length()) {
                    val row = enrolments.optJSONObject(index) ?: continue
                    append(row.optString("domain"))
                    append(": read ")
                    append(if (row.optBoolean("readEnrolled")) "enrolled" else "off")
                    append(", write ")
                    append(if (row.optBoolean("writeEnrolled")) "enrolled" else "off")
                    append(", Android read permission ")
                    append(
                        when {
                            !row.optBoolean("readPermissionDeclared") ->
                                "not declared"
                            row.optBoolean("readPermissionGranted") ->
                                "granted"
                            else -> "not granted"
                        },
                    )
                    append("\n")
                }
                append("\nWidget consents: ").append(consents.length())
                append("\nFile index: ")
                append(if (fileIndex.optBoolean("enabled")) "on" else "off")
                append(", roots ")
                append(fileIndex.optJSONArray("roots")?.length() ?: 0)
                append(", entries ")
                append(fileIndex.optInt("indexedEntries"))
                append(", stale ")
                append(fileIndex.optBoolean("stale"))
            })
            // Enrolment toggles.
            for (index in 0 until enrolments.length()) {
                val row = enrolments.optJSONObject(index) ?: continue
                val domain = row.optString("domain")
                for (write in listOf(false, true)) {
                    val enrolled = row.optBoolean(
                        if (write) "writeEnrolled" else "readEnrolled",
                    )
                    val verb = if (write) "write" else "read"
                    addView(policyDialogButton(
                        (if (enrolled) "Disable " else "Enable ") +
                            "$domain $verb enrolment",
                        "policy:dataSurface:enrol:$domain:$verb",
                    ) {
                        val entry = JSONObject()
                            .put("domain", domain)
                            .put("read", row.optBoolean("readEnrolled"))
                            .put("write", row.optBoolean("writeEnrolled"))
                        entry.put(verb, !enrolled)
                        dataSurfaceUpdateFromUi(
                            JSONObject().put(
                                "enrolments", JSONArray().put(entry),
                            ),
                            revision,
                        )
                        showDataSurfaceSettings(settingsBack = SettingsBack.Keep)
                    })
                }
            }
            // One-tap grant: enrol read + Android permission
            // together, so a blocked agenda/contacts widget is
            // fixed from here without hunting two switches.
            for (index in 0 until enrolments.length()) {
                val row = enrolments.optJSONObject(index) ?: continue
                val domain = row.optString("domain")
                val permission = when (domain) {
                    "calendar" -> Manifest.permission.READ_CALENDAR
                    "contacts" -> Manifest.permission.READ_CONTACTS
                    else -> null
                } ?: continue
                val ready = row.optBoolean("readEnrolled") &&
                    row.optBoolean("readPermissionGranted")
                if (ready) continue
                addView(policyDialogButton(
                    "Turn on $domain reading (enrol + permission)",
                    "policy:dataSurface:grant:$domain",
                ) {
                    val entry = JSONObject()
                        .put("domain", domain)
                        .put("read", true)
                        .put("write", row.optBoolean("writeEnrolled"))
                    dataSurfaceUpdateFromUi(
                        JSONObject().put(
                            "enrolments", JSONArray().put(entry),
                        ),
                        revision,
                    )
                    if (checkSelfPermission(permission) !=
                        android.content.pm.PackageManager
                            .PERMISSION_GRANTED
                    ) {
                        requestPermissions(
                            arrayOf(permission),
                            if (domain == "calendar") {
                                AUTOMATION_CALENDAR_PERMISSION_REQUEST_CODE
                            } else {
                                AUTOMATION_CONTACTS_PERMISSION_REQUEST_CODE
                            },
                        )
                    }
                    showDataSurfaceSettings(
                        settingsBack = SettingsBack.Keep,
                    )
                })
            }
            // Per-widget consent authoring. Addresses are the
            // real H/V spelling (1H1V-<widgetId>); the picker
            // lists placed HTML widgets so the owner never has
            // to type one from memory.
            label("Widget consents:")
            val consentLines = DikcizStatusSummary.consentLines(consents)
            if (consentLines.isEmpty()) {
                label("(none)")
            }
            for (index in 0 until consents.length()) {
                val row = consents.optJSONObject(index) ?: continue
                val address = row.optString("widgetAddress")
                val kind = row.optString("kind")
                if (address.isBlank() || kind.isBlank()) continue
                label(
                    DikcizStatusSummary.consentLines(
                        JSONArray().put(row),
                    ).firstOrNull() ?: "$address — $kind",
                )
                addView(policyDialogButton(
                    "Revoke $kind for $address",
                    "policy:dataSurface:consent:revoke:$address:$kind",
                ) {
                    dataSurfaceUpdateFromUi(
                        DikcizDataSurfaceUiPatch.consentPatch(
                            address,
                            kind,
                            false,
                        ),
                        revision,
                    )
                    showDataSurfaceSettings(settingsBack = SettingsBack.Keep)
                })
            }
            label("Add a consent: pick a widget, then a data kind.")
            val consentAddress = field(
                "Widget address (1H1V-widgetId)",
                "policy:dataSurface:consent:address",
            )
            val consentKind = field(
                "Data kind",
                "policy:dataSurface:consent:kind",
            )
            consentKind.setText(DikcizDataSurface.PROJECTION_KINDS.first())
            for (kind in DikcizDataSurface.PROJECTION_KINDS) {
                addView(policyDialogButton(
                    "Kind: $kind",
                    "policy:dataSurface:consent:kind:$kind",
                ) {
                    consentKind.setText(kind)
                })
            }
            val candidates = homeConfiguration?.let {
                DikcizDataSurfaceUiPatch.consentCandidates(it)
            }.orEmpty()
            if (candidates.isEmpty()) {
                label("No placed HTML widgets to consent.")
            }
            for ((address, title) in candidates.take(64)) {
                addView(policyDialogButton(
                    "Pick $address" +
                        if (title.isNotEmpty()) " ($title)" else "",
                    "policy:dataSurface:consent:pick:$address",
                ) {
                    consentAddress.setText(address)
                })
            }
            fun consentPatch(enabled: Boolean) {
                dataSurfaceUpdateFromUi(
                    DikcizDataSurfaceUiPatch.consentPatch(
                        consentAddress.text.toString(),
                        consentKind.text.toString(),
                        enabled,
                    ),
                    revision,
                )
                showDataSurfaceSettings(settingsBack = SettingsBack.Keep)
            }
            addView(policyDialogButton(
                "Consent widget", "policy:dataSurface:consent:add",
            ) { consentPatch(true) })
            addView(policyDialogButton(
                "Revoke widget consent",
                "policy:dataSurface:consent:remove",
            ) { consentPatch(false) })
            // File index authoring. Status roots are objects;
            // the patch carries plain path strings (helper).
            label(
                "File index roots (metadata only, never " +
                    "contents; removing a root purges its " +
                    "indexed entries):\n" +
                    DikcizDataSurfaceUiPatch
                        .rootStrings(fileIndex)
                        .joinToString("\n")
                        .ifEmpty { "(none)" },
            )
            val rootField = field(
                "Absolute root path (bounded subtree)",
                "policy:dataSurface:fileIndex:root",
            )
            for (preset in listOf(
                "/storage/emulated/0/Download",
                "/storage/emulated/0/Documents",
                "/storage/emulated/0/DCIM",
            )) {
                addView(policyDialogButton(
                    "Root: $preset",
                    "policy:dataSurface:fileIndex:root:$preset",
                ) { rootField.setText(preset) })
            }
            fun rootsPatch(add: Boolean) {
                dataSurfaceUpdateFromUi(
                    DikcizDataSurfaceUiPatch.rootsPatch(
                        fileIndex,
                        rootField.text.toString(),
                        add,
                    ),
                    revision,
                )
                showDataSurfaceSettings(settingsBack = SettingsBack.Keep)
            }
            addView(policyDialogButton(
                "Add file root", "policy:dataSurface:fileIndex:addRoot",
            ) { rootsPatch(true) })
            addView(policyDialogButton(
                "Remove file root",
                "policy:dataSurface:fileIndex:removeRoot",
            ) { rootsPatch(false) })
            val indexEnabled = fileIndex.optBoolean("enabled")
            addView(policyDialogButton(
                if (indexEnabled) {
                    "Disable file index (deletes stored index)"
                } else {
                    "Enable file index"
                },
                "policy:dataSurface:fileIndex:toggle",
            ) {
                dataSurfaceUpdateFromUi(
                    DikcizDataSurfaceUiPatch
                        .fileIndexEnabledPatch(!indexEnabled),
                    revision,
                )
                showDataSurfaceSettings(settingsBack = SettingsBack.Keep)
            })
            addView(policyDialogButton(
                "Rebuild file index",
                "policy:dataSurface:fileIndex:rebuild",
            ) {
                runCatching {
                    DikcizDataSurfaceCommands.execute(
                        applicationContext,
                        DikcizDataSurface.TYPE_FILE_INDEX_REBUILD,
                        JSONObject(),
                        DikcizActor.ownerUi("dataSurface"),
                    )
                }.onFailure { exception ->
                    Toast.makeText(
                        this@DikcizHomeActivity,
                        DikcizUserErrors.message(exception, "File index rebuild failed"),
                        Toast.LENGTH_LONG,
                    ).show()
                }
                showDataSurfaceSettings(settingsBack = SettingsBack.Keep)
            })
            if (state.optBoolean("corrupt")) {
                addView(policyDialogButton(
                    "Reset data surface state",
                    "policy:dataSurface:reset",
                ) {
                    dataSurfaceUpdateFromUi(
                        JSONObject().put("reset", true),
                    )
                    showDataSurfaceSettings(settingsBack = SettingsBack.Keep)
                })
            }
        }
        val scroll = android.widget.ScrollView(this).apply {
            addView(form)
        }
        val dialog = DikcizDialogs.builder(this)
            .setTitle("Data surface")
            .setView(scroll)
            .setNegativeButton(R.string.dikciz_dialog_close, null)
            .create()
        showActiveDialog(dialog, policyDialog = true, settingsBack = settingsBack)
    }

    /**
     * Token lifecycle: expiry/rotation policy, dormant-holder
     * reaffirmation, listener heal and expired-token prune.
     * Phone-only; buttons reuse the policy dialog real-touch
     * arming.
     */
    private fun showLifecycleSettings(settingsBack: SettingsBack = SettingsBack.Clear) {
        deregisterPolicySemanticViews()
        val actor = DikcizActor.ownerUi("lifecycle")
        fun execute(type: String, request: JSONObject): JSONObject =
            DikcizLifecycleCommands.execute(
                applicationContext, type, request, actor,
            )
        val state = runCatching {
            DikcizLifecycleCommands.adminGet(applicationContext)
        }.getOrElse { JSONObject() }
        val policy = state.optJSONObject("tokenPolicy") ?: JSONObject()
        val health = state.optJSONObject("health") ?: JSONObject()
        fun toast(message: String) {
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        }
        fun update(patch: JSONObject) {
            runCatching {
                DikcizLifecycleCommands.adminUpdate(
                    applicationContext,
                    patch.put(
                        "expectedRevision",
                        state.optString("revision"),
                    ),
                )
            }.onSuccess { toast("Token lifecycle saved") }
                .onFailure {
                    toast(DikcizUserErrors.message(it, "Token lifecycle update failed"))
                }
            showLifecycleSettings(settingsBack = SettingsBack.Keep)
        }
        fun background(label: String, action: () -> JSONObject) {
            Thread {
                val message = runCatching {
                    label + ": " + action().toString().take(300)
                }.getOrElse {
                    DikcizUserErrors.message(it, "$label failed")
                }
                mainHandler.post { toast(message) }
            }.start()
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                standardPadding(), NO_PADDING, standardPadding(),
                NO_PADDING,
            )
            fun label(textValue: String) {
                addView(TextView(this@DikcizHomeActivity).apply {
                    text = textValue
                    contentDescription = textValue
                })
            }
            fun field(
                hint: String,
                semanticID: String,
                initial: String = "",
            ): EditText {
                val edit = EditText(this@DikcizHomeActivity).apply {
                    this.hint = hint
                    contentDescription = hint
                    setSingleLine(true)
                    setText(initial)
                }
                registerAutomationView(semanticID, edit)
                addView(edit)
                return edit
            }
            label(
                "Token expiry/rotation policy, dormant-holder " +
                    "reaffirmation and listener health.\n" +
                    "Health: degraded=" +
                    health.optBoolean("degraded") +
                    " restarts=" + health.optInt("restarts") +
                    " lastError=" + health.optString("lastError") +
                    "\nSuspended holders: " +
                    (state.optJSONArray("suspendedHolders")
                        ?: JSONArray()),
            )
            val suspended = state.optJSONArray("suspendedHolders")
            if (suspended != null) {
                for (index in 0 until suspended.length()) {
                    val holder = suspended.optString(index)
                    if (!DikcizBridgeCommands.isHolderId(holder)) {
                        continue
                    }
                    addView(policyDialogButton(
                        "Reaffirm $holder",
                        "policy:lifecycle:reaffirm:$holder",
                    ) {
                        update(
                            JSONObject().put(
                                "reaffirmHolders",
                                JSONArray().put(holder),
                            ),
                        )
                    })
                }
            }
            label("\nToken policy")
            val expiryWarning = field(
                "Expiry warning days",
                "policy:lifecycle:expiry-warning-days",
                policy.optInt("expiryWarningDays", 14).toString(),
            )
            val rotationAge = field(
                "Rotation age days",
                "policy:lifecycle:rotation-age-days",
                policy.optInt("rotationAgeDays", 90).toString(),
            )
            addView(policyDialogButton(
                "Save token policy",
                "policy:lifecycle:token-policy-save",
            ) {
                update(
                    JSONObject().put(
                        "tokenPolicy",
                        JSONObject()
                            .put(
                                "expiryWarningDays",
                                expiryWarning.text.toString()
                                    .trim().toIntOrNull() ?: 14,
                            )
                            .put(
                                "rotationAgeDays",
                                rotationAge.text.toString()
                                    .trim().toIntOrNull() ?: 90,
                            ),
                    ),
                )
            })
            addView(policyDialogButton(
                "Heal listeners now",
                "policy:lifecycle:heal",
            ) {
                background("Listener heal") {
                    execute(
                        DikcizLifecycle.TYPE_LISTENER_HEAL,
                        JSONObject(),
                    )
                }
            })
            addView(policyDialogButton(
                "Prune expired tokens",
                "policy:lifecycle:prune-expired",
            ) {
                background("Prune expired tokens") {
                    execute(
                        DikcizLifecycle.TYPE_TOKEN_LIFECYCLE,
                        JSONObject().put("action", "pruneExpired"),
                    )
                }
            })
            if (state.optBoolean("corrupt")) {
                addView(policyDialogButton(
                    "Reset corrupt token lifecycle state",
                    "policy:lifecycle:reset",
                ) {
                    update(JSONObject().put("reset", true))
                })
            }
        }
        val scroll = android.widget.ScrollView(this).apply {
            addView(form)
        }
        val dialog = DikcizDialogs.builder(this)
            .setTitle("Token lifecycle")
            .setView(scroll)
            .setNegativeButton(R.string.dikciz_dialog_close, null)
            .create()
        showActiveDialog(dialog, policyDialog = true, settingsBack = settingsBack)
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
        DikcizHomeProcessCache.process
            .recordStopped(SystemClock.elapsedRealtime())
        mainHandler.removeCallbacks(cacheNeighborPageRunnable)
        appWidgetHost.stopListening()
        DikcizAutomationEventBus.setConfigurationChangeListener(applicationContext, null)
        DikcizAutomationEventBus.setEventListener(applicationContext, null)
        stopConfigurationObserver()
        dikcizLogger.info(EVENT_ACTIVITY_STOPPED)
        super.onStop()
    }

    override fun onDestroy() {
        lifecycleNetworkCallback?.let { callback ->
            runCatching {
                getSystemService(
                    android.net.ConnectivityManager::class.java,
                )?.unregisterNetworkCallback(callback)
            }
        }
        lifecycleNetworkCallback = null
        if (DikcizLifecycle.healCallback != null) {
            DikcizLifecycle.healCallback = null
        }
        unregisterReceiver(appGroupPackageReceiver)
        DikcizAgentCards.removeListener(agentCardListener)
        DikcizDeviceAccessActivity.detachHost(automationInstanceID)
        DikcizLocalCommands.detach(automationInstanceID)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            systemBackCallback?.let(onBackInvokedDispatcher::unregisterOnBackInvokedCallback)
            systemBackCallback = null
        }
        controlConfigFileObservers.forEach(ConfigurationFileObserver::stopWatching)
        controlConfigFileObservers.clear()
        mainHandler.removeCallbacks(pollControlConfigurationRunnable)
        mainHandler.removeCallbacks(restartControlPlanesRunnable)
        // A queued drop must finish its atomic write after activity destruction.
        configurationPollExecutor.shutdown()
        lifecycleExecutor.shutdown()
        dockExecutor.shutdown()
        catalogueExecutor.shutdown()
        mainHandler.removeCallbacks(hidePageIndicatorsRunnable)
        mainHandler.removeCallbacks(retryControlPlaneStartRunnable)
        mainHandler.removeCallbacks(agentCardTimerRunnable)
        DikcizAccessibilityAutomation.publishAgentCardBounds(null)
        DikcizAutomationEventBus.setHtmlDomPatchListener(applicationContext, null)
        DikcizAutomationEventBus.setRemoteEventListener(applicationContext, null)
        mcpControlPlane.stop()
        automationControlPlane.stop()
        // Clear the remote-demand provider only if this instance
        // still owns it (a recreated activity may already have
        // registered its own), then re-resolve so a destroyed
        // control plane stops arming the transitions tier.
        if (remoteDemandProvider != null &&
            DikcizAccessibilityDemandCoordinator.remoteDemandProvider ===
            remoteDemandProvider
        ) {
            DikcizAccessibilityDemandCoordinator.remoteDemandProvider = null
            DikcizAccessibilityDemandCoordinator.syncAsync(
                applicationContext,
            )
        }
        remoteDemandProvider = null
        controlPlanesStarted = false
        DikcizControlPlaneService.setListenersRunning(this, false)
        DikcizControlPlaneService.detachHost(this)
        // The keepalive stays up across recreation (the restart command
        // recreates this activity; the next instance rebinds the
        // listeners and reattaches as host). A permanent destroy stops
        // it: the listeners it exists for are gone with this activity,
        // and an ongoing notification must not outlive them.
        if (isFinishing || (!isChangingConfigurations && !isRemoteRestartScheduled)) {
            DikcizControlPlaneService.stop(this)
        }
        DikcizAccessibilityAutomation.publishDockBounds(null)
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
            reloadConfiguration(false)
            homeConfiguration?.let(::syncAutomationService)
        }
        if (requestCode == FULL_DEVICE_ACCESS_PERMISSION_REQUEST_CODE) {
            reloadConfiguration(false)
            homeConfiguration?.let(::syncAutomationService)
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
        return false
    }

    private fun refreshSystemBackCallback() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return
        }
        systemBackCallback?.let(onBackInvokedDispatcher::unregisterOnBackInvokedCallback)
        systemBackCallback = null
        if (!appDrawer.isOpen) {
            return
        }
        val callback = OnBackInvokedCallback { handleLauncherBack() }
        systemBackCallback = callback
        // Overlay priority: Back closes the drawer (and its
        // keyboard, via closeAppDrawer) in one press instead of
        // the IME consuming the first press to hide itself and
        // leaving the drawer open for a second.
        onBackInvokedDispatcher.registerOnBackInvokedCallback(
            OnBackInvokedDispatcher.PRIORITY_OVERLAY,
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
        appDrawer.iconProvider = { component, sizePixels ->
            appIconCache.icon(component, sizePixels)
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

    private fun configurePageIndicators(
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
        // Collapse the rail when its axis has fewer than two pages: no dot is
        // drawn and the space returns to the grid. Page creation stays
        // reachable through the launcher control sheet (Add page actions),
        // and automation long-press on the registered rail view still works
        // because the view remains in the hierarchy.
        val eligible = pageTitles.size >= MINIMUM_PAGES_FOR_RAIL &&
            mode != DikcizPageIndicatorMode.Hidden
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
        indicator.visibility = if (eligible) View.VISIBLE else View.GONE
        // Only an in-layout rail earns the grid's outer-padding credit.
        // Overlay rails float over the canvas and hidden rails are gone, so
        // the grid keeps the full area in both modes.
        val railInLayout = eligible && mode != DikcizPageIndicatorMode.Overlay &&
            mode != DikcizPageIndicatorMode.AutoHide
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

    private fun showPageIndicatorsTemporarily() {
        mainHandler.removeCallbacks(hidePageIndicatorsRunnable)
        listOf(
            horizontalPageIndicator to horizontalIndicatorEligible,
            verticalPageIndicator to verticalIndicatorEligible,
        ).forEach { (indicator, eligible) ->
            if (eligible) {
                indicator.animate().cancel()
                indicator.isAutoHidden = false
                indicator.alpha = ENABLED_WIDGET_ALPHA
                indicator.visibility = View.VISIBLE
            }
        }
        mainHandler.postDelayed(
            hidePageIndicatorsRunnable,
            PAGE_INDICATOR_AUTO_HIDE_DELAY_MILLISECONDS,
        )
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
                ::deliverAutomationEventToHtmlWidgets,
            )
        }
    }

    override fun onKeepaliveDisabled() {
        dikcizLogger.info(EVENT_CONTROL_KEEPALIVE_DISABLED)
    }

    override fun onControlPlaneServiceStarted() {
        mainHandler.post {
            if (!isDestroyed && !isFinishing) {
                startControlPlanesIfNeeded()
            }
        }
    }

    /**
     * Self-healing rebind: a listener whose accept loop died or whose
     * socket closed while the activity believes it is started is restarted
     * instead of leaving the MCP backend answering 502 until Home is
     * reopened. Rate-limited so a persistently unbindable port cannot churn.
     */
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
            scheduleControlPlaneStartRetry()
            return
        }
        DikcizAutomationEventBus.setRemoteEventListener(
            applicationContext,
            ::publishAutomationEvent,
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
        // existing ingress path is untouched.
        DikcizTsnetNode.startAsync(
            this,
            listenerConfiguration.mcpPort,
            listenerConfiguration.websocketPort,
            remoteAuthValid = authStatus.enabled && authStatus.valid,
        ) { error ->
            if (error != null && error != "disabled") {
                dikcizLogger.warn(
                    "tsnet_node_start_failed",
                    mapOf(FIELD_ERROR_CLASS to error),
                )
            }
        }
    }

    private fun startControlConfigurationObserver() {
        if (controlConfigFileObservers.isNotEmpty() || !homeConfigStore.hasSharedStorageAccess()) return
        replaceControlConfigurationObservers()
        mainHandler.post(pollControlConfigurationRunnable)
    }

    private fun replaceControlConfigurationObservers() {
        controlConfigFileObservers.forEach(ConfigurationFileObserver::stopWatching)
        controlConfigFileObservers.clear()
        val root = homeConfigStore.configurationFile.parentFile ?: return
        listOf(root, File(root, DikcizRemoteAccessAuth.CONTROL_DIRECTORY_NAME))
            .filter(File::isDirectory)
            .forEach { directory ->
                controlConfigFileObservers += ConfigurationFileObserver(
                    directory,
                    ::scheduleControlConfigurationRefresh,
                ).also(ConfigurationFileObserver::startWatching)
            }
    }

    private fun scheduleControlConfigurationRefresh() {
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

    private fun pollControlConfiguration() {
        if (isDestroyed || isFinishing) return
        configurationPollExecutor.execute {
            val fingerprint = try {
                val root = homeConfigStore.configurationFile.parentFile
                val directory = File(root, DikcizRemoteAccessAuth.CONTROL_DIRECTORY_NAME)
                directoryFingerprint(directory, emptySet())
            } catch (exception: RuntimeException) {
                // Keep the watchdog alive on a fingerprint failure.
                controlConfigFingerprint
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
        val manager = getSystemService(
            android.net.ConnectivityManager::class.java,
        ) ?: return
        val callback =
            object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(
                    network: android.net.Network,
                ) {
                    mainHandler.post { onLifecycleNetworkChanged() }
                }

                override fun onLinkPropertiesChanged(
                    network: android.net.Network,
                    linkProperties: android.net.LinkProperties,
                ) {
                    mainHandler.post { onLifecycleNetworkChanged() }
                }

                override fun onLost(network: android.net.Network) {
                    mainHandler.post { publishLifecycleHealth() }
                }
            }
        lifecycleNetworkCallback = callback
        runCatching {
            manager.registerNetworkCallback(
                android.net.NetworkRequest.Builder().build(),
                callback,
            )
        }
    }

    private fun onLifecycleNetworkChanged() {
        if (isDestroyed || isFinishing) return
        publishLifecycleHealth()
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

    private fun pollControlConfigurationOnMain(fingerprint: String?) {
                publishLifecycleHealth()
                // Watchdog: this poll keeps running while Home is
                // backgrounded, so a dead listener or a stopped keepalive
                // service heals without the owner reopening Home.
                if (controlPlanesStarted && !controlPlanesHealthy()) {
                    healControlPlanes(REASON_LISTENER_UNHEALTHY)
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
    private fun restartControlPlanes() {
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
        // behind this stop) if it is enabled.
        DikcizTsnetNode.stopAsync()
        DikcizControlPlaneService.setListenersRunning(this, false)
        mainHandler.removeCallbacks(retryControlPlaneStartRunnable)
        isControlPlaneStartRetryScheduled = false
        DikcizAutomationEventBus.setRemoteEventListener(applicationContext, null)
        mcpControlPlane.stop()
        automationControlPlane.stop()
        controlPlanesStarted = false
        DikcizRuntimeState.transports = null
        controlPlaneStartAttemptsRemaining = CONTROL_PLANE_START_ATTEMPTS
        startControlPlanesIfNeeded()
    }

    private fun scheduleControlPlaneStartRetry() {
        val delayMilliseconds = if (controlPlaneStartAttemptsRemaining == NO_CONTROL_PLANE_START_ATTEMPTS) {
            CONTROL_PLANE_RECOVERY_RETRY_DELAY_MILLISECONDS
        } else {
            controlPlaneStartAttemptsRemaining -= ONE_CONTROL_PLANE_START_ATTEMPT
            CONTROL_PLANE_START_RETRY_DELAY_MILLISECONDS
        }
        isControlPlaneStartRetryScheduled = true
        mainHandler.postDelayed(
            retryControlPlaneStartRunnable,
            delayMilliseconds,
        )
    }

    private fun startConfigurationObserver() {
        if (configurationFileObservers.isNotEmpty()) {
            dikcizLogger.debug(EVENT_CONFIGURATION_OBSERVER_ALREADY_RUNNING)
            return
        }
        replaceConfigurationObservers(homeConfiguration ?: return)
        dikcizLogger.info(EVENT_CONFIGURATION_OBSERVER_STARTED)
    }

    private fun startConfigurationErrorObserver() {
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

    private fun stopConfigurationObserver() {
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
            .filterNot { file -> file.name in ignoredNames }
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
    private fun refreshLoadedConfigurationFingerprints(configuration: HomeConfiguration) {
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
        if (hasSameConfiguration && !needsHomeSurface) {
            if (shouldRefreshRenderingAssets) {
                refreshRenderingAssets()
                return
            }
            dikcizLogger.debug(EVENT_CONFIGURATION_RELOAD_UNCHANGED)
            refreshRenderedScriptDashboardStatuses(configuration)
            return
        }
        dikcizLogger.configure(configuration.logging)
        if (hasSameStaticConfiguration && !needsHomeSurface) {
            val previous = checkNotNull(previousConfiguration)
            homeConfiguration = configuration
            deliverHtmlWidgetStateUpdates(previous, configuration)
            replaceConfigurationObservers(configuration)
            refreshRenderedScriptDashboardStatuses(configuration)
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
        if (homeConfiguration == null || showFatalError) {
            // The error surface replaces the home; a recreated
            // instance must not seed the configuration that just
            // failed validation back onto the screen.
            DikcizHomeProcessCache.process.invalidateConfiguration()
            showConfigurationError(exception as? HomeConfigException ?: HomeConfigException("Configuration reload failed"))
            return
        }
        Toast.makeText(
                this,
                DikcizUserErrors.message(exception, "Configuration update failed"),
                Toast.LENGTH_LONG,
            ).show()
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

    private fun configurationForCurrentMode(selectHome: Boolean): HomeConfiguration {
        try {
            DikcizBackups.recover(applicationContext)
        } catch (exception: Exception) {
            dikcizLogger.error("backup_recovery_failed", mapOf("error_class" to exception.javaClass.simpleName))
            throw HomeConfigException("Restore recovery needs attention. Current configuration has not been loaded.")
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
        if (configuration.selectedPageID == configuration.homePageID) {
            return configuration
        }
        val homeSelection = configuration.copy(selectedPageID = configuration.homePageID)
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

    private fun renderConfiguration(refreshAssets: Boolean = false) {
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
                    }
                }
            }
        }
        renderAgentCards()
    }

    private fun showCachedPage(
        configuration: HomeConfiguration,
        selectedPage: HomePage,
        animateTransition: Boolean = true,
    ) {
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
        val previousCanvas = widgetContainer
        val previousPage = configuration.pages.firstOrNull { page ->
            cachedPageCanvases[page.id] === previousCanvas
        }
        val pageCanvas = cachedPageCanvases[selectedPage.id]
            ?: createCachedPageCanvas(configuration, selectedPage)
        val previousTranslationX = previousCanvas.translationX
        val previousTranslationY = previousCanvas.translationY
        val destinationWasVisible = pageCanvas.visibility == View.VISIBLE
        val destinationTranslationX = pageCanvas.translationX
        val destinationTranslationY = pageCanvas.translationY
        val animateTransition = animateTransition &&
            previousCanvas !== pageCanvas && previousPage != null &&
            previousCanvas.width > 0
        cachedPageCanvases.values.forEach { canvas ->
            canvas.animate().cancel()
            canvas.translationX = 0f
            canvas.translationY = 0f
            canvas.visibility = if (canvas === pageCanvas || (animateTransition && canvas === previousCanvas)) {
                View.VISIBLE
            } else {
                View.INVISIBLE
            }
        }
        widgetContainer = pageCanvas
        if (animateTransition && previousPage != null) {
            val horizontal = previousPage.position.column != selectedPage.position.column
            val direction = if (horizontal) {
                (selectedPage.position.column - previousPage.position.column).compareTo(0)
            } else {
                (selectedPage.position.row - previousPage.position.row).compareTo(0)
            }
            val offsetX = if (horizontal) direction * pageCanvasHost.width.toFloat() else 0f
            val offsetY = if (horizontal) 0f else direction * pageCanvasHost.height.toFloat()
            previousCanvas.visibility = View.VISIBLE
            previousCanvas.translationX = previousTranslationX
            previousCanvas.translationY = previousTranslationY
            pageCanvas.translationX = if (destinationWasVisible) destinationTranslationX else offsetX
            pageCanvas.translationY = if (destinationWasVisible) destinationTranslationY else offsetY
            pageCanvas.animate()
                .translationX(0f).translationY(0f)
                .setDuration(PAGE_TRANSITION_DURATION_MILLISECONDS)
                .setInterpolator(DecelerateInterpolator())
                .start()
            previousCanvas.animate()
                .translationX(-offsetX).translationY(-offsetY)
                .setDuration(PAGE_TRANSITION_DURATION_MILLISECONDS)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction {
                    if (widgetContainer !== previousCanvas) previousCanvas.visibility = View.INVISIBLE
                    previousCanvas.translationX = 0f
                    previousCanvas.translationY = 0f
                }
                .start()
        }
        providerAutomationViews.clear()
        cachedPageAutomationViews.values.forEach { views ->
            views.keys.forEach(automationViews::remove)
        }
        cachedPageAutomationViews[selectedPage.id]?.let(automationViews::putAll)
        refreshCachedHtmlWidgets(selectedPage, pageCanvas)
        configurePageIndicators(configuration, selectedPage)
        registerAutomationView(SEMANTIC_ID_PAGE_CANVAS, widgetContainer)
        setEditingControlsEnabled(!isSafeMode)
        pageScrollView.scrollTo(SCROLL_X_ORIGIN, SCROLL_Y_ORIGIN)
        configureLauncherControl()
        publishAutomationUIRendered()
    }

    private fun createCachedPageCanvas(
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
                if (page.locked || isSafeMode) {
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
                    if (page.locked || isSafeMode) false else {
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

    private fun refreshCachedHtmlWidgets(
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
    private fun applyLauncherBackground(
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
                if (page.locked || isSafeMode) {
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
        val isEditingLocked = isSafeMode || isPageLocked || widget.locked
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
            layoutParams = widgetLayoutParams(widget).apply {
                if (drawsNativeFrame) {
                    dikcizStyleRenderer.applyMargins(this, frameStyle)
                }
            }
            alpha = if (isEnabled) ENABLED_WIDGET_ALPHA else DISABLED_WIDGET_ALPHA
            background = if (drawsNativeFrame) dikcizStyleRenderer.createBackground(frameStyle) else null
            contentDescription = widget.title
            resizeTouchCapture = { event ->
                !isEditingLocked && shouldCaptureWidgetResizeTouch(this, event)
            }
            setOnLongClickListener {
                if (widget is HtmlHomeWidget) {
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
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    if (isContentOwnedSurface) {
                        FrameLayout.LayoutParams.MATCH_PARENT
                    } else {
                        FrameLayout.LayoutParams.WRAP_CONTENT
                    },
                )
                orientation = LinearLayout.VERTICAL
                if (widget is AppHomeWidget || widget is AppGroupHomeWidget) {
                    gravity = Gravity.CENTER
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
                    is ScriptDashboardHomeWidget -> addScriptDashboardWidgetContent(this, widget, style)
                }
                if (!isEnabled) {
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

    private fun View.configureWidgetTapAction(
        widget: HomeWidget,
        isEditingLocked: Boolean,
    ) {
        if (isEditingLocked) {
            return
        }
        when (widget) {
            is HtmlHomeWidget -> Unit
            is ScriptDashboardHomeWidget -> Unit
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
     * provider view, or the script dashboard, keeps the narrow top edge, because covering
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
                val component = ComponentName.unflattenFromString(widget.component)
                    ?: return null
                if (!resolvesActivity(component)) {
                    return null
                }
                { launchExplicitComponent(component) }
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
        return View(this).apply {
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
                showWidgetEditActions(widget, widgetView)
                true
            }
            if (onTap != null) {
                setOnClickListener { onTap() }
            }
            setOnTouchListener { view, event ->
                handleWidgetMoveTouch(
                    widget,
                    widgetView,
                    event,
                    isTopLevel = true,
                    pressTarget = view,
                    onTap = { view.performClick() },
                )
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

    private fun showWidgetEditActions(requestedWidget: HomeWidget, widgetView: View) {
        val widget = homeConfiguration?.selectedPage()?.findWidget(requestedWidget.id) ?: return
        if (selectedPageOrWidgetIsLocked(widget.id)) {
            return
        }
        activeWidgetResize?.let(::finishWidgetResize)
        clearPendingWidgetMove()
        dismissWidgetEditActions()
        val actionsView = LinearLayout(this).apply {
            gravity = Gravity.END
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), standardPadding(), standardPadding(), standardPadding())
            minimumWidth = densityPixels(WIDGET_EDIT_MINIMUM_WIDTH_DP)
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = densityPixels(WIDGET_EDIT_CORNER_RADIUS_DP).toFloat()
                setColor(DikcizUiStyle.BACKGROUND)
            }
            addView(TextView(this@DikcizHomeActivity).apply {
                text = widget.title
                textSize = 18f
                setTextColor(DikcizUiStyle.FOREGROUND)
                setPadding(standardPadding(), NO_PADDING, standardPadding(), standardPadding())
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            addView(createWidgetEditButtons(widget, widgetView))
        }
        val actionsPopup = PopupWindow(
            actionsView,
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
            true,
        ).apply {
            isOutsideTouchable = true
        }
        actionsPopup.setOnDismissListener {
            clearDismissedWidgetEdit(actionsPopup, widget.id)
        }
        activeWidgetEdit = ActiveWidgetEdit(widget.id, widgetView, actionsView, actionsPopup)
        val popupPlacement = showWidgetEditActionsPopup(actionsPopup, actionsView, widgetView)
        dikcizLogger.debug(
            EVENT_WIDGET_EDIT_ACTIONS_SHOWN,
            mapOf(
                FIELD_POPUP_PLACEMENT to popupPlacement,
                FIELD_WIDGET_ID to widget.id,
            ),
        )
        publishAutomationUIRendered()
    }

    private fun showWidgetEditActionsPopup(
        actionsPopup: PopupWindow,
        actionsView: View,
        widgetView: View,
    ): String {
        actionsView.measure(
            View.MeasureSpec.makeMeasureSpec(pageScrollView.width, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(pageScrollView.height, View.MeasureSpec.AT_MOST),
        )
        val pageBounds = Rect()
        val widgetBounds = Rect()
        pageScrollView.getGlobalVisibleRect(pageBounds)
        widgetView.getGlobalVisibleRect(widgetBounds)
        if (widgetBounds.bottom + actionsView.measuredHeight <= pageBounds.bottom) {
            actionsPopup.showAsDropDown(widgetView)
            return POPUP_PLACEMENT_BELOW
        }
        actionsPopup.showAsDropDown(
            widgetView,
            NO_PADDING,
            -widgetView.height - actionsView.measuredHeight,
        )
        return POPUP_PLACEMENT_ABOVE
    }

    private fun createWidgetEditButtons(widget: HomeWidget, widgetView: View): LinearLayout {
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
                is ScriptDashboardHomeWidget -> null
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

    private fun dismissWidgetEditActions() {
        val activeEdit = activeWidgetEdit ?: return
        activeWidgetEdit = null
        clearWidgetEditAutomationViews(activeEdit.widgetID)
        activeEdit.actionsPopup.dismiss()
        publishAutomationUIRendered()
    }

    private fun clearDismissedWidgetEdit(actionsPopup: PopupWindow, widgetID: String) {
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
    private fun clearWidgetEditAutomationViews(widgetID: String) {
        listOf(
            moveSemanticID(widgetID),
            resizeSemanticID(widgetID),
            htmlWidgetFitContentSemanticID(widgetID),
            appearanceActionSemanticID(widgetID),
            editSemanticID(widgetID),
            deleteSemanticID(widgetID),
            lockSemanticID(widgetID),
        ).forEach(automationViews::remove)
    }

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
                    clearPendingWidgetMove(widgetView)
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
                        showWidgetEditActions(widget, widgetView)
                    } else {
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

    private fun clearPendingWidgetMove(widgetView: View? = null) {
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

    private fun nativeGrid(): DikcizNativeGrid {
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

    private fun clearWidgetResizeState() {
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

    private fun finishWidgetResize(activeResize: ActiveWidgetResize) {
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
    private fun requestedCell(span: DikcizGridSpan): DikcizGridRectangle {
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
        val widgetAddress = page.scriptWidgetAddress(widget).persistedValue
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
                { target ->
                    when (target) {
                        DikcizDataConsentPrompt.NextStepTarget
                            .DataSurface -> showDataSurfaceSettings()
                        DikcizDataConsentPrompt.NextStepTarget
                            .Privileged -> showPrivilegedSettings()
                    }
                },
            ),
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    private fun showHtmlWidgetActions(pageID: String, widgetID: String) {
        val page = homeConfiguration?.selectedPage() ?: return
        val widget = page.findWidget(widgetID) as? HtmlHomeWidget ?: return
        if (page.id != pageID || selectedPageOrWidgetIsLocked(widget.id)) return
        val frame = automationViews[widgetSemanticID(widget.id)] ?: return
        showWidgetEditActions(widget, frame)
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
        val widget = homeConfiguration?.scriptWidgetTarget(sourceWidgetAddress)?.let { target ->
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
                    mapOf(
                        FIELD_SCRIPT_ID to widgetID,
                        FIELD_SCRIPT_KIND to SCRIPT_KIND_HTML,
                        FIELD_WIDGET_ID to widgetID,
                    ),
                )
            } finally {
                recoveringHtmlWidgetIDs.remove(widgetID)
            }
        }
    }

    private fun updateHtmlSubscribedEventTypes(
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

    private fun deliverAutomationEventToHtmlWidgets(event: DikcizAutomationEvent) {
        if (event.type !in htmlSubscribedEventTypes) {
            // No widget subscribes to this type: skip the main-
            // thread post and the placed-content document entirely.
            // The remote html-widget feed still publishes, but only
            // when a client is connected to receive it, and under
            // the same placed-content gate/hidden check the posted
            // path applies before publishing.
            val widgetActor = DikcizActor(
                DikcizActorKind.HtmlWidget, "placed",
            )
            DikcizPrivileged.attach(applicationContext)
            if (automationControlPlane.hasClients() &&
                DikcizAutomationEventAccess.mayDeliver(
                    widgetActor, event,
                    DikcizHiddenApps.visibleTo(
                        applicationContext, widgetActor,
                    ),
                )
            ) {
                automationControlPlane.publish(
                    DikcizAutomationControlPlane.EVENT_HTML_WIDGET_EVENT,
                    mapOf(
                        DikcizAutomationControlPlane.EVENT_FIELD_EVENT to
                            DikcizAutomationEventAccess
                                .placedContentEvent(event).toDocument(),
                    ),
                    feedType = event.name,
                )
            }
            return
        }
        mainHandler.post {
            if (isFinishing || homeConfiguration == null) {
                return@post
            }
            // Privileged-bridge events recheck the second gate
            // for placed content (T7 review B2); widgets hold no
            // hidden authority, so a hidden app's event is
            // withheld whole rather than metadata-stripped.
            val widgetActor = DikcizActor(
                DikcizActorKind.HtmlWidget, "placed",
            )
            DikcizPrivileged.attach(applicationContext)
            if (!DikcizAutomationEventAccess.mayDeliver(
                    widgetActor, event,
                    DikcizHiddenApps.visibleTo(
                        applicationContext, widgetActor,
                    ),
                )
            ) {
                return@post
            }
            val acceptingViews = widgetContainer.collectHtmlWidgetViews()
                .filter { it.acceptsAutomationEvent(event) }
            if (acceptingViews.isEmpty() &&
                !automationControlPlane.hasClients()
            ) {
                return@post
            }
            // Placed content holds no content consent: title/text and
            // notification action tokens never reach HTML widgets, and
            // the published copy is the same filtered document.
            val eventDocument = DikcizAutomationEventAccess.placedContentEvent(event).toDocument()
            acceptingViews.forEach { widgetView ->
                widgetView.deliverAutomationEvent(eventDocument)
            }
            if (automationControlPlane.hasClients()) {
                automationControlPlane.publish(
                    DikcizAutomationControlPlane.EVENT_HTML_WIDGET_EVENT,
                    mapOf(DikcizAutomationControlPlane.EVENT_FIELD_EVENT to eventDocument),
                    feedType = event.name,
                )
            }
        }
    }

    private fun publishAutomationEvent(event: DikcizAutomationEvent) {
        // No connected client: do not serialize the event document
        // for nobody. publish() rechecks per client.
        if (!automationControlPlane.hasClients()) return
        automationControlPlane.publish(
            DikcizAutomationControlPlane.EVENT_AUTOMATION_EVENT,
            mapOf(DikcizAutomationControlPlane.EVENT_FIELD_EVENT to event.toDocument()),
            feedType = event.name,
        )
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

    private fun patchRenderedHtmlDom(action: DikcizLuaAutomationAction.PatchDom): String {
        if (Looper.myLooper() == mainHandler.looper) {
            return DikcizHtmlDomPatchOutcome.OperationFailed
        }
        val completion = CountDownLatch(1)
        var outcome = DikcizHtmlDomPatchOutcome.TargetNotRendered
        if (!mainHandler.post {
                val configuration = homeConfiguration
                val target = configuration?.scriptWidgetTarget(action.widgetAddress)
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
        } catch (_: InterruptedException) {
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

    private fun View.findHtmlWidgetView(): DikcizHtmlWidgetView? {
        if (this is DikcizHtmlWidgetView) {
            return this
        }
        val group = this as? ViewGroup ?: return null
        for (index in 0 until group.childCount) {
            group.getChildAt(index).findHtmlWidgetView()?.let { return it }
        }
        return null
    }

    private fun View.collectHtmlWidgetViews(): List<DikcizHtmlWidgetView> {
        if (this is DikcizHtmlWidgetView) {
            return listOf(this)
        }
        val group = this as? ViewGroup ?: return emptyList()
        return List(group.childCount) { index -> group.getChildAt(index) }
            .flatMap { child -> child.collectHtmlWidgetViews() }
    }

    private fun View.descendantViews(): List<View> {
        val group = this as? ViewGroup ?: return listOf(this)
        return listOf(this) + List(group.childCount) { index -> group.getChildAt(index) }
            .flatMap { child -> child.descendantViews() }
    }

    private fun addScriptDashboardWidgetContent(
        container: LinearLayout,
        widget: ScriptDashboardHomeWidget,
        style: DikcizStyle,
    ) {
        // No widget title chrome by default; script names below
        // are content.
        val configuration = homeConfiguration ?: return
        if (configuration.scripts.isEmpty()) {
            container.addView(createScriptDashboardTextView(
                getString(R.string.dikciz_script_dashboard_empty),
                style,
            ))
            return
        }
        configuration.scripts.forEach { script ->
            container.addView(
                createScriptDashboardEntry(
                    widgetID = widget.id,
                    script = script,
                    limits = configuration.limits,
                    style = style,
                ),
            )
        }
    }

    private fun createScriptDashboardEntry(
        widgetID: String,
        script: DikcizLuaScript,
        limits: DikcizLimits,
        style: DikcizStyle,
    ): LinearLayout {
        val runStatus = homeConfigStore.readLuaScriptRunStatus(script.id, limits)
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(createWidgetTitle(script.title, style))
            addView(
                createScriptDashboardTextView(
                    getString(R.string.dikciz_script_dashboard_status, runStatus.status),
                    style,
                ).also { view ->
                    view.tag = ScriptDashboardRunStatusTextTag(
                        script.id,
                        ScriptDashboardRunStatusField.Status,
                    )
                },
            )
            addView(
                createScriptDashboardTextView(
                    getString(
                        R.string.dikciz_script_dashboard_last_run,
                        runStatus.lastRunAt ?: getString(R.string.dikciz_script_dashboard_never_run),
                    ),
                    style,
                ).also { view ->
                    view.tag = ScriptDashboardRunStatusTextTag(
                        script.id,
                        ScriptDashboardRunStatusField.LastRun,
                    )
                },
            )
            addView(LinearLayout(this@DikcizHomeActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(createScriptDashboardButton(
                    R.string.dikciz_script_dashboard_logs,
                    isEnabled = true,
                    semanticID = scriptDashboardActionSemanticID(
                        widgetID,
                        script.id,
                        SEMANTIC_SCRIPT_ACTION_LOGS,
                    ),
                ) {
                    showScriptLogViewer(script.id)
                })
                addView(createScriptDashboardButton(
                    if (script.enabled) {
                        R.string.dikciz_script_dashboard_disable
                    } else {
                        R.string.dikciz_script_dashboard_enable
                    },
                    isEnabled = !isSafeMode,
                    semanticID = scriptDashboardActionSemanticID(
                        widgetID,
                        script.id,
                        SEMANTIC_SCRIPT_ACTION_TOGGLE_ENABLED,
                    ),
                ) {
                    setLuaScriptEnabled(script.id, !script.enabled)
                })
                addView(createScriptDashboardButton(
                    R.string.dikciz_script_edit,
                    isEnabled = !isSafeMode,
                    semanticID = scriptDashboardActionSemanticID(
                        widgetID,
                        script.id,
                        SEMANTIC_SCRIPT_ACTION_EDIT,
                    ),
                ) {
                    showLuaScriptEditor(script)
                })
            })
        }
    }

    private fun refreshRenderedScriptDashboardStatuses(configuration: HomeConfiguration) {
        val scriptsByID = configuration.scripts.associateBy(DikcizLuaScript::id)
        widgetContainer.descendantViews().forEach { view ->
            val tag = view.tag as? ScriptDashboardRunStatusTextTag ?: return@forEach
            val script = scriptsByID[tag.scriptID] ?: return@forEach
            val status = homeConfigStore.readLuaScriptRunStatus(script.id, configuration.limits)
            val textView = view as? TextView ?: return@forEach
            textView.text = when (tag.field) {
                ScriptDashboardRunStatusField.Status -> {
                    getString(R.string.dikciz_script_dashboard_status, status.status)
                }

                ScriptDashboardRunStatusField.LastRun -> {
                    getString(
                        R.string.dikciz_script_dashboard_last_run,
                        status.lastRunAt ?: getString(R.string.dikciz_script_dashboard_never_run),
                    )
                }
            }
        }
    }

    private fun createScriptDashboardButton(
        labelResource: Int,
        isEnabled: Boolean,
        semanticID: String,
        onClick: () -> Unit,
    ): Button {
        return Button(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                NO_LAYOUT_SIZE,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                FULL_LAYOUT_WEIGHT,
            )
            contentDescription = getString(labelResource)
            isAllCaps = false
            this.isEnabled = isEnabled
            text = contentDescription
            setOnClickListener { onClick() }
            registerAutomationView(semanticID, this)
        }
    }

    private fun setLuaScriptEnabled(scriptID: String, isEnabled: Boolean) {
        updateConfiguration { configuration ->
            configuration.copy(scripts = configuration.scripts.map { script ->
                if (script.id == scriptID) script.copy(enabled = isEnabled) else script
            })
        }
    }

    private fun createScriptDashboardTextView(text: String, style: DikcizStyle): TextView {
        return TextView(this).apply {
            this.text = text
            setTextColor(getColor(R.color.dikciz_foreground))
            textSize = SCRIPT_DASHBOARD_TEXT_SIZE_SP
            dikcizStyleRenderer.applyTextStyle(this, style)
        }
    }

    private fun addAppWidgetContent(
        container: LinearLayout,
        widget: AppHomeWidget,
        style: DikcizStyle,
        isEnabled: Boolean,
    ) {
        val component = ComponentName.unflattenFromString(widget.component)
        val isAvailable = component != null && resolvesActivity(component)
        val isLaunchEnabled = isEnabled && isAvailable
        val icon = if (isAvailable) appShortcutIcon(component, widget.id) else null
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
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    topMargin = densityPixels(APP_SHORTCUT_ICON_LABEL_GAP_DP)
                }
                gravity = Gravity.CENTER_HORIZONTAL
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

    private fun refreshAppGroupTile(tile: AppGroupTile) {
        tile.applications = resolveAppGroupMembers(tile.widget.components)
        val hidden = homeConfiguration?.frecency?.hiddenPackages.orEmpty()
        val previewApplications = tile.applications.filter {
            it.component.packageName !in hidden
        }
        tile.contentDescription = getString(
            R.string.dikciz_app_group_content_description,
            tile.widget.title,
            previewApplications.size,
        )
        tile.preview.removeAllViews()
        tile.preview.addView(createAppGroupPreview(previewApplications))
        tile.unavailable.visibility =
            if (previewApplications.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun resolveAppGroupMembers(components: List<String>): List<DikcizLaunchableApp> {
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

    private fun createAppGroupPreview(applications: List<DikcizLaunchableApp>): LinearLayout {
        return LinearLayout(this).apply {
            val size = densityPixels(APP_GROUP_PREVIEW_SIZE_DP)
            layoutParams = FrameLayout.LayoutParams(size, size, Gravity.CENTER)
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(DikcizUiStyle.SURFACE)
            }
            applications.take(AppGroupLimits.PREVIEW_COMPONENTS).chunked(APP_GROUP_PREVIEW_COLUMNS)
                .forEach { row ->
                    addView(LinearLayout(this@DikcizHomeActivity).apply {
                        gravity = Gravity.CENTER_HORIZONTAL
                        row.forEach { application ->
                            addView(ImageView(this@DikcizHomeActivity).apply {
                                layoutParams = LinearLayout.LayoutParams(
                                    densityPixels(APP_GROUP_ICON_SIZE_DP),
                                    densityPixels(APP_GROUP_ICON_SIZE_DP),
                                )
                                contentDescription = getString(
                                    R.string.dikciz_app_widget_icon_content_description,
                                    application.label,
                                )
                                setImageDrawable(
                                    appIconCache.icon(
                                        application.component,
                                        densityPixels(APP_GROUP_ICON_SIZE_DP),
                                    ),
                                )
                            })
                        }
                    })
                }
        }
    }

    private fun showAppGroupContents(widget: AppGroupHomeWidget) {
        val configuration = homeConfiguration ?: return
        val page = configuration.selectedPage() ?: return
        val semanticID = appGroupSemanticID(widget.id)
        val tile = cachedPageAutomationViews[page.id]?.get(semanticID) as? AppGroupTile ?: return
        // Hidden members leave the group dialog like the preview;
        // showing them here leaked them to snapshot/screenshot
        // actors and contradicted the preview count.
        val hidden = hiddenPackages()
        val applications = tile.applications.filter {
            it.component.packageName !in hidden
        }
        val visibleArea = Rect().also(pageCanvasHost::getWindowVisibleDisplayFrame)
        val margin = densityPixels(APP_GROUP_PANEL_MARGIN_DP)
        visibleArea.inset(margin, margin)
        if (visibleArea.isEmpty) return
        val memberSpace = densityPixels(APP_GROUP_MEMBER_SIZE_DP + 2 * APP_GROUP_MEMBER_GAP_DP)
        val maxColumns = ((visibleArea.width() - 2 * standardPadding()) / memberSpace).coerceAtLeast(1)
        val columns = ceil(sqrt(applications.size.toDouble())).toInt().coerceIn(1, maxColumns)
        val desiredWidth = (columns * memberSpace + 2 * standardPadding())
            .coerceAtLeast(densityPixels(APP_GROUP_PANEL_MINIMUM_WIDTH_DP))
            .coerceAtMost(visibleArea.width())
        lateinit var dialog: AlertDialog
        val drag = if (page.locked || widget.locked || isSafeMode) {
            null
        } else {
            DikcizAppGroupMemberDrag(
                host = findViewById(R.id.dikciz_home_root),
                dialog = { dialog },
                showGrid = { visible -> widgetContainer.isGridGuideVisible = visible },
                canDrop = { x, y -> appGroupDropCell(page.id, x, y) != null },
            )
        }
        val contents = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(standardPadding(), standardPadding(), standardPadding(), standardPadding())
            if (applications.isEmpty()) {
                addView(createPanelSubtitle(getString(R.string.dikciz_app_group_unavailable)))
                return@apply
            }
            applications.chunked(columns).forEach { row ->
                addView(LinearLayout(this@DikcizHomeActivity).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    row.forEach { application ->
                        addView(
                            createAppGroupMember(page.id, widget, application, drag) { dialog.dismiss() },
                        )
                    }
                })
            }
        }
        dialog = panelDialogBuilder()
            .setTitle(widget.title)
            .setView(ScrollView(this).apply { addView(contents) })
            .setNegativeButton(R.string.dikciz_dialog_close, null)
            .setPositiveButton(R.string.dikciz_widget_edit) { _, _ -> showEditAppGroupDialog(widget) }
            .create()
        dialog.window?.setWindowAnimations(0)
        dialog.setCanceledOnTouchOutside(true)
        showActiveDialog(
            dialog,
            onShown = {
                positionAppGroupPanel(dialog, tile, visibleArea, desiredWidth)
                registerAutomationView(semanticID, contents)
            },
            onDismiss = {
                drag?.clearPreview()
                automationViews.keys.removeAll { it.startsWith("$semanticID$SEMANTIC_APP_GROUP_MEMBER_SEPARATOR") }
                if (automationViews[semanticID] === contents) registerAutomationView(semanticID, tile)
            },
        )
    }

    private fun positionAppGroupPanel(dialog: AlertDialog, tile: View, area: Rect, width: Int) {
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

    private fun createAppGroupMember(
        pageID: String,
        widget: AppGroupHomeWidget,
        application: DikcizLaunchableApp,
        drag: DikcizAppGroupMemberDrag?,
        onSelected: () -> Unit,
    ): View {
        val component = application.component.flattenToShortString()
        val icon = appIconCache.icon(
            application.component,
            densityPixels(APP_SHORTCUT_ICON_MAXIMUM_DP),
        ) ?: appIconCache.packageIcon(
            application.component.packageName,
            densityPixels(APP_SHORTCUT_ICON_MAXIMUM_DP),
        ) ?: checkNotNull(getDrawable(android.R.drawable.sym_def_app_icon))
        return DikcizAppShortcutTileView(
            this,
            densityPixels(APP_SHORTCUT_ICON_LABEL_GAP_DP),
            densityPixels(APP_SHORTCUT_ICON_MAXIMUM_DP),
        ).apply {
            layoutParams = LinearLayout.LayoutParams(
                densityPixels(APP_GROUP_MEMBER_SIZE_DP),
                densityPixels(APP_GROUP_MEMBER_SIZE_DP),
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
                maxLines = APP_GROUP_MEMBER_LABEL_LINES
                ellipsize = TextUtils.TruncateAt.END
                text = application.label
                setTextColor(getColor(R.color.dikciz_foreground))
            })
            setOnClickListener {
                onSelected()
                launchExplicitComponent(application.component)
            }
            drag?.bind(
                member = this,
                icon = icon,
                onMenu = { showAppGroupMemberMenu(pageID, widget, application) },
                onDrop = { x, y ->
                    appGroupDropCell(pageID, x, y)?.let { cell ->
                        moveAppGroupMemberToPage(pageID, widget.id, application, cell)
                    }
                },
            )
            registerAutomationView(appGroupMemberSemanticID(widget.id, component), this)
        }
    }

    private fun showAppGroupMemberMenu(
        pageID: String,
        widget: AppGroupHomeWidget,
        application: DikcizLaunchableApp,
    ) {
        showActiveDialog(
            panelDialogBuilder()
                .setTitle(application.label)
                .setPositiveButton(R.string.dikciz_app_group_move_to_page) { _, _ ->
                    moveAppGroupMemberToPage(pageID, widget.id, application, cell = null)
                }
                .setNeutralButton(R.string.dikciz_dialog_remove) { _, _ ->
                    val storedComponent = widget.components.firstOrNull {
                        ComponentName.unflattenFromString(it) == application.component
                    }
                    storedComponent?.let { confirmAppGroupMemberRemoval(widget, application.label, it) }
                }
                .setNegativeButton(R.string.dikciz_dialog_cancel, null)
                .create(),
            neutralRole = DikcizButtonRole.Destructive,
        )
    }

    private fun appGroupDropCell(pageID: String, x: Float, y: Float): DikcizGridRectangle? {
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
        val cell = DikcizWidgetSpans.APP.atOrigin().copy(column = column, row = row)
        return cell.takeIf { page.occupiedCells().none(it::overlaps) }
    }

    private fun moveAppGroupMemberToPage(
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
            val placement = DikcizGridLayoutEngine.place(configuration.nativeGrid, page.occupiedCells(), cell)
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

    private fun confirmAppGroupMemberRemoval(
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
            densityPixels(APP_SHORTCUT_ICON_MAXIMUM_DP),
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
                maxLines = APP_GROUP_MEMBER_LABEL_LINES
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(getColor(R.color.dikciz_foreground))
                gravity = Gravity.CENTER_HORIZONTAL
                dikcizStyleRenderer.applyTextStyle(this, style)
            })
            configureAppShortcutAction(this, component, isLaunchEnabled)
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
            text = widget.title
            isAllCaps = false
            dikcizStyleRenderer.applyTextStyle(this, style)
            contentDescription = appShortcutContentDescription(widget)
            if (icon != null) {
                setCompoundDrawablesRelativeWithIntrinsicBounds(icon, null, null, null)
                compoundDrawablePadding = densityPixels(APP_SHORTCUT_BUTTON_ICON_GAP_DP)
            }
            configureAppShortcutAction(this, component, isLaunchEnabled)
        }
    }

    private fun configureAppShortcutAction(
        view: View,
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
        view.setOnClickListener { launchExplicitComponent(component) }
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

    private fun appWidgetDisplayStyleLabel(displayStyle: AppWidgetDisplayStyle): String {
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

    private fun providerWidgetHostView(widgetView: View): AppWidgetHostView? {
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

    private fun createWidgetTitle(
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

    private fun automationSnapshot(): JSONObject {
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
            .put(DikcizAutomationControlPlane.KEY_GRID, automationGrid(configuration.nativeGrid))
            .put(KEY_SCROLL, automationScrollState())
            .put(KEY_NODES, automationNodes())
    }

    private fun storageAccessAutomationSnapshot(): JSONObject {
        return JSONObject()
            .put(KEY_SCREEN, VALUE_STORAGE_ACCESS_SCREEN)
            .put(KEY_SELECTED_PAGE_ID, JSONObject.NULL)
            .put(KEY_PAGES, JSONArray())
            .put(KEY_WIDGET_REFERENCES, JSONArray())
            .put(KEY_SCROLL, automationScrollState())
            .put(KEY_NODES, automationNodes())
    }

    private fun configurationErrorAutomationSnapshot(): JSONObject {
        return JSONObject()
            .put(KEY_SCREEN, VALUE_CONFIGURATION_ERROR_SCREEN)
            .put(KEY_SELECTED_PAGE_ID, JSONObject.NULL)
            .put(KEY_PAGES, JSONArray())
            .put(KEY_WIDGET_REFERENCES, JSONArray())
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
                                if (redactTitle) JSONObject.NULL
                                else boundedAutomationText(widget.title),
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
    private fun automationGrid(grid: DikcizNativeGrid): JSONObject {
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

    private fun automationScrollState(): JSONObject {
        DikcizOperationsActivity.current()?.let { return it.scrollState() }
        DikcizDeviceAccessActivity.current()?.let { return it.scrollState() }
        return JSONObject()
            .put(KEY_Y, pageScrollView.scrollY)
            .put(KEY_RANGE, pageScrollView.verticalScrollRange())
            .put(KEY_EXTENT, pageScrollView.height)
    }

    private fun automationNodes(): JSONArray {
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

    private fun refreshProviderAutomationViews() {
        providerAutomationViews.clear()
        if (isConfigurationErrorVisible) return
        val selectedPage = homeConfiguration?.selectedPage() ?: return
        selectedPage.widgets.filterIsInstance<ProviderHomeWidget>().forEach { widget ->
            if (providerAutomationViews.size >= MAXIMUM_PROVIDER_AUTOMATION_NODE_COUNT) {
                return@forEach
            }
            val widgetView = automationViews[widgetSemanticID(widget.id)] ?: return@forEach
            val hostView = providerWidgetHostView(widgetView) ?: return@forEach
            registerProviderAutomationView(providerWidgetHostSemanticID(widget.id), hostView, hostView)
            registerProviderAutomationDescendants(
                widget.id,
                hostView,
                providerAutomationRenderToken(hostView),
                hostView,
                EMPTY_PROVIDER_AUTOMATION_PATH,
                0,
            )
        }
    }

    private fun registerProviderAutomationDescendants(
        widgetID: String,
        hostView: AppWidgetHostView,
        renderToken: Long,
        parent: ViewGroup,
        parentPath: String,
        depth: Int,
    ) {
        if (depth >= MAXIMUM_PROVIDER_AUTOMATION_DEPTH ||
            providerAutomationViews.size >= MAXIMUM_PROVIDER_AUTOMATION_NODE_COUNT
        ) {
            return
        }
        for (childIndex in 0 until parent.childCount) {
            if (providerAutomationViews.size >= MAXIMUM_PROVIDER_AUTOMATION_NODE_COUNT) {
                return
            }
            val child = parent.getChildAt(childIndex)
            val path = providerAutomationPath(parentPath, childIndex)
            if (child.isClickable || child.isLongClickable) {
                registerProviderAutomationView(
                    providerWidgetDescendantSemanticID(widgetID, renderToken, path),
                    child,
                    hostView,
                )
            }
            if (child is ViewGroup) {
                registerProviderAutomationDescendants(
                    widgetID,
                    hostView,
                    renderToken,
                    child,
                    path,
                    depth + 1,
                )
            }
        }
    }

    private fun providerAutomationRenderToken(hostView: AppWidgetHostView): Long {
        return (hostView as? DikcizProviderWidgetHostView)?.automationRenderToken
            ?: throw IllegalStateException("provider automation host view was not created by Frecency")
    }

    private fun nextProviderAutomationRenderToken(): Long {
        check(providerAutomationRenderTokenSequence < MAXIMUM_PROVIDER_AUTOMATION_RENDER_TOKEN) {
            "provider automation render token limit reached"
        }
        providerAutomationRenderTokenSequence += PROVIDER_AUTOMATION_RENDER_TOKEN_INCREMENT
        return providerAutomationRenderTokenSequence
    }

    private fun registerProviderAutomationView(
        semanticID: String,
        view: View,
        hostView: AppWidgetHostView,
    ) {
        providerAutomationViews[semanticID] = ProviderAutomationView(view, hostView)
    }

    /**
     * Whether the current actor may read usage-ordered app data (see
     * [DikcizActorPipeline.mayReadUsage]). No actor in context fails
     * closed.
     */
    private fun actorMayReadUsage(): Boolean =
        DikcizActorPipeline.mayReadUsage(DikcizActorContext.current())

    /** Hidden-app authority for the current actor; fails closed. */
    private fun actorMaySeeHidden(): Boolean =
        DikcizActorPipeline.maySeeHidden(DikcizActorContext.current())

    private fun hiddenPackages(): Set<String> =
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
    private fun hiddenPlacedWidgetTitles(): List<String> {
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
    private fun computeActiveDialogReferencesHidden(): Boolean {
        val dialog = activeDialog?.takeIf { it.isShowing } ?: return false
        val hidden = hiddenPackages()
        if (hidden.isEmpty()) return false
        if (activeDialogHiddenPackage in hidden) return true
        val decor = dialog.window?.decorView ?: return false
        val needles = hidden.toList() +
            launchableApps()
                .filter { it.component.packageName in hidden }
                .map { it.label } + hiddenPlacedWidgetTitles()
        val texts = mutableListOf<String>()
        fun collect(view: View) {
            view.contentDescription?.toString()?.let(texts::add)
            (view as? TextView)?.text?.toString()?.let(texts::add)
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) {
                    collect(view.getChildAt(index))
                }
            }
        }
        collect(decor)
        return dikcizTextReferencesHidden(texts, needles)
    }

    /** Refresh the cached whole-dialog flag; returns it. */
    private fun refreshActiveDialogReferencesHidden(): Boolean {
        activeDialogReferencesHidden = computeActiveDialogReferencesHidden()
        return activeDialogReferencesHidden
    }

    /**
     * Whether a semantic node names a hidden app, by ID or by the
     * view's own text. Semantic IDs embed components for drawer,
     * group members, chrome app shortcuts and command entries, so
     * a package substring check covers them; text matching covers
     * dialogs and the hidden-apps settings list. Label collisions
     * over-redact, which is the safe direction. Every node inside
     * a hidden-referencing dialog counts, whatever its own label:
     * app-action buttons are generic ("Uninstall", "Confirm")
     * with generic semantic IDs.
     */
    private fun referencesHiddenApp(semanticID: String, view: View?): Boolean {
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
    private fun requireRealOwnerTouchSemantic(semanticID: String) {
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
    private fun deregisterPolicySemanticViews() {
        automationViews.keys.removeAll {
            DikcizPolicy.isPolicySemanticId(it)
        }
    }

    private fun requireHiddenTapAuthority(semanticID: String) {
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
    private fun actorMayReadAgentCardsOnScreen(): Boolean =
        DikcizActorPipeline.mayReadAgentCardsOnScreen(
            DikcizActorContext.current(),
        )

    /**
     * Card titles/action IDs in a snapshot require agent-cards
     * authority, and a scoped actor sees only its own cards (the
     * same boundary as agentCardsList); the owner sees all.
     */
    private fun actorMayReadAgentCard(semanticID: String): Boolean {
        val actor = DikcizActorContext.current() ?: return false
        if (!DikcizActorPipeline.mayReadAgentCards(actor)) return false
        if (actor.effective.isOwner) return true
        return agentCardSemanticActors[semanticID] == actor.effective.label
    }

    private fun describeAutomationView(semanticID: String, view: View): JSONObject {
        val bounds = Rect()
        val isVisible = view.getGlobalVisibleRect(bounds)
        // Dock entries are ordered recents: their labels are usage data.
        // Opaque slot IDs already hide the package; redact the label too
        // unless the actor holds usage authority, so snapshot/find/tap
        // results never hand ordered recents to a snapshot-only holder.
        // The owner's accessibility label on the view itself is untouched.
        val redactDockLabel = semanticID.startsWith("$SEMANTIC_DOCK:") &&
            !actorMayReadUsage()
        val redactCard = DikcizAgentCards.isCardSemanticId(semanticID) &&
            !actorMayReadAgentCard(semanticID)
        val redactPolicy = DikcizPolicy.isPolicySemanticId(semanticID) &&
            DikcizActorContext.current()?.effective?.isOwner != true
        // Hidden apps: same treatment as dock labels. The semantic
        // ID itself embeds the component, so it is replaced too.
        val redactHidden = !actorMaySeeHidden() &&
            referencesHiddenApp(semanticID, view)
        val redactLabel = redactDockLabel || redactCard || redactHidden ||
            redactPolicy
        return JSONObject()
            .put(
                KEY_SEMANTIC_ID,
                when {
                    redactCard -> "launcher:agentCard:redacted"
                    redactPolicy -> "policy:redacted"
                    redactHidden -> SEMANTIC_HIDDEN_REDACTED
                    else -> semanticID
                },
            )
            .put(KEY_RESOURCE_ID, automationResourceID(view))
            .put(KEY_ROLE, automationRole(view))
            .put(KEY_CLASS_NAME, view.javaClass.name)
            .put(KEY_ENABLED, view.isEnabled)
            .put(KEY_CHECKED, (view as? CompoundButton)?.isChecked ?: JSONObject.NULL)
            .put(KEY_CLICKABLE, view.isClickable)
            .put(KEY_VISIBLE, isVisible)
            .put(
                KEY_CONTENT_DESCRIPTION,
                if (redactLabel) {
                    JSONObject.NULL
                } else {
                    boundedAutomationText(view.contentDescription?.toString())
                },
            )
            .put(
                KEY_TEXT,
                if (redactLabel) {
                    JSONObject.NULL
                } else boundedAutomationText(if (view is EditText &&
                    view.transformationMethod is android.text.method.PasswordTransformationMethod) null
                    else (view as? TextView)?.text?.toString()),
            )
            .put(
                KEY_BOUNDS,
                JSONObject()
                    .put(KEY_LEFT, bounds.left)
                    .put(KEY_TOP, bounds.top)
                    .put(KEY_RIGHT, bounds.right)
                    .put(KEY_BOTTOM, bounds.bottom),
            )
    }

    private fun automationResourceID(view: View): Any {
        val viewID = view.id
        if (viewID == View.NO_ID) {
            return JSONObject.NULL
        }
        return try {
            view.resources.getResourceName(viewID)
        } catch (_: Resources.NotFoundException) {
            JSONObject.NULL
        }
    }

    private fun automationRole(view: View): String {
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

    private fun executeAutomationCommand(command: DikcizAutomationCommand): JSONObject {
        if (isSafeMode && command.type != DikcizAutomationControlPlane.TYPE_TAP &&
            DikcizCommandRegistry.cellFor(
                command.type,
                DikcizCommandRegistry.selectors(command.type, command.request),
            )?.safeModeAllowed != true
        ) {
            dikcizLogger.warn(
                EVENT_SAFE_MODE_MUTATION_REJECTED,
                mapOf(FIELD_COMMAND_TYPE to command.type),
            )
            throw automationFailure(MESSAGE_SAFE_MODE_READ_ONLY)
        }
        if (
            (homeConfiguration == null || isConfigurationErrorVisible) &&
            command.type !in STORAGE_ACCESS_COMMAND_TYPES
        ) {
            throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
        }
        if (command.type in DikcizFileCommands.FIELDS) return deviceFiles.execute(command)
        if (command.type in DikcizSettingsCommands.TYPES ||
            command.type in DikcizDiagnosticsCommands.TYPES
        ) {
            return settingsDiagnosticsAutomation(command)
        }
        if (command.type in DikcizNativeCommands.FIELDS) return nativeData.execute(command)
        return when (command.type) {
            DikcizDeviceInspection.TYPE_DISPLAY_SCREENSHOT -> {
                try {
                    encodeAutomationScreenshot(
                        DikcizAccessibilityAutomation.screenshot(
                            maskDock = !actorMayReadUsage(),
                            maskAgentCards = !actorMayReadAgentCardsOnScreen(),
                            maskHidden = !actorMaySeeHidden(),
                        ),
                    )
                } catch (exception: DikcizAccessibilityAutomationException) {
                    throw DikcizAutomationRequestException(exception.code, exception.message.orEmpty())
                }
            }
            DikcizDeviceInspection.TYPE_DEVICE_INFO -> DikcizDeviceInspection.deviceInfo(this, automationInstanceID)
            DikcizDeviceInspection.TYPE_PACKAGE_INFO -> DikcizDeviceInspection.packageInfo(
                this,
                DikcizDeviceInspection.validatePackageName(command.request),
            )
            DikcizDeviceInspection.TYPE_LAUNCHER_HANDOFF -> prepareLauncherHandoff(command)
            DikcizDeviceInspection.TYPE_RESTART -> JSONObject()
                .put("state", "scheduled")
                .put(
                    DikcizAutomationControlPlane.KEY_SAFE_MODE,
                    command.request.optBoolean(DikcizAutomationControlPlane.KEY_SAFE_MODE),
                )
                .put(DikcizDeviceInspection.KEY_INSTANCE_ID, automationInstanceID)
            DikcizAutomationControlPlane.TYPE_ACCESSIBILITY_SNAPSHOT -> accessibilitySnapshot()
            DikcizAutomationControlPlane.TYPE_ACCESSIBILITY_ACTION -> accessibilityAction(command)
            DikcizAutomationControlPlane.TYPE_SNAPSHOT,
            DikcizAutomationControlPlane.TYPE_UI_DUMP,
            -> automationSnapshot()

            DikcizAutomationControlPlane.TYPE_CONFIG_GET -> automationConfigurationDocument()
            DikcizAutomationControlPlane.TYPE_SCRIPT_LOGS -> automationScriptLogs()
            DikcizAutomationControlPlane.TYPE_AUTOMATION_STATUS -> {
                DikcizAutomationStatus.document(applicationContext)
            }
            DikcizAutomationControlPlane.TYPE_AUTOMATION_TRIGGER -> triggerAutomationScript(command)
            DikcizAutomationControlPlane.TYPE_AUTOMATION_DISPATCH -> dispatchAutomationActions(command)
            DikcizAutomationControlPlane.TYPE_CONTROL_STATUS -> DikcizControlStatus.document(
                isSafeMode,
                SAFE_MODE_READ_ONLY_COMMAND_TYPES,
                SAFE_MODE_ACTION_SEMANTIC_IDS,
                automationControlPlane.port,
                mcpControlPlane.port,
                automationControlPlane.listenAddress,
                mcpControlPlane.listenAddress,
            )
            DikcizAutomationControlPlane.TYPE_CONFIG_REPLACE -> replaceAutomationConfiguration(command)
            DikcizAutomationControlPlane.TYPE_CONFIG_SEED -> replaceAutomationConfiguration(command)
            DikcizAutomationControlPlane.TYPE_AUTOMATION_SERVICE_SYNC -> syncAutomationServiceThroughAutomation()
            DikcizAutomationControlPlane.TYPE_RESET -> resetAutomationConfiguration(command)
            DikcizAutomationControlPlane.TYPE_FIND -> findAutomationView(command)
            DikcizAutomationControlPlane.TYPE_HOME_GET -> automationHomeMap()
            DikcizAutomationControlPlane.TYPE_HTML_WIDGET_RENDERER_CRASH -> {
                requestHtmlWidgetRendererCrash(command)
            }
            DikcizAutomationControlPlane.TYPE_TAP -> tapAutomationView(command)
            DikcizAutomationControlPlane.TYPE_LONG_PRESS -> longPressAutomationView(command)
            DikcizAutomationControlPlane.TYPE_SELECT_PAGE -> selectAutomationPage(command)
            DikcizAutomationControlPlane.TYPE_SCROLL_BY -> scrollAutomationPage(command)
            DikcizAutomationControlPlane.TYPE_SCROLL_TO -> scrollToAutomationView(command)
            DikcizAutomationControlPlane.TYPE_SET_TEXT -> setAutomationText(command)
            DikcizAutomationControlPlane.TYPE_LAUNCH_APP -> launchAutomationApp(command)
            DikcizAutomationControlPlane.TYPE_APP_CATALOGUE -> appCatalogueDocument(command)
            DikcizAutomationControlPlane.TYPE_APP_ACTION -> runAppActionCommand(command)
            DikcizPermissionRequests.TYPE_REQUEST -> permissionRequests.request(DikcizPermissionRequests.requirement(command.request))
            DikcizAutomationControlPlane.TYPE_OPEN_AUTOMATION_SETUP -> openAutomationSetupCommand()
            DikcizShellStreams.TYPE_START -> JSONObject()
            DikcizAutomationControlPlane.TYPE_SHELL -> runAutomationShell(command)
            DikcizAutomationControlPlane.TYPE_INTENT -> dispatchAutomationIntent(command)
            DikcizAutomationControlPlane.TYPE_SCREENSHOT -> captureAutomationScreenshot()
            DikcizAutomationControlPlane.TYPE_DIAGNOSTICS -> automationDiagnostics()
            DikcizAutomationControlPlane.TYPE_WIDGET_GET -> automationWidget(command)
            DikcizAutomationControlPlane.TYPE_ADD_WIDGET -> addAutomationWidget(command)
            DikcizAutomationControlPlane.TYPE_GRID_SET -> setAutomationGrid(command)
            DikcizAutomationControlPlane.TYPE_CHROME_GET -> chromeGetAutomation()
            DikcizAutomationControlPlane.TYPE_CHROME_SET -> chromeSetAutomation(command)
            DikcizAutomationControlPlane.TYPE_FRECENCY_GET -> frecencyGetAutomation()
            DikcizAutomationControlPlane.TYPE_FRECENCY_UPDATE ->
                frecencyUpdateAutomation(command)
            DikcizAutomationControlPlane.TYPE_FRECENCY_EXPLAIN ->
                frecencyExplainAutomation(command)
            DikcizAutomationControlPlane.TYPE_USAGE_ANALYTICS ->
                usageAnalyticsAutomation(command)
            DikcizAutomationControlPlane.TYPE_GESTURES_GET -> gesturesGetAutomation()
            DikcizAutomationControlPlane.TYPE_GESTURES_UPDATE ->
                gesturesUpdateAutomation(command)
            DikcizAutomationControlPlane.TYPE_SEARCH_PROVIDERS_GET ->
                searchProvidersGetAutomation(command)
            DikcizAutomationControlPlane.TYPE_SEARCH_PROVIDERS_UPDATE ->
                searchProvidersUpdateAutomation(command)
            DikcizAutomationControlPlane.TYPE_SEARCH_PROVIDERS_QUERY ->
                searchProvidersQueryAutomation(command)
            DikcizAutomationControlPlane.TYPE_SEARCH_PROVIDER_EXECUTE ->
                searchProviderExecuteAutomation(command)
            DikcizAutomationControlPlane.TYPE_PROFILES_LIST ->
                profilesListAutomation()
            DikcizAutomationControlPlane.TYPE_PROFILE_SWITCH ->
                profileSwitchAutomation(command)
            DikcizAutomationControlPlane.TYPE_PROFILES_UPDATE ->
                profilesUpdateAutomation(command)
            DikcizAutomationControlPlane.TYPE_DND_GET -> dndGetAutomation()
            DikcizAutomationControlPlane.TYPE_DND_SET -> dndSetAutomation(command)
            DikcizAutomationControlPlane.TYPE_LISTENER_KEEPALIVE_GET -> listenerKeepaliveDocument()
            DikcizAutomationControlPlane.TYPE_LISTENER_KEEPALIVE_SET ->
                listenerKeepaliveSetAutomation(command)
            DikcizAutomationControlPlane.TYPE_WIDGET_MOVE -> moveAutomationWidget(command)
            DikcizAutomationControlPlane.TYPE_WIDGET_RESIZE -> resizeAutomationWidget(command)
            DikcizAutomationControlPlane.TYPE_PAGE_MANAGE -> pageManageAutomation(command)
            DikcizLayoutApply.TYPE -> layoutApplyAutomation(command)
            DikcizAutomationControlPlane.TYPE_WIDGET_MANAGE -> widgetManageAutomation(command)
            DikcizAutomationControlPlane.TYPE_THEME_APPLY -> themeApplyAutomation(command)
            DikcizAutomationControlPlane.TYPE_LAUNCHER_CATALOGUE -> launcherCatalogueAutomation()
            DikcizAutomationControlPlane.TYPE_PROVIDER_CATALOGUE -> providerCatalogueAutomation(command)
            DikcizAutomationControlPlane.TYPE_PROVIDER_MANAGE -> providerManageAutomation(command)
            DikcizAutomationControlPlane.TYPE_CONFIG_VALIDATE -> configValidateAutomation(command)
            else -> throw automationFailure(MESSAGE_UNSUPPORTED_AUTOMATION_COMMAND)
        }
    }

    private fun prepareLauncherHandoff(command: DikcizAutomationCommand): JSONObject {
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
            .put(DikcizDeviceInspection.KEY_INSTANCE_ID, automationInstanceID)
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
        } catch (_: SecurityException) {
            false
        }
        if (!hasAccess) {
            throw DikcizAutomationRequestException("target_access_required", "grant file access to the target launcher before handing off control")
        }
    }

    private fun performLauncherHandoff(targetPackage: String) {
        mainHandler.removeCallbacks(retryControlPlaneStartRunnable)
        isControlPlaneStartRetryScheduled = false
        mcpControlPlane.stop()
        automationControlPlane.stop()
        controlPlanesStarted = false
        DikcizControlPlaneService.setListenersRunning(this, false)
        DikcizControlPlaneService.stop(this)
        stopService(Intent(this, DikcizAutomationService::class.java))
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
                } catch (_: java.io.IOException) {
                    false
                } catch (_: SecurityException) {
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
            homeConfiguration?.let(::syncAutomationService)
        }
    }

    private fun accessibilitySnapshot(): JSONObject {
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
            throw DikcizAutomationRequestException(exception.code, exception.message.orEmpty())
        }
    }

    private fun accessibilityAction(command: DikcizAutomationCommand): JSONObject {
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
            throw DikcizAutomationRequestException(exception.code, exception.message.orEmpty())
        }
    }

    private fun dispatchAutomationActions(command: DikcizAutomationCommand): JSONObject {
        val configuration = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
        val sourceWidgetAddress = command.request.getString(
            DikcizAutomationControlPlane.KEY_SOURCE_WIDGET_ADDRESS,
        )
        val actions = try {
            DikcizAutomationActionDocument.parse(
                command.request.getJSONArray(DikcizAutomationControlPlane.KEY_ACTIONS),
                sourceWidgetAddress,
                configuration.limits,
            )
        } catch (exception: IllegalArgumentException) {
            throw automationFailure(exception.message ?: MESSAGE_INVALID_AUTOMATION_ACTIONS)
        }
        val actor = command.actor ?: command.access?.let(DikcizActor::token)
            ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
        if (actor.effective.kind == DikcizActorKind.HtmlWidget && actor.effective.id != sourceWidgetAddress) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "Widget dispatch source does not match the calling widget",
            )
        }
        val results = DikcizAutomationEventBus.dispatchDirectActions(
            applicationContext,
            actor,
            sourceWidgetAddress,
            actions,
        )
        return JSONObject().put(
            DikcizAutomationControlPlane.KEY_ACTIONS,
            JSONArray().apply {
                results.forEach { result ->
                    put(
                        JSONObject()
                            .put(KEY_ACTION_TYPE, result.type)
                            .put(KEY_OUTCOME, result.outcome)
                            .apply {
                                permissionRequests.forAction(result.type, result.outcome, command.autoRequestPermissions)?.let { recovery ->
                                    put(DikcizPermissionRequests.KEY_RECOVERY, recovery)
                                }
                            },
                    )
                }
            },
        )
    }

    private fun automationHomeMap(): JSONObject {
        val configuration = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
        return JSONObject().put(
            KEY_PAGES,
            DikcizWebWidgetContext.pageMap(
                configuration, hiddenPackages = hiddenRedactionSet(),
            ),
        )
    }

    private fun automationWidget(command: DikcizAutomationCommand): JSONObject {
        val configuration = loadAutomationConfiguration()
        val address = command.request.getString(DikcizAutomationControlPlane.KEY_WIDGET_ADDRESS)
        val target = configuration.scriptWidgetTarget(address) ?: throw automationFailure(MESSAGE_WIDGET_NOT_FOUND)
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
    private fun addAutomationWidget(command: DikcizAutomationCommand): JSONObject {
        val configuration = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
        val pageID = command.request.optString(DikcizAutomationControlPlane.KEY_PAGE_ID, configuration.selectedPageID)
        val page = configuration.pages.firstOrNull { it.id == pageID }
            ?: throw DikcizAutomationRequestException("page_not_found", "Widget target page does not exist")
        if (page.locked) throw DikcizAutomationRequestException("page_locked", "Widget target page is locked")
        val widgetType = command.request.getString(DikcizAutomationControlPlane.KEY_WIDGET_TYPE)
        val templatePackage = if (command.request.has(DikcizAutomationControlPlane.KEY_PACKAGE_ID)) {
            try {
                homeConfigStore.loadHtmlWidgetPackage(
                    command.request.getString(DikcizAutomationControlPlane.KEY_PACKAGE_ID),
                )
            } catch (exception: HomeConfigException) {
                throw launcherFailure("widget_package_unavailable", exception.message.orEmpty())
            }
        } else {
            null
        }
        if (command.request.has(DikcizAutomationControlPlane.KEY_TITLE) &&
            command.request.getString(DikcizAutomationControlPlane.KEY_TITLE).length >
            configuration.limits.maxTitleCharacters
        ) {
            throw launcherFailure("validation_failed", "title exceeds the configured limit")
        }
        val placement = DikcizGridLayoutEngine.placePreferredSpan(
            grid = configuration.nativeGrid,
            occupied = page.occupiedCells(),
            preferred = templatePackage?.defaultSpan ?: automationWidgetSpan(widgetType),
        )
        if (placement is DikcizGridPlacement.Rejected) {
            dikcizLogger.warn(
                EVENT_WIDGET_INSERTION_REJECTED,
                mapOf(
                    FIELD_PAGE_ID to page.id,
                    FIELD_REASON to placement.failure.persistedValue,
                    FIELD_WIDGET_TYPE to widgetType,
                ),
            )
            throw gridFailure(placement.failure)
        }
        val cell = (placement as DikcizGridPlacement.Placed).rectangle
        val widget = buildAutomationWidget(widgetType, cell, command.request, templatePackage)
        if (!insertAutomationWidget(page.id, widget)) {
            throw automationFailure(MESSAGE_WIDGET_INSERTION_FAILED)
        }
        val savedPage = homeConfiguration?.pages?.first { candidate -> candidate.id == page.id }
            ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
        val savedWidget = savedPage.widgets.first { candidate -> candidate.id == widget.id }
        return enrichedWidgetDocument(savedPage, savedWidget).also { document ->
            templatePackage?.let { document.put(DikcizAutomationControlPlane.KEY_PACKAGE_ID, it.id) }
        }
    }

    private fun launcherFailure(code: String, message: String): DikcizAutomationRequestException {
        return DikcizAutomationRequestException(code, message)
    }

    private fun pageManageDocument(
        configuration: HomeConfiguration,
        page: HomePage,
        action: String,
    ): JSONObject {
        return JSONObject()
            .put(DikcizAutomationControlPlane.KEY_ACTION, action)
            .put(DikcizAutomationControlPlane.KEY_PAGE_ID, page.id)
            .put(DikcizAutomationControlPlane.KEY_TITLE, page.title)
            .put("address", page.scriptPageAddress())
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
    private fun layoutApplyAutomation(command: DikcizAutomationCommand): JSONObject {
        DikcizLayoutApply.validate(command.request)
        val operations = command.request.getJSONArray("operations")
        val actor = command.actor
        val dryRun = command.request.optBoolean("dryRun", false)
        // Inner operations are policy-checked as their existing
        // single commands under the originating actor. Before the
        // CAS/apply validation this is a PRECHECK (creates pending
        // confirmations, claims nothing, so a revision conflict or
        // invalid result spends no rate slot or approval); the
        // committing EXECUTE per distinct inner operation runs
        // inside the lock after validation, before save. Identical
        // inner operations share one claim identity.
        val innerChecks = mutableListOf<Triple<String, JSONObject, String>>()
        if (actor != null) {
            for (index in 0 until operations.length()) {
                val (innerType, innerRequest) =
                    DikcizLayoutApply.innerCommand(operations.getJSONObject(index))
                // Inner identity derives from this dispatch's
                // server execution identity, never the client
                // requestId: replaying the layoutApply requestId
                // is a new dispatch and claims afresh per inner op.
                val executionId = command.executionId + ":layout:" +
                    DikcizCanonicalJson.sha256Hex(
                        (innerType + "\n" +
                            DikcizCanonicalJson.canonicalize(innerRequest))
                            .toByteArray(Charsets.UTF_8),
                    )
                innerChecks += Triple(innerType, innerRequest, executionId)
                DikcizActorPipeline.requireCommand(
                    actor, innerType, innerRequest,
                    recordAudit = false,
                    policyMode = if (dryRun) {
                        DikcizPolicy.Mode.PROBE
                    } else {
                        DikcizPolicy.Mode.PRECHECK
                    },
                    executionId = executionId,
                )
            }
        }
        val expectedRevision = command.request.getString("expectedConfigRevision")
        return homeConfigStore.withConfigurationLock {
            // Dry-run writes nothing: loadOrCreate can create the
            // starter configuration and migrate/save, so a dry run
            // uses the already-loaded configuration only and fails
            // if none is loaded. The expected-revision check below
            // still guards against a stale in-memory copy.
            val current = if (dryRun) {
                homeConfiguration
                    ?: throw automationFailure(
                        MESSAGE_CONFIGURATION_UNAVAILABLE,
                    )
            } else {
                homeConfigStore.loadOrCreate()
            }
            val beforeDocument = homeConfigStore.configurationDocument(current)
            val beforeRevision = DikcizCanonicalJson.structuralRevision(beforeDocument)
            if (beforeRevision != expectedRevision) {
                throw DikcizAutomationRequestException(
                    "config_revision_conflict",
                    "Configuration is at revision $beforeRevision, not " +
                        "the expected $expectedRevision; re-read and retry",
                )
            }
            var updated = current
            val results = org.json.JSONArray()
            for (index in 0 until operations.length()) {
                val operation = operations.getJSONObject(index)
                try {
                    val (next, detail) = applyLayoutOperation(updated, operation)
                    updated = next
                    results.put(
                        JSONObject().put("index", index)
                            .put("op", operation.optString("op"))
                            .put("detail", detail),
                    )
                } catch (exception: DikcizAutomationRequestException) {
                    throw DikcizAutomationRequestException(
                        exception.code,
                        "operations[$index] (${operation.optString("op")}): " +
                            exception.message.orEmpty(),
                    )
                }
            }
            val afterDocument = homeConfigStore.configurationDocument(updated)
            // Strict whole-result validation before any save.
            homeConfigStore.validateConfigurationDocument(afterDocument)
            val afterRevision = DikcizCanonicalJson.structuralRevision(afterDocument)
            val diff = DikcizConfigDiff.diff(beforeDocument, afterDocument, includeSource = false)
            if (!dryRun && actor != null) {
                // One committing check per distinct inner operation,
                // after CAS and whole-result validation.
                for ((innerType, innerRequest, executionId) in innerChecks) {
                    DikcizActorPipeline.requireCommand(
                        actor, innerType, innerRequest,
                        executionId = executionId,
                    )
                }
            }
            if (dryRun) {
                return@withConfigurationLock JSONObject()
                    .put("state", "dry_run")
                    .put("dryRun", true)
                    .put("beforeRevision", beforeRevision)
                    .put("afterRevision", afterRevision)
                    .put("operations", results)
                    .put("diff", diff)
            }
            try {
                homeConfigStore.save(
                    updated,
                    DikcizUndoContext.fromActor(
                        actor ?: DikcizActor.ownerUi("home"),
                        DikcizLayoutApply.TYPE,
                        summary = "layoutApply (${operations.length()} operations)",
                        expectedRevision = expectedRevision,
                    ),
                    knownBefore = current,
                )
            } catch (exception: DikcizUndoException) {
                if (exception.code == "revision_conflict") {
                    throw DikcizAutomationRequestException(
                        "config_revision_conflict",
                        exception.message.orEmpty(),
                    )
                }
                throw exception
            }
            cleanupRemovedProviderWidgets(current, updated)
            homeConfiguration = updated
            DikcizRuntimeState.publishSelection(
                updated.selectedPageID, updated.homePageID,
            )
            syncAutomationService(updated)
            renderConfiguration()
            refreshLoadedConfigurationFingerprints(updated)
            val undoId = DikcizUndo.attach(filesDir).entries()
                .firstOrNull {
                    it.afterRevision == afterRevision &&
                        it.commandType == DikcizLayoutApply.TYPE
                }?.undoId
            JSONObject()
                .put("state", "applied")
                .put("dryRun", false)
                .put("beforeRevision", beforeRevision)
                .put("afterRevision", afterRevision)
                .put("undoId", undoId ?: JSONObject.NULL)
                .put("operations", results)
                .put("diff", diff)
        }
    }

    private fun applyLayoutOperation(
        configuration: HomeConfiguration,
        operation: JSONObject,
    ): Pair<HomeConfiguration, JSONObject> {
        fun page(pageId: String): HomePage =
            configuration.pages.firstOrNull { it.id == pageId }
                ?: throw launcherFailure("page_not_found", "Page does not exist")
        fun widgetTarget(): Pair<HomePage, HomeWidget> {
            val address = operation.getString("widgetAddress")
            val target = configuration.scriptWidgetTarget(address)
                ?: throw launcherFailure(
                    "widget_not_found", "Widget address does not exist",
                )
            val owner = page(target.pageID)
            val widget = owner.findWidget(target.widgetID)
                ?: throw launcherFailure(
                    "widget_not_found", "Widget address does not exist",
                )
            return owner to widget
        }
        return when (val op = operation.optString("op")) {
            "pageCreate" -> {
                val reference = page(
                    operation.optString("pageId", configuration.selectedPageID),
                )
                if (reference.locked) {
                    throw launcherFailure("page_locked", "Reference page is locked")
                }
                if (configuration.pages.size >= configuration.limits.maxPages) {
                    throw launcherFailure("page_limit", "Page limit reached")
                }
                val title = operation.optString(
                    "title", getString(R.string.dikciz_new_page),
                )
                if (title.length > configuration.limits.maxTitleCharacters) {
                    throw launcherFailure(
                        "validation_failed", "title exceeds the configured limit",
                    )
                }
                val axis = if (operation.optString("axis", "horizontal") ==
                    "vertical"
                ) {
                    PageNavigationAxis.Vertical
                } else {
                    PageNavigationAxis.Horizontal
                }
                val side = if (operation.optString("side", "after") == "before") {
                    PageInsertionSide.Before
                } else {
                    PageInsertionSide.After
                }
                val insertion = configuration.pageRailInsertion(reference, axis, side)
                val created = HomePage(
                    id = operation.optString("newPageId").takeIf {
                        it.isNotEmpty() &&
                            configuration.pages.none { page -> page.id == it }
                    } ?: newPageID(),
                    title = title,
                    position = insertion.position,
                    widgets = emptyList(),
                )
                DikcizProfiles.withPageAddedToActiveProfile(
                    configuration.copy(
                        selectedPageID = created.id,
                        pages = insertion.pages + created,
                    ),
                    created.id,
                ) to JSONObject().put("pageId", created.id)
            }
            "pageDelete" -> {
                if (!operation.optBoolean("confirm")) {
                    throw launcherFailure(
                        "confirmation_required",
                        "pageDelete requires confirm true",
                    )
                }
                val target = page(operation.getString("pageId"))
                if (target.locked) {
                    throw launcherFailure("page_locked", "Page is locked")
                }
                if (target.widgets.any { it.locked }) {
                    throw launcherFailure(
                        "widget_locked",
                        "Page contains a locked widget; unlock it first",
                    )
                }
                if (configuration.pages.size <= MINIMUM_PAGE_COUNT) {
                    throw launcherFailure(
                        "last_page", "The last page cannot be deleted",
                    )
                }
                val axis = configuration.pages.pageDeletionAxis(target)
                val remaining = configuration.pages
                    .filterNot { it.id == target.id }
                    .compactPageCoordinatesAfterDeletion(target, axis)
                DikcizProfiles.withPageRemoved(
                    configuration.copy(
                        homePageID = if (configuration.homePageID == target.id) {
                            remaining.first().id
                        } else {
                            configuration.homePageID
                        },
                        selectedPageID = if (configuration.selectedPageID == target.id) {
                            remaining.first().id
                        } else {
                            configuration.selectedPageID
                        },
                        pages = remaining,
                    ),
                    target.id,
                ) to JSONObject().put("deletedPageId", target.id)
                    .put("deletedWidgetCount", target.widgets.size)
            }
            "pageRename" -> {
                val target = page(operation.getString("pageId"))
                if (target.locked) {
                    throw launcherFailure("page_locked", "Page is locked")
                }
                val title = operation.getString("title")
                if (title.length > configuration.limits.maxTitleCharacters) {
                    throw launcherFailure(
                        "validation_failed", "title exceeds the configured limit",
                    )
                }
                configuration.replacePage(target.id) { it.copy(title = title) } to
                    JSONObject().put("pageId", target.id)
            }
            "pageMove" -> {
                val target = page(operation.getString("pageId"))
                if (target.locked) {
                    throw launcherFailure("page_locked", "Page is locked")
                }
                val direction = PageMoveDirection.entries.firstOrNull {
                    it.persistedValue == operation.optString("direction")
                } ?: throw launcherFailure(
                    "validation_failed", "direction must be left, right, up or down",
                )
                val neighbour = configuration.adjacentPage(target, direction)
                    ?: throw launcherFailure(
                        "page_move_unavailable", "No page sits in that direction",
                    )
                if (neighbour.locked) {
                    throw launcherFailure("page_locked", "Neighbouring page is locked")
                }
                configuration.withExchangedPagePositions(target, neighbour) to
                    JSONObject().put("pageId", target.id)
            }
            "pageLock" -> {
                val target = page(operation.getString("pageId"))
                configuration.replacePage(target.id) {
                    it.copy(locked = operation.getBoolean("locked"))
                } to JSONObject().put("pageId", target.id)
            }
            "setHomePage" -> {
                val target = page(operation.getString("pageId"))
                configuration.copy(homePageID = target.id) to
                    JSONObject().put("homePageId", target.id)
            }
            "selectPage" -> {
                val target = page(operation.getString("pageId"))
                configuration.copy(selectedPageID = target.id) to
                    JSONObject().put("selectedPageId", target.id)
            }
            "widgetAdd" -> {
                val target = page(
                    operation.optString("pageId", configuration.selectedPageID),
                )
                if (target.locked) {
                    throw launcherFailure("page_locked", "Widget target page is locked")
                }
                val widgetType = operation.getString("widgetType")
                val templatePackage = if (operation.has("packageId")) {
                    try {
                        homeConfigStore.loadHtmlWidgetPackage(
                            operation.getString("packageId"),
                        )
                    } catch (exception: HomeConfigException) {
                        throw launcherFailure(
                            "widget_package_unavailable",
                            exception.message.orEmpty(),
                        )
                    }
                } else {
                    null
                }
                val placement = DikcizGridLayoutEngine.placePreferredSpan(
                    grid = configuration.nativeGrid,
                    occupied = target.occupiedCells(),
                    preferred = templatePackage?.defaultSpan
                        ?: automationWidgetSpan(widgetType),
                )
                if (placement is DikcizGridPlacement.Rejected) {
                    throw gridFailure(placement.failure)
                }
                val cell = (placement as DikcizGridPlacement.Placed).rectangle
                val built = buildAutomationWidget(
                    widgetType, cell, operation, templatePackage,
                )
                // ID generation checks the saved configuration; within
                // one batch earlier adds are not saved yet, so enforce
                // uniqueness against the in-memory result too.
                val widget = if (configuration.pages.any { page ->
                        page.widgets.any { it.id == built.id }
                    }
                ) {
                    val uniqueId = built.id + "-" +
                        java.util.UUID.randomUUID().toString().take(8)
                    when (built) {
                        is HtmlHomeWidget -> built.copy(id = uniqueId)
                        is AppHomeWidget -> built.copy(id = uniqueId)
                        is AppGroupHomeWidget -> built.copy(id = uniqueId)
                        is ProviderHomeWidget -> built.copy(id = uniqueId)
                        is ScriptDashboardHomeWidget -> built.copy(id = uniqueId)
                    }
                } else {
                    built
                }
                configuration.replacePage(target.id) {
                    it.copy(widgets = it.widgets + widget)
                }.copy(selectedPageID = target.id) to
                    JSONObject().put("widgetId", widget.id)
                        .put("pageId", target.id)
            }
            "widgetDelete" -> {
                if (!operation.optBoolean("confirm")) {
                    throw launcherFailure(
                        "confirmation_required",
                        "widgetDelete requires confirm true",
                    )
                }
                val (owner, widget) = widgetTarget()
                if (owner.locked) {
                    throw launcherFailure("page_locked", "Page is locked")
                }
                if (widget.locked) {
                    throw launcherFailure("widget_locked", "Widget is locked")
                }
                configuration.replacePage(owner.id) { currentPage ->
                    currentPage.copy(
                        widgets = currentPage.widgets.filterNot { it.id == widget.id },
                    )
                } to JSONObject().put("deletedWidgetId", widget.id)
            }
            "widgetPatch" -> {
                val (owner, widget) = widgetTarget()
                val patchFields = listOf(
                    "title", "enabled", "locked", "style", "component",
                    "displayStyle", "components",
                ).filter(operation::has)
                val isUnlockOnly = patchFields == listOf("locked") &&
                    !operation.getBoolean("locked")
                if (owner.locked) {
                    throw launcherFailure("page_locked", "Page is locked")
                }
                if (widget.locked && !isUnlockOnly) {
                    throw launcherFailure("widget_locked", "Widget is locked")
                }
                val parsedStyle = if (operation.has("style") &&
                    !operation.isNull("style")
                ) {
                    try {
                        DikcizStyleCodec.parseOptionalStyle(
                            operation, "layoutApply widgetPatch",
                        ) ?: throw launcherFailure(
                            "validation_failed", "style must be an object or null",
                        )
                    } catch (exception: HomeConfigException) {
                        throw launcherFailure(
                            "validation_failed", exception.message.orEmpty(),
                        )
                    }
                } else {
                    null
                }
                val patched = patchWidgetFields(widget, operation, parsedStyle)
                configuration.replacePage(owner.id) { currentPage ->
                    currentPage.replaceWidget(widget.id) { patched }
                } to JSONObject().put("widgetId", widget.id)
            }
            "widgetMove", "widgetResize" -> {
                val (owner, widget) = widgetTarget()
                if (owner.locked) {
                    throw launcherFailure("page_locked", "Page is locked")
                }
                if (widget.locked) {
                    throw launcherFailure("widget_locked", "Widget is locked")
                }
                val cellJson = operation.getJSONObject("cell")
                val requested = DikcizGridRectangle(
                    column = cellJson.getInt("column"),
                    row = cellJson.getInt("row"),
                    columnSpan = cellJson.getInt("columnSpan"),
                    rowSpan = cellJson.getInt("rowSpan"),
                )
                val placement = DikcizGridLayoutEngine.moveCandidate(
                    grid = configuration.nativeGrid,
                    occupied = owner.occupiedCells(),
                    current = widget.cell,
                    target = requested,
                )
                if (placement is DikcizGridPlacement.Rejected) {
                    throw gridFailure(placement.failure)
                }
                val cell = (placement as DikcizGridPlacement.Placed).rectangle
                configuration.replacePage(owner.id) { currentPage ->
                    currentPage.replaceWidget(widget.id) { it.withCell(cell) }
                } to JSONObject().put("widgetId", widget.id)
            }
            "gridSet" -> {
                val grid = DikcizNativeGrid(
                    columns = operation.getInt("columns"),
                    rows = operation.getInt("rows"),
                    gapDP = operation.optInt(
                        "gapDp", configuration.nativeGrid.gapDP,
                    ),
                    outerPaddingDP = operation.optInt(
                        "outerPaddingDp", configuration.nativeGrid.outerPaddingDP,
                    ),
                )
                val resized = reflowNativeGrid(configuration, grid)
                resized to JSONObject()
                    .put("evictedWidgets", evictedGridWidgets(configuration, resized))
            }
            "themeApply" -> {
                val themeId = operation.getString("themeId")
                val catalog = try {
                    dikcizThemeStore.loadCatalog()
                } catch (exception: HomeConfigException) {
                    throw launcherFailure(
                        "theme_catalogue_unavailable", exception.message.orEmpty(),
                    )
                }
                val theme = catalog.themes.firstOrNull { it.id == themeId }
                    ?: throw launcherFailure(
                        "theme_not_found", "Theme does not exist in the catalogue",
                    )
                val lockedStyles = configuration.pages.flatMap { page ->
                    page.widgets
                        .filter { widget -> page.locked || widget.locked }
                        .mapNotNull { widget ->
                            widget.style?.let { style -> widget.id to style }
                        }
                }.toMap()
                val themed = configuration.applyTheme(theme)
                themed.copy(
                    pages = themed.pages.map { page ->
                        page.copy(
                            widgets = page.widgets.map { widget ->
                                lockedStyles[widget.id]?.let { style ->
                                    widget.withStyle(style)
                                } ?: widget
                            },
                        )
                    },
                ) to JSONObject().put("themeId", theme.id)
                    .put("preservedStyleOverrides", lockedStyles.size)
            }
            else -> throw launcherFailure(
                "validation_failed", "unknown layout operation $op",
            )
        }
    }

    private fun pageManageAutomation(command: DikcizAutomationCommand): JSONObject {
        val request = command.request
        val action = request.getString(DikcizAutomationControlPlane.KEY_ACTION)
        val configuration = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
        return when (action) {
            DikcizAutomationControlPlane.ACTION_CREATE -> createAutomationPage(request, configuration)
            DikcizAutomationControlPlane.ACTION_DELETE -> deleteAutomationPage(request)
            DikcizAutomationControlPlane.ACTION_RENAME -> {
                val pageID = request.getString(DikcizAutomationControlPlane.KEY_PAGE_ID)
                val title = request.getString(DikcizAutomationControlPlane.KEY_TITLE)
                mutateAutomationPage(pageID, action) { current, page ->
                    if (page.locked) throw launcherFailure("page_locked", "Page is locked")
                    if (title.length > current.limits.maxTitleCharacters) {
                        throw launcherFailure("validation_failed", "title exceeds the configured limit")
                    }
                    current.replacePage(pageID) { it.copy(title = title) }
                }
            }
            DikcizAutomationControlPlane.ACTION_MOVE -> {
                val pageID = request.getString(DikcizAutomationControlPlane.KEY_PAGE_ID)
                val direction = PageMoveDirection.entries.first {
                    it.persistedValue == request.getString(DikcizAutomationControlPlane.KEY_DIRECTION)
                }
                mutateAutomationPage(pageID, action) { current, page ->
                    if (page.locked) throw launcherFailure("page_locked", "Page is locked")
                    val neighbour = current.adjacentPage(page, direction)
                        ?: throw launcherFailure("page_move_unavailable", "No page sits in that direction")
                    if (neighbour.locked) throw launcherFailure("page_locked", "Neighbouring page is locked")
                    current.withExchangedPagePositions(page, neighbour)
                }
            }
            DikcizAutomationControlPlane.ACTION_LOCK -> {
                val pageID = request.getString(DikcizAutomationControlPlane.KEY_PAGE_ID)
                val locked = request.getBoolean(DikcizAutomationControlPlane.KEY_LOCKED)
                mutateAutomationPage(pageID, action) { current, _ ->
                    current.replacePage(pageID) { it.copy(locked = locked) }
                }
            }
            DikcizAutomationControlPlane.ACTION_SET_HOME -> {
                val pageID = request.getString(DikcizAutomationControlPlane.KEY_PAGE_ID)
                mutateAutomationPage(pageID, action) { current, _ ->
                    current.copy(homePageID = pageID)
                }
            }
            else -> throw automationFailure("unsupported pageManage action")
        }
    }

    private fun mutateAutomationPage(
        pageID: String,
        action: String,
        transform: (HomeConfiguration, HomePage) -> HomeConfiguration,
    ): JSONObject {
        if (!updateConfiguration { current ->
                val page = current.pages.firstOrNull { it.id == pageID }
                    ?: throw launcherFailure("page_not_found", "Page does not exist")
                transform(current, page)
            }
        ) {
            throw automationFailure(MESSAGE_CONFIGURATION_SAVE_FAILED)
        }
        val saved = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
        val page = saved.pages.first { it.id == pageID }
        dikcizLogger.info(EVENT_PAGE_MANAGED, mapOf(FIELD_PAGE_ID to pageID, FIELD_ACTION to action))
        return pageManageDocument(saved, page, action)
    }

    private fun createAutomationPage(request: JSONObject, configuration: HomeConfiguration): JSONObject {
        val referenceID = request.optString(
            DikcizAutomationControlPlane.KEY_PAGE_ID,
            configuration.selectedPageID,
        )
        val axis = if (request.optString(DikcizAutomationControlPlane.KEY_AXIS, "horizontal") == "vertical") {
            PageNavigationAxis.Vertical
        } else {
            PageNavigationAxis.Horizontal
        }
        val side = if (request.optString(DikcizAutomationControlPlane.KEY_SIDE, "after") == "before") {
            PageInsertionSide.Before
        } else {
            PageInsertionSide.After
        }
        val title = if (request.has(DikcizAutomationControlPlane.KEY_TITLE)) {
            request.getString(DikcizAutomationControlPlane.KEY_TITLE)
        } else {
            getString(R.string.dikciz_new_page)
        }
        var createdPage: HomePage? = null
        if (!updateConfiguration { current ->
                val reference = current.pages.firstOrNull { it.id == referenceID }
                    ?: throw launcherFailure("page_not_found", "Reference page does not exist")
                if (reference.locked) throw launcherFailure("page_locked", "Reference page is locked")
                if (title.length > current.limits.maxTitleCharacters) {
                    throw launcherFailure("validation_failed", "title exceeds the configured limit")
                }
                if (current.pages.size >= current.limits.maxPages) {
                    throw launcherFailure("page_limit", "Page limit reached")
                }
                val insertion = current.pageRailInsertion(reference, axis, side)
                if (insertion.position.column >= current.limits.maxPages ||
                    insertion.position.row >= current.limits.maxPages ||
                    insertion.pages.any { page ->
                        page.position.column >= current.limits.maxPages ||
                            page.position.row >= current.limits.maxPages
                    }
                ) {
                    throw launcherFailure("page_limit", "Page limit reached")
                }
                val page = HomePage(
                    id = newPageID(),
                    title = title,
                    position = insertion.position,
                    widgets = emptyList(),
                )
                createdPage = page
                DikcizProfiles.withPageAddedToActiveProfile(
                    current.copy(
                        selectedPageID = page.id,
                        pages = insertion.pages + page,
                    ),
                    page.id,
                )
            }
        ) {
            throw automationFailure(MESSAGE_CONFIGURATION_SAVE_FAILED)
        }
        val saved = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
        val page = createdPage ?: throw automationFailure(MESSAGE_CONFIGURATION_SAVE_FAILED)
        dikcizLogger.info(EVENT_PAGE_MANAGED, mapOf(FIELD_PAGE_ID to page.id, FIELD_ACTION to "create"))
        return pageManageDocument(saved, page, DikcizAutomationControlPlane.ACTION_CREATE)
    }

    private fun deleteAutomationPage(request: JSONObject): JSONObject {
        if (!request.optBoolean(DikcizAutomationControlPlane.KEY_CONFIRM)) {
            throw launcherFailure("confirmation_required", "pageManage delete requires confirm true")
        }
        val pageID = request.getString(DikcizAutomationControlPlane.KEY_PAGE_ID)
        var deletedWidgetCount = 0
        if (!updateConfiguration { current ->
                val page = current.pages.firstOrNull { it.id == pageID }
                    ?: throw launcherFailure("page_not_found", "Page does not exist")
                if (page.locked) throw launcherFailure("page_locked", "Page is locked")
                if (page.widgets.any { it.locked }) {
                    throw launcherFailure("widget_locked", "Page contains a locked widget; unlock it first")
                }
                if (current.pages.size <= MINIMUM_PAGE_COUNT) {
                    throw launcherFailure("last_page", "The last page cannot be deleted")
                }
                deletedWidgetCount = page.widgets.size
                val deletionAxis = current.pages.pageDeletionAxis(page)
                val remainingPages = current.pages
                    .filterNot { candidate -> candidate.id == page.id }
                    .compactPageCoordinatesAfterDeletion(page, deletionAxis)
                DikcizProfiles.withPageRemoved(
                    current.copy(
                        homePageID = if (current.homePageID == page.id) {
                            remainingPages.first().id
                        } else {
                            current.homePageID
                        },
                        selectedPageID = if (current.selectedPageID == page.id) {
                            remainingPages.first().id
                        } else {
                            current.selectedPageID
                        },
                        pages = remainingPages,
                    ),
                    page.id,
                )
            }
        ) {
            throw automationFailure(MESSAGE_CONFIGURATION_SAVE_FAILED)
        }
        val saved = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
        dikcizLogger.info(EVENT_PAGE_MANAGED, mapOf(FIELD_PAGE_ID to pageID, FIELD_ACTION to "delete"))
        return JSONObject()
            .put(DikcizAutomationControlPlane.KEY_ACTION, DikcizAutomationControlPlane.ACTION_DELETE)
            .put("deletedPageId", pageID)
            .put("deletedWidgetCount", deletedWidgetCount)
            .put("homePageId", saved.homePageID)
            .put("selectedPageId", saved.selectedPageID)
            .put("pageCount", saved.pages.size)
    }

    /** Hidden set to redact for the current actor (empty = authority). */
    private fun hiddenRedactionSet(): Set<String> =
        if (actorMaySeeHidden()) emptySet() else hiddenPackages()

    private fun enrichedWidgetDocument(page: HomePage, widget: HomeWidget): JSONObject {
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
            is AppGroupHomeWidget -> document.put(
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
            is ScriptDashboardHomeWidget -> Unit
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
    private fun widgetManageAutomation(command: DikcizAutomationCommand): JSONObject {
        val request = command.request
        val action = request.getString(DikcizAutomationControlPlane.KEY_ACTION)
        val configuration = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
        val address = request.getString(DikcizAutomationControlPlane.KEY_WIDGET_ADDRESS)
        val target = configuration.scriptWidgetTarget(address)
            ?: throw launcherFailure("widget_not_found", "Widget address does not exist")
        return when (action) {
            DikcizAutomationControlPlane.ACTION_DELETE -> {
                if (!request.optBoolean(DikcizAutomationControlPlane.KEY_CONFIRM)) {
                    throw launcherFailure("confirmation_required", "widgetManage delete requires confirm true")
                }
                var deletedTitle: String? = ""
                var deletedType = ""
                if (!updateConfiguration { current ->
                        val page = current.pages.firstOrNull { it.id == target.pageID }
                            ?: throw launcherFailure("widget_not_found", "Widget address does not exist")
                        val widget = page.findWidget(target.widgetID)
                            ?: throw launcherFailure("widget_not_found", "Widget address does not exist")
                        if (page.locked) throw launcherFailure("page_locked", "Page is locked")
                        if (widget.locked) throw launcherFailure("widget_locked", "Widget is locked")
                        // Mutation echo redaction: deleting by
                        // address must not return a hidden placed
                        // widget's (custom) title without hidden
                        // authority, matching widgetGet.
                        deletedTitle = DikcizWebWidgetContext.mutationTitleEcho(
                            widget,
                            current.frecency.hiddenPackages,
                            DikcizActorPipeline.maySeeHidden(command.actor),
                        )
                        deletedType = widget.typeReferenceValue()
                        current.replacePage(page.id) { currentPage ->
                            currentPage.copy(
                                widgets = currentPage.widgets.filterNot { it.id == widget.id },
                            )
                        }
                    }
                ) {
                    throw automationFailure(MESSAGE_CONFIGURATION_SAVE_FAILED)
                }
                dikcizLogger.info(EVENT_WIDGET_MANAGED, mapOf(FIELD_WIDGET_ID to target.widgetID, FIELD_ACTION to action))
                JSONObject()
                    .put(DikcizAutomationControlPlane.KEY_ACTION, action)
                    .put("deletedWidgetAddress", address)
                    .put("deletedWidgetId", target.widgetID)
                    .put(DikcizAutomationControlPlane.KEY_PAGE_ID, target.pageID)
                    .put(
                        DikcizAutomationControlPlane.KEY_TITLE,
                        deletedTitle ?: JSONObject.NULL,
                    )
                    .put("type", deletedType)
            }
            DikcizAutomationControlPlane.ACTION_PATCH -> patchAutomationWidget(request, target, action)
            DikcizAutomationControlPlane.ACTION_SAVE_TO_LIBRARY -> {
                val page = configuration.pages.first { it.id == target.pageID }
                val widget = page.widgets.first { it.id == target.widgetID }
                val htmlWidget = widget as? HtmlHomeWidget
                    ?: throw launcherFailure("validation_failed", "saveToLibrary requires an HTML widget")
                val packageID = request.getString(DikcizAutomationControlPlane.KEY_PACKAGE_ID)
                val existingIDs = try {
                    homeConfigStore.htmlWidgetPackages().map { it.id }.toSet()
                } catch (exception: HomeConfigException) {
                    throw launcherFailure("widget_library_unavailable", exception.message.orEmpty())
                }
                if (packageID in existingIDs && !request.optBoolean(DikcizAutomationControlPlane.KEY_CONFIRM)) {
                    throw launcherFailure(
                        "confirmation_required",
                        "Widget package $packageID already exists; pass confirm true to replace it",
                    )
                }
                val savedPackage = try {
                    homeConfigStore.saveHtmlWidgetPackage(htmlWidget, packageID)
                } catch (exception: HomeConfigException) {
                    throw launcherFailure("widget_library_unavailable", exception.message.orEmpty())
                }
                dikcizLogger.info(EVENT_WIDGET_MANAGED, mapOf(FIELD_WIDGET_ID to target.widgetID, FIELD_ACTION to action))
                JSONObject()
                    .put(DikcizAutomationControlPlane.KEY_ACTION, action)
                    .put(DikcizAutomationControlPlane.KEY_PACKAGE_ID, savedPackage.id)
                    .put(DikcizAutomationControlPlane.KEY_TITLE, savedPackage.title)
                    .put("replaced", packageID in existingIDs)
                    .put(
                        "defaultSpan",
                        JSONObject()
                            .put(DikcizAutomationControlPlane.KEY_COLUMN_SPAN, savedPackage.defaultSpan.columnSpan)
                            .put(DikcizAutomationControlPlane.KEY_ROW_SPAN, savedPackage.defaultSpan.rowSpan),
                    )
                    .put("heightMode", savedPackage.defaultHeightMode.persistedValue)
            }
            else -> throw automationFailure("unsupported widgetManage action")
        }
    }

    private fun patchAutomationWidget(
        request: JSONObject,
        target: DikcizScriptWidgetTarget,
        action: String,
    ): JSONObject {
        val patchFields = listOf(
            DikcizAutomationControlPlane.KEY_TITLE,
            DikcizAutomationControlPlane.KEY_ENABLED,
            DikcizAutomationControlPlane.KEY_LOCKED,
            DikcizAutomationControlPlane.KEY_STYLE,
            DikcizAutomationControlPlane.KEY_COMPONENT,
            DikcizAutomationControlPlane.KEY_DISPLAY_STYLE,
            DikcizAutomationControlPlane.KEY_COMPONENTS,
            DikcizAutomationControlPlane.KEY_SHOW_TITLE,
        ).filter(request::has)
        val isUnlockOnly = patchFields == listOf(DikcizAutomationControlPlane.KEY_LOCKED) &&
            !request.getBoolean(DikcizAutomationControlPlane.KEY_LOCKED)
        val parsedStyle: DikcizStyle? = if (request.has(DikcizAutomationControlPlane.KEY_STYLE) &&
            !request.isNull(DikcizAutomationControlPlane.KEY_STYLE)
        ) {
            try {
                DikcizStyleCodec.parseOptionalStyle(request, "widgetManage patch")
                    ?: throw launcherFailure("validation_failed", "style must be an object or null")
            } catch (exception: HomeConfigException) {
                throw launcherFailure("validation_failed", exception.message.orEmpty())
            }
        } else {
            null
        }
        if (!updateConfiguration { current ->
                val page = current.pages.firstOrNull { it.id == target.pageID }
                    ?: throw launcherFailure("widget_not_found", "Widget address does not exist")
                val widget = page.findWidget(target.widgetID)
                    ?: throw launcherFailure("widget_not_found", "Widget address does not exist")
                if (page.locked) throw launcherFailure("page_locked", "Page is locked")
                if (widget.locked && !isUnlockOnly) {
                    throw launcherFailure("widget_locked", "Widget is locked")
                }
                if (request.has(DikcizAutomationControlPlane.KEY_TITLE) &&
                    request.getString(DikcizAutomationControlPlane.KEY_TITLE).length >
                    current.limits.maxTitleCharacters
                ) {
                    throw launcherFailure("validation_failed", "title exceeds the configured limit")
                }
                val patched = patchWidgetFields(widget, request, parsedStyle)
                current.replacePage(page.id) { currentPage ->
                    currentPage.replaceWidget(widget.id) { patched }
                }
            }
        ) {
            throw automationFailure(MESSAGE_CONFIGURATION_SAVE_FAILED)
        }
        val saved = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
        val savedPage = saved.pages.first { it.id == target.pageID }
        val savedWidget = savedPage.widgets.first { it.id == target.widgetID }
        dikcizLogger.info(EVENT_WIDGET_MANAGED, mapOf(FIELD_WIDGET_ID to target.widgetID, FIELD_ACTION to action))
        return enrichedWidgetDocument(savedPage, savedWidget)
            .put(DikcizAutomationControlPlane.KEY_ACTION, action)
    }

    private fun patchWidgetFields(
        widget: HomeWidget,
        request: JSONObject,
        parsedStyle: DikcizStyle?,
    ): HomeWidget {
        val title = if (request.has(DikcizAutomationControlPlane.KEY_TITLE)) {
            request.getString(DikcizAutomationControlPlane.KEY_TITLE)
        } else {
            widget.title
        }
        val enabled = if (request.has(DikcizAutomationControlPlane.KEY_ENABLED)) {
            request.getBoolean(DikcizAutomationControlPlane.KEY_ENABLED)
        } else {
            widget.enabled
        }
        val locked = if (request.has(DikcizAutomationControlPlane.KEY_LOCKED)) {
            request.getBoolean(DikcizAutomationControlPlane.KEY_LOCKED)
        } else {
            widget.locked
        }
        val style = if (request.has(DikcizAutomationControlPlane.KEY_STYLE)) parsedStyle else widget.style
        fun rejectField(field: String, type: String): Nothing {
            throw launcherFailure("validation_failed", "$field is not valid for $type widgets")
        }
        return when (widget) {
            is HtmlHomeWidget -> {
                if (request.has(DikcizAutomationControlPlane.KEY_COMPONENT)) rejectField("component", "html")
                if (request.has(DikcizAutomationControlPlane.KEY_DISPLAY_STYLE)) rejectField("displayStyle", "html")
                if (request.has(DikcizAutomationControlPlane.KEY_COMPONENTS)) rejectField("components", "html")
                widget.copy(
                    title = title,
                    enabled = enabled,
                    locked = locked,
                    style = style,
                    showTitle = if (
                        request.has(DikcizAutomationControlPlane.KEY_SHOW_TITLE)
                    ) {
                        request.getBoolean(
                            DikcizAutomationControlPlane.KEY_SHOW_TITLE,
                        )
                    } else {
                        widget.showTitle
                    },
                )
            }
            is AppHomeWidget -> {
                if (request.has(DikcizAutomationControlPlane.KEY_SHOW_TITLE)) rejectField("showTitle", "app")
                if (request.has(DikcizAutomationControlPlane.KEY_COMPONENTS)) rejectField("components", "app")
                widget.copy(
                    title = title,
                    component = if (request.has(DikcizAutomationControlPlane.KEY_COMPONENT)) {
                        request.getString(DikcizAutomationControlPlane.KEY_COMPONENT)
                    } else {
                        widget.component
                    },
                    displayStyle = if (request.has(DikcizAutomationControlPlane.KEY_DISPLAY_STYLE)) {
                        AppWidgetDisplayStyle.fromPersistedValue(
                            request.getString(DikcizAutomationControlPlane.KEY_DISPLAY_STYLE),
                        ) ?: throw launcherFailure("validation_failed", "unknown displayStyle")
                    } else {
                        widget.displayStyle
                    },
                    enabled = enabled,
                    locked = locked,
                    style = style,
                )
            }
            is AppGroupHomeWidget -> {
                if (request.has(DikcizAutomationControlPlane.KEY_SHOW_TITLE)) rejectField("showTitle", "appGroup")
                if (request.has(DikcizAutomationControlPlane.KEY_COMPONENT)) rejectField("component", "appGroup")
                if (request.has(DikcizAutomationControlPlane.KEY_DISPLAY_STYLE)) rejectField("displayStyle", "appGroup")
                widget.copy(
                    title = title,
                    components = if (request.has(DikcizAutomationControlPlane.KEY_COMPONENTS)) {
                        val components = request.getJSONArray(DikcizAutomationControlPlane.KEY_COMPONENTS)
                        (0 until components.length()).map(components::getString)
                    } else {
                        widget.components
                    },
                    enabled = enabled,
                    locked = locked,
                    style = style,
                )
            }
            is ProviderHomeWidget -> {
                if (request.has(DikcizAutomationControlPlane.KEY_SHOW_TITLE)) rejectField("showTitle", "provider")
                if (request.has(DikcizAutomationControlPlane.KEY_COMPONENT)) rejectField("component", "provider")
                if (request.has(DikcizAutomationControlPlane.KEY_DISPLAY_STYLE)) rejectField("displayStyle", "provider")
                if (request.has(DikcizAutomationControlPlane.KEY_COMPONENTS)) rejectField("components", "provider")
                widget.copy(title = title, enabled = enabled, locked = locked, style = style)
            }
            is ScriptDashboardHomeWidget -> {
                if (request.has(DikcizAutomationControlPlane.KEY_SHOW_TITLE)) rejectField("showTitle", "scriptDashboard")
                if (request.has(DikcizAutomationControlPlane.KEY_COMPONENT)) rejectField("component", "scriptDashboard")
                if (request.has(DikcizAutomationControlPlane.KEY_DISPLAY_STYLE)) rejectField("displayStyle", "scriptDashboard")
                if (request.has(DikcizAutomationControlPlane.KEY_COMPONENTS)) rejectField("components", "scriptDashboard")
                widget.copy(title = title, enabled = enabled, locked = locked, style = style)
            }
        }
    }

    /**
     * Applies a catalogue theme the way the theme picker does, except style
     * overrides on locked pages and locked widgets are preserved: a lock
     * means that item is not edited, including by a theme.
     */
    private fun themeApplyAutomation(command: DikcizAutomationCommand): JSONObject {
        val themeID = command.request.getString(DikcizAutomationControlPlane.KEY_THEME_ID)
        val catalog = try {
            dikcizThemeStore.loadCatalog()
        } catch (exception: HomeConfigException) {
            throw launcherFailure("theme_catalogue_unavailable", exception.message.orEmpty())
        }
        val theme = catalog.themes.firstOrNull { it.id == themeID }
            ?: throw launcherFailure("theme_not_found", "Theme does not exist in the catalogue")
        var preservedStyleOverrides = 0
        if (!updateConfiguration { current ->
                val lockedStyles = current.pages.flatMap { page ->
                    page.widgets
                        .filter { widget -> page.locked || widget.locked }
                        .mapNotNull { widget -> widget.style?.let { style -> widget.id to style } }
                }.toMap()
                preservedStyleOverrides = lockedStyles.size
                val themed = current.applyTheme(theme)
                themed.copy(
                    pages = themed.pages.map { page ->
                        page.copy(
                            widgets = page.widgets.map { widget ->
                                lockedStyles[widget.id]?.let { style -> widget.withStyle(style) } ?: widget
                            },
                        )
                    },
                )
            }
        ) {
            throw automationFailure(MESSAGE_CONFIGURATION_SAVE_FAILED)
        }
        val saved = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
        dikcizLogger.info(EVENT_THEME_APPLIED, mapOf(FIELD_THEME_ID to theme.id))
        return JSONObject()
            .put(DikcizAutomationControlPlane.KEY_THEME_ID, theme.id)
            .put(DikcizAutomationControlPlane.KEY_TITLE, theme.title)
            .put("selectedThemeId", saved.selectedThemeID ?: JSONObject.NULL)
            .put("themeState", saved.themeState(catalog).persistedValue)
            .put("preservedStyleOverrides", preservedStyleOverrides)
    }

    /** Read-only discovery for launcher structure: templates, themes, fonts, wallpapers. */
    private fun launcherCatalogueAutomation(): JSONObject {
        val configuration = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
        val packages = try {
            homeConfigStore.htmlWidgetPackages()
        } catch (exception: HomeConfigException) {
            throw launcherFailure("widget_library_unavailable", exception.message.orEmpty())
        }
        val catalog = try {
            dikcizThemeStore.loadCatalog()
        } catch (exception: HomeConfigException) {
            throw launcherFailure("theme_catalogue_unavailable", exception.message.orEmpty())
        }
        val widgetPackages = JSONArray()
        packages.forEach { widgetPackage ->
            widgetPackages.put(
                JSONObject()
                    .put(DikcizAutomationControlPlane.KEY_PACKAGE_ID, widgetPackage.id)
                    .put(DikcizAutomationControlPlane.KEY_TITLE, widgetPackage.title)
                    .put("description", widgetPackage.description)
                    .put(
                        "defaultSpan",
                        JSONObject()
                            .put(DikcizAutomationControlPlane.KEY_COLUMN_SPAN, widgetPackage.defaultSpan.columnSpan)
                            .put(DikcizAutomationControlPlane.KEY_ROW_SPAN, widgetPackage.defaultSpan.rowSpan),
                    )
                    .put("heightMode", widgetPackage.defaultHeightMode.persistedValue),
            )
        }
        val themes = JSONArray()
        catalog.themes.forEach { theme ->
            themes.put(
                JSONObject()
                    .put(DikcizAutomationControlPlane.KEY_THEME_ID, theme.id)
                    .put(DikcizAutomationControlPlane.KEY_TITLE, theme.title)
                    .put("selected", theme.id == configuration.selectedThemeID),
            )
        }
        return JSONObject()
            .put("widgetPackages", widgetPackages)
            .put("widgetTypes", JSONArray(listOf("html", "appGroup", "scriptDashboard")))
            .put("themes", themes)
            .put("selectedThemeId", configuration.selectedThemeID ?: JSONObject.NULL)
            .put("themeState", configuration.themeState(catalog).persistedValue)
            .put("rejectedThemeCount", catalog.rejectedThemeCount)
            .put(
                "fonts",
                JSONObject()
                    .put("bundled", JSONArray(DikcizBundledFont.entries.map { it.persistedValue }))
                    .put("system", JSONArray(DikcizSystemFont.entries.map { it.persistedValue }))
                    .put("local", JSONArray(localCatalogueFiles(homeConfigStore.fontDirectory) {
                        DikcizStyleCodec.isSupportedLocalFontFileName(it)
                    })),
            )
            .put(
                "wallpapers",
                JSONArray(localCatalogueFiles(homeConfigStore.wallpaperDirectory) {
                    DikcizLauncherBackgroundCodec.isSupportedWallpaperFileName(it)
                }),
            )
            .put(
                "limits",
                JSONObject()
                    .put("maxPages", configuration.limits.maxPages)
                    .put("maxWidgetsPerPage", configuration.limits.maxWidgetsPerPage)
                    .put("maxTitleCharacters", configuration.limits.maxTitleCharacters),
            )
    }

    private fun localCatalogueFiles(directory: java.io.File, supported: (String) -> Boolean): List<String> {
        return directory.listFiles().orEmpty()
            .filter { file -> file.isFile && supported(file.name) }
            .map { file -> file.name }
            .sorted()
            .take(MAXIMUM_CATALOGUE_FILES)
    }

    /** Installed Android app-widget providers, paged like the app catalogue. */
    private fun providerCatalogueAutomation(command: DikcizAutomationCommand): JSONObject {
        val request = command.request
        val query = request.optString(DikcizAutomationControlPlane.KEY_QUERY, EMPTY_QUERY)
        val offset = request.optInt(DikcizAutomationControlPlane.KEY_OFFSET, 0)
        val limit = request.optInt(
            DikcizAutomationControlPlane.KEY_LIMIT,
            DikcizAutomationControlPlane.MAXIMUM_CATALOGUE_LIMIT,
        )
        val hidden = if (DikcizActorPipeline.maySeeHidden(command.actor)) {
            emptySet()
        } else {
            hiddenPackages()
        }
        val providers = appWidgetManager.installedProviders
            .filter { providerInfo -> providerInfo.provider.packageName != packageName }
            // Hidden apps' widget providers name the package too.
            .filter { providerInfo -> providerInfo.provider.packageName !in hidden }
            .map { providerInfo ->
                val label = widgetPickerCatalogue.providerWidgetTitle(providerInfo)
                providerInfo to label
            }
            .filter { (providerInfo, label) ->
                DikcizAppCatalogue.matchesQuery(query, label, providerInfo.provider.packageName)
            }
            .sortedWith(
                compareBy<Pair<AppWidgetProviderInfo, String>, String>(
                    String.CASE_INSENSITIVE_ORDER,
                ) { it.second }
                    .thenBy { it.first.provider.flattenToString() },
            )
        val page = providers.drop(offset).take(limit)
        val entries = JSONArray()
        page.forEach { (providerInfo, label) ->
            entries.put(
                JSONObject()
                    .put(DikcizAutomationControlPlane.KEY_PROVIDER, providerInfo.provider.flattenToString())
                    .put(KEY_PACKAGE_NAME, providerInfo.provider.packageName)
                    .put(KEY_LABEL, label.take(MAXIMUM_APP_LABEL_CHARACTERS))
                    // loadDescription, target cells and widget features are
                    // API 31; older devices report null/0/false.
                    .put("description", if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        providerInfo.loadDescription(this)?.toString()
                            ?.take(MAXIMUM_APP_LABEL_CHARACTERS) ?: JSONObject.NULL
                    } else {
                        JSONObject.NULL
                    })
                    .put("minWidthDp", providerInfo.minWidth)
                    .put("minHeightDp", providerInfo.minHeight)
                    .put("targetCellWidth", if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        providerInfo.targetCellWidth
                    } else {
                        0
                    })
                    .put("targetCellHeight", if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        providerInfo.targetCellHeight
                    } else {
                        0
                    })
                    .put("configurable", providerInfo.configure != null)
                    .put("reconfigurable", Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        providerInfo.widgetFeatures and
                        AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0),
            )
        }
        val nextOffset = offset + page.size
        return JSONObject()
            .put("providers", entries)
            .put(KEY_ENTRY_COUNT, providers.size)
            .put(DikcizAutomationControlPlane.KEY_OFFSET, offset)
            .put(DikcizAutomationControlPlane.KEY_LIMIT, limit)
            .put("hasMore", nextOffset < providers.size)
            .put("nextOffset", if (nextOffset < providers.size) nextOffset else JSONObject.NULL)
            .put(KEY_TRUNCATED, nextOffset < providers.size)
    }

    /**
     * Provider-widget add and reconfigure through the same pending flow the
     * native picker uses. Binding or configuration may need the phone
     * owner's approval, so add reports a pending state instead of claiming
     * the widget exists; verify afterwards with homeGet or widgetGet.
     */
    private fun providerManageAutomation(command: DikcizAutomationCommand): JSONObject {
        val request = command.request
        val action = request.getString(DikcizAutomationControlPlane.KEY_ACTION)
        val configuration = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
        return when (action) {
            DikcizAutomationControlPlane.ACTION_ADD -> {
                if (pendingProviderWidget != null) {
                    throw launcherFailure(
                        "provider_add_pending",
                        "Another provider widget is waiting for binding or configuration on the phone",
                    )
                }
                val providerComponent = ComponentName.unflattenFromString(
                    request.getString(DikcizAutomationControlPlane.KEY_PROVIDER),
                ) ?: throw launcherFailure("validation_failed", "provider must be an Android component")
                val providerInfo = appWidgetManager.installedProviders.firstOrNull { candidate ->
                    candidate.provider == providerComponent
                } ?: throw launcherFailure("provider_not_found", "Provider widget is not installed")
                val pageID = request.optString(
                    DikcizAutomationControlPlane.KEY_PAGE_ID,
                    configuration.selectedPageID,
                )
                val page = configuration.pages.firstOrNull { it.id == pageID }
                    ?: throw launcherFailure("page_not_found", "Widget target page does not exist")
                if (page.locked) throw launcherFailure("page_locked", "Widget target page is locked")
                val placement = DikcizGridLayoutEngine.placePreferredSpan(
                    grid = configuration.nativeGrid,
                    occupied = page.occupiedCells(),
                    preferred = DikcizWidgetSpans.PROVIDER,
                )
                if (placement is DikcizGridPlacement.Rejected) throw gridFailure(placement.failure)
                val title = if (request.has(DikcizAutomationControlPlane.KEY_TITLE)) {
                    request.getString(DikcizAutomationControlPlane.KEY_TITLE)
                } else {
                    widgetPickerCatalogue.providerWidgetTitle(providerInfo)
                }
                if (title.length > configuration.limits.maxTitleCharacters) {
                    throw launcherFailure("validation_failed", "title exceeds the configured limit")
                }
                val widgetID = newWidgetID(title)
                    ?: throw automationFailure(MESSAGE_WIDGET_ID_UNAVAILABLE)
                val appWidgetID = appWidgetHost.allocateAppWidgetId()
                val widget = ProviderHomeWidget(
                    id = widgetID,
                    title = title,
                    provider = providerInfo.provider.flattenToString(),
                    appWidgetID = appWidgetID,
                    enabled = true,
                    cell = (placement as DikcizGridPlacement.Placed).rectangle,
                )
                pendingProviderWidget = PendingProviderWidget(
                    WidgetInsertionTarget(page.id, page.widgets.size),
                    providerInfo,
                    widget,
                )
                val bindState = if (appWidgetManager.bindAppWidgetIdIfAllowed(appWidgetID, providerInfo.provider)) {
                    continueProviderWidgetAddition()
                    if (pendingProviderWidget == null) "added" else "configuration_pending"
                } else {
                    val bindIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetID)
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, providerInfo.provider)
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, providerInfo.profile)
                    }
                    try {
                        startActivityForResult(bindIntent, APP_WIDGET_BIND_REQUEST_CODE)
                        dikcizLogger.info(EVENT_WIDGET_BIND_APPROVAL_REQUESTED)
                        "bind_approval_pending"
                    } catch (exception: ActivityNotFoundException) {
                        discardPendingProviderWidget(EVENT_WIDGET_BIND_FAILED, exception)
                        throw launcherFailure("provider_bind_unavailable", "Android bind approval is unavailable")
                    } catch (exception: SecurityException) {
                        discardPendingProviderWidget(EVENT_WIDGET_BIND_FAILED, exception)
                        throw launcherFailure("provider_bind_unavailable", "Android bind approval is unavailable")
                    }
                }
                dikcizLogger.info(EVENT_WIDGET_MANAGED, mapOf(FIELD_WIDGET_ID to widget.id, FIELD_ACTION to action))
                JSONObject()
                    .put(DikcizAutomationControlPlane.KEY_ACTION, action)
                    .put("state", bindState)
                    // Mutation echo redaction: a hidden provider's
                    // component (and its default title) does not
                    // ride the result without hidden authority.
                    .put(
                        DikcizAutomationControlPlane.KEY_PROVIDER,
                        DikcizWebWidgetContext.providerComponentEcho(
                            widget.provider, hiddenPackages(),
                            DikcizActorPipeline.maySeeHidden(command.actor),
                        ) ?: JSONObject.NULL,
                    )
                    .put(DikcizAutomationControlPlane.KEY_PAGE_ID, page.id)
                    .put("widgetId", widget.id)
                    .put("appWidgetId", widget.appWidgetID)
                    .put(
                        DikcizAutomationControlPlane.KEY_TITLE,
                        DikcizWebWidgetContext.mutationTitleEcho(
                            widget, hiddenPackages(),
                            DikcizActorPipeline.maySeeHidden(command.actor),
                        ) ?: JSONObject.NULL,
                    )
                    .put("configurable", providerInfo.configure != null)
            }
            DikcizAutomationControlPlane.ACTION_RECONFIGURE -> {
                val address = request.getString(DikcizAutomationControlPlane.KEY_WIDGET_ADDRESS)
                val target = configuration.scriptWidgetTarget(address)
                    ?: throw launcherFailure("widget_not_found", "Widget address does not exist")
                val page = configuration.pages.first { it.id == target.pageID }
                val widget = page.widgets.first { it.id == target.widgetID } as? ProviderHomeWidget
                    ?: throw launcherFailure("validation_failed", "reconfigure requires a provider widget")
                if (page.locked) throw launcherFailure("page_locked", "Page is locked")
                if (widget.locked) throw launcherFailure("widget_locked", "Widget is locked")
                val providerInfo = providerInfoFor(widget)
                if (providerInfo?.configure == null) {
                    throw launcherFailure(
                        "provider_configuration_unavailable",
                        "Provider widget has no configuration activity",
                    )
                }
                if (pendingProviderReconfiguration != null) {
                    throw launcherFailure(
                        "provider_reconfigure_pending",
                        "Another provider reconfiguration is open on the phone",
                    )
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
                } catch (exception: ActivityNotFoundException) {
                    providerReconfigurationFailed(widget, exception)
                    throw launcherFailure("provider_configuration_unavailable", "Configuration activity is unavailable")
                } catch (exception: SecurityException) {
                    providerReconfigurationFailed(widget, exception)
                    throw launcherFailure("provider_configuration_unavailable", "Configuration activity is unavailable")
                }
                dikcizLogger.info(EVENT_PROVIDER_WIDGET_RECONFIGURATION_REQUESTED, mapOf(FIELD_WIDGET_ID to widget.id))
                JSONObject()
                    .put(DikcizAutomationControlPlane.KEY_ACTION, action)
                    .put("state", "configuration_pending")
                    .put(DikcizAutomationControlPlane.KEY_WIDGET_ADDRESS, address)
                    // Addressed by widgetAddress only: echoing the
                    // component would name a hidden package.
                    .put(
                        DikcizAutomationControlPlane.KEY_PROVIDER,
                        DikcizWebWidgetContext.providerComponentEcho(
                            widget.provider, hiddenPackages(),
                            DikcizActorPipeline.maySeeHidden(command.actor),
                        ) ?: JSONObject.NULL,
                    )
            }
            else -> throw automationFailure("unsupported providerManage action")
        }
    }

    /** Dry-run configuration validation; never saves or renders anything. */
    private fun configValidateAutomation(command: DikcizAutomationCommand): JSONObject {
        val document = command.request.getJSONObject(DikcizAutomationControlPlane.KEY_CONFIG)
        val configuration = try {
            homeConfigStore.validateConfigurationDocument(document)
        } catch (exception: HomeConfigException) {
            throw launcherFailure("configuration_invalid", exception.message.orEmpty())
        }
        return JSONObject()
            .put("valid", true)
            .put("pageCount", configuration.pages.size)
            .put("widgetCount", configuration.pages.sumOf { page -> page.widgets.size })
            .put("scriptCount", configuration.scripts.size)
            .put("homePageId", configuration.homePageID)
            .put("selectedPageId", configuration.selectedPageID)
            .put("selectedThemeId", configuration.selectedThemeID ?: JSONObject.NULL)
    }

    /**
     * Replaces the page grid for every page at once.
     *
     * Reflows every page before saving dimensions and rectangles together.
     * Items that cannot fit are evicted in page order.
     */
    private fun setAutomationGrid(command: DikcizAutomationCommand): JSONObject {
        val configuration = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
        val grid = DikcizNativeGrid(
            columns = command.request.getInt(DikcizAutomationControlPlane.KEY_COLUMNS),
            rows = command.request.getInt(DikcizAutomationControlPlane.KEY_ROWS),
            gapDP = command.request.getInt(DikcizAutomationControlPlane.KEY_GAP_DP),
            outerPaddingDP = command.request.getInt(
                DikcizAutomationControlPlane.KEY_OUTER_PADDING_DP,
            ),
        )
        val resized = reflowNativeGrid(configuration, grid)
        if (grid != configuration.nativeGrid && !updateConfiguration { resized }) {
            throw automationFailure(MESSAGE_CONFIGURATION_SAVE_FAILED)
        }
        dikcizLogger.info(
            EVENT_PAGE_GRID_SAVED,
            mapOf(
                FIELD_COLUMN_SPAN to grid.columns,
                FIELD_ROW_SPAN to grid.rows,
                FIELD_EVICTED_COUNT to evictedGridWidgets(configuration, resized).length(),
            ),
        )
        return automationGrid(grid).put(
            KEY_EVICTED_WIDGETS,
            evictedGridWidgets(configuration, resized),
        )
    }

    private fun chromeGetAutomation(): JSONObject {
        val configuration = homeConfiguration
            ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
        val usageAccessAvailable = DikcizDeviceAccess.state(
            applicationContext,
            DikcizDeviceAccessRequirement.UsageAccess,
        ) == DikcizDeviceAccessState.Granted
        return with(DikcizChromeCodec) {
            configuration.chrome.toResultJson(usageAccessAvailable)
        }
    }

    private fun chromeSetAutomation(command: DikcizAutomationCommand): JSONObject {
        val request = command.request
        var savedChrome: DikcizChromeConfiguration? = null
        val updated = updateConfiguration { configuration ->
            val current = configuration.chrome
            val merged = try {
                current.copy(
                    dockMode = if (request.has(DikcizAutomationControlPlane.KEY_DOCK_MODE)) {
                        checkNotNull(
                            DikcizDockMode.fromPersistedValue(
                                request.getString(DikcizAutomationControlPlane.KEY_DOCK_MODE),
                            ),
                        )
                    } else {
                        current.dockMode
                    },
                    dockCount = if (request.has(DikcizAutomationControlPlane.KEY_DOCK_COUNT)) {
                        request.getInt(DikcizAutomationControlPlane.KEY_DOCK_COUNT)
                    } else {
                        current.dockCount
                    },
                    dockHeightDp = if (request.has(DikcizAutomationControlPlane.KEY_DOCK_HEIGHT_DP)) {
                        request.getInt(DikcizAutomationControlPlane.KEY_DOCK_HEIGHT_DP)
                    } else {
                        current.dockHeightDp
                    },
                    dockShowLabels = if (request.has(DikcizAutomationControlPlane.KEY_DOCK_SHOW_LABELS)) {
                        request.getBoolean(DikcizAutomationControlPlane.KEY_DOCK_SHOW_LABELS)
                    } else {
                        current.dockShowLabels
                    },
                    pageIndicatorMode = if (
                        request.has(DikcizAutomationControlPlane.KEY_PAGE_INDICATOR_MODE)
                    ) {
                        checkNotNull(
                            DikcizPageIndicatorMode.fromPersistedValue(
                                request.getString(
                                    DikcizAutomationControlPlane.KEY_PAGE_INDICATOR_MODE,
                                ),
                            ),
                        )
                    } else {
                        current.pageIndicatorMode
                    },
                    chromeShortcuts = if (
                        request.has(DikcizAutomationControlPlane.KEY_CHROME_SHORTCUTS)
                    ) {
                        DikcizChromeCodec.parseShortcuts(
                            request.getJSONArray(
                                DikcizAutomationControlPlane.KEY_CHROME_SHORTCUTS,
                            ),
                            DikcizAutomationControlPlane.KEY_CHROME_SHORTCUTS,
                        )
                    } else {
                        current.chromeShortcuts
                    },
                )
            } catch (exception: HomeConfigException) {
                throw automationFailure(exception.message ?: MESSAGE_CONFIGURATION_SAVE_FAILED)
            }
            savedChrome = merged
            configuration.copy(chrome = merged)
        }
        if (!updated) {
            throw automationFailure(MESSAGE_CONFIGURATION_SAVE_FAILED)
        }
        val chrome = checkNotNull(savedChrome)
        dikcizLogger.info(
            EVENT_CHROME_SAVED,
            mapOf(
                FIELD_DOCK_MODE to chrome.dockMode.persistedValue,
                FIELD_PAGE_INDICATOR_MODE to chrome.pageIndicatorMode.persistedValue,
                FIELD_ENTRY_COUNT to chrome.chromeShortcuts.size,
            ),
        )
        val guardNote = if (chrome.effectiveShortcuts() != chrome.chromeShortcuts) {
            " Empty chromeShortcuts with hidden page indicators would " +
                "leave no touch path to settings, so one launcher-control " +
                "pill is rendered anyway; the saved configuration is unchanged."
        } else {
            ""
        }
        return chromeGetAutomation().put(
            KEY_DOWNGRADE_WARNING,
            "launcher.chrome (dockMode ${chrome.dockMode.persistedValue}, " +
                "pageIndicatorMode ${chrome.pageIndicatorMode.persistedValue}) is preserved " +
                "but ignored by builds before 0.40.0, which render their fixed chrome." +
                guardNote,
        )
    }


    // ---- T3 frecency / usage analytics / hide list (design §5) ----

    private fun frecencyConfiguration(): DikcizFrecencyConfiguration =
        (homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE))
            .frecency

    private fun usageAccessGranted(): Boolean =
        DikcizDeviceAccess.state(
            applicationContext,
            DikcizDeviceAccessRequirement.UsageAccess,
        ) == DikcizDeviceAccessState.Granted

    private fun notificationSignalAvailable(): Boolean =
        DikcizDeviceAccess.state(
            applicationContext,
            DikcizDeviceAccessRequirement.NotificationListener,
        ) == DikcizDeviceAccessState.Granted

    private fun frecencyGetAutomation(): JSONObject {
        val configuration = frecencyConfiguration()
        return with(DikcizFrecencyCodec) { configuration.toJson() }
            .put("usageAvailable", usageAccessGranted())
            .put("signals", JSONObject()
                .put("launch", usageAccessGranted())
                .put("foreground", usageAccessGranted())
                .put("recency", usageAccessGranted())
                .put("search", true)
                .put("notification", notificationSignalAvailable()))
    }

    private fun frecencyUpdateAutomation(command: DikcizAutomationCommand): JSONObject {
        val patch = command.request.getJSONObject(
            DikcizAutomationControlPlane.KEY_PATCH,
        )
        var saved: DikcizFrecencyConfiguration? = null
        val updated = updateConfiguration { configuration ->
            val merged = try {
                DikcizFrecencyCodec.applyPatch(
                    configuration.frecency, patch,
                    DikcizAutomationControlPlane.KEY_PATCH,
                )
            } catch (exception: HomeConfigException) {
                throw automationFailure(
                    exception.message ?: MESSAGE_CONFIGURATION_SAVE_FAILED,
                )
            }
            saved = merged
            configuration.copy(frecency = merged)
        }
        if (!updated) throw automationFailure(MESSAGE_CONFIGURATION_SAVE_FAILED)
        val frecency = checkNotNull(saved)
        val installedPackages = launchableApps()
            .map { it.component.packageName }.toSet()
        val referenced = frecency.pins.map { it.substringBefore('/') } +
            frecency.boosts.keys + frecency.exclusions + frecency.hidden
        val unknown = referenced.distinct()
            .filter { it !in installedPackages }.sorted()
        dikcizLogger.info(
            EVENT_FRECENCY_SAVED,
            mapOf(
                FIELD_ENTRY_COUNT to frecency.hidden.size,
                FIELD_RESULT_COUNT to unknown.size,
            ),
        )
        return frecencyGetAutomation()
            .put("unknownPackages", JSONArray(unknown))
            .put(
                KEY_DOWNGRADE_WARNING,
                "launcher.frecency is preserved but ignored by builds " +
                    "before 0.43.0; hidden apps reappear in their drawer.",
            )
    }

    /**
     * Merged per-package signals: usage aggregates plus the private
     * search/notification counters. Aggregates only.
     */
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

    private fun frecencyBreakdowns(
        configuration: DikcizFrecencyConfiguration,
        applications: List<DikcizLaunchableApp>,
        explainOrder: Boolean = false,
    ): Pair<List<DikcizFrecencyBreakdown>, DikcizDetailedUsage> {
        val (signals, detailed) = frecencySignals(configuration)
        val now = System.currentTimeMillis()
        val breakdowns = applications.map { application ->
            DikcizFrecencyScoring.breakdown(
                application,
                signals[application.component.packageName],
                configuration,
                now,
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
                breakdown.pinIndex?.let { breakdown.packageName to it }
            }.toMap()
    }

    private fun requireHiddenAuthority(command: DikcizAutomationCommand) =
        DikcizActorPipeline.requireHiddenAuthority(command.actor)

    private fun requireScriptUsageGrant(command: DikcizAutomationCommand) {
        // G1 dedicated bucket: explain/analytics/frecency-sort need
        // commandFrecencyRead for scripts. The includeHidden cells
        // ride commandFrecency so a script can name hidden apps;
        // the breakdown itself still needs the read bucket, or
        // commandFrecency alone would widen to behaviour data, and
        // pre-existing commandDataRead.usage scripts gain nothing.
        val actor = command.actor?.effective ?: return
        if (actor.kind in setOf(DikcizActorKind.Script, DikcizActorKind.Rule) &&
            "commandFrecencyRead" !in actor.scriptGrants
        ) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "usage breakdown requires commandFrecencyRead",
            )
        }
    }

    private fun frecencyExplainAutomation(command: DikcizAutomationCommand): JSONObject {
        requireScriptUsageGrant(command)
        val includeHidden = command.request.optBoolean(
            DikcizAutomationControlPlane.KEY_INCLUDE_HIDDEN,
        )
        if (includeHidden) requireHiddenAuthority(command)
        val configuration = frecencyConfiguration()
        val query = command.request.optString(
            DikcizAutomationControlPlane.KEY_QUERY, EMPTY_QUERY,
        )
        val offset = command.request.optInt(DikcizAutomationControlPlane.KEY_OFFSET, 0)
        val limit = command.request.optInt(
            DikcizAutomationControlPlane.KEY_LIMIT, MAXIMUM_APP_CATALOGUE_ENTRIES,
        )
        val applications = launchableApps().filter { application ->
            (includeHidden ||
                application.component.packageName !in configuration.hiddenPackages) &&
                DikcizFuzzySearch.matches(
                    query, application.label, application.component.packageName,
                )
        }
        val (ranked, detailed) = frecencyBreakdowns(
            configuration, applications, explainOrder = true,
        )
        val page = ranked.drop(offset).take(limit)
        val entries = JSONArray()
        // Non-owner privacy: coarsened daysSince/scores (see
        // DikcizFrecencyBreakdown.toJson).
        val coarsen = command.actor?.effective?.isOwner != true
        page.forEachIndexed { index, breakdown ->
            entries.put(breakdown.toJson(offset + index + 1, coarsen))
        }
        return JSONObject()
            .put(KEY_APPS, entries)
            .put(KEY_ENTRY_COUNT, ranked.size)
            .put(DikcizAutomationControlPlane.KEY_OFFSET, offset)
            .put(DikcizAutomationControlPlane.KEY_LIMIT, limit)
            .put("hasMore", offset + page.size < ranked.size)
            .put(
                "nextOffset",
                if (offset + page.size < ranked.size) offset + page.size
                else JSONObject.NULL,
            )
            .put("usageAvailable", detailed.available)
            .put("usageReason", detailed.reason ?: JSONObject.NULL)
            .put("usageTruncated", detailed.truncated)
            .put("windowDays", configuration.windowDays)
            .put("halfLifeDays", configuration.halfLifeDays)
            .put("notificationSignalAvailable", notificationSignalAvailable())
    }

    private fun usageAnalyticsAutomation(command: DikcizAutomationCommand): JSONObject {
        requireScriptUsageGrant(command)
        val includeHidden = command.request.optBoolean(
            DikcizAutomationControlPlane.KEY_INCLUDE_HIDDEN,
        )
        if (includeHidden) requireHiddenAuthority(command)
        val configuration = frecencyConfiguration()
        val windowDays = if (command.request.has(
                DikcizAutomationControlPlane.KEY_WINDOW_DAYS,
            )
        ) {
            command.request.getInt(DikcizAutomationControlPlane.KEY_WINDOW_DAYS)
        } else {
            configuration.windowDays
        }
        val compareWindowDays = if (command.request.has(
                DikcizAutomationControlPlane.KEY_COMPARE_WINDOW_DAYS,
            )
        ) {
            command.request.getInt(
                DikcizAutomationControlPlane.KEY_COMPARE_WINDOW_DAYS,
            )
        } else {
            windowDays
        }
        val unusedSinceDays = if (command.request.has(
                DikcizAutomationControlPlane.KEY_UNUSED_SINCE_DAYS,
            )
        ) {
            command.request.getInt(
                DikcizAutomationControlPlane.KEY_UNUSED_SINCE_DAYS,
            )
        } else {
            null
        }
        val offset = command.request.optInt(DikcizAutomationControlPlane.KEY_OFFSET, 0)
        val limit = command.request.optInt(
            DikcizAutomationControlPlane.KEY_LIMIT, MAXIMUM_APP_CATALOGUE_ENTRIES,
        )
        val detailed = DikcizAppUsage.detailed(
            applicationContext, windowDays,
            includePrevious = true, previousWindowDays = compareWindowDays,
            // Unused lookback: max(window, unusedSinceDays).
            lookbackDays = DikcizUsageAnalytics.lookbackDays(
                windowDays, unusedSinceDays,
            ),
        )
        val now = System.currentTimeMillis()
        val actor = command.actor
        val owner = actor?.effective?.isOwner == true
        data class Row(
            val application: DikcizLaunchableApp,
            val current: DikcizAppSignals?,
            val previous: DikcizAppSignals?,
        )
        // One row per package: components share one aggregate, so
        // per-component rows double-counted totals.
        val visibleRows = DikcizUsageAnalytics.dedupeByPackage(
            launchableApps().filter { application ->
                includeHidden ||
                    application.component.packageName !in configuration.hiddenPackages
            },
        ) { it.component.packageName }
            .map { application ->
                Row(
                    application,
                    detailed.current[application.component.packageName],
                    detailed.previous[application.component.packageName],
                )
            }
        // Totals cover caller-visible packages BEFORE the
        // unusedSince filter (documented in the tool description):
        // a hidden app's usage must not leak through an aggregate,
        // and a filtered page must not shrink the universe totals.
        val totals = DikcizUsageAnalytics.totals(
            visibleRows,
            launches = { it.current?.launches ?: 0 },
            foregroundMilliseconds = {
                it.current?.foregroundMilliseconds ?: 0L
            },
        )
        val rows = visibleRows
            .filter { row ->
                if (unusedSinceDays == null) {
                    true
                } else {
                    DikcizUsageAnalytics.isUnused(
                        detailed.lastUsedByPackage[
                            row.application.component.packageName
                        ] ?: row.current?.lastUsedMilliseconds ?: 0L,
                        unusedSinceDays,
                        now,
                    )
                }
            }
            .sortedWith(
                compareByDescending<Row> { it.current?.foregroundMilliseconds ?: 0L }
                    .thenByDescending { it.current?.launches ?: 0 }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.application.label }
                    .thenBy { it.application.component.flattenToString() },
            )
        val page = rows.drop(offset).take(limit)
        val entries = JSONArray()
        page.forEach { row ->
            val current = row.current
            val previous = row.previous
            val lastUsed = maxOf(
                current?.lastUsedMilliseconds ?: 0L,
                detailed.lastUsedByPackage[
                    row.application.component.packageName
                ] ?: 0L,
            )
            // Non-owner privacy: day-coarsened last-used AND
            // first-install; exact timestamps are owner-only.
            val reportedLastUsed = when {
                lastUsed <= 0L -> JSONObject.NULL
                owner -> lastUsed
                else -> DikcizUsageAnalytics.coarsenToDay(lastUsed)
            }
            val firstInstallRaw = runCatching {
                packageManager.getPackageInfo(
                    row.application.component.packageName, NO_PACKAGE_FLAGS,
                ).firstInstallTime
            }.getOrNull()
            val firstInstall = when {
                firstInstallRaw == null -> null
                owner -> firstInstallRaw
                else -> DikcizUsageAnalytics.coarsenToDay(firstInstallRaw)
            }
            entries.put(JSONObject()
                .put(KEY_PACKAGE_NAME, row.application.component.packageName)
                .put(KEY_LABEL, row.application.label.take(MAXIMUM_APP_LABEL_CHARACTERS))
                .put(KEY_COMPONENT, row.application.component.flattenToString())
                .put("launches", current?.launches ?: 0)
                .put(
                    "foregroundMinutes",
                    (current?.foregroundMilliseconds ?: 0L) / 60_000.0,
                )
                .put("lastUsedAt", reportedLastUsed)
                .put("activeDays", current?.activeDays ?: 0)
                .put("firstInstallTime", firstInstall ?: JSONObject.NULL)
                .put("hidden",
                    row.application.component.packageName in
                        configuration.hiddenPackages)
                .put("trend", JSONObject()
                    .put(
                        "launchesDelta",
                        (current?.launches ?: 0) - (previous?.launches ?: 0),
                    )
                    .put(
                        "foregroundDeltaMinutes",
                        ((current?.foregroundMilliseconds ?: 0L) -
                            (previous?.foregroundMilliseconds ?: 0L)) / 60_000.0,
                    )))
        }
        return JSONObject()
            .put(KEY_APPS, entries)
            .put(KEY_ENTRY_COUNT, rows.size)
            .put(DikcizAutomationControlPlane.KEY_OFFSET, offset)
            .put(DikcizAutomationControlPlane.KEY_LIMIT, limit)
            .put("hasMore", offset + page.size < rows.size)
            .put(
                "nextOffset",
                if (offset + page.size < rows.size) offset + page.size
                else JSONObject.NULL,
            )
            .put("usageAvailable", detailed.available)
            .put("usageReason", detailed.reason ?: JSONObject.NULL)
            .put("usageTruncated", detailed.truncated)
            .put("windowDays", windowDays)
            .put("compareWindowDays", compareWindowDays)
            .put("totals", JSONObject()
                .put("launches", totals.launches)
                .put(
                    "foregroundMinutes",
                    totals.foregroundMilliseconds / 60_000.0,
                )
                .put("appCount", totals.appCount))
    }

    // ---- T4 gestures / search providers / profiles / context modes / DND ----

    private fun t4ActorLabel(command: DikcizAutomationCommand): String =
        command.actor?.effective?.label ?: "ownerUi:home"

    // ---- settings + diagnostics tranche handlers -------------------
    // Definitions/parsers: DikcizSettingsCommands /
    // DikcizDiagnosticsCommands. Authorization already ran in the
    // actor pipeline (phone-only predicate, owner-only sensitive
    // rows, appearance scope guard); handlers re-check the
    // load-bearing rows because direct in-process execute paths
    // bypass dispatch.

    private fun settingsDiagnosticsAutomation(
        command: DikcizAutomationCommand,
    ): JSONObject = when (command.type) {
        DikcizSettingsCommands.TYPE_LOGGING_GET -> {
            val configuration = t4Configuration()
            JSONObject()
                .put(
                    "logging",
                    DikcizSettingsCommands.loggingToJson(configuration.logging),
                )
                .put("configRevision", t4Revision(configuration))
        }
        DikcizSettingsCommands.TYPE_LOGGING_SET -> {
            val fields = command.request.optJSONObject("fields")
                ?: throw automationFailure("fields is required")
            val (_, updated) = t4Mutate(command, "loggingSet") { configuration ->
                configuration.copy(
                    logging = DikcizSettingsCommands.mergeLogging(
                        configuration.logging, fields,
                    ),
                )
            }
            dikcizLogger.configure(updated.logging)
            JSONObject()
                .put(
                    "logging",
                    DikcizSettingsCommands.loggingToJson(updated.logging),
                )
                .put("configRevision", t4Revision(updated))
        }
        DikcizSettingsCommands.TYPE_LIMITS_GET -> {
            val configuration = t4Configuration()
            JSONObject()
                .put(
                    "limits",
                    DikcizSettingsCommands.limitsToJson(configuration.limits),
                )
                .put("configRevision", t4Revision(configuration))
        }
        DikcizSettingsCommands.TYPE_LIMITS_SET -> {
            requireSettingsOwner(command, "limitsSet")
            val fields = command.request.optJSONObject("fields")
                ?: throw automationFailure("fields is required")
            val (_, updated) = t4Mutate(command, "limitsSet") { configuration ->
                configuration.copy(
                    limits = DikcizSettingsCommands.mergeLimits(
                        configuration.limits, fields,
                    ),
                )
            }
            JSONObject()
                .put(
                    "limits",
                    DikcizSettingsCommands.limitsToJson(updated.limits),
                )
                .put("configRevision", t4Revision(updated))
        }
        DikcizSettingsCommands.TYPE_APPEARANCE_GET ->
            appearanceGetAutomation(command)
        DikcizSettingsCommands.TYPE_APPEARANCE_SET ->
            appearanceSetAutomation(command)
        DikcizSettingsCommands.TYPE_SCRIPT_MANAGE ->
            scriptManageAutomation(command)
        DikcizSettingsCommands.TYPE_SCRIPT_AUTHORITY ->
            scriptAuthorityAutomation(command)
        DikcizSettingsCommands.TYPE_PORTS_GET -> controlPortsDocument()
        DikcizSettingsCommands.TYPE_PORTS_SET -> {
            requireSettingsOwner(command, "controlPortsSet")
            val websocketPort = command.request.optInt("websocketPort", 0)
            val mcpPort = command.request.optInt("mcpPort", 0)
            try {
                controlPorts.setPortsOnly(websocketPort, mcpPort)
            } catch (exception: DikcizControlPortsException) {
                throw automationFailure(exception.message.orEmpty())
            }
            // Restart is delayed (CONTROL_PORTS_RESTART_DELAY) so
            // this response reaches the caller before its connection
            // closes; the caller must reconnect on the new ports.
            scheduleControlConfigurationRefresh()
            controlPortsDocument()
                .put("restartScheduled", true)
                .put(
                    "warning",
                    "listeners restarting; reconnect on the new ports",
                )
        }
        DikcizSettingsCommands.TYPE_TSNET_SET -> tsnetSetAutomation(command)
        DikcizDiagnosticsCommands.TYPE_LOGS_TAIL -> {
            val tail = DikcizDiagnosticsCommands.logTail(
                homeConfigStore.logDirectory,
                DikcizDiagnosticsCommands.parseLogTailRequest(command.request),
            )
            homeConfiguration?.logging?.let { logging ->
                tail.put(
                    "logging",
                    DikcizSettingsCommands.loggingToJson(logging),
                )
            }
            tail
        }
        DikcizDiagnosticsCommands.TYPE_CRASH_LOGS ->
            DikcizDiagnosticsCommands.crashLogs(
                homeConfigStore.logDirectory,
                java.io.File(filesDir, "logs"),
                command.request.optString("name").takeIf { it.isNotBlank() },
                command.request.optInt("maxBytes", 32_768),
            )
        DikcizDiagnosticsCommands.TYPE_TSNET_STATUS ->
            tsnetStatusDocument(includeLogs = true)
        DikcizDiagnosticsCommands.TYPE_LISTENER_STATUS ->
            listenerStatusDocument()
        DikcizDiagnosticsCommands.TYPE_BUNDLE ->
            diagnosticsBundleAutomation(command)
        else -> throw automationFailure("unknown settings command")
    }

    private fun requireSettingsOwner(
        command: DikcizAutomationCommand,
        what: String,
    ) {
        if (command.actor?.effective?.isOwner != true) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "$what is owner-only",
            )
        }
    }

    private fun controlPortsDocument(): JSONObject {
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

    private fun appearanceGetAutomation(
        command: DikcizAutomationCommand,
    ): JSONObject {
        val configuration = t4Configuration()
        return when (val scope = command.request.optString("scope")) {
            "widgetDefault" -> JSONObject()
                .put("scope", scope)
                .put(
                    "document",
                    with(DikcizStyleCodec) {
                        configuration.styleDefaults.widget.toJson()
                    },
                )
                .put(
                    "selectedThemeId",
                    configuration.selectedThemeID ?: JSONObject.NULL,
                )
                .put("configRevision", t4Revision(configuration))
            "background" -> JSONObject()
                .put("scope", scope)
                .put(
                    "document",
                    configuration.launcherBackground?.let { background ->
                        with(DikcizLauncherBackgroundCodec) {
                            background.toJson()
                        }
                    } ?: JSONObject.NULL,
                )
                .put(
                    "selectedThemeId",
                    configuration.selectedThemeID ?: JSONObject.NULL,
                )
                .put("configRevision", t4Revision(configuration))
            "themeFile" -> {
                val themeId = command.request.optString("themeId")
                if (themeId.isBlank()) {
                    throw automationFailure("themeId is required")
                }
                val theme = dikcizThemeStore.loadCatalog().themes
                    .firstOrNull { it.id == themeId }
                    ?: throw automationFailure("theme not found")
                JSONObject()
                    .put("scope", scope)
                    .put("themeId", theme.id)
                    .put(
                        "document",
                        JSONObject()
                            .put("version", 1)
                            .put("title", theme.title)
                            .put(
                                "background",
                                with(DikcizLauncherBackgroundCodec) {
                                    theme.launcherBackground.toJson()
                                },
                            )
                            .put(
                                "widgetStyle",
                                with(DikcizStyleCodec) {
                                    theme.widgetStyle.toJson()
                                },
                            ),
                    )
                    .put("configRevision", t4Revision(configuration))
            }
            else -> throw automationFailure("scope is invalid")
        }
    }

    private fun appearanceSetAutomation(
        command: DikcizAutomationCommand,
    ): JSONObject {
        val scope = command.request.optString("scope")
        if (scope == "themeFile") {
            // No undo pre-image exists for theme files; the write is
            // omitted rather than shipped unjournalled.
            throw automationFailure(
                "themeFile write is not available: no undo pre-image",
            )
        }
        val clear = command.request.optBoolean("clear")
        val document = command.request.optJSONObject("document")
        if (!clear && document == null) {
            throw automationFailure("document or clear=true is required")
        }
        val (_, updated) = t4Mutate(command, "appearanceSet:$scope") {
            configuration ->
            when (scope) {
                "widgetDefault" -> configuration.copy(
                    styleDefaults = DikcizStyleDefaults(
                        widget = if (clear) {
                            DikcizStyle()
                        } else {
                            try {
                                DikcizStyleCodec.parseOptionalStyle(
                                    JSONObject().put("style", document),
                                    "appearance",
                                ) ?: DikcizStyle()
                            } catch (exception: HomeConfigException) {
                                throw automationFailure(
                                    exception.message.orEmpty(),
                                )
                            }
                        },
                    ),
                )
                "background" -> configuration.copy(
                    launcherBackground = if (clear) {
                        null
                    } else {
                        try {
                            DikcizLauncherBackgroundCodec.parseRequired(
                                JSONObject().put("background", document),
                                "appearance",
                            )
                        } catch (exception: HomeConfigException) {
                            throw automationFailure(
                                exception.message.orEmpty(),
                            )
                        }
                    },
                )
                else -> throw automationFailure("scope is invalid")
            }
        }
        return JSONObject()
            .put("scope", scope)
            .put("configRevision", t4Revision(updated))
    }

    private fun scriptManageAutomation(
        command: DikcizAutomationCommand,
    ): JSONObject {
        val action = command.request.optString("action")
        val id = command.request.optString("id")
        if (id.isBlank()) throw automationFailure("id is required")
        val record = command.request.optJSONObject("record")
        val source = if (command.request.has("source")) {
            command.request.optString("source")
        } else {
            null
        }
        fun validateSource(language: DikcizScriptLanguage, text: String) {
            val error = when (language) {
                DikcizScriptLanguage.Lua ->
                    DikcizLuaRuntime().validateSyntax(id, text)
                DikcizScriptLanguage.JavaScript ->
                    DikcizJavaScriptRuntime.validateSyntax(id, text)
            }
            if (error != null) {
                throw automationFailure("script source is invalid: $error")
            }
        }
        val (_, updated) = t4Mutate(command, "scriptManage:$action") {
            configuration ->
            val existing = configuration.scripts.firstOrNull { it.id == id }
            when (action) {
                "create" -> {
                    if (existing != null) {
                        throw automationFailure("script already exists")
                    }
                    val language = scriptLanguage(record)
                    val text = source.orEmpty()
                    validateSource(language, text)
                    configuration.copy(
                        scripts = configuration.scripts + DikcizLuaScript(
                            id = id,
                            title = record?.optString("title")
                                ?.takeIf { it.isNotBlank() } ?: id,
                            enabled = record?.optBoolean("enabled") ?: false,
                            source = text,
                            apiVersion = record?.optInt(
                                "apiVersion",
                                DikcizLuaScriptApi.CURRENT_VERSION,
                            ) ?: DikcizLuaScriptApi.CURRENT_VERSION,
                            language = language,
                        ),
                    )
                }
                "update" -> {
                    val current = existing
                        ?: throw automationFailure("script not found")
                    if (record != null) {
                        DikcizSettingsCommands.requireOnlyKeys(
                            record,
                            setOf("title", "enabled", "language", "apiVersion"),
                            "script record",
                        )
                    }
                    val language = if (record?.has("language") == true) {
                        scriptLanguage(record)
                    } else {
                        current.language
                    }
                    val text = source ?: current.source
                    if (source != null || language != current.language) {
                        validateSource(language, text)
                    }
                    configuration.copy(
                        scripts = configuration.scripts.map { script ->
                            if (script.id != id) {
                                script
                            } else {
                                script.copy(
                                    title = record?.optString("title")
                                        ?.takeIf { it.isNotBlank() }
                                        ?: script.title,
                                    enabled = if (
                                        record?.has("enabled") == true
                                    ) {
                                        record.optBoolean("enabled")
                                    } else {
                                        script.enabled
                                    },
                                    source = text,
                                    apiVersion = record?.optInt(
                                        "apiVersion", script.apiVersion,
                                    ) ?: script.apiVersion,
                                    language = language,
                                )
                            }
                        },
                    )
                }
                "delete" -> {
                    if (existing == null) {
                        throw automationFailure("script not found")
                    }
                    if (configuration.automation.scripts.any {
                            it.scriptID == id
                        }
                    ) {
                        throw automationFailure(
                            "script has automation subscriptions; " +
                                "delete them with frecency_script_authority first",
                        )
                    }
                    configuration.copy(
                        scripts = configuration.scripts.filter { it.id != id },
                    )
                }
                "enable" -> {
                    if (existing == null) {
                        throw automationFailure("script not found")
                    }
                    if (!command.request.has("enabled")) {
                        throw automationFailure("enabled is required")
                    }
                    configuration.copy(
                        scripts = configuration.scripts.map { script ->
                            if (script.id == id) {
                                script.copy(
                                    enabled = command.request
                                        .optBoolean("enabled"),
                                )
                            } else {
                                script
                            }
                        },
                    )
                }
                "setSource" -> {
                    val current = existing
                        ?: throw automationFailure("script not found")
                    val text = source
                        ?: throw automationFailure("source is required")
                    validateSource(current.language, text)
                    configuration.copy(
                        scripts = configuration.scripts.map { script ->
                            if (script.id == id) {
                                script.copy(source = text)
                            } else {
                                script
                            }
                        },
                    )
                }
                else -> throw automationFailure("action is invalid")
            }
        }
        val script = updated.scripts.firstOrNull { it.id == id }
        return JSONObject()
            .put("action", action)
            .put("id", id)
            .put("exists", script != null)
            .put("enabled", script?.enabled ?: JSONObject.NULL)
            .put("configRevision", t4Revision(updated))
    }

    private fun scriptLanguage(record: JSONObject?): DikcizScriptLanguage {
        val value = record?.optString("language").orEmpty()
        if (value.isBlank()) return DikcizScriptLanguage.Lua
        return DikcizScriptLanguage.entries.firstOrNull {
            it.persistedValue == value
        } ?: throw automationFailure("script language is invalid")
    }

    private fun scriptAuthorityAutomation(
        command: DikcizAutomationCommand,
    ): JSONObject {
        requireSettingsOwner(command, "scriptAuthorityManage")
        val action = command.request.optString("action")
        val id = command.request.optString("id")
        if (id.isBlank()) throw automationFailure("id is required")
        val (_, updated) = t4Mutate(command, "scriptAuthority:$action") {
            configuration ->
            val automation = configuration.automation
            val next = when (action) {
                "policyUpsert" -> {
                    val policy = DikcizSettingsCommands.parsePolicy(
                        command.request.optJSONObject("policy")
                            ?: throw automationFailure("policy is required"),
                    )
                    if (policy.id != id) {
                        throw automationFailure("policy.id must match id")
                    }
                    automation.copy(
                        policies = automation.policies
                            .filter { it.id != id } + policy,
                    )
                }
                "policyDelete" -> {
                    if (automation.scripts.any { it.policyID == id }) {
                        throw automationFailure(
                            "policy is referenced by subscriptions",
                        )
                    }
                    automation.copy(
                        policies = automation.policies.filter { it.id != id },
                    )
                }
                "subscriptionUpsert" -> {
                    val subscription = DikcizSettingsCommands
                        .parseSubscription(
                            command.request.optJSONObject("subscription")
                                ?: throw automationFailure(
                                    "subscription is required",
                                ),
                        )
                    if (subscription.scriptID != id) {
                        throw automationFailure(
                            "subscription.scriptId must match id",
                        )
                    }
                    automation.copy(
                        scripts = automation.scripts
                            .filter { it.scriptID != id } + subscription,
                    )
                }
                "subscriptionDelete" -> automation.copy(
                    scripts = automation.scripts.filter { it.scriptID != id },
                )
                else -> throw automationFailure("action is invalid")
            }
            configuration.copy(automation = next)
        }
        return JSONObject()
            .put("action", action)
            .put("id", id)
            .put("configRevision", t4Revision(updated))
    }

    private fun tsnetSetAutomation(
        command: DikcizAutomationCommand,
    ): JSONObject {
        requireSettingsOwner(command, "tsnetSet")
        val current = DikcizTsnetNode.config(this)
        val enabled = if (command.request.has("enabled")) {
            command.request.optBoolean("enabled")
        } else {
            current.enabled
        }
        val hostname = command.request.optString("hostname")
            .takeIf { it.isNotBlank() } ?: current.hostname
        val tags = command.request.optString("tags")
            .takeIf { it.isNotBlank() } ?: current.tags
        if (!DikcizTsnetNode.isValidHostname(hostname)) {
            throw automationFailure("hostname is invalid")
        }
        if (!DikcizTsnetNode.isValidTags(tags)) {
            throw automationFailure("tags are invalid")
        }
        val enrolled = DikcizTsnetNode.isEnrolled(this)
        if (enabled && !enrolled &&
            command.actor?.kind != DikcizActorKind.OwnerUi
        ) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "enabling an unenrolled tsnet node is phone-only",
            )
        }
        DikcizTsnetNode.saveConfig(
            this,
            DikcizTsnetNode.Config(
                enabled = enabled, hostname = hostname, tags = tags,
            ),
        )
        val identityChanged = hostname != current.hostname ||
            tags != current.tags
        if (!enabled) {
            DikcizTsnetNode.stopAsync()
        } else if (identityChanged) {
            // Hostname/tags are node identity: restart the node so
            // the new values take effect instead of silently
            // keeping the old registration.
            DikcizTsnetNode.stopAsync()
            startTsnetNode()
        } else {
            startTsnetNode()
        }
        return tsnetStatusDocument(includeLogs = false)
            .put("restartScheduled", enabled && identityChanged)
    }

    private fun startTsnetNode() {
        val ports = controlPorts.status()
        val auth = remoteAccessAuth.status()
        DikcizTsnetNode.startAsync(
            this,
            ports.mcpPort,
            ports.websocketPort,
            authKey = "",
            remoteAuthValid = auth.enabled && auth.valid,
            allowEnrollmentAttempt = false,
        ) { }
    }

    internal fun tsnetStatusDocument(includeLogs: Boolean): JSONObject {
        val config = DikcizTsnetNode.config(this)
        val goStatus = runCatching {
            JSONObject(DikcizTsnetNode.statusJson(this))
        }.getOrNull()
        val (lastStartError, lastStartErrorAt) =
            DikcizTsnetNode.lastStartError()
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

    private fun diagnosticsBundleAutomation(
        command: DikcizAutomationCommand,
    ): JSONObject {
        val actor = command.actor
        // Null actor denies every component (fail closed); the
        // in-settings page passes an explicit owner-UI actor.
        fun allowed(type: String): Boolean =
            actor != null && DikcizActorPipeline.allowsCommand(
                actor, type, JSONObject(),
            )
        val bundle = JSONObject()
            .put("generatedAt", System.currentTimeMillis())
            .put("safeMode", DikcizRuntimeState.safeMode ?: isSafeMode)
            .put(
                "application",
                DikcizDeviceInspection.application(
                    this, automationInstanceID,
                ),
            )
            .put("truncated", false)
        val omitted = JSONArray()
        fun component(
            name: String,
            type: String,
            include: Boolean,
            build: () -> JSONObject,
        ) {
            if (!include) {
                omitted.put(
                    JSONObject().put("component", name)
                        .put("reason", "not requested"),
                )
                return
            }
            if (!allowed(type)) {
                omitted.put(
                    JSONObject().put("component", name)
                        .put("reason", "denied for caller"),
                )
                return
            }
            bundle.put(name, build())
        }
        component(
            "listener",
            DikcizDiagnosticsCommands.TYPE_LISTENER_STATUS,
            include = true,
        ) { listenerStatusDocument() }
        component(
            "tsnet",
            DikcizDiagnosticsCommands.TYPE_TSNET_STATUS,
            include = true,
        ) {
            tsnetStatusDocument(
                includeLogs = command.request
                    .optBoolean("includeTsnetLogs", false),
            )
        }
        component(
            "logs",
            DikcizDiagnosticsCommands.TYPE_LOGS_TAIL,
            include = command.request.optBoolean("includeLogs", true),
        ) {
            DikcizDiagnosticsCommands.logTail(
                homeConfigStore.logDirectory,
                DikcizDiagnosticsCommands.LogTailRequest(
                    maxLines = 100, maxBytes = 65_536,
                ),
            )
        }
        component(
            "crash",
            DikcizDiagnosticsCommands.TYPE_CRASH_LOGS,
            include = command.request.optBoolean("includeCrash", true),
        ) {
            val list = DikcizDiagnosticsCommands.crashLogs(
                homeConfigStore.logDirectory,
                java.io.File(filesDir, "logs"),
                name = null,
                maxBytes = 16_384,
            )
            val newest = list.optJSONArray("crashes")
                ?.optJSONObject(0)?.optString("name")
            if (newest.isNullOrBlank()) {
                list
            } else {
                DikcizDiagnosticsCommands.crashLogs(
                    homeConfigStore.logDirectory,
                    java.io.File(filesDir, "logs"),
                    name = newest,
                    maxBytes = 16_384,
                )
            }
        }
        component(
            "accessibilityDemand",
            DikcizDiagnosticsCommands.TYPE_LISTENER_STATUS,
            include = true,
        ) { DikcizAccessibilityDemandCoordinator.diagnostics() }
        component(
            "iconCache",
            DikcizDiagnosticsCommands.TYPE_LISTENER_STATUS,
            include = true,
        ) { appIconCache.stats() }
        component(
            "scriptLogs",
            DikcizAutomationControlPlane.TYPE_SCRIPT_LOGS,
            include = command.request.optBoolean("includeScriptLogs", true),
        ) { automationScriptLogs() }
        bundle.put("omitted", omitted)
        return DikcizDiagnosticsCommands.enforceBundleCap(bundle)
    }

    /** In-process bundle for the settings diagnostics page. */
    internal fun diagnosticsBundleForUi(): JSONObject =
        diagnosticsBundleAutomation(
            DikcizAutomationCommand(
                type = DikcizDiagnosticsCommands.TYPE_BUNDLE,
                request = JSONObject()
                    .put("includeLogs", true)
                    .put("includeCrash", true)
                    .put("includeTsnetLogs", true)
                    .put("includeScriptLogs", true),
                actor = DikcizActor.ownerUi("diagnostics-ui"),
            ),
        )

    private fun t4Configuration(): HomeConfiguration =
        homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)

    /**
     * One journaled config revision for a T4 mutation, with optional
     * expectedConfigRevision CAS (layoutApply pattern). Transform
     * runs under the configuration lock against the stored config;
     * the whole result is validated before save. Returns
     * before to after; render/sync happen before returning.
     */
    private fun t4Mutate(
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
                )
            }
            homeConfigStore.validateConfigurationDocument(
                homeConfigStore.configurationDocument(updated),
            )
            try {
                homeConfigStore.save(
                    updated,
                    DikcizUndoContext.fromActor(
                        command.actor ?: DikcizActor.ownerUi("home"),
                        command.type,
                        summary = summary,
                        expectedRevision = expectedRevision,
                    ),
                    knownBefore = current,
                )
            } catch (exception: DikcizUndoException) {
                if (exception.code == "revision_conflict") {
                    throw DikcizAutomationRequestException(
                        "config_revision_conflict",
                        exception.message.orEmpty(),
                    )
                }
                throw exception
            }
            cleanupRemovedProviderWidgets(current, updated)
            homeConfiguration = updated
            DikcizRuntimeState.publishSelection(
                updated.selectedPageID, updated.homePageID,
            )
            DikcizRuntimeState.publishProfile(
                DikcizProfiles.activeProfile(updated).id,
            )
            syncAutomationService(updated)
            renderConfiguration()
            refreshLoadedConfigurationFingerprints(updated)
            current to updated
        }
    }

    private fun t4Revision(configuration: HomeConfiguration): String =
        DikcizCanonicalJson.structuralRevision(
            homeConfigStore.configurationDocument(configuration),
        )

    private fun gesturesGetAutomation(): JSONObject {
        val configuration = t4Configuration()
        val effective = DikcizProfiles.effectiveGestures(configuration)
        return with(DikcizGesturesCodec) { effective.toResultJson() }
            .put(
                "base",
                with(DikcizGesturesCodec) {
                    configuration.gestures.toResultJson()
                },
            )
            .put(
                "overrideSource",
                if (DikcizProfiles.activeProfile(configuration)
                        .gestureMappings != null
                ) {
                    "profile"
                } else {
                    "base"
                },
            )
            .put("configRevision", t4Revision(configuration))
    }

    /**
     * toggleDnd authoring gate (B1): introducing/changing a
     * toggleDnd mapping in any source (base/profile) needs
     * DND authoring authority; preserving an identical mapping
     * does not. Authorized saves pin the mapping (see
     * DikcizToggleDndPins); unauthorized saves never pin.
     */
    private fun requireToggleDndAuthoring(
        command: DikcizAutomationCommand,
        before: Map<DikcizGesture, DikcizGestureMapping>?,
        after: Map<DikcizGesture, DikcizGestureMapping>?,
    ) {
        if (DikcizToggleDndPins.introducesToggleDnd(before, after)) {
            DikcizActorPipeline.requireAuthorDnd(command.actor, command.type)
        }
    }

    private fun syncToggleDndPinsIfAuthorized(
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

    private fun gesturesUpdateAutomation(
        command: DikcizAutomationCommand,
    ): JSONObject {
        val patch = command.request.getJSONObject(
            DikcizAutomationControlPlane.KEY_PATCH,
        )
        val (_, updated) = t4Mutate(command, "gesturesUpdate") { configuration ->
            val gestures = DikcizGesturesCodec.applyPatch(
                configuration.gestures, patch,
                DikcizAutomationControlPlane.KEY_PATCH,
            )
            requireToggleDndAuthoring(
                command, configuration.gestures.mappings, gestures.mappings,
            )
            configuration.copy(gestures = gestures)
        }
        syncToggleDndPinsIfAuthorized(
            command, "base", updated.gestures.mappings,
        )
        return gesturesGetAutomation()
            .put("state", "applied")
            .put(
                KEY_DOWNGRADE_WARNING,
                "launcher.gestures is preserved but ignored by builds " +
                    "before 0.44.0, which keep the fixed swipe-up drawer.",
            )
            .put("configRevision", t4Revision(updated))
    }

    private fun searchProvidersGetAutomation(
        command: DikcizAutomationCommand,
    ): JSONObject {
        val configuration = t4Configuration()
        return DikcizSearchProvidersCodec.resultJson(
            applicationContext,
            configuration.searchProviders,
            DikcizSearchProviderStore.read(applicationContext),
            includePrivateDetails =
                DikcizActorPipeline.maySeeSearchPrivateState(command.actor),
        ).put("configRevision", t4Revision(configuration))
    }

    private fun searchProvidersUpdateAutomation(
        command: DikcizAutomationCommand,
    ): JSONObject {
        val patch = command.request.getJSONObject(
            DikcizAutomationControlPlane.KEY_PATCH,
        )
        // Private state (custom actions/file roots/web template)
        // needs search execute authority on top of update (B1);
        // edit.v5 edits provider enable/order only.
        if (patch.has("customActions") || patch.has("fileRoots") ||
            patch.has("webSearchUrlTemplate")
        ) {
            DikcizActorPipeline.requireWriteSearchPrivateState(command.actor)
        }
        var privateState: DikcizSearchProviderPrivateState? = null
        val (_, updated) = t4Mutate(
            command, "searchProvidersUpdate",
        ) { configuration ->
            val result = DikcizSearchProvidersCodec.applyPatch(
                configuration.searchProviders,
                DikcizSearchProviderStore.read(applicationContext),
                patch,
                DikcizAutomationControlPlane.KEY_PATCH,
            )
            privateState = result.privateState
            configuration.copy(searchProviders = result.configuration)
        }
        // Private state is written only after the config revision
        // committed; a failed private write is reported, not hidden.
        val privateWritten = privateState?.let {
            DikcizSearchProviderStore.write(applicationContext, it)
        }
        return searchProvidersGetAutomation(command)
            .put("state", "applied")
            .put(
                "privateStateWritten",
                privateWritten ?: JSONObject.NULL,
            )
            .put(
                KEY_DOWNGRADE_WARNING,
                if (updated.searchProviders.providers.any {
                        it.kind == DikcizSearchProviderKind.Muse
                    }
                ) {
                    "launcher.searchProviders with the muse provider " +
                        "kind is rejected by builds before 0.46.0 " +
                        "(unknown provider kind); remove the muse " +
                        "provider before downgrading."
                } else {
                    "launcher.searchProviders is preserved but " +
                        "ignored by builds before 0.44.0."
                },
            )
            .put("configRevision", t4Revision(updated))
    }

    private fun searchAppCandidates(
        configuration: HomeConfiguration,
    ): List<DikcizSearchProviders.AppCandidate> {
        val hidden = configuration.frecency.hiddenPackages
        val (scores, pins) = frecencyScoresByPackage()
        return launchableApps()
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
    }

    private fun searchProvidersQueryAutomation(
        command: DikcizAutomationCommand,
    ): JSONObject {
        val configuration = t4Configuration()
        val query = command.request.getString(
            DikcizAutomationControlPlane.KEY_QUERY,
        )
        val limit = command.request.optInt(
            DikcizAutomationControlPlane.KEY_LIMIT, 30,
        )
        val outcome = DikcizSearchProviders.query(
            applicationContext,
            configuration.searchProviders,
            DikcizSearchProviderStore.read(applicationContext),
            query,
            searchAppCandidates(configuration),
            limit,
            includeKinds =
                DikcizActorPipeline.searchProviderKinds(command.actor),
        )
        return JSONObject()
            .put("query", query)
            .put(
                "results",
                JSONArray(outcome.results.map(DikcizSearchResult::toJson)),
            )
            .put("providers", outcome.providerStatus)
    }

    private fun searchProviderExecuteAutomation(
        command: DikcizAutomationCommand,
    ): JSONObject {
        val configuration = t4Configuration()
        val providerId = command.request.getString(
            DikcizAutomationControlPlane.KEY_PROVIDER_ID,
        )
        val actionId = command.request.getString(
            DikcizAutomationControlPlane.KEY_ACTION_ID,
        )
        val provider = configuration.searchProviders.provider(providerId)
            ?: throw launcherFailure(
                "provider_not_found", "Search provider does not exist",
            )
        // Kind authority re-checked at execute time (N1): a caller
        // without contacts/files authority cannot execute those
        // kinds even with a guessed action id.
        val kinds = DikcizActorPipeline.searchProviderKinds(command.actor)
        if (kinds != null && provider.kind !in kinds) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "search provider kind ${provider.kind.persistedValue} " +
                    "requires its data grant",
            )
        }
        val hidden = configuration.frecency.hiddenPackages
        return DikcizSearchProviders.execute(
            applicationContext,
            provider,
            DikcizSearchProviderStore.read(applicationContext),
            actionId,
            command.request.optString(
                DikcizAutomationControlPlane.KEY_QUERY,
            ).takeIf { it.isNotBlank() },
            actor = command.actor,
        ) { component ->
            // Hidden apps stay hidden on this surface too.
            component.packageName !in hidden &&
                launchExplicitComponent(component)
        }
    }

    private fun profilesListAutomation(): JSONObject =
        DikcizProfilesCodec.resultJson(t4Configuration())
            .put("configRevision", t4Revision(t4Configuration()))

    private fun profileSwitchAutomation(
        command: DikcizAutomationCommand,
    ): JSONObject {
        val profileId = command.request.getString(
            DikcizAutomationControlPlane.KEY_PROFILE_ID,
        )
        val dryRun = command.request.optBoolean(
            DikcizAutomationControlPlane.KEY_DRY_RUN, false,
        )
        if (dryRun) {
            val configuration = t4Configuration()
            val diff = DikcizProfiles.switchDiff(configuration, profileId)
                ?: throw launcherFailure(
                    "profile_not_found", "Layout profile does not exist",
                )
            return JSONObject()
                .put("state", "dry_run")
                .put("dryRun", true)
                .put("diff", diff)
                .put("configRevision", t4Revision(configuration))
        }
        var diff: JSONObject? = null
        val (before, updated) = t4Mutate(
            command, "profileSwitch $profileId",
        ) { configuration ->
            diff = DikcizProfiles.switchDiff(configuration, profileId)
            DikcizProfiles.applySwitch(configuration, profileId)
                ?: throw launcherFailure(
                    "profile_not_found", "Layout profile does not exist",
                )
        }
        if (DikcizProfiles.activeProfile(before).id != profileId) {
            DikcizChangeFeed.profileChanged(
                applicationContext, t4ActorLabel(command), profileId,
            )
        }
        return profilesListAutomation()
            .put("state", "applied")
            .put("dryRun", false)
            .put("diff", diff ?: JSONObject.NULL)
            .put("configRevision", t4Revision(updated))
    }

    private fun profilesUpdateAutomation(
        command: DikcizAutomationCommand,
    ): JSONObject {
        val patch = command.request.getJSONObject(
            DikcizAutomationControlPlane.KEY_PATCH,
        )
        val (before, updated) = t4Mutate(
            command, "profilesUpdate",
        ) { configuration ->
            val profiles = DikcizProfilesCodec.applyPatch(
                configuration, patch,
                DikcizAutomationControlPlane.KEY_PATCH,
            )
            val beforeById = configuration.profiles.profiles
                .associateBy { it.id }
            for (profile in profiles.profiles) {
                requireToggleDndAuthoring(
                    command,
                    beforeById[profile.id]?.gestureMappings,
                    profile.gestureMappings,
                )
            }
            var next = configuration.copy(profiles = profiles)
            if (patch.has("activeProfileId")) {
                // Policy check on the applied profile target, not
                // only on profilesUpdate as a whole.
                val appliedProfileId = profiles.activeProfileId
                    ?: DikcizProfiles.activeProfile(next).id
                if (appliedProfileId !=
                    DikcizProfiles.activeProfile(configuration).id
                ) {
                    DikcizPolicy.requireCommandTarget(
                        command.actor ?: DikcizActor.ownerUi("home"),
                        "profileSwitch",
                        JSONObject().put("profileId", appliedProfileId),
                        safeMode = isSafeMode,
                        executionId = "${command.executionId}" +
                            ":profileSwitch:$appliedProfileId",
                    )
                }
                next = DikcizProfiles.applySwitch(
                    next, profiles.activeProfileId
                        ?: DikcizProfiles.activeProfile(next).id,
                ) ?: next
            }
            // An upsert removing the selected/home page repairs
            // the selection into the active profile.
            DikcizProfiles.repairSelection(next)
        }
        for (profile in updated.profiles.profiles) {
            syncToggleDndPinsIfAuthorized(
                command, "profile:${profile.id}", profile.gestureMappings,
            )
        }
        val deletedProfileIds = before.profiles.profiles
            .map { it.id }.toSet() -
            updated.profiles.profiles.map { it.id }.toSet()
        if (deletedProfileIds.isNotEmpty()) {
            DikcizDndPinStore.revokePins(
                applicationContext,
                deletedProfileIds.flatMap { id ->
                    DikcizToggleDndPins.pinKeysFor("profile:$id")
                }.toSet(),
            )
        }
        val activeId = DikcizProfiles.activeProfile(updated).id
        if (DikcizProfiles.activeProfile(before).id != activeId) {
            DikcizChangeFeed.profileChanged(
                applicationContext, t4ActorLabel(command), activeId,
            )
        }
        return profilesListAutomation()
            .put("state", "applied")
            .put(
                KEY_DOWNGRADE_WARNING,
                "launcher.profiles is preserved but ignored by builds " +
                    "before 0.44.0, which page through every page.",
            )
            .put("configRevision", t4Revision(updated))
    }




    private fun dndGetAutomation(): JSONObject =
        DikcizDnd.document(applicationContext)

    private fun dndSetAutomation(
        command: DikcizAutomationCommand,
    ): JSONObject {
        val filter = checkNotNull(
            DikcizDndFilter.fromPersistedValue(
                command.request.getString(
                    DikcizAutomationControlPlane.KEY_FILTER,
                ),
            ),
        )
        return DikcizDnd.setFilter(applicationContext, filter)
    }

    private fun listenerKeepaliveDocument(): JSONObject {
        val status = controlPorts.status()
        return JSONObject()
            // The notification-Stop latch outranks the record: if
            // persisting the opt-out failed, the record still says
            // enabled while the service is stopped for this process.
            .put(
                KEY_KEEPALIVE_ENABLED,
                status.keepaliveEnabled && !DikcizControlPlaneService.stopOptOutLatched,
            )
            .put(KEY_KEEPALIVE_RUNNING, DikcizControlPlaneService.isRunning)
            .put(KEY_LISTENERS_RUNNING, controlPlanesStarted && controlPlanesHealthy())
    }

    private fun listenerKeepaliveSetAutomation(command: DikcizAutomationCommand): JSONObject {
        val enabled = command.request.getBoolean(DikcizAutomationControlPlane.KEY_ENABLED)
        try {
            controlPorts.setKeepaliveEnabled(enabled)
        } catch (exception: DikcizControlPortsException) {
            throw automationFailure(exception.message.orEmpty())
        }
        applyKeepalivePreference(enabled)
        dikcizLogger.info(
            EVENT_CONTROL_KEEPALIVE_CHANGED,
            mapOf(FIELD_KEEPALIVE_ENABLED to enabled),
        )
        return listenerKeepaliveDocument()
    }

    /** Applies a keepalive preference change to the running service now. */
    private fun applyKeepalivePreference(enabled: Boolean) {
        if (!enabled) {
            DikcizControlPlaneService.stop(this)
        } else {
            // Explicit re-enable is the one path that clears the
            // notification-Stop latch.
            DikcizControlPlaneService.clearStopOptOut()
            if (controlPlanesStarted) {
                DikcizControlPlaneService.ensureStarted(this, true)
            }
        }
    }

    private fun moveAutomationWidget(command: DikcizAutomationCommand): JSONObject {
        return relocateAutomationWidget(command, isResize = false)
    }

    private fun resizeAutomationWidget(command: DikcizAutomationCommand): JSONObject {
        return relocateAutomationWidget(command, isResize = true)
    }

    /**
     * Moves or resizes one item to an explicit rectangle. A rejected request writes nothing
     * and reports the same typed failure the native gesture would.
     */
    private fun relocateAutomationWidget(
        command: DikcizAutomationCommand,
        isResize: Boolean,
    ): JSONObject {
        val configuration = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
        val address = command.request.getString(DikcizAutomationControlPlane.KEY_WIDGET_ADDRESS)
        val target = configuration.scriptWidgetTarget(address) ?: throw automationFailure(MESSAGE_WIDGET_NOT_FOUND)
        val page = configuration.pages.first { candidate -> candidate.id == target.pageID }
        val widget = page.widgets.first { candidate -> candidate.id == target.widgetID }
        val requested = requestedAutomationCell(command)
            ?: throw automationFailure(MESSAGE_GRID_CELL_REQUIRED)
        val placement = DikcizGridLayoutEngine.moveCandidate(
            grid = configuration.nativeGrid,
            occupied = page.occupiedCells(),
            current = widget.cell,
            target = requested,
        )
        if (placement is DikcizGridPlacement.Rejected) {
            dikcizLogger.warn(
                if (isResize) EVENT_WIDGET_RESIZE_REJECTED else EVENT_WIDGET_MOVE_REJECTED,
                mapOf(
                    FIELD_PAGE_ID to page.id,
                    FIELD_REASON to placement.failure.persistedValue,
                    FIELD_WIDGET_ID to widget.id,
                ),
            )
            throw gridFailure(placement.failure)
        }
        val cell = (placement as DikcizGridPlacement.Placed).rectangle
        if (!updateConfiguration { current ->
            current.replacePage(page.id) { currentPage ->
                currentPage.replaceWidget(widget.id) { currentWidget -> currentWidget.withCell(cell) }
            }
        }) {
            throw automationFailure(MESSAGE_CONFIGURATION_SAVE_FAILED)
        }
        dikcizLogger.info(
            if (isResize) EVENT_WIDGET_RESIZED else EVENT_WIDGET_MOVED,
            mapOf(
                FIELD_COLUMN to cell.column,
                FIELD_COLUMN_SPAN to cell.columnSpan,
                FIELD_ROW to cell.row,
                FIELD_ROW_SPAN to cell.rowSpan,
                FIELD_WIDGET_ID to widget.id,
            ),
        )
        val savedPage = homeConfiguration?.pages?.first { candidate -> candidate.id == page.id }
            ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
        val savedWidget = savedPage.widgets.first { candidate -> candidate.id == widget.id }
        return DikcizWebWidgetContext.widgetDocument(
            savedPage, savedWidget, hiddenPackages = hiddenRedactionSet(),
        )
    }

    private fun requestedAutomationCell(command: DikcizAutomationCommand): DikcizGridRectangle? {
        val cell = command.request.optJSONObject(DikcizAutomationControlPlane.KEY_CELL) ?: return null
        return DikcizGridRectangle(
            column = cell.getInt(DikcizAutomationControlPlane.KEY_COLUMN),
            row = cell.getInt(DikcizAutomationControlPlane.KEY_ROW),
            columnSpan = cell.getInt(DikcizAutomationControlPlane.KEY_COLUMN_SPAN),
            rowSpan = cell.getInt(DikcizAutomationControlPlane.KEY_ROW_SPAN),
        )
    }

    private fun automationWidgetSpan(widgetType: String): DikcizGridSpan {
        return when (widgetType) {
            AUTOMATION_WIDGET_TYPE_HTML -> DikcizWidgetSpans.HTML
            DikcizAutomationControlPlane.WIDGET_TYPE_APP_GROUP -> DikcizWidgetSpans.APP_GROUP
            AUTOMATION_WIDGET_TYPE_SCRIPT_DASHBOARD -> DikcizWidgetSpans.SCRIPT_DASHBOARD
            else -> throw automationFailure(MESSAGE_UNSUPPORTED_WIDGET_TYPE)
        }
    }

    private fun buildAutomationWidget(
        widgetType: String,
        cell: DikcizGridRectangle,
        request: JSONObject,
        templatePackage: DikcizHtmlWidgetPackage? = null,
    ): HomeWidget {
        val title = if (request.has(DikcizAutomationControlPlane.KEY_TITLE)) {
            request.getString(DikcizAutomationControlPlane.KEY_TITLE)
        } else {
            templatePackage?.title ?: automationWidgetTitle(widgetType)
        }
        val widgetID = newWidgetID(title) ?: throw automationFailure(MESSAGE_WIDGET_ID_UNAVAILABLE)
        return when (widgetType) {
            AUTOMATION_WIDGET_TYPE_HTML -> HtmlHomeWidget(
                id = widgetID,
                title = title,
                html = templatePackage?.html
                    ?: getString(R.string.dikciz_html_widget_blank_document),
                css = templatePackage?.css ?: "",
                javascript = templatePackage?.javascript ?: "",
                heightMode = templatePackage?.defaultHeightMode ?: HtmlWidgetHeightMode.Fixed,
                enabled = true,
                cell = cell,
            )

            DikcizAutomationControlPlane.WIDGET_TYPE_APP_GROUP -> {
                val components = request.getJSONArray(DikcizAutomationControlPlane.KEY_COMPONENTS)
                AppGroupHomeWidget(
                    id = widgetID,
                    title = title,
                    components = (0 until components.length()).map(components::getString),
                    enabled = true,
                    cell = cell,
                )
            }

            AUTOMATION_WIDGET_TYPE_SCRIPT_DASHBOARD -> ScriptDashboardHomeWidget(
                id = widgetID,
                title = title,
                enabled = true,
                cell = cell,
            )

            else -> throw automationFailure(MESSAGE_UNSUPPORTED_WIDGET_TYPE)
        }
    }

    private fun automationWidgetTitle(widgetType: String): String {
        return when (widgetType) {
            AUTOMATION_WIDGET_TYPE_HTML -> getString(R.string.dikciz_html_widget_default_title)
            DikcizAutomationControlPlane.WIDGET_TYPE_APP_GROUP -> getString(R.string.dikciz_app_group_default_title)
            AUTOMATION_WIDGET_TYPE_SCRIPT_DASHBOARD ->
                getString(R.string.dikciz_script_dashboard_widget_title)

            else -> throw automationFailure(MESSAGE_UNSUPPORTED_WIDGET_TYPE)
        }
    }

    /** Inserts an already-placed widget without re-running placement. */
    private fun insertAutomationWidget(pageID: String, widget: HomeWidget): Boolean {
        return updateConfiguration { current ->
            val page = current.pages.firstOrNull { it.id == pageID }
                ?: throw DikcizAutomationRequestException("page_not_found", "Widget target page disappeared")
            if (page.locked) throw DikcizAutomationRequestException("page_locked", "Widget target page is locked")
            current.replacePage(pageID) { it.copy(widgets = it.widgets + widget) }.copy(selectedPageID = pageID)
        }
    }

    private fun requestHtmlWidgetRendererCrash(command: DikcizAutomationCommand): JSONObject {
        val configuration = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
        val address = command.request.getString(DikcizAutomationControlPlane.KEY_WIDGET_ADDRESS)
        val target = configuration.scriptWidgetTarget(address) ?: throw automationFailure(MESSAGE_WIDGET_NOT_FOUND)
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

    private fun triggerAutomationScript(command: DikcizAutomationCommand): JSONObject {
        val scriptID = command.request.getString(DikcizAutomationControlPlane.KEY_SCRIPT_ID)
        val configuration = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
        val script = configuration.scripts.firstOrNull { candidate -> candidate.id == scriptID }
            ?: throw automationFailure(MESSAGE_MANUAL_TRIGGER_UNAVAILABLE)
        val automationScript = configuration.automation.scripts.firstOrNull { candidate ->
            candidate.scriptID == scriptID
        } ?: throw automationFailure(MESSAGE_MANUAL_TRIGGER_UNAVAILABLE)
        val hasManualSubscription = automationScript.subscriptions.any { subscription ->
            subscription.event == DikcizAutomationEventType.Manual
        }
        if (!script.enabled || !automationScript.enabled || !hasManualSubscription) {
            throw automationFailure(MESSAGE_MANUAL_TRIGGER_UNAVAILABLE)
        }
        val policy = configuration.automation.policy(automationScript.policyID)
        if (policy == null || !policy.enabled || DikcizAutomationCapability.ManualTrigger !in policy.capabilities) {
            throw automationFailure(MESSAGE_MANUAL_TRIGGER_UNAVAILABLE)
        }
        DikcizAutomationEventBus.enqueueManualTrigger(applicationContext, scriptID)
        return JSONObject().put(DikcizAutomationControlPlane.KEY_SCRIPT_ID, scriptID)
    }

    private fun automationScriptLogs(): JSONObject {
        val snapshot = dikcizLogger.recentScriptLogSnapshot(DIKCIZ_MAXIMUM_SCRIPT_LOG_RECORDS)
        val records = JSONArray().apply {
            snapshot.records.forEach { record ->
                put(
                    JSONObject()
                        .put(KEY_SCRIPT_LOG_TIMESTAMP, record.timestamp)
                        .put(KEY_SCRIPT_LOG_LEVEL, record.level)
                        .put(KEY_SCRIPT_LOG_EVENT, record.event)
                        .put(KEY_SCRIPT_LOG_SCRIPT_ID, record.scriptID)
                        .put(KEY_SCRIPT_LOG_SCRIPT_KIND, record.scriptKind ?: JSONObject.NULL)
                        .put(KEY_SCRIPT_LOG_POLICY_ID, record.policyID ?: JSONObject.NULL)
                        .put(KEY_SCRIPT_LOG_EVENT_TYPE, record.eventType ?: JSONObject.NULL)
                        .put(KEY_SCRIPT_LOG_ACTION_TYPE, record.actionType ?: JSONObject.NULL)
                        .put(KEY_SCRIPT_LOG_COMPONENT_PACKAGE, record.componentPackage ?: JSONObject.NULL)
                        .put(KEY_SCRIPT_LOG_OUTCOME, record.outcome ?: JSONObject.NULL)
                        .put(KEY_SCRIPT_LOG_REASON, record.reason ?: JSONObject.NULL)
                        .put(KEY_SCRIPT_LOG_DIAGNOSTIC, record.diagnostic ?: JSONObject.NULL),
                )
            }
        }
        return JSONObject()
            .put(KEY_SCRIPT_LOG_RECORDS, records)
            .put(KEY_SCRIPT_LOGS_TRUNCATED, snapshot.isTruncated)
    }

    private fun findAutomationView(command: DikcizAutomationCommand): JSONObject {
        val semanticID = command.request.getString(DikcizAutomationControlPlane.KEY_SEMANTIC_ID)
        refreshActiveDialogReferencesHidden()
        if (!actorMaySeeHidden() &&
            referencesHiddenApp(semanticID, automationViews[semanticID])
        ) {
            return JSONObject().put(KEY_FOUND, false)
                .put(KEY_SEMANTIC_ID, SEMANTIC_HIDDEN_REDACTED)
        }
        if (DikcizPolicy.isPolicySemanticId(semanticID) &&
            DikcizActorContext.current()?.effective?.isOwner != true
        ) {
            return JSONObject().put(KEY_FOUND, false)
                .put(KEY_SEMANTIC_ID, "policy:redacted")
        }
        val view = automationViewForSemanticID(semanticID, refreshProviderViews = true)
        if (view == null) {
            return JSONObject().put(KEY_FOUND, false).put(KEY_SEMANTIC_ID, semanticID)
        }
        return JSONObject().put(KEY_FOUND, true).put(KEY_NODE, describeAutomationView(semanticID, view))
    }

    private fun tapAutomationView(command: DikcizAutomationCommand): JSONObject {
        val semanticID = command.request.getString(DikcizAutomationControlPlane.KEY_SEMANTIC_ID)
        requireHiddenTapAuthority(semanticID)
        requireRealOwnerTouchSemantic(semanticID)
        if (isSafeMode && semanticID !in SAFE_MODE_ACTION_SEMANTIC_IDS) {
            dikcizLogger.warn(
                EVENT_SAFE_MODE_MUTATION_REJECTED,
                mapOf(
                    FIELD_COMMAND_TYPE to command.type,
                    FIELD_SEMANTIC_ID to loggableSemanticID(semanticID),
                ),
            )
            throw automationFailure(MESSAGE_SAFE_MODE_READ_ONLY)
        }
        val view = requireAutomationView(semanticID)
        val wasHandled = tapAutomationWidget(semanticID) || tapAutomationControl(view)
        if (!wasHandled) {
            throw automationFailure(MESSAGE_VIEW_NOT_ACTIONABLE)
        }
        dikcizLogger.debug(
            EVENT_AUTOMATION_TAPPED,
            mapOf(FIELD_SEMANTIC_ID to loggableSemanticID(semanticID)),
        )
        return JSONObject().put(KEY_NODE, describeAutomationView(semanticID, view))
    }

    private fun tapAutomationControl(view: View): Boolean {
        return when (view) {
            is EditText -> focusAutomationEditor(view)

            is RadioButton -> {
                if (!view.isEnabled) {
                    false
                } else {
                    (view.parent as? RadioGroup)?.check(view.id) ?: run { view.isChecked = true }
                    true
                }
            }

            is CompoundButton -> {
                if (!view.isEnabled) {
                    false
                } else {
                    view.isChecked = !view.isChecked
                    true
                }
            }

            else -> view.performClick()
        }
    }

    private fun focusAutomationEditor(view: EditText): Boolean {
        if (!view.isEnabled) return false
        if (view.performClick()) return true
        if (!view.requestFocus()) return false
        getSystemService(InputMethodManager::class.java)?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
        return true
    }

    private fun tapAutomationWidget(semanticID: String): Boolean {
        val widget = currentWidgetForSemanticID(semanticID) ?: return false
        if (!widget.enabled) {
            throw automationFailure(MESSAGE_WIDGET_DISABLED)
        }
        return when (widget) {
            is HtmlHomeWidget -> false
            is AppHomeWidget -> {
                if (semanticID != appSemanticID(widget.id)) {
                    false
                } else {
                    launchExplicitComponent(ComponentName.unflattenFromString(widget.component)
                        ?: throw automationFailure(MESSAGE_INVALID_APP_COMPONENT))
                }
            }

            is AppGroupHomeWidget -> {
                if (semanticID != appGroupSemanticID(widget.id)) {
                    false
                } else {
                    showAppGroupContents(widget)
                    true
                }
            }

            is ProviderHomeWidget,
            is ScriptDashboardHomeWidget,
            -> false
        }
    }

    private fun longPressAutomationView(command: DikcizAutomationCommand): JSONObject {
        val semanticID = command.request.getString(DikcizAutomationControlPlane.KEY_SEMANTIC_ID)
        requireHiddenTapAuthority(semanticID)
        // Dock long-press opens a dialog naming the app and package:
        // usage authority required, matching snapshot redaction. Tap
        // stays allowed; launching reveals the foreground app as the
        // accepted consequence of tap authority.
        if (semanticID.startsWith("$SEMANTIC_DOCK:") && !actorMayReadUsage()) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "Dock long-press requires usage authority",
            )
        }
        requireRealOwnerTouchSemantic(semanticID)
        val view = requireAutomationView(semanticID)
        val pageInsertionTarget = pageInsertionTargetForSemanticID(semanticID)
        if (pageInsertionTarget != null) {
            createPageAtRailExtremity(pageInsertionTarget.axis, pageInsertionTarget.side)
            dikcizLogger.debug(
                EVENT_AUTOMATION_LONG_PRESSED,
                mapOf(FIELD_SEMANTIC_ID to loggableSemanticID(semanticID)),
            )
            return JSONObject().put(KEY_NODE, describeAutomationView(semanticID, view))
        }
        if (!view.performLongClick()) {
            throw automationFailure(MESSAGE_VIEW_NOT_ACTIONABLE)
        }
        dikcizLogger.debug(
            EVENT_AUTOMATION_LONG_PRESSED,
            mapOf(FIELD_SEMANTIC_ID to loggableSemanticID(semanticID)),
        )
        return JSONObject().put(KEY_NODE, describeAutomationView(semanticID, view))
    }

    private fun selectAutomationPage(command: DikcizAutomationCommand): JSONObject {
        val pageID = command.request.getString(DikcizAutomationControlPlane.KEY_PAGE_ID)
        if (!selectPage(pageID)) {
            throw automationFailure(MESSAGE_PAGE_NOT_FOUND)
        }
        return automationSnapshot()
    }

    private fun scrollAutomationPage(command: DikcizAutomationCommand): JSONObject {
        val deltaY = command.request.getInt(DikcizAutomationControlPlane.KEY_DELTA_Y)
        DikcizOperationsActivity.current()?.let { it.scrollBy(deltaY); return it.scrollState() }
        val setup = DikcizDeviceAccessActivity.current()
        if (setup == null) pageScrollView.scrollBy(SCROLL_X_ORIGIN, deltaY) else setup.scrollBy(deltaY)
        dikcizLogger.debug(EVENT_AUTOMATION_SCROLLED, mapOf(FIELD_DELTA_Y to deltaY))
        return automationScrollState()
    }

    private fun scrollToAutomationView(command: DikcizAutomationCommand): JSONObject {
        val semanticID = command.request.getString(DikcizAutomationControlPlane.KEY_SEMANTIC_ID)
        requireRealOwnerTouchSemantic(semanticID)
        val view = requireAutomationView(semanticID)
        DikcizOperationsActivity.current()?.let { it.scrollTo(view); return it.scrollState() }
        val setup = DikcizDeviceAccessActivity.current()
        val nestedScrollState = if (setup == null) scrollToNestedAutomationView(view) else null
        if (setup != null) {
            setup.scrollTo(view)
        } else if (nestedScrollState == null) {
            pageScrollTargetY(view)?.let { scrollY ->
                pageScrollView.scrollTo(SCROLL_X_ORIGIN, scrollY)
            }
        }
        dikcizLogger.debug(
            EVENT_AUTOMATION_SCROLLED_TO,
            mapOf(FIELD_SEMANTIC_ID to loggableSemanticID(semanticID)),
        )
        return nestedScrollState ?: automationScrollState()
    }

    private fun scrollToNestedAutomationView(view: View): JSONObject? {
        val scroll = generateSequence(view.parent as? View) { it.parent as? View }
            .filterIsInstance<ScrollView>().firstOrNull() ?: return null
        if (scroll === pageScrollView) return null
        view.requestRectangleOnScreen(Rect(0, 0, view.width, view.height), true)
        val contentHeight = (scroll.getChildAt(0)?.height ?: 0) + scroll.paddingTop + scroll.paddingBottom
        return JSONObject().put(KEY_Y, scroll.scrollY)
            .put(KEY_RANGE, contentHeight.coerceAtLeast(scroll.height)).put(KEY_EXTENT, scroll.height)
    }

    private fun setAutomationText(command: DikcizAutomationCommand): JSONObject {
        val semanticID = command.request.getString(DikcizAutomationControlPlane.KEY_SEMANTIC_ID)
        requireHiddenTapAuthority(semanticID)
        requireRealOwnerTouchSemantic(semanticID)
        val text = command.request.getString(DikcizAutomationControlPlane.KEY_TEXT)
        val input = automationViewForSemanticID(semanticID) as? EditText
        if (input != null) {
            input.setText(text)
            dikcizLogger.debug(
                EVENT_AUTOMATION_TEXT_SET,
                mapOf(FIELD_SEMANTIC_ID to loggableSemanticID(semanticID)),
            )
            return JSONObject()
                .put(KEY_SEMANTIC_ID, semanticID)
                .put(KEY_TEXT, boundedAutomationText(text))
        }
        val widget = currentWidgetForSemanticID(semanticID) as? HtmlHomeWidget
            ?: throw automationFailure(MESSAGE_HTML_WIDGET_REQUIRED)
        if (!updateSelectedPage { page ->
                page.replaceWidget(widget.id) { currentWidget ->
                    val currentHtmlWidget = currentWidget as HtmlHomeWidget
                    currentHtmlWidget.copy(
                        state = JSONObject(currentHtmlWidget.state.toString()).put(FIELD_TEXT, text),
                    )
                }
            }
        ) {
            throw automationFailure(MESSAGE_CONFIGURATION_SAVE_FAILED)
        }
        dikcizLogger.debug(
            EVENT_AUTOMATION_TEXT_SET,
            mapOf(FIELD_SEMANTIC_ID to loggableSemanticID(semanticID)),
        )
        return JSONObject()
            .put(KEY_SEMANTIC_ID, semanticID)
            .put(KEY_TEXT, boundedAutomationText(text))
    }

    private fun automationConfigurationDocument(): JSONObject {
        val document = homeConfigStore.configurationDocument(loadAutomationConfiguration())
        return JSONObject().put(KEY_CONFIG, document)
            .put("configRevision", DikcizCanonicalJson.structuralRevision(document))
            .put("configFullRevision", DikcizCanonicalJson.fullRevision(document))
    }

    private fun loadAutomationConfiguration(): HomeConfiguration {
        return try {
            homeConfigStore.loadOrCreate()
        } catch (exception: HomeConfigException) {
            val fallbackConfiguration = DikcizAutomationEventBus.lastAcceptedConfiguration(applicationContext)
                ?: homeConfiguration
            if (fallbackConfiguration != null) {
                fallbackConfiguration
            } else {
                dikcizLogger.warn(
                    EVENT_AUTOMATION_CONFIGURATION_READ_REJECTED,
                    mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
                )
                throw automationFailure(exception.message.orEmpty())
            }
        }
    }

    private fun replaceAutomationConfiguration(command: DikcizAutomationCommand): JSONObject {
        val document = command.request.getJSONObject(DikcizAutomationControlPlane.KEY_CONFIG)
        // toggleDnd authoring gate (B1): a whole-document replace
        // introducing/changing a toggleDnd mapping (base or
        // profile) needs DND authoring authority. Even an
        // authorized replace never pins: the mapping stays inert
        // until re-saved through gestures/profiles update.
        val incoming = try {
            homeConfigStore.validateConfigurationDocument(document)
        } catch (exception: HomeConfigException) {
            throw automationFailure(exception.message.orEmpty())
        }
        val current = runCatching { homeConfigStore.loadOrCreate() }
            .getOrNull()
        requireToggleDndAuthoring(
            command, current?.gestures?.mappings, incoming.gestures.mappings,
        )
        val currentProfiles = current?.profiles?.profiles
            ?.associateBy { it.id }.orEmpty()
        for (profile in incoming.profiles.profiles) {
            requireToggleDndAuthoring(
                command,
                currentProfiles[profile.id]?.gestureMappings,
                profile.gestureMappings,
            )
        }
        val configuration = try {
            homeConfigStore.replaceConfigurationDocument(
                document,
                DikcizUndoContext.fromActor(
                    command.actor ?: DikcizActorContext.current(),
                    command.type,
                    expectedRevision = command.request.optString("expectedCurrentRevision")
                        .takeIf { it.isNotEmpty() },
                    allowWithoutUndo = command.request.optBoolean("allowWithoutUndo", false),
                ),
            )
        } catch (exception: DikcizUndoException) {
            throw DikcizAutomationRequestException(exception.code, exception.message.orEmpty())
        } catch (exception: HomeConfigException) {
            dikcizLogger.warn(
                EVENT_AUTOMATION_CONFIGURATION_REPLACE_REJECTED,
                mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
            )
            throw automationFailure(exception.message.orEmpty())
        }
        if (isSafeMode) {
            // Recovery path: the document was strictly validated and
            // atomically saved, but nothing from it is rendered, synced or
            // executed while safe mode is active. It takes effect on the
            // next normal restart (restart with safeMode false, or the
            // on-screen safe-mode exit). This is the one configuration
            // mutation safe mode allows besides reset.
            // Saved pending restart: the cached seed is the
            // pre-replace configuration and must not render when
            // normal mode recreates.
            DikcizHomeProcessCache.process.invalidateConfiguration()
            dikcizLogger.info(
                EVENT_AUTOMATION_CONFIGURATION_REPLACED,
                mapOf(FIELD_PAGE_COUNT to configuration.pages.size, FIELD_SAFE_MODE to true),
            )
            val savedDocument = homeConfigStore.configurationDocument(configuration)
            return JSONObject()
                .put("state", "saved_pending_restart")
                .put(DikcizAutomationControlPlane.KEY_SAFE_MODE, true)
                .put(KEY_CONFIG, savedDocument)
                .put("configRevision", DikcizCanonicalJson.structuralRevision(savedDocument))
                .put("configFullRevision", DikcizCanonicalJson.fullRevision(savedDocument))
                .put("inactiveUnitDetails", inactiveUnitDetails(configuration))
        }
        dikcizLogger.configure(configuration.logging)
        homeConfiguration?.let { previousConfiguration ->
            cleanupRemovedProviderWidgets(previousConfiguration, configuration)
        }
        homeConfiguration = configuration
        syncAutomationService(configuration)
        renderConfiguration()
        dikcizLogger.info(
            EVENT_AUTOMATION_CONFIGURATION_REPLACED,
            mapOf(FIELD_PAGE_COUNT to configuration.pages.size),
        )
        // Saving never pins: replaced content that differs from its pin
        // is reported inactive for explicit owner activation.
        val savedDocument = homeConfigStore.configurationDocument(configuration)
        return JSONObject()
            .put(KEY_CONFIG, savedDocument)
            .put("configRevision", DikcizCanonicalJson.structuralRevision(savedDocument))
            .put("configFullRevision", DikcizCanonicalJson.fullRevision(savedDocument))
            .put(DikcizAutomationControlPlane.KEY_SNAPSHOT, automationSnapshot())
            .put("inactiveUnitDetails", inactiveUnitDetails(configuration))
    }

    private fun inactiveUnitDetails(configuration: HomeConfiguration): JSONArray {
        val details = runCatching {
            DikcizActivationPins.inactiveUnitDetails(this, configuration)
        }.getOrDefault(emptyList())
        return JSONArray(details.map { it.toJson() })
    }

    private fun resetAutomationConfiguration(command: DikcizAutomationCommand): JSONObject {
        val configuration = try {
            resetToBundledConfiguration(
                DikcizUndoContext.fromActor(
                    command.actor ?: DikcizActorContext.current(),
                    command.type,
                    expectedRevision = command.request.optString("expectedCurrentRevision")
                        .takeIf { it.isNotEmpty() },
                    allowWithoutUndo = command.request.optBoolean("allowWithoutUndo", false),
                ),
            )
        } catch (exception: DikcizUndoException) {
            throw DikcizAutomationRequestException(exception.code, exception.message.orEmpty())
        } catch (exception: HomeConfigException) {
            throw automationFailure(exception.message.orEmpty())
        }
        val savedDocument = homeConfigStore.configurationDocument(configuration)
        return JSONObject()
            .put(KEY_CONFIG, savedDocument)
            .put("configRevision", DikcizCanonicalJson.structuralRevision(savedDocument))
            .put("configFullRevision", DikcizCanonicalJson.fullRevision(savedDocument))
            .put(DikcizAutomationControlPlane.KEY_SNAPSHOT, automationSnapshot())
    }

    private fun runAutomationShell(command: DikcizAutomationCommand): JSONObject {
        val shellCommand = command.request.getString(DikcizAutomationControlPlane.KEY_COMMAND)
        val useRoot = command.request.opt(DikcizAutomationControlPlane.KEY_ROOT) as? Boolean ?: false
        val startedAtMilliseconds = SystemClock.elapsedRealtime()
        dikcizLogger.debug(
            EVENT_AUTOMATION_SHELL_STARTED,
            mapOf(
                FIELD_COMMAND_LENGTH to shellCommand.length,
                FIELD_ROOT_REQUESTED to useRoot,
            ),
        )
        val executionScope: String
        val result: DikcizShellResult
        try {
            executionScope = if (useRoot) {
                if (!privilegedShell.isRootAvailable()) {
                    throw privilegedShell.rootUnavailable()
                }
                DikcizPrivilegedShell.VALUE_ROOT
            } else {
                DikcizPrivilegedShell.VALUE_APP_SANDBOX
            }
            DikcizPrivilegedShell.validateOptions(command.request)
            result = privilegedShell.run(
                shellCommand,
                useRoot,
                command.request.optLong(
                    DikcizAutomationControlPlane.KEY_TIMEOUT_MILLISECONDS,
                    DikcizPrivilegedShell.DEFAULT_SHELL_TIMEOUT_MILLISECONDS,
                ),
                command.request.optInt(
                    DikcizPrivilegedShell.KEY_MAX_OUTPUT_BYTES,
                    DikcizPrivilegedShell.DEFAULT_SHELL_OUTPUT_BYTES,
                ),
            )
        } catch (exception: DikcizAutomationRequestException) {
            dikcizLogger.warn(
                EVENT_AUTOMATION_SHELL_REJECTED,
                mapOf(FIELD_REASON to exception.code),
            )
            throw exception
        } catch (exception: Exception) {
            dikcizLogger.error(
                EVENT_AUTOMATION_SHELL_FAILED,
                mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
            )
            throw automationFailure(MESSAGE_SHELL_FAILED)
        }
        val durationMilliseconds = SystemClock.elapsedRealtime() - startedAtMilliseconds
        dikcizLogger.info(
            EVENT_AUTOMATION_SHELL_COMPLETED,
            mapOf(
                FIELD_DURATION_MILLISECONDS to durationMilliseconds,
                FIELD_EXIT_CODE to result.exitCode,
                FIELD_OUTPUT_TRUNCATED to result.isOutputTruncated,
                FIELD_ROOT_REQUESTED to useRoot,
            ),
        )
        return JSONObject()
            .put(KEY_EXECUTION_SCOPE, executionScope)
            .put(KEY_EXIT_CODE, result.exitCode)
            .put(KEY_OUTPUT, result.output)
            .put(KEY_OUTPUT_TRUNCATED, result.isOutputTruncated)
    }

    private fun dispatchAutomationIntent(command: DikcizAutomationCommand): JSONObject {
        val intentType = command.request.getString(DikcizAutomationControlPlane.KEY_INTENT_TYPE)
        val action = command.request.getString(DikcizAutomationControlPlane.KEY_ACTION)
        val intent = Intent(action)
        if (command.request.has(DikcizAutomationControlPlane.KEY_INTENT_DATA)) {
            intent.data = Uri.parse(command.request.getString(DikcizAutomationControlPlane.KEY_INTENT_DATA))
        }
        try {
            when (intentType) {
                DikcizAutomationControlPlane.INTENT_TYPE_ACTIVITY -> startTrackedActivity(intent)
                DikcizAutomationControlPlane.INTENT_TYPE_BROADCAST -> sendBroadcast(intent)
                else -> throw automationFailure(MESSAGE_UNSUPPORTED_INTENT_TYPE)
            }
        } catch (exception: ActivityNotFoundException) {
            dikcizLogger.warn(
                EVENT_AUTOMATION_INTENT_REJECTED,
                mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
            )
            throw automationFailure(MESSAGE_INTENT_UNAVAILABLE)
        } catch (exception: SecurityException) {
            dikcizLogger.warn(
                EVENT_AUTOMATION_INTENT_REJECTED,
                mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
            )
            throw automationFailure(MESSAGE_INTENT_REJECTED)
        }
        dikcizLogger.info(EVENT_AUTOMATION_INTENT_DISPATCHED, mapOf(FIELD_INTENT_TYPE to intentType))
        return JSONObject()
            .put(DikcizAutomationControlPlane.KEY_ACTION, action)
            .put(KEY_DISPATCHED, true)
            .put(DikcizAutomationControlPlane.KEY_INTENT_TYPE, intentType)
    }

    private fun launchAutomationApp(command: DikcizAutomationCommand): JSONObject {
        val semanticID = command.request.getString(DikcizAutomationControlPlane.KEY_SEMANTIC_ID)
        val widget = currentWidgetForSemanticID(semanticID) as? AppHomeWidget
            ?: throw automationFailure(MESSAGE_APP_WIDGET_REQUIRED)
        val component = ComponentName.unflattenFromString(widget.component)
            ?: throw automationFailure(MESSAGE_INVALID_APP_COMPONENT)
        if (!launchExplicitComponent(component)) {
            throw automationFailure(MESSAGE_APP_UNAVAILABLE)
        }
        dikcizLogger.info(
            EVENT_AUTOMATION_APP_LAUNCHED,
            mapOf(FIELD_SEMANTIC_ID to loggableSemanticID(semanticID)),
        )
        return JSONObject().put(KEY_LAUNCHED, false).put(KEY_OUTCOME, DikcizActivityLaunches.REQUESTED).put(KEY_SEMANTIC_ID, semanticID)
    }

    private fun openAutomationSetupCommand(): JSONObject {
        showAutomationSettings()
        dikcizLogger.info(EVENT_AUTOMATION_SETUP_OPENED)
        return JSONObject().put(KEY_OPENED, true)
    }

    private fun appCatalogueDocument(command: DikcizAutomationCommand): JSONObject {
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
        if (sort == "frecency") requireScriptUsageGrant(command)
        val frecency = homeConfiguration?.frecency ?: DikcizFrecencyConfiguration()
        // Hidden apps leave the catalogue for every actor (widgets and
        // custom apps included) unless includeHidden was authorized.
        val matching = launchableApps().filter { application ->
            (includeHidden ||
                application.component.packageName !in frecency.hiddenPackages) &&
                DikcizFuzzySearch.matches(
                    query,
                    application.label,
                    application.component.packageName,
                )
        }
        // DATA_READ.usage (foreground time) is not widget/custom access and
        // is separate from appInventory: actors that could not run the
        // sort=foreground cell (widgets, custom apps, appInventory-only
        // scripts) get null foregroundMilliseconds here too, not the values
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
                    .put(KEY_ROOT_REQUIRED, action == DikcizAppActionType.ForceStop),
            )
        }
        return descriptors
    }

    private fun runAppActionCommand(command: DikcizAutomationCommand): JSONObject {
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
        val result = appActionRunner.run(action, application)
        val document = JSONObject()
            .put(DikcizAutomationControlPlane.KEY_ACTION, action.persistedValue)
            .put(KEY_COMPONENT, component.flattenToString())
            .put(KEY_PACKAGE_NAME, component.packageName)
            .put(KEY_LABEL, application.label.take(MAXIMUM_APP_LABEL_CHARACTERS))
            .put(KEY_OUTCOME, result.outcome)
            .put(KEY_SEMANTIC_ID, drawerAppSemanticID(application))
        result.exitCode?.let { exitCode -> document.put(KEY_EXIT_CODE, exitCode) }
        return document
    }

    private fun captureAutomationScreenshot(): JSONObject {
        val operations = DikcizOperationsActivity.current()
        val setup = DikcizDeviceAccessActivity.current()
        val root = operations?.window?.decorView ?: setup?.window?.decorView ?: window.decorView
        val dialog = operations?.foregroundDialog() ?: if (operations == null && setup == null) activeDialog else null
        if (root.width <= SCROLL_X_ORIGIN || root.height <= SCROLL_Y_ORIGIN) {
            throw automationFailure(MESSAGE_SCREEN_UNAVAILABLE)
        }
        val source = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(source)
        root.draw(canvas)
        // Dock pixels are ordered-recents identity: mask the row for
        // a screenshot holder without usage authority, before any
        // dialog overlay draws (an owner-opened dialog stays visible
        // screen content). Only the home window contains the dock.
        if (root === window.decorView) {
            val rootLocation = IntArray(2)
            root.getLocationOnScreen(rootLocation)
            val maskViews = listOfNotNull(
                dockView.takeIf {
                    !actorMayReadUsage() && it.entries.isNotEmpty() &&
                        it.visibility == View.VISIBLE
                },
                // Card pixels are every actor's content together:
                // mask for every non-owner, card grant or not.
                agentCardsContainer.takeIf {
                    ::agentCardsContainer.isInitialized &&
                        !actorMayReadAgentCardsOnScreen() &&
                        it.visibility == View.VISIBLE && it.width > 0
                },
            )
            val hiddenMaskViews = if (actorMaySeeHidden()) {
                emptyList()
            } else {
                automationViews.entries
                    .filter { (id, view) ->
                        view.visibility == View.VISIBLE && view.width > 0 &&
                            referencesHiddenApp(id, view)
                    }
                    .map { it.value }
                    .distinct()
            }
            for (maskView in maskViews + hiddenMaskViews) {
                val location = IntArray(2)
                maskView.getLocationOnScreen(location)
                val rect = dikcizDockMaskRect(
                    location[0] - rootLocation[0],
                    location[1] - rootLocation[1],
                    location[0] - rootLocation[0] + maskView.width,
                    location[1] - rootLocation[1] + maskView.height,
                    source.width,
                    source.height,
                )
                if (rect != null) {
                    canvas.drawRect(
                        rect[0].toFloat(), rect[1].toFloat(),
                        rect[2].toFloat(), rect[3].toFloat(),
                        android.graphics.Paint().apply {
                            color = android.graphics.Color.BLACK
                        },
                    )
                }
            }
        }
        dialog?.takeIf { it.isShowing }?.window?.let { dialogWindow ->
            val overlay = dialogWindow.decorView
            val rootLocation = IntArray(2)
            val overlayLocation = IntArray(2)
            root.getLocationOnScreen(rootLocation)
            overlay.getLocationOnScreen(overlayLocation)
            val alpha = (dialogWindow.attributes.dimAmount * 255).toInt().coerceIn(0, 255)
            canvas.drawColor(android.graphics.Color.argb(alpha, 0, 0, 0))
            canvas.save()
            canvas.translate((overlayLocation[0] - rootLocation[0]).toFloat(), (overlayLocation[1] - rootLocation[1]).toFloat())
            overlay.draw(canvas)
            canvas.restore()
            // The dialog overlay draws AFTER home masking, so a
            // dialog naming a hidden app (app actions, hidden-apps
            // list, group contents, editor) would re-leak it in
            // pixels. Mask the whole dialog when the published
            // active-dialog flag says it references a hidden app
            // (tagged package, refreshed live) or its rendered
            // text references a hidden package/label/custom title,
            // and mask any registered hidden views inside it.
            if (!actorMaySeeHidden() && hiddenPackages().isNotEmpty()) {
                val needles = hiddenPackages().toList() +
                    launchableApps()
                        .filter { it.component.packageName in hiddenPackages() }
                        .map { it.label } + hiddenPlacedWidgetTitles()
                val texts = mutableListOf<String>()
                fun collect(view: View) {
                    view.contentDescription?.toString()?.let(texts::add)
                    (view as? TextView)?.text?.toString()?.let(texts::add)
                    if (view is ViewGroup) {
                        for (index in 0 until view.childCount) {
                            collect(view.getChildAt(index))
                        }
                    }
                }
                collect(overlay)
                val paint = android.graphics.Paint().apply {
                    color = android.graphics.Color.BLACK
                }
                val wholeDialogHidden =
                    (dialog === activeDialog &&
                        refreshActiveDialogReferencesHidden()) ||
                        dikcizTextReferencesHidden(texts, needles)
                if (wholeDialogHidden) {
                    val rect = dikcizDockMaskRect(
                        overlayLocation[0] - rootLocation[0],
                        overlayLocation[1] - rootLocation[1],
                        overlayLocation[0] - rootLocation[0] + overlay.width,
                        overlayLocation[1] - rootLocation[1] + overlay.height,
                        source.width,
                        source.height,
                    )
                    if (rect != null) {
                        canvas.drawRect(
                            rect[0].toFloat(), rect[1].toFloat(),
                            rect[2].toFloat(), rect[3].toFloat(), paint,
                        )
                    }
                } else {
                    automationViews.entries
                        .filter { (id, view) ->
                            view.visibility == View.VISIBLE && view.width > 0 &&
                                referencesHiddenApp(id, view)
                        }
                        .map { it.value }
                        .distinct()
                        .forEach { maskView ->
                            val location = IntArray(2)
                            maskView.getLocationOnScreen(location)
                            val rect = dikcizDockMaskRect(
                                location[0] - rootLocation[0],
                                location[1] - rootLocation[1],
                                location[0] - rootLocation[0] + maskView.width,
                                location[1] - rootLocation[1] + maskView.height,
                                source.width,
                                source.height,
                            )
                            if (rect != null) {
                                canvas.drawRect(
                                    rect[0].toFloat(), rect[1].toFloat(),
                                    rect[2].toFloat(), rect[3].toFloat(), paint,
                                )
                            }
                        }
                }
            }
        }
        return encodeAutomationScreenshot(source)
    }

    private fun encodeAutomationScreenshot(source: Bitmap): JSONObject {
        val screenshot = scaleAutomationScreenshot(source)
        if (screenshot !== source) {
            source.recycle()
        }
        val screenshotWidth = screenshot.width
        val screenshotHeight = screenshot.height
        val output = ByteArrayOutputStream()
        val didCompress = screenshot.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, output)
        screenshot.recycle()
        if (!didCompress) {
            throw automationFailure(MESSAGE_SCREENSHOT_ENCODING_FAILED)
        }
        val bytes = output.toByteArray()
        if (bytes.size > MAXIMUM_AUTOMATION_SCREENSHOT_BYTES) {
            throw automationFailure(MESSAGE_SCREENSHOT_TOO_LARGE)
        }
        return JSONObject()
            .put(KEY_PNG_BASE64, Base64.encodeToString(bytes, Base64.NO_WRAP))
            .put(KEY_WIDTH, screenshotWidth)
            .put(KEY_HEIGHT, screenshotHeight)
    }

    private fun scaleAutomationScreenshot(source: Bitmap): Bitmap {
        val longestEdge = maxOf(source.width, source.height)
        if (longestEdge <= MAXIMUM_AUTOMATION_SCREENSHOT_EDGE) {
            return source
        }
        val scale = MAXIMUM_AUTOMATION_SCREENSHOT_EDGE.toFloat() / longestEdge
        return Bitmap.createScaledBitmap(
            source,
            (source.width * scale).toInt(),
            (source.height * scale).toInt(),
            SCALE_SCREENSHOT_FILTER,
        )
    }

    private fun automationDiagnostics(): JSONObject {
        return JSONObject()
            .put(KEY_CONFIG_PATH, homeConfigStore.configurationFile.absolutePath)
            .put(KEY_LOG_DIRECTORY, homeConfigStore.logDirectory.absolutePath)
            .put(KEY_THEME_DIRECTORY, homeConfigStore.themeDirectory.absolutePath)
            .put(KEY_WALLPAPER_DIRECTORY, homeConfigStore.wallpaperDirectory.absolutePath)
            .put(KEY_CONTROL_PORT, automationControlPlane.port)
            .put(KEY_MCP_CONTROL_PORT, mcpControlPlane.port)
            .put(KEY_SCREEN, DikcizDeviceAccessActivity.current()?.let { DikcizDeviceAccessActivity.SCREEN } ?: VALUE_HOME_SCREEN)
            .put(KEY_HTML_WIDGET_RESOURCES, htmlWidgetResourceDiagnostics())
            .put(DikcizDeviceInspection.KEY_APPLICATION, DikcizDeviceInspection.application(this, automationInstanceID))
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

    private fun requireAutomationView(semanticID: String): View {
        return automationViewForSemanticID(semanticID) ?: throw automationFailure(MESSAGE_SEMANTIC_ID_NOT_FOUND)
    }

    private fun automationViewForSemanticID(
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

    private fun currentWidgetForSemanticID(semanticID: String): HomeWidget? {
        if (!semanticID.startsWith(SEMANTIC_WIDGET_PREFIX)) {
            return null
        }
        val widgetID = semanticID
            .removePrefix(SEMANTIC_WIDGET_PREFIX)
            .substringBefore(SEMANTIC_WIDGET_ACTION_SEPARATOR)
        return homeConfiguration?.selectedPage()?.findWidget(widgetID)
    }

    private fun loggableSemanticID(semanticID: String): String {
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

    private fun registerAutomationView(semanticID: String, view: View) {
        pageAutomationViewCapture?.let { capture ->
            capture[semanticID] = view
            return
        }
        automationViews[semanticID] = view
    }

    private fun clearCommandSheetAutomationViews() {
        automationViews.keys
            .filter { semanticID -> semanticID.startsWith(SEMANTIC_COMMAND_PREFIX) }
            .forEach(automationViews::remove)
    }

    private fun clearCommandSheetEntryAutomationViews() {
        automationViews.keys
            .filter { semanticID -> semanticID.startsWith(SEMANTIC_COMMAND_ENTRY_PREFIX) }
            .forEach(automationViews::remove)
    }

    private fun clearPageMenuAutomationViews() {
        automationViews.keys
            .filter { semanticID -> semanticID.startsWith(SEMANTIC_PAGE_MENU_PREFIX) }
            .forEach(automationViews::remove)
    }

    private fun clearPageRenameAutomationViews() {
        automationViews.keys
            .filter { semanticID -> semanticID.startsWith(SEMANTIC_PAGE_RENAME_PREFIX) }
            .forEach(automationViews::remove)
    }

    private fun clearWidgetLocksAutomationViews() {
        automationViews.keys
            .filter { semanticID -> semanticID.startsWith(SEMANTIC_WIDGET_LOCKS_PREFIX) }
            .forEach(automationViews::remove)
    }

    private fun clearWidgetEditorAutomationViews() {
        widgetEditorAutomationSemanticIDs.forEach(automationViews::remove)
        widgetEditorAutomationSemanticIDs.clear()
    }

    private fun clearPrimaryWidgetPickerAutomationViews() {
        clearHtmlWidgetPackageEntryAutomationViews()
        automationViews.keys
            .filter { semanticID ->
                (
                    semanticID.startsWith(SEMANTIC_PICKER_WIDGET_PREFIX) &&
                        !semanticID.contains(SEMANTIC_PICKER_HTML_PACKAGE_SEGMENT)
                ) ||
                    semanticID.startsWith(SEMANTIC_PICKER_RETARGET_PREFIX)
            }
            .forEach(automationViews::remove)
    }

    private fun clearHtmlWidgetPackageEntryAutomationViews() {
        clearWidgetPickerAutomationViews(SEMANTIC_PICKER_HTML_PACKAGE_ENTRY_SEGMENT)
    }

    private fun clearHtmlWidgetPackagePreviewAutomationViews() {
        clearWidgetPickerAutomationViews(SEMANTIC_PICKER_HTML_PACKAGE_LOAD_SEGMENT)
    }

    private fun clearWidgetPickerAutomationViews(semanticIDSegment: String) {
        automationViews.keys
            .filter { semanticID -> semanticID.contains(semanticIDSegment) }
            .forEach(automationViews::remove)
    }

    private fun registerWidgetEditorAutomationView(semanticID: String, view: View) {
        widgetEditorAutomationSemanticIDs.add(semanticID)
        registerAutomationView(semanticID, view)
    }

    private fun registerWidgetPickerAutomationView(semanticID: String, view: View) {
        registerAutomationView(semanticID, view)
    }

    private fun clearSettingsAutomationViews() {
        automationViews.keys
            .filter { semanticID -> semanticID.startsWith(SEMANTIC_SETTINGS_PREFIX) }
            .forEach(automationViews::remove)
    }

    private fun clearAutomationSettingsAccessViews() {
        automationViews.keys
            .filter { semanticID -> semanticID.startsWith(SEMANTIC_SETTINGS_AUTOMATION_ACCESS_PREFIX) }
            .forEach(automationViews::remove)
    }

    private fun clearRemoteAuthAutomationViews() {
        automationViews.keys
            .filter { semanticID -> semanticID.startsWith(SEMANTIC_REMOTE_AUTH_PREFIX) }
            .forEach(automationViews::remove)
    }

    private fun clearThemeAutomationViews() {
        automationViews.keys
            .filter { semanticID -> semanticID.startsWith(SEMANTIC_THEME_PREFIX) }
            .forEach(automationViews::remove)
    }

    private fun clearLuaScriptAutomationViews() {
        automationViews.keys
            .filter { semanticID -> semanticID.startsWith(SEMANTIC_LUA_SCRIPT_PREFIX) }
            .forEach(automationViews::remove)
    }

    private fun commandSheetSearchSemanticID(): String =
        "$SEMANTIC_COMMAND_PREFIX$SEMANTIC_COMMAND_SEARCH"

    private fun commandSheetEntrySemanticID(entry: CommandSheetEntry): String {
        return when (entry) {
            is ManagePageCommand -> "$SEMANTIC_COMMAND_ENTRY_PREFIX$SEMANTIC_COMMAND_MANAGE_PAGE:${entry.page.id}"
            SettingsCommand -> "$SEMANTIC_COMMAND_ENTRY_PREFIX$SEMANTIC_COMMAND_SETTINGS"
            is SelectPageCommand -> "$SEMANTIC_COMMAND_ENTRY_PREFIX$SEMANTIC_COMMAND_SELECT_PAGE:${entry.page.id}"
            is LaunchableAppCommand -> "$SEMANTIC_COMMAND_ENTRY_PREFIX$SEMANTIC_COMMAND_APP:${entry.application.component.flattenToString()}"
        }
    }

    private fun pageMenuActionSemanticID(pageID: String, action: PageMenuAction): String {
        return "$SEMANTIC_PAGE_MENU_PREFIX$pageID$SEMANTIC_WIDGET_ACTION_SEPARATOR${action.semanticAction}"
    }

    private fun pageMenuCloseSemanticID(pageID: String): String {
        return "$SEMANTIC_PAGE_MENU_PREFIX$pageID$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_PAGE_MENU_CLOSE"
    }

    private fun pageRenameControlSemanticID(pageID: String, control: String): String {
        return "$SEMANTIC_PAGE_RENAME_PREFIX$pageID$SEMANTIC_WIDGET_ACTION_SEPARATOR$control"
    }

    private fun widgetLocksInputSemanticID(pageID: String, widgetID: String): String {
        return "$SEMANTIC_WIDGET_LOCKS_PREFIX$pageID$SEMANTIC_WIDGET_ACTION_SEPARATOR" +
            "$SEMANTIC_WIDGET_LOCKS_WIDGET$SEMANTIC_WIDGET_ACTION_SEPARATOR$widgetID"
    }

    private fun widgetLocksSaveSemanticID(pageID: String): String {
        return "$SEMANTIC_WIDGET_LOCKS_PREFIX$pageID$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_WIDGET_LOCKS_SAVE"
    }

    private fun commandAppLaunchSemanticID(application: DikcizLaunchableApp): String =
        "$SEMANTIC_COMMAND_ENTRY_PREFIX$SEMANTIC_COMMAND_APP:${application.component.flattenToString()}:$SEMANTIC_COMMAND_LAUNCH"

    private fun commandAppAddShortcutSemanticID(application: DikcizLaunchableApp): String =
        "$SEMANTIC_COMMAND_ENTRY_PREFIX$SEMANTIC_COMMAND_APP:${application.component.flattenToString()}:$SEMANTIC_COMMAND_ADD_SHORTCUT"

    /**
     * Publishes hidden-app labels/packages and the screen bounds of
     * registered views naming them, for accessibility-snapshot
     * redaction and display-screenshot masking. Refreshed on every
     * UI-rendered publish, which follows renders and dialog shows.
     */
    private fun publishHiddenAppProtection() {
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

    private fun publishAutomationUIRendered() {
        publishHiddenAppProtection()
        val selectedPage = homeConfiguration?.selectedPage() ?: return
        automationControlPlane.publish(
            EVENT_AUTOMATION_UI_RENDERED,
            mapOf(
                DikcizAutomationControlPlane.EVENT_FIELD_SCREEN to (
                    DikcizDeviceAccessActivity.current()?.let { DikcizDeviceAccessActivity.SCREEN } ?: VALUE_HOME_SCREEN
                ),
                DikcizAutomationControlPlane.EVENT_FIELD_SELECTED_PAGE_ID to selectedPage.id,
            ),
        )
    }

    private fun widgetSemanticID(widgetID: String): String = "$SEMANTIC_WIDGET_PREFIX$widgetID"

    private fun providerWidgetHostSemanticID(widgetID: String): String =
        "${widgetSemanticID(widgetID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_ACTION_PROVIDER"

    private fun providerWidgetDescendantSemanticID(
        widgetID: String,
        renderToken: Long,
        path: String,
    ): String =
        "${providerWidgetHostSemanticID(widgetID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR" +
            "$SEMANTIC_PROVIDER_RENDER_TOKEN_PREFIX$renderToken" +
            "$SEMANTIC_WIDGET_ACTION_SEPARATOR$path"

    private fun providerAutomationPath(parentPath: String, childIndex: Int): String {
        return if (parentPath.isEmpty()) {
            childIndex.toString()
        } else {
            "$parentPath$SEMANTIC_PROVIDER_PATH_SEPARATOR$childIndex"
        }
    }

    private fun scriptDashboardActionSemanticID(
        widgetID: String,
        scriptID: String,
        action: String,
    ): String = "${widgetSemanticID(widgetID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR" +
        "$SEMANTIC_ACTION_SCRIPT$SEMANTIC_WIDGET_ACTION_SEPARATOR$scriptID" +
        "$SEMANTIC_WIDGET_ACTION_SEPARATOR$action"

    private fun appSemanticID(widgetID: String): String =
        "${widgetSemanticID(widgetID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_ACTION_APP"

    private fun appGroupSemanticID(widgetID: String): String =
        "${widgetSemanticID(widgetID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_ACTION_APP_GROUP"

    private fun resizeSemanticID(widgetID: String): String =
        "${widgetSemanticID(widgetID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_ACTION_RESIZE"

    private fun htmlWidgetFitContentSemanticID(widgetID: String): String =
        "${widgetSemanticID(widgetID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_ACTION_FIT_CONTENT"

    private fun editSemanticID(widgetID: String): String =
        "${widgetSemanticID(widgetID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_ACTION_EDIT"

    private fun widgetEditorSemanticID(widgetID: String, control: String): String =
        "${widgetSemanticID(widgetID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_ACTION_EDITOR" +
            "$SEMANTIC_WIDGET_ACTION_SEPARATOR$control"

    private fun widgetEditorDisplayStyleSemanticID(
        widgetID: String,
        displayStyle: AppWidgetDisplayStyle,
    ): String = widgetEditorSemanticID(
        widgetID,
        "$SEMANTIC_EDITOR_DISPLAY_STYLE$SEMANTIC_WIDGET_ACTION_SEPARATOR${displayStyle.persistedValue}",
    )

    private fun widgetPickerSemanticID(pageID: String): String =
        "$SEMANTIC_PICKER_WIDGET_PREFIX$pageID"

    private fun htmlWidgetPackagePickerSemanticID(pageID: String): String =
        "${widgetPickerSemanticID(pageID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_PICKER_HTML_PACKAGE"

    private fun htmlWidgetPackageEntrySemanticID(pickerID: String, packageID: String): String =
        "$pickerID$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_PICKER_ENTRY" +
            "$SEMANTIC_WIDGET_ACTION_SEPARATOR$packageID"

    private fun htmlWidgetPackageLoadSemanticID(pickerID: String, packageID: String): String =
        "$pickerID$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_PICKER_LOAD" +
            "$SEMANTIC_WIDGET_ACTION_SEPARATOR$packageID"

    private fun appRetargetPickerSemanticID(widgetID: String): String =
        "$SEMANTIC_PICKER_RETARGET_PREFIX$widgetID"

    private fun pickerSearchSemanticID(pickerID: String): String =
        "$pickerID$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_PICKER_SEARCH"

    private fun pickerPageFullSemanticID(pickerID: String): String =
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

    private fun appearanceActionSemanticID(widgetID: String): String =
        "${widgetSemanticID(widgetID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_ACTION_APPEARANCE"

    private fun appearanceControlSemanticID(
        target: AppearanceEditorTarget,
        control: DikcizStyleEditorControl,
    ): String = "$SEMANTIC_APPEARANCE_PREFIX${target.semanticID}:${control.persistedValue}"

    private fun appearanceDialogActionSemanticID(
        target: AppearanceEditorTarget,
        action: String,
    ): String = "$SEMANTIC_APPEARANCE_PREFIX${target.semanticID}:$action"

    private fun resizeFillSemanticID(
        widgetID: String,
        axis: WidgetResizeFillAxis,
    ): String = "${widgetSemanticID(widgetID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR${axis.semanticAction}"

    private fun deleteSemanticID(widgetID: String): String =
        "${widgetSemanticID(widgetID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_ACTION_DELETE"

    private fun lockSemanticID(widgetID: String): String =
        "${widgetSemanticID(widgetID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_ACTION_LOCK"

    private fun moveHandleSemanticID(widgetID: String): String =
        "${widgetSemanticID(widgetID)}$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_ACTION_MOVE_HANDLE"

    private fun settingsGridSemanticID(setting: DikcizGridSetting): String =
        "$SEMANTIC_SETTINGS_GRID_PREFIX${setting.persistedValue}"

    private fun settingsPageTitleSemanticID(pageID: String): String =
        "$SEMANTIC_SETTINGS_PAGE_PREFIX$pageID$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_SETTINGS_PAGE_TITLE"

    private fun settingsAppearanceSemanticID(scope: AppearanceDefaultScope): String =
        "$SEMANTIC_SETTINGS_APPEARANCE_PREFIX${scope.semanticID}"

    private fun themeSemanticID(themeID: String): String = "$SEMANTIC_THEME_PREFIX$themeID"

    private fun luaScriptSemanticID(scriptID: String): String = "$SEMANTIC_LUA_SCRIPT_PREFIX$scriptID"

    private fun luaScriptArchiveSemanticID(archive: File): String =
        "$SEMANTIC_LUA_SCRIPT_ARCHIVE_PREFIX${archive.name}"

    private fun setWidgetMoveGestureZoneInteractive(widgetID: String, isInteractive: Boolean) {
        automationViews[moveHandleSemanticID(widgetID)]?.apply {
            isEnabled = isInteractive
            isClickable = isInteractive
            isLongClickable = isInteractive
        }
    }

    private fun boundedAutomationText(value: String?): String? {
        return value?.take(MAXIMUM_AUTOMATION_NODE_TEXT_CHARACTERS)
    }

    private fun automationFailure(message: String): DikcizAutomationRequestException {
        return DikcizAutomationRequestException(
            DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED,
            message,
        )
    }

    /**
     * A placement rejection as a typed control-plane failure. The code is the same finite
     * value the native UI and the diagnostics use, so both planes report one taxonomy.
     */
    private fun gridFailure(failure: DikcizGridFailure): DikcizAutomationRequestException {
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

    private fun selectPage(pageID: String): Boolean {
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
        if (destinationPageIndex == selectedPageIndex) {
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
            currentConfiguration.copy(selectedPageID = pageID)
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
        if (homeConfiguration?.homePageID == pageID) {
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
                configuration.copy(homePageID = pageID)
            }
        ) {
            return
        }
        dikcizLogger.info(
            EVENT_HOME_PAGE_CHANGED,
            mapOf(FIELD_HOME_PAGE_ID to pageID),
        )
    }

    private fun showPageMenu(page: HomePage) {
        dikcizLogger.debug(
            EVENT_PAGE_MENU_OPENED,
            mapOf(
                FIELD_SELECTED_PAGE_ID to page.id,
                FIELD_WIDGET_COUNT to page.widgets.size,
            ),
        )
        val actions = pageMenuActions(page)
        lateinit var dialog: AlertDialog
        val actionButtons = mutableMapOf<PageMenuAction, Button>()
        val actionList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
            PageMenuSection.entries.forEach { section ->
                val sectionActions = actions.filter { action -> action.section == section }
                if (sectionActions.isEmpty()) {
                    return@forEach
                }
                addView(createSettingsSectionHeading(getString(section.labelResourceID)))
                var moveRow: LinearLayout? = null
                sectionActions.forEachIndexed { index, action ->
                    val button = Button(this@DikcizHomeActivity).apply {
                        text = getString(action.labelResourceID)
                        contentDescription = text
                        isAllCaps = false
                        isEnabled = pageMenuActionEnabled(page, action)
                        setOnClickListener {
                            if (!pageMenuActionEnabled(page, action)) {
                                return@setOnClickListener
                            }
                            dialog.dismiss()
                            performPageMenuAction(page, action)
                        }
                    }
                    actionButtons[action] = button
                    if (action.moveDirection != null) {
                        if (index % 2 == 0) {
                            moveRow = LinearLayout(this@DikcizHomeActivity).also { addView(it) }
                        }
                        moveRow?.addView(button, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    } else {
                        addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                    }
                }
            }
        }
        dialog = DikcizDialogs.builder(this)
            .setTitle(getString(R.string.dikciz_page_menu_title, page.title, page.scriptPageAddress()))
            .setView(ScrollView(this).apply { addView(actionList) })
            .setNegativeButton(R.string.dikciz_dialog_cancel, null)
            .create()
        showActiveDialog(
            dialog,
            onShown = {
                actionButtons.forEach { (action, button) ->
                    registerAutomationView(pageMenuActionSemanticID(page.id, action), button)
                }
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.let { closeButton ->
                    registerAutomationView(pageMenuCloseSemanticID(page.id), closeButton)
                }
            },
            onDismiss = ::clearPageMenuAutomationViews,
        )
    }

    private fun performPageMenuAction(page: HomePage, action: PageMenuAction) {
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

    private fun pageMenuActions(page: HomePage): List<PageMenuAction> {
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

    private fun pageMenuActionEnabled(page: HomePage, action: PageMenuAction): Boolean {
        val direction = action.moveDirection
        if (direction != null) {
            return !page.locked && homeConfiguration?.adjacentPage(page, direction) != null
        }
        return action != PageMenuAction.SetHome || page.id != homeConfiguration?.homePageID
    }

    private fun showWidgetAppearanceDialog(widget: HomeWidget) {
        val target = AppearanceEditorTarget(
            semanticID = "widget:${widget.id}",
            scope = APPEARANCE_SCOPE_WIDGET,
            widgetID = widget.id,
        )
        showAppearanceDialog(
            target = target,
            title = getString(R.string.dikciz_appearance_widget_title, widget.title),
            initialStyle = widget.style ?: DikcizStyle(),
            onReset = {
                updateSelectedPage { page ->
                    page.replaceWidget(widget.id) { current -> current.withStyle(null) }
                }
            },
            onSave = { style ->
                updateSelectedPage { page ->
                    page.replaceWidget(widget.id) { current -> current.withStyle(style) }
                }
            },
        )
    }

    private fun showDefaultAppearanceDialog(scope: AppearanceDefaultScope, settingsBack: SettingsBack = SettingsBack.Clear) {
        val configuration = homeConfiguration ?: return
        val target = AppearanceEditorTarget(
            semanticID = "defaults:${scope.semanticID}",
            scope = "default_${scope.semanticID}",
        )
        showAppearanceDialog(
            target = target,
            title = getString(scope.titleResourceID),
            initialStyle = configuration.styleDefaults.styleFor(scope),
            onReset = {
                updateConfiguration { current ->
                    current.copy(
                        styleDefaults = current.styleDefaults.withStyle(
                            scope,
                            DikcizStyle(),
                        ),
                    )
                }
            },
            onSave = { style ->
                updateConfiguration { current ->
                    current.copy(styleDefaults = current.styleDefaults.withStyle(scope, style))
                }
            },
            settingsBack = settingsBack,
        )
    }

    private fun showAppearanceDialog(
        target: AppearanceEditorTarget,
        title: String,
        initialStyle: DikcizStyle,
        onReset: () -> Boolean,
        onSave: (DikcizStyle) -> Boolean,
        settingsBack: SettingsBack = SettingsBack.Clear,
    ) {
        val editor = DikcizStyleEditor(
            context = this,
            fontDirectory = File(
                homeConfigStore.configurationFile.parentFile,
                DikcizStyleCodec.FONT_DIRECTORY_NAME,
            ),
            typefaceForPreview = dikcizStyleRenderer::typefaceForPreview,
            style = initialStyle,
            standardPaddingPixels = standardPadding(),
        )
        val dialog = DikcizDialogs.builder(this)
            .setTitle(title)
            .setView(editor.view)
            .setNegativeButton(R.string.dikciz_dialog_cancel, null)
            .setNeutralButton(R.string.dikciz_appearance_reset, null)
            .setPositiveButton(R.string.dikciz_dialog_save, null)
            .create()
        dialog.setOnShowListener {
            editor.registerControls { control, view ->
                registerAutomationView(appearanceControlSemanticID(target, control), view)
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).apply {
                registerAutomationView(
                    appearanceDialogActionSemanticID(target, SEMANTIC_APPEARANCE_RESET),
                    this,
                )
                setOnClickListener {
                    val saved = withSettingsBackPreserved { onReset() }
                    if (!saved) {
                        return@setOnClickListener
                    }
                    dikcizLogger.info(EVENT_APPEARANCE_RESET, target.logFields())
                    if (settingsBack is SettingsBack.To) {
                        popSettingsBack()
                    } else {
                        dialog.dismiss()
                    }
                }
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).apply {
                registerAutomationView(
                    appearanceDialogActionSemanticID(target, SEMANTIC_APPEARANCE_SAVE),
                    this,
                )
                setOnClickListener {
                    val style = try {
                        editor.readStyle()
                    } catch (exception: DikcizStyleEditorInputException) {
                        dikcizLogger.warn(
                            EVENT_APPEARANCE_SAVE_REJECTED,
                            target.logFields() + (FIELD_ERROR_CLASS to exception::class.java.simpleName),
                        )
                        return@setOnClickListener
                    }
                    val saved = withSettingsBackPreserved { onSave(style) }
                    if (!saved) {
                        return@setOnClickListener
                    }
                    dikcizLogger.info(EVENT_APPEARANCE_SAVED, target.logFields())
                    if (settingsBack is SettingsBack.To) {
                        popSettingsBack()
                    } else {
                        dialog.dismiss()
                    }
                }
            }
            publishAutomationUIRendered()
        }
        dikcizLogger.info(EVENT_APPEARANCE_EDITOR_OPENED, target.logFields())
        showActiveDialog(dialog, settingsBack = settingsBack) {
            clearAppearanceAutomationViews()
            publishAutomationUIRendered()
        }
    }

    private fun clearAppearanceAutomationViews() {
        automationViews.keys
            .filter { semanticID -> semanticID.startsWith(SEMANTIC_APPEARANCE_PREFIX) }
            .forEach(automationViews::remove)
    }

    private fun DikcizStyleDefaults.styleFor(scope: AppearanceDefaultScope): DikcizStyle {
        return when (scope) {
            AppearanceDefaultScope.Widget -> widget
        }
    }

    private fun DikcizStyleDefaults.withStyle(
        scope: AppearanceDefaultScope,
        style: DikcizStyle,
    ): DikcizStyleDefaults {
        return when (scope) {
            AppearanceDefaultScope.Widget -> copy(widget = style)
        }
    }

    private fun showWidgetLocksDialog(page: HomePage) {
        val widgetLockInputs = linkedMapOf<String, Switch>()
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        }
        page.widgets.forEach { widget ->
            val input = Switch(this).apply {
                isChecked = widget.locked
                text = widgetReferenceLabel(page, widget)
                contentDescription = this@DikcizHomeActivity.getString(
                    R.string.dikciz_widget_lock_input_description,
                    widget.title,
                )
            }
            widgetLockInputs[widget.id] = input
            list.addView(input)
        }
        val scroll = ScrollView(this).apply { addView(list) }
        val dialog = DikcizDialogs.builder(this)
            .setTitle(R.string.dikciz_widget_locks_title)
            .setView(scroll)
            .setNegativeButton(R.string.dikciz_dialog_cancel, null)
            .setPositiveButton(R.string.dikciz_dialog_save, null)
            .create()
        showActiveDialog(
            dialog,
            onShown = {
                widgetLockInputs.forEach { (widgetID, input) ->
                    registerAutomationView(widgetLocksInputSemanticID(page.id, widgetID), input)
                }
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).apply {
                    registerAutomationView(widgetLocksSaveSemanticID(page.id), this)
                    setOnClickListener {
                        saveWidgetLocks(
                            page.id,
                            widgetLockInputs.mapValues { (_, input) -> input.isChecked },
                        )
                        dialog.dismiss()
                    }
                }
            },
            onDismiss = ::clearWidgetLocksAutomationViews,
        )
    }

    private fun showCommandSheet(page: HomePage) {
        val searchInput = EditText(this).apply {
            hint = getString(R.string.dikciz_command_sheet_search)
            contentDescription = getString(R.string.dikciz_command_sheet_search)
        }
        registerAutomationView(commandSheetSearchSemanticID(), searchInput)
        val entryContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
            addView(searchInput)
            addView(ScrollView(this@DikcizHomeActivity).apply {
                addView(entryContainer)
            })
        }
        val entries = commandSheetEntries(page)
        lateinit var dialog: AlertDialog
        fun selectEntry(entry: CommandSheetEntry) {
            dialog.dismiss()
            when (entry) {
                is ManagePageCommand -> showPageMenu(entry.page)
                SettingsCommand -> showSettingsDialog()
                is SelectPageCommand -> selectPage(entry.page.id)
                is LaunchableAppCommand -> showLaunchableAppActions(page, entry.application)
            }
        }
        fun renderEntries(query: String) {
            val matchingEntries = entries.filter { it.matches(query) }
            clearCommandSheetEntryAutomationViews()
            entryContainer.removeAllViews()
            if (matchingEntries.isEmpty()) {
                entryContainer.addView(TextView(this).apply {
                    text = getString(R.string.dikciz_command_sheet_no_results)
                    setTextColor(getColor(R.color.dikciz_muted_foreground))
                })
            } else {
                matchingEntries.forEach { entry ->
                    val label = entry.label(this@DikcizHomeActivity)
                    entryContainer.addView(Button(this).apply {
                        text = label
                        contentDescription = label
                        gravity = Gravity.START or Gravity.CENTER_VERTICAL
                        isAllCaps = false
                        entry.icon?.let { icon ->
                            setCompoundDrawablesRelative(
                                boundedCommandSheetIcon(icon),
                                null,
                                null,
                                null,
                            )
                            compoundDrawablePadding = densityPixels(COMMAND_SHEET_APP_ICON_GAP_DP)
                        }
                        setOnClickListener { selectEntry(entry) }
                        registerAutomationView(commandSheetEntrySemanticID(entry), this)
                    })
                }
            }
            dikcizLogger.debug(
                EVENT_COMMAND_SHEET_FILTERED,
                mapOf(FIELD_RESULT_COUNT to matchingEntries.size),
            )
            publishAutomationUIRendered()
        }
        dialog = DikcizDialogs.builder(this)
            .setTitle(R.string.dikciz_command_sheet_title)
            .setView(form)
            .setNegativeButton(R.string.dikciz_dialog_cancel, null)
            .create()
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(value: CharSequence?, start: Int, count: Int, after: Int) = Unit

            override fun onTextChanged(value: CharSequence?, start: Int, before: Int, count: Int) {
                renderEntries(value?.toString().orEmpty())
            }

            override fun afterTextChanged(value: Editable?) = Unit
        })
        renderEntries(EMPTY_QUERY)
        dikcizLogger.info(
            EVENT_COMMAND_SHEET_OPENED,
            mapOf(FIELD_ENTRY_COUNT to entries.size),
        )
        showActiveDialog(dialog) {
            clearCommandSheetAutomationViews()
            publishAutomationUIRendered()
        }
    }

    private fun boundedCommandSheetIcon(icon: Drawable): Drawable {
        val boundedIcon = icon.constantState?.newDrawable(resources)?.mutate() ?: icon.mutate()
        val iconSizePixels = densityPixels(COMMAND_SHEET_APP_ICON_SIZE_DP)
        boundedIcon.setBounds(NO_PADDING, NO_PADDING, iconSizePixels, iconSizePixels)
        return boundedIcon
    }

    private fun commandSheetEntries(page: HomePage): List<CommandSheetEntry> {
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
                launchableApps()
            } finally {
                synchronized(appCatalogueLock) {
                    if (cataloguePrewarmGeneration == generation) {
                        cataloguePrewarmGeneration = null
                    }
                }
            }
        }
    }

    private fun launchableApps(): List<DikcizLaunchableApp> {
        val generation = synchronized(appCatalogueLock) {
            cachedLaunchableApps?.let { return it }
            appCatalogueGeneration
        }
        val applications = try {
            DikcizAppCatalogue.load(packageManager, packageName).also { loaded ->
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

    private fun showLaunchableAppActions(
        page: HomePage,
        application: DikcizLaunchableApp,
    ) {
        val dialog = DikcizDialogs.builder(this)
            .setTitle(application.label)
            .setNegativeButton(R.string.dikciz_dialog_cancel, null)
            .setNeutralButton(R.string.dikciz_app_action_launch) { _, _ ->
                launchExplicitComponent(application.component)
            }
            .setPositiveButton(R.string.dikciz_app_action_add_shortcut) { _, _ ->
                addAppShortcut(page.id, application)
            }
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.let { launchButton ->
                registerAutomationView(commandAppLaunchSemanticID(application), launchButton)
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.let { addButton ->
                registerAutomationView(commandAppAddShortcutSemanticID(application), addButton)
            }
            publishAutomationUIRendered()
        }
        showActiveDialog(
            dialog,
            hiddenPackage = application.component.packageName,
        ) {
            clearCommandSheetAutomationViews()
            publishAutomationUIRendered()
        }
    }

    private fun addAppShortcut(pageID: String, application: DikcizLaunchableApp): Boolean {
        return addAppShortcut(
            target = WidgetInsertionTarget(pageID, pageWidgets(pageID).size),
            application = application,
        )
    }

    private fun addAppShortcutToSelectedPage(application: DikcizLaunchableApp): Boolean {
        val pageID = homeConfiguration?.selectedPage()?.id ?: return false
        return addAppShortcut(pageID, application)
    }

    private fun addAppShortcut(
        target: WidgetInsertionTarget,
        application: DikcizLaunchableApp,
    ): Boolean {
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
            cell = requestedCell(DikcizWidgetSpans.APP),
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

    private fun appShortcutComponent(application: DikcizLaunchableApp): String? {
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

    private fun registerAppDrawerAutomationViews() {
        registerAutomationView(SEMANTIC_DRAWER, appDrawer)
        registerAutomationView(SEMANTIC_DRAWER_SEARCH, appDrawer.searchInput)
        registerAutomationView(SEMANTIC_DRAWER_EMPTY, appDrawer.emptyStateView)
        registerAutomationView(SEMANTIC_DRAWER_CLOSE, appDrawer.closeButton)
    }

    private fun bindAppDrawer() {
        appDrawer.onCloseRequested = ::closeAppDrawer
        appDrawer.onLaunchRequested = { application ->
            if (appDrawer.currentQuery.isNotBlank()) {
                // Search-selection signal: package + day only, never
                // the query text.
                DikcizFrecencySignals.recordSearchSelection(
                    applicationContext, application.component.packageName,
                )
            }
            runAppActionFromUI(application, DikcizAppActionType.Launch)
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
                    emptyList(),
                    limit = 12,
                    includeKinds = DikcizSearchProviderKind.entries
                        .filter { it != DikcizSearchProviderKind.Apps }
                        .toSet(),
                    // Owner drawer: custom-action rows name the
                    // exact destination (anti-spoof, B2).
                    includePrivateDestinations = true,
                ).results
            }
        }
        appDrawer.onProviderResultRequested = { result, query ->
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
                        this, exception.message ?: "Blocked by policy",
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
                        launchExplicitComponent(component)
                }
                when (outcome.optString("outcome")) {
                    "launched" -> closeAppDrawer()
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
        appDrawer.onActionsRequested = ::showAppDrawerActions
        appDrawer.onRowBound = { application, row, actionsButton ->
            registerAutomationView(drawerAppSemanticID(application), row)
            registerAutomationView(drawerAppActionsSemanticID(application), actionsButton)
        }
        appDrawer.onResultsRendered = { resultCount ->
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
    private fun visibleChromeShortcuts(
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

    private fun configureLauncherControl() {
        val configuration = homeConfiguration
        if (configuration == null) {
            launcherControl.setControlsVisible(false)
            updateBottomChromeRowVisibility()
            return
        }
        val shortcuts = visibleChromeShortcuts(configuration)
        if (shortcuts != renderedChromeShortcuts ||
            launcherControl.buttons.size != shortcuts.size
        ) {
            renderedChromeShortcuts = shortcuts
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

    private fun chromeShortcutEntry(
        index: Int,
        shortcut: DikcizChromeShortcut,
    ): DikcizLauncherControlView.Entry {
        return when (shortcut.kind) {
            DikcizChromeShortcutKind.Action -> {
                val action = checkNotNull(shortcut.action)
                val (labelResourceID, iconResourceID, iconSizeDP, tintResourceID, semanticID) =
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
                    label = shortcut.label ?: getString(labelResourceID),
                    icon = chromeGlyphDrawable(
                        this,
                        iconResourceID,
                        densityPixels(iconSizeDP),
                        tintResourceID,
                    ),
                    semanticID = semanticID,
                ) {
                    when (action) {
                        DikcizChromeAction.AppDrawer -> openAppDrawer(DRAWER_SOURCE_CONTROL)
                        DikcizChromeAction.PageSearch -> showPageSearchSheet()
                        DikcizChromeAction.Assistant -> openAssistantApp()
                        DikcizChromeAction.LauncherControl -> showLauncherControlSheet()
                    }
                }
            }
            DikcizChromeShortcutKind.App -> {
                val component = checkNotNull(
                    ComponentName.unflattenFromString(checkNotNull(shortcut.component)),
                )
                DikcizLauncherControlView.Entry(
                    label = shortcut.label
                        ?: activityLabel(component)
                        ?: component.packageName,
                    icon = appIconCache.icon(component, densityPixels(CHROME_APP_ICON_SIZE_DP))
                        ?: appIconCache.packageIcon(
                            component.packageName,
                            densityPixels(CHROME_APP_ICON_SIZE_DP),
                        ),
                    semanticID = "$SEMANTIC_CHROME_APP_PREFIX$index:${component.flattenToShortString()}",
                ) {
                    launchExplicitComponent(component)
                }
            }
        }
    }

    private data class ChromeActionPresentation(
        val labelResourceID: Int,
        val iconResourceID: Int,
        val iconSizeDP: Int,
        val tintResourceID: Int,
        val semanticID: String,
    )

    private fun activityLabel(component: ComponentName): String? {
        return try {
            packageManager.getActivityInfo(component, NO_PACKAGE_FLAGS)
                .loadLabel(packageManager)
                .toString()
                .trim()
                .ifEmpty { null }
        } catch (exception: android.content.pm.PackageManager.NameNotFoundException) {
            null
        }
    }

    private fun registerChromeAutomationViews() {
        registeredChromeSemanticIDs.forEach(automationViews::remove)
        registeredChromeSemanticIDs.clear()
        val configuration = homeConfiguration ?: return
        visibleChromeShortcuts(configuration).forEachIndexed { index, shortcut ->
            val button = launcherControl.buttons.getOrNull(index) ?: return@forEachIndexed
            val semanticID = when (shortcut.kind) {
                DikcizChromeShortcutKind.Action -> when (shortcut.action) {
                    DikcizChromeAction.AppDrawer -> SEMANTIC_ANDROID_APPS
                    DikcizChromeAction.PageSearch -> SEMANTIC_PAGE_SEARCH
                    DikcizChromeAction.Assistant -> SEMANTIC_ASSISTANT
                    DikcizChromeAction.LauncherControl -> SEMANTIC_LAUNCHER_CONTROL
                    null -> return@forEachIndexed
                }
                DikcizChromeShortcutKind.App -> {
                    val component = shortcut.component
                        ?.let(ComponentName::unflattenFromString)
                        ?: return@forEachIndexed
                    "$SEMANTIC_CHROME_APP_PREFIX$index:${component.flattenToShortString()}"
                }
            }
            // A repeated built-in action keeps the first button's semantic
            // ID; later duplicates stay reachable by touch and accessibility.
            if (semanticID !in registeredChromeSemanticIDs) {
                registerAutomationView(semanticID, button)
                registeredChromeSemanticIDs += semanticID
            }
        }
    }

    /**
     * Publishes the dock row's screen bounds for screenshot masking
     * and dock long-press gesture gating in the accessibility layer. Hidden or
     * empty rows publish null; the layout listener republishes after
     * every layout pass, so bounds track rotation and entry changes.
     */
    private fun publishDockBounds() {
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

    private fun registerDockAutomationViews() {
        registeredDockSemanticIDs.forEach(automationViews::remove)
        registeredDockSemanticIDs.clear()
        publishDockBounds()
        if (dockView.entries.isEmpty()) {
            return
        }
        registerAutomationView(SEMANTIC_DOCK, dockView)
        registeredDockSemanticIDs += SEMANTIC_DOCK
        dockView.entries.forEachIndexed { index, entry ->
            val button = dockView.buttons.getOrNull(index) ?: return@forEachIndexed
            registerAutomationView(entry.semanticID, button)
            registeredDockSemanticIDs += entry.semanticID
        }
    }

    /**
     * Refreshes the native dock row from usage access on a worker thread.
     * Static mode and safe mode hide the row; missing usage access hides it
     * too rather than leaving an empty band. Usage samples stay in this
     * first-party path and are never exposed to placed widgets.
     */
    private fun refreshDock() {
        val configuration = homeConfiguration ?: return
        // Effective dock: profile over chrome.
        val chrome = DikcizProfiles.effectiveChrome(configuration)
        dockView.dockHeightDp = chrome.dockHeightDp
        dockView.dockShowLabels = chrome.dockShowLabels
        if (isSafeMode || chrome.dockMode == DikcizDockMode.Static) {
            dockRefreshGeneration += 1
            dockRefreshPending = false
            if (dockView.entries.isNotEmpty()) {
                dockView.setEntries(emptyList())
                registerDockAutomationViews()
            }
            return
        }
        // Coalesce: home return, package changes and configuration
        // reloads all request a refresh, and each one is a usage-event
        // scan. One scan in flight plus at most one queued re-run (with
        // the then-current configuration) replaces a queue of scans
        // whose results are all discarded but the last.
        if (dockRefreshInFlight) {
            dockRefreshPending = true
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
            } catch (exception: OutOfMemoryError) {
                null
            }
            mainHandler.post {
                dockRefreshInFlight = false
                val rerun = dockRefreshPending
                dockRefreshPending = false
                if (!isDestroyed && !isFinishing && result != null &&
                    generation == dockRefreshGeneration
                ) {
                    runCatching {
                        dockView.setEntries(result.first)
                        registerDockAutomationViews()
                        dikcizLogger.debug(
                            EVENT_DOCK_REFRESHED,
                            mapOf(
                                FIELD_ENTRY_COUNT to result.first.size,
                                FIELD_USAGE_AVAILABLE to result.second,
                            ),
                        )
                        publishAutomationUIRendered()
                    }
                }
                if (rerun && !isDestroyed && !isFinishing) {
                    refreshDock()
                }
            }
        }
    }

    private fun dockRefreshResult(
        chrome: DikcizChromeConfiguration,
    ): Pair<List<DikcizDockView.Entry>, Boolean> {
        val frecency = homeConfiguration?.frecency ?: DikcizFrecencyConfiguration()
        // Hidden and excluded packages never reach the dock, in
        // either dynamic mode. Frecency mode ranks with the T3 model
        // (configured weights/half-life/window, pins first); recents
        // keeps true last-foreground order over the same exclusions.
        val blocked = frecency.hiddenPackages + frecency.excludedPackages +
            packageName
        val rankedPackages: List<String>
        val usageAvailable: Boolean
        if (chrome.dockMode == DikcizDockMode.Frecency) {
            val applications = launchableApps().filter {
                it.component.packageName !in blocked
            }
            val (breakdowns, detailed) = frecencyBreakdowns(frecency, applications)
            usageAvailable = detailed.available
            // Pins render without usage; non-pins need a positive
            // score (score floor). See dockPackages.
            rankedPackages = DikcizFrecencyScoring.dockPackages(
                breakdowns, detailed.available,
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
                    count = chrome.dockCount + MAXIMUM_DOCK_CANDIDATE_OVERSCAN,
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
                        chrome.dockShowLabels,
                    )
                }.getOrNull()
            }
            .take(chrome.dockCount)
            .mapIndexed { index, entry ->
                entry.copy(semanticID = dikcizDockSemanticID(index))
            }
            .toList()
        return entries to usageAvailable
    }

    private fun dockEntry(
        packageName: String,
        dockHeightDp: Int,
        dockShowLabels: Boolean,
    ): DikcizDockView.Entry? {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName) ?: return null
        val component = launchIntent.component ?: return null
        val label = activityLabel(component) ?: try {
            packageManager.getApplicationLabel(
                packageManager.getApplicationInfo(packageName, NO_PACKAGE_FLAGS),
            ).toString().trim().ifEmpty { null }
        } catch (exception: RuntimeException) {
            null
        } ?: return null
        val application = DikcizLaunchableApp(label = label, component = component)
        return DikcizDockView.Entry(
            key = component.flattenToString(),
            label = label,
            icon = appIconCache.icon(
                component,
                densityPixels(
                    DikcizDockView.iconSizeDp(
                        dockHeightDp, dockShowLabels,
                    ),
                ),
            ) ?: appIconCache.packageIcon(
                packageName,
                densityPixels(
                    DikcizDockView.iconSizeDp(
                        dockHeightDp, dockShowLabels,
                    ),
                ),
            ),
            // Placeholder; refreshDock assigns the opaque slot index once
            // filtering settles which entries actually render.
            semanticID = SEMANTIC_DOCK,
            onSelected = { launchExplicitComponent(component) },
            onLongPressed = { showAppDrawerActions(application) },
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
        var startInWidgetEdgeStrip = false
        if (::widgetContainer.isInitialized) {
            for (index in 0 until widgetContainer.childCount) {
                val child = widgetContainer.getChildAt(index)
                if (child.visibility == View.VISIBLE &&
                    contains(child)
                ) {
                    startOnWidget = true
                    val htmlView = child.findHtmlWidgetView()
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
            startOnDock = ::dockView.isInitialized && contains(dockView),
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
            startOnScrollableWidget = scrollDeclaration != null,
            widgetCanScrollUp =
                scrollDeclaration?.canScrollUp == true,
            widgetCanScrollDown =
                scrollDeclaration?.canScrollDown == true,
            startInWidgetEdgeStrip = startInWidgetEdgeStrip,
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
            DikcizGestureActionKind.RunScript -> "automationTrigger"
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
                        action.scriptId?.let { put("scriptId", it) }
                        action.component?.let { put("component", it) }
                    },
                    safeMode = isSafeMode,
                    executionId = gestureExecutionId,
                )
            } catch (exception: DikcizAutomationRequestException) {
                Toast.makeText(
                    this, exception.message ?: "Blocked by policy",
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
            DikcizGestureActionKind.RunScript -> {
                val scriptId = action.scriptId ?: return
                // Revalidated at fire time: enabled, manual
                // subscription + policy, and activation-pinned.
                val script = configuration.scripts
                    .firstOrNull { it.id == scriptId }
                val automationScript = configuration.automation.scripts
                    .firstOrNull { it.scriptID == scriptId }
                val policy = automationScript?.let {
                    configuration.automation.policy(it.policyID)
                }
                val allowed = script?.enabled == true &&
                    automationScript?.enabled == true &&
                    automationScript.subscriptions.any {
                        it.event == DikcizAutomationEventType.Manual
                    } &&
                    policy?.enabled == true &&
                    DikcizAutomationCapability.ManualTrigger in
                    policy.capabilities &&
                    DikcizActivationPins.isScriptActive(
                        applicationContext, configuration, scriptId,
                    )
                if (allowed) {
                    DikcizAutomationEventBus.enqueueManualTrigger(
                        applicationContext, scriptId,
                    )
                } else {
                    Toast.makeText(
                        this, "Script unavailable or not activated",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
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
    private fun panelDialogBuilder(): AlertDialog.Builder {
        return DikcizDialogs.builder(this)
    }

    private fun createPanelColumn(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), NO_PADDING, standardPadding(), standardPadding())
        }
    }

    private fun createPanelSubtitle(value: String): TextView {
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

    private fun createPanelRouteButton(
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

    private fun panelRouteLayoutParameters(): LinearLayout.LayoutParams {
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
    private fun createSettingsSectionHeading(title: String): TextView {
        return TextView(this).apply {
            text = title
            contentDescription = title
            setTextColor(getColor(R.color.dikciz_muted_foreground))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            textSize = PANEL_ROUTE_TEXT_SIZE_SP
            setPadding(
                NO_PADDING,
                densityPixels(SETTINGS_HEADING_TOP_PADDING_DP),
                NO_PADDING,
                densityPixels(SETTINGS_HEADING_BOTTOM_PADDING_DP),
            )
            ViewCompat.setAccessibilityHeading(this, true)
        }
    }

    /**
     * One settings navigation row: title, optional status/subtitle
     * line, and a chevron, on the panel-route surface. It stays a
     * plain [Button] so its semantic class and label are unchanged;
     * the caller registers its automation ID and click action.
     * [contentDescription] defaults to title plus subtitle.
     */
    private fun createSettingsNavRow(
        title: String,
        subtitle: String? = null,
        contentDescription: String? = null,
        onSelected: () -> Unit,
    ): Button {
        return Button(this).apply {
            background = getDrawable(R.drawable.dikciz_panel_route)
            setTag(R.id.dikciz_preserve_background, true)
            compoundDrawablePadding = densityPixels(PANEL_ROUTE_ICON_GAP_DP)
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            isAllCaps = false
            minHeight = densityPixels(PANEL_ROUTE_HEIGHT_DP)
            minimumHeight = densityPixels(PANEL_ROUTE_HEIGHT_DP)
            setCompoundDrawablesRelativeWithIntrinsicBounds(
                NO_DRAWABLE,
                NO_DRAWABLE,
                R.drawable.dikciz_icon_chevron,
                NO_DRAWABLE,
            )
            setPadding(
                densityPixels(PANEL_ROUTE_HORIZONTAL_PADDING_DP),
                densityPixels(SETTINGS_NAV_ROW_VERTICAL_PADDING_DP),
                densityPixels(PANEL_ROUTE_HORIZONTAL_PADDING_DP),
                densityPixels(SETTINGS_NAV_ROW_VERTICAL_PADDING_DP),
            )
            setTextColor(getColor(R.color.dikciz_foreground))
            text = if (subtitle.isNullOrBlank()) {
                title
            } else {
                SpannableString("$title\n$subtitle").apply {
                    setSpan(
                        RelativeSizeSpan(SETTINGS_NAV_SUBTITLE_SCALE),
                        title.length + 1,
                        length,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                    )
                    setSpan(
                        ForegroundColorSpan(
                            getColor(R.color.dikciz_muted_foreground),
                        ),
                        title.length + 1,
                        length,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                    )
                }
            }
            textSize = PANEL_ROUTE_TEXT_SIZE_SP
            this.contentDescription = contentDescription
                ?: listOfNotNull(title, subtitle).joinToString(". ")
            setOnClickListener { onSelected() }
        }
    }

    private fun showLauncherControlSheet() {
        val page = homeConfiguration?.selectedPage() ?: return
        lateinit var dialog: AlertDialog
        val actionButtons = mutableMapOf<DikcizLauncherControlAction, Button>()
        val actionList = createPanelColumn().apply {
            // The sheet is where the selected page gets named. The home screen itself
            // carries page position through the indicator rails, not through a label.
            addView(
                createPanelSubtitle(
                    getString(R.string.dikciz_page_menu_title, page.title, page.scriptPageAddress()),
                ),
            )
            // Version is a label, not a button: it was a disabled
            // neutral button, which read as a tappable action.
            addView(
                TextView(this@DikcizHomeActivity).apply {
                    text = "v" + BuildConfig.VERSION_NAME
                    contentDescription = "Frecency version " + BuildConfig.VERSION_NAME
                    setTextColor(getColor(R.color.dikciz_muted_foreground))
                    registerAutomationView("launcher:controls:version", this)
                },
            )
            DikcizLauncherControlAction.entries.forEach { action ->
                val button = createPanelRouteButton(
                    label = getString(action.labelResourceID),
                    iconResourceID = action.iconResourceID,
                    isDestructive = false,
                ) {
                    dialog.dismiss()
                    performLauncherControlAction(page, action)
                }
                actionButtons[action] = button
                addView(button, panelRouteLayoutParameters())
            }
        }
        dialog = panelDialogBuilder()
            .setTitle(R.string.dikciz_launcher_control_title)
            .setView(ScrollView(this).apply { addView(actionList) })
            .setNegativeButton(R.string.dikciz_dialog_close, null)
            .create()
        dikcizLogger.info(EVENT_LAUNCHER_CONTROL_OPENED, mapOf(FIELD_SELECTED_PAGE_ID to page.id))
        showActiveDialog(
            dialog,
            onShown = {
                actionButtons.forEach { (action, button) ->
                    registerAutomationView(launcherControlActionSemanticID(action), button)
                }
                publishAutomationUIRendered()
            },
            onDismiss = {
                clearLauncherControlAutomationViews()
                publishAutomationUIRendered()
            },
        )
    }

    /**
     * Opens the page jump list. Pages are addressed by their `1H1V` coordinate everywhere
     * else in the product, so the name a page carries needs one place where it is the way
     * in. Matching accepts either half of the printed entry, the name or the address.
     */
    private fun showPageSearchSheet() {
        val configuration = homeConfiguration ?: return
        val emptyNotice = createPanelSubtitle(getString(R.string.dikciz_page_search_empty))
        val queryInput = EditText(this).apply {
            hint = getString(R.string.dikciz_page_search_query)
            contentDescription = getString(R.string.dikciz_page_search_query)
        }
        val resultContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
            addView(queryInput)
            addView(ScrollView(this@DikcizHomeActivity).apply { addView(resultContainer) })
        }
        lateinit var dialog: AlertDialog
        fun renderResults(query: String) {
            clearPageSearchAutomationViews()
            registerAutomationView(SEMANTIC_PAGE_SEARCH_QUERY, queryInput)
            resultContainer.removeAllViews()
            val matchingPages = homeConfiguration?.pages.orEmpty().filter { page ->
                pageMatchesSearch(page, query)
            }
            if (matchingPages.isEmpty()) {
                resultContainer.addView(emptyNotice)
                registerAutomationView(SEMANTIC_PAGE_SEARCH_EMPTY, emptyNotice)
                return
            }
            matchingPages.forEach { page ->
                val button = createPanelRouteButton(
                    label = getString(
                        R.string.dikciz_page_search_entry,
                        page.title,
                        page.scriptPageAddress(),
                    ),
                    iconResourceID = R.drawable.dikciz_icon_route_page,
                    isDestructive = false,
                ) {
                    dialog.dismiss()
                    selectPage(page.id)
                }
                resultContainer.addView(button, panelRouteLayoutParameters())
                registerAutomationView(pageSearchEntrySemanticID(page.id), button)
            }
        }
        dialog = panelDialogBuilder()
            .setTitle(R.string.dikciz_page_search_title)
            .setView(form)
            .setNegativeButton(R.string.dikciz_dialog_close, null)
            .create()
        queryInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(value: CharSequence?, start: Int, count: Int, after: Int) = Unit

            override fun onTextChanged(value: CharSequence?, start: Int, before: Int, count: Int) {
                renderResults(value?.toString().orEmpty())
                publishAutomationUIRendered()
            }

            override fun afterTextChanged(value: Editable?) = Unit
        })
        dikcizLogger.info(
            EVENT_PAGE_SEARCH_OPENED,
            mapOf(FIELD_PAGE_COUNT to configuration.pages.size),
        )
        showActiveDialog(
            dialog,
            onShown = { renderResults(EMPTY_QUERY) },
            onDismiss = {
                clearPageSearchAutomationViews()
                publishAutomationUIRendered()
            },
        )
    }

    private fun pageMatchesSearch(page: HomePage, query: String): Boolean {
        val trimmedQuery = query.trim()
        if (trimmedQuery.isEmpty()) {
            return true
        }
        return page.title.contains(trimmedQuery, ignoreCase = true) ||
            page.scriptPageAddress().contains(trimmedQuery, ignoreCase = true)
    }

    private fun pageSearchEntrySemanticID(pageID: String): String =
        "$SEMANTIC_PAGE_SEARCH_PAGE_PREFIX$pageID"

    private fun clearPageSearchAutomationViews() {
        automationViews.keys.removeAll { key -> key.startsWith(SEMANTIC_PAGE_SEARCH_PREFIX) }
    }

    private fun performLauncherControlAction(
        page: HomePage,
        action: DikcizLauncherControlAction,
    ) {
        dikcizLogger.info(
            EVENT_LAUNCHER_CONTROL_ACTION,
            mapOf(FIELD_ACTION to action.semanticAction),
        )
        when (action) {
            DikcizLauncherControlAction.AppDrawer -> openAppDrawer(DRAWER_SOURCE_CONTROL)
            DikcizLauncherControlAction.AutomationDebugger -> startActivity(Intent(this, DikcizOperationsActivity::class.java).putExtra("section", "history"))
            DikcizLauncherControlAction.AssistantLibrary -> startActivity(Intent(this, DikcizOperationsActivity::class.java).putExtra("section", "library"))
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
        dockExecutor.execute {
            val (scores, pins) = runCatching { frecencyScoresByPackage() }
                .getOrElse { emptyMap<String, Double>() to emptyMap() }
            mainHandler.post {
                if (appDrawer.isOpen) {
                    // Setting scores re-applies the current query.
                    appDrawer.frecencyPins = pins
                    appDrawer.frecencyScores = scores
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

    private fun showAppDrawerActions(application: DikcizLaunchableApp) {
        lateinit var dialog: AlertDialog
        val actionButtons = mutableMapOf<DikcizAppActionType, Button>()
        val actionList = createPanelColumn().apply {
            addView(
                createPanelSubtitle(
                    getString(
                        R.string.dikciz_app_action_subtitle,
                        application.component.packageName,
                    ),
                ),
            )
            DikcizAppActionType.entries.forEach { action ->
                val button = createPanelRouteButton(
                    label = getString(action.labelResourceID),
                    iconResourceID = NO_DRAWABLE,
                    isDestructive = action.isDestructive,
                ) {
                    dialog.dismiss()
                    beginAppAction(application, action)
                }
                actionButtons[action] = button
                addView(button, panelRouteLayoutParameters())
            }
            val isHidden = application.component.packageName in
                (homeConfiguration?.frecency?.hiddenPackages ?: emptySet())
            addView(
                createPanelRouteButton(
                    label = getString(
                        if (isHidden) R.string.dikciz_unhide_app
                        else R.string.dikciz_hide_app,
                    ),
                    iconResourceID = NO_DRAWABLE,
                    isDestructive = false,
                ) {
                    dialog.dismiss()
                    setAppHidden(application, !isHidden)
                }.also { button ->
                    registerAutomationView(SEMANTIC_APP_HIDE_TOGGLE, button)
                },
                panelRouteLayoutParameters(),
            )
        }
        dialog = panelDialogBuilder()
            .setTitle(getString(R.string.dikciz_app_action_title, application.label))
            .setView(ScrollView(this).apply { addView(actionList) })
            .setNegativeButton(R.string.dikciz_dialog_cancel, null)
            .create()
        showActiveDialog(
            dialog,
            hiddenPackage = application.component.packageName,
            onShown = {
                actionButtons.forEach { (action, button) ->
                    registerAutomationView(appActionSemanticID(action), button)
                }
                publishAutomationUIRendered()
            },
            onDismiss = {
                clearAppActionAutomationViews()
                publishAutomationUIRendered()
            },
        )
    }

    private fun setAppHidden(application: DikcizLaunchableApp, hidden: Boolean) {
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
        refreshDock()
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

    private fun showHiddenAppsDialog(settingsBack: SettingsBack = SettingsBack.Clear) {
        val configuration = homeConfiguration ?: return
        val hidden = configuration.frecency.hidden
        val launchable = launchableApps().associateBy { it.component.packageName }
        val column = createPanelColumn().apply {
            if (hidden.isEmpty()) {
                addView(createPanelSubtitle(
                    getString(R.string.dikciz_no_hidden_apps),
                ))
            }
            hidden.forEachIndexed { index, packageName ->
                val label = launchable[packageName]?.label ?: packageName
                addView(
                    createPanelRouteButton(
                        label = getString(R.string.dikciz_unhide_named, label),
                        iconResourceID = NO_DRAWABLE,
                        isDestructive = false,
                    ) {
                        val application = launchable[packageName]
                        withSettingsBackPreserved {
                        if (application != null) {
                            setAppHidden(application, false)
                        } else {
                            updateConfiguration { current ->
                                current.copy(
                                    frecency = current.frecency.copy(
                                        hidden = current.frecency.hidden -
                                            packageName,
                                    ),
                                )
                            }
                            configureLauncherControl()
                            refreshDock()
                        }
                        }
                        showHiddenAppsDialog(settingsBack = SettingsBack.Keep)
                    }.also { button ->
                        // Index-based ID: the package name must not
                        // ride the semantic ID into a scoped snapshot.
                        registerAutomationView(
                            "$SEMANTIC_HIDDEN_APP_UNHIDE_PREFIX$index", button,
                        )
                    },
                    panelRouteLayoutParameters(),
                )
            }
        }
        val dialog = panelDialogBuilder()
            .setTitle(getString(R.string.dikciz_hidden_apps))
            .setView(ScrollView(this).apply { addView(column) })
            .setNegativeButton(R.string.dikciz_dialog_cancel, null)
            .create()
        showActiveDialog(dialog, settingsBack = settingsBack) { publishAutomationUIRendered() }
    }

    private fun beginAppAction(
        application: DikcizLaunchableApp,
        action: DikcizAppActionType,
    ) {
        if (action == DikcizAppActionType.ForceStop && !appActionRunner.isRootAvailable()) {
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
    private fun showForceStopRootRequirement(application: DikcizLaunchableApp) {
        dikcizLogger.warn(
            EVENT_APP_ACTION_ROOT_REQUIRED,
            mapOf(FIELD_COMPONENT_PACKAGE to application.component.packageName),
        )
        val dialog = panelDialogBuilder()
            .setTitle(getString(R.string.dikciz_app_action_title, application.label))
            .setMessage(R.string.dikciz_app_action_force_stop_root_required)
            .setNegativeButton(R.string.dikciz_dialog_close, null)
            .setPositiveButton(R.string.dikciz_app_action_force_stop_open_app_info) { _, _ ->
                runAppActionFromUI(application, DikcizAppActionType.AppInfo)
            }
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.let { appInfoButton ->
                registerAutomationView(SEMANTIC_APP_ACTION_ROOT_APP_INFO, appInfoButton)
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

    private fun runAppActionFromUI(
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

    private fun launcherControlActionSemanticID(action: DikcizLauncherControlAction): String =
        "$SEMANTIC_LAUNCHER_CONTROL_PREFIX${action.semanticAction}"

    private fun appGroupMemberSemanticID(widgetID: String, component: String): String =
        "${appGroupSemanticID(widgetID)}$SEMANTIC_APP_GROUP_MEMBER_SEPARATOR$component"

    private fun appActionSemanticID(action: DikcizAppActionType): String =
        "$SEMANTIC_APP_ACTION_PREFIX${action.semanticAction}"

    private fun drawerAppSemanticID(application: DikcizLaunchableApp): String =
        "$SEMANTIC_DRAWER_APP_PREFIX${application.component.flattenToString()}"

    private fun drawerAppActionsSemanticID(application: DikcizLaunchableApp): String =
        "$SEMANTIC_DRAWER_APP_ACTIONS_PREFIX${application.component.flattenToString()}"

    private fun moveSemanticID(widgetID: String): String =
        "$SEMANTIC_WIDGET_PREFIX$widgetID$SEMANTIC_WIDGET_ACTION_SEPARATOR$SEMANTIC_ACTION_MOVE"

    private fun clearLauncherControlAutomationViews() {
        automationViews.keys.removeAll { key -> key.startsWith(SEMANTIC_LAUNCHER_CONTROL_PREFIX) }
    }

    private fun clearAppActionAutomationViews() {
        automationViews.keys.removeAll { key -> key.startsWith(SEMANTIC_APP_ACTION_PREFIX) }
    }

    private fun clearAppDrawerAutomationViews() {
        automationViews.keys.removeAll { key -> key.startsWith(SEMANTIC_DRAWER) }
    }

    private fun clearAppDrawerRowAutomationViews() {
        automationViews.keys.removeAll { key ->
            key.startsWith(SEMANTIC_DRAWER_APP_PREFIX) ||
                key.startsWith(SEMANTIC_DRAWER_APP_ACTIONS_PREFIX)
        }
    }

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

    private fun pageInsertionTargetForSemanticID(semanticID: String): PageInsertionTarget? {
        return PageNavigationAxis.entries.firstNotNullOfOrNull { axis ->
            PageInsertionSide.entries.firstOrNull { side ->
                semanticID == pageIndicatorEdgeSemanticID(axis, side)
            }?.let { side -> PageInsertionTarget(axis, side) }
        }
    }

    private fun showRenamePageDialog(page: HomePage) {
        val titleInput = EditText(this).apply {
            hint = getString(R.string.dikciz_dialog_title_hint)
            contentDescription = getString(
                R.string.dikciz_settings_page_name_for,
                page.title,
                page.scriptPageAddress(),
            )
            setText(page.title)
            setSelectAllOnFocus(true)
        }
        val dialog = DikcizDialogs.builder(this)
            .setTitle(R.string.dikciz_dialog_rename)
            .setView(titleInput)
            .setNegativeButton(R.string.dikciz_dialog_cancel, null)
            .setPositiveButton(R.string.dikciz_dialog_save, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val title = titleInput.text.toString().trim()
                if (title.isBlank()) {
                    titleInput.error = getString(R.string.dikciz_page_title_blank)
                    titleInput.requestFocus()
                    return@setOnClickListener
                }
                if (updateConfiguration { configuration ->
                        configuration.replacePage(page.id) { currentPage ->
                            currentPage.copy(title = title)
                        }
                    }
                ) {
                    dikcizLogger.info(EVENT_PAGE_RENAMED)
                }
                dialog.dismiss()
            }
        }
        showActiveDialog(
            dialog,
            onShown = {
                clearPageRenameAutomationViews()
                registerAutomationView(
                    pageRenameControlSemanticID(page.id, SEMANTIC_PAGE_RENAME_TITLE),
                    titleInput,
                )
                registerAutomationView(
                    pageRenameControlSemanticID(page.id, SEMANTIC_PAGE_RENAME_SAVE),
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE),
                )
            },
            onDismiss = ::clearPageRenameAutomationViews,
        )
    }

    private fun showGettingStarted(settingsBack: SettingsBack = SettingsBack.Clear) {
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), NO_PADDING, standardPadding(), standardPadding())
        }
        val controls = linkedMapOf<String, View>()
        fun step(number: Int, title: String, detail: String, actionTitle: String, action: () -> Unit) {
            form.addView(createSettingsSectionHeading("$number. $title"))
            form.addView(TextView(this).apply { text = detail; textSize = 14f; setPadding(0, 0, 0, standardPadding() / 2) })
            form.addView(Button(this).apply {
                text = actionTitle; contentDescription = actionTitle
                setOnClickListener { action() }
                controls["getting-started:step:" + number] = this
            })
        }
        step(1, "Choose phone access", "Grant only what you want to use. Android keeps control of every permission. The setup screen resumes after system settings.",
            "Review Android access", ::showFullDeviceAccessSetup)
        step(2, "Make this home yours", "Long press a widget to edit its whole HTML, CSS, JavaScript and state. Templates create independent copies.",
            "Browse widget templates") {
            homeConfiguration?.selectedPage()?.let { page -> showWidgetPicker(page, page.widgets.size) }
        }
        step(3, "Open your assistant", "The assistant button opens the Muse app. Assistant skills, agents and rules stay in the library for external agents to read.",
            "Open Muse") {
            activeDialog?.dismiss()
            openAssistantApp()
        }
        step(4, "Choose remote access", "Listeners start on this phone only. To connect over Wi-Fi or Tailscale, configure the listen address and protect remote access with named tokens.",
            "Configure remote control") {
            showAutomationSettings(SettingsBack.To(settingsReopen(::showGettingStarted)))
        }
        val dialog = DikcizDialogs.builder(this).setTitle("Getting started")
            .setView(ScrollView(this).apply { addView(form) }).setNegativeButton("Done", null).create()
        showActiveDialog(dialog, settingsBack = settingsBack) {
            controls.forEach { (id, view) -> registerAutomationView(id, view) }
            registerDialogCloseAutomationView(dialog)
            publishAutomationUIRendered()
        }
    }

    private fun showSettingsDialog(settingsBack: SettingsBack = SettingsBack.Clear) {
        val configuration = homeConfiguration ?: return
        if (isSafeMode) {
            showResetConfirmation(settingsBack)
            return
        }
        val titleInputs = linkedMapOf<String, EditText>()
        val gridInputs = linkedMapOf<DikcizGridSetting, EditText>()
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
            addView(
                createSettingsNavRow(
                    title = getString(R.string.dikciz_settings_getting_started),
                    subtitle = getString(
                        R.string.dikciz_settings_getting_started_subtitle,
                    ),
                    contentDescription = "Getting started with Frecency",
                ) {
                    showGettingStarted(
                        SettingsBack.To(settingsReopen(::showSettingsDialog)),
                    )
                }.also { registerAutomationView("settings:getting-started", it) },
                panelRouteLayoutParameters(),
            )
            // Diagnostics is top-level: it is the first stop when
            // something is wrong, not buried under Logging.
            addView(
                createSettingsNavRow(
                    title = getString(R.string.dikciz_diagnostics_button),
                    subtitle = getString(
                        R.string.dikciz_settings_diagnostics_subtitle,
                    ),
                    contentDescription = getString(
                        R.string.dikciz_diagnostics_button,
                    ),
                ) {
                    showDiagnosticsSettings(
                        SettingsBack.To(settingsReopen(::showSettingsDialog)),
                    )
                }.also { registerAutomationView("settings:diagnostics", it) },
                panelRouteLayoutParameters(),
            )
            addView(createSettingsSectionHeading(getString(R.string.dikciz_settings_appearance)))
            AppearanceDefaultScope.entries.forEach { scope ->
                addView(
                    createSettingsNavRow(
                        title = getString(scope.titleResourceID),
                        contentDescription = getString(scope.titleResourceID),
                    ) {
                        showDefaultAppearanceDialog(
                            scope,
                            SettingsBack.To(settingsReopen(::showSettingsDialog)),
                        )
                    }.also {
                        registerAutomationView(settingsAppearanceSemanticID(scope), it)
                    },
                    panelRouteLayoutParameters(),
                )
            }
            addView(createSettingsSectionHeading(getString(R.string.dikciz_settings_themes)))
            addView(
                createSettingsNavRow(
                    title = getString(
                        R.string.dikciz_settings_themes_button,
                        themeSelectionDescription(configuration),
                    ),
                    contentDescription = getString(
                        R.string.dikciz_settings_themes_button,
                        themeSelectionDescription(configuration),
                    ),
                ) {
                    showThemePicker(
                        SettingsBack.To(settingsReopen(::showSettingsDialog)),
                    )
                }.also { registerAutomationView(SEMANTIC_SETTINGS_THEMES, it) },
                panelRouteLayoutParameters(),
            )
            addView(createSettingsSectionHeading(getString(R.string.dikciz_settings_scripts)))
            addView(
                createSettingsNavRow(
                    title = getString(R.string.dikciz_settings_scripts_button),
                    contentDescription = getString(
                        R.string.dikciz_settings_scripts_button,
                    ),
                ) {
                    showLuaScriptManager(
                        SettingsBack.To(settingsReopen(::showSettingsDialog)),
                    )
                }.also { registerAutomationView(SEMANTIC_SETTINGS_SCRIPTS, it) },
                panelRouteLayoutParameters(),
            )
            addView(
                createSettingsNavRow(
                    title = getString(R.string.dikciz_settings_backup),
                    subtitle = getString(
                        R.string.dikciz_settings_backup_subtitle,
                    ),
                    contentDescription = "Encrypted backup and restore",
                ) {
                    var firstBackupDialog = true
                    DikcizBackupSettings(this@DikcizHomeActivity) { backupDialog, views ->
                        backupDialog.setOnShowListener {
                            views().forEach { (id, view) -> registerAutomationView(id, view) }
                            registerDialogCloseAutomationView(backupDialog)
                            publishAutomationUIRendered()
                        }
                        showActiveDialog(
                            backupDialog,
                            settingsBack = if (firstBackupDialog) {
                                SettingsBack.To(settingsReopen(::showSettingsDialog))
                            } else {
                                SettingsBack.Keep
                            },
                        ) { publishAutomationUIRendered() }
                        firstBackupDialog = false
                    }.show()
                }.also { registerAutomationView("settings:backups", it) },
                panelRouteLayoutParameters(),
            )
            addView(
                createSettingsNavRow(
                    title = getString(R.string.dikciz_settings_operations),
                    subtitle = getString(
                        R.string.dikciz_settings_operations_subtitle,
                    ),
                    contentDescription = "Activity history and resource usage",
                ) {
                    startActivity(
                        Intent(
                            this@DikcizHomeActivity,
                            DikcizOperationsActivity::class.java,
                        ),
                    )
                }.also { registerAutomationView("settings:operations", it) },
                panelRouteLayoutParameters(),
            )
            addView(createSettingsSectionHeading(getString(R.string.dikciz_settings_logging)))
            addView(
                createSettingsNavRow(
                    title = getString(R.string.dikciz_settings_logging_button),
                    contentDescription = getString(R.string.dikciz_settings_logging_button),
                ) { showLoggingSettings(SettingsBack.To(settingsReopen(::showSettingsDialog))) }
                    .also { registerAutomationView(SEMANTIC_SETTINGS_LOGGING, it) },
                panelRouteLayoutParameters(),
            )
            addView(
                createSettingsNavRow(
                    title = getString(R.string.dikciz_settings_script_logs_button),
                    contentDescription = getString(R.string.dikciz_settings_script_logs_button),
                ) { showScriptLogViewer(settingsBack = SettingsBack.To(settingsReopen(::showSettingsDialog))) }
                    .also { registerAutomationView(SEMANTIC_SETTINGS_SCRIPT_LOGS, it) },
                panelRouteLayoutParameters(),
            )
            addView(createSettingsSectionHeading(getString(R.string.dikciz_settings_automation)))
            addView(
                createSettingsNavRow(
                    title = getString(R.string.dikciz_settings_automation_button),
                    contentDescription = getString(R.string.dikciz_settings_automation_button),
                ) { showAutomationSettings(SettingsBack.To(settingsReopen(::showSettingsDialog))) }
                    .also { registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION, it) },
                panelRouteLayoutParameters(),
            )
            addView(createSettingsSectionHeading(getString(R.string.dikciz_hidden_apps)))
            addView(
                createSettingsNavRow(
                    title = getString(
                        R.string.dikciz_hidden_apps_button,
                        configuration.frecency.hidden.size,
                    ),
                    contentDescription = getString(
                        R.string.dikciz_hidden_apps_button,
                        configuration.frecency.hidden.size,
                    ),
                ) {
                    showHiddenAppsDialog(
                        SettingsBack.To(settingsReopen(::showSettingsDialog)),
                    )
                }.also {
                    registerAutomationView(SEMANTIC_SETTINGS_HIDDEN_APPS, it)
                },
                panelRouteLayoutParameters(),
            )
            addView(createSettingsSectionHeading(getString(R.string.dikciz_settings_page_grid)))
            addView(
                TextView(this@DikcizHomeActivity).apply {
                    text = getString(R.string.dikciz_settings_page_grid_hint)
                    contentDescription = text
                    setTextColor(getColor(R.color.dikciz_muted_foreground))
                },
            )
            DikcizGridSetting.entries.forEach { setting ->
                val input = EditText(this@DikcizHomeActivity).apply {
                    contentDescription = getString(setting.labelResourceID)
                    hint = getString(setting.labelResourceID)
                    inputType = InputType.TYPE_CLASS_NUMBER
                    setText(setting.read(configuration.nativeGrid).toString())
                    setSelectAllOnFocus(true)
                }
                gridInputs[setting] = input
                addView(
                    LinearLayout(this@DikcizHomeActivity).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        orientation = LinearLayout.HORIZONTAL
                        addView(
                            TextView(this@DikcizHomeActivity).apply {
                                text = getString(setting.labelResourceID)
                                setTextColor(getColor(R.color.dikciz_foreground))
                            },
                            LinearLayout.LayoutParams(
                                NO_PADDING,
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                SETTINGS_TITLE_WEIGHT,
                            ),
                        )
                        addView(
                            input,
                            LinearLayout.LayoutParams(
                                NO_PADDING,
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                SETTINGS_TITLE_WEIGHT,
                            ),
                        )
                    },
                )
                registerAutomationView(settingsGridSemanticID(setting), input)
            }
            addView(
                Button(this@DikcizHomeActivity).apply {
                    text = getString(R.string.dikciz_settings_save_page_grid)
                    contentDescription = text
                    setOnClickListener { saveSettingsGrid(gridInputs) }
                    registerAutomationView(SEMANTIC_SETTINGS_SAVE_PAGE_GRID, this)
                },
            )
            addView(createSettingsSectionHeading(getString(R.string.dikciz_settings_pages)))
        }
        configuration.pages.forEach { page ->
            val input = EditText(this).apply {
                contentDescription = getString(
                    R.string.dikciz_settings_page_name_for,
                    page.title,
                    page.scriptPageAddress(),
                )
                hint = getString(R.string.dikciz_settings_page_name)
                setText(page.title)
                setSelectAllOnFocus(true)
            }
            titleInputs[page.id] = input
            form.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                orientation = LinearLayout.HORIZONTAL
                addView(
                    input,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, SETTINGS_TITLE_WEIGHT),
                )
            })
            registerAutomationView(settingsPageTitleSemanticID(page.id), input)
        }
        lateinit var dialog: AlertDialog
        form.addView(Button(this).apply {
            text = getString(R.string.dikciz_settings_save_pages)
            setOnClickListener {
                if (saveSettingsPages(titleInputs)) {
                    dialog.dismiss()
                }
            }
            registerAutomationView(SEMANTIC_SETTINGS_SAVE_PAGES, this)
        })
        form.addView(Button(this).apply {
            DikcizDialogs.markRole(this, DikcizButtonRole.Destructive)
            text = getString(R.string.dikciz_settings_reset)
            setOnClickListener {
                showResetConfirmation(SettingsBack.To(settingsReopen(::showSettingsDialog)))
            }
            registerAutomationView(SEMANTIC_SETTINGS_RESET, this)
        })
        form.addView(Button(this).apply {
            DikcizDialogs.markRole(this, DikcizButtonRole.Destructive)
            text = getString(R.string.dikciz_settings_safe_mode)
            setOnClickListener { restartInMode(true) }
            registerAutomationView(SEMANTIC_SETTINGS_SAFE_MODE, this)
        })
        dialog = DikcizDialogs.builder(this)
            .setTitle(R.string.dikciz_settings_title)
            .setView(ScrollView(this).apply { addView(form) })
            .setNegativeButton(R.string.dikciz_dialog_close, null)
            .create()
        dikcizLogger.info(
            EVENT_SETTINGS_OPENED,
            mapOf(FIELD_PAGE_COUNT to configuration.pages.size),
        )
        // Dirty-input guard: edited page names / grid values that
        // were never saved must not vanish on Close or Back.
        fun hasUnsavedInput(): Boolean {
            val current = homeConfiguration ?: return false
            val titlesDirty = titleInputs.any { (pageID, input) ->
                val saved = current.pages
                    .firstOrNull { it.id == pageID }?.title.orEmpty()
                input.text.toString().trim() != saved
            }
            val gridDirty = gridInputs.any { (setting, input) ->
                input.text.toString().trim() !=
                    setting.read(current.nativeGrid).toString()
            }
            return titlesDirty || gridDirty
        }
        fun confirmDiscard(onDiscard: () -> Unit) {
            val confirmation = DikcizDialogs.confirm(
                context = this,
                title = getString(R.string.dikciz_settings_discard_title),
                message = getString(R.string.dikciz_settings_discard_message),
                confirmLabel = getString(
                    R.string.dikciz_settings_discard_confirm,
                ),
                role = DikcizButtonRole.Destructive,
                onConfirm = onDiscard,
            )
            confirmation.setOnShowListener {
                confirmation.getButton(AlertDialog.BUTTON_NEGATIVE)?.text =
                    getString(R.string.dikciz_settings_keep_editing)
                DikcizDialogs.style(
                    confirmation,
                    positiveRole = DikcizButtonRole.Destructive,
                )
            }
            confirmation.show()
        }
        showActiveDialog(
            dialog,
            settingsBack = settingsBack,
            onShown = {
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
                    ?.setOnClickListener {
                        if (hasUnsavedInput()) {
                            confirmDiscard { dialog.dismiss() }
                        } else {
                            dialog.dismiss()
                        }
                    }
                dialog.setOnKeyListener { _, keyCode, event ->
                    if (keyCode == android.view.KeyEvent.KEYCODE_BACK &&
                        event.action == android.view.KeyEvent.ACTION_UP &&
                        hasUnsavedInput()
                    ) {
                        confirmDiscard {
                            if (!popSettingsBack()) dialog.dismiss()
                        }
                        true
                    } else {
                        false
                    }
                }
            },
        ) {
            if (activeDialog !== dialog) {
                return@showActiveDialog
            }
            clearSettingsAutomationViews()
            publishAutomationUIRendered()
        }
    }

    private fun showAutomationSettings(settingsBack: SettingsBack = SettingsBack.Clear) {
        val configuration = homeConfiguration ?: return
        val capabilities = configuration.automation.policies
            .filter(DikcizAutomationPolicy::enabled)
            .flatMap(DikcizAutomationPolicy::capabilities)
            .toSet()
        val actions = configuration.automation.policies
            .filter(DikcizAutomationPolicy::enabled)
            .flatMap(DikcizAutomationPolicy::actions)
            .toSet()
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
            addView(TextView(this@DikcizHomeActivity).apply {
                text = getString(R.string.dikciz_automation_message)
                contentDescription = text
            })
            addView(Button(this@DikcizHomeActivity).apply {
                text = getString(R.string.dikciz_automation_full_access_setup)
                contentDescription = text
                setOnClickListener { showFullDeviceAccessSetup() }
                registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_FULL_ACCESS, this)
            })
            addView(Button(this@DikcizHomeActivity).apply {
                text = getString(R.string.dikciz_remote_auth_open)
                contentDescription = text
                setOnClickListener { showRemoteAccessAuthSettings(settingsBack = SettingsBack.To(settingsReopen(::showAutomationSettings))) }
                registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_REMOTE_AUTH, this)
            })
            addView(Button(this@DikcizHomeActivity).apply {
                text = getString(R.string.dikciz_control_ports_open)
                contentDescription = text
                setOnClickListener { showControlPortsSettings(settingsBack = SettingsBack.To(settingsReopen(::showAutomationSettings))) }
                registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_CONTROL_PORTS, this)
            })
            addView(Button(this@DikcizHomeActivity).apply {
                text = getString(R.string.dikciz_tsnet_open)
                contentDescription = text
                setOnClickListener { showTsnetSettings(settingsBack = SettingsBack.To(settingsReopen(::showAutomationSettings))) }
                registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_TSNET, this)
            })
            addView(Button(this@DikcizHomeActivity).apply {
                text = "Policy"
                contentDescription = text
                setOnClickListener { showPolicySettings(settingsBack = SettingsBack.To(settingsReopen(::showAutomationSettings))) }
                registerAutomationView(SEMANTIC_SETTINGS_POLICY, this)
            })
            addView(Button(this@DikcizHomeActivity).apply {
                text = "Bridges"
                contentDescription = text
                setOnClickListener { showBridgesSettings(settingsBack = SettingsBack.To(settingsReopen(::showAutomationSettings))) }
                registerAutomationView(SEMANTIC_SETTINGS_BRIDGES, this)
            })
            addView(Button(this@DikcizHomeActivity).apply {
                text = "Accessibility & notifications"
                contentDescription = text
                setOnClickListener { showPrivilegedSettings(settingsBack = SettingsBack.To(settingsReopen(::showAutomationSettings))) }
                registerAutomationView(SEMANTIC_SETTINGS_PRIVILEGED, this)
            })
            addView(Button(this@DikcizHomeActivity).apply {
                text = "Token lifecycle"
                contentDescription = text
                setOnClickListener { showLifecycleSettings(settingsBack = SettingsBack.To(settingsReopen(::showAutomationSettings))) }
                registerAutomationView(
                    SEMANTIC_SETTINGS_LIFECYCLE, this,
                )
            })
            addView(Button(this@DikcizHomeActivity).apply {
                text = "Data surface"
                contentDescription = text
                setOnClickListener { showDataSurfaceSettings(settingsBack = SettingsBack.To(settingsReopen(::showAutomationSettings))) }
                registerAutomationView(
                    SEMANTIC_SETTINGS_DATA_SURFACE, this,
                )
            })
            if (
                DikcizAutomationCapability.CalendarEventsMetadata in capabilities ||
                DikcizAutomationCapability.CalendarEventsContent in capabilities
            ) {
                addView(Button(this@DikcizHomeActivity).apply {
                    text = getString(R.string.dikciz_automation_grant_calendar)
                    setOnClickListener {
                        requestPermissions(
                            arrayOf(Manifest.permission.READ_CALENDAR),
                            AUTOMATION_CALENDAR_PERMISSION_REQUEST_CODE,
                        )
                    }
                    registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_GRANT_CALENDAR, this)
                })
            }
            if (DikcizAutomationCapability.ContactsMetadata in capabilities) {
                addView(Button(this@DikcizHomeActivity).apply {
                    text = getString(R.string.dikciz_automation_grant_contacts)
                    setOnClickListener {
                        requestPermissions(
                            arrayOf(Manifest.permission.READ_CONTACTS),
                            AUTOMATION_CONTACTS_PERMISSION_REQUEST_CODE,
                        )
                    }
                    registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_GRANT_CONTACTS, this)
                })
            }
            if (
                (
                    configuration.logging.notifyOnScriptError ||
                        DikcizAutomationActionCapability.PostNotification in actions
                    ) &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
            ) {
                addView(Button(this@DikcizHomeActivity).apply {
                    text = getString(R.string.dikciz_automation_grant_notifications)
                    setOnClickListener {
                        requestPermissions(
                            arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                            AUTOMATION_NOTIFICATION_PERMISSION_REQUEST_CODE,
                        )
                    }
                    registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_GRANT_NOTIFICATIONS, this)
                })
            }
            if (
                DikcizAutomationCapability.NotificationsMetadata in capabilities ||
                DikcizAutomationCapability.NotificationsContent in capabilities
            ) {
                addView(Button(this@DikcizHomeActivity).apply {
                    text = getString(R.string.dikciz_automation_open_listener)
                    setOnClickListener { openAutomationSystemSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }
                    registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_OPEN_NOTIFICATION_LISTENER, this)
                })
            }
            if (DikcizAutomationCapability.InterruptionFilterState in capabilities) {
                addView(Button(this@DikcizHomeActivity).apply {
                    text = getString(R.string.dikciz_automation_open_notification_policy_access)
                    setOnClickListener {
                        openAutomationSystemSettings(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                    }
                    registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_OPEN_NOTIFICATION_POLICY, this)
                })
            }
            addView(Button(this@DikcizHomeActivity).apply {
                text = getString(R.string.dikciz_automation_open_app_settings)
                setOnClickListener { openAutomationAppSettings() }
                registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_OPEN_APP_SETTINGS, this)
            })
        }
        val dialog = DikcizDialogs.builder(this)
            .setTitle(R.string.dikciz_automation_title)
            .setView(ScrollView(this).apply { addView(form) })
            .setNegativeButton(R.string.dikciz_dialog_close, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.let { closeButton ->
                registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_CLOSE, closeButton)
            }
            publishAutomationUIRendered()
        }
        showActiveDialog(dialog, settingsBack = settingsBack) {
            clearAutomationSettingsAccessViews()
            publishAutomationUIRendered()
        }
    }

    private fun showRemoteAccessAuthSettings(settingsBack: SettingsBack = SettingsBack.Clear) {
        val initialStatus = remoteAccessAuth.status()
        val summary = TextView(this).apply {
            text = remoteAccessAuthSummary(initialStatus)
            contentDescription = text
        }
        val passwordInput = EditText(this).apply {
            hint = getString(R.string.dikciz_remote_auth_password)
            contentDescription = hint
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val confirmationInput = EditText(this).apply {
            hint = getString(R.string.dikciz_remote_auth_password_confirmation)
            contentDescription = hint
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val authEnabled = Switch(this).apply {
            text = getString(R.string.dikciz_remote_auth_enabled)
            contentDescription = text
            isEnabled = initialStatus.configured && initialStatus.valid
            isChecked = initialStatus.enabled
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
            addView(TextView(this@DikcizHomeActivity).apply {
                text = getString(R.string.dikciz_remote_auth_message)
                contentDescription = text
            })
            addView(summary)
            addView(passwordInput)
            addView(confirmationInput)
            addView(authEnabled)
        }
        lateinit var dialog: AlertDialog
        lateinit var clearButton: Button
        val saveButton = Button(this).apply {
            text = getString(R.string.dikciz_remote_auth_set_password)
            contentDescription = text
            setOnClickListener {
                val password = passwordInput.text.toString().toCharArray()
                val confirmation = confirmationInput.text.toString().toCharArray()
                try {
                    if (!remoteAccessAuthPasswordsMatch(password, confirmation)) {
                        confirmationInput.error = getString(R.string.dikciz_remote_auth_password_mismatch)
                        return@setOnClickListener
                    }
                    remoteAccessAuth.setPasswordFromPhone(password)
                    passwordInput.text.clear()
                    confirmationInput.text.clear()
                    val updatedStatus = remoteAccessAuth.status()
                    summary.text = remoteAccessAuthSummary(updatedStatus)
                    summary.contentDescription = summary.text
                    authEnabled.isEnabled = updatedStatus.configured && updatedStatus.valid
                    authEnabled.isChecked = updatedStatus.enabled
                    clearButton.isEnabled = updatedStatus.configured
                    Toast.makeText(
                        this@DikcizHomeActivity,
                        R.string.dikciz_remote_auth_password_saved,
                        Toast.LENGTH_SHORT,
                    ).show()
                } catch (_: DikcizRemoteAccessAuthException) {
                    passwordInput.error = getString(R.string.dikciz_remote_auth_password_invalid)
                } finally {
                    password.fill(REMOTE_AUTH_PASSWORD_CLEAR_CHARACTER)
                    confirmation.fill(REMOTE_AUTH_PASSWORD_CLEAR_CHARACTER)
                }
            }
        }
        clearButton = Button(this).apply {
            text = getString(R.string.dikciz_remote_auth_clear_password)
            contentDescription = text
            isEnabled = initialStatus.configured
            setOnClickListener {
                try {
                    remoteAccessAuth.clearPasswordFromPhone()
                    val updatedStatus = remoteAccessAuth.status()
                    summary.text = remoteAccessAuthSummary(updatedStatus)
                    summary.contentDescription = summary.text
                    authEnabled.isEnabled = updatedStatus.configured && updatedStatus.valid
                    authEnabled.isChecked = updatedStatus.enabled
                    clearButton.isEnabled = updatedStatus.configured
                    Toast.makeText(
                        this@DikcizHomeActivity,
                        R.string.dikciz_remote_auth_password_cleared,
                        Toast.LENGTH_SHORT,
                    ).show()
                } catch (exception: DikcizRemoteAccessAuthException) {
                    Toast.makeText(
                        this@DikcizHomeActivity,
                        exception.message ?: getString(R.string.dikciz_remote_auth_record_error),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
        form.addView(saveButton)
        form.addView(clearButton)
        val tokensButton = Button(this).apply {
            text = "Manage access tokens"
            contentDescription = text
            setOnClickListener {
                var firstTokenDialog = true
                DikcizRemoteTokensSettings(this@DikcizHomeActivity, remoteAccessAuth) { tokenDialog, views ->
                    showActiveDialog(tokenDialog, settingsBack = if (firstTokenDialog) {
                        SettingsBack.To(settingsReopen(::showRemoteAccessAuthSettings))
                    } else {
                        SettingsBack.Keep
                    }, onShown = {
                        clearRemoteAuthAutomationViews()
                        automationViews.keys.filter { it.startsWith("remote-tokens:") }.toList().forEach(automationViews::remove)
                        views().forEach { (id, view) -> registerAutomationView(id, view) }
                    }, onDismiss = {
                        if (activeDialog === tokenDialog) {
                            automationViews.keys.filter { it.startsWith("remote-tokens:") }.toList().forEach(automationViews::remove)
                        }
                    })
                    firstTokenDialog = false
                }.show()
            }
        }
        form.addView(tokensButton)
        authEnabled.setOnCheckedChangeListener { _, enabled ->
            if (!authEnabled.isPressed) {
                return@setOnCheckedChangeListener
            }
            try {
                remoteAccessAuth.setEnabledFromPhone(enabled)
                val updatedStatus = remoteAccessAuth.status()
                summary.text = remoteAccessAuthSummary(updatedStatus)
                summary.contentDescription = summary.text
            } catch (exception: DikcizRemoteAccessAuthException) {
                authEnabled.isChecked = !enabled
                Toast.makeText(
                    this@DikcizHomeActivity,
                    exception.message ?: getString(R.string.dikciz_remote_auth_record_error),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
        dialog = DikcizDialogs.builder(this)
            .setTitle(R.string.dikciz_remote_auth_title)
            .setView(ScrollView(this).apply { addView(form) })
            .setNegativeButton(R.string.dikciz_dialog_close, null)
            .create()
        showActiveDialog(
            dialog,
            settingsBack = settingsBack,
            onShown = {
                clearRemoteAuthAutomationViews()
                registerAutomationView("remote-auth:tokens", tokensButton)
                registerAutomationView(SEMANTIC_REMOTE_AUTH_PASSWORD, passwordInput)
                registerAutomationView(SEMANTIC_REMOTE_AUTH_PASSWORD_CONFIRMATION, confirmationInput)
                registerAutomationView(SEMANTIC_REMOTE_AUTH_ENABLED, authEnabled)
                registerAutomationView(SEMANTIC_REMOTE_AUTH_SET_PASSWORD, saveButton)
                registerAutomationView(SEMANTIC_REMOTE_AUTH_CLEAR_PASSWORD, clearButton)
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.let { closeButton ->
                    registerAutomationView(SEMANTIC_REMOTE_AUTH_CLOSE, closeButton)
                }
            },
            onDismiss = {
                if (activeDialog === dialog) {
                    clearRemoteAuthAutomationViews()
                }
            },
        )
    }


    /**
     * Embedded tailnet node enrollment, phone-only like the bridges
     * dialog: shown as a policy dialog, so accessibility actions and
     * coordinate gestures inside it are refused for every actor and
     * non-owners get its nodes/pixels redacted; Enable/Disable reuse
     * the policy buttons' real-touch arming with `policy:` semantic
     * IDs, so semantic tap/set-text is refused too. The auth-key field
     * is a password field cleared on dismiss, and the key is passed
     * straight to the Go node without being persisted or logged. No
     * remote tool can enable this.
     */
    private fun showTsnetSettings(settingsBack: SettingsBack = SettingsBack.Clear) {
        val config = DikcizTsnetNode.config(this)
        val status = TextView(this).apply {
            text = DikcizStatusSummary.tsnet(
                JSONObject(DikcizTsnetNode.statusJson(this@DikcizHomeActivity)),
            )
            contentDescription = text
        }
        val hostnameInput = EditText(this).apply {
            hint = getString(R.string.dikciz_tsnet_hostname)
            contentDescription = hint
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setText(config.hostname)
        }
        val tagsInput = EditText(this).apply {
            hint = getString(R.string.dikciz_tsnet_tags)
            contentDescription = hint
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setText(config.tags)
        }
        val authKeyInput = EditText(this).apply {
            hint = getString(R.string.dikciz_tsnet_auth_key)
            contentDescription = hint
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
            addView(TextView(this@DikcizHomeActivity).apply {
                text = getString(R.string.dikciz_tsnet_message)
                contentDescription = text
            })
            addView(status)
            addView(hostnameInput)
            addView(tagsInput)
            addView(authKeyInput)
        }
        val enableButton = policyDialogButton(
            getString(R.string.dikciz_tsnet_enable),
            "policy:tsnet:enable",
        ) {
            val hostname = hostnameInput.text.toString().trim()
            val tags = tagsInput.text.toString().trim()
            if (!DikcizTsnetNode.isValidHostname(hostname)) {
                hostnameInput.error = getString(R.string.dikciz_tsnet_invalid_hostname)
                return@policyDialogButton
            }
            if (!DikcizTsnetNode.isValidTags(tags)) {
                tagsInput.error = getString(R.string.dikciz_tsnet_invalid_tags)
                return@policyDialogButton
            }
            val authStatus = remoteAccessAuth.status()
            if (!(authStatus.enabled && authStatus.valid)) {
                Toast.makeText(
                    this@DikcizHomeActivity,
                    R.string.dikciz_tsnet_requires_auth,
                    Toast.LENGTH_LONG,
                ).show()
                return@policyDialogButton
            }
            DikcizTsnetNode.saveConfig(
                this@DikcizHomeActivity,
                DikcizTsnetNode.Config(enabled = true, hostname = hostname, tags = tags),
            )
            val ports = controlPorts.status()
            val authKey = authKeyInput.text.toString().trim()
            authKeyInput.text.clear()
            status.text = getString(R.string.dikciz_tsnet_starting)
            DikcizTsnetNode.startAsync(
                this@DikcizHomeActivity,
                ports.mcpPort,
                ports.websocketPort,
                authKey,
                remoteAuthValid = true,
                allowEnrollmentAttempt = true,
            ) { error ->
                runOnUiThread {
                    status.text = error ?: DikcizStatusSummary.tsnet(
                        JSONObject(
                            DikcizTsnetNode.statusJson(this@DikcizHomeActivity),
                        ),
                    )
                    status.contentDescription = status.text
                }
            }
        }
        val disableButton = policyDialogButton(
            getString(R.string.dikciz_tsnet_disable),
            "policy:tsnet:disable",
        ) {
            val current = DikcizTsnetNode.config(this@DikcizHomeActivity)
            DikcizTsnetNode.saveConfig(
                this@DikcizHomeActivity,
                current.copy(enabled = false),
            )
            DikcizTsnetNode.stopAsync()
            status.text = getString(R.string.dikciz_tsnet_disabled)
            status.contentDescription = status.text
        }
        form.addView(enableButton)
        form.addView(disableButton)
        val dialog = DikcizDialogs.builder(this)
            .setTitle(R.string.dikciz_tsnet_title)
            .setView(ScrollView(this).apply { addView(form) })
            .setNegativeButton(R.string.dikciz_dialog_close, null)
            .create()
        showActiveDialog(
            dialog,
            settingsBack = settingsBack,
            policyDialog = true,
            onDismiss = { authKeyInput.text.clear() },
        )
    }

    private fun showControlPortsSettings(settingsBack: SettingsBack = SettingsBack.Clear) {
        val initialStatus = controlPorts.status()
        val summary = TextView(this).apply {
            text = controlPortsSummary(initialStatus)
            contentDescription = text
        }
        val listenAddressInput = EditText(this).apply {
            hint = getString(R.string.dikciz_control_listen_address)
            contentDescription = hint
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setText(initialStatus.listenAddress)
        }
        val websocketPortInput = EditText(this).apply {
            hint = getString(R.string.dikciz_control_ports_websocket)
            contentDescription = hint
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(initialStatus.websocketPort.toString())
        }
        val mcpPortInput = EditText(this).apply {
            hint = getString(R.string.dikciz_control_ports_mcp)
            contentDescription = hint
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(initialStatus.mcpPort.toString())
        }
        val keepaliveSwitch = Switch(this).apply {
            text = getString(R.string.dikciz_control_keepalive_toggle)
            contentDescription = text
            isChecked = initialStatus.keepaliveEnabled &&
                !DikcizControlPlaneService.stopOptOutLatched
            setOnCheckedChangeListener { _, isChecked ->
                try {
                    controlPorts.setKeepaliveEnabled(isChecked)
                } catch (_: DikcizControlPortsException) {
                    Toast.makeText(
                        this@DikcizHomeActivity,
                        R.string.dikciz_control_ports_record_error,
                        Toast.LENGTH_SHORT,
                    ).show()
                    this.isChecked = controlPorts.status().keepaliveEnabled
                    return@setOnCheckedChangeListener
                }
                applyKeepalivePreference(isChecked)
            }
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
            addView(TextView(this@DikcizHomeActivity).apply {
                text = getString(R.string.dikciz_control_ports_message)
                contentDescription = text
            })
            addView(summary)
            addView(listenAddressInput)
            addView(websocketPortInput)
            addView(mcpPortInput)
            addView(keepaliveSwitch)
            addView(TextView(this@DikcizHomeActivity).apply {
                text = getString(R.string.dikciz_control_keepalive_message)
                contentDescription = text
            })
        }
        val saveButton = Button(this).apply {
            text = getString(R.string.dikciz_control_ports_save)
            contentDescription = text
            setOnClickListener {
                val websocketPort = websocketPortInput.text.toString().toIntOrNull()
                val mcpPort = mcpPortInput.text.toString().toIntOrNull()
                if (websocketPort == null || mcpPort == null) {
                    websocketPortInput.error = getString(R.string.dikciz_control_ports_invalid)
                    return@setOnClickListener
                }
                try {
                    controlPorts.setFromPhone(
                        websocketPort,
                        mcpPort,
                        listenAddressInput.text.toString(),
                    )
                } catch (exception: DikcizControlPortsException) {
                    if (exception.code == DikcizControlPorts.ERROR_ADDRESS_INVALID) {
                        listenAddressInput.error = getString(R.string.dikciz_control_listen_address_invalid)
                        return@setOnClickListener
                    }
                    websocketPortInput.error = getString(
                        if (exception.code == DikcizControlPorts.ERROR_PORTS_EQUAL) {
                            R.string.dikciz_control_ports_equal
                        } else {
                            R.string.dikciz_control_ports_invalid
                        },
                    )
                    return@setOnClickListener
                }
                applyControlPortsChange(summary)
            }
        }
        val resetButton = Button(this).apply {
            text = getString(R.string.dikciz_control_ports_reset)
            contentDescription = text
            setOnClickListener {
                try {
                    controlPorts.resetFromPhone()
                } catch (_: DikcizControlPortsException) {
                    Toast.makeText(
                        this@DikcizHomeActivity,
                        R.string.dikciz_control_ports_record_error,
                        Toast.LENGTH_SHORT,
                    ).show()
                    return@setOnClickListener
                }
                val defaults = controlPorts.status()
                keepaliveSwitch.isChecked = defaults.keepaliveEnabled
                listenAddressInput.setText(defaults.listenAddress)
                websocketPortInput.setText(defaults.websocketPort.toString())
                mcpPortInput.setText(defaults.mcpPort.toString())
                applyControlPortsChange(summary)
            }
        }
        form.addView(saveButton)
        form.addView(resetButton)
        val dialog = DikcizDialogs.builder(this)
            .setTitle(R.string.dikciz_control_ports_title)
            .setView(ScrollView(this).apply { addView(form) })
            .setNegativeButton(R.string.dikciz_dialog_close, null)
            .create()
        showActiveDialog(
            dialog,
            settingsBack = settingsBack,
            onShown = {
                clearControlPortsAutomationViews()
                registerAutomationView(SEMANTIC_CONTROL_PORTS_LISTEN_ADDRESS, listenAddressInput)
                registerAutomationView(SEMANTIC_CONTROL_PORTS_WEBSOCKET, websocketPortInput)
                registerAutomationView(SEMANTIC_CONTROL_PORTS_MCP, mcpPortInput)
                registerAutomationView(SEMANTIC_CONTROL_PORTS_KEEPALIVE, keepaliveSwitch)
                registerAutomationView(SEMANTIC_CONTROL_PORTS_SAVE, saveButton)
                registerAutomationView(SEMANTIC_CONTROL_PORTS_RESET, resetButton)
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.let { closeButton ->
                    registerAutomationView(SEMANTIC_CONTROL_PORTS_CLOSE, closeButton)
                }
            },
            onDismiss = {
                if (activeDialog === dialog) {
                    clearControlPortsAutomationViews()
                }
            },
        )
    }

    // The restart closes every control-plane connection, including one that just tapped Save.
    // The delay lets that tap's reply reach its client first.
    private fun applyControlPortsChange(summary: TextView) {
        summary.text = controlPortsSummary(controlPorts.status())
        summary.contentDescription = summary.text
        Toast.makeText(this, R.string.dikciz_control_ports_saved, Toast.LENGTH_SHORT).show()
        scheduleControlConfigurationRefresh()
    }

    private fun controlPortsSummary(status: DikcizControlPortsStatus): String {
        if (!status.valid) {
            return getString(R.string.dikciz_control_ports_status_invalid, status.websocketPort, status.mcpPort, status.listenAddress)
        }
        return getString(R.string.dikciz_control_ports_status, status.websocketPort, status.mcpPort, status.listenAddress)
    }

    private fun clearControlPortsAutomationViews() {
        automationViews.keys
            .filter { semanticID -> semanticID.startsWith(SEMANTIC_CONTROL_PORTS_PREFIX) }
            .forEach(automationViews::remove)
    }

    private fun remoteAccessAuthSummary(status: DikcizRemoteAccessAuthStatus): String {
        return when {
            !status.valid -> getString(R.string.dikciz_remote_auth_status_invalid)
            !status.configured -> getString(R.string.dikciz_remote_auth_status_unconfigured)
            status.enabled -> getString(R.string.dikciz_remote_auth_status_enabled)
            else -> getString(R.string.dikciz_remote_auth_status_disabled)
        }
    }

    private fun remoteAccessAuthPasswordsMatch(first: CharArray, second: CharArray): Boolean {
        val firstBytes = String(first).toByteArray(StandardCharsets.UTF_8)
        val secondBytes = String(second).toByteArray(StandardCharsets.UTF_8)
        return try {
            MessageDigest.isEqual(firstBytes, secondBytes)
        } finally {
            firstBytes.fill(REMOTE_AUTH_PASSWORD_CLEAR_BYTE)
            secondBytes.fill(REMOTE_AUTH_PASSWORD_CLEAR_BYTE)
        }
    }

    private fun showFullDeviceAccessSetup() {
        activeDialog?.dismiss()
        startTrackedActivity(DikcizDeviceAccessActivity.intent(this))
    }

    private fun showPendingPermissionRequest() {
        if (!isActivityResumed || isFinishing || isDestroyed) return
        val requirement = permissionRequests.peekPending() ?: return
        if (visiblePermissionRequirement == requirement && automationViews.containsKey(DikcizPermissionRequests.SEMANTIC_ALLOW)) return
        if (DikcizDeviceAccess.state(this, requirement) != DikcizDeviceAccessState.NeedsSetup) {
            permissionRequests.clearPending(requirement)
            return
        }
        val dialog = DikcizDialogs.builder(this)
            .setTitle(R.string.dikciz_permission_title)
            .setMessage(getString(R.string.dikciz_permission_message, getString(requirement.titleResourceID)))
            .setPositiveButton(R.string.dikciz_permission_allow) { _, _ ->
                if (DikcizDeviceAccess.state(this, requirement) == DikcizDeviceAccessState.NeedsSetup) {
                    requestFullDeviceAccess(requirement)
                }
            }
            .setNegativeButton(R.string.dikciz_dialog_close, null)
            .create()
        dialog.setOnShowListener {
            dialog.findViewById<TextView>(android.R.id.message)?.let {
                registerAutomationView(DikcizPermissionRequests.SEMANTIC_MESSAGE, it)
            }
            registerAutomationView(DikcizPermissionRequests.SEMANTIC_ALLOW, dialog.getButton(AlertDialog.BUTTON_POSITIVE))
            registerAutomationView(DikcizPermissionRequests.SEMANTIC_DISMISS, dialog.getButton(AlertDialog.BUTTON_NEGATIVE))
            publishAutomationUIRendered()
        }
        visiblePermissionRequirement = requirement
        showActiveDialog(dialog, onDismiss = {
            if (!isDestroyed && !isChangingConfigurations && visiblePermissionRequirement == requirement) {
                permissionRequests.clearPending(requirement)
                visiblePermissionRequirement = null
            }
            automationViews.remove(DikcizPermissionRequests.SEMANTIC_MESSAGE)
            automationViews.remove(DikcizPermissionRequests.SEMANTIC_ALLOW)
            automationViews.remove(DikcizPermissionRequests.SEMANTIC_DISMISS)
        })
        dikcizLogger.info("remote_permission_review_opened", mapOf("requirement_id" to requirement.persistedValue))
    }

    private fun requestFullDeviceAccess(requirement: DikcizDeviceAccessRequirement) {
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

    private fun showFullDeviceAccessRequestUnavailable(
        requirement: DikcizDeviceAccessRequirement,
        exception: ActivityNotFoundException? = null,
    ) {
        dikcizLogger.warn(
            EVENT_DEVICE_ACCESS_REQUEST_UNAVAILABLE,
            buildMap {
                put(FIELD_DEVICE_ACCESS_REQUIREMENT, requirement.persistedValue)
                exception?.let { value -> put(FIELD_ERROR_CLASS, value::class.java.simpleName) }
            },
        )
        Toast.makeText(this, R.string.dikciz_device_access_request_unavailable, Toast.LENGTH_LONG).show()
        showFullDeviceAccessSetup()
    }






    /**
     * Settings diagnostics page (Settings root -> Diagnostics).
     * Reuses the diagnostics bundle assembly in-process, so the page
     * shows exactly the redacted projection remote callers get: no
     * auth URL, no tokens, no absolute paths. Copy/share use the
     * redacted bundle JSON only. Back returns to Settings via the
     * settings ancestor stack; Close exits settings.
     */
    private fun showDiagnosticsSettings(
        settingsBack: SettingsBack = SettingsBack.Clear,
    ) {
        val summary = TextView(this).apply {
            text = getString(R.string.dikciz_diagnostics_loading)
            contentDescription = text
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setTextIsSelectable(true)
        }
        var copyButton: Button? = null
        var shareButton: Button? = null
        val form = createPanelColumn().apply {
            addView(summary)
        }
        lateinit var dialog: AlertDialog
        var bundleJson: String? = null
        var generation = 0
        fun refresh() {
            val currentGeneration = ++generation
            // Clear first: copy/share during refresh (or after a
            // failure) must never emit the previous bundle.
            bundleJson = null
            copyButton?.isEnabled = false
            shareButton?.isEnabled = false
            summary.text = getString(R.string.dikciz_diagnostics_loading)
            summary.contentDescription = summary.text
            Thread {
                val bundle = runCatching { diagnosticsBundleForUi() }
                mainHandler.post {
                    if (currentGeneration != generation ||
                        activeDialog !== dialog || !dialog.isShowing
                    ) {
                        return@post
                    }
                    bundle.onSuccess { document ->
                        bundleJson = document.toString(2)
                        summary.text = diagnosticsSummaryText(document)
                    }.onFailure { error ->
                        bundleJson = null
                        summary.text = getString(
                            R.string.dikciz_diagnostics_failed,
                            error.javaClass.simpleName,
                        )
                    }
                    summary.contentDescription = summary.text
                    copyButton?.isEnabled = bundleJson != null
                    shareButton?.isEnabled = bundleJson != null
                    publishAutomationUIRendered()
                }
            }.start()
        }
        form.addView(Button(this).apply {
            text = getString(R.string.dikciz_diagnostics_refresh)
            contentDescription = text
            setOnClickListener { refresh() }
            registerAutomationView("diagnostics:refresh", this)
        })
        copyButton = Button(this).apply {
            isEnabled = false
            text = getString(R.string.dikciz_diagnostics_copy)
            contentDescription = text
            setOnClickListener {
                val json = bundleJson ?: return@setOnClickListener
                val clipboard = getSystemService(
                    android.content.ClipboardManager::class.java,
                )
                val clip = android.content.ClipData.newPlainText(
                    "Frecency diagnostics", json,
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    clip.description.extras =
                        android.os.PersistableBundle().apply {
                            putBoolean(
                                android.content.ClipDescription
                                    .EXTRA_IS_SENSITIVE,
                                true,
                            )
                        }
                }
                clipboard?.setPrimaryClip(clip)
                Toast.makeText(
                    this@DikcizHomeActivity,
                    R.string.dikciz_diagnostics_copied,
                    Toast.LENGTH_SHORT,
                ).show()
            }
            registerAutomationView("diagnostics:copy", this)
        }
        form.addView(copyButton!!)
        shareButton = Button(this).apply {
            isEnabled = false
            text = getString(R.string.dikciz_diagnostics_share)
            contentDescription = text
            setOnClickListener {
                val json = bundleJson ?: return@setOnClickListener
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "Frecency diagnostics")
                    putExtra(Intent.EXTRA_TEXT, json)
                }
                startActivity(
                    Intent.createChooser(
                        send,
                        getString(R.string.dikciz_diagnostics_share),
                    ),
                )
            }
            registerAutomationView("diagnostics:share", this)
        }
        form.addView(shareButton!!)
        registerAutomationView("diagnostics:summary", summary)
        dialog = panelDialogBuilder()
            .setTitle(R.string.dikciz_diagnostics_title)
            .setView(ScrollView(this).apply { addView(form) })
            .setNegativeButton(R.string.dikciz_dialog_close, null)
            .create()
        showActiveDialog(dialog, settingsBack = settingsBack) {
            generation++
            automationViews.keys
                .filter { it.startsWith("diagnostics:") }
                .toList()
                .forEach(automationViews::remove)
            publishAutomationUIRendered()
        }
        refresh()
    }

    /** Human summary of the redacted bundle for the diagnostics page. */
    private fun diagnosticsSummaryText(bundle: JSONObject): String {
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

    private fun showLoggingSettings(settingsBack: SettingsBack = SettingsBack.Clear) {
        val configuration = homeConfiguration ?: return
        var selectedLevel = configuration.logging.level
        val levelButtons = linkedMapOf<DikcizLogLevel, RadioButton>()
        val levels = RadioGroup(this).apply {
            orientation = RadioGroup.VERTICAL
            DikcizLogLevel.entries.forEach { level ->
                val button = RadioButton(this@DikcizHomeActivity).apply {
                    id = View.generateViewId()
                    text = level.persistedValue.uppercase(Locale.ROOT)
                    contentDescription = text
                    isChecked = level == selectedLevel
                    setOnCheckedChangeListener { _, checked ->
                        if (checked) {
                            selectedLevel = level
                            publishAutomationUIRendered()
                        }
                    }
                }
                levelButtons[level] = button
                addView(button)
            }
        }
        val retention = EditText(this).apply {
            hint = getString(R.string.dikciz_logging_retention_days)
            contentDescription = hint
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(configuration.logging.retentionDays.toString())
            setSelectAllOnFocus(true)
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
            addView(TextView(this@DikcizHomeActivity).apply {
                text = getString(R.string.dikciz_logging_description)
            })
            addView(levels)
            addView(retention)
        }
        val dialog = panelDialogBuilder()
            .setTitle(R.string.dikciz_settings_logging)
            .setView(ScrollView(this).apply { addView(form) })
            .setNegativeButton(R.string.dikciz_dialog_cancel, null)
            .setPositiveButton(R.string.dikciz_dialog_save, null)
            .create()
        showActiveDialog(
            dialog,
            settingsBack = settingsBack,
            onShown = {
                levelButtons.forEach { (level, button) ->
                    registerAutomationView(SEMANTIC_LOGGING_LEVEL_PREFIX + level.persistedValue, button)
                }
                registerAutomationView(SEMANTIC_LOGGING_RETENTION_DAYS, retention)
                registerAutomationView(SEMANTIC_LOGGING_CANCEL, dialog.getButton(AlertDialog.BUTTON_NEGATIVE))
                val save = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                registerAutomationView(SEMANTIC_LOGGING_SAVE, save)
                save.setOnClickListener {
                    val days = retention.text.toString().toIntOrNull()
                    if (days == null) {
                        retention.error = getString(R.string.dikciz_logging_retention_invalid)
                        return@setOnClickListener
                    }
                    if (!updateConfiguration(shouldRender = false) { current ->
                            current.copy(logging = current.logging.copy(level = selectedLevel, retentionDays = days))
                        }
                    ) return@setOnClickListener
                    homeConfiguration?.logging?.let(dikcizLogger::configure)
                    if (!popSettingsBack()) activeDialog?.dismiss()
                }
                publishAutomationUIRendered()
            },
            onDismiss = {
                automationViews.keys.removeAll { it.startsWith(SEMANTIC_LOGGING_PREFIX) }
                publishAutomationUIRendered()
            },
        )
    }

    private fun showScriptLogViewer(scriptID: String? = null, settingsBack: SettingsBack = SettingsBack.Clear) {
        val allScriptsSnapshot = dikcizLogger.recentScriptLogSnapshot(DIKCIZ_MAXIMUM_SCRIPT_LOG_RECORDS)
        val snapshot = if (scriptID == null) {
            allScriptsSnapshot
        } else {
            allScriptsSnapshot.copy(
                records = allScriptsSnapshot.records.filter { record -> record.scriptID == scriptID },
            )
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
            if (snapshot.isTruncated) {
                addView(TextView(this@DikcizHomeActivity).apply {
                    text = getString(R.string.dikciz_script_logs_truncated)
                    contentDescription = text
                })
            }
            if (snapshot.records.isEmpty()) {
                addView(TextView(this@DikcizHomeActivity).apply {
                    text = getString(R.string.dikciz_script_logs_empty)
                    contentDescription = text
                })
            } else {
                snapshot.records.forEach { record ->
                    addView(TextView(this@DikcizHomeActivity).apply {
                        text = scriptLogRecordText(record)
                        contentDescription = text
                        setTextIsSelectable(true)
                    })
                }
            }
        }
        val dialog = DikcizDialogs.builder(this)
            .setTitle(R.string.dikciz_script_logs_title)
            .setView(ScrollView(this).apply { addView(form) })
            .setNegativeButton(R.string.dikciz_dialog_close, null)
            .setPositiveButton(R.string.dikciz_script_logs_refresh) { _, _ -> showScriptLogViewer(scriptID, SettingsBack.Keep) }
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.let { refreshButton ->
                registerAutomationView(SEMANTIC_SETTINGS_SCRIPT_LOGS_REFRESH, refreshButton)
            }
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.let { closeButton ->
                registerAutomationView(SEMANTIC_SETTINGS_SCRIPT_LOGS_CLOSE, closeButton)
            }
            publishAutomationUIRendered()
        }
        dikcizLogger.info(
            EVENT_SCRIPT_LOG_VIEWER_OPENED,
            buildMap {
                put(FIELD_SCRIPT_LOG_RECORD_COUNT, snapshot.records.size)
                scriptID?.let { value -> put(FIELD_SCRIPT_ID, value) }
            },
        )
        showActiveDialog(dialog, settingsBack = settingsBack) {
            if (activeDialog !== dialog) {
                return@showActiveDialog
            }
            automationViews.remove(SEMANTIC_SETTINGS_SCRIPT_LOGS_REFRESH)
            automationViews.remove(SEMANTIC_SETTINGS_SCRIPT_LOGS_CLOSE)
            publishAutomationUIRendered()
        }
    }

    private fun scriptLogRecordText(record: DikcizScriptLogRecord): String {
        return buildList {
            add(record.timestamp)
            add("${record.level}: ${record.event}")
            add("$SCRIPT_LOG_FIELD_SCRIPT_ID=${record.scriptID}")
            record.scriptKind?.let { scriptKind -> add("$SCRIPT_LOG_FIELD_SCRIPT_KIND=$scriptKind") }
            record.policyID?.let { policyID -> add("$SCRIPT_LOG_FIELD_POLICY_ID=$policyID") }
            record.eventType?.let { eventType -> add("$SCRIPT_LOG_FIELD_EVENT_TYPE=$eventType") }
            record.actionType?.let { actionType -> add("$SCRIPT_LOG_FIELD_ACTION_TYPE=$actionType") }
            record.componentPackage?.let { packageName -> add("$KEY_SCRIPT_LOG_COMPONENT_PACKAGE=$packageName") }
            record.outcome?.let { outcome -> add("$SCRIPT_LOG_FIELD_OUTCOME=$outcome") }
            record.reason?.let { reason -> add("$SCRIPT_LOG_FIELD_REASON=$reason") }
            record.diagnostic?.let { diagnostic -> add("$SCRIPT_LOG_FIELD_DIAGNOSTIC=$diagnostic") }
        }.joinToString(SCRIPT_LOG_RECORD_LINE_SEPARATOR)
    }

    private fun openAutomationSystemSettings(action: String) {
        try {
            startTrackedActivity(Intent(action))
        } catch (exception: ActivityNotFoundException) {
            Toast.makeText(
                this,
                DikcizUserErrors.message(exception, "Opening system settings failed"),
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    private fun openAutomationAppSettings() {
        startTrackedActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName"),
            ),
        )
    }

    private fun showThemePicker(settingsBack: SettingsBack = SettingsBack.Clear) {
        val configuration = homeConfiguration ?: return
        val catalog = try {
            dikcizThemeStore.loadCatalog()
        } catch (exception: HomeConfigException) {
            dikcizLogger.error(
                EVENT_THEME_CATALOGUE_LOAD_FAILED,
                mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
            )
            Toast.makeText(this, R.string.dikciz_theme_catalogue_unavailable, Toast.LENGTH_LONG).show()
            return
        }
        val themeState = configuration.themeState(catalog)
        dikcizLogger.info(
            EVENT_THEME_CATALOGUE_LOADED,
            mapOf(
                FIELD_THEME_COUNT to catalog.themes.size,
                FIELD_REJECTED_THEME_COUNT to catalog.rejectedThemeCount,
                FIELD_THEME_STATE to themeState.persistedValue,
            ),
        )
        if (catalog.rejectedThemeCount > NO_REJECTED_THEMES) {
            dikcizLogger.warn(
                EVENT_THEME_CATALOGUE_REJECTED,
                mapOf(FIELD_REJECTED_THEME_COUNT to catalog.rejectedThemeCount),
            )
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
            addView(createSettingsSectionHeading(getString(R.string.dikciz_theme_current_title)))
            addView(TextView(this@DikcizHomeActivity).apply {
                text = themeSelectionDescription(configuration, catalog)
                contentDescription = text
            })
            addView(createSettingsSectionHeading(getString(R.string.dikciz_theme_available_title)))
        }
        if (catalog.themes.isEmpty()) {
            form.addView(TextView(this).apply {
                text = getString(R.string.dikciz_theme_none_available)
                contentDescription = text
            })
        }
        lateinit var dialog: AlertDialog
        catalog.themes.forEach { theme ->
            form.addView(Button(this).apply {
                text = theme.title
                contentDescription = getString(R.string.dikciz_theme_apply_description, theme.title)
                setOnClickListener {
                    val didApply = withSettingsBackPreserved {
                        updateConfiguration { current -> current.applyTheme(theme) }
                    }
                    if (!didApply) {
                        dikcizLogger.warn(
                            EVENT_THEME_APPLY_REJECTED,
                            mapOf(FIELD_THEME_ID to theme.id),
                        )
                        return@setOnClickListener
                    }
                    dikcizLogger.info(
                        EVENT_THEME_APPLIED,
                        mapOf(
                            FIELD_THEME_ID to theme.id,
                            FIELD_PAGE_COUNT to configuration.pages.size,
                            FIELD_WIDGET_COUNT to configuration.themeWidgetCount(),
                        ),
                    )
                    if (!popSettingsBack()) dialog.dismiss()
                }
                registerAutomationView(themeSemanticID(theme.id), this)
            })
        }
        dialog = DikcizDialogs.builder(this)
            .setTitle(R.string.dikciz_theme_picker_title)
            .setView(form)
            .setNegativeButton(R.string.dikciz_dialog_close, null)
            .create()
        showActiveDialog(dialog, settingsBack = settingsBack) {
            clearThemeAutomationViews()
            publishAutomationUIRendered()
        }
    }

    private fun showLuaScriptManager(settingsBack: SettingsBack = SettingsBack.Clear) {
        val configuration = homeConfiguration ?: return
        val scriptButtons = mutableMapOf<String, Button>()
        lateinit var createButton: Button
        lateinit var createJavaScriptButton: Button
        lateinit var importButton: Button
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        }
        if (configuration.scripts.isEmpty()) {
            form.addView(TextView(this).apply {
                text = getString(R.string.dikciz_script_none)
                contentDescription = text
            })
        } else {
            configuration.scripts.forEach { script ->
                form.addView(Button(this).apply {
                    text = getString(R.string.dikciz_script_manager_entry, script.title, script.id)
                    contentDescription = text
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    isAllCaps = false
                    setOnClickListener { showLuaScriptEditor(script) }
                    scriptButtons[script.id] = this
                })
            }
        }
        form.addView(Button(this).apply {
            text = getString(R.string.dikciz_script_import)
            contentDescription = text
            isAllCaps = false
            setOnClickListener { showLuaScriptImportPicker() }
            importButton = this
        })
        form.addView(Button(this).apply {
            text = getString(R.string.dikciz_script_create)
            contentDescription = text
            isAllCaps = false
            setOnClickListener { showLuaScriptEditor(null) }
            createButton = this
        })
        form.addView(Button(this).apply {
            text = getString(R.string.dikciz_script_create_javascript)
            contentDescription = text
            isAllCaps = false
            setOnClickListener { showLuaScriptEditor(null, DikcizScriptLanguage.JavaScript) }
            createJavaScriptButton = this
        })
        val dialog = DikcizDialogs.builder(this)
            .setTitle(R.string.dikciz_script_manager_title)
            .setView(ScrollView(this).apply { addView(form) })
            .setNegativeButton(R.string.dikciz_dialog_close, null)
            .create()
        dialog.setOnShowListener {
            scriptButtons.forEach { (scriptID, scriptButton) ->
                registerAutomationView(luaScriptSemanticID(scriptID), scriptButton)
            }
            registerAutomationView(SEMANTIC_LUA_SCRIPT_CREATE, createButton)
            registerAutomationView("script:create:javascript", createJavaScriptButton)
            registerAutomationView(SEMANTIC_LUA_SCRIPT_IMPORT, importButton)
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.let { closeButton ->
                registerAutomationView(SEMANTIC_LUA_SCRIPT_CLOSE, closeButton)
            }
            publishAutomationUIRendered()
        }
        dikcizLogger.info(
            EVENT_LUA_SCRIPT_MANAGER_OPENED,
            mapOf(FIELD_SCRIPT_COUNT to configuration.scripts.size),
        )
        showActiveDialog(dialog, settingsBack = settingsBack) {
            if (activeDialog !== dialog) {
                return@showActiveDialog
            }
            clearLuaScriptAutomationViews()
            publishAutomationUIRendered()
        }
    }

    private fun showLuaScriptImportPicker() {
        val archives = try {
            homeConfigStore.availableLuaScriptArchives()
        } catch (exception: HomeConfigException) {
            logLuaScriptArchiveFailure(EVENT_LUA_SCRIPT_IMPORT_REJECTED, null, exception)
            Toast.makeText(this, R.string.dikciz_script_import_failed, Toast.LENGTH_LONG).show()
            return
        }
        if (archives.isEmpty()) {
            Toast.makeText(
                this,
                getString(R.string.dikciz_script_import_none, homeConfigStore.scriptImportDirectory.absolutePath),
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        val archiveButtons = mutableMapOf<File, Button>()
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
            archives.forEach { archive ->
                addView(Button(this@DikcizHomeActivity).apply {
                    text = archive.name
                    contentDescription = text
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    isAllCaps = false
                    setOnClickListener { showLuaScriptImportConfirmation(archive) }
                    archiveButtons[archive] = this
                })
            }
        }
        val dialog = DikcizDialogs.builder(this)
            .setTitle(R.string.dikciz_script_import_choose)
            .setView(ScrollView(this).apply { addView(form) })
            .setNegativeButton(R.string.dikciz_dialog_cancel, null)
            .create()
        dialog.setOnShowListener {
            archiveButtons.forEach { (archive, button) ->
                registerAutomationView(luaScriptArchiveSemanticID(archive), button)
            }
            publishAutomationUIRendered()
        }
        showActiveDialog(dialog, settingsBack = SettingsBack.To(settingsReopen(::showLuaScriptManager))) {
            if (activeDialog !== dialog) {
                return@showActiveDialog
            }
            clearLuaScriptAutomationViews()
            publishAutomationUIRendered()
        }
    }

    private fun showLuaScriptImportConfirmation(archive: File) {
        val importedScript = try {
            val configuration = homeConfiguration ?: return
            homeConfigStore.readLuaScriptArchive(archive, configuration.limits)
        } catch (exception: HomeConfigException) {
            logLuaScriptArchiveFailure(EVENT_LUA_SCRIPT_IMPORT_REJECTED, archive, exception)
            Toast.makeText(this, R.string.dikciz_script_import_failed, Toast.LENGTH_LONG).show()
            return
        }
        val existingScript = homeConfiguration?.scripts?.firstOrNull { script ->
            script.id.equals(importedScript.id, ignoreCase = true)
        }
        val dialog = DikcizDialogs.builder(this)
            .setTitle(R.string.dikciz_script_import)
            .setMessage(
                getString(
                    if (existingScript == null) {
                        R.string.dikciz_script_import_message
                    } else {
                        R.string.dikciz_script_import_conflict_message
                    },
                    importedScript.title,
                    importedScript.id,
                ),
            )
            .setNegativeButton(
                if (existingScript == null) {
                    R.string.dikciz_dialog_cancel
                } else {
                    R.string.dikciz_script_import_keep
                },
            ) { _, _ ->
                if (existingScript != null) {
                    dikcizLogger.info(
                        EVENT_LUA_SCRIPT_IMPORT_SKIPPED,
                        mapOf(
                            FIELD_ARCHIVE_NAME to archive.name,
                            FIELD_SCRIPT_ID to importedScript.id,
                        ),
                    )
                    if (!popSettingsBack()) activeDialog?.dismiss()
                }
            }
            .setPositiveButton(
                if (existingScript == null) {
                    R.string.dikciz_script_import_confirm
                } else {
                    R.string.dikciz_script_import_replace
                },
            ) { _, _ ->
                installLuaScriptArchive(importedScript, archive, existingScript != null)
            }
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.let { importButton ->
                registerAutomationView(
                    if (existingScript == null) {
                        SEMANTIC_LUA_SCRIPT_IMPORT_CONFIRM
                    } else {
                        SEMANTIC_LUA_SCRIPT_IMPORT_REPLACE
                    },
                    importButton,
                )
            }
            if (existingScript != null) {
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.let { keepButton ->
                    registerAutomationView(SEMANTIC_LUA_SCRIPT_IMPORT_KEEP, keepButton)
                }
            }
            publishAutomationUIRendered()
        }
        // Keep, not another To(manager): the import picker already
        // pushed the manager, so Back/install pops exactly once.
        // Replacing an existing script is destructive-role; a
        // fresh import keeps the primary confirm.
        showActiveDialog(
            dialog,
            settingsBack = SettingsBack.Keep,
            positiveRole = if (existingScript != null) {
                DikcizButtonRole.Destructive
            } else {
                null
            },
        ) {
            if (activeDialog !== dialog) {
                return@showActiveDialog
            }
            clearLuaScriptAutomationViews()
            publishAutomationUIRendered()
        }
    }

    private fun installLuaScriptArchive(
        importedScript: DikcizLuaScript,
        archive: File,
        shouldReplaceExisting: Boolean,
    ) {
        var didInstall = false
        val didSave = withSettingsBackPreserved { updateConfiguration { configuration ->
            val existingScript = configuration.scripts.firstOrNull { script ->
                script.id.equals(importedScript.id, ignoreCase = true)
            }
            if (existingScript == null) {
                didInstall = true
                return@updateConfiguration configuration.copy(
                    scripts = configuration.scripts + importedScript,
                )
            }
            if (!shouldReplaceExisting) {
                return@updateConfiguration configuration
            }
            didInstall = true
            configuration.copy(
                scripts = configuration.scripts.map { script ->
                    if (script.id.equals(importedScript.id, ignoreCase = true)) {
                        importedScript
                    } else {
                        script
                    }
                },
            )
        } }
        if (!didSave || !didInstall) {
            if (didSave) {
                dikcizLogger.warn(
                    EVENT_LUA_SCRIPT_IMPORT_REJECTED,
                    mapOf(
                        FIELD_ARCHIVE_NAME to archive.name,
                        FIELD_REASON to REASON_SCRIPT_ID_CONFLICT,
                        FIELD_SCRIPT_ID to importedScript.id,
                    ),
                )
                Toast.makeText(this, R.string.dikciz_script_import_conflict, Toast.LENGTH_LONG).show()
            }
            return
        }
        dikcizLogger.info(
            EVENT_LUA_SCRIPT_IMPORTED,
            mapOf(
                FIELD_ARCHIVE_NAME to archive.name,
                FIELD_REPLACED to shouldReplaceExisting,
                FIELD_SCRIPT_ID to importedScript.id,
            ),
        )
        Toast.makeText(this, R.string.dikciz_script_imported, Toast.LENGTH_LONG).show()
        if (!popSettingsBack()) showLuaScriptManager()
    }

    private fun showLuaScriptEditor(
        script: DikcizLuaScript?,
        language: DikcizScriptLanguage = script?.language ?: DikcizScriptLanguage.Lua,
    ) {
        val titleInput = EditText(this).apply {
            hint = getString(R.string.dikciz_dialog_title_hint)
            contentDescription = getString(R.string.dikciz_script_title_input)
            setText(script?.title.orEmpty())
            setSelectAllOnFocus(true)
        }
        val enabledInput = Switch(this).apply {
            text = getString(R.string.dikciz_script_enabled)
            contentDescription = text
            isChecked = script?.enabled ?: true
        }
        val sourceInput = EditText(this).apply {
            hint = getString(R.string.dikciz_script_source_input)
            contentDescription = getString(R.string.dikciz_script_source_input)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = SCRIPT_EDITOR_MINIMUM_LINES
            setText(script?.source ?: if (language == DikcizScriptLanguage.JavaScript) {
                "function onEvent(event) {\n    return {status: \"Ready\"};\n}\n"
            } else DEFAULT_LUA_SCRIPT_SOURCE)
        }
        val stateInput = EditText(this).apply {
            hint = getString(R.string.dikciz_script_state_input)
            contentDescription = getString(R.string.dikciz_script_state_input)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = SCRIPT_STATE_EDITOR_MINIMUM_LINES
            setText(script?.state?.toString(SCRIPT_STATE_JSON_INDENTATION_SPACES) ?: DEFAULT_LUA_SCRIPT_STATE)
        }
        val scriptFiles = listOf(sourceInput, stateInput)
        val filePicker = editorFilePicker(scriptFiles, R.string.dikciz_script_editor_file)
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
            addView(titleInput)
            addView(enabledInput)
            addView(createWidgetTitle("Language: " + language.persistedValue))
            addView(filePicker)
            addView(sourceInput)
            addView(stateInput)
        }
        val exportButton = script?.let { savedScript ->
            Button(this).apply {
                text = getString(R.string.dikciz_script_export)
                contentDescription = text
                isAllCaps = false
                setOnClickListener { exportLuaScriptArchive(savedScript) }
            }.also(form::addView)
        }
        val dialog = DikcizDialogs.builder(this)
            .setTitle(if (script != null) R.string.dikciz_script_edit else if (language == DikcizScriptLanguage.JavaScript) {
                R.string.dikciz_script_create_javascript
            } else R.string.dikciz_script_create)
            .setView(ScrollView(this).apply { addView(form) })
            .setNegativeButton(R.string.dikciz_dialog_cancel, null)
            .setPositiveButton(R.string.dikciz_dialog_save, null)
            .create()
        if (script != null) {
            dialog.setButton(
                AlertDialog.BUTTON_NEUTRAL,
                getString(R.string.dikciz_script_delete),
                DialogInterface.OnClickListener { _, _ -> Unit },
            )
        }
        fun registerLuaScriptEditorAutomationViews() {
            if (script != null) {
                val deleteButton = dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
                deleteButton.setOnClickListener {
                    showLuaScriptDeleteConfirmation(
                        script,
                        dialog,
                        ::registerLuaScriptEditorAutomationViews,
                    )
                }
                registerAutomationView(SEMANTIC_LUA_SCRIPT_DELETE, deleteButton)
            }
            registerAutomationView(SEMANTIC_LUA_SCRIPT_TITLE, titleInput)
            registerAutomationView(SEMANTIC_LUA_SCRIPT_ENABLED, enabledInput)
            registerAutomationView(SEMANTIC_LUA_SCRIPT_FILE, filePicker)
            registerAutomationView(SEMANTIC_LUA_SCRIPT_SOURCE, sourceInput)
            registerAutomationView(SEMANTIC_LUA_SCRIPT_STATE, stateInput)
            registerAutomationView(SEMANTIC_LUA_SCRIPT_SAVE, dialog.getButton(AlertDialog.BUTTON_POSITIVE))
            exportButton?.let { button ->
                registerAutomationView(SEMANTIC_LUA_SCRIPT_EXPORT, button)
            }
            registerDialogCloseAutomationView(dialog)
            publishAutomationUIRendered()
        }
        dialog.setOnShowListener {
            val saveButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            saveButton.setOnClickListener {
                val state = parseLuaScriptEditorState(stateInput)
                if (state == null) {
                    revealEditorFile(filePicker, scriptFiles, stateInput)
                    return@setOnClickListener
                }
                val id = script?.id ?: newScriptIDOrShowError(titleInput.text.toString()) ?: return@setOnClickListener
                val source = sourceInput.text.toString()
                val limits = homeConfiguration?.limits ?: return@setOnClickListener
                val syntaxError = try {
                    homeConfigStore.validateScriptSource(source, id, limits)
                    when (language) {
                        DikcizScriptLanguage.Lua -> DikcizLuaRuntime().validateSyntax(id, source)
                        DikcizScriptLanguage.JavaScript -> DikcizJavaScriptRuntime.validateSyntax(id, source)
                    }
                } catch (error: HomeConfigException) {
                    error.message ?: getString(R.string.dikciz_script_source_invalid)
                }
                if (syntaxError != null) {
                    sourceInput.error = syntaxError
                    revealEditorFile(filePicker, scriptFiles, sourceInput)
                    return@setOnClickListener
                }
                val updatedScript = DikcizLuaScript(
                    id = id,
                    title = titleInput.text.toString(),
                    enabled = enabledInput.isChecked,
                    source = source,
                    state = state,
                    language = language,
                )
                val didSave = withSettingsBackPreserved { updateConfiguration { current ->
                    if (script == null) {
                        current.copy(scripts = current.scripts + updatedScript)
                    } else {
                        current.copy(
                            scripts = current.scripts.map { currentScript ->
                                if (currentScript.id == script.id) updatedScript else currentScript
                            },
                        )
                    }
                } }
                if (!didSave) {
                    return@setOnClickListener
                }
                dikcizLogger.info(
                    if (script == null) EVENT_LUA_SCRIPT_CREATED else EVENT_LUA_SCRIPT_EDITED,
                    mapOf(FIELD_SCRIPT_ID to updatedScript.id),
                )
                if (!popSettingsBack()) dialog.dismiss()
            }
            registerLuaScriptEditorAutomationViews()
        }
        showActiveDialog(dialog, settingsBack = SettingsBack.To(settingsReopen(::showLuaScriptManager))) {
            if (activeDialog !== dialog) {
                return@showActiveDialog
            }
            clearLuaScriptAutomationViews()
            publishAutomationUIRendered()
        }
    }

    private fun exportLuaScriptArchive(script: DikcizLuaScript) {
        val archive = try {
            val configuration = homeConfiguration ?: return
            homeConfigStore.exportLuaScriptArchive(script, configuration.limits)
        } catch (exception: HomeConfigException) {
            logLuaScriptArchiveFailure(EVENT_LUA_SCRIPT_EXPORT_FAILED, null, exception)
            Toast.makeText(this, R.string.dikciz_script_export_failed, Toast.LENGTH_LONG).show()
            return
        }
        dikcizLogger.info(
            EVENT_LUA_SCRIPT_EXPORTED,
            mapOf(
                FIELD_ARCHIVE_NAME to archive.name,
                FIELD_SCRIPT_ID to script.id,
            ),
        )
        Toast.makeText(
            this,
            getString(R.string.dikciz_script_exported, archive.absolutePath),
            Toast.LENGTH_LONG,
        ).show()
    }

    private fun logLuaScriptArchiveFailure(
        event: String,
        archive: File?,
        exception: HomeConfigException,
    ) {
        dikcizLogger.warn(
            event,
            buildMap {
                archive?.let { file -> put(FIELD_ARCHIVE_NAME, file.name) }
                put(FIELD_ERROR_CLASS, exception::class.java.simpleName)
                put(FIELD_ERROR_SUMMARY, exception.message.orEmpty())
            },
        )
    }

    private fun parseLuaScriptEditorState(stateInput: EditText): JSONObject? {
        return try {
            JSONObject(stateInput.text.toString())
        } catch (_: JSONException) {
            stateInput.error = getString(R.string.dikciz_script_state_invalid)
            null
        }
    }

    private fun showLuaScriptDeleteConfirmation(
        script: DikcizLuaScript,
        editorDialog: AlertDialog,
        restoreEditorAutomationViews: () -> Unit,
    ) {
        editorDialog.hide()
        clearLuaScriptAutomationViews()
        automationViews.remove(SEMANTIC_DIALOG_CLOSE)
        var didDelete = false
        val dialog = DikcizDialogs.builder(this)
            .setTitle(R.string.dikciz_script_delete)
            .setMessage(getString(R.string.dikciz_script_delete_message, script.title))
            .setNegativeButton(R.string.dikciz_dialog_cancel, null)
            .setPositiveButton(R.string.dikciz_script_delete, null)
            .create()
        dialog.setOnShowListener {
            val confirmButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            confirmButton.setOnClickListener {
                if (!withSettingsBackPreserved { updateConfiguration { current ->
                        current.copy(
                            scripts = current.scripts.filterNot { currentScript ->
                                currentScript.id == script.id
                            },
                        )
                    }
                }) {
                    return@setOnClickListener
                }
                didDelete = true
                dikcizLogger.info(EVENT_LUA_SCRIPT_DELETED, mapOf(FIELD_SCRIPT_ID to script.id))
                dialog.dismiss()
                // Pop before dismissing the editor: popSettingsBack
                // dismisses the active (editor) dialog with the
                // stack-clear suppressed. Dismissing the editor
                // first cleared the whole ancestor stack.
                if (!popSettingsBack()) {
                    editorDialog.dismiss()
                    showLuaScriptManager()
                }
            }
            registerAutomationView(SEMANTIC_LUA_SCRIPT_DELETE_CONFIRM, confirmButton)
            registerDialogCloseAutomationView(dialog)
            publishAutomationUIRendered()
        }
        dialog.setOnDismissListener {
            automationViews.remove(SEMANTIC_LUA_SCRIPT_DELETE_CONFIRM)
            automationViews.remove(SEMANTIC_DIALOG_CLOSE)
            if (didDelete) {
                publishAutomationUIRendered()
                return@setOnDismissListener
            }
            editorDialog.show()
            restoreEditorAutomationViews()
        }
        dialog.show()
        DikcizDialogs.style(dialog, positiveRole = DikcizButtonRole.Destructive)
    }

    private fun themeSelectionDescription(configuration: HomeConfiguration): String {
        val catalog = try {
            dikcizThemeStore.loadCatalog()
        } catch (_: HomeConfigException) {
            return getString(R.string.dikciz_theme_status_unavailable)
        }
        return themeSelectionDescription(configuration, catalog)
    }

    private fun themeSelectionDescription(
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

    private fun saveSettingsPages(
        titleInputs: Map<String, EditText>,
    ): Boolean {
        val blank = titleInputs.values.firstOrNull { it.text.isBlank() }
        if (blank != null) {
            blank.error = getString(R.string.dikciz_page_title_blank)
            blank.requestFocus()
            Toast.makeText(
                this,
                R.string.dikciz_page_title_blank,
                Toast.LENGTH_LONG,
            ).show()
            return false
        }
        val titles = titleInputs.mapValues { (_, input) -> input.text.toString().trim() }
        val didSave = updateConfiguration { currentConfiguration ->
            currentConfiguration.copy(
                pages = currentConfiguration.pages.map { page ->
                    page.copy(title = titles[page.id].orEmpty())
                },
            )
        }
        if (didSave) {
            dikcizLogger.info(
                EVENT_SETTINGS_PAGES_SAVED,
                mapOf(FIELD_PAGE_COUNT to titleInputs.size),
            )
        }
        return didSave
    }

    private fun saveSettingsGrid(gridInputs: Map<DikcizGridSetting, EditText>) {
        val configuration = homeConfiguration ?: return
        var candidate = configuration.nativeGrid
        gridInputs.forEach { (setting, input) ->
            val value = input.text.toString().trim().toIntOrNull()
            if (value == null || value < setting.minimum || value > setting.maximum) {
                dikcizLogger.warn(
                    EVENT_PAGE_GRID_REJECTED,
                    mapOf(
                        FIELD_REASON to REASON_GRID_VALUE_OUT_OF_RANGE,
                        FIELD_SETTING to setting.persistedValue,
                    ),
                )
                val message = getString(
                    R.string.dikciz_settings_grid_value_invalid,
                    getString(setting.labelResourceID),
                    setting.minimum,
                    setting.maximum,
                )
                input.error = message
                input.requestFocus()
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                return
            }
            input.error = null
            candidate = setting.write(candidate, value)
        }
        applyNativeGrid(candidate)
    }

    /**
     * Applies a page grid for every page at once.
     *
     * Reflows widgets and evicts overflow before saving the complete configuration.
     */
    private fun applyNativeGrid(grid: DikcizNativeGrid): Boolean {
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

    private fun reflowNativeGrid(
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

    private fun evictedGridWidgets(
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

    private fun showResetConfirmation(settingsBack: SettingsBack = SettingsBack.Clear) {
        val dialog = DikcizDialogs.builder(this)
            .setTitle(R.string.dikciz_reset_title)
            .setMessage(R.string.dikciz_reset_message)
            .setNegativeButton(R.string.dikciz_dialog_cancel, null)
            .setPositiveButton(R.string.dikciz_reset_confirm) { _, _ -> resetDikcizHome() }
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.let { resetButton ->
                registerAutomationView(SEMANTIC_SETTINGS_RESET_CONFIRM, resetButton)
                publishAutomationUIRendered()
            }
        }
        showActiveDialog(
            dialog,
            settingsBack = settingsBack,
            positiveRole = DikcizButtonRole.Destructive,
        ) {
            automationViews.remove(SEMANTIC_SETTINGS_RESET_CONFIRM)
            publishAutomationUIRendered()
        }
    }

    private fun resetDikcizHome() {
        try {
            resetToBundledConfiguration(
                DikcizUndoContext.fromActor(DikcizActor.ownerUi("settings"), "reset"),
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

    private fun resetToBundledConfiguration(undo: DikcizUndoContext): HomeConfiguration {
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

    private fun restartInMode(shouldUseSafeMode: Boolean) {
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

    private fun showEditAppWidgetDialog(widget: AppHomeWidget) {
        val titleInput = EditText(this).apply {
            hint = getString(R.string.dikciz_dialog_title_hint)
            contentDescription = getString(R.string.dikciz_dialog_app_widget_title_input)
            setText(widget.title)
            setSelectAllOnFocus(true)
        }
        val displayStyleButtons = AppWidgetDisplayStyle.entries.associateWith { displayStyle ->
            RadioButton(this).apply {
                id = View.generateViewId()
                text = appWidgetDisplayStyleLabel(displayStyle)
                contentDescription = getString(
                    R.string.dikciz_dialog_app_widget_display_style_option,
                    appWidgetDisplayStyleLabel(displayStyle),
                )
                isChecked = widget.displayStyle == displayStyle
            }
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
            addView(titleInput)
            addView(createSettingsSectionHeading(getString(R.string.dikciz_dialog_app_widget_display_style)))
            addView(RadioGroup(this@DikcizHomeActivity).apply {
                orientation = RadioGroup.VERTICAL
                contentDescription = getString(R.string.dikciz_dialog_app_widget_display_style)
                displayStyleButtons.values.forEach(::addView)
            })
        }
        val dialog = DikcizDialogs.builder(this)
            .setTitle(R.string.dikciz_dialog_edit_app)
            .setView(form)
            .setNegativeButton(R.string.dikciz_dialog_cancel, null)
            .setNeutralButton(R.string.dikciz_dialog_retarget_app, null)
            .setPositiveButton(R.string.dikciz_dialog_save, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                dialog.dismiss()
                showAppShortcutRetargetPicker(widget)
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val displayStyle = displayStyleButtons.entries
                    .firstOrNull { (_, button) -> button.isChecked }
                    ?.key
                    ?: widget.displayStyle
                if (!updateSelectedPage { page ->
                        page.replaceWidget(widget.id) { currentWidget ->
                            (currentWidget as AppHomeWidget).copy(
                                title = titleInput.text.toString(),
                                displayStyle = displayStyle,
                            )
                        }
                    }
                ) {
                    return@setOnClickListener
                }
                dikcizLogger.info(
                    EVENT_APP_WIDGET_EDITED,
                    mapOf(
                        FIELD_DISPLAY_STYLE to displayStyle.persistedValue,
                        FIELD_WIDGET_ID to widget.id,
                    ),
                )
                dialog.dismiss()
            }
        }
        showActiveDialog(
            dialog,
            onShown = {
                clearWidgetEditorAutomationViews()
                registerWidgetEditorAutomationView(
                    widgetEditorSemanticID(widget.id, SEMANTIC_EDITOR_TITLE),
                    titleInput,
                )
                displayStyleButtons.forEach { (displayStyle, button) ->
                    registerWidgetEditorAutomationView(
                        widgetEditorDisplayStyleSemanticID(widget.id, displayStyle),
                        button,
                    )
                }
                registerWidgetEditorAutomationView(
                    widgetEditorSemanticID(widget.id, SEMANTIC_EDITOR_RETARGET),
                    dialog.getButton(AlertDialog.BUTTON_NEUTRAL),
                )
                registerWidgetEditorAutomationView(
                    widgetEditorSemanticID(widget.id, SEMANTIC_EDITOR_SAVE),
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE),
                )
            },
            onDismiss = ::clearWidgetEditorAutomationViews,
        )
    }

    private fun showEditAppGroupDialog(widget: AppGroupHomeWidget) {
        showAppGroupDialog(null, widget)
    }

    private fun showAppGroupDialog(
        target: WidgetInsertionTarget?,
        existingWidget: AppGroupHomeWidget?,
    ) {
        val configuration = homeConfiguration ?: return
        val titleInput = EditText(this).apply {
            hint = getString(R.string.dikciz_dialog_title_hint)
            contentDescription = getString(R.string.dikciz_dialog_app_group_title_input)
            setText(existingWidget?.title ?: getString(R.string.dikciz_app_group_widget_title))
            setSelectAllOnFocus(true)
        }
        val hidden = configuration.frecency.hiddenPackages
        val selectableApplications = launchableApps()
            .filter { it.component.packageName !in hidden }
            .mapNotNull { application ->
            val component = application.component.flattenToShortString()
            if (component.length > configuration.limits.maxComponentCharacters) {
                null
            } else {
                application to component
            }
        }
        val selection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val checkboxes = selectableApplications.map { (application, component) ->
            CheckBox(this).apply {
                text = application.label
                contentDescription = getString(
                    R.string.dikciz_dialog_app_group_member_input,
                    application.label,
                )
                isChecked = component in existingWidget?.components.orEmpty()
                selection.addView(this)
            } to component
        }
        val visibleComponents = checkboxes.map { (_, component) -> component }.toSet()
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
            addView(titleInput)
            addView(TextView(this@DikcizHomeActivity).apply {
                text = getString(R.string.dikciz_dialog_app_group_members)
            })
            addView(ScrollView(this@DikcizHomeActivity).apply { addView(selection) })
        }
        val dialog = DikcizDialogs.builder(this)
            .setTitle(
                if (existingWidget == null) {
                    R.string.dikciz_dialog_add_app_group
                } else {
                    R.string.dikciz_dialog_edit_app_group
                },
            )
            .setView(form)
            .setNegativeButton(R.string.dikciz_dialog_cancel, null)
            .setPositiveButton(R.string.dikciz_dialog_save, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val components = buildList {
                    existingWidget?.components
                        ?.filterNot(visibleComponents::contains)
                        ?.let(::addAll)
                    checkboxes.forEach { (checkbox, component) ->
                        if (checkbox.isChecked) {
                            add(component)
                        }
                    }
                }
                if (components.isEmpty() || components.size > AppGroupLimits.MAXIMUM_COMPONENTS) {
                    Toast.makeText(this, R.string.dikciz_app_group_rejected, Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                if (existingWidget == null) {
                    val insertionTarget = target ?: return@setOnClickListener
                    val widgetID = newWidgetIDOrShowError(titleInput.text.toString())
                        ?: return@setOnClickListener
                    val appGroup = AppGroupHomeWidget(
                        id = widgetID,
                        title = titleInput.text.toString(),
                        components = components,
                        enabled = true,
                        cell = requestedCell(DikcizWidgetSpans.APP_GROUP),
                    )
                    if (insertWidget(insertionTarget, appGroup)) {
                        dikcizLogger.info(
                            EVENT_APP_GROUP_CREATED,
                            mapOf(FIELD_COMPONENT_COUNT to components.size),
                        )
                        dialog.dismiss()
                    }
                    return@setOnClickListener
                }
                if (updateSelectedPage { page ->
                        page.replaceWidget(existingWidget.id) { currentWidget ->
                            (currentWidget as AppGroupHomeWidget).copy(
                                title = titleInput.text.toString(),
                                components = components,
                            )
                        }
                    }
                ) {
                    dikcizLogger.info(
                        EVENT_APP_GROUP_EDITED,
                        mapOf(
                            FIELD_COMPONENT_COUNT to components.size,
                            FIELD_WIDGET_ID to existingWidget.id,
                        ),
                    )
                    dialog.dismiss()
                }
            }
        }
        showActiveDialog(
            dialog,
            onShown = {
                clearWidgetEditorAutomationViews()
                existingWidget?.let { widget ->
                    registerWidgetEditorAutomationView(
                        widgetEditorSemanticID(widget.id, SEMANTIC_EDITOR_TITLE),
                        titleInput,
                    )
                    registerWidgetEditorAutomationView(
                        widgetEditorSemanticID(widget.id, SEMANTIC_EDITOR_SAVE),
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE),
                    )
                }
            },
            onDismiss = ::clearWidgetEditorAutomationViews,
        )
    }

    private fun showAppShortcutRetargetPicker(widget: AppHomeWidget) {
        val pickerID = appRetargetPickerSemanticID(widget.id)
        val queryInput = EditText(this).apply {
            hint = getString(R.string.dikciz_widget_picker_search)
            contentDescription = getString(R.string.dikciz_widget_picker_search)
        }
        val categoryContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
            addView(queryInput)
            addView(ScrollView(this@DikcizHomeActivity).apply {
                addView(categoryContainer)
            })
        }
        lateinit var dialog: AlertDialog
        fun retarget(application: DikcizLaunchableApp) {
            val component = appShortcutComponent(application) ?: return
            if (!updateSelectedPage { page ->
                    page.replaceWidget(widget.id) { currentWidget ->
                        (currentWidget as AppHomeWidget).copy(component = component)
                    }
                }
            ) {
                return
            }
            dikcizLogger.info(
                EVENT_APP_SHORTCUT_RETARGETED,
                mapOf(
                    FIELD_COMPONENT_PACKAGE to application.component.packageName,
                    FIELD_WIDGET_ID to widget.id,
                ),
            )
            dialog.dismiss()
        }
        fun renderCategories(query: String) {
            clearPrimaryWidgetPickerAutomationViews()
            registerWidgetPickerAutomationView(pickerSearchSemanticID(pickerID), queryInput)
            categoryContainer.removeAllViews()
            widgetPickerCatalogue.appShortcutPickerCategories().forEach { category ->
                val matchingEntries = category.entries.filter { entry ->
                    widgetPickerCatalogue.categoryMatchesQuery(category, entry, query)
                }
                if (matchingEntries.isEmpty()) {
                    return@forEach
                }
                addWidgetPickerCategory(
                    categoryContainer,
                    pickerID,
                    category,
                    matchingEntries,
                    query.isNotBlank(),
                    R.string.dikciz_dialog_retarget_app_entry,
                ) { entry ->
                    val application = (entry as? AppWidgetPickerEntry)?.application ?: return@addWidgetPickerCategory
                    retarget(application)
                }
            }
        }
        dialog = DikcizDialogs.builder(this)
            .setTitle(R.string.dikciz_dialog_retarget_app)
            .setView(form)
            .setNegativeButton(R.string.dikciz_dialog_cancel, null)
            .create()
        queryInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(value: CharSequence?, start: Int, count: Int, after: Int) = Unit

            override fun onTextChanged(value: CharSequence?, start: Int, before: Int, count: Int) {
                renderCategories(value?.toString().orEmpty())
            }

            override fun afterTextChanged(value: Editable?) = Unit
        })
        showActiveDialog(
            dialog,
            onShown = { renderCategories(EMPTY_QUERY) },
            onDismiss = ::clearPrimaryWidgetPickerAutomationViews,
        )
    }

    private fun showEditProviderWidgetDialog(widget: ProviderHomeWidget) {
        val titleInput = EditText(this).apply {
            hint = getString(R.string.dikciz_dialog_title_hint)
            contentDescription = getString(R.string.dikciz_dialog_provider_widget_title_input)
            setText(widget.title)
            setSelectAllOnFocus(true)
        }
        val providerInfo = providerInfoFor(widget)
        val dialogBuilder = DikcizDialogs.builder(this)
            .setTitle(R.string.dikciz_dialog_edit_provider)
            .setView(titleInput)
            .setNegativeButton(R.string.dikciz_dialog_cancel, null)
            .setPositiveButton(R.string.dikciz_dialog_save, null)
        if (providerInfo?.configure != null) {
            dialogBuilder.setNeutralButton(R.string.dikciz_dialog_reconfigure_provider, null)
        }
        val dialog = dialogBuilder.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
                dialog.dismiss()
                requestProviderReconfiguration(widget, providerInfo)
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (!updateSelectedPage { page ->
                        page.replaceWidget(widget.id) { currentWidget ->
                            (currentWidget as ProviderHomeWidget).copy(
                                title = titleInput.text.toString(),
                            )
                        }
                    }
                ) {
                    return@setOnClickListener
                }
                dikcizLogger.info(EVENT_PROVIDER_WIDGET_EDITED, mapOf(FIELD_WIDGET_ID to widget.id))
                dialog.dismiss()
            }
        }
        showActiveDialog(
            dialog,
            onShown = {
                clearWidgetEditorAutomationViews()
                registerWidgetEditorAutomationView(
                    widgetEditorSemanticID(widget.id, SEMANTIC_EDITOR_TITLE),
                    titleInput,
                )
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.let { reconfigureButton ->
                    registerWidgetEditorAutomationView(
                        widgetEditorSemanticID(widget.id, SEMANTIC_EDITOR_RECONFIGURE),
                        reconfigureButton,
                    )
                }
                registerWidgetEditorAutomationView(
                    widgetEditorSemanticID(widget.id, SEMANTIC_EDITOR_SAVE),
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE),
                )
            },
            onDismiss = ::clearWidgetEditorAutomationViews,
        )
    }

    private fun providerInfoFor(widget: ProviderHomeWidget): AppWidgetProviderInfo? {
        return appWidgetManager.getAppWidgetInfo(widget.appWidgetID)?.takeIf { providerInfo ->
            providerInfo.provider.flattenToString() == widget.provider
        }
    }

    private fun requestProviderReconfiguration(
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

    private fun providerReconfigurationFailed(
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

    private fun showWidgetPicker(page: HomePage, insertionIndex: Int) {
        showWidgetPicker(
            target = WidgetInsertionTarget(page.id, insertionIndex),
            deletablePage = page,
        )
    }

    private fun showWidgetPicker(
        target: WidgetInsertionTarget,
        deletablePage: HomePage? = null,
    ) {
        val targetPage = homeConfiguration?.pages?.firstOrNull { it.id == target.pageID } ?: return
        if (targetPage.locked) {
            return
        }
        val packages = loadHtmlWidgetPickerPackages()
        val pickerID = widgetPickerSemanticID(target.pageID)
        val isTargetPageFull = isPageFull(targetPage)
        val pageFullNotice = TextView(this).apply {
            contentDescription = text
            setTextColor(getColor(R.color.dikciz_muted_foreground))
        }
        val queryInput = EditText(this).apply {
            hint = getString(R.string.dikciz_widget_picker_search)
            contentDescription = getString(R.string.dikciz_widget_picker_search)
            visibility = if (isTargetPageFull) View.GONE else View.VISIBLE
        }
        val categoryContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
            addView(pageFullNotice)
            addView(queryInput)
            addView(ScrollView(this@DikcizHomeActivity).apply {
                addView(categoryContainer)
            })
        }
        lateinit var dialog: AlertDialog
        fun selectEntry(entry: WidgetPickerEntry) {
            dialog.dismiss()
            when (entry) {
                is NativeWidgetPickerEntry -> when (entry.type) {
                    NativeWidgetType.Html -> addEmptyHtmlWidget(target)
                    NativeWidgetType.ScriptDashboard -> addScriptDashboardWidget(target)
                }
                is HtmlWidgetPickerEntry -> showHtmlWidgetPackagePreview(target, entry.packageValue)
                is AppWidgetPickerEntry -> addAppShortcut(target, entry.application)
                is ProviderWidgetPickerEntry -> beginProviderWidgetAddition(target, entry.providerInfo)
            }
        }
        fun renderCategories(query: String) {
            clearPrimaryWidgetPickerAutomationViews()
            registerWidgetPickerAutomationView(pickerSearchSemanticID(pickerID), queryInput)
            categoryContainer.removeAllViews()
            val currentPage = homeConfiguration?.pages?.firstOrNull { it.id == target.pageID }
            if (currentPage == null || isPageFull(currentPage)) {
                // Naming the reason here is the point: the user must not walk a package
                // chain only to be refused at the end.
                pageFullNotice.text = getString(R.string.dikciz_grid_page_full)
                pageFullNotice.contentDescription = pageFullNotice.text
                pageFullNotice.visibility = View.VISIBLE
                registerWidgetPickerAutomationView(
                    pickerPageFullSemanticID(pickerID),
                    pageFullNotice,
                )
                dikcizLogger.info(
                    EVENT_WIDGET_PICKER_PAGE_FULL,
                    mapOf(FIELD_PAGE_ID to target.pageID),
                )
                return
            }
            pageFullNotice.visibility = View.GONE
            widgetPickerCatalogue.widgetPickerCategories(packages).forEach { category ->
                val matchingEntries = category.entries.filter { entry ->
                    widgetPickerCatalogue.categoryMatchesQuery(category, entry, query)
                }
                val matchingApplications = category.applications.filter { application ->
                    widgetPickerCatalogue.applicationMatchesQuery(category, application, query)
                }
                if (matchingEntries.isEmpty() && matchingApplications.isEmpty()) {
                    return@forEach
                }
                if (matchingApplications.isNotEmpty()) {
                    addWidgetPickerApplicationCategory(
                        categoryContainer,
                        pickerID,
                        category,
                        matchingApplications,
                        query.isNotBlank(),
                        onEntrySelected = ::selectEntry,
                    )
                    return@forEach
                }
                addWidgetPickerCategory(
                    categoryContainer,
                    pickerID,
                    category,
                    matchingEntries,
                    query.isNotBlank(),
                    onEntrySelected = ::selectEntry,
                )
            }
            if (deletablePage?.widgets?.isEmpty() == true) {
                categoryContainer.addView(Button(this).apply {
                    DikcizUiStyle.button(this)
                    text = getString(R.string.dikciz_delete_empty_page)
                    setOnClickListener {
                        dialog.dismiss()
                        deletePage(deletablePage)
                    }
                })
            }
        }
        dialog = DikcizDialogs.builder(this)
            .setTitle(R.string.dikciz_widget_picker_title)
            .setView(form)
            .setNegativeButton(R.string.dikciz_dialog_cancel, null)
            .create()
        queryInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(value: CharSequence?, start: Int, count: Int, after: Int) = Unit

            override fun onTextChanged(value: CharSequence?, start: Int, before: Int, count: Int) {
                renderCategories(value?.toString().orEmpty())
            }

            override fun afterTextChanged(value: Editable?) = Unit
        })
        dikcizLogger.info(
            EVENT_WIDGET_PICKER_OPENED,
            mapOf(FIELD_INSERTION_TARGET to target::class.simpleName.orEmpty()),
        )
        showActiveDialog(
            dialog,
            onShown = { renderCategories(EMPTY_QUERY) },
            onDismiss = ::clearPrimaryWidgetPickerAutomationViews,
        )
    }

    /**
     * Pop to the parent settings page. Reopen is posted so it never
     * runs inside cancel/dismiss/render reentrancy. Returns false at
     * the root (Back then exits settings as before).
     */
    private fun popSettingsBack(): Boolean {
        val reopen = settingsBackStack.pop() ?: return false
        suppressSettingsBackClear = true
        activeDialog?.dismiss()
        suppressSettingsBackClear = false
        mainHandler.post { reopen() }
        return true
    }

    /** Run a config mutation (which renders and clears the stack)
     *  without losing the settings ancestor chain. */
    private fun <T> withSettingsBackPreserved(block: () -> T): T {
        val snapshot = settingsBackStack.snapshot()
        val result = block()
        settingsBackStack.restore(snapshot)
        return result
    }

    private fun showActiveDialog(
        dialog: AlertDialog,
        hiddenPackage: String? = null,
        policyDialog: Boolean = false,
        settingsBack: SettingsBack = SettingsBack.Clear,
        positiveRole: DikcizButtonRole? = null,
        neutralRole: DikcizButtonRole = DikcizButtonRole.Neutral,
        onShown: () -> Unit = {},
        onDismiss: () -> Unit = {},
    ) {
        // Self-refresh preservation: a settings page that re-shows
        // itself (policy/data/tsnet after an action) replaces the
        // dialog wholesale, which used to reset scroll and focus
        // to the top. Capture both from the outgoing dialog and
        // restore them when the incoming dialog re-registers the
        // same focused semantic ID. Only a self-refresh qualifies
        // (SettingsBack.Keep with an outgoing dialog still up):
        // navigating to another page (To/Clear, or a Keep
        // sub-dialog with a different title) must not inherit the
        // previous page's scroll or steal focus, and the restored
        // view must be a descendant of the incoming dialog.
        val outgoing = activeDialog
            .takeIf { settingsBack == SettingsBack.Keep }
        val outgoingTitle = outgoing?.let(::dialogTitleText)
        val outgoingFocusedID = outgoing?.window?.decorView?.findFocus()
            ?.let { focused ->
                automationViews.entries
                    .firstOrNull { it.value === focused }?.key
            }
        val outgoingScrollY = outgoing?.window?.decorView
            ?.let { findFirstScrollView(it)?.scrollY }
        suppressSettingsBackClear = true
        activeDialog?.dismiss()
        suppressSettingsBackClear = false
        settingsBackStack.apply(settingsBack)
        activeDialog = dialog
        activeDialogHiddenPackage = hiddenPackage
        activeDialogReferencesHidden = false
        activeDialogIsPolicy = policyDialog
        if (policyDialog) {
            securityDialogShownAtUptime = SystemClock.uptimeMillis()
        }
        if (!policyDialog) {
            // A non-policy dialog replaces the policy dialog: its
            // semantic views are stale from this moment.
            deregisterPolicySemanticViews()
        }
        dialog.setOnCancelListener { popSettingsBack() }
        dialog.setOnDismissListener {
            if (activeDialog === dialog && !suppressSettingsBackClear) {
                // Close/Cancel button or programmatic dismiss exits
                // settings entirely; replacement and Back-pop are
                // suppressed above and keep the stack.
                settingsBackStack.clear()
            }
            if (activeDialog === dialog) {
                automationViews.remove(SEMANTIC_DIALOG_CLOSE)
                deregisterPolicySemanticViews()
            }
            onDismiss()
            if (activeDialog === dialog) {
                activeDialog = null
                activeDialogHiddenPackage = null
                activeDialogReferencesHidden = false
                activeDialogIsPolicy = false
            }
            publishAutomationUIRendered()
        }
        dialog.show()
        DikcizDialogs.style(dialog, positiveRole, neutralRole)
        registerDialogCloseAutomationView(dialog)
        // Dialog bounds settle after the first layout pass, which
        // can follow the publish below; republish on layout (and
        // once posted) so the published whole-dialog rectangle is
        // the drawn one, never a pre-layout empty/stale rect.
        dialog.window?.decorView?.let { decor ->
            decor.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                if (activeDialog === dialog) publishHiddenAppProtection()
            }
            decor.post {
                if (activeDialog === dialog) publishHiddenAppProtection()
            }
        }
        onShown()
        if (outgoingFocusedID != null && outgoingScrollY != null &&
            outgoingTitle != null
        ) {
            val restored = automationViews[outgoingFocusedID]
            if (restored != null) {
                dialog.window?.decorView?.post {
                    if (activeDialog !== dialog) return@post
                    val decor = dialog.window?.decorView ?: return@post
                    // Same dialog (same title on a Keep refresh)
                    // and the restored view inside it; otherwise
                    // this is a different page and scroll/focus
                    // start fresh.
                    if (dialogTitleText(dialog) != outgoingTitle) {
                        return@post
                    }
                    if (!isDescendantOf(restored, decor)) return@post
                    findFirstScrollView(decor)
                        ?.scrollTo(NO_PADDING, outgoingScrollY)
                    restored.requestFocus()
                }
            }
        }
        publishAutomationUIRendered()
    }

    private fun dialogTitleText(dialog: AlertDialog): String? =
        dialog.window?.decorView
            ?.findViewById<TextView>(android.R.id.title)
            ?.text?.toString()?.takeIf { it.isNotBlank() }

    private fun isDescendantOf(view: View, ancestor: View): Boolean {
        var current: View? = view
        while (current != null) {
            if (current === ancestor) return true
            current = current.parent as? View
        }
        return false
    }

    private fun findFirstScrollView(view: View): ScrollView? {
        if (view is ScrollView) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                findFirstScrollView(view.getChildAt(index))?.let { return it }
            }
        }
        return null
    }

    private fun registerDialogCloseAutomationView(dialog: AlertDialog) {
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.let { closeButton ->
            registerAutomationView(SEMANTIC_DIALOG_CLOSE, closeButton)
        }
    }

    private fun addWidgetPickerCategory(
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

    private fun addWidgetPickerApplicationCategory(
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

    private fun loadHtmlWidgetPickerPackages(): List<DikcizHtmlWidgetPackage> {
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

    private fun addEmptyHtmlWidget(target: WidgetInsertionTarget) {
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

    @SuppressLint("SetJavaScriptEnabled")
    private fun showHtmlWidgetPackagePreview(
        target: WidgetInsertionTarget,
        packageValue: DikcizHtmlWidgetPackage,
    ) {
        val pickerID = htmlWidgetPackagePickerSemanticID(target.pageID)
        val preview = WebView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = false
            android.webkit.CookieManager.getInstance().setAcceptCookie(false)
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.blockNetworkLoads = true
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    return true
                }
            }
            loadDataWithBaseURL(
                "${DikcizWidgetOrigin.origin(DikcizWidgetOriginKind.Preview, packageValue.id)}" +
                "/${packageValue.id}/$HTML_WIDGET_PREVIEW_DOCUMENT",
                htmlWidgetPreviewDocument(packageValue),
                HTML_WIDGET_PREVIEW_MIME,
                HTML_WIDGET_PREVIEW_CHARSET,
                null,
            )
        }
        val dialog = DikcizDialogs.builder(this)
            .setTitle(getString(R.string.dikciz_html_widget_preview_title, packageValue.title))
            .setView(preview)
            .setNegativeButton(R.string.dikciz_dialog_cancel, null)
            .setPositiveButton(R.string.dikciz_html_widget_load, null)
            .create()
        dialog.setOnShowListener {
            val loadButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            loadButton.setOnClickListener {
                if (addHtmlWidget(target, packageValue)) {
                    dialog.dismiss()
                }
            }
            registerWidgetPickerAutomationView(
                htmlWidgetPackageLoadSemanticID(pickerID, packageValue.id),
                loadButton,
            )
        }
        dikcizLogger.info(
            EVENT_HTML_WIDGET_PREVIEW_OPENED,
            mapOf(FIELD_PAGE_ID to target.pageID, FIELD_WIDGET_PACKAGE_ID to packageValue.id),
        )
        showActiveDialog(
            dialog,
            onDismiss = {
                preview.destroy()
                clearHtmlWidgetPackagePreviewAutomationViews()
            },
        )
    }

    private fun htmlWidgetPreviewDocument(packageValue: DikcizHtmlWidgetPackage): String {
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

    private fun addHtmlWidget(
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

    private fun showHtmlWidgetManager(page: HomePage) {
        val widgets = page.widgets.filterIsInstance<HtmlHomeWidget>()
        val widgetButtons = mutableMapOf<HtmlHomeWidget, Button>()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        }
        if (widgets.isEmpty()) {
            content.addView(TextView(this).apply {
                text = getString(R.string.dikciz_html_widget_manager_empty)
                contentDescription = text
            })
        } else {
            widgets.forEach { widget ->
                content.addView(Button(this).apply {
                    text = getString(
                        R.string.dikciz_widget_reference_label,
                        widget.title,
                        page.scriptWidgetAddress(widget).persistedValue,
                        widget.id,
                    )
                    contentDescription = text
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    isAllCaps = false
                    setOnClickListener { showEditHtmlWidgetDialog(page.id, widget) }
                    widgetButtons[widget] = this
                })
            }
        }
        val dialog = DikcizDialogs.builder(this)
            .setTitle(R.string.dikciz_html_widget_manager_title)
            .setView(ScrollView(this).apply { addView(content) })
            .setNegativeButton(R.string.dikciz_dialog_close, null)
            .create()
        showActiveDialog(
            dialog,
            onShown = {
                clearWidgetEditorAutomationViews()
                widgetButtons.forEach { (widget, button) ->
                    registerWidgetEditorAutomationView(
                        widgetEditorSemanticID(widget.id, SEMANTIC_EDITOR_OPEN),
                        button,
                    )
                }
            },
            onDismiss = ::clearWidgetEditorAutomationViews,
        )
    }

    private fun showEditHtmlWidgetDialog(pageID: String, widget: HtmlHomeWidget) {
        val currentWidget = homeConfiguration
            ?.pages
            ?.firstOrNull { page -> page.id == pageID }
            ?.findWidget(widget.id) as? HtmlHomeWidget ?: return
        val titleInput = EditText(this).apply {
            hint = getString(R.string.dikciz_dialog_title_hint)
            contentDescription = getString(R.string.dikciz_dialog_title_hint)
            setText(currentWidget.title)
            setSelectAllOnFocus(true)
            styleHtmlWidgetEditorInput(this, isSourceCode = false)
        }
        val htmlInput = EditText(this).apply {
            hint = getString(R.string.dikciz_html_widget_html_input)
            contentDescription = getString(R.string.dikciz_html_widget_html_input)
            minLines = HTML_WIDGET_SOURCE_MINIMUM_LINES
            maxLines = HTML_WIDGET_SOURCE_MAXIMUM_LINES
            setText(currentWidget.html)
            setSelectAllOnFocus(true)
            styleHtmlWidgetEditorInput(this, isSourceCode = true)
        }
        val cssInput = EditText(this).apply {
            hint = getString(R.string.dikciz_html_widget_css_input)
            contentDescription = getString(R.string.dikciz_html_widget_css_input)
            minLines = HTML_WIDGET_SOURCE_MINIMUM_LINES
            maxLines = HTML_WIDGET_SOURCE_MAXIMUM_LINES
            setText(currentWidget.css)
            setSelectAllOnFocus(true)
            styleHtmlWidgetEditorInput(this, isSourceCode = true)
        }
        val javascriptInput = EditText(this).apply {
            hint = getString(R.string.dikciz_html_widget_javascript_input)
            contentDescription = getString(R.string.dikciz_html_widget_javascript_input)
            minLines = HTML_WIDGET_SOURCE_MINIMUM_LINES
            maxLines = HTML_WIDGET_SOURCE_MAXIMUM_LINES
            setText(currentWidget.javascript)
            setSelectAllOnFocus(true)
            styleHtmlWidgetEditorInput(this, isSourceCode = true)
        }
        val stateInput = EditText(this).apply {
            hint = getString(R.string.dikciz_html_widget_state_input)
            contentDescription = getString(R.string.dikciz_html_widget_state_input)
            minLines = HTML_WIDGET_STATE_MINIMUM_LINES
            maxLines = HTML_WIDGET_SOURCE_MAXIMUM_LINES
            setText(currentWidget.serializedState)
            setSelectAllOnFocus(true)
            styleHtmlWidgetEditorInput(this, isSourceCode = true)
        }
        val autoFitHeightInput = CheckBox(this).apply {
            text = getString(R.string.dikciz_html_widget_auto_fit_height)
            contentDescription = text
            isChecked = currentWidget.heightMode == HtmlWidgetHeightMode.Content
        }
        val packageIDInput = EditText(this).apply {
            hint = getString(R.string.dikciz_html_widget_package_id_input)
            contentDescription = getString(R.string.dikciz_html_widget_package_id_input)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setText(currentWidget.id)
            setSelectAllOnFocus(true)
            styleHtmlWidgetEditorInput(this, isSourceCode = false)
        }
        val saveToLibraryButton = Button(this).apply {
            text = getString(R.string.dikciz_html_widget_save_to_library)
            contentDescription = text
            isAllCaps = false
        }
        val sourceFields = listOf(htmlInput, cssInput, javascriptInput, stateInput)
        val sourcePicker = editorFilePicker(sourceFields, R.string.dikciz_widget_editor_file)
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
            addView(createWidgetTitle(getString(R.string.dikciz_dialog_title_hint)))
            addView(titleInput)
            addView(sourcePicker)
            sourceFields.forEach { addView(it) }
            addView(autoFitHeightInput)
            addView(createWidgetTitle(getString(R.string.dikciz_html_widget_package_id_input)))
            addView(packageIDInput)
            addView(saveToLibraryButton)
        }
        val dialog = DikcizDialogs.builder(this)
            .setTitle(R.string.dikciz_html_widget_edit_title)
            .setView(ScrollView(this).apply { addView(form) })
            .setNegativeButton(R.string.dikciz_dialog_cancel, null)
            .setPositiveButton(R.string.dikciz_dialog_save, null)
            .create()
        fun editedWidget(): HtmlHomeWidget? {
            val state = try {
                JSONObject(stateInput.text.toString())
            } catch (_: JSONException) {
                stateInput.error = getString(R.string.dikciz_html_widget_state_invalid)
                revealEditorFile(sourcePicker, sourceFields, stateInput)
                return null
            }
            return currentWidget.copy(
                title = titleInput.text.toString(),
                html = htmlInput.text.toString(),
                itemStates = DikcizHtmlWidgetStateStore.initialStates(htmlInput.text.toString(), currentWidget.itemStates),
                css = cssInput.text.toString(),
                javascript = javascriptInput.text.toString(),
                state = state,
                heightMode = if (autoFitHeightInput.isChecked) {
                    HtmlWidgetHeightMode.Content
                } else {
                    HtmlWidgetHeightMode.Fixed
                },
            )
        }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val edited = editedWidget() ?: return@setOnClickListener
                if (!updateConfiguration { configuration ->
                        configuration.replacePage(pageID) { page ->
                            page.replaceWidget(currentWidget.id) { current ->
                                if (current is HtmlHomeWidget) edited else current
                            }
                        }
                    }
                ) {
                    return@setOnClickListener
                }
                dikcizLogger.info(EVENT_HTML_WIDGET_EDITED, mapOf(FIELD_WIDGET_ID to currentWidget.id))
                dialog.dismiss()
            }
            saveToLibraryButton.setOnClickListener {
                val edited = editedWidget() ?: return@setOnClickListener
                saveHtmlWidgetToLibrary(edited, packageIDInput.text.toString())
            }
            clearWidgetEditorAutomationViews()
            registerWidgetEditorAutomationView(widgetEditorSemanticID(currentWidget.id, SEMANTIC_EDITOR_FILE), sourcePicker)
            registerWidgetEditorAutomationView(
                widgetEditorSemanticID(currentWidget.id, SEMANTIC_EDITOR_TITLE),
                titleInput,
            )
            registerWidgetEditorAutomationView(
                widgetEditorSemanticID(currentWidget.id, SEMANTIC_EDITOR_HTML),
                htmlInput,
            )
            registerWidgetEditorAutomationView(
                widgetEditorSemanticID(currentWidget.id, SEMANTIC_EDITOR_CSS),
                cssInput,
            )
            registerWidgetEditorAutomationView(
                widgetEditorSemanticID(currentWidget.id, SEMANTIC_EDITOR_JAVASCRIPT),
                javascriptInput,
            )
            registerWidgetEditorAutomationView(
                widgetEditorSemanticID(currentWidget.id, SEMANTIC_EDITOR_STATE),
                stateInput,
            )
            registerWidgetEditorAutomationView(
                widgetEditorSemanticID(currentWidget.id, SEMANTIC_EDITOR_AUTO_FIT_HEIGHT),
                autoFitHeightInput,
            )
            registerWidgetEditorAutomationView(
                widgetEditorSemanticID(currentWidget.id, SEMANTIC_EDITOR_PACKAGE_ID),
                packageIDInput,
            )
            registerWidgetEditorAutomationView(
                widgetEditorSemanticID(currentWidget.id, SEMANTIC_EDITOR_SAVE_TO_LIBRARY),
                saveToLibraryButton,
            )
            registerWidgetEditorAutomationView(
                widgetEditorSemanticID(currentWidget.id, SEMANTIC_EDITOR_SAVE),
                dialog.getButton(AlertDialog.BUTTON_POSITIVE),
            )
        }
        showActiveDialog(dialog, onDismiss = ::clearWidgetEditorAutomationViews)
    }

    private fun editorFilePicker(fields: List<EditText>, descriptionID: Int): Spinner {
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

    private fun revealEditorFile(picker: Spinner, fields: List<EditText>, target: EditText) {
        picker.setSelection(fields.indexOf(target))
        fields.forEach { it.visibility = if (it === target) View.VISIBLE else View.GONE }
        target.requestFocus()
    }

    private fun saveHtmlWidgetToLibrary(widget: HtmlHomeWidget, packageID: String) {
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

    private fun addScriptDashboardWidget(target: WidgetInsertionTarget) {
        val title = getString(R.string.dikciz_script_dashboard_widget_title)
        val widgetID = newWidgetIDOrShowError(title) ?: return
        val widget = ScriptDashboardHomeWidget(
            id = widgetID,
            title = title,
            enabled = true,
            cell = requestedCell(DikcizWidgetSpans.SCRIPT_DASHBOARD),
        )
        if (insertWidget(target, widget)) {
            dikcizLogger.info(EVENT_SCRIPT_DASHBOARD_WIDGET_CREATED, mapOf(FIELD_WIDGET_ID to widget.id))
        }
    }

    private fun styleHtmlWidgetEditorInput(input: EditText, isSourceCode: Boolean) {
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

    private fun beginProviderWidgetAddition(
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

    private fun continueProviderWidgetAddition() {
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

    private fun discardPendingProviderWidget(event: String, exception: Exception?) {
        val pendingWidget = pendingProviderWidget ?: return
        appWidgetHost.deleteAppWidgetId(pendingWidget.widget.appWidgetID)
        pendingProviderWidget = null
        val fields = mutableMapOf<String, Any>()
        if (exception != null) {
            fields[FIELD_ERROR_CLASS] = exception::class.java.simpleName
        }
        dikcizLogger.warn(event, fields)
    }

    private fun deletePage(page: HomePage) {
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
        val deletionAxis = configuration.pages.pageDeletionAxis(page)
        if (updateConfiguration { currentConfiguration ->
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

    private fun deleteTopLevelWidget(widgetID: String) {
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

    private fun saveWidgetLocks(pageID: String, requestedLocks: Map<String, Boolean>) {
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

    private fun selectedPageOrWidgetIsLocked(widgetID: String): Boolean {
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
    private fun createPageAtRailExtremity(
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
    private fun insertWidget(pageID: String, insertionIndex: Int, widget: HomeWidget): Boolean {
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

    private fun insertWidget(target: WidgetInsertionTarget, widget: HomeWidget): Boolean {
        return insertWidget(target.pageID, target.insertionIndex, widget)
    }

    /** Whether the page has no free cell left for any further top-level item. */
    private fun isPageFull(page: HomePage): Boolean {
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

    private fun showGridFailureMessage(failure: DikcizGridFailure) {
        Toast.makeText(this, gridFailureMessageResourceID(failure), Toast.LENGTH_LONG).show()
    }

    private fun gridFailureMessageResourceID(failure: DikcizGridFailure): Int {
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
    private fun pageScrollTargetY(view: View): Int? {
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
    private fun showWidgetCombinePreview(
        activeMove: ActiveWidgetMove,
        page: HomePage,
        pointer: Pair<Int, Int>,
    ): Boolean {
        val source = page.findWidget(activeMove.widgetID) ?: return false
        val target = page.widgetAtCell(pointer.first, pointer.second, activeMove.widgetID)
            ?: return false
        if (page.locked || source.locked || target.locked) {
            return false
        }
        if (groupedComponents(source, target) == null) {
            return false
        }
        if (activeMove.combineHoverTargetID != target.id) {
            clearWidgetCombinePreview(activeMove)
            activeMove.combineHoverTargetID = target.id
            val armMerge = Runnable {
                if (activeWidgetMove === activeMove && activeMove.combineHoverTargetID == target.id) {
                    activeMove.combineTargetID = target.id
                    activeMove.widgetView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    automationViews[widgetSemanticID(target.id)]?.animate()
                        ?.scaleX(WIDGET_COMBINE_TARGET_SCALE)?.scaleY(WIDGET_COMBINE_TARGET_SCALE)
                        ?.setDuration(WIDGET_FEEDBACK_DURATION_MILLISECONDS)?.start()
                }
            }
            activeMove.combineHoverRunnable = armMerge
            mainHandler.postDelayed(armMerge, WIDGET_COMBINE_HOVER_MILLISECONDS)
        }
        clearWidgetSwapPreview(activeMove)
        activeMove.targetCell = activeMove.initialCell
        widgetContainer.dropPreviewCell = target.cell
        activeMove.targetFailure = null
        setWidgetMoveRejected(activeMove, false)
        return true
    }

    /** Returns a merge target to its own size once the pointer leaves it. */
    private fun clearWidgetCombinePreview(activeMove: ActiveWidgetMove) {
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
    private fun showWidgetSwapPreview(
        activeMove: ActiveWidgetMove,
        page: HomePage,
        pointer: Pair<Int, Int>,
    ): Boolean {
        val source = page.findWidget(activeMove.widgetID) ?: return false
        val target = page.widgetAtCell(pointer.first, pointer.second, activeMove.widgetID)
            ?: return false
        if (page.locked || source.locked || target.locked) {
            return false
        }
        if (!canSwapWidgetCells(source, target)) {
            return false
        }
        if (activeMove.swapPartnerID != target.id) {
            clearWidgetSwapPreview(activeMove)
            activeMove.swapPartnerID = target.id
            translateWidgetToCell(target.id, target.cell, activeMove.initialCell)
        }
        activeMove.targetFailure = null
        setWidgetMoveRejected(activeMove, false)
        activeMove.targetCell = target.cell
        applyWidgetMovePreview(activeMove)
        return true
    }

    /** Sends a swap partner back to its own cell once the pointer leaves it. */
    private fun clearWidgetSwapPreview(activeMove: ActiveWidgetMove) {
        val partnerID = activeMove.swapPartnerID ?: return
        activeMove.swapPartnerID = null
        automationViews[widgetSemanticID(partnerID)]?.animate()
            ?.translationX(NO_TRANSLATION_X)?.translationY(NO_TRANSLATION_Y)
            ?.setDuration(WIDGET_FEEDBACK_DURATION_MILLISECONDS)?.start()
    }

    private fun translateWidgetToCell(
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
            column = column.coerceIn(FIRST_CELL_INDEX, grid.columns - cell.columnSpan),
            row = row.coerceIn(FIRST_CELL_INDEX, grid.rows - cell.rowSpan),
        )
    }

    private fun setWidgetMoveRejected(activeMove: ActiveWidgetMove, isRejected: Boolean) {
        val overlay = (activeMove.widgetView as? DikcizWidgetFrameLayout)?.resizeOverlay
        (overlay as? WidgetResizeSelectionDrawable)?.isRejected = isRejected
    }

    private fun applyWidgetMovePreview(activeMove: ActiveWidgetMove) {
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
        activeMove.targetFailure?.let(::showGridFailureMessage)
        if (isSafeMode || page.locked || source.locked || isWidgetDropPending) return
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

    private fun cancelWidgetMove(activeMove: ActiveWidgetMove) {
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

    private fun updateSelectedPage(
        shouldRender: Boolean = true,
        transform: (HomePage) -> HomePage,
    ): Boolean {
        return updateConfiguration(shouldRender) { configuration ->
            val selectedPage = configuration.selectedPage() ?: return@updateConfiguration configuration
            configuration.replacePage(selectedPage.id, transform)
        }
    }

    private fun updateConfiguration(
        shouldRender: Boolean = true,
        transform: (HomeConfiguration) -> HomeConfiguration,
    ): Boolean {
        if (isSafeMode) {
            dikcizLogger.warn(EVENT_SAFE_MODE_MUTATION_REJECTED)
            Toast.makeText(this, R.string.dikciz_safe_mode_message, Toast.LENGTH_LONG).show()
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
                    ),
                    knownBefore = currentConfiguration,
                )
                updated
            }
        } catch (exception: DikcizUndoException) {
            dikcizLogger.error(
                EVENT_CONFIGURATION_SAVE_FAILED,
                mapOf(
                    FIELD_ERROR_CLASS to exception.javaClass.simpleName,
                    FIELD_ERROR_SUMMARY to exception.message.orEmpty(),
                ),
            )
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

    private fun syncAutomationService(configuration: HomeConfiguration) {
        // Accessibility demand follows the configuration (script /
        // HTML subscriptions) and safe mode, and must re-resolve
        // even when safe mode stops the automation service below:
        // entering safe mode disarms local-content demand instead
        // of leaving the previous tier armed. Async: demand
        // gathering does disk work and this runs on the main thread.
        DikcizAccessibilityDemandCoordinator.setSafeMode(isSafeMode)
        updateHtmlSubscribedEventTypes(configuration)
        DikcizAccessibilityDemandCoordinator.syncAsync(applicationContext)
        // Configuration reload path: automation sync failures disable
        // automation, never the reload or Home.
        try {
            if (isSafeMode) {
                        requestAutomationServiceStop()
                return
            }
            if (!configuration.requiresBackgroundAutomationService()) {
                requestAutomationServiceStop()
                return
            }
            requestAutomationServiceStart()
        } catch (exception: RuntimeException) {
            dikcizLogger.warn(
                EVENT_AUTOMATION_SERVICE_START_REJECTED,
                mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
            )
        }
    }

    private fun requestAutomationServiceStop() {
        val stopIntent = Intent(this, DikcizAutomationService::class.java)
            .setAction(DIKCIZ_AUTOMATION_SERVICE_ACTION_STOP)
        try {
            startService(stopIntent)
        } catch (exception: RuntimeException) {
            // A hidden launcher cannot queue a stop through startService, so a direct
            // stop is the only option left.
            dikcizLogger.debug(
                EVENT_AUTOMATION_SERVICE_STOP_FALLBACK,
                mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
            )
            runCatching { stopService(Intent(this, DikcizAutomationService::class.java)) }
        }
    }

    // A visible launcher may start the service with startService, which has no
    // deadline; the service then promotes itself with startForeground. Only a hidden
    // launcher needs startForegroundService, whose deadline a busy startup main thread
    // can miss, killing the launcher with ForegroundServiceDidNotStartInTimeException.
    private fun requestAutomationServiceStart(): Boolean {
        val serviceIntent = Intent(this, DikcizAutomationService::class.java)
        try {
            if (isActivityStarted || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                startService(serviceIntent)
                return true
            }
            startForegroundService(serviceIntent)
            return true
        } catch (exception: RuntimeException) {
            // Includes ForegroundServiceStartNotAllowedException.
            dikcizLogger.warn(
                EVENT_AUTOMATION_SERVICE_START_REJECTED,
                mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
            )
            return false
        }
    }

    private fun syncAutomationServiceThroughAutomation(): JSONObject {
        if (homeConfiguration == null) {
            throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
        }
        val startRequested = requestAutomationServiceStart()
        dikcizLogger.info(EVENT_AUTOMATION_SERVICE_SYNC_REQUESTED)
        return JSONObject().put(KEY_AUTOMATION_SERVICE_SYNCED, startRequested)
    }

    private fun cleanupRemovedProviderWidgets(
        currentConfiguration: HomeConfiguration,
        updatedConfiguration: HomeConfiguration,
    ) {
        val retainedAppWidgetIDs = updatedConfiguration.providerAppWidgetIDs()
        val removedAppWidgetIDs = currentConfiguration.providerAppWidgetIDs()
            .filterNot(retainedAppWidgetIDs::contains)
        removedAppWidgetIDs.forEach(appWidgetHost::deleteAppWidgetId)
        if (removedAppWidgetIDs.isNotEmpty()) {
            dikcizLogger.info(
                EVENT_PROVIDER_WIDGET_IDS_REMOVED,
                mapOf(FIELD_REMOVED_WIDGET_COUNT to removedAppWidgetIDs.size),
            )
        }
    }

    private fun startTrackedActivity(intent: Intent): DikcizActivityLaunches.Launch =
        DikcizActivityLaunches.start(this, intent, dikcizLogger)

    private fun launchExplicitComponent(component: ComponentName): Boolean {
        if (!resolvesActivity(component)) {
            dikcizLogger.warn(
                EVENT_EXPLICIT_APP_LAUNCH_REJECTED,
                mapOf(
                    FIELD_REASON to REASON_ACTIVITY_UNAVAILABLE,
                    FIELD_COMPONENT_PACKAGE to component.packageName,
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

    private fun resolvesActivity(component: ComponentName): Boolean {
        return packageManager.resolveActivity(Intent().setComponent(component), RESOLVE_ACTIVITY_FLAGS) != null
    }

    private fun showStorageAccessRequirement() {
        renderedHomeConfiguration = null
        stopConfigurationObserver()
        setEditingControlsEnabled(false)
        isConfigurationErrorVisible = false
        automationViews.clear()
        providerAutomationViews.clear()
        val bundledTheme = try {
            dikcizThemeStore.loadDefaultBundledTheme()
        } catch (exception: HomeConfigException) {
            dikcizLogger.warn(
                EVENT_THEME_CATALOGUE_LOAD_FAILED,
                mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
            )
            null
        }
        val messageStyle = bundledTheme?.widgetStyle ?: DikcizStyle()
        applyLauncherBackground(DikcizLauncherBackground())
        widgetContainer.removeAllViews()
        widgetContainer.addView(createThemedMessagePanel(messageStyle).apply {
            layoutParams = wholeGridLayoutParams()
            addView(createWidgetTitle(getString(R.string.dikciz_storage_access_title), messageStyle))
            addView(TextView(this@DikcizHomeActivity).apply {
                text = getString(R.string.dikciz_storage_access_body)
                setTextColor(getColor(R.color.dikciz_foreground))
                dikcizStyleRenderer.applyTextStyle(this, messageStyle)
            })
            val grantButton = Button(this@DikcizHomeActivity).apply {
                text = getString(R.string.dikciz_storage_access_grant)
                dikcizStyleRenderer.applyTextStyle(this, messageStyle)
                setOnClickListener { openStorageAccessSettings() }
            }
            addView(grantButton)
            registerAutomationView(SEMANTIC_STORAGE_ACCESS_GRANT, grantButton)
        })
    }

    private fun openStorageAccessSettings() {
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

    private fun showConfigurationError(exception: HomeConfigException) {
        renderedHomeConfiguration = null
        setEditingControlsEnabled(false)
        isConfigurationErrorVisible = true
        automationViews.clear()
        providerAutomationViews.clear()
        startConfigurationErrorObserver()
        widgetContainer.removeAllViews()
        widgetContainer.addView(createMessagePanel().apply {
            layoutParams = wholeGridLayoutParams()
            addView(createWidgetTitle(getString(R.string.dikciz_error_title)))
            addView(TextView(this@DikcizHomeActivity).apply {
                text = getString(
                    R.string.dikciz_error_body,
                    "${homeConfigStore.configurationFile.absolutePath}\n${exception.message}",
                )
                setTextColor(getColor(R.color.dikciz_foreground))
            })
        })
    }

    // A view added to the grid without a cell gets one corner cell, which clipped
    // full-screen messages and their buttons. Messages span the whole grid instead.
    private fun wholeGridLayoutParams(): DikcizPageGridLayout.LayoutParams {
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

    private fun createMessagePanel(): LinearLayout {
        val padding = standardPadding()
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }
    }

    private fun createThemedMessagePanel(style: DikcizStyle): LinearLayout {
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

    private fun setEditingControlsEnabled(isEnabled: Boolean) {
        widgetContainer.isEnabled = isEnabled
    }

    private fun standardPadding(): Int {
        return densityPixels(STANDARD_PADDING_DP)
    }

    private fun densityPixels(dp: Int): Int {
        return (dp * resources.displayMetrics.density).toInt()
    }

    private fun pixelsToDP(pixels: Int): Int {
        return (pixels / resources.displayMetrics.density).roundToInt()
    }

    private fun newPageID(): String {
        return "$PAGE_ID_PREFIX-${UUID.randomUUID()}"
    }

    private fun newWidgetIDOrShowError(title: String): String? {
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

    private fun newScriptIDOrShowError(title: String): String? {
        val scriptID = newScriptID(title)
        if (scriptID != null) {
            return scriptID
        }
        dikcizLogger.warn(
            EVENT_LUA_SCRIPT_ID_GENERATION_REJECTED,
            mapOf(FIELD_REASON to REASON_SCRIPT_ID_CAPACITY),
        )
        Toast.makeText(this, R.string.dikciz_script_id_unavailable, Toast.LENGTH_LONG).show()
        return null
    }

    private fun newWidgetID(title: String, configuration: HomeConfiguration? = homeConfiguration): String? {
        configuration ?: return null
        val usedIDs = configuration.pages
            .flatMap(HomePage::widgets)
            .mapTo(mutableSetOf(), HomeWidget::id)
        val slug = slugifyWidgetTitle(title)
        for (suffix in FIRST_WIDGET_ID_SUFFIX..MAXIMUM_WIDGET_ID_SUFFIX) {
            val candidate = suffixedWidgetID(
                slug = slug,
                suffix = suffix,
                maximumLength = configuration.limits.maxIdentifierCharacters,
            ) ?: return null
            if (candidate !in usedIDs) {
                return candidate
            }
        }
        return null
    }

    private fun newScriptID(title: String): String? {
        val configuration = homeConfiguration ?: return null
        val usedIDs = configuration.scripts
            .mapTo(mutableSetOf()) { script -> script.id.lowercase(Locale.ROOT) }
        val slug = slugifyWidgetTitle(title)
        for (suffix in FIRST_WIDGET_ID_SUFFIX..MAXIMUM_WIDGET_ID_SUFFIX) {
            val candidate = suffixedWidgetID(
                slug = slug,
                suffix = suffix,
                maximumLength = configuration.limits.maxIdentifierCharacters,
            ) ?: return null
            if (candidate !in usedIDs) {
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

    private fun widgetReferenceLabel(page: HomePage, widget: HomeWidget): String {
        return getString(
            R.string.dikciz_widget_reference_label,
            widget.title,
            widget.id,
            page.referenceLocation(),
        )
    }

    @Suppress("DEPRECATION")
    private class ConfigurationFileObserver(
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

    private data class AppearanceEditorTarget(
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

    private enum class WidgetResizeFillAxis(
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

    private sealed interface CommandSheetEntry {
        val icon: Drawable?
            get() = null

        fun label(activity: Activity): String

        fun matches(query: String): Boolean
    }

    private data class ManagePageCommand(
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

    private data object SettingsCommand : CommandSheetEntry {
        override fun label(activity: Activity): String {
            return activity.getString(R.string.dikciz_command_settings)
        }

        override fun matches(query: String): Boolean {
            return DikcizAppCatalogue.matchesQuery(query, COMMAND_SETTINGS_KEYWORD)
        }
    }

    private data class SelectPageCommand(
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

    private data class LaunchableAppCommand(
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

    private companion object {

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
        const val EVENT_SCRIPT_DASHBOARD_WIDGET_CREATED = "script_dashboard_widget_created"
        const val EVENT_SCRIPT_LOG_VIEWER_OPENED = "script_log_viewer_opened"
        const val EVENT_LUA_SCRIPT_CREATED = "lua_script_created"
        const val EVENT_LUA_SCRIPT_DELETED = "lua_script_deleted"
        const val EVENT_LUA_SCRIPT_EDITED = "lua_script_edited"
        const val EVENT_LUA_SCRIPT_EXPORTED = "lua_script_exported"
        const val EVENT_LUA_SCRIPT_EXPORT_FAILED = "lua_script_export_failed"
        const val EVENT_LUA_SCRIPT_ID_GENERATION_REJECTED = "lua_script_id_generation_rejected"
        const val EVENT_LUA_SCRIPT_IMPORTED = "lua_script_imported"
        const val EVENT_LUA_SCRIPT_IMPORT_REJECTED = "lua_script_import_rejected"
        const val EVENT_LUA_SCRIPT_IMPORT_SKIPPED = "lua_script_import_skipped"
        const val EVENT_LUA_SCRIPT_MANAGER_OPENED = "lua_script_manager_opened"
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
        const val FIELD_SCRIPT_COUNT = "script_count"
        const val FIELD_SCRIPT_ID = "script_id"
        const val FIELD_SCRIPT_KIND = "script_kind"
        const val FIELD_TEXT = "text"
        const val FIELD_SCRIPT_LOG_RECORD_COUNT = "script_log_record_count"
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
        const val REASON_ADDRESS_RETURNED = "address_returned"
        const val REASON_MANUAL_HEAL = "manual_heal"
        const val CONTROL_PLANE_HEALTH_GRACE_MILLISECONDS = 5_000L
        const val CONTROL_PLANE_HEAL_MINIMUM_INTERVAL_MILLISECONDS = 30_000L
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
        const val MAXIMUM_DOCK_CANDIDATE_OVERSCAN = 32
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
        const val APP_SHORTCUT_ICON_LABEL_GAP_DP = 4
        const val APP_SHORTCUT_ICON_MAXIMUM_DP = 48
        const val MINIMUM_PAGES_FOR_RAIL = 2
        const val PAGE_INDICATOR_THICKNESS_DP = 48
        const val COMPACT_PAGE_INDICATOR_THICKNESS_DP = 32
        const val PAGE_INDICATOR_AUTO_HIDE_DELAY_MILLISECONDS = 1_800L
        const val PAGE_INDICATOR_FADE_MILLISECONDS = 250L
        const val NO_WEIGHT = 0f
        const val FULL_WEIGHT = 1f
        const val NO_SIZE = 0
        const val APP_GROUP_ICON_SIZE_DP = 18
        const val APP_GROUP_PREVIEW_SIZE_DP = 50
        const val APP_GROUP_MEMBER_SIZE_DP = 76
        const val APP_GROUP_MEMBER_GAP_DP = 4
        const val APP_GROUP_MEMBER_LABEL_LINES = 2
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
        const val REASON_SCRIPT_ID_CONFLICT = "script_id_conflict"
        const val REASON_SCRIPT_ID_CAPACITY = "script_id_capacity"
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
        const val RESOLVE_ACTIVITY_FLAGS = 0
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
        const val SCRIPT_EDITOR_MINIMUM_LINES = 8
        const val SCRIPT_STATE_EDITOR_MINIMUM_LINES = 4
        const val SCRIPT_STATE_JSON_INDENTATION_SPACES = 2
        const val HTML_WIDGET_SOURCE_MINIMUM_LINES = 6
        const val HTML_WIDGET_SOURCE_MAXIMUM_LINES = 12
        const val HTML_WIDGET_STATE_MINIMUM_LINES = 3
        const val SCRIPT_DASHBOARD_TEXT_SIZE_SP = 16F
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
        const val CONTROL_PLANE_RECOVERY_RETRY_DELAY_MILLISECONDS = 30_000L
        const val NO_CONTROL_PLANE_START_ATTEMPTS = 0
        const val ONE_CONTROL_PLANE_START_ATTEMPT = 1
        const val CONTROL_PLANE_START_RETRY_DELAY_MILLISECONDS = 500L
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
        const val KEY_SCRIPT_LOG_DIAGNOSTIC = "diagnostic"
        const val KEY_SCRIPT_LOG_ACTION_TYPE = "actionType"
        const val KEY_SCRIPT_LOG_COMPONENT_PACKAGE = "componentPackage"
        const val KEY_SCRIPT_LOG_EVENT = "event"
        const val KEY_SCRIPT_LOG_EVENT_TYPE = "eventType"
        const val KEY_SCRIPT_LOG_LEVEL = "level"
        const val KEY_SCRIPT_LOG_OUTCOME = "outcome"
        const val KEY_SCRIPT_LOG_POLICY_ID = "policyId"
        const val KEY_SCRIPT_LOG_REASON = "reason"
        const val KEY_SCRIPT_LOG_RECORDS = "records"
        const val KEY_SCRIPT_LOG_SCRIPT_ID = "scriptId"
        const val KEY_SCRIPT_LOG_SCRIPT_KIND = "scriptKind"
        const val KEY_SCRIPT_LOG_TIMESTAMP = "timestamp"
        const val KEY_SCRIPT_LOGS_TRUNCATED = "truncated"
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
        const val AUTOMATION_WIDGET_TYPE_SCRIPT_DASHBOARD = "scriptDashboard"
        const val FIELD_WIDGET_TYPE = "widget_type"
        const val MESSAGE_CONFIGURATION_SAVE_FAILED = "configuration could not be saved"
        const val MESSAGE_GRID_CELL_REQUIRED = "cell is required for this command"
        const val MESSAGE_UNSUPPORTED_WIDGET_TYPE =
            "widgetType must be html, appGroup, or scriptDashboard"
        const val MESSAGE_WIDGET_ID_UNAVAILABLE = "a widget id could not be generated"
        const val MESSAGE_WIDGET_INSERTION_FAILED = "the widget could not be inserted"
        const val MESSAGE_CONFIGURATION_UNAVAILABLE = "launcher configuration is unavailable"
        const val MESSAGE_INVALID_AUTOMATION_ACTIONS = "automation actions are invalid"
        const val MESSAGE_INVALID_APP_COMPONENT = "app widget component is invalid"
        const val MESSAGE_INTENT_REJECTED = "Android rejected the requested intent"
        const val MESSAGE_INTENT_UNAVAILABLE = "Android activity intent is unavailable"
        const val MESSAGE_MANUAL_TRIGGER_UNAVAILABLE = "script is not enabled for manual triggering"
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
        const val SEMANTIC_ACTION_SCRIPT = "script"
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
        const val SEMANTIC_ID_HORIZONTAL_PAGE_INDICATOR = "page:navigation:horizontal"
        const val SEMANTIC_ID_PAGE_CANVAS = "page:canvas"
        const val SEMANTIC_ID_PAGE_SCROLL = "pageScroll"
        const val SEMANTIC_ID_VERTICAL_PAGE_INDICATOR = "page:navigation:vertical"
        const val SEMANTIC_PAGE_INDICATOR_EDGE_PREFIX = ":edge:"
        const val SEMANTIC_PROVIDER_RENDER_TOKEN_PREFIX = "r"
        const val SEMANTIC_WIDGET_ACTION_SEPARATOR = ":"
        const val SEMANTIC_PROVIDER_PATH_SEPARATOR = "."
        const val SEMANTIC_WIDGET_PREFIX = "widget:"
        const val SCRIPT_KIND_HTML = "html"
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
        const val SEMANTIC_SETTINGS_PLAYBOOKS = "settings:playbooks"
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
        const val SEMANTIC_SETTINGS_SCRIPT_LOGS = "settings:script-logs"
        const val SEMANTIC_SETTINGS_SCRIPT_LOGS_CLOSE = "settings:script-logs:close"
        const val SEMANTIC_SCRIPT_ACTION_EDIT = "edit"
        const val SEMANTIC_SCRIPT_ACTION_LOGS = "logs"
        const val SEMANTIC_SCRIPT_ACTION_TOGGLE_ENABLED = "toggle-enabled"
        const val SEMANTIC_SETTINGS_SCRIPT_LOGS_REFRESH = "settings:script-logs:refresh"
        const val SEMANTIC_SETTINGS_SCRIPTS = "settings:scripts"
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
        )
        const val SEMANTIC_THEME_PREFIX = "theme:"
        const val SEMANTIC_LUA_SCRIPT_PREFIX = "lua-script:"
        const val SEMANTIC_LUA_SCRIPT_ARCHIVE_PREFIX = "lua-script:import-file:"
        const val SEMANTIC_LUA_SCRIPT_CLOSE = "lua-script:close"
        const val SEMANTIC_LUA_SCRIPT_CREATE = "lua-script:create"
        const val SEMANTIC_LUA_SCRIPT_DELETE = "lua-script:delete"
        const val SEMANTIC_LUA_SCRIPT_DELETE_CONFIRM = "lua-script:delete-confirm"
        const val SEMANTIC_LUA_SCRIPT_ENABLED = "lua-script:enabled"
        const val SEMANTIC_LUA_SCRIPT_EXPORT = "lua-script:export"
        const val SEMANTIC_LUA_SCRIPT_IMPORT = "lua-script:import"
        const val SEMANTIC_LUA_SCRIPT_IMPORT_CONFIRM = "lua-script:import-confirm"
        const val SEMANTIC_LUA_SCRIPT_IMPORT_KEEP = "lua-script:import-keep"
        const val SEMANTIC_LUA_SCRIPT_IMPORT_REPLACE = "lua-script:import-replace"
        const val SEMANTIC_LUA_SCRIPT_SAVE = "lua-script:save"
        const val SEMANTIC_LUA_SCRIPT_SOURCE = "lua-script:source"
        const val SEMANTIC_LUA_SCRIPT_FILE = "lua-script:file"
        const val SEMANTIC_LUA_SCRIPT_STATE = "lua-script:state"
        const val SEMANTIC_LUA_SCRIPT_TITLE = "lua-script:title"
        const val VALUE_HOME_SCREEN = "home"
        const val VALUE_CONFIGURATION_ERROR_SCREEN = "configuration_error"
        const val VALUE_STORAGE_ACCESS_SCREEN = "storage_access"
        const val DEFAULT_LUA_SCRIPT_SOURCE = "function on_event(event)\n  return { status = \"Received \" .. event.type }\nend"
        const val DEFAULT_LUA_SCRIPT_STATE = "{}"
        const val SCRIPT_LOG_FIELD_ACTION_TYPE = "action_type"
        const val SCRIPT_LOG_FIELD_DIAGNOSTIC = "diagnostic"
        const val SCRIPT_LOG_FIELD_EVENT_TYPE = "event_type"
        const val SCRIPT_LOG_FIELD_OUTCOME = "outcome"
        const val SCRIPT_LOG_FIELD_POLICY_ID = "policy_id"
        const val SCRIPT_LOG_FIELD_REASON = "reason"
        const val SCRIPT_LOG_FIELD_SCRIPT_ID = "script_id"
        const val SCRIPT_LOG_FIELD_SCRIPT_KIND = "script_kind"
        const val SCRIPT_LOG_RECORD_LINE_SEPARATOR = "\n"
        val SAFE_MODE_ACTION_SEMANTIC_IDS = setOf(
            SEMANTIC_SAFE_MODE_EXIT,
            SEMANTIC_SAFE_MODE_RESET,
        )
        val AUTOMATION_BACKGROUND_COMMAND_TYPES = setOf(
            DikcizDeviceInspection.TYPE_DISPLAY_SCREENSHOT,
            DikcizAutomationControlPlane.TYPE_APP_CATALOGUE,
            DikcizAutomationControlPlane.TYPE_AUTOMATION_DISPATCH,
            DikcizAutomationControlPlane.TYPE_SHELL,
            DikcizAutomationControlPlane.TYPE_SCRIPT_LOGS,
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
