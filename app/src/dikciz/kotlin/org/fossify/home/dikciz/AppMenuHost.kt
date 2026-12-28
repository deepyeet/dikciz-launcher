package org.fossify.home.dikciz

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiButtonKind
import org.fossify.home.dikciz.ui.UiField
import org.fossify.home.dikciz.ui.UiHaptic
import org.fossify.home.dikciz.ui.UiHaptics
import org.fossify.home.dikciz.ui.UiIcon
import org.fossify.home.dikciz.ui.UiRow
import org.fossify.home.dikciz.ui.UiRowTrailing
import org.fossify.home.dikciz.ui.overlay.UiDialog
import org.fossify.home.dikciz.ui.overlay.UiDialogAction
import org.fossify.home.dikciz.ui.overlay.UiSheet

/**
 * PL-2 host wiring: builds [AppActionRequest]s from live
 * config and implements [AppActionCallbacks] against
 * existing activity operations. Every surface (drawer,
 * dock, suggestions/frequent, home tile,
 * group member, command sheet, HTML cell) funnels
 * through [showAppMenu]. Undoable actions offer Undo
 * (P-8); uninstall asks only Android's own question.
 */
internal class AppMenuHost(
    val application: DikcizLaunchableApp,
    val onEdit: (() -> Unit)? = null,
    val onRemove: (() -> Unit)? = null,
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
                val started = DikcizOpeningOrigin.from(window.decorView, bounds) {
                    AppShortcutFetcher.launchShortcut(this@appMenuController, shortcut, bounds)
                }
                if (started) {
                    DikcizGraphSessionHooks.notifyUnknownStart()
                } else {
                    DikcizMessages.show(
                        this@appMenuController,
                        getString(
                            R.string
                                .dikciz_app_action_outcome_target_unavailable,
                            shortcut.label,
                        ),
                        long = true,
                    )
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
                    // Hold opens nothing new: the menu is
                    // already open; hold+move drags the
                    // shortcut to Home, closing the menu.
                    onHold = {},
                    onHoldLift = {
                        appActionSheetController
                            ?.setFingerDown(false)
                    },
                    onHoldCancel = {
                        appActionSheetController
                            ?.setFingerDown(false)
                    },
                    onDragStarted = {
                        appActionSheetController?.hideForDrag()
                    },
                    ownsTouchStream = true,
                    onDragEnded = { cancelled ->
                        if (cancelled) {
                            appActionSheetController
                                ?.restoreAfterDrag()
                        } else {
                            appActionSheetController
                                ?.dismissAll(
                                    restoreFocus = false,
                                )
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

            override fun requestShortcutIcons(
                request: AppActionRequest,
                onLoaded: (Map<String, Drawable>) -> Unit,
            ) {
                if (request.shortcuts.isEmpty()) return
                val sizePx = densityPixels(SHORTCUT_ICON_DP)
                dockExecutor.execute {
                    val icons = AppShortcutFetcher.shortcutIcons(
                        this@appMenuController,
                        request.target,
                        request.shortcuts,
                        sizePx,
                    )
                    mainHandler.post { onLoaded(icons) }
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
        overlayHost = { overlayHostOrNull() },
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
    isWidgetLocked: Boolean = false,
    fingerDown: Boolean = false,
    onEdit: (() -> Unit)? = null,
    onRemove: (() -> Unit)? = null,
    onMoveToPage: (() -> Unit)? = null,
) {
    // P2.2-F1/DR-1: two lock axes. The target page (explicit
    // pageId, else selected page) alone gates Add/Remove/
    // shortcut-pin and the page-locked notice; the caller's
    // widget-editing lock gates only Edit/chips. Never OR them.
    val targetPageLocked = isTargetPageLocked(pageId)
    if (targetPageLocked || isWidgetLocked || isSafeMode) {
        anchorView?.let { UiHaptics.perform(it, UiHaptic.Refused) }
    }
    appMenuContext = AppMenuHost(
        application, onEdit, onRemove, onMoveToPage,
    )
    val target = application.targetKey()
    val frecency = homeConfiguration?.frecency
    val packageName = application.packageName
    val applicationInfo = runCatching {
        packageManager.getApplicationInfo(packageName, NO_FLAGS)
    }.getOrNull()
    val flags = applicationInfo?.flags ?: NO_FLAGS
    val isSystem = (flags and ApplicationInfo.FLAG_SYSTEM) != NO_FLAGS
    val isUpdatedSystem =
        (flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != NO_FLAGS
    val request = AppActionRequest(
        target = target,
        label = application.label,
        surface = surface,
        anchorBoundsPx = anchorBounds,
        tileId = tileId,
        pageId = pageId,
        widgetId = widgetId,
        isPageLocked = targetPageLocked,
        isWidgetLocked = isWidgetLocked,
        isSafeMode = isSafeMode,
        isSystemApp = isSystem,
        isUpdatedSystemApp = isUpdatedSystem,
        canUninstall = !isSystem || isUpdatedSystem,
        isSelf = packageName == this.packageName,
        isDisabledApp = applicationInfo?.enabled == false,
        originalLabel = application.originalLabel,
        // Shortcuts load off the main thread (PL-2.3):
        // the menu opens with the rows it has, shortcut
        // rows arrive with their icons. The fetch itself
        // is a binder call, so it stays off the hold path.
        shortcuts = emptyList(),
        frecencyFlags = AppFrecencyFlags(
            isPinned = frecency?.pins?.any {
                pinEntryMatches(it, target)
            } == true,
            isDemoted = frecency?.let {
                it.demotionFor(target) < 1.0
            } == true,
            isDontLearn = frecency?.isDontLearn(target) == true,
            inProjectTray = frecency
                ?.activeTempPins(System.currentTimeMillis())
                ?.any { pinEntryMatches(it.pin, target) } == true,
            isHidden = frecency?.isHidden(target) == true,
            isArchived = frecency?.isArchived(target) == true,
            canForceStop = isForceStopAvailable(),
        ),
    )
    val anchor = anchorView
        ?: widgetId?.let { automationViews[widgetSemanticID(it)] }
        ?: window.decorView
    appMenuController().show(request, anchor, fingerDown)
    // Async shortcut fetch: rows land in the open menu
    // without resetting its page or finger state.
    dockExecutor.execute {
        val shortcuts = AppShortcutFetcher.fetch(this, target)
        if (shortcuts.isEmpty()) return@execute
        mainHandler.post {
            appActionSheetController?.updateShortcuts(
                request,
                shortcuts,
            )
        }
    }
}

private fun DikcizHomeActivity.handleAppMenuQuickAction(
    request: AppActionRequest,
    item: AppQuickActionItem,
) {
    val application = appMenuContext?.application ?: return
    when (item.action) {
        AppQuickAction.APP_INFO -> openAppInfo(request, application)
        AppQuickAction.HOME_TOGGLE -> {
            if (item.isRemove) {
                removeFromHome(request, application)
            } else {
                addToHome(request, application)
            }
        }
        AppQuickAction.EDIT_NAME ->
            showEditAppName(request, application)
        AppQuickAction.UNINSTALL,
        AppQuickAction.UNINSTALL_UPDATES -> {
            // Only Android's own question (plan PL-2.4):
            // no second confirmation of ours.
            if (request.target.isWorkProfile) {
                startDeleteIntent(request)
            } else {
                runAppActionFromUI(
                    application,
                    DikcizAppActionType.Uninstall,
                )
            }
        }
        AppQuickAction.DISABLE -> {
            DikcizMessages.show(
                this,
                R.string.frecency_app_menu_notice_disable,
                long = true,
            )
            openAppInfo(request, application)
        }
        AppQuickAction.SETTINGS -> showSettingsDialog()
        AppQuickAction.UNLOCK_PAGE -> {
            val pageId = request.pageId
                ?: homeConfiguration?.selectedPage()?.id
            if (pageId != null) {
                setPageLocked(pageId, false)
                DikcizMessages.show(
                    this,
                    R.string.frecency_app_menu_page_unlocked,
                )
            }
        }
        AppQuickAction.MOVE_TO_PAGE ->
            appMenuContext?.onMoveToPage?.invoke()
        AppQuickAction.MORE -> Unit
    }
}

private fun DikcizHomeActivity.openAppInfo(
    request: AppActionRequest,
    application: DikcizLaunchableApp,
) {
    if (request.target.isWorkProfile) {
        val handle = AppShortcutFetcher.userHandleFor(
            this, request.target,
        )
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        )
            .setData(
                Uri.fromParts(
                    "package", request.target.packageName, null,
                ),
            )
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (handle != null) {
            intent.putExtra(Intent.EXTRA_USER, handle)
        }
        if (runCatching { startActivity(intent) }.isSuccess) {
            DikcizGraphSessionHooks.notifyUnknownStart()
        } else {
            DikcizMessages.show(
                this,
                getString(
                    R.string
                        .dikciz_app_action_outcome_target_unavailable,
                    application.label,
                ),
                long = true,
            )
        }
    } else {
        beginAppAction(application, DikcizAppActionType.AppInfo)
    }
}

private fun DikcizHomeActivity.startDeleteIntent(
    request: AppActionRequest,
) {
    val handle = AppShortcutFetcher.userHandleFor(this, request.target)
    val intent = Intent(Intent.ACTION_DELETE)
        .setData(
            Uri.fromParts("package", request.target.packageName, null),
        )
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (handle != null) {
        intent.putExtra(Intent.EXTRA_USER, handle)
    }
    if (runCatching { startActivity(intent) }.isSuccess) {
        DikcizGraphSessionHooks.notifyUnknownStart()
    }
}

/**
 * Add to Home: next free place on this page, else the
 * next page with room (plan PL-2.4). Message names the
 * page, with Show and Undo. The app list stays open.
 */
private fun DikcizHomeActivity.addToHome(
    request: AppActionRequest,
    application: DikcizLaunchableApp,
) {
    val configuration = homeConfiguration ?: return
    val startId = request.pageId ?: configuration.selectedPage()?.id
    val pages = configuration.pages
    val startIndex = pages.indexOfFirst { it.id == startId }
        .takeIf { it >= 0 } ?: 0
    val ordered = pages.drop(startIndex) + pages.take(startIndex)
    for (page in ordered) {
        if (page.locked) continue
        val before = homeConfiguration?.pages
            ?.firstOrNull { it.id == page.id }
            ?.widgets?.map { it.id }?.toSet().orEmpty()
        if (addAppShortcut(page.id, application)) {
            val addedId = homeConfiguration?.pages
                ?.firstOrNull { it.id == page.id }
                ?.widgets?.firstOrNull { it.id !in before }?.id
            val pageNumber = pages.indexOfFirst { it.id == page.id } + 1
            DikcizMessages.showActions(
                this,
                getString(
                    R.string.frecency_app_menu_added_page,
                    pageNumber,
                ),
                actionLabel = getString(
                    R.string.frecency_app_menu_show,
                ),
                onAction = {
                    closeAppDrawer()
                    selectPage(page.id)
                },
                secondActionLabel = "Undo",
                onSecondAction = {
                    addedId?.let { removeWidgetFromPage(page.id, it) }
                },
            )
            return
        }
    }
    DikcizMessages.show(
        this,
        R.string.frecency_app_menu_no_room,
        long = true,
    )
}

private fun DikcizHomeActivity.removeFromHome(
    request: AppActionRequest,
    application: DikcizLaunchableApp,
) {
    val remove = appMenuContext?.onRemove
    if (remove != null && request.surface ==
        AppSurface.GROUP_MEMBER
    ) {
        // Group member removal keeps its own confirmation.
        remove()
        return
    }
    val tileId = request.tileId
    val configuration = homeConfiguration
    val page = configuration?.pages?.firstOrNull { candidate ->
        candidate.widgets.any { it.id == tileId }
    }
    val widget = page?.widgets?.firstOrNull { it.id == tileId }
    if (page == null || widget == null) {
        remove?.invoke()
        return
    }
    if (removeWidgetFromPage(page.id, widget.id)) {
        offerWidgetRemovalUndo(
            page.id, page.widgets.indexOfFirst { it.id == widget.id }, widget, name = application.label,
        )
    }
}

/** Remove one widget from its own page, not just selected. */
internal fun DikcizHomeActivity.removeWidgetFromPage(
    pageId: String,
    widgetId: String,
): Boolean {
    val page = homeConfiguration?.pages
        ?.firstOrNull { it.id == pageId } ?: return false
    if (page.locked) {
        layoutMutationBlocked(pageId)
        return false
    }
    return updateConfiguration { configuration ->
        configuration.replacePage(pageId) { current ->
            current.copy(
                widgets = current.widgets.filterNot {
                    it.id == widgetId
                },
            )
        }
    }
}

private fun DikcizHomeActivity.handleAppMenuMoreAction(
    request: AppActionRequest,
    item: AppMoreActionItem,
) {
    val application = appMenuContext?.application ?: return
    val flags = request.frecencyFlags
    when (item.action) {
        AppMoreAction.PIN -> togglePin(request, application, flags)
        AppMoreAction.DEMOTE -> toggleDemote(request, application, flags)
        AppMoreAction.DONT_LEARN ->
            toggleDontLearn(request, application, flags)
        AppMoreAction.ADD_CATEGORY ->
            showAddToCategory(request, application)
        AppMoreAction.ADD_FOLDER ->
            showAddToFolder(request, application)
        AppMoreAction.HIDE -> {
            setAppHidden(application, !flags.isHidden, showMessage = false)
            DikcizMessages.showUndo(
                this,
                getString(
                    if (flags.isHidden) {
                        R.string.dikciz_app_unhidden
                    } else {
                        R.string.dikciz_app_hidden
                    },
                    application.label,
                ),
            ) {
                setAppHidden(application, flags.isHidden, showMessage = false)
            }
        }
        AppMoreAction.ARCHIVE -> {
            setAppArchived(application, !flags.isArchived, showMessage = false)
            DikcizMessages.showUndo(
                this,
                getString(
                    if (flags.isArchived) {
                        R.string.dikciz_app_unarchived
                    } else {
                        R.string.dikciz_app_archived
                    },
                    application.label,
                ),
            ) {
                setAppArchived(application, flags.isArchived, showMessage = false)
            }
        }
        AppMoreAction.NOTIFICATIONS ->
            openNotificationSettings(request, application)
        AppMoreAction.WIDGETS -> {
            val page = homeConfiguration?.selectedPage() ?: return
            showWidgetPicker(
                target = WidgetInsertionTarget(
                    page.id,
                    page.widgets.size,
                ),
                deletablePage = page,
                initialQuery = application.originalLabel
                    ?: application.label,
            )
        }
        AppMoreAction.STORE -> openInStore(request, application)
        AppMoreAction.PROJECT_TRAY ->
            toggleProjectTray(request, application, flags)
        AppMoreAction.EDIT -> appMenuContext?.onEdit?.invoke()
        AppMoreAction.MOVE_TO_PAGE ->
            appMenuContext?.onMoveToPage?.invoke()
        AppMoreAction.FORCE_STOP -> {
            if (flags.canForceStop &&
                !request.target.isWorkProfile
            ) {
                beginAppAction(
                    application,
                    DikcizAppActionType.ForceStop,
                )
            } else {
                // Android offers Force stop in App info.
                DikcizMessages.show(
                    this,
                    R.string.frecency_app_menu_notice_force_stop,
                    long = true,
                )
                openAppInfo(request, application)
            }
        }
    }
}


private fun DikcizHomeActivity.togglePin(
    request: AppActionRequest,
    application: DikcizLaunchableApp,
    flags: AppFrecencyFlags,
) {
    applyPin(request, application, flags)
    DikcizMessages.showUndo(
        this,
        getString(R.string.frecency_app_menu_always_show) + ": " + application.label,
    ) {
        applyPin(
            request, application,
            flags.copy(isPinned = !flags.isPinned),
        )
    }
}

/** Other copies of the same package (PL-2.6 review). */
internal fun DikcizHomeActivity.otherCopies(
    target: AppTargetKey,
): List<AppTargetKey> = launchableApps()
    .filter {
        it.packageName == target.packageName &&
            it.targetKey() != target
    }
    .map { it.targetKey() }
    .distinct()

private fun DikcizHomeActivity.applyPin(
    request: AppActionRequest,
    @Suppress("UNUSED_PARAMETER") application: DikcizLaunchableApp,
    flags: AppFrecencyFlags,
) {
    val key = request.target.serializedKey()
    val others = otherCopies(request.target)
    updateFrecencyCorrection { config ->
        config.copy(
            pins = if (flags.isPinned) {
                entriesAfterRemoving(
                    config.pins, request.target, others,
                    ::pinEntryMatches,
                ) { it.serializedKey() }
            } else {
                (config.pins + key).distinct()
            },
        )
    }
}


private fun DikcizHomeActivity.toggleDemote(
    request: AppActionRequest,
    application: DikcizLaunchableApp,
    flags: AppFrecencyFlags,
) {
    applyDemote(request, application, flags)
    DikcizMessages.showUndo(
        this,
        getString(R.string.frecency_app_menu_show_less) + ": " + application.label,
    ) {
        applyDemote(
            request, application,
            flags.copy(isDemoted = !flags.isDemoted),
        )
    }
}

private fun DikcizHomeActivity.applyDemote(
    request: AppActionRequest,
    @Suppress("UNUSED_PARAMETER") application: DikcizLaunchableApp,
    flags: AppFrecencyFlags,
) {
    val key = frecencyKeyFor(request.target)
    val others = otherCopies(request.target)
    updateFrecencyCorrection { config ->
        config.copy(
            demotions = if (flags.isDemoted) {
                // An old bare-package demotion also named
                // the other copy: keep it for that copy.
                val kept = config.demotions.filterKeys {
                    !frecencyEntryMatches(it, request.target)
                }
                val shared = config.demotions.entries
                    .firstOrNull {
                        frecencyEntryMatches(it.key, request.target) &&
                            others.any { other ->
                                frecencyEntryMatches(it.key, other)
                            }
                    }
                if (shared == null) {
                    kept
                } else {
                    kept + others
                        .filter {
                            frecencyEntryMatches(shared.key, it)
                        }
                        .associate {
                            frecencyKeyFor(it) to shared.value
                        }
                }
            } else {
                config.demotions + (key to DEMOTED_WEIGHT)
            },
        )
    }
}


private fun DikcizHomeActivity.toggleDontLearn(
    request: AppActionRequest,
    application: DikcizLaunchableApp,
    flags: AppFrecencyFlags,
) {
    applyDontLearn(request, application, flags)
    DikcizMessages.showUndo(
        this,
        getString(R.string.frecency_app_menu_dont_learn) + ": " + application.label,
    ) {
        applyDontLearn(
            request, application,
            flags.copy(isDontLearn = !flags.isDontLearn),
        )
    }
}

private fun DikcizHomeActivity.applyDontLearn(
    request: AppActionRequest,
    @Suppress("UNUSED_PARAMETER") application: DikcizLaunchableApp,
    flags: AppFrecencyFlags,
) {
    val key = frecencyKeyFor(request.target)
    val others = otherCopies(request.target)
    updateFrecencyCorrection { config ->
        config.copy(
            dontLearn = if (flags.isDontLearn) {
                entriesAfterRemoving(
                    config.dontLearn, request.target, others,
                    ::frecencyEntryMatches, ::frecencyKeyFor,
                )
            } else {
                (config.dontLearn + key).distinct()
            },
        )
    }
}

private fun DikcizHomeActivity.toggleProjectTray(
    request: AppActionRequest,
    application: DikcizLaunchableApp,
    flags: AppFrecencyFlags,
    showUndo: Boolean = true,
) {
    val key = request.target.serializedKey()
    val others = otherCopies(request.target)
    updateFrecencyCorrection { config ->
        config.copy(
            tempPins = if (flags.inProjectTray) {
                config.tempPins.flatMap { tempPin ->
                    entriesAfterRemoving(
                        listOf(tempPin.pin), request.target,
                        others, ::pinEntryMatches,
                    ) { it.serializedKey() }
                        .map { tempPin.copy(pin = it) }
                }
            } else {
                config.tempPins.filter {
                    !pinEntryMatches(it.pin, request.target)
                } + DikcizTempPin(
                    pin = key,
                    expiresAtEpochMilliseconds =
                        System.currentTimeMillis() +
                            TRAY_DAYS *
                            DikcizFrecencyScoring.DAY_MILLISECONDS,
                    tray = "project",
                )
            },
        )
    }
    if (showUndo) {
        DikcizMessages.showUndo(
            this,
            getString(R.string.frecency_app_menu_project_tray) +
                ": " + application.label,
        ) {
            toggleProjectTray(
                request, application,
                flags.copy(inProjectTray = !flags.inProjectTray),
                showUndo = false,
            )
        }
    }
}

private fun DikcizHomeActivity.openNotificationSettings(
    request: AppActionRequest,
    application: DikcizLaunchableApp,
) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(
            Settings.EXTRA_APP_PACKAGE,
            request.target.packageName,
        )
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    AppShortcutFetcher.userHandleFor(this, request.target)?.let {
        intent.putExtra(Intent.EXTRA_USER, it)
    }
    if (runCatching { startActivity(intent) }.isSuccess) {
        DikcizGraphSessionHooks.notifyUnknownStart()
    } else {
        openAppInfo(request, application)
    }
}

private fun DikcizHomeActivity.openInStore(
    request: AppActionRequest,
    application: DikcizLaunchableApp,
) {
    val pkg = request.target.packageName
    val market = Intent(
        Intent.ACTION_VIEW,
        Uri.parse("market://details?id=$pkg"),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val web = Intent(
        Intent.ACTION_VIEW,
        Uri.parse(
            "https://play.google.com/store/apps/details?id=$pkg",
        ),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val started = runCatching { startActivity(market) }.isSuccess ||
        runCatching { startActivity(web) }.isSuccess
    if (started) {
        DikcizGraphSessionHooks.notifyUnknownStart()
    } else {
        DikcizMessages.show(
            this,
            getString(
                R.string.frecency_app_menu_store_missing,
                application.label,
            ),
            long = true,
        )
    }
}

private const val HEADER_ICON_DP = 40
private const val SHORTCUT_ICON_DP = 24
private const val NO_FLAGS = 0
private const val DEMOTED_WEIGHT = 0.25
private const val TRAY_DAYS = 7L

internal fun DikcizHomeActivity.overlayHostOrNull():
    org.fossify.home.dikciz.ui.overlay.UiOverlayHost? =
    try {
        overlayHost
        // detekt: overlayHost is lateinit and absent before onCreate finishes or in bare test hosts.
    } catch (_: UninitializedPropertyAccessException) {
        null
    }

/** PL-2.5 Edit name: empty restores the original. */
private fun DikcizHomeActivity.showEditAppName(
    request: AppActionRequest,
    application: DikcizLaunchableApp,
) {
    val host = overlayHostOrNull() ?: return
    val original = application.originalLabel ?: application.label
    val field = UiField(this).configure(
        label = getString(R.string.frecency_app_menu_edit_name),
        value = if (application.originalLabel != null) {
            application.label
        } else {
            ""
        },
        hint = getString(R.string.frecency_app_menu_name_hint),
    )
    field.input.filters = arrayOf(
        android.text.InputFilter.LengthFilter(
            DikcizAppNamesCodec.MAXIMUM_NAME_CHARACTERS,
        ),
    )
    UiDialog.show(
        host = host,
        title = getString(
            R.string.frecency_app_menu_name_title, original,
        ),
        message = getString(
            R.string.frecency_app_menu_name_hint,
        ),
        content = field,
        actions = listOf(
            UiDialogAction(
                label = getString(R.string.dikciz_dialog_cancel),
                dismisses = true,
            ),
            UiDialogAction(
                label = getString(R.string.frecency_app_menu_edit_name),
                kind = UiButtonKind.Filled,
            ) {
                val previous = homeConfiguration?.appNames
                    ?.get(request.target.serializedKey())
                val next = DikcizAppNamesCodec.normalize(
                    field.input.text.toString(),
                )?.takeIf { it != original }
                applyAppName(request.target, next)
                DikcizMessages.showUndo(
                    this,
                    if (next == null) {
                        getString(
                            R.string
                                .frecency_app_menu_name_cleared,
                            original,
                        )
                    } else {
                        getString(
                            R.string.frecency_app_menu_name_saved,
                            original, next,
                        )
                    },
                ) {
                    applyAppName(request.target, previous)
                }
            },
        ),
    )
    field.input.post {
        field.input.requestFocus()
        field.input.setSelection(field.input.text.length)
    }
}

private fun DikcizHomeActivity.applyAppName(
    target: AppTargetKey,
    name: String?,
) {
    val key = target.serializedKey()
    val updated = updateConfiguration { configuration ->
        configuration.copy(
            appNames = if (name == null) {
                configuration.appNames - key -
                    target.componentName
            } else {
                configuration.appNames + (key to name)
            },
        )
    }
    if (!updated) return
    invalidateAppCatalogue()
    configureLauncherControl()
    refreshDock(userInitiated = true)
    publishAutomationUIRendered()
}

/** PL-2.4 Add to category sheet with New. */
private fun DikcizHomeActivity.showAddToCategory(
    request: AppActionRequest,
    application: DikcizLaunchableApp,
) = showCategoryPicker(
    request.target.serializedKey(), application,
)

/**
 * The existing category picker, also opened from the
 * Review suggestions sheet for an abstained app
 * (D29-3). Assigning files through [addToCategory]:
 * the membership is pinned and any exclusion cleared.
 * [onAssigned] runs after a filing (not after a
 * pin/unpin of an existing membership).
 */
internal fun DikcizHomeActivity.showCategoryPicker(
    component: String,
    application: DikcizLaunchableApp,
    onAssigned: () -> Unit = {},
) {
    val host = overlayHostOrNull() ?: return
    val configuration = homeConfiguration ?: return
    val categories = DikcizCategories.effective(configuration)
    lateinit var entry: org.fossify.home.dikciz.ui.overlay
        .UiOverlayHost.Entry
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }
    val organization = configuration.categoryOrganization
    categories.forEach { category ->
        val member = category.components.any {
            dikcizCopyKey(it) == dikcizCopyKey(component)
        }
        val pinned = organization.isPinned(category.id, component)
        column.addView(
            UiRow(this).configure(
                title = category.title,
                subtitle = when {
                    member && pinned -> getString(
                        R.string.dikciz_category_unpin,
                    )
                    member -> getString(
                        R.string.dikciz_category_pin,
                    )
                    else -> null
                },
                icon = UiIcon.Category,
                trailing = if (member) {
                    UiRowTrailing.Value
                } else {
                    UiRowTrailing.Nothing
                },
                value = if (member) "\u2713" else null,
                onClick = {
                    overlayHostOrNull()?.dismiss(entry)
                    if (member) {
                        // Explicit pin/unpin: membership
                        // itself does not change (NS-4).
                        updateConfiguration { current ->
                            current.copy(
                                categoryOrganization =
                                    if (pinned) {
                                        current.categoryOrganization
                                            .withoutPin(
                                                category.id,
                                                component,
                                            )
                                    } else {
                                        current.categoryOrganization
                                            .withPin(
                                                category.id,
                                                component,
                                            )
                                    },
                                // Pinning by hand also clears
                                // any negative pin (DW-5).
                                drawerOrganization =
                                    if (pinned) {
                                        current.drawerOrganization
                                    } else {
                                        current.drawerOrganization
                                            .withoutExcluded(
                                                category.id,
                                                component,
                                            )
                                    },
                            )
                        }
                        DikcizMessages.show(
                            this,
                            getString(
                                if (pinned) {
                                    R.string
                                        .dikciz_category_unpinned
                                } else {
                                    R.string
                                        .dikciz_category_pinned_message
                                },
                                application.label, category.title,
                            ),
                        )
                    } else {
                        // Only a filing that actually landed
                        // removes the abstained row: in safe
                        // mode (or read-only fallback) the
                        // update is refused and the app is
                        // still ungrouped.
                        if (addToCategory(
                                category.id, category.title,
                                component, application,
                            )
                        ) {
                            onAssigned()
                        }
                    }
                },
            ),
        )
        if (member) {
            // B2 (I-6/I-15): membership itself is
            // removable in the UI, recording the same
            // negative pin MCP unassign records.
            column.addView(
                UiRow(this).configure(
                    title = getString(
                        R.string
                            .frecency_app_menu_remove_category,
                        category.title,
                    ),
                    icon = UiIcon.Close,
                    onClick = {
                        overlayHostOrNull()?.dismiss(entry)
                        removeFromCategory(
                            category.id, category.title,
                            component, application,
                        )
                    },
                ),
            )
        }
    }
    column.addView(
        UiRow(this).configure(
            title = getString(
                R.string.frecency_app_menu_new_category,
            ),
            icon = UiIcon.Add,
            onClick = {
                overlayHostOrNull()?.dismiss(entry)
                showNewCategory(component, application, onAssigned)
            },
        ),
    )
    entry = UiSheet.show(
        host = host,
        title = getString(
            R.string.frecency_app_menu_add_category,
        ),
        content = column,
    )
}

/** True when the filing landed (false in safe mode). */
private fun DikcizHomeActivity.addToCategory(
    categoryId: String,
    categoryTitle: String,
    component: String,
    application: DikcizLaunchableApp,
): Boolean {
    val wasPinned = homeConfiguration?.categoryOrganization
        ?.isPinned(categoryId, component) ?: false
    val wasExcluded = homeConfiguration?.drawerOrganization
        ?.isExcluded(categoryId, component) ?: false
    val updated = updateConfiguration { configuration ->
        val categories = DikcizCategories.effective(configuration)
            .map { category ->
                if (category.id == categoryId) {
                    DikcizCategories.withMember(category, component)
                } else {
                    category
                }
            }
        DikcizCategories.withCategories(configuration, categories)
            .copy(
                categoryOrganization = configuration
                    .categoryOrganization
                    .withPin(categoryId, component),
                drawerOrganization = configuration
                    .drawerOrganization
                    .withoutExcluded(categoryId, component),
            )
    }
    if (!updated) return false
    refreshDock(userInitiated = true)
    DikcizMessages.showUndo(
        this,
        getString(
            R.string.frecency_app_menu_added_category,
            application.label, categoryTitle,
        ),
    ) {
        updateConfiguration { configuration ->
            val categories =
                DikcizCategories.effective(configuration)
                    .map { category ->
                        if (category.id == categoryId) {
                            category.copy(
                                components = category.components
                                    .filterNot {
                                        dikcizCopyKey(it) ==
                                            dikcizCopyKey(component)
                                    },
                            )
                        } else {
                            category
                        }
                    }
            DikcizCategories.withCategories(
                configuration, categories,
            ).copy(
                // Undo restores the prior decision state; it
                // is not a manual unassign, so it records no
                // new negative pin of its own (DW-5).
                categoryOrganization = if (wasPinned) {
                    configuration.categoryOrganization
                } else {
                    configuration.categoryOrganization
                        .withoutPin(categoryId, component)
                },
                drawerOrganization = if (wasExcluded) {
                    configuration.drawerOrganization
                        .withExcluded(categoryId, component)
                } else {
                    configuration.drawerOrganization
                },
            )
        }
        refreshDock(userInitiated = true)
    }
    return true
}

private fun DikcizHomeActivity.removeFromCategory(
    categoryId: String,
    categoryTitle: String,
    component: String,
    application: DikcizLaunchableApp,
) {
    val wasPinned = homeConfiguration?.categoryOrganization
        ?.isPinned(categoryId, component) ?: false
    val wasExcluded = homeConfiguration?.drawerOrganization
        ?.isExcluded(categoryId, component) ?: false
    val updated = updateConfiguration { configuration ->
        val categories = DikcizCategories.effective(configuration)
            .map { category ->
                if (category.id == categoryId) {
                    category.copy(
                        components = category.components
                            .filterNot {
                                dikcizCopyKey(it) ==
                                    dikcizCopyKey(component)
                            },
                    )
                } else {
                    category
                }
            }
        val (organization, drawerOrganization) =
            DikcizCategoryPinParity.unassigned(
                configuration.categoryOrganization,
                configuration.drawerOrganization,
                listOf(categoryId to component),
            )
        DikcizCategories.withCategories(configuration, categories)
            .copy(
                categoryOrganization = organization,
                drawerOrganization = drawerOrganization,
            )
    }
    if (!updated) return
    refreshDock(userInitiated = true)
    DikcizMessages.showUndo(
        this,
        getString(
            R.string.frecency_app_menu_removed_category,
            application.label, categoryTitle,
        ),
    ) {
        updateConfiguration { configuration ->
            val categories =
                DikcizCategories.effective(configuration)
                    .map { category ->
                        if (category.id == categoryId) {
                            DikcizCategories.withMember(
                                category, component,
                            )
                        } else {
                            category
                        }
                    }
            DikcizCategories.withCategories(
                configuration, categories,
            ).copy(
                // Undo restores the prior decision state.
                categoryOrganization = if (wasPinned) {
                    configuration.categoryOrganization
                        .withPin(categoryId, component)
                } else {
                    configuration.categoryOrganization
                },
                drawerOrganization = if (wasExcluded) {
                    configuration.drawerOrganization
                } else {
                    configuration.drawerOrganization
                        .withoutExcluded(categoryId, component)
                },
            )
        }
        refreshDock(userInitiated = true)
    }
}

private fun DikcizHomeActivity.showNewCategory(
    component: String,
    application: DikcizLaunchableApp,
    onAssigned: () -> Unit = {},
) {
    val host = overlayHostOrNull() ?: return
    val field = UiField(this).configure(
        label = getString(R.string.frecency_app_menu_category_name),
    )
    UiDialog.show(
        host = host,
        title = getString(R.string.frecency_app_menu_new_category),
        content = field,
        actions = listOf(
            UiDialogAction(
                label = getString(R.string.dikciz_dialog_cancel),
                dismisses = true,
            ),
            UiDialogAction(
                label = getString(
                    R.string.frecency_app_menu_new_category,
                ),
                kind = UiButtonKind.Filled,
            ) {
                val title = field.input.text.toString().trim()
                if (title.isEmpty()) return@UiDialogAction
                val configuration = homeConfiguration
                    ?: return@UiDialogAction
                val existing =
                    DikcizCategories.effective(configuration)
                val id = DikcizCategories.newCategoryId(
                    title, existing,
                )
                val updated = updateConfiguration { current ->
                    DikcizCategories.withCategories(
                        current,
                        DikcizCategories.effective(current) +
                            DikcizAppCategory(
                                id = id,
                                title = title.take(120),
                                components = listOf(component),
                            ),
                    ).copy(
                        categoryOrganization = current
                            .categoryOrganization
                            .withPin(id, component),
                    )
                }
                if (updated) {
                    onAssigned()
                    refreshDock(userInitiated = true)
                    DikcizMessages.showUndo(
                        this,
                        getString(
                            R.string
                                .frecency_app_menu_added_category,
                            application.label, title,
                        ),
                    ) {
                        updateConfiguration { current ->
                            DikcizCategories.withCategories(
                                current,
                                DikcizCategories
                                    .effective(current)
                                    .filter { it.id != id },
                            ).copy(
                                categoryOrganization = current
                                    .categoryOrganization
                                    .withoutCategoryPins(id),
                                drawerOrganization = current
                                    .drawerOrganization
                                    .withoutCategoryExclusions(id),
                            )
                        }
                        refreshDock(userInitiated = true)
                    }
                }
            },
        ),
    )
}

/** PL-2.4 Add to folder sheet with New folder. */
private fun DikcizHomeActivity.showAddToFolder(
    request: AppActionRequest,
    application: DikcizLaunchableApp,
) {
    val host = overlayHostOrNull() ?: return
    val configuration = homeConfiguration ?: return
    val component = request.target.serializedKey()
    val folders = configuration.pages.flatMap { page ->
        page.widgets.filterIsInstance<AppGroupHomeWidget>()
            .map { page to it }
    }
    lateinit var entry: org.fossify.home.dikciz.ui.overlay
        .UiOverlayHost.Entry
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }
    folders.forEach { (page, folder) ->
        val member = folder.components.any {
            membershipEntryMatches(it, request.target)
        }
        column.addView(
            UiRow(this).configure(
                title = folder.title,
                icon = UiIcon.Folder,
                trailing = if (member) {
                    UiRowTrailing.Value
                } else {
                    UiRowTrailing.Nothing
                },
                value = if (member) "\u2713" else null,
                onClick = {
                    overlayHostOrNull()?.dismiss(entry)
                    if (member) {
                        DikcizMessages.show(
                            this,
                            getString(
                                R.string
                                    .frecency_app_menu_already_there,
                                application.label, folder.title,
                            ),
                        )
                    } else if (page.locked) {
                        layoutMutationBlocked(page.id)
                    } else {
                        addToFolder(
                            page.id, folder, component, application,
                        )
                    }
                },
            ),
        )
    }
    column.addView(
        UiRow(this).configure(
            title = getString(R.string.frecency_app_menu_new_folder),
            icon = UiIcon.Add,
            onClick = {
                overlayHostOrNull()?.dismiss(entry)
                showNewFolder(request, component, application)
            },
        ),
    )
    entry = UiSheet.show(
        host = host,
        title = getString(R.string.frecency_app_menu_add_folder),
        content = column,
    )
}

private fun DikcizHomeActivity.addToFolder(
    pageId: String,
    folder: AppGroupHomeWidget,
    component: String,
    application: DikcizLaunchableApp,
) {
    val updated = updateConfiguration { configuration ->
        configuration.replacePage(pageId) { page ->
            page.copy(
                widgets = page.widgets.map { widget ->
                    if (widget.id == folder.id &&
                        widget is AppGroupHomeWidget
                    ) {
                        widget.copy(
                            components = (widget.components +
                                component).distinct(),
                        )
                    } else {
                        widget
                    }
                },
            )
        }
    }
    if (!updated) return
    DikcizMessages.showUndo(
        this,
        getString(
            R.string.frecency_app_menu_added_folder,
            application.label, folder.title,
        ),
    ) {
        updateConfiguration { configuration ->
            configuration.replacePage(pageId) { page ->
                page.copy(
                    widgets = page.widgets.map { widget ->
                        if (widget.id == folder.id &&
                            widget is AppGroupHomeWidget
                        ) {
                            widget.copy(
                                components = widget.components
                                    .filter { it != component },
                            )
                        } else {
                            widget
                        }
                    },
                )
            }
        }
    }
}

private fun DikcizHomeActivity.showNewFolder(
    request: AppActionRequest,
    component: String,
    application: DikcizLaunchableApp,
) {
    val host = overlayHostOrNull() ?: return
    val field = UiField(this).configure(
        label = getString(R.string.frecency_app_menu_folder_name),
        value = application.label,
    )
    UiDialog.show(
        host = host,
        title = getString(R.string.frecency_app_menu_new_folder),
        content = field,
        actions = listOf(
            UiDialogAction(
                label = getString(R.string.dikciz_dialog_cancel),
                dismisses = true,
            ),
            UiDialogAction(
                label = getString(
                    R.string.frecency_app_menu_new_folder,
                ),
                kind = UiButtonKind.Filled,
            ) {
                val title = field.input.text.toString().trim()
                    .ifEmpty { application.label }
                val configuration = homeConfiguration
                    ?: return@UiDialogAction
                val page = configuration.pages.firstOrNull {
                    it.id == request.pageId
                } ?: configuration.selectedPage()
                    ?: return@UiDialogAction
                if (page.locked) {
                    layoutMutationBlocked(page.id)
                    return@UiDialogAction
                }
                val widgetId = newWidgetIDOrShowError(title)
                    ?: return@UiDialogAction
                val folder = AppGroupHomeWidget(
                    id = widgetId,
                    title = title.take(
                        configuration.limits.maxTitleCharacters,
                    ),
                    components = listOf(component),
                    enabled = true,
                    cell = requestedCell(
                        DikcizWidgetSpans.app(nativeGrid()),
                    ),
                )
                if (insertWidget(
                        WidgetInsertionTarget(
                            page.id, page.widgets.size,
                        ),
                        folder,
                    )
                ) {
                    DikcizMessages.showUndo(
                        this,
                        getString(
                            R.string
                                .frecency_app_menu_added_folder,
                            application.label, title,
                        ),
                    ) {
                        removeWidgetFromPage(page.id, widgetId)
                    }
                }
            },
        ),
    )
}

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

internal fun DikcizHomeActivity.showHtmlAppDrag(
    payload: HtmlWidgetAppMenuBridge.Payload,
    bounds: AppAnchorBounds,
    supersedesWidgetEdit: Boolean = false,
): Boolean {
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
    appActionSheetController?.dismissForDrag()
    // PL-6.2: keep exact finger position inside the HTML cell (zero centre jump).
    val fingerX = if (dragState.hasActivityPointerPos) {
        dragState.lastActivityRawX
    } else {
        bounds.centerX
    }
    val fingerY = if (dragState.hasActivityPointerPos) {
        dragState.lastActivityRawY
    } else {
        (bounds.top + bounds.bottom) / 2f
    }
    return beginExternalDrag(
        application = application,
        surface = InteractionSurface.HtmlAppCell,
        rawX = fingerX,
        rawY = fingerY,
        sourceBounds = bounds,
    )
}

/** Home app tile hold: menu at hold time (PL-2.2). */
internal fun DikcizHomeActivity.showHomeTileAppMenu(
    widget: AppHomeWidget,
    anchorView: View,
    fingerDown: Boolean = false,
) {
    val component = android.content.ComponentName
        .unflattenFromString(widget.component) ?: return
    val application = launchableApps().firstOrNull {
        it.component == component
    } ?: DikcizLaunchableApp(
        label = widget.title,
        component = component,
    )
    val pageId = homeConfiguration?.pages
        ?.firstOrNull { it.findWidget(widget.id) != null }?.id
    if (widget.shortcutId != null) {
        showShortcutTileMenu(widget, application, anchorView, fingerDown)
        return
    }
    showAppMenu(
        application = application,
        surface = AppSurface.HOME_TILE,
        anchorView = anchorView,
        tileId = widget.id,
        pageId = pageId,
        widgetId = widget.id,
        isWidgetLocked = widget.locked,
        fingerDown = fingerDown,
        onEdit = { showWidgetEditActions(widget, anchorView) },
        onRemove = { deleteTopLevelWidget(widget.id) },
    )
}

internal fun DikcizHomeActivity.isTargetPageLocked(
    pageId: String?,
): Boolean {
    val configuration = homeConfiguration ?: return true
    return resolveTargetPageLocked(
        pageId = pageId,
        pages = configuration.pages.map { it.id to it.locked },
        selectedPageId = configuration.selectedPageID,
    )
}

internal fun DikcizHomeActivity.layoutMutationBlocked(
    pageID: String?,
): Boolean {
    if (!isSafeMode && !isTargetPageLocked(pageID)) return false
    UiHaptics.perform(window.decorView, UiHaptic.Refused)
    DikcizMessages.show(
        this,
        if (isSafeMode) {
            R.string.frecency_app_menu_safe_mode
        } else {
            R.string.frecency_app_menu_page_locked
        },
    )
    return true
}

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
        DikcizMessages.show(
            this,
            getString(
                R.string
                    .dikciz_app_action_outcome_target_unavailable,
                label,
            ),
            long = true,
        )
    }
    return launched
}
