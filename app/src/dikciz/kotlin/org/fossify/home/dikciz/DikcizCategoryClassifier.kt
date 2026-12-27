package org.fossify.home.dikciz

import java.util.Locale
import kotlin.math.sqrt

/**
 * Suggest-only on-device category classifier v1
 * (0.116.0, NS-4). Deterministic evidence tiers, strongest
 * first; it never writes configuration and there is no
 * auto-apply mode. A tier is a named kind of evidence,
 * not a calibrated probability: how often each tier is
 * right is measured on the frozen eval split
 * (`DikcizCategoryClassifierEvalTest`), not asserted here.
 *
 * The `score` and `confidence` fields derived from a tier
 * are ordinal encodings of the tier and nothing else:
 * every suggestion in a tier carries the same pair, the
 * gaps between scores carry no meaning (80 is not "20%
 * less likely" than 100), and neither field is a
 * probability or a calibrated confidence. There is no
 * shipped numeric confidence for the eval to calibrate;
 * the eval reports per-tier precision instead.
 */
internal enum class DikcizCategoryEvidenceTier {
    EXACT_CATALOG_HINT,
    ANDROID_AND_LEXICON,
    LEXICON_OR_ANDROID,
    MEMBER_CENTROID,
    NONE,
    ;

    /**
     * Ordinal strength word for existing MCP consumers:
     * a restatement of the tier, not a calibrated
     * confidence (see the classifier doc).
     */
    val confidence: String
        get() = when (this) {
            EXACT_CATALOG_HINT, ANDROID_AND_LEXICON -> "high"
            LEXICON_OR_ANDROID -> "medium"
            MEMBER_CENTROID -> "low"
            NONE -> "none"
        }

    /** Ordinal tier rank for existing MCP consumers. */
    val score: Int
        get() = when (this) {
            EXACT_CATALOG_HINT -> 100
            ANDROID_AND_LEXICON -> 80
            LEXICON_OR_ANDROID -> 60
            MEMBER_CENTROID -> 40
            NONE -> 0
        }
}

internal data class DikcizCategoryClassification(
    /** Canonical title, or null when abstaining. */
    val canonical: String?,
    /** Existing category id for a centroid hit. */
    val categoryId: String? = null,
    val tier: DikcizCategoryEvidenceTier,
    val reasons: List<String>,
)

/** One existing category's member profile for centroids. */
internal data class DikcizCategoryMemberProfile(
    val category: DikcizAppCategory,
    val memberTexts: List<String>,
)

/**
 * A member profile with its centroid vector and norm
 * computed once (NS-4 review B3). Classifying a batch
 * against raw profiles re-tokenised every member text
 * and rebuilt every vector for each app that reached the
 * centroid tier; prepare once per batch and reuse.
 */
internal class DikcizCategoryCentroidProfile(
    val category: DikcizAppCategory,
    val vector: Map<String, Double>,
    val norm: Double,
)

internal object DikcizCategoryClassifier {
    const val CENTROID_MINIMUM_COSINE = 0.25
    const val CENTROID_MINIMUM_MARGIN = 0.08

    private val STOP_TOKENS = setOf(
        "app", "apps", "android", "mobile", "com", "org",
        "net", "io", "co", "the", "and", "for", "free",
        "pro", "plus", "lite", "beta", "google",
        "samsung", "microsoft", "meta", "main",
        "activity", "launcher",
    )

    // Compiled once: tokens() runs per app and per member
    // text, and Regex construction is the expensive part.
    private val DIGIT_LETTER = Regex("([0-9])([a-z])")
    private val LETTER_DIGIT = Regex("([a-z])([0-9])")
    private val NON_TOKEN = Regex("[^a-z0-9]+")
    private val CAMEL_BOUNDARY = Regex("([a-z])([A-Z])")

    fun tokens(text: String): Set<String> =
        text.lowercase()
            // Split digit/letter boundaries too, so
            // "1password" yields "password".
            .replace(DIGIT_LETTER, "$1 $2")
            .replace(LETTER_DIGIT, "$1 $2")
            .split(NON_TOKEN)
            .filter { it.length >= 2 && it !in STOP_TOKENS }
            .toSet()

    fun packageTokens(packageName: String): Set<String> =
        packageName.split('.')
            .flatMap { segment ->
                segment.replace(CAMEL_BOUNDARY, "$1 $2")
                    .split(' ')
            }
            .flatMap { tokens(it) }
            .toSet()

    /**
     * Precompute each profile's centroid vector and norm
     * once for a whole batch. Profiles with no usable
     * member tokens are dropped: they can never win.
     */
    fun prepareProfiles(
        profiles: List<DikcizCategoryMemberProfile>,
    ): List<DikcizCategoryCentroidProfile> =
        profiles.mapNotNull { profile ->
            val memberTokens = profile.memberTexts
                .flatMapTo(mutableSetOf()) { text ->
                    tokens(text) + packageTokens(text)
                }
            if (memberTokens.isEmpty()) {
                null
            } else {
                val vector = featureVector(memberTokens)
                DikcizCategoryCentroidProfile(
                    category = profile.category,
                    vector = vector,
                    norm = norm(vector),
                )
            }
        }

    /**
     * Classify one app against raw [profiles], preparing
     * their centroids for this one call. Batch callers
     * prepare once with [prepareProfiles] and use
     * [classifyPrepared].
     */
    fun classify(
        label: String,
        packageName: String,
        catalogHint: String? = null,
        androidCategory: Int = -1,
        profiles: List<DikcizCategoryMemberProfile> = emptyList(),
    ): DikcizCategoryClassification = classifyPrepared(
        label = label,
        packageName = packageName,
        catalogHint = catalogHint,
        androidCategory = androidCategory,
        centroidProfiles = prepareProfiles(profiles),
    )

    /**
     * Classify one app. [catalogHint] is the checked-in
     * catalog's hint for the package (tier 1, masked out
     * in the frozen eval); [androidCategory] is
     * `ApplicationInfo.category` (-1 when undeclared);
     * [centroidProfiles] are the owner's existing
     * categories, precomputed by [prepareProfiles].
     */
    fun classifyPrepared(
        label: String,
        packageName: String,
        catalogHint: String? = null,
        androidCategory: Int = -1,
        centroidProfiles: List<DikcizCategoryCentroidProfile>,
    ): DikcizCategoryClassification {
        val hinted = catalogHint
            ?.let { DikcizCategoryTaxonomy.ALIAS_HINT_TO_CANONICAL[it] }
        if (hinted != null) {
            return DikcizCategoryClassification(
                canonical = hinted,
                tier = DikcizCategoryEvidenceTier.EXACT_CATALOG_HINT,
                reasons = listOf("Catalog match · $hinted"),
            )
        }
        val appTokens = tokens(label) + packageTokens(packageName)
        val lexicon = lexiconHit(appTokens)
        val android = DikcizCategoryTaxonomy
            .ANDROID_CATEGORY_TO_CANONICAL[androidCategory]
        val androidName = DikcizCategoryTaxonomy
            .ANDROID_CATEGORY_NAMES[androidCategory]
        if (lexicon != null && android != null &&
            lexicon.first == android
        ) {
            return DikcizCategoryClassification(
                canonical = android,
                tier = DikcizCategoryEvidenceTier.ANDROID_AND_LEXICON,
                reasons = listOf(
                    "Android category: $androidName · $android",
                    "Matches $android keywords " +
                        lexicon.second.sorted().joinToString(),
                ),
            )
        }
        if (lexicon != null || android != null) {
            // Lexicon wins a disagreement: it is curated
            // for this owner's placements, while the
            // manifest category is the developer's claim.
            val canonical = lexicon?.first ?: android!!
            val reasons = mutableListOf<String>()
            if (lexicon != null) {
                reasons += "Matches $canonical keywords " +
                    lexicon.second.sorted().joinToString()
            } else {
                reasons +=
                    "Android category: $androidName · $canonical"
            }
            return DikcizCategoryClassification(
                canonical = canonical,
                tier = DikcizCategoryEvidenceTier.LEXICON_OR_ANDROID,
                reasons = reasons,
            )
        }
        centroidHit(appTokens, centroidProfiles)?.let { (profile, cosine) ->
            return DikcizCategoryClassification(
                canonical = null,
                categoryId = profile.category.id,
                tier = DikcizCategoryEvidenceTier.MEMBER_CENTROID,
                reasons = listOf(
                    "Similar to ${profile.category.title} apps " +
                        "(${String.format(Locale.US, "%.2f", cosine)})",
                ),
            )
        }
        return DikcizCategoryClassification(
            canonical = null,
            tier = DikcizCategoryEvidenceTier.NONE,
            reasons = emptyList(),
        )
    }

    /**
     * Best lexicon hit: most matched tokens, then most
     * distinctive (non-generic) tokens, then canonical
     * order. A hit needs a distinctive token or at least
     * two matched tokens (a lone generic word abstains).
     */
    internal fun lexiconHit(
        appTokens: Set<String>,
    ): Pair<String, Set<String>>? =
        DikcizCategoryTaxonomy.CANONICAL.mapNotNull { canonical ->
            val matched = DikcizCategoryTaxonomy.LEXICON
                .getValue(canonical) intersect appTokens
            val distinctive = matched -
                DikcizCategoryTaxonomy.GENERIC_KEYWORDS
            if (matched.isEmpty() ||
                (distinctive.isEmpty() && matched.size < 2)
            ) {
                null
            } else {
                Triple(canonical, matched, distinctive.size)
            }
        }.sortedWith(
            compareByDescending<Triple<String, Set<String>, Int>> {
                it.second.size
            }.thenByDescending { it.third },
        ).firstOrNull()?.let { it.first to it.second }

    /**
     * Token + char-3-gram cosine against each category's
     * member centroid. Needs cosine >= 0.25 and a margin
     * of >= 0.08 over the runner-up, so a near-tie
     * abstains instead of guessing.
     */
    internal fun centroidHit(
        appTokens: Set<String>,
        profiles: List<DikcizCategoryCentroidProfile>,
    ): Pair<DikcizCategoryCentroidProfile, Double>? {
        if (appTokens.isEmpty() || profiles.isEmpty()) return null
        val appVector = featureVector(appTokens)
        val appNorm = norm(appVector)
        val scored = profiles.map { profile ->
            profile to cosine(
                appVector, appNorm, profile.vector, profile.norm,
            )
        }.sortedByDescending { it.second }
        val best = scored.firstOrNull() ?: return null
        val runnerUp = scored.getOrNull(1)?.second ?: 0.0
        return if (best.second >= CENTROID_MINIMUM_COSINE &&
            best.second - runnerUp >= CENTROID_MINIMUM_MARGIN
        ) {
            best
        } else {
            null
        }
    }

    /** Tokens at weight 1, their char 3-grams at 0.5. */
    internal fun featureVector(
        tokens: Set<String>,
    ): Map<String, Double> {
        val vector = mutableMapOf<String, Double>()
        for (token in tokens) {
            vector[token] = (vector[token] ?: 0.0) + 1.0
            val padded = "##$token##"
            for (index in 0..padded.length - 3) {
                val gram = "g:" + padded.substring(index, index + 3)
                vector[gram] = (vector[gram] ?: 0.0) + 0.5
            }
        }
        return vector
    }

    internal fun norm(vector: Map<String, Double>): Double =
        sqrt(vector.values.sumOf { it * it })

    internal fun cosine(
        left: Map<String, Double>,
        right: Map<String, Double>,
    ): Double = cosine(left, norm(left), right, norm(right))

    /** Cosine with precomputed norms (the batch path). */
    internal fun cosine(
        left: Map<String, Double>,
        leftNorm: Double,
        right: Map<String, Double>,
        rightNorm: Double,
    ): Double {
        if (leftNorm == 0.0 || rightNorm == 0.0) return 0.0
        val (small, large) =
            if (left.size <= right.size) left to right else right to left
        var dot = 0.0
        for ((key, value) in small) {
            dot += value * (large[key] ?: 0.0)
        }
        return dot / (leftNorm * rightNorm)
    }
}
