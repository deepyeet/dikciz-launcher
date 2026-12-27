package org.fossify.home.dikciz

import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.test.platform.app.InstrumentationRegistry
import java.time.Duration
import org.fossify.home.R
import org.fossify.home.dikciz.ui.A11yRoute
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.scenes.UiHomeScenes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.util.ReflectionHelpers

/**
 * PL-10.2: a keyboard alone gets everywhere. Tab follows the
 * framework's own focus order (`focusSearch`), Enter is a real
 * key event. Arrows, Enter and Escape in the app list are
 * covered by `Pl4DrawerCommit2Test`.
 */
@RunWith(RobolectricTestRunner::class)
class Pl10KeyboardTest : UiStageTest() {

    @Before
    fun fresh() {
        ShadowEnvironment.addExternalDir("shared")
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    }

    @After
    fun restore() {
        UiHomeScenes.reset()
    }

    private fun idle() = Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))

    private fun onHome(test: DikcizHomeActivity.() -> Unit) {
        var ran = false
        UiHomeScenes.build(
            context,
            UiHomeScenes.packed().copy(
                after = { activity ->
                    ReflectionHelpers.callInstanceMethod<Any>(
                        activity.window.decorView.parent,
                        "windowFocusChanged",
                        ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
                    )
                    idle()
                    activity.test()
                    ran = true
                },
            ),
        )
        assertTrue(ran)
    }

    private fun DikcizHomeActivity.root(): View = findViewById(R.id.dikciz_home_root)

    private fun key(activity: DikcizHomeActivity, code: Int) {
        val now = SystemClock.uptimeMillis()
        activity.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
        activity.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
        idle()
    }

    private fun isInside(view: View, ancestor: View): Boolean =
        generateSequence(view) { it.parent as? View }.any { it === ancestor }

    /** Everything Tab reaches from where focus is now, until it comes round. */
    private fun DikcizHomeActivity.tabRound(): List<View> {
        val seen = mutableListOf<View>()
        var at: View? = window.decorView.findFocus()
            ?: (root() as ViewGroup).focusSearch(null as View?, View.FOCUS_FORWARD)
        while (at != null && at !in seen && seen.size < MAX_STOPS) {
            at.requestFocus()
            seen += at
            at = at.focusSearch(View.FOCUS_FORWARD)
        }
        return seen
    }

    /** The actionable stops of the screen that Tab never lands on. */
    private fun DikcizHomeActivity.notReached(reached: List<View>): List<String> =
        A11yRoute.stops(root())
            .filter { it.actionable && it.touchable && it.enabled }
            .filterNot { stop -> reached.any { isInside(it, stop.view) } }
            .map(A11yRoute.Stop::line)

    @Test
    fun tabReachesEveryControlOfEverySettingsScreen() {
        val missed = mutableListOf<String>()
        onHome {
            SettingsScreenId.entries.forEach { screen ->
                openSettingsHost(screen)
                idle()
                window.decorView.findFocus()?.clearFocus()
                val reached = tabRound()
                assertTrue("$screen: nothing takes focus", reached.isNotEmpty())
                assertTrue(
                    "$screen: Tab left the page",
                    reached.none { isInside(it, launcherContent) },
                )
                missed += notReached(reached).map { "$screen $it" }
                settingsHost().close()
                idle()
            }
        }
        assertEquals("", missed.joinToString("\n"))
    }

    @Test
    fun tabReachesEveryControlOfHomeAndTheAppList() {
        onHome {
            window.decorView.findFocus()?.clearFocus()
            assertEquals("", notReached(tabRound()).joinToString("\n"))
            openAppDrawer("test")
            idle()
            window.decorView.findFocus()?.clearFocus()
            val reached = tabRound()
            assertTrue("Tab left the app list", reached.none { isInside(it, launcherContent) })
            assertEquals("", notReached(reached).joinToString("\n"))
        }
    }

    @Test
    fun enterOpensASettingsScreen() {
        onHome {
            openSettingsHost()
            idle()
            val row = A11yRoute.stops(root()).first { it.name.startsWith("Home and grid") }.view
            assertTrue(row.requestFocus())
            key(this, KeyEvent.KEYCODE_ENTER)
            assertEquals(SettingsScreenId.HOME_GRID, settingsHost().currentScreen)
        }
    }

    @Test
    fun tabStaysInAMenuAndEnterRunsItsRow() {
        onHome {
            val tile = A11yRoute.stops(root()).first { "App actions" in it.actions }.view
            val node = android.view.accessibility.AccessibilityNodeInfo.obtain()
            tile.onInitializeAccessibilityNodeInfo(node)
            tile.performAccessibilityAction(node.actionList.first { it.label == "App actions" }.id, null)
            idle()
            val reached = tabRound()
            assertTrue("Tab left the menu", reached.none { isInside(it, launcherContent) })
            assertEquals("", notReached(reached).joinToString("\n"))
            val rename = reached.first { A11yRoute.speech(it).startsWith("Edit name") }
            assertTrue(rename.requestFocus())
            key(this, KeyEvent.KEYCODE_ENTER)
            assertTrue(
                "the name field did not open",
                A11yRoute.stops(root()).any { it.view is EditText && it.name != "Search apps" },
            )
        }
    }

    @Test
    fun escapeClosesMenuDialogAndSettings() {
        onHome {
            // Open app menu -> Escape closes it.
            val tile = A11yRoute.stops(root()).first { "App actions" in it.actions }.view
            val node = android.view.accessibility.AccessibilityNodeInfo.obtain()
            tile.onInitializeAccessibilityNodeInfo(node)
            tile.performAccessibilityAction(node.actionList.first { it.label == "App actions" }.id, null)
            idle()
            assertTrue("menu should be open", overlayHostOrNull()?.hasModal == true)
            key(this, KeyEvent.KEYCODE_ESCAPE)
            assertTrue("Escape should close menu", overlayHostOrNull()?.hasModal != true)

            // Open Settings -> subpage -> Escape pops subpage, then closes Settings.
            openSettingsHost(SettingsScreenId.HOME_GRID)
            idle()
            assertTrue("settings should be open", settingsHostHolder?.isOpen == true)
            key(this, KeyEvent.KEYCODE_ESCAPE)
            assertEquals(SettingsScreenId.ROOT, settingsHost().currentScreen)
            key(this, KeyEvent.KEYCODE_ESCAPE)
            assertTrue("second Escape should close settings", settingsHostHolder?.isOpen != true)
        }
    }

    @Test
    fun holdingEnterOnHomeTileOpensHoldMenu() {
        onHome {
            window.decorView.findFocus()?.clearFocus()
            val tile = tabRound().first { it is DikcizAppShortcutTileView }
            assertTrue(tile.requestFocus())
            val now = SystemClock.uptimeMillis()
            dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER, 0))
            dispatchKeyEvent(
                KeyEvent(
                    now,
                    now + 500L,
                    KeyEvent.ACTION_DOWN,
                    KeyEvent.KEYCODE_ENTER,
                    1,
                    0,
                    -1,
                    0,
                    KeyEvent.FLAG_LONG_PRESS,
                ),
            )
            dispatchKeyEvent(KeyEvent(now, now + 600L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER, 0))
            idle()
            assertTrue("holding Enter should open app hold menu", overlayHostOrNull()?.hasModal == true)
            assertTrue(
                "hold menu should show actions",
                A11yRoute.stops(root()).any { it.name == "Remove from Home" },
            )
        }
    }

    private companion object {
        const val MAX_STOPS = 200
    }
}
