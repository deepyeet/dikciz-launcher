package org.fossify.home.dikciz

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.core.content.FileProvider
import java.io.File
import java.lang.ref.WeakReference
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiButtonKind
import org.fossify.home.dikciz.ui.UiPage
import org.fossify.home.dikciz.ui.UiRow
import org.fossify.home.dikciz.ui.UiRowTrailing
import org.fossify.home.dikciz.ui.UiTheme
import org.json.JSONObject

/**
 * PL-8 8.5: the backup screens. Create (what is in it, the password twice, Android's own save and share), the list
 * of kept backups, restore (file first, password, what is inside, then Restore) and what to set up afterwards.
 */
internal object DikcizBackupScreens {
    const val PICK_REQUEST_CODE = 7811
    const val SAVE_REQUEST_CODE = 7812
    val REQUEST_CODES = setOf(PICK_REQUEST_CODE, SAVE_REQUEST_CODE)
    const val MINIMUM_PASSWORD = 12
    private const val SHARE_DIRECTORY = "backup-share"
    private const val ARCHIVE_TYPE = "application/octet-stream"

    val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "dikciz-backups").apply { isDaemon = true } }

    /** The archive waiting for Android's answer about where to save its copy. */
    var saving: File? = null

    /** A restore runs: it continues when its screen is left. */
    var restoring = false

    /** How the last restore of this process ended, so leaving the screen loses neither the result nor the list. */
    var restored: JSONObject? = null
    var restoreError: String? = null

    /** The first backup screen while it shows: it is drawn again when a restore ends under it. */
    var listPage: WeakReference<UiPage>? = null

    /** The password screen while it shows, so choosing another file does not stack a second one. */
    var passwordPage: WeakReference<UiPage>? = null

    /** The "Set up again" page: a restore's own files reload the home moments later, which must not close it. */
    var checklistPage: WeakReference<UiPage>? = null
    var checklistViews: Map<String, View> = emptyMap()

    fun outlivesReload(dialog: Any?): Boolean = dialog != null && dialog === checklistPage?.get()

    /** A repaint forgets the automation names; the page that stayed gets its own back. */
    fun registerAgain(activity: DikcizHomeActivity) {
        if (!outlivesReload(activity.activeDialog)) return
        checklistViews.forEach { (id, view) -> activity.registerAutomationView(id, view) }
    }

    /** A settings place to open once the introduction has handed over to Home. */
    var openAfterIntroduction: BackupTask? = null

    /** `Frecency 2026-12-26.frecency-backup`: what Android's save screen suggests. */
    fun suggestedName(date: Long): String =
        "Frecency " + SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(date)) + ".frecency-backup"

    /**
     * Share sends a copy under the suggested name from the cache, through the FileProvider. The archive is sealed;
     * the receiver gets read access to that one copy.
     */
    fun shareIntent(activity: Activity, archive: File, date: Long): Intent {
        val directory = File(activity.cacheDir, SHARE_DIRECTORY)
        directory.deleteRecursively()
        val copy = archive.copyTo(File(directory, suggestedName(date)))
        val uri = FileProvider.getUriForFile(activity, activity.packageName + ".sharefiles", copy)
        return Intent(Intent.ACTION_SEND)
            .setType(ARCHIVE_TYPE)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .apply { clipData = ClipData.newRawUri(copy.name, uri) }
    }

    fun saveIntent(date: Long): Intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
        .addCategory(Intent.CATEGORY_OPENABLE)
        .setType(ARCHIVE_TYPE)
        .putExtra(Intent.EXTRA_TITLE, suggestedName(date))

    fun pickIntent(): Intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
        .addCategory(Intent.CATEGORY_OPENABLE)
        .setType("*/*")
}

private fun DikcizHomeActivity.showBackupScreen(
    title: Int,
    body: SettingsPageBody,
    back: SettingsBack,
    views: Map<String, View>,
): UiPage {
    val page = settingsPage(getString(title), body.view)
    showActiveDialog(
        page,
        settingsBack = back,
        onShown = { views.forEach { (id, view) -> registerAutomationView(id, view) } },
        onDismiss = { views.forEach { (id, view) -> if (automationViews[id] === view) automationViews.remove(id) } },
    )
    return page
}

/** The typed archive path is gone; its automation ID now names the button that chooses the file. */
private fun aliasRemovedPathField(views: MutableMap<String, View>) {
    views["backups:path"] = views.getValue("backups:choose")
}

private fun DikcizHomeActivity.backupParent(): SettingsBack = SettingsBack.To { showBackupPage(SettingsBack.Keep) }

private fun TextView.announce() {
    accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
}

private fun TextView.say(sentence: CharSequence, failed: Boolean = false) {
    text = sentence
    contentDescription = sentence
    setTextColor(if (failed) UiTheme.current.error else UiTheme.current.onSurface)
}

/** The first backup screen: make one, restore one, and the ones kept here. */
internal fun DikcizHomeActivity.showBackupPage(back: SettingsBack = SettingsBack.Clear) {
    val body = SettingsPageBody(this)
    val views = linkedMapOf<String, View>()
    body.text(getString(R.string.dikciz_backup_intro))
    val status = body.text("").apply { announce() }
    views["backups:status"] = status
    val restoring = DikcizBackupScreens.restoring
    when {
        restoring -> status.say(getString(R.string.dikciz_backup_restoring))
        else -> {
            DikcizBackupScreens.restoreError?.let { status.say(it, failed = true) }
            DikcizBackupScreens.restored?.let { result ->
                status.say(getString(R.string.dikciz_backup_restored))
                views["backups:left"] = body.link(getString(R.string.dikciz_backups_next_heading), null, null) {
                    showBackupChecklistPage(result)
                }
            }
        }
    }
    views["backups:new"] = body.button(getString(R.string.dikciz_backups_new), null, UiButtonKind.Filled) {
        showBackupCreatePage()
    }.apply { isEnabled = !restoring }
    views["backups:choose"] = body.button(getString(R.string.dikciz_backups_restore_file), null) {
        chooseBackupFile()
    }.apply { isEnabled = !restoring }
    aliasRemovedPathField(views)

    body.heading(getString(R.string.dikciz_backups_kept_heading))
    val kept = runCatching {
        DikcizBackupIndex.archives(filesDir, DikcizBackups.archiveDirectory(applicationContext))
    }.getOrDefault(emptyList())
    body.text(
        getString(
            when {
                kept.isEmpty() -> R.string.dikciz_backup_none
                DikcizInstallState.storagePlace(this) == DikcizStoragePlace.Private ->
                    R.string.dikciz_backups_kept_private
                else -> R.string.dikciz_backups_kept_shared
            },
        ),
        muted = true,
    )
    kept.forEachIndexed { index, archive ->
        views["backups:list:$index"] = body.link(
            DikcizBackupContents.date(archive.date),
            archiveLine(archive),
            null,
        ) { showBackupArchivePage(archive) }
    }
    val unknown = body.text("", muted = true).apply { visibility = View.GONE }
    views["backups:unknown-items"] = unknown
    DikcizBackupScreens.listPage = WeakReference(showBackupScreen(R.string.dikciz_backup_title, body, back, views))
    DikcizBackupScreens.worker.execute {
        val items = runCatching {
            DikcizUiCommands.execute("settings:backups", DikcizBackups.TYPE_LIST, JSONObject().put("limit", 1))
                .optJSONArray("unknownItems")
        }.getOrNull()
        if (items == null || items.length() == 0) return@execute
        val rows = (0 until items.length()).map(items::getJSONObject)
        runOnUiThread {
            unknown.visibility = View.VISIBLE
            unknown.say(
                getString(
                    R.string.dikciz_backup_unknown_items,
                    rows.size,
                    rows.sumOf { it.getLong("bytes") } / BYTES_PER_KILOBYTE,
                    rows.joinToString(", ") { it.getString("name") },
                ),
            )
        }
    }
}

private const val BYTES_PER_KILOBYTE = 1024

/** Size, then content and version where they are known: the archive itself is sealed. */
private fun DikcizHomeActivity.archiveLine(archive: DikcizBackupIndex.Listed): String {
    val size = DikcizBackupContents.size(this, archive.bytes)
    val details = archive.details ?: return getString(R.string.dikciz_backups_row_sealed, size)
    return listOfNotNull(
        DikcizBackupContents.presetName(this, details.preset),
        DikcizBackupContents.pages(this, details.pages),
        DikcizBackupContents.apps(this, details.apps),
        details.appVersion.takeIf { it.isNotEmpty() }?.let { getString(R.string.dikciz_backups_version, it) },
        size,
    ).joinToString(" · ")
}

private fun DikcizHomeActivity.showBackupArchivePage(archive: DikcizBackupIndex.Listed) {
    val body = SettingsPageBody(this)
    val views = linkedMapOf<String, View>()
    views["backups:summary"] = body.text(DikcizBackupContents.date(archive.date) + "\n" + archiveLine(archive))
    views["backups:preview"] = body.button(getString(R.string.dikciz_backup_restore_verb), null, UiButtonKind.Filled) {
        // A kept copy's file name means nothing to the owner: name it by its date, as the list does.
        showBackupPasswordPage(Uri.fromFile(archive.file), backupParent(), DikcizBackupContents.date(archive.date))
    }
    views["backups:save"] = body.button(getString(R.string.dikciz_backups_save_copy), null) {
        saveBackupCopy(archive.file, archive.date)
    }
    views["backups:share"] = body.button(getString(R.string.dikciz_backups_share), null) {
        shareBackup(archive.file, archive.date)
    }
    showBackupScreen(R.string.dikciz_backup_title, body, backupParent(), views)
}

/** A password box and the switch that shows what is typed. */
private fun DikcizHomeActivity.passwordFields(
    body: SettingsPageBody,
    views: MutableMap<String, View>,
    labels: List<Pair<String, Int>>,
): List<EditText> {
    val hidden = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    val fields = labels.map { (id, label) ->
        body.field(getString(label), inputType = hidden).also { views[id] = it }
    }
    lateinit var show: UiRow
    show = UiRow(this).configure(
        title = getString(R.string.dikciz_backups_show_password),
        trailing = UiRowTrailing.Switch,
        onSwitchChanged = { shown ->
            fields.forEach { field ->
                val cursor = field.selectionEnd
                field.inputType = if (shown) {
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                } else {
                    hidden
                }
                if (cursor >= 0) field.setSelection(cursor)
            }
        },
    )
    body.view.addView(show)
    views["backups:show"] = show
    return fields
}

private fun DikcizHomeActivity.switchRow(
    body: SettingsPageBody,
    title: CharSequence,
    checked: Boolean,
    onChanged: (Boolean) -> Unit,
): UiRow = UiRow(this).configure(
    title = title,
    trailing = UiRowTrailing.Switch,
    switchChecked = checked,
    onSwitchChanged = onChanged,
).also { body.view.addView(it) }

private class CreateChoice(var share: Boolean = false, var history: Boolean = true, var wallpaper: Boolean = false)

internal fun DikcizHomeActivity.showBackupCreatePage() {
    val body = SettingsPageBody(this)
    val views = linkedMapOf<String, View>()
    val choice = CreateChoice()
    body.heading(getString(R.string.dikciz_backups_what_heading))
    val presets = mutableListOf<UiRow>()
    lateinit var history: UiRow
    lateinit var wallpaper: UiRow
    fun paintPresets() {
        presets.forEachIndexed { index, row ->
            val share = index == 1
            row.configure(
                title = getString(
                    if (share) R.string.dikciz_backup_preset_share else R.string.dikciz_backup_preset_full,
                ),
                subtitle = getString(
                    if (share) R.string.dikciz_backups_what_share else R.string.dikciz_backups_what_full,
                ),
                trailing = if (share == choice.share) UiRowTrailing.Value else UiRowTrailing.Nothing,
                value = getString(R.string.dikciz_backups_chosen).takeIf { share == choice.share },
                onClick = {
                    choice.share = share
                    paintPresets()
                    history.visibility = if (share) View.GONE else View.VISIBLE
                    wallpaper.visibility = if (share) View.VISIBLE else View.GONE
                },
                opens = false,
            )
        }
    }
    listOf("backups:preset-full", "backups:preset-share").forEach { id ->
        val row = UiRow(this)
        presets += row
        body.view.addView(row)
        views[id] = row
    }
    history = switchRow(body, getString(R.string.dikciz_backup_include_history), choice.history) {
        choice.history = it
    }
    wallpaper = switchRow(body, getString(R.string.dikciz_backup_include_wallpaper), choice.wallpaper) {
        choice.wallpaper = it
    }.apply { visibility = View.GONE }
    views["backups:include-history"] = history
    views["backups:include-wallpaper"] = wallpaper
    paintPresets()
    body.text(getString(R.string.dikciz_backups_never), muted = true)

    body.heading(getString(R.string.dikciz_backups_password_heading))
    val (first, second) = passwordFields(
        body,
        views,
        listOf(
            "backups:passphrase" to R.string.dikciz_backup_passphrase_hint,
            "backups:passphrase-again" to R.string.dikciz_backups_password_again,
        ),
    )
    body.text(getString(R.string.dikciz_backups_no_recovery))
    val status = body.text("").apply { announce() }
    views["backups:status"] = status
    var page: UiPage? = null
    lateinit var create: View
    create = body.button(getString(R.string.dikciz_backup_create), null, UiButtonKind.Filled) {
        val password = first.text.toString()
        when {
            password.length < DikcizBackupScreens.MINIMUM_PASSWORD ->
                status.say(getString(R.string.dikciz_backups_password_short), failed = true)
            password != second.text.toString() ->
                status.say(getString(R.string.dikciz_backups_password_differs), failed = true)
            else -> {
                first.text.clear()
                second.text.clear()
                create.isEnabled = false
                status.say(getString(R.string.dikciz_backup_encrypting))
                createBackup(password, choice, { page }) { error ->
                    create.isEnabled = true
                    status.say(error, failed = true)
                }
            }
        }
    }
    views["backups:create"] = create
    page = showBackupScreen(R.string.dikciz_backups_new, body, backupParent(), views)
}

// detekt: UI boundary - any backup failure surfaces as page text; the passphrase is dropped in finally
@Suppress("TooGenericExceptionCaught")
private fun DikcizHomeActivity.createBackup(
    password: String,
    choice: CreateChoice,
    page: () -> UiPage?,
    failed: (String) -> Unit,
) {
    val request = JSONObject()
        .put("passphrase", password)
        .put("preset", if (choice.share) "share" else "full")
        .put("includeHistory", choice.history)
        .put("includeWallpaper", choice.wallpaper)
    DikcizBackupScreens.worker.execute {
        try {
            val result = DikcizUiCommands.execute("settings:backups", DikcizBackups.TYPE_CREATE, request)
            runOnUiThread {
                val shown = page()
                if (shown != null && activeDialog === shown) {
                    val archive = File(result.getString("path"))
                    showBackupMadePage(archive, result)
                    saveBackupCopy(archive, System.currentTimeMillis())
                } else {
                    DikcizMessages.show(this, R.string.dikciz_backups_made_elsewhere, long = true)
                }
            }
        } catch (exception: Exception) {
            val message = backupError(exception)
            runOnUiThread { failed(message) }
        } finally {
            request.remove("passphrase")
        }
    }
}

private fun DikcizHomeActivity.backupError(exception: Exception): String {
    android.util.Log.e("DikcizBackups", "Backup operation failed: " + exception.javaClass.simpleName)
    val message = DikcizBackupContents.errorMessage(this, exception, getString(R.string.dikciz_backup_operation_failed))
    // P1.5 RB8: plain guidance when backup is paused by quarantined items.
    return if ("set aside on Home" in message) {
        getString(R.string.frecency_quarantine_backup_blocked_title) + "\n" + message
    } else {
        message
    }
}

private fun DikcizHomeActivity.showBackupMadePage(archive: File, result: JSONObject) {
    val body = SettingsPageBody(this)
    val views = linkedMapOf<String, View>()
    val omitted = result.optJSONObject("omitted")
    val leftOut = omitted?.takeIf { it.optInt("documentUris") > 0 || it.optInt("documentPayloads") > 0 }
    views["backups:summary"] = body.text(
        listOfNotNull(
            getString(R.string.dikciz_backups_made_body),
            leftOut?.let {
                getString(R.string.dikciz_backup_left_out, it.optInt("documentUris"), it.optInt("documentPayloads"))
            },
        ).joinToString("\n"),
    )
    val made = System.currentTimeMillis()
    views["backups:save"] = body.button(getString(R.string.dikciz_backups_save_copy), null, UiButtonKind.Filled) {
        saveBackupCopy(archive, made)
    }
    views["backups:share"] = body.button(getString(R.string.dikciz_backups_share), null) {
        shareBackup(archive, made)
    }
    views["backups:done"] = body.button(getString(R.string.dikciz_backup_done), null) { popSettingsBack() }
    showBackupScreen(R.string.dikciz_backups_made_title, body, SettingsBack.Keep, views)
}

internal fun DikcizHomeActivity.saveBackupCopy(archive: File, date: Long) {
    DikcizBackupScreens.saving = archive
    try {
        startActivityForResult(DikcizBackupScreens.saveIntent(date), DikcizBackupScreens.SAVE_REQUEST_CODE)
        // detekt: no screen to save with is told to the owner; the kept backup stays
    } catch (_: ActivityNotFoundException) {
        DikcizBackupScreens.saving = null
        DikcizMessages.show(this, R.string.dikciz_backups_no_save_screen, long = true)
    }
}

private fun DikcizHomeActivity.shareBackup(archive: File, date: Long) {
    try {
        val send = DikcizBackupScreens.shareIntent(this, archive, date)
        startActivity(Intent.createChooser(send, getString(R.string.dikciz_backups_share)))
        // detekt: a missing target or an unreadable archive is told to the owner; nothing changes
    } catch (_: ActivityNotFoundException) {
        DikcizMessages.show(this, R.string.dikciz_backups_share_failed, long = true)
        // detekt: see above
    } catch (_: java.io.IOException) {
        DikcizMessages.show(this, R.string.dikciz_backups_share_failed, long = true)
    }
}

private fun DikcizHomeActivity.chooseBackupFile() {
    try {
        startActivityForResult(DikcizBackupScreens.pickIntent(), DikcizBackupScreens.PICK_REQUEST_CODE)
        // detekt: no file picker on this phone is told to the owner, nothing is written
    } catch (_: ActivityNotFoundException) {
        DikcizMessages.show(this, R.string.dikciz_restore_unreadable, long = true)
    }
}

/** Android's answer from the file picker or the save screen. */
internal fun DikcizHomeActivity.onBackupResult(requestCode: Int, resultCode: Int, data: Intent?) {
    val chosen = data?.data.takeIf { resultCode == Activity.RESULT_OK }
    if (requestCode == DikcizBackupScreens.PICK_REQUEST_CODE) {
        if (chosen == null) return
        val replacing = DikcizBackupScreens.passwordPage?.get()?.let { it === activeDialog } == true
        showBackupPasswordPage(chosen, if (replacing) SettingsBack.Keep else backupParent())
        return
    }
    val archive = DikcizBackupScreens.saving
    DikcizBackupScreens.saving = null
    if (chosen == null) return
    writeBackupCopy(archive, chosen)
}

// detekt: platform I/O - a copy that fails for any reason is removed and told to the owner
@Suppress("TooGenericExceptionCaught")
private fun DikcizHomeActivity.writeBackupCopy(archive: File?, target: Uri) {
    DikcizBackupScreens.worker.execute {
        val saved = try {
            checkNotNull(archive) { "The app restarted while Android asked where to save" }
            checkNotNull(contentResolver.openOutputStream(target, "wt")).use { output ->
                archive.inputStream().use { it.copyTo(output) }
            }
            true
        } catch (exception: Exception) {
            android.util.Log.e("DikcizBackups", "Saving a copy failed: " + exception.javaClass.simpleName)
            // Android already created the file: an empty or partial one must not pass for a backup.
            runCatching { DocumentsContract.deleteDocument(contentResolver, target) }
            false
        }
        runOnUiThread {
            val message = if (saved) R.string.dikciz_backups_saved_copy else R.string.dikciz_backups_save_failed
            DikcizMessages.show(this, message, long = true)
        }
    }
}

private fun DikcizHomeActivity.pickedName(source: Uri): String = runCatching {
    contentResolver.query(source, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }
}.getOrNull() ?: source.lastPathSegment.orEmpty()

private fun DikcizHomeActivity.showBackupPasswordPage(
    source: Uri,
    back: SettingsBack,
    name: String = pickedName(source),
) {
    val body = SettingsPageBody(this)
    val views = linkedMapOf<String, View>()
    views["backups:summary"] = body.text(getString(R.string.dikciz_restore_chosen, name))
    val password = passwordFields(
        body, views, listOf("backups:passphrase" to R.string.dikciz_walkthrough_passphrase_hint),
    ).single()
    val status = body.text("").apply { announce() }
    views["backups:status"] = status
    var page: UiPage? = null
    lateinit var look: View
    look = body.button(getString(R.string.dikciz_backups_look), null, UiButtonKind.Filled) {
        val passphrase = password.text.toString()
        look.isEnabled = false
        status.say(getString(R.string.dikciz_backup_decrypting))
        openBackupArchive(source, passphrase) { preview, error ->
            if (page == null || activeDialog !== page) return@openBackupArchive
            look.isEnabled = true
            if (preview == null) {
                // The file stays chosen: only the password needs typing again.
                password.selectAll()
                status.say(error.orEmpty(), failed = true)
            } else {
                password.text.clear()
                showBackupContentsPage(preview)
            }
        }
    }.apply { isEnabled = !DikcizBackupScreens.restoring }
    views["backups:preview"] = look
    views["backups:choose"] = body.button(getString(R.string.dikciz_backups_other_file), null) { chooseBackupFile() }
    aliasRemovedPathField(views)
    page = showBackupScreen(R.string.dikciz_backups_restore_title, body, back, views)
    DikcizBackupScreens.passwordPage = WeakReference(page)
}

// detekt: UI boundary - an unreadable, damaged or wrongly keyed archive surfaces as page text
@Suppress("TooGenericExceptionCaught")
private fun DikcizHomeActivity.openBackupArchive(
    source: Uri,
    passphrase: String,
    done: (JSONObject?, String?) -> Unit,
) {
    DikcizBackupScreens.worker.execute {
        try {
            val bytes = contentResolver.openInputStream(source)?.use { DikcizBackupCodec.readBounded(it) }
                ?: DikcizNativeCommands.failure("backup_unreadable", getString(R.string.dikciz_restore_unreadable))
            val preview = DikcizBackups.previewOwnerPick(applicationContext, bytes, passphrase.toCharArray())
            keptArchive(source)?.let { DikcizBackups.noteOpened(applicationContext, it, preview) }
            runOnUiThread { done(preview, null) }
        } catch (exception: Exception) {
            val message = backupError(exception)
            runOnUiThread { done(null, message) }
        }
    }
}

private fun DikcizHomeActivity.keptArchive(source: Uri): File? {
    if (source.scheme != "file") return null
    val file = File(source.path.orEmpty())
    return file.takeIf { it.parentFile == DikcizBackups.archiveDirectory(applicationContext) }
}

internal fun DikcizHomeActivity.showBackupContentsPage(preview: JSONObject) {
    val body = SettingsPageBody(this)
    val views = linkedMapOf<String, View>()
    DikcizBackupContents.sections(this, preview).forEachIndexed { index, section ->
        section.heading?.let(body::heading)
        val text = body.text(section.lines.joinToString("\n"))
        if (index == 0) views["backups:summary"] = text
    }
    var replaceHistory = false
    var activate = false
    // Only when the archive carries history and this phone has its own: otherwise there is nothing to choose.
    val historyFiles = preview.optInt("historyFiles")
    if (preview.optBoolean("includesHistory") && historyFiles > 0 && preview.optBoolean("targetHasHistory")) {
        views["backups:replace-history"] = switchRow(
            body, getString(R.string.dikciz_backup_replace_history, historyFiles), false,
        ) { replaceHistory = it }
    }
    views["backups:activate"] = switchRow(body, getString(R.string.dikciz_backup_activate_widgets), false) {
        activate = it
    }
    val status = body.text("").apply { announce() }
    views["backups:restore-status"] = status
    var page: UiPage? = null
    lateinit var restore: View
    restore = body.button(getString(R.string.dikciz_backup_restore_verb), null, UiButtonKind.Delete) {
        if (DikcizBackupScreens.restoring) return@button
        restore.isEnabled = false
        status.say(getString(R.string.dikciz_backup_restoring))
        val request = JSONObject()
            .put("previewId", preview.getString("previewId"))
            .put("sha256", preview.getString("sha256"))
            .put("confirm", true)
            .put("replaceHistory", replaceHistory)
            .put("activateAutomation", activate)
        restoreBackup(request) { result, error ->
            val here = page != null && activeDialog === page
            when {
                result == null -> {
                    restore.isEnabled = true
                    status.say(error.orEmpty(), failed = true)
                    if (!here) DikcizMessages.show(this, error.orEmpty(), long = true)
                }
                here || activeDialog == null -> showBackupChecklistPage(result)
                else -> DikcizMessages.show(this, getString(R.string.dikciz_backup_restored), long = true)
            }
            // A backup screen opened meanwhile has its buttons off: draw the first one again, with the outcome.
            val waiting = listOfNotNull(DikcizBackupScreens.listPage?.get(), DikcizBackupScreens.passwordPage?.get())
            if (!here && waiting.any { it === activeDialog }) showBackupPage(SettingsBack.Keep)
        }
    }.apply { isEnabled = !DikcizBackupScreens.restoring }
    views["backups:confirm"] = restore
    page = showBackupScreen(R.string.dikciz_backups_restore_title, body, backupParent(), views)
}

// detekt: UI boundary - a failed restore has rolled back and surfaces as page text
@Suppress("TooGenericExceptionCaught")
private fun DikcizHomeActivity.restoreBackup(request: JSONObject, done: (JSONObject?, String?) -> Unit) {
    DikcizBackupScreens.restoring = true
    DikcizBackupScreens.restored = null
    DikcizBackupScreens.restoreError = null
    DikcizBackupScreens.worker.execute {
        var result: JSONObject? = null
        var error: String? = null
        try {
            result = DikcizUiCommands.execute("settings:backups", DikcizBackups.TYPE_RESTORE, request)
        } catch (exception: Exception) {
            error = backupError(exception)
        }
        runOnUiThread {
            DikcizBackupScreens.restoring = false
            DikcizBackupScreens.restored = result
            DikcizBackupScreens.restoreError = error
            if (!isFinishing && !isDestroyed) done(result, error)
        }
    }
}

internal fun DikcizHomeActivity.showBackupChecklistPage(result: JSONObject) {
    val body = SettingsPageBody(this)
    val views = linkedMapOf<String, View>()
    views["backups:restore-status"] = body.text(getString(R.string.dikciz_backup_restored))
    body.heading(getString(R.string.dikciz_backups_next_heading))
    DikcizBackupContents.tasks(this, result, DikcizHomeRole.isHeld(this)).forEach { task ->
        views["backups:checklist:" + task.id] = body.link(task.label, null, null) { openBackupTask(task) }
    }
    views["backups:done"] = body.button(getString(R.string.dikciz_backup_done), null, UiButtonKind.Filled) {
        activeDialog?.dismiss()
    }
    val page = showBackupScreen(R.string.dikciz_p4_walkthrough_checklist_title, body, SettingsBack.Keep, views)
    DikcizBackupScreens.checklistPage = WeakReference(page)
    DikcizBackupScreens.checklistViews = views
}

/** Takes the owner to where [task] is done. */
internal fun DikcizHomeActivity.openBackupTask(task: BackupTask) {
    when (task.id) {
        DikcizBackupContents.TASK_ACCESS -> startActivity(DikcizDeviceAccessActivity.intent(this))
        DikcizBackupContents.TASK_HOME_APP -> if (!DikcizHomeRole.openSettings(this)) {
            DikcizMessages.show(this, R.string.dikciz_intro_home_no_setting, long = true)
        }
        DikcizBackupContents.TASK_MOVE_KEEP_OLD,
        DikcizBackupContents.TASK_MOVE_TAILSCALE,
        DikcizBackupContents.TASK_MOVE_PRIVATE ->
            DikcizMessages.show(this, task.label, long = true)
        DikcizBackupContents.TASK_RECONNECT -> {
            activeDialog?.dismiss()
            settingsHost().close()
        }
        else -> {
            activeDialog?.dismiss()
            openSettingsHost(task.screen ?: SettingsScreenId.ROOT, task.row)
        }
    }
}
