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

    private fun snapshotOf(vararg nodes: JSONObject): JSONObject =
        JSONObject().put("packageName", "com.example.app")
            .put("nodeCount", nodes.size)
            .put("nodes", JSONArray().apply { nodes.forEach { put(it) } })

    private fun node(
        text: String = "", desc: String = "", viewId: String = "",
        className: String = "android.widget.TextView",
        visible: Boolean = true,
    ): JSONObject = JSONObject().put("text", text)
        .put("contentDescription", desc)
        .put("viewIdResourceName", viewId)
        .put("className", className)
        .put("visibleToUser", visible)

    @Test
    fun verifyPredicatesParseAndValidate() {
        val steps = DikcizSequence.parse(JSONObject().put("steps", JSONArray()
            .put(JSONObject().put("type", "waitFor").put("request", JSONObject()
                .put("expectText", "Wi-Fi")
                .put("expectShadeOpen", true)
                .put("timeoutMs", 5000)))
            .put(JSONObject().put("type", "verify").put("request", JSONObject()
                .put("expectViewId", "com.example:id/title")
                .put("expectNodeCountAtLeast", 3)))))
        assertEquals(2, steps.size)
        for (bad in listOf(
            JSONObject().put("expectText", ""),
            JSONObject().put("expectText", 42),
            JSONObject().put("expectShadeOpen", "yes"),
            JSONObject().put("expectNodeCountAtLeast", -1),
            JSONObject().put("expectText", "x").put("bogus", true),
            JSONObject().put("timeoutMs", 1000),
        )) {
            expectInvalid {
                DikcizSequence.parse(JSONObject().put("steps", JSONArray()
                    .put(JSONObject().put("type", "verify")
                        .put("request", bad))))
            }
        }
    }

    @Test
    fun verifyTextViewIdAndWindowClassPredicates() {
        val snapshot = snapshotOf(
            node(text = "Allow notifications?"),
            node(desc = "Dismiss", viewId = "android:id/button2",
                className = "android.widget.Button"),
            node(text = "hidden secret", visible = false),
        )
        val obs = DikcizSequence.Observation(
            "com.example.app", null, null, snapshot, JSONArray(),
        )
        assertTrue(DikcizSequence.evaluateVerify(
            JSONObject().put("expectText", "allow NOTIF"), obs,
        ).getBoolean("holds"))
        assertTrue(DikcizSequence.evaluateVerify(
            JSONObject().put("expectContentDescription", "dismiss"), obs,
        ).getBoolean("holds"))
        assertTrue(DikcizSequence.evaluateVerify(
            JSONObject().put("expectViewId", "button2"), obs,
        ).getBoolean("holds"))
        assertTrue(DikcizSequence.evaluateVerify(
            JSONObject().put("expectWindowClass", "Button"), obs,
        ).getBoolean("holds"))
        assertTrue(DikcizSequence.evaluateVerify(
            JSONObject().put("expectNodeCountAtLeast", 3), obs,
        ).getBoolean("holds"))
        // Invisible text does not satisfy expectText, and its
        // absence from visible nodes satisfies expectTextAbsent.
        assertFalse(DikcizSequence.evaluateVerify(
            JSONObject().put("expectText", "hidden secret"), obs,
        ).getBoolean("holds"))
        assertTrue(DikcizSequence.evaluateVerify(
            JSONObject().put("expectTextAbsent", "hidden secret"), obs,
        ).getBoolean("holds"))
        val mismatch = DikcizSequence.evaluateVerify(
            JSONObject().put("expectText", "Allow").put("expectTextAbsent", "Allow"),
            obs,
        )
        assertFalse(mismatch.getBoolean("holds"))
        assertEquals(3, mismatch.getJSONObject("actual").getInt("nodeCount"))
    }

    @Test
    fun verifyAbsenceUnprovableWhenFilteredAndUnavailableNeverPasses() {
        val filtered = snapshotOf(node(text = "hello"))
            .put("filtered", true)
        val obs = DikcizSequence.Observation(
            "com.example.app", null, null, filtered, null,
        )
        assertFalse(DikcizSequence.evaluateVerify(
            JSONObject().put("expectTextAbsent", "secret"), obs,
        ).getBoolean("holds"))
        val none = DikcizSequence.Observation(null, null, null, null, null)
        for (req in listOf(
            JSONObject().put("expectText", "x"),
            JSONObject().put("expectShadeOpen", false),
            JSONObject().put("expectKeyboardVisible", false),
            JSONObject().put("expectNodeCountAtLeast", 0),
        )) {
            assertFalse(
                DikcizSequence.evaluateVerify(req, none).getBoolean("holds"),
            )
        }
    }

    @Test
    fun verifyShadeAndKeyboardFromWindows() {
        val shade = JSONArray().put(JSONObject()
            .put("packageName", "com.android.systemui")
            .put("type", "system").put("title", "Notification shade")
            .put("bounds", JSONObject().put("top", 0).put("bottom", 2400)))
        val keyboard = JSONArray().put(JSONObject()
            .put("packageName", "com.google.android.inputmethod.latin")
            .put("type", "inputMethod").put("title", ""))
        val plain = JSONArray().put(JSONObject()
            .put("packageName", "com.example.app")
            .put("type", "application").put("title", "Main"))
        assertEquals(true, DikcizSequence.shadeOpen(shade))
        assertEquals(false, DikcizSequence.shadeOpen(plain))
        assertEquals(null, DikcizSequence.shadeOpen(null))
        assertEquals(true, DikcizSequence.keyboardVisible(keyboard))
        assertEquals(false, DikcizSequence.keyboardVisible(plain))
        val obs = DikcizSequence.Observation(
            "com.android.systemui", null, null,
            snapshotOf(node(text = "Wi-Fi")), shade,
        )
        assertTrue(DikcizSequence.evaluateVerify(
            JSONObject().put("expectShadeOpen", true)
                .put("expectText", "Wi-Fi"), obs,
        ).getBoolean("holds"))
    }

    @Test
    fun captureSummaryIncludesCappedWindows() {
        val windows = JSONArray()
        repeat(30) { i ->
            windows.put(JSONObject()
                .put("packageName", "com.example.$i")
                .put("type", "application").put("title", "t".repeat(200))
                .put("rootClassName", "android.widget.FrameLayout")
                .put("bounds", JSONObject().put("top", 0).put("bottom", 100))
                .put("focused", i == 0).put("active", i == 0))
        }
        val capture = DikcizSequence.captureSummary(
            snapshotOf(node(text = "hello")), windows,
        )
        assertEquals(12, capture.getJSONArray("windows").length())
        assertTrue(capture.getJSONArray("windows").getJSONObject(0)
            .getString("title").length <= 80)
        assertEquals(false, capture.getBoolean("shadeOpen"))
    }

    @Test
    fun shadeDetectionFromLivePixelShape() {
        // Captured live 0.63 acceptance: SystemUI shade root
        // scene_window_root + notification_stack_scroller, empty
        // window title, type not "system".
        val snapshot = JSONObject()
            .put("packageName", "com.android.systemui")
            .put("nodeCount", 126)
            .put("nodes", JSONArray()
                .put(JSONObject()
                    .put("className", "android.widget.FrameLayout")
                    .put("viewIdResourceName",
                        "com.android.systemui:id/scene_window_root")
                    .put("visibleToUser", true))
                .put(JSONObject()
                    .put("className", "android.widget.ScrollView")
                    .put("viewIdResourceName",
                        "com.android.systemui:id/notification_stack_scroller")
                    .put("visibleToUser", true)))
        val windows = JSONArray().put(JSONObject()
            .put("packageName", "com.android.systemui")
            .put("type", "application").put("title", "")
            .put("active", true).put("focused", true)
            .put("bounds", JSONObject().put("left", 0).put("top", 0)
                .put("right", 1080).put("bottom", 2400)))
        assertEquals(true, DikcizSequence.shadeOpen(windows, snapshot))
        assertEquals(true, DikcizSequence.shadeOpen(null, snapshot))
        assertEquals(true, DikcizSequence.shadeOpen(windows, null))
        val obs = DikcizSequence.Observation(
            "com.android.systemui", "home", "home", snapshot, windows)
        assertTrue(DikcizSequence.evaluateVerify(
            JSONObject().put("expectShadeOpen", true), obs,
        ).getBoolean("holds"))
        // Status bar alone is not shade.
        val statusBar = JSONArray().put(JSONObject()
            .put("packageName", "com.android.systemui")
            .put("type", "system").put("title", "")
            .put("active", false).put("focused", false)
            .put("bounds", JSONObject().put("left", 0).put("top", 0)
                .put("right", 1080).put("bottom", 120)))
        assertEquals(false, DikcizSequence.shadeOpen(statusBar, null))
    }
}
