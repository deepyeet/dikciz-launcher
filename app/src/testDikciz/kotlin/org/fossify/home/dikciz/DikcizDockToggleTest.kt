package org.fossify.home.dikciz

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class DikcizDockToggleTest {
    @Test
    fun toggleAndPageShortcutsRoundTrip() {
        val configuration = DikcizChromeConfiguration(
            chromeShortcuts = listOf(
                DikcizChromeShortcut.action(DikcizChromeAction.AppDrawer),
                DikcizChromeShortcut.toggle(DikcizDockToggle.Mcp),
                DikcizChromeShortcut.toggle(DikcizDockToggle.Flashlight, "Torch"),
                DikcizChromeShortcut.page("page-home-widgets", "Widgets"),
            ),
        )
        val launcher = JSONObject().put(
            DikcizChromeCodec.CHROME_KEY,
            with(DikcizChromeCodec) { configuration.toJson() },
        )
        assertEquals(configuration, DikcizChromeCodec.parseOptional(launcher, "launcher"))
    }

    @Test
    fun codecRejectsUnknownToggleAndStrayFields() {
        assertRejected(
            """{"chrome":{"chromeShortcuts":[{"kind":"toggle","toggle":"wifi"}]}}""",
        )
        assertRejected(
            """{"chrome":{"chromeShortcuts":[{"kind":"toggle","toggle":"mcp","component":"a.b/.C"}]}}""",
        )
        assertRejected(
            """{"chrome":{"chromeShortcuts":[{"kind":"page"}]}}""",
        )
        assertRejected(
            """{"chrome":{"chromeShortcuts":[{"kind":"app","component":"a.b/.C","toggle":"mcp"}]}}""",
        )
    }

    @Test
    fun mcpAndTsnetRequireConfirm() {
        assertTrue(DikcizDockToggle.Mcp.requiresConfirm)
        assertTrue(DikcizDockToggle.Tsnet.requiresConfirm)
        assertFalse(DikcizDockToggle.Flashlight.requiresConfirm)
    }

    @Test
    fun mcpStateHonestWhenUnconfigured() {
        val state = DikcizToggleLogic.mcpState(
            configured = false, enabled = false, valid = false,
        )
        assertNull(state.on)
        assertEquals(DikcizToggleAvailability.Unavailable, state.availability)
        val on = DikcizToggleLogic.mcpState(
            configured = true, enabled = true, valid = true,
        )
        assertEquals(true, on.on)
        assertEquals(DikcizToggleAvailability.Available, on.availability)
    }

    @Test
    fun tsnetStateDistinguishesEnrolledRunning() {
        val notEnrolled = DikcizToggleLogic.tsnetState(
            enabled = true, enrolled = false, compiledIn = true, running = false,
        )
        assertEquals(DikcizToggleAvailability.ReadOnly, notEnrolled.availability)
        val enabledNotRunning = DikcizToggleLogic.tsnetState(
            enabled = true, enrolled = true, compiledIn = true, running = false,
        )
        assertEquals(false, enabledNotRunning.on)
        assertTrue(enabledNotRunning.detail.contains("not running"))
        val running = DikcizToggleLogic.tsnetState(
            enabled = true, enrolled = true, compiledIn = true, running = true,
        )
        assertEquals(true, running.on)
    }

    @Test
    fun gateStateNeedsBothHalves() {
        val gateOnly = DikcizToggleLogic.gateState(
            DikcizDockToggle.AccessibilityGate,
            gateEnabled = true, androidEnabled = false,
        )
        assertEquals(false, gateOnly.on)
        assertTrue(gateOnly.detail.contains("Android access off"))
        val both = DikcizToggleLogic.gateState(
            DikcizDockToggle.AccessibilityGate,
            gateEnabled = true, androidEnabled = true,
        )
        assertEquals(true, both.on)
    }

    @Test
    fun dndAndFlashlightAndSafeModeStates() {
        val readOnly = DikcizToggleLogic.dndState(DikcizDndFilter.Priority, canSet = false)
        assertEquals(true, readOnly.on)
        assertEquals(DikcizToggleAvailability.ReadOnly, readOnly.availability)
        val unknown = DikcizToggleLogic.dndState(null, canSet = true)
        assertNull(unknown.on)
        val noFlash = DikcizToggleLogic.flashlightState(hasFlash = false, on = null)
        assertEquals(DikcizToggleAvailability.Unavailable, noFlash.availability)
        val safe = DikcizToggleLogic.safeModeState(true)
        assertEquals(true, safe.on)
        assertEquals(DikcizToggleAvailability.ReadOnly, safe.availability)
    }

    @Test
    fun everyToggleHasDistinctShortLabel() {
        val labels = DikcizDockToggle.entries.map { it.shortLabel }
        assertTrue(labels.all { it.isNotBlank() && it.length <= 8 })
        assertEquals(labels.size, labels.toSet().size)
    }

    @Test
    fun chromeSetAcceptsPartialUpdates() {
        // 0.65.0: chromeSet is partial — envelope-only required
        // keys, every chrome field allowed incl. dockShowLabels.
        val allowed = DikcizAutomationControlPlane.COMMAND_KEYS
            .getValue(DikcizAutomationControlPlane.TYPE_CHROME_SET)
        val required = DikcizAutomationControlPlane.COMMAND_REQUIRED_KEYS
            .getValue(DikcizAutomationControlPlane.TYPE_CHROME_SET)
        assertEquals(setOf("requestId", "type"), required)
        assertTrue(
            allowed.containsAll(
                setOf(
                    "dockMode", "dockCount", "dockHeightDp",
                    "dockShowLabels", "pageIndicatorMode",
                    "chromeShortcuts",
                ),
            ),
        )
    }

    private fun assertRejected(json: String) {
        try {
            DikcizChromeCodec.parseOptional(JSONObject(json), "launcher")
            fail("expected rejection: $json")
        } catch (expected: HomeConfigException) {
            // expected
        }
    }
}
