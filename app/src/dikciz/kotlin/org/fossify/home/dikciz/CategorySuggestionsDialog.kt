package org.fossify.home.dikciz

import android.content.Context
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.TextView
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiButton
import org.fossify.home.dikciz.ui.UiButtonKind
import org.fossify.home.dikciz.ui.UiRow
import org.fossify.home.dikciz.ui.UiRowTrailing
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiState
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.uiDp
import org.fossify.home.dikciz.ui.overlay.UiOverlayHost
import org.fossify.home.dikciz.ui.overlay.UiSheet

/**
 * Local Review Suggestions dialog (0.116.0, NS-4): the
 * only place classifier suggestions become memberships,
 * and only for the rows the owner leaves checked and
 * taps Apply on. Accepted memberships are pinned;
 * unchecked rows are recorded as dismissed so they stop
 * nagging. No MCP surface, no auto-apply.
 */
internal class CategorySuggestionsDialog(
    val view: View,
    val selected: () -> List<DikcizCategorySuggestion>,
    val unselected: () -> List<DikcizCategorySuggestion>,
)

internal fun buildCategorySuggestionsDialog(
    context: Context,
    suggestions: List<DikcizCategorySuggestion>,
    safeMode: Boolean,
    iconFor: (DikcizCategorySuggestion) -> Drawable?,
    onApply: (List<DikcizCategorySuggestion>, List<DikcizCategorySuggestion>) -> Unit,
    onDismiss: (List<DikcizCategorySuggestion>) -> Unit,
): CategorySuggestionsDialog {
    val shown = suggestions.filter { it.targetTitle != null }
    val checked = shown.associateWith { true }.toMutableMap()
    val column = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
    }
    val intro = TextView(context).apply {
        text = context.getString(
            R.string.dikciz_category_review_intro,
        )
        applyUiType(
            UiTypeRole.Body,
            color = UiTheme.current.onSurfaceMuted,
        )
        maxLines = Int.MAX_VALUE
        ellipsize = null
        val pad = uiDp(UiSize.SCREEN_MARGIN_DP)
        setPadding(pad, uiDp(UiSize.spacingDp[1]), pad, 0)
    }
    column.addView(intro)
    if (shown.isEmpty()) {
        column.addView(
            UiState(context).configure(
                icon = org.fossify.home.dikciz.ui.UiIcon.Category,
                sentence = context.getString(
                    R.string.dikciz_category_review_empty,
                ),
            ),
        )
    }
    lateinit var applyButton: UiButton
    fun refreshApply() {
        val count = checked.values.count { it }
        applyButton.configure(
            label = context.getString(
                R.string.dikciz_category_review_apply, count,
            ),
            kind = UiButtonKind.Filled,
            enabled = !safeMode && count > 0,
        ) {
            onApply(
                shown.filter { checked[it] == true },
                shown.filter { checked[it] != true },
            )
        }
    }
    val byTarget = shown.groupBy { it.targetTitle!! }
    for ((target, rows) in byTarget.toSortedMap()) {
        val isNew = rows.any { it.suggestedNewCategory != null }
        column.addView(TextView(context).apply {
            text = if (isNew) {
                target + " · " + context.getString(
                    R.string.dikciz_category_review_new,
                )
            } else {
                target
            }
            applyUiType(
                UiTypeRole.Section,
                color = UiTheme.current.accent,
            )
            maxLines = Int.MAX_VALUE
            ellipsize = null
            val pad = uiDp(UiSize.SCREEN_MARGIN_DP)
            setPadding(
                pad, uiDp(UiSize.spacingDp[3]), pad,
                uiDp(UiSize.spacingDp[1]),
            )
            importantForAccessibility =
                View.IMPORTANT_FOR_ACCESSIBILITY_YES
            androidx.core.view.ViewCompat
                .setAccessibilityHeading(this, true)
        })
        for (row in rows.sortedBy { it.label.lowercase() }) {
            lateinit var uiRow: UiRow
            uiRow = UiRow(context).configure(
                title = row.label,
                subtitle = row.reasons.joinToString(" · ")
                    .ifEmpty { row.tier.name },
                iconDrawable = iconFor(row),
                trailing = UiRowTrailing.Switch,
                switchChecked = true,
                onClick = {
                    val next = checked[row] != true
                    checked[row] = next
                    uiRow.switchChecked = next
                    refreshApply()
                },
                onSwitchChanged = { next ->
                    checked[row] = next
                    refreshApply()
                },
            )
            column.addView(uiRow)
        }
    }
    val footer = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END
        val pad = uiDp(UiSize.SCREEN_MARGIN_DP)
        setPadding(pad, uiDp(UiSize.spacingDp[3]), pad, 0)
    }
    footer.addView(
        UiButton.create(
            context,
            context.getString(
                R.string.dikciz_category_review_dismiss,
            ),
            UiButtonKind.Text,
        ) {
            onDismiss(shown.filter { checked[it] != true })
        },
    )
    applyButton = UiButton(context)
    footer.addView(applyButton)
    column.addView(footer)
    refreshApply()
    return CategorySuggestionsDialog(
        view = column,
        selected = { shown.filter { checked[it] == true } },
        unselected = { shown.filter { checked[it] != true } },
    )
}

/** Suggestions for the currently ungrouped copies. */
internal fun DikcizHomeActivity.categorySuggestions():
    List<DikcizCategorySuggestion> {
    val configuration = homeConfiguration ?: return emptyList()
    val categories = DikcizCategories.effective(configuration)
    val grouped = DikcizCategories.groupedKeys(categories)
    val hidden = configuration.frecency.hiddenPackages
    val apps = launchableApps()
    val byKey = apps.associateBy { it.serializedTargetKey }
    val ungrouped = apps.filter {
        it.serializedTargetKey !in grouped &&
            it.packageName != packageName &&
            it.packageName !in hidden
    }
    return DikcizCategorySuggester.suggest(
        ungrouped,
        categories,
        catalogHintsByPackage = categoryHintsByPackage(),
        organization = configuration.categoryOrganization,
    ) { category ->
        category.components.mapNotNull { byKey[it] }
    }.filter { it.targetTitle != null }
}

internal fun DikcizHomeActivity.showCategorySuggestionsDialog() {
    val host = overlayHostOrNull() ?: return
    // The drawer search keyboard would cover the sheet's
    // Apply row (emulator, NS-4).
    getSystemService(InputMethodManager::class.java)
        ?.hideSoftInputFromWindow(host.windowToken, 0)
    val suggestions = categorySuggestions()
    val iconPx = densityPixels(UiSize.LINE_ICON_DP)
    val byComponent = launchableApps()
        .associateBy { it.serializedTargetKey }
    lateinit var entry: UiOverlayHost.Entry
    val content = buildCategorySuggestionsDialog(
        context = this,
        suggestions = suggestions,
        safeMode = isSafeMode,
        iconFor = { suggestion ->
            byComponent[suggestion.component]?.let { app ->
                appIconCache.icon(app.targetKey(), iconPx)
                    ?: appIconCache.packageIcon(
                        app.packageName, iconPx,
                    )
            }
        },
        onApply = { selected, unselected ->
            overlayHostOrNull()?.dismiss(entry)
            applyCategorySuggestions(selected, unselected)
        },
        onDismiss = { unselected ->
            overlayHostOrNull()?.dismiss(entry)
            dismissCategorySuggestions(unselected)
        },
    )
    entry = UiSheet.show(
        host = host,
        title = getString(R.string.dikciz_category_review_title),
        content = content.view,
    )
}

private fun DikcizHomeActivity.dismissedPairs(
    suggestions: List<DikcizCategorySuggestion>,
    categories: List<DikcizAppCategory>,
): List<DikcizCategoryMembership> = suggestions.map { suggestion ->
    DikcizCategoryMembership(
        categoryId = suggestion.categoryId
            ?: DikcizCategories.newCategoryId(
                suggestion.suggestedNewCategory!!, categories,
            ),
        component = suggestion.component,
    )
}

private fun DikcizHomeActivity.dismissCategorySuggestions(
    unselected: List<DikcizCategorySuggestion>,
) {
    if (unselected.isEmpty() || isSafeMode) return
    updateConfiguration { configuration ->
        val categories = DikcizCategories.effective(configuration)
        configuration.copy(
            categoryOrganization = configuration
                .categoryOrganization.withDismissed(
                    dismissedPairs(unselected, categories),
                ),
        )
    }
}

private fun DikcizHomeActivity.applyCategorySuggestions(
    selected: List<DikcizCategorySuggestion>,
    unselected: List<DikcizCategorySuggestion>,
) {
    if (selected.isEmpty() || isSafeMode) return
    val previous = homeConfiguration ?: return
    var applied = 0
    val updated = updateConfiguration { configuration ->
        var categories = DikcizCategories.effective(configuration)
        var organization = configuration.categoryOrganization
        for (suggestion in selected) {
            val title = suggestion.targetTitle ?: continue
            var category = suggestion.categoryId
                ?.let { id -> categories.firstOrNull { it.id == id } }
                ?: categories.firstOrNull {
                    it.title.equals(title, ignoreCase = true)
                }
            if (category == null) {
                if (categories.size >=
                    DikcizCategoriesConfiguration.MAXIMUM_CATEGORIES
                ) {
                    continue
                }
                category = DikcizAppCategory(
                    id = DikcizCategories.newCategoryId(
                        title, categories,
                    ),
                    title = title,
                )
                categories = categories + category
            }
            if (suggestion.component in category.components) {
                organization = organization.withPin(
                    category.id, suggestion.component,
                )
                continue
            }
            if (category.components.size >=
                DikcizCategoriesConfiguration.MAXIMUM_COMPONENTS
            ) {
                continue
            }
            val targetId = category.id
            categories = categories.map {
                if (it.id == targetId) {
                    it.copy(
                        components = it.components +
                            suggestion.component,
                    )
                } else {
                    it
                }
            }
            organization = organization.withPin(
                targetId, suggestion.component,
            )
            applied += 1
        }
        organization = organization.withDismissed(
            dismissedPairs(unselected, categories),
        )
        DikcizCategories.withCategories(configuration, categories)
            .copy(categoryOrganization = organization)
    }
    if (!updated) return
    refreshDock(userInitiated = true)
    DikcizMessages.showUndo(
        this,
        getString(
            R.string.dikciz_category_review_applied, applied,
        ),
    ) {
        updateConfiguration { configuration ->
            configuration.copy(
                categories = previous.categories,
                categoryOrganization =
                    previous.categoryOrganization,
            )
        }
        refreshDock(userInitiated = true)
    }
}
