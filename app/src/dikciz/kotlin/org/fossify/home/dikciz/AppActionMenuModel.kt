package org.fossify.home.dikciz

/**
 * PL-2.1 pure hold-menu model: plan 1.8 as a table.
 * Item, state and rights in; rows of both pages out.
 * No Android types — anchor geometry is [AppAnchorBounds]
 * floats, not `RectF`, so the whole builder is
 * JVM-testable. The view layer renders this model; it
 * never re-derives which actions exist. Nothing Android
 * forbids disappears silently: it stays as a row with a
 * [AppMenuNotice] saying why and where it works (P-7).
 */

internal enum class AppSurface {
    HOME_TILE,
    GROUP_MEMBER,
    DRAWER_ROW,
    FRECENT_DOCK,
    SUGGESTIONS_OR_FREQUENT,
    CATEGORIES_TILE,
    HTML_WIDGET_CELL,
}

/** Screen-space anchor rectangle in pixels. */
internal data class AppAnchorBounds(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f

    companion object {
        val EMPTY = AppAnchorBounds(0f, 0f, 0f, 0f)
    }
}

internal data class AppShortcutItem(
    val id: String,
    val shortLabel: String,
    val longLabel: String?,
    val packageName: String,
    val userSerialNumber: Long,
    val rank: Int,
    val isManifest: Boolean,
    val isPinned: Boolean = false,
) {
    val label: String get() = shortLabel.ifBlank { longLabel ?: id }
}

internal data class AppFrecencyFlags(
    val isPinned: Boolean = false,
    val isDemoted: Boolean = false,
    val isDontLearn: Boolean = false,
    val inProjectTray: Boolean = false,
    val isHidden: Boolean = false,
    val isArchived: Boolean = false,
    val canForceStop: Boolean = false,
)

internal data class AppActionRequest(
    val target: AppTargetKey,
    val label: String,
    val surface: AppSurface,
    val anchorBoundsPx: AppAnchorBounds = AppAnchorBounds.EMPTY,
    val tileId: String? = null,
    val pageId: String? = null,
    val widgetId: String? = null,
    val categoryId: String? = null,
    // DR-1 two lock axes: isPageLocked is the target-page lock
    // only (Add/Remove/shortcut-pin/B8 notice); isWidgetLocked
    // is the source widget's editing lock (Edit/chips). The
    // widget axis may be a caller superset (page/safe/fallback/
    // quarantine already folded in); it never blocks Add.
    val isPageLocked: Boolean = false,
    val isWidgetLocked: Boolean = false,
    val isSafeMode: Boolean = false,
    val isSystemApp: Boolean = false,
    val isUpdatedSystemApp: Boolean = false,
    val canUninstall: Boolean = true,
    /** Frecency itself: no hide/archive/uninstall/force stop. */
    val isSelf: Boolean = false,
    /** Android-disabled app: rows stay, with the reason shown. */
    val isDisabledApp: Boolean = false,
    /** Original label when [label] is the owner's own name. */
    val originalLabel: String? = null,
    val shortcuts: List<AppShortcutItem> = emptyList(),
    val frecencyWhyText: String? = null,
    val frecencyFlags: AppFrecencyFlags = AppFrecencyFlags(),
)

/** Why a row is blocked or where the real action lives. */
internal enum class AppMenuNotice {
    PageLocked,
    SafeMode,
    DisableInAppInfo,
    CannotUninstall,
    ForceStopInAppInfo,
    WorkCopyOnly,
    DisabledApp,
}

internal enum class AppQuickAction {
    APP_INFO,
    HOME_TOGGLE,
    EDIT_NAME,
    UNINSTALL,
    UNINSTALL_UPDATES,
    DISABLE,
    SETTINGS,
    UNLOCK_PAGE,
    CATEGORY_MOVE,
    MOVE_TO_PAGE,
    MORE,
}

internal enum class AppMoreAction {
    PIN,
    DEMOTE,
    DONT_LEARN,
    ADD_CATEGORY,
    ADD_FOLDER,
    HIDE,
    ARCHIVE,
    NOTIFICATIONS,
    WIDGETS,
    STORE,
    PROJECT_TRAY,
    EDIT,
    CATEGORY_MOVE,
    MOVE_TO_PAGE,
    FORCE_STOP,
}

internal data class AppQuickActionItem(
    val action: AppQuickAction,
    val semanticId: String,
    val enabled: Boolean,
    /** HOME_TOGGLE only: true = Remove, false = Add to Home. */
    val isRemove: Boolean = false,
    val destructive: Boolean = false,
    val notice: AppMenuNotice? = null,
)

internal data class AppMoreActionItem(
    val action: AppMoreAction,
    val semanticId: String,
    val enabled: Boolean = true,
    val destructive: Boolean = false,
    /** Toggle state the label reflects (Pin vs Unpin, …). */
    val isActive: Boolean = false,
    val notice: AppMenuNotice? = null,
)

internal data class AppAnchoredPopupModel(
    val label: String,
    val shortcuts: List<AppShortcutItem>,
    val shortcutPinEnabled: Boolean,
    val quickActions: List<AppQuickActionItem>,
    val contextualChip: AppQuickActionItem? = null,
    /** Header info button opens App info (plan 1.8). */
    val headerInfoEnabled: Boolean = true,
    val originalLabel: String? = null,
    val isSelf: Boolean = false,
    val isDisabledApp: Boolean = false,
    /** A-14 notice: why editing is disabled, if it is. */
    val isPageLocked: Boolean = false,
    val isSafeMode: Boolean = false,
    val isWorkProfile: Boolean = false,
)

internal data class AppFrecencyMoreModel(
    val label: String,
    val whyText: String?,
    val actions: List<AppMoreActionItem>,
)

/** Stable automation/TalkBack semantic IDs (MCP contract). */
internal object AppMenuSemanticIds {
    const val POPUP = "app_menu:popup"
    const val MORE_SHEET = "app_menu:more_sheet"
    const val APP_INFO = "app_menu:action:app_info"
    const val HOME_TOGGLE = "app_menu:action:home_toggle"
    const val EDIT_NAME = "app_menu:action:edit_name"
    const val UNINSTALL = "app_menu:action:uninstall"
    const val UNINSTALL_UPDATES =
        "app_menu:action:uninstall_updates"
    const val DISABLE = "app_menu:action:disable"
    const val SETTINGS = "app_menu:action:settings"
    const val UNLOCK_PAGE = "app_menu:action:unlock_page"
    const val CATEGORY_MOVE = "app_menu:action:category_move"
    const val MOVE_TO_PAGE = "app_menu:action:move_to_page"
    const val MORE = "app_menu:action:more"

    fun shortcut(index: Int): String = "app_menu:shortcut:$index"
    fun shortcutPin(index: Int): String =
        "app_menu:shortcut:$index:pin"

    fun more(action: AppMoreAction): String = when (action) {
        AppMoreAction.PIN -> "app_menu:more:pin"
        AppMoreAction.DEMOTE -> "app_menu:more:demote"
        AppMoreAction.DONT_LEARN -> "app_menu:more:dont_learn"
        AppMoreAction.ADD_CATEGORY -> "app_menu:more:add_category"
        AppMoreAction.ADD_FOLDER -> "app_menu:more:add_folder"
        AppMoreAction.HIDE -> "app_menu:more:hide"
        AppMoreAction.ARCHIVE -> "app_menu:more:archive"
        AppMoreAction.NOTIFICATIONS -> "app_menu:more:notifications"
        AppMoreAction.WIDGETS -> "app_menu:more:widgets"
        AppMoreAction.STORE -> "app_menu:more:store"
        AppMoreAction.PROJECT_TRAY -> "app_menu:more:project_tray"
        AppMoreAction.EDIT -> "app_menu:more:edit"
        AppMoreAction.CATEGORY_MOVE -> CATEGORY_MOVE
        AppMoreAction.MOVE_TO_PAGE -> MOVE_TO_PAGE
        AppMoreAction.FORCE_STOP -> "app_menu:more:force_stop"
    }

    val ALL: List<String> = (listOf(
        POPUP, MORE_SHEET, APP_INFO, HOME_TOGGLE, EDIT_NAME,
        UNINSTALL, UNINSTALL_UPDATES, DISABLE, SETTINGS,
        UNLOCK_PAGE, CATEGORY_MOVE, MOVE_TO_PAGE, MORE,
    ) + (0 until AppActionMenuBuilder.MAXIMUM_POPUP_SHORTCUTS)
        .flatMap { listOf(shortcut(it), shortcutPin(it)) } +
        AppMoreAction.entries.map(::more)).distinct()
}

internal object AppActionMenuBuilder {
    const val MAXIMUM_POPUP_SHORTCUTS = 4

    /**
     * Dedup by id (first wins), manifest-pinned first, then
     * manifest, then rank; cap at [MAXIMUM_POPUP_SHORTCUTS].
     */
    fun normalizeShortcuts(
        shortcuts: List<AppShortcutItem>,
    ): List<AppShortcutItem> = shortcuts
        .filter { it.id.isNotBlank() && it.label.isNotBlank() }
        .distinctBy { it.id }
        .sortedWith(
            compareByDescending<AppShortcutItem> {
                it.isManifest && it.isPinned
            }.thenByDescending { it.isManifest }
                .thenBy { it.rank }
                .thenBy { it.id },
        )
        .take(MAXIMUM_POPUP_SHORTCUTS)

    /**
     * Shortcuts shown on page one (plan 1.8): as many as fit
     * into 60% of the window height beside the header and
     * the four rows, at least two, at most four. The rest
     * move to page two; the menu scrolls rather than
     * covering the icon when even two do not fit.
     */
    fun visibleShortcutCount(
        windowHeightDp: Int,
        shortcutCount: Int,
        headerDp: Int = 64,
        rowDp: Int = 48,
        quickRowCount: Int = 4,
    ): Int {
        if (shortcutCount <= 0) return 0
        val cap = (windowHeightDp * 3) / 5
        val fixed = headerDp + quickRowCount * rowDp + 16
        val fits = ((cap - fixed) / rowDp).coerceAtLeast(0)
        return fits.coerceIn(
            minOf(2, shortcutCount),
            minOf(MAXIMUM_POPUP_SHORTCUTS, shortcutCount),
        )
    }

    fun buildPopup(request: AppActionRequest): AppAnchoredPopupModel {
        val layoutBlocked = request.isSafeMode || request.isPageLocked
        val isOnHome = request.surface == AppSurface.HOME_TILE ||
            request.surface == AppSurface.GROUP_MEMBER
        if (request.isSelf) {
            // Plan 1.8: Add to Home and Frecency settings
            // only; no hide, archive, uninstall, force stop,
            // and no second page.
            return AppAnchoredPopupModel(
                label = request.label,
                shortcuts = emptyList(),
                shortcutPinEnabled = false,
                quickActions = listOf(
                    homeToggle(request, isOnHome, layoutBlocked),
                    AppQuickActionItem(
                        AppQuickAction.SETTINGS,
                        AppMenuSemanticIds.SETTINGS,
                        enabled = true,
                    ),
                ),
                originalLabel = request.originalLabel,
                isSelf = true,
                isPageLocked = request.isPageLocked,
                isSafeMode = request.isSafeMode,
                isWorkProfile = request.target.isWorkProfile,
            )
        }
        val quick = mutableListOf<AppQuickActionItem>()
        if (request.isPageLocked && !request.isSafeMode) {
            // Locked page: layout rows are replaced by the
            // way out (plan 1.8), never silently disabled.
            quick += AppQuickActionItem(
                AppQuickAction.UNLOCK_PAGE,
                AppMenuSemanticIds.UNLOCK_PAGE,
                enabled = true,
                notice = AppMenuNotice.PageLocked,
            )
        } else {
            quick += homeToggle(request, isOnHome, layoutBlocked)
        }
        quick += AppQuickActionItem(
            AppQuickAction.EDIT_NAME,
            AppMenuSemanticIds.EDIT_NAME,
            enabled = !request.isSafeMode,
            notice = if (request.isSafeMode) {
                AppMenuNotice.SafeMode
            } else {
                null
            },
        )
        quick += uninstallRow(request)
        quick += AppQuickActionItem(
            AppQuickAction.MORE,
            AppMenuSemanticIds.MORE,
            enabled = true,
        )
        return AppAnchoredPopupModel(
            label = request.label,
            shortcuts = normalizeShortcuts(request.shortcuts),
            shortcutPinEnabled = !layoutBlocked,
            quickActions = quick,
            originalLabel = request.originalLabel,
            isDisabledApp = request.isDisabledApp,
            isPageLocked = request.isPageLocked,
            isSafeMode = request.isSafeMode,
            isWorkProfile = request.target.isWorkProfile,
        )
    }

    private fun homeToggle(
        request: AppActionRequest,
        isOnHome: Boolean,
        layoutBlocked: Boolean,
    ): AppQuickActionItem = AppQuickActionItem(
        AppQuickAction.HOME_TOGGLE,
        AppMenuSemanticIds.HOME_TOGGLE,
        // Scope 1 layout mutation (E6 P2.2-F1): Remove and
        // Add to Home both mutate the target page layout,
        // so locked target page or safe mode blocks both.
        // A locked source widget does not (DR-1).
        enabled = !layoutBlocked,
        isRemove = isOnHome,
        notice = when {
            request.isSafeMode -> AppMenuNotice.SafeMode
            request.isPageLocked -> AppMenuNotice.PageLocked
            else -> null
        },
    )

    private fun uninstallRow(
        request: AppActionRequest,
    ): AppQuickActionItem = when {
        request.isSystemApp && request.isUpdatedSystemApp ->
            AppQuickActionItem(
                AppQuickAction.UNINSTALL_UPDATES,
                AppMenuSemanticIds.UNINSTALL_UPDATES,
                enabled = true,
                destructive = true,
            )
        request.isSystemApp -> AppQuickActionItem(
            AppQuickAction.DISABLE,
            AppMenuSemanticIds.DISABLE,
            enabled = true,
            notice = AppMenuNotice.DisableInAppInfo,
        )
        !request.canUninstall -> AppQuickActionItem(
            AppQuickAction.UNINSTALL,
            AppMenuSemanticIds.UNINSTALL,
            enabled = false,
            destructive = true,
            notice = AppMenuNotice.CannotUninstall,
        )
        else -> AppQuickActionItem(
            AppQuickAction.UNINSTALL,
            AppMenuSemanticIds.UNINSTALL,
            enabled = true,
            destructive = true,
        )
    }

    fun buildMore(request: AppActionRequest): AppFrecencyMoreModel {
        if (request.isSelf) {
            return AppFrecencyMoreModel(request.label, null, emptyList())
        }
        val flags = request.frecencyFlags
        val workNotice = if (request.target.isWorkProfile) {
            AppMenuNotice.WorkCopyOnly
        } else {
            null
        }
        fun item(
            action: AppMoreAction,
            isActive: Boolean = false,
            enabled: Boolean = true,
            destructive: Boolean = false,
            notice: AppMenuNotice? = null,
        ) = AppMoreActionItem(
            action,
            AppMenuSemanticIds.more(action),
            enabled = enabled,
            destructive = destructive,
            isActive = isActive,
            notice = notice,
        )
        val actions = mutableListOf(
            item(AppMoreAction.PIN, flags.isPinned, notice = workNotice),
            item(AppMoreAction.DEMOTE, flags.isDemoted, notice = workNotice),
            item(
                AppMoreAction.DONT_LEARN,
                flags.isDontLearn,
                notice = workNotice,
            ),
            item(AppMoreAction.ADD_CATEGORY),
            item(AppMoreAction.ADD_FOLDER),
            item(AppMoreAction.HIDE, flags.isHidden, notice = workNotice),
            item(
                AppMoreAction.ARCHIVE,
                flags.isArchived,
                notice = workNotice,
            ),
            item(AppMoreAction.NOTIFICATIONS),
            item(AppMoreAction.WIDGETS),
            item(AppMoreAction.STORE),
            item(AppMoreAction.PROJECT_TRAY, flags.inProjectTray),
        )
        if (request.surface == AppSurface.CATEGORIES_TILE) {
            actions += item(
                AppMoreAction.CATEGORY_MOVE,
                enabled = !request.isSafeMode &&
                    !request.isPageLocked && !request.isWidgetLocked,
            )
        }
        if (request.surface == AppSurface.GROUP_MEMBER) {
            actions += item(
                AppMoreAction.MOVE_TO_PAGE,
                enabled = !request.isSafeMode &&
                    !request.isPageLocked && !request.isWidgetLocked,
            )
        }
        if (request.surface == AppSurface.HOME_TILE ||
            request.surface == AppSurface.SUGGESTIONS_OR_FREQUENT ||
            request.surface == AppSurface.HTML_WIDGET_CELL ||
            request.surface == AppSurface.GROUP_MEMBER
        ) {
            actions += item(
                AppMoreAction.EDIT,
                enabled = !request.isSafeMode &&
                    !request.isPageLocked && !request.isWidgetLocked,
            )
        }
        // Force stop is always present (plan 1.8): direct
        // when Shizuku/root is ready, else it opens App
        // info, where Android offers it, and says so.
        actions += item(
            AppMoreAction.FORCE_STOP,
            destructive = true,
            notice = if (flags.canForceStop) {
                null
            } else {
                AppMenuNotice.ForceStopInAppInfo
            },
        )
        return AppFrecencyMoreModel(
            label = request.label,
            whyText = request.frecencyWhyText?.trim()?.ifBlank { null },
            actions = actions,
        )
    }
}

/**
 * P2.2-F1 target-page lock resolution: an explicit [pageId]
 * wins, otherwise the selected page is the placement
 * target. Missing page/config fails closed (locked) so
 * Add to Home never mutates an unknown page.
 */
internal fun resolveTargetPageLocked(
    pageId: String?,
    pages: List<Pair<String, Boolean>>,
    selectedPageId: String?,
): Boolean {
    val targetId = pageId ?: selectedPageId ?: return true
    return pages.firstOrNull { it.first == targetId }?.second ?: true
}
