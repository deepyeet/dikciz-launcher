package org.fossify.home.dikciz

// Widget edit-actions sheet extracted from DikcizHomeActivity (P2.3-T2).
// Mechanical move: bodies verbatim, receiver is the Activity; no behavior change.
// P2.3-T3 replaces this sheet with the resize-frame toolbar.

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
    return LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val appearanceAction = Button(this@DikcizHomeActivity).apply {
            isAllCaps = false
            text = getString(R.string.dikciz_widget_appearance)
            contentDescription = text
            setOnClickListener {
                dismissWidgetEditActions()
                showWidgetAppearanceDialog(widget)
            }
            registerAutomationView(appearanceActionSemanticID(widget.id), this)
        }
        addView(createWidgetActionRow(listOf(appearanceAction)))
        val resizeAction = Button(this@DikcizHomeActivity).apply {
            isAllCaps = false
            text = getString(R.string.dikciz_widget_resize)
            contentDescription = getString(R.string.dikciz_widget_resize)
            setOnClickListener { beginWidgetResize(widget, widgetView) }
            registerAutomationView(resizeSemanticID(widget.id), this)
        }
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
        addView(createWidgetActionRow(listOfNotNull(editAction, resizeAction)))
        if (widget is HtmlHomeWidget) {
            val fitContentAction = Button(this@DikcizHomeActivity).apply {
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
        val moveAction = Button(this@DikcizHomeActivity).apply {
            isAllCaps = false
            text = getString(R.string.dikciz_widget_move)
            contentDescription = getString(R.string.dikciz_widget_move_description, widget.title)
            setOnClickListener { armWidgetMove(widget, widgetView) }
            registerAutomationView(moveSemanticID(widget.id), this)
        }
        addView(createWidgetActionRow(listOf(moveAction)))
        val secondaryActions = listOf(
            Button(this@DikcizHomeActivity).apply {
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
            Button(this@DikcizHomeActivity).apply {
                isAllCaps = false
                text = getString(R.string.dikciz_widget_delete)
                contentDescription = getString(R.string.dikciz_widget_delete)
                setOnClickListener {
                    dismissWidgetEditActions()
                    deleteTopLevelWidget(widget.id)
                }
                registerAutomationView(deleteSemanticID(widget.id), this)
            },
        )
        addView(createWidgetActionRow(secondaryActions))
    }
}

internal fun DikcizHomeActivity.createWidgetActionRow(actionViews: List<View>): LinearLayout {
    return LinearLayout(this).apply {
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
        gravity = Gravity.CENTER_HORIZONTAL
        orientation = LinearLayout.HORIZONTAL
        actionViews.forEach { actionView ->
            if (actionView is Button) {
                DikcizUiStyle.button(actionView)
                actionView.gravity = Gravity.CENTER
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
    dismissWidgetEditActions()
}

internal fun DikcizHomeActivity.dismissWidgetEditActions() {
    val activeEdit = dragState.activeWidgetEdit ?: return
    dragState.activeWidgetEdit = null
    clearWidgetEditAutomationViews(activeEdit.widgetID)
    activeEdit.actionsPopup.dismiss()
    publishAutomationUIRendered()
}

internal fun DikcizHomeActivity.clearDismissedWidgetEdit(actionsPopup: PopupWindow, widgetID: String) {
    if (dragState.activeWidgetEdit?.actionsPopup !== actionsPopup) {
        return
    }
    dragState.activeWidgetEdit = null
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
