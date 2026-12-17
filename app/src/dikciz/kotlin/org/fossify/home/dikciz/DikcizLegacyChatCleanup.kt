package org.fossify.home.dikciz

import android.app.NotificationManager
import android.content.Context
import java.io.File
import java.security.KeyStore

/**
 * One-time cleanup of the removed built-in chat's private data on first run
 * after upgrade: its database, draft preferences, credential keystore entry,
 * notification channels and posted notifications. Assistant library files
 * under /sdcard/Dikciz/assistant are kept. Every step is idempotent and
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
        val succeeded = listOf(
            { deleteDatabase(application) },
            { application.deleteSharedPreferences(DRAFT_PREFERENCES) },
            { deleteKeystoreEntry() },
            { deleteNotifications(application) },
        ).map { step -> runCatching(step).isSuccess }
        if (succeeded.all { it }) {
            preferences.edit().putBoolean(MARKER_KEY, true).apply()
        }
    }

    private fun deleteDatabase(context: Context) {
        context.deleteDatabase(DATABASE_NAME)
        // deleteDatabase does not reliably remove journal sidecars.
        val database = context.getDatabasePath(DATABASE_NAME)
        listOf("-wal", "-shm", "-journal").forEach { suffix ->
            File(database.path + suffix).delete()
        }
    }

    private fun deleteKeystoreEntry() {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(KEY_ALIAS)) {
            keyStore.deleteEntry(KEY_ALIAS)
        }
    }

    private fun deleteNotifications(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        NOTIFICATION_IDS.forEach(manager::cancel)
        // Reply notifications were tagged per conversation, so their tags are
        // unknowable here; deleting the channels removes anything still
        // posted to them. Unrelated Frecency notifications are untouched.
        CHANNEL_IDS.forEach(manager::deleteNotificationChannel)
    }

    private const val MARKER_PREFERENCES = "frecency_migrations"
    private const val MARKER_KEY = "legacy_chat_cleanup_v1"
    private const val DATABASE_NAME = "dikciz-chat.sqlite"
    private const val DRAFT_PREFERENCES = "dikciz_chat_drafts"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "dikciz-chat-credentials"
    private val CHANNEL_IDS = listOf(
        "dikciz-chat-active",
        "dikciz-chat-replies",
        "dikciz-chat-shortcut",
    )
    private val NOTIFICATION_IDS = listOf(78001, 78002, 78003)
}
