package org.fossify.home.dikciz

import android.Manifest
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import java.io.File
import org.fossify.home.R
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/** PL-8 8.6: one card per right, each asking for its own right only. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [Pl8QuietFileObserver::class])
class Pl8AccessCardsTest {
    private companion object {
        const val SETUP = "settings:device-access:setup:"
    }

    private lateinit var device: Pl8Device

    @Before
    fun setUp() {
        device = Pl8Device()
        device.newInstall()
        HomeConfigStore(device.application).writeFreshStarterIfAbsent()
    }

    @After
    fun tearDown() = device.close()

    @Test
    fun everyRightIsItsOwnCardWithWhyStateAndOneButton() {
        val activity = access()
        val views = activity.semanticViews()
        val text = texts(activity.window.decorView)

        assertTrue(text, text.contains("Frecency can only read your contacts"))
        assertTrue(text, text.contains("Frecency can only read your calendar, never change it."))
        DikcizDeviceAccess.entries(activity).filter { it.state != DikcizDeviceAccessState.Unavailable }.forEach {
            val key = it.requirement.persistedValue
            assertTrue(key, views.containsKey("settings:device-access:entry:$key"))
            assertEquals(
                key,
                it.state == DikcizDeviceAccessState.NeedsSetup,
                views.containsKey("settings:device-access:setup:$key"),
            )
        }
        DikcizDeviceAccess.entries(activity).filter { it.state == DikcizDeviceAccessState.Unavailable }.forEach {
            val key = it.requirement.persistedValue
            assertFalse(key, views.containsKey("settings:device-access:entry:$key"))
        }
        // The pinned automation ID still names a button: the first right still to set up.
        assertEquals(
            views["settings:device-access:setup:homeApp"],
            views["settings:device-access:next"],
        )
        assertEquals("Allow: Contacts in search", views["settings:device-access:setup:contacts"]!!.contentDescription)
    }

    @Test
    fun theSkipIdPutsOffTheNextRightSoNextNamesTheOneAfter() {
        val activity = access()
        val install = DikcizInstallState.preferences(device.application).all
        val first = activity.semanticViews().getValue("settings:device-access:next")
        val skip = activity.semanticViews().getValue("settings:device-access:skip")
        assertEquals(activity.semanticViews()["settings:device-access:setup:homeApp"], first)
        assertFalse("never drawn", skip.isAttachedToWindow)

        assertTrue(skip.performClick())
        device.idle()

        val views = activity.semanticViews()
        assertEquals(
            activity.getString(R.string.dikciz_device_access_state_deferred),
            (views.getValue("settings:device-access:entry:homeApp") as TextView).text.toString(),
        )
        assertFalse(views["settings:device-access:next"] == views["settings:device-access:setup:homeApp"])
        assertTrue(views.getValue("settings:device-access:next") in views.filterKeys { it.startsWith(SETUP) }.values)
        // Putting one off asks Android for nothing and records nothing.
        assertNull(Shadows.shadowOf(activity).lastRequestedPermission)
        assertNull(Shadows.shadowOf(activity).nextStartedActivity)
        assertEquals(install, DikcizInstallState.preferences(device.application).all)

        // Skipping every right ends the walk, as the old button did.
        var remaining = views.keys.count { it.startsWith(SETUP) }
        while (activity.semanticViews().containsKey("settings:device-access:skip") && remaining-- > 0) {
            activity.semanticViews().getValue("settings:device-access:skip").performClick()
            device.idle()
        }
        assertFalse(activity.semanticViews().containsKey("settings:device-access:skip"))
        assertFalse(activity.semanticViews().containsKey("settings:device-access:next"))
    }

    @Test
    fun aPrivateHomeDoesNotNeedSharedFiles() {
        val activity = access()
        val views = activity.semanticViews()
        val state = views.getValue("settings:device-access:entry:sharedStorage") as TextView
        assertEquals(activity.getString(R.string.dikciz_access_state_not_needed), state.text.toString())
        val counted = DikcizDeviceAccess.entries(activity).filter {
            it.state != DikcizDeviceAccessState.Unavailable && it.state != DikcizDeviceAccessState.OnDemand &&
                it.requirement != DikcizDeviceAccessRequirement.SharedStorage
        }
        assertEquals(
            activity.getString(
                R.string.dikciz_device_access_progress,
                counted.count { it.state == DikcizDeviceAccessState.Granted },
                counted.size,
            ),
            (views.getValue("settings:device-access:progress") as TextView).text.toString(),
        )
    }

    @Test
    fun oneCardAsksForOneRightAndTurningItOnOpensNothingElse() {
        val context = device.application
        val activity = access()
        val config = File(context.filesDir, "home/config.json")
        val before = config.readBytes()
        val install = DikcizInstallState.preferences(context).all
        val enrolled = controlFiles()

        activity.semanticViews().getValue("settings:device-access:setup:contacts").performClick()
        val request = Shadows.shadowOf(activity).lastRequestedPermission
        assertArrayEquals(arrayOf(Manifest.permission.READ_CONTACTS), request.requestedPermissions)

        Shadows.shadowOf(context).grantPermissions(Manifest.permission.READ_CONTACTS)
        activity.onRequestPermissionsResult(
            request.requestCode,
            request.requestedPermissions,
            intArrayOf(android.content.pm.PackageManager.PERMISSION_GRANTED),
        )
        device.idle()

        val views = activity.semanticViews()
        assertEquals("On", (views.getValue("settings:device-access:entry:contacts") as TextView).text.toString())
        assertFalse(views.containsKey("settings:device-access:setup:contacts"))
        assertEquals(
            "Off",
            (views.getValue("settings:device-access:entry:calendar") as TextView).text.toString(),
        )
        assertArrayEquals(before, config.readBytes())
        assertEquals(install, DikcizInstallState.preferences(context).all)
        assertEquals(enrolled, controlFiles())
    }

    private fun access(): DikcizDeviceAccessActivity {
        val activity = Robolectric.buildActivity(DikcizDeviceAccessActivity::class.java).setup().get()
        device.idle()
        return activity
    }

    /** Every enrolment, grant and secret the app keeps lives here, and in the home's own control folder. */
    private fun controlFiles(): Map<String, String> = listOf("control", "home/control", "tsnet")
        .map { File(device.application.filesDir, it) }
        .flatMap { it.walkTopDown().filter(File::isFile).toList() }
        .associate { it.path to it.readText() }

    private fun texts(view: View): String {
        fun walk(current: View): List<View> = listOf(current) +
            ((current as? ViewGroup)?.let { group -> (0 until group.childCount).flatMap { walk(group.getChildAt(it)) } }
                ?: emptyList())
        return walk(view).filterIsInstance<TextView>().joinToString("\n") { it.text }
    }
}
