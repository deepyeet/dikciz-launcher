package org.fossify.home.dikciz

import android.content.Intent
import java.io.File
import org.fossify.home.dikciz.ui.UiMode
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * PL-8 8.1: the process dies at 20 places across first start, the introduction, restore, adopting a folder and the
 * Power mode switch. Each test leaves exactly what had reached disk at that place, starts a new process and checks
 * the same things: no half-written configuration, no lost Home, the introduction completes once, an adoption is fully
 * applied or not at all, and nothing runs that Power mode off forbids.
 */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [Pl8QuietFileObserver::class])
class Pl8KillPointTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private lateinit var device: Pl8Device
    private val context get() = device.application

    /** An Error, so the restore's own failure handler is skipped, as it is when the process dies. */
    private class Killed : Error("process killed")

    @Before
    fun setUp() {
        device = Pl8Device()
        device.newInstall()
        DikcizBackupRestore.sourcePackageOverride =
            FrecencyPackages.CURRENT
    }

    @After
    fun tearDown() {
        DikcizBackupRestore.sourcePackageOverride = null
        device.close()
    }

    // --- first start ---------------------------------------------

    @Test
    fun k01KilledBeforeTheInstallStateIsRecorded() {
        device.wipeToFreshInstall()

        val activity = device.relaunch()

        assertNewInstallState()
        assertTrue("introduction shows", activity.maybeShowWalkthrough())
        assertEquals("welcome", progress())
        assertNothingWritten()
    }

    @Test
    fun k02KilledRightAfterTheInstallStateCommit() {
        // Data this process wrote after recording must not turn it into an "existing" install.
        File(context.filesDir, "control").mkdirs()

        val activity = device.relaunch()

        assertNewInstallState()
        assertTrue(activity.maybeShowWalkthrough())
        assertNothingWritten()
    }

    @Test
    fun k03KilledOnWelcome() {
        DikcizWalkthroughStore.persistProgress(context, WalkthroughState.Welcome)

        val activity = device.relaunch()

        assertTrue(activity.maybeShowWalkthrough())
        assertEquals("welcome", progress())
        assertNothingWritten()
    }

    // --- start fresh and skip ------------------------------------

    @Test
    fun k04KilledOnTheHomeAppStep() {
        DikcizWalkthroughStore.persistProgress(context, WalkthroughState.HomeApp)

        val activity = device.relaunch()

        assertTrue(activity.maybeShowWalkthrough())
        assertEquals("home-app", progress())
        assertNothingWritten()
    }

    @Test
    fun k05KilledBetweenTheLastStarterWriteAndProgress() {
        DikcizWalkthroughStore.persistProgress(context, WalkthroughState.Style)
        DikcizWalkthroughStore.persistIntent(context, WalkthroughIntent(WalkthroughState.Done))
        HomeConfigStore(context).writeFreshStarterIfAbsent()
        val written = device.privateConfig.readBytes()

        val activity = device.relaunch()

        assertFalse(activity.maybeShowWalkthrough())
        assertEquals("done", progress())
        assertNull(DikcizWalkthroughStore.intent(context))
        assertArrayEquals("starter is not written twice", written, device.privateConfig.readBytes())
    }

    @Test
    fun k06KilledOnTheLookStepAfterChoosing() {
        DikcizWalkthroughStore.persistProgress(context, WalkthroughState.Style)
        DikcizWalkthroughStore.persistLookMode(context, UiMode.Light)

        val activity = device.relaunch()
        assertTrue(activity.maybeShowWalkthrough())

        assertEquals("style", progress())
        assertEquals(UiMode.Light, DikcizWalkthroughStore.lookMode(context))
        assertNothingWritten()
        activity.walkthroughEvent(WalkthroughState.Style, WalkthroughEvent.StyleDone)
        assertEquals("taxonomy", progress())
        assertNothingWritten()
        activity.walkthroughEvent(WalkthroughState.Taxonomy, WalkthroughEvent.TaxonomyDone)
        assertEquals("done", progress())
        assertEquals(UiMode.Light, HomeConfigStore(context).loadOrCreate().appearance.mode)
    }

    @Test
    fun k07KilledAfterTheIntroductionFinished() {
        HomeConfigStore(context).writeFreshStarterIfAbsent()
        DikcizWalkthroughStore.persistProgress(context, WalkthroughState.Done)
        val written = device.privateConfig.readBytes()

        val activity = device.relaunch()

        assertFalse("introduction does not run again", activity.maybeShowWalkthrough())
        assertEquals("done", progress())
        assertArrayEquals(written, device.privateConfig.readBytes())
    }

    @Test
    fun k08KilledBetweenSkipIntentAndStarterWrite() {
        DikcizWalkthroughStore.persistIntent(context, WalkthroughIntent(WalkthroughState.Done))

        val activity = device.relaunch()

        assertFalse(activity.maybeShowWalkthrough())
        assertEquals("done", progress())
        assertConfigurationParses(device.privateConfig)
    }

    // --- restore -------------------------------------------------

    @Test
    fun k09KilledOnTheRestoreScreenAfterPickingAFile() {
        DikcizWalkthroughStore.persistProgress(context, WalkthroughState.Restore)

        val activity = device.relaunch()

        assertTrue("restore screen asks again", activity.maybeShowWalkthrough())
        assertEquals("restore", progress())
        assertNull(DikcizWalkthroughRestore.picked)
        assertNothingWritten()
    }

    @Test
    fun k10KilledAfterTheRestoreCheckpoint() {
        killDuringRestore("afterCheckpoint")
        assertNothingWritten()

        val activity = device.relaunch()
        assertTrue(activity.maybeShowWalkthrough())

        assertEquals("restore", progress())
        assertFalse("an unmarked restore is rolled back", device.privateConfig.isFile)
        assertNoPendingRestore()
    }

    @Test
    fun k11KilledAfterTheRestoreCommitMarker() = assertRestoreFinishes("afterMarker")

    @Test
    fun k12KilledAfterTheRestoredConfiguration() = assertRestoreFinishes("afterConfig")

    @Test
    fun k13KilledAfterTheRestoredDocuments() = assertRestoreFinishes("afterDocuments")

    @Test
    fun k14KilledAfterTheRestoreBeforeItsChecklist() {
        restore(preview())
        val restored = device.privateConfig.readBytes()

        val activity = device.relaunch()
        assertTrue(activity.maybeShowWalkthrough())

        assertEquals("checklist", progress())
        activity.walkthroughEvent(WalkthroughState.Checklist, WalkthroughEvent.Skip)
        assertArrayEquals("Skip never writes a starter over it", restored, device.privateConfig.readBytes())
        assertRestoredHome()
    }

    // --- adopting a folder ---------------------------------------

    @Test
    fun k15KilledInAndroidSettingsAndAccessRefused() {
        val shared = device.seedSharedHome()
        requestAdopt()

        val activity = device.relaunch()
        assertTrue(activity.maybeShowWalkthrough())

        assertEquals("welcome", progress())
        assertFalse(DikcizWalkthroughStore.adoptRequested(context))
        assertEquals(DikcizStoragePlace.Private, DikcizInstallState.storagePlace(context))
        assertArrayEquals(shared, device.sharedConfig.readBytes())
        assertNothingWritten()
    }

    @Test
    fun k16KilledByAndroidWhenAccessWasGranted() {
        val shared = device.seedSharedHome()
        requestAdopt()
        device.fileAccess(true)

        // The launch alone adopts; on a phone the process is then replaced, so nothing else runs in this one.
        device.relaunch()

        assertAdopted(shared)
        assertEquals("restarts once onto the adopted folder", 1, device.restarts)
    }

    @Test
    fun k17KilledBetweenAdoptingAndRecordingItAsDone() {
        val shared = device.seedSharedHome()
        requestAdopt()
        device.fileAccess(true)
        assertTrue(DikcizInstallState.adoptSharedStorage(context))

        val activity = device.relaunch()

        assertFalse(activity.maybeShowWalkthrough())
        assertAdopted(shared)
        assertEquals("already in the adopted folder: no restart", 0, device.restarts)
    }

    @Test
    fun k18KilledBeforeTheRestartAfterAdopting() {
        val shared = device.seedSharedHome()
        device.fileAccess(true)
        assertTrue(DikcizInstallState.adoptSharedStorage(context))
        DikcizWalkthroughStore.persistProgress(context, WalkthroughState.Done)

        val activity = device.relaunch()

        assertFalse(activity.maybeShowWalkthrough())
        assertAdopted(shared)
    }

    // --- Power mode ----------------------------------------------

    @Test
    fun k19KilledAfterRecordingPowerOffBeforeStopping() {
        DikcizInstallState.setPowerOn(context, true)
        assertTrue(DikcizInstallState.setPowerOn(context, false))

        device.relaunch()

        assertFalse(DikcizPowerMode.isOn(context))
        assertFalse(DikcizControlPlaneService.ensureStarted(context, true))
        val service = Robolectric.buildService(DikcizControlPlaneService::class.java).create()
        service.get().onStartCommand(null, 0, 1)
        assertTrue("a sticky restart stops itself", Shadows.shadowOf(service.get()).isStoppedBySelf)
        val automation = Robolectric.buildService(DikcizAutomationService::class.java).create()
        automation.get().onStartCommand(Intent(), 0, 1)
        assertTrue(Shadows.shadowOf(automation.get()).isStoppedBySelf)
        DikcizControlPlaneRuntime.startControlPlanes()
        assertFalse(DikcizControlPlaneRuntime.controlPlanesStarted)
    }

    @Test
    fun k20KilledAfterRecordingPowerOnBeforeStarting() {
        assertTrue(DikcizInstallState.setPowerOn(context, true))

        device.relaunch()

        assertTrue(DikcizPowerMode.isOn(context))
        assertTrue("the next start is allowed", DikcizControlPlaneService.ensureStarted(context, true))
        assertEquals(DikcizStoragePlace.Private, DikcizInstallState.storagePlace(context))
    }

    // --- shared steps and checks ---------------------------------

    private fun progress() = DikcizWalkthroughStore.progress(context)

    private fun requestAdopt() {
        DikcizWalkthroughStore.persistProgress(context, WalkthroughState.Adopt)
        DikcizWalkthroughStore.persistAdoptRequested(context, true)
    }

    private fun assertNewInstallState() {
        assertEquals(DikcizStoragePlace.Private, DikcizInstallState.storagePlace(context))
        assertFalse(DikcizPowerMode.isOn(context))
    }

    private fun assertNothingWritten() {
        assertFalse("no private configuration", device.privateConfig.isFile)
    }

    private fun assertConfigurationParses(file: File) {
        assertTrue("${file.path} exists", file.isFile)
        JSONObject(file.readText())
        assertNotNull(HomeConfigStore(context).loadOrCreate())
    }

    private fun assertAdopted(sharedBytes: ByteArray) {
        assertEquals(DikcizStoragePlace.Shared, DikcizInstallState.storagePlace(context))
        assertEquals("done", progress())
        assertFalse(DikcizWalkthroughStore.adoptRequested(context))
        assertArrayEquals("adopting writes nothing", sharedBytes, device.sharedConfig.readBytes())
        assertNothingWritten()
        assertEquals(
            device.sharedConfig.canonicalPath,
            HomeConfigStore(context).configurationFile.canonicalPath,
        )
    }

    /** A backup made elsewhere, previewed the way the picker path does it, on the restore screen. */
    private fun preview(): JSONObject {
        val source = environment("source")
        val store = HomeConfigStore(source)
        val starter = store.loadOrCreate()
        store.save(
            starter.replacePage(starter.homePageID) { it.copy(title = RESTORED_TITLE) },
            DikcizUndoContext.system("testSeed", skipJournalReason = "test"),
        )
        val created = DikcizBackups.execute(
            source,
            DikcizBackups.TYPE_CREATE,
            JSONObject().put("passphrase", PASSPHRASE),
        )
        DikcizWalkthroughStore.persistProgress(context, WalkthroughState.Restore)
        return DikcizBackups.previewOwnerPick(
            context,
            File(created.getString("path")).readBytes(),
            PASSPHRASE.toCharArray(),
        )
    }

    private fun restore(preview: JSONObject) {
        DikcizBackups.execute(
            context,
            DikcizBackups.TYPE_RESTORE,
            JSONObject()
                .put("previewId", preview.getString("previewId"))
                .put("sha256", preview.getString("sha256"))
                .put("confirm", true)
                .put("activateAutomation", false),
        )
    }

    private fun killDuringRestore(point: String) {
        val preview = preview()
        assertNothingWritten()
        DikcizBackupRestore.crashHook = { at -> if (at == point) throw Killed() }
        val killed = runCatching { restore(preview) }.exceptionOrNull()
        assertTrue("restore reached $point: $killed", killed is Killed)
    }

    private fun assertRestoreFinishes(point: String) {
        killDuringRestore(point)

        val activity = device.relaunch()
        assertTrue(activity.maybeShowWalkthrough())

        assertEquals("checklist", progress())
        assertRestoredHome()
        assertNoPendingRestore()
    }

    private fun assertRestoredHome() {
        val configuration = HomeConfigStore(context).loadOrCreate()
        assertEquals(RESTORED_TITLE, configuration.pages.first { it.id == configuration.homePageID }.title)
    }

    private fun assertNoPendingRestore() =
        assertFalse(File(context.filesDir, "backup-work/restore.json").exists())

    private fun environment(name: String): HomeStorageEnvironment {
        val assets = listOf(File("src/dikciz/assets"), File("app/src/dikciz/assets")).first { it.isDirectory }
        return HomeStorageEnvironment(
            sharedStorageRoot = temporary.newFolder("$name-shared"),
            appPrivateFilesDir = temporary.newFolder("$name-files"),
            hasSharedStorageAccess = { true },
            openAsset = { asset -> File(assets, asset).inputStream() },
        )
    }

    private companion object {
        const val PASSPHRASE = "correct horse battery"
        const val RESTORED_TITLE = "From backup"
    }
}
