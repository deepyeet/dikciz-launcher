package org.fossify.home.dikciz

import android.content.Context
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.StringRes
import org.fossify.home.R
import org.fossify.home.dikciz.DikcizFrecencyCodec.toJson
import org.fossify.home.dikciz.ui.UiButton
import org.fossify.home.dikciz.ui.UiButtonKind
import org.fossify.home.dikciz.ui.UiField
import org.fossify.home.dikciz.ui.UiIcon
import org.fossify.home.dikciz.ui.UiRow
import org.fossify.home.dikciz.ui.UiRowTrailing
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiState
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.overlay.UiDialogActionRow
import org.fossify.home.dikciz.ui.overlay.UiOverlayHost
import org.fossify.home.dikciz.ui.overlay.UiSheet
import org.fossify.home.dikciz.ui.uiDp
import org.json.JSONArray
import org.json.JSONObject

/**
 * App rules page in Settings (D29-14): per-app pin, temporary pin with
 * expiry, demote, boost, exclude, don't learn, aliases, tags and note,
 * plus smart groups and saved searches (rename, edit, delete).
 *
 * Every edit builds the exact patch shape accepted by `frecencyUpdate`
 * and validates/saves through [DikcizFrecencyCodec.applyPatch], keeping
 * codec bounds and results byte-for-byte identical. Hidden/archived apps
 * are never listed or counted before the existing Hidden apps reveal
 * (I-8). Setting don't-learn prunes graph and query memory through the
 * existing [syncGraphWiring] path.
 */
internal enum class AppRuleSection(
    @StringRes val titleRes: Int,
) {
    All(R.string.dikciz_settings_screen_app_rules),
    TempPins(R.string.dikciz_settings_app_rules_temp_pins),
    Boosts(R.string.dikciz_settings_app_rules_boosts),
    Exclusions(R.string.dikciz_settings_app_rules_exclusions),
    Aliases(R.string.dikciz_settings_app_rules_aliases),
    Tags(R.string.dikciz_settings_app_rules_tags),
    Notes(R.string.dikciz_settings_app_rules_notes),
}

internal enum class NamedQueryKind(
    val patchKey: String,
    @StringRes val listTitleRes: Int,
    @StringRes val addLabelRes: Int,
    @StringRes val emptyRes: Int,
    @StringRes val editTitleRes: Int,
    @StringRes val newTitleRes: Int,
    @StringRes val queryHintRes: Int,
) {
    SmartGroup(
        patchKey = "smartGroups",
        listTitleRes = R.string.dikciz_settings_app_rules_smart_groups,
        addLabelRes = R.string.dikciz_settings_app_rules_smart_group_add,
        emptyRes = R.string.dikciz_settings_app_rules_smart_groups_empty,
        editTitleRes = R.string.dikciz_settings_app_rules_smart_group_edit,
        newTitleRes = R.string.dikciz_settings_app_rules_smart_group_new,
        queryHintRes = R.string.dikciz_settings_app_rules_smart_group_query_hint,
    ),
    SavedSearch(
        patchKey = "savedSearches",
        listTitleRes = R.string.dikciz_settings_app_rules_saved_searches,
        addLabelRes = R.string.dikciz_settings_app_rules_saved_search_add,
        emptyRes = R.string.dikciz_settings_app_rules_saved_searches_empty,
        editTitleRes = R.string.dikciz_settings_app_rules_saved_search_edit,
        newTitleRes = R.string.dikciz_settings_app_rules_saved_search_new,
        queryHintRes = R.string.dikciz_settings_app_rules_saved_search_query_hint,
    ),
}

internal data class AppRuleSnapshot(
    val packageName: String,
    val pinKey: String,
    val pinned: Boolean,
    val tempPinExpiresAt: Long?,
    val tempPinTray: String?,
    val demotion: Double?,
    val boost: Double?,
    val excluded: Boolean,
    val dontLearn: Boolean,
    val aliases: List<String>,
    val tags: List<String>,
    val note: String?,
)

internal object DikcizAppRulesSettings {
    const val PATCH_CONTEXT = "patch"
    private val TOKEN_SPLIT = Regex("[,\\s]+")

    fun isHidden(
        frecency: DikcizFrecencyConfiguration,
        packageName: String,
    ): Boolean = packageName in frecency.hiddenPackages

    /** Visible packages from a raw Learned/frecency list, never leaking hidden/archived apps (I-8). */
    fun visibleLearnedPackages(
        entries: Iterable<String>,
        frecency: DikcizFrecencyConfiguration,
    ): List<String> = entries
        .map(::frecencyEntryPackage)
        .filter { it !in frecency.hiddenPackages }
        .distinct()

    /** Visible packages carrying rules for [section], excluding all hidden/archived apps (I-8). */
    fun visiblePackagesWithRules(
        frecency: DikcizFrecencyConfiguration,
        section: AppRuleSection = AppRuleSection.All,
    ): List<String> {
        val hidden = frecency.hiddenPackages
        val raw: Sequence<String> = when (section) {
            AppRuleSection.All -> sequence {
                yieldAll(frecency.pins.map(::frecencyEntryPackage))
                yieldAll(frecency.tempPins.map { frecencyEntryPackage(it.pin) })
                yieldAll(frecency.demotions.keys.map(::frecencyEntryPackage))
                yieldAll(frecency.boosts.keys.map(::frecencyEntryPackage))
                yieldAll(frecency.exclusions.map(::frecencyEntryPackage))
                yieldAll(frecency.dontLearn.map(::frecencyEntryPackage))
                yieldAll(frecency.aliases.values.map(::frecencyEntryPackage))
                yieldAll(frecency.tags.keys.map(::frecencyEntryPackage))
                yieldAll(frecency.notes.keys.map(::frecencyEntryPackage))
            }
            AppRuleSection.TempPins ->
                frecency.tempPins.asSequence().map { frecencyEntryPackage(it.pin) }
            AppRuleSection.Boosts ->
                frecency.boosts.keys.asSequence().map(::frecencyEntryPackage)
            AppRuleSection.Exclusions ->
                frecency.exclusions.asSequence().map(::frecencyEntryPackage)
            AppRuleSection.Aliases ->
                frecency.aliases.values.asSequence().map(::frecencyEntryPackage)
            AppRuleSection.Tags ->
                frecency.tags.keys.asSequence().map(::frecencyEntryPackage)
            AppRuleSection.Notes ->
                frecency.notes.keys.asSequence().map(::frecencyEntryPackage)
        }
        return raw.filter { it !in hidden }.distinct().sorted().toList()
    }

    /** Count displayed on Settings rows before reveal: excludes hidden/archived entries (I-8). */
    fun visibleCount(
        frecency: DikcizFrecencyConfiguration,
        section: AppRuleSection,
    ): Int {
        val hidden = frecency.hiddenPackages
        return when (section) {
            AppRuleSection.All -> visiblePackagesWithRules(frecency, AppRuleSection.All).size
            AppRuleSection.TempPins ->
                frecency.tempPins.count { frecencyEntryPackage(it.pin) !in hidden }
            AppRuleSection.Boosts ->
                frecency.boosts.keys.count { frecencyEntryPackage(it) !in hidden }
            AppRuleSection.Exclusions ->
                frecency.exclusions.count { frecencyEntryPackage(it) !in hidden }
            AppRuleSection.Aliases ->
                frecency.aliases.values.count { frecencyEntryPackage(it) !in hidden }
            AppRuleSection.Tags ->
                frecency.tags.keys.count { frecencyEntryPackage(it) !in hidden }
            AppRuleSection.Notes ->
                frecency.notes.keys.count { frecencyEntryPackage(it) !in hidden }
        }
    }

    fun snapshotFor(
        frecency: DikcizFrecencyConfiguration,
        packageName: String,
        preferredPinKey: String? = null,
    ): AppRuleSnapshot {
        val existingPin = frecency.pins.firstOrNull { frecencyEntryPackage(it) == packageName }
        val existingTempPin = frecency.tempPins.firstOrNull {
            frecencyEntryPackage(it.pin) == packageName
        }
        val pinKey = existingPin ?: existingTempPin?.pin ?: preferredPinKey ?: packageName
        val demotion = frecency.demotions.entries
            .firstOrNull { frecencyEntryPackage(it.key) == packageName }
            ?.value
        val aliases = frecency.aliases.entries
            .filter { it.value == packageName }
            .map { it.key }
            .sorted()
        return AppRuleSnapshot(
            packageName = packageName,
            pinKey = pinKey,
            pinned = existingPin != null,
            tempPinExpiresAt = existingTempPin?.expiresAtEpochMilliseconds,
            tempPinTray = existingTempPin?.tray,
            demotion = demotion,
            boost = frecency.boosts[packageName],
            excluded = frecency.exclusions.any { frecencyEntryPackage(it) == packageName },
            dontLearn = frecency.dontLearn.any { frecencyEntryPackage(it) == packageName },
            aliases = aliases,
            tags = frecency.tags[packageName].orEmpty(),
            note = frecency.notes[packageName],
        )
    }

    fun parseTokenList(raw: String): List<String> =
        raw.trim()
            .takeIf { it.isNotEmpty() }
            ?.split(TOKEN_SPLIT)
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()

    /**
     * Build the exact minimal `frecencyUpdate` patch for the diff
     * between [before] and [after]. Empty JSONObject means no change.
     */
    fun buildAppRulesPatch(
        current: DikcizFrecencyConfiguration,
        before: AppRuleSnapshot,
        after: AppRuleSnapshot,
    ): JSONObject {
        val patch = JSONObject()
        val pkg = after.packageName
        if (before.pinned != after.pinned) {
            val kept = current.pins.filterNot { frecencyEntryPackage(it) == pkg }
            val next = if (after.pinned) kept + after.pinKey else kept
            patch.put("pins", JSONArray(next))
        }
        if (before.tempPinExpiresAt != after.tempPinExpiresAt ||
            before.tempPinTray != after.tempPinTray
        ) {
            val kept = current.tempPins.filterNot { frecencyEntryPackage(it.pin) == pkg }
            val next = if (after.tempPinExpiresAt != null) {
                kept + DikcizTempPin(
                    pin = after.pinKey,
                    expiresAtEpochMilliseconds = after.tempPinExpiresAt,
                    tray = after.tempPinTray,
                )
            } else {
                kept
            }
            patch.put("tempPins", serializeTempPins(next))
        }
        if (before.demotion != after.demotion) {
            val existingKey = current.demotions.keys
                .firstOrNull { frecencyEntryPackage(it) == pkg }
                ?: pkg
            val next = LinkedHashMap(
                current.demotions.filterKeys { frecencyEntryPackage(it) != pkg },
            )
            after.demotion?.let { next[existingKey] = it }
            patch.put("demotions", serializeDoubleMap(next))
        }
        if (before.boost != after.boost) {
            val next = LinkedHashMap(current.boosts - pkg)
            after.boost?.let { next[pkg] = it }
            patch.put("boosts", serializeDoubleMap(next))
        }
        if (before.excluded != after.excluded) {
            val kept = current.exclusions.filterNot { frecencyEntryPackage(it) == pkg }
            val next = if (after.excluded) kept + pkg else kept
            patch.put("exclusions", JSONArray(next))
        }
        if (before.dontLearn != after.dontLearn) {
            val kept = normalizeDontLearnList(current.dontLearn)
                .filterNot { it == pkg }
            val next = if (after.dontLearn) kept + pkg else kept
            patch.put("dontLearn", JSONArray(next))
        }
        if (before.aliases != after.aliases) {
            val next = LinkedHashMap(current.aliases.filterValues { it != pkg })
            after.aliases.forEach { alias -> next[alias] = pkg }
            patch.put("aliases", serializeStringMap(next))
        }
        if (before.tags != after.tags) {
            val next = LinkedHashMap(current.tags - pkg)
            if (after.tags.isNotEmpty()) next[pkg] = after.tags
            patch.put("tags", serializeTagMap(next))
        }
        if (before.note != after.note) {
            val next = LinkedHashMap(current.notes - pkg)
            after.note?.let { next[pkg] = it }
            patch.put("notes", serializeStringMap(next))
        }
        return patch
    }

    fun smartGroupsPatch(groups: List<DikcizSmartGroup>): JSONObject =
        JSONObject().put(
            "smartGroups",
            JSONArray().apply {
                groups.forEach { group ->
                    put(JSONObject().put("name", group.name).put("query", group.query))
                }
            },
        )

    fun savedSearchesPatch(searches: List<DikcizSavedSearch>): JSONObject =
        JSONObject().put(
            "savedSearches",
            JSONArray().apply {
                searches.forEach { saved ->
                    put(JSONObject().put("name", saved.name).put("query", saved.query))
                }
            },
        )

    /**
     * Build the exact reverse `frecencyUpdate` patch restoring the
     * values from [before] for every key touched by [forwardPatch].
     */
    fun reversePatch(
        before: DikcizFrecencyConfiguration,
        forwardPatch: JSONObject,
    ): JSONObject {
        val beforeJson = before.toJson()
        val reverse = JSONObject()
        val keys = forwardPatch.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            when {
                key == "dontLearn" ->
                    reverse.put(key, JSONArray(normalizeDontLearnList(before.dontLearn)))
                beforeJson.has(key) ->
                    reverse.put(key, beforeJson.get(key))
                key in ARRAY_PATCH_KEYS ->
                    reverse.put(key, JSONArray())
                key in OBJECT_PATCH_KEYS ->
                    reverse.put(key, JSONObject())
                else ->
                    reverse.put(key, JSONObject.NULL)
            }
        }
        return reverse
    }

    fun validatePatch(
        current: DikcizFrecencyConfiguration,
        patch: JSONObject,
    ): Result<DikcizFrecencyConfiguration> = try {
        Result.success(DikcizFrecencyCodec.applyPatch(current, patch, PATCH_CONTEXT))
    } catch (exception: HomeConfigException) {
        Result.failure(exception)
    }

    fun summarizeAppRules(
        context: Context,
        snapshot: AppRuleSnapshot,
        section: AppRuleSection = AppRuleSection.All,
    ): String {
        when (section) {
            AppRuleSection.TempPins -> {
                val ts = snapshot.tempPinExpiresAt
                    ?.let(DikcizRankingSettings::formatTimestamp)
                    .orEmpty()
                val tray = snapshot.tempPinTray
                return if (tray != null) {
                    context.getString(R.string.dikciz_settings_app_rules_summary_temp_pin_tray, ts, tray)
                } else {
                    context.getString(R.string.dikciz_settings_app_rules_summary_temp_pin, ts)
                }
            }
            AppRuleSection.Boosts -> snapshot.boost?.let {
                return context.getString(
                    R.string.dikciz_settings_app_rules_summary_boost,
                    DikcizRankingSettings.formatNumber(it),
                )
            }
            AppRuleSection.Exclusions ->
                return context.getString(R.string.dikciz_settings_app_rules_summary_excluded)
            AppRuleSection.Aliases ->
                return snapshot.aliases.joinToString(", ")
            AppRuleSection.Tags ->
                return snapshot.tags.joinToString(", ")
            AppRuleSection.Notes ->
                return snapshot.note.orEmpty()
            AppRuleSection.All -> Unit
        }
        val parts = mutableListOf<String>()
        if (snapshot.pinned) {
            parts += context.getString(R.string.dikciz_settings_app_rules_summary_pinned)
        }
        if (snapshot.tempPinExpiresAt != null) {
            parts += context.getString(
                R.string.dikciz_settings_app_rules_summary_temp_pin,
                DikcizRankingSettings.formatTimestamp(snapshot.tempPinExpiresAt),
            )
        }
        snapshot.demotion?.let {
            parts += context.getString(
                R.string.dikciz_settings_app_rules_summary_demote,
                DikcizRankingSettings.formatNumber(it),
            )
        }
        snapshot.boost?.let {
            parts += context.getString(
                R.string.dikciz_settings_app_rules_summary_boost,
                DikcizRankingSettings.formatNumber(it),
            )
        }
        if (snapshot.excluded) {
            parts += context.getString(R.string.dikciz_settings_app_rules_summary_excluded)
        }
        if (snapshot.dontLearn) {
            parts += context.getString(R.string.dikciz_settings_app_rules_summary_dont_learn)
        }
        if (snapshot.aliases.isNotEmpty()) {
            parts += context.getString(
                R.string.dikciz_settings_app_rules_summary_aliases,
                snapshot.aliases.size,
            )
        }
        if (snapshot.tags.isNotEmpty()) {
            parts += context.getString(
                R.string.dikciz_settings_app_rules_summary_tags,
                snapshot.tags.size,
            )
        }
        if (!snapshot.note.isNullOrBlank()) {
            parts += context.getString(R.string.dikciz_settings_app_rules_summary_note)
        }
        return if (parts.isEmpty()) {
            context.getString(R.string.dikciz_settings_app_rules_summary_none)
        } else {
            parts.joinToString(" · ")
        }
    }

    private fun normalizeDontLearnList(entries: List<String>): List<String> =
        entries.map { entry ->
            if (DikcizFrecencyCodec.isValidPackage(entry)) {
                entry
            } else {
                frecencyEntryPackage(entry)
            }
        }.distinct()

    private fun serializeTempPins(entries: List<DikcizTempPin>): JSONArray =
        JSONArray().apply {
            entries.forEach { entry ->
                put(
                    JSONObject()
                        .put("pin", entry.pin)
                        .put("expiresAtEpochMilliseconds", entry.expiresAtEpochMilliseconds)
                        .apply { entry.tray?.let { put("tray", it) } },
                )
            }
        }

    private fun serializeDoubleMap(map: Map<String, Double>): JSONObject =
        JSONObject().apply {
            map.entries.sortedBy { it.key }.forEach { (k, v) -> put(k, v) }
        }

    private fun serializeStringMap(map: Map<String, String>): JSONObject =
        JSONObject().apply {
            map.entries.sortedBy { it.key }.forEach { (k, v) -> put(k, v) }
        }

    private fun serializeTagMap(map: Map<String, List<String>>): JSONObject =
        JSONObject().apply {
            map.entries.sortedBy { it.key }.forEach { (k, v) -> put(k, JSONArray(v)) }
        }

    private val ARRAY_PATCH_KEYS = setOf(
        "pins", "tempPins", "exclusions", "dontLearn", "smartGroups", "savedSearches",
    )
    private val OBJECT_PATCH_KEYS = setOf(
        "demotions", "boosts", "aliases", "tags", "notes",
    )
}

/**
 * Validate and persist an App rules patch through the exact
 * [DikcizFrecencyCodec.applyPatch] path used by `frecencyUpdate`,
 * prune graph & query memory via [syncGraphWiring], refresh
 * launcher surfaces, and offer immediate Undo.
 */
internal fun DikcizHomeActivity.applyAppRulesPatch(
    patch: JSONObject,
    undoMessage: CharSequence? = null,
    onApplied: () -> Unit = {},
    onUndone: () -> Unit = {},
): Result<DikcizFrecencyConfiguration> {
    val before = homeConfiguration?.frecency
        ?: return Result.failure(HomeConfigException(getString(R.string.dikciz_config_update_failed)))
    val preview = DikcizAppRulesSettings.validatePatch(before, patch)
    if (preview.isFailure) return preview
    var saved: DikcizFrecencyConfiguration? = null
    var failure: HomeConfigException? = null
    val ok = updateConfiguration { config ->
        try {
            val next = DikcizFrecencyCodec.applyPatch(
                config.frecency,
                patch,
                DikcizAppRulesSettings.PATCH_CONTEXT,
            )
            saved = next
            config.copy(frecency = next)
        } catch (exception: HomeConfigException) {
            failure = exception
            throw exception
        }
    }
    failure?.let { return Result.failure(it) }
    val updated = saved
    if (!ok || updated == null) {
        return Result.failure(HomeConfigException(getString(R.string.dikciz_config_update_failed)))
    }
    syncGraphWiring()
    pushDrawerSearchInputs()
    if (appDrawerInitialized()) {
        drawerHost.onFrecencyUpdated()
    }
    configureLauncherControl()
    refreshDock(userInitiated = true)
    settingsHostHolder?.refreshIfOpen()
    onApplied()
    if (!undoMessage.isNullOrBlank()) {
        val reverse = DikcizAppRulesSettings.reversePatch(before, patch)
        DikcizMessages.showUndo(this, undoMessage) {
            if (applyAppRulesPatch(reverse, undoMessage = null).isSuccess) {
                onUndone()
            }
        }
    }
    return Result.success(updated)
}

/** List of visible apps matching [section], with Add app rule button. */
internal fun DikcizHomeActivity.showAppRulesListSheet(section: AppRuleSection) {
    val host = overlayHostOrNull() ?: return
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }
    val hPad = uiDp(UiSize.SCREEN_MARGIN_DP)
    val iconPx = uiDp(UiSize.ICON_LIST_DP)
    var listDismissed = false

    fun renderList() {
        if (listDismissed) return
        column.removeAllViews()
        val frecency = homeConfiguration?.frecency ?: return
        val launchable = launchableApps().associateBy { it.component.packageName }
        val packages = DikcizAppRulesSettings.visiblePackagesWithRules(frecency, section)
            .sortedBy { pkg -> (launchable[pkg]?.label ?: pkg).lowercase() }
        if (packages.isEmpty()) {
            column.addView(
                UiState(this).configure(
                    icon = UiIcon.Tune,
                    sentence = getString(R.string.dikciz_settings_app_rules_empty),
                ),
            )
        } else {
            packages.forEach { pkg ->
                val app = launchable[pkg]
                val label = app?.label ?: pkg
                val snapshot = DikcizAppRulesSettings.snapshotFor(
                    frecency = frecency,
                    packageName = pkg,
                    preferredPinKey = app?.serializedTargetKey,
                )
                val summary = DikcizAppRulesSettings.summarizeAppRules(this, snapshot, section)
                column.addView(
                    UiRow(this).configure(
                        title = label,
                        subtitle = summary,
                        iconDrawable = appIconCache.packageIcon(pkg, iconPx),
                        iconSizeDp = UiSize.ICON_LIST_DP,
                        trailing = UiRowTrailing.Arrow,
                        onClick = {
                            showAppRuleEditorSheet(
                                packageName = pkg,
                                isHiddenReveal = false,
                                onSaved = { renderList() },
                                onUndone = { renderList() },
                            )
                        },
                    ),
                )
            }
        }
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(hPad, uiDp(UiSize.spacingDp[2]), hPad, uiDp(UiSize.spacingDp[1]))
            addView(
                UiButton.create(
                    this@showAppRulesListSheet,
                    getString(R.string.dikciz_settings_app_rules_add_app),
                    UiButtonKind.Filled,
                ) {
                    showVisibleAppPickerSheet { chosenPkg ->
                        showAppRuleEditorSheet(
                            packageName = chosenPkg,
                            isHiddenReveal = false,
                            onSaved = { renderList() },
                            onUndone = { renderList() },
                        )
                    }
                },
            )
        }
        column.addView(footer)
    }

    renderList()
    UiSheet.show(
        host = host,
        title = getString(section.titleRes),
        content = column,
        onDismiss = {
            listDismissed = true
            publishAutomationUIRendered()
        },
    )
}

/** Pick any installed visible app (never lists hidden or archived apps, I-8). */
internal fun DikcizHomeActivity.showVisibleAppPickerSheet(
    onPicked: (String) -> Unit,
) {
    val host = overlayHostOrNull() ?: return
    val frecency = homeConfiguration?.frecency ?: return
    val visibleApps = launchableApps()
        .filter { it.component.packageName !in frecency.hiddenPackages }
        .distinctBy { it.component.packageName }
        .sortedBy { it.label.lowercase() }
    var sheetEntry: UiOverlayHost.Entry? = null
    val iconPx = uiDp(UiSize.ICON_LIST_DP)
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }
    if (visibleApps.isEmpty()) {
        column.addView(
            UiState(this).configure(
                icon = UiIcon.Apps,
                sentence = getString(R.string.dikciz_settings_app_rules_no_apps),
            ),
        )
    } else {
        visibleApps.forEach { app ->
            val pkg = app.component.packageName
            column.addView(
                UiRow(this).configure(
                    title = app.label,
                    subtitle = pkg,
                    iconDrawable = appIconCache.packageIcon(pkg, iconPx),
                    iconSizeDp = UiSize.ICON_LIST_DP,
                    trailing = UiRowTrailing.Arrow,
                    onClick = {
                        sheetEntry?.let { host.dismiss(it) }
                        onPicked(pkg)
                    },
                ),
            )
        }
    }
    sheetEntry = UiSheet.show(
        host = host,
        title = getString(R.string.dikciz_settings_app_rules_pick_app),
        content = column,
        onDismiss = { publishAutomationUIRendered() },
    )
}

/**
 * Per-app rule editor sheet: edits pin, temporary pin with expiry/tray,
 * demote, boost, exclude, don't learn, aliases, tags and note in one
 * validated, undoable `frecencyUpdate`-equivalent patch.
 *
 * When [isHiddenReveal] is true (opened from the existing Hidden apps
 * reveal), presented inside [showActiveDialog] so whole-dialog hidden
 * screenshot masking and accessibility redaction apply automatically.
 */
internal fun DikcizHomeActivity.showAppRuleEditorSheet(
    packageName: String,
    isHiddenReveal: Boolean = false,
    onSaved: () -> Unit = {},
    onUndone: () -> Unit = {},
) {
    val frecency = homeConfiguration?.frecency ?: return
    if (!isHiddenReveal && DikcizAppRulesSettings.isHidden(frecency, packageName)) {
        return
    }
    val app = launchableApps().firstOrNull { it.component.packageName == packageName }
    val label = app?.label ?: packageName
    val before = DikcizAppRulesSettings.snapshotFor(
        frecency = frecency,
        packageName = packageName,
        preferredPinKey = app?.serializedTargetKey,
    )

    var dismissOnCancel: () -> Unit = {}
    var dismissOnSave: () -> Unit = {}
    val editorView = buildAppRuleEditorView(
        label = label,
        before = before,
        isHiddenReveal = isHiddenReveal,
        onCancel = { dismissOnCancel() },
        onSaveSuccess = {
            dismissOnSave()
            onSaved()
        },
        onUndone = onUndone,
    )

    if (isHiddenReveal) {
        val dialog = settingsPage(
            getString(R.string.dikciz_settings_app_rules_editor_title, label),
            editorView,
        )
        // Cancel (and no-op Save) returns to Hidden apps via popSettingsBack();
        // Save dismisses the dialog stack so the generic inline Undo message
        // renders visibly in overlayHost without being covered by Hidden apps.
        dismissOnCancel = { dialog.cancel() }
        dismissOnSave = { dialog.dismiss() }
        showActiveDialog(
            dialog,
            hiddenPackage = packageName,
            settingsBack = SettingsBack.To { showHiddenAppsDialog(SettingsBack.Keep) },
        ) {
            publishAutomationUIRendered()
        }
        return
    }

    val host = overlayHostOrNull() ?: return
    var sheetEntry: UiOverlayHost.Entry? = null
    val dismissSheet = {
        sheetEntry?.let { host.dismiss(it) }
        Unit
    }
    dismissOnCancel = dismissSheet
    dismissOnSave = dismissSheet
    sheetEntry = UiSheet.show(
        host = host,
        title = getString(R.string.dikciz_settings_app_rules_editor_title, label),
        content = editorView,
        onDismiss = { publishAutomationUIRendered() },
    )
}

// detekt: single cohesive form binding all 9 per-app rules into one validated patch
@Suppress("LongMethod")
private fun DikcizHomeActivity.buildAppRuleEditorView(
    label: String,
    before: AppRuleSnapshot,
    isHiddenReveal: Boolean,
    onCancel: () -> Unit,
    onSaveSuccess: () -> Unit,
    onUndone: () -> Unit,
): LinearLayout {
    val hPad = uiDp(UiSize.SCREEN_MARGIN_DP)
    val vGap = uiDp(UiSize.spacingDp[2])
    var pinnedState = before.pinned
    var excludedState = before.excluded
    var dontLearnState = before.dontLearn

    val root = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }
    root.addView(
        UiRow(this).configure(
            title = getString(R.string.dikciz_settings_app_rules_field_pin),
            subtitle = getString(R.string.dikciz_settings_app_rules_field_pin_subtitle),
            trailing = UiRowTrailing.Switch,
            switchChecked = pinnedState,
            onSwitchChanged = { pinnedState = it },
        ),
    )
    root.addView(
        UiRow(this).configure(
            title = getString(R.string.dikciz_settings_app_rules_field_exclude),
            subtitle = getString(R.string.dikciz_settings_app_rules_field_exclude_subtitle),
            trailing = UiRowTrailing.Switch,
            switchChecked = excludedState,
            onSwitchChanged = { excludedState = it },
        ),
    )
    root.addView(
        UiRow(this).configure(
            title = getString(R.string.dikciz_settings_app_rules_field_dont_learn),
            subtitle = getString(R.string.dikciz_settings_app_rules_field_dont_learn_subtitle),
            trailing = UiRowTrailing.Switch,
            switchChecked = dontLearnState,
            onSwitchChanged = { dontLearnState = it },
        ),
    )

    val fieldsWrap = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(hPad, uiDp(UiSize.spacingDp[1]), hPad, uiDp(UiSize.spacingDp[1]))
    }

    fun addField(field: UiField) {
        fieldsWrap.addView(
            field,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = vGap },
        )
    }

    val initialTempPinExpiryText =
        before.tempPinExpiresAt?.let(DikcizRankingSettings::formatTimestamp).orEmpty()
    val tempPinExpiryField = UiField(this).configure(
        label = getString(R.string.dikciz_settings_app_rules_field_temp_pin_expiry),
        value = initialTempPinExpiryText,
        hint = getString(R.string.dikciz_settings_ranking_freeze_hint),
        inputType = InputType.TYPE_CLASS_TEXT,
    )
    val tempPinTrayField = UiField(this).configure(
        label = getString(R.string.dikciz_settings_app_rules_field_temp_pin_tray),
        value = before.tempPinTray.orEmpty(),
        hint = getString(R.string.dikciz_settings_app_rules_field_temp_pin_tray_hint),
        inputType = InputType.TYPE_CLASS_TEXT,
    )
    val demoteField = UiField(this).configure(
        label = getString(R.string.dikciz_settings_app_rules_field_demote),
        value = before.demotion?.let(DikcizRankingSettings::formatNumber).orEmpty(),
        hint = getString(R.string.dikciz_settings_app_rules_field_demote_hint),
        inputType = DECIMAL_INPUT_TYPE,
    )
    val boostField = UiField(this).configure(
        label = getString(R.string.dikciz_settings_app_rules_field_boost),
        value = before.boost?.let(DikcizRankingSettings::formatNumber).orEmpty(),
        hint = getString(
            R.string.dikciz_settings_app_rules_field_boost_hint,
            DikcizRankingSettings.formatNumber(DikcizFrecencyConfiguration.MAXIMUM_BOOST),
        ),
        inputType = DECIMAL_INPUT_TYPE,
    )
    val aliasesField = UiField(this).configure(
        label = getString(R.string.dikciz_settings_app_rules_field_aliases),
        value = before.aliases.joinToString(", "),
        hint = getString(R.string.dikciz_settings_app_rules_field_aliases_hint),
        inputType = InputType.TYPE_CLASS_TEXT,
    )
    val tagsField = UiField(this).configure(
        label = getString(R.string.dikciz_settings_app_rules_field_tags),
        value = before.tags.joinToString(", "),
        hint = getString(R.string.dikciz_settings_app_rules_field_tags_hint),
        inputType = InputType.TYPE_CLASS_TEXT,
    )
    val noteField = UiField(this).configure(
        label = getString(R.string.dikciz_settings_app_rules_field_note),
        value = before.note.orEmpty(),
        hint = getString(R.string.dikciz_settings_app_rules_field_note_hint),
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE,
    )

    val allFields = listOf(
        tempPinExpiryField, tempPinTrayField, demoteField, boostField,
        aliasesField, tagsField, noteField,
    )
    allFields.forEach(::addField)

    val generalError = TextView(this).apply {
        applyUiType(UiTypeRole.Body, color = UiTheme.current.error)
        maxLines = Int.MAX_VALUE
        ellipsize = null
        visibility = View.GONE
    }
    fieldsWrap.addView(
        generalError,
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = vGap },
    )

    val actions = UiDialogActionRow(this).apply {
        setPadding(0, uiDp(UiSize.spacingDp[1]), 0, 0)
    }
    actions.addAction(
        UiButton.create(
            this,
            getString(R.string.dikciz_dialog_cancel),
            UiButtonKind.Text,
        ) { onCancel() },
        dismisses = true,
    )
    actions.addAction(
        UiButton.create(
            this,
            getString(R.string.dikciz_settings_save),
            UiButtonKind.Filled,
        ) {
            allFields.forEach { it.setError(null) }
            generalError.visibility = View.GONE
            val current = homeConfiguration?.frecency ?: return@create

            val expiryRaw = tempPinExpiryField.input.text.toString().trim()
            val trayRaw = tempPinTrayField.input.text.toString().trim()
            val expiryMs = when {
                expiryRaw.isEmpty() -> {
                    if (trayRaw.isNotEmpty()) {
                        tempPinExpiryField.setError(
                            getString(R.string.dikciz_settings_app_rules_temp_pin_needs_expiry),
                        )
                        return@create
                    }
                    null
                }
                before.tempPinExpiresAt != null && expiryRaw == initialTempPinExpiryText -> {
                    before.tempPinExpiresAt
                }
                else -> {
                    DikcizRankingSettings.parseTimestamp(expiryRaw) ?: run {
                        tempPinExpiryField.setError(
                            getString(R.string.dikciz_settings_ranking_freeze_invalid_time),
                        )
                        return@create
                    }
                }
            }
            val trayValue = if (expiryMs != null && trayRaw.isNotEmpty()) trayRaw else null

            val demoteRaw = demoteField.input.text.toString().trim()
            val demoteValue = if (demoteRaw.isEmpty()) {
                null
            } else {
                parseAppRuleDouble(demoteRaw) ?: run {
                    demoteField.setError(getString(R.string.dikciz_settings_ranking_invalid_number))
                    return@create
                }
            }

            val boostRaw = boostField.input.text.toString().trim()
            val boostValue = if (boostRaw.isEmpty()) {
                null
            } else {
                parseAppRuleDouble(boostRaw) ?: run {
                    boostField.setError(getString(R.string.dikciz_settings_ranking_invalid_number))
                    return@create
                }
            }

            val aliases = DikcizAppRulesSettings.parseTokenList(aliasesField.input.text.toString())
            val tags = DikcizAppRulesSettings.parseTokenList(tagsField.input.text.toString())
            val noteRaw = noteField.input.text.toString()
            val noteValue = noteRaw.ifEmpty { null }

            val after = AppRuleSnapshot(
                packageName = before.packageName,
                pinKey = before.pinKey,
                pinned = pinnedState,
                tempPinExpiresAt = expiryMs,
                tempPinTray = trayValue,
                demotion = demoteValue,
                boost = boostValue,
                excluded = excludedState,
                dontLearn = dontLearnState,
                aliases = aliases,
                tags = tags,
                note = noteValue,
            )
            // Stale-editor guard: another writer (MCP, another
            // sheet) may have changed this app since the editor
            // opened. Refuse rather than clobber that edit with
            // the snapshot this editor started from.
            if (DikcizAppRulesSettings.snapshotFor(current, before.packageName, before.pinKey) != before) {
                generalError.text = getString(R.string.dikciz_settings_app_rules_changed_since_opened)
                generalError.contentDescription = generalError.text
                generalError.visibility = View.VISIBLE
                return@create
            }
            val patch = DikcizAppRulesSettings.buildAppRulesPatch(current, before, after)
            if (patch.length() == 0) {
                onCancel()
                return@create
            }
            val hideLabelInMessage =
                isHiddenReveal || DikcizAppRulesSettings.isHidden(current, before.packageName)
            val undoMessage = if (hideLabelInMessage) {
                getString(R.string.dikciz_settings_app_rules_saved_generic)
            } else {
                getString(R.string.dikciz_settings_app_rules_saved, label)
            }
            val error = applyAppRulesPatch(
                patch = patch,
                undoMessage = undoMessage,
                onApplied = onSaveSuccess,
                onUndone = onUndone,
            ).exceptionOrNull()?.message
            if (error != null) {
                assignAppRuleError(
                    error = error,
                    tempPinField = tempPinExpiryField,
                    demoteField = demoteField,
                    boostField = boostField,
                    aliasesField = aliasesField,
                    tagsField = tagsField,
                    noteField = noteField,
                    generalError = generalError,
                )
            }
        },
        dismisses = false,
    )
    fieldsWrap.addView(
        actions,
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ),
    )
    root.addView(fieldsWrap)
    return root
}

// detekt: routes codec error string to the matching field view
@Suppress("LongParameterList")
private fun assignAppRuleError(
    error: String,
    tempPinField: UiField,
    demoteField: UiField,
    boostField: UiField,
    aliasesField: UiField,
    tagsField: UiField,
    noteField: UiField,
    generalError: TextView,
) {
    when {
        "tempPins" in error -> tempPinField.setError(error)
        "demotions" in error -> demoteField.setError(error)
        "boosts" in error -> boostField.setError(error)
        "aliases" in error -> aliasesField.setError(error)
        "tags" in error -> tagsField.setError(error)
        "notes" in error -> noteField.setError(error)
        else -> {
            generalError.text = error
            generalError.contentDescription = error
            generalError.visibility = View.VISIBLE
        }
    }
}

internal fun DikcizHomeActivity.showSmartGroupsSheet() =
    showNamedQueryListSheet(NamedQueryKind.SmartGroup)

internal fun DikcizHomeActivity.showSavedSearchesSheet() =
    showNamedQueryListSheet(NamedQueryKind.SavedSearch)

private fun DikcizHomeActivity.showNamedQueryListSheet(kind: NamedQueryKind) {
    val host = overlayHostOrNull() ?: return
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }
    val hPad = uiDp(UiSize.SCREEN_MARGIN_DP)
    var listDismissed = false

    fun readItems(): List<Pair<String, String>> {
        val frecency = homeConfiguration?.frecency ?: return emptyList()
        return when (kind) {
            NamedQueryKind.SmartGroup -> frecency.smartGroups.map { it.name to it.query }
            NamedQueryKind.SavedSearch -> frecency.savedSearches.map { it.name to it.query }
        }
    }

    fun renderList() {
        if (listDismissed) return
        column.removeAllViews()
        val items = readItems()
        if (items.isEmpty()) {
            column.addView(
                UiState(this).configure(
                    icon = UiIcon.Search,
                    sentence = getString(kind.emptyRes),
                ),
            )
        } else {
            items.forEachIndexed { index, (name, query) ->
                column.addView(
                    UiRow(this).configure(
                        title = name,
                        subtitle = query,
                        trailing = UiRowTrailing.Arrow,
                        onClick = {
                            showNamedQueryEditorSheet(
                                kind = kind,
                                existingIndex = index,
                                onSaved = { renderList() },
                                onUndone = { renderList() },
                            )
                        },
                    ),
                )
            }
        }
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(hPad, uiDp(UiSize.spacingDp[2]), hPad, uiDp(UiSize.spacingDp[1]))
            addView(
                UiButton.create(
                    this@showNamedQueryListSheet,
                    getString(kind.addLabelRes),
                    UiButtonKind.Filled,
                ) {
                    showNamedQueryEditorSheet(
                        kind = kind,
                        existingIndex = null,
                        onSaved = { renderList() },
                        onUndone = { renderList() },
                    )
                },
            )
        }
        column.addView(footer)
    }

    renderList()
    UiSheet.show(
        host = host,
        title = getString(kind.listTitleRes),
        content = column,
        onDismiss = {
            listDismissed = true
            publishAutomationUIRendered()
        },
    )
}

private fun DikcizHomeActivity.showNamedQueryEditorSheet(
    kind: NamedQueryKind,
    existingIndex: Int?,
    onSaved: () -> Unit,
    onUndone: () -> Unit,
) {
    val host = overlayHostOrNull() ?: return
    val frecency = homeConfiguration?.frecency ?: return
    val currentItems: List<Pair<String, String>> = when (kind) {
        NamedQueryKind.SmartGroup -> frecency.smartGroups.map { it.name to it.query }
        NamedQueryKind.SavedSearch -> frecency.savedSearches.map { it.name to it.query }
    }
    val existing = existingIndex?.let { currentItems.getOrNull(it) }
    var sheetEntry: UiOverlayHost.Entry? = null
    val hPad = uiDp(UiSize.SCREEN_MARGIN_DP)
    val vGap = uiDp(UiSize.spacingDp[2])

    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(hPad, uiDp(UiSize.spacingDp[1]), hPad, uiDp(UiSize.spacingDp[1]))
    }
    val nameField = UiField(this).configure(
        label = getString(R.string.dikciz_settings_app_rules_query_name),
        value = existing?.first.orEmpty(),
        hint = getString(R.string.dikciz_settings_app_rules_query_name_hint),
        inputType = InputType.TYPE_CLASS_TEXT,
    )
    val queryField = UiField(this).configure(
        label = getString(R.string.dikciz_settings_app_rules_query_text),
        value = existing?.second.orEmpty(),
        hint = getString(kind.queryHintRes),
        inputType = InputType.TYPE_CLASS_TEXT,
    )
    column.addView(
        nameField,
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = vGap },
    )
    column.addView(
        queryField,
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ),
    )

    fun buildNamedPatch(items: List<Pair<String, String>>): JSONObject = when (kind) {
        NamedQueryKind.SmartGroup ->
            DikcizAppRulesSettings.smartGroupsPatch(
                items.map { DikcizSmartGroup(it.first, it.second) },
            )
        NamedQueryKind.SavedSearch ->
            DikcizAppRulesSettings.savedSearchesPatch(
                items.map { DikcizSavedSearch(it.first, it.second) },
            )
    }

    val actions = UiDialogActionRow(this).apply {
        setPadding(0, uiDp(UiSize.spacingDp[3]), 0, 0)
    }
    if (existingIndex != null && existing != null) {
        actions.addAction(
            UiButton.create(
                this,
                getString(R.string.dikciz_settings_app_rules_delete),
                UiButtonKind.Text,
            ) {
                val latest = homeConfiguration?.frecency ?: return@create
                val list = when (kind) {
                    NamedQueryKind.SmartGroup -> latest.smartGroups.map { it.name to it.query }
                    NamedQueryKind.SavedSearch -> latest.savedSearches.map { it.name to it.query }
                }.toMutableList()
                val at = list.indexOf(existing)
                if (at < 0) {
                    nameField.setError(getString(R.string.dikciz_settings_app_rules_changed_since_opened))
                    return@create
                }
                val removed = list.removeAt(at)
                val error = applyAppRulesPatch(
                    patch = buildNamedPatch(list),
                    undoMessage = getString(R.string.dikciz_settings_app_rules_deleted, removed.first),
                    onApplied = {
                        sheetEntry?.let { host.dismiss(it) }
                        onSaved()
                    },
                    onUndone = onUndone,
                ).exceptionOrNull()?.message
                if (error != null) {
                    nameField.setError(error)
                }
            },
            dismisses = false,
        )
    }
    actions.addAction(
        UiButton.create(
            this,
            getString(R.string.dikciz_dialog_cancel),
            UiButtonKind.Text,
        ) { sheetEntry?.let { host.dismiss(it) } },
        dismisses = true,
    )
    actions.addAction(
        UiButton.create(
            this,
            getString(R.string.dikciz_settings_save),
            UiButtonKind.Filled,
        ) {
            nameField.setError(null)
            queryField.setError(null)
            val name = nameField.input.text.toString().trim()
            val query = queryField.input.text.toString().trim()
            val latest = homeConfiguration?.frecency ?: return@create
            val list = when (kind) {
                NamedQueryKind.SmartGroup -> latest.smartGroups.map { it.name to it.query }
                NamedQueryKind.SavedSearch -> latest.savedSearches.map { it.name to it.query }
            }.toMutableList()
            if (existing != null) {
                val at = list.indexOf(existing)
                if (at < 0) {
                    nameField.setError(getString(R.string.dikciz_settings_app_rules_changed_since_opened))
                    return@create
                }
                list[at] = name to query
            } else {
                list += name to query
            }
            val error = applyAppRulesPatch(
                patch = buildNamedPatch(list),
                undoMessage = getString(R.string.dikciz_settings_app_rules_saved, name),
                onApplied = {
                    sheetEntry?.let { host.dismiss(it) }
                    onSaved()
                },
                onUndone = onUndone,
            ).exceptionOrNull()?.message
            if (error != null) {
                if (query.isEmpty()) {
                    queryField.setError(error)
                } else {
                    nameField.setError(error)
                }
            }
        },
        dismisses = false,
    )
    column.addView(
        actions,
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ),
    )

    sheetEntry = UiSheet.show(
        host = host,
        title = getString(if (existing != null) kind.editTitleRes else kind.newTitleRes),
        content = column,
        onDismiss = { publishAutomationUIRendered() },
    )
}

private fun parseAppRuleDouble(raw: String): Double? =
    raw.trim().toDoubleOrNull()?.takeIf { it.isFinite() }

private const val DECIMAL_INPUT_TYPE =
    InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or
        InputType.TYPE_NUMBER_FLAG_SIGNED
