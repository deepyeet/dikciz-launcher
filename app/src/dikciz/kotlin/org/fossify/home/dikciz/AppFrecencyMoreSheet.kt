package org.fossify.home.dikciz

import android.app.AlertDialog
import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.fossify.home.R
import org.fossify.home.dikciz.ui.uiRowFeedbackDrawable

/**
 * P2.2-T2 Layer 2 "Frecency & More" sheet: why-here (async-filled),
 * frecency corrections, contextual edit, destructive Force stop last
 * and visually separated. Rendered as a bottom-anchored dialog so
 * Back/outside-tap and TalkBack behaviour match the rest of the app.
 */
internal class AppFrecencyMoreSheet(
    private val context: Context,
    private val model: AppFrecencyMoreModel,
    private val surface: AppSurface,
    private val register: (String, View?) -> Unit,
    private val onAction: (AppMoreActionItem) -> Unit,
    private val onDismissed: () -> Unit,
) {
    private var dialog: AlertDialog? = null
    private var whyView: TextView? = null

    fun show() {
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(PAD_DP), dp(PAD_DP), dp(PAD_DP), dp(PAD_DP))
        }
        whyView = TextView(context).apply {
            text = model.whyText?.let {
                context.getString(R.string.dikciz_why_here, it)
            } ?: context.getString(R.string.dikciz_why_loading)
            setTextColor(DikcizUiStyle.MUTED)
            textSize = WHY_TEXT_SP
            setPadding(0, 0, 0, dp(PAD_DP))
        }
        column.addView(whyView)
        model.actions.forEach { item ->
            if (item.destructive) {
                column.addView(
                    View(context).apply {
                        setBackgroundColor(DikcizUiStyle.MUTED)
                    },
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(1),
                    ).apply {
                        topMargin = dp(PAD_DP)
                        bottomMargin = dp(PAD_DP)
                    },
                )
            }
            val label = moreLabel(item)
            val button = Button(context).apply {
                text = label
                contentDescription = label
                isAllCaps = false
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                isEnabled = item.enabled
                alpha = if (item.enabled) 1f else DISABLED_ALPHA
                minHeight = dp(AppAnchoredPopupView.TARGET_DP)
                minimumHeight = dp(AppAnchoredPopupView.TARGET_DP)
                setTextColor(
                    if (item.destructive) {
                        DikcizUiStyle.DESTRUCTIVE
                    } else {
                        DikcizUiStyle.FOREGROUND
                    },
                )
                background = uiRowFeedbackDrawable()
                setOnClickListener {
                    // performClick/a11y-click bypass isEnabled;
                    // disabled rows must stay inert (locked/safe).
                    if (!item.enabled) return@setOnClickListener
                    dismiss()
                    onAction(item)
                }
            }
            register(item.semanticId, button)
            column.addView(
                button,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        val sheet = DikcizDialogs.builder(context)
            .setTitle(
                context.getString(
                    R.string.frecency_app_menu_more_title, model.label,
                ),
            )
            .setView(ScrollView(context).apply { addView(column) })
            .setNegativeButton(R.string.dikciz_dialog_close, null)
            .create()
        sheet.setOnDismissListener {
            register(AppMenuSemanticIds.MORE_SHEET, null)
            model.actions.forEach { register(it.semanticId, null) }
            onDismissed()
        }
        dialog = sheet
        sheet.show()
        sheet.window?.setGravity(Gravity.BOTTOM)
        sheet.window?.decorView?.let { decor ->
            register(AppMenuSemanticIds.MORE_SHEET, decor)
        }
    }

    /** Async why-here fill; blank hides the line instead of guessing. */
    fun updateWhy(whyText: String?) {
        val view = whyView ?: return
        val cleaned = whyText?.trim()?.ifBlank { null }
        if (cleaned == null) {
            view.visibility = View.GONE
        } else {
            view.visibility = View.VISIBLE
            view.text = context.getString(R.string.dikciz_why_here, cleaned)
        }
    }

    fun dismiss() {
        dialog?.dismiss()
        dialog = null
    }

    private fun moreLabel(item: AppMoreActionItem): String =
        context.getString(
            when (item.action) {
                AppMoreAction.PIN -> if (item.isActive) {
                    R.string.dikciz_unpin_app
                } else {
                    R.string.dikciz_pin_app
                }
                AppMoreAction.DEMOTE -> if (item.isActive) {
                    R.string.dikciz_undemote_app
                } else {
                    R.string.dikciz_demote_app
                }
                AppMoreAction.DONT_LEARN -> if (item.isActive) {
                    R.string.dikciz_learn_app
                } else {
                    R.string.dikciz_dont_learn_app
                }
                AppMoreAction.PROJECT_TRAY -> if (item.isActive) {
                    R.string.dikciz_project_tray_remove
                } else {
                    R.string.dikciz_project_tray_add
                }
                AppMoreAction.HIDE -> if (item.isActive) {
                    R.string.dikciz_unhide_app
                } else {
                    R.string.dikciz_hide_app
                }
                AppMoreAction.ARCHIVE -> if (item.isActive) {
                    R.string.dikciz_unarchive_app
                } else {
                    R.string.dikciz_archive_app
                }
                AppMoreAction.EDIT ->
                    if (surface == AppSurface.HOME_TILE ||
                        surface == AppSurface.GROUP_MEMBER
                    ) {
                        R.string.frecency_app_menu_edit_tile
                    } else {
                        R.string.dikciz_edit_widget
                    }
                AppMoreAction.FORCE_STOP -> R.string.dikciz_app_action_force_stop
            },
        )

    private fun dp(value: Int): Int =
        LauncherDesignTokens.dpToPx(
            value, context.resources.displayMetrics.density,
        ).coerceAtLeast(1)

    private companion object {
        const val PAD_DP = 12
        const val WHY_TEXT_SP = 13f
        const val DISABLED_ALPHA = 0.45f
    }
}
