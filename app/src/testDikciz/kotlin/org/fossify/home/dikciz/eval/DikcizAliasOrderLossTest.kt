package org.fossify.home.dikciz.eval

import org.fossify.home.dikciz.DikcizMatchChannel
import org.fossify.home.dikciz.DikcizSearchScoreBreakdown
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AN-PR1a step 5 (NEXT-QUEUE-V3 §10.2): order and loss check,
 * catalog on against catalog off, over the dev eval queries.
 * Held-out cases are not read here (firewall); the locked
 * aggregate gate covers them.
 *
 * Order: 0 catalog matches above an exact, prefix, user-alias
 * or strong name match (order classes 0-2; catalog is class 3,
 * weak literal class 4, as in the harness replica comparator).
 * Loss: at most 2% of the eval queries lose their correct
 * first result (desired top1 reached with the catalog off,
 * missed with it on).
 */
class DikcizAliasOrderLossTest {

    private fun orderClass(
        breakdown: DikcizSearchScoreBreakdown,
    ): Int = when {
        breakdown.ranking.tier == 0 -> 0
        breakdown.ranking.tier == 1 -> 1
        breakdown.channel == DikcizMatchChannel.CATALOG_ALIAS -> 3
        breakdown.text.textScore == 0 -> 2
        breakdown.text.textScore >= 64 -> 2
        breakdown.channel == DikcizMatchChannel.LABEL_WINDOW &&
            breakdown.text.textScore >= 52 -> 2
        else -> 4
    }

    @Test
    fun catalogOrderAndLossPassNumbers() {
        val dev = DikcizSearchEvalCorpusLoader.loadDev()
        val harness = DikcizSearchEvalHarness()
        val adapter = ShippedProductionEvalAdapter
        var queries = 0
        var orderViolations = 0
        var correctFirstOff = 0
        var lostFirst = 0
        val lostIds = mutableListOf<String>()
        for (case in dev.cases) {
            val query = case.query ?: continue
            if (case.kind == "replay") continue
            queries++
            val candidates = harness.candidatesFor(case, dev)
            val on = adapter.rankApps(candidates, query)
            val off = adapter.rankAppsWithoutCatalog(
                candidates, query,
            )
            var seenCatalog = false
            for ((_, breakdown) in on) {
                val orderClass = orderClass(breakdown)
                if (orderClass == 3) seenCatalog = true
                if (seenCatalog && orderClass <= 2) {
                    orderViolations++
                }
            }
            val desiredTop1 = case.desired.top1 ?: continue
            if (off.firstOrNull()?.first?.packageName ==
                desiredTop1
            ) {
                correctFirstOff++
                if (on.firstOrNull()?.first?.packageName !=
                    desiredTop1
                ) {
                    lostFirst++
                    lostIds += case.id
                }
            }
        }
        println(
            "ANPR1A_STEP5 queries=$queries " +
                "orderViolations=$orderViolations " +
                "correctFirstOff=$correctFirstOff " +
                "lostFirst=$lostFirst lostIds=$lostIds",
        )
        assertTrue(
            "order violations $orderViolations, pass is 0",
            orderViolations == 0,
        )
        assertTrue(
            "lost first results $lostFirst of $queries queries " +
                "exceeds 2%",
            lostFirst * 50 <= queries,
        )
    }
}
