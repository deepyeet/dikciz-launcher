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
        // Unified keyboard-aware ranking corpus
        // (SEARCH-RANKING-PLAN.md sections 8.1-8.2, 9.2):
        // weak-package noise, keyboard typos, initialisms.
        app("Reddit", "com.reddit.frontpage"),
        app("RedReader", "org.quantumbadger.redreader"),
        app("Muse", "com.muse.app"),
        app("Pushover", "net.superblock.pushover"),
        app("1Password", "com.agilebits.onepassword"),
        app("KeePassDX", "com.kunzisoft.keepass.libre"),
        app("AdGuard VPN", "com.adguard.vpn"),
        app("AdGuard", "com.adguard.android"),
        app("Agave", "com.example.agave"),
        app("Voice", "com.google.android.apps.googlevoice"),
    )

    private val queries = listOf(
        "gem", "GEM", "gmi", "maps", "map", "goo", "google maps",
        "yt", "YT", "file", "set", "cal", "c", "ch", "wa", "ph",
        "play", "docs", "drive", "z", "a", "xyz", "g m", "com",
        "android", "example", "music", "store", "  gem  ",
        "Rddt", "Nuse", "nuse", "2pass", "AGV", "agv", "sgv",
        "gm", "GM", "calender", "goo maps",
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
                    // App-match semantics (plan section 4/B2):
                    // a match is exactly a non-null app score.
                    // matches() is label/text only and must not
                    // be fed a raw package name expecting app
                    // parity (no package handicap/floor).
                    val legacy = DikcizFrecencyScoring.rankSearchBy(
                        corpus.filter {
                            DikcizFuzzySearch.appMatches(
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
    fun weakPackageKeyboardTypoAndInitialismCases() {
        // Plan section 9.2 expansion: the five owner examples
        // rank the intended app first and eliminate the weak
        // package-subsequence noise entirely, even when the
        // wrong app carries adversarial frecency.
        fun rankedLabels(
            query: String,
            scores: Map<String, Double> = emptyMap(),
        ): List<String> =
            DikcizFrecencyScoring.rankSearchMatchingBy(
                corpus, query,
                label = { it.label },
                packageName = { it.packageName },
                component = { it.component },
                score = { scores[it.packageName] ?: 0.0 },
            ).map { it.label }
        val adversarial = corpus.associate { it.packageName to 200.0 }
        assertEquals(
            "Reddit",
            rankedLabels(
                "Rddt",
                adversarial + ("com.reddit.frontpage" to 0.0),
            ).first(),
        )
        val nuse = rankedLabels(
            "Nuse",
            adversarial + ("com.muse.app" to 0.0),
        )
        assertEquals("Muse", nuse.first())
        assertEquals(false, "Pushover" in nuse)
        assertEquals(
            "1Password",
            rankedLabels(
                "2pass",
                adversarial + ("com.agilebits.onepassword" to 0.0),
            ).first(),
        )
        assertEquals(
            "AdGuard VPN",
            rankedLabels(
                "AGV",
                adversarial + ("com.adguard.vpn" to 0.0),
            ).first(),
        )
        val sgv = rankedLabels(
            "sgv",
            adversarial + ("com.adguard.vpn" to 0.0),
        )
        assertEquals("AdGuard VPN", sgv.first())
        assertEquals(false, "Voice" in sgv)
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
