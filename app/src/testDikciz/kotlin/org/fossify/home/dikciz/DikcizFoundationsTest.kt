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
    fun hexAndSha256HexMatchKnownVectors() {
        // Negative bytes render as two unsigned hex digits, byte-exact
        // with the "%02x" formatting this encoder replaced.
        assertEquals(
            "000f10ff80",
            DikcizCanonicalJson.hex(byteArrayOf(0, 15, 16, -1, -128)),
        )
        assertEquals("", DikcizCanonicalJson.hex(ByteArray(0)))
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            DikcizCanonicalJson.sha256Hex(ByteArray(0)),
        )
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            DikcizCanonicalJson.sha256Hex("abc".toByteArray(Charsets.UTF_8)),
        )
        // A default locale with localized digits (ar-EG) must
        // not change hex digests or canonical escapes.
        val previous = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(
                java.util.Locale.forLanguageTag("ar-EG"),
            )
            assertEquals(
                "000f10ff80",
                DikcizCanonicalJson.hex(
                    byteArrayOf(0, 15, 16, -1, -128),
                ),
            )
            assertEquals(
                "\"\\u001f\"",
                DikcizCanonicalJson.canonicalize("\u001f"),
            )
        } finally {
            java.util.Locale.setDefault(previous)
        }
    }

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
          "limits": {"maxConfigBytes": 1048576},
          "logging": {"level": "info"},
          "scripts": [{"id":"s1","title":"S","enabled":true,"source":"x","state":$scriptState}],
          "automation": {"apiVersion":1,"policies":[],"scripts":[]},
          "launcher": {"chrome": {"dockMode": "static"}, "home": {
            "homePageId": "home", "selectedPageId": "$selectedPage",
            "pages": [{"id":"home","title":"$title","position":{"column":0,"row":0},
              "widgets":[{"id":"w1","type":"html","title":"W","enabled":true,
                "cell":{"column":0,"row":0,"columnSpan":1,"rowSpan":1},
                "html":"<p>","css":"","javascript":"","state":$scriptState,
                "itemStates":$scriptState}]}]
          }}}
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
        // Privilege: script change is hard privilege; a page title
        // change is soft privilege (home/pages), not hard.
        assertTrue(DikcizConfigDiff.touchesPrivilege(from, to))
        assertTrue(DikcizConfigDiff.touchesHardPrivilege(from, to))
        assertTrue(DikcizConfigDiff.touchesPrivilege(from, configDocument(title = "R")))
        assertFalse(
            DikcizConfigDiff.touchesHardPrivilege(from, configDocument(title = "R")),
        )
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
    // ---- T1b review blockers --------------------------------------

    @Test
    fun crashRecoveryRestoresNewestPreparedWithSelectedPage() {
        val (dir, journal) = tempJournal()
        try {
            // Two prepared entries: only the newest may restore.
            val older = journal.prepare(
                context("ownerUi", "ownerUi:home"),
                configDocument(title = "Older", selectedPage = "home"),
                DikcizCanonicalJson.structuralRevision(configDocument(title = "Mid")),
                now = System.currentTimeMillis() - 2000,
            )
            val newest = journal.prepare(
                context("ownerUi", "ownerUi:home"),
                configDocument(title = "Mid", selectedPage = "home"),
                DikcizCanonicalJson.structuralRevision(configDocument(title = "New")),
                now = System.currentTimeMillis() - 1000,
            )
            var restoredTitle: String? = null
            var restoredSelected: String? = null
            val notice = DikcizUndoRecovery.recover(
                journal,
                DikcizCanonicalJson.structuralRevision(
                    configDocument(title = "MixedTree"),
                ),
            ) { _, document ->
                // Integration shape: the restored document must carry
                // selectedPageId again (structural pre-images strip
                // it, and the config parser requires it).
                val home = document.getJSONObject("launcher").getJSONObject("home")
                restoredSelected = home.getString("selectedPageId")
                restoredTitle = home.getJSONArray("pages").getJSONObject(0)
                    .getString("title")
            }
            assertTrue(notice != null)
            assertEquals("Mid", restoredTitle)
            assertEquals("home", restoredSelected)
            val states = journal.entries().associate { it.undoId to it.state }
            assertEquals(DikcizUndoJournal.STATE_RECOVERED, states[newest.undoId])
            assertEquals(DikcizUndoJournal.STATE_ABORTED, states[older.undoId])
            // Idempotent: a second recovery restores nothing.
            assertNull(
                DikcizUndoRecovery.recover(
                    journal,
                    DikcizCanonicalJson.structuralRevision(configDocument(title = "Mid")),
                ) { _, _ -> fail("restored twice") },
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun crashRecoveryNeverRollsBackOverNewerCommitted() {
        val (dir, journal) = tempJournal()
        try {
            val prepared = journal.prepare(
                context("ownerUi", "ownerUi:home"), configDocument(title = "Before"),
                DikcizCanonicalJson.structuralRevision(configDocument(title = "After")),
                now = System.currentTimeMillis() - 2000,
            )
            journal.appendCommitted(
                context("ownerUi", "ownerUi:home"), configDocument(title = "After"),
                DikcizCanonicalJson.structuralRevision(configDocument(title = "Committed")),
                now = System.currentTimeMillis() - 1000,
            )
            // Current tree diverged from both, but a newer committed
            // entry exists: no rollback over committed state.
            val notice = DikcizUndoRecovery.recover(
                journal,
                DikcizCanonicalJson.structuralRevision(configDocument(title = "Other")),
            ) { _, _ -> fail("rolled back over newer committed state") }
            assertNull(notice)
            assertEquals(
                DikcizUndoJournal.STATE_ABORTED,
                journal.entry(prepared.undoId)?.state,
            )
            val plan = DikcizUndoJournal.recoveryPlan(
                journal.entries(),
                DikcizCanonicalJson.structuralRevision(configDocument(title = "Other")),
            )
            assertNull(plan.restoreEntry)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun crashHandlerWritesBoundedStackAndRotates() {
        val dir = java.nio.file.Files.createTempDirectory("dikciz-crash").toFile()
        try {
            val file = DikcizCrashHandler.writeCrash(
                dir, "main", IllegalStateException("boom"),
            )
            assertTrue(file != null && file.isFile)
            val text = file!!.readText()
            assertTrue(text.contains("IllegalStateException: boom"))
            assertTrue(text.contains("appVersion="))
            assertTrue(text.contains("thread=main"))
            assertTrue(file.length() <= DikcizCrashHandler.MAXIMUM_CRASH_BYTES)
            val names = (1..15).map { "crash-%02d.log".format(it) } +
                listOf("other.log", "crash-notes.txt")
            val delete = DikcizCrashHandler.filesToDelete(names)
            assertEquals(5, delete.size)
            assertEquals("crash-01.log", delete.first())
            assertEquals("crash-05.log", delete.last())
            assertTrue(DikcizCrashHandler.filesToDelete(names.take(3)).isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun suppressedExternalRevisionIsSingleUse() {
        DikcizUndo.suppressedExternalRevision = "sha256:internal"
        assertFalse(DikcizUndo.consumeSuppressedExternalRevision("sha256:external"))
        // Stale suppression cleared by observing another revision.
        assertNull(DikcizUndo.suppressedExternalRevision)
        DikcizUndo.suppressedExternalRevision = "sha256:internal"
        assertTrue(DikcizUndo.consumeSuppressedExternalRevision("sha256:internal"))
        // Consumed: a later external edit to the same revision journals.
        assertFalse(DikcizUndo.consumeSuppressedExternalRevision("sha256:internal"))
    }

    @Test
    fun presenceTypesAreBackgroundAndLeaseAuthorityIsEffective() {
        assertTrue(
            DikcizPresence.TYPES.all { it in DikcizNativeCommands.BACKGROUND_TYPES },
        )
        assertTrue(DikcizPresence.mayManageLease("token:a", "token:a", false))
        assertFalse(DikcizPresence.mayManageLease("token:a", "token:b", false))
        assertTrue(DikcizPresence.mayManageLease("token:a", "ownerUi:home", true))
    }

    @Test
    fun touchesPrivilegeCoversLimitsLoggingChromeHomeWidgets() {
        val base = configDocument()
        fun variant(mutate: (JSONObject) -> Unit): JSONObject =
            JSONObject(base.toString()).also(mutate)
        val cases = mapOf(
            "limits" to variant {
                it.getJSONObject("limits").put("maxConfigBytes", 2048)
            },
            "logging" to variant {
                it.getJSONObject("logging").put("level", "debug")
            },
            "chrome" to variant {
                it.getJSONObject("launcher").getJSONObject("chrome")
                    .put("dockMode", "recents")
            },
            "home" to variant {
                it.getJSONObject("launcher").getJSONObject("home")
                    .put("homePageId", "other")
            },
            "page" to variant { configDocument(title = "Renamed").also { renamed ->
                it.put("launcher", renamed.getJSONObject("launcher"))
            } },
            "widget" to variant {
                it.getJSONObject("launcher").getJSONObject("home")
                    .getJSONArray("pages").getJSONObject(0)
                    .getJSONArray("widgets").getJSONObject(0)
                    .put("title", "Renamed widget")
            },
        )
        for ((name, document) in cases) {
            assertTrue(
                "touchesPrivilege misses $name",
                DikcizConfigDiff.touchesPrivilege(base, document),
            )
        }
        // Hard privilege is the security-bearing subset.
        assertTrue(DikcizConfigDiff.touchesHardPrivilege(base, cases.getValue("limits")))
        assertTrue(DikcizConfigDiff.touchesHardPrivilege(base, cases.getValue("logging")))
        assertFalse(DikcizConfigDiff.touchesHardPrivilege(base, cases.getValue("chrome")))
        assertFalse(DikcizConfigDiff.touchesHardPrivilege(base, cases.getValue("widget")))
        // Navigation/runtime churn touches neither.
        val churn = configDocument(
            scriptState = JSONObject().put("count", 1), selectedPage = "other",
        )
        assertFalse(DikcizConfigDiff.touchesPrivilege(base, churn))
    }

    @Test
    fun scopedUndoOnlyOwnNonDivergedNonHard() {
        // Scoped, non-diverged, soft privilege: allowed.
        assertTrue(DikcizUndoCommands.mayApplyUndo(false, false, false, false))
        // Scoped + diverged (rollback over intervening work): denied.
        assertFalse(DikcizUndoCommands.mayApplyUndo(false, false, true, false))
        // Scoped + hard privilege, even non-diverged: denied.
        assertFalse(DikcizUndoCommands.mayApplyUndo(false, false, false, true))
        // Owner / config authority: allowed in all cases.
        assertTrue(DikcizUndoCommands.mayApplyUndo(true, false, true, true))
        assertTrue(DikcizUndoCommands.mayApplyUndo(false, true, true, true))
    }

    @Test
    fun configDiffPreimageVisibilityFiltersByActor() {
        val (dir, journal) = tempJournal()
        try {
            val revision = DikcizCanonicalJson.structuralRevision(configDocument())
            val mine = journal.appendCommitted(
                context("scopedToken", "aaaaaaaaaaaaaaaa"), configDocument(),
                DikcizCanonicalJson.structuralRevision(configDocument(title = "Mine")),
                now = System.currentTimeMillis() - 2000,
            )
            val theirs = journal.appendCommitted(
                context("scopedToken", "bbbbbbbbbbbbbbbb"), configDocument(),
                DikcizCanonicalJson.structuralRevision(configDocument(title = "Theirs")),
                now = System.currentTimeMillis() - 1000,
            )
            // Newer hidden entry does not shadow the older visible one.
            val visible = journal.preimageForRevision(revision) {
                it.actorLabel == "aaaaaaaaaaaaaaaa"
            }
            assertEquals(mine?.undoId, visible?.first?.undoId)
            assertNull(
                journal.preimageForRevision(revision) {
                    it.actorLabel == "cccccccccccccccc"
                },
            )
            assertEquals(
                theirs?.undoId,
                journal.preimageForRevision(revision)?.first?.undoId,
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun verifyContinuityDetectsDeletedInteriorRows() {
        fun link(seq: Long, prev: String, hash: String) =
            DikcizAuditChain.ChainLink(seq, prev, hash)
        val intact = listOf(
            link(1, DikcizAuditChain.GENESIS_HASH, "h1"),
            link(2, "h1", "h2"),
            link(3, "h2", "h3"),
        )
        assertTrue(DikcizAuditChain.verifyContinuity(intact, 0, null).isEmpty())
        // Interior row deleted: seq gap + prev-hash break.
        val deleted = listOf(intact[0], intact[2])
        val problems = DikcizAuditChain.verifyContinuity(deleted, 0, null)
        assertTrue(problems.any { it.contains("missing seq 2") })
        assertTrue(problems.any { it.contains("prevHash") })
        // Checkpoint continuity: first retained must follow checkpoint.
        assertTrue(
            DikcizAuditChain.verifyContinuity(
                listOf(link(11, "h10", "h11")), checkpointSeq = 10, checkpointHash = "h10",
            ).isEmpty(),
        )
        assertTrue(
            DikcizAuditChain.verifyContinuity(
                listOf(link(12, "h11", "h12")), checkpointSeq = 10, checkpointHash = "h10",
            ).any { it.contains("missing seq 11") },
        )
        assertTrue(
            DikcizAuditChain.verifyContinuity(
                listOf(link(11, "wrong", "h11")), checkpointSeq = 10, checkpointHash = "h10",
            ).any { it.contains("prevHash") },
        )
        // Reconcile intent outcomes.
        assertEquals("interrupted", DikcizAuditChain.reconcileIntentOutcome(null))
        assertEquals("interrupted", DikcizAuditChain.reconcileIntentOutcome("running"))
        assertEquals("completed", DikcizAuditChain.reconcileIntentOutcome("completed"))
        assertEquals("rejected", DikcizAuditChain.reconcileIntentOutcome("rejected"))
        // Aggregate prune count matches the list form.
        assertEquals(2, DikcizAuditChain.pruneCount(4, 2, 100))
        assertEquals(3, DikcizAuditChain.pruneCount(4, 0, 1))
    }

    @Test
    fun snapshotEvictionPartitionsPerActor() {
        val now = 100000000L
        val metas = mutableListOf<DikcizStateSnapshot.SnapshotMeta>()
        metas += DikcizStateSnapshot.SnapshotMeta("owner-1", "owner", now)
        repeat(20) { index ->
            metas += DikcizStateSnapshot.SnapshotMeta(
                "flood-$index", "actor:token:flood", now + index,
            )
        }
        val evict = DikcizStateSnapshot.evictions(metas, now + 1000)
        assertFalse("owner-1" in evict)
        assertEquals(
            20 - DikcizStateSnapshot.MAXIMUM_ACTOR_SNAPSHOTS,
            evict.count { it.startsWith("flood-") },
        )
        // TTL evicts regardless of partition.
        val stale = listOf(
            DikcizStateSnapshot.SnapshotMeta(
                "old", "owner", now - DikcizStateSnapshot.RETENTION_MILLISECONDS - 1,
            ),
        )
        assertTrue("old" in DikcizStateSnapshot.evictions(stale, now))
    }

    @Test
    fun undoAndConfigDiffScriptBucketsAreDedicated() {
        fun grant(type: String) =
            DikcizCommandRegistry.cells(type).single().scriptGrant
        assertEquals("commandUndo", grant("undoApply"))
        assertEquals("commandUndo", grant("undoList"))
        assertEquals("commandUndo", grant("undoPreview"))
        assertEquals("commandConfigDiff", grant("configDiff"))
        assertEquals("commandConfig", grant("configGet"))
    }

}
