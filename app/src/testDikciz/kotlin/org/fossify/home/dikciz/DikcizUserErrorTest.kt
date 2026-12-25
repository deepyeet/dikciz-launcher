package org.fossify.home.dikciz

import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DikcizUserErrorTest {
    private val resources = RuntimeEnvironment.getApplication().resources

    @Test
    fun authoredMessagesAreKept() {
        val error = DikcizUserErrors.map(
            resources,
            HomeConfigException("Page is full. Resize a widget first."),
            "Save failed",
        )
        assertEquals("Page is full. Resize a widget first.", error.render())
    }

    @Test
    fun homeConfigExceptionIsTwoLayer() {
        val message = DikcizUserErrors.twoLayer(
            resources,
            HomeConfigException(
                "/sdcard/Frecency/pages/home/page.json: invalid widget",
            ),
            "Frecency could not load its config",
        )
        // Plain headline + next step; raw path only in details.
        assertFalse(message.headline.contains("/sdcard"))
        assertTrue(message.headline.contains("could not load"))
        assertTrue(message.nextStep.contains("Safe Mode"))
        assertTrue(message.nextStep.contains("restore a backup"))
        assertTrue(message.technicalDetail.contains("/sdcard/Frecency"))
    }

    @Test
    fun rawIoMessageNeverReachesTheOwner() {
        val rendered = DikcizUserErrors.message(
            resources,
            IOException("/sdcard/Dikciz/config.json (Permission denied)"),
            "Save failed",
        )
        assertFalse(rendered.contains("/sdcard"))
        assertTrue(rendered.startsWith("Save failed"))
    }

    @Test
    fun permissionFailureNamesTheAction() {
        val error = DikcizUserErrors.map(
            resources,
            SecurityException("uid 10234 lacks READ_CONTACTS"),
            "Enrolment failed",
        )
        assertFalse(error.render().contains("10234"))
        assertTrue(error.action!!.contains("Android Settings"))
    }

    @Test
    fun networkFailuresAreClassified() {
        assertTrue(
            DikcizUserErrors.message(resources, UnknownHostException("x"), "Sync failed")
                .contains("network name"),
        )
        assertTrue(
            DikcizUserErrors.message(resources, SocketTimeoutException("x"), "Sync failed")
                .contains("timed out"),
        )
    }

    @Test
    fun unknownFailureFallsBackWithDiagnosticsHint() {
        val rendered = DikcizUserErrors.message(
            resources,
            IllegalStateException("{\"raw\":true}"),
            "Update failed",
        )
        assertFalse(rendered.contains("raw"))
        assertTrue(rendered.contains("Diagnostics"))
    }

    @Test
    fun tsnetSummaryIsHumanAndOmitsBlanks() {
        val summary = DikcizStatusSummary.tsnet(
            resources,
            JSONObject()
                .put("compiledIn", true)
                .put("enabled", true)
                .put("enrolled", false)
                .put("running", false)
                .put("hostname", "frecency")
                .put("fqdn", ""),
        )
        assertTrue(summary.contains("Enabled: yes"))
        assertTrue(summary.contains("Enrolled: no"))
        assertTrue(summary.contains("Hostname: frecency"))
        assertFalse(summary.contains("Address:"))
        assertFalse(summary.contains("{"))
    }

    @Test
    fun tsnetNotCompiledInSaysSo() {
        assertEquals(
            "Tailnet node is not included in this build.",
            DikcizStatusSummary.tsnet(resources, JSONObject().put("compiledIn", false)),
        )
    }

    @Test
    fun consentLinesHideTheSourceHash() {
        val lines = DikcizStatusSummary.consentLines(
            resources,
            JSONArray().put(
                JSONObject()
                    .put("widgetAddress", "1H1V-agenda")
                    .put("kind", "agenda")
                    .put("sourceHash", "deadbeef")
                    .put("current", false),
            ),
        )
        assertEquals(1, lines.size)
        assertTrue(lines[0].contains("1H1V-agenda"))
        assertTrue(lines[0].contains("stale"))
        assertFalse(lines[0].contains("deadbeef"))
    }

    @Test
    fun triggerLinesReadAsDefinitions() {
        val lines = DikcizStatusSummary.triggerLines(
            JSONArray().put(
                JSONObject()
                    .put("id", "dark")
                    .put("kind", "light")
                    .put("enabled", true)
                    .put("mode", "below")
                    .put("enterThreshold", 10.0)
                    .put("exitThreshold", 20.0),
            ),
        )
        assertEquals(
            listOf("dark — light (enabled): below enter 10.0, exit 20.0"),
            lines,
        )
    }
}
