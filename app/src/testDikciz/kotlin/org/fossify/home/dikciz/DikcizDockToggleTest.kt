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
    fun mcpStateKeepsOnTrueWithHonestDetailWhenEnabledAndUnhealthy() {
        val degraded = DikcizToggleLogic.mcpState(
            configured = true,
            enabled = true,
            valid = true,
            mcpListening = false,
            degraded = true,
            tsnetRunning = true,
        )
        assertEquals(true, degraded.on)
        assertEquals(DikcizToggleAvailability.Available, degraded.availability)
        assertEquals("MCP listeners degraded — tap to restart or pause", degraded.detail)

        val splitBrain = DikcizToggleLogic.mcpState(
            configured = true,
            enabled = true,
            valid = true,
            mcpListening = false,
            degraded = false,
            tsnetRunning = true,
        )
        assertEquals(true, splitBrain.on)
        assertEquals(DikcizToggleAvailability.Available, splitBrain.availability)
        assertEquals(
            "Tailnet up, MCP listener dead — tap to restart or pause",
            splitBrain.detail,
        )

        val stopped = DikcizToggleLogic.mcpState(
            configured = true,
            enabled = true,
            valid = true,
            mcpListening = false,
            degraded = false,
            tsnetRunning = false,
        )
        assertEquals(true, stopped.on)
        assertEquals(DikcizToggleAvailability.Available, stopped.availability)
        assertEquals("MCP listener stopped — tap to restart or pause", stopped.detail)

        val healthy = DikcizToggleLogic.mcpState(
            configured = true,
            enabled = true,
            valid = true,
            mcpListening = true,
            degraded = false,
            tsnetRunning = true,
        )
        assertEquals(true, healthy.on)
        assertEquals("Remote MCP access on", healthy.detail)

        // Recovery predicate matches owner-safe 3-choice confirm rule.
        assertTrue(DikcizToggleLogic.mcpNeedsRecovery(enabled = true, mcpListening = false, degraded = false))
        assertTrue(DikcizToggleLogic.mcpNeedsRecovery(enabled = true, mcpListening = true, degraded = true))
        assertFalse(DikcizToggleLogic.mcpNeedsRecovery(enabled = true, mcpListening = true, degraded = false))
        assertFalse(DikcizToggleLogic.mcpNeedsRecovery(enabled = false, mcpListening = false, degraded = true))
    }

    @Test
    fun controllerRestartMcpListenersDoesNotDisableAuth() {
        var authEnabled = true
        var setEnabledCalls = 0
        var restartCalls = 0
        var listening = false
        var degraded = false
        var tsnetUp = true
        val controller = DikcizDockToggleController.createForTest(
            remoteAuthStatus = {
                DikcizRemoteAccessAuthStatus(
                    configured = true,
                    enabled = authEnabled,
                    valid = true,
                    state = if (authEnabled) "enabled" else "disabled",
                    file = "/private/remote-auth.json",
                )
            },
            setRemoteAuthEnabled = {
                setEnabledCalls += 1
                authEnabled = it
            },
            restartControlPlanes = { restartCalls += 1 },
            mcpListening = { listening },
            listenersDegraded = { degraded },
            tsnetRunning = { tsnetUp },
        )

        val unhealthy = controller.state(DikcizDockToggle.Mcp)
        assertEquals(true, unhealthy.on)
        assertEquals(
            "Tailnet up, MCP listener dead — tap to restart or pause",
            unhealthy.detail,
        )

        val outcome = controller.restartMcpListeners()
        assertEquals("Restarting MCP listeners", outcome)
        assertEquals(1, restartCalls)
        assertEquals(0, setEnabledCalls)
        assertTrue(authEnabled)

        degraded = true
        assertEquals(
            "MCP listeners degraded — tap to restart or pause",
            controller.state(DikcizDockToggle.Mcp).detail,
        )

        degraded = false
        listening = true
        tsnetUp = false
        assertEquals("Remote MCP access on", controller.state(DikcizDockToggle.Mcp).detail)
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

/**
 * D29-1 (V-19): the dock Accessibility and Notifications
 * tiles enable their gates through the privilegedUpdate
 * owner-UI path, so the dormant epoch is the present
 * time in milliseconds and pre-existing tokens suspend.
 * The old private write stored epoch + 1 and suspended
 * nobody.
 */
@org.junit.runner.RunWith(
    org.robolectric.RobolectricTestRunner::class,
)
@org.robolectric.annotation.Config(
    sdk = [35], application = android.app.Application::class,
)
class DikcizDockGateEpochTest {

    private val context: android.app.Application =
        androidx.test.core.app.ApplicationProvider
            .getApplicationContext()

    @org.junit.Before
    fun setUp() {
        DikcizPrivileged.attach(context)
        DikcizPrivileged.resetForTest()
    }

    @org.junit.After
    fun tearDown() {
        DikcizPrivileged.resetForTest()
    }

    private fun controller() = DikcizDockToggleController(
        context = context,
        remoteAuthStatus = {
            DikcizRemoteAccessAuthStatus(
                configured = false, enabled = false,
                valid = false, state = "unconfigured",
                file = "",
            )
        },
        setRemoteAuthEnabled = {},
        safeMode = { false },
        restartTsnet = {},
    )

    @Test
    fun dockEnableStampsMillisecondEpochAndSuspendsOlderToken() {
        val before = System.currentTimeMillis()
        controller().toggle(DikcizDockToggle.AccessibilityGate)
        val gate = DikcizPrivileged.state().accessibility
        assertTrue(gate.enabled)
        assertTrue(
            "epoch is milliseconds",
            gate.epoch >= before &&
                gate.epoch <= System.currentTimeMillis(),
        )
        val older = DikcizActor.token(
            DikcizRemoteAccess(
                "olderolderolder1", "scoped",
                setOf("command.accessibilityGesture"),
                createdAt = before - 1_000,
            ) { true },
        )
        try {
            DikcizPrivileged.requireAccessibility(older)
            fail("older token must suspend after dock enable")
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals(
                DikcizPrivileged.ERROR_SUSPENDED, expected.code,
            )
        }
    }

    @Test
    fun dockDisableDoesNotRaiseEpoch() {
        controller().toggle(DikcizDockToggle.AccessibilityGate)
        val epoch = DikcizPrivileged.state().accessibility.epoch
        // Android access on, so the tile reads on and the
        // next tap turns the gate off.
        android.provider.Settings.Secure.putString(
            context.contentResolver,
            android.provider.Settings.Secure
                .ENABLED_ACCESSIBILITY_SERVICES,
            context.packageName + "/.Service",
        )
        controller().toggle(DikcizDockToggle.AccessibilityGate)
        val gate = DikcizPrivileged.state().accessibility
        assertFalse(gate.enabled)
        assertEquals(epoch, gate.epoch)
    }

    @Test
    fun dockNotificationEnableStampsMillisecondEpoch() {
        val before = System.currentTimeMillis()
        controller().toggle(DikcizDockToggle.NotificationGate)
        val gate = DikcizPrivileged.state().notification
        assertTrue(gate.enabled)
        assertTrue(gate.epoch >= before)
    }
}
