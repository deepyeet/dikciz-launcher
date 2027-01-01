package org.fossify.home.dikciz

import java.io.File
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
 * prints differing key names only, never values and never
 * the password. `make backup-compare` wraps it.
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
                    "{\"version\":1,\"events\":[{\"p\":\"com.example.a\",\"t\":1}]}",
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
                    "{\"version\":1,\"events\":[{\"p\":\"com.example.a\",\"t\":1},{\"p\":\"com.example.b\",\"t\":2}]}",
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
    fun weekAllowsHistoryGrowthWidgetStateAndCategoryAdditions() {
        val a = payload()
        val b = copy(a)
        val html = b.getJSONObject("configuration")
            .getJSONObject("launcher").getJSONObject("home")
            .getJSONArray("pages").getJSONObject(0)
            .getJSONArray("widgets").getJSONObject(1)
        html.getJSONObject("state").put("count", 9)
        val categories = b.getJSONObject("configuration")
            .getJSONObject("launcher").getJSONObject("categories")
            .getJSONArray("categories").getJSONObject(0)
        categories.getJSONArray("components").put("com.example.new/.Main")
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
                    "{\"version\":1,\"events\":[{\"p\":\"com.example.a\",\"t\":1},{\"p\":\"com.example.b\",\"t\":2}]}",
                ),
            ),
        )
        val result = compare(a, b, DikcizBackupCompare.Mode.WEEK)
        assertEquals(emptyList<String>(), result.unexpected)
        assertTrue(result.allowed.isNotEmpty())
        assertFalse(result.allowed.joinToString().contains("com.example.new"))
    }

    @Test
    fun weekFlagsShrinkingOrMissingHistory() {
        val a = payload()
        val shrank = copy(a)
        shrank.put(
            "history",
            JSONArray().put(
                row("frecency-events.json", "{\"version\":1,\"events\":[]}"),
            ),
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
        val corrupt = copy(a)
        corrupt.put(
            "history",
            JSONArray().put(row("frecency-events.json", "not json at all")),
        )
        assertTrue(
            compare(a, corrupt, DikcizBackupCompare.Mode.WEEK)
                .unexpected.any { it.startsWith("history[") },
        )
    }

    @Test
    fun weekAllowsShrinkOnlyAtTheEventCap() {
        fun events(count: Int): String {
            val array = JSONArray()
            repeat(count) { index ->
                array.put(
                    JSONObject().put("p", "com.example.a")
                        .put("t", index),
                )
            }
            return JSONObject().put("version", 1)
                .put("events", array).toString()
        }
        val a = payload()
        a.put(
            "history",
            JSONArray().put(row("frecency-events.json", events(4000))),
        )
        val b = copy(a)
        b.put(
            "history",
            JSONArray().put(row("frecency-events.json", events(3990))),
        )
        val result = compare(a, b, DikcizBackupCompare.Mode.WEEK)
        assertEquals(emptyList<String>(), result.unexpected)
    }

    @Test
    fun weekFlagsCategoryRemovalAndTitleChange() {
        val a = payload()
        val b = copy(a)
        val category = b.getJSONObject("configuration")
            .getJSONObject("launcher").getJSONObject("categories")
            .getJSONArray("categories").getJSONObject(0)
        category.put("title", "Renamed")
        category.put("components", JSONArray())
        val result = compare(a, b, DikcizBackupCompare.Mode.WEEK)
        assertTrue(result.unexpected.any { it.endsWith(".title") })
        assertTrue(result.unexpected.any { it.contains("removals") })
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
        val mode = when (
            System.getenv("FRECENCY_BACKUP_COMPARE_MODE")?.lowercase()
        ) {
            "week" -> DikcizBackupCompare.Mode.WEEK
            else -> DikcizBackupCompare.Mode.MOVE
        }
        fun load(path: String, secret: String): JSONObject {
            val plain = DikcizBackupCodec.decrypt(
                File(path).readBytes(), secret.toCharArray(),
            )
            return JSONObject(plain.toString(Charsets.UTF_8))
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
