package org.fossify.home.dikciz

import android.annotation.SuppressLint
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.annotation.StringRes
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiButton
import org.fossify.home.dikciz.ui.UiButtonKind
import org.fossify.home.dikciz.ui.UiChoice
import org.fossify.home.dikciz.ui.UiPalette
import org.fossify.home.dikciz.ui.UiRow
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.overlay.UiOverlayHost
import org.fossify.home.dikciz.ui.overlay.UiSheet
import org.fossify.home.dikciz.ui.uiDp

private const val STATE_PAGE = "dikciz.pin.page"
private const val STATE_WIDGET = "dikciz.pin.widget"
private const val REQUEST_BIND = 41
private const val NO_WIDGET = 0
private const val TAG = "FrecencyPin"

/**
 * Android's question "add this to your Home screen?" (PL-9.2), as a
 * sheet over the asking app: what it is, which page, Add. Nothing is
 * accepted, written or reserved before Add, so closing it any other
 * way leaves nothing behind. A page that is locked or full is named
 * and cannot be chosen.
 */
internal class DikcizPinRequestActivity : Activity() {
    private lateinit var host: UiOverlayHost
    private lateinit var store: HomeConfigStore
    private var request: DikcizPinRequest? = null
    private var pageID: String? = null
    private var pendingWidgetID = NO_WIDGET
    private var addButton: UiButton? = null
    private var backCallback: OnBackInvokedCallback? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        store = HomeConfigStore(applicationContext)
        pageID = savedInstanceState?.getString(STATE_PAGE)
        pendingWidgetID = savedInstanceState?.getInt(STATE_WIDGET) ?: NO_WIDGET
        host = UiOverlayHost(this)
        val root = FrameLayout(this)
        root.addView(
            host,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            host.applyWindowInsets(insets)
            insets
        }
        setContentView(root)
        registerBackCallback()
        request = fromAsking { DikcizPinRequests.reader(this, intent) }
        // The sheet's height limit comes from the window's size.
        host.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
            override fun onLayoutChange(
                view: View,
                left: Int,
                top: Int,
                right: Int,
                bottom: Int,
                oldLeft: Int,
                oldTop: Int,
                oldRight: Int,
                oldBottom: Int,
            ) {
                if (bottom <= top) return
                view.removeOnLayoutChangeListener(this)
                view.post(::ask)
            }
        })
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_PAGE, pageID)
        outState.putInt(STATE_WIDGET, pendingWidgetID)
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            backCallback?.let(onBackInvokedDispatcher::unregisterOnBackInvokedCallback)
            backCallback = null
        }
        // Left while Android was asking about the widget: give the ID back.
        if (isFinishing) releaseWidget()
        super.onDestroy()
    }

    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean =
        if (keyCode == android.view.KeyEvent.KEYCODE_ESCAPE) handleSheetBack() else super.onKeyDown(keyCode, event)

    // API 33+ Back arrives via registerBackCallback(); this
    // override is only the pre-33 dispatch path.
    @SuppressLint("GestureBackNavigation")
    @Deprecated("Android 12 and earlier still dispatch Back through this override.")
    override fun onBackPressed() {
        if (!handleSheetBack()) {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    private fun handleSheetBack(): Boolean {
        if (::host.isInitialized && host.handleBack()) return true
        finish()
        return true
    }

    private fun registerBackCallback() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val callback: OnBackInvokedCallback =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                object : OnBackAnimationCallback {
                    override fun onBackStarted(event: BackEvent) = Unit
                    override fun onBackProgressed(event: BackEvent) {
                        if (::host.isInitialized) host.setBackProgress(event.progress)
                    }
                    override fun onBackCancelled() {
                        if (::host.isInitialized) host.cancelBackProgress()
                    }
                    override fun onBackInvoked() {
                        handleSheetBack()
                    }
                }
            } else {
                OnBackInvokedCallback { handleSheetBack() }
            }
        backCallback = callback
        onBackInvokedDispatcher.registerOnBackInvokedCallback(
            OnBackInvokedDispatcher.PRIORITY_DEFAULT,
            callback,
        )
    }

    @Deprecated("The platform's result path; this activity has no AndroidX dependency.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_BIND || pendingWidgetID == NO_WIDGET) return
        if (resultCode != RESULT_OK) {
            refuseWidget()
            return
        }
        placeWidget()
    }

    private fun ask() {
        if (isFinishing) return
        val pinned = request
        val refusal = when {
            pinned == null || !stillValid(pinned) -> R.string.dikciz_pin_expired
            !store.hasSharedStorageAccess() || !store.configurationFile.isFile -> R.string.dikciz_pin_set_up_first
            DikcizControlPlaneRuntime.publishedSafeMode == true -> R.string.dikciz_pin_safe_mode
            DikcizLastGoodGuard.isActive -> R.string.dikciz_last_good_read_only
            pinned.shortcut != null && pinned.shortcut?.userHandle != Process.myUserHandle() ->
                R.string.dikciz_pin_work_shortcut
            pinned.shortcut != null && component(pinned.shortcut!!) == null -> R.string.dikciz_pin_no_app
            else -> null
        }
        if (refusal != null || pinned == null) {
            showClosedSheet(getString(refusal ?: R.string.dikciz_pin_expired))
            return
        }
        val configuration = loadConfiguration() ?: run {
            showClosedSheet(getString(R.string.dikciz_pin_failed))
            return
        }
        installTheme(configuration)
        val pages = DikcizPinPlacement.pages(configuration, span(configuration), pinned.shortcut != null)
        val free = pages.filter { it.state == DikcizPinPageState.Free }
        if (free.isEmpty()) {
            val locked = pages.isNotEmpty() && pages.all { it.state == DikcizPinPageState.Locked }
            showClosedSheet(
                getString(if (locked) R.string.dikciz_pin_layout_locked else R.string.dikciz_pin_no_space),
            )
            return
        }
        pageID = free.firstOrNull { it.page.id == pageID }?.page?.id
            ?: free.firstOrNull { it.page.id == configuration.selectedPageID }?.page?.id
            ?: free.first().page.id
        showQuestion(configuration, pages)
    }

    /** The class alone: the message can quote what the asking app put in the request. */
    private fun warn(failure: Throwable) {
        Log.w(TAG, "pin failed: ${failure.javaClass.simpleName}")
    }

    /**
     * This activity is exported and everything behind a request is IPC: a crafted parcel, or Android taking the
     * request back by throwing, is a no and not a crash.
     */
    private fun <T> fromAsking(call: () -> T): T? = runCatching(call).onFailure(::warn).getOrNull()

    private fun stillValid(pinned: DikcizPinRequest): Boolean = fromAsking { pinned.isValid() } == true

    private fun accepted(pinned: DikcizPinRequest, options: Bundle?): Boolean =
        fromAsking { pinned.accept(options) } == true

    private fun loadConfiguration(): HomeConfiguration? = try {
        store.loadOrCreate()
    } catch (exception: HomeConfigException) {
        warn(exception)
        null
    }

    private fun installTheme(configuration: HomeConfiguration) {
        // Home normally set the palette already; a process started by this question has not.
        if (UiTheme.installed) return
        val appearance = configuration.appearance
        val dark = UiTheme.resolveDark(appearance.mode, UiTheme.systemNight(this), null)
        UiTheme.install(UiPalette.default(dark), appearance.mode, appearance.reduceMotion, appearance.haptics)
    }

    private fun span(configuration: HomeConfiguration): DikcizGridSpan {
        val widget = request?.widget ?: return DikcizWidgetSpans.app(configuration.nativeGrid)
        val grid = configuration.nativeGrid
        val screen = resources.configuration
        val exact = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S
        return WidgetSpanEstimator.askedSpan(
            minWidthDp = widget.minWidth,
            minHeightDp = widget.minHeight,
            targetCellWidth = if (exact) widget.targetCellWidth else 0,
            targetCellHeight = if (exact) widget.targetCellHeight else 0,
            cellWidthDp = screen.screenWidthDp.toFloat() / grid.columns,
            cellHeightDp = screen.screenHeightDp.toFloat() / grid.rows,
            grid = grid,
        )
    }

    private fun component(shortcut: ShortcutInfo): ComponentName? =
        shortcut.activity?.takeIf { it.packageName == shortcut.`package` }
            ?: packageManager.getLaunchIntentForPackage(shortcut.`package`)?.component

    private fun name(): String {
        val pinned = request ?: return ""
        pinned.shortcut?.let { shortcut ->
            return shortcut.shortLabel?.toString()?.trim()?.ifEmpty { null }
                ?: shortcut.longLabel?.toString()?.trim()?.ifEmpty { null }
                ?: shortcut.id
        }
        val widget = pinned.widget ?: return ""
        return runCatching { widget.loadLabel(packageManager) }.getOrNull()?.trim()?.ifEmpty { null }
            ?: widget.provider.className
    }

    private fun appName(): String {
        val packageName = request?.shortcut?.`package` ?: request?.widget?.provider?.packageName ?: return ""
        return try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
            // detekt: an app Android cannot describe is named by its package.
        } catch (ignored: PackageManager.NameNotFoundException) {
            packageName
        }
    }

    private fun icon(): Drawable? = runCatching {
        val density = resources.displayMetrics.densityDpi
        request?.shortcut?.let { shortcut ->
            getSystemService(LauncherApps::class.java)?.getShortcutBadgedIconDrawable(shortcut, density)
        } ?: request?.widget?.loadIcon(this, density)
    }.getOrNull() ?: runCatching {
        val packageName = request?.shortcut?.`package` ?: request?.widget?.provider?.packageName
        packageName?.let(packageManager::getApplicationIcon)
    }.getOrNull()

    private fun column(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        id = R.id.dikciz_pin_sheet
    }

    private fun note(text: CharSequence): TextView = TextView(this).apply {
        this.text = text
        applyUiType(UiTypeRole.Body, color = UiTheme.current.onSurfaceMuted)
        val side = uiDp(UiSize.SCREEN_MARGIN_DP)
        setPadding(side, uiDp(UiSize.spacingDp[2]), side, uiDp(UiSize.spacingDp[1]))
    }

    private fun LinearLayout.addButtonRow(button: UiButton) {
        val params = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply {
            val side = uiDp(UiSize.SCREEN_MARGIN_DP)
            setMargins(side, uiDp(UiSize.spacingDp[2]), side, 0)
        }
        addView(button, params)
    }

    private fun sheet(content: View) {
        UiSheet.show(
            host = host,
            title = getString(
                if (request?.widget != null) R.string.dikciz_pin_widget_title else R.string.dikciz_pin_shortcut_title,
            ),
            content = content,
            // Back, a tap outside or a swipe down: nothing was added.
            onDismiss = { if (!isChangingConfigurations) finish() },
        )
    }

    /** Why this cannot be added, and a way out. */
    private fun showClosedSheet(reason: CharSequence) {
        val content = column()
        content.addView(note(reason))
        val close = UiButton.create(this, getString(R.string.dikciz_pin_close), UiButtonKind.Filled, onClick = ::finish)
        close.id = R.id.dikciz_pin_cancel
        content.addButtonRow(close)
        sheet(content)
    }

    private fun showQuestion(configuration: HomeConfiguration, pages: List<DikcizPinPage>) {
        val content = column()
        val header = UiRow(this).configure(
            title = name(),
            subtitle = appName(),
            iconDrawable = icon(),
            iconSizeDp = 48,
            readOnly = true,
        )
        content.addView(header)
        content.addView(note(getString(R.string.dikciz_pin_where)))
        val free = pages.filter { it.state == DikcizPinPageState.Free }
        val choice = UiChoice(this)
        fun options() {
            choice.configure(
                options = free.map { place(configuration, it.page) },
                selected = setOf(free.indexOfFirst { it.page.id == pageID }),
                multiple = false,
                onChosen = { index ->
                    pageID = free[index].page.id
                    options()
                },
            )
        }
        options()
        choice.id = R.id.dikciz_pin_pages
        content.addView(choice)
        pages.filter { it.state != DikcizPinPageState.Free }.forEach { unavailable ->
            val reason = if (unavailable.state == DikcizPinPageState.Locked) {
                R.string.dikciz_pin_page_locked
            } else {
                R.string.dikciz_pin_page_full
            }
            content.addView(note(getString(reason, unavailable.page.title)))
        }
        val add = UiButton.create(this, getString(R.string.dikciz_pin_add), UiButtonKind.Filled, onClick = ::add)
        add.id = R.id.dikciz_pin_add
        addButton = add
        add.isEnabled = pendingWidgetID == NO_WIDGET
        content.addButtonRow(add)
        val cancel = UiButton.create(this, getString(R.string.dikciz_dialog_cancel), UiButtonKind.Text, onClick = ::finish)
        cancel.id = R.id.dikciz_pin_cancel
        content.addButtonRow(cancel)
        sheet(content)
    }

    private fun place(configuration: HomeConfiguration, page: HomePage): String = getString(
        R.string.dikciz_page_search_entry,
        page.title,
        configuration.columnIndex(page) + 1,
        configuration.rowIndex(page) + 1,
    )

    private fun add() {
        val pinned = request ?: return
        addButton?.isEnabled = false
        val configuration = loadConfiguration() ?: return refuse(R.string.dikciz_pin_failed)
        // The page may have been locked or filled while the sheet was open.
        val page = configuration.pages.firstOrNull { it.id == pageID && !it.locked }
        if (page == null ||
            DikcizPinPlacement.cell(configuration, page, span(configuration), pinned.shortcut != null) == null
        ) {
            return refuse(R.string.dikciz_pin_page_changed)
        }
        if (!stillValid(pinned)) return refuse(R.string.dikciz_pin_expired)
        val widget = pinned.widget
        if (widget != null) addWidget(widget) else pinned.shortcut?.let { addShortcut(pinned, it) }
    }

    private fun addShortcut(pinned: DikcizPinRequest, shortcut: ShortcutInfo) {
        val component = component(shortcut) ?: return refuse(R.string.dikciz_pin_no_app)
        if (!accepted(pinned, null)) return refuse(R.string.dikciz_pin_expired)
        val added = write(isIconTile = true) { id, title, cell ->
            AppHomeWidget(
                id = id,
                title = title,
                component = component.flattenToShortString(),
                shortcutId = shortcut.id,
                displayStyle = AppWidgetDisplayStyle.IconWithLabel,
                enabled = true,
                cell = cell,
            )
        }
        if (added == null) {
            DikcizPinPlacement.unpin(this, shortcut.`package`, shortcut.id, shortcut.userHandle)
            return refuse(R.string.dikciz_pin_failed)
        }
        finishAdded(added, shortcut)
    }

    private fun addWidget(provider: AppWidgetProviderInfo) {
        val widgets = fromAsking { DikcizPinRequests.widgetHost(this) }
        pendingWidgetID = widgets?.let { fromAsking(it::allocate) } ?: NO_WIDGET
        if (widgets == null || pendingWidgetID == NO_WIDGET) return refuseWidget()
        when (fromAsking { widgets.bind(pendingWidgetID, provider) }) {
            true -> placeWidget()
            false -> askAndroidToBind(provider)
            null -> refuseWidget()
        }
    }

    private fun askAndroidToBind(provider: AppWidgetProviderInfo) {
        val consent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingWidgetID)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider.provider)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, provider.profile)
        // No way to ask, or Android refusing the question, means not allowed.
        @Suppress("DEPRECATION")
        fromAsking { startActivityForResult(consent, REQUEST_BIND) } ?: refuseWidget()
    }

    private fun refuseWidget() {
        releaseWidget()
        refuse(R.string.dikciz_pin_widget_not_allowed)
    }

    private fun placeWidget() {
        val pinned = request
        val provider = pinned?.widget
        var added: HomeWidget? = null
        try {
            val options = Bundle().apply { putInt(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingWidgetID) }
            if (provider == null || !stillValid(pinned) || !accepted(pinned, options)) {
                return refuse(R.string.dikciz_pin_expired)
            }
            added = write(isIconTile = false) { id, title, cell ->
                ProviderHomeWidget(
                    id = id,
                    title = title,
                    provider = provider.provider.flattenToString(),
                    appWidgetID = pendingWidgetID,
                    enabled = true,
                    cell = cell,
                )
            }
        } finally {
            // Given back unless the configuration took it, however this ended.
            if (added == null) releaseWidget()
        }
        val placed = added ?: return refuse(R.string.dikciz_pin_failed)
        // The configuration holds the ID now.
        pendingWidgetID = NO_WIDGET
        finishAdded(placed, null)
    }

    private fun write(
        isIconTile: Boolean,
        build: (String, String, DikcizGridRectangle) -> HomeWidget,
    ): HomeWidget? {
        val page = pageID ?: return null
        val configuration = loadConfiguration() ?: return null
        return try {
            DikcizPinPlacement.add(store, page, span(configuration), isIconTile, name(), build)
        } catch (exception: HomeConfigException) {
            warn(exception)
            null
        } catch (exception: DikcizUndoException) {
            warn(exception)
            null
        }
    }

    private fun finishAdded(widget: HomeWidget, shortcut: ShortcutInfo?) {
        val page = loadConfiguration()?.pages?.firstOrNull { it.id == pageID }
        val pageTitle = page?.title.orEmpty()
        val title = (widget as? AppHomeWidget)?.title ?: (widget as? ProviderHomeWidget)?.title.orEmpty()
        DikcizPinUndo.offer(
            DikcizPinUndo.Added(
                pageID = pageID.orEmpty(),
                pageTitle = pageTitle,
                widgetID = widget.id,
                title = title,
                shortcutID = shortcut?.id,
                shortcutPackage = shortcut?.`package`,
                user = shortcut?.userHandle,
            ),
        )
        DikcizMessages.show(applicationContext, getString(R.string.dikciz_pin_added, title, pageTitle))
        finish()
    }

    private fun releaseWidget() {
        if (pendingWidgetID == NO_WIDGET) return
        fromAsking { DikcizPinRequests.widgetHost(this).delete(pendingWidgetID) }
        pendingWidgetID = NO_WIDGET
    }

    /** Says why nothing was added (P-7) and closes. */
    private fun refuse(@StringRes reason: Int) {
        DikcizMessages.show(applicationContext, reason, long = true)
        finish()
    }
}
