package org.fossify.home.dikciz

import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * T6 bridges: path allowlists, Tasker HMAC canonicalisation,
 * dormant-holder suspension, destination validation, share
 * bounds, registry denial matrix and G1 grant non-widening.
 * Pure-logic only.
 */
class DikcizT6Test {
    @Before
    fun installEmptyPolicy() {
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizRuntimeState.safeMode = false
        DikcizBridges.resetForTest()
    }

    @After
    fun tearDown() {
        DikcizPolicy.resetForTest()
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizRuntimeState.safeMode = null
        DikcizBridges.resetForTest()
    }

    private fun scoped(
        permissions: Set<String>,
        createdAt: Long = 0,
        id: String = "aaaaaaaaaaaaaaaa",
    ): DikcizActor = DikcizActor.token(
        DikcizRemoteAccess(id, "scoped", permissions, createdAt = createdAt) {
            true
        },
    )

    // ---- Termux paths ---------------------------------------------

    @Test
    fun termuxPathsRejectTraversalAndRelative() {
        assertNull(DikcizBridges.normalizeAbsolutePath("relative/path"))
        assertNull(DikcizBridges.normalizeAbsolutePath("/data/../etc/passwd"))
        assertNull(DikcizBridges.normalizeAbsolutePath("/data/data/com.termux/../../etc"))
        assertNull(DikcizBridges.normalizeAbsolutePath(""))
        assertNull(DikcizBridges.normalizeAbsolutePath("/"))
        assertEquals(
            "/data/data/com.termux/files/home/run.sh",
            DikcizBridges.normalizeAbsolutePath(
                "/data/data/com.termux/files/home/./run.sh",
            ),
        )
        val roots = DikcizBridges.DEFAULT_TERMUX_ROOTS
        assertTrue(
            DikcizBridges.pathUnderRoots(
                "/data/data/com.termux/files/home/run.sh", roots,
            ),
        )
        assertTrue(
            DikcizBridges.pathUnderRoots(
                "/data/data/com.termux/files/usr/bin/echo", roots,
            ),
        )
        // Prefix-sibling is not under the root.
        assertFalse(
            DikcizBridges.pathUnderRoots(
                "/data/data/com.termux/files/home2/run.sh", roots,
            ),
        )
        assertFalse(
            DikcizBridges.pathUnderRoots("/sdcard/run.sh", roots),
        )
    }

    @Test
    fun termuxRunValidationRejectsShellFormShapes() {
        // No shell string field exists; relative path is invalid.
        try {
            DikcizBridgeCommands.validate(
                DikcizBridges.TYPE_TERMUX_RUN,
                JSONObject().put("path", "echo hi"),
            )
            fail("relative path must be invalid")
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals("validation_failed", expected.code)
        }
        DikcizBridgeCommands.validate(
            DikcizBridges.TYPE_TERMUX_RUN,
            JSONObject()
                .put("path", "/data/data/com.termux/files/usr/bin/echo")
                .put("args", JSONArray(listOf("a; rm -rf /"))),
        )
    }

    // ---- Tasker HMAC ------------------------------------------------

    @Test
    fun taskerCanonicalPayloadIsUnambiguousAndStable() {
        val a = DikcizBridges.taskerCanonicalPayload(
            "nonce-1234567890", 1_700_000_000_000, "tasker.door",
            mapOf("b" to "2", "a" to "1"),
        )
        val b = DikcizBridges.taskerCanonicalPayload(
            "nonce-1234567890", 1_700_000_000_000, "tasker.door",
            mapOf("a" to "1", "b" to "2"),
        )
        assertEquals(a, b)
        // Length prefixes prevent concatenation ambiguity.
        val c = DikcizBridges.taskerCanonicalPayload(
            "nonce-1234567890", 1_700_000_000_000, "tasker.door",
            mapOf("a" to "1\nvar.b=1:2"),
        )
        assertFalse(a == c)
        val secret = "s".repeat(64)
        val signature = DikcizBridges.hmacHex(secret, a)
        assertEquals(64, signature.length)
        assertTrue(DikcizBridges.constantTimeEquals(signature, signature))
        assertFalse(
            DikcizBridges.constantTimeEquals(
                signature, DikcizBridges.hmacHex(secret, c),
            ),
        )
    }

    @Test
    fun taskerVariableAndEventNamesAreBounded() {
        assertTrue(DikcizBridges.validVariableName("door_state"))
        assertFalse(DikcizBridges.validVariableName("Door"))
        assertFalse(DikcizBridges.validVariableName("%door"))
        assertFalse(DikcizBridges.validVariableName("1door"))
        assertTrue(DikcizBridges.validEventName("tasker.doorbell"))
        assertFalse(DikcizBridges.validEventName("tasker door"))
        assertFalse(DikcizBridges.validEventName(""))
    }

    // ---- Dormant holders (R4) ----------------------------------------

    @Test
    fun dormantScopedHolderSuspendedUntilReaffirmed() {
        val epoch = 1_700_000_000_000L
        DikcizBridges.resetForTest(
            DikcizBridges.State(
                termux = DikcizBridges.BridgeState(
                    enabled = true, epoch = epoch,
                ),
            ),
        )
        val old = scoped(setOf("command.termuxRun"), createdAt = epoch - 1)
        try {
            DikcizBridges.requireBridge(old, DikcizBridges.BRIDGE_TERMUX)
            fail("pre-epoch holder must be suspended")
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals(DikcizBridges.ERROR_SUSPENDED, expected.code)
        }
        // Created after enablement: not dormant.
        val fresh = scoped(
            setOf("command.termuxRun"),
            createdAt = epoch + 1,
            id = "bbbbbbbbbbbbbbbb",
        )
        DikcizBridges.requireBridge(fresh, DikcizBridges.BRIDGE_TERMUX)
        // Reaffirmed pre-epoch holder passes.
        DikcizBridges.resetForTest(
            DikcizBridges.State(
                termux = DikcizBridges.BridgeState(
                    enabled = true,
                    epoch = epoch,
                    reaffirmedHolders = setOf("token:aaaaaaaaaaaaaaaa"),
                ),
            ),
        )
        DikcizBridges.requireBridge(old, DikcizBridges.BRIDGE_TERMUX)
        // Owner never suspended; disabled bridge denies everyone.
        DikcizBridges.resetForTest()
        try {
            DikcizBridges.requireBridge(
                DikcizActor.ownerUi("test"), DikcizBridges.BRIDGE_TERMUX,
            )
            fail("disabled bridge must deny")
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals(DikcizBridges.ERROR_DISABLED, expected.code)
        }
        // Script holders suspend every epoch until reaffirmed.
        DikcizBridges.resetForTest(
            DikcizBridges.State(
                muse = DikcizBridges.BridgeState(
                    enabled = true, epoch = epoch,
                ),
            ),
        )
        val script = DikcizActor.script("s1", setOf("commandMuse"))
        try {
            DikcizBridges.requireBridge(script, DikcizBridges.BRIDGE_MUSE)
            fail("script holder must suspend per epoch")
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals(DikcizBridges.ERROR_SUSPENDED, expected.code)
        }
    }

    // ---- Destinations -------------------------------------------------

    @Test
    fun destinationValidation() {
        assertNull(
            DikcizBridges.validateDestination(
                DikcizBridges.Destination("muse", "Muse", "muse"),
            ),
        )
        assertNotNull(
            DikcizBridges.validateDestination(
                DikcizBridges.Destination("x", "X", "app"),
            ),
        )
        assertNotNull(
            DikcizBridges.validateDestination(
                DikcizBridges.Destination(
                    "x", "X", "app",
                    packageName = "com.example.app",
                    component = "com.other.app/.Main",
                ),
            ),
        )
        assertNotNull(
            DikcizBridges.validateDestination(
                DikcizBridges.Destination(
                    "x", "X", "chooser",
                    packageName = "com.example.app",
                ),
            ),
        )
        assertNotNull(
            DikcizBridges.validateDestination(
                DikcizBridges.Destination("bad id!", "X", "note"),
            ),
        )
    }

    // ---- Share bounds ---------------------------------------------------

    @Test
    fun shareMimeAllowlistAndCopyCap() {
        assertTrue(DikcizShareInbox.mimeAllowed("text/plain"))
        assertTrue(DikcizShareInbox.mimeAllowed("image/png"))
        assertTrue(DikcizShareInbox.mimeAllowed("application/pdf"))
        assertFalse(DikcizShareInbox.mimeAllowed("application/x-executable"))
        assertFalse(DikcizShareInbox.mimeAllowed("text/x-shellscript"))
        assertFalse(DikcizShareInbox.mimeAllowed("not-a-mime"))
        val dir = Files.createTempDirectory("share-test").toFile()
        try {
            val target = File(dir, "copy")
            val bytes = DikcizShareInbox.copyBounded(
                ByteArrayInputStream(ByteArray(1024) { 1 }),
                target, 2048,
            )
            assertEquals(1024L, bytes)
            assertEquals(1024L, target.length())
            val over = File(dir, "over")
            val refused = DikcizShareInbox.copyBounded(
                ByteArrayInputStream(ByteArray(4096) { 1 }),
                over, 2048,
            )
            assertNull(refused)
            assertFalse(over.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun shareSendValidationRefusesPrivateUris() {
        for (uri in listOf(
            "file:///data/data/eu.psyb0t.dikciz.launcher/files/x",
            "/data/data/eu.psyb0t.dikciz.launcher/files/x",
            "https://example.com/x",
            "/sdcard/../data/x",
        )) {
            try {
                DikcizBridgeCommands.validate(
                    DikcizBridges.TYPE_SHARE_SEND,
                    JSONObject().put("uris", JSONArray(listOf(uri))),
                )
                fail("uri must be refused: $uri")
            } catch (expected: DikcizAutomationRequestException) {
                assertEquals("validation_failed", expected.code)
            }
        }
        DikcizBridgeCommands.validate(
            DikcizBridges.TYPE_SHARE_SEND,
            JSONObject().put("text", "hello")
                .put("destinationId", "muse"),
        )
    }

    // ---- intentTyped validation ------------------------------------------

    @Test
    fun intentTypedValidationBounds() {
        DikcizBridgeCommands.validate(
            DikcizBridges.TYPE_INTENT_TYPED,
            JSONObject()
                .put("kind", "activity")
                .put("component", "com.example.app/.Main")
                .put("action", "android.intent.action.VIEW")
                .put("dataUri", "https://example.com")
                .put(
                    "extras",
                    JSONObject().put("count", 3).put("label", "x"),
                )
                .put("flags", JSONArray(listOf("newTask"))),
        )
        for (request in listOf(
            JSONObject()
                .put("kind", "activity")
                .put("component", "com.example.app/.Main")
                .put("action", "android.intent.action.VIEW")
                .put("dataUri", "content://com.example/x"),
            JSONObject()
                .put("kind", "broadcast")
                .put("component", "com.example.app/.Receiver")
                .put("action", "com.example.PING")
                .put("flags", JSONArray(listOf("grantReadUri"))),
            JSONObject()
                .put("kind", "activity")
                .put("component", "com.example.app/.Main")
                .put("action", "android.intent.action.VIEW")
                .put(
                    "extras",
                    JSONObject().put("nested", JSONObject()),
                ),
        )) {
            try {
                DikcizBridgeCommands.validate(
                    DikcizBridges.TYPE_INTENT_TYPED, request,
                )
                fail("request must be invalid: $request")
            } catch (expected: DikcizAutomationRequestException) {
                assertEquals("validation_failed", expected.code)
            }
        }
    }

    // ---- Registry / grants (G1) -------------------------------------------

    @Test
    fun bridgeCellsDeniedToPlacedContent() {
        val widget = DikcizActor.htmlWidget("page:widget")
        val custom = DikcizActor.customApp("app1")
        val requests = mapOf(
            DikcizBridges.TYPE_GET to JSONObject(),
            DikcizBridges.TYPE_UPDATE to JSONObject()
                .put("patch", JSONObject()),
            DikcizBridges.TYPE_TERMUX_RUN to JSONObject()
                .put("path", "/data/data/com.termux/files/home/x"),
            DikcizBridges.TYPE_TASKER_RUN to JSONObject()
                .put("taskName", "T"),
            DikcizBridges.TYPE_MUSE_OPEN to JSONObject()
                .put("action", "launch"),
            DikcizBridges.TYPE_SHARE_SEND to JSONObject()
                .put("text", "x"),
            DikcizBridges.TYPE_INTENT_TYPED to JSONObject()
                .put("kind", "activity")
                .put("component", "com.example.app/.Main")
                .put("action", "android.intent.action.VIEW"),
            DikcizBridges.TYPE_ROLE_REQUEST to JSONObject()
                .put("role", "home"),
            DikcizBridges.TYPE_SHORTCUT_LAUNCH to JSONObject()
                .put("packageName", "com.example.app")
                .put("shortcutId", "s"),
            DikcizBridges.TYPE_SHARE_INBOX_LIST to JSONObject(),
        )
        for ((type, request) in requests) {
            assertFalse(
                "widget must not run $type",
                DikcizActorPipeline.allowsCommand(widget, type, request),
            )
            assertFalse(
                "custom app must not run $type",
                DikcizActorPipeline.allowsCommand(custom, type, request),
            )
            val cells = DikcizCommandRegistry.cells(type)
            assertTrue(cells.isNotEmpty())
            assertTrue(cells.none { it.widgetAllowed })
            assertTrue(cells.none { it.customAppAllowed })
        }
    }

    @Test
    fun existingGrantsGainNoBridgeAccess() {
        // Pre-T6 bundles and buckets grant nothing bridge-shaped.
        val legacyBundles = scoped(
            setOf(
                "apps.read", "apps.read.v2", "apps.read.v3",
                "apps.launch", "agentCards.post", "launcher.edit.v5",
            ),
        )
        for (type in DikcizBridges.TYPES) {
            assertFalse(
                "legacy bundles must not permit $type",
                DikcizRemotePolicy.permits(
                    legacyBundles.access!!, type, JSONObject(),
                ),
            )
        }
        val legacyScript = DikcizActor.script(
            "legacy",
            setOf(
                "commandIntent", "commandApps", "commandLauncher",
                "commandAgentCards", "commandComms",
            ),
        )
        assertFalse(
            DikcizActorPipeline.allowsCommand(
                legacyScript, DikcizBridges.TYPE_INTENT_TYPED,
                JSONObject().put("kind", "activity"),
            ),
        )
        assertFalse(
            DikcizActorPipeline.allowsCommand(
                legacyScript, DikcizBridges.TYPE_TERMUX_RUN,
                JSONObject(),
            ),
        )
        assertFalse(
            DikcizActorPipeline.allowsCommand(
                legacyScript, DikcizBridges.TYPE_MUSE_OPEN,
                JSONObject().put("action", "launch"),
            ),
        )
        // New bundles carry exactly their documented additions.
        val v4 = scoped(setOf("apps.read.v4"))
        assertTrue(
            DikcizRemotePolicy.permits(
                v4.access!!, DikcizBridges.TYPE_ROLES_LIST, JSONObject(),
            ),
        )
        assertTrue(
            DikcizRemotePolicy.permits(
                v4.access!!, DikcizBridges.TYPE_APP_SHORTCUTS, JSONObject(),
            ),
        )
        assertFalse(
            DikcizRemotePolicy.permits(
                v4.access!!, DikcizBridges.TYPE_SHORTCUT_LAUNCH,
                JSONObject(),
            ),
        )
        val launchV2 = scoped(setOf("apps.launch.v2"))
        assertTrue(
            DikcizRemotePolicy.permits(
                launchV2.access!!,
                DikcizBridges.TYPE_SHORTCUT_LAUNCH, JSONObject(),
            ),
        )
        assertFalse(
            DikcizRemotePolicy.permits(
                launchV2.access!!,
                DikcizBridges.TYPE_SHORTCUT_PIN, JSONObject(),
            ),
        )
    }

    @Test
    fun ownerOnlyBridgeTypesInertForScopedAndScripts() {
        val explicit = scoped(
            setOf(
                "command.bridgesGet", "command.bridgesUpdate",
                "command.ownShortcutsPublish",
                "command.shareInboxList", "command.shareInboxManage",
            ),
        )
        for (type in DikcizBridges.OWNER_ONLY_TYPES) {
            assertFalse(
                "explicit grant must be inert for $type",
                DikcizRemotePolicy.permits(
                    explicit.access!!, type, JSONObject(),
                ),
            )
            assertFalse(
                DikcizActorPipeline.allowsCommand(
                    explicit, type, JSONObject(),
                ),
            )
        }
        val script = DikcizActor.script(
            "s", setOf("commandBridges", "commandShareInbox"),
        )
        for (type in DikcizBridges.OWNER_ONLY_TYPES) {
            assertFalse(
                "inert bucket must not run $type",
                DikcizActorPipeline.allowsCommand(
                    script, type,
                    JSONObject().put("action", "discard"),
                ),
            )
        }
        // Owner passes the pipeline for owner-only types.
        assertTrue(
            DikcizActorPipeline.allowsCommand(
                DikcizActor.ownerUi("test"),
                DikcizBridges.TYPE_GET, JSONObject(),
            ),
        )
    }

    @Test
    fun scriptBucketsGateBridgeCommands() {
        val termux = DikcizActor.script("s", setOf("commandTermux"))
        assertTrue(
            DikcizActorPipeline.allowsCommand(
                termux, DikcizBridges.TYPE_TERMUX_RUN, JSONObject(),
            ),
        )
        assertFalse(
            DikcizActorPipeline.allowsCommand(
                termux, DikcizBridges.TYPE_TASKER_RUN, JSONObject(),
            ),
        )
        val shortcutsRead =
            DikcizActor.script("s", setOf("commandShortcuts.read"))
        assertTrue(
            DikcizActorPipeline.allowsCommand(
                shortcutsRead, DikcizBridges.TYPE_APP_SHORTCUTS,
                JSONObject(),
            ),
        )
        assertFalse(
            DikcizActorPipeline.allowsCommand(
                shortcutsRead, DikcizBridges.TYPE_SHORTCUT_LAUNCH,
                JSONObject(),
            ),
        )
    }

    @Test
    fun openMuseCardAuthorityGate() {
        assertFalse(
            DikcizActorPipeline.mayOpenMuse(
                scoped(setOf("agentCards.post")),
            ),
        )
        assertTrue(
            DikcizActorPipeline.mayOpenMuse(
                scoped(setOf("command.museOpen")),
            ),
        )
        assertTrue(
            DikcizActorPipeline.mayOpenMuse(
                DikcizActor.script("s", setOf("commandMuse")),
            ),
        )
        assertFalse(
            DikcizActorPipeline.mayOpenMuse(
                DikcizActor.script("s", setOf("commandAgentCards")),
            ),
        )
        assertTrue(
            DikcizActorPipeline.mayOpenMuse(DikcizActor.ownerUi("t")),
        )
        assertFalse(DikcizActorPipeline.mayOpenMuse(null))
        // Card action validation accepts bounded openMuse text.
        val actions = DikcizAgentCards.validateActions(
            JSONArray().put(
                JSONObject()
                    .put("actionId", "ask")
                    .put("kind", "openMuse")
                    .put("label", "Ask Muse")
                    .put("text", "summarise this"),
            ),
            "status",
        )
        assertEquals(
            "openMuse",
            actions.getJSONObject(0).optString("kind"),
        )
    }

    @Test
    fun bridgesStateRoundTripsAndRevisionExcludesSecrets() {
        val state = DikcizBridges.State(
            termux = DikcizBridges.BridgeState(
                enabled = true, epoch = 42,
                reaffirmedHolders = setOf("token:aaaaaaaaaaaaaaaa"),
            ),
            taskerTasks = listOf("Doorbell"),
            taskerSecret = "a".repeat(64),
            inboundAccepted = 3,
        )
        val parsed = DikcizBridges.parse(DikcizBridges.toDocument(state))
        assertEquals(state.termux, parsed.termux)
        assertEquals(state.taskerTasks, parsed.taskerTasks)
        assertEquals(state.taskerSecret, parsed.taskerSecret)
        // Secret rotation / counters do not move the authoring
        // revision; allowlist edits do.
        val rotated = state.copy(
            taskerSecret = "b".repeat(64), inboundAccepted = 99,
        )
        assertEquals(
            DikcizBridges.revision(state),
            DikcizBridges.revision(rotated),
        )
        val edited = state.copy(taskerTasks = listOf("Other"))
        assertFalse(
            DikcizBridges.revision(state) ==
                DikcizBridges.revision(edited),
        )
    }

    @Test
    fun sessionActionMapping() {
        assertEquals(
            "0",
            DikcizBridgeCommands.sessionActionValue(""),
        )
        assertEquals(
            "3",
            DikcizBridgeCommands.sessionActionValue(
                "keepCurrentSessionAndDontOpenActivity",
            ),
        )
    }
}
