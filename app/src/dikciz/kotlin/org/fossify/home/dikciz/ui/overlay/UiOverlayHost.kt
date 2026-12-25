package org.fossify.home.dikciz.ui.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import org.fossify.home.dikciz.ui.UiMotion
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.uiDp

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
    ) {
        /** Focus to return to on dismiss; set by push(). */
        var previousFocus: View? = null

        /** Dismiss callback; set by push(). */
        var onDismiss: () -> Unit = {}

        /** Second-page menus consume Back before closing. */
        var handleBack: (() -> Boolean)? = null
    }

    private val stack = mutableListOf<Entry>()
    private val dialogQueue = ArrayDeque<() -> Unit>()
    private var imeBottomPx: Int = 0

    /** Notified after every stack change (Back registration). */
    var onStackChanged: (() -> Unit)? = null

    val topKind: UiOverlayKind?
        get() = stack.lastOrNull()?.kind
    val isEmpty: Boolean
        get() = stack.isEmpty()
    val depth: Int
        get() = stack.size

    init {
        // The host itself never eats touches; entries do.
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setOnApplyWindowInsetsListener { _, insets ->
            imeBottomPx = if (Build.VERSION.SDK_INT >=
                Build.VERSION_CODES.R
            ) {
                insets.getInsets(WindowInsets.Type.ime()).bottom
            } else {
                @Suppress("DEPRECATION")
                insets.systemWindowInsetBottom
            }
            applyImeInset()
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
        )
    }

    fun showSheet(
        card: View,
        name: String,
        onDismiss: () -> Unit = {},
    ): Entry {
        val container = container(scrimAlpha = scrimAlpha())
        val params = LayoutParams(
            LayoutParams.MATCH_PARENT,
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

    fun showDialog(
        card: View,
        name: String,
        cancellable: Boolean = true,
        onDismiss: () -> Unit = {},
    ): Entry? {
        if (stack.any { it.kind == UiOverlayKind.Dialog }) {
            // Never above a dialog: queue until it closes.
            dialogQueue.addLast {
                showDialog(card, name, cancellable, onDismiss)
            }
            return null
        }
        val container = container(scrimAlpha = scrimAlpha())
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
            bottomMargin = uiDp(UiSize.spacingDp[4])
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
            card.postDelayed({ dismiss(entry) }, timeoutMs)
        }
        card.announceForAccessibility(name)
        return entry
    }

    // --- closing -------------------------------------------------

    fun dismiss(entry: Entry, animate: Boolean = true) {
        if (!stack.remove(entry)) return
        val finish = {
            removeView(entry.container)
            entry.onDismiss()
            restoreBelowAccessibility()
            entry.previousFocus?.requestFocus()
            onStackChanged?.invoke()
            if (entry.kind == UiOverlayKind.Dialog &&
                dialogQueue.isNotEmpty()
            ) {
                dialogQueue.removeFirst().invoke()
            }
        }
        if (animate && entry.container.isAttachedToWindow) {
            val reduced = UiMotion.reducedMotion(context)
            entry.card.animate()
                .alpha(0f)
                .setDuration(
                    UiMotion.durationMs(UiMotion.OUT_MS, reduced),
                )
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
        stack.toList().reversed().forEach { dismiss(it, animate) }
        dialogQueue.clear()
    }

    /**
     * Back closes the uppermost element. A menu with a
     * second page consumes Back first (returns to page one).
     * Returns false when nothing is up, so the host activity
     * runs its own Back.
     */
    fun handleBack(): Boolean {
        val top = stack.lastOrNull() ?: return false
        if (top.handleBack?.invoke() == true) return true
        if (!top.cancellable &&
            top.kind != UiOverlayKind.Message
        ) {
            return true
        }
        dismiss(top)
        return true
    }

    /** Predictive Back: shrink with the finger. */
    fun setBackProgress(progress: Float) {
        val top = stack.lastOrNull() ?: return
        val scale = 1f - BACK_SHRINK * progress.coerceIn(0f, 1f)
        top.card.scaleX = scale
        top.card.scaleY = scale
        top.card.alpha = 1f - BACK_FADE * progress.coerceIn(0f, 1f)
    }

    /** Let go early: the element returns. */
    fun cancelBackProgress() {
        val top = stack.lastOrNull() ?: return
        top.card.animate()
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(UiMotion.QUICK_MS)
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

    // --- internals -----------------------------------------------

    private fun scrimAlpha(): Int =
        if (UiTheme.current.dark) SCRIM_DARK else SCRIM_LIGHT

    private fun container(scrimAlpha: Int): FrameLayout =
        FrameLayout(context).apply {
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
    ): Entry {
        val entry = Entry(
            kind = kind,
            name = name,
            container = container,
            card = card,
            cancellable = cancellable,
            hasInput = hasInput,
        ).apply {
            previousFocus = rootView?.findFocus()
            this.onDismiss = onDismiss
            this.handleBack = handleBack
        }
        if (modal && cancellable) {
            container.setOnClickListener { view ->
                // Only the scrim itself dismisses, never the card.
                if (view === container) dismiss(entry)
            }
        }
        stack += entry
        addView(container)
        if (modal) blockBelowAccessibility()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            card.accessibilityPaneTitle = name
        }
        card.contentDescription = card.contentDescription ?: name
        // Focus goes in; it returns on dismiss.
        card.post {
            firstFocusable(card)?.requestFocus()
                ?: card.requestFocus()
        }
        animateIn(card, kind)
        applyImeInset()
        onStackChanged?.invoke()
        return entry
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

    private fun menuLayoutParams(anchor: Rect?): LayoutParams {
        val windowWidth = width.takeIf { it > 0 }
            ?: context.resources.displayMetrics.widthPixels
        val maxWidth = minOf(
            uiDp(UiSize.MENU_MAX_WIDTH_DP),
            (windowWidth * UiSize.MENU_MAX_WINDOW_FRACTION).toInt(),
        )
        val params = LayoutParams(
            LayoutParams.WRAP_CONTENT,
            LayoutParams.WRAP_CONTENT,
        )
        params.width = maxWidth.coerceAtLeast(
            uiDp(UiSize.MENU_MIN_WIDTH_DP),
        )
        if (anchor == null) {
            params.gravity = Gravity.CENTER
        }
        return params
    }

    /**
     * Menu placement: below the anchor if there is room,
     * else above, else beside it. It never covers the
     * anchor (plan 1.8).
     */
    private fun positionMenu(card: View, anchor: Rect) {
        card.post {
            val params = card.layoutParams as LayoutParams
            val menuWidth = card.width.takeIf { it > 0 }
                ?: params.width
            val menuHeight = card.height
            val margin = uiDp(UiSize.spacingDp[1])
            val spaceBelow = height - anchor.bottom - margin
            val spaceAbove = anchor.top - margin
            params.topMargin = when {
                menuHeight <= spaceBelow -> anchor.bottom + margin
                menuHeight <= spaceAbove ->
                    anchor.top - margin - menuHeight
                else -> (anchor.centerY() - menuHeight / 2)
                    .coerceIn(margin, (height - menuHeight - margin)
                        .coerceAtLeast(margin))
            }
            params.leftMargin = anchor.left.coerceIn(
                margin,
                (width - menuWidth - margin).coerceAtLeast(margin),
            )
            params.gravity = Gravity.TOP or Gravity.START
            card.layoutParams = params
            // Grow out of the anchor.
            card.pivotX = (anchor.centerX() - params.leftMargin)
                .toFloat()
            card.pivotY = if (params.topMargin >= anchor.bottom) {
                0f
            } else {
                menuHeight.toFloat()
            }
        }
    }

    /**
     * Sheet follows the finger down; release past the
     * threshold (or with speed) dismisses, else it settles
     * back. Drag starts on the card's top handle area.
     */
    private fun installSheetDrag(entry: Entry) {
        var downY = 0f
        var downTime = 0L
        entry.card.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = event.rawY
                    downTime = event.eventTime
                    // Only claim drags starting in the handle
                    // band; content keeps its own touches.
                    event.y <= uiDp(SHEET_HANDLE_BAND_DP)
                }
                MotionEvent.ACTION_MOVE -> {
                    val delta = (event.rawY - downY)
                        .coerceAtLeast(0f)
                    view.translationY = delta
                    true
                }
                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL -> {
                    val delta = view.translationY
                    val elapsed = (event.eventTime - downTime)
                        .coerceAtLeast(1L)
                    val velocity = delta / elapsed
                    if (delta > uiDp(SHEET_DISMISS_DP) ||
                        velocity > SHEET_FLING_PX_PER_MS
                    ) {
                        dismiss(entry)
                    } else {
                        view.animate()
                            .translationY(0f)
                            .setDuration(UiMotion.MOVE_MS)
                            .setInterpolator(UiMotion.moveInterpolator)
                            .start()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun applyImeInset() {
        // A field must stay visible above the keyboard: lift
        // dialog/sheet cards by the IME inset.
        stack.forEach { entry ->
            if (entry.kind == UiOverlayKind.Dialog ||
                entry.kind == UiOverlayKind.Sheet
            ) {
                entry.container.setPadding(0, 0, 0, imeBottomPx)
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
     * reached by TalkBack (siblings of this host).
     */
    private fun blockBelowAccessibility() {
        val parentGroup = parent as? ViewGroup ?: return
        for (index in 0 until parentGroup.childCount) {
            val sibling = parentGroup.getChildAt(index)
            if (sibling !== this) {
                sibling.importantForAccessibility =
                    IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }
        }
    }

    private fun restoreBelowAccessibility() {
        if (stack.any { it.kind != UiOverlayKind.Message }) return
        val parentGroup = parent as? ViewGroup ?: return
        for (index in 0 until parentGroup.childCount) {
            val sibling = parentGroup.getChildAt(index)
            if (sibling !== this) {
                sibling.importantForAccessibility =
                    IMPORTANT_FOR_ACCESSIBILITY_AUTO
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
        private const val SHEET_FLING_PX_PER_MS = 0.5f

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
