package org.fossify.home.dikciz

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P5b-A6.2/A6.3: Tier 2.5 scoring rules, tier dominance
 * (cap-10), explainability, toggle/corrupt degradation, and
 * garbage immunity over the full production catalog.
 */
class DikcizAliasTier25Test {

    private fun entries(vararg terms: String) =
        terms.map { DikcizCatalogAliasEntry(it) }

    private fun aliasScore(query: String, vararg terms: String) =
        DikcizFuzzySearch.PreparedQuery(query)
            .catalogAliasScore(entries(*terms))

    @Test
    fun exactPrefixFuzzyWindowScores() {
        assertEquals(88, aliasScore("ai", "ai")?.score)
        assertEquals(88, aliasScore("pw", "pw")?.score)
        assertEquals(128, aliasScore("chat", "chat")?.score)
        assertEquals(88, aliasScore("cha", "chat")?.score)
        assertEquals(80, aliasScore("cjat", "chat")?.score)
        assertEquals(56, aliasScore("vhst", "chat")?.score)
        assertEquals(108, aliasScore("vpn", "vpn")?.score)
        assertEquals(60, aliasScore("vpm", "vpn")?.score)
        assertEquals(111, aliasScore("2fa", "2fa")?.score)
        assertEquals(63, aliasScore("2fs", "2fa")?.score)
        assertEquals(108, aliasScore("llm", "llm")?.score)
        assertEquals(128, aliasScore("mail", "mail")?.score)
        assertEquals(80, aliasScore("msil", "mail")?.score)
        assertEquals(80, aliasScore("maul", "mail")?.score)
        assertEquals(128, aliasScore("maps", "maps")?.score)
        assertEquals(188, aliasScore("browser", "browser")?.score)
        assertEquals(148, aliasScore("music", "music")?.score)
        assertEquals(148, aliasScore("vault", "vault")?.score)
        assertEquals(197, aliasScore("text msg", "text msg")?.score)
        // Progressive multi-term typing does not vanish.
        assertNotNull(aliasScore("text m", "text msg"))
        assertNotNull(aliasScore("text ms", "text msg"))
    }

    @Test
    fun shortAndGarbageQueriesNeverMatch() {
        assertNull(aliasScore("a", "ai", "assistant"))
        assertNull(aliasScore("ao", "ai"))
        assertNull(aliasScore("ail", "ai"))
        assertNull(aliasScore("ch", "chat"))
        assertNull(aliasScore("ma", "mail", "maps"))
        // Word-start anchoring + floors kill keyboard walks.
        assertNull(aliasScore("xsw", "password"))
        assertNull(aliasScore("ail", "audio"))
        for (walk in listOf(
            "qwer", "asdf", "wsxe", "edcr", "trew", "xsw", "plok",
        )) {
            assertNull(
                "$walk must not alias-match",
                aliasScore(
                    walk,
                    "password", "authenticator", "streaming",
                    "internet", "weather", "assistant", "podcasts",
                ),
            )
        }
    }

    @Test
    fun fullCatalogGarbageImmunity() {
        val file = listOf(
            "src/dikciz/assets/search/app-aliases.json",
            "app/src/dikciz/assets/search/app-aliases.json",
        ).map { File(it) }.first { it.isFile }
        val catalog = DikcizAliasCatalog.parse(file.readText())
        assertNull(catalog.rejection)
        val allAliases = catalog.byPackage.values.flatten()
            .distinctBy { it.term }
        for (walk in listOf(
            "qwer", "asdf", "wsxe", "edcr", "trew", "xsw", "plok",
            "qxzj", "zxcv", "hjkl", "uiop", "mnbv", "lkjh",
        )) {
            assertNull(
                "$walk alias-matched the full catalog",
                DikcizFuzzySearch.PreparedQuery(walk)
                    .catalogAliasScore(allAliases),
            )
        }
    }

    private data class FakeApp(
        val label: String,
        val packageName: String,
    ) {
        val component: String get() = "$packageName/.Main"
    }

    private fun rank(
        apps: List<FakeApp>,
        query: String,
        inputs: DikcizAppSearchInputs,
    ): List<Pair<FakeApp, DikcizSearchScoreBreakdown>> {
        val aliasPackages = inputs.aliasPackagesFor(query)
        return DikcizFrecencyScoring.explainSearchMatchingBy(
            apps, query,
            label = { it.label },
            packageName = { it.packageName },
            component = { it.component },
            score = { inputs.scoresByPackage[it.packageName] ?: 0.0 },
            pinIndex = { inputs.pinIndexByPackage[it.packageName] },
            contextMultiplier = {
                inputs.contextByPackage[it.packageName] ?: 1.0
            },
            aliasMatch = { it.packageName in aliasPackages },
            extraText = {
                inputs.extraTextByPackage[it.packageName].orEmpty()
            },
            catalogAliases = { inputs.catalogAliasesFor(it.packageName) },
            newInstallDecay = {
                inputs.newInstallDecayByPackage[it.packageName] ?: 0.0
            },
            graphAffinity = {
                inputs.graphAffinityByPackage[it.packageName] ?: 0.0
            },
            queryAffinity = {
                inputs.queryAffinityByPackage[it.packageName] ?: 0.0
            },
        )
    }

    @Test
    fun tierDominanceUserAliasAndCap10() {
        val apps = listOf(
            FakeApp("AIMP", "com.aimp.player"),
            FakeApp("Gemini", "com.google.android.apps.bard"),
            FakeApp("ChatGPT", "com.openai.chatgpt"),
            FakeApp("Claude", "com.anthropic.claude"),
            FakeApp("WeChat", "com.tencent.mm"),
        )
        val catalog = mapOf(
            "com.google.android.apps.bard" to
                entries("ai", "chat", "llm"),
            "com.openai.chatgpt" to entries("ai", "chat", "llm"),
            "com.anthropic.claude" to entries("ai", "chat", "llm"),
        )
        // Maxed priors on catalog apps still lose to literals.
        val maxed = DikcizAppSearchInputs(
            scoresByPackage = mapOf(
                "com.google.android.apps.bard" to 1000.0,
                "com.anthropic.claude" to 1000.0,
            ),
            contextByPackage = mapOf(
                "com.google.android.apps.bard" to 2.0,
                "com.anthropic.claude" to 2.0,
            ),
            catalogAliasesByPackage = catalog,
            newInstallDecayByPackage = mapOf(
                "com.google.android.apps.bard" to 1.0,
            ),
            graphAffinityByPackage = mapOf(
                "com.google.android.apps.bard" to 1.0,
            ),
            queryAffinityByPackage = mapOf(
                "com.google.android.apps.bard" to 1.0,
            ),
        )
        val ai = rank(apps, "ai", maxed)
        assertEquals("com.aimp.player", ai.first().first.packageName)
        val gemini = ai.first {
            it.first.packageName == "com.google.android.apps.bard"
        }.second
        assertEquals(3, gemini.ranking.tier)
        assertEquals("TIER_2_5", gemini.ranking.tierLabel)
        assertEquals(
            DikcizMatchChannel.CATALOG_ALIAS, gemini.channel,
        )
        assertEquals("ai", gemini.matchedAliasTerm)
        assertEquals("Matched alias 'ai'", gemini.aliasWhyLabel())
        assertTrue(gemini.ranking.priorBonus <= 12)
        // Literal fuzzy (WeChat on chat) beats catalog chat.
        val chat = rank(apps, "chat", maxed)
        val order = chat.map { it.first.packageName }
        assertTrue(
            order.indexOf("com.tencent.mm") <
                order.indexOf("com.google.android.apps.bard"),
        )
        // User alias ai -> Claude (Tier 1) beats catalog.
        val userAlias = maxed.copy(
            aliasesByToken = mapOf(
                "ai" to setOf("com.anthropic.claude"),
            ),
        )
        val userRanked = rank(apps, "ai", userAlias)
        val userOrder = userRanked.map { it.first.packageName }
        assertTrue(
            userOrder.indexOf("com.anthropic.claude") <
                userOrder.indexOf("com.google.android.apps.bard"),
        )
        assertEquals(
            1,
            userRanked.first {
                it.first.packageName == "com.anthropic.claude"
            }.second.ranking.tier,
        )
    }

    @Test
    fun coldStartAlphabeticalThenFrecencyFlips() {
        val apps = listOf(
            FakeApp("Gemini", "com.google.android.apps.bard"),
            FakeApp("ChatGPT", "com.openai.chatgpt"),
            FakeApp("Claude", "com.anthropic.claude"),
        )
        val catalog = apps.associate {
            it.packageName to entries("ai", "chat", "llm")
        }
        val cold = rank(
            apps, "ai",
            DikcizAppSearchInputs(catalogAliasesByPackage = catalog),
        ).map { it.first.label }
        assertEquals(listOf("ChatGPT", "Claude", "Gemini"), cold)
        val warm = rank(
            apps, "ai",
            DikcizAppSearchInputs(
                scoresByPackage = mapOf(
                    "com.google.android.apps.bard" to 25.0,
                    "com.openai.chatgpt" to 5.0,
                ),
                catalogAliasesByPackage = catalog,
            ),
        ).map { it.first.label }
        assertEquals(listOf("Gemini", "ChatGPT", "Claude"), warm)
    }

    @Test
    fun toggleOffAndCorruptCatalogDegradeToLiteralOnly() {
        val apps = listOf(
            FakeApp("Gemini", "com.google.android.apps.bard"),
            FakeApp("AIMP", "com.aimp.player"),
        )
        // Toggle off: host supplies an empty catalog map.
        val off = rank(apps, "ai", DikcizAppSearchInputs.EMPTY)
        assertEquals(
            listOf("com.aimp.player"),
            off.map { it.first.packageName },
        )
        // AN-F1 B1 toggle contract: catalogAliasesEnabled =
        // false admits zero Order Class 3 catalog matches
        // (alias-only Gemini disappears, weak literal Zebra
        // with a catalog entry reverts to weak Order Class 4)
        // while base literal ordering 0 < 1 < 2 < 4 and the
        // 2-slope prior bound (<= 12 < 14) stay intact. The
        // toggle must not revert strong-before-weak literal
        // ordering to the pre-alias ranker.
        val toggleApps = listOf(
            FakeApp("Chat", "com.example.chat"),
            FakeApp("ChatGPT", "com.openai.chatgpt"),
            FakeApp("WeChat", "com.tencent.mm"),
            FakeApp("Zebra", "com.example.chatty"),
            FakeApp("Gemini", "com.google.android.apps.bard"),
        )
        val catalog = mapOf(
            "com.example.chatty" to entries("chat"),
            "com.google.android.apps.bard" to entries("chat"),
        )
        val maxed = DikcizAppSearchInputs(
            scoresByPackage = mapOf(
                "com.example.chatty" to 1000.0,
            ),
            contextByPackage = mapOf(
                "com.example.chatty" to 2.0,
            ),
            catalogAliasesByPackage = catalog,
            newInstallDecayByPackage = mapOf(
                "com.example.chatty" to 1.0,
            ),
            graphAffinityByPackage = mapOf(
                "com.example.chatty" to 1.0,
            ),
            queryAffinityByPackage = mapOf(
                "com.example.chatty" to 1.0,
            ),
        )
        val on = rank(toggleApps, "chat", maxed)
        assertEquals(
            listOf(
                "com.example.chat",
                "com.openai.chatgpt",
                "com.tencent.mm",
                "com.example.chatty",
                "com.google.android.apps.bard",
            ),
            on.map { it.first.packageName },
        )
        // Catalog off: same maxed priors, empty catalog map.
        val offRanked = rank(
            toggleApps,
            "chat",
            maxed.copy(catalogAliasesByPackage = emptyMap()),
        )
        assertEquals(
            listOf(
                "com.example.chat",
                "com.openai.chatgpt",
                "com.tencent.mm",
                "com.example.chatty",
            ),
            offRanked.map { it.first.packageName },
        )
        assertTrue(
            offRanked.none {
                it.second.channel ==
                    DikcizMatchChannel.CATALOG_ALIAS ||
                    it.second.ranking.tier == 3
            },
        )
        val zebraOff = offRanked.first {
            it.first.packageName == "com.example.chatty"
        }.second
        assertEquals(2, zebraOff.ranking.tier)
        assertTrue(zebraOff.ranking.priorBonus <= 12)
        assertTrue(zebraOff.ranking.priorBonus < 14)
        // Corrupt asset: parser rejects, provider stays empty,
        // literal tiers unaffected.
        val corrupt = DikcizAliasCatalog.parse("{broken")
        assertTrue(corrupt.byPackage.isEmpty())
        val config = DikcizFrecencyConfiguration(
            catalogAliasesEnabled = false,
        )
        val encoded = with(DikcizFrecencyCodec) { config.toJson() }
        assertEquals(false, encoded.getBoolean("catalogAliasesEnabled"))
        val decoded = DikcizFrecencyCodec.parse(encoded, "test")
        assertEquals(false, decoded.catalogAliasesEnabled)
        // Default-on is omitted from serialization (downgrade).
        val defaultEncoded = with(DikcizFrecencyCodec) {
            DikcizFrecencyConfiguration().toJson()
        }
        assertTrue(!defaultEncoded.has("catalogAliasesEnabled"))
    }

    @Test
    fun rebrandAndWorkProfile() {
        assertEquals(
            188,
            aliasScore(
                "twitter",
                DikcizCatalogAliasEntry(
                    "twitter", locale = "*", kind = "rebrand",
                ).term,
            )?.score,
        )
        val apps = listOf(
            FakeApp("ChatGPT Work", "com.openai.chatgpt#u10"),
            FakeApp("AIMP", "com.aimp.player"),
        )
        val ranked = rank(
            apps, "ai",
            DikcizAppSearchInputs(
                catalogAliasesByPackage = mapOf(
                    "com.openai.chatgpt" to entries("ai", "chat"),
                ),
            ),
        )
        assertTrue(
            ranked.any {
                it.first.packageName == "com.openai.chatgpt#u10" &&
                    it.second.ranking.tier == 3
            },
        )
    }

    @Test
    fun weightDiscountIsGentle() {
        val discounted = DikcizFuzzySearch.PreparedQuery("chat")
            .catalogAliasScore(
                listOf(
                    DikcizCatalogAliasEntry("chat", weight = 0.5),
                ),
            )
        assertEquals(126, discounted?.score)
    }
}
