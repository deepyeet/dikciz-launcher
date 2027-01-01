package org.fossify.home.dikciz

import java.io.File
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * R1: names-only backup comparison, Move and Week modes.
 * The synthetic tests pin the allowed lists. The real-archive
 * test is the owner's tool: it runs only when
 * FRECENCY_BACKUP_A, FRECENCY_BACKUP_B and
 * FRECENCY_BACKUP_PASSWORD are set in the environment (mode
 * from FRECENCY_BACKUP_COMPARE_MODE, move or week; a second
 * password may be given as FRECENCY_BACKUP_PASSWORD_B). It
 * validates both archives through
 * [DikcizBackupCompare.validatePayload] before comparing,
 * and prints differing key names only, never values and
 * never the password. `make backup-compare` wraps it.
 */
class DikcizBackupCompareTest {
    private fun row(name: String, data: String): JSONObject =
        JSONObject()
            .put("name", name)
            .put("path", name)
            .put(
                "data",
                Base64.getEncoder()
                    .encodeToString(data.toByteArray(Charsets.UTF_8)),
            )
            .put(
                "sha256",
                DikcizBackupCodec.digest(data.toByteArray(Charsets.UTF_8)),
            )

    private fun eventsJson(packages: List<String>): String {
        val array = JSONArray()
        packages.forEachIndexed { index, packageName ->
            array.put(
                JSONObject().put("p", packageName)
                    .put("t", index + 1).put("s", "home"),
            )
        }
        return JSONObject().put("version", 1)
            .put("events", array).toString()
    }

    private fun payload(): JSONObject = JSONObject()
        .put("version", 3)
        .put("createdAt", 1000)
        .put("archiveUuid", "first")
        .put(
            "source",
            JSONObject().put("packageName", "old.example")
                .put("versionName", "0.123.0"),
        )
        .put("preset", "full")
        .put("includesHistory", true)
        .put(
            "configuration",
            JSONObject().put(
                "launcher",
                JSONObject()
                    .put(
                        "home",
                        JSONObject().put(
                            "pages",
                            JSONArray().put(
                                JSONObject().put(
                                    "widgets",
                                    JSONArray().put(
                                        JSONObject()
                                            .put("type", "provider")
                                            .put("appWidgetId", 42)
                                            .put("title", "Weather"),
                                    ).put(
                                        JSONObject()
                                            .put("type", "html")
                                            .put(
                                                "state",
                                                JSONObject()
                                                    .put("count", 1),
                                            ),
                                    ),
                                ),
                            ),
                        ),
                    )
                    .put(
                        "categories",
                        JSONObject().put("version", 1).put(
                            "categories",
                            JSONArray().put(
                                JSONObject().put("id", "tools")
                                    .put("title", "Tools")
                                    .put(
                                        "components",
                                        JSONArray()
                                            .put("com.example.a/.Main"),
                                    ),
                            ),
                        ),
                    ),
            ),
        )
        .put(
            "files",
            JSONArray()
                .put(row("pages/home/state.json", "{\"scroll\":1}"))
                .put(row("themes/mine.json", "{\"accent\":\"red\"}")),
        )
        .put(
            "history",
            JSONArray().put(
                row(
                    "frecency-events.json",
                    eventsJson(listOf("com.example.a")),
                ),
            ),
        )
        .put(
            "searchDocuments",
            JSONArray().put(
                JSONObject().put("collection", "notes")
                    .put("id", "n1").put("title", "One"),
            ),
        )
        .put("reEnrolmentManifest", JSONArray())
        .put(
            "omitted",
            JSONObject().put("documentUris", 0)
                .put("documentPayloads", 0),
        )

    private fun copy(payload: JSONObject): JSONObject =
        JSONObject(payload.toString())

    private fun compare(
        a: JSONObject,
        b: JSONObject,
        mode: DikcizBackupCompare.Mode,
    ) = DikcizBackupCompare.compare(a, b, mode)

    private fun withHistory(
        base: JSONObject,
        name: String,
        data: String,
    ): JSONObject = copy(base).put(
        "history",
        JSONArray().put(row(name, data)),
    )

    private fun categoriesOf(payload: JSONObject): JSONObject =
        payload.getJSONObject("configuration")
            .getJSONObject("launcher").getJSONObject("categories")

    private fun categoryRows(payload: JSONObject): JSONArray =
        categoriesOf(payload).getJSONArray("categories")

    @Test
    fun moveAllowsOnlyTheVolatileList() {
        val a = payload()
        val b = copy(a)
        b.put("createdAt", 2000)
        b.put("archiveUuid", "second")
        b.getJSONObject("source").put("packageName", "new.example")
        b.put(
            "reEnrolmentManifest",
            JSONArray().put(
                JSONObject().put("id", "bridges").put("count", 1),
            ),
        )
        b.getJSONObject("omitted").put("documentUris", 3)
        val widget = b.getJSONObject("configuration")
            .getJSONObject("launcher").getJSONObject("home")
            .getJSONArray("pages").getJSONObject(0)
            .getJSONArray("widgets").getJSONObject(0)
        widget.put("appWidgetId", 7)
        val result = compare(a, b, DikcizBackupCompare.Mode.MOVE)
        assertEquals(emptyList<String>(), result.unexpected)
    }

    @Test
    fun moveReportsNamesNeverValues() {
        val a = payload()
        val b = copy(a)
        val widget = b.getJSONObject("configuration")
            .getJSONObject("launcher").getJSONObject("home")
            .getJSONArray("pages").getJSONObject(0)
            .getJSONArray("widgets").getJSONObject(0)
        widget.put("title", "SecretTitleValue")
        val result = compare(a, b, DikcizBackupCompare.Mode.MOVE)
        assertEquals(1, result.unexpected.size)
        assertTrue(result.unexpected.single().endsWith(".title"))
        assertFalse(result.unexpected.single().contains("SecretTitleValue"))
        assertFalse(result.unexpected.single().contains("Weather"))
    }

    @Test
    fun moveFlagsWidgetStateAndHistoryChanges() {
        val a = payload()
        val b = copy(a)
        b.put(
            "files",
            JSONArray()
                .put(row("pages/home/state.json", "{\"scroll\":2}"))
                .put(row("themes/mine.json", "{\"accent\":\"red\"}")),
        )
        b.put(
            "history",
            JSONArray().put(
                row(
                    "frecency-events.json",
                    eventsJson(
                        listOf("com.example.a", "com.example.b"),
                    ),
                ),
            ),
        )
        val result = compare(a, b, DikcizBackupCompare.Mode.MOVE)
        assertTrue(
            result.unexpected.any { it.startsWith("files[pages/home/state.json]") },
        )
        assertTrue(
            result.unexpected.any { it.startsWith("history[frecency-events.json]") },
        )
    }

    @Test
    fun weekAllowsHistoryGrowthAndWidgetState() {
        val a = payload()
        val b = copy(a)
        val html = b.getJSONObject("configuration")
            .getJSONObject("launcher").getJSONObject("home")
            .getJSONArray("pages").getJSONObject(0)
            .getJSONArray("widgets").getJSONObject(1)
        html.getJSONObject("state").put("count", 9)
        b.put(
            "files",
            JSONArray()
                .put(row("pages/home/state.json", "{\"scroll\":2}"))
                .put(row("themes/mine.json", "{\"accent\":\"red\"}")),
        )
        b.put(
            "history",
            JSONArray().put(
                row(
                    "frecency-events.json",
                    eventsJson(
                        listOf("com.example.a", "com.example.b"),
                    ),
                ),
            ),
        )
        val result = compare(a, b, DikcizBackupCompare.Mode.WEEK)
        assertEquals(emptyList<String>(), result.unexpected)
        assertTrue(result.allowed.isNotEmpty())
    }

    @Test
    fun weekCategoryAdditionsAreListedForConfirmation() {
        val a = payload()
        val b = copy(a)
        categoryRows(b).getJSONObject(0)
            .getJSONArray("components")
            .put("com.example.new/.Main")
        val result = compare(a, b, DikcizBackupCompare.Mode.WEEK)
        assertTrue(
            result.unexpected.any {
                it.contains("com.example.new/.Main") &&
                    it.contains("addition - confirm")
            },
        )
        assertFalse(
            result.allowed.joinToString().contains("com.example.new"),
        )
    }

    @Test
    fun weekFlagsCategoryOrderDuplicateIdsAndOtherKeys() {
        val a = payload()
        categoryRows(a).put(
            JSONObject().put("id", "media").put("title", "Media")
                .put(
                    "components",
                    JSONArray().put("com.example.m/.Main"),
                ),
        )
        categoryRows(a).getJSONObject(0).getJSONArray("components")
            .put("com.example.b/.Main")

        val reordered = copy(a)
        val rows = categoryRows(reordered)
        val first = rows.getJSONObject(0)
        rows.put(0, rows.getJSONObject(1))
        rows.put(1, first)
        assertTrue(
            compare(a, reordered, DikcizBackupCompare.Mode.WEEK)
                .unexpected.any { it.endsWith(".categories.order") },
        )

        val componentsReordered = copy(a)
        categoryRows(componentsReordered).getJSONObject(0)
            .put(
                "components",
                JSONArray().put("com.example.b/.Main")
                    .put("com.example.a/.Main"),
            )
        assertTrue(
            compare(
                a, componentsReordered,
                DikcizBackupCompare.Mode.WEEK,
            ).unexpected.any { it.endsWith(".components.order") },
        )

        val duplicated = copy(a)
        categoryRows(duplicated).put(
            JSONObject().put("id", "TOOLS").put("title", "Tools")
                .put("components", JSONArray()),
        )
        assertTrue(
            compare(a, duplicated, DikcizBackupCompare.Mode.WEEK)
                .unexpected.any { it.contains("(duplicate)") },
        )

        val otherKeys = copy(a)
        categoriesOf(otherKeys).put("extra", 1)
        categoryRows(otherKeys).getJSONObject(0).put("icon", "x")
        val otherResult =
            compare(a, otherKeys, DikcizBackupCompare.Mode.WEEK)
        assertTrue(
            otherResult.unexpected.any { it.endsWith(".categories.extra") },
        )
        assertTrue(
            otherResult.unexpected.any { it.endsWith("[tools].icon") },
        )
    }

    @Test
    fun weekFlagsShrinkingOrMissingHistory() {
        val a = payload()
        val shrank = withHistory(
            a, "frecency-events.json", eventsJson(emptyList()),
        )
        assertTrue(
            compare(a, shrank, DikcizBackupCompare.Mode.WEEK)
                .unexpected.any { it.contains("shrank") },
        )
        val missing = copy(a)
        missing.put("history", JSONArray())
        assertTrue(
            compare(a, missing, DikcizBackupCompare.Mode.WEEK)
                .unexpected.any { it.startsWith("history[") },
        )
        val corrupt = withHistory(
            a, "frecency-events.json", "not json at all",
        )
        assertTrue(
            compare(a, corrupt, DikcizBackupCompare.Mode.WEEK)
                .unexpected.any { it.contains("(schema)") },
        )
        val garbageObject = withHistory(
            a, "frecency-events.json",
            "{\"version\":1,\"events\":\"nope\",\"padding\":\"" +
                "x".repeat(500) + "\"}",
        )
        assertTrue(
            compare(a, garbageObject, DikcizBackupCompare.Mode.WEEK)
                .unexpected.any { it.contains("(schema)") },
        )
    }

    @Test
    fun weekHistoryGrowthIsByEventCountNotByteSize() {
        val longPackage = "com.example." + "a".repeat(200)
        val a = withHistory(
            payload(), "frecency-events.json",
            eventsJson(listOf("com.example.a", "com.example.b")),
        )
        // Fewer events, many more bytes: still a shrink.
        val fewerButBigger = withHistory(
            a, "frecency-events.json", eventsJson(listOf(longPackage)),
        )
        assertTrue(
            compare(a, fewerButBigger, DikcizBackupCompare.Mode.WEEK)
                .unexpected.any { it.contains("shrank") },
        )
        // More events, fewer bytes: growth.
        val longFirst = withHistory(
            payload(), "frecency-events.json",
            eventsJson(listOf(longPackage)),
        )
        val moreButSmaller = withHistory(
            longFirst, "frecency-events.json",
            eventsJson(listOf("com.example.a", "com.example.b")),
        )
        val result = compare(
            longFirst, moreButSmaller,
            DikcizBackupCompare.Mode.WEEK,
        )
        assertEquals(emptyList<String>(), result.unexpected)
    }

    @Test
    fun weekShrinkOnlyAsRolloverNearTheEventCap() {
        fun withEvents(count: Int): JSONObject = withHistory(
            payload(), "frecency-events.json",
            eventsJson(List(count) { "com.example.a" }),
        )
        val cap = DikcizLaunchEventLog.MAXIMUM_EVENTS
        // Rollover near the cap: allowed.
        assertEquals(
            emptyList<String>(),
            compare(
                withEvents(cap), withEvents(cap - 10),
                DikcizBackupCompare.Mode.WEEK,
            ).unexpected,
        )
        // At the cap but collapsing: not rollover.
        assertTrue(
            compare(
                withEvents(cap), withEvents(100),
                DikcizBackupCompare.Mode.WEEK,
            ).unexpected.any { it.contains("shrank") },
        )
        // Below the near-cap band: any shrink is listed.
        assertTrue(
            compare(
                withEvents(cap - 1000), withEvents(cap - 1010),
                DikcizBackupCompare.Mode.WEEK,
            ).unexpected.any { it.contains("shrank") },
        )
        // Over the cap does not load as a real event log.
        assertTrue(
            compare(
                withEvents(cap), withEvents(cap + 1),
                DikcizBackupCompare.Mode.WEEK,
            ).unexpected.any { it.contains("(schema)") },
        )
    }

    @Test
    fun weekFlagsAppearingHistoryAndIncludesHistoryFlip() {
        val a = payload()
        a.put("history", JSONArray())
        a.put("includesHistory", false)
        val b = payload()
        val result = compare(a, b, DikcizBackupCompare.Mode.WEEK)
        assertTrue(
            result.unexpected.any {
                it == "history[frecency-events.json]"
            },
        )
        assertTrue("includesHistory" in result.unexpected)
        assertFalse(
            result.allowed.any { it.startsWith("history[") },
        )

        val flipOnly = copy(b)
        flipOnly.put("includesHistory", false)
        assertTrue(
            "includesHistory" in compare(
                b, flipOnly, DikcizBackupCompare.Mode.WEEK,
            ).unexpected,
        )
    }

    @Test
    fun weekHistoryStoresLoadThroughTheirRealSchema() {
        val nowHour = System.currentTimeMillis() / 3_600_000L
        // name, before, valid after, schema-invalid after
        val cases = listOf(
            listOf(
                "frecency-signals.json",
                "{\"search\":{\"com.example.a\":{\"20000\":1}}}",
                "{\"search\":{\"com.example.a\":{\"20000\":2}}}",
                "{\"bogus\":{\"com.example.a\":{\"20000\":9}}}",
            ),
            listOf(
                "frecency-seasonal.json",
                "{\"version\":1,\"packages\":" +
                    "{\"com.example.a\":{\"0\":1}}}",
                "{\"version\":1,\"packages\":" +
                    "{\"com.example.a\":{\"0\":2}}}",
                "{\"version\":1,\"packages\":" +
                    "{\"com.example.a\":{\"12\":9}}}",
            ),
            listOf(
                "frecency-dock-stability.json",
                "{\"order\":[\"com.example.a\"]," +
                    "\"epochDay\":20000,\"churnSpent\":3}",
                "{\"order\":[\"com.example.b\"]," +
                    "\"epochDay\":20001,\"churnSpent\":0}",
                "{\"order\":[\"not a package\"]," +
                    "\"epochDay\":20001,\"churnSpent\":0}",
            ),
            listOf(
                "control/share-pair-ranking.json",
                "{\"version\":1,\"pairs\":[{\"s\":\"share\"," +
                    "\"c\":\"url\",\"t\":\"x\",\"n\":1,\"u\":1}]}",
                "{\"version\":1,\"pairs\":[{\"s\":\"share\"," +
                    "\"c\":\"url\",\"t\":\"x\",\"n\":2,\"u\":2}]}",
                "{\"version\":1,\"pairs\":[{\"s\":\"share\"," +
                    "\"c\":\"bogus\",\"t\":\"x\",\"n\":9,\"u\":2}]}",
            ),
            listOf(
                "app-graph-v1.json",
                "{\"v\":1,\"t\":0,\"k\":[],\"e\":[]}",
                "{\"v\":1,\"t\":$nowHour,\"k\":[" +
                    "\"com.example.a/.Main\"," +
                    "\"com.example.b/.Main\"]," +
                    "\"e\":[[0,1,1000,0,0]]}",
                "{\"v\":1,\"t\":$nowHour,\"k\":[" +
                    "\"com.example.a/.Main\"]," +
                    "\"e\":[[0,0,1000,0,0]]}",
            ),
        )
        for (case in cases) {
            val (name, before, valid) = case
            val invalid = case[3]
            val a = withHistory(payload(), name, before)
            val grown = compare(
                a, withHistory(a, name, valid),
                DikcizBackupCompare.Mode.WEEK,
            )
            assertEquals(
                "$name valid growth: ${grown.unexpected}",
                emptyList<String>(), grown.unexpected,
            )
            val broken = compare(
                a, withHistory(a, name, invalid),
                DikcizBackupCompare.Mode.WEEK,
            )
            assertTrue(
                "$name schema-invalid: ${broken.unexpected}",
                broken.unexpected.any { it.contains("(schema)") },
            )
        }
    }

    @Test
    fun weekFlagsCategoryRemovalAndTitleChange() {
        val a = payload()
        val b = copy(a)
        val category = categoryRows(b).getJSONObject(0)
        category.put("title", "Renamed")
        category.put("components", JSONArray())
        val result = compare(a, b, DikcizBackupCompare.Mode.WEEK)
        assertTrue(result.unexpected.any { it.endsWith(".title") })
        assertTrue(result.unexpected.any { it.contains("removals") })
    }

    @Test
    fun duplicateRowsBadShaAndUnknownHistoryAreFlagged() {
        val a = payload()

        val duplicateFile = copy(a)
        duplicateFile.getJSONArray("files")
            .put(row("themes/mine.json", "{\"accent\":\"blue\"}"))
        assertTrue(
            compare(a, duplicateFile, DikcizBackupCompare.Mode.WEEK)
                .unexpected.any {
                    it == "files[themes/mine.json] (duplicate)"
                },
        )

        val duplicateHistory = copy(a)
        duplicateHistory.getJSONArray("history").put(
            row(
                "frecency-events.json",
                eventsJson(listOf("com.example.a")),
            ),
        )
        assertTrue(
            compare(a, duplicateHistory, DikcizBackupCompare.Mode.WEEK)
                .unexpected.any { it.contains("(duplicate)") },
        )

        val duplicateDocument = copy(a)
        duplicateDocument.getJSONArray("searchDocuments").put(
            JSONObject().put("collection", "notes")
                .put("id", "n1").put("title", "Copy"),
        )
        assertTrue(
            compare(a, duplicateDocument, DikcizBackupCompare.Mode.WEEK)
                .unexpected.any { it.contains("(duplicate)") },
        )

        val badFileSha = copy(a)
        badFileSha.getJSONArray("files").getJSONObject(1)
            .put("sha256", "0".repeat(64))
        assertTrue(
            compare(a, badFileSha, DikcizBackupCompare.Mode.WEEK)
                .unexpected.any {
                    it == "files[themes/mine.json].sha256"
                },
        )

        val badHistorySha = copy(a)
        badHistorySha.getJSONArray("history").getJSONObject(0)
            .put("sha256", "0".repeat(64))
        assertTrue(
            compare(a, badHistorySha, DikcizBackupCompare.Mode.WEEK)
                .unexpected.any {
                    it == "history[frecency-events.json].sha256"
                },
        )

        val unknownHistory = withHistory(
            a, "mystery-history.json", "{\"version\":1}",
        )
        assertTrue(
            compare(a, unknownHistory, DikcizBackupCompare.Mode.WEEK)
                .unexpected.any { it.contains("(unknown)") },
        )
    }

    @Test
    fun documentDifferenceNamesTheCollectionOnly() {
        val a = payload()
        val b = copy(a)
        b.getJSONArray("searchDocuments").getJSONObject(0)
            .put("title", "ChangedSecretTitle")
        val result = compare(a, b, DikcizBackupCompare.Mode.WEEK)
        assertEquals(
            listOf("searchDocuments[notes]"),
            result.unexpected,
        )
    }

    @Test
    fun invalidCompareModeIsAnError() {
        assertEquals(
            DikcizBackupCompare.Mode.MOVE,
            DikcizBackupCompare.parseMode(null),
        )
        assertEquals(
            DikcizBackupCompare.Mode.MOVE,
            DikcizBackupCompare.parseMode(" move "),
        )
        assertEquals(
            DikcizBackupCompare.Mode.WEEK,
            DikcizBackupCompare.parseMode("WEEK"),
        )
        for (invalid in listOf("wek", "monthly", "move week")) {
            try {
                DikcizBackupCompare.parseMode(invalid)
                fail("mode '$invalid' must be refused")
            // detekt: the refusal is the assertion
            } catch (expected: IllegalArgumentException) {
                assertTrue(
                    expected.message!!.contains("move or week"),
                )
            }
        }
    }

    private fun fileRow(path: String, data: String): JSONObject =
        JSONObject().put("path", path)
            .put(
                "data",
                Base64.getEncoder()
                    .encodeToString(data.toByteArray(Charsets.UTF_8)),
            )
            .put(
                "sha256",
                DikcizBackupCodec.digest(data.toByteArray(Charsets.UTF_8)),
            )

    private fun historyRow(name: String, data: String): JSONObject =
        JSONObject().put("name", name)
            .put(
                "data",
                Base64.getEncoder()
                    .encodeToString(data.toByteArray(Charsets.UTF_8)),
            )
            .put(
                "sha256",
                DikcizBackupCodec.digest(data.toByteArray(Charsets.UTF_8)),
            )

    /** A payload that passes restore's parsePayload. */
    private fun validPayload(): JSONObject = JSONObject()
        .put("version", 3)
        .put("createdAt", 1000)
        .put("archiveUuid", "archive")
        .put(
            "source",
            JSONObject().put("packageName", "com.example.launcher")
                .put("versionName", "0.123.0"),
        )
        .put("preset", "full")
        .put("includesHistory", true)
        .put(
            "configuration",
            JSONObject().put("launcher", JSONObject()),
        )
        .put(
            "files",
            JSONArray().put(fileRow("config.json", "{}")),
        )
        .put(
            "history",
            JSONArray().put(
                historyRow(
                    "frecency-events.json",
                    eventsJson(listOf("com.example.a")),
                ),
            ),
        )
        .put("searchDocuments", JSONArray())
        .put("reEnrolmentManifest", JSONArray())
        .put(
            "omitted",
            JSONObject().put("documentUris", 0)
                .put("documentPayloads", 0),
        )

    private fun assertRefused(payload: JSONObject) {
        try {
            DikcizBackupCompare.validatePayload(payload)
            fail("payload must be refused: $payload")
        // detekt: the refusal is the assertion
        } catch (expected: DikcizAutomationRequestException) {
            // Refused by parsePayload or the row checks.
        }
    }

    @Test
    fun realArchiveValidationRefusesMalformedPayloads() {
        DikcizBackupCompare.validatePayload(validPayload())

        val unknownTopKey = validPayload().put("surprise", 1)
        assertRefused(unknownTopKey)

        val duplicateFile = validPayload()
        duplicateFile.getJSONArray("files")
            .put(fileRow("config.json", "{}"))
        assertRefused(duplicateFile)

        val badFileSha = validPayload()
        badFileSha.getJSONArray("files").getJSONObject(0)
            .put("sha256", "0".repeat(64))
        assertRefused(badFileSha)

        val unknownFileRoot = validPayload()
        unknownFileRoot.put(
            "files",
            JSONArray().put(fileRow("secrets/keys.json", "{}")),
        )
        assertRefused(unknownFileRoot)

        val duplicateHistory = validPayload()
        duplicateHistory.getJSONArray("history").put(
            historyRow(
                "frecency-events.json",
                eventsJson(listOf("com.example.a")),
            ),
        )
        assertRefused(duplicateHistory)

        val badHistorySha = validPayload()
        badHistorySha.getJSONArray("history").getJSONObject(0)
            .put("sha256", "0".repeat(64))
        assertRefused(badHistorySha)

        val unknownHistory = validPayload()
        unknownHistory.put(
            "history",
            JSONArray().put(
                historyRow("mystery-history.json", "{\"version\":1}"),
            ),
        )
        assertRefused(unknownHistory)

        val historySchema = validPayload()
        historySchema.put(
            "history",
            JSONArray().put(
                historyRow(
                    "frecency-events.json",
                    "{\"version\":1,\"events\":\"nope\"}",
                ),
            ),
        )
        assertRefused(historySchema)
    }

    @Test
    fun compareRealArchivesFromEnvironment() {
        val pathA = System.getenv("FRECENCY_BACKUP_A")
        val pathB = System.getenv("FRECENCY_BACKUP_B")
        val password = System.getenv("FRECENCY_BACKUP_PASSWORD")
        assumeTrue(
            "set FRECENCY_BACKUP_A/B/PASSWORD to compare real archives",
            !pathA.isNullOrBlank() && !pathB.isNullOrBlank() &&
                !password.isNullOrBlank(),
        )
        val passwordB = System.getenv("FRECENCY_BACKUP_PASSWORD_B")
            ?.takeIf { it.isNotBlank() } ?: password
        val mode = DikcizBackupCompare.parseMode(
            System.getenv("FRECENCY_BACKUP_COMPARE_MODE"),
        )
        fun load(path: String, secret: String): JSONObject {
            val plain = DikcizBackupCodec.decrypt(
                File(path).readBytes(), secret.toCharArray(),
            )
            val payload = try {
                JSONObject(plain.toString(Charsets.UTF_8))
            } finally {
                plain.fill(0)
            }
            // A real archive must pass restore validation
            // before it is compared as a backup.
            DikcizBackupCompare.validatePayload(payload)
            return payload
        }
        val result = DikcizBackupCompare.compare(
            load(pathA!!, password!!),
            load(pathB!!, passwordB!!),
            mode,
        )
        println("backup-compare mode=$mode allowed=${result.allowed}")
        println("backup-compare mode=$mode unexpected=${result.unexpected}")
        assertTrue(
            "unexpected differences (names only): ${result.unexpected}",
            result.unexpected.isEmpty(),
        )
    }
}
