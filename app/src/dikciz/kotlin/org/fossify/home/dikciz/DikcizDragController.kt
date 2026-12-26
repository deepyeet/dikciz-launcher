package org.fossify.home.dikciz

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiHaptic
import org.fossify.home.dikciz.ui.UiHaptics
import org.fossify.home.dikciz.ui.UiMotion
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.uiDp
import org.fossify.home.dikciz.widgets.cancelWidgetPickerDrag
import org.fossify.home.dikciz.widgets.finishWidgetPickerDrag
import org.fossify.home.dikciz.widgets.updateWidgetPickerDrag

/**
 * P2.3 drag wiring on top of the T1 pure parts and the
 * T3a session: blocked-state notices (T5), top drop
 * targets and edge page turns (T3c), drags in from other
 * surfaces (T4), whole-widget hold and the resize frame
 * toolbar (T3b), and TalkBack move/resize actions (T5).
 *
 * Invariants: one session ticket per drag (DR-3), a
 * cancelled or rejected drop saves nothing (DR-1), every
 * committed drop is exactly one config save (DR-2),
 * work-profile serials ride through (DR-6), quarantined
 * widgets get no frame and no drag (DR-5).
 */

// Semantic IDs minted by P2.3 (discovery change):
// drag:target:remove, drag:target:uninstall,
// drag:target:app-info, widget:<id>:resize-frame,
// widget:<id>:resize-handle:<handle>. Retired:
// widget:<id>:move (armed two-step Move is gone);
// widget:<id>:resize now names the frame.
internal const val SEMANTIC_DRAG_TARGET_REMOVE = "drag:target:remove"
internal const val SEMANTIC_DRAG_TARGET_UNINSTALL = "drag:target:uninstall"
internal const val SEMANTIC_DRAG_TARGET_APP_INFO = "drag:target:app-info"

internal fun DikcizHomeActivity.resizeFrameSemanticID(widgetID: String): String =
    "widget:$widgetID:resize-frame"

internal fun DikcizHomeActivity.resizeHandleSemanticID(
    widgetID: String,
    handle: WidgetResizeHandle,
): String = "widget:$widgetID:resize-handle:${handle.semanticSuffix}"

/** Tuning from the phone itself: hold time and slop. */
internal fun DikcizHomeActivity.dragTuning(): GestureTuning =
    GestureTuning(
        holdTimeoutMs = ViewConfiguration.getLongPressTimeout().toLong(),
        touchSlopPx = ViewConfiguration.get(this).scaledTouchSlop.toFloat(),
    )

/** Reduced motion: system animations off or reduceMotion setting means no lift. */
internal fun DikcizHomeActivity.dragLiftScale(): Float =
    HomeInteractionController.liftScale(UiMotion.reducedMotion(this), dragTuning())

/** PL-6.2: lift grows 1.06x in 100ms + 12dp shadow (instant under reduced motion). */
internal fun DikcizHomeActivity.animateDragLift(
    view: View,
    lifted: Boolean,
) {
    val reduced = UiMotion.reducedMotion(this)
    val scale = if (lifted) dragLiftScale() else 1f
    val elevation = if (lifted) uiDp(UiSize.ELEVATION_DRAGGED_DP).toFloat() else 0f
    view.elevation = elevation
    if (reduced) {
        view.animate().cancel()
        view.scaleX = scale
        view.scaleY = scale
    } else {
        view.animate()
            .scaleX(scale)
            .scaleY(scale)
            .setDuration(UiMotion.QUICK_MS)
            .setInterpolator(
                if (lifted) UiMotion.inInterpolator else UiMotion.outInterpolator,
            )
            .start()
    }
}

/** Label shown on an armed combine ring (PL-6.2). */
internal fun DikcizHomeActivity.combineRingLabelFor(target: HomeWidget?): String =
    if (target is AppGroupHomeWidget && target.title.isNotBlank()) {
        getString(R.string.dikciz_drag_add_to_folder, target.title)
    } else {
        getString(R.string.dikciz_drag_new_folder)
    }

/**
 * The blocked state for editing [widget] (null = page
 * level), in adjudicated priority order.
 */
internal fun DikcizHomeActivity.dragBlockedState(
    widget: HomeWidget? = null,
): BlockedState? {
    val page = homeConfiguration?.selectedPage()
    return HomeInteractionController.blockedState(
        BlockedFlags(
            lastGoodCopy = lastGoodFallbackActive,
            safeMode = isSafeMode,
            pageLocked = page?.locked == true,
            widgetLocked = widget?.locked == true,
            dropSaving = dragState.isWidgetDropPending,
        ),
    )
}

/**
 * Blocked holds are never silent (T5): double haptic
 * pulse plus a notice naming the state, with Unlock
 * where unlocking is the way out. DropSaving is silent
 * by design.
 */
internal fun DikcizHomeActivity.showDragBlockedNotice(
    blocked: BlockedState,
    widget: HomeWidget? = null,
    // Page the PageLocked notice is about, when it is not
    // the selected page (TalkBack move-to-page target,
    // cross-page Remove source): Unlock must unlock that
    // page, not the selected one (P2.3 review).
    pageID: String? = null,
) {
    if (blocked == BlockedState.DropSaving) return
    val decor = window.decorView
    decor.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    decor.postDelayed({
        decor.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }, BLOCKED_NOTICE_SECOND_PULSE_MS)
    val message = when (blocked) {
        BlockedState.LastGoodCopy -> R.string.dikciz_drag_blocked_last_good
        BlockedState.SafeMode -> R.string.dikciz_drag_blocked_safe_mode
        BlockedState.PageLocked -> R.string.dikciz_drag_blocked_page_locked
        BlockedState.WidgetLocked -> R.string.dikciz_drag_blocked_widget_locked
        BlockedState.DropSaving -> return
    }
    val unlockLabel = when (blocked) {
        BlockedState.PageLocked, BlockedState.WidgetLocked ->
            getString(R.string.dikciz_widget_unlock)
        BlockedState.LastGoodCopy ->
            getString(R.string.dikciz_drag_blocked_details)
        else -> null
    }
    if (unlockLabel == null) {
        DikcizMessages.show(this, message, long = true)
        return
    }
    DikcizDialogs.builder(this)
        .setMessage(message)
        .setPositiveButton(unlockLabel) { _, _ ->
            when (blocked) {
                BlockedState.PageLocked -> {
                    val page = pageID?.let { id ->
                        homeConfiguration?.pages
                            ?.firstOrNull { it.id == id }
                    } ?: homeConfiguration?.selectedPage()
                    if (page != null) setPageLocked(page.id, false)
                }
                BlockedState.WidgetLocked -> {
                    if (widget != null) setWidgetLocked(widget.id, false)
                }
                else -> DikcizMessages.show(this, R.string.dikciz_last_good_read_only, long = true)
            }
        }
        .setNegativeButton(android.R.string.cancel, null)
        .show()
}

private const val BLOCKED_NOTICE_SECOND_PULSE_MS = 120L


/**
 * Top drop targets (T3c): Remove / Uninstall / App info
 * pinned at the top while an app tile or external app is
 * dragged. Widgets get Remove only. The bar is an overlay
 * in the home root; hit-testing is by raw coordinates.
 */
internal fun DikcizHomeActivity.showDragTopTargets(
    targets: List<DropTopTarget>,
) {
    hideDragTopTargets()
    if (targets.isEmpty()) return
    val root = findViewById<FrameLayout>(R.id.dikciz_home_root) ?: return
    val bar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        setPadding(
            densityPixels(12), densityPixels(8),
            densityPixels(12), densityPixels(8),
        )
        background = GradientDrawable().apply {
            cornerRadius = densityPixels(16).toFloat()
            setColor(DikcizUiStyle.BACKGROUND)
        }
        elevation = densityPixels(12).toFloat()
    }
    for (target in targets) {
        val label = when (target) {
            DropTopTarget.Remove -> R.string.dikciz_drag_target_remove
            DropTopTarget.Uninstall -> R.string.dikciz_app_action_uninstall
            DropTopTarget.AppInfo -> R.string.dikciz_app_action_app_info
        }
        val chip = TextView(this).apply {
            text = getString(label)
            contentDescription = text
            setTextColor(DikcizUiStyle.FOREGROUND)
            textSize = 15f
            gravity = Gravity.CENTER
            minHeight = densityPixels(48)
            setPadding(
                densityPixels(16), densityPixels(8),
                densityPixels(16), densityPixels(8),
            )
            tag = target
        }
        bar.addView(
            chip,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        registerAutomationView(
            when (target) {
                DropTopTarget.Remove -> SEMANTIC_DRAG_TARGET_REMOVE
                DropTopTarget.Uninstall -> SEMANTIC_DRAG_TARGET_UNINSTALL
                DropTopTarget.AppInfo -> SEMANTIC_DRAG_TARGET_APP_INFO
            },
            chip,
        )
    }
    root.addView(
        bar,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL,
        ).apply { topMargin = densityPixels(16) },
    )
    dragState.dragTopTargetsBar = bar
    dragState.dragTopTarget = null
}

internal fun DikcizHomeActivity.hideDragTopTargets() {
    val bar = dragState.dragTopTargetsBar ?: return
    (bar.parent as? ViewGroup)?.removeView(bar)
    dragState.dragTopTargetsBar = null
    dragState.dragTopTarget = null
    automationViews.remove(SEMANTIC_DRAG_TARGET_REMOVE)
    automationViews.remove(SEMANTIC_DRAG_TARGET_UNINSTALL)
    automationViews.remove(SEMANTIC_DRAG_TARGET_APP_INFO)
}

/** Updates the highlighted top target; returns it. */
internal fun DikcizHomeActivity.updateDragTopTarget(
    rawX: Float,
    rawY: Float,
): DropTopTarget? {
    val bar = dragState.dragTopTargetsBar as? LinearLayout
        ?: return null
    val location = IntArray(2)
    var hit: DropTopTarget? = null
    for (index in 0 until bar.childCount) {
        val chip = bar.getChildAt(index)
        chip.getLocationOnScreen(location)
        val inside = rawX >= location[0] &&
            rawX <= location[0] + chip.width &&
            rawY >= location[1] &&
            rawY <= location[1] + chip.height
        chip.alpha = if (inside) 1f else 0.55f
        chip.scaleX = if (inside) dragLiftScale() else 1f
        chip.scaleY = chip.scaleX
        if (inside) hit = chip.tag as? DropTopTarget
    }
    if (hit != dragState.dragTopTarget) {
        dragState.dragTopTarget = hit
        if (hit != null) {
            bar.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
    }
    return hit
}

/** Pointer cell on the selected page for raw coordinates. */
internal fun DikcizHomeActivity.dragPointerCell(
    rawX: Float,
    rawY: Float,
): Pair<Int, Int> {
    val location = IntArray(2)
    widgetContainer.getLocationOnScreen(location)
    return widgetContainer.cellAt(
        rawX.roundToInt() - location[0],
        rawY.roundToInt() - location[1],
    )
}

/** Planner view of the selected page. */
internal fun DikcizHomeActivity.dragDropPage(
    page: HomePage,
    pageIndex: Int,
    source: HomeWidget?,
): DropPage = DropPage(
    index = pageIndex,
    grid = nativeGrid(),
    locked = page.locked,
    items = page.widgets.map { widget ->
        DropPageItem(
            id = widget.id,
            cell = widget.cell,
            locked = widget.locked,
            canSwap = source != null &&
                canSwapWidgetCells(source, widget),
            canCombine = source != null &&
                groupedComponents(source, widget) != null,
            combineRefusal = source?.let {
                combineRefusalReason(it, widget)
            },
        )
    },
)

/** PL-6.5a: names a newly created folder after a common category, else "Folder". */
internal fun DikcizHomeActivity.defaultNewFolderTitle(
    components: List<String>,
): String {
    val categories = homeConfiguration?.let { DikcizCategories.effective(it) }.orEmpty()
    return org.fossify.home.dikciz.folders.FolderNaming.defaultName(
        components = components,
        categories = categories,
        fallbackTitle = getString(R.string.dikciz_folder_default_title),
    )
}

/** PL-6.5a: dissolving a folder offers Undo in the kit message bar (P-8). */
internal fun DikcizHomeActivity.notifyFolderDissolvedIfNeeded(
    previousGroup: AppGroupHomeWidget,
    before: HomeConfiguration,
) {
    if (!org.fossify.home.dikciz.folders.FolderNaming.willDissolveAfterRemoval(
            previousGroup.components.size,
        )
    ) {
        return
    }
    DikcizMessages.showUndo(
        this,
        getString(R.string.dikciz_folder_dissolved, previousGroup.title),
    ) {
        updateConfiguration { before }
    }
}

internal const val VIRTUAL_EMPTY_PAGE_INDEX = -1

/**
 * PL-6.3 four-direction clock-driven edge hover while dragging:
 * turns after 450ms then every 900ms on a clock (not finger movement),
 * glows the active edge while the clock runs, supports all 4 directions,
 * and offers one transient empty page behind the last page (created only on drop).
 */
internal fun DikcizHomeActivity.updateDragEdgeHover(
    tracker: DikcizEdgeHoverTracker,
    rawX: Float,
    rawY: Float,
    suppressTopEdge: Boolean,
) {
    val configuration = homeConfiguration ?: return
    val selected = configuration.selectedPage() ?: return
    val pending = dragState.pendingEmptyPage
    val available = DragPageNavigation.availability(
        configuration = configuration,
        currentPage = selected,
        pendingEmptyPosition = pending?.position,
        pendingAnchorPageId = pending?.anchorPageId,
    )
    val density = resources.displayMetrics.density
    val widthDp = resources.displayMetrics.widthPixels / density
    val heightDp = resources.displayMetrics.heightPixels / density
    val step = tracker.updateFourWay(
        xDp = rawX / density,
        yDp = rawY / density,
        widthDp = widthDp,
        heightDp = heightDp,
        atMs = SystemClock.elapsedRealtime(),
        available = available,
        suppressTopEdge = suppressTopEdge,
    )
    applyDragEdgeStep(tracker, step)
}

internal fun DikcizHomeActivity.clearDragEdgeHover() {
    dragState.edgeTurnRunnable?.let(mainHandler::removeCallbacks)
    dragState.edgeTurnRunnable = null
    dragState.edgeGlowView?.activeEdge = null
    dragState.homeMoveEdgeTracker?.reset()
    dragState.externalDrag?.edgeTracker?.reset()
    dragState.widgetPickerDrag?.edgeTracker?.reset()
}

private fun DikcizHomeActivity.ensureDragEdgeGlowView(): DragEdgeGlowView? {
    val existing = dragState.edgeGlowView
    if (existing != null && existing.isAttachedToWindow) {
        existing.bringToFront()
        return existing
    }
    val root = findViewById<FrameLayout>(R.id.dikciz_home_root) ?: return null
    val view = DragEdgeGlowView(this)
    root.addView(
        view,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        ),
    )
    dragState.edgeGlowView = view
    return view
}

private fun DikcizHomeActivity.applyDragEdgeStep(
    tracker: DikcizEdgeHoverTracker,
    step: EdgeClockStep,
) {
    if (step.activeEdge != null) {
        ensureDragEdgeGlowView()?.activeEdge = step.activeEdge
    } else {
        dragState.edgeGlowView?.activeEdge = null
    }
    step.turnNow?.let { direction ->
        executeDragEdgeTurn(direction)
    }
    val nextDelay = step.nextTickInMs
    if (nextDelay == null) {
        dragState.edgeTurnRunnable?.let(mainHandler::removeCallbacks)
        dragState.edgeTurnRunnable = null
        return
    }
    if (dragState.edgeTurnRunnable == null) {
        val runnable = Runnable {
            dragState.edgeTurnRunnable = null
            val activeTracker = dragState.homeMoveEdgeTracker
                ?: dragState.externalDrag?.edgeTracker
                ?: dragState.widgetPickerDrag?.edgeTracker
            if (activeTracker !== tracker) return@Runnable
            val configuration = homeConfiguration ?: return@Runnable
            val selected = configuration.selectedPage() ?: return@Runnable
            val pending = dragState.pendingEmptyPage
            val available = DragPageNavigation.availability(
                configuration = configuration,
                currentPage = selected,
                pendingEmptyPosition = pending?.position,
                pendingAnchorPageId = pending?.anchorPageId,
            )
            val tick = tracker.onClockTick(
                atMs = SystemClock.elapsedRealtime(),
                available = available,
            )
            applyDragEdgeStep(tracker, tick)
        }
        dragState.edgeTurnRunnable = runnable
        mainHandler.postDelayed(runnable, nextDelay)
    }
}

private fun DikcizHomeActivity.executeDragEdgeTurn(
    direction: DragEdgeDirection,
): Boolean {
    val configuration = homeConfiguration ?: return false
    val selected = configuration.selectedPage() ?: return false
    val pending = dragState.pendingEmptyPage
    val target = DragPageNavigation.resolveTarget(
        configuration = configuration,
        currentPage = selected,
        pendingEmptyPosition = pending?.position,
        pendingAnchorPageId = pending?.anchorPageId,
        direction = direction,
    )
    val turned = when (target) {
        is DragPageTurnTarget.ExistingPage -> {
            val wasOnPending = pending != null
            if (wasOnPending) {
                discardPendingEmptyPage(restoreRealCanvas = false)
            }
            dragState.dragPageTurnInProgress = true
            try {
                if (target.page.id == selected.id && wasOnPending) {
                    val realCanvas = cachedPageCanvases[target.page.id]
                        ?: pageHost.create(configuration, target.page)
                    pageHost.show(
                        previousCanvas = pending?.canvas ?: widgetContainer,
                        previousPage = pending?.let {
                            HomePage(it.id, "", it.position, emptyList())
                        },
                        destination = realCanvas,
                        selectedPage = target.page,
                        animate = true,
                    )
                    widgetContainer = realCanvas
                    widgetContainer.isGridGuideVisible = true
                    dragState.activeWidgetMove?.let { move ->
                        if (target.page.id == dragState.homeMoveSourcePageID) {
                            restoreDraggedViewHome(move)
                            widgetContainer.originPlaceholderCell = move.initialCell
                        }
                    }
                    true
                } else {
                    selectPage(target.page.id)
                }
            } finally {
                dragState.dragPageTurnInProgress = false
            }
        }
        is DragPageTurnTarget.OfferedEmptyPage -> {
            showPendingEmptyPage(configuration, selected, target.position, target.anchorPageId)
        }
        DragPageTurnTarget.None -> false
    }
    if (turned) {
        UiHaptics.perform(window.decorView, UiHaptic.Step)
        // Re-evaluate landing preview immediately on the destination page.
        dragState.activeWidgetMove?.let { updateWidgetMove(it) }
        dragState.externalDrag?.let { drag ->
            val details = externalDropPlanDetailed(drag, committing = false)
            drag.lastPlanDetails = details
            applyExternalDropPreview(drag, details, dragState.dragTopTarget)
        }
        dragState.widgetPickerDrag?.let { drag ->
            updateWidgetPickerDrag(drag.lastRawX, drag.lastRawY)
        }
    }
    return turned
}

private fun DikcizHomeActivity.showPendingEmptyPage(
    configuration: HomeConfiguration,
    currentPage: HomePage,
    position: PagePosition,
    anchorPageId: String,
): Boolean {
    if (dragState.pendingEmptyPage != null) return false
    val pendingId = newPageID()
    val pendingCanvas = DikcizPageGridLayout(this).apply {
        layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        grid = configuration.nativeGrid
        isGridGuideVisible = true
        visibility = View.INVISIBLE
    }
    pageHost.configureCanvas(pendingCanvas)
    val hint = TextView(this).apply {
        text = getString(R.string.dikciz_drag_empty_page_hint)
        gravity = Gravity.CENTER
        applyUiType(
            UiTypeRole.Body,
            color = UiTheme.current.onWallpaper,
        )
        layoutParams = DikcizPageGridLayout.LayoutParams(
            DikcizGridRectangle(
                column = 0,
                row = (configuration.nativeGrid.rows / 2).coerceAtLeast(0),
                columnSpan = configuration.nativeGrid.columns,
                rowSpan = 1,
            ),
        )
    }
    pendingCanvas.addView(hint)
    pageCanvasHost.addView(pendingCanvas)
    val virtualPage = HomePage(
        id = pendingId,
        title = getString(R.string.dikciz_new_page),
        position = position,
        widgets = emptyList(),
    )
    dragState.pendingEmptyPage = PendingDragPage(
        id = pendingId,
        position = position,
        anchorPageId = anchorPageId,
        canvas = pendingCanvas,
    )
    dragState.activeWidgetMove?.let { liftDraggedViewToOverlay(it) }
    pageHost.show(
        previousCanvas = widgetContainer,
        previousPage = currentPage,
        destination = pendingCanvas,
        selectedPage = virtualPage,
        animate = true,
    )
    widgetContainer = pendingCanvas
    widgetContainer.isGridGuideVisible = true
    return true
}

internal fun DikcizHomeActivity.discardPendingEmptyPage(
    restoreRealCanvas: Boolean = true,
) {
    val pending = dragState.pendingEmptyPage ?: return
    dragState.pendingEmptyPage = null
    pending.canvas.animate().cancel()
    (pending.canvas.parent as? ViewGroup)?.removeView(pending.canvas)
    if (restoreRealCanvas) {
        val configuration = homeConfiguration ?: return
        val selected = configuration.selectedPage() ?: return
        val realCanvas = cachedPageCanvases[selected.id]
            ?: pageHost.create(configuration, selected)
        pageHost.show(
            previousCanvas = pending.canvas,
            previousPage = HomePage(pending.id, "", pending.position, emptyList()),
            destination = realCanvas,
            selectedPage = selected,
            animate = false,
        )
        widgetContainer = realCanvas
    }
}

/**
 * Legacy 1D helper retained for compatibility; delegates to [updateDragEdgeHover].
 */
internal fun DikcizHomeActivity.dragEdgePageTurn(
    tracker: DikcizEdgeHoverTracker,
    rawX: Float,
    atMs: Long,
): Boolean {
    val configuration = homeConfiguration ?: return false
    val selected = configuration.selectedPage() ?: return false
    val index = configuration.pages.indexOf(selected)
    val density = resources.displayMetrics.density
    val turn = tracker.update(
        xDp = rawX / density,
        screenWidthDp = resources.displayMetrics.widthPixels / density,
        atMs = atMs,
        canTurnPrevious = index > 0,
        canTurnNext = index < configuration.pages.lastIndex,
    ) ?: return false
    val destination = configuration.pages[
        if (turn == EdgePageTurn.Next) index + 1 else index - 1
    ]
    dragState.dragPageTurnInProgress = true
    val turned = try {
        selectPage(destination.id)
    } finally {
        dragState.dragPageTurnInProgress = false
    }
    if (turned) {
        UiHaptics.perform(window.decorView, UiHaptic.Step)
    }
    return turned
}

/**
 * Begins dragging an app/shortcut in from another surface
 * (T4). The session ticket is the gate (DR-3); blocked
 * states notice and refuse (T5). The preview icon lives
 * in the home root overlay, so the source surface may
 * close (drawer) or hide (popup/dialog) mid-drag.
 */
internal fun DikcizHomeActivity.beginExternalDrag(
    application: DikcizLaunchableApp,
    surface: InteractionSurface,
    rawX: Float,
    rawY: Float,
    shortcutId: String? = null,
    shortcutLabel: String? = null,
    // Category lift (P2.3 review B2): the tile drag already
    // holds the session; transfer it instead of asking for
    // a second ticket that can never be granted. A refusal
    // before the transfer leaves the tile drag untouched.
    transferSession: Boolean = false,
    // Popup shortcut rows (P2.3 review B3): the source
    // window owns the touch stream; see ExternalDrag.
    sourceOwnsTouch: Boolean = false,
    // Stored on the drag so clearExternalDrag can restore
    // a hidden source surface on any clear path, including
    // session cancelAll where the source listener never
    // sees UP/CANCEL (P2.3 re-review popup alpha).
    onDragEnded: (Boolean) -> Unit = {},
    // PL-6.1: folder member drags through the one controller.
    sourceGroupPageId: String? = null,
    sourceGroupId: String? = null,
    owner: DragOwner = DragOwner.EXTERNAL_APP,
    // PL-6.2: exact grab offset from source bounds or view (zero centre jump).
    sourceBounds: AppAnchorBounds? = null,
    sourceView: View? = null,
): Boolean {
    if (dragState.externalDrag != null) return false
    // One top-target rule (P2.3 review): a locked selected
    // page refuses cell drops, not pickup — Uninstall/App
    // info and edge-turning to an unlocked page stay
    // available, matching the planner. Safe/last-good/
    // drop-saving still refuse pickup outright.
    dragBlockedState()?.let { blocked ->
        if (blocked != BlockedState.PageLocked) {
            if (blocked != BlockedState.DropSaving) {
                showDragBlockedNotice(blocked)
            }
            return false
        }
    }
    val drag = ExternalDrag(
        application = application,
        shortcutId = shortcutId,
        shortcutLabel = shortcutLabel,
        surface = surface,
        edgeTracker = DikcizEdgeHoverTracker(dragTuning()),
        sourceGroupPageId = sourceGroupPageId,
        sourceGroupId = sourceGroupId,
    )
    val sessionBegun = if (transferSession) {
        transferDragSession(
            owner,
            application.targetKey().serializedKey(),
        ) { cancelExternalDrag() }
    } else {
        beginDragSession(
            owner,
            application.targetKey().serializedKey(),
        ) { cancelExternalDrag() }
    }
    if (!sessionBegun) {
        return false
    }
    // An external drag beginning (e.g. HTML cell) clears
    // any whole-widget hold candidate for the widget
    // underneath, restoring its scale (P2.3 review B4);
    // otherwise the candidate outlived the drag and left
    // the widget lifted.
    clearWholeWidgetHold()
    drag.sourceOwnsTouch = sourceOwnsTouch
    drag.onDragEnded = onDragEnded
    drag.originRawX = rawX
    drag.originRawY = rawY
    dragState.externalDrag = drag
    val root = findViewById<FrameLayout>(R.id.dikciz_home_root)
    // PL-3.2 dragged icon: same pipeline, work mark
    // included, never a main-thread decode.
    val size = uiDp(UiSize.ICON_LARGE_DP)
    val icon: Drawable = appIconCache.icon(
        application.targetKey(), size,
    )
    val resolvedBounds = sourceBounds ?: sourceView?.takeIf {
        it.width > 0 && it.height > 0
    }?.let { sv ->
        val loc = IntArray(2)
        sv.getLocationOnScreen(loc)
        AppAnchorBounds(
            left = loc[0].toFloat(),
            top = loc[1].toFloat(),
            right = (loc[0] + sv.width).toFloat(),
            bottom = (loc[1] + sv.height).toFloat(),
        )
    }
    if (resolvedBounds != null) {
        val grab = DragGrabGeometry.compute(
            fingerRawX = rawX,
            fingerRawY = rawY,
            sourceLeftPx = resolvedBounds.left,
            sourceTopPx = resolvedBounds.top,
            sourceWidthPx = resolvedBounds.right - resolvedBounds.left,
            sourceHeightPx = resolvedBounds.bottom - resolvedBounds.top,
            previewWidthPx = size.toFloat(),
            previewHeightPx = size.toFloat(),
        )
        drag.grabOffsetX = grab.xPx
        drag.grabOffsetY = grab.yPx
        drag.hasCustomGrabOffset = true
    } else {
        drag.grabOffsetX = size / 2f
        drag.grabOffsetY = size / 2f
        drag.hasCustomGrabOffset = true
    }
    if (root != null) {
        val preview = ImageView(this).apply {
            setImageDrawable(icon)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = application.label
        }
        root.addView(
            preview,
            FrameLayout.LayoutParams(size, size),
        )
        drag.preview = preview
        animateDragLift(preview, lifted = true)
    }
    widgetContainer.isGridGuideVisible = true
    showDragTopTargets(
        dragTopTargetsFor(
            application,
            includeRemove = sourceGroupId != null,
        ),
    )
    UiHaptics.perform(window.decorView, UiHaptic.DragBegins)
    updateExternalDrag(rawX, rawY)
    return true
}

internal fun DikcizHomeActivity.updateExternalDrag(
    rawX: Float,
    rawY: Float,
) {
    val drag = dragState.externalDrag ?: return
    drag.lastRawX = rawX
    drag.lastRawY = rawY
    val root = findViewById<FrameLayout>(R.id.dikciz_home_root)
    if (root != null) {
        val location = IntArray(2)
        root.getLocationOnScreen(location)
        drag.preview?.let { preview ->
            val offsetX = if (drag.hasCustomGrabOffset) {
                drag.grabOffsetX
            } else {
                preview.width / 2f
            }
            val offsetY = if (drag.hasCustomGrabOffset) {
                drag.grabOffsetY
            } else {
                preview.height / 2f
            }
            preview.translationX = rawX - location[0] - offsetX
            preview.translationY = rawY - location[1] - offsetY
        }
    }
    val topTarget = updateDragTopTarget(rawX, rawY)
    updateDragEdgeHover(
        tracker = drag.edgeTracker,
        rawX = rawX,
        rawY = rawY,
        suppressTopEdge = topTarget != null,
    )
    val details = externalDropPlanDetailed(drag, committing = false)
    drag.lastPlanDetails = details
    applyExternalDropPreview(drag, details, topTarget)
}

private fun DikcizHomeActivity.clearExternalCombineRing(drag: ExternalDrag) {
    drag.combineHoverRunnable?.let(mainHandler::removeCallbacks)
    drag.combineHoverRunnable = null
    drag.combineRingAnimator?.cancel()
    drag.combineRingAnimator = null
    drag.combineArmedTargetID = null
}

private fun DikcizHomeActivity.applyExternalDropPreview(
    drag: ExternalDrag,
    details: DropPlanDetails,
    topTarget: DropTopTarget?,
) {
    if (topTarget != null) {
        clearExternalCombineRing(drag)
        widgetContainer.dropPreview = null
        return
    }
    when (val plan = details.plan) {
        is DropPlan.MoveToCell -> {
            clearExternalCombineRing(drag)
            widgetContainer.dropPreview = GridDropPreview.Fits(plan.cell)
        }
        is DropPlan.CombinePending -> {
            val target = homeConfiguration?.selectedPage()?.findWidget(plan.targetId)
            if (target == null) {
                clearExternalCombineRing(drag)
                widgetContainer.dropPreview = null
                return
            }
            if (drag.combineRingAnimator == null && drag.combineArmedTargetID != target.id) {
                val duration = dragTuning().combineHoverMs
                val reduced = UiMotion.reducedMotion(this)
                if (reduced) {
                    widgetContainer.dropPreview = GridDropPreview.FolderRing(
                        cell = target.cell,
                        progress = 0.5f,
                        armed = false,
                    )
                } else {
                    val animator = ValueAnimator.ofFloat(0f, 1f).apply {
                        this.duration = duration
                        addUpdateListener { anim ->
                            if (dragState.externalDrag === drag &&
                                drag.combineTargetID == target.id
                            ) {
                                widgetContainer.dropPreview = GridDropPreview.FolderRing(
                                    cell = target.cell,
                                    progress = anim.animatedValue as Float,
                                    armed = false,
                                )
                            }
                        }
                        start()
                    }
                    drag.combineRingAnimator = animator
                }
                val arm = Runnable {
                    if (dragState.externalDrag === drag &&
                        drag.combineTargetID == target.id
                    ) {
                        drag.combineArmedTargetID = target.id
                        UiHaptics.perform(window.decorView, UiHaptic.Step)
                        widgetContainer.dropPreview = GridDropPreview.FolderRing(
                            cell = target.cell,
                            progress = 1f,
                            armed = true,
                            label = combineRingLabelFor(target),
                        )
                    }
                }
                drag.combineHoverRunnable = arm
                mainHandler.postDelayed(arm, plan.remainingMs.coerceAtLeast(0L))
            }
        }
        is DropPlan.CombineWith -> {
            val target = homeConfiguration?.selectedPage()?.findWidget(plan.targetId)
            if (target != null) {
                if (drag.combineArmedTargetID != target.id) {
                    drag.combineArmedTargetID = target.id
                    drag.combineRingAnimator?.cancel()
                    drag.combineRingAnimator = null
                    UiHaptics.perform(window.decorView, UiHaptic.Step)
                }
                widgetContainer.dropPreview = GridDropPreview.FolderRing(
                    cell = target.cell,
                    progress = 1f,
                    armed = true,
                    label = combineRingLabelFor(target),
                )
            } else {
                widgetContainer.dropPreview = null
            }
        }
        is DropPlan.Rejected -> {
            clearExternalCombineRing(drag)
            widgetContainer.dropPreview = details.candidateCell?.let(GridDropPreview::NoFit)
        }
        is DropPlan.NoOpOrigin -> {
            clearExternalCombineRing(drag)
            widgetContainer.dropPreview = details.candidateCell?.let(GridDropPreview::Fits)
        }
        is DropPlan.SwapWith, is DropPlan.TopTarget -> {
            clearExternalCombineRing(drag)
            widgetContainer.dropPreview = null
        }
    }
}

/** Planner decision for the external drag right now. */
internal fun DikcizHomeActivity.externalDropPlan(
    drag: ExternalDrag,
    committing: Boolean,
): DropPlan = externalDropPlanDetailed(drag, committing).plan

internal fun DikcizHomeActivity.externalDropPlanDetailed(
    drag: ExternalDrag,
    committing: Boolean,
): DropPlanDetails {
    val span = DikcizWidgetSpans.app(nativeGrid())
    val configuration = homeConfiguration
        ?: return DropPlanDetails(
            plan = DropPlan.Rejected(DropRejection.OutOfBounds),
            requiredSpan = span,
        )
    val pendingEmpty = dragState.pendingEmptyPage
    val page = configuration.selectedPage()
        ?: return DropPlanDetails(
            plan = DropPlan.Rejected(DropRejection.OutOfBounds),
            requiredSpan = span,
        )
    val dropPage = if (pendingEmpty != null) {
        DropPage(
            index = VIRTUAL_EMPTY_PAGE_INDEX,
            grid = nativeGrid(),
            items = emptyList(),
            locked = false,
        )
    } else {
        val pageIndex = configuration.pages.indexOf(page)
        val source = externalSourceWidget(drag, span)
        dragDropPage(page, pageIndex, source)
    }
    val (column, row) = dragPointerCell(drag.lastRawX, drag.lastRawY)
    val pointerWidget = if (pendingEmpty != null) {
        null
    } else {
        page.widgets.firstOrNull { widget ->
            widget.cell.containsCell(column, row)
        }
    }
    val now = SystemClock.elapsedRealtime()
    if (pointerWidget?.id != drag.combineTargetID) {
        drag.combineTargetID = pointerWidget?.id
        drag.combineHoverSinceMs = now
    }
    return DikcizDropPlanner.planDetailed(
        DropRequest(
            dragged = DraggedDropItem(
                id = null,
                span = span,
                userSerial = drag.application.userSerialNumber,
            ),
            page = dropPage,
            pointerColumn = column,
            pointerRow = row,
            grabColumnOffset = span.columnSpan / 2,
            grabRowOffset = 0,
            topTarget = dragState.dragTopTarget,
            // PageLocked is carried by DropPage.locked: the
            // planner refuses the cell drop but allows the
            // top target. Passing it as blocked too would
            // defeat the top target (P2.3 review).
            blocked = dragBlockedState()
                ?.takeIf { it != BlockedState.PageLocked },
            combineHoverMs = now - drag.combineHoverSinceMs,
            committing = committing,
        ),
        dragTuning(),
    )
}

/** Pseudo tile for combine eligibility; never saved. */
internal fun DikcizHomeActivity.externalSourceWidget(
    drag: ExternalDrag,
    span: DikcizGridSpan,
): AppHomeWidget = AppHomeWidget(
    id = "external-drag-source",
    title = drag.shortcutLabel ?: drag.application.label,
    component = drag.application.targetKey().serializedKey(),
    shortcutId = drag.shortcutId,
    enabled = true,
    cell = span.boundedBy(nativeGrid()).atOrigin(),
)

/**
 * Finger up on an external drag: execute the planner's
 * decision as exactly one save (DR-2), or nothing with
 * a reason (DR-1).
 */
internal fun DikcizHomeActivity.finishExternalDrag() {
    val drag = dragState.externalDrag ?: return
    val pendingEmpty = dragState.pendingEmptyPage
    val details = externalDropPlanDetailed(drag, committing = true)
    val plan = details.plan
    val sourceGroupId = drag.sourceGroupId
    val sourceGroupPageId = drag.sourceGroupPageId
    val rejected = plan is DropPlan.Rejected ||
        plan is DropPlan.CombinePending ||
        plan is DropPlan.SwapWith ||
        plan is DropPlan.NoOpOrigin
    clearExternalDrag(animateReturn = rejected, restorePendingCanvas = plan !is DropPlan.MoveToCell || pendingEmpty == null)
    when (plan) {
        is DropPlan.MoveToCell -> {
            val moved = if (pendingEmpty != null && plan.pageIndex == VIRTUAL_EMPTY_PAGE_INDEX) {
                insertExternalOrGroupMemberOnNewPage(
                    drag = drag,
                    pending = pendingEmpty,
                    cell = plan.cell,
                )
            } else {
                val page = homeConfiguration?.pages?.getOrNull(plan.pageIndex)
                if (page == null) {
                    false
                } else if (sourceGroupId != null && sourceGroupPageId != null) {
                    moveAppGroupMemberToPage(
                        pageID = sourceGroupPageId,
                        groupID = sourceGroupId,
                        application = drag.application,
                        cell = plan.cell,
                        targetPageID = page.id,
                    )
                } else {
                    insertExternalTileAtCell(drag, page.id, plan.cell)
                }
            }
            if (moved) {
                UiHaptics.perform(window.decorView, UiHaptic.Done)
            } else {
                if (pendingEmpty != null) renderConfiguration()
                showDropRejection(details)
            }
        }
        is DropPlan.CombineWith -> {
            val page = homeConfiguration?.selectedPage()
            val combined = if (page != null &&
                sourceGroupId != null && sourceGroupPageId != null
            ) {
                combineAppGroupMember(
                    sourcePageID = sourceGroupPageId,
                    groupID = sourceGroupId,
                    application = drag.application,
                    targetPageID = page.id,
                    targetWidgetID = plan.targetId,
                )
            } else {
                combineExternalTile(drag, plan.targetId)
            }
            if (combined) {
                UiHaptics.perform(window.decorView, UiHaptic.Done)
            } else {
                showDropRejection(details)
            }
        }
        is DropPlan.TopTarget -> when (plan.target) {
            DropTopTarget.Uninstall ->
                beginAppAction(drag.application, DikcizAppActionType.Uninstall)
            DropTopTarget.AppInfo ->
                beginAppAction(drag.application, DikcizAppActionType.AppInfo)
            DropTopTarget.Remove -> {
                if (sourceGroupId != null && sourceGroupPageId != null) {
                    val sourceGroup = homeConfiguration?.pages
                        ?.firstOrNull { it.id == sourceGroupPageId }
                        ?.findWidget(sourceGroupId) as? AppGroupHomeWidget
                    val stored = sourceGroup?.components?.firstOrNull {
                        android.content.ComponentName.unflattenFromString(it) ==
                            drag.application.component
                    }
                    if (sourceGroup != null && stored != null) {
                        confirmAppGroupMemberRemoval(
                            sourceGroup, drag.application.label, stored,
                        )
                    }
                }
            }
        }
        is DropPlan.Rejected -> showDropRejection(details)
        is DropPlan.CombinePending -> showDropRejection(details)
        is DropPlan.SwapWith, DropPlan.NoOpOrigin -> showDropRejection(details)
    }
    endDragSession()
}

internal fun DikcizHomeActivity.cancelExternalDrag() {
    if (dragState.externalDrag == null) return
    clearExternalDrag(animateReturn = true)
    endDragSession()
}

internal fun DikcizHomeActivity.clearExternalDrag(
    animateReturn: Boolean = false,
    restorePendingCanvas: Boolean = true,
) {
    val drag = dragState.externalDrag ?: return
    dragState.externalDrag = null
    clearExternalCombineRing(drag)
    clearDragEdgeHover()
    discardPendingEmptyPage(restoreRealCanvas = restorePendingCanvas)
    val preview = drag.preview
    drag.preview = null
    if (preview != null) {
        val root = findViewById<FrameLayout>(R.id.dikciz_home_root)
        val reduced = UiMotion.reducedMotion(this)
        if (animateReturn && !reduced && root != null && preview.isAttachedToWindow) {
            val location = IntArray(2)
            root.getLocationOnScreen(location)
            val offsetX = if (drag.hasCustomGrabOffset) drag.grabOffsetX else preview.width / 2f
            val offsetY = if (drag.hasCustomGrabOffset) drag.grabOffsetY else preview.height / 2f
            val targetX = drag.originRawX - location[0] - offsetX
            val targetY = drag.originRawY - location[1] - offsetY
            preview.animate()
                .translationX(targetX)
                .translationY(targetY)
                .scaleX(1f)
                .scaleY(1f)
                .alpha(0f)
                .setDuration(UiMotion.OUT_MS)
                .setInterpolator(UiMotion.moveInterpolator)
                .withEndAction {
                    (preview.parent as? ViewGroup)?.removeView(preview)
                }
                .start()
        } else {
            preview.animate().cancel()
            (preview.parent as? ViewGroup)?.removeView(preview)
        }
    }
    widgetContainer.isGridGuideVisible = false
    widgetContainer.dropPreview = null
    hideDragTopTargets()
    // Restore a source surface hidden for this drag
    // (popup alpha) on every clear path: drop, touch
    // cancel, detach, and session cancelAll
    // (Home-while-home, screen-off/onStop, page change)
    // where the source listener never runs its own
    // ended callback (P2.3 re-review). Always `false`:
    // restore is idempotent and must never dismiss a
    // popup that may already have been replaced; the
    // drop dismissal remains the source listener's
    // onDragEnded(true) after UP is handled.
    drag.onDragEnded(false)
}

/** PL-6.2: rejection message naming required cell size / size mismatch. */
internal fun DikcizHomeActivity.showDropRejection(details: DropPlanDetails) {
    val rejected = details.plan as? DropPlan.Rejected
    if (rejected?.blocked != null) {
        showDragBlockedNotice(rejected.blocked)
        return
    }
    UiHaptics.perform(window.decorView, UiHaptic.Refused)
    details.combineRefusal?.let { refusal ->
        val text = when (refusal) {
            CombineRefusal.AlreadyInFolder ->
                getString(R.string.dikciz_folder_already_in)
            CombineRefusal.FolderFull ->
                getString(R.string.dikciz_folder_full, AppGroupLimits.MAXIMUM_COMPONENTS)
            CombineRefusal.ShortcutCannotCombine ->
                getString(R.string.dikciz_folder_shortcut_stays)
        }
        DikcizMessages.show(this, text, long = true)
        return
    }
    val reason = rejected?.reason ?: DropRejection.Collision
    when (reason) {
        DropRejection.Blocked ->
            DikcizMessages.show(this, R.string.dikciz_drag_blocked_safe_mode, long = true)
        DropRejection.PageLocked ->
            DikcizMessages.show(this, R.string.dikciz_drag_blocked_page_locked, long = true)
        DropRejection.OutOfBounds ->
            DikcizMessages.show(this, R.string.dikciz_drag_rejected_out_of_bounds, long = true)
        DropRejection.Collision, DropRejection.PageFull -> {
            val span = details.requiredSpan
            val conflict = details.conflictingSpan
            val text = if (conflict != null && conflict != span) {
                getString(
                    R.string.dikciz_drag_rejected_size_mismatch,
                    span.columnSpan,
                    span.rowSpan,
                )
            } else {
                getString(
                    R.string.dikciz_drag_rejected_needs_cells,
                    span.columnSpan,
                    span.rowSpan,
                )
            }
            DikcizMessages.show(this, text, long = true)
        }
    }
}

/** Why a drop changed nothing, said out loud (T3c/T5). */
internal fun DikcizHomeActivity.showDropRejection(
    reason: DropRejection,
    blocked: BlockedState?,
) {
    if (blocked != null) {
        showDragBlockedNotice(blocked)
        return
    }
    UiHaptics.perform(window.decorView, UiHaptic.Refused)
    val message = when (reason) {
        DropRejection.Blocked -> R.string.dikciz_drag_blocked_safe_mode
        DropRejection.PageLocked -> R.string.dikciz_drag_blocked_page_locked
        DropRejection.OutOfBounds -> R.string.dikciz_drag_rejected_out_of_bounds
        DropRejection.Collision -> R.string.dikciz_drag_rejected_collision
        DropRejection.PageFull -> R.string.dikciz_drag_rejected_page_full
    }
    DikcizMessages.show(this, message, long = true)
}

/**
 * Inserts the dragged app/shortcut tile at an exact cell
 * on [pageID] as one save. Work-profile serial is kept
 * in the component key (DR-6). Shortcut tiles are
 * Android-pinned first, as in addShortcutTile.
 */
internal fun DikcizHomeActivity.insertExternalTileAtCell(
    drag: ExternalDrag,
    pageID: String,
    cell: DikcizGridRectangle,
): Boolean {
    val configuration = homeConfiguration ?: return false
    if (layoutMutationBlocked(pageID)) return false
    if (drag.shortcutId != null) {
        pinShortcutForTile(
            drag.application, drag.shortcutId,
        )
    }
    val title = (drag.shortcutLabel ?: drag.application.label)
        .take(configuration.limits.maxTitleCharacters).trim()
        .ifEmpty { drag.application.label }
    val widgetID = newWidgetIDOrShowError(title) ?: return false
    val tile = AppHomeWidget(
        id = widgetID,
        title = title,
        component = drag.application.targetKey().serializedKey(),
        shortcutId = drag.shortcutId,
        displayStyle = AppWidgetDisplayStyle.IconWithLabel,
        enabled = true,
        cell = cell,
    )
    // Revalidate inside the save transform against the
    // freshly loaded configuration (P2.3 review): a page
    // locked or filled mid-drag refuses with no layout
    // change and no spurious undo step — returning the
    // current configuration unchanged writes without a
    // journal entry — and the caller shows the rejection.
    var applied = false
    val saved = updateConfiguration { current ->
        val page = current.pages.firstOrNull { it.id == pageID }
        if (page == null || page.locked ||
            page.widgets.any { it.cell.overlaps(cell) } ||
            page.widgets.size >=
            current.limits.maxWidgetsPerPage
        ) {
            current
        } else {
            applied = true
            current.replacePage(pageID) { currentPage ->
                currentPage.copy(
                    widgets = currentPage.widgets + tile,
                )
            }.copy(selectedPageID = pageID)
        }
    }
    return saved && applied
}

/**
 * PL-6.3: drops an external app or folder member onto the offered empty page
 * behind the last page, creating that page + placing the item in ONE save (DR-2).
 */
internal fun DikcizHomeActivity.insertExternalOrGroupMemberOnNewPage(
    drag: ExternalDrag,
    pending: PendingDragPage,
    cell: DikcizGridRectangle,
): Boolean {
    val configuration = homeConfiguration ?: return false
    if (isSafeMode || lastGoodFallbackActive) return false
    if (drag.shortcutId != null) {
        pinShortcutForTile(drag.application, drag.shortcutId)
    }
    val title = (drag.shortcutLabel ?: drag.application.label)
        .take(configuration.limits.maxTitleCharacters).trim()
        .ifEmpty { drag.application.label }
    val widgetID = newWidgetIDOrShowError(title) ?: return false
    val pageTitle = getString(R.string.dikciz_new_page)
    val sourceGroupId = drag.sourceGroupId
    val sourceGroupPageId = drag.sourceGroupPageId
    val before = configuration
    val previousSourceGroup = if (sourceGroupId != null && sourceGroupPageId != null) {
        configuration.pages.firstOrNull { it.id == sourceGroupPageId }
            ?.findWidget(sourceGroupId) as? AppGroupHomeWidget
    } else {
        null
    }
    var applied = false
    val saved = updateConfiguration { current ->
        val withNewPage = org.fossify.home.dikciz.home.PageOverviewModel.createPageAt(
            configuration = current,
            column = pending.position.column,
            row = pending.position.row,
            id = pending.id,
            title = pageTitle,
        ) ?: return@updateConfiguration current
        val tile = AppHomeWidget(
            id = widgetID,
            title = title,
            component = drag.application.targetKey().serializedKey(),
            shortcutId = drag.shortcutId,
            displayStyle = AppWidgetDisplayStyle.IconWithLabel,
            enabled = true,
            cell = cell,
        )
        if (sourceGroupId != null && sourceGroupPageId != null) {
            val sourcePage = withNewPage.pages.firstOrNull { it.id == sourceGroupPageId && !it.locked }
            val group = sourcePage?.findWidget(sourceGroupId) as? AppGroupHomeWidget
            val component = group?.components?.firstOrNull {
                android.content.ComponentName.unflattenFromString(it) == drag.application.component
            }
            if (sourcePage == null || group == null || group.locked || component == null) {
                return@updateConfiguration current
            }
            applied = true
            val remainingSource = sourcePage.withoutAppGroupMember(
                sourceGroupId,
                component,
                appGroupSurvivorTitle(group, component, current.limits.maxTitleCharacters),
            )
            withNewPage
                .replacePage(sourceGroupPageId) { remainingSource }
                .replacePage(pending.id) { created -> created.copy(widgets = listOf(tile)) }
                .copy(selectedPageID = pending.id)
        } else {
            applied = true
            withNewPage
                .replacePage(pending.id) { created -> created.copy(widgets = listOf(tile)) }
                .copy(selectedPageID = pending.id)
        }
    }
    if (saved && applied && previousSourceGroup != null) {
        notifyFolderDissolvedIfNeeded(previousSourceGroup, before)
    }
    return saved && applied
}

/**
 * PL-6.3: drops a dragged home item onto the offered empty page behind the
 * last page, creating that page + moving the item in ONE save = ONE Undo step (DR-2).
 */
internal fun DikcizHomeActivity.finishWidgetMoveToPendingEmptyPage(
    activeMove: ActiveWidgetMove,
    sourcePage: HomePage,
    source: HomeWidget,
    pending: PendingDragPage,
    topTarget: DropTopTarget?,
) {
    if (topTarget != null) {
        discardPendingEmptyPage(restoreRealCanvas = true)
        finishWidgetMoveAcrossPages(activeMove, sourcePage, sourcePage, source, topTarget)
        return
    }
    val blocked = dragBlockedState(source)
    if (blocked != null || sourcePage.locked || source.locked) {
        discardPendingEmptyPage(restoreRealCanvas = true)
        resetWidgetMovePreview(activeMove)
        dragState.activeWidgetMove = null
        endHomeMoveSession()
        showDropRejection(DropRejection.PageLocked, blocked ?: BlockedState.PageLocked)
        renderConfiguration()
        return
    }
    if (activeMove.targetFailure != null) {
        val details = activeMove.lastPlanDetails
        discardPendingEmptyPage(restoreRealCanvas = true)
        resetWidgetMovePreview(activeMove)
        dragState.activeWidgetMove = null
        endHomeMoveSession()
        if (details != null) {
            showDropRejection(details)
        } else {
            activeMove.targetFailure?.let { showGridFailureMessage(it) }
        }
        renderConfiguration()
        return
    }
    val targetCell = activeMove.targetCell
    val pageTitle = getString(R.string.dikciz_new_page)
    resetWidgetMovePreview(activeMove)
    dragState.activeWidgetMove = null
    discardPendingEmptyPage(restoreRealCanvas = false)
    UiHaptics.perform(window.decorView, UiHaptic.Done)
    dragState.isWidgetDropPending = true
    dragState.homeMoveTicket?.let(dragState.session::commitStarted)
    configurationPollExecutor.execute {
        val result = runCatching {
            homeConfigStore.withConfigurationLock {
                val current = homeConfigStore.loadOrCreate()
                val currentSourcePage = current.pages.firstOrNull { it.id == sourcePage.id }
                    ?: throw HomeConfigException(getString(R.string.dikciz_drag_page_gone))
                val currentSource = currentSourcePage.findWidget(source.id)
                    ?: throw HomeConfigException(getString(R.string.dikciz_drag_item_gone))
                if (currentSourcePage.locked || currentSource.locked ||
                    currentSource.cell != activeMove.initialCell
                ) {
                    throw HomeConfigException(getString(R.string.dikciz_drag_item_changed))
                }
                val withNewPage = org.fossify.home.dikciz.home.PageOverviewModel.createPageAt(
                    configuration = current,
                    column = pending.position.column,
                    row = pending.position.row,
                    id = pending.id,
                    title = pageTitle,
                ) ?: throw HomeConfigException("Maximum number of pages reached")
                val updated = withNewPage
                    .replacePage(sourcePage.id) { page ->
                        page.copy(widgets = page.widgets.filterNot { it.id == source.id })
                    }
                    .replacePage(pending.id) { created ->
                        created.copy(widgets = listOf(currentSource.withCell(targetCell)))
                    }
                    .copy(selectedPageID = pending.id)
                homeConfigStore.save(
                    updated,
                    DikcizUndoContext.fromActor(
                        DikcizActor.ownerUi("widgetMove"),
                        "widgetMove",
                    ),
                    knownBefore = current,
                )
                updated
            }
        }
        mainHandler.post {
            dragState.isWidgetDropPending = false
            endHomeMoveSession()
            if (isDestroyed || isFinishing) return@post
            result.fold(
                onSuccess = { updated ->
                    homeConfiguration = updated
                    syncAutomationService(updated)
                    renderConfiguration()
                },
                onFailure = { exception ->
                    UiHaptics.perform(window.decorView, UiHaptic.Refused)
                    DikcizMessages.show(
                        this,
                        DikcizUserErrors.message(resources, exception, resources.getString(R.string.dikciz_move_widget_failed)),
                        long = true,
                    )
                    renderConfiguration()
                },
            )
        }
    }
}

/** Merges the dragged app into an existing tile/group. */
internal fun DikcizHomeActivity.combineExternalTile(
    drag: ExternalDrag,
    targetID: String,
): Boolean {
    val configuration = homeConfiguration ?: return false
    val page = configuration.selectedPage() ?: return false
    val target = page.findWidget(targetID) ?: return false
    if (layoutMutationBlocked(page.id)) return false
    val span = DikcizWidgetSpans.app(nativeGrid())
    val source = externalSourceWidget(drag, span)
    val components = groupedComponents(source, target) ?: return false
    val createdNewFolder = target !is AppGroupHomeWidget
    val groupTitle = if (target is AppGroupHomeWidget) {
        target.title
    } else {
        defaultNewFolderTitle(components)
    }
    val groupID = if (target is AppGroupHomeWidget) {
        target.id
    } else {
        newWidgetIDOrShowError(groupTitle) ?: return false
    }
    // One save: add the source tile, then combine it away.
    // withCombinedAppGroup removes the source and keeps
    // the target cell, so the net layout is one group.
    val sourceTile = source.copy(
        id = newWidgetIDOrShowError(source.title) ?: return false,
        cell = target.cell,
    )
    // Revalidate target identity/lock inside the save
    // transform (P2.3 review): a target removed or locked
    // mid-drag refuses instead of leaving the source tile
    // added at the target cell.
    var applied = false
    val saved = updateConfiguration { current ->
        val currentPage = current.pages
            .firstOrNull { it.id == page.id }
        val currentTarget = currentPage?.findWidget(targetID)
        if (currentPage == null || currentPage.locked ||
            currentTarget == null || currentTarget.locked ||
            currentTarget != target
        ) {
            current
        } else {
            applied = true
            current.replacePage(page.id) { pageToUpdate ->
                val withSource = pageToUpdate.copy(
                    widgets = pageToUpdate.widgets + sourceTile,
                )
                withSource.withCombinedAppGroup(
                    sourceTile.id, targetID, groupID,
                    groupTitle, components,
                )
            }
        }
    }
    if (saved && applied && createdNewFolder) {
        val created = homeConfiguration?.pages?.firstOrNull { it.id == page.id }
            ?.findWidget(groupID) as? AppGroupHomeWidget
        if (created != null) {
            showAppGroupContents(created, startRenaming = true)
        }
    }
    return saved && applied
}

/**
 * Hold+move drag source for drawer/dock/Frequent/
 * shortcut rows (T4): tap launches, hold+release opens
 * the app popup, hold+move picks the app up and the
 * activity owns the touch from there (dispatch routes
 * MOVE/UP to the external drag, so the source may close
 * or recycle). TalkBack gets the same outcome as a named
 * "Add to Home" action (DR-4).
 */
// Tap is replicated in onTap and TalkBack gets named
// actions; performClick would double-launch.
@SuppressLint("ClickableViewAccessibility")
internal fun DikcizHomeActivity.installExternalDragSource(
    view: View,
    application: DikcizLaunchableApp,
    surface: InteractionSurface,
    shortcutId: String? = null,
    shortcutLabel: String? = null,
    onTap: () -> Unit,
    /**
     * Hold timeout reached while the finger is still
     * down: open the menu inert (PL-2.2). Moving past
     * slop closes it and drags; lifting keeps it and
     * makes it tappable via [onHoldLift].
     */
    onHold: () -> Unit,
    onHoldLift: () -> Unit = {
        appActionSheetController?.setFingerDown(false)
    },
    onHoldCancel: () -> Unit = {
        appActionSheetController?.dismissAll(restoreFocus = false)
    },
    onDragStarted: () -> Unit = {},
    // Popup-window sources (P2.3 review B3): this listener
    // owns the whole stream; the host hides (never
    // dismisses) its window in onDragStarted and dismisses
    // it in onDragEnded, after UP/CANCEL has been handled
    // here. Dismissing mid-stream synthesizes ACTION_CANCEL
    // and kills the drag the moment it starts.
    ownsTouchStream: Boolean = false,
    onDragEnded: (Boolean) -> Unit = {},
) {
    // Owns its hold gesture: no whole-widget candidate
    // underneath it (P2.3 review B4).
    dragState.externalDragSourceViews += view
    DikcizAccessibilityActions.installActions(
        view,
        listOf(
            LauncherAccessibilityActions.APP_ACTIONS_LABEL to {
                // TalkBack named action: no finger is down,
                // so the menu is tappable at once (P-6).
                onHold()
                onHoldLift()
                true
            },
            getString(R.string.dikciz_drag_add_to_home) to {
                addExternalTileToHome(
                    application, shortcutId, shortcutLabel,
                )
            },
        ),
    )
    var downRawX = 0f
    var downRawY = 0f
    var held = false
    var dragging = false
    var cancelled = false
    var holdRunnable: Runnable? = null
    fun clearHold() {
        holdRunnable?.let(mainHandler::removeCallbacks)
        holdRunnable = null
    }
    view.setOnTouchListener { _, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                held = false
                dragging = false
                cancelled = false
                clearHold()
                val runnable = Runnable {
                    held = true
                    // Hold reached: paging/scroll parents may
                    // no longer steal the hold+move pickup
                    // (P2.3 review). Before the hold, drift
                    // still belongs to scroll/paging.
                    view.parent
                        ?.requestDisallowInterceptTouchEvent(true)
                    view.performHapticFeedback(
                        HapticFeedbackConstants.LONG_PRESS,
                    )
                    val lift = dragLiftScale()
                    view.scaleX = lift
                    view.scaleY = lift
                    onHold()
                }
                holdRunnable = runnable
                mainHandler.postDelayed(
                    runnable, dragTuning().holdTimeoutMs,
                )
                true
            }
            MotionEvent.ACTION_MOVE -> {
                if (cancelled) return@setOnTouchListener false
                if (dragging) {
                    updateExternalDrag(event.rawX, event.rawY)
                    return@setOnTouchListener true
                }
                val slop = dragTuning().touchSlopPx
                val moved = abs(event.rawX - downRawX) > slop ||
                    abs(event.rawY - downRawY) > slop
                if (!moved) return@setOnTouchListener true
                if (!held) {
                    // Drift before hold: scroll/paging owns it.
                    clearHold()
                    cancelled = true
                    view.scaleX = 1f
                    view.scaleY = 1f
                    return@setOnTouchListener false
                }
                if (beginExternalDrag(
                        application, surface,
                        event.rawX, event.rawY,
                        shortcutId, shortcutLabel,
                        sourceOwnsTouch = ownsTouchStream,
                        onDragEnded = onDragEnded,
                        sourceView = view,
                    )
                ) {
                    dragging = true
                    view.scaleX = 1f
                    view.scaleY = 1f
                    if (!ownsTouchStream) {
                        appActionSheetController
                            ?.dismissForDrag()
                    }
                    onDragStarted()
                    true
                } else {
                    cancelled = true
                    view.scaleX = 1f
                    view.scaleY = 1f
                    onHoldCancel()
                    false
                }
            }
            MotionEvent.ACTION_UP -> {
                clearHold()
                view.parent
                    ?.requestDisallowInterceptTouchEvent(false)
                view.scaleX = 1f
                view.scaleY = 1f
                when {
                    dragging -> {
                        dragging = false
                        finishExternalDrag()
                        onDragEnded(true)
                        true
                    }
                    cancelled -> false
                    held -> {
                        // Menu already open from the hold;
                        // the lift only makes it tappable.
                        onHoldLift()
                        true
                    }
                    else -> {
                        // A finger never reaches performClick here, so the opening origin is set here too.
                        DikcizOpeningOrigin.from(view) { onTap() }
                        true
                    }
                }
            }
            MotionEvent.ACTION_CANCEL,
            MotionEvent.ACTION_POINTER_DOWN,
            -> {
                clearHold()
                view.parent
                    ?.requestDisallowInterceptTouchEvent(false)
                view.scaleX = 1f
                view.scaleY = 1f
                if (dragging) {
                    dragging = false
                    cancelExternalDrag()
                    onDragEnded(false)
                } else if (held) {
                    // Second finger / call interruption:
                    // menu closes, layout untouched.
                    onHoldCancel()
                }
                cancelled = true
                true
            }
            else -> false
        }
    }
    if (ownsTouchStream) {
        // Window-loss cleanup (P2.3 review B3): if the
        // popup window is removed mid-drag by something
        // other than our own onDragEnded dismissal, no
        // CANCEL may reach the row. Detach cancels the
        // drag instead of leaving it stuck for the next
        // tap. After a normal UP/CANCEL, dragging is
        // already false when dismissal detaches the row.
        view.addOnAttachStateChangeListener(
            object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = Unit

                override fun onViewDetachedFromWindow(v: View) {
                    if (dragging) {
                        dragging = false
                        cancelled = true
                        cancelExternalDrag()
                    }
                }
            },
        )
    }
}

/**
 * PL-6.5b folder panel member drag source: lives inside the Home window's
 * [UiOverlayHost] so folder drags run through the ONE drag controller +
 * planner with zero cross-window touch hacks.
 *
 * - Inside the folder panel (Own-order mode): highlights the hovered member
 *   slot and reorders on release as one save = one Undo step (DR-2).
 * - Crossing outside the folder panel: dismisses the folder overlay and
 *   transfers the drag session seamlessly to Home's [beginExternalDrag]
 *   (same page, across pages / offered empty page, into another folder, or
 *   top targets), with [routeDragTouch] owning the remainder of the touch.
 * - Cancelling anywhere leaves layout untouched (DR-1).
 */
internal data class FolderMemberDragCallbacks(
    val onReorder: (fromIndex: Int, toIndex: Int) -> Unit,
    val onMenu: () -> Unit,
    val onMenuLift: () -> Unit,
    val onMenuCancel: () -> Unit,
    val onDismissFolder: () -> Unit,
)

@SuppressLint("ClickableViewAccessibility")
internal fun DikcizHomeActivity.installFolderPanelMemberDragSource(
    member: View,
    panel: org.fossify.home.dikciz.folders.FolderPanelView,
    pageID: String,
    group: AppGroupHomeWidget,
    memberIndex: Int,
    application: DikcizLaunchableApp,
    canReorderOwnOrder: Boolean,
    callbacks: FolderMemberDragCallbacks,
) {
    val touchSlop = dragTuning().touchSlopPx
    var hasTouch = false
    var armed = false
    var dragging = false
    var liftedOutside = false
    var cancelled = false
    var startX = 0f
    var startY = 0f
    var hoverSlotIndex = -1

    fun clearHoverHighlight() {
        if (hoverSlotIndex in panel.memberViews.indices) {
            panel.memberViews[hoverSlotIndex].second.alpha = 1f
        }
        hoverSlotIndex = -1
    }

    fun releaseVisuals() {
        clearHoverHighlight()
        member.isPressed = false
        animateDragLift(member, lifted = false)
        member.translationX = 0f
        member.translationY = 0f
        member.parent?.requestDisallowInterceptTouchEvent(false)
        hasTouch = false
        armed = false
        dragging = false
    }

    member.setOnLongClickListener {
        if (hasTouch) {
            armed = true
            member.isPressed = true
            animateDragLift(member, lifted = true)
            UiHaptics.perform(member, UiHaptic.MenuOpens)
            member.parent?.requestDisallowInterceptTouchEvent(true)
            callbacks.onMenu()
        } else {
            callbacks.onMenu()
            callbacks.onMenuLift()
        }
        true
    }
    member.setOnTouchListener { _, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                hasTouch = true
                cancelled = false
                liftedOutside = false
                startX = event.rawX
                startY = event.rawY
                false
            }
            MotionEvent.ACTION_MOVE -> {
                if (cancelled || !armed || liftedOutside) return@setOnTouchListener false
                if (!dragging &&
                    maxOf(abs(event.rawX - startX), abs(event.rawY - startY)) > touchSlop
                ) {
                    val began = beginDragSession(DragOwner.GROUP_MEMBER, group.id) {
                        cancelled = true
                        releaseVisuals()
                    }
                    if (!began) {
                        releaseVisuals()
                        return@setOnTouchListener false
                    }
                    dragging = true
                    callbacks.onMenuCancel()
                    UiHaptics.perform(member, UiHaptic.DragBegins)
                }
                if (dragging) {
                    if (!rawPointInsideView(panel, event.rawX, event.rawY)) {
                        clearHoverHighlight()
                        val transferred = beginExternalDrag(
                            application = application,
                            surface = InteractionSurface.GroupMember,
                            rawX = event.rawX,
                            rawY = event.rawY,
                            transferSession = true,
                            sourceOwnsTouch = false,
                            sourceGroupPageId = pageID,
                            sourceGroupId = group.id,
                            owner = DragOwner.GROUP_MEMBER,
                            sourceView = member,
                        )
                        if (transferred) {
                            liftedOutside = true
                            releaseVisuals()
                            callbacks.onDismissFolder()
                            return@setOnTouchListener true
                        }
                    } else {
                        member.translationX = event.rawX - startX
                        member.translationY = event.rawY - startY
                        if (canReorderOwnOrder) {
                            val slot = panel.memberIndexAt(event.rawX, event.rawY)
                            if (slot != hoverSlotIndex) {
                                clearHoverHighlight()
                                if (slot in panel.memberViews.indices && slot != memberIndex) {
                                    hoverSlotIndex = slot
                                    panel.memberViews[slot].second.alpha = 0.55f
                                    UiHaptics.perform(panel, UiHaptic.Step)
                                }
                            }
                        }
                    }
                }
                true
            }
            MotionEvent.ACTION_UP -> {
                if (liftedOutside) return@setOnTouchListener false
                val wasArmed = armed
                val moved = dragging
                val targetSlot = hoverSlotIndex
                releaseVisuals()
                if (moved && !cancelled) {
                    endDragSession()
                    if (canReorderOwnOrder && targetSlot >= 0 && targetSlot != memberIndex) {
                        callbacks.onReorder(memberIndex, targetSlot)
                    }
                } else if (wasArmed && !cancelled) {
                    callbacks.onMenuLift()
                }
                wasArmed
            }
            MotionEvent.ACTION_CANCEL,
            MotionEvent.ACTION_POINTER_DOWN,
            -> {
                if (liftedOutside) {
                    // Folder panel dismissed during transfer: routeDragTouch owns the drag.
                    return@setOnTouchListener false
                }
                val wasArmed = armed
                val wasDragging = dragging
                cancelled = true
                releaseVisuals()
                if (wasDragging) {
                    endDragSession()
                } else if (wasArmed) {
                    callbacks.onMenuCancel()
                }
                wasArmed
            }
            else -> false
        }
    }
    member.addOnAttachStateChangeListener(
        object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit

            override fun onViewDetachedFromWindow(v: View) {
                if (!liftedOutside && dragging) {
                    dragging = false
                    cancelled = true
                    endDragSession()
                }
            }
        },
    )
}

/**
 * PL-4.7 holder-stable variant of [installExternalDragSource]: installed ONCE
 * per recycled RecyclerView ViewHolder row, resolving the currently bound
 * [DikcizLaunchableApp] via [appProvider] at interaction time so scrolling
 * causes zero per-bind touch/accessibility listener allocation churn.
 */
// Click and long-press reach TalkBack through the row's own
// accessibility listeners; this listener only adds drag.
@SuppressLint("ClickableViewAccessibility")
internal fun DikcizHomeActivity.installDynamicExternalDragSource(
    view: View,
    surface: InteractionSurface,
    appProvider: () -> DikcizLaunchableApp?,
    onTap: (DikcizLaunchableApp) -> Unit,
    onHold: (DikcizLaunchableApp, View) -> Unit,
    onDragStarted: () -> Unit = {},
) {
    dragState.externalDragSourceViews += view
    DikcizAccessibilityActions.installActions(
        view,
        listOf(
            LauncherAccessibilityActions.APP_ACTIONS_LABEL to {
                val app = appProvider()
                if (app != null) {
                    onHold(app, view)
                    appActionSheetController?.setFingerDown(false)
                    true
                } else {
                    false
                }
            },
            getString(R.string.dikciz_drag_add_to_home) to {
                val app = appProvider()
                if (app != null) {
                    addExternalTileToHome(app)
                } else {
                    false
                }
            },
        ),
    )
    var downRawX = 0f
    var downRawY = 0f
    var held = false
    var dragging = false
    var cancelled = false
    var holdRunnable: Runnable? = null
    fun clearHold() {
        holdRunnable?.let(mainHandler::removeCallbacks)
        holdRunnable = null
    }
    view.setOnTouchListener { _, event ->
        val application = appProvider() ?: return@setOnTouchListener false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                held = false
                dragging = false
                cancelled = false
                clearHold()
                val runnable = Runnable {
                    val current = appProvider() ?: return@Runnable
                    held = true
                    view.parent?.requestDisallowInterceptTouchEvent(true)
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    val lift = dragLiftScale()
                    view.scaleX = lift
                    view.scaleY = lift
                    onHold(current, view)
                }
                holdRunnable = runnable
                mainHandler.postDelayed(runnable, dragTuning().holdTimeoutMs)
                true
            }
            MotionEvent.ACTION_MOVE -> {
                if (cancelled) return@setOnTouchListener false
                if (dragging) {
                    updateExternalDrag(event.rawX, event.rawY)
                    return@setOnTouchListener true
                }
                val slop = dragTuning().touchSlopPx
                val moved = abs(event.rawX - downRawX) > slop ||
                    abs(event.rawY - downRawY) > slop
                if (!moved) return@setOnTouchListener true
                if (!held) {
                    clearHold()
                    cancelled = true
                    view.scaleX = 1f
                    view.scaleY = 1f
                    return@setOnTouchListener false
                }
                if (beginExternalDrag(
                        application, surface,
                        event.rawX, event.rawY,
                        sourceOwnsTouch = false,
                        sourceView = view,
                    )
                ) {
                    dragging = true
                    view.scaleX = 1f
                    view.scaleY = 1f
                    appActionSheetController?.dismissForDrag()
                    onDragStarted()
                    true
                } else {
                    cancelled = true
                    view.scaleX = 1f
                    view.scaleY = 1f
                    appActionSheetController?.dismissAll(restoreFocus = false)
                    false
                }
            }
            MotionEvent.ACTION_UP -> {
                clearHold()
                view.parent?.requestDisallowInterceptTouchEvent(false)
                view.scaleX = 1f
                view.scaleY = 1f
                when {
                    dragging -> {
                        dragging = false
                        finishExternalDrag()
                        true
                    }
                    cancelled -> false
                    held -> {
                        appActionSheetController?.setFingerDown(false)
                        true
                    }
                    else -> {
                        DikcizOpeningOrigin.from(view) { onTap(application) }
                        true
                    }
                }
            }
            MotionEvent.ACTION_CANCEL,
            MotionEvent.ACTION_POINTER_DOWN,
            -> {
                clearHold()
                view.parent?.requestDisallowInterceptTouchEvent(false)
                view.scaleX = 1f
                view.scaleY = 1f
                if (dragging) {
                    dragging = false
                    cancelExternalDrag()
                } else if (held) {
                    appActionSheetController?.dismissAll(restoreFocus = false)
                }
                cancelled = true
                true
            }
            else -> false
        }
    }
}

/** TalkBack "Add to Home": first free cell, one save. */
internal fun DikcizHomeActivity.addExternalTileToHome(
    application: DikcizLaunchableApp,
    shortcutId: String? = null,
    shortcutLabel: String? = null,
): Boolean {
    val page = homeConfiguration?.selectedPage() ?: return false
    dragBlockedState()?.let { blocked ->
        showDragBlockedNotice(blocked)
        return false
    }
    val span = DikcizWidgetSpans.app(nativeGrid())
    val placement = DikcizGridLayoutEngine.placePreferredSpan(
        grid = nativeGrid(),
        occupied = page.occupiedCells(),
        preferred = span,
        requireLatticeSpan = true,
    )
    if (placement is DikcizGridPlacement.Rejected) {
        showDropRejection(DropRejection.PageFull, null)
        return false
    }
    val drag = ExternalDrag(
        application, shortcutId, shortcutLabel,
        InteractionSurface.DrawerCell,
        DikcizEdgeHoverTracker(dragTuning()),
    )
    return insertExternalTileAtCell(
        drag, page.id,
        (placement as DikcizGridPlacement.Placed).rectangle,
    )
}

/**
 * Activity-window pointer count after [actionMasked]
 * (P2.3 review B3). Pure so the finger-down proof for
 * HTML startAppDrag is unit-testable: a JS timer firing
 * after release sees zero and cannot begin a drag that
 * the next tap's UP would commit.
 */
internal fun nextActivityPointerCount(
    current: Int,
    actionMasked: Int,
): Int = when (actionMasked) {
    MotionEvent.ACTION_DOWN -> 1
    MotionEvent.ACTION_POINTER_DOWN -> current + 1
    MotionEvent.ACTION_POINTER_UP -> (current - 1).coerceAtLeast(0)
    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> 0
    else -> current
}

internal fun DikcizHomeActivity.recordActivityDragPointer(event: MotionEvent) {
    dragState.activityPointerCount = nextActivityPointerCount(
        dragState.activityPointerCount, event.actionMasked,
    )
    if (event.actionMasked == MotionEvent.ACTION_DOWN ||
        event.actionMasked == MotionEvent.ACTION_MOVE
    ) {
        dragState.lastActivityRawX = event.rawX
        dragState.lastActivityRawY = event.rawY
        dragState.hasActivityPointerPos = true
    } else if (dragState.activityPointerCount == 0) {
        dragState.hasActivityPointerPos = false
    }
}

/**
 * Dispatch routing for drags the activity owns: external
 * drags and whole-widget holds. Called first from
 * dispatchTouchEvent; returns true when consumed.
 */
internal fun DikcizHomeActivity.routeDragTouch(
    event: MotionEvent,
): Boolean {
    if (dragState.externalDrag?.sourceOwnsTouch == true) {
        // Popup-window stream (P2.3 review B3): the source
        // row's listener owns MOVE/UP/CANCEL. Activity
        // dispatch consuming them would let the next
        // unrelated tap's UP commit this drag at a stale
        // position.
        return false
    }
    if (dragState.widgetPickerDrag != null) {
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> updateWidgetPickerDrag(event.rawX, event.rawY)
            MotionEvent.ACTION_UP -> finishWidgetPickerDrag()
            MotionEvent.ACTION_CANCEL,
            MotionEvent.ACTION_POINTER_DOWN,
            -> cancelWidgetPickerDrag()
            else -> return false
        }
        return true
    }
    if (dragState.externalDrag != null) {
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE ->
                updateExternalDrag(event.rawX, event.rawY)
            MotionEvent.ACTION_UP -> finishExternalDrag()
            MotionEvent.ACTION_CANCEL,
            MotionEvent.ACTION_POINTER_DOWN,
            -> cancelExternalDrag()
            else -> return false
        }
        return true
    }
    return routeWholeWidgetHoldTouch(event)
}

/**
 * Whole-widget hold (T3b): content widgets drag from
 * anywhere after a hold; the 24dp top strip and armed
 * Move are gone. The activity watches the press in
 * dispatch without consuming it, so taps and scrolling
 * inside the widget work as before. Drift past slop
 * before the hold cancels the candidate (scroll/paging
 * owns the move); at hold time the content gets a
 * cancel, except inside a declared gesture zone, which
 * never becomes a candidate. Hold+release opens the
 * resize frame; hold+move drags. App/group tiles keep
 * their full-tile zone and are not candidates.
 */
internal fun DikcizHomeActivity.routeWholeWidgetHoldTouch(
    event: MotionEvent,
): Boolean {
    when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
            beginWholeWidgetHoldCandidate(event)
            return false
        }
        MotionEvent.ACTION_MOVE -> {
            val hold = dragState.wholeWidgetHold ?: return false
            val slop = dragTuning().touchSlopPx
            val moved = abs(event.rawX - hold.downRawX) > slop ||
                abs(event.rawY - hold.downRawY) > slop
            if (!moved) return false
            if (!hold.held) {
                clearWholeWidgetHold()
                return false
            }
            val widget = homeConfiguration?.selectedPage()
                ?.findWidget(hold.widget.id)
            clearWholeWidgetHold(restoreScale = false)
            if (widget == null ||
                dragBlockedState(widget) != null
            ) {
                hold.widgetView.scaleX = 1f
                hold.widgetView.scaleY = 1f
                return true
            }
            cancelPendingTouchDelivery(event)
            if (!startWidgetMove(
                    widget, hold.widgetView,
                    hold.downRawX, hold.downRawY,
                )
            ) {
                hold.widgetView.scaleX = 1f
                hold.widgetView.scaleY = 1f
                return true
            }
            dragState.activeWidgetMove?.let {
                updateWidgetMove(it, event)
            }
            return true
        }
        MotionEvent.ACTION_UP -> {
            val hold = dragState.wholeWidgetHold ?: return false
            val wasHeld = hold.held
            val widget = hold.widget
            val widgetView = hold.widgetView
            clearWholeWidgetHold()
            if (!wasHeld) return false
            // Held release: frame, or the blocked notice
            // already shown at hold time. Consume the up
            // so the content does not also click.
            if (dragBlockedState(widget) == null) {
                showWidgetEditActions(widget, widgetView)
            }
            return true
        }
        MotionEvent.ACTION_CANCEL,
        MotionEvent.ACTION_POINTER_DOWN,
        -> {
            if (dragState.wholeWidgetHold == null) return false
            clearWholeWidgetHold()
            return false
        }
    }
    return false
}

/** Raw point inside a shown view's screen bounds. */
internal fun rawPointInsideView(
    view: View,
    rawX: Float,
    rawY: Float,
): Boolean {
    if (!view.isShown || view.width <= 0 || view.height <= 0) {
        return false
    }
    val location = IntArray(2)
    view.getLocationOnScreen(location)
    return rawX >= location[0] &&
        rawX <= location[0] + view.width &&
        rawY >= location[1] &&
        rawY <= location[1] + view.height
}

/**
 * True when something else owns the hold at this point
 * (P2.3 review B4): the open drawer, the dock, a
 * registered drag source (Frequent/dock/drawer cells), a
 * category tile, or an expanded category surface. The
 * candidate hit-tests content widget bounds only, so
 * without this it hijacked hold+release on every cell
 * sitting over a content widget.
 */
internal fun DikcizHomeActivity.wholeWidgetHoldSuppressed(
    rawX: Float,
    rawY: Float,
): Boolean {
    if (overlayHostOrNull()?.hasModal == true) {
        return true
    }
    if (appDrawerInitialized() && appDrawer.isOpen) {
        return true
    }
    if (dockViewInitialized() &&
        rawPointInsideView(dockView, rawX, rawY)
    ) {
        return true
    }
    if (dragState.externalDragSourceViews.any { view ->
            rawPointInsideView(view, rawX, rawY)
        }
    ) {
        return true
    }
    return categoriesWidgetViews.values.any { categories ->
        categories.isShown && (
            (categories.isExpanded &&
                rawPointInsideView(categories, rawX, rawY)) ||
                categories.tileViews.any { (_, tile) ->
                    rawPointInsideView(tile, rawX, rawY)
                }
            )
    }
}

internal fun DikcizHomeActivity.beginWholeWidgetHoldCandidate(
    event: MotionEvent,
) {
    clearWholeWidgetHold()
    if (dragState.session.active != null ||
        dragState.activeWidgetMove != null ||
        dragState.pendingWidgetMove != null ||
        dragState.activeWidgetEdit != null ||
        dragState.activeWidgetResize != null ||
        dragState.externalDrag != null
    ) {
        return
    }
    if (wholeWidgetHoldSuppressed(event.rawX, event.rawY)) {
        return
    }
    val page = homeConfiguration?.selectedPage() ?: return
    val location = IntArray(2)
    for (widget in page.widgets) {
        if (widget is AppHomeWidget ||
            widget is AppGroupHomeWidget ||
            widget is QuarantinedHomeWidget
        ) {
            continue
        }
        val view = automationViews[widgetSemanticID(widget.id)]
            ?: continue
        if (!view.isShown) continue
        view.getLocationOnScreen(location)
        val inside = event.rawX >= location[0] &&
            event.rawX <= location[0] + view.width &&
            event.rawY >= location[1] &&
            event.rawY <= location[1] + view.height
        if (!inside) continue
        if (view.findHtmlWidgetView()
                ?.isGestureRegionStart(event.rawX, event.rawY) == true
        ) {
            return
        }
        val hold = WholeWidgetHold(
            widget = widget,
            widgetView = view,
            downRawX = event.rawX,
            downRawY = event.rawY,
            downAtMs = SystemClock.elapsedRealtime(),
        )
        val runnable = Runnable {
            if (dragState.wholeWidgetHold !== hold) return@Runnable
            if (dragState.externalDrag != null ||
                dragState.session.active != null
            ) {
                // Another drag took the gesture (HTML cell);
                // never lift/cancel the widget underneath it.
                clearWholeWidgetHold()
                return@Runnable
            }
            hold.held = true
            val blocked = dragBlockedState(widget)
            if (blocked != null) {
                if (!hold.noticeShown) {
                    hold.noticeShown = true
                    showDragBlockedNotice(blocked, widget)
                }
                return@Runnable
            }
            val lift = dragLiftScale()
            view.scaleX = lift
            view.scaleY = lift
            view.performHapticFeedback(
                HapticFeedbackConstants.LONG_PRESS,
            )
            // Content gets a cancel at hold time so a
            // long-press inside the widget does not also
            // fire; declared gesture zones never got here.
            // Coordinates are view-local: raw screen values
            // miss the pressed child in hit-testing.
            val viewLocation = IntArray(2)
            view.getLocationOnScreen(viewLocation)
            val cancel = MotionEvent.obtain(
                hold.downAtMs, SystemClock.elapsedRealtime(),
                MotionEvent.ACTION_CANCEL,
                hold.downRawX - viewLocation[0],
                hold.downRawY - viewLocation[1], 0,
            )
            view.dispatchTouchEvent(cancel)
            cancel.recycle()
        }
        hold.runnable = runnable
        dragState.wholeWidgetHold = hold
        mainHandler.postDelayed(runnable, dragTuning().holdTimeoutMs)
        return
    }
}

internal fun DikcizHomeActivity.clearWholeWidgetHold(
    restoreScale: Boolean = true,
) {
    val hold = dragState.wholeWidgetHold ?: return
    dragState.wholeWidgetHold = null
    hold.runnable?.let(mainHandler::removeCallbacks)
    if (restoreScale) {
        hold.widgetView.scaleX = 1f
        hold.widgetView.scaleY = 1f
    }
}

/**
 * PL-6.4 single moving resize frame overlay: one kit-styled frame in the
 * home root overlay with allowed handles, live "3 × 2" size badge, and
 * two Fill Width / Fill Height buttons OUTSIDE the widget content.
 * Moves with every resize step via [updateResizeFrameOverlay].
 */
internal fun DikcizHomeActivity.showResizeFrameOverlay(
    widget: HomeWidget,
    widgetView: View,
    constraints: WidgetResizeConstraints = resizeConstraintsFor(widget),
) {
    hideResizeFrameOverlay()
    val root = findViewById<FrameLayout>(R.id.dikciz_home_root)
        ?: return
    val overlay = ResizeFrameOverlayView(
        context = this,
        widgetTitle = widget.title,
        constraints = constraints,
        tuning = dragTuning(),
        onFillWidth = {
            fillWidgetResize(
                widget.id,
                widgetView,
                DikcizHomeActivity.WidgetResizeFillAxis.Width,
            )
        },
        onFillHeight = {
            fillWidgetResize(
                widget.id,
                widgetView,
                DikcizHomeActivity.WidgetResizeFillAxis.Height,
            )
        },
    )
    root.addView(
        overlay,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        ),
    )
    dragState.resizeFrameView = overlay
    dragState.resizeFrameWidgetID = widget.id
    registerAutomationView(resizeFrameSemanticID(widget.id), overlay.frameOutlineView)
    registerAutomationView(resizeSemanticID(widget.id), overlay.frameOutlineView)
    for ((handle, handleView) in overlay.handleViews) {
        registerAutomationView(resizeHandleSemanticID(widget.id, handle), handleView)
    }
    if (constraints.allowHorizontal) {
        registerAutomationView(
            resizeFillSemanticID(widget.id, DikcizHomeActivity.WidgetResizeFillAxis.Width),
            overlay.fillWidthButton,
        )
    }
    if (constraints.allowVertical) {
        registerAutomationView(
            resizeFillSemanticID(widget.id, DikcizHomeActivity.WidgetResizeFillAxis.Height),
            overlay.fillHeightButton,
        )
    }
    updateResizeFrameOverlay(widget.cell, widgetView, rejected = false)
}

/** Moves the single resize frame, handles, "3 × 2" label, and outside fill buttons for [cell]. */
internal fun DikcizHomeActivity.updateResizeFrameOverlay(
    cell: DikcizGridRectangle,
    widgetView: View,
    rejected: Boolean = false,
) {
    val overlay = dragState.resizeFrameView ?: return
    val root = findViewById<FrameLayout>(R.id.dikciz_home_root) ?: return
    val density = resources.displayMetrics.density
    val rootLoc = IntArray(2)
    root.getLocationOnScreen(rootLoc)
    val containerLoc = IntArray(2)
    widgetContainer.getLocationOnScreen(containerLoc)
    val bounds = widgetContainer.cellBounds(cell)
    val leftPx = (containerLoc[0] - rootLoc[0] + widgetContainer.paddingLeft + bounds.left).toFloat()
    val topPx = (containerLoc[1] - rootLoc[1] + widgetContainer.paddingTop + bounds.top).toFloat()
    val widgetRect = if (bounds.width > 0 && bounds.height > 0) {
        DpRect(
            left = leftPx / density,
            top = topPx / density,
            right = (leftPx + bounds.width) / density,
            bottom = (topPx + bounds.height) / density,
        )
    } else {
        val loc = IntArray(2)
        widgetView.getLocationOnScreen(loc)
        DpRect(
            left = (loc[0] - rootLoc[0]) / density,
            top = (loc[1] - rootLoc[1]) / density,
            right = (loc[0] - rootLoc[0] + widgetView.width) / density,
            bottom = (loc[1] - rootLoc[1] + widgetView.height) / density,
        )
    }
    val screen = DpRect(0f, 0f, root.width / density, root.height / density)
    overlay.isRejected = rejected
    overlay.updateLayout(widgetRect, screen, cell)
}

internal fun DikcizHomeActivity.hideResizeFrameOverlay() {
    val frame = dragState.resizeFrameView
    (frame?.parent as? ViewGroup)?.removeView(frame)
    dragState.resizeFrameView = null
    // Recorded at show time: deriving it from edit/resize
    // state leaked stale IDs when switching widgets, after
    // that state had already been finished/cleared.
    val widgetID = dragState.resizeFrameWidgetID
    dragState.resizeFrameWidgetID = null
    if (widgetID != null) {
        automationViews.remove(resizeFrameSemanticID(widgetID))
        automationViews.remove(resizeSemanticID(widgetID))
        for (handle in WidgetResizeHandle.entries) {
            automationViews.remove(
                resizeHandleSemanticID(widgetID, handle),
            )
        }
        for (axis in DikcizHomeActivity.WidgetResizeFillAxis.entries) {
            automationViews.remove(resizeFillSemanticID(widgetID, axis))
        }
    }
}

/**
 * Frame touches in dispatch: outside fill buttons pass through to their
 * click listeners, allowed handle grabs resize, the free middle drags
 * the widget, and outside touches close the frame.
 */
internal fun DikcizHomeActivity.routeResizeFrameTouch(
    event: MotionEvent,
): Boolean {
    val activeResize = dragState.activeWidgetResize ?: return false
    if (dragState.activeWidgetResizeGesture != null) {
        return handleWidgetResizeTouch(activeResize.widgetView, event)
    }
    if (event.actionMasked != MotionEvent.ACTION_DOWN) return false
    val overlay = dragState.resizeFrameView ?: return false
    if (overlay.isTouchOnFillButton(event.rawX, event.rawY)) {
        return false
    }
    val frame = overlay.frameOutlineView
    val location = IntArray(2)
    frame.getLocationOnScreen(location)
    val density = resources.displayMetrics.density
    val frameRect = DpRect(
        0f, 0f,
        frame.width / density,
        frame.height / density,
    )
    val xDp = (event.rawX - location[0]) / density
    val yDp = (event.rawY - location[1]) / density
    if (!frameRect.contains(xDp, yDp)) return false
    val handle = DikcizResizeGeometry.handleAt(
        frameRect, xDp, yDp, dragTuning(), activeResize.resizeHandles,
    )
    if (handle != null) {
        setWidgetTouchInterceptionBlocked(activeResize.widgetView, true)
        beginWidgetResizeGesture(handle, event)
        return true
    }
    // Free middle: drag the widget itself. Finish the
    // resize session first so the drop is one save.
    val widget = homeConfiguration?.selectedPage()
        ?.findWidget(activeResize.widgetID) ?: return false
    finishWidgetResize(activeResize)
    dismissWidgetEditActions()
    if (!startWidgetMove(
            widget, activeResize.widgetView,
            event.rawX, event.rawY,
        )
    ) {
        return false
    }
    setWidgetTouchInterceptionBlocked(activeResize.widgetView, true)
    return true
}

/**
 * Top-target and cross-page home drops (T3c). Remove
 * deletes with the usual undo; Uninstall opens Android's
 * dialog and the icon goes back until the app is really
 * gone; App info opens the system page. A cross-page
 * drop is one save naming both pages; swap is refused
 * across pages, combine is allowed, a locked target page
 * refuses with the notice and changes nothing.
 */
internal fun DikcizHomeActivity.finishWidgetMoveAcrossPages(
    activeMove: ActiveWidgetMove,
    sourcePage: HomePage,
    targetPage: HomePage,
    source: HomeWidget,
    topTarget: DropTopTarget?,
) {
    val combineTarget = activeMove.combineTargetID
        ?.let(targetPage::findWidget)
    val components = combineTarget?.let {
        groupedComponents(source, it)
    }
    resetWidgetMovePreview(activeMove)
    dragState.activeWidgetMove = null
    if (topTarget != null) {
        endHomeMoveSession()
        // One top-target rule (P2.3 review), matching the
        // planner and external drags: Remove is a layout
        // mutation governed by the source page/widget lock
        // (never a silent no-op); Uninstall/App info are app
        // actions, allowed over a locked page, refused in
        // safe/last-good/drop-saving.
        val state = dragBlockedState(source)
        val topBlocked = when (topTarget) {
            DropTopTarget.Remove -> when (state) {
                BlockedState.LastGoodCopy,
                BlockedState.SafeMode,
                BlockedState.DropSaving,
                -> state
                else -> when {
                    sourcePage.locked -> BlockedState.PageLocked
                    source.locked -> BlockedState.WidgetLocked
                    else -> null
                }
            }
            DropTopTarget.Uninstall, DropTopTarget.AppInfo ->
                state?.takeIf {
                    it == BlockedState.LastGoodCopy ||
                        it == BlockedState.SafeMode ||
                        it == BlockedState.DropSaving
                }
        }
        if (topBlocked != null) {
            showDragBlockedNotice(
                topBlocked, source, pageID = sourcePage.id,
            )
            renderConfiguration()
            return
        }
        when (topTarget) {
            DropTopTarget.Remove -> {
                if (homeConfiguration?.selectedPage()?.id != sourcePage.id) {
                    selectPage(sourcePage.id)
                }
                deleteTopLevelWidget(source.id)
            }
            DropTopTarget.Uninstall, DropTopTarget.AppInfo -> {
                val application = (source as? AppHomeWidget)
                    ?.let { tile -> launchableAppForTile(tile) }
                if (application != null) {
                    beginAppAction(
                        application,
                        if (topTarget == DropTopTarget.Uninstall) {
                            DikcizAppActionType.Uninstall
                        } else {
                            DikcizAppActionType.AppInfo
                        },
                    )
                }
                renderConfiguration()
            }
        }
        return
    }
    val blocked = dragBlockedState(source)
    if (blocked != null || targetPage.locked || sourcePage.locked) {
        endHomeMoveSession()
        showDropRejection(
            DropRejection.PageLocked,
            blocked ?: BlockedState.PageLocked,
        )
        renderConfiguration()
        return
    }
    if (activeMove.targetFailure != null && components == null) {
        // Preview was refusing this cell on the target page;
        // dropping must refuse too, not teleport to the last
        // legal cell or fail inside the save transaction.
        endHomeMoveSession()
        val rejectedDetails = activeMove.lastPlanDetails
        if (rejectedDetails != null) {
            showDropRejection(rejectedDetails)
        } else {
            activeMove.targetFailure?.let { showGridFailureMessage(it) }
        }
        renderConfiguration()
        return
    }
    if (activeMove.combineHoverTargetID != null && components == null) {
        // Quick drop inside the combine hover window
        // (P2.3 re-review B1-R): the finger is on a combine
        // target that has not armed yet, the preview has
        // cleared targetFailure and reset targetCell to the
        // origin cell, so falling through would save a plain
        // move to the origin coordinates on this page (or
        // fail on the target sitting there). Refuse like
        // the external planner's CombinePending. Top
        // targets returned above, so Remove/Uninstall/App
        // info are unaffected by a stale hover.
        endHomeMoveSession()
        showDropRejection(DropRejection.Collision, null)
        renderConfiguration()
        return
    }
    if (activeMove.swapPartnerID != null) {
        // Cross-page swap is refused by the planner rule.
        endHomeMoveSession()
        showDropRejection(DropRejection.Collision, null)
        renderConfiguration()
        return
    }
    val createdNewFolder = combineTarget != null &&
        combineTarget !is AppGroupHomeWidget && components != null
    val groupTitle = if (combineTarget is AppGroupHomeWidget) {
        combineTarget.title
    } else if (components != null) {
        defaultNewFolderTitle(components)
    } else {
        getString(R.string.dikciz_folder_default_title)
    }
    val groupID = if (combineTarget is AppGroupHomeWidget) {
        combineTarget.id
    } else if (components != null) {
        newWidgetID(groupTitle)
    } else {
        null
    }
    if (components != null && groupID == null) {
        endHomeMoveSession()
        renderConfiguration()
        return
    }
    dragState.isWidgetDropPending = true
    dragState.homeMoveTicket?.let(dragState.session::commitStarted)
    val targetCell = activeMove.targetCell
    configurationPollExecutor.execute {
        val result = runCatching {
            homeConfigStore.withConfigurationLock {
                val current = homeConfigStore.loadOrCreate()
                val currentSourcePage = current.pages
                    .firstOrNull { it.id == sourcePage.id }
                    ?: throw HomeConfigException(
                        getString(R.string.dikciz_drag_page_gone),
                    )
                val currentTargetPage = current.pages
                    .firstOrNull { it.id == targetPage.id }
                    ?: throw HomeConfigException(
                        getString(R.string.dikciz_drag_target_gone),
                    )
                val currentSource = currentSourcePage
                    .findWidget(source.id)
                    ?: throw HomeConfigException(
                        getString(R.string.dikciz_drag_item_gone),
                    )
                if (currentSourcePage.locked ||
                    currentTargetPage.locked ||
                    currentSource.locked ||
                    currentSource.cell != activeMove.initialCell
                ) {
                    throw HomeConfigException(
                        getString(R.string.dikciz_drag_item_changed),
                    )
                }
                val updated = if (combineTarget != null &&
                    components != null && groupID != null
                ) {
                    val target = currentTargetPage
                        .findWidget(combineTarget.id)
                        ?: throw HomeConfigException(
                            getString(R.string.dikciz_drag_group_gone),
                        )
                    if (target.locked || target != combineTarget) {
                        throw HomeConfigException(
                            getString(R.string.dikciz_drag_group_changed),
                        )
                    }
                    current
                        .replacePage(sourcePage.id) { page ->
                            page.copy(
                                widgets = page.widgets.filterNot {
                                    it.id == source.id
                                },
                            )
                        }
                        .replacePage(targetPage.id) { page ->
                            page.copy(
                                widgets = page.widgets + currentSource,
                            ).withCombinedAppGroup(
                                source.id, target.id, groupID,
                                groupTitle, components,
                            )
                        }
                } else {
                    if (currentTargetPage.widgets.any {
                            it.cell.overlaps(targetCell)
                        }
                    ) {
                        throw HomeConfigException(
                            getString(R.string.dikciz_drag_cell_taken),
                        )
                    }
                    current
                        .replacePage(sourcePage.id) { page ->
                            page.copy(
                                widgets = page.widgets.filterNot {
                                    it.id == source.id
                                },
                            )
                        }
                        .replacePage(targetPage.id) { page ->
                            page.copy(
                                widgets = page.widgets +
                                    currentSource.withCell(targetCell),
                            )
                        }
                }
                val selected = updated.copy(
                    selectedPageID = targetPage.id,
                )
                homeConfigStore.save(
                    selected,
                    DikcizUndoContext.fromActor(
                        DikcizActor.ownerUi("widgetMove"),
                        "widgetMove",
                    ),
                    knownBefore = current,
                )
                selected
            }
        }
        mainHandler.post {
            dragState.isWidgetDropPending = false
            endHomeMoveSession()
            if (isDestroyed || isFinishing) return@post
            result.fold(
                onSuccess = { updated ->
                    homeConfiguration = updated
                    syncAutomationService(updated)
                    renderConfiguration()
                    if (createdNewFolder && groupID != null) {
                        val created = updated.pages.firstOrNull { it.id == targetPage.id }
                            ?.findWidget(groupID) as? AppGroupHomeWidget
                        if (created != null) {
                            showAppGroupContents(created, startRenaming = true)
                        }
                    }
                },
                onFailure = { exception ->
                    DikcizMessages.show(this, DikcizUserErrors.message(
                           resources, exception, resources.getString(R.string.dikciz_move_widget_failed),
                        ), long = true)
                    renderConfiguration()
                },
            )
        }
    }
}

/** Launchable app identity for a home tile, serial kept. */
internal fun DikcizHomeActivity.launchableAppForTile(
    tile: AppHomeWidget,
): DikcizLaunchableApp? {
    val key = AppTargetKey.parse(tile.component) ?: return null
    val component = android.content.ComponentName
        .unflattenFromString(key.componentName) ?: return null
    return DikcizLaunchableApp(
        label = tile.title,
        component = component,
        userSerialNumber = key.userSerialNumber,
    )
}

/**
 * PL-6.8 TalkBack/Switch-Access named actions for EVERY drag outcome:
 * Move, Resize (honouring 6.4 constraints), Move into folder (plain apps),
 * and Move onto page (any unlocked page or New page). Same lock rules and
 * DR-1/DR-2 guarantees as finger drags.
 */
internal fun DikcizHomeActivity.installWidgetDragAccessibilityActions(
    view: View,
    widget: HomeWidget,
    onAppActions: (() -> Boolean)? = null,
) {
    val kinds = DikcizAccessibilityActions.widgetDragActionKinds(
        widget = widget,
        includeAppActions = onAppActions != null,
    )
    if (kinds.isEmpty()) return
    val actions = kinds.mapNotNull { kind ->
        when (kind) {
            TalkBackDragActionKind.AppActions ->
                onAppActions?.let { LauncherAccessibilityActions.APP_ACTIONS_LABEL to it }
            TalkBackDragActionKind.Move ->
                getString(R.string.dikciz_drag_move_widget) to {
                    showTalkBackMoveDialog(widget.id)
                    true
                }
            TalkBackDragActionKind.Resize ->
                getString(R.string.dikciz_drag_resize_widget) to {
                    showTalkBackResizeDialog(widget.id)
                    true
                }
            TalkBackDragActionKind.MoveIntoFolder ->
                getString(R.string.dikciz_drag_move_into_folder) to {
                    showTalkBackMoveIntoFolderDialog(widget.id)
                    true
                }
            TalkBackDragActionKind.MoveOntoPage ->
                getString(R.string.dikciz_drag_move_onto_page) to {
                    showTalkBackMoveOntoPageDialog(widget.id)
                    true
                }
        }
    }
    DikcizAccessibilityActions.installActions(view, actions)
}

internal fun DikcizHomeActivity.showTalkBackMoveDialog(widgetID: String) {
    val page = homeConfiguration?.selectedPage() ?: return
    val widget = page.findWidget(widgetID) ?: return
    dragBlockedState(widget)?.let { blocked ->
        showDragBlockedNotice(blocked, widget)
        return
    }
    val labels = arrayOf(
        getString(R.string.dikciz_drag_move_left),
        getString(R.string.dikciz_drag_move_right),
        getString(R.string.dikciz_drag_move_up),
        getString(R.string.dikciz_drag_move_down),
        getString(R.string.dikciz_drag_move_previous_page),
        getString(R.string.dikciz_drag_move_next_page),
    )
    DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_drag_move_widget)
        .setItems(labels) { _, which ->
            when (which) {
                0 -> talkBackMoveWidget(widgetID, -1, 0)
                1 -> talkBackMoveWidget(widgetID, 1, 0)
                2 -> talkBackMoveWidget(widgetID, 0, -1)
                3 -> talkBackMoveWidget(widgetID, 0, 1)
                4 -> talkBackMoveWidgetToPage(widgetID, -1)
                5 -> talkBackMoveWidgetToPage(widgetID, 1)
            }
        }
        .setNegativeButton(android.R.string.cancel, null)
        .show()
}

internal fun DikcizHomeActivity.talkBackMoveWidget(
    widgetID: String,
    deltaColumns: Int,
    deltaRows: Int,
) {
    val page = homeConfiguration?.selectedPage() ?: return
    val widget = page.findWidget(widgetID) ?: return
    val candidate = widget.cell.copy(
        column = widget.cell.column + deltaColumns,
        row = widget.cell.row + deltaRows,
    )
    val placement = DikcizGridLayoutEngine.moveCandidate(
        grid = nativeGrid(),
        occupied = page.occupiedCells(),
        current = widget.cell,
        target = candidate,
    )
    if (placement is DikcizGridPlacement.Rejected) {
        showGridFailureMessage(placement.failure)
        return
    }
    updateSelectedPage { currentPage ->
        currentPage.moveWidget(widgetID, candidate)
    }
}

internal fun DikcizHomeActivity.talkBackMoveWidgetToPage(
    widgetID: String,
    direction: Int,
) {
    val configuration = homeConfiguration ?: return
    val sourcePage = configuration.selectedPage() ?: return
    val widget = sourcePage.findWidget(widgetID) ?: return
    val index = configuration.pages.indexOf(sourcePage)
    val targetPage = configuration.pages.getOrNull(index + direction)
    if (targetPage == null) {
        showDropRejection(DropRejection.OutOfBounds, null)
        return
    }
    if (targetPage.locked) {
        showDragBlockedNotice(
            BlockedState.PageLocked, widget,
            pageID = targetPage.id,
        )
        return
    }
    val placement = DikcizGridLayoutEngine.placePreferredSpan(
        grid = nativeGrid(),
        occupied = targetPage.occupiedCells(),
        preferred = DikcizGridSpan(
            widget.cell.columnSpan, widget.cell.rowSpan,
        ),
        requireLatticeSpan = widget is AppHomeWidget ||
            widget is AppGroupHomeWidget,
    )
    if (placement is DikcizGridPlacement.Rejected) {
        showGridFailureMessage(placement.failure)
        return
    }
    val cell = (placement as DikcizGridPlacement.Placed).rectangle
    // Revalidate inside the save transform (P2.3 review):
    // stale source/target state refuses unchanged instead
    // of duplicating or dropping the widget.
    var applied = false
    val saved = updateConfiguration { current ->
        val currentSourcePage = current.pages
            .firstOrNull { it.id == sourcePage.id }
        val currentTargetPage = current.pages
            .firstOrNull { it.id == targetPage.id }
        val currentWidget = currentSourcePage?.findWidget(widgetID)
        if (currentSourcePage == null ||
            currentTargetPage == null ||
            currentSourcePage.locked ||
            currentTargetPage.locked ||
            currentWidget == null ||
            currentWidget.locked ||
            currentWidget.cell != widget.cell ||
            currentTargetPage.widgets.any {
                it.cell.overlaps(cell)
            }
        ) {
            current
        } else {
            applied = true
            current
                .replacePage(sourcePage.id) { page ->
                    page.copy(
                        widgets = page.widgets
                            .filterNot { it.id == widgetID },
                    )
                }
                .replacePage(targetPage.id) { page ->
                    page.copy(
                        widgets = page.widgets +
                            currentWidget.withCell(cell),
                    )
                }
                .copy(selectedPageID = targetPage.id)
        }
    }
    if (!saved || !applied) {
        showDropRejection(DropRejection.Collision, null)
    }
}

internal fun DikcizHomeActivity.showTalkBackResizeDialog(widgetID: String) {
    val page = homeConfiguration?.selectedPage() ?: return
    val widget = page.findWidget(widgetID) ?: return
    dragBlockedState(widget)?.let { blocked ->
        showDragBlockedNotice(blocked, widget)
        return
    }
    val constraints = resizeConstraintsFor(widget)
    if (!constraints.isResizable) {
        UiHaptics.perform(window.decorView, UiHaptic.Refused)
        DikcizMessages.show(this, R.string.dikciz_resize_cannot_resize, long = true)
        return
    }
    val options = mutableListOf<Pair<String, () -> DikcizGridRectangle>>()
    val grid = nativeGrid()
    if (constraints.allowHorizontal) {
        options += getString(R.string.dikciz_drag_resize_wider) to {
            DikcizResizeGeometry.resizedCell(
                widget.cell, WidgetResizeHandle.Right, constraints.columnStep, 0, grid, constraints,
            )
        }
        options += getString(R.string.dikciz_drag_resize_narrower) to {
            DikcizResizeGeometry.resizedCell(
                widget.cell, WidgetResizeHandle.Right, -constraints.columnStep, 0, grid, constraints,
            )
        }
    }
    if (constraints.allowVertical) {
        options += getString(R.string.dikciz_drag_resize_taller) to {
            DikcizResizeGeometry.resizedCell(
                widget.cell, WidgetResizeHandle.Bottom, 0, constraints.rowStep, grid, constraints,
            )
        }
        options += getString(R.string.dikciz_drag_resize_shorter) to {
            DikcizResizeGeometry.resizedCell(
                widget.cell, WidgetResizeHandle.Bottom, 0, -constraints.rowStep, grid, constraints,
            )
        }
    }
    if (constraints.allowHorizontal) {
        options += getString(R.string.dikciz_widget_resize_fill_width, widget.title) to {
            DikcizResizeGeometry.filledCell(widget.cell, DikcizResizeFillAxis.Width, grid, constraints)
        }
    }
    if (constraints.allowVertical) {
        options += getString(R.string.dikciz_widget_resize_fill_height, widget.title) to {
            DikcizResizeGeometry.filledCell(widget.cell, DikcizResizeFillAxis.Height, grid, constraints)
        }
    }
    DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_drag_resize_widget)
        .setItems(options.map { it.first }.toTypedArray()) { _, which ->
            val candidate = options[which].second()
            if (candidate == widget.cell) {
                UiHaptics.perform(window.decorView, UiHaptic.Refused)
                DikcizMessages.show(this, R.string.dikciz_resize_cannot_resize, long = true)
                return@setItems
            }
            val placement = DikcizGridLayoutEngine.resizeCandidate(
                grid = grid,
                occupied = page.occupiedCells(),
                current = widget.cell,
                target = candidate,
            )
            if (placement is DikcizGridPlacement.Rejected) {
                showGridFailureMessage(placement.failure)
            } else {
                updateSelectedPage { currentPage ->
                    currentPage.moveWidget(widgetID, candidate)
                }
            }
        }
        .setNegativeButton(android.R.string.cancel, null)
        .show()
}

private fun DikcizHomeActivity.showTalkBackChoiceSheet(
    titleRes: Int,
    choices: List<Pair<String, () -> Unit>>,
) {
    val host = overlayHostOrNull() ?: return
    lateinit var entry: org.fossify.home.dikciz.ui.overlay.UiOverlayHost.Entry
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        choices.forEach { (label, action) ->
            addView(
                org.fossify.home.dikciz.ui.UiRow(this@showTalkBackChoiceSheet).configure(
                    title = label,
                    onClick = {
                        host.dismiss(entry)
                        action()
                    },
                ),
            )
        }
    }
    entry = org.fossify.home.dikciz.ui.overlay.UiSheet.show(
        host = host,
        title = getString(titleRes),
        content = column,
    )
}

/** PL-6.8: TalkBack "Move into folder" for a plain home app tile (existing folder or new folder). */
internal fun DikcizHomeActivity.showTalkBackMoveIntoFolderDialog(widgetID: String) {
    val configuration = homeConfiguration ?: return
    val page = configuration.selectedPage() ?: return
    val source = page.findWidget(widgetID) as? AppHomeWidget ?: return
    dragBlockedState(source)?.let { blocked ->
        showDragBlockedNotice(blocked, source)
        return
    }
    val targets = page.widgets.filter { candidate ->
        candidate.id != source.id && !candidate.locked && groupedComponents(source, candidate) != null
    }
    if (targets.isEmpty()) {
        UiHaptics.perform(window.decorView, UiHaptic.Refused)
        DikcizMessages.show(this, R.string.dikciz_drag_no_folder_targets, long = true)
        return
    }
    showTalkBackChoiceSheet(
        titleRes = R.string.dikciz_drag_move_into_folder,
        choices = targets.map { target ->
            val label = if (target is AppGroupHomeWidget) {
                target.title
            } else {
                getString(R.string.dikciz_drag_new_folder_with, target.title)
            }
            label to { talkBackCombineWidgetWith(source.id, target.id); Unit }
        },
    )
}

internal fun DikcizHomeActivity.talkBackCombineWidgetWith(
    sourceWidgetID: String,
    targetWidgetID: String,
): Boolean {
    val page = homeConfiguration?.selectedPage() ?: return false
    val source = page.findWidget(sourceWidgetID) ?: return false
    val target = page.findWidget(targetWidgetID) ?: return false
    val refusal = combineRefusalReason(source, target)
    if (refusal != null) {
        showDropRejection(
            DropPlanDetails(
                plan = DropPlan.Rejected(DropRejection.Collision),
                requiredSpan = DikcizGridSpan(source.cell.columnSpan, source.cell.rowSpan),
                combineRefusal = refusal,
            ),
        )
        return false
    }
    val components = groupedComponents(source, target) ?: return false
    val createdNewFolder = target !is AppGroupHomeWidget
    val groupTitle = if (target is AppGroupHomeWidget) target.title else defaultNewFolderTitle(components)
    val groupID = if (target is AppGroupHomeWidget) {
        target.id
    } else {
        newWidgetIDOrShowError(groupTitle) ?: return false
    }
    val saved = updateSelectedPage { currentPage ->
        currentPage.withCombinedAppGroup(sourceWidgetID, targetWidgetID, groupID, groupTitle, components)
    }
    if (saved && createdNewFolder) {
        val created = homeConfiguration?.pages?.firstOrNull { it.id == page.id }
            ?.findWidget(groupID) as? AppGroupHomeWidget
        if (created != null) {
            showAppGroupContents(created, startRenaming = true)
        }
    }
    return saved
}

/** PL-6.8: TalkBack "Move onto page" — pick any page by name or create a New page (DR-2). */
internal fun DikcizHomeActivity.showTalkBackMoveOntoPageDialog(widgetID: String) {
    val configuration = homeConfiguration ?: return
    val sourcePage = configuration.selectedPage() ?: return
    val widget = sourcePage.findWidget(widgetID) ?: return
    dragBlockedState(widget)?.let { blocked ->
        showDragBlockedNotice(blocked, widget)
        return
    }
    val otherPages = configuration.pages.filter { it.id != sourcePage.id }
    val canAddNewPage = configuration.pages.size < configuration.limits.maxPages
    val choices = buildList<Pair<String, () -> Unit>> {
        otherPages.forEach { p ->
            val label = if (p.locked) {
                "${p.title} (${getString(R.string.dikciz_page_overview_locked_tag)})"
            } else {
                p.title
            }
            add(label to { talkBackMoveWidgetToTargetPage(widgetID, p.id); Unit })
        }
        if (canAddNewPage) {
            add(getString(R.string.dikciz_drag_move_to_new_page) to {
                talkBackMoveWidgetToNewPage(widgetID)
                Unit
            })
        }
    }
    if (choices.isEmpty()) {
        showDropRejection(DropRejection.OutOfBounds, null)
        return
    }
    showTalkBackChoiceSheet(R.string.dikciz_drag_move_onto_page, choices)
}

internal fun DikcizHomeActivity.talkBackMoveWidgetToTargetPage(
    widgetID: String,
    targetPageID: String,
): Boolean {
    val configuration = homeConfiguration ?: return false
    val sourcePage = configuration.selectedPage() ?: return false
    val targetPage = configuration.pages.firstOrNull { it.id == targetPageID } ?: return false
    val widget = sourcePage.findWidget(widgetID) ?: return false
    if (targetPage.locked) {
        showDragBlockedNotice(BlockedState.PageLocked, widget, pageID = targetPage.id)
        return false
    }
    val placement = DikcizGridLayoutEngine.placePreferredSpan(
        grid = nativeGrid(),
        occupied = targetPage.occupiedCells(),
        preferred = DikcizGridSpan(widget.cell.columnSpan, widget.cell.rowSpan),
        requireLatticeSpan = widget is AppHomeWidget || widget is AppGroupHomeWidget,
    )
    if (placement is DikcizGridPlacement.Rejected) {
        showGridFailureMessage(placement.failure)
        return false
    }
    val cell = (placement as DikcizGridPlacement.Placed).rectangle
    var applied = false
    val saved = updateConfiguration { current ->
        val src = current.pages.firstOrNull { it.id == sourcePage.id }
        val dst = current.pages.firstOrNull { it.id == targetPage.id }
        val item = src?.findWidget(widgetID)
        if (src == null || dst == null || src.locked || dst.locked || item == null || item.locked ||
            dst.widgets.any { it.cell.overlaps(cell) }
        ) {
            current
        } else {
            applied = true
            current
                .replacePage(src.id) { p -> p.copy(widgets = p.widgets.filterNot { it.id == widgetID }) }
                .replacePage(dst.id) { p -> p.copy(widgets = p.widgets + item.withCell(cell)) }
                .copy(selectedPageID = dst.id)
        }
    }
    if (!saved || !applied) {
        showDropRejection(DropRejection.Collision, null)
    }
    return saved && applied
}

internal fun DikcizHomeActivity.talkBackMoveWidgetToNewPage(widgetID: String): Boolean {
    val configuration = homeConfiguration ?: return false
    val sourcePage = configuration.selectedPage() ?: return false
    val widget = sourcePage.findWidget(widgetID) ?: return false
    if (sourcePage.locked || widget.locked) {
        showDragBlockedNotice(
            if (sourcePage.locked) BlockedState.PageLocked else BlockedState.WidgetLocked,
            widget,
        )
        return false
    }
    val nextColumn = (configuration.pages.maxOfOrNull { it.position.column } ?: 0) + 1
    val newId = newPageID()
    val pageTitle = getString(R.string.dikciz_new_page)
    val cell = DikcizGridRectangle(
        column = 0,
        row = 0,
        columnSpan = widget.cell.columnSpan.coerceAtMost(configuration.nativeGrid.columns),
        rowSpan = widget.cell.rowSpan.coerceAtMost(configuration.nativeGrid.rows),
    )
    var applied = false
    val saved = updateConfiguration { current ->
        val src = current.pages.firstOrNull { it.id == sourcePage.id }
        val item = src?.findWidget(widgetID)
        val withNew = org.fossify.home.dikciz.home.PageOverviewModel.createPageAt(
            configuration = current,
            column = nextColumn,
            row = sourcePage.position.row,
            id = newId,
            title = pageTitle,
        )
        if (src == null || item == null || src.locked || item.locked || withNew == null) {
            current
        } else {
            applied = true
            withNew
                .replacePage(src.id) { p -> p.copy(widgets = p.widgets.filterNot { it.id == widgetID }) }
                .replacePage(newId) { p -> p.copy(widgets = listOf(item.withCell(cell))) }
                .copy(selectedPageID = newId)
        }
    }
    if (!saved || !applied) {
        showDropRejection(DropRejection.OutOfBounds, null)
    }
    return saved && applied
}

/** PL-6.8: TalkBack "Move onto page" for a folder member inside [FolderPanelView]. */
internal fun DikcizHomeActivity.showTalkBackGroupMemberOntoPageDialog(
    sourcePageID: String,
    groupID: String,
    application: DikcizLaunchableApp,
) {
    val configuration = homeConfiguration ?: return
    val pages = configuration.pages
    showTalkBackChoiceSheet(
        titleRes = R.string.dikciz_drag_move_onto_page,
        choices = pages.map { targetPage ->
            val label = if (targetPage.locked) {
                "${targetPage.title} (${getString(R.string.dikciz_page_overview_locked_tag)})"
            } else {
                targetPage.title
            }
            label to {
                if (targetPage.locked) {
                    showDragBlockedNotice(BlockedState.PageLocked, pageID = targetPage.id)
                } else {
                    moveAppGroupMemberToPage(
                        pageID = sourcePageID,
                        groupID = groupID,
                        application = application,
                        cell = null,
                        targetPageID = targetPage.id,
                    )
                }
            }
        },
    )
}

/** PL-6.8: TalkBack "Move into folder" for a folder member (move between folders). */
internal fun DikcizHomeActivity.showTalkBackGroupMemberIntoFolderDialog(
    sourcePageID: String,
    groupID: String,
    application: DikcizLaunchableApp,
) {
    val configuration = homeConfiguration ?: return
    val candidates = configuration.pages.filterNot { it.locked }.flatMap { p ->
        p.widgets.filterIsInstance<AppGroupHomeWidget>()
            .filter { !it.locked && !(p.id == sourcePageID && it.id == groupID) }
            .map { p.id to it }
    }
    if (candidates.isEmpty()) {
        UiHaptics.perform(window.decorView, UiHaptic.Refused)
        DikcizMessages.show(this, R.string.dikciz_drag_no_folder_targets, long = true)
        return
    }
    showTalkBackChoiceSheet(
        titleRes = R.string.dikciz_drag_move_into_folder,
        choices = candidates.map { (targetPageId, folder) ->
            folder.title to {
                combineAppGroupMember(
                    sourcePageID = sourcePageID,
                    groupID = groupID,
                    application = application,
                    targetPageID = targetPageId,
                    targetWidgetID = folder.id,
                )
                Unit
            }
        },
    )
}

/**
 * PL-2 drag targets follow the menu table: system apps
 * (not updated) and Frecency itself get no Uninstall
 * target, so a drag never ends in a refusal the menu
 * would not have offered.
 */
internal fun DikcizHomeActivity.dragTopTargetsFor(
    application: DikcizLaunchableApp,
    includeRemove: Boolean = false,
): List<DropTopTarget> {
    val flags = runCatching {
        packageManager.getApplicationInfo(
            application.packageName, 0,
        ).flags
    }.getOrDefault(0)
    val isSystem =
        flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0
    val isUpdated = flags and
        android.content.pm.ApplicationInfo
            .FLAG_UPDATED_SYSTEM_APP != 0
    val canUninstall = application.packageName != packageName &&
        (!isSystem || isUpdated)
    return buildList {
        if (includeRemove) add(DropTopTarget.Remove)
        if (canUninstall) add(DropTopTarget.Uninstall)
        add(DropTopTarget.AppInfo)
    }
}
