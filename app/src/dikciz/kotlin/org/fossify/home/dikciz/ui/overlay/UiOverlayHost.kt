package org.fossify.home.dikciz.ui.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.WindowInsetsCompat
import kotlin.math.abs
import org.fossify.home.dikciz.DikcizAccessibilityActions
import org.fossify.home.dikciz.ui.UiFocusReturn
import org.fossify.home.dikciz.ui.UiMotion
import org.fossify.home.dikciz.ui.UiProgressTransition
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.uiDp
import org.fossify.home.dikciz.ui.uiEdgeInsets

internal enum class UiOverlayKind {
    Menu,
    Sheet,
    Dialog,
    Message,
}

/**
 * PL-1.6: the one floating layer (plan 1.7). Menu, sheet,
 * dialog and message lie inside the Home window, not in
 * separate windows, so a menu can open while the finger is
 * down and the touch never changes windows. This host alone
 * decides about Back, focus, dimming and what happens on
 * pause, rotation or Home.
 *
 * Stack rules (plan 4, PL-1): one stack; a new menu closes
 * an open menu; a dialog may lie above a sheet, never above
 * a dialog (a second dialog queues); messages replace.
 * Back closes the uppermost element; with the Back gesture
 * it shrinks with the finger and returns if let go early
 * ([setBackProgress] / [cancelBackProgress]).
 *
 * Home, screen off, rotation, split screen: menus and
 * messages close ([onHostPause]); a dialog with input stays
 * and keeps the input (the activity handles rotation via
 * configChanges, so the host and its views survive).
 *
 * TalkBack: the layer has a name, focus goes in and returns
 * to where it came from, and what lies below cannot be
 * reached while a modal element is up.
 *
 * Dimming: menu 0% (only a shadow), sheet and dialog 40%
 * light, 60% dark.
 *
 * Width and place: a dialog is the host width minus 32dp,
 * at most 560dp, centred. A message lies above every other
 * element and never covers a sheet's choices: with only a
 * sheet up its lower edge is 8dp above the sheet, else 16dp
 * above the keyboard or the bottom system bar.
 *
 * Flagged for independent review (Sonnet-class unit).
 */
internal class UiOverlayHost(context: Context) : FrameLayout(context) {

    internal class Entry(
        val kind: UiOverlayKind,
        val name: String,
        val container: FrameLayout,
        val card: View,
        val cancellable: Boolean,
        val hasInput: Boolean,
        val modal: Boolean = true,
    ) {
        /** Focus to return to on dismiss; set by push(). */
        var previousFocus: View? = null

        /** Dismiss callback; set by push(). */
        var onDismiss: () -> Unit = {}

        /** Second-page menus consume Back before closing. */
        var handleBack: (() -> Boolean)? = null

        /** Menu anchor in host coordinates, for repositioning. */
        var anchor: Rect? = null

        /** Message timeout, removed on dismiss. */
        var timeout: Runnable? = null

        /** Sheet bottom padding without the system bar. */
        var basePaddingBottom: Int = 0

        /** PL-10.7 F4: a Home intent closes it (folder panel, widget picker). */
        var closesOnHome: Boolean = false
    }

    private class QueuedDialog(
        val card: View,
        val name: String,
        val cancellable: Boolean,
        val onDismiss: () -> Unit,
    )

    private val stack = mutableListOf<Entry>()
    /** Dismissed and still fading out: their rows are no place to return to. */
    private val closing = mutableListOf<Entry>()
    /** Where the last closed layer came from, for a layer opened in the same turn. */
    private var lastReturnTarget: View? = null
    private val dialogQueue = ArrayDeque<QueuedDialog>()
    private var imeBottomPx: Int = 0
    private var systemTopPx: Int = 0
    private var systemBottomPx: Int = 0
    private var systemLeftPx: Int = 0
    private var systemRightPx: Int = 0
    private var hostFullHeightPx: Int = 0
    private val blockedSiblingStates = mutableMapOf<View, Reach>()
    /** Pages outside this host that cover a sibling, by their names. */
    private val covers = mutableMapOf<String, View>()

    private class Reach(val accessibility: Int, val focus: Int?)

    /** Notified after every stack change (Back registration). */
    var onStackChanged: (() -> Unit)? = null

    val topKind: UiOverlayKind?
        get() = stack.lastOrNull()?.kind
    val isEmpty: Boolean
        get() = stack.isEmpty()
    val depth: Int
        get() = stack.size

    /** A modal element (not just a message) is up. */
    val hasModal: Boolean
        get() = stack.any { it.modal }

    init {
        // The host itself never eats touches; entries do.
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setOnApplyWindowInsetsListener { view, insets ->
            applyWindowInsets(
                WindowInsetsCompat.toWindowInsetsCompat(insets, view),
            )
            insets
        }
    }

    // --- showing -------------------------------------------------

    fun showMenu(
        card: View,
        name: String,
        anchor: Rect? = null,
        onDismiss: () -> Unit = {},
        handleBack: (() -> Boolean)? = null,
    ): Entry {
        // A new menu closes an open menu.
        stack.filter { it.kind == UiOverlayKind.Menu }
            .forEach { dismiss(it, animate = false) }
        val container = container(scrimAlpha = 0)
        container.addView(card, menuLayoutParams(anchor))
        if (anchor != null) {
            positionMenu(card, anchor)
        }
        return push(
            UiOverlayKind.Menu,
            name,
            container,
            card,
            cancellable = true,
            hasInput = false,
            onDismiss = onDismiss,
            handleBack = handleBack,
            anchor = anchor,
        )
    }

    fun showSheet(
        card: View,
        name: String,
        onDismiss: () -> Unit = {},
    ): Entry {
        val container = container(scrimAlpha = scrimAlpha())
        val params = LayoutParams(
            sheetWidth(),
            LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
        )
        container.addView(card, params)
        val entry = push(
            UiOverlayKind.Sheet,
            name,
            container,
            card,
            cancellable = true,
            hasInput = containsInput(card),
            onDismiss = onDismiss,
        )
        installSheetDrag(entry)
        return entry
    }

    private fun sheetWidth(hostWidthPx: Int = width): Int = if (hostWidthPx > 0) {
        minOf(
            (hostWidthPx - systemLeftPx - systemRightPx).coerceAtLeast(0),
            uiDp(UiSize.SHEET_MAX_WIDTH_DP),
        )
    } else {
        LayoutParams.MATCH_PARENT
    }

    /** Edges change with rotation or split-screen; a sheet with a fixed width follows. A full-screen panel stays full. */
    private fun fitSheetWidth(card: View, hostWidthPx: Int = width) {
        val params = card.layoutParams
        val fullScreen = params.height == LayoutParams.MATCH_PARENT
        if (fullScreen) return
        val wanted = sheetWidth(hostWidthPx)
        if (wanted > 0 && params.width != wanted) {
            params.width = wanted
            card.layoutParams = params
        }
    }

    fun showFullScreenPanel(
        panel: View,
        name: String,
        onDismiss: () -> Unit = {},
    ): Entry {
        val container = container(scrimAlpha = scrimAlpha())
        container.addView(
            panel,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
        return push(
            UiOverlayKind.Sheet,
            name,
            container,
            panel,
            cancellable = true,
            hasInput = containsInput(panel),
            onDismiss = onDismiss,
        )
    }

    fun showDialog(
        card: View,
        name: String,
        cancellable: Boolean = true,
        onDismiss: () -> Unit = {},
    ): Entry? {
        if (stack.any { it.kind == UiOverlayKind.Dialog }) {
            // Never above a dialog: queue until it closes.
            dialogQueue.addLast(
                QueuedDialog(card, name, cancellable, onDismiss),
            )
            return null
        }
        val container = container(
            scrimAlpha = scrimAlpha(),
            view = DialogContainer(context),
        )
        val params = LayoutParams(
            LayoutParams.WRAP_CONTENT,
            LayoutParams.WRAP_CONTENT,
            Gravity.CENTER,
        )
        container.addView(card, params)
        return push(
            UiOverlayKind.Dialog,
            name,
            container,
            card,
            cancellable = cancellable,
            hasInput = containsInput(card),
            onDismiss = onDismiss,
        )
    }

    fun showMessage(
        card: View,
        name: String,
        timeoutMs: Long = MESSAGE_TIMEOUT_MS,
        onDismiss: () -> Unit = {},
    ): Entry {
        stack.filter { it.kind == UiOverlayKind.Message }
            .forEach { dismiss(it, animate = false) }
        val container = container(scrimAlpha = 0)
        container.isClickable = false
        val params = LayoutParams(
            LayoutParams.WRAP_CONTENT,
            LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
        ).apply {
            // The bottom margin is set by placeMessage().
            marginStart = uiDp(UiSize.SCREEN_MARGIN_DP)
            marginEnd = uiDp(UiSize.SCREEN_MARGIN_DP)
        }
        container.addView(card, params)
        val entry = push(
            UiOverlayKind.Message,
            name,
            container,
            card,
            cancellable = false,
            hasInput = false,
            onDismiss = onDismiss,
            modal = false,
        )
        if (timeoutMs > 0) {
            val timeout = Runnable { dismiss(entry) }
            entry.timeout = timeout
            card.postDelayed(timeout, timeoutMs)
        }
        card.announceForAccessibility(name)
        return entry
    }

    // --- closing -------------------------------------------------

    fun dismiss(entry: Entry, animate: Boolean = true) {
        if (!stack.remove(entry)) return
        closing += entry
        lastReturnTarget = entry.previousFocus
        post { lastReturnTarget = null }
        entry.timeout?.let { entry.card.removeCallbacks(it) }
        entry.timeout = null
        // A fading card must not take a second tap: disable
        // its controls and swallow scrim touches until gone.
        disableTree(entry.card)
        entry.container.setOnClickListener(null)
        // Clickable but not focusable: swallows scrim
        // touches until gone without a TalkBack stop.
        entry.container.isClickable = true
        entry.container.isFocusable = false
        // A message above a closing sheet moves down.
        requestLayout()
        val finish = {
            removeView(entry.container)
            closing -= entry
            entry.onDismiss()
            refreshAccessibility()
            // Return focus only when no newer modal owns it: below
            // the top one, or inside it (a dialog over a sheet).
            val top = stack.lastOrNull { it.modal }
            entry.previousFocus
                ?.takeIf { top == null || UiFocusReturn.isInside(it, top.container) }
                // A page opened from the layer covers the place it came from.
                ?.takeIf { from -> covers.values.none { UiFocusReturn.isInside(from, it) } }
                ?.let(UiFocusReturn::to)
            onStackChanged?.invoke()
            if (entry.kind == UiOverlayKind.Dialog &&
                dialogQueue.isNotEmpty()
            ) {
                val queued = dialogQueue.removeFirst()
                showDialog(
                    queued.card,
                    queued.name,
                    queued.cancellable,
                    queued.onDismiss,
                )
            }
        }
        if (animate && entry.container.isAttachedToWindow) {
            val reduced = UiMotion.reducedMotion(context)
            entry.card.animate()
                .alpha(0f)
                .setDuration(
                    UiMotion.durationMs(UiMotion.OUT_MS, reduced),
                )
                .setInterpolator(UiMotion.outInterpolator)
                .withEndAction(finish)
                .start()
        } else {
            finish()
        }
        onStackChanged?.invoke()
    }

    fun dismissTop(): Boolean {
        val top = stack.lastOrNull() ?: return false
        dismiss(top)
        return true
    }

    fun dismissAll(animate: Boolean = false) {
        // Clear the queue first so dismissing the dialog
        // cannot resurrect a queued one past dismissAll;
        // queued callers still hear their dismissal.
        val queued = dialogQueue.toList()
        dialogQueue.clear()
        stack.toList().reversed().forEach { dismiss(it, animate) }
        queued.forEach { it.onDismiss() }
    }

    /**
     * Back closes the uppermost element. A menu with a
     * second page consumes Back first (returns to page one).
     * Returns false when nothing is up, so the host activity
     * runs its own Back.
     */
    fun handleBack(): Boolean {
        // A message is not modal: Back belongs to what is
        // below it (drawer, keyboard, settings), never to
        // dismissing the message itself.
        val top = stack.lastOrNull { it.modal } ?: return false
        if (top.handleBack?.invoke() == true) {
            resetBackProgress(top)
            return true
        }
        if (!top.cancellable) {
            resetBackProgress(top)
            return true
        }
        dismiss(top)
        return true
    }

    private fun resetBackProgress(entry: Entry) {
        entry.card.animate().cancel()
        entry.card.scaleX = 1f
        entry.card.scaleY = 1f
        entry.card.alpha = 1f
    }

    private fun topCancellableModal(): Entry? =
        stack.lastOrNull { it.modal }?.takeIf { it.cancellable }

    /** Predictive Back: shrink with the finger (fade-only in reduced motion). */
    fun setBackProgress(progress: Float) {
        val top = topCancellableModal() ?: return
        val clamped = progress.coerceIn(0f, 1f)
        if (!UiMotion.reducedMotion(context)) {
            val scale = 1f - BACK_SHRINK * clamped
            top.card.scaleX = scale
            top.card.scaleY = scale
        }
        top.card.alpha = 1f - BACK_FADE * clamped
    }

    /** Let go early: the element returns. */
    fun cancelBackProgress() {
        val top = topCancellableModal() ?: return
        val reduced = UiMotion.reducedMotion(context)
        top.card.animate()
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(UiMotion.durationMs(UiMotion.QUICK_MS, reduced))
            .setInterpolator(UiMotion.inInterpolator)
            .start()
    }

    /**
     * Pause / Home / screen off / rotation / split screen:
     * menus and messages close; a dialog with input stays
     * and keeps the input; a sheet without input closes.
     */
    fun onHostPause() {
        stack.toList().forEach { entry ->
            when (entry.kind) {
                UiOverlayKind.Menu,
                UiOverlayKind.Message -> dismiss(entry, animate = false)
                UiOverlayKind.Sheet ->
                    if (!entry.hasInput) dismiss(entry, animate = false)
                UiOverlayKind.Dialog -> Unit
            }
        }
    }

    /**
     * PL-10.7 F4: a Home intent while Home is up closes the folder panel and the
     * widget picker (entries flagged by their openers). Confirm dialogs and typed
     * input stay as in [onHostPause]; a folder name being typed is saved by the
     * panel's own dismiss callback, as Back does.
     */
    fun closeForHome() {
        stack.toList().filter { it.closesOnHome }.forEach { dismiss(it, animate = false) }
    }

    // --- internals -----------------------------------------------

    private fun scrimAlpha(): Int =
        if (UiTheme.current.dark) SCRIM_DARK else SCRIM_LIGHT

    /**
     * The dialog width follows the host, not the text, and
     * is recomputed on rotation and split screen.
     */
    private inner class DialogContainer(
        context: Context,
    ) : FrameLayout(context) {
        override fun onMeasure(
            widthMeasureSpec: Int,
            heightMeasureSpec: Int,
        ) {
            val card = getChildAt(0)
            if (card != null && MeasureSpec.getMode(widthMeasureSpec) !=
                MeasureSpec.UNSPECIFIED
            ) {
                val available = MeasureSpec.getSize(widthMeasureSpec) -
                    paddingLeft - paddingRight -
                    2 * uiDp(UiSize.SCREEN_MARGIN_DP)
                card.layoutParams.width = minOf(
                    available,
                    uiDp(UiSize.DIALOG_MAX_WIDTH_DP),
                ).coerceAtLeast(0)
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }

    private fun container(
        scrimAlpha: Int,
        view: FrameLayout = FrameLayout(context),
    ): FrameLayout =
        view.apply {
            layoutParams = LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT,
            )
            if (scrimAlpha > 0) {
                setBackgroundColor(
                    Color.argb(scrimAlpha, 0, 0, 0),
                )
                isClickable = true
            }
        }

    private fun push(
        kind: UiOverlayKind,
        name: String,
        container: FrameLayout,
        card: View,
        cancellable: Boolean,
        hasInput: Boolean,
        onDismiss: () -> Unit,
        handleBack: (() -> Boolean)? = null,
        modal: Boolean = true,
        anchor: Rect? = null,
    ): Entry {
        val entry = Entry(
            kind = kind,
            name = name,
            container = container,
            card = card,
            cancellable = cancellable,
            hasInput = hasInput,
            modal = modal,
        ).apply {
            previousFocus = returnTarget()
            this.onDismiss = onDismiss
            this.handleBack = handleBack
            this.anchor = anchor
        }
        if (modal && cancellable) {
            container.setOnClickListener { view ->
                // Only the scrim itself dismisses, never the card.
                if (view === container) dismiss(entry)
            }
        }
        if (kind == UiOverlayKind.Sheet) {
            entry.basePaddingBottom = card.paddingBottom
        }
        stack += entry
        addView(container)
        // PL-10.2: scrim and card take taps only to keep them from
        // what lies below. As TalkBack stops they would swallow
        // every text inside them.
        if (modal) {
            DikcizAccessibilityActions.quiet(container)
            DikcizAccessibilityActions.quiet(card)
        }
        // A message stays on top of whatever opens after it,
        // or its Undo would be lost under the scrim.
        stack.filter { it.kind == UiOverlayKind.Message }
            .forEach { it.container.bringToFront() }
        refreshAccessibility()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            card.accessibilityPaneTitle = name
        }
        // Modals announce once via accessibilityPaneTitle and carry a visible
        // heading inside; setting card.contentDescription too causes TalkBack
        // to stop on the card and announce the title twice (PL-10.6).
        if (!modal) {
            card.contentDescription = card.contentDescription ?: name
        }
        // Focus goes in for modal elements and returns on
        // dismiss. A message never steals focus (typing in
        // the drawer search must survive a message).
        if (modal) {
            card.post {
                if (entry in stack) {
                    firstFocusable(card)?.requestFocus()
                        ?: card.requestFocus()
                }
            }
        }
        animateIn(card, kind)
        applyInsets()
        onStackChanged?.invoke()
        return entry
    }

    /** Where focus is now; a row of a closing layer stands for where that layer came from. */
    internal fun returnTarget(): View? {
        val focused = rootView?.let(UiFocusReturn::current)
        // A layer that closed just now: the reader has not arrived back yet, and the
        // keyboard may sit on the focusable child of the place.
        lastReturnTarget?.let { last ->
            if (focused == null || UiFocusReturn.isInside(focused, last)) return last
        }
        if (focused == null) return null
        val gone = closing.firstOrNull { UiFocusReturn.isInside(focused, it.container) }
        return gone?.previousFocus ?: focused
    }

    private fun animateIn(card: View, kind: UiOverlayKind) {
        val reduced = UiMotion.reducedMotion(context)
        card.alpha = 0f
        if (!reduced && kind != UiOverlayKind.Message) {
            card.scaleX = IN_SCALE
            card.scaleY = IN_SCALE
        }
        if (kind == UiOverlayKind.Sheet && !reduced) {
            card.translationY = uiDp(UiSize.spacingDp[5]).toFloat()
        }
        card.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .translationY(0f)
            .setDuration(
                UiMotion.durationMs(UiMotion.IN_MS, reduced),
            )
            .setInterpolator(UiMotion.inInterpolator)
            .start()
    }

    private fun menuTargetWidthPx(hostWidthPx: Int = width): Int {
        val usableWidth = (hostWidthPx - systemLeftPx - systemRightPx).takeIf { it > 0 }
            ?: hostWidthPx.takeIf { it > 0 }
            ?: context.resources.displayMetrics.widthPixels
        val maxWidth = minOf(
            uiDp(UiSize.MENU_MAX_WIDTH_DP),
            (usableWidth * UiSize.MENU_MAX_WINDOW_FRACTION).toInt(),
        )
        return maxWidth.coerceAtLeast(uiDp(UiSize.MENU_MIN_WIDTH_DP))
    }

    private fun menuLayoutParams(anchor: Rect?): LayoutParams {
        val params = LayoutParams(
            LayoutParams.WRAP_CONTENT,
            LayoutParams.WRAP_CONTENT,
        )
        params.width = menuTargetWidthPx()
        if (anchor == null) {
            params.gravity = Gravity.CENTER
        }
        return params
    }

    private fun fitMenuWidth(card: View, hostWidthPx: Int = width) {
        val params = card.layoutParams
        val wanted = menuTargetWidthPx(hostWidthPx)
        if (params.width > 0 && params.width != wanted) {
            params.width = wanted
            card.layoutParams = params
        }
    }

    /**
     * Menu placement: below the anchor if there is room,
     * else above, else beside it. It never covers the
     * anchor (plan 1.8).
     */
    /** Reposition a menu card (second page changed height). */
    internal fun repositionMenu(entry: Entry) {
        entry.anchor?.let { positionMenu(entry.card, it) }
    }

    @SuppressLint("RtlHardcoded")
    private fun positionMenu(card: View, anchor: Rect) {
        val placeNow = {
            val params = card.layoutParams as LayoutParams
            val menuWidth = card.width.takeIf { it > 0 }
                ?: params.width
            // Measure unconstrained first: a height cap from
            // a previous placement must not shrink the menu
            // on the second page.
            if (params.height > 0 || card.measuredHeight == 0) {
                params.height = LayoutParams.WRAP_CONTENT
                card.layoutParams = params
                card.measure(
                    View.MeasureSpec.makeMeasureSpec(
                        menuWidth,
                        View.MeasureSpec.EXACTLY,
                    ),
                    View.MeasureSpec.makeMeasureSpec(
                        0,
                        View.MeasureSpec.UNSPECIFIED,
                    ),
                )
            }
            val menuHeight = card.measuredHeight
                .takeIf { it > 0 } ?: card.height
            val margin = uiDp(UiSize.spacingDp[1])
            // The keyboard is not usable menu space
            // (PL-2 review emulator: hold menu in the
            // app list sat under the keyboard with its
            // rows unreachable).
            val usableHeight = (height - systemTopPx - keyboardLiftPx() -
                if (imeBottomPx > 0) 0 else systemBottomPx)
                .coerceAtLeast(0)
            // Placed within the side and top edges, then moved back into the host's own coordinates.
            val placement = UiMenuPlacement.place(
                hostWidth = (width - systemLeftPx - systemRightPx).coerceAtLeast(0),
                hostHeight = usableHeight,
                anchor = Rect(anchor).apply { offset(-systemLeftPx, -systemTopPx) },
                menuWidth = menuWidth,
                menuHeight = menuHeight,
                margin = margin,
            )
            params.topMargin = placement.top + systemTopPx
            params.leftMargin = placement.left + systemLeftPx
            params.height = if (placement.height < menuHeight) {
                placement.height
            } else {
                LayoutParams.WRAP_CONTENT
            }
            params.gravity = Gravity.TOP or Gravity.LEFT
            card.layoutParams = params
            // Grow out of the anchor.
            card.pivotX = (anchor.centerX() - params.leftMargin)
                .toFloat()
            card.pivotY = if (params.topMargin >= anchor.bottom) {
                0f
            } else {
                placement.height.toFloat()
            }
        }
        if (width > 0 && height > 0) {
            placeNow()
        } else {
            card.post(placeNow)
        }
    }

    /**
     * Sheet follows the finger down; release past the
     * threshold (or with speed) dismisses, else it settles
     * back with the kit follow spring ([UiProgressTransition]),
     * taking over the finger's speed (plan 1.5).
     */
    private fun installSheetDrag(entry: Entry) {
        var downY = 0f
        var tracker: VelocityTracker? = null
        var settleFrame: Choreographer.FrameCallback? = null
        fun stopSettle() {
            settleFrame?.let { Choreographer.getInstance().removeFrameCallback(it) }
            settleFrame = null
        }
        entry.card.addOnAttachStateChangeListener(object : OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                stopSettle()
                tracker?.recycle()
                tracker = null
            }
        })
        entry.card.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    // Only claim drags starting in the handle
                    // band; content keeps its own touches.
                    if (event.y > uiDp(SHEET_HANDLE_BAND_DP)) return@setOnTouchListener false
                    stopSettle()
                    view.animate().cancel()
                    downY = event.rawY - view.translationY
                    tracker?.recycle()
                    tracker = VelocityTracker.obtain().apply { addMovement(event) }
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    tracker?.addMovement(event)
                    val delta = (event.rawY - downY).coerceAtLeast(0f)
                    view.translationY = delta
                    true
                }
                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL -> {
                    tracker?.addMovement(event)
                    tracker?.computeCurrentVelocity(1000)
                    val velocityPxPerSec = tracker?.yVelocity ?: 0f
                    tracker?.recycle()
                    tracker = null
                    val delta = view.translationY
                    val flingThresholdPxPerSec = uiDp(SHEET_FLING_DP_PER_SEC).toFloat()
                    // A cancelled gesture settles back; only a
                    // real release past the threshold dismisses.
                    if (event.actionMasked == MotionEvent.ACTION_UP &&
                        (delta > uiDp(SHEET_DISMISS_DP) ||
                            velocityPxPerSec > flingThresholdPxPerSec)
                    ) {
                        dismiss(entry)
                    } else if (UiMotion.reducedMotion(context) || delta <= 0f) {
                        view.translationY = 0f
                        if (event.actionMasked == MotionEvent.ACTION_UP) {
                            view.performClick()
                        }
                    } else {
                        val travel = view.height.takeIf { it > 0 }?.toFloat()
                            ?: uiDp(SHEET_DISMISS_DP).toFloat().coerceAtLeast(1f)
                        val spring = UiProgressTransition(bounce = false)
                        val startProgress = (delta / travel).coerceIn(0f, 1f)
                        val normalizedVel = velocityPxPerSec / travel
                        spring.dragTo(startProgress, normalizedVel)
                        spring.animateTo(0f, normalizedVel)
                        var previous = 0L
                        val callback = object : Choreographer.FrameCallback {
                            override fun doFrame(frameTimeNanos: Long) {
                                val step = if (previous == 0L) {
                                    SHEET_FIRST_STEP_SEC
                                } else {
                                    (frameTimeNanos - previous) / NANOS_PER_SECOND
                                }
                                previous = frameTimeNanos
                                val p = spring.step(step.coerceIn(0f, SHEET_MAX_STEP_SEC))
                                view.translationY = (p * travel).coerceAtLeast(0f)
                                if (spring.settled || abs(p) < SHEET_SETTLE_EPSILON) {
                                    settleFrame = null
                                    view.translationY = 0f
                                } else {
                                    Choreographer.getInstance().postFrameCallback(this)
                                }
                            }
                        }
                        settleFrame = callback
                        Choreographer.getInstance().postFrameCallback(callback)
                    }
                    true
                }
                else -> false
            }
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (imeBottomPx == 0 && h > 0) hostFullHeightPx = h
        if (w != oldw || h != oldh) {
            stack.forEach { entry ->
                when (entry.kind) {
                    UiOverlayKind.Sheet -> fitSheetWidth(entry.card)
                    UiOverlayKind.Menu -> {
                        fitMenuWidth(entry.card)
                        repositionMenu(entry)
                    }
                    else -> Unit
                }
            }
        }
    }

    /**
     * System bar and keyboard insets from the activity root.
     * The host's own inset listener may never fire:
     * fitsSystemWindows siblings consume insets before
     * dispatch reaches this host, so the activity forwards
     * from the root.
     */
    fun applyWindowInsets(insets: WindowInsetsCompat) {
        val bars = insets.uiEdgeInsets()
        systemTopPx = bars.top
        systemBottomPx = bars.bottom
        systemLeftPx = bars.left
        systemRightPx = bars.right
        val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
        if (ime == 0 && height > 0) hostFullHeightPx = height
        imeBottomPx = ime
        applyInsets()
    }

    // A field must stay visible above the keyboard: lift
    // dialog/sheet cards by the IME inset. A dialog also
    // stays inside the system bars. If the window
    // already resized for the keyboard, the host shrank
    // by that much and padding would double-count it.
    private fun keyboardLiftPx(): Int {
        val shrunkBy = (hostFullHeightPx - height)
            .coerceAtLeast(0)
        return (imeBottomPx - shrunkBy).coerceAtLeast(0)
    }

    private fun applyInsets() {
        val lift = keyboardLiftPx()
        // The keyboard covers the bottom system bar.
        val bottomBar = if (imeBottomPx > 0) 0 else systemBottomPx
        stack.forEach { entry ->
            // The scrim keeps the whole window; what can be read or touched stays clear of the side edges.
            if (entry.kind == UiOverlayKind.Dialog) {
                entry.container.setPadding(
                    systemLeftPx,
                    systemTopPx,
                    systemRightPx,
                    maxOf(lift, bottomBar),
                )
            }
            if (entry.kind == UiOverlayKind.Message) {
                entry.container.setPadding(systemLeftPx, 0, systemRightPx, 0)
            }
            if (entry.kind == UiOverlayKind.Sheet) {
                // The sheet reaches the window edge: the bar
                // is padding inside its card. A tall one stops
                // under the status bar; a full-screen panel
                // fills the window and keeps its own edges.
                val fullScreen = entry.card.layoutParams.height == LayoutParams.MATCH_PARENT
                val top = if (fullScreen) 0 else systemTopPx
                entry.container.setPadding(systemLeftPx, top, systemRightPx, lift)
                fitSheetWidth(entry.card)
                val card = entry.card
                card.setPadding(
                    card.paddingLeft,
                    card.paddingTop,
                    card.paddingRight,
                    entry.basePaddingBottom + bottomBar,
                )
            }
        }
        stack.filter { it.kind == UiOverlayKind.Menu }
            .forEach { repositionMenu(it) }
        requestLayout()
    }

    override fun onMeasure(
        widthMeasureSpec: Int,
        heightMeasureSpec: Int,
    ) {
        // Refit open sheets and menus during measure so split-screen /
        // rotation resize takes effect on the first frame, not one frame late.
        val measuredWidth = MeasureSpec.getSize(widthMeasureSpec)
        if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED && measuredWidth > 0) {
            stack.forEach { entry ->
                when (entry.kind) {
                    UiOverlayKind.Sheet -> fitSheetWidth(entry.card, measuredWidth)
                    UiOverlayKind.Menu -> fitMenuWidth(entry.card, measuredWidth)
                    else -> Unit
                }
            }
        }
        // placeMessage() sets the margin after layout; a stale
        // one must not eat into the measure of a shorter window.
        stack.lastOrNull { it.kind == UiOverlayKind.Message }
            ?.card
            ?.let { (it.layoutParams as LayoutParams).bottomMargin = 0 }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onLayout(
        changed: Boolean,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
    ) {
        super.onLayout(changed, left, top, right, bottom)
        placeMessage()
    }

    /**
     * Runs inside every layout pass, so stack, inset and
     * sheet height changes all move the message. The margin
     * is kept in the params for a fading message.
     */
    private fun placeMessage() {
        val card = stack.lastOrNull {
            it.kind == UiOverlayKind.Message
        }?.card ?: return
        val margin = messageBottomMarginPx(card.height)
        (card.layoutParams as LayoutParams).bottomMargin = margin
        val cardBottom = height - margin
        card.layout(
            card.left,
            cardBottom - card.height,
            card.right,
            cardBottom,
        )
    }

    private fun messageBottomMarginPx(messageHeight: Int): Int {
        val inset = if (imeBottomPx > 0) {
            keyboardLiftPx()
        } else {
            systemBottomPx
        }
        val aboveBottom = inset + uiDp(UiSize.SCREEN_MARGIN_DP)
        val modals = stack.filter { it.modal }
        if (modals.isEmpty()) {
            return aboveBottom
        }
        // PL-2 settle (CO-2 S3): a message never covers a
        // modal card's choices or buttons, whatever the
        // modal is. It sits 8dp above the top modal's
        // upper edge; if that would leave the screen, it
        // sits below the card instead when there is room,
        // and only a card filling the window pushes it to
        // the top inset.
        val top = modals.last().card
        val aboveModal = height - top.top +
            uiDp(UiSize.spacingDp[1])
        val maxMargin = height - systemTopPx - messageHeight
        if (aboveModal <= maxMargin) {
            return aboveModal.coerceAtLeast(aboveBottom)
        }
        val belowModal = height - top.bottom -
            uiDp(UiSize.spacingDp[1]) - messageHeight
        if (belowModal >= aboveBottom) {
            return belowModal
        }
        return maxMargin.coerceAtLeast(aboveBottom)
    }

    private fun disableTree(view: View) {
        // Clearing listeners too: performClick (accessibility
        // or semantic tap) bypasses the enabled check.
        view.setOnClickListener(null)
        view.isClickable = false
        view.isEnabled = false
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                disableTree(view.getChildAt(index))
            }
        }
    }

    private fun containsInput(view: View): Boolean {
        if (view is android.widget.EditText) return true
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                if (containsInput(view.getChildAt(index))) return true
            }
        }
        return false
    }

    private fun firstFocusable(view: View): View? {
        if (view.isFocusable && view.visibility == VISIBLE &&
            view !is ViewGroup
        ) {
            return view
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                firstFocusable(view.getChildAt(index))?.let {
                    return it
                }
            }
        }
        return null
    }

    /**
     * While a modal element is up, what lies below cannot be
     * reached by TalkBack: host siblings and lower overlay
     * entries are hidden; only the topmost modal entry (and
     * any message, drawn on top) stays reachable. Sibling states
     * are saved and restored, never flattened to AUTO.
     */
    /**
     * A full page or the app list shown over [sibling] (PL-10.2):
     * what it covers cannot be reached by TalkBack or a keyboard,
     * as with a layer of this host. [covered] null lifts it.
     */
    fun cover(page: String, covered: View?) {
        if (covered == null) covers.remove(page) else covers[page] = covered
        refreshAccessibility()
    }

    private fun refreshAccessibility() {
        val topModalIndex = stack.indexOfLast { it.modal }
        stack.forEachIndexed { index, entry ->
            entry.container.importantForAccessibility =
                if (entry.modal && index < topModalIndex) {
                    IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                } else {
                    IMPORTANT_FOR_ACCESSIBILITY_AUTO
                }
        }
        val parentGroup = parent as? ViewGroup ?: return
        for (index in 0 until parentGroup.childCount) {
            val sibling = parentGroup.getChildAt(index)
            if (sibling === this) continue
            val group = sibling as? ViewGroup
            if (topModalIndex >= 0 || sibling in covers.values) {
                if (sibling !in blockedSiblingStates) {
                    blockedSiblingStates[sibling] =
                        Reach(sibling.importantForAccessibility, group?.descendantFocusability)
                }
                sibling.importantForAccessibility =
                    IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                group?.descendantFocusability = FOCUS_BLOCK_DESCENDANTS
            } else {
                blockedSiblingStates.remove(sibling)?.let { reach ->
                    sibling.importantForAccessibility = reach.accessibility
                    reach.focus?.let { group?.descendantFocusability = it }
                }
            }
        }
    }

    companion object {
        const val MESSAGE_TIMEOUT_MS = 4_000L
        private const val SCRIM_LIGHT = 102 // 40%
        private const val SCRIM_DARK = 153 // 60%
        private const val IN_SCALE = 0.95f
        private const val BACK_SHRINK = 0.08f
        private const val BACK_FADE = 0.2f
        private const val SHEET_HANDLE_BAND_DP = 48
        private const val SHEET_DISMISS_DP = 96
        private const val SHEET_FLING_DP_PER_SEC = 500
        private const val SHEET_FIRST_STEP_SEC = 1f / 60f
        private const val SHEET_MAX_STEP_SEC = 1f / 20f
        private const val NANOS_PER_SECOND = 1_000_000_000f
        private const val SHEET_SETTLE_EPSILON = 0.002f

        /** Find the host installed in an activity root. */
        fun findIn(root: View): UiOverlayHost? {
            if (root is UiOverlayHost) return root
            if (root is ViewGroup) {
                for (index in 0 until root.childCount) {
                    findIn(root.getChildAt(index))?.let { return it }
                }
            }
            return null
        }
    }
}

/**
 * Pure menu placement (plan 1.8): below the anchor if it
 * fits, else above, else beside, else in the larger of
 * the two spaces with its height capped to that space
 * (the rows scroll). It never covers the anchor.
 */
internal object UiMenuPlacement {
    data class Placement(
        val left: Int,
        val top: Int,
        val height: Int,
    )

    fun place(
        hostWidth: Int,
        hostHeight: Int,
        anchor: Rect,
        menuWidth: Int,
        menuHeight: Int,
        margin: Int,
    ): Placement {
        // Free-space hold: the anchor is the whole page.
        // Centre the menu and let it use the available window
        // height on short landscape screens rather than clipping
        // a 4-row Home menu to one row.
        if (anchor.width() > hostWidth * 3 / 4 &&
            anchor.height() > hostHeight * 3 / 5
        ) {
            val height = minOf(
                menuHeight,
                (hostHeight - 2 * margin).coerceAtLeast(0),
            ).coerceAtLeast(0)
            return Placement(
                ((hostWidth - menuWidth) / 2).coerceAtLeast(margin),
                ((hostHeight - height) / 2).coerceAtLeast(margin),
                height,
            )
        }
        val clampedLeft = anchor.left.coerceIn(
            margin,
            (hostWidth - menuWidth - margin).coerceAtLeast(margin),
        )
        val spaceBelow = hostHeight - anchor.bottom - 2 * margin
        val spaceAbove = anchor.top - 2 * margin
        if (menuHeight <= spaceBelow) {
            return Placement(
                clampedLeft,
                anchor.bottom + margin,
                menuHeight,
            )
        }
        if (menuHeight <= spaceAbove) {
            return Placement(
                clampedLeft,
                anchor.top - margin - menuHeight,
                menuHeight,
            )
        }
        val besideRight = (anchor.right + margin).coerceAtLeast(margin)
        val besideLeftEdge = (anchor.left - margin - menuWidth)
            .coerceAtMost(hostWidth - margin - menuWidth)
        val besideLeft = when {
            besideRight + menuWidth <= hostWidth - margin ->
                besideRight
            besideLeftEdge >= margin ->
                besideLeftEdge
            else -> null
        }
        if (besideLeft != null) {
            val height = minOf(
                menuHeight,
                hostHeight - 2 * margin,
            ).coerceAtLeast(0)
            val top = (anchor.centerY() - height / 2).coerceIn(
                margin,
                (hostHeight - height - margin).coerceAtLeast(margin),
            )
            return Placement(besideLeft, top, height)
        }
        return if (spaceBelow >= spaceAbove) {
            Placement(
                clampedLeft,
                anchor.bottom + margin,
                spaceBelow.coerceAtLeast(0),
            )
        } else {
            val height = spaceAbove.coerceAtLeast(0)
            Placement(
                clampedLeft,
                anchor.top - margin - height,
                height,
            )
        }
    }
}
