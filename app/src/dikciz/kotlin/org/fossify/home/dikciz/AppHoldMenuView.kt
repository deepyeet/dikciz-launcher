package org.fossify.home.dikciz

import android.content.Context
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import org.fossify.home.R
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
import org.fossify.home.dikciz.ui.uiDp
import org.fossify.home.dikciz.ui.uiRowFeedbackDrawable
import org.fossify.home.dikciz.ui.uiSurfaceDrawable

/**
 * PL-2.3 hold menu view: one kit card, two pages.
 * Page one is the name (two lines) with an info button,
 * up to four shortcuts with their own icons, then the
 * four rows. "More actions" slides in at the same place;
 * Back returns. While the finger is still down the menu
 * reacts to nothing ([inertWhileFingerDown]), so nobody
 * hits Uninstall by accident.
 */
internal data class AppHoldMenuCallbacks(
    val register: (String, View?) -> Unit,
    val onShortcut: (AppShortcutItem) -> Unit,
    val onShortcutPin: (AppShortcutItem) -> Unit,
    val onQuickAction: (AppQuickActionItem) -> Unit,
    val onMoreAction: (AppMoreActionItem) -> Unit,
    val onShortcutDragInstall:
        (AppShortcutItem, View) -> Unit = { _, _ -> },
    val onPageChanged: () -> Unit = {},
)

internal class AppHoldMenuView(
    context: Context,
    private var model: AppAnchoredPopupModel,
    private val moreModel: AppFrecencyMoreModel,
    private val icon: Drawable?,
    private val windowHeightDp: Int,
    private val callbacks: AppHoldMenuCallbacks,
) : LinearLayout(context) {
    private val register get() = callbacks.register
    private val onShortcut get() = callbacks.onShortcut
    private val onShortcutPin get() = callbacks.onShortcutPin
    private val onQuickAction get() = callbacks.onQuickAction
    private val onMoreAction get() = callbacks.onMoreAction
    private val onShortcutDragInstall
        get() = callbacks.onShortcutDragInstall
    private val onPageChanged get() = callbacks.onPageChanged

    var inertWhileFingerDown: Boolean = false

    private var page: Int = 0
    private var whyText: String? = moreModel.whyText
    private var shortcutIcons: Map<String, Drawable> = emptyMap()
    private val registered = mutableSetOf<String>()

    /** Header receives TalkBack focus on open. */
    lateinit var headerView: View
        private set

    private val visibleShortcuts: Int
        get() = AppActionMenuBuilder.visibleShortcutCount(
            windowHeightDp,
            model.shortcuts.size,
            quickRowCount = model.quickActions.size,
        )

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
        contentDescription = context.getString(
            R.string.frecency_app_menu_title, model.label,
        )
        renderPage()
        registerId(AppMenuSemanticIds.POPUP, this)
    }

    fun handleBack(): Boolean {
        if (page == 0) return false
        page = 0
        renderPage()
        onPageChanged()
        return true
    }

    /** Shortcut rows arrive async; page and finger stay. */
    fun updateShortcuts(shortcuts: List<AppShortcutItem>) {
        model = model.copy(shortcuts = shortcuts)
        renderPage()
    }

    fun updateWhy(text: String?) {
        whyText = text
        if (page == 1) renderPage()
    }

    fun updateShortcutIcons(icons: Map<String, Drawable>) {
        shortcutIcons = icons
        renderPage()
    }

    fun unregisterAll() {
        registered.toList().forEach { register(it, null) }
        registered.clear()
        AppMenuSemanticIds.ALL.forEach { register(it, null) }
    }

    private fun registerId(id: String, view: View) {
        registered += id
        register(id, view)
    }

    private fun guard(action: () -> Unit) {
        if (inertWhileFingerDown) {
            // A click arriving while inert can only be a
            // fresh tap after a missed lift (long-click
            // fallback, automation): swallow it and arm
            // the menu, never run the row (P-7, no dead
            // menu, no accidental Uninstall).
            inertWhileFingerDown = false
            return
        }
        action()
    }

    private fun renderPage() {
        // Rows of the other page leave the automation tree.
        registered.filter { it != AppMenuSemanticIds.POPUP }
            .forEach { register(it, null) }
        registered.retainAll(setOf(AppMenuSemanticIds.POPUP))
        removeAllViews()
        if (page == 0) {
            headerView = buildHeader()
            addView(headerView)
            noticeText()?.let { notice ->
                addView(bodyText(notice))
            }
        } else {
            addView(buildSecondPageHeader())
            addView(whyView())
            registerId(AppMenuSemanticIds.MORE_SHEET, this)
        }
        val column = LinearLayout(context).apply {
            orientation = VERTICAL
        }
        val shortcuts = if (page == 0) {
            model.shortcuts.take(visibleShortcuts)
        } else {
            model.shortcuts.drop(visibleShortcuts)
        }
        val shortcutOffset = if (page == 0) 0 else visibleShortcuts
        shortcuts.forEachIndexed { index, shortcut ->
            column.addView(
                shortcutRow(shortcutOffset + index, shortcut),
            )
        }
        if (page == 0) {
            model.quickActions.forEach { item ->
                column.addView(quickRow(item))
            }
        } else {
            moreModel.actions.forEach { item ->
                column.addView(moreRow(item))
            }
        }
        addView(
            CappedScrollView(
                context,
                maxHeightPx = 0,
                maxHeightProvider = {
                    val h = (parent as? View)?.height?.takeIf { it > 0 }
                        ?: (windowHeightDp * resources.displayMetrics.density).toInt()
                    (h * UiSize.MENU_MAX_HEIGHT_FRACTION).toInt()
                },
            ).apply {
                isVerticalScrollBarEnabled = false
                addView(column)
            },
        )
    }

    private fun buildHeader(): View {
        val palette = UiTheme.current
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val horizontal = uiDp(UiSize.SCREEN_MARGIN_DP)
            val vertical = uiDp(UiSize.spacingDp[1])
            setPaddingRelative(horizontal, vertical, 0, vertical)
            contentDescription = listOfNotNull(
                context.getString(
                    R.string.frecency_app_menu_title, model.label,
                ),
                noticeText(),
            ).joinToString(". ")
            isFocusable = true
        }
        header.addView(
            ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                importantForAccessibility =
                    IMPORTANT_FOR_ACCESSIBILITY_NO
                icon?.let { setImageDrawable(it) }
            },
            LayoutParams(uiDp(HEADER_ICON_DP), uiDp(HEADER_ICON_DP)),
        )
        val texts = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
            setPaddingRelative(uiDp(UiSize.spacingDp[2]), 0, 0, 0)
        }
        texts.addView(TextView(context).apply {
            text = model.label
            applyUiType(
                UiTypeRole.DialogTitle,
                color = palette.onSurface,
            )
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            importantForAccessibility =
                IMPORTANT_FOR_ACCESSIBILITY_NO
        })
        subtitleText()?.let { subtitle ->
            texts.addView(TextView(context).apply {
                text = subtitle
                applyUiType(
                    UiTypeRole.Body,
                    color = palette.onSurfaceMuted,
                )
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                importantForAccessibility =
                    IMPORTANT_FOR_ACCESSIBILITY_NO
            })
        }
        header.addView(texts)
        if (model.headerInfoEnabled) {
            val info = FrameLayout(context).apply {
                isClickable = true
                isFocusable = true
                background = uiRowFeedbackDrawable()
                contentDescription = context.getString(
                    R.string.frecency_app_menu_app_info,
                )
                val size = uiDp(UiSize.TOUCH_TARGET_DP)
                layoutParams = LayoutParams(size, size)
                addView(
                    UiIcon.Info.imageView(
                        context,
                        tint = palette.onSurfaceMuted,
                    ).apply {
                        layoutParams = FrameLayout.LayoutParams(
                            uiDp(UiSize.LINE_ICON_DP),
                            uiDp(UiSize.LINE_ICON_DP),
                            Gravity.CENTER,
                        )
                    },
                )
                setOnClickListener {
                    guard {
                        onQuickAction(
                            AppQuickActionItem(
                                AppQuickAction.APP_INFO,
                                AppMenuSemanticIds.APP_INFO,
                                enabled = true,
                            ),
                        )
                    }
                }
            }
            registerId(AppMenuSemanticIds.APP_INFO, info)
            header.addView(info)
        }
        ViewCompat.setAccessibilityHeading(header, true)
        return header
    }

    private fun buildSecondPageHeader(): View {
        val palette = UiTheme.current
        // N5: 4dp start padding puts the 24dp back arrow centered inside its 48dp
        // target at 16..40dp (aligned with row icons), and 4dp gap starts the title
        // at 56dp (4 + 48 + 4), matching UiRow text start (16 + 24 + 16 = 56dp).
        val alignPad = uiDp(UiSize.spacingDp[0])
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(alignPad, 0, uiDp(UiSize.SCREEN_MARGIN_DP), 0)
        }
        val back = FrameLayout(context).apply {
            isClickable = true
            isFocusable = true
            background = uiRowFeedbackDrawable()
            contentDescription = context.getString(
                R.string.frecency_hold_back,
            )
            val size = uiDp(UiSize.TOUCH_TARGET_DP)
            layoutParams = LayoutParams(size, size)
            addView(
                UiIcon.ArrowBack.imageView(
                    context,
                    tint = palette.onSurface,
                ).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        uiDp(UiSize.LINE_ICON_DP),
                        uiDp(UiSize.LINE_ICON_DP),
                        Gravity.CENTER,
                    )
                },
            )
            setOnClickListener {
                guard {
                    page = 0
                    renderPage()
                    onPageChanged()
                }
            }
        }
        header.addView(back)
        header.addView(
            TextView(context).apply {
                // F18: second-page title is dialogTitle.
                text = context.getString(
                    R.string.frecency_app_menu_more_actions,
                )
                applyUiType(
                    UiTypeRole.DialogTitle,
                    color = palette.onSurface,
                )
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            },
            LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = alignPad
            },
        )
        ViewCompat.setAccessibilityHeading(header, true)
        return header
    }

    private fun whyView(): View {
        val palette = UiTheme.current
        return TextView(context).apply {
            text = whyText?.let {
                context.getString(
                    R.string.frecency_app_menu_why,
                ) + ": " + it
            } ?: context.getString(
                R.string.frecency_app_menu_why_loading,
            )
            applyUiType(
                UiTypeRole.Body,
                color = palette.onSurfaceMuted,
            )
            val horizontal = uiDp(UiSize.SCREEN_MARGIN_DP)
            setPadding(
                horizontal,
                uiDp(UiSize.spacingDp[0]),
                horizontal,
                uiDp(UiSize.spacingDp[1]),
            )
            // Reserved line: the async why never jumps rows.
            minHeight = uiDp(WHY_RESERVE_DP)
        }
    }

    private fun bodyText(text: String): View {
        val palette = UiTheme.current
        return TextView(context).apply {
            this.text = text
            applyUiType(
                UiTypeRole.Body,
                color = palette.onSurfaceMuted,
            )
            val horizontal = uiDp(UiSize.SCREEN_MARGIN_DP)
            setPadding(horizontal, 0, horizontal, uiDp(UiSize.spacingDp[1]))
            importantForAccessibility =
                IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    }

    private fun shortcutRow(
        index: Int,
        shortcut: AppShortcutItem,
    ): View {
        val palette = UiTheme.current
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val launch = UiRow(context).configure(
            title = shortcut.label,
            onClick = { guard { onShortcut(shortcut) } },
        )
        // Shortcut's own icon, loaded in the background;
        // a quiet placeholder keeps the row from jumping.
        val iconView = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            importantForAccessibility =
                IMPORTANT_FOR_ACCESSIBILITY_NO
            val own = shortcutIcons[shortcut.id]
            if (own != null) {
                setImageDrawable(own)
            } else {
                setImageResource(UiIcon.Apps.drawableRes)
                imageTintList = android.content.res.ColorStateList
                    .valueOf(palette.onSurfaceMuted)
            }
            layoutParams = LayoutParams(
                uiDp(UiSize.LINE_ICON_DP),
                uiDp(UiSize.LINE_ICON_DP),
            ).apply { marginEnd = uiDp(UiSize.spacingDp[3]) }
        }
        launch.addView(iconView, 0)
        launch.layoutParams =
            LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        registerId(AppMenuSemanticIds.shortcut(index), launch)
        onShortcutDragInstall(shortcut, launch)
        row.addView(launch)
        val onHome = shortcut.isPinned
        val pin = FrameLayout(context).apply {
            isClickable = true
            isFocusable = true
            isEnabled = model.shortcutPinEnabled
            alpha = if (model.shortcutPinEnabled) 1f else DISABLED_ALPHA
            background = uiRowFeedbackDrawable()
            contentDescription = context.getString(
                if (onHome) {
                    R.string.frecency_app_menu_shortcut_on_home
                } else {
                    R.string.frecency_app_menu_pin_shortcut
                },
                shortcut.label,
            )
            val size = uiDp(UiSize.TOUCH_TARGET_DP)
            layoutParams = LayoutParams(size, size)
            addView(
                UiIcon.PushPin.imageView(
                    context,
                    tint = if (onHome) {
                        palette.accent
                    } else {
                        palette.onSurfaceMuted
                    },
                ).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        uiDp(UiSize.LINE_ICON_DP),
                        uiDp(UiSize.LINE_ICON_DP),
                        Gravity.CENTER,
                    )
                },
            )
            setOnClickListener {
                guard {
                    if (model.shortcutPinEnabled) {
                        onShortcutPin(shortcut)
                    }
                }
            }
        }
        registerId(AppMenuSemanticIds.shortcutPin(index), pin)
        row.addView(pin)
        return row
    }

    private fun quickRow(item: AppQuickActionItem): View {
        val row = UiRow(context).configure(
            title = quickLabel(item),
            subtitle = item.notice?.let { noticeLabel(it) },
            icon = quickIcon(item),
            trailing = if (item.action == AppQuickAction.MORE) {
                UiRowTrailing.Arrow
            } else {
                UiRowTrailing.Nothing
            },
            destructive = item.destructive,
            onClick = {
                guard {
                    if (!item.enabled) return@guard
                    if (item.action == AppQuickAction.MORE) {
                        UiHaptics.perform(this, UiHaptic.MenuOpens)
                        page = 1
                        renderPage()
                        onPageChanged()
                    } else {
                        onQuickAction(item)
                    }
                }
            },
        )
        styleDisabled(row, item.enabled)
        registerId(item.semanticId, row)
        return row
    }

    private fun moreRow(item: AppMoreActionItem): View {
        val row = UiRow(context).configure(
            title = moreLabel(item),
            subtitle = item.notice?.let { noticeLabel(it) },
            icon = moreIcon(item),
            trailing = if (item.isActive) {
                UiRowTrailing.Value
            } else {
                UiRowTrailing.Nothing
            },
            value = if (item.isActive) "\u2713" else null,
            destructive = item.destructive,
            onClick = {
                guard {
                    if (item.enabled) onMoreAction(item)
                }
            },
        )
        styleDisabled(row, item.enabled)
        registerId(item.semanticId, row)
        return row
    }

    /** F18: a disabled row keeps an outline, not just alpha. */
    private fun styleDisabled(row: UiRow, enabled: Boolean) {
        row.isEnabled = enabled
        if (!enabled) {
            row.alpha = DISABLED_ALPHA
            row.background = uiSurfaceDrawable(
                fill = android.graphics.Color.TRANSPARENT,
                cornerDp = UiSize.CORNER_CARD_DP,
                stroke = UiTheme.current.divider,
            )
        }
    }

    private fun quickLabel(item: AppQuickActionItem): String =
        context.getString(
            when (item.action) {
                AppQuickAction.APP_INFO ->
                    R.string.frecency_app_menu_app_info
                AppQuickAction.HOME_TOGGLE -> if (item.isRemove) {
                    R.string.frecency_app_menu_remove_from_home
                } else {
                    R.string.frecency_app_menu_add_to_home
                }
                AppQuickAction.EDIT_NAME ->
                    R.string.frecency_app_menu_edit_name
                AppQuickAction.UNINSTALL ->
                    R.string.frecency_app_menu_uninstall
                AppQuickAction.UNINSTALL_UPDATES ->
                    R.string.frecency_app_menu_uninstall_updates
                AppQuickAction.DISABLE ->
                    R.string.frecency_app_menu_disable
                AppQuickAction.SETTINGS ->
                    R.string.frecency_app_menu_settings
                AppQuickAction.UNLOCK_PAGE ->
                    R.string.frecency_app_menu_unlock_page
                AppQuickAction.CATEGORY_MOVE ->
                    R.string.frecency_app_menu_move_category
                AppQuickAction.MOVE_TO_PAGE ->
                    R.string.frecency_app_menu_move_to_page
                AppQuickAction.MORE ->
                    R.string.frecency_app_menu_more_actions
            },
        )

    private fun quickIcon(item: AppQuickActionItem): UiIcon =
        when (item.action) {
            AppQuickAction.APP_INFO -> UiIcon.Info
            AppQuickAction.HOME_TOGGLE ->
                if (item.isRemove) UiIcon.Remove else UiIcon.Add
            AppQuickAction.EDIT_NAME -> UiIcon.Edit
            AppQuickAction.UNINSTALL,
            AppQuickAction.UNINSTALL_UPDATES -> UiIcon.Delete
            AppQuickAction.DISABLE -> UiIcon.Block
            AppQuickAction.SETTINGS -> UiIcon.Settings
            AppQuickAction.UNLOCK_PAGE -> UiIcon.LockOpen
            AppQuickAction.CATEGORY_MOVE -> UiIcon.Category
            AppQuickAction.MOVE_TO_PAGE -> UiIcon.Home
            AppQuickAction.MORE -> UiIcon.MoreHoriz
        }

    private fun moreLabel(item: AppMoreActionItem): String =
        context.getString(
            when (item.action) {
                AppMoreAction.PIN ->
                    R.string.frecency_app_menu_always_show
                AppMoreAction.DEMOTE ->
                    R.string.frecency_app_menu_show_less
                AppMoreAction.DONT_LEARN ->
                    R.string.frecency_app_menu_dont_learn
                AppMoreAction.ADD_CATEGORY ->
                    R.string.frecency_app_menu_add_category
                AppMoreAction.ADD_FOLDER ->
                    R.string.frecency_app_menu_add_folder
                AppMoreAction.HIDE -> if (item.isActive) {
                    R.string.frecency_app_menu_unhide
                } else {
                    R.string.frecency_app_menu_hide
                }
                AppMoreAction.ARCHIVE -> if (item.isActive) {
                    R.string.frecency_app_menu_unarchive
                } else {
                    R.string.frecency_app_menu_archive
                }
                AppMoreAction.NOTIFICATIONS ->
                    R.string.frecency_app_menu_notifications
                AppMoreAction.WIDGETS ->
                    R.string.frecency_app_menu_widgets
                AppMoreAction.STORE ->
                    R.string.frecency_app_menu_store
                AppMoreAction.PROJECT_TRAY ->
                    R.string.frecency_app_menu_project_tray
                AppMoreAction.EDIT ->
                    R.string.frecency_app_menu_edit_tile
                AppMoreAction.CATEGORY_MOVE ->
                    R.string.frecency_app_menu_move_category
                AppMoreAction.MOVE_TO_PAGE ->
                    R.string.frecency_app_menu_move_to_page
                AppMoreAction.FORCE_STOP ->
                    R.string.frecency_app_menu_force_stop
            },
        )

    private fun moreIcon(item: AppMoreActionItem): UiIcon =
        when (item.action) {
            AppMoreAction.PIN -> UiIcon.PushPin
            AppMoreAction.DEMOTE -> UiIcon.ExpandMore
            AppMoreAction.DONT_LEARN -> UiIcon.Block
            AppMoreAction.ADD_CATEGORY -> UiIcon.Category
            AppMoreAction.ADD_FOLDER -> UiIcon.Folder
            AppMoreAction.HIDE ->
                if (item.isActive) {
                    UiIcon.Visibility
                } else {
                    UiIcon.VisibilityOff
                }
            AppMoreAction.ARCHIVE -> UiIcon.Archive
            AppMoreAction.NOTIFICATIONS -> UiIcon.Notifications
            AppMoreAction.WIDGETS -> UiIcon.Widgets
            AppMoreAction.STORE -> UiIcon.OpenInNew
            AppMoreAction.PROJECT_TRAY -> UiIcon.Favorite
            AppMoreAction.EDIT -> UiIcon.Edit
            AppMoreAction.CATEGORY_MOVE -> UiIcon.Category
            AppMoreAction.MOVE_TO_PAGE -> UiIcon.Home
            AppMoreAction.FORCE_STOP -> UiIcon.Close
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

    private fun subtitleText(): String? {
        val parts = mutableListOf<String>()
        model.originalLabel?.let {
            parts += context.getString(
                R.string.frecency_app_menu_original_name, it,
            )
        }
        if (model.isWorkProfile) {
            parts += context.getString(
                R.string.frecency_app_menu_work_profile,
            )
        }
        if (model.isDisabledApp) {
            parts += context.getString(
                R.string.frecency_app_menu_disabled_app,
            )
        }
        return parts.takeIf { it.isNotEmpty() }
            ?.joinToString(" · ")
    }

    private fun noticeText(): String? = when {
        model.isSafeMode -> context.getString(
            R.string.frecency_app_menu_safe_mode,
        )
        model.isPageLocked -> context.getString(
            R.string.frecency_app_menu_page_locked,
        )
        else -> null
    }

    private companion object {
        const val HEADER_ICON_DP = 40
        const val WHY_RESERVE_DP = 28
        const val DISABLED_ALPHA = 0.55f
    }
}
