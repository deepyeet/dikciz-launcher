package org.fossify.home.dikciz

import java.io.File
import java.nio.file.Files
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * T1b foundations: canonicalisation properties, audit projection and
 * chain math, undo journal crash points and eviction partitions,
 * config/state diff caps, presence classifier, authorizedBy
 * precedence and snapshot read-time filtering. Pure logic; org.json
 * test dependency serves request JSON.
 */
class DikcizFoundationsTest {

    // ---- canonical JSON -------------------------------------------

    @Test
    fun canonicalKeyOrderAndNumberFormatsHashIdentically() {
        val a = DikcizCanonicalJson.parseStrictObject(
            """{"b":1.0,"a":[100,1e2,-0.0,1.50],"c":{"y":2,"x":1}}""",
        )
        val b = DikcizCanonicalJson.parseStrictObject(
            """{"c":{"x":1,"y":2.0},"a":[1E+2,100.0,0,1.5],"b":1}""",
        )
        assertEquals(
            DikcizCanonicalJson.canonicalize(a),
            DikcizCanonicalJson.canonicalize(b),
        )
        assertEquals(
            DikcizCanonicalJson.revisionOf(a),
            DikcizCanonicalJson.revisionOf(b),
        )
        assertEquals(
            """{"a":[100,100,0,1.5],"b":1,"c":{"x":1,"y":2}}""",
            DikcizCanonicalJson.canonicalize(a),
        )
    }

    @Test
    fun canonicalRejectsDuplicateKeysTrailingAndBadNumbers() {
        for (bad in listOf(
            """{"a":1,"a":2}""",
            """{"a":1} extra""",
            """{"a":NaN}""",
            """{"a":01}""",
            """{"a":1,}""",
            """{"a":"\ud800"}""",
        )) {
            try {
                DikcizCanonicalJson.parseStrict(bad)
                fail("accepted $bad")
            } catch (_: DikcizCanonicalJson.CanonicalException) {
                // expected
            }
        }
    }

    @Test
    fun canonicalUnicodeKeysSortByCodePoint() {
        // U+FFFD (BMP) sorts before U+10000 (supplementary) by code
        // point; UTF-16 code-unit order would invert them.
        val document = JSONObject()
            .put("\uD800\uDC00", 1)
            .put("\uFFFD", 2)
        val canonical = DikcizCanonicalJson.canonicalize(document)
        assertTrue(canonical.indexOf('\uFFFD') < canonical.indexOf("\uD800\uDC00"))
        // No Unicode normalisation: composed and decomposed differ.
        assertNotEquals(
            DikcizCanonicalJson.revisionOf(JSONObject().put("k", "\u00E9")),
            DikcizCanonicalJson.revisionOf(JSONObject().put("k", "e\u0301")),
        )
    }

    private fun configDocument(
        scriptState: JSONObject = JSONObject(),
        selectedPage: String = "home",
        title: String = "Home",
    ): JSONObject = JSONObject(
        """
        {
          "version": 4,
          "scripts": [{"id":"s1","title":"S","enabled":true,"source":"x","state":$scriptState}],
          "automation": {"apiVersion":1,"policies":[],"scripts":[]},
          "launcher": {"home": {
            "homePageId": "home", "selectedPageId": "$selectedPage",
            "pages": [{"id":"home","title":"$title","position":{"column":0,"row":0},
              "widgets":[{"id":"w1","type":"html","title":"W","enabled":true,
                "cell":{"column":0,"row":0,"columnSpan":1,"rowSpan":1},
                "html":"<p>","css":"","javascript":"","state":$scriptState,
                "itemStates":$scriptState}]}]
          }}
        }
        """.trimIndent(),
    )

    @Test
    fun structuralRevisionIgnoresRuntimeStateAndSelection() {
        val base = configDocument()
        val churn = configDocument(
            scriptState = JSONObject().put("count", 42),
            selectedPage = "other",
        )
        assertEquals(
            DikcizCanonicalJson.structuralRevision(base),
            DikcizCanonicalJson.structuralRevision(churn),
        )
        assertNotEquals(
            DikcizCanonicalJson.fullRevision(base),
            DikcizCanonicalJson.fullRevision(churn),
        )
        val structural = configDocument(title = "Renamed")
        assertNotEquals(
            DikcizCanonicalJson.structuralRevision(base),
            DikcizCanonicalJson.structuralRevision(structural),
        )
        assertTrue(DikcizCanonicalJson.isRevision(
            DikcizCanonicalJson.structuralRevision(base),
        ))
        assertFalse(DikcizCanonicalJson.isRevision("sha256:xyz"))
    }

    // ---- diffs ------------------------------------------------------

    @Test
    fun jsonDiffCapsAndTruncation() {
        val from = JSONObject()
        val to = JSONObject()
        for (index in 0 until 500) {
            from.put("k$index", index)
            to.put("k$index", index + 1)
        }
        val diff = DikcizJsonDiff.diff(from, to)
        assertTrue(diff.getBoolean("truncated"))
        assertTrue(
            diff.getJSONArray("changes").length() <= DikcizJsonDiff.MAXIMUM_CHANGES,
        )
        assertTrue(diff.getJSONObject("capCounts").length() > 0)
        val stringDiff = DikcizJsonDiff.diff(
            JSONObject().put("a", "x".repeat(1000)),
            JSONObject().put("a", "y".repeat(1000)),
        )
        val change = stringDiff.getJSONArray("changes").getJSONObject(0)
        assertTrue(change.getString("to").length <= 200)
        val missing = DikcizJsonDiff.diff(
            JSONObject().put("a", 1), JSONObject(),
        )
        assertTrue(
            missing.getJSONArray("changes").getJSONObject(0)
                .getJSONObject("to").getBoolean("missing"),
        )
    }

    @Test
    fun configDiffMatchesByIdAndRedactsSource() {
        val from = configDocument()
        val to = configDocument(title = "Renamed")
        to.getJSONArray("scripts").getJSONObject(0).put("source", "secret source")
        val diff = DikcizConfigDiff.diff(from, to, includeSource = false)
        assertEquals("no structural change" == diff.getString("summary"), false)
        val scriptChange = diff.getJSONObject("scripts")
            .getJSONArray("changed").getJSONObject(0)
        assertEquals("s1", scriptChange.getString("id"))
        val sourceChange = scriptChange.getJSONObject("sourceChanges")
            .getJSONObject("source")
        assertTrue(sourceChange.getJSONObject("to").has("sha256"))
        assertFalse(diff.toString().contains("secret source"))
        val withSource = DikcizConfigDiff.diff(from, to, includeSource = true)
        assertFalse(
            withSource.getJSONObject("scripts").getJSONArray("changed")
                .getJSONObject(0).has("sourceChanges"),
        )
        // Privilege: script change touches privilege; title-only does not.
        assertTrue(DikcizConfigDiff.touchesPrivilege(from, to))
        assertFalse(DikcizConfigDiff.touchesPrivilege(from, configDocument(title = "R")))
        val unknown = configDocument().put("ownerNamespace", JSONObject().put("x", 1))
        assertTrue(DikcizConfigDiff.touchesPrivilege(from, unknown))
    }

    // ---- audit ------------------------------------------------------

    @Test
    fun auditProjectionExcludesSecretsAndFreeText() {
        val request = JSONObject()
            .put("type", "backupRestore")
            .put("previewId", "abc")
            .put("passphrase", "hunter2-secret")
            .put("confirm", true)
        val projection = DikcizAuditProjection.projection("backupRestore", request)
        assertFalse(projection.toString().contains("hunter2"))
        val shell = JSONObject()
            .put("type", "shell").put("command", "cat /secret/path")
        assertFalse(
            DikcizAuditProjection.projection("shell", shell).toString()
                .contains("/secret/path"),
        )
        val sms = JSONObject()
            .put("type", "smsSend").put("recipient", "+15551234567")
            .put("body", "private message")
        val smsProjection = DikcizAuditProjection.projection("smsSend", sms)
        assertFalse(smsProjection.toString().contains("private message"))
        assertFalse(smsProjection.toString().contains("5551234567"))
        // Grant IDs are allowlisted: audit must prove what was minted.
        val tokens = JSONObject()
            .put("type", "remoteTokens").put("action", "create")
            .put("permissions", JSONArray(listOf("command.capabilities")))
            .put("name", "my token name")
        val tokenProjection = DikcizAuditProjection.projection("remoteTokens", tokens)
        assertTrue(tokenProjection.toString().contains("command.capabilities"))
        assertFalse(tokenProjection.toString().contains("my token name"))
        // Nested wrapper command projects recursively, still redacted.
        val job = JSONObject().put("type", "commandJobCreate")
            .put(
                "command",
                JSONObject().put("type", "shell").put("command", "rm -rf /secret"),
            )
        assertFalse(
            DikcizAuditProjection.projection("commandJobCreate", job).toString()
                .contains("/secret"),
        )
        // Digests differ when allowlisted fields differ.
        val key = ByteArray(32) { it.toByte() }
        assertNotEquals(
            DikcizAuditProjection.digest(key, "backupRestore", request),
            DikcizAuditProjection.digest(
                key, "backupRestore",
                JSONObject(request.toString()).put("previewId", "def"),
            ),
        )
    }

    @Test
    fun auditChainMathAndPrunePrefix() {
        val key = ByteArray(32) { 7 }
        val row = mapOf<String, Any?>(
            "activityId" to "a", "seq" to 1L, "outcome" to "completed",
        )
        val hash = DikcizAuditChain.rowHash(
            key, DikcizAuditChain.GENESIS_HASH, row,
        )
        assertEquals(
            hash,
            DikcizAuditChain.rowHash(key, DikcizAuditChain.GENESIS_HASH, row),
        )
        assertNotEquals(
            hash,
            DikcizAuditChain.rowHash(key, hash, row),
        )
        val signature = DikcizAuditChain.checkpointSignature(key, 10, hash, 10, 1234)
        assertEquals(
            signature,
            DikcizAuditChain.checkpointSignature(key, 10, hash, 10, 1234),
        )
        assertNotEquals(
            signature,
            DikcizAuditChain.checkpointSignature(key, 11, hash, 10, 1234),
        )
        // Expired interior rows do not extend the prefix.
        assertEquals(
            2,
            DikcizAuditChain.prunePrefixCount(
                listOf(0L, 10L, 1000L, 20L), cutoff = 100, maximumRecords = 100,
            ),
        )
        // Row cap extends the prefix.
        assertEquals(
            3,
            DikcizAuditChain.prunePrefixCount(
                listOf(1000L, 1001L, 1002L, 1003L), cutoff = 0, maximumRecords = 1,
            ),
        )
        assertEquals(60000L, DikcizAuditChain.denialWindow(61000L))
        assertTrue("capability_denied" in DikcizAuditChain.DENIAL_CODES)
    }

    @Test
    fun authorizedByPrecedence() {
        val owner = DikcizRemoteAccess("owner", "owner", setOf("owner")) { true }
        assertEquals(
            "owner",
            DikcizRemotePolicy.authorize(owner, "capabilities", JSONObject()),
        )
        // Explicit beats bundle.
        val both = DikcizRemoteAccess(
            "aaaaaaaaaaaaaaaa", "both",
            setOf("apps.read", "command.appCatalogue.sort.label"),
        ) { true }
        assertEquals(
            "command.appCatalogue.sort.label",
            DikcizRemotePolicy.authorize(
                both, "appCatalogue", JSONObject().put("sort", "label"),
            ),
        )
        val bundleOnly = DikcizRemoteAccess(
            "bbbbbbbbbbbbbbbb", "bundle", setOf("apps.read"),
        ) { true }
        assertEquals(
            "apps.read",
            DikcizRemotePolicy.authorize(
                bundleOnly, "appCatalogue", JSONObject().put("sort", "label"),
            ),
        )
        // Base tool.
        val bare = DikcizRemoteAccess("cccccccccccccccc", "bare", emptySet()) { true }
        assertEquals(
            "base",
            DikcizRemotePolicy.authorize(bare, "deviceInfo", JSONObject()),
        )
        assertNull(DikcizRemotePolicy.authorize(bare, "capabilities", JSONObject()))
        assertNull(DikcizRemotePolicy.authorize(bare, "shell", JSONObject()))
    }

    // ---- undo journal ----------------------------------------------

    private fun tempJournal(): Pair<File, DikcizUndoJournal> {
        val dir = Files.createTempDirectory("undo-test").toFile()
        return dir to DikcizUndoJournal(File(dir, "journal"))
    }

    private fun context(
        kind: String,
        label: String,
        command: String = "configReplace",
    ) = DikcizUndoContext(
        actorLabel = label, actorKind = kind, commandType = command,
        owner = kind == "ownerUi" || kind == "ownerToken",
    )

    @Test
    fun undoPrepareCommitAndCrashDecisions() {
        val (dir, journal) = tempJournal()
        try {
            val before = configDocument()
            val after = configDocument(title = "After")
            val entry = journal.prepare(
                context("ownerUi", "ownerUi:home"), before,
                DikcizCanonicalJson.structuralRevision(after),
            )
            assertEquals(DikcizUndoJournal.STATE_PREPARED, entry.state)
            // Crash points: tree at after -> committed; at before ->
            // aborted; anywhere else -> recovered (restore pre-image).
            assertEquals(
                DikcizUndoJournal.STATE_COMMITTED,
                DikcizUndoJournal.recoveryDecision(
                    entry, DikcizCanonicalJson.structuralRevision(after),
                ),
            )
            assertEquals(
                DikcizUndoJournal.STATE_ABORTED,
                DikcizUndoJournal.recoveryDecision(
                    entry, DikcizCanonicalJson.structuralRevision(before),
                ),
            )
            assertEquals(
                DikcizUndoJournal.STATE_RECOVERED,
                DikcizUndoJournal.recoveryDecision(
                    entry, DikcizCanonicalJson.structuralRevision(
                        configDocument(title = "Mixed"),
                    ),
                ),
            )
            val committed = journal.mark(entry, DikcizUndoJournal.STATE_COMMITTED)
            assertEquals(committed.undoId, journal.entry(entry.undoId)?.undoId)
            val preimage = journal.preimage(committed)
            assertEquals(
                entry.beforeRevision,
                DikcizCanonicalJson.structuralRevision(preimage),
            )
            assertEquals(
                entry.undoId,
                journal.preimageForRevision(entry.beforeRevision)?.first?.undoId,
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun undoCapRefusalAndPartitionEviction() {
        val (dir, journal) = tempJournal()
        try {
            // Incompressible pre-image over the 2 MiB compressed cap.
            val random = java.util.Random(42)
            val blob = ByteArray(3 * 1024 * 1024).also { random.nextBytes(it) }
            val huge = configDocument().put(
                "blob",
                java.util.Base64.getEncoder().encodeToString(blob),
            )
            try {
                journal.prepare(
                    context("scopedToken", "aaaaaaaaaaaaaaaa"), huge,
                    DikcizCanonicalJson.structuralRevision(configDocument()),
                )
                fail("oversized pre-image accepted")
            } catch (exception: DikcizUndoException) {
                assertEquals("undo_unavailable", exception.code)
            }
            // Flooding placed/token partitions never evicts the owner.
            val ownerEntry = journal.appendCommitted(
                context("ownerUi", "ownerUi:home"), configDocument(),
                DikcizCanonicalJson.structuralRevision(configDocument(title = "O")),
            )
            assertTrue(ownerEntry != null)
            repeat(15) { index ->
                journal.appendCommitted(
                    context("script", "script:s$index"), configDocument(),
                    DikcizCanonicalJson.structuralRevision(
                        configDocument(title = "P$index"),
                    ),
                )
            }
            repeat(15) { index ->
                journal.appendCommitted(
                    context("scopedToken", "aaaaaaaaaaaaaaaa"), configDocument(),
                    DikcizCanonicalJson.structuralRevision(
                        configDocument(title = "T$index"),
                    ),
                )
            }
            val entries = journal.entries()
            assertTrue(entries.any { it.undoId == ownerEntry!!.undoId })
            assertTrue(entries.count { it.partition == "placed" } <= 10)
            assertTrue(
                entries.count { it.partition == "token:aaaaaaaaaaaaaaaa" } <= 10,
            )
            val evicted = journal.evictedCounts()
            assertTrue((evicted["placed"] ?: 0) >= 5)
            assertEquals(0L, evicted["owner"] ?: 0)
        } finally {
            dir.deleteRecursively()
        }
    }

    // ---- presence + snapshot filtering ------------------------------

    @Test
    fun presenceClassifierIsHeuristicAndFailClosed() {
        assertEquals(
            "unknown" to "low",
            DikcizPresence.classify(false, false, true, 1.0, true),
        )
        assertEquals(
            "unknown" to "low",
            DikcizPresence.classify(true, true, true, 1.0, true),
        )
        assertEquals(
            "inHand" to "high",
            DikcizPresence.classify(true, false, true, 1.0, false),
        )
        assertEquals(
            "onSurface" to "medium",
            DikcizPresence.classify(true, false, false, 0.0, false),
        )
        assertEquals(
            "unknown" to "low",
            DikcizPresence.classify(true, false, null, null, false),
        )
    }

    @Test
    fun snapshotReadTimeFilteringShrinksRevokedViews() {
        val sections = JSONObject()
            .put("device", JSONObject().put("screenOn", true))
            .put(
                "notifications",
                JSONObject().put("available", true).put("count", 3),
            )
            .put(
                "foreground",
                JSONObject().put("package", "com.example")
                    .put("source", "accessibility").put("confidence", "exact"),
            )
            .put("apps", JSONObject().put("available", true).put("launchableCount", 9))
            .put("launcher", JSONObject().put("available", true))
        val bare = DikcizActor.token(
            DikcizRemoteAccess("aaaaaaaaaaaaaaaa", "bare", emptySet()) { true },
        )
        val filtered = DikcizStateSnapshot.filterSections(sections, bare)
        assertEquals(
            "grant_required",
            filtered.getJSONObject("notifications").getString("reason"),
        )
        assertFalse(filtered.getJSONObject("notifications").has("count"))
        assertTrue(filtered.getJSONObject("foreground").isNull("package"))
        assertEquals(
            "grant_required",
            filtered.getJSONObject("apps").getString("reason"),
        )
        assertEquals(
            "grant_required",
            filtered.getJSONObject("launcher").getString("reason"),
        )
        // Device section is the least sensitive and survives.
        assertTrue(filtered.getJSONObject("device").getBoolean("screenOn"))
        val owner = DikcizActor.ownerUi("home")
        val ownerView = DikcizStateSnapshot.filterSections(sections, owner)
        assertEquals(3, ownerView.getJSONObject("notifications").getInt("count"))
    }
}
