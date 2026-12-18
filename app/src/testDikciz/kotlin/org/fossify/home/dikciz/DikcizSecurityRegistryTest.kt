package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Before

/**
 * T1a registry completeness, denial matrix, attenuation and cascade.
 * Pure-logic only; org.json test dependency serves request JSON.
 */
class DikcizSecurityRegistryTest {
    @Before
    fun installEmptyPolicy() {
        // Policy fails closed unattached; production attaches in
        // Application.onCreate, tests install the empty document.
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
    }

    @Test
    fun fixedNotificationIdsAreUniqueAcrossServices() {
        val fixed = DikcizNotificationIds.FIXED
        assertEquals(fixed.size, fixed.distinct().size)
        // The shipped collision: keepalive reused the microphone ID.
        assertTrue(
            DikcizNotificationIds.CONTROL_PLANE_KEEPALIVE !=
                DikcizNotificationIds.MICROPHONE_CAPTURE,
        )
        // Permission-request range and dynamic range stay clear of fixed.
        assertTrue(fixed.none {
            it in DikcizNotificationIds.PERMISSION_REQUEST_BASE until
                DikcizNotificationIds.PERMISSION_REQUEST_LIMIT
        })
        assertTrue(fixed.none { it >= 200_000 })
        val dynamic = DikcizNotificationIds.dynamicId("anything")
        assertTrue(dynamic in 200_000 until 300_000)
        assertEquals(dynamic, DikcizNotificationIds.dynamicId("anything"))
    }

    @Test
    fun partitionIsDisjointAndSelectorFieldsMatch() {
        val ids = DikcizCommandRegistry.CELLS.map { it.id }
        assertEquals(ids.size, ids.distinct().size)
        for (cell in DikcizCommandRegistry.CELLS) {
            assertEquals(
                DikcizCommandRegistry.SELECTOR_FIELDS[cell.type].orEmpty().toSet(),
                cell.predicate.keys,
            )
        }
    }

    @Test
    fun dataBucketsSplitByResourceWithOwnGrants() {
        val dataCells = DikcizCommandRegistry.CELLS.filter {
            it.bucket.startsWith("DATA_READ.") || it.bucket.startsWith("DATA_WRITE.")
        }
        assertTrue(dataCells.isNotEmpty())
        for (cell in dataCells) {
            val domain = cell.bucket.substringAfter('.')
            val expected = if (cell.bucket.startsWith("DATA_READ")) {
                "commandDataRead.$domain"
            } else {
                "commandDataWrite.$domain"
            }
            // G1 epoch carve-out (0.43.1): T3 frecency reads stay in the
            // DATA_READ.usage resource bucket but ride the dedicated
            // commandFrecencyRead script grant, so pre-existing
            // commandDataRead.usage scripts gain nothing.
            val epochExpected = if (cell.scriptGrant == "commandFrecencyRead") {
                "commandFrecencyRead"
            } else {
                expected
            }
            assertEquals(epochExpected, cell.scriptGrant)
            // Carve-out (coordinator decision): DATA_READ.appInventory and
            // DATA_READ.deviceTelemetry are intended widget/custom access —
            // launcher widgets need the app list/icons and device status.
            // Every other data bucket, usage included, denies widgets.
            if (cell.bucket !in WIDGET_DATA_CARVE_OUT) {
                assertFalse("${cell.id} widget", cell.widgetAllowed)
            }
        }
    }

    @Test
    fun smsEmptyInversionAttenuation() {
        val unrestricted = DikcizTokenRules()
        val restricted = DikcizTokenRules(smsAddresses = setOf("+1", "+2"))
        // Restricted parent: empty child is unrestricted, must deny.
        assertFalse(DikcizTokenAttenuation.rulesAttenuated(restricted, unrestricted))
        assertTrue(
            DikcizTokenAttenuation.rulesAttenuated(
                restricted,
                DikcizTokenRules(smsAddresses = setOf("+1")),
            ),
        )
        assertFalse(
            DikcizTokenAttenuation.rulesAttenuated(
                restricted,
                DikcizTokenRules(smsAddresses = setOf("+3")),
            ),
        )
        // Unrestricted parent: empty or any subset child is fine.
        assertTrue(DikcizTokenAttenuation.rulesAttenuated(unrestricted, unrestricted))
        assertTrue(DikcizTokenAttenuation.rulesAttenuated(unrestricted, restricted))
    }

    @Test
    fun expiryAndRateAttenuation() {
        val parent = DikcizTokenRules(expiresAt = 1000, requestsPerMinute = 10)
        assertFalse(DikcizTokenAttenuation.rulesAttenuated(parent, DikcizTokenRules()))
        assertTrue(
            DikcizTokenAttenuation.rulesAttenuated(
                parent,
                DikcizTokenRules(expiresAt = 500, requestsPerMinute = 5),
            ),
        )
        assertFalse(
            DikcizTokenAttenuation.rulesAttenuated(
                parent,
                DikcizTokenRules(expiresAt = 2000, requestsPerMinute = 5),
            ),
        )
        assertTrue(DikcizTokenAttenuation.rulesAttenuated(DikcizTokenRules(), parent))
    }

    @Test
    fun cascadeDisableNarrowRevoke() {
        val rows = listOf(
            DikcizTokenLineageRow("parent", null, true, 1),
            DikcizTokenLineageRow("child", "parent", true, 2),
            DikcizTokenLineageRow("grandchild", "child", true, 3),
        )
        val enabled = mapOf("parent" to true, "child" to true, "grandchild" to true)
        assertTrue(
            DikcizTokenAttenuation.effectiveState("grandchild", enabled, rows) { _, _ -> true }.enabled,
        )
        // Parent disabled: subtree effectively disabled, stored unchanged.
        val parentOff = enabled + ("parent" to false)
        val state = DikcizTokenAttenuation.effectiveState("grandchild", parentOff, rows) { _, _ -> true }
        assertFalse(state.enabled)
        assertEquals(DikcizTokenAttenuation.REASON_PARENT_DISABLED, state.reason)
        // Narrowed parent: link no longer attenuated.
        val narrowed = DikcizTokenAttenuation.effectiveState("child", enabled, rows) { _, _ -> false }
        assertEquals(DikcizTokenAttenuation.REASON_EXCEEDS_PARENT, narrowed.reason)
        // Revoked parent: row remains, token gone.
        val revoked = DikcizTokenAttenuation.effectiveState(
            "child",
            mapOf("child" to true, "grandchild" to true),
            rows,
        ) { _, _ -> true }
        assertEquals(DikcizTokenAttenuation.REASON_PARENT_REVOKED, revoked.reason)
        assertEquals(setOf("child", "grandchild"), DikcizTokenAttenuation.descendants(rows, "parent"))
        assertEquals(listOf("child", "parent"), DikcizTokenAttenuation.ancestors(rows, "grandchild"))
    }

    @Test
    fun aggregateRateIsNearestFiniteAncestor() {
        val rows = listOf(
            DikcizTokenLineageRow("parent", null, true, 1),
            DikcizTokenLineageRow("child", "parent", true, 2),
        )
        assertEquals(
            10,
            DikcizTokenAttenuation.aggregateRate("child", rows, mapOf("parent" to 10, "child" to 5)),
        )
        assertEquals(0, DikcizTokenAttenuation.aggregateRate("parent", rows, mapOf("parent" to 10)))
    }

    @Test
    fun aggregateBucketSiblingsShareNearestFiniteAncestor() {
        val rows = listOf(
            DikcizTokenLineageRow("parent", null, true, 1),
            DikcizTokenLineageRow("siblingA", "parent", true, 2),
            DikcizTokenLineageRow("siblingB", "parent", true, 3),
            DikcizTokenLineageRow("grandchild", "siblingA", true, 4),
        )
        val rates = mapOf("parent" to 10, "siblingA" to 0, "siblingB" to 0, "grandchild" to 0)
        // B2: both siblings (and the grandchild) count against the same
        // shared set: the parent's whole subtree, parent included.
        val expected = setOf("parent", "siblingA", "siblingB", "grandchild")
        assertEquals(10 to expected, DikcizTokenAttenuation.aggregateBucket("siblingA", rows, rates))
        assertEquals(10 to expected, DikcizTokenAttenuation.aggregateBucket("siblingB", rows, rates))
        assertEquals(10 to expected, DikcizTokenAttenuation.aggregateBucket("grandchild", rows, rates))
        // Nearest finite ancestor wins over a farther one.
        val nearer = rates + ("siblingA" to 4)
        assertEquals(
            4 to setOf("siblingA", "grandchild"),
            DikcizTokenAttenuation.aggregateBucket("grandchild", rows, nearer),
        )
        // No finite ancestor: no aggregate bucket.
        assertEquals(
            0 to emptySet<String>(),
            DikcizTokenAttenuation.aggregateBucket("parent", rows, rates),
        )
    }

    @Test
    fun placedContentEventStripsContentAndActionTokens() {
        val payload = org.json.JSONObject()
            .put("packageName", "com.example")
            .put("title", "secret title")
            .put("text", "secret text")
            .put("actionTokens", org.json.JSONArray().put("token"))
        val event = DikcizAutomationEvent(
            DikcizAutomationEventType.NotificationPosted, "test", 1L, "key", payload,
        )
        val visible = DikcizAutomationEventAccess.placedContentEvent(event)
        assertEquals("com.example", visible.payload.getString("packageName"))
        assertFalse(visible.payload.has("title"))
        assertFalse(visible.payload.has("text"))
        assertFalse(visible.payload.has("actionTokens"))
        // Original event is untouched for consenting script policies.
        assertTrue(event.payload.has("title"))
    }

    private companion object {
        /**
         * The only DATA buckets with intended widget/custom cells:
         * appInventory (app list/icons for launcher widgets) and
         * deviceTelemetry (device status). Usage is deliberately absent.
         */
        val WIDGET_DATA_CARVE_OUT = setOf(
            "DATA_READ.appInventory", "DATA_READ.deviceTelemetry",
            // T7: placed-widget important-notification projection;
            // handler requires owner-enrolled widget address +
            // notification gate/policy. Custom apps stay denied.
            "DATA_READ.notificationsImportant",
            // T8: placed-widget data projections; handler requires
            // per-widget consent (address + source hash) plus
            // enrolment/permission for agenda/contacts. Custom
            // apps hold no consent and stay denied.
            "DATA_READ.projectionAgenda",
            "DATA_READ.projectionContacts",
            "DATA_READ.projectionFrecency",
            "DATA_READ.projectionNotifications",
            "DATA_READ.projectionDevice",
            "DATA_READ.projectionClock",
            // 0.52.0: weather projection; manual city only, no
            // location data, same per-widget consent.
            "DATA_READ.projectionWeather",
        )
        const val INTENT_VIEW_CELL =
            "intent[action=android.intent.action.VIEW,intentType=activity]"
    }
}
