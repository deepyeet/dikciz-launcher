package org.fossify.home.dikciz

import android.graphics.Typeface
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiButton
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType

/**
 * D29-8 Home surface: the one-time migration, its
 * notice/offer card, and Turn on all.
 *
 * Tell first, then record (I-16): the card is attached
 * in the same main-thread pass as the migration save,
 * and graph/query recording stays held (GraphFlags
 * .recordingHeld, computed in syncGraphWiring) until
 * the card has been laid out on a resumed Home in this
 * process.
 */
internal object DikcizSmartDefaultsUiState {
    @Volatile var noticeShownInProcess: Boolean = false
    @Volatile var attemptedRevision: String? = null
}

private fun DikcizHomeActivity.smartDefaultsDeferred(
    configuration: HomeConfiguration,
): Boolean {
    if (isSafeMode || lastGoodFallbackActive) return true
    if (DikcizLastGoodGuard.isActive) return true
    if (!configuration.quarantineReport.isEmpty) return true
    if (!homeConfigStore.hasSharedStorageAccess()) return true
    if (DikcizBackups.blocksConfiguration(applicationContext)) {
        return true
    }
    val progress = DikcizWalkthroughStore.progress(this)
    if (progress != null &&
        progress != WalkthroughState.Done.persistedValue
    ) {
        return true
    }
    return false
}

/**
 * Beside organizeFreshHomeIfPending(), after the first
 * frame. Deferred conditions write nothing and show no
 * error; the next Home start (or walkthrough finish,
 * quarantine resolution, restore finish — all of which
 * reload and re-render Home) retries.
 */
internal fun DikcizHomeActivity.runSmartDefaultsIfPending() {
    if (isFinishing || isDestroyed) return
    val configuration = homeConfiguration ?: return
    if (smartDefaultsDeferred(configuration)) return
    val stamp = DikcizSmartDefaultsMigration.stampOf(configuration)
    val seen = DikcizInstallState.smartDefaultsSeen(this) ||
        DikcizSmartDefaultsMigration.stampMalformed(configuration)
    when (DikcizSmartDefaultsMigration.decide(stamp, seen)) {
        DikcizSmartDefaultsMigration.Decision.Nothing -> {
            DikcizInstallState.setSmartDefaultsSeen(this)
        }
        DikcizSmartDefaultsMigration.Decision.ShowNotice,
        DikcizSmartDefaultsMigration.Decision.ShowOffer,
        -> {
            DikcizInstallState.setSmartDefaultsSeen(this)
            refreshAgentCards()
        }
        DikcizSmartDefaultsMigration.Decision.Migrate ->
            migrateSmartDefaults(writeOffer = false)
        DikcizSmartDefaultsMigration.Decision.WriteOffer ->
            migrateSmartDefaults(writeOffer = true)
    }
}

private fun DikcizHomeActivity.migrateSmartDefaults(
    writeOffer: Boolean,
) {
    val configuration = homeConfiguration ?: return
    val revision = runCatching {
        DikcizCanonicalJson.structuralRevision(
            homeConfigStore.configurationDocument(configuration),
        )
    }.getOrNull()
    if (revision != null &&
        DikcizSmartDefaultsUiState.attemptedRevision == revision
    ) {
        return
    }
    DikcizSmartDefaultsUiState.attemptedRevision = revision
    val saved = DikcizActorContext.withActor(
        DikcizActor.system("smart-defaults"),
    ) {
        updateConfiguration { current ->
            // Re-evaluate inside the lambda, as fileFreshHome
            // does: a stamp that landed meanwhile wins.
            if (DikcizSmartDefaultsMigration.stampOf(current) !=
                null
            ) {
                current
            } else if (writeOffer) {
                DikcizSmartDefaultsMigration.withStamp(
                    current,
                    DikcizSmartDefaultsStamp(
                        version = DikcizSmartDefaults.VERSION,
                        state =
                            DikcizSmartDefaultsStamp.State.Offer,
                        noticePending = true,
                        changes = emptyMap(),
                    ),
                )
            } else {
                val result = DikcizSmartDefaults.apply(
                    current,
                    DikcizSmartDefaults.Audience.Existing,
                )
                DikcizSmartDefaultsMigration.withStamp(
                    result.configuration,
                    DikcizSmartDefaultsMigration.appliedStamp(
                        result.changes,
                    ),
                )
            }
        }
    }
    if (!saved) {
        // A failed save changes nothing; retry next trigger.
        DikcizSmartDefaultsUiState.attemptedRevision = null
        return
    }
    DikcizInstallState.setSmartDefaultsSeen(this)
    // Same main-thread pass: card attached, recording held
    // until it lays out on a resumed Home.
    refreshAgentCards()
    syncGraphWiring()
    refreshDock(userInitiated = false)
}

/** Notice/offer card, or null. Rendered with agent cards. */
internal fun DikcizHomeActivity.buildSmartDefaultsCard(): View? {
    if (isSafeMode) return null
    val configuration = homeConfiguration ?: return null
    val stamp = DikcizSmartDefaultsMigration.stampOf(configuration)
        ?: return null
    if (!stamp.noticePending) return null
    // Only Applied (notice) and Offer have a card. A
    // Declined stamp with notice pending is not an
    // offer: rendering one would strand the owner on a
    // card whose Keep-as-is can never finish.
    if (stamp.state ==
        DikcizSmartDefaultsStamp.State.Declined
    ) {
        return null
    }
    val density = resources.displayMetrics.density
    fun dp(value: Int) = (value * density).roundToInt()
    val isNotice =
        stamp.state == DikcizSmartDefaultsStamp.State.Applied
    val title = getString(
        if (isNotice) {
            R.string.dikciz_smart_notice_title
        } else {
            R.string.dikciz_smart_offer_title
        },
    )
    val container = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(UiTheme.current.surface)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = dp(8) }
        contentDescription = title
    }
    registerAutomationView("launcher:smartDefaultsCard", container)
    container.addView(TextView(this).apply {
        text = title
        applyUiType(UiTypeRole.Row)
        setTypeface(typeface, Typeface.BOLD)
    })
    if (isNotice) {
        // Keyboard first, then one plain line per change.
        val changes = DikcizSmartDefaultsMigration.changesOf(stamp)
        for (change in changes) {
            container.addView(TextView(this).apply {
                text = getString(change.label)
                applyUiType(UiTypeRole.Body)
            })
        }
    } else {
        container.addView(TextView(this).apply {
            text = getString(R.string.dikciz_smart_offer_body)
            applyUiType(UiTypeRole.Body)
        })
    }
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
    }
    fun addButton(
        id: String,
        labelRes: Int,
        action: () -> Unit,
    ) {
        val button = UiButton(this).apply {
            configure(getString(labelRes)) { action() }
            minHeight = dp(48)
            minWidth = dp(48)
            contentDescription = "${getString(labelRes)}: $title"
        }
        registerAutomationView(id, button)
        row.addView(button)
    }
    if (isNotice) {
        addButton(
            "launcher:smartDefaultsKeep",
            R.string.dikciz_smart_keep,
        ) { finishSmartNotice(undo = false) }
        addButton(
            "launcher:smartDefaultsUndoAll",
            R.string.dikciz_smart_undo_all,
        ) { finishSmartNotice(undo = true) }
        addButton(
            "launcher:smartDefaultsReview",
            R.string.dikciz_smart_review,
        ) {
            if (finishSmartNotice(undo = false)) {
                openSettingsHost(
                    SettingsScreenId.SEARCH_PREDICTIONS,
                    "settings:item:smart-turn-on-all",
                )
            }
        }
    } else {
        addButton(
            "launcher:smartDefaultsTurnOn",
            R.string.dikciz_smart_turn_on,
        ) { confirmTurnOnAllSmartFeatures() }
        addButton(
            "launcher:smartDefaultsKeepAsIs",
            R.string.dikciz_smart_keep_as_is,
        ) { finishSmartOffer() }
    }
    container.addView(row)
    if (isNotice) {
        container.addOnLayoutChangeListener {
                _, left, top, right, bottom, _, _, _, _ ->
            if (right > left && bottom > top &&
                isActivityResumed &&
                !DikcizSmartDefaultsUiState.noticeShownInProcess
            ) {
                DikcizSmartDefaultsUiState.noticeShownInProcess =
                    true
                syncGraphWiring()
            }
        }
    }
    return container
}

private fun DikcizHomeActivity.finishSmartNotice(
    undo: Boolean,
): Boolean {
    val saved = updateConfiguration { current ->
        val stamp = DikcizSmartDefaultsMigration.stampOf(current)
        if (stamp == null || !stamp.noticePending ||
            stamp.state !=
            DikcizSmartDefaultsStamp.State.Applied
        ) {
            current
        } else {
            val base = if (undo) {
                DikcizSmartDefaults.revert(
                    current,
                    DikcizSmartDefaultsMigration.changesOf(stamp),
                )
            } else {
                current
            }
            DikcizSmartDefaultsMigration.withStamp(
                base,
                stamp.copy(
                    state = if (undo) {
                        DikcizSmartDefaultsStamp.State.Declined
                    } else {
                        DikcizSmartDefaultsStamp.State.Applied
                    },
                    noticePending = false,
                    changes = emptyMap(),
                ),
            )
        }
    }
    if (saved) {
        // Both graph switches off after Undo: syncGraphWiring
        // deletes graph, query memory and key; one on keeps.
        syncGraphWiring()
        refreshAgentCards()
        refreshDock(userInitiated = false)
    }
    return saved
}

private fun DikcizHomeActivity.finishSmartOffer() {
    val saved = updateConfiguration { current ->
        val stamp = DikcizSmartDefaultsMigration.stampOf(current)
        if (stamp == null || !stamp.noticePending ||
            stamp.state != DikcizSmartDefaultsStamp.State.Offer
        ) {
            current
        } else {
            DikcizSmartDefaultsMigration.withStamp(
                current,
                stamp.copy(
                    state =
                        DikcizSmartDefaultsStamp.State.Declined,
                    noticePending = false,
                    changes = emptyMap(),
                ),
            )
        }
    }
    if (saved) refreshAgentCards()
}

/**
 * Turn on all (Settings row and offer card): always a
 * confirmation listing each change, arrangement changes
 * marked; one edit; message afterwards with Undo through
 * the same targeted revert. Nothing changes until
 * confirmed.
 */
internal fun DikcizHomeActivity.confirmTurnOnAllSmartFeatures(
    settingsBack: SettingsBack = SettingsBack.Clear,
    onDone: () -> Unit = {},
) {
    val configuration = homeConfiguration ?: return
    val preview = DikcizSmartDefaults.apply(
        configuration,
        DikcizSmartDefaults.Audience.TurnOnAll,
    )
    val message = if (preview.changes.isEmpty()) {
        getString(R.string.dikciz_smart_done)
    } else {
        preview.changes.joinToString("\n") { change ->
            val line = getString(change.label)
            if (change.id ==
                "drawerOrganization.categoryOrder" ||
                change.id ==
                "categoryOrganization.drawerBrowseMode"
            ) {
                line + " — " +
                    getString(
                        R.string.dikciz_smart_confirm_arrangement,
                    )
            } else {
                line
            }
        }
    }
    val dialog = DikcizDialogs.confirm(
        context = this,
        title = getString(R.string.dikciz_smart_confirm_title),
        message = message,
        confirmLabel = getString(R.string.dikciz_smart_turn_on),
        onConfirm = {
            var applied: List<DikcizSmartDefaults.Change> =
                emptyList()
            var noticeStillPending = false
            var priorStamp: DikcizSmartDefaultsStamp? = null
            var appliedStamp: DikcizSmartDefaultsStamp? = null
            val saved = updateConfiguration { current ->
                val result = DikcizSmartDefaults.apply(
                    current,
                    DikcizSmartDefaults.Audience.TurnOnAll,
                )
                applied = result.changes
                // A pending migration notice is not this
                // confirmation's to clear: it lists changes
                // already applied (keyboard, recording)
                // that this preview does not, and recording
                // stays held until that card is laid out.
                // Keep its stamp and changes untouched.
                val currentStamp =
                    DikcizSmartDefaultsMigration.stampOf(current)
                priorStamp = currentStamp
                if (currentStamp != null &&
                    currentStamp.noticePending &&
                    currentStamp.state ==
                    DikcizSmartDefaultsStamp.State.Applied
                ) {
                    noticeStillPending = true
                    appliedStamp = currentStamp
                    DikcizSmartDefaultsMigration.withStamp(
                        result.configuration,
                        currentStamp,
                    )
                } else {
                    val stamp = DikcizSmartDefaultsStamp(
                        version = DikcizSmartDefaults.VERSION,
                        state =
                            DikcizSmartDefaultsStamp.State.Applied,
                        noticePending = false,
                        changes = emptyMap(),
                    )
                    appliedStamp = stamp
                    DikcizSmartDefaultsMigration.withStamp(
                        result.configuration,
                        stamp,
                    )
                }
            }
            if (saved) {
                DikcizInstallState.setSmartDefaultsSeen(this)
                if (!noticeStillPending) {
                    DikcizSmartDefaultsUiState
                        .noticeShownInProcess = true
                }
                syncGraphWiring()
                refreshAgentCards()
                refreshDock(userInitiated = false)
                onDone()
                if (applied.isNotEmpty()) {
                    DikcizMessages.showUndo(
                        this,
                        getString(R.string.dikciz_smart_done),
                    ) {
                        var undone = false
                        val reverted = updateConfiguration {
                                current ->
                            val stamp = appliedStamp
                            val next = stamp?.let { appliedStampValue ->
                                DikcizSmartDefaultsMigration
                                    .undoTurnOnAll(
                                        current,
                                        appliedStampValue,
                                        priorStamp,
                                        applied,
                                    )
                            }
                            undone = next != null
                            next ?: current
                        }
                        if (reverted && undone) {
                            // Exact prior stamp restored;
                            // clear seen flags so a restored
                            // Offer/pending notice shows
                            // again (D30-6).
                            DikcizInstallState
                                .clearSmartDefaultsSeen(this)
                            DikcizSmartDefaultsUiState
                                .noticeShownInProcess = false
                            DikcizSmartDefaultsUiState
                                .attemptedRevision = null
                            syncGraphWiring()
                            refreshAgentCards()
                            pushDrawerSearchInputs()
                            refreshDock(userInitiated = false)
                            onDone()
                        }
                    }
                } else {
                    DikcizMessages.show(
                        this, R.string.dikciz_smart_done,
                    )
                }
            }
        },
    )
    showActiveDialog(dialog, settingsBack = settingsBack)
}
