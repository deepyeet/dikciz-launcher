package org.fossify.home.dikciz

/**
 * fzf-style fuzzy matching for app search (drawer, app catalogue,
 * search-provider apps).
 *
 * Design: a query matches when it is a subsequence of the target;
 * the score is the best alignment found by dynamic programming
 * (fzf's v2 algorithm shape, simplified to one pass with the same
 * constants), so consecutive runs, word boundaries, camelCase
 * humps and start-of-string matches outrank scattered matches and
 * every skipped character costs a gap penalty. Whitespace splits
 * the query into terms that must each match (fzf's AND), scored
 * independently and summed.
 *
 * Smart case, per term: an all-lowercase term matches
 * case-insensitively; any uppercase letter makes that term
 * case-sensitive, so `gem` finds Gemini but `GEM` does not.
 *
 * Pure and allocation-light: targets are app labels and package
 * names, queries are typed text, so the O(query * target) table is
 * a few hundred cells at most.
 */
internal object DikcizFuzzySearch {
    // fzf's scoring constants (algo.go): a matched character is
    // worth 16, opening a gap costs 3 and extending it 1 per
    // character, and bonuses reward matches a human would pick.
    const val SCORE_MATCH = 16
    const val SCORE_GAP_START = -3
    const val SCORE_GAP_EXTENSION = -1
    const val BONUS_BOUNDARY_WHITE = 10
    const val BONUS_BOUNDARY_DELIMITER = 9
    const val BONUS_NON_WORD = 8
    const val BONUS_CAMEL_CASE = 7
    const val BONUS_CONSECUTIVE = 4
    const val BONUS_FIRST_CHAR_MULTIPLIER = 2

    /**
     * An exact label match beats every prefix match regardless of
     * frecency: typing the whole name is the strongest signal
     * there is. Two matched characters' worth.
     */
    const val BONUS_EXACT = 2 * SCORE_MATCH

    /**
     * Package-name matches are a fallback for when the label does
     * not match well, so they carry a fixed handicap against the
     * label score instead of competing on equal terms.
     */
    const val PACKAGE_PENALTY = 24

    private const val NO_MATCH = Int.MIN_VALUE / 2

    // Compiled once: score() runs per label/package per
    // keystroke, so terms() must not recompile this per call.
    private val WHITESPACE = Regex("\\s+")

    /** True when [query] fuzzy-matches any of [values]. */
    fun matches(query: String, vararg values: String): Boolean {
        val terms = terms(query)
        if (terms.isEmpty()) return true
        return values.any { value -> scoreTerms(terms, value) != null }
    }

    /**
     * Score of [query] against one [target], or null when the
     * query is not a subsequence of it. An empty query scores 0
     * (callers keep their empty-query ordering untouched).
     */
    fun score(query: String, target: String): Int? {
        val terms = terms(query)
        if (terms.isEmpty()) return 0
        // Tranche D: transliteration/pinyin/typo fallback only
        // when the direct subsequence match fails, at a handicap
        // so it never outranks a real match.
        return scoreTerms(terms, target)
            ?: DikcizTextMatcher.fallbackScore(query, target)
    }

    /** Direct subsequence score with no fallback (matcher use). */
    fun directScore(query: String, target: String): Int? {
        val terms = terms(query)
        if (terms.isEmpty()) return 0
        return scoreTerms(terms, target)
    }

    /**
     * App ranking score: the label score (plus the exact-match
     * bonus), or the package score handicapped by
     * [PACKAGE_PENALTY] when only the package matches well.
     * Null when neither matches.
     */
    fun appScore(query: String, label: String, packageName: String): Int? =
        PreparedQuery(query).appScore(label, packageName)

    /**
     * One query prepared for scoring many targets: the term
     * split is done once, and the folded query the
     * transliteration/typo fallback needs is folded lazily on
     * the first direct-match miss and then reused, instead of
     * re-splitting and re-folding per label/package. Scores are
     * exactly [score]/[appScore] on the same inputs.
     */
    internal class PreparedQuery(query: String) {
        private val trimmedQuery = query.trim()
        private val queryTerms = terms(trimmedQuery)

        // Terms of the folded query for the fallback, computed
        // at most once and only when a direct match misses.
        // Null when the folded query is empty (fallback cannot
        // match, mirroring fallbackScore's early return); an
        // empty list is the distinct folded-but-termless case.
        private val foldedTerms: List<String>? by lazy {
            val foldedQuery = DikcizTextMatcher.fold(
                trimmedQuery.lowercase(),
            )
            if (foldedQuery.isEmpty()) null else terms(foldedQuery)
        }

        /** [DikcizFuzzySearch.score] against one [target]. */
        fun score(target: String): Int? {
            if (queryTerms.isEmpty()) return 0
            return scoreTerms(queryTerms, target) ?: foldedTerms?.let {
                DikcizTextMatcher.fallbackScorePrepared(it, target)
            }
        }

        /** [DikcizFuzzySearch.appScore] for one app. */
        fun appScore(label: String, packageName: String): Int? {
            val labelScore = score(label)?.let { value ->
                if (label.equals(trimmedQuery, ignoreCase = true)) {
                    value + BONUS_EXACT
                } else {
                    value
                }
            }
            val packageScore = score(packageName)
                ?.minus(PACKAGE_PENALTY)
            return when {
                labelScore == null -> packageScore
                packageScore == null -> labelScore
                else -> maxOf(labelScore, packageScore)
            }
        }
    }

    internal fun terms(query: String): List<String> =
        query.trim().split(WHITESPACE).filter { it.isNotEmpty() }

    internal fun scoreTerms(terms: List<String>, target: String): Int? {
        var total = 0
        for (term in terms) {
            total += scoreTerm(term, target) ?: return null
        }
        return total
    }

    /**
     * Best alignment of one term. `matched[i][j]` is the score
     * when term[i] matches target[j]; `best[i][j]` is the best
     * score for term[..i] inside target[..j], carrying the gap
     * penalty for skipped target characters. The result is the
     * best final-character match anywhere, so unmatched trailing
     * characters are free (fzf breaks those ties by length; here
     * frecency and label order do).
     */
    private fun scoreTerm(term: String, target: String): Int? {
        val caseSensitive = term.any { it.isUpperCase() }
        val queryLength = term.length
        val targetLength = target.length
        if (queryLength > targetLength) return null
        val bonuses = IntArray(targetLength) { boundaryBonus(target, it) }
        var previousBest = IntArray(targetLength) { NO_MATCH }
        var previousMatched = IntArray(targetLength) { NO_MATCH }
        for (i in 0 until queryLength) {
            val matched = IntArray(targetLength) { NO_MATCH }
            val best = IntArray(targetLength) { NO_MATCH }
            for (j in 0 until targetLength) {
                if (charactersMatch(term[i], target[j], caseSensitive)) {
                    matched[j] = when {
                        i == 0 -> leadingGapPenalty(j) + SCORE_MATCH +
                            bonuses[j] * BONUS_FIRST_CHAR_MULTIPLIER
                        j == 0 -> NO_MATCH
                        else -> {
                            val consecutive = previousMatched[j - 1] +
                                SCORE_MATCH + maxOf(bonuses[j], BONUS_CONSECUTIVE)
                            val afterGap = previousBest[j - 1] +
                                SCORE_GAP_START + SCORE_MATCH + bonuses[j]
                            maxOf(consecutive, afterGap)
                        }
                    }
                }
                val skipped = if (j == 0) {
                    NO_MATCH
                } else {
                    best[j - 1] + SCORE_GAP_EXTENSION
                }
                best[j] = maxOf(matched[j], skipped)
            }
            previousMatched = matched
            previousBest = best
        }
        val result = previousMatched.max()
        // Impossible alignments carry NO_MATCH plus a few bonuses;
        // real scores are bounded by the string lengths.
        return if (result < NO_MATCH / 2) null else result
    }

    private fun leadingGapPenalty(skipped: Int): Int =
        if (skipped == 0) {
            0
        } else {
            SCORE_GAP_START + (skipped - 1) * SCORE_GAP_EXTENSION
        }

    private fun charactersMatch(
        query: Char,
        target: Char,
        caseSensitive: Boolean,
    ): Boolean = if (caseSensitive) {
        query == target
    } else {
        query.lowercaseChar() == target.lowercaseChar()
    }

    /**
     * Bonus for matching at [index]: start of string and after
     * whitespace are word boundaries, after a delimiter (the dots
     * in a package name) nearly so, after other non-word
     * characters less, and a camelCase hump or letter-to-digit
     * transition is a boundary inside a word.
     */
    private fun boundaryBonus(target: String, index: Int): Int {
        if (index == 0) return BONUS_BOUNDARY_WHITE
        val previous = target[index - 1]
        val current = target[index]
        return when {
            previous.isWhitespace() -> BONUS_BOUNDARY_WHITE
            previous in "/,:;" -> BONUS_BOUNDARY_DELIMITER
            !previous.isLetterOrDigit() -> BONUS_NON_WORD
            (previous.isLowerCase() && current.isUpperCase()) ||
                (!previous.isDigit() && current.isDigit()) ->
                BONUS_CAMEL_CASE
            else -> 0
        }
    }
}
