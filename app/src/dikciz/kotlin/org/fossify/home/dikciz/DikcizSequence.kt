package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject

/**
 * Phone-side sequence execution (0.59 speed tranche): one MCP round
 * trip carries a choreographed list of steps; the phone executes them
 * locally with per-step delays and returns one compact result. This
 * exists because per-call latency on a slow path (DERP + roaming
 * breakout) was measured at ~3.5s, making interactive multi-step
 * automation unusable step-by-step.
 *
 * Safety mirrors verifiedAction: inner steps are an allowlist, each
 * step is dispatched through the full actor pipeline under the
 * originating actor (grant + policy + phone-only gates), all steps
 * are pre-checked before the first executes, and excluded by
 * construction are shell, config replace, token admin, intent,
 * jobs and nested sequence/verifiedAction.
 */
internal object DikcizSequence {
    const val TYPE = "sequence"
    const val MAX_STEPS = 64
    const val MAX_DELAY_MILLISECONDS = 10_000
    const val MAX_TOTAL_DELAY_MILLISECONDS = 60_000
    const val VERIFY_TYPE = "verify"
    const val MAX_VERIFY_TIMEOUT_MILLISECONDS = 30_000
    const val DEFAULT_VERIFY_TIMEOUT_MILLISECONDS = 3_000
    const val MAX_CAPTURE_NODES = 40
    const val MAX_CAPTURE_BYTES = 8_192
    const val MAX_CAPTURE_TEXT_CHARS = 120

    val INNER_TYPES = setOf(
        "selectPage", "tap", "longPress", "setText", "scrollBy",
        "scrollTo", "launchApp", "appAction", "pageManage",
        "widgetManage", "addWidget", "gridSet", "widgetMove",
        "widgetResize", "themeApply", "layoutApply",
        "accessibilityAction", "accessibilityGlobalAction",
        "accessibilityGesture", "notificationManage",
    )

    data class Step(
        val type: String,
        val request: JSONObject,
        val delayMilliseconds: Int,
    )

    private fun invalid(message: String): Nothing =
        throw DikcizAutomationRequestException("validation_failed", message)

    fun parse(request: JSONObject): List<Step> {
        val steps = request.optJSONArray("steps")
            ?: invalid("steps array is required")
        if (steps.length() !in 1..MAX_STEPS) {
            invalid("steps must contain 1..$MAX_STEPS entries")
        }
        var totalDelay = 0
        return (0 until steps.length()).map { index ->
            val step = steps.optJSONObject(index)
                ?: invalid("step $index must be an object")
            val unknown = step.keys().asSequence()
                .filter { it !in setOf("type", "request", "delayMs") }
                .toList()
            if (unknown.isNotEmpty()) {
                invalid("step $index has unknown fields: $unknown")
            }
            val type = step.optString("type")
            if (type !in INNER_TYPES && type != VERIFY_TYPE) {
                invalid("step $index type is not allowlisted for sequence")
            }
            val inner = step.optJSONObject("request") ?: JSONObject()
            if (type == VERIFY_TYPE) validateVerify(index, inner)
            if (type == "appAction" &&
                inner.optString("action") !in setOf("launch", "appInfo")
            ) {
                invalid("sequence appAction is limited to launch and appInfo")
            }
            val delay = if (step.has("delayMs")) {
                if (step.opt("delayMs") !is Number) {
                    invalid("step $index delayMs must be a number")
                }
                step.optInt("delayMs")
            } else {
                0
            }
            if (delay !in 0..MAX_DELAY_MILLISECONDS) {
                invalid("step $index delayMs must be 0..$MAX_DELAY_MILLISECONDS")
            }
            totalDelay += delay
            if (totalDelay > MAX_TOTAL_DELAY_MILLISECONDS) {
                invalid("total delayMs exceeds $MAX_TOTAL_DELAY_MILLISECONDS")
            }
            Step(type, inner, delay)
        }
    }

    /**
     * Verify step (0.60 closed loop): poll actual foreground/screen/
     * page until every stated expectation matches or timeout. At
     * least one expectation is required; unknown fields rejected.
     * captureScreenshot is accepted for forward compatibility but
     * screenshot capture is launcher-activity-only in this build, so
     * failure results report it unavailable with the tree summary.
     */
    fun validateVerify(index: Int, request: JSONObject) {
        val allowed = setOf(
            "expectPackage", "expectScreen", "expectPageId",
            "timeoutMs", "captureScreenshot",
        )
        val unknown = request.keys().asSequence()
            .filter { it !in allowed }.toList()
        if (unknown.isNotEmpty()) {
            invalid("step $index verify has unknown fields: $unknown")
        }
        val expectations = listOf(
            "expectPackage", "expectScreen", "expectPageId",
        ).filter { request.optString(it).isNotEmpty() }
        if (expectations.isEmpty()) {
            invalid(
                "step $index verify needs expectPackage, " +
                    "expectScreen or expectPageId",
            )
        }
        for (key in expectations) {
            if (request.optString(key).length > 256) {
                invalid("step $index verify $key is too long")
            }
        }
        if (request.has("timeoutMs")) {
            if (request.opt("timeoutMs") !is Number) {
                invalid("step $index verify timeoutMs must be a number")
            }
            if (request.optInt("timeoutMs") !in
                0..MAX_VERIFY_TIMEOUT_MILLISECONDS
            ) {
                invalid(
                    "step $index verify timeoutMs must be " +
                        "0..$MAX_VERIFY_TIMEOUT_MILLISECONDS",
                )
            }
        }
        if (request.has("captureScreenshot") &&
            request.opt("captureScreenshot") !is Boolean
        ) {
            invalid("step $index verify captureScreenshot must be boolean")
        }
    }

    data class Observation(
        val foregroundPackage: String?,
        val screen: String?,
        val pageId: String?,
    )

    /** Expected-vs-actual JSON; holds only if all expectations match. */
    fun evaluateVerify(request: JSONObject, observed: Observation): JSONObject {
        val expected = JSONObject()
        val actual = JSONObject()
            .put("foregroundPackage",
                observed.foregroundPackage ?: JSONObject.NULL)
            .put("screen", observed.screen ?: JSONObject.NULL)
            .put("pageId", observed.pageId ?: JSONObject.NULL)
        var holds = true
        fun check(key: String, value: String?) {
            val want = request.optString(key)
            if (want.isEmpty()) return
            expected.put(key, want)
            if (want != value) holds = false
        }
        check("expectPackage", observed.foregroundPackage)
        check("expectScreen", observed.screen)
        check("expectPageId", observed.pageId)
        return JSONObject()
            .put("holds", holds)
            .put("expected", expected)
            .put("actual", actual)
    }

    /**
     * Compact failure capture from an accessibility snapshot:
     * package, node count, visible texts/descriptions, capped at
     * MAX_CAPTURE_NODES entries and MAX_CAPTURE_BYTES serialized.
     * Failure-only; never attached on success (privacy + bytes).
     */
    fun captureSummary(snapshot: JSONObject): JSONObject {
        val nodes = snapshot.optJSONArray("nodes") ?: JSONArray()
        val texts = JSONArray()
        var index = 0
        while (index < nodes.length() && texts.length() < MAX_CAPTURE_NODES) {
            val node = nodes.optJSONObject(index)
            index++
            if (node == null || !node.optBoolean("visibleToUser", true)) {
                continue
            }
            val label = node.optString("text")
                .ifEmpty { node.optString("contentDescription") }
            if (label.isEmpty()) continue
            texts.put(
                JSONObject()
                    .put("text", label.take(MAX_CAPTURE_TEXT_CHARS))
                    .put("className", node.optString("className"))
                    .put("clickable", node.optBoolean("clickable")),
            )
            val probe = JSONObject()
                .put("packageName", snapshot.optString("packageName"))
                .put("nodeCount", snapshot.optInt("nodeCount", nodes.length()))
                .put("visibleTexts", texts)
            if (probe.toString().toByteArray(Charsets.UTF_8).size >
                MAX_CAPTURE_BYTES
            ) {
                texts.remove(texts.length() - 1)
                break
            }
        }
        return JSONObject()
            .put("packageName", snapshot.optString("packageName"))
            .put("nodeCount", snapshot.optInt("nodeCount", nodes.length()))
            .put("visibleTexts", texts)
            .put("truncated", texts.length() < nodes.length())
    }

    fun validate(request: JSONObject) {
        parse(request)
        if (request.has("continueOnError") &&
            request.opt("continueOnError") !is Boolean
        ) {
            invalid("continueOnError must be a boolean")
        }
    }
}
