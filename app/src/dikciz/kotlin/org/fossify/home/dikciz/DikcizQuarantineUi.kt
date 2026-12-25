package org.fossify.home.dikciz

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.fossify.home.R

/**
 * P1.5 quarantine phone UI: placeholder card content, dismissible
 * banner (keyed to quarantineDigest) and the details dialog listing
 * quarantined pages / unplaced widgets / namespaces with Remove /
 * Reset. Extracted from DikcizHomeActivity (line ceiling) as
 * internal extensions, like DikcizSettingsDialogs.
 */

// ---- P1.5 quarantine UI (placeholder, banner, details) ----

internal fun DikcizHomeActivity.showQuarantineDiscardConfirm(
    exception: DikcizUndoException,
    onConfirm: () -> Unit,
) {
    val count = homeConfiguration?.quarantineReport?.items?.size ?: 0
    val message = if (exception.code == "namespace_quarantined") {
        getString(
            R.string.frecency_quarantine_namespace_overwrite_confirm,
        )
    } else {
        getString(
            R.string.frecency_quarantine_discard_confirm,
            count,
        )
    }
    val dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.frecency_quarantine_banner_title)
        .setMessage(message)
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .setPositiveButton(R.string.frecency_quarantine_remove) { _, _ ->
            onConfirm()
        }
        .create()
    showActiveDialog(
        dialog,
        positiveRole = DikcizButtonRole.Destructive,
    )
}

internal fun DikcizHomeActivity.addQuarantinedWidgetContent(
    container: LinearLayout,
    widget: QuarantinedHomeWidget,
    isPageLocked: Boolean,
) {
    val title = quarantinedWidgetDisplayTitle(
        widget,
        getString(R.string.frecency_quarantined_widget_title),
    )
    container.addView(TextView(this).apply {
        text = title
        contentDescription = "$title. ${widget.plainHeadline}"
        setTextColor(org.fossify.home.dikciz.ui.UiTheme.current.onSurface)
    })
    container.addView(TextView(this).apply {
        text = widget.plainHeadline
        setTextColor(org.fossify.home.dikciz.ui.UiTheme.current.onSurfaceMuted)
    })
    val actions = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
    }
    val details = Button(this).apply {
        isAllCaps = false
        text = getString(R.string.frecency_quarantine_widget_details)
        contentDescription = text
        minHeight = densityPixels(48)
        setOnClickListener { showQuarantineItemDetails(widget) }
    }
    registerAutomationView(
        QuarantineSemanticIds.widgetDetails(widget.id),
        details,
    )
    val remove = Button(this).apply {
        isAllCaps = false
        text = getString(R.string.frecency_quarantine_remove)
        contentDescription = text
        minHeight = densityPixels(48)
        isEnabled = !isPageLocked && !isSafeMode &&
            !lastGoodFallbackActive
        setOnClickListener {
            confirmRemoveQuarantinedWidget(widget)
        }
    }
    registerAutomationView(
        QuarantineSemanticIds.widgetRemove(widget.id),
        remove,
    )
    actions.addView(details)
    actions.addView(remove)
    container.addView(actions)
}

internal fun DikcizHomeActivity.showQuarantineItemDetails(widget: QuarantinedHomeWidget) {
    val dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.frecency_quarantined_widget_title)
        .setMessage(
            widget.plainHeadline + "\n\n" + widget.technicalDetail,
        )
        .setPositiveButton(android.R.string.ok, null)
        .create()
    showActiveDialog(dialog)
}

internal fun DikcizHomeActivity.confirmRemoveQuarantinedWidget(
    widget: QuarantinedHomeWidget,
) {
    val page = homeConfiguration?.pages?.firstOrNull { candidate ->
        candidate.widgets.any { it.id == widget.id }
    } ?: return
    val dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.frecency_quarantined_widget_title)
        .setMessage(R.string.frecency_quarantine_remove_confirm)
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .setPositiveButton(R.string.frecency_quarantine_remove) { _, _ ->
            applyQuarantineRemoval {
                homeConfigStore.removeQuarantinedWidget(
                    page.id,
                    widget.id,
                    quarantineOwnerUndo("quarantineRemoveWidget"),
                )
            }
        }
        .create()
    showActiveDialog(
        dialog,
        positiveRole = DikcizButtonRole.Destructive,
    )
}

internal fun DikcizHomeActivity.quarantineOwnerUndo(commandType: String) =
    DikcizUndoContext.fromActor(
        DikcizActor.ownerUi("quarantine"),
        commandType,
        discardQuarantined = true,
    )

internal fun DikcizHomeActivity.applyQuarantineRemoval(
    removal: () -> HomeConfiguration,
) {
    val previous = homeConfiguration
    val updated = try {
        removal()
    } catch (exception: DikcizUndoException) {
        DikcizMessages.show(this, DikcizUserErrors.message(resources, exception, resources.getString(R.string.dikciz_remove_failed)), long = true)
        return
    } catch (exception: HomeConfigException) {
        DikcizMessages.show(this, DikcizUserErrors.message(resources, exception, resources.getString(R.string.dikciz_remove_failed)), long = true)
        return
    }
    if (previous != null) {
        cleanupRemovedProviderWidgets(previous, updated)
    }
    homeConfiguration = updated
    DikcizRuntimeState.publishSelection(
        updated.selectedPageID,
        updated.homePageID,
    )
    syncAutomationService(updated)
    renderConfiguration()
    refreshLoadedConfigurationFingerprints(updated)
}

internal fun DikcizHomeActivity.renderQuarantineBanner(
    configuration: HomeConfiguration,
) {
    val digest = configuration.quarantineDigest()
    val visible = !isSafeMode &&
        quarantineBannerVisible(digest, dismissedQuarantineDigest)
    if (!visible) {
        quarantineBannerView?.visibility = View.GONE
        return
    }
    val banner = quarantineBannerView ?: LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(
            standardPadding(),
            standardPadding(),
            standardPadding(),
            standardPadding(),
        )
        setBackgroundColor(org.fossify.home.dikciz.ui.UiTheme.current.surface)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
        // After safe-mode controls, before agent cards/pages.
        launcherContent.addView(this, 1)
        quarantineBannerView = this
    }
    banner.removeAllViews()
    banner.visibility = View.VISIBLE
    banner.contentDescription = getString(
        R.string.frecency_quarantine_banner_title,
    )
    banner.addView(TextView(this).apply {
        text = getString(
            R.string.frecency_quarantine_banner_message,
            configuration.quarantineReport.items.size,
        )
        setTextColor(org.fossify.home.dikciz.ui.UiTheme.current.onSurface)
        layoutParams = LinearLayout.LayoutParams(
            0,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            1f,
        )
    })
    val details = Button(this).apply {
        isAllCaps = false
        text = getString(R.string.frecency_quarantine_banner_details)
        contentDescription = text
        minHeight = densityPixels(48)
        setOnClickListener { showQuarantineDetails() }
    }
    val dismiss = Button(this).apply {
        isAllCaps = false
        text = getString(R.string.frecency_quarantine_banner_dismiss)
        contentDescription = text
        minHeight = densityPixels(48)
        setOnClickListener {
            dismissedQuarantineDigest = digest
            banner.visibility = View.GONE
        }
    }
    banner.addView(details)
    banner.addView(dismiss)
    registerAutomationView(QuarantineSemanticIds.BANNER, banner)
    registerAutomationView(
        QuarantineSemanticIds.BANNER_DETAILS,
        details,
    )
    registerAutomationView(
        QuarantineSemanticIds.BANNER_DISMISS,
        dismiss,
    )
}

internal fun DikcizHomeActivity.showQuarantineDetails() {
    val activity = this
    val configuration = homeConfiguration ?: return
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(
            standardPadding(),
            standardPadding(),
            standardPadding(),
            standardPadding(),
        )
    }
    fun row(
        label: String,
        headline: String,
        actionLabel: Int,
        semanticId: String,
        enabled: Boolean,
        confirmMessage: String,
        registerSemantic: Boolean = true,
        action: () -> Unit,
    ) {
        column.addView(TextView(this).apply {
            text = "$label\n$headline"
            setTextColor(org.fossify.home.dikciz.ui.UiTheme.current.onSurface)
        })
        val button = Button(this).apply {
            isAllCaps = false
            text = getString(actionLabel)
            contentDescription = "$text: $label"
            minHeight = densityPixels(48)
            isEnabled = enabled
            setOnClickListener {
                val dialog = DikcizDialogs.builder(
                    activity,
                )
                    .setTitle(
                        R.string.frecency_quarantine_details_title,
                    )
                    .setMessage(confirmMessage)
                    .setNegativeButton(
                        R.string.dikciz_dialog_cancel,
                        null,
                    )
                    .setPositiveButton(actionLabel) { _, _ ->
                        action()
                    }
                    .create()
                showActiveDialog(
                    dialog,
                    positiveRole = DikcizButtonRole.Destructive,
                )
            }
        }
        if (registerSemantic) {
            registerAutomationView(semanticId, button)
        }
        column.addView(button)
    }
    configuration.quarantinedPages.forEach { page ->
        row(
            label = page.pageId,
            headline = page.plainHeadline,
            actionLabel = R.string.frecency_quarantine_remove,
            semanticId = QuarantineSemanticIds.pageRemove(page.pageId),
            enabled = !isSafeMode && !lastGoodFallbackActive,
            confirmMessage = getString(
                R.string.frecency_quarantine_remove_page_confirm,
                // Twin removal drops only the duplicate entry.
                if (page.isDuplicateTwin) 0 else java.io.File(
                    homeConfigStore.configurationDirectory,
                    page.rawRelativeDir + "/widgets",
                ).listFiles().orEmpty()
                    .count { it.name.endsWith(".json") },
            ),
        ) {
            applyQuarantineRemoval {
                homeConfigStore.removeQuarantinedPage(
                    page.pageId,
                    quarantineOwnerUndo("quarantineRemovePage"),
                )
            }
        }
    }
    // Placed placeholders are listed too (review NB1), so the
    // banner count and Details always agree.
    configuration.pages.forEach { page ->
        page.widgets.filterIsInstance<QuarantinedHomeWidget>()
            .forEach { widget ->
                row(
                    label = "${page.id} / ${widget.id}",
                    headline = widget.plainHeadline,
                    actionLabel = R.string.frecency_quarantine_remove,
                    semanticId = QuarantineSemanticIds.widgetRemove(
                        widget.id,
                    ),
                    enabled = !isSafeMode && !page.locked &&
                        !lastGoodFallbackActive,
                    confirmMessage = getString(
                        R.string.frecency_quarantine_remove_confirm,
                    ),
                    // Card already owns this semantic ID (ND4).
                    registerSemantic = false,
                ) {
                    applyQuarantineRemoval {
                        homeConfigStore.removeQuarantinedWidget(
                            page.id,
                            widget.id,
                            quarantineOwnerUndo(
                                "quarantineRemoveWidget",
                            ),
                        )
                    }
                }
            }
        page.quarantinedUnplacedWidgets.forEach { widget ->
            row(
                label = widget.id,
                headline = widget.plainHeadline,
                actionLabel = R.string.frecency_quarantine_remove,
                semanticId = QuarantineSemanticIds.unplacedRemove(
                    widget.id,
                ),
                enabled = !isSafeMode && !page.locked &&
                    !lastGoodFallbackActive,
                confirmMessage = getString(
                    R.string.frecency_quarantine_remove_confirm,
                ),
            ) {
                applyQuarantineRemoval {
                    homeConfigStore.removeQuarantinedUnplacedWidget(
                        page.id,
                        widget.id,
                        quarantineOwnerUndo(
                            "quarantineRemoveUnplaced",
                        ),
                    )
                }
            }
        }
    }
    configuration.quarantinedNamespaces.forEach { namespace ->
        row(
            label = namespace.key,
            headline = namespace.plainHeadline,
            actionLabel =
                R.string.frecency_quarantine_reset_namespace,
            semanticId = QuarantineSemanticIds.namespaceReset(
                namespace.key,
            ),
            enabled = !isSafeMode && !lastGoodFallbackActive,
            confirmMessage = getString(
                R.string.frecency_quarantine_reset_confirm,
            ),
        ) {
            applyQuarantineRemoval {
                homeConfigStore.resetQuarantinedNamespace(
                    namespace.key,
                    quarantineOwnerUndo("quarantineResetNamespace"),
                )
            }
        }
    }
    if (column.childCount == 0) {
        column.addView(TextView(this).apply {
            text = getString(
                R.string.frecency_quarantine_banner_message,
                0,
            )
        })
    }
    val dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.frecency_quarantine_details_title)
        .setView(ScrollView(this).apply { addView(column) })
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(dialog)
}

