package org.fossify.home.dikciz.eval

import java.util.Locale
import kotlin.math.abs

/**
 * Cat H deterministic synthetic typo generalization (expansion
 * spec section 1, P5a-F1 W-6 upgrade): 200 H-dev (seed 71001) +
 * 200 H-heldout (seed 72002), 50 per pattern bucket per split
 * (+/-4.9% CI at 200 held-out), sampled from disjoint
 * even/odd target partitions of eligible core-124 apps so tuning
 * on H-dev spellings cannot memorize H-heldout spellings.
 * Collision hygiene: no non-target app has an exact or 0-edit
 * prefix match to a generated query (discard + advance PRNG).
 * Pure Kotlin, Locale.ROOT, zero runtime randomness.
 */
internal object DikcizSearchSynthGenerator {

    const val BUCKETS = 4
    const val PER_BUCKET = 50

    private val ROWS = listOf(
        "1234567890" to 0.0,
        "qwertyuiop" to 0.5,
        "asdfghjkl" to 0.75,
        "zxcvbnm" to 1.25,
    )

    /** QWERTY neighbours (letters only), sorted for determinism. */
    internal val neighbours: Map<Char, List<Char>> = run {
        val coords = mutableMapOf<Char, Pair<Double, Int>>()
        ROWS.forEachIndexed { row, (keys, offset) ->
            keys.forEachIndexed { index, key ->
                coords[key] = (index + offset) to row
            }
        }
        coords.keys.filter { it.isLetter() }.associateWith { key ->
            val (x, row) = coords.getValue(key)
            coords.entries
                .filter { (other, pos) ->
                    other != key && other.isLetter() &&
                        abs(pos.first - x) <= 1.01 &&
                        abs(pos.second - row) <= 1
                }
                .map { it.key }
                .sorted()
        }
    }

    /** Eligible targets: letters/spaces only, >= 5 letters. */
    fun eligibleTargets(
        core124: List<EvalCandidate>,
    ): List<EvalCandidate> = core124
        .filter { app ->
            app.label.all { it.isLetter() || it == ' ' } &&
                lettersOf(app).length >= 5
        }
        .sortedBy { it.packageName }

    fun lettersOf(app: EvalCandidate): String = app.label
        .lowercase(Locale.ROOT)
        .filter { it.isLetter() }

    /**
     * Generate one split. [heldOut] selects the odd partition;
     * dev selects even. Case ids are opaque (no query embedded)
     * so held-out ids can appear in aggregate reports safely.
     */
    fun generate(
        core124: List<EvalCandidate>,
        seed: Long,
        heldOut: Boolean,
    ): List<EvalCase> {
        val eligible = eligibleTargets(core124)
        val partition = eligible.filterIndexed { index, _ ->
            (index % 2 == 1) == heldOut
        }
        check(partition.isNotEmpty()) { "empty synth partition" }
        val prng = EvalPrng(seed)
        val splitName = if (heldOut) "heldout" else "dev"
        val cases = mutableListOf<EvalCase>()
        val seenQueries = mutableSetOf<String>()
        for (bucket in 0 until BUCKETS) {
            var made = 0
            var guard = 0
            while (made < PER_BUCKET) {
                guard++
                check(guard < 100000) {
                    "synth generation did not converge bucket $bucket"
                }
                val target = partition[prng.nextInt(partition.size)]
                val query = mutate(
                    lettersOf(target),
                    bucket,
                    prng,
                ) ?: continue
                if (!collisionFree(query, target, core124)) continue
                // Effective-N guard: no duplicate query in a split
                // (no-op at seeds 71001/72002 x 200, verified).
                if (!seenQueries.add(query)) continue
                made++
                cases.add(
                    EvalCase(
                        id = "synth-$splitName-b$bucket-" +
                            made.toString().padStart(2, '0'),
                        kind = "ranking",
                        category = if (heldOut) {
                            "synthetic-typo-heldout"
                        } else {
                            "synthetic-typo"
                        },
                        query = query,
                        poolRef = "core-124",
                        targetPackage = target.packageName,
                        desired = EvalDesired(
                            top1 = target.packageName,
                        ),
                        baselineStatus = "SNAPSHOT",
                        baselineReason = "generated Cat H; baseline " +
                            "locked in search-eval-baseline-v1.json",
                        targetAdd = "P5b-Add5",
                        gateClass = "P5B_GATE",
                        jsParityRequired = false,
                    ),
                )
            }
        }
        return cases
    }

    internal fun collisionFree(
        query: String,
        target: EvalCandidate,
        pool: List<EvalCandidate>,
    ): Boolean {
        if (query.length < 3) return false
        if (query == lettersOf(target)) return false
        return pool.none { app ->
            app.packageName != target.packageName &&
                (app.label.lowercase(Locale.ROOT) == query ||
                    app.label.lowercase(Locale.ROOT)
                        .startsWith(query))
        }
    }

    private fun window(
        letters: String,
        minLen: Int,
        maxLen: Int,
        prng: EvalPrng,
    ): String {
        val len = minLen + prng.nextInt(maxLen - minLen + 1)
        val capped = minOf(len, letters.length)
        val start = prng.nextInt(letters.length - capped + 1)
        return letters.substring(start, start + capped)
    }

    private fun substitute(
        text: String,
        positions: Int,
        prng: EvalPrng,
    ): String? {
        val chars = text.toCharArray()
        val order = chars.indices.shuffled(prng)
        var done = 0
        for (pos in order) {
            if (done >= positions) break
            val options = neighbours[chars[pos]] ?: continue
            if (options.isEmpty()) continue
            chars[pos] = options[prng.nextInt(options.size)]
            done++
        }
        if (done < positions) return null
        val out = String(chars)
        return if (out == text) null else out
    }

    private fun mutate(
        letters: String,
        bucket: Int,
        prng: EvalPrng,
    ): String? = when (bucket) {
        // len-3/4 prefix window, double adjacent substitution
        0 -> {
            val len = 3 + prng.nextInt(2)
            substitute(letters.substring(0, len), 2, prng)
        }
        // len-4..6 window (prefix/mid/suffix), 1-2 substitutions
        1 -> substitute(
            window(letters, 4, 6, prng),
            1 + prng.nextInt(2),
            prng,
        )
        // transposition + substitution
        2 -> {
            val base = window(letters, 4, 6, prng)
            val at = prng.nextInt(base.length - 1)
            val swapped = base.substring(0, at) + base[at + 1] +
                base[at] + base.substring(at + 2)
            if (swapped == base) {
                null
            } else {
                substitute(swapped, 1, prng)
            }
        }
        // fat-finger insertion / duplication
        else -> {
            val base = window(letters, 4, 6, prng)
            val at = prng.nextInt(base.length)
            if (prng.nextInt(2) == 0) {
                base.substring(0, at) + base[at] +
                    base.substring(at)
            } else {
                val options = neighbours[base[at]]
                if (options.isNullOrEmpty()) {
                    null
                } else {
                    base.substring(0, at) +
                        options[prng.nextInt(options.size)] +
                        base.substring(at)
                }
            }
        }
    }

    /** Deterministic shuffle driven by [EvalPrng] (no Random). */
    private fun IntRange.shuffled(prng: EvalPrng): List<Int> {
        val list = toMutableList()
        for (i in list.lastIndex downTo 1) {
            val j = prng.nextInt(i + 1)
            val tmp = list[i]
            list[i] = list[j]
            list[j] = tmp
        }
        return list
    }
}
