package org.fossify.home.dikciz

// Settings screens moved from DikcizSettingsDialogs.kt (P3a-T2).
// Mechanical move: bodies verbatim, receiver is the Activity;
// no behavior change.

import kotlin.math.roundToInt
import android.app.AlertDialog
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import org.fossify.home.R
import org.json.JSONArray
import org.json.JSONObject
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.BRIDGE_TERMUX_PERMISSION_REQUEST_CODE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.BRIDGE_TASKER_PERMISSION_REQUEST_CODE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.NO_PADDING

internal fun DikcizHomeActivity.runBridgeTest(row: DikcizBridgeUx.Row) {
    val blocked = row.test.blockedReason
    if (blocked != null) {
        showBridgesSettings(
            settingsBack = SettingsBack.Keep,
            testResult = "${row.title} test cannot run yet: " +
                blocked,
        )
        return
    }
    fun execute(type: String, request: JSONObject): JSONObject =
        DikcizBridgeCommands.execute(
            applicationContext, type, request,
            DikcizActor.ownerUi("bridges"),
        )
    when (row.test.action) {
        DikcizBridgeUx.TestAction.MuseOpen -> {
            val result = runCatching {
                execute(
                    DikcizBridges.TYPE_MUSE_OPEN,
                    JSONObject().put("action", "launch"),
                )
            }
            Toast.makeText(
                this,
                DikcizBridgeUx.testResultText(
                    row.test.action,
                    result.getOrNull(),
                    result.exceptionOrNull()?.let {
                        DikcizUserErrors.message(
                            it, "Muse could not be opened",
                        )
                    },
                ),
                Toast.LENGTH_LONG,
            ).show()
        }
        DikcizBridgeUx.TestAction.TermuxEcho -> {
            showBridgesSettings(
                settingsBack = SettingsBack.Keep,
                testResult = "Termux test running: echo…",
            )
            Thread {
                val result = runCatching {
                    execute(
                        DikcizBridges.TYPE_TERMUX_RUN,
                        JSONObject()
                            .put(
                                "path",
                                DikcizBridgeUx.TERMUX_ECHO_PATH,
                            )
                            .put(
                                "args",
                                JSONArray().put(
                                    DikcizBridgeUx
                                        .TERMUX_ECHO_TEXT,
                                ),
                            )
                            .put("background", true)
                            .put("waitForResult", true)
                            .put("timeoutMilliseconds", 15_000),
                    )
                }
                val text = DikcizBridgeUx.testResultText(
                    row.test.action,
                    result.getOrNull(),
                    result.exceptionOrNull()?.let {
                        DikcizUserErrors.message(
                            it, "Termux test failed",
                        )
                    },
                )
                mainHandler.post {
                    if (!isFinishing && !isDestroyed) {
                        showBridgesSettings(
                            settingsBack = SettingsBack.Keep,
                            testResult = text,
                        )
                    }
                }
            }.apply {
                name = "frecency-bridge-test"
                isDaemon = true
            }.start()
        }
        DikcizBridgeUx.TestAction.TaskerRun -> {
            // Owner-named test task only; never invent one.
            val taskField = EditText(this).apply {
                hint = "Tasker task name"
                contentDescription = "Tasker task name"
                setSingleLine(true)
            }
            DikcizDialogs.builder(this)
                .setTitle("Run which task?")
                .setMessage(
                    "Enter a task name exactly as it " +
                        "appears in Tasker. The bridge " +
                        "runs any named task while its " +
                        "gate is on.",
                )
                .setView(taskField)
                .setPositiveButton("Run") { _, _ ->
                    val taskName =
                        taskField.text.toString().trim()
                    if (taskName.isEmpty()) {
                        showBridgesSettings(
                            settingsBack = SettingsBack.Keep,
                            testResult = "Tasker test " +
                                "cannot run yet: no test " +
                                "task name was entered.",
                        )
                    } else {
                        runTaskerTestTask(taskName)
                    }
                }
                .setNegativeButton(
                    R.string.dikciz_dialog_close, null,
                )
                .show()
        }
        DikcizBridgeUx.TestAction.ShareInbox -> {
            val result = runCatching {
                execute(
                    DikcizBridges.TYPE_SHARE_INBOX_LIST,
                    JSONObject(),
                )
            }
            showBridgesSettings(
                settingsBack = SettingsBack.Keep,
                testResult = DikcizBridgeUx.testResultText(
                    row.test.action,
                    result.getOrNull(),
                    result.exceptionOrNull()?.let {
                        DikcizUserErrors.message(
                            it, "Share inbox could not be read",
                        )
                    },
                ),
            )
        }
    }
}

internal fun DikcizHomeActivity.showTaskerProxyPairDialog() {
    val tokenField = EditText(this).apply {
        hint = "Token from TaskerMCP.Setup"
        contentDescription = "TaskerMCP proxy token"
        setSingleLine(true)
        inputType = android.text.InputType
            .TYPE_CLASS_TEXT or android.text.InputType
            .TYPE_TEXT_VARIATION_PASSWORD
    }
    DikcizDialogs.builder(this)
        .setTitle("Pair proxy token")
        .setMessage(
            "Run TaskerMCP.Setup in Tasker first, then " +
                "paste the token it shows. Pairing rotates " +
                "it immediately: the shown/clipboard token " +
                "dies and only the rotated token is stored, " +
                "in Frecency private storage.",
        )
        .setView(tokenField)
        .setPositiveButton("Pair") { _, _ ->
            val entered = tokenField.text.toString()
            taskerProxyAsync("Pairing proxy token...") {
                DikcizTaskerProxy.pair(entered)
            }
        }
        .setNegativeButton(
            R.string.dikciz_dialog_close, null,
        )
        .show()
}

internal fun DikcizHomeActivity.showTaskerWritePrefixDialog(
    input: DikcizBridgeUx.Input,
) {
    val prefixField = EditText(this).apply {
        hint = "MCP_"
        contentDescription = "Tasker write prefix"
        setSingleLine(true)
        setText(input.taskerWritePrefix)
    }
    DikcizDialogs.builder(this)
        .setTitle("Tasker write prefix")
        .setMessage(
            "taskerPut/Delete may only create, replace " +
                "or delete tasks/profiles whose name " +
                "starts with this prefix. It must end " +
                "with a separator (_, . or -), e.g. " +
                "MCP_. Empty disables put/delete " +
                "entirely. Whole-config import ignores " +
                "the prefix and uses snapshot-sha " +
                "confirmation instead.",
        )
        .setView(prefixField)
        .setPositiveButton("Save") { _, _ ->
            val entered = prefixField.text.toString()
            val error =
                DikcizBridges.taskerWritePrefixError(entered)
            if (error != null) {
                showBridgesSettings(
                    settingsBack = SettingsBack.Keep,
                    testResult = error,
                )
            } else {
                bridgesUpdateFromUi(
                    JSONObject().put(
                        "tasker",
                        JSONObject().put(
                            "writePrefix", entered,
                        ),
                    ),
                )
                showBridgesSettings(
                    settingsBack = SettingsBack.Keep,
                    testResult = "Tasker write prefix " +
                        "is now \"" + entered + "\"." +
                        if (entered.isEmpty()) {
                            " Put/delete are disabled."
                        } else {
                            ""
                        },
                )
            }
        }
        .setNegativeButton(
            R.string.dikciz_dialog_close, null,
        )
        .show()
}

internal fun DikcizHomeActivity.showBridgesSettings(
    settingsBack: SettingsBack = SettingsBack.Clear,
    testResult: String? = null,
) {
    DikcizBridges.attach(applicationContext)
    deregisterPolicySemanticViews()
    val state = runCatching {
        DikcizBridgeCommands.execute(
            applicationContext,
            DikcizBridges.TYPE_GET,
            JSONObject(),
            DikcizActor.ownerUi("bridges"),
        )
    }.getOrNull() ?: JSONObject()
    val inbox = runCatching {
        DikcizBridgeCommands.execute(
            applicationContext,
            DikcizBridges.TYPE_SHARE_INBOX_LIST,
            JSONObject(),
            DikcizActor.ownerUi("bridges"),
        )
    }.getOrNull()
    val inboxCount = inbox?.optInt("count") ?: 0
    val input = bridgeUxInput(state, inboxCount)
    val rows = DikcizBridgeUx.rows(input)
        .associateBy { it.bridge }
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        fun label(textValue: String) {
            addView(TextView(this@showBridgesSettings).apply {
                text = textValue
                contentDescription = textValue
            })
        }
        label(buildString {
            if (state.optBoolean("corrupt")) {
                append("Bridge state is CORRUPT and fails ")
                append("closed. Reset below to recover.\n")
            }
            append("Bridges are off until turned on here. ")
            append("Turning one on suspends pre-existing ")
            append("scoped grant holders until you ")
            append("reaffirm them below.")
            if (testResult != null) {
                append("\n\n").append(testResult)
            }
        })
        for (bridge in DikcizBridges.BRIDGES) {
            val section = state.optJSONObject(bridge) ?: JSONObject()
            val row = rows.getValue(bridge)
            val enabled = section.optBoolean("enabled")
            val suspended = section.optJSONArray("suspendedHolders")
            label(
                "${row.title}: " +
                    if (enabled) "on" else "off",
            )
            label(row.whatChanged)
            label("Where it appears: ${row.whereAppears}")
            label("Prerequisites:\n${row.checklistText()}")
            if (bridge == DikcizBridges.BRIDGE_SHARE) {
                label(DikcizBridgeUx.shareInboxText(inboxCount))
            }
            if (suspended != null && suspended.length() > 0) {
                label(
                    "Suspended dormant holders (grants from " +
                        "before this bridge was turned on):",
                )
                for (index in 0 until suspended.length()) {
                    val holder = suspended.optString(index)
                    if (!DikcizBridgeCommands.isHolderId(holder)) {
                        continue
                    }
                    addView(
                        policyDialogButton(
                            "Reaffirm $holder",
                            "policy:bridges:$bridge:reaffirm:$holder",
                        ) {
                            bridgesUpdateFromUi(
                                JSONObject().put(
                                    "reaffirmHolders",
                                    JSONArray()
                                        .put("$bridge:$holder"),
                                ),
                            )
                            showBridgesSettings(settingsBack = SettingsBack.Keep)
                        },
                    )
                }
                addView(
                    policyDialogButton(
                        "Reaffirm all ${row.title} holders",
                        "policy:bridges:$bridge:reaffirm",
                    ) {
                        val entries = JSONArray()
                        for (index in 0 until suspended.length()) {
                            val holder = suspended.optString(index)
                            if (DikcizBridgeCommands
                                    .isHolderId(holder)
                            ) {
                                entries.put("$bridge:$holder")
                            }
                        }
                        if (entries.length() > 0) {
                            bridgesUpdateFromUi(
                                JSONObject().put(
                                    "reaffirmHolders", entries,
                                ),
                            )
                        }
                        showBridgesSettings(settingsBack = SettingsBack.Keep)
                    },
                )
            }
            addView(
                policyDialogButton(
                    if (enabled) {
                        "Turn off ${row.title}"
                    } else {
                        "Turn on ${row.title}"
                    },
                    "policy:bridges:$bridge:toggle",
                ) {
                    bridgesUpdateFromUi(
                        JSONObject().put(
                            bridge,
                            JSONObject().put("enabled", !enabled),
                        ),
                    )
                    showBridgesSettings(
                        settingsBack = SettingsBack.Keep,
                        testResult = "${row.title} is now " +
                            if (enabled) {
                                "off. ${row.whatChanged}"
                            } else {
                                "on. Check the prerequisites " +
                                    "above, then run the test."
                            },
                    )
                },
            )
            // Grant routes for the other apps' permissions.
            // Termux: only when the installed build defines
            // RUN_COMMAND (F-Droid/GitHub). The Google Play
            // build has no such permission, so a Grant
            // button / app-settings route is a dead end;
            // the checklist above explains the variant
            // switch instead.
            if (bridge == DikcizBridges.BRIDGE_TERMUX &&
                !input.termuxPermissionGranted &&
                input.termuxRunCommandApiAvailable
            ) {
                addView(policyDialogButton(
                    "Grant Termux permission",
                    "policy:bridges:termux:grant-permission",
                ) {
                    requestBridgePermission(
                        DikcizBridges.TERMUX_PERMISSION,
                        BRIDGE_TERMUX_PERMISSION_REQUEST_CODE,
                    )
                })
                addView(policyDialogButton(
                    "Open Frecency app settings",
                    "policy:bridges:termux:app-settings",
                ) {
                    activeDialog?.dismiss()
                    openAutomationAppSettings()
                })
            }
            if (bridge == DikcizBridges.BRIDGE_TASKER &&
                !input.taskerPermissionGranted
            ) {
                addView(policyDialogButton(
                    "Grant Tasker permission",
                    "policy:bridges:tasker:grant-permission",
                ) {
                    requestBridgePermission(
                        DikcizBridges.TASKER_PERMISSION,
                        BRIDGE_TASKER_PERMISSION_REQUEST_CODE,
                    )
                })
                addView(policyDialogButton(
                    "Open Frecency app settings",
                    "policy:bridges:tasker:app-settings",
                ) {
                    activeDialog?.dismiss()
                    openAutomationAppSettings()
                })
            }
            if (bridge == DikcizBridges.BRIDGE_TASKER) {
                addView(policyDialogButton(
                    "Export TaskerMCP project file",
                    "policy:bridges:tasker:proxy-export",
                ) { exportTaskerProxyProject() })
                addView(policyDialogButton(
                    "Pair proxy token",
                    "policy:bridges:tasker:proxy-pair",
                ) { showTaskerProxyPairDialog() })
                if (input.taskerProxyConfigured) {
                    addView(policyDialogButton(
                        "Test proxy",
                        "policy:bridges:tasker:proxy-test",
                    ) { testTaskerProxy() })
                    addView(policyDialogButton(
                        "Rotate proxy token",
                        "policy:bridges:tasker:proxy-rotate",
                    ) { rotateTaskerProxyToken() })
                    addView(policyDialogButton(
                        "Forget proxy token",
                        "policy:bridges:tasker:proxy-forget",
                    ) { forgetTaskerProxyToken() })
                }
                addView(policyDialogButton(
                    if (input.taskerWriteEnabled) {
                        "Turn off Tasker config writes"
                    } else {
                        "Turn on Tasker config writes"
                    },
                    "policy:bridges:tasker:write-toggle",
                ) {
                    bridgesUpdateFromUi(
                        JSONObject().put(
                            "tasker",
                            JSONObject().put(
                                "writeEnabled",
                                !input.taskerWriteEnabled,
                            ),
                        ),
                    )
                    showBridgesSettings(
                        settingsBack = SettingsBack.Keep,
                        testResult = if (
                            input.taskerWriteEnabled
                        ) {
                            "Tasker config writes are now " +
                                "off. Put/delete/import " +
                                "refuse before any socket."
                        } else {
                            "Tasker config writes are now " +
                                "ON (prefix " +
                                input.taskerWritePrefix +
                                "). Writes report " +
                                "persisted=false until " +
                                "saved in the Tasker editor."
                        },
                    )
                })
                addView(policyDialogButton(
                    "Set Tasker write prefix (" +
                        input.taskerWritePrefix + ")",
                    "policy:bridges:tasker:write-prefix",
                ) { showTaskerWritePrefixDialog(input) })
            }
            addView(
                policyDialogButton(
                    row.test.label,
                    "policy:bridges:$bridge:test",
                ) {
                    runBridgeTest(row)
                },
            )
        }
        if (state.optBoolean("corrupt")) {
            addView(
                policyDialogButton(
                    "Reset bridge state",
                    "policy:bridges:reset",
                ) {
                    bridgesUpdateFromUi(
                        JSONObject().put("reset", true),
                    )
                    showBridgesSettings(settingsBack = SettingsBack.Keep)
                },
            )
        }
    }
    val scroll = android.widget.ScrollView(this).apply {
        addView(form)
    }
    val dialog = DikcizDialogs.builder(this)
        .setTitle("Bridges")
        .setView(scroll)
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(dialog, policyDialog = true, settingsBack = settingsBack)
}

internal fun DikcizHomeActivity.showNotificationPolicyPicker(initialQuery: String = "") {
    DikcizPrivileged.attach(applicationContext)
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
    lateinit var dialog: AlertDialog
    fun renderList(query: String) {
        listContainer.removeAllViews()
        val rows = DikcizNotificationPolicyUx.pickerApps(
            allApps, policy, query,
        )
        if (rows.isEmpty()) {
            listContainer.addView(TextView(this).apply {
                text = "No apps match \"$query\"."
                contentDescription = text
            })
            return
        }
        for (row in rows.take(100)) {
            val button = policyDialogButton(
                "${row.label}\n${row.summary}",
                "policy:privileged:notification:app:" +
                    row.packageName,
            ) {
                dialog.dismiss()
                showNotificationPolicyEditor(row.packageName) {
                    showNotificationPolicyPicker(query)
                }
            }
            appIconCache.packageIcon(row.packageName, iconSize)
                ?.let { icon ->
                    icon.setBounds(0, 0, iconSize, iconSize)
                    button.setCompoundDrawables(
                        icon, null, null, null,
                    )
                    button.compoundDrawablePadding =
                        (12 * resources.displayMetrics.density)
                            .toInt()
                }
            button.gravity = Gravity.START or
                Gravity.CENTER_VERTICAL
            listContainer.addView(button)
        }
        if (rows.size > 100) {
            listContainer.addView(TextView(this).apply {
                text = "Showing 100 of ${rows.size} apps — " +
                    "search to narrow the list."
                contentDescription = text
            })
        }
    }
    val search = EditText(this).apply {
        hint = "Search apps"
        contentDescription = "Search apps"
        setSingleLine(true)
        setText(initialQuery)
        setSelection(text.length)
    }
    registerAutomationView(
        "policy:privileged:notification:search", search,
    )
    search.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(
            s: CharSequence?, start: Int, count: Int, after: Int,
        ) = Unit

        override fun onTextChanged(
            s: CharSequence?, start: Int, before: Int, count: Int,
        ) = Unit

        override fun afterTextChanged(s: Editable?) {
            renderList(s?.toString().orEmpty())
        }
    })
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(
            standardPadding(), NO_PADDING,
            standardPadding(), NO_PADDING,
        )
        addView(TextView(this@showNotificationPolicyPicker).apply {
            text = "Choose an app. Metadata only is the " +
                "default: Muse sees that a notification " +
                "arrived, never its title or text."
            contentDescription = text
        })
        addView(search)
        addView(listContainer)
    }
    renderList(initialQuery)
    dialog = DikcizDialogs.builder(this)
        .setTitle("Notification policy by app")
        .setView(
            android.widget.ScrollView(this).apply {
                addView(form)
            },
        )
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    dialog.show()
}

internal fun DikcizHomeActivity.showNotificationPolicyEditor(
    packageName: String,
    onClose: () -> Unit,
) {
    DikcizPrivileged.attach(applicationContext)
    val policy = DikcizPrivileged.notificationPolicy()
    val app = DikcizNotificationPolicyUx.appPolicy(
        policy, packageName,
    )
    lateinit var dialog: AlertDialog
    fun apply(updated: DikcizNotificationPolicyUx.AppPolicy) {
        privilegedUpdateFromUi(
            DikcizNotificationPolicyUx.patch(policy, updated),
        )
        dialog.dismiss()
        showNotificationPolicyEditor(packageName, onClose)
    }
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(
            standardPadding(), NO_PADDING,
            standardPadding(), NO_PADDING,
        )
        fun label(textValue: String) {
            addView(TextView(this@showNotificationPolicyEditor).apply {
                text = textValue
                contentDescription = textValue
            })
        }
        label(
            "What Muse can see from " +
                "${appLabelForPackage(packageName)} " +
                "($packageName):",
        )
        for (mode in listOf(
            DikcizPrivileged.MODE_METADATA,
            DikcizPrivileged.MODE_FULL,
            DikcizPrivileged.MODE_HIDDEN,
        )) {
            val selected = app.mode == mode
            addView(policyDialogButton(
                DikcizNotificationPolicyUx.modeLabel(mode) +
                    if (selected) " (selected)" else "",
                "policy:privileged:notification:mode:" +
                    "$packageName:$mode",
            ) {
                if (!selected) apply(app.copy(mode = mode))
            })
            label(
                DikcizNotificationPolicyUx.modeExplanation(mode),
            )
        }
        label(
            "Separate permissions for this app. They only " +
                "matter when Muse can see the notification; " +
                "Hidden overrides all three.",
        )
        addView(policyDialogButton(
            "Allow reply: " +
                if (app.replyAllowed) "On" else "Off",
            "policy:privileged:notification:toggle:" +
                "$packageName:reply",
        ) {
            apply(app.copy(replyAllowed = !app.replyAllowed))
        })
        label(
            "Muse may send an inline reply to this app's " +
                "notifications.",
        )
        addView(policyDialogButton(
            "Allow actions: " +
                if (app.actionsAllowed) "On" else "Off",
            "policy:privileged:notification:toggle:" +
                "$packageName:action",
        ) {
            apply(
                app.copy(actionsAllowed = !app.actionsAllowed),
            )
        })
        label(
            "Muse may dismiss, snooze or tap action " +
                "buttons on this app's notifications.",
        )
        addView(policyDialogButton(
            "Allow media: " +
                if (app.mediaAllowed) "On" else "Off",
            "policy:privileged:notification:toggle:" +
                "$packageName:media",
        ) {
            apply(app.copy(mediaAllowed = !app.mediaAllowed))
        })
        label(
            "Muse may control this app's media playback " +
                "(play/pause/skip).",
        )
        if (!app.isDefault) {
            addView(policyDialogButton(
                "Reset to default (Metadata only, " +
                    "nothing allowed)",
                "policy:privileged:notification:reset:" +
                    packageName,
            ) {
                apply(
                    DikcizNotificationPolicyUx.AppPolicy(
                        packageName = packageName,
                        mode = DikcizPrivileged.MODE_METADATA,
                        replyAllowed = false,
                        actionsAllowed = false,
                        mediaAllowed = false,
                    ),
                )
            })
        }
    }
    dialog = DikcizDialogs.builder(this)
        .setTitle(appLabelForPackage(packageName))
        .setView(
            android.widget.ScrollView(this).apply {
                addView(form)
            },
        )
        .setNegativeButton(R.string.dikciz_dialog_close) { _, _ ->
            onClose()
        }
        .create()
    dialog.setOnCancelListener { onClose() }
    dialog.show()
}

internal fun DikcizHomeActivity.showPrivilegedSettings(settingsBack: SettingsBack = SettingsBack.Clear) {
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
    val accessibility =
        state.optJSONObject("accessibility") ?: JSONObject()
    val notification =
        state.optJSONObject("notification") ?: JSONObject()
    val shizuku =
        state.optJSONObject("shizuku") ?: JSONObject()
    val shizukuLive =
        shizuku.optJSONObject("live") ?: JSONObject()
    val policy = notification.optJSONObject("policy") ?: JSONObject()
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        fun label(textValue: String) {
            addView(TextView(this@showPrivilegedSettings).apply {
                text = textValue
                contentDescription = textValue
            })
        }
        label(buildString {
            if (state.optBoolean("corrupt")) {
                append("Gate state is CORRUPT and fails ")
                append("closed. Reset below to recover.\n")
            }
            append("All gated surfaces are off until enabled ")
            append("here. Enabling suspends pre-existing scoped ")
            append("holders until reaffirmed.\n\n")
            append("Accessibility: Android ")
            append(
                if (accessibility.optBoolean("androidEnabled")) {
                    "enabled"
                } else {
                    "disabled"
                },
            )
            append(", remote gate ")
            append(
                if (accessibility.optBoolean("enabled")) "on" else "off",
            )
            append("\nNotifications: Android listener ")
            append(
                if (notification.optBoolean("androidListenerAccess")) {
                    "granted"
                } else {
                    "not granted"
                },
            )
            append(", remote gate ")
            append(
                if (notification.optBoolean("enabled")) "on" else "off",
            )
            append("\nShizuku shell bridge: gate ")
            append(
                if (shizuku.optBoolean("enabled")) "on" else "off",
            )
            append(", ")
            append(
                shizukuLive.optString(
                    "detail", "state unknown",
                ),
            )
            append("\nNotification policy: Metadata only ")
            append("by default; ")
            append(
                DikcizNotificationPolicyUx.configuredPackages(
                    DikcizPrivileged.notificationPolicy(),
                ).size,
            )
            append(" app(s) have non-default settings ")
        })
        // Gate toggles.
        for ((feature, section) in listOf(
            "accessibility" to accessibility,
            "notification" to notification,
            "shizuku" to shizuku,
        )) {
            val enabled = section.optBoolean("enabled")
            addView(policyDialogButton(
                if (enabled) {
                    "Disable $feature gate"
                } else {
                    "Enable $feature gate"
                },
                "policy:privileged:$feature:toggle",
            ) {
                privilegedUpdateFromUi(
                    JSONObject().put(
                        feature,
                        JSONObject().put("enabled", !enabled),
                    ),
                )
                showPrivilegedSettings(settingsBack = SettingsBack.Keep)
            })
            val suspended = section.optJSONArray("suspendedHolders")
            if (suspended != null && suspended.length() > 0) {
                label("Suspended $feature holders: $suspended")
                for (index in 0 until suspended.length()) {
                    val holder = suspended.optString(index)
                    if (!DikcizPrivilegedCommands.isHolderId(holder)) {
                        continue
                    }
                    addView(policyDialogButton(
                        "Reaffirm $holder",
                        "policy:privileged:$feature:reaffirm:$holder",
                    ) {
                        privilegedUpdateFromUi(
                            JSONObject().put(
                                "reaffirmHolders",
                                JSONArray().put("$feature:$holder"),
                            ),
                        )
                        showPrivilegedSettings(settingsBack = SettingsBack.Keep)
                    })
                }
                addView(policyDialogButton(
                    "Reaffirm all $feature holders",
                    "policy:privileged:$feature:reaffirm",
                ) {
                    val entries = JSONArray()
                    for (index in 0 until suspended.length()) {
                        val holder = suspended.optString(index)
                        if (DikcizPrivilegedCommands.isHolderId(holder)) {
                            entries.put("$feature:$holder")
                        }
                    }
                    if (entries.length() > 0) {
                        privilegedUpdateFromUi(
                            JSONObject().put(
                                "reaffirmHolders", entries,
                            ),
                        )
                    }
                    showPrivilegedSettings(settingsBack = SettingsBack.Keep)
                })
            }
        }
        addView(policyDialogButton(
            "Open Android Accessibility settings",
            "policy:privileged:accessibility:android-settings",
        ) {
            openAutomationSystemSettings(
                Settings.ACTION_ACCESSIBILITY_SETTINGS,
            )
        })
        addView(policyDialogButton(
            getString(R.string.dikciz_p4_restricted_button),
            "policy:privileged:restricted-settings-help",
        ) {
            showRestrictedSettingsHelp()
        })
        addView(policyDialogButton(
            "Request Shizuku permission",
            "policy:privileged:shizuku:request-permission",
        ) {
            val requested = DikcizShizukuClient
                .requestPermission(applicationContext)
            Toast.makeText(
                this@showPrivilegedSettings,
                if (requested) {
                    "Grant Frecency access in the Shizuku prompt"
                } else {
                    DikcizShizukuClient
                        .status(applicationContext).detail
                },
                Toast.LENGTH_LONG,
            ).show()
        })
        addView(policyDialogButton(
            "Open Shizuku manager",
            "policy:privileged:shizuku:manager",
        ) {
            val intent = packageManager
                .getLaunchIntentForPackage(
                    DikcizShizukuClient.PACKAGE,
                )
            if (intent != null) {
                runCatching { startActivity(intent) }
                    .onFailure {
                        Toast.makeText(
                            this@showPrivilegedSettings,
                            "Shizuku manager could not be opened",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
            } else {
                Toast.makeText(
                    this@showPrivilegedSettings,
                    "Shizuku is not installed",
                    Toast.LENGTH_LONG,
                ).show()
            }
        })
        addView(policyDialogButton(
            "Open Android notification listener settings",
            "policy:privileged:notification:android-settings",
        ) {
            openAutomationSystemSettings(
                Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS,
            )
        })
        // Notification policy authoring (0.56.0): plain
        // summary + app picker with icons/search + per-app
        // editor. No raw JSON, no package/mode typing.
        val livePolicy = DikcizPrivileged.notificationPolicy()
        label("Notification policy by app")
        label(
            "Metadata only is the default for every app: " +
                "Muse sees that a notification arrived, " +
                "never its title or text. Full text and " +
                "Hidden are per-app choices; reply, " +
                "actions and media are separate per-app " +
                "permissions.",
        )
        for (line in DikcizNotificationPolicyUx.summaryLines(
            livePolicy, ::appLabelForPackage,
        )) {
            label(line)
        }
        for (configuredPackage in DikcizNotificationPolicyUx
            .configuredPackages(livePolicy)
            .sortedBy { appLabelForPackage(it).lowercase() }) {
            addView(policyDialogButton(
                "Edit ${appLabelForPackage(configuredPackage)}",
                "policy:privileged:notification:edit:" +
                    configuredPackage,
            ) {
                showNotificationPolicyEditor(
                    configuredPackage,
                ) {
                    showPrivilegedSettings(
                        settingsBack = SettingsBack.Keep,
                    )
                }
            })
        }
        addView(policyDialogButton(
            "Choose an app…",
            "policy:privileged:notification:pick-app",
        ) {
            showNotificationPolicyPicker()
        })
        val proposedAction =
            notification.optJSONArray("proposedActionAllowedApps")
        if ((proposedAction?.length() ?: 0) > 0) {
            val proposedLabels = (0 until proposedAction.length())
                .map { proposedAction.optString(it) }
                .filter { it.isNotEmpty() }
                .map { appLabelForPackage(it) }
            label(
                "Migration proposals (not applied): allow " +
                    "actions for " +
                    proposedLabels.joinToString(", ") + ".",
            )
            addView(policyDialogButton(
                "Accept migration proposals",
                "policy:privileged:notification:accept-proposals",
            ) {
                fun merged(key: String, proposed: JSONArray?) =
                    JSONArray().apply {
                        val current = policy.optJSONArray(key)
                        val seen = mutableSetOf<String>()
                        for (array in listOf(current, proposed)) {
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
                        JSONObject()
                            .put(
                                "actionAllowedApps",
                                merged(
                                    "actionAllowedApps",
                                    proposedAction,
                                ),
                            )
                    ),
                )
                showPrivilegedSettings(settingsBack = SettingsBack.Keep)
            })
        }
        // Important-widget enrolment: pick from placed
        // widgets instead of typing an address.
        label(
            "Important-notifications widgets: enrolled " +
                "widgets may show important notifications " +
                "with their data consent.",
        )
        val importantWidgets =
            livePolicy.importantWidgetAddresses.sorted()
        if (importantWidgets.isEmpty()) {
            label("No widget is enrolled.")
        }
        for (address in importantWidgets) {
            label("Enrolled: $address")
            addView(policyDialogButton(
                "Remove $address",
                "policy:privileged:notification:" +
                    "remove-widget:$address",
            ) {
                privilegedUpdateFromUi(
                    JSONObject().put(
                        "notificationPolicy",
                        JSONObject().put(
                            "importantWidgetAddresses",
                            JSONArray(
                                importantWidgets - address,
                            ),
                        ),
                    ),
                )
                showPrivilegedSettings(
                    settingsBack = SettingsBack.Keep,
                )
            })
        }
        val widgetCandidates = homeConfiguration?.let {
            DikcizDataSurfaceUiPatch.consentCandidates(it)
        }.orEmpty()
            .filter { it.first !in importantWidgets }
        if (widgetCandidates.isEmpty() &&
            importantWidgets.isEmpty()
        ) {
            label("No placed HTML widgets to enrol.")
        }
        for ((address, title) in widgetCandidates.take(64)) {
            addView(policyDialogButton(
                "Enrol $address" +
                    if (title.isNotEmpty()) " ($title)" else "",
                "policy:privileged:notification:" +
                    "enrol-widget:$address",
            ) {
                privilegedUpdateFromUi(
                    JSONObject().put(
                        "notificationPolicy",
                        JSONObject().put(
                            "importantWidgetAddresses",
                            JSONArray(
                                importantWidgets + address,
                            ),
                        ),
                    ),
                )
                showPrivilegedSettings(
                    settingsBack = SettingsBack.Keep,
                )
            })
        }
        if (state.optBoolean("corrupt")) {
            addView(policyDialogButton(
                "Reset gate state",
                "policy:privileged:reset",
            ) {
                privilegedUpdateFromUi(
                    JSONObject().put("reset", true),
                )
                showPrivilegedSettings(settingsBack = SettingsBack.Keep)
            })
        }
    }
    val scroll = android.widget.ScrollView(this).apply {
        addView(form)
    }
    val dialog = DikcizDialogs.builder(this)
        .setTitle("Accessibility, notifications & Shizuku")
        .setView(scroll)
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(dialog, policyDialog = true, settingsBack = settingsBack)
}

internal fun DikcizHomeActivity.showDataSurfaceSettings(settingsBack: SettingsBack = SettingsBack.Clear) {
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
    val revision = state.optString("revision")
        .takeIf { it.isNotEmpty() }
    val enrolments = state.optJSONArray("enrolments") ?: JSONArray()
    val consents = state.optJSONArray("widgetConsents") ?: JSONArray()
    val fileIndex = state.optJSONObject("fileIndex") ?: JSONObject()
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        fun label(textValue: String) {
            addView(TextView(this@showDataSurfaceSettings).apply {
                text = textValue
                contentDescription = textValue
            })
        }
        fun field(hint: String, semanticID: String): EditText {
            val edit = EditText(this@showDataSurfaceSettings).apply {
                this.hint = hint
                contentDescription = hint
                setSingleLine(true)
            }
            registerAutomationView(semanticID, edit)
            addView(edit)
            return edit
        }
        label(buildString {
            if (state.optBoolean("corrupt")) {
                append("Data surface state is CORRUPT and fails ")
                append("closed. Reset below to recover.\n")
            }
            append("Content domains are off until enrolled here ")
            append("AND the Android permission is granted. Only ")
            append("READ_CALENDAR and READ_CONTACTS are declared; ")
            append("provider writes stay impossible in this ")
            append("build even if write enrolment is on.\n\n")
            for (index in 0 until enrolments.length()) {
                val row = enrolments.optJSONObject(index) ?: continue
                val uxDomain = DikcizPermissionUx
                    .forDomain(row.optString("domain"))
                if (uxDomain != null) {
                    // Visible granted state, permanent
                    // denial included, in plain words.
                    append(
                        DikcizPermissionUx.statusLine(
                            uxDomain,
                            enrolled = row
                                .optBoolean("readEnrolled"),
                            state = DikcizPermissionUx
                                .grantState(
                                    this@showDataSurfaceSettings,
                                    uxDomain,
                                ),
                        ),
                    )
                } else {
                    append(row.optString("domain"))
                    append(": read ")
                    append(
                        if (row.optBoolean("readEnrolled")) {
                            "enrolled"
                        } else {
                            "off"
                        },
                    )
                    append(", write ")
                    append(
                        if (row.optBoolean("writeEnrolled")) {
                            "enrolled"
                        } else {
                            "off"
                        },
                    )
                    append(", Android read permission ")
                    append(
                        when {
                            !row.optBoolean(
                                "readPermissionDeclared",
                            ) -> "not declared"
                            row.optBoolean(
                                "readPermissionGranted",
                            ) -> "granted"
                            else -> "not granted"
                        },
                    )
                }
                append("\n")
            }
            append("\nWidget consents: ").append(consents.length())
            append("\nFile index: ")
            append(if (fileIndex.optBoolean("enabled")) "on" else "off")
            append(", roots ")
            append(fileIndex.optJSONArray("roots")?.length() ?: 0)
            append(", entries ")
            append(fileIndex.optInt("indexedEntries"))
            append(", stale ")
            append(fileIndex.optBoolean("stale"))
        })
        // Enrolment toggles.
        for (index in 0 until enrolments.length()) {
            val row = enrolments.optJSONObject(index) ?: continue
            val domain = row.optString("domain")
            for (write in listOf(false, true)) {
                val enrolled = row.optBoolean(
                    if (write) "writeEnrolled" else "readEnrolled",
                )
                val verb = if (write) "write" else "read"
                addView(policyDialogButton(
                    (if (enrolled) "Disable " else "Enable ") +
                        "$domain $verb enrolment",
                    "policy:dataSurface:enrol:$domain:$verb",
                ) {
                    val entry = JSONObject()
                        .put("domain", domain)
                        .put("read", row.optBoolean("readEnrolled"))
                        .put("write", row.optBoolean("writeEnrolled"))
                    entry.put(verb, !enrolled)
                    dataSurfaceUpdateFromUi(
                        JSONObject().put(
                            "enrolments", JSONArray().put(entry),
                        ),
                        revision,
                    )
                    showDataSurfaceSettings(settingsBack = SettingsBack.Keep)
                })
            }
        }
        // One-tap grant: enrol read + Android permission
        // together, so a blocked agenda/contacts widget is
        // fixed from here without hunting two switches.
        // Permanently denied permissions deep-link Android
        // app settings instead of requesting into silence;
        // the granted state stays visible in the header
        // above even when no button is needed.
        for (uxDomain in DikcizPermissionUx.DOMAINS) {
            var enrolled = false
            for (index in 0 until enrolments.length()) {
                val row = enrolments.optJSONObject(index)
                    ?: continue
                if (row.optString("domain") == uxDomain.domain) {
                    enrolled = row.optBoolean("readEnrolled")
                }
            }
            val grantState = DikcizPermissionUx.grantState(
                this@showDataSurfaceSettings, uxDomain,
            )
            val buttonLabel = DikcizPermissionUx.actionLabel(
                uxDomain, enrolled, grantState,
            ) ?: continue
            addView(policyDialogButton(
                buttonLabel,
                "policy:dataSurface:grant:${uxDomain.domain}",
            ) {
                when (
                    DikcizPermissionUx.action(
                        enrolled, grantState,
                    )
                ) {
                    DikcizPermissionUx.Action.OpenAppSettings -> {
                        if (!enrolled) {
                            enrolDomainReading(uxDomain)
                        }
                        Toast.makeText(
                            this@showDataSurfaceSettings,
                            DikcizPermissionUx.statusLine(
                                uxDomain,
                                enrolled = true,
                                state = grantState,
                            ),
                            Toast.LENGTH_LONG,
                        ).show()
                        openAutomationAppSettings()
                    }
                    DikcizPermissionUx.Action.Request ->
                        requestDomainPermission(uxDomain)
                    DikcizPermissionUx.Action.EnrolAndRequest ->
                        turnOnDomainReading(uxDomain)
                    DikcizPermissionUx.Action.None -> Unit
                }
            })
        }
        // Per-widget consent authoring. Addresses are the
        // real H/V spelling (1H1V-<widgetId>); the picker
        // lists placed HTML widgets so the owner never has
        // to type one from memory.
        label("Widget consents:")
        val consentLines = DikcizStatusSummary.consentLines(consents)
        if (consentLines.isEmpty()) {
            label("(none)")
        }
        for (index in 0 until consents.length()) {
            val row = consents.optJSONObject(index) ?: continue
            val address = row.optString("widgetAddress")
            val kind = row.optString("kind")
            if (address.isBlank() || kind.isBlank()) continue
            label(
                DikcizStatusSummary.consentLines(
                    JSONArray().put(row),
                ).firstOrNull() ?: "$address — $kind",
            )
            addView(policyDialogButton(
                "Revoke $kind for $address",
                "policy:dataSurface:consent:revoke:$address:$kind",
            ) {
                dataSurfaceUpdateFromUi(
                    DikcizDataSurfaceUiPatch.consentPatch(
                        address,
                        kind,
                        false,
                    ),
                    revision,
                )
                showDataSurfaceSettings(settingsBack = SettingsBack.Keep)
            })
        }
        label("Add a consent: pick a widget, then a data kind.")
        val consentAddress = field(
            "Widget address (1H1V-widgetId)",
            "policy:dataSurface:consent:address",
        )
        val consentKind = field(
            "Data kind",
            "policy:dataSurface:consent:kind",
        )
        consentKind.setText(DikcizDataSurface.PROJECTION_KINDS.first())
        for (kind in DikcizDataSurface.PROJECTION_KINDS) {
            addView(policyDialogButton(
                "Kind: $kind",
                "policy:dataSurface:consent:kind:$kind",
            ) {
                consentKind.setText(kind)
            })
        }
        val candidates = homeConfiguration?.let {
            DikcizDataSurfaceUiPatch.consentCandidates(it)
        }.orEmpty()
        if (candidates.isEmpty()) {
            label("No placed HTML widgets to consent.")
        }
        for ((address, title) in candidates.take(64)) {
            addView(policyDialogButton(
                "Pick $address" +
                    if (title.isNotEmpty()) " ($title)" else "",
                "policy:dataSurface:consent:pick:$address",
            ) {
                consentAddress.setText(address)
            })
        }
        fun consentPatch(enabled: Boolean) {
            dataSurfaceUpdateFromUi(
                DikcizDataSurfaceUiPatch.consentPatch(
                    consentAddress.text.toString(),
                    consentKind.text.toString(),
                    enabled,
                ),
                revision,
            )
            showDataSurfaceSettings(settingsBack = SettingsBack.Keep)
        }
        addView(policyDialogButton(
            "Consent widget", "policy:dataSurface:consent:add",
        ) { consentPatch(true) })
        addView(policyDialogButton(
            "Revoke widget consent",
            "policy:dataSurface:consent:remove",
        ) { consentPatch(false) })
        // File index authoring. Status roots are objects;
        // the patch carries plain path strings (helper).
        label(
            "File index roots (metadata only, never " +
                "contents; removing a root purges its " +
                "indexed entries):\n" +
                DikcizDataSurfaceUiPatch
                    .rootStrings(fileIndex)
                    .joinToString("\n")
                    .ifEmpty { "(none)" },
        )
        val rootField = field(
            "Absolute root path (bounded subtree)",
            "policy:dataSurface:fileIndex:root",
        )
        for (preset in listOf(
            "/storage/emulated/0/Download",
            "/storage/emulated/0/Documents",
            "/storage/emulated/0/DCIM",
        )) {
            addView(policyDialogButton(
                "Root: $preset",
                "policy:dataSurface:fileIndex:root:$preset",
            ) { rootField.setText(preset) })
        }
        fun rootsPatch(add: Boolean) {
            dataSurfaceUpdateFromUi(
                DikcizDataSurfaceUiPatch.rootsPatch(
                    fileIndex,
                    rootField.text.toString(),
                    add,
                ),
                revision,
            )
            showDataSurfaceSettings(settingsBack = SettingsBack.Keep)
        }
        addView(policyDialogButton(
            "Add file root", "policy:dataSurface:fileIndex:addRoot",
        ) { rootsPatch(true) })
        addView(policyDialogButton(
            "Remove file root",
            "policy:dataSurface:fileIndex:removeRoot",
        ) { rootsPatch(false) })
        val indexEnabled = fileIndex.optBoolean("enabled")
        addView(policyDialogButton(
            if (indexEnabled) {
                "Disable file index (deletes stored index)"
            } else {
                "Enable file index"
            },
            "policy:dataSurface:fileIndex:toggle",
        ) {
            dataSurfaceUpdateFromUi(
                DikcizDataSurfaceUiPatch
                    .fileIndexEnabledPatch(!indexEnabled),
                revision,
            )
            showDataSurfaceSettings(settingsBack = SettingsBack.Keep)
        })
        addView(policyDialogButton(
            "Rebuild file index",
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
                Toast.makeText(
                    this@showDataSurfaceSettings,
                    DikcizUserErrors.message(exception, "File index rebuild failed"),
                    Toast.LENGTH_LONG,
                ).show()
            }
            showDataSurfaceSettings(settingsBack = SettingsBack.Keep)
        })
        if (state.optBoolean("corrupt")) {
            addView(policyDialogButton(
                "Reset data surface state",
                "policy:dataSurface:reset",
            ) {
                dataSurfaceUpdateFromUi(
                    JSONObject().put("reset", true),
                )
                showDataSurfaceSettings(settingsBack = SettingsBack.Keep)
            })
        }
    }
    val scroll = android.widget.ScrollView(this).apply {
        addView(form)
    }
    val dialog = DikcizDialogs.builder(this)
        .setTitle("Data surface")
        .setView(scroll)
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(dialog, policyDialog = true, settingsBack = settingsBack)
}
