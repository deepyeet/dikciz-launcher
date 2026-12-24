package org.fossify.home.dikciz

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.Toast
import org.fossify.home.R

/**
 * P2.2-T4 host wiring: builds [AppActionRequest]s from live config
 * and implements [AppActionCallbacks] against existing activity
 * operations. Every surface (drawer, dock, suggestions/frequent,
 * categories, home tile, group member, command sheet, HTML cell)
 * funnels through [showAppMenu]; the old 13-row dialog and the
 * 2-button command-sheet dialog are retired.
 */
internal class AppMenuHost(
    val application: DikcizLaunchableApp,
    val onEdit: (() -> Unit)? = null,
    val onRemove: (() -> Unit)? = null,
    val onCategoryMove: (() -> Unit)? = null,
    val onMoveToPage: (() -> Unit)? = null,
)

internal var DikcizHomeActivity.appMenuContext: AppMenuHost?
    get() = appMenuContextHolder
    set(value) {
        appMenuContextHolder = value
    }

internal fun DikcizHomeActivity.appMenuController(): AppActionSheetController {
    appActionSheetController?.let { return it }
    val controller = AppActionSheetController(
        context = this,
        callbacks = object : AppActionCallbacks {
            override fun iconFor(request: AppActionRequest): Drawable? {
                val application = appMenuContext?.application
                val component = application?.component
                val icon = component?.let {
                    appIconCache.icon(it, densityPixels(HEADER_ICON_DP))
                        ?: appIconCache.packageIcon(
                            it.packageName, densityPixels(HEADER_ICON_DP),
                        )
                }
                return AppShortcutFetcher.badgedIcon(
                    this@appMenuController, request.target, icon,
                )
            }

            override fun onShortcut(
                request: AppActionRequest,
                shortcut: AppShortcutItem,
            ) {
                val bounds = Rect(
                    request.anchorBoundsPx.left.toInt(),
                    request.anchorBoundsPx.top.toInt(),
                    request.anchorBoundsPx.right.toInt(),
                    request.anchorBoundsPx.bottom.toInt(),
                )
                if (AppShortcutFetcher.launchShortcut(
                        this@appMenuController, shortcut, bounds,
                    )
                ) {
                    // R-1 audit: shortcut starts bypass
                    // recordLaunchEvent; end the graph
                    // session, never link across one.
                    DikcizGraphSessionHooks.notifyUnknownStart()
                } else {
                    Toast.makeText(
                        this@appMenuController,
                        getString(
                            R.string.dikciz_app_action_outcome_target_unavailable,
                            shortcut.label,
                        ),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }

            override fun onShortcutPin(
                request: AppActionRequest,
                shortcut: AppShortcutItem,
            ) {
                val application = appMenuContext?.application ?: return
                addShortcutTile(application, shortcut.id, shortcut.label)
            }

            override fun onShortcutDragInstall(
                request: AppActionRequest,
                shortcut: AppShortcutItem,
                view: View,
            ) {
                val application = appMenuContext?.application ?: return
                installExternalDragSource(
                    view = view,
                    application = application,
                    surface = InteractionSurface.PopupShortcut,
                    shortcutId = shortcut.id,
                    shortcutLabel = shortcut.label,
                    onTap = {
                        appActionSheetController?.dismissAll(
                            restoreFocus = false,
                        )
                        onShortcut(request, shortcut)
                    },
                    // Hold+release in the popup: stay open.
                    onHoldRelease = {},
                    // P2.3 review B3: the popup window owns
                    // this touch stream. Hide it while
                    // dragging; dismiss only after the drop,
                    // restore after a cancel. Dismissing at
                    // drag start synthesized ACTION_CANCEL
                    // and killed the drag immediately.
                    ownsTouchStream = true,
                    onDragStarted = {
                        appActionSheetController?.hideForDrag()
                    },
                    onDragEnded = { finished ->
                        if (finished) {
                            appActionSheetController?.dismissAll(
                                restoreFocus = false,
                            )
                        } else {
                            appActionSheetController
                                ?.restoreAfterDrag()
                        }
                    },
                )
            }

            override fun onQuickAction(
                request: AppActionRequest,
                item: AppQuickActionItem,
            ) = handleAppMenuQuickAction(request, item)

            override fun onMoreAction(
                request: AppActionRequest,
                item: AppMoreActionItem,
            ) = handleAppMenuMoreAction(request, item)

            override fun requestWhy(request: AppActionRequest) {
                val application = appMenuContext?.application ?: return
                dockExecutor.execute {
                    val breakdown = runCatching {
                        val configuration = homeConfiguration?.frecency
                            ?: DikcizFrecencyConfiguration()
                        frecencyBreakdowns(
                            configuration, listOf(application),
                        ).first.firstOrNull()
                    }.getOrNull()
                    val why = breakdown?.whyLabels(
                        System.currentTimeMillis(),
                    )?.joinToString(" · ")
                    mainHandler.post {
                        appActionSheetController?.updateWhy(request, why)
                    }
                }
            }
        },
        register = { semanticId, view ->
            if (view == null) {
                automationViews.remove(semanticId)
            } else {
                registerAutomationView(semanticId, view)
            }
        },
        onVisibilityChanged = { publishAutomationUIRendered() },
    )
    appActionSheetController = controller
    return controller
}

internal fun DikcizHomeActivity.showAppMenu(
    application: DikcizLaunchableApp,
    surface: AppSurface,
    anchorView: View? = null,
    anchorBounds: AppAnchorBounds = AppAnchorBounds.EMPTY,
    tileId: String? = null,
    pageId: String? = null,
    widgetId: String? = null,
    categoryId: String? = null,
    isWidgetLocked: Boolean = false,
    onEdit: (() -> Unit)? = null,
    onRemove: (() -> Unit)? = null,
    onCategoryMove: (() -> Unit)? = null,
    onMoveToPage: (() -> Unit)? = null,
) {
    // P2.2-F1/DR-1: two lock axes. The target page (explicit
    // pageId, else selected page) alone gates Add/Remove/
    // shortcut-pin and the page-locked notice; the caller's
    // widget-editing lock gates only Edit/chips. Never OR them:
    // a locked widget on an unlocked page must not disable
    // Add to Home or claim the page is locked.
    val targetPageLocked = isTargetPageLocked(pageId)
    // A-14: locked/safe never silently swallows the press — the
    // popup opens with the blocked actions disabled, plus a
    // tactile pulse so the state is felt, not just seen.
    if (targetPageLocked || isWidgetLocked || isSafeMode) {
        anchorView?.performHapticFeedback(
            HapticFeedbackConstants.LONG_PRESS,
        )
    }
    appMenuContext = AppMenuHost(
        application, onEdit, onRemove, onCategoryMove, onMoveToPage,
    )
    val target = application.targetKey()
    val frecency = homeConfiguration?.frecency
    val packageName = application.packageName
    val component = application.componentString
    val serialized = target.serializedKey()
    val applicationInfo = runCatching {
        packageManager.getApplicationInfo(packageName, NO_FLAGS)
    }.getOrNull()
    val isSystem = applicationInfo?.let {
        (it.flags and ApplicationInfo.FLAG_SYSTEM) != NO_FLAGS &&
            (it.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == NO_FLAGS
    } ?: false
    val request = AppActionRequest(
        target = target,
        label = application.label,
        surface = surface,
        anchorBoundsPx = anchorBounds,
        tileId = tileId,
        pageId = pageId,
        widgetId = widgetId,
        categoryId = categoryId,
        isPageLocked = targetPageLocked,
        isWidgetLocked = isWidgetLocked,
        isSafeMode = isSafeMode,
        isSystemApp = isSystem,
        canUninstall = !isSystem,
        shortcuts = AppShortcutFetcher.fetch(this, target),
        frecencyFlags = AppFrecencyFlags(
            isPinned = frecency?.pins?.any {
                it == component || it == packageName || it == serialized
            } == true,
            isDemoted = (frecency?.demotions?.get(packageName) ?: 1.0) < 1.0,
            isDontLearn = packageName in
                (frecency?.dontLearnPackages ?: emptySet()),
            inProjectTray = frecency
                ?.activeTempPins(System.currentTimeMillis())
                ?.any {
                    it.pin == component || it.pin == packageName ||
                        it.pin == serialized
                } == true,
            isHidden = packageName in
                (frecency?.explicitHiddenPackages ?: emptySet()),
            isArchived = packageName in
                (frecency?.archivedPackages ?: emptySet()),
            canForceStop = isForceStopAvailable(),
        ),
    )
    val anchor = anchorView
        ?: widgetId?.let { automationViews[widgetSemanticID(it)] }
        ?: window.decorView
    appMenuController().show(request, anchor)
}

private fun DikcizHomeActivity.handleAppMenuQuickAction(
    request: AppActionRequest,
    item: AppQuickActionItem,
) {
    val application = appMenuContext?.application ?: return
    when (item.action) {
        AppQuickAction.APP_INFO -> {
            if (request.target.isWorkProfile) {
                openWorkProfileAppInfo(request)
            } else {
                beginAppAction(application, DikcizAppActionType.AppInfo)
            }
        }
        AppQuickAction.HOME_TOGGLE -> {
            if (item.isRemove) {
                val remove = appMenuContext?.onRemove
                if (remove != null) {
                    remove()
                } else {
                    request.tileId?.let { deleteTopLevelWidget(it) }
                }
            } else {
                val pageId = request.pageId
                    ?: homeConfiguration?.selectedPage()?.id
                if (pageId != null) addAppShortcut(pageId, application)
            }
        }
        AppQuickAction.UNINSTALL -> {
            if (request.target.isWorkProfile) {
                confirmWorkProfileUninstall(request, application)
            } else {
                beginAppAction(application, DikcizAppActionType.Uninstall)
            }
        }
        AppQuickAction.CATEGORY_MOVE -> appMenuContext?.onCategoryMove?.invoke()
        AppQuickAction.MOVE_TO_PAGE -> appMenuContext?.onMoveToPage?.invoke()
        AppQuickAction.MORE -> Unit
    }
}

private fun DikcizHomeActivity.openWorkProfileAppInfo(
    request: AppActionRequest,
) {
    val handle = AppShortcutFetcher.userHandleFor(this, request.target)
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        .setData(
            Uri.fromParts("package", request.target.packageName, null),
        )
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (handle != null) {
        intent.putExtra(Intent.EXTRA_USER, handle)
    }
    // R2-1: work-profile AppInfo bypasses the runner and
    // recordLaunchEvent; a successful Settings start ends
    // the graph session like the personal-profile path.
    if (runCatching { startActivity(intent) }.isSuccess) {
        DikcizGraphSessionHooks.notifyUnknownStart()
    }
}

private fun DikcizHomeActivity.confirmWorkProfileUninstall(
    request: AppActionRequest,
    application: DikcizLaunchableApp,
) {
    val dialog = panelDialogBuilder()
        .setTitle(R.string.dikciz_app_action_uninstall)
        .setMessage(
            getString(
                R.string.dikciz_app_action_confirm_uninstall,
                application.label,
                application.packageName,
            ),
        )
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .setPositiveButton(R.string.dikciz_app_action_confirm) { _, _ ->
            val handle = AppShortcutFetcher.userHandleFor(
                this, request.target,
            )
            val intent = Intent(Intent.ACTION_DELETE)
                .setData(
                    Uri.fromParts(
                        "package", request.target.packageName, null,
                    ),
                )
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (handle != null) {
                intent.putExtra(Intent.EXTRA_USER, handle)
            }
            // R2-1: as openWorkProfileAppInfo — a
            // successful installer start ends the graph
            // session.
            if (runCatching { startActivity(intent) }.isSuccess) {
                DikcizGraphSessionHooks.notifyUnknownStart()
            }
        }
        .create()
    showActiveDialog(
        dialog,
        hiddenPackage = application.packageName,
    ) { publishAutomationUIRendered() }
}

private fun DikcizHomeActivity.handleAppMenuMoreAction(
    request: AppActionRequest,
    item: AppMoreActionItem,
) {
    val application = appMenuContext?.application ?: return
    val packageName = application.packageName
    val component = application.componentString
    val serialized = request.target.serializedKey()
    val flags = request.frecencyFlags
    when (item.action) {
        AppMoreAction.PIN -> updateFrecencyCorrection { config ->
            config.copy(
                pins = if (flags.isPinned) {
                    config.pins.filter {
                        it != component && it != packageName &&
                            it != serialized
                    }
                } else {
                    (config.pins + serialized).distinct()
                },
            )
        }
        AppMoreAction.DEMOTE -> updateFrecencyCorrection { config ->
            config.copy(
                demotions = if (flags.isDemoted) {
                    config.demotions - packageName
                } else {
                    config.demotions + (packageName to DEMOTED_WEIGHT)
                },
            )
        }
        AppMoreAction.DONT_LEARN -> updateFrecencyCorrection { config ->
            config.copy(
                dontLearn = if (flags.isDontLearn) {
                    config.dontLearn - packageName
                } else {
                    (config.dontLearn + packageName).distinct()
                },
            )
        }
        AppMoreAction.PROJECT_TRAY -> updateFrecencyCorrection { config ->
            config.copy(
                tempPins = if (flags.inProjectTray) {
                    config.tempPins.filter {
                        it.pin != component && it.pin != packageName &&
                            it.pin != serialized
                    }
                } else {
                    config.tempPins.filter {
                        it.pin != component && it.pin != packageName &&
                            it.pin != serialized
                    } + DikcizTempPin(
                        pin = serialized,
                        expiresAtEpochMilliseconds =
                            System.currentTimeMillis() +
                                TRAY_DAYS * DikcizFrecencyScoring.DAY_MILLISECONDS,
                        tray = "project",
                    )
                },
            )
        }
        AppMoreAction.HIDE -> setAppHidden(application, !flags.isHidden)
        AppMoreAction.ARCHIVE -> setAppArchived(application, !flags.isArchived)
        AppMoreAction.EDIT -> appMenuContext?.onEdit?.invoke()
        AppMoreAction.FORCE_STOP ->
            beginAppAction(application, DikcizAppActionType.ForceStop)
    }
}

/**
 * HTML cell entry (P2.2-T3 callback): validate against the
 * installed catalogue + hidden set, then open the popup anchored
 * to the clamped cell rect. Returns false for unknown/hidden so
 * the widget-edit suppression does not engage.
 */
internal fun DikcizHomeActivity.showHtmlAppMenu(
    widget: HtmlHomeWidget,
    widgetFrame: View,
    payload: HtmlWidgetAppMenuBridge.Payload,
    bounds: AppAnchorBounds,
    supersedesWidgetEdit: Boolean = false,
): Boolean {
    val catalogue = launchableApps()
    val keys = catalogue.map { it.targetKey().serializedKey() }.toSet() +
        catalogue.map { it.componentString }
    if (!HtmlWidgetAppMenuBridge.matchesCatalogue(
            payload, keys, hiddenPackages(),
        )
    ) {
        return false
    }
    val application = catalogue.firstOrNull { candidate ->
        candidate.packageName == payload.packageName &&
            candidate.userSerialNumber == payload.userSerial &&
            (payload.componentName == null ||
                candidate.componentString == payload.componentName)
    } ?: return false
    // P2.2-F3 single-overlay invariant: validation succeeded
    // and native widget-edit already fired for this gesture;
    // dismiss it before the app popup opens (never both).
    // Invalid payloads returned above without dismissing.
    if (supersedesWidgetEdit) dismissWidgetEditActions()
    showAppMenu(
        application = application,
        surface = AppSurface.HTML_WIDGET_CELL,
        anchorView = widgetFrame,
        anchorBounds = bounds,
        widgetId = widget.id,
        isWidgetLocked = selectedPageOrWidgetIsLocked(widget.id),
        onEdit = { showWidgetEditActions(widget, widgetFrame) },
    )
    return true
}

/**
 * HTML cell drag entry (P2.3-T4c): identical catalogue /
 * hidden validation to [showHtmlAppMenu]; the drag then
 * runs through the external-drag path (blocked notices,
 * session, top targets, edge page turn).
 */
internal fun DikcizHomeActivity.showHtmlAppDrag(
    payload: HtmlWidgetAppMenuBridge.Payload,
    bounds: AppAnchorBounds,
    supersedesWidgetEdit: Boolean = false,
): Boolean {
    // Finger-down proof (P2.3 review B3): the shared
    // 1000ms since-touch gate is not enough for a drag —
    // a JS timer firing after release would begin a drag
    // with no finger down, and the next tap's UP would
    // commit it. openAppMenu keeps the old gate; a popup
    // after release is harmless.
    if (dragState.activityPointerCount <= 0) {
        return false
    }
    val catalogue = launchableApps()
    val keys = catalogue.map { it.targetKey().serializedKey() }.toSet() +
        catalogue.map { it.componentString }
    if (!HtmlWidgetAppMenuBridge.matchesCatalogue(
            payload, keys, hiddenPackages(),
        )
    ) {
        return false
    }
    val application = catalogue.firstOrNull { candidate ->
        candidate.packageName == payload.packageName &&
            candidate.userSerialNumber == payload.userSerial &&
            (payload.componentName == null ||
                candidate.componentString == payload.componentName)
    } ?: return false
    if (supersedesWidgetEdit) dismissWidgetEditActions()
    return beginExternalDrag(
        application = application,
        surface = InteractionSurface.HtmlAppCell,
        rawX = bounds.centerX,
        rawY = (bounds.top + bounds.bottom) / 2f,
    )
}

private const val HEADER_ICON_DP = 32
private const val NO_FLAGS = 0
private const val DEMOTED_WEIGHT = 0.25
private const val TRAY_DAYS = 7L

/** Home app tile hold-release-still (drag pickup untouched). */
internal fun DikcizHomeActivity.showHomeTileAppMenu(
    widget: AppHomeWidget,
    anchorView: View,
) {
    val component = android.content.ComponentName
        .unflattenFromString(widget.component) ?: return
    val application = launchableApps().firstOrNull {
        it.component == component
    } ?: DikcizLaunchableApp(label = widget.title, component = component)
    // Remove answers to the tile's own page (resolved from
    // config, not assumed selected); Edit to the tile's lock.
    val pageId = homeConfiguration?.pages
        ?.firstOrNull { it.findWidget(widget.id) != null }?.id
    showAppMenu(
        application = application,
        surface = AppSurface.HOME_TILE,
        anchorView = anchorView,
        tileId = widget.id,
        pageId = pageId,
        widgetId = widget.id,
        isWidgetLocked = widget.locked,
        onEdit = { showWidgetEditActions(widget, anchorView) },
        onRemove = { deleteTopLevelWidget(widget.id) },
    )
}

/** P2.2-F1: lock state of the Add-to-Home placement target. */
internal fun DikcizHomeActivity.isTargetPageLocked(pageId: String?): Boolean {
    val configuration = homeConfiguration ?: return true
    return resolveTargetPageLocked(
        pageId = pageId,
        pages = configuration.pages.map { it.id to it.locked },
        selectedPageId = configuration.selectedPageID,
    )
}

/**
 * P2.2-F1 host fail-closed guard (Scope 1 layout mutation):
 * adding/pinning a tile onto a locked target page or in safe
 * mode mutates nothing and gives A-14 locked/safe feedback
 * (toast + haptic), never a silent write or silent no-op.
 * Returns true when the mutation is blocked.
 */
internal fun DikcizHomeActivity.layoutMutationBlocked(pageID: String?): Boolean {
    if (!isSafeMode && !isTargetPageLocked(pageID)) return false
    window.decorView.performHapticFeedback(
        HapticFeedbackConstants.LONG_PRESS,
    )
    Toast.makeText(
        this,
        if (isSafeMode) {
            R.string.frecency_app_menu_safe_mode
        } else {
            R.string.frecency_app_menu_page_locked
        },
        Toast.LENGTH_SHORT,
    ).show()
    return true
}

/**
 * P2.2-F2 (N4): single work-profile UI launch path for
 * Drawer, Command Sheet and Categories. Records frecency
 * activation only on success; failure (paused/quiet work
 * profile, uninstalled) shows standard launch-failure
 * feedback and records nothing — never a silent swallow.
 */
internal fun DikcizHomeActivity.launchWorkAppFromUI(
    target: AppTargetKey,
    label: String,
    source: DikcizLaunchSource,
    queryLength: Int = 0,
    rankShown: Int = -1,
): Boolean {
    val launched = AppShortcutFetcher.launchApp(this, target, null)
    if (launched) {
        recordLaunchEvent(
            target.packageName, source,
            queryLength = queryLength,
            rankShown = rankShown,
            graphKey = target.serializedKey(),
        )
    } else {
        Toast.makeText(
            this,
            getString(
                R.string.dikciz_app_action_outcome_target_unavailable,
                label,
            ),
            Toast.LENGTH_LONG,
        ).show()
    }
    return launched
}

