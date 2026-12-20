package org.fossify.home.dikciz

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * FT-6 manifest hygiene (PLAN.md v2): structured DOM assertions
 * over the dikciz source manifest — no raw string greps.
 *
 * Pins the strictly narrowing permission surface: no
 * SCHEDULE_EXACT_ALARM declaration (automation scheduling is
 * inexact-only), the leaked Fossify WRITE_GLOBAL_SETTINGS
 * suppressed with tools:node="remove", SYSTEM_ALERT_WINDOW
 * likewise suppressed (OD-5 / T2-4; its only consumer
 * was dead code), and
 * DikcizAutomationAlarmReceiver declared as the receiver it is
 * rather than as an activity.
 */
class DikcizManifestHygieneTest {

    private fun manifestRoot(): Element {
        val candidates = listOf(
            File("src/dikciz/AndroidManifest.xml"),
            File("app/src/dikciz/AndroidManifest.xml"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error(
                "dikciz manifest not found from " +
                    File(".").absolutePath,
            )
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }
        return factory.newDocumentBuilder().parse(file).documentElement
    }

    private fun elements(root: Element, tag: String): List<Element> {
        val nodes = root.getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun androidName(element: Element): String =
        element.getAttributeNS(ANDROID_NAMESPACE, "name")

    private fun isRemoved(element: Element): Boolean =
        element.getAttributeNS(TOOLS_NAMESPACE, "node") == "remove"

    @Test
    fun alarmReceiverIsDeclaredAsReceiverNotActivity() {
        val root = manifestRoot()
        val receivers = elements(root, "receiver")
            .filter { androidName(it).endsWith(ALARM_RECEIVER) }
        assertEquals(1, receivers.size)
        assertEquals(
            "false",
            receivers.single()
                .getAttributeNS(ANDROID_NAMESPACE, "exported"),
        )
        val activities = elements(root, "activity")
            .filter { androidName(it).endsWith(ALARM_RECEIVER) }
        assertTrue(
            "alarm receiver must not be declared as an activity",
            activities.isEmpty(),
        )
    }

    @Test
    fun exactAlarmPermissionIsNotDeclared() {
        val root = manifestRoot()
        val live = elements(root, "uses-permission")
            .filter { !isRemoved(it) }
            .map { androidName(it) }
        assertTrue(
            "SCHEDULE_EXACT_ALARM must not be a live permission",
            "android.permission.SCHEDULE_EXACT_ALARM" !in live,
        )
    }

    @Test
    fun leakedWriteGlobalSettingsIsSuppressed() {
        val root = manifestRoot()
        val entries = elements(root, "uses-permission")
            .filter { androidName(it) == WRITE_GLOBAL_SETTINGS }
        assertEquals(1, entries.size)
        assertTrue(
            "WRITE_GLOBAL_SETTINGS must carry tools:node=\"remove\"",
            isRemoved(entries.single()),
        )
    }

    @Test
    fun retainedPermissionsStayDeclared() {
        val root = manifestRoot()
        val live = elements(root, "uses-permission")
            .filter { !isRemoved(it) }
            .map { androidName(it) }
            .toSet()
        assertTrue("android.permission.REQUEST_DELETE_PACKAGES" in live)
        assertTrue("moe.shizuku.manager.permission.API_V23" in live)
    }

    @Test
    fun systemAlertWindowIsSuppressedNotLive() {
        // OD-5 / T2-4: merged total 22 -> 21. The entry must be
        // a tools:node="remove" suppression, never a live
        // declaration, so no library manifest can re-add it.
        val root = manifestRoot()
        val entries = elements(root, "uses-permission")
            .filter { androidName(it) == SYSTEM_ALERT_WINDOW }
        assertEquals(1, entries.size)
        assertTrue(
            "SYSTEM_ALERT_WINDOW must carry tools:node=\"remove\"",
            isRemoved(entries.single()),
        )
        val live = elements(root, "uses-permission")
            .filter { !isRemoved(it) }
            .map { androidName(it) }
        assertTrue(
            "SYSTEM_ALERT_WINDOW must not be a live permission",
            SYSTEM_ALERT_WINDOW !in live,
        )
    }

    @Test
    fun overlayRequirementStaysInSchema() {
        // Zero MCP schema/grant break, ExactAlarms precedent:
        // the requirement entry is untouched and reports
        // unavailable while its permission is undeclared
        // (DikcizDeviceAccess.isDeclaredInBuild checks the
        // installed package's requested permissions).
        assertEquals(
            "overlay",
            DikcizDeviceAccessRequirement.Overlay.persistedValue,
        )
        assertEquals(
            DikcizDeviceAccessKind.SystemSettings,
            DikcizDeviceAccessRequirement.Overlay.kind,
        )
    }

    @Test
    fun exactAlarmsRequirementStaysInSchema() {
        // Zero MCP schema/grant break: the requirement entry is
        // untouched and reports unavailable while its permission
        // is undeclared (DikcizDeviceAccess.isDeclaredInBuild).
        assertEquals(
            "exactAlarms",
            DikcizDeviceAccessRequirement.ExactAlarms.persistedValue,
        )
        assertEquals(
            DikcizDeviceAccessKind.SystemSettings,
            DikcizDeviceAccessRequirement.ExactAlarms.kind,
        )
    }

    private companion object {
        const val ANDROID_NAMESPACE =
            "http://schemas.android.com/apk/res/android"
        const val TOOLS_NAMESPACE = "http://schemas.android.com/tools"
        const val ALARM_RECEIVER = ".dikciz.DikcizAutomationAlarmReceiver"
        const val WRITE_GLOBAL_SETTINGS =
            "org.fossify.android.permission.WRITE_GLOBAL_SETTINGS"
        const val SYSTEM_ALERT_WINDOW =
            "android.permission.SYSTEM_ALERT_WINDOW"
    }
}
