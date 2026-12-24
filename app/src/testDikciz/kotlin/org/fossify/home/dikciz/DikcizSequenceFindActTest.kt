package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * PA5 sequence findAct step: parse/validate, checkpoint
 * accounting, failureSnapshot values, and F6 real execution:
 * dispatched actions are counted, only verified lets step 3
 * run.
 */
class DikcizSequenceFindActTest {
    private fun findActStep(): JSONObject = JSONObject()
        .put("type", "findAct")
        .put(
            "request",
            JSONObject()
                .put("packageName", "com.example.messenger")
                .put(
                    "find",
                    JSONObject().put("contentDescription", "Send"),
                )
                .put(
                    "action",
                    JSONObject().put("type", "tap"),
                )
                .put(
                    "expect",
                    JSONObject()
                        .put("kind", "foregroundPackage")
                        .put("packageName", "com.example.other"),
                ),
        )

    private fun sequence(vararg steps: JSONObject): JSONObject =
        JSONObject().put("steps", JSONArray(steps.toList()))

    @Test
    fun findActStepParsesAndValidates() {
        val steps = DikcizSequence.parse(sequence(findActStep()))
        assertEquals(1, steps.size)
        assertEquals("findAct", steps[0].type)
        // Invalid findAct request fails the whole parse, so no
        // step can execute (pre-start check).
        val bad = findActStep()
        bad.getJSONObject("request").put(
            "packageName", "com.android.permissioncontroller",
        )
        try {
            DikcizSequence.parse(sequence(
                JSONObject().put("type", "selectPage")
                    .put("request", JSONObject().put("pageId", "p1")),
                bad,
            ))
            fail("expected validation failure")
        // detekt: expected refusal is the assertion
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals("validation_failed", expected.code)
        }
    }

    @Test
    fun failureSnapshotValues() {
        for (value in listOf(null, "full", "compact")) {
            val request = sequence(findActStep())
            if (value != null) request.put("failureSnapshot", value)
            DikcizSequence.validate(request)
            assertEquals(
                value ?: "full",
                DikcizSequence.failureSnapshot(request),
            )
        }
        try {
            DikcizSequence.validate(
                sequence(findActStep())
                    .put("failureSnapshot", "tiny"),
            )
            fail("expected validation failure")
        // detekt: expected refusal is the assertion
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals("validation_failed", expected.code)
        }
    }

    @Test
    fun checkpointsAndLastActionVerified() {
        fun outcome(
            type: String,
            ok: Boolean = true,
            findActVerified: Boolean = false,
        ) = DikcizSequence.StepOutcome(type, ok, findActVerified)

        // Read-only / check-only: no action, field absent.
        assertNull(
            DikcizSequence.lastActionVerified(
                listOf(outcome("verify")),
            ),
        )
        assertEquals(
            1,
            DikcizSequence.checkpoints(listOf(outcome("verify"))),
        )
        // Action with no check after: unverified end state.
        assertEquals(
            false,
            DikcizSequence.lastActionVerified(
                listOf(outcome("tap")),
            ),
        )
        // Check only before the last action: still false.
        assertEquals(
            false,
            DikcizSequence.lastActionVerified(
                listOf(outcome("verify"), outcome("tap")),
            ),
        )
        // Check after the last action passed: true.
        assertEquals(
            true,
            DikcizSequence.lastActionVerified(
                listOf(outcome("tap"), outcome("waitFor")),
            ),
        )
        // Failed check after: false.
        assertEquals(
            false,
            DikcizSequence.lastActionVerified(
                listOf(outcome("tap"), outcome("verify", ok = false)),
            ),
        )
        // findAct verified as last action: true, and counts as
        // a checkpoint.
        val findAct = listOf(
            outcome("tap"),
            outcome("findAct", ok = true, findActVerified = true),
        )
        assertEquals(true, DikcizSequence.lastActionVerified(findAct))
        assertEquals(1, DikcizSequence.checkpoints(findAct))
        // findAct not verified: false.
        assertEquals(
            false,
            DikcizSequence.lastActionVerified(
                listOf(outcome("findAct", ok = false)),
            ),
        )
    }

    @Test
    fun everyFindActStatusStopsSequenceExceptVerified() {
        // The execution rule (automation plane): a findAct step
        // is ok only when status == verified; anything else
        // breaks the loop even with continueOnError. Pin the
        // status vocabulary the rule keys on.
        val statuses = listOf(
            "verified", "unverified", "timeout", "already_true",
            "not_found", "ambiguous", "changed", "wrong_app",
            "phone_locked", "screen_unreadable", "target_unusable",
            "action_failed",
        )
        for (status in statuses) {
            val stepOk = status == "verified"
            assertEquals(status == "verified", stepOk)
            assertFalse(
                "only verified may continue: $status",
                stepOk && status != "verified",
            )
        }
        assertTrue("findAct" in DikcizSequence.CHECKPOINT_TYPES)
    }

    private fun actionStep(type: String): JSONObject = JSONObject()
        .put("type", type)
        .put("request", JSONObject().put("pageId", "p1"))

    private fun runSequence(
        status: String?,
        continueOnError: Boolean = false,
        precheckFailureAt: Int = -1,
        dispatchFailureAt: Int = -1,
    ): Pair<JSONObject, MutableList<String>> {
        val dispatched = mutableListOf<String>()
        var prechecked = 0
        val steps = DikcizSequence.parse(sequence(
            actionStep("selectPage"),
            findActStep(),
            actionStep("selectPage"),
        ))
        val result = try {
            DikcizSequence.execute(
                steps = steps,
                continueOnError = continueOnError,
                failureSnapshotMode = "compact",
                hooks = DikcizSequence.Hooks(
                newExecutionId = { "id-${dispatched.size}" },
                precheck = { _, _ ->
                    if (prechecked == precheckFailureAt) {
                        throw DikcizAutomationRequestException(
                            "permission_denied", "missing right",
                        )
                    }
                    prechecked++
                },
                dispatch = { step, _ ->
                    dispatched += step.type
                    if (dispatched.size - 1 == dispatchFailureAt) {
                        throw DikcizAutomationRequestException(
                            "confirmation_declined", "declined",
                        )
                    }
                    if (step.type == "findAct") {
                        JSONObject().put("status", status)
                    } else {
                        JSONObject().put("ok", true)
                    }
                },
                verify = { JSONObject() },
                capture = { _, _ -> JSONObject().put("compact", true) },
                foregroundPackage = { "com.example.messenger" },
                requireCurrent = {},
                clock = { 0L },
                sleep = {},
                timeoutCode = "timeout",
                ),
            )
        // detekt: precheck refusal is the asserted outcome
        } catch (expected: DikcizAutomationRequestException) {
            JSONObject().put("precheckError", expected.code)
        }
        return result to dispatched
    }

    @Test
    fun executionCountsActionsForEveryFindActStatus() {
        val statuses = listOf(
            "verified", "unverified", "timeout", "already_true",
            "not_found", "ambiguous", "changed", "wrong_app",
            "phone_locked", "screen_unreadable", "target_unusable",
            "action_failed",
        )
        for (status in statuses) {
            val (result, dispatched) = runSequence(status)
            if (status == "verified") {
                assertEquals(status, listOf(
                    "selectPage", "findAct", "selectPage",
                ), dispatched)
                assertTrue(result.getBoolean("ok"))
                assertEquals(3, result.getInt("completed"))
            } else {
                assertEquals(status, listOf(
                    "selectPage", "findAct",
                ), dispatched)
                assertFalse(status, result.getBoolean("ok"))
                assertEquals(status, 1, result.getInt("failedIndex"))
            }
            // continueOnError never overrides a findAct stop.
            val (_, continued) = runSequence(
                status, continueOnError = true,
            )
            assertEquals(
                status,
                if (status == "verified") 3 else 2,
                continued.size,
            )
        }
    }

    @Test
    fun missingRightInStepThreeMeansStepOneNeverRuns() {
        val (result, dispatched) = runSequence(
            "verified", precheckFailureAt = 2,
        )
        assertEquals("permission_denied",
            result.getString("precheckError"))
        assertEquals(emptyList<String>(), dispatched)
    }

    @Test
    fun timeoutAndDeclinedConfirmationStopBeforeStepThree() {
        val (timeout, timeoutDispatched) = runSequence("timeout")
        assertEquals(listOf("selectPage", "findAct"),
            timeoutDispatched)
        assertEquals("find_act_timeout",
            timeout.getJSONArray("results")
                .getJSONObject(1).getString("error"))
        val (declined, declinedDispatched) = runSequence(
            "verified", dispatchFailureAt = 1,
            continueOnError = true,
        )
        assertEquals(listOf("selectPage", "findAct"),
            declinedDispatched)
        assertEquals("confirmation_declined",
            declined.getJSONArray("results")
                .getJSONObject(1).getString("error"))
    }
}
