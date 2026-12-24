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
        assertEquals(
            "settings:screen:learned", topId("learn"),
        )
        assertTrue(SettingsSearch.search("zzzz", indexed()).isEmpty())
        assertTrue(SettingsSearch.search("", indexed()).isEmpty())
        assertTrue(SettingsSearch.search("   ", indexed()).isEmpty())
        assertTrue(SettingsSearch.search("🎉", indexed()).isEmpty())
        // One letter: word beginnings only, still finds rows.
        assertTrue(SettingsSearch.search("b", indexed()).isNotEmpty())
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
