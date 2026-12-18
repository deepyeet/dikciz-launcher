package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.53.0 cleanup migration safety: documents written before the
 * companion/custom-app/playbook/context-mode/sensor/device surfaces
 * were removed must keep loading, with removed sections ignored
 * and never written back. Renamed MCP tools/resources keep their
 * dikciz_* / dikciz:// aliases.
 */
class DikcizMigration053Test {
    @Test
    fun legacyTokenSmsAddressesAcceptedAndNotWrittenBack() {
        val rules = DikcizTokenRules.parse(
            JSONObject()
                .put("expiresAt", 123L)
                .put("requestsPerMinute", 60)
                .put("smsAddresses", JSONArray(listOf("+15551234567"))),
        )
        assertEquals(123L, rules.expiresAt)
        assertEquals(60, rules.requestsPerMinute)
        assertFalse(rules.write(JSONObject()).has("smsAddresses"))
    }

    @Test
    fun legacyDataSurfaceDomainsAndSensorTriggersIgnored() {
        val state = DikcizDataSurface.parse(
            JSONObject()
                .put("version", 1)
                .put(
                    "enrolments",
                    JSONObject()
                        .put(
                            "calendar",
                            JSONObject().put("read", true).put("write", false),
                        )
                        .put(
                            "sms",
                            JSONObject().put("read", true).put("write", true),
                        )
                        .put(
                            "callLog",
                            JSONObject().put("read", true).put("write", false),
                        )
                        .put(
                            "media",
                            JSONObject().put("read", true).put("write", false),
                        ),
                )
                .put("widgetConsents", JSONArray())
                .put("sensorTriggers", JSONArray()),
        )
        assertTrue(state.enrolments.containsKey("calendar"))
        assertFalse(state.enrolments.containsKey("sms"))
        assertFalse(state.enrolments.containsKey("callLog"))
        assertFalse(state.enrolments.containsKey("media"))
        val written = DikcizDataSurface.toDocument(state)
        assertFalse(written.has("sensorTriggers"))
        assertFalse(written.getJSONObject("enrolments").has("sms"))
    }

    @Test
    fun legacyLifecycleSectionsIgnoredAndNotWrittenBack() {
        val state = DikcizLifecycle.parse(
            JSONObject()
                .put("version", 1)
                .put("deviceId", "device-1")
                .put("epoch", 7)
                .put("updateSource", JSONObject().put("kind", "github"))
                .put("backupTarget", JSONObject())
                .put("backupSchedule", JSONObject())
                .put("heartbeat", JSONObject())
                .put("watchPackages", JSONArray())
                .put("updateCheck", JSONObject())
                .put("sync", JSONObject()),
        )
        assertEquals("device-1", state.deviceId)
        assertEquals(7, state.epoch)
        val written = DikcizLifecycle.toDocument(state)
        for (key in listOf(
            "updateSource", "backupTarget", "backupSchedule",
            "heartbeat", "watchPackages", "updateCheck", "sync",
        )) {
            assertFalse(key, written.has(key))
        }
    }

    @Test
    fun dikcizToolAndResourceAliasesAccepted() {
        assertEquals(
            "frecency_home_get",
            DikcizMcpControlPlane.normalizeToolName("dikciz_home_get"),
        )
        assertEquals(
            "frecency_home_get",
            DikcizMcpControlPlane.normalizeToolName("frecency_home_get"),
        )
        assertEquals(
            "frecency://docs/index",
            DikcizMcpResources.normalizeUri("dikciz://docs/index"),
        )
        assertEquals(
            "frecency://docs/index",
            DikcizMcpResources.normalizeUri("frecency://docs/index"),
        )
    }
}
