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
        val loaded = DikcizAppGraphEngine.fromSerialized(first, now)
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
            val engine = DikcizAppGraphEngine.fromSerialized(text, t0)
            assertEquals(0, engine.edgeCount)
            assertEquals(0, engine.nodeCount)
        }
        // A file containing a now-blocked key is rejected
        // whole, never partially trusted.
        val source = DikcizAppGraphEngine()
        repeatTransition(source, slack, vault, times = 2)
        val text = source.serialize(t0 + 100 * minute)
        val loaded = DikcizAppGraphEngine.fromSerialized(
            text, t0 + 100 * minute,
            blockedKeys = setOf("com.example.vault"),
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
    fun semanticBlendNeverLiftsBlockedSelfOrMalformedAnchor() {
        val contexts = mutableListOf<List<String>>()
        val always = object : DikcizSemanticLinkProvider {
            override fun semanticAffinity(
                contextKeys: List<String>,
                candidateKey: String,
            ): Double {
                contexts += contextKeys
                return 1.0
            }
        }
        val engine = DikcizAppGraphEngine(
            blockedKeys = setOf("com.example.vault"),
            semanticProvider = always,
        )
        // Blocked, malformed, non-canonical and self anchors,
        // a blocked candidate and negative time all return
        // exactly 0.0, and the provider is never consulted:
        // no blocked context leaks to a semantic pack.
        assertEquals(
            0.0,
            engine.graphAffinity(chrome, vault, listOf(mail), t0),
            0.0,
        )
        assertEquals(
            0.0,
            engine.graphAffinity(chrome, "junk", listOf(mail), t0),
            0.0,
        )
        assertEquals(
            0.0,
            engine.graphAffinity(chrome, " $slack ", listOf(mail), t0),
            0.0,
        )
        assertEquals(
            0.0,
            engine.graphAffinity(slack, slack, listOf(mail), t0),
            0.0,
        )
        assertEquals(
            0.0,
            engine.graphAffinity(vault, slack, listOf(mail), t0),
            0.0,
        )
        assertEquals(
            0.0,
            engine.graphAffinity(chrome, slack, listOf(mail), -1L),
            0.0,
        )
        assertTrue(contexts.isEmpty())
        // Background context is filtered to learnable keys
        // before it reaches the provider.
        assertEquals(
            0.15,
            engine.graphAffinity(
                chrome, slack,
                listOf(vault, "junk", " $mail ", mail), t0,
            ),
            1e-4,
        )
        assertEquals(listOf(listOf(slack, mail)), contexts)
        assertEquals(
            0.15,
            engine.graphAffinity(
                chrome, null, listOf(vault, mail), t0,
            ),
            1e-4,
        )
        assertEquals(listOf(mail), contexts.last())
    }

    @Test
    fun blockedLaunchWithInvalidWeightOrTimeClearsTail() {
        // A hidden launch must clear the session tail even
        // when its weight/time is invalid, or the next launch
        // bridges over it (slack -> chrome as if vault never
        // happened).
        for (weight in listOf(0.0, -1.0, Double.NaN)) {
            val engine = DikcizAppGraphEngine(
                blockedKeys = setOf("com.example.vault"),
            )
            engine.recordLaunch(slack, t0)
            engine.recordLaunch(vault, t0 + minute, weight)
            engine.recordLaunch(chrome, t0 + 2 * minute)
            assertEquals(0, engine.edgeCount)
            assertEquals(
                0.0,
                engine.decayedNextWeight(
                    slack, chrome, t0 + 2 * minute,
                ),
                0.0,
            )
        }
        val negativeTime = DikcizAppGraphEngine(
            blockedKeys = setOf("com.example.vault"),
        )
        negativeTime.recordLaunch(slack, t0)
        negativeTime.recordLaunch(vault, -1L)
        negativeTime.recordLaunch(chrome, t0 + 2 * minute)
        assertEquals(0, negativeTime.edgeCount)
    }

    @Test
    fun futureAndOverflowingEpochHourFailsClosed() {
        fun textAt(epochHour: Long): String =
            "{\"v\":1,\"t\":$epochHour,\"k\":[" +
                "\"com.example.a/.Main\",\"com.example.b/.Main\"]," +
                "\"e\":[[0,1,64000,0,0]]}"
        val nowHour = t0 / 3_600_000L
        // Year 3000, an overflowing t whose product wraps to
        // a small positive baseMs, and beyond the 48 h skew
        // allowance all reject the whole file.
        for (epochHour in listOf(9_028_800L, 5_124_095_577_030L)) {
            val engine = DikcizAppGraphEngine.fromSerialized(
                textAt(epochHour), t0,
            )
            assertEquals(0, engine.edgeCount)
            assertEquals(0, engine.nodeCount)
        }
        val beyondSkew = DikcizAppGraphEngine.fromSerialized(
            textAt(nowHour + 49), t0,
        )
        assertEquals(0, beyondSkew.edgeCount)
        assertEquals(0, beyondSkew.nodeCount)
        // The skew boundary itself still loads.
        val atSkew = DikcizAppGraphEngine.fromSerialized(
            textAt(nowHour + 48), t0,
        )
        assertEquals(1, atSkew.edgeCount)
        assertEquals(2, atSkew.nodeCount)
        // Negative load time fails closed even for a valid file.
        val negativeNow = DikcizAppGraphEngine.fromSerialized(
            textAt(nowHour), -1L,
        )
        assertEquals(0, negativeNow.edgeCount)
        assertEquals(0, negativeNow.nodeCount)
    }

    @Test
    fun serializeNegativeTimeReturnsEmptyLoadableFormat() {
        val engine = DikcizAppGraphEngine()
        var at = t0
        for (i in 0 until 128) {
            val longKey = "com.example." + "a".repeat(380) +
                i + "/.Main"
            engine.recordLaunch(longKey, at)
            at += minute
        }
        assertEquals(128, engine.nodeCount)
        val text = engine.serialize(-1L)
        assertEquals("{\"v\":1,\"t\":0,\"k\":[],\"e\":[]}", text)
        assertTrue(
            text.toByteArray(Charsets.UTF_8).size <
                DikcizAppGraphEngine.MAX_SERIALIZED_BYTES,
        )
        val loaded = DikcizAppGraphEngine.fromSerialized(text, t0)
        assertEquals(0, loaded.edgeCount)
        assertEquals(0, loaded.nodeCount)
        // State is not mutated by the rejected serialize.
        assertEquals(128, engine.nodeCount)
        assertTrue(
            engine.serialize(at).toByteArray(Charsets.UTF_8).size <
                DikcizAppGraphEngine.MAX_SERIALIZED_BYTES,
        )
    }

    @Test
    fun nonCanonicalKeysAreRejectedEverywhere() {
        val engine = DikcizAppGraphEngine()
        repeatTransition(engine, slack, chrome, times = 2)
        val at = t0 + 21 * minute
        assertTrue(engine.graphAffinity(chrome, slack, nowMs = at) > 0.0)
        // Trimmed and leading-zero-serial forms are distinct
        // strings parse() would accept; they must not lift,
        // record, or split one app into two nodes.
        assertEquals(
            0.0,
            engine.graphAffinity(" $chrome ", slack, nowMs = at),
            0.0,
        )
        assertEquals(
            0.0,
            engine.graphAffinity(chrome, " $slack ", nowMs = at),
            0.0,
        )
        assertEquals(
            0.0,
            engine.graphAffinity(
                "$chrome#u010", "$slack#u010", nowMs = at,
            ),
            0.0,
        )
        val fresh = DikcizAppGraphEngine()
        fresh.recordLaunch(slack, t0)
        fresh.recordLaunch(" $chrome ", t0 + minute)
        fresh.recordLaunch(mail, t0 + 2 * minute)
        assertEquals(0, fresh.edgeCount)
        assertEquals(2, fresh.nodeCount)
        fresh.recordLaunch("$chrome#u010", t0 + 3 * minute)
        assertEquals(2, fresh.nodeCount)
        // A file carrying a non-canonical key rejects whole.
        val nowHour = t0 / 3_600_000L
        for (badKey in listOf(
            " com.example.a/.Main ",
            "com.example.a/.Main#u010",
        )) {
            val text = "{\"v\":1,\"t\":$nowHour,\"k\":[" +
                "\"$badKey\",\"com.example.b/.Main\"]," +
                "\"e\":[[0,1,1000,0,0]]}"
            val loaded = DikcizAppGraphEngine.fromSerialized(text, t0)
            assertEquals(0, loaded.edgeCount)
            assertEquals(0, loaded.nodeCount)
        }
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
