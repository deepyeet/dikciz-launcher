package org.fossify.home.dikciz

// Settings screens moved from DikcizSettingsDialogs.kt (P3a-T2).
// PL-7.5a/7.6: kit pages; removing verbs in their own section.

import android.content.Intent
import android.os.Build
import android.text.InputType
import android.view.View
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import java.util.Locale
import org.fossify.home.R
import org.json.JSONArray
import org.json.JSONObject
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_LOGGING_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_LOGGING_LEVEL_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_LOGGING_RETENTION_DAYS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_LOGGING_SAVE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_LOGGING_CANCEL
import org.fossify.home.dikciz.ui.UiButton
import org.fossify.home.dikciz.ui.UiButtonKind
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType

internal fun DikcizHomeActivity.showLifecycleSettings(settingsBack: SettingsBack = SettingsBack.Clear) {
    deregisterPolicySemanticViews()
    val actor = DikcizActor.ownerUi("lifecycle")
    fun execute(type: String, request: JSONObject): JSONObject =
        DikcizLifecycleCommands.execute(
            applicationContext, type, request, actor,
        )
    val state = runCatching {
        DikcizLifecycleCommands.adminGet(applicationContext)
    }.getOrElse { JSONObject() }
    val policy = state.optJSONObject("tokenPolicy") ?: JSONObject()
    val health = state.optJSONObject("health") ?: JSONObject()
    fun toast(message: String) {
        DikcizMessages.show(this, message, long = true)
    }
    fun update(patch: JSONObject) {
        runCatching {
            DikcizLifecycleCommands.adminUpdate(
                applicationContext,
                patch.put("expectedRevision", state.optString("revision")),
            )
        }.onSuccess { toast(getString(R.string.dikciz_lifecycle_saved)) }
            .onFailure {
                toast(
                    DikcizUserErrors.message(resources, it, getString(R.string.dikciz_lifecycle_save_failed)),
                )
            }
    }
    fun background(failed: Int, action: () -> String) {
        Thread {
            val message = runCatching { action() }.getOrElse {
                DikcizUserErrors.message(resources, it, getString(failed))
            }
            mainHandler.post { toast(message) }
        }.start()
    }
    fun reopen() = showLifecycleSettings(settingsBack = SettingsBack.Keep)

    val body = SettingsPageBody(this)
    body.text(getString(R.string.dikciz_lifecycle_intro), muted = true)
    val lastError = health.optString("lastError")
    body.status(
        title = getString(R.string.dikciz_lifecycle_health_title),
        detail = listOfNotNull(
            getString(
                R.string.dikciz_lifecycle_health_detail,
                getString(
                    if (health.optBoolean("degraded")) R.string.dikciz_yes else R.string.dikciz_no,
                ),
                health.optInt("restarts"),
            ),
            lastError.takeIf { it.isNotEmpty() && !health.isNull("lastError") }
                ?.let { getString(R.string.dikciz_lifecycle_health_error, it) },
        ).joinToString("\n"),
    )
    body.armed(
        getString(R.string.dikciz_lifecycle_heal),
        "policy:lifecycle:heal",
    ) {
        val done = getString(R.string.dikciz_lifecycle_heal_done)
        background(R.string.dikciz_lifecycle_heal_failed) {
            execute(DikcizLifecycle.TYPE_LISTENER_HEAL, JSONObject())
            done
        }
    }
    val suspended = state.optJSONArray("suspendedHolders") ?: JSONArray()
    val holders = (0 until suspended.length())
        .map { suspended.optString(it) }
        .filter { DikcizBridgeCommands.isHolderId(it) }
    if (holders.isNotEmpty()) {
        body.text(
            getString(R.string.dikciz_lifecycle_suspended, holders.joinToString(", ")),
        )
    }
    for (holder in holders) {
        body.armed(
            getString(R.string.dikciz_bridge_reaffirm, holder),
            "policy:lifecycle:reaffirm:$holder",
        ) {
            update(JSONObject().put("reaffirmHolders", JSONArray().put(holder)))
            reopen()
        }
    }

    body.heading(getString(R.string.dikciz_lifecycle_policy_heading))
    val expiryWarning = body.field(
        label = getString(R.string.dikciz_lifecycle_expiry_days),
        value = policy.optInt("expiryWarningDays", 14).toString(),
        inputType = InputType.TYPE_CLASS_NUMBER,
        semanticID = "policy:lifecycle:expiry-warning-days",
    )
    val rotationAge = body.field(
        label = getString(R.string.dikciz_lifecycle_rotation_days),
        value = policy.optInt("rotationAgeDays", 90).toString(),
        inputType = InputType.TYPE_CLASS_NUMBER,
        semanticID = "policy:lifecycle:rotation-age-days",
    )
    body.armed(
        getString(R.string.dikciz_lifecycle_policy_save),
        "policy:lifecycle:token-policy-save",
    ) {
        update(
            JSONObject().put(
                "tokenPolicy",
                JSONObject()
                    .put(
                        "expiryWarningDays",
                        expiryWarning.text.toString().trim().toIntOrNull() ?: 14,
                    )
                    .put(
                        "rotationAgeDays",
                        rotationAge.text.toString().trim().toIntOrNull() ?: 90,
                    ),
            ),
        )
        reopen()
    }

    body.dangerHeading(getString(R.string.dikciz_remove_heading))
    body.armed(
        getString(R.string.dikciz_lifecycle_prune),
        "policy:lifecycle:prune-expired",
        DikcizButtonRole.Destructive,
    ) {
        confirmRemoval(
            title = getString(R.string.dikciz_lifecycle_prune_title),
            message = getString(R.string.dikciz_lifecycle_prune_message),
            verb = getString(R.string.dikciz_lifecycle_prune_verb),
            semanticID = "policy:lifecycle:prune-expired",
            armed = true,
            reopen = ::reopen,
        ) {
            background(R.string.dikciz_lifecycle_prune_failed) {
                val result = execute(
                    DikcizLifecycle.TYPE_TOKEN_LIFECYCLE,
                    JSONObject().put("action", "pruneExpired"),
                )
                getString(
                    R.string.dikciz_lifecycle_prune_done,
                    result.optJSONArray("prunedTokenIds")?.length() ?: 0,
                )
            }
        }
    }
    if (state.optBoolean("corrupt")) {
        body.armed(
            getString(R.string.dikciz_lifecycle_reset),
            "policy:lifecycle:reset",
            DikcizButtonRole.Destructive,
        ) {
            confirmRemoval(
                title = getString(R.string.dikciz_lifecycle_reset_title),
                message = getString(R.string.dikciz_lifecycle_reset_message),
                verb = getString(R.string.dikciz_reset_verb),
                semanticID = "policy:lifecycle:reset",
                armed = true,
                reopen = ::reopen,
            ) { update(JSONObject().put("reset", true)) }
        }
    }
    showActiveDialog(
        settingsPage(getString(R.string.dikciz_lifecycle_title), body.view),
        policyDialog = true,
        settingsBack = settingsBack,
    )
}

internal fun DikcizHomeActivity.showDiagnosticsPicker(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    val backToPicker = SettingsBack.To(
        settingsReopen(this@showDiagnosticsPicker::showDiagnosticsPicker),
    )
    val body = SettingsPageBody(this)
    fun section(id: String, title: Int, subtitle: Int, onSelected: () -> Unit) {
        body.link(
            title = getString(title),
            subtitle = getString(subtitle),
            semanticID = "diagnostics:section:$id",
            onClick = onSelected,
        )
    }
    fun operations(name: String) {
        startActivity(
            Intent(this, DikcizOperationsActivity::class.java).putExtra("section", name),
        )
    }
    section(
        "overview",
        R.string.dikciz_diagnostics_overview,
        R.string.dikciz_diagnostics_overview_subtitle,
    ) { showDiagnosticsSettings(backToPicker) }
    section(
        "debugger",
        R.string.dikciz_diagnostics_debugger,
        R.string.dikciz_diagnostics_debugger_subtitle,
    ) { operations("history") }
    section(
        "activity",
        R.string.dikciz_diagnostics_activity,
        R.string.dikciz_diagnostics_activity_subtitle,
    ) { operations("activity") }
    section(
        "resources",
        R.string.dikciz_diagnostics_resources,
        R.string.dikciz_diagnostics_resources_subtitle,
    ) { operations("resources") }
    section(
        "logging",
        R.string.dikciz_settings_logging_button,
        R.string.dikciz_diagnostics_logging_subtitle,
    ) { showLoggingSettings(backToPicker) }
    showActiveDialog(
        settingsPage(getString(R.string.dikciz_diagnostics_title), body.view),
        settingsBack = settingsBack,
    ) {
        automationViews.keys
            .filter { it.startsWith("diagnostics:section:") }
            .toList()
            .forEach(automationViews::remove)
        publishAutomationUIRendered()
    }
}

internal fun DikcizHomeActivity.showDiagnosticsSettings(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    val body = SettingsPageBody(this)
    val summary = TextView(this).apply {
        text = getString(R.string.dikciz_diagnostics_loading)
        contentDescription = text
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        applyUiType(UiTypeRole.Body)
        setTextIsSelectable(true)
    }
    body.add(summary)
    var bundleJson: String? = null
    var generation = 0
    lateinit var dialog: android.app.Dialog
    lateinit var copyButton: UiButton
    lateinit var shareButton: UiButton
    fun refresh() {
        val currentGeneration = ++generation
        // Clear first: copy/share during refresh (or after a
        // failure) must never emit the previous bundle.
        bundleJson = null
        copyButton.isEnabled = false
        shareButton.isEnabled = false
        summary.text = getString(R.string.dikciz_diagnostics_loading)
        summary.contentDescription = summary.text
        Thread {
            val bundle = runCatching { diagnosticsBundleForUi() }
            mainHandler.post {
                if (currentGeneration != generation ||
                    activeDialog !== dialog || !dialog.isShowing
                ) {
                    return@post
                }
                bundle.onSuccess { document ->
                    bundleJson = document.toString(2)
                    summary.text = diagnosticsSummaryText(document)
                }.onFailure { error ->
                    bundleJson = null
                    summary.text = getString(
                        R.string.dikciz_diagnostics_failed,
                        error.javaClass.simpleName,
                    )
                }
                summary.contentDescription = summary.text
                copyButton.isEnabled = bundleJson != null
                shareButton.isEnabled = bundleJson != null
                publishAutomationUIRendered()
            }
        }.start()
    }
    body.button(
        getString(R.string.dikciz_diagnostics_refresh),
        "diagnostics:refresh",
    ) { refresh() }
    copyButton = body.button(
        getString(R.string.dikciz_diagnostics_copy),
        "diagnostics:copy",
    ) {
        bundleJson?.let(::copyDiagnostics)
    }
    shareButton = body.button(
        getString(R.string.dikciz_diagnostics_share),
        "diagnostics:share",
    ) {
        bundleJson?.let(::shareDiagnostics)
    }
    copyButton.isEnabled = false
    shareButton.isEnabled = false
    registerAutomationView("diagnostics:summary", summary)
    dialog = settingsPage(getString(R.string.dikciz_diagnostics_title), body.view)
    showActiveDialog(dialog, settingsBack = settingsBack) {
        generation++
        automationViews.keys
            .filter { it.startsWith("diagnostics:") }
            .toList()
            .forEach(automationViews::remove)
        publishAutomationUIRendered()
    }
    refresh()
}

private fun DikcizHomeActivity.copyDiagnostics(json: String) {
    val clipboard = getSystemService(android.content.ClipboardManager::class.java)
    val clip = android.content.ClipData.newPlainText(
        getString(R.string.dikciz_diagnostics_clip_label), json,
    )
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras =
            android.os.PersistableBundle().apply {
                putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
    }
    clipboard?.setPrimaryClip(clip)
    DikcizMessages.show(this, R.string.dikciz_diagnostics_copied)
}

private fun DikcizHomeActivity.shareDiagnostics(json: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, getString(R.string.dikciz_diagnostics_clip_label))
        putExtra(Intent.EXTRA_TEXT, json)
    }
    startActivity(
        Intent.createChooser(send, getString(R.string.dikciz_diagnostics_share)),
    )
}

internal fun DikcizHomeActivity.showLoggingSettings(settingsBack: SettingsBack = SettingsBack.Clear) {
    val configuration = homeConfiguration ?: return
    var selectedLevel = configuration.logging.level
    val levelButtons = linkedMapOf<DikcizLogLevel, RadioButton>()
    val body = SettingsPageBody(this)
    body.text(getString(R.string.dikciz_logging_description), muted = true)
    val levels = RadioGroup(this).apply {
        orientation = RadioGroup.VERTICAL
        contentDescription = getString(R.string.dikciz_logging_level)
        DikcizLogLevel.entries.forEach { level ->
            val button = RadioButton(this@showLoggingSettings).apply {
                id = View.generateViewId()
                text = level.persistedValue.uppercase(Locale.ROOT)
                contentDescription = text
                applyUiType(UiTypeRole.Body)
                minHeight = (48 * resources.displayMetrics.density).toInt()
                isChecked = level == selectedLevel
                setOnCheckedChangeListener { _, checked ->
                    if (checked) {
                        selectedLevel = level
                        publishAutomationUIRendered()
                    }
                }
            }
            levelButtons[level] = button
            addView(button)
        }
    }
    body.add(levels)
    val retention = body.field(
        label = getString(R.string.dikciz_logging_retention_days),
        value = configuration.logging.retentionDays.toString(),
        inputType = InputType.TYPE_CLASS_NUMBER,
    )
    retention.setSelectAllOnFocus(true)
    val dialog = settingsPage(getString(R.string.dikciz_settings_logging), body.view)
    val cancel = UiButton.create(
        this, getString(R.string.dikciz_dialog_cancel), UiButtonKind.Text,
    ) { dialog.dismiss() }
    val save = UiButton.create(
        this, getString(R.string.dikciz_dialog_save), UiButtonKind.Filled,
    ) {
        val days = retention.text.toString().toIntOrNull()
        if (days == null) {
            retention.error = getString(R.string.dikciz_logging_retention_invalid)
            return@create
        }
        if (!updateConfiguration(shouldRender = false) { current ->
                current.copy(logging = current.logging.copy(level = selectedLevel, retentionDays = days))
            }
        ) return@create
        homeConfiguration?.logging?.let(dikcizLogger::configure)
        if (!popSettingsBack()) activeDialog?.dismiss()
    }
    dialog.addFooterAction(cancel)
    dialog.addFooterAction(save)
    showActiveDialog(
        dialog,
        settingsBack = settingsBack,
        onShown = {
            levelButtons.forEach { (level, button) ->
                registerAutomationView(SEMANTIC_LOGGING_LEVEL_PREFIX + level.persistedValue, button)
            }
            registerAutomationView(SEMANTIC_LOGGING_RETENTION_DAYS, retention)
            registerAutomationView(SEMANTIC_LOGGING_CANCEL, cancel)
            registerAutomationView(SEMANTIC_LOGGING_SAVE, save)
            publishAutomationUIRendered()
        },
        onDismiss = {
            automationViews.keys.removeAll { it.startsWith(SEMANTIC_LOGGING_PREFIX) }
            publishAutomationUIRendered()
        },
    )
}

/** Human summary of the redacted bundle for the diagnostics page. */
internal fun DikcizHomeActivity.diagnosticsSummaryText(bundle: JSONObject): String {
    val tsnet = bundle.optJSONObject("tsnet") ?: JSONObject()
    val listener = bundle.optJSONObject("listener") ?: JSONObject()
    val logs = bundle.optJSONObject("logs")
    val crash = bundle.optJSONObject("crash")
    fun boolText(value: Boolean) = if (value) "yes" else "no"
    return buildString {
        appendLine("Tsnet")
        appendLine("  enabled: ${boolText(tsnet.optBoolean("enabled"))}" +
            "  enrolled: ${boolText(tsnet.optBoolean("enrolled"))}" +
            "  running: ${boolText(tsnet.optBoolean("running"))}")
        appendLine("  healthy (running + cert): " +
            boolText(tsnet.optBoolean("healthy")))
        appendLine("  runtime state: " +
            tsnet.optString("runtimeState").ifBlank { "-" } +
            "  start failures: " +
            "${tsnet.optInt("consecutiveStartFailures")}" +
            "  retry blocked: " +
            boolText(tsnet.optBoolean("retryBlocked")) +
            "  next retry (elapsed ms): " +
            (if (tsnet.isNull("nextRetryAtElapsedMs")) {
                "-"
            } else {
                "${tsnet.optLong("nextRetryAtElapsedMs")}"
            }))
        appendLine("  hostname: ${tsnet.optString("hostname")}")
        appendLine("  fqdn: ${tsnet.optString("fqdn").ifBlank { "-" }}")
        appendLine("  cert domains: " +
            (tsnet.optJSONArray("certDomains")?.join(", ") ?: "-"))
        appendLine("  cert ready: ${boolText(tsnet.optBoolean("certReady"))}" +
            "  prewarm: ${tsnet.optString("prewarmState").ifBlank { "-" }}" +
            "  attempts: ${tsnet.optLong("certAttempts")}")
        tsnet.optString("certError").takeIf { it.isNotBlank() }?.let {
            appendLine("  cert error: $it")
        }
        tsnet.optString("lastError").takeIf { it.isNotBlank() }?.let {
            appendLine("  last error: $it")
        }
        if (!tsnet.isNull("lastStartError")) {
            appendLine("  last start error: " +
                tsnet.optString("lastStartError"))
        }
        appendLine("  handshake errors: " +
            "${tsnet.optLong("handshakeErrors")}")
        tsnet.optString("lastHandshakeError")
            .takeIf { it.isNotBlank() }?.let {
                appendLine("  last handshake error: $it")
            }
        appendLine("  proxied connections: " +
            "${tsnet.optLong("proxiedConns")}" +
            "  backend errors: ${tsnet.optLong("backendErrors")}")
        tsnet.optString("lastBackendError")
            .takeIf { it.isNotBlank() }?.let {
                appendLine("  last backend error: $it")
            }
        appendLine()
        appendLine("Listeners")
        appendLine("  configured: ${listener.optString("configuredAddress")}" +
            "  applied: ${listener.optString("appliedAddress").ifBlank { "-" }}")
        appendLine("  bind refused non-loopback: " +
            boolText(listener.optBoolean("bindRefusedNonLoopback")))
        for (plane in listOf("websocket", "mcp", "http")) {
            val document = listener.optJSONObject(plane) ?: continue
            appendLine("  $plane: configured " +
                "${document.optInt("configuredPort")}, applied " +
                "${document.opt("appliedPort")}, listening " +
                boolText(document.optBoolean("listening")))
        }
        appendLine("  healthy: ${boolText(listener.optBoolean("healthy"))}")
        appendLine("  tsnet split-brain: " +
            boolText(listener.optBoolean("tsnetSplitBrain")))
        val watchdog = listener.optJSONObject("watchdog")
        if (watchdog != null) {
            appendLine("  watchdog restarts: ${watchdog.optInt("restarts")}" +
                "  degraded: ${boolText(watchdog.optBoolean("degraded"))}")
            watchdog.optString("lastError")
                .takeIf { it.isNotBlank() }?.let {
                    appendLine("  watchdog error: $it")
                }
        }
        appendLine()
        appendLine("Recent logs: " +
            "${logs?.optJSONArray("records")?.length() ?: 0} records" +
            if (logs?.optBoolean("truncated") == true) {
                " (truncated)"
            } else {
                ""
            })
        logs?.optJSONArray("records")?.let { records ->
            for (index in 0 until minOf(records.length(), 10)) {
                val record = records.optJSONObject(index) ?: continue
                appendLine("  ${record.optString("timestamp")} " +
                    "${record.optString("level")} " +
                    record.optString("event"))
            }
        }
        appendLine()
        appendLine("Crashes: " + when {
            crash == null -> "omitted"
            crash.has("name") -> "newest ${crash.optString("name")}"
            else -> "${crash.optJSONArray("crashes")?.length() ?: 0} stored"
        })
        val tsnetLogs = tsnet.optJSONArray("logs")
        if (tsnetLogs != null && tsnetLogs.length() > 0) {
            appendLine()
            appendLine("Tsnet log (redacted, newest last):")
            for (index in 0 until tsnetLogs.length()) {
                appendLine("  " + tsnetLogs.optString(index))
            }
        }
    }.trimEnd()
}
