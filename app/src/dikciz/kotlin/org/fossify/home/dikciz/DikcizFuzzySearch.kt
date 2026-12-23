package org.fossify.home.dikciz

/**
 * Which channel produced a text score, for explainability.
 * See [DikcizFuzzySearch.explainApp].
 */
internal enum class DikcizMatchChannel {
    NONE,
    LABEL_EXACT,
    LABEL_SEQUENCE,
    LABEL_INITIALISM,
    LABEL_WINDOW,
    LABEL_TRANSLITERATED,
    LABEL_WHOLE_WORD_FALLBACK,
    PACKAGE_SEQUENCE,
    EXTRA_TEXT,
    OWNER_ALIAS,

    /** Static catalog alias (Tier 2.5, integer tier 3). */
    CATALOG_ALIAS,
}

/**
 * Text-score components. Conservation identity, every channel:
 * `baseMatchScore - editPenalty + caseAdjustment + exactBonus -
 * sourcePenalty == textScore`. Flat-score channels (whole-word
 * fallback, owner alias) set `baseMatchScore = textScore` and
 * every other component to 0.
 */
internal data class DikcizTextScoreComponents(
    /** Exact-equivalent match + boundary/consecutive score. */
    val baseMatchScore: Int,
    /** Total edits consumed across query terms. */
    val editCount: Int,
    /** Positive points deducted for edits. */
    val editPenalty: Int,
    /** Soft smart-case delta (+3 multi-upper hit, -3 mismatch). */
    val caseAdjustment: Int,
    /** +32 exact full-label match, else 0. */
    val exactBonus: Int,
    /** 0 label, 8 transliteration, 16 extraText, 24 package. */
    val sourcePenalty: Int,
) {
    val textScore: Int
        get() = baseMatchScore - editPenalty + caseAdjustment +
            exactBonus - sourcePenalty
}

/** Ranking-side components of a breakdown (tier + bounded priors). */
internal data class DikcizRankingComponents(
    val tier: Int,
    /** 0..8, Tier 2/2.5 only, computed on raw frecency. */
    val frecencyBonus: Int,
    /** 0..7, Tier 2/2.5 only, computed on clamped context. */
    val contextBonus: Int,
    /** 2-slope saturated prior, always `<= 12 < 14`. */
    val priorBonus: Int,
    val pinIndex: Int?,
    /** Raw frecency * clamped context multiplier. */
    val effectiveFrecency: Double,
    /** 0..6 app-graph sub-score (Add 3 input, default 0). */
    val graphBonus: Int = 0,
    /** 0..5 per-query learning sub-score (default 0). */
    val queryBonus: Int = 0,
    /** 0..4 new-install sub-score (Add 4). */
    val newInstallBonus: Int = 0,
    /** Unsaturated sum of the five sub-scores, 0..30. */
    val rawPriorSum: Int = frecencyBonus + contextBonus,
) {
    /** Diagnostic tier label (`TIER_2_5` for catalog aliases). */
    val tierLabel: String
        get() = if (tier == TIER_CATALOG_ALIAS) {
            "TIER_2_5"
        } else {
            "TIER_$tier"
        }

    companion object {
        const val TIER_CATALOG_ALIAS = 3
    }
}

/**
 * Diagnostic score breakdown. Invariant:
 * `text.textScore + ranking.priorBonus == effectiveSearchScore`.
 * [DikcizFuzzySearch.explainApp] knows no frecency/pin/context,
 * so its ranking priors are 0; the frecency layer fills them in.
 */
internal data class DikcizSearchScoreBreakdown(
    val matched: Boolean,
    val channel: DikcizMatchChannel,
    val text: DikcizTextScoreComponents,
    val ranking: DikcizRankingComponents,
    val effectiveSearchScore: Int,
    /**
     * The static catalog term that matched, when
     * [channel] is [DikcizMatchChannel.CATALOG_ALIAS].
     * Catalog terms are public constants; the raw user
     * query is never recorded here.
     */
    val matchedAliasTerm: String? = null,
) {
    /** Human explainability line, or null when not an alias hit. */
    fun aliasWhyLabel(): String? =
        matchedAliasTerm?.let { "Matched alias '$it'" }
}

/**
 * Unified keyboard-aware app search scoring (drawer, categorized
 * widget, universal search, MCP catalogue all rank through here).
 *
 * Three channels per term, best wins:
 * - A. Sequence alignment DP (fzf-v2 shape): exact subsequence
 *   scoring plus a bounded edit budget spent on keyboard-proximate
 *   substitutions ([DikcizKeyboardDistance], physical QWERTY
 *   distance, never alphabet distance), adjacent transpositions,
 *   duplicated keystrokes, and lookahead-gated fat-finger extra
 *   keystrokes. Package names get no edit budget.
 * - B. Contiguous segment-initialism matching (`AGV` ->
 *   AdGuard VPN), same edit budget shape at initial granularity.
 * - B2. Contiguous-window alignment (`fen`/`fenim` -> Gemini):
 *   a strictly contiguous intra-word window of exactly term
 *   length, zero gaps/insertions/deletions, firing only on
 *   >= 2 tight-radius keyboard substitutions (plus at most
 *   one adjacent transposition). Collapsing the subsequence
 *   search space to n-m+1 windows is what makes a multi-edit
 *   budget safe here where raising the sequence budget is
 *   not. Label/text targets only, never package names.
 * - C. Diacritic folding / CJK pinyin transliteration at a
 *   handicap, then an unweighted whole-word typo fallback at a
 *   flat low score ([DikcizTextMatcher]).
 *
 * Case is soft: matching always case-folds; a single leading
 * uppercase (mobile auto-capitalization) is neutral, while
 * multi-uppercase acronym intent earns +3 per uppercase hit and
 * -3 per uppercase-to-lowercase alignment. Weak scattered
 * matches are rejected by a per-term minimum score floor, so a
 * package subsequence can no longer bury a 1-edit label match.
 *
 * Whitespace splits the query into up to [MAX_QUERY_TERMS] terms
 * (each truncated to [MAX_QUERY_TERM_LENGTH] chars) that must
 * each match, in any order, scored independently and summed.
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

    /**
     * Package matches for terms of 4+ chars must clear the
     * minimum score by this margin: a scattered reverse-DNS
     * subsequence (`plok` in `net.superblock.pushover`, 26 vs
     * floor 24) is not evidence the user meant that app.
     * Short terms keep the plain floor (`gmn` still reaches
     * the `gemini` package segment at 23 vs floor 20).
     */
    const val PACKAGE_GATE_MARGIN = 4

    /** Handicap for owner tags/notes (extraText) matches. */
    const val EXTRA_TEXT_PENALTY = 16

    /** Paste-bomb bounds: terms and term length per query. */
    const val MAX_QUERY_TERMS = 8
    const val MAX_QUERY_TERM_LENGTH = 32

    /** Owner notes are capped before scoring (DP bound). */
    const val MAX_EXTRA_TEXT_LENGTH = 256

    /** Per consecutive segment initial after the first. */
    const val BONUS_INITIALISM_STEP = 3

    /** Floor on the leading-gap penalty (deep prefixes). */
    const val LEADING_GAP_CAP = -9

    /** Window channel: mid-word window start handicap. */
    const val WINDOW_MIDWORD_PENALTY = 2

    /** Window channel: bounded word-coverage tail penalty. */
    const val WINDOW_MAX_TAIL_PENALTY = 2

    /** Gap-substitution radius cap (see scoreSequence). */
    const val GAP_SUB_MAX_DIST_X100 = 115

    /** Catalog alias exact-phrase bonus (inside Tier 2.5). */
    const val ALIAS_EXACT_BONUS = 32

    /** Catalog alias prefix-phrase bonus (inside Tier 2.5). */
    const val ALIAS_PREFIX_BONUS = 12

    /**
     * Strong/weak Tier 2 split against Tier 2.5: literal
     * fuzzy at or above this score always outranks catalog
     * aliases; below it, catalog aliases rank first. Window
     * (anchored near-substring) matches are strong from the
     * lower bound. See PreparedQuery.isStrongLiteral.
     */
    const val STRONG_LITERAL_MIN_SCORE = 64
    const val WINDOW_STRONG_MIN_SCORE = 52

    const val TRANSPOSITION_PENALTY = 10
    const val DUPLICATION_PENALTY = 6
    const val ADJACENT_INSERTION_PENALTY = 12

    /** Soft smart-case: multi-uppercase hit / mismatch delta. */
    const val CASE_UPPER_BONUS = 3
    const val CASE_MISMATCH_PENALTY = 3

    private const val NO_MATCH = Int.MIN_VALUE / 2

    // Winning channel of one term, for the deferred detail.
    private const val TERM_SEQUENCE = 0
    private const val TERM_INITIALISM = 1
    private const val TERM_WINDOW = 2

    // Prefix reachability: one slot per edit layer (0..2).
    private const val REACH_LAYERS = 3

    // Compiled once: terms() runs per keystroke.
    private val WHITESPACE = Regex("\\s+")

    /** Minimum valid score for a single term of [termLength]. */
    fun minTermScore(termLength: Int): Int = when (termLength) {
        0 -> 0
        1 -> 6
        2 -> 14
        3 -> 20
        4 -> 24
        else -> 28
    }

    /**
     * Label/text match: true iff [score] is non-null for at
     * least one of [values]. Do not pass a raw package name
     * expecting app parity (no package handicap/floor applies);
     * use [appMatches] for `(label, packageName)` pairs.
     */
    fun matches(query: String, vararg values: String): Boolean {
        val prepared = PreparedQuery(query)
        if (prepared.isEmpty) return true
        return values.any { prepared.score(it) != null }
    }

    /**
     * Strict 0-edit label/text match (sequence + initialism, no
     * typo edits, no transliteration/fallback), for grammar
     * exclusions and group titles: `-nuse` must not typo-exclude
     * Muse.
     */
    fun matchesStrict(query: String, vararg values: String): Boolean {
        val prepared = PreparedQuery(query)
        if (prepared.isEmpty) return true
        return values.any { prepared.scoreStrict(it) != null }
    }

    /** App match invariant: true iff [appScore] is non-null. */
    fun appMatches(
        query: String,
        label: String,
        packageName: String,
    ): Boolean = appScore(query, label, packageName) != null

    /**
     * Full score of [query] against one label/text [target]:
     * keyboard-aware sequence + initialism, transliteration, and
     * whole-word typo fallback. Null on no match; an empty query
     * scores 0 (callers keep empty-query ordering untouched).
     */
    fun score(query: String, target: String): Int? =
        PreparedQuery(query).score(target)

    /**
     * Keyboard-aware + initialism score with no transliteration
     * or whole-word fallback. Empty query scores 0.
     */
    fun directScore(query: String, target: String): Int? =
        PreparedQuery(query).directScore(target)

    /**
     * App text score: label score (+ [BONUS_EXACT] on an exact
     * label), or package score handicapped by [PACKAGE_PENALTY]
     * and gated by the minimum score, whichever is higher.
     * Null when neither matches; empty query scores 0.
     */
    fun appScore(query: String, label: String, packageName: String): Int? =
        PreparedQuery(query).appScore(label, packageName)

    /**
     * Diagnostic breakdown for tests/debugging (cold path; the
     * hot path returns primitive scores). Ranking priors are 0:
     * frecency/pin/context belong to the frecency layer. An
     * [aliasMatch] floors the text score at the owner-alias
     * score; [extraText] competes at its handicap. Empty query
     * matches at 0 with channel NONE, Tier 2.
     */
    fun explainApp(
        query: String,
        label: String,
        packageName: String,
        extraText: String = "",
        aliasMatch: Boolean = false,
        catalogAliases: List<DikcizCatalogAliasEntry> = emptyList(),
    ): DikcizSearchScoreBreakdown =
        PreparedQuery(query).explainApp(
            label, packageName, extraText, aliasMatch, catalogAliases,
        )

    /**
     * One query prepared for scoring many targets: terms are
     * split/capped once, the folded query is folded lazily once,
     * and reusable flat [IntArray] DP scratch is owned here, so
     * [appScore] on ASCII targets allocates nothing per app.
     * NOT thread-safe; one instance per ranking pass. Scores are
     * exactly the [DikcizFuzzySearch] functions on the same
     * inputs.
     */
    internal class PreparedQuery(query: String) {
        private val trimmedQuery = query.trim()
        private val queryTerms = terms(trimmedQuery)
        private val queryHasNonAscii =
            DikcizTextMatcher.hasNonAscii(trimmedQuery)
        private val scratch = DpScratch()

        // Folded query terms for transliteration/typo channels,
        // computed at most once. Null when the folded query is
        // empty (those channels cannot match).
        private val foldedTerms: List<String>? by lazy {
            val foldedQuery = DikcizTextMatcher.fold(
                trimmedQuery.lowercase(),
            )
            if (foldedQuery.isEmpty()) null else terms(foldedQuery)
        }

        val isEmpty: Boolean
            get() = queryTerms.isEmpty()

        // Per-query memo of the weight-free catalog score by
        // alias term (NO_MATCH = rejected). The catalog repeats
        // a small vocabulary across many packages.
        private val catalogTermMemo by lazy(
            LazyThreadSafetyMode.NONE,
        ) { HashMap<String, Int>() }

        /** Sum of per-term minimum scores for this query. */
        val minimumScore: Int =
            queryTerms.sumOf { minTermScore(it.length) }

        /** Package gate margin; see [PACKAGE_GATE_MARGIN]. */
        private val packageGateMargin: Int =
            if (queryTerms.any { it.length >= 4 }) {
                PACKAGE_GATE_MARGIN
            } else {
                0
            }

        private val foldedMinimumScore: Int
            get() = foldedTerms?.sumOf { minTermScore(it.length) }
                ?: 0

        /** [DikcizFuzzySearch.score] against one [target]. */
        fun score(target: String): Int? {
            if (isEmpty) return 0
            val direct = scoreTerms(queryTerms, target, scratch)
            val transliterated = transliteratedScore(target)
            val best = maxOfNullable(direct, transliterated)
            if (best != null) return best
            return typoFallbackScore(target)
        }

        /** Strict 0-edit score; see [matchesStrict]. */
        fun scoreStrict(target: String): Int? {
            if (isEmpty) return 0
            return scoreTerms(
                queryTerms, target, scratch, strict = true,
            )
        }

        /** [DikcizFuzzySearch.directScore] against one [target]. */
        internal fun directScore(target: String): Int? {
            if (isEmpty) return 0
            return scoreTerms(queryTerms, target, scratch)
        }

        /**
         * Package score handicapped by [PACKAGE_PENALTY], gated
         * at [minimumScore]; null when the package does not
         * match strongly enough. Empty query scores 0.
         */
        fun packageScore(packageName: String): Int? {
            if (isEmpty) return 0
            val raw = scoreTerms(
                queryTerms, packageName, scratch, isPackage = true,
            ) ?: return null
            val adjusted = raw - PACKAGE_PENALTY
            return if (adjusted >= minimumScore + packageGateMargin) {
                adjusted
            } else {
                null
            }
        }

        /**
         * Owner tags/notes score: full [score] over at most
         * [MAX_EXTRA_TEXT_LENGTH] chars, handicapped by
         * [EXTRA_TEXT_PENALTY] and gated at [minimumScore].
         * Empty query scores 0.
         */
        fun extraTextScore(extraText: String): Int? {
            if (isEmpty) return 0
            val capped = if (extraText.length > MAX_EXTRA_TEXT_LENGTH) {
                extraText.substring(0, MAX_EXTRA_TEXT_LENGTH)
            } else {
                extraText
            }
            val raw = score(capped) ?: return null
            val adjusted = raw - EXTRA_TEXT_PENALTY
            return if (adjusted >= minimumScore) adjusted else null
        }

        /** One catalog-alias hit: score plus the matched term. */
        internal data class CatalogAliasMatch(
            val score: Int,
            val term: String,
        )

        /**
         * Tier 2.5 catalog-alias score over [aliases], or null.
         * Callers admit this only when Tiers 0..1 and strong
         * Tier 2 missed (see [isStrongLiteral]).
         *
         * Anti-garbage rules (Carbon Add 6, E6-amended):
         * single-char queries never match; 2-char queries match
         * only an exact allowlisted short alias (`ai`, `pw`,
         * `tv`, `qr`) at 88; longer terms must anchor at a word
         * start of the alias term (first char exact or within
         * QWERTY distance 1.25 of a word-start char) and clear
         * per-length floors (52 at length 3..4, 60 at 5+),
         * which also excludes the >= 2-edit window channel at
         * length 3 and the whole-word typo fallback entirely
         * (direct channels only). A trailing 1..2-char token
         * in a multi-term query may match an exact word-start
         * prefix so progressive typing (`text m`) does not
         * vanish mid-phrase. Exact phrase +32, prefix +12,
         * weight discount `round(4 * (w - 1))` in `[-4, 0]`.
         */
        fun catalogAliasScore(
            aliases: List<DikcizCatalogAliasEntry>,
        ): CatalogAliasMatch? {
            if (isEmpty || aliases.isEmpty()) return null
            var best: CatalogAliasMatch? = null
            for (alias in aliases) {
                val score = catalogTermScore(alias) ?: continue
                if (best == null || score > best.score) {
                    best = CatalogAliasMatch(score, alias.term)
                }
            }
            return best
        }

        private fun catalogTermScore(
            alias: DikcizCatalogAliasEntry,
        ): Int? {
            if (queryTerms.size == 1 && queryTerms[0].length == 1) {
                return null
            }
            // Only the weight bonus depends on anything but the
            // term and this query, so it stays outside the memo.
            val unweighted = catalogTermMemo.getOrPut(alias.term) {
                unweightedCatalogScore(alias.term) ?: NO_MATCH
            }
            return if (unweighted == NO_MATCH) {
                null
            } else {
                unweighted + weightBonus(alias.weight)
            }
        }

        /** [catalogTermScore] of [term] before the weight bonus. */
        private fun unweightedCatalogScore(term: String): Int? {
            if (term.length == 2) {
                return if (
                    trimmedQuery.equals(term, ignoreCase = true)
                ) {
                    56 + ALIAS_EXACT_BONUS
                } else {
                    null
                }
            }
            var total = 0
            for ((index, queryTerm) in queryTerms.withIndex()) {
                val trailing = index == queryTerms.lastIndex &&
                    queryTerms.size >= 2 &&
                    trimmedQuery.length >= 4
                total += catalogQueryTermScore(
                    queryTerm, term, trailing,
                ) ?: return null
            }
            val phraseBonus = when {
                trimmedQuery.equals(term, ignoreCase = true) ->
                    ALIAS_EXACT_BONUS
                trimmedQuery.length >= 3 &&
                    term.startsWith(trimmedQuery, ignoreCase = true) ->
                    ALIAS_PREFIX_BONUS
                else -> 0
            }
            return total + phraseBonus
        }

        private fun catalogQueryTermScore(
            queryTerm: String,
            aliasTerm: String,
            trailing: Boolean,
        ): Int? {
            if (queryTerm.length <= 2) {
                // Only the multi-term trailing exact word-start
                // prefix is admitted below 3 chars.
                if (!trailing) return null
                val words = aliasTerm.split(' ')
                if (words.none {
                        it.startsWith(queryTerm, ignoreCase = true)
                    }
                ) {
                    return null
                }
                return singleTermScore(queryTerm, aliasTerm)
            }
            if (!wordStartAnchored(queryTerm, aliasTerm)) return null
            val score = singleTermScore(queryTerm, aliasTerm)
                ?: return null
            val floor = if (queryTerm.length >= 5) 60 else 52
            return if (score >= floor) score else null
        }

        private fun singleTermScore(
            queryTerm: String,
            aliasTerm: String,
        ): Int? = scoreTerm(
            queryTerm, aliasTerm, isPackage = false,
            strict = false, scratch, detailed = false,
        )

        private fun wordStartAnchored(
            queryTerm: String,
            aliasTerm: String,
        ): Boolean {
            val first = queryTerm[0].lowercaseChar()
            var atWordStart = true
            for (char in aliasTerm) {
                if (atWordStart && char.isLetterOrDigit()) {
                    val start = char.lowercaseChar()
                    if (start == first) return true
                    val distance =
                        DikcizKeyboardDistance.distanceX100(first, start)
                    if (distance in 1..125) return true
                }
                atWordStart = char == ' ' || char == '-'
            }
            return false
        }

        private fun weightBonus(weight: Double): Int =
            kotlin.math.round(4.0 * (weight.coerceIn(0.0, 1.0) - 1.0))
                .toInt()
                .coerceIn(-4, 0)

        /** [DikcizFuzzySearch.appScore] for one app. */
        fun appScore(label: String, packageName: String): Int? {
            val labelScore = score(label)?.let { value ->
                if (label.equals(trimmedQuery, ignoreCase = true)) {
                    value + BONUS_EXACT
                } else {
                    value
                }
            }
            return maxOfNullable(labelScore, packageScore(packageName))
        }

        /**
         * Strong literal fuzzy: a Tier 2 match that always
         * outranks Tier 2.5 catalog aliases. Weak Tier 2
         * matches (bare subsequence/package hits scoring
         * under [STRONG_LITERAL_MIN_SCORE], e.g. `ai` inside
         * Aegis at 47) rank below catalog aliases instead:
         * strict tier-first ordering buried every catalog
         * target under weak subsequence crowding on the
         * core-124 pool and made the locked Cat D topK
         * desired unreachable (measured 2026-12-22, see
         * P5B-ALIAS-NI-GATE.md). A contiguous window match
         * is strong from [WINDOW_STRONG_MIN_SCORE] because
         * it is an anchored near-substring, not a scattered
         * subsequence (`vhst` on ChatGPT at 55).
         */
        internal fun isStrongLiteral(
            channel: DikcizMatchChannel,
            score: Int,
        ): Boolean = score >= STRONG_LITERAL_MIN_SCORE ||
            (channel == DikcizMatchChannel.LABEL_WINDOW &&
                score >= WINDOW_STRONG_MIN_SCORE)

        /**
         * Hot-path strength check for a score already known
         * to be in the ambiguous band; recomputes the
         * winning channel detail. Callers gate on the band
         * so the common path stays score-only.
         */
        internal fun isStrongLiteral(
            label: String,
            packageName: String,
            extraText: String,
        ): Boolean {
            var winner = labelDetail(label)
            val pkg = packageDetail(packageName)
            if (pkg != null &&
                (winner == null || pkg.score > winner.score)
            ) {
                winner = pkg
            }
            val extra = if (extraText.isBlank()) {
                null
            } else {
                extraTextDetail(extraText)
            }
            if (extra != null &&
                (winner == null || extra.score > winner.score)
            ) {
                winner = extra
            }
            return winner != null &&
                isStrongLiteral(winner.channel, winner.score)
        }

        internal fun explainApp(
            label: String,
            packageName: String,
            extraText: String,
            aliasMatch: Boolean,
            catalogAliases: List<DikcizCatalogAliasEntry> = emptyList(),
        ): DikcizSearchScoreBreakdown {
            val tier = explainTier(label, aliasMatch)
            if (isEmpty) {
                return breakdown(
                    matched = true,
                    channel = DikcizMatchChannel.NONE,
                    text = zeroComponents(),
                    tier = tier,
                )
            }
            var winner = labelDetail(label)?.let { detail ->
                val exactBonus = if (
                    label.equals(trimmedQuery, ignoreCase = true)
                ) {
                    BONUS_EXACT
                } else {
                    0
                }
                if (exactBonus > 0) {
                    detail.copy(
                        score = detail.score + exactBonus,
                        channel = DikcizMatchChannel.LABEL_EXACT,
                        exactBonus = exactBonus,
                    )
                } else {
                    detail
                }
            }
            // Label wins ties against package, package against
            // extraText: replace only on a strictly higher score.
            val packageDetail = packageDetail(packageName)
            if (packageDetail != null &&
                (winner == null || packageDetail.score > winner.score)
            ) {
                winner = packageDetail
            }
            val extraDetail = extraTextDetail(extraText)
            if (extraDetail != null &&
                (winner == null || extraDetail.score > winner.score)
            ) {
                winner = extraDetail
            }
            val aliasScore = DikcizFrecencyScoring.ALIAS_MATCH_SCORE
            if (aliasMatch &&
                (winner == null || aliasScore >= winner.score)
            ) {
                return breakdown(
                    matched = true,
                    channel = DikcizMatchChannel.OWNER_ALIAS,
                    text = DikcizTextScoreComponents(
                        baseMatchScore = aliasScore,
                        editCount = 0,
                        editPenalty = 0,
                        caseAdjustment = 0,
                        exactBonus = 0,
                        sourcePenalty = 0,
                    ),
                    tier = tier,
                )
            }
            if (!aliasMatch &&
                (winner == null ||
                    !isStrongLiteral(winner.channel, winner.score))
            ) {
                // Tier 2.5 admission: catalog aliases are
                // consulted when no strong literal channel
                // (label, package, extraText) matched and no
                // owner alias applies. A weak literal with a
                // catalog hit is admitted via the catalog
                // (e.g. OsmAnd on `maps`, 1Password on `pw`).
                catalogAliasScore(catalogAliases)?.let { catalog ->
                    return breakdown(
                        matched = true,
                        channel = DikcizMatchChannel.CATALOG_ALIAS,
                        text = DikcizTextScoreComponents(
                            baseMatchScore = catalog.score,
                            editCount = 0,
                            editPenalty = 0,
                            caseAdjustment = 0,
                            exactBonus = 0,
                            sourcePenalty = 0,
                        ),
                        tier = DikcizRankingComponents
                            .TIER_CATALOG_ALIAS,
                        matchedAliasTerm = catalog.term,
                    )
                }
            }
            val matched = winner ?: return breakdown(
                matched = false,
                channel = DikcizMatchChannel.NONE,
                text = zeroComponents(),
                tier = tier,
            )
            return breakdown(
                matched = true,
                channel = matched.channel,
                text = DikcizTextScoreComponents(
                    baseMatchScore = matched.score +
                        matched.editPenalty - matched.caseAdjustment -
                        matched.exactBonus + matched.sourcePenalty,
                    editCount = matched.editCount,
                    editPenalty = matched.editPenalty,
                    caseAdjustment = matched.caseAdjustment,
                    exactBonus = matched.exactBonus,
                    sourcePenalty = matched.sourcePenalty,
                ),
                tier = tier,
            )
        }

        private fun explainTier(label: String, aliasMatch: Boolean): Int =
            when {
                isEmpty -> 2
                label.equals(trimmedQuery, ignoreCase = true) -> 0
                aliasMatch ||
                    label.startsWith(trimmedQuery, ignoreCase = true) -> 1
                else -> 2
            }

        private fun breakdown(
            matched: Boolean,
            channel: DikcizMatchChannel,
            text: DikcizTextScoreComponents,
            tier: Int,
            matchedAliasTerm: String? = null,
        ): DikcizSearchScoreBreakdown = DikcizSearchScoreBreakdown(
            matched = matched,
            channel = channel,
            text = text,
            ranking = DikcizRankingComponents(
                tier = tier,
                frecencyBonus = 0,
                contextBonus = 0,
                priorBonus = 0,
                pinIndex = null,
                effectiveFrecency = 0.0,
            ),
            effectiveSearchScore = text.textScore,
            matchedAliasTerm = matchedAliasTerm,
        )

        private fun zeroComponents(): DikcizTextScoreComponents =
            DikcizTextScoreComponents(0, 0, 0, 0, 0, 0)

        /**
         * Transliteration candidates for [target], or null when
         * neither side has non-ASCII (pure ASCII fast path).
         * Query-side diacritics evaluate the ASCII target itself,
         * so `café` finds `Cafe` symmetrically.
         */
        private fun transliterationCandidates(
            target: String,
        ): List<String>? {
            val targetNonAscii = DikcizTextMatcher.hasNonAscii(target)
            if (!targetNonAscii && !queryHasNonAscii) return null
            val candidates = DikcizTextMatcher.extraTargets(target)
            return if (queryHasNonAscii && !targetNonAscii) {
                candidates + target
            } else {
                candidates
            }
        }

        private fun transliteratedScore(target: String): Int? {
            val folded = foldedTerms ?: return null
            val candidates = transliterationCandidates(target)
                ?: return null
            var best: Int? = null
            for (candidate in candidates) {
                val raw = scoreTerms(folded, candidate, scratch)
                    ?: continue
                val adjusted = raw -
                    DikcizTextMatcher.TRANSLITERATION_PENALTY
                if (adjusted >= foldedMinimumScore &&
                    (best == null || adjusted > best)
                ) {
                    best = adjusted
                }
            }
            return best
        }

        private fun typoFallbackScore(target: String): Int? {
            val folded = foldedTerms ?: return null
            return if (
                DikcizTextMatcher.wholeWordTypoMatchesPrepared(
                    folded, target,
                )
            ) {
                DikcizTextMatcher.TYPO_SCORE
            } else {
                null
            }
        }

        /** Cold-path detailed label/text score (no exact bonus). */
        private fun labelDetail(target: String): ChannelDetail? {
            val direct = scoreTermsDetailed(
                queryTerms, target, scratch,
            )?.let { detail ->
                ChannelDetail(
                    score = detail.score,
                    editPenalty = detail.editPenalty,
                    caseAdjustment = detail.caseAdjustment,
                    editCount = detail.editCount,
                    channel = when {
                        detail.anyWindow && !detail.anyInitialism ->
                            DikcizMatchChannel.LABEL_WINDOW
                        detail.anyInitialism ->
                            DikcizMatchChannel.LABEL_INITIALISM
                        else -> DikcizMatchChannel.LABEL_SEQUENCE
                    },
                    exactBonus = 0,
                    sourcePenalty = 0,
                )
            }
            val transliterated = transliteratedDetail(target)
            // Transliteration wins only when strictly higher.
            val best = when {
                direct == null -> transliterated
                transliterated == null -> direct
                transliterated.score > direct.score -> transliterated
                else -> direct
            }
            if (best != null) return best
            return typoFallbackScore(target)?.let { flat ->
                ChannelDetail(
                    score = flat,
                    editPenalty = 0,
                    caseAdjustment = 0,
                    editCount = 0,
                    channel = DikcizMatchChannel
                        .LABEL_WHOLE_WORD_FALLBACK,
                    exactBonus = 0,
                    sourcePenalty = 0,
                )
            }
        }

        private fun transliteratedDetail(
            target: String,
        ): ChannelDetail? {
            val folded = foldedTerms ?: return null
            val candidates = transliterationCandidates(target)
                ?: return null
            var best: ChannelDetail? = null
            for (candidate in candidates) {
                val detail = scoreTermsDetailed(
                    folded, candidate, scratch,
                ) ?: continue
                val adjusted = detail.score -
                    DikcizTextMatcher.TRANSLITERATION_PENALTY
                if (adjusted < foldedMinimumScore) continue
                if (best == null || adjusted > best.score) {
                    best = ChannelDetail(
                        score = adjusted,
                        editPenalty = detail.editPenalty,
                        caseAdjustment = detail.caseAdjustment,
                        editCount = detail.editCount,
                        channel = DikcizMatchChannel
                            .LABEL_TRANSLITERATED,
                        exactBonus = 0,
                        sourcePenalty = DikcizTextMatcher
                            .TRANSLITERATION_PENALTY,
                    )
                }
            }
            return best
        }

        private fun packageDetail(packageName: String): ChannelDetail? {
            val detail = scoreTermsDetailed(
                queryTerms, packageName, scratch, isPackage = true,
            ) ?: return null
            val adjusted = detail.score - PACKAGE_PENALTY
            if (adjusted < minimumScore + packageGateMargin) {
                return null
            }
            return ChannelDetail(
                score = adjusted,
                editPenalty = detail.editPenalty,
                caseAdjustment = detail.caseAdjustment,
                editCount = detail.editCount,
                channel = DikcizMatchChannel.PACKAGE_SEQUENCE,
                exactBonus = 0,
                sourcePenalty = PACKAGE_PENALTY,
            )
        }

        private fun extraTextDetail(extraText: String): ChannelDetail? {
            if (extraText.isEmpty()) return null
            val capped = if (extraText.length > MAX_EXTRA_TEXT_LENGTH) {
                extraText.substring(0, MAX_EXTRA_TEXT_LENGTH)
            } else {
                extraText
            }
            val detail = labelDetail(capped) ?: return null
            val adjusted = detail.score - EXTRA_TEXT_PENALTY
            if (adjusted < minimumScore) return null
            return detail.copy(
                score = adjusted,
                channel = DikcizMatchChannel.EXTRA_TEXT,
                // Stack on any handicap the label pass already
                // took (transliteration -8), so sourcePenalty
                // reports the true total (24), not just the
                // extraText layer.
                sourcePenalty = EXTRA_TEXT_PENALTY +
                    detail.sourcePenalty,
            )
        }
    }

    /** Cold-path per-channel detailed score (explain only). */
    private data class ChannelDetail(
        val score: Int,
        val editPenalty: Int,
        val caseAdjustment: Int,
        val editCount: Int,
        val channel: DikcizMatchChannel,
        val exactBonus: Int,
        val sourcePenalty: Int,
    )

    /** Cold-path aggregated term detail (explain only). */
    private class TermDetail(
        var score: Int = 0,
        var editPenalty: Int = 0,
        var caseAdjustment: Int = 0,
        var editCount: Int = 0,
        var anyInitialism: Boolean = false,
        var anyWindow: Boolean = false,
    )

    /**
     * Reusable flat DP buffers: three rolling rows (i-2, i-1, i)
     * of matched/best, each `(maxEdits + 1) x stride` indexed
     * `e * stride + j`, plus boundary bonuses and initialism
     * scratch. Detail buffers (packed edit penalty / case
     * adjustment / edit count per cell) allocate lazily on the
     * first explain call and never on the hot path.
     */
    private class DpScratch {
        var stride: Int = 64
        var bonuses: IntArray = IntArray(stride)
        var matchedRows: Array<IntArray> =
            Array(3) { IntArray(3 * stride) }
        var bestRows: Array<IntArray> =
            Array(3) { IntArray(3 * stride) }
        var matchedDetailRows: Array<IntArray>? = null
        var bestDetailRows: Array<IntArray>? = null
        var initialsIndex: IntArray = IntArray(16)

        // True while [bonuses] holds the label (not package)
        // bonuses of the target scoreTerm is working on.
        var labelBonusesReady: Boolean = false

        // Edit layer of the last sequence/initialism best.
        var bestLayer: Int = 0

        // Earliest target end per (query prefix, edit layer);
        // see editsReachable.
        val reach: IntArray =
            IntArray((MAX_QUERY_TERM_LENGTH + 1) * REACH_LAYERS)
        val initialismDp: IntArray =
            IntArray((MAX_QUERY_TERM_LENGTH + 1) * 2)
        var initialismDetail: IntArray? = null

        // Last detailed term result, written by scoreTerm when
        // detailed=true (explain and strength checks only).
        var detailEditPenalty: Int = 0
        var detailCaseAdjustment: Int = 0
        var detailEditCount: Int = 0
        var detailInitialism: Boolean = false
        var detailWindow: Boolean = false

        // Window-channel DP: (termLength + 1) layers of 30
        // states (subCount 0..4 x transpCount 0..1 x radius
        // class 0..2). The radius class is load-bearing:
        // 3-substitution 5-6 char windows require every
        // substitution inside the tight 1.25 radius
        // (WINDOW_TIGHT, the QWERTY row stagger; the
        // gap-substitution radius stays decoupled at 1.15)
        // even though 2-substitution windows may use the
        // wide 1.45 radius,
        // and exact-initial 3-char windows allow at most one
        // substitution beyond 1.00 (see scoreWindow).
        val windowDp: IntArray =
            IntArray((MAX_QUERY_TERM_LENGTH + 1) * 30)
        var windowDetail: IntArray? = null

        fun ensureStride(targetLength: Int) {
            if (targetLength <= stride) return
            while (stride < targetLength) stride *= 2
            bonuses = IntArray(stride)
            labelBonusesReady = false
            matchedRows = Array(3) { IntArray(3 * stride) }
            bestRows = Array(3) { IntArray(3 * stride) }
            if (matchedDetailRows != null) {
                matchedDetailRows = Array(3) { IntArray(3 * stride) }
                bestDetailRows = Array(3) { IntArray(3 * stride) }
            }
        }

        fun ensureDetail() {
            if (matchedDetailRows == null) {
                matchedDetailRows = Array(3) { IntArray(3 * stride) }
                bestDetailRows = Array(3) { IntArray(3 * stride) }
            }
            if (initialismDetail == null) {
                initialismDetail =
                    IntArray((MAX_QUERY_TERM_LENGTH + 1) * 2)
            }
            if (windowDetail == null) {
                windowDetail =
                    IntArray((MAX_QUERY_TERM_LENGTH + 1) * 30)
            }
        }

        /** Fill [bonuses] for [target] (stride already ensured). */
        fun fillBonuses(target: String, isPackage: Boolean) {
            if (!isPackage && labelBonusesReady) return
            for (j in target.indices) {
                bonuses[j] = boundaryBonus(target, j, isPackage)
            }
            labelBonusesReady = !isPackage
        }

        fun ensureInitialsCapacity(count: Int) {
            if (count <= initialsIndex.size) return
            var size = initialsIndex.size
            while (size < count) size *= 2
            initialsIndex = IntArray(size)
        }
    }

    internal fun terms(query: String): List<String> =
        query.trim().split(WHITESPACE)
            .filter { it.isNotEmpty() }
            .take(MAX_QUERY_TERMS)
            .map { it.take(MAX_QUERY_TERM_LENGTH) }

    /**
     * Sum of per-term direct scores (channels A+B), null when
     * any term fails its minimum score. Empty terms score 0.
     */
    internal fun scoreTerms(
        terms: List<String>,
        target: String,
        isPackage: Boolean = false,
        strict: Boolean = false,
    ): Int? = scoreTerms(terms, target, DpScratch(), isPackage, strict)

    private fun scoreTerms(
        terms: List<String>,
        target: String,
        scratch: DpScratch,
        isPackage: Boolean = false,
        strict: Boolean = false,
    ): Int? {
        var total = 0
        for (term in terms) {
            total += scoreTerm(
                term, target, isPackage, strict, scratch,
                detailed = false,
            ) ?: return null
        }
        return total
    }

    private fun scoreTermsDetailed(
        terms: List<String>,
        target: String,
        scratch: DpScratch,
        isPackage: Boolean = false,
    ): TermDetail? {
        scratch.ensureDetail()
        val total = TermDetail()
        for (term in terms) {
            val score = scoreTerm(
                term, target, isPackage, strict = false, scratch,
                detailed = true,
            ) ?: return null
            total.score += score
            total.editPenalty += scratch.detailEditPenalty
            total.caseAdjustment += scratch.detailCaseAdjustment
            total.editCount += scratch.detailEditCount
            total.anyInitialism = total.anyInitialism ||
                scratch.detailInitialism
            total.anyWindow = total.anyWindow ||
                scratch.detailWindow
        }
        return total
    }

    private fun maxOfNullable(first: Int?, second: Int?): Int? =
        when {
            first == null -> second
            second == null -> first
            else -> maxOf(first, second)
        }

    private fun maxEdits(
        termLength: Int,
        isPackage: Boolean,
        strict: Boolean,
    ): Int = when {
        isPackage || strict || termLength <= 2 -> 0
        termLength <= 6 -> 1
        else -> 2
    }

    /**
     * Best direct term score: max(sequence, initialism, window),
     * gated by [minTermScore]. Later channels win ties only when
     * strictly higher (explain channel rule), so existing
     * sequence/initialism pins stay bit-identical.
     */
    private fun scoreTerm(
        term: String,
        target: String,
        isPackage: Boolean,
        strict: Boolean,
        scratch: DpScratch,
        detailed: Boolean,
    ): Int? {
        val upperCount = term.count { it.isUpperCase() }
        val multiUpper = upperCount >= 2
        val activeCase = multiUpper ||
            (upperCount == 1 && !term[0].isUpperCase())
        // Channels run score-only here; detail is derived below
        // for the winner of a passing term only.
        scratch.labelBonusesReady = false
        var best = scoreSequence(
            term, target, isPackage, strict, multiUpper,
            activeCase, scratch, detailed = false,
        )
        var channel = TERM_SEQUENCE
        var layer = scratch.bestLayer
        if (!isPackage) {
            val initialism = scoreInitialism(
                term, target, strict, multiUpper, activeCase,
                scratch, detailed = false,
            )
            if (initialism != NO_MATCH &&
                (best == NO_MATCH || initialism > best)
            ) {
                best = initialism
                channel = TERM_INITIALISM
                layer = scratch.bestLayer
            }
        }
        // Window channel: label/text only (never package), and
        // never in strict mode (it is a >= 2-edit channel).
        if (!isPackage && !strict && term.length >= 3) {
            val window = scoreWindow(
                term, target, multiUpper, activeCase, scratch,
                detailed = false,
            )
            if (window != NO_MATCH &&
                (best == NO_MATCH || window > best)
            ) {
                best = window
                channel = TERM_WINDOW
            }
        }
        if (best == NO_MATCH || best < minTermScore(term.length)) {
            return null
        }
        if (detailed) {
            scratch.detailInitialism = channel == TERM_INITIALISM
            scratch.detailWindow = channel == TERM_WINDOW
            // Edit layer 0 is closed (only exact matches feed
            // it), and without active case every caseDelta is 0:
            // the winner's detail is then all zeros.
            if (channel != TERM_WINDOW && !activeCase && layer == 0) {
                scratch.detailEditPenalty = 0
                scratch.detailCaseAdjustment = 0
                scratch.detailEditCount = 0
            } else {
                // Same DP, same tie order: only the winning
                // channel is replayed with detail tracking.
                when (channel) {
                    TERM_SEQUENCE -> scoreSequence(
                        term, target, isPackage, strict, multiUpper,
                        activeCase, scratch, detailed = true,
                    )
                    TERM_INITIALISM -> scoreInitialism(
                        term, target, strict, multiUpper,
                        activeCase, scratch, detailed = true,
                    )
                    else -> scoreWindow(
                        term, target, multiUpper, activeCase,
                        scratch, detailed = true,
                    )
                }
            }
        }
        return best
    }

    private fun caseDelta(
        queryChar: Char,
        targetChar: Char,
        multiUpper: Boolean,
        activeCase: Boolean,
    ): Int {
        if (!activeCase || !queryChar.isUpperCase()) return 0
        return when {
            targetChar.isUpperCase() ->
                if (multiUpper) CASE_UPPER_BONUS else 0
            targetChar.isLowerCase() -> -CASE_MISMATCH_PENALTY
            else -> 0
        }
    }

    // Packed per-cell detail: edits (bits 0-2), editPenalty
    // (bits 3-10), caseAdjustment + 128 (bits 11-18). Ranges:
    // edits <= 5 (window channel), penalty <= 128, case in
    // [-96, 96] for capped terms, so packing is lossless.
    private fun packDetail(
        editCount: Int,
        editPenalty: Int,
        caseAdjustment: Int,
    ): Int = editCount or (editPenalty shl 3) or
        ((caseAdjustment + 128) shl 11)

    private fun adjustDetail(
        source: Int,
        deltaPenalty: Int,
        deltaCase: Int,
        deltaEdits: Int,
    ): Int = packDetail(
        (source and 7) + deltaEdits,
        ((source shr 3) and 0xFF) + deltaPenalty,
        ((source shr 11) and 0xFF) - 128 + deltaCase,
    )

    private fun unpackDetail(scratch: DpScratch, packed: Int) {
        scratch.detailEditCount = packed and 7
        scratch.detailEditPenalty = (packed shr 3) and 0xFF
        scratch.detailCaseAdjustment =
            ((packed shr 11) and 0xFF) - 128
    }

    /**
     * Channel A: keyboard-aware sequence alignment DP.
     * `matched[e][j]` aligns the term prefix ending at target[j]
     * using e edits; `best[e][j]` carries gap extension. Returns
     * the best final matched score or [NO_MATCH] (the caller
     * applies the minimum-score gate after channel B).
     */
    private fun scoreSequence(
        term: String,
        target: String,
        isPackage: Boolean,
        strict: Boolean,
        multiUpper: Boolean,
        activeCase: Boolean,
        scratch: DpScratch,
        detailed: Boolean,
    ): Int {
        val termLength = term.length
        val targetLength = target.length
        val edits = maxEdits(termLength, isPackage, strict)
        if (targetLength == 0 || termLength - edits > targetLength) {
            return NO_MATCH
        }
        if (!passesPrefilter(term, target, edits, scratch)) {
            return NO_MATCH
        }
        scratch.ensureStride(targetLength)
        val stride = scratch.stride
        scratch.fillBonuses(target, isPackage)
        val bonuses = scratch.bonuses
        if (edits == 0 && !detailed) {
            scratch.bestLayer = 0
            return scoreExactSequence(
                term, target, multiUpper, activeCase, scratch,
            )
        }
        val tight = termLength == 3
        // Leading fat-finger slip gate, hoisted out of the DP.
        val leadingSlip = !isPackage && termLength >= 5 &&
            DikcizKeyboardDistance.isTightNeighbor(term[0], term[1])
        for (i in 1..termLength) {
            val queryChar = term[i - 1]
            val queryLower = queryChar.lowercaseChar()
            val curMatched = scratch.matchedRows[i % 3]
            val curBest = scratch.bestRows[i % 3]
            val prevMatched = scratch.matchedRows[(i + 2) % 3]
            val prevBest = scratch.bestRows[(i + 2) % 3]
            val prev2Matched = scratch.matchedRows[(i + 1) % 3]
            val prev2Best = scratch.bestRows[(i + 1) % 3]
            val curMatchedDetail = scratch.matchedDetailRows?.get(i % 3)
            val curBestDetail = scratch.bestDetailRows?.get(i % 3)
            val prevMatchedDetail =
                scratch.matchedDetailRows?.get((i + 2) % 3)
            val prevBestDetail =
                scratch.bestDetailRows?.get((i + 2) % 3)
            val prev2MatchedDetail =
                scratch.matchedDetailRows?.get((i + 1) % 3)
            val prev2BestDetail =
                scratch.bestDetailRows?.get((i + 1) % 3)
            for (e in 0..edits) {
                curMatched.fill(
                    NO_MATCH, e * stride, e * stride + targetLength,
                )
                curBest.fill(
                    NO_MATCH, e * stride, e * stride + targetLength,
                )
            }
            for (e in 0..edits) {
                val rowBase = e * stride
                val prevEditBase = (e - 1) * stride
                for (j in 0 until targetLength) {
                    val targetChar = target[j]
                    val targetLower = targetChar.lowercaseChar()
                    val deltaCase = caseDelta(
                        queryChar, targetChar, multiUpper, activeCase,
                    )
                    var cellScore = NO_MATCH
                    var cellDetail = 0
                    if (queryLower == targetLower) {
                        if (i == 1 && e == 0) {
                            cellScore = leadingGapPenalty(j) +
                                SCORE_MATCH +
                                bonuses[j] *
                                BONUS_FIRST_CHAR_MULTIPLIER + deltaCase
                            if (detailed) {
                                cellDetail = packDetail(
                                    0, 0, deltaCase,
                                )
                            }
                        }
                        if (i == 2 && e == 1 && leadingSlip) {
                            val candidate = leadingGapPenalty(j) +
                                SCORE_MATCH +
                                bonuses[j] *
                                BONUS_FIRST_CHAR_MULTIPLIER -
                                ADJACENT_INSERTION_PENALTY + deltaCase
                            if (candidate > cellScore) {
                                cellScore = candidate
                                if (detailed) {
                                    cellDetail = packDetail(
                                        1,
                                        ADJACENT_INSERTION_PENALTY,
                                        deltaCase,
                                    )
                                }
                            }
                        }
                        if (i > 1 && j > 0) {
                            val consecutiveBonus = maxOf(
                                bonuses[j], BONUS_CONSECUTIVE,
                            )
                            val priorMatched =
                                prevMatched[rowBase + j - 1]
                            if (priorMatched > NO_MATCH / 2) {
                                val candidate = priorMatched +
                                    SCORE_MATCH + consecutiveBonus +
                                    deltaCase
                                if (candidate > cellScore) {
                                    cellScore = candidate
                                    if (detailed) {
                                        cellDetail = adjustDetail(
                                            prevMatchedDetail!!
                                                [rowBase + j - 1],
                                            0, deltaCase, 0,
                                        )
                                    }
                                }
                            }
                            if (!(termLength == 3 && e > 0)) {
                                val priorBest =
                                    prevBest[rowBase + j - 1]
                                if (priorBest > NO_MATCH / 2) {
                                    val candidate = priorBest +
                                        SCORE_GAP_START + SCORE_MATCH +
                                        bonuses[j] + deltaCase
                                    if (candidate > cellScore) {
                                        cellScore = candidate
                                        if (detailed) {
                                            cellDetail = adjustDetail(
                                                prevBestDetail!!
                                                    [rowBase + j - 1],
                                                0, deltaCase, 0,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else if (e >= 1) {
                        val penalty = DikcizKeyboardDistance
                            .substitutionPenalty(
                                queryLower, targetLower, tight,
                            )
                        if (penalty > 0) {
                            val credit = SCORE_MATCH - penalty
                            if (i == 1 && e == 1) {
                                val candidate = leadingGapPenalty(j) +
                                    credit + bonuses[j] + deltaCase
                                if (candidate > cellScore) {
                                    cellScore = candidate
                                    if (detailed) {
                                        cellDetail = packDetail(
                                            1,
                                            penalty + bonuses[j],
                                            deltaCase,
                                        )
                                    }
                                }
                            }
                            if (i > 1 && j > 0) {
                                val consecutiveBonus = maxOf(
                                    bonuses[j], BONUS_CONSECUTIVE,
                                )
                                val priorMatched = prevMatched[
                                    prevEditBase + j - 1,
                                ]
                                if (priorMatched > NO_MATCH / 2) {
                                    val candidate = priorMatched +
                                        credit +
                                        consecutiveBonus / 2 +
                                        deltaCase
                                    if (candidate > cellScore) {
                                        cellScore = candidate
                                        if (detailed) {
                                            cellDetail = adjustDetail(
                                                prevMatchedDetail!!
                                                    [prevEditBase + j - 1],
                                                penalty +
                                                    consecutiveBonus -
                                                    consecutiveBonus / 2,
                                                deltaCase, 1,
                                            )
                                        }
                                    }
                                }
                                // Substitution after a gap is
                                // weak evidence: it must stay
                                // inside a 1.15 radius
                                // and may not land on a word
                                // initial (an initial the user
                                // skipped to should match
                                // exactly). This is what keeps
                                // `camz` off Camera/Camcorder/
                                // Scam Shield while consecutive
                                // substitutions stay wide.
                                if (termLength > 3 &&
                                    bonuses[j] < BONUS_CAMEL_CASE &&
                                    DikcizKeyboardDistance
                                        .distanceX100(
                                            queryLower, targetLower,
                                        ) <= GAP_SUB_MAX_DIST_X100
                                ) {
                                    val priorBest = prevBest[
                                        prevEditBase + j - 1,
                                    ]
                                    if (priorBest > NO_MATCH / 2) {
                                        val candidate = priorBest +
                                            SCORE_GAP_START + credit +
                                            bonuses[j] / 2 + deltaCase
                                        if (candidate > cellScore) {
                                            cellScore = candidate
                                            if (detailed) {
                                                cellDetail =
                                                    adjustDetail(
                                                        prevBestDetail!![
                                                            prevEditBase +
                                                                j - 1,
                                                        ],
                                                        penalty +
                                                            bonuses[j] -
                                                            bonuses[j] / 2,
                                                        deltaCase, 1,
                                                    )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    // Adjacent transposition: term[i-2..i-1]
                    // aligns swapped to target[j-1..j].
                    if (e >= 1 && i >= 2 && j >= 1 &&
                        queryLower ==
                        target[j - 1].lowercaseChar() &&
                        term[i - 2].lowercaseChar() == targetLower &&
                        queryLower != term[i - 2].lowercaseChar()
                    ) {
                        val caseTotal = caseDelta(
                            term[i - 2], targetChar,
                            multiUpper, activeCase,
                        ) + caseDelta(
                            queryChar, target[j - 1],
                            multiUpper, activeCase,
                        )
                        val secondGain = SCORE_MATCH + maxOf(
                            bonuses[j], BONUS_CONSECUTIVE,
                        )
                        if (i == 2 && e == 1) {
                            val candidate = leadingGapPenalty(j - 1) +
                                SCORE_MATCH +
                                bonuses[j - 1] *
                                BONUS_FIRST_CHAR_MULTIPLIER +
                                secondGain - TRANSPOSITION_PENALTY +
                                caseTotal
                            if (candidate > cellScore) {
                                cellScore = candidate
                                if (detailed) {
                                    cellDetail = packDetail(
                                        1, TRANSPOSITION_PENALTY,
                                        caseTotal,
                                    )
                                }
                            }
                        }
                        if (i >= 3 && j >= 2) {
                            val firstGain = SCORE_MATCH + maxOf(
                                bonuses[j - 1], BONUS_CONSECUTIVE,
                            )
                            val priorMatched = prev2Matched[
                                prevEditBase + j - 2,
                            ]
                            if (priorMatched > NO_MATCH / 2) {
                                val candidate = priorMatched +
                                    firstGain + secondGain -
                                    TRANSPOSITION_PENALTY + caseTotal
                                if (candidate > cellScore) {
                                    cellScore = candidate
                                    if (detailed) {
                                        cellDetail = adjustDetail(
                                            prev2MatchedDetail!!
                                                [prevEditBase + j - 2],
                                            TRANSPOSITION_PENALTY,
                                            caseTotal, 1,
                                        )
                                    }
                                }
                            }
                            val priorBest = prev2Best[
                                prevEditBase + j - 2,
                            ]
                            if (priorBest > NO_MATCH / 2) {
                                val candidate = priorBest +
                                    SCORE_GAP_START + SCORE_MATCH +
                                    bonuses[j - 1] + secondGain -
                                    TRANSPOSITION_PENALTY + caseTotal
                                if (candidate > cellScore) {
                                    cellScore = candidate
                                    if (detailed) {
                                        cellDetail = adjustDetail(
                                            prev2BestDetail!!
                                                [prevEditBase + j - 2],
                                            TRANSPOSITION_PENALTY,
                                            caseTotal, 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    // Duplication / gated fat-finger insertion:
                    // consume the query char, stay at target[j].
                    // The consecutive lookahead is what stops
                    // insertion + omission bypassing keyboard
                    // distance (settzngs, calqndar, gemqini).
                    if (e >= 1 && i >= 2) {
                        val priorMatched =
                            prevMatched[prevEditBase + j]
                        if (priorMatched > NO_MATCH / 2) {
                            val previousLower =
                                term[i - 2].lowercaseChar()
                            val slipPenalty = when {
                                queryLower == previousLower ->
                                    DUPLICATION_PENALTY
                                termLength >= 5 &&
                                    (DikcizKeyboardDistance
                                        .isTightNeighbor(
                                            queryLower, previousLower,
                                        ) ||
                                        (i < termLength &&
                                            DikcizKeyboardDistance
                                                .isTightNeighbor(
                                                    queryLower,
                                                    term[i]
                                                        .lowercaseChar(),
                                                ))) &&
                                    (i == termLength ||
                                        (j + 1 < targetLength &&
                                            term[i]
                                                .lowercaseChar() ==
                                            target[j + 1]
                                                .lowercaseChar())) ->
                                    ADJACENT_INSERTION_PENALTY
                                else -> 0
                            }
                            if (slipPenalty > 0) {
                                val candidate =
                                    priorMatched - slipPenalty
                                if (candidate > cellScore) {
                                    cellScore = candidate
                                    if (detailed) {
                                        cellDetail = adjustDetail(
                                            prevMatchedDetail!!
                                                [prevEditBase + j],
                                            slipPenalty, 0, 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    curMatched[rowBase + j] = cellScore
                    if (detailed) {
                        curMatchedDetail!![rowBase + j] = cellDetail
                    }
                    val skipped = if (j == 0) {
                        NO_MATCH
                    } else {
                        val priorBest = curBest[rowBase + j - 1]
                        if (priorBest > NO_MATCH / 2) {
                            priorBest + SCORE_GAP_EXTENSION
                        } else {
                            NO_MATCH
                        }
                    }
                    if (cellScore >= skipped) {
                        curBest[rowBase + j] = cellScore
                        if (detailed) {
                            curBestDetail!![rowBase + j] = cellDetail
                        }
                    } else {
                        curBest[rowBase + j] = skipped
                        if (detailed) {
                            curBestDetail!![rowBase + j] =
                                curBestDetail[rowBase + j - 1]
                        }
                    }
                }
            }
        }
        val finalMatched = scratch.matchedRows[termLength % 3]
        val finalDetail = scratch.matchedDetailRows
            ?.get(termLength % 3)
        var best = NO_MATCH
        var bestDetail = 0
        var bestLayer = 0
        // Edit layers ascending: ties keep fewer edits, then the
        // earliest ending position.
        for (e in 0..edits) {
            val rowBase = e * stride
            for (j in 0 until targetLength) {
                val value = finalMatched[rowBase + j]
                if (value > best) {
                    best = value
                    bestLayer = e
                    if (detailed) bestDetail = finalDetail!![rowBase + j]
                }
            }
        }
        scratch.bestLayer = bestLayer
        if (detailed && best != NO_MATCH) {
            unpackDetail(scratch, bestDetail)
        }
        return best
    }

    /**
     * Score-only [scoreSequence] for a zero edit budget: the
     * same recurrence with every edit transition (all require
     * e >= 1) removed, on one row updated in place. Row i
     * starts at column i - 1 (earlier cells cannot align i
     * chars). Caller has filled [DpScratch.bonuses].
     */
    private fun scoreExactSequence(
        term: String,
        target: String,
        multiUpper: Boolean,
        activeCase: Boolean,
        scratch: DpScratch,
    ): Int {
        val termLength = term.length
        val targetLength = target.length
        val bonuses = scratch.bonuses
        val matched = scratch.matchedRows[0]
        val bestRow = scratch.bestRows[0]
        var best = NO_MATCH
        for (i in 1..termLength) {
            val queryChar = term[i - 1]
            val queryLower = queryChar.lowercaseChar()
            val first = i - 1
            // Row i-1 at column j-1, saved before overwrite.
            var diagonalMatched = NO_MATCH
            var diagonalBest = NO_MATCH
            if (i > 1) {
                diagonalMatched = matched[first - 1]
                diagonalBest = bestRow[first - 1]
            }
            var run = NO_MATCH
            for (j in first until targetLength) {
                var cell = NO_MATCH
                val targetChar = target[j]
                if (targetChar.lowercaseChar() == queryLower) {
                    val deltaCase = caseDelta(
                        queryChar, targetChar, multiUpper, activeCase,
                    )
                    if (i == 1) {
                        cell = leadingGapPenalty(j) + SCORE_MATCH +
                            bonuses[j] * BONUS_FIRST_CHAR_MULTIPLIER +
                            deltaCase
                    } else {
                        if (diagonalMatched > NO_MATCH / 2) {
                            cell = diagonalMatched + SCORE_MATCH +
                                maxOf(bonuses[j], BONUS_CONSECUTIVE) +
                                deltaCase
                        }
                        if (diagonalBest > NO_MATCH / 2) {
                            cell = maxOf(
                                cell,
                                diagonalBest + SCORE_GAP_START +
                                    SCORE_MATCH + bonuses[j] + deltaCase,
                            )
                        }
                    }
                }
                if (i > 1) {
                    diagonalMatched = matched[j]
                    diagonalBest = bestRow[j]
                }
                run = if (run > NO_MATCH / 2) {
                    maxOf(cell, run + SCORE_GAP_EXTENSION)
                } else {
                    cell
                }
                matched[j] = cell
                bestRow[j] = run
                if (i == termLength && cell > best) best = cell
            }
        }
        return best
    }

    /**
     * Pre-filter. Zero-edit terms need a plain subsequence; edit
     * terms need an in-order alignment within the budget
     * ([editsReachable]).
     */
    private fun passesPrefilter(
        term: String,
        target: String,
        edits: Int,
        scratch: DpScratch,
    ): Boolean {
        if (edits == 0) {
            var targetIndex = 0
            for (queryChar in term) {
                val queryLower = queryChar.lowercaseChar()
                var found = false
                while (targetIndex < target.length) {
                    val targetChar = target[targetIndex]
                    targetIndex++
                    if (targetChar.lowercaseChar() == queryLower) {
                        found = true
                        break
                    }
                }
                if (!found) return false
            }
            return true
        }
        return term.length > MAX_QUERY_TERM_LENGTH ||
            editsReachable(term, target, edits, scratch)
    }

    /**
     * Necessary condition for a non-[NO_MATCH] [scoreSequence]:
     * `reach[i][e]` is the earliest target index at which the
     * first i term chars can end using exactly e edits, over a
     * superset of the DP's transitions (gap, lookahead, radius
     * and word-initial restrictions are all dropped). Every
     * transition only needs the predecessor to end early enough,
     * so the earliest end dominates. By induction every finite
     * DP cell (i, e, j) has `reach[i][e] <= j`; hence no
     * reachable end for the whole term means no DP result.
     * `target.length` marks "unreachable".
     */
    private fun editsReachable(
        term: String,
        target: String,
        edits: Int,
        scratch: DpScratch,
    ): Boolean {
        val none = target.length
        val reach = scratch.reach
        // Empty prefix: ends before index 0, with zero edits.
        reach[0] = -1
        reach[1] = none
        reach[2] = none
        for (i in 1..term.length) {
            val queryLower = term[i - 1].lowercaseChar()
            for (e in 0..edits) {
                // Exact match after the prefix.
                var end = firstExact(
                    target, queryLower,
                    reach[(i - 1) * REACH_LAYERS + e] + 1,
                )
                if (e >= 1) {
                    end = earliestEditEnd(term, target, i, e, end, reach)
                }
                reach[i * REACH_LAYERS + e] = end
            }
        }
        for (e in 0..edits) {
            if (reach[term.length * REACH_LAYERS + e] < none) return true
        }
        return false
    }

    /**
     * [editsReachable] step for the edit transitions into
     * prefix length [i] at layer [e] >= 1: the earliest of
     * [exactEnd], duplication/insertion, substitution,
     * transposition and the leading slip.
     */
    private fun earliestEditEnd(
        term: String,
        target: String,
        i: Int,
        e: Int,
        exactEnd: Int,
        reach: IntArray,
    ): Int {
        val queryLower = term[i - 1].lowercaseChar()
        var end = exactEnd
        val prior = reach[(i - 1) * REACH_LAYERS + e - 1]
        if (prior < target.length) {
            // Duplication / insertion: the end stays put.
            if (i >= 2) end = minOf(end, prior)
            end = firstSubstitute(
                target, queryLower, term.length == 3, prior + 1, end,
            )
        }
        if (i >= 2) {
            end = firstSwap(
                target, queryLower, term[i - 2].lowercaseChar(),
                reach[(i - 2) * REACH_LAYERS + e - 1] + 2, end,
            )
        }
        // Leading slip: term[1] matches anywhere.
        if (i == 2 && e == 1) {
            end = minOf(end, firstExact(target, queryLower, 0))
        }
        return end
    }

    /** First substitutable index in [from] until [end], else [end]. */
    private fun firstSubstitute(
        target: String,
        queryLower: Char,
        tight: Boolean,
        from: Int,
        end: Int,
    ): Int {
        var j = from
        while (j < end) {
            if (DikcizKeyboardDistance.substitutionPenalty(
                    queryLower, target[j].lowercaseChar(), tight,
                ) > 0
            ) {
                return j
            }
            j++
        }
        return end
    }

    /**
     * First index j in [from] until [end] where the target reads
     * [queryLower], [previousLower] at j-1, j (the two term
     * chars swapped), else [end]. [from] is at least 1.
     */
    private fun firstSwap(
        target: String,
        queryLower: Char,
        previousLower: Char,
        from: Int,
        end: Int,
    ): Int {
        var j = from
        while (j < end) {
            if (target[j - 1].lowercaseChar() == queryLower &&
                target[j].lowercaseChar() == previousLower
            ) {
                return j
            }
            j++
        }
        return end
    }

    /** First index >= [from] matching, else `target.length`. */
    private fun firstExact(
        target: String,
        queryLower: Char,
        from: Int,
    ): Int {
        var j = from
        while (j < target.length) {
            if (target[j].lowercaseChar() == queryLower) return j
            j++
        }
        return target.length
    }

    /**
     * Channel B: contiguous segment-initialism scorer. Segment
     * initials are alphanumeric chars with a boundary bonus
     * (`AdGuard VPN` -> `AGV`, `1Password` -> `1P`). Returns the
     * best score or [NO_MATCH]; caller applies the floor.
     */
    private fun scoreInitialism(
        term: String,
        target: String,
        strict: Boolean,
        multiUpper: Boolean,
        activeCase: Boolean,
        scratch: DpScratch,
        detailed: Boolean,
    ): Int {
        val termLength = term.length
        if (termLength < 2 || termLength > MAX_QUERY_TERM_LENGTH) {
            return NO_MATCH
        }
        scratch.ensureInitialsCapacity(target.length)
        var initialCount = 0
        val bonusesReady = scratch.labelBonusesReady
        for (j in target.indices) {
            if (target[j].isLetterOrDigit() &&
                (if (bonusesReady) {
                    scratch.bonuses[j]
                } else {
                    boundaryBonus(target, j, isPackage = false)
                }) > 0
            ) {
                scratch.initialsIndex[initialCount] = j
                initialCount++
            }
        }
        if (initialCount < 2 || termLength > initialCount) {
            return NO_MATCH
        }
        val edits = if (termLength == 2 || strict) 0 else 1
        val tight = termLength == 3
        val dp = scratch.initialismDp
        val dpDetail = scratch.initialismDetail
        var best = NO_MATCH
        var bestDetail = 0
        var bestLayer = 0
        for (start in 0..initialCount - termLength) {
            // One edit covers at most two mismatched positions
            // (a swap; a substitution covers one), so more
            // mismatches than 2 * edits cannot reach the end.
            var mismatches = 0
            var idxProbe = 0
            while (idxProbe < termLength && mismatches <= 2 * edits) {
                if (term[idxProbe].lowercaseChar() !=
                    target[scratch.initialsIndex[start + idxProbe]]
                        .lowercaseChar()
                ) {
                    mismatches++
                }
                idxProbe++
            }
            if (mismatches > 2 * edits) continue
            dp.fill(NO_MATCH, 0, (termLength + 1) * 2)
            dp[0] = -4 * start
            if (detailed) {
                dpDetail!!.fill(0, 0, (termLength + 1) * 2)
                // Neutral packed detail (case offset by 128).
                dpDetail[0] = packDetail(0, 0, 0)
            }
            for (idx in 0 until termLength) {
                val queryChar = term[idx]
                val queryLower = queryChar.lowercaseChar()
                val initialChar = target[
                    scratch.initialsIndex[start + idx],
                ]
                val initialLower = initialChar.lowercaseChar()
                val exactGain = SCORE_MATCH +
                    if (idx == 0 && start == 0) {
                        BONUS_BOUNDARY_WHITE *
                            BONUS_FIRST_CHAR_MULTIPLIER
                    } else {
                        BONUS_INITIALISM_STEP
                    }
                val deltaCase = caseDelta(
                    queryChar, initialChar, multiUpper, activeCase,
                )
                for (e in 0..edits) {
                    val current = dp[idx * 2 + e]
                    if (current <= NO_MATCH / 2) continue
                    val currentDetail = if (detailed) {
                        dpDetail!![idx * 2 + e]
                    } else {
                        0
                    }
                    if (queryLower == initialLower) {
                        val candidate = current + exactGain + deltaCase
                        val slot = (idx + 1) * 2 + e
                        if (candidate > dp[slot]) {
                            dp[slot] = candidate
                            if (detailed) {
                                dpDetail!![slot] = adjustDetail(
                                    currentDetail, 0, deltaCase, 0,
                                )
                            }
                        }
                    } else if (e + 1 <= edits) {
                        val penalty = DikcizKeyboardDistance
                            .substitutionPenalty(
                                queryLower, initialLower, tight,
                            )
                        if (penalty > 0) {
                            val firstInitial = idx == 0 && start == 0
                            val gain = SCORE_MATCH - penalty +
                                if (firstInitial) {
                                    BONUS_BOUNDARY_WHITE
                                } else {
                                    1
                                }
                            val candidate = current + gain + deltaCase
                            val slot = (idx + 1) * 2 + e + 1
                            if (candidate > dp[slot]) {
                                dp[slot] = candidate
                                if (detailed) {
                                    dpDetail!![slot] = adjustDetail(
                                        currentDetail,
                                        penalty +
                                            if (firstInitial) {
                                                BONUS_BOUNDARY_WHITE
                                            } else {
                                                2
                                            },
                                        deltaCase, 1,
                                    )
                                }
                            }
                        }
                    }
                    if (e + 1 <= edits && idx + 1 < termLength) {
                        val nextInitial = target[
                            scratch.initialsIndex[start + idx + 1],
                        ]
                        if (queryLower ==
                            nextInitial.lowercaseChar() &&
                            term[idx + 1].lowercaseChar() ==
                            initialLower &&
                            queryLower !=
                            term[idx + 1].lowercaseChar()
                        ) {
                            val caseTotal = caseDelta(
                                queryChar, nextInitial,
                                multiUpper, activeCase,
                            ) + caseDelta(
                                term[idx + 1], initialChar,
                                multiUpper, activeCase,
                            )
                            val candidate = current + exactGain +
                                SCORE_MATCH + BONUS_INITIALISM_STEP -
                                TRANSPOSITION_PENALTY + caseTotal
                            val slot = (idx + 2) * 2 + e + 1
                            if (candidate > dp[slot]) {
                                dp[slot] = candidate
                                if (detailed) {
                                    dpDetail!![slot] = adjustDetail(
                                        currentDetail,
                                        TRANSPOSITION_PENALTY,
                                        caseTotal, 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            for (e in 0..edits) {
                val value = dp[termLength * 2 + e]
                if (value > best) {
                    best = value
                    bestLayer = e
                    if (detailed) {
                        bestDetail = dpDetail!![termLength * 2 + e]
                    }
                }
            }
        }
        scratch.bestLayer = bestLayer
        if (detailed && best != NO_MATCH) {
            unpackDetail(scratch, bestDetail)
        }
        return best
    }

    /**
     * Channel B2: contiguous-window alignment. Slides a
     * length-m window over each non-whitespace word segment;
     * inside a window only exact matches, tight-radius
     * keyboard substitutions, and at most one adjacent
     * transposition (optionally with one substitution on the
     * swapped pair) are allowed (zero gaps, insertions, or
     * deletions), and the alignment must consume >= 2 edits
     * (0/1-edit alignments belong to the sequence channel).
     * Per-length substitution caps, minimum exact counts, the
     * 3-char word-anchor gate with its exact-initial anchor
     * radius, and the tight-radius requirement for
     * 3-substitution windows keep keyboard-walk garbage out;
     * a bounded tail penalty prefers shorter, better-covered
     * words. Returns the best score or [NO_MATCH]; caller
     * applies the floor.
     */
    private fun scoreWindow(
        term: String,
        target: String,
        multiUpper: Boolean,
        activeCase: Boolean,
        scratch: DpScratch,
        detailed: Boolean,
    ): Int {
        val m = term.length
        val n = target.length
        if (m < 3 || m > n) return NO_MATCH
        val tight = m == 3
        // Pre-filter: every query char needs an exact or
        // in-radius neighbor somewhere in the target, else no
        // contiguous window can align it.
        var targetMask = 0L
        for (targetChar in target) {
            targetMask = targetMask or
                DikcizKeyboardDistance.charBit(targetChar)
        }
        for (queryChar in term) {
            val neighbors = DikcizKeyboardDistance
                .windowNeighborMask(queryChar, tight)
            if (neighbors and targetMask == 0L &&
                !target.contains(queryChar, ignoreCase = true)
            ) {
                return NO_MATCH
            }
        }
        scratch.ensureStride(n)
        val bonuses = scratch.bonuses
        val maxSubs = when (m) {
            3, 4 -> 2
            5, 6 -> 3
            else -> minOf(4, m / 2)
        }
        val maxTransps = if (m == 3) 0 else 1
        val minExact = when (m) {
            3 -> 1
            4, 5, 6 -> 2
            else -> (m + 1) / 2
        }
        val dp = scratch.windowDp
        val dpDetail = scratch.windowDetail
        var best = NO_MATCH
        var bestDetail = 0
        val maxSubsAccepted = minOf(maxSubs, m - minExact)
        for (start in 0..n - m) {
            if (!windowFeasible(
                    term, target, start, maxSubsAccepted, maxTransps,
                )
            ) {
                continue
            }
            // Bonuses are filled only once a start survives.
            scratch.fillBonuses(target, isPackage = false)
            if (m == 3 && bonuses[start] < BONUS_CAMEL_CASE) {
                continue
            }
            var hasWhitespace = false
            for (k in 0 until m) {
                if (target[start + k].isWhitespace()) {
                    hasWhitespace = true
                    break
                }
            }
            if (hasWhitespace) continue
            var wordStart = start
            while (wordStart > 0 &&
                !target[wordStart - 1].isWhitespace()
            ) {
                wordStart--
            }
            var wordEnd = start + m
            while (wordEnd < n && !target[wordEnd].isWhitespace()) {
                wordEnd++
            }
            val tailPenalty = -minOf(
                WINDOW_MAX_TAIL_PENALTY,
                (wordEnd - wordStart - m) / 3,
            )
            val startBase = leadingGapPenalty(start) -
                if (bonuses[start] < BONUS_CAMEL_CASE) {
                    WINDOW_MIDWORD_PENALTY
                } else {
                    0
                }
            dp.fill(NO_MATCH, 0, (m + 1) * 30)
            dp[0] = startBase
            if (detailed) {
                dpDetail!!.fill(packDetail(0, 0, 0), 0, (m + 1) * 30)
            }
            for (k in 0 until m) {
                val queryChar = term[k]
                val queryLower = queryChar.lowercaseChar()
                val targetChar = target[start + k]
                val targetLower = targetChar.lowercaseChar()
                val deltaCase = caseDelta(
                    queryChar, targetChar, multiUpper, activeCase,
                )
                val consecutiveBonus = maxOf(
                    bonuses[start + k], BONUS_CONSECUTIVE,
                )
                val exactGain = if (k == 0) {
                    SCORE_MATCH + bonuses[start] *
                        BONUS_FIRST_CHAR_MULTIPLIER
                } else {
                    SCORE_MATCH + consecutiveBonus
                }
                for (subs in 0..maxSubs) {
                    for (transps in 0..maxTransps) {
                        for (wide in 0..2) {
                            val index = windowIndex(
                                k, subs, transps, wide,
                            )
                            val current = dp[index]
                            if (current <= NO_MATCH / 2) continue
                            val currentDetail = if (detailed) {
                                dpDetail!![index]
                            } else {
                                0
                            }
                            if (queryLower == targetLower) {
                                relaxWindow(
                                    dp, dpDetail, detailed,
                                    windowIndex(
                                        k + 1, subs, transps, wide,
                                    ),
                                    current + exactGain + deltaCase,
                                    adjustDetail(
                                        currentDetail, 0, deltaCase, 0,
                                    ),
                                )
                            } else if (subs < maxSubs) {
                                val penalty = windowPenalty(
                                    tight, queryLower, targetLower,
                                )
                                if (penalty > 0) {
                                    val gain = windowSubGain(
                                        k, penalty, bonuses, start,
                                    )
                                    val editPenalty =
                                        windowSubEditPenalty(
                                            k, penalty, bonuses, start,
                                        )
                                    val nextWide = windowWide(
                                        m, wide, queryLower,
                                        targetLower,
                                    )
                                    relaxWindow(
                                        dp, dpDetail, detailed,
                                        windowIndex(
                                            k + 1, subs + 1, transps,
                                            nextWide,
                                        ),
                                        current + gain + deltaCase,
                                        adjustDetail(
                                            currentDetail, editPenalty,
                                            deltaCase, 1,
                                        ),
                                    )
                                }
                            }
                            if (transps < maxTransps && k + 1 < m &&
                                queryLower ==
                                target[start + k + 1].lowercaseChar() &&
                                term[k + 1].lowercaseChar() ==
                                targetLower &&
                                queryLower !=
                                term[k + 1].lowercaseChar()
                            ) {
                                val caseTotal = caseDelta(
                                    queryChar, target[start + k + 1],
                                    multiUpper, activeCase,
                                ) + caseDelta(
                                    term[k + 1], targetChar,
                                    multiUpper, activeCase,
                                )
                                val secondGain = SCORE_MATCH + maxOf(
                                    bonuses[start + k + 1],
                                    BONUS_CONSECUTIVE,
                                )
                                relaxWindow(
                                    dp, dpDetail, detailed,
                                    windowIndex(
                                        k + 2, subs, transps + 1, wide,
                                    ),
                                    current + exactGain + secondGain -
                                        TRANSPOSITION_PENALTY +
                                        caseTotal,
                                    adjustDetail(
                                        currentDetail,
                                        TRANSPOSITION_PENALTY,
                                        caseTotal, 1,
                                    ),
                                )
                            }
                            // Transposition with one substitution
                            // on the swapped pair (`yseet` ->
                            // Sheets: h/e swapped, h slipped to
                            // y): one side exact, the other a
                            // tight-radius substitution. Counts
                            // as one transposition + one sub.
                            if (transps < maxTransps &&
                                subs < maxSubs && k + 1 < m
                            ) {
                                val nextTargetChar =
                                    target[start + k + 1]
                                val nextTargetLower =
                                    nextTargetChar.lowercaseChar()
                                val nextQueryChar = term[k + 1]
                                val nextQueryLower =
                                    nextQueryChar.lowercaseChar()
                                val nextExactGain = SCORE_MATCH +
                                    maxOf(
                                        bonuses[start + k + 1],
                                        BONUS_CONSECUTIVE,
                                    )
                                // query[k] slips from
                                // target[k+1], query[k+1] exact
                                // on target[k].
                                if (nextQueryLower == targetLower &&
                                    queryLower != nextTargetLower
                                ) {
                                    val pen = windowPenalty(
                                        tight, queryLower, nextTargetLower,
                                    )
                                    if (pen > 0) {
                                        val caseTotal = caseDelta(
                                            queryChar, nextTargetChar,
                                            multiUpper, activeCase,
                                        ) + caseDelta(
                                            nextQueryChar, targetChar,
                                            multiUpper, activeCase,
                                        )
                                        relaxWindow(
                                            dp, dpDetail, detailed,
                                            windowIndex(
                                                k + 2, subs + 1,
                                                transps + 1,
                                                windowWide(
                                                    m, wide, queryLower,
                                                    nextTargetLower,
                                                ),
                                            ),
                                            current +
                                                windowSubGain(
                                                    k, pen, bonuses,
                                                    start,
                                                ) + nextExactGain -
                                                TRANSPOSITION_PENALTY +
                                                caseTotal,
                                            adjustDetail(
                                                currentDetail,
                                                windowSubEditPenalty(
                                                    k, pen, bonuses,
                                                    start,
                                                ) +
                                                    TRANSPOSITION_PENALTY,
                                                caseTotal, 2,
                                            ),
                                        )
                                    }
                                }
                                // query[k] exact on target[k+1],
                                // query[k+1] slips from
                                // target[k].
                                if (queryLower == nextTargetLower &&
                                    nextQueryLower != targetLower
                                ) {
                                    val pen = windowPenalty(
                                        tight, nextQueryLower, targetLower,
                                    )
                                    if (pen > 0) {
                                        val caseTotal = caseDelta(
                                            queryChar, nextTargetChar,
                                            multiUpper, activeCase,
                                        ) + caseDelta(
                                            nextQueryChar, targetChar,
                                            multiUpper, activeCase,
                                        )
                                        relaxWindow(
                                            dp, dpDetail, detailed,
                                            windowIndex(
                                                k + 2, subs + 1,
                                                transps + 1,
                                                windowWide(
                                                    m, wide,
                                                    nextQueryLower,
                                                    targetLower,
                                                ),
                                            ),
                                            current + exactGain +
                                                windowSubGain(
                                                    k + 1, pen, bonuses,
                                                    start,
                                                ) -
                                                TRANSPOSITION_PENALTY +
                                                caseTotal,
                                            adjustDetail(
                                                currentDetail,
                                                windowSubEditPenalty(
                                                    k + 1, pen, bonuses,
                                                    start,
                                                ) +
                                                    TRANSPOSITION_PENALTY,
                                                caseTotal, 2,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            for (subs in 0..maxSubs) {
                for (transps in 0..maxTransps) {
                    if (subs + transps < 2) continue
                    if (m - subs < minExact) continue
                    for (wide in 0..2) {
                        if (m in 5..6 && subs == 3 &&
                            (bonuses[start] < BONUS_CAMEL_CASE ||
                                wide > 0 || transps > 0)
                        ) {
                            continue
                        }
                        // Exact-initial 3-char windows allow at
                        // most one substitution beyond 1.00:
                        // the keyboard-walk shape (`lkj` ->
                        // Lin, radii 1.03 + 1.12) stays out
                        // while `ood` -> OpenVPN (1.00 + 1.12)
                        // and `fen`/`vsm` (1.00 + 1.00) pass.
                        if (m == 3 && wide >= 2 &&
                            term[0].lowercaseChar() ==
                            target[start].lowercaseChar()
                        ) {
                            continue
                        }
                        val index = windowIndex(m, subs, transps, wide)
                        val value = dp[index]
                        if (value <= NO_MATCH / 2) continue
                        val candidate = value + tailPenalty
                        if (candidate > best) {
                            best = candidate
                            if (detailed) {
                                bestDetail = dpDetail!![index]
                            }
                        }
                    }
                }
            }
        }
        if (detailed && best != NO_MATCH) {
            unpackDetail(scratch, bestDetail)
        }
        return best
    }

    /**
     * Necessary conditions for the window DP at [start] to
     * reach an accepted end state, from the alignment shape: a
     * path is exact positions, single substitutions, and at most
     * [maxTransps] two-position pair units (swap, or swap with
     * one substitution), accepted only with subs + transps >= 2
     * and subs <= [maxSubs] (cap and minimum-exact combined).
     * "Bad" positions (mismatched, outside the radius) can only
     * sit inside the pair unit. Never rejects a viable start.
     */
    private fun windowFeasible(
        term: String,
        target: String,
        start: Int,
        maxSubs: Int,
        maxTransps: Int,
    ): Boolean {
        val m = term.length
        val tight = m == 3
        val pairSlots = 2 * maxTransps
        var mismatches = 0
        var bad = 0
        var firstBad = 0
        var lastBad = 0
        for (k in 0 until m) {
            val queryLower = term[k].lowercaseChar()
            val targetLower = target[start + k].lowercaseChar()
            if (queryLower == targetLower) continue
            mismatches++
            if (windowPenalty(tight, queryLower, targetLower) <= 0) {
                if (bad == 0) firstBad = k
                lastBad = k
                bad++
            }
            // Mismatches: at most maxSubs singles + the pair.
            if (bad > pairSlots || mismatches > maxSubs + pairSlots) {
                return false
            }
        }
        // All-exact windows: no path has >= 2 edits (a pair unit
        // always mismatches at least one of its own offsets).
        if (mismatches == 0) return false
        // Without a pair unit every mismatch is a substitution,
        // so 2 <= mismatches <= maxSubs and none may be bad.
        if (bad == 0 && mismatches in 2..maxSubs) return true
        if (maxTransps == 0) return false
        return pairUnitFits(
            term, target, start, bad, firstBad, lastBad,
        )
    }

    /**
     * Some pair unit (u, u+1) must cover every bad position of
     * the window and needs at least one crosswise exact match
     * (both swap shapes and both swap+substitution shapes have
     * one).
     */
    private fun pairUnitFits(
        term: String,
        target: String,
        start: Int,
        bad: Int,
        firstBad: Int,
        lastBad: Int,
    ): Boolean {
        for (u in 0 until term.length - 1) {
            if (bad > 0 && (firstBad < u || lastBad > u + 1)) continue
            if (term[u].lowercaseChar() ==
                target[start + u + 1].lowercaseChar() ||
                term[u + 1].lowercaseChar() ==
                target[start + u].lowercaseChar()
            ) {
                return true
            }
        }
        return false
    }

    /** Window DP state index: 30 states per consumed length. */
    private fun windowIndex(
        k: Int,
        subs: Int,
        transps: Int,
        wide: Int,
    ): Int = ((k * 5) + subs) * 6 + transps * 3 + wide

    /** Window substitution penalty for one pair. */
    private fun windowPenalty(
        tight: Boolean,
        queryLower: Char,
        targetLower: Char,
    ): Int = DikcizKeyboardDistance.windowSubstitutionPenalty(
        queryLower, targetLower, tight,
    )

    /** Gain of a substitution at window position [k]. */
    private fun windowSubGain(
        k: Int,
        penalty: Int,
        bonuses: IntArray,
        start: Int,
    ): Int = if (k == 0) {
        SCORE_MATCH - penalty + bonuses[start]
    } else {
        SCORE_MATCH - penalty +
            maxOf(bonuses[start + k], BONUS_CONSECUTIVE) / 2
    }

    /**
     * Edit penalty of a substitution at window position [k]:
     * exact-equivalent gain minus actual gain, so the explain
     * conservation identity holds.
     */
    private fun windowSubEditPenalty(
        k: Int,
        penalty: Int,
        bonuses: IntArray,
        start: Int,
    ): Int = if (k == 0) {
        penalty + bonuses[start]
    } else {
        val consecutiveBonus = maxOf(
            bonuses[start + k], BONUS_CONSECUTIVE,
        )
        penalty + consecutiveBonus - consecutiveBonus / 2
    }

    /**
     * Radius class after one substitution. For 3-char terms
     * it counts substitutions beyond 1.00 (capped at 2, the
     * exact-initial anchor gate); for longer terms it is the
     * wide-used flag (any substitution beyond the tight
     * window radius), which the 3-substitution gate reads.
     */
    private fun windowWide(
        termLength: Int,
        wide: Int,
        queryLower: Char,
        targetLower: Char,
    ): Int {
        val distance = DikcizKeyboardDistance.distanceX100(
            queryLower, targetLower,
        )
        return if (termLength == 3) {
            minOf(2, wide + if (distance > 100) 1 else 0)
        } else if (
            wide > 0 ||
            distance >
            DikcizKeyboardDistance.WINDOW_TIGHT_MAX_DIST_X100
        ) {
            1
        } else {
            0
        }
    }

    private fun relaxWindow(
        dp: IntArray,
        dpDetail: IntArray?,
        detailed: Boolean,
        index: Int,
        candidate: Int,
        candidateDetail: Int,
    ) {
        if (candidate > dp[index]) {
            dp[index] = candidate
            if (detailed) dpDetail!![index] = candidateDetail
        }
    }

    private fun leadingGapPenalty(skipped: Int): Int =
        if (skipped == 0) {
            0
        } else {
            maxOf(
                LEADING_GAP_CAP,
                SCORE_GAP_START + (skipped - 1) * SCORE_GAP_EXTENSION,
            )
        }

    /**
     * Bonus for matching at [index]: start of label and after
     * whitespace are word boundaries, after a delimiter nearly
     * so, after other non-word characters less, and camelCase /
     * digit transitions are boundaries inside a word. Package
     * index 0 earns nothing, so reverse-DNS TLDs (`com.`) get no
     * false start bonus.
     */
    private fun boundaryBonus(
        target: String,
        index: Int,
        isPackage: Boolean,
    ): Int {
        if (index == 0) {
            return if (isPackage) 0 else BONUS_BOUNDARY_WHITE
        }
        val previous = target[index - 1]
        val current = target[index]
        return when {
            previous.isWhitespace() -> BONUS_BOUNDARY_WHITE
            previous in "/,:;" -> BONUS_BOUNDARY_DELIMITER
            !previous.isLetterOrDigit() -> BONUS_NON_WORD
            (previous.isLowerCase() && current.isUpperCase()) ||
                (!previous.isDigit() && current.isDigit()) ||
                (previous.isDigit() && current.isLetter()) ->
                BONUS_CAMEL_CASE
            previous.isUpperCase() && current.isUpperCase() &&
                index + 1 < target.length &&
                target[index + 1].isLowerCase() -> BONUS_CAMEL_CASE
            else -> 0
        }
    }
}
