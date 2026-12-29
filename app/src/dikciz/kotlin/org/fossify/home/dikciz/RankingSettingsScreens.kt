package org.fossify.home.dikciz

import android.content.Context
import android.text.InputType
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.StringRes
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiButton
import org.fossify.home.dikciz.ui.UiButtonKind
import org.fossify.home.dikciz.ui.UiField
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.overlay.UiDialog
import org.fossify.home.dikciz.ui.overlay.UiDialogActionRow
import org.fossify.home.dikciz.ui.overlay.UiOverlayHost
import org.fossify.home.dikciz.ui.overlay.UiSheet
import org.fossify.home.dikciz.ui.uiDp
import org.json.JSONObject

/**
 * Ranking page in Settings (D29-13): preset, weights, decay half-life,
 * history window, hysteresis margin, daily churn budget, ranking freeze,
 * and reset to defaults. Every edit builds the same patch shape as
 * `frecencyUpdate` and validates/saves through [DikcizFrecencyCodec.applyPatch]
 * with zero duplicated bounds.
 */
internal enum class RankingWeightField(
    val patchKey: String,
    @StringRes val titleRes: Int,
) {
    Launch("frequency", R.string.dikciz_settings_ranking_weight_launch),
    Foreground("foreground", R.string.dikciz_settings_ranking_weight_foreground),
    Recency("recency", R.string.dikciz_settings_ranking_weight_recency),
    Search("search", R.string.dikciz_settings_ranking_weight_search),
    Notification(
        "notification",
        R.string.dikciz_settings_ranking_weight_notification,
    ),
    Burst("burst", R.string.dikciz_settings_ranking_weight_burst),
    ;

    fun read(weights: DikcizFrecencyWeights): Double = when (this) {
        Launch -> weights.frequency
        Foreground -> weights.foreground
        Recency -> weights.recency
        Search -> weights.search
        Notification -> weights.notification
        Burst -> weights.burst
    }
}

internal object DikcizRankingSettings {
    const val PATCH_CONTEXT = "patch"
    private val TIMESTAMP_FORMAT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun formatNumber(value: Double): String {
        if (!value.isFinite()) return value.toString()
        if (value == 0.0) return "0"
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
    }

    fun formatTimestamp(
        epochMilliseconds: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String = TIMESTAMP_FORMAT.format(
        Instant.ofEpochMilli(epochMilliseconds).atZone(zone),
    )

    fun parseTimestamp(
        raw: String,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        text.toLongOrNull()?.takeIf { it > 0L }?.let { return it }
        runCatching {
            LocalDateTime.parse(text, TIMESTAMP_FORMAT)
                .atZone(zone).toInstant().toEpochMilli()
        }.getOrNull()?.let { return it }
        runCatching {
            LocalDateTime.parse(text, DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                .atZone(zone).toInstant().toEpochMilli()
        }.getOrNull()?.let { return it }
        runCatching {
            Instant.parse(text).toEpochMilli()
        }.getOrNull()?.let { return it }
        return try {
            LocalDate.parse(text, DateTimeFormatter.ISO_LOCAL_DATE)
                .atStartOfDay(zone).toInstant().toEpochMilli()
            // detekt: unparseable freeze date reads as no date
        } catch (_: DateTimeParseException) {
            null
        }
    }

    fun presetPatch(preset: DikcizFrecencyPreset): JSONObject =
        JSONObject().put("preset", preset.persistedValue)

    fun weightPatch(field: RankingWeightField, value: Double): JSONObject =
        JSONObject().put("weights", JSONObject().put(field.patchKey, value))

    fun halfLifePatch(days: Double): JSONObject =
        JSONObject().put("halfLifeDays", days)

    fun windowPatch(days: Int): JSONObject =
        JSONObject().put("windowDays", days)

    fun hysteresisPatch(margin: Double?): JSONObject =
        JSONObject().put("hysteresisMargin", margin ?: JSONObject.NULL)

    fun churnPatch(budget: Int?): JSONObject =
        JSONObject().put("churnBudgetPerDay", budget ?: JSONObject.NULL)

    fun freezeWindowPatch(
        startEpochMilliseconds: Long?,
        untilEpochMilliseconds: Long?,
    ): JSONObject = JSONObject()
        .put("freezeStartedAtEpochMilliseconds", startEpochMilliseconds ?: JSONObject.NULL)
        .put("freezeUntilEpochMilliseconds", untilEpochMilliseconds ?: JSONObject.NULL)

    fun freezeLabelPatch(label: String?): JSONObject =
        JSONObject().put("freezeLabel", label ?: JSONObject.NULL)

    fun resetPatch(): JSONObject {
        val defaults = DikcizFrecencyConfiguration()
        val w = defaults.weights
        return JSONObject()
            .put("preset", defaults.preset.persistedValue)
            .put(
                "weights",
                JSONObject()
                    .put("frequency", w.frequency)
                    .put("recency", w.recency)
                    .put("foreground", w.foreground)
                    .put("search", w.search)
                    .put("notification", w.notification)
                    .put("burst", w.burst),
            )
            .put("halfLifeDays", defaults.halfLifeDays)
            .put("windowDays", defaults.windowDays)
            .put("hysteresisMargin", JSONObject.NULL)
            .put("churnBudgetPerDay", JSONObject.NULL)
            .put("freezeStartedAtEpochMilliseconds", JSONObject.NULL)
            .put("freezeUntilEpochMilliseconds", JSONObject.NULL)
            .put("freezeLabel", JSONObject.NULL)
    }

    fun validatePatch(
        current: DikcizFrecencyConfiguration,
        patch: JSONObject,
    ): Result<DikcizFrecencyConfiguration> = try {
        Result.success(DikcizFrecencyCodec.applyPatch(current, patch, PATCH_CONTEXT))
    } catch (exception: HomeConfigException) {
        Result.failure(exception)
    }

    fun presetLabel(context: Context, preset: DikcizFrecencyPreset): String =
        context.getString(
            when (preset) {
                DikcizFrecencyPreset.Balanced -> R.string.dikciz_settings_ranking_preset_balanced
                DikcizFrecencyPreset.Stable -> R.string.dikciz_settings_ranking_preset_stable
                DikcizFrecencyPreset.Reactive -> R.string.dikciz_settings_ranking_preset_reactive
                DikcizFrecencyPreset.Project -> R.string.dikciz_settings_ranking_preset_project
            },
        )

    fun presetOptionLabel(context: Context, preset: DikcizFrecencyPreset): String =
        context.getString(
            when (preset) {
                DikcizFrecencyPreset.Balanced -> R.string.dikciz_settings_ranking_preset_balanced_desc
                DikcizFrecencyPreset.Stable -> R.string.dikciz_settings_ranking_preset_stable_desc
                DikcizFrecencyPreset.Reactive -> R.string.dikciz_settings_ranking_preset_reactive_desc
                DikcizFrecencyPreset.Project -> R.string.dikciz_settings_ranking_preset_project_desc
            },
        )
}

internal fun DikcizHomeActivity.applyRankingPatch(
    patch: JSONObject,
): Result<DikcizFrecencyConfiguration> {
    val current = homeConfiguration?.frecency
        ?: return Result.failure(HomeConfigException(getString(R.string.dikciz_config_update_failed)))
    val preview = DikcizRankingSettings.validatePatch(current, patch)
    if (preview.isFailure) return preview
    var saved: DikcizFrecencyConfiguration? = null
    var failure: HomeConfigException? = null
    val ok = updateConfiguration { config ->
        try {
            val next = DikcizFrecencyCodec.applyPatch(
                config.frecency,
                patch,
                DikcizRankingSettings.PATCH_CONTEXT,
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
    pushDrawerSearchInputs()
    refreshDock(userInitiated = true)
    settingsHostHolder?.refreshIfOpen()
    return Result.success(updated)
}

internal fun DikcizHomeActivity.showRankingPresetPicker(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    val current = homeConfiguration?.frecency?.preset ?: DikcizFrecencyPreset.Balanced
    val options = listOf(
        DikcizFrecencyPreset.Balanced,
        DikcizFrecencyPreset.Stable,
        DikcizFrecencyPreset.Reactive,
        DikcizFrecencyPreset.Project,
    ).map { it to DikcizRankingSettings.presetOptionLabel(this, it) }
    showKitChoiceSheet(
        title = getString(R.string.dikciz_settings_ranking_preset),
        options = options,
        current = current,
        settingsBack = settingsBack,
    ) { choice ->
        applyRankingPatch(DikcizRankingSettings.presetPatch(choice))
    }
}

internal fun DikcizHomeActivity.showRankingWeightSheet(field: RankingWeightField) {
    val frecency = homeConfiguration?.frecency ?: return
    val currentValue = field.read(frecency.weights)
    val hint = getString(
        R.string.dikciz_settings_ranking_range_hint,
        DikcizRankingSettings.formatNumber(0.0),
        DikcizRankingSettings.formatNumber(DikcizFrecencyConfiguration.MAXIMUM_WEIGHT),
    )
    showRankingSingleFieldSheet(
        title = getString(field.titleRes),
        label = getString(field.titleRes),
        initialValue = DikcizRankingSettings.formatNumber(currentValue),
        hint = hint,
        note = null,
        inputType = DECIMAL_INPUT_TYPE,
        clearLabel = null,
        onClear = null,
        onSave = { raw ->
            val parsed = parseFiniteDouble(raw)
                ?: return@showRankingSingleFieldSheet getString(
                    R.string.dikciz_settings_ranking_invalid_number,
                )
            applyRankingPatch(DikcizRankingSettings.weightPatch(field, parsed))
                .exceptionOrNull()?.message
        },
    )
}

internal fun DikcizHomeActivity.showRankingHalfLifeSheet() {
    val frecency = homeConfiguration?.frecency ?: return
    val hint = getString(
        R.string.dikciz_settings_ranking_days_range_hint,
        DikcizRankingSettings.formatNumber(DikcizFrecencyConfiguration.MINIMUM_HALF_LIFE_DAYS),
        DikcizRankingSettings.formatNumber(DikcizFrecencyConfiguration.MAXIMUM_HALF_LIFE_DAYS),
    )
    showRankingSingleFieldSheet(
        title = getString(R.string.dikciz_settings_ranking_half_life),
        label = getString(R.string.dikciz_settings_ranking_half_life),
        initialValue = DikcizRankingSettings.formatNumber(frecency.halfLifeDays),
        hint = hint,
        note = null,
        inputType = DECIMAL_INPUT_TYPE,
        clearLabel = null,
        onClear = null,
        onSave = { raw ->
            val parsed = parseFiniteDouble(raw)
                ?: return@showRankingSingleFieldSheet getString(
                    R.string.dikciz_settings_ranking_invalid_number,
                )
            applyRankingPatch(DikcizRankingSettings.halfLifePatch(parsed))
                .exceptionOrNull()?.message
        },
    )
}

internal fun DikcizHomeActivity.showRankingWindowSheet() {
    val frecency = homeConfiguration?.frecency ?: return
    val hint = getString(
        R.string.dikciz_settings_ranking_days_range_hint,
        DikcizFrecencyConfiguration.MINIMUM_WINDOW_DAYS.toString(),
        DikcizFrecencyConfiguration.MAXIMUM_WINDOW_DAYS.toString(),
    )
    showRankingSingleFieldSheet(
        title = getString(R.string.dikciz_settings_ranking_window),
        label = getString(R.string.dikciz_settings_ranking_window),
        initialValue = frecency.windowDays.toString(),
        hint = hint,
        note = null,
        inputType = INTEGER_INPUT_TYPE,
        clearLabel = null,
        onClear = null,
        onSave = { raw ->
            val parsed = raw.trim().toIntOrNull()
                ?: return@showRankingSingleFieldSheet getString(
                    R.string.dikciz_settings_ranking_invalid_whole_number,
                )
            applyRankingPatch(DikcizRankingSettings.windowPatch(parsed))
                .exceptionOrNull()?.message
        },
    )
}

internal fun DikcizHomeActivity.showRankingHysteresisSheet() {
    val frecency = homeConfiguration?.frecency ?: return
    val presetName = DikcizRankingSettings.presetLabel(this, frecency.preset)
    val presetDefault = DikcizRankingSettings.formatNumber(frecency.preset.hysteresisMargin)
    val hint = getString(
        R.string.dikciz_settings_ranking_range_hint,
        DikcizRankingSettings.formatNumber(0.0),
        DikcizRankingSettings.formatNumber(DikcizFrecencyConfiguration.MAXIMUM_HYSTERESIS_MARGIN),
    )
    showRankingSingleFieldSheet(
        title = getString(R.string.dikciz_settings_ranking_hysteresis),
        label = getString(R.string.dikciz_settings_ranking_hysteresis),
        initialValue = frecency.hysteresisMargin?.let(DikcizRankingSettings::formatNumber).orEmpty(),
        hint = hint,
        note = getString(R.string.dikciz_settings_ranking_optional_preset_note, presetName, presetDefault),
        inputType = DECIMAL_INPUT_TYPE,
        clearLabel = if (frecency.hysteresisMargin != null) {
            getString(R.string.dikciz_settings_ranking_use_preset)
        } else {
            null
        },
        onClear = {
            applyRankingPatch(DikcizRankingSettings.hysteresisPatch(null))
                .exceptionOrNull()?.message
        },
        onSave = { raw ->
            val trimmed = raw.trim()
            val value = if (trimmed.isEmpty()) {
                null
            } else {
                parseFiniteDouble(trimmed)
                    ?: return@showRankingSingleFieldSheet getString(
                        R.string.dikciz_settings_ranking_invalid_number,
                    )
            }
            applyRankingPatch(DikcizRankingSettings.hysteresisPatch(value))
                .exceptionOrNull()?.message
        },
    )
}

internal fun DikcizHomeActivity.showRankingChurnSheet() {
    val frecency = homeConfiguration?.frecency ?: return
    val presetName = DikcizRankingSettings.presetLabel(this, frecency.preset)
    val presetDefault = frecency.preset.churnBudgetPerDay.toString()
    val hint = getString(
        R.string.dikciz_settings_ranking_range_hint,
        "0",
        DikcizFrecencyConfiguration.MAXIMUM_CHURN_BUDGET.toString(),
    )
    showRankingSingleFieldSheet(
        title = getString(R.string.dikciz_settings_ranking_churn),
        label = getString(R.string.dikciz_settings_ranking_churn),
        initialValue = frecency.churnBudgetPerDay?.toString().orEmpty(),
        hint = hint,
        note = getString(R.string.dikciz_settings_ranking_optional_preset_note, presetName, presetDefault),
        inputType = INTEGER_INPUT_TYPE,
        clearLabel = if (frecency.churnBudgetPerDay != null) {
            getString(R.string.dikciz_settings_ranking_use_preset)
        } else {
            null
        },
        onClear = {
            applyRankingPatch(DikcizRankingSettings.churnPatch(null))
                .exceptionOrNull()?.message
        },
        onSave = { raw ->
            val trimmed = raw.trim()
            val value = if (trimmed.isEmpty()) {
                null
            } else {
                trimmed.toIntOrNull()
                    ?: return@showRankingSingleFieldSheet getString(
                        R.string.dikciz_settings_ranking_invalid_whole_number,
                    )
            }
            applyRankingPatch(DikcizRankingSettings.churnPatch(value))
                .exceptionOrNull()?.message
        },
    )
}

internal fun DikcizHomeActivity.showRankingFreezeWindowSheet(focusEnd: Boolean) {
    val frecency = homeConfiguration?.frecency ?: return
    val host = overlayHostOrNull() ?: return
    var sheetEntry: UiOverlayHost.Entry? = null
    val hPad = uiDp(UiSize.SCREEN_MARGIN_DP)
    val vGap = uiDp(UiSize.spacingDp[2])

    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(hPad, uiDp(UiSize.spacingDp[1]), hPad, uiDp(UiSize.spacingDp[1]))
    }
    column.addView(
        TextView(this).apply {
            text = getString(R.string.dikciz_settings_ranking_freeze_note)
            contentDescription = text
            applyUiType(UiTypeRole.Body, color = UiTheme.current.onSurfaceMuted)
            maxLines = Int.MAX_VALUE
            ellipsize = null
        },
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = vGap },
    )
    val initialStartMs = frecency.freezeStartedAtEpochMilliseconds
    val initialEndMs = frecency.freezeUntilEpochMilliseconds
    val initialStartText = initialStartMs?.let(DikcizRankingSettings::formatTimestamp).orEmpty()
    val initialEndText = initialEndMs?.let(DikcizRankingSettings::formatTimestamp).orEmpty()
    val startField = UiField(this).configure(
        label = getString(R.string.dikciz_settings_ranking_freeze_start),
        value = initialStartText,
        hint = getString(R.string.dikciz_settings_ranking_freeze_hint),
        inputType = InputType.TYPE_CLASS_TEXT,
    )
    val endField = UiField(this).configure(
        label = getString(R.string.dikciz_settings_ranking_freeze_end),
        value = initialEndText,
        hint = getString(R.string.dikciz_settings_ranking_freeze_hint),
        inputType = InputType.TYPE_CLASS_TEXT,
    )
    column.addView(
        startField,
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = vGap },
    )
    column.addView(
        endField,
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ),
    )

    val actions = UiDialogActionRow(this).apply {
        setPadding(0, uiDp(UiSize.spacingDp[3]), 0, 0)
    }
    if (frecency.freezeStartedAtEpochMilliseconds != null ||
        frecency.freezeUntilEpochMilliseconds != null
    ) {
        actions.addAction(
            UiButton.create(
                this,
                getString(R.string.dikciz_settings_ranking_freeze_clear),
                UiButtonKind.Text,
            ) {
                val error = applyRankingPatch(DikcizRankingSettings.freezeWindowPatch(null, null))
                    .exceptionOrNull()?.message
                if (error == null) {
                    sheetEntry?.let { host.dismiss(it) }
                } else {
                    endField.setError(error)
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
            startField.setError(null)
            endField.setError(null)
            val startRaw = startField.input.text.toString().trim()
            val endRaw = endField.input.text.toString().trim()
            val startMs = when {
                startRaw.isEmpty() -> null
                initialStartMs != null && startRaw == initialStartText -> initialStartMs
                else -> DikcizRankingSettings.parseTimestamp(startRaw) ?: run {
                    startField.setError(getString(R.string.dikciz_settings_ranking_freeze_invalid_time))
                    return@create
                }
            }
            val endMs = when {
                endRaw.isEmpty() -> null
                initialEndMs != null && endRaw == initialEndText -> initialEndMs
                else -> DikcizRankingSettings.parseTimestamp(endRaw) ?: run {
                    endField.setError(getString(R.string.dikciz_settings_ranking_freeze_invalid_time))
                    return@create
                }
            }
            if (startMs == initialStartMs && endMs == initialEndMs) {
                sheetEntry?.let { host.dismiss(it) }
                return@create
            }
            val error = applyRankingPatch(DikcizRankingSettings.freezeWindowPatch(startMs, endMs))
                .exceptionOrNull()?.message
            if (error == null) {
                sheetEntry?.let { host.dismiss(it) }
            } else if (startMs == null && endMs != null) {
                startField.setError(error)
            } else {
                endField.setError(error)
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
        title = getString(R.string.dikciz_settings_ranking_freeze_title),
        content = column,
        onDismiss = { publishAutomationUIRendered() },
    )
    (if (focusEnd) endField else startField).input.requestFocus()
}

internal fun DikcizHomeActivity.showRankingFreezeLabelSheet() {
    val frecency = homeConfiguration?.frecency ?: return
    showRankingSingleFieldSheet(
        title = getString(R.string.dikciz_settings_ranking_freeze_label),
        label = getString(R.string.dikciz_settings_ranking_freeze_label),
        initialValue = frecency.freezeLabel.orEmpty(),
        hint = getString(R.string.dikciz_settings_ranking_freeze_label_hint),
        note = getString(R.string.dikciz_settings_ranking_freeze_label_note),
        inputType = InputType.TYPE_CLASS_TEXT,
        clearLabel = null,
        onClear = null,
        onSave = { raw ->
            val value = raw.ifEmpty { null }
            applyRankingPatch(DikcizRankingSettings.freezeLabelPatch(value))
                .exceptionOrNull()?.message
        },
    )
}

internal fun DikcizHomeActivity.confirmResetRanking(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    val overlay = overlayHostOrNull()
    val runReset: () -> Unit = {
        val result = applyRankingPatch(DikcizRankingSettings.resetPatch())
        if (result.isSuccess) {
            DikcizMessages.show(this, R.string.dikciz_settings_ranking_reset_done)
        }
    }
    if (overlay != null) {
        UiDialog.confirm(
            host = overlay,
            title = getString(R.string.dikciz_settings_ranking_reset_confirm_title),
            message = getString(R.string.dikciz_settings_ranking_reset_confirm_message),
            confirmLabel = getString(R.string.dikciz_settings_ranking_reset_confirm_button),
            destructive = true,
            onConfirm = runReset,
        )
        return
    }
    val dialog = DikcizDialogs.confirm(
        context = this,
        title = getString(R.string.dikciz_settings_ranking_reset_confirm_title),
        message = getString(R.string.dikciz_settings_ranking_reset_confirm_message),
        confirmLabel = getString(R.string.dikciz_settings_ranking_reset_confirm_button),
        role = DikcizButtonRole.Destructive,
        onConfirm = runReset,
    )
    showActiveDialog(dialog, settingsBack = settingsBack, positiveRole = DikcizButtonRole.Destructive)
}

private fun DikcizHomeActivity.showRankingSingleFieldSheet(
    title: CharSequence,
    label: CharSequence,
    initialValue: String,
    hint: CharSequence,
    note: CharSequence?,
    inputType: Int,
    clearLabel: CharSequence?,
    onClear: (() -> String?)?,
    onSave: (String) -> String?,
) {
    val host = overlayHostOrNull() ?: return
    var sheetEntry: UiOverlayHost.Entry? = null
    val hPad = uiDp(UiSize.SCREEN_MARGIN_DP)
    val vGap = uiDp(UiSize.spacingDp[2])

    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(hPad, uiDp(UiSize.spacingDp[1]), hPad, uiDp(UiSize.spacingDp[1]))
    }
    if (!note.isNullOrBlank()) {
        column.addView(
            TextView(this).apply {
                text = note
                contentDescription = note
                applyUiType(UiTypeRole.Body, color = UiTheme.current.onSurfaceMuted)
                maxLines = Int.MAX_VALUE
                ellipsize = null
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = vGap },
        )
    }
    val field = UiField(this).configure(
        label = label,
        value = initialValue,
        hint = hint,
        inputType = inputType,
    )
    field.input.setSelectAllOnFocus(true)
    column.addView(
        field,
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ),
    )

    val actions = UiDialogActionRow(this).apply {
        setPadding(0, uiDp(UiSize.spacingDp[3]), 0, 0)
    }
    if (clearLabel != null && onClear != null) {
        actions.addAction(
            UiButton.create(this, clearLabel, UiButtonKind.Text) {
                val error = onClear()
                if (error == null) {
                    sheetEntry?.let { host.dismiss(it) }
                } else {
                    field.setError(error)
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
            field.setError(null)
            val error = onSave(field.input.text.toString())
            if (error == null) {
                sheetEntry?.let { host.dismiss(it) }
            } else {
                field.setError(error)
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
        title = title,
        content = column,
        onDismiss = { publishAutomationUIRendered() },
    )
}

private fun parseFiniteDouble(raw: String): Double? =
    raw.trim().toDoubleOrNull()?.takeIf { it.isFinite() }

private const val DECIMAL_INPUT_TYPE =
    InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or
        InputType.TYPE_NUMBER_FLAG_SIGNED

private const val INTEGER_INPUT_TYPE =
    InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
