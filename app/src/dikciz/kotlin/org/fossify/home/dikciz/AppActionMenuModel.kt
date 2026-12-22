package org.fossify.home.dikciz

/**
 * P2.2 pure menu model: one Pixel-style anchored popup (Layer 1) plus
 * the Frecency & More sheet (Layer 2) for every app surface. No Android
 * types — anchor geometry is [AppAnchorBounds] floats, not `RectF`, so
 * the whole builder is JVM-testable. The view layer renders this model;
 * it never re-derives which actions exist.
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
    val canUninstall: Boolean = true,
    val shortcuts: List<AppShortcutItem> = emptyList(),
    val frecencyWhyText: String? = null,
    val frecencyFlags: AppFrecencyFlags = AppFrecencyFlags(),
)

internal enum class AppQuickAction {
    APP_INFO,
    HOME_TOGGLE,
    UNINSTALL,
    CATEGORY_MOVE,
    MOVE_TO_PAGE,
    MORE,
}

internal enum class AppMoreAction {
    PIN,
    DEMOTE,
    DONT_LEARN,
    PROJECT_TRAY,
    HIDE,
    ARCHIVE,
    EDIT,
    FORCE_STOP,
}

internal data class AppQuickActionItem(
    val action: AppQuickAction,
    val semanticId: String,
    val enabled: Boolean,
    /** HOME_TOGGLE only: true = Remove, false = Add to Home. */
    val isRemove: Boolean = false,
)

internal data class AppMoreActionItem(
    val action: AppMoreAction,
    val semanticId: String,
    val enabled: Boolean = true,
    val destructive: Boolean = false,
    /** Toggle state the label reflects (Pin vs Unpin, …). */
    val isActive: Boolean = false,
)

internal data class AppAnchoredPopupModel(
    val label: String,
    val shortcuts: List<AppShortcutItem>,
    val shortcutPinEnabled: Boolean,
    val quickActions: List<AppQuickActionItem>,
    val contextualChip: AppQuickActionItem?,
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

/** Stable automation/TalkBack semantic IDs (MCP contract, P2.2-T4). */
internal object AppMenuSemanticIds {
    const val POPUP = "app_menu:popup"
    const val MORE_SHEET = "app_menu:more_sheet"
    const val APP_INFO = "app_menu:action:app_info"
    const val HOME_TOGGLE = "app_menu:action:home_toggle"
    const val UNINSTALL = "app_menu:action:uninstall"
    const val CATEGORY_MOVE = "app_menu:action:category_move"
    const val MOVE_TO_PAGE = "app_menu:action:move_to_page"
    const val MORE = "app_menu:action:more"

    fun shortcut(index: Int): String = "app_menu:shortcut:$index"
    fun shortcutPin(index: Int): String = "app_menu:shortcut:$index:pin"

    fun more(action: AppMoreAction): String = when (action) {
        AppMoreAction.PIN -> "app_menu:more:pin"
        AppMoreAction.DEMOTE -> "app_menu:more:demote"
        AppMoreAction.DONT_LEARN -> "app_menu:more:dont_learn"
        AppMoreAction.PROJECT_TRAY -> "app_menu:more:project_tray"
        AppMoreAction.HIDE -> "app_menu:more:hide"
        AppMoreAction.ARCHIVE -> "app_menu:more:archive"
        AppMoreAction.EDIT -> "app_menu:more:edit"
        AppMoreAction.FORCE_STOP -> "app_menu:more:force_stop"
    }

    val ALL: List<String> = listOf(
        POPUP, MORE_SHEET, APP_INFO, HOME_TOGGLE, UNINSTALL,
        CATEGORY_MOVE, MOVE_TO_PAGE, MORE,
    ) + (0 until AppActionMenuBuilder.MAXIMUM_POPUP_SHORTCUTS)
        .flatMap { listOf(shortcut(it), shortcutPin(it)) } +
        AppMoreAction.entries.map(::more)
}

internal object AppActionMenuBuilder {
    const val MAXIMUM_POPUP_SHORTCUTS = 4

    /**
     * Dedup by id (first wins), manifest-pinned first, then manifest,
     * then rank; cap at [MAXIMUM_POPUP_SHORTCUTS].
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

    fun buildPopup(request: AppActionRequest): AppAnchoredPopupModel {
        // Layout mutation (Add/Remove/pin) answers to the
        // target page; widget editing (chips) also answers to
        // the source widget's own lock (DR-1).
        val layoutBlocked = request.isSafeMode || request.isPageLocked
        val widgetEditingBlocked = layoutBlocked || request.isWidgetLocked
        val isOnHome = request.surface == AppSurface.HOME_TILE ||
            request.surface == AppSurface.GROUP_MEMBER
        val quick = mutableListOf(
            AppQuickActionItem(
                AppQuickAction.APP_INFO,
                AppMenuSemanticIds.APP_INFO,
                enabled = true,
            ),
            AppQuickActionItem(
                AppQuickAction.HOME_TOGGLE,
                AppMenuSemanticIds.HOME_TOGGLE,
                // Scope 1 layout mutation (E6 P2.2-F1): Remove and
                // Add to Home both mutate the target page layout,
                // so locked target page or safe mode blocks both.
                // A locked source widget does not (DR-1).
                enabled = !layoutBlocked,
                isRemove = isOnHome,
            ),
        )
        if (request.canUninstall && !request.isSystemApp) {
            quick += AppQuickActionItem(
                AppQuickAction.UNINSTALL,
                AppMenuSemanticIds.UNINSTALL,
                enabled = true,
            )
        }
        quick += AppQuickActionItem(
            AppQuickAction.MORE,
            AppMenuSemanticIds.MORE,
            enabled = true,
        )
        val chip = when (request.surface) {
            AppSurface.CATEGORIES_TILE -> AppQuickActionItem(
                AppQuickAction.CATEGORY_MOVE,
                AppMenuSemanticIds.CATEGORY_MOVE,
                enabled = !widgetEditingBlocked,
            )
            AppSurface.GROUP_MEMBER -> AppQuickActionItem(
                AppQuickAction.MOVE_TO_PAGE,
                AppMenuSemanticIds.MOVE_TO_PAGE,
                enabled = !widgetEditingBlocked,
            )
            else -> null
        }
        return AppAnchoredPopupModel(
            label = request.label,
            shortcuts = normalizeShortcuts(request.shortcuts),
            shortcutPinEnabled = !layoutBlocked,
            quickActions = quick,
            contextualChip = chip,
            isPageLocked = request.isPageLocked,
            isSafeMode = request.isSafeMode,
            isWorkProfile = request.target.isWorkProfile,
        )
    }

    fun buildMore(request: AppActionRequest): AppFrecencyMoreModel {
        val flags = request.frecencyFlags
        val actions = mutableListOf(
            AppMoreActionItem(
                AppMoreAction.PIN,
                AppMenuSemanticIds.more(AppMoreAction.PIN),
                isActive = flags.isPinned,
            ),
            AppMoreActionItem(
                AppMoreAction.DEMOTE,
                AppMenuSemanticIds.more(AppMoreAction.DEMOTE),
                isActive = flags.isDemoted,
            ),
            AppMoreActionItem(
                AppMoreAction.DONT_LEARN,
                AppMenuSemanticIds.more(AppMoreAction.DONT_LEARN),
                isActive = flags.isDontLearn,
            ),
            AppMoreActionItem(
                AppMoreAction.PROJECT_TRAY,
                AppMenuSemanticIds.more(AppMoreAction.PROJECT_TRAY),
                isActive = flags.inProjectTray,
            ),
            AppMoreActionItem(
                AppMoreAction.HIDE,
                AppMenuSemanticIds.more(AppMoreAction.HIDE),
                isActive = flags.isHidden,
            ),
            AppMoreActionItem(
                AppMoreAction.ARCHIVE,
                AppMenuSemanticIds.more(AppMoreAction.ARCHIVE),
                isActive = flags.isArchived,
            ),
        )
        if (request.surface == AppSurface.HOME_TILE ||
            request.surface == AppSurface.SUGGESTIONS_OR_FREQUENT ||
            request.surface == AppSurface.HTML_WIDGET_CELL ||
            request.surface == AppSurface.GROUP_MEMBER
        ) {
            actions += AppMoreActionItem(
                AppMoreAction.EDIT,
                AppMenuSemanticIds.more(AppMoreAction.EDIT),
                enabled = !request.isSafeMode &&
                    !request.isPageLocked && !request.isWidgetLocked,
            )
        }
        if (flags.canForceStop) {
            actions += AppMoreActionItem(
                AppMoreAction.FORCE_STOP,
                AppMenuSemanticIds.more(AppMoreAction.FORCE_STOP),
                destructive = true,
            )
        }
        return AppFrecencyMoreModel(
            label = request.label,
            whyText = request.frecencyWhyText?.trim()?.ifBlank { null },
            actions = actions,
        )
    }
}

/**
 * P2.2-F1 target-page lock resolution: an explicit [pageId] wins,
 * otherwise the selected page is the placement target. Missing
 * page/config fails closed (locked) so Add to Home never mutates
 * an unknown page.
 */
internal fun resolveTargetPageLocked(
    pageId: String?,
    pages: List<Pair<String, Boolean>>,
    selectedPageId: String?,
): Boolean {
    val targetId = pageId ?: selectedPageId ?: return true
    return pages.firstOrNull { it.first == targetId }?.second ?: true
}
