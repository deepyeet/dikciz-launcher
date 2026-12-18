package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * T5 policy core: restrict-only evaluation, widening attempts,
 * protected recovery, fail-closed unknowns, rate/confirmation/
 * dry-run bindings, CAS authoring. Pure-logic only; storage paths
 * are exercised through the in-memory install hook.
 */
class DikcizT5Test {
    @After
    fun tearDown() {
        DikcizPolicy.resetForTest()
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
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

    private fun install(vararg rules: JSONObject): DikcizPolicy.Document {
        val validation = DikcizPolicy.validateDocument(document(*rules))
        assertTrue(
            "validation errors: ${validation.errors}",
            validation.errors.isEmpty(),
        )
        val parsed = requireNotNull(validation.document)
        DikcizPolicy.installForTest(parsed)
        return parsed
    }

    private fun owner() = DikcizActor.ownerUi("test")
    private fun script(vararg grants: String) =
        DikcizActor.script("s1", grants.toSet())

    private fun call(
        actor: DikcizActor,
        type: String,
        request: JSONObject? = null,
        readOnly: Boolean = false,
        family: String? = null,
    ) = DikcizPolicy.Call(
        actor, type, null, request, readOnly, family,
        DikcizCommandRegistry.selectors(type, request), safeMode = false,
    )

    private fun deniedCode(block: () -> Unit): String {
        try {
            block()
        } catch (exception: DikcizAutomationRequestException) {
            return exception.code
        }
        fail("expected denial")
        return ""
    }

    // ---- validation --------------------------------------------------

    @Test
    fun validationRejectsUnknownsAndDuplicates() {
        val unknownPredicate = DikcizPolicy.validateDocument(
            document(
                rule("a", "deny") {
                    put("commands", JSONArray(listOf("smsSend")))
                    put("when", JSONObject().put("moonPhase", "full"))
                },
            ),
        )
        assertTrue(unknownPredicate.errors.any { "moonPhase" in it })

        val unknownCommand = DikcizPolicy.validateDocument(
            document(
                rule("a", "deny") {
                    put("commands", JSONArray(listOf("launchMissiles")))
                },
            ),
        )
        assertTrue(unknownCommand.errors.any { "unknown command" in it })

        val unknownFamily = DikcizPolicy.validateDocument(
            document(
                rule("a", "deny") {
                    put("families", JSONArray(listOf("everything")))
                },
            ),
        )
        assertTrue(unknownFamily.errors.any { "unknown family" in it })

        val duplicate = DikcizPolicy.validateDocument(
            document(
                rule("a", "deny") {
                    put("commands", JSONArray(listOf("smsSend")))
                },
                rule("a", "deny") {
                    put("commands", JSONArray(listOf("torchControl")))
                },
            ),
        )
        assertTrue(duplicate.errors.any { "duplicate" in it })

        val unconditionalAllow = DikcizPolicy.validateDocument(
            document(
                rule("a", "allow") {
                    put("commands", JSONArray(listOf("smsSend")))
                },
            ),
        )
        assertTrue(unconditionalAllow.errors.any { "allow" in it })

        val wideningEffect = DikcizPolicy.validateDocument(
            document(
                rule("a", "grant") {
                    put("commands", JSONArray(listOf("smsSend")))
                },
            ),
        )
        assertTrue(wideningEffect.errors.any { "effect" in it })
    }

    @Test
    fun validationWarnsAboutActionTwin() {
        val validation = DikcizPolicy.validateDocument(
            document(
                rule("a", "deny") {
                    put("commands", JSONArray(listOf("smsSend")))
                },
            ),
        )
        assertTrue(validation.errors.isEmpty())
        assertTrue(
            validation.warnings.any { "sendSms" in it },
        )
    }

    @Test
    fun protectedTargetsRejectedForOwnerAllowedForOthers() {
        val ownerRule = DikcizPolicy.validateDocument(
            document(
                rule("a", "deny") {
                    put("commands", JSONArray(listOf("capabilities")))
                },
            ),
        )
        assertTrue(ownerRule.errors.any { "protected" in it })

        val scopedRule = DikcizPolicy.validateDocument(
            document(
                rule("a", "deny") {
                    put("commands", JSONArray(listOf("capabilities")))
                    put(
                        "actors",
                        JSONObject().put(
                            "kinds", JSONArray(listOf("scopedToken")),
                        ),
                    )
                },
            ),
        )
        assertTrue(scopedRule.errors.isEmpty())

        // config family contains undo recovery: owner targeting is
        // rejected, scoped targeting is fine.
        val familyOwner = DikcizPolicy.validateDocument(
            document(
                rule("a", "deny") {
                    put("families", JSONArray(listOf("config")))
                },
            ),
        )
        assertTrue(familyOwner.errors.any { "protected" in it })

        // Plain restart may be ruled; safe-mode entry may not.
        val plainRestart = DikcizPolicy.validateDocument(
            document(
                rule("a", "deny") {
                    put(
                        "commands",
                        JSONArray(
                            listOf(
                                JSONObject().put("type", "restart").put(
                                    "selectors",
                                    JSONObject().put("safeMode", "false"),
                                ),
                            ),
                        ),
                    )
                },
            ),
        )
        assertTrue(
            "errors: ${plainRestart.errors}",
            plainRestart.errors.isEmpty(),
        )
        val safeRestart = DikcizPolicy.validateDocument(
            document(
                rule("a", "deny") {
                    put("commands", JSONArray(listOf("restart")))
                },
            ),
        )
        assertTrue(safeRestart.errors.any { "protected" in it })
    }

    // ---- restrict-only / widening ------------------------------------

    @Test
    fun allowRuleNeverWidensGrant() {
        install(
            rule("allow-sms", "allow") {
                put("commands", JSONArray(listOf("smsSend")))
                put("when", JSONObject().put("screenOn", true))
            },
        )
        // Script without the sms grant is still grant-denied even
        // though policy would allow-with-conditions.
        val code = deniedCode {
            DikcizActorPipeline.requireCommand(
                script(), "smsSend",
                JSONObject().put("recipient", "+1").put("body", "hi"),
            )
        }
        assertEquals(DikcizActorPipeline.ERROR_DENIED, code)
    }

    @Test
    fun policyAuthoringCannotBeDelegated() {
        install()
        val scoped = DikcizActor.token(
            DikcizRemoteAccess(
                "bbbbbbbbbbbbbbbb", "scoped",
                setOf("command.policyUpdate", "command.policyGet"),
            ) { true },
        )
        assertFalse(
            DikcizRemotePolicy.permits(scoped.access!!, "policyUpdate", null),
        )
        assertEquals(
            DikcizActorPipeline.ERROR_DENIED,
            deniedCode {
                DikcizActorPipeline.requireCommand(
                    scoped, "policyUpdate", JSONObject(),
                )
            },
        )
        assertEquals(
            DikcizActorPipeline.ERROR_DENIED,
            deniedCode {
                DikcizActorPipeline.requireCommand(
                    script("commandPolicy"), "policyGet", JSONObject(),
                )
            },
        )
        assertEquals(
            DikcizActorPipeline.ERROR_DENIED,
            deniedCode {
                DikcizActorPipeline.requireCommand(
                    DikcizActor.htmlWidget("w1"), "policyGet", JSONObject(),
                )
            },
        )
        assertEquals(
            DikcizActorPipeline.ERROR_DENIED,
            deniedCode {
                DikcizActorPipeline.requireCommand(
                    DikcizActor.customApp("app1"), "policyGet", JSONObject(),
                )
            },
        )
        // Owner token may author; confirmation stays phone-only.
        val ownerToken = DikcizActor.token(
            DikcizRemoteAccess("owner", "owner", setOf("owner")) { true },
        )
        DikcizActorPipeline.requireCommand(
            ownerToken, "policyGet", JSONObject(),
        )
        assertEquals(
            DikcizActorPipeline.ERROR_DENIED,
            deniedCode {
                DikcizActorPipeline.requireCommand(
                    ownerToken, "policyConfirm", JSONObject(),
                )
            },
        )
    }

    @Test
    fun denyNarrowsOwnerTooAndProtectedStaysAvailable() {
        install(
            rule("no-sms", "deny") {
                put("families", JSONArray(listOf("smsSend")))
                put("reason", "no texts")
            },
            rule("no-caps-scoped", "deny") {
                put("commands", JSONArray(listOf("capabilities")))
                put(
                    "actors",
                    JSONObject().put(
                        "kinds", JSONArray(listOf("scopedToken")),
                    ),
                )
            },
        )
        assertEquals(
            DikcizPolicy.ERROR_DENIED,
            deniedCode {
                DikcizActorPipeline.requireCommand(
                    owner(), "smsSend",
                    JSONObject().put("recipient", "+1").put("body", "hi"),
                )
            },
        )
        // Protected recovery for the owner is never policy-denied.
        DikcizActorPipeline.requireCommand(
            owner(), "capabilities", JSONObject(),
        )
        DikcizActorPipeline.requireCommand(
            owner(), "policyGet", JSONObject(),
        )
        DikcizActorPipeline.requireCommand(
            owner(), "undoList", JSONObject(),
        )
        // Family rule covers the automation action twin.
        val decision = DikcizPolicy.evaluate(
            DikcizPolicy.Call(
                script("sendSms"), null, "sendSms",
                JSONObject().put("recipient", "+1"),
                readOnly = false, family = "smsSend",
                selectors = emptyMap(), safeMode = false,
            ),
            DikcizPolicy.Mode.PROBE,
        )
        assertFalse(decision.allowed)
        assertEquals(DikcizPolicy.ERROR_DENIED, decision.code)
    }

    // ---- context semantics -------------------------------------------

    @Test
    fun timeWindowWrapsMidnight() {
        val parsed = install(
            rule("night", "deny") {
                put("commands", JSONArray(listOf("torchControl")))
                put(
                    "when",
                    JSONObject().put(
                        "timeWindow",
                        JSONObject().put("from", "23:00").put("to", "06:00"),
                    ),
                )
            },
        )
        fun at(minutes: Int) = DikcizPolicy.evaluate(
            call(owner(), "torchControl"),
            DikcizPolicy.Mode.PROBE,
            document = parsed,
            contextOverrides = JSONObject().put("minutesOfDay", minutes),
        ).allowed
        assertFalse(at(23 * 60 + 30))
        assertFalse(at(5 * 60))
        assertTrue(at(12 * 60))
        assertTrue(at(6 * 60))
    }

    @Test
    fun unknownContextFailsClosedBothWays() {
        val denyParsed = install(
            rule("in-hand", "deny") {
                put("commands", JSONArray(listOf("tap")))
                put("when", JSONObject().put("phoneInHand", true))
            },
        )
        // No override and no attached context: phoneInHand unknown,
        // deny rule matches (fail closed).
        val unknown = DikcizPolicy.evaluate(
            call(owner(), "tap"), DikcizPolicy.Mode.PROBE,
            document = denyParsed,
        )
        assertFalse(unknown.allowed)
        val knownFalse = DikcizPolicy.evaluate(
            call(owner(), "tap"), DikcizPolicy.Mode.PROBE,
            document = denyParsed,
            contextOverrides = JSONObject().put("phoneInHand", false),
        )
        assertTrue(knownFalse.allowed)

        val allowParsed = install(
            rule("only-in-hand", "allow") {
                put("commands", JSONArray(listOf("tap")))
                put("when", JSONObject().put("phoneInHand", true))
            },
        )
        val allowUnknown = DikcizPolicy.evaluate(
            call(owner(), "tap"), DikcizPolicy.Mode.PROBE,
            document = allowParsed,
        )
        assertFalse(allowUnknown.allowed)
        val allowTrue = DikcizPolicy.evaluate(
            call(owner(), "tap"), DikcizPolicy.Mode.PROBE,
            document = allowParsed,
            contextOverrides = JSONObject().put("phoneInHand", true),
        )
        assertTrue(allowTrue.allowed)
    }

    @Test
    fun storedInvalidRuleDeniesEverythingButProtectedOwner() {
        val (parsed, degraded) = requireNotNull(
            DikcizPolicy.parseStored(
                """{"version":1,"rules":[{"id":"x","effect":"deny",""" +
                    """"commands":["smsSend"],"when":{"moonPhase":"full"}}]}""",
            ),
        )
        assertTrue(degraded != null)
        DikcizPolicy.installForTest(parsed)
        assertFalse(
            DikcizPolicy.evaluate(
                call(owner(), "torchControl"), DikcizPolicy.Mode.PROBE,
            ).allowed,
        )
        assertTrue(
            DikcizPolicy.evaluate(
                call(owner(), "policyGet"), DikcizPolicy.Mode.PROBE,
            ).allowed,
        )
    }

    // ---- requirements --------------------------------------------------

    @Test
    fun rateLimitCommitsOnceAndProbeNeverCommits() {
        install(
            rule("rate", "require") {
                put("commands", JSONArray(listOf("torchControl")))
                put(
                    "require",
                    JSONObject().put(
                        "rateLimit",
                        JSONObject().put("maxCalls", 2)
                            .put("windowSeconds", 60),
                    ),
                )
            },
        )
        val target = call(owner(), "torchControl")
        // Probes never consume.
        repeat(3) {
            assertTrue(
                DikcizPolicy.evaluate(target, DikcizPolicy.Mode.PROBE).allowed,
            )
        }
        DikcizPolicy.enforce(target, DikcizPolicy.Mode.EXECUTE)
        DikcizPolicy.enforce(target, DikcizPolicy.Mode.EXECUTE)
        assertEquals(
            DikcizPolicy.ERROR_REQUIREMENT,
            deniedCode {
                DikcizPolicy.enforce(target, DikcizPolicy.Mode.EXECUTE)
            },
        )
    }

    @Test
    fun confirmationBindingSingleUseAndActorBound() {
        install(
            rule("confirm-sms", "require") {
                put("commands", JSONArray(listOf("smsSend")))
                put(
                    "require",
                    JSONObject().put("ownerConfirmation", true),
                )
            },
        )
        val request = JSONObject().put("recipient", "+1").put("body", "hi")
        val target = call(script("commandComms"), "smsSend", request)
        val message = try {
            DikcizPolicy.enforce(target, DikcizPolicy.Mode.EXECUTE)
            fail("expected requirement denial")
            ""
        } catch (exception: DikcizAutomationRequestException) {
            assertEquals(DikcizPolicy.ERROR_REQUIREMENT, exception.code)
            exception.message.orEmpty()
        }
        val confirmationId = Regex("confirmationId ([0-9a-f-]{36})")
            .find(message)?.groupValues?.get(1)
        assertTrue("message: $message", confirmationId != null)

        // Different arguments are not covered by this confirmation.
        DikcizPolicy.confirm(confirmationId!!, "approve", owner())
        val other = call(
            script("commandComms"), "smsSend",
            JSONObject().put("recipient", "+2").put("body", "hi"),
        )
        assertEquals(
            DikcizPolicy.ERROR_REQUIREMENT,
            deniedCode {
                DikcizPolicy.enforce(other, DikcizPolicy.Mode.EXECUTE)
            },
        )
        // The bound call passes exactly once.
        DikcizPolicy.enforce(target, DikcizPolicy.Mode.EXECUTE)
        assertEquals(
            DikcizPolicy.ERROR_REQUIREMENT,
            deniedCode {
                DikcizPolicy.enforce(target, DikcizPolicy.Mode.EXECUTE)
            },
        )
    }

    @Test
    fun dryRunFirstBinding() {
        install(
            rule("dry-first", "require") {
                put("commands", JSONArray(listOf("configReplace")))
                put("require", JSONObject().put("dryRunFirst", true))
            },
        )
        val request = JSONObject().put("config", JSONObject().put("a", 1))
        val target = call(owner(), "configReplace", request)
        assertEquals(
            DikcizPolicy.ERROR_REQUIREMENT,
            deniedCode {
                DikcizPolicy.enforce(target, DikcizPolicy.Mode.EXECUTE)
            },
        )
        // Dry-run preview is not blocked by the requirement and
        // records the binding.
        val dry = call(
            owner(), "configReplace",
            JSONObject(request.toString()).put("dryRun", true),
        )
        DikcizPolicy.enforce(dry, DikcizPolicy.Mode.EXECUTE)
        DikcizPolicy.enforce(target, DikcizPolicy.Mode.EXECUTE)
        // Different arguments need their own dry run.
        val other = call(
            owner(), "configReplace",
            JSONObject().put("config", JSONObject().put("a", 2)),
        )
        assertEquals(
            DikcizPolicy.ERROR_REQUIREMENT,
            deniedCode {
                DikcizPolicy.enforce(other, DikcizPolicy.Mode.EXECUTE)
            },
        )
    }

    @Test
    fun snapshotRequirementUnmetWithoutSnapshot() {
        install(
            rule("snap", "require") {
                put("families", JSONArray(listOf("layoutMutation")))
                put(
                    "require",
                    JSONObject().put("snapshotWithinSeconds", 300),
                )
            },
        )
        val decision = DikcizPolicy.evaluate(
            call(owner(), "layoutApply", family = "layoutMutation"),
            DikcizPolicy.Mode.PROBE,
        )
        assertFalse(decision.allowed)
        assertEquals(DikcizPolicy.ERROR_REQUIREMENT, decision.code)
        assertTrue(
            decision.unmet.any {
                it.optString("requirement") == "snapshotWithinSeconds"
            },
        )
    }

    // ---- authoring CAS / emergency -------------------------------------

    @Test
    fun updateCasAndEmergencyPhoneOnly() {
        val empty = DikcizPolicy.emptyDocument()
        DikcizPolicy.installForTest(empty)
        val next = document(
            rule("a", "deny") {
                put("commands", JSONArray(listOf("smsSend")))
            },
        )
        // Stale revision conflicts.
        assertEquals(
            DikcizPolicy.ERROR_CONFLICT,
            deniedCode {
                DikcizPolicy.updateDocument(
                    next, "sha256:stale", owner(),
                ) { }
            },
        )
        val result = DikcizPolicy.updateDocument(
            next, empty.revision, owner(),
        ) { }
        assertEquals(1, result.optInt("ruleCount"))

        // Emergency toggle is sensitive admin: scoped token denied,
        // owner token allowed (no fieldClass fragmentation).
        val emergency = JSONObject(next.toString())
            .put("emergencyDisabled", true)
        val scopedToken = DikcizActor.token(
            DikcizRemoteAccess(
                "scoped", "scoped", setOf("launcher.edit.v6"),
            ) { true },
        )
        assertEquals(
            DikcizActorPipeline.ERROR_DENIED,
            deniedCode {
                DikcizPolicy.updateDocument(
                    emergency, result.optString("revision"), scopedToken,
                ) { }
            },
        )
        val ownerToken = DikcizActor.token(
            DikcizRemoteAccess("owner", "owner", setOf("owner")) { true },
        )
        val toggled = DikcizPolicy.updateDocument(
            emergency, result.optString("revision"), ownerToken,
        ) { }
        assertTrue(toggled.optBoolean("emergencyDisabled"))
        // Emergency disabled: evaluation is skipped entirely.
        assertTrue(
            DikcizPolicy.evaluate(
                call(owner(), "smsSend"), DikcizPolicy.Mode.PROBE,
            ).allowed,
        )
    }

    @Test
    fun emergencyToggleWorksOverDegradedRules() {
        val (parsed, _) = requireNotNull(
            DikcizPolicy.parseStored(
                """{"version":1,"rules":[{"id":"x","effect":"deny",""" +
                    """"commands":["smsSend"],"when":{"moonPhase":"full"}}]}""",
            ),
        )
        DikcizPolicy.installForTest(parsed)
        val document = DikcizPolicy.policyGet().getJSONObject("document")
        document.put("emergencyDisabled", true)
        val result = DikcizPolicy.updateDocument(
            document, parsed.revision, owner(),
        ) { }
        assertTrue(result.optBoolean("emergencyDisabled"))
        assertTrue(
            DikcizPolicy.evaluate(
                call(owner(), "torchControl"), DikcizPolicy.Mode.PROBE,
            ).allowed,
        )
    }

    @Test
    fun revisionIsCanonical() {
        val a = JSONObject(
            """{"version":1,"rules":[],"emergencyDisabled":false}""",
        )
        val b = JSONObject(
            """{"emergencyDisabled":false,"rules":[],"version":1}""",
        )
        assertEquals(
            DikcizPolicy.revisionOf(a), DikcizPolicy.revisionOf(b),
        )
    }
}
