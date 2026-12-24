package org.fossify.home.dikciz

// Settings screens moved from DikcizSettingsDialogs.kt (P3a-T2).
// Mechanical move: bodies verbatim, receiver is the Activity;
// no behavior change.

import android.app.AlertDialog
import android.content.Intent
import android.os.Build
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import org.fossify.home.R
import org.json.JSONArray
import org.json.JSONObject
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.NO_PADDING
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_LOGGING_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_LOGGING_LEVEL_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_LOGGING_RETENTION_DAYS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_LOGGING_SAVE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_LOGGING_CANCEL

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
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
    fun update(patch: JSONObject) {
        runCatching {
            DikcizLifecycleCommands.adminUpdate(
                applicationContext,
                patch.put(
                    "expectedRevision",
                    state.optString("revision"),
                ),
            )
        }.onSuccess { toast("Token lifecycle saved") }
            .onFailure {
                toast(DikcizUserErrors.message(it, "Token lifecycle update failed"))
            }
        showLifecycleSettings(settingsBack = SettingsBack.Keep)
    }
    fun background(label: String, action: () -> JSONObject) {
        Thread {
            val message = runCatching {
                label + ": " + action().toString().take(300)
            }.getOrElse {
                DikcizUserErrors.message(it, "$label failed")
            }
            mainHandler.post { toast(message) }
        }.start()
    }
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(
            standardPadding(), NO_PADDING, standardPadding(),
            NO_PADDING,
        )
        fun label(textValue: String) {
            addView(TextView(this@showLifecycleSettings).apply {
                text = textValue
                contentDescription = textValue
            })
        }
        fun field(
            hint: String,
            semanticID: String,
            initial: String = "",
        ): EditText {
            val edit = EditText(this@showLifecycleSettings).apply {
                this.hint = hint
                contentDescription = hint
                setSingleLine(true)
                setText(initial)
            }
            registerAutomationView(semanticID, edit)
            addView(edit)
            return edit
        }
        label(
            "Token expiry/rotation policy, dormant-holder " +
                "reaffirmation and listener health.\n" +
                "Health: degraded=" +
                health.optBoolean("degraded") +
                " restarts=" + health.optInt("restarts") +
                " lastError=" + health.optString("lastError") +
                "\nSuspended holders: " +
                (state.optJSONArray("suspendedHolders")
                    ?: JSONArray()),
        )
        val suspended = state.optJSONArray("suspendedHolders")
        if (suspended != null) {
            for (index in 0 until suspended.length()) {
                val holder = suspended.optString(index)
                if (!DikcizBridgeCommands.isHolderId(holder)) {
                    continue
                }
                addView(policyDialogButton(
                    "Reaffirm $holder",
                    "policy:lifecycle:reaffirm:$holder",
                ) {
                    update(
                        JSONObject().put(
                            "reaffirmHolders",
                            JSONArray().put(holder),
                        ),
                    )
                })
            }
        }
        label("\nToken policy")
        val expiryWarning = field(
            "Expiry warning days",
            "policy:lifecycle:expiry-warning-days",
            policy.optInt("expiryWarningDays", 14).toString(),
        )
        val rotationAge = field(
            "Rotation age days",
            "policy:lifecycle:rotation-age-days",
            policy.optInt("rotationAgeDays", 90).toString(),
        )
        addView(policyDialogButton(
            "Save token policy",
            "policy:lifecycle:token-policy-save",
        ) {
            update(
                JSONObject().put(
                    "tokenPolicy",
                    JSONObject()
                        .put(
                            "expiryWarningDays",
                            expiryWarning.text.toString()
                                .trim().toIntOrNull() ?: 14,
                        )
                        .put(
                            "rotationAgeDays",
                            rotationAge.text.toString()
                                .trim().toIntOrNull() ?: 90,
                        ),
                ),
            )
        })
        addView(policyDialogButton(
            "Heal listeners now",
            "policy:lifecycle:heal",
        ) {
            background("Listener heal") {
                execute(
                    DikcizLifecycle.TYPE_LISTENER_HEAL,
                    JSONObject(),
                )
            }
        })
        addView(policyDialogButton(
            "Prune expired tokens",
            "policy:lifecycle:prune-expired",
        ) {
            background("Prune expired tokens") {
                execute(
                    DikcizLifecycle.TYPE_TOKEN_LIFECYCLE,
                    JSONObject().put("action", "pruneExpired"),
                )
            }
        })
        if (state.optBoolean("corrupt")) {
            addView(policyDialogButton(
                "Reset corrupt token lifecycle state",
                "policy:lifecycle:reset",
            ) {
                update(JSONObject().put("reset", true))
            })
        }
    }
    val scroll = android.widget.ScrollView(this).apply {
        addView(form)
    }
    val dialog = DikcizDialogs.builder(this)
        .setTitle("Token lifecycle")
        .setView(scroll)
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(dialog, policyDialog = true, settingsBack = settingsBack)
}

internal fun DikcizHomeActivity.showDiagnosticsPicker(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    val backToPicker = SettingsBack.To(
        settingsReopen(this@showDiagnosticsPicker::showDiagnosticsPicker),
    )
    fun section(
        id: String,
        title: String,
        subtitle: String,
        onSelected: () -> Unit,
    ) = createSettingsNavRow(
        title = title,
        subtitle = subtitle,
        contentDescription = title,
        onSelected = onSelected,
    ).also { registerAutomationView("diagnostics:section:$id", it) }
    val form = createPanelColumn().apply {
        addView(section(
            "overview",
            getString(R.string.dikciz_diagnostics_overview),
            getString(R.string.dikciz_diagnostics_overview_subtitle),
        ) { showDiagnosticsSettings(backToPicker) },
            panelRouteLayoutParameters())
        addView(section(
            "debugger",
            getString(R.string.dikciz_diagnostics_debugger),
            getString(R.string.dikciz_diagnostics_debugger_subtitle),
        ) {
            startActivity(
                Intent(
                    this@showDiagnosticsPicker,
                    DikcizOperationsActivity::class.java,
                ).putExtra("section", "history"),
            )
        }, panelRouteLayoutParameters())
        addView(section(
            "activity",
            getString(R.string.dikciz_diagnostics_activity),
            getString(R.string.dikciz_diagnostics_activity_subtitle),
        ) {
            startActivity(
                Intent(
                    this@showDiagnosticsPicker,
                    DikcizOperationsActivity::class.java,
                ).putExtra("section", "activity"),
            )
        }, panelRouteLayoutParameters())
        addView(section(
            "resources",
            getString(R.string.dikciz_diagnostics_resources),
            getString(R.string.dikciz_diagnostics_resources_subtitle),
        ) {
            startActivity(
                Intent(
                    this@showDiagnosticsPicker,
                    DikcizOperationsActivity::class.java,
                ).putExtra("section", "resources"),
            )
        }, panelRouteLayoutParameters())
        addView(section(
            "logging",
            getString(R.string.dikciz_settings_logging_button),
            getString(R.string.dikciz_diagnostics_logging_subtitle),
        ) { showLoggingSettings(backToPicker) },
            panelRouteLayoutParameters())
    }
    val dialog = panelDialogBuilder()
        .setTitle(R.string.dikciz_diagnostics_title)
        .setView(ScrollView(this).apply { addView(form) })
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(dialog, settingsBack = settingsBack) {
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
    val summary = TextView(this).apply {
        text = getString(R.string.dikciz_diagnostics_loading)
        contentDescription = text
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        setTextIsSelectable(true)
    }
    var copyButton: Button? = null
    var shareButton: Button? = null
    val form = createPanelColumn().apply {
        addView(summary)
    }
    lateinit var dialog: AlertDialog
    var bundleJson: String? = null
    var generation = 0
    fun refresh() {
        val currentGeneration = ++generation
        // Clear first: copy/share during refresh (or after a
        // failure) must never emit the previous bundle.
        bundleJson = null
        copyButton?.isEnabled = false
        shareButton?.isEnabled = false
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
                copyButton?.isEnabled = bundleJson != null
                shareButton?.isEnabled = bundleJson != null
                publishAutomationUIRendered()
            }
        }.start()
    }
    form.addView(Button(this).apply {
        text = getString(R.string.dikciz_diagnostics_refresh)
        contentDescription = text
        setOnClickListener { refresh() }
        registerAutomationView("diagnostics:refresh", this)
    })
    copyButton = Button(this).apply {
        isEnabled = false
        text = getString(R.string.dikciz_diagnostics_copy)
        contentDescription = text
        setOnClickListener {
            val json = bundleJson ?: return@setOnClickListener
            val clipboard = getSystemService(
                android.content.ClipboardManager::class.java,
            )
            val clip = android.content.ClipData.newPlainText(
                "Frecency diagnostics", json,
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                clip.description.extras =
                    android.os.PersistableBundle().apply {
                        putBoolean(
                            android.content.ClipDescription
                                .EXTRA_IS_SENSITIVE,
                            true,
                        )
                    }
            }
            clipboard?.setPrimaryClip(clip)
            Toast.makeText(
                this@showDiagnosticsSettings,
                R.string.dikciz_diagnostics_copied,
                Toast.LENGTH_SHORT,
            ).show()
        }
        registerAutomationView("diagnostics:copy", this)
    }
    form.addView(copyButton!!)
    shareButton = Button(this).apply {
        isEnabled = false
        text = getString(R.string.dikciz_diagnostics_share)
        contentDescription = text
        setOnClickListener {
            val json = bundleJson ?: return@setOnClickListener
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Frecency diagnostics")
                putExtra(Intent.EXTRA_TEXT, json)
            }
            startActivity(
                Intent.createChooser(
                    send,
                    getString(R.string.dikciz_diagnostics_share),
                ),
            )
        }
        registerAutomationView("diagnostics:share", this)
    }
    form.addView(shareButton!!)
    registerAutomationView("diagnostics:summary", summary)
    dialog = panelDialogBuilder()
        .setTitle(R.string.dikciz_diagnostics_title)
        .setView(ScrollView(this).apply { addView(form) })
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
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

internal fun DikcizHomeActivity.showLoggingSettings(settingsBack: SettingsBack = SettingsBack.Clear) {
    val configuration = homeConfiguration ?: return
    var selectedLevel = configuration.logging.level
    val levelButtons = linkedMapOf<DikcizLogLevel, RadioButton>()
    val levels = RadioGroup(this).apply {
        orientation = RadioGroup.VERTICAL
        DikcizLogLevel.entries.forEach { level ->
            val button = RadioButton(this@showLoggingSettings).apply {
                id = View.generateViewId()
                text = level.persistedValue.uppercase(Locale.ROOT)
                contentDescription = text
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
    val retention = EditText(this).apply {
        hint = getString(R.string.dikciz_logging_retention_days)
        contentDescription = hint
        inputType = InputType.TYPE_CLASS_NUMBER
        setText(configuration.logging.retentionDays.toString())
        setSelectAllOnFocus(true)
    }
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        addView(TextView(this@showLoggingSettings).apply {
            text = getString(R.string.dikciz_logging_description)
        })
        addView(levels)
        addView(retention)
    }
    val dialog = panelDialogBuilder()
        .setTitle(R.string.dikciz_settings_logging)
        .setView(ScrollView(this).apply { addView(form) })
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .setPositiveButton(R.string.dikciz_dialog_save, null)
        .create()
    showActiveDialog(
        dialog,
        settingsBack = settingsBack,
        onShown = {
            levelButtons.forEach { (level, button) ->
                registerAutomationView(SEMANTIC_LOGGING_LEVEL_PREFIX + level.persistedValue, button)
            }
            registerAutomationView(SEMANTIC_LOGGING_RETENTION_DAYS, retention)
            registerAutomationView(SEMANTIC_LOGGING_CANCEL, dialog.getButton(AlertDialog.BUTTON_NEGATIVE))
            val save = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            registerAutomationView(SEMANTIC_LOGGING_SAVE, save)
            save.setOnClickListener {
                val days = retention.text.toString().toIntOrNull()
                if (days == null) {
                    retention.error = getString(R.string.dikciz_logging_retention_invalid)
                    return@setOnClickListener
                }
                if (!updateConfiguration(shouldRender = false) { current ->
                        current.copy(logging = current.logging.copy(level = selectedLevel, retentionDays = days))
                    }
                ) return@setOnClickListener
                homeConfiguration?.logging?.let(dikcizLogger::configure)
                if (!popSettingsBack()) activeDialog?.dismiss()
            }
            publishAutomationUIRendered()
        },
        onDismiss = {
            automationViews.keys.removeAll { it.startsWith(SEMANTIC_LOGGING_PREFIX) }
            publishAutomationUIRendered()
        },
    )
}
