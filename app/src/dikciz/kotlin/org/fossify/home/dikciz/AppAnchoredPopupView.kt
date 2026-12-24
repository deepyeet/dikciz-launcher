package org.fossify.home.dikciz

import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import org.fossify.home.R
import kotlin.math.roundToInt

/**
 * P2.2-T2 Layer 1 anchored popup. Geometry is a pure helper
 * ([AppActionPopupAnchorCalculator]); this view only renders the
 * [AppAnchoredPopupModel] it is handed. Touch targets and dp
 * conversion come from P2.1 `LauncherDesignTokens`; header
 * icon/title (32dp/14sp) have no token surface yet and stay
 * named constants here.
 */
internal object AppActionPopupAnchorCalculator {
    data class Placement(
        val leftPx: Int,
        val topPx: Int,
        val aboveAnchor: Boolean,
    )

    /**
     * Above the anchor when it fits in the safe area, else below,
     * else clamped inside the safe area. Horizontally centred on the
     * anchor, clamped to [insetPx] from both safe edges.
     */
    fun place(
        anchor: AppAnchorBounds,
        popupWidthPx: Int,
        popupHeightPx: Int,
        safeLeftPx: Int,
        safeTopPx: Int,
        safeRightPx: Int,
        safeBottomPx: Int,
        insetPx: Int,
        gapPx: Int,
    ): Placement {
        val maxLeft = (safeRightPx - insetPx - popupWidthPx)
            .coerceAtLeast(safeLeftPx + insetPx)
        val left = (anchor.centerX - popupWidthPx / 2f).roundToInt()
            .coerceIn(safeLeftPx + insetPx, maxLeft)
        val aboveTop = anchor.top.roundToInt() - gapPx - popupHeightPx
        if (aboveTop >= safeTopPx + insetPx) {
            return Placement(left, aboveTop, aboveAnchor = true)
        }
        val belowTop = anchor.bottom.roundToInt() + gapPx
        if (belowTop + popupHeightPx <= safeBottomPx - insetPx) {
            return Placement(left, belowTop, aboveAnchor = false)
        }
        val maxTop = (safeBottomPx - insetPx - popupHeightPx)
            .coerceAtLeast(safeTopPx + insetPx)
        return Placement(
            left,
            belowTop.coerceIn(safeTopPx + insetPx, maxTop),
            aboveAnchor = false,
        )
    }
}

internal class AppAnchoredPopupView(
    context: Context,
    private val model: AppAnchoredPopupModel,
    private val icon: Drawable?,
    private val register: (String, View?) -> Unit,
    private val onShortcut: (AppShortcutItem) -> Unit,
    private val onShortcutPin: (AppShortcutItem) -> Unit,
    private val onQuickAction: (AppQuickActionItem) -> Unit,
    private val onShortcutDragInstall:
        (AppShortcutItem, View) -> Unit = { _, _ -> },
) : ScrollView(context) {

    /** Header receives TalkBack focus on open. */
    val headerView: View

    init {
        contentDescription = context.getString(
            R.string.frecency_app_menu_title, model.label,
        )
        isFillViewport = false
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(PADDING_DP), dp(PADDING_DP), dp(PADDING_DP), dp(PADDING_DP))
            background = GradientDrawable().apply {
                cornerRadius = dp(CORNER_DP).toFloat()
                setColor(DikcizUiStyle.BACKGROUND)
            }
        }
        headerView = buildHeader()
        column.addView(headerView)
        noticeText()?.let { notice ->
            column.addView(
                TextView(context).apply {
                    text = notice
                    textSize = QUICK_TEXT_SP
                    setTextColor(DikcizUiStyle.MUTED)
                    setPadding(0, 0, 0, dp(HEADER_BOTTOM_DP))
                    importantForAccessibility =
                        IMPORTANT_FOR_ACCESSIBILITY_NO
                },
            )
        }
        model.shortcuts.forEachIndexed { index, shortcut ->
            column.addView(shortcutRow(index, shortcut))
        }
        model.contextualChip?.let { chip ->
            column.addView(chipButton(chip))
        }
        column.addView(quickBar())
        addView(
            column,
            LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT,
            ),
        )
        register(AppMenuSemanticIds.POPUP, this)
    }

    fun unregisterAll() {
        AppMenuSemanticIds.ALL.forEach { register(it, null) }
    }

    private fun buildHeader(): View {
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            contentDescription = listOfNotNull(
                context.getString(
                    R.string.frecency_app_menu_title, model.label,
                ),
                noticeText(),
            ).joinToString(". ")
            isFocusable = true
            setPadding(0, 0, 0, dp(HEADER_BOTTOM_DP))
        }
        header.addView(
            ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                icon?.let { setImageDrawable(it) }
            },
            LinearLayout.LayoutParams(dp(HEADER_ICON_DP), dp(HEADER_ICON_DP)),
        )
        header.addView(
            TextView(context).apply {
                text = model.label
                textSize = HEADER_TEXT_SP
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(DikcizUiStyle.FOREGROUND)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(HEADER_GAP_DP), 0, 0, 0)
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            },
            LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f,
            ),
        )
        ViewCompat.setAccessibilityHeading(header, true)
        return header
    }

    private fun shortcutRow(index: Int, shortcut: AppShortcutItem): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val launch = Button(context).apply {
            text = shortcut.label
            contentDescription = shortcut.label
            isAllCaps = false
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            minHeight = dp(TARGET_DP)
            minimumHeight = dp(TARGET_DP)
            setTextColor(DikcizUiStyle.FOREGROUND)
            background = context.getDrawable(R.drawable.dikciz_drawer_row)
            setOnClickListener { onShortcut(shortcut) }
        }
        register(AppMenuSemanticIds.shortcut(index), launch)
        // P2.3-T4c: hold+move drops a shortcut tile on Home;
        // tap still launches (host replicates it in onTap).
        onShortcutDragInstall(shortcut, launch)
        row.addView(
            launch,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        val pin = Button(context).apply {
            text = PIN_GLYPH
            contentDescription = context.getString(
                R.string.frecency_app_menu_pin_shortcut, shortcut.label,
            )
            isAllCaps = false
            isEnabled = model.shortcutPinEnabled
            alpha = if (model.shortcutPinEnabled) 1f else DISABLED_ALPHA
            minWidth = dp(TARGET_DP)
            minimumWidth = dp(TARGET_DP)
            minHeight = dp(TARGET_DP)
            minimumHeight = dp(TARGET_DP)
            setTextColor(DikcizUiStyle.FOREGROUND)
            background = context.getDrawable(R.drawable.dikciz_drawer_row)
            setOnClickListener { onShortcutPin(shortcut) }
        }
        register(AppMenuSemanticIds.shortcutPin(index), pin)
        row.addView(
            pin,
            LinearLayout.LayoutParams(dp(TARGET_DP), dp(TARGET_DP)),
        )
        return row
    }

    private fun chipButton(chip: AppQuickActionItem): View {
        val button = Button(context).apply {
            text = quickLabel(chip)
            contentDescription = quickLabel(chip)
            isAllCaps = false
            isEnabled = chip.enabled
            alpha = if (chip.enabled) 1f else DISABLED_ALPHA
            minHeight = dp(TARGET_DP)
            minimumHeight = dp(TARGET_DP)
            setTextColor(DikcizUiStyle.FOREGROUND)
            background = context.getDrawable(R.drawable.dikciz_drawer_row)
            setOnClickListener { onQuickAction(chip) }
        }
        register(chip.semanticId, button)
        return button
    }

    private fun quickBar(): View {
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(HEADER_BOTTOM_DP), 0, 0)
        }
        model.quickActions.forEach { item ->
            val label = quickLabel(item)
            val button = Button(context).apply {
                text = label
                contentDescription = label
                isAllCaps = false
                textSize = QUICK_TEXT_SP
                maxLines = 2
                isEnabled = item.enabled
                alpha = if (item.enabled) 1f else DISABLED_ALPHA
                minWidth = dp(TARGET_DP)
                minimumWidth = dp(TARGET_DP)
                minHeight = dp(TARGET_DP)
                minimumHeight = dp(TARGET_DP)
                setPadding(dp(QUICK_PAD_DP), 0, dp(QUICK_PAD_DP), 0)
                setTextColor(
                    if (item.action == AppQuickAction.UNINSTALL) {
                        DikcizUiStyle.DESTRUCTIVE
                    } else {
                        DikcizUiStyle.FOREGROUND
                    },
                )
                background = context.getDrawable(R.drawable.dikciz_drawer_row)
                setOnClickListener { onQuickAction(item) }
            }
            register(item.semanticId, button)
            bar.addView(
                button,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
        }
        return bar
    }

    private fun quickLabel(item: AppQuickActionItem): String =
        context.getString(
            when (item.action) {
                AppQuickAction.APP_INFO -> R.string.frecency_app_menu_app_info
                AppQuickAction.HOME_TOGGLE -> if (item.isRemove) {
                    R.string.frecency_app_menu_remove
                } else {
                    R.string.frecency_app_menu_add_to_home
                }
                AppQuickAction.UNINSTALL -> R.string.frecency_app_menu_uninstall
                AppQuickAction.CATEGORY_MOVE ->
                    R.string.frecency_app_menu_move_category
                AppQuickAction.MOVE_TO_PAGE ->
                    R.string.frecency_app_menu_move_to_page
                AppQuickAction.MORE -> R.string.frecency_app_menu_more
            },
        )

    /** Locked/safe/work notice (A-14: never silent). */
    private fun noticeText(): String? {
        val parts = mutableListOf<String>()
        if (model.isWorkProfile) {
            parts += context.getString(
                R.string.frecency_app_menu_work_profile,
            )
        }
        if (model.isSafeMode) {
            parts += context.getString(
                R.string.frecency_app_menu_safe_mode,
            )
        } else if (model.isPageLocked) {
            parts += context.getString(
                R.string.frecency_app_menu_page_locked,
            )
        }
        return parts.takeIf { it.isNotEmpty() }
            ?.joinToString(" · ")
    }

    private fun dp(value: Int): Int =
        LauncherDesignTokens.dpToPx(
            value, resources.displayMetrics.density,
        ).coerceAtLeast(1)

    companion object {
        val TARGET_DP: Int = LauncherDesignTokens.MINIMUM_TOUCH_DP
        const val HEADER_ICON_DP = 32
        const val HEADER_TEXT_SP = 14f
        const val POPUP_WIDTH_DP = 320
        const val INSET_DP = 16
        const val GAP_DP = 8
        private const val PADDING_DP = 12
        private const val CORNER_DP = 16
        private const val HEADER_BOTTOM_DP = 8
        private const val HEADER_GAP_DP = 10
        private const val QUICK_TEXT_SP = 12f
        private const val QUICK_PAD_DP = 4
        private const val DISABLED_ALPHA = 0.45f
        private const val PIN_GLYPH = "+"
    }
}
