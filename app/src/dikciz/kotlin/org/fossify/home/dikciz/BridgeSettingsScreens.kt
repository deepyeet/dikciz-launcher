package org.fossify.home.dikciz

// Settings screens moved from DikcizSettingsDialogs.kt (P3a-T2).
// PL-7.5a/7.6: kit pages, one state per row, removing verbs in
// their own section at the end. Semantic IDs and the real-touch
// verbs (policyDialogButton) are unchanged.

import kotlin.math.roundToInt
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import org.fossify.home.R
import org.json.JSONArray
import org.json.JSONObject
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.BRIDGE_TERMUX_PERMISSION_REQUEST_CODE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.BRIDGE_TASKER_PERMISSION_REQUEST_CODE
import org.fossify.home.dikciz.ui.UiField

/** A verb that removes something, asked about before it runs. */
private class Removal(
    val label: String,
    val semanticID: String,
    val title: String,
    val message: String,
    val verb: String,
    val action: () -> Unit,
)

/** The removing verbs of a page: red, in one section, last. */
private fun DikcizHomeActivity.removalSection(
    body: SettingsPageBody,
    removals: List<Removal>,
    reopen: () -> Unit,
) {
    if (removals.isEmpty()) return
    body.dangerHeading(getString(R.string.dikciz_remove_heading))
    for (removal in removals) {
        body.armed(removal.label, removal.semanticID, DikcizButtonRole.Destructive) {
            confirmRemoval(
                title = removal.title,
                message = removal.message,
                verb = removal.verb,
                semanticID = removal.semanticID,
                armed = true,
                reopen = reopen,
                action = removal.action,
            )
        }
    }
}

internal fun DikcizHomeActivity.runBridgeTest(row: DikcizBridgeUx.Row) {
    fun show(text: String) = showBridgesSettings(
        settingsBack = SettingsBack.Keep,
        testResult = text,
        resultBridge = row.bridge,
    )
    val blocked = row.test.blockedReason
    if (blocked != null) {
        show(getString(R.string.dikciz_bridge_test_blocked, row.title, blocked))
        return
    }
    fun execute(type: String, request: JSONObject): JSONObject =
        DikcizBridgeCommands.execute(
            applicationContext, type, request,
            DikcizActor.ownerUi("bridges"),
        )
    fun resultText(result: Result<JSONObject>, failed: Int): String =
        DikcizBridgeUx.testResultText(
            resources,
            row.test.action,
            result.getOrNull(),
            result.exceptionOrNull()?.let {
                DikcizUserErrors.message(resources, it, getString(failed))
            },
        )
    when (row.test.action) {
        DikcizBridgeUx.TestAction.MuseOpen -> {
            val result = runCatching {
                execute(
                    DikcizBridges.TYPE_MUSE_OPEN,
                    JSONObject().put("action", "launch"),
                )
            }
            DikcizMessages.show(
                this,
                resultText(result, R.string.dikciz_bridge_muse_failed),
                long = true,
            )
        }
        DikcizBridgeUx.TestAction.TermuxEcho -> {
            show(getString(R.string.dikciz_bridge_termux_running))
            Thread {
                val result = runCatching {
                    execute(
                        DikcizBridges.TYPE_TERMUX_RUN,
                        JSONObject()
                            .put("path", DikcizBridgeUx.TERMUX_ECHO_PATH)
                            .put("args", JSONArray().put(DikcizBridgeUx.TERMUX_ECHO_TEXT))
                            .put("background", true)
                            .put("waitForResult", true)
                            .put("timeoutMilliseconds", 15_000),
                    )
                }
                val text = resultText(result, R.string.dikciz_bridge_termux_failed)
                mainHandler.post {
                    if (!isFinishing && !isDestroyed) show(text)
                }
            }.apply {
                name = "frecency-bridge-test"
                isDaemon = true
            }.start()
        }
        DikcizBridgeUx.TestAction.TaskerRun -> {
            // Owner-named test task only; never invent one.
            val taskField = UiField(this).configure(
                label = getString(R.string.dikciz_tasker_task_hint),
            )
            DikcizDialogs.builder(this)
                .setTitle(R.string.dikciz_tasker_task_title)
                .setMessage(R.string.dikciz_tasker_task_message)
                .setView(taskField)
                .setPositiveButton(R.string.dikciz_tasker_task_run) { _, _ ->
                    val taskName = taskField.input.text.toString().trim()
                    if (taskName.isEmpty()) {
                        show(getString(R.string.dikciz_tasker_task_empty))
                    } else {
                        runTaskerTestTask(taskName)
                    }
                }
                .setNegativeButton(R.string.dikciz_dialog_close, null)
                .show()
        }
        DikcizBridgeUx.TestAction.ShareInbox -> {
            val result = runCatching {
                execute(DikcizBridges.TYPE_SHARE_INBOX_LIST, JSONObject())
            }
            show(resultText(result, R.string.dikciz_bridge_inbox_failed))
        }
    }
}

internal fun DikcizHomeActivity.showTaskerProxyPairDialog() {
    val tokenField = UiField(this).configure(
        label = getString(R.string.dikciz_tasker_token_hint),
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
    )
    tokenField.input.contentDescription =
        getString(R.string.dikciz_tasker_token_description)
    DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_tasker_pair_title)
        .setMessage(R.string.dikciz_tasker_pair_message)
        .setView(tokenField)
        .setPositiveButton(R.string.dikciz_tasker_pair_verb) { _, _ ->
            val entered = tokenField.input.text.toString()
            taskerProxyAsync(getString(R.string.dikciz_tasker_pairing)) {
                DikcizTaskerProxy.pair(entered)
                getString(R.string.dikciz_tasker_paired)
            }
        }
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .show()
}

internal fun DikcizHomeActivity.showTaskerWritePrefixDialog(
    input: DikcizBridgeUx.Input,
) {
    val prefixField = UiField(this).configure(
        label = getString(R.string.dikciz_tasker_prefix_description),
        value = input.taskerWritePrefix,
    )
    prefixField.input.hint = getString(R.string.dikciz_tasker_prefix_hint)
    fun show(text: String) = showBridgesSettings(
        settingsBack = SettingsBack.Keep,
        testResult = text,
        resultBridge = DikcizBridges.BRIDGE_TASKER,
    )
    DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_tasker_prefix_title)
        .setMessage(R.string.dikciz_tasker_prefix_message)
        .setView(prefixField)
        .setPositiveButton(R.string.dikciz_dialog_save) { _, _ ->
            val entered = prefixField.input.text.toString()
            val error = DikcizBridges.taskerWritePrefixError(entered)
            if (error != null) {
                show(error)
            } else {
                bridgesUpdateFromUi(
                    JSONObject().put(
                        "tasker",
                        JSONObject().put("writePrefix", entered),
                    ),
                )
                val now = getString(R.string.dikciz_tasker_prefix_now, entered)
                show(
                    if (entered.isEmpty()) {
                        now + " " + getString(R.string.dikciz_tasker_prefix_disabled)
                    } else {
                        now
                    },
                )
            }
        }
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .show()
}

internal fun DikcizHomeActivity.showBridgesSettings(
    settingsBack: SettingsBack = SettingsBack.Clear,
    testResult: String? = null,
    resultBridge: String? = null,
) {
    DikcizBridges.attach(applicationContext)
    deregisterPolicySemanticViews()
    fun read(type: String): JSONObject? = runCatching {
        DikcizBridgeCommands.execute(
            applicationContext, type, JSONObject(),
            DikcizActor.ownerUi("bridges"),
        )
    }.getOrNull()
    val state = read(DikcizBridges.TYPE_GET) ?: JSONObject()
    val inboxCount = read(DikcizBridges.TYPE_SHARE_INBOX_LIST)?.optInt("count") ?: 0
    val input = bridgeUxInput(state, inboxCount)
    val rows = DikcizBridgeUx.rows(resources, input).associateBy { it.bridge }
    val corrupt = state.optBoolean("corrupt")
    val body = SettingsPageBody(this)
    if (corrupt) body.text(getString(R.string.dikciz_bridges_corrupt))
    body.text(getString(R.string.dikciz_bridges_intro), muted = true)
    if (testResult != null && resultBridge == null) body.text(testResult)
    for (bridge in DikcizBridges.BRIDGES) {
        bridgeSection(
            body = body,
            row = rows.getValue(bridge),
            input = input,
            section = state.optJSONObject(bridge) ?: JSONObject(),
            result = testResult.takeIf { resultBridge == bridge },
        )
    }
    val removals = mutableListOf<Removal>()
    if (input.taskerProxyConfigured) {
        removals += Removal(
            label = getString(R.string.dikciz_tasker_forget_proxy),
            semanticID = "policy:bridges:tasker:proxy-forget",
            title = getString(R.string.dikciz_tasker_forget_title),
            message = getString(R.string.dikciz_tasker_forget_message),
            verb = getString(R.string.dikciz_tasker_forget_verb),
            action = { forgetTaskerProxyToken() },
        )
    }
    if (corrupt) {
        removals += Removal(
            label = getString(R.string.dikciz_bridge_reset),
            semanticID = "policy:bridges:reset",
            title = getString(R.string.dikciz_bridge_reset_title),
            message = getString(R.string.dikciz_bridge_reset_message),
            verb = getString(R.string.dikciz_reset_verb),
        ) {
            bridgesUpdateFromUi(JSONObject().put("reset", true))
        }
    }
    removalSection(body, removals) {
        showBridgesSettings(settingsBack = SettingsBack.Keep)
    }
    showActiveDialog(
        settingsPage(getString(R.string.dikciz_bridges_title), body.view),
        policyDialog = true,
        settingsBack = settingsBack,
    )
}

private fun DikcizHomeActivity.bridgeSection(
    body: SettingsPageBody,
    row: DikcizBridgeUx.Row,
    input: DikcizBridgeUx.Input,
    section: JSONObject,
    result: String?,
) {
    val bridge = row.bridge
    val enabled = section.optBoolean("enabled")
    body.heading(row.title)
    body.status(
        title = row.title,
        detail = row.whatChanged,
        state = getString(DikcizBridgeUx.state(input, bridge).label),
    )
    body.armed(
        getString(
            if (enabled) R.string.dikciz_bridge_turn_off else R.string.dikciz_bridge_turn_on,
            row.title,
        ),
        "policy:bridges:$bridge:toggle",
    ) {
        bridgesUpdateFromUi(
            JSONObject().put(bridge, JSONObject().put("enabled", !enabled)),
        )
        val now = bridgeUxInput(
            JSONObject().put(bridge, JSONObject().put("enabled", !enabled)),
            input.shareInboxCount,
        )
        showBridgesSettings(
            settingsBack = SettingsBack.Keep,
            testResult = if (enabled) {
                getString(R.string.dikciz_bridge_now_off, row.title, "").trim()
            } else {
                getString(
                    R.string.dikciz_bridge_now_on,
                    row.title,
                    DikcizBridgeUx.possibleNow(resources, now, bridge),
                )
            },
            resultBridge = bridge,
        )
    }
    // One sentence of what is possible now, then the test.
    val sentence = result
        ?: if (enabled) DikcizBridgeUx.possibleNow(resources, input, bridge) else null
    sentence?.let { body.text(it) }
    body.armed(row.test.label, "policy:bridges:$bridge:test") {
        runBridgeTest(row)
    }
    bridgeGrantRoutes(body, bridge, input)
    body.text(getString(R.string.dikciz_bridge_where_line, row.whereAppears), muted = true)
    body.text(
        getString(R.string.dikciz_bridge_prerequisites, row.checklistText(resources)),
        muted = true,
    )
    if (bridge == DikcizBridges.BRIDGE_TERMUX) {
        body.link(
            getString(R.string.dikciz_termux_open_checklist),
            getString(R.string.dikciz_settings_row_termux_subtitle),
            null,
        ) {
            showTermuxSettings(
                settingsBack = SettingsBack.To {
                    showBridgesSettings(settingsBack = SettingsBack.Keep)
                },
            )
        }
    }
    if (bridge == DikcizBridges.BRIDGE_MUSE) {
        // G9: where text and links are sent, chosen here.
        val assistant = DikcizAssistantChoice.read(this)
        body.text(
            assistant.component?.let {
                getString(R.string.dikciz_assistant_current_chosen, it)
            } ?: getString(R.string.dikciz_assistant_current_default),
            muted = true,
        )
        body.link(
            getString(R.string.dikciz_assistant_choose),
            getString(R.string.dikciz_assistant_choose_subtitle),
            null,
        ) {
            showAssistantChoiceSettings()
        }
    }
    if (bridge == DikcizBridges.BRIDGE_SHARE) {
        body.text(DikcizBridgeUx.shareInboxText(resources, input.shareInboxCount))
    }
    suspendedHolders(body, bridge, row.title, section.optJSONArray("suspendedHolders"))
    if (bridge == DikcizBridges.BRIDGE_TASKER) taskerExtras(body, input)
}

private fun DikcizHomeActivity.suspendedHolders(
    body: SettingsPageBody,
    bridge: String,
    title: String,
    suspended: JSONArray?,
) {
    if (suspended == null || suspended.length() == 0) return
    val holders = (0 until suspended.length())
        .map { suspended.optString(it) }
        .filter { DikcizBridgeCommands.isHolderId(it) }
    fun reaffirm(ids: List<String>) {
        if (ids.isNotEmpty()) {
            bridgesUpdateFromUi(
                JSONObject().put("reaffirmHolders", JSONArray(ids.map { "$bridge:$it" })),
            )
        }
        showBridgesSettings(settingsBack = SettingsBack.Keep)
    }
    body.text(getString(R.string.dikciz_bridge_suspended))
    for (holder in holders) {
        body.armed(
            getString(R.string.dikciz_bridge_reaffirm, holder),
            "policy:bridges:$bridge:reaffirm:$holder",
        ) { reaffirm(listOf(holder)) }
    }
    body.armed(
        getString(R.string.dikciz_bridge_reaffirm_all, title),
        "policy:bridges:$bridge:reaffirm",
    ) { reaffirm(holders) }
}

/**
 * Grant routes for the other apps' permissions. Termux: only when
 * the installed build defines RUN_COMMAND (F-Droid/GitHub); the
 * Google Play build has no such permission, so a Grant button or
 * app-settings route would be a dead end.
 */
private fun DikcizHomeActivity.bridgeGrantRoutes(
    body: SettingsPageBody,
    bridge: String,
    input: DikcizBridgeUx.Input,
) {
    fun appSettings(semanticID: String) {
        body.armed(getString(R.string.dikciz_open_app_settings), semanticID) {
            activeDialog?.dismiss()
            openAutomationAppSettings()
        }
    }
    if (bridge == DikcizBridges.BRIDGE_TERMUX &&
        !input.termuxPermissionGranted &&
        input.termuxRunCommandApiAvailable
    ) {
        body.armed(
            getString(R.string.dikciz_grant_termux),
            "policy:bridges:termux:grant-permission",
        ) {
            requestBridgePermission(
                DikcizBridges.TERMUX_PERMISSION,
                BRIDGE_TERMUX_PERMISSION_REQUEST_CODE,
            )
        }
        appSettings("policy:bridges:termux:app-settings")
    }
    if (bridge == DikcizBridges.BRIDGE_TASKER && !input.taskerPermissionGranted) {
        body.armed(
            getString(R.string.dikciz_grant_tasker),
            "policy:bridges:tasker:grant-permission",
        ) {
            requestBridgePermission(
                DikcizBridges.TASKER_PERMISSION,
                BRIDGE_TASKER_PERMISSION_REQUEST_CODE,
            )
        }
        appSettings("policy:bridges:tasker:app-settings")
    }
}

private fun DikcizHomeActivity.taskerExtras(
    body: SettingsPageBody,
    input: DikcizBridgeUx.Input,
) {
    body.armed(
        getString(R.string.dikciz_tasker_export),
        "policy:bridges:tasker:proxy-export",
    ) { exportTaskerProxyProject() }
    body.armed(
        getString(R.string.dikciz_tasker_pair_title),
        "policy:bridges:tasker:proxy-pair",
    ) { showTaskerProxyPairDialog() }
    if (input.taskerProxyConfigured) {
        body.armed(
            getString(R.string.dikciz_tasker_test_proxy),
            "policy:bridges:tasker:proxy-test",
        ) { testTaskerProxy() }
        body.armed(
            getString(R.string.dikciz_tasker_rotate_proxy),
            "policy:bridges:tasker:proxy-rotate",
        ) { rotateTaskerProxyToken() }
    }
    body.armed(
        getString(
            if (input.taskerWriteEnabled) {
                R.string.dikciz_tasker_writes_turn_off
            } else {
                R.string.dikciz_tasker_writes_turn_on
            },
        ),
        "policy:bridges:tasker:write-toggle",
    ) {
        bridgesUpdateFromUi(
            JSONObject().put(
                "tasker",
                JSONObject().put("writeEnabled", !input.taskerWriteEnabled),
            ),
        )
        showBridgesSettings(
            settingsBack = SettingsBack.Keep,
            testResult = if (input.taskerWriteEnabled) {
                getString(R.string.dikciz_tasker_writes_now_off)
            } else {
                getString(R.string.dikciz_tasker_writes_now_on, input.taskerWritePrefix)
            },
            resultBridge = DikcizBridges.BRIDGE_TASKER,
        )
    }
    body.armed(
        getString(R.string.dikciz_tasker_set_prefix, input.taskerWritePrefix),
        "policy:bridges:tasker:write-prefix",
    ) { showTaskerWritePrefixDialog(input) }
}

internal fun DikcizHomeActivity.showNotificationPolicyPicker(
    initialQuery: String = "",
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    DikcizPrivileged.attach(applicationContext)
    deregisterPolicySemanticViews()
    val policy = DikcizPrivileged.notificationPolicy()
    val launchable = DikcizAppCatalogue.load(
        packageManager, packageName,
    ).distinctBy { it.component.packageName }
        .map { it.label to it.component.packageName }
    val known = launchable.map { it.second }.toSet()
    val extra = DikcizNotificationPolicyUx
        .configuredPackages(policy)
        .filter { it !in known }
        .map { appLabelForPackage(it) to it }
    val allApps = launchable + extra
    val iconSize = (40 * resources.displayMetrics.density).roundToInt()
    val listContainer = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }
    var query = initialQuery
    fun renderList() {
        listContainer.removeAllViews()
        val rows = DikcizNotificationPolicyUx.pickerApps(
            resources, allApps, policy, query,
        )
        val note = SettingsPageBody(this)
        if (rows.isEmpty()) {
            note.text(getString(R.string.dikciz_picker_no_match, query))
        }
        for (row in rows.take(100)) {
            val button = styledPolicyButton(
                "${row.label}\n${row.summary}",
                "policy:privileged:notification:app:" + row.packageName,
                DikcizButtonRole.Neutral,
            ) {
                showNotificationPolicyEditor(
                    row.packageName,
                    SettingsBack.To {
                        showNotificationPolicyPicker(query, SettingsBack.Keep)
                    },
                )
            }
            appIconCache.packageIcon(row.packageName, iconSize)
                ?.let { icon ->
                    icon.setBounds(0, 0, iconSize, iconSize)
                    button.setCompoundDrawablesRelative(icon, null, null, null)
                    button.compoundDrawablePadding =
                        (12 * resources.displayMetrics.density).toInt()
                }
            button.gravity = Gravity.START or Gravity.CENTER_VERTICAL
            note.add(button)
        }
        if (rows.size > 100) {
            note.text(getString(R.string.dikciz_picker_truncated, rows.size))
        }
        listContainer.addView(
            note.view,
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    }
    val body = SettingsPageBody(this)
    body.text(getString(R.string.dikciz_picker_intro))
    val search = body.field(
        label = getString(R.string.dikciz_picker_search),
        value = initialQuery,
        semanticID = "policy:privileged:notification:search",
    )
    search.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(
            s: CharSequence?, start: Int, count: Int, after: Int,
        ) = Unit

        override fun onTextChanged(
            s: CharSequence?, start: Int, before: Int, count: Int,
        ) = Unit

        override fun afterTextChanged(s: Editable?) {
            query = s?.toString().orEmpty()
            renderList()
        }
    })
    body.view.addView(listContainer)
    renderList()
    showActiveDialog(
        settingsPage(getString(R.string.dikciz_picker_title), body.view),
        policyDialog = true,
        settingsBack = settingsBack,
    )
}

internal fun DikcizHomeActivity.showNotificationPolicyEditor(
    packageName: String,
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    DikcizPrivileged.attach(applicationContext)
    deregisterPolicySemanticViews()
    val policy = DikcizPrivileged.notificationPolicy()
    val app = DikcizNotificationPolicyUx.appPolicy(policy, packageName)
    val label = appLabelForPackage(packageName)
    fun apply(updated: DikcizNotificationPolicyUx.AppPolicy) {
        privilegedUpdateFromUi(
            DikcizNotificationPolicyUx.patch(policy, updated),
        )
        showNotificationPolicyEditor(packageName, SettingsBack.Keep)
    }
    val body = SettingsPageBody(this)
    body.text(getString(R.string.dikciz_editor_intro, label, packageName))
    for (mode in listOf(
        DikcizPrivileged.MODE_METADATA,
        DikcizPrivileged.MODE_FULL,
        DikcizPrivileged.MODE_HIDDEN,
    )) {
        val selected = app.mode == mode
        val modeLabel = DikcizNotificationPolicyUx.modeLabel(resources, mode)
        body.armed(
            if (selected) getString(R.string.dikciz_editor_selected, modeLabel) else modeLabel,
            "policy:privileged:notification:mode:$packageName:$mode",
        ) {
            if (!selected) apply(app.copy(mode = mode))
        }
        body.text(
            DikcizNotificationPolicyUx.modeExplanation(resources, mode),
            muted = true,
        )
    }
    body.text(getString(R.string.dikciz_editor_separate))
    fun toggle(
        name: String,
        allowed: Boolean,
        on: Int,
        off: Int,
        detail: Int,
        updated: DikcizNotificationPolicyUx.AppPolicy,
    ) {
        body.armed(
            getString(if (allowed) on else off),
            "policy:privileged:notification:toggle:$packageName:$name",
        ) { apply(updated) }
        body.text(getString(detail), muted = true)
    }
    toggle(
        "reply", app.replyAllowed,
        R.string.dikciz_editor_reply_on, R.string.dikciz_editor_reply_off,
        R.string.dikciz_editor_reply_detail,
        app.copy(replyAllowed = !app.replyAllowed),
    )
    toggle(
        "action", app.actionsAllowed,
        R.string.dikciz_editor_actions_on, R.string.dikciz_editor_actions_off,
        R.string.dikciz_editor_actions_detail,
        app.copy(actionsAllowed = !app.actionsAllowed),
    )
    toggle(
        "media", app.mediaAllowed,
        R.string.dikciz_editor_media_on, R.string.dikciz_editor_media_off,
        R.string.dikciz_editor_media_detail,
        app.copy(mediaAllowed = !app.mediaAllowed),
    )
    if (!app.isDefault) {
        removalSection(
            body,
            listOf(
                Removal(
                    label = getString(R.string.dikciz_editor_reset),
                    semanticID = "policy:privileged:notification:reset:$packageName",
                    title = getString(R.string.dikciz_editor_reset_title, label),
                    message = getString(R.string.dikciz_editor_reset_message),
                    verb = getString(R.string.dikciz_reset_verb),
                ) {
                    privilegedUpdateFromUi(
                        DikcizNotificationPolicyUx.patch(
                            policy,
                            DikcizNotificationPolicyUx.AppPolicy(
                                packageName = packageName,
                                mode = DikcizPrivileged.MODE_METADATA,
                                replyAllowed = false,
                                actionsAllowed = false,
                                mediaAllowed = false,
                            ),
                        ),
                    )
                },
            ),
        ) {
            showNotificationPolicyEditor(packageName, SettingsBack.Keep)
        }
    }
    showActiveDialog(
        settingsPage(label, body.view),
        policyDialog = true,
        settingsBack = settingsBack,
    )
}

/** One gated feature as the privileged page sees it. */
// detekt: a row description, built once per feature with named arguments
@Suppress("LongParameterList")
private class Gate(
    val feature: String,
    val heading: Int,
    val enable: Int,
    val disable: Int,
    val possible: Int,
    val enabled: Boolean,
    val accessGranted: Boolean,
    val detail: String,
    val suspended: JSONArray?,
)

/** What one gate row says (7.5a). */
internal fun privilegedGateState(
    corrupt: Boolean,
    enabled: Boolean,
    accessGranted: Boolean,
): DikcizBridgeUx.State = when {
    corrupt -> DikcizBridgeUx.State.Broken
    !enabled -> DikcizBridgeUx.State.Off
    !accessGranted -> DikcizBridgeUx.State.PermissionMissing
    else -> DikcizBridgeUx.State.On
}

private fun DikcizHomeActivity.gateSection(
    body: SettingsPageBody,
    gate: Gate,
    corrupt: Boolean,
    result: String?,
) {
    val feature = gate.feature
    val state = privilegedGateState(corrupt, gate.enabled, gate.accessGranted)
    body.heading(getString(gate.heading))
    body.status(
        title = getString(R.string.dikciz_privileged_remote_gate),
        detail = gate.detail,
        state = getString(state.label),
    )
    fun rerender(text: String? = null) = showPrivilegedSettings(
        settingsBack = SettingsBack.Keep,
        result = text?.let { feature to it },
    )
    body.armed(
        getString(if (gate.enabled) gate.disable else gate.enable),
        "policy:privileged:$feature:toggle",
    ) {
        privilegedUpdateFromUi(
            JSONObject().put(feature, JSONObject().put("enabled", !gate.enabled)),
        )
        rerender()
    }
    val possible = gate.enabled.takeIf { it }?.let { getString(gate.possible) }
    (result ?: possible)?.let { body.text(it) }
    body.armed(
        getString(R.string.dikciz_gate_test),
        "policy:privileged:$feature:test",
    ) {
        rerender(
            when {
                !gate.enabled -> getString(R.string.dikciz_gate_test_off)
                !gate.accessGranted -> getString(R.string.dikciz_gate_test_android_missing)
                else -> getString(R.string.dikciz_gate_test_passed)
            },
        )
    }
    val suspended = gate.suspended ?: return
    if (suspended.length() == 0) return
    val holders = (0 until suspended.length())
        .map { suspended.optString(it) }
        .filter { DikcizPrivilegedCommands.isHolderId(it) }
    fun reaffirm(ids: List<String>) {
        if (ids.isNotEmpty()) {
            privilegedUpdateFromUi(
                JSONObject().put("reaffirmHolders", JSONArray(ids.map { "$feature:$it" })),
            )
        }
        rerender()
    }
    body.text(getString(R.string.dikciz_gate_suspended, feature, suspended.toString()))
    for (holder in holders) {
        body.armed(
            getString(R.string.dikciz_bridge_reaffirm, holder),
            "policy:privileged:$feature:reaffirm:$holder",
        ) { reaffirm(listOf(holder)) }
    }
    body.armed(
        getString(R.string.dikciz_gate_reaffirm_all, feature),
        "policy:privileged:$feature:reaffirm",
    ) { reaffirm(holders) }
}

internal fun DikcizHomeActivity.showPrivilegedSettings(
    settingsBack: SettingsBack = SettingsBack.Clear,
    result: Pair<String, String>? = null,
) {
    DikcizPrivileged.attach(applicationContext)
    deregisterPolicySemanticViews()
    val state = runCatching {
        DikcizPrivilegedCommands.execute(
            applicationContext,
            DikcizPrivileged.TYPE_GET,
            JSONObject(),
            DikcizActor.ownerUi("privileged"),
        )
    }.getOrNull() ?: JSONObject()
    val accessibility = state.optJSONObject("accessibility") ?: JSONObject()
    val notification = state.optJSONObject("notification") ?: JSONObject()
    val shizuku = state.optJSONObject("shizuku") ?: JSONObject()
    val shizukuLive = shizuku.optJSONObject("live") ?: JSONObject()
    val corrupt = state.optBoolean("corrupt")
    val androidEnabled = accessibility.optBoolean("androidEnabled")
    val listenerAccess = notification.optBoolean("androidListenerAccess")
    val body = SettingsPageBody(this)
    if (corrupt) body.text(getString(R.string.dikciz_privileged_corrupt))
    body.text(getString(R.string.dikciz_privileged_intro), muted = true)

    gateSection(
        body,
        Gate(
            feature = "accessibility",
            heading = R.string.dikciz_privileged_accessibility,
            enable = R.string.dikciz_gate_enable_accessibility,
            disable = R.string.dikciz_gate_disable_accessibility,
            possible = R.string.dikciz_gate_possible_accessibility,
            enabled = accessibility.optBoolean("enabled"),
            accessGranted = androidEnabled,
            detail = getString(
                if (androidEnabled) {
                    R.string.dikciz_privileged_android_on
                } else {
                    R.string.dikciz_privileged_android_off
                },
            ),
            suspended = accessibility.optJSONArray("suspendedHolders"),
        ),
        corrupt,
        result?.takeIf { it.first == "accessibility" }?.second,
    )
    body.armed(
        getString(R.string.dikciz_open_accessibility_settings),
        "policy:privileged:accessibility:android-settings",
    ) {
        openAutomationSystemSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS)
    }
    body.armed(
        getString(R.string.dikciz_p4_restricted_button),
        "policy:privileged:restricted-settings-help",
    ) {
        showRestrictedSettingsHelp()
    }

    gateSection(
        body,
        Gate(
            feature = "notification",
            heading = R.string.dikciz_privileged_notifications,
            enable = R.string.dikciz_gate_enable_notification,
            disable = R.string.dikciz_gate_disable_notification,
            possible = R.string.dikciz_gate_possible_notification,
            enabled = notification.optBoolean("enabled"),
            accessGranted = listenerAccess,
            detail = getString(
                if (listenerAccess) {
                    R.string.dikciz_privileged_listener_on
                } else {
                    R.string.dikciz_privileged_listener_off
                },
            ),
            suspended = notification.optJSONArray("suspendedHolders"),
        ),
        corrupt,
        result?.takeIf { it.first == "notification" }?.second,
    )
    body.armed(
        getString(R.string.dikciz_open_listener_settings),
        "policy:privileged:notification:android-settings",
    ) {
        openAutomationSystemSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    }

    gateSection(
        body,
        Gate(
            feature = "shizuku",
            heading = R.string.dikciz_privileged_shizuku,
            enable = R.string.dikciz_gate_enable_shizuku,
            disable = R.string.dikciz_gate_disable_shizuku,
            possible = R.string.dikciz_gate_possible_shizuku,
            enabled = shizuku.optBoolean("enabled"),
            accessGranted = shizukuLive.optString("state") ==
                DikcizShizukuClient.STATE_READY,
            detail = shizukuLive.optString(
                "detail", getString(R.string.dikciz_privileged_state_unknown),
            ),
            suspended = shizuku.optJSONArray("suspendedHolders"),
        ),
        corrupt,
        result?.takeIf { it.first == "shizuku" }?.second,
    )
    shizukuRoutes(body)

    val corruptRemovals = if (corrupt) {
        listOf(
            Removal(
                label = getString(R.string.dikciz_gate_reset),
                semanticID = "policy:privileged:reset",
                title = getString(R.string.dikciz_gate_reset_title),
                message = getString(R.string.dikciz_gate_reset_message),
                verb = getString(R.string.dikciz_reset_verb),
            ) {
                privilegedUpdateFromUi(JSONObject().put("reset", true))
            },
        )
    } else {
        emptyList()
    }
    val widgetRemovals = notificationPolicySection(body, notification)
    removalSection(body, widgetRemovals + corruptRemovals) {
        showPrivilegedSettings(settingsBack = SettingsBack.Keep)
    }
    showActiveDialog(
        settingsPage(getString(R.string.dikciz_privileged_title), body.view),
        policyDialog = true,
        settingsBack = settingsBack,
    )
}

private fun DikcizHomeActivity.shizukuRoutes(body: SettingsPageBody) {
    body.armed(
        getString(R.string.dikciz_shizuku_request),
        "policy:privileged:shizuku:request-permission",
    ) {
        val requested = DikcizShizukuClient.requestPermission(applicationContext)
        DikcizMessages.show(
            this,
            if (requested) {
                getString(R.string.dikciz_shizuku_prompt)
            } else {
                DikcizShizukuClient.status(applicationContext).detail
            },
            long = true,
        )
    }
    body.armed(
        getString(R.string.dikciz_shizuku_open_manager),
        "policy:privileged:shizuku:manager",
    ) {
        val intent = packageManager.getLaunchIntentForPackage(DikcizShizukuClient.PACKAGE)
        if (intent != null) {
            runCatching { startActivity(intent) }
                .onFailure {
                    DikcizMessages.show(
                        this,
                        getString(R.string.dikciz_shizuku_manager_failed),
                        long = true,
                    )
                }
        } else {
            DikcizMessages.show(
                this, getString(R.string.dikciz_shizuku_not_installed), long = true,
            )
        }
    }
}

/**
 * Notification policy authoring (0.56.0): plain summary, app
 * picker and per-app editor, then the important-widget
 * enrolments. Returns the removing verbs for the last section.
 */
private fun DikcizHomeActivity.notificationPolicySection(
    body: SettingsPageBody,
    notification: JSONObject,
): List<Removal> {
    val policy = notification.optJSONObject("policy") ?: JSONObject()
    val livePolicy = DikcizPrivileged.notificationPolicy()
    val configured = DikcizNotificationPolicyUx.configuredPackages(livePolicy)
    val back = SettingsBack.To { showPrivilegedSettings(settingsBack = SettingsBack.Keep) }
    body.heading(getString(R.string.dikciz_notif_by_app_title))
    body.text(getString(R.string.dikciz_notif_by_app_intro), muted = true)
    body.text(getString(R.string.dikciz_privileged_configured_count, configured.size))
    for (line in DikcizNotificationPolicyUx.summaryLines(
        resources, livePolicy, ::appLabelForPackage,
    )) {
        body.text(line)
    }
    for (configuredPackage in configured.sortedBy { appLabelForPackage(it).lowercase() }) {
        body.armed(
            getString(R.string.dikciz_notif_edit_app, appLabelForPackage(configuredPackage)),
            "policy:privileged:notification:edit:$configuredPackage",
        ) {
            showNotificationPolicyEditor(configuredPackage, back)
        }
    }
    body.armed(
        getString(R.string.dikciz_notif_choose_app),
        "policy:privileged:notification:pick-app",
    ) {
        showNotificationPolicyPicker(settingsBack = back)
    }
    val proposedAction = notification.optJSONArray("proposedActionAllowedApps")
    if (proposedAction != null && proposedAction.length() > 0) {
        val proposedLabels = (0 until proposedAction.length())
            .map { proposedAction.optString(it) }
            .filter { it.isNotEmpty() }
            .map { appLabelForPackage(it) }
        body.text(
            getString(R.string.dikciz_notif_proposals, proposedLabels.joinToString(", ")),
        )
        body.armed(
            getString(R.string.dikciz_notif_accept_proposals),
            "policy:privileged:notification:accept-proposals",
        ) {
            val merged = JSONArray().apply {
                val current = policy.optJSONArray("actionAllowedApps")
                val seen = mutableSetOf<String>()
                for (array in listOf(current, proposedAction)) {
                    if (array == null) continue
                    for (i in 0 until array.length()) {
                        val value = array.optString(i)
                        if (seen.add(value)) put(value)
                    }
                }
            }
            privilegedUpdateFromUi(
                JSONObject().put(
                    "notificationPolicy",
                    JSONObject().put("actionAllowedApps", merged),
                ),
            )
            showPrivilegedSettings(settingsBack = SettingsBack.Keep)
        }
    }
    return importantWidgetsSection(body, livePolicy)
}

/**
 * Important-widget enrolment: pick from placed widgets instead of
 * typing an address.
 */
private fun DikcizHomeActivity.importantWidgetsSection(
    body: SettingsPageBody,
    policy: DikcizPrivileged.NotificationPolicy,
): List<Removal> {
    body.heading(getString(R.string.dikciz_important_title))
    body.text(getString(R.string.dikciz_important_intro), muted = true)
    val enrolled = policy.importantWidgetAddresses.sorted()
    if (enrolled.isEmpty()) body.text(getString(R.string.dikciz_important_none))
    fun write(addresses: List<String>) {
        privilegedUpdateFromUi(
            JSONObject().put(
                "notificationPolicy",
                JSONObject().put("importantWidgetAddresses", JSONArray(addresses)),
            ),
        )
    }
    val removals = enrolled.map { address ->
        body.text(getString(R.string.dikciz_important_enrolled, address))
        Removal(
            label = getString(R.string.dikciz_important_remove, address),
            semanticID = "policy:privileged:notification:remove-widget:$address",
            title = getString(R.string.dikciz_important_remove_title, address),
            message = getString(R.string.dikciz_important_remove_message),
            verb = getString(R.string.dikciz_remove_verb),
        ) { write(enrolled - address) }
    }
    val candidates = homeConfiguration?.let {
        DikcizDataSurfaceUiPatch.consentCandidates(it)
    }.orEmpty()
        .filter { it.first !in enrolled }
    if (candidates.isEmpty() && enrolled.isEmpty()) {
        body.text(getString(R.string.dikciz_important_no_widgets))
    }
    for ((address, title) in candidates.take(64)) {
        body.armed(
            if (title.isNotEmpty()) {
                getString(R.string.dikciz_important_enrol_titled, address, title)
            } else {
                getString(R.string.dikciz_important_enrol, address)
            },
            "policy:privileged:notification:enrol-widget:$address",
        ) {
            write(enrolled + address)
            showPrivilegedSettings(settingsBack = SettingsBack.Keep)
        }
    }
    return removals
}

internal fun DikcizHomeActivity.showDataSurfaceSettings(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    DikcizDataSurface.attach(applicationContext)
    deregisterPolicySemanticViews()
    val state = runCatching {
        DikcizDataSurfaceCommands.execute(
            applicationContext,
            DikcizDataSurface.TYPE_GET,
            JSONObject(),
            DikcizActor.ownerUi("dataSurface"),
        )
    }.getOrNull() ?: JSONObject()
    val revision = state.optString("revision").takeIf { it.isNotEmpty() }
    val corrupt = state.optBoolean("corrupt")
    val body = SettingsPageBody(this)
    if (corrupt) body.text(getString(R.string.dikciz_data_corrupt))
    body.text(getString(R.string.dikciz_data_intro), muted = true)
    dataDomainsSection(body, state.optJSONArray("enrolments") ?: JSONArray(), corrupt, revision)
    val removals = mutableListOf<Removal>()
    removals += dataConsentsSection(
        body, state.optJSONArray("widgetConsents") ?: JSONArray(), revision,
    )
    val indexRemovals = fileIndexSection(
        body, state.optJSONObject("fileIndex") ?: JSONObject(), revision,
    )
    removals += indexRemovals
    if (corrupt) {
        removals += Removal(
            label = getString(R.string.dikciz_data_reset),
            semanticID = "policy:dataSurface:reset",
            title = getString(R.string.dikciz_data_reset_title),
            message = getString(R.string.dikciz_data_reset_message),
            verb = getString(R.string.dikciz_reset_verb),
        ) {
            dataSurfaceUpdateFromUi(JSONObject().put("reset", true))
        }
    }
    removalSection(body, removals) {
        showDataSurfaceSettings(settingsBack = SettingsBack.Keep)
    }
    showActiveDialog(
        settingsPage(getString(R.string.dikciz_data_title), body.view),
        policyDialog = true,
        settingsBack = settingsBack,
    )
}

private fun DikcizHomeActivity.dataDomainsSection(
    body: SettingsPageBody,
    enrolments: JSONArray,
    corrupt: Boolean,
    revision: String?,
) {
    body.heading(getString(R.string.dikciz_data_domains_title))
    val rows = (0 until enrolments.length()).mapNotNull { enrolments.optJSONObject(it) }
    for (row in rows) {
        dataDomainStatus(body, row, corrupt)
        val domain = row.optString("domain")
        for (write in listOf(false, true)) {
            val enrolled = row.optBoolean(if (write) "writeEnrolled" else "readEnrolled")
            val verb = if (write) "write" else "read"
            val label = when {
                write && enrolled -> R.string.dikciz_data_disable_write
                write -> R.string.dikciz_data_enable_write
                enrolled -> R.string.dikciz_data_disable_read
                else -> R.string.dikciz_data_enable_read
            }
            body.armed(
                getString(label, domain),
                "policy:dataSurface:enrol:$domain:$verb",
            ) {
                val entry = JSONObject()
                    .put("domain", domain)
                    .put("read", row.optBoolean("readEnrolled"))
                    .put("write", row.optBoolean("writeEnrolled"))
                entry.put(verb, !enrolled)
                dataSurfaceUpdateFromUi(
                    JSONObject().put("enrolments", JSONArray().put(entry)),
                    revision,
                )
                showDataSurfaceSettings(settingsBack = SettingsBack.Keep)
            }
        }
        DikcizPermissionUx.forDomain(domain)?.let { uxDomain ->
            dataGrantButton(body, uxDomain, row.optBoolean("readEnrolled"))
        }
    }
}

/** Visible granted state, permanent denial included. */
private fun DikcizHomeActivity.dataDomainStatus(
    body: SettingsPageBody,
    row: JSONObject,
    corrupt: Boolean,
) {
    val domain = row.optString("domain")
    val enrolled = row.optBoolean("readEnrolled")
    val uxDomain = DikcizPermissionUx.forDomain(domain)
    if (uxDomain == null) {
        body.status(
            title = domain,
            detail = getString(
                R.string.dikciz_data_domain_line,
                getString(
                    if (enrolled) {
                        R.string.dikciz_data_read_enrolled
                    } else {
                        R.string.dikciz_data_read_off
                    },
                ),
                getString(
                    if (row.optBoolean("writeEnrolled")) {
                        R.string.dikciz_data_read_enrolled
                    } else {
                        R.string.dikciz_data_read_off
                    },
                ),
                getString(
                    when {
                        !row.optBoolean("readPermissionDeclared") ->
                            R.string.dikciz_data_perm_not_declared
                        row.optBoolean("readPermissionGranted") ->
                            R.string.dikciz_data_perm_granted
                        else -> R.string.dikciz_data_perm_not_granted
                    },
                ),
            ),
        )
        return
    }
    val grantState = DikcizPermissionUx.grantState(this, uxDomain)
    val name = getString(uxDomain.plainName).replaceFirstChar { it.uppercaseChar() }
    body.status(
        title = name,
        detail = DikcizPermissionUx.statusLine(resources, uxDomain, enrolled, grantState),
        state = getString(
            privilegedGateState(
                corrupt,
                enrolled,
                grantState == DikcizPermissionUx.GrantState.Granted,
            ).label,
        ),
    )
}

/**
 * One-tap grant: enrol read + Android permission together, so a
 * blocked agenda/contacts widget is fixed from here without
 * hunting two switches. Permanently denied permissions deep-link
 * Android app settings instead of requesting into silence.
 */
private fun DikcizHomeActivity.dataGrantButton(
    body: SettingsPageBody,
    uxDomain: DikcizPermissionUx.Domain,
    enrolled: Boolean,
) {
    val grantState = DikcizPermissionUx.grantState(this, uxDomain)
    val label = DikcizPermissionUx.actionLabel(resources, uxDomain, enrolled, grantState)
        ?: return
    body.armed(label, "policy:dataSurface:grant:${uxDomain.domain}") {
        when (DikcizPermissionUx.action(enrolled, grantState)) {
            DikcizPermissionUx.Action.OpenAppSettings -> {
                if (!enrolled) {
                    enrolDomainReading(uxDomain)
                }
                DikcizMessages.show(
                    this,
                    DikcizPermissionUx.statusLine(
                        resources, uxDomain, enrolled = true, state = grantState,
                    ),
                    long = true,
                )
                openAutomationAppSettings()
            }
            DikcizPermissionUx.Action.Request ->
                requestDomainPermission(uxDomain)
            DikcizPermissionUx.Action.EnrolAndRequest ->
                turnOnDomainReading(uxDomain)
            DikcizPermissionUx.Action.None -> Unit
        }
    }
}

/**
 * Per-widget consent authoring. Addresses are the real H/V
 * spelling (1H1V-<widgetId>); the picker lists placed HTML
 * widgets so the owner never has to type one from memory.
 */
private fun DikcizHomeActivity.dataConsentsSection(
    body: SettingsPageBody,
    consents: JSONArray,
    revision: String?,
): List<Removal> {
    fun write(address: String, kind: String, enabled: Boolean) {
        dataSurfaceUpdateFromUi(
            DikcizDataSurfaceUiPatch.consentPatch(address, kind, enabled),
            revision,
        )
    }
    fun removal(address: String, kind: String, label: String, semanticID: String, title: String) =
        Removal(
            label = label,
            semanticID = semanticID,
            title = title,
            message = getString(R.string.dikciz_data_revoke_message, kind),
            verb = getString(R.string.dikciz_data_revoke_verb),
        ) { write(address, kind, false) }

    body.heading(getString(R.string.dikciz_data_consents_title))
    body.text(getString(R.string.dikciz_data_consents_count, consents.length()))
    if (DikcizStatusSummary.consentLines(resources, consents).isEmpty()) {
        body.text(getString(R.string.dikciz_data_consents_none))
    }
    val removals = mutableListOf<Removal>()
    for (index in 0 until consents.length()) {
        val row = consents.optJSONObject(index) ?: continue
        val address = row.optString("widgetAddress")
        val kind = row.optString("kind")
        if (address.isBlank() || kind.isBlank()) continue
        body.text(
            DikcizStatusSummary.consentLines(resources, JSONArray().put(row))
                .firstOrNull()
                ?: getString(R.string.dikciz_consent_line, address, kind),
        )
        removals += removal(
            address,
            kind,
            getString(R.string.dikciz_data_revoke, kind, address),
            "policy:dataSurface:consent:revoke:$address:$kind",
            getString(R.string.dikciz_data_revoke_title, kind, address),
        )
    }
    body.text(getString(R.string.dikciz_data_add_consent))
    val address = body.field(
        label = getString(R.string.dikciz_data_address_hint),
        semanticID = "policy:dataSurface:consent:address",
    )
    val kind = body.field(
        label = getString(R.string.dikciz_data_kind_hint),
        value = DikcizDataSurface.PROJECTION_KINDS.first(),
        semanticID = "policy:dataSurface:consent:kind",
    )
    for (choice in DikcizDataSurface.PROJECTION_KINDS) {
        body.armed(
            getString(R.string.dikciz_data_kind_choice, choice),
            "policy:dataSurface:consent:kind:$choice",
        ) { kind.setText(choice) }
    }
    val candidates = homeConfiguration?.let {
        DikcizDataSurfaceUiPatch.consentCandidates(it)
    }.orEmpty()
    if (candidates.isEmpty()) body.text(getString(R.string.dikciz_data_no_widgets))
    for ((candidate, title) in candidates.take(64)) {
        body.armed(
            if (title.isNotEmpty()) {
                getString(R.string.dikciz_data_pick_titled, candidate, title)
            } else {
                getString(R.string.dikciz_data_pick, candidate)
            },
            "policy:dataSurface:consent:pick:$candidate",
        ) { address.setText(candidate) }
    }
    body.armed(
        getString(R.string.dikciz_data_consent_add),
        "policy:dataSurface:consent:add",
    ) {
        write(address.text.toString(), kind.text.toString(), true)
        showDataSurfaceSettings(settingsBack = SettingsBack.Keep)
    }
    // The form's revoke reads its fields at tap time, so it asks
    // from here rather than from a prepared Removal.
    body.armed(
        getString(R.string.dikciz_data_consent_remove),
        "policy:dataSurface:consent:remove",
        DikcizButtonRole.Destructive,
    ) {
        val pickedAddress = address.text.toString()
        val pickedKind = kind.text.toString()
        confirmRemoval(
            title = getString(R.string.dikciz_data_consent_remove_title),
            message = getString(R.string.dikciz_data_revoke_message, pickedKind),
            verb = getString(R.string.dikciz_data_revoke_verb),
            semanticID = "policy:dataSurface:consent:remove",
            armed = true,
            reopen = { showDataSurfaceSettings(settingsBack = SettingsBack.Keep) },
        ) { write(pickedAddress, pickedKind, false) }
    }
    return removals
}

/** File index authoring. Status roots are objects; the patch carries paths. */
private fun DikcizHomeActivity.fileIndexSection(
    body: SettingsPageBody,
    fileIndex: JSONObject,
    revision: String?,
): List<Removal> {
    fun write(patch: JSONObject) {
        dataSurfaceUpdateFromUi(patch, revision)
    }
    val enabled = fileIndex.optBoolean("enabled")
    val roots = DikcizDataSurfaceUiPatch.rootStrings(fileIndex)
    body.heading(getString(R.string.dikciz_data_index_title))
    body.status(
        title = getString(R.string.dikciz_data_index_title),
        detail = getString(
            R.string.dikciz_data_index_status,
            fileIndex.optJSONArray("roots")?.length() ?: 0,
            fileIndex.optInt("indexedEntries"),
            getString(
                if (fileIndex.optBoolean("stale")) R.string.dikciz_yes else R.string.dikciz_no,
            ),
        ),
        state = getString(if (enabled) R.string.dikciz_state_on else R.string.dikciz_state_off),
    )
    body.text(
        getString(
            R.string.dikciz_data_index_intro,
            roots.joinToString("\n").ifEmpty { getString(R.string.dikciz_data_consents_none) },
        ),
    )
    val root = body.field(
        label = getString(R.string.dikciz_data_root_hint),
        semanticID = "policy:dataSurface:fileIndex:root",
    )
    for (preset in listOf(
        "/storage/emulated/0/Download",
        "/storage/emulated/0/Documents",
        "/storage/emulated/0/DCIM",
    )) {
        body.armed(
            getString(R.string.dikciz_data_root_choice, preset),
            "policy:dataSurface:fileIndex:root:$preset",
        ) { root.setText(preset) }
    }
    body.armed(
        getString(R.string.dikciz_data_add_root),
        "policy:dataSurface:fileIndex:addRoot",
    ) {
        write(DikcizDataSurfaceUiPatch.rootsPatch(fileIndex, root.text.toString(), true))
        showDataSurfaceSettings(settingsBack = SettingsBack.Keep)
    }
    body.armed(
        getString(R.string.dikciz_data_remove_root),
        "policy:dataSurface:fileIndex:removeRoot",
        DikcizButtonRole.Destructive,
    ) {
        val picked = root.text.toString()
        confirmRemoval(
            title = getString(R.string.dikciz_data_remove_root_title),
            message = getString(R.string.dikciz_data_remove_root_message, picked),
            verb = getString(R.string.dikciz_remove_verb),
            semanticID = "policy:dataSurface:fileIndex:removeRoot",
            armed = true,
            reopen = { showDataSurfaceSettings(settingsBack = SettingsBack.Keep) },
        ) { write(DikcizDataSurfaceUiPatch.rootsPatch(fileIndex, picked, false)) }
    }
    if (!enabled) {
        body.armed(
            getString(R.string.dikciz_data_index_enable),
            "policy:dataSurface:fileIndex:toggle",
        ) {
            write(DikcizDataSurfaceUiPatch.fileIndexEnabledPatch(true))
            showDataSurfaceSettings(settingsBack = SettingsBack.Keep)
        }
    }
    body.armed(
        getString(R.string.dikciz_data_index_rebuild),
        "policy:dataSurface:fileIndex:rebuild",
    ) {
        runCatching {
            DikcizDataSurfaceCommands.execute(
                applicationContext,
                DikcizDataSurface.TYPE_FILE_INDEX_REBUILD,
                JSONObject(),
                DikcizActor.ownerUi("dataSurface"),
            )
        }.onFailure { exception ->
            DikcizMessages.show(
                this,
                DikcizUserErrors.message(
                    resources,
                    exception, getString(R.string.dikciz_data_index_rebuild_failed),
                ),
                long = true,
            )
        }
        showDataSurfaceSettings(settingsBack = SettingsBack.Keep)
    }
    if (!enabled) return emptyList()
    return listOf(
        Removal(
            label = getString(R.string.dikciz_data_index_disable),
            semanticID = "policy:dataSurface:fileIndex:toggle",
            title = getString(R.string.dikciz_data_index_disable_title),
            message = getString(R.string.dikciz_data_index_disable_message),
            verb = getString(R.string.dikciz_data_index_disable_verb),
        ) { write(DikcizDataSurfaceUiPatch.fileIndexEnabledPatch(false)) },
    )
}

/**
 * G9 picker: every exported handler for shared text, plus the
 * default. Choosing saves `launcher.assistant` at once; the
 * default clears it. Archive protection and notification
 * counts do not follow this choice.
 */
internal fun DikcizHomeActivity.showAssistantChoiceSettings() {
    val body = SettingsPageBody(this)
    val current = DikcizAssistantChoice.read(this).component
    body.link(
        getString(R.string.dikciz_assistant_use_default),
        getString(R.string.dikciz_assistant_current_default),
        null,
    ) {
        DikcizAssistantChoice.save(this, null)
        showBridgesSettings(settingsBack = SettingsBack.Keep)
    }
    val intent = android.content.Intent(
        android.content.Intent.ACTION_SEND,
    ).setType("text/plain")
    val handlers = runCatching {
        packageManager.queryIntentActivities(intent, 0)
            .filter { it.activityInfo.exported }
            .map {
                android.content.ComponentName(
                    it.activityInfo.packageName, it.activityInfo.name,
                ) to it.loadLabel(packageManager).toString()
            }
            .distinctBy { it.first.flattenToString() }
            .sortedBy { it.second.lowercase() }
    }.getOrDefault(emptyList())
    if (handlers.isEmpty()) {
        body.text(getString(R.string.dikciz_assistant_none))
    }
    for ((component, label) in handlers) {
        if (FrecencyPackages.isOwn(component.packageName)) continue
        val flat = component.flattenToString()
        body.link(label, flat, null) {
            DikcizAssistantChoice.save(this, component)
            showBridgesSettings(settingsBack = SettingsBack.Keep)
        }
        if (flat == current) {
            body.text(
                getString(
                    R.string.dikciz_assistant_current_chosen, flat,
                ),
                muted = true,
            )
        }
    }
    showActiveDialog(
        settingsPage(getString(R.string.dikciz_assistant_title), body.view),
        policyDialog = true,
        settingsBack = SettingsBack.To {
            showBridgesSettings(settingsBack = SettingsBack.Keep)
        },
    )
}
