package org.fossify.home.dikciz

import android.annotation.SuppressLint
import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiButtonKind
import org.fossify.home.dikciz.ui.UiPage

/** What the first-run "use my folder" request came to. */
internal enum class AdoptOutcome { Adopt, NotAllowed, NoFolder }

/**
 * Adopting an existing Frecency folder on a private install (PL-8 8.1). This is the only place first run asks for file
 * access. The decision is [HomeCutoverMachine]'s adopt arm; applying it is one preference write, so a killed process
 * finds the folder either adopted or untouched. Nothing is written into the folder.
 */
internal object DikcizFolderAdoption {
    private const val PERMISSION_REQUEST_CODE = 7801

    /** The folder the adopt screen names. */
    // Display text: /sdcard/Frecency is the canonical name
    // the owner sees in file managers and docs; the real
    // path is resolved by HomeConfigStore, never from this.
    @SuppressLint("SdCardPath")
    fun folderPath(): String = "/sdcard/" + HomeConfigStore.CONFIGURATION_DIRECTORY_NAME

    fun decide(granted: Boolean, tree: SharedTreeState): AdoptOutcome {
        var step = HomeCutoverMachine.transition(HomeCutoverState.Undecided(), HomeCutoverEvent.ChooseAdopt)
        if (!granted) return AdoptOutcome.NotAllowed
        step = HomeCutoverMachine.transition(step.state, HomeCutoverEvent.GrantGranted)
        // Production never writes `.owner-package`, so there is no lock to honour.
        step = HomeCutoverMachine.transition(
            step.state,
            HomeCutoverEvent.SharedTreeObserved(tree, OwnerLockState.Absent),
        )
        step = HomeCutoverMachine.transition(
            step.state,
            HomeCutoverEvent.OwnerLockRechecked(tree, OwnerLockState.Absent),
        )
        return if (HomeCutoverEffect.AdoptSharedTree in step.effects) AdoptOutcome.Adopt else AdoptOutcome.NoFolder
    }

    /** Restarts the process so every store opens the adopted folder. Replaced in tests. */
    @Volatile
    var restartProcess: (Activity) -> Unit = { activity ->
        activity.startActivity(Intent.makeRestartActivityTask(activity.componentName))
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    /** Opens Android's file access screen (the runtime prompt before Android 11). */
    fun requestFileAccess(activity: Activity): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            activity.requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), PERMISSION_REQUEST_CODE)
            return true
        }
        val own = Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:" + activity.packageName),
        )
        return listOf(own, Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)).any { intent ->
            try {
                activity.startActivity(intent)
                true
                // detekt: a phone without this settings screen tries the next one; the caller says if none opened
            } catch (_: ActivityNotFoundException) {
                false
            }
        }
    }
}

/** The adopt screen: why access is needed and which folder, before Android is asked. */
internal fun DikcizHomeActivity.renderWalkthroughAdopt(state: WalkthroughState): UiPage {
    val private = DikcizInstallState.storagePlace(this) == DikcizStoragePlace.Private
    val granted = DikcizInstallState.hasAllFilesAccess(this)
    val back = { walkthroughEvent(state, WalkthroughEvent.AdoptDeniedOrInvalid) }
    return showIntroScreen(
        title = getString(R.string.dikciz_adopt_title),
        onSkip = { walkthroughEvent(state, WalkthroughEvent.Skip) },
        onBack = back,
    ) {
        sentence(getString(R.string.dikciz_adopt_body, DikcizFolderAdoption.folderPath()))
        verb(if (granted) R.string.dikciz_adopt_use else R.string.dikciz_adopt_allow, UiButtonKind.Filled) {
            if (private) startAdoption(state) else checkSharedFolder(state)
        }
        // The steps for a greyed-out switch open on this screen, not in a dialog over it.
        if (!granted && DikcizIntroduction.adoptHelp) {
            sentence(getString(R.string.dikciz_p4_restricted_body))
            verb(R.string.dikciz_p4_restricted_open_app_info, UiButtonKind.Quiet) { openAppInfo() }
        } else if (!granted) {
            verb(R.string.dikciz_adopt_greyed, UiButtonKind.Text) {
                DikcizIntroduction.adoptHelp = true
                renderWalkthrough(state)
            }
        }
    }
}

private fun DikcizHomeActivity.startAdoption(state: WalkthroughState) {
    // Durable before leaving: Android may end the process while the owner is in its settings.
    DikcizWalkthroughStore.persistAdoptRequested(this, true)
    if (DikcizInstallState.hasAllFilesAccess(this)) {
        resolvePendingAdopt()
        return
    }
    if (!DikcizFolderAdoption.requestFileAccess(this)) {
        DikcizWalkthroughStore.persistAdoptRequested(this, false)
        DikcizMessages.show(this, R.string.dikciz_adopt_no_settings, long = true)
        walkthroughEvent(state, WalkthroughEvent.AdoptDeniedOrInvalid)
    }
}

/** An install already on the shared folder: the folder is its home as soon as a configuration is there. */
private fun DikcizHomeActivity.checkSharedFolder(state: WalkthroughState) {
    if (homeConfigStore.hasExistingConfiguration()) {
        walkthroughEvent(state, WalkthroughEvent.AdoptGrantedValid)
    } else {
        DikcizMessages.show(this, getString(R.string.dikciz_adopt_missing, DikcizFolderAdoption.folderPath()), long = true)
        walkthroughEvent(state, WalkthroughEvent.AdoptDeniedOrInvalid)
    }
}

/**
 * The owner is back from Android's file access screen (or the process restarted while there). Applies the adoption, or
 * returns to Welcome with nothing changed. True when a request was pending, so the caller stops loading.
 */
internal fun DikcizHomeActivity.resolvePendingAdopt(): Boolean {
    if (isSafeMode || homeConfiguration != null || !DikcizWalkthroughStore.adoptRequested(this)) return false
    // Already applied (the process died before recording the walkthrough as done): resume reconciles it.
    if (DikcizInstallState.storagePlace(this) != DikcizStoragePlace.Private) return false
    val granted = DikcizInstallState.hasAllFilesAccess(this)
    val tree = if (granted) {
        DikcizInstallState.observe(Environment.getExternalStorageDirectory())
    } else {
        SharedTreeState.NotChecked
    }
    val outcome = DikcizFolderAdoption.decide(granted, tree)
    if (outcome == AdoptOutcome.Adopt && DikcizInstallState.adoptSharedStorage(this)) {
        DikcizWalkthroughStore.persistProgress(this, WalkthroughState.Done)
        DikcizFolderAdoption.restartProcess(this)
        return true
    }
    DikcizWalkthroughStore.persistAdoptRequested(this, false)
    val message = when (outcome) {
        AdoptOutcome.NotAllowed -> getString(R.string.dikciz_adopt_refused)
        AdoptOutcome.NoFolder -> getString(R.string.dikciz_adopt_missing, DikcizFolderAdoption.folderPath())
        AdoptOutcome.Adopt -> getString(R.string.dikciz_adopt_failed)
    }
    DikcizMessages.show(this, message, long = true)
    walkthroughEvent(WalkthroughState.Adopt, WalkthroughEvent.AdoptDeniedOrInvalid)
    return true
}
