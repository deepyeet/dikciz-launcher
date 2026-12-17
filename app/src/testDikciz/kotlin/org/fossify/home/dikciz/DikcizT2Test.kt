package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.Before

/** T2: verified actions, layout batch, change feed, catalogue, cards. */
class DikcizT2Test {
    @Before
    fun installEmptyPolicy() {
        // Policy fails closed unattached; production attaches in
        // Application.onCreate, tests install the empty document.
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
    }

    private fun expectInvalid(block: () -> Unit) {
        try {
            block()
            fail("expected validation failure")
        } catch (_: DikcizAutomationRequestException) {
            // expected
        }
    }

    @Test
    fun verifiedInnerAllowlistExcludesPrivilegedAndNested() {
        for (type in listOf(
            "shell", "androidApiInvoke", "configReplace", "remoteTokens",
            "verifiedAction", "jobCreate",
        )) {
            expectInvalid {
                DikcizVerifiedAction.validate(
                    JSONObject()
                        .put("action", JSONObject().put("type", type))
                        .put(
                            "postcondition",
                            JSONObject().put("kind", "launcherPage")
                                .put("pageId", "home"),
                        ),
                )
            }
        }
        // appAction is launch/appInfo only.
        expectInvalid {
            DikcizVerifiedAction.validate(
                JSONObject()
                    .put(
                        "action",
                        JSONObject().put("type", "appAction")
                            .put(
                                "request",
                                JSONObject().put("action", "uninstall"),
                            ),
                    )
                    .put(
                        "postcondition",
                        JSONObject().put("kind", "launcherPage")
                            .put("pageId", "home"),
                    ),
            )
        }
    }

    @Test
    fun coarseForegroundNeverVerifies() {
        val postcondition = JSONObject().put("kind", "foregroundPackage")
            .put("packageName", "com.example")
        val coarse = JSONObject().put(
            "foreground",
            JSONObject().put("package", "com.example")
                .put("source", "usage").put("confidence", "coarse"),
        )
        val observation = DikcizVerifiedAction.evaluate(
            postcondition, coarse, null, null, null, null,
        )
        assertTrue(observation.holds)
        assertFalse(observation.verifiable)
        val exact = JSONObject().put(
            "foreground",
            JSONObject().put("package", "com.example")
                .put("source", "accessibility").put("confidence", "exact"),
        )
        assertTrue(
            DikcizVerifiedAction.evaluate(
                postcondition, exact, null, null, null, null,
            ).verifiable,
        )
    }

    @Test
    fun unavailableAccessibilityIsUnverifiable() {
        val observation = DikcizVerifiedAction.evaluate(
            JSONObject().put("kind", "accessibilityNodePresent")
                .put("text", "OK"),
            JSONObject(), null, null, null, null,
        )
        assertFalse(observation.holds)
        assertFalse(observation.verifiable)
    }

    @Test
    fun configRevisionChangedPostcondition() {
        val sections = JSONObject().put(
            "launcher",
            JSONObject().put("configRevision", "rev-b"),
        )
        val postcondition = JSONObject().put("kind", "configRevision")
            .put("changedFromActionStart", true)
        assertTrue(
            DikcizVerifiedAction.evaluate(
                postcondition, sections, null, null, null, "rev-a",
            ).holds,
        )
        assertFalse(
            DikcizVerifiedAction.evaluate(
                postcondition, sections, null, null, null, "rev-b",
            ).holds,
        )
    }

    @Test
    fun layoutApplyRequiresCasAndBoundsOperations() {
        expectInvalid {
            DikcizLayoutApply.validate(
                JSONObject().put(
                    "operations",
                    JSONArray().put(JSONObject().put("op", "selectPage")
                        .put("pageId", "home")),
                ),
            )
        }
        expectInvalid {
            DikcizLayoutApply.validate(
                JSONObject().put("expectedConfigRevision", "rev")
                    .put("operations", JSONArray()),
            )
        }
        // Provider widget add is not atomic and is rejected.
        expectInvalid {
            DikcizLayoutApply.validate(
                JSONObject().put("expectedConfigRevision", "rev")
                    .put(
                        "operations",
                        JSONArray().put(
                            JSONObject().put("op", "widgetAdd")
                                .put("widgetType", "provider"),
                        ),
                    ),
            )
        }
        DikcizLayoutApply.validate(
            JSONObject().put("expectedConfigRevision", "rev")
                .put(
                    "operations",
                    JSONArray().put(
                        JSONObject().put("op", "pageRename")
                            .put("pageId", "home").put("title", "Home"),
                    ),
                ),
        )
    }

    @Test
    fun layoutOperationsMapToExistingCommandsForN1() {
        val (type, request) = DikcizLayoutApply.innerCommand(
            JSONObject().put("op", "pageRename")
                .put("pageId", "home").put("title", "Home"),
        )
        assertEquals("pageManage", type)
        assertEquals("rename", request.getString("action"))
        assertEquals(
            "addWidget",
            DikcizLayoutApply.innerCommand(
                JSONObject().put("op", "widgetAdd")
                    .put("widgetType", "html"),
            ).first,
        )
    }

    @Test
    fun scriptGrantsDoNotWidenIntoT2() {
        val legacy = DikcizActor.script(
            "legacy", setOf("commandLauncher", "commandWrapper"),
        )
        assertFalse(
            DikcizActorPipeline.allowsCommand(
                legacy, "verifiedAction", JSONObject(),
            ),
        )
        assertFalse(
            DikcizActorPipeline.allowsCommand(
                legacy, "intentCatalogue", JSONObject(),
            ),
        )
        assertFalse(
            DikcizActorPipeline.allowsCommand(
                legacy, "agentCardPost", JSONObject(),
            ),
        )
        val granted = DikcizActor.script(
            "cards", setOf("commandAgentCards"),
        )
        assertTrue(
            DikcizActorPipeline.allowsCommand(
                granted, "agentCardPost", JSONObject(),
            ),
        )
        assertFalse(
            DikcizActorPipeline.allowsCommand(
                granted, "agentCardsPolicy",
                JSONObject().put("action", "set"),
            ),
        )
    }

    @Test
    fun t2CellsDenyPlacedContentAndSafeMode() {
        val types = setOf(
            "verifiedAction", "layoutApply", "intentCatalogue",
            "agentCardPost", "agentCardsList", "agentCardManage",
            "agentCardsPolicy",
        )
        val cells = DikcizCommandRegistry.CELLS.filter { it.type in types }
        assertEquals(types, cells.map { it.type }.toSet())
        for (cell in cells) {
            assertFalse(cell.widgetAllowed)
            assertFalse(cell.customAppAllowed)
            assertFalse(cell.safeModeAllowed)
            assertTrue(cell.scriptGrant != null)
        }
    }

    @Test
    fun cardActionsAreAllowlisted() {
        expectInvalid {
            DikcizAgentCards.validateActions(
                JSONArray().put(
                    JSONObject().put("actionId", "x")
                        .put("kind", "intent")
                        .put("label", "Go"),
                ),
                "status",
            )
        }
        expectInvalid {
            DikcizAgentCards.validateActions(
                JSONArray().put(
                    JSONObject().put("actionId", "x")
                        .put("kind", "openUrl")
                        .put("label", "Go")
                        .put("url", "http://example.com"),
                ),
                "status",
            )
        }
        expectInvalid {
            DikcizAgentCards.validateActions(
                JSONArray().put(
                    JSONObject().put("actionId", "x")
                        .put("kind", "approve").put("label", "Yes")
                        .put("extras", JSONObject()),
                ),
                "approval",
            )
        }
        // Approval requires both terminal actions.
        expectInvalid {
            DikcizAgentCards.validatePost(
                JSONObject().put("kind", "approval").put("title", "Ship?")
                    .put(
                        "actions",
                        JSONArray().put(
                            JSONObject().put("actionId", "yes")
                                .put("kind", "approve").put("label", "Yes"),
                        ),
                    ),
            )
        }
        DikcizAgentCards.validatePost(
            JSONObject().put("kind", "approval").put("title", "Ship?")
                .put(
                    "actions",
                    JSONArray()
                        .put(
                            JSONObject().put("actionId", "yes")
                                .put("kind", "approve").put("label", "Yes"),
                        )
                        .put(
                            JSONObject().put("actionId", "no")
                                .put("kind", "decline").put("label", "No"),
                        ),
                ),
        )
    }

    @Test
    fun cardTextRejectsControlCharactersAndOverflow() {
        expectInvalid {
            DikcizAgentCards.validatePost(
                JSONObject().put("title", "bad\u0007title"),
            )
        }
        expectInvalid {
            DikcizAgentCards.validatePost(
                JSONObject().put("title", "x".repeat(121)),
            )
        }
    }

    @Test
    fun quietHoursWrapMidnight() {
        val policy = DikcizAgentCards.Policy(
            quietHoursEnabled = true,
            quietStartMinute = 23 * 60,
            quietEndMinute = 7 * 60,
        )
        val calendar = java.util.Calendar.getInstance()
        calendar.set(java.util.Calendar.HOUR_OF_DAY, 2)
        calendar.set(java.util.Calendar.MINUTE, 0)
        assertTrue(policy.inQuietHours(calendar.timeInMillis))
        calendar.set(java.util.Calendar.HOUR_OF_DAY, 12)
        assertFalse(policy.inQuietHours(calendar.timeInMillis))
    }

    @Test
    fun changeFeedJournalAlwaysSetIsMetadataOnly() {
        assertEquals(
            setOf(
                "configChanged", "packageChanged", "appLaunched",
                "agentCardPosted", "agentCardAction",
                // T4 journal-always metadata (epoch-gated on read).
                "profileChanged", "contextModeChanged",
            ),
            DikcizChangeFeed.JOURNAL_ALWAYS_NAMES,
        )
    }

    @Test
    fun presenceGateCoversInputInjectionOnly() {
        assertTrue("tap" in DikcizPresence.INPUT_INJECTION_TYPES)
        assertTrue("setText" in DikcizPresence.INPUT_INJECTION_TYPES)
        assertFalse("snapshot" in DikcizPresence.INPUT_INJECTION_TYPES)
        assertFalse("pageManage" in DikcizPresence.INPUT_INJECTION_TYPES)
    }

    @Test
    fun intentCatalogueValidation() {
        expectInvalid {
            DikcizIntentCatalogue.validate(
                JSONObject().put("kind", "everything"),
            )
        }
        DikcizIntentCatalogue.validate(
            JSONObject().put("kind", "deepLinks")
                .put("packageName", "com.example.app"),
        )
    }
}
