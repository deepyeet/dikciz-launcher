package org.fossify.home.dikciz

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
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
 * T6 review blockers B1-B6 plus the cheap items (share copy off
 * main/quota, status requireBridge): own-authority refusal and
 * index placement, Locale enrolment caller/recheck, exported
 * receiver persistence/rate separation, ClipData grant coverage
 * and retained-copy quota/TTL, dormant lineage suspension and
 * exact holder enumeration, phone-only revalidation inputs and
 * security-dialog arming/handoff. Pure-logic only.
 */
class DikcizT6ReviewTest {
    @Before
    fun setUp() {
        DikcizBridges.resetForTest()
        DikcizBridgeRateLimits.resetForTest()
    }

    @After
    fun tearDown() {
        DikcizBridges.resetForTest()
        DikcizBridgeRateLimits.resetForTest()
    }

    private fun scoped(createdAt: Long, id: String = "aaaaaaaaaaaaaaaa") =
        DikcizActor.token(
            DikcizRemoteAccess(
                id, "scoped", setOf("command.museOpen"),
                createdAt = createdAt,
            ) { true },
        )

    private fun suspended(block: () -> Unit) {
        try {
            block()
            fail("expected dormant suspension")
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals(DikcizBridges.ERROR_SUSPENDED, expected.code)
        }
    }

    // ---- B1: own authorities + index outside provider root ---------

    @Test
    fun b1ShareSendRejectsOwnAuthorities() {
        val own = "eu.psyb0t.dikciz.launcher"
        assertTrue(DikcizBridges.isOwnAuthority(own, own))
        assertTrue(
            DikcizBridges.isOwnAuthority("$own.sharefiles", own),
        )
        assertTrue(
            DikcizBridges.isOwnAuthority(
                "EU.PSYB0T.DIKCIZ.LAUNCHER.SHAREFILES", own,
            ),
        )
        assertFalse(
            DikcizBridges.isOwnAuthority("com.example.sharefiles", own),
        )
        assertFalse(
            DikcizBridges.isOwnAuthority(
                "eu.psyb0t.dikciz.launcher2.sharefiles", own,
            ),
        )
        // Userinfo precedes the host: 0@<own> still names our
        // provider (host is after the LAST '@'), and %40 (even
        // double-encoded) cannot hide the separator.
        for (authority in listOf(
            "0@$own.sharefiles",
            "0%40$own.sharefiles",
            "0%2540$own.sharefiles",
            "user:pass@$own.sharefiles:443",
            "$own%2esharefiles",
            "0@$own.debug.sharefiles",
        )) {
            assertTrue(
                "own authority must be refused: $authority",
                DikcizBridges.isOwnAuthority(authority),
            )
        }
        // Our name as userinfo with a foreign host is foreign.
        assertFalse(
            DikcizBridges.isOwnAuthority("$own.sharefiles@com.example"),
        )
        assertFalse(
            DikcizBridges.isOwnAuthority("0@com.example.sharefiles"),
        )
        assertEquals(
            "$own.sharefiles",
            DikcizBridges.contentAuthority(
                "content://$own.sharefiles/share-inbox/index.json",
            ),
        )
        for (uri in listOf(
            "content://$own.sharefiles/share-inbox/share-1-0",
            "content://$own.debug.sharefiles/share-outbox/out-1",
            "CONTENT://$own.sharefiles/share-inbox/index.json",
            "content://0@$own.sharefiles/share-outbox/out-1",
            "content://0%40$own.sharefiles/share-outbox/out-1",
            "content://0%2540$own.debug.sharefiles/share-inbox/x",
        )) {
            try {
                DikcizBridgeCommands.validate(
                    DikcizBridges.TYPE_SHARE_SEND,
                    JSONObject().put("uris", JSONArray(listOf(uri))),
                )
                fail("own-authority uri must be refused: $uri")
            } catch (expected: DikcizAutomationRequestException) {
                assertEquals("validation_failed", expected.code)
            }
        }
        // A third-party provider URI still validates.
        DikcizBridgeCommands.validate(
            DikcizBridges.TYPE_SHARE_SEND,
            JSONObject().put(
                "uris",
                JSONArray(listOf("content://com.example.provider/file/1")),
            ),
        )
    }

    @Test
    fun b1InboxIndexOutsideProviderRoot() {
        assertFalse(
            DikcizShareInbox.INDEX_RELATIVE_PATH
                .startsWith("share-inbox/"),
        )
        assertFalse(
            DikcizShareInbox.INDEX_RELATIVE_PATH
                .startsWith("share-outbox/"),
        )
        assertTrue(
            DikcizShareInbox.INDEX_RELATIVE_PATH
                .startsWith("control/"),
        )
    }

    // ---- B2: Locale enrolment caller + recheck ----------------------

    @Test
    fun b2LocaleEnrolmentCallerAndRecheck() {
        assertTrue(
            DikcizBridges.localeCallerAllowed(
                DikcizBridges.TASKER_PACKAGE,
            ),
        )
        assertTrue(
            DikcizBridges.localeCallerAllowed(
                DikcizBridges.TASKER_PACKAGE_MARKET,
            ),
        )
        assertFalse(DikcizBridges.localeCallerAllowed("com.evil.app"))
        assertFalse(DikcizBridges.localeCallerAllowed(null))

        val enabled = DikcizBridges.State(
            tasker = DikcizBridges.BridgeState(enabled = true, epoch = 1),
            taskerInboundEnabled = true,
        )
        assertNull(DikcizBridges.pluginEnrolmentError(enabled, false))
        // Disabled bridge or inbound: refused at confirm time.
        assertNotNull(
            DikcizBridges.pluginEnrolmentError(
                enabled.copy(taskerInboundEnabled = false), false,
            ),
        )
        assertNotNull(
            DikcizBridges.pluginEnrolmentError(
                DikcizBridges.State(), false,
            ),
        )
        // Corrupt state: refused.
        assertNotNull(DikcizBridges.pluginEnrolmentError(enabled, true))
        // Cap reached: refused instead of evicting the oldest.
        val full = enabled.copy(
            pluginMappings = (1..DikcizBridges.MAXIMUM_PLUGIN_MAPPINGS)
                .map { index ->
                    DikcizBridges.PluginMapping(
                        id = "plugin-$index",
                        eventName = "tasker.event",
                        variables = emptyMap(),
                        secretDigest = "x".repeat(64),
                        createdAt = index.toLong(),
                    )
                },
        )
        assertNotNull(DikcizBridges.pluginEnrolmentError(full, false))
    }

    // ---- B3: no persistence before auth/rate/enabled ----------------

    @Test
    fun b3CountersInMemoryAndSeparateBudgets() {
        // Counters are not part of the persisted document, and a
        // legacy document carrying them parses with them ignored.
        val document = DikcizBridges.toDocument(DikcizBridges.State())
        assertFalse(document.has("inboundAccepted"))
        assertFalse(document.has("inboundRejected"))
        assertFalse(document.has("termuxResultRejected"))
        val legacy = JSONObject(document.toString())
            .put("inboundAccepted", 41)
            .put("inboundRejected", 42)
            .put("termuxResultRejected", 43)
        DikcizBridges.parse(legacy)

        // Separate budgets: exhausting one surface's pre-auth cap
        // spends nothing from another surface or the accepted
        // budget a legitimate sender needs.
        val now = 1_700_000_000_000L
        val preAuth = DikcizBridgeRateLimit(2)
        val accepted = DikcizBridgeRateLimit(1)
        assertTrue(preAuth.allow(now))
        assertTrue(preAuth.allow(now))
        assertFalse(preAuth.allow(now))
        assertTrue(accepted.allow(now))
        assertFalse(accepted.allow(now))
        // Window rolls over.
        assertTrue(preAuth.allow(now + 61_000))
    }

    // ---- B4: ClipData grants + retained copies TTL ------------------

    @Test
    fun b4ClipDataGrantCoverageAndOutboxQuota() {
        val uris = listOf(
            "content://eu.psyb0t.dikciz.launcher.sharefiles/share-outbox/a",
            "content://eu.psyb0t.dikciz.launcher.sharefiles/share-outbox/b",
        )
        // Every stream URI rides ClipData (the grant carrier),
        // deduplicated.
        assertEquals(
            uris,
            DikcizBridgeCommands.clipDataGrantUris(uris + uris.first()),
        )
        // Retained-copy quota: full outbox copies nothing; a
        // nearly-full outbox caps below the per-item maximum.
        assertEquals(0L, DikcizShareInbox.outboxCopyCap(
            DikcizShareInbox.MAXIMUM_OUTBOX_BYTES,
        ))
        assertEquals(
            1024L,
            DikcizShareInbox.outboxCopyCap(
                DikcizShareInbox.MAXIMUM_OUTBOX_BYTES - 1024,
            ),
        )
        assertEquals(
            DikcizShareInbox.MAXIMUM_ITEM_BYTES,
            DikcizShareInbox.outboxCopyCap(0),
        )
        // Reserved in-flight bytes spend quota too: concurrent
        // copies cannot each use the same remaining budget.
        assertEquals(
            0L,
            DikcizShareInbox.outboxCopyCap(
                retainedBytes = DikcizShareInbox.MAXIMUM_OUTBOX_BYTES -
                    DikcizShareInbox.MAXIMUM_ITEM_BYTES,
                reservedBytes = DikcizShareInbox.MAXIMUM_ITEM_BYTES,
            ),
        )
        assertEquals(
            1024L,
            DikcizShareInbox.outboxCopyCap(
                retainedBytes = 0,
                reservedBytes =
                    DikcizShareInbox.MAXIMUM_OUTBOX_BYTES - 1024,
            ),
        )
        // Partial cleanup: a stream that fails mid-copy deletes
        // the partial target instead of retaining it.
        val dir = Files.createTempDirectory("outbox-test").toFile()
        try {
            val partial = File(dir, "partial")
            val failing = object : InputStream() {
                private var sent = false
                override fun read(): Int = throw IOException("boom")
                override fun read(
                    buffer: ByteArray,
                    offset: Int,
                    length: Int,
                ): Int {
                    if (!sent) {
                        sent = true
                        buffer[offset] = 1
                        return 1
                    }
                    throw IOException("boom")
                }
            }
            try {
                DikcizShareInbox.copyBounded(failing, partial, 1024)
                fail("failing stream must propagate")
            } catch (expected: IOException) {
                assertFalse(partial.exists())
            }
            val complete = File(dir, "complete")
            assertEquals(
                4L,
                DikcizShareInbox.copyBounded(
                    ByteArrayInputStream(ByteArray(4) { 1 }),
                    complete, 1024,
                ),
            )
            assertTrue(complete.exists())
        } finally {
            dir.deleteRecursively()
        }
        // Retention is the full share TTL, not delete-on-submit.
        assertEquals(
            24L * 60 * 60 * 1000,
            DikcizShareInbox.TTL_MILLISECONDS,
        )
    }

    @Test
    fun b4ShareSendCleanupWrapsCopyVerifyRouteStart() {
        // Structural: shareSend needs an Android Context, so pin
        // the wrap shape in source. One try must cover copy,
        // intent build, destination verify/route and start, with
        // the single catch deleting the copies. (Verify/route
        // once sat between two trys; a refused destination
        // leaked its retained copies.)
        val relative = "src/dikciz/kotlin/org/fossify/home/dikciz/" +
            "DikcizBridgeCommands.kt"
        var dir: File? = File(System.getProperty("user.dir"))
        var source: File? = null
        while (dir != null && source == null) {
            source = listOf(
                File(dir, relative),
                File(dir, "app/$relative"),
            ).firstOrNull { it.isFile }
            dir = dir.parentFile
        }
        assertNotNull("DikcizBridgeCommands.kt not found", source)
        val text = source!!.readText()
        val start = text.indexOf("private fun shareSend(")
        val end = text.indexOf("private fun shareInboxList(", start)
        assertTrue(start >= 0 && end > start)
        val body = text.substring(start, end)
        val copy = body.indexOf("copyToOutbox(context, it)")
        val build = body.indexOf("buildShareIntent(")
        val verify = body.indexOf("verifyAppDestination(context")
        val route = body.indexOf("chooserIntent(")
        val startActivity = body.indexOf("startActivity(context")
        val catches = Regex("""\} catch \(exception: Exception\) \{""")
            .findAll(body).toList()
        assertEquals(1, catches.size)
        val cleanup = catches.single().range.first
        assertTrue(copy in 0 until build)
        assertTrue(build in 0 until verify)
        assertTrue(verify in 0 until route)
        assertTrue(route in 0 until startActivity)
        assertTrue(startActivity in 0 until cleanup)
        assertTrue(
            body.substring(cleanup)
                .contains("copies.forEach { it.third.delete() }"),
        )
    }

    // ---- B5: dormant lineage + exact enumeration --------------------

    @Test
    fun b5DormantLineageSuspension() {
        val epoch = 1_700_000_000_000L
        DikcizBridges.resetForTest(
            DikcizBridges.State(
                muse = DikcizBridges.BridgeState(
                    enabled = true, epoch = epoch,
                ),
            ),
        )
        val script = DikcizActor.script("s1", setOf("commandMuse"))
        // Owner-tap surface wrapping a suspended script author.
        suspended {
            DikcizBridges.requireBridge(
                DikcizActor(
                    DikcizActorKind.OwnerUi, "agentCard",
                    origin = script,
                ),
                DikcizBridges.BRIDGE_MUSE,
            )
        }
        // Job wrapping a pre-epoch scoped holder.
        suspended {
            DikcizBridges.requireBridge(
                DikcizActor.job("job1", scoped(epoch - 1)),
                DikcizBridges.BRIDGE_MUSE,
            )
        }
        // Card author reconstruction: script author suspends;
        // unknown/deleted token author suspends fail-closed;
        // post-epoch token author passes.
        suspended {
            DikcizBridges.requireBridge(
                DikcizActor(
                    DikcizActorKind.OwnerUi, "agentCard",
                    origin = DikcizBridges.cardAuthorActor(
                        "script:s1", null,
                    ),
                ),
                DikcizBridges.BRIDGE_MUSE,
            )
        }
        suspended {
            DikcizBridges.requireBridge(
                DikcizBridges.cardAuthorActor("bbbbbbbbbbbbbbbb", null),
                DikcizBridges.BRIDGE_MUSE,
            )
        }
        DikcizBridges.requireBridge(
            DikcizBridges.cardAuthorActor(
                "bbbbbbbbbbbbbbbb", epoch + 1,
            ),
            DikcizBridges.BRIDGE_MUSE,
        )
        // Direct owner is never suspended.
        DikcizBridges.requireBridge(
            DikcizActor.ownerUi("test"), DikcizBridges.BRIDGE_MUSE,
        )
        // Reaffirmed lineage member passes.
        DikcizBridges.resetForTest(
            DikcizBridges.State(
                muse = DikcizBridges.BridgeState(
                    enabled = true, epoch = epoch,
                    reaffirmedHolders = setOf("script:s1"),
                ),
            ),
        )
        DikcizBridges.requireBridge(
            DikcizActor(
                DikcizActorKind.OwnerUi, "agentCard", origin = script,
            ),
            DikcizBridges.BRIDGE_MUSE,
        )
    }

    @Test
    fun b5ExactHolderEnumeration() {
        // Rules compile to scripts and run as script:<id>, so
        // enumeration names that runtime id; rule:<id> would
        // never match the holder the gate checks.
        assertEquals(
            "script:doorbell",
            DikcizBridgeCommands.enumeratedHolder(
                "doorbell",
                grants = setOf("commandMuse"),
                buckets = setOf("commandMuse"),
            ),
        )
        assertNull(
            DikcizBridgeCommands.enumeratedHolder(
                "doorbell",
                grants = setOf("commandApps"),
                buckets = setOf("commandMuse"),
            ),
        )
        // The gate's holder id for a rule actor is the same
        // runtime script id enumeration emits.
        assertEquals(
            "script:doorbell",
            DikcizBridges.holderId(
                DikcizActor.rule("doorbell", setOf("commandMuse")),
            ),
        )
        assertEquals(
            "script:doorbell",
            DikcizBridges.holderId(
                DikcizActor.script("doorbell", setOf("commandMuse")),
            ),
        )
        assertTrue(DikcizBridgeCommands.isHolderId("script:doorbell"))
        assertTrue(DikcizBridgeCommands.isHolderId("rule:doorbell"))
        assertTrue(
            DikcizBridgeCommands.isHolderId("token:aaaaaaaaaaaaaaaa"),
        )
        assertFalse(DikcizBridgeCommands.isHolderId("script:*"))
        assertFalse(DikcizBridgeCommands.isHolderId("doorbell"))
        assertFalse(DikcizBridgeCommands.isHolderId("script:"))
    }

    // ---- B6: phone-only revalidation, arming, handoff ---------------

    @Test
    fun b6PhoneOnlyTransitionsRecomputedAgainstState() {
        val disabled = DikcizBridges.State()
        val enabled = DikcizBridges.State(
            muse = DikcizBridges.BridgeState(enabled = true, epoch = 1),
            taskerInboundEnabled = true,
        )
        val enablePatch = JSONObject().put(
            "muse", JSONObject().put("enabled", true),
        )
        // Against the pre-check state this looked like a no-op;
        // against the mutated state it is an enablement and must
        // be phone-only (the inside-update recheck).
        assertTrue(
            DikcizBridgeCommands
                .phoneOnlyTransitions(enablePatch, enabled).isEmpty(),
        )
        assertEquals(
            listOf("muse enablement"),
            DikcizBridgeCommands
                .phoneOnlyTransitions(enablePatch, disabled),
        )
        val inboundPatch = JSONObject().put(
            "tasker", JSONObject().put("inboundEnabled", true),
        )
        assertEquals(
            listOf("Tasker inbound enablement"),
            DikcizBridgeCommands
                .phoneOnlyTransitions(inboundPatch, disabled),
        )
        // Rotation/reaffirmation are phone-only in every state.
        val rotatePatch = JSONObject().put(
            "tasker", JSONObject().put("rotateSecret", true),
        )
        assertEquals(
            listOf("Tasker secret rotation"),
            DikcizBridgeCommands
                .phoneOnlyTransitions(rotatePatch, enabled),
        )
        val reaffirmPatch = JSONObject().put(
            "reaffirmHolders", JSONArray(listOf("muse:script:s1")),
        )
        assertEquals(
            listOf("dormant-holder reaffirmation"),
            DikcizBridgeCommands
                .phoneOnlyTransitions(reaffirmPatch, enabled),
        )
    }

    @Test
    fun b6DialogArmingDelayAndHandoff() {
        val shownAt = 10_000L
        assertFalse(DikcizBridges.securityDialogArmed(shownAt, shownAt))
        assertFalse(
            DikcizBridges.securityDialogArmed(
                shownAt,
                shownAt +
                    DikcizBridges.SECURITY_DIALOG_ARM_DELAY_MILLISECONDS - 1,
            ),
        )
        assertTrue(
            DikcizBridges.securityDialogArmed(
                shownAt,
                shownAt +
                    DikcizBridges.SECURITY_DIALOG_ARM_DELAY_MILLISECONDS,
            ),
        )
        assertFalse(DikcizBridges.securityDialogArmed(0, shownAt))

        val token = "t".repeat(64)
        val record = DikcizBridges.sha256Hex(token) + ":2000"
        assertTrue(
            DikcizInternalHandoff.recordMatches(record, token, 1999),
        )
        assertFalse(
            DikcizInternalHandoff.recordMatches(record, token, 2001),
        )
        assertFalse(
            DikcizInternalHandoff.recordMatches(
                record, "u".repeat(64), 1999,
            ),
        )
        // Burn only on a hash match: a wrong-token attempt keeps
        // the legitimate token alive; a matching (even expired)
        // token burns.
        assertTrue(DikcizInternalHandoff.shouldBurn(record, token))
        assertFalse(
            DikcizInternalHandoff.shouldBurn(record, "u".repeat(64)),
        )
    }

    @Test
    fun b3RecheckPredicates() {
        val enabled = DikcizBridges.State(
            tasker = DikcizBridges.BridgeState(enabled = true, epoch = 1),
            taskerInboundEnabled = true,
            share = DikcizBridges.BridgeState(enabled = true, epoch = 1),
            pluginMappings = listOf(
                DikcizBridges.PluginMapping(
                    id = "plugin-1",
                    eventName = "tasker.event",
                    variables = emptyMap(),
                    secretDigest = "a".repeat(64),
                    createdAt = 1,
                ),
            ),
        )
        assertTrue(DikcizBridges.taskerInboundAllowed(enabled, false))
        assertFalse(DikcizBridges.taskerInboundAllowed(enabled, true))
        assertFalse(
            DikcizBridges.taskerInboundAllowed(
                enabled.copy(taskerInboundEnabled = false), false,
            ),
        )
        assertFalse(
            DikcizBridges.taskerInboundAllowed(
                DikcizBridges.State(), false,
            ),
        )
        // Plugin fire recheck: revoked mapping / wrong digest /
        // disabled bridge all refuse at enqueue time.
        assertTrue(
            DikcizBridges.pluginFireAllowed(
                enabled, false, "plugin-1", "a".repeat(64),
            ),
        )
        assertFalse(
            DikcizBridges.pluginFireAllowed(
                enabled.copy(pluginMappings = emptyList()),
                false, "plugin-1", "a".repeat(64),
            ),
        )
        assertFalse(
            DikcizBridges.pluginFireAllowed(
                enabled, false, "plugin-1", "b".repeat(64),
            ),
        )
        assertFalse(
            DikcizBridges.pluginFireAllowed(
                enabled, true, "plugin-1", "a".repeat(64),
            ),
        )
        assertTrue(DikcizBridges.shareReceiveAllowed(enabled, false))
        assertFalse(DikcizBridges.shareReceiveAllowed(enabled, true))
        assertFalse(
            DikcizBridges.shareReceiveAllowed(
                DikcizBridges.State(), false,
            ),
        )
    }

    @Test
    fun b5LegacyRuleReaffirmationHonoured() {
        val epoch = 1_700_000_000_000L
        // Owner reaffirmed rule:s1 under the 0.46.1 spelling; the
        // runtime script holder is the same unit and passes.
        DikcizBridges.resetForTest(
            DikcizBridges.State(
                muse = DikcizBridges.BridgeState(
                    enabled = true, epoch = epoch,
                    reaffirmedHolders = setOf("rule:s1"),
                ),
            ),
        )
        DikcizBridges.requireBridge(
            DikcizActor.script("s1", setOf("commandMuse")),
            DikcizBridges.BRIDGE_MUSE,
        )
        DikcizBridges.requireBridge(
            DikcizActor.rule("s1", setOf("commandMuse")),
            DikcizBridges.BRIDGE_MUSE,
        )
        // A different holder stays suspended.
        suspended {
            DikcizBridges.requireBridge(
                DikcizActor.script("s2", setOf("commandMuse")),
                DikcizBridges.BRIDGE_MUSE,
            )
        }
    }

    // ---- Cheap: share copy off main, status requireBridge -----------

    @Test
    fun cheapShareCopyOffMainAndStatusGated() {
        val definitions = DikcizBridgeCommands.DEFINITIONS
            .associateBy { it.type }
        assertFalse(
            definitions.getValue(DikcizBridges.TYPE_SHARE_SEND)
                .mainThread,
        )
        assertFalse(
            definitions.getValue(DikcizBridges.TYPE_SHARE_INBOX_MANAGE)
                .mainThread,
        )
        // Status handlers gate on requireBridge: a disabled
        // bridge denies even the owner, and a dormant holder is
        // suspended for status exactly as for run/open.
        DikcizBridges.resetForTest()
        try {
            DikcizBridges.requireBridge(
                DikcizActor.ownerUi("test"),
                DikcizBridges.BRIDGE_TERMUX,
            )
            fail("disabled bridge status must deny")
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals(DikcizBridges.ERROR_DISABLED, expected.code)
        }
    }
}
