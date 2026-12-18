package org.fossify.home.dikciz

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * Drawer search single-pass equivalence: scoring once and
 * dropping non-matches must rank identically to the previous
 * filter-then-rank path over a corpus of labels, packages,
 * queries, frecency scores and pins.
 */
class DikcizSearchRankingEquivalenceTest {

    private data class FakeApp(
        val label: String,
        val packageName: String,
    ) {
        val component: String get() = "$packageName/$packageName.Main"
    }

    private fun app(label: String, packageName: String) =
        FakeApp(label, packageName)

    private val corpus = listOf(
        app("Gemini", "com.google.android.apps.bard"),
        app("Gmail", "com.google.android.gm"),
        app("Google Maps", "com.google.android.apps.maps"),
        app("Maps", "com.example.maps"),
        app("YouTube", "com.google.android.youtube"),
        app("YT Music", "com.google.android.apps.youtube.music"),
        app("Files", "com.google.android.documentsui"),
        app("File Manager", "org.example.files"),
        app("Settings", "com.android.settings"),
        app("Settle Up", "cz.destil.settleup"),
        app("Camera", "com.google.android.GoogleCamera"),
        app("Calendar", "com.google.android.calendar"),
        app("Calculator", "com.google.android.calculator"),
        app("Clock", "com.google.android.deskclock"),
        app("Chrome", "com.android.chrome"),
        app("ChatGPT", "com.openai.chatgpt"),
        app("WhatsApp", "com.whatsapp"),
        app("Wallet", "com.google.android.apps.walletnfcrel"),
        app("Photos", "com.google.android.apps.photos"),
        app("Phone", "com.google.android.dialer"),
        app("Play Store", "com.android.vending"),
        app("Drive", "com.google.android.apps.docs"),
        app("Docs", "com.google.android.apps.docs.editors.docs"),
        app("a", "a.a"),
        app("Zebra", "org.zebra.app"),
        app("maps.me", "com.mapswithme.maps.pro"),
        app("MAPS", "com.example.MAPS"),
        app("Gemini", "com.example.gemini.clone"),
    )

    private val queries = listOf(
        "gem", "GEM", "gmi", "maps", "map", "goo", "google maps",
        "yt", "YT", "file", "set", "cal", "c", "ch", "wa", "ph",
        "play", "docs", "drive", "z", "a", "xyz", "g m", "com",
        "android", "example", "music", "store", "  gem  ",
    )

    @Test
    fun singlePassMatchesFilterThenRank() {
        val scoreSets = listOf(
            emptyMap(),
            corpus.associate {
                it.packageName to
                    (it.label.length * 1.5)
            },
            mapOf(
                "com.google.android.apps.maps" to 100.0,
                "com.example.maps" to 0.0,
                "com.whatsapp" to 50.0,
            ),
        )
        val pinSets = listOf(
            emptyMap(),
            mapOf("com.example.maps" to 0, "com.whatsapp" to 1),
            mapOf("com.google.android.gm" to 2),
        )
        for (query in queries) {
            for (scores in scoreSets) {
                for (pins in pinSets) {
                    val legacy = DikcizFrecencyScoring.rankSearchBy(
                        corpus.filter {
                            DikcizFuzzySearch.matches(
                                query,
                                it.label,
                                it.packageName,
                            )
                        },
                        query,
                        label = { it.label },
                        packageName = { it.packageName },
                        component = { it.component },
                        score = { scores[it.packageName] ?: 0.0 },
                        pinIndex = { pins[it.packageName] },
                    )
                    val singlePass =
                        DikcizFrecencyScoring.rankSearchMatchingBy(
                            corpus, query,
                            label = { it.label },
                            packageName = { it.packageName },
                            component = { it.component },
                            score = { scores[it.packageName] ?: 0.0 },
                            pinIndex = { pins[it.packageName] },
                        )
                    assertEquals(
                        "query=$query scores=$scores pins=$pins",
                        legacy.map { it.component },
                        singlePass.map { it.component },
                    )
                }
            }
        }
    }

    @Test
    fun privateStateFingerprintTracksFileChanges() {
        val directory = Files.createTempDirectory("dikciz-store").toFile()
        val file = File(directory, "search-providers.json")
        val absent = DikcizSearchProviderStore.fingerprintOf(file)
        file.writeText("{}")
        val present = DikcizSearchProviderStore.fingerprintOf(file)
        assertNotEquals(absent, present)
        file.writeText("{\"version\":1,\"customActions\":[]}")
        val changed = DikcizSearchProviderStore.fingerprintOf(file)
        assertNotEquals(present, changed)
        File(file.path + ".bak").writeText("{}")
        val withBackup = DikcizSearchProviderStore.fingerprintOf(file)
        assertNotEquals(changed, withBackup)
        assertEquals(
            withBackup,
            DikcizSearchProviderStore.fingerprintOf(file),
        )
    }
}
