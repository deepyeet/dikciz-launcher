package org.fossify.home.dikciz

import android.app.AlertDialog
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiAudit
import org.fossify.home.dikciz.ui.UiPage
import org.fossify.home.dikciz.ui.UiRow
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.UiTheme
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowSystemClock

/**
 * D29-10: Root access page (four states, real-touch controls, off-main-thread
 * probe with progress/disabled state, failed turn-off save error + retry,
 * suspended-token reaffirmation, damaged reset, 4.7.5 limits), Termux
 * three-step checklist page, token editor shell warnings, and UI bar I-11.
 */
@RunWith(RobolectricTestRunner::class)
class RootAndTermuxPagesTest : UiStageTest() {

    private companion object {
        const val AFTER_OFF = "Magisk still allows Frecency. Remove it in Magisk, then tap Check. " +
            "Until then, limited tokens cannot use app-level shell."
    }

    private val running = mutableListOf<ActivityController<DikcizHomeActivity>>()
    private val opened = mutableListOf<DikcizHomeActivity>()
    private lateinit var tempFilesDir: File

    @Before
    fun setUp() {
        tempFilesDir = kotlin.io.path.createTempDirectory("d29-10-root-ui").toFile()
        DikcizRootUx.probeInFlight.set(false)
        DikcizRootUx.probeListener = null
        DikcizRootUx.returnToTermuxAfterPermission = false
        DikcizRootGate.resetForTest()
        DikcizRootGate.attachFilesDirForTest(tempFilesDir)
        DikcizBridges.resetForTest()
    }

    @After
    fun tearDown() {
        opened.forEach { it.activeDialog?.dismiss() }
        opened.clear()
        idle()
        running.forEach { it.pause().stop().destroy() }
        running.clear()
        idle()
        DikcizRootUx.probeInFlight.set(false)
        DikcizRootUx.probeListener = null
        DikcizRootUx.returnToTermuxAfterPermission = false
        DikcizRootGate.resetForTest()
        DikcizBridges.resetForTest()
        applyFontScale(1.0f)
        tempFilesDir.deleteRecursively()
    }

    private fun idle() = Shadows.shadowOf(Looper.getMainLooper()).idle()

    private fun launch(show: DikcizHomeActivity.() -> Unit): DikcizHomeActivity {
        val controller = Robolectric.buildActivity(DikcizHomeActivity::class.java)
            .create()
            .visible()
        running.add(controller)
        idle()
        val activity = controller.get().also(opened::add)
        activity.homeConfiguration = activity.homeConfigStore.loadFreshStarterConfiguration()
        activity.renderConfiguration()
        idle()
        File(activity.filesDir, "control").deleteRecursively()
        DikcizRootGate.attachFilesDirForTest(tempFilesDir)
        activity.show()
        idle()
        return activity
    }

    private fun views(root: View): List<View> = buildList {
        fun walk(view: View) {
            if (view.visibility != View.VISIBLE) return
            add(view)
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) walk(view.getChildAt(index))
            }
        }
        walk(root)
    }

    private fun DikcizHomeActivity.page(): UiPage = activeDialog as UiPage

    private fun DikcizHomeActivity.pageRoot(): View =
        page().window!!.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)

    private fun DikcizHomeActivity.pageTexts(): List<String> =
        views(pageRoot()).filterIsInstance<TextView>().map { it.text.toString() }

    private fun fingerTap(view: View, advanceSeconds: Long = 2L) {
        if (advanceSeconds > 0L) {
            ShadowSystemClock.advanceBy(Duration.ofSeconds(advanceSeconds))
        }
        val width = if (view.width > 0) view.width else 200
        val height = if (view.height > 0) view.height else 96
        if (view.width == 0 || view.height == 0) {
            view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, width, height)
        }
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
                    x = width / 2f
                    y = height / 2f
                },
            ),
            0, 0, 1f, 1f, 3, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        view.dispatchTouchEvent(event(MotionEvent.ACTION_DOWN, downTime))
        view.dispatchTouchEvent(event(MotionEvent.ACTION_UP, downTime + 80L))
    }

    private fun fakeProcess(exitCode: Int, output: String): Process = object : Process() {
        override fun getOutputStream(): OutputStream = ByteArrayOutputStream()
        override fun getInputStream(): InputStream = ByteArrayInputStream(output.toByteArray())
        override fun getErrorStream(): InputStream = ByteArrayInputStream(ByteArray(0))
        override fun waitFor(): Int = exitCode
        override fun waitFor(timeout: Long, unit: TimeUnit): Boolean = true
        override fun exitValue(): Int = exitCode
        override fun destroy() = Unit
    }

    private fun awaitProbeDone() {
        val deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos()
        while (DikcizRootUx.probeInFlight.get() && System.nanoTime() < deadline) {
            Thread.sleep(10)
            idle()
        }
        idle()
        assertFalse("probe should have finished", DikcizRootUx.probeInFlight.get())
    }

    @Test
    fun rootPageRendersAllFourStatesInPlainWordsWith475Limits() {
        // 1. Never on
        val neverOn = launch { showRootAccessSettings() }
        val neverOnTexts = neverOn.pageTexts().joinToString("\n")
        assertTrue(neverOnTexts, "Never on" in neverOnTexts)
        assertTrue(neverOnTexts, "Downgrading below 0.118" in neverOnTexts)
        assertTrue(neverOnTexts, "Cleared app data" in neverOnTexts)
        assertTrue(neverOnTexts, "Older grants" in neverOnTexts)
        assertTrue(neverOnTexts, "Shell uid" in neverOnTexts)
        assertTrue(neverOnTexts, "Check" in neverOnTexts)
        assertFalse((neverOn.automationViews.getValue(SEMANTIC_ROOT_TOGGLE) as UiRow).switchChecked)
        assertTrue(neverOn.automationViews.getValue(SEMANTIC_ROOT_TOGGLE).isEnabled)
        assertTrue(neverOn.automationViews.getValue(SEMANTIC_ROOT_CHECK).isEnabled)
        assertFalse(SEMANTIC_ROOT_RESET in neverOn.automationViews)
        neverOn.activeDialog?.dismiss()

        // 2. On
        DikcizRootGate.probeStarter = ProcessStarter { fakeProcess(0, "uid=0(root)\n") }
        DikcizRootGate.turnOn(DikcizActor.ownerUi("test"))
        val onActivity = launch { showRootAccessSettings() }
        val onTexts = onActivity.pageTexts().joinToString("\n")
        assertTrue(onTexts, "On" in onTexts)
        assertTrue((onActivity.automationViews.getValue(SEMANTIC_ROOT_TOGGLE) as UiRow).switchChecked)
        assertTrue(SEMANTIC_ROOT_RESET in onActivity.automationViews)
        onActivity.activeDialog?.dismiss()

        // 3. Off, not checked
        DikcizRootGate.turnOff(DikcizActor.ownerUi("test"))
        val offActivity = launch { showRootAccessSettings() }
        val offTexts = offActivity.pageTexts().joinToString("\n")
        assertTrue(offTexts, "Off, not checked" in offTexts)
        assertTrue(
            offTexts,
            "Magisk may still allow Frecency, so limited tokens cannot use app-level shell." in offTexts,
        )
        assertFalse((offActivity.automationViews.getValue(SEMANTIC_ROOT_TOGGLE) as UiRow).switchChecked)
        offActivity.activeDialog?.dismiss()

        // 4. Damaged
        val gateFile = File(tempFilesDir, "control/root-gate.json")
        gateFile.parentFile?.mkdirs()
        gateFile.writeText("{not-json")
        DikcizRootGate.attachFilesDirForTest(tempFilesDir)
        val damaged = launch { showRootAccessSettings() }
        val damagedTexts = damaged.pageTexts().joinToString("\n")
        assertTrue(damagedTexts, "Damaged" in damagedTexts)
        assertFalse(damaged.automationViews.getValue(SEMANTIC_ROOT_TOGGLE).isEnabled)
        assertFalse(damaged.automationViews.getValue(SEMANTIC_ROOT_CHECK).isEnabled)
        assertTrue(damaged.automationViews.getValue(SEMANTIC_ROOT_RESET).isEnabled)
    }

    @Test
    fun rootControlsRefuseSyntheticAndAutomationClicksAndRequireRealTouch() {
        val probeCalls = AtomicInteger(0)
        DikcizRootGate.probeStarter = ProcessStarter {
            probeCalls.incrementAndGet()
            fakeProcess(0, "uid=0(root)\n")
        }
        val activity = launch { showRootAccessSettings() }
        val toggle = activity.automationViews.getValue(SEMANTIC_ROOT_TOGGLE) as UiRow
        val check = activity.automationViews.getValue(SEMANTIC_ROOT_CHECK)

        // All root controls are under policy: so remote/automation tap is refused too.
        assertTrue(DikcizPolicy.isPolicySemanticId(SEMANTIC_ROOT_TOGGLE))
        assertTrue(DikcizPolicy.isPolicySemanticId(SEMANTIC_ROOT_CHECK))
        assertTrue(DikcizPolicy.isPolicySemanticId(SEMANTIC_ROOT_RESET))
        assertTrue(DikcizPolicy.isPolicySemanticId(SEMANTIC_ROOT_REAFFIRM_ALL))

        // Synthetic clicks do nothing and do not flip the switch.
        toggle.performClick()
        check.performClick()
        idle()
        assertEquals(0, probeCalls.get())
        assertEquals(DikcizRootGate.Phase.NeverOn, DikcizRootGate.state().phase)
        assertFalse(toggle.switchChecked)

        // Finger tap BEFORE arming delay is also refused.
        fingerTap(toggle, advanceSeconds = 0L)
        idle()
        assertEquals(0, probeCalls.get())
        assertEquals(DikcizRootGate.Phase.NeverOn, DikcizRootGate.state().phase)
    }

    @Test
    fun rootProbeRunsOffMainThreadWithProgressAndDisabledState() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val probeThread = AtomicReference<Thread>()
        val calls = AtomicInteger(0)
        DikcizRootGate.probeStarter = ProcessStarter {
            calls.incrementAndGet()
            probeThread.set(Thread.currentThread())
            started.countDown()
            assertTrue(release.await(5, TimeUnit.SECONDS))
            fakeProcess(0, "uid=0(root)\n")
        }
        val activity = launch { showRootAccessSettings() }
        val toggle = activity.automationViews.getValue(SEMANTIC_ROOT_TOGGLE)

        fingerTap(toggle)
        idle()
        assertTrue("probe must start on worker thread", started.await(3, TimeUnit.SECONDS))
        assertNotEquals(Looper.getMainLooper().thread, probeThread.get())

        // While probing: progress shown and controls disabled; second tap ignored.
        val probingTexts = activity.pageTexts().joinToString("\n")
        assertTrue(probingTexts, "Checking root access" in probingTexts)
        val disabledToggle = activity.automationViews.getValue(SEMANTIC_ROOT_TOGGLE)
        val disabledCheck = activity.automationViews.getValue(SEMANTIC_ROOT_CHECK)
        assertFalse("switch disabled while probing", disabledToggle.isEnabled)
        assertFalse("Check disabled while probing", disabledCheck.isEnabled)
        fingerTap(disabledToggle)
        fingerTap(disabledCheck)
        idle()
        assertEquals(1, calls.get())

        // Release probe -> completes on main thread and re-enables controls.
        release.countDown()
        awaitProbeDone()
        assertEquals(DikcizRootGate.Phase.On, DikcizRootGate.state().phase)
        val updatedToggle = activity.automationViews.getValue(SEMANTIC_ROOT_TOGGLE) as UiRow
        assertTrue(updatedToggle.switchChecked)
        assertTrue(updatedToggle.isEnabled)
        assertTrue(activity.automationViews.getValue(SEMANTIC_ROOT_CHECK).isEnabled)
    }

    @Test
    fun turnOffShowsExactAfterOffWordingAndCheckReturnsToNeverOn() {
        DikcizRootGate.probeStarter = ProcessStarter { fakeProcess(0, "uid=0(root)\n") }
        DikcizRootGate.turnOn(DikcizActor.ownerUi("test"))
        val activity = launch { showRootAccessSettings() }

        fingerTap(activity.automationViews.getValue(SEMANTIC_ROOT_TOGGLE))
        idle()
        assertEquals(DikcizRootGate.Phase.OffUnchecked, DikcizRootGate.state().phase)
        val afterOff = activity.pageTexts().joinToString("\n")
        assertTrue(afterOff, AFTER_OFF in afterOff)
        // The instruction shows once, on the state card, not twice.
        assertEquals(afterOff, 1, afterOff.split("Remove it in Magisk").size - 1)

        // Check with no su returns to NeverOn.
        DikcizRootGate.probeStarter = ProcessStarter {
            throw IOException("Cannot run program \"su\": error=2, No such file or directory")
        }
        fingerTap(activity.automationViews.getValue(SEMANTIC_ROOT_CHECK))
        awaitProbeDone()
        assertEquals(DikcizRootGate.Phase.NeverOn, DikcizRootGate.state().phase)
        assertTrue(activity.pageTexts().joinToString("\n").contains("Never on"))
    }

    @Test
    fun failedSaveOnTurnOffShowsClearErrorAndRetryRecovers() {
        DikcizRootGate.probeStarter = ProcessStarter { fakeProcess(0, "uid=0(root)\n") }
        DikcizRootGate.turnOn(DikcizActor.ownerUi("test"))
        DikcizRootGate.writeFileForTest = { _, _ -> throw IOException("No space left on device") }

        val activity = launch { showRootAccessSettings() }
        fingerTap(activity.automationViews.getValue(SEMANTIC_ROOT_TOGGLE))
        idle()

        // In-memory state is fail-closed OffUnchecked, but page must warn that disk still has On.
        assertEquals(DikcizRootGate.Phase.OffUnchecked, DikcizRootGate.state().phase)
        val errorTexts = activity.pageTexts().joinToString("\n")
        assertTrue(errorTexts, "Could not save Root off state" in errorTexts)
        assertTrue(errorTexts, "still On" in errorTexts)
        assertTrue(errorTexts, "restarts" in errorTexts)
        assertTrue(SEMANTIC_ROOT_RETRY_OFF in activity.automationViews)
        assertTrue(DikcizPolicy.isPolicySemanticId(SEMANTIC_ROOT_RETRY_OFF))

        // The warning outlives the page: the disk is still On.
        activity.activeDialog?.dismiss()
        activity.showRootAccessSettings()
        idle()
        val reopened = activity.pageTexts().joinToString("\n")
        assertTrue(reopened, "Could not save Root off state" in reopened)
        assertTrue(SEMANTIC_ROOT_RETRY_OFF in activity.automationViews)
        val retryOnReopened = activity.automationViews.getValue(SEMANTIC_ROOT_RETRY_OFF)

        // Synthetic click on Retry is refused.
        DikcizRootGate.writeFileForTest = null
        retryOnReopened.performClick()
        idle()
        assertTrue(SEMANTIC_ROOT_RETRY_OFF in activity.automationViews)

        // Real finger tap retries save cleanly and clears error.
        fingerTap(activity.automationViews.getValue(SEMANTIC_ROOT_RETRY_OFF))
        idle()
        assertFalse(SEMANTIC_ROOT_RETRY_OFF in activity.automationViews)
        val recovered = activity.pageTexts().joinToString("\n")
        assertFalse(recovered, "Could not save" in recovered)
        DikcizRootGate.attachFilesDirForTest(tempFilesDir)
        assertEquals(DikcizRootGate.Phase.OffUnchecked, DikcizRootGate.state().phase)
    }

    @Test
    fun suspendedHoldersAndDamagedResetRequireRealTouch() {
        val activity = launch {
            val authOnCurrentContext = DikcizRemoteAccessAuth(
                applicationContext.filesDir,
                checkNotNull(homeConfigStore.configurationFile.parentFile),
                dikcizLogger,
            )
            authOnCurrentContext.setPasswordFromPhone("invented-passphrase-1234".toCharArray())
            val created = authOnCurrentContext.tokenCommandFromPhone(
                JSONObject()
                    .put("action", "create")
                    .put("name", "Shell agent")
                    .put("permissions", JSONArray().put("command.shell")),
            )
            val tokenId = created.getJSONObject("item").getString("id")
            DikcizRootGate.clock = { System.currentTimeMillis() + 60_000L }
            DikcizRootGate.probeStarter = ProcessStarter { fakeProcess(0, "uid=0(root)\n") }
            DikcizRootGate.turnOn(DikcizActor.ownerUi("test"))
            showRootAccessSettings()
            idle()

            val holderId = "token:$tokenId"
            val reaffirmId = SEMANTIC_ROOT_REAFFIRM_PREFIX + holderId
            assertTrue(reaffirmId in automationViews)

            // Synthetic click refused.
            automationViews.getValue(reaffirmId).performClick()
            idle()
            assertTrue(holderId in DikcizRootGate.suspendedHolders(applicationContext))

            // Real finger tap reaffirms.
            fingerTap(automationViews.getValue(reaffirmId))
            idle()
            assertFalse(holderId in DikcizRootGate.suspendedHolders(applicationContext))
            assertFalse(reaffirmId in automationViews)
        }
        activity.activeDialog?.dismiss()

        // Damaged state reset via real touch only.
        val gateFile = File(tempFilesDir, "control/root-gate.json")
        gateFile.parentFile?.mkdirs()
        gateFile.writeText("{corrupt")
        DikcizRootGate.attachFilesDirForTest(tempFilesDir)
        val damaged = launch { showRootAccessSettings() }
        damaged.automationViews.getValue(SEMANTIC_ROOT_RESET).performClick()
        idle()
        assertEquals(DikcizRootGate.Phase.Damaged, DikcizRootGate.state().phase)

        fingerTap(damaged.automationViews.getValue(SEMANTIC_ROOT_RESET))
        idle()
        assertTrue(damaged.activeDialog is AlertDialog)
        val confirm = damaged.automationViews.getValue("$SEMANTIC_ROOT_RESET:confirm")
        confirm.performClick()
        idle()
        assertEquals(DikcizRootGate.Phase.Damaged, DikcizRootGate.state().phase)

        fingerTap(confirm)
        idle()
        assertEquals(DikcizRootGate.Phase.OffUnchecked, DikcizRootGate.state().phase)
    }

    private fun DikcizHomeActivity.openResetConfirmation() {
        fingerTap(automationViews.getValue(SEMANTIC_ROOT_RESET))
        idle()
        assertTrue(activeDialog is AlertDialog)
    }

    private fun DikcizHomeActivity.assertResetBackedOut(phase: DikcizRootGate.Phase) {
        assertEquals(phase, DikcizRootGate.state().phase)
        assertTrue(activeDialog is UiPage)
        val texts = pageTexts().joinToString("\n")
        assertFalse(texts, AFTER_OFF in texts)
    }

    private fun cancelAndBackOutOfReset(activity: DikcizHomeActivity, phase: DikcizRootGate.Phase) {
        activity.openResetConfirmation()
        (activity.activeDialog as AlertDialog).getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        idle()
        activity.assertResetBackedOut(phase)

        activity.openResetConfirmation()
        @Suppress("DEPRECATION")
        (activity.activeDialog as AlertDialog).onBackPressed()
        idle()
        activity.assertResetBackedOut(phase)
    }

    @Test
    fun cancelOrBackOnResetWhileOnChangesNothingAndSaysNothing() {
        DikcizRootGate.probeStarter = ProcessStarter { fakeProcess(0, "uid=0(root)\n") }
        DikcizRootGate.turnOn(DikcizActor.ownerUi("test"))
        val activity = launch { showRootAccessSettings() }
        cancelAndBackOutOfReset(activity, DikcizRootGate.Phase.On)

        // A confirmed reset does report it.
        activity.openResetConfirmation()
        fingerTap(activity.automationViews.getValue("$SEMANTIC_ROOT_RESET:confirm"))
        idle()
        assertEquals(DikcizRootGate.Phase.OffUnchecked, DikcizRootGate.state().phase)
        val texts = activity.pageTexts().joinToString("\n")
        assertTrue(texts, AFTER_OFF in texts)
    }

    @Test
    fun cancelOrBackOnResetWhileDamagedChangesNothingAndSaysNothing() {
        val gateFile = File(tempFilesDir, "control/root-gate.json")
        gateFile.parentFile?.mkdirs()
        gateFile.writeText("{corrupt")
        DikcizRootGate.attachFilesDirForTest(tempFilesDir)
        val activity = launch { showRootAccessSettings() }
        cancelAndBackOutOfReset(activity, DikcizRootGate.Phase.Damaged)
    }

    @Test
    fun failedResetSaveKeepsWarningAcrossReopenWithoutSuccessMessage() {
        DikcizRootGate.probeStarter = ProcessStarter { fakeProcess(0, "uid=0(root)\n") }
        DikcizRootGate.turnOn(DikcizActor.ownerUi("test"))
        DikcizRootGate.writeFileForTest = { _, _ -> throw IOException("No space left on device") }
        val activity = launch { showRootAccessSettings() }
        activity.openResetConfirmation()
        fingerTap(activity.automationViews.getValue("$SEMANTIC_ROOT_RESET:confirm"))
        idle()

        repeat(2) {
            val texts = activity.pageTexts().joinToString("\n")
            assertTrue(texts, "Could not save the reset Root state" in texts)
            assertFalse(texts, AFTER_OFF in texts)
            activity.activeDialog?.dismiss()
            activity.showRootAccessSettings()
            idle()
        }
    }

    @Test
    fun pageReopenedDuringProbeShowsTheOutcomeInsteadOfStayingOnChecking() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        DikcizRootGate.probeStarter = ProcessStarter {
            started.countDown()
            assertTrue(release.await(5, TimeUnit.SECONDS))
            fakeProcess(0, "uid=0(root)\n")
        }
        val activity = launch { showRootAccessSettings() }
        fingerTap(activity.automationViews.getValue(SEMANTIC_ROOT_TOGGLE))
        idle()
        assertTrue(started.await(3, TimeUnit.SECONDS))

        activity.activeDialog?.dismiss()
        activity.showRootAccessSettings()
        idle()
        assertTrue("Checking root access" in activity.pageTexts().joinToString("\n"))

        release.countDown()
        awaitProbeDone()
        val texts = activity.pageTexts().joinToString("\n")
        assertFalse(texts, "Checking root access" in texts)
        assertTrue(texts, "Root access is on." in texts)
        assertTrue(activity.automationViews.getValue(SEMANTIC_ROOT_TOGGLE).isEnabled)
        assertTrue(activity.automationViews.getValue(SEMANTIC_ROOT_CHECK).isEnabled)
    }

    @Test
    fun tokenEditorShowsShellWarningWhenFullOwnerAccessIsTicked() {
        val activity = launch {
            remoteAccessAuth.setPasswordFromPhone("invented-passphrase-1234".toCharArray())
            DikcizRemoteTokensSettings(this, remoteAccessAuth) { dialog, views ->
                showActiveDialog(dialog, policyDialog = true, onShown = {
                    views().forEach { (id, view) -> registerAutomationView(id, view) }
                })
            }.show()
        }
        activity.automationViews.getValue("remote-tokens:create").performClick()
        idle()
        val owner = activity.automationViews.getValue("remote-tokens:grant:owner")
        val warning = activity.automationViews.getValue("remote-tokens:shell-warning")
        assertEquals(View.GONE, warning.visibility)

        owner.performClick()
        idle()
        assertEquals(View.VISIBLE, warning.visibility)

        owner.performClick()
        idle()
        assertEquals(View.GONE, warning.visibility)
    }

    @Test
    fun termuxPageShowsThreeStepChecklistBuildRequirementAndMagiskNote() {
        // Pure checklist states across scenarios.
        val offSteps = DikcizRootUx.termuxChecklist(
            context.resources,
            DikcizBridgeUx.Input(termuxEnabled = false, termuxInstalled = false),
        )
        assertEquals(3, offSteps.size)
        assertEquals("Off", offSteps[0].state)
        assertEquals("Missing", offSteps[1].state)
        assertEquals("Cannot be checked until a command runs", offSteps[2].state)

        val playSteps = DikcizRootUx.termuxChecklist(
            context.resources,
            DikcizBridgeUx.Input(
                termuxEnabled = true,
                termuxInstalled = true,
                termuxRunCommandApiAvailable = false,
                termuxVariant = DikcizBridges.TERMUX_VARIANT_GOOGLE_PLAY,
            ),
        )
        assertEquals("On", playSteps[0].state)
        assertEquals("Cannot run", playSteps[1].state)
        assertTrue(playSteps[1].detail.contains("F-Droid"))
        assertEquals("Cannot be checked until a command runs", playSteps[2].state)

        val grantedSteps = DikcizRootUx.termuxChecklist(
            context.resources,
            DikcizBridgeUx.Input(
                termuxEnabled = true,
                termuxInstalled = true,
                termuxRunCommandApiAvailable = true,
                termuxPermissionGranted = true,
            ),
        )
        assertEquals("On", grantedSteps[0].state)
        assertEquals("Allowed", grantedSteps[1].state)
        assertEquals("Cannot be checked until a command runs", grantedSteps[2].state)

        // Rendered Termux page.
        val activity = launch { showTermuxSettings() }
        val texts = activity.pageTexts().joinToString("\n")
        assertTrue(texts, "1. Termux bridge in Frecency" in texts)
        assertTrue(texts, "2. Android RUN_COMMAND permission" in texts)
        assertTrue(texts, "3. allow-external-apps in Termux" in texts)
        assertTrue(texts, "Cannot be checked until a command runs" in texts)
        assertTrue(texts, "F-Droid or GitHub" in texts)
        assertTrue(texts, "Magisk" in texts)
        assertTrue(texts, "Turning Root access off in Frecency does not revoke" in texts)

        // Synthetic click on Termux toggle refused; real finger tap turns it on.
        activity.automationViews.getValue(SEMANTIC_TERMUX_TOGGLE).performClick()
        idle()
        assertFalse(DikcizBridges.state().termux.enabled)
        fingerTap(activity.automationViews.getValue(SEMANTIC_TERMUX_TOGGLE))
        idle()
        assertTrue(DikcizBridges.state().termux.enabled)
    }

    @Test
    fun tokenEditorShowsExactShellWarningAndRootOnLine() {
        val exactWarning = "Shell can read and change everything in Frecency, including its access tokens. Give it only to agents you trust fully."
        val exactRootOn = "Root is on. App-level shell needs the root permission too."

        fun openEditorAndFilterShell(): TextView {
            val activity = launch {
                remoteAccessAuth.setPasswordFromPhone("invented-passphrase-1234".toCharArray())
                DikcizRemoteTokensSettings(this, remoteAccessAuth) { dialog, views ->
                    showActiveDialog(dialog, policyDialog = true, onShown = {
                        views().forEach { (id, view) -> registerAutomationView(id, view) }
                    })
                }.show()
            }
            activity.automationViews.getValue("remote-tokens:create").performClick()
            idle()
            val filter = activity.automationViews.getValue("remote-tokens:filter") as EditText
            filter.setText("shell")
            idle()
            val warning = activity.automationViews.getValue("remote-tokens:shell-warning") as TextView
            assertEquals(View.VISIBLE, warning.visibility)
            return warning
        }

        // Root off -> shell warning only.
        val warningOff = openEditorAndFilterShell()
        assertEquals(exactWarning, warningOff.text.toString())
        assertFalse(warningOff.text.toString().contains(exactRootOn))

        // Root on -> shell warning AND root-on line.
        DikcizRootGate.probeStarter = ProcessStarter { fakeProcess(0, "uid=0(root)\n") }
        DikcizRootGate.turnOn(DikcizActor.ownerUi("test"))
        val warningOn = openEditorAndFilterShell()
        assertTrue(warningOn.text.toString().contains(exactWarning))
        assertTrue(warningOn.text.toString().contains(exactRootOn))
    }

    @Test
    fun rootAndTermuxPagesPassUiAuditAcrossFontScalesRtlLandscapeAndReducedMotion() {
        Settings.Global.putFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            0f,
        )
        val configs = listOf(
            Triple(1.0f, View.LAYOUT_DIRECTION_LTR, 412 to 915),
            Triple(1.3f, View.LAYOUT_DIRECTION_LTR, 412 to 915),
            Triple(2.0f, View.LAYOUT_DIRECTION_LTR, 412 to 915),
            Triple(1.0f, View.LAYOUT_DIRECTION_RTL, 412 to 915),
            Triple(1.0f, View.LAYOUT_DIRECTION_LTR, 800 to 412),
        )
        val screens: List<Pair<String, DikcizHomeActivity.() -> Unit>> = listOf(
            "root" to { showRootAccessSettings() },
            "termux" to { showTermuxSettings() },
        )
        for ((name, show) in screens) {
            for ((fontScale, direction, size) in configs) {
                applyFontScale(fontScale)
                val activity = launch(show)
                val root = activity.pageRoot()
                (root.parent as ViewGroup).removeView(root)
                val density = context.resources.displayMetrics.density
                val width = (size.first * density).toInt()
                val height = (6000 * density).toInt()
                val frame = FrameLayout(context).apply {
                    setBackgroundColor(UiTheme.current.background)
                    layoutDirection = direction
                    addView(root, FrameLayout.LayoutParams(width, height))
                }
                frame.measure(
                    View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
                )
                frame.layout(0, 0, width, height)
                val findings = UiAudit.audit(frame)
                    .map { it.key() }
                    .filterNot { it.startsWith("r7|") && "ScrollView" in it }
                assertEquals(
                    "$name font=$fontScale dir=$direction size=$size",
                    emptyList<String>(),
                    findings,
                )
                activity.activeDialog?.dismiss()
            }
        }
    }
}
