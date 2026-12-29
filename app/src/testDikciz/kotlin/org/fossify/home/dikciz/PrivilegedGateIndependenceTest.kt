package org.fossify.home.dikciz

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * D29-9 step 1 (V-23): existing privileged gates must be
 * independent and exhaustive — flipping one feature changes only
 * that gate, an unknown feature (including "root") throws in
 * `gate()`, `withGate()`, and `DikcizCapabilities`, and
 * `patch.root` is refused without mutating state.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PrivilegedGateIndependenceTest {
    private val context: Application
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        DikcizPrivileged.attach(context)
        DikcizPrivileged.resetForTest()
        DikcizRootGate.resetForTest()
    }

    @After
    fun tearDown() {
        DikcizPrivileged.resetForTest()
        DikcizRootGate.resetForTest()
    }

    @Test
    fun flippingEachFeatureChangesOnlyThatGate() {
        assertFalse("root must not be in FEATURES", "root" in DikcizPrivileged.FEATURES)
        for (target in DikcizPrivileged.FEATURES) {
            val base = DikcizPrivileged.State()
            val updated = base.withGate(
                target,
                DikcizPrivileged.GateState(enabled = true, epoch = 1_700_000_000_000L),
            )
            for (feature in DikcizPrivileged.FEATURES) {
                val expectedEnabled = feature == target
                assertEquals(
                    "flipping $target should leave $feature enabled=$expectedEnabled",
                    expectedEnabled,
                    updated.gate(feature).enabled,
                )
            }
        }
    }

    @Test
    fun unknownFeatureInGateWithGateAndCapabilitiesThrows() {
        val state = DikcizPrivileged.State(
            accessibility = DikcizPrivileged.GateState(enabled = false, epoch = 1L),
            notification = DikcizPrivileged.GateState(enabled = true, epoch = 99L),
        )
        assertEquals(
            state.accessibility,
            DikcizCapabilities.privilegedGateForBridge("accessibilityGate", state),
        )
        assertEquals(
            state.notification,
            DikcizCapabilities.privilegedGateForBridge("notificationGate", state),
        )
        for (unknown in listOf("root", "rootGate", "unknown", "")) {
            try {
                state.gate(unknown)
                fail("expected unknown privileged feature error for gate($unknown)")
            } catch (failure: IllegalStateException) {
                assertTrue(
                    "message must name unknown privileged feature: ${failure.message}",
                    failure.message.orEmpty().contains("unknown privileged feature"),
                )
            }
            try {
                state.withGate(unknown, DikcizPrivileged.GateState(enabled = false, epoch = 1L))
                fail("expected unknown privileged feature error for withGate($unknown)")
            } catch (failure: IllegalStateException) {
                assertTrue(
                    "message must name unknown privileged feature: ${failure.message}",
                    failure.message.orEmpty().contains("unknown privileged feature"),
                )
            }
            try {
                DikcizCapabilities.privilegedGateForBridge(unknown, state)
                fail("expected unknown privileged feature error for capabilities($unknown)")
            } catch (failure: IllegalStateException) {
                assertTrue(
                    "message must name unknown privileged feature: ${failure.message}",
                    failure.message.orEmpty().contains("unknown privileged feature"),
                )
            }
        }
    }

    @Test
    fun patchRootIsRefusedAndChangesNothing() {
        val before = DikcizPrivileged.State(
            accessibility = DikcizPrivileged.GateState(
                enabled = true,
                epoch = 1_750_000_000_000L,
            ),
        )
        DikcizPrivileged.resetForTest(before)
        val request = JSONObject().put(
            "patch",
            JSONObject().put("root", JSONObject().put("enabled", true)),
        )
        try {
            DikcizPrivilegedCommands.validate(DikcizPrivileged.TYPE_UPDATE, request)
            fail("expected validation_failed for patch.root")
        } catch (failure: DikcizAutomationRequestException) {
            assertEquals("validation_failed", failure.code)
        }
        assertEquals(
            DikcizSettingsPolicy.FieldClass.Unknown,
            DikcizSettingsPolicy.classify(DikcizPrivileged.TYPE_UPDATE, request),
        )
        try {
            DikcizPrivilegedCommands.execute(
                context,
                DikcizPrivileged.TYPE_UPDATE,
                request,
                DikcizActor.ownerUi("settings"),
            )
            fail("expected execute refusal for patch.root")
        } catch (failure: DikcizAutomationRequestException) {
            assertEquals("validation_failed", failure.code)
        }
        assertEquals(before, DikcizPrivileged.state())
        assertEquals(DikcizRootGate.Phase.NeverOn, DikcizRootGate.state().phase)
    }
}
