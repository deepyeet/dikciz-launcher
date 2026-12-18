package org.fossify.home.dikciz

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
            if (type !in INNER_TYPES) {
                invalid("step $index type is not allowlisted for sequence")
            }
            val inner = step.optJSONObject("request") ?: JSONObject()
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

    fun validate(request: JSONObject) {
        parse(request)
        if (request.has("continueOnError") &&
            request.opt("continueOnError") !is Boolean
        ) {
            invalid("continueOnError must be a boolean")
        }
    }
}
