package org.fossify.home.dikciz

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import java.time.Duration
import org.fossify.home.R
import org.fossify.home.dikciz.ui.A11yRoute
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.scenes.UiHomeScene
import org.fossify.home.dikciz.ui.scenes.UiHomeScenes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.util.ReflectionHelpers

/**
 * PL-10.2: after a menu, dialog, sheet, the app list or the
 * settings page, TalkBack and the keyboard are back where they
 * were. Run on the activity's own window.
 */
@RunWith(RobolectricTestRunner::class)
class Pl10FocusReturnTest : UiStageTest() {

    @Before
    fun fresh() {
        ShadowEnvironment.addExternalDir("shared")
        // A keyboard user is not in touch mode.
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    }

    @After
    fun restore() {
        UiHomeScenes.reset()
    }

    private fun idle() = Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))

    private fun screenReader(on: Boolean) {
        val manager = context.getSystemService(AccessibilityManager::class.java)
        Shadows.shadowOf(manager).setEnabled(on)
        Shadows.shadowOf(manager).setTouchExplorationEnabled(on)
    }

    private fun onHome(test: DikcizHomeActivity.() -> Unit) {
        var ran = false
        UiHomeScenes.build(
            context,
            UiHomeScenes.packed().copy(
                after = { activity ->
                    giveWindowFocus(activity)
                    activity.test()
                    ran = true
                },
            ),
        )
        assertTrue(ran)
    }

    private fun giveWindowFocus(activity: DikcizHomeActivity) {
        ReflectionHelpers.callInstanceMethod<Any>(
            activity.window.decorView.parent,
            "windowFocusChanged",
            ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
        idle()
        assertTrue("window has no focus", activity.window.decorView.hasWindowFocus())
    }

    private fun DikcizHomeActivity.root(): View = findViewById(R.id.dikciz_home_root)

    private fun DikcizHomeActivity.stops(): List<A11yRoute.Stop> = A11yRoute.stops(root())

    private fun DikcizHomeActivity.stopNamed(start: String): View =
        checkNotNull(stops().firstOrNull { it.actionable && it.name.startsWith(start) }) {
            "no stop '$start' in\n" + A11yRoute.describe(stops())
        }.view

    private fun DikcizHomeActivity.firstTile(): View = stops().first { "App actions" in it.actions }.view

    private fun read(view: View) {
        view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
        idle()
        assertTrue("TalkBack focus did not land", view.isAccessibilityFocused)
    }

    private fun named(view: View, label: String): Int {
        val node = AccessibilityNodeInfo.obtain()
        view.onInitializeAccessibilityNodeInfo(node)
        val id = checkNotNull(node.actionList.firstOrNull { it.label == label }) { "no action $label" }.id
        // Resource IDs: smaller numbers are the framework's own actions.
        assertTrue("$label has a framework action value", id > LAST_FRAMEWORK_ACTION_ID)
        return id
    }

    private fun act(view: View, action: Int) {
        assertTrue(view.performAccessibilityAction(action, null))
        idle()
    }

    private fun DikcizHomeActivity.back() {
        @Suppress("DEPRECATION")
        onBackPressed()
        idle()
    }

    /** TalkBack: a menu from a custom action, closed by Back. */
    @Test
    fun menuReturnsToItsTileForTalkBack() {
        screenReader(true)
        onHome {
            val tile = firstTile()
            read(tile)
            act(tile, named(tile, "App actions"))
            read(stopNamed("App info"))
            assertFalse(tile.isAccessibilityFocused)
            back()
            assertTrue("focus not back on the tile", tile.isAccessibilityFocused)
        }
    }

    /** Keyboard: the same menu, the tile keeps keyboard focus. */
    @Test
    fun menuReturnsToItsTileForKeyboard() {
        onHome {
            val tile = firstTile()
            // The keyboard sits on the focusable view inside the tile's frame.
            assertTrue(tile.requestFocus())
            val focused = checkNotNull(window.decorView.findFocus())
            assertTrue(isInside(focused, tile))
            act(tile, named(tile, "App actions"))
            assertFalse(focused.isFocused)
            back()
            assertTrue("keyboard focus not back on the tile: ${where()}", focused.isFocused)
        }
    }

    /** Menu row opens a dialog: closing the dialog ends on the tile. */
    @Test
    fun dialogFromAMenuReturnsToTheTile() {
        screenReader(true)
        onHome {
            val tile = firstTile()
            read(tile)
            act(tile, named(tile, "App actions"))
            val rename = stopNamed("Edit name")
            read(rename)
            act(rename, AccessibilityNodeInfo.ACTION_CLICK)
            read(stopNamed("Cancel"))
            act(stopNamed("Cancel"), AccessibilityNodeInfo.ACTION_CLICK)
            assertTrue("focus not back on the tile: ${where()}", tile.isAccessibilityFocused)
        }
    }

    @Test
    fun appListReturnsToTheButtonThatOpenedIt() {
        screenReader(true)
        onHome {
            val button = launcherControl.buttons.first()
            read(button)
            openAppDrawer("test")
            idle()
            // Home is not part of the reader's screen while the list is up.
            assertTrue(stops().none { isInside(it.view, launcherContent) })
            read(stops().first { it.actionable }.view)
            closeAppDrawer()
            idle()
            assertTrue("focus not back on the button", button.isAccessibilityFocused)
        }
    }

    @Test
    fun settingsCoversHomeAndReturnsRowByRow() {
        screenReader(true)
        onHome {
            val tile = firstTile()
            read(tile)
            openSettingsHost()
            idle()
            assertTrue(
                "Home is still on the reader's route:\n" + A11yRoute.describe(stops()),
                stops().none { isInside(it.view, launcherContent) },
            )
            assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, (launcherContent as ViewGroup).descendantFocusability)
            val row = stopNamed("Home and grid")
            read(row)
            act(row, AccessibilityNodeInfo.ACTION_CLICK)
            back()
            assertTrue("focus not back on the row", stopNamed("Home and grid").isAccessibilityFocused)
            back()
            assertFalse(settingsHost().isOpen)
            assertTrue("focus not back on the tile", tile.isAccessibilityFocused)
        }
    }

    /** Settings opened from the Home menu goes back to where the menu was opened. */
    @Test
    fun settingsFromAMenuReturnsToHome() {
        screenReader(true)
        onHome {
            val page = stopNamed("Page ")
            read(page)
            act(page, named(page, "Home menu"))
            val entry = stopNamed("Home settings")
            read(entry)
            act(entry, AccessibilityNodeInfo.ACTION_CLICK)
            assertTrue(settingsHost().isOpen)
            back()
            assertFalse(settingsHost().isOpen)
            assertTrue("focus not back on the page: ${where()}", page.isAccessibilityFocused)
        }
    }

    /** A dialog over a sheet goes back into the sheet, not to Home under it. */
    @Test
    fun dialogOverASheetReturnsIntoTheSheet() {
        screenReader(true)
        onHome {
            val tile = firstTile()
            read(tile)
            val inSheet = android.widget.Button(this).apply { text = "In the sheet" }
            val host = checkNotNull(overlayHostOrNull())
            host.showSheet(android.widget.LinearLayout(this).apply { addView(inSheet) }, "Sheet")
            idle()
            read(inSheet)
            val inDialog = android.widget.Button(this).apply { text = "In the dialog" }
            host.showDialog(android.widget.LinearLayout(this).apply { addView(inDialog) }, "Dialog", true)
            idle()
            read(inDialog)
            back()
            assertTrue("focus not back into the sheet", inSheet.isAccessibilityFocused)
            back()
            assertTrue("focus not back on the tile", tile.isAccessibilityFocused)
        }
    }

    /** Behind a menu or sheet there is nothing a keyboard could Tab to. */
    @Test
    fun keyboardCannotReachBehindALayer() {
        onHome {
            val tile = firstTile()
            act(tile, named(tile, "App actions"))
            assertFalse(tile.requestFocus())
            back()
            assertTrue(tile.requestFocus())
        }
    }

    private fun DikcizHomeActivity.where(): String {
        val read = org.fossify.home.dikciz.ui.UiFocusReturn.current(window.decorView)
        return "reader=$read ${read?.let { A11yRoute.speech(it) }} keyboard=${currentFocus}"
    }

    private fun isInside(view: View, ancestor: View): Boolean =
        generateSequence(view) { it.parent as? View }.any { it === ancestor }

    private companion object {
        const val LAST_FRAMEWORK_ACTION_ID = 0x01FF_FFFF
    }
}
