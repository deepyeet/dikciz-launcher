package org.fossify.home.dikciz

import android.annotation.SuppressLint
import android.Manifest
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import java.io.File

/** Where an install keeps its home folder. */
internal enum class DikcizStoragePlace(val key: String) {
    /** `filesDir/home`: a new install's default; needs no permission. */
    Private("private"),

    /** `/sdcard/Frecency` (legacy `Dikciz`): earlier installs, and an adopted folder. */
    Shared("shared"),
}

/**
 * Two facts about this install that are not configuration: where the home folder is, and whether Power mode is on. They
 * live in private preferences only, so no configuration write, backup, restore or remote command can carry them to
 * another install.
 *
 * [record] runs as the first statement of process start, before anything else writes private data, so whatever it finds
 * then was left by an earlier build. An install that was already in use keeps its shared folder with Power mode on:
 * nothing changes for it. A new install starts private with Power mode off. Both facts go in one commit; a process
 * killed before it decides again from the same evidence.
 *
 * With nothing recorded the answers are the ones every earlier build gave: shared folder, Power mode on.
 */
internal object DikcizInstallState {
    const val PREFERENCES = "frecency_install_state"
    const val PRIVATE_HOME_DIRECTORY = "home"
    private const val KEY_PLACE = "storagePlace"
    private const val KEY_POWER = "powerMode"
    private const val KEY_PAIRING = "pairingEnabled"
    private const val KEY_GRAPH_REPLAY = "graph_replay_version"
    private const val KEY_SMART_DEFAULTS_SEEN = "smart_defaults_seen"

    /** Preference files only an earlier run of the launcher can have left behind. */
    private val EARLIER_PREFERENCES = listOf(
        "walkthrough",
        "frecency_group_order",
        "frecency_permission_ux",
        "frecency_permission_requests",
        "internal-handoff",
        "frecency_migrations",
        "frecency_chat_drafts",
    )

    /** `filesDir` entries only an earlier run of the launcher can have left behind. */
    private val EARLIER_FILES = listOf(
        "control",
        "logs",
        "crash-loop-state.json",
        "frecency-events.json",
        "frecency-signals.json",
        "frecency-seasonal.json",
        "frecency-dock-stability.json",
        "frecency-dock-row.json",
        "app-graph-v1.json",
        "query-prior-v1.json",
        "undo-journal",
        "state-snapshots",
        "last-good-snapshot.json",
        "backup-work",
        "command-jobs",
        "share-inbox",
        "agent-cards-policy.json",
        "agent-cards.json",
        "icon-cache",
        "tsnet",
        "quarantine-archive",
        "frecency",
    )

    fun preferences(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    fun storagePlace(context: Context): DikcizStoragePlace =
        if (preferences(context).getString(KEY_PLACE, null) == DikcizStoragePlace.Private.key) {
            DikcizStoragePlace.Private
        } else {
            DikcizStoragePlace.Shared
        }

    fun powerOn(context: Context): Boolean = preferences(context).getBoolean(KEY_POWER, true)

    /**
     * D29-7: version of the one-time graph replay that
     * has completed on this install (0 = never; graphs
     * built before it may contain invented links).
     * Private to this install, like the other facts
     * here: a restore never carries it, so a restored
     * old graph is rebuilt once on this phone.
     */
    fun graphReplayVersion(context: Context): Int =
        preferences(context).getInt(KEY_GRAPH_REPLAY, 0)

    /**
     * D29-8 mirror: this phone has seen a smart-defaults
     * stamp. Fallback only; the stamp in the config is
     * the authority. A config replaced without a stamp
     * (old backup) gets an offer, not a silent change.
     */
    fun smartDefaultsSeen(context: Context): Boolean =
        preferences(context)
            .getBoolean(KEY_SMART_DEFAULTS_SEEN, false)

    fun setSmartDefaultsSeen(context: Context): Boolean =
        preferences(context).edit()
            .putBoolean(KEY_SMART_DEFAULTS_SEEN, true).commit()

    /**
     * D30-6: Turn-on-all Undo restores the exact prior
     * stamp; the seen mirror is cleared with it so the
     * restored state (Offer, pending notice, or no stamp)
     * is evaluated fresh on the next Home start.
     */
    fun clearSmartDefaultsSeen(context: Context): Boolean =
        preferences(context).edit()
            .remove(KEY_SMART_DEFAULTS_SEEN).commit()

    /** Synchronous, written only after the rebuilt graph file lands. */
    fun setGraphReplayVersion(
        context: Context,
        version: Int,
    ): Boolean = preferences(context).edit()
        .putInt(KEY_GRAPH_REPLAY, version).commit()

    /** Synchronous: a stop or start that follows must already see the new value, also after a kill. */
    fun setPowerOn(context: Context, on: Boolean): Boolean =
        preferences(context).edit().putBoolean(KEY_POWER, on).commit()

    /**
     * C2: typed-code pairing is on unless the owner turned it
     * off. Private install state only: no configuration,
     * backup or remote command can carry the value.
     */
    fun pairingOn(context: Context): Boolean =
        preferences(context).getBoolean(KEY_PAIRING, true)

    fun setPairingOn(context: Context, on: Boolean): Boolean =
        preferences(context).edit().putBoolean(KEY_PAIRING, on).commit()

    /** The adopted shared folder becomes this install's home. One write: either applied or not. */
    fun adoptSharedStorage(context: Context): Boolean =
        preferences(context).edit().putString(KEY_PLACE, DikcizStoragePlace.Shared.key).commit()

    fun record(context: Context) {
        record(context, Environment.getExternalStorageDirectory(), hasAllFilesAccess(context))
    }

    // commit(), not apply(): the first-boot storage-place
    // decision must be on disk before anything opens storage,
    // so a kill cannot re-decide from different evidence.
    @SuppressLint("ApplySharedPref")
    fun record(context: Context, sharedStorageRoot: File, allFilesAccess: Boolean) {
        val preferences = preferences(context)
        if (preferences.contains(KEY_PLACE)) return
        val sharedTree = if (allFilesAccess) observe(sharedStorageRoot) else SharedTreeState.NotChecked
        val privateTree = if (File(context.filesDir, "$PRIVATE_HOME_DIRECTORY/config.json").isFile) {
            PrivateTreeState.Present
        } else {
            PrivateTreeState.Absent
        }
        val existing = leftEarlierData(context) || updatedOverSharedHome(context, sharedTree)
        val resolution = StorageRootResolver.resolve(
            StorageFacts(
                recordedMode = RecordedStorageMode.None,
                samePackageUpgrade = existing,
                hasAllFilesAccess = allFilesAccess,
                sharedTree = sharedTree,
                privateTree = privateTree,
                // Production never writes `.owner-package`, so there is no lock to honour.
                ownerLock = OwnerLockState.Absent,
            ),
        )
        val place = when (resolution.mode) {
            StorageMode.Private -> DikcizStoragePlace.Private
            StorageMode.Power -> DikcizStoragePlace.Shared
            // No verdict: an install already in use stays where it was, even without its grant today.
            null -> if (existing) DikcizStoragePlace.Shared else DikcizStoragePlace.Private
        }
        preferences.edit()
            .putString(KEY_PLACE, place.key)
            .putBoolean(KEY_POWER, existing && privateTree != PrivateTreeState.Present)
            .commit()
    }

    private fun leftEarlierData(context: Context): Boolean {
        val preferenceDirectory = File(context.filesDir.parentFile, "shared_prefs")
        return EARLIER_PREFERENCES.any { File(preferenceDirectory, "$it.xml").isFile } ||
            EARLIER_FILES.any { File(context.filesDir, it).exists() } ||
            context.databaseList().any { it.startsWith("dikciz-") || it.startsWith("local-search") }
    }

    private fun updatedOverSharedHome(context: Context, sharedTree: SharedTreeState): Boolean {
        val held = sharedTree == SharedTreeState.Present || sharedTree == SharedTreeState.BothPresent ||
            sharedTree == SharedTreeState.LegacyOnly
        if (!held) return false
        val info = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
            ?: return false
        return info.lastUpdateTime != info.firstInstallTime
    }

    /** What the shared storage holds. Only meaningful with all-files access. */
    fun observe(sharedStorageRoot: File): SharedTreeState {
        val current = File(sharedStorageRoot, HomeConfigStore.CONFIGURATION_DIRECTORY_NAME)
        val legacy = File(sharedStorageRoot, HomeConfigStore.LEGACY_CONFIGURATION_DIRECTORY_NAME)
        val currentPresent = File(current, "config.json").isFile
        return when {
            currentPresent && legacy.isDirectory -> SharedTreeState.BothPresent
            currentPresent -> SharedTreeState.Present
            File(legacy, "config.json").isFile -> SharedTreeState.LegacyOnly
            current.isDirectory -> SharedTreeState.Empty
            else -> SharedTreeState.Absent
        }
    }

    fun hasAllFilesAccess(context: Context): Boolean =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            Environment.isExternalStorageManager()
        }
}
