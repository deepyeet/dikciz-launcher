package org.fossify.home.dikciz

import java.util.Locale
import kotlin.math.ln

/**
 * On-device category classifier v2 (DW-7, plan section
 * 4.2). Offline and deterministic. It answers with an
 * ordinal evidence tier, strongest first, and a leaf
 * domain (or, for the last tier, one of the owner's own
 * categories); it never writes configuration.
 *
 * A tier names a kind of evidence, not a probability.
 * `score` and `confidence` restate the tier and carry no
 * other meaning. Only [autoAssignEligible] tiers may ever
 * be applied without review.
 */
internal enum class DikcizCategoryTierV2(
    val score: Int,
    val confidence: String,
    val autoAssignEligible: Boolean,
) {
    /** The package is in the audited popular-apps table. */
    EXACT_POPULAR_APP(100, "high", true),

    /** Manifest evidence and the keyword model agree. */
    MANIFEST_AND_MODEL(85, "high", true),

    /** An unambiguous manifest role or Android category. */
    EXPLICIT_MANIFEST_ROLE(80, "high", true),

    /**
     * The package is in the known-apps table: labelled,
     * but not in the audited popular table. Below the
     * manifest tiers, so it never changes an answer that
     * files automatically today. It files automatically
     * itself unless the owner turns
     * `launcher.knownApps.autoFile` off; the
     * organiser applies that switch.
     */
    KNOWN_APP(75, "high", true),

    /**
     * The embedding student: name resembles known
     * apps. Suggest-only, always; it sits below the
     * encryption name rule, so an encryption name is
     * never Finance from this tier.
     */
    NAME_EMBEDDING(70, "medium", false),

    /** The keyword model alone clears its margin. */
    MODEL_FEATURE_HIT(60, "medium", false),

    /** Same developer, or often opened with such apps. */
    DEVELOPER_OR_GRAPH_LINK(45, "low", false),

    /** Similar to the members of an existing category. */
    MEMBER_CENTROID(40, "low", false),

    NONE(0, "none", false),
}

internal data class DikcizCategoryVerdict(
    val tier: DikcizCategoryTierV2,
    /** Null for a centroid hit and when abstaining. */
    val domain: DikcizAppDomain? = null,
    /** Existing category id, for a centroid hit only. */
    val categoryId: String? = null,
    val reasons: List<String> = emptyList(),
    /** A [DikcizCategoryTierV2.DEVELOPER_OR_GRAPH_LINK] from launch habits, not from the developer. */
    val coUsed: Boolean = false,
) {
    companion object {
        val NONE = DikcizCategoryVerdict(DikcizCategoryTierV2.NONE)
    }
}

/**
 * Tokenisation exactly as
 * `scripts/category_classifier/train_category_classifier.py`
 * does it; the held-out eval test fails if they drift.
 */
internal object DikcizClassifierTokens {
    private val STOP_TOKENS = setOf(
        "app", "apps", "android", "mobile", "the", "and", "for",
        "with", "your", "you", "free", "pro", "plus", "lite",
        "beta", "com", "org", "net", "io", "co", "main",
        "activity", "launcher", "google", "samsung", "microsoft",
        "meta",
    )
    private val DIGIT_LETTER = Regex("([0-9])([a-z])")
    private val LETTER_DIGIT = Regex("([a-z])([0-9])")
    private val NON_TOKEN = Regex("[^a-z0-9]+")
    private val CAMEL_BOUNDARY = Regex("([a-z])([A-Z])")
    private const val GRAM = 3

    fun tokens(text: String): Set<String> =
        text.lowercase(Locale.ROOT)
            .replace(DIGIT_LETTER, "$1 $2")
            .replace(LETTER_DIGIT, "$1 $2")
            .split(NON_TOKEN)
            .filterTo(mutableSetOf()) {
                it.length >= 2 && it !in STOP_TOKENS
            }

    fun packageTokens(packageName: String): Set<String> =
        packageName.split('.').flatMapTo(mutableSetOf()) {
            tokens(it.replace(CAMEL_BOUNDARY, "$1 $2"))
        }

    /** The model's binary features for one app. */
    fun features(signals: DikcizAppClassifierSignals): Set<String> {
        val features = mutableSetOf<String>()
        packageTokens(signals.packageName).forEach {
            features += "pkg:$it"
        }
        for (token in tokens(signals.label)) {
            features += "label:$token"
            val padded = "##$token##"
            for (index in 0..padded.length - GRAM) {
                features += "char:" + padded.substring(index, index + GRAM)
            }
        }
        val prose = listOfNotNull(signals.descriptionText) +
            signals.ownerNotesTags
        tokens(prose.joinToString(" ")).forEach { features += "desc:$it" }
        signals.manifestFlags.permissionBits.forEach {
            features += "perm:$it"
        }
        return features
    }
}

/** The keyword model's best guess, cleared margin or not. */
internal data class DikcizModelPrediction(
    val domain: DikcizAppDomain,
    val margin: Double,
    val clearsMargin: Boolean,
    /**
     * Winner on text alone (package, label, character and
     * description features plus bias; no permissions, no
     * icon), or null when no text feature matched. A hit
     * only clears when this is in the same bucket as
     * [domain]: permissions may strengthen a guess, never
     * choose it (D29-2).
     */
    val textDomain: DikcizAppDomain? = null,
)

/**
 * Everything about the other installed apps and the
 * owner's categories that the link and centroid tiers
 * read, built once per batch. Hidden, archived and
 * don't-learn apps must not be put in here.
 */
internal class DikcizClassificationContext(
    /** App-only verdicts of installed apps, by target key. */
    val peers: Map<String, DikcizCategoryVerdict> = emptyMap(),
    /** Target key -> app-graph neighbours; empty without consent. */
    val graphNeighbors: Map<String, List<Pair<String, Double>>> =
        emptyMap(),
    val centroids: DikcizMemberCentroid = DikcizMemberCentroid.EMPTY,
    val megaVendors: Set<String> = emptySet(),
) {
    /** Developer prefix -> (package, domain) of sure siblings. */
    val developers: Map<String, List<Pair<String, DikcizAppDomain>>> =
        peers.entries.mapNotNull { (key, verdict) ->
            val domain = verdict.domain
            val packageName = packageOfKey(key)
            val prefix = developerPrefix(packageName, megaVendors)
            if (domain == null || prefix == null ||
                !verdict.tier.autoAssignEligible
            ) {
                null
            } else {
                prefix to (packageName to domain)
            }
        }.groupBy({ it.first }, { it.second })

    companion object {
        // Prefixes that name a host or a country's commercial
        // zone, not a developer: three segments there.
        private val HOSTING_PREFIXES = setOf(
            "com.github", "io.github", "com.gitlab", "io.gitlab",
            "net.sourceforge", "org.codeberg", "page.codeberg",
        )
        private val GENERIC_SECOND_SEGMENTS = setOf(
            "com", "co", "org", "net", "gov", "edu", "ac",
            "app", "apps", "android", "mobile",
        )
        private const val PREFIX_SEGMENTS = 2
        private const val LONG_PREFIX_SEGMENTS = 3

        fun packageOfKey(key: String): String = key.substringBefore('/')

        /**
         * `com.vendor` for `com.vendor.app`, or null where a
         * shared prefix says nothing about the developer.
         */
        fun developerPrefix(
            packageName: String,
            megaVendors: Set<String>,
        ): String? {
            val parts = packageName.lowercase(Locale.ROOT).split('.')
            if (parts.size < PREFIX_SEGMENTS) return null
            val short = parts.take(PREFIX_SEGMENTS).joinToString(".")
            if (short in megaVendors) return null
            val generic = short in HOSTING_PREFIXES ||
                parts[1] in GENERIC_SECOND_SEGMENTS
            if (!generic) return short
            return parts.takeIf { it.size > LONG_PREFIX_SEGMENTS }
                ?.take(LONG_PREFIX_SEGMENTS)?.joinToString(".")
        }
    }
}

/**
 * TF-IDF weighted token, character 3-gram and capability
 * centroids of the owner's categories.
 */
internal class DikcizMemberCentroid private constructor(
    private val profiles: List<Profile>,
    private val idf: Map<String, Double>,
) {
    private class Profile(
        val category: DikcizAppCategory,
        val vector: Map<String, Double>,
        val norm: Double,
    )

    fun match(
        signals: DikcizAppClassifierSignals,
    ): Pair<DikcizAppCategory, Double>? {
        if (profiles.isEmpty()) return null
        val vector = weighted(rawVector(signals), idf)
        val norm = DikcizCategoryClassifier.norm(vector)
        val scored = profiles.map {
            it.category to DikcizCategoryClassifier.cosine(
                vector, norm, it.vector, it.norm,
            )
        }.sortedByDescending { it.second }
        val best = scored.first()
        val runnerUp = scored.getOrNull(1)?.second ?: 0.0
        return best.takeIf {
            it.second >= MINIMUM_COSINE &&
                it.second - runnerUp >= MINIMUM_MARGIN
        }
    }

    companion object {
        const val MINIMUM_COSINE = 0.25
        const val MINIMUM_MARGIN = 0.08

        val EMPTY = DikcizMemberCentroid(emptyList(), emptyMap())

        fun prepare(
            members: List<
                Pair<DikcizAppCategory, List<DikcizAppClassifierSignals>>,
                >,
        ): DikcizMemberCentroid {
            val means = members.mapNotNull { (category, apps) ->
                val sum = mutableMapOf<String, Double>()
                for (app in apps) {
                    for ((feature, value) in rawVector(app)) {
                        sum.merge(feature, value / apps.size, Double::plus)
                    }
                }
                if (sum.isEmpty()) null else category to sum
            }
            val documents = mutableMapOf<String, Int>()
            means.forEach { (_, mean) ->
                mean.keys.forEach { documents.merge(it, 1, Int::plus) }
            }
            val idf = documents.mapValues { (_, count) ->
                ln((1.0 + means.size) / (1.0 + count)) + 1.0
            }
            val profiles = means.map { (category, mean) ->
                val vector = weighted(mean, idf)
                Profile(
                    category, vector, DikcizCategoryClassifier.norm(vector),
                )
            }
            return DikcizMemberCentroid(profiles, idf)
        }

        /** A feature no category has keeps weight 1. */
        private fun weighted(
            vector: Map<String, Double>,
            idf: Map<String, Double>,
        ): Map<String, Double> = vector.mapValues { (feature, value) ->
            value * (idf[feature] ?: 1.0)
        }

        private fun rawVector(
            signals: DikcizAppClassifierSignals,
        ): Map<String, Double> {
            val tokens = DikcizClassifierTokens.tokens(signals.label) +
                DikcizClassifierTokens.packageTokens(signals.packageName)
            val vector = DikcizCategoryClassifier.featureVector(tokens)
                .toMutableMap()
            signals.manifestFlags.capabilities.forEach {
                vector["cap:${it.name}"] = 1.0
            }
            return vector
        }
    }
}

internal class DikcizCategoryClassifierV2(
    val model: DikcizCategoryModel,
    /**
     * The embedding student, or null (the default
     * everywhere automatic filing is decided, and
     * when the owner turned its suggestions off).
     * With null every verdict is unchanged.
     */
    val student: DikcizStudentDecider? = null,
) {
    /**
     * The keyword model's prediction, or null when no text
     * or permission feature of this app is known to it:
     * the bias and the icon alone never classify.
     */
    fun predict(
        signals: DikcizAppClassifierSignals,
    ): DikcizModelPrediction? {
        val scores = model.bias.copyOf()
        val textScores = model.bias.copyOf()
        var matched = false
        var textMatched = false
        for (feature in DikcizClassifierTokens.features(signals)) {
            val entry = model.features[feature] ?: continue
            matched = true
            val text = !feature.startsWith("perm:")
            if (text) textMatched = true
            for (index in entry.domains.indices) {
                scores[entry.domains[index]] += entry.weights[index]
                if (text) {
                    textScores[entry.domains[index]] +=
                        entry.weights[index]
                }
            }
        }
        if (!matched) return null
        signals.iconFeatures?.let { addIcon(scores, it) }
        var best = 0
        for (index in 1 until scores.size) {
            if (scores[index] > scores[best]) best = index
        }
        var runnerUp = Double.NEGATIVE_INFINITY
        for (index in scores.indices) {
            if (index != best && scores[index] > runnerUp) {
                runnerUp = scores[index]
            }
        }
        val margin = scores[best] - runnerUp
        val domain = DikcizAppDomain.entries[best]
        val textDomain = if (!textMatched) {
            null
        } else {
            var textBest = 0
            for (index in 1 until textScores.size) {
                if (textScores[index] > textScores[textBest]) {
                    textBest = index
                }
            }
            DikcizAppDomain.entries[textBest]
        }
        return DikcizModelPrediction(
            domain = domain,
            margin = margin,
            clearsMargin = margin >= model.marginThreshold &&
                textDomain != null &&
                bucket(textDomain) == bucket(domain),
            textDomain = textDomain,
        )
    }

    private fun addIcon(
        scores: DoubleArray,
        icon: DikcizIconVisualFeatures,
    ) {
        val contribution = mutableMapOf<DikcizAppDomain, Double>()
        for ((feature, byDomain) in model.iconWeights) {
            for ((domain, weight) in byDomain) {
                contribution.merge(
                    domain, weight * icon.valueOf(feature), Double::plus,
                )
            }
        }
        val cap = minOf(
            model.iconCap,
            DikcizCategoryModelAssets.MAXIMUM_ICON_CONTRIBUTION,
        )
        for ((domain, value) in contribution) {
            scores[domain.ordinal] += value.coerceIn(-cap, cap)
        }
    }

    /** The tiers that need nothing but the app itself. */
    fun appVerdict(
        signals: DikcizAppClassifierSignals,
    ): DikcizCategoryVerdict {
        // Audited table, keyed by package name with no
        // certificate check: a spoofed package could
        // inherit this answer. Accepted (D29-2): the harm
        // is a wrong folder, and a category is never a
        // trust signal.
        model.popular[signals.packageName]?.let { domain ->
            return verdict(
                DikcizCategoryTierV2.EXACT_POPULAR_APP,
                domain,
                "Known app",
            )
        }
        val explicit = explicitDomains(signals)
        // Several different explicit roles say nothing sure.
        val role = explicit.firstOrNull()?.takeIf { first ->
            explicit.all { bucket(it.second) == bucket(first.second) }
        }
        val encryption = DikcizClassifierLexicon.matchesEncryption(
            signals.label, signals.packageName,
        )
        val hit = predict(signals)?.takeIf { it.clearsMargin }
        // An encryption name vetoes a Finance answer before
        // manifest agreement is even considered: the soft
        // NFC host-card capability is the one manifest
        // route into Finance, and it must not confirm one.
        val vetoed = encryption && hit != null &&
            bucket(hit.domain) == FINANCE_BUCKET
        if (hit != null && !vetoed &&
            agrees(signals, role?.second, hit.domain)
        ) {
            return verdict(
                DikcizCategoryTierV2.MANIFEST_AND_MODEL,
                hit.domain,
                "Manifest and keywords agree",
            )
        }
        if (role != null) {
            return verdict(
                DikcizCategoryTierV2.EXPLICIT_MANIFEST_ROLE,
                role.second,
                "Android ${role.first}",
            )
        }
        // Known apps sit above the encryption name rule,
        // with one veto: an encryption name is never
        // Finance from this table. The check script bars
        // encryption-named packages from Finance rows, but
        // the label can still say encryption where the
        // package does not; only the audited popular table
        // may call such an app Finance.
        val known = model.known[signals.packageName]
        if (known != null &&
            !(encryption && bucket(known) == FINANCE_BUCKET)
        ) {
            return verdict(
                DikcizCategoryTierV2.KNOWN_APP,
                known,
                "Known app",
            )
        }
        if (encryption) {
            return verdict(
                DikcizCategoryTierV2.MODEL_FEATURE_HIT,
                DikcizAppDomain.PasswordAuth,
                "Name says encryption",
            )
        }
        student?.decide(signals.label, signals.packageName)
            ?.let { domain ->
                return verdict(
                    DikcizCategoryTierV2.NAME_EMBEDDING,
                    domain,
                    "Name resembles known apps",
                )
            }
        if (hit != null) {
            return verdict(
                DikcizCategoryTierV2.MODEL_FEATURE_HIT,
                hit.domain,
                "Name and package keywords",
            )
        }
        return DikcizCategoryVerdict.NONE
    }

    /**
     * Every tier for the app at [key]. With no taxonomy
     * axis to show a domain on, only the owner's own
     * categories can still match.
     */
    fun classify(
        key: String,
        signals: DikcizAppClassifierSignals,
        axis: DikcizTaxonomyAxis,
        context: DikcizClassificationContext =
            DikcizClassificationContext(),
    ): DikcizCategoryVerdict {
        if (axis != DikcizTaxonomyAxis.None) {
            val own = appVerdict(signals)
            if (own.tier != DikcizCategoryTierV2.NONE) return own
            developerLink(signals.packageName, axis, context)
                ?.let { return it }
            graphLink(key, axis, context)?.let { return it }
        }
        val centroid = context.centroids.match(signals)
        // With no taxonomy axis the app-only verdict above
        // is skipped, so the centroid is the one remaining
        // route: an encryption name must not be claimed by
        // a Finance-titled existing category either.
        if (centroid != null &&
            DikcizClassifierLexicon.matchesEncryption(
                signals.label, signals.packageName,
            ) &&
            (centroid.first.title == FINANCE_BUCKET ||
                DikcizTaxonomy.legacyTitleEquivalent(
                    centroid.first.title,
                ) == FINANCE_BUCKET)
        ) {
            return DikcizCategoryVerdict.NONE
        }
        centroid?.let { (category, cosine) ->
            return DikcizCategoryVerdict(
                tier = DikcizCategoryTierV2.MEMBER_CENTROID,
                categoryId = category.id,
                reasons = listOf(
                    "Similar to ${category.title} apps " +
                        "(${String.format(Locale.US, "%.2f", cosine)})",
                ),
            )
        }
        return DikcizCategoryVerdict.NONE
    }

    private fun verdict(
        tier: DikcizCategoryTierV2,
        domain: DikcizAppDomain,
        reason: String,
    ) = DikcizCategoryVerdict(
        tier = tier,
        domain = domain,
        reasons = listOf("$reason · ${bucket(domain)}"),
    )

    /** Roles and categories that stand on their own. */
    private fun explicitDomains(
        signals: DikcizAppClassifierSignals,
    ): List<Pair<String, DikcizAppDomain>> {
        val roles = signals.manifestFlags.capabilities
            .sortedBy { it.ordinal }
            .mapNotNull { capability ->
                val role = capability.modelRole ?: return@mapNotNull null
                model.manifestRoles[role]?.let { "$role role" to it }
            }
        val category = signals.androidCategory
            .takeIf { it in EXPLICIT_ANDROID_CATEGORIES }
            ?.let { model.androidCategories[it] }
            ?.let { "app category" to it }
        return roles + listOfNotNull(category)
    }

    /**
     * Whether any manifest evidence points where the model
     * does, without an unambiguous role saying otherwise.
     */
    private fun agrees(
        signals: DikcizAppClassifierSignals,
        explicit: DikcizAppDomain?,
        hit: DikcizAppDomain,
    ): Boolean {
        if (explicit != null) return bucket(explicit) == bucket(hit)
        val soft = signals.manifestFlags.capabilities
            .mapNotNull { it.softDomain } +
            listOfNotNull(model.androidCategories[signals.androidCategory])
        return soft.any { bucket(it) == bucket(hit) }
    }

    private fun developerLink(
        packageName: String,
        axis: DikcizTaxonomyAxis,
        context: DikcizClassificationContext,
    ): DikcizCategoryVerdict? {
        val prefix = DikcizClassificationContext.developerPrefix(
            packageName, context.megaVendors,
        ) ?: return null
        val siblings = context.developers[prefix].orEmpty()
            .filter { it.first != packageName }
        val buckets = siblings
            .mapTo(mutableSetOf()) {
                DikcizTaxonomy.project(it.second, axis)
            }
        val title = buckets.singleOrNull() ?: return null
        return DikcizCategoryVerdict(
            tier = DikcizCategoryTierV2.DEVELOPER_OR_GRAPH_LINK,
            domain = siblings.first().second,
            reasons = listOf("Same developer as your $title apps"),
        )
    }

    private fun graphLink(
        key: String,
        axis: DikcizTaxonomyAxis,
        context: DikcizClassificationContext,
    ): DikcizCategoryVerdict? {
        val votes = context.graphNeighbors[key].orEmpty()
            .mapNotNull { (neighbour, weight) ->
                val peer = context.peers[neighbour]
                val domain = peer?.domain?.takeIf {
                    peer.tier.autoAssignEligible &&
                        bucket(it) != HUB_BUCKET
                }
                domain?.let { it to weight }
            }
        val total = votes.sumOf { it.second }
        val winner = votes
            .groupBy { DikcizTaxonomy.project(it.first, axis) }
            .maxByOrNull { group -> group.value.sumOf { it.second } }
            ?: return null
        val supporters = winner.value
        if (supporters.size < MINIMUM_NEIGHBORS ||
            supporters.sumOf { it.second } < total * MINIMUM_VOTE_SHARE
        ) {
            return null
        }
        return DikcizCategoryVerdict(
            tier = DikcizCategoryTierV2.DEVELOPER_OR_GRAPH_LINK,
            domain = supporters.maxBy { it.second }.first,
            reasons = listOf("Often opened with your ${winner.key} apps"),
            coUsed = true,
        )
    }

    private fun bucket(domain: DikcizAppDomain): String =
        DikcizTaxonomy.project(domain, DikcizTaxonomyAxis.Purpose)!!

    companion object {
        /**
         * `ApplicationInfo` game, audio, video, image, news
         * and maps. Social, productivity and accessibility
         * are too broad to stand alone.
         */
        private val EXPLICIT_ANDROID_CATEGORIES = setOf(0, 1, 2, 3, 5, 6)

        /** Utility apps are opened beside everything. */
        private const val HUB_BUCKET = "Utilities & Control"
        private const val FINANCE_BUCKET = "Finance"
        private const val MINIMUM_NEIGHBORS = 2
        private const val MINIMUM_VOTE_SHARE = 0.6
    }
}
