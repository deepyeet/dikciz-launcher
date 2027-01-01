package org.fossify.home.dikciz

import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import java.io.File
import java.time.Duration
import org.fossify.home.R
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock

/** PL-8 8.1 (where a new or existing install keeps its Home) and 8.2 (the Power mode switch). */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [Pl8QuietFileObserver::class])
class Pl8FirstRunTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private lateinit var device: Pl8Device
    private val context get() = device.application

    @Before
    fun setUp() {
        device = Pl8Device()
        device.wipeToFreshInstall()
        DikcizBackupRestore.sourcePackageOverride =
            FrecencyPackages.CURRENT
    }

    @After
    fun tearDown() {
        DikcizBackupRestore.sourcePackageOverride = null
        device.close()
    }

    // --- 8.1 where the Home lives -------------------------------

    @Test
    fun aNewInstallIsPrivateWithPowerOffAndAsksForNothing() {
        val activity = device.relaunch()

        assertEquals(DikcizStoragePlace.Private, DikcizInstallState.storagePlace(context))
        assertFalse(DikcizPowerMode.isOn(context))
        assertEquals("welcome", DikcizWalkthroughStore.progress(context))
        val shadow = Shadows.shadowOf(activity)
        assertNull("no runtime permission request", shadow.lastRequestedPermission)
        assertNull("no Android settings screen", shadow.nextStartedActivity)
    }

    @Test
    fun startFreshWritesOnlyThePrivateHome() {
        val activity = device.relaunch()

        clickInDialog(activity, context.getString(R.string.dikciz_p4_walkthrough_skip))

        assertTrue(device.privateConfig.isFile)
        assertFalse(File(device.sharedRoot, "Frecency").exists())
        assertEquals("done", DikcizWalkthroughStore.progress(context))
    }

    @Test
    fun anExistingInstallKeepsItsFolderByteForByteAndSeesNoIntroduction() {
        val shared = device.seedSharedHome()
        context.getSharedPreferences("frecency_migrations", 0).edit().putBoolean("ran", true).commit()
        device.fileAccess(true)

        val activity = device.relaunch()

        assertEquals(DikcizStoragePlace.Shared, DikcizInstallState.storagePlace(context))
        assertTrue("an existing install keeps running", DikcizPowerMode.isOn(context))
        assertFalse(activity.maybeShowWalkthrough())
        assertNotNull(activity.homeConfiguration)
        assertArrayEquals(shared, device.sharedConfig.readBytes())
        assertFalse(device.privateConfig.exists())
    }

    @Test
    fun anUpdateOverASharedHomeCountsAsExisting() {
        device.seedSharedHome()
        device.fileAccess(true)
        val info = Shadows.shadowOf(context.packageManager)
            .getInternalMutablePackageInfo(context.packageName)
        info.firstInstallTime = 1_000
        info.lastUpdateTime = 2_000

        device.record()

        assertEquals(DikcizStoragePlace.Shared, DikcizInstallState.storagePlace(context))
    }

    @Test
    fun aReinstallBesideAnOldFolderStaysNewAndLeavesItAlone() {
        val shared = device.seedSharedHome()

        val activity = device.relaunch()

        assertEquals(DikcizStoragePlace.Private, DikcizInstallState.storagePlace(context))
        assertTrue(activity.maybeShowWalkthrough())
        assertArrayEquals(shared, device.sharedConfig.readBytes())
    }

    @Test
    fun losingTheRecordKeepsAPrivateHomePrivateAndOff() {
        device.record()
        HomeConfigStore(context).writeFreshStarterIfAbsent()
        context.deleteSharedPreferences(DikcizInstallState.PREFERENCES)

        device.relaunch()

        assertEquals(DikcizStoragePlace.Private, DikcizInstallState.storagePlace(context))
        assertFalse(DikcizPowerMode.isOn(context))
    }

    @Test
    fun usingAFolderAsksForFileAccessWithItsReasonAndPath() {
        val activity = device.relaunch()

        clickInDialog(activity, context.getString(R.string.dikciz_p4_walkthrough_adopt))
        val shown = textsOf(activity)
        assertTrue(shown, DikcizFolderAdoption.folderPath() in shown)
        assertNull(Shadows.shadowOf(activity).nextStartedActivity)
        clickInDialog(activity, context.getString(R.string.dikciz_adopt_allow))

        assertEquals(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Shadows.shadowOf(activity).nextStartedActivity.action,
        )
        assertTrue(DikcizWalkthroughStore.adoptRequested(context))
    }

    @Test
    fun grantingAccessToAFolderWithNoHomeReturnsToWelcomeAndWritesNothing() {
        device.record()
        DikcizWalkthroughStore.persistProgress(context, WalkthroughState.Adopt)
        DikcizWalkthroughStore.persistAdoptRequested(context, true)
        device.fileAccess(true)

        device.relaunch()

        assertEquals("welcome", DikcizWalkthroughStore.progress(context))
        assertEquals(DikcizStoragePlace.Private, DikcizInstallState.storagePlace(context))
        assertFalse(device.privateConfig.exists())
        assertFalse(device.sharedConfig.exists())
        assertEquals(0, device.restarts)
    }

    @Test
    fun restoringThroughThePickerWritesNoHomeBeforeItCommits() {
        val archive = backupFromElsewhere()
        val activity = device.relaunch()
        clickInDialog(activity, context.getString(R.string.dikciz_p4_walkthrough_restore))
        var homeAtCheckpoint: Boolean? = null
        DikcizBackupRestore.crashHook = { point ->
            if (point == "afterCheckpoint") homeAtCheckpoint = device.privateConfig.exists()
        }

        pickAndRestore(activity, archive, PASSPHRASE)

        assertEquals(false, homeAtCheckpoint)
        assertEquals("checklist", DikcizWalkthroughStore.progress(context))
        assertEquals(RESTORED_TITLE, homeTitle())
        assertNull(Shadows.shadowOf(activity).lastRequestedPermission)
    }

    @Test
    fun aWrongPassphraseKeepsTheFileChosenAndWritesNothing() {
        val archive = backupFromElsewhere()
        val activity = device.relaunch()
        clickInDialog(activity, context.getString(R.string.dikciz_p4_walkthrough_restore))

        pickAndLook(activity, archive, "not the passphrase")

        assertEquals("restore", DikcizWalkthroughStore.progress(context))
        assertEquals(Uri.fromFile(archive), DikcizWalkthroughRestore.picked)
        assertNull(DikcizWalkthroughRestore.preview)
        assertTrue(textsOf(activity), textsOf(activity).contains("Wrong password or damaged backup"))
        assertFalse(device.privateConfig.exists())
        // The same file, the right passphrase: the contents show.
        pickAndLook(activity, archive, PASSPHRASE)
        assertNotNull(DikcizWalkthroughRestore.preview)
    }

    @Test
    fun theContentsShowBeforeAnythingIsReplacedAndBackReturnsToThePassword() {
        val archive = backupFromElsewhere()
        val activity = device.relaunch()
        clickInDialog(activity, context.getString(R.string.dikciz_p4_walkthrough_restore))

        pickAndLook(activity, archive, PASSPHRASE)

        val shown = textsOf(activity)
        assertTrue(shown, shown.contains(context.getString(R.string.dikciz_backups_missing_heading)))
        assertTrue(shown, shown.contains("page"))
        assertFalse("looking writes no Home", device.privateConfig.exists())
        assertEquals(0, views(activity).filterIsInstance<EditText>().size)

        activity.activeDialog!!.onBackPressed()
        device.idle()

        assertEquals("restore", DikcizWalkthroughStore.progress(context))
        assertEquals(1, views(activity).filterIsInstance<EditText>().size)
        assertEquals(Uri.fromFile(archive), DikcizWalkthroughRestore.picked)
    }

    @Test
    fun aRestoreThatFailsAfterItsCheckpointLeavesNoHome() {
        val archive = backupFromElsewhere()
        val activity = device.relaunch()
        clickInDialog(activity, context.getString(R.string.dikciz_p4_walkthrough_restore))
        DikcizBackupRestore.crashHook = { point ->
            if (point == "afterCheckpoint") throw IllegalStateException("disk")
        }

        pickAndRestore(activity, archive, PASSPHRASE)

        assertEquals("welcome", DikcizWalkthroughStore.progress(context))
        assertFalse(device.privateConfig.exists())
        assertFalse(File(context.filesDir, "backup-work/restore.json").exists())
    }

    @Test
    fun aPrivateHomesOwnArchiveCanBePreviewedAndNothingElsePrivate() {
        device.newInstall()
        HomeConfigStore(context).writeFreshStarterIfAbsent()
        val path = createBackup()
        assertTrue(path, path.startsWith(context.filesDir.canonicalPath))

        val preview = DikcizBackups.execute(
            context,
            DikcizBackups.TYPE_PREVIEW,
            JSONObject().put("passphrase", PASSPHRASE).put("path", path),
        )

        assertEquals("ready_for_confirmation", preview.getString("state"))
        val outside = File(context.filesDir, "control/x.dikciz-backup")
        outside.parentFile?.mkdirs()
        File(path).copyTo(outside, overwrite = true)
        assertThrows(DikcizAutomationRequestException::class.java) {
            DikcizBackups.execute(
                context,
                DikcizBackups.TYPE_PREVIEW,
                JSONObject().put("passphrase", PASSPHRASE).put("path", outside.path),
            )
        }
    }

    @Test
    fun storagePlaceAndPowerModeAreInNoBackupAndNoConfiguration() {
        device.newInstall()
        HomeConfigStore(context).writeFreshStarterIfAbsent()
        DikcizInstallState.setPowerOn(context, true)

        val archive = File(createBackup()).readBytes()
        val payload = DikcizBackupCodec.decrypt(archive, PASSPHRASE.toCharArray()).toString(Charsets.UTF_8)

        val configuration = device.privateConfig.readText()
        for (secret in listOf("powerMode", "storagePlace", DikcizInstallState.PREFERENCES, "adoptRequested")) {
            assertFalse("$secret in the backup", secret in payload)
            assertFalse("$secret in the configuration", secret in configuration)
        }
    }

    // --- 8.2 Power mode -------------------------------------------

    @Test
    fun powerOffRefusesBridgesShellAndJobsButNotOrdinaryCommands() {
        device.newInstall()
        HomeConfigStore(context).writeFreshStarterIfAbsent()

        // The strongest caller there is, the owner token, through the real dispatch of the running Home.
        device.relaunch()
        val shell = ownerCommand(
            JSONObject().put("type", DikcizAutomationControlPlane.TYPE_SHELL).put("command", "true"),
        )
        assertEquals(DikcizPowerMode.ERROR_OFF, shell.getString("code"))
        assertEquals(DikcizPowerMode.OFF_MESSAGE, shell.getString("message"))
        val read = ownerCommand(JSONObject().put("type", DikcizAutomationControlPlane.TYPE_CONFIG_GET))
        assertEquals("result", read.getString("type"))
        val bridge = assertThrows(DikcizAutomationRequestException::class.java) {
            DikcizBridges.requireBridge(DikcizActor.ownerUi("test"), DikcizBridges.BRIDGE_MUSE)
        }
        assertEquals(DikcizPowerMode.ERROR_OFF, bridge.code)
        DikcizBridges.TYPES.filter { it !in DikcizPowerMode.ALWAYS_ALLOWED_BRIDGE_TYPES }.forEach {
            assertTrue(it, DikcizPowerMode.blocks(it))
        }
        for (type in listOf(
            DikcizShellStreams.TYPE_START,
            DikcizShellSessions.TYPE_START,
            DikcizCommandJobs.TYPE_START,
            DikcizPrivileged.TYPE_ACCESSIBILITY_GESTURE,
        )) {
            assertTrue(type, DikcizPowerMode.blocks(type))
        }

        DikcizInstallState.setPowerOn(context, true)
        DikcizBridges.TYPES.forEach(DikcizPowerMode::requireAllows)
        DikcizPowerMode.requireAllows(DikcizAutomationControlPlane.TYPE_SHELL)
    }

    @Test
    fun powerOffMakesTheTailnetNodeAndListenersRefuseToStart() {
        device.newInstall()

        var outcome: String? = null
        DikcizTsnetNode.startAsync(context, 1, 2) { outcome = it }
        DikcizControlPlaneRuntime.startControlPlanes()

        assertEquals("cancelled", outcome)
        assertFalse(DikcizControlPlaneRuntime.controlPlanesStarted)
        assertFalse(DikcizControlPlaneService.ensureStarted(context, true))
    }

    @Test
    fun aNewInstallShowsOnlyTheSwitchInThePowerGroup() {
        val off = SettingsRegistry.of(SettingsScreenId.POWER_AUTOMATION, powerOn = false).map { it.id }
        assertEquals(listOf(SettingsRegistry.POWER_MODE_ROW), off)
        val on = SettingsRegistry.of(SettingsScreenId.POWER_AUTOMATION, powerOn = true).map { it.id }
        assertEquals(SettingsRegistry.POWER_MODE_ROW, on.first())
        assertTrue(on.size > 1)
        SettingsRegistry.rows.forEach { row ->
            val shownOn = SettingsRegistry.screenOf(row, powerOn = true)
            assertEquals(row.id, row.screen, shownOn)
        }
    }

    @Test
    fun turningOnNeedsARealFingerAndTurningOffStops() {
        device.newInstall()
        DikcizWalkthroughStore.persistProgress(context, WalkthroughState.Done)
        val activity = device.relaunch()
        device.idle()

        activity.confirmPowerMode(turnOn = true) {}
        device.idle()
        val turnOn = activity.automationViews.getValue("settings:power-mode:turn-on")
        turnOn.performClick()
        assertFalse("automation and accessibility clicks cannot turn it on", DikcizPowerMode.isOn(context))

        fingerTap(turnOn)
        device.idle()
        assertTrue(DikcizPowerMode.isOn(context))

        activity.confirmPowerMode(turnOn = false) {}
        device.idle()
        activity.automationViews.getValue("settings:power-mode:turn-off").performClick()
        device.idle()
        assertFalse(DikcizPowerMode.isOn(context))
        assertFalse(DikcizControlPlaneRuntime.controlPlanesStarted)
    }

    @Test
    fun cancellingTheTurnOnSheetLeavesPowerOff() {
        device.newInstall()
        DikcizWalkthroughStore.persistProgress(context, WalkthroughState.Done)
        val activity = device.relaunch()

        activity.confirmPowerMode(turnOn = true) {}
        device.idle()
        (activity.activeDialog as android.app.AlertDialog)
            .getButton(android.content.DialogInterface.BUTTON_NEGATIVE)
            .performClick()
        device.idle()

        assertFalse(DikcizPowerMode.isOn(context))
    }

    // --- helpers ---------------------------------------------------

    private fun ownerCommand(request: JSONObject): JSONObject {
        val access = DikcizRemoteAccess("owner", "owner", setOf("owner")) { true }
        return DikcizLocalCommands.execute(DikcizActor.token(access), request, access).response
    }

    private fun createBackup(): String =
        DikcizBackups.execute(context, DikcizBackups.TYPE_CREATE, JSONObject().put("passphrase", PASSPHRASE))
            .getString("path")

    private fun backupFromElsewhere(): File {
        val assets = listOf(File("src/dikciz/assets"), File("app/src/dikciz/assets")).first { it.isDirectory }
        val source = HomeStorageEnvironment(
            sharedStorageRoot = temporary.newFolder("source-shared"),
            appPrivateFilesDir = temporary.newFolder("source-files"),
            hasSharedStorageAccess = { true },
            openAsset = { asset -> File(assets, asset).inputStream() },
        )
        val store = HomeConfigStore(source)
        val starter = store.loadOrCreate()
        store.save(
            starter.replacePage(starter.homePageID) { it.copy(title = RESTORED_TITLE) },
            DikcizUndoContext.system("testSeed", skipJournalReason = "test"),
        )
        val created = DikcizBackups.execute(source, DikcizBackups.TYPE_CREATE, JSONObject().put("passphrase", PASSPHRASE))
        return File(created.getString("path")).copyTo(temporary.newFile("elsewhere.dikciz-backup"), overwrite = true)
    }

    private fun pickAndRestore(activity: DikcizHomeActivity, archive: File, passphrase: String) {
        pickAndLook(activity, archive, passphrase)
        clickInDialog(activity, context.getString(R.string.dikciz_p4_walkthrough_restore_pick))
        settle()
    }

    private fun pickAndLook(activity: DikcizHomeActivity, archive: File, passphrase: String) {
        DikcizWalkthroughRestore.picked = Uri.fromFile(archive)
        val field = views(activity).filterIsInstance<EditText>().single()
        field.setText(passphrase)
        clickInDialog(activity, context.getString(R.string.dikciz_backups_look))
        settle()
    }

    private fun settle() {
        val deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos()
        do {
            Thread.sleep(20)
            device.idle()
        } while (DikcizWalkthroughRestore.gate.inFlight && System.nanoTime() < deadline)
        assertFalse("restore finished", DikcizWalkthroughRestore.gate.inFlight)
    }

    private fun homeTitle(): String {
        val configuration = HomeConfigStore(context).loadOrCreate()
        return configuration.pages.first { it.id == configuration.homePageID }.title
    }

    private fun views(activity: DikcizHomeActivity): List<View> {
        fun walk(view: View): List<View> = listOf(view) +
            ((view as? ViewGroup)?.let { group -> (0 until group.childCount).flatMap { walk(group.getChildAt(it)) } }
                ?: emptyList())
        return walk(activity.activeDialog!!.window!!.decorView)
    }

    private fun textsOf(activity: DikcizHomeActivity) =
        views(activity).filterIsInstance<TextView>().joinToString("\n") { it.text }

    private fun clickInDialog(activity: DikcizHomeActivity, label: String) {
        views(activity).filterIsInstance<TextView>().single { it.text.toString() == label }.performClick()
        device.idle()
    }

    private fun fingerTap(view: View) {
        // Past the sheet's arming delay.
        ShadowSystemClock.advanceBy(Duration.ofSeconds(2))
        val downTime = SystemClock.uptimeMillis()
        fun event(action: Int, time: Long) = MotionEvent.obtain(
            downTime,
            time,
            action,
            1,
            arrayOf(
                MotionEvent.PointerProperties().apply {
                    id = 0
                    toolType = MotionEvent.TOOL_TYPE_FINGER
                },
            ),
            arrayOf(
                MotionEvent.PointerCoords().apply {
                    x = view.width / 2f
                    y = view.height / 2f
                },
            ),
            0, 0, 1f, 1f, 3, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        view.dispatchTouchEvent(event(MotionEvent.ACTION_DOWN, downTime))
        view.dispatchTouchEvent(event(MotionEvent.ACTION_UP, downTime + 80))
    }

    private companion object {
        const val PASSPHRASE = "correct horse battery"
        const val RESTORED_TITLE = "From backup"
    }
}
