package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AG-W1 latency budget (E6 adjudication §12.5.16,
 * review B4 shape): both switches on, full graph
 * (128 x 12) and full query memory (256 buckets),
 * tier-2 items so the prior arithmetic actually runs,
 * a hit query bucket, and the drawer's production
 * lookup shape — serialized key cached on the app
 * record, one map lookup per prior, zero lambdas when
 * the snapshot is empty. Median(on) - median(base)
 * <= 100 us per query; the off-state delta against
 * the pre-AGW drawer path is measured and reported
 * (> 25 us needs explanation). All in-turn pairs are
 * printed, not only the last.
 */
class DikcizGraphLatencyTest {

    private data class Item(
        val label: String,
        val pkg: String,
        /** Cached serialized target key, as in production. */
        val key: String,
    )

    private enum class Mode { BASE, OFF, ON }

    @Test
    fun graphAndQueryPriorWithinBudget() {
        val t0 = 1_700_000_000_000L
        // Full graph: 128 nodes, 12 out-edges each.
        val engine = DikcizAppGraphEngine()
        val keys = (0 until 128).map {
            "com.example.app$it/.Main"
        }
        var at = t0
        for ((index, source) in keys.withIndex()) {
            for (offset in 1..12) {
                val target = keys[(index + offset) % 128]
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
        // Full query memory: 256 buckets, plus a hit
        // bucket for the measured query "app" (picks
        // recorded under "apple", 3 targets).
        val salt = ByteArray(32) { (it + 3).toByte() }
        val store = DikcizQueryPriorStore(salt)
        for (index in 0 until 256) {
            repeat(3) {
                store.recordPick(
                    "query$index", keys[index % 128], t0,
                )
            }
        }
        for (target in keys.subList(1, 4)) {
            repeat(3) { store.recordPick("apple", target, t0) }
        }
        val snapshot = SearchPriorSnapshot(
            graphByKey,
            QueryPriorView(
                store.exportAffinities(t0),
                DikcizQueryPriorStore(salt),
            ),
        )
        assertTrue(snapshot.hasGraph)
        assertTrue(snapshot.queryAffinities("app").isNotEmpty())
        // Tier 2: "app" is a substring, not a prefix, so
        // the prior bonus arithmetic runs for every item.
        val items = (0 until 512).map { index ->
            Item(
                label = "Zapp $index",
                pkg = "com.example.app${index % 128}",
                key = keys[index % 128],
            )
        }
        fun rank(mode: Mode): Int {
            val active = when (mode) {
                Mode.BASE -> null
                Mode.OFF -> SearchPriorSnapshot.EMPTY
                Mode.ON -> snapshot
            }
            val queryAffinities =
                active?.queryAffinities("app") ?: emptyMap()
            return DikcizFrecencyScoring.rankSearchMatchingBy(
                items, "app",
                label = { it.label },
                packageName = { it.pkg },
                component = { it.key },
                score = { 1.0 },
                // Drawer shape: conditional zero lambdas
                // when empty, cached-key lookups when not.
                graphAffinity = if (active?.hasGraph == true) {
                    { item: Item ->
                        active.graphByKey[item.key] ?: 0.0
                    }
                } else {
                    { 0.0 }
                },
                queryAffinity = if (queryAffinities.isNotEmpty()) {
                    { item: Item ->
                        queryAffinities[item.key] ?: 0.0
                    }
                } else {
                    { 0.0 }
                },
            ).size
        }
        assertEquals(512, rank(Mode.ON))
        assertEquals(512, rank(Mode.OFF))
        fun medianPerQueryUs(mode: Mode): Double {
            val runs = mutableListOf<Double>()
            // One warm-up, five counted runs.
            repeat(6) { run ->
                val start = System.nanoTime()
                var total = 0
                repeat(200) { total += rank(mode) }
                val elapsedUs =
                    (System.nanoTime() - start) / 1_000.0
                check(total > 0)
                if (run > 0) runs += elapsedUs / 200.0
            }
            return runs.sorted()[runs.size / 2]
        }
        // In turns with the base, same session; every
        // pair reported, verdict on median pair delta.
        val onDeltas = mutableListOf<Double>()
        val offDeltas = mutableListOf<Double>()
        repeat(5) { pair ->
            val base = medianPerQueryUs(Mode.BASE)
            val off = medianPerQueryUs(Mode.OFF)
            val on = medianPerQueryUs(Mode.ON)
            onDeltas += on - base
            offDeltas += off - base
            println(
                "AGW_LATENCY pair=$pair baseUs=$base " +
                    "offUs=$off onUs=$on " +
                    "offDeltaUs=${off - base} " +
                    "onDeltaUs=${on - base}",
            )
        }
        val onDelta = onDeltas.sorted()[onDeltas.size / 2]
        val offDelta = offDeltas.sorted()[offDeltas.size / 2]
        println(
            "AGW_LATENCY medianOnDeltaUs=$onDelta " +
                "medianOffDeltaUs=$offDelta",
        )
        assertTrue(
            "median on delta ${onDelta}us exceeds 100us budget",
            onDelta <= 100.0,
        )
        assertTrue(
            "median off delta ${offDelta}us exceeds 25us " +
                "explanation threshold",
            offDelta <= 25.0,
        )
    }
}
