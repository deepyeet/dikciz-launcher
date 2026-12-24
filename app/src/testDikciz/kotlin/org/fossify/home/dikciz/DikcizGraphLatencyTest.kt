package org.fossify.home.dikciz

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AG-W1 latency budget (E6 adjudication §12.5.16):
 * both switches on, full graph (128 x 12) and full
 * query memory (256 buckets), class alone, in turns
 * with the base, one warm-up, five runs each.
 * Median(new) - median(base) <= 100 us per query.
 * The snapshot lookup shape is what the drawer runs:
 * one hash + bucket lookup per letter, then map
 * lookups per app inside the decorated sort.
 */
class DikcizGraphLatencyTest {

    private data class Item(
        val label: String,
        val pkg: String,
        val key: String,
    )

    @Test
    fun graphAndQueryPriorWithinBudget() {
        val t0 = 1_700_000_000_000L
        // Full graph: 128 nodes, 12 out-edges each.
        val engine = DikcizAppGraphEngine()
        val keys = (0 until 128).map {
            "com.example.app$it/.Main"
        }
        var at = t0
        for (source in keys) {
            for (offset in 1..12) {
                val target = keys[
                    (keys.indexOf(source) + offset) % 128
                ]
                engine.recordLaunch(source, at, 1.0)
                engine.recordLaunch(target, at + 1_000, 1.0)
                at += 2_000
            }
        }
        val anchor = keys[0]
        val graphByKey = keys.associateWith { candidate ->
            engine.graphAffinity(
                candidate, anchor, keys.take(5), at,
            )
        }.filterValues { it > 0.0 }
        // Full query memory: 256 buckets.
        val salt = ByteArray(32) { (it + 3).toByte() }
        val store = DikcizQueryPriorStore(salt)
        for (index in 0 until 256) {
            repeat(3) {
                store.recordPick(
                    "query$index", keys[index % 128], t0,
                )
            }
        }
        val snapshot = SearchPriorSnapshot(
            graphByKey,
            QueryPriorView(
                store.exportAffinities(t0),
                DikcizQueryPriorStore(salt),
            ),
        )
        val items = (0 until 512).map { index ->
            Item(
                label = "App $index",
                pkg = "com.example.app${index % 128}",
                key = keys[index % 128],
            )
        }
        fun rank(withPrior: Boolean): Int {
            val queryAffinities = if (withPrior) {
                snapshot.queryAffinities("app")
            } else {
                emptyMap()
            }
            return DikcizFrecencyScoring.rankSearchMatchingBy(
                items, "app",
                label = { it.label },
                packageName = { it.pkg },
                component = { it.key },
                score = { 1.0 },
                graphAffinity = {
                    if (withPrior) {
                        snapshot.graphByKey[it.key] ?: 0.0
                    } else {
                        0.0
                    }
                },
                queryAffinity = {
                    queryAffinities[it.key] ?: 0.0
                },
            ).size
        }
        fun medianPerQueryUs(withPrior: Boolean): Double {
            val runs = mutableListOf<Double>()
            // One warm-up, five counted runs.
            repeat(6) { run ->
                val start = System.nanoTime()
                var total = 0
                repeat(200) { total += rank(withPrior) }
                val elapsedUs =
                    (System.nanoTime() - start) / 1_000.0
                check(total > 0)
                if (run > 0) runs += elapsedUs / 200.0
            }
            return runs.sorted()[runs.size / 2]
        }
        // In turns with the base, same session.
        var base = 0.0
        var withPrior = 0.0
        repeat(3) {
            base = medianPerQueryUs(false)
            withPrior = medianPerQueryUs(true)
        }
        val delta = withPrior - base
        println(
            "AGW_LATENCY baseUs=$base withPriorUs=$withPrior " +
                "deltaUs=$delta",
        )
        assertTrue(
            "median delta ${delta}us exceeds 100us budget " +
                "(base ${base}us, with prior ${withPrior}us)",
            delta <= 100.0,
        )
    }
}
