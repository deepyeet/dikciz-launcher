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
 *
 * D29-3: ungrouped apps the classifier abstained on are
 * listed too, under "No confident suggestion", each
 * opening the existing category picker for manual
 * filing. Dismiss still dismisses only unticked
 * suggestions, never abstained apps.
 */
internal class CategorySuggestionsDialog(
    val view: View,
    val selected: () -> List<DikcizCategorySuggestion>,
    val unselected: () -> List<DikcizCategorySuggestion>,
    private val abstainedRows: MutableMap<String, View> =
        mutableMapOf(),
) {
    /** The row leaves the sheet once the app is filed. */
    fun removeAbstained(component: String) {
        val row = abstainedRows.remove(component) ?: return
        (row.parent as? LinearLayout)?.removeView(row)
    }

    fun abstainedShown(): Int = abstainedRows.size
}

/**
 * One ungrouped visible app the classifier abstained on.
 * [weakGuess] is a bucket title the model leaned toward
 * without clearing its margin, or null; it is shown as a
 * question, never as a suggestion.
 */
internal data class DikcizAbstainedApp(
    val component: String,
    val label: String,
    val weakGuess: String?,
)

/** Everything the review sheet shows, computed together. */
internal data class DikcizCategoryReview(
    val suggestions: List<DikcizCategorySuggestion>,
    val abstained: List<DikcizAbstainedApp>,
) {
    val isEmpty: Boolean
        get() = suggestions.isEmpty() && abstained.isEmpty()
}

internal fun buildCategorySuggestionsDialog(
    context: Context,
    suggestions: List<DikcizCategorySuggestion>,
    safeMode: Boolean,
    iconFor: (DikcizCategorySuggestion) -> Drawable?,
    onApply: (List<DikcizCategorySuggestion>, List<DikcizCategorySuggestion>) -> Unit,
    onDismiss: (List<DikcizCategorySuggestion>) -> Unit,
    abstained: List<DikcizAbstainedApp> = emptyList(),
    abstainedIconFor: (DikcizAbstainedApp) -> Drawable? =
        { null },
    onPickCategory: (DikcizAbstainedApp) -> Unit = {},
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
    if (shown.isEmpty() && abstained.isEmpty()) {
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
            // Switch rows report through onSwitchChanged
            // only; an onClick here flipped the row back
            // (D29-3).
            val uiRow = UiRow(context).configure(
                title = row.label,
                // C4: agent rows carry an Agent badge and
                // the client's name; the reason is untrusted
                // plain text in a TextView, never markup.
                subtitle = (listOfNotNull(
                    row.agentClient?.let { client ->
                        context.getString(
                            R.string.dikciz_category_review_agent,
                            client,
                        )
                    } ?: categoryTierBadge(row)
                        ?.let(context::getString),
                ) + row.reasons).joinToString(" · "),
                iconDrawable = iconFor(row),
                trailing = UiRowTrailing.Switch,
                switchChecked = true,
                onSwitchChanged = { next ->
                    checked[row] = next
                    refreshApply()
                },
            )
            column.addView(uiRow)
        }
    }
    val abstainedRows = mutableMapOf<String, View>()
    if (abstained.isNotEmpty()) {
        column.addView(sectionHeader(
            context,
            context.getString(
                R.string.dikciz_category_review_no_suggestion,
            ),
        ))
        for (app in abstained.sortedBy { it.label.lowercase() }) {
            val uiRow = UiRow(context).configure(
                title = app.label,
                subtitle = app.weakGuess?.let { guess ->
                    context.getString(
                        R.string.dikciz_category_review_maybe,
                        guess,
                    )
                } ?: context.getString(
                    R.string.dikciz_category_review_choose,
                ),
                iconDrawable = abstainedIconFor(app),
                trailing = UiRowTrailing.Arrow,
                onClick = { onPickCategory(app) },
            )
            abstainedRows[app.component] = uiRow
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
        abstainedRows = abstainedRows,
    )
}

private fun sectionHeader(
    context: Context,
    text: String,
): TextView = TextView(context).apply {
    this.text = text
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
}

/** Where a suggestion came from, in one word. Null when there is no tier to name. */
internal fun categoryTierBadge(suggestion: DikcizCategorySuggestion): Int? =
    when (suggestion.tier) {
        DikcizCategoryTierV2.EXACT_POPULAR_APP -> R.string.dikciz_category_badge_popular
        DikcizCategoryTierV2.MANIFEST_AND_MODEL,
        DikcizCategoryTierV2.EXPLICIT_MANIFEST_ROLE,
        -> R.string.dikciz_category_badge_manifest
        DikcizCategoryTierV2.KNOWN_APP ->
            R.string.dikciz_category_badge_known
        DikcizCategoryTierV2.DEVELOPER_OR_GRAPH_LINK ->
            if (suggestion.coUsed) {
                R.string.dikciz_category_badge_co_used
            } else {
                R.string.dikciz_category_badge_similar
            }
        DikcizCategoryTierV2.MODEL_FEATURE_HIT,
        DikcizCategoryTierV2.MEMBER_CENTROID,
        -> R.string.dikciz_category_badge_similar
        DikcizCategoryTierV2.NONE -> null
    }

/**
 * Classifier inputs for [apps] as the installed apps stand.
 * Reads PackageManager and waits for the graph thread, so
 * call it from a worker thread.
 */
internal fun DikcizHomeActivity.categoryEvidence(
    configuration: HomeConfiguration,
    apps: List<DikcizLaunchableApp>,
): DikcizCategoryEvidenceSource {
    val model = categoryModel()
    val blocked = configuration.frecency.hiddenPackages +
        configuration.frecency.dontLearnPackages
    val visible = apps.filter {
        it.packageName !in blocked && it.packageName != packageName
    }
    val ownerText = categoryOwnerText(configuration)
    val signals = appFeatureExtractor.extract(visible, ownerText) {
        it !in model.popular
    }
    return DikcizCategoryEvidenceSource(
        classifier = DikcizCategoryClassifierV2(model),
        signalsFor = { app ->
            signals[app.serializedTargetKey]
                ?: DikcizAppFeatureExtractor.basicSignals(
                    app, ownerText(app.packageName),
                )
        },
        installed = visible,
        // Empty unless graph learning is on.
        graphNeighbors = graphWiring.topLearnNeighbors(
            visible.map { it.serializedTargetKey },
            CATEGORY_GRAPH_NEIGHBORS,
            System.currentTimeMillis(),
        ),
        blockedPackages = blocked,
    )
}

/** The bundled model; empty on the main thread until loaded. */
internal fun DikcizHomeActivity.categoryModel(): DikcizCategoryModel =
    DikcizCategoryModelAssets.forCurrentThread(this) { errorClass ->
        dikcizLogger.warn(
            "category_model_unavailable",
            mapOf("errorClass" to errorClass),
        )
    }

/** The owner's note and tags for a package, as classifier text. */
internal fun categoryOwnerText(
    configuration: HomeConfiguration,
): (String) -> List<String> = { packageName ->
    listOfNotNull(configuration.frecency.notes[packageName]) +
        configuration.frecency.tags[packageName].orEmpty()
}

/**
 * Suggestions from captured snapshots, so the drawer
 * host and the review dialog compute them off the main
 * thread without reading live activity state (NS-4
 * review B3). Hidden, archived and don't-learn apps are
 * never listed.
 */
internal fun categoryReview(
    configuration: HomeConfiguration,
    apps: List<DikcizLaunchableApp>,
    ownPackageName: String,
    evidence: DikcizCategoryEvidenceSource,
    agentProposals: List<DikcizCategoryProposal> = emptyList(),
): DikcizCategoryReview {
    val categories = DikcizCategories.effective(configuration)
    val grouped = DikcizCategories.groupedCopyKeys(categories)
    val blocked = configuration.frecency.hiddenPackages +
        configuration.frecency.dontLearnPackages
    val byKey = apps.associateBy { it.serializedTargetKey }
    val ungrouped = apps.filter {
        dikcizCopyKey(it.serializedTargetKey) !in grouped &&
            it.packageName != ownPackageName &&
            it.packageName !in blocked
    }
    val all = DikcizCategorySuggester.suggest(
        ungrouped,
        categories,
        evidence,
        organization = configuration.categoryOrganization,
        drawerOrganization = configuration.drawerOrganization,
    ) { category ->
        category.components.mapNotNull { byKey[it] }
    }
    val axis = configuration.drawerOrganization.taxonomyAxis
        ?: DikcizTaxonomyAxis.Purpose
    val ungroupedByKey = ungrouped.associateBy {
        it.serializedTargetKey
    }
    // C4: waiting agent proposals join the same sheet.
    // Rows the owner has since decided, hidden or filed
    // are dropped here as well as at propose time; an
    // agent row replaces a classifier row for the same
    // app and category, and an app with an agent row is
    // no longer listed as abstained.
    val agentRows = agentProposals.mapNotNull { proposal ->
        if (DikcizCategoryProposals.skipReason(
                configuration, proposal.categoryId,
                proposal.categoryTitle, proposal.component,
                ownPackageName,
            ) != null
        ) {
            null
        } else {
            DikcizCategoryProposals.suggestion(
                proposal,
                byKey[proposal.component]?.label
                    ?: proposal.packageName,
            )
        }
    }
    val agentKeys = agentRows.mapTo(mutableSetOf()) { row ->
        dikcizCopyKey(row.component) to
            row.targetTitle?.lowercase()
    }
    val agentComponents = agentRows.mapTo(mutableSetOf()) {
        dikcizCopyKey(it.component)
    }
    return DikcizCategoryReview(
        suggestions = agentRows + all.filter {
            it.targetTitle != null &&
                (dikcizCopyKey(it.component) to
                    it.targetTitle?.lowercase()) !in agentKeys
        },
        // A suppressed row is not an abstention: the
        // classifier was confident and the owner already
        // decided that membership (pin, dismissal or
        // exclusion). Listing it under "No confident
        // suggestion" would be untrue and would keep the
        // Suggest pill up forever for a dismissed app.
        abstained = all.filter {
            dikcizCopyKey(it.component) !in agentComponents &&
                it.targetTitle == null &&
                it.reasons.none { reason ->
                    reason.startsWith("Suppressed")
                }
        }
            .map { row ->
                DikcizAbstainedApp(
                    component = row.component,
                    label = row.label,
                    weakGuess = weakGuess(
                        row,
                        ungroupedByKey[row.component],
                        axis,
                        evidence,
                    ),
                )
            },
    )
}

/**
 * The bucket the model leaned toward without clearing
 * its margin, or null. Read from the guarded prediction
 * (D29-2), never raw scores: the margin must reach half
 * the threshold, the text winner must agree on the
 * bucket, and an encryption name never leans Finance. A
 * suggestion suppressed by the owner's pin, dismissal or
 * exclusion shows no guess: that membership was already
 * decided.
 */
private fun weakGuess(
    row: DikcizCategorySuggestion,
    app: DikcizLaunchableApp?,
    axis: DikcizTaxonomyAxis,
    evidence: DikcizCategoryEvidenceSource,
): String? {
    if (app == null || axis == DikcizTaxonomyAxis.None) {
        return null
    }
    if (row.reasons.any { it.startsWith("Suppressed") }) {
        return null
    }
    val signals = evidence.signalsFor(app)
    val prediction = evidence.classifier.predict(signals)
        ?: return null
    if (prediction.clearsMargin) return null
    if (prediction.margin <
        evidence.classifier.model.marginThreshold / 2
    ) {
        return null
    }
    val textDomain = prediction.textDomain ?: return null
    val bucket = DikcizTaxonomy.project(prediction.domain, axis)
        ?: return null
    if (DikcizTaxonomy.project(textDomain, axis) != bucket) {
        return null
    }
    if (bucket == "Finance" &&
        DikcizClassifierLexicon.matchesEncryption(
            signals.label, signals.packageName,
        )
    ) {
        return null
    }
    return bucket
}

/** Opens the sheet waiting, computes off the main thread, then fills it. */
internal fun DikcizHomeActivity.showCategorySuggestionsDialog() {
    val configuration = homeConfiguration ?: return
    if (categoryReviewLoading) return
    val host = overlayHostOrNull() ?: return
    val apps = launchableApps()
    val ownPackageName = packageName
    // The drawer search keyboard would cover the sheet's
    // Apply row (emulator, NS-4).
    getSystemService(InputMethodManager::class.java)
        ?.hideSoftInputFromWindow(host.windowToken, 0)
    val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    container.addView(
        categoryReviewState(R.string.dikciz_category_review_loading, loading = true),
    )
    var closed = false
    val entry = UiSheet.show(
        host = host,
        title = getString(R.string.dikciz_category_review_title),
        content = container,
        onDismiss = {
            closed = true
            categoryReviewLoading = false
        },
    )
    categoryReviewLoading = true
    dockExecutor.execute {
        val review = runCatching {
            val now = System.currentTimeMillis()
            categoryReview(
                configuration = configuration,
                apps = apps,
                ownPackageName = ownPackageName,
                evidence = categoryEvidence(configuration, apps),
                agentProposals = DikcizCategoryProposals.live(
                    DikcizCategoryProposals.file(filesDir),
                    now, remoteAccessAuth.liveTokenIds(now),
                ),
            )
        }.onFailure {
            dikcizLogger.warn(
                "category_review_failed",
                mapOf("errorClass" to it::class.java.simpleName),
            )
        }.getOrNull()
        mainHandler.post {
            categoryReviewLoading = false
            if (closed || isDestroyed || isFinishing) return@post
            container.removeAllViews()
            if (review == null) {
                container.addView(
                    categoryReviewState(R.string.dikciz_category_review_failed, loading = false),
                )
            } else {
                presentCategorySuggestions(review, container, entry)
            }
        }
    }
}

private fun DikcizHomeActivity.categoryReviewState(sentence: Int, loading: Boolean): View =
    UiState(this).configure(
        icon = org.fossify.home.dikciz.ui.UiIcon.Category,
        sentence = getString(sentence),
        loading = loading,
    )

private fun DikcizHomeActivity.presentCategorySuggestions(
    review: DikcizCategoryReview,
    container: LinearLayout,
    entry: UiOverlayHost.Entry,
) {
    val iconPx = densityPixels(UiSize.LINE_ICON_DP)
    val byComponent = launchableApps()
        .associateBy { it.serializedTargetKey }
    fun icon(component: String): Drawable? =
        byComponent[component]?.let { app ->
            appIconCache.icon(app.targetKey(), iconPx)
                ?: appIconCache.packageIcon(
                    app.packageName, iconPx,
                )
        }
    lateinit var content: CategorySuggestionsDialog
    content = buildCategorySuggestionsDialog(
        context = this,
        suggestions = review.suggestions,
        safeMode = isSafeMode,
        iconFor = { suggestion -> icon(suggestion.component) },
        onApply = { selected, unselected ->
            overlayHostOrNull()?.dismiss(entry)
            // C4: resolved agent rows leave the store;
            // Undo puts them back.
            var removed = emptyList<DikcizCategoryProposal>()
            val applied = applyCategorySuggestions(
                selected, unselected,
            ) {
                DikcizCategoryProposals.restore(
                    DikcizCategoryProposals.file(filesDir),
                    removed, System.currentTimeMillis(),
                )
            }
            if (applied) {
                removed = DikcizCategoryProposals.remove(
                    DikcizCategoryProposals.file(filesDir),
                    (selected + unselected)
                        .mapNotNull { it.agentProposalId }
                        .toSet(),
                )
            }
        },
        onDismiss = { unselected ->
            overlayHostOrNull()?.dismiss(entry)
            dismissCategorySuggestions(unselected)
            if (!isSafeMode) {
                DikcizCategoryProposals.remove(
                    DikcizCategoryProposals.file(filesDir),
                    unselected.mapNotNull { it.agentProposalId }
                        .toSet(),
                )
            }
        },
        abstained = review.abstained,
        abstainedIconFor = { app -> icon(app.component) },
        onPickCategory = { app ->
            // The picker stacks over this sheet; filing
            // the app removes its row and returns here.
            byComponent[app.component]?.let { application ->
                showCategoryPicker(
                    app.component, application,
                ) {
                    content.removeAbstained(app.component)
                }
            }
        },
    )
    container.addView(content.view)
}

private const val CATEGORY_GRAPH_NEIGHBORS = 8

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
    onUndo: () -> Unit = {},
): Boolean {
    if (selected.isEmpty() || isSafeMode) return false
    val previous = homeConfiguration ?: return false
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
    if (!updated) return false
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
        onUndo()
        refreshDock(userInitiated = true)
    }
    return true
}
