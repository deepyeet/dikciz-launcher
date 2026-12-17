package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * T9 review blockers B1-B8 integration coverage. The executor,
 * rollback, idempotency and advance paths are Android-bound, so
 * these tests drive the exact pure seams they run — state
 * resolution, substituted-action validation, detection honesty,
 * guard-aware derivation, journal-gap accounting, the stored-run
 * rollback plan and the idempotency decision — composed the way
 * the executor composes them.
 */
class DikcizT9ReviewTest {
    @Before
    fun installEmptyPolicy() {
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
    }

    private fun playbookJson(): JSONObject = JSONObject(
        """
        {
          "version": 1,
          "id": "open-mail-inbox",
          "title": "Open mail inbox",
          "package": "com.example.mail",
          "entry": "elsewhere",
          "goal": "inbox",
          "inputs": [
            {"name": "page", "type": "string", "required": false,
             "default": "home", "maxLength": 64}
          ],
          "states": [
            {"id": "elsewhere",
             "detect": {"kind": "launcherPage", "pageId": "home"}},
            {"id": "mail-home",
             "detect": {"kind": "foregroundPackage",
                        "packageName": "com.example.mail"}},
            {"id": "inbox",
             "detect": {"kind": "accessibilityNodePresent",
                        "text": "Inbox"}}
          ],
          "transitions": [
            {"from": "elsewhere", "to": "mail-home",
             "action": {"type": "appAction",
                        "request": {"action": "launch",
                          "component":
                            "com.example.mail/.MainActivity"}},
             "rollbackAction": {"type": "selectPage",
                        "request": {"pageId": "{{page}}"}}},
            {"from": "mail-home", "to": "inbox",
             "action": {"type": "accessibilityAction",
                        "request": {"action": "click",
                          "target": {"text": "Inbox"}}},
             "rollbackAction": {"type": "accessibilityAction",
                                "request": {"action": "click",
                                  "target": {"text": "Back"}}}}
          ]
        }
        """.trimIndent(),
    )

    private fun machineJson(): JSONObject = JSONObject(
        """
        {
          "version": 1,
          "id": "mail-state",
          "title": "Mail state",
          "package": "com.example.mail",
          "entry": "idle",
          "states": [
            {"id": "idle"},
            {"id": "notified",
             "detect": {"kind": "notificationPresent",
                        "packageName": "com.example.mail"}},
            {"id": "opened",
             "detect": {"kind": "foregroundPackage",
                        "packageName": "com.example.mail"}}
          ],
          "transitions": [
            {"from": "idle", "to": "notified",
             "event": {"type": "notificationPosted"},
             "guard": {"kind": "deviceState",
                       "field": "screenOn", "value": true}},
            {"from": "notified", "to": "opened",
             "event": {"type": "appLaunched"},
             "action": {"type": "selectPage",
                        "request": {"pageId": "home"}}},
            {"from": "opened", "to": "idle",
             "event": {"type": "notificationRemoved"}}
          ]
        }
        """.trimIndent(),
    )

    private fun invalid(kind: String, document: JSONObject) {
        try {
            DikcizPlaybooks.parse(kind, document)
            fail("expected invalid $kind: $document")
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals("validation_failed", expected.code)
        }
    }

    private fun event(
        sequence: Long,
        type: String,
        packageName: String = "com.example.mail",
    ) = Triple(
        sequence, type,
        JSONObject().put("packageName", packageName),
    )

    private fun observation(
        holds: Boolean,
        verifiable: Boolean = true,
    ) = DikcizPlaybooks.Observation(
        holds, verifiable, JSONObject(),
        if (verifiable) null else "source_unavailable",
    )

    // B1: idempotency decision — replay, conflict, busy, scoping.
    @Test
    fun idempotencyDecisionReplaysConflictsAndScopes() {
        fun run(
            actor: String,
            key: String,
            digest: String,
            state: String,
        ) = JSONObject()
            .put("runId", "run-$actor-$key-$state")
            .put("actorKey", actor)
            .put("idempotencyKey", key)
            .put("digest", digest)
            .put("state", state)
        val runs = JSONArray()
            .put(run("actor-a", "k1", "d1", "goal_reached"))
            .put(run("actor-b", "k1", "d1", "goal_reached"))
        // Same actor + key + digest replays the recorded run: the
        // inside-lock recheck returns it instead of re-executing.
        val replay = DikcizPlaybookCommands.idempotencyDecision(
            runs, "actor-a", "k1", "d1",
        )
        assertNotNull(replay)
        assertEquals("goal_reached", replay!!.optString("state"))
        // A different actor's key never replays or conflicts.
        assertNull(
            DikcizPlaybookCommands.idempotencyDecision(
                runs, "actor-c", "k1", "other",
            ),
        )
        // No key, no decision.
        assertNull(
            DikcizPlaybookCommands.idempotencyDecision(
                runs, "actor-a", "", "d1",
            ),
        )
        // Same key, different digest conflicts.
        try {
            DikcizPlaybookCommands.idempotencyDecision(
                runs, "actor-a", "k1", "different",
            )
            fail("digest conflict accepted")
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals(
                "playbook_idempotency_conflict", expected.code,
            )
        }
        // A still-running same-key run is busy, never duplicated.
        val running = JSONArray()
            .put(run("actor-a", "k2", "d2", "running"))
        try {
            DikcizPlaybookCommands.idempotencyDecision(
                running, "actor-a", "k2", "d2",
            )
            fail("running run replayed")
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals("playbook_busy", expected.code)
        }
        // Newest record wins: a completed retry after an older
        // record with the same key is the replay target.
        val retried = JSONArray()
            .put(run("actor-a", "k3", "d3", "failed"))
            .put(run("actor-a", "k3", "d3", "advanced"))
        assertEquals(
            "advanced",
            DikcizPlaybookCommands.idempotencyDecision(
                retried, "actor-a", "k3", "d3",
            )!!.optString("state"),
        )
    }

    // B2: machine guards evaluated in derivation; action-transition
    // postcondition/detect validation at parse time.
    @Test
    fun machineGuardsGateDerivation() {
        val machine = DikcizPlaybooks.parse(
            DikcizPlaybooks.KIND_MACHINE, machineJson(),
        )
        val events = listOf(
            event(1, "notificationPosted"),
            event(2, "appLaunched"),
        )
        // Guard holds: passive transition applies, action pending.
        var derived = DikcizPlaybooks.derive(
            machine, "idle", 0, events,
        ) { observation(holds = true) }
        assertEquals("notified", derived.state)
        assertNotNull(derived.pending)
        assertNull(derived.guardBlocked)
        // Guard verifiably false: the event does not take the
        // transition; derivation continues from idle and the
        // appLaunched event matches nothing there.
        derived = DikcizPlaybooks.derive(
            machine, "idle", 0, events,
        ) { observation(holds = false) }
        assertEquals("idle", derived.state)
        assertNull(derived.pending)
        assertNull(derived.guardBlocked)
        // Guard unverifiable: derivation stops at the blocked
        // event and reports it; the cursor must not jump it.
        derived = DikcizPlaybooks.derive(
            machine, "idle", 0, events,
        ) { observation(holds = false, verifiable = false) }
        assertEquals("idle", derived.state)
        assertNull(derived.pending)
        assertNotNull(derived.guardBlocked)
        assertEquals(1L, derived.guardBlockedSequence)
        assertEquals(0L, derived.lastSequence)
        assertEquals("source_unavailable", derived.guardReason)
    }

    @Test
    fun actionTransitionNeedsVerifiablePostcondition() {
        // Target state without detect and no postcondition, with
        // required verification: rejected at parse, not refused
        // forever at advance time.
        val undetectable = machineJson()
        undetectable.getJSONArray("states").getJSONObject(2)
            .remove("detect")
        invalid(DikcizPlaybooks.KIND_MACHINE, undetectable)
        // Explicit allowUnverified is the stated escape hatch.
        val unverified = machineJson()
        unverified.getJSONArray("states").getJSONObject(2)
            .remove("detect")
        unverified.getJSONArray("transitions").getJSONObject(1)
            .put("verification", "allowUnverified")
        DikcizPlaybooks.parse(
            DikcizPlaybooks.KIND_MACHINE, unverified,
        )
        // An explicit postcondition also satisfies it.
        val postcondition = machineJson()
        postcondition.getJSONArray("states").getJSONObject(2)
            .remove("detect")
        postcondition.getJSONArray("transitions").getJSONObject(1)
            .put(
                "postcondition",
                JSONObject().put("kind", "launcherPage")
                    .put("pageId", "home"),
            )
        DikcizPlaybooks.parse(
            DikcizPlaybooks.KIND_MACHINE, postcondition,
        )
        // Postcondition/guard referencing a detect-less state.
        val statePostcondition = machineJson()
        statePostcondition.getJSONArray("transitions")
            .getJSONObject(1)
            .put(
                "postcondition",
                JSONObject().put("kind", "state")
                    .put("state", "idle"),
            )
        invalid(DikcizPlaybooks.KIND_MACHINE, statePostcondition)
        val stateGuard = machineJson()
        stateGuard.getJSONArray("transitions").getJSONObject(0)
            .put(
                "guard",
                JSONObject().put("kind", "state")
                    .put("state", "idle"),
            )
        invalid(DikcizPlaybooks.KIND_MACHINE, stateGuard)
        // Passive transitions carry no verification semantics.
        val passivePostcondition = machineJson()
        passivePostcondition.getJSONArray("transitions")
            .getJSONObject(0)
            .put(
                "postcondition",
                JSONObject().put("kind", "launcherPage")
                    .put("pageId", "home"),
            )
        invalid(DikcizPlaybooks.KIND_MACHINE, passivePostcondition)
        val passiveUnverified = machineJson()
        passiveUnverified.getJSONArray("transitions")
            .getJSONObject(0)
            .put("verification", "allowUnverified")
        invalid(DikcizPlaybooks.KIND_MACHINE, passiveUnverified)
    }

    // B3: journal gap accounting — pruned head and omitted payloads.
    @Test
    fun journalGapAccounting() {
        // Cursor at 5, retained from 9: 6,7,8 lost.
        assertEquals(
            3L,
            DikcizPlaybooks.journalGapLost(5, 9, 20, emptyList()),
        )
        // Contiguous retention: no gap.
        assertEquals(
            0L,
            DikcizPlaybooks.journalGapLost(5, 6, 20, emptyList()),
        )
        // Omitted payloads inside the retained range count only
        // after the cursor.
        assertEquals(
            2L,
            DikcizPlaybooks.journalGapLost(
                5, 6, 20, listOf(3L, 7L, 12L, 99L),
            ),
        )
        // Pruned head plus omitted payloads add up.
        assertEquals(
            4L,
            DikcizPlaybooks.journalGapLost(
                5, 9, 20, listOf(10L),
            ),
        )
        // Fresh cursor at 0 with a pruned head is partial history.
        assertEquals(
            8L,
            DikcizPlaybooks.journalGapLost(0, 9, 20, emptyList()),
        )
    }

    // B4: rollback plan from stored run data only.
    @Test
    fun rollbackPlanUsesStoredRunDataOnly() {
        fun step(
            index: Int,
            state: String,
            rolledBack: Boolean = false,
            withRollback: Boolean = true,
        ) = JSONObject()
            .put("index", index)
            .put("transitionId", "t$index")
            .put("from", "s$index")
            .put("to", "s${index + 1}")
            .put("state", state)
            .put("rolledBack", rolledBack)
            .apply {
                if (withRollback) {
                    put(
                        "rollbackAction",
                        JSONObject().put("type", "selectPage")
                            .put(
                                "request",
                                JSONObject()
                                    .put("pageId", "page-$index"),
                            ),
                    )
                    put(
                        "fromDetect",
                        JSONObject().put("kind", "launcherPage")
                            .put("pageId", "page-$index"),
                    )
                }
            }
        val run = JSONObject()
            .put("runId", "run-1")
            .put("id", "open-mail-inbox")
            .put("package", "com.example.mail")
            .put(
                "steps",
                JSONArray()
                    .put(step(0, "verified"))
                    .put(step(1, "already_satisfied"))
                    .put(step(2, "completed_unverified"))
                    .put(step(3, "verified", rolledBack = true))
                    .put(step(4, "failed"))
                    .put(step(5, "verified", withRollback = false)),
            )
        val plan = DikcizPlaybookCommands.rollbackPlan(run)
        // Reverse order, eligible steps only: already-satisfied,
        // already-rolled-back, failed and rollback-less steps skip.
        assertEquals(listOf(2, 0), plan.map { it.optInt("index") })
        // Pinned package and from-detect travel with the plan; no
        // definition document is consulted.
        for (row in plan) {
            assertEquals(
                "com.example.mail", row.optString("package"),
            )
            assertEquals(
                "launcherPage",
                row.getJSONObject("fromDetect").optString("kind"),
            )
            DikcizPlaybooks.validateAction(
                row.getJSONObject("rollbackAction"), "rollback",
            )
        }
        // Legacy run without pinned data: plan still forms, package
        // and detect are null (unverified, unscoped) rather than
        // re-read from shared storage.
        val legacy = JSONObject()
            .put("runId", "run-0")
            .put(
                "steps",
                JSONArray().put(
                    JSONObject()
                        .put("index", 0)
                        .put("transitionId", "t0")
                        .put("from", "a")
                        .put("to", "b")
                        .put("state", "verified")
                        .put("rolledBack", false)
                        .put(
                            "rollbackAction",
                            JSONObject().put("type", "wait")
                                .put(
                                    "request",
                                    JSONObject()
                                        .put("milliseconds", 1),
                                ),
                        ),
                ),
            )
        val legacyPlan = DikcizPlaybookCommands.rollbackPlan(legacy)
        assertEquals(1, legacyPlan.size)
        assertTrue(legacyPlan[0].isNull("package"))
        assertTrue(legacyPlan[0].isNull("fromDetect"))
    }

    // B5: grant-stripped detection surfaces are unverifiable, so an
    // inactive/undetected definition cannot oracle device state.
    @Test
    fun strippedSurfacesDoNotVerify() {
        val stripped = JSONObject()
            .put(
                "device",
                JSONObject().put("available", false)
                    .put("reason", "grant_required"),
            )
            .put(
                "foreground",
                JSONObject().put("package", JSONObject.NULL)
                    .put("confidence", "unknown"),
            )
            .put(
                "notifications",
                JSONObject().put("available", false)
                    .put("reason", "grant_required"),
            )
            .put(
                "launcher",
                JSONObject().put("available", false)
                    .put("reason", "grant_required"),
            )
        val detects = listOf(
            JSONObject().put("kind", "deviceState")
                .put("field", "screenOn").put("value", true),
            JSONObject().put("kind", "deviceState")
                .put("field", "keyguardLocked").put("value", false),
            JSONObject().put("kind", "foregroundPackage")
                .put("packageName", "com.example.mail"),
            JSONObject().put("kind", "notificationAbsent")
                .put("packageName", "com.example.mail"),
            JSONObject().put("kind", "launcherPage")
                .put("pageId", "home"),
            JSONObject().put("kind", "packageInstalled")
                .put("packageName", "com.example.mail"),
            JSONObject().put("kind", "packageAbsent")
                .put("packageName", "com.example.mail"),
        )
        for (detect in detects) {
            val result = DikcizPlaybooks.evaluateDetect(
                detect, stripped, null, null,
            ) { null }
            assertFalse(
                detect.optString("kind"),
                result.verifiable,
            )
        }
    }

    // B6: expected state before goal when predicates overlap, and
    // the composed executor walk.
    @Test
    fun expectedStateWinsOverGoalOverlap() {
        val definition = DikcizPlaybooks.parse(
            DikcizPlaybooks.KIND_PLAYBOOK, playbookJson(),
        )
        // After a verified step to mail-home, both mail-home and
        // inbox detect (overlap): continue from mail-home, do not
        // declare the goal.
        var resolution = DikcizPlaybooks.resolveRunState(
            definition, listOf("mail-home", "inbox"), "mail-home",
        )
        assertFalse(resolution.goalReached)
        assertEquals("mail-home", resolution.current)
        // Expected goal detecting is the goal.
        resolution = DikcizPlaybooks.resolveRunState(
            definition, listOf("mail-home", "inbox"), "inbox",
        )
        assertTrue(resolution.goalReached)
        // Expected state missing while goal detects: mismatch,
        // never a goal shortcut.
        resolution = DikcizPlaybooks.resolveRunState(
            definition, listOf("inbox"), "mail-home",
        )
        assertFalse(resolution.goalReached)
        assertNull(resolution.current)
        // Entry/goal overlap at the start: entry wins, workflow runs.
        resolution = DikcizPlaybooks.resolveRunState(
            definition, listOf("elsewhere", "inbox"), null,
        )
        assertFalse(resolution.goalReached)
        assertEquals("elsewhere", resolution.current)
        // Already at the goal with entry absent: goal reached.
        resolution = DikcizPlaybooks.resolveRunState(
            definition, listOf("inbox"), null,
        )
        assertTrue(resolution.goalReached)
        // Resume from a detected middle state.
        resolution = DikcizPlaybooks.resolveRunState(
            definition, listOf("mail-home"), null,
        )
        assertEquals("mail-home", resolution.current)
        // Nothing detected: unknown.
        resolution = DikcizPlaybooks.resolveRunState(
            definition, emptyList(), null,
        )
        assertNull(resolution.current)
        assertFalse(resolution.goalReached)
    }

    // Executor composition: walk entry -> mail-home -> inbox with
    // overlapping detection, validating substituted actions and
    // rollbacks before each dispatch (B6 + B7).
    @Test
    fun executorWalkWithOverlapAndPrevalidatedRollback() {
        val definition = DikcizPlaybooks.parse(
            DikcizPlaybooks.KIND_PLAYBOOK, playbookJson(),
        )
        val inputs = DikcizPlaybooks.resolveInputs(
            definition, JSONObject(),
        )
        val dispatched = mutableListOf<String>()
        var expected: String? = null
        val detections = listOf(
            listOf("elsewhere", "inbox"),
            listOf("mail-home", "inbox"),
            listOf("inbox"),
        )
        var goalReached = false
        for (detected in detections) {
            val resolution = DikcizPlaybooks.resolveRunState(
                definition, detected, expected,
            )
            if (resolution.goalReached) {
                goalReached = true
                break
            }
            val current = resolution.current
                ?: fail("unknown state at $detected")
            val transition = definition.transitionsFrom(current as String)
                .first()
            // Action and rollback substitute+validate pre-dispatch.
            val action = DikcizPlaybooks.substitutedAction(
                transition.action!!, inputs,
            )
            transition.rollbackAction?.let {
                DikcizPlaybooks.substitutedAction(it, inputs)
            }
            dispatched += action.optString("type")
            expected = transition.to
        }
        assertTrue(goalReached)
        assertEquals(
            listOf("appAction", "accessibilityAction"), dispatched,
        )
    }

    // B7: an input widening the rollback request refuses before
    // dispatch, exactly like the forward action.
    @Test
    fun substitutedRollbackValidatedBeforeDispatch() {
        val definition = DikcizPlaybooks.parse(
            DikcizPlaybooks.KIND_PLAYBOOK, playbookJson(),
        )
        val transition = definition.transitions[0]
        val widened = mapOf<String, Any>("page" to "")
        try {
            DikcizPlaybooks.substitutedAction(
                transition.rollbackAction!!, widened,
            )
            fail("widened rollback page accepted")
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals("validation_failed", expected.code)
        }
        try {
            DikcizPlaybooks.substitutedAction(
                JSONObject().put("type", "selectPage").put(
                    "request",
                    JSONObject().put("pageId", "{{page}}"),
                ),
                widened,
            )
            fail("widened action page accepted")
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals("validation_failed", expected.code)
        }
        // The declared default substitutes and validates cleanly.
        val inputs = DikcizPlaybooks.resolveInputs(
            definition, JSONObject(),
        )
        DikcizPlaybooks.substitutedAction(
            transition.rollbackAction!!, inputs,
        )
    }

    // B8: truncated/filtered sources prove presence, never absence.
    @Test
    fun truncatedFilteredAbsentIsUnverifiable() {
        fun sections(notifications: JSONObject) = JSONObject()
            .put("notifications", notifications)
        // Accessibility: truncated tree, node not found.
        val truncatedTree = JSONObject()
            .put("packageName", "com.example.mail")
            .put("truncated", true)
            .put("nodes", JSONArray())
        var result = DikcizPlaybooks.evaluateDetect(
            JSONObject().put("kind", "accessibilityNodeAbsent")
                .put("text", "Inbox"),
            JSONObject(), null, truncatedTree,
        ) { null }
        assertTrue(result.holds)
        assertFalse(result.verifiable)
        assertEquals(
            "accessibility_snapshot_truncated",
            result.unavailableReason,
        )
        // Filtered (redacted) tree: same.
        val filteredTree = JSONObject()
            .put("packageName", "com.example.mail")
            .put("filtered", true)
            .put("nodes", JSONArray())
        result = DikcizPlaybooks.evaluateDetect(
            JSONObject().put("kind", "accessibilityNodeAbsent")
                .put("text", "Inbox"),
            JSONObject(), null, filteredTree,
        ) { null }
        assertFalse(result.verifiable)
        // Complete tree: absence verifies; presence in a truncated
        // tree still verifies (positive evidence).
        val completeTree = JSONObject()
            .put("packageName", "com.example.mail")
            .put("truncated", false)
            .put("nodes", JSONArray())
        result = DikcizPlaybooks.evaluateDetect(
            JSONObject().put("kind", "accessibilityNodeAbsent")
                .put("text", "Inbox"),
            JSONObject(), null, completeTree,
        ) { null }
        assertTrue(result.holds && result.verifiable)
        val presentTree = JSONObject()
            .put("packageName", "com.example.mail")
            .put("truncated", true)
            .put(
                "nodes",
                JSONArray().put(
                    JSONObject().put("text", "Inbox")
                        .put("contentDescription", JSONObject.NULL)
                        .put(
                            "viewIdResourceName", JSONObject.NULL,
                        ),
                ),
            )
        result = DikcizPlaybooks.evaluateDetect(
            JSONObject().put("kind", "accessibilityNodePresent")
                .put("text", "Inbox"),
            JSONObject(), null, presentTree,
        ) { null }
        assertTrue(result.holds && result.verifiable)
        // Semantic: redacted node makes absence unverifiable.
        val redactedSemantic = JSONObject()
            .put("selectedPageId", "home")
            .put(
                "nodes",
                JSONArray().put(
                    JSONObject()
                        .put(
                            "semanticId",
                            "launcher:hiddenApp:redacted",
                        )
                        .put("text", JSONObject.NULL),
                ),
            )
        result = DikcizPlaybooks.evaluateDetect(
            JSONObject().put("kind", "semanticNodeAbsent")
                .put("text", "Bank"),
            JSONObject(), redactedSemantic, null,
        ) { null }
        assertTrue(result.holds)
        assertFalse(result.verifiable)
        // Notifications: filtered detail and truncated byPackage.
        result = DikcizPlaybooks.evaluateDetect(
            JSONObject().put("kind", "notificationAbsent")
                .put("packageName", "com.example.mail"),
            sections(
                JSONObject().put("available", true)
                    .put("count", 1)
                    .put("filtered", true)
                    .put(
                        "byPackage",
                        JSONObject().put("com.other", 1),
                    ),
            ),
            null, null,
        ) { null }
        assertTrue(result.holds)
        assertFalse(result.verifiable)
        // Truncation inferred from count exceeding detailed sum,
        // even without the marker (stored sections).
        result = DikcizPlaybooks.evaluateDetect(
            JSONObject().put("kind", "notificationAbsent")
                .put("packageName", "com.example.mail"),
            sections(
                JSONObject().put("available", true)
                    .put("count", 60)
                    .put(
                        "byPackage",
                        JSONObject().put("com.other", 50),
                    ),
            ),
            null, null,
        ) { null }
        assertFalse(result.verifiable)
        // Complete unfiltered detail: absence verifies, and a
        // present count verifies even when filtered.
        result = DikcizPlaybooks.evaluateDetect(
            JSONObject().put("kind", "notificationAbsent")
                .put("packageName", "com.example.mail"),
            sections(
                JSONObject().put("available", true)
                    .put("count", 1)
                    .put("filtered", false)
                    .put("byPackageTruncated", false)
                    .put(
                        "byPackage",
                        JSONObject().put("com.other", 1),
                    ),
            ),
            null, null,
        ) { null }
        assertTrue(result.holds && result.verifiable)
        result = DikcizPlaybooks.evaluateDetect(
            JSONObject().put("kind", "notificationPresent")
                .put("packageName", "com.example.mail"),
            sections(
                JSONObject().put("available", true)
                    .put("count", 3)
                    .put("filtered", true)
                    .put(
                        "byPackage",
                        JSONObject()
                            .put("com.example.mail", 2),
                    ),
            ),
            null, null,
        ) { null }
        assertTrue(result.holds && result.verifiable)
    }

    // Residual B8: Present + not-found over a truncated/filtered
    // source is unverifiable for every kind — an incomplete source
    // cannot verify a Present predicate false any more than it can
    // verify an Absent predicate true.
    @Test
    fun presentNotFoundTruncatedFilteredIsUnverifiable() {
        fun sections(notifications: JSONObject) = JSONObject()
            .put("notifications", notifications)
        // Accessibility: truncated and filtered, node not found.
        for (marker in listOf("truncated", "filtered")) {
            val tree = JSONObject()
                .put("packageName", "com.example.mail")
                .put(marker, true)
                .put("nodes", JSONArray())
            val result = DikcizPlaybooks.evaluateDetect(
                JSONObject().put("kind", "accessibilityNodePresent")
                    .put("text", "Inbox"),
                JSONObject(), null, tree,
            ) { null }
            assertFalse(result.holds)
            assertFalse("$marker present-not-found", result.verifiable)
            assertEquals(
                "accessibility_snapshot_truncated",
                result.unavailableReason,
            )
        }
        // Complete tree: Present not-found verifies false.
        var result = DikcizPlaybooks.evaluateDetect(
            JSONObject().put("kind", "accessibilityNodePresent")
                .put("text", "Inbox"),
            JSONObject(), null,
            JSONObject().put("packageName", "com.example.mail")
                .put("truncated", false).put("filtered", false)
                .put("nodes", JSONArray()),
        ) { null }
        assertFalse(result.holds)
        assertTrue(result.verifiable)
        // Semantic: truncated, filtered and redacted-node snapshots,
        // node not found.
        val semanticSources = listOf(
            JSONObject().put("truncated", true)
                .put("nodes", JSONArray()),
            JSONObject().put("filtered", true)
                .put("nodes", JSONArray()),
            JSONObject().put(
                "nodes",
                JSONArray().put(
                    JSONObject()
                        .put(
                            "semanticId",
                            "launcher:hiddenApp:redacted",
                        )
                        .put("text", JSONObject.NULL),
                ),
            ),
        )
        for (semantic in semanticSources) {
            result = DikcizPlaybooks.evaluateDetect(
                JSONObject().put("kind", "semanticNodePresent")
                    .put("text", "Bank"),
                JSONObject(), semantic, null,
            ) { null }
            assertFalse(result.holds)
            assertFalse(result.verifiable)
            assertEquals(
                "semantic_snapshot_filtered",
                result.unavailableReason,
            )
        }
        // Complete semantic snapshot: Present not-found verifies.
        result = DikcizPlaybooks.evaluateDetect(
            JSONObject().put("kind", "semanticNodePresent")
                .put("text", "Bank"),
            JSONObject(),
            JSONObject().put("truncated", false)
                .put("filtered", false)
                .put("nodes", JSONArray()),
            null,
        ) { null }
        assertFalse(result.holds)
        assertTrue(result.verifiable)
        // Notifications: filtered, byPackage-truncated and
        // count-exceeds-detail, package not found.
        val notificationSources = listOf(
            JSONObject().put("available", true).put("count", 1)
                .put("filtered", true)
                .put("byPackage", JSONObject().put("com.other", 1)),
            JSONObject().put("available", true).put("count", 1)
                .put("byPackageTruncated", true)
                .put("byPackage", JSONObject().put("com.other", 1)),
            JSONObject().put("available", true).put("count", 60)
                .put("byPackage", JSONObject().put("com.other", 50)),
        )
        for (notifications in notificationSources) {
            result = DikcizPlaybooks.evaluateDetect(
                JSONObject().put("kind", "notificationPresent")
                    .put("packageName", "com.example.mail"),
                sections(notifications), null, null,
            ) { null }
            assertFalse(result.holds)
            assertFalse(result.verifiable)
            assertEquals(
                "notification_detail_filtered",
                result.unavailableReason,
            )
        }
        // Complete detail: Present not-found verifies false.
        result = DikcizPlaybooks.evaluateDetect(
            JSONObject().put("kind", "notificationPresent")
                .put("packageName", "com.example.mail"),
            sections(
                JSONObject().put("available", true).put("count", 1)
                    .put("filtered", false)
                    .put("byPackageTruncated", false)
                    .put("byPackage", JSONObject().put("com.other", 1)),
            ),
            null, null,
        ) { null }
        assertFalse(result.holds)
        assertTrue(result.verifiable)
    }

    // Residual: the post-advance marker pins afterMachine.journal
    // (epoch + head) in both the reset and normal branches, never
    // the pre-execution journal.
    @Test
    fun advanceMarkerPinsAfterMachineJournal() {
        val machine = DikcizPlaybooks.parse(
            DikcizPlaybooks.KIND_MACHINE, machineJson(),
        )
        val freshJournal = JSONObject()
            .put("journalId", "journal-after")
            .put("lastSequence", 42L)
        fun afterMachine(
            derivation: DikcizPlaybooks.Derivation,
            resetRequired: Boolean,
        ) = DikcizPlaybookCommands.MachineDerivation(
            derivation, freshJournal,
            historyGap = resetRequired,
            lostEvents = if (resetRequired) 3L else 0L,
            resetReason = if (resetRequired) "journal_gap" else null,
            resetRequired = resetRequired,
        )
        // Reset branch: entry at the fresh journal's head.
        var marker = DikcizPlaybookCommands.advanceMarker(
            afterMachine(
                DikcizPlaybooks.Derivation(
                    "opened", emptyList(), null, null, 11L,
                ),
                resetRequired = true,
            ),
            machine.entry,
        )
        assertTrue(marker.journal === freshJournal)
        assertEquals("journal-after", marker.journal.optString("journalId"))
        assertEquals(machine.entry, marker.state)
        assertEquals(42L, marker.lastSequence)
        // Normal branch, nothing pending/blocked: derived state at
        // the fresh journal's head.
        marker = DikcizPlaybookCommands.advanceMarker(
            afterMachine(
                DikcizPlaybooks.Derivation(
                    "opened", listOf(12L), null, null, 12L,
                ),
                resetRequired = false,
            ),
            machine.entry,
        )
        assertTrue(marker.journal === freshJournal)
        assertEquals("opened", marker.state)
        assertEquals(42L, marker.lastSequence)
        // Normal branch with a pending transition: fresh journal,
        // but the cursor never jumps the pending event.
        val pending = machine.transitions.first { it.hasAction }
        marker = DikcizPlaybookCommands.advanceMarker(
            afterMachine(
                DikcizPlaybooks.Derivation(
                    "notified", emptyList(), pending, 13L, 12L,
                ),
                resetRequired = false,
            ),
            machine.entry,
        )
        assertTrue(marker.journal === freshJournal)
        assertEquals("notified", marker.state)
        assertEquals(12L, marker.lastSequence)
        // Guard-blocked: same, cursor stays before the blocked event.
        marker = DikcizPlaybookCommands.advanceMarker(
            afterMachine(
                DikcizPlaybooks.Derivation(
                    "idle", emptyList(), null, null, 9L,
                    guardBlocked = machine.transitions.first(),
                    guardBlockedSequence = 10L,
                    guardReason = "guard_unverifiable",
                ),
                resetRequired = false,
            ),
            machine.entry,
        )
        assertTrue(marker.journal === freshJournal)
        assertEquals("idle", marker.state)
        assertEquals(9L, marker.lastSequence)
    }

    // Advance composition: derivation + guard + gap, the sequence
    // executeMachineAdvance runs under the lock.
    @Test
    fun advanceDerivationComposition() {
        val machine = DikcizPlaybooks.parse(
            DikcizPlaybooks.KIND_MACHINE, machineJson(),
        )
        val events = listOf(
            event(10, "notificationPosted"),
            event(11, "appLaunched"),
            event(12, "notificationRemoved"),
        )
        // Cursor established at 9, retained from 10: no gap, guard
        // holds, action transition pending at 11.
        assertEquals(
            0L,
            DikcizPlaybooks.journalGapLost(9, 10, 12, emptyList()),
        )
        var derived = DikcizPlaybooks.derive(
            machine, "idle", 9, events,
        ) { observation(holds = true) }
        assertEquals("notified", derived.state)
        assertEquals(11L, derived.pendingSequence)
        // After advance consumes 11, passive derivation resumes.
        derived = DikcizPlaybooks.derive(
            machine, "opened", 11, events,
        ) { observation(holds = true) }
        assertEquals("idle", derived.state)
        assertEquals(12L, derived.lastSequence)
        // Same cursor but retention pruned to 11: sequence 10 lost,
        // advance must reset instead of executing the pending
        // transition derived past the gap.
        assertEquals(
            1L,
            DikcizPlaybooks.journalGapLost(9, 11, 12, emptyList()),
        )
        // Guard unverifiable at the first event blocks advance
        // before any pending transition is even considered.
        derived = DikcizPlaybooks.derive(
            machine, "idle", 9, events,
        ) { observation(holds = true, verifiable = false) }
        assertNotNull(derived.guardBlocked)
        assertNull(derived.pending)
        assertEquals(9L, derived.lastSequence)
    }
}
