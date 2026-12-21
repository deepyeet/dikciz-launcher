package org.fossify.home.dikciz

import android.app.AlertDialog
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.Executors
import org.fossify.home.R
import org.json.JSONObject

internal class DikcizBackupSettings(
    private val context: Context,
    private val showDialog: (AlertDialog, () -> Map<String, View>) -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())

    // detekt: UI boundary - a malformed preview surfaces as dialog text, never crashes the callback (P0-2)
    @Suppress("TooGenericExceptionCaught")
    fun show(initialPath: String = "") {
        lateinit var dialog: AlertDialog
        val form = column()
        val views = linkedMapOf<String, View>()
        form.addView(TextView(context).apply {
            text = "Encrypted backups include your home and widget files. Keep the passphrase safe. Remote credentials and control ports stay on this device."
        })
        val password = EditText(context).apply {
            hint = "Backup passphrase, at least 12 characters"; contentDescription = hint
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        form.addView(password); views["backups:passphrase"] = password
        val feedback = TextView(context).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        form.addView(feedback); views["backups:status"] = feedback
        val create = Button(context).apply { text = "Create encrypted backup"; isAllCaps = false }
        form.addView(create); views["backups:create"] = create
        create.setOnClickListener {
            val request = JSONObject().put("passphrase", password.text.toString())
            password.text.clear()
            create.isEnabled = false
            feedback.text = "Encrypting backup…"
            execute(DikcizBackups.TYPE_CREATE, request) { result, error ->
                if (!dialog.isShowing) return@execute
                create.isEnabled = true
                feedback.text = when {
                    // P1.5 RB8: plain actionable guidance when
                    // backup is paused by quarantined items.
                    error != null && error.contains("set aside on Home") ->
                        context.getString(
                            R.string.frecency_quarantine_backup_blocked_title,
                        ) + "\n" + error
                    error != null -> error
                    else -> "Saved encrypted backup:\n" +
                        result!!.getString("path")
                }
            }
        }
        form.addView(TextView(context).apply { text = "Restore"; textSize = 20f; setPadding(0, 24, 0, 8) })
        val path = EditText(context).apply { hint = "Archive path"; contentDescription = hint; maxLines = 3; setText(initialPath) }
        form.addView(path); views["backups:path"] = path
        val choose = Button(context).apply {
            text = "Choose a saved backup"; isAllCaps = false
            setOnClickListener {
                execute(DikcizBackups.TYPE_LIST, JSONObject().put("limit", 200)) { result, error ->
                    if (!dialog.isShowing) return@execute
                    if (error != null) { feedback.text = error; return@execute }
                    val rows = result!!.getJSONArray("items")
                    if (rows.length() == 0) { feedback.text = "No encrypted backups saved yet."; return@execute }
                    val files = (0 until rows.length()).map { rows.getJSONObject(it).getString("path") }
                    password.text.clear()
                    val picker = DikcizDialogs.builder(context).setTitle("Choose backup")
                        .setItems(files.map { it.substringAfterLast('/') }.toTypedArray()) { _, index -> show(files[index]) }
                        .setNegativeButton("Cancel") { _, _ -> show() }.create()
                    showDialog(picker) { emptyMap() }
                }
            }
        }
        form.addView(choose); views["backups:choose"] = choose
        val preview = Button(context).apply { text = "Preview restore"; isAllCaps = false }
        form.addView(preview); views["backups:preview"] = preview
        val refreshStatus: () -> Unit = {
            preview.isEnabled = !restoring
            if (restoreMessage.isNotEmpty()) feedback.text = restoreMessage
        }
        feedback.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) {
                restoreObservers.add(refreshStatus)
                refreshStatus()
            }
            override fun onViewDetachedFromWindow(view: View) {
                restoreObservers.remove(refreshStatus)
            }
        })
        preview.setOnClickListener {
            if (restoring) return@setOnClickListener
            val request = JSONObject().put("path", path.text.toString()).put("passphrase", password.text.toString())
            password.text.clear()
            preview.isEnabled = false
            feedback.text = "Decrypting and validating…"
            execute(DikcizBackups.TYPE_PREVIEW, request) { result, error ->
                if (!dialog.isShowing || restoring) return@execute
                preview.isEnabled = true
                if (error != null) {
                    feedback.text = error
                } else {
                    // P0-2: a malformed preview must surface as
                    // dialog text, never crash the UI callback.
                    try {
                        confirm(result!!)
                    } catch (exception: Exception) {
                        feedback.text = DikcizUserErrors.message(
                            exception,
                            "Restore preview failed",
                        )
                    }
                }
            }
        }
        dialog = DikcizDialogs.builder(context).setTitle("Backup and restore")
            .setView(ScrollView(context).apply { addView(form) }).setNegativeButton("Close", null).create()
        showDialog(dialog) { views }
    }

    private fun confirm(preview: JSONObject) {
        val form = column()
        val summary = TextView(context).apply {
            text = "${preview.getInt("pages")} pages · ${preview.getInt("widgets")} widgets\n" +
                (if (preview.optBoolean("legacyChatIgnored")) "Legacy chat data in this archive will be ignored.\n" else "") +
                (if (preview.optInt("version", 1) >= 2) "This replaces your home. " else "This replaces your home; directories outside the archive are preserved. ") +
                // P1.5 RB8: exact quarantined count + archive notice.
                (preview.optInt("liveQuarantinedCount", 0).takeIf { it > 0 }
                    ?.let { count ->
                        context.getString(
                            R.string.frecency_quarantine_restore_confirm,
                            count,
                        ) + "\n"
                    } ?: "") +
                "Control listener addresses and remote credentials stay unchanged. Restored pending app timers always require review and explicit rearming."
        }
        form.addView(summary)
        val activate = CheckBox(context).apply { text = "Activate restored widgets"; isChecked = false }
        form.addView(activate)
        val status = TextView(context).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        form.addView(status)
        val dialog = DikcizDialogs.builder(context).setTitle("Restore this backup?")
            .setView(ScrollView(context).apply { addView(form) }).setPositiveButton("Restore", null).setNegativeButton("Cancel", null).create()
        DikcizDialogs.markDialogRole(dialog, DikcizButtonRole.Destructive)
        showDialog(dialog) {
            val button = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            button.setOnClickListener {
                if (restoring) return@setOnClickListener
                val close = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
                button.isEnabled = false
                activate.isEnabled = false
                close.text = "Hide"
                updateRestore(true, "Restoring backup… You can hide this window. Restore will continue.")
                status.text = restoreMessage
                execute(DikcizBackups.TYPE_RESTORE, JSONObject().put("previewId", preview.getString("previewId"))
                    .put("sha256", preview.getString("sha256")).put("confirm", true)
                    .put("activateAutomation", activate.isChecked)) { _, error ->
                    updateRestore(false, error ?: "Restored. Return to Home to view the restored layout.")
                    if (dialog.isShowing) {
                        status.text = restoreMessage
                        button.isEnabled = error != null
                        activate.isEnabled = error != null
                        if (error == null) button.visibility = View.GONE
                        close.text = if (error == null) "Done" else "Cancel"
                    }
                }
            }
            mapOf("backups:summary" to summary, "backups:confirm" to button, "backups:activate" to activate, "backups:restore-status" to status)
        }
    }

    // detekt: UI boundary - any backup failure surfaces as dialog text (typed message only for DikcizAutomationRequestException); passphrase scrubbed in finally
    @Suppress("TooGenericExceptionCaught")
    private fun execute(type: String, request: JSONObject, complete: (JSONObject?, String?) -> Unit) {
        worker.execute {
            try {
                val result = DikcizUiCommands.execute("settings:backups", type, request)
                handler.post { complete(result, null) }
            } catch (exception: Exception) {
                android.util.Log.e("DikcizBackups", "Backup operation failed: " + exception.javaClass.simpleName)
                handler.post {
                    complete(
                        null,
                        DikcizUserErrors.message(exception, "Backup operation failed"),
                    )
                }
            } finally { request.remove("passphrase") }
        }
    }

    private fun column() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        val padding = (16 * resources.displayMetrics.density).toInt()
        setPadding(padding, padding, padding, padding)
    }

    private companion object {
        val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "dikciz-backups").apply { isDaemon = true } }
        val restoreObservers = mutableSetOf<() -> Unit>()
        var restoring = false
        var restoreMessage = ""

        fun updateRestore(inProgress: Boolean, message: String) {
            restoring = inProgress
            restoreMessage = message
            restoreObservers.toList().forEach { it() }
        }
    }
}
