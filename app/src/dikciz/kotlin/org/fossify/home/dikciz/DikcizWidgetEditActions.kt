package org.fossify.home.dikciz

// Widget edit-actions bar (PL-6 S3): kit card anchored cleanly inside
// ResizeFrameOverlayView clear of the widget frame and outside fill
// buttons, replacing the legacy PopupWindow and raw Buttons while
// preserving all widget edit semantic IDs.

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiButton
import org.fossify.home.dikciz.ui.UiButtonKind
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.uiDp
import org.fossify.home.dikciz.ui.uiSurfaceDrawable

internal fun DikcizHomeActivity.createWidgetEditBar(
    widget: HomeWidget,
    widgetView: View,
): View {
    val palette = UiTheme.current
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    val gap = uiDp(UiSize.spacingDp[0])
    fun addAction(button: View) {
        val params = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply {
            if (row.childCount > 0) marginStart = gap
        }
        row.addView(button, params)
    }

    val appearanceAction = UiButton.create(
        this,
        getString(R.string.dikciz_widget_style),
        UiButtonKind.Text,
    ) {
        dismissWidgetEditActions()
        showWidgetAppearanceDialog(widget)
    }
    registerAutomationView(appearanceActionSemanticID(widget.id), appearanceAction)
    addAction(appearanceAction)

    val editAction: View = when (widget) {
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
        is QuarantinedHomeWidget -> createWidgetEditButton(widget) {
            showQuarantineItemDetails(widget)
        }
    }
    addAction(editAction)

    if (widget is HtmlHomeWidget) {
        val fitContentAction = UiButton.create(
            this,
            getString(R.string.dikciz_html_widget_fit_content),
            UiButtonKind.Text,
        ) {
            requestHtmlWidgetContentFit(widget, widgetView)
        }.apply {
            contentDescription = getString(
                R.string.dikciz_html_widget_fit_content_description,
                widget.title,
            )
        }
        registerAutomationView(htmlWidgetFitContentSemanticID(widget.id), fitContentAction)
        addAction(fitContentAction)
    }

    val lockAction = UiButton.create(
        this,
        getString(
            if (widget.locked) {
                R.string.dikciz_widget_unlock
            } else {
                R.string.dikciz_widget_lock
            },
        ),
        UiButtonKind.Text,
    ) {
        dismissWidgetEditActions()
        setWidgetLocked(widget.id, !widget.locked)
    }
    registerAutomationView(lockSemanticID(widget.id), lockAction)
    addAction(lockAction)

    val removeAction = UiButton.create(
        this,
        getString(R.string.dikciz_drag_target_remove),
        UiButtonKind.Delete,
    ) {
        dismissWidgetEditActions()
        deleteTopLevelWidget(widget.id)
    }
    registerAutomationView(deleteSemanticID(widget.id), removeAction)
    addAction(removeAction)

    val appTarget = when (widget) {
        is ProviderHomeWidget -> AppTargetKey.parse(widget.provider)
        is AppHomeWidget -> AppTargetKey.parse(widget.component)
        else -> null
    }
    if (appTarget != null) {
        val appInfoAction = UiButton.create(
            this,
            getString(R.string.frecency_app_menu_app_info),
            UiButtonKind.Text,
        ) {
            dismissWidgetEditActions()
            openWidgetAppInfo(appTarget)
        }
        registerAutomationView(appInfoSemanticID(widget.id), appInfoAction)
        addAction(appInfoAction)
    }

    val scroller = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        addView(row)
    }
    return FrameLayout(this).apply {
        isClickable = true
        elevation = uiDp(UiSize.ELEVATION_MENU_DP).toFloat()
        background = uiSurfaceDrawable(
            fill = palette.surfaceRaised,
            cornerDp = UiSize.CORNER_MENU_DP,
            stroke = palette.divider,
            strokeDp = 1,
        )
        val padH = uiDp(UiSize.spacingDp[1])
        val padV = uiDp(UiSize.spacingDp[0])
        setPadding(padH, padV, padH, padV)
        addView(
            scroller,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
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
                R.string.dikciz_app_action_outcome_target_unavailable,
                target.packageName,
            ),
            long = true,
        )
    }
}

internal fun DikcizHomeActivity.createWidgetEditButton(
    widget: HomeWidget,
    onEdit: () -> Unit,
): View = UiButton.create(
    this,
    getString(R.string.dikciz_widget_edit),
    UiButtonKind.Text,
) {
    dismissWidgetEditActions()
    onEdit()
}.also {
    registerAutomationView(editSemanticID(widget.id), it)
}

internal fun DikcizHomeActivity.dismissWidgetEditWhenTouchedOutside(event: MotionEvent) {
    val activeEdit = dragState.activeWidgetEdit ?: return
    if (isTouchInsideView(event, activeEdit.widgetView)) {
        return
    }
    if (rawPointInsideView(activeEdit.actionsView, event.rawX, event.rawY)) {
        return
    }
    if (dragState.resizeFrameView?.isTouchOnFillButton(event.rawX, event.rawY) == true) {
        return
    }
    if (dragState.resizeFrameView?.isTouchOnActionBar(event.rawX, event.rawY) == true) {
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
    dragState.resizeFrameView?.detachActionBar()
    hideResizeFrameOverlay()
    // Closing the frame persists the resize as one save.
    dragState.activeWidgetResize?.let { activeResize ->
        if (activeResize.widgetID == activeEdit.widgetID) {
            finishWidgetResize(activeResize)
        }
    }
    clearWidgetEditAutomationViews(activeEdit.widgetID)
    publishAutomationUIRendered()
}

/**
 * P-8: removing a widget is one tap, so it offers Undo. The
 * widget goes back to its own cell. This is a plain
 * configuration restore, not an insertion: an inactive HTML
 * widget must not become active by being removed and undone.
 * When it cannot go back, the message says why (P-7).
 */
internal fun DikcizHomeActivity.offerWidgetRemovalUndo(
    pageID: String,
    index: Int,
    widget: HomeWidget,
    name: String = widget.title.ifBlank { getString(R.string.dikciz_widget_fallback_name) },
    message: String = getString(R.string.frecency_app_menu_removed, name),
    alsoRemove: Set<String> = emptySet(),
) {
    DikcizMessages.showUndo(this, message) {
        var refusal: Int? = R.string.dikciz_widget_undo_page_gone
        val saved = updateConfiguration { current ->
            current.replacePage(pageID) { fullPage ->
                // PL-10.7 F3: widgets that took the item's place go first.
                val page = fullPage.copy(widgets = fullPage.widgets.filterNot { it.id in alsoRemove })
                val placement = DikcizGridLayoutEngine.place(
                    grid = current.nativeGrid,
                    occupied = page.occupiedCells(),
                    requested = widget.cell,
                )
                refusal = when {
                    // Already back: nothing to do or to say.
                    page.widgets.any { it.id == widget.id } -> null
                    placement !is DikcizGridPlacement.Rejected -> null
                    placement.failure == DikcizGridFailure.GridBounds ->
                        R.string.dikciz_widget_undo_off_grid
                    else -> R.string.dikciz_widget_undo_cell_taken
                }
                if (refusal != null || page.widgets.any { it.id == widget.id }) {
                    fullPage
                } else {
                    val widgets = page.widgets.toMutableList()
                    widgets.add(index.coerceIn(0, widgets.size), widget)
                    page.copy(widgets = widgets)
                }
            }
        }
        // A refused save has already said why.
        if (saved) refusal?.let { DikcizMessages.show(this, getString(it, name), long = true) }
    }
}

/**
 * Removing an Android widget releases its binding, which
 * cannot be restored, so it asks instead of offering Undo.
 */
internal fun DikcizHomeActivity.confirmProviderWidgetRemoval(
    widget: ProviderHomeWidget,
    remove: () -> Unit,
) {
    // A drag may have left the tile mid-move under the question.
    renderConfiguration()
    showActiveDialog(
        DikcizDialogs.confirm(
            context = this,
            title = getString(R.string.dikciz_widget_remove_title, widget.title),
            message = getString(R.string.dikciz_widget_remove_provider_message),
            confirmLabel = getString(R.string.dikciz_dialog_remove),
            role = DikcizButtonRole.Destructive,
        ) { remove() },
        positiveRole = DikcizButtonRole.Destructive,
    )
}
