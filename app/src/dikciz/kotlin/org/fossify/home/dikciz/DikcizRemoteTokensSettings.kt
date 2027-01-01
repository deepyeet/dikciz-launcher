package org.fossify.home.dikciz

import kotlin.math.roundToInt
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import android.view.View
import android.widget.CheckBox
import android.widget.Spinner
import android.widget.ArrayAdapter
import android.text.InputType
import android.text.Editable
import android.text.TextWatcher
import android.text.format.DateUtils
import android.view.inputmethod.EditorInfo
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiButton
import org.fossify.home.dikciz.ui.UiButtonKind
import org.fossify.home.dikciz.DikcizAutomationControlPlane.Companion.KEY_ACTION
import org.fossify.home.dikciz.DikcizRemoteAccessAuth.Companion.KEY_ENABLED
import org.fossify.home.dikciz.DikcizRemotePolicy.ACTION_CREATE
import org.fossify.home.dikciz.DikcizRemotePolicy.ACTION_LIST
import org.fossify.home.dikciz.DikcizRemotePolicy.ACTION_REVOKE
import org.fossify.home.dikciz.DikcizRemotePolicy.ACTION_UPDATE
import org.fossify.home.dikciz.DikcizRemotePolicy.KEY_ID
import org.fossify.home.dikciz.DikcizRemotePolicy.KEY_NAME
import org.fossify.home.dikciz.DikcizRemotePolicy.KEY_PERMISSIONS
import org.fossify.home.dikciz.DikcizRemotePolicy.KEY_TOKEN
import org.fossify.home.dikciz.DikcizRemotePolicy.KEY_TOKENS
import org.json.JSONArray
import org.json.JSONObject

/** Native owner UI. Generated secrets remain outside the visible and Accessibility trees. */
internal class DikcizRemoteTokensSettings(
    private val context: DikcizHomeActivity,
    private val auth: DikcizRemoteAccessAuth,
    private val onReplace: ((String, String) -> Unit)? = null,
    private val showDialog: (android.app.Dialog, () -> Map<String, View>) -> Unit,
) {
    private fun text(id: Int, vararg args: Any): String = context.getString(id, *args)

    // detekt: UI boundary - token list/rotate/toggle/revoke failures surface via error() dialog text, never crash settings
    @Suppress("TooGenericExceptionCaught")
    fun show() {
        val body = SettingsPageBody(context)
        val views = linkedMapOf<String, View>()
        val message = body.text(text(R.string.dikciz_tokens_intro), muted = true)
        fun error(exception: Exception) {
            message.text = DikcizUserErrors.message(context.resources, exception, text(R.string.dikciz_tokens_failed))
        }
        views["remote-tokens:create"] =
            body.button(text(R.string.dikciz_tokens_create), null, UiButtonKind.Filled) { edit(null) }
        val revocable = mutableListOf<Pair<String, String>>()
        try {
            val rows = auth.tokenCommandFromPhone(JSONObject().put(KEY_ACTION, ACTION_LIST)).getJSONArray(KEY_TOKENS)
            for (position in 0 until rows.length()) {
                val item = rows.getJSONObject(position)
                revocable += item.getString(KEY_ID) to item.getString(KEY_NAME)
                tokenSection(body, item, views, ::error)
            }
        } catch (exception: Exception) {
            error(exception)
        }
        if (revocable.isNotEmpty()) body.dangerHeading(text(R.string.dikciz_remove_heading))
        for ((id, name) in revocable) {
            views["remote-tokens:$id:revoke"] =
                body.button(text(R.string.dikciz_tokens_revoke_named, name), null, UiButtonKind.Delete) {
                    confirmRevoke(id, name, ::error)
                }
        }
        showDialog(context.settingsPage(text(R.string.dikciz_tokens_title), body.view)) { views }
    }

    // detekt: UI boundary - rotate/toggle failures surface as page text
    @Suppress("TooGenericExceptionCaught")
    private fun tokenSection(
        body: SettingsPageBody,
        item: JSONObject,
        views: MutableMap<String, View>,
        error: (Exception) -> Unit,
    ) {
        val id = item.getString(KEY_ID)
        val name = item.getString(KEY_NAME)
        val enabled = item.getBoolean(KEY_ENABLED)
        body.heading(name)
        body.status(
            title = name,
            detail = tokenDetail(item),
            state = text(if (enabled) R.string.dikciz_state_on else R.string.dikciz_state_off),
        )
        val actions = SettingsPageBody(context)
        actions.view.visibility = View.GONE
        views["remote-tokens:$id:more"] =
            body.button(text(R.string.dikciz_tokens_manage_named, name), null) {
                actions.view.visibility =
                    if (actions.view.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }
        body.view.addView(actions.view)
        views["remote-tokens:$id:edit"] =
            actions.button(text(R.string.dikciz_tokens_edit_named, name), null) { edit(item) }
        views["remote-tokens:$id:rotate"] =
            actions.button(text(R.string.dikciz_tokens_rotate), null) { confirmRotate(id, name, error) }
        views["remote-tokens:$id:toggle"] = actions.button(
            text(if (enabled) R.string.dikciz_tokens_disable else R.string.dikciz_tokens_enable),
            null,
        ) {
            try {
                auth.tokenCommandFromPhone(
                    JSONObject().put(KEY_ACTION, ACTION_UPDATE).put(KEY_ID, id).put(KEY_ENABLED, !enabled),
                )
                show()
            } catch (exception: Exception) {
                error(exception)
            }
        }
        // C2: notice before expiry with one-tap Extend 30
        // days (only the date moves), and Replace with a
        // limited token on full-owner tokens (the old token
        // is revoked only after the new client connects).
        val expiry = item.optLong(DikcizTokenRules.KEY_EXPIRES)
        val now = System.currentTimeMillis()
        if (expiry != 0L && expiry <= now + 7L * 24 * 60 * 60 * 1000) {
            actions.text(text(R.string.dikciz_tokens_extend_notice, name))
            views["remote-tokens:$id:extend"] =
                actions.button(text(R.string.dikciz_tokens_extend), null) {
                    try {
                        auth.extendTokenFromPhone(id)
                        show()
                    } catch (exception: Exception) {
                        error(exception)
                    }
                }
        }
        val permissions = item.getJSONArray(KEY_PERMISSIONS)
        val isOwnerToken = (0 until permissions.length())
            .any { permissions.getString(it) == DikcizRemotePolicy.OWNER }
        if (isOwnerToken && onReplace != null) {
            views["remote-tokens:$id:replace"] =
                actions.button(
                    text(R.string.dikciz_tokens_replace_limited), null,
                ) { onReplace.invoke(id, name) }
        }
    }

    private fun tokenDetail(item: JSONObject): String {
        val expiry = item.optLong(DikcizTokenRules.KEY_EXPIRES)
        val used = item.optLong("lastUsedAt")
        val rate = item.optInt(DikcizTokenRules.KEY_RATE)
        fun relative(time: Long) = DateUtils.getRelativeTimeSpanString(
            time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS,
        )
        val permissions = item.getJSONArray(KEY_PERMISSIONS)
        return listOf(
            (0 until permissions.length()).joinToString(", ") { permissions.getString(it) },
            when {
                item.optBoolean("expired") -> text(R.string.dikciz_tokens_expired)
                expiry == 0L -> text(R.string.dikciz_tokens_no_expiry)
                else -> text(R.string.dikciz_tokens_expires, relative(expiry))
            },
            if (used == 0L) {
                text(R.string.dikciz_tokens_unused)
            } else {
                text(R.string.dikciz_tokens_last_used, relative(used))
            },
            if (rate == 0) text(R.string.dikciz_tokens_no_limit) else text(R.string.dikciz_tokens_rate, rate),
        ).joinToString("\n")
    }

    // detekt: UI boundary - rotate failures surface as page text
    @Suppress("TooGenericExceptionCaught")
    private fun confirmRotate(id: String, name: String, error: (Exception) -> Unit) {
        val confirmation = DikcizDialogs.builder(context)
            .setTitle(text(R.string.dikciz_tokens_rotate_title, name))
            .setMessage(R.string.dikciz_tokens_rotate_message)
            .setPositiveButton(R.string.dikciz_tokens_rotate_verb) { _, _ ->
                try {
                    val replacement = auth.tokenCommandFromPhone(
                        JSONObject().put(KEY_ACTION, DikcizRemotePolicy.ACTION_ROTATE).put(KEY_ID, id),
                    )
                    showCreated(replacement.getString(KEY_TOKEN))
                } catch (exception: Exception) {
                    show()
                    error(exception)
                }
            }.setNegativeButton(R.string.dikciz_dialog_cancel) { _, _ -> show() }.create()
        DikcizDialogs.markDialogRole(confirmation, DikcizButtonRole.Destructive)
        showDialog(confirmation) { emptyMap() }
    }

    // detekt: UI boundary - revoke failures surface as page text
    @Suppress("TooGenericExceptionCaught")
    private fun confirmRevoke(id: String, name: String, error: (Exception) -> Unit) {
        val confirmation = DikcizDialogs.builder(context)
            .setTitle(text(R.string.dikciz_tokens_revoke_title, name))
            .setMessage(R.string.dikciz_tokens_revoke_message)
            .setPositiveButton(R.string.dikciz_tokens_revoke_verb) { _, _ ->
                try {
                    auth.tokenCommandFromPhone(JSONObject().put(KEY_ACTION, ACTION_REVOKE).put(KEY_ID, id))
                    show()
                } catch (exception: Exception) {
                    error(exception)
                }
            }.setNegativeButton(R.string.dikciz_dialog_cancel) { _, _ -> show() }.create()
        DikcizDialogs.markDialogRole(confirmation, DikcizButtonRole.Destructive)
        showDialog(confirmation) {
            mapOf("remote-tokens:confirm-revoke" to confirmation.getButton(AlertDialog.BUTTON_POSITIVE))
        }
    }

    // detekt: UI boundary - token save failure surfaces as inline message text, dialog stays open for correction
    @Suppress("TooGenericExceptionCaught")
    private fun edit(item: JSONObject?) {
        val body = SettingsPageBody(context)
        val name = body.field(
            label = text(R.string.dikciz_tokens_name),
            value = item?.getString(KEY_NAME).orEmpty(),
        )
        val message = body.text("")
        body.text(text(R.string.dikciz_tokens_expiry))
        val durations = listOf(0L, 3600000L, 86400000L, 604800000L, 2592000000L)
        val expiry = Spinner(context).apply {
            contentDescription = text(R.string.dikciz_tokens_expiry_description)
            minimumHeight = (48 * resources.displayMetrics.density).roundToInt()
            adapter = ArrayAdapter(
                context,
                android.R.layout.simple_spinner_dropdown_item,
                listOf(
                    if (item == null) {
                        R.string.dikciz_tokens_no_expiry
                    } else {
                        R.string.dikciz_tokens_keep_expiry
                    },
                    R.string.dikciz_tokens_expiry_hour,
                    R.string.dikciz_tokens_expiry_day,
                    R.string.dikciz_tokens_expiry_week,
                    R.string.dikciz_tokens_expiry_month,
                    R.string.dikciz_tokens_expiry_remove,
                ).map { text(it) },
            )
        }
        body.add(expiry)
        val rate = body.field(
            label = text(R.string.dikciz_tokens_rate_label),
            value = item?.optInt(DikcizTokenRules.KEY_RATE)?.toString() ?: "0",
            inputType = InputType.TYPE_CLASS_NUMBER,
        )
        rate.contentDescription = text(R.string.dikciz_tokens_rate_description)
        body.heading(text(R.string.dikciz_tokens_permissions))
        val filter = body.field(label = text(R.string.dikciz_tokens_search))
        filter.imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        var advancedVisible = false
        val advanced = body.button(text(R.string.dikciz_tokens_show_commands), null) { }
        body.text(text(R.string.dikciz_tokens_command_warning), muted = true)
        val summary = body.text("")
        val chosen = item?.getJSONArray(KEY_PERMISSIONS)?.let { rows ->
            (0 until rows.length()).map(rows::getString).toSet()
        }.orEmpty()
        DikcizRootGate.attach(context.applicationContext)
        val shellWarningText = buildString {
            append(text(R.string.dikciz_tokens_shell_warning))
            if (DikcizRootGate.isGateOn()) {
                append('\n')
                append(text(R.string.dikciz_tokens_shell_root_on))
            }
        }
        var shellWarning: android.widget.TextView? = null
        val checks = DikcizRemotePolicy.GRANTS.associate { grant ->
            // Above Full owner access, which includes shell.
            if (shellWarning == null &&
                (grant.id == DikcizRemotePolicy.OWNER || isShellGrant(grant.id))
            ) {
                shellWarning = body.errorText(shellWarningText).apply {
                    visibility = View.GONE
                }
            }
            grant.id to CheckBox(context).apply {
                text = grant.title + "\n" + grant.id + "\n" + grant.description.substringBefore(" Operation scope")
                minHeight = (48 * resources.displayMetrics.density).roundToInt()
                isChecked = grant.id in chosen
                body.add(this)
            }
        }
        checks.forEach { (id, check) ->
            check.setOnCheckedChangeListener { _, checked ->
                if (!checked) return@setOnCheckedChangeListener
                if (id == DikcizRemotePolicy.OWNER) {
                    checks.filterKeys { it != id }.values.forEach { it.isChecked = false }
                } else checks.getValue(DikcizRemotePolicy.OWNER).isChecked = false
            }
        }
        fun applyFilter() {
            val query = filter.text.toString().trim()
            checks.forEach { (id, view) ->
                val matches = query.isEmpty() || id.contains(query, ignoreCase = true) || view.text.contains(query, ignoreCase = true)
                val shown = query.isNotEmpty() || advancedVisible || !id.startsWith("command.") || view.isChecked
                view.visibility = if (matches && shown) View.VISIBLE else View.GONE
            }
            val anyShellVisible = checks.any { (id, view) ->
                isShellGrant(id) && view.visibility == View.VISIBLE
            }
            val ownerChecked = checks.getValue(DikcizRemotePolicy.OWNER).isChecked
            shellWarning?.visibility =
                if (anyShellVisible || ownerChecked) View.VISIBLE else View.GONE
            summary.text = text(
                R.string.dikciz_tokens_selection,
                checks.count { it.value.isChecked },
                checks.count { it.value.visibility == View.VISIBLE },
            )
            summary.contentDescription = summary.text
        }
        advanced.setOnClickListener {
            advancedVisible = !advancedVisible
            val label = text(
                if (advancedVisible) R.string.dikciz_tokens_hide_commands else R.string.dikciz_tokens_show_commands,
            )
            advanced.text = label
            advanced.contentDescription = label
            applyFilter()
        }
        filter.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(value: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(value: CharSequence?, start: Int, before: Int, count: Int) { applyFilter() }
            override fun afterTextChanged(value: Editable?) = Unit
        })
        checks.values.forEach { check -> check.setOnClickListener { applyFilter() } }
        applyFilter()
        val save: () -> Unit = {
            try {
                val request = JSONObject().put(KEY_ACTION, if (item == null) ACTION_CREATE else ACTION_UPDATE)
                    .put(KEY_NAME, name.text.toString())
                    .put(KEY_PERMISSIONS, JSONArray(checks.filterValues { it.isChecked }.keys.toList()))
                item?.let { request.put(KEY_ID, it.getString(KEY_ID)) }
                val rateValue = rate.text.toString().toIntOrNull()
                    ?: throw IllegalArgumentException(text(R.string.dikciz_tokens_whole_limit))
                request.put(DikcizTokenRules.KEY_RATE, rateValue)
                val selection = expiry.selectedItemPosition
                if (selection > 0) request.put(DikcizTokenRules.KEY_EXPIRES,
                    if (selection == durations.size) 0L else System.currentTimeMillis() + durations[selection])
                val result = auth.tokenCommandFromPhone(request)
                if (item == null) showCreated(result.getString(KEY_TOKEN)) else show()
            } catch (exception: Exception) {
                message.text = DikcizUserErrors.message(context.resources, exception, text(R.string.dikciz_tokens_save_failed))
            }
        }
        val views = linkedMapOf<String, View>("remote-tokens:name" to name, "remote-tokens:filter" to filter, "remote-tokens:advanced" to advanced, "remote-tokens:selection" to summary,
            "remote-tokens:expiry" to expiry, "remote-tokens:rate" to rate)
        shellWarning?.let { views["remote-tokens:shell-warning"] = it }
        checks.forEach { (id, view) -> views["remote-tokens:grant:$id"] = view }
        val page = context.settingsPage(
            text(if (item == null) R.string.dikciz_tokens_create_title else R.string.dikciz_tokens_edit_title),
            body.view,
        )
        val cancel = UiButton.create(context, text(R.string.dikciz_dialog_cancel), UiButtonKind.Text) { show() }
        val saveButton = UiButton.create(
            context,
            text(if (item == null) R.string.dikciz_tokens_create_verb else R.string.dikciz_dialog_save),
            UiButtonKind.Filled,
        ) { save() }
        page.addFooterAction(cancel)
        page.addFooterAction(saveButton)
        // The dialog-close ID keeps meaning "back to the list".
        showDialog(page) {
            views + ("remote-tokens:save" to saveButton) + (DikcizHomeActivity.SEMANTIC_DIALOG_CLOSE to cancel)
        }
    }

    private fun showCreated(secret: String) {
        val body = SettingsPageBody(context)
        body.text(text(R.string.dikciz_tokens_created))
        val copy = body.button(text(R.string.dikciz_tokens_copy), null, UiButtonKind.Filled) {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText(text(R.string.dikciz_tokens_clip_label), secret)
            clip.description.extras = PersistableBundle().apply {
                putBoolean("android.content.extra.IS_SENSITIVE", true)
            }
            clipboard.setPrimaryClip(clip)
        }
        val page = context.settingsPage(text(R.string.dikciz_tokens_copy_title), body.view)
        val done = UiButton.create(context, text(R.string.dikciz_tokens_done), UiButtonKind.Text) { show() }
        page.addFooterAction(done)
        showDialog(page) {
            mapOf("remote-tokens:copy" to copy, DikcizHomeActivity.SEMANTIC_DIALOG_CLOSE to done)
        }
    }

    internal companion object {
        fun isShellGrant(id: String): Boolean =
            id == "command.shell" ||
                id.startsWith("command.shell.") ||
                id.startsWith("command.shellStream") ||
                id.startsWith("command.shellSession") ||
                id.startsWith("command.shellSessions")
    }
}
