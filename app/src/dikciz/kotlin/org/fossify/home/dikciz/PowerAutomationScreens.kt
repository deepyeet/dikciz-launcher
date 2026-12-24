package org.fossify.home.dikciz

// Settings screens moved from DikcizSettingsDialogs.kt (P3a-T2).
// Mechanical move: bodies verbatim, receiver is the Activity;
// no behavior change.

import android.Manifest
import android.app.AlertDialog
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.SwitchCompat
import org.fossify.home.R
import org.json.JSONObject
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.AUTOMATION_NOTIFICATION_PERMISSION_REQUEST_CODE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.AUTOMATION_CALENDAR_PERMISSION_REQUEST_CODE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.AUTOMATION_CONTACTS_PERMISSION_REQUEST_CODE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.NO_PADDING
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_EDITOR_OPEN
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_RESET_CONFIRM
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_AUTOMATION_FULL_ACCESS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_AUTOMATION_REMOTE_AUTH
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_AUTOMATION_CLOSE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_AUTOMATION_GRANT_CALENDAR
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_AUTOMATION_GRANT_CONTACTS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_AUTOMATION_GRANT_NOTIFICATIONS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_AUTOMATION_OPEN_APP_SETTINGS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_AUTOMATION_OPEN_NOTIFICATION_LISTENER
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_AUTOMATION_OPEN_NOTIFICATION_POLICY
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_AUTOMATION_CONTROL_PORTS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_AUTOMATION_TSNET
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_POLICY
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_BRIDGES
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_PRIVILEGED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_DATA_SURFACE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_LIFECYCLE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_POLICY_EMERGENCY_TOGGLE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_POLICY_CONFIRM_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_CONTROL_PORTS_CLOSE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_CONTROL_PORTS_KEEPALIVE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_CONTROL_PORTS_MCP
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_CONTROL_PORTS_RESET
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_CONTROL_PORTS_SAVE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_CONTROL_PORTS_LISTEN_ADDRESS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_CONTROL_PORTS_WEBSOCKET
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_REMOTE_AUTH_CLEAR_PASSWORD
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_REMOTE_AUTH_CLOSE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_REMOTE_AUTH_ENABLED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_REMOTE_AUTH_PASSWORD
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_REMOTE_AUTH_PASSWORD_CONFIRMATION
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_REMOTE_AUTH_SET_PASSWORD
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.REMOTE_AUTH_PASSWORD_CLEAR_CHARACTER

internal fun DikcizHomeActivity.policyDialogButton(
    label: String,
    semanticID: String,
    action: () -> Unit,
): Button {
    var armedDownTime = -1L
    return Button(this).apply {
        text = label
        contentDescription = label
        setOnTouchListener { view, event ->
            val pointer = event.actionIndex
            val qualifies = DikcizAgentCards.isRealOwnerTouch(
                action = event.actionMasked,
                toolType = event.getToolType(pointer),
                deviceId = event.deviceId,
                source = event.source,
                downTime = event.downTime,
                eventTime = event.eventTime,
                x = event.getX(pointer),
                y = event.getY(pointer),
                width = view.width,
                height = view.height,
            )
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN ->
                    // B6 arming delay: a press that began
                    // before the dialog had been visible for
                    // the delay never arms the button.
                    armedDownTime = if (
                        qualifies &&
                        DikcizBridges.securityDialogArmed(
                            securityDialogShownAtUptime,
                            event.downTime,
                        )
                    ) {
                        event.downTime
                    } else {
                        -1L
                    }
                MotionEvent.ACTION_UP -> {
                    if (!qualifies || armedDownTime != event.downTime) {
                        armedDownTime = -1L
                    } else {
                        // Armed real touch: dispatch the
                        // click ourselves and consume the
                        // UP so it fires exactly once.
                        view.isPressed = false
                        view.performClick()
                        return@setOnTouchListener true
                    }
                }
                MotionEvent.ACTION_CANCEL -> armedDownTime = -1L
            }
            false
        }
        setOnClickListener {
            val armed = armedDownTime
            armedDownTime = -1L
            if (armed < 0L ||
                SystemClock.uptimeMillis() - armed > 10_000L
            ) {
                // Refused clicks explain themselves: this
                // surface only accepts a real finger touch on
                // the phone, so automation, keyboard and
                // accessibility activation cannot confirm a
                // security change. Arming is unchanged.
                Toast.makeText(
                    this@policyDialogButton,
                    R.string.dikciz_real_touch_required,
                    Toast.LENGTH_LONG,
                ).show()
                announceForAccessibility(
                    getString(R.string.dikciz_real_touch_required),
                )
                return@setOnClickListener
            }
            action()
        }
        registerAutomationView(semanticID, this)
    }
}

internal fun DikcizHomeActivity.showPolicySettings(focusConfirmationId: String? = null, settingsBack: SettingsBack = SettingsBack.Clear) {
    DikcizPolicy.attach(applicationContext)
    // Re-render: stale confirmation buttons from the previous
    // dialog must not stay reachable through automationViews.
    deregisterPolicySemanticViews()
    val state = DikcizPolicy.policyGet()
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        addView(TextView(this@showPolicySettings).apply {
            text = DikcizStatusSummary.policy(state)
            contentDescription = text
        })
        val pending = state.optJSONArray("pendingConfirmations")
        if (pending != null) {
            for (index in 0 until pending.length()) {
                val record = pending.optJSONObject(index) ?: continue
                if (record.optString("status") != "pending") continue
                val id = record.optString("id")
                addView(TextView(this@showPolicySettings).apply {
                    text = "Confirmation required: " +
                        record.optString("summary") +
                        if (id == focusConfirmationId) " (opened from notification)" else ""
                    contentDescription = text
                })
                addView(
                    policyDialogButton(
                        "Approve once",
                        SEMANTIC_POLICY_CONFIRM_PREFIX + id + ":approve",
                    ) {
                        runCatching {
                            DikcizPolicy.execute(
                                applicationContext,
                                DikcizPolicy.TYPE_CONFIRM,
                                JSONObject()
                                    .put("confirmationId", id)
                                    .put("decision", "approve"),
                                DikcizActor.ownerUi("policy"),
                            )
                        }.onFailure { exception ->
                            Toast.makeText(
                                this@showPolicySettings,
                                DikcizUserErrors.message(exception, "Policy confirmation failed"),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                        showPolicySettings(settingsBack = SettingsBack.Keep)
                    },
                )
                addView(
                    policyDialogButton(
                        "Deny",
                        SEMANTIC_POLICY_CONFIRM_PREFIX + id + ":deny",
                    ) {
                        runCatching {
                            DikcizPolicy.execute(
                                applicationContext,
                                DikcizPolicy.TYPE_CONFIRM,
                                JSONObject()
                                    .put("confirmationId", id)
                                    .put("decision", "deny"),
                                DikcizActor.ownerUi("policy"),
                            )
                        }.onFailure { exception ->
                            Toast.makeText(
                                this@showPolicySettings,
                                DikcizUserErrors.message(exception, "Policy confirmation failed"),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                        showPolicySettings(settingsBack = SettingsBack.Keep)
                    },
                )
            }
        }
        addView(
            policyDialogButton(
                if (state.optBoolean("emergencyDisabled")) {
                    "Re-enable policy enforcement"
                } else {
                    "Emergency disable policy"
                },
                SEMANTIC_POLICY_EMERGENCY_TOGGLE,
            ) {
                val document = JSONObject(
                    state.optJSONObject("document")?.toString() ?: "{}",
                )
                document.put(
                    "emergencyDisabled",
                    !state.optBoolean("emergencyDisabled"),
                )
                runCatching {
                    DikcizPolicy.execute(
                        applicationContext,
                        DikcizPolicy.TYPE_UPDATE,
                        JSONObject()
                            .put("document", document)
                            .put(
                                "expectedRevision",
                                state.optString("revision"),
                            ),
                        DikcizActor.ownerUi("policy"),
                    )
                }.onFailure { exception ->
                    Toast.makeText(
                        this@showPolicySettings,
                        DikcizUserErrors.message(exception, "Policy update failed"),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
                showPolicySettings(settingsBack = SettingsBack.Keep)
            },
        )
    }
    val dialog = DikcizDialogs.builder(this)
        .setTitle("Policy")
        .setView(ScrollView(this).apply { addView(form) })
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(dialog, policyDialog = true, settingsBack = settingsBack)
}

internal fun DikcizHomeActivity.showAutomationSettings(settingsBack: SettingsBack = SettingsBack.Clear) {
    val configuration = homeConfiguration ?: return
    // Grant buttons follow enabled HTML widget subscriptions:
    // the event types a placed widget actually needs Android
    // access for (script policies were removed in 0.97.0).
    val subscribedEvents = configuration.pages
        .flatMap { it.widgets }
        .filterIsInstance<HtmlHomeWidget>()
        .filter { it.enabled }
        .flatMap { it.eventSubscriptions }
        .map { it.event }
        .toSet()
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        addView(TextView(this@showAutomationSettings).apply {
            text = getString(R.string.dikciz_automation_message)
            contentDescription = text
        })
        addView(Button(this@showAutomationSettings).apply {
            text = getString(R.string.dikciz_automation_full_access_setup)
            contentDescription = text
            setOnClickListener { showFullDeviceAccessSetup() }
            registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_FULL_ACCESS, this)
        })
        addView(Button(this@showAutomationSettings).apply {
            text = getString(R.string.dikciz_remote_auth_open)
            contentDescription = text
            setOnClickListener { showRemoteAccessAuthSettings(settingsBack = SettingsBack.To(settingsReopen(this@showAutomationSettings::showAutomationSettings))) }
            registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_REMOTE_AUTH, this)
        })
        addView(Button(this@showAutomationSettings).apply {
            text = getString(R.string.dikciz_control_ports_open)
            contentDescription = text
            setOnClickListener { showControlPortsSettings(settingsBack = SettingsBack.To(settingsReopen(this@showAutomationSettings::showAutomationSettings))) }
            registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_CONTROL_PORTS, this)
        })
        addView(Button(this@showAutomationSettings).apply {
            text = getString(R.string.dikciz_tsnet_open)
            contentDescription = text
            setOnClickListener { showTsnetSettings(settingsBack = SettingsBack.To(settingsReopen(this@showAutomationSettings::showAutomationSettings))) }
            registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_TSNET, this)
        })
        addView(Button(this@showAutomationSettings).apply {
            text = "Policy"
            contentDescription = text
            setOnClickListener { showPolicySettings(settingsBack = SettingsBack.To(settingsReopen(this@showAutomationSettings::showAutomationSettings))) }
            registerAutomationView(SEMANTIC_SETTINGS_POLICY, this)
        })
        addView(Button(this@showAutomationSettings).apply {
            text = "Bridges"
            contentDescription = text
            setOnClickListener { showBridgesSettings(settingsBack = SettingsBack.To(settingsReopen(this@showAutomationSettings::showAutomationSettings))) }
            registerAutomationView(SEMANTIC_SETTINGS_BRIDGES, this)
        })
        addView(Button(this@showAutomationSettings).apply {
            text = "Accessibility, notifications & Shizuku"
            contentDescription = text
            setOnClickListener { showPrivilegedSettings(settingsBack = SettingsBack.To(settingsReopen(this@showAutomationSettings::showAutomationSettings))) }
            registerAutomationView(SEMANTIC_SETTINGS_PRIVILEGED, this)
        })
        addView(Button(this@showAutomationSettings).apply {
            text = "Token lifecycle"
            contentDescription = text
            setOnClickListener { showLifecycleSettings(settingsBack = SettingsBack.To(settingsReopen(this@showAutomationSettings::showAutomationSettings))) }
            registerAutomationView(
                SEMANTIC_SETTINGS_LIFECYCLE, this,
            )
        })
        addView(Button(this@showAutomationSettings).apply {
            text = "Data surface"
            contentDescription = text
            setOnClickListener { showDataSurfaceSettings(settingsBack = SettingsBack.To(settingsReopen(this@showAutomationSettings::showAutomationSettings))) }
            registerAutomationView(
                SEMANTIC_SETTINGS_DATA_SURFACE, this,
            )
        })
        if (DikcizAutomationEventType.CalendarEvent in subscribedEvents) {
            addView(Button(this@showAutomationSettings).apply {
                text = getString(R.string.dikciz_automation_grant_calendar)
                setOnClickListener {
                    requestPermissions(
                        arrayOf(Manifest.permission.READ_CALENDAR),
                        AUTOMATION_CALENDAR_PERMISSION_REQUEST_CODE,
                    )
                }
                registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_GRANT_CALENDAR, this)
            })
        }
        if (DikcizAutomationEventType.ContactsChanged in subscribedEvents) {
            addView(Button(this@showAutomationSettings).apply {
                text = getString(R.string.dikciz_automation_grant_contacts)
                setOnClickListener {
                    requestPermissions(
                        arrayOf(Manifest.permission.READ_CONTACTS),
                        AUTOMATION_CONTACTS_PERMISSION_REQUEST_CODE,
                    )
                }
                registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_GRANT_CONTACTS, this)
            })
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            addView(Button(this@showAutomationSettings).apply {
                text = getString(R.string.dikciz_automation_grant_notifications)
                setOnClickListener {
                    requestPermissions(
                        arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                        AUTOMATION_NOTIFICATION_PERMISSION_REQUEST_CODE,
                    )
                }
                registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_GRANT_NOTIFICATIONS, this)
            })
        }
        if (
            DikcizAutomationEventType.NotificationPosted in subscribedEvents ||
            DikcizAutomationEventType.NotificationRemoved in subscribedEvents
        ) {
            addView(Button(this@showAutomationSettings).apply {
                text = getString(R.string.dikciz_automation_open_listener)
                setOnClickListener { openAutomationSystemSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }
                registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_OPEN_NOTIFICATION_LISTENER, this)
            })
        }
        if (DikcizAutomationEventType.InterruptionFilter in subscribedEvents) {
            addView(Button(this@showAutomationSettings).apply {
                text = getString(R.string.dikciz_automation_open_notification_policy_access)
                setOnClickListener {
                    openAutomationSystemSettings(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                }
                registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_OPEN_NOTIFICATION_POLICY, this)
            })
        }
        addView(Button(this@showAutomationSettings).apply {
            text = getString(R.string.dikciz_automation_open_app_settings)
            setOnClickListener { openAutomationAppSettings() }
            registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_OPEN_APP_SETTINGS, this)
        })
    }
    val dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_automation_title)
        .setView(ScrollView(this).apply { addView(form) })
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    dialog.setOnShowListener {
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.let { closeButton ->
            registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_CLOSE, closeButton)
        }
        publishAutomationUIRendered()
    }
    showActiveDialog(dialog, settingsBack = settingsBack) {
        clearAutomationSettingsAccessViews()
        publishAutomationUIRendered()
    }
}

internal fun DikcizHomeActivity.showRemoteAccessAuthSettings(settingsBack: SettingsBack = SettingsBack.Clear) {
    val initialStatus = remoteAccessAuth.status()
    val summary = TextView(this).apply {
        text = remoteAccessAuthSummary(initialStatus)
        contentDescription = text
    }
    val passwordInput = EditText(this).apply {
        hint = getString(R.string.dikciz_remote_auth_password)
        contentDescription = hint
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    }
    val confirmationInput = EditText(this).apply {
        hint = getString(R.string.dikciz_remote_auth_password_confirmation)
        contentDescription = hint
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    }
    val authEnabled = SwitchCompat(this).apply {
        text = getString(R.string.dikciz_remote_auth_enabled)
        contentDescription = text
        isEnabled = initialStatus.configured && initialStatus.valid
        isChecked = initialStatus.enabled
    }
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        addView(TextView(this@showRemoteAccessAuthSettings).apply {
            text = getString(R.string.dikciz_remote_auth_message)
            contentDescription = text
        })
        addView(summary)
        addView(passwordInput)
        addView(confirmationInput)
        addView(authEnabled)
    }
    lateinit var dialog: AlertDialog
    lateinit var clearButton: Button
    val saveButton = Button(this).apply {
        text = getString(R.string.dikciz_remote_auth_set_password)
        contentDescription = text
        setOnClickListener {
            val password = passwordInput.text.toString().toCharArray()
            val confirmation = confirmationInput.text.toString().toCharArray()
            try {
                if (!remoteAccessAuthPasswordsMatch(password, confirmation)) {
                    confirmationInput.error = getString(R.string.dikciz_remote_auth_password_mismatch)
                    return@setOnClickListener
                }
                remoteAccessAuth.setPasswordFromPhone(password)
                tsnetSupervisor.resetNonTransientBlock()
                // Setting a password resumes auth (enabled
                // is forced true, tokens kept); restart so
                // listeners/tsnet match instead of staying
                // in the paused shape.
                restartControlPlanes()
                passwordInput.text.clear()
                confirmationInput.text.clear()
                val updatedStatus = remoteAccessAuth.status()
                summary.text = remoteAccessAuthSummary(updatedStatus)
                summary.contentDescription = summary.text
                authEnabled.isEnabled = updatedStatus.configured && updatedStatus.valid
                authEnabled.isChecked = updatedStatus.enabled
                clearButton.isEnabled = updatedStatus.configured
                Toast.makeText(
                    this@showRemoteAccessAuthSettings,
                    R.string.dikciz_remote_auth_password_saved,
                    Toast.LENGTH_SHORT,
                ).show()
            } catch (_: DikcizRemoteAccessAuthException) {
                passwordInput.error = getString(R.string.dikciz_remote_auth_password_invalid)
            } finally {
                password.fill(REMOTE_AUTH_PASSWORD_CLEAR_CHARACTER)
                confirmation.fill(REMOTE_AUTH_PASSWORD_CLEAR_CHARACTER)
            }
        }
    }
    clearButton = Button(this).apply {
        text = getString(R.string.dikciz_remote_auth_clear_password)
        contentDescription = text
        isEnabled = initialStatus.configured
        setOnClickListener {
            try {
                remoteAccessAuth.clearPasswordFromPhone()
                // Auth gone: tear the tsnet node down with it
                // instead of leaving it proxying to 401s.
                restartControlPlanes()
                val updatedStatus = remoteAccessAuth.status()
                summary.text = remoteAccessAuthSummary(updatedStatus)
                summary.contentDescription = summary.text
                authEnabled.isEnabled = updatedStatus.configured && updatedStatus.valid
                authEnabled.isChecked = updatedStatus.enabled
                clearButton.isEnabled = updatedStatus.configured
                Toast.makeText(
                    this@showRemoteAccessAuthSettings,
                    R.string.dikciz_remote_auth_password_cleared,
                    Toast.LENGTH_SHORT,
                ).show()
            } catch (exception: DikcizRemoteAccessAuthException) {
                Toast.makeText(
                    this@showRemoteAccessAuthSettings,
                    exception.message ?: getString(R.string.dikciz_remote_auth_record_error),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }
    form.addView(saveButton)
    form.addView(clearButton)
    val tokensButton = Button(this).apply {
        text = "Manage access tokens"
        contentDescription = text
        setOnClickListener {
            var firstTokenDialog = true
            DikcizRemoteTokensSettings(this@showRemoteAccessAuthSettings, remoteAccessAuth) { tokenDialog, views ->
                showActiveDialog(tokenDialog, settingsBack = if (firstTokenDialog) {
                    SettingsBack.To(settingsReopen(this@showRemoteAccessAuthSettings::showRemoteAccessAuthSettings))
                } else {
                    SettingsBack.Keep
                }, onShown = {
                    clearRemoteAuthAutomationViews()
                    automationViews.keys.filter { it.startsWith("remote-tokens:") }.toList().forEach(automationViews::remove)
                    views().forEach { (id, view) -> registerAutomationView(id, view) }
                }, onDismiss = {
                    if (activeDialog === tokenDialog) {
                        automationViews.keys.filter { it.startsWith("remote-tokens:") }.toList().forEach(automationViews::remove)
                    }
                })
                firstTokenDialog = false
            }.show()
        }
    }
    form.addView(tokensButton)
    authEnabled.setOnCheckedChangeListener { _, enabled ->
        if (!authEnabled.isPressed) {
            return@setOnCheckedChangeListener
        }
        try {
            remoteAccessAuth.setEnabledFromPhone(enabled)
            if (enabled) tsnetSupervisor.resetNonTransientBlock()
            // Pause/resume restarts listeners+tsnet, same
            // as the MCP tile; tokens are kept either way.
            restartControlPlanes()
            val updatedStatus = remoteAccessAuth.status()
            summary.text = remoteAccessAuthSummary(updatedStatus)
            summary.contentDescription = summary.text
        } catch (exception: DikcizRemoteAccessAuthException) {
            authEnabled.isChecked = !enabled
            Toast.makeText(
                this@showRemoteAccessAuthSettings,
                exception.message ?: getString(R.string.dikciz_remote_auth_record_error),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }
    dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_remote_auth_title)
        .setView(ScrollView(this).apply { addView(form) })
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(
        dialog,
        settingsBack = settingsBack,
        onShown = {
            clearRemoteAuthAutomationViews()
            registerAutomationView("remote-auth:tokens", tokensButton)
            registerAutomationView(SEMANTIC_REMOTE_AUTH_PASSWORD, passwordInput)
            registerAutomationView(SEMANTIC_REMOTE_AUTH_PASSWORD_CONFIRMATION, confirmationInput)
            registerAutomationView(SEMANTIC_REMOTE_AUTH_ENABLED, authEnabled)
            registerAutomationView(SEMANTIC_REMOTE_AUTH_SET_PASSWORD, saveButton)
            registerAutomationView(SEMANTIC_REMOTE_AUTH_CLEAR_PASSWORD, clearButton)
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.let { closeButton ->
                registerAutomationView(SEMANTIC_REMOTE_AUTH_CLOSE, closeButton)
            }
        },
        onDismiss = {
            if (activeDialog === dialog) {
                clearRemoteAuthAutomationViews()
            }
        },
    )
}

internal fun DikcizHomeActivity.showTsnetSettings(settingsBack: SettingsBack = SettingsBack.Clear) {
    val config = DikcizTsnetNode.config(this)
    val status = TextView(this).apply {
        text = DikcizStatusSummary.tsnet(
            JSONObject(DikcizTsnetNode.statusJson(this@showTsnetSettings)),
        )
        contentDescription = text
    }
    val hostnameInput = EditText(this).apply {
        hint = getString(R.string.dikciz_tsnet_hostname)
        contentDescription = hint
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        setText(config.hostname)
    }
    val tagsInput = EditText(this).apply {
        hint = getString(R.string.dikciz_tsnet_tags)
        contentDescription = hint
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        setText(config.tags)
    }
    val authKeyInput = EditText(this).apply {
        hint = getString(R.string.dikciz_tsnet_auth_key)
        contentDescription = hint
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    }
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        addView(TextView(this@showTsnetSettings).apply {
            text = getString(R.string.dikciz_tsnet_message)
            contentDescription = text
        })
        addView(status)
        addView(hostnameInput)
        addView(tagsInput)
        addView(authKeyInput)
    }
    val enableButton = policyDialogButton(
        getString(R.string.dikciz_tsnet_enable),
        "policy:tsnet:enable",
    ) {
        val hostname = hostnameInput.text.toString().trim()
        val tags = tagsInput.text.toString().trim()
        if (!DikcizTsnetNode.isValidHostname(hostname)) {
            hostnameInput.error = getString(R.string.dikciz_tsnet_invalid_hostname)
            return@policyDialogButton
        }
        if (!DikcizTsnetNode.isValidTags(tags)) {
            tagsInput.error = getString(R.string.dikciz_tsnet_invalid_tags)
            return@policyDialogButton
        }
        val authStatus = remoteAccessAuth.status()
        if (!(authStatus.enabled && authStatus.valid)) {
            Toast.makeText(
                this@showTsnetSettings,
                R.string.dikciz_tsnet_requires_auth,
                Toast.LENGTH_LONG,
            ).show()
            return@policyDialogButton
        }
        DikcizTsnetNode.saveConfig(
            this@showTsnetSettings,
            DikcizTsnetNode.Config(enabled = true, hostname = hostname, tags = tags),
        )
        val authKey = authKeyInput.text.toString().trim()
        authKeyInput.text.clear()
        status.text = getString(R.string.dikciz_tsnet_starting)
        // Explicit phone enable/enroll: clear any latched
        // non-transient block, then the managed path
        // (applied ports, owner token, supervisor wiring).
        tsnetSupervisor.resetNonTransientBlock()
        startTsnetManaged(
            authKey = authKey,
            allowEnrollmentAttempt = true,
        ) { error ->
            runOnUiThread {
                status.text = error ?: DikcizStatusSummary.tsnet(
                    JSONObject(
                        DikcizTsnetNode.statusJson(this@showTsnetSettings),
                    ),
                )
                status.contentDescription = status.text
            }
        }
    }
    val disableButton = policyDialogButton(
        getString(R.string.dikciz_tsnet_disable),
        "policy:tsnet:disable",
    ) {
        val current = DikcizTsnetNode.config(this@showTsnetSettings)
        DikcizTsnetNode.saveConfig(
            this@showTsnetSettings,
            current.copy(enabled = false),
        )
        // Explicit phone disable: global stop, unguarded
        // (predecessor-owner reason as in tsnetSet).
        DikcizTsnetNode.stopAsync()
        status.text = getString(R.string.dikciz_tsnet_disabled)
        status.contentDescription = status.text
    }
    form.addView(enableButton)
    form.addView(disableButton)
    val dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_tsnet_title)
        .setView(ScrollView(this).apply { addView(form) })
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(
        dialog,
        settingsBack = settingsBack,
        policyDialog = true,
        onDismiss = { authKeyInput.text.clear() },
    )
}

internal fun DikcizHomeActivity.showControlPortsSettings(settingsBack: SettingsBack = SettingsBack.Clear) {
    val initialStatus = controlPorts.status()
    val summary = TextView(this).apply {
        text = controlPortsSummary(initialStatus)
        contentDescription = text
    }
    val listenAddressInput = EditText(this).apply {
        hint = getString(R.string.dikciz_control_listen_address)
        contentDescription = hint
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        setText(initialStatus.listenAddress)
    }
    val websocketPortInput = EditText(this).apply {
        hint = getString(R.string.dikciz_control_ports_websocket)
        contentDescription = hint
        inputType = InputType.TYPE_CLASS_NUMBER
        setText(initialStatus.websocketPort.toString())
    }
    val mcpPortInput = EditText(this).apply {
        hint = getString(R.string.dikciz_control_ports_mcp)
        contentDescription = hint
        inputType = InputType.TYPE_CLASS_NUMBER
        setText(initialStatus.mcpPort.toString())
    }
    val keepaliveSwitch = SwitchCompat(this).apply {
        text = getString(R.string.dikciz_control_keepalive_toggle)
        contentDescription = text
        isChecked = initialStatus.keepaliveEnabled &&
            !DikcizControlPlaneService.stopOptOutLatched
        setOnCheckedChangeListener { _, isChecked ->
            try {
                controlPorts.setKeepaliveEnabled(isChecked)
            } catch (_: DikcizControlPortsException) {
                Toast.makeText(
                    this@showControlPortsSettings,
                    R.string.dikciz_control_ports_record_error,
                    Toast.LENGTH_SHORT,
                ).show()
                this.isChecked = controlPorts.status().keepaliveEnabled
                return@setOnCheckedChangeListener
            }
            applyKeepalivePreference(isChecked)
        }
    }
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        addView(TextView(this@showControlPortsSettings).apply {
            text = getString(R.string.dikciz_control_ports_message)
            contentDescription = text
        })
        addView(summary)
        addView(listenAddressInput)
        addView(websocketPortInput)
        addView(mcpPortInput)
        addView(keepaliveSwitch)
        addView(TextView(this@showControlPortsSettings).apply {
            text = getString(R.string.dikciz_control_keepalive_message)
            contentDescription = text
        })
    }
    val saveButton = Button(this).apply {
        text = getString(R.string.dikciz_control_ports_save)
        contentDescription = text
        setOnClickListener {
            val websocketPort = websocketPortInput.text.toString().toIntOrNull()
            val mcpPort = mcpPortInput.text.toString().toIntOrNull()
            if (websocketPort == null || mcpPort == null) {
                websocketPortInput.error = getString(R.string.dikciz_control_ports_invalid)
                return@setOnClickListener
            }
            try {
                controlPorts.setFromPhone(
                    websocketPort,
                    mcpPort,
                    listenAddressInput.text.toString(),
                )
            } catch (exception: DikcizControlPortsException) {
                if (exception.code == DikcizControlPorts.ERROR_ADDRESS_INVALID) {
                    listenAddressInput.error = getString(R.string.dikciz_control_listen_address_invalid)
                    return@setOnClickListener
                }
                websocketPortInput.error = getString(
                    if (exception.code == DikcizControlPorts.ERROR_PORTS_EQUAL) {
                        R.string.dikciz_control_ports_equal
                    } else {
                        R.string.dikciz_control_ports_invalid
                    },
                )
                return@setOnClickListener
            }
            applyControlPortsChange(summary)
        }
    }
    val resetButton = Button(this).apply {
        text = getString(R.string.dikciz_control_ports_reset)
        contentDescription = text
        setOnClickListener {
            try {
                controlPorts.resetFromPhone()
            } catch (_: DikcizControlPortsException) {
                Toast.makeText(
                    this@showControlPortsSettings,
                    R.string.dikciz_control_ports_record_error,
                    Toast.LENGTH_SHORT,
                ).show()
                return@setOnClickListener
            }
            val defaults = controlPorts.status()
            keepaliveSwitch.isChecked = defaults.keepaliveEnabled
            listenAddressInput.setText(defaults.listenAddress)
            websocketPortInput.setText(defaults.websocketPort.toString())
            mcpPortInput.setText(defaults.mcpPort.toString())
            applyControlPortsChange(summary)
        }
    }
    form.addView(saveButton)
    form.addView(resetButton)
    val dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_control_ports_title)
        .setView(ScrollView(this).apply { addView(form) })
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(
        dialog,
        settingsBack = settingsBack,
        onShown = {
            clearControlPortsAutomationViews()
            registerAutomationView(SEMANTIC_CONTROL_PORTS_LISTEN_ADDRESS, listenAddressInput)
            registerAutomationView(SEMANTIC_CONTROL_PORTS_WEBSOCKET, websocketPortInput)
            registerAutomationView(SEMANTIC_CONTROL_PORTS_MCP, mcpPortInput)
            registerAutomationView(SEMANTIC_CONTROL_PORTS_KEEPALIVE, keepaliveSwitch)
            registerAutomationView(SEMANTIC_CONTROL_PORTS_SAVE, saveButton)
            registerAutomationView(SEMANTIC_CONTROL_PORTS_RESET, resetButton)
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.let { closeButton ->
                registerAutomationView(SEMANTIC_CONTROL_PORTS_CLOSE, closeButton)
            }
        },
        onDismiss = {
            if (activeDialog === dialog) {
                clearControlPortsAutomationViews()
            }
        },
    )
}

internal fun DikcizHomeActivity.showFullDeviceAccessSetup() {
    activeDialog?.dismiss()
    startTrackedActivity(DikcizDeviceAccessActivity.intent(this))
}

internal fun DikcizHomeActivity.showResetConfirmation(settingsBack: SettingsBack = SettingsBack.Clear) {
    // P1.5 RB5: reset confirm shows exact quarantined count.
    val quarantinedCount =
        homeConfiguration?.quarantineReport?.items?.size ?: 0
    val message = getString(R.string.dikciz_reset_message) +
        if (quarantinedCount > 0) {
            "\n\n" + getString(
                R.string.frecency_quarantine_discard_confirm,
                quarantinedCount,
            )
        } else {
            ""
        }
    val dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_reset_title)
        .setMessage(message)
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .setPositiveButton(R.string.dikciz_reset_confirm) { _, _ -> resetDikcizHome() }
        .create()
    dialog.setOnShowListener {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.let { resetButton ->
            registerAutomationView(SEMANTIC_SETTINGS_RESET_CONFIRM, resetButton)
            publishAutomationUIRendered()
        }
    }
    showActiveDialog(
        dialog,
        settingsBack = settingsBack,
        positiveRole = DikcizButtonRole.Destructive,
    ) {
        automationViews.remove(SEMANTIC_SETTINGS_RESET_CONFIRM)
        publishAutomationUIRendered()
    }
}

internal fun DikcizHomeActivity.showHtmlWidgetManager(page: HomePage) {
    val widgets = page.widgets.filterIsInstance<HtmlHomeWidget>()
    val widgetButtons = mutableMapOf<HtmlHomeWidget, Button>()
    val content = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
    }
    if (widgets.isEmpty()) {
        content.addView(TextView(this).apply {
            text = getString(R.string.dikciz_html_widget_manager_empty)
            contentDescription = text
        })
    } else {
        widgets.forEach { widget ->
            content.addView(Button(this).apply {
                text = getString(
                    R.string.dikciz_widget_reference_label,
                    widget.title,
                    page.widgetAddress(widget).persistedValue,
                    widget.id,
                )
                contentDescription = text
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                isAllCaps = false
                setOnClickListener { showEditHtmlWidgetDialog(page.id, widget) }
                widgetButtons[widget] = this
            })
        }
    }
    val dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_html_widget_manager_title)
        .setView(ScrollView(this).apply { addView(content) })
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(
        dialog,
        onShown = {
            clearWidgetEditorAutomationViews()
            widgetButtons.forEach { (widget, button) ->
                registerWidgetEditorAutomationView(
                    widgetEditorSemanticID(widget.id, SEMANTIC_EDITOR_OPEN),
                    button,
                )
            }
        },
        onDismiss = this@showHtmlWidgetManager::clearWidgetEditorAutomationViews,
    )
}
