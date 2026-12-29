package org.fossify.home.dikciz

import java.io.File
import org.fossify.home.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** P3a-T3 settings search: table, coverage, guarded rows. */
class SettingsSearchTest {

    private fun stringTexts(): Map<Int, String> {
        val resDirs = listOf(
            File("app/src/dikciz/res/values"),
            File("src/dikciz/res/values"),
        )
        val dir = resDirs.firstOrNull { it.isDirectory }
            ?: error("dikciz res/values not found")
        val byName = mutableMapOf<String, String>()
        dir.listFiles { file -> file.name.startsWith("strings") }
            ?.forEach { file ->
                Regex(
                    "<string name=\"([^\"]+)\">([^<]*)</string>",
                ).findAll(file.readText()).forEach { match ->
                    byName[match.groupValues[1]] =
                        match.groupValues[2]
                            .replace(Regex("%\\d+\\$[sd]"), "")
                            .trim()
                }
            }
        val idByName = R.string::class.java.fields
            .associate { it.name to it.getInt(null) }
        return byName.entries.mapNotNull { (name, text) ->
            idByName[name]?.let { it to text }
        }.toMap()
    }

    private fun indexed(): List<IndexedSettingsRow> {
        val texts = stringTexts()
        return SettingsRegistry.rows
            .filter { it.rendered }
            .map { row ->
                IndexedSettingsRow(
                    rowId = row.id,
                    screen = row.screen,
                    title = texts[row.title]
                        ?: error("no text for row ${row.id}"),
                    section = row.section?.let { texts[it] },
                    screenTitle = texts[row.screen.title].orEmpty(),
                    keywords = SettingsKeywords.forRow(row.id),
                    guarded = row.guarded,
                )
            }
    }

    private fun topId(query: String): String? =
        SettingsSearch.search(query, indexed()).firstOrNull()?.rowId

    @Test
    fun table() {
        assertEquals("settings:screen:backup", topId("bakup"))
        assertEquals("settings:themes", topId("dark"))
        assertEquals("settings:automation", topId("mcp"))
        assertEquals("settings:hidden-apps", topId("hide"))
        assertEquals("settings:reset", topId("reset"))
        // "swipe" lands on the first gesture row itself
        // (title prefix beats the screen keyword).
        assertEquals(
            "settings:item:gesture-swipe-up", topId("swipe"),
        )
        // F2 collision, changed on purpose: the AG-W
        // title begins with "Learn", so it wins "learn";
        // "What Frecency learned" stays in the first 3.
        assertEquals(
            "settings:item:graph-search", topId("learn"),
        )
        assertTrue(
            SettingsSearch.search("learn", indexed())
                .take(3)
                .any { it.rowId == "settings:screen:learned" },
        )
        // PL-7 7.7 one word per thing: the dock rows are now
        // titled "Taskbar ...", so title matches lead; the
        // keyword-only learned-surfaces row is still found.
        assertTrue(
            SettingsSearch.search("taskbar", indexed())
                .take(3)
                .all { it.rowId.contains("dock") },
        )
        assertTrue(
            SettingsSearch.search("taskbar", indexed())
                .any { it.rowId == "settings:item:graph-surfaces" },
        )
        // The old word still finds every renamed row.
        val dock = SettingsSearch.search("dock", indexed()).map { it.rowId }
        listOf(
            "settings:dock-mode",
            "settings:item:dock-count",
            "settings:item:dock-height",
            "settings:item:dock-labels",
            "settings:item:dock-variable-slot",
            "settings:dock-show-reasons",
            "settings:item:shortcut-row",
        ).forEach { assertTrue("$it in $dock", it in dock) }
        assertTrue(SettingsSearch.search("zzzz", indexed()).isEmpty())
        assertTrue(SettingsSearch.search("", indexed()).isEmpty())
        assertTrue(SettingsSearch.search("   ", indexed()).isEmpty())
        assertTrue(SettingsSearch.search("🎉", indexed()).isEmpty())
        // One letter: word beginnings only, still finds rows.
        assertTrue(SettingsSearch.search("b", indexed()).isNotEmpty())
    }

    @Test
    fun findsRootMagiskSuAndTermux() {
        val rows = indexed()
        assertEquals("settings:item:root-access", SettingsSearch.search("root", rows).firstOrNull()?.rowId)
        assertTrue(
            "magisk should find root access: " + SettingsSearch.search("magisk", rows).map { it.rowId },
            SettingsSearch.search("magisk", rows).firstOrNull()?.rowId == "settings:item:root-access",
        )
        assertTrue(
            "su should find root access: " + SettingsSearch.search("su", rows).map { it.rowId },
            SettingsSearch.search("su", rows).any { it.rowId == "settings:item:root-access" },
        )
        assertEquals("settings:item:termux", SettingsSearch.search("termux", rows).firstOrNull()?.rowId)
    }

    @Test
    fun everyRowFoundByOwnTitle() {
        val rows = indexed()
        rows.forEach { row ->
            val hits = SettingsSearch.search(row.title, rows)
            assertTrue(
                "row ${row.rowId} (${row.title}) not in first 3: " +
                    hits.take(3).map { it.rowId },
                hits.take(3).any { it.rowId == row.rowId },
            )
        }
    }

    @Test
    fun agwRowsExactTextsAndNoOldDialogRows() {
        // F2 / E6-FINAL-RULINGS section 2.1 exact texts;
        // old dialog semantic IDs are gone (IF-08).
        val texts = stringTexts()
        fun textOf(rowId: String): String {
            val row = SettingsRegistry.byId(rowId)
                ?: error("missing $rowId")
            assertTrue(rowId, row.guarded)
            assertEquals(RowKind.SWITCH, row.kind)
            return texts[row.summary] ?: error("no summary")
        }
        assertEquals(
            "Search uses what you usually open next. " +
                "What it learns is included in backups " +
                "with usage history. To delete it from " +
                "this phone, turn off this switch and " +
                "“Use this in the taskbar and " +
                "Frequent”. Turning this switch on " +
                "again rebuilds it from your launch " +
                "history.",
            textOf("settings:item:graph-search"),
        )
        assertEquals(
            "Only on this phone, never in a backup. " +
                "Turning it off deletes it.",
            textOf("settings:item:query-memory"),
        )
        assertEquals(
            "The taskbar and Frequent use what you " +
                "usually open next. Works without the " +
                "switch for search. What it learns is " +
                "included in backups with usage " +
                "history. To delete it from this " +
                "phone, turn off this switch and " +
                "“Learn which apps follow each " +
                "other”. On its own, this switch " +
                "starts empty and learns as you go.",
            textOf("settings:item:graph-surfaces"),
        )
        listOf(
            "settings:graph-search",
            "settings:query-prior",
            "settings:graph-surfaces",
        ).forEach { id ->
            assertTrue(id, SettingsRegistry.byId(id) == null)
        }
        // IF-10 / IF-07 texts.
        val fullAccess = SettingsRegistry
            .byId("settings:automation:full-access")
        assertEquals(
            "Includes finding and tapping things " +
                "in other apps.",
            texts[fullAccess?.summary],
        )
        val dynamic = SettingsRegistry
            .byId("settings:item:dynamic-frequent")
        assertEquals(
            "Touch and hold the Frequent widget, " +
                "then choose Set up",
            texts[dynamic?.summary],
        )
    }

    @Test
    fun keywordsReferenceRegistryRows() {
        val ids = SettingsRegistry.rows.map { it.id }.toSet()
        SettingsKeywords.byRowId.keys.forEach { id ->
            assertTrue("keyword row $id not registered", id in ids)
        }
    }

    @Test
    fun guardedRowsAreHitsOnlyNeverActions() {
        // Search returns hits; the host tap path navigates and
        // focuses only (pinned by source inspection here, the
        // host needs Android to run).
        val rows = indexed()
        val guarded = rows.filter { it.guarded }
        assertTrue(guarded.isNotEmpty())
        guarded.forEach { row ->
            val hit = SettingsSearch.search(row.title, rows)
                .firstOrNull { it.rowId == row.rowId }
            assertTrue("guarded ${row.rowId} not findable", hit != null)
        }
        val host = listOf(
            File(
                "app/src/dikciz/kotlin/org/fossify/home/dikciz/" +
                    "FrecencySettingsHost.kt",
            ),
            File(
                "src/dikciz/kotlin/org/fossify/home/dikciz/" +
                    "FrecencySettingsHost.kt",
            ),
        ).first { it.isFile }.readText()
        val results = host.substringAfter("private fun renderSearchResults")
        assertTrue(results.contains("navigateTo(hit.screen)"))
        assertTrue(results.contains("focusRow(hit.rowId)"))
        assertTrue(!results.contains("performRow"))
        assertTrue(!results.contains("activate("))
    }
}
