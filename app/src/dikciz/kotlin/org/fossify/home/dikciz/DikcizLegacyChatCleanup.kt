package org.fossify.home.dikciz

import android.app.NotificationManager
import android.content.Context
import java.io.File
import java.security.KeyStore

/**
 * One-time cleanup of the removed built-in chat's private data on first run
 * after upgrade: its database, draft preferences, credential keystore entry,
 * notification channels and posted notifications. Files under
 * /sdcard/Frecency/assistant (library removed in 0.96) are kept.
 * Every step is idempotent and
 * failure-isolated; the marker is written only after all steps succeed, so
 * a transient failure retries on the next launch instead of blocking it.
 */
internal object DikcizLegacyChatCleanup {
    fun runOnce(context: Context) {
        val preferences = context.getSharedPreferences(MARKER_PREFERENCES, Context.MODE_PRIVATE)
        if (preferences.getBoolean(MARKER_KEY, false)) {
            return
        }
        val application = context.applicationContext
        // A step counts only when its deletions are confirmed gone, not
        // merely attempted: otherwise the marker would suppress a retry
        // after a delete that silently failed.
        val succeeded = listOf(
            { deleteDatabase(application) },
            { deleteDraftPreferences(application) },
            { deleteKeystoreEntry() },
            { deleteNotifications(application) },
        ).map { step -> runCatching(step).getOrDefault(false) }
        if (succeeded.all { it }) {
            preferences.edit().putBoolean(MARKER_KEY, true).apply()
        }
    }

    private fun deleteDatabase(context: Context): Boolean {
        val database = context.getDatabasePath(DATABASE_NAME)
        val databaseDeleted = context.deleteDatabase(DATABASE_NAME) || !database.exists()
        // deleteDatabase does not reliably remove journal sidecars.
        val sidecarsDeleted = listOf("-wal", "-shm", "-journal").all { suffix ->
            val sidecar = File(database.path + suffix)
            !sidecar.exists() || sidecar.delete()
        }
        return databaseDeleted && sidecarsDeleted && !database.exists()
    }

    private fun deleteDraftPreferences(context: Context): Boolean {
        // deleteSharedPreferences reports false when the file was already
        // absent, so confirm absence on disk instead of trusting its result.
        val file = File(context.applicationInfo.dataDir, "shared_prefs/$DRAFT_PREFERENCES.xml")
        context.deleteSharedPreferences(DRAFT_PREFERENCES)
        return !file.exists() && !File(file.path + ".bak").exists()
    }

    private fun deleteKeystoreEntry(): Boolean {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(KEY_ALIAS)) {
            keyStore.deleteEntry(KEY_ALIAS)
        }
        return !keyStore.containsAlias(KEY_ALIAS)
    }

    private fun deleteNotifications(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        NOTIFICATION_IDS.forEach(manager::cancel)
        // Reply notifications were tagged per conversation, so their tags are
        // unknowable here; deleting the channels removes anything still
        // posted to them. Unrelated Frecency notifications are untouched.
        CHANNEL_IDS.forEach(manager::deleteNotificationChannel)
        return CHANNEL_IDS.none { manager.getNotificationChannel(it) != null }
    }

    private const val MARKER_PREFERENCES = "frecency_migrations"
    private const val MARKER_KEY = "legacy_chat_cleanup_v1"
    private const val DATABASE_NAME = "dikciz-chat.sqlite"
    private const val DRAFT_PREFERENCES = "frecency_chat_drafts"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "dikciz-chat-credentials"
    private val CHANNEL_IDS = listOf(
        "dikciz-chat-active",
        "dikciz-chat-replies",
        "dikciz-chat-shortcut",
    )
    private val NOTIFICATION_IDS = listOf(78001, 78002, 78003)
}
