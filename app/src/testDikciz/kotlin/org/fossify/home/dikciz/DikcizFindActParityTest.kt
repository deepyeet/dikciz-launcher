package org.fossify.home.dikciz

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * PA4 parity (FA-1): every refusal a single accessibilityAction
 * call can raise surfaces from find-act with the same code, for
 * every action, and nothing acts. Production parity comes from
 * running the same pipeline check for the synthetic inner
 * accessibilityAction request; this test pins the mapping and
 * the grant shape (command.findAct alone, in no bundle).
 */
class DikcizFindActParityTest {
    private fun request(action: FindActionType) = FindActRequest(
        packageName = "com.example.messenger",
        find = FindQuery(
            viewId = null, text = null, textHash = null,
            contentDescription = "Send", role = null,
        ),
        action = FindAction(
            action,
            if (action == FindActionType.SET_TEXT) "hello" else null,
        ),
        expect = JSONObject()
            .put("kind", "foregroundPackage")
            .put("packageName", "com.example.other"),
        expectFingerprint = null,
        timeoutMs = 3_000,
    )

    private class RefusingPorts(
        private val refusal: FindActRefusal,
    ) : FindActPorts {
        var actCalls = 0
        var auditCount = 0

        override fun authorize(request: FindActRequest) {
            if (refusal == FindActRefusal.PHONE_LOCKED) return
            throw DikcizAutomationRequestException(
                refusal.code, "refused: $refusal",
            )
        }

        override fun phoneLocked(): Boolean =
            refusal == FindActRefusal.PHONE_LOCKED

        override fun confirmIfNeeded(request: FindActRequest) = false
        override fun awaitForeground(packageName: String, timeoutMs: Int) = true
        override fun readTree(): FindTreeRead =
            FindTreeRead.Unreadable("no_window")

        override fun refreshed(
            handle: String,
            expected: CompactElement,
            app: String?,
        ) = false

        override fun evaluateOnce(expect: JSONObject) =
            FindExpectObservation(false, true, JSONObject())

        override fun act(
            handle: String,
            request: FindActRequest,
            executionId: String,
        ): Boolean {
            actCalls++
            return true
        }

        override fun waitFor(expect: JSONObject, timeoutMs: Int) =
            FindExpectOutcome("timeout", JSONObject(), 0)

        override fun audit(entry: FindActAuditEntry) {
            auditCount++
        }
    }

    @Test
    fun everyRefusalSameCodeEveryAction() {
        for (action in FindActionType.entries) {
            for (refusal in FindActRefusal.entries) {
                val ports = RefusingPorts(refusal)
                if (refusal == FindActRefusal.PHONE_LOCKED) {
                    val result = DikcizFindAct.execute(
                        request(action), ports, "exec:parity",
                    )
                    assertEquals(
                        "phone_locked",
                        result.getString("status"),
                    )
                    assertFalse(result.getBoolean("acted"))
                } else {
                    try {
                        DikcizFindAct.execute(
                            request(action), ports, "exec:parity",
                        )
                        fail("expected refusal $refusal for $action")
                    // detekt: expected refusal is the assertion
                    } catch (expected: DikcizAutomationRequestException) {
                        assertEquals(
                            "$refusal for $action",
                            refusal.code,
                            expected.code,
                        )
                    }
                }
                assertEquals(0, ports.actCalls)
                assertEquals(1, ports.auditCount)
            }
        }
    }

    @Test
    fun syntheticInnerRequestMapsEachAction() {
        val expected = mapOf(
            FindActionType.TAP to "click",
            FindActionType.LONG_PRESS to "longClick",
            FindActionType.SET_TEXT to "setText",
            FindActionType.SCROLL_FORWARD to "scrollForward",
            FindActionType.SCROLL_BACKWARD to "scrollBackward",
        )
        for ((action, inner) in expected) {
            val synthetic = DikcizFindActRequest.syntheticInnerRequest(
                request(action),
            )
            assertEquals(inner, synthetic.getString("action"))
            assertEquals(
                "com.example.messenger",
                synthetic.getString("packageName"),
            )
            // Entered text never enters the check request, so it
            // cannot reach confirmation, audit or policy digests.
            assertFalse(synthetic.toString().contains("hello"))
        }
    }

    @Test
    fun commandFindActGrantAloneInNoBundle() {
        val entries = DikcizRemoteCapabilities.entries
            .filter { it.command == DikcizFindActRequest.TYPE }
        assertEquals(
            listOf("command.findAct"),
            entries.map { it.id },
        )
        val bundles = DikcizRemotePolicy.GRANTS.filter { grant ->
            !grant.id.startsWith("command.") &&
                "frecency_find_act" in grant.tools
        }
        assertTrue("no bundle contains find_act: $bundles", bundles.isEmpty())
        // Registry cell: wrapper bucket, widget denied, not
        // read-only, not safe-mode.
        val cell = DikcizCommandRegistry.cellFor(
            DikcizFindActRequest.TYPE, emptyMap(),
        )
        assertTrue(cell != null)
        assertFalse(cell!!.widgetAllowed)
        assertFalse(cell.readOnly)
        assertFalse(cell.safeModeAllowed)
    }

    @Test
    fun auditProjectionExcludesSearchedAndEnteredText() {
        val marker = "AUDIT-MARKER"
        val request = JSONObject()
            .put("type", "findAct")
            .put("packageName", "com.example.messenger")
            .put(
                "find",
                JSONObject().put("text", marker)
                    .put("role", "button"),
            )
            .put(
                "action",
                JSONObject().put("type", "setText")
                    .put("text", marker),
            )
            .put(
                "expect",
                JSONObject().put("kind", "accessibilityNodePresent")
                    .put("text", marker),
            )
        val projection = DikcizAuditProjection.projection(
            "findAct", request,
        )
        assertFalse(projection.toString().contains(marker))
        assertTrue(projection.toString().contains("text"))
    }
}
