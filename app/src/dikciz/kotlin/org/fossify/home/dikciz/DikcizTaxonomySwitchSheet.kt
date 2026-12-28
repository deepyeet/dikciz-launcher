package org.fossify.home.dikciz

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiButton
import org.fossify.home.dikciz.ui.UiButtonKind
import org.fossify.home.dikciz.ui.UiIcon
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiState
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.overlay.UiDialogActionRow
import org.fossify.home.dikciz.ui.overlay.UiOverlayHost
import org.fossify.home.dikciz.ui.overlay.UiSheet
import org.fossify.home.dikciz.ui.uiDp

/**
 * DW-8: Settings → Apps → Category grouping. Picking another
 * grouping only computes what would change
 * ([DikcizCategoryAutoOrganizer.planSwitch]); nothing is
 * saved until Apply, which is one journaled edit.
 */
internal const val SEMANTIC_TAXONOMY_OPTION_PREFIX = "settings:taxonomy:"
// Outside `settings:`: Settings redraws under this sheet and drops its own IDs when it does.
internal const val SEMANTIC_TAXONOMY_PREVIEW_PREFIX = "taxonomy-preview:"
internal const val SEMANTIC_TAXONOMY_APPLY = "${SEMANTIC_TAXONOMY_PREVIEW_PREFIX}apply"
internal const val SEMANTIC_TAXONOMY_CANCEL = "${SEMANTIC_TAXONOMY_PREVIEW_PREFIX}cancel"

internal fun DikcizHomeActivity.showTaxonomyPicker(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    val current = homeConfiguration?.drawerOrganization?.taxonomyAxis
    showKitChoiceSheet<DikcizTaxonomyAxis?>(
        title = getString(R.string.dikciz_settings_taxonomy),
        options = DikcizTaxonomyAxis.entries.map { it to DikcizTaxonomyChoices.option(this, it) },
        current = current,
        subtitleNote = getString(R.string.dikciz_taxonomy_picker_note),
        semanticIdFor = { SEMANTIC_TAXONOMY_OPTION_PREFIX + it?.persistedValue },
        clearSemanticPrefix = SEMANTIC_TAXONOMY_OPTION_PREFIX,
        settingsBack = settingsBack,
    ) { picked ->
        // Posted: the chooser closes first, the preview opens over Settings.
        if (picked != null && picked != current) mainHandler.post { showTaxonomySwitchPreview(picked) }
    }
}

/** The counts of [preview] with Cancel and Apply. Pure view, no saving. */
internal fun buildTaxonomyPreview(
    context: Context,
    axis: DikcizTaxonomyAxis,
    preview: DikcizTaxonomySwitchPreview,
    applyEnabled: Boolean,
    onCancel: () -> Unit,
    onApply: () -> Unit,
): Pair<View, Pair<UiButton, UiButton>> {
    val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    fun line(text: CharSequence, muted: Boolean = false, top: Int = 0) {
        column.addView(
            TextView(context).apply {
                this.text = text
                applyUiType(
                    if (muted) UiTypeRole.Body else UiTypeRole.Row,
                    color = if (muted) UiTheme.current.onSurfaceMuted else UiTheme.current.onSurface,
                )
                maxLines = Int.MAX_VALUE
                ellipsize = null
                val side = uiDp(UiSize.SCREEN_MARGIN_DP)
                setPadding(side, uiDp(top), side, uiDp(UiSize.spacingDp[1]))
            },
        )
    }
    line(
        context.getString(R.string.dikciz_taxonomy_preview_target, DikcizTaxonomyChoices.title(context, axis)),
        muted = true,
    )
    line(context.getString(R.string.dikciz_taxonomy_preview_assigned, preview.assignedCount))
    line(context.getString(R.string.dikciz_taxonomy_preview_moved, preview.movedCount))
    line(context.getString(R.string.dikciz_taxonomy_preview_pinned, preview.pinnedKeptCount))
    line(context.getString(R.string.dikciz_taxonomy_preview_ungrouped, preview.ungroupedCount))
    line(context.getString(R.string.dikciz_taxonomy_preview_overflow, preview.cappedOverflowCount))
    line(
        context.getString(R.string.dikciz_taxonomy_preview_note),
        muted = true,
        top = UiSize.spacingDp[1],
    )
    val cancel = UiButton.create(
        context,
        context.getString(R.string.dikciz_dialog_cancel),
        UiButtonKind.Text,
        onClick = onCancel,
    )
    val apply = UiButton(context).configure(
        label = context.getString(R.string.dikciz_taxonomy_preview_apply),
        kind = UiButtonKind.Filled,
        enabled = applyEnabled,
        onClick = onApply,
    )
    column.addView(
        UiDialogActionRow(context).apply {
            val side = uiDp(UiSize.SCREEN_MARGIN_DP)
            setPadding(side, uiDp(UiSize.spacingDp[2]), side, 0)
            addAction(cancel, dismisses = true)
            addAction(apply, dismisses = false)
        },
    )
    return column to (cancel to apply)
}

internal fun DikcizHomeActivity.showTaxonomySwitchPreview(axis: DikcizTaxonomyAxis) {
    val host = overlayHostOrNull() ?: return
    val configuration = homeConfiguration ?: return
    val apps = launchableApps().filter { it.packageName != packageName }
    val frecency = frecencyScoresByPackage().first
    val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    container.addView(
        UiState(this).configure(
            icon = UiIcon.Category,
            sentence = getString(R.string.dikciz_taxonomy_preview_loading),
            loading = true,
        ),
    )
    var closed = false
    val entry = UiSheet.show(
        host = host,
        title = getString(R.string.dikciz_taxonomy_preview_title),
        content = container,
        onDismiss = {
            closed = true
            automationViews.keys.removeAll { it.startsWith(SEMANTIC_TAXONOMY_PREVIEW_PREFIX) }
            publishAutomationUIRendered()
        },
    )
    publishAutomationUIRendered()
    dockExecutor.execute {
        val classified = runCatching { organizeApps(configuration, apps, frecency) }
            .onFailure {
                dikcizLogger.warn(
                    "taxonomy_preview_failed",
                    mapOf("errorClass" to it::class.java.simpleName),
                )
            }.getOrNull()
        mainHandler.post {
            if (closed || isDestroyed || isFinishing) return@post
            if (classified == null) {
                container.removeAllViews()
                container.addView(
                    UiState(this).configure(
                        icon = UiIcon.Category,
                        sentence = getString(R.string.dikciz_taxonomy_preview_failed),
                    ),
                )
            } else {
                renderTaxonomyPreview(container, entry, axis, classified)
            }
        }
    }
}

private fun DikcizHomeActivity.renderTaxonomyPreview(
    container: LinearLayout,
    entry: UiOverlayHost.Entry,
    axis: DikcizTaxonomyAxis,
    apps: List<DikcizOrganizeApp>,
) {
    val current = homeConfiguration ?: return
    val shown = DikcizCategoryAutoOrganizer.planSwitch(current, axis, apps).preview
    val (view, buttons) = buildTaxonomyPreview(
        context = this,
        axis = axis,
        preview = shown,
        applyEnabled = !isSafeMode,
        onCancel = { overlayHostOrNull()?.dismiss(entry) },
        onApply = onApply@{
            val latest = homeConfiguration ?: return@onApply
            // The counts on screen are what gets saved: if the Home changed under the sheet, show the new ones.
            if (DikcizCategoryAutoOrganizer.planSwitch(latest, axis, apps).preview != shown) {
                renderTaxonomyPreview(container, entry, axis, apps)
                return@onApply
            }
            overlayHostOrNull()?.dismiss(entry)
            applyTaxonomySwitch(axis, apps)
        },
    )
    container.removeAllViews()
    container.addView(view)
    registerAutomationView(SEMANTIC_TAXONOMY_CANCEL, buttons.first)
    registerAutomationView(SEMANTIC_TAXONOMY_APPLY, buttons.second)
    publishAutomationUIRendered()
}

/** One journaled save of the planned switch, with an Undo that restores the three sections it touches. */
internal fun DikcizHomeActivity.applyTaxonomySwitch(
    axis: DikcizTaxonomyAxis,
    apps: List<DikcizOrganizeApp>,
) {
    val previous = homeConfiguration ?: return
    val saved = updateConfiguration {
        DikcizCategoryAutoOrganizer.planSwitch(it, axis, apps).configuration
    }
    if (!saved) return
    refreshDock(userInitiated = true)
    settingsHostHolder?.refreshIfOpen()
    DikcizMessages.showUndo(this, getString(R.string.dikciz_taxonomy_applied)) {
        updateConfiguration {
            it.copy(
                categories = previous.categories,
                categoryOrganization = previous.categoryOrganization,
                drawerOrganization = previous.drawerOrganization,
            )
        }
        refreshDock(userInitiated = true)
        settingsHostHolder?.refreshIfOpen()
    }
}
