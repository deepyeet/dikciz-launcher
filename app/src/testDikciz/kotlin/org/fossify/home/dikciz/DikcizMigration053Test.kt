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
    fun storedTokenUnknownGrantsDroppedInertly() {
        // A pre-0.53 token holding removed-feature grants must not
        // invalidate the whole auth record: unknown grants drop,
        // known grants survive.
        val stored = DikcizRemotePolicy.storedPermissionSet(
            JSONArray(
                listOf(
                    "launcher.read.v5", "command.smsSend",
                    "command.customAppRead", "command.smsSend",
                ),
            ),
        )
        assertEquals(setOf("launcher.read.v5"), stored.kept)
        assertEquals(
            listOf("command.customAppRead", "command.smsSend"),
            stored.dropped,
        )
        // Zero remaining grants is representable (caller forces
        // the token disabled); owner plus unknown collapses to
        // owner alone.
        val zero = DikcizRemotePolicy.storedPermissionSet(
            JSONArray(listOf("command.smsSend")),
        )
        assertTrue(zero.kept.isEmpty())
        assertEquals(listOf("command.smsSend"), zero.dropped)
        val owner = DikcizRemotePolicy.storedPermissionSet(
            JSONArray(listOf("owner", "command.smsSend")),
        )
        assertEquals(setOf("owner"), owner.kept)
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
                .put("deviceId", "123e4567-e89b-12d3-a456-426614174000")
                .put("epoch", 7)
                .put("tokenRotations", JSONObject())
                .put("reaffirmedHolders", JSONArray())
                .put(
                    "tokenPolicy",
                    JSONObject()
                        .put("expiryWarningDays", 14)
                        .put("rotationAgeDays", 90),
                )
                .put("updateSource", JSONObject().put("kind", "github"))
                .put("backupTarget", JSONObject())
                .put("backupSchedule", JSONObject())
                .put("heartbeat", JSONObject())
                .put("watchPackages", JSONArray())
                .put("updateCheck", JSONObject())
                .put("sync", JSONObject()),
        )
        assertEquals("123e4567-e89b-12d3-a456-426614174000", state.deviceId)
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
        // Every legacy namespace aliases, not only docs.
        for (legacy in listOf(
            "dikciz://tools/frecency_home_get",
            "dikciz://files/entry-1",
            "dikciz://docs/library/command-reference/frecency_home_get",
        )) {
            assertEquals(
                "frecency://" + legacy.removePrefix("dikciz://"),
                DikcizMcpResources.normalizeUri(legacy),
            )
        }
    }
}
