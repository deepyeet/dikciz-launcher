package org.fossify.home.dikciz.eval

import java.io.File
import org.fossify.home.dikciz.DikcizAppDomain
import org.fossify.home.dikciz.DikcizAppGraphEngine
import org.fossify.home.dikciz.DikcizDomainPriorProvider
import org.fossify.home.dikciz.DikcizLaunchEvent
import org.fossify.home.dikciz.DikcizLaunchSource
import org.fossify.home.dikciz.DikcizSemanticLinkProvider
import org.fossify.home.dikciz.DikcizShadowEval
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * D29-16 cold-start harness + hand-written domain prior.
 * Synthetic fixture numbers prove the tool works, not
 * that the prior helps; turning it on needs real-phone
 * shadow numbers and an owner decision (default no).
 */
class DikcizGraphColdStartEvalTest {

    private val domains = mapOf(
        "org.example.chat" to DikcizAppDomain.Messaging,
        "org.example.feed" to DikcizAppDomain.SocialFeeds,
        "org.example.mail" to DikcizAppDomain.Email,
        "org.example.bank" to DikcizAppDomain.Banking,
        "org.example.hidden" to DikcizAppDomain.Messaging,
    )

    private fun provider() = DikcizDomainPriorProvider(
        prior = mapOf(
            DikcizAppDomain.Messaging to mapOf(
                DikcizAppDomain.SocialFeeds to 0.9,
            ),
        ),
        domainOfPackage = { domains[it] },
    )

    private fun catalogue() = listOf(
        DikcizShadowEval.ColdApp("org.example.chat", "Chat"),
        DikcizShadowEval.ColdApp("org.example.feed", "Feed"),
        DikcizShadowEval.ColdApp("org.example.mail", "Mail"),
        DikcizShadowEval.ColdApp("org.example.bank", "Bank"),
        DikcizShadowEval.ColdApp("org.example.hidden", "Hidden"),
    )

    private fun event(pkg: String, at: Long) = DikcizLaunchEvent(
        packageName = pkg,
        timestampMilliseconds = at,
        source = DikcizLaunchSource.Drawer,
    )

    @Test
    fun blendNeverLowersLearnedAndShareFades() {
        for (learned in listOf(0.0, 0.2, 0.8, 1.0)) {
            for (n in listOf(0.0, 1.0, 3.0, 30.0, 300.0)) {
                val blended = DikcizDomainPriorProvider.blend(
                    learned, prior = 1.0, outgoingEvidence = n)
                assertTrue(blended >= learned)
                assertTrue(blended <= 1.0)
            }
        }
        assertEquals(
            0.0,
            DikcizDomainPriorProvider.blend(0.0, 0.0, 0.0),
            1e-9,
        )
        assertTrue(
            DikcizDomainPriorProvider.share(0.0) >
                DikcizDomainPriorProvider.share(3.0))
        assertTrue(
            DikcizDomainPriorProvider.share(3.0) >
                DikcizDomainPriorProvider.share(30.0))
    }

    @Test
    fun brokenOrAbsentAssetRankingIsByteIdentical() {
        val prior = listOf(
            event("org.example.chat", 1_000),
            event("org.example.mail", 2_000),
            event("org.example.chat", 3_000),
        )
        fun rank(provider: DikcizSemanticLinkProvider) =
            DikcizShadowEval.GraphRanker(
                semanticProvider = provider,
            ).rank(prior, 4_000).joinToString(",")
        val none = rank(DikcizSemanticLinkProvider.NONE)
        assertEquals(none, rank(
            DikcizDomainPriorProvider.parse(null) { domains[it] }))
        assertEquals(none, rank(
            DikcizDomainPriorProvider.parse("{broken") { domains[it] }))
        assertEquals(none, rank(
            DikcizDomainPriorProvider.parse(
                """{"version":1,"basis":"learned","prior":{}}""",
            ) { domains[it] }))
    }

    @Test
    fun shippedAssetParsesAndIsHandWritten() {
        val path = "src/dikciz/assets/graph/domain-prior-v1.json"
        val text = listOf(File(path), File("app/$path"))
            .first { it.isFile }.readText()
        assertTrue(text.length <= 16 * 1024)
        val parsed = DikcizDomainPriorProvider.parse(text) {
            domains[it]
        }
        assertTrue(
            parsed.semanticAffinity(
                listOf("org.example.chat/.Main"),
                "org.example.feed/.Main",
            ) > 0.0)
    }

    @Test
    fun coldHarnessSlicesArmsAndBlockedExclusion() {
        val events = mutableListOf<DikcizLaunchEvent>()
        var at = 1_000L
        // Anchor chat, then feed: prior should lift feed
        // in the 1-4 slice surface/search ranking.
        events += event("org.example.chat", at)
        events += event("org.example.hidden", at + 500)
        repeat(25) { index ->
            at += 1_000
            events += event(
                if (index % 2 == 0) {
                    "org.example.feed"
                } else {
                    "org.example.chat"
                },
                at,
            )
        }
        val blocked = setOf("org.example.hidden")
        val first = DikcizShadowEval.coldStart(
            events = events,
            catalogue = catalogue(),
            priorProvider = provider(),
            blockedPackages = blocked,
        )
        val second = DikcizShadowEval.coldStart(
            events = events,
            catalogue = catalogue(),
            priorProvider = provider(),
            blockedPackages = blocked,
        )
        assertEquals(
            DikcizShadowEval.coldStartJson(first).toString(),
            DikcizShadowEval.coldStartJson(second).toString(),
        )
        // Blocked launch is never a counted target.
        val totalN = first.values.first()
            .getValue("noGraph").getValue("surface").n +
            first.getValue("1-4").getValue("noGraph")
                .getValue("surface").n +
            first.getValue("5-19").getValue("noGraph")
                .getValue("surface").n +
            first.getValue("20+").getValue("noGraph")
                .getValue("surface").n
        assertEquals(events.size - 1, totalN)
        assertEquals(
            1, first.getValue("0").getValue("noGraph")
                .getValue("surface").n)
        assertTrue(
            first.getValue("20+").getValue("learnedPlusPrior")
                .getValue("surface").n > 0)
        // No app names in totals output.
        val json = DikcizShadowEval.coldStartJson(first).toString()
        assertTrue("org.example" !in json)
        assertTrue("Hidden" !in json)
    }

    @Test
    fun coldHarnessCapsReplayAtFirst600Events() {
        // Whole-stack review: frecencyExplain runs this on
        // every call; at the 4,000-event log cap with 300
        // apps the uncapped replay measured ~15 s on the
        // build host. Early slices stay exact; the 20+
        // slice is bounded to the first 600 log events.
        val events = (0 until 700).map { index ->
            event(
                if (index % 2 == 0) {
                    "org.example.chat"
                } else {
                    "org.example.feed"
                },
                1_000L + index * 1_000L,
            )
        }
        val result = DikcizShadowEval.coldStart(
            events = events,
            catalogue = catalogue(),
            priorProvider = provider(),
        )
        val totalN = result.values.sumOf { arms ->
            arms.getValue("noGraph").getValue("surface").n
        }
        assertEquals(600, totalN)
        assertTrue(
            "600" in DikcizShadowEval.coldStartJson(result)
                .toString(),
        )
    }

    @Test
    fun priorDoesNotLiftWithoutFreshAnchor() {
        // The blend is anchor-based (plan 4.9): a co-open
        // background app must not silently become the
        // prior anchor when there is no fresh anchor.
        val withPrior = DikcizAppGraphEngine(
            semanticProvider = provider(),
        )
        val learnedOnly = DikcizAppGraphEngine()
        val background = listOf("org.example.chat/.Main")
        assertEquals(
            learnedOnly.graphAffinity(
                candidate = "org.example.feed/.Main",
                anchor = null,
                background = background,
                nowMs = 10_000,
            ),
            withPrior.graphAffinity(
                candidate = "org.example.feed/.Main",
                anchor = null,
                background = background,
                nowMs = 10_000,
            ),
            1e-9,
        )
    }
}
