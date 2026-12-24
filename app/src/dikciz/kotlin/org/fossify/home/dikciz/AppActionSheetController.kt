package org.fossify.home.dikciz

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.PopupWindow
import kotlin.math.roundToInt
import org.fossify.home.R

/**
 * P2.2-T2 controller: single-popup invariant, TalkBack focus
 * in/out, async why-here, typed callbacks. Zero coupling to
 * `DikcizHomeActivity` — the host implements [AppActionCallbacks]
 * and owns every side effect.
 */
internal interface AppActionCallbacks {
    fun iconFor(request: AppActionRequest): Drawable?
    fun onShortcut(request: AppActionRequest, shortcut: AppShortcutItem)
    fun onShortcutPin(request: AppActionRequest, shortcut: AppShortcutItem)

    /** P2.3-T4c: install hold+move drag on a shortcut row. */
    fun onShortcutDragInstall(
        request: AppActionRequest,
        shortcut: AppShortcutItem,
        view: View,
    ) {
    }
    fun onQuickAction(request: AppActionRequest, item: AppQuickActionItem)
    fun onMoreAction(request: AppActionRequest, item: AppMoreActionItem)

    /** Async why-here; call [AppActionSheetController.updateWhy]. */
    fun requestWhy(request: AppActionRequest)
}

internal class AppActionSheetController(
    private val context: Context,
    private val callbacks: AppActionCallbacks,
    private val register: (String, View?) -> Unit,
    private val onVisibilityChanged: () -> Unit = {},
) {
    private var popup: PopupWindow? = null
    private var popupView: AppAnchoredPopupView? = null
    private var moreSheet: AppFrecencyMoreSheet? = null
    private var anchorView: View? = null
    private var currentRequest: AppActionRequest? = null
    private var suppressFocusRestore: Boolean = false

    val isShowing: Boolean
        get() = popup?.isShowing == true || moreSheet != null

    /**
     * Show Layer 1 anchored to [anchorView] (or to the request's
     * screen bounds when no live view exists, e.g. HTML cells).
     * Any prior popup/sheet is dismissed first.
     */
    fun show(request: AppActionRequest, anchorView: View?) {
        // No live anchor = no window to attach to; bail before
        // building/registering a detached popup view.
        val host = anchorView ?: return
        dismissAll(restoreFocus = false)
        currentRequest = request
        this.anchorView = anchorView
        val model = AppActionMenuBuilder.buildPopup(request)
        val view = AppAnchoredPopupView(
            context = context,
            model = model,
            icon = callbacks.iconFor(request),
            register = register,
            onShortcut = { shortcut ->
                dismissAll(restoreFocus = false)
                callbacks.onShortcut(request, shortcut)
            },
            onShortcutPin = { shortcut ->
                // performClick/a11y-click bypass isEnabled;
                // locked/safe pin must stay inert.
                if (model.shortcutPinEnabled) {
                    dismissAll(restoreFocus = false)
                    callbacks.onShortcutPin(request, shortcut)
                }
            },
            onShortcutDragInstall = { shortcut, view ->
                callbacks.onShortcutDragInstall(request, shortcut, view)
            },
            onQuickAction = { item ->
                if (!item.enabled) {
                    // Disabled (locked/safe) rows stay inert
                    // even via performClick/a11y-click.
                } else if (item.action == AppQuickAction.MORE) {
                    showMore(request)
                } else {
                    dismissAll(restoreFocus = false)
                    callbacks.onQuickAction(request, item)
                }
            },
        )
        popupView = view
        val metrics = context.resources.displayMetrics
        val widthPx = minOf(
            dp(AppAnchoredPopupView.POPUP_WIDTH_DP),
            metrics.widthPixels - 2 * dp(AppAnchoredPopupView.INSET_DP),
        ).coerceAtLeast(dp(MIN_WIDTH_DP))
        val maxHeightPx = (metrics.heightPixels * MAX_HEIGHT_FRACTION)
            .roundToInt()
        view.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(maxHeightPx, View.MeasureSpec.AT_MOST),
        )
        val heightPx = view.measuredHeight.coerceAtMost(maxHeightPx)
        val anchorBounds = boundsOf(host, request)
        val visible = Rect()
        host.getWindowVisibleDisplayFrame(visible)
        val placement = AppActionPopupAnchorCalculator.place(
            anchor = anchorBounds,
            popupWidthPx = widthPx,
            popupHeightPx = heightPx,
            safeLeftPx = visible.left,
            safeTopPx = visible.top,
            safeRightPx = visible.right,
            safeBottomPx = visible.bottom,
            insetPx = dp(AppAnchoredPopupView.INSET_DP),
            gapPx = dp(AppAnchoredPopupView.GAP_DP),
        )
        val window = PopupWindow(view, widthPx, heightPx, true).apply {
            isOutsideTouchable = true
            // Reduced motion: no enter/exit animation when the
            // system animator scale is off.
            animationStyle = if (ValueAnimator.areAnimatorsEnabled()) {
                android.R.style.Animation_Dialog
            } else {
                0
            }
            setOnDismissListener {
                view.unregisterAll()
                if (popup === this) {
                    popup = null
                    popupView = null
                    // Back/outside-tap dismissals restore
                    // TalkBack focus to the anchor too, not
                    // only programmatic dismissAll. When a
                    // replacement popup/sheet follows, its
                    // header focus post is queued after this
                    // restore post and wins.
                    if (!suppressFocusRestore) restoreAnchorFocus()
                }
                onVisibilityChanged()
            }
        }
        popup = window
        // showAtLocation takes window coordinates; convert from
        // screen by the host window's own screen offset.
        val hostScreen = IntArray(2)
        host.getLocationOnScreen(hostScreen)
        val hostInWindow = IntArray(2)
        host.getLocationInWindow(hostInWindow)
        val windowOffsetX = hostScreen[0] - hostInWindow[0]
        val windowOffsetY = hostScreen[1] - hostInWindow[1]
        window.showAtLocation(
            host,
            android.view.Gravity.NO_GRAVITY,
            placement.leftPx - windowOffsetX,
            placement.topPx - windowOffsetY,
        )
        // TalkBack: focus the header and announce "<App> actions".
        view.headerView.post {
            view.headerView.requestFocus()
            view.headerView.performAccessibilityAction(
                AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS,
                null,
            )
            view.headerView.announceForAccessibility(
                context.getString(
                    R.string.frecency_app_menu_title, request.label,
                ),
            )
        }
        onVisibilityChanged()
    }

    private fun showMore(request: AppActionRequest) {
        suppressFocusRestore = true
        popup?.dismiss()
        suppressFocusRestore = false
        popup = null
        popupView = null
        val sheet = AppFrecencyMoreSheet(
            context = context,
            model = AppActionMenuBuilder.buildMore(request),
            surface = request.surface,
            register = register,
            onAction = { item -> callbacks.onMoreAction(request, item) },
            onDismissed = {
                if (moreSheet != null) {
                    moreSheet = null
                    restoreAnchorFocus()
                    onVisibilityChanged()
                }
            },
        )
        moreSheet = sheet
        sheet.show()
        callbacks.requestWhy(request)
        onVisibilityChanged()
    }

    fun updateWhy(request: AppActionRequest, whyText: String?) {
        // Identity, not just target: a stale why from a prior
        // opening of the same app must not fill a new sheet.
        if (currentRequest === request) {
            moreSheet?.updateWhy(whyText)
        }
    }

    /**
     * Shortcut drag in flight (P2.3 review B3): hide the
     * popup content without dismissing the window. The
     * touch stream belongs to this window; dismissing it
     * mid-stream synthesizes ACTION_CANCEL to the dragged
     * row and kills the drag. The host dismisses (drop) or
     * restores (cancel) from the drag-ended callback.
     */
    fun hideForDrag() {
        popupView?.alpha = 0f
    }

    fun restoreAfterDrag() {
        popupView?.alpha = 1f
    }

    fun dismissAll(restoreFocus: Boolean = true) {
        // The popup dismiss listener restores focus unless
        // suppressed here (replacement/action routing).
        suppressFocusRestore = !restoreFocus
        popup?.dismiss()
        suppressFocusRestore = false
        popup = null
        popupView = null
        moreSheet?.dismiss()
        moreSheet = null
    }

    private fun restoreAnchorFocus() {
        val anchor = anchorView ?: return
        anchor.post {
            anchor.requestFocus()
            anchor.performAccessibilityAction(
                AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS,
                null,
            )
        }
    }

    private fun boundsOf(
        host: View,
        request: AppActionRequest,
    ): AppAnchorBounds {
        if (request.anchorBoundsPx.width > 0f &&
            request.anchorBoundsPx.height > 0f
        ) {
            return request.anchorBoundsPx
        }
        val location = IntArray(2)
        host.getLocationOnScreen(location)
        return AppAnchorBounds(
            left = location[0].toFloat(),
            top = location[1].toFloat(),
            right = (location[0] + host.width).toFloat(),
            bottom = (location[1] + host.height).toFloat(),
        )
    }

    private fun dp(value: Int): Int =
        LauncherDesignTokens.dpToPx(
            value, context.resources.displayMetrics.density,
        ).coerceAtLeast(1)

    private companion object {
        const val MIN_WIDTH_DP = 240
        const val MAX_HEIGHT_FRACTION = 0.7f
    }
}
