package org.fossify.home.dikciz

import java.nio.charset.StandardCharsets
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * Per-query prior store (AG1; FRECENT §1 signal 6,
 * NEXT-UNITS §4.6), wired into search by AG-W1
 * (DikcizGraphWiring owns it; off by default). Pure
 * Kotlin/JVM crypto, no Android imports, zero
 * permissions.
 *
 * What is learned: when a search pick is recorded for a
 * normalized query, every prefix of length
 * [MIN_PREFIX_LENGTH]..[MAX_PREFIX_LENGTH] gets a decayed
 * count for the picked target, so typing the first letters
 * again lifts the app the user actually chose. Lookup is by
 * the exact current prefix (truncated to
 * [MAX_PREFIX_LENGTH]).
 *
 * Privacy: raw query text is never stored, serialized or
 * returned. Buckets are keyed by
 * `HMAC-SHA256(deviceSalt, normalizedPrefix)` truncated to
 * 64 bits, hex-encoded. The salt is supplied by the wiring
 * layer, held only in memory here, never serialized; a
 * missing/short salt makes the store inert (fail-closed),
 * and rotating the salt orphans every old bucket (affinity
 * reads `0.0`, LRU eventually evicts them). Target keys are
 * serialized [AppTargetKey]s, so work-profile picks never
 * lift the personal copy or vice versa. Hidden/dontLearn
 * targets are never recorded, never lifted, and are pruned
 * from every bucket when they become blocked. This store
 * must never be exported or backed up (device-local only);
 * the wiring keeps it OUT of every backup fate.
 *
 * Bounds: at most [MAX_PREFIX_BUCKETS] buckets (LRU by last
 * record/lookup), at most [MAX_TARGETS_PER_BUCKET] targets
 * per bucket, each count capped at [MAX_COUNT], serialized
 * form strictly under [MAX_SERIALIZED_BYTES] with an
 * eviction backstop. Counts decay with a 21-day half-life.
 * Cold start is exactly `0.0` until a bucket holds at least
 * [MIN_TOTAL_SUPPORT] decayed picks.
 *
 * Determinism: same call sequence, same state and same
 * serialized bytes (sorted rendering; LRU ties break on
 * bucket hash). Not thread-safe: wiring owns confinement.
 */
internal class DikcizQueryPriorStore(
    salt: ByteArray,
    blockedKeys: Set<String> = emptySet(),
) {
    private class Entry(
        var count: Double,
        var lastUpdatedMs: Long,
    )

    private class Bucket(
        var lastAccessMs: Long,
        val entries: MutableMap<String, Entry> = mutableMapOf(),
    )

    /** Defensive copy; never exposed, never serialized. */
    private val salt: ByteArray = salt.copyOf()
    private var blocked: Set<String> = blockedKeys.toSet()

    /** bucket hash hex -> bucket. */
    private val buckets = mutableMapOf<String, Bucket>()

    val bucketCount: Int get() = buckets.size
    val entryCount: Int get() = buckets.values.sumOf { it.entries.size }

    private val saltUsable: Boolean
        get() = salt.size >= MIN_SALT_BYTES

    // -----------------------------------------------------
    // Recording / lookup
    // -----------------------------------------------------

    /**
     * Record a search pick of [targetKey] for [query] at
     * [nowMs]. No-op for empty/short queries (normalized
     * length < [MIN_PREFIX_LENGTH]), blocked, malformed or
     * non-canonical targets, unusable salt, or negative
     * time. The caller (AG-W) only calls this for
     * search-result launches, never for an empty query.
     */
    fun recordPick(query: String, targetKey: String, nowMs: Long) {
        if (!saltUsable || nowMs < 0L) return
        if (!isLearnable(targetKey)) return
        val normalized = normalize(query)
        if (normalized.length < MIN_PREFIX_LENGTH) return
        val maxPrefix = min(normalized.length, MAX_PREFIX_LENGTH)
        for (length in MIN_PREFIX_LENGTH..maxPrefix) {
            val hash = bucketHash(normalized.substring(0, length))
            val bucket = buckets.getOrPut(hash) { Bucket(nowMs) }
            bucket.lastAccessMs = max(bucket.lastAccessMs, nowMs)
            val entry = bucket.entries.getOrPut(targetKey) {
                Entry(0.0, nowMs)
            }
            decayEntry(entry, nowMs)
            entry.count = min(MAX_COUNT, entry.count + 1.0)
            entry.lastUpdatedMs = max(entry.lastUpdatedMs, nowMs)
            enforceBucketCap(bucket, nowMs, protectedKey = targetKey)
        }
        enforceBucketLimit()
    }

    /**
     * Per-query affinity of [candidateKey] for the current
     * [query] prefix, in `[0.0, 1.0]`:
     * `count / max(MIN_SUPPORT, total + 1)` once the bucket
     * holds at least [MIN_TOTAL_SUPPORT] decayed picks, else
     * exactly `0.0`. Three sole picks give `3/4 = 0.75`
     * (search sub-score `round(5 * 0.75) = 4` inside the
     * unified `min(12, ...) < 14` cap, applied by the
     * existing scorer, not here).
     */
    fun queryAffinity(
        query: String,
        candidateKey: String,
        nowMs: Long,
    ): Double {
        if (!saltUsable || nowMs < 0L) return 0.0
        if (!isLearnable(candidateKey)) return 0.0
        val normalized = normalize(query)
        if (normalized.length < MIN_PREFIX_LENGTH) return 0.0
        val prefix = normalized.substring(
            0, min(normalized.length, MAX_PREFIX_LENGTH),
        )
        val bucket = buckets[bucketHash(prefix)] ?: return 0.0
        bucket.lastAccessMs = max(bucket.lastAccessMs, nowMs)
        val entry = bucket.entries[candidateKey] ?: return 0.0
        val count = decayed(entry, nowMs)
        if (count <= 0.0) return 0.0
        val total = bucket.entries.values.sumOf { decayed(it, nowMs) }
        if (total < MIN_TOTAL_SUPPORT) return 0.0
        return (count / max(MIN_SUPPORT, total + 1.0))
            .coerceIn(0.0, 1.0)
    }

    /**
     * Affinities for the current [query] prefix, at most
     * [MAX_TARGETS_PER_BUCKET] entries (AG-W1 snapshot:
     * one hash, one bucket lookup per letter).
     */
    fun affinitiesFor(
        query: String,
        nowMs: Long,
    ): Map<String, Double> {
        if (!saltUsable || nowMs < 0L) return emptyMap()
        val normalized = normalize(query)
        if (normalized.length < MIN_PREFIX_LENGTH) {
            return emptyMap()
        }
        val prefix = normalized.substring(
            0, min(normalized.length, MAX_PREFIX_LENGTH),
        )
        return bucketAffinities(bucketHash(prefix), nowMs)
    }

    /**
     * Immutable bucket-hash -> affinities copy for a
     * search snapshot read off the owning thread. The
     * caller hashes the typed prefix with the same salt
     * (memory only) and looks up one bucket.
     */
    fun exportAffinities(
        nowMs: Long,
    ): Map<String, Map<String, Double>> {
        if (!saltUsable || nowMs < 0L) return emptyMap()
        val result = HashMap<String, Map<String, Double>>()
        for (hash in buckets.keys) {
            val affinities = bucketAffinities(hash, nowMs)
            if (affinities.isNotEmpty()) result[hash] = affinities
        }
        return result
    }

    private fun bucketAffinities(
        hash: String,
        nowMs: Long,
    ): Map<String, Double> {
        val bucket = buckets[hash] ?: return emptyMap()
        val total = bucket.entries.values.sumOf {
            decayed(it, nowMs)
        }
        if (total < MIN_TOTAL_SUPPORT) return emptyMap()
        val result = HashMap<String, Double>()
        for ((target, entry) in bucket.entries) {
            if (!isLearnable(target)) continue
            val count = decayed(entry, nowMs)
            if (count <= 0.0) continue
            result[target] = (count /
                max(MIN_SUPPORT, total + 1.0)).coerceIn(0.0, 1.0)
        }
        return result
    }

    /**
     * Bucket hash for a raw [query], or null below the
     * minimum prefix. Internal: the hash is only ever a
     * map key in memory, never logged or serialized
     * outside the store file itself.
     */
    fun bucketHashFor(query: String): String? {
        if (!saltUsable) return null
        val normalized = normalize(query)
        if (normalized.length < MIN_PREFIX_LENGTH) return null
        return bucketHash(
            normalized.substring(
                0, min(normalized.length, MAX_PREFIX_LENGTH),
            ),
        )
    }

    /** Decayed pick count for a prefix/target (explain/tests). */
    fun decayedCount(
        query: String,
        targetKey: String,
        nowMs: Long,
    ): Double {
        if (!saltUsable || nowMs < 0L) return 0.0
        if (!isLearnable(targetKey)) return 0.0
        val normalized = normalize(query)
        if (normalized.length < MIN_PREFIX_LENGTH) return 0.0
        val prefix = normalized.substring(
            0, min(normalized.length, MAX_PREFIX_LENGTH),
        )
        val entry = buckets[bucketHash(prefix)]
            ?.entries?.get(targetKey) ?: return 0.0
        return decayed(entry, nowMs)
    }

    // -----------------------------------------------------
    // Privacy / lifecycle
    // -----------------------------------------------------

    /**
     * Replace the blocked (hidden + dontLearn) set and prune
     * newly blocked targets from every bucket immediately.
     */
    fun updateBlockedKeys(keys: Set<String>) {
        blocked = keys.toSet()
        pruneUnlearnable()
    }

    /**
     * Prune [keys] (uninstalled / archived) from every
     * bucket without blocking future re-learning. Bare
     * packages prune every profile, as in the graph engine.
     */
    fun prune(keys: Set<String>) {
        if (keys.isEmpty()) return
        val iterator = buckets.entries.iterator()
        while (iterator.hasNext()) {
            val bucket = iterator.next().value
            bucket.entries.keys.removeAll { key ->
                val parsed = AppTargetKey.parse(key)
                parsed == null || parsed.isHiddenBy(keys)
            }
            if (bucket.entries.isEmpty()) iterator.remove()
        }
    }

    fun clear() {
        buckets.clear()
    }

    /** Every target key currently held (prune checks). */
    fun targetKeys(): Set<String> =
        buckets.values.flatMapTo(mutableSetOf()) {
            it.entries.keys
        }

    /**
     * Decay every entry to [nowMs], drop entries under
     * [PRUNE_COUNT] and empty buckets, re-enforce caps.
     * Idempotent at a fixed [nowMs].
     */
    fun compact(nowMs: Long) {
        if (nowMs < 0L) return
        val iterator = buckets.entries.iterator()
        while (iterator.hasNext()) {
            val bucket = iterator.next().value
            val entryIterator = bucket.entries.entries.iterator()
            while (entryIterator.hasNext()) {
                val entry = entryIterator.next().value
                decayEntry(entry, nowMs)
                if (entry.count < PRUNE_COUNT) entryIterator.remove()
            }
            if (bucket.entries.isEmpty()) {
                iterator.remove()
            } else {
                enforceBucketCap(bucket, nowMs)
            }
        }
        enforceBucketLimit()
    }

    private fun pruneUnlearnable() {
        val iterator = buckets.entries.iterator()
        while (iterator.hasNext()) {
            val bucket = iterator.next().value
            bucket.entries.keys.removeAll { !isLearnable(it) }
            if (bucket.entries.isEmpty()) iterator.remove()
        }
    }

    private fun isLearnable(key: String): Boolean {
        val parsed = AppTargetKey.parse(key) ?: return false
        // Canonical form only, as in the graph engine:
        // parse() trims and accepts leading-zero serials
        // (" pkg/cls ", "pkg/cls#u010"), and storing those
        // verbatim would split one app into two targets.
        if (key != parsed.serializedKey()) return false
        return !parsed.isHiddenBy(blocked)
    }

    private fun enforceBucketCap(
        bucket: Bucket,
        nowMs: Long,
        protectedKey: String? = null,
    ) {
        while (bucket.entries.size > MAX_TARGETS_PER_BUCKET) {
            // The just-recorded target is protected: evicting
            // it at count 1 would lock incumbents in forever,
            // since its count would reset on every pick.
            val victim = bucket.entries.entries
                .filter { it.key != protectedKey }
                .minWithOrNull(
                compareBy<Map.Entry<String, Entry>> {
                    decayed(it.value, nowMs)
                }.thenBy { it.value.lastUpdatedMs }
                    .thenByDescending { it.key },
            ) ?: break
            bucket.entries.remove(victim.key)
        }
    }

    private fun enforceBucketLimit() {
        while (buckets.size > MAX_PREFIX_BUCKETS) {
            val victim = buckets.entries.minWithOrNull(
                compareBy<Map.Entry<String, Bucket>> {
                    it.value.lastAccessMs
                }.thenBy { it.key },
            ) ?: break
            buckets.remove(victim.key)
        }
    }

    // -----------------------------------------------------
    // Normalization + hashing
    // -----------------------------------------------------

    /**
     * Query normalization aligned with search: trim,
     * lowercase, collapse whitespace, then the same
     * diacritic fold the fuzzy matcher applies.
     */
    private fun normalize(query: String): String {
        val collapsed = query.trim().lowercase()
            .replace(WHITESPACE, " ")
        return DikcizTextMatcher.fold(collapsed)
    }

    /** Salted HMAC-SHA256 of a prefix, truncated to 64 bits. */
    private fun bucketHash(normalizedPrefix: String): String {
        val mac = Mac.getInstance(HMAC_ALGORITHM)
        mac.init(SecretKeySpec(salt, HMAC_ALGORITHM))
        val digest = mac.doFinal(
            normalizedPrefix.toByteArray(StandardCharsets.UTF_8),
        )
        val builder = StringBuilder(HASH_HEX_LENGTH)
        for (i in 0 until HASH_BYTES) {
            val byte = digest[i].toInt() and 0xFF
            builder.append(HEX[byte shr 4]).append(HEX[byte and 0xF])
        }
        return builder.toString()
    }

    // -----------------------------------------------------
    // Decay
    // -----------------------------------------------------

    private fun decayFactor(lastUpdatedMs: Long, nowMs: Long): Double {
        val elapsed = nowMs - lastUpdatedMs
        if (elapsed <= 0L) return 1.0
        return 0.5.pow(elapsed.toDouble() / HALF_LIFE_MS.toDouble())
    }

    private fun decayed(entry: Entry, nowMs: Long): Double =
        entry.count * decayFactor(entry.lastUpdatedMs, nowMs)

    private fun decayEntry(entry: Entry, nowMs: Long) {
        val factor = decayFactor(entry.lastUpdatedMs, nowMs)
        if (factor < 1.0) {
            entry.count *= factor
            entry.lastUpdatedMs = nowMs
        }
    }

    // -----------------------------------------------------
    // Serialization (compact JSON, zero query plaintext)
    // -----------------------------------------------------

    /**
     * Serialize after compacting at [nowMs]. Format v1:
     * `{"v":1,"t":<epochHour>,"k":[targetKeys...],
     * "b":[[hashHex,accessAgeHours,
     * [[targetIdx,countMilli,ageHours],...]],...]}`
     * sorted by hash, then target index. Contains bucket
     * hashes and target keys only: no query text, no salt.
     * Strictly under [MAX_SERIALIZED_BYTES] UTF-8 bytes,
     * evicting least-recently-used buckets as a backstop.
     * Negative time is a caller bug: it returns the empty
     * format (loadable, within the bound) without mutating
     * state, rather than emitting a negative `t` the parser
     * would reject.
     */
    fun serialize(nowMs: Long): String {
        if (nowMs < 0L) return EMPTY_SERIALIZED
        compact(nowMs)
        var text = render(nowMs)
        while (text.toByteArray(StandardCharsets.UTF_8).size >=
            MAX_SERIALIZED_BYTES && buckets.isNotEmpty()
        ) {
            val victim = buckets.entries.minWithOrNull(
                compareBy<Map.Entry<String, Bucket>> {
                    it.value.lastAccessMs
                }.thenBy { it.key },
            ) ?: break
            buckets.remove(victim.key)
            text = render(nowMs)
        }
        return text
    }

    private fun render(nowMs: Long): String {
        val keys = buckets.values
            .flatMap { it.entries.keys }
            .toSortedSet()
            .toList()
        val index = keys.withIndex().associate { it.value to it.index }
        val epochHour = nowMs / HOUR_MS
        val builder = StringBuilder()
        builder.append("{\"v\":1,\"t\":").append(epochHour)
        builder.append(",\"k\":[")
        keys.forEachIndexed { i, key ->
            if (i > 0) builder.append(',')
            builder.append('"').append(key).append('"')
        }
        builder.append("],\"b\":[")
        val bucketRows = buckets.entries.sortedBy { it.key }
            .map { (hash, bucket) ->
                val accessAge = max(
                    0L, epochHour - bucket.lastAccessMs / HOUR_MS,
                )
                val entryRows = bucket.entries.entries
                    .sortedBy { index[it.key] }
                    .joinToString(",") { (target, entry) ->
                        val age = max(
                            0L,
                            epochHour - entry.lastUpdatedMs / HOUR_MS,
                        )
                        "[${index[target]}," +
                            "${(entry.count * MILLI).roundToLong()}," +
                            "$age]"
                    }
                "[\"$hash\",$accessAge,[$entryRows]]"
            }
        builder.append(bucketRows.joinToString(","))
        builder.append("]}")
        return builder.toString()
    }

    companion object {
        /** Count half-life: 21 days. */
        const val HALF_LIFE_MS: Long =
            21L * 24L * 60L * 60L * 1000L

        const val MIN_PREFIX_LENGTH: Int = 2
        const val MAX_PREFIX_LENGTH: Int = 12
        const val MAX_PREFIX_BUCKETS: Int = 256
        const val MAX_TARGETS_PER_BUCKET: Int = 3
        const val MAX_COUNT: Double = 64.0
        const val PRUNE_COUNT: Double = 0.05

        /** Laplace support floor, mirroring the graph engine. */
        const val MIN_SUPPORT: Double = 2.5

        /**
         * Cold-start gate: decayed picks needed per bucket
         * (FRECENT minSupport 1.5: one pick stays at zero,
         * two picks inside ~9 days unlock).
         */
        const val MIN_TOTAL_SUPPORT: Double = 1.5

        const val MIN_SALT_BYTES: Int = 16
        const val MAX_SERIALIZED_BYTES: Int = 48 * 1024

        private const val HMAC_ALGORITHM = "HmacSHA256"
        private const val HASH_BYTES = 8
        private const val HASH_HEX_LENGTH = HASH_BYTES * 2
        private const val HEX = "0123456789abcdef"
        private const val HOUR_MS: Long = 60L * 60L * 1000L
        private const val MILLI: Double = 1000.0
        private const val MAX_AGE_HOURS: Long = 24L * 366L
        private const val EMPTY_SERIALIZED =
            "{\"v\":1,\"t\":0,\"k\":[],\"b\":[]}"

        /**
         * How far a file's `t` may sit ahead of the load
         * clock, as in the graph engine: beyond this the
         * file is corrupt (or the clock moved backwards)
         * and future-dated counts would never decay.
         */
        private const val MAX_CLOCK_SKEW_HOURS: Long = 48L
        private val WHITESPACE = Regex("\\s+")

        /**
         * Load a serialized store under [salt] as of
         * [nowMs]. Any corruption yields an empty store
         * (fail-closed, never throws, never partially
         * trusts the file), including a `t` beyond
         * [nowMs] + clock skew or negative [nowMs]; the
         * `t` bound also keeps `epochHour * HOUR_MS` from
         * overflowing. A different salt than the one that
         * wrote the file loads structurally but matches no
         * future prefix: affinity reads `0.0` until
         * re-learned.
         */
        fun fromSerialized(
            salt: ByteArray,
            text: String,
            nowMs: Long,
            blockedKeys: Set<String> = emptySet(),
        ): DikcizQueryPriorStore {
            val empty = DikcizQueryPriorStore(salt, blockedKeys)
            if (nowMs < 0L) return empty
            val parsed = QueryJsonParser(text).parse() ?: return empty
            val (epochHour, keys, bucketRows) = parsed
            if (epochHour > Long.MAX_VALUE / HOUR_MS ||
                epochHour > nowMs / HOUR_MS + MAX_CLOCK_SKEW_HOURS
            ) {
                return empty
            }
            if (keys.toSet().size != keys.size) return empty
            if (bucketRows.size > MAX_PREFIX_BUCKETS) return empty
            // Every dictionary key must be learnable, even
            // an unreferenced one, as in the graph engine:
            // a blocked/malformed/non-canonical key anywhere
            // rejects the whole file.
            if (keys.any { !empty.isLearnable(it) }) return empty
            val baseMs = epochHour * HOUR_MS
            if (baseMs < 0L) return empty
            val store = DikcizQueryPriorStore(salt, blockedKeys)
            val seenHashes = mutableSetOf<String>()
            for (row in bucketRows) {
                if (!seenHashes.add(row.hash)) return empty
                if (row.accessAgeHours < 0L ||
                    row.accessAgeHours > MAX_AGE_HOURS ||
                    row.entries.isEmpty() ||
                    row.entries.size > MAX_TARGETS_PER_BUCKET
                ) {
                    return empty
                }
                val bucket = Bucket(
                    max(0L, baseMs - row.accessAgeHours * HOUR_MS),
                )
                val seenTargets = mutableSetOf<Int>()
                for (entryRow in row.entries) {
                    val (targetIdx, countMilli, age) = entryRow
                    if (targetIdx !in keys.indices ||
                        !seenTargets.add(targetIdx) ||
                        countMilli <= 0L ||
                        countMilli > (MAX_COUNT * MILLI).toLong() ||
                        age < 0L || age > MAX_AGE_HOURS
                    ) {
                        return empty
                    }
                    val target = keys[targetIdx]
                    if (!store.isLearnable(target)) return empty
                    bucket.entries[target] = Entry(
                        countMilli / MILLI,
                        max(0L, baseMs - age * HOUR_MS),
                    )
                }
                store.buckets[row.hash] = bucket
            }
            return store
        }

        /**
         * Prune [keys] from serialized memory without the
         * device key (review A-5: hidden/archived removal
         * must reach the file even when the store is not
         * loaded — Safe Mode, key unavailable). Bucket
         * hashes are preserved verbatim; the salt only
         * hashes new prefixes, so a dummy salt round-trips
         * existing buckets exactly. Null when no doomed
         * key is present. A file that does not parse but
         * names a doomed key is replaced with empty
         * memory rather than kept.
         */
        fun pruneSerialized(
            text: String,
            keys: Set<String>,
            nowMs: Long,
        ): String? {
            if (keys.isEmpty()) return null
            val store = fromSerialized(
                ByteArray(MIN_SALT_BYTES), text, nowMs,
                emptySet(),
            )
            val hadDoomed = store.targetKeys().any { key ->
                AppTargetKey.parse(key)?.isHiddenBy(keys) == true
            }
            if (!hadDoomed) {
                return if (keys.any { text.contains(it) }) {
                    EMPTY_SERIALIZED
                } else {
                    null
                }
            }
            store.prune(keys)
            return store.serialize(nowMs)
        }
    }

    /** Strict parser for the v1 format; null on any deviation. */
    private class QueryJsonParser(private val text: String) {
        private var pos = 0

        data class EntryRow(
            val targetIdx: Int,
            val countMilli: Long,
            val ageHours: Long,
        )

        data class BucketRow(
            val hash: String,
            val accessAgeHours: Long,
            val entries: List<EntryRow>,
        )

        fun parse(): Triple<Long, List<String>, List<BucketRow>>? {
            if (text.length > MAX_SERIALIZED_BYTES) return null
            if (!expect("{\"v\":1,\"t\":")) return null
            val epochHour = parseLong() ?: return null
            if (epochHour < 0L) return null
            if (!expect(",\"k\":[")) return null
            val keys = mutableListOf<String>()
            if (!consume(']')) {
                while (true) {
                    keys += parseQuoted() ?: return null
                    if (keys.size >
                        MAX_PREFIX_BUCKETS * MAX_TARGETS_PER_BUCKET
                    ) {
                        return null
                    }
                    if (consume(']')) break
                    if (!consume(',')) return null
                }
            }
            if (!expect(",\"b\":[")) return null
            val rows = mutableListOf<BucketRow>()
            if (!consume(']')) {
                while (true) {
                    rows += parseBucket() ?: return null
                    if (rows.size > MAX_PREFIX_BUCKETS) return null
                    if (consume(']')) break
                    if (!consume(',')) return null
                }
            }
            if (!expect("}")) return null
            if (pos != text.length) return null
            return Triple(epochHour, keys, rows)
        }

        private fun parseBucket(): BucketRow? {
            if (!consume('[')) return null
            val hash = parseQuoted() ?: return null
            if (hash.length != HASH_HEX_LENGTH ||
                !hash.all { it in HEX }
            ) {
                return null
            }
            if (!consume(',')) return null
            val accessAge = parseLong() ?: return null
            if (!expect(",[")) return null
            val entries = mutableListOf<EntryRow>()
            if (!consume(']')) {
                while (true) {
                    entries += parseEntry() ?: return null
                    if (entries.size > MAX_TARGETS_PER_BUCKET) {
                        return null
                    }
                    if (consume(']')) break
                    if (!consume(',')) return null
                }
            }
            if (!consume(']')) return null
            return BucketRow(hash, accessAge, entries)
        }

        private fun parseEntry(): EntryRow? {
            if (!consume('[')) return null
            val targetIdx = parseLong() ?: return null
            if (!consume(',')) return null
            val countMilli = parseLong() ?: return null
            if (!consume(',')) return null
            val age = parseLong() ?: return null
            if (!consume(']')) return null
            if (targetIdx < 0L || targetIdx > Int.MAX_VALUE) {
                return null
            }
            return EntryRow(targetIdx.toInt(), countMilli, age)
        }

        private fun parseQuoted(): String? {
            if (!consume('"')) return null
            val start = pos
            while (pos < text.length && text[pos] != '"') {
                val c = text[pos]
                if (c == '\\' || c < ' ') return null
                pos++
            }
            if (pos >= text.length) return null
            val value = text.substring(start, pos)
            pos++
            return value
        }

        private fun parseLong(): Long? {
            val start = pos
            if (pos < text.length && text[pos] == '-') pos++
            var digits = 0
            while (pos < text.length && text[pos].isDigit()) {
                pos++
                digits++
            }
            if (digits == 0 || digits > 18) return null
            return text.substring(start, pos).toLongOrNull()
        }

        private fun expect(literal: String): Boolean {
            if (!text.startsWith(literal, pos)) return false
            pos += literal.length
            return true
        }

        private fun consume(c: Char): Boolean {
            if (pos >= text.length || text[pos] != c) return false
            pos++
            return true
        }
    }
}
