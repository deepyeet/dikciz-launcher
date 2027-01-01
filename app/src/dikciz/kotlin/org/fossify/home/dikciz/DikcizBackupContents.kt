package org.fossify.home.dikciz

import android.content.Context
import android.content.pm.PackageManager
import android.text.format.Formatter
import java.text.DateFormat
import java.util.Date
import org.fossify.home.R
import org.json.JSONArray
import org.json.JSONObject

/** One thing to set up again after a restore. [screen] and [row] name the settings place that does it. */
internal data class BackupTask(
    val id: String,
    val label: String,
    val screen: SettingsScreenId? = null,
    val row: String? = null,
)

/** A titled part of the contents preview. */
internal data class BackupSection(val heading: String?, val lines: List<String>)

/** PL-8 8.5: what a backup holds and what this phone lacks for it, in the owner's words. */
internal object DikcizBackupContents {
    const val TASK_ACCESS = "access"
    const val TASK_HOME_APP = "homeApp"
    const val TASK_RECONNECT = "reconnect"
    const val TASK_MOVE_KEEP_OLD = "moveKeepOld"
    const val TASK_MOVE_TAILSCALE = "moveTailscale"
    const val TASK_MOVE_PRIVATE = "movePrivateStorage"

    /**
     * R3: a backup made by another Frecency package (the old
     * app) restored into this one is the move. Same-package
     * restores and foreign archives are not.
     */
    fun isMove(context: Context, sourcePackage: String?): Boolean =
        !sourcePackage.isNullOrEmpty() &&
            sourcePackage != context.packageName &&
            FrecencyPackages.isOwn(sourcePackage)

    /** Packages of the apps the home places, pins or hosts widgets of. */
    fun appsIn(configuration: JSONObject): Set<String> {
        val apps = mutableSetOf<String>()
        fun component(value: Any?) {
            val text = value as? String ?: return
            if ('/' in text) apps += text.substringBefore('/')
        }
        fun walk(value: Any?) {
            when (value) {
                is JSONObject -> value.keys().forEach { key ->
                    val child = value.opt(key)
                    when (key) {
                        "component", "provider" -> component(child)
                        "packageName" -> (child as? String)?.takeIf { '.' in it }?.let(apps::add)
                        "components", "pins" -> (child as? JSONArray)?.let { array ->
                            for (index in 0 until array.length()) component(array.opt(index))
                        }
                    }
                    walk(child)
                }
                is JSONArray -> for (index in 0 until value.length()) walk(value.opt(index))
            }
        }
        walk(configuration)
        // Exact match: a prefix test would also drop an unrelated
        // app whose name merely starts the same way.
        return apps.filterNot { FrecencyPackages.isOwn(it) }.toSet()
    }

    fun missingApps(context: Context, preview: JSONObject): List<String> {
        val apps = preview.optJSONArray("apps") ?: return emptyList()
        return (0 until apps.length()).map(apps::getString).filterNot { installed(context, it) }
    }

    private fun installed(context: Context, packageName: String): Boolean = try {
        context.packageManager.getApplicationInfo(packageName, 0)
        true
        // detekt: Android reports an app that is not installed this way, which is the answer
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    /** A wrong password is said in the words the password box uses; the protocol keeps its own message. */
    fun errorMessage(context: Context, exception: Exception, fallback: String): String =
        if ((exception as? DikcizAutomationRequestException)?.code == "backup_decryption_failed") {
            context.getString(R.string.dikciz_backups_wrong_password)
        } else {
            DikcizUserErrors.message(context.resources, exception, fallback)
        }

    /** "412 kB" stays on one line. */
    fun size(context: Context, bytes: Long): String =
        Formatter.formatShortFileSize(context, bytes).replace(' ', '\u00A0')

    fun date(milliseconds: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(milliseconds))

    fun presetName(context: Context, preset: String): String = context.getString(
        if (preset == DikcizBackupV3.Preset.SHARE.wire) {
            R.string.dikciz_backups_kind_share
        } else {
            R.string.dikciz_backups_kind_full
        },
    )

    fun pages(context: Context, count: Int): String =
        context.resources.getQuantityString(R.plurals.dikciz_backups_pages, count, count)

    fun apps(context: Context, count: Int): String =
        context.resources.getQuantityString(R.plurals.dikciz_backups_apps, count, count)

    /** The preview before a restore: when and what, what it replaces, and what this phone does not have. */
    fun sections(context: Context, preview: JSONObject): List<BackupSection> {
        val contents = mutableListOf<String>()
        preview.optLong("madeAt").takeIf { it > 0 }?.let {
            contents += context.getString(R.string.dikciz_backups_made_on, date(it))
        }
        contents += presetName(context, preview.optString("preset"))
        contents += listOf(
            pages(context, preview.optInt("pages")),
            apps(context, preview.optJSONArray("apps")?.length() ?: 0),
            context.resources.getQuantityString(
                R.plurals.dikciz_backups_widgets, preview.optInt("widgets"), preview.optInt("widgets"),
            ),
        ).joinToString(" · ")
        preview.optString("appVersion").takeIf { it.isNotEmpty() }?.let {
            contents += context.getString(R.string.dikciz_backups_made_by, it)
        }
        val sections = mutableListOf(
            BackupSection(null, contents),
            BackupSection(context.getString(R.string.dikciz_backups_replaces_heading), replaces(context, preview)),
            BackupSection(context.getString(R.string.dikciz_backups_missing_heading), missing(context, preview)),
        )
        if (isMove(context, preview.optString("sourcePackage"))) {
            sections += BackupSection(
                null,
                listOf(context.getString(R.string.dikciz_backup_move_preview)),
            )
        }
        return sections
    }

    private fun replaces(context: Context, preview: JSONObject): List<String> = listOfNotNull(
        context.getString(
            if (preview.optInt("version", 1) >= 2) {
                R.string.dikciz_backup_replaces_home
            } else {
                R.string.dikciz_backup_replaces_home_keeps
            },
        ),
        context.getString(R.string.dikciz_backup_stays),
        context.getString(R.string.dikciz_backup_legacy_chat).takeIf { preview.optBoolean("legacyChatIgnored") },
        preview.optInt("liveQuarantinedCount").takeIf { it > 0 }
            ?.let { context.getString(R.string.frecency_quarantine_restore_confirm, it) },
    )

    private fun missing(context: Context, preview: JSONObject): List<String> {
        val lines = mutableListOf<String>()
        val absent = missingApps(context, preview)
        if (absent.isNotEmpty()) {
            lines += context.resources.getQuantityString(
                R.plurals.dikciz_backups_apps_missing, absent.size, absent.size,
            )
            lines += absent.joinToString("\n") { "• $it" }
        }
        preview.optInt("reconnectWidgets").takeIf { it > 0 }?.let {
            lines += context.resources.getQuantityString(R.plurals.dikciz_backup_reconnect, it, it)
        }
        val checklist = preview.optJSONArray("checklist")
        if (checklist != null && checklist.length() > 0) {
            lines += context.getString(R.string.dikciz_backup_checklist) + "\n" +
                (0 until checklist.length()).joinToString("\n") { "• " + checklist.getJSONObject(it).getString("label") }
        }
        return lines.ifEmpty { listOf(context.getString(R.string.dikciz_backups_nothing_missing)) }
    }

    /** After a restore: each thing left to do, with the place that does it. */
    fun tasks(context: Context, result: JSONObject, homeAppHeld: Boolean): List<BackupTask> {
        val tasks = mutableListOf<BackupTask>()
        val checklist = result.optJSONArray("checklist")
        for (index in 0 until (checklist?.length() ?: 0)) {
            val entry = checklist!!.getJSONObject(index)
            val id = entry.getString("id")
            val (screen, row) = place(id)
            tasks += BackupTask(id, entry.getString("label"), screen, row)
        }
        result.optInt("reconnectWidgets").takeIf { it > 0 }?.let {
            tasks += BackupTask(
                TASK_RECONNECT,
                context.resources.getQuantityString(R.plurals.dikciz_backup_reconnect, it, it),
            )
        }
        tasks += BackupTask(TASK_ACCESS, context.getString(R.string.dikciz_backups_task_access))
        // R3 move guidance, after the backup re-enable list
        // above: private storage here, the old app kept
        // untouched for seven days, its Tailscale node retired
        // before the name is reused, and Home last.
        val move = isMove(context, result.optString("sourcePackage"))
        if (move) {
            tasks += BackupTask(
                TASK_MOVE_PRIVATE,
                context.getString(R.string.dikciz_backup_move_private),
            )
            tasks += BackupTask(
                TASK_MOVE_TAILSCALE,
                context.getString(R.string.dikciz_backup_move_tailscale),
            )
            tasks += BackupTask(
                TASK_MOVE_KEEP_OLD,
                context.getString(R.string.dikciz_backup_move_keep_old),
            )
        }
        if (!homeAppHeld) {
            tasks += BackupTask(
                TASK_HOME_APP,
                context.getString(
                    if (move) {
                        R.string.dikciz_backup_move_home_last
                    } else {
                        R.string.dikciz_intro_home_title
                    },
                ),
            )
        }
        return tasks
    }

    private fun place(id: String): Pair<SettingsScreenId, String?> {
        val power = SettingsScreenId.POWER_AUTOMATION
        return when (id) {
            "bridges", "taskerConnection" -> power to "settings:bridges"
            "privileged" -> power to "settings:privileged"
            "dataSurface" -> power to "settings:dataSurface"
            "policy", "agentCards", "auditRetention" -> power to "settings:policy"
            "lifecycle" -> power to "settings:lifecycle"
            "searchProviders" -> SettingsScreenId.SEARCH_PREDICTIONS to "settings:item:search-providers"
            "gesturePins" -> SettingsScreenId.GESTURES_DOCK to null
            "activationPins" -> power to "settings:item:html-widgets"
            else -> power to "settings:automation"
        }
    }
}
