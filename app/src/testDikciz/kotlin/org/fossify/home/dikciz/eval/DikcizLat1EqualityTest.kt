package org.fossify.home.dikciz.eval

import java.security.MessageDigest
import kotlin.random.Random
import org.fossify.home.dikciz.DikcizAliasCatalog
import org.fossify.home.dikciz.DikcizCatalogAliasEntry
import org.fossify.home.dikciz.DikcizFrecencyScoring
import org.fossify.home.dikciz.DikcizFuzzySearch
import org.fossify.home.dikciz.DikcizSearchScoreBreakdown
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * LAT1 step 2 bit-exactness gate: golden SHA-256 hashes of the
 * full ranked output (order, every score component, hot-path
 * primitives), generated from the unmodified base tree.
 *
 * Generate with `-Dlat1.printHashes=true` (or environment
 * `LAT1_PRINT_HASHES=true`), which prints `LAT1_HASH` lines
 * and skips the comparison. This file uses only APIs that exist
 * on the base tree, so it runs there unchanged.
 */
class DikcizLat1EqualityTest {

    private companion object {
        // DEV pair regenerated 2026-12-24 (integration
        // phase1): AN-PR1a catalog 852 -> 572 packages
        // intentionally changes dev-corpus ranked output;
        // AN branched before this pin existed. CORE512 and
        // RANDOM pins are unchanged, proving the scoring
        // engine itself is still bit-exact.
        const val DEV_EXPLAIN = "3954dc0920da0554e709e0896c66f7f1445087052d037074a59f57933d58193b"
        const val DEV_HOT = "d43393fbad03cbaa8ce70a7d38a1a47920c04c997242c71facd17b720e97f43b"
        const val CORE512_EXPLAIN = "4dddebbc845c2e2d5cf7cd37d480a40aafd060460380e340152707d62596bdca"
        const val CORE512_HOT = "3a7e02116f7974b782407f180dbc21bba46a7c37d08a3fb5a758a4428f8a9515"
        const val RANDOM_EXPLAIN = "e631f00f28833b539c91fa81cff41462285a160321758e15559ba7e7f9b3a752"
        const val RANDOM_HOT = "a2976528302ab66371925589403974c4babb1eb3747d85f9c09a16d43ad5e204"

        const val RANDOM_SEED_BASE = 91_000
        const val RANDOM_SETS = 200

        val LATENCY_QUERIES = listOf(
            "s", "sg", "sgv", "2", "2p", "2pa", "2pas", "2pass",
            "Nuse", "Rddt", "AGV", "fen", "fenimi", "goo maps",
        )

        val RANDOM_QUERIES = listOf(
            "s", "2", "ma", "sg", "pw", "ai", "map", "maps",
            "chat", "AGV", "Nuse", "fen", "fenimi", "vhst",
            "yseet", "goo maps", "text m", "Camra", "clendar",
            "settzngs", "gmail", "GoMa", "cafe", "café", "wx",
            "calculator", "2pass", "qwxzjv", "", "  ",
        )

        val FRAGMENTS = listOf(
            "Maps", "Chat", "Camera", "Calendar", "Settings",
            "Message", "Gemini", "Sheets", "AdGuard", "VPN",
            "Note", "Muse", "GPT", "Vault", "One", "Pass", "2Pass",
            "Cam", "Scan", "Shield", "Café", "微信", "Go", "Drive",
            "Red", "Reader", "Git", "Hub", "Mail", "Text", "Rddt",
            "fen", "sgv", "iOS", "XML", "24", "1", "x", "é",
        )

        val SEPARATORS = listOf("", "", " ", " ", "-", ".", "_", "/")

        val ALIAS_TERMS = listOf(
            "ai", "pw", "tv", "qr", "chat", "maps", "messaging",
            "password manager", "photo", "vpn", "calendar",
            "calculator", "notes", "text message", "email",
            "bard", "twitter", "security", "2fa", "directions",
        )
    }

    /** Ranking inputs of one synthetic or corpus app. */
    private class App(
        val candidate: EvalCandidate,
        val aliases: List<DikcizCatalogAliasEntry>,
    )

    private class Digest {
        private val sha = MessageDigest.getInstance("SHA-256")

        fun line(text: String) {
            sha.update((text + "\n").toByteArray(Charsets.UTF_8))
        }

        fun hex(): String = sha.digest().joinToString("") {
            (it.toInt() and 0xFF).toString(16).padStart(2, '0')
        }
    }

    private fun corpusApps(
        candidates: List<EvalCandidate>,
    ): List<App> = candidates.map { candidate ->
        val aliases = if (candidate.catalogAliases.isNotEmpty()) {
            candidate.catalogAliases.map {
                DikcizCatalogAliasEntry(it)
            }
        } else {
            ShippedProductionEvalAdapter.catalogByPackage[
                DikcizAliasCatalog.basePackageName(
                    candidate.packageName,
                )
            ].orEmpty()
        }
        App(candidate, aliases)
    }

    private fun row(
        component: String,
        breakdown: DikcizSearchScoreBreakdown,
    ): String {
        val text = breakdown.text
        val ranking = breakdown.ranking
        return listOf<Any?>(
            component, breakdown.matched, breakdown.channel.name,
            text.textScore, text.baseMatchScore, text.editCount,
            text.editPenalty, text.caseAdjustment, text.exactBonus,
            text.sourcePenalty, breakdown.effectiveSearchScore,
            ranking.tier, ranking.priorBonus, ranking.frecencyBonus,
            ranking.contextBonus, ranking.graphBonus,
            ranking.queryBonus, ranking.newInstallBonus,
            ranking.rawPriorSum, ranking.pinIndex,
            ranking.effectiveFrecency, breakdown.matchedAliasTerm,
        ).joinToString("|")
    }

    private fun explainRanked(
        apps: List<App>,
        query: String,
    ): List<Pair<App, DikcizSearchScoreBreakdown>> =
        DikcizFrecencyScoring.explainSearchMatchingBy(
            apps,
            query,
            label = { it.candidate.label },
            packageName = { it.candidate.packageName },
            component = { it.candidate.component },
            score = { it.candidate.frecency },
            pinIndex = { it.candidate.pinIndex },
            contextMultiplier = { it.candidate.contextMultiplier },
            aliasMatch = { it.candidate.userAlias },
            extraText = { it.candidate.extraText },
            catalogAliases = { it.aliases },
            newInstallDecay = { it.candidate.newInstallPrior },
            graphAffinity = { it.candidate.graphPrior },
            queryAffinity = { it.candidate.queryLearningPrior },
        )

    private fun hotRanked(apps: List<App>, query: String): List<App> =
        DikcizFrecencyScoring.rankSearchMatchingBy(
            apps,
            query,
            label = { it.candidate.label },
            packageName = { it.candidate.packageName },
            component = { it.candidate.component },
            score = { it.candidate.frecency },
            pinIndex = { it.candidate.pinIndex },
            contextMultiplier = { it.candidate.contextMultiplier },
            aliasMatch = { it.candidate.userAlias },
            extraText = { it.candidate.extraText },
            catalogAliases = { it.aliases },
            newInstallDecay = { it.candidate.newInstallPrior },
            graphAffinity = { it.candidate.graphPrior },
            queryAffinity = { it.candidate.queryLearningPrior },
        )

    /** The hot path's primitive scores for every app. */
    private fun primitives(
        digest: Digest,
        apps: List<App>,
        query: String,
    ) {
        val prepared = DikcizFuzzySearch.PreparedQuery(query)
        for (app in apps) {
            val label = app.candidate.label
            val packageName = app.candidate.packageName
            val extraText = app.candidate.extraText
            val catalog = prepared.catalogAliasScore(app.aliases)
            digest.line(
                listOf<Any?>(
                    app.candidate.component,
                    prepared.appScore(label, packageName),
                    prepared.extraTextScore(extraText),
                    prepared.scoreStrict(label),
                    prepared.isStrongLiteral(
                        label, packageName, extraText,
                    ),
                    catalog?.score,
                    catalog?.term,
                ).joinToString("|"),
            )
        }
    }

    /**
     * Append one query over [apps] to both digests; returns
     * false when hot and explain orders differ.
     */
    private fun rankInto(
        explain: Digest,
        hot: Digest,
        apps: List<App>,
        query: String,
        withPrimitives: Boolean,
    ): Boolean {
        val explained = explainRanked(apps, query)
        val ranked = hotRanked(apps, query)
        explain.line("Q|$query|${explained.size}")
        for ((app, breakdown) in explained) {
            explain.line(row(app.candidate.component, breakdown))
        }
        hot.line("Q|$query|${ranked.size}")
        for (app in ranked) {
            hot.line(app.candidate.component)
        }
        if (withPrimitives) primitives(hot, apps, query)
        return explained.map { it.first.candidate.component } ==
            ranked.map { it.candidate.component }
    }

    private fun printMode(): Boolean =
        System.getProperty("lat1.printHashes") == "true" ||
            System.getenv("LAT1_PRINT_HASHES") == "true"

    private fun verify(name: String, expected: String, digest: Digest) {
        val actual = digest.hex()
        if (printMode()) {
            println("LAT1_HASH $name=$actual")
        } else {
            assertEquals("LAT1 $name drift", expected, actual)
        }
    }

    @Test
    fun devCorpusMatchesBaseline() {
        val corpus = DikcizSearchEvalCorpusLoader.loadDev()
        val harness = DikcizSearchEvalHarness()
        val cases = corpus.cases + DikcizSearchSynthGenerator.generate(
            corpus.core124,
            corpus.syntheticSeed,
            heldOut = false,
        )
        assertEquals(345, cases.size)
        val explain = Digest()
        val hot = Digest()
        val disagreements = mutableListOf<String>()
        for (case in cases) {
            // Replay cases carry their queries in events.
            val queries = case.query?.let { listOf(it) }
                ?: case.replay?.events?.mapNotNull { it.query }
                    .orEmpty()
            val candidates = if (case.query != null) {
                harness.candidatesFor(case, corpus)
            } else {
                corpus.core124
            }
            val apps = corpusApps(candidates)
            for (query in queries) {
                explain.line("CASE|${case.id}")
                hot.line("CASE|${case.id}")
                val agree = rankInto(
                    explain, hot, apps, query,
                    withPrimitives = false,
                )
                if (!agree) disagreements.add(case.id)
            }
        }
        verify("DEV_EXPLAIN", DEV_EXPLAIN, explain)
        verify("DEV_HOT", DEV_HOT, hot)
        assertEquals(emptyList<String>(), disagreements)
    }

    @Test
    fun core512LatencyQueriesMatchBaseline() {
        val corpus = DikcizSearchEvalCorpusLoader.loadDev()
        val apps = corpusApps(corpus.pool("core-512"))
        val explain = Digest()
        val hot = Digest()
        val disagreements = mutableListOf<String>()
        for (query in LATENCY_QUERIES) {
            val agree = rankInto(
                explain, hot, apps, query, withPrimitives = true,
            )
            if (!agree) disagreements.add(query)
        }
        verify("CORE512_EXPLAIN", CORE512_EXPLAIN, explain)
        verify("CORE512_HOT", CORE512_HOT, hot)
        assertEquals(emptyList<String>(), disagreements)
    }

    @Test
    fun randomAppSetsMatchBaseline() {
        val explain = Digest()
        val hot = Digest()
        val disagreements = mutableListOf<String>()
        for (set in 0 until RANDOM_SETS) {
            val random = Random(RANDOM_SEED_BASE + set)
            val apps = randomApps(random)
            explain.line("SET|$set")
            hot.line("SET|$set")
            for (query in RANDOM_QUERIES) {
                val agree = rankInto(
                    explain, hot, apps, query,
                    withPrimitives = true,
                )
                if (!agree) disagreements.add("$set:$query")
            }
        }
        verify("RANDOM_EXPLAIN", RANDOM_EXPLAIN, explain)
        verify("RANDOM_HOT", RANDOM_HOT, hot)
        assertEquals(emptyList<String>(), disagreements)
    }

    private fun <T> Random.pick(values: List<T>): T =
        values[nextInt(values.size)]

    private fun Random.chance(oneIn: Int): Boolean =
        nextInt(oneIn) == 0

    /** Fragment words, sometimes with a one-char mutation. */
    private fun randomText(random: Random, maxParts: Int): String {
        val text = StringBuilder()
        repeat(1 + random.nextInt(maxParts)) { part ->
            if (part > 0) text.append(random.pick(SEPARATORS))
            var word = random.pick(FRAGMENTS)
            if (random.chance(4)) word = word.lowercase()
            if (random.chance(6)) word = mutate(random, word)
            text.append(word)
        }
        return text.toString()
    }

    private fun mutate(random: Random, word: String): String {
        val chars = StringBuilder(word)
        val index = random.nextInt(chars.length)
        val letter = 'a' + random.nextInt(26)
        when (random.nextInt(3)) {
            0 -> chars.setCharAt(index, letter)
            1 -> chars.insert(index, letter)
            else -> chars.insert(index, chars[index])
        }
        return chars.toString()
    }

    private fun randomExtraText(random: Random): String = when {
        random.chance(40) -> randomText(random, 3) +
            " x".repeat(130) + randomText(random, 2)
        random.chance(5) -> randomText(random, 4)
        random.chance(30) -> "  "
        else -> ""
    }

    private fun randomAliases(
        random: Random,
    ): List<DikcizCatalogAliasEntry> {
        if (!random.chance(3)) return emptyList()
        return List(1 + random.nextInt(4)) {
            DikcizCatalogAliasEntry(
                term = random.pick(ALIAS_TERMS),
                weight = if (random.chance(4)) {
                    random.nextDouble(0.05, 1.0)
                } else {
                    1.0
                },
            )
        }
    }

    private fun randomApps(random: Random): List<App> =
        List(40 + random.nextInt(121)) { index ->
            val label = randomText(random, 4)
            val segments = List(1 + random.nextInt(3)) {
                random.pick(FRAGMENTS).lowercase()
            }
            val packageName = "com." + segments.joinToString(".")
            val candidate = EvalCandidate(
                label = label,
                packageName = packageName,
                component = "$packageName/.Main$index",
                frecency = if (random.chance(3)) {
                    random.nextDouble(0.0, 80.0)
                } else {
                    0.0
                },
                pinIndex = if (random.chance(12)) {
                    random.nextInt(6)
                } else {
                    null
                },
                contextMultiplier = if (random.chance(5)) {
                    random.nextDouble(0.8, 2.5)
                } else {
                    1.0
                },
                extraText = randomExtraText(random),
                userAlias = random.chance(25),
                graphPrior = if (random.chance(8)) {
                    random.nextDouble(0.0, 1.0)
                } else {
                    0.0
                },
                newInstallPrior = if (random.chance(10)) {
                    random.nextDouble(0.0, 1.0)
                } else {
                    0.0
                },
                queryLearningPrior = if (random.chance(10)) {
                    random.nextDouble(0.0, 1.0)
                } else {
                    0.0
                },
            )
            App(candidate, randomAliases(random))
        }
}
