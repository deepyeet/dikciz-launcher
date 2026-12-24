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
    const val WAIT_FOR_TYPE = "waitFor"
    const val FIND_ACT_TYPE = "findAct"
    const val KEY_FAILURE_SNAPSHOT = "failureSnapshot"
    val FAILURE_SNAPSHOT_VALUES = setOf("full", "compact")
    /** Step types that check state (PA5 checkpoints). */
    val CHECKPOINT_TYPES = setOf(VERIFY_TYPE, WAIT_FOR_TYPE, FIND_ACT_TYPE)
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
            if (type !in INNER_TYPES && type !in CHECKPOINT_TYPES) {
                invalid("step $index type is not allowlisted for sequence")
            }
            val inner = step.optJSONObject("request") ?: JSONObject()
            if (type == VERIFY_TYPE || type == WAIT_FOR_TYPE) validateVerify(index, inner)
            if (type == FIND_ACT_TYPE) {
                // Same parser as the tool; launcher package is
                // in the refused set, so no host lookup needed.
                DikcizFindActRequest.parse(inner, null)
            }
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
    val VERIFY_STRING_KEYS = listOf(
        "expectPackage", "expectScreen", "expectPageId",
        "expectText", "expectTextAbsent", "expectContentDescription",
        "expectViewId", "expectWindowClass",
    )
    val VERIFY_BOOL_KEYS = listOf("expectShadeOpen", "expectKeyboardVisible")

    fun validateVerify(index: Int, request: JSONObject) {
        val allowed = (VERIFY_STRING_KEYS + VERIFY_BOOL_KEYS +
            listOf("expectNodeCountAtLeast", "timeoutMs",
                "captureScreenshot")).toSet()
        val unknown = request.keys().asSequence()
            .filter { it !in allowed }.toList()
        if (unknown.isNotEmpty()) {
            invalid("step $index verify has unknown fields: $unknown")
        }
        var expectations = 0
        for (key in VERIFY_STRING_KEYS) {
            if (!request.has(key)) continue
            val value = request.opt(key)
            if (value !is String || value.isEmpty() || value.length > 256) {
                invalid("step $index verify $key must be a nonempty string <=256 chars")
            }
            expectations++
        }
        for (key in VERIFY_BOOL_KEYS) {
            if (!request.has(key)) continue
            if (request.opt(key) !is Boolean) {
                invalid("step $index verify $key must be boolean")
            }
            expectations++
        }
        if (request.has("expectNodeCountAtLeast")) {
            if (request.opt("expectNodeCountAtLeast") !is Number ||
                request.optInt("expectNodeCountAtLeast") !in 0..100_000
            ) {
                invalid("step $index verify expectNodeCountAtLeast must be 0..100000")
            }
            expectations++
        }
        if (expectations == 0) {
            invalid("step $index verify needs at least one expectation")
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
        /** Accessibility snapshot JSON, null when unavailable. */
        val snapshot: JSONObject? = null,
        /** Window list JSON, null when unavailable. */
        val windows: JSONArray? = null,
    )

    /**
     * Expected-vs-actual JSON; holds only if all expectations match.
     * Tree predicates read visible nodes from the snapshot; window
     * predicates read the window list. Unavailable evidence (null
     * snapshot/windows, filtered/truncated tree for absence) never
     * passes: actual reports "unavailable" and holds=false.
     */
    fun evaluateVerify(request: JSONObject, observed: Observation): JSONObject {
        val expected = JSONObject()
        val nodes = observed.snapshot?.optJSONArray("nodes")
        val visible = mutableListOf<JSONObject>()
        if (nodes != null) {
            for (i in 0 until nodes.length()) {
                val node = nodes.optJSONObject(i) ?: continue
                if (node.optBoolean("visibleToUser", true)) visible.add(node)
            }
        }
        fun nodeField(key: String): List<String> =
            visible.mapNotNull { it.optString(key).ifEmpty { null } }
        val shade = shadeOpen(observed.windows, observed.snapshot)
        val keyboard = keyboardVisible(observed.windows)
        val actual = JSONObject()
            .put("foregroundPackage",
                observed.foregroundPackage ?: JSONObject.NULL)
            .put("screen", observed.screen ?: JSONObject.NULL)
            .put("pageId", observed.pageId ?: JSONObject.NULL)
            .put("nodeCount",
                observed.snapshot?.optInt("nodeCount", visible.size)
                    ?: JSONObject.NULL)
            .put("shadeOpen", shade ?: JSONObject.NULL)
            .put("keyboardVisible", keyboard ?: JSONObject.NULL)
            .put("treeAvailable", nodes != null)
            .put("windowsAvailable", observed.windows != null)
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
        fun substring(key: String, values: List<String>, present: Boolean) {
            val want = request.optString(key)
            if (want.isEmpty()) return
            expected.put(key, want)
            if (nodes == null) { holds = false; return }
            val found = values.any { it.contains(want, ignoreCase = true) }
            // Absence is unprovable from a filtered/truncated tree.
            val incomplete = observed.snapshot?.optBoolean("filtered") == true ||
                observed.snapshot?.optBoolean("truncated") == true
            if (present && !found) holds = false
            if (!present && (found || incomplete)) holds = false
        }
        substring("expectText", nodeField("text"), present = true)
        substring("expectTextAbsent", nodeField("text"), present = false)
        substring("expectContentDescription",
            nodeField("contentDescription"), present = true)
        substring("expectViewId", nodeField("viewIdResourceName"),
            present = true)
        // Window class: root node class or any window root class.
        val wantClass = request.optString("expectWindowClass")
        if (wantClass.isNotEmpty()) {
            expected.put("expectWindowClass", wantClass)
            val classes = nodeField("className") +
                windowField(observed.windows, "rootClassName") +
                windowField(observed.windows, "title")
            if ((nodes == null && observed.windows == null) ||
                classes.none { it.contains(wantClass, ignoreCase = true) }
            ) holds = false
        }
        if (request.has("expectNodeCountAtLeast")) {
            val want = request.optInt("expectNodeCountAtLeast")
            expected.put("expectNodeCountAtLeast", want)
            val count = observed.snapshot?.optInt("nodeCount", visible.size)
            if (count == null || count < want) holds = false
        }
        fun boolCheck(key: String, value: Boolean?) {
            if (!request.has(key)) return
            val want = request.optBoolean(key)
            expected.put(key, want)
            if (value == null || value != want) holds = false
        }
        boolCheck("expectShadeOpen", shade)
        boolCheck("expectKeyboardVisible", keyboard)
        return JSONObject()
            .put("holds", holds)
            .put("expected", expected)
            .put("actual", actual)
    }

    private fun windowField(windows: JSONArray?, key: String): List<String> {
        if (windows == null) return emptyList()
        return (0 until windows.length()).mapNotNull {
            windows.optJSONObject(it)?.optString(key)?.ifEmpty { null }
        }
    }

    /**
     * Shade open iff a SystemUI window looks like the shade: title
     * naming notification/quick settings, or a tall SystemUI system
     * window. Null when windows unavailable (never a false pass).
     */
    fun shadeOpen(
        windows: JSONArray?,
        snapshot: JSONObject? = null,
    ): Boolean? {
        // Live Pixel capture (0.63 acceptance): shade root is
        // SystemUI scene_window_root containing
        // notification_stack_scroller, full-screen bounds, window
        // title empty and type not reliably "system". Tree shape is
        // the strongest signal; window shape is fallback.
        if (snapshot != null &&
            snapshot.optString("packageName") == "com.android.systemui"
        ) {
            val nodes = snapshot.optJSONArray("nodes")
            if (nodes != null) {
                for (i in 0 until nodes.length()) {
                    val id = nodes.optJSONObject(i)
                        ?.optString("viewIdResourceName").orEmpty()
                    if ("notification_stack_scroller" in id ||
                        "scene_window_root" in id ||
                        "qs_panel" in id || "quick_settings" in id
                    ) return true
                }
            }
        }
        if (windows == null) return if (snapshot == null) null else false
        for (i in 0 until windows.length()) {
            val w = windows.optJSONObject(i) ?: continue
            if (w.optString("packageName") != "com.android.systemui") continue
            val title = w.optString("title").lowercase()
            if ("notification" in title || "quick settings" in title ||
                "shade" in title
            ) return true
            val bounds = w.optJSONObject("bounds")
            val height = (bounds?.optInt("bottom", 0) ?: 0) -
                (bounds?.optInt("top", 0) ?: 0)
            val width = (bounds?.optInt("right", 0) ?: 0) -
                (bounds?.optInt("left", 0) ?: 0)
            // Full-screen SystemUI window that is active/focused is
            // the shade on Pixel; status bar is short, nav bar narrow.
            if (height > 800 && width > 400 &&
                (w.optBoolean("active") || w.optBoolean("focused") ||
                    w.optString("type") == "system")
            ) return true
        }
        return false
    }

    fun keyboardVisible(windows: JSONArray?): Boolean? {
        if (windows == null) return null
        for (i in 0 until windows.length()) {
            val w = windows.optJSONObject(i) ?: continue
            if (w.optString("type") == "inputMethod") return true
        }
        return false
    }

    /**
     * Compact failure capture from an accessibility snapshot:
     * package, node count, visible texts/descriptions, capped at
     * MAX_CAPTURE_NODES entries and MAX_CAPTURE_BYTES serialized.
     * Failure-only; never attached on success (privacy + bytes).
     */
    fun captureSummary(snapshot: JSONObject, windows: JSONArray? = null): JSONObject {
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
        val windowList = JSONArray()
        if (windows != null) {
            for (i in 0 until minOf(windows.length(), 12)) {
                val w = windows.optJSONObject(i) ?: continue
                windowList.put(JSONObject()
                    .put("packageName", w.optString("packageName"))
                    .put("type", w.optString("type"))
                    .put("title", w.optString("title").take(80))
                    .put("rootClassName", w.optString("rootClassName"))
                    .put("bounds", w.optJSONObject("bounds") ?: JSONObject())
                    .put("focused", w.optBoolean("focused"))
                    .put("active", w.optBoolean("active")))
            }
        }
        return JSONObject()
            .put("packageName", snapshot.optString("packageName"))
            .put("nodeCount", snapshot.optInt("nodeCount", nodes.length()))
            .put("visibleTexts", texts)
            .put("windows", windowList)
            .put("shadeOpen", shadeOpen(windows, snapshot) ?: JSONObject.NULL)
            .put("keyboardVisible",
                keyboardVisible(windows) ?: JSONObject.NULL)
            .put("truncated", texts.length() < nodes.length())
    }

    fun validate(request: JSONObject) {
        parse(request)
        if (request.has("continueOnError") &&
            request.opt("continueOnError") !is Boolean
        ) {
            invalid("continueOnError must be a boolean")
        }
        if (request.has(KEY_FAILURE_SNAPSHOT) &&
            request.opt(KEY_FAILURE_SNAPSHOT) !in FAILURE_SNAPSHOT_VALUES
        ) {
            invalid("failureSnapshot must be full or compact")
        }
    }

    fun failureSnapshot(request: JSONObject): String =
        request.optString(KEY_FAILURE_SNAPSHOT).ifEmpty { "full" }

    /**
     * PA5 result accounting over executed step outcomes:
     * checkpoints = executed verify/waitFor/findAct steps;
     * lastActionVerified = true when a check passed after the
     * last action, or the last action was a verified findAct;
     * null when no action executed (field absent).
     */
    data class StepOutcome(
        val type: String,
        val ok: Boolean,
        val findActVerified: Boolean = false,
    )

    fun checkpoints(outcomes: List<StepOutcome>): Int =
        outcomes.count { it.type in CHECKPOINT_TYPES }

    fun lastActionVerified(outcomes: List<StepOutcome>): Boolean? {
        val lastAction = outcomes.indexOfLast {
            it.type in INNER_TYPES || it.type == FIND_ACT_TYPE
        }
        if (lastAction < 0) return null
        if (outcomes[lastAction].findActVerified) return true
        return outcomes.drop(lastAction + 1).any {
            it.type in CHECKPOINT_TYPES && it.ok
        }
    }

    /**
     * F6: the real sequence executor, extracted so tests count
     * dispatched actions for every find-and-act status.
     * Production hooks dispatch through the full actor pipeline;
     * precheck runs for every step before the first executes, so
     * a missing right in step 3 means step 1 never runs. Only a
     * verified findAct lets later steps run, continueOnError
     * notwithstanding.
     */
    /** Production/test hooks for [execute]. */
    data class Hooks(
        val newExecutionId: () -> String,
        val precheck: (Step, String) -> Unit,
        val dispatch: (Step, String) -> JSONObject,
        val verify: (Step) -> JSONObject,
        val capture: (Step, Boolean) -> JSONObject,
        val foregroundPackage: () -> String?,
        val requireCurrent: () -> Unit,
        val clock: () -> Long,
        val sleep: (Long) -> Unit,
        val timeoutCode: String,
    )

    fun execute(
        steps: List<Step>,
        continueOnError: Boolean,
        failureSnapshotMode: String,
        hooks: Hooks,
    ): JSONObject {
        val newExecutionId = hooks.newExecutionId
        val precheck = hooks.precheck
        val dispatch = hooks.dispatch
        val verify = hooks.verify
        val capture = hooks.capture
        val foregroundPackage = hooks.foregroundPackage
        val requireCurrent = hooks.requireCurrent
        val clock = hooks.clock
        val sleep = hooks.sleep
        val timeoutCode = hooks.timeoutCode
        val executionIds = steps.map { step ->
            val id = newExecutionId()
            precheck(step, id)
            id
        }
        require(failureSnapshotMode in FAILURE_SNAPSHOT_VALUES)
        val startedAt = clock()
        val results = JSONArray()
        val outcomes = mutableListOf<StepOutcome>()
        var completed = 0
        var failedIndex = -1
        for ((index, step) in steps.withIndex()) {
            if (step.delayMilliseconds > 0) {
                try {
                    sleep(step.delayMilliseconds.toLong())
                } catch (exception: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw DikcizAutomationRequestException(
                        timeoutCode, "Sequence was interrupted",
                        cause = exception,
                    )
                }
            }
            requireCurrent()
            val stepStarted = clock()
            if (step.type == VERIFY_TYPE || step.type == WAIT_FOR_TYPE) {
                val outcome = verify(step)
                val holds = outcome.getBoolean("holds")
                val entry = JSONObject()
                    .put("index", index)
                    .put("type", step.type)
                    .put("ok", holds)
                    .put("elapsedMilliseconds", clock() - stepStarted)
                    .put("expected", outcome.getJSONObject("expected"))
                    .put("actual", outcome.getJSONObject("actual"))
                    .put("checks", outcome.getInt("checks"))
                if (!holds) {
                    entry.put("error", "verify_mismatch")
                    entry.put("capture", capture(
                        step,
                        step.request.optBoolean("captureScreenshot"),
                    ))
                    if (failedIndex < 0) failedIndex = index
                } else {
                    completed++
                }
                outcomes += StepOutcome(step.type, holds)
                results.put(entry)
                if (!holds && !continueOnError) break
                continue
            }
            try {
                val result = dispatch(step, executionIds[index])
                val ack = DikcizSlimAck.slim(result)
                    .put("foregroundPackage",
                        foregroundPackage() ?: JSONObject.NULL)
                val findActVerified = step.type == FIND_ACT_TYPE &&
                    result.optString("status") == "verified"
                val stepOk = step.type != FIND_ACT_TYPE ||
                    findActVerified
                val entry = JSONObject()
                    .put("index", index)
                    .put("type", step.type)
                    .put("ok", stepOk)
                    .put("elapsedMilliseconds", clock() - stepStarted)
                    .put("ack", ack)
                if (step.type == FIND_ACT_TYPE) {
                    entry.put("findAct", result)
                    if (!stepOk) {
                        entry.put(
                            "error",
                            "find_act_" + result.optString("status"),
                        )
                        entry.put("capture", capture(step, false))
                        if (failedIndex < 0) failedIndex = index
                    }
                }
                outcomes += StepOutcome(
                    step.type, stepOk, findActVerified,
                )
                results.put(entry)
                if (stepOk) {
                    completed++
                } else {
                    break
                }
            } catch (exception: DikcizAutomationRequestException) {
                results.put(
                    JSONObject()
                        .put("index", index)
                        .put("type", step.type)
                        .put("ok", false)
                        .put("error", exception.code)
                        .put("message", exception.message.orEmpty())
                        .put("foregroundPackage",
                            foregroundPackage() ?: JSONObject.NULL)
                        .put("capture", capture(step, false))
                        .put("elapsedMilliseconds", clock() - stepStarted),
                )
                outcomes += StepOutcome(step.type, false)
                if (failedIndex < 0) failedIndex = index
                if (!continueOnError || step.type == FIND_ACT_TYPE) {
                    break
                }
            }
        }
        val result = JSONObject()
            .put("ok", failedIndex < 0)
            .put("steps", steps.size)
            .put("completed", completed)
            .put("failedIndex", failedIndex)
            .put("elapsedMilliseconds", clock() - startedAt)
            .put("checkpoints", checkpoints(outcomes))
            .put("results", results)
        lastActionVerified(outcomes)?.let { verified ->
            result.put("lastActionVerified", verified)
        }
        if (failedIndex >= 0) {
            val failed = results.optJSONObject(failedIndex)
            failed?.optJSONObject("capture")?.let {
                result.put("capture", it)
            }
        }
        return result
    }
}
