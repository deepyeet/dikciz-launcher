package org.fossify.home.dikciz

import android.graphics.Rect
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.fossify.home.R
import org.fossify.home.dikciz.home.showPageOverview
import org.fossify.home.dikciz.ui.UiButtonKind
import org.fossify.home.dikciz.ui.UiField
import org.fossify.home.dikciz.ui.UiHaptic
import org.fossify.home.dikciz.ui.UiHaptics
import org.fossify.home.dikciz.ui.UiIcon
import org.fossify.home.dikciz.ui.UiRow
import org.fossify.home.dikciz.ui.UiRowTrailing
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.overlay.CappedScrollView
import org.fossify.home.dikciz.ui.overlay.UiDialog
import org.fossify.home.dikciz.ui.overlay.UiDialogAction
import org.fossify.home.dikciz.ui.overlay.UiOverlayHost
import org.fossify.home.dikciz.ui.overlay.UiSheet
import org.fossify.home.dikciz.ui.uiDp
import org.fossify.home.dikciz.ui.uiSurfaceDrawable

/**
 * PL-2.7 other hold menus: folder, category, widget,
 * pinned shortcut, shortcut-row button and free space,
 * on the same kit card and overlay host as the app menu.
 * One menu at a time; inert while the finger is down.
 */
internal class HoldMenuView(
    context: android.content.Context,
    private val model: HoldMenuModel,
    private val register: (String, View?) -> Unit,
    private val onAction: (HoldMenuAction) -> Unit,
    private val onPageChanged: () -> Unit = {},
) : LinearLayout(context) {

    var inertWhileFingerDown: Boolean = false
    private var page: Int = 0
    private val registered = mutableSetOf<String>()
    lateinit var headerView: View
        private set

    init {
        orientation = VERTICAL
        val palette = UiTheme.current
        background = uiSurfaceDrawable(
            fill = palette.surfaceRaised,
            cornerDp = UiSize.CORNER_MENU_DP,
            stroke = palette.divider,
        )
        clipToOutline = true
        elevation = uiDp(UiSize.ELEVATION_MENU_DP).toFloat()
        val vertical = uiDp(UiSize.spacingDp[1])
        setPadding(0, vertical, 0, vertical)
        isClickable = true
        renderPage()
    }

    fun handleBack(): Boolean {
        if (page == 0) return false
        page = 0
        renderPage()
        onPageChanged()
        return true
    }

    fun unregisterAll() {
        registered.toList().forEach { register(it, null) }
        registered.clear()
    }

    private fun guard(action: () -> Unit) {
        if (inertWhileFingerDown) {
            inertWhileFingerDown = false
            return
        }
        action()
    }

    private fun renderPage() {
        registered.toList().forEach { register(it, null) }
        registered.clear()
        removeAllViews()
        val palette = UiTheme.current
        headerView = TextView(context).apply {
            text = if (page == 0) {
                model.title
            } else {
                context.getString(
                    R.string.frecency_app_menu_more_actions,
                )
            }
            applyUiType(
                UiTypeRole.DialogTitle, color = palette.onSurface,
            )
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            val horizontal = uiDp(UiSize.SCREEN_MARGIN_DP)
            setPadding(
                horizontal, uiDp(UiSize.spacingDp[1]),
                horizontal, uiDp(UiSize.spacingDp[1]),
            )
            isFocusable = true
        }
        androidx.core.view.ViewCompat.setAccessibilityHeading(
            headerView, true,
        )
        addView(headerView)
        val rows = if (page == 0) {
            model.firstPage
        } else {
            model.secondPage
        }
        val column = LinearLayout(context).apply {
            orientation = VERTICAL
        }
        rows.forEach { row -> column.addView(rowView(row)) }
        addView(
            CappedScrollView(
                context,
                maxHeightPx = 0,
                maxHeightProvider = {
                    val h = (parent as? View)?.height?.takeIf { it > 0 }
                        ?: context.resources.displayMetrics.heightPixels
                    if (model.kind == HoldMenuKind.FreeSpace) {
                        (h - uiDp(UiSize.spacingDp[5] * 2)).coerceAtLeast(uiDp(UiSize.TOUCH_TARGET_DP * 2))
                    } else {
                        (h * UiSize.MENU_MAX_HEIGHT_FRACTION).toInt()
                    }
                },
            ).apply {
                isVerticalScrollBarEnabled = false
                addView(column)
            },
        )
    }

    private fun rowView(row: HoldMenuRow): View {
        val view = UiRow(context).configure(
            title = label(row),
            subtitle = row.notice?.takeIf { row.action != HoldMenuAction.UnlockPage }?.let { noticeLabel(it) },
            icon = icon(row.action),
            trailing = if (row.opensPage) {
                UiRowTrailing.Arrow
            } else {
                UiRowTrailing.Nothing
            },
            destructive = row.destructive,
            onClick = {
                guard {
                    if (!row.enabled) return@guard
                    if (row.opensPage) {
                        page = 1
                        renderPage()
                        onPageChanged()
                    } else {
                        onAction(row.action)
                    }
                }
            },
        )
        if (!row.enabled) {
            view.isEnabled = false
            view.alpha = 0.55f
            view.background = uiSurfaceDrawable(
                fill = android.graphics.Color.TRANSPARENT,
                cornerDp = UiSize.CORNER_CARD_DP,
                stroke = UiTheme.current.divider,
            )
        }
        registered += row.semanticId
        register(row.semanticId, view)
        return view
    }

    private fun noticeLabel(notice: AppMenuNotice): String =
        context.getString(
            when (notice) {
                AppMenuNotice.PageLocked ->
                    R.string.frecency_app_menu_page_locked
                AppMenuNotice.SafeMode ->
                    R.string.frecency_app_menu_safe_mode
                AppMenuNotice.DisableInAppInfo ->
                    R.string.frecency_app_menu_notice_disable
                AppMenuNotice.CannotUninstall ->
                    R.string.frecency_app_menu_notice_cannot_uninstall
                AppMenuNotice.ForceStopInAppInfo ->
                    R.string.frecency_app_menu_notice_force_stop
                AppMenuNotice.WorkCopyOnly ->
                    R.string.frecency_app_menu_notice_work_copy
                AppMenuNotice.DisabledApp ->
                    R.string.frecency_app_menu_disabled_app
            },
        )

    private fun label(row: HoldMenuRow): String =
        context.getString(
            when (row.action) {
                HoldMenuAction.Open -> R.string.frecency_hold_open
                HoldMenuAction.Rename ->
                    R.string.frecency_hold_rename
                HoldMenuAction.AddApps ->
                    R.string.frecency_hold_add_apps
                HoldMenuAction.MoreActions ->
                    R.string.frecency_app_menu_more_actions
                HoldMenuAction.Resize ->
                    R.string.frecency_hold_resize
                HoldMenuAction.SortByUse ->
                    R.string.frecency_hold_sort_by_use
                HoldMenuAction.TakeAllOut ->
                    R.string.frecency_hold_take_all_out
                HoldMenuAction.Remove -> if (
                    model.kind == HoldMenuKind.ShortcutTile
                ) {
                    R.string.frecency_app_menu_remove_from_home
                } else {
                    R.string.frecency_app_menu_remove
                }
                HoldMenuAction.MoveUp ->
                    R.string.frecency_hold_move_up
                HoldMenuAction.MoveDown ->
                    R.string.frecency_hold_move_down
                HoldMenuAction.DeleteCategory ->
                    R.string.frecency_hold_delete_category
                HoldMenuAction.Configure ->
                    R.string.frecency_hold_configure
                HoldMenuAction.Style -> R.string.frecency_hold_style
                HoldMenuAction.Lock -> R.string.frecency_hold_lock
                HoldMenuAction.Unlock ->
                    R.string.frecency_hold_unlock
                HoldMenuAction.AppInfo ->
                    R.string.frecency_app_menu_app_info
                HoldMenuAction.EditName ->
                    R.string.frecency_app_menu_edit_name
                HoldMenuAction.AppMenu ->
                    R.string.frecency_hold_app_menu_of
                HoldMenuAction.Change ->
                    R.string.frecency_hold_change
                HoldMenuAction.AddButton ->
                    R.string.frecency_hold_add_button
                HoldMenuAction.AddWidget ->
                    R.string.frecency_hold_add_widget
                HoldMenuAction.Wallpaper ->
                    R.string.frecency_hold_wallpaper
                HoldMenuAction.Pages -> R.string.frecency_hold_pages
                HoldMenuAction.HomeSettings ->
                    R.string.frecency_hold_home_settings
                HoldMenuAction.UnlockPage ->
                    R.string.frecency_app_menu_unlock_page
            },
            model.appLabel ?: model.title,
        )

    private fun icon(action: HoldMenuAction): UiIcon = when (action) {
        HoldMenuAction.Open -> UiIcon.FolderOpen
        HoldMenuAction.Rename, HoldMenuAction.EditName -> UiIcon.Edit
        HoldMenuAction.AddApps, HoldMenuAction.AddButton,
        HoldMenuAction.AddWidget -> UiIcon.Add
        HoldMenuAction.MoreActions -> UiIcon.MoreHoriz
        HoldMenuAction.Resize -> UiIcon.GridView
        HoldMenuAction.SortByUse -> UiIcon.Sort
        HoldMenuAction.TakeAllOut -> UiIcon.OpenInNew
        HoldMenuAction.Remove, HoldMenuAction.DeleteCategory ->
            UiIcon.Delete
        HoldMenuAction.MoveUp -> UiIcon.ExpandLess
        HoldMenuAction.MoveDown -> UiIcon.ExpandMore
        HoldMenuAction.Configure -> UiIcon.Tune
        HoldMenuAction.Style -> UiIcon.Palette
        HoldMenuAction.Lock -> UiIcon.Lock
        HoldMenuAction.Unlock, HoldMenuAction.UnlockPage ->
            UiIcon.LockOpen
        HoldMenuAction.AppInfo -> UiIcon.Info
        HoldMenuAction.AppMenu -> UiIcon.Apps
        HoldMenuAction.Change -> UiIcon.Refresh
        HoldMenuAction.Wallpaper -> UiIcon.Wallpaper
        HoldMenuAction.Pages -> UiIcon.ViewList
        HoldMenuAction.HomeSettings -> UiIcon.Settings
    }
}

internal fun DikcizHomeActivity.showHoldMenu(
    model: HoldMenuModel,
    anchor: View,
    fingerDown: Boolean = false,
    onAction: (HoldMenuAction) -> Unit,
) {
    val host = overlayHostOrNull() ?: return
    dismissHoldMenu()
    appActionSheetController?.dismissAll(restoreFocus = false)
    lateinit var view: HoldMenuView
    view = HoldMenuView(
        context = this,
        model = model,
        register = { id, rowView ->
            if (rowView == null) {
                automationViews.remove(id)
            } else {
                registerAutomationView(id, rowView)
            }
        },
        onAction = { action ->
            dismissHoldMenu()
            onAction(action)
        },
        onPageChanged = {
            holdMenuEntry?.let { host.repositionMenu(it) }
            publishAutomationUIRendered()
        },
    )
    view.inertWhileFingerDown = fingerDown
    holdMenuView = view
    val hostLocation = IntArray(2)
    host.getLocationOnScreen(hostLocation)
    val location = IntArray(2)
    anchor.getLocationOnScreen(location)
    val anchorRect = Rect(
        location[0] - hostLocation[0],
        location[1] - hostLocation[1],
        location[0] - hostLocation[0] + anchor.width,
        location[1] - hostLocation[1] + anchor.height,
    )
    holdMenuEntry = host.showMenu(
        card = view,
        name = model.title,
        anchor = anchorRect,
        onDismiss = {
            view.unregisterAll()
            if (holdMenuView === view) {
                holdMenuView = null
                holdMenuEntry = null
            }
            publishAutomationUIRendered()
        },
        handleBack = { view.handleBack() },
    )
    UiHaptics.perform(anchor, UiHaptic.MenuOpens)
    view.headerView.post {
        if (holdMenuView === view) {
            view.headerView.requestFocus()
            view.headerView.announceForAccessibility(model.title)
        }
    }
    publishAutomationUIRendered()
}

internal fun DikcizHomeActivity.dismissHoldMenu() {
    val entry = holdMenuEntry ?: return
    holdMenuEntry = null
    holdMenuView?.unregisterAll()
    holdMenuView = null
    overlayHostOrNull()?.dismiss(entry, animate = false)
    publishAutomationUIRendered()
}

internal fun DikcizHomeActivity.setHoldMenuFingerDown(down: Boolean) {
    holdMenuView?.inertWhileFingerDown = down
    appActionSheetController?.setFingerDown(down)
}

/** Pinned shortcut tile menu (plan 1.8). */
internal fun DikcizHomeActivity.showShortcutTileMenu(
    requested: AppHomeWidget,
    application: DikcizLaunchableApp,
    anchor: View,
    fingerDown: Boolean = false,
) {
    val page = homeConfiguration?.pages?.firstOrNull {
        it.findWidget(requested.id) != null
    }
    // PL-10.7 F3: a moved tile keeps its view, so its listeners still hold the old cell.
    val widget = page?.findWidget(requested.id) as? AppHomeWidget ?: requested
    val model = HoldMenuBuilder.build(
        kind = HoldMenuKind.ShortcutTile,
        title = widget.title,
        pageLocked = page?.locked == true,
        safeMode = isSafeMode,
        appLabel = application.label,
    )
    showHoldMenu(model, anchor, fingerDown) { action ->
        when (action) {
            HoldMenuAction.Remove -> {
                if (page != null &&
                    removeWidgetFromPage(page.id, widget.id)
                ) {
                    offerWidgetRemovalUndo(
                        page.id, page.widgets.indexOfFirst { it.id == widget.id }, widget,
                    )
                }
            }
            HoldMenuAction.EditName ->
                showRenameWidgetDialog(widget)
            HoldMenuAction.AppMenu -> showAppMenu(
                application,
                AppSurface.HOME_TILE,
                anchorView = anchor,
                tileId = widget.id,
                pageId = page?.id,
                widgetId = widget.id,
                isWidgetLocked = widget.locked,
            )
            HoldMenuAction.UnlockPage ->
                page?.let { setPageLocked(it.id, false) }
            else -> Unit
        }
    }
}

internal fun DikcizHomeActivity.showRenameWidgetDialog(
    widget: HomeWidget,
) {
    val host = overlayHostOrNull() ?: return
    val field = UiField(this).configure(
        label = getString(R.string.frecency_hold_rename),
        value = widget.title,
    )
    UiDialog.show(
        host = host,
        title = getString(R.string.frecency_hold_rename),
        content = field,
        actions = listOf(
            UiDialogAction(
                label = getString(R.string.dikciz_dialog_cancel),
                dismisses = true,
            ),
            UiDialogAction(
                label = getString(R.string.frecency_hold_rename),
                kind = UiButtonKind.Filled,
            ) {
                val title = field.input.text.toString().trim()
                if (title.isEmpty()) return@UiDialogAction
                val previous = widget.title
                renameWidget(widget.id, title)
                DikcizMessages.showUndo(
                    this,
                    getString(
                        R.string.frecency_app_menu_name_saved,
                        previous, title,
                    ),
                ) {
                    renameWidget(widget.id, previous)
                }
            },
        ),
    )
}

internal fun DikcizHomeActivity.renameWidget(
    widgetId: String,
    title: String,
) {
    updateConfiguration { configuration ->
        configuration.copy(
            pages = configuration.pages.map { page ->
                page.replaceWidget(widgetId) { widget ->
                    when (widget) {
                        is AppHomeWidget -> widget.copy(title = title)
                        is AppGroupHomeWidget ->
                            widget.copy(title = title)
                        else -> widget
                    }
                }
            },
        )
    }
}

/** Folder (app group) menu (plan 1.8). */
internal fun DikcizHomeActivity.showFolderMenu(
    requested: AppGroupHomeWidget,
    anchor: View,
    fingerDown: Boolean = false,
) {
    val page = homeConfiguration?.pages?.firstOrNull {
        it.findWidget(requested.id) != null
    }
    // PL-10.7 F3: as above; Undo must use the cell the folder has now.
    val widget = page?.findWidget(requested.id) as? AppGroupHomeWidget ?: requested
    val model = HoldMenuBuilder.build(
        kind = HoldMenuKind.Folder,
        title = widget.title,
        pageLocked = page?.locked == true,
        safeMode = isSafeMode,
    )
    showHoldMenu(model, anchor, fingerDown) { action ->
        when (action) {
            HoldMenuAction.Open -> showAppGroupContents(widget)
            HoldMenuAction.Rename -> showRenameWidgetDialog(widget)
            HoldMenuAction.AddApps -> showEditAppGroupDialog(widget)
            HoldMenuAction.Resize -> showWidgetEditActions(widget, anchor)
            HoldMenuAction.SortByUse -> {
                val previous = widget.autoSort
                updateConfiguration { configuration ->
                    configuration.copy(
                        pages = configuration.pages.map { candidate ->
                            candidate.replaceWidget(widget.id) {
                                (it as? AppGroupHomeWidget)
                                    ?.copy(autoSort = true) ?: it
                            }
                        },
                    )
                }
                DikcizMessages.showUndo(
                    this,
                    getString(R.string.frecency_hold_sort_by_use) +
                        ": " + widget.title,
                ) {
                    updateConfiguration { configuration ->
                        configuration.copy(
                            pages = configuration.pages.map {
                                candidate ->
                                candidate.replaceWidget(widget.id) {
                                    (it as? AppGroupHomeWidget)
                                        ?.copy(autoSort = previous)
                                        ?: it
                                }
                            },
                        )
                    }
                }
            }
            HoldMenuAction.TakeAllOut -> takeFolderAppsOut(
                widget, page,
            )
            HoldMenuAction.Remove -> {
                if (page != null &&
                    removeWidgetFromPage(page.id, widget.id)
                ) {
                    offerWidgetRemovalUndo(
                        page.id, page.widgets.indexOfFirst { it.id == widget.id }, widget,
                    )
                }
            }
            HoldMenuAction.UnlockPage ->
                page?.let { setPageLocked(it.id, false) }
            else -> Unit
        }
    }
}

private fun DikcizHomeActivity.takeFolderAppsOut(
    widget: AppGroupHomeWidget,
    page: HomePage?,
) {
    if (page == null) return
    if (page.locked) {
        layoutMutationBlocked(page.id)
        return
    }
    val members = resolveAppGroupMembers(widget.components)
    val addedIds = mutableListOf<String>()
    members.forEach { member ->
        val before = homeConfiguration?.pages
            ?.firstOrNull { it.id == page.id }
            ?.widgets?.map { it.id }?.toSet().orEmpty()
        if (addAppShortcut(page.id, member)) {
            homeConfiguration?.pages
                ?.firstOrNull { it.id == page.id }
                ?.widgets?.firstOrNull { it.id !in before }
                ?.let { addedIds += it.id }
        }
    }
    if (addedIds.size == members.size && members.isNotEmpty()) {
        removeWidgetFromPage(page.id, widget.id)
        offerWidgetRemovalUndo(
            page.id,
            page.widgets.indexOfFirst { it.id == widget.id },
            widget,
            message = getString(R.string.frecency_hold_take_all_out) + ": " + widget.title,
            alsoRemove = addedIds.toSet(),
        )
    } else {
        // Roll back partial placement: nothing changed.
        addedIds.forEach { removeWidgetFromPage(page.id, it) }
        DikcizMessages.show(
            this,
            R.string.frecency_app_menu_no_room,
            long = true,
        )
    }
}

/** Category menu (plan 1.8). */
internal fun DikcizHomeActivity.showCategoryMenu(
    category: DikcizAppCategory,
    anchor: View,
    fingerDown: Boolean = false,
    onOpen: () -> Unit,
) {
    val configuration = homeConfiguration ?: return
    val categories = DikcizCategories.effective(configuration)
    val index = categories.indexOfFirst { it.id == category.id }
    val model = HoldMenuBuilder.build(
        kind = HoldMenuKind.Category,
        title = category.title,
        safeMode = isSafeMode,
        canMoveUp = index > 0,
        canMoveDown = index in 0 until categories.lastIndex,
    )
    showHoldMenu(model, anchor, fingerDown) { action ->
        when (action) {
            HoldMenuAction.Open -> onOpen()
            HoldMenuAction.Rename -> showRenameCategoryDialog(
                category,
            )
            HoldMenuAction.AddApps -> showCategoryAddApps(category)
            HoldMenuAction.MoveUp -> moveCategory(category.id, -1)
            HoldMenuAction.MoveDown -> moveCategory(category.id, 1)
            HoldMenuAction.DeleteCategory -> {
                val previous = categories
                val previousOrganization =
                    configuration.categoryOrganization
                val previousDrawerOrganization =
                    configuration.drawerOrganization
                updateConfiguration { current ->
                    DikcizCategories.withCategories(
                        current,
                        DikcizCategories.effective(current)
                            .filter { it.id != category.id },
                    ).copy(
                        categoryOrganization = current
                            .categoryOrganization
                            .withoutCategoryPins(category.id),
                        drawerOrganization = current
                            .drawerOrganization
                            .withoutCategoryExclusions(category.id),
                    )
                }
                refreshDock(userInitiated = true)
                DikcizMessages.showUndo(
                    this,
                    getString(
                        R.string.frecency_hold_delete_category,
                    ) + ": " + category.title,
                ) {
                    updateConfiguration { current ->
                        DikcizCategories.withCategories(
                            current, previous,
                        ).copy(
                            categoryOrganization =
                                previousOrganization,
                            drawerOrganization =
                                previousDrawerOrganization,
                        )
                    }
                    refreshDock(userInitiated = true)
                }
            }
            else -> Unit
        }
    }
}

private fun DikcizHomeActivity.moveCategory(
    categoryId: String,
    delta: Int,
) {
    updateConfiguration { configuration ->
        val categories = DikcizCategories.effective(configuration)
            .toMutableList()
        val index = categories.indexOfFirst { it.id == categoryId }
        val target = index + delta
        if (index < 0 || target !in categories.indices) {
            configuration
        } else {
            val item = categories.removeAt(index)
            categories.add(target, item)
            DikcizCategories.withCategories(
                configuration, categories,
            )
        }
    }
    refreshDock(userInitiated = true)
}

private fun DikcizHomeActivity.showRenameCategoryDialog(
    category: DikcizAppCategory,
) {
    val host = overlayHostOrNull() ?: return
    val field = UiField(this).configure(
        label = getString(R.string.frecency_hold_rename),
        value = category.title,
    )
    UiDialog.show(
        host = host,
        title = getString(R.string.frecency_hold_rename),
        content = field,
        actions = listOf(
            UiDialogAction(
                label = getString(R.string.dikciz_dialog_cancel),
                dismisses = true,
            ),
            UiDialogAction(
                label = getString(R.string.frecency_hold_rename),
                kind = UiButtonKind.Filled,
            ) {
                val title = field.input.text.toString().trim()
                if (title.isEmpty()) return@UiDialogAction
                updateConfiguration { configuration ->
                    DikcizCategories.withCategories(
                        configuration,
                        DikcizCategories.effective(configuration)
                            .map {
                                if (it.id == category.id) {
                                    it.copy(title = title.take(120))
                                } else {
                                    it
                                }
                            },
                    )
                }
                refreshDock(userInitiated = true)
            },
        ),
    )
}

internal fun DikcizHomeActivity.showCategoryAddApps(
    category: DikcizAppCategory,
) {
    val host = overlayHostOrNull() ?: return
    val members = category.components
        .mapTo(mutableSetOf()) { dikcizCopyKey(it) }
    // E6 Check-2 P4: 60-app cap removed; full searchable list reaches every app.
    val apps = launchableApps().filter {
        dikcizCopyKey(it.targetKey().serializedKey()) !in members
    }
    lateinit var entry: UiOverlayHost.Entry
    val iconPx = densityPixels(UiSize.LINE_ICON_DP)
    val picker = org.fossify.home.dikciz.widgets.SearchableAppPickerView(
        context = this,
        apps = apps,
        iconForApp = { app -> appIconCache.icon(app.targetKey(), iconPx) },
        onSelectApp = { application ->
            overlayHostOrNull()?.dismiss(entry)
            addToCategoryPublic(category, application)
        },
    )
    entry = UiSheet.show(
        host = host,
        title = getString(R.string.frecency_hold_add_apps),
        content = picker,
    )
}

private fun DikcizHomeActivity.addToCategoryPublic(
    category: DikcizAppCategory,
    application: DikcizLaunchableApp,
) {
    val component = application.targetKey().serializedKey()
    updateConfiguration { configuration ->
        DikcizCategories.withCategories(
            configuration,
            DikcizCategories.effective(configuration).map {
                if (it.id == category.id) {
                    DikcizCategories.withMember(it, component)
                } else {
                    it
                }
            },
        ).copy(
            categoryOrganization = configuration
                .categoryOrganization
                .withPin(category.id, component),
            drawerOrganization = configuration
                .drawerOrganization
                .withoutExcluded(category.id, component),
        )
    }
    refreshDock(userInitiated = true)
    DikcizMessages.showUndo(
        this,
        getString(
            R.string.frecency_app_menu_added_category,
            application.label, category.title,
        ),
    ) {
        // Undo, not a manual unassign: no negative pin.
        updateConfiguration { configuration ->
            DikcizCategories.withCategories(
                configuration,
                DikcizCategories.effective(configuration).map {
                    if (it.id == category.id) {
                        it.copy(
                            components = it.components
                                .filterNot { c ->
                                    dikcizCopyKey(c) ==
                                        dikcizCopyKey(component)
                                },
                        )
                    } else {
                        it
                    }
                },
            ).copy(
                categoryOrganization = configuration
                    .categoryOrganization
                    .withoutPin(category.id, component),
            )
        }
        refreshDock(userInitiated = true)
    }
}

/** Free-space menu (plan 1.8); Pages keeps all 13 actions. */
internal fun DikcizHomeActivity.showFreeSpaceMenu(
    page: HomePage,
    anchor: View,
    fingerDown: Boolean = false,
) {
    val current = homeConfiguration?.pages
        ?.firstOrNull { it.id == page.id } ?: page
    val model = HoldMenuBuilder.build(
        kind = HoldMenuKind.FreeSpace,
        title = current.title,
        pageLocked = current.locked,
        safeMode = isSafeMode,
    )
    showHoldMenu(model, anchor, fingerDown) { action ->
        when (action) {
            HoldMenuAction.AddWidget ->
                showWidgetPicker(current, current.widgets.size)
            HoldMenuAction.Wallpaper -> if (openWallpaperChooser()) {
                if (homeConfiguration?.launcherBackground != null) {
                    DikcizMessages.show(this, R.string.dikciz_settings_wallpaper_hidden, long = true)
                }
                DikcizGraphSessionHooks.notifyUnknownStart()
            }
            HoldMenuAction.Pages -> showPageOverview(current.id)
            HoldMenuAction.HomeSettings -> showSettingsDialog()
            HoldMenuAction.UnlockPage -> {
                setPageLocked(current.id, false)
                DikcizMessages.show(
                    this,
                    R.string.frecency_app_menu_page_unlocked,
                )
            }
            else -> Unit
        }
    }
}

/** Shortcut-row button menu (plan 1.8). */
internal fun DikcizHomeActivity.showChromeButtonMenu(
    index: Int,
    title: String,
    anchor: View,
    fingerDown: Boolean = false,
) {
    val pageLocked = homeConfiguration?.selectedPage()
        ?.locked == true
    val model = HoldMenuBuilder.build(
        kind = HoldMenuKind.ChromeButton,
        title = title,
        pageLocked = pageLocked,
        safeMode = isSafeMode,
    )
    showHoldMenu(model, anchor, fingerDown) { action ->
        when (action) {
            // Change/Add keep every existing dock edit
            // option reachable (toggles, actions, move
            // slot) in the sheet until PL-5.
            HoldMenuAction.Change,
            HoldMenuAction.AddButton -> showDockEditSheet(index)
            HoldMenuAction.Remove -> {
                val shortcuts = homeConfiguration?.chrome
                    ?.chromeShortcuts ?: return@showHoldMenu
                if (index !in shortcuts.indices) {
                    return@showHoldMenu
                }
                val removed = shortcuts[index]
                saveChromeShortcuts(
                    shortcuts.filterIndexed { i, _ -> i != index },
                )
                DikcizMessages.showUndo(
                    this,
                    getString(
                        R.string.frecency_app_menu_removed, title,
                    ),
                ) {
                    val current = homeConfiguration?.chrome
                        ?.chromeShortcuts.orEmpty()
                    saveChromeShortcuts(
                        current.toMutableList().apply {
                            add(
                                index.coerceAtMost(size), removed,
                            )
                        },
                    )
                }
            }
            HoldMenuAction.UnlockPage ->
                homeConfiguration?.selectedPage()?.let {
                    setPageLocked(it.id, false)
                }
            else -> Unit
        }
    }
}
