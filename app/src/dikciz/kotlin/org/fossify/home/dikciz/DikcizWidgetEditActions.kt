package org.fossify.home.dikciz

// Widget edit-actions sheet extracted from DikcizHomeActivity (P2.3-T2).
// Mechanical move: bodies verbatim, receiver is the Activity; no behavior change.
// P2.3-T3 replaces this sheet with the resize-frame toolbar.

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.PopupWindow
import org.fossify.home.R
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.NO_PADDING
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.WIDGET_EDIT_ACTION_WEIGHT

internal fun DikcizHomeActivity.createWidgetEditButtons(widget: HomeWidget, widgetView: View): LinearLayout {
    // Resize-frame toolbar (P2.3-T3b): Style, Edit, Lock,
    // Remove, plus App info for widgets that belong to
    // an app (plan 1.8 widget row, PL-2 review). Resize
    // and Move buttons are gone; handles are on the
    // frame and hold+move drags. Semantic IDs for the
    // four commands are unchanged.
    return LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        val appearanceAction = Button(this@createWidgetEditButtons).apply {
            isAllCaps = false
            text = getString(R.string.dikciz_widget_style)
            contentDescription = text
            setOnClickListener {
                dismissWidgetEditActions()
                showWidgetAppearanceDialog(widget)
            }
            registerAutomationView(appearanceActionSemanticID(widget.id), this)
        }
        addView(createWidgetActionRow(listOf(appearanceAction)))
        val editAction = when (widget) {
            is HtmlHomeWidget -> createWidgetEditButton(widget) {
                homeConfiguration?.selectedPage()?.let { page ->
                    showEditHtmlWidgetDialog(page.id, widget)
                }
            }
            is AppHomeWidget -> createWidgetEditButton(widget) { showEditAppWidgetDialog(widget) }
            is AppGroupHomeWidget -> createWidgetEditButton(widget) { showEditAppGroupDialog(widget) }
            is ProviderHomeWidget -> createWidgetEditButton(widget) { showEditProviderWidgetDialog(widget) }
            is SuggestionsHomeWidget -> createWidgetEditButton(widget) {
                showEditSuggestionsWidgetDialog(widget)
            }
            is CategoriesHomeWidget -> createWidgetEditButton(widget) {
                showEditCategoriesWidgetDialog(widget)
            }
            // Unreachable: long-press is suppressed on the
            // placeholder; Details is the only edit surface.
            is QuarantinedHomeWidget -> createWidgetEditButton(widget) {
                showQuarantineItemDetails(widget)
            }
        }
        addView(createWidgetActionRow(listOfNotNull(editAction)))
        if (widget is HtmlHomeWidget) {
            val fitContentAction = Button(this@createWidgetEditButtons).apply {
                isAllCaps = false
                text = getString(R.string.dikciz_html_widget_fit_content)
                contentDescription = getString(
                    R.string.dikciz_html_widget_fit_content_description,
                    widget.title,
                )
                setOnClickListener { requestHtmlWidgetContentFit(widget, widgetView) }
                registerAutomationView(htmlWidgetFitContentSemanticID(widget.id), this)
            }
            addView(createWidgetActionRow(listOf(fitContentAction)))
        }
        val secondaryActions = listOf(
            Button(this@createWidgetEditButtons).apply {
                isAllCaps = false
                text = getString(
                    if (widget.locked) {
                        R.string.dikciz_widget_unlock
                    } else {
                        R.string.dikciz_widget_lock
                    },
                )
                setOnClickListener {
                    dismissWidgetEditActions()
                    setWidgetLocked(widget.id, !widget.locked)
                }
                registerAutomationView(lockSemanticID(widget.id), this)
            },
            Button(this@createWidgetEditButtons).apply {
                isAllCaps = false
                text = getString(R.string.dikciz_drag_target_remove)
                contentDescription = getString(R.string.dikciz_drag_target_remove)
                setOnClickListener {
                    dismissWidgetEditActions()
                    deleteTopLevelWidget(widget.id)
                }
                registerAutomationView(deleteSemanticID(widget.id), this)
            },
        )
        addView(createWidgetActionRow(secondaryActions))
        val appTarget = when (widget) {
            is ProviderHomeWidget ->
                AppTargetKey.parse(widget.provider)
            is AppHomeWidget ->
                AppTargetKey.parse(widget.component)
            else -> null
        }
        if (appTarget != null) {
            val appInfoAction =
                Button(this@createWidgetEditButtons).apply {
                    isAllCaps = false
                    text = getString(
                        R.string.frecency_app_menu_app_info,
                    )
                    contentDescription = text
                    setOnClickListener {
                        dismissWidgetEditActions()
                        openWidgetAppInfo(appTarget)
                    }
                    registerAutomationView(
                        appInfoSemanticID(widget.id), this,
                    )
                }
            addView(createWidgetActionRow(listOf(appInfoAction)))
        }
    }
}

/** App info for the widget's own copy (work-aware). */
internal fun DikcizHomeActivity.openWidgetAppInfo(
    target: AppTargetKey,
) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
    )
        .setData(
            Uri.fromParts("package", target.packageName, null),
        )
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    AppShortcutFetcher.userHandleFor(this, target)?.let {
        intent.putExtra(Intent.EXTRA_USER, it)
    }
    if (runCatching { startActivity(intent) }.isSuccess) {
        DikcizGraphSessionHooks.notifyUnknownStart()
    } else {
        DikcizMessages.show(
            this,
            getString(
                R.string
                    .dikciz_app_action_outcome_target_unavailable,
                target.packageName,
            ),
            long = true,
        )
    }
}

internal fun DikcizHomeActivity.createWidgetActionRow(actionViews: List<View>): LinearLayout {
    return LinearLayout(this).apply {
        layoutParams = LinearLayout.LayoutParams(
            NO_PADDING,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            actionViews.size.toFloat(),
        )
        gravity = Gravity.CENTER_HORIZONTAL
        orientation = LinearLayout.HORIZONTAL
        actionViews.forEach { actionView ->
            if (actionView is Button) {
                DikcizUiStyle.button(actionView)
                actionView.gravity = Gravity.CENTER
                actionView.isSingleLine = true
            }
            addView(
                actionView,
                LinearLayout.LayoutParams(
                    NO_PADDING,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    WIDGET_EDIT_ACTION_WEIGHT,
                ),
            )
        }
    }
}

internal fun DikcizHomeActivity.createWidgetEditButton(widget: HomeWidget, onEdit: () -> Unit): Button {
    return Button(this).apply {
        isAllCaps = false
        text = getString(R.string.dikciz_widget_edit)
        contentDescription = getString(R.string.dikciz_widget_edit)
        setOnClickListener {
            dismissWidgetEditActions()
            onEdit()
        }
        registerAutomationView(editSemanticID(widget.id), this)
    }
}

internal fun DikcizHomeActivity.dismissWidgetEditWhenTouchedOutside(event: MotionEvent) {
    val activeEdit = dragState.activeWidgetEdit ?: return
    if (isTouchInsideView(event, activeEdit.widgetView)) {
        return
    }
    if (dragState.resizeFrameView?.isTouchOnFillButton(event.rawX, event.rawY) == true) {
        return
    }
    val frame = dragState.resizeFrameView?.frameOutlineView
    if (frame != null && rawPointInsideView(frame, event.rawX, event.rawY)) {
        return
    }
    dismissWidgetEditActions()
}

internal fun DikcizHomeActivity.dismissWidgetEditActions() {
    val activeEdit = dragState.activeWidgetEdit ?: return
    dragState.activeWidgetEdit = null
    hideResizeFrameOverlay()
    // Closing the frame persists the resize as one save.
    dragState.activeWidgetResize?.let { activeResize ->
        if (activeResize.widgetID == activeEdit.widgetID) {
            finishWidgetResize(activeResize)
        }
    }
    clearWidgetEditAutomationViews(activeEdit.widgetID)
    activeEdit.actionsPopup.dismiss()
    publishAutomationUIRendered()
}

internal fun DikcizHomeActivity.clearDismissedWidgetEdit(actionsPopup: PopupWindow, widgetID: String) {
    if (dragState.activeWidgetEdit?.actionsPopup !== actionsPopup) {
        return
    }
    dragState.activeWidgetEdit = null
    hideResizeFrameOverlay()
    dragState.activeWidgetResize?.let { activeResize ->
        if (activeResize.widgetID == widgetID) {
            finishWidgetResize(activeResize)
        }
    }
    clearWidgetEditAutomationViews(widgetID)
    publishAutomationUIRendered()
}

/**
 * Forgets every control the widget action sheet registered.
 *
 * A control left behind keeps answering a snapshot after its sheet is gone,
 * so a remote client sees a button that is no longer on screen. The two
 * dismissal paths share this list because keeping two copies is what let
 * `move` and `addBlock` be forgotten from one of them.
 */
