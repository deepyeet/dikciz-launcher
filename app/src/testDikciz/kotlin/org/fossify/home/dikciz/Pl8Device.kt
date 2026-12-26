package org.fossify.home.dikciz

import android.app.AppOpsManager
import android.app.Application
import android.content.Intent
import android.os.Environment
import android.os.Looper
import android.os.Process
import java.io.File
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowEnvironment

/**
 * PL-8 test fixtures. [relaunch] is what a new process does after the old one died: only what reached disk survives,
 * statics are empty, and the application records the install state again before the activity exists.
 */
internal class Pl8Device {
    val application: Application = RuntimeEnvironment.getApplication()
    var restarts = 0
    private val activities = mutableListOf<ActivityController<DikcizHomeActivity>>()
    private val originalRestart = DikcizFolderAdoption.restartProcess

    init {
        ShadowEnvironment.addExternalDir("shared")
        fileAccess(false)
        DikcizFolderAdoption.restartProcess = { restarts += 1 }
        forgetProcess()
    }

    val sharedRoot: File get() = Environment.getExternalStorageDirectory()
    val sharedConfig: File get() = File(sharedRoot, "Frecency/config.json")
    val privateConfig: File get() = File(application.filesDir, "home/config.json")

    fun fileAccess(granted: Boolean) {
        Shadows.shadowOf(application.getSystemService(AppOpsManager::class.java)).setMode(
            "android:manage_external_storage",
            Process.myUid(),
            application.packageName,
            if (granted) AppOpsManager.MODE_ALLOWED else AppOpsManager.MODE_IGNORED,
        )
    }

    /** As Android leaves a package that was just installed: no preferences, no files, no databases. */
    fun wipeToFreshInstall() {
        File(application.filesDir.parentFile, "shared_prefs").listFiles().orEmpty().forEach {
            application.deleteSharedPreferences(it.name.removeSuffix(".xml"))
        }
        listOf(DikcizInstallState.PREFERENCES, "walkthrough").forEach { application.deleteSharedPreferences(it) }
        application.databaseList().forEach { application.deleteDatabase(it) }
        application.filesDir.listFiles().orEmpty().forEach { it.deleteRecursively() }
        File(sharedRoot, "Frecency").deleteRecursively()
    }

    /** A fresh install that has already recorded its state: private home, Power mode off. */
    fun newInstall() {
        wipeToFreshInstall()
        record()
    }

    /** What a starting process does before any activity: record once, then build the runtime from it. */
    fun record() {
        DikcizInstallState.record(application, sharedRoot, DikcizInstallState.hasAllFilesAccess(application))
        DikcizControlPlaneRuntime.init(application)
    }

    /** A home already in the shared folder, as an earlier install left it. */
    fun seedSharedHome(): ByteArray {
        val assets = listOf(File("src/dikciz/assets"), File("app/src/dikciz/assets")).first { it.isDirectory }
        HomeConfigStore(
            HomeStorageEnvironment(
                sharedStorageRoot = sharedRoot,
                appPrivateFilesDir = File(application.cacheDir, "seed-files").apply { mkdirs() },
                hasSharedStorageAccess = { true },
                openAsset = { asset -> File(assets, asset).inputStream() },
            ),
        ).loadOrCreate()
        return sharedConfig.readBytes()
    }

    fun relaunch(intent: Intent? = null): DikcizHomeActivity {
        forgetProcess()
        record()
        // The whole launch, so what decides what shows (onStart, onResume) runs as it does on a phone.
        val controller = Robolectric.buildActivity(DikcizHomeActivity::class.java, intent)
        activities.add(controller)
        controller.create().start().resume().visible()
        idle()
        return controller.get()
    }

    fun idle() = Shadows.shadowOf(Looper.getMainLooper()).idle()

    private fun dismissAllDialogs() {
        ShadowDialog.getShownDialogs().forEach { dialog -> runCatching { dialog.dismiss() } }
        runCatching { idle() }
    }

    private fun forgetProcess() {
        DikcizHomeProcessCache.process.invalidateConfiguration()
        DikcizSurfaceStateHolder.clearForReset()
        DikcizDeviceInspection.activityCreateCount = 0
        DikcizWalkthroughRestore.forget()
        DikcizBackupScreens.openAfterIntroduction = null
        DikcizBackupScreens.restoring = false
        DikcizBackupScreens.restored = null
        DikcizBackupScreens.restoreError = null
        DikcizBackupScreens.checklistViews = emptyMap()
        DikcizIntroduction.reset()
        DikcizBackupRestore.crashHook = null
        DikcizControlPlaneService.clearStopOptOut()
        DikcizControlPlaneRuntime.forgetProcessForTest()
    }

    fun close() {
        // A walkthrough step that finished has already asked for a new activity; let that happen first.
        runCatching { idle() }
        // Later tests share this JVM: a dialog left attached would send their messages to a toast, and a launcher
        // left running keeps its whole home in memory.
        dismissAllDialogs()
        activities.forEach { controller -> runCatching { controller.pause().stop().destroy() } }
        activities.clear()
        runCatching { idle() }
        dismissAllDialogs()
        forgetProcess()
        DikcizFolderAdoption.restartProcess = originalRestart
        File(sharedRoot, "Frecency").deleteRecursively()
    }
}
