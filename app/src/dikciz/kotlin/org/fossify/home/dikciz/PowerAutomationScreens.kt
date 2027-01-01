package org.fossify.home.dikciz

// Power and automation pages (PL-7.5): kit pages drawn from
// SettingsPageBody. policyDialogButton (real-owner-touch arming)
// is unchanged from the P3a-T2 move.

import android.Manifest
import android.app.NotificationManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import androidx.appcompat.widget.SwitchCompat
import androidx.core.app.NotificationManagerCompat
import org.fossify.home.R
import org.json.JSONObject
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.AUTOMATION_NOTIFICATION_PERMISSION_REQUEST_CODE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.AUTOMATION_CALENDAR_PERMISSION_REQUEST_CODE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.AUTOMATION_CONTACTS_PERMISSION_REQUEST_CODE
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
import org.fossify.home.dikciz.ui.UiButtonKind
import org.fossify.home.dikciz.ui.UiRowTrailing

internal const val SEMANTIC_SETTINGS_AUTOMATION_STOP_ALL = "settings:automation:stop-all"

internal fun DikcizHomeActivity.policyDialogButton(
    label: String,
    semanticID: String,
    action: () -> Unit,
): Button = Button(this).apply {
    text = label
    contentDescription = label
    armRealTouchClick(this, semanticID, action)
}

// Real-owner-touch arming calls view.performClick() on armed ACTION_UP and intentionally refuses synthetic/a11y clicks.
@android.annotation.SuppressLint("ClickableViewAccessibility")
internal fun DikcizHomeActivity.armRealTouchClick(
    target: View,
    semanticID: String,
    action: () -> Unit,
) {
    var armedDownTime = -1L
    target.setOnTouchListener { view, event ->
        if (!view.isEnabled) {
            armedDownTime = -1L
            return@setOnTouchListener false
        }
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
    target.setOnClickListener {
        if (!target.isEnabled) {
            armedDownTime = -1L
            return@setOnClickListener
        }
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
            DikcizMessages.show(this@armRealTouchClick, R.string.dikciz_real_touch_required, long = true)
            target.announceForAccessibility(
                getString(R.string.dikciz_real_touch_required),
            )
            return@setOnClickListener
        }
        action()
    }
    registerAutomationView(semanticID, target)
}

internal fun DikcizHomeActivity.showPolicySettings(focusConfirmationId: String? = null, settingsBack: SettingsBack = SettingsBack.Clear) {
    DikcizPolicy.attach(applicationContext)
    // Re-render: stale confirmation buttons from the previous
    // dialog must not stay reachable through automationViews.
    deregisterPolicySemanticViews()
    val state = DikcizPolicy.policyGet()
    val body = SettingsPageBody(this)
    body.text(getString(R.string.dikciz_policy_intro), muted = true)
    if (state.optBoolean("degraded")) {
        body.text(getString(R.string.dikciz_policy_degraded, state.optString("degradedReason")))
    }
    if (state.optBoolean("emergencyDisabled")) {
        body.text(getString(R.string.dikciz_policy_emergency_on))
    }
    val pending = state.optJSONArray("pendingConfirmations")
    if (pending != null) {
        for (index in 0 until pending.length()) {
            val record = pending.optJSONObject(index) ?: continue
            if (record.optString("status") != "pending") continue
            val id = record.optString("id")
            val summary = getString(R.string.dikciz_policy_confirmation, record.optString("summary"))
            body.text(
                if (id == focusConfirmationId) {
                    getString(R.string.dikciz_policy_opened_from_notification, summary)
                } else {
                    summary
                },
            )
            fun decide(decision: String) {
                runCatching {
                    DikcizPolicy.execute(
                        applicationContext,
                        DikcizPolicy.TYPE_CONFIRM,
                        JSONObject()
                            .put("confirmationId", id)
                            .put("decision", decision),
                        DikcizActor.ownerUi("policy"),
                    )
                }.onFailure { exception ->
                    DikcizMessages.show(this, DikcizUserErrors.message(resources, exception, getString(R.string.dikciz_policy_confirm_failed)))
                }
                showPolicySettings(settingsBack = SettingsBack.Keep)
            }
            body.armed(
                getString(R.string.dikciz_policy_approve_once),
                SEMANTIC_POLICY_CONFIRM_PREFIX + id + ":approve",
                DikcizButtonRole.Primary,
            ) { decide("approve") }
            body.armed(
                getString(R.string.dikciz_policy_deny),
                SEMANTIC_POLICY_CONFIRM_PREFIX + id + ":deny",
            ) { decide("deny") }
        }
    }
    body.heading(getString(R.string.dikciz_policy_rules_heading))
    val rules = DikcizPolicy.state().document?.rules.orEmpty()
    if (rules.isEmpty()) {
        body.text(getString(R.string.dikciz_policy_no_rules))
    }
    for (rule in rules) {
        val described = DikcizPolicyUx.describe(resources, rule)
        body.status(described.title, described.lines.joinToString("\n"))
    }
    state.optString("revision").takeIf { it.isNotBlank() }?.let {
        body.text(getString(R.string.dikciz_policy_revision, it), muted = true)
    }
    body.heading(getString(R.string.dikciz_policy_emergency_heading))
    body.text(getString(R.string.dikciz_policy_emergency_explanation), muted = true)
    body.armed(
        getString(
            if (state.optBoolean("emergencyDisabled")) {
                R.string.dikciz_policy_reenable
            } else {
                R.string.dikciz_policy_emergency_disable
            },
        ),
        SEMANTIC_POLICY_EMERGENCY_TOGGLE,
        if (state.optBoolean("emergencyDisabled")) {
            DikcizButtonRole.Primary
        } else {
            DikcizButtonRole.Destructive
        },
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
            DikcizMessages.show(this, DikcizUserErrors.message(resources, exception, getString(R.string.dikciz_policy_update_failed)))
        }
        showPolicySettings(settingsBack = SettingsBack.Keep)
    }
    val page = settingsPage(getString(R.string.dikciz_policy_title), body.view)
    showActiveDialog(page, policyDialog = true, settingsBack = settingsBack)
}

private fun DikcizHomeActivity.onOff(on: Boolean): String =
    getString(if (on) R.string.dikciz_state_on else R.string.dikciz_state_off)

private fun DikcizHomeActivity.grantedState(granted: Boolean): String =
    getString(if (granted) R.string.dikciz_state_allowed else R.string.dikciz_state_permission_missing)

internal fun DikcizHomeActivity.remoteAccessStateText(status: DikcizRemoteAccessAuthStatus): String =
    when {
        !status.valid -> getString(R.string.dikciz_state_broken)
        !status.configured -> getString(R.string.dikciz_state_not_set_up)
        else -> onOff(status.enabled)
    }

private fun DikcizHomeActivity.hasNothingToStop(): Boolean {
    val status = remoteAccessAuth.status()
    return status.valid && (!status.configured || !status.enabled)
}

/** 7.6: say what stops and what stays; nothing to stop asks nothing. */
private fun DikcizHomeActivity.confirmStopAllAutomation() {
    if (hasNothingToStop()) {
        stopAllAutomation()
        return
    }
    confirmRemoval(
        title = getString(R.string.dikciz_stop_all_title),
        message = getString(R.string.dikciz_stop_all_question),
        verb = getString(R.string.dikciz_stop_all_verb),
        semanticID = SEMANTIC_SETTINGS_AUTOMATION_STOP_ALL,
        // Stopping only tightens: no real-touch arming.
        armed = false,
        reopen = { showAutomationSettings(settingsBack = SettingsBack.Keep) },
        action = { stopAllAutomation() },
    )
}

/**
 * 7.5b: the kill switch for remote automation. It pauses remote
 * access (the same phone-only path as the MCP tile): every
 * listener refuses every caller, tokens are kept, and it never
 * grants anything.
 */
internal fun DikcizHomeActivity.stopAllAutomation() {
    if (hasNothingToStop()) {
        DikcizMessages.show(this, R.string.dikciz_stop_all_nothing, long = true)
        return
    }
    try {
        remoteAccessAuth.setEnabledFromPhone(false)
    } catch (exception: DikcizRemoteAccessAuthException) {
        DikcizMessages.show(this, exception.message ?: getString(R.string.dikciz_remote_auth_record_error), long = true)
        return
    }
    restartControlPlanes()
    DikcizMessages.show(this, R.string.dikciz_stop_all_done, long = true)
}

/** Where the home really is: a private install has nothing under /sdcard. */
// Display text only: the canonical /sdcard name for a shared
// install; a private install shows its real private path.
@android.annotation.SuppressLint("SdCardPath")
private fun DikcizHomeActivity.shownHomeFolder(): String =
    if (DikcizInstallState.storagePlace(this) == DikcizStoragePlace.Private) {
        homeConfigStore.configurationDirectory.absolutePath
    } else {
        "/sdcard/${homeConfigStore.configurationDirectoryName}"
    }

internal fun DikcizHomeActivity.showAutomationSettings(settingsBack: SettingsBack = SettingsBack.Clear) {
    val configuration = homeConfiguration ?: return
    // Grant rows follow enabled HTML widget subscriptions:
    // the event types a placed widget actually needs Android
    // access for (script policies were removed in 0.97.0).
    val subscribedEvents = configuration.pages
        .flatMap { it.widgets }
        .filterIsInstance<HtmlHomeWidget>()
        .filter { it.enabled }
        .flatMap { it.eventSubscriptions }
        .map { it.event }
        .toSet()
    val back = SettingsBack.To(settingsReopen(this::showAutomationSettings))
    val body = SettingsPageBody(this)
    body.text(getString(R.string.dikciz_automation_message, shownHomeFolder()), muted = true)
    body.link(
        getString(R.string.dikciz_automation_full_access_setup),
        getString(R.string.dikciz_access_full_setup_subtitle),
        SEMANTIC_SETTINGS_AUTOMATION_FULL_ACCESS,
    ) { showFullDeviceAccessSetup() }
    val auth = remoteAccessAuth.status()
    body.heading(getString(R.string.dikciz_access_remote_heading))
    body.link(
        getString(R.string.dikciz_remote_auth_open),
        remoteAccessStateText(auth),
        SEMANTIC_SETTINGS_AUTOMATION_REMOTE_AUTH,
    ) { showRemoteAccessAuthSettings(settingsBack = back) }
    body.link(
        getString(R.string.dikciz_control_ports_open),
        controlPortsSummary(controlPorts.status()),
        SEMANTIC_SETTINGS_AUTOMATION_CONTROL_PORTS,
    ) { showControlPortsSettings(settingsBack = back) }
    body.link(
        getString(R.string.dikciz_tsnet_open),
        onOff(DikcizTsnetNode.config(this).enabled),
        SEMANTIC_SETTINGS_AUTOMATION_TSNET,
    ) { showTsnetSettings(settingsBack = back) }
    body.link(
        getString(R.string.dikciz_lifecycle_title),
        getString(R.string.dikciz_access_lifecycle_subtitle),
        SEMANTIC_SETTINGS_LIFECYCLE,
    ) { showLifecycleSettings(settingsBack = back) }

    body.heading(getString(R.string.dikciz_access_allowed_heading))
    DikcizPolicy.attach(applicationContext)
    val policy = DikcizPolicy.policyGet()
    body.link(
        getString(R.string.dikciz_policy_title),
        resources.getQuantityString(
            R.plurals.dikciz_policy_rule_count,
            policy.optInt("ruleCount"),
            policy.optInt("ruleCount"),
        ),
        SEMANTIC_SETTINGS_POLICY,
    ) { showPolicySettings(settingsBack = back) }
    DikcizBridges.attach(applicationContext)
    val bridges = runCatching {
        DikcizBridgeCommands.execute(
            applicationContext, DikcizBridges.TYPE_GET, JSONObject(),
            DikcizActor.ownerUi("bridges"),
        )
    }.getOrNull() ?: JSONObject()
    val bridgesOn = DikcizBridges.BRIDGES.count {
        bridges.optJSONObject(it)?.optBoolean("enabled") == true
    }
    body.link(
        getString(R.string.dikciz_bridges_title),
        getString(R.string.dikciz_access_bridges_subtitle, bridgesOn, DikcizBridges.BRIDGES.size),
        SEMANTIC_SETTINGS_BRIDGES,
    ) { showBridgesSettings(settingsBack = back) }
    body.link(
        getString(R.string.dikciz_privileged_title),
        privilegedSummary(),
        SEMANTIC_SETTINGS_PRIVILEGED,
    ) { showPrivilegedSettings(settingsBack = back) }
    body.link(
        getString(R.string.dikciz_root_access_title),
        rootAccessSummary(),
        SEMANTIC_SETTINGS_ROOT_ACCESS,
    ) { showRootAccessSettings(settingsBack = back) }
    body.link(
        getString(R.string.dikciz_termux_title),
        termuxSummary(),
        SEMANTIC_SETTINGS_TERMUX,
    ) { showTermuxSettings(settingsBack = back) }
    body.link(
        getString(R.string.dikciz_data_surface_title),
        getString(R.string.dikciz_access_data_subtitle),
        SEMANTIC_SETTINGS_DATA_SURFACE,
    ) { showDataSurfaceSettings(settingsBack = back) }

    body.heading(getString(R.string.dikciz_access_android_heading))
    if (DikcizAutomationEventType.CalendarEvent in subscribedEvents) {
        body.link(
            getString(R.string.dikciz_automation_grant_calendar),
            grantedState(checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED),
            SEMANTIC_SETTINGS_AUTOMATION_GRANT_CALENDAR,
            UiRowTrailing.Nothing,
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.READ_CALENDAR),
                AUTOMATION_CALENDAR_PERMISSION_REQUEST_CODE,
            )
        }
    }
    if (DikcizAutomationEventType.ContactsChanged in subscribedEvents) {
        body.link(
            getString(R.string.dikciz_automation_grant_contacts),
            grantedState(checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED),
            SEMANTIC_SETTINGS_AUTOMATION_GRANT_CONTACTS,
            UiRowTrailing.Nothing,
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.READ_CONTACTS),
                AUTOMATION_CONTACTS_PERMISSION_REQUEST_CODE,
            )
        }
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        body.link(
            getString(R.string.dikciz_automation_grant_notifications),
            grantedState(checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED),
            SEMANTIC_SETTINGS_AUTOMATION_GRANT_NOTIFICATIONS,
            UiRowTrailing.Nothing,
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                AUTOMATION_NOTIFICATION_PERMISSION_REQUEST_CODE,
            )
        }
    }
    if (
        DikcizAutomationEventType.NotificationPosted in subscribedEvents ||
        DikcizAutomationEventType.NotificationRemoved in subscribedEvents
    ) {
        body.link(
            getString(R.string.dikciz_automation_open_listener),
            grantedState(packageName in NotificationManagerCompat.getEnabledListenerPackages(this)),
            SEMANTIC_SETTINGS_AUTOMATION_OPEN_NOTIFICATION_LISTENER,
            UiRowTrailing.OutsideArrow,
        ) { openAutomationSystemSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }
    }
    if (DikcizAutomationEventType.InterruptionFilter in subscribedEvents) {
        body.link(
            getString(R.string.dikciz_automation_open_notification_policy_access),
            grantedState(getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted),
            SEMANTIC_SETTINGS_AUTOMATION_OPEN_NOTIFICATION_POLICY,
            UiRowTrailing.OutsideArrow,
        ) { openAutomationSystemSettings(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS) }
    }
    body.link(
        getString(R.string.dikciz_automation_open_app_settings),
        getString(R.string.dikciz_access_app_settings_subtitle),
        SEMANTIC_SETTINGS_AUTOMATION_OPEN_APP_SETTINGS,
        UiRowTrailing.OutsideArrow,
    ) { openAutomationAppSettings() }

    body.dangerHeading(getString(R.string.dikciz_stop_all_heading))
    if (auth.valid && auth.configured && !auth.enabled) {
        body.text(getString(R.string.dikciz_stop_all_stopped))
    } else {
        body.text(getString(R.string.dikciz_stop_all_explanation), muted = true)
    }
    body.button(
        getString(R.string.dikciz_stop_all),
        SEMANTIC_SETTINGS_AUTOMATION_STOP_ALL,
        UiButtonKind.Delete,
    ) { confirmStopAllAutomation() }
    val page = settingsPage(getString(R.string.dikciz_settings_access_title), body.view)
    page.setOnShowListener {
        registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_CLOSE, page.closeButton)
        publishAutomationUIRendered()
    }
    showActiveDialog(page, settingsBack = settingsBack) {
        clearAutomationSettingsAccessViews()
        publishAutomationUIRendered()
    }
}

private fun DikcizHomeActivity.privilegedSummary(): String {
    DikcizPrivileged.attach(applicationContext)
    val state = runCatching {
        DikcizPrivilegedCommands.execute(
            applicationContext, DikcizPrivileged.TYPE_GET, JSONObject(),
            DikcizActor.ownerUi("privileged"),
        )
    }.getOrNull() ?: JSONObject()
    fun gate(key: String): String =
        onOff(state.optJSONObject(key)?.optBoolean("enabled") == true)
    return getString(
        R.string.dikciz_access_privileged_subtitle,
        gate("accessibility"),
        gate("notification"),
        gate("shizuku"),
    )
}

internal fun DikcizHomeActivity.showRemoteAccessAuthSettings(settingsBack: SettingsBack = SettingsBack.Clear) {
    val initialStatus = remoteAccessAuth.status()
    val body = SettingsPageBody(this)
    body.text(getString(R.string.dikciz_remote_auth_message), muted = true)
    val summary = body.text(remoteAccessAuthSummary(initialStatus))
    val authEnabled = SwitchCompat(this).apply {
        text = getString(R.string.dikciz_remote_auth_enabled)
        contentDescription = text
        isEnabled = initialStatus.configured && initialStatus.valid
        isChecked = initialStatus.enabled
    }
    body.add(authEnabled)
    val passwordType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    val passwordInput = body.field(getString(R.string.dikciz_remote_auth_password), inputType = passwordType)
    val confirmationInput = body.field(getString(R.string.dikciz_remote_auth_password_confirmation), inputType = passwordType)
    // True only while the switch is set from the saved record.
    var refreshing = false
    fun refreshStatus() {
        val updatedStatus = remoteAccessAuth.status()
        summary.text = remoteAccessAuthSummary(updatedStatus)
        summary.contentDescription = summary.text
        authEnabled.isEnabled = updatedStatus.configured && updatedStatus.valid
        refreshing = true
        try {
            authEnabled.isChecked = updatedStatus.enabled
        } finally {
            refreshing = false
        }
    }
    val saveButton = body.button(
        getString(R.string.dikciz_remote_auth_set_password),
        null,
        UiButtonKind.Filled,
    ) {
        val password = passwordInput.text.toString().toCharArray()
        val confirmation = confirmationInput.text.toString().toCharArray()
        try {
            if (!remoteAccessAuthPasswordsMatch(password, confirmation)) {
                confirmationInput.error = getString(R.string.dikciz_remote_auth_password_mismatch)
                return@button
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
            refreshStatus()
            DikcizMessages.show(this, R.string.dikciz_remote_auth_password_saved)
        } catch (_: DikcizRemoteAccessAuthException) {
            passwordInput.error = getString(R.string.dikciz_remote_auth_password_invalid)
        } finally {
            password.fill(REMOTE_AUTH_PASSWORD_CLEAR_CHARACTER)
            confirmation.fill(REMOTE_AUTH_PASSWORD_CLEAR_CHARACTER)
        }
    }
    val pairingRow = body.link(
        getString(R.string.dikciz_pairing_open),
        getString(R.string.dikciz_pairing_open_subtitle),
        null,
    ) {
        showPairingSettings(
            settingsBack = SettingsBack.To(
                settingsReopen(this::showRemoteAccessAuthSettings),
            ),
        )
    }
    body.armedSwitch(
        getString(R.string.dikciz_pairing_switch),
        getString(R.string.dikciz_pairing_switch_subtitle),
        checked = DikcizPairingSwitch.isOn(this),
        enabled = true,
        semanticID = "policy:pairing:enabled",
    ) {
        val next = !DikcizPairingSwitch.isOn(this)
        if (DikcizPairingSwitch.setOn(this, next)) {
            if (!next) remoteAccessAuth.cancelPairingClaim()
            showRemoteAccessAuthSettings(SettingsBack.Keep)
        }
    }
    val tokensRow = body.link(
        getString(R.string.dikciz_tokens_manage),
        getString(R.string.dikciz_tokens_manage_subtitle),
        null,
    ) {
        var firstTokenDialog = true
        DikcizRemoteTokensSettings(
            this, remoteAccessAuth,
            onReplace = { replaceId, replaceName ->
                showPairingSettings(
                    replaceTokenId = replaceId,
                    replaceName = replaceName,
                    settingsBack = SettingsBack.To(
                        settingsReopen(this::showRemoteAccessAuthSettings),
                    ),
                )
            },
        ) { tokenDialog, views ->
            showActiveDialog(tokenDialog, policyDialog = true, settingsBack = if (firstTokenDialog) {
                SettingsBack.To(settingsReopen(this::showRemoteAccessAuthSettings))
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
    body.dangerHeading(getString(R.string.dikciz_remove_heading))
    val clearButton = body.button(
        getString(R.string.dikciz_remote_auth_clear_password),
        null,
        UiButtonKind.Delete,
    ) {
        confirmRemoval(
            title = getString(R.string.dikciz_remote_auth_clear_title),
            message = getString(R.string.dikciz_remote_auth_clear_message),
            verb = getString(R.string.dikciz_remote_auth_clear_password),
            semanticID = SEMANTIC_REMOTE_AUTH_CLEAR_PASSWORD,
            armed = false,
            policyDialog = true,
            reopen = settingsReopen(this::showRemoteAccessAuthSettings),
        ) {
            try {
                remoteAccessAuth.clearPasswordFromPhone()
                // Auth gone: tear the tsnet node down with it
                // instead of leaving it proxying to 401s.
                restartControlPlanes()
                DikcizMessages.show(this, R.string.dikciz_remote_auth_password_cleared)
            } catch (exception: DikcizRemoteAccessAuthException) {
                DikcizMessages.show(this, exception.message ?: getString(R.string.dikciz_remote_auth_record_error))
            }
        }
    }
    clearButton.isEnabled = initialStatus.configured
    saveButton.contentDescription = saveButton.text
    authEnabled.setOnCheckedChangeListener { _, enabled ->
        if (refreshing) return@setOnCheckedChangeListener
        if (!authEnabled.isPressed) {
            // Refused: nothing is saved, so show what is saved.
            refreshStatus()
            explainRealTouchRequired(authEnabled)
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
            DikcizMessages.show(this, exception.message ?: getString(R.string.dikciz_remote_auth_record_error))
        }
    }
    val page = settingsPage(getString(R.string.dikciz_remote_auth_title), body.view)
    showActiveDialog(
        page,
        settingsBack = settingsBack,
        policyDialog = true,
        onShown = {
            clearRemoteAuthAutomationViews()
            registerAutomationView("remote-auth:tokens", tokensRow)
            registerAutomationView("remote-auth:pairing", pairingRow)
            registerAutomationView(SEMANTIC_REMOTE_AUTH_PASSWORD, passwordInput)
            registerAutomationView(SEMANTIC_REMOTE_AUTH_PASSWORD_CONFIRMATION, confirmationInput)
            registerAutomationView(SEMANTIC_REMOTE_AUTH_ENABLED, authEnabled)
            registerAutomationView(SEMANTIC_REMOTE_AUTH_SET_PASSWORD, saveButton)
            registerAutomationView(SEMANTIC_REMOTE_AUTH_CLEAR_PASSWORD, clearButton)
            registerAutomationView(SEMANTIC_REMOTE_AUTH_CLOSE, page.closeButton)
        },
        onDismiss = {
            if (activeDialog === page) {
                clearRemoteAuthAutomationViews()
            }
        },
    )
}

internal fun DikcizHomeActivity.showTsnetSettings(settingsBack: SettingsBack = SettingsBack.Clear) {
    deregisterPolicySemanticViews()
    val config = DikcizTsnetNode.config(this)
    val body = SettingsPageBody(this)
    body.text(getString(R.string.dikciz_tsnet_message), muted = true)
    val status = body.text(
        DikcizStatusSummary.tsnet(
            resources,
            JSONObject(DikcizTsnetNode.statusJson(this)),
        ),
    )
    val textType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    val hostnameInput = body.field(getString(R.string.dikciz_tsnet_hostname), config.hostname, textType)
    val tagsInput = body.field(getString(R.string.dikciz_tsnet_tags), config.tags, textType)
    val authKeyInput = body.field(
        getString(R.string.dikciz_tsnet_auth_key),
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
    )
    body.armed(
        getString(R.string.dikciz_tsnet_enable),
        "policy:tsnet:enable",
        DikcizButtonRole.Primary,
    ) {
        val hostname = hostnameInput.text.toString().trim()
        val tags = tagsInput.text.toString().trim()
        if (!DikcizTsnetNode.isValidHostname(hostname)) {
            hostnameInput.error = getString(R.string.dikciz_tsnet_invalid_hostname)
            return@armed
        }
        if (!DikcizTsnetNode.isValidTags(tags)) {
            tagsInput.error = getString(R.string.dikciz_tsnet_invalid_tags)
            return@armed
        }
        val authStatus = remoteAccessAuth.status()
        if (!(authStatus.enabled && authStatus.valid)) {
            DikcizMessages.show(this, R.string.dikciz_tsnet_requires_auth, long = true)
            return@armed
        }
        DikcizTsnetNode.saveConfig(
            this,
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
                    resources,
                    JSONObject(DikcizTsnetNode.statusJson(this)),
                )
                status.contentDescription = status.text
            }
        }
    }
    body.armed(
        getString(R.string.dikciz_tsnet_disable),
        "policy:tsnet:disable",
    ) {
        val current = DikcizTsnetNode.config(this)
        DikcizTsnetNode.saveConfig(
            this,
            current.copy(enabled = false),
        )
        // Explicit phone disable: global stop, unguarded
        // (predecessor-owner reason as in tsnetSet).
        DikcizTsnetNode.stopAsync()
        status.text = getString(R.string.dikciz_tsnet_disabled)
        status.contentDescription = status.text
    }
    val page = settingsPage(getString(R.string.dikciz_tsnet_title), body.view)
    showActiveDialog(
        page,
        settingsBack = settingsBack,
        policyDialog = true,
        onDismiss = { authKeyInput.text.clear() },
    )
}

internal fun DikcizHomeActivity.showControlPortsSettings(settingsBack: SettingsBack = SettingsBack.Clear) {
    val initialStatus = controlPorts.status()
    val body = SettingsPageBody(this)
    body.text(getString(R.string.dikciz_control_ports_message), muted = true)
    val summary = body.text(controlPortsSummary(initialStatus))
    val textType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    val listenAddressInput = body.field(
        getString(R.string.dikciz_control_listen_address), initialStatus.listenAddress, textType,
    )
    val websocketPortInput = body.field(
        getString(R.string.dikciz_control_ports_websocket),
        initialStatus.websocketPort.toString(),
        InputType.TYPE_CLASS_NUMBER,
    )
    val mcpPortInput = body.field(
        getString(R.string.dikciz_control_ports_mcp),
        initialStatus.mcpPort.toString(),
        InputType.TYPE_CLASS_NUMBER,
    )
    val keepaliveSwitch = SwitchCompat(this).apply {
        text = getString(R.string.dikciz_control_keepalive_toggle)
        contentDescription = text
        isChecked = initialStatus.keepaliveEnabled &&
            !DikcizControlPlaneService.stopOptOutLatched
        setOnCheckedChangeListener { _, isChecked ->
            try {
                controlPorts.setKeepaliveEnabled(isChecked)
            } catch (_: DikcizControlPortsException) {
                DikcizMessages.show(this@showControlPortsSettings, R.string.dikciz_control_ports_record_error)
                this.isChecked = controlPorts.status().keepaliveEnabled
                return@setOnCheckedChangeListener
            }
            applyKeepalivePreference(isChecked)
        }
    }
    body.add(keepaliveSwitch)
    body.text(getString(R.string.dikciz_control_keepalive_message), muted = true)
    val saveButton = body.button(
        getString(R.string.dikciz_control_ports_save), null, UiButtonKind.Filled,
    ) {
        val websocketPort = websocketPortInput.text.toString().toIntOrNull()
        val mcpPort = mcpPortInput.text.toString().toIntOrNull()
        if (websocketPort == null || mcpPort == null) {
            websocketPortInput.error = getString(R.string.dikciz_control_ports_invalid)
            return@button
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
                return@button
            }
            websocketPortInput.error = getString(
                if (exception.code == DikcizControlPorts.ERROR_PORTS_EQUAL) {
                    R.string.dikciz_control_ports_equal
                } else {
                    R.string.dikciz_control_ports_invalid
                },
            )
            return@button
        }
        applyControlPortsChange(summary)
    }
    val resetButton = body.button(getString(R.string.dikciz_control_ports_reset), null) {
        try {
            controlPorts.resetFromPhone()
        } catch (_: DikcizControlPortsException) {
            DikcizMessages.show(this, R.string.dikciz_control_ports_record_error)
            return@button
        }
        val defaults = controlPorts.status()
        keepaliveSwitch.isChecked = defaults.keepaliveEnabled
        listenAddressInput.setText(defaults.listenAddress)
        websocketPortInput.setText(defaults.websocketPort.toString())
        mcpPortInput.setText(defaults.mcpPort.toString())
        applyControlPortsChange(summary)
    }
    val page = settingsPage(getString(R.string.dikciz_control_ports_title), body.view)
    showActiveDialog(
        page,
        settingsBack = settingsBack,
        policyDialog = true,
        onShown = {
            clearControlPortsAutomationViews()
            registerAutomationView(SEMANTIC_CONTROL_PORTS_LISTEN_ADDRESS, listenAddressInput)
            registerAutomationView(SEMANTIC_CONTROL_PORTS_WEBSOCKET, websocketPortInput)
            registerAutomationView(SEMANTIC_CONTROL_PORTS_MCP, mcpPortInput)
            registerAutomationView(SEMANTIC_CONTROL_PORTS_KEEPALIVE, keepaliveSwitch)
            registerAutomationView(SEMANTIC_CONTROL_PORTS_SAVE, saveButton)
            registerAutomationView(SEMANTIC_CONTROL_PORTS_RESET, resetButton)
            registerAutomationView(SEMANTIC_CONTROL_PORTS_CLOSE, page.closeButton)
        },
        onDismiss = {
            if (activeDialog === page) {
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
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)?.let { resetButton ->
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
    val widgetRows = mutableMapOf<HtmlHomeWidget, android.view.View>()
    val body = SettingsPageBody(this)
    if (widgets.isEmpty()) {
        body.text(getString(R.string.dikciz_html_widget_manager_empty))
    } else {
        widgets.forEach { widget ->
            widgetRows[widget] = body.link(
                widget.title,
                getString(
                    R.string.dikciz_widget_manager_row,
                    page.widgetAddress(widget).persistedValue,
                    widget.id,
                ),
                null,
            ) { showEditHtmlWidgetDialog(page.id, widget) }
        }
    }
    val manager = settingsPage(getString(R.string.dikciz_html_widget_manager_title), body.view)
    showActiveDialog(
        manager,
        onShown = {
            clearWidgetEditorAutomationViews()
            widgetRows.forEach { (widget, row) ->
                registerWidgetEditorAutomationView(
                    widgetEditorSemanticID(widget.id, SEMANTIC_EDITOR_OPEN),
                    row,
                )
            }
        },
        onDismiss = this@showHtmlWidgetManager::clearWidgetEditorAutomationViews,
    )
}
