package org.fossify.home.dikciz

import android.app.NotificationManager
import android.content.ComponentName
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import java.io.File
import java.time.Duration
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiStageTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.shadows.ShadowToast

/**
 * PL-10 E6 C6 to C8: what a direct command refuses is not
 * reachable by tapping the page that does it.
 */
@RunWith(RobolectricTestRunner::class)
class Pl10OwnerTouchTest : UiStageTest() {

    private val running = mutableListOf<ActivityController<DikcizHomeActivity>>()

    private val gates = listOf(
        DikcizDockToggle.Mcp,
        DikcizDockToggle.AccessibilityGate,
        DikcizDockToggle.NotificationGate,
        DikcizDockToggle.Shizuku,
        DikcizDockToggle.Termux,
        DikcizDockToggle.Tasker,
    )

    @Before
    fun sharedStorage() {
        ShadowEnvironment.addExternalDir("shared")
        DikcizOperationsActivity.current()?.finish()
        DikcizDeviceAccessActivity.current()?.finish()
    }

    @After
    fun destroyActivities() {
        // The "Pause MCP?" question is not the active dialog, and
        // a dialog left showing hides later tests' messages.
        ShadowDialog.getShownDialogs().filter { it.isShowing }.forEach { it.dismiss() }
        running.forEach {
            it.pause().stop().destroy()
        }
        running.clear()
        idle()
    }

    private fun idle(milliseconds: Long = 300) =
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(milliseconds))

    /** Home with [tile] in the shortcut row and every gate saved as [on]. */
    private fun open(tile: DikcizDockToggle? = null, on: Boolean = false): DikcizHomeActivity {
        val controller = Robolectric.buildActivity(DikcizHomeActivity::class.java).create().visible()
        running.add(controller)
        idle()
        val home = controller.get()
        home.homeConfiguration = home.homeConfigStore.loadFreshStarterConfiguration()
        home.renderConfiguration()
        File(home.remoteAccessAuth.status().file).delete()
        home.remoteAccessAuth.setPasswordFromPhone(PASSWORD.toCharArray())
        DikcizPrivileged.attach(home)
        DikcizBridges.attach(home)
        DikcizPrivileged.update { state ->
            listOf(
                DikcizPrivileged.FEATURE_SHIZUKU,
                DikcizPrivileged.FEATURE_ACCESSIBILITY,
                DikcizPrivileged.FEATURE_NOTIFICATION,
            ).fold(state) { next, feature -> next.withGate(feature, next.gate(feature).copy(enabled = on)) }
        }
        for (bridge in listOf("termux", "tasker")) {
            DikcizBridgeCommands.execute(
                home, DikcizBridges.TYPE_UPDATE,
                JSONObject().put("patch", JSONObject().put(bridge, JSONObject().put("enabled", on))),
                DikcizActor.ownerUi("test"),
            )
        }
        if (tile == DikcizDockToggle.Mcp) home.remoteAccessAuth.setEnabledFromPhone(on)
        tile?.let { home.saveChromeShortcuts(listOf(DikcizChromeShortcut.toggle(it))) }
        idle()
        ShadowToast.reset()
        return home
    }

    private fun DikcizHomeActivity.isOpen(toggle: DikcizDockToggle): Boolean = when (toggle) {
        DikcizDockToggle.Mcp -> remoteAccessAuth.status().enabled
        DikcizDockToggle.AccessibilityGate -> DikcizPrivileged.state().accessibility.enabled
        DikcizDockToggle.NotificationGate -> DikcizPrivileged.state().notification.enabled
        DikcizDockToggle.Shizuku -> DikcizPrivileged.state().shizuku.enabled
        DikcizDockToggle.Termux -> DikcizBridges.state().termux.enabled
        DikcizDockToggle.Tasker -> DikcizBridges.state().tasker.enabled
        else -> error("not a gate")
    }

    private fun grantAndroidAccess(home: DikcizHomeActivity) {
        Settings.Secure.putString(
            home.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            "${home.packageName}/${DikcizAccessibilityAutomationService::class.java.name}",
        )
        Shadows.shadowOf(home.getSystemService(NotificationManager::class.java))
            .setNotificationListenerAccessGranted(
                ComponentName(home, DikcizNotificationListenerService::class.java), true,
            )
    }

    private fun tileId(toggle: DikcizDockToggle) = "launcher:chrome:toggle:${toggle.persistedValue}"
    private fun turnOnId(toggle: DikcizDockToggle) = "policy:toggle:${toggle.persistedValue}:turn-on"

    private fun DikcizHomeActivity.view(id: String): View = automationViews.getValue(id)

    private fun View.talkBack() = performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null)

    private fun View.enter() {
        requestFocus()
        onKeyDown(KeyEvent.KEYCODE_ENTER, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
        onKeyUp(KeyEvent.KEYCODE_ENTER, KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
    }

    private fun View.finger() {
        val down = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val pointer = MotionEvent.PointerProperties().apply { toolType = MotionEvent.TOOL_TYPE_FINGER }
            val place = MotionEvent.PointerCoords().apply { x = width / 2f; y = height / 2f; pressure = 1f }
            val event = MotionEvent.obtain(
                down, SystemClock.uptimeMillis(), action, 1, arrayOf(pointer), arrayOf(place),
                0, 0, 1f, 1f, 3, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
            )
            dispatchTouchEvent(event)
            event.recycle()
            idle(60)
        }
        idle()
    }

    private fun DikcizHomeActivity.owner() =
        DikcizActor.token(remoteAccessAuth.resolve("Bearer $PASSWORD")!!)

    private fun DikcizHomeActivity.limited(vararg grants: String): DikcizActor {
        val created = remoteAccessAuth.tokenCommandFromPhone(
            JSONObject().put("action", "create").put("name", "limited")
                .put("permissions", JSONArray(grants.toList())),
        )
        return DikcizActor.token(remoteAccessAuth.resolve("Bearer ${created.getString("token")}")!!)
    }

    /** The real pipeline and dispatcher. Null means accepted, else the refusal code. */
    private fun DikcizHomeActivity.send(actor: DikcizActor, type: String, id: String, text: String? = null): String? {
        val request = JSONObject().put("type", type).put("requestId", "r1").put("semanticId", id)
        text?.let { request.put("text", it) }
        return try {
            DikcizActorPipeline.requireCommand(actor, type, request)
            DikcizActorContext.withActor(actor) {
                executeAutomationCommand(DikcizAutomationCommand(type, request, actor = actor))
            }
            idle()
            null
        } catch (exception: DikcizAutomationRequestException) {
            exception.code
        }
    }

    private fun DikcizHomeActivity.permissions(): List<String> {
        val rows = remoteAccessAuth.tokenCommandFromPhone(JSONObject().put("action", "list")).getJSONArray("tokens")
        return (0 until rows.length()).map { rows.getJSONObject(it).getJSONArray("permissions").toString() }
    }

    private fun touchMessage(home: DikcizHomeActivity) = home.getString(R.string.dikciz_real_touch_required)

    @Test
    fun `without a finger no tile opens a gate`() {
        for (gate in gates) {
            val routes = mapOf<String, (DikcizHomeActivity) -> Unit>(
                "TalkBack" to { it.view(tileId(gate)).talkBack() },
                "Enter" to { it.view(tileId(gate)).enter() },
                "owner token" to { assertNull(it.send(it.owner(), "tap", tileId(gate))) },
                "limited token" to { assertNull(it.send(it.limited("command.tap"), "tap", tileId(gate))) },
            ).filterKeys { gate != DikcizDockToggle.Mcp || !it.endsWith("token") }
            for ((name, activate) in routes) {
                val home = open(gate)
                activate(home)
                idle(1_000)
                assertFalse("$gate by $name", home.isOpen(gate))
                assertTrue("$gate by $name asks", home.activeDialogIsPolicy)
                val button = home.view(turnOnId(gate))
                ShadowToast.reset()
                button.talkBack()
                idle()
                assertEquals("$gate by $name", touchMessage(home), ShadowToast.getTextOfLatestToast())
                ShadowToast.reset()
                button.enter()
                idle()
                assertEquals("$gate by $name", touchMessage(home), ShadowToast.getTextOfLatestToast())
                if (gate != DikcizDockToggle.Mcp) {
                    assertEquals(DENIED, home.send(home.owner(), "tap", turnOnId(gate)))
                }
                assertFalse("$gate by $name, then the button", home.isOpen(gate))
            }
        }
    }

    @Test
    fun `a paused phone cannot be resumed by a held token`() {
        val home = open(DikcizDockToggle.Mcp, on = true)
        val held = home.owner()
        home.remoteAccessAuth.setEnabledFromPhone(false)
        assertNotNull(home.send(held, "tap", tileId(DikcizDockToggle.Mcp)))
        assertFalse(home.isOpen(DikcizDockToggle.Mcp))
    }

    @Test
    fun `a finger on the question opens each gate`() {
        for (gate in gates) {
            val home = open(gate)
            home.view(tileId(gate)).performClick()
            idle(1_000)
            home.view(turnOnId(gate)).finger()
            assertTrue("$gate", home.isOpen(gate))
            assertNull("$gate question closed", home.activeDialog)
        }
    }

    @Test
    fun `turning off is unchanged`() {
        for (gate in gates) {
            val home = open(gate, on = true)
            grantAndroidAccess(home)
            home.view(tileId(gate)).talkBack()
            idle()
            assertFalse("$gate", home.automationViews.containsKey(turnOnId(gate)))
            // MCP still asks first; the others close at once.
            assertEquals("$gate", gate == DikcizDockToggle.Mcp, home.isOpen(gate))
        }
    }

    @Test
    fun `a gate that is on but waits for Android asks nothing`() {
        for (gate in listOf(DikcizDockToggle.AccessibilityGate, DikcizDockToggle.NotificationGate)) {
            val home = open(gate, on = true)
            home.view(tileId(gate)).performClick()
            idle()
            assertNull("$gate", home.activeDialog)
            assertTrue("$gate", home.isOpen(gate))
        }
    }

    @Test
    fun `automation cannot change the owner password`() {
        val home = open()
        for (actor in listOf(home.owner(), home.limited("command.tap", "command.setText", "command.longPress"))) {
            home.showRemoteAccessAuthSettings()
            idle()
            assertTrue(home.activeDialogIsPolicy)
            for (id in listOf("remote-auth:password", "remote-auth:password-confirmation")) {
                assertEquals(DENIED, home.send(actor, "setText", id, OTHER))
                assertEquals("", (home.view(id) as EditText).text.toString())
            }
            for (id in listOf("remote-auth:set-password", "remote-auth:clear-password")) {
                assertEquals(DENIED, home.send(actor, "tap", id))
                assertEquals(DENIED, home.send(actor, "longPress", id))
            }
            assertNull(home.send(home.owner(), "scrollTo", "remote-auth:set-password"))
        }
        home.view("remote-auth:clear-password").performClick()
        idle()
        assertTrue(home.activeDialogIsPolicy)
        assertEquals(DENIED, home.send(home.owner(), "tap", "remote-auth:clear-password:confirm"))
        assertNotNull(home.remoteAccessAuth.resolve("Bearer $PASSWORD"))
        assertNull(home.remoteAccessAuth.resolve("Bearer $OTHER"))
    }

    @Test
    fun `the owner still changes the password by hand and with TalkBack`() {
        for (press in listOf<(View) -> Unit>({ it.finger() }, { it.talkBack() })) {
            val home = open()
            home.showRemoteAccessAuthSettings()
            idle()
            for (id in listOf("remote-auth:password", "remote-auth:password-confirmation")) {
                (home.view(id) as EditText).setText(OTHER)
            }
            press(home.view("remote-auth:set-password"))
            idle()
            assertNotNull(home.remoteAccessAuth.resolve("Bearer $OTHER"))
            assertNull(home.remoteAccessAuth.resolve("Bearer $PASSWORD"))
        }
    }

    @Test
    fun `listener settings need an owner credential and the address a person`() {
        val home = open()
        home.showControlPortsSettings()
        idle()
        assertTrue(home.activeDialogIsPolicy)
        assertEquals(DENIED, home.send(home.owner(), "setText", "control-ports:listen-address", "0.0.0.0"))
        val limited = home.limited("command.tap", "command.setText")
        assertEquals(DENIED, home.send(limited, "setText", "control-ports:mcp", "18999"))
        assertEquals(DENIED, home.send(limited, "tap", "control-ports:save"))
        assertEquals(DENIED, home.send(limited, "tap", "control-ports:reset"))
        assertNull(home.send(home.owner(), "setText", "control-ports:mcp", "18999"))
        // Robolectric cannot parse an address, so only the
        // command's own answer is checked here.
        assertNull(home.send(home.owner(), "tap", "control-ports:save"))
    }

    @Test
    fun `a limited token cannot use the token page`() {
        val home = open()
        val limited = home.limited("command.tap", "command.setText")
        val before = home.permissions()
        home.showRemoteAccessAuthSettings()
        idle()
        assertNull(home.send(limited, "tap", "remote-auth:tokens"))
        assertTrue(home.activeDialogIsPolicy)
        assertEquals(DENIED, home.send(limited, "tap", "remote-tokens:create"))
        val edit = home.automationViews.keys.first { it.endsWith(":edit") }
        assertEquals(DENIED, home.send(limited, "tap", edit))
        home.view(edit).performClick()
        idle()
        assertEquals(DENIED, home.send(limited, "tap", "remote-tokens:grant:owner"))
        assertEquals(DENIED, home.send(limited, "tap", "remote-tokens:save"))
        assertEquals(before, home.permissions())
    }

    @Test
    fun `the token form creates and edits a token`() {
        val home = open()
        home.showRemoteAccessAuthSettings()
        idle()
        home.view("remote-auth:tokens").performClick()
        idle()
        home.view("remote-tokens:create").performClick()
        idle()
        (home.view("remote-tokens:name") as EditText).setText("Laptop")
        home.view("remote-tokens:grant:device.read").performClick()
        home.view("remote-tokens:save").performClick()
        idle()
        assertEquals(listOf("[\"device.read\"]"), home.permissions())
        home.showRemoteAccessAuthSettings()
        idle()
        assertNull(home.send(home.owner(), "tap", "remote-auth:tokens"))
        assertNull(home.send(home.owner(), "tap", home.automationViews.keys.first { it.endsWith(":edit") }))
        assertNull(home.send(home.owner(), "tap", "remote-tokens:grant:events.read"))
        assertNull(home.send(home.owner(), "tap", "remote-tokens:save"))
        val saved = home.permissions().single()
        assertTrue(saved, saved.contains("device.read") && saved.contains("events.read"))
    }

    private companion object {
        const val PASSWORD = "invented-passphrase-1234"
        const val OTHER = "another-passphrase-5678"
        const val DENIED = DikcizActorPipeline.ERROR_DENIED
    }
}
