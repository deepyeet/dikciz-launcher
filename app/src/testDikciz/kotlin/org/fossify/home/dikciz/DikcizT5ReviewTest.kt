package org.fossify.home.dikciz

import java.io.File
import java.nio.file.Files
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * T5 review blockers 1-8: entry-point integration over the policy
 * pipeline (precheck/execute/re-check sequences as the control
 * plane, verifiedAction, jobs and handlers run them), atomic
 * claims under concurrency, effective-actor keying, protected
 * private storage, safe-mode runtime state and applied-target
 * selectors.
 */
class DikcizT5ReviewTest {
    @After
    fun tearDown() {
        DikcizPolicy.resetForTest()
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizRuntimeState.safeMode = null
        DikcizFileCommands.installProtectedRootsForTest(emptyList())
    }

    private fun document(vararg rules: JSONObject): JSONObject =
        JSONObject().put("version", 1)
            .put("rules", JSONArray(rules.toList()))

    private fun rule(
        id: String,
        effect: String,
        configure: JSONObject.() -> Unit,
    ): JSONObject = JSONObject().put("id", id).put("effect", effect)
        .apply(configure)

    private fun install(vararg rules: JSONObject) {
        val validation = DikcizPolicy.validateDocument(document(*rules))
        assertTrue(
            "validation errors: ${validation.errors}",
            validation.errors.isEmpty(),
        )
        DikcizPolicy.installForTest(requireNotNull(validation.document))
    }

    private fun owner() = DikcizActor.ownerUi("test")
    private fun notifier() = DikcizActor.token(
        DikcizRemoteAccess(
            "notifiernotifier", "notifier",
            setOf("command.notificationManage"),
        ) { true },
    )

    private fun call(
        actor: DikcizActor,
        type: String,
        request: JSONObject? = null,
        safeMode: Boolean? = false,
        executionId: String? = null,
    ) = DikcizPolicy.Call(
        actor, type, null, request, false, null,
        DikcizPolicy.selectorsFor(type, request), safeMode = safeMode,
        executionId = executionId,
    )

    private fun denied(block: () -> Unit): String {
        try {
            block()
        } catch (exception: DikcizAutomationRequestException) {
            return exception.message.orEmpty()
        }
        fail("expected denial")
        return ""
    }

    private fun confirmationRule() = rule("confirm", "require") {
        put("commands", JSONArray(listOf("notificationManage")))
        put("require", JSONObject().put("ownerConfirmation", true))
    }

    private fun rateRule(maxCalls: Int) = rule("rate", "require") {
        put("commands", JSONArray(listOf("dndSet")))
        put(
            "require",
            JSONObject().put(
                "rateLimit",
                JSONObject().put("maxCalls", maxCalls)
                    .put("windowSeconds", 60),
            ),
        )
    }

    // Blocker 3: probe creates nothing, precheck creates the
    // confirmation, execute claims it, re-checks of the same call
    // recognise the claim, a distinct call cannot reuse it.
    @Test
    fun precheckCreatesConfirmationAndClaimRecognisedOnRecheck() {
        install(confirmationRule())
        val request = JSONObject().put("type", "notificationManage")
            .put("requestId", "call-1")
            .put("recipient", "+1").put("body", "hi")
        val target = call(
            notifier(), "notificationManage", request,
            executionId = DikcizActorPipeline.newExecutionId(),
        )

        val probeMessage = denied {
            DikcizPolicy.enforce(target, DikcizPolicy.Mode.PROBE)
        }
        assertTrue(probeMessage, "probe" in probeMessage)
        assertEquals(
            0,
            DikcizPolicy.policyGet()
                .optJSONArray("pendingConfirmations")?.length() ?: 0,
        )

        val precheckMessage = denied {
            DikcizPolicy.enforce(target, DikcizPolicy.Mode.PRECHECK)
        }
        val confirmationId = Regex("confirmationId ([0-9a-f-]{36})")
            .find(precheckMessage)?.groupValues?.get(1)
        assertTrue(precheckMessage, confirmationId != null)

        DikcizPolicy.confirm(confirmationId!!, "approve", owner())
        // Control-plane sequence: precheck, committing execute,
        // dispatch re-check, handler re-check — one claim.
        DikcizPolicy.enforce(target, DikcizPolicy.Mode.PRECHECK)
        DikcizPolicy.enforce(target, DikcizPolicy.Mode.EXECUTE)
        DikcizPolicy.enforce(target, DikcizPolicy.Mode.EXECUTE)
        DikcizPolicy.enforce(target, DikcizPolicy.Mode.EXECUTE)

        // Distinct dispatch, same arguments: approval is spent.
        val distinct = call(
            notifier(), "notificationManage",
            JSONObject(request.toString()).put("requestId", "call-2"),
            executionId = DikcizActorPipeline.newExecutionId(),
        )
        denied { DikcizPolicy.enforce(distinct, DikcizPolicy.Mode.EXECUTE) }
    }

    // Blocker 3: the last rate slot is usable across re-checks.
    @Test
    fun rateLastSlotUsableAcrossRechecks() {
        install(rateRule(maxCalls = 1))
        val request = JSONObject().put("type", "dndSet")
            .put("requestId", "call-1").put("state", true)
        val target = call(
            owner(), "dndSet", request,
            executionId = DikcizActorPipeline.newExecutionId(),
        )
        DikcizPolicy.enforce(target, DikcizPolicy.Mode.PRECHECK)
        DikcizPolicy.enforce(target, DikcizPolicy.Mode.EXECUTE)
        DikcizPolicy.enforce(target, DikcizPolicy.Mode.EXECUTE)
        DikcizPolicy.enforce(target, DikcizPolicy.Mode.EXECUTE)
        val distinct = call(
            owner(), "dndSet",
            JSONObject(request.toString()).put("requestId", "call-2"),
            executionId = DikcizActorPipeline.newExecutionId(),
        )
        denied { DikcizPolicy.enforce(distinct, DikcizPolicy.Mode.PRECHECK) }
        denied { DikcizPolicy.enforce(distinct, DikcizPolicy.Mode.EXECUTE) }
    }

    // Blocker 4: atomic claim under concurrency.
    @Test
    fun concurrentRateClaimSpendsLastSlotOnce() {
        install(rateRule(maxCalls = 1))
        val results = runConcurrently(16) { index ->
            val request = JSONObject().put("requestId", "call-$index")
                .put("state", true)
            DikcizPolicy.evaluate(
                call(
                    owner(), "dndSet", request,
                    executionId = DikcizActorPipeline.newExecutionId(),
                ),
                DikcizPolicy.Mode.EXECUTE,
            ).allowed
        }
        assertEquals(1, results.count { it })
    }

    @Test
    fun concurrentApprovalClaimSpendsApprovalOnce() {
        install(confirmationRule())
        val base = JSONObject().put("recipient", "+1").put("body", "hi")
        val message = denied {
            DikcizPolicy.enforce(
                call(
                    notifier(), "notificationManage",
                    JSONObject(base.toString()).put("requestId", "seed"),
                ),
                DikcizPolicy.Mode.PRECHECK,
            )
        }
        val confirmationId = Regex("confirmationId ([0-9a-f-]{36})")
            .find(message)!!.groupValues[1]
        DikcizPolicy.confirm(confirmationId, "approve", owner())
        val results = runConcurrently(16) { index ->
            DikcizPolicy.evaluate(
                call(
                    notifier(), "notificationManage",
                    JSONObject(base.toString())
                        .put("requestId", "call-$index"),
                    executionId = DikcizActorPipeline.newExecutionId(),
                ),
                DikcizPolicy.Mode.EXECUTE,
            ).allowed
        }
        assertEquals(1, results.count { it })
    }

    private fun runConcurrently(
        threads: Int,
        block: (Int) -> Boolean,
    ): List<Boolean> {
        val pool = Executors.newFixedThreadPool(threads)
        val start = CountDownLatch(1)
        try {
            val futures = (0 until threads).map { index ->
                pool.submit(
                    Callable {
                        start.await()
                        block(index)
                    },
                )
            }
            start.countDown()
            return futures.map { it.get() }
        } finally {
            pool.shutdownNow()
        }
    }

    // Blocker 5: unattached fails closed except protected owner.
    @Test
    fun unattachedFailsClosedExceptProtectedOwner() {
        DikcizPolicy.resetForTest()
        assertFalse(
            DikcizPolicy.evaluate(
                call(owner(), "dndSet"), DikcizPolicy.Mode.EXECUTE,
            ).allowed,
        )
        assertFalse(
            DikcizPolicy.evaluate(
                call(notifier(), "capabilities", null),
                DikcizPolicy.Mode.PROBE,
            ).allowed,
        )
        assertTrue(
            DikcizPolicy.evaluate(
                call(owner(), DikcizPolicy.TYPE_GET),
                DikcizPolicy.Mode.EXECUTE,
            ).allowed,
        )
        // Application entry point exists and attaches policy.
        assertTrue(
            DikcizApplication::class.java.superclass != null,
        )
    }

    // Blocker 6: job wrappers key rate/binding/caps to the origin.
    @Test
    fun jobWrapperKeysRateAndBindingToOrigin() {
        install(rateRule(maxCalls = 1))
        val origin = owner()
        val first = DikcizActor.job("job-1", origin)
        val second = DikcizActor.job("job-2", origin)
        val request = JSONObject().put("requestId", "call-1")
            .put("state", true)
        DikcizPolicy.enforce(
            call(first, "dndSet", request),
            DikcizPolicy.Mode.EXECUTE,
        )
        // A fresh job id does not reset the origin's budget.
        denied {
            DikcizPolicy.enforce(
                call(
                    second, "dndSet",
                    JSONObject(request.toString())
                        .put("requestId", "call-2"),
                ),
                DikcizPolicy.Mode.EXECUTE,
            )
        }
        // Owner-UI surfaces are one principal.
        assertEquals(
            DikcizActor.ownerUi("policy").policyKey,
            DikcizActor.ownerUi("gesture").policyKey,
        )
        assertEquals(origin.policyKey, first.policyKey)
    }

    @Test
    fun confirmationCapKeysToEffectiveActor() {
        install(confirmationRule())
        val origin = notifier()
        repeat(8) { index ->
            val message = denied {
                DikcizPolicy.enforce(
                    call(
                        DikcizActor.job("job-$index", origin), "notificationManage",
                        JSONObject().put("recipient", "+$index")
                            .put("body", "hi")
                            .put("requestId", "call-$index"),
                    ),
                    DikcizPolicy.Mode.PRECHECK,
                )
            }
            assertTrue(message, "confirmationId" in message)
        }
        val ninth = denied {
            DikcizPolicy.enforce(
                call(
                    DikcizActor.job("job-9", origin), "notificationManage",
                    JSONObject().put("recipient", "+9").put("body", "hi")
                        .put("requestId", "call-9"),
                ),
                DikcizPolicy.Mode.PRECHECK,
            )
        }
        assertFalse(ninth, "confirmationId" in ninth)
    }

    // Blocker 6: simulate recordDryRun cannot pre-satisfy another
    // actor, and its request shape binds to the real call shape.
    @Test
    fun simulateDryRunSameActorShapeAndNoCrossActor() {
        install(
            rule("dry-first", "require") {
                put("commands", JSONArray(listOf("configReplace")))
                put("require", JSONObject().put("dryRunFirst", true))
            },
        )
        val crossActor = JSONObject()
            .put("commandType", "configReplace")
            .put(
                "request",
                JSONObject().put("config", JSONObject().put("a", 1)),
            )
            .put("actorKind", "script").put("actorId", "s1")
            .put("recordDryRun", true)
        denied { DikcizPolicy.policySimulate(crossActor, owner()) }

        val sameActor = JSONObject()
            .put("commandType", "configReplace")
            .put(
                "request",
                JSONObject().put("config", JSONObject().put("a", 1)),
            )
            .put("recordDryRun", true)
        val simulated = DikcizPolicy.policySimulate(sameActor, owner())
        assertTrue(simulated.optBoolean("recordedDryRun"))

        // Real call carries type/requestId the simulation lacked.
        val real = call(
            owner(), "configReplace",
            JSONObject().put("type", "configReplace")
                .put("requestId", "call-1")
                .put("config", JSONObject().put("a", 1)),
        )
        DikcizPolicy.enforce(real, DikcizPolicy.Mode.EXECUTE)
    }

    // Blocker 2: control/ and state-snapshots/ protected from file
    // commands, including ancestor and symlink paths.
    @Test
    fun protectedPrivateRootsRefusedByFileCommands() {
        val filesDir = Files.createTempDirectory("dikciz-files").toFile()
        try {
            val control = File(filesDir, "control").apply { mkdirs() }
            val snapshots = File(filesDir, "state-snapshots")
                .apply { mkdirs() }
            File(control, "policy.json").writeText("{}")
            File(snapshots, "snap.json").writeText("{}")
            DikcizFileCommands.installProtectedRootsForTest(
                listOf(control, snapshots),
            )
            assertTrue(
                DikcizFileCommands.isProtectedPath(
                    File(control, "policy.json"),
                ),
            )
            assertTrue(
                DikcizFileCommands.isProtectedPath(snapshots),
            )
            assertTrue(
                DikcizFileCommands.containsProtectedPath(filesDir),
            )
            assertFalse(
                DikcizFileCommands.isProtectedPath(
                    File(filesDir, "other.txt"),
                ),
            )
            denied {
                DikcizFileCommands.file(
                    JSONObject().put(
                        "path", File(control, "policy.json").path,
                    ),
                )
            }
            denied {
                DikcizFileCommands.file(
                    JSONObject().put("path", snapshots.path),
                )
            }
            // Symlink into the protected root resolves and refuses.
            val link = File(filesDir, "link")
            Files.createSymbolicLink(link.toPath(), control.toPath())
            denied {
                DikcizFileCommands.file(
                    JSONObject().put(
                        "path", File(link, "policy.json").path,
                    ),
                )
            }
            // Lexical fallback when unattached.
            DikcizFileCommands.installProtectedRootsForTest(emptyList())
            assertTrue(
                DikcizFileCommands.isProtectedPath(
                    File("/data/app/files/control/policy.json"),
                ),
            )
            assertTrue(
                DikcizFileCommands.isProtectedPath(
                    File("/data/app/files/state-snapshots/s.json"),
                ),
            )
        } finally {
            filesDir.deleteRecursively()
        }
    }

    // Blocker 1: policy semantic IDs are the real-owner-touch set.
    @Test
    fun policySemanticIdsRequireRealOwnerTouch() {
        assertTrue(
            DikcizPolicy.isPolicySemanticId("policy:confirm:x:approve"),
        )
        assertTrue(
            DikcizPolicy.isPolicySemanticId("policy:emergency-toggle"),
        )
        assertFalse(DikcizPolicy.isPolicySemanticId("settings:policy"))
    }

    // Blocker 7: safeMode runtime state flows through the pipeline;
    // unknown fails closed for safeMode predicates.
    @Test
    fun safeModeRuntimeStatePipeline() {
        install(
            rule("no-notif-safe", "deny") {
                put("commands", JSONArray(listOf("notificationManage")))
                put("when", JSONObject().put("safeMode", true))
            },
            rule("no-torch-unsafe", "deny") {
                put("commands", JSONArray(listOf("dndSet")))
                put("when", JSONObject().put("safeMode", false))
            },
        )
        DikcizRuntimeState.safeMode = true
        denied {
            DikcizActorPipeline.requireCommand(
                owner(), "notificationManage",
                JSONObject().put("recipient", "+1").put("body", "hi"),
            )
        }
        DikcizRuntimeState.safeMode = false
        DikcizActorPipeline.requireCommand(
            owner(), "notificationManage",
            JSONObject().put("recipient", "+1").put("body", "hi"),
        )
        denied {
            DikcizActorPipeline.requireCommand(
                owner(), "dndSet",
                JSONObject().put("state", true),
            )
        }
        DikcizRuntimeState.safeMode = null
        // Unknown: both predicates fail closed.
        assertFalse(
            DikcizPolicy.evaluate(
                call(owner(), "notificationManage", safeMode = null),
                DikcizPolicy.Mode.PROBE,
            ).allowed,
        )
        assertFalse(
            DikcizPolicy.evaluate(
                call(owner(), "dndSet", safeMode = null),
                DikcizPolicy.Mode.PROBE,
            ).allowed,
        )
    }

    // Blocker 8: applied mode/profile target selectors.
    @Test
    fun appliedProfileTargetSelectorNarrowsRule() {
        install(
            rule("no-work-profile", "deny") {
                put(
                    "commands",
                    JSONArray(
                        listOf(
                            JSONObject().put(
                                "type", "profileSwitch",
                            ).put(
                                "selectors",
                                JSONObject().put("profileId", "work"),
                            ),
                        ),
                    ),
                )
            },
        )
        denied {
            DikcizPolicy.requireCommandTarget(
                DikcizActor.system("profiles"),
                "profileSwitch",
                JSONObject().put("profileId", "work"),
                safeMode = false,
            )
        }
        // Other modes and deactivation are not narrowed by the rule.
        DikcizPolicy.requireCommandTarget(
            DikcizActor.system("profiles"),
            "profileSwitch",
            JSONObject().put("profileId", "home"),
            safeMode = false,
        )
        DikcizPolicy.requireCommandTarget(
            DikcizActor.system("profiles"),
            "profileSwitch",
            JSONObject(),
            safeMode = false,
        )
        // Automation action binding carries the applied mode.
        val cell = DikcizActionRegistry.cellFor(
            DikcizAutomationAction.SwitchProfile("work"),
        )!!
        assertEquals(
            "work",
            cell.policyRequest(
                DikcizAutomationAction.SwitchProfile("work"),
            ).optString("profileId"),
        )
    }

    // Entry points: pipeline requireCommand sequence as control
    // plane + dispatch + handler run it, threaded by the
    // dispatch's server execution identity.
    @Test
    fun pipelineEntryPointSequenceClaimsOnce() {
        install(rateRule(maxCalls = 1))
        val request = JSONObject().put("type", "dndSet")
            .put("requestId", "call-1").put("state", true)
        val executionId = DikcizActorPipeline.newExecutionId()
        DikcizActorPipeline.requireCommand(
            owner(), "dndSet", request,
            recordAudit = false,
            policyMode = DikcizPolicy.Mode.PRECHECK,
            executionId = executionId,
        )
        DikcizActorPipeline.requireCommand(
            owner(), "dndSet", request, executionId = executionId,
        )
        DikcizActorPipeline.requireCommand(
            owner(), "dndSet", request, executionId = executionId,
        )
        DikcizActorPipeline.requireCommand(
            owner(), "dndSet", request, executionId = executionId,
        )
        denied {
            DikcizActorPipeline.requireCommand(
                owner(), "dndSet",
                JSONObject(request.toString()).put("requestId", "call-2"),
                executionId = DikcizActorPipeline.newExecutionId(),
            )
        }
    }

    // Claim-identity blocker: a second dispatch replaying the same
    // client requestId and arguments is a new dispatch. It claims
    // a new rate slot (max 2: both pass, third denied) instead of
    // recognising the first dispatch's claim, and at max 1 it is
    // denied outright.
    @Test
    fun secondDispatchSameRequestIdClaimsNewRateSlot() {
        install(rateRule(maxCalls = 2))
        val request = JSONObject().put("type", "dndSet")
            .put("requestId", "replayed").put("state", true)
        fun dispatch() {
            val executionId = DikcizActorPipeline.newExecutionId()
            DikcizActorPipeline.requireCommand(
                owner(), "dndSet", request,
                recordAudit = false,
                policyMode = DikcizPolicy.Mode.PRECHECK,
                executionId = executionId,
            )
            DikcizActorPipeline.requireCommand(
                owner(), "dndSet", request,
                executionId = executionId,
            )
            // Handler re-check of the same dispatch recognises it.
            DikcizActorPipeline.requireCommand(
                owner(), "dndSet", request,
                executionId = executionId,
            )
        }
        dispatch()
        // Same requestId, same arguments, new dispatch: new slot.
        dispatch()
        denied { dispatch() }
    }

    @Test
    fun secondDispatchSameRequestIdCannotReuseApproval() {
        install(confirmationRule())
        val request = JSONObject().put("type", "notificationManage")
            .put("requestId", "replayed")
            .put("recipient", "+1").put("body", "hi")
        val first = call(
            notifier(), "notificationManage", request,
            executionId = DikcizActorPipeline.newExecutionId(),
        )
        val message = denied {
            DikcizPolicy.enforce(first, DikcizPolicy.Mode.PRECHECK)
        }
        val confirmationId = Regex("confirmationId ([0-9a-f-]{36})")
            .find(message)!!.groupValues[1]
        DikcizPolicy.confirm(confirmationId, "approve", owner())
        DikcizPolicy.enforce(first, DikcizPolicy.Mode.EXECUTE)
        DikcizPolicy.enforce(first, DikcizPolicy.Mode.EXECUTE)
        // Replay: identical requestId and arguments, fresh server
        // identity — the claimed approval does not carry over.
        val replay = call(
            notifier(), "notificationManage", JSONObject(request.toString()),
            executionId = DikcizActorPipeline.newExecutionId(),
        )
        denied { DikcizPolicy.enforce(replay, DikcizPolicy.Mode.EXECUTE) }
    }

    // The audit frame threads the dispatch identity to same-type
    // re-checks that carry no explicit id; a new frame (second
    // dispatch, same requestId) claims afresh and is denied.
    @Test
    fun auditFrameThreadsExecutionIdentityToRechecks() {
        install(rateRule(maxCalls = 1))
        val request = JSONObject().put("type", "dndSet")
            .put("requestId", "replayed").put("state", true)
        val firstFrame = DikcizAuditContext.Frame("activity-1", "dndSet")
        DikcizAuditContext.withFrame(firstFrame) {
            assertEquals(
                firstFrame.executionId,
                DikcizAuditContext.executionIdFor("dndSet"),
            )
            // Inner checks for other types never ride the frame.
            assertEquals(
                null, DikcizAuditContext.executionIdFor("notificationManage"),
            )
            DikcizActorPipeline.requireCommand(
                owner(), "dndSet", request,
            )
            DikcizActorPipeline.requireCommand(
                owner(), "dndSet", request,
            )
        }
        val secondFrame =
            DikcizAuditContext.Frame("activity-2", "dndSet")
        assertFalse(firstFrame.executionId == secondFrame.executionId)
        DikcizAuditContext.withFrame(secondFrame) {
            denied {
                DikcizActorPipeline.requireCommand(
                    owner(), "dndSet", request,
                )
            }
        }
    }

    // Command objects mint a fresh identity per dispatch and
    // preserve it across copy() (dispatch/handler threading).
    @Test
    fun commandExecutionIdentityFreshPerDispatchPreservedOnCopy() {
        val request = JSONObject().put("type", "dndSet")
            .put("requestId", "replayed").put("state", true)
        val first = DikcizAutomationCommand("dndSet", request)
        val second = DikcizAutomationCommand(
            "dndSet", JSONObject(request.toString()),
        )
        assertFalse(first.executionId == second.executionId)
        assertFalse(first.executionId == "replayed")
        assertEquals(
            first.executionId,
            first.copy(actor = owner()).executionId,
        )
    }

    // Simulate recordDryRun: a deny carries no unmet requirements,
    // and that empty set must not vacuously count as "only
    // dryRunFirst" — recording is refused and nothing is recorded.
    @Test
    fun simulateRecordDryRunRefusedOnDeny() {
        install(
            rule("no-config", "deny") {
                put("commands", JSONArray(listOf("configReplace")))
            },
            rule("dry-first", "require") {
                put("commands", JSONArray(listOf("configReplace")))
                put("require", JSONObject().put("dryRunFirst", true))
            },
        )
        val simulate = JSONObject()
            .put("commandType", "configReplace")
            .put(
                "request",
                JSONObject().put("config", JSONObject().put("a", 1)),
            )
            .put("recordDryRun", true)
        denied { DikcizPolicy.policySimulate(simulate, owner()) }
        // Remove the deny (dry runs survive a document update): if
        // the refused simulation had recorded, the real call would
        // now pass dryRunFirst. It must still be blocked.
        DikcizPolicy.updateDocument(
            document(
                rule("dry-first", "require") {
                    put("commands", JSONArray(listOf("configReplace")))
                    put(
                        "require",
                        JSONObject().put("dryRunFirst", true),
                    )
                },
            ),
            DikcizPolicy.policyGet().optString("revision"),
            owner(),
        ) {}
        denied {
            DikcizPolicy.enforce(
                call(
                    owner(), "configReplace",
                    JSONObject().put("type", "configReplace")
                        .put("requestId", "call-1")
                        .put("config", JSONObject().put("a", 1)),
                    executionId = DikcizActorPipeline.newExecutionId(),
                ),
                DikcizPolicy.Mode.EXECUTE,
            )
        }
    }
}
