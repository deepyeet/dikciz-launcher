package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * T9 playbooks + app state machines: definition validation,
 * closed action allowlist, inputs, detection, event derivation,
 * registry cells, G1 grants and policy families. Pure logic;
 * storage/executor behaviour is covered by the same validation
 * and derivation units the executor runs.
 */
class DikcizT9Test {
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
            {"name": "query", "type": "string", "required": false,
             "default": "inbox", "maxLength": 64}
          ],
          "states": [
            {"id": "elsewhere",
             "detect": {"kind": "launcherPage",
                        "pageId": "home"}},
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
                            "com.example.mail/.MainActivity"}}},
            {"from": "mail-home", "to": "inbox",
             "action": {"type": "accessibilityAction",
                        "request": {"action": "click",
                          "target": {"text": "{{query}}"}}},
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
            {"id": "notified"},
            {"id": "opened",
             "detect": {"kind": "foregroundPackage",
                        "packageName": "com.example.mail"}}
          ],
          "transitions": [
            {"from": "idle", "to": "notified",
             "event": {"type": "notificationPosted"}},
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
            assertEquals(
                "validation_failed", expected.code,
            )
        }
    }

    @Test
    fun validPlaybookAndMachineParse() {
        val playbook = DikcizPlaybooks.parse(
            DikcizPlaybooks.KIND_PLAYBOOK, playbookJson(),
        )
        assertEquals("open-mail-inbox", playbook.id)
        assertEquals("inbox", playbook.goal)
        assertEquals(2, playbook.transitions.size)
        val machine = DikcizPlaybooks.parse(
            DikcizPlaybooks.KIND_MACHINE, machineJson(),
        )
        assertEquals("com.example.mail", machine.packageName)
        assertEquals(null, machine.goal)
    }

    @Test
    fun structuralValidationRejectsBadDocuments() {
        invalid(
            DikcizPlaybooks.KIND_PLAYBOOK,
            playbookJson().put("shell", "rm"),
        )
        invalid(
            DikcizPlaybooks.KIND_PLAYBOOK,
            playbookJson().put("id", "Bad Id"),
        )
        invalid(
            DikcizPlaybooks.KIND_PLAYBOOK,
            playbookJson().put("goal", "elsewhere"),
        )
        invalid(
            DikcizPlaybooks.KIND_PLAYBOOK,
            playbookJson().put("goal", "missing"),
        )
        // Unreachable state.
        val unreachable = playbookJson()
        unreachable.getJSONArray("states").put(
            JSONObject().put("id", "orphan").put(
                "detect", JSONObject().put("kind", "always"),
            ),
        )
        invalid(DikcizPlaybooks.KIND_PLAYBOOK, unreachable)
        // Duplicate state.
        val duplicate = playbookJson()
        duplicate.getJSONArray("states").put(
            JSONObject().put("id", "inbox").put(
                "detect", JSONObject().put("kind", "always"),
            ),
        )
        invalid(DikcizPlaybooks.KIND_PLAYBOOK, duplicate)
        // Playbook state without detect.
        val noDetect = playbookJson()
        noDetect.getJSONArray("states").getJSONObject(0)
            .remove("detect")
        invalid(DikcizPlaybooks.KIND_PLAYBOOK, noDetect)
        // Machine without package / transition without event.
        invalid(
            DikcizPlaybooks.KIND_MACHINE,
            machineJson().apply { remove("package") },
        )
        val noEvent = machineJson()
        noEvent.getJSONArray("transitions").getJSONObject(0)
            .remove("event")
        invalid(DikcizPlaybooks.KIND_MACHINE, noEvent)
        // Duplicate (from,event) is nondeterministic: rejected.
        val duplicateEvent = machineJson()
        duplicateEvent.getJSONArray("transitions").put(
            JSONObject().put("from", "idle").put("to", "opened")
                .put(
                    "event",
                    JSONObject().put("type", "notificationPosted"),
                ),
        )
        invalid(DikcizPlaybooks.KIND_MACHINE, duplicateEvent)
        // Event match may not name content fields.
        val contentMatch = machineJson()
        contentMatch.getJSONArray("transitions").getJSONObject(0)
            .getJSONObject("event").put(
                "match", JSONObject().put("title", "secret"),
            )
        invalid(DikcizPlaybooks.KIND_MACHINE, contentMatch)
    }

    @Test
    fun closedActionAllowlistRejectsEverythingElse() {
        fun withAction(action: JSONObject): JSONObject {
            val document = playbookJson()
            document.getJSONArray("transitions").getJSONObject(0)
                .put("action", action)
            return document
        }
        fun act(type: String, request: JSONObject) =
            JSONObject().put("type", type).put("request", request)
        val rejected = listOf(
            act("shell", JSONObject().put("command", "id")),
            act(
                "intent",
                JSONObject().put(
                    "action", "android.intent.action.VIEW",
                ),
            ),
            act("intentTyped", JSONObject()),
            act("configSet", JSONObject()),
            act("remoteAuthSet", JSONObject()),
            act("privilegedAppState", JSONObject()),
            act("bridgeCall", JSONObject()),
            act("layoutApply", JSONObject()),
            act(
                "tap",
                JSONObject().put("semanticId", "settings:playbooks"),
            ),
            act(
                "appAction",
                JSONObject().put("action", "uninstall")
                    .put("component", "com.example.mail/.Main"),
            ),
            act(
                "appAction",
                JSONObject().put("action", "forceStop")
                    .put("component", "com.example.mail/.Main"),
            ),
            act(
                "notificationManage",
                JSONObject().put("action", "reply")
                    .put("packageName", "com.example.mail"),
            ),
            act(
                "accessibilityAction",
                JSONObject().put("action", "paste")
                    .put("target", JSONObject().put("text", "x")),
            ),
            act(
                "accessibilityAction",
                JSONObject().put("action", "click")
                    .put("target", JSONObject()),
            ),
            act(
                "wait",
                JSONObject().put("milliseconds", 999999),
            ),
            // Flat (request-less) smuggled fields are rejected.
            JSONObject().put("type", "appAction")
                .put("action", "launch")
                .put("component", "com.example.mail/.Main"),
        )
        for (action in rejected) {
            invalid(
                DikcizPlaybooks.KIND_PLAYBOOK, withAction(action),
            )
        }
        val accepted = listOf(
            act("wait", JSONObject().put("milliseconds", 250)),
            act(
                "selectPage",
                JSONObject().put("pageId", "home"),
            ),
            act(
                "notificationManage",
                JSONObject().put("action", "dismiss")
                    .put("packageName", "com.example.mail"),
            ),
            act(
                "appAction",
                JSONObject().put("action", "appInfo")
                    .put("component", "com.example.mail/.Main"),
            ),
        )
        for (action in accepted) {
            DikcizPlaybooks.parse(
                DikcizPlaybooks.KIND_PLAYBOOK, withAction(action),
            )
        }
    }

    @Test
    fun inputsAreTypedBoundedAndCannotWidenActions() {
        val definition = DikcizPlaybooks.parse(
            DikcizPlaybooks.KIND_PLAYBOOK, playbookJson(),
        )
        val resolved = DikcizPlaybooks.resolveInputs(
            definition, JSONObject(),
        )
        assertEquals("inbox", resolved["query"])
        try {
            DikcizPlaybooks.resolveInputs(
                definition,
                JSONObject().put("unknown", "x"),
            )
            fail("unknown input accepted")
        } catch (expected: DikcizAutomationRequestException) {
            // expected
        }
        try {
            DikcizPlaybooks.resolveInputs(
                definition,
                JSONObject().put("query", "x".repeat(65)),
            )
            fail("overlong input accepted")
        } catch (expected: DikcizAutomationRequestException) {
            // expected
        }
        val substituted = DikcizPlaybooks.substitute(
            definition.transitions[1].action,
            mapOf("query" to "Sent"),
        ) as JSONObject
        assertEquals(
            "Sent",
            substituted.getJSONObject("request")
                .getJSONObject("target").getString("text"),
        )
        // A placeholder naming an undeclared input is invalid at
        // parse time, and a substituted verb is revalidated.
        val undeclared = playbookJson()
        undeclared.getJSONArray("transitions").getJSONObject(1)
            .getJSONObject("action").getJSONObject("request")
            .getJSONObject("target")
            .put("text", "{{missing}}")
        invalid(DikcizPlaybooks.KIND_PLAYBOOK, undeclared)
        try {
            DikcizPlaybooks.validateAction(
                JSONObject().put("type", "appAction").put(
                    "request",
                    JSONObject().put("action", "uninstall")
                        .put(
                            "component",
                            "com.example.mail/.Main",
                        ),
                ),
                "test",
            )
            fail("widened verb accepted")
        } catch (expected: DikcizAutomationRequestException) {
            // expected
        }
    }

    @Test
    fun detectionHonestyRules() {
        fun sections(
            confidence: String,
            notificationsAvailable: Boolean = true,
            byPackage: JSONObject = JSONObject(),
        ) = JSONObject()
            .put(
                "foreground",
                JSONObject()
                    .put("package", "com.example.mail")
                    .put("confidence", confidence),
            )
            .put(
                "notifications",
                JSONObject()
                    .put("available", notificationsAvailable)
                    .put("byPackage", byPackage),
            )
        val foreground = JSONObject().put(
            "kind", "foregroundPackage",
        ).put("packageName", "com.example.mail")
        val exact = DikcizPlaybooks.evaluateDetect(
            foreground, sections("exact"), null, null,
        ) { null }
        assertTrue(exact.holds && exact.verifiable)
        // Coarse (usage-derived) foreground never verifies.
        val coarse = DikcizPlaybooks.evaluateDetect(
            foreground, sections("coarse"), null, null,
        ) { null }
        assertFalse(coarse.verifiable)
        // Accessibility unavailable never verifies absence.
        val absent = DikcizPlaybooks.evaluateDetect(
            JSONObject().put("kind", "accessibilityNodeAbsent")
                .put("text", "Inbox"),
            sections("exact"), null, null,
        ) { null }
        assertFalse(absent.verifiable)
        assertNotNull(absent.unavailableReason)
        // Notification absence needs the listener.
        val notificationAbsent = DikcizPlaybooks.evaluateDetect(
            JSONObject().put("kind", "notificationAbsent")
                .put("packageName", "com.example.mail"),
            sections("exact", notificationsAvailable = false),
            null, null,
        ) { null }
        assertFalse(notificationAbsent.verifiable)
        val notificationPresent = DikcizPlaybooks.evaluateDetect(
            JSONObject().put("kind", "notificationPresent")
                .put("packageName", "com.example.mail"),
            sections(
                "exact",
                byPackage = JSONObject()
                    .put("com.example.mail", 2),
            ),
            null, null,
        ) { null }
        assertTrue(
            notificationPresent.holds &&
                notificationPresent.verifiable,
        )
    }

    @Test
    fun machineDerivationStopsAtActionTransitions() {
        val machine = DikcizPlaybooks.parse(
            DikcizPlaybooks.KIND_MACHINE, machineJson(),
        )
        fun event(
            sequence: Long,
            type: String,
            packageName: String = "com.example.mail",
        ) = Triple(
            sequence, type,
            JSONObject().put("packageName", packageName),
        )
        // Other packages do not advance this machine.
        var derived = DikcizPlaybooks.derive(
            machine, "idle", 0,
            listOf(event(1, "notificationPosted", "com.other")),
        )
        assertEquals("idle", derived.state)
        assertEquals(null, derived.pending)
        // Passive transition applies; the action-bearing next
        // transition becomes pending and is not applied.
        derived = DikcizPlaybooks.derive(
            machine, "idle", 0,
            listOf(
                event(1, "notificationPosted"),
                event(2, "appLaunched"),
                event(3, "notificationRemoved"),
            ),
        )
        assertEquals("notified", derived.state)
        assertEquals(1L, derived.lastSequence)
        assertNotNull(derived.pending)
        assertEquals("opened", derived.pending!!.to)
        assertEquals(2L, derived.pendingSequence)
        // After advance consumes sequence 2, derivation resumes.
        derived = DikcizPlaybooks.derive(
            machine, "opened", 2,
            listOf(event(3, "notificationRemoved")),
        )
        assertEquals("idle", derived.state)
        assertEquals(3L, derived.lastSequence)
    }

    @Test
    fun registryCellsClassifyAllT9Types() {
        val cells = DikcizCommandRegistry.CELLS
            .filter { it.type in DikcizPlaybooks.TYPES }
        assertEquals(27, cells.size)
        assertEquals(
            DikcizPlaybooks.TYPES,
            cells.map { it.type }.toSet(),
        )
        for (cell in cells) {
            assertFalse(cell.widgetAllowed)
            assertFalse(cell.customAppAllowed)
            assertTrue(
                cell.bucket.startsWith("PLAYBOOK") ||
                    cell.bucket.startsWith("APP_STATE_MACHINE"),
            )
        }
        fun cell(type: String, predicate: String) = cells.single {
            it.type == type &&
                it.predicate.entries.joinToString("|") { entry ->
                    entry.key + "=" + entry.value
                } == predicate
        }
        // Dry-runs are safe-mode/read-only; real runs are not.
        assertTrue(
            cell("playbookRun", "dryRun=true").safeModeAllowed,
        )
        assertTrue(cell("playbookRun", "dryRun=true").readOnly)
        assertFalse(
            cell("playbookRun", "dryRun=false")
                .safeModeAllowed,
        )
        assertFalse(
            cell("appStateMachineAdvance", "dryRun=false")
                .readOnly,
        )
        // Activation is its own inert admin bucket.
        assertEquals(
            "commandPlaybooksAdmin",
            cell("playbookActivate", "action=activate")
                .scriptGrant,
        )
        val script = DikcizActor.script(
            "s", setOf("commandPlaybooksAdmin"),
        )
        assertFalse(
            DikcizActorPipeline.allowsCommand(
                script, "playbookActivate",
                JSONObject().put("id", "x")
                    .put("action", "activate"),
            ),
        )
        // Run bucket does not imply write or read buckets.
        val runner = DikcizActor.script(
            "r", setOf("commandPlaybooks.run"),
        )
        assertTrue(
            DikcizActorPipeline.allowsCommand(
                runner, "playbookRun",
                JSONObject().put("id", "x"),
            ),
        )
        assertFalse(
            DikcizActorPipeline.allowsCommand(
                runner, "playbookSave",
                JSONObject().put("id", "x"),
            ),
        )
        assertFalse(
            DikcizActorPipeline.allowsCommand(
                runner, "playbooksList", JSONObject(),
            ),
        )
    }

    @Test
    fun grantsG1OnlyNewBundleIsPlaybooksRead() {
        val catalogue = DikcizRemotePolicy.catalogue()
        var playbooksRead: JSONObject? = null
        for (index in 0 until catalogue.length()) {
            val grant = catalogue.getJSONObject(index)
            val tools = grant.optJSONArray("tools")
                ?: JSONArray()
            val names = (0 until tools.length())
                .map { tools.getString(it) }
            if (grant.getString("id") == "playbooks.read") {
                playbooksRead = grant
                assertEquals(
                    setOf(
                        "dikciz_playbooks_list",
                        "dikciz_playbook_read",
                        "dikciz_playbook_validate",
                        "dikciz_app_state_machines_list",
                        "dikciz_app_state_machine_read",
                        "dikciz_app_state_machine_validate",
                        "dikciz_app_state_machine_status",
                    ),
                    names.toSet(),
                )
            } else if (grant.getString("id") != "owner" &&
                !grant.getString("id").startsWith("command.")
            ) {
                // No pre-existing bundle gains a T9 tool
                // (explicit command.* grants are new, not widened).
                assertTrue(
                    grant.getString("id"),
                    names.none {
                        it.contains("playbook") ||
                            it.contains("state_machine")
                    },
                )
            }
        }
        assertNotNull(playbooksRead)
        // Explicit activation grants are inert for scoped tokens.
        val scoped = DikcizRemoteAccess(
            "scoped", "scoped", setOf("command.playbookActivate"),
        ) { true }
        assertFalse(
            DikcizRemotePolicy.permits(
                scoped, "playbookActivate",
                JSONObject().put("id", "x")
                    .put("action", "activate"),
            ),
        )
        val runner = DikcizRemoteAccess(
            "runner", "runner", setOf("playbooks.read"),
        ) { true }
        assertTrue(
            DikcizRemotePolicy.permits(
                runner, "playbooksList", JSONObject(),
            ),
        )
        assertFalse(
            DikcizRemotePolicy.permits(
                runner, "playbookRun",
                JSONObject().put("id", "x"),
            ),
        )
    }

    @Test
    fun policyFamiliesAndCapabilitiesExist() {
        assertTrue("playbook" in DikcizPolicy.FAMILIES)
        assertTrue("appStateMachine" in DikcizPolicy.FAMILIES)
        // Capability features are exercised via the catalogue
        // count and docs; families are the policy contract.
    }
}
