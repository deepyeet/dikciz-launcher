package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** 0.59 speed tranche: slim acks and phone-side sequences. */
class DikcizSpeedTest {
    private fun expectInvalid(block: () -> Unit) {
        try {
            block()
            fail("expected validation failure")
        } catch (_: DikcizAutomationRequestException) {
            // expected
        }
    }

    @Test
    fun slimAckKeepsScalarsAndNamesNestedKeys() {
        val result = JSONObject()
            .put("screen", "home")
            .put("selectedPageId", "home")
            .put("pages", JSONObject().put("home", JSONObject()))
            .put("nodes", JSONArray().put(JSONObject().put("id", "x")))
            .put("count", 3)
            .put("enabled", true)
        val ack = DikcizSlimAck.slim(result)
        assertTrue(ack.getBoolean("ok"))
        assertTrue(ack.getBoolean("ack"))
        assertEquals(
            result.toString().toByteArray(Charsets.UTF_8).size,
            ack.getInt("bytes"),
        )
        val fields = ack.getJSONObject("fields")
        assertEquals("home", fields.getString("selectedPageId"))
        assertEquals(3, fields.getInt("count"))
        assertFalse(fields.has("pages"))
        val nested = ack.getJSONArray("nestedKeys")
        val nestedNames = (0 until nested.length()).map { nested.getString(it) }
        assertEquals(setOf("pages", "nodes"), nestedNames.toSet())
        // The whole point: ack is far smaller than full state.
        assertTrue(ack.toString().length < result.toString().length + 120)
    }

    @Test
    fun slimAckDropsLongStringsToNestedKeys() {
        val result = JSONObject().put("blob", "x".repeat(5000))
        val ack = DikcizSlimAck.slim(result)
        assertFalse(ack.getJSONObject("fields").has("blob"))
        assertEquals("blob", ack.getJSONArray("nestedKeys").getString(0))
    }

    @Test
    fun sequenceParsesDemoSteps() {
        val steps = DikcizSequence.parse(
            JSONObject().put(
                "steps",
                JSONArray()
                    .put(JSONObject().put("type", "selectPage")
                        .put("request", JSONObject().put("pageId", "home")))
                    .put(JSONObject().put("type", "accessibilityGlobalAction")
                        .put("request", JSONObject().put("action", "notifications"))
                        .put("delayMs", 800))
                    .put(JSONObject().put("type", "accessibilityGlobalAction")
                        .put("request", JSONObject().put("action", "home"))
                        .put("delayMs", 800)),
            ),
        )
        assertEquals(3, steps.size)
        assertEquals(0, steps[0].delayMilliseconds)
        assertEquals(800, steps[1].delayMilliseconds)
    }

    @Test
    fun sequenceRejectsPrivilegedAndNestedTypes() {
        for (type in listOf(
            "shell", "configReplace", "remoteTokens", "intent",
            "sequence", "verifiedAction", "jobCreate", "fileWrite",
        )) {
            expectInvalid {
                DikcizSequence.parse(
                    JSONObject().put(
                        "steps",
                        JSONArray().put(JSONObject().put("type", type)),
                    ),
                )
            }
        }
    }

    @Test
    fun sequenceBoundsStepsAndDelays() {
        expectInvalid { DikcizSequence.parse(JSONObject()) }
        expectInvalid {
            DikcizSequence.parse(JSONObject().put("steps", JSONArray()))
        }
        val tooMany = JSONArray()
        repeat(DikcizSequence.MAX_STEPS + 1) {
            tooMany.put(JSONObject().put("type", "selectPage"))
        }
        expectInvalid {
            DikcizSequence.parse(JSONObject().put("steps", tooMany))
        }
        expectInvalid {
            DikcizSequence.parse(
                JSONObject().put(
                    "steps",
                    JSONArray().put(
                        JSONObject().put("type", "selectPage")
                            .put("delayMs", DikcizSequence.MAX_DELAY_MILLISECONDS + 1),
                    ),
                ),
            )
        }
        // Total delay cap: 7 x 10000 > 60000.
        val slow = JSONArray()
        repeat(7) {
            slow.put(
                JSONObject().put("type", "selectPage").put("delayMs", 10_000),
            )
        }
        expectInvalid {
            DikcizSequence.parse(JSONObject().put("steps", slow))
        }
        expectInvalid {
            DikcizSequence.parse(
                JSONObject().put(
                    "steps",
                    JSONArray().put(
                        JSONObject().put("type", "selectPage")
                            .put("bogus", true),
                    ),
                ),
            )
        }
    }

    @Test
    fun sequenceAppActionLimitedToLaunchAndInfo() {
        expectInvalid {
            DikcizSequence.parse(
                JSONObject().put(
                    "steps",
                    JSONArray().put(
                        JSONObject().put("type", "appAction").put(
                            "request",
                            JSONObject().put("action", "uninstall"),
                        ),
                    ),
                ),
            )
        }
    }

    @Test
    fun sequenceToolIsCataloguedWithAckArgument() {
        val tools = DikcizMcpControlPlane.toolCatalogue(includePermissions = false)
            .getJSONArray("tools")
        var sequence: JSONObject? = null
        var selectPage: JSONObject? = null
        for (index in 0 until tools.length()) {
            when (tools.getJSONObject(index).getString("name")) {
                "frecency_sequence" -> sequence = tools.getJSONObject(index)
                "frecency_select_page" -> selectPage = tools.getJSONObject(index)
            }
        }
        assertTrue(sequence != null)
        assertEquals(
            DikcizSequence.TYPE,
            DikcizMcpControlPlane.TOOL_COMMANDS["frecency_sequence"],
        )
        val properties = selectPage!!.getJSONObject("inputSchema")
            .getJSONObject("properties")
        assertTrue(properties.has(DikcizSlimAck.KEY_ACK))
    }

    @Test
    fun verifyStepParsesAndValidates() {
        val steps = DikcizSequence.parse(
            JSONObject().put("steps", JSONArray()
                .put(JSONObject().put("type", "accessibilityGlobalAction")
                    .put("request", JSONObject().put("action", "home")))
                .put(JSONObject().put("type", "verify")
                    .put("request", JSONObject()
                        .put("expectPackage", "eu.psyb0t.dikciz.launcher")
                        .put("expectScreen", "home")
                        .put("timeoutMs", 5000)))),
        )
        assertEquals(2, steps.size)
        assertEquals("verify", steps[1].type)
        // No expectation, unknown field, bad timeout all rejected.
        for (bad in listOf(
            JSONObject(),
            JSONObject().put("expectPackage", "x").put("bogus", 1),
            JSONObject().put("expectPackage", "x").put("timeoutMs", 99999),
            JSONObject().put("expectPackage", "x").put("timeoutMs", "soon"),
            JSONObject().put("expectPackage", "x")
                .put("captureScreenshot", "yes"),
        )) {
            expectInvalid {
                DikcizSequence.parse(JSONObject().put("steps", JSONArray()
                    .put(JSONObject().put("type", "verify")
                        .put("request", bad))))
            }
        }
    }

    @Test
    fun verifyEvaluationReportsExpectedVsActual() {
        val request = JSONObject()
            .put("expectPackage", "eu.psyb0t.dikciz.launcher")
            .put("expectPageId", "home")
        val mismatch = DikcizSequence.evaluateVerify(
            request,
            DikcizSequence.Observation(
                "com.android.systemui", "home", "home",
            ),
        )
        assertFalse(mismatch.getBoolean("holds"))
        assertEquals(
            "eu.psyb0t.dikciz.launcher",
            mismatch.getJSONObject("expected").getString("expectPackage"),
        )
        assertEquals(
            "com.android.systemui",
            mismatch.getJSONObject("actual").getString("foregroundPackage"),
        )
        val match = DikcizSequence.evaluateVerify(
            request,
            DikcizSequence.Observation(
                "eu.psyb0t.dikciz.launcher", "home", "home",
            ),
        )
        assertTrue(match.getBoolean("holds"))
        // Unavailable foreground (null) never satisfies expectPackage.
        val unknown = DikcizSequence.evaluateVerify(
            request, DikcizSequence.Observation(null, null, null),
        )
        assertFalse(unknown.getBoolean("holds"))
    }

    @Test
    fun captureSummaryCapsNodesAndBytes() {
        val nodes = JSONArray()
        repeat(200) { i ->
            nodes.put(JSONObject()
                .put("text", "label-$i-" + "x".repeat(200))
                .put("className", "android.widget.TextView")
                .put("clickable", i % 2 == 0)
                .put("visibleToUser", true))
        }
        nodes.put(JSONObject().put("text", "hidden")
            .put("visibleToUser", false))
        val snapshot = JSONObject()
            .put("packageName", "com.example.app")
            .put("nodeCount", 201)
            .put("nodes", nodes)
        val capture = DikcizSequence.captureSummary(snapshot)
        assertEquals("com.example.app", capture.getString("packageName"))
        assertEquals(201, capture.getInt("nodeCount"))
        val texts = capture.getJSONArray("visibleTexts")
        assertTrue(texts.length() <= DikcizSequence.MAX_CAPTURE_NODES)
        assertTrue(
            capture.toString().toByteArray(Charsets.UTF_8).size <=
                DikcizSequence.MAX_CAPTURE_BYTES + 512,
        )
        assertTrue(capture.getBoolean("truncated"))
        for (i in 0 until texts.length()) {
            assertTrue(
                texts.getJSONObject(i).getString("text").length <=
                    DikcizSequence.MAX_CAPTURE_TEXT_CHARS,
            )
        }
    }
}
