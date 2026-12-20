package org.fossify.home.dikciz

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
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
 * T2-1 (PLAN-REMAINDER.md v4): actor-filtered tool/grant
 * resources, tools/list cursor pagination, _fields boilerplate
 * shortening, frecency_batch parallel read-only execution and
 * file hash:true. Pure-logic only; live MCP/device behaviour is
 * covered by the integration tranche.
 */
class DikcizMcpPerfWave2Test {
    @Before
    fun installDefaults() {
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizRuntimeState.safeMode = false
    }

    @After
    fun tearDown() {
        DikcizPolicy.resetForTest()
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizRuntimeState.safeMode = null
        DikcizFileCommands.installProtectedRootsForTest(emptyList())
    }

    private fun access(
        permissions: Set<String>,
        current: () -> Boolean = { true },
    ) = DikcizRemoteAccess(
        "aaaaaaaaaaaaaaaa", "scoped", permissions, current = current,
    )

    private fun owner() = access(setOf(DikcizRemotePolicy.OWNER))

    private fun resources(): DikcizMcpResources = DikcizMcpResources(
        null,
        DikcizLogger(
            "test", Files.createTempDirectory("t2-1").toFile(),
        ),
    )

    private fun catalogueTools(document: JSONObject): List<JSONObject> {
        val tools = document.getJSONArray("tools")
        return (0 until tools.length()).map(tools::getJSONObject)
    }

    private fun assertInvalid(block: () -> Unit) {
        try {
            block()
            fail("expected validation failure")
        } catch (exception: DikcizAutomationRequestException) {
            assertEquals(
                DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED,
                exception.code,
            )
        }
    }

    // ---- catalogue / grants shape --------------------------------

    @Test
    fun catalogueHas194ToolsAndExactlyOneBatchGrant() {
        val tools = catalogueTools(DikcizMcpControlPlane.toolCatalogue())
        assertEquals(194, tools.size)
        val batch = tools.single { it.getString("name") == "frecency_batch" }
        assertTrue(
            batch.getJSONObject("annotations").getBoolean("readOnlyHint"),
        )
        // B3: zero top-level string-enum selector fields, so the
        // explicit grant derivation cannot explode.
        val properties = batch.getJSONObject("inputSchema")
            .getJSONObject("properties")
        val enumFields = properties.keys().asSequence().filter { key ->
            val schema = properties.getJSONObject(key)
            schema.optString("type") == "string" && schema.has("enum")
        }.toList()
        assertEquals(emptyList<String>(), enumFields)
        val batchGrants = DikcizRemoteCapabilities.entries
            .filter { it.command == "batch" }
        assertEquals(1, batchGrants.size)
        assertEquals("command.batch", batchGrants.single().id)
        assertTrue(batchGrants.single().selectors.isEmpty())
        // No named bundle gains batch. The owner entry is not a
        // bundle: its tools are derived via permits(), which is
        // true for every type, so it legitimately contains batch
        // (review B-1) -- pin that derivation instead.
        val named = DikcizRemotePolicy.namedGrants()
        var ownerSeen = false
        for (index in 0 until named.length()) {
            val grant = named.getJSONObject(index)
            val grantTools = grant.getJSONArray("tools")
            val names = (0 until grantTools.length())
                .map(grantTools::getString)
            if (grant.getString("id") == "owner") {
                ownerSeen = true
                assertTrue("frecency_batch" in names)
            } else {
                assertFalse(grant.getString("id"), "frecency_batch" in names)
            }
        }
        assertTrue(ownerSeen)
        // Registry: one read-only, non-safe-mode wrapper cell.
        val cells = DikcizCommandRegistry.cells("batch")
        assertEquals(1, cells.size)
        assertTrue(cells.single().readOnly)
        assertFalse(cells.single().safeModeAllowed)
        assertEquals(349, DikcizCommandRegistry.CELLS.size)
    }

    @Test
    fun fieldsBoilerplateShortenedEverywhereWithNetSaving() {
        val catalogue = DikcizMcpControlPlane.toolCatalogue()
        val text = catalogue.toString()
        val tools = catalogueTools(catalogue)
        val occurrences = text.split(
            DikcizFieldProjection.FIELDS_DESCRIPTION,
        ).size - 1
        assertEquals(tools.size, occurrences)
        // Native definitions share the same constant via schema().
        val native = DikcizNativeCommands.DEFINITIONS.values.first()
            .toolDocument()
        assertEquals(
            DikcizFieldProjection.FIELDS_DESCRIPTION,
            native.getJSONObject("inputSchema")
                .getJSONObject("properties")
                .getJSONObject(DikcizFieldProjection.KEY_FIELDS)
                .getString("description"),
        )
        val old = "Return only these result field paths " +
            "(dot-separated; numeric segments index arrays). " +
            "Stripped before dispatch; outcome scalars always " +
            "kept. Takes precedence over _ack."
        assertFalse(old in text)
        assertTrue(
            (old.length -
                DikcizFieldProjection.FIELDS_DESCRIPTION.length) *
                tools.size > 0,
        )
    }

    // ---- resources ------------------------------------------------

    @Test
    fun resourcesFailClosedOnNullAndRevokedAccess() {
        val resources = resources()
        val revoked = access(setOf(DikcizRemotePolicy.OWNER)) { false }
        for (candidate in listOf<DikcizRemoteAccess?>(null, revoked)) {
            try {
                resources.compactDocument(candidate, "test")
                fail("compact must fail closed")
            } catch (expected: Exception) {
                assertTrue(
                    expected is DikcizMcpResourceException ||
                        expected is DikcizAutomationRequestException,
                )
            }
            try {
                resources.templates(JSONObject(), candidate)
                fail("templates must fail closed")
            } catch (expected: Exception) {
                assertTrue(
                    expected is DikcizMcpResourceException ||
                        expected is DikcizAutomationRequestException,
                )
            }
            try {
                resources.namedGrantsDocument(candidate)
                fail("grants must fail closed")
            } catch (expected: Exception) {
                assertTrue(
                    expected is DikcizMcpResourceException ||
                        expected is DikcizAutomationRequestException,
                )
            }
            // list/read fail closed too (review B-3): no compact
            // or grants descriptor, and no docs, for null/revoked.
            try {
                resources.list(JSONObject(), candidate)
                fail("list must fail closed")
            } catch (expected: Exception) {
                assertTrue(
                    expected is DikcizMcpResourceException ||
                        expected is DikcizAutomationRequestException,
                )
            }
            try {
                resources.read(
                    JSONObject().put("uri", "frecency://docs/index"),
                    candidate,
                )
                fail("read must fail closed")
            } catch (expected: Exception) {
                assertTrue(
                    expected is DikcizMcpResourceException ||
                        expected is DikcizAutomationRequestException,
                )
            }
            try {
                resources.read(
                    JSONObject()
                        .put("uri", "frecency://grants/named"),
                    candidate,
                )
                fail("grants read must fail closed")
            } catch (expected: Exception) {
                assertTrue(
                    expected is DikcizMcpResourceException ||
                        expected is DikcizAutomationRequestException,
                )
            }
        }
        // filterCatalogue: revoked owner fails closed, null is
        // the documented local path, current owner passes.
        val document = DikcizMcpControlPlane.toolCatalogue()
        try {
            DikcizRemotePolicy.filterCatalogue(document, revoked)
            fail("revoked owner catalogue must fail closed")
        } catch (expected: DikcizAutomationRequestException) {
            // unauthorized
        }
        assertEquals(
            194,
            DikcizRemotePolicy.filterCatalogue(document, null)
                .getJSONArray("tools").length(),
        )
        assertEquals(
            194,
            DikcizRemotePolicy.filterCatalogue(document, owner())
                .getJSONArray("tools").length(),
        )
    }

    @Test
    fun ownerCompactAndToolResources() {
        val resources = resources()
        val compact = resources.compactDocument(owner(), "9.9.9")
        assertEquals("9.9.9", compact.getString("version"))
        assertEquals(194, compact.getInt("count"))
        val tools = compact.getJSONArray("tools")
        for (index in 0 until tools.length()) {
            val tool = tools.getJSONObject(index)
            assertTrue(tool.getString("summary").length <= 120)
            assertTrue(tool.has("required"))
            assertTrue(tool.has("readOnly"))
        }
        val fullBytes = DikcizMcpControlPlane.toolCatalogue()
            .toString().toByteArray(Charsets.UTF_8).size
        val compactBytes = compact.toString()
            .toByteArray(Charsets.UTF_8).size
        assertTrue(
            "compact $compactBytes vs full $fullBytes",
            compactBytes * 3 < fullBytes,
        )
        for (name in listOf(
            "frecency_home_get", "dikciz_home_get", "home_get",
        )) {
            val tool = resources.toolDocument(owner(), name)
            assertNotNull(name, tool)
            assertEquals("frecency_home_get", tool!!.getString("name"))
        }
        assertNull(resources.toolDocument(owner(), "no_such_tool"))
        val templates = resources.templates(JSONObject(), owner())
            .getJSONArray("resourceTemplates")
        assertEquals(1, templates.length())
        assertEquals(
            "frecency://tools/{name}",
            templates.getJSONObject(0).getString("uriTemplate"),
        )
    }

    @Test
    fun scopedResourcesAreFilteredAndGrantsOwnerOnly() {
        val resources = resources()
        val scoped = access(setOf("files.read"))
        val compact = resources.compactDocument(scoped, "test")
        val names = (0 until compact.getJSONArray("tools").length())
            .map {
                compact.getJSONArray("tools").getJSONObject(it)
                    .getString("name")
            }
        assertTrue("frecency_file_read" in names)
        assertFalse("frecency_shell" in names)
        assertFalse("frecency_batch" in names)
        // Unauthorized and unknown are indistinguishable: null.
        assertNull(resources.toolDocument(scoped, "frecency_shell"))
        assertNull(resources.toolDocument(scoped, "no_such_tool"))
        assertNull(resources.namedGrantsDocument(scoped))
        val listed = resources.list(JSONObject(), scoped)
            .getJSONArray("resources")
        val uris = (0 until listed.length()).map {
            listed.getJSONObject(it).getString("uri")
        }
        assertFalse("frecency://grants/named" in uris)
        // Owner grants: derived tools, title (not name), baseTools.
        val grants = resources.namedGrantsDocument(owner())!!
        val named = grants.getJSONArray("namedGrants")
        assertTrue(named.length() > 0)
        var derivedNonEmpty = false
        for (index in 0 until named.length()) {
            val grant = named.getJSONObject(index)
            assertFalse(grant.getString("id").startsWith("command."))
            assertTrue(grant.has("title"))
            assertTrue(grant.has("description"))
            if (grant.getJSONArray("tools").length() > 0) {
                derivedNonEmpty = true
            }
        }
        assertTrue(derivedNonEmpty)
        assertEquals(8, grants.getJSONArray("baseTools").length())
        val ownerList = resources.list(JSONObject(), owner())
            .getJSONArray("resources")
        val ownerUris = (0 until ownerList.length()).map {
            ownerList.getJSONObject(it).getString("uri")
        }
        assertTrue("frecency://grants/named" in ownerUris)
    }

    @Test
    fun scopedToolResourcePreservesEnumNarrowing() {
        val resources = resources()
        val scoped = access(setOf("contacts.read"))
        val tool = resources.toolDocument(
            scoped, "frecency_content_query",
        )
        assertNotNull(tool)
        val resourceEnum = tool!!.getJSONObject("inputSchema")
            .getJSONObject("properties")
            .getJSONObject("resource")
            .getJSONArray("enum")
        val values = (0 until resourceEnum.length())
            .map(resourceEnum::getString)
        assertTrue(values.isNotEmpty())
        assertFalse("sms" in values && values.size > 4)
    }

    // ---- tools/list pagination ------------------------------------

    @Test
    fun toolsPaginationReconstructsCatalogue() {
        val document = DikcizMcpControlPlane.toolCatalogue()
        val seen = mutableListOf<String>()
        var cursor: Any? = "tools1:0"
        var pages = 0
        while (cursor != null) {
            val page = DikcizMcpControlPlane.paginateTools(
                document, cursor,
            )
            val tools = page.getJSONArray("tools")
            assertTrue(tools.length() <= 40)
            for (index in 0 until tools.length()) {
                seen += tools.getJSONObject(index).getString("name")
            }
            cursor = if (page.has("nextCursor")) {
                page.getString("nextCursor")
            } else {
                null
            }
            pages++
            assertTrue(pages < 20)
        }
        assertEquals(194, seen.size)
        assertEquals(194, seen.toSet().size)
        val first = DikcizMcpControlPlane.paginateTools(
            document, "tools1:0",
        )
        assertEquals(40, first.getJSONArray("tools").length())
        assertEquals("tools1:40", first.getString("nextCursor"))
        val tail = DikcizMcpControlPlane.paginateTools(
            document, "tools1:194",
        )
        assertEquals(0, tail.getJSONArray("tools").length())
        assertFalse(tail.has("nextCursor"))
    }

    @Test
    fun toolsPaginationRejectsInvalidCursors() {
        val document = DikcizMcpControlPlane.toolCatalogue()
        val invalid = listOf<Any?>(
            "", "tools1:", "tools1:-1", "tools1:01", "tools1:+1",
            "tools1:1.5", "tools1:195", "tools1:999999999999999999",
            "docs1:0", "tools2:0", 0, true,
            "tools1:" + "1".repeat(60),
        )
        for (cursor in invalid) {
            try {
                DikcizMcpControlPlane.paginateTools(document, cursor)
                fail("cursor $cursor must be rejected")
            } catch (expected: IllegalArgumentException) {
                // -32602 at the dispatch layer.
            }
        }
    }

    // ---- batch parsing --------------------------------------------

    private fun batchRequest(
        vararg calls: JSONObject,
        timeoutMs: Any? = null,
    ): JSONObject {
        val request = JSONObject()
            .put("calls", JSONArray(calls.toList()))
        if (timeoutMs != null) request.put("timeoutMs", timeoutMs)
        return request
    }

    private fun call(
        type: String,
        request: JSONObject? = null,
        id: String? = null,
    ): JSONObject {
        val entry = JSONObject().put("type", type)
        if (request != null) entry.put("request", request)
        if (id != null) entry.put("id", id)
        return entry
    }

    @Test
    fun batchCanonicalisesToolAndOrdinaryNames() {
        val calls = DikcizBatch.parse(
            batchRequest(
                call("frecency_home_get"),
                call("dikciz_home_get"),
                call("homeGet"),
            ),
        )
        assertEquals(
            listOf("homeGet", "homeGet", "homeGet"),
            calls.map { it.type },
        )
        assertInvalid {
            DikcizBatch.parse(batchRequest(call("home_get")))
        }
        assertInvalid {
            DikcizBatch.parse(batchRequest(call("noSuchCommand")))
        }
    }

    @Test
    fun batchDenylistAndSelectorCells() {
        val denied = listOf(
            "batch", "frecency_batch", "dikciz_batch", "sequence",
            "verifiedAction", "jobStart", "jobStatus", "jobsList",
            "jobCancel", "taskerPersist", "shell", "shellStream",
            "remoteAuthEnable", "remoteTokens", "policySimulate",
            "diagnosticsBundle", "screenshot", "displayScreenshot",
        )
        for (type in denied) {
            assertInvalid {
                DikcizBatch.parse(batchRequest(call(type)))
            }
        }
        assertInvalid {
            DikcizBatch.parse(
                batchRequest(
                    call(
                        "eventJournalRead",
                        JSONObject().put("waitMilliseconds", 1),
                    ),
                ),
            )
        }
        DikcizBatch.parse(
            batchRequest(
                call(
                    "eventJournalRead",
                    JSONObject().put("journalId", "epoch")
                        .put("waitMilliseconds", 0),
                ),
            ),
        )
        for (type in listOf("fileList", "fileRead")) {
            assertInvalid {
                DikcizBatch.parse(
                    batchRequest(
                        call(
                            type,
                            JSONObject().put("path", "/sdcard")
                                .put("hash", true),
                        ),
                    ),
                )
            }
        }
        // Mixed selector cells: write variants denied, read allowed.
        assertInvalid {
            DikcizBatch.parse(
                batchRequest(
                    call(
                        "fileManage",
                        JSONObject().put("action", "delete")
                            .put("path", "/sdcard/x"),
                    ),
                ),
            )
        }
        assertInvalid {
            DikcizBatch.parse(
                batchRequest(
                    call(
                        "fileManage",
                        JSONObject().put("action", "bogus")
                            .put("path", "/sdcard/x"),
                    ),
                ),
            )
        }
        DikcizBatch.parse(
            batchRequest(
                call(
                    "fileManage",
                    JSONObject().put("action", "stat")
                        .put("path", "/sdcard/x"),
                ),
                call(
                    "fileManage",
                    JSONObject().put("action", "search")
                        .put("path", "/sdcard")
                        .put("query", "x"),
                ),
                call(
                    "profileSwitch",
                    JSONObject().put("profileId", "p")
                        .put("dryRun", true),
                ),
            ),
        )
        assertInvalid {
            DikcizBatch.parse(
                batchRequest(
                    call(
                        "profileSwitch",
                        JSONObject().put("profileId", "p")
                            .put("dryRun", false),
                    ),
                ),
            )
        }
        assertInvalid {
            DikcizBatch.parse(
                batchRequest(
                    call(
                        "profileSwitch",
                        JSONObject().put("profileId", "p"),
                    ),
                ),
            )
        }
    }

    @Test
    fun batchEnvelopeRules() {
        assertInvalid { DikcizBatch.parse(JSONObject()) }
        assertInvalid {
            DikcizBatch.parse(
                JSONObject().put("calls", JSONArray()),
            )
        }
        assertInvalid {
            DikcizBatch.parse(
                batchRequest(
                    *Array(17) { call("homeGet") },
                ),
            )
        }
        assertInvalid {
            DikcizBatch.parse(
                batchRequest(
                    call(
                        "homeGet",
                        JSONObject().put("type", "homeGet"),
                    ),
                ),
            )
        }
        assertInvalid {
            DikcizBatch.parse(
                batchRequest(
                    call(
                        "homeGet",
                        JSONObject().put("requestId", "x"),
                    ),
                ),
            )
        }
        assertInvalid {
            DikcizBatch.parse(
                batchRequest(
                    call(
                        "homeGet",
                        JSONObject()
                            .put("autoRequestPermissions", true),
                    ),
                ),
            )
        }
        assertInvalid {
            DikcizBatch.parse(
                batchRequest(
                    call("homeGet", id = "a"),
                    call("homeGet", id = "a"),
                ),
            )
        }
        assertInvalid {
            DikcizBatch.parse(batchRequest(call("homeGet", id = "")))
        }
        assertInvalid {
            DikcizBatch.parse(
                batchRequest(call("homeGet", id = "x".repeat(65))),
            )
        }
        assertInvalid {
            DikcizBatch.parse(
                batchRequest(call("homeGet"), timeoutMs = 999),
            )
        }
        assertInvalid {
            DikcizBatch.parse(
                batchRequest(call("homeGet"), timeoutMs = 30_001),
            )
        }
        assertInvalid {
            DikcizBatch.parse(
                batchRequest(call("homeGet"), timeoutMs = "1000"),
            )
        }
        assertEquals(
            15_000,
            DikcizBatch.timeoutMilliseconds(batchRequest(call("homeGet"))),
        )
        // Inner and total byte caps.
        assertInvalid {
            DikcizBatch.parse(
                batchRequest(
                    call(
                        "homeGet",
                        JSONObject().put("pad", "x".repeat(70_000)),
                    ),
                ),
            )
        }
        assertInvalid {
            DikcizBatch.parse(
                batchRequest(
                    *Array(5) {
                        call(
                            "homeGet",
                            JSONObject().put("pad", "x".repeat(60_000)),
                        )
                    },
                ),
            )
        }
        // _ack/_fields stripped before dispatch, kept for projection.
        val parsed = DikcizBatch.parse(
            batchRequest(
                call(
                    "homeGet",
                    JSONObject().put("_ack", true)
                        .put("_fields", JSONArray(listOf("a.b"))),
                ),
            ),
        ).single()
        assertTrue(parsed.slimAck)
        assertEquals(listOf("a.b"), parsed.projectionFields)
        assertFalse(parsed.request.has("_ack"))
        assertFalse(parsed.request.has("_fields"))
        assertInvalid {
            DikcizBatch.parse(
                batchRequest(
                    call(
                        "homeGet",
                        JSONObject().put("_fields", JSONArray(listOf(""))),
                    ),
                ),
            )
        }
    }

    // ---- batch execution ------------------------------------------

    @Test
    fun batchPrechecksAllBeforeAnyDispatch() {
        val events = ConcurrentLinkedQueue<String>()
        val calls = DikcizBatch.parse(
            batchRequest(call("homeGet"), call("homeGet")),
        )
        try {
            DikcizBatch.execute(
                calls, 5_000, "outer",
                precheck = { call, executionId ->
                    events += "precheck:${call.index}:$executionId"
                    if (call.index == 1) {
                        throw DikcizAutomationRequestException(
                            "capability_denied", "denied",
                        )
                    }
                },
                beforeEach = {},
                dispatch = { call, _ ->
                    events += "dispatch:${call.index}"
                    JSONObject()
                },
            )
            fail("precheck failure must deny whole batch")
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals("capability_denied", expected.code)
        }
        assertEquals(
            listOf(
                "precheck:0:batch:outer:0",
                "precheck:1:batch:outer:1",
            ),
            events.toList(),
        )
    }

    @Test
    fun batchExecutesInParallelPreservingOrderAndFailures() {
        val calls = DikcizBatch.parse(
            batchRequest(
                call("homeGet", id = "first"),
                call(
                    "homeGet",
                    JSONObject().put("_fields", JSONArray(listOf("a"))),
                ),
                call("homeGet"),
            ),
        )
        val started = CountDownLatch(3)
        val result = DikcizBatch.execute(
            calls, 10_000, "outer",
            precheck = { _, _ -> },
            beforeEach = {},
            dispatch = { call, _ ->
                started.countDown()
                // Prove overlap: nobody finishes until all started.
                assertTrue(started.await(5, TimeUnit.SECONDS))
                if (call.index == 2) {
                    throw DikcizAutomationRequestException(
                        "boom", "inner failed",
                    )
                }
                JSONObject().put("a", call.index).put("b", "drop")
            },
        )
        assertFalse(result.getBoolean("ok"))
        assertEquals(2, result.getInt("completed"))
        assertEquals(1, result.getInt("failed"))
        assertFalse(result.getBoolean("timedOut"))
        val results = result.getJSONArray("results")
        assertEquals("first", results.getJSONObject(0).getString("id"))
        assertEquals(
            1,
            results.getJSONObject(1).getJSONObject("result")
                .getInt("a"),
        )
        assertFalse(
            results.getJSONObject(1).getJSONObject("result").has("b"),
        )
        assertEquals(
            "boom", results.getJSONObject(2).getString("error"),
        )
    }

    @Test
    fun batchRevocationAndTimeoutEntries() {
        val calls = DikcizBatch.parse(
            batchRequest(call("homeGet"), call("homeGet")),
        )
        val checks = AtomicInteger(0)
        val revoked = DikcizBatch.execute(
            calls, 5_000, "outer",
            precheck = { _, _ -> },
            beforeEach = {
                if (checks.incrementAndGet() > 1) {
                    throw DikcizAutomationRequestException(
                        "auth_required", "revoked",
                    )
                }
            },
            dispatch = { _, _ -> JSONObject().put("ok", true) },
        )
        assertEquals(1, revoked.getInt("completed"))
        assertEquals(1, revoked.getInt("failed"))

        val timedOut = DikcizBatch.execute(
            DikcizBatch.parse(batchRequest(call("homeGet"))),
            1_000, "outer",
            precheck = { _, _ -> },
            beforeEach = {},
            dispatch = { _, _ ->
                Thread.sleep(5_000)
                JSONObject()
            },
        )
        assertTrue(timedOut.getBoolean("timedOut"))
        assertEquals(
            DikcizBatch.ERROR_TIMEOUT,
            timedOut.getJSONArray("results").getJSONObject(0)
                .getString("error"),
        )
    }

    @Test
    fun batchResponseCapTruncatesOversizedInner() {
        val calls = DikcizBatch.parse(
            batchRequest(call("homeGet"), call("homeGet")),
        )
        val big = "x".repeat(1_500_000)
        val result = DikcizBatch.execute(
            calls, 10_000, "outer",
            precheck = { _, _ -> },
            beforeEach = {},
            dispatch = { _, _ -> JSONObject().put("blob", big) },
        )
        val results = result.getJSONArray("results")
        assertEquals(2, results.length())
        assertTrue(results.getJSONObject(0).has("result"))
        val second = results.getJSONObject(1)
        assertTrue(second.getBoolean("truncated"))
        assertEquals(
            "batch_response_limit",
            second.getJSONObject("result").getString("error"),
        )
        // Whole envelope stays valid JSON.
        JSONObject(result.toString())
    }

    @Test
    fun batchScopedGrantsAndSafeMode() {
        val innerOnly = DikcizActor.token(
            access(setOf("command.homeGet")),
        )
        val batchOnly = DikcizActor.token(
            access(setOf("command.batch")),
        )
        // Outer batch needs its own explicit grant.
        try {
            DikcizActorPipeline.requireCommand(
                innerOnly, "batch", JSONObject(), safeMode = false,
                recordAudit = false,
                policyMode = DikcizPolicy.Mode.PRECHECK,
                executionId = "batch-test-outer",
            )
            fail("batch without command.batch must be denied")
        } catch (expected: DikcizAutomationRequestException) {
            // denied
        }
        DikcizActorPipeline.requireCommand(
            batchOnly, "batch", JSONObject(), safeMode = false,
            recordAudit = false,
            policyMode = DikcizPolicy.Mode.PRECHECK,
            executionId = "batch-test-outer-2",
        )
        // Inner grant still required at precheck.
        try {
            DikcizActorPipeline.requireCommand(
                batchOnly, "homeGet", JSONObject(), safeMode = false,
                recordAudit = false,
                policyMode = DikcizPolicy.Mode.PRECHECK,
                executionId = "batch-test-inner",
            )
            fail("inner without grant must be denied")
        } catch (expected: DikcizAutomationRequestException) {
            // denied
        }
        // Safe mode blocks the wrapper even for the owner.
        try {
            DikcizActorPipeline.requireCommand(
                DikcizActor.ownerUi("test"), "batch", JSONObject(),
                safeMode = true, recordAudit = false,
                policyMode = DikcizPolicy.Mode.PRECHECK,
                executionId = "batch-test-safe",
            )
            fail("safe mode must block batch")
        } catch (expected: DikcizAutomationRequestException) {
            // denied
        }
    }

    @Test
    fun batchRateClaimNotDoubleSpent() {
        val rule = JSONObject().put("id", "rate").put("effect", "require")
            .put("commands", JSONArray(listOf("homeGet")))
            .put(
                "require",
                JSONObject().put(
                    "rateLimit",
                    JSONObject().put("maxCalls", 1)
                        .put("windowSeconds", 60),
                ),
            )
        val document = JSONObject().put("version", 1)
            .put("rules", JSONArray(listOf(rule)))
        val validation = DikcizPolicy.validateDocument(document)
        assertTrue(
            "validation errors: ${validation.errors}",
            validation.errors.isEmpty(),
        )
        DikcizPolicy.installForTest(requireNotNull(validation.document))
        val actor = DikcizActor.ownerUi("test")
        val calls = DikcizBatch.parse(batchRequest(call("homeGet")))
        val result = DikcizBatch.execute(
            calls, 5_000, "outer-rate",
            precheck = { call, executionId ->
                DikcizActorPipeline.requireCommand(
                    actor, call.type, call.request, safeMode = false,
                    recordAudit = false,
                    policyMode = DikcizPolicy.Mode.PRECHECK,
                    executionId = executionId,
                )
            },
            beforeEach = {},
            dispatch = { call, executionId ->
                // handleVerifiedCommand + handler re-checks, same ID.
                repeat(2) {
                    DikcizActorPipeline.requireCommand(
                        actor, call.type, call.request,
                        safeMode = false, recordAudit = true,
                        policyMode = DikcizPolicy.Mode.EXECUTE,
                        executionId = executionId,
                    )
                }
                JSONObject().put("ok", true)
            },
        )
        assertTrue(result.getBoolean("ok"))
        // A second batch (new execution IDs) exceeds maxCalls=1.
        try {
            DikcizBatch.execute(
                calls, 5_000, "outer-rate-2",
                precheck = { call, executionId ->
                    DikcizActorPipeline.requireCommand(
                        actor, call.type, call.request,
                        safeMode = false, recordAudit = false,
                        policyMode = DikcizPolicy.Mode.PRECHECK,
                        executionId = executionId,
                    )
                },
                beforeEach = {},
                dispatch = { _, _ -> JSONObject() },
            )
            fail("second batch must exceed the rate limit")
        } catch (expected: DikcizAutomationRequestException) {
            // denied at precheck, nothing dispatched
        }
    }

    @Test
    fun readOnlyCheckIsSelectorCellAware() {
        DikcizMcpControlPlane.requireReadOnlyCommand(
            "fileManage", JSONObject().put("action", "stat"),
        )
        DikcizMcpControlPlane.requireReadOnlyCommand(
            "profileSwitch", JSONObject().put("dryRun", true),
        )
        for ((type, request) in listOf(
            "fileManage" to JSONObject().put("action", "delete"),
            "profileSwitch" to JSONObject().put("dryRun", false),
            "profileSwitch" to JSONObject(),
            "homeGet" to JSONObject()
                .put("autoRequestPermissions", true),
        )) {
            try {
                DikcizMcpControlPlane.requireReadOnlyCommand(
                    type, request,
                )
                fail("$type $request must be blocked read-only")
            } catch (expected: DikcizAutomationRequestException) {
                assertEquals(
                    DikcizMcpControlPlane.ERROR_READ_ONLY_VIOLATION,
                    expected.code,
                )
            }
        }
    }

    // ---- file hash --------------------------------------------------

    private fun tempFile(content: ByteArray): File {
        val file = Files.createTempFile("t2-1-hash", ".bin").toFile()
        file.writeBytes(content)
        file.deleteOnExit()
        return file
    }

    private fun sha256(content: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(content)
            .joinToString("") { "%02x".format(it) }

    @Test
    fun fileHashWholeFileAndSchema() {
        val content = ByteArray(100_000) { (it % 251).toByte() }
        val file = tempFile(content)
        val row = JSONObject()
        DikcizDeviceFiles.addHash(
            row, file, DikcizDeviceFiles.Companion.HashBudget(),
        )
        assertEquals(sha256(content), row.getString("sha256"))
        // Schema: hash is boolean with a description on both tools.
        val tools = catalogueTools(DikcizMcpControlPlane.toolCatalogue())
        for (name in listOf("frecency_file_list", "frecency_file_read")) {
            val hash = tools.single { it.getString("name") == name }
                .getJSONObject("inputSchema")
                .getJSONObject("properties")
                .getJSONObject("hash")
            assertEquals(name, "boolean", hash.getString("type"))
            assertTrue(hash.getString("description").isNotEmpty())
        }
        // Validation: non-boolean hash rejected, boolean accepted.
        DikcizFileCommands.validate(
            "fileRead",
            JSONObject().put("path", "/sdcard/x").put("hash", true),
        )
        assertInvalid {
            DikcizFileCommands.validate(
                "fileRead",
                JSONObject().put("path", "/sdcard/x")
                    .put("hash", "yes"),
            )
        }
    }

    @Test
    fun fileHashCapsAndPerEntryIsolation() {
        val budget = DikcizDeviceFiles.Companion.HashBudget()
        // Sparse file over the 32 MiB per-file cap: skipped.
        val big = Files.createTempFile("t2-1-big", ".bin").toFile()
        big.deleteOnExit()
        java.io.RandomAccessFile(big, "rw").use {
            it.setLength(DikcizFileCommands.MAXIMUM_HASH_BYTES + 1)
        }
        val bigRow = JSONObject()
        DikcizDeviceFiles.addHash(bigRow, big, budget)
        assertTrue(bigRow.isNull("sha256"))
        assertEquals(
            "exceeds_32mib_cap", bigRow.getString("hashSkippedReason"),
        )
        // List file-count limit.
        val full = DikcizDeviceFiles.Companion.HashBudget().apply {
            hashedFiles = DikcizFileCommands.MAXIMUM_LIST_HASH_FILES
        }
        val small = tempFile("abc".toByteArray())
        val limitRow = JSONObject()
        DikcizDeviceFiles.addHash(limitRow, small, full)
        assertEquals(
            "list_hash_limit", limitRow.getString("hashSkippedReason"),
        )
        // Aggregate byte budget.
        val spent = DikcizDeviceFiles.Companion.HashBudget().apply {
            hashedBytes =
                DikcizFileCommands.MAXIMUM_LIST_HASH_TOTAL_BYTES
        }
        val budgetRow = JSONObject()
        DikcizDeviceFiles.addHash(budgetRow, small, spent)
        assertEquals(
            "list_hash_byte_budget",
            budgetRow.getString("hashSkippedReason"),
        )
        // Missing entry isolated; the next entry still hashes.
        val missingRow = JSONObject()
        DikcizDeviceFiles.addHash(
            missingRow, File(small.parentFile, "t2-1-missing-xyz"),
            budget,
        )
        assertTrue(missingRow.has("hashError"))
        val okRow = JSONObject()
        DikcizDeviceFiles.addHash(okRow, small, budget)
        assertEquals(sha256("abc".toByteArray()), okRow.getString("sha256"))
        // Directory: no hash fields at all.
        val dirRow = JSONObject()
        DikcizDeviceFiles.addHash(
            dirRow, Files.createTempDirectory("t2-1-dir").toFile(),
            budget,
        )
        assertFalse(dirRow.has("sha256"))
    }

    @Test
    fun fileHashRefusesSymlinkProtectedAndChanged() {
        val target = tempFile("secret".toByteArray())
        val link = File(target.parentFile, "t2-1-link-${target.name}")
        Files.createSymbolicLink(link.toPath(), target.toPath())
        link.deleteOnExit()
        val linkRow = JSONObject()
        DikcizDeviceFiles.addHash(
            linkRow, link, DikcizDeviceFiles.Companion.HashBudget(),
        )
        assertTrue(linkRow.isNull("sha256"))
        assertEquals(
            "symlink_not_hashed", linkRow.getString("hashError"),
        )
        // Protected root refused before opening.
        DikcizFileCommands.installProtectedRootsForTest(
            listOf(target.parentFile),
        )
        try {
            val protectedRow = JSONObject()
            DikcizDeviceFiles.addHash(
                protectedRow, target, DikcizDeviceFiles.Companion.HashBudget(),
            )
            assertTrue(protectedRow.isNull("sha256"))
            assertTrue(protectedRow.has("hashError"))
        } finally {
            DikcizFileCommands.installProtectedRootsForTest(emptyList())
        }
        // Size change detection via wrong expected size.
        try {
            DikcizDeviceFiles.sha256WholeFile(target, 999)
            fail("size change must be detected")
        } catch (expected: DikcizDeviceFiles.HashFailure) {
            assertEquals("file_changed_during_hash", expected.code)
        }
    }

    @Test
    fun batchInnerFieldValidationDeniesWholeBatch() {
        // Bogus inner field: denied at parse, before execution,
        // not a per-call entry while siblings run (review N-1).
        assertInvalid {
            DikcizBatch.parse(
                batchRequest(
                    call("homeGet"),
                    call(
                        "homeGet",
                        JSONObject().put("bogusField", 1),
                    ),
                ),
            )
        }
        // Missing required inner field.
        assertInvalid {
            DikcizBatch.parse(batchRequest(call("fileRead")))
        }
        assertInvalid {
            DikcizBatch.parse(
                batchRequest(
                    call(
                        "profileSwitch",
                        JSONObject().put("dryRun", true),
                    ),
                ),
            )
        }
        // autoRequestPermissions=false is stripped, not unknown.
        val parsed = DikcizBatch.parse(
            batchRequest(
                call(
                    "homeGet",
                    JSONObject()
                        .put("autoRequestPermissions", false),
                ),
            ),
        ).single()
        assertFalse(parsed.request.has("autoRequestPermissions"))
        // The plane-supplied validateCommand hook runs per inner
        // envelope during parse and can deny the whole batch.
        val seen = mutableListOf<String>()
        assertInvalid {
            DikcizBatch.parse(batchRequest(call("homeGet"))) {
                type, envelope ->
                seen += type
                assertEquals("homeGet", envelope.getString("type"))
                assertTrue(envelope.has("requestId"))
                throw DikcizAutomationRequestException(
                    DikcizAutomationControlPlane
                        .ERROR_VALIDATION_FAILED,
                    "inner value invalid",
                )
            }
        }
        assertEquals(listOf("homeGet"), seen)
    }

    @Test
    fun batchBusyWhenPoolAndQueueSaturated() {
        // 3 batches x 16 blocking inners = 48 submissions against
        // pool 4 + queue 32 = 36 slots: at least one batch must
        // be rejected batch_busy while the latch is held (N-7).
        val release = CountDownLatch(1)
        val outcomes = ConcurrentLinkedQueue<String>()
        val threads = (0 until 3).map { batchIndex ->
            Thread {
                try {
                    DikcizBatch.execute(
                        DikcizBatch.parse(
                            batchRequest(
                                *Array(16) { call("homeGet") },
                            ),
                        ),
                        20_000, "outer-busy-$batchIndex",
                        precheck = { _, _ -> },
                        beforeEach = {},
                        dispatch = { _, _ ->
                            release.await(15, TimeUnit.SECONDS)
                            JSONObject().put("ok", true)
                        },
                    )
                    outcomes += "completed"
                } catch (exception: DikcizAutomationRequestException) {
                    outcomes += exception.code
                }
            }.apply { start() }
        }
        try {
            val deadline = System.nanoTime() +
                TimeUnit.SECONDS.toNanos(10)
            while (DikcizBatch.ERROR_BUSY !in outcomes &&
                System.nanoTime() < deadline
            ) {
                Thread.sleep(25)
            }
            assertTrue(
                "expected a batch_busy rejection, got $outcomes",
                DikcizBatch.ERROR_BUSY in outcomes,
            )
        } finally {
            release.countDown()
        }
        threads.forEach { it.join(20_000) }
        assertTrue(threads.none { it.isAlive })
    }

    @Test
    fun batchTimeoutKeepsCompletedSiblingAndCapsMessages() {
        val result = DikcizBatch.execute(
            DikcizBatch.parse(
                batchRequest(call("homeGet"), call("homeGet")),
            ),
            1_000, "outer-timeout-sibling",
            precheck = { _, _ -> },
            beforeEach = {},
            dispatch = { call, _ ->
                if (call.index == 0) Thread.sleep(5_000)
                JSONObject().put("a", call.index)
            },
        )
        assertTrue(result.getBoolean("timedOut"))
        val results = result.getJSONArray("results")
        assertEquals(
            DikcizBatch.ERROR_TIMEOUT,
            results.getJSONObject(0).getString("error"),
        )
        // Completed before the deadline: real entry, not timeout.
        assertTrue(results.getJSONObject(1).getBoolean("ok"))
        assertEquals(
            1,
            results.getJSONObject(1).getJSONObject("result")
                .getInt("a"),
        )
        // Oversized error messages are capped like results.
        val loud = DikcizBatch.execute(
            DikcizBatch.parse(
                batchRequest(call("homeGet"), call("homeGet")),
            ),
            10_000, "outer-loud",
            precheck = { _, _ -> },
            beforeEach = {},
            dispatch = { _, _ ->
                throw DikcizAutomationRequestException(
                    "boom", "x".repeat(1_500_000),
                )
            },
        )
        assertTrue(
            loud.toString().toByteArray(Charsets.UTF_8).size <=
                DikcizBatch.MAXIMUM_BATCH_RESPONSE_BYTES + 1024,
        )
        JSONObject(loud.toString())
    }

    @Test
    fun fileHashBudgetReservedOnFailure() {
        // Repeated failing entries still consume the caps
        // (review B-2). Protected-root refusal is the cheap
        // deterministic failure seam; reservation happens before
        // sha256WholeFile, so late failures count identically.
        val dir = Files.createTempDirectory("t2-1-hashfail").toFile()
        val file = File(dir, "entry.bin")
        file.writeBytes("abc".toByteArray())
        DikcizFileCommands.installProtectedRootsForTest(listOf(dir))
        try {
            val budget = DikcizDeviceFiles.Companion.HashBudget()
            repeat(DikcizFileCommands.MAXIMUM_LIST_HASH_FILES) {
                val row = JSONObject()
                DikcizDeviceFiles.addHash(row, file, budget)
                assertTrue(row.has("hashError"))
            }
            assertEquals(
                DikcizFileCommands.MAXIMUM_LIST_HASH_FILES,
                budget.hashedFiles,
            )
            val capped = JSONObject()
            DikcizDeviceFiles.addHash(capped, file, budget)
            assertEquals(
                "list_hash_limit",
                capped.getString("hashSkippedReason"),
            )
            // Byte budget: two sparse 32 MiB failures reserve the
            // whole 64 MiB; the third is skipped, not hashed.
            val sparse = File(dir, "sparse.bin")
            java.io.RandomAccessFile(sparse, "rw").use {
                it.setLength(DikcizFileCommands.MAXIMUM_HASH_BYTES)
            }
            val byteBudget = DikcizDeviceFiles.Companion.HashBudget()
            repeat(2) {
                val row = JSONObject()
                DikcizDeviceFiles.addHash(row, sparse, byteBudget)
                assertTrue(row.has("hashError"))
            }
            assertEquals(
                DikcizFileCommands.MAXIMUM_LIST_HASH_TOTAL_BYTES,
                byteBudget.hashedBytes,
            )
            val byteCapped = JSONObject()
            DikcizDeviceFiles.addHash(byteCapped, sparse, byteBudget)
            assertEquals(
                "list_hash_byte_budget",
                byteCapped.getString("hashSkippedReason"),
            )
        } finally {
            DikcizFileCommands.installProtectedRootsForTest(emptyList())
        }
    }
}
