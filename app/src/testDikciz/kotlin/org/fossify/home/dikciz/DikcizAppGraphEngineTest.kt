package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AG1 app-graph engine: directed next/after2/before/coOpen,
 * session gap, decay, Laplace damping, caps, serialized
 * bound, privacy fail-closed, replay-style chains and the
 * search-prior cap invariant it feeds. Pure JVM.
 */
class DikcizAppGraphEngineTest {
    private fun key(name: String): String =
        "com.example.$name/.Main"

    private val slack = key("slack")
    private val chrome = key("chrome")
    private val mail = key("mail")
    private val maps = key("maps")
    private val spotify = key("spotify")
    private val vault = key("vault")

    private val minute = 60_000L
    private val day = 24L * 60L * minute
    private val t0 = 1_700_000_000_000L

    /**
     * Record `from -> to` [times] times without creating the
     * reverse edge: each repeat starts after a >15 min gap.
     * Returns the time of the last launch.
     */
    private fun repeatTransition(
        engine: DikcizAppGraphEngine,
        from: String,
        to: String,
        times: Int,
        startMs: Long = t0,
        sourceWeight: Double = 1.0,
    ): Long {
        var at = startMs
        repeat(times) {
            engine.recordLaunch(from, at, sourceWeight)
            engine.recordLaunch(to, at + minute, sourceWeight)
            at += 20 * minute
        }
        return at - 19 * minute
    }

    @Test
    fun coldStartIsExactlyZero() {
        val engine = DikcizAppGraphEngine()
        assertEquals(
            0.0,
            engine.graphAffinity(chrome, slack, nowMs = t0),
            0.0,
        )
        assertEquals(
            0.0,
            engine.graphAffinity(chrome, null, nowMs = t0),
            0.0,
        )
        assertEquals(
            0.0,
            engine.coOpenShare(chrome, slack, nowMs = t0),
            0.0,
        )
    }

    @Test
    fun oneOffTransitionIsDampedByMinSupport() {
        val engine = DikcizAppGraphEngine()
        repeatTransition(engine, slack, vault, times = 1)
        // P_next = 1 / max(2.5, 1 + 1) = 0.4; 0.55 * 0.4.
        assertEquals(
            0.22,
            engine.graphAffinity(vault, slack, nowMs = t0 + minute),
            1e-4,
        )
    }

    @Test
    fun repeatedHabitLiftsAndStaysDirected() {
        val engine = DikcizAppGraphEngine()
        val last = repeatTransition(engine, slack, vault, times = 5)
        // P_next = 5 / 6; affinity = 0.55 * 5/6.
        assertEquals(
            0.55 * 5.0 / 6.0,
            engine.graphAffinity(vault, slack, nowMs = last),
            1e-3,
        )
        // Directed: slack after vault gets only the small
        // before-transpose term (0.15 * 5/6), no next term.
        assertEquals(
            0.15 * 5.0 / 6.0,
            engine.graphAffinity(slack, vault, nowMs = last),
            1e-3,
        )
    }

    @Test
    fun after2EdgeCountsAtReducedWeight() {
        val engine = DikcizAppGraphEngine()
        engine.recordLaunch(slack, t0)
        engine.recordLaunch(chrome, t0 + minute)
        engine.recordLaunch(vault, t0 + 2 * minute)
        assertEquals(
            0.35,
            engine.decayedAfter2Weight(slack, vault, t0 + 2 * minute),
            1e-4,
        )
        // P_after2 = 0.35 / 2.5 = 0.14; term 0.15 * 0.14.
        assertEquals(
            0.021,
            engine.graphAffinity(vault, slack, nowMs = t0 + 2 * minute),
            1e-4,
        )
    }

    @Test
    fun sessionGapBoundary() {
        val inside = DikcizAppGraphEngine()
        inside.recordLaunch(slack, t0)
        inside.recordLaunch(chrome, t0 + 15 * minute)
        assertEquals(
            1.0,
            inside.decayedNextWeight(slack, chrome, t0 + 15 * minute),
            1e-4,
        )
        val outside = DikcizAppGraphEngine()
        outside.recordLaunch(slack, t0)
        outside.recordLaunch(chrome, t0 + 15 * minute + 1)
        assertEquals(0, outside.edgeCount)
    }

    @Test
    fun sourceWeightScalesAndClamps() {
        val half = DikcizAppGraphEngine()
        repeatTransition(
            half, slack, chrome, times = 1, sourceWeight = 0.5,
        )
        assertEquals(
            0.5,
            half.decayedNextWeight(slack, chrome, t0 + minute),
            1e-4,
        )
        val clamped = DikcizAppGraphEngine()
        repeatTransition(
            clamped, slack, chrome, times = 1, sourceWeight = 4.0,
        )
        assertEquals(
            1.0,
            clamped.decayedNextWeight(slack, chrome, t0 + minute),
            1e-4,
        )
        val ignored = DikcizAppGraphEngine()
        ignored.recordLaunch(slack, t0, sourceWeight = 0.0)
        ignored.recordLaunch(chrome, t0 + minute, Double.NaN)
        assertEquals(0, ignored.edgeCount)
        assertEquals(0, ignored.nodeCount)
    }

    @Test
    fun selfLaunchCreatesNoSelfLoop() {
        val engine = DikcizAppGraphEngine()
        engine.recordLaunch(slack, t0)
        engine.recordLaunch(slack, t0 + minute)
        assertEquals(0, engine.edgeCount)
        assertEquals(
            0.0,
            engine.graphAffinity(slack, slack, nowMs = t0 + minute),
            0.0,
        )
    }

    @Test
    fun decayHalvesEveryFourteenDays() {
        val engine = DikcizAppGraphEngine()
        repeatTransition(engine, slack, chrome, times = 1)
        val edgeAt = t0 + minute
        assertEquals(
            0.5,
            engine.decayedNextWeight(slack, chrome, edgeAt + 14 * day),
            1e-4,
        )
        assertEquals(
            0.25,
            engine.decayedNextWeight(slack, chrome, edgeAt + 28 * day),
            1e-4,
        )
        engine.compact(edgeAt + 200 * day)
        assertEquals(0, engine.edgeCount)
        assertEquals(0, engine.nodeCount)
    }

    @Test
    fun coOpenTermAndShare() {
        val engine = DikcizAppGraphEngine()
        // No history: co-open alone contributes exactly 0.15
        // and is the whole affinity (WITH_APP case).
        assertEquals(
            0.15,
            engine.graphAffinity(
                chrome, slack, listOf(mail, chrome), t0,
            ),
            1e-4,
        )
        assertEquals(
            1.0,
            engine.coOpenShare(chrome, slack, listOf(chrome), t0),
            1e-4,
        )
        // Empty background (usage access denied): drops to 0.
        assertEquals(
            0.0,
            engine.graphAffinity(chrome, slack, emptyList(), t0),
            0.0,
        )
        // Only the first 5 distinct background apps count.
        val background = listOf(
            key("a1"), key("a2"), key("a3"), key("a4"), key("a5"),
            chrome,
        )
        assertEquals(
            0.0,
            engine.graphAffinity(chrome, slack, background, t0),
            0.0,
        )
        // Strong history + co-open: share under half
        // (AFTER_APP case).
        val last = repeatTransition(engine, slack, vault, times = 5)
        val share = engine.coOpenShare(
            vault, slack, listOf(vault), last,
        )
        assertTrue(share in 0.0..0.5)
        assertEquals(
            0.15 / (0.55 * 5.0 / 6.0 + 0.15),
            share,
            1e-3,
        )
    }

    @Test
    fun blockedKeysFailClosedAndPrune() {
        val engine = DikcizAppGraphEngine()
        repeatTransition(engine, slack, vault, times = 3)
        repeatTransition(
            engine, chrome, vault, times = 2,
            startMs = t0 + 100 * minute,
        )
        assertTrue(engine.edgeCount > 0)
        // Hiding vault prunes every incident edge at once.
        engine.updateBlockedKeys(setOf("com.example.vault"))
        assertEquals(0, engine.edgeCount)
        assertEquals(
            0.0,
            engine.graphAffinity(vault, slack, nowMs = t0),
            0.0,
        )
        // Blocked launches record nothing and do not bridge:
        // slack -> (hidden vault) -> chrome creates no edge.
        val at = t0 + 300 * minute
        engine.recordLaunch(slack, at)
        engine.recordLaunch(vault, at + minute)
        engine.recordLaunch(chrome, at + 2 * minute)
        assertEquals(
            0.0,
            engine.decayedNextWeight(slack, chrome, at + 2 * minute),
            0.0,
        )
        // Unblocking does not resurrect pruned edges, but
        // fresh learning works again.
        engine.updateBlockedKeys(emptySet())
        assertEquals(
            0.0,
            engine.graphAffinity(vault, slack, nowMs = at),
            0.0,
        )
        repeatTransition(
            engine, slack, vault, times = 1,
            startMs = at + 100 * minute,
        )
        assertTrue(
            engine.graphAffinity(
                vault, slack, nowMs = at + 101 * minute,
            ) > 0.0,
        )
    }

    @Test
    fun barePackageBlockCoversWorkProfileAndProfilesIsolate() {
        val workSlack = "$slack#u10"
        val workChrome = "$chrome#u10"
        val engine = DikcizAppGraphEngine()
        repeatTransition(engine, slack, chrome, times = 3)
        // Personal history never lifts the work copies.
        assertEquals(
            0.0,
            engine.graphAffinity(
                workChrome, workSlack, nowMs = t0 + 41 * minute,
            ),
            0.0,
        )
        assertTrue(
            engine.graphAffinity(
                chrome, slack, nowMs = t0 + 41 * minute,
            ) > 0.0,
        )
        // A bare-package block covers the work profile too.
        val blocked = DikcizAppGraphEngine(
            blockedKeys = setOf("com.example.slack"),
        )
        blocked.recordLaunch(workSlack, t0)
        blocked.recordLaunch(workChrome, t0 + minute)
        assertEquals(0, blocked.edgeCount)
        assertEquals(
            0.0,
            blocked.graphAffinity(
                workChrome, workSlack, nowMs = t0 + minute,
            ),
            0.0,
        )
    }

    @Test
    fun pruneUninstalledThenRelearn() {
        val engine = DikcizAppGraphEngine()
        repeatTransition(engine, slack, chrome, times = 2)
        engine.prune(setOf("com.example.chrome"))
        assertEquals(0, engine.edgeCount)
        repeatTransition(
            engine, slack, chrome, times = 1,
            startMs = t0 + 100 * minute,
        )
        assertTrue(engine.edgeCount > 0)
    }

    @Test
    fun malformedKeysAndClockSkewAreIgnored() {
        val engine = DikcizAppGraphEngine()
        engine.recordLaunch("not a key", t0)
        engine.recordLaunch("", t0)
        engine.recordLaunch("com.example.slack/.Main#u0", t0)
        engine.recordLaunch(slack, t0 + 10 * minute)
        engine.recordLaunch(chrome, t0) // clock went backwards
        assertEquals(0, engine.edgeCount)
        assertEquals(
            0.0,
            engine.graphAffinity("junk", slack, nowMs = t0),
            0.0,
        )
        assertEquals(
            0.0,
            engine.graphAffinity(chrome, "junk", nowMs = t0),
            0.0,
        )
    }

    @Test
    fun capsHoldUnderChurn() {
        val engine = DikcizAppGraphEngine()
        // Long chain: node cap evicts weakest nodes.
        var at = t0
        for (i in 0 until 400) {
            engine.recordLaunch(key("app$i"), at)
            at += minute
        }
        assertTrue(engine.nodeCount <= DikcizAppGraphEngine.MAX_NODES)
        assertTrue(
            engine.edgeCount <= DikcizAppGraphEngine.MAX_NODES *
                DikcizAppGraphEngine.MAX_OUT_EDGES_PER_SOURCE,
        )
        // One source, many targets: out-edge cap keeps 12.
        val hub = DikcizAppGraphEngine()
        for (i in 0 until 30) {
            hub.recordLaunch(slack, t0 + i * 20 * minute)
            hub.recordLaunch(key("target$i"), t0 + i * 20 * minute + minute)
        }
        assertTrue(
            hub.edgeCount <=
                DikcizAppGraphEngine.MAX_OUT_EDGES_PER_SOURCE,
        )
        // Most recent target survives; the earliest is evicted.
        val lastAt = t0 + 29 * 20 * minute + minute
        assertTrue(
            hub.decayedNextWeight(slack, key("target29"), lastAt) > 0.0,
        )
        assertEquals(
            0.0,
            hub.decayedNextWeight(slack, key("target0"), lastAt),
            0.0,
        )
    }

    @Test
    fun serializedBoundAtCapAndWithLongKeys() {
        val engine = DikcizAppGraphEngine()
        var at = t0
        // Dense-ish graph over 128 realistic keys.
        for (source in 0 until 128) {
            for (offset in 1..12) {
                val target = (source + offset) % 128
                engine.recordLaunch(key("app$source"), at)
                engine.recordLaunch(key("app$target"), at + minute)
                at += 2 * minute
            }
        }
        val text = engine.serialize(at)
        assertTrue(
            text.toByteArray(Charsets.UTF_8).size <
                DikcizAppGraphEngine.MAX_SERIALIZED_BYTES,
        )
        // Pathological 400-char keys: eviction backstop
        // still guarantees the bound.
        val longEngine = DikcizAppGraphEngine()
        var longAt = t0
        for (i in 0 until 140) {
            val longKey = "com.example." + "a".repeat(380) +
                i + "/.Main"
            longEngine.recordLaunch(longKey, longAt)
            longAt += minute
        }
        val longText = longEngine.serialize(longAt)
        assertTrue(
            longText.toByteArray(Charsets.UTF_8).size <
                DikcizAppGraphEngine.MAX_SERIALIZED_BYTES,
        )
    }

    @Test
    fun serializeIsDeterministicAndRoundTrips() {
        fun build(): DikcizAppGraphEngine {
            val engine = DikcizAppGraphEngine()
            repeatTransition(engine, slack, vault, times = 4)
            repeatTransition(
                engine, maps, spotify, times = 3,
                startMs = t0 + 200 * minute,
            )
            return engine
        }
        val now = t0 + 300 * minute
        val first = build().serialize(now)
        val second = build().serialize(now)
        assertEquals(first, second)
        val loaded = DikcizAppGraphEngine.fromSerialized(first)
        assertEquals(
            build().graphAffinity(vault, slack, nowMs = now),
            loaded.graphAffinity(vault, slack, nowMs = now),
            0.01,
        )
        assertTrue(loaded.edgeCount > 0)
    }

    @Test
    fun corruptSerializationFailsClosedEmpty() {
        val corrupt = listOf(
            "",
            "{}",
            "{\"v\":2,\"t\":1,\"k\":[],\"e\":[]}",
            "{\"v\":1,\"t\":1,\"k\":[\"com.example.a/.Main\"],\"e\":[[0,0,1000,0,0]]}",
            "{\"v\":1,\"t\":1,\"k\":[\"com.example.a/.Main\",\"com.example.a/.Main\"],\"e\":[]}",
            "{\"v\":1,\"t\":1,\"k\":[\"com.example.a/.Main\",\"com.example.b/.Main\"],\"e\":[[0,1,999999,0,0]]}",
            "{\"v\":1,\"t\":1,\"k\":[\"junk\"],\"e\":[]}",
            "{\"v\":1,\"t\":1,\"k\":[],\"e\":[]}trailing",
            "{\"v\":1,\"t\":1,\"k\":[\"com.example.a/.Main\"",
        )
        for (text in corrupt) {
            val engine = DikcizAppGraphEngine.fromSerialized(text)
            assertEquals(0, engine.edgeCount)
            assertEquals(0, engine.nodeCount)
        }
        // A file containing a now-blocked key is rejected
        // whole, never partially trusted.
        val source = DikcizAppGraphEngine()
        repeatTransition(source, slack, vault, times = 2)
        val text = source.serialize(t0 + 100 * minute)
        val loaded = DikcizAppGraphEngine.fromSerialized(
            text, blockedKeys = setOf("com.example.vault"),
        )
        assertEquals(0, loaded.edgeCount)
    }

    @Test
    fun semanticNoneIsZeroAndBlendIsBounded() {
        assertEquals(
            0.0,
            DikcizSemanticLinkProvider.NONE.semanticAffinity(
                listOf(slack), chrome,
            ),
            0.0,
        )
        val always = object : DikcizSemanticLinkProvider {
            override fun semanticAffinity(
                contextKeys: List<String>,
                candidateKey: String,
            ): Double = 1.0
        }
        val blended = DikcizAppGraphEngine(semanticProvider = always)
        // No history: 0.85 * 0 + 0.15 * 1.
        assertEquals(
            0.15,
            blended.graphAffinity(chrome, slack, nowMs = t0),
            1e-4,
        )
        val throwing = object : DikcizSemanticLinkProvider {
            override fun semanticAffinity(
                contextKeys: List<String>,
                candidateKey: String,
            ): Double = throw IllegalStateException("broken pack")
        }
        val guarded = DikcizAppGraphEngine(semanticProvider = throwing)
        repeatTransition(guarded, slack, chrome, times = 1)
        assertEquals(
            0.85 * 0.22,
            guarded.graphAffinity(chrome, slack, nowMs = t0 + minute),
            1e-4,
        )
    }

    @Test
    fun replayChainsRankExpectedNextAndDoNotBleed() {
        // rep-06..08 style: three habitual workflows.
        val engine = DikcizAppGraphEngine()
        var at = t0
        repeat(6) {
            for ((from, to) in listOf(
                slack to vault,
                mail to chrome,
                maps to spotify,
            )) {
                engine.recordLaunch(from, at)
                engine.recordLaunch(to, at + minute)
                at += 20 * minute
            }
        }
        val pool = listOf(slack, vault, mail, chrome, maps, spotify)
        fun topAfter(anchor: String): String = pool
            .filter { it != anchor }
            .maxByOrNull {
                engine.graphAffinity(it, anchor, nowMs = at)
            }!!
        assertEquals(vault, topAfter(slack))
        assertEquals(chrome, topAfter(mail))
        assertEquals(spotify, topAfter(maps))
        // No bleed: an anchor with no history lifts nothing.
        val cold = key("neveropened")
        for (candidate in pool) {
            assertEquals(
                0.0,
                engine.graphAffinity(candidate, cold, nowMs = at),
                0.0,
            )
        }
    }

    @Test
    fun searchPriorCapInvariantHoldsForGraphSignal() {
        // The existing scorer caps the unified prior; AG1
        // only guarantees affinity in [0, 1] so B_graph <= 6
        // and the maxed raw sum 8+7+6+5+4 saturates at
        // 12 < 14 (one QWERTY substitution).
        assertEquals(12, DikcizFrecencyScoring.priorBonusFor(2, 30))
        assertEquals(12, DikcizFrecencyScoring.priorBonusFor(3, 30))
        assertEquals(0, DikcizFrecencyScoring.priorBonusFor(1, 30))
        assertEquals(0, DikcizFrecencyScoring.priorBonusFor(0, 30))
        assertTrue(DikcizFrecencyScoring.MAX_PRIOR_BONUS < 14)
        val engine = DikcizAppGraphEngine()
        val last = repeatTransition(engine, slack, vault, times = 50)
        val affinity = engine.graphAffinity(
            vault, slack, listOf(vault), last,
        )
        assertTrue(affinity in 0.0..1.0)
        val graphBonus = minOf(
            DikcizFrecencyScoring.MAX_GRAPH_BONUS,
            kotlin.math.round(
                DikcizFrecencyScoring.MAX_GRAPH_BONUS * affinity,
            ).toInt(),
        )
        assertTrue(graphBonus <= 6)
    }
}
