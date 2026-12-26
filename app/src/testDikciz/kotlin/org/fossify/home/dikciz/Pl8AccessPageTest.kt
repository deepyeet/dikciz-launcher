package org.fossify.home.dikciz

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.fossify.home.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** PL-8 review: the Access page says only what is true with Power off and in a private home. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [Pl8QuietFileObserver::class])
class Pl8AccessPageTest {
    private lateinit var device: Pl8Device

    @Before
    fun setUp() {
        device = Pl8Device()
    }

    @After
    fun tearDown() = device.close()

    @Test
    fun aPrivateHomeWithPowerOffClaimsNoPortsAndNamesItsOwnFolder() {
        device.newInstall()
        HomeConfigStore(device.application).writeFreshStarterIfAbsent()
        val activity = home()
        activity.showAutomationSettings()
        device.idle()

        val page = texts(activity)
        assertFalse(page, page.contains("Listening"))
        assertTrue(page, page.contains("Power mode is off: nothing is listening. Saved: 127.0.0.1, WebSocket"))
        assertFalse(page, page.contains("/sdcard"))
        val folder = activity.homeConfigStore.configurationDirectory
        assertEquals(device.privateConfig.parentFile, folder)
        assertTrue(page, page.contains(activity.getString(R.string.dikciz_automation_message, folder.absolutePath)))

        activity.showControlPortsSettings()
        device.idle()
        val ports = texts(activity)
        assertFalse(ports, ports.contains("Listening"))
        assertTrue(ports, ports.contains("nothing is listening"))
    }

    @Test
    fun withPowerOnAPrivateHomeSaysWhereItListens() {
        device.newInstall()
        HomeConfigStore(device.application).writeFreshStarterIfAbsent()
        assertTrue(DikcizInstallState.setPowerOn(device.application, true))
        val activity = home()
        activity.showAutomationSettings()
        device.idle()

        val page = texts(activity)
        assertTrue(page, page.contains("Listening on 127.0.0.1"))
        assertFalse(page, page.contains("Power mode is off"))
    }

    @Test
    fun aSharedHomeIsNamedUnderSdcard() {
        device.wipeToFreshInstall()
        device.seedSharedHome()
        device.fileAccess(true)
        val activity = home()
        activity.showAutomationSettings()
        device.idle()

        val page = texts(activity)
        assertTrue(page, page.contains(activity.getString(R.string.dikciz_automation_message, "/sdcard/Frecency")))
    }

    private fun home(): DikcizHomeActivity {
        DikcizWalkthroughStore.persistProgress(device.application, WalkthroughState.Done)
        return device.relaunch()
    }

    private fun texts(activity: DikcizHomeActivity): String {
        fun walk(view: View): List<View> = listOf(view) +
            ((view as? ViewGroup)?.let { group -> (0 until group.childCount).flatMap { walk(group.getChildAt(it)) } }
                ?: emptyList())
        return walk(activity.activeDialog!!.window!!.decorView)
            .filterIsInstance<TextView>().joinToString("\n") { it.text }
    }
}
