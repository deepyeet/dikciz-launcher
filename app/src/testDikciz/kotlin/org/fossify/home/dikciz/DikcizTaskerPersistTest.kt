package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * T3-3 assisted Tasker persist (B13): preconditions, two-phase
 * owner-visible confirmation, nesting refusal, dialog abort and
 * observed-foreground Back stop, all against a fake UI adapter.
 * Physical-device acceptance is OWED; nothing here touches a
 * real Tasker install.
 */
class DikcizTaskerPersistTest {
    @Before
    fun setUp() {
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
    }

    @After
    fun tearDown() {
        DikcizPolicy.resetForTest()
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
    }

    private class FakeUi(
        var foreground: String? = DikcizBridges.TASKER_PACKAGE,
        var dialog: String? = null,
        var dialogUnavailable: Boolean = false,
        var unlocked: Boolean = true,
        /** Foreground after each Back press, in order. */
        val afterBack: MutableList<String?> = mutableListOf(),
        /** Runs on each sleep; simulates the owner switching apps. */
        var sleepHook: (FakeUi.(Long) -> Unit)? = null,
    ) : DikcizTaskerPersist.UiAdapter {
        var launches = 0
        var backPresses = 0
        val sleeps = mutableListOf<Long>()

        override fun launchTasker(): String? {
            launches += 1
            return DikcizBridges.TASKER_PACKAGE
        }

        override fun foregroundPackage(): String? = foreground

        override fun unexpectedDialog():
            DikcizTaskerPersist.DialogCheck = when {
            dialogUnavailable ->
                DikcizTaskerPersist.DialogCheck.Unavailable
            dialog != null ->
                DikcizTaskerPersist.DialogCheck.Present(dialog!!)
            else -> DikcizTaskerPersist.DialogCheck.Clear
        }

        override fun pressBack(): Boolean {
            backPresses += 1
            if (afterBack.isNotEmpty()) {
                foreground = afterBack.removeAt(0)
            }
            return true
        }

        override fun isUnlockedInteractive(): Boolean = unlocked

        override fun sleep(milliseconds: Long) {
            sleeps += milliseconds
            sleepHook?.invoke(this, milliseconds)
        }
    }

    private fun ready() = DikcizTaskerPersist.Preconditions(
        taskerBridgeEnabled = true,
        taskerWriteEnabled = true,
        accessibilityGateEnabled = true,
        accessibilityConnected = true,
        unlockedInteractive = true,
    )

    private fun scoped(id: String = "scopedscoped0001") =
        DikcizActor.token(
            DikcizRemoteAccess(
                id, "scoped", setOf("command.taskerPersist"),
            ) { true },
        )

    private fun ownerUi() = DikcizActor.ownerUi("test")

    private fun run(
        request: JSONObject = JSONObject(),
        actor: DikcizActor = ownerUi(),
        preconditions: DikcizTaskerPersist.Preconditions = ready(),
        ui: FakeUi = FakeUi(
            afterBack = mutableListOf("eu.psyb0t.dikciz.launcher"),
        ),
    ): JSONObject = DikcizTaskerPersist.executeWith(
        request, actor, preconditions, ui,
    )

    // ---- registration ---------------------------------------------

    @Test
    fun catalogueHas196ToolsAndExactlyOnePersistGrant() {
        val tools = DikcizMcpControlPlane.toolCatalogue()
            .getJSONArray("tools")
        assertEquals(196, tools.length())
        val persist = (0 until tools.length())
            .map(tools::getJSONObject)
            .single { it.getString("name") == "frecency_tasker_persist" }
        assertFalse(
            persist.getJSONObject("annotations")
                .getBoolean("readOnlyHint"),
        )
        // B3: zero top-level string-enum selector fields.
        val properties = persist.getJSONObject("inputSchema")
            .getJSONObject("properties")
        val enumFields = properties.keys().asSequence().filter { key ->
            val schema = properties.getJSONObject(key)
            schema.optString("type") == "string" && schema.has("enum")
        }.toList()
        assertEquals(emptyList<String>(), enumFields)
        val grants = DikcizRemoteCapabilities.entries
            .filter { it.command == "taskerPersist" }
        assertEquals(1, grants.size)
        assertEquals("command.taskerPersist", grants.single().id)
        assertTrue(grants.single().selectors.isEmpty())
        // No named bundle gains it (owner entry derives via
        // permits() and legitimately contains every tool).
        val named = DikcizRemotePolicy.namedGrants()
        for (index in 0 until named.length()) {
            val grant = named.getJSONObject(index)
            if (grant.getString("id") == "owner") continue
            val names = grant.getJSONArray("tools").let { array ->
                (0 until array.length()).map(array::getString)
            }
            assertFalse(
                grant.getString("id"),
                "frecency_tasker_persist" in names,
            )
        }
        val cells = DikcizCommandRegistry.cells("taskerPersist")
        assertEquals(1, cells.size)
        assertEquals("BRIDGE.tasker", cells.single().bucket)
        assertFalse(cells.single().readOnly)
        assertFalse(cells.single().safeModeAllowed)
        assertFalse(cells.single().widgetAllowed)
        assertEquals(353, DikcizCommandRegistry.CELLS.size)
        assertEquals(
            setOf("confirmId", "dryRun", "timeoutMs"),
            DikcizAutomationControlPlane.COMMAND_KEYS
                .getValue("taskerPersist") -
                setOf(
                    DikcizAutomationControlPlane.KEY_REQUEST_ID,
                    DikcizAutomationControlPlane.KEY_TYPE,
                ),
        )
        assertEquals(
            setOf(
                DikcizAutomationControlPlane.KEY_REQUEST_ID,
                DikcizAutomationControlPlane.KEY_TYPE,
            ),
            DikcizAutomationControlPlane.COMMAND_REQUIRED_KEYS
                .getValue("taskerPersist"),
        )
        assertEquals(
            "taskerPersist",
            DikcizMcpControlPlane.TOOL_COMMANDS
                .getValue("frecency_tasker_persist"),
        )
    }

    @Test
    fun bindingDigestIsFixedCanonical() {
        assertEquals(
            DikcizCanonicalJson.sha256Hex(
                "{\"command\":\"taskerPersist\"}"
                    .toByteArray(Charsets.UTF_8),
            ),
            DikcizTaskerPersist.bindingDigest,
        )
    }

    @Test
    fun validateRejectsBadShapes() {
        fun invalid(request: JSONObject) {
            try {
                DikcizTaskerPersist.validate(request)
                fail("expected validation failure for $request")
            } catch (expected: DikcizAutomationRequestException) {
                assertEquals("validation_failed", expected.code)
            }
        }
        invalid(JSONObject().put("timeoutMs", 100))
        invalid(JSONObject().put("timeoutMs", 60_001))
        invalid(JSONObject().put("dryRun", "yes"))
        invalid(JSONObject().put("confirmId", ""))
        invalid(
            JSONObject().put("dryRun", true)
                .put("confirmId", "abc"),
        )
        DikcizTaskerPersist.validate(JSONObject())
        DikcizTaskerPersist.validate(
            JSONObject().put("timeoutMs", 5_000),
        )
    }

    // ---- preconditions --------------------------------------------

    @Test
    fun eachPreconditionFailureBlocksWithoutTouchingUi() {
        val cases = listOf(
            ready().copy(taskerBridgeEnabled = false) to
                "tasker_bridge_disabled",
            ready().copy(taskerWriteEnabled = false) to
                "tasker_write_disabled",
            ready().copy(accessibilityGateEnabled = false) to
                "accessibility_gate_disabled",
            ready().copy(accessibilityConnected = false) to
                "accessibility_not_connected",
            ready().copy(unlockedInteractive = false) to
                "device_locked_or_asleep",
        )
        for ((preconditions, blocker) in cases) {
            val ui = FakeUi()
            val result = run(preconditions = preconditions, ui = ui)
            assertEquals("blocked", result.getString("outcome"))
            assertEquals(false, result.get("persisted"))
            val blockers = result.getJSONArray("blockers").let {
                (0 until it.length()).map(it::getString)
            }
            assertTrue(blocker, blocker in blockers)
            assertEquals(0, ui.launches)
            assertEquals(0, ui.backPresses)
            // dryRun reports the same blocker, ready=false.
            val dry = run(
                request = JSONObject().put("dryRun", true),
                preconditions = preconditions,
                ui = ui,
            )
            assertEquals("dry_run", dry.getString("outcome"))
            assertFalse(dry.getBoolean("ready"))
            assertEquals(0, ui.launches)
        }
    }

    @Test
    fun dryRunReadyCreatesNoConfirmationAndLaunchesNothing() {
        val ui = FakeUi()
        val result = run(
            request = JSONObject().put("dryRun", true),
            actor = scoped(),
            ui = ui,
        )
        assertEquals("dry_run", result.getString("outcome"))
        assertTrue(result.getBoolean("ready"))
        assertEquals(0, ui.launches)
        assertEquals(0, DikcizPolicy.pendingConfirmationCount())
    }

    // ---- confirmation flow ----------------------------------------

    @Test
    fun phase1ApprovePhase2PersistsWithHonestOutcome() {
        val actor = scoped()
        val ui = FakeUi(
            afterBack = mutableListOf("eu.psyb0t.dikciz.launcher"),
        )
        val phase1 = run(actor = actor, ui = ui)
        assertEquals(
            "confirmation_required", phase1.getString("outcome"),
        )
        assertEquals(false, phase1.get("persisted"))
        assertEquals(0, ui.launches)
        val confirmId = phase1.getString("confirmId")
        assertTrue(phase1.getLong("confirmationExpiresAt") > 0)
        assertEquals(1, DikcizPolicy.pendingConfirmationCount())

        // Phase 2 before approval: refused, nothing launched,
        // confirmation not consumed.
        val early = run(
            request = JSONObject().put("confirmId", confirmId),
            actor = actor,
            ui = ui,
        )
        assertEquals(
            "confirmation_invalid", early.getString("outcome"),
        )
        assertEquals(
            "pending", early.getString("confirmationResult"),
        )
        assertEquals(0, ui.launches)

        DikcizPolicy.confirm(confirmId, "approve", ownerUi())
        // A different timeoutMs in phase 2 still matches: the
        // binding digest covers only the command identity.
        val phase2 = run(
            request = JSONObject()
                .put("confirmId", confirmId)
                .put("timeoutMs", 30_000),
            actor = actor,
            ui = ui,
        )
        assertEquals(
            "persist_completed", phase2.getString("outcome"),
        )
        assertEquals(
            "unverified_editor_exit", phase2.getString("persisted"),
        )
        assertTrue(phase2.getBoolean("verifiedBackExit"))
        assertEquals(1, phase2.getInt("backPresses"))
        assertEquals(1, ui.launches)
        assertEquals(1, ui.backPresses)

        // Replay of the consumed confirmId is refused.
        val replay = run(
            request = JSONObject().put("confirmId", confirmId),
            actor = actor,
            ui = ui,
        )
        assertEquals(
            "confirmation_invalid", replay.getString("outcome"),
        )
        assertEquals(
            "not_found", replay.getString("confirmationResult"),
        )
        assertEquals(1, ui.launches)
    }

    @Test
    fun wrongActorConfirmationRefusedAndNotConsumed() {
        val actor = scoped()
        val ui = FakeUi(
            afterBack = mutableListOf("eu.psyb0t.dikciz.launcher"),
        )
        val confirmId = run(actor = actor, ui = ui)
            .getString("confirmId")
        DikcizPolicy.confirm(confirmId, "approve", ownerUi())
        val other = run(
            request = JSONObject().put("confirmId", confirmId),
            actor = scoped("scopedscoped0002"),
            ui = ui,
        )
        assertEquals(
            "confirmation_invalid", other.getString("outcome"),
        )
        assertEquals(
            "actor_mismatch", other.getString("confirmationResult"),
        )
        assertEquals(0, ui.launches)
        // The rightful actor can still consume it.
        val phase2 = run(
            request = JSONObject().put("confirmId", confirmId),
            actor = actor,
            ui = ui,
        )
        assertEquals(
            "persist_completed", phase2.getString("outcome"),
        )
    }

    @Test
    fun expiredAndDeniedConfirmationsRefused() {
        val actor = scoped()
        val now = System.currentTimeMillis()
        val pending = DikcizPolicy.createToolConfirmation(
            actorId = actor.policyKey,
            commandType = DikcizTaskerPersist.TYPE,
            bindingDigest = DikcizTaskerPersist.bindingDigest,
            summary = "test",
            nowMilliseconds = now,
        )!!
        assertEquals(now + 10 * 60 * 1000L, pending.expiresAt)
        // Pending past the 10-minute TTL: pruned, so refused as
        // not found (the record no longer exists to consume).
        assertEquals(
            DikcizPolicy.ConsumeResult.NOT_FOUND,
            DikcizPolicy.consumeToolConfirmation(
                pending.id, actor.policyKey,
                DikcizTaskerPersist.TYPE,
                DikcizTaskerPersist.bindingDigest,
                nowMilliseconds = now + 10 * 60 * 1000L + 1,
            ),
        )
        // Approved, then past the 120-second approved TTL. The
        // pruned record above is gone, so create a fresh one.
        val approved = DikcizPolicy.createToolConfirmation(
            actorId = actor.policyKey,
            commandType = DikcizTaskerPersist.TYPE,
            bindingDigest = DikcizTaskerPersist.bindingDigest,
            summary = "test",
        )!!
        DikcizPolicy.confirm(approved.id, "approve", ownerUi())
        val approvedAt = System.currentTimeMillis()
        assertEquals(
            DikcizPolicy.ConsumeResult.EXPIRED,
            DikcizPolicy.consumeToolConfirmation(
                approved.id, actor.policyKey,
                DikcizTaskerPersist.TYPE,
                DikcizTaskerPersist.bindingDigest,
                nowMilliseconds = approvedAt + 121_000L,
            ),
        )
        // Denied on the phone: gone.
        val denied = DikcizPolicy.createToolConfirmation(
            actorId = actor.policyKey,
            commandType = "otherCommand",
            bindingDigest = "digest",
            summary = "test",
        )!!
        DikcizPolicy.confirm(denied.id, "deny", ownerUi())
        assertEquals(
            DikcizPolicy.ConsumeResult.NOT_FOUND,
            DikcizPolicy.consumeToolConfirmation(
                denied.id, actor.policyKey, "otherCommand", "digest",
            ),
        )
        // Command and digest mismatches never consume.
        val bound = DikcizPolicy.createToolConfirmation(
            actorId = actor.policyKey,
            commandType = DikcizTaskerPersist.TYPE,
            bindingDigest = DikcizTaskerPersist.bindingDigest,
            summary = "test",
        )!!
        DikcizPolicy.confirm(bound.id, "approve", ownerUi())
        assertEquals(
            DikcizPolicy.ConsumeResult.COMMAND_MISMATCH,
            DikcizPolicy.consumeToolConfirmation(
                bound.id, actor.policyKey, "shell",
                DikcizTaskerPersist.bindingDigest,
            ),
        )
        assertEquals(
            DikcizPolicy.ConsumeResult.DIGEST_MISMATCH,
            DikcizPolicy.consumeToolConfirmation(
                bound.id, actor.policyKey,
                DikcizTaskerPersist.TYPE, "0".repeat(64),
            ),
        )
        assertEquals(
            DikcizPolicy.ConsumeResult.CONSUMED,
            DikcizPolicy.consumeToolConfirmation(
                bound.id, actor.policyKey,
                DikcizTaskerPersist.TYPE,
                DikcizTaskerPersist.bindingDigest,
            ),
        )
    }

    @Test
    fun ownerUiBypassesConfirmationIntentionally() {
        val ui = FakeUi(
            afterBack = mutableListOf("eu.psyb0t.dikciz.launcher"),
        )
        val result = run(actor = ownerUi(), ui = ui)
        assertEquals(
            "persist_completed", result.getString("outcome"),
        )
        assertEquals(0, DikcizPolicy.pendingConfirmationCount())
    }

    // ---- nesting ---------------------------------------------------

    @Test
    fun nestingInJobSequenceAndBatchRefused() {
        fun invalid(block: () -> Unit) {
            try {
                block()
                fail("expected nesting refusal")
            } catch (expected: DikcizAutomationRequestException) {
                assertEquals("validation_failed", expected.code)
            }
        }
        invalid {
            DikcizCommandJobs.validate(
                DikcizCommandJobs.TYPE_START,
                JSONObject()
                    .put("idempotencyKey", "persist-in-job")
                    .put(
                        "command",
                        JSONObject().put("type", "taskerPersist"),
                    ),
            )
        }
        invalid {
            DikcizSequence.validate(
                JSONObject().put(
                    "steps",
                    JSONArray().put(
                        JSONObject().put("type", "taskerPersist")
                            .put("request", JSONObject()),
                    ),
                ),
            )
        }
        invalid {
            DikcizBatch.validate(
                JSONObject().put(
                    "calls",
                    JSONArray().put(
                        JSONObject()
                            .put("type", "frecency_tasker_persist")
                            .put("request", JSONObject()),
                    ),
                ),
            )
        }
        // Defense in depth: a job-wrapped actor is refused by the
        // handler itself even if a wrapper validator is bypassed.
        val ui = FakeUi()
        val result = run(
            actor = DikcizActor.job("job-1", scoped()),
            ui = ui,
        )
        assertEquals("blocked", result.getString("outcome"))
        assertEquals(0, ui.launches)
    }

    // ---- visible sequence ------------------------------------------

    @Test
    fun unexpectedDialogAbortsWithoutBack() {
        val ui = FakeUi(
            dialog = "net.dinglisch.android.tasker " +
                "android.app.AlertDialog",
        )
        val result = run(ui = ui)
        assertEquals(
            "blocked_by_dialog", result.getString("outcome"),
        )
        assertEquals(false, result.get("persisted"))
        assertEquals(0, ui.backPresses)
    }

    @Test
    fun foregroundLeavingDuringSettleSendsNoBack() {
        // F1: Tasker is observed foreground, then the owner
        // switches away during the settle. The pre-Back
        // re-observation must stop the sequence with zero Back
        // presses instead of navigating the owner's other app.
        val ui = FakeUi(
            sleepHook = { foreground = "com.example.other" },
        )
        val result = run(ui = ui)
        assertEquals("blocked", result.getString("outcome"))
        assertEquals(false, result.get("persisted"))
        assertFalse(result.getBoolean("verifiedBackExit"))
        assertEquals(
            "com.example.other",
            result.getString("observedPackage"),
        )
        assertEquals(
            "foreground_left_tasker",
            result.getJSONArray("blockers").getString(0),
        )
        assertEquals(0, ui.backPresses)
    }

    @Test
    fun foregroundLeavingBeforeSecondBackIsExitObservation() {
        // Still in Tasker at the post-Back check, gone by the
        // pre-second-Back re-check: that is the observed exit,
        // and no second Back is sent into the other app.
        var sleepsSeen = 0
        val ui = FakeUi(
            afterBack = mutableListOf(
                DikcizBridges.TASKER_PACKAGE,
            ),
            sleepHook = {
                sleepsSeen += 1
                // Sleep 1 is the settle, sleep 2 the Back settle.
                if (sleepsSeen == 2) {
                    foreground = "com.example.other"
                }
            },
        )
        val result = run(ui = ui)
        assertEquals(
            "persist_completed", result.getString("outcome"),
        )
        assertTrue(result.getBoolean("verifiedBackExit"))
        assertEquals(1, result.getInt("backPresses"))
        assertEquals(1, ui.backPresses)
    }

    @Test
    fun unavailableDialogCheckAbortsWithoutBack() {
        // Fail closed: "could not look" is not "no dialog".
        val ui = FakeUi(dialogUnavailable = true)
        val result = run(ui = ui)
        assertEquals("blocked", result.getString("outcome"))
        assertEquals(false, result.get("persisted"))
        assertFalse(result.getBoolean("verifiedBackExit"))
        assertEquals(
            "dialog_check_unavailable",
            result.getJSONArray("blockers").getString(0),
        )
        assertEquals(0, ui.backPresses)

        // Same after a Back: no second Back blind.
        var sleepsSeen = 0
        val afterBackUi = FakeUi(
            afterBack = mutableListOf(
                DikcizBridges.TASKER_PACKAGE,
            ),
            sleepHook = {
                sleepsSeen += 1
                if (sleepsSeen == 2) dialogUnavailable = true
            },
        )
        val afterBackResult = run(ui = afterBackUi)
        assertEquals(
            "blocked", afterBackResult.getString("outcome"),
        )
        assertEquals(
            "dialog_check_unavailable",
            afterBackResult.getJSONArray("blockers").getString(0),
        )
        assertEquals(1, afterBackUi.backPresses)
    }

    @Test
    fun backStopsAfterFirstPressWhenForegroundLeftTasker() {
        val ui = FakeUi(
            afterBack = mutableListOf(
                "eu.psyb0t.dikciz.launcher",
                "com.example.other",
            ),
        )
        val result = run(ui = ui)
        assertEquals(
            "persist_completed", result.getString("outcome"),
        )
        assertEquals(1, ui.backPresses)
        assertEquals(
            "eu.psyb0t.dikciz.launcher",
            result.getString("observedPackage"),
        )
    }

    @Test
    fun secondBackOnlyWhenStillInTasker() {
        val ui = FakeUi(
            afterBack = mutableListOf(
                DikcizBridges.TASKER_PACKAGE,
                "eu.psyb0t.dikciz.launcher",
            ),
        )
        val result = run(ui = ui)
        assertEquals(
            "persist_completed", result.getString("outcome"),
        )
        assertEquals(2, ui.backPresses)

        val stuck = FakeUi(
            afterBack = mutableListOf(
                DikcizBridges.TASKER_PACKAGE,
                DikcizBridges.TASKER_PACKAGE,
            ),
        )
        val failed = run(ui = stuck)
        assertEquals(
            "failed_exit_tasker", failed.getString("outcome"),
        )
        assertEquals(false, failed.get("persisted"))
        assertFalse(failed.getBoolean("verifiedBackExit"))
        assertEquals(2, stuck.backPresses)
    }

    @Test
    fun failedOpenWhenTaskerNeverForeground() {
        val ui = FakeUi(foreground = "eu.psyb0t.dikciz.launcher")
        val result = run(
            request = JSONObject().put("timeoutMs", 5_000),
            ui = ui,
        )
        assertEquals(
            "failed_open_tasker", result.getString("outcome"),
        )
        assertEquals(false, result.get("persisted"))
        assertEquals(0, ui.backPresses)
    }

    @Test
    fun lockDuringSequenceStopsBeforeBack() {
        val ui = FakeUi(unlocked = false)
        val result = run(ui = ui)
        assertEquals("blocked", result.getString("outcome"))
        assertEquals(0, ui.launches)
        assertEquals(0, ui.backPresses)
    }
}
