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
    return categorySuggestions(
        configuration = configuration,
        apps = launchableApps(),
        ownPackageName = packageName,
        catalogHintsByPackage = categoryHintsByPackage(),
    )
}

/**
 * Suggestions from captured snapshots, so the drawer
 * host can compute the Suggest pill off the main thread
 * without reading live activity state (NS-4 review B3).
 * The dialog path above captures the same snapshots on
 * the main thread at tap time.
 */
internal fun categorySuggestions(
    configuration: HomeConfiguration,
    apps: List<DikcizLaunchableApp>,
    ownPackageName: String,
    catalogHintsByPackage: Map<String, String>,
): List<DikcizCategorySuggestion> {
    val categories = DikcizCategories.effective(configuration)
    val grouped = DikcizCategories.groupedCopyKeys(categories)
    val hidden = configuration.frecency.hiddenPackages
    val byKey = apps.associateBy { it.serializedTargetKey }
    val ungrouped = apps.filter {
        dikcizCopyKey(it.serializedTargetKey) !in grouped &&
            it.packageName != ownPackageName &&
            it.packageName !in hidden
    }
    return DikcizCategorySuggester.suggest(
        ungrouped,
        categories,
        catalogHintsByPackage = catalogHintsByPackage,
        organization = configuration.categoryOrganization,
        drawerOrganization = configuration.drawerOrganization,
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

/**
 * The (category, copy) pairs an unchecked row dismisses.
 * A proposed new category is keyed by the slug its
 * creation would use against [categories] as they stand
 * BEFORE any selected row is applied (NS-4 review B1):
 * resolving after a selected row created that category
 * makes [DikcizCategories.newCategoryId] skip the taken
 * slug and key the dismissal to a suffixed id that no
 * category ever has, so the suggestion came back. A
 * category that already carries the proposed title (the
 * suggestion went stale) keys to its real id instead.
 */
internal fun dismissedSuggestionPairs(
    suggestions: List<DikcizCategorySuggestion>,
    categories: List<DikcizAppCategory>,
): List<DikcizCategoryMembership> = suggestions.map { suggestion ->
    DikcizCategoryMembership(
        categoryId = suggestion.categoryId
            ?: categories.firstOrNull {
                it.title.equals(
                    suggestion.suggestedNewCategory,
                    ignoreCase = true,
                )
            }?.id
            ?: DikcizCategories.newCategoryId(
                suggestion.suggestedNewCategory!!, categories,
            ),
        component = suggestion.component,
    )
}

/** The result of applying reviewed suggestions. */
internal data class DikcizCategorySuggestionApplyResult(
    val categories: List<DikcizAppCategory>,
    val organization: DikcizCategoryOrganization,
    val drawerOrganization: DikcizDrawerOrganization =
        DikcizDrawerOrganization(),
    /** Memberships actually added (pins alone do not count). */
    val applied: Int,
)

/**
 * Pure apply transform: selected rows join (creating
 * proposed categories) and are pinned; unselected rows
 * are dismissed. Dismissed ids resolve against the
 * pre-apply [categories] (see [dismissedSuggestionPairs]),
 * so a mixed selected/unselected batch for one new
 * category dismisses against the id that category is
 * created with.
 */
internal fun applyCategorySuggestionsTo(
    categories: List<DikcizAppCategory>,
    organization: DikcizCategoryOrganization,
    selected: List<DikcizCategorySuggestion>,
    unselected: List<DikcizCategorySuggestion>,
    drawerOrganization: DikcizDrawerOrganization =
        DikcizDrawerOrganization(),
): DikcizCategorySuggestionApplyResult {
    val dismissed = dismissedSuggestionPairs(unselected, categories)
    // Stale/legacy input may carry copy-level duplicates;
    // never write them back (validation rejects the save).
    var nextCategories = DikcizCategories.deduped(categories)
    var nextOrganization = organization
    var nextDrawerOrganization = drawerOrganization
    var appliedCount = 0
    for (suggestion in selected) {
        val title = suggestion.targetTitle ?: continue
        var category = suggestion.categoryId
            ?.let { id -> nextCategories.firstOrNull { it.id == id } }
            ?: nextCategories.firstOrNull {
                it.title.equals(title, ignoreCase = true)
            }
        if (category == null) {
            if (nextCategories.size >=
                DikcizCategoriesConfiguration.MAXIMUM_CATEGORIES
            ) {
                continue
            }
            category = DikcizAppCategory(
                id = DikcizCategories.newCategoryId(
                    title, nextCategories,
                ),
                title = title,
            )
            nextCategories = nextCategories + category
        }
        if (category.components.any {
                dikcizCopyKey(it) ==
                    dikcizCopyKey(suggestion.component)
            }
        ) {
            // Refresh a stale same-copy entry to the live
            // component so the membership resolves again.
            val targetId = category.id
            nextCategories = nextCategories.map {
                if (it.id == targetId) {
                    DikcizCategories.withMember(
                        it, suggestion.component,
                    )
                } else {
                    it
                }
            }
            nextOrganization = nextOrganization.withPin(
                category.id, suggestion.component,
            )
            nextDrawerOrganization = nextDrawerOrganization
                .withoutExcluded(category.id, suggestion.component)
            continue
        }
        if (category.components.size >=
            DikcizCategoriesConfiguration.MAXIMUM_COMPONENTS
        ) {
            continue
        }
        val targetId = category.id
        nextCategories = nextCategories.map {
            if (it.id == targetId) {
                it.copy(
                    components = it.components +
                        suggestion.component,
                )
            } else {
                it
            }
        }
        nextOrganization = nextOrganization.withPin(
            targetId, suggestion.component,
        )
        nextDrawerOrganization = nextDrawerOrganization
            .withoutExcluded(targetId, suggestion.component)
        appliedCount += 1
    }
    return DikcizCategorySuggestionApplyResult(
        categories = nextCategories,
        organization = nextOrganization.withDismissed(dismissed),
        drawerOrganization = nextDrawerOrganization,
        applied = appliedCount,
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
                    dismissedSuggestionPairs(unselected, categories),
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
        val result = applyCategorySuggestionsTo(
            categories = DikcizCategories.effective(configuration),
            organization = configuration.categoryOrganization,
            selected = selected,
            unselected = unselected,
            drawerOrganization = configuration.drawerOrganization,
        )
        applied = result.applied
        DikcizCategories.withCategories(
            configuration, result.categories,
        ).copy(
            categoryOrganization = result.organization,
            drawerOrganization = result.drawerOrganization,
        )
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
                drawerOrganization = previous.drawerOrganization,
            )
        }
        refreshDock(userInitiated = true)
    }
}
