package org.fossify.home.dikciz

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInfo
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * taskerRun against the market Tasker package. The broadcast action
 * is the same for both package variants, and a run with no receiver
 * fails instead of reporting "submitted": Android drops such a
 * broadcast without any error.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class DikcizTaskerBridgeFixTest {

    private val context: Application =
        ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        DikcizBridges.resetForTest(
            DikcizBridges.State(
                tasker = DikcizBridges.BridgeState(enabled = true),
            ),
        )
        DikcizBridgeCommands.resetTaskerRunForTest()
        shadowOf(context.packageManager).installPackage(
            PackageInfo().apply {
                packageName = DikcizBridges.TASKER_PACKAGE_MARKET
            },
        )
        shadowOf(context).grantPermissions(DikcizBridges.TASKER_PERMISSION)
    }

    @After
    fun tearDown() {
        DikcizBridges.resetForTest()
        DikcizBridgeCommands.resetTaskerRunForTest()
    }

    private fun addTaskerReceiver(action: String) {
        val receiver = ComponentName(
            DikcizBridges.TASKER_PACKAGE_MARKET,
            "net.dinglisch.android.taskerm.ReceiverStaticRunTasks",
        )
        val packageManager = shadowOf(context.packageManager)
        packageManager.addReceiverIfNotPresent(receiver)
        packageManager.addIntentFilterForReceiver(
            receiver,
            IntentFilter(action).apply { addDataScheme("id") },
        )
    }

    private fun run(): JSONObject = DikcizBridgeCommands.execute(
        context,
        DikcizBridges.TYPE_TASKER_RUN,
        JSONObject().put("taskName", "Doorbell"),
        null,
    )

    private fun sentTaskerBroadcasts(): List<Intent> =
        shadowOf(context).broadcastIntents.filter {
            it.hasExtra("task_name")
        }

    private fun lastOutcome(): String =
        (DikcizBridgeCommands.lastTaskerRunJson() as JSONObject)
            .getString("outcome")

    @Test
    fun marketPackageGetsTheFixedTaskerAction() {
        addTaskerReceiver("net.dinglisch.android.tasker.ACTION_TASK")

        val result = run()

        val sent = sentTaskerBroadcasts().single()
        assertEquals(
            "net.dinglisch.android.tasker.ACTION_TASK", sent.action,
        )
        assertEquals("net.dinglisch.android.taskerm", sent.`package`)
        assertEquals("id", sent.data?.scheme)
        assertEquals("Doorbell", sent.getStringExtra("task_name"))
        assertEquals("submitted", result.getString("outcome"))
        assertEquals(false, result.getBoolean("delivered"))
        assertEquals(1, result.getInt("receivers"))
        assertTrue(
            result.getString("detail")
                .startsWith("Broadcast receiver verified present"),
        )
        assertEquals("submitted", lastOutcome())
    }

    @Test
    fun noReceiverIsAFailureAndNothingIsSent() {
        // Only the old, wrong per-package action has a listener.
        addTaskerReceiver("net.dinglisch.android.taskerm.ACTION_TASK")

        try {
            run()
            fail("a run without a receiver must not report submitted")
            // detekt: expected failure - asserted on below
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals("tasker_no_receiver", expected.code)
            val message = expected.message.orEmpty()
            assertTrue(
                message,
                message.contains(
                    "net.dinglisch.android.tasker.ACTION_TASK",
                ),
            )
            assertTrue(
                message,
                message.contains("net.dinglisch.android.taskerm"),
            )
        }
        assertEquals(emptyList<Intent>(), sentTaskerBroadcasts())
        assertEquals("no_receiver", lastOutcome())
    }
}
