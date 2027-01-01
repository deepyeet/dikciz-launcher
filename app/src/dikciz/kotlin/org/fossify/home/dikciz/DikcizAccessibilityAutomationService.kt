package org.fossify.home.dikciz

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import android.view.Display
import android.view.ViewConfiguration
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import java.util.ArrayDeque
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONArray
import org.json.JSONObject

internal const val DIKCIZ_ACCESSIBILITY_MAXIMUM_GESTURE_COORDINATE = 10_000
internal const val DIKCIZ_ACCESSIBILITY_MAXIMUM_GESTURE_DURATION_MILLISECONDS = 10_000L
internal const val DIKCIZ_ACCESSIBILITY_MINIMUM_GESTURE_DURATION_MILLISECONDS = 1L

/** Bound for package/class metadata extracted on the main thread. */
internal const val MAXIMUM_EVENT_METADATA_CHARACTERS = 512

/**
 * The native dock row's view ID. Dock buttons carry the app label as
 * their content description (the owner's TalkBack label), in usage
 * order, so the dock subtree is usage data in the accessibility tree
 * exactly as it is in the semantic snapshot.
 */
internal const val DIKCIZ_DOCK_VIEW_ID_NAME = "dikciz_dock"

/**
 * Suggestion strips (home + drawer zero-query, 0.55.0) are
 * usage-ordered exactly like the dock, so they share its
 * redaction: subtree labels, screenshot masking and the
 * long-press gesture gate all key off these view IDs/bounds.
 */
internal const val DIKCIZ_SUGGESTIONS_VIEW_ID_NAME = "dikciz_suggestions"
internal const val DIKCIZ_DRAWER_SUGGESTIONS_VIEW_ID_NAME =
    "dikciz_drawer_suggestions"
internal const val DIKCIZ_AGENT_CARDS_VIEW_ID_NAME = "dikciz_agent_cards"

internal fun dikcizIsDockResourceName(viewIdResourceName: String?): Boolean =
    viewIdResourceName != null &&
        (viewIdResourceName == DIKCIZ_DOCK_VIEW_ID_NAME ||
            viewIdResourceName.endsWith(":id/$DIKCIZ_DOCK_VIEW_ID_NAME") ||
            viewIdResourceName == DIKCIZ_SUGGESTIONS_VIEW_ID_NAME ||
            viewIdResourceName.endsWith(
                ":id/$DIKCIZ_SUGGESTIONS_VIEW_ID_NAME",
            ) ||
            viewIdResourceName ==
            DIKCIZ_DRAWER_SUGGESTIONS_VIEW_ID_NAME ||
            viewIdResourceName.endsWith(
                ":id/$DIKCIZ_DRAWER_SUGGESTIONS_VIEW_ID_NAME",
            ))

/**
 * Whether one accessibility node belongs to the redacted dock subtree:
 * the dock container itself or any descendant of it. Pure so the
 * traversal rule is unit-testable without Android nodes.
 */
internal fun dikcizAccessibilityNodeDockRedacted(
    viewIdResourceName: String?,
    parentDockRedacted: Boolean,
): Boolean = parentDockRedacted || dikcizIsDockResourceName(viewIdResourceName)

internal fun dikcizIsAgentCardsResourceName(viewIdResourceName: String?): Boolean =
    viewIdResourceName != null &&
        (viewIdResourceName == DIKCIZ_AGENT_CARDS_VIEW_ID_NAME ||
            viewIdResourceName.endsWith(":id/$DIKCIZ_AGENT_CARDS_VIEW_ID_NAME"))

/**
 * Agent-card subtree redaction, same propagation rule as the dock:
 * card titles/bodies/action labels are agent content. The
 * accessibility tree carries every actor's cards with no per-card
 * attribution, so it is owner-only unredacted
 * ([DikcizActorPipeline.mayReadAgentCardsOnScreen]); a non-owner
 * card holder reads its own cards via semantic/list instead.
 * Bounds/class stay.
 */
internal fun dikcizAccessibilityNodeAgentCardsRedacted(
    viewIdResourceName: String?,
    parentRedacted: Boolean,
): Boolean = parentRedacted || dikcizIsAgentCardsResourceName(viewIdResourceName)

/**
 * The dock rectangle clamped to a bitmap of [width]x[height], or null
 * when it does not intersect. Pure geometry for screenshot masking.
 */
internal fun dikcizDockMaskRect(
    dockLeft: Int,
    dockTop: Int,
    dockRight: Int,
    dockBottom: Int,
    width: Int,
    height: Int,
): IntArray? {
    val left = dockLeft.coerceIn(0, width)
    val top = dockTop.coerceIn(0, height)
    val right = dockRight.coerceIn(0, width)
    val bottom = dockBottom.coerceIn(0, height)
    if (right <= left || bottom <= top) return null
    return intArrayOf(left, top, right, bottom)
}

/**
 * The agent-card container bounds to publish from its
 * layout-change listener: the screen rectangle when the container
 * is visible with a positive size, else null (no cards on screen,
 * nothing to mask or gesture-gate). Pure so the publish decision
 * is unit-testable; the listener itself fires during layout,
 * before the frame it describes is drawn.
 */
internal fun dikcizAgentCardBoundsToPublish(
    visible: Boolean,
    width: Int,
    height: Int,
    locationX: Int,
    locationY: Int,
): IntArray? {
    if (!visible || width <= 0 || height <= 0) return null
    return intArrayOf(locationX, locationY, locationX + width, locationY + height)
}

/**
 * Press dwell at or above this many milliseconds is treated as able
 * to reach Android's long-press timeout (400 ms by default) with a
 * twofold margin. A shorter press lifts before the timeout can fire,
 * whatever the gesture kind calls itself.
 */
internal const val DIKCIZ_DOCK_LONG_PRESS_GATE_MILLISECONDS = 200L

/**
 * Whether a gesture must be denied as a dock long-press for an actor
 * without usage authority. The gate is on press physics, not gesture
 * kind: a tap, hold, swipe or two-finger stroke that starts in or
 * near the dock row and can dwell there at or above
 * [DIKCIZ_DOCK_LONG_PRESS_GATE_MILLISECONDS] (or half a shorter
 * device long-press timeout) can open the dialog naming the dock
 * app — a long tap is a hold, and a slow swipe can sit inside touch
 * slop past the timeout before it moves. Movement does not excuse a
 * long dwell, and a short press is allowed whatever its kind.
 * Bounds expand per stroke by the humanize landing radius (target
 * radius when a target size is named, otherwise the landing spread)
 * plus press drift, so a stroke aimed just outside the row whose
 * finger can land inside it is gated too. Only while a Frecency
 * window is foreground: the same rectangle in another app is that
 * app's content. Pure so the decision is unit-testable.
 */
internal fun dikcizDockLongPressGestureDenied(
    gesture: DikcizAccessibilityGesture,
    allowDockLongPress: Boolean,
    foregroundIsFrecency: Boolean,
    dockBounds: IntArray?,
    pixelsPerMillimetre: Float,
    longPressTimeoutMilliseconds: Long,
): Boolean {
    if (allowDockLongPress || !foregroundIsFrecency) return false
    val bounds = dockBounds ?: return false
    // Malformed bounds fail closed; the only producer is the dock
    // row's own published rectangle.
    if (bounds.size != DOCK_BOUNDS_FIELD_COUNT) return true
    val threshold = minOf(
        DIKCIZ_DOCK_LONG_PRESS_GATE_MILLISECONDS,
        (longPressTimeoutMilliseconds / 2).coerceAtLeast(1L),
    )
    return gesture.dockPressStrokes(pixelsPerMillimetre).any { stroke ->
        stroke.effectivePressMilliseconds >= threshold &&
            stroke.startX.toLong() >= bounds[0].toLong() - stroke.expansionXPixels &&
            stroke.startX.toLong() < bounds[2].toLong() + stroke.expansionXPixels &&
            stroke.startY.toLong() >= bounds[1].toLong() - stroke.expansionYPixels &&
            stroke.startY.toLong() < bounds[3].toLong() + stroke.expansionYPixels
    }
}

/**
 * Whether a gesture must be denied as an agent-card press. Card
 * actions require a real owner touch, so any automation gesture
 * whose press can land inside the card container (humanize
 * expansion included, any dwell — a short tap approves) is denied
 * while a Frecency window is foreground, for every actor. Pure so
 * the decision is unit-testable.
 */
internal fun dikcizAgentCardGestureDenied(
    gesture: DikcizAccessibilityGesture,
    foregroundIsFrecency: Boolean,
    cardBounds: IntArray?,
    pixelsPerMillimetre: Float,
): Boolean {
    if (!foregroundIsFrecency) return false
    val bounds = cardBounds ?: return false
    if (bounds.size != DOCK_BOUNDS_FIELD_COUNT) return true
    return gesture.dockPressStrokes(pixelsPerMillimetre).any { stroke ->
        stroke.startX.toLong() >= bounds[0].toLong() - stroke.expansionXPixels &&
            stroke.startX.toLong() < bounds[2].toLong() + stroke.expansionXPixels &&
            stroke.startY.toLong() >= bounds[1].toLong() - stroke.expansionYPixels &&
            stroke.startY.toLong() < bounds[3].toLong() + stroke.expansionYPixels
    }
}

/**
 * Whether a gesture must be denied as a hidden-app press: any
 * press that can land inside a published hidden-app bound (any
 * dwell — a short tap launches the hidden app and reveals it as
 * foreground) is denied while a Frecency window is foreground,
 * unless the actor holds hidden authority. Pure for tests.
 */
internal fun dikcizHiddenGestureDenied(
    gesture: DikcizAccessibilityGesture,
    allowHidden: Boolean,
    foregroundIsFrecency: Boolean,
    hiddenBounds: List<IntArray>,
    pixelsPerMillimetre: Float,
): Boolean {
    if (allowHidden || !foregroundIsFrecency) return false
    return hiddenBounds.any { bounds ->
        if (bounds.size != DOCK_BOUNDS_FIELD_COUNT) {
            true
        } else {
            gesture.dockPressStrokes(pixelsPerMillimetre).any { stroke ->
                stroke.startX.toLong() >= bounds[0].toLong() - stroke.expansionXPixels &&
                    stroke.startX.toLong() < bounds[2].toLong() + stroke.expansionXPixels &&
                    stroke.startY.toLong() >= bounds[1].toLong() - stroke.expansionYPixels &&
                    stroke.startY.toLong() < bounds[3].toLong() + stroke.expansionYPixels
            }
        }
    }
}

/**
 * Hidden descendant redaction: once a node names a hidden app,
 * its whole subtree redacts (icon content descriptions and label
 * children carry the identity separately). Pure propagation rule.
 */
internal fun dikcizAccessibilityNodeHiddenRedacted(
    ownTextReferencesHidden: Boolean,
    parentHiddenRedacted: Boolean,
): Boolean = parentHiddenRedacted || ownTextReferencesHidden

/**
 * Whether two screen rectangles ([left, top, right, bottom])
 * overlap with positive area. Malformed or empty rectangles never
 * intersect. Pure for tests.
 */
internal fun dikcizBoundsIntersect(first: IntArray, second: IntArray): Boolean {
    if (first.size != DOCK_BOUNDS_FIELD_COUNT ||
        second.size != DOCK_BOUNDS_FIELD_COUNT
    ) {
        return false
    }
    return first[0] < second[2] && second[0] < first[2] &&
        first[1] < second[3] && second[1] < first[3] &&
        first[2] > first[0] && first[3] > first[1] &&
        second[2] > second[0] && second[3] > second[1]
}

/**
 * The active-dialog rectangle to mask/gate whole for an actor:
 * the published bounds only when the dialog references a hidden
 * app and the actor lacks hidden authority. An app-actions or
 * destructive-confirm dialog for a hidden app carries generic
 * button labels ("Uninstall", "Confirm") and generic semantic
 * IDs, so per-node/per-view hidden matching misses its buttons;
 * the whole dialog is the unit of protection. Pure for tests.
 */
internal fun dikcizHiddenDialogBounds(
    dialogBounds: IntArray?,
    dialogReferencesHidden: Boolean,
    allowHidden: Boolean,
): IntArray? =
    if (dialogReferencesHidden && !allowHidden) dialogBounds else null

private const val DOCK_BOUNDS_FIELD_COUNT = 4

/**
 * C1: is this window Frecency itself? The running package plus
 * every name in [FrecencyPackages], exact match only, so the
 * other install (current or future) is recognised during the
 * trial week. Pure for unit tests.
 */
internal fun dikcizIsOwnPackage(
    packageName: String?,
    runningPackage: String?,
): Boolean =
    packageName != null &&
        (packageName == runningPackage ||
            FrecencyPackages.isOwn(packageName))

internal class DikcizAccessibilityAutomationService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        DikcizAccessibilityAutomation.connect(this)
        // Demand load (configuration, machines, custom apps) is
        // disk work; it runs on the demand worker, never here on
        // the main thread. The XML default is idle, so nothing
        // floods while it loads, and connect() already applied
        // any resolution known from before a reconnect.
        DikcizAccessibilityDemandCoordinator.syncAsync(applicationContext)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        // Main thread. Idle tier (the default) exits before
        // touching the event; armed tiers extract primitives only
        // (the event object is recycled on return) and hand off
        // to the dedicated event executor. Gate checks, coalescing
        // and JSON construction all happen off-main.
        if (DikcizAccessibilityAutomation.tier ==
            DikcizAccessibilityTier.Idle
        ) {
            DikcizAccessibilityAutomation.noteIdleEventDropped()
            return
        }
        DikcizAccessibilityAutomation.recordWindowEvent(
            applicationContext,
            eventType = event.eventType,
            packageName = event.packageName?.toString()
                ?.take(MAXIMUM_EVENT_METADATA_CHARACTERS).orEmpty(),
            className = event.className?.toString()
                ?.take(MAXIMUM_EVENT_METADATA_CHARACTERS).orEmpty(),
            windowId = event.windowId,
        )
    }

    override fun onInterrupt() {
        DikcizAccessibilityAutomation.interrupt(this)
    }

    override fun onDestroy() {
        DikcizAccessibilityAutomation.disconnect(this)
        super.onDestroy()
    }
}

internal class DikcizAccessibilityAutomationException(
    val code: String,
    message: String,
) : IllegalStateException(message)

internal object DikcizAccessibilityAutomation {
    /** One touch "person" per process, created on the first humanized gesture. */
    private var touchModel: DikcizTouchModel? = null
    private val snapshots = ConcurrentHashMap<String, AccessibilitySnapshotDescriptor>()

    /**
     * Current demand tier, read on the main thread in
     * `onAccessibilityEvent` for the idle early exit. Written by
     * [applyDemand] from the demand coordinator.
     */
    @Volatile
    var tier: DikcizAccessibilityTier = DikcizAccessibilityTier.Idle
        private set

    /**
     * Serializes [applyDemand], [connect] and [disconnect] (and
     * the identity check in [interrupt]). Demand applies arrive
     * on the coordinator worker while connect/disconnect arrive
     * on the main thread; without one lock an apply could read
     * the outgoing service, a reconnect could reset the applied
     * shape, and the stale apply could then stamp its shape as
     * applied on the new service (or a stale disconnect could
     * null the new service). [serviceGeneration] increments on
     * every connect/disconnect under the same lock.
     */
    private val demandLock = Any()

    @Volatile
    private var serviceGeneration: Long = 0L

    @Volatile
    private var resolution: DikcizAccessibilityDemandResolution =
        DikcizAccessibilityDemand.resolve(
            DikcizAccessibilityDemandInputs(gateEnabled = false),
        )

    // Last (eventTypes, flags, notificationTimeout) actually sent
    // to Android; setServiceInfo runs only on change.
    @Volatile
    private var appliedServiceInfo: Triple<Int, Int, Long>? = null

    /**
     * Dedicated single-thread executor for window events and
     * service lifecycle, so ordering between them is preserved
     * and neither blocks the main thread nor queues behind the
     * automation bus (which runs scripts). Scheduled trailing
     * content publishes share the same thread.
     */
    private val eventExecutor: ScheduledExecutorService =
        Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "dikciz-accessibility-events").apply {
                isDaemon = true
            }
        }

    // Coalescer and trailing futures are confined to eventExecutor.
    private val contentCoalescer =
        DikcizAccessibilityContentCoalescer<DikcizAutomationEvent>()
    private val trailingPublishes =
        mutableMapOf<String, ScheduledFuture<*>>()

    private val eventsReceived = AtomicLong(0)
    private val eventsCoalesced = AtomicLong(0)
    private val eventsPublished = AtomicLong(0)
    private val eventsDropped = AtomicLong(0)

    fun noteIdleEventDropped() {
        eventsReceived.incrementAndGet()
        eventsDropped.incrementAndGet()
    }

    fun eventCounters(): JSONObject = JSONObject()
        .put("serviceGeneration", serviceGeneration)
        .put("received", eventsReceived.get())
        .put("coalesced", eventsCoalesced.get())
        .put("published", eventsPublished.get())
        .put("dropped", eventsDropped.get())

    /**
     * Applies a demand resolution: records the tier for the main-
     * thread early exit and, when a service is connected and the
     * Android-facing shape changed, calls setServiceInfo. The
     * existing service info is mutated rather than replaced so
     * the XML-declared capabilities (retrieve window content,
     * gestures, screenshot) survive; only event types, flags and
     * notification timeout are demand-owned. Dropping below the
     * content tier cancels pending coalesced content: a queued
     * window event must not outlive the demand (or gate) that
     * armed it.
     */
    fun applyDemand(next: DikcizAccessibilityDemandResolution) {
        synchronized(demandLock) { applyDemandLocked(next) }
    }

    /** Caller holds [demandLock] (connect re-enters it). */
    private fun applyDemandLocked(
        next: DikcizAccessibilityDemandResolution,
    ) {
        val previousTier = tier
        resolution = next
        tier = next.tier
        if (previousTier == DikcizAccessibilityTier.Content &&
            next.tier != DikcizAccessibilityTier.Content
        ) {
            eventExecutor.execute { clearContentEvents() }
        }
        val activeService = service ?: return
        val shape = Triple(
            next.eventTypes,
            AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS,
            next.notificationTimeoutMilliseconds,
        )
        if (shape == appliedServiceInfo) return
        val info = activeService.serviceInfo ?: AccessibilityServiceInfo()
        info.eventTypes = next.eventTypes
        info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
        info.flags = AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        info.notificationTimeout = next.notificationTimeoutMilliseconds
        info.packageNames = null
        activeService.serviceInfo = info
        appliedServiceInfo = shape
    }

    @Volatile
    private var service: DikcizAccessibilityAutomationService? = null

    /**
     * Dock row bounds in screen coordinates, published by the home
     * activity whenever the row lays out or its entries change; null
     * when the row is hidden. Used only to mask dock pixels in
     * screenshots and to refuse dock long-press gestures (any kind
     * whose press can dwell long enough) for actors without usage
     * authority, and only while a Frecency window is foreground, so
     * stale bounds can never mask or block another app.
     */
    @Volatile
    private var dockBoundsInScreen: Rect? = null

    fun publishDockBounds(bounds: Rect?) {
        dockBoundsInScreen = bounds?.let { Rect(it) }
    }

    /**
     * Suggestion strip bounds (home strip; the drawer row is
     * inside the drawer and its labels redact by view ID, its
     * pixels mask with this same rectangle set when the home
     * strip is the visible one). Same contract as dock bounds:
     * screenshot masking + long-press gesture gate for actors
     * without usage authority, Frecency foreground only.
     */
    @Volatile
    private var suggestionBoundsInScreen: List<Rect> = emptyList()

    fun publishSuggestionBounds(bounds: List<Rect>) {
        suggestionBoundsInScreen = bounds.map { Rect(it) }
    }

    /**
     * Agent-card container bounds in screen coordinates, published
     * by the home activity from the container's layout-change
     * listener (during the layout pass, before that frame draws,
     * like the dock); null when no cards are visible. Render does
     * not null it up front while the previous frame's cards are
     * still on screen; the layout listener publishes the new
     * frame's bounds before it draws (and a GONE render clears
     * them, since a hidden container may never lay out again), so
     * there is no null/stale window where visible cards are
     * unmasked. Used
     * to mask card pixels in screenshots for every non-owner and
     * to refuse automation gestures that could press a card
     * action, only while a Frecency window is foreground.
     */
    @Volatile
    private var agentCardBoundsInScreen: Rect? = null

    fun publishAgentCardBounds(bounds: Rect?) {
        agentCardBoundsInScreen = bounds?.let { Rect(it) }
    }

    /**
     * Hidden-app protection (T3): labels/packages whose text must
     * redact in accessibility snapshots, and screen bounds whose
     * pixels must mask in display screenshots, for actors without
     * hidden authority. Published by the home activity on render;
     * only applied while a Frecency window is foreground, like the
     * dock. Empty when nothing is hidden.
     */
    @Volatile
    private var hiddenAppTexts: List<String> = emptyList()

    @Volatile
    private var hiddenAppBoundsInScreen: List<Rect> = emptyList()

    fun publishHiddenApps(texts: List<String>, bounds: List<Rect>) {
        hiddenAppTexts = texts
        hiddenAppBoundsInScreen = bounds.map { Rect(it) }
    }

    /**
     * Active-dialog protection (T3 re-review): the home activity
     * publishes the showing dialog's screen bounds plus whether it
     * references a hidden app (tagged at the app-actions /
     * destructive / hidden-apps show sites, or its rendered text
     * names a hidden package/label/custom title). Display
     * screenshots and streams mask the whole rectangle, gestures
     * and accessibility actions inside it are denied, and
     * accessibility snapshot nodes inside it redact — all for
     * actors without hidden authority, and only while a Frecency
     * window is foreground. Null bounds / false flag when no
     * dialog is showing.
     */
    @Volatile
    private var activeDialogBoundsInScreen: Rect? = null

    @Volatile
    private var activeDialogReferencesHidden: Boolean = false

    /**
     * Policy dialog (T5 review): confirmations and the emergency
     * toggle are real-owner-touch only, like agent cards. While it
     * shows, accessibility actions and coordinate gestures inside
     * its bounds are refused for every actor, and non-owners get
     * its nodes redacted / pixels masked.
     */
    @Volatile
    private var activeDialogIsPolicy: Boolean = false

    fun publishActiveDialog(
        bounds: Rect?,
        referencesHidden: Boolean,
        policyDialog: Boolean = false,
    ) {
        activeDialogBoundsInScreen = bounds?.let { Rect(it) }
        activeDialogReferencesHidden = referencesHidden && bounds != null
        activeDialogIsPolicy = policyDialog && bounds != null
    }

    private fun policyDialogBounds(): Rect? =
        if (activeDialogIsPolicy) activeDialogBoundsInScreen else null

    /** Whole-dialog rectangle to mask/gate for this actor, if any. */
    private fun hiddenDialogBounds(allowHidden: Boolean): Rect? =
        dikcizHiddenDialogBounds(
            activeDialogBoundsInScreen?.let { bounds ->
                intArrayOf(bounds.left, bounds.top, bounds.right, bounds.bottom)
            },
            activeDialogReferencesHidden,
            allowHidden,
        )?.let { bounds -> Rect(bounds[0], bounds[1], bounds[2], bounds[3]) }

    fun connect(service: DikcizAccessibilityAutomationService) {
        synchronized(demandLock) { connectLocked(service) }
    }

    private fun connectLocked(
        service: DikcizAccessibilityAutomationService,
    ) {
        serviceGeneration += 1
        this.service = service
        snapshots.clear()
        // A fresh service instance starts from the XML idle shape;
        // forget what a previous instance was told and re-apply the
        // current resolution (setServiceInfo only if it differs
        // from idle, which applyDemand's shape check decides once
        // the applied record is reset).
        // Null, not the idle triple: the XML omits eventTypes, and
        // Android's default for an omitted attribute is not
        // guaranteed to be zero, so the first applyDemand after
        // connect must always call setServiceInfo once.
        appliedServiceInfo = null
        applyDemand(resolution)
        val context = service.applicationContext
        eventExecutor.execute {
            clearContentEvents()
            recordLifecycleEvent(context, ACCESSIBILITY_STATE_CONNECTED)
        }
    }

    fun disconnect(service: DikcizAccessibilityAutomationService) {
        synchronized(demandLock) {
            // Identity check and clear are one atomic step: a
            // stale disconnect racing a reconnect must not null
            // the new service.
            if (this.service !== service) {
                return
            }
            serviceGeneration += 1
            this.service = null
            disconnectLocked(service)
        }
    }

    private fun disconnectLocked(
        service: DikcizAccessibilityAutomationService,
    ) {
        appliedServiceInfo = null
        val context = service.applicationContext
        // Same executor as window events: events already queued
        // publish before the disconnected lifecycle event, and no
        // coalesced content outlives the disconnect.
        eventExecutor.execute {
            clearContentEvents()
            recordLifecycleEvent(context, ACCESSIBILITY_STATE_DISCONNECTED)
        }
    }

    fun interrupt(service: DikcizAccessibilityAutomationService) {
        synchronized(demandLock) {
            if (this.service !== service) {
                return
            }
            interruptLocked(service)
        }
    }

    private fun interruptLocked(
        service: DikcizAccessibilityAutomationService,
    ) {
        val context = service.applicationContext
        eventExecutor.execute {
            recordLifecycleEvent(context, ACCESSIBILITY_STATE_INTERRUPTED)
        }
    }

    fun isEnabled(context: Context): Boolean {
        val component = ComponentName(context, DikcizAccessibilityAutomationService::class.java)
            .flattenToString()
        return Settings.Secure.getString(
            context.contentResolver,
            SECURE_SETTING_ENABLED_ACCESSIBILITY_SERVICES,
        ).orEmpty().split(ACCESSIBILITY_SERVICE_SEPARATOR).any(component::equals)
    }

    /**
     * Window list for verify predicates: package, type, title,
     * root class, bounds, focused/active per window. Null when
     * the service is unavailable. Requires the same second gate
     * as snapshot reads.
     */
    fun windowsSummary(actor: DikcizActor? = DikcizActorContext.current()):
        org.json.JSONArray? {
        DikcizPrivileged.requireAccessibility(actor)
        val activeService = service ?: return null
        val windows = runCatching { activeService.windows }.getOrNull()
            ?: return null
        val out = org.json.JSONArray()
        for (window in windows.take(24)) {
            val bounds = Rect()
            window.getBoundsInScreen(bounds)
            val rootNode = runCatching { window.root }.getOrNull()
            val type = when (window.type) {
                AccessibilityWindowInfo.TYPE_APPLICATION -> "application"
                AccessibilityWindowInfo.TYPE_INPUT_METHOD -> "inputMethod"
                AccessibilityWindowInfo.TYPE_SYSTEM -> "system"
                AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY ->
                    "accessibilityOverlay"
                AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER ->
                    "splitScreenDivider"
                else -> "unknown"
            }
            out.put(org.json.JSONObject()
                .put("packageName",
                    rootNode?.packageName?.toString().orEmpty())
                .put("type", type)
                .put("title", window.title?.toString().orEmpty())
                .put("rootClassName",
                    rootNode?.className?.toString().orEmpty())
                .put("bounds", org.json.JSONObject()
                    .put("left", bounds.left).put("top", bounds.top)
                    .put("right", bounds.right)
                    .put("bottom", bounds.bottom))
                .put("focused", window.isFocused)
                .put("active", window.isActive))
            rootNode?.recycle()
        }
        return out
    }

    /**
     * The app in front, for automation. Turning the service on for
     * a Home gesture must tell automation nothing (P-12), so this
     * answers only behind the second gate.
     */
    fun foregroundPackage(): String? =
        if (DikcizPrivileged.gateEnabled(DikcizPrivileged.FEATURE_ACCESSIBILITY)) {
            protectedForegroundPackage()
        } else {
            null
        }

    @Volatile
    internal var protectedForegroundPackageForTest: (() -> String?)? = null

    /**
     * The app in front, for refusals that protect the owner (policy
     * conditions, Frecency's own screens). The value never leaves
     * the device.
     */
    fun protectedForegroundPackage(): String? {
        protectedForegroundPackageForTest?.let { return it() }
        val service = service ?: return null
        val root = runCatching { service.rootInActiveWindow }.getOrNull()
        if (root != null) {
            try {
                // 0.63 acceptance: refresh()/isVisibleToUser returned
                // false right after global actions, yielding null
                // foreground in step acks. Package name alone is the
                // signal; visibility is checked by verify predicates.
                root.packageName?.toString()?.ifEmpty { null }
                    ?.let { return it }
            } finally {
                root.recycle()
            }
        }
        // Fallback: active/focused window root package.
        val windows = runCatching { service.windows }.getOrNull()
            ?: return null
        for (window in windows) {
            if (!window.isActive && !window.isFocused) continue
            val windowRoot = runCatching { window.root }.getOrNull()
                ?: continue
            try {
                windowRoot.packageName?.toString()?.ifEmpty { null }
                    ?.let { return it }
            } finally {
                windowRoot.recycle()
            }
        }
        return null
    }

    /**
     * Bounded accessibility-tree snapshot. The dock subtree's labels
     * and text redact unless [redactDock] is false, which callers pass
     * only for an actor with usage authority
     * ([DikcizActorPipeline.mayReadUsage]); the default derives it from
     * the propagated actor context and fails closed with no actor.
     * Bounds, class and actions stay, so a ui.control holder can still
     * act on a slot blindly, matching the semantic snapshot.
     */
    @Synchronized
    fun snapshot(
        redactDock: Boolean = !DikcizActorPipeline.mayReadUsage(DikcizActorContext.current()),
        redactAgentCards: Boolean =
            !DikcizActorPipeline.mayReadAgentCardsOnScreen(
                DikcizActorContext.current(),
            ),
        redactHidden: Boolean =
            !DikcizActorPipeline.maySeeHidden(DikcizActorContext.current()),
        actor: DikcizActor? = DikcizActorContext.current(),
    ): JSONObject {
        // T7 second gate (design §8.2): Android enable alone never
        // arms remote/script accessibility reads; the phone-only
        // gate and dormant-holder suspension apply at the choke
        // point so every path (command, script, verified-action
        // postcondition) is covered. Direct owner-UI use is local.
        DikcizPrivileged.requireAccessibility(actor)
        val activeService = requireService()
        val root = activeService.rootInActiveWindow
            ?: throw DikcizAccessibilityAutomationException(
                ERROR_WINDOW_UNAVAILABLE,
                MESSAGE_WINDOW_UNAVAILABLE,
            )
        pruneExpiredSnapshots()
        if (snapshots.size >= MAXIMUM_SNAPSHOT_COUNT) {
            throw DikcizAccessibilityAutomationException(
                ERROR_SNAPSHOT_LIMIT,
                MESSAGE_SNAPSHOT_LIMIT,
            )
        }
        return captureSnapshot(root, redactDock, redactAgentCards, redactHidden)
    }

    /**
     * B2: window title read before the capture walk (not a
     * second reading after it), bounded to 80 chars and dropped
     * when it references a hidden app the caller may not see.
     */
    private fun boundedWindowTitle(
        activeService: DikcizAccessibilityAutomationService,
        root: AccessibilityNodeInfo,
        redactHidden: Boolean,
    ): String? {
        val title = runCatching {
            activeService.windows
                .firstOrNull { it.id == root.windowId }
                ?.title?.toString()
        }.getOrNull()?.ifEmpty { null } ?: return null
        if (redactHidden &&
            isDikcizPackage(root.packageName?.toString()) &&
            hiddenAppTexts.isNotEmpty() &&
            dikcizTextReferencesHidden(listOf(title), hiddenAppTexts)
        ) {
            return null
        }
        return DikcizCompactSnapshot.boundedWindow(title)
    }

    /**
     * PA3 compact accessibility snapshot: the same capture walk,
     * cap and redaction as [snapshot] for the same caller (CS-1),
     * rendered capped with no field content. The full JSON is
     * built and discarded; only the collected nodes render.
     */
    @Synchronized
    fun compactSnapshot(
        redactDock: Boolean = !DikcizActorPipeline.mayReadUsage(DikcizActorContext.current()),
        redactAgentCards: Boolean =
            !DikcizActorPipeline.mayReadAgentCardsOnScreen(
                DikcizActorContext.current(),
            ),
        redactHidden: Boolean =
            !DikcizActorPipeline.maySeeHidden(DikcizActorContext.current()),
        actor: DikcizActor? = DikcizActorContext.current(),
        sinceFingerprint: String? = null,
    ): JSONObject {
        DikcizPrivileged.requireAccessibility(actor)
        val activeService = requireService()
        val root = activeService.rootInActiveWindow
            ?: throw DikcizAccessibilityAutomationException(
                ERROR_WINDOW_UNAVAILABLE,
                MESSAGE_WINDOW_UNAVAILABLE,
            )
        pruneExpiredSnapshots()
        if (snapshots.size >= MAXIMUM_SNAPSHOT_COUNT) {
            throw DikcizAccessibilityAutomationException(
                ERROR_SNAPSHOT_LIMIT,
                MESSAGE_SNAPSHOT_LIMIT,
            )
        }
        val windowTitle = boundedWindowTitle(
            activeService, root, redactHidden,
        )
        val collected = mutableListOf<SnapshotNode>()
        val full = captureSnapshot(
            root, redactDock, redactAgentCards, redactHidden, collected,
        )
        return DikcizCompactSnapshot.render(
            app = root.packageName?.toString()?.ifEmpty { null },
            window = windowTitle,
            nodes = collected,
            sourceComplete = !full.optBoolean(KEY_TRUNCATED),
            sinceFingerprint = sinceFingerprint,
        )
    }

    /**
     * PA4 complete active-window tree for find-act: DFS tree
     * order, same redaction propagation as [snapshot], at most
     * [MAXIMUM_FIND_NODE_COUNT] nodes. Incomplete is unreadable,
     * never a partial match source. Handles are node paths.
     */
    @Synchronized
    fun findTree(
        actor: DikcizActor? = DikcizActorContext.current(),
    ): FindTreeRead {
        DikcizPrivileged.requireAccessibility(actor)
        val activeService = service
            ?: return FindTreeRead.Unreadable("no_window")
        val root = runCatching { activeService.rootInActiveWindow }
            .getOrNull() ?: return FindTreeRead.Unreadable("no_window")
        val redactDock = !DikcizActorPipeline.mayReadUsage(actor)
        val redactAgentCards =
            !DikcizActorPipeline.mayReadAgentCardsOnScreen(actor)
        val redactHidden = !DikcizActorPipeline.maySeeHidden(actor)
        val hiddenTexts = if (redactHidden &&
            isDikcizPackage(root.packageName?.toString())
        ) {
            hiddenAppTexts
        } else {
            emptyList()
        }
        val hiddenDialog = if (redactHidden &&
            isDikcizPackage(root.packageName?.toString())
        ) {
            hiddenDialogBounds(allowHidden = false)
        } else {
            null
        }
        val policyDialog = if (redactAgentCards &&
            isDikcizPackage(root.packageName?.toString())
        ) {
            policyDialogBounds()
        } else {
            null
        }
        val windowTitle = boundedWindowTitle(
            activeService, root, redactHidden,
        )
        val nodes = mutableListOf<SnapshotNode>()
        val handles = mutableMapOf<Int, String>()
        val stack = ArrayDeque<AccessibilityPendingNode>()
        stack.addLast(
            AccessibilityPendingNode(root, ROOT_NODE_ID, ROOT_DEPTH),
        )
        while (stack.isNotEmpty()) {
            if (nodes.size >= MAXIMUM_FIND_NODE_COUNT) {
                return FindTreeRead.Unreadable("too_many_nodes")
            }
            val pending = stack.removeLast()
            if (pending.depth > MAXIMUM_FIND_NODE_DEPTH) {
                return FindTreeRead.Unreadable("too_many_nodes")
            }
            val dockRedacted = redactDock &&
                dikcizAccessibilityNodeDockRedacted(
                    pending.node.viewIdResourceName,
                    pending.dockRedacted,
                )
            val agentCardsRedacted = redactAgentCards &&
                dikcizAccessibilityNodeAgentCardsRedacted(
                    pending.node.viewIdResourceName,
                    pending.agentCardsRedacted,
                )
            val nodeInPolicyDialog = policyDialog != null &&
                pending.node.intersectsBounds(policyDialog)
            val nodeInHiddenDialog = hiddenDialog != null &&
                pending.node.intersectsBounds(hiddenDialog)
            val hiddenRedacted = dikcizAccessibilityNodeHiddenRedacted(
                ownTextReferencesHidden = nodeInPolicyDialog ||
                    nodeInHiddenDialog ||
                    (hiddenTexts.isNotEmpty() &&
                        dikcizTextReferencesHidden(
                            listOfNotNull(
                                pending.node.text?.toString(),
                                pending.node.contentDescription?.toString(),
                            ),
                            hiddenTexts,
                        )),
                parentHiddenRedacted = pending.hiddenRedacted,
            )
            val index = nodes.size
            nodes += pending.node.toSnapshotNode(
                index = index,
                parent = pending.parentIndex,
                redacted = dockRedacted || agentCardsRedacted ||
                    hiddenRedacted,
            )
            handles[index] = pending.id
            val children = (0 until pending.node.childCount)
                .mapNotNull { childIndex ->
                    pending.node.getChild(childIndex)?.let { child ->
                        AccessibilityPendingNode(
                            child,
                            "${pending.id}$NODE_ID_SEPARATOR$childIndex",
                            pending.depth + NEXT_DEPTH,
                            dockRedacted,
                            agentCardsRedacted,
                            hiddenRedacted,
                            parentIndex = index,
                        )
                    }
                }
            children.asReversed().forEach(stack::addLast)
        }
        return FindTreeRead.Complete(
            app = root.packageName?.toString()?.ifEmpty { null },
            window = windowTitle,
            nodes = nodes,
            handles = handles,
        )
    }

    /**
     * PA4 step 12: resolve the handle in the current window,
     * refresh it, and compare the rebuilt element values with
     * the matched element. Any doubt is false (changed).
     */
    @Synchronized
    fun refreshFindNode(
        handle: String,
        expected: CompactElement,
        app: String?,
        actor: DikcizActor? = DikcizActorContext.current(),
    ): Boolean {
        DikcizPrivileged.requireAccessibility(actor)
        val activeService = service ?: return false
        val root = runCatching { activeService.rootInActiveWindow }
            .getOrNull() ?: return false
        if (root.packageName?.toString() != app) return false
        val node = resolveFindNode(root, handle) ?: return false
        if (!runCatching { node.refresh() }.getOrDefault(false)) {
            return false
        }
        return rebuiltFindElementMatches(node, expected, app)
    }

    /**
     * Rebuilt-element identity shared by refresh (step 12) and
     * act (step 13, A1): password/agent-card nodes never match,
     * a node from another package never matches, and every
     * element value must equal the matched element. Label may
     * come from descendants, which a single-node rebuild cannot
     * see; compare everything else exactly and the label only
     * when the node carries its own.
     */
    private fun rebuiltFindElementMatches(
        node: AccessibilityNodeInfo,
        expected: CompactElement,
        app: String?,
    ): Boolean {
        if (node.isPassword || node.isInAgentCardsSubtree()) {
            return false
        }
        val nodePackage = node.packageName?.toString()
        if (nodePackage != null && nodePackage != app) return false
        val rebuilt = DikcizCompactSnapshot.elements(
            listOf(
                node.toSnapshotNode(
                    index = expected.nodeIndex,
                    parent = null,
                    redacted = false,
                ),
            ),
            app,
        ).singleOrNull() ?: return false
        // Presence only, over the same bounded text the rebuilt
        // element was derived from: whitespace/NBSP-only text
        // normalizes to no label. The text itself (field content
        // included) is never retained or compared here; for a
        // non-field the rebuilt label already carries it, and
        // sameRebuiltValues compares that against the match.
        val nodeHasOwnText = node.text
            ?.take(MAXIMUM_METADATA_CHARACTERS)
            ?.any { !it.isWhitespace() && it != '\u00A0' } == true
        return DikcizFindAct.sameRebuiltValues(
            expected,
            rebuilt,
            nodeHasOwnText,
        )
    }

    /**
     * PA4 step 13: act on the resolved element itself. A1: in
     * this same synchronized call, immediately before
     * performAction, revalidate that the foreground is still
     * the requested (non-refused, non-launcher) package and
     * that the node at the handle still rebuilds to the matched
     * element -- the EXECUTE pipeline/token work between
     * refresh and act must not let a foreground switch land the
     * action on whatever now sits at the path. Same owner-touch
     * gates as [performAction] where they can apply.
     */
    @Synchronized
    fun actFindNode(
        handle: String,
        expectedPackage: String,
        expected: CompactElement,
        actionType: FindActionType,
        text: String?,
        actor: DikcizActor? = DikcizActorContext.current(),
    ): Boolean {
        DikcizPrivileged.requireAccessibility(actor)
        val activeService = service ?: return false
        val root = runCatching { activeService.rootInActiveWindow }
            .getOrNull() ?: return false
        val rootPackage = root.packageName?.toString()
        if (rootPackage != expectedPackage ||
            expectedPackage in DikcizFindActRequest.REFUSED_PACKAGES ||
            isDikcizPackage(rootPackage)
        ) {
            return false
        }
        val node = resolveFindNode(root, handle) ?: return false
        if (!rebuiltFindElementMatches(node, expected, expectedPackage)) {
            return false
        }
        if (isDikcizPackage(rootPackage) &&
            node.intersectsBounds(policyDialogBounds())
        ) {
            return false
        }
        if (!DikcizActorPipeline.maySeeHidden(actor) &&
            isDikcizPackage(rootPackage) &&
            node.referencesHiddenApp()
        ) {
            return false
        }
        if (actionType == FindActionType.LONG_PRESS &&
            !DikcizActorPipeline.mayReadUsage(actor) &&
            (node.isInDockSubtree() ||
                suggestionBoundsInScreen.any {
                    node.intersectsBounds(it)
                })
        ) {
            return false
        }
        val action = DikcizAccessibilityNodeAction
            .fromPersistedValue(actionType.accessibilityAction)
            ?: return false
        val arguments = text?.let { value ->
            Bundle().apply {
                putCharSequence(
                    AccessibilityNodeInfo
                        .ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                    value,
                )
            }
        }
        // IF-22: find-and-act is an automation tap, so it
        // arms the same origin suppression as the existing
        // accessibility tap before dispatch; a launcher
        // start/pick inside the window is not learned as
        // the owner's and ends the graph session.
        when (actionType) {
            FindActionType.TAP, FindActionType.LONG_PRESS ->
                DikcizAutomationUiSuppression.armClick(
                    SystemClock.elapsedRealtime(),
                )
            FindActionType.SET_TEXT ->
                DikcizAutomationUiSuppression.armTypedQuery()
            FindActionType.SCROLL_FORWARD,
            FindActionType.SCROLL_BACKWARD -> Unit
        }
        return node.performAction(action.androidActionID, arguments)
    }

    /**
     * Display screenshot. With [maskDock] the dock row's pixels are
     * painted out when a Frecency window is foreground, so a
     * screenshot holder without usage authority cannot read the
     * ordered dock icons; other apps' frames are never masked. The
     * default derives masking from the propagated actor context and
     * fails closed with no actor.
     */
    fun screenshot(
        maskDock: Boolean = !DikcizActorPipeline.mayReadUsage(DikcizActorContext.current()),
        maskAgentCards: Boolean =
            !DikcizActorPipeline.mayReadAgentCardsOnScreen(
                DikcizActorContext.current(),
            ),
        maskHidden: Boolean =
            !DikcizActorPipeline.maySeeHidden(DikcizActorContext.current()),
        actor: DikcizActor? = DikcizActorContext.current(),
    ): Bitmap {
        DikcizPrivileged.requireAccessibility(actor)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            throw DikcizAccessibilityAutomationException(
                "unsupported_android_version",
                "display screenshots require Android 11 or newer",
            )
        }
        val activeService = requireService()
        val completion = CountDownLatch(1)
        val result = AtomicReference<Bitmap?>()
        val failure = AtomicReference<Int?>()
        val guard = Any()
        var expired = false
        activeService.takeScreenshot(
            Display.DEFAULT_DISPLAY,
            activeService.mainExecutor,
            object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                    val bitmap = try {
                        screenshot.hardwareBuffer.use { buffer ->
                            val hardware = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                            try {
                                hardware?.copy(Bitmap.Config.ARGB_8888, false)
                            } finally {
                                hardware?.recycle()
                            }
                        }
                    } catch (_: RuntimeException) {
                        failure.set(AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR)
                        null
                    }
                    synchronized(guard) {
                        if (expired) bitmap?.recycle() else result.set(bitmap)
                        completion.countDown()
                    }
                }

                override fun onFailure(errorCode: Int) {
                    failure.set(errorCode)
                    completion.countDown()
                }
            },
        )
        val completed = try {
            completion.await(GESTURE_RESULT_TIMEOUT_MILLISECONDS, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        val bitmap = synchronized(guard) {
            if (!completed) {
                expired = true
                result.getAndSet(null)?.recycle()
                throw DikcizAccessibilityAutomationException("timeout", "display screenshot did not complete in time")
            }
            result.get() ?: throw DikcizAccessibilityAutomationException(
                "display_screenshot_failed",
                "Android rejected display screenshot with status ${failure.get()}",
            )
        }
        val maskRects = listOfNotNull(
            if (maskDock) dockBoundsInScreen else null,
        ) + if (maskDock) {
            suggestionBoundsInScreen
        } else {
            emptyList()
        } + listOfNotNull(
            if (maskAgentCards) agentCardBoundsInScreen else null,
            // Policy dialog pixels mask for non-owners like cards.
            if (maskAgentCards) policyDialogBounds() else null,
            // Whole hidden-referencing dialog (app actions /
            // destructive confirm): its title/message name the
            // hidden app but no registered view carries those
            // bounds, so per-view masking leaked them. Streams
            // share this path.
            hiddenDialogBounds(allowHidden = !maskHidden),
        ) + if (maskHidden) hiddenAppBoundsInScreen else emptyList()
        return if (maskRects.isEmpty()) {
            bitmap
        } else {
            maskProtectedPixels(activeService, bitmap, maskRects)
        }
    }

    private fun isDikcizPackage(packageName: String?): Boolean =
        dikcizIsOwnPackage(packageName, service?.packageName)

    /**
     * Paints the dock row out of a display frame, but only when the
     * active window is Frecency's own: the same rectangle in another
     * app is that app's content and stays untouched.
     */
    private fun maskProtectedPixels(
        activeService: DikcizAccessibilityAutomationService,
        bitmap: Bitmap,
        maskRects: List<Rect>,
    ): Bitmap {
        val root = activeService.rootInActiveWindow ?: return bitmap
        val foregroundIsDikciz = try {
            isDikcizPackage(root.packageName?.toString())
        } finally {
            root.recycle()
        }
        if (!foregroundIsDikciz) return bitmap
        val rects = maskRects.mapNotNull { bounds ->
            dikcizDockMaskRect(
                bounds.left, bounds.top, bounds.right, bounds.bottom,
                bitmap.width, bitmap.height,
            )
        }
        if (rects.isEmpty()) return bitmap
        val mutable = bitmap.copy(Bitmap.Config.ARGB_8888, true) ?: return bitmap
        bitmap.recycle()
        val canvas = Canvas(mutable)
        val paint = Paint().apply { color = Color.BLACK }
        for (rect in rects) {
            canvas.drawRect(
                rect[0].toFloat(), rect[1].toFloat(),
                rect[2].toFloat(), rect[3].toFloat(), paint,
            )
        }
        return mutable
    }

    fun performAction(
        snapshotID: String,
        nodeID: String,
        actionName: String,
        text: String?,
        actor: DikcizActor? = DikcizActorContext.current(),
        allowDikcizControl: Boolean = true,
        // Long-clicking a dock slot opens a dialog naming the app and
        // package, so it needs the same usage authority as reading the
        // dock label. Click (launch) stays allowed: its foreground
        // result is the accepted consequence of tap authority.
        allowDockLongClick: Boolean =
            DikcizActorPipeline.mayReadUsage(DikcizActorContext.current()),
        // Acting on a hidden-app node (click launches it, long-click
        // names it) needs hidden authority, like semantic tap.
        allowHidden: Boolean =
            DikcizActorPipeline.maySeeHidden(actor),
    ): JSONObject {
        DikcizPrivileged.requireAccessibility(actor)
        val activeService = requireService()
        val descriptor = snapshots[snapshotID]
            ?: throw DikcizAccessibilityAutomationException(
                ERROR_SNAPSHOT_UNAVAILABLE,
                MESSAGE_SNAPSHOT_UNAVAILABLE,
            )
        if (descriptor.expiresAtElapsedMilliseconds < SystemClock.elapsedRealtime()) {
            snapshots.remove(snapshotID)
            throw DikcizAccessibilityAutomationException(ERROR_SNAPSHOT_EXPIRED, MESSAGE_SNAPSHOT_EXPIRED)
        }
        val action = DikcizAccessibilityNodeAction.fromPersistedValue(actionName)
            ?: throw DikcizAccessibilityAutomationException(ERROR_ACTION_UNSUPPORTED, MESSAGE_ACTION_UNSUPPORTED)
        if (action.requiresText != (text != null)) {
            throw DikcizAccessibilityAutomationException(ERROR_ACTION_TEXT_INVALID, MESSAGE_ACTION_TEXT_INVALID)
        }
        if (text != null && text.length > MAXIMUM_SET_TEXT_CHARACTERS) {
            throw DikcizAccessibilityAutomationException(ERROR_ACTION_TEXT_INVALID, MESSAGE_ACTION_TEXT_INVALID)
        }
        val root = activeService.rootInActiveWindow
            ?: throw DikcizAccessibilityAutomationException(
                ERROR_WINDOW_UNAVAILABLE,
                MESSAGE_WINDOW_UNAVAILABLE,
            )
        if (!allowDikcizControl && isDikcizPackage(root.packageName?.toString())) {
            throw DikcizAutomationRequestException(DikcizRemotePolicy.ERROR_DENIED, "Scoped UI control cannot change Frecency")
        }
        if (!matchesDescriptor(descriptor, root)) {
            throw DikcizAccessibilityAutomationException(ERROR_SNAPSHOT_STALE, MESSAGE_SNAPSHOT_STALE)
        }
        val node = resolveNode(root, nodeID)
            ?: throw DikcizAccessibilityAutomationException(ERROR_NODE_UNAVAILABLE, MESSAGE_NODE_UNAVAILABLE)
        if (node.isInAgentCardsSubtree()) {
            // Card actions require a real owner touch; no automation
            // actor, owner token included, may act on a card node.
            throw DikcizAccessibilityAutomationException(
                DikcizActorPipeline.ERROR_DENIED,
                "Agent card actions require a real owner touch",
            )
        }
        if (isDikcizPackage(root.packageName?.toString()) &&
            node.intersectsBounds(policyDialogBounds())
        ) {
            // Policy confirmations/emergency toggle require a real
            // owner touch; refused for every actor.
            throw DikcizAccessibilityAutomationException(
                DikcizActorPipeline.ERROR_DENIED,
                "Policy dialog actions require a real owner touch",
            )
        }
        if (!allowHidden && isDikcizPackage(root.packageName?.toString()) &&
            node.referencesHiddenApp()
        ) {
            throw DikcizAccessibilityAutomationException(
                DikcizActorPipeline.ERROR_DENIED,
                "Hidden app requires frecency/hidden authority",
            )
        }
        if (action == DikcizAccessibilityNodeAction.LongClick && !allowDockLongClick &&
            node.isInDockSubtree()
        ) {
            throw DikcizAccessibilityAutomationException(
                DikcizActorPipeline.ERROR_DENIED,
                "Dock long-press requires usage authority",
            )
        }
        // Suggestion strips name predicted apps on long-press,
        // same gate as the dock.
        if (action == DikcizAccessibilityNodeAction.LongClick &&
            !allowDockLongClick &&
            suggestionBoundsInScreen.any { node.intersectsBounds(it) }
        ) {
            throw DikcizAccessibilityAutomationException(
                DikcizActorPipeline.ERROR_DENIED,
                "Suggestion long-press requires usage authority",
            )
        }
        if (descriptor.nodeFingerprints[nodeID] != node.fingerprint()) {
            throw DikcizAccessibilityAutomationException(ERROR_SNAPSHOT_STALE, MESSAGE_SNAPSHOT_STALE)
        }
        val arguments = text?.let { value ->
            Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
            }
        }
        // A-2: acting on the launcher's own UI arms the
        // origin suppression before dispatch, because the
        // resulting performClick arrives with no actor
        // context and would otherwise learn as owner.
        if (isDikcizPackage(root.packageName?.toString())) {
            when (action) {
                DikcizAccessibilityNodeAction.Click,
                DikcizAccessibilityNodeAction.LongClick ->
                    DikcizAutomationUiSuppression.armClick(
                        SystemClock.elapsedRealtime(),
                    )
                DikcizAccessibilityNodeAction.SetText,
                DikcizAccessibilityNodeAction.Paste ->
                    DikcizAutomationUiSuppression.armTypedQuery()
                else -> Unit
            }
        }
        val accepted = (!action.usesClipboard || node.allowsClipboardAction(action)) &&
            node.performAction(action.androidActionID, arguments)
        return JSONObject()
            .put(KEY_ACTION, action.persistedValue)
            .put(KEY_NODE_ID, nodeID)
            .put(KEY_OUTCOME, if (accepted) OUTCOME_EXECUTED else OUTCOME_ANDROID_REJECTED)
            .put(KEY_SNAPSHOT_ID, snapshotID)
    }

    fun performGesture(
        gesture: DikcizAccessibilityGesture,
        actor: DikcizActor? = DikcizActorContext.current(),
        // Any gesture whose press can dwell on the dock row long
        // enough to long-press it opens the dialog naming the app,
        // whatever kind it calls itself, so it needs usage authority
        // like the other dock-identity paths. Short presses (a tap
        // that lifts well before the timeout) stay allowed.
        allowDockLongPress: Boolean =
            DikcizActorPipeline.mayReadUsage(DikcizActorContext.current()),
        allowHidden: Boolean =
            DikcizActorPipeline.maySeeHidden(actor),
    ): JSONObject {
        DikcizPrivileged.requireAccessibility(actor)
        val activeService = requireService()
        val descriptor = requireSnapshotDescriptor(gesture.snapshotID)
        val root = activeService.rootInActiveWindow
            ?: throw DikcizAccessibilityAutomationException(
                ERROR_WINDOW_UNAVAILABLE,
                MESSAGE_WINDOW_UNAVAILABLE,
            )
        if (!matchesDescriptor(descriptor, root)) {
            throw DikcizAccessibilityAutomationException(ERROR_SNAPSHOT_STALE, MESSAGE_SNAPSHOT_STALE)
        }
        val metrics = activeService.resources.displayMetrics
        if (dikcizAgentCardGestureDenied(
                gesture = gesture,
                foregroundIsFrecency = isDikcizPackage(root.packageName?.toString()),
                cardBounds = agentCardBoundsInScreen?.let { bounds ->
                    intArrayOf(bounds.left, bounds.top, bounds.right, bounds.bottom)
                },
                pixelsPerMillimetre = dockGatePixelsPerMillimetre(
                    metrics.xdpi,
                    metrics.densityDpi,
                ),
            )
        ) {
            throw DikcizAccessibilityAutomationException(
                DikcizActorPipeline.ERROR_DENIED,
                "Agent card actions require a real owner touch",
            )
        }
        if (dikcizAgentCardGestureDenied(
                gesture = gesture,
                foregroundIsFrecency = isDikcizPackage(root.packageName?.toString()),
                cardBounds = policyDialogBounds()?.let { bounds ->
                    intArrayOf(bounds.left, bounds.top, bounds.right, bounds.bottom)
                },
                pixelsPerMillimetre = dockGatePixelsPerMillimetre(
                    metrics.xdpi,
                    metrics.densityDpi,
                ),
            )
        ) {
            throw DikcizAccessibilityAutomationException(
                DikcizActorPipeline.ERROR_DENIED,
                "Policy dialog actions require a real owner touch",
            )
        }
        if (dikcizHiddenGestureDenied(
                gesture = gesture,
                allowHidden = allowHidden,
                foregroundIsFrecency = isDikcizPackage(root.packageName?.toString()),
                // Whole hidden-referencing dialog included: a
                // press on its generic Confirm/Uninstall button
                // acts on the hidden app.
                hiddenBounds = hiddenAppBoundsInScreen.map { bounds ->
                    intArrayOf(bounds.left, bounds.top, bounds.right, bounds.bottom)
                } + listOfNotNull(
                    hiddenDialogBounds(allowHidden)?.let { bounds ->
                        intArrayOf(
                            bounds.left, bounds.top, bounds.right, bounds.bottom,
                        )
                    },
                ),
                pixelsPerMillimetre = dockGatePixelsPerMillimetre(
                    metrics.xdpi,
                    metrics.densityDpi,
                ),
            )
        ) {
            throw DikcizAccessibilityAutomationException(
                DikcizActorPipeline.ERROR_DENIED,
                "Hidden app requires frecency/hidden authority",
            )
        }
        if (dikcizDockLongPressGestureDenied(
                gesture = gesture,
                allowDockLongPress = allowDockLongPress,
                foregroundIsFrecency = isDikcizPackage(root.packageName?.toString()),
                dockBounds = dockBoundsInScreen?.let { bounds ->
                    intArrayOf(bounds.left, bounds.top, bounds.right, bounds.bottom)
                },
                pixelsPerMillimetre = dockGatePixelsPerMillimetre(
                    metrics.xdpi,
                    metrics.densityDpi,
                ),
                longPressTimeoutMilliseconds =
                    ViewConfiguration.getLongPressTimeout().toLong(),
            )
        ) {
            throw DikcizAccessibilityAutomationException(
                DikcizActorPipeline.ERROR_DENIED,
                "Dock long-press requires usage authority",
            )
        }
        for (suggestionBounds in suggestionBoundsInScreen) {
            if (dikcizDockLongPressGestureDenied(
                    gesture = gesture,
                    allowDockLongPress = allowDockLongPress,
                    foregroundIsFrecency = isDikcizPackage(
                        root.packageName?.toString(),
                    ),
                    dockBounds = intArrayOf(
                        suggestionBounds.left, suggestionBounds.top,
                        suggestionBounds.right,
                        suggestionBounds.bottom,
                    ),
                    pixelsPerMillimetre = dockGatePixelsPerMillimetre(
                        metrics.xdpi,
                        metrics.densityDpi,
                    ),
                    longPressTimeoutMilliseconds =
                        ViewConfiguration.getLongPressTimeout().toLong(),
                )
            ) {
                throw DikcizAccessibilityAutomationException(
                    DikcizActorPipeline.ERROR_DENIED,
                    "Suggestion long-press requires usage authority",
                )
            }
        }
        if (!gesture.isWithin(metrics.widthPixels, metrics.heightPixels)) {
            throw DikcizAccessibilityAutomationException(ERROR_GESTURE_INVALID, MESSAGE_GESTURE_INVALID)
        }
        // A-2: a gesture tap on our own UI is automation,
        // however actor-less its performClick arrives.
        if (isDikcizPackage(root.packageName?.toString())) {
            DikcizAutomationUiSuppression.armClick(
                SystemClock.elapsedRealtime(),
            )
        }
        val (outcome, duration) = if (gesture.humanize) {
            val plan = synchronized(this) { gesture.plan(touchModel(metrics.xdpi)) }
            val slices = if (plan.continuous) {
                continuousSlices(plan, metrics.widthPixels, metrics.heightPixels)
            } else {
                listOf(discreteGesture(plan, metrics.widthPixels, metrics.heightPixels))
            }
            var result = OUTCOME_EXECUTED
            for ((index, slice) in slices.withIndex()) {
                // The whole gesture's length bounds any one slice's completion wait.
                result = dispatchAndWait(activeService, slice, plan.totalDurationMilliseconds)
                if (result != OUTCOME_EXECUTED) {
                    android.util.Log.w(LOG_TAG, "humanized ${gesture.kind.persistedValue} slice ${index + 1}/${slices.size}: $result")
                    break
                }
            }
            result to plan.totalDurationMilliseconds
        } else {
            dispatchAndWait(activeService, gesture.toPlatformGesture(), gesture.totalDurationMilliseconds) to
                gesture.totalDurationMilliseconds
        }
        if (isDikcizPackage(root.packageName?.toString())) {
            DikcizAutomationUiSuppression.armClick(
                SystemClock.elapsedRealtime(),
            )
        }
        return JSONObject()
            .put(KEY_GESTURE, gesture.kind.persistedValue)
            .put(KEY_OUTCOME, outcome)
            .put(KEY_SNAPSHOT_ID, gesture.snapshotID)
            .put(KEY_HUMANIZED, gesture.humanize)
            .put(KEY_DURATION_MILLISECONDS, duration)
    }

    private fun touchModel(xdpi: Float): DikcizTouchModel =
        touchModel ?: DikcizTouchModel(
            random = kotlin.random.Random(java.security.SecureRandom().nextLong()),
            pixelsPerMillimetre = (if (xdpi > 0f) xdpi else FALLBACK_DPI) / MILLIMETRES_PER_INCH,
        ).also { touchModel = it }

    /**
     * Pixels per millimetre for the dock gate's landing expansion:
     * the larger of the panel's physical dpi and its density bucket,
     * so a panel reporting a low xdpi cannot shrink the expansion
     * below the planner's own spread.
     */
    private fun dockGatePixelsPerMillimetre(xdpi: Float, densityDpi: Int): Float {
        val dpi = maxOf(xdpi, densityDpi.toFloat())
        return (if (dpi > 0f) dpi else FALLBACK_DPI) / MILLIMETRES_PER_INCH
    }

    private fun dispatchAndWait(
        service: DikcizAccessibilityAutomationService,
        description: GestureDescription,
        durationMilliseconds: Long,
    ): String {
        val completion = CountDownLatch(ONE_CALLBACK)
        val callbackOutcome = AtomicReference(OUTCOME_GESTURE_CANCELLED)
        val accepted = service.dispatchGesture(
            description,
            object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription) {
                    callbackOutcome.set(OUTCOME_EXECUTED)
                    completion.countDown()
                }

                override fun onCancelled(gestureDescription: GestureDescription) {
                    callbackOutcome.set(OUTCOME_GESTURE_CANCELLED)
                    completion.countDown()
                }
            },
            Handler(Looper.getMainLooper()),
        )
        if (!accepted) return OUTCOME_ANDROID_REJECTED
        return try {
            if (completion.await(durationMilliseconds + GESTURE_RESULT_TIMEOUT_MILLISECONDS, TimeUnit.MILLISECONDS)) {
                callbackOutcome.get()
            } else {
                OUTCOME_GESTURE_TIMEOUT
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            throw DikcizAccessibilityAutomationException(ERROR_GESTURE_INTERRUPTED, MESSAGE_GESTURE_INTERRUPTED)
        }
    }

    /**
     * Taps, holds and double taps: one stroke per press along its drift path. A
     * stroke moves at constant speed, which is fine for a few pixels of roll.
     */
    private fun discreteGesture(plan: DikcizTouchPlan, width: Int, height: Int): GestureDescription {
        val builder = GestureDescription.Builder()
        plan.pointers.forEach { pointer ->
            val path = Path()
            pointer.samples.forEachIndexed { index, sample ->
                val x = clampCoordinate(sample.x, width)
                val y = clampCoordinate(sample.y, height)
                if (index == 0) path.moveTo(x, y) else if (pointer.moves) path.lineTo(x, y)
            }
            val duration = pointer.samples.last().timeMilliseconds.coerceAtLeast(1L)
            builder.addStroke(GestureDescription.StrokeDescription(path, pointer.startMilliseconds, duration))
        }
        return builder.build()
    }

    /**
     * Swipes: one GestureDescription per CONTINUOUS_SLICE_MILLISECONDS, each finger
     * continuing its stroke, so the speed changes along the path the way the plan
     * says instead of Android's constant speed for a single stroke.
     */
    private fun continuousSlices(plan: DikcizTouchPlan, width: Int, height: Int): List<GestureDescription> {
        val total = plan.totalDurationMilliseconds
        val boundaries = sliceBoundaries(plan, width, height)
        val previous = arrayOfNulls<GestureDescription.StrokeDescription>(plan.pointers.size)
        val slices = ArrayList<GestureDescription>(boundaries.size)
        for ((sliceStart, sliceEnd) in boundaries.zipWithNext()) {
            val builder = GestureDescription.Builder()
            var strokes = 0
            plan.pointers.forEachIndexed { index, pointer ->
                val segmentStart = maxOf(sliceStart, pointer.startMilliseconds)
                val segmentEnd = minOf(sliceEnd, pointer.endMilliseconds)
                if (segmentEnd <= segmentStart) return@forEachIndexed
                val path = pathBetween(
                    pointer,
                    segmentStart - pointer.startMilliseconds,
                    segmentEnd - pointer.startMilliseconds,
                    width,
                    height,
                )
                val continues = pointer.endMilliseconds > sliceEnd
                val stroke = previous[index]?.continueStroke(path, segmentStart - sliceStart, segmentEnd - segmentStart, continues)
                    ?: GestureDescription.StrokeDescription(path, segmentStart - sliceStart, segmentEnd - segmentStart, continues)
                builder.addStroke(stroke)
                previous[index] = stroke
                strokes++
            }
            if (strokes > 0) slices.add(builder.build())
        }
        return slices
    }

    /**
     * The path between two slice edges. Android rounds a stroke's first and last
     * points to whole pixels and continues a stroke only when the new first point
     * equals the old last point, so both edges sit on whole pixels.
     */
    /**
     * Slice edges about CONTINUOUS_SLICE_MILLISECONDS apart. Android rounds sampled
     * points to whole pixels and fails a continued gesture that produces no motion
     * event, so a slice is extended until some finger moves at least one pixel. The
     * last slice always ends the gesture.
     */
    private fun sliceBoundaries(plan: DikcizTouchPlan, width: Int, height: Int): List<Long> {
        val total = plan.totalDurationMilliseconds
        val boundaries = mutableListOf(0L)
        var start = 0L
        while (start < total) {
            var end = minOf(total, start + CONTINUOUS_SLICE_MILLISECONDS)
            while (end < total && plan.pointers.none { movesWholePixel(it, start, end, width, height) }) {
                end = minOf(total, end + SLICE_EXTENSION_MILLISECONDS)
            }
            boundaries.add(end)
            start = end
        }
        return boundaries
    }

    private fun movesWholePixel(pointer: DikcizPlannedPointer, from: Long, to: Long, width: Int, height: Int): Boolean {
        if (pointer.endMilliseconds <= from || pointer.startMilliseconds > to) return false
        // Going down or lifting inside the slice is itself a motion event.
        if (pointer.startMilliseconds >= from || pointer.endMilliseconds <= to) return true
        val (startX, startY) = pointAt(pointer, from - pointer.startMilliseconds)
        val (endX, endY) = pointAt(pointer, to - pointer.startMilliseconds)
        return snapCoordinate(startX, width) != snapCoordinate(endX, width) ||
            snapCoordinate(startY, height) != snapCoordinate(endY, height)
    }

    private fun pathBetween(pointer: DikcizPlannedPointer, from: Long, to: Long, width: Int, height: Int): Path {
        val path = Path()
        val (startX, startY) = pointAt(pointer, from)
        path.moveTo(snapCoordinate(startX, width), snapCoordinate(startY, height))
        pointer.samples.filter { it.timeMilliseconds in (from + 1) until to }.forEach {
            path.lineTo(clampCoordinate(it.x, width), clampCoordinate(it.y, height))
        }
        val (endX, endY) = pointAt(pointer, to)
        path.lineTo(snapCoordinate(endX, width), snapCoordinate(endY, height))
        return path
    }

    private fun snapCoordinate(value: Float, size: Int): Float = kotlin.math.round(clampCoordinate(value, size))

    /** The planned position at `time` ms after the finger went down. */
    private fun pointAt(pointer: DikcizPlannedPointer, time: Long): Pair<Float, Float> {
        val samples = pointer.samples
        if (time <= samples.first().timeMilliseconds) return samples.first().x to samples.first().y
        if (time >= samples.last().timeMilliseconds) return samples.last().x to samples.last().y
        val after = samples.indexOfFirst { it.timeMilliseconds >= time }
        val a = samples[after - 1]
        val b = samples[after]
        val share = (time - a.timeMilliseconds).toFloat() / (b.timeMilliseconds - a.timeMilliseconds)
        return a.x + (b.x - a.x) * share to a.y + (b.y - a.y) * share
    }

    private fun clampCoordinate(value: Float, size: Int): Float = value.coerceIn(0f, (size - 1).toFloat())

    fun performGlobalAction(
        actionName: String,
        actor: DikcizActor? = DikcizActorContext.current(),
    ): JSONObject {
        val action = DikcizAccessibilityGlobalAction.fromPersistedValue(actionName)
            ?: throw DikcizAccessibilityAutomationException(ERROR_GLOBAL_ACTION_UNSUPPORTED, MESSAGE_GLOBAL_ACTION_UNSUPPORTED)
        DikcizPrivileged.requireAccessibility(actor)
        val activeService = requireService()
        val accepted = activeService.performGlobalAction(action.androidActionID)
        return JSONObject()
            .put(KEY_ACTION, action.persistedValue)
            .put(KEY_OUTCOME, if (accepted) OUTCOME_EXECUTED else OUTCOME_ANDROID_REJECTED)
    }

    /**
     * The owner's own finger (a Home gesture, PL-9.3): Android's
     * switch for the service is the consent. It opens nothing for
     * automation, which keeps the second gate above. Null when the
     * service is not connected.
     */
    fun performOwnerGlobalAction(action: DikcizAccessibilityGlobalAction): Boolean? =
        service?.performGlobalAction(action.androidActionID)

    /**
     * Window event entry point. Called on the main thread with
     * primitives already extracted; everything else (gate check,
     * coalescing, JSON, bus enqueue) runs on [eventExecutor].
     */
    fun recordWindowEvent(
        context: Context,
        eventType: Int,
        packageName: String,
        className: String,
        windowId: Int,
    ) {
        val applicationContext = context.applicationContext
        eventExecutor.execute {
            processWindowEvent(
                applicationContext, eventType, packageName,
                className, windowId,
            )
        }
    }

    private fun processWindowEvent(
        context: Context,
        eventType: Int,
        packageName: String,
        className: String,
        windowId: Int,
    ) {
        eventsReceived.incrementAndGet()
        val current = resolution
        if (eventType and current.eventTypes == 0) {
            // Arrived after a tier drop (or Android had not yet
            // applied the new shape): not demanded, not published.
            eventsDropped.incrementAndGet()
            return
        }
        // T7 second gate at the source (review B2), same shape as
        // the notification listener: Android accessibility enable
        // alone dispatches nothing — no script, widget, remote or
        // journal consumer sees window package/class metadata
        // while the phone-only gate is off or state is corrupt.
        // Per-holder dormant suspension and hidden-app filtering
        // recheck at delivery/read time for each receiver. The
        // gate is rechecked here, off-main, at publish time; the
        // demand tier already forces idle while it is closed, so
        // this only races a toggle.
        DikcizPrivileged.attach(context)
        if (!DikcizPrivileged.gateEnabled(
                DikcizPrivileged.FEATURE_ACCESSIBILITY,
            )
        ) {
            eventsDropped.incrementAndGet()
            return
        }
        val key = "$packageName:$windowId"
        val document = DikcizAutomationEvent(
            type = DikcizAutomationEventType.AccessibilityWindow,
            source = SOURCE_ACCESSIBILITY_SERVICE,
            timestampMilliseconds = System.currentTimeMillis(),
            coalescingKey = key,
            payload = JSONObject()
                .put(DikcizAutomationEventPayload.PACKAGE_NAME, packageName)
                .put(KEY_CLASS_NAME, className)
                .put(KEY_EVENT_TYPE, eventType)
                .put(KEY_WINDOW_ID, windowId),
        )
        if (eventType != DIKCIZ_EVENT_WINDOW_CONTENT_CHANGED) {
            // A transition supersedes pending coalesced content
            // for the same window.
            contentCoalescer.cancel(key)
            trailingPublishes.remove(key)?.cancel(false)
            publishWindowEvent(context, document)
            return
        }
        when (val decision = contentCoalescer.offer(
            key = key,
            event = document,
            nowMilliseconds = SystemClock.uptimeMillis(),
            intervalMilliseconds = current.coalesceMilliseconds,
        )) {
            is DikcizAccessibilityContentCoalescer.Decision.Publish -> {
                decision.evictedKey?.let { evicted ->
                    trailingPublishes.remove(evicted)?.cancel(false)
                    eventsDropped.incrementAndGet()
                }
                publishWindowEvent(context, decision.event as DikcizAutomationEvent)
            }
            is DikcizAccessibilityContentCoalescer.Decision.Schedule -> {
                trailingPublishes[key] = eventExecutor.schedule(
                    { publishTrailingContent(context, key) },
                    decision.delayMilliseconds,
                    TimeUnit.MILLISECONDS,
                )
                eventsCoalesced.incrementAndGet()
            }
            DikcizAccessibilityContentCoalescer.Decision.Coalesced ->
                eventsCoalesced.incrementAndGet()
        }
    }

    private fun publishTrailingContent(context: Context, key: String) {
        trailingPublishes.remove(key)
        val document = contentCoalescer.takeDue(
            key, SystemClock.uptimeMillis(),
        ) ?: return
        // The gate may have closed, or demand dropped below the
        // content tier, during the coalescing delay; a queued
        // window event must not outlive either.
        DikcizPrivileged.attach(context)
        if (tier != DikcizAccessibilityTier.Content ||
            !DikcizPrivileged.gateEnabled(
                DikcizPrivileged.FEATURE_ACCESSIBILITY,
            )
        ) {
            eventsDropped.incrementAndGet()
            return
        }
        publishWindowEvent(context, document)
    }

    private fun publishWindowEvent(
        context: Context,
        document: DikcizAutomationEvent,
    ) {
        eventsPublished.incrementAndGet()
        DikcizAutomationEventBus.enqueue(context, document)
    }

    /** Executor-confined: drops pending coalesced content. */
    private fun clearContentEvents() {
        trailingPublishes.values.forEach { it.cancel(false) }
        trailingPublishes.clear()
        contentCoalescer.clear()
    }

    private fun recordLifecycleEvent(context: Context, state: String) {
        DikcizAutomationEventBus.enqueue(
            context,
            DikcizAutomationEvent(
                type = DikcizAutomationEventType.AccessibilityServiceState,
                source = SOURCE_ACCESSIBILITY_SERVICE,
                timestampMilliseconds = System.currentTimeMillis(),
                coalescingKey = "$COALESCING_LIFECYCLE_PREFIX$state",
                payload = JSONObject()
                    .put(KEY_ENABLED, isEnabled(context))
                    .put(KEY_STATE, state),
            ),
        )
    }

    private fun captureSnapshot(
        root: AccessibilityNodeInfo,
        redactDock: Boolean,
        redactAgentCards: Boolean,
        redactHidden: Boolean,
        collect: MutableList<SnapshotNode>? = null,
    ): JSONObject {
        val hiddenTexts = if (redactHidden &&
            isDikcizPackage(root.packageName?.toString())
        ) {
            hiddenAppTexts
        } else {
            emptyList()
        }
        // Whole hidden-referencing dialog: every node inside its
        // bounds redacts, including generic action buttons whose
        // own text names nothing.
        val hiddenDialog = if (redactHidden &&
            isDikcizPackage(root.packageName?.toString())
        ) {
            hiddenDialogBounds(allowHidden = false)
        } else {
            null
        }
        // Policy dialog nodes redact for non-owners
        // (redactAgentCards is the non-owner on-screen flag).
        val policyDialog = if (redactAgentCards &&
            isDikcizPackage(root.packageName?.toString())
        ) {
            policyDialogBounds()
        } else {
            null
        }
        val nodes = JSONArray()
        val nodeFingerprints = linkedMapOf<String, String>()
        val queue = ArrayDeque<AccessibilityPendingNode>()
        queue.add(AccessibilityPendingNode(root, ROOT_NODE_ID, ROOT_DEPTH))
        var isTruncated = false
        // T9 B8: any redacted/password node makes absence
        // unprovable from this snapshot; report it as filtered.
        var isFiltered = false
        while (queue.isNotEmpty()) {
            if (nodes.length() == MAXIMUM_NODE_COUNT) {
                isTruncated = true
                break
            }
            val pending = queue.removeFirst()
            // Dock subtree redaction propagates to every descendant:
            // the buttons' content descriptions are the ordered app
            // labels. Fingerprints stay unredacted internally so a
            // later action still detects a changed window; they are
            // never returned to the caller.
            val dockRedacted = redactDock && dikcizAccessibilityNodeDockRedacted(
                pending.node.viewIdResourceName,
                pending.dockRedacted,
            )
            val agentCardsRedacted = redactAgentCards &&
                dikcizAccessibilityNodeAgentCardsRedacted(
                    pending.node.viewIdResourceName,
                    pending.agentCardsRedacted,
                )
            val nodeInPolicyDialog = policyDialog != null &&
                pending.node.intersectsBounds(policyDialog)
            val nodeInHiddenDialog = hiddenDialog != null && run {
                val nodeBounds = Rect()
                pending.node.getBoundsInScreen(nodeBounds)
                dikcizBoundsIntersect(
                    intArrayOf(
                        nodeBounds.left, nodeBounds.top,
                        nodeBounds.right, nodeBounds.bottom,
                    ),
                    intArrayOf(
                        hiddenDialog.left, hiddenDialog.top,
                        hiddenDialog.right, hiddenDialog.bottom,
                    ),
                )
            }
            val hiddenRedacted = dikcizAccessibilityNodeHiddenRedacted(
                ownTextReferencesHidden = nodeInPolicyDialog ||
                    nodeInHiddenDialog ||
                    (hiddenTexts.isNotEmpty() &&
                        dikcizTextReferencesHidden(
                            listOfNotNull(
                                pending.node.text?.toString(),
                                pending.node.contentDescription?.toString(),
                            ),
                            hiddenTexts,
                        )),
                parentHiddenRedacted = pending.hiddenRedacted,
            )
            if (dockRedacted || agentCardsRedacted || hiddenRedacted ||
                pending.node.isPassword
            ) {
                isFiltered = true
            }
            val redacted =
                dockRedacted || agentCardsRedacted || hiddenRedacted
            collect?.add(
                pending.node.toSnapshotNode(
                    index = nodes.length(),
                    parent = pending.parentIndex,
                    redacted = redacted,
                ),
            )
            nodes.put(pending.node.toDocument(pending.id, redacted))
            nodeFingerprints[pending.id] = pending.node.fingerprint()
            if (pending.depth == MAXIMUM_NODE_DEPTH) {
                isTruncated = isTruncated || pending.node.childCount > NO_CHILDREN
                continue
            }
            val currentIndex = nodes.length() - 1
            repeat(pending.node.childCount) { index ->
                val child = pending.node.getChild(index) ?: return@repeat
                queue.add(
                    AccessibilityPendingNode(
                        child,
                        "${pending.id}$NODE_ID_SEPARATOR$index",
                        pending.depth + NEXT_DEPTH,
                        dockRedacted,
                        agentCardsRedacted,
                        hiddenRedacted,
                        parentIndex = currentIndex,
                    ),
                )
            }
        }
        val snapshotID = UUID.randomUUID().toString()
        snapshots[snapshotID] = AccessibilitySnapshotDescriptor(
            expiresAtElapsedMilliseconds = SystemClock.elapsedRealtime() + SNAPSHOT_TTL_MILLISECONDS,
            nodeFingerprints = nodeFingerprints,
            packageName = root.packageName?.toString().orEmpty(),
            windowID = root.windowId,
        )
        return JSONObject()
            .put(KEY_NODE_COUNT, nodes.length())
            .put(KEY_NODES, nodes)
            .put(KEY_PACKAGE_NAME, root.packageName?.toString().orEmpty())
            .put(KEY_SNAPSHOT_ID, snapshotID)
            .put(KEY_TRUNCATED, isTruncated)
            .put(KEY_FILTERED, isFiltered)
            .put(KEY_WINDOW_ID, root.windowId)
    }

    /** Find-act handles come from the depth-128 find walk. */
    private fun resolveFindNode(
        root: AccessibilityNodeInfo,
        nodeID: String,
    ): AccessibilityNodeInfo? = resolveNode(
        root, nodeID, MAXIMUM_FIND_NODE_DEPTH,
        MAXIMUM_FIND_NODE_ID_CHARACTERS,
    )

    private fun resolveNode(
        root: AccessibilityNodeInfo,
        nodeID: String,
        maximumDepth: Int = MAXIMUM_NODE_DEPTH,
        maximumIdCharacters: Int = MAXIMUM_NODE_ID_CHARACTERS,
    ): AccessibilityNodeInfo? {
        if (nodeID.length > maximumIdCharacters || !nodeID.startsWith(ROOT_NODE_ID)) {
            return null
        }
        if (nodeID == ROOT_NODE_ID) {
            return root
        }
        val path = nodeID.removePrefix(ROOT_NODE_ID + NODE_ID_SEPARATOR)
            .split(NODE_ID_SEPARATOR)
        if (path.isEmpty() || path.size > maximumDepth) {
            return null
        }
        var current = root
        path.forEach { value ->
            val childIndex = value.toIntOrNull() ?: return null
            if (childIndex !in MINIMUM_CHILD_INDEX until current.childCount) {
                return null
            }
            current = current.getChild(childIndex) ?: return null
        }
        return current
    }

    private fun matchesDescriptor(
        descriptor: AccessibilitySnapshotDescriptor,
        root: AccessibilityNodeInfo,
    ): Boolean {
        if (root.windowId != descriptor.windowID) {
            return false
        }
        if (root.packageName?.toString().orEmpty() != descriptor.packageName) {
            return false
        }
        return snapshotNodeFingerprints(root) == descriptor.nodeFingerprints
    }

    private fun snapshotNodeFingerprints(root: AccessibilityNodeInfo): Map<String, String> {
        val nodeFingerprints = linkedMapOf<String, String>()
        val queue = ArrayDeque<AccessibilityPendingNode>()
        queue.add(AccessibilityPendingNode(root, ROOT_NODE_ID, ROOT_DEPTH))
        while (queue.isNotEmpty() && nodeFingerprints.size < MAXIMUM_NODE_COUNT) {
            val pending = queue.removeFirst()
            nodeFingerprints[pending.id] = pending.node.fingerprint()
            if (pending.depth == MAXIMUM_NODE_DEPTH) {
                continue
            }
            repeat(pending.node.childCount) { index ->
                val child = pending.node.getChild(index) ?: return@repeat
                queue.add(
                    AccessibilityPendingNode(
                        child,
                        "${pending.id}$NODE_ID_SEPARATOR$index",
                        pending.depth + NEXT_DEPTH,
                    ),
                )
            }
        }
        return nodeFingerprints
    }

    private fun requireService(): DikcizAccessibilityAutomationService {
        return service ?: throw DikcizAccessibilityAutomationException(
            ERROR_NOT_ENABLED,
            MESSAGE_NOT_ENABLED,
        )
    }

    private fun requireSnapshotDescriptor(snapshotID: String): AccessibilitySnapshotDescriptor {
        val descriptor = snapshots[snapshotID]
            ?: throw DikcizAccessibilityAutomationException(
                ERROR_SNAPSHOT_UNAVAILABLE,
                MESSAGE_SNAPSHOT_UNAVAILABLE,
            )
        if (descriptor.expiresAtElapsedMilliseconds < SystemClock.elapsedRealtime()) {
            snapshots.remove(snapshotID)
            throw DikcizAccessibilityAutomationException(ERROR_SNAPSHOT_EXPIRED, MESSAGE_SNAPSHOT_EXPIRED)
        }
        return descriptor
    }

    private fun pruneExpiredSnapshots() {
        val now = SystemClock.elapsedRealtime()
        snapshots.entries.removeIf { entry -> entry.value.expiresAtElapsedMilliseconds < now }
    }

    /**
     * Compact/find-act node view of one captured node. Redacted
     * and password nodes are sensitive and carry no text,
     * description or hint. Text/description are bounded to the
     * full document's 512 chars (B3) so compact hashes and
     * fingerprints never cover characters the full answer for
     * the same caller did not show; a non-sensitive field's
     * text is carried only so the pure layer can derive
     * hasText -- it is never rendered, hashed or matched.
     */
    private fun AccessibilityNodeInfo.toSnapshotNode(
        index: Int,
        parent: Int?,
        redacted: Boolean,
    ): SnapshotNode {
        val sensitive = redacted || isPassword
        return SnapshotNode(
            index = index,
            parent = parent,
            semanticId = null,
            viewId = viewIdResourceName
                ?.take(MAXIMUM_METADATA_CHARACTERS),
            className = className?.toString()
                ?.take(MAXIMUM_METADATA_CHARACTERS),
            text = if (sensitive) {
                null
            } else {
                text?.toString()?.take(MAXIMUM_METADATA_CHARACTERS)
            },
            contentDescription = if (sensitive) {
                null
            } else {
                DikcizDots.withoutSpokenDot(contentDescription)
                    ?.take(MAXIMUM_METADATA_CHARACTERS)
            },
            hint = if (sensitive) {
                null
            } else {
                hintText?.toString()
                    ?.take(MAXIMUM_METADATA_CHARACTERS)
            },
            showingHint = isShowingHintText,
            clickable = isClickable,
            longClickable = isLongClickable,
            editable = isEditable,
            scrollable = isScrollable,
            checkable = isCheckable,
            enabled = isEnabled,
            checked = isChecked,
            selected = isSelected,
            focused = isFocused,
            sensitive = sensitive,
            visible = isVisibleToUser,
        )
    }

    private fun AccessibilityNodeInfo.toDocument(
        nodeID: String,
        dockRedacted: Boolean = false,
    ): JSONObject {
        val bounds = Rect()
        getBoundsInScreen(bounds)
        return JSONObject()
            .put(KEY_ACTIONS, supportedActions())
            .put(KEY_BOUNDS, JSONObject()
                .put(KEY_BOTTOM, bounds.bottom)
                .put(KEY_LEFT, bounds.left)
                .put(KEY_RIGHT, bounds.right)
                .put(KEY_TOP, bounds.top))
            .put(KEY_CHECKABLE, isCheckable)
            .put(KEY_CHECKED, isChecked)
            .put(KEY_CLASS_NAME, boundedText(className))
            .put(KEY_CLICKABLE, isClickable)
            .put(
                KEY_CONTENT_DESCRIPTION,
                // P-12: the dot's words are for TalkBack, not automation.
                if (dockRedacted) {
                    JSONObject.NULL
                } else {
                    boundedText(DikcizDots.withoutSpokenDot(contentDescription))
                },
            )
            .put(KEY_EDITABLE, isEditable)
            .put(KEY_ENABLED, isEnabled)
            .put(KEY_FOCUSABLE, isFocusable)
            .put(KEY_NODE_ID, nodeID)
            .put(KEY_PACKAGE_NAME, boundedText(packageName))
            .put(KEY_SCROLLABLE, isScrollable)
            .put(
                KEY_TEXT,
                if (isPassword || dockRedacted) JSONObject.NULL else boundedText(text),
            )
            .put(KEY_VIEW_ID_RESOURCE_NAME, boundedText(viewIdResourceName))
            .put(KEY_VISIBLE_TO_USER, isVisibleToUser)
    }

    private fun AccessibilityNodeInfo.supportedActions(): JSONArray {
        val actionIDs = actionList.map { action -> action.id }.toSet()
        return JSONArray().apply {
            DikcizAccessibilityNodeAction.entries.forEach { action ->
                if (action.androidActionID in actionIDs && (!action.usesClipboard || allowsClipboardAction(action))) {
                    put(action.persistedValue)
                }
            }
        }
    }

    private fun AccessibilityNodeInfo.allowsClipboardAction(action: DikcizAccessibilityNodeAction): Boolean =
        isEnabled && isFocused && isVisibleToUser && !isPassword &&
            actionList.any { it.id == action.androidActionID }

    private fun AccessibilityNodeInfo.intersectsBounds(
        bounds: Rect?,
    ): Boolean {
        if (bounds == null) return false
        val nodeBounds = Rect()
        getBoundsInScreen(nodeBounds)
        return dikcizBoundsIntersect(
            intArrayOf(
                nodeBounds.left, nodeBounds.top,
                nodeBounds.right, nodeBounds.bottom,
            ),
            intArrayOf(bounds.left, bounds.top, bounds.right, bounds.bottom),
        )
    }

    /** True for the agent-card container and every node inside it. */
    private fun AccessibilityNodeInfo.isInAgentCardsSubtree(): Boolean {
        var current: AccessibilityNodeInfo? = this
        var depth = 0
        while (current != null && depth <= MAXIMUM_NODE_DEPTH) {
            if (dikcizIsAgentCardsResourceName(current.viewIdResourceName)) {
                return true
            }
            current = current.parent
            depth += 1
        }
        return false
    }

    /**
     * True when this node, an ancestor, or a descendant names a
     * hidden app (published texts), its bounds intersect a
     * published hidden bound, or it sits inside the published
     * hidden-referencing active dialog (whole-dialog gate: the
     * dialog's generic buttons name nothing themselves).
     * Ancestor/descendant checks cover container nodes whose
     * label lives on a child.
     */
    private fun AccessibilityNodeInfo.referencesHiddenApp(): Boolean {
        val dialogBounds = hiddenDialogBounds(allowHidden = false)
        if (hiddenAppTexts.isEmpty() && hiddenAppBoundsInScreen.isEmpty() &&
            dialogBounds == null
        ) {
            return false
        }
        if (dialogBounds != null) {
            val nodeBounds = Rect()
            getBoundsInScreen(nodeBounds)
            if (dikcizBoundsIntersect(
                    intArrayOf(
                        nodeBounds.left, nodeBounds.top,
                        nodeBounds.right, nodeBounds.bottom,
                    ),
                    intArrayOf(
                        dialogBounds.left, dialogBounds.top,
                        dialogBounds.right, dialogBounds.bottom,
                    ),
                )
            ) {
                return true
            }
        }
        var current: AccessibilityNodeInfo? = this
        var depth = 0
        while (current != null && depth <= MAXIMUM_NODE_DEPTH) {
            if (dikcizTextReferencesHidden(
                    listOfNotNull(
                        current.text?.toString(),
                        current.contentDescription?.toString(),
                    ),
                    hiddenAppTexts,
                )
            ) {
                return true
            }
            current = current.parent
            depth += 1
        }
        val bounds = Rect()
        getBoundsInScreen(bounds)
        if (hiddenAppBoundsInScreen.any { Rect.intersects(it, bounds) }) {
            return true
        }
        // Descendants (bounded walk).
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(this)
        var visited = 0
        while (queue.isNotEmpty() && visited < MAXIMUM_NODE_COUNT) {
            val node = queue.removeFirst()
            visited += 1
            if (dikcizTextReferencesHidden(
                    listOfNotNull(
                        node.text?.toString(),
                        node.contentDescription?.toString(),
                    ),
                    hiddenAppTexts,
                )
            ) {
                return true
            }
            repeat(node.childCount) { index ->
                node.getChild(index)?.let(queue::add)
            }
        }
        return false
    }

    /** True for the dock container and every node inside it. */
    private fun AccessibilityNodeInfo.isInDockSubtree(): Boolean {
        var current: AccessibilityNodeInfo? = this
        var depth = 0
        while (current != null && depth <= MAXIMUM_NODE_DEPTH) {
            if (dikcizIsDockResourceName(current.viewIdResourceName)) return true
            current = current.parent
            depth += 1
        }
        return false
    }

    private fun AccessibilityNodeInfo.fingerprint(): String {
        return listOf(
            className?.toString().orEmpty(),
            DikcizDots.withoutSpokenDot(contentDescription).orEmpty(),
            text?.toString().orEmpty(),
            viewIdResourceName.orEmpty(),
            childCount.toString(),
            isCheckable.toString(),
            isChecked.toString(),
            isEnabled.toString(),
        ).joinToString(FINGERPRINT_FIELD_SEPARATOR)
    }

    private fun boundedText(value: CharSequence?): Any {
        return value?.toString()?.take(MAXIMUM_METADATA_CHARACTERS) ?: JSONObject.NULL
    }

    private data class AccessibilityPendingNode(
        val node: AccessibilityNodeInfo,
        val id: String,
        val depth: Int,
        val dockRedacted: Boolean = false,
        val agentCardsRedacted: Boolean = false,
        val hiddenRedacted: Boolean = false,
        val parentIndex: Int? = null,
    )

    private data class AccessibilitySnapshotDescriptor(
        val expiresAtElapsedMilliseconds: Long,
        val nodeFingerprints: Map<String, String>,
        val packageName: String,
        val windowID: Int,
    )

    private const val ACCESSIBILITY_SERVICE_SEPARATOR = ":"
    private const val ERROR_ACTION_TEXT_INVALID = "accessibility_action_text_invalid"
    private const val ERROR_ACTION_UNSUPPORTED = "accessibility_action_unsupported"
    private const val ERROR_GESTURE_INTERRUPTED = "accessibility_gesture_interrupted"
    private const val ERROR_GESTURE_INVALID = "accessibility_gesture_invalid"
    private const val ERROR_GLOBAL_ACTION_UNSUPPORTED = "accessibility_global_action_unsupported"
    private const val ERROR_NODE_UNAVAILABLE = "accessibility_node_unavailable"
    private const val ERROR_NOT_ENABLED = "accessibility_not_enabled"
    private const val ERROR_SNAPSHOT_EXPIRED = "accessibility_snapshot_expired"
    private const val ERROR_SNAPSHOT_LIMIT = "accessibility_snapshot_limit"
    private const val ERROR_SNAPSHOT_STALE = "accessibility_snapshot_stale"
    private const val ERROR_SNAPSHOT_UNAVAILABLE = "accessibility_snapshot_unavailable"
    private const val ERROR_WINDOW_UNAVAILABLE = "accessibility_window_unavailable"
    private const val FINGERPRINT_FIELD_SEPARATOR = "\u0000"
    private const val KEY_ACTION = "action"
    private const val KEY_ACTIONS = "actions"
    private const val KEY_BOTTOM = "bottom"
    private const val KEY_BOUNDS = "bounds"
    private const val KEY_CHECKABLE = "checkable"
    private const val KEY_CHECKED = "checked"
    private const val KEY_CLASS_NAME = "className"
    private const val KEY_CLICKABLE = "clickable"
    private const val KEY_CONTENT_DESCRIPTION = "contentDescription"
    private const val KEY_EDITABLE = "editable"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_EVENT_TYPE = "eventType"
    private const val KEY_FOCUSABLE = "focusable"
    private const val KEY_GESTURE = "gesture"
    private const val KEY_HUMANIZED = "humanized"
    private const val KEY_DURATION_MILLISECONDS = "durationMilliseconds"
    // Each slice is one dispatch round trip; longer slices mean fewer handoffs while
    // still letting the speed change several times along a swipe.
    private const val CONTINUOUS_SLICE_MILLISECONDS = 48L
    private const val SLICE_EXTENSION_MILLISECONDS = 8L
    private const val LOG_TAG = "DikcizAccessibility"
    private const val MILLIMETRES_PER_INCH = 25.4f
    private const val FALLBACK_DPI = 420f
    private const val KEY_LEFT = "left"
    private const val KEY_NODE_COUNT = "nodeCount"
    private const val KEY_NODE_ID = "nodeId"
    private const val KEY_NODES = "nodes"
    private const val KEY_OUTCOME = "outcome"
    private const val KEY_PACKAGE_NAME = "packageName"
    private const val KEY_RIGHT = "right"
    private const val KEY_SCROLLABLE = "scrollable"
    private const val KEY_SNAPSHOT_ID = "snapshotId"
    private const val KEY_STATE = "state"
    private const val KEY_TEXT = "text"
    private const val KEY_TOP = "top"
    private const val KEY_TRUNCATED = "truncated"
    private const val KEY_FILTERED = "filtered"
    private const val KEY_VIEW_ID_RESOURCE_NAME = "viewIdResourceName"
    private const val KEY_VISIBLE_TO_USER = "visibleToUser"
    private const val KEY_WINDOW_ID = "windowId"
    private const val MAXIMUM_METADATA_CHARACTERS = 512
    private const val MAXIMUM_NODE_COUNT = 256
    private const val MAXIMUM_FIND_NODE_COUNT = 5_000
    private const val MAXIMUM_FIND_NODE_DEPTH = 128
    private const val MAXIMUM_FIND_NODE_ID_CHARACTERS = 1_024
    private const val MAXIMUM_NODE_DEPTH = 16
    private const val MAXIMUM_NODE_ID_CHARACTERS = 128
    private const val MAXIMUM_SET_TEXT_CHARACTERS = 8_192
    private const val MAXIMUM_SNAPSHOT_COUNT = 32
    private const val MESSAGE_ACTION_TEXT_INVALID = "accessibility action text is invalid"
    private const val MESSAGE_ACTION_UNSUPPORTED = "accessibility action is not supported"
    private const val MESSAGE_GESTURE_INTERRUPTED = "accessibility gesture was interrupted"
    private const val MESSAGE_GESTURE_INVALID = "accessibility gesture is invalid"
    private const val MESSAGE_GLOBAL_ACTION_UNSUPPORTED = "accessibility global action is not supported"
    private const val MESSAGE_NODE_UNAVAILABLE = "accessibility node is unavailable"
    private const val MESSAGE_NOT_ENABLED = "Frecency cross-app automation is not enabled in Android Accessibility settings"
    private const val MESSAGE_SNAPSHOT_EXPIRED = "accessibility snapshot expired"
    private const val MESSAGE_SNAPSHOT_LIMIT = "accessibility snapshot limit reached"
    private const val MESSAGE_SNAPSHOT_STALE = "accessibility snapshot no longer matches the active window"
    private const val MESSAGE_SNAPSHOT_UNAVAILABLE = "accessibility snapshot is unavailable"
    private const val MESSAGE_WINDOW_UNAVAILABLE = "active Android window is unavailable"
    private const val MINIMUM_CHILD_INDEX = 0
    private const val NEXT_DEPTH = 1
    private const val NODE_ID_SEPARATOR = "."
    private const val NO_CHILDREN = 0
    private const val ONE_CALLBACK = 1
    private const val OUTCOME_ANDROID_REJECTED = "android_rejected"
    private const val OUTCOME_EXECUTED = "executed"
    private const val OUTCOME_GESTURE_CANCELLED = "gesture_cancelled"
    private const val OUTCOME_GESTURE_TIMEOUT = "gesture_timeout"
    private const val ROOT_DEPTH = 0
    private const val ROOT_NODE_ID = "node"
    private const val SECURE_SETTING_ENABLED_ACCESSIBILITY_SERVICES = "enabled_accessibility_services"
    private const val SNAPSHOT_TTL_MILLISECONDS = 5_000L
    private const val GESTURE_RESULT_TIMEOUT_MILLISECONDS = 5_000L
    private const val SOURCE_ACCESSIBILITY_SERVICE = "accessibility_service"
    private const val ACCESSIBILITY_STATE_CONNECTED = "connected"
    private const val ACCESSIBILITY_STATE_DISCONNECTED = "disconnected"
    private const val ACCESSIBILITY_STATE_INTERRUPTED = "interrupted"
    private const val COALESCING_LIFECYCLE_PREFIX = "accessibility_service:"
}

private data class DikcizGestureStroke(
    val startX: Int,
    val startY: Int,
    val endX: Int,
    val endY: Int,
) {
    val moves: Boolean get() = startX != endX || startY != endY

    fun isWithin(width: Int, height: Int): Boolean =
        startX in 0 until width && startY in 0 until height &&
            endX in 0 until width && endY in 0 until height

    fun toPath(): Path = Path().apply {
        moveTo(startX.toFloat(), startY.toFloat())
        if (moves) lineTo(endX.toFloat(), endY.toFloat())
    }

    fun toArray(): IntArray = intArrayOf(startX, startY, endX, endY)

    fun writeTo(document: JSONObject, keys: List<String>) {
        keys.zip(listOf(startX, startY, endX, endY)).forEach { (key, value) ->
            document.put(key, value)
        }
    }
}

/**
 * One finger press as the dock long-press gate sees it: where it
 * starts, the longest it can dwell there, and how far outside the
 * dock bounds its landing can still reach into the row.
 */
internal data class DikcizDockPressStroke(
    val startX: Int,
    val startY: Int,
    val effectivePressMilliseconds: Long,
    val expansionXPixels: Int,
    val expansionYPixels: Int,
)

/**
 * A requested screen gesture. Humanized gestures (the default) are planned by
 * DikcizTouchModel; `humanize: false` dispatches the exact straight, fixed-time
 * gesture that was asked for.
 */
// detekt: private constructor, single fromFields factory builds it positionally from named fields; grouping would churn the gesture model for no call-site gain
@Suppress("LongParameterList")
internal class DikcizAccessibilityGesture private constructor(
    val snapshotID: String,
    val kind: DikcizAccessibilityGestureKind,
    private val requestedDurationMilliseconds: Long?,
    val humanize: Boolean,
    private val targetWidth: Int?,
    private val targetHeight: Int?,
    private val first: DikcizGestureStroke,
    private val second: DikcizGestureStroke?,
) {
    val durationMilliseconds: Long get() = requestedDurationMilliseconds ?: kind.defaultDurationMilliseconds

    /**
     * Every finger press this gesture can make, for dock long-press
     * gating: both strokes of a two-finger swipe, and one entry for
     * a double tap's two presses (same start, same dwell bound, and
     * the expansion already covers the second landing). The
     * effective dwell is the longest the press can sit where it
     * landed: the exact duration when not humanized; when humanized,
     * the planner's own caps for a default tap/double-tap press
     * (380/140 ms) and a four-sigma upper bound on its lognormal
     * duration jitter otherwise. Combined with the gate's
     * half-timeout threshold, an allowed press reaching the real
     * long-press timeout would need a roughly ten-sigma draw.
     */
    internal fun dockPressStrokes(pixelsPerMillimetre: Float): List<DikcizDockPressStroke> {
        val effective = effectivePressMilliseconds()
        val (expansionX, expansionY) = dockExpansionPixels(pixelsPerMillimetre)
        val strokes = if (second == null) listOf(first) else listOf(first, second)
        return strokes.map { stroke ->
            DikcizDockPressStroke(
                startX = stroke.startX,
                startY = stroke.startY,
                effectivePressMilliseconds = effective,
                expansionXPixels = expansionX,
                expansionYPixels = expansionY,
            )
        }
    }

    private fun effectivePressMilliseconds(): Long {
        if (!humanize) return durationMilliseconds
        val requested = requestedDurationMilliseconds
        return when (kind) {
            DikcizAccessibilityGestureKind.Tap -> requested?.let {
                humanizedUpperBound(it, DikcizTouchModel.PRESS_JITTER_LOG_SIGMA)
            } ?: DikcizTouchModel.MAX_TAP_MILLISECONDS
            DikcizAccessibilityGestureKind.DoubleTap -> requested?.let {
                humanizedUpperBound(it, DikcizTouchModel.PRESS_JITTER_LOG_SIGMA)
            } ?: DikcizTouchModel.MAX_DOUBLE_TAP_PRESS_MILLISECONDS
            DikcizAccessibilityGestureKind.Hold -> humanizedUpperBound(
                requested ?: kind.defaultDurationMilliseconds,
                DikcizTouchModel.PRESS_JITTER_LOG_SIGMA,
            )
            DikcizAccessibilityGestureKind.Swipe,
            DikcizAccessibilityGestureKind.TwoFingerSwipe -> humanizedUpperBound(
                requested ?: kind.defaultDurationMilliseconds,
                DikcizTouchModel.SWIPE_DURATION_JITTER_LOG_SIGMA,
            )
        }
    }

    private fun humanizedUpperBound(milliseconds: Long, logSigma: Double): Long =
        kotlin.math.ceil(
            milliseconds * kotlin.math.exp(HUMANIZE_SIGMA_BOUND * logSigma),
        ).toLong().coerceIn(
            DIKCIZ_ACCESSIBILITY_MINIMUM_GESTURE_DURATION_MILLISECONDS,
            DIKCIZ_ACCESSIBILITY_MAXIMUM_GESTURE_DURATION_MILLISECONDS,
        )

    /**
     * How far outside the dock bounds a stroke start can still land
     * in the row. Exact gestures land where asked. Humanized point
     * gestures land within the named target's radius (or a
     * four-sigma unsized landing spread, plus the second press's
     * spread for a double tap) and can then roll by the planner's
     * maximum tap drift; humanized swipes start on the asked point
     * but bow and tremor, so they take the unsized spread as a
     * near-boundary margin.
     */
    private fun dockExpansionPixels(pixelsPerMillimetre: Float): Pair<Int, Int> {
        if (!humanize) return 0 to 0
        val ppm = pixelsPerMillimetre.takeIf { it.isFinite() && it > 0f }
            ?: FALLBACK_PIXELS_PER_MILLIMETRE
        val unsized = kotlin.math.ceil(
            HUMANIZE_SIGMA_BOUND * DikcizTouchModel.UNSIZED_LANDING_SPREAD_MM * ppm,
        ).toInt()
        return when (kind) {
            DikcizAccessibilityGestureKind.Tap,
            DikcizAccessibilityGestureKind.Hold,
            DikcizAccessibilityGestureKind.DoubleTap -> {
                val drift = kotlin.math.ceil(DikcizTouchModel.MAX_TAP_DRIFT_MM * ppm).toInt()
                val secondSpread = if (kind == DikcizAccessibilityGestureKind.DoubleTap) {
                    kotlin.math.ceil(
                        HUMANIZE_SIGMA_BOUND * DikcizTouchModel.SECOND_TAP_SPREAD_MM * ppm,
                    ).toInt()
                } else {
                    0
                }
                val expansionX = (targetWidth?.let { kotlin.math.ceil(it / 2.0).toInt() }
                    ?: (unsized + secondSpread)) + drift
                val expansionY = (targetHeight?.let { kotlin.math.ceil(it / 2.0).toInt() }
                    ?: (unsized + secondSpread)) + drift
                expansionX to expansionY
            }
            DikcizAccessibilityGestureKind.Swipe,
            DikcizAccessibilityGestureKind.TwoFingerSwipe -> unsized to unsized
        }
    }

    private val secondTapOffset: Long get() = durationMilliseconds + DOUBLE_TAP_GAP_MILLISECONDS

    /** The exact gesture's length; a humanized plan reports its own. */
    val totalDurationMilliseconds: Long get() = when (kind) {
        DikcizAccessibilityGestureKind.DoubleTap -> secondTapOffset + durationMilliseconds
        else -> durationMilliseconds
    }

    fun isWithin(width: Int, height: Int): Boolean {
        if (!first.isWithin(width, height) || second?.isWithin(width, height) == false) return false
        return when (kind) {
            DikcizAccessibilityGestureKind.Swipe -> first.moves
            DikcizAccessibilityGestureKind.DoubleTap -> durationMilliseconds <= DOUBLE_TAP_MAX_PRESS_MILLISECONDS
            DikcizAccessibilityGestureKind.TwoFingerSwipe -> second != null &&
                (first.moves || second.moves) &&
                (first.startX != second.startX || first.startY != second.startY) &&
                (first.endX != second.endX || first.endY != second.endY)
            else -> true
        }
    }

    fun toPlatformGesture(): GestureDescription {
        val builder = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(first.toPath(), 0L, durationMilliseconds))
        if (kind == DikcizAccessibilityGestureKind.DoubleTap) {
            builder.addStroke(GestureDescription.StrokeDescription(first.toPath(), secondTapOffset, durationMilliseconds))
        }
        second?.let {
            builder.addStroke(GestureDescription.StrokeDescription(it.toPath(), 0L, durationMilliseconds))
        }
        return builder.build()
    }

    fun plan(model: DikcizTouchModel): DikcizTouchPlan {
        val target = DikcizTouchTarget(first.startX, first.startY, targetWidth, targetHeight)
        return when (kind) {
            DikcizAccessibilityGestureKind.Tap -> model.tap(target, requestedDurationMilliseconds)
            DikcizAccessibilityGestureKind.Hold -> model.hold(target, requestedDurationMilliseconds)
            DikcizAccessibilityGestureKind.DoubleTap -> model.doubleTap(target, requestedDurationMilliseconds)
            DikcizAccessibilityGestureKind.Swipe ->
                model.swipe(first.startX, first.startY, first.endX, first.endY, requestedDurationMilliseconds)
            DikcizAccessibilityGestureKind.TwoFingerSwipe ->
                model.twoFingerSwipe(first.toArray(), requireNotNull(second).toArray(), requestedDurationMilliseconds)
        }
    }

    fun writeFields(document: JSONObject) {
        document.put("snapshotId", snapshotID).put("gesture", kind.persistedValue)
        requestedDurationMilliseconds?.let { document.put(DikcizAccessibilityGestureKind.DURATION_FIELD, it) }
        if (!humanize) document.put(DikcizAccessibilityGestureKind.HUMANIZE_FIELD, false)
        targetWidth?.let { document.put(DikcizAccessibilityGestureKind.TARGET_WIDTH_FIELD, it) }
        targetHeight?.let { document.put(DikcizAccessibilityGestureKind.TARGET_HEIGHT_FIELD, it) }
        first.writeTo(document, kind.coordinateKeys)
        second?.writeTo(document, DikcizAccessibilityGestureKind.secondStrokeKeys)
    }

    companion object {
        private const val DOUBLE_TAP_GAP_MILLISECONDS = 60L
        private const val DOUBLE_TAP_MAX_PRESS_MILLISECONDS = 100L

        // Practical upper bound on the planner's gaussian draws
        // (duration jitter, landing spread) for gate decisions.
        private const val HUMANIZE_SIGMA_BOUND = 4.0
        private const val FALLBACK_PIXELS_PER_MILLIMETRE = 420f / 25.4f

        fun fromFields(
            snapshotID: String,
            kind: DikcizAccessibilityGestureKind,
            durationMilliseconds: Long?,
            humanize: Boolean,
            targetWidth: Int?,
            targetHeight: Int?,
            coordinate: (String) -> Int,
        ): DikcizAccessibilityGesture {
            val firstCoordinates = kind.coordinateKeys.map(coordinate)
            val first = DikcizGestureStroke(
                firstCoordinates[0],
                firstCoordinates[1],
                firstCoordinates.getOrElse(2) { firstCoordinates[0] },
                firstCoordinates.getOrElse(3) { firstCoordinates[1] },
            )
            val second = if (kind == DikcizAccessibilityGestureKind.TwoFingerSwipe) {
                val secondCoordinates =
                    DikcizAccessibilityGestureKind.secondStrokeKeys.map(coordinate)
                DikcizGestureStroke(
                    secondCoordinates[0],
                    secondCoordinates[1],
                    secondCoordinates[2],
                    secondCoordinates[3],
                )
            } else {
                null
            }
            return DikcizAccessibilityGesture(
                snapshotID,
                kind,
                durationMilliseconds,
                humanize,
                targetWidth.takeIf { kind.acceptsTargetSize },
                targetHeight.takeIf { kind.acceptsTargetSize },
                first,
                second,
            )
        }
    }
}

private val gesturePointKeys = listOf("x", "y")
private val gestureSwipeKeys = listOf("startX", "startY", "endX", "endY")

internal enum class DikcizAccessibilityGestureKind(
    val persistedValue: String,
    val coordinateKeys: List<String>,
    val defaultDurationMilliseconds: Long,
) {
    Tap("tap", gesturePointKeys, 100L),
    Hold("hold", gesturePointKeys, 650L),
    DoubleTap("doubleTap", gesturePointKeys, 60L),
    Swipe("swipe", gestureSwipeKeys, 520L),
    TwoFingerSwipe("twoFingerSwipe", gestureSwipeKeys, 520L),
    ;

    /** Point gestures may name the touched element's size so landings stay inside it. */
    val acceptsTargetSize: Boolean get() = coordinateKeys == gesturePointKeys

    /** Coordinate fields every request of this kind must carry. */
    val fields: Set<String> get() = if (this == TwoFingerSwipe) {
        (coordinateKeys + secondStrokeKeys).toSet()
    } else {
        coordinateKeys.toSet()
    }

    /** Fields a request of this kind may add. */
    val optionalFields: Set<String> get() = if (acceptsTargetSize) {
        setOf(DURATION_FIELD, HUMANIZE_FIELD, TARGET_WIDTH_FIELD, TARGET_HEIGHT_FIELD)
    } else {
        setOf(DURATION_FIELD, HUMANIZE_FIELD)
    }

    companion object {
        const val DURATION_FIELD = "durationMilliseconds"
        const val HUMANIZE_FIELD = "humanize"
        const val TARGET_WIDTH_FIELD = "targetWidth"
        const val TARGET_HEIGHT_FIELD = "targetHeight"
        val secondStrokeKeys = listOf("secondStartX", "secondStartY", "secondEndX", "secondEndY")

        fun fromPersistedValue(value: String): DikcizAccessibilityGestureKind? {
            return entries.firstOrNull { gesture -> gesture.persistedValue == value }
        }
    }
}

internal enum class DikcizAccessibilityGlobalAction(
    val persistedValue: String,
    val androidActionID: Int,
) {
    Back("back", AccessibilityService.GLOBAL_ACTION_BACK),
    Home("home", AccessibilityService.GLOBAL_ACTION_HOME),
    Recents("recents", AccessibilityService.GLOBAL_ACTION_RECENTS),
    Notifications("notifications", AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS),
    QuickSettings("quickSettings", AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS),
    LockScreen("lockScreen", AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN),
    TakeScreenshot("takeScreenshot", AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT),
    ;

    companion object {
        fun fromPersistedValue(value: String): DikcizAccessibilityGlobalAction? {
            return entries.firstOrNull { action -> action.persistedValue == value }
        }
    }
}

internal enum class DikcizAccessibilityNodeAction(
    val persistedValue: String,
    val androidActionID: Int,
    val requiresText: Boolean = false,
) {
    Click("click", AccessibilityNodeInfo.ACTION_CLICK),
    LongClick("longClick", AccessibilityNodeInfo.ACTION_LONG_CLICK),
    Focus("focus", AccessibilityNodeInfo.ACTION_FOCUS),
    ClearFocus("clearFocus", AccessibilityNodeInfo.ACTION_CLEAR_FOCUS),
    ScrollForward("scrollForward", AccessibilityNodeInfo.ACTION_SCROLL_FORWARD),
    ScrollBackward("scrollBackward", AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD),
    SetText("setText", AccessibilityNodeInfo.ACTION_SET_TEXT, true),
    Select("select", AccessibilityNodeInfo.ACTION_SELECT),
    Copy("copy", AccessibilityNodeInfo.ACTION_COPY),
    Paste("paste", AccessibilityNodeInfo.ACTION_PASTE),
    ;

    val usesClipboard: Boolean
        get() = this == Copy || this == Paste

    companion object {
        fun fromPersistedValue(value: String): DikcizAccessibilityNodeAction? {
            return entries.firstOrNull { action -> action.persistedValue == value }
        }
    }
}
