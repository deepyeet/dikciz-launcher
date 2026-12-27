package org.fossify.home.dikciz

import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import java.io.File
import java.time.Duration
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiStageTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.shadows.ShadowToast

/**
 * PL-10 E6 C1: the "Allow remote access" switch always shows
 * what is saved, and says why it refused anything that is not
 * a pressed finger.
 */
@RunWith(RobolectricTestRunner::class)
class Pl10RemoteAuthSwitchTest : UiStageTest() {

    private val running =
        mutableListOf<ActivityController<DikcizHomeActivity>>()

    @Before
    fun sharedStorage() {
        ShadowEnvironment.addExternalDir("shared")
        // While one of these is current, `tap` looks up IDs on
        // it instead of Home. An earlier test may leave one.
        DikcizOperationsActivity.current()?.finish()
        DikcizDeviceAccessActivity.current()?.finish()
    }

    @After
    fun destroyActivities() {
        running.forEach {
            it.get().activeDialog?.dismiss()
            it.pause().stop().destroy()
        }
        running.clear()
        idle()
    }

    private fun idle(milliseconds: Long = SETTLE_MS) =
        Shadows.shadowOf(Looper.getMainLooper())
            .idleFor(Duration.ofMillis(milliseconds))

    /** The page, opened with access saved as [enabled]. */
    private fun open(enabled: Boolean): DikcizHomeActivity {
        val controller = Robolectric
            .buildActivity(DikcizHomeActivity::class.java)
            .create().visible()
        running.add(controller)
        idle()
        val activity = controller.get()
        activity.homeConfiguration =
            activity.homeConfigStore.loadFreshStarterConfiguration()
        activity.renderConfiguration()
        idle()
        File(activity.remoteAccessAuth.status().file).delete()
        activity.remoteAccessAuth.setPasswordFromPhone(PASSWORD.toCharArray())
        activity.remoteAccessAuth.setEnabledFromPhone(enabled)
        ShadowToast.reset()
        activity.showRemoteAccessAuthSettings()
        idle()
        return activity
    }

    private fun DikcizHomeActivity.switch(): SwitchCompat =
        automationViews.getValue(SWITCH_ID) as SwitchCompat

    private fun SwitchCompat.event(downTime: Long, action: Int, x: Float) {
        val event = MotionEvent.obtain(
            downTime, SystemClock.uptimeMillis(), action, x, height / 2f, 0,
        )
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        dispatchTouchEvent(event)
        event.recycle()
    }

    private fun SwitchCompat.tap() {
        val down = SystemClock.uptimeMillis()
        event(down, MotionEvent.ACTION_DOWN, width - THUMB_INSET)
        idle(TAP_HOLD_MS)
        event(down, MotionEvent.ACTION_UP, width - THUMB_INSET)
        idle(UP_SETTLE_MS)
    }

    /** The thumb dragged towards off, [stepMilliseconds] per move. */
    private fun SwitchCompat.slideOff(stepMilliseconds: Long) {
        // Only inside a scrolling page does Android delay the
        // pressed state, which is what tells a flick apart.
        assertTrue(generateSequence(parent) { it.parent }.any { it is ScrollView })
        val start = width - THUMB_INSET
        val down = SystemClock.uptimeMillis()
        event(down, MotionEvent.ACTION_DOWN, start)
        idle(stepMilliseconds)
        for (move in 1..SLIDE_MOVES) {
            event(down, MotionEvent.ACTION_MOVE, start - move * SLIDE_STEP_PX)
            idle(stepMilliseconds)
        }
        event(down, MotionEvent.ACTION_UP, start - SLIDE_MOVES * SLIDE_STEP_PX)
        idle(UP_SETTLE_MS)
    }

    private fun SwitchCompat.talkBackClick() {
        performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null)
    }

    private fun SwitchCompat.enterKey() {
        requestFocus()
        onKeyDown(
            KeyEvent.KEYCODE_ENTER,
            KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER),
        )
        onKeyUp(
            KeyEvent.KEYCODE_ENTER,
            KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER),
        )
    }

    /** The real `tap` command, not a shortcut around its gates. */
    private fun DikcizHomeActivity.automationTap() {
        tapAutomationView(
            DikcizAutomationCommand(
                DikcizAutomationControlPlane.TYPE_TAP,
                JSONObject().put(DikcizAutomationControlPlane.KEY_SEMANTIC_ID, SWITCH_ID),
                actor = DikcizActor.ownerUi("test"),
            ),
        )
    }

    private fun DikcizHomeActivity.assertShownAndSaved(expected: Boolean, path: String) {
        idle(LONG_SETTLE_MS)
        assertEquals("$path saved", expected, remoteAccessAuth.status().enabled)
        assertEquals("$path shown", expected, switch().isChecked)
        val snapshot = describeAutomationView(SWITCH_ID, switch())
        assertEquals("$path snapshot", expected, snapshot.getBoolean("checked"))
    }

    private fun DikcizHomeActivity.assertRefusalMessage(path: String) {
        assertEquals("$path messages", 1, ShadowToast.shownToastCount())
        assertEquals(
            path,
            getString(R.string.dikciz_real_touch_required),
            ShadowToast.getTextOfLatestToast(),
        )
    }

    private fun assertNoMessage(path: String) {
        assertEquals("$path messages", 0, ShadowToast.shownToastCount())
    }

    private fun assertRefused(
        saved: Boolean,
        path: String,
        act: DikcizHomeActivity.() -> Unit,
    ) {
        val activity = open(saved)
        activity.act()
        activity.assertShownAndSaved(saved, path)
        activity.assertRefusalMessage(path)
    }

    private fun assertAccepted(
        saved: Boolean,
        path: String,
        act: DikcizHomeActivity.() -> Unit,
    ) {
        val activity = open(saved)
        activity.act()
        activity.assertShownAndSaved(!saved, path)
        assertNoMessage(path)
    }

    @Test
    fun onTalkBackClickIsRefused() =
        assertRefused(true, "TalkBack") { switch().talkBackClick() }

    @Test
    fun onEnterKeyIsRefused() =
        assertRefused(true, "Enter") { switch().enterKey() }

    @Test
    fun onAutomationTapIsRefused() =
        assertRefused(true, "automation") { automationTap() }

    @Test
    fun onQuickFlickIsRefused() =
        assertRefused(true, "quick flick") { switch().slideOff(FLICK_STEP_MS) }

    @Test
    fun onFingerTapTurnsOff() =
        assertAccepted(true, "tap") { switch().tap() }

    @Test
    fun onSlowSlideTurnsOff() =
        assertAccepted(true, "slow slide") { switch().slideOff(SLOW_STEP_MS) }

    @Test
    fun offTalkBackClickIsRefused() =
        assertRefused(false, "TalkBack") { switch().talkBackClick() }

    @Test
    fun offAutomationTapIsRefused() =
        assertRefused(false, "automation") { automationTap() }

    @Test
    fun offFingerTapTurnsOn() =
        assertAccepted(false, "tap") { switch().tap() }

    /** The switch is set by code here: that is not a refusal. */
    @Test
    fun savingAPasswordWhilePausedTurnsOnAndSaysOnlyThat() {
        val activity = open(false)
        listOf(
            "remote-auth:password",
            "remote-auth:password-confirmation",
        ).forEach { (activity.automationViews.getValue(it) as TextView).text = NEW_PASSWORD }
        activity.automationViews.getValue("remote-auth:set-password").performClick()
        activity.assertShownAndSaved(true, "save password")
        assertEquals(1, ShadowToast.shownToastCount())
        assertEquals(
            activity.getString(R.string.dikciz_remote_auth_password_saved),
            ShadowToast.getTextOfLatestToast(),
        )
    }

    /**
     * Audit of every production caller of setEnabledFromPhone,
     * so a new one cannot appear unnoticed:
     * - this page's switch, behind `isPressed`;
     * - Stop all, which can only pass `false`;
     * - the MCP shortcut tile (DikcizDockToggles), which is
     *   NOT real-touch gated and is outside E6 C1.
     */
    @Test
    fun onlyTheKnownCallersChangeRemoteAccess() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "app/src/dikciz/kotlin") }
            .first { it.isDirectory }
        val calls = root.walkTopDown()
            .filter { it.extension == "kt" }
            .flatMap { file ->
                file.readLines().map(String::trim)
                    .filter { CALL in it && !it.startsWith("fun ") && !it.startsWith("*") }
                    .map { "${file.name}: $it" }
            }
            .sorted().toList()
        assertEquals(
            listOf(
                "DikcizHomeActivity.kt: remoteAccessAuth.setEnabledFromPhone(enabled)",
                "PowerAutomationScreens.kt: remoteAccessAuth.setEnabledFromPhone(enabled)",
                "PowerAutomationScreens.kt: remoteAccessAuth.setEnabledFromPhone(false)",
            ),
            calls,
        )
        val listener = File(root, "org/fossify/home/dikciz/PowerAutomationScreens.kt")
            .readText()
            .substringAfter("authEnabled.setOnCheckedChangeListener")
            .substringBefore("val page = settingsPage(")
        val guard = listener.indexOf("if (!authEnabled.isPressed)")
        val refusal = listener.indexOf("return@setOnCheckedChangeListener", guard)
        assertTrue(guard >= 0 && refusal > guard)
        assertTrue(listener.indexOf(CALL) > refusal)
    }

    private companion object {
        const val SWITCH_ID = DikcizHomeActivity.SEMANTIC_REMOTE_AUTH_ENABLED
        const val CALL = "setEnabledFromPhone("
        const val PASSWORD = "invented-passphrase-1234"
        const val NEW_PASSWORD = "invented-passphrase-5678"
        const val SETTLE_MS = 50L
        const val LONG_SETTLE_MS = 400L
        const val TAP_HOLD_MS = 30L
        const val UP_SETTLE_MS = 5L
        const val FLICK_STEP_MS = 10L
        const val SLOW_STEP_MS = 60L
        const val THUMB_INSET = 40f
        const val SLIDE_MOVES = 5
        const val SLIDE_STEP_PX = 30f
    }
}
