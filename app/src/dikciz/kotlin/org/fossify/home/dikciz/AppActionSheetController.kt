package org.fossify.home.dikciz

import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.view.accessibility.AccessibilityNodeInfo
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiHaptic
import org.fossify.home.dikciz.ui.UiHaptics
import org.fossify.home.dikciz.ui.overlay.UiOverlayHost

/**
 * PL-2.3 controller: the hold menu lives in the Home
 * window's overlay host, not a popup window, so it can
 * open while the finger is still down and the touch never
 * changes windows. Single-menu invariant, TalkBack focus
 * in/out, async why-here and shortcut icons, typed
 * callbacks. Zero coupling to `DikcizHomeActivity` — the
 * host implements [AppActionCallbacks] and owns every
 * side effect.
 */
internal interface AppActionCallbacks {
    fun iconFor(request: AppActionRequest): Drawable?
    fun onShortcut(request: AppActionRequest, shortcut: AppShortcutItem)
    fun onShortcutPin(request: AppActionRequest, shortcut: AppShortcutItem)

    /** Hold+move drag on a shortcut row. */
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

    /** Async shortcut icons, off the main thread. */
    fun requestShortcutIcons(
        request: AppActionRequest,
        onLoaded: (Map<String, Drawable>) -> Unit,
    ) {
        onLoaded(emptyMap())
    }
}

internal class AppActionSheetController(
    private val context: Context,
    private val callbacks: AppActionCallbacks,
    private val register: (String, View?) -> Unit,
    private val overlayHost: () -> UiOverlayHost?,
    private val onVisibilityChanged: () -> Unit = {},
) {
    private var entry: UiOverlayHost.Entry? = null
    private var menuView: AppHoldMenuView? = null
    private var anchorView: View? = null
    private var currentRequest: AppActionRequest? = null

    val isShowing: Boolean get() = entry != null

    /** Package of the open menu, for uninstall pruning. */
    val showingPackage: String?
        get() = currentRequest?.target?.packageName

    val showingTarget: AppTargetKey?
        get() = currentRequest?.target

    /**
     * Show the menu anchored to [anchorView] (or to the
     * request's screen bounds when no live view exists,
     * e.g. HTML cells). [fingerDown] keeps the menu inert
     * until [setFingerDown] clears it at the lift. Any
     * prior menu is dismissed first.
     */
    fun show(
        request: AppActionRequest,
        anchorView: View?,
        fingerDown: Boolean = false,
    ) {
        val host = overlayHost() ?: return
        val anchor = anchorView ?: return
        dismissAll(restoreFocus = false)
        // The menu needs the keyboard's space: holding
        // an app in the list dismisses the keyboard
        // (search text stays), else rows sit under it
        // unreachable (PL-2 review emulator).
        context.getSystemService(InputMethodManager::class.java)
            ?.hideSoftInputFromWindow(host.windowToken, 0)
        currentRequest = request
        this.anchorView = anchorView
        val model = AppActionMenuBuilder.buildPopup(request)
        val moreModel = AppActionMenuBuilder.buildMore(request)
        val density = context.resources.displayMetrics.density
        val windowHeightDp = (
            (host.height.takeIf { it > 0 }
                ?: context.resources.displayMetrics.heightPixels) /
                density
            ).toInt()
        lateinit var view: AppHoldMenuView
        view = AppHoldMenuView(
            context = context,
            model = model,
            moreModel = moreModel,
            icon = callbacks.iconFor(request),
            windowHeightDp = windowHeightDp,
            callbacks = AppHoldMenuCallbacks(
            register = register,
            onShortcut = { shortcut ->
                dismissAll(restoreFocus = false)
                callbacks.onShortcut(request, shortcut)
            },
            onShortcutPin = { shortcut ->
                if (model.shortcutPinEnabled) {
                    dismissAll(restoreFocus = false)
                    callbacks.onShortcutPin(request, shortcut)
                }
            },
            onShortcutDragInstall = { shortcut, row ->
                callbacks.onShortcutDragInstall(request, shortcut, row)
            },
            onQuickAction = { item ->
                if (item.enabled) {
                    dismissAll(restoreFocus = false)
                    callbacks.onQuickAction(request, item)
                }
            },
            onMoreAction = { item ->
                if (item.enabled) {
                    dismissAll(restoreFocus = false)
                    callbacks.onMoreAction(request, item)
                }
            },
            onPageChanged = {
                entry?.let { host.repositionMenu(it) }
                onVisibilityChanged()
            },
            ),
        )
        view.inertWhileFingerDown = fingerDown
        menuView = view
        val anchorRect = anchorRectInHost(host, anchor, request)
        entry = host.showMenu(
            card = view,
            name = context.getString(
                R.string.frecency_app_menu_title, request.label,
            ),
            anchor = anchorRect,
            onDismiss = {
                view.unregisterAll()
                if (menuView === view) {
                    menuView = null
                    entry = null
                    currentRequest = null
                }
                onVisibilityChanged()
            },
            handleBack = { view.handleBack() },
        )
        UiHaptics.perform(anchor, UiHaptic.MenuOpens)
        // TalkBack: focus the header and announce. While
        // the finger is down this still only moves
        // accessibility focus, never the touch target.
        view.headerView.post {
            if (menuView === view) {
                view.headerView.requestFocus()
                view.headerView.performAccessibilityAction(
                    AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS,
                    null,
                )
                view.headerView.announceForAccessibility(
                    context.getString(
                        R.string.frecency_app_menu_title,
                        request.label,
                    ),
                )
            }
        }
        callbacks.requestWhy(request)
        callbacks.requestShortcutIcons(request) { icons ->
            if (currentRequest === request) {
                menuView?.updateShortcutIcons(icons)
                entry?.let { host.repositionMenu(it) }
            }
        }
        onVisibilityChanged()
    }

    fun updateShortcuts(
        request: AppActionRequest,
        shortcuts: List<AppShortcutItem>,
    ) {
        if (currentRequest?.target != request.target) return
        currentRequest = request.copy(shortcuts = shortcuts)
        menuView?.updateShortcuts(shortcuts)
        val host = overlayHost() ?: return
        entry?.let { host.repositionMenu(it) }
        callbacks.requestShortcutIcons(
            currentRequest ?: return,
        ) { icons ->
            menuView?.updateShortcutIcons(icons)
        }
        onVisibilityChanged()
    }

    /** The lift: the menu becomes tappable. */
    fun setFingerDown(down: Boolean) {
        menuView?.inertWhileFingerDown = down
    }

    fun updateWhy(request: AppActionRequest, whyText: String?) {
        // Identity, not just target: a stale why from a
        // prior opening must not fill a new menu.
        if (currentRequest === request) {
            menuView?.updateWhy(whyText)
        }
    }

    /**
     * Drag began from the held item or a shortcut row:
     * the menu closes (plan 1.8). The drag itself is
     * routed by the activity dispatch, so removing the
     * menu mid-stream cannot kill it.
     */
    fun dismissForDrag() {
        dismissAll(restoreFocus = false)
    }

    /**
     * Shortcut-row drag: the row inside the menu owns
     * the touch stream, so the menu hides in place and
     * is dismissed when the drag ends. Removing it
     * mid-stream would synthesize CANCEL and kill the
     * drag (P2.3 review B3).
     */
    fun hideForDrag() {
        entry?.container?.visibility = View.INVISIBLE
        menuView?.inertWhileFingerDown = true
    }

    fun restoreAfterDrag() {
        entry?.container?.visibility = View.VISIBLE
        menuView?.inertWhileFingerDown = false
    }

    fun dismissAll(restoreFocus: Boolean = true) {
        val current = entry ?: return
        entry = null
        val view = menuView
        menuView = null
        currentRequest = null
        view?.unregisterAll()
        overlayHost()?.dismiss(current, animate = false)
        if (restoreFocus) restoreAnchorFocus()
        onVisibilityChanged()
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

    private fun anchorRectInHost(
        host: UiOverlayHost,
        anchor: View,
        request: AppActionRequest,
    ): Rect {
        val hostOnScreen = IntArray(2)
        host.getLocationOnScreen(hostOnScreen)
        val bounds = request.anchorBoundsPx
        if (bounds.width > 0f && bounds.height > 0f) {
            return Rect(
                (bounds.left - hostOnScreen[0]).toInt(),
                (bounds.top - hostOnScreen[1]).toInt(),
                (bounds.right - hostOnScreen[0]).toInt(),
                (bounds.bottom - hostOnScreen[1]).toInt(),
            )
        }
        val location = IntArray(2)
        anchor.getLocationOnScreen(location)
        return Rect(
            location[0] - hostOnScreen[0],
            location[1] - hostOnScreen[1],
            location[0] - hostOnScreen[0] + anchor.width,
            location[1] - hostOnScreen[1] + anchor.height,
        )
    }
}
