package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AG1 query prior store: salted prefix hashes, cold-start
 * gate, decay, LRU/top-3 bounds, zero-plaintext
 * serialization, privacy fail-closed and the search-prior
 * cap invariant it feeds. Pure JVM.
 */
class DikcizQueryPriorStoreTest {
    private fun key(name: String): String =
        "com.example.$name/.Main"

    private val proton = key("proton")
    private val k9 = key("knine")
    private val chrome = key("chrome")

    private val salt = ByteArray(32) { (it * 7 + 1).toByte() }
    private val otherSalt = ByteArray(32) { (it * 13 + 5).toByte() }

    private val minute = 60_000L
    private val day = 24L * 60L * minute
    private val t0 = 1_700_000_000_000L

    private fun store(
        blocked: Set<String> = emptySet(),
    ): DikcizQueryPriorStore = DikcizQueryPriorStore(salt, blocked)

    @Test
    fun coldStartGateNeedsTwoDecayedPicks() {
        val store = store()
        assertEquals(0.0, store.queryAffinity("ma", proton, t0), 0.0)
        store.recordPick("ma", proton, t0)
        // One pick: below the support gate, exactly zero.
        assertEquals(0.0, store.queryAffinity("ma", proton, t0), 0.0)
        store.recordPick("ma", proton, t0 + minute)
        // Two sole picks: 2 / max(2.5, 3) = 2/3.
        assertEquals(
            2.0 / 3.0,
            store.queryAffinity("ma", proton, t0 + minute),
            1e-4,
        )
        store.recordPick("ma", proton, t0 + 2 * minute)
        // Three sole picks (rep-14): 3 / 4 = 0.75.
        assertEquals(
            0.75,
            store.queryAffinity("ma", proton, t0 + 2 * minute),
            1e-4,
        )
        // The competing mail app gets nothing for this prefix.
        assertEquals(
            0.0,
            store.queryAffinity("ma", k9, t0 + 2 * minute),
            0.0,
        )
    }

    @Test
    fun prefixesLearnFromFullQueryAndNormalize() {
        val store = store()
        repeat(3) { i ->
            store.recordPick("  Mail ", proton, t0 + i * minute)
        }
        val at = t0 + 2 * minute
        // Every prefix of the picked query learned.
        for (prefix in listOf("ma", "mai", "mail", "MAIL", " mail")) {
            assertEquals(
                0.75,
                store.queryAffinity(prefix, proton, at),
                1e-4,
            )
        }
        // Shorter than the minimum prefix: never learned.
        assertEquals(0.0, store.queryAffinity("m", proton, at), 0.0)
        assertEquals(0.0, store.queryAffinity("", proton, at), 0.0)
        store.recordPick("x", chrome, at)
        assertEquals(0.0, store.decayedCount("x", chrome, at), 0.0)
    }

    @Test
    fun splitPicksShareAffinity() {
        val store = store()
        repeat(3) { i -> store.recordPick("ma", proton, t0 + i * minute) }
        repeat(3) { i ->
            store.recordPick("ma", k9, t0 + (10 + i) * minute)
        }
        val at = t0 + 12 * minute
        // 3 / (6 + 1) each.
        assertEquals(
            3.0 / 7.0,
            store.queryAffinity("ma", proton, at),
            1e-4,
        )
        assertEquals(
            3.0 / 7.0,
            store.queryAffinity("ma", k9, at),
            1e-4,
        )
    }

    @Test
    fun decayHalvesEveryTwentyOneDaysAndGateRecloses() {
        val store = store()
        repeat(4) { i -> store.recordPick("ma", proton, t0 + i * minute) }
        val last = t0 + 3 * minute
        assertEquals(
            2.0,
            store.decayedCount("ma", proton, last + 21 * day),
            1e-3,
        )
        // After two half-lives the bucket is back under the
        // support gate: affinity returns to exactly zero.
        assertEquals(
            0.0,
            store.queryAffinity("ma", proton, last + 42 * day),
            0.0,
        )
        store.compact(last + 400 * day)
        assertEquals(0, store.bucketCount)
    }

    @Test
    fun serializedFormContainsZeroQueryPlaintext() {
        val store = store()
        val queries = listOf(
            "zebraunicorn", "quixotic", "xylophone99", "ma",
        )
        for (query in queries) {
            repeat(3) { i ->
                store.recordPick(query, proton, t0 + i * minute)
            }
        }
        val text = store.serialize(t0 + 10 * minute)
        val bytes = text.toByteArray(Charsets.UTF_8)
        for (query in queries) {
            // Every prefix of length >= 2 must be absent as
            // plaintext. ("ma" cannot appear in hex hashes
            // and the target key contains no "ma".)
            for (length in 2..query.length) {
                val prefix = query.substring(0, length)
                assertFalse(
                    "plaintext prefix leaked: $prefix",
                    text.contains(prefix),
                )
            }
        }
        assertTrue(
            bytes.size < DikcizQueryPriorStore.MAX_SERIALIZED_BYTES,
        )
    }

    @Test
    fun saltRotationOrphansBucketsAndShortSaltIsInert() {
        val store = store()
        repeat(3) { i -> store.recordPick("ma", proton, t0 + i * minute) }
        val text = store.serialize(t0 + 10 * minute)
        val rotated = DikcizQueryPriorStore.fromSerialized(
            otherSalt, text, t0 + 10 * minute,
        )
        assertEquals(
            0.0,
            rotated.queryAffinity("ma", proton, t0 + 10 * minute),
            0.0,
        )
        val sameSalt = DikcizQueryPriorStore.fromSerialized(
            salt, text, t0 + 10 * minute,
        )
        assertEquals(
            0.75,
            sameSalt.queryAffinity("ma", proton, t0 + 10 * minute),
            0.01,
        )
        val inert = DikcizQueryPriorStore(ByteArray(4))
        repeat(3) { i -> inert.recordPick("ma", proton, t0 + i * minute) }
        assertEquals(0, inert.bucketCount)
        assertEquals(0.0, inert.queryAffinity("ma", proton, t0), 0.0)
    }

    @Test
    fun lruBucketCapAndTopThreeTargets() {
        val store = store()
        // 400 distinct two-letter prefixes, oldest evicted.
        var at = t0
        for (i in 0 until 400) {
            val prefix = "" + ('a' + i / 26) + ('a' + i % 26) + "zz"
            store.recordPick(prefix, chrome, at)
            at += minute
        }
        assertTrue(
            store.bucketCount <=
                DikcizQueryPriorStore.MAX_PREFIX_BUCKETS,
        )
        // The most recent prefix is still present.
        val recent = "" + ('a' + 399 / 26) + ('a' + 399 % 26) + "zz"
        assertTrue(store.decayedCount(recent, chrome, at) > 0.0)

        // Top-3 per bucket: weakest target evicted.
        val crowded = store()
        val targets = (0 until 6).map { key("app$it") }
        targets.forEachIndexed { index, target ->
            repeat(index + 1) { i ->
                crowded.recordPick(
                    "qq", target, t0 + (index * 10 + i) * minute,
                )
            }
        }
        val lookupAt = t0 + 100 * minute
        assertEquals(
            0.0,
            crowded.decayedCount("qq", targets[0], lookupAt),
            0.0,
        )
        assertTrue(
            crowded.decayedCount("qq", targets[5], lookupAt) > 0.0,
        )
    }

    @Test
    fun blockedTargetsFailClosedAndPrune() {
        val store = store(blocked = setOf("com.example.proton"))
        repeat(3) { i -> store.recordPick("ma", proton, t0 + i * minute) }
        assertEquals(0, store.bucketCount)
        assertEquals(0.0, store.queryAffinity("ma", proton, t0), 0.0)

        val learned = store()
        repeat(3) { i ->
            learned.recordPick("ma", proton, t0 + i * minute)
        }
        repeat(3) { i ->
            learned.recordPick("ma", k9, t0 + (10 + i) * minute)
        }
        // Hiding proton prunes it everywhere; k9 remains.
        learned.updateBlockedKeys(setOf("com.example.proton"))
        assertEquals(
            0.0,
            learned.queryAffinity("ma", proton, t0 + 12 * minute),
            0.0,
        )
        assertTrue(
            learned.queryAffinity("ma", k9, t0 + 12 * minute) > 0.0,
        )
        // Uninstall prune, then re-learn works.
        learned.updateBlockedKeys(emptySet())
        learned.prune(setOf("com.example.knine"))
        assertEquals(
            0.0,
            learned.queryAffinity("ma", k9, t0 + 12 * minute),
            0.0,
        )
    }

    @Test
    fun workProfileTargetsDoNotBleed() {
        val store = store()
        val workProton = "$proton#u10"
        repeat(3) { i ->
            store.recordPick("ma", workProton, t0 + i * minute)
        }
        val at = t0 + 2 * minute
        assertEquals(0.75, store.queryAffinity("ma", workProton, at), 1e-4)
        assertEquals(0.0, store.queryAffinity("ma", proton, at), 0.0)
        // Bare-package block prunes the work copy too.
        store.updateBlockedKeys(setOf("com.example.proton"))
        assertEquals(0.0, store.queryAffinity("ma", workProton, at), 0.0)
    }

    @Test
    fun malformedTargetsAreIgnored() {
        val store = store()
        store.recordPick("ma", "junk", t0)
        store.recordPick("ma", "", t0)
        assertEquals(0, store.bucketCount)
        assertEquals(0.0, store.queryAffinity("ma", "junk", t0), 0.0)
    }

    @Test
    fun serializeDeterministicRoundTripsAndBounded() {
        fun build(): DikcizQueryPriorStore {
            val store = store()
            var at = t0
            for (i in 0 until 200) {
                val query = "query" + ('a' + i % 26) + (i / 26)
                repeat(2) {
                    store.recordPick(query, key("app${i % 40}"), at)
                    at += minute
                }
            }
            return store
        }
        val now = t0 + 500 * minute
        val first = build().serialize(now)
        assertEquals(first, build().serialize(now))
        assertTrue(
            first.toByteArray(Charsets.UTF_8).size <
                DikcizQueryPriorStore.MAX_SERIALIZED_BYTES,
        )
        val loaded = DikcizQueryPriorStore.fromSerialized(
            salt, first, now,
        )
        assertEquals(build().bucketCount, loaded.bucketCount)
    }

    @Test
    fun corruptSerializationFailsClosedEmpty() {
        val corrupt = listOf(
            "",
            "{}",
            "{\"v\":2,\"t\":1,\"k\":[],\"b\":[]}",
            "{\"v\":1,\"t\":1,\"k\":[],\"b\":[[\"zzzz\",0,[]]]}",
            "{\"v\":1,\"t\":1,\"k\":[\"junk\"],\"b\":[[\"0123456789abcdef\",0,[[0,1000,0]]]]}",
            "{\"v\":1,\"t\":1,\"k\":[\"com.example.a/.Main\"],\"b\":[[\"0123456789abcdef\",0,[[0,999999,0]]]]}",
            "{\"v\":1,\"t\":1,\"k\":[],\"b\":[]}trailing",
        )
        for (text in corrupt) {
            val loaded = DikcizQueryPriorStore.fromSerialized(
                salt, text, t0,
            )
            assertEquals(0, loaded.bucketCount)
        }
    }

    @Test
    fun futureAndOverflowingEpochHourFailsClosed() {
        fun textAt(epochHour: Long): String =
            "{\"v\":1,\"t\":$epochHour,\"k\":[" +
                "\"com.example.a/.Main\"]," +
                "\"b\":[[\"0123456789abcdef\",0,[[0,64000,0]]]]}"
        val nowHour = t0 / 3_600_000L
        // Year 3000, an overflowing t whose product wraps to
        // a small positive baseMs, and beyond the 48 h skew
        // allowance all reject the whole file, so maxed
        // counts can never be pinned in the future.
        for (epochHour in listOf(9_028_800L, 5_124_095_577_030L)) {
            val loaded = DikcizQueryPriorStore.fromSerialized(
                salt, textAt(epochHour), t0,
            )
            assertEquals(0, loaded.bucketCount)
            assertEquals(0, loaded.entryCount)
        }
        val beyondSkew = DikcizQueryPriorStore.fromSerialized(
            salt, textAt(nowHour + 49), t0,
        )
        assertEquals(0, beyondSkew.bucketCount)
        // The skew boundary itself still loads.
        val atSkew = DikcizQueryPriorStore.fromSerialized(
            salt, textAt(nowHour + 48), t0,
        )
        assertEquals(1, atSkew.bucketCount)
        assertEquals(1, atSkew.entryCount)
        // Negative load time fails closed even for a valid file.
        val negativeNow = DikcizQueryPriorStore.fromSerialized(
            salt, textAt(nowHour), -1L,
        )
        assertEquals(0, negativeNow.bucketCount)
    }

    @Test
    fun serializeNegativeTimeReturnsEmptyLoadableFormat() {
        val store = store()
        for (i in 0 until 128) {
            val longKey = "com.example." + "a".repeat(380) +
                i + "/.Main"
            store.recordPick("query$i", longKey, t0 + i * minute)
        }
        assertTrue(store.bucketCount > 0)
        val bucketsBefore = store.bucketCount
        val text = store.serialize(-1L)
        assertEquals("{\"v\":1,\"t\":0,\"k\":[],\"b\":[]}", text)
        assertTrue(
            text.toByteArray(Charsets.UTF_8).size <
                DikcizQueryPriorStore.MAX_SERIALIZED_BYTES,
        )
        val loaded = DikcizQueryPriorStore.fromSerialized(
            salt, text, t0,
        )
        assertEquals(0, loaded.bucketCount)
        // State is not mutated by the rejected serialize.
        assertEquals(bucketsBefore, store.bucketCount)
    }

    @Test
    fun nonCanonicalTargetsAreRejectedEverywhere() {
        val store = store()
        repeat(3) { i ->
            store.recordPick("ma", " $proton ", t0 + i * minute)
            store.recordPick("ma", "$proton#u010", t0 + i * minute)
        }
        assertEquals(0, store.bucketCount)
        repeat(3) { i ->
            store.recordPick("ma", proton, t0 + i * minute)
        }
        val at = t0 + 2 * minute
        assertEquals(0.75, store.queryAffinity("ma", proton, at), 1e-4)
        assertEquals(
            0.0,
            store.queryAffinity("ma", " $proton ", at),
            0.0,
        )
        assertEquals(
            0.0,
            store.queryAffinity("ma", "$proton#u010", at),
            0.0,
        )
        assertEquals(
            0.0,
            store.decayedCount("ma", " $proton ", at),
            0.0,
        )
        // A file carrying a non-canonical key rejects whole,
        // referenced or merely present in the dictionary.
        val nowHour = t0 / 3_600_000L
        for (badKey in listOf(
            " com.example.a/.Main ",
            "com.example.a/.Main#u010",
        )) {
            val referenced = "{\"v\":1,\"t\":$nowHour,\"k\":[" +
                "\"$badKey\"]," +
                "\"b\":[[\"0123456789abcdef\",0,[[0,3000,0]]]]}"
            assertEquals(
                0,
                DikcizQueryPriorStore.fromSerialized(
                    salt, referenced, t0,
                ).bucketCount,
            )
            val orphan = "{\"v\":1,\"t\":$nowHour,\"k\":[" +
                "\"$badKey\",\"com.example.b/.Main\"]," +
                "\"b\":[[\"0123456789abcdef\",0,[[1,3000,0]]]]}"
            assertEquals(
                0,
                DikcizQueryPriorStore.fromSerialized(
                    salt, orphan, t0,
                ).bucketCount,
            )
        }
    }

    @Test
    fun searchPriorCapInvariantHoldsForQuerySignal() {
        // B_query = round(5 * q) <= 5 for q in [0, 1]; the
        // unified prior saturates at 12 < 14 in the existing
        // scorer, tiers 0/1 always zero.
        val store = store()
        repeat(50) { i ->
            store.recordPick("ma", proton, t0 + i * minute)
        }
        val affinity = store.queryAffinity(
            "ma", proton, t0 + 49 * minute,
        )
        assertTrue(affinity in 0.0..1.0)
        val queryBonus = minOf(
            DikcizFrecencyScoring.MAX_QUERY_BONUS,
            kotlin.math.round(
                DikcizFrecencyScoring.MAX_QUERY_BONUS * affinity,
            ).toInt(),
        )
        assertTrue(queryBonus <= 5)
        assertEquals(12, DikcizFrecencyScoring.priorBonusFor(2, 30))
        assertEquals(0, DikcizFrecencyScoring.priorBonusFor(1, 30))
        assertTrue(DikcizFrecencyScoring.MAX_PRIOR_BONUS < 14)
    }
}
