package org.fossify.home.dikciz

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.os.SystemClock
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebMessage
import android.webkit.WebMessagePort
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebChromeClient
import android.webkit.WebViewClient
import android.widget.FrameLayout
import org.fossify.home.dikciz.home.HomeStates
import org.fossify.home.dikciz.home.WidgetLoadingShapeView
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import java.nio.charset.StandardCharsets
import kotlin.math.roundToInt

// detekt: single construction site; widget identity/context/logger plus distinct lifecycle and command callbacks, grouping them would only rename the same wiring
@Suppress("LongParameterList")
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
internal class DikcizHtmlWidgetView(
    context: Context,
    private var widget: HtmlHomeWidget,
    private val widgetContext: JSONObject,
    private val logger: DikcizLogger,
    private val executeCommand: (JSONObject) -> DikcizLocalCommands.Reply,
    private val onContentHeightChanged: (Int) -> Unit,
    private val onLongClick: () -> Unit,
    private val onRendererGone: () -> Unit,
    private val onNextStepAction: (
        DikcizDataConsentPrompt.NextStep,
        DikcizDataConsentPrompt.NextStepAction,
    ) -> Unit = { _, _ -> },
    // P2.2: validated app-cell menu request from widget JS.
    // Host returns true when it opened the popup (installed +
    // not hidden), which suppresses widget-edit for this touch.
    private val onAppMenuRequested: (
        HtmlWidgetAppMenuBridge.Payload,
        AppAnchorBounds,
        Boolean,
    ) -> Boolean = { _, _, _ -> false },
    // P2.3-T4c: validated app-cell drag request; same
    // guards as openAppMenu. Host begins the external drag
    // and dispatch routing owns MOVE/UP from there.
    private val onAppDragRequested: (
        HtmlWidgetAppMenuBridge.Payload,
        AppAnchorBounds,
        Boolean,
    ) -> Boolean = { _, _, _ -> false },
) : FrameLayout(context) {
    @Volatile
    private var lastUserTouchUptimeMs: Long = 0L
    @Volatile
    private var lastTouchDownUptimeMs: Long = 0L
    @Volatile
    private var appMenuHandledDownUptimeMs: Long = 0L

    // P2.2-F3: synchronous bridge-thread gesture claim (N5).
    private val appMenuGestureClaim = HtmlAppMenuGestureClaim()

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        lastUserTouchUptimeMs = SystemClock.uptimeMillis()
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            lastTouchDownUptimeMs = event.eventTime
            appMenuGestureClaim.onTouchDown()
        }
        return super.dispatchTouchEvent(event)
    }

    private val webView = WebView(context)
    // PL-5.8: still loading shape while the WebView prepares its first frame.
    private val loadingPlaceholder = WidgetLoadingShapeView(context, widget.title)
    private var brokenView: View? = null

    // One origin per placed instance, so IndexedDB, Cache Storage and
    // BroadcastChannel cannot cross between widgets.
    private val originHost: String =
        DikcizWidgetOrigin.host(DikcizWidgetOriginKind.Widget, widget.id)
    private val origin: String = "https://$originHost"
    private var commandBridge: DikcizWebCommandBridge? = null
    private var currentState = JSONObject(widget.state.toString())
    private var deliveredState = widget.serializedState
    private var deliveredItemStates = widget.serializedItemStates
    private var isBridgeReady = false
    private var messagePort: WebMessagePort? = null
    private var generation = INITIAL_GENERATION
    private var isReleased = false
    private var viewPaused = false
    private var publishedVisibility: Boolean? = null
    private var loadedDocumentBytes = EMPTY_DOCUMENT_BYTES
    // First-frame gate: the WebView stays transparent until its
    // first page finished and it is laid out at its final grid
    // size, so a card styled min-height:100vh cannot paint at a
    // provisional viewport larger than its cell (navy flash).
    private var firstPageFinished = false
    private var firstFrameRevealed = false
    private var pageScale = context.resources.displayMetrics.density

    // On-widget data-consent prompt (DikcizDataConsentPrompt):
    // placed widgets only, never custom apps (they hold no
    // consent). The address is host-bound from the widget
    // context, never supplied by widget JavaScript.
    private val consentAddress: String? =
        widgetContext.optString(FIELD_ADDRESS)
            .takeIf {
                it.isNotEmpty() &&
                    widgetContext.opt(FIELD_APP_ID) !is String
            }
    private val consentState = DikcizDataConsentPrompt.State()

    /**
     * Vertical scroll-region declaration from widget JavaScript
     * (`scrollRegion` host command), honoured only for
     * bundled-shipped source in v1: owner-authored widgets keep
     * today's paging behaviour. The home gesture detector reads
     * this through the activity's gesture context.
     */
    data class ScrollDeclaration(
        val canScrollUp: Boolean,
        val canScrollDown: Boolean,
    )

    @Volatile
    var scrollDeclaration: ScrollDeclaration? = null
        private set

    // PL-4.3: what the last touch-down probe found, per touch.
    private var scrollProbeTouch = NO_PROBE
    private var scrollProbeResult: DikcizScrollDirections? = null

    /**
     * Which way the content under a finger can still scroll
     * (a widget without a [scrollDeclaration]), so a vertical
     * drag scrolls it while it can and pages only at its
     * edge, either way. Reads layout only. Asked once per
     * touch ([touchSerial]); null until the page answers.
     */
    fun scrollDirectionsAt(
        rawX: Float,
        rawY: Float,
        touchSerial: Long,
    ): DikcizScrollDirections? {
        val webDirections = DikcizScrollDirections(
            canScrollUp = webView.canScrollVertically(-1),
            canScrollDown = webView.canScrollVertically(1),
        )
        if (webDirections.any) return webDirections
        if (scrollProbeTouch != touchSerial) {
            scrollProbeTouch = touchSerial
            scrollProbeResult = null
            val location = IntArray(2)
            getLocationOnScreen(location)
            val scale = pageScale.takeIf { it > 0f }
                ?: context.resources.displayMetrics.density
            val x = (rawX - location[0]) / scale
            val y = (rawY - location[1]) / scale
            webView.evaluateJavascript("($SCROLL_PROBE_SCRIPT)($x,$y)") { value ->
                if (scrollProbeTouch == touchSerial) {
                    // The page answers "up,down" as 0/1 flags;
                    // anything else reads as cannot scroll.
                    val flags = value?.trim('"')?.split(",")
                    scrollProbeResult = DikcizScrollDirections(
                        canScrollUp = flags?.getOrNull(0) == "1",
                        canScrollDown = flags?.getOrNull(1) == "1",
                    )
                }
            }
        }
        return scrollProbeResult
    }

    /**
     * Gesture-region declaration from widget JavaScript
     * (`gestureRegion` host command), honoured only for
     * bundled-shipped source like [scrollDeclaration]. The home
     * gesture detector reads it through the activity's gesture
     * context; the long-press listener below reads it directly.
     */
    @Volatile
    var gestureDeclaration: DikcizWidgetGestureRegion? = null
        private set

    /**
     * Whether a touch starting at raw screen coordinates belongs
     * to the declared gesture region (or the widget gesture is
     * already active). Converts through this view's screen
     * location and the WebView page scale, the inverse of the
     * CSS-pixel rect the widget declared.
     */
    fun isGestureRegionStart(rawX: Float, rawY: Float): Boolean {
        val declaration = gestureDeclaration ?: return false
        if (declaration.active) return true
        val location = IntArray(2)
        getLocationOnScreen(location)
        val scale = pageScale.takeIf { it > 0f }
            ?: context.resources.displayMetrics.density
        return declaration.contains(
            (rawX - location[0]) / scale,
            (rawY - location[1]) / scale,
        )
    }

    private val isBundledSource: Boolean by lazy {
        DikcizActivationPins.bundledSourceHash(
            widget.html, widget.css, widget.javascript,
        ) in DikcizActivationPins.BUNDLED_SOURCE_HASHES
    }
    private var consentOverlay: View? = null
    private var consentOverlayKind: String? = null
    private var consentDialog: AlertDialog? = null
    private val documentGestures = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(event: MotionEvent): Boolean = true

            override fun onLongPress(event: MotionEvent) {
                // Holding a declared gesture control (letter pad)
                // or dwelling while its gesture is active is
                // widget input, not a request for edit actions.
                // Event coordinates are WebView pixels; the
                // declaration is in CSS pixels.
                val scale = pageScale.takeIf { it > 0f }
                    ?: context.resources.displayMetrics.density
                val suppressed = gestureDeclaration
                    ?.suppressesLongPress(
                        event.x / scale, event.y / scale,
                    ) == true
                // P2.2: an app-cell menu already handled this
                // exact touch; widget-edit must not also fire.
                // Empty-background holds still open widget-edit.
                val gestureSeq = appMenuGestureClaim.activeGestureSeq()
                val appMenuHandled =
                    appMenuGestureClaim
                        .suppressNativeLongPress(gestureSeq) ||
                        (appMenuHandledDownUptimeMs != 0L &&
                            appMenuHandledDownUptimeMs == event.eventTime)
                if (!suppressed && !appMenuHandled) {
                    appMenuGestureClaim.recordNativeLongPress(gestureSeq)
                    onLongClick()
                }
            }
        },
    )

    init {
        clipChildren = true
        clipToPadding = true
        setBackgroundColor(Color.TRANSPARENT)
        webView.alpha = HIDDEN_FIRST_FRAME_ALPHA
        webView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            revealFirstFrameIfReady()
        }
        addView(
            webView,
            LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        addView(
            loadingPlaceholder,
            LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        configureWebView()
        loadWidget()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        publishVisibility()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (isAttachedToWindow) publishVisibility()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (isAttachedToWindow) publishVisibility()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        // Returning from the Android permission prompt or app
        // settings: the grant state behind a next-step card
        // may have changed. Granted means reload so the
        // widget re-reads its projection (rebuilding the card
        // alone left the stale unavailable result in place);
        // otherwise re-derive the card, e.g. swapping in the
        // Android-settings deep link on permanent denial. The
        // overlay-key check makes the latter a no-op when
        // nothing changed.
        if (hasWindowFocus && !isReleased &&
            !reloadIfDataAccessGranted()
        ) {
            refreshConsentOverlay()
        }
    }

    private fun publishVisibility() {
        if (isReleased || !isAttachedToWindow) return
        val visible = isShown && windowVisibility == View.VISIBLE
        if (viewPaused == visible) {
            viewPaused = !visible
            if (visible) webView.onResume() else webView.onPause()
        }
        if (publishedVisibility == visible) return
        publishedVisibility = visible
        webView.evaluateJavascript(
            "window.dikcizWidgetVisible=$visible;window.dispatchEvent(new CustomEvent('frecency-visibility',{detail:{visible:$visible}}));window.dispatchEvent(new CustomEvent('dikciz-visibility',{detail:{visible:$visible}}));",
            null,
        )
    }

    /**
     * Home-return boundary: widgets with transient search
     * state (Frequent) clear it. Fires on retained
     * neighbor pages too, so returning to that page later
     * does not resurrect a stale query.
     */
    fun notifyHomeReturn() {
        if (isReleased) return
        webView.evaluateJavascript(
            "window.dispatchEvent(new CustomEvent('frecency-home-return'));" +
                "window.dispatchEvent(new CustomEvent('dikciz-home-return'));",
            null,
        )
    }

    /**
     * Installed set changed (install/uninstall/update).
     * No package name crosses into widget JS: a widget
     * that cares re-reads its consented projection.
     */
    fun notifyPackageChange() {
        if (isReleased) return
        webView.evaluateJavascript(
            "window.dispatchEvent(new CustomEvent('frecency-package-change'));" +
                "window.dispatchEvent(new CustomEvent('dikciz-package-change'));",
            null,
        )
    }

    override fun onDetachedFromWindow() {
        release()
        super.onDetachedFromWindow()
    }

    private fun configureWebView() {
        webView.apply {
            setBackgroundColor(Color.TRANSPARENT)
            settings.javaScriptEnabled = true
            // DOM storage stays off: documented state is config state and
            // instance files, not origin storage.
            settings.domStorageEnabled = false
            // Cookies are app-wide in WebView and a Domain attribute could
            // otherwise cross per-widget subdomains. Nothing in the
            // launcher needs cookies, so refuse them outright.
            CookieManager.getInstance().setAcceptCookie(false)
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            isLongClickable = true
            setOnTouchListener { _, event ->
                documentGestures.onTouchEvent(event)
                // A finished touch cannot leave the gesture
                // declared active (missed pointercancel, JS
                // error): the rect stays, the active flag clears,
                // so paging/long-press outside the region recover.
                if (event.actionMasked == MotionEvent.ACTION_UP ||
                    event.actionMasked == MotionEvent.ACTION_CANCEL
                ) {
                    gestureDeclaration?.takeIf { it.active }?.let {
                        gestureDeclaration = it.copy(active = false)
                    }
                }
                false
            }
            setOnLongClickListener { true }
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                    logConsoleMessage(message)
                    return true
                }
            }
            webViewClient = object : WebViewClient() {
                override fun onScaleChanged(view: WebView, oldScale: Float, newScale: Float) {
                    if (newScale.isFinite() && newScale > 0f) {
                        pageScale = newScale
                    }
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    return request.isForMainFrame && request.url.host != originHost
                }

                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest,
                ): android.webkit.WebResourceResponse? {
                    // Hardened fork: widgets get no network. Block every
                    // http(s) subresource except the local widget origin;
                    // CSP above is the second layer.
                    val scheme = request.url.scheme
                    if ((scheme == "http" || scheme == HTTPS) && request.url.host != originHost) {
                        return android.webkit.WebResourceResponse(
                            "text/plain",
                            "utf-8",
                            java.io.ByteArrayInputStream(ByteArray(0)),
                        )
                    }
                    return null
                }

                override fun onPageFinished(view: WebView, url: String) {
                    val uri = Uri.parse(url)
                    if (
                        uri.scheme != HTTPS ||
                        uri.host != originHost ||
                        uri.getQueryParameter(GENERATION_QUERY) != generation.toString()
                    ) {
                        return
                    }
                    firstPageFinished = true
                    revealFirstFrameIfReady()
                    connectCommandBridge(view, generation)
                }

                override fun onReceivedError(
                    view: WebView,
                    request: WebResourceRequest,
                    error: WebResourceError,
                ) {
                    if (request.isForMainFrame) {
                        showBrokenState()
                    }
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    logger.error(
                        EVENT_RENDERER_GONE,
                        htmlDiagnosticFields(REASON_RENDERER_GONE),
                    )
                    release()
                    onRendererGone()
                    return true
                }
            }
        }
    }

    private fun revealFirstFrameIfReady() {
        if (!dikcizHtmlWidgetShouldReveal(
                alreadyRevealed = firstFrameRevealed,
                pageFinished = firstPageFinished,
                widthPixels = webView.width,
                heightPixels = webView.height,
            )
        ) {
            return
        }
        firstFrameRevealed = true
        loadingPlaceholder.visibility = View.GONE
        webView.alpha = REVEALED_ALPHA
    }

    internal fun showBrokenState() {
        loadingPlaceholder.visibility = View.GONE
        brokenView?.let(::removeView)
        val broken = HomeStates.brokenWidgetView(context, widget.title) {
            brokenView?.let(::removeView)
            brokenView = null
            firstFrameRevealed = false
            firstPageFinished = false
            webView.alpha = HIDDEN_FIRST_FRAME_ALPHA
            loadingPlaceholder.visibility = View.VISIBLE
            loadWidget()
        }
        brokenView = broken
        addView(
            broken,
            LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    private fun logConsoleMessage(message: ConsoleMessage) {
        val fields = htmlDiagnosticFields(message.message()).toMutableMap()
        fields[FIELD_CONSOLE_LEVEL] = message.messageLevel().name.lowercase()
        fields[FIELD_LINE_NUMBER] = message.lineNumber()
        fields[FIELD_SOURCE_ID] = message.sourceId()
        when (message.messageLevel()) {
            ConsoleMessage.MessageLevel.ERROR -> logger.error(EVENT_CONSOLE, fields)
            ConsoleMessage.MessageLevel.WARNING -> logger.warn(EVENT_CONSOLE, fields)
            else -> logger.debug(EVENT_CONSOLE, fields)
        }
    }

    private fun htmlDiagnosticFields(reason: String): Map<String, Any> {
        val appID = widgetContext.opt("appId") as? String
        return if (appID == null) {
            mapOf(
                FIELD_REASON to reason,
                FIELD_WIDGET_ID to widget.id,
            )
        } else {
            mapOf(FIELD_REASON to reason, "app_id" to appID)
        }
    }

    private fun loadWidget() {
        generation++
        isBridgeReady = false
        // Fresh document re-declares its gesture region on
        // layout; never honour a stale rect/active flag from the
        // previous document.
        gestureDeclaration = null
        deliveredState = currentState.toString()
        deliveredItemStates = widgetContext.optJSONObject(DikcizHtmlWidgetStateStore.ITEM_STATES_FIELD)?.toString()
            ?: widget.serializedItemStates
        publishedVisibility = null
        releaseCommandBridge()
        val document = DikcizHtmlWidgetDocument.create(
            widget = widget,
            widgetContext = widgetContext,
            state = currentState,
            fontScale = resources.configuration.fontScale,
            reducedMotion = org.fossify.home.dikciz.ui.UiMotion.reducedMotion(context),
            bundledWidget = isBundledSource,
        )
        loadedDocumentBytes = document.toByteArray(StandardCharsets.UTF_8).size
        webView.loadDataWithBaseURL(
            "$origin/$WIDGET_PATH_SEGMENT/${Uri.encode(widget.id)}?$GENERATION_QUERY=$generation",
            document,
            HTML_MIME,
            CHARSET,
            null,
        )
        logger.info(EVENT_WIDGET_LOADING, mapOf(FIELD_WIDGET_ID to widget.id))
    }

    private fun connectCommandBridge(view: WebView, documentGeneration: Long) {
        val channel = view.createWebMessageChannel()
        messagePort?.close()
        messagePort = channel[0]
        commandBridge?.close()
        commandBridge = DikcizWebCommandBridge(
            widget.id,
            { request ->
                val reply = interceptScrollRegion(request)
                    ?: interceptGestureRegion(request)
                    ?: executeCommand(request)
                observeDataProjection(request, reply.response)
                reply
            },
            logger,
        ) { response ->
            if (documentGeneration == generation) {
                channel[0].postMessage(WebMessage(response))
            }
        }
        channel[0].setWebMessageCallback(object : WebMessagePort.WebMessageCallback() {
            override fun onMessage(source: WebMessagePort, message: WebMessage) {
                if (documentGeneration != generation) {
                    return
                }
                message.data?.let { payload ->
                    if (consumeContentHeight(payload)) {
                        return
                    }
                    if (consumeAppMenu(payload)) {
                        return
                    }
                    if (consumeAppDrag(payload)) {
                        return
                    }
                    commandBridge?.receive(payload)
                }
            }
        })
        val api = context.assets.open(API_ASSET).bufferedReader().use { reader -> reader.readText() }
        view.evaluateJavascript(api) {
            if (documentGeneration == generation) {
                isBridgeReady = true
                deliverState(currentState)
                widgetContext.optJSONObject(DikcizHtmlWidgetStateStore.ITEM_STATES_FIELD)?.let(::deliverItemStates)
                view.postWebMessage(WebMessage(BRIDGE_MESSAGE, arrayOf(channel[1])), Uri.parse(origin))
                publishedVisibility = null
                publishVisibility()
            }
        }
    }

    /**
     * Watch bridge replies for data-projection consent state.
     * Runs on the bridge worker thread; UI work posts to the
     * main thread. A no-consent refusal raises the native
     * Allow overlay on this widget (this is also the prompt on
     * widget add: the first load's failed read shows it, no
     * modal interrupts placement). A successful read clears
     * the prompt for that kind.
     */
    private fun observeDataProjection(
        request: JSONObject,
        response: JSONObject,
    ) {
        if (consentAddress == null) return
        val refused = DikcizDataConsentPrompt
            .noConsentKind(request, response)
        val nextStep = if (refused == null) {
            DikcizDataConsentPrompt
                .unavailableNextStep(request, response)
        } else {
            null
        }
        val succeeded = if (refused == null && nextStep == null) {
            DikcizDataConsentPrompt.successKind(request, response)
        } else {
            null
        }
        if (refused == null && nextStep == null &&
            succeeded == null
        ) {
            return
        }
        post {
            if (isReleased) return@post
            when {
                refused != null ->
                    if (consentState.onNoConsent(refused)) {
                        refreshConsentOverlay()
                    }
                nextStep != null ->
                    if (consentState.onUnavailable(nextStep)) {
                        refreshConsentOverlay()
                    }
                succeeded != null ->
                    if (consentState.onResolved(succeeded)) {
                        refreshConsentOverlay()
                    }
            }
        }
    }

    /**
     * Reload when a pending calendar/contacts next step is
     * now unblocked (domain enrolled for reads and Android
     * permission granted): clear the resolved kind(s),
     * refresh the overlay, and reload
     * so the widget re-reads its projection instead of
     * keeping the stale unavailable result under a rebuilt
     * asking card. [domainKind] restricts the check to one
     * projection kind ("agenda"/"contacts") when the caller
     * knows which domain was just granted; null checks every
     * pending step against its live grant state (focus
     * return from Android settings, where no permission
     * result is delivered). Clearing the pending step makes
     * repeat calls no-ops, so the permission-result and
     * focus-return paths cannot double-reload. True when a
     * reload was started.
     */
    fun reloadIfDataAccessGranted(
        domainKind: String? = null,
    ): Boolean {
        if (isReleased || consentAddress == null) return false
        val activity = context as? Activity ?: return false
        val grantedKinds = consentState
            .pendingNextStepsSnapshot()
            .filter { step ->
                domainKind == null || step.kind == domainKind
            }
            .filter { step ->
                val domain = DikcizPermissionUx.forKind(step.kind)
                val grantState = domain?.let {
                    DikcizPermissionUx.grantState(activity, it)
                }
                val enrolled = domain?.let {
                    DikcizDataSurface.enrolled(it.domain, false)
                } ?: false
                DikcizDataConsentPrompt
                    .shouldReloadOnGrant(step, grantState, enrolled)
            }
            .map { step -> step.kind }
            .distinct()
        if (grantedKinds.isEmpty()) return false
        grantedKinds.forEach { kind ->
            consentState.onResolved(kind)
        }
        refreshConsentOverlay()
        if (!isReleased) loadWidget()
        return true
    }

    /**
     * Render the prompt overlay: a pending consent Allow card
     * first, otherwise the next-step card for a consented but
     * blocked read (enrolment/permission/gate), whose button
     * deep-links the settings surface that fixes it. Same-card
     * re-renders keep the arming clock untouched.
     */
    private fun refreshConsentOverlay() {
        val address = consentAddress ?: return
        val kind = consentState.current()
        val nextStep = if (kind == null) {
            consentState.currentNextStep()
        } else {
            null
        }
        // The grant state is part of the card identity: a
        // permission denial that turns permanent must replace
        // the Grant button with the Android-settings deep
        // link, not keep offering a prompt Android will
        // silently swallow.
        val grantState = nextStep?.let { step ->
            DikcizPermissionUx.forKind(step.kind)?.let { domain ->
                (context as? Activity)?.let { activity ->
                    DikcizPermissionUx.grantState(activity, domain)
                }
            }
        }
        val overlayKey = kind?.let { "consent:$it" }
            ?: nextStep?.let { "next:${it.key}:$grantState" }
        if (overlayKey == null) {
            consentOverlay?.let(::removeView)
            consentOverlay = null
            consentOverlayKind = null
            return
        }
        if (overlayKey == consentOverlayKind &&
            consentOverlay != null
        ) {
            return
        }
        val activity = context as? Activity ?: return
        if (activity.isFinishing || activity.isDestroyed) return
        consentOverlay?.let(::removeView)
        val margin = (CONSENT_OVERLAY_MARGIN_DP *
            context.resources.displayMetrics.density).roundToInt()
        val overlay = if (kind != null) {
            val request = DikcizDataConsentPrompt.Request(
                kind = kind,
                widgetAddress = address,
                widgetTitle = widget.title,
            )
            DikcizDataConsentPrompt.createOverlay(
                context = context,
                request = request,
                shownAtUptimeMilliseconds =
                    SystemClock.uptimeMillis(),
                onAllow = {
                    if (!isReleased &&
                        !activity.isFinishing &&
                        !activity.isDestroyed
                    ) {
                        consentDialog?.dismiss()
                        consentDialog =
                            DikcizDataConsentPrompt
                                .showConfirmation(activity, request) {
                                    // Consented: clear this kind,
                                    // show any next prompt, and
                                    // reload so the widget reads
                                    // its data now.
                                    consentState.onResolved(kind)
                                    refreshConsentOverlay()
                                    if (!isReleased) loadWidget()
                                }
                    }
                },
                onDismiss = {
                    consentState.onDismiss(kind)
                    refreshConsentOverlay()
                },
                onLongClick = onLongClick,
            )
        } else {
            val step = nextStep!!
            val action = DikcizDataConsentPrompt
                .nextStepAction(step, grantState)
            val buttonText = DikcizDataConsentPrompt
                .nextStepButtonText(context.resources, step, grantState)
            DikcizDataConsentPrompt.createPromptCard(
                context = context,
                message = DikcizDataConsentPrompt
                    .nextStepMessage(context.resources, step, grantState),
                primaryText = buttonText,
                primaryDescription = buttonText,
                shownAtUptimeMilliseconds =
                    SystemClock.uptimeMillis(),
                onPrimary = {
                    // Grant / turn-on / Android-settings taps
                    // keep the card pending: the grant reloads
                    // the widget (permission result, already-
                    // granted enrolment, or focus return from
                    // Android settings), and permanent denial
                    // swaps in the settings deep link.
                    // Settings-surface deep links dismiss, as
                    // before, so the card is not left under
                    // the dialog.
                    if (action ==
                        DikcizDataConsentPrompt.NextStepAction
                            .OpenDataSurface ||
                        action ==
                        DikcizDataConsentPrompt.NextStepAction
                            .OpenPrivileged
                    ) {
                        consentState.onNextStepDismiss(step)
                        refreshConsentOverlay()
                    }
                    onNextStepAction(step, action)
                },
                onDismiss = {
                    consentState.onNextStepDismiss(step)
                    refreshConsentOverlay()
                },
                onLongClick = onLongClick,
            )
        }
        consentOverlay = overlay
        consentOverlayKind = overlayKey
        addView(
            overlay,
            LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM,
            ).apply { setMargins(margin, margin, margin, margin) },
        )
    }

    /**
     * Host-protocol `scrollRegion` declaration: widget JS reports
     * whether its vertical list can still scroll each way. This
     * never reaches the command registry (no grant, no audit
     * entry, no data); it only steers touch precedence, and only
     * for bundled-shipped source. Malformed declarations are
     * ignored with a plain failure reply.
     */
    private fun interceptScrollRegion(
        request: JSONObject,
    ): DikcizLocalCommands.Reply? {
        if (request.optString(DikcizAutomationControlPlane.KEY_TYPE) !=
            COMMAND_SCROLL_REGION
        ) {
            return null
        }
        val requestID =
            request.opt(DikcizAutomationControlPlane.KEY_REQUEST_ID)
        val axis = request.optString("axis")
        val canUp = request.opt("canScrollUp") as? Boolean
        val canDown = request.opt("canScrollDown") as? Boolean
        if (axis != "vertical" || canUp == null || canDown == null) {
            return DikcizLocalCommands.failure(
                requestID,
                DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED,
                "scrollRegion needs axis=vertical and boolean " +
                    "canScrollUp/canScrollDown",
            )
        }
        if (isBundledSource) {
            scrollDeclaration = ScrollDeclaration(canUp, canDown)
        }
        val response = JSONObject()
            .put(
                DikcizAutomationControlPlane.KEY_TYPE,
                DikcizAutomationControlPlane.TYPE_RESULT,
            )
            .put(
                DikcizAutomationControlPlane.KEY_REQUEST_ID,
                requestID ?: JSONObject.NULL,
            )
            .put(
                DikcizAutomationControlPlane.KEY_RESULT,
                JSONObject().put("declared", isBundledSource),
            )
        return DikcizLocalCommands.Reply(
            response, COMMAND_SCROLL_REGION,
        ) {}
    }

    /**
     * Host-protocol `gestureRegion` declaration: widget JS reports
     * the CSS-pixel rect of its hold-and-swipe control (declared
     * on layout, before any touch, so the native detector can
     * carve the touch out at ACTION_DOWN) and whether the
     * gesture is active. Same trust shape as `scrollRegion`:
     * never reaches the command registry, steers touch
     * precedence only, bundled-shipped source only, malformed
     * declarations ignored with a plain failure reply.
     */
    private fun interceptGestureRegion(
        request: JSONObject,
    ): DikcizLocalCommands.Reply? {
        if (request.optString(DikcizAutomationControlPlane.KEY_TYPE) !=
            COMMAND_GESTURE_REGION
        ) {
            return null
        }
        val requestID =
            request.opt(DikcizAutomationControlPlane.KEY_REQUEST_ID)
        val left = (request.opt("left") as? Number)?.toDouble()
        val top = (request.opt("top") as? Number)?.toDouble()
        val right = (request.opt("right") as? Number)?.toDouble()
        val bottom = (request.opt("bottom") as? Number)?.toDouble()
        val active = request.opt("active") as? Boolean
        val declaration = if (
            left != null && top != null && right != null &&
            bottom != null && active != null
        ) {
            DikcizWidgetGestureRegion.validated(
                left, top, right, bottom, active,
            )
        } else {
            null
        }
        if (declaration == null) {
            return DikcizLocalCommands.failure(
                requestID,
                DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED,
                "gestureRegion needs numeric left/top/right/bottom " +
                    "forming a bounded rect and boolean active",
            )
        }
        if (isBundledSource) {
            gestureDeclaration = declaration
        }
        val response = JSONObject()
            .put(
                DikcizAutomationControlPlane.KEY_TYPE,
                DikcizAutomationControlPlane.TYPE_RESULT,
            )
            .put(
                DikcizAutomationControlPlane.KEY_REQUEST_ID,
                requestID ?: JSONObject.NULL,
            )
            .put(
                DikcizAutomationControlPlane.KEY_RESULT,
                JSONObject().put("declared", isBundledSource),
            )
        return DikcizLocalCommands.Reply(
            response, COMMAND_GESTURE_REGION,
        ) {}
    }

    fun requestContentHeight(): Boolean {
        if (isReleased || messagePort == null) {
            return false
        }
        webView.evaluateJavascript(CONTENT_HEIGHT_REQUEST_JAVASCRIPT, null)
        return true
    }

    fun deliverAutomationEvent(event: JSONObject): Boolean {
        if (isReleased || messagePort == null) {
            return false
        }
        webView.evaluateJavascript(
            EVENT_DELIVERY_JAVASCRIPT_PREFIX + JSONObject.quote(event.toString()) + EVENT_DELIVERY_JAVASCRIPT_SUFFIX,
            null,
        )
        return true
    }

    fun acceptsAutomationEvent(event: DikcizAutomationEvent): Boolean {
        return widget.eventSubscriptions.any { subscription -> subscription.matches(event) }
    }

    fun deliverState(state: JSONObject): Boolean {
        currentState = JSONObject(state.toString())
        if (isReleased || !isBridgeReady || messagePort == null) return false
        val serializedState = currentState.toString()
        if (deliveredState == serializedState) return true
        deliveredState = serializedState
        webView.evaluateJavascript(
            STATE_DELIVERY_JAVASCRIPT_PREFIX + JSONObject.quote(currentState.toString()) +
                STATE_DELIVERY_JAVASCRIPT_SUFFIX,
            null,
        )
        return true
    }

    fun deliverItemStates(states: JSONObject): Boolean {
        widgetContext.put(DikcizHtmlWidgetStateStore.ITEM_STATES_FIELD, JSONObject(states.toString()))
        if (isReleased || !isBridgeReady || messagePort == null) return false
        val serializedStates = states.toString()
        if (deliveredItemStates == serializedStates) return true
        deliveredItemStates = serializedStates
        webView.evaluateJavascript(
            "window.dikciz?.receiveItemStates(" + JSONObject.quote(states.toString()) + ")",
            null,
        )
        return true
    }

    fun patchDom(
        selector: String,
        values: JSONObject,
        onComplete: (String) -> Unit,
    ) {
        if (isReleased || messagePort == null) {
            onComplete(DikcizHtmlDomPatchOutcome.TargetNotRendered)
            return
        }
        webView.evaluateJavascript(domPatchJavaScript(selector, values)) { result ->
            onComplete(parseDomPatchOutcome(result))
        }
    }

    fun requestRendererCrash(): Boolean {
        if (isReleased) {
            return false
        }
        webView.loadUrl(RENDERER_CRASH_TEST_URL)
        return true
    }

    fun widgetID(): String = widget.id

    fun documentByteCount(): Int = loadedDocumentBytes

    /**
     * P2.2 `window.frecency.openAppMenu` host side: 1000ms
     * user-gesture gate, rect clamped inside the WebView's
     * on-screen bounds, malformed payload is a silent no-op
     * (debug log only). Never reaches the command registry.
     */
    private fun consumeAppMenu(payload: String): Boolean =
        consumeAppCellMessage(
            payload, APP_MENU_MESSAGE_TYPE, onAppMenuRequested,
        )

    private fun consumeAppDrag(payload: String): Boolean =
        consumeAppCellMessage(
            payload, APP_DRAG_MESSAGE_TYPE, onAppDragRequested,
        )

    private fun consumeAppCellMessage(
        payload: String,
        messageType: String,
        handler: (
            HtmlWidgetAppMenuBridge.Payload,
            AppAnchorBounds,
            Boolean,
        ) -> Boolean,
    ): Boolean {
        val document = runCatching { JSONObject(payload) }.getOrNull()
            ?: return false
        if (document.optString(TYPE_KEY) != messageType) {
            return false
        }
        val parsed = HtmlWidgetAppMenuBridge.parse(
            document.optJSONObject(APP_MENU_PAYLOAD_KEY),
        )
        val now = SystemClock.uptimeMillis()
        if (parsed == null ||
            !HtmlWidgetAppMenuBridge.gestureGateOpen(
                now, lastUserTouchUptimeMs,
            )
        ) {
            logger.debug(
                EVENT_APP_MENU_REJECTED,
                htmlDiagnosticFields(REASON_APP_MENU_REJECTED),
            )
            return true
        }
        val location = IntArray(2)
        webView.getLocationOnScreen(location)
        val scale = pageScale.takeIf { it > 0f }
            ?: context.resources.displayMetrics.density
        val bounds = HtmlWidgetAppMenuBridge.clampToWebView(
            rect = parsed.rect,
            scale = scale,
            webLeftPx = location[0],
            webTopPx = location[1],
            webWidthPx = webView.width,
            webHeightPx = webView.height,
        )
        val downUptime = lastTouchDownUptimeMs
        // P2.2-F3: claim synchronously on bridge-message
        // handling, BEFORE posting the popup work, so a native
        // long-press firing during post latency is suppressed.
        val gestureSeq = appMenuGestureClaim.claimCurrentGesture()
        post {
            if (isReleased) return@post
            // Single-overlay: if native widget-edit already
            // fired for this same gesture (extreme lag), host
            // dismisses it after validation, before showing the
            // app popup. Invalid payload dismisses nothing and
            // releases the claim.
            val supersedesWidgetEdit =
                appMenuGestureClaim.nativeFiredFor(gestureSeq)
            if (handler(
                    parsed, bounds, supersedesWidgetEdit,
                )
            ) {
                appMenuHandledDownUptimeMs = downUptime
            } else {
                appMenuGestureClaim.clearClaimIf(gestureSeq)
            }
        }
        return true
    }

    private fun consumeContentHeight(payload: String): Boolean {
        val message = try {
            JSONObject(payload)
        } catch (_: JSONException) {
            return false
        }
        if (message.optString(TYPE_KEY) != CONTENT_HEIGHT_MESSAGE_TYPE) {
            return false
        }
        val heightValue = message.opt(HEIGHT_KEY) as? Number ?: return true
        val height = heightValue.toDouble()
        if (!height.isFinite() || height < MINIMUM_CONTENT_HEIGHT_CSS_PIXELS) {
            return true
        }
        onContentHeightChanged(cssPixelsToViewPixels(height))
        return true
    }

    private fun domPatchJavaScript(selector: String, values: JSONObject): String {
        val patch = JSONObject()
            .put(SELECTOR_KEY, selector)
            .put(VALUES_KEY, JSONObject(values.toString()))
        return """
            (function(serializedPatch) {
                const patch = JSON.parse(serializedPatch);
                const hasOwn = Object.prototype.hasOwnProperty;
                const values = patch.values;
                let target;
                try {
                    target = document.querySelector(patch.selector);
                } catch (error) {
                    return JSON.stringify({ outcome: "${DikcizHtmlDomPatchOutcome.SelectorInvalid}" });
                }
                if (!target) {
                    return JSON.stringify({ outcome: "${DikcizHtmlDomPatchOutcome.SelectorNotFound}" });
                }
                if (hasOwn.call(values, "value") && !("value" in target)) {
                    return JSON.stringify({ outcome: "${DikcizHtmlDomPatchOutcome.TargetPropertyUnavailable}" });
                }
                try {
                    if (hasOwn.call(values, "text")) target.textContent = values.text;
                    if (hasOwn.call(values, "html")) target.innerHTML = values.html;
                    if (hasOwn.call(values, "value")) target.value = values.value;
                    if (hasOwn.call(values, "className")) target.setAttribute("class", values.className);
                    if (hasOwn.call(values, "attributes")) {
                        Object.entries(values.attributes).forEach(([name, value]) => target.setAttribute(name, value));
                    }
                    return JSON.stringify({ outcome: "${DikcizHtmlDomPatchOutcome.Executed}" });
                } catch (error) {
                    return JSON.stringify({ outcome: "${DikcizHtmlDomPatchOutcome.OperationFailed}" });
                }
            })(${JSONObject.quote(patch.toString())});
        """.trimIndent()
    }

    private fun parseDomPatchOutcome(result: String?): String {
        if (result == null) {
            return DikcizHtmlDomPatchOutcome.OperationFailed
        }
        val serializedOutcome = try {
            JSONTokener(result).nextValue() as? String
        } catch (_: JSONException) {
            null
        }
        if (serializedOutcome == null) {
            return DikcizHtmlDomPatchOutcome.OperationFailed
        }
        return try {
            JSONObject(serializedOutcome).optString(OUTCOME_KEY)
                .takeIf(DikcizHtmlDomPatchOutcome::isKnown)
                ?: DikcizHtmlDomPatchOutcome.OperationFailed
        } catch (_: JSONException) {
            DikcizHtmlDomPatchOutcome.OperationFailed
        }
    }

    private fun cssPixelsToViewPixels(height: Double): Int {
        return (height * pageScale).roundToInt()
    }

    private fun release() {
        if (isReleased) {
            return
        }
        isReleased = true
        consentDialog?.dismiss()
        consentDialog = null
        consentOverlay?.let(::removeView)
        consentOverlay = null
        consentOverlayKind = null
        val address = widgetContext.optString("address")
        generation++
        releaseCommandBridge()
        webView.stopLoading()
        webView.destroy()
    }

    private fun releaseCommandBridge() {
        commandBridge?.close()
        commandBridge = null
        messagePort?.close()
        messagePort = null
    }

    private companion object {
        const val API_ASSET = "web/page-api.js"
        const val BRIDGE_MESSAGE = "dikciz-slots"
        const val CHARSET = "UTF-8"
        const val CONSENT_OVERLAY_MARGIN_DP = 12
        const val CONTENT_HEIGHT_MESSAGE_TYPE = "htmlContentHeight"
        const val APP_MENU_MESSAGE_TYPE = "openAppMenu"
        const val APP_DRAG_MESSAGE_TYPE = "startAppDrag"
        const val APP_MENU_PAYLOAD_KEY = "payload"
        const val EVENT_APP_MENU_REJECTED = "html_app_menu_rejected"
        const val REASON_APP_MENU_REJECTED = "app_menu_rejected"
        const val COMMAND_SCROLL_REGION = "scrollRegion"
        const val NO_PROBE = -1L
        // Answers "up,down" as 0/1 flags. An iframe's inside
        // is unreadable, so it keeps the old answer: it can
        // scroll down (a swipe-up is its), up unknown as no.
        const val SCROLL_PROBE_SCRIPT = "function(x,y){" +
            "var e=document.elementFromPoint(x,y),u=0,d=0;" +
            "while(e&&e!==document.body&&e!==document.documentElement){" +
            "if(e.tagName==='IFRAME')return '0,1';" +
            "var o=getComputedStyle(e).overflowY;" +
            "if(o==='auto'||o==='scroll'){" +
            "if(e.scrollTop>1)u=1;" +
            "if(e.scrollTop+e.clientHeight<e.scrollHeight-1)d=1;}" +
            "e=e.parentElement;}return u+','+d;}"
        const val COMMAND_GESTURE_REGION = "gestureRegion"
        const val CONTENT_HEIGHT_REQUEST_JAVASCRIPT = "window.dikciz?.fitContent?.()"
        const val EMPTY_DOCUMENT_BYTES = 0
        const val EVENT_CONSOLE = "html_widget_console"
        const val EVENT_DELIVERY_JAVASCRIPT_PREFIX = "window.dikciz?.receiveEvent?.("
        const val EVENT_DELIVERY_JAVASCRIPT_SUFFIX = ")"
        const val EVENT_RENDERER_GONE = "html_widget_renderer_gone"
        const val EVENT_WIDGET_LOADING = "html_widget_loading"
        const val FIELD_ADDRESS = "address"
        const val FIELD_APP_ID = "appId"
        const val FIELD_CONSOLE_LEVEL = "console_level"
        const val FIELD_LINE_NUMBER = "line_number"
        const val FIELD_REASON = "reason"
        const val FIELD_SOURCE_ID = "source_id"
        const val FIELD_WIDGET_ID = "widget_id"
        const val GENERATION_QUERY = "generation"
        const val HEIGHT_KEY = "height"
        const val HTML_MIME = "text/html"
        const val HTTPS = "https"
        const val HIDDEN_FIRST_FRAME_ALPHA = 0f
        const val INITIAL_GENERATION = 0L
        const val MINIMUM_CONTENT_HEIGHT_CSS_PIXELS = 0.0
        const val OUTCOME_KEY = "outcome"
        const val REASON_RENDERER_GONE = "renderer_gone"
        const val RENDERER_CRASH_TEST_URL = "chrome://crash"
        const val REVEALED_ALPHA = 1f
        const val SCROLL_BEHAVIOR_SMOOTH = "smooth"
        const val STATE_DELIVERY_JAVASCRIPT_PREFIX = "window.dikciz?.receiveState?.("
        const val STATE_DELIVERY_JAVASCRIPT_SUFFIX = ")"
        const val SELECTOR_KEY = "selector"
        const val TYPE_KEY = "type"
        const val VALUES_KEY = "values"
        const val WIDGET_PATH_SEGMENT = "widgets"
    }
}

internal object DikcizHtmlWidgetDocument {
    fun byteCount(widget: HtmlHomeWidget, widgetContext: JSONObject): Int {
        return create(widget, widgetContext).toByteArray(StandardCharsets.UTF_8).size
    }

    fun create(
        widget: HtmlHomeWidget,
        widgetContext: JSONObject,
        state: JSONObject = widget.state,
        fontScale: Float = 1f,
        reducedMotion: Boolean = false,
        bundledWidget: Boolean = false,
    ): String {
        val serializedState = state.toString().replace("<", ESCAPED_LESS_THAN)
        val context = widgetContext.toString().replace("<", ESCAPED_LESS_THAN)
        val heightStyle = if (widget.heightMode == HtmlWidgetHeightMode.Content) {
            DOCUMENT_CONTENT_HEIGHT_STYLE
        } else {
            DOCUMENT_FIXED_HEIGHT_STYLE
        }
        // PL-5.9: bundled widgets follow system font up to 1.5x and honor app reduced-motion;
        // user-authored widgets remain untouched.
        val bundledStyle = if (bundledWidget) {
            val cappedScale = fontScale.coerceIn(MIN_BUNDLED_FONT_SCALE, MAX_BUNDLED_FONT_SCALE)
            val motionRule = if (reducedMotion) {
                "*{animation:none!important;transition:none!important;scroll-behavior:auto!important}"
            } else {
                ""
            }
            ":root{--fr-font-scale:$cappedScale;}$motionRule"
        } else {
            ""
        }
        return """
            <!doctype html>
            <html>
              <head>
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data: blob:; font-src data:; media-src data: blob:; connect-src 'none'; frame-src 'none'; object-src 'none'; base-uri 'none'; form-action 'none'">
                <style>${org.fossify.home.dikciz.ui.UiTheme.current.cssVariables()}${bundledStyle}html,body{margin:0;width:100%;$heightStyle;background:transparent;color:var(--fr-on-surface);font-family:sans-serif}@media (prefers-reduced-motion: reduce){*{animation:none!important;transition:none!important}}</style>
                <style>${widget.css}</style>
                <style>$DOCUMENT_SCROLLBAR_STYLE*{-webkit-user-select:none!important;user-select:none!important;-webkit-touch-callout:none!important}</style>
              </head>
              <body>
                ${widget.html}
                <script data-dikciz-internal>window.dikcizWidgetState={"${widget.id}":$serializedState};window.dikcizSelfWidget=$context;</script>
                <script data-dikciz-internal>document.addEventListener("selectstart",event=>event.preventDefault(),true);document.addEventListener("contextmenu",event=>event.preventDefault(),true);</script>
                <script data-dikciz-internal>${widget.javascript}</script>
              </body>
            </html>
        """.trimIndent()
    }

    private const val MIN_BUNDLED_FONT_SCALE = 0.85f
    private const val MAX_BUNDLED_FONT_SCALE = 1.5f

    private const val DOCUMENT_SCROLLBAR_STYLE = "*{scrollbar-width:none!important}*::-webkit-scrollbar{display:none!important}"
    private const val DOCUMENT_CONTENT_HEIGHT_STYLE = "min-height:0;"
    private const val DOCUMENT_FIXED_HEIGHT_STYLE = "min-height:100%;"
    private const val ESCAPED_LESS_THAN = "\\u003c"
}

internal object DikcizHtmlDomPatchOutcome {
    const val Executed = "executed"
    const val OperationFailed = "dom_operation_failed"
    const val SelectorInvalid = "selector_invalid"
    const val SelectorNotFound = "selector_not_found"
    const val TargetNotHtml = "target_not_html"
    const val TargetNotRendered = "target_not_rendered"
    const val TargetPropertyUnavailable = "target_property_unavailable"

    fun isKnown(outcome: String): Boolean {
        return outcome in KNOWN_OUTCOMES
    }

    private val KNOWN_OUTCOMES = setOf(
        Executed,
        OperationFailed,
        SelectorInvalid,
        SelectorNotFound,
        TargetPropertyUnavailable,
    )
}
