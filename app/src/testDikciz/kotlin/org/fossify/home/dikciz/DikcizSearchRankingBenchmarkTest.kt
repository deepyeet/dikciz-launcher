package org.fossify.home.dikciz

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 500-app per-keystroke ranking benchmark and input-cap
 * guards (SEARCH-RANKING-PLAN.md sections 7.1-7.2, unit U6).
 *
 * JVM timings are a CI regression guard, not a substitute
 * for on-device ARM profiling (design target there:
 * <=1.5 ms median, <=2.5 ms p95 per keystroke).
 */
class DikcizSearchRankingBenchmarkTest {

    private data class FakeApp(
        val label: String,
        val packageName: String,
    ) {
        val component: String get() = "$packageName/$packageName.Main"
    }

    /**
     * Deterministic seeded corpus: 460 ASCII + 20 accented +
     * 20 CJK apps, 6-22 char labels, 18-40 char packages.
     */
    private fun corpus500(): List<FakeApp> {
        val random = Random(20261221)
        val heads = listOf(
            "Google", "Proton", "Signal", "AdGuard", "Reddit",
            "Camera", "Calendar", "Chrome", "Spotify", "YouTube",
            "Bitwarden", "KeePass", "Muse", "Voice", "Maps",
            "Mail", "Files", "Photos", "Wallet", "Clock",
            "Drive", "Docs", "Chat", "Music", "Video",
            "Notes", "Tasks", "Weather", "News", "Store",
        )
        val tails = listOf(
            "Pro", "Plus", "Lite", "VPN", "Sync", "Reader",
            "Player", "Manager", "Hub", "Go", "One", "X",
            "Studio", "Viewer", "Editor", "Guard", "Pass",
            "Chat", "Mail", "Maps",
        )
        val apps = mutableListOf<FakeApp>()
        for (index in 0 until 460) {
            val label = heads[random.nextInt(heads.size)] + " " +
                tails[random.nextInt(tails.size)]
            val slug = label.lowercase().replace(" ", "")
            val packageName = "com.example$index.$slug.app"
                .take(40)
            apps += FakeApp(label.take(22), packageName)
        }
        val accented = listOf(
            "Café", "Crêpe", "Résumé", "Naïve", "Zürich",
            "São Paulo", "München", "Hôtel", "Façade", "Déjà Vu",
        )
        for (index in 0 until 20) {
            apps += FakeApp(
                accented[index % accented.size] + " " + index,
                "com.example.accent$index.app",
            )
        }
        val cjk = listOf(
            "微信", "支付宝", "淘宝", "京东", "美团",
            "抖音", "微博", "知乎", "百度", "高德地图",
        )
        for (index in 0 until 20) {
            apps += FakeApp(
                cjk[index % cjk.size],
                "com.example.cjk$index.app",
            )
        }
        assertEquals(500, apps.size)
        return apps
    }

    private fun rankAll(
        apps: List<FakeApp>,
        queries: List<String>,
    ): Int {
        var matched = 0
        for (query in queries) {
            matched += DikcizFrecencyScoring.rankSearchMatchingBy(
                apps, query,
                label = { it.label },
                packageName = { it.packageName },
                component = { it.component },
                score = { 0.0 },
            ).size
        }
        return matched
    }

    @Test
    fun fiveHundredAppRankingBenchmark() {
        val apps = corpus500()
        val queries = listOf(
            "s", "sg", "sgv", "2", "2p", "2pa", "2pas", "2pass",
            "Nuse", "goo maps",
        )
        // Sanity: the progression actually matches apps, so
        // the benchmark is not timing an empty fast path.
        assertTrue(rankAll(apps, queries) > 0)
        repeat(200) { rankAll(apps, queries) }
        val samplesMicros = mutableListOf<Long>()
        repeat(100) {
            val start = System.nanoTime()
            rankAll(apps, queries)
            samplesMicros += (System.nanoTime() - start) / 1_000
        }
        val sorted = samplesMicros.sorted()
        val medianMicros = sorted[sorted.size / 2]
        val p95Micros = sorted[(sorted.size * 95) / 100]
        println(
            "search-ranking benchmark: 500 apps x " +
                "${queries.size} queries, median=" +
                "${medianMicros}us p95=${p95Micros}us " +
                "per progression " +
                "(median ${medianMicros / queries.size}us/query)",
        )
        // Non-flaky CI ceiling per plan section 7.1; expected
        // well under 1 ms/query on juju-wsl.
        assertTrue(
            "median ${medianMicros}us >= 15ms ceiling",
            medianMicros < 15_000,
        )
    }

    @Test
    fun pasteBombInputsAreCapped() {
        // Query caps: at most 8 terms, each at most 32 chars.
        // Terms/chars beyond the caps are ignored, so a paste
        // bomb ranks identically to its capped form.
        val apps = corpus500().take(50) + FakeApp(
            "Gemini", "com.google.gemini",
        )
        val bombQuery = (listOf("gemini") +
            List(19) { "zzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzz" })
            .joinToString(" ")
        val cappedQuery = "gemini " +
            List(7) { "zzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzz" }
                .joinToString(" ")
        fun ranked(query: String) =
            DikcizFrecencyScoring.rankSearchMatchingBy(
                apps, query,
                label = { it.label },
                packageName = { it.packageName },
                component = { it.component },
                score = { 0.0 },
            ).map { it.component }
        assertEquals(ranked(cappedQuery), ranked(bombQuery))
        // Same for a bomb whose capped form does match.
        val matchingBomb = List(20) { "gemini" }.joinToString(" ")
        val matchingCapped = List(8) { "gemini" }.joinToString(" ")
        assertTrue(ranked(matchingCapped).isNotEmpty())
        assertEquals(ranked(matchingCapped), ranked(matchingBomb))
        // A single over-long term truncates at 32 chars.
        val longTerm = "gemini".repeat(10)
        assertEquals(
            DikcizFuzzySearch.score(
                longTerm.take(32), "Gemini",
            ),
            DikcizFuzzySearch.score(longTerm, "Gemini"),
        )
        // Extra-text cap: only the first 256 chars are scored,
        // so a match past the cap does not count and a match
        // inside it does.
        val prepared = DikcizFuzzySearch.PreparedQuery("security")
        assertNull(
            prepared.extraTextScore(
                "x".repeat(300) + " security",
            ),
        )
        assertNotNull(
            prepared.extraTextScore(
                "security " + "x".repeat(1000),
            ),
        )
        assertEquals(
            256,
            DikcizFuzzySearch.MAX_EXTRA_TEXT_LENGTH,
        )
        assertEquals(8, DikcizFuzzySearch.MAX_QUERY_TERMS)
        assertEquals(32, DikcizFuzzySearch.MAX_QUERY_TERM_LENGTH)
    }

    @Test
    fun prefilterEquivalenceProperty() {
        // Property over a seeded random corpus: the O(n)
        // pre-filters and hoisted PreparedQuery never change
        // results vs one-shot calls, appMatches is exactly
        // appScore != null, strict matches imply full matches,
        // and the full score never undercuts the direct score.
        val random = Random(42)
        val alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"
        fun randomWord(length: Int): String = buildString {
            repeat(length) {
                append(alphabet[random.nextInt(alphabet.length)])
            }
        }
        val labels = (0 until 120).map {
            val base = randomWord(random.nextInt(3, 14))
            if (it % 4 == 0) {
                base.replaceFirstChar { c -> c.uppercaseChar() } +
                    " " + randomWord(random.nextInt(2, 8))
            } else {
                base
            }
        } + listOf(
            "Gemini", "AdGuard VPN", "1Password", "Muse",
            "Café", "微信", "Google Maps",
        )
        val queries = (0 until 60).map {
            randomWord(random.nextInt(1, 9))
        } + listOf(
            "gem", "AGV", "2pass", "Nuse", "cafe", "wx",
            "goo maps", "sgv", "",
        )
        for (query in queries) {
            val prepared = DikcizFuzzySearch.PreparedQuery(query)
            for (label in labels) {
                val packageName = "com.example." +
                    label.lowercase().filter { it.isLetterOrDigit() }
                assertEquals(
                    "$query score $label",
                    DikcizFuzzySearch.score(query, label),
                    prepared.score(label),
                )
                assertEquals(
                    "$query appScore $label",
                    DikcizFuzzySearch.appScore(
                        query, label, packageName,
                    ),
                    prepared.appScore(label, packageName),
                )
                assertEquals(
                    "$query appMatches $label",
                    prepared.appScore(label, packageName) != null,
                    DikcizFuzzySearch.appMatches(
                        query, label, packageName,
                    ),
                )
                val direct = prepared.directScore(label)
                val full = prepared.score(label)
                if (direct != null) {
                    assertNotNull("$query full $label", full)
                    assertTrue(
                        "$query full $full >= direct $direct",
                        full!! >= direct,
                    )
                }
                if (prepared.scoreStrict(label) != null) {
                    assertNotNull(
                        "$query strict implies direct $label",
                        direct,
                    )
                }
            }
        }
    }
}
