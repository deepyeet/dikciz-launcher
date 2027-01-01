package org.fossify.home.dikciz

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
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

/**
 * C2 pairing screen: Connect accepts only a real finger
 * touch, so every Frecency tap command, accessibility click
 * and synthetic click is refused and starts no claim. The
 * page scrolls and the code field and Connect stay present
 * at font scales 1.0, 1.3 and 2.0.
 */
@RunWith(RobolectricTestRunner::class)
class PairingScreenTest : UiStageTest() {

    private val running =
        mutableListOf<ActivityController<DikcizHomeActivity>>()

    @Before
    fun sharedStorage() {
        ShadowEnvironment.addExternalDir("shared")
        DikcizOperationsActivity.current()?.finish()
        DikcizDeviceAccessActivity.current()?.finish()
    }

    @After
    fun destroyActivities() {
        running.forEach {
            it.get().remoteAccessAuth.cancelPairingClaim()
            it.get().activeDialog?.dismiss()
            it.pause().stop().destroy()
        }
        running.clear()
        idle()
    }

    private fun idle(milliseconds: Long = 50L) =
        Shadows.shadowOf(Looper.getMainLooper())
            .idleFor(Duration.ofMillis(milliseconds))

    private fun open(fontScale: Float): DikcizHomeActivity {
        applyFontScale(fontScale)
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
        activity.remoteAccessAuth.setPasswordFromPhone(
            PASSWORD.toCharArray(),
        )
        activity.showPairingSettings()
        idle(400L)
        return activity
    }

    private fun views(root: View): List<View> {
        val out = mutableListOf(root)
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) {
                out += views(root.getChildAt(index))
            }
        }
        return out
    }

    private fun DikcizHomeActivity.dialogViews(): List<View> =
        views(activeDialog!!.window!!.decorView)

    private fun DikcizHomeActivity.connectButton(): Button =
        automationViews.getValue(CONNECT_ID) as Button

    @Test
    fun syntheticAndAccessibilityClicksStartNoClaim() {
        val activity = open(1.0f)
        activity.connectButton().performClick()
        idle()
        assertEquals(
            DikcizPairingState.Idle,
            activity.remoteAccessAuth.pairingState(),
        )
        activity.connectButton().performAccessibilityAction(
            AccessibilityNodeInfo.ACTION_CLICK, null,
        )
        idle()
        assertEquals(
            DikcizPairingState.Idle,
            activity.remoteAccessAuth.pairingState(),
        )
        activity.connectButton().performLongClick()
        idle()
        assertEquals(
            DikcizPairingState.Idle,
            activity.remoteAccessAuth.pairingState(),
        )
    }

    @Test
    fun automationTapAndSetTextAreRefused() {
        val activity = open(1.0f)
        // The real tap command against the armed Connect ID.
        runCatching {
            activity.tapAutomationView(
                DikcizAutomationCommand(
                    DikcizAutomationControlPlane.TYPE_TAP,
                    JSONObject().put(
                        DikcizAutomationControlPlane.KEY_SEMANTIC_ID,
                        CONNECT_ID,
                    ),
                    actor = DikcizActor.ownerUi("test"),
                ),
            )
        }
        idle()
        assertEquals(
            DikcizPairingState.Idle,
            activity.remoteAccessAuth.pairingState(),
        )
        // Code and name fields carry no semantic ID an agent
        // could setText or read through the registry.
        val registered = activity.automationViews.values.toSet()
        val fields = activity.dialogViews()
            .filterIsInstance<EditText>()
        assertTrue(fields.isNotEmpty())
        assertTrue(fields.none { it in registered })
    }

    @Test
    fun pageScrollsAtEveryFontScale() {
        for (scale in listOf(1.0f, 1.3f, 2.0f)) {
            val activity = open(scale)
            val all = activity.dialogViews()
            assertTrue(
                "font $scale scrolls",
                all.any { it is ScrollView },
            )
            assertTrue(
                "font $scale code field present",
                all.filterIsInstance<EditText>().isNotEmpty(),
            )
            assertEquals(
                "font $scale connect label",
                activity.getString(R.string.dikciz_pairing_connect),
                activity.connectButton().text.toString(),
            )
            assertTrue(
                "font $scale choice text present",
                all.filterIsInstance<TextView>().any {
                    it.text.toString().contains(
                        activity.getString(
                            R.string.dikciz_pairing_look_only,
                        ),
                    )
                },
            )
            activity.activeDialog?.dismiss()
            idle()
        }
    }

    private companion object {
        const val CONNECT_ID = "policy:pairing:connect"
        const val PASSWORD = "invented-passphrase-1234"
    }
}
